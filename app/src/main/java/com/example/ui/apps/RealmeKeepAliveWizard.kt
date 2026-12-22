package com.example.ui.apps

import android.annotation.SuppressLint
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.PowerManager
import android.os.SystemClock
import android.provider.Settings
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.BatteryAlert
import androidx.compose.material.icons.rounded.BatteryChargingFull
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.OpenInNew
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Shield
import androidx.compose.material.icons.rounded.Stop
import androidx.compose.material.icons.rounded.Warning
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.example.service.ForegroundLinuxService
import com.example.ui.theme.MonoFontFamily
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File

/**
 * Helper utilities for Realme UI / ColorOS / OxygenOS background survival detection
 * and Android system Settings deep-links.
 */
object RealmeKeepAliveHelper {

    private val OPLUS_MANUFACTURERS = setOf("realme", "oppo", "oneplus")

    fun isRealmeFamily(manufacturer: String = Build.MANUFACTURER): Boolean {
        val normalized = manufacturer.trim().lowercase()
        return OPLUS_MANUFACTURERS.any { normalized.contains(it) }
    }

    fun isIgnoringBatteryOptimizations(context: Context): Boolean {
        val pm = context.getSystemService(Context.POWER_SERVICE) as? PowerManager ?: return false
        return runCatching { pm.isIgnoringBatteryOptimizations(context.packageName) }.getOrDefault(false)
    }

    @SuppressLint("BatteryLife")
    fun openBatteryOptimizationExemption(context: Context) {
        val requestIntent = Intent(Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS).apply {
            data = Uri.parse("package:${context.packageName}")
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        val launched = runCatching {
            context.startActivity(requestIntent)
            true
        }.getOrDefault(false)
        if (!launched) {
            val fallback = Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS).apply {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            runCatching { context.startActivity(fallback) }
        }
    }

    fun openAppInfoSettings(context: Context) {
        val intent = Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS).apply {
            data = Uri.parse("package:${context.packageName}")
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        runCatching { context.startActivity(intent) }
    }
}

private enum class SurvivalTestStatus {
    IDLE,
    RUNNING,
    PASSED,
    THROTTLED
}

/**
 * Realme UI / ColorOS Background Survival Keep-Alive Wizard & Diagnostic Tool.
 *
 * Auto-launches on first run on Realme / OPPO / OnePlus devices (e.g., Realme GT 7 on Android 17),
 * and remains accessible anytime from Settings -> System / Linux Runtime.
 */
@Composable
fun RealmeKeepAliveWizardDialog(
    onDismiss: (markDontShowAgain: Boolean) -> Unit
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val isOplus = remember { RealmeKeepAliveHelper.isRealmeFamily() }
    var batteryExempt by remember { mutableStateOf(RealmeKeepAliveHelper.isIgnoringBatteryOptimizations(context)) }

    // Background Survival Diagnostic State
    var selectedDurationSec by remember { mutableIntStateOf(180) } // 3 min default; 30s quick check option
    var testStatus by remember { mutableStateOf(SurvivalTestStatus.IDLE) }
    var testElapsedSec by remember { mutableIntStateOf(0) }
    var heartbeatCount by remember { mutableIntStateOf(0) }
    var maxGapSec by remember { mutableLongStateOf(0L) }
    var testSummary by remember { mutableStateOf<String?>(null) }
    var testJob by remember { mutableStateOf<Job?>(null) }

    LaunchedEffect(Unit) {
        // Periodically refresh battery exemption status when returning from System Settings
        while (true) {
            batteryExempt = RealmeKeepAliveHelper.isIgnoringBatteryOptimizations(context)
            delay(1500L)
        }
    }

    fun startSurvivalTest() {
        testJob?.cancel()
        val duration = selectedDurationSec
        testStatus = SurvivalTestStatus.RUNNING
        testElapsedSec = 0
        heartbeatCount = 0
        maxGapSec = 0L
        testSummary = "Heartbeat running — turn off screen and wait ${duration}s, then unlock to view result."

        // Ensure foreground service & wake lock are active during the background survival test
        runCatching {
            ForegroundLinuxService.startService(
                context = context,
                distroName = "Survival Test",
                backendBadge = "Keep-Alive",
                sessionCount = 1
            )
        }

        val logFile = File(context.filesDir, "keepalive_survival_test.log")
        testJob = scope.launch {
            val startMonoMs = SystemClock.elapsedRealtime()
            var lastBeatMonoMs = startMonoMs
            var maxObservedGapMs = 0L
            var beats = 0
            withContext(Dispatchers.IO) {
                runCatching {
                    logFile.writeText("START mono=$startMonoMs duration=${duration}s\n")
                }
            }
            while (true) {
                delay(5_000L)
                val nowMono = SystemClock.elapsedRealtime()
                val gapMs = nowMono - lastBeatMonoMs
                if (gapMs > maxObservedGapMs) maxObservedGapMs = gapMs
                lastBeatMonoMs = nowMono
                beats++
                val elapsed = ((nowMono - startMonoMs) / 1000L).toInt()
                testElapsedSec = elapsed.coerceAtMost(duration)
                heartbeatCount = beats
                maxGapSec = maxObservedGapMs / 1000L

                withContext(Dispatchers.IO) {
                    runCatching {
                        logFile.appendText("BEAT #$beats elapsed=${elapsed}s gap=${gapMs}ms\n")
                    }
                }
                if (elapsed >= duration) break
            }
            val survivedCleanly = maxObservedGapMs <= 20_000L
            testStatus = if (survivedCleanly) SurvivalTestStatus.PASSED else SurvivalTestStatus.THROTTLED
            testSummary = if (survivedCleanly) {
                "PASSED: Process survived ${duration}s with $beats heartbeats (max interval ${maxObservedGapMs / 1000L}s). Safe for long Linux builds & servers."
            } else {
                "THROTTLED: Process paused for ${maxObservedGapMs / 1000L}s during sleep ($beats beats). Apply the Realme UI steps above and re-test."
            }
        }
    }

    fun stopSurvivalTest() {
        testJob?.cancel()
        testJob = null
        testStatus = SurvivalTestStatus.IDLE
        testSummary = "Diagnostic cancelled."
    }

    Dialog(
        onDismissRequest = {
            testJob?.cancel()
            onDismiss(false)
        },
        properties = DialogProperties(usePlatformDefaultWidth = false)
    ) {
        Surface(
            modifier = Modifier
                .fillMaxWidth(0.94f)
                .clip(RoundedCornerShape(18.dp))
                .border(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.5f), RoundedCornerShape(18.dp))
                .testTag("realme_keep_alive_wizard"),
            color = MaterialTheme.colorScheme.surface,
            tonalElevation = 8.dp
        ) {
            Column(
                modifier = Modifier
                    .verticalScroll(rememberScrollState())
                    .padding(18.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                // Header
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                        modifier = Modifier.weight(1f)
                    ) {
                        Box(
                            modifier = Modifier
                                .size(40.dp)
                                .clip(RoundedCornerShape(12.dp))
                                .background(MaterialTheme.colorScheme.primary.copy(alpha = 0.18f)),
                            contentAlignment = Alignment.Center
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.Shield,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.primary,
                                modifier = Modifier.size(22.dp)
                            )
                        }
                        Column {
                            Text(
                                text = if (isOplus) "Realme UI Keep-Alive Wizard" else "Background Survival Wizard",
                                style = MaterialTheme.typography.titleMedium,
                                fontWeight = FontWeight.Bold,
                                color = MaterialTheme.colorScheme.onSurface
                            )
                            Text(
                                text = "${Build.MANUFACTURER} ${Build.MODEL} • Android ${Build.VERSION.RELEASE} (API ${Build.VERSION.SDK_INT})",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                    IconButton(
                        onClick = {
                            testJob?.cancel()
                            onDismiss(false)
                        },
                        modifier = Modifier.testTag("keep_alive_close_btn")
                    ) {
                        Icon(Icons.Rounded.Close, contentDescription = "Close Keep-Alive Wizard")
                    }
                }

                // Battery Exemption Status Banner
                Card(
                    colors = CardDefaults.cardColors(
                        containerColor = if (batteryExempt) {
                            Color(0xFF132A1C)
                        } else {
                            Color(0xFF33210D)
                        }
                    ),
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(12.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Icon(
                            imageVector = if (batteryExempt) Icons.Rounded.CheckCircle else Icons.Rounded.BatteryAlert,
                            contentDescription = null,
                            tint = if (batteryExempt) Color(0xFF4CAF50) else Color(0xFFFFB74D),
                            modifier = Modifier.size(22.dp)
                        )
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = if (batteryExempt) "Unrestricted Battery Enabled" else "Battery Optimization Active",
                                style = MaterialTheme.typography.labelLarge,
                                fontWeight = FontWeight.Bold,
                                color = Color.White
                            )
                            Text(
                                text = if (batteryExempt) {
                                    "Android Doze exemption is granted for LinuxDesk."
                                } else {
                                    "Realme UI may freeze or kill Linux shells with the screen off unless exempted."
                                },
                                style = MaterialTheme.typography.bodySmall,
                                color = Color.White.copy(alpha = 0.80f)
                            )
                        }
                    }
                }

                // Deep-Link Quick Actions
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Button(
                        onClick = { RealmeKeepAliveHelper.openBatteryOptimizationExemption(context) },
                        shape = RoundedCornerShape(10.dp),
                        contentPadding = PaddingValues(horizontal = 12.dp, vertical = 10.dp),
                        modifier = Modifier
                            .weight(1f)
                            .testTag("keep_alive_battery_btn")
                    ) {
                        Icon(Icons.Rounded.BatteryChargingFull, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(6.dp))
                        Text("Ignore Battery Opt.", fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
                    }
                    OutlinedButton(
                        onClick = { RealmeKeepAliveHelper.openAppInfoSettings(context) },
                        shape = RoundedCornerShape(10.dp),
                        contentPadding = PaddingValues(horizontal = 12.dp, vertical = 10.dp),
                        modifier = Modifier
                            .weight(1f)
                            .testTag("keep_alive_app_info_btn")
                    ) {
                        Icon(Icons.Rounded.OpenInNew, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(6.dp))
                        Text("Open App Info", fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
                    }
                }

                // Step-by-Step Realme UI Checklist
                Card(
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.55f)),
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(
                        modifier = Modifier.padding(12.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Text(
                            text = "Realme UI / ColorOS Survival Checklist",
                            style = MaterialTheme.typography.labelLarge,
                            fontWeight = FontWeight.Bold,
                            color = MaterialTheme.colorScheme.primary
                        )
                        KeepAliveStepRow(
                            step = "1",
                            text = "Settings › Battery › (Power saving settings ›) App battery management › LinuxDesk › Allow background activity"
                        )
                        KeepAliveStepRow(
                            step = "2",
                            text = "App info › Battery usage › Unrestricted (and Allow foreground activity)"
                        )
                        KeepAliveStepRow(
                            step = "3",
                            text = "Open Android Recents, tap the 3-dot menu on LinuxDesk, and Lock / Pin the app"
                        )
                        KeepAliveStepRow(
                            step = "4",
                            text = "Disable Power Saving Mode / Super Power Saving Mode during long Linux builds or SSH/VNC sessions"
                        )
                    }
                }

                HorizontalDivider(color = MaterialTheme.colorScheme.outline.copy(alpha = 0.3f))

                // Test Background Survival Diagnostic Tool
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(
                        text = "Test Background Survival Diagnostic",
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.Bold,
                        color = MaterialTheme.colorScheme.onSurface
                    )
                    Text(
                        text = "Spawns a timed background heartbeat every 5s. Start the test, turn off your screen, and unlock afterward to verify Realme UI did not suspend LinuxDesk.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        FilterChip(
                            selected = selectedDurationSec == 180,
                            onClick = { if (testStatus != SurvivalTestStatus.RUNNING) selectedDurationSec = 180 },
                            label = { Text("3 Minutes (Recommended)", fontSize = 11.sp) }
                        )
                        FilterChip(
                            selected = selectedDurationSec == 30,
                            onClick = { if (testStatus != SurvivalTestStatus.RUNNING) selectedDurationSec = 30 },
                            label = { Text("30s Quick Test", fontSize = 11.sp) }
                        )
                    }

                    if (testStatus == SurvivalTestStatus.RUNNING) {
                        val progress = (testElapsedSec.toFloat() / selectedDurationSec.coerceAtLeast(1).toFloat()).coerceIn(0f, 1f)
                        LinearProgressIndicator(
                            progress = { progress },
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(6.dp)
                                .clip(RoundedCornerShape(3.dp))
                        )
                        Text(
                            text = "Elapsed: ${testElapsedSec}s / ${selectedDurationSec}s • Heartbeats: $heartbeatCount • Max gap: ${maxGapSec}s",
                            fontFamily = MonoFontFamily,
                            fontSize = 11.sp,
                            color = MaterialTheme.colorScheme.primary
                        )
                    }

                    if (!testSummary.isNullOrBlank()) {
                        val statusColor = when (testStatus) {
                            SurvivalTestStatus.PASSED -> Color(0xFF4CAF50)
                            SurvivalTestStatus.THROTTLED -> Color(0xFFFFB74D)
                            else -> MaterialTheme.colorScheme.onSurfaceVariant
                        }
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            if (testStatus == SurvivalTestStatus.PASSED || testStatus == SurvivalTestStatus.THROTTLED) {
                                Icon(
                                    imageVector = if (testStatus == SurvivalTestStatus.PASSED) Icons.Rounded.CheckCircle else Icons.Rounded.Warning,
                                    contentDescription = null,
                                    tint = statusColor,
                                    modifier = Modifier.size(16.dp)
                                )
                            }
                            Text(
                                text = testSummary.orEmpty(),
                                style = MaterialTheme.typography.bodySmall,
                                color = statusColor
                            )
                        }
                    }

                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        if (testStatus == SurvivalTestStatus.RUNNING) {
                            OutlinedButton(
                                onClick = { stopSurvivalTest() },
                                shape = RoundedCornerShape(10.dp),
                                modifier = Modifier.testTag("keep_alive_stop_test_btn")
                            ) {
                                Icon(Icons.Rounded.Stop, contentDescription = null, modifier = Modifier.size(16.dp))
                                Spacer(Modifier.width(6.dp))
                                Text("Stop Test", fontSize = 12.sp)
                            }
                        } else {
                            Button(
                                onClick = { startSurvivalTest() },
                                shape = RoundedCornerShape(10.dp),
                                colors = ButtonDefaults.buttonColors(
                                    containerColor = MaterialTheme.colorScheme.secondaryContainer,
                                    contentColor = MaterialTheme.colorScheme.onSecondaryContainer
                                ),
                                modifier = Modifier.testTag("keep_alive_start_test_btn")
                            ) {
                                Icon(Icons.Rounded.PlayArrow, contentDescription = null, modifier = Modifier.size(16.dp))
                                Spacer(Modifier.width(6.dp))
                                Text("Start Background Survival Test", fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
                            }
                        }
                    }
                }

                HorizontalDivider(color = MaterialTheme.colorScheme.outline.copy(alpha = 0.3f))

                // Footer buttons
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    TextButton(
                        onClick = {
                            testJob?.cancel()
                            onDismiss(false)
                        }
                    ) {
                        Text("Remind Later")
                    }
                    Button(
                        onClick = {
                            testJob?.cancel()
                            onDismiss(true)
                        },
                        shape = RoundedCornerShape(10.dp),
                        modifier = Modifier.testTag("keep_alive_done_btn")
                    ) {
                        Text("Done (Don't Auto-Show)")
                    }
                }
            }
        }
    }
}

@Composable
private fun KeepAliveStepRow(step: String, text: String) {
    Row(
        verticalAlignment = Alignment.Top,
        horizontalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        Box(
            modifier = Modifier
                .size(20.dp)
                .clip(CircleShape)
                .background(MaterialTheme.colorScheme.primary.copy(alpha = 0.22f)),
            contentAlignment = Alignment.Center
        ) {
            Text(
                text = step,
                fontSize = 11.sp,
                fontWeight = FontWeight.Bold,
                color = MaterialTheme.colorScheme.primary
            )
        }
        Text(
            text = text,
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurface
        )
    }
}
