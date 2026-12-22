package com.example.linux.runtime

import android.app.ActivityManager
import android.content.Context
import android.os.Process
import com.example.linux.nativebridge.NativePtyBridge
import com.example.linux.nativebridge.PosixSignals
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.withContext
import java.io.File
import java.util.UUID

enum class SessionState {
    STOPPED,
    STARTING,
    RUNNING,
    STOPPING,
    FAILED
}

enum class X11Transport {
    UNIX_SOCKET,
    TCP_LOOPBACK
}

data class SessionConfig(
    val sessionId: String = UUID.randomUUID().toString(),
    val distroId: String,
    val displayNumber: Int = 1,
    val pulsePort: Int = 4713,
    val x11Transport: X11Transport = X11Transport.TCP_LOOPBACK,
    val sharedDir: String = ""
) {
    val vncPort: Int get() = 5900 + displayNumber
}

data class SessionStatus(
    val config: SessionConfig,
    val state: SessionState = SessionState.STOPPED,
    val rootPid: Int = -1,
    val activeProcesses: Int = 0,
    val lastError: String? = null,
    val startedAtEpochMs: Long = 0L,
    val lowRamWarning: Boolean = false
)

/**
 * Orchestrates concurrent PRoot Linux sessions with:
 * - Immutable StateFlow<Map<String, SessionStatus>> state machine backed by SupervisorJob
 * - Per-session isolated display (:N), VNC port (5900+N), and PulseAudio port (4712+N)
 * - Available-RAM (< 15%) safety check via ActivityManager.MemoryInfo
 * - Orphan-proof /proc/<pid>/environ cleanup using LINUXDESK_SESSION_ID=<uuid>
 */
class LinuxSessionManager(private val context: Context? = null) {

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val _sessions = MutableStateFlow<Map<String, SessionStatus>>(emptyMap())
    val sessions: StateFlow<Map<String, SessionStatus>> = _sessions.asStateFlow()

    @Synchronized
    fun allocateSessionConfig(
        distroId: String,
        sharedDir: String = "",
        x11Transport: X11Transport = X11Transport.TCP_LOOPBACK
    ): SessionConfig {
        val activeDisplays = _sessions.value.values
            .filter { it.state == SessionState.STARTING || it.state == SessionState.RUNNING }
            .map { it.config.displayNumber }
            .toSet()

        var displayNum = 1
        while (displayNum in activeDisplays && displayNum < 64) {
            displayNum++
        }
        val pulsePort = 4712 + displayNum // :1 -> 4713, :2 -> 4714, ...
        return SessionConfig(
            sessionId = UUID.randomUUID().toString(),
            distroId = distroId,
            displayNumber = displayNum,
            pulsePort = pulsePort,
            x11Transport = x11Transport,
            sharedDir = sharedDir
        )
    }

    fun isLowRamDeviceState(): Boolean {
        val ctx = context ?: return false
        return runCatching {
            val am = ctx.getSystemService(Context.ACTIVITY_SERVICE) as? ActivityManager ?: return false
            val mi = ActivityManager.MemoryInfo()
            am.getMemoryInfo(mi)
            if (mi.totalMem <= 0L) return false
            val availRatio = mi.availMem.toDouble() / mi.totalMem.toDouble()
            mi.lowMemory || availRatio < 0.15
        }.getOrDefault(false)
    }

    fun markStarting(config: SessionConfig) {
        val lowRam = isLowRamDeviceState()
        _sessions.update { current ->
            current + (
                config.sessionId to SessionStatus(
                    config = config,
                    state = SessionState.STARTING,
                    startedAtEpochMs = System.currentTimeMillis(),
                    lowRamWarning = lowRam
                )
            )
        }
    }

    fun markRunning(sessionId: String, rootPid: Int) {
        _sessions.update { current ->
            val existing = current[sessionId] ?: return@update current
            current + (
                sessionId to existing.copy(
                    state = SessionState.RUNNING,
                    rootPid = rootPid,
                    activeProcesses = if (rootPid > 0) 1 else 0,
                    lastError = null
                )
            )
        }
    }

    fun markFailed(sessionId: String, error: String) {
        _sessions.update { current ->
            val existing = current[sessionId] ?: return@update current
            current + (
                sessionId to existing.copy(
                    state = SessionState.FAILED,
                    lastError = error,
                    activeProcesses = 0
                )
            )
        }
    }

    suspend fun stopSession(sessionId: String): Int = withContext(Dispatchers.IO) {
        _sessions.update { current ->
            val existing = current[sessionId] ?: return@update current
            current + (sessionId to existing.copy(state = SessionState.STOPPING))
        }

        val killed = reapProcessesMatchingSessionId(sessionId)

        _sessions.update { current ->
            val existing = current[sessionId] ?: return@update current
            current + (
                sessionId to existing.copy(
                    state = SessionState.STOPPED,
                    rootPid = -1,
                    activeProcesses = 0
                )
            )
        }
        killed
    }

    /**
     * Crash-recovery sweep: terminates any orphaned PRoot processes belonging to our UID
     * tagged with `LINUXDESK_SESSION_ID=` that are not in the active RUNNING set.
     */
    suspend fun reapOrphanedSessions(): Int = withContext(Dispatchers.IO) {
        val activeIds = _sessions.value.values
            .filter { it.state == SessionState.STARTING || it.state == SessionState.RUNNING }
            .map { it.config.sessionId }
            .toSet()

        val orphanPids = findPidsByEnvironPredicate { envText ->
            val idx = envText.indexOf("LINUXDESK_SESSION_ID=")
            if (idx < 0) false
            else {
                val end = envText.indexOf('\u0000', idx).let { if (it < 0) envText.length else it }
                val id = envText.substring(idx + "LINUXDESK_SESSION_ID=".length, end).trim()
                id.isNotEmpty() && id !in activeIds
            }
        }
        terminatePidSetGracefully(orphanPids)
    }

    suspend fun reapProcessesMatchingSessionId(sessionId: String): Int = withContext(Dispatchers.IO) {
        val marker = "LINUXDESK_SESSION_ID=$sessionId"
        val pids = findPidsByEnvironPredicate { envText -> envText.contains(marker) }
        terminatePidSetGracefully(pids)
    }

    private fun findPidsByEnvironPredicate(predicate: (String) -> Boolean): List<Int> {
        val myPid = runCatching { Process.myPid() }.getOrDefault(-1)
        val procDir = File("/proc")
        val entries = procDir.listFiles() ?: return emptyList()
        val matched = mutableListOf<Int>()
        for (entry in entries) {
            val pid = entry.name.toIntOrNull() ?: continue
            if (pid <= 1 || pid == myPid) continue
            val envFile = File(entry, "environ")
            if (!envFile.canRead()) continue
            val raw = runCatching { envFile.readBytes() }.getOrNull() ?: continue
            if (raw.isEmpty()) continue
            val text = String(raw, Charsets.UTF_8)
            if (predicate(text)) {
                matched.add(pid)
            }
        }
        return matched
    }

    private suspend fun terminatePidSetGracefully(pids: List<Int>): Int {
        if (pids.isEmpty()) return 0
        pids.forEach { pid -> sendSignalSafe(pid, PosixSignals.SIGTERM) }
        delay(1_500L)
        pids.forEach { pid ->
            if (File("/proc/$pid").exists()) {
                sendSignalSafe(pid, PosixSignals.SIGKILL)
            }
        }
        return pids.size
    }

    private fun sendSignalSafe(pid: Int, signal: Int) {
        if (NativePtyBridge.isNativeLoaded) {
            runCatching { NativePtyBridge.nativeSendSignal(pid, signal) }
        } else {
            runCatching { Process.sendSignal(pid, signal) }
        }
    }
}
