package com.example.linux.runtime

import java.io.File
import java.nio.file.Files
import java.nio.file.LinkOption
import java.nio.file.StandardCopyOption

/**
 * Pure-Kotlin utilities for parsing per-instance PRoot configuration fields,
 * computing real rootfs disk usage without following symlinks, and safely cloning
 * rootfs directory trees while preserving POSIX symlinks and executable permissions.
 */
object InstanceConfigUtils {

    /**
     * Parses newline- or semicolon-separated extra bind specs (e.g. `/sdcard/Projects:/mnt/projects`).
     * Rejects blank lines, comment lines starting with `#`, and specs containing null bytes.
     */
    fun parseExtraBinds(raw: String): List<String> {
        return raw.lineSequence()
            .flatMap { it.splitToSequence(';') }
            .map { it.trim() }
            .filter { line ->
                line.isNotEmpty() &&
                    !line.startsWith("#") &&
                    !line.contains('\u0000') &&
                    line.startsWith("/")
            }
            .distinct()
            .toList()
    }

    /**
     * Parses newline-separated `KEY=VALUE` pairs for custom guest environment variables.
     * Enforces valid POSIX variable names and blocks host linker variables (`LD_LIBRARY_PATH`, `LD_PRELOAD`).
     */
    fun parseCustomEnvVars(raw: String): Map<String, String> {
        val result = linkedMapOf<String, String>()
        val keyRegex = Regex("^[A-Za-z_][A-Za-z0-9_]*$")
        raw.lineSequence().forEach { line ->
            val trimmed = line.trim()
            if (trimmed.isEmpty() || trimmed.startsWith("#")) return@forEach
            val eqIdx = trimmed.indexOf('=')
            if (eqIdx <= 0) return@forEach
            val key = trimmed.substring(0, eqIdx).trim()
            val value = trimmed.substring(eqIdx + 1).trim()
            if (key == "LD_LIBRARY_PATH" || key == "LD_PRELOAD") return@forEach
            if (keyRegex.matches(key)) {
                result[key] = value
            }
        }
        return result
    }

    /**
     * Generates a filesystem-safe instance ID slug from a user-supplied name and timestamp.
     */
    fun buildInstanceId(baseDistroId: String, displayName: String, suffix: Long = System.currentTimeMillis()): String {
        val cleanBase = baseDistroId.lowercase().replace(Regex("[^a-z0-9._-]"), "-").trim('-').ifBlank { "linux" }
        val cleanName = displayName.lowercase().replace(Regex("[^a-z0-9]+"), "-").trim('-').take(20)
        val shortTime = (suffix % 100_000L).toString()
        return if (cleanName.isNotEmpty()) "${cleanBase}-${cleanName}-${shortTime}" else "${cleanBase}-${shortTime}"
    }

    /**
     * Computes actual disk usage of a rootfs directory without following symbolic links
     * (preventing infinite recursion on guest `/proc` or circular symlinks).
     */
    fun computeDirectorySizeBytes(dir: File): Long {
        if (!dir.exists()) return 0L
        var total = 0L
        val stack = ArrayDeque<File>()
        stack.add(dir)
        while (stack.isNotEmpty()) {
            val current = stack.removeLast()
            val isSymlink = runCatching { Files.isSymbolicLink(current.toPath()) }.getOrDefault(false)
            if (isSymlink) continue
            if (current.isDirectory) {
                current.listFiles()?.forEach { child -> stack.add(child) }
            } else {
                total += current.length().coerceAtLeast(0L)
            }
        }
        return total
    }

    /**
     * Clones a rootfs directory tree into [destDir], recreating symbolic links verbatim
     * and preserving file executable permissions.
     */
    fun copyDirectoryPreservingSymlinks(
        sourceDir: File,
        destDir: File,
        onProgress: ((copiedFiles: Int) -> Unit)? = null
    ): Result<Long> = runCatching {
        require(sourceDir.exists() && sourceDir.isDirectory) {
            "Source rootfs does not exist: ${sourceDir.absolutePath}"
        }
        destDir.mkdirs()

        var copiedFiles = 0
        var totalBytes = 0L
        val stack = ArrayDeque<Pair<File, File>>()
        stack.add(sourceDir to destDir)

        while (stack.isNotEmpty()) {
            val (src, dst) = stack.removeLast()
            val srcPath = src.toPath()
            val dstPath = dst.toPath()

            if (Files.isSymbolicLink(srcPath)) {
                val target = Files.readSymbolicLink(srcPath)
                dst.parentFile?.mkdirs()
                RootFsPathUtils.deletePathOrSymlink(dst)
                Files.createSymbolicLink(dstPath, target)
                copiedFiles++
                if (copiedFiles % 250 == 0) onProgress?.invoke(copiedFiles)
                continue
            }

            if (src.isDirectory) {
                dst.mkdirs()
                src.listFiles()?.forEach { child ->
                    stack.add(child to File(dst, child.name))
                }
            } else if (Files.isRegularFile(srcPath, LinkOption.NOFOLLOW_LINKS)) {
                dst.parentFile?.mkdirs()
                Files.copy(srcPath, dstPath, StandardCopyOption.REPLACE_EXISTING, LinkOption.NOFOLLOW_LINKS)
                if (src.canExecute()) {
                    dst.setExecutable(true, false)
                }
                totalBytes += src.length().coerceAtLeast(0L)
                copiedFiles++
                if (copiedFiles % 250 == 0) onProgress?.invoke(copiedFiles)
            }
        }
        onProgress?.invoke(copiedFiles)
        totalBytes
    }
}
