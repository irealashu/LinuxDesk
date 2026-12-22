package com.example.linux.runtime

import android.app.admin.DevicePolicyManager
import android.content.Context
import android.os.Build
import android.os.Process
import android.os.StatFs
import android.os.UserManager
import com.example.domain.model.LinuxEngineCapabilities
import com.example.linux.StorageBridgeManager
import com.example.service.GuardrailState
import com.example.service.LinuxServiceSnapshot
import com.example.service.MemoryPressureLevel
import com.example.service.MemorySwapMonitor
import com.example.service.MemorySwapSnapshot
import com.example.service.ThermalLevel
import com.example.ui.apps.RealmeKeepAliveHelper

enum class DoctorCheckStatus(val badge: String) {
    PASS("PASS"),
    WARN("WARN"),
    FAIL("FAIL")
}

data class DoctorCheckItem(
    val id: String,
    val title: String,
    val status: DoctorCheckStatus,
    val summary: String,
    val remediation: String = ""
)

data class SystemDoctorInput(
    val supportedAbis: List<String>,
    val prootBundled: Boolean,
    val prootLoaderBundled: Boolean,
    val nativePtyReady: Boolean,
    val noSeccompEnabled: Boolean,
    val freeStorageMb: Long,
    val memorySwap: MemorySwapSnapshot,
    val guardrail: GuardrailState,
    val batteryOptimizationIgnored: Boolean,
    val serviceRunning: Boolean,
    val wakeLockHeld: Boolean,
    val wifiLockHeld: Boolean,
    val dnsServers: List<String>,
    val safTreeConfigured: Boolean,
    val allFilesAccessGranted: Boolean,
    val isWorkOrPrivateProfile: Boolean,
    val deviceModel: String,
    val androidSdkInt: Int,
    val appUid: Int
)

/**
 * Live diagnostic engine for the LinuxDesk System Doctor screen.
 * Evaluates ABI, PRoot binaries, PTY JNI, seccomp, storage, RAM/Swap & Android 17 MemoryLimiter,
 * thermal headroom, Realme UI battery optimization, cross-profile loopback isolation, DNS, and Storage Bridge.
 */
object SystemDoctorEngine {

    const val PHANTOM_PROC_DISABLE_CMD =
        "adb shell settings put global settings_enable_monitor_phantom_procs false"
    const val PHANTOM_PROC_MAX_CMD =
        "adb shell device_config put activity_manager max_phantom_processes 2147483647"

    fun runLiveDiagnostics(
        context: Context,
        capabilities: LinuxEngineCapabilities,
        serviceSnapshot: LinuxServiceSnapshot,
        guardrail: GuardrailState,
        dnsServers: List<String>,
        safTreeUri: String,
        noSeccompEnabled: Boolean = true
    ): List<DoctorCheckItem> {
        val freeMb = runCatching {
            StatFs(context.filesDir.absolutePath).availableBytes / (1024L * 1024L)
        }.getOrDefault(0L)

        val memSwap = if (serviceSnapshot.memorySwap.ramTotalMb > 0L) {
            serviceSnapshot.memorySwap
        } else {
            MemorySwapMonitor.sample(context)
        }

        val input = SystemDoctorInput(
            supportedAbis = Build.SUPPORTED_ABIS.toList(),
            prootBundled = !capabilities.prootBinaryPath.isNullOrBlank(),
            prootLoaderBundled = !capabilities.prootLoaderPath.isNullOrBlank(),
            nativePtyReady = capabilities.nativePtyLoaded,
            noSeccompEnabled = noSeccompEnabled,
            freeStorageMb = freeMb,
            memorySwap = memSwap,
            guardrail = guardrail,
            batteryOptimizationIgnored = RealmeKeepAliveHelper.isIgnoringBatteryOptimizations(context),
            serviceRunning = serviceSnapshot.isRunning,
            wakeLockHeld = serviceSnapshot.wakeLockHeld,
            wifiLockHeld = serviceSnapshot.wifiLockHeld,
            dnsServers = dnsServers,
            safTreeConfigured = safTreeUri.isNotBlank(),
            allFilesAccessGranted = StorageBridgeManager.hasAllFilesAccess(),
            isWorkOrPrivateProfile = detectWorkOrSecondaryProfile(context),
            deviceModel = "${Build.MANUFACTURER} ${Build.MODEL}",
            androidSdkInt = Build.VERSION.SDK_INT,
            appUid = runCatching { Process.myUid() }.getOrDefault(0)
        )
        return evaluateChecks(input)
    }

    /**
     * Pure-Kotlin diagnostic evaluator (unit-testable on JVM).
     */
    fun evaluateChecks(input: SystemDoctorInput): List<DoctorCheckItem> {
        val checks = mutableListOf<DoctorCheckItem>()

        // 1. 64-bit ARM64 / x86_64 ABI
        val hasArm64 = input.supportedAbis.any { it == "arm64-v8a" }
        val has64Bit = hasArm64 || input.supportedAbis.any { it == "x86_64" }
        checks += DoctorCheckItem(
            id = "abi",
            title = "64-bit CPU Architecture",
            status = when {
                hasArm64 -> DoctorCheckStatus.PASS
                has64Bit -> DoctorCheckStatus.WARN
                else -> DoctorCheckStatus.FAIL
            },
            summary = "Detected ABIs: ${input.supportedAbis.joinToString(", ").ifBlank { "unknown" }}",
            remediation = if (hasArm64) "" else "Primary target is arm64-v8a (Realme GT 7 / Dimensity 9400e)."
        )

        // 2. Bundled PRoot + Loader
        checks += DoctorCheckItem(
            id = "proot_binaries",
            title = "Bundled PRoot & Loader ELF Binaries",
            status = when {
                input.prootBundled && input.prootLoaderBundled -> DoctorCheckStatus.PASS
                input.prootBundled -> DoctorCheckStatus.WARN
                else -> DoctorCheckStatus.FAIL
            },
            summary = if (input.prootBundled) {
                "libproot.so ready • loader=${if (input.prootLoaderBundled) "present" else "fallback"}"
            } else {
                "libproot.so missing from nativeLibraryDir"
            },
            remediation = if (input.prootBundled) "" else "Rebuild with scripts/build-native.sh and extractNativeLibs=true."
        )

        // 3. Native PTY JNI Bridge
        checks += DoctorCheckItem(
            id = "pty_jni",
            title = "Native PTY (openpty / forkpty) JNI",
            status = if (input.nativePtyReady) DoctorCheckStatus.PASS else DoctorCheckStatus.WARN,
            summary = if (input.nativePtyReady) {
                "Full interactive PTY active (vim, htop, tmux, Ctrl+C supported)"
            } else {
                "Running in pipe-stream fallback mode"
            },
            remediation = if (input.nativePtyReady) "" else "Compile C++ native PTY library with Android NDK."
        )

        // 4. PROOT_NO_SECCOMP
        checks += DoctorCheckItem(
            id = "seccomp",
            title = "PRoot Seccomp & glibc 2.41+ Compatibility",
            status = if (input.noSeccompEnabled) DoctorCheckStatus.PASS else DoctorCheckStatus.WARN,
            summary = if (input.noSeccompEnabled) {
                "PROOT_NO_SECCOMP=1 active by default (prevents hangs on newer kernels/glibc)"
            } else {
                "Seccomp acceleration enabled (may hang on some Android 15–17 kernels)"
            }
        )

        // 5. Internal Storage
        checks += DoctorCheckItem(
            id = "storage",
            title = "Internal RootFS Storage Headroom",
            status = when {
                input.freeStorageMb >= 1024L -> DoctorCheckStatus.PASS
                input.freeStorageMb >= 300L -> DoctorCheckStatus.WARN
                else -> DoctorCheckStatus.FAIL
            },
            summary = "${input.freeStorageMb} MB free in app-private internal storage",
            remediation = if (input.freeStorageMb < 1024L) {
                "Free at least 1 GB before installing XFCE4 Desktop or large dev toolchains."
            } else ""
        )

        // 6. RAM, Swap & Android 17 MemoryLimiter:AnonSwap
        val incident = input.guardrail.memoryLimiterIncident
        val memStatus = when {
            incident.detected || input.guardrail.memoryPressure == MemoryPressureLevel.CRITICAL -> DoctorCheckStatus.FAIL
            input.guardrail.memoryPressure == MemoryPressureLevel.LOW -> DoctorCheckStatus.WARN
            else -> DoctorCheckStatus.PASS
        }
        val memSummary = buildString {
            append(input.memorySwap.compactSummary())
            append(" • Pressure: ${input.guardrail.memoryPressure.label}")
            if (incident.detected) append(" • Recent MemoryLimiter:AnonSwap kill detected!")
        }
        checks += DoctorCheckItem(
            id = "memory_limiter",
            title = "RAM, Swap & Android 17 Memory Limiter",
            status = memStatus,
            summary = memSummary,
            remediation = if (memStatus != DoctorCheckStatus.PASS) {
                "Run: adb shell am memory-limiter ignore ${input.appUid}  or enable Low-Memory Mode per instance."
            } else ""
        )

        // 7. Thermal Headroom
        val therm = input.guardrail.thermalLevel
        checks += DoctorCheckItem(
            id = "thermal",
            title = "SoC Thermal Status",
            status = when {
                therm.isSevereOrHigher -> DoctorCheckStatus.FAIL
                therm.isWarning -> DoctorCheckStatus.WARN
                else -> DoctorCheckStatus.PASS
            },
            summary = "Thermal state: ${therm.label}",
            remediation = if (therm.isWarning) "Reduce parallel compiles (make -j2) or pause XFCE desktop to cool Dimensity SoC." else ""
        )

        // 8. Battery Optimization / Realme UI Keep-Alive
        checks += DoctorCheckItem(
            id = "battery_keep_alive",
            title = "Battery Optimization & Realme UI Keep-Alive",
            status = if (input.batteryOptimizationIgnored) DoctorCheckStatus.PASS else DoctorCheckStatus.WARN,
            summary = if (input.batteryOptimizationIgnored) {
                "Unrestricted battery exemption granted"
            } else {
                "Battery optimization active — Realme UI may freeze background Linux sessions"
            },
            remediation = if (input.batteryOptimizationIgnored) "" else "Open Keep-Alive Wizard and allow background activity + lock app in Recents."
        )

        // 9. Cross-Profile Loopback Isolation
        checks += DoctorCheckItem(
            id = "profile_isolation",
            title = "Android Profile & Loopback Isolation",
            status = if (input.isWorkOrPrivateProfile) DoctorCheckStatus.WARN else DoctorCheckStatus.PASS,
            summary = if (input.isWorkOrPrivateProfile) {
                "Work Profile / Private Space detected — cross-profile 127.0.0.1 VNC/SSH blocked by Android"
            } else {
                "Primary personal user profile — local 127.0.0.1 VNC/SSH/PulseAudio loopback unobstructed"
            },
            remediation = if (input.isWorkOrPrivateProfile) "Run VNC/SSH clients inside the same profile as LinuxDesk." else ""
        )

        // 10. Foreground Service & Locks
        checks += DoctorCheckItem(
            id = "fgs_locks",
            title = "Linux Session Foreground Service",
            status = if (input.serviceRunning) DoctorCheckStatus.PASS else DoctorCheckStatus.WARN,
            summary = if (input.serviceRunning) {
                "Running • WakeLock=${if (input.wakeLockHeld) "ON" else "OFF"} • WiFiLock=${if (input.wifiLockHeld) "ON" else "OFF"}"
            } else {
                "Idle (starts automatically when a Linux container launches)"
            }
        )

        // 11. DNS & Storage Bridge
        checks += DoctorCheckItem(
            id = "dns_storage_bridge",
            title = "DNS Resolver & Android Storage Bridge",
            status = if (input.dnsServers.isNotEmpty()) DoctorCheckStatus.PASS else DoctorCheckStatus.WARN,
            summary = "DNS: ${input.dnsServers.joinToString(", ").ifBlank { "fallback 1.1.1.1" }} • SAF: ${if (input.safTreeConfigured) "Linked" else "Not set"} • All-Files: ${if (input.allFilesAccessGranted) "Granted" else "Optional"}"
        )

        return checks
    }

    fun formatReport(
        checks: List<DoctorCheckItem>,
        deviceModel: String,
        androidVersion: String,
        appUid: Int
    ): String = buildString {
        appendLine("=== LinuxDesk System Doctor Report ===")
        appendLine("Device: $deviceModel | Host: $androidVersion | UID: $appUid")
        appendLine("Summary: ${checks.count { it.status == DoctorCheckStatus.PASS }} PASS, " +
            "${checks.count { it.status == DoctorCheckStatus.WARN }} WARN, " +
            "${checks.count { it.status == DoctorCheckStatus.FAIL }} FAIL")
        appendLine()
        checks.forEach { item ->
            appendLine("[${item.status.badge}] ${item.title}")
            appendLine("  ${item.summary}")
            if (item.remediation.isNotBlank()) {
                appendLine("  Fix: ${item.remediation}")
            }
        }
        appendLine()
        appendLine("Useful ADB Commands (Android 17 / Realme GT 7):")
        appendLine("  adb shell am memory-limiter ignore $appUid")
        appendLine("  adb shell am memory-limiter status")
        appendLine("  $PHANTOM_PROC_DISABLE_CMD")
        appendLine("  $PHANTOM_PROC_MAX_CMD")
    }

    private fun detectWorkOrSecondaryProfile(context: Context): Boolean {
        return runCatching {
            val um = context.getSystemService(Context.USER_SERVICE) as? UserManager
            val dpm = context.getSystemService(Context.DEVICE_POLICY_SERVICE) as? DevicePolicyManager
            val isManaged = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R && um != null) {
                um.isManagedProfile
            } else {
                false
            }
            val hasProfileOwner = dpm?.activeAdmins?.any { dpm.isProfileOwnerApp(it.packageName) } == true
            val isNonSystemUser = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M && um != null) {
                !um.isSystemUser
            } else {
                false
            }
            isManaged || hasProfileOwner || isNonSystemUser
        }.getOrDefault(false)
    }
}
