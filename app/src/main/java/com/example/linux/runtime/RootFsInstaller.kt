package com.example.linux.runtime

import android.content.Context
import android.net.Uri
import android.system.Os
import com.example.domain.model.LinuxDistro
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOn
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.BufferedInputStream
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.io.InputStream
import java.nio.file.Files
import java.nio.file.LinkOption
import java.security.MessageDigest
import java.util.concurrent.TimeUnit
import java.util.zip.GZIPInputStream
import org.tukaani.xz.XZInputStream

import android.os.StatFs
import java.util.TimeZone
import kotlinx.coroutines.CancellationException

sealed class RootFsInstallProgress {
    data class Downloading(
        val downloadedBytes: Long,
        val totalBytes: Long,
        val percent: Float,
        val bytesPerSec: Long = 0L,
        val etaSeconds: Long = -1L
    ) : RootFsInstallProgress()

    data class VerifyingChecksum(val computedSha256: String) : RootFsInstallProgress()

    data class Extracting(val currentEntry: String, val extractedCount: Int) : RootFsInstallProgress()

    data class Configuring(val step: String) : RootFsInstallProgress()

    data class Completed(val rootfsDir: File, val sha256: String) : RootFsInstallProgress()

    data class Failed(val reason: String) : RootFsInstallProgress()
}

/**
 * Symlink-aware path helpers for Linux RootFS inspection.
 * Critical on Android: guest symlinks like `/bin/sh -> /bin/busybox` (Alpine) or
 * `/bin -> usr/bin` (Ubuntu 24.04) look like broken/dangling symlinks from Android's host
 * filesystem perspective, causing `File.exists()` to return `false`. Using `NOFOLLOW_LINKS`
 * and `Os.lstat()` accurately detects symlinks without dereferencing guest absolute targets.
 */
object RootFsPathUtils {

    fun entryExistsOrSymlink(file: File): Boolean {
        if (file.exists()) return true
        val nioExists = runCatching {
            Files.exists(file.toPath(), LinkOption.NOFOLLOW_LINKS)
        }.getOrDefault(false)
        if (nioExists) return true
        return runCatching {
            Os.lstat(file.absolutePath)
            true
        }.getOrDefault(false)
    }

    fun hasValidRootFsShell(dir: File): Boolean {
        val candidates = listOf(
            "bin/bash",
            "usr/bin/bash",
            "bin/ash",
            "usr/bin/ash",
            "bin/zsh",
            "usr/bin/zsh",
            "bin/dash",
            "usr/bin/dash",
            "bin/sh",
            "usr/bin/sh",
            "bin/busybox",
            "usr/bin/busybox"
        )
        return candidates.any { rel -> entryExistsOrSymlink(File(dir, rel)) }
    }

    fun detectDefaultShell(rootfs: File): String = when {
        entryExistsOrSymlink(File(rootfs, "bin/bash")) -> "/bin/bash"
        entryExistsOrSymlink(File(rootfs, "usr/bin/bash")) -> "/usr/bin/bash"
        entryExistsOrSymlink(File(rootfs, "bin/zsh")) -> "/bin/zsh"
        entryExistsOrSymlink(File(rootfs, "usr/bin/zsh")) -> "/usr/bin/zsh"
        entryExistsOrSymlink(File(rootfs, "bin/ash")) -> "/bin/ash"
        entryExistsOrSymlink(File(rootfs, "usr/bin/ash")) -> "/usr/bin/ash"
        entryExistsOrSymlink(File(rootfs, "bin/dash")) -> "/bin/dash"
        entryExistsOrSymlink(File(rootfs, "usr/bin/dash")) -> "/usr/bin/dash"
        entryExistsOrSymlink(File(rootfs, "bin/sh")) -> "/bin/sh"
        entryExistsOrSymlink(File(rootfs, "usr/bin/sh")) -> "/usr/bin/sh"
        entryExistsOrSymlink(File(rootfs, "bin/busybox")) -> "/bin/busybox"
        else -> "/bin/sh"
    }

    fun detectPackageManager(rootfs: File): String = when {
        entryExistsOrSymlink(File(rootfs, "sbin/apk")) ||
            entryExistsOrSymlink(File(rootfs, "usr/bin/apk")) ||
            File(rootfs, "etc/apk").exists() -> "apk"
        entryExistsOrSymlink(File(rootfs, "usr/bin/apt-get")) ||
            entryExistsOrSymlink(File(rootfs, "usr/bin/apt")) ||
            File(rootfs, "etc/apt").exists() -> "apt"
        entryExistsOrSymlink(File(rootfs, "usr/bin/pacman")) ||
            File(rootfs, "etc/pacman.conf").exists() -> "pacman"
        entryExistsOrSymlink(File(rootfs, "usr/bin/xbps-install")) ||
            entryExistsOrSymlink(File(rootfs, "bin/xbps-install")) ||
            File(rootfs, "etc/xbps.d").exists() -> "xbps"
        entryExistsOrSymlink(File(rootfs, "usr/bin/dnf")) ||
            entryExistsOrSymlink(File(rootfs, "usr/bin/microdnf")) ||
            File(rootfs, "etc/dnf").exists() -> "dnf"
        entryExistsOrSymlink(File(rootfs, "usr/bin/zypper")) ||
            File(rootfs, "etc/zypp").exists() -> "zypper"
        entryExistsOrSymlink(File(rootfs, "usr/bin/emerge")) ||
            File(rootfs, "etc/portage").exists() -> "portage"
        entryExistsOrSymlink(File(rootfs, "usr/bin/tce-load")) -> "tce"
        else -> "generic"
    }

    fun isSafeRelativeTarPath(rawRelPath: String): Boolean {
        if (rawRelPath.isEmpty()) return false
        val segments = rawRelPath.split('/')
        return segments.none { it == ".." }
    }

    /**
     * Parses POSIX PAX extended header records (`<len> <key>=<value>\n`)
     * used by modern Ubuntu/Debian/Alpine tarballs for long paths and link targets.
     */
    fun parsePaxHeaders(data: ByteArray): Map<String, String> {
        val result = mutableMapOf<String, String>()
        var idx = 0
        while (idx < data.size) {
            var spaceIdx = idx
            while (spaceIdx < data.size && data[spaceIdx] != ' '.code.toByte()) {
                spaceIdx++
            }
            if (spaceIdx <= idx || spaceIdx >= data.size) break
            val recLen = String(data, idx, spaceIdx - idx, Charsets.US_ASCII).toIntOrNull() ?: break
            if (recLen <= 0 || idx + recLen > data.size) break
            val payloadStart = spaceIdx + 1
            var payloadEnd = idx + recLen
            if (payloadEnd > payloadStart && data[payloadEnd - 1] == '\n'.code.toByte()) {
                payloadEnd--
            }
            if (payloadEnd > payloadStart) {
                val record = String(data, payloadStart, payloadEnd - payloadStart, Charsets.UTF_8)
                val eqIdx = record.indexOf('=')
                if (eqIdx > 0) {
                    result[record.substring(0, eqIdx)] = record.substring(eqIdx + 1)
                }
            }
            idx += recLen
        }
        return result
    }

    fun deletePathOrSymlink(file: File) {
        runCatching { Files.deleteIfExists(file.toPath()) }
        runCatching { Os.remove(file.absolutePath) }
        runCatching { file.delete() }
    }

    private fun makeExecutable(file: File) {
        runCatching { Os.chmod(file.absolutePath, 0b111_101_101) } // 0755
        runCatching { file.setExecutable(true, false) }
    }

    private fun buildAptWrapperScript(realBinaryPath: String): String {
        val disableWarningLine = if (realBinaryPath == "/usr/bin/apt") {
            """set -- -o Apt::Cmd::Disable-Script-Warning=true "$@" """.trimEnd()
        } else {
            ""
        }
        return """
            #!/bin/sh
            # LinuxDesk PRoot APT wrapper:
            # 1. Auto-initializes empty package lists on first install/search/show/upgrade
            # 2. Suppresses non-TTY script warning and prevents [Y/n] Abort. over pipe shells
            REAL_BIN="$realBinaryPath"
            if [ ! -x "${'$'}REAL_BIN" ]; then
                REAL_BIN="/usr/bin/apt-get"
            fi
            CMD=""
            HAS_YES=0
            IS_SIMULATE=0
            SKIP_NEXT=0
            for arg in "${'$'}@"; do
                if [ "${'$'}SKIP_NEXT" = "1" ]; then
                    SKIP_NEXT=0
                    continue
                fi
                case "${'$'}arg" in
                    -o|-c|-t|--option|--config-file|--target-release) SKIP_NEXT=1 ;;
                    -y|--yes|--assume-yes) HAS_YES=1 ;;
                    -s|--simulate|--just-print|--dry-run|--recon|--no-act) IS_SIMULATE=1 ;;
                    -*) ;;
                    *)
                        if [ -z "${'$'}CMD" ]; then
                            CMD="${'$'}arg"
                        fi
                        ;;
                esac
            done

            case "${'$'}CMD" in
                install|search|show|policy|upgrade|full-upgrade|dist-upgrade|depends|rdepends)
                    HAS_LISTS=0
                    for f in /var/lib/apt/lists/*_Packages* /var/lib/apt/lists/*_InRelease /var/lib/apt/lists/*_Release; do
                        if [ -e "${'$'}f" ]; then
                            HAS_LISTS=1
                            break
                        fi
                    done
                    if [ "${'$'}HAS_LISTS" = "0" ]; then
                        echo "[LinuxDesk] Package index empty — running 'apt-get update' first..."
                        /usr/bin/apt-get update || exit ${'$'}?
                    fi
                    ;;
            esac

            $disableWarningLine
            if [ ! -t 0 ] && [ "${'$'}HAS_YES" = "0" ] && [ "${'$'}IS_SIMULATE" = "0" ]; then
                case "${'$'}CMD" in
                    install|upgrade|full-upgrade|dist-upgrade|remove|purge|autoremove|reinstall)
                        set -- -y "${'$'}@"
                        ;;
                esac
            fi

            exec "${'$'}REAL_BIN" "${'$'}@"
        """.trimIndent() + "\n"
    }

    /**
     * Ensures PRoot-essential APT/APK directories, permissions, sudo shim, and sandbox config exist
     * inside an already-extracted RootFS (safe to call both post-install and before every launch).
     */
    fun ensurePRootPackageManagerConfig(rootFs: File, packageManager: String) {
        val etc = File(rootFs, "etc").apply { mkdirs() }
        // Replace broken systemd-resolved symlink or missing/empty resolv.conf,
        // while preserving a valid real resolv.conf freshly synced by LinuxRuntimeManager.
        val resolv = File(etc, "resolv.conf")
        val isSymlink = runCatching { Files.isSymbolicLink(resolv.toPath()) }.getOrDefault(false)
        val hasValidResolv = !isSymlink && resolv.isFile && runCatching {
            resolv.readText().contains("nameserver ")
        }.getOrDefault(false)
        if (!hasValidResolv) {
            deletePathOrSymlink(resolv)
            runCatching {
                resolv.writeText("nameserver 1.1.1.1\nnameserver 8.8.8.8\nnameserver 9.9.9.9\n")
            }
        }

        val tmpDir = File(rootFs, "tmp").apply { mkdirs() }
        val varTmp = File(rootFs, "var/tmp").apply { mkdirs() }
        runCatching { Os.chmod(tmpDir.absolutePath, 0b1_111_111_111) } // 1777
        runCatching { Os.chmod(varTmp.absolutePath, 0b1_111_111_111) } // 1777

        listOf("dev", "proc", "sys", "run", "root", "mnt/android", "mnt/linuxdesk", "usr/local/bin").forEach {
            File(rootFs, it).mkdirs()
        }

        // Universal PRoot `sudo` shim: minimal rootfs tarballs omit sudo, and Android's nosuid /data
        // prevents setuid /usr/bin/sudo from working anyway. Because PRoot runs as UID 0 (-0),
        // executing directly via /usr/local/bin/sudo makes `sudo <cmd>` work on every Linux distro.
        val localBin = File(rootFs, "usr/local/bin").apply { mkdirs() }
        val sudoShim = File(localBin, "sudo")
        runCatching {
            sudoShim.writeText(
                """
                #!/bin/sh
                # LinuxDesk rootless PRoot sudo shim (container already runs as root UID 0)
                while [ ${'$'}# -gt 0 ]; do
                    case "${'$'}1" in
                        -u|-g|-C|-h|-p|-r|-t|-U) shift 2 2>/dev/null || shift ;;
                        -E|-H|-i|-s|-k|-K|-n|-b|-S|-v|-A|-P|-e|--preserve-env|--login|--shell) shift ;;
                        --) shift; break ;;
                        -*) shift ;;
                        *) break ;;
                    esac
                done
                if [ ${'$'}# -eq 0 ]; then
                    exec "${'$'}{SHELL:-/bin/sh}"
                fi
                exec "${'$'}@"
                """.trimIndent() + "\n"
            )
            makeExecutable(sudoShim)
        }

        // Critical PRoot fix for Ubuntu/Debian/Kali APT:
        // 1. Disable _apt privilege drop sandbox (fails under rootless PRoot with "setgroups failed")
        // 2. Pre-create partial/updates/triggers directories with writable permissions
        // 3. Ensure APT transport methods (/usr/lib/apt/methods/*) have +x executable bits
        // 4. Add dpkg force-unsafe-io & policy-rc.d (exit 101) so package postinst scripts succeed
        // 5. Install smart /usr/local/bin/apt & apt-get wrappers that auto-update empty indexes
        if (packageManager == "apt" || File(etc, "apt").exists()) {
            val aptConfDir = File(etc, "apt/apt.conf.d").apply { mkdirs() }
            runCatching {
                File(aptConfDir, "99linuxdesk-proot").writeText(
                    """
                    APT::Sandbox::User "root";
                    Acquire::http::Pipeline-Depth "0";
                    Acquire::http::Timeout "20";
                    Acquire::https::Timeout "20";
                    Acquire::Retries "3";
                    Acquire::Languages "none";
                    Dpkg::Options {
                       "--force-confdef";
                       "--force-confold";
                    };
                    """.trimIndent() + "\n"
                )
            }
            val dpkgConfDir = File(etc, "dpkg/dpkg.cfg.d").apply { mkdirs() }
            runCatching {
                File(dpkgConfDir, "99linuxdesk-proot").writeText("force-unsafe-io\n")
            }
            val usrSbin = File(rootFs, "usr/sbin")
            if (!entryExistsOrSymlink(usrSbin)) usrSbin.mkdirs()
            val policyRcD = File(usrSbin, "policy-rc.d")
            if (!entryExistsOrSymlink(policyRcD)) {
                runCatching {
                    policyRcD.writeText("#!/bin/sh\nexit 101\n")
                    makeExecutable(policyRcD)
                }
            }
            if (entryExistsOrSymlink(File(rootFs, "usr/bin/apt"))) {
                runCatching {
                    val aptWrapper = File(localBin, "apt")
                    aptWrapper.writeText(buildAptWrapperScript("/usr/bin/apt"))
                    makeExecutable(aptWrapper)
                }
            }
            if (entryExistsOrSymlink(File(rootFs, "usr/bin/apt-get"))) {
                runCatching {
                    val aptGetWrapper = File(localBin, "apt-get")
                    aptGetWrapper.writeText(buildAptWrapperScript("/usr/bin/apt-get"))
                    makeExecutable(aptGetWrapper)
                }
            }
            listOf(
                "var/lib/apt/lists/partial",
                "var/cache/apt/archives/partial",
                "var/lib/dpkg/updates",
                "var/lib/dpkg/triggers",
                "var/log/apt"
            ).forEach { rel ->
                val dir = File(rootFs, rel).apply { mkdirs() }
                runCatching { Os.chmod(dir.absolutePath, 0b111_101_101) } // 0755
            }
            val aptMethods = File(rootFs, "usr/lib/apt/methods")
            if (aptMethods.isDirectory) {
                aptMethods.listFiles()?.forEach { method ->
                    if (method.isFile) {
                        makeExecutable(method)
                    }
                }
            }
        }

        // Alpine Linux APK defaults
        if (packageManager == "apk" || File(etc, "apk").exists()) {
            File(rootFs, "var/cache/apk").mkdirs()
            File(rootFs, "lib/apk/db").mkdirs()
            val reposFile = File(etc, "apk/repositories")
            reposFile.parentFile?.mkdirs()
            if (!reposFile.exists() || runCatching { reposFile.readText().isBlank() }.getOrDefault(true)) {
                runCatching {
                    reposFile.writeText(
                        "https://dl-cdn.alpinelinux.org/alpine/v3.25/main\n" +
                            "https://dl-cdn.alpinelinux.org/alpine/v3.25/community\n"
                    )
                }
            }
            val guestBusybox = File(rootFs, "bin/busybox")
            if (guestBusybox.isFile) {
                runCatching { guestBusybox.setExecutable(true, false) }
            }
        }

        // Arch Linux pacman PRoot compatibility (CheckSpace & DownloadUser fail under rootless PRoot)
        val pacmanConf = File(etc, "pacman.conf")
        if (packageManager == "pacman" && pacmanConf.isFile) {
            runCatching {
                val original = pacmanConf.readText()
                var updated = original
                    .replace(Regex("(?m)^\\s*CheckSpace\\s*$"), "#CheckSpace")
                    .replace(Regex("(?m)^\\s*DownloadUser\\s*=.*$"), "#DownloadUser = alpm")
                if (!updated.contains("DisableSandbox")) {
                    updated = updated.replace("[options]", "[options]\nDisableSandbox")
                }
                if (updated != original) pacmanConf.writeText(updated)
            }
        }
    }
}

/**
 * Streaming RootFS Installer supporting:
 * 1. Architecture-aware ARM64 / x86_64 OkHttp downloads with live progress & SHA-256 verification.
 * 2. Pure-Kotlin in-process USTAR/GNU/PAX .tar.gz extractor (zero external execve/SELinux EACCES risk)
 *    with full POSIX symlink, hardlink, and permission preservation.
 * 3. Safe fallback to BusyBox / /system/bin/tar for .tar.xz and .tar.bz2 archives.
 * 4. Auto-flattening of single-wrapper archives (e.g. Kali NetHunter kali-arm64/ top folder).
 * 5. Automatic PRoot-ready post-install configuration (/etc/resolv.conf, hosts, apt/apk sandbox fixes).
 */
class RootFsInstaller(private val context: Context) {

    private val client = OkHttpClient.Builder()
        .connectTimeout(20, TimeUnit.SECONDS)
        .readTimeout(120, TimeUnit.SECONDS)
        .followRedirects(true)
        .build()

    private val ociPuller = OciRegistryPuller(client)

    private enum class ArchiveFormat {
        GZIP,
        XZ,
        BZIP2,
        ZSTD,
        TAR,
        UNKNOWN
    }

    private fun detectArchiveFormat(file: File): ArchiveFormat {
        val header = ByteArray(512)
        val read = runCatching {
            FileInputStream(file).use { it.read(header) }
        }.getOrDefault(0)
        if (read >= 2 && header[0] == 0x1F.toByte() && header[1] == 0x8B.toByte()) {
            return ArchiveFormat.GZIP
        }
        if (read >= 6 &&
            header[0] == 0xFD.toByte() && header[1] == '7'.code.toByte() &&
            header[2] == 'z'.code.toByte() && header[3] == 'X'.code.toByte() &&
            header[4] == 'Z'.code.toByte() && header[5] == 0x00.toByte()
        ) {
            return ArchiveFormat.XZ
        }
        if (read >= 3 &&
            header[0] == 'B'.code.toByte() && header[1] == 'Z'.code.toByte() && header[2] == 'h'.code.toByte()
        ) {
            return ArchiveFormat.BZIP2
        }
        if (read >= 4 &&
            header[0] == 0x28.toByte() && header[1] == 0xB5.toByte() &&
            header[2] == 0x2F.toByte() && header[3] == 0xFD.toByte()
        ) {
            return ArchiveFormat.ZSTD
        }
        if (read >= 262) {
            val magic = String(header, 257, 5, Charsets.US_ASCII)
            if (magic == "ustar") return ArchiveFormat.TAR
        }
        val lower = file.name.lowercase()
        return when {
            lower.endsWith(".tar.gz") || lower.endsWith(".tgz") -> ArchiveFormat.GZIP
            lower.endsWith(".tar.xz") || lower.endsWith(".txz") -> ArchiveFormat.XZ
            lower.endsWith(".tar.bz2") || lower.endsWith(".tbz2") -> ArchiveFormat.BZIP2
            lower.endsWith(".tar.zst") -> ArchiveFormat.ZSTD
            lower.endsWith(".tar") -> ArchiveFormat.TAR
            else -> ArchiveFormat.UNKNOWN
        }
    }

    fun deleteRootFsDirectory(dir: File) {
        deleteDirectorySafely(dir)
    }

    fun installDistro(
        distro: LinuxDistro,
        targetRootFsDir: File,
        customArchiveUrl: String? = null,
        expectedSha256: String = distro.expectedSha256
    ): Flow<RootFsInstallProgress> {
        val url = customArchiveUrl?.takeIf { it.isNotBlank() } ?: distro.downloadUrlForHostAbi()
        return installArchiveFromUrlInternal(
            cacheId = distro.id,
            displayName = distro.displayName,
            url = url,
            targetRootFsDir = targetRootFsDir,
            expectedSha256 = expectedSha256,
            defaultUser = distro.defaultUser,
            packageManagerHint = distro.packageManager
        )
    }

    /**
     * Installs any custom Linux distribution from a direct RootFS archive URL
     * (.tar.gz, .tgz, .tar.xz, .tar.bz2, .tar).
     */
    fun installCustomFromUrl(
        customId: String,
        displayName: String,
        archiveUrl: String,
        targetRootFsDir: File,
        expectedSha256: String = "",
        defaultUser: String = "root",
        packageManagerHint: String? = null
    ): Flow<RootFsInstallProgress> = installArchiveFromUrlInternal(
        cacheId = customId,
        displayName = displayName,
        url = archiveUrl.trim(),
        targetRootFsDir = targetRootFsDir,
        expectedSha256 = expectedSha256,
        defaultUser = defaultUser,
        packageManagerHint = packageManagerHint
    )

    /**
     * Installs any custom Linux distribution from a local RootFS archive picked via Android SAF
     * (.tar.gz, .tgz, .tar.xz, .tar.bz2, .tar) without needing storage permissions.
     */
    fun installCustomFromUri(
        customId: String,
        displayName: String,
        archiveUri: Uri,
        targetRootFsDir: File
    ): Flow<RootFsInstallProgress> = flow {
        val downloadsDir = File(context.cacheDir, "rootfs_downloads").apply { mkdirs() }
        val archiveFile = File(downloadsDir, "${customId}_import.archive")

        try {
            val digest = MessageDigest.getInstance("SHA-256")
            val totalBytes = runCatching {
                context.contentResolver.openAssetFileDescriptor(archiveUri, "r")?.use { it.length } ?: -1L
            }.getOrDefault(-1L)

            emit(RootFsInstallProgress.Downloading(0L, totalBytes.coerceAtLeast(1L), 0.05f))

            val inputStream = context.contentResolver.openInputStream(archiveUri)
                ?: run {
                    emit(RootFsInstallProgress.Failed("Cannot read selected file from Android storage"))
                    return@flow
                }

            var copied = 0L
            val buf = ByteArray(32 * 1024)
            var lastEmit = 0L
            inputStream.use { input ->
                FileOutputStream(archiveFile).use { output ->
                    while (true) {
                        val read = input.read(buf)
                        if (read <= 0) break
                        output.write(buf, 0, read)
                        digest.update(buf, 0, read)
                        copied += read
                        val now = System.currentTimeMillis()
                        if (now - lastEmit >= 120L) {
                            lastEmit = now
                            val pct = if (totalBytes > 0L) {
                                (copied.toFloat() / totalBytes.toFloat()).coerceIn(0f, 0.8f)
                            } else {
                                0.35f
                            }
                            emit(RootFsInstallProgress.Downloading(copied, totalBytes.coerceAtLeast(copied), pct))
                        }
                    }
                }
            }

            if (copied <= 0L) {
                archiveFile.delete()
                emit(RootFsInstallProgress.Failed("Selected archive file is empty"))
                return@flow
            }

            val computedHex = digest.digest().joinToString("") { "%02x".format(it) }
            emit(RootFsInstallProgress.VerifyingChecksum(computedHex))

            extractAndFinalizeArchive(
                archiveFile = archiveFile,
                targetRootFsDir = targetRootFsDir,
                computedHex = computedHex,
                defaultUser = "root",
                packageManagerHint = null,
                emitProgress = { emit(it) }
            )
        } catch (e: Exception) {
            archiveFile.delete()
            emit(RootFsInstallProgress.Failed(e.message ?: "Local RootFS import error"))
        }
    }.flowOn(Dispatchers.IO)

    /**
     * Pulls and installs virtually any Linux distribution from Docker Hub, ghcr.io, quay.io,
     * or any public OCI container registry (e.g., opensuse/tumbleweed, rockylinux/rockylinux:9,
     * almalinux:9, chimeralinux/chimera, debian:trixie-slim, alpine:edge, busybox:glibc).
     */
    fun installFromOciImage(
        customId: String,
        displayName: String,
        imageRef: String,
        targetRootFsDir: File
    ): Flow<RootFsInstallProgress> = flow {
        val layerCacheDir = File(context.cacheDir, "oci_layers/$customId")
        try {
            if (layerCacheDir.exists()) deleteDirectorySafely(layerCacheDir)
            layerCacheDir.mkdirs()

            val (layers, shaHex) = ociPuller.pullImageLayers(
                rawImageRef = imageRef,
                downloadDir = layerCacheDir,
                onStatus = { status ->
                    emit(RootFsInstallProgress.Configuring(status))
                },
                onProgress = { downloaded, total, pct ->
                    emit(RootFsInstallProgress.Downloading(downloaded, total, pct))
                }
            )

            emit(RootFsInstallProgress.VerifyingChecksum(shaHex))

            if (targetRootFsDir.exists()) {
                deleteDirectorySafely(targetRootFsDir)
            }
            targetRootFsDir.mkdirs()

            var cumulativeExtracted = 0
            for ((idx, layer) in layers.withIndex()) {
                emit(
                    RootFsInstallProgress.Extracting(
                        "Layer ${idx + 1}/${layers.size} (${displayName})...",
                        cumulativeExtracted
                    )
                )
                val err = extractArchiveByMagic(
                    archiveFile = layer.file,
                    targetRootFsDir = targetRootFsDir,
                    handleOciWhiteouts = true,
                    onEntry = { entryName, count ->
                        cumulativeExtracted = count
                        emit(RootFsInstallProgress.Extracting(entryName, count))
                    },
                    onStatus = { status ->
                        emit(RootFsInstallProgress.Extracting(status, cumulativeExtracted))
                    }
                )
                if (err != null) {
                    emit(RootFsInstallProgress.Failed("Layer ${idx + 1} extraction failed: $err"))
                    return@flow
                }
            }

            flattenSingleWrapperDirIfNeeded(targetRootFsDir)

            if (!RootFsPathUtils.hasValidRootFsShell(targetRootFsDir)) {
                emit(
                    RootFsInstallProgress.Failed(
                        "OCI image '$imageRef' does not contain a standard Linux shell (/bin/sh or /bin/bash)"
                    )
                )
                return@flow
            }

            val detectedPkgMgr = RootFsPathUtils.detectPackageManager(targetRootFsDir)
            emit(RootFsInstallProgress.Configuring("Configuring DNS, PRoot ($detectedPkgMgr) & shell profile..."))
            configureInstalledRootFs(targetRootFsDir, defaultUser = "root", packageManager = detectedPkgMgr)

            deleteDirectorySafely(layerCacheDir)
            emit(RootFsInstallProgress.Completed(targetRootFsDir, shaHex))
        } catch (e: Exception) {
            deleteDirectorySafely(layerCacheDir)
            emit(RootFsInstallProgress.Failed(e.message ?: "OCI image pull error"))
        }
    }.flowOn(Dispatchers.IO)

    private fun hasEnoughFreeSpace(targetDir: File, requiredBytes: Long): Pair<Boolean, Long> {
        return runCatching {
            val probeDir = if (targetDir.exists()) targetDir else (targetDir.parentFile ?: context.filesDir)
            probeDir.mkdirs()
            val stat = StatFs(probeDir.absolutePath)
            val avail = stat.availableBytes
            (avail >= requiredBytes) to avail
        }.getOrDefault(true to Long.MAX_VALUE)
    }

    private fun tryFetchExpectedSha256(archiveUrl: String): String? {
        val fileName = archiveUrl.substringAfterLast('/').substringBefore('?')
        if (fileName.isBlank()) return null
        val candidates = listOf(
            "$archiveUrl.sha256",
            archiveUrl.substringBeforeLast('/') + "/SHA256SUMS"
        )
        for (sumUrl in candidates) {
            if (!DistroCatalogParser.isValidHttpsUrl(sumUrl)) continue
            val resolved = runCatching {
                val req = Request.Builder()
                    .url(sumUrl)
                    .header("User-Agent", "LinuxDesk-Installer/2.4 (Android ${LinuxDistro.hostAbiLabel()})")
                    .build()
                client.newCall(req).execute().use { resp ->
                    if (!resp.isSuccessful) return@use null
                    val text = resp.body?.string().orEmpty()
                    if (text.length > 256 * 1024) return@use null
                    DistroCatalogParser.extractSha256FromChecksumFile(text, fileName)
                }
            }.getOrNull()
            if (!resolved.isNullOrBlank()) return resolved
        }
        return null
    }

    private fun installArchiveFromUrlInternal(
        cacheId: String,
        displayName: String,
        url: String,
        targetRootFsDir: File,
        expectedSha256: String,
        defaultUser: String,
        packageManagerHint: String?
    ): Flow<RootFsInstallProgress> = flow {
        if (!DistroCatalogParser.isValidHttpsUrl(url)) {
            emit(RootFsInstallProgress.Failed("Security policy: HTTPS-only download URL required ($url)"))
            return@flow
        }

        // Require at least 200 MB free internal storage before downloading/extracting any Linux rootfs
        val minRequiredBytes = 200L * 1024L * 1024L
        val (enoughSpace, availBytes) = hasEnoughFreeSpace(targetRootFsDir, minRequiredBytes)
        if (!enoughSpace) {
            val availMb = availBytes / (1024L * 1024L)
            emit(RootFsInstallProgress.Failed("Insufficient internal storage (${availMb} MB free; at least 200 MB required)"))
            return@flow
        }

        val downloadsDir = File(context.cacheDir, "rootfs_downloads").apply { mkdirs() }
        val ext = when {
            url.endsWith(".tar.xz", ignoreCase = true) || url.endsWith(".txz", ignoreCase = true) -> ".tar.xz"
            url.endsWith(".tar.bz2", ignoreCase = true) || url.endsWith(".tbz2", ignoreCase = true) -> ".tar.bz2"
            url.endsWith(".tar.zst", ignoreCase = true) -> ".tar.zst"
            url.endsWith(".tar", ignoreCase = true) -> ".tar"
            else -> ".tar.gz"
        }
        val archiveFile = File(downloadsDir, "$cacheId$ext")
        val partFile = File(downloadsDir, "$cacheId$ext.part")

        try {
            var existingPartial = if (partFile.isFile && partFile.length() > 0L) partFile.length() else 0L
            fun buildRequest(resumeFrom: Long): Request {
                val reqBuilder = Request.Builder()
                    .url(url)
                    .header("User-Agent", "LinuxDesk-Installer/2.4 (Android ${LinuxDistro.hostAbiLabel()})")
                if (resumeFrom > 0L) {
                    reqBuilder.header("Range", "bytes=$resumeFrom-")
                }
                return reqBuilder.build()
            }

            var response = client.newCall(buildRequest(existingPartial)).execute()
            if (response.code == 416 && existingPartial > 0L) {
                // Stale partial file larger than remote resource — clear and restart full download
                response.close()
                partFile.delete()
                existingPartial = 0L
                response = client.newCall(buildRequest(0L)).execute()
            }

            response.use { resp ->
                val isResumed = resp.code == 206 && existingPartial > 0L
                if (!resp.isSuccessful && !isResumed) {
                    emit(RootFsInstallProgress.Failed("HTTP ${resp.code}: ${resp.message}"))
                    return@flow
                }
                val body = resp.body ?: run {
                    emit(RootFsInstallProgress.Failed("Empty download body for $displayName"))
                    return@flow
                }
                val contentLen = body.contentLength()
                val totalBytes = if (contentLen > 0L) {
                    if (isResumed) existingPartial + contentLen else contentLen
                } else {
                    -1L
                }

                // Re-check storage against 2.8x compressed archive size once Content-Length is known
                if (totalBytes > 0L) {
                    val estimatedUnpacked = ((totalBytes * 28L) / 10L).coerceAtLeast(minRequiredBytes)
                    val (hasRoom, freeNow) = hasEnoughFreeSpace(targetRootFsDir, estimatedUnpacked)
                    if (!hasRoom) {
                        val freeMb = freeNow / (1024L * 1024L)
                        val needMb = estimatedUnpacked / (1024L * 1024L)
                        emit(RootFsInstallProgress.Failed("Insufficient storage: ${freeMb} MB free, ~${needMb} MB needed for $displayName"))
                        return@flow
                    }
                }

                var downloaded = if (isResumed) existingPartial else 0L
                val sessionStartMs = System.currentTimeMillis()
                var sessionBytes = 0L
                val buf = ByteArray(32 * 1024)

                body.byteStream().use { input ->
                    FileOutputStream(partFile, isResumed).use { output ->
                        var lastEmit = 0L
                        while (true) {
                            val read = input.read(buf)
                            if (read <= 0) break
                            output.write(buf, 0, read)
                            downloaded += read
                            sessionBytes += read
                            val now = System.currentTimeMillis()
                            if (now - lastEmit >= 150L) {
                                lastEmit = now
                                val elapsedSec = ((now - sessionStartMs).coerceAtLeast(1L)) / 1000.0
                                val speed = (sessionBytes / elapsedSec).toLong().coerceAtLeast(0L)
                                val eta = if (totalBytes > downloaded && speed > 0L) {
                                    (totalBytes - downloaded) / speed
                                } else {
                                    -1L
                                }
                                val pct = if (totalBytes > 0L) {
                                    (downloaded.toFloat() / totalBytes.toFloat()).coerceIn(0f, 0.82f)
                                } else {
                                    0.25f
                                }
                                emit(RootFsInstallProgress.Downloading(downloaded, totalBytes, pct, speed, eta))
                            }
                        }
                    }
                }
            }

            if (archiveFile.exists()) archiveFile.delete()
            if (!partFile.renameTo(archiveFile)) {
                partFile.copyTo(archiveFile, overwrite = true)
                partFile.delete()
            }

            // Compute SHA-256 over complete archive (works identically for fresh & Range-resumed downloads)
            val computedHex = DistroCatalogParser.computeSha256(archiveFile)
            emit(RootFsInstallProgress.VerifyingChecksum(computedHex))
            val effectiveExpectedSha = expectedSha256.trim().ifBlank {
                tryFetchExpectedSha256(url).orEmpty()
            }
            if (effectiveExpectedSha.isNotBlank() && !effectiveExpectedSha.equals(computedHex, ignoreCase = true)) {
                archiveFile.delete()
                partFile.delete()
                emit(RootFsInstallProgress.Failed("SHA-256 mismatch! Expected $effectiveExpectedSha, got $computedHex"))
                return@flow
            }

            extractAndFinalizeArchive(
                archiveFile = archiveFile,
                targetRootFsDir = targetRootFsDir,
                computedHex = computedHex,
                defaultUser = defaultUser,
                packageManagerHint = packageManagerHint,
                emitProgress = { emit(it) }
            )
        } catch (ce: CancellationException) {
            partFile.delete()
            archiveFile.delete()
            throw ce
        } catch (e: Exception) {
            archiveFile.delete()
            emit(RootFsInstallProgress.Failed(e.message ?: "RootFS installation error"))
        }
    }.flowOn(Dispatchers.IO)

    private suspend fun extractAndFinalizeArchive(
        archiveFile: File,
        targetRootFsDir: File,
        computedHex: String,
        defaultUser: String,
        packageManagerHint: String?,
        emitProgress: suspend (RootFsInstallProgress) -> Unit
    ) {
        val parentDir = targetRootFsDir.parentFile ?: context.filesDir
        parentDir.mkdirs()
        val stagingDir = File(parentDir, "rootfs_staging_${java.util.UUID.randomUUID()}").apply { mkdirs() }

        try {
            emitProgress(RootFsInstallProgress.Extracting("Extracting ${archiveFile.name} into staging...", 0))
            val error = extractArchiveByMagic(
                archiveFile = archiveFile,
                targetRootFsDir = stagingDir,
                handleOciWhiteouts = false,
                onEntry = { entryName, count ->
                    emitProgress(RootFsInstallProgress.Extracting(entryName, count))
                },
                onStatus = { status ->
                    emitProgress(RootFsInstallProgress.Extracting(status, 0))
                }
            )
            if (error != null && !RootFsPathUtils.hasValidRootFsShell(stagingDir)) {
                deleteDirectorySafely(stagingDir)
                archiveFile.delete()
                emitProgress(RootFsInstallProgress.Failed(error))
                return
            }

            // Flatten wrapper directories (up to 2 levels) or unpack nested OCI rootfs tar if present
            flattenSingleWrapperDirIfNeeded(stagingDir)
            if (!RootFsPathUtils.hasValidRootFsShell(stagingDir)) {
                tryUnpackNestedOciTarIfPresent(stagingDir) { status ->
                    emitProgress(RootFsInstallProgress.Extracting(status, 0))
                }
                flattenSingleWrapperDirIfNeeded(stagingDir)
            }

            if (!RootFsPathUtils.hasValidRootFsShell(stagingDir)) {
                deleteDirectorySafely(stagingDir)
                archiveFile.delete()
                emitProgress(
                    RootFsInstallProgress.Failed(
                        "Extracted archive does not contain a valid Linux /bin/sh rootfs (ensure it is a Linux rootfs tarball, not an ISO)"
                    )
                )
                return
            }

            val effectivePkgMgr = packageManagerHint ?: RootFsPathUtils.detectPackageManager(stagingDir)
            emitProgress(RootFsInstallProgress.Configuring("Provisioning full-root admin, DNS & PRoot ($effectivePkgMgr)..."))
            configureInstalledRootFs(stagingDir, defaultUser = defaultUser, packageManager = effectivePkgMgr)
            RootfsAdminProvisioner.provision(stagingDir, force = true)

            // Write atomic install manifest.json
            runCatching {
                val arch = if (LinuxDistro.isHostAbiX86_64()) "x86_64" else "aarch64"
                val manifestJson = org.json.JSONObject().apply {
                    put("distroId", targetRootFsDir.name)
                    put("arch", arch)
                    put("packageManager", effectivePkgMgr)
                    put("sha256", computedHex)
                    put("installedAtEpochMs", System.currentTimeMillis())
                }
                File(stagingDir, "manifest.json").writeText(manifestJson.toString(2))
            }

            // Atomic commit: replace targetRootFsDir via renameTo
            if (targetRootFsDir.exists()) {
                deleteDirectorySafely(targetRootFsDir)
            }
            if (!stagingDir.renameTo(targetRootFsDir)) {
                stagingDir.copyRecursively(targetRootFsDir, overwrite = true)
                deleteDirectorySafely(stagingDir)
            }

            archiveFile.delete()
            emitProgress(RootFsInstallProgress.Completed(targetRootFsDir, computedHex))
        } catch (t: Throwable) {
            deleteDirectorySafely(stagingDir)
            throw t
        }
    }

    private suspend fun extractArchiveByMagic(
        archiveFile: File,
        targetRootFsDir: File,
        handleOciWhiteouts: Boolean,
        onEntry: suspend (String, Int) -> Unit,
        onStatus: suspend (String) -> Unit
    ): String? {
        return when (val format = detectArchiveFormat(archiveFile)) {
            ArchiveFormat.GZIP -> {
                GZIPInputStream(BufferedInputStream(FileInputStream(archiveFile), 128 * 1024), 64 * 1024).use { gis ->
                    extractTarStreamSafely(gis, targetRootFsDir, handleOciWhiteouts, onEntry)
                }
                null
            }
            ArchiveFormat.XZ -> {
                XZInputStream(BufferedInputStream(FileInputStream(archiveFile), 128 * 1024)).use { xzis ->
                    extractTarStreamSafely(xzis, targetRootFsDir, handleOciWhiteouts, onEntry)
                }
                null
            }
            ArchiveFormat.TAR -> {
                BufferedInputStream(FileInputStream(archiveFile), 128 * 1024).use { bis ->
                    extractTarStreamSafely(bis, targetRootFsDir, handleOciWhiteouts, onEntry)
                }
                null
            }
            ArchiveFormat.BZIP2, ArchiveFormat.ZSTD, ArchiveFormat.UNKNOWN -> {
                tryExtractWithExternalTar(archiveFile, format, targetRootFsDir, onStatus)
            }
        }
    }

    private suspend fun tryUnpackNestedOciTarIfPresent(
        rootFs: File,
        onStatus: suspend (String) -> Unit
    ) {
        // Handles OCI/Docker exported archives (like Fedora OCI tar.xz) with index.json -> manifest -> layers[]
        val blobsDir = File(rootFs, "blobs/sha256")
        val orderedLayers = resolveOciOrderedLayerFiles(rootFs, blobsDir)
        val candidates = if (orderedLayers.isNotEmpty()) {
            orderedLayers
        } else {
            buildList {
                if (blobsDir.isDirectory) {
                    blobsDir.listFiles()
                        ?.filter { it.isFile && it.length() > 1024L }
                        ?.sortedByDescending { it.length() }
                        ?.let { addAll(it) }
                }
                rootFs.walkTopDown().maxDepth(3).filter {
                    it.isFile && (it.name == "layer.tar" || it.name.endsWith(".tar") || it.name.endsWith(".tar.gz"))
                }.forEach { add(it) }
            }.distinctBy { it.absolutePath }
        }

        if (candidates.isEmpty()) return

        var unpackedAny = false
        candidates.forEachIndexed { idx, candidate ->
            val fmt = detectArchiveFormat(candidate)
            if (fmt == ArchiveFormat.GZIP || fmt == ArchiveFormat.TAR || fmt == ArchiveFormat.XZ || fmt == ArchiveFormat.ZSTD) {
                onStatus("Unpacking OCI layer ${idx + 1}/${candidates.size} (${candidate.name.take(12)})...")
                val err = extractArchiveByMagic(
                    archiveFile = candidate,
                    targetRootFsDir = rootFs,
                    handleOciWhiteouts = true,
                    onEntry = { _, _ -> },
                    onStatus = onStatus
                )
                if (err == null) {
                    unpackedAny = true
                }
            }
        }

        // Clean up OCI metadata wrapper files once layers have been applied
        if (unpackedAny && RootFsPathUtils.hasValidRootFsShell(rootFs)) {
            listOf("blobs", "index.json", "oci-layout", "manifest.json", "repositories").forEach { name ->
                val f = File(rootFs, name)
                if (f.isDirectory) deleteDirectorySafely(f) else RootFsPathUtils.deletePathOrSymlink(f)
            }
        }
    }

    private fun resolveOciOrderedLayerFiles(rootFs: File, blobsDir: File): List<File> {
        if (!blobsDir.isDirectory) return emptyList()
        val indexFile = File(rootFs, "index.json")
        if (!indexFile.isFile) return emptyList()
        return runCatching {
            val indexObj = org.json.JSONObject(indexFile.readText())
            val manifests = indexObj.optJSONArray("manifests") ?: return emptyList()
            val targetArch = if (LinuxDistro.isHostAbiX86_64()) "amd64" else "arm64"
            var chosenDigest: String? = null
            for (i in 0 until manifests.length()) {
                val m = manifests.optJSONObject(i) ?: continue
                val digest = m.optString("digest").removePrefix("sha256:")
                val arch = m.optJSONObject("platform")?.optString("architecture").orEmpty()
                if (digest.isNotBlank()) {
                    if (arch.equals(targetArch, ignoreCase = true) || chosenDigest == null) {
                        chosenDigest = digest
                    }
                }
            }
            if (chosenDigest == null) return emptyList()
            val manifestFile = File(blobsDir, chosenDigest)
            if (!manifestFile.isFile) return emptyList()
            val manifestObj = org.json.JSONObject(manifestFile.readText())
            // Follow nested manifest list if present
            val layers = manifestObj.optJSONArray("layers") ?: return emptyList()
            buildList {
                for (i in 0 until layers.length()) {
                    val l = layers.optJSONObject(i) ?: continue
                    val d = l.optString("digest").removePrefix("sha256:")
                    if (d.isNotBlank()) {
                        val blob = File(blobsDir, d)
                        if (blob.isFile) add(blob)
                    }
                }
            }
        }.getOrDefault(emptyList())
    }

    private suspend fun tryExtractWithExternalTar(
        archiveFile: File,
        format: ArchiveFormat,
        targetRootFsDir: File,
        onStatus: suspend (String) -> Unit
    ): String? {
        val errors = mutableListOf<String>()
        val busyboxSymlink = resolveExecutableBusyBoxSymlink()
        if (busyboxSymlink != null && format != ArchiveFormat.ZSTD) {
            onStatus("Extracting with BusyBox tar (${archiveFile.name})...")
            val tarFlag = when (format) {
                ArchiveFormat.XZ -> "-xJof"
                ArchiveFormat.BZIP2 -> "-xjof"
                ArchiveFormat.GZIP -> "-xzof"
                else -> "-xof"
            }
            val bbResult = runCatching {
                val proc = ProcessBuilder(
                    busyboxSymlink.absolutePath, "tar", tarFlag, archiveFile.absolutePath,
                    "-C", targetRootFsDir.absolutePath
                ).redirectErrorStream(true).start()
                val output = proc.inputStream.bufferedReader().readText()
                val exit = proc.waitFor()
                exit to output
            }
            bbResult.fold(
                onSuccess = { (exit, output) ->
                    if (exit == 0 || RootFsPathUtils.hasValidRootFsShell(targetRootFsDir)) return null
                    errors.add("busybox tar exit $exit: ${output.take(180)}")
                },
                onFailure = { err ->
                    errors.add("busybox tar: ${err.message}")
                }
            )
        }

        onStatus("Extracting with /system/bin/tar...")
        val sysResult = runCatching {
            val proc = ProcessBuilder(
                "/system/bin/tar", "-xf", archiveFile.absolutePath, "-C", targetRootFsDir.absolutePath
            ).redirectErrorStream(true).start()
            val output = proc.inputStream.bufferedReader().readText()
            val exit = proc.waitFor()
            exit to output
        }
        sysResult.fold(
            onSuccess = { (exit, output) ->
                if (exit == 0 || RootFsPathUtils.hasValidRootFsShell(targetRootFsDir)) return null
                errors.add("system tar exit $exit: ${output.take(180)}")
            },
            onFailure = { err ->
                errors.add("system tar: ${err.message}")
            }
        )
        return "Extraction failed: ${errors.joinToString(" | ").take(260)}"
    }

    private fun resolveExecutableBusyBoxSymlink(): File? {
        val nativeDir = File(context.applicationInfo.nativeLibraryDir)
        val libBusybox = File(nativeDir, "libbusybox.so")
        if (!libBusybox.exists() || !libBusybox.canExecute()) return null
        val binDir = File(context.filesDir, "busybox_bin").apply { mkdirs() }
        val link = File(binDir, "busybox")
        val existingTarget = runCatching { Os.readlink(link.absolutePath) }.getOrNull()
        if (existingTarget != libBusybox.absolutePath) {
            runCatching {
                RootFsPathUtils.deletePathOrSymlink(link)
                Os.symlink(libBusybox.absolutePath, link.absolutePath)
            }
        }
        val canExec = runCatching {
            val p = ProcessBuilder(link.absolutePath, "true").redirectErrorStream(true).start()
            p.waitFor() == 0
        }.getOrDefault(false)
        return link.takeIf { canExec }
    }

    private fun deleteDirectorySafely(dir: File) {
        // Make sure read-only extracted directories don't block cleanup
        runCatching {
            dir.walkBottomUp().forEach { entry ->
                if (entry.isDirectory) {
                    runCatching { Os.chmod(entry.absolutePath, 0b111_000_000) }
                }
                RootFsPathUtils.deletePathOrSymlink(entry)
            }
        }
        runCatching { dir.deleteRecursively() }
    }

    private fun flattenSingleWrapperDirIfNeeded(rootFs: File) {
        repeat(2) {
            if (RootFsPathUtils.hasValidRootFsShell(rootFs)) return
            val children = rootFs.listFiles()?.filter { it.isDirectory && !it.name.startsWith(".") } ?: return
            if (children.size == 1) {
                val wrapper = children.first()
                wrapper.listFiles()?.forEach { entry ->
                    val dest = File(rootFs, entry.name)
                    if (!RootFsPathUtils.entryExistsOrSymlink(dest)) {
                        entry.renameTo(dest)
                    }
                }
                wrapper.delete()
            } else {
                return
            }
        }
    }

    internal suspend fun extractTarGzSafely(
        archive: File,
        destRoot: File,
        onEntry: suspend (String, Int) -> Unit
    ) {
        GZIPInputStream(BufferedInputStream(FileInputStream(archive), 128 * 1024), 64 * 1024).use { gis ->
            extractTarStreamSafely(gis, destRoot, handleOciWhiteouts = false, onEntry = onEntry)
        }
    }

    internal suspend fun extractTarStreamSafely(
        input: InputStream,
        destRoot: File,
        handleOciWhiteouts: Boolean,
        onEntry: suspend (String, Int) -> Unit
    ) {
        var extracted = 0
        var lastProgressEmitMs = 0L
        val header = ByteArray(512)
        val scratchBuf = ByteArray(128 * 1024)
        var pendingLongName: String? = null
        var pendingLongLink: String? = null
        var paxOverrides: Map<String, String> = emptyMap()

        while (readFully(input, header)) {
            if (header.all { it == 0.toByte() }) break

            val rawName = readTarString(header, 0, 100)
            val prefix = readTarString(header, 345, 155)
            val size = parseTarOctal(header, 124, 12)
            val mode = parseTarOctal(header, 100, 8).toInt()
            val typeFlag = header[156].toInt().toChar()

            // GNU LongName ('L') / LongLink ('K') extensions
            if (typeFlag == 'L' || typeFlag == 'K') {
                val data = ByteArray(size.toInt())
                readExactBytes(input, data)
                skipTarPadding(input, size)
                val decoded = String(data, Charsets.UTF_8).trimEnd('\u0000', '\n')
                if (typeFlag == 'L') pendingLongName = decoded else pendingLongLink = decoded
                continue
            }

            // POSIX PAX extended header ('x') / global header ('g')
            if (typeFlag == 'x' || typeFlag == 'g') {
                val data = ByteArray(size.toInt())
                readExactBytes(input, data)
                skipTarPadding(input, size)
                if (typeFlag == 'x') {
                    paxOverrides = RootFsPathUtils.parsePaxHeaders(data)
                }
                continue
            }

            val fullName = paxOverrides["path"]
                ?: pendingLongName
                ?: if (prefix.isNotEmpty()) "$prefix/$rawName" else rawName
            val linkName = paxOverrides["linkpath"]
                ?: pendingLongLink
                ?: readTarString(header, 157, 100)
            val effectiveSize = paxOverrides["size"]?.toLongOrNull() ?: size

            pendingLongName = null
            pendingLongLink = null
            paxOverrides = emptyMap()

            val cleanRel = fullName.removePrefix("./").trimStart('/').trimEnd('/')
            if (cleanRel.isEmpty() || !RootFsPathUtils.isSafeRelativeTarPath(cleanRel)) {
                skipBytesAndPadding(input, effectiveSize)
                continue
            }

            // OCI layer whiteout support (.wh..wh..opq opaque dir & .wh.<name> deleted entry)
            if (handleOciWhiteouts) {
                val baseName = cleanRel.substringAfterLast('/')
                val parentRel = cleanRel.substringBeforeLast('/', "")
                val parentDir = if (parentRel.isEmpty()) destRoot else File(destRoot, parentRel)
                if (baseName == ".wh..wh..opq") {
                    parentDir.listFiles()?.forEach { child ->
                        if (child.isDirectory) deleteDirectorySafely(child)
                        else RootFsPathUtils.deletePathOrSymlink(child)
                    }
                    skipBytesAndPadding(input, effectiveSize)
                    continue
                } else if (baseName.startsWith(".wh.")) {
                    val removedName = baseName.removePrefix(".wh.")
                    val removedTarget = File(parentDir, removedName)
                    if (removedTarget.isDirectory && !Files.isSymbolicLink(removedTarget.toPath())) {
                        deleteDirectorySafely(removedTarget)
                    } else {
                        RootFsPathUtils.deletePathOrSymlink(removedTarget)
                    }
                    skipBytesAndPadding(input, effectiveSize)
                    continue
                }
            }

            val targetFile = File(destRoot, cleanRel)

            when (typeFlag) {
                '5' -> {
                    if (!Files.isSymbolicLink(targetFile.toPath())) {
                        targetFile.mkdirs()
                        val dirMode = (mode and 0b111_111_111) or 0b111_000_000
                        runCatching { Os.chmod(targetFile.absolutePath, dirMode) }
                    }
                    skipBytesAndPadding(input, effectiveSize)
                }
                '2' -> {
                    targetFile.parentFile?.let { parent ->
                        if (!parent.exists()) parent.mkdirs()
                        runCatching { parent.setWritable(true, true) }
                    }
                    RootFsPathUtils.deletePathOrSymlink(targetFile)
                    runCatching { Os.symlink(linkName, targetFile.absolutePath) }
                    skipBytesAndPadding(input, effectiveSize)
                }
                '1' -> {
                    // Convert hardlinks to regular copies (PRoot/Android F2FS/ext4 safe)
                    val cleanLinkRel = linkName.removePrefix("./").trimStart('/')
                    val linkTarget = File(destRoot, cleanLinkRel)
                    targetFile.parentFile?.let { parent ->
                        if (!parent.exists()) parent.mkdirs()
                        runCatching { parent.setWritable(true, true) }
                    }
                    RootFsPathUtils.deletePathOrSymlink(targetFile)
                    if (RootFsPathUtils.isSafeRelativeTarPath(cleanLinkRel) && linkTarget.exists() && linkTarget.isFile) {
                        runCatching { linkTarget.copyTo(targetFile, overwrite = true) }
                        if (linkTarget.canExecute()) {
                            runCatching { targetFile.setExecutable(true, false) }
                        }
                    }
                    skipBytesAndPadding(input, effectiveSize)
                }
                '3', '4', '6' -> {
                    // Explicitly skip char devices ('3'), block devices ('4'), and FIFOs ('6') in rootless extraction
                    skipBytesAndPadding(input, effectiveSize)
                }
                '0', '\u0000' -> {
                    targetFile.parentFile?.let { parent ->
                        if (!parent.exists()) parent.mkdirs()
                        runCatching { parent.setWritable(true, true) }
                    }
                    if (RootFsPathUtils.entryExistsOrSymlink(targetFile)) {
                        RootFsPathUtils.deletePathOrSymlink(targetFile)
                    }
                    FileOutputStream(targetFile).use { fos ->
                        copyExactBytes(input, fos, effectiveSize, scratchBuf)
                    }
                    skipTarPadding(input, effectiveSize, scratchBuf)
                    val fileMode = (mode and 0b111_111_111) or 0b110_000_000
                    val chmodOk = runCatching {
                        Os.chmod(targetFile.absolutePath, fileMode)
                        true
                    }.getOrDefault(false)
                    if (!chmodOk && (mode and 0b001_001_001) != 0) {
                        targetFile.setExecutable(true, false)
                    }
                }
                else -> skipBytesAndPadding(input, effectiveSize, scratchBuf)
            }

            extracted++
            val nowMs = System.currentTimeMillis()
            if (extracted % 60 == 0 && (nowMs - lastProgressEmitMs >= 150L || extracted == 60)) {
                lastProgressEmitMs = nowMs
                onEntry(cleanRel, extracted)
            }
        }
    }

    private fun configureInstalledRootFs(rootFs: File, defaultUser: String, packageManager: String) {
        val etc = File(rootFs, "etc").apply { mkdirs() }
        RootFsPathUtils.ensurePRootPackageManagerConfig(rootFs, packageManager)

        runCatching {
            File(etc, "hosts").writeText("127.0.0.1 localhost linuxdesk\n::1 localhost ip6-localhost\n")
            File(etc, "hostname").writeText("linuxdesk\n")
        }

        // Sync Android host timezone into guest (/etc/timezone + /etc/localtime)
        val tzId = TimeZone.getDefault().id
        runCatching {
            File(etc, "timezone").writeText("$tzId\n")
            val guestZoneInfo = File(rootFs, "usr/share/zoneinfo/$tzId")
            val localtime = File(etc, "localtime")
            if (guestZoneInfo.isFile) {
                RootFsPathUtils.deletePathOrSymlink(localtime)
                guestZoneInfo.copyTo(localtime, overwrite = true)
            }
        }

        val profileDir = File(etc, "profile.d").apply { mkdirs() }
        runCatching {
            File(profileDir, "linuxdesk.sh").writeText(
                """
                export TERM=xterm-256color
                export LANG=C.UTF-8
                export TZ="$tzId"
                export PATH=/usr/local/sbin:/usr/local/bin:/usr/sbin:/usr/bin:/sbin:/bin
                export PS1='\[\033[1;32m\]root@linuxdesk\[\033[0m\]:\[\033[1;34m\]\w\[\033[0m\]# '
                """.trimIndent() + "\n"
            )
        }

        val userHome = File(rootFs, "home/$defaultUser")
        listOf("Desktop", "Documents", "Downloads", "Music", "Pictures", "Videos", "Projects", ".local/share/Trash")
            .forEach { File(userHome, it).mkdirs() }
    }

    private fun readFully(input: InputStream, buf: ByteArray): Boolean {
        var offset = 0
        while (offset < buf.size) {
            val n = input.read(buf, offset, buf.size - offset)
            if (n < 0) return offset > 0
            offset += n
        }
        return true
    }

    private fun readExactBytes(input: InputStream, dest: ByteArray) {
        var offset = 0
        while (offset < dest.size) {
            val n = input.read(dest, offset, dest.size - offset)
            if (n < 0) break
            offset += n
        }
    }

    private fun copyExactBytes(
        input: InputStream,
        out: FileOutputStream,
        length: Long,
        buf: ByteArray
    ) {
        var remaining = length
        while (remaining > 0) {
            val toRead = minOf(remaining, buf.size.toLong()).toInt()
            val n = input.read(buf, 0, toRead)
            if (n < 0) break
            out.write(buf, 0, n)
            remaining -= n
        }
    }

    private fun skipBytesAndPadding(
        input: InputStream,
        size: Long,
        buf: ByteArray = ByteArray(4096)
    ) {
        var remaining = size
        while (remaining > 0) {
            val n = input.read(buf, 0, minOf(remaining, buf.size.toLong()).toInt())
            if (n < 0) break
            remaining -= n
        }
        skipTarPadding(input, size, buf)
    }

    private fun skipTarPadding(
        input: InputStream,
        size: Long,
        buf: ByteArray = ByteArray(512)
    ) {
        val rem = (size % 512L).toInt()
        if (rem != 0) {
            var toSkip = 512 - rem
            while (toSkip > 0) {
                val n = input.read(buf, 0, minOf(toSkip, buf.size))
                if (n < 0) break
                toSkip -= n
            }
        }
    }

    private fun readTarString(header: ByteArray, offset: Int, length: Int): String {
        var end = offset
        val limit = (offset + length).coerceAtMost(header.size)
        while (end < limit && header[end] != 0.toByte()) end++
        return String(header, offset, end - offset, Charsets.UTF_8).trim()
    }

    private fun parseTarOctal(header: ByteArray, offset: Int, length: Int): Long {
        val str = readTarString(header, offset, length).trim()
        if (str.isEmpty()) return 0L
        return str.toLongOrNull(8) ?: 0L
    }
}
