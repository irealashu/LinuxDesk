package com.example.ui.theme

import androidx.compose.material3.ColorScheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.remember
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance

@Immutable
data class YaruDesktopColors(
    val windowHeader: Color,
    val windowBorder: Color,
    val sidebarBg: Color,
    val dockBg: Color,
    val dockBorder: Color,
    val topPanelBg: Color,
    val topPanelActivePill: Color,
    val accent: Color,
    val success: Color,
    val warning: Color
)

val LocalYaruColors = staticCompositionLocalOf {
    YaruDesktopColors(
        windowHeader = MidnightSurfaceCard,
        windowBorder = MidnightBorder,
        sidebarBg = MidnightSurfaceBg,
        dockBg = Color.Transparent,
        dockBorder = Color.Transparent,
        topPanelBg = MidnightTaskbarBg,
        topPanelActivePill = MidnightSurfaceVariant,
        accent = MidnightAccentBlue,
        success = Color(0xFF4CAF50),
        warning = Color(0xFFFFB74D)
    )
}

private val NeutralDarkColorScheme = darkColorScheme(
    primary = MidnightAccentBlue,
    onPrimary = Color(0xFF06101B),
    primaryContainer = Color(0xFF1A314A),
    onPrimaryContainer = MidnightAccentIce,
    secondary = Color(0xFF94A3B8),
    onSecondary = Color(0xFF0B121B),
    secondaryContainer = Color(0xFF1E2D3D),
    onSecondaryContainer = Color(0xFFE2ECF6),
    tertiary = Color(0xFF38BDF8),
    onTertiary = Color(0xFF041A26),
    background = MidnightSurfaceBg,
    onBackground = Color(0xFFF1F5F9),
    surface = MidnightSurfaceCard,
    onSurface = Color(0xFFF1F5F9),
    surfaceVariant = MidnightSurfaceVariant,
    onSurfaceVariant = Color(0xFF9FB2C6),
    outline = MidnightBorder,
    error = Color(0xFFEF5350),
    onError = Color.White
)

private val NeutralLightColorScheme = lightColorScheme(
    primary = Color(0xFF2B6CB0),
    onPrimary = Color.White,
    primaryContainer = Color(0xFFD9E9FA),
    onPrimaryContainer = Color(0xFF092540),
    secondary = Color(0xFF52667A),
    onSecondary = Color.White,
    secondaryContainer = Color(0xFFE1E9F2),
    onSecondaryContainer = Color(0xFF172736),
    tertiary = Color(0xFF006A6A),
    onTertiary = Color.White,
    background = YaruLightBg,
    onBackground = YaruLightTextPrimary,
    surface = YaruLightSurface,
    onSurface = YaruLightTextPrimary,
    surfaceVariant = YaruLightSurfaceVariant,
    onSurfaceVariant = YaruLightTextSecondary,
    outline = YaruLightBorder,
    error = Color(0xFFC62828),
    onError = Color.White
)

private fun buildSyncedDarkColorScheme(
    accent: Color,
    surfaceSeed: Color
): ColorScheme {
    val bg = Color(0xFF0B0E12).blendWith(surfaceSeed, 0.42f)
    val surface = Color(0xFF13171D).blendWith(surfaceSeed, 0.36f)
    val surfaceVariant = Color(0xFF1C222B).blendWith(surfaceSeed, 0.32f).blendWith(accent, 0.08f)
    val outline = Color(0xFF2E3540).blendWith(accent, 0.24f)
    val primaryContainer = bg.blendWith(accent, 0.28f)
    val onPrimaryContainer = Color.White.blendWith(accent, 0.22f)
    val secondary = accent.shiftHue(26f, satScale = 0.65f, valScale = 0.85f)
    val secondaryContainer = surface.blendWith(secondary, 0.24f)
    val tertiary = accent.shiftHue(-34f, satScale = 0.78f, valScale = 0.90f)

    return darkColorScheme(
        primary = accent,
        onPrimary = accent.contrastingOnColor(),
        primaryContainer = primaryContainer,
        onPrimaryContainer = onPrimaryContainer,
        secondary = secondary,
        onSecondary = secondary.contrastingOnColor(),
        secondaryContainer = secondaryContainer,
        onSecondaryContainer = Color(0xFFEAF0F7),
        tertiary = tertiary,
        onTertiary = tertiary.contrastingOnColor(),
        background = bg,
        onBackground = Color(0xFFF3F6FA),
        surface = surface,
        onSurface = Color(0xFFF3F6FA),
        surfaceVariant = surfaceVariant,
        onSurfaceVariant = Color(0xFFB4C0CE).blendWith(accent, 0.08f),
        outline = outline,
        error = Color(0xFFEF5350),
        onError = Color.White
    )
}

private fun buildSyncedLightColorScheme(
    accent: Color,
    surfaceSeed: Color
): ColorScheme {
    // Deepen bright wallpaper accents enough for crisp WCAG readability on light surfaces
    var lightPrimary = accent.blendWith(Color(0xFF141920), 0.20f)
    if (lightPrimary.luminance() > 0.34f) {
        lightPrimary = lightPrimary.blendWith(Color(0xFF0E141B), 0.30f)
    }
    val bg = Color(0xFFF6F7F9).blendWith(accent, 0.045f)
    val surface = Color(0xFFFFFFFF).blendWith(accent, 0.025f)
    val surfaceVariant = Color(0xFFECEFF3).blendWith(accent, 0.08f)
    val outline = Color(0xFFD0D6DE).blendWith(accent, 0.18f)
    val primaryContainer = Color.White.blendWith(accent, 0.22f)
    val onPrimaryContainer = Color(0xFF0E141C).blendWith(surfaceSeed, 0.25f)
    val secondary = lightPrimary.shiftHue(24f, satScale = 0.65f, valScale = 0.75f)
    val tertiary = lightPrimary.shiftHue(-32f, satScale = 0.75f, valScale = 0.78f)

    return lightColorScheme(
        primary = lightPrimary,
        onPrimary = lightPrimary.contrastingOnColor(),
        primaryContainer = primaryContainer,
        onPrimaryContainer = onPrimaryContainer,
        secondary = secondary,
        onSecondary = secondary.contrastingOnColor(),
        secondaryContainer = Color.White.blendWith(secondary, 0.18f),
        onSecondaryContainer = Color(0xFF141B24),
        tertiary = tertiary,
        onTertiary = tertiary.contrastingOnColor(),
        background = bg,
        onBackground = Color(0xFF161B22),
        surface = surface,
        onSurface = Color(0xFF161B22),
        surfaceVariant = surfaceVariant,
        onSurfaceVariant = Color(0xFF4F5B69),
        outline = outline,
        error = Color(0xFFC62828),
        onError = Color.White
    )
}

@Composable
fun LinuxDeskTheme(
    darkTheme: Boolean = true,
    dockOpacity: Float = 0.0f,
    wallpaper: UbuntuWallpaper = UbuntuWallpaper.MIDNIGHT_DRAGON,
    wallpaperColorSync: Boolean = true,
    customAccentArgb: Long? = null,
    customSurfaceArgb: Long? = null,
    content: @Composable () -> Unit
) {
    val isMidnightDragon = wallpaper == UbuntuWallpaper.MIDNIGHT_DRAGON && customAccentArgb == null
    val syncedAccent = remember(wallpaper, wallpaperColorSync, customAccentArgb) {
        when {
            !wallpaperColorSync -> MidnightAccentBlue
            customAccentArgb != null -> Color(customAccentArgb.toInt())
            else -> wallpaper.accentGlow
        }
    }
    val syncedSurfaceSeed = remember(wallpaper, wallpaperColorSync, customSurfaceArgb) {
        when {
            !wallpaperColorSync -> MidnightSurfaceBg
            customSurfaceArgb != null -> Color(customSurfaceArgb.toInt())
            else -> wallpaper.dockBaseColor
        }
    }

    val colorScheme = remember(darkTheme, wallpaperColorSync, syncedAccent, syncedSurfaceSeed) {
        when {
            !wallpaperColorSync && darkTheme -> NeutralDarkColorScheme
            !wallpaperColorSync && !darkTheme -> NeutralLightColorScheme
            darkTheme -> buildSyncedDarkColorScheme(syncedAccent, syncedSurfaceSeed)
            else -> buildSyncedLightColorScheme(syncedAccent, syncedSurfaceSeed)
        }
    }

    val typography = if (isMidnightDragon) MidnightDragonTypography else LinuxDeskTypography

    val yaruColors = remember(darkTheme, dockOpacity, wallpaperColorSync, syncedAccent, syncedSurfaceSeed) {
        val alphaClamped = dockOpacity.coerceIn(0.0f, 0.96f)
        val isFullyTransparent = alphaClamped <= 0.01f
        if (darkTheme) {
            val header = Color(0xFF10151C).blendWith(syncedSurfaceSeed, 0.52f).blendWith(syncedAccent, 0.06f)
            val border = Color(0xFF28323E).blendWith(syncedAccent, 0.25f)
            val sidebar = Color(0xFF0C1016).blendWith(syncedSurfaceSeed, 0.55f)
            val dockBase = Color(0xFF0B0F15).blendWith(syncedSurfaceSeed, 0.62f)
            YaruDesktopColors(
                windowHeader = header,
                windowBorder = border,
                sidebarBg = sidebar,
                dockBg = if (isFullyTransparent) Color.Transparent else dockBase.copy(alpha = alphaClamped),
                dockBorder = if (isFullyTransparent) Color.Transparent else syncedAccent.copy(alpha = (0.28f * alphaClamped).coerceIn(0.06f, 0.28f)),
                topPanelBg = dockBase.copy(alpha = 0.92f),
                topPanelActivePill = header.blendWith(syncedAccent, 0.22f),
                accent = syncedAccent,
                success = Color(0xFF4ADE80),
                warning = Color(0xFFFBBF24)
            )
        } else {
            val lightHeader = Color(0xFFE9EEF4).blendWith(syncedAccent, 0.12f)
            val lightBorder = Color(0xFFD0D7DF).blendWith(syncedAccent, 0.22f)
            val lightSidebar = Color(0xFFF0F3F6).blendWith(syncedAccent, 0.07f)
            val dockBase = Color(0xFF0E141C).blendWith(syncedSurfaceSeed, 0.58f)
            YaruDesktopColors(
                windowHeader = lightHeader,
                windowBorder = lightBorder,
                sidebarBg = lightSidebar,
                dockBg = if (isFullyTransparent) Color.Transparent else dockBase.copy(alpha = alphaClamped),
                dockBorder = if (isFullyTransparent) Color.Transparent else syncedAccent.copy(alpha = (0.30f * alphaClamped).coerceIn(0.06f, 0.30f)),
                topPanelBg = dockBase.copy(alpha = 0.92f),
                topPanelActivePill = lightHeader.blendWith(syncedAccent, 0.20f),
                accent = colorScheme.primary,
                success = Color(0xFF2E7D32),
                warning = Color(0xFFE65100)
            )
        }
    }

    CompositionLocalProvider(LocalYaruColors provides yaruColors) {
        MaterialTheme(
            colorScheme = colorScheme,
            typography = typography,
            content = content
        )
    }
}
