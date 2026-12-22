package com.example.desktop

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.floatPreferencesKey
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.longPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import com.example.ui.theme.UbuntuWallpaper
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map

private val Context.desktopDataStore: DataStore<Preferences> by preferencesDataStore(
    name = "linuxdesk_settings"
)

class DesktopSettingsStore(private val context: Context) {

    private companion object {
        const val CURRENT_THEME_SCHEMA_VERSION = 4
    }

    private object Keys {
        val THEME_SCHEMA_VERSION = intPreferencesKey("theme_schema_version")
        val WALLPAPER_ID = stringPreferencesKey("wallpaper_id")
        val CUSTOM_WALLPAPER = stringPreferencesKey("custom_wallpaper_uri")
        val WALLPAPER_COLOR_SYNC = booleanPreferencesKey("wallpaper_color_sync")
        val CUSTOM_ACCENT_ARGB = longPreferencesKey("custom_accent_argb")
        val CUSTOM_SURFACE_ARGB = longPreferencesKey("custom_surface_argb")
        val DARK_GTK = booleanPreferencesKey("dark_gtk_theme")
        val UI_SCALE = stringPreferencesKey("ui_scale")
        val EXTRA_KEYS = booleanPreferencesKey("show_extra_keys")
        val TERMINAL_FONT = intPreferencesKey("terminal_font_size")
        val DOCK_OPACITY = floatPreferencesKey("dock_opacity")
        val BRIGHTNESS = floatPreferencesKey("brightness")
        val USE_SYSTEM_BRIGHTNESS = booleanPreferencesKey("use_system_brightness")
        val ORIENTATION = stringPreferencesKey("orientation_pref")
        val SPLIT_SCREEN = booleanPreferencesKey("split_screen_enabled")
        val X11_BRIDGE = booleanPreferencesKey("x11_bridge_enabled")
        val AUDIO_BRIDGE = booleanPreferencesKey("audio_bridge_enabled")
        val CLOCK_24H = booleanPreferencesKey("use_24h_clock")
        val EXTRA_KEYS_CSV = stringPreferencesKey("extra_keys_csv")
        val KEEP_ALIVE_DISMISSED = booleanPreferencesKey("keep_alive_wizard_dismissed")
        val DISTRO_CATALOG_URL = stringPreferencesKey("distro_catalog_url")
        val SAF_SHARED_TREE_URI = stringPreferencesKey("saf_shared_tree_uri")
        val DO_NOT_DISTURB = booleanPreferencesKey("do_not_disturb")
    }

    val settingsFlow: Flow<DesktopSettings> = context.desktopDataStore.data.map { prefs ->
        fromPrefs(prefs)
    }

    private fun fromPrefs(prefs: Preferences): DesktopSettings {
        val schemaVersion = prefs[Keys.THEME_SCHEMA_VERSION] ?: 1
        val needsWallpaperMigration = schemaVersion < 2
        val needsClock24Migration = schemaVersion < 3
        val needsTransparentTaskbarMigration = schemaVersion < CURRENT_THEME_SCHEMA_VERSION

        return DesktopSettings(
            wallpaperId = if (needsWallpaperMigration) {
                UbuntuWallpaper.MIDNIGHT_DRAGON.id
            } else {
                prefs[Keys.WALLPAPER_ID] ?: UbuntuWallpaper.MIDNIGHT_DRAGON.id
            },
            customWallpaperUri = if (needsWallpaperMigration) null else prefs[Keys.CUSTOM_WALLPAPER]?.takeIf { it.isNotBlank() },
            wallpaperColorSync = prefs[Keys.WALLPAPER_COLOR_SYNC] ?: true,
            customAccentArgb = if (needsWallpaperMigration) null else prefs[Keys.CUSTOM_ACCENT_ARGB],
            customSurfaceArgb = if (needsWallpaperMigration) null else prefs[Keys.CUSTOM_SURFACE_ARGB],
            isDarkGtkTheme = prefs[Keys.DARK_GTK] ?: true,
            uiScale = UiDensityScale.fromName(prefs[Keys.UI_SCALE] ?: UiDensityScale.NORMAL.name),
            showExtraKeysBar = prefs[Keys.EXTRA_KEYS] ?: true,
            terminalFontSizeSp = prefs[Keys.TERMINAL_FONT] ?: 13,
            dockOpacity = if (needsTransparentTaskbarMigration) 0.0f else (prefs[Keys.DOCK_OPACITY] ?: 0.0f).coerceIn(0.0f, 0.96f),
            brightness = prefs[Keys.BRIGHTNESS] ?: 0.88f,
            useSystemBrightness = prefs[Keys.USE_SYSTEM_BRIGHTNESS] ?: true,
            orientationPref = OrientationPreference.fromName(
                prefs[Keys.ORIENTATION] ?: OrientationPreference.AUTO.name
            ),
            splitScreenEnabled = prefs[Keys.SPLIT_SCREEN] ?: false,
            x11BridgeEnabled = prefs[Keys.X11_BRIDGE] ?: false,
            audioBridgeEnabled = prefs[Keys.AUDIO_BRIDGE] ?: true,
            use24HourClock = if (needsClock24Migration) true else (prefs[Keys.CLOCK_24H] ?: true),
            extraKeysCsv = prefs[Keys.EXTRA_KEYS_CSV]?.takeIf { it.isNotBlank() }
                ?: com.example.ui.apps.TerminalExtraKey.DEFAULT_CSV,
            keepAliveWizardDismissed = prefs[Keys.KEEP_ALIVE_DISMISSED] ?: false,
            distroCatalogUrl = prefs[Keys.DISTRO_CATALOG_URL].orEmpty(),
            safSharedTreeUri = prefs[Keys.SAF_SHARED_TREE_URI].orEmpty(),
            doNotDisturb = prefs[Keys.DO_NOT_DISTURB] ?: false
        )
    }

    suspend fun update(transform: (DesktopSettings) -> DesktopSettings) {
        context.desktopDataStore.edit { prefs ->
            val next = transform(fromPrefs(prefs))
            prefs[Keys.THEME_SCHEMA_VERSION] = CURRENT_THEME_SCHEMA_VERSION
            prefs[Keys.WALLPAPER_ID] = next.wallpaperId
            prefs[Keys.CUSTOM_WALLPAPER] = next.customWallpaperUri.orEmpty()
            prefs[Keys.WALLPAPER_COLOR_SYNC] = next.wallpaperColorSync
            if (next.customAccentArgb != null) {
                prefs[Keys.CUSTOM_ACCENT_ARGB] = next.customAccentArgb
            } else {
                prefs.remove(Keys.CUSTOM_ACCENT_ARGB)
            }
            if (next.customSurfaceArgb != null) {
                prefs[Keys.CUSTOM_SURFACE_ARGB] = next.customSurfaceArgb
            } else {
                prefs.remove(Keys.CUSTOM_SURFACE_ARGB)
            }
            prefs[Keys.DARK_GTK] = next.isDarkGtkTheme
            prefs[Keys.UI_SCALE] = next.uiScale.name
            prefs[Keys.EXTRA_KEYS] = next.showExtraKeysBar
            prefs[Keys.TERMINAL_FONT] = next.terminalFontSizeSp.coerceIn(10, 20)
            prefs[Keys.DOCK_OPACITY] = next.dockOpacity.coerceIn(0.0f, 0.96f)
            prefs[Keys.BRIGHTNESS] = next.brightness.coerceIn(0.05f, 1.0f)
            prefs[Keys.USE_SYSTEM_BRIGHTNESS] = next.useSystemBrightness
            prefs[Keys.ORIENTATION] = next.orientationPref.name
            prefs[Keys.SPLIT_SCREEN] = next.splitScreenEnabled
            prefs[Keys.X11_BRIDGE] = next.x11BridgeEnabled
            prefs[Keys.AUDIO_BRIDGE] = next.audioBridgeEnabled
            prefs[Keys.CLOCK_24H] = next.use24HourClock
            prefs[Keys.EXTRA_KEYS_CSV] = next.extraKeysCsv
            prefs[Keys.KEEP_ALIVE_DISMISSED] = next.keepAliveWizardDismissed
            prefs[Keys.DISTRO_CATALOG_URL] = next.distroCatalogUrl.trim()
            prefs[Keys.SAF_SHARED_TREE_URI] = next.safSharedTreeUri.trim()
            prefs[Keys.DO_NOT_DISTURB] = next.doNotDisturb
        }
    }
}
