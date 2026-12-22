package com.example.ui.desktop

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.BatteryChargingFull
import androidx.compose.material.icons.rounded.BatteryStd
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.CropSquare
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.OpenInNew
import androidx.compose.material.icons.rounded.Remove
import androidx.compose.material.icons.rounded.SignalWifiOff
import androidx.compose.material.icons.rounded.ViewSidebar
import androidx.compose.material.icons.rounded.Wifi
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shadow
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.R
import com.example.desktop.DesktopWindow
import com.example.desktop.LinuxAppId
import com.example.domain.model.WindowMode
import com.example.linux.SystemTelemetry
import com.example.ui.theme.LocalYaruColors

/**
 * Clean, distraction-free LinuxDesk Bottom Taskbar:
 * - Strictly 5 icons total: Linux Tux Launcher (identical to APK icon) + 4 core pinned apps (Files, Terminal, Browser, Settings)
 * - Right side: Single unified Action Center pill (Wi-Fi + Battery + live 24h Clock)
 * - No left stat widget, no overflow clutter, and no right desktop line separator.
 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
fun Windows11Taskbar(
    windows: List<DesktopWindow>,
    activeWindowId: String?,
    isDashOpen: Boolean,
    isQuickSettingsOpen: Boolean,
    isNetworkPopoverOpen: Boolean,
    isWideScreen: Boolean,
    trashHasItems: Boolean,
    timeText: String,
    shortDateText: String,
    telemetry: SystemTelemetry,
    onToggleDash: () -> Unit,
    onLaunchApp: (LinuxAppId, WindowMode) -> Unit,
    onSnapWindow: (String, WindowMode) -> Unit,
    onMinimizeWindow: (String) -> Unit,
    onCloseWindow: (String) -> Unit,
    onOpenTrash: () -> Unit,
    onShowDesktop: () -> Unit,
    onToggleNetworkPopover: () -> Unit,
    onToggleQuickSettings: () -> Unit,
    unreadNotificationCount: Int = 0,
    modifier: Modifier = Modifier
) {
    val yaru = LocalYaruColors.current
    val openAppIds = remember(windows) { windows.map { it.appId }.toSet() }
    val pinnedFourApps = remember {
        LinuxAppId.entries.filter { it.pinnedToDock }.take(4)
    }
    val pinnedSet = remember(pinnedFourApps) { pinnedFourApps.toSet() }
    // Show any currently open non-pinned apps dynamically (deduplicated against pinned apps)
    val runningExtraApps = remember(windows, pinnedSet) {
        windows.map { it.appId }.distinct().filter { it !in pinnedSet }
    }
    val taskbarApps = remember(pinnedFourApps, runningExtraApps) {
        pinnedFourApps + runningExtraApps
    }

    val isTransparentTaskbar = yaru.dockBg.alpha < 0.05f
    val labelShadow = remember {
        Shadow(
            color = Color.Black.copy(alpha = 0.65f),
            offset = Offset(0f, 1.5f),
            blurRadius = 4f
        )
    }

    Box(
        modifier = modifier
            .fillMaxWidth()
            .height(56.dp)
            .background(yaru.dockBg)
            .drawBehind {
                if (yaru.dockBorder.alpha > 0.01f) {
                    drawLine(
                        color = yaru.dockBorder,
                        start = Offset(0f, 0f),
                        end = Offset(size.width, 0f),
                        strokeWidth = 1f
                    )
                }
            }
            .padding(horizontal = if (isWideScreen) 16.dp else 8.dp)
            .testTag("windows11_taskbar")
    ) {
        // Start + Pinned Core Apps + Dynamically Running Extra PC Apps (Zero Duplicates)
        Row(
            modifier = Modifier
                .align(if (isWideScreen) Alignment.Center else Alignment.CenterStart)
                .then(if (!isWideScreen) Modifier.padding(end = 104.dp) else Modifier)
                .horizontalScroll(rememberScrollState()),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(if (isWideScreen) 10.dp else 4.dp)
        ) {
            // 1. Linux Launcher Start Button (identical Tux Penguin icon as APK launcher icon)
            Box(
                modifier = Modifier
                    .size(48.dp)
                    .clip(RoundedCornerShape(12.dp))
                    .background(if (isDashOpen) yaru.accent.copy(alpha = 0.24f) else Color.Transparent)
                    .then(
                        if (isDashOpen) {
                            Modifier.border(1.dp, yaru.accent.copy(alpha = 0.58f), RoundedCornerShape(12.dp))
                        } else Modifier
                    )
                    .clickable(onClick = onToggleDash)
                    .testTag("dock_dash_button"),
                contentAlignment = Alignment.Center
            ) {
                Image(
                    painter = painterResource(id = R.drawable.ic_linux_tux),
                    contentDescription = "Linux Applications Launcher",
                    modifier = Modifier
                        .size(30.dp)
                        .clip(CircleShape)
                )
            }

            // Pinned Core Apps + Currently Running Non-Pinned Apps
            taskbarApps.forEach { appId ->
                val win = windows.firstOrNull { it.appId == appId }
                val isRunning = appId in openAppIds
                val isFocused = win != null && win.id == activeWindowId && !win.isMinimized
                var menuExpanded by remember(appId) { mutableStateOf(false) }

                Box(
                    modifier = Modifier
                        .size(48.dp)
                        .clip(RoundedCornerShape(12.dp))
                        .background(
                            when {
                                isFocused -> yaru.accent.copy(alpha = 0.22f)
                                isRunning -> if (isTransparentTaskbar) Color.Black.copy(alpha = 0.16f) else Color.White.copy(alpha = 0.08f)
                                else -> Color.Transparent
                            }
                        )
                        .then(
                            if (isFocused) {
                                Modifier.border(0.75.dp, yaru.accent.copy(alpha = 0.48f), RoundedCornerShape(12.dp))
                            } else Modifier
                        )
                        .combinedClickable(
                            onClick = {
                                if (isFocused && win != null) {
                                    onMinimizeWindow(win.id)
                                } else {
                                    onLaunchApp(appId, WindowMode.MAXIMIZED)
                                }
                            },
                            onLongClick = { menuExpanded = true }
                        )
                        .testTag("dock_app_${appId.name.lowercase()}"),
                    contentAlignment = Alignment.Center
                ) {
                    UbuntuAppBadge(appId = appId, size = 28.dp, cornerRadius = 7.dp)

                    if (isRunning) {
                        Box(
                            modifier = Modifier
                                .align(Alignment.BottomCenter)
                                .padding(bottom = 2.dp)
                                .size(width = if (isFocused) 16.dp else 6.dp, height = 3.dp)
                                .clip(CircleShape)
                                .background(if (isFocused) yaru.accent else Color.White.copy(alpha = 0.55f))
                        )
                    }

                    DropdownMenu(
                        expanded = menuExpanded,
                        onDismissRequest = { menuExpanded = false }
                    ) {
                        DropdownMenuItem(
                            text = { Text(if (isRunning) "Focus ${appId.displayName}" else "Launch ${appId.displayName}") },
                            leadingIcon = { Icon(Icons.Rounded.OpenInNew, contentDescription = null, tint = yaru.accent) },
                            onClick = {
                                menuExpanded = false
                                onLaunchApp(appId, WindowMode.MAXIMIZED)
                            }
                        )
                        if (isWideScreen) {
                            DropdownMenuItem(
                                text = { Text("Open Floating Window") },
                                leadingIcon = { Icon(Icons.Rounded.CropSquare, contentDescription = null) },
                                onClick = {
                                    menuExpanded = false
                                    if (win != null) onSnapWindow(win.id, WindowMode.FLOATING)
                                    else onLaunchApp(appId, WindowMode.FLOATING)
                                }
                            )
                            DropdownMenuItem(
                                text = { Text("Snap Left Half") },
                                leadingIcon = { Icon(Icons.Rounded.ViewSidebar, contentDescription = null) },
                                onClick = {
                                    menuExpanded = false
                                    if (win != null) onSnapWindow(win.id, WindowMode.SNAP_LEFT)
                                    else onLaunchApp(appId, WindowMode.SNAP_LEFT)
                                }
                            )
                            DropdownMenuItem(
                                text = { Text("Snap Right Half") },
                                leadingIcon = { Icon(Icons.Rounded.ViewSidebar, contentDescription = null) },
                                onClick = {
                                    menuExpanded = false
                                    if (win != null) onSnapWindow(win.id, WindowMode.SNAP_RIGHT)
                                    else onLaunchApp(appId, WindowMode.SNAP_RIGHT)
                                }
                            )
                        }
                        if (win != null) {
                            HorizontalDivider()
                            DropdownMenuItem(
                                text = { Text("Minimize") },
                                leadingIcon = { Icon(Icons.Rounded.Remove, contentDescription = null) },
                                onClick = {
                                    menuExpanded = false
                                    onMinimizeWindow(win.id)
                                }
                            )
                            DropdownMenuItem(
                                text = { Text("Close Window", color = Color(0xFFEF5350)) },
                                leadingIcon = { Icon(Icons.Rounded.Close, contentDescription = null, tint = Color(0xFFEF5350)) },
                                onClick = {
                                    menuExpanded = false
                                    onCloseWindow(win.id)
                                }
                            )
                        }
                    }
                }
            }
        }

        // Right: System Tray (Trash + Network Popover + Unified Action Center Pill + Show Desktop Sliver)
        Row(
            modifier = Modifier.align(Alignment.CenterEnd),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(4.dp)
        ) {
            if (isWideScreen && trashHasItems) {
                Box(
                    modifier = Modifier
                        .size(34.dp)
                        .clip(RoundedCornerShape(8.dp))
                        .background(Color.White.copy(alpha = 0.06f))
                        .clickable(onClick = onOpenTrash)
                        .testTag("taskbar_trash_btn"),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        imageVector = Icons.Rounded.DeleteOutline,
                        contentDescription = "Open Trash",
                        tint = Color.White.copy(alpha = 0.85f),
                        modifier = Modifier.size(16.dp)
                    )
                }
            }

            Row(
                modifier = Modifier
                    .minimumInteractiveComponentSize()
                    .clip(RoundedCornerShape(10.dp))
                    .background(
                        when {
                            isQuickSettingsOpen -> yaru.accent.copy(alpha = 0.26f)
                            isTransparentTaskbar -> Color.Black.copy(alpha = 0.16f)
                            else -> Color.White.copy(alpha = 0.06f)
                        }
                    )
                    .border(
                        width = 0.75.dp,
                        color = when {
                            isQuickSettingsOpen -> yaru.accent.copy(alpha = 0.58f)
                            isTransparentTaskbar -> Color.White.copy(alpha = 0.14f)
                            else -> Color.White.copy(alpha = 0.10f)
                        },
                        shape = RoundedCornerShape(10.dp)
                    )
                    .clickable(onClick = onToggleQuickSettings)
                    .padding(horizontal = if (isWideScreen) 10.dp else 8.dp, vertical = 6.dp)
                    .testTag("quick_settings_trigger"),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(7.dp)
            ) {
                Icon(
                    imageVector = if (telemetry.isNetworkAvailable) Icons.Rounded.Wifi else Icons.Rounded.SignalWifiOff,
                    contentDescription = "Action Center Network",
                    tint = if (telemetry.isNetworkAvailable) Color.White else Color(0xFFFFAB91),
                    modifier = Modifier
                        .size(15.dp)
                        .clickable(onClick = onToggleNetworkPopover)
                )
            Icon(
                imageVector = if (telemetry.isCharging) Icons.Rounded.BatteryChargingFull else Icons.Rounded.BatteryStd,
                contentDescription = "Battery ${telemetry.batteryPercent}%",
                tint = if (telemetry.batteryPercent <= 15 && !telemetry.isCharging) Color(0xFFEF5350) else Color.White,
                modifier = Modifier.size(15.dp)
            )
            if (unreadNotificationCount > 0) {
                Box(
                    modifier = Modifier
                        .size(6.dp)
                        .clip(CircleShape)
                        .background(yaru.accent)
                )
            }
            Column(horizontalAlignment = Alignment.End) {
                Text(
                    text = timeText,
                    style = TextStyle(
                        color = Color.White,
                        fontSize = 11.sp,
                        fontWeight = FontWeight.SemiBold,
                        lineHeight = 13.sp,
                        shadow = if (isTransparentTaskbar) labelShadow else null
                    )
                )
                Text(
                    text = if (isWideScreen) shortDateText else "${telemetry.batteryPercent}%",
                    style = TextStyle(
                        color = Color.White.copy(alpha = 0.80f),
                        fontSize = 9.sp,
                        lineHeight = 11.sp,
                        shadow = if (isTransparentTaskbar) labelShadow else null
                    )
                )
            }
            }

            // Far-right Show Desktop sliver (Windows 11 style)
            Box(
                modifier = Modifier
                    .width(8.dp)
                    .height(28.dp)
                    .clip(RoundedCornerShape(4.dp))
                    .background(Color.White.copy(alpha = 0.14f))
                    .clickable(onClick = onShowDesktop)
                    .testTag("taskbar_show_desktop_btn")
            )
        }
    }
}
