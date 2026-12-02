// SPDX-FileCopyrightText: Copyright 2024 shadPS4 Emulator Project
// SPDX-FileCopyrightText: Copyright 2026 PocketOberon
// SPDX-License-Identifier: GPL-2.0-or-later
//
// Unpacks fake PS4 PKGs (homebrew, and backups re-signed as fake PKGs) into a game folder.
// Ported from shadPS4's PKG extractor (src/core/file_format/pkg.cpp, crypto.cpp; removed from
// shadPS4 in March 2025) to Kotlin, reading the PFS image as a tree instead of block by block.

package org.capyps5.emulator.pkg

import java.io.Closeable
import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.math.BigInteger
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.channels.FileChannel
import java.security.KeyFactory
import java.security.MessageDigest
import java.security.spec.RSAPrivateKeySpec
import java.util.zip.Inflater
import javax.crypto.Cipher
import javax.crypto.Mac
import javax.crypto.spec.IvParameterSpec
import javax.crypto.spec.SecretKeySpec

/** Random-access bytes of a PKG (a file path or a picked document). */
class PkgSource(private val channel: FileChannel, private val onClose: () -> Unit = {}) : Closeable {
    val size: Long = channel.size()

    fun read(position: Long, length: Int): ByteArray {
        val buffer = ByteBuffer.allocate(length)
        var pos = position
        while (buffer.hasRemaining()) {
            val n = channel.read(buffer, pos)
            if (n < 0) throw IOException("PKG ends early (offset $pos)")
            pos += n
        }
        return buffer.array()
    }

    override fun close() {
        runCatching { channel.close() }
        onClose()
    }
}

class PkgException(message: String) : IOException(message)

class PkgInfo(
    val titleId: String,
    val contentId: String,
    val contentFlags: Int,
    val pkgSize: Long,
) {
    /** Game updates; shadPS4 keeps them next to the game as "<title id>-patch". */
    val isPatch get() = contentFlags and (FIRST_PATCH or SUBSEQUENT_PATCH or DELTA_PATCH or CUMULATIVE_PATCH) != 0

    private companion object {
        const val FIRST_PATCH = 0x100000
        const val SUBSEQUENT_PATCH = 0x40000000
        const val DELTA_PATCH = 0x41000000
        const val CUMULATIVE_PATCH = 0x60000000
    }
}

object PkgInstaller {
    private const val MAGIC = 0x7F434E54
    private const val PFSC_MAGIC = 0x43534650 // "PFSC", little-endian
    private const val XTS_SECTOR = 0x1000
    private const val PFS_BLOCK = 0x10000
    private const val INODE_SIZE = 0xA8
    private const val TYPE_FILE = 2
    private const val TYPE_DIR = 3
    private const val TYPE_CURRENT = 4
    private const val TYPE_PARENT = 5

    fun isPkg(firstBytes: ByteArray): Boolean =
        firstBytes.size >= 4 && ByteBuffer.wrap(firstBytes, 0, 4).order(ByteOrder.BIG_ENDIAN).int == MAGIC

    fun readInfo(source: PkgSource): PkgInfo {
        val header = be(source.read(0, 0x1000))
        if (header.getInt(0) != MAGIC) throw PkgException("Not a PS4 PKG file.")
        val contentId = String(source.read(0x40, 0x24), Charsets.US_ASCII).trimEnd('\u0000')
        return PkgInfo(
            titleId = contentId.substring(7, 16),
            contentId = contentId,
            contentFlags = header.getInt(0x78),
            pkgSize = header.getLong(0x430),
        )
    }

    /**
     * Unpacks [source] into [gameDir] (sce_sys from the PKG entries, everything else from the PFS
     * image). [onProgress] gets (bytes written, total bytes, current file).
     */
    fun install(
        source: PkgSource,
        gameDir: File,
        isCancelled: () -> Boolean = { false },
        onProgress: (Long, Long, String) -> Unit = { _, _, _ -> },
    ) {
        val header = be(source.read(0, 0x1000))
        if (header.getInt(0) != MAGIC) throw PkgException("Not a PS4 PKG file.")
        val pkgSize = header.getLong(0x430)
        if (pkgSize > source.size) throw PkgException("The PKG is incomplete ($pkgSize bytes expected, ${source.size} found).")
        val tableOffset = header.getInt(0x18).toLong() and 0xFFFFFFFFL
        val entryCount = header.getInt(0x10)
        val pfsImageOffset = header.getLong(0x410)
        val pfsImageSize = header.getLong(0x418)

        val sceSys = File(gameDir, "sce_sys").apply { mkdirs() }
        var dk3: ByteArray? = null
        var ekpfs: ByteArray? = null

        val table = source.read(tableOffset, entryCount * 32)
        for (i in 0 until entryCount) {
            val raw = table.copyOfRange(i * 32, i * 32 + 32)
            val entry = be(raw)
            val id = entry.getInt(0)
            val offset = entry.getInt(16).toLong() and 0xFFFFFFFFL
            val size = entry.getInt(20)
            val name = PkgTables.entryNames[id] ?: continue
            var data = source.read(offset, size)
            when (id) {
                0x10 -> {
                    // entry_keys: seed digest, 7 digests, then 7 RSA-encrypted keys; key 3 is DK3.
                    val key3 = data.copyOfRange(32 + 7 * 32 + 3 * 256, 32 + 7 * 32 + 4 * 256)
                    dk3 = rsaDecrypt(key3, PkgTables.DK3_MODULUS, PkgTables.DK3_PRIVATE_EXPONENT)
                }
                0x20 -> {
                    // image_key: AES-CBC with a key made from this entry and DK3, then RSA.
                    val key = dk3 ?: throw PkgException("The PKG has no entry keys.")
                    val imageKey = aesCbcDecrypt(entryKey(raw, key), data.copyOfRange(0, 256))
                    ekpfs = try {
                        rsaDecrypt(imageKey, PkgTables.FAKE_MODULUS, PkgTables.FAKE_PRIVATE_EXPONENT)
                    } catch (e: Exception) {
                        throw PkgException("This PKG is encrypted for a real console. Only fake PKGs (fPKG) can be installed.")
                    }
                }
                0x400, 0x401, 0x402, 0x403 -> {
                    // license and NP files are encrypted the same way as the image key.
                    val key = dk3
                    if (key != null) data = aesCbcDecrypt(entryKey(raw, key), data, size - size % 16).let { decrypted ->
                        if (decrypted.size == size) decrypted else decrypted + data.copyOfRange(decrypted.size, size)
                    }
                }
            }
            val out = File(sceSys, name)
            out.parentFile?.mkdirs()
            out.writeBytes(data)
        }

        val pfsKey = ekpfs ?: throw PkgException("The PKG has no image key.")
        val seed = source.read(pfsImageOffset + 0x370, 16)
        val image = PfsImage(source, pfsImageOffset, pfsImageSize, pfsKey, seed)
        image.extractAll(gameDir, isCancelled, onProgress)
    }

    private fun entryKey(rawEntry: ByteArray, dk3: ByteArray): ByteArray =
        MessageDigest.getInstance("SHA-256").digest(rawEntry + dk3)

    private fun aesCbcDecrypt(ivKey: ByteArray, data: ByteArray, length: Int = data.size): ByteArray {
        val cipher = Cipher.getInstance("AES/CBC/NoPadding")
        cipher.init(Cipher.DECRYPT_MODE, SecretKeySpec(ivKey.copyOfRange(16, 32), "AES"), IvParameterSpec(ivKey.copyOfRange(0, 16)))
        return cipher.doFinal(data, 0, length)
    }

    private fun rsaDecrypt(ciphertext: ByteArray, modulusHex: String, exponentHex: String): ByteArray {
        val spec = RSAPrivateKeySpec(BigInteger(modulusHex, 16), BigInteger(exponentHex, 16))
        val key = KeyFactory.getInstance("RSA").generatePrivate(spec)
        val cipher = Cipher.getInstance("RSA/ECB/PKCS1Padding")
        cipher.init(Cipher.DECRYPT_MODE, key)
        val plain = cipher.doFinal(ciphertext)
        if (plain.size < 32) throw PkgException("Unexpected key size in the PKG.")
        return plain.copyOfRange(0, 32)
    }

    private fun be(bytes: ByteArray) = ByteBuffer.wrap(bytes).order(ByteOrder.BIG_ENDIAN)

    /**
     * The game's file system inside the PKG: an AES-XTS encrypted image holding a PFSC container
     * (64 KiB blocks, each zlib-compressed or stored), which holds a plain PFS image.
     */
    private class PfsImage(
        private val source: PkgSource,
        private val imageOffset: Long,
        private val imageSize: Long,
        ekpfs: ByteArray,
        seed: ByteArray,
    ) {
        private val dataCipher: Cipher
        private val tweakCipher: Cipher
        private val pfscOffset: Long
        private val sectorMap: LongArray
        private val inflater = Inflater()
        // Last block read (directory and inode lookups hit the same block repeatedly).
        // Declared before init, which already reads blocks.
        private var cachedIndex = -1
        private var cachedBlock = ByteArray(0)
        private val inodeCount: Long
        private val superRoot: Int

        init {
            // HMAC-SHA256(EKPFS, 1 || seed): first half tweak key, second half data key.
            val mac = Mac.getInstance("HmacSHA256")
            mac.init(SecretKeySpec(ekpfs, "HmacSHA256"))
            val digest = mac.doFinal(byteArrayOf(1, 0, 0, 0) + seed)
            tweakCipher = Cipher.getInstance("AES/ECB/NoPadding").apply {
                init(Cipher.ENCRYPT_MODE, SecretKeySpec(digest.copyOfRange(0, 16), "AES"))
            }
            dataCipher = Cipher.getInstance("AES/ECB/NoPadding").apply {
                init(Cipher.DECRYPT_MODE, SecretKeySpec(digest.copyOfRange(16, 32), "AES"))
            }

            var found = -1L
            var probe = 0x20000L
            while (probe + 4 <= imageSize) {
                if (le(readDecrypted(probe, 4)).int == PFSC_MAGIC) {
                    found = probe
                    break
                }
                probe += 0x10000
            }
            if (found < 0) throw PkgException("Could not find the game data in the PKG (no PFSC image).")
            pfscOffset = found

            val pfsc = le(readDecrypted(pfscOffset, 0x30))
            val blockSize = pfsc.getLong(0x10)
            val blockOffsets = pfsc.getLong(0x18)
            val dataLength = pfsc.getLong(0x28)
            if (blockSize != PFS_BLOCK.toLong()) throw PkgException("Unsupported PFS block size $blockSize.")
            val blocks = (dataLength / blockSize).toInt()
            val map = le(readDecrypted(pfscOffset + blockOffsets, (blocks + 1) * 8))
            sectorMap = LongArray(blocks + 1) { map.getLong(it * 8) }

            val superblock = le(readBlock(0))
            inodeCount = superblock.getLong(0x30)
            superRoot = superblock.getLong(0x48).toInt()
        }

        private class Node(val name: String, val ino: Int, val type: Int)
        private class Inode(val size: Long, val blocks: Int, val location: Int)
        private class FileJob(val file: File, val inode: Inode)

        fun extractAll(dir: File, isCancelled: () -> Boolean, onProgress: (Long, Long, String) -> Unit) {
            val uroot = listDir(superRoot).firstOrNull { it.name == "uroot" && it.type == TYPE_DIR }
                ?: throw PkgException("The PKG's file system has no root folder.")
            val jobs = ArrayList<FileJob>()
            collect(uroot.ino, dir, jobs, 0)
            val total = jobs.sumOf { it.inode.size }
            var done = 0L
            for (job in jobs) {
                if (isCancelled()) throw PkgException("Cancelled.")
                onProgress(done, total, job.file.name)
                job.file.parentFile?.mkdirs()
                FileOutputStream(job.file).use { out ->
                    var remaining = job.inode.size
                    for (b in 0 until job.inode.blocks) {
                        if (remaining <= 0) break
                        val data = readBlock(job.inode.location + b)
                        val n = minOf(remaining, data.size.toLong()).toInt()
                        out.write(data, 0, n)
                        remaining -= n
                        done += n
                        if (b % 64 == 63) {
                            if (isCancelled()) throw PkgException("Cancelled.")
                            onProgress(done, total, job.file.name)
                        }
                    }
                }
            }
            onProgress(total, total, "")
        }

        private fun collect(dirIno: Int, outDir: File, jobs: MutableList<FileJob>, depth: Int) {
            if (depth > 64) throw PkgException("The PKG's folders nest too deeply.")
            outDir.mkdirs()
            val base = outDir.canonicalPath + File.separator
            for (node in listDir(dirIno)) {
                if (node.name.isEmpty() || node.name == "." || node.name == ".." || node.name.contains('/')) continue
                val target = File(outDir, node.name)
                if (!target.canonicalPath.startsWith(base)) continue
                when (node.type) {
                    TYPE_DIR -> collect(node.ino, target, jobs, depth + 1)
                    TYPE_FILE -> jobs.add(FileJob(target, inode(node.ino)))
                }
            }
        }

        private fun inode(ino: Int): Inode {
            if (ino < 0 || ino >= inodeCount) throw PkgException("Bad inode $ino in the PKG.")
            val perBlock = PFS_BLOCK / INODE_SIZE
            val block = le(readBlock(1 + ino / perBlock))
            val base = (ino % perBlock) * INODE_SIZE
            return Inode(
                size = block.getLong(base + 8),
                blocks = block.getInt(base + 96),
                location = block.getInt(base + 100),
            )
        }

        private fun listDir(ino: Int): List<Node> {
            val dir = inode(ino)
            val nodes = ArrayList<Node>()
            for (b in 0 until dir.blocks) {
                val data = readBlock(dir.location + b)
                val buf = le(data)
                var p = 0
                while (p + 16 <= data.size) {
                    val childIno = buf.getInt(p)
                    val type = buf.getInt(p + 4)
                    val nameLength = buf.getInt(p + 8)
                    val entrySize = buf.getInt(p + 12)
                    if (entrySize <= 0 || nameLength < 0 || p + 16 + nameLength > data.size) break
                    // "." and ".." can point at inode 0 (the super-root); only a real entry with
                    // inode 0 ends the list.
                    if (type != TYPE_CURRENT && type != TYPE_PARENT) {
                        if (childIno == 0) break
                        nodes.add(Node(String(data, p + 16, nameLength, Charsets.UTF_8), childIno, type))
                    }
                    p += entrySize
                }
            }
            return nodes
        }

        /** One 64 KiB block of the inner PFS image. */
        fun readBlock(index: Int): ByteArray {
            if (index == cachedIndex) return cachedBlock
            if (index < 0 || index + 1 >= sectorMap.size) throw PkgException("Block $index is outside the PKG's file system.")
            val start = sectorMap[index]
            val length = (sectorMap[index + 1] - start).toInt()
            val stored = readDecrypted(pfscOffset + start, length)
            val block = when {
                length == PFS_BLOCK -> stored
                length < PFS_BLOCK -> {
                    val out = ByteArray(PFS_BLOCK)
                    inflater.reset()
                    inflater.setInput(stored)
                    var n = 0
                    while (n < PFS_BLOCK && !inflater.finished()) {
                        val got = inflater.inflate(out, n, PFS_BLOCK - n)
                        if (got == 0 && (inflater.needsInput() || inflater.needsDictionary())) break
                        n += got
                    }
                    out
                }
                else -> throw PkgException("Bad block size $length in the PKG.")
            }
            cachedIndex = index
            cachedBlock = block
            return block
        }

        /** Decrypts [length] bytes at [offset] in the PFS image (AES-XTS, 4 KiB sectors). */
        fun readDecrypted(offset: Long, length: Int): ByteArray {
            val first = offset / XTS_SECTOR
            val last = (offset + length - 1) / XTS_SECTOR
            val sectors = (last - first + 1).toInt()
            val data = source.read(imageOffset + first * XTS_SECTOR, sectors * XTS_SECTOR)

            // Tweak of each sector: AES(tweak key, sector number), then multiplied by x per block.
            val sectorNumbers = ByteArray(sectors * 16)
            val numbers = le(sectorNumbers)
            for (s in 0 until sectors) numbers.putLong(s * 16, first + s)
            val tweaks0 = tweakCipher.doFinal(sectorNumbers)
            val tweaks = ByteArray(data.size)
            val t = ByteArray(16)
            for (s in 0 until sectors) {
                System.arraycopy(tweaks0, s * 16, t, 0, 16)
                var p = s * XTS_SECTOR
                val end = p + XTS_SECTOR
                while (p < end) {
                    System.arraycopy(t, 0, tweaks, p, 16)
                    xtsMultiply(t)
                    p += 16
                }
            }
            for (i in data.indices) data[i] = (data[i].toInt() xor tweaks[i].toInt()).toByte()
            val plain = dataCipher.doFinal(data)
            for (i in plain.indices) plain[i] = (plain[i].toInt() xor tweaks[i].toInt()).toByte()

            val skip = (offset - first * XTS_SECTOR).toInt()
            return if (skip == 0 && length == plain.size) plain else plain.copyOfRange(skip, skip + length)
        }

        private fun xtsMultiply(t: ByteArray) {
            var carry = 0
            for (k in 0 until 16) {
                val v = t[k].toInt() and 0xFF
                t[k] = ((v shl 1) or carry).toByte()
                carry = v ushr 7
            }
            if (carry != 0) t[0] = (t[0].toInt() xor 0x87).toByte()
        }

        private fun le(bytes: ByteArray) = ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN)
    }
}
