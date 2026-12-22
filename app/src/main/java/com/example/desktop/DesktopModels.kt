package com.example.desktop

import androidx.compose.ui.graphics.Color
import com.example.data.local.DesktopItemEntity
import com.example.data.local.LinuxInstanceEntity
import com.example.domain.model.LinuxBackendType
import com.example.domain.model.LinuxEngineCapabilities
import com.example.domain.model.WindowMode
import com.example.linux.LinuxFileEntry
import com.example.linux.LinuxFilesystem
import com.example.linux.NetworkPortRow
import com.example.linux.ProcessRow
import com.example.linux.StorageStats
import com.example.linux.SystemTelemetry
import com.example.linux.audio.AudioBridgeState
import com.example.linux.display.DisplayClientState
import com.example.linux.runtime.DistroCatalog
import com.example.linux.runtime.DoctorCheckItem
import com.example.service.GuardrailState
import com.example.service.LinuxServiceSnapshot
import com.example.ui.apps.TerminalExtraKey
import com.example.ui.theme.DockBrowserColor
import com.example.ui.theme.DockCodeColor
import com.example.ui.theme.DockFilesColor
import com.example.ui.theme.DockMonitorColor
import com.example.ui.theme.DockSettingsColor
import com.example.ui.theme.DockSoftwareColor
import com.example.ui.theme.DockTerminalColor
import com.example.ui.theme.UbuntuWallpaper

enum class LinuxAppId(
    val displayName: String,
    val category: String,
    val description: String,
    val badgeColor: Color,
    val pinnedToDock: Boolean
) {
    FILES(
        displayName = "Files",
        category = "System",
        description = "Browse and manage Linux rootfs files",
        badgeColor = DockFilesColor,
        pinnedToDock = true
    ),
    TERMINAL(
        displayName = "Terminal",
        category = "System",
        description = "Interactive PTY Linux shell (xterm-256color)",
        badgeColor = DockTerminalColor,
        pinnedToDock = true
    ),
    BROWSER(
        displayName = "Browser",
        category = "Internet",
        description = "Localhost dev & web browser with DevTools",
        badgeColor = DockBrowserColor,
        pinnedToDock = true
    ),
    EDITOR(
        displayName = "Code Editor",
        category = "Development",
        description = "Multi-tab code & Markdown editor",
        badgeColor = DockCodeColor,
        pinnedToDock = false
    ),
    SOFTWARE_CENTER(
        displayName = "Software",
        category = "System",
        description = "APT / Pacman / APK package manager",
        badgeColor = DockSoftwareColor,
        pinnedToDock = false
    ),
    SYSTEM_MONITOR(
        displayName = "System Monitor",
        category = "System",
        description = "Live /proc CPU, memory, ports & processes",
        badgeColor = DockMonitorColor,
        pinnedToDock = false
    ),
    SETTINGS(
        displayName = "Settings",
        category = "System",
        description = "Themes, display, Linux engine & diagnostics",
        badgeColor = DockSettingsColor,
        pinnedToDock = true
    ),
    X11_DISPLAY(
        displayName = "X11 Display",
        category = "System",
        description = "Hardware-accelerated X11/VNC desktop surface",
        badgeColor = Color(0xFF6A1B9A),
        pinnedToDock = false
    ),
    CALCULATOR(
        displayName = "Calculator",
        category = "Utilities",
        description = "Standard & scientific desktop calculator",
        badgeColor = Color(0xFF5E35B1),
        pinnedToDock = false
    ),
    IMAGE_VIEWER(
        displayName = "Image Viewer",
        category = "Media",
        description = "Inspect images stored in ~/Pictures",
        badgeColor = Color(0xFFF4511E),
        pinnedToDock = false
    ),
    NOTES(
        displayName = "Notes & Tasks",
        category = "Productivity",
        description = "Markdown notes & interactive checklists in ~/Documents/Notes",
        badgeColor = Color(0xFFF59E0B),
        pinnedToDock = false
    ),
    CALENDAR(
        displayName = "Calendar & Clock",
        category = "Productivity",
        description = "Monthly schedule, world clock, Pomodoro timer & stopwatch",
        badgeColor = Color(0xFF0284C7),
        pinnedToDock = false
    ),
    SPREADSHEET(
        displayName = "Spreadsheet",
        category = "Productivity",
        description = "LinuxCalc formula grid (SUM, AVG, MIN, MAX) & CSV editor",
        badgeColor = Color(0xFF16A34A),
        pinnedToDock = false
    ),
    MEDIA_PLAYER(
        displayName = "Media Player",
        category = "Media",
        description = "Local audio player (~/Music) & real-time focus ambience synth",
        badgeColor = Color(0xFFDB2777),
        pinnedToDock = false
    ),
    PAINT(
        displayName = "Paint Studio",
        category = "Media",
        description = "Drawing whiteboard with brush, shapes & PNG export to ~/Pictures",
        badgeColor = Color(0xFF7C3AED),
        pinnedToDock = false
    ),
    NETWORK_TOOLS(
        displayName = "Net & Dev Tools",
        category = "Development",
        description = "HTTP/API client, DNS/TCP port probe, Base64, Hash & JSON tools",
        badgeColor = Color(0xFF0D9488),
        pinnedToDock = false
    )
}

enum class UiDensityScale(val label: String, val scaleFactor: Float) {
    COMPACT("Compact", 0.92f),
    NORMAL("Normal", 1.0f),
    COMFORTABLE("Comfortable", 1.10f);

    companion object {
        fun fromName(name: String): UiDensityScale =
            entries.firstOrNull { it.name == name } ?: NORMAL
    }
}

enum class OrientationPreference(val label: String) {
    AUTO("Auto Rotate"),
    PORTRAIT("Portrait"),
    LANDSCAPE("Landscape");

    companion object {
        fun fromName(name: String): OrientationPreference =
            entries.firstOrNull { it.name == name } ?: AUTO
    }
}

data class DesktopSettings(
    val wallpaperId: String = UbuntuWallpaper.MIDNIGHT_DRAGON.id,
    val customWallpaperUri: String? = null,
    val wallpaperColorSync: Boolean = true,
    val customAccentArgb: Long? = null,
    val customSurfaceArgb: Long? = null,
    val isDarkGtkTheme: Boolean = true,
    val uiScale: UiDensityScale = UiDensityScale.NORMAL,
    val showExtraKeysBar: Boolean = true,
    val terminalFontSizeSp: Int = 13,
    val dockOpacity: Float = 0.0f,
    val brightness: Float = 0.88f,
    val useSystemBrightness: Boolean = true,
    val orientationPref: OrientationPreference = OrientationPreference.AUTO,
    val splitScreenEnabled: Boolean = false,
    val x11BridgeEnabled: Boolean = false,
    val audioBridgeEnabled: Boolean = true,
    val use24HourClock: Boolean = true,
    val extraKeysCsv: String = TerminalExtraKey.DEFAULT_CSV,
    val keepAliveWizardDismissed: Boolean = false,
    val distroCatalogUrl: String = "",
    val safSharedTreeUri: String = "",
    val doNotDisturb: Boolean = false
)

data class DesktopWindow(
    val id: String,
    val appId: LinuxAppId,
    val title: String,
    val windowMode: WindowMode = WindowMode.MAXIMIZED,
    val zIndex: Int = 0,
    val xDp: Float = 24f,
    val yDp: Float = 20f,
    val widthDp: Float = 520f,
    val heightDp: Float = 420f
) {
    val isMinimized: Boolean get() = windowMode == WindowMode.MINIMIZED
}

data class LinuxDesktopEntryApp(
    val id: String,
    val name: String,
    val execCommand: String,
    val comment: String,
    val category: String
)

data class TerminalLine(
    val id: Long,
    val rawAnsi: String
)

data class TerminalTabState(
    val id: String,
    val title: String,
    val workingDir: String = LinuxFilesystem.HOME_VIRTUAL,
    val lines: List<TerminalLine> = emptyList(),
    val commandHistory: List<String> = emptyList(),
    val envVars: Map<String, String> = mapOf("USER" to "ubuntu", "SHELL" to "/bin/ash"),
    val isRunning: Boolean = false,
    val isLiveContainer: Boolean = false,
    val containerDistroId: String? = null,
    val backendBadge: String = "BusyBox",
    val promptLabel: String = "ubuntu@linuxdesk"
)

data class FileClipboard(
    val sourceVirtualPath: String,
    val isCut: Boolean
)

data class EditorTabState(
    val id: String,
    val filePath: String,
    val content: String,
    val isDirty: Boolean = false
)

data class DesktopNotification(
    val id: Long,
    val title: String,
    val message: String,
    val timestampText: String = ""
)

data class DesktopUiState(
    val settings: DesktopSettings = DesktopSettings(),
    val windows: List<DesktopWindow> = emptyList(),
    val activeWindowId: String? = null,
    val secondaryWindowId: String? = null,
    val isDashOpen: Boolean = false,
    val isQuickSettingsOpen: Boolean = false,
    val isNetworkPopoverOpen: Boolean = false,
    val currentTimeText: String = "14:08",
    val currentDateText: String = "Fri Nov 20",
    val currentWeekdayText: String = "FRIDAY",
    val currentFullDateText: String = "20 NOVEMBER, 2026.",
    val currentShortDateText: String = "11/20/2026",
    val kernelRelease: String = "6.6.30-android",
    val telemetry: SystemTelemetry = SystemTelemetry(),
    val capabilities: LinuxEngineCapabilities = LinuxEngineCapabilities(),
    val activeBackend: LinuxBackendType = LinuxBackendType.NATIVE_SH,
    val activeEngineNotes: String = "Host Android Linux Kernel",
    val dnsServers: List<String> = listOf("1.1.1.1", "9.9.9.9"),
    val serviceSnapshot: LinuxServiceSnapshot = LinuxServiceSnapshot(),
    val linuxInstances: List<LinuxInstanceEntity> = emptyList(),
    val desktopGridItems: List<DesktopItemEntity> = emptyList(),
    val linuxDesktopEntries: List<LinuxDesktopEntryApp> = emptyList(),
    val cpuHistory: List<Float> = List(30) { 0.12f },
    val ramHistory: List<Float> = List(30) { 0.42f },
    val processes: List<ProcessRow> = emptyList(),
    val listeningPorts: List<NetworkPortRow> = emptyList(),
    val storageStats: StorageStats = StorageStats(1, 0, 1, 0),
    val desktopFiles: List<LinuxFileEntry> = emptyList(),
    val filesCurrentDir: String = LinuxFilesystem.HOME_VIRTUAL,
    val filesShowRecent: Boolean = false,
    val filesEntries: List<LinuxFileEntry> = emptyList(),
    val filesShowHidden: Boolean = false,
    val fileClipboard: FileClipboard? = null,
    val editorTabs: List<EditorTabState> = emptyList(),
    val activeEditorTabId: String = "",
    val editorFilePath: String = "${LinuxFilesystem.DESKTOP_VIRTUAL}/Welcome.md",
    val editorContent: String = "",
    val editorDirty: Boolean = false,
    val browserUrl: String = "https://www.google.com",
    val imageViewerPath: String? = null,
    val spreadsheetFilePath: String? = null,
    val mediaFilePath: String? = null,
    val installedPackages: Set<String> = emptySet(),
    val distroInstallStatus: Map<String, String> = emptyMap(),
    val distroInstallProgress: Map<String, Float> = emptyMap(),
    val terminalTabs: List<TerminalTabState> = emptyList(),
    val activeTerminalTabId: String = "",
    val displayState: DisplayClientState = DisplayClientState(),
    val audioState: AudioBridgeState = AudioBridgeState(),
    val distroCatalog: DistroCatalog? = null,
    val catalogRefreshing: Boolean = false,
    val catalogStatusMessage: String? = null,
    val showKeepAliveWizard: Boolean = false,
    val guardrail: GuardrailState = GuardrailState(),
    val doctorChecks: List<DoctorCheckItem> = emptyList(),
    val sshPort8022Open: Boolean = false,
    val sshLanIp: String = "127.0.0.1",
    val backupBusyStatus: String? = null,
    val requestedSettingsCategory: String? = null,
    val notification: DesktopNotification? = null,
    val notificationHistory: List<DesktopNotification> = emptyList(),
    val systemVolume: Float = 0.7f,
    val trashHasItems: Boolean = false,
    val fsRevision: Int = 0
)
