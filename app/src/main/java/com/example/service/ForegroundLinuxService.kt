package com.example.service

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.net.wifi.WifiManager
import android.os.Binder
import android.os.Build
import android.os.IBinder
import android.os.PowerManager
import androidx.core.app.NotificationCompat
import androidx.core.app.ServiceCompat
import com.example.MainActivity
import com.example.R
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

/**
 * Alias matching the architectural name `LinuxSessionService` while preserving
 * manifest and caller compatibility with `ForegroundLinuxService`.
 */
typealias LinuxSessionService = ForegroundLinuxService

data class LinuxServiceSnapshot(
    val isRunning: Boolean = false,
    val distroName: String = "Ubuntu 24.04 LTS",
    val backendBadge: String = "PRoot",
    val startedAtEpochMs: Long = 0L,
    val uptimeSeconds: Long = 0L,
    val activeSessionCount: Int = 0,
    val wakeLockHeld: Boolean = false,
    val wifiLockHeld: Boolean = false,
    val memorySwap: MemorySwapSnapshot = MemorySwapSnapshot()
)

/**
 * Foreground Linux Session Supervisor Service (`LinuxSessionService` / `ForegroundLinuxService`).
 *
 * - Keeps PRoot Linux sessions and background servers alive on Android 17 / Realme UI.
 * - Displays active session count, live RAM & Swap usage, and uptime in a persistent notification.
 * - Provides notification actions: New Session, Wake Lock On/Off, Exit All.
 * - Manages independent `PARTIAL_WAKE_LOCK` and `WifiManager.WifiLock` (`WIFI_MODE_FULL_LOW_LATENCY`).
 * - Triggers clean recursive process-tree teardown on Exit All / service destroy.
 */
class ForegroundLinuxService : Service() {

    companion object {
        const val CHANNEL_ID = "linuxcore_runtime_channel"
        const val NOTIFICATION_ID = 2404

        const val ACTION_START = "com.example.linuxdesk.ACTION_START_LINUX"
        const val ACTION_STOP = "com.example.linuxdesk.ACTION_STOP_LINUX"
        const val ACTION_NEW_SESSION = "com.example.linuxdesk.ACTION_NEW_SESSION"
        const val ACTION_TOGGLE_WAKELOCK = "com.example.linuxdesk.ACTION_TOGGLE_WAKELOCK"
        const val ACTION_TOGGLE_WIFILOCK = "com.example.linuxdesk.ACTION_TOGGLE_WIFILOCK"

        const val EXTRA_DISTRO_NAME = "extra_distro_name"
        const val EXTRA_BACKEND_BADGE = "extra_backend_badge"
        const val EXTRA_SESSION_COUNT = "extra_session_count"

        private val _serviceState = MutableStateFlow(LinuxServiceSnapshot())
        val serviceState: StateFlow<LinuxServiceSnapshot> = _serviceState.asStateFlow()

        @Volatile
        var onShutdownRequested: (() -> Unit)? = null

        @Volatile
        var onNewSessionRequested: (() -> Unit)? = null

        fun ensureChannelCreated(context: Context) {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                val channel = NotificationChannel(
                    CHANNEL_ID,
                    "LinuxDesk Runtime & Sessions",
                    NotificationManager.IMPORTANCE_LOW
                ).apply {
                    description = "Keeps active Linux containers, shells, and dev servers alive with live RAM & swap telemetry"
                    setShowBadge(false)
                }
                val nm = context.getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager
                nm?.createNotificationChannel(channel)
            }
        }

        fun startService(
            context: Context,
            distroName: String,
            backendBadge: String,
            sessionCount: Int = 1
        ) {
            ensureChannelCreated(context)
            val intent = Intent(context, ForegroundLinuxService::class.java).apply {
                action = ACTION_START
                putExtra(EXTRA_DISTRO_NAME, distroName)
                putExtra(EXTRA_BACKEND_BADGE, backendBadge)
                putExtra(EXTRA_SESSION_COUNT, sessionCount.coerceAtLeast(1))
            }
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                context.startForegroundService(intent)
            } else {
                context.startService(intent)
            }
        }

        fun stopService(context: Context) {
            if (!_serviceState.value.isRunning) {
                runCatching { context.stopService(Intent(context, ForegroundLinuxService::class.java)) }
                return
            }
            val intent = Intent(context, ForegroundLinuxService::class.java).apply {
                action = ACTION_STOP
            }
            runCatching { context.startService(intent) }
                .onFailure { runCatching { context.stopService(Intent(context, ForegroundLinuxService::class.java)) } }
        }

        fun toggleWakeLock(context: Context) {
            val intent = Intent(context, ForegroundLinuxService::class.java).apply {
                action = ACTION_TOGGLE_WAKELOCK
            }
            runCatching { context.startService(intent) }
        }

        fun toggleWifiLock(context: Context) {
            val intent = Intent(context, ForegroundLinuxService::class.java).apply {
                action = ACTION_TOGGLE_WIFILOCK
            }
            runCatching { context.startService(intent) }
        }

        fun updateActiveSessionCount(count: Int) {
            _serviceState.value = _serviceState.value.copy(activeSessionCount = count.coerceAtLeast(0))
        }
    }

    private val binder = LocalBinder()
    private val serviceScope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private var telemetryTickerJob: Job? = null
    private var wakeLock: PowerManager.WakeLock? = null
    private var wifiLock: WifiManager.WifiLock? = null

    inner class LocalBinder : Binder() {
        fun getService(): ForegroundLinuxService = this@ForegroundLinuxService
    }

    override fun onBind(intent: Intent?): IBinder = binder

    override fun onCreate() {
        super.onCreate()
        ensureChannelCreated(this)
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            ACTION_STOP -> {
                onShutdownRequested?.invoke()
                stopRuntimeForeground()
                return START_NOT_STICKY
            }

            ACTION_NEW_SESSION -> {
                onNewSessionRequested?.invoke()
                val launch = Intent(this, MainActivity::class.java).apply {
                    this.flags = Intent.FLAG_ACTIVITY_NEW_TASK or
                        Intent.FLAG_ACTIVITY_SINGLE_TOP or
                        Intent.FLAG_ACTIVITY_CLEAR_TOP
                }
                runCatching { startActivity(launch) }
                return START_STICKY
            }

            ACTION_TOGGLE_WAKELOCK -> {
                if (wakeLock?.isHeld == true) {
                    releaseWakeLock()
                } else {
                    acquireWakeLock()
                }
                refreshNotificationNow()
                return START_STICKY
            }

            ACTION_TOGGLE_WIFILOCK -> {
                if (wifiLock?.isHeld == true) {
                    releaseWifiLock()
                } else {
                    acquireWifiLock()
                }
                refreshNotificationNow()
                return START_STICKY
            }

            else -> {
                if (intent == null && !_serviceState.value.isRunning) {
                    stopSelf()
                    return START_NOT_STICKY
                }
                val distro = intent?.getStringExtra(EXTRA_DISTRO_NAME) ?: _serviceState.value.distroName
                val backend = intent?.getStringExtra(EXTRA_BACKEND_BADGE) ?: _serviceState.value.backendBadge
                val count = intent?.getIntExtra(EXTRA_SESSION_COUNT, _serviceState.value.activeSessionCount.coerceAtLeast(1))
                    ?: _serviceState.value.activeSessionCount.coerceAtLeast(1)
                startRuntimeForeground(distro, backend, count)
                return START_STICKY
            }
        }
    }

    private fun startRuntimeForeground(distroName: String, backendBadge: String, sessionCount: Int) {
        val current = _serviceState.value
        val startedAt = if (current.isRunning && current.startedAtEpochMs > 0L) {
            current.startedAtEpochMs
        } else {
            System.currentTimeMillis()
        }

        if (!current.isRunning) {
            acquireWakeLock()
            acquireWifiLock()
        }

        val memSnap = MemorySwapMonitor.sample(this)
        val elapsedSec = ((System.currentTimeMillis() - startedAt) / 1000L).coerceAtLeast(0L)
        _serviceState.value = LinuxServiceSnapshot(
            isRunning = true,
            distroName = distroName,
            backendBadge = backendBadge,
            startedAtEpochMs = startedAt,
            uptimeSeconds = elapsedSec,
            activeSessionCount = sessionCount.coerceAtLeast(0),
            wakeLockHeld = wakeLock?.isHeld == true,
            wifiLockHeld = wifiLock?.isHeld == true,
            memorySwap = memSnap
        )

        val notification = buildNotification(_serviceState.value)
        val fgsType = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE or ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC
        } else if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC
        } else {
            0
        }

        ServiceCompat.startForeground(this, NOTIFICATION_ID, notification, fgsType)

        telemetryTickerJob?.cancel()
        telemetryTickerJob = serviceScope.launch {
            while (true) {
                delay(5_000L)
                val snap = _serviceState.value
                if (!snap.isRunning) break
                val updatedMem = MemorySwapMonitor.sample(this@ForegroundLinuxService)
                val elapsed = ((System.currentTimeMillis() - startedAt) / 1000L).coerceAtLeast(0L)
                val next = snap.copy(
                    uptimeSeconds = elapsed,
                    wakeLockHeld = wakeLock?.isHeld == true,
                    wifiLockHeld = wifiLock?.isHeld == true,
                    memorySwap = updatedMem
                )
                _serviceState.value = next
                notifyUpdate(next)
            }
        }
    }

    private fun refreshNotificationNow() {
        val snap = _serviceState.value.copy(
            wakeLockHeld = wakeLock?.isHeld == true,
            wifiLockHeld = wifiLock?.isHeld == true,
            memorySwap = MemorySwapMonitor.sample(this)
        )
        _serviceState.value = snap
        if (snap.isRunning) {
            notifyUpdate(snap)
        }
    }

    private fun notifyUpdate(snap: LinuxServiceSnapshot) {
        val nm = getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager
        nm?.notify(NOTIFICATION_ID, buildNotification(snap))
    }

    private fun stopRuntimeForeground() {
        telemetryTickerJob?.cancel()
        releaseWakeLock()
        releaseWifiLock()
        _serviceState.value = _serviceState.value.copy(
            isRunning = false,
            uptimeSeconds = 0L,
            activeSessionCount = 0,
            wakeLockHeld = false,
            wifiLockHeld = false
        )
        ServiceCompat.stopForeground(this, ServiceCompat.STOP_FOREGROUND_REMOVE)
        stopSelf()
    }

    private fun buildNotification(snap: LinuxServiceSnapshot): Notification {
        val openIntent = PendingIntent.getActivity(
            this,
            0,
            Intent(this, MainActivity::class.java).apply {
                flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
            },
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val newSessionIntent = PendingIntent.getService(
            this,
            1,
            Intent(this, ForegroundLinuxService::class.java).apply { action = ACTION_NEW_SESSION },
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val wakeToggleIntent = PendingIntent.getService(
            this,
            2,
            Intent(this, ForegroundLinuxService::class.java).apply { action = ACTION_TOGGLE_WAKELOCK },
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val exitAllIntent = PendingIntent.getService(
            this,
            3,
            Intent(this, ForegroundLinuxService::class.java).apply { action = ACTION_STOP },
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val mins = snap.uptimeSeconds / 60
        val hrs = mins / 60
        val uptimeStr = if (hrs > 0) "${hrs}h ${mins % 60}m" else "${mins}m"
        val sessionsLabel = if (snap.activeSessionCount == 1) "1 session" else "${snap.activeSessionCount} sessions"
        val locksLabel = buildString {
            append(if (snap.wakeLockHeld) "Wake:ON" else "Wake:OFF")
            if (snap.wifiLockHeld) append(" • Wi-Fi:ON")
        }
        val memLine = snap.memorySwap.compactSummary()

        return NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(R.mipmap.ic_launcher)
            .setContentTitle("LinuxDesk • $sessionsLabel • ${snap.distroName}")
            .setContentText("$memLine • $uptimeStr")
            .setStyle(
                NotificationCompat.BigTextStyle()
                    .bigText("$memLine\nEngine: ${snap.backendBadge} • Uptime: $uptimeStr • $locksLabel")
            )
            .setOngoing(true)
            .setSilent(true)
            .setOnlyAlertOnce(true)
            .setContentIntent(openIntent)
            .addAction(0, "New Session", newSessionIntent)
            .addAction(0, if (snap.wakeLockHeld) "Wake Lock: ON" else "Wake Lock: OFF", wakeToggleIntent)
            .addAction(0, "Exit All", exitAllIntent)
            .setPriority(NotificationCompat.PRIORITY_LOW)
            .build()
    }

    private fun acquireWakeLock() {
        if (wakeLock?.isHeld == true) return
        val pm = getSystemService(Context.POWER_SERVICE) as? PowerManager ?: return
        wakeLock = pm.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "LinuxDesk::SessionWakeLock").apply {
            setReferenceCounted(false)
            acquire(12 * 60 * 60 * 1000L) // 12-hour safety ceiling
        }
    }

    private fun releaseWakeLock() {
        runCatching {
            if (wakeLock?.isHeld == true) wakeLock?.release()
        }
        wakeLock = null
    }

    @Suppress("DEPRECATION")
    private fun acquireWifiLock() {
        if (wifiLock?.isHeld == true) return
        runCatching {
            val wm = applicationContext.getSystemService(Context.WIFI_SERVICE) as? WifiManager ?: return
            val mode = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                WifiManager.WIFI_MODE_FULL_LOW_LATENCY
            } else {
                WifiManager.WIFI_MODE_FULL_HIGH_PERF
            }
            wifiLock = wm.createWifiLock(mode, "LinuxDesk::SessionWifiLock").apply {
                setReferenceCounted(false)
                acquire()
            }
        }
    }

    private fun releaseWifiLock() {
        runCatching {
            if (wifiLock?.isHeld == true) wifiLock?.release()
        }
        wifiLock = null
    }

    override fun onDestroy() {
        telemetryTickerJob?.cancel()
        releaseWakeLock()
        releaseWifiLock()
        serviceScope.cancel()
        _serviceState.value = _serviceState.value.copy(
            isRunning = false,
            wakeLockHeld = false,
            wifiLockHeld = false
        )
        super.onDestroy()
    }
}
