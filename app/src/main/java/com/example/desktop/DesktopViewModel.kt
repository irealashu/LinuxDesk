package com.example.desktop

import android.app.Application
import android.content.ClipData
import android.content.ClipboardManager
import android.content.ComponentCallbacks2
import android.content.Context
import android.media.AudioManager
import android.net.Uri
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.example.data.local.AppWindowStateEntity
import com.example.data.local.LinuxDeskDatabase
import com.example.data.local.LinuxDeskRepository
import com.example.data.local.LinuxInstanceEntity
import com.example.domain.model.LinuxBackendType
import com.example.domain.model.LinuxDistro
import com.example.domain.model.LinuxInstanceStatus
import com.example.domain.model.WindowMode
import com.example.linux.LinuxFilesystem
import com.example.linux.LinuxPackage
import com.example.linux.LinuxPackageManager
import com.example.linux.LinuxShellEngine
import com.example.linux.ShellSideEffect
import com.example.linux.StorageBridgeManager
import com.example.linux.SystemTelemetryProvider
import com.example.linux.audio.PulseAudioBridge
import com.example.linux.display.RfbDisplayClient
import com.example.linux.nativebridge.InteractivePtySession
import com.example.linux.nativebridge.NativePtyBridge
import com.example.linux.nativebridge.TerminalStreamBuffer
import com.example.linux.runtime.DistroCatalogEntry
import com.example.linux.runtime.DistroCatalogManager
import com.example.linux.runtime.InstanceConfigUtils
import com.example.linux.runtime.LinuxRuntimeManager
import com.example.linux.runtime.LinuxSetupProfile
import com.example.linux.runtime.OpenSshHelper
import com.example.linux.runtime.RootFsBackupManager
import com.example.linux.runtime.RootFsInstallProgress
import com.example.linux.runtime.RootFsInstaller
import com.example.linux.runtime.RootFsPathUtils
import com.example.linux.runtime.SystemDoctorEngine
import com.example.service.ForegroundLinuxService
import com.example.service.MemorySwapMonitor
import com.example.service.ThermalLevel
import com.example.service.ThermalMemoryGuard
import com.example.ui.apps.InstanceConfigUpdate
import com.example.ui.apps.RealmeKeepAliveHelper
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicLong

class DesktopViewModel(application: Application) : AndroidViewModel(application) {

    private data class LiveContainerSession(
        val sessionId: String,
        val session: InteractivePtySession,
        val buffer: TerminalStreamBuffer,
        val readerJob: Job
    )

    val filesystem = LinuxFilesystem(application)
    val packageManager = LinuxPackageManager(filesystem)
    val runtimeManager = LinuxRuntimeManager(application)
    val sessionManager = com.example.linux.runtime.LinuxSessionManager(application)
    val displayClient = RfbDisplayClient { serverClip ->
        handleServerClipboardSync(serverClip)
    }
    val audioBridge = PulseAudioBridge().apply {
        val am = application.getSystemService(Context.AUDIO_SERVICE) as? AudioManager
        if (am != null) attachAudioManager(am)
    }
    private val rootFsInstaller = RootFsInstaller(application)
    private val catalogManager = DistroCatalogManager(application)
    private val repository = LinuxDeskRepository(LinuxDeskDatabase.getInstance(application))
    private val telemetryProvider = SystemTelemetryProvider(application)
    private val shellEngine = LinuxShellEngine(
        fs = filesystem,
        packageManager = packageManager,
        telemetryProvider = telemetryProvider,
        capabilitiesProvider = { runtimeManager.state.value.capabilities }
    )
    private val settingsStore = DesktopSettingsStore(application)
    private val liveSessions = ConcurrentHashMap<String, LiveContainerSession>()
    private var keepAliveAutoChecked = false

    private val lineIdGen = AtomicLong(1L)
    private var windowZCounter = 1
    private var tabCounter = 1
    private var editorTabCounter = 1
    private var lastNonZeroVolume = 0.7f

    private val _uiState = MutableStateFlow(DesktopUiState())
    val uiState: StateFlow<DesktopUiState> = _uiState.asStateFlow()

    val packageCatalog: List<LinuxPackage> = packageManager.catalog

    init {
        val initialTab = createWelcomeTerminalTab()
        val kernelRel = NativePtyBridge.queryKernelRelease()

        _uiState.update {
            it.copy(
                kernelRelease = kernelRel,
                terminalTabs = listOf(initialTab),
                activeTerminalTabId = initialTab.id,
                installedPackages = packageManager.getInstalledNames(),
                editorTabs = emptyList(),
                activeEditorTabId = "",
                editorFilePath = "",
                editorContent = "",
                editorDirty = false,
                systemVolume = readSystemMediaVolume()
            )
        }

        ForegroundLinuxService.onShutdownRequested = {
            val sessionsCopy = liveSessions.values.toList()
            liveSessions.clear()
            sessionsCopy.forEach { live ->
                live.readerJob.cancel()
                live.session.terminate()
                viewModelScope.launch(Dispatchers.IO) {
                    sessionManager.stopSession(live.sessionId)
                }
            }
            runtimeManager.terminateAllSessions()
            ForegroundLinuxService.updateActiveSessionCount(0)
            com.example.linux.runtime.SupportBundleExporter.recordLog("app", "All active Linux sessions terminated cleanly")
            postNotification("LinuxDesk Stopped", "All active Linux sessions terminated cleanly")
        }

        ForegroundLinuxService.onNewSessionRequested = {
            viewModelScope.launch(Dispatchers.Main) {
                addTerminalTab()
                launchApp(LinuxAppId.TERMINAL)
            }
        }

        viewModelScope.launch(Dispatchers.IO) {
            val reaped = sessionManager.reapOrphanedSessions()
            if (reaped > 0) {
                com.example.linux.runtime.SupportBundleExporter.recordLog("app", "Reaped $reaped orphaned PRoot process(es) on startup")
            }
            runtimeManager.refreshCapabilities()
            repository.ensureDefaultsSeeded(filesystem.rootDir.absolutePath)
            runtimeManager.syncDnsResolvConf(filesystem.rootDir)
            scanLinuxDesktopEntries()
            val initialCatalog = catalogManager.loadActiveCatalog()
            val memLimiterIncident = ThermalMemoryGuard.checkHistoricalMemoryLimiterExit(application)
            val initialThermal = ThermalMemoryGuard.queryCurrentThermalLevel(application)
            val memSwap = MemorySwapMonitor.sample(application)
            val pressure = ThermalMemoryGuard.evaluateMemoryPressure(memSwap)
            val lanIp = OpenSshHelper.getLocalLanIpv4Address()
            val sshOpen = OpenSshHelper.isLocalPortOpen(OpenSshHelper.DEFAULT_PORT)
            _uiState.update { cur ->
                cur.copy(
                    distroCatalog = initialCatalog,
                    sshLanIp = lanIp,
                    sshPort8022Open = sshOpen,
                    guardrail = cur.guardrail.copy(
                        thermalLevel = initialThermal,
                        memoryPressure = pressure,
                        memoryLimiterIncident = memLimiterIncident
                    )
                )
            }
            runSystemDoctor()
        }

        refreshFilesystemViews()

        viewModelScope.launch {
            settingsStore.settingsFlow.collect { saved ->
                val shouldAutoShowWizard = !keepAliveAutoChecked &&
                    !saved.keepAliveWizardDismissed &&
                    RealmeKeepAliveHelper.isRealmeFamily()
                if (!keepAliveAutoChecked) {
                    keepAliveAutoChecked = true
                }
                _uiState.update { cur ->
                    cur.copy(
                        settings = saved,
                        showKeepAliveWizard = cur.showKeepAliveWizard || shouldAutoShowWizard
                    )
                }
                val audioRunning = audioBridge.state.value.isRunning
                if (saved.audioBridgeEnabled && !audioRunning) {
                    audioBridge.start(port = 4713)
                } else if (!saved.audioBridgeEnabled && audioRunning) {
                    audioBridge.stop()
                }
                // Backfill synced palette if user previously had a custom wallpaper saved before color sync
                if (!saved.customWallpaperUri.isNullOrBlank() && saved.customAccentArgb == null) {
                    val filePath = Uri.parse(saved.customWallpaperUri).path
                    if (!filePath.isNullOrBlank()) {
                        viewModelScope.launch(Dispatchers.IO) {
                            val extracted = com.example.ui.theme.WallpaperColorExtractor.extractFromFile(File(filePath))
                            if (extracted != null) {
                                settingsStore.update {
                                    it.copy(
                                        customAccentArgb = extracted.accentArgb,
                                        customSurfaceArgb = extracted.surfaceArgb
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }

        viewModelScope.launch {
            displayClient.state.collect { disp ->
                _uiState.update { it.copy(displayState = disp) }
            }
        }

        viewModelScope.launch {
            audioBridge.state.collect { aud ->
                _uiState.update { it.copy(audioState = aud) }
            }
        }

        viewModelScope.launch {
            repository.desktopGridItems.collect { items ->
                _uiState.update { it.copy(desktopGridItems = items) }
            }
        }

        viewModelScope.launch {
            repository.instances.collect { instances ->
                _uiState.update { it.copy(linuxInstances = instances) }
            }
        }

        viewModelScope.launch {
            runtimeManager.state.collect { rt ->
                _uiState.update {
                    it.copy(
                        capabilities = rt.capabilities,
                        activeBackend = rt.activeBackend,
                        activeEngineNotes = rt.activeEngineNotes,
                        dnsServers = rt.dnsServers
                    )
                }
            }
        }

        viewModelScope.launch {
            ForegroundLinuxService.serviceState.collect { svc ->
                _uiState.update { it.copy(serviceSnapshot = svc) }
            }
        }

        startLiveTelemetryLoop()
    }

    private fun startLiveTelemetryLoop() {
        viewModelScope.launch(Dispatchers.IO) {
            val time24Fmt = SimpleDateFormat("HH:mm", Locale.getDefault())
            val time12Fmt = SimpleDateFormat("hh:mm a", Locale.US)
            val dateFmt = SimpleDateFormat("EEE MMM d", Locale.US)
            val weekdayFmt = SimpleDateFormat("EEEE", Locale.US)
            val fullDateFmt = SimpleDateFormat("dd MMMM,  yyyy.", Locale.US)
            val shortDateFmt = SimpleDateFormat("MM/dd/yyyy", Locale.US)
            var tick = 0
            while (isActive) {
                val curState = _uiState.value
                val openApps = HashSet<LinuxAppId>(4)
                for (w in curState.windows) {
                    if (!w.isMinimized) openApps.add(w.appId)
                }
                val monitorOpen = LinuxAppId.SYSTEM_MONITOR in openApps
                val settingsOpen = LinuxAppId.SETTINGS in openApps
                val filesOpen = LinuxAppId.FILES in openApps
                val softwareOpen = LinuxAppId.SOFTWARE_CENTER in openApps

                val now = Date()
                val telemetry = telemetryProvider.sample()
                val procs = if (monitorOpen && tick % 2 == 0) {
                    telemetryProvider.readProcesses()
                } else null
                val ports = if ((monitorOpen || settingsOpen || curState.isNetworkPopoverOpen) && tick % 3 == 0) {
                    telemetryProvider.readListeningPorts()
                } else null
                val storage = if ((monitorOpen || settingsOpen || filesOpen) && tick % 4 == 0) {
                    filesystem.getStorageStats()
                } else null
                val sshCheck = if ((settingsOpen || softwareOpen) && tick % 3 == 0) {
                    OpenSshHelper.getLocalLanIpv4Address() to OpenSshHelper.isLocalPortOpen(OpenSshHelper.DEFAULT_PORT)
                } else null
                val memPressure = if (tick % 3 == 0 && (monitorOpen || settingsOpen || curState.isQuickSettingsOpen || tick > 0)) {
                    val snap = MemorySwapMonitor.sample(getApplication())
                    ThermalMemoryGuard.evaluateMemoryPressure(snap, curState.guardrail.lastTrimLevel)
                } else null
                val use24 = curState.settings.use24HourClock

                _uiState.update { state ->
                    val nextCpu = (state.cpuHistory.drop(1) + telemetry.cpuUsagePercent)
                    val nextRam = (state.ramHistory.drop(1) + telemetry.memoryUsagePercent)
                    state.copy(
                        currentTimeText = if (use24) time24Fmt.format(now) else time12Fmt.format(now).uppercase(Locale.US),
                        currentDateText = dateFmt.format(now),
                        currentWeekdayText = weekdayFmt.format(now).uppercase(Locale.US),
                        currentFullDateText = fullDateFmt.format(now).uppercase(Locale.US),
                        currentShortDateText = shortDateFmt.format(now),
                        telemetry = telemetry,
                        cpuHistory = nextCpu,
                        ramHistory = nextRam,
                        processes = procs ?: state.processes,
                        listeningPorts = ports ?: state.listeningPorts,
                        storageStats = storage ?: state.storageStats,
                        sshLanIp = sshCheck?.first ?: state.sshLanIp,
                        sshPort8022Open = sshCheck?.second ?: state.sshPort8022Open,
                        guardrail = if (memPressure != null) {
                            state.guardrail.copy(memoryPressure = memPressure)
                        } else state.guardrail
                    )
                }
                tick++
                val needsFastUpdates = monitorOpen || settingsOpen || curState.isQuickSettingsOpen || curState.isNetworkPopoverOpen
                val cadenceMs = if (needsFastUpdates) 2000L else 10_000L
                delay(cadenceMs)
            }
        }
    }

    fun openSystemDoctor() {
        runSystemDoctor()
        _uiState.update { it.copy(requestedSettingsCategory = "DOCTOR") }
        launchApp(LinuxAppId.SETTINGS)
    }

    fun consumeRequestedSettingsCategory() {
        _uiState.update { it.copy(requestedSettingsCategory = null) }
    }

    private fun scanLinuxDesktopEntries() {
        val searchDirs = listOf(
            File(filesystem.rootDir, "usr/share/applications"),
            File(filesystem.homeDir, ".local/share/applications")
        )
        val parsed = mutableListOf<LinuxDesktopEntryApp>()
        searchDirs.forEach { dir ->
            dir.listFiles { f -> f.extension == "desktop" }?.forEach { file ->
                val map = file.readLines()
                    .filter { it.contains("=") && !it.trim().startsWith("#") }
                    .associate { line ->
                        val idx = line.indexOf('=')
                        line.substring(0, idx).trim() to line.substring(idx + 1).trim()
                    }
                val name = map["Name"] ?: return@forEach
                val exec = map["Exec"] ?: return@forEach
                parsed.add(
                    LinuxDesktopEntryApp(
                        id = file.nameWithoutExtension,
                        name = name,
                        execCommand = exec.replace("%u", "").replace("%f", "").trim(),
                        comment = map["Comment"] ?: "Linux .desktop application",
                        category = map["Categories"]?.substringBefore(';') ?: "Linux"
                    )
                )
            }
        }
        _uiState.update { it.copy(linuxDesktopEntries = parsed) }
    }

    private fun createWelcomeTerminalTab(startDir: String = LinuxFilesystem.HOME_VIRTUAL): TerminalTabState {
        val id = "term_${tabCounter++}"
        val caps = runtimeManager.state.value.capabilities
        val bbText = if (caps.busyboxAppletCount > 0) {
            "BusyBox ${caps.busyboxAppletCount} Linux cmds active"
        } else {
            "Host Linux shell"
        }
        val prootText = if (caps.prootBinaryPath != null) " • PRoot Rootless Ready" else ""
        val motdLines = listOf(
            "\u001B[1m\u001B[38;5;202mLinuxDesk Core OS\u001B[0m (${NativePtyBridge.queryKernelRelease()} • $bbText$prootText)",
            "\u001B[36m * Full Linux (apt/apk/python3/git/gcc):\u001B[0m run \u001B[33mdistro install alpine\u001B[0m (4 MB) or \u001B[33mdistro install ubuntu\u001B[0m (30 MB)",
            "\u001B[90m * Type 'busybox --list' for all ${if (caps.busyboxAppletCount > 0) caps.busyboxAppletCount else 396} instant commands, or 'help'\u001B[0m",
            ""
        ).map { TerminalLine(lineIdGen.incrementAndGet(), it) }
        return TerminalTabState(
            id = id,
            title = "BusyBox: ${filesystem.displayPromptPath(startDir)}",
            workingDir = startDir,
            lines = motdLines,
            isLiveContainer = false,
            backendBadge = if (caps.busyboxAppletCount > 0) "BusyBox (${caps.busyboxAppletCount})" else "Host sh",
            promptLabel = "ubuntu@linuxdesk"
        )
    }

    // --- Linux Service Power Controls ---

    fun startLinuxService() {
        val distro = _uiState.value.linuxInstances.firstOrNull { it.isDefault }?.name ?: "Ubuntu 24.04 LTS"
        val badge = _uiState.value.activeBackend.shortBadge
        val sessions = liveSessions.size.coerceAtLeast(1)
        runCatching {
            ForegroundLinuxService.startService(getApplication(), distro, badge, sessions)
            postNotification("LinuxDesk Service Active", "$distro running in foreground service")
        }.onFailure {
            postNotification("Service Note", "Running interactive Linux runtime in-process")
        }
    }

    fun stopLinuxService() {
        liveSessions.values.forEach { live ->
            live.readerJob.cancel()
            live.session.terminate()
        }
        liveSessions.clear()
        runtimeManager.terminateAllSessions()
        runCatching { ForegroundLinuxService.stopService(getApplication()) }
        postNotification("LinuxDesk Stopped", "Background Linux service stopped")
    }

    fun toggleServiceWakeLock() {
        if (!_uiState.value.serviceSnapshot.isRunning) {
            startLinuxService()
        }
        ForegroundLinuxService.toggleWakeLock(getApplication())
    }

    fun toggleServiceWifiLock() {
        if (!_uiState.value.serviceSnapshot.isRunning) {
            startLinuxService()
        }
        ForegroundLinuxService.toggleWifiLock(getApplication())
    }

    fun openKeepAliveWizard() {
        _uiState.update { it.copy(showKeepAliveWizard = true) }
    }

    fun dismissKeepAliveWizard(dontShowAgain: Boolean) {
        _uiState.update { it.copy(showKeepAliveWizard = false) }
        if (dontShowAgain) {
            updateSettings { it.copy(keepAliveWizardDismissed = true) }
        }
    }

    fun refreshDistroCatalog(url: String) {
        val trimmed = url.trim()
        if (trimmed.isEmpty() || DistroCatalogManager.isPlaceholderCatalogUrl(trimmed)) {
            resetDistroCatalog()
            return
        }
        _uiState.update { it.copy(catalogRefreshing = true, catalogStatusMessage = "Fetching HTTPS catalog…") }
        viewModelScope.launch(Dispatchers.IO) {
            catalogManager.refreshFromHttpsUrl(trimmed).fold(
                onSuccess = { catalog ->
                    updateSettings { it.copy(distroCatalogUrl = trimmed) }
                    _uiState.update {
                        it.copy(
                            distroCatalog = catalog,
                            catalogRefreshing = false,
                            catalogStatusMessage = "Updated (${catalog.distros.size} distros • ${catalog.updatedAt.ifBlank { "latest" }})"
                        )
                    }
                    postNotification("Catalog Refreshed", "Loaded ${catalog.distros.size} HTTPS Linux distros")
                },
                onFailure = { err ->
                    _uiState.update {
                        it.copy(
                            catalogRefreshing = false,
                            catalogStatusMessage = "Refresh failed: ${err.message?.take(70)}"
                        )
                    }
                    postNotification("Catalog Error", err.message?.take(80) ?: "Failed to fetch catalog")
                }
            )
        }
    }

    fun resetDistroCatalog() {
        viewModelScope.launch(Dispatchers.IO) {
            val bundled = catalogManager.resetToBundledCatalog()
            updateSettings { it.copy(distroCatalogUrl = "") }
            _uiState.update {
                it.copy(
                    distroCatalog = bundled,
                    catalogRefreshing = false,
                    catalogStatusMessage = "Restored bundled catalog (${bundled.distros.size} distros)"
                )
            }
            postNotification("Catalog Restored", "Using bundled distros.json")
        }
    }

    fun exportSupportBundle(destinationUri: Uri) {
        viewModelScope.launch(Dispatchers.IO) {
            val tempZip = File(getApplication<Application>().cacheDir, "linuxdesk_support_${System.currentTimeMillis()}.zip")
            val distrosDir = File(getApplication<Application>().filesDir, "distros")
            com.example.linux.runtime.SupportBundleExporter.exportToZip(
                context = getApplication(),
                outputFile = tempZip,
                sessions = sessionManager.sessions.value,
                distrosRootDir = distrosDir
            ).fold(
                onSuccess = { zipFile ->
                    runCatching {
                        getApplication<Application>().contentResolver.openOutputStream(destinationUri)?.use { out ->
                            zipFile.inputStream().use { inp -> inp.copyTo(out) }
                        } ?: error("Could not open destination URI")
                        postNotification("Support Bundle Exported", "Saved diagnostics & scrubbed logs (.zip)")
                    }.onFailure { err ->
                        postNotification("Export Failed", err.message ?: "Unable to write support bundle")
                    }
                    zipFile.delete()
                },
                onFailure = { err ->
                    postNotification("Export Failed", err.message ?: "Unable to build support bundle")
                }
            )
        }
    }

    fun rebootLinuxRuntime() {
        val sessionsCopy = liveSessions.values.toList()
        liveSessions.clear()
        sessionsCopy.forEach { live ->
            live.readerJob.cancel()
            live.session.terminate()
            viewModelScope.launch(Dispatchers.IO) {
                sessionManager.stopSession(live.sessionId)
            }
        }
        ForegroundLinuxService.updateActiveSessionCount(0)
        runtimeManager.terminateAllSessions()
        runtimeManager.refreshCapabilities()
        runtimeManager.syncDnsResolvConf(filesystem.rootDir)
        viewModelScope.launch(Dispatchers.IO) {
            sessionManager.reapOrphanedSessions()
            _uiState.value.linuxInstances
                .filter { it.status == LinuxInstanceStatus.RUNNING.name }
                .forEach { inst ->
                    repository.upsertInstance(inst.copy(status = LinuxInstanceStatus.STOPPED.name))
                }
        }
        startLinuxService()
        com.example.linux.runtime.SupportBundleExporter.recordLog("app", "LinuxCore rebooted; DNS synced & engines refreshed")
        postNotification("LinuxCore Rebooted", "Synced DNS & refreshed runtime engines")
    }

    fun switchPreferredBackend(backend: LinuxBackendType) {
        viewModelScope.launch(Dispatchers.IO) {
            val def = _uiState.value.linuxInstances.firstOrNull { it.isDefault }
            if (def != null) {
                repository.updateInstanceBackend(def.id, backend)
            }
            _uiState.update { it.copy(activeBackend = backend, activeEngineNotes = backend.description) }
            postNotification("Engine Switched", "Active backend set to ${backend.displayName}")
        }
    }

    // --- Window Management (Maximized + Freeform Drag/Resize + Snap Half-Screen) ---

    fun launchApp(appId: LinuxAppId, defaultMode: WindowMode = WindowMode.MAXIMIZED) {
        _uiState.update { state ->
            val existing = state.windows.firstOrNull { it.appId == appId }
            val nextZ = ++windowZCounter
            if (existing != null) {
                val restoredMode = if (existing.isMinimized) WindowMode.MAXIMIZED else existing.windowMode
                val updatedWindows = state.windows.map {
                    if (it.id == existing.id) it.copy(windowMode = restoredMode, zIndex = nextZ) else it
                }
                val newSecondary = if (state.settings.splitScreenEnabled && state.activeWindowId != null && state.activeWindowId != existing.id) {
                    state.activeWindowId
                } else if (state.secondaryWindowId == existing.id) {
                    null
                } else {
                    state.secondaryWindowId
                }
                state.copy(
                    windows = updatedWindows,
                    activeWindowId = existing.id,
                    secondaryWindowId = newSecondary,
                    isDashOpen = false,
                    isQuickSettingsOpen = false,
                    isNetworkPopoverOpen = false
                )
            } else {
                val cascadeOffset = (state.windows.size % 5) * 26f
                val win = DesktopWindow(
                    id = "win_${appId.name.lowercase(Locale.US)}",
                    appId = appId,
                    title = appId.displayName,
                    windowMode = defaultMode,
                    zIndex = nextZ,
                    xDp = 18f + cascadeOffset,
                    yDp = 14f + cascadeOffset,
                    widthDp = 520f,
                    heightDp = 400f
                )
                persistWindow(win, isOpen = true)
                val newSecondary = if (state.settings.splitScreenEnabled && state.activeWindowId != null) {
                    state.activeWindowId
                } else {
                    state.secondaryWindowId
                }
                state.copy(
                    windows = state.windows + win,
                    activeWindowId = win.id,
                    secondaryWindowId = newSecondary,
                    isDashOpen = false,
                    isQuickSettingsOpen = false,
                    isNetworkPopoverOpen = false
                )
            }
        }
        if (appId == LinuxAppId.FILES) {
            refreshFilesystemViews()
        }
    }

    fun focusWindow(windowId: String) {
        _uiState.update { state ->
            val nextZ = ++windowZCounter
            val updated = state.windows.map {
                if (it.id == windowId) {
                    val mode = if (it.isMinimized) WindowMode.MAXIMIZED else it.windowMode
                    it.copy(windowMode = mode, zIndex = nextZ)
                } else it
            }
            state.copy(
                windows = updated,
                activeWindowId = windowId,
                isDashOpen = false,
                isQuickSettingsOpen = false,
                isNetworkPopoverOpen = false
            )
        }
    }

    fun setWindowMode(windowId: String, mode: WindowMode) {
        _uiState.update { state ->
            val nextZ = ++windowZCounter
            val updated = state.windows.map {
                if (it.id == windowId) {
                    val nextWin = it.copy(windowMode = mode, zIndex = nextZ)
                    persistWindow(nextWin, isOpen = true)
                    nextWin
                } else it
            }
            val nextActive = if (mode == WindowMode.MINIMIZED && state.activeWindowId == windowId) {
                updated.filter { !it.isMinimized }.maxByOrNull { it.zIndex }?.id
            } else if (mode != WindowMode.MINIMIZED) {
                windowId
            } else state.activeWindowId

            state.copy(
                windows = updated,
                activeWindowId = nextActive
            )
        }
    }

    fun moveWindow(windowId: String, deltaXDp: Float, deltaYDp: Float, maxWidthDp: Float, maxHeightDp: Float) {
        _uiState.update { state ->
            val updated = state.windows.map { w ->
                if (w.id == windowId) {
                    val baseW = if (w.windowMode == WindowMode.MAXIMIZED) {
                        computeFloatingWidth(maxWidthDp)
                    } else w.widthDp
                    val baseH = if (w.windowMode == WindowMode.MAXIMIZED) {
                        computeFloatingHeight(maxHeightDp)
                    } else w.heightDp
                    val startX = if (w.windowMode == WindowMode.MAXIMIZED) {
                        ((maxWidthDp - baseW) / 2f).coerceAtLeast(8f)
                    } else w.xDp
                    val startY = if (w.windowMode == WindowMode.MAXIMIZED) 12f else w.yDp
                    val nextX = (startX + deltaXDp).coerceIn(0f, (maxWidthDp - 100f).coerceAtLeast(0f))
                    val nextY = (startY + deltaYDp).coerceIn(0f, (maxHeightDp - 64f).coerceAtLeast(0f))
                    w.copy(
                        xDp = nextX,
                        yDp = nextY,
                        widthDp = baseW,
                        heightDp = baseH,
                        windowMode = WindowMode.FLOATING
                    )
                } else w
            }
            state.copy(
                windows = updated,
                settings = if (state.settings.splitScreenEnabled) state.settings.copy(splitScreenEnabled = false) else state.settings
            )
        }
    }

    fun resizeWindow(windowId: String, deltaWDp: Float, deltaHDp: Float, maxWidthDp: Float, maxHeightDp: Float) {
        _uiState.update { state ->
            val updated = state.windows.map { w ->
                if (w.id == windowId) {
                    val nextW = (w.widthDp + deltaWDp).coerceIn(240f, maxWidthDp.coerceAtLeast(260f))
                    val nextH = (w.heightDp + deltaHDp).coerceIn(200f, maxHeightDp.coerceAtLeast(220f))
                    w.copy(widthDp = nextW, heightDp = nextH, windowMode = WindowMode.FLOATING)
                } else w
            }
            state.copy(windows = updated)
        }
    }

    fun persistWindowGeometry(windowId: String) {
        val win = _uiState.value.windows.firstOrNull { it.id == windowId } ?: return
        viewModelScope.launch(Dispatchers.IO) {
            repository.updateWindowGeometry(win.id, win.xDp, win.yDp, win.widthDp, win.heightDp)
        }
    }

    fun snapWindow(windowId: String, targetMode: WindowMode) {
        _uiState.update { state ->
            val nextZ = ++windowZCounter
            val updated = state.windows.map { w ->
                if (w.id == windowId) {
                    val nextWin = w.copy(windowMode = targetMode, zIndex = nextZ)
                    persistWindow(nextWin, isOpen = true)
                    nextWin
                } else w
            }
            val splitOn = targetMode == WindowMode.SNAP_LEFT || targetMode == WindowMode.SNAP_RIGHT
            val nextSettings = if (!splitOn && state.settings.splitScreenEnabled) {
                state.settings.copy(splitScreenEnabled = false)
            } else state.settings
            state.copy(
                windows = updated,
                activeWindowId = windowId,
                secondaryWindowId = if (splitOn) {
                    updated.firstOrNull { !it.isMinimized && it.id != windowId }?.id
                } else null,
                settings = nextSettings
            )
        }
    }

    fun cycleNextWindow() {
        _uiState.update { state ->
            if (state.windows.isEmpty()) return@update state
            val ordered = state.windows.sortedBy { it.id }
            val currentIdx = ordered.indexOfFirst { it.id == state.activeWindowId }
            val nextWin = ordered[(currentIdx + 1) % ordered.size]
            val nextZ = ++windowZCounter
            val updated = state.windows.map {
                if (it.id == nextWin.id) {
                    val restoredMode = if (it.isMinimized) WindowMode.MAXIMIZED else it.windowMode
                    it.copy(windowMode = restoredMode, zIndex = nextZ)
                } else it
            }
            state.copy(
                windows = updated,
                activeWindowId = nextWin.id,
                isDashOpen = false,
                isQuickSettingsOpen = false,
                isNetworkPopoverOpen = false
            )
        }
    }

    fun minimizeWindow(windowId: String) = setWindowMode(windowId, WindowMode.MINIMIZED)

    private fun computeFloatingWidth(workspaceWidthDp: Float): Float {
        if (workspaceWidthDp <= 0f) return 340f
        return if (workspaceWidthDp < 600f) {
            (workspaceWidthDp * 0.88f).coerceIn(260f, (workspaceWidthDp - 16f).coerceAtLeast(260f))
        } else {
            (workspaceWidthDp * 0.72f).coerceIn(420f, 780f.coerceAtMost(workspaceWidthDp - 24f))
        }
    }

    private fun computeFloatingHeight(workspaceHeightDp: Float): Float {
        if (workspaceHeightDp <= 0f) return 420f
        return if (workspaceHeightDp > 600f) {
            (workspaceHeightDp * 0.68f).coerceIn(260f, 580f.coerceAtMost(workspaceHeightDp - 48f))
        } else {
            (workspaceHeightDp * 0.78f).coerceIn(220f, (workspaceHeightDp - 24f).coerceAtLeast(220f))
        }
    }

    fun toggleMaximizeRestore(
        windowId: String,
        workspaceWidthDp: Float = 400f,
        workspaceHeightDp: Float = 700f
    ) {
        _uiState.update { state ->
            val target = state.windows.firstOrNull { it.id == windowId } ?: return@update state
            val nextZ = ++windowZCounter
            val restoringToFloating = target.windowMode == WindowMode.MAXIMIZED && !state.settings.splitScreenEnabled
            val nextMode = if (restoringToFloating) WindowMode.FLOATING else WindowMode.MAXIMIZED
            val windowIndex = state.windows.indexOfFirst { it.id == windowId }.coerceAtLeast(0)

            val updated = state.windows.map { win ->
                if (win.id != windowId) {
                    win
                } else if (restoringToFloating) {
                    val needsResize = win.widthDp > workspaceWidthDp * 0.94f ||
                        win.heightDp > workspaceHeightDp * 0.88f ||
                        win.widthDp < 240f ||
                        win.heightDp < 200f
                    val floatW = if (needsResize) computeFloatingWidth(workspaceWidthDp) else win.widthDp
                    val floatH = if (needsResize) computeFloatingHeight(workspaceHeightDp) else win.heightDp
                    val cascade = (windowIndex % 4) * 14f
                    val maxX = (workspaceWidthDp - floatW).coerceAtLeast(8f)
                    val maxY = (workspaceHeightDp - floatH).coerceAtLeast(8f)
                    val floatX = if (needsResize || win.xDp > maxX) {
                        ((workspaceWidthDp - floatW) / 2f + cascade).coerceIn(8f, maxX)
                    } else win.xDp.coerceIn(0f, maxX)
                    val floatY = if (needsResize || win.yDp > maxY) {
                        ((workspaceHeightDp - floatH) * 0.35f + cascade).coerceIn(10f, maxY)
                    } else win.yDp.coerceIn(0f, maxY)

                    val nextWin = win.copy(
                        windowMode = WindowMode.FLOATING,
                        zIndex = nextZ,
                        xDp = floatX,
                        yDp = floatY,
                        widthDp = floatW,
                        heightDp = floatH
                    )
                    persistWindow(nextWin, isOpen = true)
                    nextWin
                } else {
                    val nextWin = win.copy(windowMode = nextMode, zIndex = nextZ)
                    persistWindow(nextWin, isOpen = true)
                    nextWin
                }
            }

            state.copy(
                windows = updated,
                activeWindowId = windowId,
                secondaryWindowId = null,
                settings = if (state.settings.splitScreenEnabled) {
                    state.settings.copy(splitScreenEnabled = false)
                } else state.settings
            )
        }
    }

    fun closeWindow(windowId: String) {
        viewModelScope.launch(Dispatchers.IO) { repository.closeWindowState(windowId) }
        _uiState.update { state ->
            val remaining = state.windows.filterNot { it.id == windowId }
            val nextActive = if (state.activeWindowId == windowId) {
                remaining.filter { !it.isMinimized }.maxByOrNull { it.zIndex }?.id
            } else state.activeWindowId
            val nextSecondary = if (state.secondaryWindowId == windowId) null else state.secondaryWindowId
            state.copy(
                windows = remaining,
                activeWindowId = nextActive,
                secondaryWindowId = nextSecondary
            )
        }
    }

    fun showDesktop() {
        _uiState.update { state ->
            state.copy(
                windows = state.windows.map { it.copy(windowMode = WindowMode.MINIMIZED) },
                activeWindowId = null,
                secondaryWindowId = null,
                isDashOpen = false,
                isQuickSettingsOpen = false,
                isNetworkPopoverOpen = false
            )
        }
    }

    fun closeAllWindows() {
        val currentIds = _uiState.value.windows.map { it.id }
        viewModelScope.launch(Dispatchers.IO) {
            currentIds.forEach { repository.closeWindowState(it) }
        }
        _uiState.update { state ->
            state.copy(
                windows = emptyList(),
                activeWindowId = null,
                secondaryWindowId = null,
                isDashOpen = false,
                isQuickSettingsOpen = false,
                isNetworkPopoverOpen = false
            )
        }
    }

    fun toggleDash() {
        _uiState.update {
            it.copy(
                isDashOpen = !it.isDashOpen,
                isQuickSettingsOpen = false,
                isNetworkPopoverOpen = false
            )
        }
    }

    fun toggleQuickSettings() {
        val opening = !_uiState.value.isQuickSettingsOpen
        val liveVol = if (opening) readSystemMediaVolume() else _uiState.value.systemVolume
        _uiState.update {
            it.copy(
                isQuickSettingsOpen = opening,
                isDashOpen = false,
                isNetworkPopoverOpen = false,
                systemVolume = liveVol
            )
        }
    }

    private fun readSystemMediaVolume(): Float {
        return runCatching {
            val am = getApplication<Application>().getSystemService(Context.AUDIO_SERVICE) as? AudioManager
            val max = am?.getStreamMaxVolume(AudioManager.STREAM_MUSIC)?.coerceAtLeast(1) ?: return 0.7f
            val cur = am.getStreamVolume(AudioManager.STREAM_MUSIC)
            (cur.toFloat() / max.toFloat()).coerceIn(0f, 1f)
        }.getOrDefault(0.7f)
    }

    fun setSystemVolume(fraction: Float) {
        val clamped = fraction.coerceIn(0f, 1f)
        if (clamped > 0.02f) lastNonZeroVolume = clamped
        runCatching {
            val am = getApplication<Application>().getSystemService(Context.AUDIO_SERVICE) as? AudioManager
            if (am != null) {
                val max = am.getStreamMaxVolume(AudioManager.STREAM_MUSIC).coerceAtLeast(1)
                val target = kotlin.math.round(clamped * max).toInt().coerceIn(0, max)
                am.setStreamVolume(AudioManager.STREAM_MUSIC, target, 0)
            }
        }
        _uiState.update { it.copy(systemVolume = clamped) }
    }

    fun toggleMuteSystemVolume() {
        val cur = _uiState.value.systemVolume
        if (cur > 0.02f) {
            lastNonZeroVolume = cur
            setSystemVolume(0f)
        } else {
            setSystemVolume(lastNonZeroVolume.coerceIn(0.25f, 1.0f))
        }
    }

    fun toggleNetworkPopover() {
        _uiState.update {
            it.copy(
                isNetworkPopoverOpen = !it.isNetworkPopoverOpen,
                isDashOpen = false,
                isQuickSettingsOpen = false
            )
        }
    }

    fun dismissOverlays() {
        _uiState.update {
            it.copy(
                isDashOpen = false,
                isQuickSettingsOpen = false,
                isNetworkPopoverOpen = false
            )
        }
    }

    fun toggleSplitScreen() {
        viewModelScope.launch {
            settingsStore.update { it.copy(splitScreenEnabled = !it.splitScreenEnabled) }
        }
        _uiState.update { state ->
            val nextSplit = !state.settings.splitScreenEnabled
            val second = if (nextSplit) {
                state.windows.firstOrNull { !it.isMinimized && it.id != state.activeWindowId }?.id
                    ?: state.windows.firstOrNull { it.id != state.activeWindowId }?.id
            } else null
            val unminimized = if (second != null) {
                state.windows.map { if (it.id == second) it.copy(windowMode = WindowMode.MAXIMIZED) else it }
            } else state.windows
            state.copy(windows = unminimized, secondaryWindowId = second)
        }
    }

    // --- Desktop Icon Grid Reordering (Persisted in Room) ---

    fun swapDesktopGridItem(itemId: String, delta: Int) {
        viewModelScope.launch(Dispatchers.IO) {
            val current = _uiState.value.desktopGridItems.map { it.id }.toMutableList()
            val idx = current.indexOf(itemId)
            val targetIdx = (idx + delta).coerceIn(0, current.lastIndex)
            if (idx >= 0 && idx != targetIdx) {
                val moved = current.removeAt(idx)
                current.add(targetIdx, moved)
                repository.reorderDesktopItems(current)
            }
        }
    }

    fun moveDesktopGridItemToIndex(itemId: String, targetIndex: Int) {
        viewModelScope.launch(Dispatchers.IO) {
            val current = _uiState.value.desktopGridItems.map { it.id }.toMutableList()
            val fromIdx = current.indexOf(itemId)
            if (fromIdx < 0 || current.isEmpty()) return@launch
            val clamped = targetIndex.coerceIn(0, current.lastIndex)
            if (fromIdx != clamped) {
                val moved = current.removeAt(fromIdx)
                current.add(clamped, moved)
                repository.reorderDesktopItems(current)
            }
        }
    }

    fun removeDesktopGridItem(itemId: String) {
        viewModelScope.launch(Dispatchers.IO) {
            repository.removeDesktopItem(itemId)
        }
    }

    private fun persistWindow(win: DesktopWindow, isOpen: Boolean) {
        viewModelScope.launch(Dispatchers.IO) {
            repository.saveWindowState(
                AppWindowStateEntity(
                    windowId = win.id,
                    appId = win.appId.name,
                    title = win.title,
                    windowMode = win.windowMode.name,
                    zIndex = win.zIndex,
                    xDp = win.xDp,
                    yDp = win.yDp,
                    widthDp = win.widthDp,
                    heightDp = win.heightDp,
                    isOpen = isOpen
                )
            )
        }
    }

    // --- Settings ---

    fun updateSettings(transform: (DesktopSettings) -> DesktopSettings) {
        viewModelScope.launch {
            settingsStore.update(transform)
        }
    }

    fun setCustomWallpaperFromUri(uri: Uri) {
        viewModelScope.launch(Dispatchers.IO) {
            val app = getApplication<Application>()
            val outFile = File(filesystem.picturesDir, ".linuxdesk_custom_wallpaper.jpg")
            runCatching {
                app.contentResolver.openInputStream(uri)?.use { input ->
                    outFile.outputStream().use { output -> input.copyTo(output) }
                } ?: error("Cannot read selected image")
                val extracted = com.example.ui.theme.WallpaperColorExtractor.extractFromFile(outFile)
                val fileUri = Uri.fromFile(outFile).toString()
                settingsStore.update {
                    it.copy(
                        customWallpaperUri = fileUri,
                        customAccentArgb = extracted?.accentArgb,
                        customSurfaceArgb = extracted?.surfaceArgb
                    )
                }
                postNotification("Wallpaper & Colors Synced", "Applied custom wallpaper and synced system palette")
            }.onFailure {
                postNotification("Wallpaper Error", it.message ?: "Failed to apply custom wallpaper")
            }
        }
    }

    fun clearCustomWallpaper() {
        viewModelScope.launch {
            settingsStore.update {
                it.copy(
                    customWallpaperUri = null,
                    customAccentArgb = null,
                    customSurfaceArgb = null
                )
            }
            postNotification("Wallpaper Reset", "Restored preset wallpaper and synced theme colors")
        }
    }

    // --- Filesystem & Nautilus ---

    private var fsRefreshJob: Job? = null

    fun refreshFilesystemViews() {
        fsRefreshJob?.cancel()
        fsRefreshJob = viewModelScope.launch(Dispatchers.IO) {
            val stateSnap = _uiState.value
            val currentDir = stateSnap.filesCurrentDir
            val showRecent = stateSnap.filesShowRecent
            val showHidden = stateSnap.filesShowHidden
            val desktopItems = filesystem.listDirectory(LinuxFilesystem.DESKTOP_VIRTUAL, showHidden = false)
            val entries = if (showRecent) {
                filesystem.listRecentFiles()
            } else {
                filesystem.listDirectory(currentDir, showHidden = showHidden)
            }
            val installed = packageManager.getInstalledNames()
            val stats = filesystem.getStorageStats()
            val hasTrash = filesystem.trashDir.listFiles()?.isNotEmpty() == true
            _uiState.update {
                it.copy(
                    desktopFiles = desktopItems,
                    filesEntries = entries,
                    installedPackages = installed,
                    storageStats = stats,
                    trashHasItems = hasTrash,
                    fsRevision = it.fsRevision + 1
                )
            }
        }
    }

    fun openFilesAt(virtualPath: String, showRecent: Boolean = false) {
        _uiState.update {
            it.copy(
                filesCurrentDir = virtualPath,
                filesShowRecent = showRecent
            )
        }
        refreshFilesystemViews()
        launchApp(LinuxAppId.FILES)
    }

    fun navigateFiles(virtualPath: String, showRecent: Boolean = false) {
        _uiState.update {
            it.copy(
                filesCurrentDir = virtualPath,
                filesShowRecent = showRecent
            )
        }
        refreshFilesystemViews()
    }

    fun toggleShowHiddenFiles() {
        _uiState.update { it.copy(filesShowHidden = !it.filesShowHidden) }
        refreshFilesystemViews()
    }

    fun createFolder(parentDir: String, name: String) {
        filesystem.createFolder(parentDir, name).fold(
            onSuccess = {
                refreshFilesystemViews()
                postNotification("Folder Created", "Created ${it.name}")
            },
            onFailure = { postNotification("Error", it.message ?: "Failed to create folder") }
        )
    }

    fun createNewFile(parentDir: String, name: String, openInEditor: Boolean = false) {
        filesystem.createFile(parentDir, name, "").fold(
            onSuccess = { entry ->
                refreshFilesystemViews()
                if (openInEditor) {
                    openInEditor(entry.virtualPath)
                } else {
                    postNotification("File Created", "Created ${entry.name}")
                }
            },
            onFailure = { postNotification("Error", it.message ?: "Failed to create file") }
        )
    }

    fun renameFile(virtualPath: String, newName: String) {
        filesystem.rename(virtualPath, newName).fold(
            onSuccess = {
                refreshFilesystemViews()
                postNotification("Renamed", "Renamed to ${it.name}")
            },
            onFailure = { postNotification("Error", it.message ?: "Rename failed") }
        )
    }

    fun setClipboard(virtualPath: String, isCut: Boolean) {
        _uiState.update { it.copy(fileClipboard = FileClipboard(virtualPath, isCut)) }
        postNotification(if (isCut) "Cut" else "Copied", "Ready to paste into any folder")
    }

    fun pasteClipboard(destDir: String) {
        val clip = _uiState.value.fileClipboard ?: return
        filesystem.copyOrMove(clip.sourceVirtualPath, destDir, move = clip.isCut).fold(
            onSuccess = {
                if (clip.isCut) _uiState.update { s -> s.copy(fileClipboard = null) }
                refreshFilesystemViews()
                postNotification("Pasted", "Placed ${it.name} in ${filesystem.displayPromptPath(destDir)}")
            },
            onFailure = { postNotification("Paste Error", it.message ?: "Paste failed") }
        )
    }

    fun deleteFile(virtualPath: String) {
        filesystem.moveToTrash(virtualPath).fold(
            onSuccess = {
                refreshFilesystemViews()
                postNotification("Moved to Trash", "Item moved to ~/.local/share/Trash")
            },
            onFailure = { postNotification("Error", it.message ?: "Delete failed") }
        )
    }

    fun restoreFromTrash(virtualPath: String) {
        filesystem.restoreFromTrash(virtualPath).fold(
            onSuccess = {
                refreshFilesystemViews()
                postNotification("Restored", "${it.name} restored to Home")
            },
            onFailure = { postNotification("Error", it.message ?: "Restore failed") }
        )
    }

    fun emptyTrash() {
        filesystem.emptyTrash()
        refreshFilesystemViews()
        postNotification("Trash Emptied", "All deleted items permanently removed")
    }

    fun importAndroidUri(uri: Uri, targetDir: String = _uiState.value.filesCurrentDir) {
        viewModelScope.launch(Dispatchers.IO) {
            filesystem.importUriToDirectory(uri, targetDir).fold(
                onSuccess = { entry ->
                    refreshFilesystemViews()
                    postNotification("Imported to Linux", "Saved ${entry.name} to ${filesystem.displayPromptPath(targetDir)}")
                },
                onFailure = {
                    postNotification("Import Failed", it.message ?: "Unable to import file")
                }
            )
        }
    }

    fun extractArchive(archiveVirtualPath: String) {
        viewModelScope.launch(Dispatchers.IO) {
            filesystem.extractArchive(archiveVirtualPath).fold(
                onSuccess = { destPath ->
                    refreshFilesystemViews()
                    postNotification("Archive Extracted", "Extracted to ${filesystem.displayPromptPath(destPath)}")
                },
                onFailure = {
                    postNotification("Extract Failed", it.message ?: "Unable to extract archive")
                }
            )
        }
    }

    fun compressToZip(sourceVirtualPath: String) {
        viewModelScope.launch(Dispatchers.IO) {
            filesystem.compressToZip(sourceVirtualPath).fold(
                onSuccess = { entry ->
                    refreshFilesystemViews()
                    postNotification("Archive Created", "Compressed ${entry.name}")
                },
                onFailure = {
                    postNotification("Compress Failed", it.message ?: "Unable to compress item")
                }
            )
        }
    }

    fun updateFilePermissions(virtualPath: String, readable: Boolean, writable: Boolean, executable: Boolean) {
        filesystem.setPermissions(virtualPath, readable, writable, executable).fold(
            onSuccess = { entry ->
                refreshFilesystemViews()
                postNotification("Permissions Updated", "${entry.name}: ${entry.permissions}")
            },
            onFailure = {
                postNotification("chmod Failed", it.message ?: "Unable to update permissions")
            }
        )
    }

    fun killProcess(pidStr: String, force: Boolean = false) {
        viewModelScope.launch(Dispatchers.IO) {
            telemetryProvider.sendKillSignal(pidStr, force).fold(
                onSuccess = { msg ->
                    val updated = telemetryProvider.readProcesses()
                    _uiState.update { it.copy(processes = updated) }
                    postNotification("Signal Sent", msg)
                },
                onFailure = {
                    postNotification("Kill Failed", it.message ?: "Permission denied for PID $pidStr")
                }
            )
        }
    }

    fun resetLinuxRootFs() {
        filesystem.resetRootFs()
        refreshFilesystemViews()
        postNotification("System Reset", "Restored fresh /home/ubuntu environment")
    }

    // --- Cross-App Openers & Multi-Tab Code Editor ---

    fun openEntry(virtualPath: String) {
        val file = filesystem.resolveToRealFile(virtualPath)
        val ext = file.extension.lowercase(Locale.US)
        when {
            file.isDirectory -> openFilesAt(virtualPath)
            ext in setOf("png", "jpg", "jpeg", "webp", "gif", "bmp") -> {
                _uiState.update { it.copy(imageViewerPath = virtualPath) }
                launchApp(LinuxAppId.IMAGE_VIEWER)
            }
            ext in setOf("csv", "lxsheet") -> {
                _uiState.update { it.copy(spreadsheetFilePath = virtualPath) }
                launchApp(LinuxAppId.SPREADSHEET)
            }
            ext in setOf("mp3", "wav", "ogg", "m4a", "flac", "aac") -> {
                _uiState.update { it.copy(mediaFilePath = virtualPath) }
                launchApp(LinuxAppId.MEDIA_PLAYER)
            }
            file.name.endsWith(".zip", true) || file.name.endsWith(".tar.gz", true) ||
                file.name.endsWith(".tgz", true) || file.name.endsWith(".tar", true) ||
                file.name.endsWith(".tar.xz", true) -> {
                extractArchive(virtualPath)
            }
            com.example.linux.runtime.LinuxPackageFileInstaller.isAutoInstallPackage(file.name) -> {
                installOrRunLinuxFile(virtualPath)
            }
            else -> openInEditor(virtualPath)
        }
    }

    fun installOrRunLinuxFile(virtualPath: String) {
        val file = filesystem.resolveToRealFile(virtualPath)
        if (!file.exists() || file.isDirectory) {
            postNotification("Install Error", "File not found: ${file.name}")
            return
        }
        val prootPath = com.example.linux.runtime.LinuxPackageFileInstaller.mapVirtualPathToProotPath(virtualPath)
        val installCmd = com.example.linux.runtime.LinuxPackageFileInstaller.buildInstallOrRunCommand(file.name, prootPath)
        val preferredPm = com.example.linux.runtime.LinuxPackageFileInstaller.preferredPackageManagerForFile(file.name)

        val installedContainers = _uiState.value.linuxInstances.filter { inst ->
            inst.distroId != "host-sandbox" &&
                RootFsPathUtils.hasValidRootFsShell(File(inst.rootfsPath))
        }
        if (installedContainers.isEmpty()) {
            launchApp(LinuxAppId.SOFTWARE_CENTER)
            postNotification(
                "Install a Linux Distro First",
                "Install Ubuntu or Alpine in Software Center, then tap ${file.name} again"
            )
            return
        }

        val matchingInstance = if (preferredPm != null) {
            installedContainers.firstOrNull { inst ->
                val knownPm = LinuxDistro.entries.firstOrNull { it.id == inst.distroId }?.packageManager
                    ?: RootFsPathUtils.detectPackageManager(File(inst.rootfsPath))
                knownPm.equals(preferredPm, ignoreCase = true)
            }
        } else null
        val targetInstance = matchingInstance ?: installedContainers.first()

        // Reuse an already-running live PRoot tab for this distro if present
        val liveTab = _uiState.value.terminalTabs.firstOrNull { tab ->
            tab.isLiveContainer && tab.containerDistroId == targetInstance.distroId && liveSessions.containsKey(tab.id)
        }
        if (liveTab != null) {
            selectTerminalTab(liveTab.id)
            launchApp(LinuxAppId.TERMINAL)
            liveSessions[liveTab.id]?.session?.writeText("$installCmd\n")
            postNotification("Installing in ${targetInstance.name}", file.name)
        } else {
            launchLinuxInstanceTab(targetInstance, initialCommand = installCmd)
            postNotification("Launching ${targetInstance.name}", "Installing ${file.name}...")
        }
    }

    fun openInEditor(virtualPath: String) {
        if (virtualPath.isBlank()) {
            launchApp(LinuxAppId.EDITOR)
            return
        }
        val existingTab = _uiState.value.editorTabs.firstOrNull { it.filePath == virtualPath }
        if (existingTab != null) {
            _uiState.update {
                it.copy(
                    activeEditorTabId = existingTab.id,
                    editorFilePath = existingTab.filePath,
                    editorContent = existingTab.content,
                    editorDirty = existingTab.isDirty
                )
            }
        } else {
            val text = filesystem.readText(virtualPath).getOrDefault("")
            val newTab = EditorTabState(
                id = "ed_${editorTabCounter++}",
                filePath = virtualPath,
                content = text,
                isDirty = false
            )
            _uiState.update {
                it.copy(
                    editorTabs = it.editorTabs + newTab,
                    activeEditorTabId = newTab.id,
                    editorFilePath = virtualPath,
                    editorContent = text,
                    editorDirty = false
                )
            }
        }
        launchApp(LinuxAppId.EDITOR)
    }

    fun openAndroidFileInEditor(uri: Uri) {
        viewModelScope.launch(Dispatchers.IO) {
            filesystem.importUriToDirectory(uri, LinuxFilesystem.DOCUMENTS_VIRTUAL).fold(
                onSuccess = { entry ->
                    refreshFilesystemViews()
                    openInEditor(entry.virtualPath)
                    postNotification("Opened from Android", "Loaded ${entry.name} into ~/Documents")
                },
                onFailure = {
                    postNotification("Open Failed", it.message ?: "Unable to read selected Android file")
                }
            )
        }
    }

    fun selectEditorTab(tabId: String) {
        val tab = _uiState.value.editorTabs.firstOrNull { it.id == tabId } ?: return
        _uiState.update {
            it.copy(
                activeEditorTabId = tab.id,
                editorFilePath = tab.filePath,
                editorContent = tab.content,
                editorDirty = tab.isDirty
            )
        }
    }

    fun closeEditorTab(tabId: String) {
        _uiState.update { state ->
            val remaining = state.editorTabs.filterNot { it.id == tabId }
            if (remaining.isEmpty()) {
                state.copy(
                    editorTabs = emptyList(),
                    activeEditorTabId = "",
                    editorFilePath = "",
                    editorContent = "",
                    editorDirty = false
                )
            } else {
                val active = if (state.activeEditorTabId == tabId) remaining.last() else {
                    remaining.firstOrNull { it.id == state.activeEditorTabId } ?: remaining.last()
                }
                state.copy(
                    editorTabs = remaining,
                    activeEditorTabId = active.id,
                    editorFilePath = active.filePath,
                    editorContent = active.content,
                    editorDirty = active.isDirty
                )
            }
        }
    }

    fun updateEditorContent(newContent: String) {
        _uiState.update { state ->
            val activeId = state.activeEditorTabId
            val updatedTabs = state.editorTabs.map { tab ->
                if (tab.id == activeId) tab.copy(content = newContent, isDirty = true) else tab
            }
            state.copy(
                editorTabs = updatedTabs,
                editorContent = newContent,
                editorDirty = true
            )
        }
    }

    fun saveEditorFile(targetPath: String = _uiState.value.editorFilePath) {
        val path = targetPath.ifBlank { "${LinuxFilesystem.DOCUMENTS_VIRTUAL}/untitled.txt" }
        val activeTab = _uiState.value.editorTabs.firstOrNull { it.id == _uiState.value.activeEditorTabId }
        val body = activeTab?.content ?: _uiState.value.editorContent
        filesystem.writeText(path, body).fold(
            onSuccess = {
                _uiState.update { s ->
                    val updatedTabs = s.editorTabs.map { tab ->
                        if (tab.id == s.activeEditorTabId) tab.copy(filePath = path, isDirty = false) else tab
                    }
                    s.copy(
                        editorTabs = updatedTabs,
                        editorFilePath = path,
                        editorDirty = false
                    )
                }
                refreshFilesystemViews()
                postNotification("Saved", "Saved ${filesystem.displayPromptPath(path)}")
            },
            onFailure = { postNotification("Save Error", it.message ?: "Could not save file") }
        )
    }

    fun runScriptInTerminal(virtualPath: String) {
        saveEditorFile(virtualPath)
        launchApp(LinuxAppId.TERMINAL)
        val tabId = _uiState.value.activeTerminalTabId
        val cmd = if (virtualPath.endsWith(".py", ignoreCase = true)) {
            "python3 \"$virtualPath\""
        } else {
            "sh \"$virtualPath\""
        }
        submitTerminalCommand(tabId, cmd)
    }

    fun openBrowserUrl(url: String) {
        _uiState.update { it.copy(browserUrl = url) }
        launchApp(LinuxAppId.BROWSER)
    }

    fun openTerminalAt(virtualDir: String) {
        val currentTabId = _uiState.value.activeTerminalTabId
        val activeTab = _uiState.value.terminalTabs.firstOrNull { it.id == currentTabId }
        if (activeTab?.isLiveContainer == true) {
            val mappedDir = if (virtualDir == LinuxFilesystem.HOME_VIRTUAL) {
                "/mnt/linuxdesk"
            } else if (virtualDir.startsWith("${LinuxFilesystem.HOME_VIRTUAL}/")) {
                "/mnt/linuxdesk/" + virtualDir.removePrefix("${LinuxFilesystem.HOME_VIRTUAL}/")
            } else {
                virtualDir
            }
            liveSessions[currentTabId]?.session?.writeText("cd \"${mappedDir.replace("\"", "\\\"")}\"\n")
        } else {
            _uiState.update { state ->
                state.copy(
                    terminalTabs = state.terminalTabs.map { tab ->
                        if (tab.id == currentTabId) {
                            tab.copy(
                                workingDir = virtualDir,
                                title = "ubuntu@linuxdesk: ${filesystem.displayPromptPath(virtualDir)}"
                            )
                        } else tab
                    }
                )
            }
        }
        launchApp(LinuxAppId.TERMINAL)
    }

    // --- Software Center / APT & Linux Distro RootFS Installer ---

    fun dismissDistroInstallStatus(taskId: String) {
        _uiState.update { state ->
            state.copy(
                distroInstallStatus = state.distroInstallStatus - taskId,
                distroInstallProgress = state.distroInstallProgress - taskId
            )
        }
    }

    fun installPackage(pkgName: String) {
        packageManager.install(pkgName).fold(
            onSuccess = { pkg ->
                refreshFilesystemViews()
                postNotification("Package Installed", "${pkg.name} ${pkg.version} ready in Terminal")
            },
            onFailure = { postNotification("APT Error", it.message ?: "Install failed") }
        )
    }

    fun removePackage(pkgName: String) {
        packageManager.remove(pkgName).fold(
            onSuccess = {
                refreshFilesystemViews()
                postNotification("Package Removed", "Uninstalled $it")
            },
            onFailure = { postNotification("APT Error", it.message ?: "Remove failed") }
        )
    }

    fun runPackageInTerminal(command: String) {
        launchApp(LinuxAppId.TERMINAL)
        submitTerminalCommand(_uiState.value.activeTerminalTabId, command)
    }

    private fun buildCustomDistroId(displayName: String): String {
        val slug = displayName.trim().lowercase(Locale.US)
            .replace(Regex("[^a-z0-9]+"), "-")
            .trim('-')
            .take(28)
            .ifBlank { "linux" }
        val baseId = "custom-$slug"
        val existingIds = _uiState.value.linuxInstances.map { it.distroId }.toSet()
        if (baseId !in existingIds) return baseId
        var suffix = 2
        while ("$baseId-$suffix" in existingIds) suffix++
        return "$baseId-$suffix"
    }

    fun installDistroRootFs(distro: LinuxDistro, autoLaunchAfterInstall: Boolean = false) {
        val targetDir = File(getApplication<Application>().filesDir, "distros/${distro.id}")
        collectRootFsInstallFlow(
            distroId = distro.id,
            displayName = distro.displayName,
            defaultUser = distro.defaultUser,
            installFlow = rootFsInstaller.installDistro(distro, targetDir),
            autoLaunchAfterInstall = autoLaunchAfterInstall
        )
    }

    fun installCustomLinuxFromOci(
        displayName: String,
        imageRef: String,
        autoLaunchAfterInstall: Boolean = false
    ) {
        val cleanName = displayName.trim().ifBlank {
            imageRef.trim().substringAfterLast('/').substringBefore(':').ifBlank { "Custom Linux" }
        }
        val customId = buildCustomDistroId(cleanName)
        val targetDir = File(getApplication<Application>().filesDir, "distros/$customId")
        _uiState.update { s ->
            s.copy(
                distroInstallStatus = s.distroInstallStatus + (customId to "Pulling $imageRef…"),
                distroInstallProgress = s.distroInstallProgress + (customId to 0.04f)
            )
        }
        postNotification("Pulling $cleanName", "Fetching OCI image $imageRef (${LinuxDistro.hostAbiLabel()})")
        collectRootFsInstallFlow(
            distroId = customId,
            displayName = cleanName,
            defaultUser = "root",
            installFlow = rootFsInstaller.installFromOciImage(customId, cleanName, imageRef.trim(), targetDir),
            autoLaunchAfterInstall = autoLaunchAfterInstall
        )
    }

    fun installCustomLinuxFromUrl(
        displayName: String,
        archiveUrl: String,
        autoLaunchAfterInstall: Boolean = false
    ) {
        val cleanName = displayName.trim().ifBlank { "Custom Linux" }
        val customId = buildCustomDistroId(cleanName)
        val targetDir = File(getApplication<Application>().filesDir, "distros/$customId")
        _uiState.update { s ->
            s.copy(
                distroInstallStatus = s.distroInstallStatus + (customId to "Connecting to URL…"),
                distroInstallProgress = s.distroInstallProgress + (customId to 0.04f)
            )
        }
        postNotification("Installing $cleanName", "Downloading RootFS archive…")
        collectRootFsInstallFlow(
            distroId = customId,
            displayName = cleanName,
            defaultUser = "root",
            installFlow = rootFsInstaller.installCustomFromUrl(customId, cleanName, archiveUrl.trim(), targetDir),
            autoLaunchAfterInstall = autoLaunchAfterInstall
        )
    }

    fun installCustomLinuxFromUri(
        displayName: String,
        archiveUri: Uri,
        autoLaunchAfterInstall: Boolean = false
    ) {
        val cleanName = displayName.trim().ifBlank { "Imported Linux" }
        val customId = buildCustomDistroId(cleanName)
        val targetDir = File(getApplication<Application>().filesDir, "distros/$customId")
        _uiState.update { s ->
            s.copy(
                distroInstallStatus = s.distroInstallStatus + (customId to "Reading local archive…"),
                distroInstallProgress = s.distroInstallProgress + (customId to 0.05f)
            )
        }
        postNotification("Importing $cleanName", "Extracting local Linux RootFS archive…")
        collectRootFsInstallFlow(
            distroId = customId,
            displayName = cleanName,
            defaultUser = "root",
            installFlow = rootFsInstaller.installCustomFromUri(customId, cleanName, archiveUri, targetDir),
            autoLaunchAfterInstall = autoLaunchAfterInstall
        )
    }

    fun installCatalogInstance(
        entry: DistroCatalogEntry,
        instanceName: String,
        autoLaunchAfterInstall: Boolean = true
    ) {
        val cleanName = instanceName.trim().ifBlank { entry.name }
        val instanceId = InstanceConfigUtils.buildInstanceId(entry.id, cleanName)
        val rootfsDir = File(getApplication<Application>().filesDir, "instances/$instanceId/rootfs")
        val abi = LinuxDistro.hostAbiLabel()
        val downloadUrl = entry.downloadUrlForAbi(isX86_64 = abi == "x86_64")
        _uiState.update { s ->
            s.copy(
                distroInstallStatus = s.distroInstallStatus + (instanceId to "Preparing ${entry.name}…"),
                distroInstallProgress = s.distroInstallProgress + (instanceId to 0.03f)
            )
        }
        postNotification("Installing $cleanName", "Downloading ${entry.name} (${abi}) into isolated rootfs…")
        collectRootFsInstallFlow(
            distroId = entry.id,
            instanceId = instanceId,
            trackingKey = instanceId,
            displayName = cleanName,
            defaultUser = entry.defaultUser.ifBlank { "root" },
            defaultShell = entry.defaultShell.ifBlank { "/bin/bash" },
            installFlow = rootFsInstaller.installCustomFromUrl(
                customId = instanceId,
                displayName = cleanName,
                archiveUrl = downloadUrl,
                targetRootFsDir = rootfsDir,
                expectedSha256 = entry.sha256,
                defaultUser = entry.defaultUser.ifBlank { "root" },
                packageManagerHint = entry.packageManager
            ),
            autoLaunchAfterInstall = autoLaunchAfterInstall
        )
    }

    fun updateInstanceConfig(instanceId: String, config: InstanceConfigUpdate) {
        viewModelScope.launch(Dispatchers.IO) {
            repository.updateInstanceConfig(
                id = instanceId,
                name = config.name,
                username = config.username,
                hostname = config.hostname,
                defaultShell = config.defaultShell,
                extraBinds = config.extraBinds,
                customEnvVars = config.customEnvVars,
                startupCommand = config.startupCommand,
                lowMemoryMode = config.lowMemoryMode,
                noSeccomp = config.noSeccomp
            )
            postNotification("Instance Updated", "Saved configuration for ${config.name}")
        }
    }

    fun cloneLinuxInstance(source: LinuxInstanceEntity, newName: String) {
        val cleanName = newName.trim().ifBlank { "${source.name} Clone" }
        val cloneId = InstanceConfigUtils.buildInstanceId(source.distroId, cleanName)
        val destRootfs = File(getApplication<Application>().filesDir, "instances/$cloneId/rootfs")
        _uiState.update { s ->
            s.copy(
                distroInstallStatus = s.distroInstallStatus + (cloneId to "Cloning ${source.name}…"),
                distroInstallProgress = s.distroInstallProgress + (cloneId to 0.15f)
            )
        }
        postNotification("Cloning ${source.name}", "Copying rootfs into $cleanName…")
        viewModelScope.launch(Dispatchers.IO) {
            val result = InstanceConfigUtils.copyDirectoryPreservingSymlinks(
                sourceDir = File(source.rootfsPath),
                destDir = destRootfs
            ) { copied ->
                _uiState.update { s ->
                    s.copy(
                        distroInstallStatus = s.distroInstallStatus + (cloneId to "Cloning ($copied files)…"),
                        distroInstallProgress = s.distroInstallProgress + (cloneId to 0.65f)
                    )
                }
            }
            result.fold(
                onSuccess = { sizeBytes ->
                    val clonedEntity = source.copy(
                        id = cloneId,
                        name = cleanName,
                        rootfsPath = destRootfs.absolutePath,
                        status = LinuxInstanceStatus.STOPPED.name,
                        isDefault = false,
                        createdAtEpochMs = System.currentTimeMillis(),
                        lastBootedAtEpochMs = 0L,
                        storageBytes = sizeBytes
                    )
                    repository.upsertInstance(clonedEntity)
                    filesystem.invalidateStorageCache()
                    _uiState.update { s ->
                        s.copy(
                            distroInstallStatus = s.distroInstallStatus - cloneId,
                            distroInstallProgress = s.distroInstallProgress - cloneId
                        )
                    }
                    postNotification("Clone Complete", "$cleanName is ready to launch")
                },
                onFailure = { err ->
                    runCatching { rootFsInstaller.deleteRootFsDirectory(destRootfs.parentFile ?: destRootfs) }
                    _uiState.update { s ->
                        s.copy(
                            distroInstallStatus = s.distroInstallStatus + (cloneId to "Failed: ${err.message?.take(70)}"),
                            distroInstallProgress = s.distroInstallProgress - cloneId
                        )
                    }
                    postNotification("Clone Failed", err.message?.take(80) ?: "Unable to copy rootfs")
                }
            )
        }
    }

    fun refreshInstanceStorageSizes() {
        viewModelScope.launch(Dispatchers.IO) {
            _uiState.value.linuxInstances
                .filter { it.distroId != "host-sandbox" }
                .forEach { inst ->
                    val dir = File(inst.rootfsPath)
                    if (dir.exists()) {
                        val size = InstanceConfigUtils.computeDirectorySizeBytes(dir)
                        if (size != inst.storageBytes) {
                            repository.updateInstanceStorageBytes(inst.id, size)
                        }
                    }
                }
        }
    }

    private fun collectRootFsInstallFlow(
        distroId: String,
        displayName: String,
        defaultUser: String,
        installFlow: kotlinx.coroutines.flow.Flow<RootFsInstallProgress>,
        autoLaunchAfterInstall: Boolean,
        instanceId: String = "$distroId-rootfs",
        trackingKey: String = distroId,
        defaultShell: String = LinuxDistro.entries.firstOrNull { it.id == distroId }?.defaultShell ?: "/bin/bash"
    ) {
        viewModelScope.launch(Dispatchers.IO) {
            installFlow.collect { progress ->
                when (progress) {
                    is RootFsInstallProgress.Downloading -> {
                        val mb = progress.downloadedBytes / (1024 * 1024)
                        val totalMb = (progress.totalBytes / (1024 * 1024)).coerceAtLeast(1L)
                        val speedStr = if (progress.bytesPerSec > 0L) {
                            val mbPerSec = String.format(Locale.US, " • %.1f MB/s", progress.bytesPerSec / (1024.0 * 1024.0))
                            if (progress.etaSeconds > 0L) "$mbPerSec • ~${progress.etaSeconds}s" else mbPerSec
                        } else ""
                        val label = if (progress.totalBytes > 0L) {
                            "Downloading $mb/$totalMb MB$speedStr"
                        } else {
                            "Downloading $mb MB$speedStr"
                        }
                        _uiState.update { s ->
                            s.copy(
                                distroInstallStatus = s.distroInstallStatus + (trackingKey to label),
                                distroInstallProgress = s.distroInstallProgress + (trackingKey to progress.percent)
                            )
                        }
                    }
                    is RootFsInstallProgress.VerifyingChecksum -> {
                        _uiState.update { s ->
                            s.copy(
                                distroInstallStatus = s.distroInstallStatus + (trackingKey to "Verifying SHA-256 ${progress.computedSha256.take(10)}…"),
                                distroInstallProgress = s.distroInstallProgress + (trackingKey to 0.85f)
                            )
                        }
                    }
                    is RootFsInstallProgress.Extracting -> {
                        val msg = if (progress.extractedCount > 0) {
                            "Extracting (${progress.extractedCount} files)…"
                        } else {
                            progress.currentEntry
                        }
                        _uiState.update { s ->
                            s.copy(
                                distroInstallStatus = s.distroInstallStatus + (trackingKey to msg),
                                distroInstallProgress = s.distroInstallProgress + (trackingKey to 0.92f)
                            )
                        }
                    }
                    is RootFsInstallProgress.Configuring -> {
                        _uiState.update { s ->
                            s.copy(
                                distroInstallStatus = s.distroInstallStatus + (trackingKey to progress.step),
                                distroInstallProgress = s.distroInstallProgress + (trackingKey to 0.96f)
                            )
                        }
                    }
                    is RootFsInstallProgress.Completed -> {
                        val sizeBytes = InstanceConfigUtils.computeDirectorySizeBytes(progress.rootfsDir)
                        val detectedShell = RootFsPathUtils.detectDefaultShell(progress.rootfsDir)
                        val entity = LinuxInstanceEntity(
                            id = instanceId,
                            name = displayName,
                            distroId = distroId,
                            backendType = LinuxBackendType.PROOT.name,
                            rootfsPath = progress.rootfsDir.absolutePath,
                            status = LinuxInstanceStatus.STOPPED.name,
                            username = defaultUser,
                            hostname = "linuxdesk",
                            allocatedRamMb = 2048,
                            allocatedCpuCores = Runtime.getRuntime().availableProcessors().coerceAtLeast(2),
                            isDefault = false,
                            sha256Checksum = progress.sha256,
                            defaultShell = detectedShell.ifBlank { defaultShell },
                            storageBytes = sizeBytes
                        )
                        repository.upsertInstance(entity)
                        filesystem.invalidateStorageCache()
                        _uiState.update { s ->
                            s.copy(
                                distroInstallStatus = s.distroInstallStatus + (trackingKey to "Installed & PRoot Ready"),
                                distroInstallProgress = s.distroInstallProgress - trackingKey
                            )
                        }
                        postNotification("$displayName Ready", "RootFS installed — ready for full Linux shell")
                        if (autoLaunchAfterInstall) {
                            launchLinuxInstanceTab(entity)
                        }
                    }
                    is RootFsInstallProgress.Failed -> {
                        _uiState.update { s ->
                            s.copy(
                                distroInstallStatus = s.distroInstallStatus + (trackingKey to "Failed: ${progress.reason.take(90)}"),
                                distroInstallProgress = s.distroInstallProgress - trackingKey
                            )
                        }
                        postNotification("Install Failed", progress.reason.take(90))
                    }
                }
            }
        }
    }

    fun removeLinuxInstance(instance: LinuxInstanceEntity) {
        viewModelScope.launch(Dispatchers.IO) {
            // Terminate any open terminal tabs running this instance
            val matchingTabs = _uiState.value.terminalTabs.filter {
                it.containerDistroId == instance.distroId || it.title == instance.name
            }
            matchingTabs.forEach { tab ->
                liveSessions.remove(tab.id)?.let { live ->
                    live.readerJob.cancel()
                    live.session.terminate()
                }
            }
            ForegroundLinuxService.updateActiveSessionCount(liveSessions.size)
            val dir = File(instance.rootfsPath)
            val isManagedInstanceDir = instance.rootfsPath.contains("/distros/") || instance.rootfsPath.contains("/instances/")
            if (dir.exists() && isManagedInstanceDir) {
                val targetToDelete = if (dir.name == "rootfs" && dir.parentFile?.parentFile?.name == "instances") {
                    dir.parentFile!!
                } else {
                    dir
                }
                rootFsInstaller.deleteRootFsDirectory(targetToDelete)
            }
            repository.deleteInstance(instance)
            filesystem.invalidateStorageCache()
            _uiState.update { s ->
                s.copy(
                    distroInstallStatus = s.distroInstallStatus - instance.distroId - instance.id,
                    distroInstallProgress = s.distroInstallProgress - instance.distroId - instance.id
                )
            }
            refreshFilesystemViews()
            postNotification("Linux Removed", "Deleted ${instance.name} rootfs")
        }
    }

    fun launchDistroById(distroIdOrQuery: String) {
        val query = distroIdOrQuery.trim()
        val matchedInstance = _uiState.value.linuxInstances.firstOrNull { inst ->
            (inst.rootfsPath.contains("distros/") || inst.rootfsPath.contains("instances/")) && (
                inst.distroId.equals(query, ignoreCase = true) ||
                    inst.id.equals(query, ignoreCase = true) ||
                    inst.name.equals(query, ignoreCase = true) ||
                    inst.distroId.removePrefix("custom-").equals(query, ignoreCase = true)
                )
        }
        if (matchedInstance != null) {
            launchLinuxInstanceTab(matchedInstance)
            return
        }
        val builtIn = LinuxDistro.fromAlias(query)
        if (builtIn != null) {
            launchDistroContainerTab(builtIn)
        } else {
            postNotification("Distro Not Found", "No installed Linux named '$query' — install it in Software Center")
        }
    }

    /**
     * Spawns a real interactive PRoot / Chroot full Linux container session in a dedicated Terminal tab.
     * Supports built-in distros and auto-installs if not yet downloaded.
     */
    fun launchDistroContainerTab(distro: LinuxDistro) {
        val rootfsDir = File(getApplication<Application>().filesDir, "distros/${distro.id}")
        val hasShell = RootFsPathUtils.hasValidRootFsShell(rootfsDir)

        if (!hasShell) {
            postNotification("Installing ${distro.displayName}", "Downloading ~${distro.approxSizeMb} MB RootFS first…")
            installDistroRootFs(distro, autoLaunchAfterInstall = true)
            return
        }

        val existingInstance = _uiState.value.linuxInstances.firstOrNull {
            it.distroId == distro.id && it.rootfsPath == rootfsDir.absolutePath
        }
        val instance = (existingInstance ?: LinuxInstanceEntity(
            id = "${distro.id}-rootfs",
            name = distro.displayName,
            distroId = distro.id,
            backendType = LinuxBackendType.PROOT.name,
            rootfsPath = rootfsDir.absolutePath,
            status = LinuxInstanceStatus.RUNNING.name,
            username = distro.defaultUser,
            hostname = "linuxdesk",
            allocatedRamMb = 2048,
            allocatedCpuCores = Runtime.getRuntime().availableProcessors().coerceAtLeast(2),
            isDefault = false
        )).copy(
            rootfsPath = rootfsDir.absolutePath,
            backendType = LinuxBackendType.PROOT.name,
            status = LinuxInstanceStatus.RUNNING.name
        )

        launchLinuxInstanceTab(instance)
    }

    /**
     * Unified PRoot container launcher for ANY installed LinuxInstanceEntity (built-in or custom).
     */
    fun launchLinuxInstanceTab(
        instance: LinuxInstanceEntity,
        initialCommand: String? = null
    ) {
        val rootfsDir = File(instance.rootfsPath)
        if (!RootFsPathUtils.hasValidRootFsShell(rootfsDir)) {
            postNotification(
                "RootFS Unavailable",
                "${instance.name} rootfs is missing or incomplete — reinstall from Software Center"
            )
            return
        }

        val preferredBackend = LinuxBackendType.fromName(instance.backendType)
            .takeIf { it != LinuxBackendType.NATIVE_SH }
            ?: LinuxBackendType.PROOT
        val activeInstance = instance.copy(
            backendType = preferredBackend.name,
            status = LinuxInstanceStatus.RUNNING.name
        )
        val knownDistro = LinuxDistro.entries.firstOrNull { it.id == activeInstance.distroId }
        val detectedPkgMgr = knownDistro?.packageManager ?: RootFsPathUtils.detectPackageManager(rootfsDir)
        val promptUser = activeInstance.username.ifBlank { "root" }
        val promptHost = activeInstance.hostname.ifBlank {
            activeInstance.distroId
                .removePrefix("custom-")
                .substringBefore('-')
                .ifBlank { "linux" }
        }
        val initialWorkingDir = if (promptUser == "root") "/root" else "/home/$promptUser"

        val tabId = "term_proot_${tabCounter++}"
        val bootBanner = listOf(
            "\u001B[1m\u001B[32mBooting ${activeInstance.name} (Rootless PRoot Container)...\u001B[0m",
            "\u001B[90mRootFS: ${rootfsDir.absolutePath} • Shared Desktop: /mnt/linuxdesk\u001B[0m"
        ).map { TerminalLine(lineIdGen.incrementAndGet(), it) }

        val newTab = TerminalTabState(
            id = tabId,
            title = activeInstance.name,
            workingDir = initialWorkingDir,
            lines = bootBanner,
            isRunning = false,
            isLiveContainer = true,
            containerDistroId = activeInstance.distroId,
            backendBadge = "PRoot • ${activeInstance.name}",
            promptLabel = "$promptUser@$promptHost"
        )

        _uiState.update { state ->
            state.copy(
                terminalTabs = state.terminalTabs + newTab,
                activeTerminalTabId = tabId
            )
        }
        launchApp(LinuxAppId.TERMINAL)

        val sessionCfg = sessionManager.allocateSessionConfig(
            distroId = activeInstance.distroId,
            sharedDir = (getApplication<Application>().getExternalFilesDir(null) ?: getApplication<Application>().filesDir).absolutePath + "/shared"
        )
        sessionManager.markStarting(sessionCfg)
        if (sessionManager.isLowRamDeviceState()) {
            postNotification("Low RAM Warning", "Available memory < 15% — consider closing extra sessions")
        }

        viewModelScope.launch(Dispatchers.IO) {
            repository.upsertInstance(activeInstance)
            val spawned = runtimeManager.spawnInteractiveSession(
                instance = activeInstance,
                preferredBackend = preferredBackend,
                rows = 30,
                cols = 88,
                sessionConfig = sessionCfg
            )
            spawned.fold(
                onSuccess = { (session, plan) ->
                    sessionManager.markRunning(sessionCfg.sessionId, session.pid)
                    val streamBuf = TerminalStreamBuffer(maxLines = 3_000)
                    streamBuf.appendLine("\u001B[1m\u001B[32m✓ Connected to ${activeInstance.name} [${plan.backend.shortBadge}] • :${sessionCfg.displayNumber} / pulse:${sessionCfg.pulsePort}\u001B[0m")
                    if (plan.backend != LinuxBackendType.PROOT && plan.backend != LinuxBackendType.CHROOT) {
                        streamBuf.appendLine("\u001B[33mNote: ${plan.notes}\u001B[0m")
                    }
                    val quickHint = when (detectedPkgMgr) {
                        "apk" -> "Try: apk update && apk add python3 git bash nano curl"
                        "apt" -> "Try: apt install python3 git nano curl  (auto-updates index; sudo supported)"
                        "pacman" -> "Try: pacman -Sy python git nano"
                        "dnf" -> "Try: dnf install -y python3 git nano curl"
                        "zypper" -> "Try: zypper refresh && zypper install -y python3 git nano"
                        "xbps" -> "Try: xbps-install -Sy python3 git nano curl"
                        "portage" -> "Try: emerge --info && uname -a"
                        "tce" -> "Try: tce-load -wi bash nano curl"
                        else -> "Try: uname -a && cat /etc/os-release && ls -la /"
                    }
                    streamBuf.appendLine("\u001B[36m$quickHint\u001B[0m")
                    publishBufferToTab(tabId, streamBuf, plan.backend.shortBadge + " • " + activeInstance.name)

                    val collectorJob = viewModelScope.launch(Dispatchers.IO) {
                        val dirty = AtomicBoolean(false)
                        val flusherJob = launch {
                            while (isActive) {
                                delay(40L)
                                if (dirty.compareAndSet(true, false)) {
                                    publishBufferToTab(tabId, streamBuf)
                                }
                            }
                        }
                        try {
                            session.outputStream().collect { bytes ->
                                val text = String(bytes, Charsets.UTF_8)
                                streamBuf.feed(text)
                                dirty.set(true)
                            }
                        } finally {
                            flusherJob.cancel()
                            streamBuf.appendLine("\u001B[33m[Container session exited — tap Distros/PRoot to launch a new session]\u001B[0m")
                            publishBufferToTab(tabId, streamBuf)
                            liveSessions.remove(tabId)
                            sessionManager.stopSession(sessionCfg.sessionId)
                            ForegroundLinuxService.updateActiveSessionCount(liveSessions.size)
                            val stillRunningForDistro = _uiState.value.terminalTabs.any {
                                it.id != tabId && it.containerDistroId == activeInstance.distroId && liveSessions.containsKey(it.id)
                            }
                            if (!stillRunningForDistro) {
                                runCatching {
                                    repository.upsertInstance(activeInstance.copy(status = LinuxInstanceStatus.STOPPED.name))
                                }
                            }
                        }
                    }

                    liveSessions[tabId] = LiveContainerSession(
                        sessionId = sessionCfg.sessionId,
                        session = session,
                        buffer = streamBuf,
                        readerJob = collectorJob
                    )
                    ForegroundLinuxService.updateActiveSessionCount(liveSessions.size)
                    runCatching {
                        ForegroundLinuxService.startService(
                            getApplication(),
                            activeInstance.name,
                            plan.backend.shortBadge,
                            liveSessions.size
                        )
                    }

                    session.writeText("grep '^PRETTY_NAME=' /etc/os-release 2>/dev/null | cut -d= -f2 | tr -d '\"' | sed 's/^/OS: /'\n")
                    if (activeInstance.startupCommand.isNotBlank()) {
                        session.writeText("${activeInstance.startupCommand.trim()}\n")
                    }
                    if (!initialCommand.isNullOrBlank()) {
                        session.writeText("${initialCommand.trim()}\n")
                    }
                },
                onFailure = { err ->
                    sessionManager.markFailed(sessionCfg.sessionId, err.message ?: "Launch failed")
                    com.example.linux.runtime.SupportBundleExporter.recordLog("proot", "Launch failed for ${activeInstance.name}: ${err.message}")
                    runCatching {
                        repository.upsertInstance(activeInstance.copy(status = LinuxInstanceStatus.STOPPED.name))
                    }
                    appendTerminalLine(tabId, "\u001B[31mFailed to launch container: ${err.message}\u001B[0m")
                }
            )
        }
    }

    private fun publishBufferToTab(
        tabId: String,
        buffer: TerminalStreamBuffer,
        updatedBadge: String? = null
    ) {
        val snapshot = buffer.snapshotNumberedLines()
        val mapped = ArrayList<TerminalLine>(snapshot.size)
        for (entry in snapshot) {
            mapped.add(TerminalLine(id = entry.id, rawAnsi = entry.text))
        }
        _uiState.update { state ->
            state.copy(
                terminalTabs = state.terminalTabs.map { t ->
                    if (t.id == tabId) {
                        t.copy(
                            lines = mapped,
                            backendBadge = updatedBadge ?: t.backendBadge
                        )
                    } else t
                }
            )
        }
    }

    // --- Terminal Multi-Tab Session ---

    fun addTerminalTab() {
        val tab = createWelcomeTerminalTab()
        _uiState.update {
            it.copy(
                terminalTabs = it.terminalTabs + tab,
                activeTerminalTabId = tab.id
            )
        }
    }

    fun selectTerminalTab(tabId: String) {
        _uiState.update { it.copy(activeTerminalTabId = tabId) }
    }

    fun closeTerminalTab(tabId: String) {
        liveSessions.remove(tabId)?.let { live ->
            live.readerJob.cancel()
            live.session.terminate()
            viewModelScope.launch(Dispatchers.IO) {
                sessionManager.stopSession(live.sessionId)
            }
        }
        ForegroundLinuxService.updateActiveSessionCount(liveSessions.size)
        _uiState.update { state ->
            if (state.terminalTabs.size <= 1) {
                val fresh = createWelcomeTerminalTab()
                state.copy(terminalTabs = listOf(fresh), activeTerminalTabId = fresh.id)
            } else {
                val remaining = state.terminalTabs.filterNot { it.id == tabId }
                val nextActive = if (state.activeTerminalTabId == tabId) remaining.last().id else state.activeTerminalTabId
                state.copy(terminalTabs = remaining, activeTerminalTabId = nextActive)
            }
        }
    }

    fun clearTerminal(tabId: String) {
        liveSessions[tabId]?.buffer?.clear()
        _uiState.update { state ->
            state.copy(
                terminalTabs = state.terminalTabs.map {
                    if (it.id == tabId) it.copy(lines = emptyList()) else it
                }
            )
        }
    }

    fun interruptTerminal(tabId: String) {
        val live = liveSessions[tabId]
        if (live != null) {
            live.session.sendInterrupt()
            live.buffer.appendLine("\u001B[31m^C\u001B[0m")
            publishBufferToTab(tabId, live.buffer)
            return
        }
        shellEngine.interruptActiveProcess()
        appendTerminalLine(tabId, "\u001B[31m^C\u001B[0m")
        _uiState.update { state ->
            state.copy(
                terminalTabs = state.terminalTabs.map {
                    if (it.id == tabId) it.copy(isRunning = false) else it
                }
            )
        }
    }

    fun sendTerminalRawKey(tabId: String, rawBytes: ByteArray) {
        val live = liveSessions[tabId] ?: return
        viewModelScope.launch(Dispatchers.IO) {
            live.session.write(rawBytes)
        }
    }

    fun tabComplete(tabId: String, currentInput: String): String {
        val tab = _uiState.value.terminalTabs.firstOrNull { it.id == tabId } ?: return currentInput
        if (tab.isLiveContainer) {
            sendTerminalRawKey(tabId, byteArrayOf('\t'.code.toByte()))
            return currentInput
        }
        val (completed, suggestions) = shellEngine.autoComplete(currentInput, tab.workingDir)
        if (suggestions.size > 1) {
            appendTerminalLine(tabId, "\u001B[36m${suggestions.joinToString("  ")}\u001B[0m")
        }
        return completed
    }

    fun submitTerminalCommand(tabId: String, rawCommand: String) {
        val tab = _uiState.value.terminalTabs.firstOrNull { it.id == tabId } ?: return
        val updatedHistory = if (rawCommand.isNotBlank() && tab.commandHistory.lastOrNull() != rawCommand) {
            (tab.commandHistory + rawCommand).takeLast(100)
        } else tab.commandHistory

        // Live PRoot/Chroot interactive container path: write directly into persistent shell stdin/PTY
        val live = liveSessions[tabId]
        if (tab.isLiveContainer) {
            if (live == null) {
                appendTerminalLine(
                    tabId,
                    "\u001B[33m[Session closed — tap the PRoot/Distros button to relaunch ${tab.title}]\u001B[0m"
                )
                return
            }
            _uiState.update { state ->
                state.copy(
                    terminalTabs = state.terminalTabs.map { t ->
                        if (t.id == tabId) t.copy(commandHistory = updatedHistory) else t
                    }
                )
            }
            if (rawCommand.trim() == "clear") {
                live.buffer.clear()
                publishBufferToTab(tabId, live.buffer)
            } else if (!live.session.isNativePty) {
                // Non-PTY stream shells don't echo stdin automatically; echo prompt + command cleanly
                live.buffer.appendLine("\u001B[1m\u001B[32m${tab.promptLabel}\u001B[0m# $rawCommand")
                publishBufferToTab(tabId, live.buffer)
            }
            viewModelScope.launch(Dispatchers.IO) {
                live.session.writeText("$rawCommand\n")
            }
            return
        }

        val promptPath = filesystem.displayPromptPath(tab.workingDir)
        val promptLine = "\u001B[1m\u001B[32mubuntu@linuxdesk\u001B[0m:\u001B[1m\u001B[34m$promptPath\u001B[0m$ $rawCommand"

        _uiState.update { state ->
            state.copy(
                terminalTabs = state.terminalTabs.map { t ->
                    if (t.id == tabId) {
                        t.copy(
                            lines = (t.lines + TerminalLine(lineIdGen.incrementAndGet(), promptLine)).takeLast(10_000),
                            commandHistory = updatedHistory,
                            isRunning = true
                        )
                    } else t
                }
            )
        }

        viewModelScope.launch {
            val result = shellEngine.executeCommand(
                rawInput = rawCommand,
                currentDir = tab.workingDir,
                envVars = tab.envVars,
                history = updatedHistory,
                onOutputLine = { outputLine -> appendTerminalLine(tabId, outputLine) }
            )

            _uiState.update { state ->
                state.copy(
                    terminalTabs = state.terminalTabs.map { t ->
                        if (t.id == tabId) {
                            t.copy(
                                workingDir = result.newWorkingDir,
                                envVars = result.newEnv,
                                title = "BusyBox: ${filesystem.displayPromptPath(result.newWorkingDir)}",
                                isRunning = false
                            )
                        } else t
                    }
                )
            }

            result.sideEffects.forEach { effect ->
                when (effect) {
                    ShellSideEffect.ClearScreen -> clearTerminal(tabId)
                    is ShellSideEffect.OpenEditor -> openInEditor(effect.virtualPath)
                    is ShellSideEffect.OpenFiles -> openFilesAt(effect.virtualPath)
                    is ShellSideEffect.OpenImage -> {
                        _uiState.update { it.copy(imageViewerPath = effect.virtualPath) }
                        launchApp(LinuxAppId.IMAGE_VIEWER)
                    }
                    is ShellSideEffect.OpenBrowser -> openBrowserUrl(effect.url)
                    ShellSideEffect.OpenSystemMonitor -> launchApp(LinuxAppId.SYSTEM_MONITOR)
                    ShellSideEffect.OpenSoftwareCenter -> launchApp(LinuxAppId.SOFTWARE_CENTER)
                    ShellSideEffect.RefreshFilesystem -> refreshFilesystemViews()
                    is ShellSideEffect.InstallDistro -> installDistroRootFs(effect.distro, autoLaunchAfterInstall = true)
                    is ShellSideEffect.EnterDistro -> launchDistroContainerTab(effect.distro)
                    is ShellSideEffect.InstallCustomOci -> installCustomLinuxFromOci(
                        displayName = effect.name,
                        imageRef = effect.imageRef,
                        autoLaunchAfterInstall = true
                    )
                    is ShellSideEffect.InstallCustomUrl -> installCustomLinuxFromUrl(
                        displayName = effect.name,
                        archiveUrl = effect.url,
                        autoLaunchAfterInstall = true
                    )
                    is ShellSideEffect.EnterAnyDistro -> launchDistroById(effect.query)
                }
            }
        }
    }

    private fun appendTerminalLine(tabId: String, rawLine: String) {
        val item = TerminalLine(lineIdGen.incrementAndGet(), rawLine)
        _uiState.update { state ->
            state.copy(
                terminalTabs = state.terminalTabs.map { t ->
                    if (t.id == tabId) t.copy(lines = (t.lines + item).takeLast(10_000)) else t
                }
            )
        }
    }

    // --- Phase 5: Hardware X11/VNC Display, PulseAudio PCM Bridge & Clipboard Sync ---

    fun connectX11Display(host: String, port: Int, password: String) {
        displayClient.connect(host, port, password)
        postNotification("X11 Surface", "Connecting to $host:$port…")
    }

    fun disconnectX11Display() {
        displayClient.disconnect()
        postNotification("X11 Surface", "Disconnected display session")
    }

    fun launchXvncInTerminal() {
        launchApp(LinuxAppId.TERMINAL)
        val tabId = _uiState.value.activeTerminalTabId
        submitTerminalCommand(
            tabId,
            "export DISPLAY=:1 PULSE_SERVER=tcp:127.0.0.1:4713; " +
                "if command -v Xvnc >/dev/null 2>&1; then Xvnc :1 -geometry 1280x720 -depth 24 -SecurityTypes None & " +
                "echo 'Xvnc started on 127.0.0.1:5901'; else " +
                "echo 'Xvnc not yet installed — install a Distro RootFS in Software > Linux Distros and run: apt install tigervnc-standalone-server xfce4'; fi"
        )
    }

    fun toggleAudioBridge() {
        val next = !_uiState.value.settings.audioBridgeEnabled
        updateSettings { it.copy(audioBridgeEnabled = next) }
        if (next) {
            audioBridge.start(port = 4713)
            postNotification("PulseAudio Bridge", "Listening for PCM16 on 127.0.0.1:4713")
        } else {
            audioBridge.stop()
            postNotification("PulseAudio Bridge", "Audio sink bridge stopped")
        }
    }

    fun testAudioBridgeChime() {
        audioBridge.playDiagnosticChime()
        postNotification("Audio Test", "Playing low-latency AudioTrack PCM chime")
    }

    fun syncClipboardToX11(text: String) {
        displayClient.sendClientClipboardText(text)
        postNotification("Clipboard Synced", "Sent ${text.length} chars to Linux X11 clipboard")
    }

    private fun handleServerClipboardSync(text: String) {
        viewModelScope.launch(Dispatchers.Main) {
            runCatching {
                val cm = getApplication<Application>().getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
                cm?.setPrimaryClip(ClipData.newPlainText("LinuxDesk X11", text))
            }
            postNotification("X11 Clipboard", "Copied ${text.length} chars from Linux to Android")
        }
    }

    // --- Phase 3: SAF .tar.xz Backup/Restore, Setup Profiles, OpenSSH :8022, System Doctor, Guardrails & Storage Bridge ---

    fun exportInstanceBackup(instance: LinuxInstanceEntity, destUri: Uri) {
        val rootfsDir = File(instance.rootfsPath)
        if (!rootfsDir.exists() || !rootfsDir.isDirectory) {
            postNotification("Backup Failed", "RootFS folder missing for ${instance.name}")
            return
        }
        val trackKey = "backup-${instance.id}"
        _uiState.update { s ->
            s.copy(
                backupBusyStatus = "Exporting ${instance.name} (.tar.xz)…",
                distroInstallStatus = s.distroInstallStatus + (instance.id to "Exporting .tar.xz backup…")
            )
        }
        postNotification("Backup Started", "Compressing ${instance.name} to .tar.xz via SAF…")
        viewModelScope.launch(Dispatchers.IO) {
            val result = RootFsBackupManager.exportToSafUri(
                context = getApplication(),
                rootfsDir = rootfsDir,
                destUri = destUri
            ) { count, _ ->
                _uiState.update { s ->
                    s.copy(
                        backupBusyStatus = "Archiving ${instance.name} ($count entries)…",
                        distroInstallStatus = s.distroInstallStatus + (instance.id to "Archiving $count entries…")
                    )
                }
            }
            result.fold(
                onSuccess = { report ->
                    val mb = String.format(Locale.US, "%.1f MB", report.uncompressedBytes / (1024.0 * 1024.0))
                    _uiState.update { s ->
                        s.copy(
                            backupBusyStatus = null,
                            distroInstallStatus = s.distroInstallStatus + (instance.id to "Backup saved (${report.entriesArchived} entries, $mb raw)")
                        )
                    }
                    postNotification("Backup Complete", "Exported ${instance.name} (${report.entriesArchived} entries)")
                },
                onFailure = { err ->
                    _uiState.update { s ->
                        s.copy(
                            backupBusyStatus = null,
                            distroInstallStatus = s.distroInstallStatus + (instance.id to "Backup failed: ${err.message?.take(70)}")
                        )
                    }
                    postNotification("Backup Failed", err.message?.take(90) ?: "Unable to write .tar.xz archive")
                }
            )
            _uiState.update { s -> s.copy(distroInstallStatus = s.distroInstallStatus - trackKey) }
        }
    }

    fun restoreInstanceFromBackup(instanceName: String, srcUri: Uri) {
        val cleanName = instanceName.trim().ifBlank { "Restored Linux" }
        val instanceId = InstanceConfigUtils.buildInstanceId("restored", cleanName)
        val rootfsDir = File(getApplication<Application>().filesDir, "instances/$instanceId/rootfs")
        _uiState.update { s ->
            s.copy(
                backupBusyStatus = "Restoring $cleanName…",
                distroInstallStatus = s.distroInstallStatus + (instanceId to "Restoring .tar.xz backup…"),
                distroInstallProgress = s.distroInstallProgress + (instanceId to 0.25f)
            )
        }
        postNotification("Restoring Backup", "Extracting $cleanName into isolated rootfs…")
        viewModelScope.launch(Dispatchers.IO) {
            val result = RootFsBackupManager.restoreFromSafUri(
                context = getApplication(),
                srcUri = srcUri,
                targetRootfsDir = rootfsDir
            ) { count, _ ->
                _uiState.update { s ->
                    s.copy(
                        backupBusyStatus = "Restoring $cleanName ($count entries)…",
                        distroInstallStatus = s.distroInstallStatus + (instanceId to "Restoring ($count entries)…"),
                        distroInstallProgress = s.distroInstallProgress + (instanceId to 0.7f)
                    )
                }
            }
            result.fold(
                onSuccess = { restored ->
                    val sizeBytes = InstanceConfigUtils.computeDirectorySizeBytes(restored.rootfsDir)
                    val shell = RootFsPathUtils.detectDefaultShell(restored.rootfsDir)
                    val entity = LinuxInstanceEntity(
                        id = instanceId,
                        name = cleanName,
                        distroId = "restored",
                        backendType = LinuxBackendType.PROOT.name,
                        rootfsPath = restored.rootfsDir.absolutePath,
                        status = LinuxInstanceStatus.STOPPED.name,
                        username = "root",
                        hostname = "linuxdesk",
                        allocatedRamMb = 2048,
                        allocatedCpuCores = Runtime.getRuntime().availableProcessors().coerceAtLeast(2),
                        isDefault = false,
                        defaultShell = shell,
                        storageBytes = sizeBytes
                    )
                    repository.upsertInstance(entity)
                    _uiState.update { s ->
                        s.copy(
                            backupBusyStatus = null,
                            distroInstallStatus = s.distroInstallStatus - instanceId,
                            distroInstallProgress = s.distroInstallProgress - instanceId
                        )
                    }
                    postNotification("Restore Complete", "$cleanName restored (${restored.entriesRestored} entries)")
                },
                onFailure = { err ->
                    runCatching { rootFsInstaller.deleteRootFsDirectory(rootfsDir.parentFile ?: rootfsDir) }
                    _uiState.update { s ->
                        s.copy(
                            backupBusyStatus = null,
                            distroInstallStatus = s.distroInstallStatus + (instanceId to "Restore failed: ${err.message?.take(70)}"),
                            distroInstallProgress = s.distroInstallProgress - instanceId
                        )
                    }
                    postNotification("Restore Failed", err.message?.take(90) ?: "Invalid or corrupt backup archive")
                }
            )
        }
    }

    fun applySetupProfile(instance: LinuxInstanceEntity, profile: LinuxSetupProfile) {
        val rootfsDir = File(instance.rootfsPath)
        val pkgMgr = LinuxDistro.entries.firstOrNull { it.id == instance.distroId }?.packageManager
            ?: RootFsPathUtils.detectPackageManager(rootfsDir)
        val script = profile.buildInstallScript(packageManager = pkgMgr, lowMemoryMode = instance.lowMemoryMode)
        postNotification("Applying ${profile.title}", "Running setup script inside ${instance.name}…")
        launchLinuxInstanceTab(instance, initialCommand = script)
    }

    fun setupAndStartOpenSsh(instance: LinuxInstanceEntity, password: String, pubKey: String) {
        val rootfsDir = File(instance.rootfsPath)
        val pkgMgr = LinuxDistro.entries.firstOrNull { it.id == instance.distroId }?.packageManager
            ?: RootFsPathUtils.detectPackageManager(rootfsDir)
        val script = OpenSshHelper.buildSetupAndStartScript(
            packageManager = pkgMgr,
            port = OpenSshHelper.DEFAULT_PORT,
            rootPassword = password,
            authorizedPublicKey = pubKey
        )
        postNotification("Starting OpenSSH :8022", "Configuring sshd inside ${instance.name}…")
        launchLinuxInstanceTab(instance, initialCommand = script)
        viewModelScope.launch(Dispatchers.IO) {
            delay(3500L)
            refreshOpenSshStatus()
        }
    }

    fun stopOpenSsh(instance: LinuxInstanceEntity) {
        val script = OpenSshHelper.buildStopScript(OpenSshHelper.DEFAULT_PORT)
        launchLinuxInstanceTab(instance, initialCommand = script)
        viewModelScope.launch(Dispatchers.IO) {
            delay(1500L)
            refreshOpenSshStatus()
        }
    }

    fun refreshOpenSshStatus() {
        viewModelScope.launch(Dispatchers.IO) {
            val lanIp = OpenSshHelper.getLocalLanIpv4Address()
            val open = OpenSshHelper.isLocalPortOpen(OpenSshHelper.DEFAULT_PORT)
            _uiState.update { it.copy(sshLanIp = lanIp, sshPort8022Open = open) }
        }
    }

    fun runSystemDoctor() {
        viewModelScope.launch(Dispatchers.IO) {
            val s = _uiState.value
            val checks = SystemDoctorEngine.runLiveDiagnostics(
                context = getApplication(),
                capabilities = s.capabilities,
                serviceSnapshot = s.serviceSnapshot,
                guardrail = s.guardrail,
                dnsServers = s.dnsServers,
                safTreeUri = s.settings.safSharedTreeUri
            )
            _uiState.update { it.copy(doctorChecks = checks) }
        }
    }

    fun onThermalStatusChanged(level: ThermalLevel) {
        _uiState.update { cur ->
            val resetDismiss = level.isSevereOrHigher && !cur.guardrail.thermalLevel.isSevereOrHigher
            cur.copy(
                guardrail = cur.guardrail.copy(
                    thermalLevel = level,
                    thermalWarningDismissed = if (resetDismiss) false else cur.guardrail.thermalWarningDismissed
                )
            )
        }
    }

    fun onTrimMemory(level: Int) {
        val snap = MemorySwapMonitor.sample(getApplication())
        val pressure = ThermalMemoryGuard.evaluateMemoryPressure(snap, level)
        _uiState.update { cur ->
            // Under LOW/CRITICAL trim pressure, gracefully cap in-memory terminal scrollback to avoid OOM kill
            val trimmedTabs = if (level >= ComponentCallbacks2.TRIM_MEMORY_RUNNING_LOW) {
                cur.terminalTabs.map { tab ->
                    if (tab.lines.size > 1500) tab.copy(lines = tab.lines.takeLast(1500)) else tab
                }
            } else cur.terminalTabs
            cur.copy(
                terminalTabs = trimmedTabs,
                guardrail = cur.guardrail.copy(
                    lastTrimLevel = level,
                    memoryPressure = pressure
                )
            )
        }
    }

    fun dismissMemoryLimiterBanner() {
        _uiState.update { it.copy(guardrail = it.guardrail.copy(memoryLimiterBannerDismissed = true)) }
    }

    fun dismissThermalBanner() {
        _uiState.update { it.copy(guardrail = it.guardrail.copy(thermalWarningDismissed = true)) }
    }

    fun setSafSharedTreeUri(treeUri: Uri) {
        StorageBridgeManager.persistSafTreePermission(getApplication(), treeUri)
        updateSettings { it.copy(safSharedTreeUri = treeUri.toString()) }
        postNotification("Storage Bridge Linked", "Android SAF folder linked to /mnt/android")
        runSystemDoctor()
    }

    fun syncSafSharedFolder(toLinux: Boolean) {
        val uriStr = _uiState.value.settings.safSharedTreeUri
        if (uriStr.isBlank()) {
            postNotification("No SAF Folder", "Select an Android folder first in Settings > System")
            return
        }
        viewModelScope.launch(Dispatchers.IO) {
            val result = if (toLinux) {
                StorageBridgeManager.syncSafFolderToLinux(getApplication(), uriStr)
            } else {
                StorageBridgeManager.syncLinuxToSafFolder(getApplication(), uriStr)
            }
            result.fold(
                onSuccess = { rep ->
                    postNotification(
                        "Storage Bridge Synced",
                        "${rep.directionLabel}: ${rep.filesCopied} files (${com.example.linux.formatBytes(rep.bytesCopied)})"
                    )
                    refreshFilesystemViews()
                },
                onFailure = { err ->
                    postNotification("Storage Sync Failed", err.message?.take(90) ?: "Unable to access SAF folder")
                }
            )
        }
    }

    fun postNotification(title: String, message: String) {
        val timeLabel = _uiState.value.currentTimeText
        val note = DesktopNotification(lineIdGen.incrementAndGet(), title, message, timeLabel)
        val dnd = _uiState.value.settings.doNotDisturb
        _uiState.update { cur ->
            cur.copy(
                notification = if (dnd) cur.notification else note,
                notificationHistory = (listOf(note) + cur.notificationHistory).take(25)
            )
        }
        if (!dnd) {
            viewModelScope.launch {
                delay(2800L)
                _uiState.update { s -> if (s.notification?.id == note.id) s.copy(notification = null) else s }
            }
        }
    }

    fun clearNotificationHistory() {
        _uiState.update { it.copy(notificationHistory = emptyList(), notification = null) }
    }

    fun dismissNotificationHistoryItem(id: Long) {
        _uiState.update { cur ->
            cur.copy(
                notificationHistory = cur.notificationHistory.filterNot { it.id == id },
                notification = if (cur.notification?.id == id) null else cur.notification
            )
        }
    }

    override fun onCleared() {
        liveSessions.values.forEach { live ->
            live.readerJob.cancel()
            live.session.terminate()
        }
        liveSessions.clear()
        displayClient.release()
        audioBridge.release()
        runtimeManager.terminateAllSessions()
        super.onCleared()
    }
}
