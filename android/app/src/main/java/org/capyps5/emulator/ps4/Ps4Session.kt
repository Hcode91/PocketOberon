// SPDX-FileCopyrightText: Copyright 2026 PocketOberon
// SPDX-License-Identifier: GPL-2.0-only

package org.capyps5.emulator.ps4

import android.content.Context
import android.net.LocalServerSocket
import android.net.LocalSocket
import android.net.LocalSocketAddress
import android.util.Log
import org.bachatas4.xserver.alsaserver.ALSAClient
import org.bachatas4.xserver.alsaserver.ALSAClientConnectionHandler
import org.bachatas4.xserver.alsaserver.ALSARequestHandler
import org.bachatas4.xserver.sysvshm.SysVSHMConnectionHandler
import org.bachatas4.xserver.sysvshm.SysVSHMRequestHandler
import org.bachatas4.xserver.sysvshm.SysVSharedMemory
import org.bachatas4.xserver.xconnector.UnixSocketConfig
import org.bachatas4.xserver.xconnector.XConnectorEpoll
import org.bachatas4.xserver.xserver.SHMSegmentManager
import org.bachatas4.xserver.xserver.ScreenInfo
import org.bachatas4.xserver.xserver.XClientConnectionHandler
import org.bachatas4.xserver.xserver.XClientRequestHandler
import org.bachatas4.xserver.xserver.XServer
import java.io.File
import java.io.OutputStream
import java.util.concurrent.atomic.AtomicLong
import kotlin.concurrent.thread
import kotlin.math.roundToInt

/**
 * One PS4 game run: the X server, Vortek, audio and shared-memory servers on the Android side,
 * and shadPS4 running as a separate Linux process that talks to them over Unix sockets.
 *
 * Control protocol (shadPS4 src/platform/bachata/runtime_client.cpp): shadPS4 connects to the
 * control socket and sends "BACHATA/1 HELLO|EVENT|ERROR ..." lines; we send
 * "BACHATA/1 INPUT ..." controller snapshots back on the same connection.
 */
/** The memory a retail PS4 reports to games (ORBIS_KERNEL_TOTAL_MEM). */
const val PS4_TOTAL_MEMORY_MB = 5248

class Ps4Session(
    private val context: Context,
    private val ebootPath: String,
    /** Custom Vulkan driver (.so path), or null for the phone's own driver. */
    private val customDriverLibrary: String?,
    private val logFile: File,
    /** Translated-code folder for this game (see [Ps4Runtime.aotDir]), or null for none. */
    private val aotDir: File? = null,
    /** Translate the game ahead of time instead of playing it; the core exits when done. */
    private val aotGenerate: Boolean = false,
    /** Memory the game is told the PS4 has, in MB; 0 for the real amount (see [Settings.ps4MemoryLimit]). */
    private val memoryLimitMb: Int = 0,
    /** Texture quality: auto, full, half or quarter (see [Settings.ps4TextureQuality]). */
    private val textureQuality: String = "auto",
    screenWidth: Int = 1920,
    screenHeight: Int = 1080,
) {
    enum class State { Starting, Running, Stopped }

    interface Listener {
        fun onStateChanged(state: State) {}
        fun onError(code: String) {}
        fun onFramePresented() {}
        fun onExited(exitCode: Int) {}
        fun onAotProgress(done: Int, total: Int) {}
    }

    val xServer = XServer(ScreenInfo(screenWidth, screenHeight))
    private val runtimeRoot = Ps4Runtime.root(context)
    private val storageRoot = File(context.filesDir, "ps4").apply { mkdirs() }
    private val socketDir = File(storageRoot, "s")

    private var xConnector: XConnectorEpoll? = null
    private var shmConnector: XConnectorEpoll? = null
    private var alsaConnector: XConnectorEpoll? = null
    var vortek: VortekRenderer? = null
        private set
    private var controlServer: LocalServerSocket? = null
    private var controlSocket: LocalSocket? = null
    @Volatile private var controlOut: OutputStream? = null
    private var process: Process? = null
    @Volatile var listener: Listener? = null
    /** Runs GL work (texture cleanup) on the display's GL thread; set before [start]. */
    var glThread: VortekRenderer.GlThread? = null
    @Volatile var state = State.Starting
        private set
    val framesPresented = AtomicLong()
    private val inputSequence = AtomicLong()

    fun start() {
        socketDir.deleteRecursively()
        socketDir.mkdirs()

        xConnector = XConnectorEpoll(
            UnixSocketConfig.createAbstract(UnixSocketConfig.XSERVER_PATH),
            XClientConnectionHandler(xServer),
            XClientRequestHandler(),
        ).apply {
            setInitialInputBufferCapacity(4096)
            setInitialOutputBufferCapacity(4096)
            setCanReceiveAncillaryMessages(true)
            start()
        }

        val sharedMemory = SysVSharedMemory()
        val shmPath = File(socketDir, "shm").path
        shmConnector = XConnectorEpoll(
            UnixSocketConfig.create(socketDir.path, "shm/SM0"),
            SysVSHMConnectionHandler(sharedMemory),
            SysVSHMRequestHandler(),
        ).apply { start() }
        xServer.setSHMSegmentManager(SHMSegmentManager(sharedMemory))

        val audioOptions = ALSAClient.Options().apply { useSharedMemory = false }
        alsaConnector = XConnectorEpoll(
            UnixSocketConfig.create(socketDir.path, "alsa/AS0"),
            ALSAClientConnectionHandler(audioOptions),
            ALSARequestHandler(),
        ).apply {
            setMultithreadedClients(true)
            start()
        }

        val vortekOptions = VortekRenderer.Options().apply { libvulkanPath = customDriverLibrary }
        vortek = VortekRenderer(
            xServer,
            UnixSocketConfig.create(socketDir.path, "vortek/V0"),
            vortekOptions,
            context.applicationInfo.nativeLibraryDir,
        ).also {
            it.setGlThread(glThread)
            it.setFrameListener { framesPresented.incrementAndGet(); listener?.onFramePresented() }
            it.start()
        }

        val controlPath = File(socketDir, "control")
        controlServer = LocalSocket(LocalSocket.SOCKET_STREAM).let { socket ->
            socket.bind(LocalSocketAddress(controlPath.path, LocalSocketAddress.Namespace.FILESYSTEM))
            LocalServerSocket(socket.fileDescriptor)
        }
        thread(name = "ps4-control", isDaemon = true) { acceptControl() }

        launchCore(
            controlPath = controlPath.path,
            shmPath = "$shmPath/SM0",
            alsaPath = File(socketDir, "alsa/AS0").path,
            vortekPath = File(socketDir, "vortek/V0").path,
        )
    }

    private fun launchCore(controlPath: String, shmPath: String, alsaPath: String, vortekPath: String) {
        val host = File(runtimeRoot, "host")
        val libPath = "${host.path}:${File(host, "lib").path}"
        val loader = File(context.applicationInfo.nativeLibraryDir, Ps4Runtime.LOADER_LIBRARY)
        val home = File(storageRoot, "home").apply { mkdirs() }
        val tmp = File(context.cacheDir, "ps4tmp").apply { mkdirs() }

        writeShadConfig(home)
        val gameDir = File(ebootPath).parentFile
        val command = buildList {
            add(loader.path)
            add("--library-path"); add(libPath)
            add(File(host, "shadps4-arm64-fex").path)
            add("-g"); add(ebootPath)
            // Same as BachataS4: the game folder doubles as the per-game override root.
            if (gameDir != null && gameDir.isDirectory) { add("--override-root"); add(gameDir.path) }
            add("--bachata-socket"); add(controlPath)
            add("--bachata-storage-root"); add(storageRoot.path)
        }
        val builder = ProcessBuilder(command)
            .directory(runtimeRoot)
            .redirectErrorStream(true)
        builder.environment().apply {
            // Like BachataS4, start from an empty environment: nothing from the Android app
            // process (LD_PRELOAD, BOOTCLASSPATH, ...) leaks into the Linux runtime.
            clear()
            put("HOME", home.path)
            put("XDG_CACHE_HOME", File(context.cacheDir, "ps4xdg").apply { mkdirs() }.path)
            put("TMPDIR", tmp.path)
            put("XDG_RUNTIME_DIR", tmp.path)
            put("LD_LIBRARY_PATH", libPath)
            put("DISPLAY", ":0")
            put("SDL_VIDEODRIVER", "x11")
            put("SDL_VULKAN_LIBRARY", File(host, "libvulkan.so.1").path)
            put("VK_ICD_FILENAMES", File(host, "vulkan/icd.d/vortek.json").path)
            put("BACHATA_VORTEK_SOCKET", vortekPath)
            // Our Vortek server is Winlator's, without Bachata's version handshake.
            put("BACHATA_VORTEK_HANDSHAKE", "0")
            put("BACHATA_ALSA_SOCKET", alsaPath)
            put("ANDROID_SYSVSHM_SERVER", shmPath)
            val xkb = File(runtimeRoot, "usr/share/X11/xkb")
            if (xkb.isDirectory) put("XKB_CONFIG_ROOT", xkb.path)
            // glibc registers rseq for every thread at start-up and Android's app seccomp
            // filter rejects it (exit 159 = SIGSYS). BachataS4 sets the same.
            put("GLIBC_TUNABLES", "glibc.pthread.rseq=0")
            // Back the PS4's memory with a file instead of RAM-only shared memory, so Android can
            // page it out to storage instead of killing the game (see patch 0010).
            put("POCKETOBERON_DMEM_FILE", File(context.filesDir, "ps4/dmem.bin").apply { delete() }.path)
            // Crash diagnostics BachataS4 turns on: blocked system calls and registers.
            put("BACHATA_FEX_TRACE_SIGSYS", "1")
            put("BACHATA_CRASH_REGISTERS", "1")
            // Ahead-of-time translated code: used when present, and the blocks that still need
            // translating are recorded so the next "Translate ahead of time" covers them too.
            put("POCKETOBERON_TEXTURE_QUALITY", textureQuality)
            if (aotDir != null) {
                aotDir.mkdirs()
                put("POCKETOBERON_AOT_DIR", aotDir.path)
                if (aotGenerate) put("POCKETOBERON_AOT_GENERATE", "1")
            }
        }
        logFile.parentFile?.mkdirs()
        val proc = builder.start()
        process = proc
        Log.i(TAG, "started PS4 core: ${command.joinToString(" ")}")
        val out = logFile.outputStream().buffered()
        val outLock = Any()
        thread(name = "ps4-log", isDaemon = true) {
            runCatching {
                val buffer = ByteArray(16 * 1024)
                val input = proc.inputStream
                while (true) {
                    val n = input.read(buffer)
                    if (n < 0) break
                    synchronized(outLock) { out.write(buffer, 0, n) }
                    if (aotGenerate) reportAotProgress(String(buffer, 0, n, Charsets.ISO_8859_1))
                }
            }
            synchronized(outLock) { runCatching { out.close() } }
        }
        // Memory use of this process (X server, Vortek) and the core, every 2 s, into the same log.
        // Android's low-memory killer ends the game without a message, so this is the only record.
        thread(name = "ps4-mem", isDaemon = true) {
            var tick = 0
            val started = android.os.SystemClock.elapsedRealtime()
            while (runCatching { proc.exitValue() }.isFailure) {
                // t= seconds since the core started, so runs can be compared by time.
                val seconds = (android.os.SystemClock.elapsedRealtime() - started) / 1000
                var line = "[PocketOberon.Mem] t=${seconds}s " + memorySnapshot() + "\n"
                // Every 10 s, which address ranges of the core hold that memory.
                if (tick++ % 5 == 2) line += largestMappings()
                synchronized(outLock) { runCatching { out.write(line.toByteArray()); out.flush() } }
                Log.i(TAG, line.trim())
                Thread.sleep(2000)
            }
        }
        thread(name = "ps4-wait", isDaemon = true) {
            val code = proc.waitFor()
            Log.i(TAG, "PS4 core exited with $code")
            setState(State.Stopped)
            listener?.onExited(code)
        }
    }

    private val aotProgress = Regex("""POCKETOBERON_AOT progress done=(\d+) total=(\d+)""")

    private fun reportAotProgress(text: String) {
        val match = aotProgress.findAll(text).lastOrNull() ?: return
        listener?.onAotProgress(match.groupValues[1].toInt(), match.groupValues[2].toInt())
    }

    private var corePids: List<String> = emptyList()

    /** The core's ten largest resident mappings, from /proc/<pid>/smaps. */
    private fun largestMappings(): String = runCatching {
        val sb = StringBuilder()
        for (pid in corePids) {
            data class Range(val header: String, var rss: Long = 0, var swap: Long = 0)
            val ranges = mutableListOf<Range>()
            File("/proc/$pid/smaps").forEachLine { line ->
                val first = line.substringBefore(' ')
                when {
                    first.contains('-') && !first.endsWith(':') -> ranges += Range(line)
                    first == "Rss:" -> ranges.lastOrNull()?.rss = line.split(Regex("\\s+"))[1].toLong()
                    first == "Swap:" -> ranges.lastOrNull()?.swap = line.split(Regex("\\s+"))[1].toLong()
                }
            }
            ranges.sortedByDescending { it.rss + it.swap }.take(10).forEach { r ->
                val parts = r.header.split(Regex("\\s+"))
                sb.append("[PocketOberon.Mem]   pid $pid ${parts[0]} off=${parts.getOrNull(2)} rss=${r.rss / 1024}MB swap=${r.swap / 1024}MB ")
                    .append(parts.getOrNull(5) ?: "").append('\n')
            }
        }
        sb.toString()
    }.getOrDefault("")

    private fun memorySnapshot(): String {
        fun status(pid: String): Map<String, Long> = runCatching {
            File("/proc/$pid/status").readLines().mapNotNull { line ->
                val parts = line.split(Regex("\\s+"))
                if (parts.size >= 2 && parts[0].endsWith(":") && parts.getOrNull(2) == "kB")
                    parts[0].trimEnd(':') to (parts[1].toLongOrNull() ?: 0L) else null
            }.toMap()
        }.getOrDefault(emptyMap())
        // /proc/<pid>/task/*/children needs CONFIG_PROC_CHILDREN, which Android kernels may not
        // have; build the tree from each process's parent pid instead.
        val myPid = android.os.Process.myPid().toString()
        val parents = File("/proc").listFiles().orEmpty()
            .filter { it.name.all(Char::isDigit) }
            .mapNotNull { dir ->
                runCatching {
                    val stat = File(dir, "stat").readText()
                    dir.name to stat.substring(stat.lastIndexOf(')') + 2).split(' ')[1]
                }.getOrNull()
            }
        val descendants = mutableListOf<String>()
        val pending = ArrayDeque(listOf(myPid))
        while (pending.isNotEmpty()) {
            val pid = pending.removeFirst()
            parents.filter { it.second == pid }.forEach { (child, _) ->
                descendants += child
                pending.add(child)
            }
        }
        val available = runCatching {
            File("/proc/meminfo").readLines().first { it.startsWith("MemAvailable:") }
                .split(Regex("\\s+"))[1].toLong() / 1024
        }.getOrDefault(-1L)
        corePids = descendants.toList()
        val self = status("self")
        val core = descendants.map { status(it) }
        fun mb(kb: Long) = kb / 1024
        return "available=${available}MB app=${mb(self["VmRSS"] ?: 0)}MB" +
            " (anon ${mb(self["RssAnon"] ?: 0)} shmem ${mb(self["RssShmem"] ?: 0)}" +
            " swap ${mb(self["VmSwap"] ?: 0)})" +
            " core[${descendants.size}]" +
            "=${mb(core.sumOf { it["VmRSS"] ?: 0 })}MB" +
            " (anon ${mb(core.sumOf { it["RssAnon"] ?: 0 })} file ${mb(core.sumOf { it["RssFile"] ?: 0 })}" +
            " shmem ${mb(core.sumOf { it["RssShmem"] ?: 0 })}) swap=${mb(core.sumOf { it["VmSwap"] ?: 0 })}MB"
    }

    /**
     * shadPS4 settings BachataS4 applies on Android (its ShadPs4ConfigManager): pipeline
     * cache on, synchronous logging off, no validation layer, retail (not dev kit) mode.
     * Other keys in an existing config are kept.
     */
    private fun writeShadConfig(home: File) {
        runCatching {
            val file = File(home, ".local/share/shadPS4/config.json")
            file.parentFile?.mkdirs()
            val root = if (file.isFile) org.json.JSONObject(file.readText()) else org.json.JSONObject()
            fun section(name: String) = root.optJSONObject(name) ?: org.json.JSONObject().also { root.put(name, it) }
            section("General").put("dev_kit_mode", false)
            // shadPS4 adds this to the PS4's 5248 MB; negative reports less memory to the game.
            section("General").put(
                "extra_dmem_in_mbytes",
                if (memoryLimitMb > 0) memoryLimitMb - PS4_TOTAL_MEMORY_MB else 0,
            )
            section("Log").put("sync", false)
            section("Vulkan").apply {
                put("pipeline_cache_enabled", true)
                put("pipeline_cache_archived", false)
                put("vkvalidation_core_enabled", false)
            }
            val tmp = File(file.parentFile, "config.json.tmp")
            tmp.writeText(root.toString(2))
            if (!tmp.renameTo(file)) { file.delete(); tmp.renameTo(file) }
        }.onFailure { Log.w(TAG, "could not write shadPS4 config", it) }
    }

    private fun acceptControl() {
        val server = controlServer ?: return
        val socket = runCatching { server.accept() }.getOrNull() ?: return
        controlSocket = socket
        controlOut = socket.outputStream
        runCatching {
            socket.inputStream.bufferedReader().forEachLine { line -> handleControlLine(line) }
        }
    }

    private fun handleControlLine(line: String) {
        if (!line.startsWith(PREFIX)) return
        val parts = line.removePrefix(PREFIX).trim().split(' ')
        when (parts.firstOrNull()) {
            "HELLO" -> Log.i(TAG, "core connected: $line")
            "EVENT" -> when (parts.getOrNull(1)) {
                "Starting" -> setState(State.Starting)
                "Running" -> setState(State.Running)
                "Stopped" -> setState(State.Stopped)
                "Frame" -> {}
            }
            "ERROR" -> {
                val code = parts.getOrNull(1)?.removePrefix("code=") ?: "UNKNOWN"
                Log.w(TAG, "core error: $code")
                listener?.onError(code)
            }
        }
    }

    private fun setState(newState: State) {
        if (state == newState) return
        state = newState
        listener?.onStateChanged(newState)
    }

    /**
     * Sends the pad state. [buttons] uses PocketOberon's NativeBridge.BTN_* bits; sticks are
     * -1..1 and triggers 0..1, as the on-screen and physical pads produce them.
     */
    fun sendController(buttons: Int, lx: Float, ly: Float, rx: Float, ry: Float, l2: Float, r2: Float,
                       touchDown: Boolean = false, touchX: Float = 0f, touchY: Float = 0f) {
        val out = controlOut ?: return
        val line = buildString {
            append(PREFIX).append("INPUT slot=0 seq=").append(inputSequence.incrementAndGet())
            append(" buttons=0x").append(java.lang.Long.toHexString(toOrbisButtons(buttons)))
            append(" lx=").append(stick(lx)).append(" ly=").append(stick(ly))
            append(" rx=").append(stick(rx)).append(" ry=").append(stick(ry))
            append(" l2=").append(trigger(l2)).append(" r2=").append(trigger(r2))
            append(" touch=").append(if (touchDown) 1 else 0)
            append(" tx=").append((touchX.coerceIn(0f, 1f) * 1919).roundToInt())
            append(" ty=").append((touchY.coerceIn(0f, 1f) * 1079).roundToInt())
            append('\n')
        }
        synchronized(this) {
            runCatching { out.write(line.toByteArray()); out.flush() }
        }
    }

    fun stop() {
        process?.let { proc ->
            proc.destroy()
            if (!runCatching { proc.waitFor(2, java.util.concurrent.TimeUnit.SECONDS) }.getOrDefault(false)) {
                proc.destroyForcibly()
            }
        }
        process = null
        runCatching { controlSocket?.close() }
        runCatching { controlServer?.close() }
        vortek?.stop()
        alsaConnector?.destroy()
        shmConnector?.destroy()
        xConnector?.destroy()
        vortek = null
        alsaConnector = null
        shmConnector = null
        xConnector = null
    }

    companion object {
        private const val TAG = "PocketOberon-PS4"
        private const val PREFIX = "BACHATA/1 "

        // NativeBridge.BTN_* matches the PS4 pad's bit layout except for these two.
        private const val BTN_SELECT = 1
        private const val BTN_TOUCHPAD = 1 shl 16
        private const val ORBIS_TOUCHPAD = 0x100000L

        fun toOrbisButtons(buttons: Int): Long {
            var result = (buttons and (BTN_SELECT or BTN_TOUCHPAD).inv()).toLong() and 0xFFFFL
            // The PS4 has no select button; the CREATE/SHARE key acts as a touchpad click.
            if (buttons and (BTN_TOUCHPAD or BTN_SELECT) != 0) result = result or ORBIS_TOUCHPAD
            return result
        }

        private fun stick(value: Float) = ((value.coerceIn(-1f, 1f) + 1f) * 127.5f).roundToInt().coerceIn(0, 255)
        private fun trigger(value: Float) = (value.coerceIn(0f, 1f) * 255f).roundToInt()
    }
}
