package com.example.ui.apps

import android.os.Build
import android.os.Process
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
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.ErrorOutline
import androidx.compose.material.icons.rounded.HealthAndSafety
import androidx.compose.material.icons.rounded.Info
import androidx.compose.material.icons.rounded.Memory
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Security
import androidx.compose.material.icons.rounded.Shield
import androidx.compose.material.icons.rounded.Stop
import androidx.compose.material.icons.rounded.Terminal
import androidx.compose.material.icons.rounded.Thermostat
import androidx.compose.material.icons.rounded.Warning
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.data.local.LinuxInstanceEntity
import com.example.linux.runtime.DoctorCheckStatus
import com.example.linux.runtime.LinuxSetupProfile
import com.example.linux.runtime.OpenSshHelper
import com.example.linux.runtime.SystemDoctorEngine
import com.example.service.GuardrailState
import com.example.ui.theme.MonoFontFamily

/**
 * Dismissible top-level Android 17 MemoryLimiter:AnonSwap and Severe Thermal warning banner
 * displayed in MainActivity when Android terminates a Linux process or SoC heat reaches SEVERE+.
 */
@Composable
fun Android17GuardrailBanner(
    guardrail: GuardrailState,
    onDismissMemoryBanner: () -> Unit,
    onDismissThermalBanner: () -> Unit,
    onOpenDoctor: () -> Unit,
    modifier: Modifier = Modifier
) {
    val clipboard = LocalClipboardManager.current
    var copiedCmd by remember { mutableStateOf(false) }

    LaunchedEffect(copiedCmd) {
        if (copiedCmd) {
            kotlinx.coroutines.delay(1800L)
            copiedCmd = false
        }
    }

    val showMemLimiter = guardrail.memoryLimiterIncident.detected && !guardrail.memoryLimiterBannerDismissed
    val showThermal = guardrail.thermalLevel.isSevereOrHigher && !guardrail.thermalWarningDismissed

    if (!showMemLimiter && !showThermal) return

    Column(
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = 10.dp, vertical = 6.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp)
    ) {
        if (showMemLimiter) {
            val incident = guardrail.memoryLimiterIncident
            val adbCmd = incident.ignoreAdbCommand()
            Surface(
                shape = RoundedCornerShape(12.dp),
                color = Color(0xFF3E191B),
                shadowElevation = 6.dp,
                modifier = Modifier
                    .fillMaxWidth()
                    .border(1.dp, Color(0xFFEF5350), RoundedCornerShape(12.dp))
                    .testTag("memory_limiter_warning_banner")
            ) {
                Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(
                            imageVector = Icons.Rounded.Warning,
                            contentDescription = "Memory Limiter Alert",
                            tint = Color(0xFFFF8A80),
                            modifier = Modifier.size(18.dp)
                        )
                        Spacer(Modifier.width(8.dp))
                        Text(
                            text = "Android 17 MemoryLimiter:AnonSwap Killed a Session",
                            color = Color.White,
                            fontWeight = FontWeight.Bold,
                            fontSize = 12.sp,
                            modifier = Modifier.weight(1f)
                        )
                        IconButton(
                            onClick = onDismissMemoryBanner,
                            modifier = Modifier.testTag("dismiss_memory_limiter_banner")
                        ) {
                            Icon(Icons.Rounded.Close, contentDescription = "Dismiss Banner", tint = Color.White, modifier = Modifier.size(18.dp))
                        }
                    }
                    Text(
                        text = "Android terminated a background Linux process due to anon/swap memory limits. Whitelist LinuxDesk via ADB or enable Low-Memory Mode:",
                        color = Color(0xFFFFCDD2),
                        fontSize = 11.sp
                    )
                    Text(
                        text = adbCmd,
                        fontFamily = MonoFontFamily,
                        fontSize = 11.sp,
                        color = Color(0xFFFFE082),
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(6.dp))
                            .background(Color(0xFF1A0A0B))
                            .padding(horizontal = 8.dp, vertical = 5.dp)
                    )
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Button(
                            onClick = {
                                clipboard.setText(AnnotatedString(adbCmd))
                                copiedCmd = true
                            },
                            colors = ButtonDefaults.buttonColors(containerColor = Color(0xFFD32F2F)),
                            shape = RoundedCornerShape(8.dp),
                            contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp),
                            modifier = Modifier.testTag("copy_memory_limiter_adb_btn")
                        ) {
                            Icon(Icons.Rounded.ContentCopy, contentDescription = null, modifier = Modifier.size(14.dp))
                            Spacer(Modifier.width(4.dp))
                            Text(if (copiedCmd) "Copied ADB Command" else "Copy ADB Command", fontSize = 11.sp)
                        }
                        OutlinedButton(
                            onClick = onOpenDoctor,
                            shape = RoundedCornerShape(8.dp),
                            contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp)
                        ) {
                            Text("System Doctor", color = Color.White, fontSize = 11.sp)
                        }
                    }
                }
            }
        }

        if (showThermal) {
            Surface(
                shape = RoundedCornerShape(12.dp),
                color = Color(0xFF3A240D),
                shadowElevation = 6.dp,
                modifier = Modifier
                    .fillMaxWidth()
                    .border(1.dp, Color(0xFFFFB74D), RoundedCornerShape(12.dp))
                    .testTag("thermal_warning_banner")
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Icon(Icons.Rounded.Thermostat, contentDescription = "Thermal Warning", tint = Color(0xFFFFB74D), modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(8.dp))
                    Text(
                        text = "SoC Thermal ${guardrail.thermalLevel.label}: reduce heavy builds or enable Low-Memory Mode.",
                        color = Color(0xFFFFE0B2),
                        fontSize = 11.sp,
                        modifier = Modifier.weight(1f)
                    )
                    IconButton(onClick = onDismissThermalBanner) {
                        Icon(Icons.Rounded.Close, contentDescription = "Dismiss Thermal Banner", tint = Color.White, modifier = Modifier.size(18.dp))
                    }
                }
            }
        }
    }
}

/**
 * Settings > System Doctor Category:
 * Runs live checks across ABI, PRoot binaries, PTY JNI, seccomp, storage, Android 17 MemoryLimiter,
 * Thermal headroom, Realme UI Keep-Alive, Work Profile loopback isolation, and exports a copyable report.
 */
@Composable
internal fun SystemDoctorCategoryContent(ctx: SettingsScreenContext) {
    val accent = MaterialTheme.colorScheme.primary
    val clipboard = LocalClipboardManager.current
    val appUid = remember { runCatching { Process.myUid() }.getOrDefault(0) }
    var copiedTag by remember { mutableStateOf<String?>(null) }

    LaunchedEffect(Unit) {
        ctx.onRunSystemDoctor()
    }
    LaunchedEffect(copiedTag) {
        if (copiedTag != null) {
            kotlinx.coroutines.delay(1800L)
            copiedTag = null
        }
    }

    val passCount = ctx.doctorChecks.count { it.status == DoctorCheckStatus.PASS }
    val warnCount = ctx.doctorChecks.count { it.status == DoctorCheckStatus.WARN }
    val failCount = ctx.doctorChecks.count { it.status == DoctorCheckStatus.FAIL }

    WinSectionTitle("Diagnostic Summary")
    WinSettingsCard {
        WinSettingRow(
            icon = Icons.Rounded.HealthAndSafety,
            title = "LinuxDesk System Doctor",
            subtitle = "$passCount passed • $warnCount warnings • $failCount issues (${ctx.telemetry.deviceModel})",
            trailing = {
                OutlinedButton(
                    onClick = ctx.onRunSystemDoctor,
                    shape = RoundedCornerShape(8.dp),
                    contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp),
                    modifier = Modifier.testTag("doctor_rerun_btn")
                ) {
                    Icon(Icons.Rounded.Refresh, contentDescription = null, modifier = Modifier.size(14.dp))
                    Spacer(Modifier.width(4.dp))
                    Text("Re-run", fontSize = 11.sp)
                }
            }
        )
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Button(
                onClick = {
                    val report = SystemDoctorEngine.formatReport(
                        checks = ctx.doctorChecks,
                        deviceModel = ctx.telemetry.deviceModel,
                        androidVersion = "${ctx.telemetry.androidVersion} (API ${Build.VERSION.SDK_INT})",
                        appUid = appUid
                    )
                    clipboard.setText(AnnotatedString(report))
                    copiedTag = "report"
                },
                colors = ButtonDefaults.buttonColors(containerColor = accent),
                shape = RoundedCornerShape(8.dp),
                modifier = Modifier.weight(1f).testTag("doctor_copy_report_btn")
            ) {
                Icon(Icons.Rounded.ContentCopy, contentDescription = null, modifier = Modifier.size(14.dp))
                Spacer(Modifier.width(6.dp))
                Text(if (copiedTag == "report") "Report Copied!" else "Copy Report", fontSize = 12.sp)
            }
            OutlinedButton(
                onClick = ctx.onOpenKeepAliveWizard,
                shape = RoundedCornerShape(8.dp),
                modifier = Modifier.weight(1f).testTag("doctor_open_keep_alive_btn")
            ) {
                Icon(Icons.Rounded.Shield, contentDescription = null, modifier = Modifier.size(14.dp))
                Spacer(Modifier.width(6.dp))
                Text("Keep-Alive Wizard", fontSize = 12.sp)
            }
        }
        val bundleLauncher = androidx.activity.compose.rememberLauncherForActivityResult(
            contract = androidx.activity.result.contract.ActivityResultContracts.CreateDocument("application/zip")
        ) { uri ->
            if (uri != null) ctx.onExportSupportBundle(uri)
        }
        OutlinedButton(
            onClick = { bundleLauncher.launch("linuxdesk-support-bundle.zip") },
            shape = RoundedCornerShape(8.dp),
            modifier = Modifier.fillMaxWidth().testTag("doctor_export_bundle_btn")
        ) {
            Text("Export Support Bundle (.zip)", fontSize = 12.sp)
        }
    }

    WinSectionTitle("Live Health Checks (${ctx.doctorChecks.size})")
    WinSettingsCard {
        if (ctx.doctorChecks.isEmpty()) {
            Text(
                text = "Running live system diagnostics…",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        } else {
            ctx.doctorChecks.forEachIndexed { idx, check ->
                if (idx > 0) {
                    HorizontalDivider(color = MaterialTheme.colorScheme.outline.copy(alpha = 0.25f))
                }
                val (statusColor, statusIcon) = when (check.status) {
                    DoctorCheckStatus.PASS -> Color(0xFF4CAF50) to Icons.Rounded.CheckCircle
                    DoctorCheckStatus.WARN -> Color(0xFFFFB74D) to Icons.Rounded.Warning
                    DoctorCheckStatus.FAIL -> Color(0xFFEF5350) to Icons.Rounded.ErrorOutline
                }
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.Top,
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Icon(
                        imageVector = statusIcon,
                        contentDescription = check.status.badge,
                        tint = statusColor,
                        modifier = Modifier.padding(top = 2.dp).size(18.dp)
                    )
                    Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                text = check.title,
                                style = MaterialTheme.typography.bodyMedium,
                                fontWeight = FontWeight.SemiBold,
                                modifier = Modifier.weight(1f)
                            )
                            Text(
                                text = check.status.badge,
                                fontFamily = MonoFontFamily,
                                fontSize = 10.sp,
                                fontWeight = FontWeight.Bold,
                                color = statusColor,
                                modifier = Modifier
                                    .clip(RoundedCornerShape(4.dp))
                                    .background(statusColor.copy(alpha = 0.16f))
                                    .padding(horizontal = 6.dp, vertical = 2.dp)
                            )
                        }
                        Text(
                            text = check.summary,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        if (check.remediation.isNotBlank()) {
                            Text(
                                text = "Fix: ${check.remediation}",
                                fontSize = 11.sp,
                                color = accent
                            )
                        }
                    }
                }
            }
        }
    }

    WinSectionTitle("Android 17 Memory Limiter & Phantom Process Killer (ADB)")
    WinSettingsCard {
        WinSettingRow(
            icon = Icons.Rounded.Memory,
            title = "Android 17 MemoryLimiter & Phantom Processes",
            subtitle = "App UID $appUid • Thermal: ${ctx.guardrail.thermalLevel.label} • Pressure: ${ctx.guardrail.memoryPressure.label}"
        )
        val adbEntries = listOf(
            "mem_ignore" to ("Ignore MemoryLimiter (UID $appUid)" to "adb shell am memory-limiter ignore $appUid"),
            "mem_status" to ("Check MemoryLimiter Status" to "adb shell am memory-limiter status"),
            "phantom_disable" to ("Disable Phantom Process Monitor" to SystemDoctorEngine.PHANTOM_PROC_DISABLE_CMD),
            "phantom_max" to ("Raise Max Phantom Processes" to SystemDoctorEngine.PHANTOM_PROC_MAX_CMD)
        )
        adbEntries.forEach { (key, pair) ->
            val (label, cmd) = pair
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(8.dp))
                    .background(MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.35f))
                    .padding(10.dp),
                verticalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(label, fontSize = 11.sp, fontWeight = FontWeight.SemiBold)
                    OutlinedButton(
                        onClick = {
                            clipboard.setText(AnnotatedString(cmd))
                            copiedTag = key
                        },
                        shape = RoundedCornerShape(6.dp),
                        contentPadding = PaddingValues(horizontal = 8.dp, vertical = 2.dp),
                        modifier = Modifier.testTag("doctor_copy_$key")
                    ) {
                        Icon(Icons.Rounded.ContentCopy, contentDescription = null, modifier = Modifier.size(12.dp))
                        Spacer(Modifier.width(4.dp))
                        Text(if (copiedTag == key) "Copied" else "Copy", fontSize = 10.sp)
                    }
                }
                Text(
                    text = cmd,
                    fontFamily = MonoFontFamily,
                    fontSize = 10.sp,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }
    }

    WinSectionTitle("Hard Architectural Constraints & Limitations")
    WinSettingsCard {
        WinSettingRow(
            icon = Icons.Rounded.Info,
            title = "Non-Root PRoot Userspace Boundaries",
            subtitle = "Optimized for Realme GT 7 (arm64-v8a, Android 17, sideload targetSdk=28)"
        )
        val limitations = listOf(
            "Userspace PRoot only (ptrace fake root -0 on host Android kernel — not a VM or custom kernel).",
            "Unsupported without root: systemd as PID 1, Docker/Podman, kernel modules, iptables/TUN/VPN, real mount(2), ICMP ping.",
            "Unprivileged ports only (>= 1024): use OpenSSH on port 8022 and VNC on 5901 instead of ports 22/80/443.",
            "Software GPU rendering (llvmpipe) for XFCE4 desktop; enable Low-Memory Mode on heavy sessions.",
            "Sideload execution uses targetSdk=28 with extractNativeLibs=true so execve() works from nativeLibraryDir."
        )
        limitations.forEach { bullet ->
            Text(
                text = "• $bullet",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
    }
}

/**
 * Dialog for applying One-Tap Setup Profiles (Minimal, Dev, XFCE4 Desktop) inside a selected instance.
 * Includes a confirmation warning before launching the heavy XFCE4 Desktop profile.
 */
@Composable
fun SetupProfilePickerDialog(
    instance: LinuxInstanceEntity,
    onDismiss: () -> Unit,
    onApplyProfile: (LinuxSetupProfile) -> Unit
) {
    var pendingHeavyConfirm by remember { mutableStateOf<LinuxSetupProfile?>(null) }

    if (pendingHeavyConfirm != null) {
        val heavy = pendingHeavyConfirm!!
        AlertDialog(
            onDismissRequest = { pendingHeavyConfirm = null },
            title = { Text("Launch Heavy Profile (${heavy.title})?") },
            text = {
                Text(
                    "Installing XFCE4 + TigerVNC downloads ${heavy.approxSize} and uses significant RAM/swap. " +
                        if (instance.lowMemoryMode) {
                            "Low-Memory Mode is ON for ${instance.name} (compositor disabled, 16-bit VNC)."
                        } else {
                            "Tip: You can enable Low-Memory Mode in instance Config to reduce Android 17 MemoryLimiter risk."
                        }
                )
            },
            confirmButton = {
                Button(
                    onClick = {
                        pendingHeavyConfirm = null
                        onApplyProfile(heavy)
                    },
                    modifier = Modifier.testTag("confirm_heavy_profile_btn")
                ) {
                    Text("Install Desktop")
                }
            },
            dismissButton = {
                TextButton(onClick = { pendingHeavyConfirm = null }) { Text("Cancel") }
            }
        )
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Setup Profiles — ${instance.name}") },
        text = {
            Column(
                modifier = Modifier.verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Text(
                    text = "Run a one-tap provisioning script inside ${instance.name} (auto-detects apt, apk, pacman, dnf, zypper, xbps):",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                LinuxSetupProfile.entries.forEach { profile ->
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(10.dp))
                            .background(MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.4f))
                            .border(
                                1.dp,
                                MaterialTheme.colorScheme.outline.copy(alpha = 0.35f),
                                RoundedCornerShape(10.dp)
                            )
                            .padding(12.dp),
                        verticalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(profile.title, fontWeight = FontWeight.Bold, fontSize = 13.sp)
                            Text(
                                text = profile.approxSize,
                                fontFamily = MonoFontFamily,
                                fontSize = 11.sp,
                                color = MaterialTheme.colorScheme.primary
                            )
                        }
                        Text(
                            text = profile.summary,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        Spacer(Modifier.height(4.dp))
                        Button(
                            onClick = {
                                if (profile.isHeavyProfile) {
                                    pendingHeavyConfirm = profile
                                } else {
                                    onApplyProfile(profile)
                                }
                            },
                            shape = RoundedCornerShape(8.dp),
                            contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp),
                            modifier = Modifier.testTag("apply_profile_${profile.id}")
                        ) {
                            Icon(Icons.Rounded.Terminal, contentDescription = null, modifier = Modifier.size(14.dp))
                            Spacer(Modifier.width(6.dp))
                            Text("Install ${profile.title}", fontSize = 11.sp)
                        }
                    }
                }
            }
        },
        confirmButton = {
            TextButton(onClick = onDismiss) { Text("Close") }
        }
    )
}

/**
 * Dialog for starting/stopping OpenSSH Server on PRoot unprivileged port 8022 inside an instance.
 */
@Composable
fun OpenSshServerDialog(
    instance: LinuxInstanceEntity,
    lanIp: String,
    portOpen: Boolean,
    onDismiss: () -> Unit,
    onStartSsh: (password: String, pubKey: String) -> Unit,
    onStopSsh: () -> Unit
) {
    val clipboard = LocalClipboardManager.current
    var password by remember { mutableStateOf("") }
    var pubKey by remember { mutableStateOf("") }
    var copied by remember { mutableStateOf(false) }

    val sshCmd = OpenSshHelper.formatSshCommand(lanIp, username = "root", port = OpenSshHelper.DEFAULT_PORT)

    AlertDialog(
        onDismissRequest = onDismiss,
        title = {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Icon(Icons.Rounded.Security, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
                Text("OpenSSH Server (:8022)")
            }
        },
        text = {
            Column(
                modifier = Modifier.verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Text(
                    text = "Instance: ${instance.name} • Status: ${if (portOpen) "LISTENING on :8022" else "STOPPED"}",
                    fontFamily = MonoFontFamily,
                    fontSize = 11.sp,
                    color = if (portOpen) Color(0xFF4CAF50) else MaterialTheme.colorScheme.onSurfaceVariant
                )
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(8.dp))
                        .background(MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.45f))
                        .padding(8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Text(
                        text = sshCmd,
                        fontFamily = MonoFontFamily,
                        fontSize = 11.sp,
                        modifier = Modifier.weight(1f)
                    )
                    IconButton(
                        onClick = {
                            clipboard.setText(AnnotatedString(sshCmd))
                            copied = true
                        },
                        modifier = Modifier.size(32.dp).testTag("copy_ssh_cmd_btn")
                    ) {
                        Icon(
                            imageVector = if (copied) Icons.Rounded.CheckCircle else Icons.Rounded.ContentCopy,
                            contentDescription = "Copy SSH Command",
                            modifier = Modifier.size(16.dp)
                        )
                    }
                }
                OutlinedTextField(
                    value = password,
                    onValueChange = { password = it },
                    label = { Text("Optional root password") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth().testTag("ssh_password_input")
                )
                OutlinedTextField(
                    value = pubKey,
                    onValueChange = { pubKey = it },
                    label = { Text("Optional SSH Public Key (ssh-ed25519 ...)") },
                    minLines = 2,
                    maxLines = 3,
                    modifier = Modifier.fillMaxWidth().testTag("ssh_pubkey_input")
                )
                Text(
                    text = "PRoot uses unprivileged port 8022 (non-root Android cannot bind port 22).",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        },
        confirmButton = {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                if (portOpen) {
                    OutlinedButton(
                        onClick = {
                            onStopSsh()
                            onDismiss()
                        },
                        modifier = Modifier.testTag("stop_ssh_8022_btn")
                    ) {
                        Icon(Icons.Rounded.Stop, contentDescription = null, modifier = Modifier.size(15.dp))
                        Spacer(Modifier.width(4.dp))
                        Text("Stop")
                    }
                }
                Button(
                    onClick = {
                        onStartSsh(password, pubKey)
                        onDismiss()
                    },
                    modifier = Modifier.testTag("start_ssh_8022_btn")
                ) {
                    Icon(Icons.Rounded.PlayArrow, contentDescription = null, modifier = Modifier.size(15.dp))
                    Spacer(Modifier.width(4.dp))
                    Text("Start :8022")
                }
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("Close") }
        }
    )
}
