package com.example.service

import android.app.ActivityManager
import android.content.Context
import java.io.File

data class MemorySwapSnapshot(
    val ramUsedMb: Long = 0L,
    val ramTotalMb: Long = 0L,
    val swapUsedMb: Long = 0L,
    val swapTotalMb: Long = 0L,
    val lowMemory: Boolean = false
) {
    val ramUsageRatio: Float
        get() = if (ramTotalMb > 0L) (ramUsedMb.toFloat() / ramTotalMb.toFloat()).coerceIn(0f, 1f) else 0f

    val swapUsageRatio: Float
        get() = if (swapTotalMb > 0L) (swapUsedMb.toFloat() / swapTotalMb.toFloat()).coerceIn(0f, 1f) else 0f

    fun compactSummary(): String {
        val ramStr = if (ramTotalMb >= 1024L) {
            String.format(
                java.util.Locale.US,
                "RAM %.1f/%.1f GB",
                ramUsedMb / 1024.0,
                ramTotalMb / 1024.0
            )
        } else {
            "RAM ${ramUsedMb}/${ramTotalMb} MB"
        }
        return if (swapTotalMb > 0L) {
            val swapStr = if (swapTotalMb >= 1024L) {
                String.format(
                    java.util.Locale.US,
                    "Swap %.1f/%.1f GB",
                    swapUsedMb / 1024.0,
                    swapTotalMb / 1024.0
                )
            } else {
                "Swap ${swapUsedMb}/${swapTotalMb} MB"
            }
            "$ramStr • $swapStr"
        } else {
            ramStr
        }
    }
}

/**
 * Dynamically detects device RAM (8 / 12 / 16 GB on Realme GT 7, etc.) via
 * [ActivityManager.MemoryInfo] and live swap consumption from `/proc/meminfo`.
 */
object MemorySwapMonitor {

    private val WHITESPACE_REGEX = Regex("\\s+")

    fun sample(context: Context): MemorySwapSnapshot {
        val am = context.getSystemService(Context.ACTIVITY_SERVICE) as? ActivityManager
        var ramTotalMb = 0L
        var ramUsedMb = 0L
        var lowMem = false

        if (am != null) {
            val info = ActivityManager.MemoryInfo()
            am.getMemoryInfo(info)
            ramTotalMb = (info.totalMem / (1024L * 1024L)).coerceAtLeast(1L)
            val availMb = (info.availMem / (1024L * 1024L)).coerceAtLeast(0L)
            ramUsedMb = (ramTotalMb - availMb).coerceAtLeast(0L)
            lowMem = info.lowMemory
        }

        val procText = runCatching { File("/proc/meminfo").readText() }.getOrDefault("")
        val parsed = parseProcMemInfo(procText)

        if (ramTotalMb <= 0L && parsed.ramTotalMb > 0L) {
            ramTotalMb = parsed.ramTotalMb
            ramUsedMb = parsed.ramUsedMb
        }

        return MemorySwapSnapshot(
            ramUsedMb = ramUsedMb,
            ramTotalMb = ramTotalMb,
            swapUsedMb = parsed.swapUsedMb,
            swapTotalMb = parsed.swapTotalMb,
            lowMemory = lowMem
        )
    }

    /**
     * Pure-Kotlin parser for `/proc/meminfo` (unit-testable on JVM without Android framework).
     */
    fun parseProcMemInfo(raw: String): MemorySwapSnapshot {
        var memTotalKb = 0L
        var memAvailableKb = 0L
        var memFreeKb = 0L
        var swapTotalKb = 0L
        var swapFreeKb = 0L
        var foundCount = 0

        for (line in raw.lineSequence()) {
            val colonIdx = line.indexOf(':')
            if (colonIdx <= 0) continue
            val key = line.substring(0, colonIdx + 1)
            if (key != "MemTotal:" && key != "MemAvailable:" && key != "MemFree:" &&
                key != "SwapTotal:" && key != "SwapFree:"
            ) {
                continue
            }
            val rest = line.substring(colonIdx + 1).trim()
            val valueKb = rest.split(WHITESPACE_REGEX, limit = 2).firstOrNull()?.toLongOrNull() ?: continue
            when (key) {
                "MemTotal:" -> { memTotalKb = valueKb; foundCount++ }
                "MemAvailable:" -> { memAvailableKb = valueKb; foundCount++ }
                "MemFree:" -> { memFreeKb = valueKb; foundCount++ }
                "SwapTotal:" -> { swapTotalKb = valueKb; foundCount++ }
                "SwapFree:" -> { swapFreeKb = valueKb; foundCount++ }
            }
            if (foundCount >= 5) break
        }

        val ramTotalMb = memTotalKb / 1024L
        val availKb = if (memAvailableKb > 0L) memAvailableKb else memFreeKb
        val ramUsedMb = ((memTotalKb - availKb).coerceAtLeast(0L)) / 1024L
        val swapTotalMb = swapTotalKb / 1024L
        val swapUsedMb = ((swapTotalKb - swapFreeKb).coerceAtLeast(0L)) / 1024L

        return MemorySwapSnapshot(
            ramUsedMb = ramUsedMb,
            ramTotalMb = ramTotalMb,
            swapUsedMb = swapUsedMb,
            swapTotalMb = swapTotalMb
        )
    }
}
