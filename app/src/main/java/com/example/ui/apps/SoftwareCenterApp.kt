package com.example.ui.apps

import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AddCircleOutline
import androidx.compose.material.icons.rounded.Archive
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.CloudDownload
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.Hub
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Restore
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.Security
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material.icons.rounded.Terminal
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Tab
import androidx.compose.material3.TabRow
import androidx.compose.material3.TabRowDefaults
import androidx.compose.material3.TabRowDefaults.tabIndicatorOffset
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.data.local.LinuxInstanceEntity
import com.example.domain.model.LinuxDistro
import com.example.domain.model.LinuxInstanceStatus
import com.example.linux.LinuxPackage
import com.example.linux.formatBytes
import com.example.linux.runtime.DistroCatalog
import com.example.linux.runtime.DistroCatalogEntry
import com.example.linux.runtime.LinuxSetupProfile
import com.example.domain.model.LinuxEngineCapabilities
import com.example.ui.theme.MonoFontFamily

@Composable
fun SoftwareCenterApp(
    catalog: List<LinuxPackage>,
    installedNames: Set<String>,
    linuxInstances: List<LinuxInstanceEntity>,
    capabilities: LinuxEngineCapabilities,
    distroInstallStatus: Map<String, String>,
    distroInstallProgress: Map<String, Float>,
    distroCatalog: DistroCatalog? = null,
    catalogUrl: String = "",
    catalogRefreshing: Boolean = false,
    catalogStatusMessage: String? = null,
    sshLanIp: String = "127.0.0.1",
    sshPort8022Open: Boolean = false,
    backupBusyStatus: String? = null,
    onInstall: (String) -> Unit,
    onRemove: (String) -> Unit,
    onRunInTerminal: (String) -> Unit,
    onInstallDistro: (LinuxDistro) -> Unit,
    onLaunchDistro: (LinuxDistro) -> Unit,
    onInstallCatalogInstance: (DistroCatalogEntry, String, Boolean) -> Unit = { _, _, _ -> },
    onRefreshCatalog: (String) -> Unit = {},
    onResetCatalog: () -> Unit = {},
    onUpdateInstanceConfig: (String, InstanceConfigUpdate) -> Unit = { _, _ -> },
    onCloneInstance: (LinuxInstanceEntity, String) -> Unit = { _, _ -> },
    onRefreshStorageSizes: () -> Unit = {},
    onExportBackup: (LinuxInstanceEntity, Uri) -> Unit = { _, _ -> },
    onRestoreBackup: (String, Uri) -> Unit = { _, _ -> },
    onApplySetupProfile: (LinuxInstanceEntity, LinuxSetupProfile) -> Unit = { _, _ -> },
    onStartOpenSsh: (LinuxInstanceEntity, String, String) -> Unit = { _, _, _ -> },
    onStopOpenSsh: (LinuxInstanceEntity) -> Unit = {},
    onInstallCustomOci: (String, String, Boolean) -> Unit = { _, _, _ -> },
    onInstallCustomUrl: (String, String, Boolean) -> Unit = { _, _, _ -> },
    onInstallCustomUri: (String, Uri, Boolean) -> Unit = { _, _, _ -> },
    onLaunchInstance: (LinuxInstanceEntity) -> Unit = {},
    onRemoveInstance: (LinuxInstanceEntity) -> Unit = {},
    onDismissInstallStatus: (String) -> Unit = {},
    modifier: Modifier = Modifier
) {
    var selectedTab by remember { mutableIntStateOf(1) }
    val tabs = listOf("Quick CLI Tools", "Full Linux Distros")

    Column(
        modifier = modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background)
            .testTag("software_center_app")
    ) {
        TabRow(
            selectedTabIndex = selectedTab,
            containerColor = MaterialTheme.colorScheme.surface,
            contentColor = MaterialTheme.colorScheme.primary,
            indicator = { tabPositions ->
                TabRowDefaults.SecondaryIndicator(
                    modifier = Modifier.tabIndicatorOffset(tabPositions[selectedTab]),
                    color = MaterialTheme.colorScheme.primary
                )
            }
        ) {
            tabs.forEachIndexed { idx, title ->
                Tab(
                    selected = selectedTab == idx,
                    onClick = { selectedTab = idx },
                    modifier = Modifier.testTag("software_tab_$idx"),
                    text = {
                        Text(
                            text = title,
                            fontWeight = if (selectedTab == idx) FontWeight.SemiBold else FontWeight.Normal
                        )
                    }
                )
            }
        }

        when (selectedTab) {
            0 -> AptPackagesTab(
                catalog = catalog,
                installedNames = installedNames,
                onInstall = onInstall,
                onRemove = onRemove,
                onRunInTerminal = onRunInTerminal
            )
            else -> LinuxDistrosTab(
                linuxInstances = linuxInstances,
                capabilities = capabilities,
                distroInstallStatus = distroInstallStatus,
                distroInstallProgress = distroInstallProgress,
                distroCatalog = distroCatalog,
                catalogUrl = catalogUrl,
                catalogRefreshing = catalogRefreshing,
                catalogStatusMessage = catalogStatusMessage,
                sshLanIp = sshLanIp,
                sshPort8022Open = sshPort8022Open,
                backupBusyStatus = backupBusyStatus,
                onInstallDistro = onInstallDistro,
                onLaunchDistro = onLaunchDistro,
                onInstallCatalogInstance = onInstallCatalogInstance,
                onRefreshCatalog = onRefreshCatalog,
                onResetCatalog = onResetCatalog,
                onUpdateInstanceConfig = onUpdateInstanceConfig,
                onCloneInstance = onCloneInstance,
                onRefreshStorageSizes = onRefreshStorageSizes,
                onExportBackup = onExportBackup,
                onRestoreBackup = onRestoreBackup,
                onApplySetupProfile = onApplySetupProfile,
                onStartOpenSsh = onStartOpenSsh,
                onStopOpenSsh = onStopOpenSsh,
                onInstallCustomOci = onInstallCustomOci,
                onInstallCustomUrl = onInstallCustomUrl,
                onInstallCustomUri = onInstallCustomUri,
                onLaunchInstance = onLaunchInstance,
                onRemoveInstance = onRemoveInstance,
                onDismissInstallStatus = onDismissInstallStatus
            )
        }
    }
}

@Composable
private fun AptPackagesTab(
    catalog: List<LinuxPackage>,
    installedNames: Set<String>,
    onInstall: (String) -> Unit,
    onRemove: (String) -> Unit,
    onRunInTerminal: (String) -> Unit
) {
    var query by remember { mutableStateOf("") }
    var selectedCategory by remember { mutableStateOf("All") }

    val categories = remember(catalog) {
        listOf("All", "Installed") + catalog.map { it.category }.distinct().sorted()
    }

    val filtered = remember(catalog, installedNames, query, selectedCategory) {
        catalog.filter { pkg ->
            val matchesCategory = when (selectedCategory) {
                "All" -> true
                "Installed" -> pkg.name in installedNames
                else -> pkg.category.equals(selectedCategory, ignoreCase = true)
            }
            val matchesQuery = query.isBlank() ||
                pkg.name.contains(query, ignoreCase = true) ||
                pkg.summary.contains(query, ignoreCase = true) ||
                pkg.category.contains(query, ignoreCase = true)
            matchesCategory && matchesQuery
        }
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(12.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = "Ubuntu APT Software Repository",
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.SemiBold
                )
                Text(
                    text = "Install executable Linux CLI tools into /usr/local/bin",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            Text(
                text = "${installedNames.size}/${catalog.size} installed",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.primary,
                fontWeight = FontWeight.SemiBold
            )
        }

        Spacer(Modifier.height(10.dp))

        OutlinedTextField(
            value = query,
            onValueChange = { query = it },
            placeholder = { Text("Search packages (cowsay, tree, sysbench...)") },
            leadingIcon = { Icon(Icons.Rounded.Search, contentDescription = null, tint = MaterialTheme.colorScheme.primary) },
            trailingIcon = {
                if (query.isNotEmpty()) {
                    IconButton(onClick = { query = "" }) {
                        Icon(Icons.Rounded.Close, contentDescription = "Clear search")
                    }
                }
            },
            singleLine = true,
            shape = RoundedCornerShape(12.dp),
            modifier = Modifier
                .fillMaxWidth()
                .testTag("software_search_input")
        )

        Spacer(Modifier.height(8.dp))

        LazyRow(
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            modifier = Modifier.fillMaxWidth()
        ) {
            items(categories) { category ->
                val isSelected = selectedCategory == category
                FilterChip(
                    selected = isSelected,
                    onClick = { selectedCategory = category },
                    label = { Text(category, fontSize = 12.sp) },
                    colors = FilterChipDefaults.filterChipColors(
                        selectedContainerColor = MaterialTheme.colorScheme.primary.copy(alpha = 0.20f),
                        selectedLabelColor = MaterialTheme.colorScheme.primary
                    ),
                    modifier = Modifier.testTag("software_cat_$category")
                )
            }
        }

        Spacer(Modifier.height(8.dp))

        LazyColumn(
            contentPadding = PaddingValues(bottom = 12.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
            modifier = Modifier.weight(1f)
        ) {
            items(filtered, key = { it.name }) { pkg ->
                val isInstalled = pkg.name in installedNames
                Card(
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                    shape = RoundedCornerShape(12.dp)
                ) {
                    Column(modifier = Modifier.padding(14.dp)) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.weight(1f)) {
                                Text(
                                    text = pkg.name,
                                    fontFamily = MonoFontFamily,
                                    fontSize = 15.sp,
                                    fontWeight = FontWeight.Bold,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                                Spacer(Modifier.width(8.dp))
                                Text(
                                    text = pkg.version,
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                                Spacer(Modifier.width(8.dp))
                                Text(
                                    text = pkg.category,
                                    fontSize = 10.sp,
                                    color = MaterialTheme.colorScheme.primary,
                                    modifier = Modifier
                                        .clip(RoundedCornerShape(6.dp))
                                        .background(MaterialTheme.colorScheme.primary.copy(alpha = 0.14f))
                                        .padding(horizontal = 6.dp, vertical = 2.dp)
                                )
                            }
                            if (isInstalled) {
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    Icon(
                                        imageVector = Icons.Rounded.CheckCircle,
                                        contentDescription = "Installed",
                                        tint = Color(0xFF4CAF50),
                                        modifier = Modifier.size(16.dp)
                                    )
                                    Spacer(Modifier.width(4.dp))
                                    Text(
                                        "Installed",
                                        fontSize = 11.sp,
                                        color = Color(0xFF4CAF50),
                                        fontWeight = FontWeight.SemiBold
                                    )
                                }
                            } else {
                                Text(
                                    "${pkg.sizeKb} KB",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        }

                        Spacer(Modifier.height(4.dp))
                        Text(
                            text = pkg.summary,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        Spacer(Modifier.height(10.dp))

                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            if (isInstalled) {
                                Button(
                                    onClick = { onRunInTerminal(pkg.sampleCommand) },
                                    colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.primary),
                                    shape = RoundedCornerShape(8.dp),
                                    contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp),
                                    modifier = Modifier.testTag("apt_run_${pkg.name}")
                                ) {
                                    Icon(Icons.Rounded.PlayArrow, contentDescription = null, modifier = Modifier.size(16.dp))
                                    Spacer(Modifier.width(4.dp))
                                    Text("Run", fontSize = 12.sp)
                                }
                                OutlinedButton(
                                    onClick = { onRemove(pkg.name) },
                                    shape = RoundedCornerShape(8.dp),
                                    contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp),
                                    modifier = Modifier.testTag("apt_remove_${pkg.name}")
                                ) {
                                    Text("Remove", fontSize = 12.sp)
                                }
                            } else {
                                Button(
                                    onClick = { onInstall(pkg.name) },
                                    colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.primary),
                                    shape = RoundedCornerShape(8.dp),
                                    contentPadding = PaddingValues(horizontal = 14.dp, vertical = 6.dp),
                                    modifier = Modifier.testTag("apt_install_${pkg.name}")
                                ) {
                                    Icon(Icons.Rounded.Download, contentDescription = null, modifier = Modifier.size(16.dp))
                                    Spacer(Modifier.width(5.dp))
                                    Text("Install", fontSize = 12.sp)
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun LinuxDistrosTab(
    linuxInstances: List<LinuxInstanceEntity>,
    capabilities: LinuxEngineCapabilities,
    distroInstallStatus: Map<String, String>,
    distroInstallProgress: Map<String, Float>,
    distroCatalog: DistroCatalog?,
    catalogUrl: String,
    catalogRefreshing: Boolean,
    catalogStatusMessage: String?,
    sshLanIp: String,
    sshPort8022Open: Boolean,
    backupBusyStatus: String?,
    onInstallDistro: (LinuxDistro) -> Unit,
    onLaunchDistro: (LinuxDistro) -> Unit,
    onInstallCatalogInstance: (DistroCatalogEntry, String, Boolean) -> Unit,
    onRefreshCatalog: (String) -> Unit,
    onResetCatalog: () -> Unit,
    onUpdateInstanceConfig: (String, InstanceConfigUpdate) -> Unit,
    onCloneInstance: (LinuxInstanceEntity, String) -> Unit,
    onRefreshStorageSizes: () -> Unit,
    onExportBackup: (LinuxInstanceEntity, Uri) -> Unit,
    onRestoreBackup: (String, Uri) -> Unit,
    onApplySetupProfile: (LinuxInstanceEntity, LinuxSetupProfile) -> Unit,
    onStartOpenSsh: (LinuxInstanceEntity, String, String) -> Unit,
    onStopOpenSsh: (LinuxInstanceEntity) -> Unit,
    onInstallCustomOci: (String, String, Boolean) -> Unit,
    onInstallCustomUrl: (String, String, Boolean) -> Unit,
    onInstallCustomUri: (String, Uri, Boolean) -> Unit,
    onLaunchInstance: (LinuxInstanceEntity) -> Unit,
    onRemoveInstance: (LinuxInstanceEntity) -> Unit,
    onDismissInstallStatus: (String) -> Unit = {}
) {
    var showCustomInstaller by remember { mutableStateOf(false) }
    var showRefreshCatalogDialog by remember { mutableStateOf(false) }
    var pendingDeleteInstance by remember { mutableStateOf<LinuxInstanceEntity?>(null) }
    var editingInstance by remember { mutableStateOf<LinuxInstanceEntity?>(null) }
    var cloningInstance by remember { mutableStateOf<LinuxInstanceEntity?>(null) }
    var profileInstance by remember { mutableStateOf<LinuxInstanceEntity?>(null) }
    var sshInstance by remember { mutableStateOf<LinuxInstanceEntity?>(null) }
    var backupTargetInstance by remember { mutableStateOf<LinuxInstanceEntity?>(null) }
    var pendingRestoreUri by remember { mutableStateOf<Uri?>(null) }
    var restoreNameInput by remember { mutableStateOf("Restored Linux") }
    var newInstanceCatalogEntry by remember { mutableStateOf<DistroCatalogEntry?>(null) }

    val exportBackupLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.CreateDocument("application/x-xz")
    ) { uri ->
        val inst = backupTargetInstance
        backupTargetInstance = null
        if (uri != null && inst != null) {
            onExportBackup(inst, uri)
        }
    }

    val restoreBackupLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument()
    ) { uri ->
        if (uri != null) {
            restoreNameInput = "Restored Linux"
            pendingRestoreUri = uri
        }
    }

    androidx.compose.runtime.LaunchedEffect(linuxInstances.size) {
        onRefreshStorageSizes()
    }

    val builtInIds = remember { LinuxDistro.entries.map { it.id }.toSet() }
    val installedContainers = remember(linuxInstances) {
        linuxInstances.filter { inst ->
            inst.distroId != "host-sandbox" &&
                (inst.rootfsPath.contains("instances/") || inst.rootfsPath.contains("distros/"))
        }
    }
    val installedByDistroId = remember(installedContainers) {
        installedContainers.associateBy { it.distroId }
    }
    val pendingTasks = remember(distroInstallStatus, installedContainers) {
        val installedKeys = installedContainers.flatMap { listOf(it.id, it.distroId) }.toSet()
        distroInstallStatus.entries.filter { (key, _) ->
            key !in builtInIds && key !in installedKeys
        }
    }

    if (showCustomInstaller) {
        CustomLinuxInstallerDialog(
            onDismiss = { showCustomInstaller = false },
            onInstallOci = onInstallCustomOci,
            onInstallUrl = onInstallCustomUrl,
            onInstallLocalUri = onInstallCustomUri
        )
    }

    if (showRefreshCatalogDialog) {
        RefreshCatalogDialog(
            currentUrl = catalogUrl,
            defaultUrl = distroCatalog?.catalogUrl.orEmpty(),
            lastUpdated = distroCatalog?.updatedAt.orEmpty(),
            onDismiss = { showRefreshCatalogDialog = false },
            onRefreshUrl = onRefreshCatalog,
            onResetBundled = onResetCatalog
        )
    }

    editingInstance?.let { inst ->
        InstanceConfigDialog(
            instance = inst,
            onDismiss = { editingInstance = null },
            onSave = { updated ->
                onUpdateInstanceConfig(inst.id, updated)
                editingInstance = null
            }
        )
    }

    cloningInstance?.let { inst ->
        CloneInstanceDialog(
            source = inst,
            onDismiss = { cloningInstance = null },
            onConfirmClone = { newName ->
                onCloneInstance(inst, newName)
                cloningInstance = null
            }
        )
    }

    newInstanceCatalogEntry?.let { entry ->
        NewCatalogInstanceDialog(
            entry = entry,
            onDismiss = { newInstanceCatalogEntry = null },
            onConfirmInstall = { name, autoLaunch ->
                onInstallCatalogInstance(entry, name, autoLaunch)
                newInstanceCatalogEntry = null
            }
        )
    }

    profileInstance?.let { inst ->
        SetupProfilePickerDialog(
            instance = inst,
            onDismiss = { profileInstance = null },
            onApplyProfile = { profile ->
                onApplySetupProfile(inst, profile)
                profileInstance = null
            }
        )
    }

    sshInstance?.let { inst ->
        OpenSshServerDialog(
            instance = inst,
            lanIp = sshLanIp,
            portOpen = sshPort8022Open,
            onDismiss = { sshInstance = null },
            onStartSsh = { pw, key -> onStartOpenSsh(inst, pw, key) },
            onStopSsh = { onStopOpenSsh(inst) }
        )
    }

    pendingRestoreUri?.let { uri ->
        AlertDialog(
            onDismissRequest = { pendingRestoreUri = null },
            title = { Text("Restore Linux Instance (.tar.xz)") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(
                        text = "Choose a name for the restored Linux instance (extracts safely into an isolated rootfs):",
                        style = MaterialTheme.typography.bodySmall
                    )
                    OutlinedTextField(
                        value = restoreNameInput,
                        onValueChange = { restoreNameInput = it },
                        label = { Text("Instance Name") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth().testTag("restore_backup_name_input")
                    )
                }
            },
            confirmButton = {
                Button(
                    onClick = {
                        onRestoreBackup(restoreNameInput, uri)
                        pendingRestoreUri = null
                    },
                    modifier = Modifier.testTag("confirm_restore_backup_btn")
                ) {
                    Text("Restore")
                }
            },
            dismissButton = {
                TextButton(onClick = { pendingRestoreUri = null }) { Text("Cancel") }
            }
        )
    }

    pendingDeleteInstance?.let { target ->
        AlertDialog(
            onDismissRequest = { pendingDeleteInstance = null },
            title = { Text("Remove ${target.name}?") },
            text = {
                Text("This permanently deletes the installed RootFS folder and all packages inside ${target.name}.")
            },
            confirmButton = {
                Button(
                    onClick = {
                        onRemoveInstance(target)
                        pendingDeleteInstance = null
                    },
                    colors = ButtonDefaults.buttonColors(
                        containerColor = MaterialTheme.colorScheme.error,
                        contentColor = Color.White
                    )
                ) {
                    Text("Remove")
                }
            },
            dismissButton = {
                TextButton(onClick = { pendingDeleteInstance = null }) {
                    Text("Cancel")
                }
            }
        )
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(12.dp)
    ) {
        // Bundled PRoot + BusyBox Runtime Readiness Banner
        Card(
            colors = CardDefaults.cardColors(
                containerColor = if (capabilities.prootBinaryPath != null) {
                    Color(0xFF12281D)
                } else {
                    MaterialTheme.colorScheme.surfaceVariant
                }
            ),
            shape = RoundedCornerShape(12.dp),
            modifier = Modifier.fillMaxWidth()
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 12.dp, vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Icon(
                    imageVector = Icons.Rounded.CheckCircle,
                    contentDescription = null,
                    tint = if (capabilities.prootBinaryPath != null) Color(0xFF4CAF50) else MaterialTheme.colorScheme.primary,
                    modifier = Modifier.size(20.dp)
                )
                val prootBundled = capabilities.prootBinaryPath != null
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = if (prootBundled) {
                            "PRoot Rootless Linux Engine Bundled (${LinuxDistro.hostAbiLabel()})"
                        } else {
                            "Host BusyBox Engine (${LinuxDistro.hostAbiLabel()})"
                        },
                        style = MaterialTheme.typography.labelLarge,
                        fontWeight = FontWeight.Bold,
                        color = if (prootBundled) Color.White else MaterialTheme.colorScheme.onSurface
                    )
                    Text(
                        text = "BusyBox: ${capabilities.busyboxAppletCount} instant cmds • Install any Linux via OCI/Docker, URL, or local RootFS",
                        style = MaterialTheme.typography.bodySmall,
                        color = if (prootBundled) Color.White.copy(alpha = 0.78f) else MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
        }

        Spacer(Modifier.height(10.dp))

        LazyColumn(
            contentPadding = PaddingValues(bottom = 14.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
            modifier = Modifier.weight(1f)
        ) {
            // Install Any Linux Hero Action Card
            item(key = "install_any_linux_card") {
                Card(
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .border(
                            1.dp,
                            MaterialTheme.colorScheme.primary.copy(alpha = 0.45f),
                            RoundedCornerShape(12.dp)
                        )
                ) {
                    Column(modifier = Modifier.padding(14.dp)) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            Box(
                                modifier = Modifier
                                    .size(38.dp)
                                    .clip(RoundedCornerShape(10.dp))
                                    .background(MaterialTheme.colorScheme.primary.copy(alpha = 0.16f))
                                    .border(1.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.5f), RoundedCornerShape(10.dp)),
                                contentAlignment = Alignment.Center
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.Hub,
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.primary,
                                    modifier = Modifier.size(20.dp)
                                )
                            }
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = "Install Any Linux Distro",
                                    style = MaterialTheme.typography.titleSmall,
                                    fontWeight = FontWeight.Bold,
                                    color = MaterialTheme.colorScheme.onSurface
                                )
                                Text(
                                    text = "Pull any OCI/Docker image (openSUSE, Rocky, Alma, Chimera, Void…), paste any RootFS URL, or import a local .tar.gz / .tar.xz / .tar file.",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        }
                        Spacer(Modifier.height(10.dp))
                        Row(
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            modifier = Modifier.horizontalScroll(rememberScrollState())
                        ) {
                            Button(
                                onClick = { showCustomInstaller = true },
                                colors = ButtonDefaults.buttonColors(
                                    containerColor = MaterialTheme.colorScheme.primary,
                                    contentColor = MaterialTheme.colorScheme.onPrimary
                                ),
                                shape = RoundedCornerShape(8.dp),
                                contentPadding = PaddingValues(horizontal = 14.dp, vertical = 8.dp),
                                modifier = Modifier.testTag("open_custom_linux_installer")
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.AddCircleOutline,
                                    contentDescription = null,
                                    modifier = Modifier.size(17.dp)
                                )
                                Spacer(Modifier.width(6.dp))
                                Text("Install Custom Linux (OCI / URL / File)", fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
                            }
                            OutlinedButton(
                                onClick = { restoreBackupLauncher.launch(arrayOf("*/*")) },
                                shape = RoundedCornerShape(8.dp),
                                contentPadding = PaddingValues(horizontal = 12.dp, vertical = 8.dp),
                                modifier = Modifier.testTag("restore_backup_saf_btn")
                            ) {
                                Icon(Icons.Rounded.Restore, contentDescription = null, modifier = Modifier.size(16.dp))
                                Spacer(Modifier.width(5.dp))
                                Text("Restore .tar.xz Backup", fontSize = 12.sp)
                            }
                        }
                        if (!backupBusyStatus.isNullOrBlank()) {
                            Spacer(Modifier.height(6.dp))
                            Text(
                                text = backupBusyStatus,
                                fontFamily = MonoFontFamily,
                                fontSize = 11.sp,
                                color = MaterialTheme.colorScheme.primary
                            )
                        }
                    }
                }
            }

            // Active / Pending Custom, Catalog, or Clone Tasks
            if (pendingTasks.isNotEmpty()) {
                items(pendingTasks, key = { "pending_${it.key}" }) { (taskId, statusText) ->
                    val progress = distroInstallProgress[taskId]
                    val title = taskId.removePrefix("custom-")
                        .split('-')
                        .joinToString(" ") { w -> w.replaceFirstChar { it.uppercaseChar() } }
                        .ifBlank { "Linux Instance" }
                    Card(
                        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                        shape = RoundedCornerShape(12.dp)
                    ) {
                        Column(modifier = Modifier.padding(14.dp)) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text(
                                    text = title,
                                    style = MaterialTheme.typography.titleSmall,
                                    fontWeight = FontWeight.Bold
                                )
                                if (statusText.startsWith("Failed", ignoreCase = true)) {
                                    TextButton(
                                        onClick = { onDismissInstallStatus(taskId) },
                                        contentPadding = PaddingValues(horizontal = 8.dp, vertical = 0.dp)
                                    ) {
                                        Text("Dismiss", fontSize = 11.sp)
                                    }
                                }
                            }
                            Spacer(Modifier.height(4.dp))
                            Text(
                                text = statusText,
                                fontFamily = MonoFontFamily,
                                fontSize = 11.sp,
                                color = if (statusText.startsWith("Failed", ignoreCase = true)) {
                                    MaterialTheme.colorScheme.error
                                } else {
                                    MaterialTheme.colorScheme.primary
                                }
                            )
                            if (progress != null && progress > 0f) {
                                Spacer(Modifier.height(6.dp))
                                LinearProgressIndicator(
                                    progress = { progress.coerceIn(0f, 1f) },
                                    color = MaterialTheme.colorScheme.primary,
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .height(6.dp)
                                        .clip(RoundedCornerShape(3.dp))
                                )
                            }
                        }
                    }
                }
            }

            // Multi-Instance Manager: All Installed Linux Instances (Launch, Configure, Clone, Delete, Storage Usage)
            if (installedContainers.isNotEmpty()) {
                item(key = "installed_instances_header") {
                    Row(
                        modifier = Modifier.fillMaxWidth().padding(top = 4.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = "Installed Linux Instances (${installedContainers.size})",
                            style = MaterialTheme.typography.labelLarge,
                            fontWeight = FontWeight.Bold,
                            color = MaterialTheme.colorScheme.primary
                        )
                        val totalStorage = installedContainers.sumOf { it.storageBytes }
                        if (totalStorage > 0L) {
                            Text(
                                text = "Total: ${formatBytes(totalStorage)}",
                                fontFamily = MonoFontFamily,
                                fontSize = 11.sp,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                }
                items(installedContainers, key = { "inst_${it.id}" }) { instance ->
                    val statusText = distroInstallStatus[instance.id] ?: distroInstallStatus[instance.distroId]
                    Card(
                        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                        shape = RoundedCornerShape(12.dp)
                    ) {
                        Column(modifier = Modifier.padding(14.dp)) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.SpaceBetween
                            ) {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    modifier = Modifier.weight(1f)
                                ) {
                                    Box(
                                        modifier = Modifier
                                            .size(38.dp)
                                            .clip(RoundedCornerShape(10.dp))
                                            .background(MaterialTheme.colorScheme.primary.copy(alpha = 0.20f))
                                            .border(1.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.55f), RoundedCornerShape(10.dp)),
                                        contentAlignment = Alignment.Center
                                    ) {
                                        Icon(
                                            imageVector = Icons.Rounded.Terminal,
                                            contentDescription = null,
                                            tint = MaterialTheme.colorScheme.primary,
                                            modifier = Modifier.size(20.dp)
                                        )
                                    }
                                    Spacer(Modifier.width(10.dp))
                                    Column {
                                        Text(
                                            text = instance.name,
                                            style = MaterialTheme.typography.titleSmall,
                                            fontWeight = FontWeight.Bold
                                        )
                                        Text(
                                            text = "${instance.distroId} • ${instance.defaultShell} • ${if (instance.storageBytes > 0L) formatBytes(instance.storageBytes) else "ready"}",
                                            style = MaterialTheme.typography.bodySmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                    }
                                }
                                if (instance.lowMemoryMode) {
                                    DistroMetaChip(label = "Low-Mem")
                                }
                            }

                            if (!statusText.isNullOrBlank()) {
                                Spacer(Modifier.height(6.dp))
                                Text(
                                    text = statusText,
                                    fontFamily = MonoFontFamily,
                                    fontSize = 11.sp,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }

                            Spacer(Modifier.height(10.dp))

                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .horizontalScroll(rememberScrollState()),
                                horizontalArrangement = Arrangement.spacedBy(6.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Button(
                                    onClick = { onLaunchInstance(instance) },
                                    colors = ButtonDefaults.buttonColors(
                                        containerColor = Color(0xFF2E7D32),
                                        contentColor = Color.White
                                    ),
                                    shape = RoundedCornerShape(8.dp),
                                    contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp),
                                    modifier = Modifier.testTag("instance_launch_${instance.id}")
                                ) {
                                    Icon(
                                        imageVector = Icons.Rounded.PlayArrow,
                                        contentDescription = null,
                                        modifier = Modifier.size(16.dp)
                                    )
                                    Spacer(Modifier.width(4.dp))
                                    Text("Shell", fontSize = 12.sp)
                                }
                                OutlinedButton(
                                    onClick = { profileInstance = instance },
                                    shape = RoundedCornerShape(8.dp),
                                    contentPadding = PaddingValues(horizontal = 10.dp, vertical = 6.dp),
                                    modifier = Modifier.testTag("instance_profiles_${instance.id}")
                                ) {
                                    Icon(Icons.Rounded.AutoAwesome, contentDescription = null, modifier = Modifier.size(14.dp))
                                    Spacer(Modifier.width(4.dp))
                                    Text("Profiles", fontSize = 11.sp)
                                }
                                OutlinedButton(
                                    onClick = { sshInstance = instance },
                                    shape = RoundedCornerShape(8.dp),
                                    contentPadding = PaddingValues(horizontal = 10.dp, vertical = 6.dp),
                                    modifier = Modifier.testTag("instance_ssh_${instance.id}")
                                ) {
                                    Icon(Icons.Rounded.Security, contentDescription = null, modifier = Modifier.size(14.dp))
                                    Spacer(Modifier.width(4.dp))
                                    Text("SSH", fontSize = 11.sp)
                                }
                                OutlinedButton(
                                    onClick = {
                                        backupTargetInstance = instance
                                        val slug = instance.name.lowercase().replace(Regex("[^a-z0-9]+"), "-").trim('-').ifBlank { "linux" }
                                        exportBackupLauncher.launch("linuxdesk-$slug.tar.xz")
                                    },
                                    shape = RoundedCornerShape(8.dp),
                                    contentPadding = PaddingValues(horizontal = 10.dp, vertical = 6.dp),
                                    modifier = Modifier.testTag("instance_backup_${instance.id}")
                                ) {
                                    Icon(Icons.Rounded.Archive, contentDescription = null, modifier = Modifier.size(14.dp))
                                    Spacer(Modifier.width(4.dp))
                                    Text("Backup", fontSize = 11.sp)
                                }
                                OutlinedButton(
                                    onClick = { editingInstance = instance },
                                    shape = RoundedCornerShape(8.dp),
                                    contentPadding = PaddingValues(horizontal = 10.dp, vertical = 6.dp),
                                    modifier = Modifier.testTag("instance_config_${instance.id}")
                                ) {
                                    Icon(Icons.Rounded.Settings, contentDescription = null, modifier = Modifier.size(14.dp))
                                    Spacer(Modifier.width(4.dp))
                                    Text("Config", fontSize = 11.sp)
                                }
                                OutlinedButton(
                                    onClick = { cloningInstance = instance },
                                    shape = RoundedCornerShape(8.dp),
                                    contentPadding = PaddingValues(horizontal = 10.dp, vertical = 6.dp),
                                    modifier = Modifier.testTag("instance_clone_${instance.id}")
                                ) {
                                    Icon(Icons.Rounded.ContentCopy, contentDescription = null, modifier = Modifier.size(14.dp))
                                    Spacer(Modifier.width(4.dp))
                                    Text("Clone", fontSize = 11.sp)
                                }
                                IconButton(
                                    onClick = { pendingDeleteInstance = instance },
                                    modifier = Modifier.size(36.dp).testTag("instance_delete_${instance.id}")
                                ) {
                                    Icon(
                                        imageVector = Icons.Rounded.DeleteOutline,
                                        contentDescription = "Delete ${instance.name}",
                                        tint = MaterialTheme.colorScheme.error,
                                        modifier = Modifier.size(18.dp)
                                    )
                                }
                            }
                        }
                    }
                }
            }

            item(key = "builtin_distros_header") {
                Column(verticalArrangement = Arrangement.spacedBy(4.dp), modifier = Modifier.padding(top = 4.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = "Official HTTPS Distro Catalog",
                                style = MaterialTheme.typography.labelLarge,
                                fontWeight = FontWeight.Bold,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                            Text(
                                text = catalogStatusMessage
                                    ?: "Catalog updated: ${distroCatalog?.updatedAt?.ifBlank { "bundled" } ?: "bundled"}",
                                style = MaterialTheme.typography.bodySmall,
                                fontSize = 11.sp,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        OutlinedButton(
                            onClick = { showRefreshCatalogDialog = true },
                            enabled = !catalogRefreshing,
                            shape = RoundedCornerShape(8.dp),
                            contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp),
                            modifier = Modifier.testTag("refresh_distro_catalog_btn")
                        ) {
                            Icon(Icons.Rounded.Refresh, contentDescription = null, modifier = Modifier.size(14.dp))
                            Spacer(Modifier.width(4.dp))
                            Text(if (catalogRefreshing) "Refreshing…" else "Refresh Catalog", fontSize = 11.sp)
                        }
                    }
                }
            }

            items(LinuxDistro.entries, key = { it.id }) { distro ->
                val catalogEntry = distroCatalog?.distros?.firstOrNull { it.id == distro.id }
                val instance = installedByDistroId[distro.id]
                val isInstalled = instance != null &&
                    instance.status != LinuxInstanceStatus.NOT_INSTALLED.name &&
                    instance.status != LinuxInstanceStatus.ERROR.name &&
                    (instance.rootfsPath.contains("distros/${distro.id}") || instance.rootfsPath.contains("instances/"))
                val statusText = distroInstallStatus[distro.id]
                val progress = distroInstallProgress[distro.id]
                val isBusy = progress != null && progress > 0f && progress < 1f
                val accent = Color(distro.accentHex)

                Card(
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                    shape = RoundedCornerShape(12.dp)
                ) {
                    Column(modifier = Modifier.padding(14.dp)) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                modifier = Modifier.weight(1f)
                            ) {
                                Box(
                                    modifier = Modifier
                                        .size(38.dp)
                                        .clip(RoundedCornerShape(10.dp))
                                        .background(accent.copy(alpha = 0.22f))
                                        .border(1.dp, accent.copy(alpha = 0.6f), RoundedCornerShape(10.dp)),
                                    contentAlignment = Alignment.Center
                                ) {
                                    Icon(
                                        imageVector = Icons.Rounded.Terminal,
                                        contentDescription = null,
                                        tint = accent,
                                        modifier = Modifier.size(20.dp)
                                    )
                                }
                                Spacer(Modifier.width(10.dp))
                                Column {
                                    Text(
                                        text = distro.displayName,
                                        style = MaterialTheme.typography.titleSmall,
                                        fontWeight = FontWeight.Bold
                                    )
                                    Text(
                                        text = distro.releaseLabel,
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                            }

                            if (isInstalled) {
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    Icon(
                                        imageVector = Icons.Rounded.CheckCircle,
                                        contentDescription = "Installed",
                                        tint = Color(0xFF4CAF50),
                                        modifier = Modifier.size(16.dp)
                                    )
                                    Spacer(Modifier.width(4.dp))
                                    Text(
                                        text = "Ready",
                                        fontSize = 11.sp,
                                        color = Color(0xFF4CAF50),
                                        fontWeight = FontWeight.SemiBold
                                    )
                                }
                            }
                        }

                        Spacer(Modifier.height(8.dp))

                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            DistroMetaChip(label = "pkg: ${distro.packageManager}")
                            DistroMetaChip(label = "shell: ${distro.defaultShell}")
                            DistroMetaChip(label = "~${distro.approxSizeMb} MB")
                        }

                        if (!statusText.isNullOrBlank()) {
                            Spacer(Modifier.height(10.dp))
                            Text(
                                text = statusText,
                                fontFamily = MonoFontFamily,
                                fontSize = 11.sp,
                                color = if (statusText.startsWith("Failed", ignoreCase = true)) {
                                    MaterialTheme.colorScheme.error
                                } else {
                                    accent
                                }
                            )
                            if (progress != null && progress > 0f) {
                                Spacer(Modifier.height(5.dp))
                                LinearProgressIndicator(
                                    progress = { progress.coerceIn(0f, 1f) },
                                    color = accent,
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .height(6.dp)
                                        .clip(RoundedCornerShape(3.dp))
                                )
                            }
                        }

                        Spacer(Modifier.height(10.dp))

                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            if (isInstalled) {
                                Button(
                                    onClick = { onLaunchDistro(distro) },
                                    enabled = !isBusy,
                                    colors = ButtonDefaults.buttonColors(
                                        containerColor = Color(0xFF2E7D32),
                                        contentColor = Color.White
                                    ),
                                    shape = RoundedCornerShape(8.dp),
                                    contentPadding = PaddingValues(horizontal = 14.dp, vertical = 6.dp),
                                    modifier = Modifier.testTag("distro_launch_${distro.id}")
                                ) {
                                    Icon(
                                        imageVector = Icons.Rounded.PlayArrow,
                                        contentDescription = null,
                                        modifier = Modifier.size(16.dp)
                                    )
                                    Spacer(Modifier.width(4.dp))
                                    Text("Launch Shell", fontSize = 12.sp)
                                }
                                OutlinedButton(
                                    onClick = {
                                        val entry = catalogEntry ?: DistroCatalogEntry(
                                            id = distro.id,
                                            name = distro.displayName,
                                            version = distro.releaseLabel,
                                            url = distro.rootfsDownloadUrl,
                                            x86_64Url = distro.x86_64RootfsDownloadUrl,
                                            sha256 = distro.expectedSha256,
                                            sha256Url = "",
                                            sizeBytes = distro.approxSizeMb.toLong() * 1024L * 1024L,
                                            defaultShell = distro.defaultShell,
                                            defaultUser = distro.defaultUser,
                                            packageManager = distro.packageManager,
                                            compression = "gzip",
                                            isDefault = distro == LinuxDistro.UBUNTU_24_04,
                                            optional = false
                                        )
                                        newInstanceCatalogEntry = entry
                                    },
                                    enabled = !isBusy,
                                    shape = RoundedCornerShape(8.dp),
                                    contentPadding = PaddingValues(horizontal = 10.dp, vertical = 6.dp),
                                    modifier = Modifier.testTag("distro_new_instance_${distro.id}")
                                ) {
                                    Text("+ New Instance", fontSize = 11.sp)
                                }
                                if (instance != null) {
                                    IconButton(
                                        onClick = { pendingDeleteInstance = instance },
                                        enabled = !isBusy,
                                        modifier = Modifier.size(36.dp)
                                    ) {
                                        Icon(
                                            imageVector = Icons.Rounded.DeleteOutline,
                                            contentDescription = "Remove ${distro.displayName}",
                                            tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                            modifier = Modifier.size(18.dp)
                                        )
                                    }
                                }
                            } else {
                                Button(
                                    onClick = { onInstallDistro(distro) },
                                    enabled = !isBusy,
                                    colors = ButtonDefaults.buttonColors(
                                        containerColor = accent,
                                        contentColor = Color.White
                                    ),
                                    shape = RoundedCornerShape(8.dp),
                                    contentPadding = PaddingValues(horizontal = 14.dp, vertical = 6.dp),
                                    modifier = Modifier.testTag("distro_install_${distro.id}")
                                ) {
                                    Icon(
                                        imageVector = Icons.Rounded.CloudDownload,
                                        contentDescription = null,
                                        modifier = Modifier.size(16.dp)
                                    )
                                    Spacer(Modifier.width(6.dp))
                                    Text(
                                        text = if (isBusy) "Installing…" else "Download & Install",
                                        fontSize = 12.sp
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun DistroMetaChip(label: String) {
    Text(
        text = label,
        fontFamily = MonoFontFamily,
        fontSize = 10.sp,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        modifier = Modifier
            .clip(RoundedCornerShape(6.dp))
            .background(MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.6f))
            .padding(horizontal = 7.dp, vertical = 3.dp)
    )
}
