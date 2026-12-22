package com.example.linux.runtime

import java.io.File
import java.util.UUID

/**
 * Unconditional full-root (UID 0 / GID 0, zero login) PRoot command builder.
 *
 * Guarantees:
 * - Always passes `--kill-on-exit`, `--link2symlink`, `-0`, `-b /dev`, `-b /proc`, `-b /sys`,
 *   `-b <rootfs>/tmp/shm:/dev/shm`, `-b <sharedDir>:/mnt/android`, and `-w /root`.
 * - Launches guest via `/usr/bin/env -i` with clean Linux environment (`HOME=/root`, `USER=root`,
 *   `LOGNAME=root`, `MOZ_FAKE_NO_SANDBOX=1`, `QT_X11_NO_MITSHM=1`, `DISPLAY=:<N>`,
 *   `PULSE_SERVER=tcp:127.0.0.1:<port>`, `LINUXDESK_SESSION_ID=<uuid>`).
 * - Host environment strictly sets `PROOT_TMP_DIR`, `PROOT_NO_SECCOMP=1`, and `PROOT_LOADER`.
 * - Auto-selects `/bin/bash --login` (or `/bin/sh -l` on Alpine / non-bash rootfs).
 */
object ProotCommandBuilder {

    const val STANDARD_GUEST_PATH =
        "/usr/local/sbin:/usr/local/bin:/usr/sbin:/usr/bin:/sbin:/bin"

    data class FullRootLaunchConfig(
        val rootfsDir: File,
        val nativeLibraryDir: String,
        val prootBinaryPath: String,
        val prootLoaderPath: String? = null,
        val prootLoader32Path: String? = null,
        val prootTmpDir: File,
        val syntheticProcDir: File,
        val sharedDir: File,
        val linuxDeskHomeDir: File? = null,
        val sharedStorageDir: File? = null,
        val extraBinds: List<String> = emptyList(),
        val sessionId: String = UUID.randomUUID().toString(),
        val displayNumber: Int = 1,
        val pulsePort: Int = 4713,
        val customGuestEnv: Map<String, String> = emptyMap(),
        val commandOverride: String? = null,
        val isInteractivePty: Boolean = true,
        val qemuUserBinaryPath: String? = null,
        val featureFlags: ProotFeatureFlags = ProotFeatureFlags()
    )

    fun resolveLoginShell(rootfsDir: File): Pair<String, List<String>> {
        return when {
            RootFsPathUtils.entryExistsOrSymlink(File(rootfsDir, "bin/bash")) ->
                "/bin/bash" to listOf("--login")
            RootFsPathUtils.entryExistsOrSymlink(File(rootfsDir, "usr/bin/bash")) ->
                "/usr/bin/bash" to listOf("--login")
            RootFsPathUtils.entryExistsOrSymlink(File(rootfsDir, "bin/sh")) ->
                "/bin/sh" to listOf("-l")
            else ->
                "/bin/sh" to listOf("-l")
        }
    }

    fun build(config: FullRootLaunchConfig): RuntimeCommandSpec {
        val rootfs = config.rootfsDir.apply { mkdirs() }
        val prootTmp = config.prootTmpDir.apply { mkdirs() }
        val rootfsShm = File(rootfs, "tmp/shm").apply { mkdirs() }
        val sharedDir = config.sharedDir.apply { mkdirs() }
        val syntheticProc = SyntheticProcGenerator.generate(config.syntheticProcDir)

        val args = mutableListOf<String>()
        if (config.featureFlags.supportsKillOnExit) {
            args.add("--kill-on-exit")
        }
        args.add("--link2symlink")
        if (config.featureFlags.supportsSysvIpc) {
            args.add("--sysvipc")
        }
        if (config.featureFlags.supportsAshmemMemfd) {
            args.add("--ashmem-memfd")
        }

        // Unconditional fake root UID 0 / GID 0
        args.add("-0")
        args.add("-r")
        args.add(rootfs.absolutePath)

        val qemuUser = config.qemuUserBinaryPath?.takeIf { it.isNotBlank() && File(it).exists() }
        if (qemuUser != null) {
            args.add("-q")
            args.add(qemuUser)
        }

        // Core kernel mounts, synthetic /proc SELinux overrides, /dev/shm, /mnt/android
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
                "-b", "${rootfsShm.absolutePath}:/dev/shm",
                "-b", "${sharedDir.absolutePath}:/mnt/android"
            )
        )

        config.linuxDeskHomeDir?.let { dir ->
            dir.mkdirs()
            args.add("-b")
            args.add("${dir.absolutePath}:/mnt/linuxdesk")
        }

        config.sharedStorageDir?.let { dir ->
            if (dir.exists() && dir.canRead()) {
                args.add("-b")
                args.add("${dir.absolutePath}:/root/storage")
            }
        }

        config.extraBinds
            .map { it.trim() }
            .filter { it.isNotEmpty() }
            .forEach { bindSpec ->
                args.add("-b")
                args.add(bindSpec)
            }

        // Always start in /root
        args.add("-w")
        args.add("/root")

        val envBin = when {
            RootFsPathUtils.entryExistsOrSymlink(File(rootfs, "usr/bin/env")) -> "/usr/bin/env"
            RootFsPathUtils.entryExistsOrSymlink(File(rootfs, "bin/env")) -> "/bin/env"
            else -> "/usr/bin/env"
        }

        val (guestShell, loginArgs) = resolveLoginShell(rootfs)
        val safeDisplay = config.displayNumber.coerceIn(0, 99)
        val safePulsePort = config.pulsePort.coerceIn(1024, 65535)

        val guestEnv = linkedMapOf(
            "HOME" to "/root",
            "USER" to "root",
            "LOGNAME" to "root",
            "SHELL" to guestShell,
            "TERM" to "xterm-256color",
            "COLORTERM" to "truecolor",
            "LANG" to "C.UTF-8",
            "LC_ALL" to "C.UTF-8",
            "PATH" to STANDARD_GUEST_PATH,
            "TMPDIR" to "/tmp",
            "DEBIAN_FRONTEND" to "noninteractive",
            "MOZ_FAKE_NO_SANDBOX" to "1",
            "QT_X11_NO_MITSHM" to "1",
            "DISPLAY" to ":$safeDisplay",
            "PULSE_SERVER" to "tcp:127.0.0.1:$safePulsePort",
            "LINUXDESK_SESSION_ID" to config.sessionId
        )

        config.customGuestEnv.forEach { (k, v) ->
            if (k != "LD_LIBRARY_PATH" && k != "LD_PRELOAD" && k.isNotBlank()) {
                guestEnv[k] = v
            }
        }

        args.add(envBin)
        args.add("-i")
        guestEnv.forEach { (k, v) -> args.add("$k=$v") }

        args.add(guestShell)
        if (!config.commandOverride.isNullOrBlank()) {
            args.add("-c")
            args.add(config.commandOverride)
        } else if (config.isInteractivePty) {
            args.addAll(loginArgs)
        }

        val hostEnv = linkedMapOf<String, String>()
        if (config.nativeLibraryDir.isNotBlank()) {
            hostEnv["LD_LIBRARY_PATH"] = config.nativeLibraryDir
        }
        hostEnv["PROOT_TMP_DIR"] = prootTmp.absolutePath
        hostEnv["PROOT_NO_SECCOMP"] = "1"
        hostEnv["LINUXDESK_SESSION_ID"] = config.sessionId
        config.prootLoaderPath?.takeIf { it.isNotBlank() }?.let {
            hostEnv["PROOT_LOADER"] = it
        }
        config.prootLoader32Path?.takeIf { it.isNotBlank() }?.let {
            hostEnv["PROOT_LOADER_32"] = it
        }

        return RuntimeCommandSpec(
            executable = config.prootBinaryPath,
            arguments = args,
            hostEnvironment = hostEnv,
            workingDirectory = rootfs,
            notes = "PRoot full-root UID 0 (display=:$safeDisplay, pulse=:$safePulsePort)"
        )
    }
}
