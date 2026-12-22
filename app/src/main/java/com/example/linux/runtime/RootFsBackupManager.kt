package com.example.linux.runtime

import android.content.Context
import android.net.Uri
import android.system.Os
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.tukaani.xz.LZMA2Options
import org.tukaani.xz.XZInputStream
import org.tukaani.xz.XZOutputStream
import java.io.BufferedInputStream
import java.io.BufferedOutputStream
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.io.InputStream
import java.io.OutputStream
import java.nio.file.Files
import java.nio.file.LinkOption
import java.nio.file.Paths
import java.util.zip.GZIPInputStream

data class BackupExportResult(
    val entriesArchived: Int,
    val uncompressedBytes: Long
)

data class BackupRestoreResult(
    val entriesRestored: Int,
    val rootfsDir: File
)

/**
 * Streaming `.tar.xz` RootFS Backup & Restore engine for LinuxDesk instances:
 * - Writes POSIX USTAR + PAX extended headers (handles long paths & symlink targets > 100 bytes)
 * - Preserves regular files, directories, POSIX executable/permission modes, and symlinks without dereferencing
 * - Excludes transient virtual/runtime mountpoints (`proc/`, `sys/`, `dev/`, `tmp/`, `run/`)
 * - Uses LZMA2 preset 3 via `org.tukaani.xz.XZOutputStream` for fast, memory-safe compression on mobile ARM64
 * - Restores `.tar.xz`, `.tar.gz`, and `.tar` archives with strict path-traversal guards
 */
object RootFsBackupManager {

    private val EXCLUDED_TOP_DIRS = setOf("proc", "sys", "dev", "tmp", "run")
    private const val TAR_BLOCK = 512

    fun shouldExcludeRelativePath(relPath: String): Boolean {
        val clean = relPath.trimStart('/').removePrefix("./")
        if (clean.isEmpty() || clean == ".") return true
        val firstSegment = clean.substringBefore('/')
        return firstSegment in EXCLUDED_TOP_DIRS
    }

    suspend fun exportToSafUri(
        context: Context,
        rootfsDir: File,
        destUri: Uri,
        compressionPreset: Int = 3,
        onProgress: (entriesCount: Int, currentPath: String) -> Unit = { _, _ -> }
    ): Result<BackupExportResult> = withContext(Dispatchers.IO) {
        runCatching {
            val out = context.contentResolver.openOutputStream(destUri, "wt")
                ?: throw IllegalStateException("Unable to open destination backup URI for writing")
            out.use { rawOut ->
                exportToTarXz(
                    rootfsDir = rootfsDir,
                    outputStream = rawOut,
                    compressionPreset = compressionPreset,
                    onProgress = onProgress
                )
            }
        }
    }

    /**
     * Streams [rootfsDir] into [outputStream] as a `.tar.xz` archive (caller owns closing [outputStream]).
     */
    fun exportToTarXz(
        rootfsDir: File,
        outputStream: OutputStream,
        compressionPreset: Int = 3,
        onProgress: (entriesCount: Int, currentPath: String) -> Unit = { _, _ -> }
    ): BackupExportResult {
        require(rootfsDir.exists() && rootfsDir.isDirectory) {
            "RootFS directory does not exist: ${rootfsDir.absolutePath}"
        }
        val options = LZMA2Options(compressionPreset.coerceIn(0, 6))
        var entries = 0
        var totalBytes = 0L

        val bufferedOut = BufferedOutputStream(outputStream, 128 * 1024)
        val ioBuf = ByteArray(128 * 1024)
        val zeroBlock = ByteArray(TAR_BLOCK * 2)
        XZOutputStream(bufferedOut, options).use { xzOut ->
            val rootPath = rootfsDir.toPath()

            fun walk(dir: File, relPrefix: String) {
                val children = dir.listFiles()?.sortedBy { it.name } ?: return
                for (child in children) {
                    val relPath = if (relPrefix.isEmpty()) child.name else "$relPrefix/${child.name}"
                    if (shouldExcludeRelativePath(relPath)) continue

                    val childPath = child.toPath()
                    val isSymlink = runCatching { Files.isSymbolicLink(childPath) }.getOrDefault(false)

                    if (isSymlink) {
                        val target = readSymlinkTarget(child) ?: continue
                        writeTarEntryHeader(
                            out = xzOut,
                            name = relPath,
                            typeFlag = '2'.code.toByte(),
                            size = 0L,
                            mode = 0b111_111_111, // 0777
                            mtimeSec = (child.lastModified() / 1000L).coerceAtLeast(0L),
                            linkName = target
                        )
                        entries++
                        if (entries % 80 == 0) onProgress(entries, relPath)
                    } else if (Files.isDirectory(childPath, LinkOption.NOFOLLOW_LINKS)) {
                        val dirEntryName = if (relPath.endsWith("/")) relPath else "$relPath/"
                        val mode = readPosixMode(child, defaultMode = 0b111_101_101) // 0755
                        writeTarEntryHeader(
                            out = xzOut,
                            name = dirEntryName,
                            typeFlag = '5'.code.toByte(),
                            size = 0L,
                            mode = mode,
                            mtimeSec = (child.lastModified() / 1000L).coerceAtLeast(0L),
                            linkName = ""
                        )
                        entries++
                        if (entries % 80 == 0) onProgress(entries, relPath)
                        walk(child, relPath)
                    } else if (Files.isRegularFile(childPath, LinkOption.NOFOLLOW_LINKS)) {
                        val fileLen = runCatching { Files.size(childPath) }.getOrDefault(child.length()).coerceAtLeast(0L)
                        val mode = readPosixMode(
                            child,
                            defaultMode = if (child.canExecute()) 0b111_101_101 else 0b110_100_100
                        )
                        writeTarEntryHeader(
                            out = xzOut,
                            name = relPath,
                            typeFlag = '0'.code.toByte(),
                            size = fileLen,
                            mode = mode,
                            mtimeSec = (child.lastModified() / 1000L).coerceAtLeast(0L),
                            linkName = ""
                        )
                        if (fileLen > 0L) {
                            FileInputStream(child).use { fis ->
                                var remaining = fileLen
                                while (remaining > 0L) {
                                    val toRead = minOf(ioBuf.size.toLong(), remaining).toInt()
                                    val n = fis.read(ioBuf, 0, toRead)
                                    if (n <= 0) break
                                    xzOut.write(ioBuf, 0, n)
                                    remaining -= n
                                }
                                while (remaining > 0L) {
                                    val chunk = minOf(zeroBlock.size.toLong(), remaining).toInt()
                                    xzOut.write(zeroBlock, 0, chunk)
                                    remaining -= chunk
                                }
                            }
                            val pad = ((TAR_BLOCK - (fileLen % TAR_BLOCK)) % TAR_BLOCK).toInt()
                            if (pad > 0) xzOut.write(zeroBlock, 0, pad)
                        }
                        totalBytes += fileLen
                        entries++
                        if (entries % 80 == 0) onProgress(entries, relPath)
                    }
                }
            }

            // Touch rootPath to keep lint clean on unused local
            if (Files.exists(rootPath)) {
                walk(rootfsDir, "")
            }

            // Standard TAR end-of-archive marker: two 512-byte zero blocks
            xzOut.write(zeroBlock)
            xzOut.finish()
        }
        bufferedOut.flush()
        return BackupExportResult(entriesArchived = entries, uncompressedBytes = totalBytes)
    }

    suspend fun restoreFromSafUri(
        context: Context,
        srcUri: Uri,
        targetRootfsDir: File,
        onProgress: (entriesCount: Int, currentPath: String) -> Unit = { _, _ -> }
    ): Result<BackupRestoreResult> = withContext(Dispatchers.IO) {
        runCatching {
            val input = context.contentResolver.openInputStream(srcUri)
                ?: throw IllegalStateException("Cannot open selected backup archive")
            input.use { rawIn ->
                restoreFromStream(rawIn, targetRootfsDir, onProgress)
            }
        }
    }

    /**
     * Auto-detects `.tar.xz`, `.tar.gz`, or raw `.tar` by magic bytes and extracts safely into [targetRootfsDir].
     */
    fun restoreFromStream(
        inputStream: InputStream,
        targetRootfsDir: File,
        onProgress: (entriesCount: Int, currentPath: String) -> Unit = { _, _ -> }
    ): BackupRestoreResult {
        val bis = BufferedInputStream(inputStream, 128 * 1024)
        bis.mark(16)
        val magic = ByteArray(6)
        val nRead = bis.read(magic)
        bis.reset()

        val tarStream: InputStream = when {
            nRead >= 6 &&
                magic[0] == 0xFD.toByte() && magic[1] == '7'.code.toByte() &&
                magic[2] == 'z'.code.toByte() && magic[3] == 'X'.code.toByte() &&
                magic[4] == 'Z'.code.toByte() && magic[5] == 0x00.toByte() -> XZInputStream(bis)
            nRead >= 2 &&
                magic[0] == 0x1F.toByte() && magic[1] == 0x8B.toByte() -> GZIPInputStream(bis, 64 * 1024)
            else -> bis
        }

        if (targetRootfsDir.exists()) {
            deleteDirectoryRecursive(targetRootfsDir)
        }
        targetRootfsDir.mkdirs()

        var extracted = 0
        val header = ByteArray(TAR_BLOCK)
        var pendingLongName: String? = null
        var pendingLongLink: String? = null
        var pendingPax: Map<String, String> = emptyMap()
        val copyBuf = ByteArray(128 * 1024)
        val rootCanonical = targetRootfsDir.canonicalFile

        tarStream.use { stream ->
            while (true) {
                val got = readFully(stream, header, 0, TAR_BLOCK)
                if (got < TAR_BLOCK) break
                if (header.all { it == 0.toByte() }) break

                val typeFlag = header[156].toInt().toChar()
                val rawName = readTarString(header, 0, 100)
                val prefix = readTarString(header, 345, 155)
                val baseName = if (prefix.isNotEmpty()) "$prefix/$rawName" else rawName
                val rawLink = readTarString(header, 157, 100)
                val size = parseTarOctal(header, 124, 12)
                val mode = parseTarOctal(header, 100, 8).toInt() and 0xFFF

                when (typeFlag) {
                    'L' -> {
                        val payload = readExactAndPad(stream, size)
                        pendingLongName = String(payload, Charsets.UTF_8).trimEnd('\u0000')
                        continue
                    }
                    'K' -> {
                        val payload = readExactAndPad(stream, size)
                        pendingLongLink = String(payload, Charsets.UTF_8).trimEnd('\u0000')
                        continue
                    }
                    'x' -> {
                        val payload = readExactAndPad(stream, size)
                        pendingPax = RootFsPathUtils.parsePaxHeaders(payload)
                        continue
                    }
                    'g' -> {
                        readExactAndPad(stream, size)
                        continue
                    }
                }

                val entryName = (pendingPax["path"] ?: pendingLongName ?: baseName)
                    .trimStart('/')
                    .removePrefix("./")
                val linkTarget = pendingPax["linkpath"] ?: pendingLongLink ?: rawLink
                val entrySize = pendingPax["size"]?.toLongOrNull() ?: size
                pendingLongName = null
                pendingLongLink = null
                pendingPax = emptyMap()

                if (entryName.isEmpty() || entryName == "." || !RootFsPathUtils.isSafeRelativeTarPath(entryName)) {
                    skipExactAndPad(stream, entrySize)
                    continue
                }

                val outFile = File(targetRootfsDir, entryName)
                val parentCanonical = outFile.parentFile?.canonicalFile
                if (parentCanonical != null && !parentCanonical.path.startsWith(rootCanonical.path)) {
                    skipExactAndPad(stream, entrySize)
                    continue
                }

                when (typeFlag) {
                    '5' -> {
                        outFile.mkdirs()
                        applyModeBestEffort(outFile, mode)
                    }
                    '2' -> {
                        outFile.parentFile?.mkdirs()
                        RootFsPathUtils.deletePathOrSymlink(outFile)
                        createSymlinkBestEffort(outFile, linkTarget)
                    }
                    '1' -> {
                        outFile.parentFile?.mkdirs()
                        RootFsPathUtils.deletePathOrSymlink(outFile)
                        val hardSrc = File(targetRootfsDir, linkTarget.trimStart('/').removePrefix("./"))
                        if (RootFsPathUtils.isSafeRelativeTarPath(linkTarget.trimStart('/').removePrefix("./")) && hardSrc.exists()) {
                            runCatching { Files.createLink(outFile.toPath(), hardSrc.toPath()) }
                                .onFailure { runCatching { hardSrc.copyTo(outFile, overwrite = true) } }
                        }
                    }
                    '0', '\u0000' -> {
                        outFile.parentFile?.mkdirs()
                        RootFsPathUtils.deletePathOrSymlink(outFile)
                        FileOutputStream(outFile).use { fos ->
                            var remaining = entrySize
                            while (remaining > 0L) {
                                val toRead = minOf(copyBuf.size.toLong(), remaining).toInt()
                                val n = stream.read(copyBuf, 0, toRead)
                                if (n <= 0) break
                                fos.write(copyBuf, 0, n)
                                remaining -= n
                            }
                        }
                        val pad = ((TAR_BLOCK - (entrySize % TAR_BLOCK)) % TAR_BLOCK).toInt()
                        if (pad > 0) skipFully(stream, pad.toLong())
                        applyModeBestEffort(outFile, mode)
                    }
                    else -> skipExactAndPad(stream, entrySize)
                }

                extracted++
                if (extracted % 80 == 0) onProgress(extracted, entryName)
            }
        }

        // Recreate standard mountpoint directories excluded during export
        val pkgMgr = RootFsPathUtils.detectPackageManager(targetRootfsDir)
        RootFsPathUtils.ensurePRootPackageManagerConfig(targetRootfsDir, pkgMgr)

        return BackupRestoreResult(entriesRestored = extracted, rootfsDir = targetRootfsDir)
    }

    private fun writeTarEntryHeader(
        out: OutputStream,
        name: String,
        typeFlag: Byte,
        size: Long,
        mode: Int,
        mtimeSec: Long,
        linkName: String
    ) {
        val nameBytes = name.toByteArray(Charsets.UTF_8)
        val linkBytes = linkName.toByteArray(Charsets.UTF_8)

        // Emit POSIX PAX extended header whenever name > 100 bytes, linkName > 100 bytes, or non-ASCII
        val needsPax = nameBytes.size > 100 || linkBytes.size > 100 ||
            nameBytes.any { it.toInt() < 0 } || linkBytes.any { it.toInt() < 0 }

        if (needsPax) {
            val paxPayload = ByteArrayOutputStream()
            if (nameBytes.size > 100 || nameBytes.any { it.toInt() < 0 }) {
                paxPayload.write(buildPaxRecord("path", name))
            }
            if (linkName.isNotEmpty() && (linkBytes.size > 100 || linkBytes.any { it.toInt() < 0 })) {
                paxPayload.write(buildPaxRecord("linkpath", linkName))
            }
            val paxBytes = paxPayload.toByteArray()
            val paxName = "PaxHeaders.0/${name.takeLast(60)}"
            out.write(buildUstarHeaderBlock(paxName, 'x'.code.toByte(), paxBytes.size.toLong(), 0b110_100_100, mtimeSec, ""))
            out.write(paxBytes)
            val pad = (TAR_BLOCK - (paxBytes.size % TAR_BLOCK)) % TAR_BLOCK
            if (pad > 0) out.write(ByteArray(pad))
        }

        out.write(
            buildUstarHeaderBlock(
                name = name.take(100),
                typeFlag = typeFlag,
                size = size,
                mode = mode,
                mtimeSec = mtimeSec,
                linkName = linkName.take(100)
            )
        )
    }

    private fun buildPaxRecord(key: String, value: String): ByteArray {
        val body = " $key=$value\n".toByteArray(Charsets.UTF_8)
        var len = body.size + 1
        while (true) {
            val lenStr = len.toString()
            val total = lenStr.length + body.size
            if (total == len) {
                return lenStr.toByteArray(Charsets.US_ASCII) + body
            }
            len = total
        }
    }

    private fun buildUstarHeaderBlock(
        name: String,
        typeFlag: Byte,
        size: Long,
        mode: Int,
        mtimeSec: Long,
        linkName: String
    ): ByteArray {
        val block = ByteArray(TAR_BLOCK)
        writeAscii(block, 0, 100, name)
        writeOctal(block, 100, 8, mode.toLong() and 0xFFF)
        writeOctal(block, 108, 8, 0L) // uid
        writeOctal(block, 116, 8, 0L) // gid
        writeOctal(block, 124, 12, size.coerceAtLeast(0L))
        writeOctal(block, 136, 12, mtimeSec.coerceAtLeast(0L))
        // Checksum field filled with spaces while computing checksum
        for (i in 148 until 156) block[i] = ' '.code.toByte()
        block[156] = typeFlag
        writeAscii(block, 157, 100, linkName)
        writeAscii(block, 257, 6, "ustar")
        block[263] = '0'.code.toByte()
        block[264] = '0'.code.toByte()
        writeAscii(block, 265, 32, "root")
        writeAscii(block, 297, 32, "root")

        var checksum = 0L
        for (b in block) checksum += (b.toInt() and 0xFF)
        val chkStr = checksum.toString(8).padStart(6, '0')
        for (i in 0 until 6) block[148 + i] = chkStr[i].code.toByte()
        block[154] = 0
        block[155] = ' '.code.toByte()
        return block
    }

    private fun writeAscii(buf: ByteArray, offset: Int, maxLen: Int, value: String) {
        val bytes = value.toByteArray(Charsets.UTF_8)
        val count = minOf(bytes.size, maxLen)
        System.arraycopy(bytes, 0, buf, offset, count)
    }

    private fun writeOctal(buf: ByteArray, offset: Int, width: Int, value: Long) {
        val digits = value.toString(8).padStart(width - 1, '0').takeLast(width - 1)
        for (i in digits.indices) buf[offset + i] = digits[i].code.toByte()
        buf[offset + width - 1] = 0
    }

    private fun readSymlinkTarget(file: File): String? {
        return runCatching { Files.readSymbolicLink(file.toPath()).toString() }
            .recoverCatching { Os.readlink(file.absolutePath) }
            .getOrNull()
    }

    private fun readPosixMode(file: File, defaultMode: Int): Int {
        return runCatching { Os.lstat(file.absolutePath).st_mode and 0xFFF }
            .recoverCatching {
                val perms = Files.getPosixFilePermissions(file.toPath(), LinkOption.NOFOLLOW_LINKS)
                var m = 0
                if (java.nio.file.attribute.PosixFilePermission.OWNER_READ in perms) m = m or 0b100_000_000
                if (java.nio.file.attribute.PosixFilePermission.OWNER_WRITE in perms) m = m or 0b010_000_000
                if (java.nio.file.attribute.PosixFilePermission.OWNER_EXECUTE in perms) m = m or 0b001_000_000
                if (java.nio.file.attribute.PosixFilePermission.GROUP_READ in perms) m = m or 0b000_100_000
                if (java.nio.file.attribute.PosixFilePermission.GROUP_WRITE in perms) m = m or 0b000_010_000
                if (java.nio.file.attribute.PosixFilePermission.GROUP_EXECUTE in perms) m = m or 0b000_001_000
                if (java.nio.file.attribute.PosixFilePermission.OTHERS_READ in perms) m = m or 0b000_000_100
                if (java.nio.file.attribute.PosixFilePermission.OTHERS_WRITE in perms) m = m or 0b000_000_010
                if (java.nio.file.attribute.PosixFilePermission.OTHERS_EXECUTE in perms) m = m or 0b000_000_001
                m
            }
            .getOrDefault(defaultMode)
    }

    private fun applyModeBestEffort(file: File, mode: Int) {
        if (mode <= 0) return
        runCatching { Os.chmod(file.absolutePath, mode) }
            .onFailure {
                if ((mode and 0b001_000_000) != 0) {
                    runCatching { file.setExecutable(true, false) }
                }
            }
    }

    private fun createSymlinkBestEffort(linkFile: File, target: String) {
        runCatching { Files.createSymbolicLink(linkFile.toPath(), Paths.get(target)) }
            .onFailure { runCatching { Os.symlink(target, linkFile.absolutePath) } }
    }

    private fun readTarString(buf: ByteArray, offset: Int, len: Int): String {
        var end = offset
        val limit = (offset + len).coerceAtMost(buf.size)
        while (end < limit && buf[end] != 0.toByte()) end++
        return String(buf, offset, end - offset, Charsets.UTF_8).trim()
    }

    private fun parseTarOctal(buf: ByteArray, offset: Int, len: Int): Long {
        val raw = readTarString(buf, offset, len).trim()
        if (raw.isEmpty()) return 0L
        return raw.toLongOrNull(8) ?: 0L
    }

    private fun readFully(stream: InputStream, buf: ByteArray, offset: Int, len: Int): Int {
        var total = 0
        while (total < len) {
            val n = stream.read(buf, offset + total, len - total)
            if (n <= 0) break
            total += n
        }
        return total
    }

    private fun readExactAndPad(stream: InputStream, size: Long): ByteArray {
        val capped = size.coerceIn(0L, 4L * 1024L * 1024L).toInt()
        val data = ByteArray(capped)
        readFully(stream, data, 0, capped)
        val pad = ((TAR_BLOCK - (size % TAR_BLOCK)) % TAR_BLOCK).toInt()
        if (pad > 0) skipFully(stream, pad.toLong())
        return data
    }

    private fun skipExactAndPad(stream: InputStream, size: Long) {
        if (size <= 0L) return
        val pad = (TAR_BLOCK - (size % TAR_BLOCK)) % TAR_BLOCK
        skipFully(stream, size + pad)
    }

    private fun skipFully(stream: InputStream, bytes: Long) {
        var remaining = bytes
        val trash = ByteArray(8192)
        while (remaining > 0L) {
            val skipped = stream.skip(remaining)
            if (skipped > 0L) {
                remaining -= skipped
            } else {
                val n = stream.read(trash, 0, minOf(trash.size.toLong(), remaining).toInt())
                if (n <= 0) break
                remaining -= n
            }
        }
    }

    private fun deleteDirectoryRecursive(dir: File) {
        val children = dir.listFiles()
        if (children != null) {
            for (child in children) {
                val isSym = runCatching { Files.isSymbolicLink(child.toPath()) }.getOrDefault(false)
                if (!isSym && child.isDirectory) {
                    deleteDirectoryRecursive(child)
                } else {
                    RootFsPathUtils.deletePathOrSymlink(child)
                }
            }
        }
        RootFsPathUtils.deletePathOrSymlink(dir)
    }
}
