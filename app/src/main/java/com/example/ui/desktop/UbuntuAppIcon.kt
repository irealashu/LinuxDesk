package com.example.ui.desktop

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Brush
import androidx.compose.material.icons.rounded.Calculate
import androidx.compose.material.icons.rounded.CalendarMonth
import androidx.compose.material.icons.rounded.Code
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.DesktopWindows
import androidx.compose.material.icons.rounded.EditNote
import androidx.compose.material.icons.rounded.Folder
import androidx.compose.material.icons.rounded.Hub
import androidx.compose.material.icons.rounded.MonitorHeart
import androidx.compose.material.icons.rounded.MusicNote
import androidx.compose.material.icons.rounded.PhotoLibrary
import androidx.compose.material.icons.rounded.Public
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material.icons.rounded.ShoppingBag
import androidx.compose.material.icons.rounded.TableChart
import androidx.compose.material.icons.rounded.Terminal
import androidx.compose.material3.Icon
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.example.desktop.LinuxAppId
import com.example.ui.theme.DockTrashColor
import com.example.ui.theme.UbuntuDashButtonBg
import com.example.ui.theme.UbuntuOrange
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin

fun iconForApp(appId: LinuxAppId): ImageVector = when (appId) {
    LinuxAppId.FILES -> Icons.Rounded.Folder
    LinuxAppId.TERMINAL -> Icons.Rounded.Terminal
    LinuxAppId.BROWSER -> Icons.Rounded.Public
    LinuxAppId.EDITOR -> Icons.Rounded.Code
    LinuxAppId.SOFTWARE_CENTER -> Icons.Rounded.ShoppingBag
    LinuxAppId.SYSTEM_MONITOR -> Icons.Rounded.MonitorHeart
    LinuxAppId.SETTINGS -> Icons.Rounded.Settings
    LinuxAppId.X11_DISPLAY -> Icons.Rounded.DesktopWindows
    LinuxAppId.CALCULATOR -> Icons.Rounded.Calculate
    LinuxAppId.IMAGE_VIEWER -> Icons.Rounded.PhotoLibrary
    LinuxAppId.NOTES -> Icons.Rounded.EditNote
    LinuxAppId.CALENDAR -> Icons.Rounded.CalendarMonth
    LinuxAppId.SPREADSHEET -> Icons.Rounded.TableChart
    LinuxAppId.MEDIA_PLAYER -> Icons.Rounded.MusicNote
    LinuxAppId.PAINT -> Icons.Rounded.Brush
    LinuxAppId.NETWORK_TOOLS -> Icons.Rounded.Hub
}

/**
 * 42dp squircle dock icon (10dp corner radius) or 54dp desktop squircle (12dp corner radius).
 */
@Composable
fun UbuntuAppBadge(
    appId: LinuxAppId,
    size: Dp = 42.dp,
    cornerRadius: Dp = 10.dp,
    modifier: Modifier = Modifier
) {
    val shape = RoundedCornerShape(cornerRadius)
    val gradient = Brush.linearGradient(
        colors = listOf(
            appId.badgeColor,
            appId.badgeColor.copy(
                red = (appId.badgeColor.red * 0.78f).coerceIn(0f, 1f),
                green = (appId.badgeColor.green * 0.78f).coerceIn(0f, 1f),
                blue = (appId.badgeColor.blue * 0.78f).coerceIn(0f, 1f)
            )
        )
    )
    Box(
        modifier = modifier
            .size(size)
            .clip(shape)
            .background(gradient)
            .border(0.75.dp, Color.White.copy(alpha = 0.16f), shape),
        contentAlignment = Alignment.Center
    ) {
        Icon(
            imageVector = iconForApp(appId),
            contentDescription = appId.displayName,
            tint = Color.White,
            modifier = Modifier.size(size * 0.56f)
        )
    }
}

/**
 * Top Dock Activities / App Launcher emblem: white Ubuntu ring glyph inside #FFFFFF @ 14% rounded square.
 */
@Composable
fun UbuntuDashEmblem(
    size: Dp = 42.dp,
    active: Boolean = false,
    modifier: Modifier = Modifier
) {
    val shape = RoundedCornerShape(10.dp)
    Box(
        modifier = modifier
            .size(size)
            .clip(shape)
            .background(if (active) UbuntuOrange else UbuntuDashButtonBg)
            .border(0.85.dp, Color.White.copy(alpha = if (active) 0.45f else 0.18f), shape),
        contentAlignment = Alignment.Center
    ) {
        Canvas(modifier = Modifier.size(size * 0.60f)) {
            val center = Offset(this.size.width / 2f, this.size.height / 2f)
            val ringRadius = this.size.minDimension * 0.34f
            drawCircle(
                color = Color.White,
                radius = ringRadius,
                center = center,
                style = Stroke(width = this.size.minDimension * 0.11f)
            )
            val angles = listOf(0.0, 120.0, 240.0)
            val nodeRadius = this.size.minDimension * 0.12f
            angles.forEach { deg ->
                val rad = deg * PI / 180.0
                val nx = center.x + (ringRadius * cos(rad)).toFloat()
                val ny = center.y + (ringRadius * sin(rad)).toFloat()
                drawCircle(
                    color = if (active) UbuntuOrange else Color(0xFF240B1C),
                    radius = nodeRadius * 1.38f,
                    center = Offset(nx, ny)
                )
                drawCircle(
                    color = Color.White,
                    radius = nodeRadius,
                    center = Offset(nx, ny)
                )
            }
        }
    }
}

/**
 * Bottom Dock Trash squircle (#455A64 slate tile, 42dp, 10dp corner radius, white trash bin icon).
 */
@Composable
fun UbuntuTrashBadge(
    size: Dp = 42.dp,
    hasItems: Boolean,
    modifier: Modifier = Modifier
) {
    val shape = RoundedCornerShape(10.dp)
    Box(
        modifier = modifier
            .size(size)
            .clip(shape)
            .background(
                Brush.linearGradient(
                    listOf(
                        DockTrashColor,
                        Color(0xFF33444D)
                    )
                )
            )
            .border(0.75.dp, Color.White.copy(alpha = 0.18f), shape),
        contentAlignment = Alignment.Center
    ) {
        Icon(
            imageVector = Icons.Rounded.DeleteOutline,
            contentDescription = "Trash",
            tint = if (hasItems) Color(0xFFFFCCBC) else Color.White,
            modifier = Modifier.size(size * 0.56f)
        )
    }
}
