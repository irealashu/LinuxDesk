package com.example.linux

import android.content.Context
import android.net.Uri
import android.os.StatFs
import android.provider.OpenableColumns
import android.system.Os
import java.io.BufferedInputStream
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.zip.ZipEntry
import java.util.zip.ZipInputStream
import java.util.zip.ZipOutputStream

data class LinuxFileEntry(
    val name: String,
    val virtualPath: String,
    val realFile: File,
    val isDirectory: Boolean,
    val sizeBytes: Long,
    val lastModified: Long,
    val permissions: String,
    val extension: String,
    val symlinkTarget: String? = null
)

data class StorageStats(
    val totalBytes: Long,
    val usedBytes: Long,
    val freeBytes: Long,
    val rootFsBytes: Long
)

class LinuxFilesystem(private val context: Context) {

    val rootDir: File = File(context.filesDir, "linux_rootfs")
    val homeDir: File = File(rootDir, "home/ubuntu")
    val desktopDir: File = File(homeDir, "Desktop")
    val documentsDir: File = File(homeDir, "Documents")
    val downloadsDir: File = File(homeDir, "Downloads")
    val musicDir: File = File(homeDir, "Music")
    val picturesDir: File = File(homeDir, "Pictures")
    val videosDir: File = File(homeDir, "Videos")
    val projectsDir: File = File(homeDir, "Projects")
    val trashDir: File = File(homeDir, ".local/share/Trash")
    val localBinDir: File = File(rootDir, "usr/local/bin")
    val etcDir: File = File(rootDir, "etc")
    val mntAndroidDir: File = File(rootDir, "mnt/android")
    val tmpDir: File = File(rootDir, "tmp")
    val logDir: File = File(rootDir, "var/log")

    companion object {
        const val ROOT_VIRTUAL = "/"
        const val HOME_VIRTUAL = "/home/ubuntu"
        const val DESKTOP_VIRTUAL = "/home/ubuntu/Desktop"
        const val DOCUMENTS_VIRTUAL = "/home/ubuntu/Documents"
        const val DOWNLOADS_VIRTUAL = "/home/ubuntu/Downloads"
        const val MUSIC_VIRTUAL = "/home/ubuntu/Music"
        const val PICTURES_VIRTUAL = "/home/ubuntu/Pictures"
        const val VIDEOS_VIRTUAL = "/home/ubuntu/Videos"
        const val PROJECTS_VIRTUAL = "/home/ubuntu/Projects"
        const val TRASH_VIRTUAL = "/home/ubuntu/.local/share/Trash"
        const val MNT_ANDROID_VIRTUAL = "/mnt/android"
    }

    @Volatile
    private var cachedRootFsSizeBytes: Long = -1L

    @Volatile
    private var cachedRootFsSizeTimestampMs: Long = 0L

    init {
        initializeRootFs()
    }

    fun initializeRootFs() {
        val sentinel = File(etcDir, ".linuxdesk_rootfs_seeded_v2")
        if (sentinel.exists() && homeDir.isDirectory && desktopDir.isDirectory) {
            return
        }
        val dirs = listOf(
            rootDir,
            homeDir,
            desktopDir,
            documentsDir,
            downloadsDir,
            musicDir,
            picturesDir,
            videosDir,
            projectsDir,
            trashDir,
            localBinDir,
            etcDir,
            File(etcDir, "apt"),
            mntAndroidDir,
            File(rootDir, "usr/share/applications"),
            File(homeDir, ".local/share/applications"),
            tmpDir,
            logDir
        )
        dirs.forEach { if (!it.exists()) it.mkdirs() }

        seedFileIfMissing(
            File(etcDir, "os-release"),
            """
            PRETTY_NAME="Ubuntu LinuxDesk 24.04 LTS (LinuxCore OS)"
            NAME="Ubuntu LinuxDesk"
            VERSION_ID="24.04"
            VERSION="24.04 LTS (Noble Touch)"
            ID=ubuntu
            HOME_URL="https://ubuntu.com/"
            """.trimIndent()
        )
        seedFileIfMissing(File(etcDir, "hostname"), "linuxdesk\n")
        seedFileIfMissing(
            File(etcDir, "passwd"),
            "root:x:0:0:root:/root:/system/bin/sh\nubuntu:x:1000:1000:Ubuntu User:/home/ubuntu:/system/bin/sh\n"
        )
        seedFileIfMissing(
            File(etcDir, "motd"),
            "Welcome to LinuxDesk 24.04 LTS (GNU/Linux on Android)\n * Type 'help' for commands, 'neofetch' for system info, or 'apt list' for packages.\n"
        )
        seedFileIfMissing(
            File(homeDir, ".bashrc"),
            """
            # ~/.bashrc: executed by LinuxDesk interactive shells
            export USER=ubuntu
            export HOSTNAME=linuxdesk
            export EDITOR=gedit
            export TERM=xterm-256color
            export COLORTERM=truecolor
            alias ll='ls -la'
            alias cls='clear'
            """.trimIndent()
        )
        seedFileIfMissing(
            File(documentsDir, "Welcome.md"),
            """
            # Welcome to LinuxDesk (LinuxCore OS)

            Your full Ubuntu-style Linux workspace running natively on Android without root.

            ## Quick Start
            - **Terminal**: Real POSIX shell with 24-bit Truecolor, pinch-to-zoom, and Extra Keys (`CTRL`, `ALT`, `ESC`, `TAB`). Try `neofetch`, `uname -a`, `ls -la`, or `apt list`.
            - **Files**: Explore `/`, `/home/ubuntu`, `~/Projects`, and `/mnt/android` with POSIX permissions, symlinks, archive extraction, and Android import.
            - **Code Editor**: Multi-tab editor with syntax highlighting for Bash, Python, C/C++, Kotlin, JSON & Markdown, live Find/Replace, Markdown Preview, and one-tap **Run in Terminal**.
            - **Software Center**: Install CLI tools via `apt` or download full ARM64 Linux distro RootFS archives with SHA-256 verification.
            - **System Monitor**: Live `/proc/stat`, `/proc/meminfo`, `/proc/net/tcp` listening ports, and process controls.

            ```bash
            #!/system/bin/sh
            neofetch
            sh ~/Projects/hello.sh
            ```
            """.trimIndent()
        )
        seedFileIfMissing(
            File(projectsDir, "hello.sh"),
            """
            #!/system/bin/sh
            # LinuxDesk Sample Shell Script
            echo "========================================"
            echo "  Hello from LinuxDesk (LinuxCore OS)!  "
            echo "========================================"
            echo "Kernel : $(uname -sr)"
            echo "Arch   : $(uname -m)"
            echo "Date   : $(date)"
            echo "PWD    : $(pwd)"
            echo ""
            ls -la
            """.trimIndent()
        )
        seedFileIfMissing(
            File(projectsDir, "sysinfo.sh"),
            """
            #!/system/bin/sh
            # Inspect live Linux kernel /proc telemetry
            echo "--- CPU Cores ---"
            grep -c ^processor /proc/cpuinfo 2>/dev/null || echo "N/A"
            echo "--- Memory (/proc/meminfo) ---"
            head -n 5 /proc/meminfo
            echo "--- Uptime ---"
            cat /proc/uptime
            echo "--- Disk Usage ---"
            df -h .
            """.trimIndent()
        )
        seedFileIfMissing(
            File(projectsDir, "sample.py"),
            """
            #!/usr/bin/env python3
            # Sample Python script for syntax highlighting & PRoot Python runtime
            import platform
            import os

            def main():
                print(f"LinuxCore OS on {platform.machine()} ({platform.release()})")
                for entry in sorted(os.listdir(".")):
                    print(f"  - {entry}")

            if __name__ == "__main__":
                main()
            """.trimIndent()
        )
        seedFileIfMissing(
            File(documentsDir, "linux_cheatsheet.txt"),
            """
            LINUXDESK SHELL CHEATSHEET
            ==========================
            ls -la               List files with POSIX permissions & symlinks
            cd ~/Projects        Navigate to your Projects directory
            sh hello.sh          Execute a shell script on the Linux kernel
            gedit Welcome.md     Open a file directly in the GUI Code Editor
            neofetch             Display live Linux kernel & hardware summary
            apt list             List available installable CLI packages
            apt install cowsay   Install a real CLI tool into /usr/local/bin
            free -h              Show real device RAM memory usage
            ps                   Show running processes
            curl https://...     Perform a real HTTP GET request
            clear                Clear terminal screen (or Ctrl+L)
            """.trimIndent()
        )
        val syslog = File(logDir, "syslog")
        if (!syslog.exists()) {
            val stamp = SimpleDateFormat("MMM dd HH:mm:ss", Locale.US).format(Date())
            syslog.writeText(
                "$stamp linuxdesk kernel: LinuxCore rootfs mounted at /home/ubuntu\n" +
                    "$stamp linuxdesk systemd[1]: Reached target Graphical Desktop Shell.\n"
            )
        }
        runCatching { File(etcDir, ".linuxdesk_rootfs_seeded_v2").writeText("ok\n") }
    }

    private fun seedFileIfMissing(file: File, content: String) {
        if (!file.exists()) {
            file.parentFile?.mkdirs()
            file.writeText(content)
            if (file.extension == "sh") {
                file.setExecutable(true)
            }
        }
    }

    fun normalizeVirtualPath(rawPath: String, currentDir: String = HOME_VIRTUAL): String {
        val trimmed = rawPath.trim()
        val expanded = when {
            trimmed.isEmpty() -> currentDir
            trimmed == "~" -> HOME_VIRTUAL
            trimmed.startsWith("~/") -> "$HOME_VIRTUAL/${trimmed.removePrefix("~/")}"
            trimmed.startsWith("/") -> trimmed
            else -> "$currentDir/$trimmed"
        }
        val parts = ArrayDeque<String>()
        expanded.split("/").forEach { segment ->
            when (segment) {
                "", "." -> Unit
                ".." -> if (parts.isNotEmpty()) parts.removeLast()
                else -> parts.addLast(segment)
            }
        }
        return "/" + parts.joinToString("/")
    }

    fun resolveToRealFile(virtualPath: String, currentDir: String = HOME_VIRTUAL): File {
        val norm = normalizeVirtualPath(virtualPath, currentDir)
        if (norm == "/") return rootDir
        val relative = norm.removePrefix("/")
        val candidate = File(rootDir, relative)
        val canonicalRoot = rootDir.canonicalFile
        val canonicalCandidate = runCatching { candidate.canonicalFile }.getOrDefault(candidate)
        val rootPrefix = canonicalRoot.path.trimEnd(File.separatorChar) + File.separator
        val isInside = canonicalCandidate.path == canonicalRoot.path || canonicalCandidate.path.startsWith(rootPrefix)
        return if (isInside) candidate else homeDir
    }

    fun toVirtualPath(realFile: File): String {
        val rootPath = rootDir.canonicalPath
        val targetPath = runCatching { realFile.canonicalPath }.getOrDefault(realFile.absolutePath)
        if (targetPath == rootPath) return "/"
        return if (targetPath.startsWith("$rootPath/")) {
            targetPath.removePrefix(rootPath)
        } else {
            HOME_VIRTUAL
        }
    }

    fun displayPromptPath(virtualPath: String): String {
        return when {
            virtualPath == HOME_VIRTUAL -> "~"
            virtualPath.startsWith("$HOME_VIRTUAL/") -> "~" + virtualPath.removePrefix(HOME_VIRTUAL)
            else -> virtualPath
        }
    }

    fun listDirectory(virtualPath: String, showHidden: Boolean = false): List<LinuxFileEntry> {
        val dir = resolveToRealFile(virtualPath)
        if (!dir.exists() || !dir.isDirectory) return emptyList()
        val children = dir.listFiles() ?: return emptyList()
        return children
            .filter { showHidden || !it.name.startsWith(".") }
            .sortedWith(compareByDescending<File> { it.isDirectory }.thenBy { it.name.lowercase(Locale.US) })
            .map { toEntry(it) }
    }

    fun listRecentFiles(limit: Int = 25): List<LinuxFileEntry> {
        val results = mutableListOf<File>()
        fun walk(dir: File, depth: Int) {
            if (depth > 4) return
            dir.listFiles()?.forEach { f ->
                if (f.name.startsWith(".")) return@forEach
                val isSym = runCatching { java.nio.file.Files.isSymbolicLink(f.toPath()) }.getOrDefault(false)
                if (isSym) return@forEach
                if (f.isDirectory) walk(f, depth + 1) else results.add(f)
            }
        }
        walk(homeDir, 0)
        return results
            .sortedByDescending { it.lastModified() }
            .take(limit)
            .map { toEntry(it) }
    }

    fun toEntry(file: File): LinuxFileEntry {
        val symlink = runCatching { Os.readlink(file.absolutePath) }.getOrNull()
        val perms = buildString {
            append(
                when {
                    symlink != null -> 'l'
                    file.isDirectory -> 'd'
                    else -> '-'
                }
            )
            append(if (file.canRead()) 'r' else '-')
            append(if (file.canWrite()) 'w' else '-')
            append(if (file.canExecute()) 'x' else '-')
            append("r-xr-x")
        }
        return LinuxFileEntry(
            name = file.name,
            virtualPath = toVirtualPath(file),
            realFile = file,
            isDirectory = file.isDirectory,
            sizeBytes = if (file.isDirectory) (file.listFiles()?.size?.toLong() ?: 0L) else file.length(),
            lastModified = file.lastModified(),
            permissions = perms,
            extension = file.extension.lowercase(Locale.US),
            symlinkTarget = symlink
        )
    }

    fun createFolder(parentVirtualPath: String, name: String): Result<LinuxFileEntry> {
        val clean = sanitizeFileName(name)
        if (clean.isEmpty()) return Result.failure(IllegalArgumentException("Invalid folder name"))
        val target = File(resolveToRealFile(parentVirtualPath), clean)
        if (target.exists()) return Result.failure(IllegalStateException("Folder already exists"))
        return if (target.mkdirs()) Result.success(toEntry(target))
        else Result.failure(IllegalStateException("Could not create folder"))
    }

    fun createFile(parentVirtualPath: String, name: String, content: String = ""): Result<LinuxFileEntry> {
        val clean = sanitizeFileName(name)
        if (clean.isEmpty()) return Result.failure(IllegalArgumentException("Invalid file name"))
        val target = File(resolveToRealFile(parentVirtualPath), clean)
        if (target.exists()) return Result.failure(IllegalStateException("File already exists"))
        return runCatching {
            target.parentFile?.mkdirs()
            target.writeText(content)
            if (target.extension == "sh") target.setExecutable(true)
            toEntry(target)
        }
    }

    fun readText(virtualPath: String): Result<String> = runCatching {
        val file = resolveToRealFile(virtualPath)
        if (!file.exists() || file.isDirectory) error("File not found: $virtualPath")
        file.readText()
    }

    fun writeText(virtualPath: String, content: String): Result<LinuxFileEntry> = runCatching {
        val file = resolveToRealFile(virtualPath)
        file.parentFile?.mkdirs()
        file.writeText(content)
        if (file.extension == "sh") file.setExecutable(true)
        toEntry(file)
    }

    fun rename(virtualPath: String, newName: String): Result<LinuxFileEntry> {
        val clean = sanitizeFileName(newName)
        if (clean.isEmpty()) return Result.failure(IllegalArgumentException("Invalid name"))
        val source = resolveToRealFile(virtualPath)
        val dest = File(source.parentFile ?: homeDir, clean)
        if (dest.exists()) return Result.failure(IllegalStateException("Target name already exists"))
        return if (source.renameTo(dest)) Result.success(toEntry(dest))
        else Result.failure(IllegalStateException("Rename failed"))
    }

    fun copyOrMove(sourceVirtualPath: String, destDirVirtualPath: String, move: Boolean): Result<LinuxFileEntry> {
        val source = resolveToRealFile(sourceVirtualPath)
        val destDir = resolveToRealFile(destDirVirtualPath)
        if (!source.exists() || !destDir.isDirectory) {
            return Result.failure(IllegalArgumentException("Invalid source or destination"))
        }
        var dest = File(destDir, source.name)
        var counter = 1
        while (dest.exists()) {
            val base = source.nameWithoutExtension
            val ext = if (source.extension.isNotEmpty()) ".${source.extension}" else ""
            dest = File(destDir, "${base}_$counter$ext")
            counter++
        }
        return runCatching {
            if (move) {
                if (!source.renameTo(dest)) {
                    source.copyRecursively(dest, overwrite = true)
                    source.deleteRecursively()
                }
            } else {
                source.copyRecursively(dest, overwrite = true)
            }
            toEntry(dest)
        }
    }

    fun extractArchive(archiveVirtualPath: String): Result<String> = runCatching {
        val archive = resolveToRealFile(archiveVirtualPath)
        if (!archive.exists() || archive.isDirectory) error("Archive not found")
        val targetFolderName = archive.name
            .removeSuffix(".tar.gz")
            .removeSuffix(".tgz")
            .removeSuffix(".tar.xz")
            .removeSuffix(".zip")
            .ifBlank { "extracted" }
        val destDir = File(archive.parentFile ?: homeDir, targetFolderName).apply { mkdirs() }
        val canonicalDest = destDir.canonicalPath
        val destPrefix = canonicalDest.trimEnd(File.separatorChar) + File.separator

        fun isInsideDest(file: File): Boolean {
            val c = runCatching { file.canonicalPath }.getOrDefault(file.absolutePath)
            return c == canonicalDest || c.startsWith(destPrefix)
        }

        when {
            archive.name.endsWith(".zip", ignoreCase = true) -> {
                ZipInputStream(BufferedInputStream(FileInputStream(archive))).use { zis ->
                    var entry = zis.nextEntry
                    while (entry != null) {
                        val outFile = File(destDir, entry.name)
                        if (isInsideDest(outFile)) {
                            if (entry.isDirectory) {
                                outFile.mkdirs()
                            } else {
                                outFile.parentFile?.mkdirs()
                                FileOutputStream(outFile).use { fos -> zis.copyTo(fos) }
                            }
                        }
                        zis.closeEntry()
                        entry = zis.nextEntry
                    }
                }
            }

            archive.name.endsWith(".tar.gz", true) || archive.name.endsWith(".tgz", true) ||
                archive.name.endsWith(".tar", true) || archive.name.endsWith(".tar.xz", true) -> {
                BufferedInputStream(FileInputStream(archive), 64 * 1024).use { bis ->
                    val tarStream = when {
                        archive.name.endsWith(".tar.xz", true) -> org.tukaani.xz.XZInputStream(bis)
                        archive.name.endsWith(".tar.gz", true) || archive.name.endsWith(".tgz", true) ->
                            java.util.zip.GZIPInputStream(bis, 32 * 1024)
                        else -> bis
                    }
                    tarStream.use { ts ->
                        extractPlainTarStream(ts, destDir, ::isInsideDest)
                    }
                }
            }

            else -> error("Unsupported archive format: ${archive.name}")
        }
        toVirtualPath(destDir)
    }

    private fun extractPlainTarStream(
        input: java.io.InputStream,
        destDir: File,
        isInsideDest: (File) -> Boolean
    ) {
        val header = ByteArray(512)
        val buf = ByteArray(32 * 1024)
        var longNameOverride: String? = null

        fun readFullyOrEof(target: ByteArray, len: Int): Boolean {
            var offset = 0
            while (offset < len) {
                val n = input.read(target, offset, len - offset)
                if (n <= 0) return false
                offset += n
            }
            return true
        }

        fun skipBytes(count: Long) {
            var rem = count
            while (rem > 0L) {
                val n = input.read(buf, 0, minOf(rem, buf.size.toLong()).toInt())
                if (n <= 0) break
                rem -= n
            }
        }

        while (readFullyOrEof(header, 512)) {
            if (header.all { it == 0.toByte() }) break
            val rawName = String(header, 0, 100, Charsets.UTF_8).trimEnd('\u0000')
            val prefix = String(header, 345, 155, Charsets.UTF_8).trimEnd('\u0000')
            val sizeStr = String(header, 124, 12, Charsets.US_ASCII).trim('\u0000', ' ')
            val size = sizeStr.toLongOrNull(8) ?: 0L
            val typeFlag = header[156].toInt().toChar()

            if (typeFlag == 'L') {
                val data = ByteArray(size.toInt().coerceIn(0, 65536))
                readFullyOrEof(data, data.size)
                longNameOverride = String(data, Charsets.UTF_8).trimEnd('\u0000')
                val pad = (512 - (size % 512)) % 512
                skipBytes(pad)
                continue
            }

            val fullName = longNameOverride ?: if (prefix.isNotEmpty()) "$prefix/$rawName" else rawName
            longNameOverride = null
            val cleanRel = fullName.removePrefix("./").trimStart('/')
            val outFile = if (cleanRel.isNotEmpty() && com.example.linux.runtime.RootFsPathUtils.isSafeRelativeTarPath(cleanRel)) {
                File(destDir, cleanRel)
            } else null

            val pad = (512 - (size % 512)) % 512
            if (outFile == null || !isInsideDest(outFile)) {
                skipBytes(size + pad)
                continue
            }

            when (typeFlag) {
                '5' -> {
                    outFile.mkdirs()
                    skipBytes(size + pad)
                }
                '0', '\u0000' -> {
                    outFile.parentFile?.mkdirs()
                    FileOutputStream(outFile).use { fos ->
                        var rem = size
                        while (rem > 0L) {
                            val chunk = input.read(buf, 0, minOf(rem, buf.size.toLong()).toInt())
                            if (chunk <= 0) break
                            fos.write(buf, 0, chunk)
                            rem -= chunk
                        }
                    }
                    skipBytes(pad)
                }
                else -> skipBytes(size + pad)
            }
        }
    }

    fun compressToZip(sourceVirtualPath: String): Result<LinuxFileEntry> = runCatching {
        val source = resolveToRealFile(sourceVirtualPath)
        if (!source.exists()) error("Source not found")
        val parent = source.parentFile ?: homeDir
        var zipFile = File(parent, "${source.name}.zip")
        var idx = 1
        while (zipFile.exists()) {
            zipFile = File(parent, "${source.name}_$idx.zip")
            idx++
        }
        ZipOutputStream(FileOutputStream(zipFile)).use { zos ->
            fun addEntry(file: File, entryName: String) {
                if (file.isDirectory) {
                    val dirEntry = if (entryName.endsWith("/")) entryName else "$entryName/"
                    zos.putNextEntry(ZipEntry(dirEntry))
                    zos.closeEntry()
                    file.listFiles()?.forEach { child ->
                        addEntry(child, "$dirEntry${child.name}")
                    }
                } else {
                    zos.putNextEntry(ZipEntry(entryName))
                    FileInputStream(file).use { fis -> fis.copyTo(zos) }
                    zos.closeEntry()
                }
            }
            addEntry(source, source.name)
        }
        toEntry(zipFile)
    }

    fun setPermissions(
        virtualPath: String,
        readable: Boolean,
        writable: Boolean,
        executable: Boolean
    ): Result<LinuxFileEntry> = runCatching {
        val file = resolveToRealFile(virtualPath)
        if (!file.exists()) error("File not found")
        file.setReadable(readable, false)
        file.setWritable(writable, false)
        file.setExecutable(executable, false)
        val ownerBits = (if (readable) 4 else 0) + (if (writable) 2 else 0) + (if (executable) 1 else 0)
        val otherBits = (if (readable) 4 else 0) + (if (executable) 1 else 0)
        val mode = (ownerBits shl 6) or (otherBits shl 3) or otherBits
        runCatching { Os.chmod(file.absolutePath, mode) }
        toEntry(file)
    }

    fun searchFiles(query: String, baseDirVirtualPath: String = HOME_VIRTUAL, limit: Int = 50): List<LinuxFileEntry> {
        val q = query.trim().lowercase(Locale.US)
        if (q.isEmpty()) return emptyList()
        val base = resolveToRealFile(baseDirVirtualPath)
        if (!base.exists() || !base.isDirectory) return emptyList()
        val hits = mutableListOf<File>()
        fun walk(dir: File, depth: Int) {
            if (depth > 6 || hits.size >= limit) return
            dir.listFiles()?.forEach { child ->
                if (hits.size >= limit) return
                if (child.name.lowercase(Locale.US).contains(q)) {
                    hits.add(child)
                }
                if (child.isDirectory && child.name != ".local") {
                    walk(child, depth + 1)
                }
            }
        }
        walk(base, 0)
        return hits.map { toEntry(it) }
    }

    fun moveToTrash(virtualPath: String): Result<Unit> = runCatching {
        val source = resolveToRealFile(virtualPath)
        if (!source.exists()) error("Item not found")
        if (source.canonicalPath.startsWith(trashDir.canonicalPath)) {
            source.deleteRecursively()
        } else {
            var dest = File(trashDir, source.name)
            var idx = 1
            while (dest.exists()) {
                dest = File(trashDir, "${source.name}_$idx")
                idx++
            }
            if (!source.renameTo(dest)) {
                source.copyRecursively(dest, overwrite = true)
                source.deleteRecursively()
            }
        }
    }

    fun restoreFromTrash(virtualPath: String): Result<LinuxFileEntry> {
        return copyOrMove(virtualPath, HOME_VIRTUAL, move = true)
    }

    fun emptyTrash() {
        trashDir.listFiles()?.forEach { it.deleteRecursively() }
    }

    fun resetRootFs() {
        rootDir.deleteRecursively()
        initializeRootFs()
    }

    fun importUriToDirectory(uri: Uri, targetDirVirtualPath: String): Result<LinuxFileEntry> = runCatching {
        val resolver = context.contentResolver
        var displayName = "imported_${System.currentTimeMillis()}"
        resolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { cursor ->
            if (cursor.moveToFirst()) {
                val col = cursor.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                if (col >= 0) {
                    val queried = cursor.getString(col)
                    if (!queried.isNullOrBlank()) displayName = sanitizeFileName(queried)
                }
            }
        }
        val destDir = resolveToRealFile(targetDirVirtualPath)
        destDir.mkdirs()
        var dest = File(destDir, displayName)
        var n = 1
        while (dest.exists()) {
            val base = dest.nameWithoutExtension
            val ext = dest.extension
            dest = if (ext.isNotEmpty()) {
                File(destDir, "${base}_$n.$ext")
            } else {
                File(destDir, "${base}_$n")
            }
            n++
        }
        resolver.openInputStream(uri)?.use { input ->
            dest.outputStream().use { output -> input.copyTo(output, bufferSize = 64 * 1024) }
        } ?: error("Unable to open selected file")
        invalidateStorageCache()
        toEntry(dest)
    }

    fun invalidateStorageCache() {
        cachedRootFsSizeTimestampMs = 0L
    }

    fun getStorageStats(forceRecomputeRootFs: Boolean = false): StorageStats {
        val stat = StatFs(rootDir.absolutePath)
        val total = stat.totalBytes
        val free = stat.availableBytes
        val used = (total - free).coerceAtLeast(0L)
        val nowMs = System.currentTimeMillis()
        val rootFsSize = if (!forceRecomputeRootFs &&
            cachedRootFsSizeBytes >= 0L &&
            nowMs - cachedRootFsSizeTimestampMs < 60_000L
        ) {
            cachedRootFsSizeBytes
        } else {
            val distrosDir = File(context.filesDir, "distros")
            val instancesDir = File(context.filesDir, "instances")
            val computed = computeFolderSize(rootDir) +
                computeFolderSize(distrosDir) +
                computeFolderSize(instancesDir)
            cachedRootFsSizeBytes = computed
            cachedRootFsSizeTimestampMs = nowMs
            computed
        }
        return StorageStats(
            totalBytes = total,
            usedBytes = used,
            freeBytes = free,
            rootFsBytes = rootFsSize
        )
    }

    private fun computeFolderSize(file: File): Long {
        if (!file.exists()) return 0L
        val isSymlink = runCatching {
            java.nio.file.Files.isSymbolicLink(file.toPath())
        }.getOrDefault(false)
        if (isSymlink) return 0L
        if (file.isFile) return file.length()
        return file.listFiles()?.sumOf { computeFolderSize(it) } ?: 0L
    }

    private fun sanitizeFileName(raw: String): String =
        raw.trim().replace("/", "_").replace("\u0000", "")
}

fun formatBytes(bytes: Long): String {
    if (bytes < 1024L) return "$bytes B"
    val kb = bytes / 1024.0
    if (kb < 1024.0) return String.format(Locale.US, "%.1f KB", kb)
    val mb = kb / 1024.0
    if (mb < 1024.0) return String.format(Locale.US, "%.1f MB", mb)
    val gb = mb / 1024.0
    return String.format(Locale.US, "%.2f GB", gb)
}
