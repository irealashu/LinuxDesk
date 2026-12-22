package com.example.linux.runtime

import java.io.File

/**
 * Clean abstraction for Linux userspace/VM execution backends.
 * ProotBackend is implemented as the primary non-root execution engine;
 * ChrootBackend (rooted) and QemuBackend provide clean extension points.
 */
interface RuntimeBackend {
    val id: String
    val displayName: String
    fun buildCommand(request: RuntimeLaunchRequest): RuntimeCommandSpec
}

data class ProotFeatureFlags(
    val supportsKillOnExit: Boolean = true,
    val supportsSysvIpc: Boolean = false,
    val supportsAshmemMemfd: Boolean = false
)

data class RuntimeLaunchRequest(
    val rootfsDir: File,
    val nativeLibraryDir: String,
    val prootBinaryPath: String,
    val prootLoaderPath: String? = null,
    val prootLoader32Path: String? = null,
    val prootTmpDir: File,
    val devShmDir: File,
    val syntheticProcDir: File,
    val androidSharedDir: File? = null,
    val linuxDeskHomeDir: File? = null,
    val sharedStorageDir: File? = null,
    val extraBinds: List<String> = emptyList(),
    val guestUser: String = "root",
    val guestHome: String = "/root",
    val workingDir: String = "/root",
    val guestShell: String = "/bin/sh",
    val customGuestEnv: Map<String, String> = emptyMap(),
    val commandOverride: String? = null,
    val isInteractivePty: Boolean = false,
    val noSeccomp: Boolean = true,
    val qemuUserBinaryPath: String? = null,
    val featureFlags: ProotFeatureFlags = ProotFeatureFlags()
)

data class RuntimeCommandSpec(
    val executable: String,
    val arguments: List<String>,
    val hostEnvironment: Map<String, String>,
    val workingDirectory: File,
    val notes: String
)

/**
 * Generates synthetic `/proc` files in app cache to satisfy SELinux restrictions on
 * Android 8-17 where reading host `/proc/stat`, `/proc/loadavg`, `/proc/uptime`,
 * `/proc/version`, and `/proc/vmstat` is denied for untrusted apps.
 */
object SyntheticProcGenerator {

    data class SyntheticProcFiles(
        val stat: File,
        val loadavg: File,
        val uptime: File,
        val version: File,
        val vmstat: File
    )

    @Volatile
    private var lastGeneratedAtMs: Long = 0L

    @Volatile
    private var lastGeneratedDirPath: String? = null

    fun generate(
        procDir: File,
        cpuCores: Int = Runtime.getRuntime().availableProcessors().coerceIn(1, 16),
        kernelRelease: String = System.getProperty("os.version") ?: "6.6.0-android17-linuxdesk",
        uptimeSeconds: Double = (System.nanoTime() / 1_000_000_000.0).coerceAtLeast(60.0)
    ): SyntheticProcFiles {
        procDir.mkdirs()

        val statFile = File(procDir, "stat")
        val loadavgFile = File(procDir, "loadavg")
        val uptimeFile = File(procDir, "uptime")
        val versionFile = File(procDir, "version")
        val vmstatFile = File(procDir, "vmstat")

        val nowMs = System.currentTimeMillis()
        if (lastGeneratedDirPath == procDir.absolutePath &&
            nowMs - lastGeneratedAtMs < 30_000L &&
            statFile.exists() && loadavgFile.exists() && uptimeFile.exists() &&
            versionFile.exists() && vmstatFile.exists()
        ) {
            return SyntheticProcFiles(statFile, loadavgFile, uptimeFile, versionFile, vmstatFile)
        }

        statFile.writeText(
            buildString {
                appendLine("cpu  120420 1240 48210 9821340 1240 0 820 0 0 0")
                for (core in 0 until cpuCores) {
                    appendLine("cpu$core 15050 155 6025 1227660 155 0 102 0 0 0")
                }
                appendLine("intr 0")
                appendLine("ctxt 14820912")
                appendLine("btime ${(nowMs / 1000L) - uptimeSeconds.toLong()}")
                appendLine("processes 18420")
                appendLine("procs_running 2")
                appendLine("procs_blocked 0")
                appendLine("softirq 0 0 0 0 0 0 0 0 0 0 0")
            }
        )

        loadavgFile.writeText("0.18 0.14 0.10 1/256 1024\n")

        val idle = uptimeSeconds * cpuCores * 0.85
        uptimeFile.writeText(String.format(java.util.Locale.US, "%.2f %.2f\n", uptimeSeconds, idle))

        versionFile.writeText("Linux version $kernelRelease (linuxdesk@android) #1 SMP PREEMPT aarch64 GNU/Linux\n")

        vmstatFile.writeText(
            """
            nr_free_pages 524288
            nr_active_anon 131072
            nr_inactive_anon 65536
            nr_active_file 196608
            nr_inactive_file 131072
            pgpgin 102400
            pgpgout 51200
            pswpin 0
            pswpout 0
            pgfault 819200
            pgmajfault 512
            """.trimIndent() + "\n"
        )

        lastGeneratedDirPath = procDir.absolutePath
        lastGeneratedAtMs = nowMs

        return SyntheticProcFiles(
            stat = statFile,
            loadavg = loadavgFile,
            uptime = uptimeFile,
            version = versionFile,
            vmstat = vmstatFile
        )
    }
}

/**
 * Primary rootless Linux execution backend modeled after Termux `proot-distro`.
 *
 * Strictly isolates host and guest environments:
 * - Host `ProcessBuilder` receives `LD_LIBRARY_PATH=<nativeLibraryDir>`, `PROOT_TMP_DIR`,
 *   `PROOT_LOADER`, and optional `PROOT_NO_SECCOMP=1`.
 * - Guest launches via `/usr/bin/env -i ... <shell> [-l]` so Android host `LD_LIBRARY_PATH`
 *   NEVER leaks into the Linux guest userspace.
 */
class ProotBackend : RuntimeBackend {
    override val id: String = "proot"
    override val displayName: String = "PRoot Userspace Container"

    companion object {
        const val GUEST_STANDARD_PATH =
            "/usr/local/sbin:/usr/local/bin:/usr/sbin:/usr/bin:/sbin:/bin"

        private val cachedFeatureFlags = java.util.concurrent.ConcurrentHashMap<String, ProotFeatureFlags>()

        /**
         * Probes `libproot.so --help` once per binary path to detect optional Termux proot flags
         * (`--kill-on-exit`, `--sysvipc`, `--ashmem-memfd`) without risking unsupported flag errors.
         */
        fun probeFeatureFlags(prootBinaryPath: String, nativeLibraryDir: String): ProotFeatureFlags {
            return cachedFeatureFlags.getOrPut(prootBinaryPath) {
                runCatching {
                    val pb = ProcessBuilder(prootBinaryPath, "--help")
                        .redirectErrorStream(true)
                    if (nativeLibraryDir.isNotBlank()) {
                        pb.environment()["LD_LIBRARY_PATH"] = nativeLibraryDir
                    }
                    val proc = pb.start()
                    val helpText = proc.inputStream.bufferedReader().readText()
                    proc.waitFor()
                    ProotFeatureFlags(
                        supportsKillOnExit = helpText.contains("--kill-on-exit"),
                        supportsSysvIpc = helpText.contains("--sysvipc"),
                        supportsAshmemMemfd = helpText.contains("--ashmem-memfd")
                    )
                }.getOrDefault(
                    ProotFeatureFlags(
                        supportsKillOnExit = true,
                        supportsSysvIpc = false,
                        supportsAshmemMemfd = false
                    )
                )
            }
        }
    }

    override fun buildCommand(request: RuntimeLaunchRequest): RuntimeCommandSpec {
        val rootfs = request.rootfsDir.apply { mkdirs() }
        val prootTmp = request.prootTmpDir.apply { mkdirs() }
        val devShm = request.devShmDir.apply { mkdirs() }
        val syntheticProc = SyntheticProcGenerator.generate(request.syntheticProcDir)

        val args = mutableListOf<String>()
        args.add("--link2symlink")
        if (request.featureFlags.supportsKillOnExit) {
            args.add("--kill-on-exit")
        }
        if (request.featureFlags.supportsSysvIpc) {
            args.add("--sysvipc")
        }
        if (request.featureFlags.supportsAshmemMemfd) {
            args.add("--ashmem-memfd")
        }

        // Fake root UID 0 inside guest userspace
        args.add("-0")
        args.add("-r")
        args.add(rootfs.absolutePath)

        // Optional qemu-x86_64-static user-mode emulation via `proot -q`
        val qemuUser = request.qemuUserBinaryPath?.takeIf { it.isNotBlank() && File(it).exists() }
        if (qemuUser != null) {
            args.add("-q")
            args.add(qemuUser)
        }

        // Standard kernel virtual filesystems & Android SELinux-safe synthetic /proc overrides
        args.addAll(
            listOf(
                "-b", "/dev",
                "-b", "/dev/urandom:/dev/random",
                "-b", "/proc",
                "-b", "/sys",
                "-b", "${syntheticProc.stat.absolutePath}:/proc/stat",
                "-b", "${syntheticProc.loadavg.absolutePath}:/proc/loadavg",
                "-b", "${syntheticProc.uptime.absolutePath}:/proc/uptime",
                "-b", "${syntheticProc.version.absolutePath}:/proc/version",
                "-b", "${syntheticProc.vmstat.absolutePath}:/proc/vmstat",
                "-b", "${prootTmp.absolutePath}:/tmp",
                "-b", "${devShm.absolutePath}:/dev/shm"
            )
        )

        request.androidSharedDir?.let { dir ->
            dir.mkdirs()
            args.add("-b")
            args.add("${dir.absolutePath}:/mnt/android")
        }
        request.linuxDeskHomeDir?.let { dir ->
            dir.mkdirs()
            args.add("-b")
            args.add("${dir.absolutePath}:/mnt/linuxdesk")
        }
        request.sharedStorageDir?.let { dir ->
            if (dir.exists() && dir.canRead()) {
                val targetStorage = "${request.guestHome.trimEnd('/')}/storage"
                args.add("-b")
                args.add("${dir.absolutePath}:$targetStorage")
            }
        }
        request.extraBinds
            .map { it.trim() }
            .filter { it.isNotEmpty() }
            .forEach { bindSpec ->
                args.add("-b")
                args.add(bindSpec)
            }

        args.add("-w")
        args.add(request.workingDir.ifBlank { request.guestHome })

        // Guest environment isolation via `/usr/bin/env -i` (NEVER leaks host LD_LIBRARY_PATH!)
        val envBin = when {
            RootFsPathUtils.entryExistsOrSymlink(File(rootfs, "usr/bin/env")) -> "/usr/bin/env"
            RootFsPathUtils.entryExistsOrSymlink(File(rootfs, "bin/env")) -> "/bin/env"
            else -> "/usr/bin/env"
        }

        args.add(envBin)
        args.add("-i")

        val mergedGuestEnv = linkedMapOf(
            "HOME" to request.guestHome,
            "USER" to request.guestUser,
            "LOGNAME" to request.guestUser,
            "SHELL" to request.guestShell,
            "LANG" to "C.UTF-8",
            "LC_ALL" to "C.UTF-8",
            "PATH" to GUEST_STANDARD_PATH,
            "TERM" to "xterm-256color",
            "COLORTERM" to "truecolor",
            "TMPDIR" to "/tmp",
            "DEBIAN_FRONTEND" to "noninteractive"
        )
        request.customGuestEnv.forEach { (k, v) ->
            // Guard against accidentally injecting Android host linker vars into guest
            if (k != "LD_LIBRARY_PATH" && k != "LD_PRELOAD" && k.isNotBlank()) {
                mergedGuestEnv[k] = v
            }
        }
        mergedGuestEnv.forEach { (k, v) -> args.add("$k=$v") }

        args.add(request.guestShell)
        if (!request.commandOverride.isNullOrBlank()) {
            args.add("-c")
            args.add(request.commandOverride)
        } else if (request.isInteractivePty) {
            args.add("-l")
        }

        // Host ProcessBuilder environment (strictly for the `proot` binary itself)
        val hostEnv = linkedMapOf<String, String>()
        if (request.nativeLibraryDir.isNotBlank()) {
            hostEnv["LD_LIBRARY_PATH"] = request.nativeLibraryDir
        }
        hostEnv["PROOT_TMP_DIR"] = prootTmp.absolutePath
        request.prootLoaderPath?.takeIf { it.isNotBlank() }?.let {
            hostEnv["PROOT_LOADER"] = it
        }
        request.prootLoader32Path?.takeIf { it.isNotBlank() }?.let {
            hostEnv["PROOT_LOADER_32"] = it
        }
        if (request.noSeccomp) {
            hostEnv["PROOT_NO_SECCOMP"] = "1"
        }

        return RuntimeCommandSpec(
            executable = request.prootBinaryPath,
            arguments = args,
            hostEnvironment = hostEnv,
            workingDirectory = rootfs,
            notes = "PRoot userspace container (${File(request.prootBinaryPath).name}, seccomp=${if (request.noSeccomp) "bypass" else "active"})"
        )
    }
}

/**
 * Clean extension point for optional rooted chroot execution.
 */
class ChrootBackend : RuntimeBackend {
    override val id: String = "chroot"
    override val displayName: String = "Rooted Chroot"

    override fun buildCommand(request: RuntimeLaunchRequest): RuntimeCommandSpec {
        val rootPath = request.rootfsDir.absolutePath
        val cmd = request.commandOverride ?: "${request.guestShell} -l"
        val script = """
            mount -o bind /dev "$rootPath/dev" 2>/dev/null || true
            mount -t proc proc "$rootPath/proc" 2>/dev/null || true
            mount -t sysfs sysfs "$rootPath/sys" 2>/dev/null || true
            exec chroot "$rootPath" /usr/bin/env -i HOME=${request.guestHome} LANG=C.UTF-8 TERM=xterm-256color PATH=${ProotBackend.GUEST_STANDARD_PATH} $cmd
        """.trimIndent()
        return RuntimeCommandSpec(
            executable = "su",
            arguments = listOf("-c", script),
            hostEnvironment = emptyMap(),
            workingDirectory = request.rootfsDir,
            notes = "Rooted native chroot backend"
        )
    }
}

/**
 * Clean extension point for optional QEMU full-system virtualization.
 */
class QemuBackend : RuntimeBackend {
    override val id: String = "qemu"
    override val displayName: String = "QEMU ARM64 Full-System"

    override fun buildCommand(request: RuntimeLaunchRequest): RuntimeCommandSpec {
        val qemuBin = request.qemuUserBinaryPath ?: "qemu-system-aarch64"
        return RuntimeCommandSpec(
            executable = qemuBin,
            arguments = listOf("-machine", "virt", "-cpu", "cortex-a72", "-nographic"),
            hostEnvironment = if (request.nativeLibraryDir.isNotBlank()) {
                mapOf("LD_LIBRARY_PATH" to request.nativeLibraryDir)
            } else {
                emptyMap()
            },
            workingDirectory = request.rootfsDir,
            notes = "QEMU ARM64 full-system backend extension"
        )
    }
}
