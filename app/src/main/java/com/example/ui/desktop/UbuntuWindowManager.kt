package com.example.ui.desktop

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.zIndex
import com.example.desktop.DesktopUiState
import com.example.desktop.DesktopViewModel
import com.example.desktop.DesktopWindow
import com.example.desktop.LinuxAppId
import com.example.domain.model.WindowMode
import com.example.linux.LinuxFilesystem
import com.example.ui.apps.CalculatorApp
import com.example.ui.apps.CalendarClockApp
import com.example.ui.apps.CodeEditorApp
import com.example.ui.apps.FileManagerApp
import com.example.ui.apps.ImageViewerApp
import com.example.ui.apps.MediaPlayerApp
import com.example.ui.apps.NetworkToolsApp
import com.example.ui.apps.NotesApp
import com.example.ui.apps.PaintApp
import com.example.ui.apps.SettingsApp
import com.example.ui.apps.SoftwareCenterApp
import com.example.ui.apps.SpreadsheetApp
import com.example.ui.apps.SystemMonitorApp
import com.example.ui.apps.TerminalApp
import com.example.ui.apps.WebBrowserApp
import com.example.ui.apps.X11DisplayApp

private enum class EdgeSnapTarget {
    LEFT,
    RIGHT,
    MAXIMIZE
}

/**
 * Multi-window Jetpack Compose Desktop Compositor for LinuxDesk:
 * - Portrait: full-area Maximized window (normal Android app density) over live Desktop Canvas.
 * - Landscape / Tablet / DeX: supports Maximized, Freeform Draggable/Resizable Floating windows with Z-order,
 *   explicit SNAP_LEFT / SNAP_RIGHT half-screen tiling, and live glowing Ubuntu Orange edge-snap drop previews.
 */
@Composable
fun UbuntuWindowManagerLayer(
    state: DesktopUiState,
    viewModel: DesktopViewModel,
    isLandscape: Boolean,
    isWideScreen: Boolean,
    workspaceWidthDp: Float,
    workspaceHeightDp: Float,
    modifier: Modifier = Modifier
) {
    var draggingWindowId by remember { mutableStateOf<String?>(null) }
    var snapPreview by remember { mutableStateOf<EdgeSnapTarget?>(null) }

    val visibleWindows = remember(state.windows) {
        state.windows.filter { !it.isMinimized }.sortedBy { it.zIndex }
    }

    if (visibleWindows.isEmpty()) return

    val primaryWindow = visibleWindows.firstOrNull { it.id == state.activeWindowId }
        ?: visibleWindows.last()

    val snapLeftWin = if (isWideScreen) {
        visibleWindows.lastOrNull { it.windowMode == WindowMode.SNAP_LEFT }
    } else null
    val snapRightWin = if (isWideScreen) {
        visibleWindows.lastOrNull { it.windowMode == WindowMode.SNAP_RIGHT && it.id != snapLeftWin?.id }
    } else null

    val secondarySplitWindow = if (isWideScreen && state.settings.splitScreenEnabled) {
        visibleWindows.firstOrNull { it.id == state.secondaryWindowId && it.id != primaryWindow.id }
            ?: visibleWindows.lastOrNull { it.id != primaryWindow.id }
    } else null

    val hasAnyFloating = !state.settings.splitScreenEnabled &&
        visibleWindows.any { it.windowMode == WindowMode.FLOATING }

    val hasExplicitSnap = isWideScreen && (snapLeftWin != null || snapRightWin != null)

    Box(modifier = modifier.fillMaxSize()) {
        when {
            // Mode 1: Split-Screen Auto-Tiling (two windows side-by-side)
            secondarySplitWindow != null -> {
                Row(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(6.dp)
                        .testTag("wm_split_container"),
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    WindowSlot(
                        window = secondarySplitWindow,
                        isFocused = secondarySplitWindow.id == state.activeWindowId,
                        isWideScreen = true,
                        isSplitActive = true,
                        state = state,
                        viewModel = viewModel,
                        workspaceWidthDp = workspaceWidthDp,
                        workspaceHeightDp = workspaceHeightDp,
                        onDragSnapCheck = { _, _ -> },
                        onDragSnapCommit = {},
                        modifier = Modifier.weight(1f)
                    )
                    WindowSlot(
                        window = primaryWindow,
                        isFocused = primaryWindow.id == state.activeWindowId,
                        isWideScreen = true,
                        isSplitActive = true,
                        state = state,
                        viewModel = viewModel,
                        workspaceWidthDp = workspaceWidthDp,
                        workspaceHeightDp = workspaceHeightDp,
                        onDragSnapCheck = { _, _ -> },
                        onDragSnapCommit = {},
                        modifier = Modifier.weight(1f)
                    )
                }
            }

            // Mode 2: Freeform Multi-Window (Portrait + Landscape) + Explicit Snap Left / Snap Right Compositor
            hasAnyFloating || hasExplicitSnap -> {
                visibleWindows.forEach { win ->
                    val isFocused = win.id == state.activeWindowId
                    val slotModifier = when (win.windowMode) {
                        WindowMode.MAXIMIZED -> Modifier
                            .fillMaxSize()
                            .zIndex(win.zIndex.toFloat())

                        WindowMode.SNAP_LEFT -> Modifier
                            .align(Alignment.CenterStart)
                            .fillMaxWidth(0.5f)
                            .fillMaxHeight()
                            .padding(start = 4.dp, top = 4.dp, bottom = 4.dp, end = 2.dp)
                            .zIndex(win.zIndex.toFloat())

                        WindowMode.SNAP_RIGHT -> Modifier
                            .align(Alignment.CenterEnd)
                            .fillMaxWidth(0.5f)
                            .fillMaxHeight()
                            .padding(start = 2.dp, top = 4.dp, bottom = 4.dp, end = 4.dp)
                            .zIndex(win.zIndex.toFloat())

                        WindowMode.FLOATING, WindowMode.MINIMIZED -> {
                            val clampedW = win.widthDp.coerceIn(240f, (workspaceWidthDp - 12f).coerceAtLeast(260f))
                            val clampedH = win.heightDp.coerceIn(200f, (workspaceHeightDp - 12f).coerceAtLeast(220f))
                            val clampedX = win.xDp.coerceIn(0f, (workspaceWidthDp - 100f).coerceAtLeast(0f))
                            val clampedY = win.yDp.coerceIn(0f, (workspaceHeightDp - 64f).coerceAtLeast(0f))
                            Modifier
                                .offset(x = clampedX.dp, y = clampedY.dp)
                                .size(width = clampedW.dp, height = clampedH.dp)
                                .zIndex(win.zIndex.toFloat())
                        }
                    }

                    Box(modifier = slotModifier) {
                        WindowSlot(
                            window = win,
                            isFocused = isFocused,
                            isWideScreen = isWideScreen,
                            isSplitActive = win.windowMode == WindowMode.SNAP_LEFT || win.windowMode == WindowMode.SNAP_RIGHT,
                            state = state,
                            viewModel = viewModel,
                            workspaceWidthDp = workspaceWidthDp,
                            workspaceHeightDp = workspaceHeightDp,
                            onDragSnapCheck = { xDp, yDp ->
                                draggingWindowId = win.id
                                snapPreview = when {
                                    isWideScreen && xDp <= 20f -> EdgeSnapTarget.LEFT
                                    isWideScreen && xDp + win.widthDp >= workspaceWidthDp - 24f -> EdgeSnapTarget.RIGHT
                                    yDp <= 8f -> EdgeSnapTarget.MAXIMIZE
                                    else -> null
                                }
                            },
                            onDragSnapCommit = {
                                val activeSnap = snapPreview
                                val targetId = draggingWindowId ?: win.id
                                draggingWindowId = null
                                snapPreview = null
                                when (activeSnap) {
                                    EdgeSnapTarget.LEFT -> viewModel.snapWindow(targetId, WindowMode.SNAP_LEFT)
                                    EdgeSnapTarget.RIGHT -> viewModel.snapWindow(targetId, WindowMode.SNAP_RIGHT)
                                    EdgeSnapTarget.MAXIMIZE -> viewModel.snapWindow(targetId, WindowMode.MAXIMIZED)
                                    null -> viewModel.persistWindowGeometry(targetId)
                                }
                            }
                        )
                    }
                }
            }

            // Mode 3: Full-Bleed Maximized Active Window
            else -> {
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .testTag("wm_maximized_container")
                ) {
                    WindowSlot(
                        window = primaryWindow,
                        isFocused = true,
                        isWideScreen = isWideScreen,
                        isSplitActive = state.settings.splitScreenEnabled,
                        state = state,
                        viewModel = viewModel,
                        workspaceWidthDp = workspaceWidthDp,
                        workspaceHeightDp = workspaceHeightDp,
                        onDragSnapCheck = { xDp, yDp ->
                            draggingWindowId = primaryWindow.id
                            snapPreview = when {
                                isWideScreen && xDp <= 20f -> EdgeSnapTarget.LEFT
                                isWideScreen && xDp >= workspaceWidthDp * 0.55f -> EdgeSnapTarget.RIGHT
                                primaryWindow.windowMode == WindowMode.FLOATING && yDp <= 8f -> EdgeSnapTarget.MAXIMIZE
                                else -> null
                            }
                        },
                        onDragSnapCommit = {
                            val activeSnap = snapPreview
                            val targetId = draggingWindowId ?: primaryWindow.id
                            draggingWindowId = null
                            snapPreview = null
                            when (activeSnap) {
                                EdgeSnapTarget.LEFT -> viewModel.snapWindow(targetId, WindowMode.SNAP_LEFT)
                                EdgeSnapTarget.RIGHT -> viewModel.snapWindow(targetId, WindowMode.SNAP_RIGHT)
                                EdgeSnapTarget.MAXIMIZE -> viewModel.snapWindow(targetId, WindowMode.MAXIMIZED)
                                null -> viewModel.persistWindowGeometry(targetId)
                            }
                        }
                    )
                }
            }
        }

        // Translucent Accent Edge-Snap Drop Ghost Overlay (works on portrait top-edge maximize & wide left/right snap)
        AnimatedVisibility(
            visible = snapPreview != null,
            enter = fadeIn(),
            exit = fadeOut(),
            modifier = Modifier
                .fillMaxSize()
                .zIndex(999f)
        ) {
            val preview = snapPreview
            val previewModifier = when (preview) {
                EdgeSnapTarget.LEFT -> Modifier
                    .align(Alignment.CenterStart)
                    .fillMaxWidth(0.5f)
                    .fillMaxHeight()
                    .padding(8.dp)
                EdgeSnapTarget.RIGHT -> Modifier
                    .align(Alignment.CenterEnd)
                    .fillMaxWidth(0.5f)
                    .fillMaxHeight()
                    .padding(8.dp)
                EdgeSnapTarget.MAXIMIZE, null -> Modifier
                    .fillMaxSize()
                    .padding(8.dp)
            }
            Box(modifier = Modifier.fillMaxSize()) {
                Box(
                    modifier = previewModifier
                        .clip(RoundedCornerShape(12.dp))
                        .background(MaterialTheme.colorScheme.primary.copy(alpha = 0.22f))
                        .border(2.dp, MaterialTheme.colorScheme.primary, RoundedCornerShape(12.dp)),
                    contentAlignment = Alignment.Center
                ) {
                    Text(
                        text = when (preview) {
                            EdgeSnapTarget.LEFT -> "Snap Left (50%)"
                            EdgeSnapTarget.RIGHT -> "Snap Right (50%)"
                            EdgeSnapTarget.MAXIMIZE -> "Maximize Window"
                            null -> ""
                        },
                        color = Color.White,
                        fontSize = 14.sp,
                        fontWeight = FontWeight.SemiBold,
                        modifier = Modifier
                            .clip(RoundedCornerShape(8.dp))
                            .background(Color(0xCC141214))
                            .padding(horizontal = 12.dp, vertical = 6.dp)
                    )
                }
            }
        }
    }
}

@Composable
private fun WindowSlot(
    window: DesktopWindow,
    isFocused: Boolean,
    isWideScreen: Boolean,
    isSplitActive: Boolean,
    state: DesktopUiState,
    viewModel: DesktopViewModel,
    workspaceWidthDp: Float,
    workspaceHeightDp: Float,
    onDragSnapCheck: (Float, Float) -> Unit,
    onDragSnapCommit: () -> Unit,
    modifier: Modifier = Modifier
) {
    UbuntuWindowFrame(
        window = window,
        isFocused = isFocused,
        isWideScreen = isWideScreen,
        isSplitActive = isSplitActive,
        onFocus = { viewModel.focusWindow(window.id) },
        onMinimize = { viewModel.minimizeWindow(window.id) },
        onToggleMaximize = {
            viewModel.toggleMaximizeRestore(window.id, workspaceWidthDp, workspaceHeightDp)
        },
        onToggleSplit = {
            if (window.windowMode == WindowMode.SNAP_LEFT) {
                viewModel.snapWindow(window.id, WindowMode.SNAP_RIGHT)
            } else if (window.windowMode == WindowMode.SNAP_RIGHT) {
                viewModel.snapWindow(window.id, WindowMode.MAXIMIZED)
            } else {
                viewModel.toggleSplitScreen()
            }
        },
        onSnapMode = { mode -> viewModel.snapWindow(window.id, mode) },
        onClose = { viewModel.closeWindow(window.id) },
        onDragDeltaDp = { dx, dy ->
            viewModel.moveWindow(window.id, dx, dy, workspaceWidthDp, workspaceHeightDp)
            val moved = viewModel.uiState.value.windows.firstOrNull { it.id == window.id }
            val nextX = moved?.xDp ?: (window.xDp + dx).coerceIn(0f, (workspaceWidthDp - 100f).coerceAtLeast(0f))
            val nextY = moved?.yDp ?: (window.yDp + dy).coerceIn(0f, (workspaceHeightDp - 64f).coerceAtLeast(0f))
            onDragSnapCheck(nextX, nextY)
        },
        onDragEnd = onDragSnapCommit,
        onResizeDeltaDp = { dw, dh ->
            viewModel.resizeWindow(window.id, dw, dh, workspaceWidthDp, workspaceHeightDp)
        },
        onResizeEnd = { viewModel.persistWindowGeometry(window.id) },
        modifier = modifier
    ) {
        when (window.appId) {
            LinuxAppId.TERMINAL -> TerminalApp(
                tabs = state.terminalTabs,
                activeTabId = state.activeTerminalTabId,
                fontSizeSp = state.settings.terminalFontSizeSp,
                showExtraKeys = state.settings.showExtraKeysBar,
                filesystem = viewModel.filesystem,
                linuxInstances = state.linuxInstances,
                capabilities = state.capabilities,
                distroInstallStatus = state.distroInstallStatus,
                serviceSnapshot = state.serviceSnapshot,
                guardrail = state.guardrail,
                extraKeysCsv = state.settings.extraKeysCsv,
                onSelectTab = { viewModel.selectTerminalTab(it) },
                onAddTab = { viewModel.addTerminalTab() },
                onCloseTab = { viewModel.closeTerminalTab(it) },
                onSubmitCommand = { tabId, cmd -> viewModel.submitTerminalCommand(tabId, cmd) },
                onInterrupt = { viewModel.interruptTerminal(it) },
                onClear = { viewModel.clearTerminal(it) },
                onTabComplete = { tabId, current -> viewModel.tabComplete(tabId, current) },
                onSendRawKey = { tabId, bytes -> viewModel.sendTerminalRawKey(tabId, bytes) },
                onLaunchDistro = { viewModel.launchDistroContainerTab(it) },
                onInstallDistro = { viewModel.installDistroRootFs(it, autoLaunchAfterInstall = true) },
                onLaunchInstance = { viewModel.launchLinuxInstanceTab(it) },
                onOpenSoftwareCenter = { viewModel.launchApp(LinuxAppId.SOFTWARE_CENTER) },
                onFontSizeChanged = { sz -> viewModel.updateSettings { it.copy(terminalFontSizeSp = sz) } },
                onToggleExtraKeys = { viewModel.updateSettings { it.copy(showExtraKeysBar = !it.showExtraKeysBar) } },
                onUpdateExtraKeysCsv = { csv -> viewModel.updateSettings { it.copy(extraKeysCsv = csv) } },
                onToggleWakeLock = { viewModel.toggleServiceWakeLock() },
                onToggleWifiLock = { viewModel.toggleServiceWifiLock() }
            )

            LinuxAppId.FILES -> FileManagerApp(
                currentDir = state.filesCurrentDir,
                showRecent = state.filesShowRecent,
                entries = state.filesEntries,
                showHidden = state.filesShowHidden,
                clipboard = state.fileClipboard,
                storageStats = state.storageStats,
                onNavigate = { path, recent -> viewModel.navigateFiles(path, recent) },
                onOpenEntry = { viewModel.openEntry(it) },
                onCreateFolder = { parent, name -> viewModel.createFolder(parent, name) },
                onCreateFile = { parent, name -> viewModel.createNewFile(parent, name, openInEditor = true) },
                onRename = { path, newName -> viewModel.renameFile(path, newName) },
                onCopyOrCut = { path, cut -> viewModel.setClipboard(path, cut) },
                onPaste = { dest -> viewModel.pasteClipboard(dest) },
                onExtractArchive = { viewModel.extractArchive(it) },
                onCompressToZip = { viewModel.compressToZip(it) },
                onUpdatePermissions = { path, r, w, x -> viewModel.updateFilePermissions(path, r, w, x) },
                onDelete = { viewModel.deleteFile(it) },
                onRestore = { viewModel.restoreFromTrash(it) },
                onEmptyTrash = { viewModel.emptyTrash() },
                onToggleHidden = { viewModel.toggleShowHiddenFiles() },
                onOpenTerminalHere = { viewModel.openTerminalAt(it) },
                onImportUri = { uri, dir -> viewModel.importAndroidUri(uri, dir) },
                onInstallLinuxFile = { viewModel.installOrRunLinuxFile(it) }
            )

            LinuxAppId.EDITOR -> CodeEditorApp(
                tabs = state.editorTabs,
                activeTabId = state.activeEditorTabId,
                isDarkTheme = state.settings.isDarkGtkTheme,
                filesystem = viewModel.filesystem,
                onSelectTab = { viewModel.selectEditorTab(it) },
                onCloseTab = { viewModel.closeEditorTab(it) },
                onContentChange = { viewModel.updateEditorContent(it) },
                onSave = { viewModel.saveEditorFile(it) },
                onRunScript = { viewModel.runScriptInTerminal(it) },
                onCreateNewFile = { path ->
                    val dir = path.substringBeforeLast('/').ifBlank { LinuxFilesystem.DOCUMENTS_VIRTUAL }
                    val name = path.substringAfterLast('/')
                    viewModel.createNewFile(dir, name, openInEditor = true)
                },
                onOpenLinuxFile = { virtualPath -> viewModel.openInEditor(virtualPath) },
                onOpenAndroidUri = { uri -> viewModel.openAndroidFileInEditor(uri) }
            )

            LinuxAppId.BROWSER -> WebBrowserApp(initialUrl = state.browserUrl)

            LinuxAppId.SYSTEM_MONITOR -> SystemMonitorApp(
                telemetry = state.telemetry,
                cpuHistory = state.cpuHistory,
                ramHistory = state.ramHistory,
                processes = state.processes,
                listeningPorts = state.listeningPorts,
                storageStats = state.storageStats,
                onKillProcess = { pid, force -> viewModel.killProcess(pid, force) },
                onOpenPortUrl = { viewModel.openBrowserUrl(it) }
            )

            LinuxAppId.SOFTWARE_CENTER -> SoftwareCenterApp(
                catalog = viewModel.packageCatalog,
                installedNames = state.installedPackages,
                linuxInstances = state.linuxInstances,
                capabilities = state.capabilities,
                distroInstallStatus = state.distroInstallStatus,
                distroInstallProgress = state.distroInstallProgress,
                distroCatalog = state.distroCatalog,
                catalogUrl = state.settings.distroCatalogUrl,
                catalogRefreshing = state.catalogRefreshing,
                catalogStatusMessage = state.catalogStatusMessage,
                sshLanIp = state.sshLanIp,
                sshPort8022Open = state.sshPort8022Open,
                backupBusyStatus = state.backupBusyStatus,
                onInstall = { viewModel.installPackage(it) },
                onRemove = { viewModel.removePackage(it) },
                onRunInTerminal = { viewModel.runPackageInTerminal(it) },
                onInstallDistro = { viewModel.installDistroRootFs(it, autoLaunchAfterInstall = false) },
                onLaunchDistro = { viewModel.launchDistroContainerTab(it) },
                onInstallCatalogInstance = { entry, name, autoLaunch ->
                    viewModel.installCatalogInstance(entry, name, autoLaunch)
                },
                onRefreshCatalog = { url -> viewModel.refreshDistroCatalog(url) },
                onResetCatalog = { viewModel.resetDistroCatalog() },
                onUpdateInstanceConfig = { id, cfg -> viewModel.updateInstanceConfig(id, cfg) },
                onCloneInstance = { src, name -> viewModel.cloneLinuxInstance(src, name) },
                onRefreshStorageSizes = { viewModel.refreshInstanceStorageSizes() },
                onExportBackup = { inst, uri -> viewModel.exportInstanceBackup(inst, uri) },
                onRestoreBackup = { name, uri -> viewModel.restoreInstanceFromBackup(name, uri) },
                onApplySetupProfile = { inst, profile -> viewModel.applySetupProfile(inst, profile) },
                onStartOpenSsh = { inst, pw, key -> viewModel.setupAndStartOpenSsh(inst, pw, key) },
                onStopOpenSsh = { inst -> viewModel.stopOpenSsh(inst) },
                onInstallCustomOci = { name, imageRef, autoLaunch ->
                    viewModel.installCustomLinuxFromOci(name, imageRef, autoLaunch)
                },
                onInstallCustomUrl = { name, url, autoLaunch ->
                    viewModel.installCustomLinuxFromUrl(name, url, autoLaunch)
                },
                onInstallCustomUri = { name, uri, autoLaunch ->
                    viewModel.installCustomLinuxFromUri(name, uri, autoLaunch)
                },
                onLaunchInstance = { viewModel.launchLinuxInstanceTab(it) },
                onRemoveInstance = { viewModel.removeLinuxInstance(it) },
                onDismissInstallStatus = { viewModel.dismissDistroInstallStatus(it) }
            )

            LinuxAppId.X11_DISPLAY -> X11DisplayApp(
                displayClient = viewModel.displayClient,
                displayState = state.displayState,
                audioState = state.audioState,
                onConnect = { host, port, pw -> viewModel.connectX11Display(host, port, pw) },
                onDisconnect = { viewModel.disconnectX11Display() },
                onLaunchXvncInTerminal = { viewModel.launchXvncInTerminal() },
                onToggleAudioBridge = { viewModel.toggleAudioBridge() },
                onTestAudioChime = { viewModel.testAudioBridgeChime() },
                onSyncClipboardToX11 = { viewModel.syncClipboardToX11(it) }
            )

            LinuxAppId.CALCULATOR -> CalculatorApp()

            LinuxAppId.IMAGE_VIEWER -> ImageViewerApp(
                imageVirtualPath = state.imageViewerPath,
                filesystem = viewModel.filesystem,
                onImportImage = { uri ->
                    viewModel.importAndroidUri(uri, LinuxFilesystem.PICTURES_VIRTUAL)
                },
                fsRevision = state.fsRevision
            )

            LinuxAppId.NOTES -> NotesApp(
                filesystem = viewModel.filesystem,
                onFilesChanged = { viewModel.refreshFilesystemViews() },
                onNotify = { title, msg -> viewModel.postNotification(title, msg) }
            )

            LinuxAppId.CALENDAR -> CalendarClockApp(
                filesystem = viewModel.filesystem,
                use24HourClock = state.settings.use24HourClock,
                onTimerFinished = { msg ->
                    viewModel.testAudioBridgeChime()
                    viewModel.postNotification("Timer Complete", msg)
                }
            )

            LinuxAppId.SPREADSHEET -> SpreadsheetApp(
                filesystem = viewModel.filesystem,
                initialFilePath = state.spreadsheetFilePath,
                onFilesChanged = { viewModel.refreshFilesystemViews() },
                onNotify = { title, msg -> viewModel.postNotification(title, msg) }
            )

            LinuxAppId.MEDIA_PLAYER -> MediaPlayerApp(
                filesystem = viewModel.filesystem,
                initialFilePath = state.mediaFilePath,
                onImportAudioUri = { uri ->
                    viewModel.importAndroidUri(uri, LinuxFilesystem.MUSIC_VIRTUAL)
                },
                fsRevision = state.fsRevision
            )

            LinuxAppId.PAINT -> PaintApp(
                filesystem = viewModel.filesystem,
                onFilesChanged = { viewModel.refreshFilesystemViews() },
                onNotify = { title, msg -> viewModel.postNotification(title, msg) }
            )

            LinuxAppId.NETWORK_TOOLS -> NetworkToolsApp(
                onNotify = { title, msg -> viewModel.postNotification(title, msg) }
            )

            LinuxAppId.SETTINGS -> SettingsApp(
                settings = state.settings,
                telemetry = state.telemetry,
                storageStats = state.storageStats,
                capabilities = state.capabilities,
                activeBackend = state.activeBackend,
                audioState = state.audioState,
                displayState = state.displayState,
                serviceSnapshot = state.serviceSnapshot,
                guardrail = state.guardrail,
                doctorChecks = state.doctorChecks,
                sshPort8022Open = state.sshPort8022Open,
                sshLanIp = state.sshLanIp,
                linuxInstances = state.linuxInstances,
                dnsServers = state.dnsServers,
                listeningPorts = state.listeningPorts,
                installedPackagesCount = state.installedPackages.size,
                currentTimeText = state.currentTimeText,
                currentFullDateText = state.currentFullDateText,
                onUpdateSettings = { viewModel.updateSettings(it) },
                onPickCustomWallpaper = { viewModel.setCustomWallpaperFromUri(it) },
                onClearCustomWallpaper = { viewModel.clearCustomWallpaper() },
                onSwitchBackend = { viewModel.switchPreferredBackend(it) },
                onOpenX11Display = { viewModel.launchApp(LinuxAppId.X11_DISPLAY) },
                onOpenSoftwareCenter = { viewModel.launchApp(LinuxAppId.SOFTWARE_CENTER) },
                onLaunchApp = { viewModel.launchApp(it) },
                onToggleAudioBridge = { viewModel.toggleAudioBridge() },
                onTestAudioChime = { viewModel.testAudioBridgeChime() },
                onSyncDns = {
                    viewModel.runtimeManager.syncDnsResolvConf(viewModel.filesystem.rootDir)
                    viewModel.postNotification("DNS Synced", "Updated /etc/resolv.conf")
                },
                onOpenLocalhost = { url -> viewModel.openBrowserUrl(url) },
                onLaunchDistro = { distroId ->
                    viewModel.launchDistroById(distroId)
                },
                onStartOrStopService = {
                    if (state.serviceSnapshot.isRunning) viewModel.stopLinuxService()
                    else viewModel.startLinuxService()
                },
                onToggleWakeLock = { viewModel.toggleServiceWakeLock() },
                onToggleWifiLock = { viewModel.toggleServiceWifiLock() },
                onOpenKeepAliveWizard = { viewModel.openKeepAliveWizard() },
                onRunSystemDoctor = { viewModel.runSystemDoctor() },
                onExportSupportBundle = { uri -> viewModel.exportSupportBundle(uri) },
                onStartOpenSsh = { inst, pw, key -> viewModel.setupAndStartOpenSsh(inst, pw, key) },
                onStopOpenSsh = { inst -> viewModel.stopOpenSsh(inst) },
                onRefreshOpenSsh = { viewModel.refreshOpenSshStatus() },
                onPickSafFolder = { uri -> viewModel.setSafSharedTreeUri(uri) },
                onSyncSafFolder = { toLinux -> viewModel.syncSafSharedFolder(toLinux) },
                onRebootLinux = { viewModel.rebootLinuxRuntime() },
                onResetRootFs = { viewModel.resetLinuxRootFs() },
                requestedCategory = state.requestedSettingsCategory,
                onConsumeRequestedCategory = { viewModel.consumeRequestedSettingsCategory() }
            )
        }
    }
}
