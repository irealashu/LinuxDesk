package com.example.ui.desktop

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.CropSquare
import androidx.compose.material.icons.rounded.FilterNone
import androidx.compose.material.icons.rounded.OpenInFull
import androidx.compose.material.icons.rounded.Remove
import androidx.compose.material.icons.rounded.Splitscreen
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.minimumInteractiveComponentSize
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
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.desktop.DesktopWindow
import com.example.domain.model.WindowMode
import com.example.ui.theme.LocalYaruColors

/**
 * Wallpaper-Synced Linux Desktop Window Frame:
 * - Full-bleed crisp frame when Maximized; elevated rounded floating card with drag & resize on ALL screens.
 * - Double-tap title bar or tap Maximize/Restore button to toggle Maximized <-> Floating cleanly.
 * - Long-press Maximize/Restore button for Windows 11-style Window Layout menu.
 */
@Composable
fun UbuntuWindowFrame(
    window: DesktopWindow,
    isFocused: Boolean,
    isWideScreen: Boolean,
    isSplitActive: Boolean,
    onFocus: () -> Unit,
    onMinimize: () -> Unit,
    onToggleMaximize: () -> Unit,
    onToggleSplit: () -> Unit,
    onSnapMode: (WindowMode) -> Unit = {},
    onClose: () -> Unit,
    onDragDeltaDp: (Float, Float) -> Unit = { _, _ -> },
    onDragEnd: () -> Unit = {},
    onResizeDeltaDp: (Float, Float) -> Unit = { _, _ -> },
    onResizeEnd: () -> Unit = {},
    modifier: Modifier = Modifier,
    content: @Composable () -> Unit
) {
    val yaru = LocalYaruColors.current
    val accent = MaterialTheme.colorScheme.primary
    val onAccent = MaterialTheme.colorScheme.onPrimary
    val onHeader = MaterialTheme.colorScheme.onSurface
    val density = LocalDensity.current
    val isMaximized = window.windowMode == WindowMode.MAXIMIZED && !isSplitActive
    val isFloating = window.windowMode == WindowMode.FLOATING && !isSplitActive
    val frameShape = if (isMaximized) RoundedCornerShape(10.dp) else RoundedCornerShape(12.dp)
    val borderWidth = if (isMaximized) 0.5.dp else if (isFocused) 1.5.dp else 1.dp
    val borderColor = if (isFocused) accent.copy(alpha = if (isFloating) 0.85f else 0.50f) else yaru.windowBorder

    var showSnapMenu by remember { mutableStateOf(false) }
    val latestOnFocus by androidx.compose.runtime.rememberUpdatedState(onFocus)
    val latestOnToggleMaximize by androidx.compose.runtime.rememberUpdatedState(onToggleMaximize)
    val latestOnDragDeltaDp by androidx.compose.runtime.rememberUpdatedState(onDragDeltaDp)
    val latestOnDragEnd by androidx.compose.runtime.rememberUpdatedState(onDragEnd)

    Surface(
        modifier = modifier
            .fillMaxSize()
            .clip(frameShape)
            .border(borderWidth, borderColor, frameShape)
            .pointerInput(window.id, isFocused) {
                if (!isFocused) {
                    awaitPointerEventScope {
                        while (true) {
                            val ev = awaitPointerEvent(androidx.compose.ui.input.pointer.PointerEventPass.Initial)
                            if (ev.changes.any { it.pressed }) {
                                latestOnFocus()
                            }
                        }
                    }
                }
            },
        shape = frameShape,
        color = MaterialTheme.colorScheme.background,
        shadowElevation = when {
            isMaximized -> 2.dp
            isFocused -> 18.dp
            else -> 6.dp
        }
    ) {
        Box(modifier = Modifier.fillMaxSize()) {
            Column(modifier = Modifier.fillMaxSize()) {
                // Wallpaper-synced Titlebar: double-tap toggles Maximize/Restore; drag moves/restores on all screens
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(42.dp)
                        .background(
                            if (isFocused) yaru.windowHeader
                            else yaru.windowHeader.copy(alpha = 0.88f)
                        )
                        .pointerInput(window.id) {
                            detectTapGestures(
                                onTap = { latestOnFocus() },
                                onDoubleTap = {
                                    latestOnFocus()
                                    latestOnToggleMaximize()
                                }
                            )
                        }
                        .pointerInput(window.id) {
                            detectDragGestures(
                                onDragStart = { latestOnFocus() },
                                onDragEnd = { latestOnDragEnd() },
                                onDragCancel = { latestOnDragEnd() },
                                onDrag = { change, dragAmount ->
                                    change.consume()
                                    with(density) {
                                        latestOnDragDeltaDp(
                                            dragAmount.x.toDp().value,
                                            dragAmount.y.toDp().value
                                        )
                                    }
                                }
                            )
                        }
                        .padding(start = 10.dp, end = 4.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier.weight(1f)
                    ) {
                        Icon(
                            imageVector = iconForApp(window.appId),
                            contentDescription = null,
                            tint = if (isFocused) accent else onHeader.copy(alpha = 0.72f),
                            modifier = Modifier.size(18.dp)
                        )
                        Spacer(Modifier.width(8.dp))
                        Text(
                            text = window.title,
                            color = if (isFocused) onHeader else onHeader.copy(alpha = 0.75f),
                            fontSize = 13.sp,
                            fontWeight = FontWeight.SemiBold,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        val badgeLabel = when {
                            window.windowMode == WindowMode.SNAP_LEFT -> "LEFT"
                            window.windowMode == WindowMode.SNAP_RIGHT -> "RIGHT"
                            isFloating -> "FLOAT"
                            else -> null
                        }
                        if (badgeLabel != null) {
                            Spacer(Modifier.width(6.dp))
                            Text(
                                text = badgeLabel,
                                color = accent,
                                fontSize = 9.sp,
                                fontWeight = FontWeight.Bold,
                                modifier = Modifier
                                    .clip(RoundedCornerShape(4.dp))
                                    .background(accent.copy(alpha = 0.16f))
                                    .padding(horizontal = 5.dp, vertical = 1.dp)
                            )
                        }
                    }

                    // Window Controls with accessible touch targets: Snap (wide), Minimize (—), Maximize/Restore (□/❐), Close (×)
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(2.dp)
                    ) {
                        if (isWideScreen) {
                            WindowControlButton(
                                bg = if (isSplitActive) accent.copy(alpha = 0.30f) else onHeader.copy(alpha = 0.12f),
                                iconColor = if (isSplitActive) accent else onHeader,
                                icon = Icons.Rounded.Splitscreen,
                                contentDescription = "Snap Half-Screen",
                                testTag = "window_split_${window.appId.name.lowercase()}",
                                onClick = onToggleSplit
                            )
                        }

                        WindowControlButton(
                            bg = onHeader.copy(alpha = 0.12f),
                            iconColor = onHeader,
                            icon = Icons.Rounded.Remove,
                            contentDescription = "Minimize Window",
                            testTag = "window_min_${window.appId.name.lowercase()}",
                            onClick = onMinimize
                        )

                        Box {
                            WindowControlButton(
                                bg = if (isMaximized) accent.copy(alpha = 0.24f) else onHeader.copy(alpha = 0.14f),
                                iconColor = if (isMaximized) accent else onHeader,
                                icon = if (isMaximized) Icons.Rounded.FilterNone else Icons.Rounded.CropSquare,
                                contentDescription = if (isMaximized) "Restore Floating Window" else "Maximize Window",
                                testTag = "window_max_${window.appId.name.lowercase()}",
                                onClick = onToggleMaximize,
                                onLongClick = { showSnapMenu = true }
                            )
                            DropdownMenu(
                                expanded = showSnapMenu,
                                onDismissRequest = { showSnapMenu = false }
                            ) {
                                DropdownMenuItem(
                                    text = { Text("Maximize (Full Workspace)") },
                                    leadingIcon = { Icon(Icons.Rounded.CropSquare, contentDescription = null) },
                                    onClick = {
                                        showSnapMenu = false
                                        onSnapMode(WindowMode.MAXIMIZED)
                                    }
                                )
                                DropdownMenuItem(
                                    text = { Text("Restore Floating Window") },
                                    leadingIcon = { Icon(Icons.Rounded.FilterNone, contentDescription = null) },
                                    onClick = {
                                        showSnapMenu = false
                                        if (isMaximized) onToggleMaximize()
                                        else onSnapMode(WindowMode.FLOATING)
                                    }
                                )
                                if (isWideScreen) {
                                    DropdownMenuItem(
                                        text = { Text("Snap Left (50%)") },
                                        leadingIcon = { Icon(Icons.Rounded.Splitscreen, contentDescription = null) },
                                        onClick = {
                                            showSnapMenu = false
                                            onSnapMode(WindowMode.SNAP_LEFT)
                                        }
                                    )
                                    DropdownMenuItem(
                                        text = { Text("Snap Right (50%)") },
                                        leadingIcon = { Icon(Icons.Rounded.Splitscreen, contentDescription = null) },
                                        onClick = {
                                            showSnapMenu = false
                                            onSnapMode(WindowMode.SNAP_RIGHT)
                                        }
                                    )
                                }
                                DropdownMenuItem(
                                    text = { Text("Minimize to Taskbar") },
                                    leadingIcon = { Icon(Icons.Rounded.Remove, contentDescription = null) },
                                    onClick = {
                                        showSnapMenu = false
                                        onMinimize()
                                    }
                                )
                            }
                        }

                        WindowControlButton(
                            bg = accent,
                            iconColor = onAccent,
                            icon = Icons.Rounded.Close,
                            contentDescription = "Close Window",
                            testTag = "window_close_${window.appId.name.lowercase()}",
                            onClick = onClose
                        )
                    }
                }

                // App Viewport
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .weight(1f)
                ) {
                    content()
                }
            }

            // Freeform Bottom-Right Resize Corner Handle (available whenever window is Floating on ANY screen)
            if (isFloating) {
                Box(
                    modifier = Modifier
                        .align(Alignment.BottomEnd)
                        .minimumInteractiveComponentSize()
                        .size(34.dp)
                        .clip(RoundedCornerShape(topStart = 10.dp))
                        .background(yaru.windowHeader.copy(alpha = 0.92f))
                        .border(1.dp, accent.copy(alpha = 0.45f), RoundedCornerShape(topStart = 10.dp))
                        .pointerInput(window.id) {
                            detectDragGestures(
                                onDragStart = { onFocus() },
                                onDragEnd = { onResizeEnd() },
                                onDragCancel = { onResizeEnd() },
                                onDrag = { change, dragAmount ->
                                    change.consume()
                                    with(density) {
                                        onResizeDeltaDp(
                                            dragAmount.x.toDp().value,
                                            dragAmount.y.toDp().value
                                        )
                                    }
                                }
                            )
                        }
                        .testTag("window_resize_${window.appId.name.lowercase()}"),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        imageVector = Icons.Rounded.OpenInFull,
                        contentDescription = "Resize Window",
                        tint = accent,
                        modifier = Modifier.size(16.dp)
                    )
                }
            }
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun WindowControlButton(
    bg: Color,
    iconColor: Color,
    icon: ImageVector,
    contentDescription: String,
    testTag: String,
    onClick: () -> Unit,
    onLongClick: (() -> Unit)? = null
) {
    Box(
        modifier = Modifier
            .minimumInteractiveComponentSize()
            .size(36.dp)
            .clip(CircleShape)
            .combinedClickable(
                onClick = onClick,
                onLongClick = onLongClick
            )
            .testTag(testTag),
        contentAlignment = Alignment.Center
    ) {
        Box(
            modifier = Modifier
                .size(28.dp)
                .clip(CircleShape)
                .background(bg),
            contentAlignment = Alignment.Center
        ) {
            Icon(
                imageVector = icon,
                contentDescription = contentDescription,
                tint = iconColor,
                modifier = Modifier.size(15.dp)
            )
        }
    }
}
