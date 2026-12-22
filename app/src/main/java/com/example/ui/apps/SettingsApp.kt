package com.example.ui.apps

import android.net.Uri
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowRight
import androidx.compose.material.icons.rounded.Apps
import androidx.compose.material.icons.rounded.Brush
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.DesktopWindows
import androidx.compose.material.icons.rounded.HealthAndSafety
import androidx.compose.material.icons.rounded.Info
import androidx.compose.material.icons.rounded.Memory
import androidx.compose.material.icons.rounded.Schedule
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.Tune
import androidx.compose.material.icons.rounded.Wifi
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.R
import com.example.data.local.LinuxInstanceEntity
import com.example.desktop.DesktopSettings
import com.example.desktop.LinuxAppId
import com.example.domain.model.LinuxBackendType
import com.example.domain.model.LinuxEngineCapabilities
import com.example.linux.NetworkPortRow
import com.example.linux.StorageStats
import com.example.linux.SystemTelemetry
import com.example.linux.audio.AudioBridgeState
import com.example.linux.display.DisplayClientState
import com.example.linux.runtime.DoctorCheckItem
import com.example.service.GuardrailState
import com.example.service.LinuxServiceSnapshot
import com.example.ui.theme.LocalYaruColors

internal enum class SettingsCategory(
    val title: String,
    val subtitle: String,
    val icon: ImageVector,
    val keywords: String
) {
    SYSTEM(
        title = "System",
        subtitle = "Display, brightness, audio, storage, multitasking & power",
        icon = Icons.Rounded.Tune,
        keywords = "display brightness scaling orientation split audio pulseaudio chime storage battery power recovery reset"
    ),
    PERSONALIZATION(
        title = "Personalization",
        subtitle = "Wallpaper, system color sync, themes, dark mode & taskbar",
        icon = Icons.Rounded.Brush,
        keywords = "wallpaper theme color sync accent dark light mode taskbar opacity custom photo background"
    ),
    LINUX_RUNTIME(
        title = "Linux Runtime",
        subtitle = "AVF / PRoot engines, X11/VNC graphics, containers & daemon",
        icon = Icons.Rounded.Memory,
        keywords = "linux engine backend proot avf qemu busybox pty rootfs distro alpine ubuntu service reboot daemon x11 vnc framebuffer display xvnc"
    ),
    NETWORK(
        title = "Network & Internet",
        subtitle = "Connectivity, DNS resolver, localhost dev ports & OpenSSH",
        icon = Icons.Rounded.Wifi,
        keywords = "wifi network internet dns resolv.conf port localhost ssh vnc tcp socket openssh"
    ),
    APPS_TERMINAL(
        title = "Apps & Terminal",
        subtitle = "16 default PC apps, terminal font, extra keys & CLI packages",
        icon = Icons.Rounded.Apps,
        keywords = "terminal font size extra keys software center packages apt apk default apps notes calendar spreadsheet media paint network tools"
    ),
    TIME_LANGUAGE(
        title = "Time & Language",
        subtitle = "24-hour digital clock, date, locale & timezone",
        icon = Icons.Rounded.Schedule,
        keywords = "clock time 24 hour 12 hour date timezone locale language utf-8"
    ),
    DOCTOR(
        title = "System Doctor",
        subtitle = "Live PRoot, thermal, Android 17 MemoryLimiter & profile diagnostics",
        icon = Icons.Rounded.HealthAndSafety,
        keywords = "doctor diagnostics health thermal memory limiter anonswap phantom process adb report limitations"
    ),
    ABOUT(
        title = "About",
        subtitle = "Device specifications, kernel, CPU, memory & OS info",
        icon = Icons.Rounded.Info,
        keywords = "about specs kernel cpu ram memory model android version package copy"
    )
}

internal data class SettingsScreenContext(
    val settings: DesktopSettings,
    val telemetry: SystemTelemetry,
    val storageStats: StorageStats,
    val capabilities: LinuxEngineCapabilities,
    val activeBackend: LinuxBackendType,
    val audioState: AudioBridgeState,
    val displayState: DisplayClientState,
    val serviceSnapshot: LinuxServiceSnapshot,
    val guardrail: GuardrailState,
    val doctorChecks: List<DoctorCheckItem>,
    val sshPort8022Open: Boolean,
    val sshLanIp: String,
    val linuxInstances: List<LinuxInstanceEntity>,
    val dnsServers: List<String>,
    val listeningPorts: List<NetworkPortRow>,
    val installedPackagesCount: Int,
    val currentTimeText: String,
    val currentFullDateText: String,
    val onUpdateSettings: ((DesktopSettings) -> DesktopSettings) -> Unit,
    val onPickCustomWallpaper: (Uri) -> Unit,
    val onClearCustomWallpaper: () -> Unit,
    val onSwitchBackend: (LinuxBackendType) -> Unit,
    val onOpenX11Display: () -> Unit,
    val onOpenSoftwareCenter: () -> Unit,
    val onLaunchApp: (LinuxAppId) -> Unit,
    val onToggleAudioBridge: () -> Unit,
    val onTestAudioChime: () -> Unit,
    val onSyncDns: () -> Unit,
    val onOpenLocalhost: (String) -> Unit,
    val onLaunchDistro: (String) -> Unit,
    val onStartOrStopService: () -> Unit,
    val onToggleWakeLock: () -> Unit,
    val onToggleWifiLock: () -> Unit,
    val onOpenKeepAliveWizard: () -> Unit,
    val onRunSystemDoctor: () -> Unit,
    val onExportSupportBundle: (Uri) -> Unit,
    val onStartOpenSsh: (LinuxInstanceEntity, String, String) -> Unit,
    val onStopOpenSsh: (LinuxInstanceEntity) -> Unit,
    val onRefreshOpenSsh: () -> Unit,
    val onPickSafFolder: (Uri) -> Unit,
    val onSyncSafFolder: (Boolean) -> Unit,
    val onRebootLinux: () -> Unit,
    val onResetRootFs: () -> Unit
)

/**
 * Windows 11-Style Categorized Settings App:
 * - Wide/Landscape: Two-pane master-detail with search bar, device profile header, and active accent sidebar indicator.
 * - Compact/Portrait: Categorized Home list with live search & drill-down subpages with BackHandler support.
 */
@Composable
fun SettingsApp(
    settings: DesktopSettings,
    telemetry: SystemTelemetry,
    storageStats: StorageStats,
    capabilities: LinuxEngineCapabilities,
    activeBackend: LinuxBackendType,
    audioState: AudioBridgeState,
    displayState: DisplayClientState,
    serviceSnapshot: LinuxServiceSnapshot = LinuxServiceSnapshot(),
    guardrail: GuardrailState = GuardrailState(),
    doctorChecks: List<DoctorCheckItem> = emptyList(),
    sshPort8022Open: Boolean = false,
    sshLanIp: String = "127.0.0.1",
    linuxInstances: List<LinuxInstanceEntity> = emptyList(),
    dnsServers: List<String> = emptyList(),
    listeningPorts: List<NetworkPortRow> = emptyList(),
    installedPackagesCount: Int = 0,
    currentTimeText: String = "14:08",
    currentFullDateText: String = "",
    onUpdateSettings: ((DesktopSettings) -> DesktopSettings) -> Unit,
    onPickCustomWallpaper: (Uri) -> Unit,
    onClearCustomWallpaper: () -> Unit,
    onSwitchBackend: (LinuxBackendType) -> Unit,
    onOpenX11Display: () -> Unit,
    onOpenSoftwareCenter: () -> Unit = {},
    onLaunchApp: (LinuxAppId) -> Unit = {},
    onToggleAudioBridge: () -> Unit,
    onTestAudioChime: () -> Unit,
    onSyncDns: () -> Unit = {},
    onOpenLocalhost: (String) -> Unit = {},
    onLaunchDistro: (String) -> Unit = {},
    onStartOrStopService: () -> Unit = {},
    onToggleWakeLock: () -> Unit = {},
    onToggleWifiLock: () -> Unit = {},
    onOpenKeepAliveWizard: () -> Unit = {},
    onRunSystemDoctor: () -> Unit = {},
    onExportSupportBundle: (Uri) -> Unit = {},
    onStartOpenSsh: (LinuxInstanceEntity, String, String) -> Unit = { _, _, _ -> },
    onStopOpenSsh: (LinuxInstanceEntity) -> Unit = {},
    onRefreshOpenSsh: () -> Unit = {},
    onPickSafFolder: (Uri) -> Unit = {},
    onSyncSafFolder: (Boolean) -> Unit = {},
    onRebootLinux: () -> Unit = {},
    onResetRootFs: () -> Unit,
    requestedCategory: String? = null,
    onConsumeRequestedCategory: () -> Unit = {},
    modifier: Modifier = Modifier
) {
    val ctx = SettingsScreenContext(
        settings = settings,
        telemetry = telemetry,
        storageStats = storageStats,
        capabilities = capabilities,
        activeBackend = activeBackend,
        audioState = audioState,
        displayState = displayState,
        serviceSnapshot = serviceSnapshot,
        guardrail = guardrail,
        doctorChecks = doctorChecks,
        sshPort8022Open = sshPort8022Open,
        sshLanIp = sshLanIp,
        linuxInstances = linuxInstances,
        dnsServers = dnsServers,
        listeningPorts = listeningPorts,
        installedPackagesCount = installedPackagesCount,
        currentTimeText = currentTimeText,
        currentFullDateText = currentFullDateText,
        onUpdateSettings = onUpdateSettings,
        onPickCustomWallpaper = onPickCustomWallpaper,
        onClearCustomWallpaper = onClearCustomWallpaper,
        onSwitchBackend = onSwitchBackend,
        onOpenX11Display = onOpenX11Display,
        onOpenSoftwareCenter = onOpenSoftwareCenter,
        onLaunchApp = onLaunchApp,
        onToggleAudioBridge = onToggleAudioBridge,
        onTestAudioChime = onTestAudioChime,
        onSyncDns = onSyncDns,
        onOpenLocalhost = onOpenLocalhost,
        onLaunchDistro = onLaunchDistro,
        onStartOrStopService = onStartOrStopService,
        onToggleWakeLock = onToggleWakeLock,
        onToggleWifiLock = onToggleWifiLock,
        onOpenKeepAliveWizard = onOpenKeepAliveWizard,
        onRunSystemDoctor = onRunSystemDoctor,
        onExportSupportBundle = onExportSupportBundle,
        onStartOpenSsh = onStartOpenSsh,
        onStopOpenSsh = onStopOpenSsh,
        onRefreshOpenSsh = onRefreshOpenSsh,
        onPickSafFolder = onPickSafFolder,
        onSyncSafFolder = onSyncSafFolder,
        onRebootLinux = onRebootLinux,
        onResetRootFs = onResetRootFs
    )

    var selectedCategory by remember { mutableStateOf(SettingsCategory.SYSTEM) }
    var compactActiveCategory by remember { mutableStateOf<SettingsCategory?>(null) }
    var searchQuery by remember { mutableStateOf("") }
    var showResetDialog by remember { mutableStateOf(false) }

    LaunchedEffect(requestedCategory) {
        if (!requestedCategory.isNullOrBlank()) {
            val target = SettingsCategory.entries.firstOrNull {
                it.name.equals(requestedCategory, ignoreCase = true)
            }
            if (target != null) {
                selectedCategory = target
                compactActiveCategory = target
            }
            onConsumeRequestedCategory()
        }
    }

    val photoPicker = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.PickVisualMedia()
    ) { uri ->
        if (uri != null) onPickCustomWallpaper(uri)
    }

    val filteredCategories = remember(searchQuery) {
        if (searchQuery.isBlank()) SettingsCategory.entries
        else SettingsCategory.entries.filter { cat ->
            cat.title.contains(searchQuery, ignoreCase = true) ||
                cat.subtitle.contains(searchQuery, ignoreCase = true) ||
                cat.keywords.contains(searchQuery, ignoreCase = true)
        }
    }

    BoxWithConstraints(
        modifier = modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background)
            .testTag("settings_root")
    ) {
        val isTwoPane = maxWidth >= 600.dp

        if (isTwoPane) {
            val yaru = LocalYaruColors.current
            Row(modifier = Modifier.fillMaxSize()) {
                // Windows 11 Left Navigation Sidebar
                Column(
                    modifier = Modifier
                        .width(248.dp)
                        .fillMaxHeight()
                        .background(yaru.sidebarBg)
                        .padding(12.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    SettingsProfileHeader(
                        deviceModel = telemetry.deviceModel,
                        backendBadge = activeBackend.shortBadge
                    )

                    SettingsSearchField(
                        query = searchQuery,
                        onQueryChange = { q ->
                            searchQuery = q
                            if (q.isNotBlank()) {
                                val firstMatch = SettingsCategory.entries.firstOrNull { cat ->
                                    cat.title.contains(q, ignoreCase = true) ||
                                        cat.subtitle.contains(q, ignoreCase = true) ||
                                        cat.keywords.contains(q, ignoreCase = true)
                                }
                                if (firstMatch != null) selectedCategory = firstMatch
                            }
                        }
                    )

                    Column(
                        modifier = Modifier
                            .weight(1f)
                            .verticalScroll(rememberScrollState()),
                        verticalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        filteredCategories.forEach { category ->
                            SidebarCategoryItem(
                                category = category,
                                selected = selectedCategory == category,
                                onClick = { selectedCategory = category }
                            )
                        }
                    }
                }

                // Vertical hairline divider
                Box(
                    modifier = Modifier
                        .width(1.dp)
                        .fillMaxHeight()
                        .background(MaterialTheme.colorScheme.outline.copy(alpha = 0.35f))
                )

                // Right Scrollable Detail Pane
                SettingsCategoryDetailPane(
                    category = selectedCategory,
                    ctx = ctx,
                    showBackButton = false,
                    onBack = {},
                    onPickImage = {
                        photoPicker.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly))
                    },
                    onRequestResetRootFs = { showResetDialog = true },
                    modifier = Modifier.weight(1f)
                )
            }
        } else {
            // Compact / Portrait Windows-style Drill-Down
            val openCat = compactActiveCategory
            BackHandler(enabled = openCat != null) {
                compactActiveCategory = null
            }

            if (openCat == null) {
                Column(
                    modifier = Modifier
                        .fillMaxSize()
                        .verticalScroll(rememberScrollState())
                        .padding(14.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    SettingsProfileHeader(
                        deviceModel = telemetry.deviceModel,
                        backendBadge = activeBackend.shortBadge
                    )
                    SettingsSearchField(
                        query = searchQuery,
                        onQueryChange = { searchQuery = it }
                    )

                    filteredCategories.forEach { category ->
                        CompactCategoryCard(
                            category = category,
                            onClick = { compactActiveCategory = category }
                        )
                    }
                    if (filteredCategories.isEmpty()) {
                        Text(
                            text = "No settings match \"$searchQuery\"",
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.padding(12.dp)
                        )
                    }
                    Spacer(Modifier.height(12.dp))
                }
            } else {
                SettingsCategoryDetailPane(
                    category = openCat,
                    ctx = ctx,
                    showBackButton = true,
                    onBack = { compactActiveCategory = null },
                    onPickImage = {
                        photoPicker.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly))
                    },
                    onRequestResetRootFs = { showResetDialog = true },
                    modifier = Modifier.fillMaxSize()
                )
            }
        }
    }

    if (showResetDialog) {
        AlertDialog(
            onDismissRequest = { showResetDialog = false },
            title = { Text("Reset Linux Workspace?") },
            text = { Text("This deletes user files in /home/ubuntu and recreates the default Linux home folders.") },
            confirmButton = {
                Button(
                    onClick = {
                        showResetDialog = false
                        onResetRootFs()
                    },
                    colors = ButtonDefaults.buttonColors(
                        containerColor = Color(0xFFC62828),
                        contentColor = Color.White
                    )
                ) {
                    Text("Reset Workspace")
                }
            },
            dismissButton = {
                TextButton(onClick = { showResetDialog = false }) { Text("Cancel") }
            }
        )
    }
}

@Composable
private fun SettingsProfileHeader(
    deviceModel: String,
    backendBadge: String
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(12.dp))
            .background(MaterialTheme.colorScheme.surface)
            .border(0.75.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.4f), RoundedCornerShape(12.dp))
            .padding(10.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        Image(
            painter = painterResource(id = R.drawable.ic_linux_tux),
            contentDescription = "LinuxDesk",
            modifier = Modifier
                .size(38.dp)
                .clip(CircleShape)
        )
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = "ubuntu@linuxdesk",
                style = MaterialTheme.typography.bodyMedium,
                fontWeight = FontWeight.SemiBold,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            Text(
                text = "$deviceModel • $backendBadge",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}

@Composable
private fun SettingsSearchField(
    query: String,
    onQueryChange: (String) -> Unit
) {
    val accent = MaterialTheme.colorScheme.primary
    OutlinedTextField(
        value = query,
        onValueChange = onQueryChange,
        placeholder = { Text("Find a setting...", fontSize = 13.sp) },
        leadingIcon = { Icon(Icons.Rounded.Search, contentDescription = null, tint = accent, modifier = Modifier.size(18.dp)) },
        trailingIcon = {
            if (query.isNotEmpty()) {
                IconButton(onClick = { onQueryChange("") }) {
                    Icon(Icons.Rounded.Close, contentDescription = "Clear Search", modifier = Modifier.size(16.dp))
                }
            }
        },
        singleLine = true,
        shape = RoundedCornerShape(10.dp),
        colors = OutlinedTextFieldDefaults.colors(
            focusedBorderColor = accent,
            unfocusedBorderColor = MaterialTheme.colorScheme.outline.copy(alpha = 0.5f)
        ),
        modifier = Modifier
            .fillMaxWidth()
            .testTag("settings_search_input")
    )
}

@Composable
private fun SidebarCategoryItem(
    category: SettingsCategory,
    selected: Boolean,
    onClick: () -> Unit
) {
    val accent = MaterialTheme.colorScheme.primary
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(10.dp))
            .background(if (selected) accent.copy(alpha = 0.16f) else Color.Transparent)
            .clickable(onClick = onClick)
            .padding(horizontal = 8.dp, vertical = 10.dp)
            .testTag("settings_nav_${category.name.lowercase()}"),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        Box(
            modifier = Modifier
                .width(3.dp)
                .height(18.dp)
                .clip(RoundedCornerShape(2.dp))
                .background(if (selected) accent else Color.Transparent)
        )
        Icon(
            imageVector = category.icon,
            contentDescription = null,
            tint = if (selected) accent else MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.size(19.dp)
        )
        Text(
            text = category.title,
            style = MaterialTheme.typography.bodyMedium,
            fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
            color = if (selected) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.onSurfaceVariant,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
    }
}

@Composable
private fun CompactCategoryCard(
    category: SettingsCategory,
    onClick: () -> Unit
) {
    val accent = MaterialTheme.colorScheme.primary
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(12.dp))
            .background(MaterialTheme.colorScheme.surface)
            .border(0.75.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.4f), RoundedCornerShape(12.dp))
            .clickable(onClick = onClick)
            .padding(horizontal = 14.dp, vertical = 12.dp)
            .testTag("settings_cat_${category.name.lowercase()}"),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Box(
            modifier = Modifier
                .size(40.dp)
                .clip(RoundedCornerShape(10.dp))
                .background(accent.copy(alpha = 0.14f)),
            contentAlignment = Alignment.Center
        ) {
            Icon(
                imageVector = category.icon,
                contentDescription = null,
                tint = accent,
                modifier = Modifier.size(21.dp)
            )
        }
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = category.title,
                style = MaterialTheme.typography.bodyLarge,
                fontWeight = FontWeight.SemiBold
            )
            Text(
                text = category.subtitle,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis
            )
        }
        Icon(
            imageVector = Icons.AutoMirrored.Rounded.KeyboardArrowRight,
            contentDescription = null,
            tint = MaterialTheme.colorScheme.onSurfaceVariant
        )
    }
}

@Composable
private fun SettingsCategoryDetailPane(
    category: SettingsCategory,
    ctx: SettingsScreenContext,
    showBackButton: Boolean,
    onBack: () -> Unit,
    onPickImage: () -> Unit,
    onRequestResetRootFs: () -> Unit,
    modifier: Modifier = Modifier
) {
    Column(
        modifier = modifier
            .fillMaxHeight()
            .verticalScroll(rememberScrollState())
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            if (showBackButton) {
                IconButton(
                    onClick = onBack,
                    modifier = Modifier.testTag("settings_detail_back_btn")
                ) {
                    Icon(
                        imageVector = Icons.AutoMirrored.Rounded.ArrowBack,
                        contentDescription = "Back to Settings Categories",
                        tint = MaterialTheme.colorScheme.primary
                    )
                }
            }
            Column {
                Text(
                    text = "Settings  ›  ${category.title}",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.primary,
                    fontWeight = FontWeight.Medium
                )
                Text(
                    text = category.title,
                    style = MaterialTheme.typography.headlineSmall,
                    fontWeight = FontWeight.Bold
                )
            }
        }

        HorizontalDivider(color = MaterialTheme.colorScheme.outline.copy(alpha = 0.3f))

        when (category) {
            SettingsCategory.SYSTEM -> SystemCategoryContent(ctx, onRequestResetRootFs)
            SettingsCategory.PERSONALIZATION -> PersonalizationCategoryContent(ctx, onPickImage)
            SettingsCategory.LINUX_RUNTIME -> LinuxRuntimeCategoryContent(ctx)
            SettingsCategory.NETWORK -> NetworkCategoryContent(ctx)
            SettingsCategory.APPS_TERMINAL -> AppsTerminalCategoryContent(ctx)
            SettingsCategory.TIME_LANGUAGE -> TimeLanguageCategoryContent(ctx)
            SettingsCategory.DOCTOR -> SystemDoctorCategoryContent(ctx)
            SettingsCategory.ABOUT -> AboutCategoryContent(ctx)
        }

        Spacer(Modifier.height(16.dp))
    }
}
