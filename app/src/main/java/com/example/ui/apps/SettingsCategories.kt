package com.example.ui.apps

import android.net.Uri
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Apps
import androidx.compose.material.icons.rounded.AspectRatio
import androidx.compose.material.icons.rounded.BatteryChargingFull
import androidx.compose.material.icons.rounded.BatteryStd
import androidx.compose.material.icons.rounded.BrightnessHigh
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.ColorLens
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.DarkMode
import androidx.compose.material.icons.rounded.DeleteSweep
import androidx.compose.material.icons.rounded.DesktopWindows
import androidx.compose.material.icons.rounded.Dns
import androidx.compose.material.icons.rounded.DoNotDisturbOn
import androidx.compose.material.icons.rounded.GraphicEq
import androidx.compose.material.icons.rounded.Keyboard
import androidx.compose.material.icons.rounded.Language
import androidx.compose.material.icons.rounded.LightMode
import androidx.compose.material.icons.rounded.Memory
import androidx.compose.material.icons.rounded.Palette
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.PowerSettingsNew
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.RestartAlt
import androidx.compose.material.icons.rounded.Router
import androidx.compose.material.icons.rounded.Schedule
import androidx.compose.material.icons.rounded.ScreenRotation
import androidx.compose.material.icons.rounded.Shield
import androidx.compose.material.icons.rounded.Splitscreen
import androidx.compose.material.icons.rounded.Storage
import androidx.compose.material.icons.rounded.Terminal
import androidx.compose.material.icons.rounded.Tune
import androidx.compose.material.icons.rounded.Wallpaper
import androidx.compose.material.icons.rounded.Wifi
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil.compose.AsyncImage
import com.example.R
import com.example.desktop.LinuxAppId
import com.example.desktop.OrientationPreference
import com.example.desktop.UiDensityScale
import com.example.domain.model.LinuxBackendType
import com.example.linux.StorageBridgeManager
import com.example.linux.formatBytes
import com.example.linux.runtime.OpenSshHelper
import com.example.ui.desktop.UbuntuAppBadge
import com.example.ui.theme.LocalYaruColors
import com.example.ui.theme.MonoFontFamily
import com.example.ui.theme.UbuntuWallpaper
import java.util.Locale
import java.util.TimeZone

// =========================================================================
// Shared Windows 11 Settings Surface Primitives
// =========================================================================

@Composable
internal fun WinSectionTitle(text: String) {
    Text(
        text = text,
        style = MaterialTheme.typography.titleSmall,
        color = MaterialTheme.colorScheme.primary,
        fontWeight = FontWeight.SemiBold,
        modifier = Modifier.padding(top = 6.dp, bottom = 2.dp)
    )
}

@Composable
internal fun WinSettingsCard(
    modifier: Modifier = Modifier,
    content: @Composable ColumnScope.() -> Unit
) {
    Card(
        modifier = modifier
            .fillMaxWidth()
            .border(
                width = 0.75.dp,
                color = MaterialTheme.colorScheme.outline.copy(alpha = 0.45f),
                shape = RoundedCornerShape(12.dp)
            ),
        shape = RoundedCornerShape(12.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)
    ) {
        Column(
            modifier = Modifier.padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
            content = content
        )
    }
}

@Composable
internal fun WinSettingRow(
    icon: ImageVector,
    title: String,
    subtitle: String,
    trailing: @Composable () -> Unit = {}
) {
    val accent = MaterialTheme.colorScheme.primary
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Box(
            modifier = Modifier
                .size(36.dp)
                .clip(RoundedCornerShape(10.dp))
                .background(accent.copy(alpha = 0.14f)),
            contentAlignment = Alignment.Center
        ) {
            Icon(
                imageVector = icon,
                contentDescription = null,
                tint = accent,
                modifier = Modifier.size(19.dp)
            )
        }
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = title,
                style = MaterialTheme.typography.bodyMedium,
                fontWeight = FontWeight.SemiBold,
                color = MaterialTheme.colorScheme.onSurface
            )
            Text(
                text = subtitle,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
        trailing()
    }
}

@Composable
internal fun WinToggleRow(
    icon: ImageVector,
    title: String,
    subtitle: String,
    checked: Boolean,
    testTagName: String,
    onCheckedChange: (Boolean) -> Unit
) {
    val accent = MaterialTheme.colorScheme.primary
    WinSettingRow(
        icon = icon,
        title = title,
        subtitle = subtitle,
        trailing = {
            Switch(
                checked = checked,
                onCheckedChange = onCheckedChange,
                colors = SwitchDefaults.colors(
                    checkedThumbColor = MaterialTheme.colorScheme.onPrimary,
                    checkedTrackColor = accent
                ),
                modifier = Modifier.testTag(testTagName)
            )
        }
    )
}

@Composable
internal fun WinSpecRow(label: String, value: String) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        Spacer(Modifier.width(12.dp))
        Text(
            text = value,
            fontFamily = MonoFontFamily,
            fontSize = 11.sp,
            color = MaterialTheme.colorScheme.onSurface,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
    }
}

// =========================================================================
// 1. SYSTEM
// =========================================================================

@Composable
internal fun SystemCategoryContent(
    ctx: SettingsScreenContext,
    onRequestResetRootFs: () -> Unit
) {
    val accent = MaterialTheme.colorScheme.primary
    val settings = ctx.settings

    WinSectionTitle("Display & Brightness")
    WinSettingsCard {
        WinSettingRow(
            icon = Icons.Rounded.BrightnessHigh,
            title = "Follow Android Brightness",
            subtitle = if (settings.useSystemBrightness) {
                "Using Android auto-brightness & system slider"
            } else {
                "Manual override active (${(settings.brightness * 100).toInt()}%)"
            },
            trailing = {
                Switch(
                    checked = settings.useSystemBrightness,
                    onCheckedChange = { checked ->
                        ctx.onUpdateSettings { it.copy(useSystemBrightness = checked) }
                    }
                )
            }
        )
        Slider(
            value = settings.brightness,
            onValueChange = { v ->
                ctx.onUpdateSettings { it.copy(brightness = v, useSystemBrightness = false) }
            },
            valueRange = 0.05f..1.0f,
            colors = SliderDefaults.colors(
                thumbColor = if (settings.useSystemBrightness) MaterialTheme.colorScheme.onSurfaceVariant else accent,
                activeTrackColor = if (settings.useSystemBrightness) MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.5f) else accent
            )
        )
        HorizontalDivider(color = MaterialTheme.colorScheme.outline.copy(alpha = 0.25f))

        WinSettingRow(
            icon = Icons.Rounded.AspectRatio,
            title = "UI Scaling & Density",
            subtitle = "Scale desktop windows, labels, and toolbar spacing"
        )
        Row(
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            modifier = Modifier.horizontalScroll(rememberScrollState())
        ) {
            UiDensityScale.entries.forEach { scale ->
                FilterChip(
                    selected = settings.uiScale == scale,
                    onClick = { ctx.onUpdateSettings { it.copy(uiScale = scale) } },
                    label = { Text(scale.label, maxLines = 1) },
                    colors = FilterChipDefaults.filterChipColors(
                        selectedContainerColor = accent.copy(alpha = 0.22f),
                        selectedLabelColor = accent
                    )
                )
            }
        }
        HorizontalDivider(color = MaterialTheme.colorScheme.outline.copy(alpha = 0.25f))

        WinSettingRow(
            icon = Icons.Rounded.ScreenRotation,
            title = "Screen Orientation",
            subtitle = "Lock desktop orientation or follow device rotation"
        )
        Row(
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            modifier = Modifier.horizontalScroll(rememberScrollState())
        ) {
            OrientationPreference.entries.forEach { pref ->
                FilterChip(
                    selected = settings.orientationPref == pref,
                    onClick = { ctx.onUpdateSettings { it.copy(orientationPref = pref) } },
                    label = { Text(pref.label, maxLines = 1) },
                    colors = FilterChipDefaults.filterChipColors(
                        selectedContainerColor = accent.copy(alpha = 0.22f),
                        selectedLabelColor = accent
                    )
                )
            }
        }
    }

    WinSectionTitle("Multitasking, Focus & Audio")
    WinSettingsCard {
        WinToggleRow(
            icon = Icons.Rounded.Splitscreen,
            title = "Split-Screen Auto Tiling",
            subtitle = "Tile two active desktop windows side-by-side on wide screens",
            checked = settings.splitScreenEnabled,
            testTagName = "settings_split_screen_switch",
            onCheckedChange = { enabled -> ctx.onUpdateSettings { it.copy(splitScreenEnabled = enabled) } }
        )
        HorizontalDivider(color = MaterialTheme.colorScheme.outline.copy(alpha = 0.25f))
        WinToggleRow(
            icon = Icons.Rounded.DoNotDisturbOn,
            title = "Do Not Disturb (Focus Mode)",
            subtitle = "Silence floating toast banners while keeping notification history in Action Center",
            checked = settings.doNotDisturb,
            testTagName = "settings_dnd_switch",
            onCheckedChange = { dnd -> ctx.onUpdateSettings { it.copy(doNotDisturb = dnd) } }
        )
        HorizontalDivider(color = MaterialTheme.colorScheme.outline.copy(alpha = 0.25f))
        WinToggleRow(
            icon = Icons.Rounded.GraphicEq,
            title = "PulseAudio TCP PCM Bridge",
            subtitle = "${ctx.audioState.statusText} • 127.0.0.1:${ctx.audioState.port}",
            checked = ctx.audioState.isRunning,
            testTagName = "settings_audio_bridge_switch",
            onCheckedChange = { ctx.onToggleAudioBridge() }
        )
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.End
        ) {
            OutlinedButton(
                onClick = ctx.onTestAudioChime,
                shape = RoundedCornerShape(8.dp),
                contentPadding = PaddingValues(horizontal = 14.dp, vertical = 6.dp)
            ) {
                Text("Play Test Audio Chime", fontSize = 12.sp)
            }
        }
    }

    WinSectionTitle("Storage & Power")
    WinSettingsCard {
        val total = ctx.storageStats.totalBytes.coerceAtLeast(1L)
        val usedRatio = (ctx.storageStats.usedBytes.toFloat() / total.toFloat()).coerceIn(0f, 1f)
        WinSettingRow(
            icon = Icons.Rounded.Storage,
            title = "Linux Sandbox Storage",
            subtitle = "App-private Linux root filesystem and device free capacity"
        )
        LinearProgressIndicator(
            progress = { usedRatio },
            color = accent,
            modifier = Modifier
                .fillMaxWidth()
                .height(8.dp)
                .clip(RoundedCornerShape(4.dp))
        )
        WinSpecRow("RootFS Sandbox", formatBytes(ctx.storageStats.rootFsBytes))
        WinSpecRow("Device Free Space", formatBytes(ctx.storageStats.freeBytes))
        HorizontalDivider(color = MaterialTheme.colorScheme.outline.copy(alpha = 0.25f))
        WinSettingRow(
            icon = if (ctx.telemetry.isCharging) Icons.Rounded.BatteryChargingFull else Icons.Rounded.BatteryStd,
            title = "Power & Battery",
            subtitle = if (ctx.telemetry.isCharging) "Plugged in & charging" else "Running on battery power",
            trailing = {
                Text(
                    text = "${ctx.telemetry.batteryPercent}%",
                    fontFamily = MonoFontFamily,
                    fontWeight = FontWeight.Bold,
                    color = accent
                )
            }
        )
        HorizontalDivider(color = MaterialTheme.colorScheme.outline.copy(alpha = 0.25f))
        val context = LocalContext.current
        val lifecycleOwner = androidx.lifecycle.compose.LocalLifecycleOwner.current
        var resumeTick by remember { mutableStateOf(0) }
        androidx.compose.runtime.DisposableEffect(lifecycleOwner) {
            val observer = androidx.lifecycle.LifecycleEventObserver { _, event ->
                if (event == androidx.lifecycle.Lifecycle.Event.ON_RESUME) {
                    resumeTick++
                }
            }
            lifecycleOwner.lifecycle.addObserver(observer)
            onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
        }
        val batteryExempt = remember(resumeTick, ctx.telemetry.batteryPercent) {
            RealmeKeepAliveHelper.isIgnoringBatteryOptimizations(context)
        }
        WinSettingRow(
            icon = Icons.Rounded.Shield,
            title = "Background Keep-Alive Wizard",
            subtitle = if (batteryExempt) {
                "Battery unrestricted • Run survival test or review Realme UI checklist"
            } else {
                "Recommended on Realme UI / Android 17 to prevent background kills"
            },
            trailing = {
                Button(
                    onClick = ctx.onOpenKeepAliveWizard,
                    colors = ButtonDefaults.buttonColors(containerColor = accent),
                    shape = RoundedCornerShape(8.dp),
                    contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp),
                    modifier = Modifier.testTag("settings_open_keep_alive_btn")
                ) {
                    Text("Open Wizard", fontSize = 11.sp)
                }
            }
        )
    }

    WinSectionTitle("Android Storage Bridge (SAF & Sideload)")
    WinSettingsCard {
        val bridgeCtx = LocalContext.current
        val safTreePicker = rememberLauncherForActivityResult(
            contract = ActivityResultContracts.OpenDocumentTree()
        ) { uri ->
            if (uri != null) ctx.onPickSafFolder(uri)
        }
        val linkedFolderName = remember(settings.safSharedTreeUri) {
            StorageBridgeManager.getSafTreeDisplayName(bridgeCtx, settings.safSharedTreeUri)
        }
        val bridgeLifecycle = androidx.lifecycle.compose.LocalLifecycleOwner.current
        var bridgeResumeTick by remember { mutableStateOf(0) }
        androidx.compose.runtime.DisposableEffect(bridgeLifecycle) {
            val observer = androidx.lifecycle.LifecycleEventObserver { _, event ->
                if (event == androidx.lifecycle.Lifecycle.Event.ON_RESUME) {
                    bridgeResumeTick++
                }
            }
            bridgeLifecycle.lifecycle.addObserver(observer)
            onDispose { bridgeLifecycle.lifecycle.removeObserver(observer) }
        }
        val allFilesGranted = remember(bridgeResumeTick, ctx.telemetry.batteryPercent) {
            StorageBridgeManager.hasAllFilesAccess()
        }
        WinSettingRow(
            icon = Icons.Rounded.Storage,
            title = "SAF Shared Folder → /mnt/android",
            subtitle = if (settings.safSharedTreeUri.isNotBlank()) {
                "Linked: $linkedFolderName (zero-permission Storage Access Framework)"
            } else {
                "Pick any Android folder to exchange files with Linux /mnt/android"
            },
            trailing = {
                Button(
                    onClick = { safTreePicker.launch(null) },
                    colors = ButtonDefaults.buttonColors(containerColor = accent),
                    shape = RoundedCornerShape(8.dp),
                    contentPadding = PaddingValues(horizontal = 10.dp, vertical = 6.dp),
                    modifier = Modifier.testTag("settings_pick_saf_folder_btn")
                ) {
                    Text(if (settings.safSharedTreeUri.isNotBlank()) "Change" else "Pick Folder", fontSize = 11.sp)
                }
            }
        )
        if (settings.safSharedTreeUri.isNotBlank()) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                OutlinedButton(
                    onClick = { ctx.onSyncSafFolder(true) },
                    shape = RoundedCornerShape(8.dp),
                    modifier = Modifier.weight(1f).testTag("settings_saf_sync_to_linux_btn")
                ) {
                    Text("Import → /mnt/android", fontSize = 11.sp)
                }
                OutlinedButton(
                    onClick = { ctx.onSyncSafFolder(false) },
                    shape = RoundedCornerShape(8.dp),
                    modifier = Modifier.weight(1f).testTag("settings_saf_sync_to_android_btn")
                ) {
                    Text("Export → Android", fontSize = 11.sp)
                }
            }
        }
        HorizontalDivider(color = MaterialTheme.colorScheme.outline.copy(alpha = 0.25f))
        WinSettingRow(
            icon = Icons.Rounded.Shield,
            title = "Optional All-Files Access (Sideload)",
            subtitle = if (allFilesGranted) {
                "Granted — /storage/emulated/0 binds directly into PRoot sessions"
            } else {
                "Optional for direct /storage/emulated/0 access without copying via SAF"
            },
            trailing = {
                OutlinedButton(
                    onClick = { StorageBridgeManager.openAllFilesAccessSettings(bridgeCtx) },
                    shape = RoundedCornerShape(8.dp),
                    contentPadding = PaddingValues(horizontal = 10.dp, vertical = 6.dp),
                    modifier = Modifier.testTag("settings_all_files_access_btn")
                ) {
                    Text(if (allFilesGranted) "Granted" else "Grant", fontSize = 11.sp)
                }
            }
        )
    }

    WinSectionTitle("Recovery")
    WinSettingsCard {
        WinSettingRow(
            icon = Icons.Rounded.DeleteSweep,
            title = "Reset Linux Workspace",
            subtitle = "Wipes /home/ubuntu user files and restores a clean home directory",
            trailing = {
                Button(
                    onClick = onRequestResetRootFs,
                    colors = ButtonDefaults.buttonColors(
                        containerColor = Color(0xFFC62828),
                        contentColor = Color.White
                    ),
                    shape = RoundedCornerShape(8.dp),
                    modifier = Modifier.testTag("settings_reset_rootfs_btn")
                ) {
                    Text("Reset", fontSize = 12.sp)
                }
            }
        )
    }
}

// =========================================================================
// 2. PERSONALIZATION
// =========================================================================

@Composable
internal fun PersonalizationCategoryContent(
    ctx: SettingsScreenContext,
    onPickImage: () -> Unit
) {
    val accent = MaterialTheme.colorScheme.primary
    val yaru = LocalYaruColors.current
    val settings = ctx.settings
    val activeWallpaper = UbuntuWallpaper.fromId(settings.wallpaperId)

    // Live Desktop & Synced Palette Hero Preview
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .height(132.dp)
            .clip(RoundedCornerShape(14.dp))
            .border(1.dp, accent.copy(alpha = 0.5f), RoundedCornerShape(14.dp))
    ) {
        if (!settings.customWallpaperUri.isNullOrBlank()) {
            AsyncImage(
                model = Uri.parse(settings.customWallpaperUri),
                contentDescription = "Active Custom Wallpaper Preview",
                contentScale = ContentScale.Crop,
                modifier = Modifier.fillMaxSize()
            )
        } else {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(
                        Brush.linearGradient(
                            colors = listOf(
                                activeWallpaper.bottomLeft,
                                activeWallpaper.midTone,
                                activeWallpaper.topRight
                            )
                        )
                    )
            )
        }
        // Mini Taskbar Preview inside Hero Card
        Row(
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .fillMaxWidth()
                .height(26.dp)
                .background(yaru.dockBg)
                .padding(horizontal = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Row(horizontalArrangement = Arrangement.spacedBy(5.dp), verticalAlignment = Alignment.CenterVertically) {
                Box(Modifier.size(12.dp).clip(CircleShape).background(accent))
                repeat(4) {
                    Box(Modifier.size(10.dp).clip(RoundedCornerShape(3.dp)).background(Color.White.copy(alpha = 0.72f)))
                }
            }
            Box(
                Modifier
                    .width(42.dp)
                    .height(10.dp)
                    .clip(RoundedCornerShape(4.dp))
                    .background(accent.copy(alpha = 0.55f))
            )
        }
        Text(
            text = if (settings.customWallpaperUri != null) "Custom Wallpaper" else activeWallpaper.displayName,
            color = Color.White,
            fontSize = 12.sp,
            fontWeight = FontWeight.SemiBold,
            modifier = Modifier
                .align(Alignment.TopStart)
                .padding(10.dp)
                .clip(RoundedCornerShape(8.dp))
                .background(Color.Black.copy(alpha = 0.45f))
                .padding(horizontal = 8.dp, vertical = 4.dp)
        )
    }

    WinSectionTitle("System-Wide Wallpaper Color Sync")
    WinSettingsCard {
        WinToggleRow(
            icon = Icons.Rounded.ColorLens,
            title = "Sync System Colors to Wallpaper",
            subtitle = "Automatically tints windows, taskbar, menus, switches & all apps from your active wallpaper",
            checked = settings.wallpaperColorSync,
            testTagName = "settings_wallpaper_color_sync_switch",
            onCheckedChange = { enabled ->
                ctx.onUpdateSettings { it.copy(wallpaperColorSync = enabled) }
            }
        )
        HorizontalDivider(color = MaterialTheme.colorScheme.outline.copy(alpha = 0.25f))
        Text(
            text = "Active Synced Palette",
            style = MaterialTheme.typography.labelMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            PaletteSwatchChip("Accent", accent, Modifier.weight(1f))
            PaletteSwatchChip("Surface", MaterialTheme.colorScheme.surfaceVariant, Modifier.weight(1f))
            PaletteSwatchChip("Header", yaru.windowHeader, Modifier.weight(1f))
            PaletteSwatchChip("Taskbar", yaru.dockBg, Modifier.weight(1f))
        }
    }

    WinSectionTitle("Theme Mode & Wallpaper")
    WinSettingsCard {
        WinToggleRow(
            icon = if (settings.isDarkGtkTheme) Icons.Rounded.DarkMode else Icons.Rounded.LightMode,
            title = "Dark Desktop Mode",
            subtitle = if (settings.isDarkGtkTheme) "Dark surfaces across windows & apps" else "Light surfaces with synced wallpaper accent",
            checked = settings.isDarkGtkTheme,
            testTagName = "settings_dark_theme_switch",
            onCheckedChange = { dark -> ctx.onUpdateSettings { it.copy(isDarkGtkTheme = dark) } }
        )
        HorizontalDivider(color = MaterialTheme.colorScheme.outline.copy(alpha = 0.25f))
        WinSettingRow(
            icon = Icons.Rounded.Wallpaper,
            title = "Preset Themes & Wallpapers",
            subtitle = "Tap any preset to sync wallpaper and system-wide color palette"
        )
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            UbuntuWallpaper.entries.chunked(2).forEach { pair ->
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    pair.forEach { preset ->
                        val selected = settings.customWallpaperUri == null && settings.wallpaperId == preset.id
                        Row(
                            modifier = Modifier
                                .weight(1f)
                                .clip(RoundedCornerShape(10.dp))
                                .background(
                                    if (selected) accent.copy(alpha = 0.16f)
                                    else MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.55f)
                                )
                                .border(
                                    width = if (selected) 1.5.dp else 0.75.dp,
                                    color = if (selected) accent else MaterialTheme.colorScheme.outline.copy(alpha = 0.35f),
                                    shape = RoundedCornerShape(10.dp)
                                )
                                .clickable {
                                    ctx.onUpdateSettings {
                                        it.copy(
                                            wallpaperId = preset.id,
                                            customWallpaperUri = null,
                                            customAccentArgb = null,
                                            customSurfaceArgb = null
                                        )
                                    }
                                }
                                .padding(10.dp)
                                .testTag("wallpaper_${preset.id}"),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Box(
                                modifier = Modifier
                                    .size(28.dp)
                                    .clip(CircleShape)
                                    .background(
                                        Brush.linearGradient(
                                            listOf(preset.bottomLeft, preset.midTone, preset.accentGlow)
                                        )
                                    )
                                    .border(1.dp, Color.White.copy(alpha = 0.35f), CircleShape)
                            )
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = preset.displayName,
                                    fontSize = 12.sp,
                                    fontWeight = FontWeight.SemiBold,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                                Text(
                                    text = preset.subtitle,
                                    fontSize = 10.sp,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                        }
                    }
                }
            }
        }
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Button(
                onClick = onPickImage,
                colors = ButtonDefaults.buttonColors(containerColor = accent),
                shape = RoundedCornerShape(10.dp),
                modifier = Modifier
                    .weight(1f)
                    .testTag("settings_pick_wallpaper_btn")
            ) {
                Icon(Icons.Rounded.Wallpaper, contentDescription = null, modifier = Modifier.size(16.dp))
                Spacer(Modifier.width(6.dp))
                Text("Custom Image", fontSize = 12.sp)
            }
            if (settings.customWallpaperUri != null) {
                OutlinedButton(
                    onClick = ctx.onClearCustomWallpaper,
                    shape = RoundedCornerShape(10.dp)
                ) {
                    Text("Reset", fontSize = 12.sp)
                }
            }
        }
    }

    WinSectionTitle("Taskbar")
    WinSettingsCard {
        val isTransparent = settings.dockOpacity <= 0.02f
        WinToggleRow(
            icon = Icons.Rounded.Palette,
            title = "Transparent Taskbar",
            subtitle = if (isTransparent) "Fully transparent taskbar over wallpaper" else "Tinted translucent taskbar background",
            checked = isTransparent,
            testTagName = "settings_transparent_taskbar_switch",
            onCheckedChange = { transparent ->
                ctx.onUpdateSettings { it.copy(dockOpacity = if (transparent) 0.0f else 0.78f) }
            }
        )
        HorizontalDivider(color = MaterialTheme.colorScheme.outline.copy(alpha = 0.25f))
        WinSettingRow(
            icon = Icons.Rounded.Tune,
            title = "Taskbar Opacity",
            subtitle = "Slide to 0% for full transparency or tint up to 96%",
            trailing = {
                Text(
                    text = if (isTransparent) "Transparent" else "${(settings.dockOpacity * 100).toInt()}%",
                    fontFamily = MonoFontFamily,
                    fontSize = 12.sp,
                    color = accent,
                    fontWeight = FontWeight.SemiBold
                )
            }
        )
        Slider(
            value = settings.dockOpacity,
            onValueChange = { v -> ctx.onUpdateSettings { it.copy(dockOpacity = v) } },
            valueRange = 0.0f..0.96f,
            colors = SliderDefaults.colors(thumbColor = accent, activeTrackColor = accent)
        )
        WinSpecRow("Pinned Layout", "Linux Start + Files, Terminal, Browser, Settings")
        WinSpecRow("Right Tray", "Unified Action Center")
    }
}

@Composable
private fun PaletteSwatchChip(label: String, color: Color, modifier: Modifier = Modifier) {
    val hex = if (color.alpha <= 0.02f) "CLEAR" else String.format("#%06X", color.toArgb() and 0xFFFFFF)
    Column(
        modifier = modifier
            .clip(RoundedCornerShape(10.dp))
            .background(MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.5f))
            .padding(8.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(4.dp)
    ) {
        Box(
            modifier = Modifier
                .size(22.dp)
                .clip(CircleShape)
                .background(color)
                .border(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.6f), CircleShape)
        )
        Text(label, fontSize = 10.sp, fontWeight = FontWeight.SemiBold, maxLines = 1)
        Text(hex, fontFamily = MonoFontFamily, fontSize = 9.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

// =========================================================================
// 3. LINUX RUNTIME & CONTAINERS
// =========================================================================

@Composable
internal fun LinuxRuntimeCategoryContent(ctx: SettingsScreenContext) {
    val accent = MaterialTheme.colorScheme.primary
    val caps = ctx.capabilities

    WinSectionTitle("Execution Engine")
    WinSettingsCard {
        WinSettingRow(
            icon = Icons.Rounded.Memory,
            title = "Active Linux Backend",
            subtitle = "${ctx.activeBackend.displayName} (${ctx.activeBackend.shortBadge})"
        )
        Row(
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            modifier = Modifier.horizontalScroll(rememberScrollState())
        ) {
            LinuxBackendType.entries.forEach { backend ->
                val selected = ctx.activeBackend == backend
                FilterChip(
                    selected = selected,
                    onClick = { ctx.onSwitchBackend(backend) },
                    label = { Text(backend.shortBadge, maxLines = 1) },
                    colors = FilterChipDefaults.filterChipColors(
                        selectedContainerColor = accent.copy(alpha = 0.22f),
                        selectedLabelColor = accent
                    )
                )
            }
        }
        HorizontalDivider(color = MaterialTheme.colorScheme.outline.copy(alpha = 0.25f))
        WinSpecRow("Native PTY Bridge (JNI)", if (caps.nativePtyLoaded) "Active" else "Pipe fallback")
        WinSpecRow("Bundled PRoot Engine", if (caps.prootBinaryPath != null) "Ready" else "Not found")
        WinSpecRow("Bundled BusyBox", if (caps.busyboxBinaryPath != null) "Ready (${caps.busyboxAppletCount} applets)" else "Host sh")
        WinSpecRow("Android Virtualization (AVF)", if (caps.avfSupported) "Supported" else "Unavailable")
        WinSpecRow("KVM Hardware Accel", if (caps.kvmAccessible) "/dev/kvm OK" else "Userspace")
        WinSpecRow("Root Access (su)", if (caps.rootSuAvailable) "Available" else "Unprivileged")
    }

    WinSectionTitle("Background LinuxSessionService")
    WinSettingsCard {
        WinSettingRow(
            icon = Icons.Rounded.PowerSettingsNew,
            title = if (ctx.serviceSnapshot.isRunning) "LinuxDesk Session Service Running" else "LinuxDesk Session Service Stopped",
            subtitle = "Target: ${ctx.serviceSnapshot.distroName} • Active sessions: ${ctx.serviceSnapshot.activeSessionCount}"
        )
        if (ctx.serviceSnapshot.memorySwap.ramTotalMb > 0L) {
            WinSpecRow("Live RAM / Swap", ctx.serviceSnapshot.memorySwap.compactSummary())
        }
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            FilterChip(
                selected = ctx.serviceSnapshot.wakeLockHeld,
                onClick = ctx.onToggleWakeLock,
                enabled = ctx.serviceSnapshot.isRunning,
                label = { Text(if (ctx.serviceSnapshot.wakeLockHeld) "Wake Lock: ON" else "Wake Lock: OFF", fontSize = 11.sp) }
            )
            FilterChip(
                selected = ctx.serviceSnapshot.wifiLockHeld,
                onClick = ctx.onToggleWifiLock,
                enabled = ctx.serviceSnapshot.isRunning,
                label = { Text(if (ctx.serviceSnapshot.wifiLockHeld) "Wi-Fi Lock: ON" else "Wi-Fi Lock: OFF", fontSize = 11.sp) }
            )
        }
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Button(
                onClick = ctx.onStartOrStopService,
                colors = ButtonDefaults.buttonColors(
                    containerColor = if (ctx.serviceSnapshot.isRunning) Color(0xFFC62828) else Color(0xFF2E7D32),
                    contentColor = Color.White
                ),
                shape = RoundedCornerShape(10.dp),
                modifier = Modifier.weight(1f)
            ) {
                Icon(Icons.Rounded.PowerSettingsNew, contentDescription = null, modifier = Modifier.size(16.dp))
                Spacer(Modifier.width(6.dp))
                Text(if (ctx.serviceSnapshot.isRunning) "Stop All" else "Start Service", fontSize = 12.sp)
            }
            OutlinedButton(
                onClick = ctx.onRebootLinux,
                shape = RoundedCornerShape(10.dp),
                modifier = Modifier.weight(1f)
            ) {
                Icon(Icons.Rounded.RestartAlt, contentDescription = null, modifier = Modifier.size(16.dp))
                Spacer(Modifier.width(6.dp))
                Text("Reboot Runtime", fontSize = 12.sp)
            }
        }
    }

    WinSectionTitle("Linux Distributions")
    WinSettingsCard {
        if (ctx.linuxInstances.isEmpty()) {
            Text(
                text = "No distro containers configured yet. Open Software Center to install Alpine or Ubuntu.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        } else {
            ctx.linuxInstances.forEachIndexed { idx, distro ->
                val isInstalledDistro = distro.rootfsPath.contains("distros/") || distro.rootfsPath.contains("instances/")
                val isReady = distro.status.equals("READY", ignoreCase = true) ||
                    distro.status.equals("RUNNING", ignoreCase = true) ||
                    distro.status.equals("INSTALLED", ignoreCase = true) ||
                    (isInstalledDistro && distro.status.equals("STOPPED", ignoreCase = true))
                if (idx > 0) {
                    HorizontalDivider(color = MaterialTheme.colorScheme.outline.copy(alpha = 0.25f))
                }
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Icon(
                        imageVector = Icons.Rounded.CheckCircle,
                        contentDescription = null,
                        tint = if (isReady) Color(0xFF4CAF50) else MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.size(18.dp)
                    )
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = distro.name,
                            style = MaterialTheme.typography.bodyMedium,
                            fontWeight = FontWeight.SemiBold
                        )
                        Text(
                            text = "${distro.status} • ${distro.backendType}",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    if (isReady) {
                        Button(
                            onClick = { ctx.onLaunchDistro(distro.distroId) },
                            colors = ButtonDefaults.buttonColors(containerColor = accent),
                            shape = RoundedCornerShape(8.dp),
                            contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp)
                        ) {
                            Icon(Icons.Rounded.PlayArrow, contentDescription = null, modifier = Modifier.size(15.dp))
                            Spacer(Modifier.width(4.dp))
                            Text("Launch", fontSize = 11.sp)
                        }
                    }
                }
            }
        }
    }

    WinSectionTitle("X11 / VNC Graphics Surface")
    WinSettingsCard {
        val ds = ctx.displayState
        WinSettingRow(
            icon = Icons.Rounded.DesktopWindows,
            title = "X11 / VNC Graphical Desktop Client",
            subtitle = "Status: ${ds.connectionState.name} • ${ds.host}:${ds.port}",
            trailing = {
                Button(
                    onClick = ctx.onOpenX11Display,
                    colors = ButtonDefaults.buttonColors(containerColor = accent),
                    shape = RoundedCornerShape(8.dp)
                ) {
                    Text("Open X11", fontSize = 12.sp)
                }
            }
        )
        WinSpecRow("Desktop Name", ds.desktopName.ifBlank { "LinuxDesk X11" })
        WinSpecRow("Framebuffer", if (ds.framebufferWidth > 0) "${ds.framebufferWidth} × ${ds.framebufferHeight}" else "Auto")
    }
}

// =========================================================================
// 4. NETWORK & INTERNET
// =========================================================================

@Composable
internal fun NetworkCategoryContent(ctx: SettingsScreenContext) {
    val accent = MaterialTheme.colorScheme.primary

    WinSectionTitle("Connectivity & DNS Bridge")
    WinSettingsCard {
        WinSettingRow(
            icon = Icons.Rounded.Wifi,
            title = if (ctx.telemetry.isNetworkAvailable) "Connected to Internet" else "Offline",
            subtitle = "Android network stack bridged transparently into Linux sessions",
            trailing = {
                Text(
                    text = if (ctx.telemetry.isNetworkAvailable) "ONLINE" else "OFFLINE",
                    fontSize = 11.sp,
                    fontWeight = FontWeight.Bold,
                    color = if (ctx.telemetry.isNetworkAvailable) Color(0xFF4CAF50) else Color(0xFFEF5350)
                )
            }
        )
        HorizontalDivider(color = MaterialTheme.colorScheme.outline.copy(alpha = 0.25f))
        WinSettingRow(
            icon = Icons.Rounded.Dns,
            title = "DNS Resolver (/etc/resolv.conf)",
            subtitle = ctx.dnsServers.joinToString("  •  ").ifBlank { "1.1.1.1  •  9.9.9.9" },
            trailing = {
                OutlinedButton(
                    onClick = ctx.onSyncDns,
                    shape = RoundedCornerShape(8.dp),
                    contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp)
                ) {
                    Icon(Icons.Rounded.Refresh, contentDescription = null, modifier = Modifier.size(14.dp))
                    Spacer(Modifier.width(4.dp))
                    Text("Sync DNS", fontSize = 11.sp)
                }
            }
        )
    }

    WinSectionTitle("Localhost Dev Ports & Active Sockets")
    WinSettingsCard {
        val listeningCount = ctx.listeningPorts.count { it.state.equals("LISTEN", ignoreCase = true) }
        WinSettingRow(
            icon = Icons.Rounded.Router,
            title = "Active Listening Sockets",
            subtitle = "$listeningCount listening • ${ctx.listeningPorts.size} total TCP sockets"
        )
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            listOf(3000, 8080, 8888).forEach { port ->
                OutlinedButton(
                    onClick = { ctx.onOpenLocalhost("http://127.0.0.1:$port") },
                    shape = RoundedCornerShape(8.dp),
                    contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp)
                ) {
                    Text(":$port", fontFamily = MonoFontFamily, fontSize = 12.sp, color = accent)
                }
            }
        }
        WinSpecRow("SSH Forward (AVF/QEMU)", "127.0.0.1:2222")
        WinSpecRow("X11 / VNC Display", "127.0.0.1:5901")
        WinSpecRow("PulseAudio PCM", "127.0.0.1:${ctx.audioState.port}")
    }

    WinSectionTitle("OpenSSH Server (Port 8022)")
    WinSettingsCard {
        val clipboard = LocalClipboardManager.current
        var copiedSsh by remember { mutableStateOf(false) }
        var showSshDialog by remember { mutableStateOf(false) }
        val installedContainers = remember(ctx.linuxInstances) {
            ctx.linuxInstances.filter { inst ->
                inst.distroId != "host-sandbox" &&
                    (inst.rootfsPath.contains("instances/") || inst.rootfsPath.contains("distros/"))
            }
        }
        var selectedInstanceId by remember(installedContainers) {
            mutableStateOf(installedContainers.firstOrNull()?.id ?: "")
        }
        val selectedInstance = installedContainers.firstOrNull { it.id == selectedInstanceId }
            ?: installedContainers.firstOrNull()
        val sshCommand = OpenSshHelper.formatSshCommand(ctx.sshLanIp, "root", OpenSshHelper.DEFAULT_PORT)

        if (showSshDialog && selectedInstance != null) {
            OpenSshServerDialog(
                instance = selectedInstance,
                lanIp = ctx.sshLanIp,
                portOpen = ctx.sshPort8022Open,
                onDismiss = { showSshDialog = false },
                onStartSsh = { pw, key -> ctx.onStartOpenSsh(selectedInstance, pw, key) },
                onStopSsh = { ctx.onStopOpenSsh(selectedInstance) }
            )
        }

        WinSettingRow(
            icon = Icons.Rounded.Terminal,
            title = "Built-in OpenSSH Server (:8022)",
            subtitle = if (ctx.sshPort8022Open) {
                "Listening on ${ctx.sshLanIp}:8022 (unprivileged PRoot port)"
            } else {
                "Stopped • Connect from any laptop on LAN via $sshCommand"
            },
            trailing = {
                Text(
                    text = if (ctx.sshPort8022Open) "ACTIVE" else "OFF",
                    fontSize = 11.sp,
                    fontWeight = FontWeight.Bold,
                    color = if (ctx.sshPort8022Open) Color(0xFF4CAF50) else MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        )
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(8.dp))
                .background(MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.4f))
                .padding(horizontal = 10.dp, vertical = 8.dp)
        ) {
            Text(
                text = sshCommand,
                fontFamily = MonoFontFamily,
                fontSize = 11.sp,
                color = accent
            )
        }
        if (installedContainers.size > 1) {
            Row(
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                modifier = Modifier.horizontalScroll(rememberScrollState())
            ) {
                installedContainers.forEach { inst ->
                    FilterChip(
                        selected = selectedInstance?.id == inst.id,
                        onClick = { selectedInstanceId = inst.id },
                        label = { Text(inst.name, fontSize = 11.sp, maxLines = 1) }
                    )
                }
            }
        }
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Button(
                onClick = { if (selectedInstance != null) showSshDialog = true },
                enabled = selectedInstance != null,
                colors = ButtonDefaults.buttonColors(containerColor = accent),
                shape = RoundedCornerShape(8.dp),
                modifier = Modifier.weight(1f).testTag("settings_openssh_configure_btn")
            ) {
                Text(if (selectedInstance == null) "Install a Distro First" else "Configure / Start :8022", fontSize = 11.sp)
            }
            OutlinedButton(
                onClick = {
                    clipboard.setText(AnnotatedString(sshCommand))
                    copiedSsh = true
                    ctx.onRefreshOpenSsh()
                },
                shape = RoundedCornerShape(8.dp),
                modifier = Modifier.testTag("settings_openssh_copy_btn")
            ) {
                Icon(Icons.Rounded.ContentCopy, contentDescription = null, modifier = Modifier.size(14.dp))
                Spacer(Modifier.width(4.dp))
                Text(if (copiedSsh) "Copied" else "Copy", fontSize = 11.sp)
            }
        }
    }
}

// =========================================================================
// 5. APPS & TERMINAL
// =========================================================================

@Composable
internal fun AppsTerminalCategoryContent(ctx: SettingsScreenContext) {
    val accent = MaterialTheme.colorScheme.primary
    val settings = ctx.settings

    WinSectionTitle("Terminal Preferences")
    WinSettingsCard {
        WinSettingRow(
            icon = Icons.Rounded.Terminal,
            title = "Terminal Font Size",
            subtitle = "Monospace shell output & prompt scaling",
            trailing = {
                Text(
                    text = "${settings.terminalFontSizeSp} sp",
                    fontFamily = MonoFontFamily,
                    fontWeight = FontWeight.SemiBold,
                    color = accent
                )
            }
        )
        Slider(
            value = settings.terminalFontSizeSp.toFloat(),
            onValueChange = { v -> ctx.onUpdateSettings { it.copy(terminalFontSizeSp = v.toInt()) } },
            valueRange = 10f..20f,
            steps = 9,
            colors = SliderDefaults.colors(thumbColor = accent, activeTrackColor = accent)
        )
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(8.dp))
                .background(Color(0xFF0A1017))
                .padding(10.dp)
        ) {
            Text(
                text = "ubuntu@linuxdesk:~$ uname -a && ls -la",
                fontFamily = MonoFontFamily,
                fontSize = settings.terminalFontSizeSp.sp,
                color = Color(0xFF8AE234)
            )
        }
        HorizontalDivider(color = MaterialTheme.colorScheme.outline.copy(alpha = 0.25f))
        WinToggleRow(
            icon = Icons.Rounded.Keyboard,
            title = "Show Linux Extra Keys Bar",
            subtitle = "Quick-access Esc, Tab, Ctrl, Alt, Home, End, PgUp/Dn, /, -, |, and arrows",
            checked = settings.showExtraKeysBar,
            testTagName = "settings_extra_keys_switch",
            onCheckedChange = { show -> ctx.onUpdateSettings { it.copy(showExtraKeysBar = show) } }
        )
        var showKeysCustomizer by remember { mutableStateOf(false) }
        val activeKeys = remember(settings.extraKeysCsv) { TerminalExtraKey.parseCsv(settings.extraKeysCsv) }
        if (showKeysCustomizer) {
            ExtraKeysCustomizerDialog(
                currentKeys = activeKeys,
                onDismiss = { showKeysCustomizer = false },
                onSave = { updated ->
                    ctx.onUpdateSettings { it.copy(extraKeysCsv = TerminalExtraKey.toCsv(updated)) }
                }
            )
        }
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = "${activeKeys.size} keys enabled (${activeKeys.take(6).joinToString(" ") { it.label }}…)",
                fontFamily = MonoFontFamily,
                fontSize = 11.sp,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.weight(1f)
            )
            OutlinedButton(
                onClick = { showKeysCustomizer = true },
                shape = RoundedCornerShape(8.dp),
                contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp),
                modifier = Modifier.testTag("settings_customize_extra_keys_btn")
            ) {
                Icon(Icons.Rounded.Tune, contentDescription = null, modifier = Modifier.size(14.dp))
                Spacer(Modifier.width(4.dp))
                Text("Customize Keys", fontSize = 11.sp)
            }
        }
    }

    WinSectionTitle("Default Installed PC Suite (${LinuxAppId.entries.size} Apps)")
    WinSettingsCard {
        WinSettingRow(
            icon = Icons.Rounded.Apps,
            title = "Linux CLI Packages & Distros",
            subtitle = "${ctx.installedPackagesCount} CLI packages installed in workspace",
            trailing = {
                Button(
                    onClick = ctx.onOpenSoftwareCenter,
                    colors = ButtonDefaults.buttonColors(containerColor = accent),
                    shape = RoundedCornerShape(8.dp),
                    contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp)
                ) {
                    Text("Software Center", fontSize = 11.sp)
                }
            }
        )
        HorizontalDivider(color = MaterialTheme.colorScheme.outline.copy(alpha = 0.25f))
        LinuxAppId.entries.forEachIndexed { idx, app ->
            if (idx > 0) {
                HorizontalDivider(color = MaterialTheme.colorScheme.outline.copy(alpha = 0.16f))
            }
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                UbuntuAppBadge(appId = app, size = 34.dp, cornerRadius = 8.dp)
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = app.displayName,
                        style = MaterialTheme.typography.bodyMedium,
                        fontWeight = FontWeight.SemiBold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Text(
                        text = "${app.category} • ${app.description}",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
                OutlinedButton(
                    onClick = { ctx.onLaunchApp(app) },
                    shape = RoundedCornerShape(8.dp),
                    contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp),
                    modifier = Modifier.testTag("settings_launch_${app.name.lowercase()}")
                ) {
                    Text("Open", fontSize = 11.sp)
                }
            }
        }
    }
}

// =========================================================================
// 7. TIME & LANGUAGE
// =========================================================================

@Composable
internal fun TimeLanguageCategoryContent(ctx: SettingsScreenContext) {
    val accent = MaterialTheme.colorScheme.primary
    val settings = ctx.settings

    WinSectionTitle("Date & Time")
    WinSettingsCard {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(10.dp))
                .background(accent.copy(alpha = 0.10f))
                .padding(14.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Text(
                text = ctx.currentTimeText,
                fontSize = 32.sp,
                fontWeight = FontWeight.Bold,
                color = MaterialTheme.colorScheme.onSurface
            )
            Text(
                text = ctx.currentFullDateText,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
        WinToggleRow(
            icon = Icons.Rounded.Schedule,
            title = "Use 24-Hour Clock",
            subtitle = if (settings.use24HourClock) "24-hour format (e.g. 14:08)" else "12-hour format (e.g. 02:08 PM)",
            checked = settings.use24HourClock,
            testTagName = "settings_24h_clock_switch",
            onCheckedChange = { use24 -> ctx.onUpdateSettings { it.copy(use24HourClock = use24) } }
        )
    }

    WinSectionTitle("Region & Locale")
    WinSettingsCard {
        WinSettingRow(
            icon = Icons.Rounded.Language,
            title = "System Locale & Timezone",
            subtitle = "Synchronized with Android host environment"
        )
        WinSpecRow("Timezone", TimeZone.getDefault().id)
        WinSpecRow("Host Locale", Locale.getDefault().displayName)
        WinSpecRow("Linux Shell Locale", "C.UTF-8")
    }
}

// =========================================================================
// 8. ABOUT
// =========================================================================

@Composable
internal fun AboutCategoryContent(ctx: SettingsScreenContext) {
    val accent = MaterialTheme.colorScheme.primary
    val clipboard = LocalClipboardManager.current
    val context = LocalContext.current
    val abiList = Build.SUPPORTED_ABIS.joinToString(", ")
    var copiedSpecs by remember { mutableStateOf(false) }

    LaunchedEffect(copiedSpecs) {
        if (copiedSpecs) {
            kotlinx.coroutines.delay(1800L)
            copiedSpecs = false
        }
    }

    val androidHostDisplay = if (ctx.telemetry.androidVersion.contains("API", ignoreCase = true)) {
        ctx.telemetry.androidVersion
    } else {
        "${ctx.telemetry.androidVersion} (API ${Build.VERSION.SDK_INT})"
    }

    val specsSummary = buildString {
        appendLine("OS: LinuxDesk Core OS")
        appendLine("Kernel: ${ctx.telemetry.kernelVersion}")
        appendLine("Backend: ${ctx.activeBackend.displayName}")
        appendLine("CPU: ${ctx.telemetry.cpuCores} cores ($abiList)")
        appendLine("RAM: ${ctx.telemetry.memoryTotalMb} MiB")
        appendLine("Device: ${ctx.telemetry.deviceModel}")
        appendLine("Android: $androidHostDisplay")
        appendLine("Package: ${context.packageName}")
    }

    WinSettingsCard {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            Image(
                painter = painterResource(id = R.drawable.ic_linux_tux),
                contentDescription = "LinuxDesk Logo",
                modifier = Modifier
                    .size(54.dp)
                    .clip(CircleShape)
            )
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = "LinuxDesk Core OS",
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold
                )
                Text(
                    text = "${ctx.activeBackend.displayName} • ${ctx.serviceSnapshot.distroName}",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            OutlinedButton(
                onClick = {
                    clipboard.setText(AnnotatedString(specsSummary))
                    copiedSpecs = true
                },
                shape = RoundedCornerShape(8.dp),
                contentPadding = PaddingValues(horizontal = 10.dp, vertical = 6.dp)
            ) {
                Icon(
                    imageVector = if (copiedSpecs) Icons.Rounded.CheckCircle else Icons.Rounded.ContentCopy,
                    contentDescription = null,
                    modifier = Modifier.size(14.dp),
                    tint = if (copiedSpecs) Color(0xFF4CAF50) else accent
                )
                Spacer(Modifier.width(4.dp))
                Text(if (copiedSpecs) "Copied" else "Copy", fontSize = 11.sp)
            }
        }
    }

    WinSectionTitle("Device Specifications")
    WinSettingsCard {
        WinSpecRow("Device Name", ctx.telemetry.deviceModel)
        WinSpecRow("Processor", "${ctx.telemetry.cpuCores} Cores • ${Build.SUPPORTED_ABIS.firstOrNull() ?: "arm64"}")
        WinSpecRow("Installed RAM", "${ctx.telemetry.memoryTotalMb} MiB (${ctx.telemetry.memoryUsedMb} MiB used)")
        WinSpecRow("Linux Kernel", ctx.telemetry.kernelVersion)
        WinSpecRow("Android Host", androidHostDisplay)
        WinSpecRow("Default PC Suite", "${LinuxAppId.entries.size} Built-in Applications")
        WinSpecRow("App Package", context.packageName)
    }
}
