package com.example.service

import android.app.ActivityManager
import android.app.ApplicationExitInfo
import android.content.ComponentCallbacks2
import android.content.Context
import android.os.Build
import android.os.PowerManager
import android.os.Process

enum class ThermalLevel(val label: String, val badge: String, val severityRank: Int) {
    NONE("Nominal", "THERM:OK", 0),
    LIGHT("Warm (Light)", "THERM:WARM", 1),
    MODERATE("Moderate", "THERM:MOD", 2),
    SEVERE("Severe Throttling", "THERM:SEV", 3),
    CRITICAL("Critical Heat", "THERM:CRIT", 4),
    EMERGENCY("Emergency", "THERM:EMERG", 5),
    SHUTDOWN("Thermal Shutdown", "THERM:SHUT", 6);

    val isWarning: Boolean get() = severityRank >= MODERATE.severityRank
    val isSevereOrHigher: Boolean get() = severityRank >= SEVERE.severityRank

    companion object {
        fun fromPlatformStatus(status: Int): ThermalLevel = when (status) {
            0 -> NONE
            1 -> LIGHT
            2 -> MODERATE
            3 -> SEVERE
            4 -> CRITICAL
            5 -> EMERGENCY
            6 -> SHUTDOWN
            else -> NONE
        }
    }
}

enum class MemoryPressureLevel(val label: String, val badge: String) {
    NORMAL("Healthy", ""),
    MODERATE("Elevated", "MEM:ELEV"),
    LOW("Low Memory", "MEM:LOW"),
    CRITICAL("Critical (AnonSwap Risk)", "MEM:CRIT")
}

data class MemoryLimiterIncident(
    val detected: Boolean = false,
    val timestampMs: Long = 0L,
    val description: String = "",
    val appUid: Int = 0
) {
    fun ignoreAdbCommand(): String = "adb shell am memory-limiter ignore $appUid"
    fun statusAdbCommand(): String = "adb shell am memory-limiter status"
}

data class GuardrailState(
    val thermalLevel: ThermalLevel = ThermalLevel.NONE,
    val memoryPressure: MemoryPressureLevel = MemoryPressureLevel.NORMAL,
    val lastTrimLevel: Int = 0,
    val memoryLimiterIncident: MemoryLimiterIncident = MemoryLimiterIncident(),
    val memoryLimiterBannerDismissed: Boolean = false,
    val thermalWarningDismissed: Boolean = false
)

/**
 * Android 17 & Realme GT 7 Thermal & Memory Guardrails:
 * - Queries `ActivityManager.getHistoricalProcessExitReasons()` (API 30+) for `MemoryLimiter:AnonSwap` kills
 * - Maps `ComponentCallbacks2.onTrimMemory` levels & swap saturation into actionable pressure levels
 * - Observes `PowerManager.OnThermalStatusChangedListener` (API 29+)
 */
object ThermalMemoryGuard {

    const val MEMORY_LIMITER_SIGNATURE = "MemoryLimiter:AnonSwap"
    const val SWAP_WARNING_RATIO = 0.65f
    const val SWAP_CRITICAL_RATIO = 0.85f

    fun mapTrimLevelToPressure(trimLevel: Int): MemoryPressureLevel = when {
        trimLevel >= ComponentCallbacks2.TRIM_MEMORY_COMPLETE ||
            trimLevel == ComponentCallbacks2.TRIM_MEMORY_RUNNING_CRITICAL -> MemoryPressureLevel.CRITICAL
        trimLevel == ComponentCallbacks2.TRIM_MEMORY_RUNNING_LOW ||
            trimLevel == ComponentCallbacks2.TRIM_MEMORY_MODERATE -> MemoryPressureLevel.LOW
        trimLevel == ComponentCallbacks2.TRIM_MEMORY_RUNNING_MODERATE ||
            trimLevel == ComponentCallbacks2.TRIM_MEMORY_BACKGROUND ||
            trimLevel == ComponentCallbacks2.TRIM_MEMORY_UI_HIDDEN -> MemoryPressureLevel.MODERATE
        else -> MemoryPressureLevel.NORMAL
    }

    fun evaluateMemoryPressure(
        snapshot: MemorySwapSnapshot,
        lastTrimLevel: Int = 0
    ): MemoryPressureLevel {
        val trimPressure = mapTrimLevelToPressure(lastTrimLevel)
        val swapPressure = when {
            snapshot.lowMemory || snapshot.swapUsageRatio >= SWAP_CRITICAL_RATIO -> MemoryPressureLevel.CRITICAL
            snapshot.swapUsageRatio >= SWAP_WARNING_RATIO || snapshot.ramUsageRatio >= 0.85f -> MemoryPressureLevel.LOW
            snapshot.ramUsageRatio >= 0.72f -> MemoryPressureLevel.MODERATE
            else -> MemoryPressureLevel.NORMAL
        }
        return if (trimPressure.ordinal >= swapPressure.ordinal) trimPressure else swapPressure
    }

    fun isMemoryLimiterExit(reason: Int, description: String?): Boolean {
        if (description.isNullOrBlank()) return false
        return reason == ApplicationExitInfo.REASON_OTHER &&
            description.contains(MEMORY_LIMITER_SIGNATURE, ignoreCase = true)
    }

    fun checkHistoricalMemoryLimiterExit(context: Context): MemoryLimiterIncident {
        val uid = runCatching { Process.myUid() }.getOrDefault(0)
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.R) {
            return MemoryLimiterIncident(detected = false, appUid = uid)
        }
        return runCatching {
            val am = context.getSystemService(Context.ACTIVITY_SERVICE) as? ActivityManager
                ?: return MemoryLimiterIncident(detected = false, appUid = uid)
            val exits = am.getHistoricalProcessExitReasons(context.packageName, 0, 10)
            val hit = exits.firstOrNull { info ->
                isMemoryLimiterExit(info.reason, info.description)
            }
            if (hit != null) {
                MemoryLimiterIncident(
                    detected = true,
                    timestampMs = hit.timestamp,
                    description = hit.description.orEmpty(),
                    appUid = uid
                )
            } else {
                MemoryLimiterIncident(detected = false, appUid = uid)
            }
        }.getOrDefault(MemoryLimiterIncident(detected = false, appUid = uid))
    }

    fun queryCurrentThermalLevel(context: Context): ThermalLevel {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.Q) return ThermalLevel.NONE
        return runCatching {
            val pm = context.getSystemService(Context.POWER_SERVICE) as? PowerManager ?: return ThermalLevel.NONE
            ThermalLevel.fromPlatformStatus(pm.currentThermalStatus)
        }.getOrDefault(ThermalLevel.NONE)
    }

    /**
     * Registers a platform `PowerManager.OnThermalStatusChangedListener` on API 29+ and returns an
     * unregister callback safe to invoke from `Activity.onStop()`.
     */
    fun registerThermalListener(
        context: Context,
        onChanged: (ThermalLevel) -> Unit
    ): () -> Unit {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.Q) return {}
        val pm = context.getSystemService(Context.POWER_SERVICE) as? PowerManager ?: return {}
        val listener = PowerManager.OnThermalStatusChangedListener { status ->
            onChanged(ThermalLevel.fromPlatformStatus(status))
        }
        return try {
            pm.addThermalStatusListener(listener)
            onChanged(ThermalLevel.fromPlatformStatus(pm.currentThermalStatus))
            val unregister: () -> Unit = {
                runCatching { pm.removeThermalStatusListener(listener) }
            }
            unregister
        } catch (_: Throwable) {
            {}
        }
    }
}
