package com.example.ui.theme

import androidx.compose.ui.graphics.Color

// Midnight Dragon (Default Theme — exact matte smoky slate-blue spotlight & white dragon HUD)
val MidnightSpotlightCenter = Color(0xFF334555)
val MidnightSlateMid = Color(0xFF21303E)
val MidnightObsidianEdge = Color(0xFF070C12)
val MidnightAccentBlue = Color(0xFF7CA7CC)
val MidnightAccentIce = Color(0xFFDCE6F0)
val MidnightSurfaceBg = Color(0xFF0C131B)
val MidnightSurfaceCard = Color(0xFF131D28)
val MidnightSurfaceVariant = Color(0xFF1B2836)
val MidnightBorder = Color(0xFF2A3B4C)
val MidnightTaskbarBg = Color(0xE80C131B)

// Canonical Ubuntu Yaru & LinuxCore OS Palette (available as selectable theme preset)
val UbuntuOrange = Color(0xFFE95420)
val UbuntuOrangeDark = Color(0xFFC73E11)
val UbuntuOrangeLight = Color(0xFFFF7A45)
val UbuntuWarmCrimson = Color(0xFFA6264E)
val UbuntuWarmFlame = Color(0xFFDD4814)

val UbuntuAubergineDeep = Color(0xFF2C001E)
val UbuntuAubergineMid = Color(0xFF5E2750)
val UbuntuAubergineLight = Color(0xFF77216F)

// Shell Chrome Tokens
val TopPanelBg = Color(0xEB141214)
val TopPanelActivePillBg = Color(0xFF4E271A)
val TopPanelText = Color(0xFFF5F5F5)

val UbuntuDockBg = Color(0xD9240B1C)
val UbuntuDockBorder = Color(0x14FFFFFF)
val UbuntuDashButtonBg = Color(0x24FFFFFF)
val UbuntuWindowTitleBarBg = Color(0xFF2B292B)

// Pinned App Squircle Colors
val DockFilesColor = Color(0xFFE95420)
val DockTerminalColor = Color(0xFF111111)
val DockBrowserColor = Color(0xFF1E88E5)
val DockCodeColor = Color(0xFF2E7D32)
val DockSoftwareColor = Color(0xFFD84315)
val DockMonitorColor = Color(0xFF00897B)
val DockSettingsColor = Color(0xFF455A64)
val DockTrashColor = Color(0xFF455A64)

// Yaru Dark Surfaces
val YaruDarkBg = Color(0xFF1A181A)
val YaruDarkSurface = Color(0xFF242224)
val YaruDarkSurfaceVariant = Color(0xFF302E30)
val YaruDarkHeader = UbuntuWindowTitleBarBg
val YaruDarkBorder = Color(0xFF3F3C3F)
val YaruDarkTextPrimary = Color(0xFFF2F2F2)
val YaruDarkTextSecondary = Color(0xFFB5B2B5)

// Yaru Light Surfaces
val YaruLightBg = Color(0xFFF6F6F6)
val YaruLightSurface = Color(0xFFFFFFFF)
val YaruLightSurfaceVariant = Color(0xFFEBEBEB)
val YaruLightHeader = Color(0xFFE8E8E8)
val YaruLightBorder = Color(0xFFD5D5D5)
val YaruLightTextPrimary = Color(0xFF222222)
val YaruLightTextSecondary = Color(0xFF5E5E5E)

// GNOME Terminal Truecolor Palette
val TerminalBg = Color(0xFF0D141D)
val TerminalHeaderBg = Color(0xFF090F17)
val TerminalText = Color(0xFFF2F6FA)
val TerminalGreen = Color(0xFF8AE234)
val TerminalBlue = Color(0xFF729FCF)
val TerminalCyan = Color(0xFF34E2E2)
val TerminalYellow = Color(0xFFFCE94F)
val TerminalRed = Color(0xFFEF2929)
val TerminalMagenta = Color(0xFFAD7FA8)
val TerminalDim = Color(0xFF8FA3B8)

/**
 * Built-in LinuxDesk Theme & Wallpaper Presets:
 * Midnight Dragon (Default), Ubuntu Yaru, Deep Aubergine Dark, Nordic Slate, Kali Dragon, Arch Minimal.
 */
enum class UbuntuWallpaper(
    val id: String,
    val displayName: String,
    val subtitle: String,
    val topRight: Color,
    val midTone: Color,
    val bottomLeft: Color,
    val accentGlow: Color,
    val dockBaseColor: Color
) {
    MIDNIGHT_DRAGON(
        id = "midnight_dragon",
        displayName = "Midnight Dragon",
        subtitle = "Obsidian Steel Vignette & Futuristic Dragon HUD",
        topRight = MidnightSpotlightCenter,
        midTone = MidnightSlateMid,
        bottomLeft = MidnightObsidianEdge,
        accentGlow = MidnightAccentBlue,
        dockBaseColor = MidnightSurfaceBg
    ),
    FOCAL_AUBERGINE(
        id = "ubuntu_yaru",
        displayName = "Ubuntu Yaru",
        subtitle = "Ubuntu Orange to Warm Crimson & Deep Aubergine",
        topRight = Color(0xFFE95420),
        midTone = Color(0xFFA6264E),
        bottomLeft = Color(0xFF2C001E),
        accentGlow = Color(0xFFE95420),
        dockBaseColor = Color(0xFF240B1C)
    ),
    DEEP_AUBERGINE_DARK(
        id = "deep_aubergine_dark",
        displayName = "Deep Aubergine Dark",
        subtitle = "Midnight Plum & Ember Glow",
        topRight = Color(0xFF6B1D57),
        midTone = Color(0xFF3A0E31),
        bottomLeft = Color(0xFF140412),
        accentGlow = Color(0xFFE95420),
        dockBaseColor = Color(0xFF1A0615)
    ),
    NORDIC_SLATE(
        id = "nordic_slate",
        displayName = "Nordic Slate",
        subtitle = "Arctic Frost & Polar Night",
        topRight = Color(0xFF4C566A),
        midTone = Color(0xFF3B4252),
        bottomLeft = Color(0xFF2E3440),
        accentGlow = Color(0xFF88C0D0),
        dockBaseColor = Color(0xFF1F242E)
    ),
    KALI_DRAGON(
        id = "kali_dragon",
        displayName = "Kali Dragon",
        subtitle = "Cyber Blue & Stealth Obsidian",
        topRight = Color(0xFF1D4ED8),
        midTone = Color(0xFF13294B),
        bottomLeft = Color(0xFF070D19),
        accentGlow = Color(0xFF38BDF8),
        dockBaseColor = Color(0xFF0B1426)
    ),
    ARCH_MINIMAL(
        id = "arch_minimal",
        displayName = "Arch Minimal",
        subtitle = "Crystal Azure & Graphite",
        topRight = Color(0xFF1793D1),
        midTone = Color(0xFF1B3A4B),
        bottomLeft = Color(0xFF101820),
        accentGlow = Color(0xFF1793D1),
        dockBaseColor = Color(0xFF121D26)
    );

    companion object {
        fun fromId(id: String): UbuntuWallpaper =
            entries.firstOrNull { it.id == id } ?: MIDNIGHT_DRAGON
    }
}
