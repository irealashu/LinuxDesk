package com.example.linux.runtime

import android.content.Context
import android.os.Build
import android.system.Os
import com.example.domain.model.LinuxEngineCapabilities
import com.example.linux.nativebridge.NativePtyBridge
import java.io.File

/**
 * Probes device hardware virtualization (AVF / KVM), SELinux-compliant bundled binaries
 * inside nativeLibraryDir (libproot.so, libloader.so, libloader32.so, libbusybox.so),
 * native PTY availability, optional root su presence, and initializes BusyBox applet symlinks.
 */
class EngineCapabilityProber(private val context: Context) {

    fun probe(): LinuxEngineCapabilities {
        val nativeDir = File(context.applicationInfo.nativeLibraryDir)

        val proot = findExecutable(nativeDir, "libproot.so")
        val loader = findExecutable(nativeDir, "libproot-loader.so")
            ?: findExecutable(nativeDir, "libloader.so")
        val loader32 = findExecutable(nativeDir, "libproot-loader32.so")
            ?: findExecutable(nativeDir, "libloader32.so")
        val busybox = findExecutable(nativeDir, "libbusybox.so")
        val qemu = findExecutable(nativeDir, "libqemu-system-aarch64.so")
        val virgl = findExecutable(nativeDir, "libvirgl_test_server.so")

        val busyboxSetup = if (busybox != null) {
            ensureBusyBoxApplets(busybox)
        } else {
            BusyBoxBootstrapResult(null, null, 0)
        }

        val kvmFile = File("/dev/kvm")
        val kvmAccessible = kvmFile.exists() && kvmFile.canRead() && kvmFile.canWrite()
        val avfSupported = checkAvfSupport()
        val rootAvailable = checkSuAvailable()

        return LinuxEngineCapabilities(
            avfSupported = avfSupported,
            kvmAccessible = kvmAccessible,
            prootBinaryPath = proot?.absolutePath,
            prootLoaderPath = loader?.absolutePath,
            prootLoader32Path = loader32?.absolutePath,
            busyboxBinaryPath = busybox?.absolutePath,
            busyboxSymlinkPath = busyboxSetup.busyboxSymlink?.absolutePath,
            busyboxBinDir = busyboxSetup.binDir?.absolutePath,
            busyboxAppletCount = busyboxSetup.appletCount,
            qemuBinaryPath = qemu?.absolutePath,
            virglBinaryPath = virgl?.absolutePath,
            nativePtyLoaded = NativePtyBridge.isNativeLoaded,
            rootSuAvailable = rootAvailable,
            nativeLibraryDir = nativeDir.absolutePath
        )
    }

    private data class BusyBoxBootstrapResult(
        val busyboxSymlink: File?,
        val binDir: File?,
        val appletCount: Int
    )

    /**
     * BusyBox dispatches applets by basename(argv[0]). Because Android only packages
     * native executables named lib*.so inside nativeLibraryDir, we create symlinks
     * (busybox, ash, tar, awk, sed, vi, ...) inside filesDir/busybox_bin pointing to
     * <nativeLibraryDir>/libbusybox.so. On Android 10+ SELinux, execve() resolves the
     * symlink target inode in nativeLibraryDir (allowed) while keeping argv[0] as the applet name.
     */
    private fun ensureBusyBoxApplets(libBusybox: File): BusyBoxBootstrapResult {
        val binDir = File(context.filesDir, "busybox_bin").apply { mkdirs() }
        val busyboxSymlink = File(binDir, "busybox")
        val targetPath = libBusybox.absolutePath
        val stampFile = File(binDir, ".busybox_target")

        // Ensure primary 'busybox' symlink always points to current nativeLibraryDir (updates can relocate it)
        val currentTarget = runCatching { Os.readlink(busyboxSymlink.absolutePath) }.getOrNull()
        val stampLines = runCatching { stampFile.readLines() }.getOrDefault(emptyList())
        val cachedTarget = stampLines.firstOrNull()?.trim()
        val cachedCount = stampLines.getOrNull(1)?.trim()?.toIntOrNull()
        val needsRebuild = currentTarget != targetPath ||
            !stampFile.exists() ||
            cachedTarget != targetPath ||
            cachedCount == null || cachedCount <= 0

        if (needsRebuild) {
            runCatching {
                RootFsPathUtils.deletePathOrSymlink(busyboxSymlink)
                Os.symlink(targetPath, busyboxSymlink.absolutePath)
            }

            val applets = runCatching {
                val proc = ProcessBuilder(busyboxSymlink.absolutePath, "--list")
                    .redirectErrorStream(true)
                    .start()
                val out = proc.inputStream.bufferedReader().readLines()
                val exit = proc.waitFor()
                if (exit != 0) emptyList() else {
                    out.map { it.trim() }.filter { it.isNotEmpty() && !it.contains("/") && it != "busybox" }
                }
            }.getOrDefault(emptyList())

            if (applets.isEmpty()) {
                return BusyBoxBootstrapResult(
                    busyboxSymlink = null,
                    binDir = null,
                    appletCount = 0
                )
            }

            applets.forEach { applet ->
                runCatching {
                    val link = File(binDir, applet)
                    RootFsPathUtils.deletePathOrSymlink(link)
                    Os.symlink(targetPath, link.absolutePath)
                }
            }

            runCatching { stampFile.writeText("$targetPath\n${applets.size}") }
            return BusyBoxBootstrapResult(
                busyboxSymlink = busyboxSymlink,
                binDir = binDir,
                appletCount = applets.size
            )
        }

        // Fast warm-start path: symlink target matches current nativeLibraryDir & applet count is cached
        return BusyBoxBootstrapResult(
            busyboxSymlink = busyboxSymlink,
            binDir = binDir,
            appletCount = cachedCount
        )
    }

    private fun findExecutable(nativeDir: File, fileName: String): File? {
        val candidate = File(nativeDir, fileName)
        return if (candidate.exists() && candidate.isFile && candidate.canExecute()) {
            candidate
        } else null
    }

    private fun checkAvfSupport(): Boolean {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.UPSIDE_DOWN_CAKE) return false
        val hasVmClass = runCatching {
            Class.forName("android.system.virtualmachine.VirtualMachineManager")
            true
        }.getOrDefault(false)
        val sysPropSupported = readSystemProperty("ro.virtualization.supported") == "1" ||
            readSystemProperty("ro.boot.hypervisor.vm.supported") == "1" ||
            readSystemProperty("ro.boot.hypervisor.protected_vm.supported") == "1"
        return hasVmClass && (sysPropSupported || File("/dev/kvm").exists())
    }

    private fun readSystemProperty(key: String): String {
        return runCatching {
            val clazz = Class.forName("android.os.SystemProperties")
            val getMethod = clazz.getMethod("get", String::class.java, String::class.java)
            (getMethod.invoke(null, key, "") as? String).orEmpty()
        }.getOrDefault("")
    }

    private fun checkSuAvailable(): Boolean {
        val candidates = listOf(
            "/system/bin/su",
            "/system/xbin/su",
            "/sbin/su",
            "/vendor/bin/su",
            "/data/adb/ksu/bin/su",
            "/data/adb/magisk/su"
        )
        return candidates.any { path ->
            val f = File(path)
            f.exists() && f.canExecute()
        }
    }
}
