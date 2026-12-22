package com.example.ui.desktop

import android.net.Uri
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.Spacer
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.layout.ContentScale
import coil.compose.AsyncImage
import com.example.ui.theme.MidnightObsidianEdge
import com.example.ui.theme.UbuntuWallpaper

/**
 * Dynamic Desktop Wallpaper Renderer:
 * - MIDNIGHT_DRAGON (Default): Exact matte smoky slate-blue radial spotlight (#334555 -> #283746 -> #1B2734 -> #070C12)
 *   layered with the pure matte white Kali-style minimalist dragon silhouette centered beneath the HUD clock.
 * - Other presets: Multi-stop diagonal mesh gradients with subtle animated translucent diagonal light bands.
 * - Custom user wallpaper URI: Full-bleed hardware-scaled Coil AsyncImage.
 */
@Composable
fun UbuntuWallpaperCanvas(
    wallpaper: UbuntuWallpaper,
    customWallpaperUri: String? = null,
    isPaused: Boolean = false,
    modifier: Modifier = Modifier
) {
    if (!customWallpaperUri.isNullOrBlank()) {
        Box(modifier = modifier.fillMaxSize()) {
            AsyncImage(
                model = Uri.parse(customWallpaperUri),
                contentDescription = "Custom Desktop Wallpaper",
                contentScale = ContentScale.Crop,
                modifier = Modifier.fillMaxSize()
            )
        }
        return
    }

    if (wallpaper == UbuntuWallpaper.MIDNIGHT_DRAGON) {
        Spacer(
            modifier = modifier
                .fillMaxSize()
                .drawWithCache {
                    val w = size.width
                    val h = size.height
                    val spotlightCenter = Offset(w * 0.50f, h * 0.44f)
                    val spotlightRadius = maxOf(w, h) * 0.78f
                    val spotlightBrush = Brush.radialGradient(
                        colorStops = arrayOf(
                            0.00f to Color(0xFF334555),
                            0.28f to Color(0xFF283746),
                            0.55f to Color(0xFF1A2633),
                            0.80f to Color(0xFF0E1620),
                            1.00f to Color(0xFF070C12)
                        ),
                        center = spotlightCenter,
                        radius = spotlightRadius
                    )
                    val liftCenter = Offset(w * 0.50f, h * 0.38f)
                    val liftRadius = maxOf(w, h) * 0.48f
                    val liftBrush = Brush.radialGradient(
                        colors = listOf(
                            Color(0xFF3E5264).copy(alpha = 0.22f),
                            Color.Transparent
                        ),
                        center = liftCenter,
                        radius = liftRadius
                    )
                    onDrawBehind {
                        drawRect(color = MidnightObsidianEdge)
                        drawRect(brush = spotlightBrush)
                        drawCircle(brush = liftBrush, radius = liftRadius, center = liftCenter)
                    }
                }
        )
        return
    }

    if (isPaused) {
        Spacer(
            modifier = modifier
                .fillMaxSize()
                .drawWithCache {
                    val staticBrush = Brush.linearGradient(
                        colorStops = arrayOf(
                            0.0f to wallpaper.topRight,
                            0.48f to wallpaper.midTone,
                            1.0f to wallpaper.bottomLeft
                        ),
                        start = Offset(size.width, 0f),
                        end = Offset(0f, size.height)
                    )
                    onDrawBehind { drawRect(brush = staticBrush) }
                }
        )
        return
    }

    val infiniteTransition = rememberInfiniteTransition(label = "desktop_wallpaper_shift")
    val drift by infiniteTransition.animateFloat(
        initialValue = 0f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 14000, easing = LinearEasing),
            repeatMode = RepeatMode.Reverse
        ),
        label = "light_band_drift"
    )
    val band1 = remember { Path() }
    val band2 = remember { Path() }
    val foldBottom = remember { Path() }

    Canvas(modifier = modifier.fillMaxSize()) {
        val w = size.width
        val h = size.height
        val shift = (drift - 0.5f) * 0.06f

        // Base multi-stop diagonal mesh gradient
        drawRect(
            brush = Brush.linearGradient(
                colorStops = arrayOf(
                    0.0f to wallpaper.topRight,
                    0.48f to wallpaper.midTone,
                    1.0f to wallpaper.bottomLeft
                ),
                start = Offset(w * (0.96f + shift), 0f),
                end = Offset(w * (0.04f - shift), h)
            )
        )

        // Subtle geometric diagonal light band 1
        band1.reset()
        band1.moveTo(w * (0.18f + shift), 0f)
        band1.lineTo(w, 0f)
        band1.lineTo(w, h * (0.52f + shift))
        band1.cubicTo(w * 0.68f, h * 0.36f, w * 0.38f, h * 0.22f, w * (0.18f + shift), 0f)
        band1.close()
        drawPath(
            path = band1,
            brush = Brush.linearGradient(
                colors = listOf(
                    Color.White.copy(alpha = 0.11f),
                    wallpaper.accentGlow.copy(alpha = 0.18f),
                    Color.Transparent
                ),
                start = Offset(w, 0f),
                end = Offset(w * 0.22f, h * 0.48f)
            )
        )

        // Geometric diagonal light band 2
        band2.reset()
        band2.moveTo(0f, h * (0.28f - shift))
        band2.lineTo(w, h * (0.64f + shift))
        band2.lineTo(w, h * (0.82f + shift))
        band2.lineTo(0f, h * (0.48f - shift))
        band2.close()
        drawPath(
            path = band2,
            brush = Brush.linearGradient(
                colors = listOf(
                    Color.Transparent,
                    Color.White.copy(alpha = 0.06f),
                    Color.Transparent
                ),
                start = Offset(0f, h * 0.3f),
                end = Offset(w, h * 0.78f)
            )
        )

        // Lower-left anchor fold
        foldBottom.reset()
        foldBottom.moveTo(0f, h * 0.56f)
        foldBottom.cubicTo(w * 0.36f, h * 0.68f, w * 0.66f, h * 0.80f, w, h * 0.90f)
        foldBottom.lineTo(w, h)
        foldBottom.lineTo(0f, h)
        foldBottom.close()
        drawPath(
            path = foldBottom,
            brush = Brush.linearGradient(
                colors = listOf(
                    wallpaper.bottomLeft.copy(alpha = 0.52f),
                    Color.Transparent
                ),
                start = Offset(0f, h),
                end = Offset(w * 0.85f, h * 0.62f)
            )
        )

        // Top-right radial halo
        drawCircle(
            brush = Brush.radialGradient(
                colors = listOf(
                    wallpaper.accentGlow.copy(alpha = 0.28f),
                    Color.Transparent
                ),
                center = Offset(w * (0.88f + shift), h * 0.14f),
                radius = maxOf(w, h) * 0.58f
            ),
            radius = maxOf(w, h) * 0.58f,
            center = Offset(w * (0.88f + shift), h * 0.14f)
        )
    }
}
