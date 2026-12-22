package com.example.ui.desktop

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.VolumeOff
import androidx.compose.material.icons.automirrored.rounded.VolumeUp
import androidx.compose.material.icons.rounded.BatteryChargingFull
import androidx.compose.material.icons.rounded.BatteryStd
import androidx.compose.material.icons.rounded.Bolt
import androidx.compose.material.icons.rounded.BrightnessHigh
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.DarkMode
import androidx.compose.material.icons.rounded.DesktopWindows
import androidx.compose.material.icons.rounded.Dns
import androidx.compose.material.icons.rounded.DoNotDisturbOn
import androidx.compose.material.icons.rounded.GraphicEq
import androidx.compose.material.icons.rounded.HealthAndSafety
import androidx.compose.material.icons.rounded.Home
import androidx.compose.material.icons.rounded.Keyboard
import androidx.compose.material.icons.rounded.LightMode
import androidx.compose.material.icons.rounded.NotificationsNone
import androidx.compose.material.icons.rounded.PowerSettingsNew
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Router
import androidx.compose.material.icons.rounded.Schedule
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material.icons.rounded.Splitscreen
import androidx.compose.material.icons.rounded.Wifi
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.desktop.DesktopNotification
import com.example.desktop.DesktopSettings
import com.example.desktop.LinuxAppId
import com.example.desktop.LinuxDesktopEntryApp
import com.example.domain.model.LinuxBackendType
import com.example.linux.SystemTelemetry
import com.example.service.GuardrailState
import com.example.service.LinuxServiceSnapshot
import com.example.ui.theme.MonoFontFamily
import java.util.Locale

@Composable
fun UbuntuDashOverlay(
    linuxDesktopEntries: List<LinuxDesktopEntryApp>,
    onLaunchApp: (LinuxAppId) -> Unit,
    onRunDesktopEntry: (String) -> Unit,
    onDismiss: () -> Unit,
    modifier: Modifier = Modifier
) {
    var searchQuery by remember { mutableStateOf("") }
    var selectedCategory by remember { mutableStateOf("All") }
    val categories = listOf("All", "Productivity", "Media", "Development", "System", "Internet", "Utilities")

    val builtInNamesLower = remember {
        LinuxAppId.entries.map { it.displayName.lowercase(Locale.US) }.toSet()
    }

    val filteredApps = remember(searchQuery, selectedCategory) {
        LinuxAppId.entries.filter { app ->
            val catMatch = selectedCategory == "All" || app.category == selectedCategory
            val queryMatch = searchQuery.isBlank() ||
                app.displayName.contains(searchQuery, ignoreCase = true) ||
                app.description.contains(searchQuery, ignoreCase = true) ||
                app.category.contains(searchQuery, ignoreCase = true)
            catMatch && queryMatch
        }
    }

    // Deduplicate scanned .desktop entries against built-in apps and by normalized name
    val filteredLinuxEntries = remember(searchQuery, selectedCategory, linuxDesktopEntries) {
        if (selectedCategory != "All") emptyList()
        else linuxDesktopEntries
            .distinctBy { it.name.trim().lowercase(Locale.US) }
            .filter { entry ->
                val norm = entry.name.trim().lowercase(Locale.US)
                norm !in builtInNamesLower &&
                    (searchQuery.isBlank() || entry.name.contains(searchQuery, ignoreCase = true))
            }
    }

    val accent = MaterialTheme.colorScheme.primary
    val onAccent = MaterialTheme.colorScheme.onPrimary
    val onBg = MaterialTheme.colorScheme.onBackground
    val onSurface = MaterialTheme.colorScheme.onSurface
    val onSurfaceVariant = MaterialTheme.colorScheme.onSurfaceVariant
    val cardSurface = MaterialTheme.colorScheme.surface
    val cardBorder = MaterialTheme.colorScheme.outline.copy(alpha = 0.45f)

    Box(
        modifier = modifier
            .fillMaxSize()
            .clip(RoundedCornerShape(16.dp))
            .background(MaterialTheme.colorScheme.background.copy(alpha = 0.96f))
            .clickable(
                interactionSource = remember { MutableInteractionSource() },
                indication = null,
                onClick = onDismiss
            )
            .padding(16.dp)
            .testTag("dash_overlay")
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .widthIn(max = 720.dp)
                .align(Alignment.TopCenter)
                .clickable(
                    interactionSource = remember { MutableInteractionSource() },
                    indication = null,
                    onClick = {}
                )
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column {
                    Text(
                        text = "Applications",
                        style = MaterialTheme.typography.titleLarge,
                        color = onBg,
                        fontWeight = FontWeight.SemiBold
                    )
                    Text(
                        text = "${filteredApps.size + filteredLinuxEntries.size} installed PC apps",
                        style = MaterialTheme.typography.labelSmall,
                        color = onSurfaceVariant
                    )
                }
                IconButton(onClick = onDismiss) {
                    Icon(Icons.Rounded.Close, contentDescription = "Close Dash", tint = onBg)
                }
            }

            Spacer(Modifier.height(8.dp))

            OutlinedTextField(
                value = searchQuery,
                onValueChange = { searchQuery = it },
                placeholder = { Text("Search PC apps & Linux .desktop entries...", color = onSurfaceVariant) },
                leadingIcon = { Icon(Icons.Rounded.Search, contentDescription = null, tint = accent) },
                trailingIcon = {
                    if (searchQuery.isNotEmpty()) {
                        IconButton(onClick = { searchQuery = "" }) {
                            Icon(Icons.Rounded.Close, contentDescription = "Clear Search", tint = onSurfaceVariant, modifier = Modifier.size(18.dp))
                        }
                    }
                },
                singleLine = true,
                shape = RoundedCornerShape(14.dp),
                colors = OutlinedTextFieldDefaults.colors(
                    focusedTextColor = onSurface,
                    unfocusedTextColor = onSurface,
                    focusedBorderColor = accent,
                    unfocusedBorderColor = cardBorder,
                    focusedContainerColor = cardSurface,
                    unfocusedContainerColor = cardSurface
                ),
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("dash_search_input")
            )

            Spacer(Modifier.height(10.dp))

            Row(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState())
            ) {
                categories.forEach { cat ->
                    FilterChip(
                        selected = selectedCategory == cat,
                        onClick = { selectedCategory = cat },
                        label = {
                            Text(
                                text = cat,
                                fontSize = 12.sp,
                                maxLines = 1,
                                softWrap = false
                            )
                        },
                        colors = FilterChipDefaults.filterChipColors(
                            selectedContainerColor = accent,
                            selectedLabelColor = onAccent,
                            containerColor = MaterialTheme.colorScheme.surfaceVariant,
                            labelColor = onSurface
                        ),
                        border = null
                    )
                }
            }

            Spacer(Modifier.height(14.dp))

            LazyVerticalGrid(
                columns = GridCells.Adaptive(minSize = 104.dp),
                contentPadding = PaddingValues(bottom = 16.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
                horizontalArrangement = Arrangement.spacedBy(12.dp),
                modifier = Modifier.weight(1f)
            ) {
                items(filteredApps, key = { it.name }) { app ->
                    Column(
                        modifier = Modifier
                            .clip(RoundedCornerShape(16.dp))
                            .background(cardSurface)
                            .border(0.75.dp, cardBorder, RoundedCornerShape(16.dp))
                            .clickable { onLaunchApp(app) }
                            .padding(12.dp)
                            .testTag("dash_app_${app.name.lowercase()}"),
                        horizontalAlignment = Alignment.CenterHorizontally
                    ) {
                        UbuntuAppBadge(appId = app, size = 48.dp, cornerRadius = 12.dp)
                        Spacer(Modifier.height(8.dp))
                        Text(
                            text = app.displayName,
                            color = onSurface,
                            fontSize = 12.sp,
                            fontWeight = FontWeight.Medium,
                            textAlign = TextAlign.Center,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        Text(
                            text = app.category,
                            color = onSurfaceVariant,
                            fontSize = 10.sp,
                            maxLines = 1
                        )
                    }
                }

                items(filteredLinuxEntries, key = { "desktop_${it.id}" }) { entry ->
                    Column(
                        modifier = Modifier
                            .clip(RoundedCornerShape(16.dp))
                            .background(cardSurface)
                            .border(0.75.dp, accent.copy(alpha = 0.45f), RoundedCornerShape(16.dp))
                            .clickable { onRunDesktopEntry(entry.execCommand) }
                            .padding(12.dp),
                        horizontalAlignment = Alignment.CenterHorizontally
                    ) {
                        UbuntuAppBadge(appId = LinuxAppId.TERMINAL, size = 48.dp, cornerRadius = 12.dp)
                        Spacer(Modifier.height(8.dp))
                        Text(
                            text = entry.name,
                            color = onSurface,
                            fontSize = 12.sp,
                            fontWeight = FontWeight.Medium,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        Text(
                            text = ".desktop",
                            color = accent,
                            fontSize = 10.sp
                        )
                    }
                }
            }
        }
    }
}

/**
 * Complete PC Action Center:
 * - Header with live status, Battery/Thermal badges, Show Desktop, System Doctor & Settings
 * - Compact CPU & RAM telemetry strip
 * - 3x3 zero-duplicate Quick Toggles (Wi-Fi/Net, Audio PCM, Dark/Light, Split Tile, X11, Extra Keys, Wake Lock, 24h Clock, Do Not Disturb)
 * - Dual Sliders: Screen Brightness + System Media Volume (with mute toggle)
 * - Integrated Notification History Center with Clear All & individual dismiss
 * - Linux Runtime Power Controls (Keep Alive / Stop, Reboot, Close All Windows)
 */
@Composable
fun UbuntuQuickSettingsOverlay(
    settings: DesktopSettings,
    telemetry: SystemTelemetry,
    activeBackend: LinuxBackendType,
    serviceSnapshot: LinuxServiceSnapshot,
    guardrail: GuardrailState = GuardrailState(),
    notificationHistory: List<DesktopNotification> = emptyList(),
    systemVolume: Float = 0.7f,
    openWindowCount: Int = 0,
    onUpdateSettings: ((DesktopSettings) -> DesktopSettings) -> Unit,
    onSetVolume: (Float) -> Unit = {},
    onToggleMute: () -> Unit = {},
    onToggleSplitScreen: () -> Unit,
    onToggleWakeLock: () -> Unit = {},
    onStartOrStopService: () -> Unit,
    onRebootLinux: () -> Unit,
    onCloseAllWindows: () -> Unit = {},
    onOpenSettingsApp: () -> Unit,
    onOpenDoctor: () -> Unit = {},
    onOpenX11Display: () -> Unit,
    onOpenNetworkPopover: () -> Unit = {},
    onShowDesktop: () -> Unit = {},
    onClearNotifications: () -> Unit = {},
    onDismissNotification: (Long) -> Unit = {},
    onDismiss: () -> Unit,
    modifier: Modifier = Modifier
) {
    val accent = MaterialTheme.colorScheme.primary
    Box(
        modifier = modifier
            .fillMaxSize()
            .clickable(
                interactionSource = remember { MutableInteractionSource() },
                indication = null,
                onClick = onDismiss
            )
            .padding(top = 6.dp, end = 8.dp, start = 8.dp, bottom = 10.dp)
            .testTag("quick_settings_overlay")
    ) {
        Surface(
            modifier = Modifier
                .align(Alignment.BottomEnd)
                .widthIn(min = 310.dp, max = 385.dp)
                .clickable(
                    interactionSource = remember { MutableInteractionSource() },
                    indication = null,
                    onClick = {}
                ),
            shape = RoundedCornerShape(18.dp),
            color = MaterialTheme.colorScheme.surface,
            border = androidx.compose.foundation.BorderStroke(0.75.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.35f)),
            tonalElevation = 0.dp,
            shadowElevation = 0.dp
        ) {
            Column(
                modifier = Modifier
                    .verticalScroll(rememberScrollState())
                    .padding(14.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                // Header: Title + Status + Quick Utility IconButtons (all 48dp touch targets)
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = "Action Center",
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.Bold
                        )
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            Box(
                                modifier = Modifier
                                    .size(7.dp)
                                    .clip(CircleShape)
                                    .background(if (serviceSnapshot.isRunning) Color(0xFF4CAF50) else accent)
                            )
                            Text(
                                text = "${activeBackend.shortBadge} • ${serviceSnapshot.distroName}",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }
                    Row {
                        IconButton(onClick = onShowDesktop) {
                            Icon(Icons.Rounded.Home, contentDescription = "Show Desktop", tint = accent, modifier = Modifier.size(20.dp))
                        }
                        IconButton(onClick = onOpenDoctor) {
                            Icon(Icons.Rounded.HealthAndSafety, contentDescription = "System Doctor", tint = accent, modifier = Modifier.size(20.dp))
                        }
                        IconButton(onClick = onOpenSettingsApp) {
                            Icon(Icons.Rounded.Settings, contentDescription = "Open Settings", tint = accent, modifier = Modifier.size(20.dp))
                        }
                    }
                }

                // Compact Telemetry + Battery/Thermal Strip
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(12.dp))
                        .background(MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.45f))
                        .padding(10.dp),
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    MiniTelemetryBar(
                        label = "CPU",
                        valueText = "${(telemetry.cpuUsagePercent * 100).toInt()}%",
                        progress = telemetry.cpuUsagePercent,
                        color = accent,
                        modifier = Modifier.weight(1f)
                    )
                    MiniTelemetryBar(
                        label = "RAM",
                        valueText = "${telemetry.memoryUsedMb}/${telemetry.memoryTotalMb}M",
                        progress = telemetry.memoryUsagePercent,
                        color = MaterialTheme.colorScheme.tertiary,
                        modifier = Modifier.weight(1f)
                    )
                    Column(horizontalAlignment = Alignment.End) {
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(3.dp)) {
                            Icon(
                                imageVector = if (telemetry.isCharging) Icons.Rounded.BatteryChargingFull else Icons.Rounded.BatteryStd,
                                contentDescription = "Battery",
                                tint = if (telemetry.batteryPercent <= 15 && !telemetry.isCharging) Color(0xFFEF5350) else accent,
                                modifier = Modifier.size(14.dp)
                            )
                            Text("${telemetry.batteryPercent}%", fontFamily = MonoFontFamily, fontSize = 11.sp, fontWeight = FontWeight.Bold)
                        }
                        Text(
                            text = guardrail.thermalLevel.label,
                            fontSize = 9.sp,
                            color = if (guardrail.thermalLevel.isSevereOrHigher) Color(0xFFEF5350) else MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }

                // 3x3 Quick Control Tile Grid (Zero Duplicates)
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        QuickTileButton(
                            icon = Icons.Rounded.Wifi,
                            label = if (telemetry.isNetworkAvailable) "Network" else "Offline",
                            active = telemetry.isNetworkAvailable,
                            onClick = onOpenNetworkPopover,
                            modifier = Modifier.weight(1f)
                        )
                        QuickTileButton(
                            icon = Icons.Rounded.GraphicEq,
                            label = "Audio PCM",
                            active = settings.audioBridgeEnabled,
                            onClick = { onUpdateSettings { it.copy(audioBridgeEnabled = !it.audioBridgeEnabled) } },
                            modifier = Modifier.weight(1f)
                        )
                        QuickTileButton(
                            icon = if (settings.isDarkGtkTheme) Icons.Rounded.DarkMode else Icons.Rounded.LightMode,
                            label = if (settings.isDarkGtkTheme) "Dark Mode" else "Light Mode",
                            active = settings.isDarkGtkTheme,
                            onClick = { onUpdateSettings { it.copy(isDarkGtkTheme = !it.isDarkGtkTheme) } },
                            modifier = Modifier.weight(1f)
                        )
                    }
                    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        QuickTileButton(
                            icon = Icons.Rounded.Splitscreen,
                            label = "Split Tile",
                            active = settings.splitScreenEnabled,
                            onClick = onToggleSplitScreen,
                            modifier = Modifier.weight(1f)
                        )
                        QuickTileButton(
                            icon = Icons.Rounded.DesktopWindows,
                            label = "X11 Surface",
                            active = settings.x11BridgeEnabled,
                            onClick = {
                                onUpdateSettings { it.copy(x11BridgeEnabled = !it.x11BridgeEnabled) }
                                onOpenX11Display()
                            },
                            modifier = Modifier.weight(1f)
                        )
                        QuickTileButton(
                            icon = Icons.Rounded.Keyboard,
                            label = "Extra Keys",
                            active = settings.showExtraKeysBar,
                            onClick = { onUpdateSettings { it.copy(showExtraKeysBar = !it.showExtraKeysBar) } },
                            modifier = Modifier.weight(1f)
                        )
                    }
                    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        QuickTileButton(
                            icon = Icons.Rounded.Bolt,
                            label = "Wake Lock",
                            active = serviceSnapshot.wakeLockHeld,
                            onClick = onToggleWakeLock,
                            modifier = Modifier.weight(1f)
                        )
                        QuickTileButton(
                            icon = Icons.Rounded.Schedule,
                            label = if (settings.use24HourClock) "24h Clock" else "12h Clock",
                            active = settings.use24HourClock,
                            onClick = { onUpdateSettings { it.copy(use24HourClock = !it.use24HourClock) } },
                            modifier = Modifier.weight(1f)
                        )
                        QuickTileButton(
                            icon = Icons.Rounded.DoNotDisturbOn,
                            label = "Focus DND",
                            active = settings.doNotDisturb,
                            onClick = { onUpdateSettings { it.copy(doNotDisturb = !it.doNotDisturb) } },
                            modifier = Modifier.weight(1f)
                        )
                    }
                }

                // Dual Sliders: Brightness + System Volume
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(12.dp))
                        .background(MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.35f))
                        .padding(horizontal = 8.dp, vertical = 4.dp)
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
                        IconButton(
                            onClick = { onUpdateSettings { it.copy(useSystemBrightness = !it.useSystemBrightness) } }
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.BrightnessHigh,
                                contentDescription = if (settings.useSystemBrightness) "Auto Brightness (Android)" else "Manual Brightness",
                                tint = if (settings.useSystemBrightness) accent else MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.size(19.dp)
                            )
                        }
                        Slider(
                            value = settings.brightness,
                            onValueChange = { v -> onUpdateSettings { it.copy(brightness = v, useSystemBrightness = false) } },
                            valueRange = 0.05f..1.0f,
                            colors = SliderDefaults.colors(
                                thumbColor = if (settings.useSystemBrightness) MaterialTheme.colorScheme.onSurfaceVariant else accent,
                                activeTrackColor = if (settings.useSystemBrightness) MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.5f) else accent
                            ),
                            modifier = Modifier.weight(1f)
                        )
                        Text(
                            text = if (settings.useSystemBrightness) "Auto" else "${(settings.brightness * 100).toInt()}%",
                            fontFamily = MonoFontFamily,
                            fontSize = 11.sp,
                            color = if (settings.useSystemBrightness) accent else MaterialTheme.colorScheme.onSurface,
                            modifier = Modifier
                                .width(40.dp)
                                .clickable { onUpdateSettings { it.copy(useSystemBrightness = !it.useSystemBrightness) } },
                            textAlign = TextAlign.End
                        )
                    }
                    Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
                        IconButton(onClick = onToggleMute) {
                            Icon(
                                imageVector = if (systemVolume <= 0.02f) Icons.AutoMirrored.Rounded.VolumeOff else Icons.AutoMirrored.Rounded.VolumeUp,
                                contentDescription = if (systemVolume <= 0.02f) "Unmute Volume" else "Mute Volume",
                                tint = if (systemVolume <= 0.02f) MaterialTheme.colorScheme.onSurfaceVariant else accent,
                                modifier = Modifier.size(19.dp)
                            )
                        }
                        Slider(
                            value = systemVolume,
                            onValueChange = onSetVolume,
                            valueRange = 0f..1f,
                            colors = SliderDefaults.colors(thumbColor = accent, activeTrackColor = accent),
                            modifier = Modifier.weight(1f)
                        )
                        Text("${(systemVolume * 100).toInt()}%", fontFamily = MonoFontFamily, fontSize = 11.sp, modifier = Modifier.width(36.dp), textAlign = TextAlign.End)
                    }
                }

                // Notification Center Section
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(12.dp))
                        .background(MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.35f))
                        .padding(10.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            Icon(Icons.Rounded.NotificationsNone, contentDescription = null, tint = accent, modifier = Modifier.size(16.dp))
                            Text(
                                text = "Notifications (${notificationHistory.size})",
                                style = MaterialTheme.typography.labelMedium,
                                fontWeight = FontWeight.SemiBold
                            )
                        }
                        if (notificationHistory.isNotEmpty()) {
                            TextButton(
                                onClick = onClearNotifications,
                                contentPadding = PaddingValues(horizontal = 8.dp, vertical = 2.dp),
                                modifier = Modifier.testTag("action_center_clear_notifs_btn")
                            ) {
                                Text("Clear all", fontSize = 11.sp)
                            }
                        }
                    }

                    if (notificationHistory.isEmpty()) {
                        Text(
                            text = if (settings.doNotDisturb) "Focus DND active • No recent notifications" else "All caught up • No recent notifications",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    } else {
                        notificationHistory.take(4).forEach { note ->
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clip(RoundedCornerShape(8.dp))
                                    .background(MaterialTheme.colorScheme.surface)
                                    .padding(start = 10.dp, top = 6.dp, bottom = 6.dp, end = 2.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Column(modifier = Modifier.weight(1f)) {
                                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                                        Text(note.title, style = MaterialTheme.typography.labelSmall, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                        if (note.timestampText.isNotBlank()) {
                                            Text(note.timestampText, fontFamily = MonoFontFamily, fontSize = 9.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                        }
                                    }
                                    Text(note.message, style = MaterialTheme.typography.bodySmall, fontSize = 11.sp, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                }
                                IconButton(onClick = { onDismissNotification(note.id) }) {
                                    Icon(Icons.Rounded.Close, contentDescription = "Dismiss Notification", modifier = Modifier.size(15.dp))
                                }
                            }
                        }
                    }
                }

                HorizontalDivider(color = MaterialTheme.colorScheme.outline.copy(alpha = 0.25f))

                // Linux Power & Session Controls
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Button(
                        onClick = onStartOrStopService,
                        colors = ButtonDefaults.buttonColors(
                            containerColor = if (serviceSnapshot.isRunning) Color(0xFFC62828) else Color(0xFF2E7D32),
                            contentColor = Color.White
                        ),
                        shape = RoundedCornerShape(10.dp),
                        contentPadding = PaddingValues(horizontal = 8.dp, vertical = 8.dp),
                        modifier = Modifier.weight(1f).testTag("control_center_power_btn")
                    ) {
                        Icon(Icons.Rounded.PowerSettingsNew, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(4.dp))
                        Text(if (serviceSnapshot.isRunning) "Stop" else "Keep Alive", fontSize = 11.sp, maxLines = 1)
                    }
                    OutlinedButton(
                        onClick = onRebootLinux,
                        shape = RoundedCornerShape(10.dp),
                        contentPadding = PaddingValues(horizontal = 8.dp, vertical = 8.dp),
                        modifier = Modifier.weight(1f).testTag("control_center_reboot_btn")
                    ) {
                        Icon(Icons.Rounded.Refresh, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(4.dp))
                        Text("Reboot", fontSize = 11.sp, maxLines = 1)
                    }
                    if (openWindowCount > 0) {
                        OutlinedButton(
                            onClick = onCloseAllWindows,
                            shape = RoundedCornerShape(10.dp),
                            contentPadding = PaddingValues(horizontal = 8.dp, vertical = 8.dp),
                            modifier = Modifier.testTag("control_center_close_all_btn")
                        ) {
                            Text("Close ($openWindowCount)", fontSize = 11.sp, maxLines = 1)
                        }
                    }
                }
            }
        }
    }
}

/**
 * Network / DNS / Localhost Port-Forwarding Quick Popover.
 */
@Composable
fun UbuntuNetworkPopover(
    telemetry: SystemTelemetry,
    dnsServers: List<String>,
    onSyncDns: () -> Unit,
    onOpenLocalhost: (String) -> Unit,
    onDismiss: () -> Unit,
    modifier: Modifier = Modifier
) {
    Box(
        modifier = modifier
            .fillMaxSize()
            .clickable(
                interactionSource = remember { MutableInteractionSource() },
                indication = null,
                onClick = onDismiss
            )
            .padding(top = 6.dp, end = 8.dp, start = 8.dp, bottom = 10.dp)
            .testTag("network_popover")
    ) {
        Surface(
            modifier = Modifier
                .align(Alignment.BottomEnd)
                .widthIn(min = 270.dp, max = 330.dp)
                .clickable(
                    interactionSource = remember { MutableInteractionSource() },
                    indication = null,
                    onClick = {}
                ),
            shape = RoundedCornerShape(14.dp),
            color = MaterialTheme.colorScheme.surface,
            border = androidx.compose.foundation.BorderStroke(0.75.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.35f)),
            tonalElevation = 0.dp,
            shadowElevation = 0.dp
        ) {
            Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(Icons.Rounded.Wifi, contentDescription = null, tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(8.dp))
                        Text("Network & DNS Bridge", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
                    }
                    Text(
                        text = if (telemetry.isNetworkAvailable) "Online" else "Offline",
                        fontSize = 11.sp,
                        color = if (telemetry.isNetworkAvailable) Color(0xFF4CAF50) else Color(0xFFEF5350),
                        fontWeight = FontWeight.SemiBold
                    )
                }

                HorizontalDivider()

                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(Icons.Rounded.Dns, contentDescription = null, tint = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.size(16.dp))
                    Spacer(Modifier.width(6.dp))
                    Text("/etc/resolv.conf DNS", style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.SemiBold)
                }
                Text(
                    text = dnsServers.joinToString("  •  "),
                    fontFamily = MonoFontFamily,
                    fontSize = 12.sp,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )

                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(Icons.Rounded.Router, contentDescription = null, tint = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.size(16.dp))
                    Spacer(Modifier.width(6.dp))
                    Text("Localhost Dev & Forwarded Ports", style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.SemiBold)
                }
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    PortShortcutChip(":3000") { onOpenLocalhost("http://127.0.0.1:3000") }
                    PortShortcutChip(":8080") { onOpenLocalhost("http://127.0.0.1:8080") }
                    PortShortcutChip(":8888") { onOpenLocalhost("http://127.0.0.1:8888") }
                }
                Text(
                    text = "SSH 127.0.0.1:8022  •  VNC 127.0.0.1:5901  •  Pulse 4713",
                    fontFamily = MonoFontFamily,
                    fontSize = 10.sp,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )

                OutlinedButton(
                    onClick = onSyncDns,
                    shape = RoundedCornerShape(8.dp),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text("Re-sync /etc/resolv.conf", fontSize = 12.sp)
                }
            }
        }
    }
}

@Composable
private fun PortShortcutChip(label: String, onClick: () -> Unit) {
    val accent = MaterialTheme.colorScheme.primary
    Box(
        modifier = Modifier
            .clip(RoundedCornerShape(8.dp))
            .background(accent.copy(alpha = 0.16f))
            .clickable(onClick = onClick)
            .padding(horizontal = 10.dp, vertical = 6.dp)
    ) {
        Text(label, fontFamily = MonoFontFamily, fontSize = 11.sp, color = accent, fontWeight = FontWeight.SemiBold)
    }
}

@Composable
private fun MiniTelemetryBar(
    label: String,
    valueText: String,
    progress: Float,
    color: Color,
    modifier: Modifier = Modifier
) {
    Column(modifier = modifier) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Text(label, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            Text(valueText, style = MaterialTheme.typography.labelSmall, color = color, fontWeight = FontWeight.SemiBold, maxLines = 1)
        }
        Spacer(Modifier.height(4.dp))
        LinearProgressIndicator(
            progress = { progress.coerceIn(0f, 1f) },
            color = color,
            modifier = Modifier
                .fillMaxWidth()
                .height(6.dp)
                .clip(RoundedCornerShape(4.dp))
        )
    }
}

@Composable
private fun QuickTileButton(
    icon: ImageVector,
    label: String,
    active: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val accent = MaterialTheme.colorScheme.primary
    Column(
        modifier = modifier
            .clip(RoundedCornerShape(12.dp))
            .background(
                if (active) accent.copy(alpha = 0.18f)
                else MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.65f)
            )
            .border(
                width = if (active) 0.85.dp else 0.dp,
                color = if (active) accent.copy(alpha = 0.45f) else Color.Transparent,
                shape = RoundedCornerShape(12.dp)
            )
            .clickable(onClick = onClick)
            .padding(vertical = 10.dp, horizontal = 6.dp),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Icon(
            imageVector = icon,
            contentDescription = label,
            tint = if (active) accent else MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.size(20.dp)
        )
        Spacer(Modifier.height(4.dp))
        Text(
            text = label,
            fontSize = 10.sp,
            fontWeight = if (active) FontWeight.SemiBold else FontWeight.Normal,
            color = if (active) accent else MaterialTheme.colorScheme.onSurface,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
    }
}
