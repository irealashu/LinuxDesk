package com.example

import android.Manifest
import android.content.pm.ActivityInfo
import android.content.pm.PackageManager
import android.content.res.Configuration
import android.os.Build
import android.os.Bundle
import android.view.KeyEvent
import android.view.WindowManager
import android.view.inputmethod.InputMethodManager
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.viewModels
import androidx.core.content.ContextCompat
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.displayCutout
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.desktop.DesktopUiState
import com.example.desktop.DesktopViewModel
import com.example.desktop.LinuxAppId
import com.example.desktop.OrientationPreference
import com.example.linux.LinuxFilesystem
import com.example.service.ForegroundLinuxService
import com.example.service.ThermalMemoryGuard
import com.example.ui.apps.Android17GuardrailBanner
import com.example.ui.apps.RealmeKeepAliveWizardDialog
import com.example.ui.desktop.UbuntuDashOverlay
import com.example.ui.desktop.UbuntuDesktopHome
import com.example.ui.desktop.UbuntuNetworkPopover
import com.example.ui.desktop.UbuntuQuickSettingsOverlay
import com.example.ui.desktop.UbuntuWallpaperCanvas
import com.example.ui.desktop.UbuntuWindowManagerLayer
import com.example.ui.desktop.Windows11Taskbar
import com.example.ui.theme.LinuxDeskTheme
import com.example.ui.theme.UbuntuWallpaper

class MainActivity : ComponentActivity() {

    private val viewModel: DesktopViewModel by viewModels()
    private var unregisterThermalListener: (() -> Unit)? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        configureFullScreenNoStatusBar()
        // Create persistent session notification channel early (Android 8–17 FGS requirement)
        ForegroundLinuxService.ensureChannelCreated(this)

        setContent {
            val state by viewModel.uiState.collectAsStateWithLifecycle()

            // Request POST_NOTIFICATIONS on Android 13+ (API 33+) when a Linux session service starts
            val notifPermissionLauncher = rememberLauncherForActivityResult(
                contract = ActivityResultContracts.RequestPermission()
            ) { /* Foreground notification works gracefully regardless of choice */ }

            LaunchedEffect(state.serviceSnapshot.isRunning) {
                if (state.serviceSnapshot.isRunning && Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                    val granted = ContextCompat.checkSelfPermission(
                        this@MainActivity,
                        Manifest.permission.POST_NOTIFICATIONS
                    ) == PackageManager.PERMISSION_GRANTED
                    if (!granted) {
                        notifPermissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
                    }
                }
            }

            LaunchedEffect(state.settings.orientationPref) {
                requestedOrientation = when (state.settings.orientationPref) {
                    OrientationPreference.AUTO -> ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED
                    OrientationPreference.PORTRAIT -> ActivityInfo.SCREEN_ORIENTATION_PORTRAIT
                    OrientationPreference.LANDSCAPE -> ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE
                }
            }

            LaunchedEffect(state.settings.useSystemBrightness, state.settings.brightness) {
                val attrs = window.attributes
                attrs.screenBrightness = if (state.settings.useSystemBrightness) {
                    WindowManager.LayoutParams.BRIGHTNESS_OVERRIDE_NONE
                } else {
                    state.settings.brightness.coerceIn(0.05f, 1.0f)
                }
                window.attributes = attrs
            }

            val baseDensity = LocalDensity.current
            val scaledDensity = Density(
                density = baseDensity.density * state.settings.uiScale.scaleFactor,
                fontScale = baseDensity.fontScale
            )
            val wallpaper = UbuntuWallpaper.fromId(state.settings.wallpaperId)

            val supportedAbis = Build.SUPPORTED_ABIS.toList()
            val isAbiSupported = if (BuildConfig.DEBUG) {
                supportedAbis.any { it == "arm64-v8a" || it == "x86_64" }
            } else {
                supportedAbis.any { it == "arm64-v8a" }
            }

            CompositionLocalProvider(LocalDensity provides scaledDensity) {
                LinuxDeskTheme(
                    darkTheme = state.settings.isDarkGtkTheme,
                    dockOpacity = state.settings.dockOpacity,
                    wallpaper = wallpaper,
                    wallpaperColorSync = state.settings.wallpaperColorSync,
                    customAccentArgb = state.settings.customAccentArgb,
                    customSurfaceArgb = state.settings.customSurfaceArgb
                ) {
                    if (!isAbiSupported) {
                        AlertDialog(
                            onDismissRequest = {},
                            title = { Text("Unsupported Device Architecture") },
                            text = {
                                Text(
                                    "LinuxDesk requires a 64-bit arm64-v8a processor (such as Realme GT 7 / Dimensity 9400e). " +
                                        "Detected ABIs: ${supportedAbis.joinToString(", ").ifBlank { "unknown" }}."
                                )
                            },
                            confirmButton = {
                                Button(onClick = { finishAffinity() }) {
                                    Text("Exit")
                                }
                            }
                        )
                    } else {
                        LinuxDesktopScreen(
                            state = state,
                            viewModel = viewModel
                        )
                        if (state.showKeepAliveWizard) {
                            RealmeKeepAliveWizardDialog(
                                onDismiss = { dontShowAgain ->
                                    viewModel.dismissKeepAliveWizard(dontShowAgain)
                                }
                            )
                        }
                    }
                }
            }
        }
    }

    override fun onStart() {
        super.onStart()
        unregisterThermalListener?.invoke()
        unregisterThermalListener = ThermalMemoryGuard.registerThermalListener(this) { level ->
            viewModel.onThermalStatusChanged(level)
        }
    }

    override fun onStop() {
        unregisterThermalListener?.invoke()
        unregisterThermalListener = null
        super.onStop()
    }

    @Suppress("DEPRECATION")
    override fun onTrimMemory(level: Int) {
        super.onTrimMemory(level)
        viewModel.onTrimMemory(level)
    }

    override fun onConfigurationChanged(newConfig: Configuration) {
        super.onConfigurationChanged(newConfig)
        configureFullScreenNoStatusBar()
        // Android 17 soft keyboard persistence: preserve IME visibility if it was shown prior to rotation/fold
        val rootInsets = ViewCompatCompat.getRootImeVisible(window.decorView)
        if (rootInsets) {
            window.decorView.post {
                val imm = getSystemService(INPUT_METHOD_SERVICE) as? InputMethodManager
                val focused = currentFocus ?: window.decorView
                imm?.showSoftInput(focused, InputMethodManager.SHOW_IMPLICIT)
            }
        }
    }

    override fun onWindowFocusChanged(hasFocus: Boolean) {
        super.onWindowFocusChanged(hasFocus)
        if (hasFocus) {
            configureFullScreenNoStatusBar()
        }
    }

    /**
     * Hardware desktop keyboard shortcuts:
     * - Ctrl + Alt + T: Open / focus Terminal
     * - Alt + Tab: Cycle open Linux windows
     * - Ctrl + Alt + D: Show Desktop (minimize all)
     * - Super / Meta: Toggle Applications Dash
     * - Escape: Dismiss active overlay
     */
    override fun dispatchKeyEvent(event: KeyEvent): Boolean {
        if (event.action == KeyEvent.ACTION_DOWN) {
            when {
                event.isCtrlPressed && event.isAltPressed && event.keyCode == KeyEvent.KEYCODE_T -> {
                    viewModel.launchApp(LinuxAppId.TERMINAL)
                    return true
                }
                event.isCtrlPressed && event.isAltPressed && event.keyCode == KeyEvent.KEYCODE_D -> {
                    viewModel.showDesktop()
                    return true
                }
                event.isAltPressed && event.keyCode == KeyEvent.KEYCODE_TAB -> {
                    viewModel.cycleNextWindow()
                    return true
                }
                event.keyCode == KeyEvent.KEYCODE_META_LEFT || event.keyCode == KeyEvent.KEYCODE_META_RIGHT -> {
                    val s = viewModel.uiState.value
                    val focusedApp = s.windows.firstOrNull { it.id == s.activeWindowId && !it.isMinimized }?.appId
                    if (focusedApp != LinuxAppId.X11_DISPLAY && focusedApp != LinuxAppId.TERMINAL) {
                        viewModel.toggleDash()
                        return true
                    }
                }
                event.keyCode == KeyEvent.KEYCODE_ESCAPE -> {
                    val s = viewModel.uiState.value
                    if (s.isDashOpen || s.isQuickSettingsOpen || s.isNetworkPopoverOpen) {
                        viewModel.dismissOverlays()
                        return true
                    }
                }
            }
        }
        return super.dispatchKeyEvent(event)
    }

    private fun configureFullScreenNoStatusBar() {
        WindowCompat.setDecorFitsSystemWindows(window, false)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            window.attributes.layoutInDisplayCutoutMode =
                WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES
        }
        val controller = WindowInsetsControllerCompat(window, window.decorView)
        controller.systemBarsBehavior =
            WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
        controller.hide(WindowInsetsCompat.Type.statusBars())
    }
}

@Composable
private fun LinuxDesktopScreen(
    state: DesktopUiState,
    viewModel: DesktopViewModel
) {
    BackHandler(
        enabled = state.isDashOpen || state.isQuickSettingsOpen || state.isNetworkPopoverOpen || state.activeWindowId != null
    ) {
        when {
            state.isDashOpen || state.isQuickSettingsOpen || state.isNetworkPopoverOpen -> viewModel.dismissOverlays()
            state.activeWindowId != null -> viewModel.minimizeWindow(state.activeWindowId)
        }
    }

    val wallpaper = UbuntuWallpaper.fromId(state.settings.wallpaperId)
    val trashHasItems = state.trashHasItems
    val hasMaximizedWindow = androidx.compose.runtime.remember(state.windows) {
        state.windows.any { it.windowMode == com.example.domain.model.WindowMode.MAXIMIZED }
    }

    BoxWithConstraints(
        modifier = Modifier
            .fillMaxSize()
            .background(Color(0xFF070C12))
    ) {
        val isLandscape = maxWidth > maxHeight
        val isWideScreen = maxWidth >= 680.dp

        // Full-bleed Wallpaper (Midnight Dragon stealth steel + white dragon crest by default)
        UbuntuWallpaperCanvas(
            wallpaper = wallpaper,
            customWallpaperUri = state.settings.customWallpaperUri,
            isPaused = hasMaximizedWindow
        )

        val view = androidx.compose.ui.platform.LocalView.current
        val density = androidx.compose.ui.platform.LocalDensity.current
        val roundedCornerPadding = androidx.compose.runtime.remember(view, density, isLandscape) {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                val rootInsets = view.rootWindowInsets
                val tl = rootInsets?.getRoundedCorner(android.view.RoundedCorner.POSITION_TOP_LEFT)?.radius ?: 0
                val tr = rootInsets?.getRoundedCorner(android.view.RoundedCorner.POSITION_TOP_RIGHT)?.radius ?: 0
                val bl = rootInsets?.getRoundedCorner(android.view.RoundedCorner.POSITION_BOTTOM_LEFT)?.radius ?: 0
                val br = rootInsets?.getRoundedCorner(android.view.RoundedCorner.POSITION_BOTTOM_RIGHT)?.radius ?: 0
                // Inscribed safe offset for circular corner radius R is R * (1 - 1/sqrt(2)) ~= 0.30 * R
                val topPx = (maxOf(tl, tr) * 0.32f).toInt()
                val bottomPx = (maxOf(bl, br) * 0.32f).toInt()
                val leftPx = (maxOf(tl, bl) * 0.25f).toInt()
                val rightPx = (maxOf(tr, br) * 0.25f).toInt()
                with(density) {
                    androidx.compose.foundation.layout.PaddingValues(
                        start = leftPx.toDp(),
                        top = topPx.toDp(),
                        end = rightPx.toDp(),
                        bottom = bottomPx.toDp()
                    )
                }
            } else {
                androidx.compose.foundation.layout.PaddingValues(0.dp)
            }
        }

        Column(
            modifier = Modifier
                .fillMaxSize()
                .windowInsetsPadding(WindowInsets.displayCutout)
                .windowInsetsPadding(WindowInsets.navigationBars)
                .padding(roundedCornerPadding)
                .imePadding()
        ) {
            // Full-Width Edge-to-Edge Desktop Workspace & Multi-Window Compositor (No Sidebar!)
            BoxWithConstraints(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxSize()
            ) {
                val workspaceWidthDp = maxWidth.value
                val workspaceHeightDp = maxHeight.value

                // Windows 11 Pro Desktop Canvas (left vertical icon columns + centered Midnight Dragon HUD clock)
                UbuntuDesktopHome(
                    wallpaper = wallpaper,
                    persistedItems = state.desktopGridItems,
                    desktopFiles = state.desktopFiles,
                    timeText = state.currentTimeText,
                    dateText = state.currentDateText,
                    weekdayText = state.currentWeekdayText,
                    fullDateText = state.currentFullDateText,
                    kernelRelease = state.kernelRelease,
                    clipboard = state.fileClipboard,
                    isLandscape = isLandscape,
                    onLaunchApp = { viewModel.launchApp(it) },
                    onOpenPath = { viewModel.openEntry(it) },
                    onOpenTerminalAt = { viewModel.openTerminalAt(it) },
                    onCreateFolderOnDesktop = { viewModel.createFolder(LinuxFilesystem.DESKTOP_VIRTUAL, it) },
                    onCreateFileOnDesktop = { viewModel.createNewFile(LinuxFilesystem.DESKTOP_VIRTUAL, it, openInEditor = true) },
                    onPasteOnDesktop = { viewModel.pasteClipboard(LinuxFilesystem.DESKTOP_VIRTUAL) },
                    onRenameFile = { path, name -> viewModel.renameFile(path, name) },
                    onDeleteFile = { viewModel.deleteFile(it) },
                    onMoveGridItem = { id, delta -> viewModel.swapDesktopGridItem(id, delta) },
                    onMoveGridItemToIndex = { id, targetIdx -> viewModel.moveDesktopGridItemToIndex(id, targetIdx) },
                    onOpenEngineStatus = { viewModel.toggleQuickSettings() }
                )

                // Multi-Window Manager (Maximized, Floating Drag/Resize, Snap Left/Right, Edge-Snap Ghost)
                UbuntuWindowManagerLayer(
                    state = state,
                    viewModel = viewModel,
                    isLandscape = isLandscape,
                    isWideScreen = isWideScreen,
                    workspaceWidthDp = workspaceWidthDp,
                    workspaceHeightDp = workspaceHeightDp
                )

                // Start Menu / Applications Overlay
                androidx.compose.animation.AnimatedVisibility(
                    visible = state.isDashOpen,
                    enter = fadeIn(),
                    exit = fadeOut()
                ) {
                    UbuntuDashOverlay(
                        linuxDesktopEntries = state.linuxDesktopEntries,
                        onLaunchApp = { viewModel.launchApp(it) },
                        onRunDesktopEntry = { cmd -> viewModel.runPackageInTerminal(cmd) },
                        onDismiss = { viewModel.dismissOverlays() }
                    )
                }

                // Quick Control Center Overlay (pops up cleanly from bottom-right Windows 11 Pro system tray)
                androidx.compose.animation.AnimatedVisibility(
                    visible = state.isQuickSettingsOpen,
                    enter = fadeIn() + slideInVertically { it / 4 },
                    exit = fadeOut() + slideOutVertically { it / 4 }
                ) {
                    UbuntuQuickSettingsOverlay(
                        settings = state.settings,
                        telemetry = state.telemetry,
                        activeBackend = state.activeBackend,
                        serviceSnapshot = state.serviceSnapshot,
                        guardrail = state.guardrail,
                        notificationHistory = state.notificationHistory,
                        systemVolume = state.systemVolume,
                        openWindowCount = state.windows.size,
                        onUpdateSettings = { viewModel.updateSettings(it) },
                        onSetVolume = { viewModel.setSystemVolume(it) },
                        onToggleMute = { viewModel.toggleMuteSystemVolume() },
                        onToggleSplitScreen = { viewModel.toggleSplitScreen() },
                        onToggleWakeLock = { viewModel.toggleServiceWakeLock() },
                        onStartOrStopService = {
                            if (state.serviceSnapshot.isRunning) viewModel.stopLinuxService()
                            else viewModel.startLinuxService()
                        },
                        onRebootLinux = { viewModel.rebootLinuxRuntime() },
                        onCloseAllWindows = { viewModel.closeAllWindows() },
                        onOpenSettingsApp = { viewModel.launchApp(LinuxAppId.SETTINGS) },
                        onOpenDoctor = { viewModel.openSystemDoctor() },
                        onOpenX11Display = { viewModel.launchApp(LinuxAppId.X11_DISPLAY) },
                        onOpenNetworkPopover = { viewModel.toggleNetworkPopover() },
                        onShowDesktop = { viewModel.showDesktop() },
                        onClearNotifications = { viewModel.clearNotificationHistory() },
                        onDismissNotification = { viewModel.dismissNotificationHistoryItem(it) },
                        onDismiss = { viewModel.dismissOverlays() }
                    )
                }

                // Network / DNS / Port-Forwarding Popover
                androidx.compose.animation.AnimatedVisibility(
                    visible = state.isNetworkPopoverOpen,
                    enter = fadeIn() + slideInVertically { it / 4 },
                    exit = fadeOut() + slideOutVertically { it / 4 }
                ) {
                    UbuntuNetworkPopover(
                        telemetry = state.telemetry,
                        dnsServers = state.dnsServers,
                        onSyncDns = {
                            viewModel.runtimeManager.syncDnsResolvConf(viewModel.filesystem.rootDir)
                            viewModel.postNotification("DNS Synced", "Updated /etc/resolv.conf")
                        },
                        onOpenLocalhost = { url -> viewModel.openBrowserUrl(url) },
                        onDismiss = { viewModel.dismissOverlays() }
                    )
                }

                // Android 17 MemoryLimiter:AnonSwap & Severe Thermal Guardrail Banner
                Android17GuardrailBanner(
                    guardrail = state.guardrail,
                    onDismissMemoryBanner = { viewModel.dismissMemoryLimiterBanner() },
                    onDismissThermalBanner = { viewModel.dismissThermalBanner() },
                    onOpenDoctor = { viewModel.openSystemDoctor() },
                    modifier = Modifier.align(Alignment.TopCenter)
                )

                // HUD Toast Notification Banner
                androidx.compose.animation.AnimatedVisibility(
                    visible = state.notification != null,
                    enter = fadeIn() + slideInVertically { -it },
                    exit = fadeOut() + slideOutVertically { -it },
                    modifier = Modifier
                        .align(Alignment.TopEnd)
                        .padding(10.dp)
                ) {
                    state.notification?.let { note ->
                        Surface(
                            shape = RoundedCornerShape(12.dp),
                            color = MaterialTheme.colorScheme.surface.copy(alpha = 0.96f),
                            shadowElevation = 8.dp
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Box(
                                    modifier = Modifier
                                        .size(width = 4.dp, height = 28.dp)
                                        .background(MaterialTheme.colorScheme.primary, RoundedCornerShape(2.dp))
                                )
                                Spacer(Modifier.width(10.dp))
                                Column {
                                    Text(
                                        text = note.title,
                                        color = MaterialTheme.colorScheme.onSurface,
                                        style = MaterialTheme.typography.labelMedium,
                                        fontWeight = FontWeight.SemiBold
                                    )
                                    Text(
                                        text = note.message,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        style = MaterialTheme.typography.bodySmall
                                    )
                                }
                            }
                        }
                    }
                }
            }

            // Windows 11 Pro Centered Bottom Taskbar (Start + Pinned/Open Apps + System Tray)
            Windows11Taskbar(
                windows = state.windows,
                activeWindowId = state.activeWindowId,
                isDashOpen = state.isDashOpen,
                isQuickSettingsOpen = state.isQuickSettingsOpen,
                isNetworkPopoverOpen = state.isNetworkPopoverOpen,
                isWideScreen = isWideScreen,
                trashHasItems = trashHasItems,
                timeText = state.currentTimeText,
                shortDateText = state.currentShortDateText,
                telemetry = state.telemetry,
                onToggleDash = { viewModel.toggleDash() },
                onLaunchApp = { appId, mode -> viewModel.launchApp(appId, mode) },
                onSnapWindow = { winId, mode -> viewModel.snapWindow(winId, mode) },
                onMinimizeWindow = { viewModel.minimizeWindow(it) },
                onCloseWindow = { viewModel.closeWindow(it) },
                onOpenTrash = { viewModel.openFilesAt(LinuxFilesystem.TRASH_VIRTUAL, showRecent = false) },
                onShowDesktop = { viewModel.showDesktop() },
                onToggleNetworkPopover = { viewModel.toggleNetworkPopover() },
                onToggleQuickSettings = { viewModel.toggleQuickSettings() },
                unreadNotificationCount = if (state.settings.doNotDisturb) 0 else state.notificationHistory.size
            )
        }
    }
}

private fun DesktopUiState.filesystemHasTrash(fs: LinuxFilesystem): Boolean {
    if (fsRevision < 0) return false
    return (fs.trashDir.listFiles()?.isNotEmpty()) == true
}

private object ViewCompatCompat {
    fun getRootImeVisible(decorView: android.view.View): Boolean {
        val insets = androidx.core.view.ViewCompat.getRootWindowInsets(decorView) ?: return false
        return insets.isVisible(WindowInsetsCompat.Type.ime())
    }
}
