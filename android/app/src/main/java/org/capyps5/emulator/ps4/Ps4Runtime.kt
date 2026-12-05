// SPDX-FileCopyrightText: Copyright 2026 PocketOberon
// SPDX-License-Identifier: GPL-2.0-only

package org.capyps5.emulator.ps4

import android.content.Context
import org.json.JSONObject
import java.io.File
import java.util.zip.ZipInputStream

/**
 * The PS4 core's Linux runtime (glibc, shadPS4 for ARM64 with FEX, X11 and Vulkan client
 * libraries). It ships in the APK as assets/ps4/runtime.zip and is unpacked into app storage
 * once per runtime version.
 */
object Ps4Runtime {
    private const val ASSET_ZIP = "ps4/runtime.zip"
    private const val ASSET_MANIFEST = "ps4/manifest.json"
    const val LOADER_LIBRARY = "libps4_host_loader.so"

    fun root(context: Context) = File(context.filesDir, "ps4/runtime")

    /**
     * Ahead-of-time translated code (FEX code caches) for one game, built on the phone from the
     * player's own files. It only matches the core it was made with, so it lives under the
     * runtime version, and folders from older runtimes are removed.
     */
    fun aotDir(context: Context, titleId: String): File {
        val all = File(context.filesDir, "ps4/aot")
        val version = runCatching { bundledVersion(context) }.getOrDefault("unknown")
            .replace(Regex("[^A-Za-z0-9._-]"), "_")
        all.listFiles()?.filter { it.name != version }?.forEach { it.deleteRecursively() }
        return File(File(all, version), titleId.ifBlank { "game" }.replace(Regex("[^A-Za-z0-9._-]"), "_"))
    }

    /** True when the game has translated code to use. */
    fun hasAotCode(context: Context, titleId: String): Boolean =
        aotDir(context, titleId).listFiles()?.any { it.name.endsWith(".fxc") } == true

    /** True when this APK was built with the PS4 core bundled. */
    fun isBundled(context: Context): Boolean =
        File(context.applicationInfo.nativeLibraryDir, LOADER_LIBRARY).exists() &&
            runCatching { context.assets.open(ASSET_MANIFEST).close() }.isSuccess

    private fun bundledVersion(context: Context): String =
        context.assets.open(ASSET_MANIFEST).bufferedReader().use {
            JSONObject(it.readText()).optString("runtimeVersion", "unknown")
        }

    /**
     * Unpacks the runtime if it is missing or from an older APK. Slow the first time (a few
     * hundred MB); [onProgress] gets the number of files written so far.
     */
    fun ensureInstalled(context: Context, onProgress: (Int) -> Unit = {}): File {
        val root = root(context)
        val stamp = File(root, ".runtime-version")
        val version = bundledVersion(context)
        if (stamp.isFile && stamp.readText() == version && File(root, "host/ld-linux-aarch64.so.1").exists()) {
            return root
        }
        root.deleteRecursively()
        root.mkdirs()
        val rootPath = root.canonicalPath + File.separator
        var count = 0
        ZipInputStream(context.assets.open(ASSET_ZIP).buffered(1 shl 16)).use { zip ->
            while (true) {
                val entry = zip.nextEntry ?: break
                val out = File(root, entry.name)
                // Never write outside the runtime folder, whatever the archive says.
                if (!out.canonicalPath.startsWith(rootPath)) continue
                if (entry.isDirectory) {
                    out.mkdirs()
                    continue
                }
                out.parentFile?.mkdirs()
                out.outputStream().buffered(1 shl 16).use { zip.copyTo(it) }
                out.setReadable(true, true)
                if (entry.name.startsWith("host/") || entry.name.startsWith("bin/")) out.setExecutable(true, true)
                count++
                if (count % 50 == 0) onProgress(count)
            }
        }
        stamp.writeText(version)
        onProgress(count)
        return root
    }
}
