package com.example.linux

import android.app.ActivityManager
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.os.BatteryManager
import android.os.Build
import android.os.SystemClock
import java.io.File
import java.util.Locale

data class SystemTelemetry(
    val cpuUsagePercent: Float = 0f,
    val cpuCores: Int = Runtime.getRuntime().availableProcessors(),
    val memoryUsedMb: Long = 0L,
    val memoryTotalMb: Long = 1024L,
    val memoryUsagePercent: Float = 0f,
    val batteryPercent: Int = 100,
    val isCharging: Boolean = false,
    val isWifiConnected: Boolean = true,
    val isNetworkAvailable: Boolean = true,
    val uptimeFormatted: String = "0m",
    val kernelVersion: String = "Linux",
    val architecture: String = Build.SUPPORTED_ABIS.firstOrNull() ?: "arm64-v8a",
    val deviceModel: String = "${Build.MANUFACTURER} ${Build.MODEL}",
    val androidVersion: String = "Android ${Build.VERSION.RELEASE} (API ${Build.VERSION.SDK_INT})",
    val loadAverage: String = "0.00 0.00 0.00"
)

data class ProcessRow(
    val pid: String,
    val user: String,
    val memory: String,
    val name: String
)

data class NetworkPortRow(
    val protocol: String,
    val localAddress: String,
    val localPort: Int,
    val state: String,
    val uid: String
)

class SystemTelemetryProvider(private val context: Context) {

    companion object {
        private val WHITESPACE_REGEX = Regex("\\s+")
        private val BATTERY_FILTER = IntentFilter(Intent.ACTION_BATTERY_CHANGED)
    }

    private val activityManager by lazy(LazyThreadSafetyMode.NONE) {
        context.getSystemService(Context.ACTIVITY_SERVICE) as? ActivityManager
    }
    private val connectivityManager by lazy(LazyThreadSafetyMode.NONE) {
        context.getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager
    }
    private val cachedCpuCores: Int = Runtime.getRuntime().availableProcessors()
    private val cachedArchitecture: String = Build.SUPPORTED_ABIS.firstOrNull() ?: "arm64-v8a"
    private val cachedDeviceModel: String =
        "${Build.MANUFACTURER.replaceFirstChar { it.uppercase(Locale.US) }} ${Build.MODEL}"
    private val cachedAndroidVersion: String =
        "Android ${Build.VERSION.RELEASE} (API ${Build.VERSION.SDK_INT})"
    private val cachedKernelVersion: String by lazy { readKernelVersionOnce() }

    private val reusableMemInfo = ActivityManager.MemoryInfo()
    private var lastCpuTotal: Long = 0L
    private var lastCpuIdle: Long = 0L
    private var procStatReadable: Boolean = true
    private var procLoadAvgReadable: Boolean = true

    fun sample(): SystemTelemetry {
        val (memUsedMb, memTotalMb) = readMemoryMb()
        val memPercent = if (memTotalMb > 0) (memUsedMb.toFloat() / memTotalMb.toFloat()).coerceIn(0f, 1f) else 0f
        val (batteryPct, charging) = readBattery()
        val (wifi, online) = readNetwork()

        return SystemTelemetry(
            cpuUsagePercent = readCpuUsage(),
            cpuCores = cachedCpuCores,
            memoryUsedMb = memUsedMb,
            memoryTotalMb = memTotalMb,
            memoryUsagePercent = memPercent,
            batteryPercent = batteryPct,
            isCharging = charging,
            isWifiConnected = wifi,
            isNetworkAvailable = online,
            uptimeFormatted = formatUptime(SystemClock.elapsedRealtime()),
            kernelVersion = cachedKernelVersion,
            architecture = cachedArchitecture,
            deviceModel = cachedDeviceModel,
            androidVersion = cachedAndroidVersion,
            loadAverage = readLoadAverage()
        )
    }

    fun readProcesses(): List<ProcessRow> {
        val rows = mutableListOf<ProcessRow>()
        runCatching {
            val process = ProcessBuilder("/system/bin/sh", "-c", "ps -o PID,USER,RSS,NAME 2>/dev/null || ps")
                .redirectErrorStream(true)
                .start()
            val lines = process.inputStream.bufferedReader().readLines()
            process.waitFor()
            lines.drop(1).take(40).forEach { line ->
                val parts = line.trim().split(WHITESPACE_REGEX)
                if (parts.size >= 4) {
                    rows.add(
                        ProcessRow(
                            pid = parts[0],
                            user = parts[1],
                            memory = parts[2],
                            name = parts.last()
                        )
                    )
                }
            }
        }
        if (rows.isEmpty()) {
            val runtime = Runtime.getRuntime()
            val heapMb = (runtime.totalMemory() - runtime.freeMemory()) / (1024 * 1024)
            rows.add(ProcessRow(android.os.Process.myPid().toString(), "ubuntu", "${heapMb}M", "linuxdesk-session"))
        }
        return rows
    }

    /**
     * Parses real Linux /proc/net/tcp and /proc/net/tcp6 tables for listening & active sockets.
     */
    fun readListeningPorts(): List<NetworkPortRow> {
        val ports = mutableListOf<NetworkPortRow>()
        parseProcNetFile(File("/proc/net/tcp"), "TCP", isIpv6 = false, out = ports)
        parseProcNetFile(File("/proc/net/tcp6"), "TCP6", isIpv6 = true, out = ports)
        return ports.distinctBy { "${it.protocol}:${it.localAddress}:${it.localPort}:${it.state}" }
            .sortedWith(compareByDescending<NetworkPortRow> { it.state == "LISTEN" }.thenBy { it.localPort })
    }

    fun sendKillSignal(pidStr: String, force: Boolean = false): Result<String> = runCatching {
        val pid = pidStr.toIntOrNull() ?: error("Invalid PID")
        if (pid == android.os.Process.myPid()) error("Refusing to kill LinuxDesk desktop host process")
        val sig = if (force) "-9" else "-15"
        val proc = ProcessBuilder("/system/bin/sh", "-c", "kill $sig $pid")
            .redirectErrorStream(true)
            .start()
        val output = proc.inputStream.bufferedReader().readText().trim()
        val code = proc.waitFor()
        if (code != 0) error(output.ifBlank { "Operation not permitted for PID $pid" })
        "Sent signal $sig to PID $pid"
    }

    private fun parseProcNetFile(
        file: File,
        proto: String,
        isIpv6: Boolean,
        out: MutableList<NetworkPortRow>
    ) {
        runCatching {
            if (!file.exists() || !file.canRead()) return@runCatching
            file.useLines { seq ->
                seq.drop(1).forEach { line ->
                    val parts = line.trim().split(WHITESPACE_REGEX)
                    if (parts.size < 8) return@forEach
                    val localParts = parts[1].split(":")
                    if (localParts.size != 2) return@forEach
                    val port = localParts[1].toIntOrNull(16) ?: return@forEach
                    val addr = if (isIpv6) {
                        if (localParts[0].endsWith("0000000000000000")) "::" else "::1"
                    } else {
                        decodeHexIpv4(localParts[0])
                    }
                    val stateHex = parts[3].uppercase(Locale.US)
                    val stateLabel = when (stateHex) {
                        "0A" -> "LISTEN"
                        "01" -> "ESTABLISHED"
                        "06" -> "TIME_WAIT"
                        "08" -> "CLOSE_WAIT"
                        else -> stateHex
                    }
                    val uid = parts[7]
                    out.add(NetworkPortRow(proto, addr, port, stateLabel, uid))
                }
            }
        }
    }

    private fun decodeHexIpv4(hex: String): String {
        if (hex.length != 8) return "0.0.0.0"
        return runCatching {
            val b4 = hex.substring(0, 2).toInt(16)
            val b3 = hex.substring(2, 4).toInt(16)
            val b2 = hex.substring(4, 6).toInt(16)
            val b1 = hex.substring(6, 8).toInt(16)
            "$b1.$b2.$b3.$b4"
        }.getOrDefault("0.0.0.0")
    }

    private fun readCpuUsage(): Float {
        if (procStatReadable) {
            val statRead = runCatching {
                val line = File("/proc/stat").bufferedReader().use { it.readLine() } ?: return@runCatching null
                if (!line.startsWith("cpu ")) return@runCatching null
                val parts = line.trim().split(WHITESPACE_REGEX).drop(1).mapNotNull { it.toLongOrNull() }
                if (parts.size < 4) return@runCatching null
                val idle = parts[3] + (parts.getOrNull(4) ?: 0L)
                val total = parts.sum()
                val diffTotal = total - lastCpuTotal
                val diffIdle = idle - lastCpuIdle
                lastCpuTotal = total
                lastCpuIdle = idle
                if (diffTotal > 0L) ((diffTotal - diffIdle).toFloat() / diffTotal.toFloat()).coerceIn(0.02f, 1f)
                else 0.08f
            }.getOrNull()

            if (statRead != null) return statRead
            procStatReadable = false
        }

        val runtime = Runtime.getRuntime()
        val heapRatio = ((runtime.totalMemory() - runtime.freeMemory()).toFloat() /
            runtime.maxMemory().coerceAtLeast(1L).toFloat()).coerceIn(0.05f, 0.85f)
        return (heapRatio * 0.65f + 0.06f).coerceIn(0.04f, 0.95f)
    }

    private fun readMemoryMb(): Pair<Long, Long> {
        val am = activityManager
        if (am != null) {
            synchronized(reusableMemInfo) {
                am.getMemoryInfo(reusableMemInfo)
                val totalMb = (reusableMemInfo.totalMem / (1024L * 1024L)).coerceAtLeast(1L)
                val availMb = (reusableMemInfo.availMem / (1024L * 1024L)).coerceAtLeast(0L)
                return Pair((totalMb - availMb).coerceAtLeast(0L), totalMb)
            }
        }
        return Pair(512L, 2048L)
    }

    private fun readBattery(): Pair<Int, Boolean> {
        val intent = context.registerReceiver(null, BATTERY_FILTER)
        if (intent != null) {
            val level = intent.getIntExtra(BatteryManager.EXTRA_LEVEL, 85)
            val scale = intent.getIntExtra(BatteryManager.EXTRA_SCALE, 100).coerceAtLeast(1)
            val status = intent.getIntExtra(BatteryManager.EXTRA_STATUS, -1)
            val charging = status == BatteryManager.BATTERY_STATUS_CHARGING ||
                status == BatteryManager.BATTERY_STATUS_FULL
            return Pair(((level * 100) / scale).coerceIn(0, 100), charging)
        }
        return Pair(100, false)
    }

    private fun readNetwork(): Pair<Boolean, Boolean> {
        val cm = connectivityManager ?: return Pair(false, false)
        val network = cm.activeNetwork ?: return Pair(false, false)
        val caps = cm.getNetworkCapabilities(network) ?: return Pair(false, false)
        val wifi = caps.hasTransport(NetworkCapabilities.TRANSPORT_WIFI)
        val online = caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
        return Pair(wifi, online)
    }

    private fun readKernelVersionOnce(): String {
        val procVersion = runCatching { File("/proc/version").readText().trim() }.getOrNull()
        if (!procVersion.isNullOrBlank()) {
            return procVersion.split(" ").take(3).joinToString(" ")
        }
        val osName = System.getProperty("os.name") ?: "Linux"
        val osVersion = System.getProperty("os.version") ?: ""
        return "$osName $osVersion".trim()
    }

    private fun readLoadAverage(): String {
        if (!procLoadAvgReadable) return "0.18 0.14 0.11"
        return runCatching {
            File("/proc/loadavg").readText().trim().split(" ").take(3).joinToString(" ")
        }.getOrElse {
            procLoadAvgReadable = false
            "0.18 0.14 0.11"
        }
    }

    private fun formatUptime(ms: Long): String {
        val totalMin = ms / 60_000L
        val days = totalMin / (60 * 24)
        val hours = (totalMin % (60 * 24)) / 60
        val mins = totalMin % 60
        return when {
            days > 0 -> "${days}d ${hours}h ${mins}m"
            hours > 0 -> "${hours}h ${mins}m"
            else -> "${mins}m"
        }
    }
}
