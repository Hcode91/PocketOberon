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
class Ps4Session(
    private val context: Context,
    private val ebootPath: String,
    /** Custom Vulkan driver (.so path), or null for the phone's own driver. */
    private val customDriverLibrary: String?,
    private val logFile: File,
    screenWidth: Int = 1920,
    screenHeight: Int = 1080,
) {
    enum class State { Starting, Running, Stopped }

    interface Listener {
        fun onStateChanged(state: State) {}
        fun onError(code: String) {}
        fun onFramePresented() {}
        fun onExited(exitCode: Int) {}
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
        val data = File(storageRoot, "data").apply { mkdirs() }
        val tmp = File(context.cacheDir, "ps4tmp").apply { mkdirs() }

        val command = listOf(
            loader.path,
            "--library-path", libPath,
            File(host, "shadps4-arm64-fex").path,
            "-g", ebootPath,
            "--bachata-socket", controlPath,
            "--bachata-storage-root", storageRoot.path,
        )
        val builder = ProcessBuilder(command)
            .directory(home)
            .redirectErrorStream(true)
        builder.environment().apply {
            put("HOME", home.path)
            put("XDG_DATA_HOME", data.path)
            put("XDG_CONFIG_HOME", File(home, ".config").path)
            put("XDG_CACHE_HOME", File(home, ".cache").path)
            put("XDG_RUNTIME_DIR", tmp.path)
            put("TMPDIR", tmp.path)
            put("LD_LIBRARY_PATH", libPath)
            put("DISPLAY", ":0")
            put("SDL_VIDEODRIVER", "x11")
            put("VK_ICD_FILENAMES", File(host, "vulkan/icd.d/vortek.json").path)
            put("VK_DRIVER_FILES", File(host, "vulkan/icd.d/vortek.json").path)
            put("BACHATA_VORTEK_SOCKET", vortekPath)
            // Our Vortek server is Winlator's, without Bachata's version handshake.
            put("BACHATA_VORTEK_HANDSHAKE", "0")
            put("BACHATA_ALSA_SOCKET", alsaPath)
            put("ANDROID_SYSVSHM_SERVER", shmPath)
            put("SSL_CERT_FILE", File(runtimeRoot, "etc/ssl/certs/ca-certificates.crt").path)
            val xkb = File(runtimeRoot, "usr/share/X11/xkb")
            if (xkb.isDirectory) put("XKB_CONFIG_ROOT", xkb.path)
            // glibc registers rseq for every thread at start-up; Android's app seccomp
            // filter can reject it, which kills the core before it prints anything
            // (exit 159 = SIGSYS). The emulator doesn't need rseq.
            put("GLIBC_TUNABLES", "glibc.pthread.rseq=0")
            // Library-loading trace on stderr, so a crash before shadPS4's own logging
            // still shows in the log how far start-up got.
            put("LD_DEBUG", "libs")
            remove("LD_PRELOAD")
        }
        logFile.parentFile?.mkdirs()
        val proc = builder.start()
        process = proc
        Log.i(TAG, "started PS4 core: ${command.joinToString(" ")}")
        thread(name = "ps4-log", isDaemon = true) {
            runCatching {
                logFile.outputStream().buffered().use { out ->
                    proc.inputStream.copyTo(out)
                }
            }
        }
        thread(name = "ps4-wait", isDaemon = true) {
            val code = proc.waitFor()
            Log.i(TAG, "PS4 core exited with $code")
            setState(State.Stopped)
            listener?.onExited(code)
        }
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
