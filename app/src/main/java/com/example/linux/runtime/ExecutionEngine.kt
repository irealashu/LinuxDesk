package com.example.linux.runtime

import android.content.Context
import android.net.ConnectivityManager
import com.example.data.local.LinuxInstanceEntity
import com.example.domain.model.LinuxBackendType
import com.example.domain.model.LinuxDistro
import com.example.domain.model.LinuxEngineCapabilities
import com.example.linux.nativebridge.InteractivePtySession
import com.example.linux.nativebridge.PtySessionFactory
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.io.File

data class EngineLaunchPlan(
    val backend: LinuxBackendType,
    val executable: String,
    val arguments: List<String>,
    val environment: Map<String, String>,
    val workingDirectory: File,
    val notes: String
)

interface LinuxExecutionEngine {
    val backendType: LinuxBackendType
    fun isAvailable(capabilities: LinuxEngineCapabilities, instance: LinuxInstanceEntity): Boolean
    fun buildLaunchPlan(
        context: Context,
        capabilities: LinuxEngineCapabilities,
        instance: LinuxInstanceEntity,
        commandOverride: String? = null,
        sessionConfig: SessionConfig? = null
    ): EngineLaunchPlan
}

/**
 * Backend A: Android Virtualization Framework (AVF) / KVM hardware-accelerated VM launcher.
 */
class AvfEngine : LinuxExecutionEngine {
    override val backendType: LinuxBackendType = LinuxBackendType.AVF

    override fun isAvailable(capabilities: LinuxEngineCapabilities, instance: LinuxInstanceEntity): Boolean {
        val diskReady = !instance.diskImagePath.isNullOrBlank() && File(instance.diskImagePath).exists()
        return capabilities.avfSupported && capabilities.kvmAccessible && diskReady
    }

    override fun buildLaunchPlan(
        context: Context,
        capabilities: LinuxEngineCapabilities,
        instance: LinuxInstanceEntity,
        commandOverride: String?,
        sessionConfig: SessionConfig?
    ): EngineLaunchPlan {
        val qemuBin = capabilities.qemuBinaryPath ?: "/system/bin/sh"
        val args = if (capabilities.qemuBinaryPath != null && !instance.diskImagePath.isNullOrBlank()) {
            listOf(
                "-machine", "virt,accel=kvm",
                "-cpu", "host",
                "-smp", instance.allocatedCpuCores.coerceIn(1, 8).toString(),
                "-m", instance.allocatedRamMb.coerceIn(512, 8192).toString(),
                "-drive", "if=virtio,file=${instance.diskImagePath},format=qcow2",
                "-nographic",
                "-serial", "mon:stdio",
                "-netdev", "user,id=net0,hostfwd=tcp:127.0.0.1:2222-:22,hostfwd=tcp:127.0.0.1:5901-:5901",
                "-device", "virtio-net-pci,netdev=net0"
            )
        } else {
            listOf("-c", "echo 'AVF VM requires a provisioned ARM64 qcow2 disk image'; exec /system/bin/sh")
        }
        return EngineLaunchPlan(
            backend = LinuxBackendType.AVF,
            executable = qemuBin,
            arguments = args,
            environment = defaultLinuxEnv(instance, File(instance.rootfsPath), capabilities),
            workingDirectory = File(instance.rootfsPath).apply { mkdirs() },
            notes = "Hardware-accelerated AVF/KVM ARM64 Linux kernel"
        )
    }
}

/**
 * Backend B: Universal rootless PRoot userspace container executing bundled libproot.so
 * + libloader.so from nativeLibraryDir (SELinux W^X compliant on Android 10-17+).
 */
class PRootEngine : LinuxExecutionEngine {
    override val backendType: LinuxBackendType = LinuxBackendType.PROOT
    private val prootBackend = ProotBackend()

    override fun isAvailable(capabilities: LinuxEngineCapabilities, instance: LinuxInstanceEntity): Boolean {
        val rootfs = File(instance.rootfsPath)
        val hasShell = hasGuestShell(rootfs)
        return capabilities.prootBinaryPath != null && hasShell
    }

    override fun buildLaunchPlan(
        context: Context,
        capabilities: LinuxEngineCapabilities,
        instance: LinuxInstanceEntity,
        commandOverride: String?,
        sessionConfig: SessionConfig?
    ): EngineLaunchPlan {
        val prootBin = requireNotNull(capabilities.prootBinaryPath) { "libproot.so not bundled in jniLibs" }
        val rootfs = File(instance.rootfsPath).apply { mkdirs() }
        val safeInstanceId = instance.id.replace(Regex("[^a-zA-Z0-9._-]"), "_").ifBlank { "default" }
        val prootTmp = File(context.cacheDir, "proot_tmp/$safeInstanceId").apply { mkdirs() }
        val devShm = File(context.cacheDir, "proot_shm/$safeInstanceId").apply { mkdirs() }
        val syntheticProcDir = File(context.cacheDir, "proot_proc").apply { mkdirs() }
        val androidShared = File(context.getExternalFilesDir(null) ?: context.filesDir, "shared").apply { mkdirs() }
        val linuxDeskHome = File(context.filesDir, "linux_rootfs/home/ubuntu").apply { mkdirs() }
        val sharedStorage = File("/storage/emulated/0").takeIf { it.exists() && it.canRead() }

        val knownDistro = LinuxDistro.entries.firstOrNull { it.id == instance.distroId }
        val packageManager = knownDistro?.packageManager ?: RootFsPathUtils.detectPackageManager(rootfs)
        // Always ensure PRoot package manager configs, sudo shim, partial dirs & full-root admin profile exist
        RootFsPathUtils.ensurePRootPackageManagerConfig(rootfs, packageManager)
        RootfsAdminProvisioner.provision(rootfs)

        val parsedExtraBinds = InstanceConfigUtils.parseExtraBinds(instance.extraBinds)
        val parsedCustomEnv = LinkedHashMap(InstanceConfigUtils.parseCustomEnvVars(instance.customEnvVars))
        if (instance.hostname.isNotBlank()) {
            parsedCustomEnv.putIfAbsent("HOSTNAME", instance.hostname.trim())
        }
        if (instance.lowMemoryMode) {
            parsedCustomEnv["LINUXDESK_LOW_MEMORY"] = "1"
            parsedCustomEnv["XFWM4_COMPOSITOR"] = "off"
            parsedCustomEnv["VNC_DEPTH"] = "16"
        }

        val featureFlags = ProotBackend.probeFeatureFlags(prootBin, capabilities.nativeLibraryDir)
        val spec = ProotCommandBuilder.build(
            ProotCommandBuilder.FullRootLaunchConfig(
                rootfsDir = rootfs,
                nativeLibraryDir = capabilities.nativeLibraryDir,
                prootBinaryPath = prootBin,
                prootLoaderPath = capabilities.prootLoaderPath,
                prootLoader32Path = capabilities.prootLoader32Path,
                prootTmpDir = prootTmp,
                syntheticProcDir = syntheticProcDir,
                sharedDir = androidShared,
                linuxDeskHomeDir = linuxDeskHome,
                sharedStorageDir = sharedStorage,
                extraBinds = parsedExtraBinds,
                sessionId = sessionConfig?.sessionId ?: java.util.UUID.randomUUID().toString(),
                displayNumber = sessionConfig?.displayNumber ?: 1,
                pulsePort = sessionConfig?.pulsePort ?: 4713,
                customGuestEnv = parsedCustomEnv,
                commandOverride = commandOverride,
                isInteractivePty = capabilities.nativePtyLoaded,
                featureFlags = featureFlags
            )
        )

        return EngineLaunchPlan(
            backend = LinuxBackendType.PROOT,
            executable = spec.executable,
            arguments = spec.arguments,
            environment = spec.hostEnvironment,
            workingDirectory = spec.workingDirectory,
            notes = "PRoot full-root (${instance.name}) via ${File(prootBin).name}"
        )
    }

    private fun hasGuestShell(rootfs: File): Boolean = RootFsPathUtils.hasValidRootFsShell(rootfs)

    private fun resolveGuestShell(rootfs: File): String = RootFsPathUtils.detectDefaultShell(rootfs)
}

/**
 * Backend C: QEMU Full System Emulation (TCG) for unmodified ARM64 Linux kernels.
 */
class QemuEngine : LinuxExecutionEngine {
    override val backendType: LinuxBackendType = LinuxBackendType.QEMU

    override fun isAvailable(capabilities: LinuxEngineCapabilities, instance: LinuxInstanceEntity): Boolean {
        val hasDisk = !instance.diskImagePath.isNullOrBlank() && File(instance.diskImagePath).exists()
        return capabilities.qemuBinaryPath != null && hasDisk
    }

    override fun buildLaunchPlan(
        context: Context,
        capabilities: LinuxEngineCapabilities,
        instance: LinuxInstanceEntity,
        commandOverride: String?,
        sessionConfig: SessionConfig?
    ): EngineLaunchPlan {
        val qemuBin = requireNotNull(capabilities.qemuBinaryPath) { "libqemu-system-aarch64.so not bundled" }
        val args = mutableListOf(
            "-machine", "virt",
            "-cpu", "cortex-a72",
            "-smp", instance.allocatedCpuCores.coerceIn(1, 8).toString(),
            "-m", instance.allocatedRamMb.coerceIn(512, 4096).toString(),
            "-nographic",
            "-serial", "mon:stdio",
            "-netdev", "user,id=net0,hostfwd=tcp:127.0.0.1:2222-:22,hostfwd=tcp:127.0.0.1:5901-:5901",
            "-device", "virtio-net-pci,netdev=net0"
        )
        if (!instance.kernelPath.isNullOrBlank() && File(instance.kernelPath).exists()) {
            args.addAll(listOf("-kernel", instance.kernelPath, "-append", "console=ttyAMA0 root=/dev/vda rw"))
        }
        if (!instance.diskImagePath.isNullOrBlank()) {
            args.addAll(listOf("-drive", "if=virtio,file=${instance.diskImagePath},format=qcow2"))
        }
        return EngineLaunchPlan(
            backend = LinuxBackendType.QEMU,
            executable = qemuBin,
            arguments = args,
            environment = mapOf(
                "TERM" to "xterm-256color",
                "COLORTERM" to "truecolor",
                "LD_LIBRARY_PATH" to capabilities.nativeLibraryDir
            ),
            workingDirectory = File(instance.rootfsPath).apply { mkdirs() },
            notes = "QEMU ARM64 full system emulation (TCG)"
        )
    }
}

/**
 * Backend D: Optional Rooted Chroot execution bypassing PRoot syscall overhead.
 */
class ChrootEngine : LinuxExecutionEngine {
    override val backendType: LinuxBackendType = LinuxBackendType.CHROOT

    override fun isAvailable(capabilities: LinuxEngineCapabilities, instance: LinuxInstanceEntity): Boolean {
        val rootfs = File(instance.rootfsPath)
        return capabilities.rootSuAvailable && RootFsPathUtils.hasValidRootFsShell(rootfs)
    }

    override fun buildLaunchPlan(
        context: Context,
        capabilities: LinuxEngineCapabilities,
        instance: LinuxInstanceEntity,
        commandOverride: String?,
        sessionConfig: SessionConfig?
    ): EngineLaunchPlan {
        val rootfs = instance.rootfsPath
        val guestShell = RootFsPathUtils.detectDefaultShell(File(rootfs))
        val guestUser = instance.username.trim().ifBlank { "root" }
        val guestHome = if (guestUser == "root") "/root" else "/home/$guestUser"
        val chrootCommand = if (!commandOverride.isNullOrBlank()) {
            val escaped = commandOverride.replace("'", "'\"'\"'")
            "$guestShell -c '$escaped'"
        } else {
            "$guestShell -l"
        }
        val script = """
            mkdir -p "$rootfs/dev/pts" "$rootfs/proc" "$rootfs/sys" 2>/dev/null || true
            mount -o bind /dev "$rootfs/dev" 2>/dev/null || true
            mount -o bind /dev/pts "$rootfs/dev/pts" 2>/dev/null || true
            mount -t proc proc "$rootfs/proc" 2>/dev/null || true
            mount -t sysfs sysfs "$rootfs/sys" 2>/dev/null || true
            exec chroot "$rootfs" /usr/bin/env -i HOME=$guestHome TERM=xterm-256color LANG=C.UTF-8 PATH=/usr/local/sbin:/usr/local/bin:/usr/sbin:/usr/bin:/sbin:/bin $chrootCommand
        """.trimIndent()
        return EngineLaunchPlan(
            backend = LinuxBackendType.CHROOT,
            executable = "su",
            arguments = listOf("-c", script),
            environment = defaultLinuxEnv(instance, File(rootfs), capabilities),
            workingDirectory = File(rootfs),
            notes = "Rooted native chroot mode"
        )
    }
}

/**
 * Always-available Host Android Linux Kernel execution engine:
 * Uses bundled BusyBox ash symlink (with all 396 GNU/POSIX applets on PATH) if executable,
 * otherwise falls back to /system/bin/sh.
 */
class HostLinuxEngine : LinuxExecutionEngine {
    override val backendType: LinuxBackendType = LinuxBackendType.NATIVE_SH

    override fun isAvailable(capabilities: LinuxEngineCapabilities, instance: LinuxInstanceEntity): Boolean = true

    override fun buildLaunchPlan(
        context: Context,
        capabilities: LinuxEngineCapabilities,
        instance: LinuxInstanceEntity,
        commandOverride: String?,
        sessionConfig: SessionConfig?
    ): EngineLaunchPlan {
        val rootfs = File(instance.rootfsPath).apply { mkdirs() }
        val homeDir = File(rootfs, "home/${instance.username}").apply { mkdirs() }
        val busyboxLink = capabilities.busyboxSymlinkPath?.takeIf { File(it).exists() }
        val executable = busyboxLink ?: "/system/bin/sh"
        val args = mutableListOf<String>()
        if (busyboxLink != null) {
            args.add("ash")
        }
        if (!commandOverride.isNullOrBlank()) {
            args.add("-c")
            args.add(commandOverride)
        } else if (capabilities.nativePtyLoaded) {
            args.add("-i")
        }
        return EngineLaunchPlan(
            backend = LinuxBackendType.NATIVE_SH,
            executable = executable,
            arguments = args,
            environment = defaultLinuxEnv(instance, rootfs, capabilities),
            workingDirectory = homeDir,
            notes = if (busyboxLink != null) {
                "Bundled BusyBox ash (${capabilities.busyboxAppletCount} Linux applets)"
            } else {
                "Direct Android Linux Kernel (/system/bin/sh)"
            }
        )
    }
}

private fun defaultLinuxEnv(
    instance: LinuxInstanceEntity,
    rootfs: File,
    capabilities: LinuxEngineCapabilities
): Map<String, String> {
    val homeDir = File(rootfs, "home/${instance.username}").apply { mkdirs() }
    val localBin = File(rootfs, "usr/local/bin").apply { mkdirs() }
    val tmpDir = File(rootfs, "tmp").apply { mkdirs() }
    val pathParts = buildList {
        add(localBin.absolutePath)
        capabilities.busyboxBinDir?.let { add(it) }
        add("/system/bin")
        add("/system/xbin")
        add("/vendor/bin")
    }
    return mapOf(
        "HOME" to homeDir.absolutePath,
        "ROOTFS" to rootfs.absolutePath,
        "TMPDIR" to tmpDir.absolutePath,
        "USER" to instance.username,
        "HOSTNAME" to instance.hostname,
        "TERM" to "xterm-256color",
        "COLORTERM" to "truecolor",
        "LANG" to "C.UTF-8",
        "PATH" to pathParts.joinToString(":")
    )
}

data class RuntimeEngineState(
    val capabilities: LinuxEngineCapabilities = LinuxEngineCapabilities(),
    val activeBackend: LinuxBackendType = LinuxBackendType.NATIVE_SH,
    val activeEngineNotes: String = "Initializing Linux runtime...",
    val activeSessionCount: Int = 0,
    val dnsServers: List<String> = listOf("1.1.1.1", "9.9.9.9")
)

/**
 * Coordinates capability probing, tiered backend selection (AVF -> PRoot -> QEMU -> Chroot -> Host BusyBox),
 * automatic /etc/resolv.conf DNS sync, and live PTY session spawning.
 */
class LinuxRuntimeManager(private val context: Context) {

    private val prober = EngineCapabilityProber(context)
    private val engines: List<LinuxExecutionEngine> = listOf(
        AvfEngine(),
        PRootEngine(),
        QemuEngine(),
        ChrootEngine(),
        HostLinuxEngine()
    )

    @Volatile
    private var fullProbeCompleted = false

    private val _state = MutableStateFlow(fastInitialState())
    val state: StateFlow<RuntimeEngineState> = _state.asStateFlow()

    private val activeSessions = mutableListOf<InteractivePtySession>()

    /**
     * Zero-subprocess fast startup probe safe to call on Main Thread (<2ms).
     * Full BusyBox symlink & capability probe runs immediately afterwards on Dispatchers.IO.
     */
    private fun fastInitialState(): RuntimeEngineState {
        val nativeDir = File(context.applicationInfo.nativeLibraryDir)
        val proot = File(nativeDir, "libproot.so").takeIf { it.isFile }?.absolutePath
        val loader = File(nativeDir, "libproot-loader.so").takeIf { it.isFile }?.absolutePath
            ?: File(nativeDir, "libloader.so").takeIf { it.isFile }?.absolutePath
        val busybox = File(nativeDir, "libbusybox.so").takeIf { it.isFile }?.absolutePath
        val caps = LinuxEngineCapabilities(
            prootBinaryPath = proot,
            prootLoaderPath = loader,
            busyboxBinaryPath = busybox,
            nativePtyLoaded = com.example.linux.nativebridge.NativePtyBridge.isNativeLoaded,
            nativeLibraryDir = nativeDir.absolutePath
        )
        val notes = if (proot != null) {
            "PRoot rootless Linux container engine ready"
        } else {
            "Host Android Linux Kernel (/system/bin/sh)"
        }
        return RuntimeEngineState(
            capabilities = caps,
            activeBackend = caps.recommendedBackend,
            activeEngineNotes = notes
        )
    }

    fun refreshCapabilities(): LinuxEngineCapabilities {
        val caps = prober.probe()
        fullProbeCompleted = true
        val notes = when {
            caps.prootBinaryPath != null && caps.busyboxAppletCount > 0 ->
                "PRoot + BusyBox (${caps.busyboxAppletCount} cmds) ready"
            caps.prootBinaryPath != null -> "PRoot rootless Linux container engine ready"
            caps.busyboxAppletCount > 0 -> "BusyBox (${caps.busyboxAppletCount} cmds) ready"
            else -> "Host Android Linux Kernel (/system/bin/sh)"
        }
        _state.value = _state.value.copy(
            capabilities = caps,
            activeBackend = caps.recommendedBackend,
            activeEngineNotes = notes
        )
        return caps
    }

    fun selectEngine(
        preferred: LinuxBackendType,
        instance: LinuxInstanceEntity
    ): LinuxExecutionEngine {
        val caps = _state.value.capabilities
        val chosen = engines.firstOrNull { it.backendType == preferred && it.isAvailable(caps, instance) }
            ?: engines.first { it.isAvailable(caps, instance) }
        return chosen
    }

    fun syncDnsResolvConf(rootfsDir: File): List<String> {
        val ipv4Servers = mutableListOf<String>()
        val ipv6Servers = mutableListOf<String>()
        runCatching {
            val cm = context.getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager
            val activeNet = cm?.activeNetwork
            val lp = if (activeNet != null) cm.getLinkProperties(activeNet) else null
            lp?.dnsServers?.forEach { addr ->
                val rawHost = addr.hostAddress
                val host = rawHost?.substringBefore('%')
                if (!host.isNullOrBlank()) {
                    if (host.contains(":")) {
                        // Skip link-local IPv6 (fe80::) because stripping %iface makes it unroutable in PRoot
                        if (!host.startsWith("fe80:", ignoreCase = true) && !addr.isLinkLocalAddress) {
                            ipv6Servers.add(host)
                        }
                    } else {
                        ipv4Servers.add(host)
                    }
                }
            }
        }
        val servers = mutableListOf<String>()
        servers.addAll(ipv4Servers)
        if ("1.1.1.1" !in servers) servers.add("1.1.1.1")
        if ("8.8.8.8" !in servers) servers.add("8.8.8.8")
        if ("9.9.9.9" !in servers) servers.add("9.9.9.9")
        servers.addAll(ipv6Servers)

        runCatching {
            val etcDir = File(rootfsDir, "etc").apply { mkdirs() }
            val resolv = File(etcDir, "resolv.conf")
            RootFsPathUtils.deletePathOrSymlink(resolv)
            val content = buildString {
                appendLine("# Auto-synced by LinuxDesk DNS Bridge")
                servers.distinct().forEach { ip -> appendLine("nameserver $ip") }
            }
            resolv.writeText(content)
        }
        val uniqueServers = servers.distinct()
        _state.value = _state.value.copy(dnsServers = uniqueServers)
        return uniqueServers
    }

    fun spawnInteractiveSession(
        instance: LinuxInstanceEntity,
        preferredBackend: LinuxBackendType = LinuxBackendType.fromName(instance.backendType),
        rows: Int = 28,
        cols: Int = 80,
        commandOverride: String? = null,
        sessionConfig: SessionConfig? = null
    ): Result<Pair<InteractivePtySession, EngineLaunchPlan>> {
        val caps = if (fullProbeCompleted) _state.value.capabilities else refreshCapabilities()
        val rootfsDir = File(instance.rootfsPath).apply { mkdirs() }

        val engine = selectEngine(preferredBackend, instance)
        val plan = engine.buildLaunchPlan(context, caps, instance, commandOverride, sessionConfig)
        // Sync active Android DNS after PRoot package-manager config so real Wi-Fi/cellular DNS is preserved
        syncDnsResolvConf(rootfsDir)

        SupportBundleExporter.recordLog(
            "proot",
            "Spawning ${instance.name} [${plan.backend.name}] session=${sessionConfig?.sessionId ?: "ephemeral"} display=:${sessionConfig?.displayNumber ?: 1} pulse=:${sessionConfig?.pulsePort ?: 4713}"
        )

        val sessionResult = PtySessionFactory.spawn(
            command = plan.executable,
            args = plan.arguments,
            env = plan.environment,
            workingDir = plan.workingDirectory,
            rows = rows,
            cols = cols
        )

        return sessionResult.map { session ->
            synchronized(activeSessions) {
                activeSessions.add(session)
                _state.value = _state.value.copy(
                    activeBackend = plan.backend,
                    activeEngineNotes = plan.notes,
                    activeSessionCount = activeSessions.count { it.isAlive }
                )
            }
            Pair(session, plan)
        }
    }

    fun terminateAllSessions() {
        synchronized(activeSessions) {
            activeSessions.forEach { it.terminate() }
            activeSessions.clear()
            _state.value = _state.value.copy(activeSessionCount = 0)
        }
    }
}
