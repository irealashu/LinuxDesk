package com.example.ui.apps

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTransformGestures
import androidx.compose.foundation.horizontalScroll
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
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.Send
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Bolt
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.CloudDownload
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.ContentPaste
import androidx.compose.material.icons.rounded.Hub
import androidx.compose.material.icons.rounded.Keyboard
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Stop
import androidx.compose.material.icons.rounded.Terminal
import androidx.compose.material.icons.rounded.Tune
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.isCtrlPressed
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.data.local.LinuxInstanceEntity
import com.example.desktop.TerminalTabState
import com.example.domain.model.LinuxDistro
import com.example.domain.model.LinuxEngineCapabilities
import com.example.linux.LinuxFilesystem
import com.example.linux.parseAnsiToAnnotatedString
import com.example.service.GuardrailState
import com.example.service.LinuxServiceSnapshot
import com.example.service.MemoryPressureLevel
import com.example.ui.theme.MonoFontFamily
import com.example.ui.theme.TerminalBg
import com.example.ui.theme.TerminalBlue
import com.example.ui.theme.TerminalGreen
import com.example.ui.theme.TerminalHeaderBg
import com.example.ui.theme.TerminalRed
import com.example.ui.theme.TerminalText

private val TERMINAL_ANSI_STRIP_REGEX = Regex("\u001B\\[[0-9;]*m")

/**
 * Multi-tab Interactive Linux Terminal supporting:
 * - Live PRoot Rootless Linux Distro Containers (Alpine, Ubuntu, Debian, Kali, Arch, Fedora)
 * - Instant Bundled BusyBox (396 Linux applets) Host Shell
 * - Pinch-to-zoom font scaling, text selection, copy/paste, distro switcher,
 *   and collapsible Extra Keys bar (sticky CTRL / ALT, ESC, TAB, arrows, /, |, ~).
 */
@Composable
fun TerminalApp(
    tabs: List<TerminalTabState>,
    activeTabId: String,
    fontSizeSp: Int,
    showExtraKeys: Boolean,
    filesystem: LinuxFilesystem,
    linuxInstances: List<LinuxInstanceEntity> = emptyList(),
    capabilities: LinuxEngineCapabilities = LinuxEngineCapabilities(),
    distroInstallStatus: Map<String, String> = emptyMap(),
    serviceSnapshot: LinuxServiceSnapshot = LinuxServiceSnapshot(),
    guardrail: GuardrailState = GuardrailState(),
    extraKeysCsv: String = TerminalExtraKey.DEFAULT_CSV,
    onSelectTab: (String) -> Unit,
    onAddTab: () -> Unit,
    onCloseTab: (String) -> Unit,
    onSubmitCommand: (String, String) -> Unit,
    onInterrupt: (String) -> Unit,
    onClear: (String) -> Unit,
    onTabComplete: (String, String) -> String,
    onSendRawKey: (String, ByteArray) -> Unit = { _, _ -> },
    onLaunchDistro: (LinuxDistro) -> Unit = {},
    onInstallDistro: (LinuxDistro) -> Unit = {},
    onLaunchInstance: (LinuxInstanceEntity) -> Unit = {},
    onOpenSoftwareCenter: () -> Unit = {},
    onFontSizeChanged: (Int) -> Unit = {},
    onToggleExtraKeys: () -> Unit = {},
    onUpdateExtraKeysCsv: (String) -> Unit = {},
    onToggleWakeLock: () -> Unit = {},
    onToggleWifiLock: () -> Unit = {},
    modifier: Modifier = Modifier
) {
    val activeTab = tabs.firstOrNull { it.id == activeTabId } ?: tabs.firstOrNull() ?: return
    val clipboard = LocalClipboardManager.current

    var commandField by remember(activeTab.id) { mutableStateOf(TextFieldValue("")) }
    var historyCursor by remember(activeTab.id, activeTab.commandHistory.size) {
        mutableIntStateOf(activeTab.commandHistory.size)
    }
    var ctrlSticky by remember { mutableStateOf(false) }
    var altSticky by remember { mutableStateOf(false) }
    var showSnippetsMenu by remember { mutableStateOf(false) }
    var showDistroMenu by remember { mutableStateOf(false) }
    var showExtraKeysEditor by remember { mutableStateOf(false) }
    var liveFontSp by remember(fontSizeSp) { mutableFloatStateOf(fontSizeSp.toFloat()) }
    val configuredExtraKeys = remember(extraKeysCsv) { TerminalExtraKey.parseCsv(extraKeysCsv) }
    val listState = rememberLazyListState()

    val builtInDistroIds = remember { LinuxDistro.entries.map { it.id }.toSet() }
    val installedDistroIds = remember(linuxInstances) {
        linuxInstances
            .filter { it.rootfsPath.contains("distros/") || it.rootfsPath.contains("instances/") }
            .map { it.distroId }
            .toSet()
    }
    val customInstances = remember(linuxInstances) {
        linuxInstances.filter {
            it.distroId != "host-sandbox" &&
                (it.rootfsPath.contains("instances/") || (it.rootfsPath.contains("distros/") && it.distroId !in builtInDistroIds))
        }
    }

    if (showExtraKeysEditor) {
        ExtraKeysCustomizerDialog(
            currentKeys = configuredExtraKeys,
            onDismiss = { showExtraKeysEditor = false },
            onSave = { updated -> onUpdateExtraKeysCsv(TerminalExtraKey.toCsv(updated)) }
        )
    }

    val quickSnippets = remember(activeTab.isLiveContainer, activeTab.containerDistroId) {
        if (activeTab.isLiveContainer) {
            when (activeTab.containerDistroId) {
                LinuxDistro.ALPINE_3_20.id -> listOf(
                    "apk update && apk add python3 git bash nano curl" to "Install Python3, Git, Bash, Nano",
                    "cat /etc/os-release" to "Verify Alpine Linux OS",
                    "python3 --version" to "Check Python 3",
                    "ls -la /mnt/linuxdesk" to "View Shared Desktop Files",
                    "uname -a" to "Linux Kernel & Arch"
                )
                LinuxDistro.ARCH_LINUX.id -> listOf(
                    "pacman -Sy python git nano curl" to "Install Python, Git, Nano, Curl",
                    "cat /etc/os-release" to "Verify Arch Linux OS",
                    "ls -la /mnt/linuxdesk" to "View Shared Desktop Files",
                    "uname -a" to "Linux Kernel & Arch"
                )
                LinuxDistro.FEDORA_41.id -> listOf(
                    "dnf install -y python3 git nano curl" to "Install Python3, Git, Nano, Curl",
                    "cat /etc/os-release" to "Verify Fedora Linux OS",
                    "ls -la /mnt/linuxdesk" to "View Shared Desktop Files",
                    "uname -a" to "Linux Kernel & Arch"
                )
                else -> listOf(
                    "cat /etc/os-release" to "Verify Linux Distribution",
                    "uname -a" to "Linux Kernel & Arch",
                    "ls -la /mnt/linuxdesk" to "View Shared Desktop Files",
                    "apt update && apt install -y python3 git nano curl" to "Install Packages (Debian/Ubuntu/Kali)"
                )
            }
        } else {
            listOf(
                "distro pull opensuse/tumbleweed" to "Pull openSUSE Tumbleweed (OCI)",
                "distro install alpine" to "Install Full Alpine Linux (4 MB)",
                "distro install ubuntu" to "Install Full Ubuntu 26.04 LTS (30 MB)",
                "busybox --list | head -n 40" to "List 396 Built-in Linux Tools",
                "neofetch" to "System & Kernel Summary",
                "free -h" to "Memory Usage",
                "uname -a" to "Linux Kernel Info"
            )
        }
    }

    val isNearBottom by remember(listState) {
        derivedStateOf {
            val info = listState.layoutInfo
            val total = info.totalItemsCount
            if (total == 0) true
            else {
                val lastVisible = info.visibleItemsInfo.lastOrNull()?.index ?: 0
                lastVisible >= (total - 4).coerceAtLeast(0)
            }
        }
    }
    val lastLineId = activeTab.lines.lastOrNull()?.id

    LaunchedEffect(activeTab.id) {
        if (activeTab.lines.isNotEmpty()) {
            listState.scrollToItem(activeTab.lines.lastIndex)
        }
    }

    LaunchedEffect(activeTab.lines.size, lastLineId) {
        if (activeTab.lines.isNotEmpty() && isNearBottom) {
            listState.scrollToItem(activeTab.lines.lastIndex)
        }
    }

    fun setCommandText(text: String) {
        commandField = TextFieldValue(text, TextRange(text.length))
    }

    fun submitCurrent() {
        val cmd = commandField.text
        setCommandText("")
        ctrlSticky = false
        altSticky = false
        onSubmitCommand(activeTab.id, cmd)
    }

    fun navigateHistory(delta: Int) {
        val hist = activeTab.commandHistory
        if (hist.isEmpty()) return
        val nextIndex = (historyCursor + delta).coerceIn(0, hist.size)
        historyCursor = nextIndex
        setCommandText(if (nextIndex < hist.size) hist[nextIndex] else "")
    }

    fun moveCursor(delta: Int) {
        val pos = (commandField.selection.start + delta).coerceIn(0, commandField.text.length)
        commandField = commandField.copy(selection = TextRange(pos))
    }

    Column(
        modifier = modifier
            .fillMaxSize()
            .background(TerminalBg)
            .testTag("terminal_app")
    ) {
        // Multi-Tab Strip + Live Distro/PRoot Switcher + Quick Snippets + Copy/Paste + Extra Keys
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .height(48.dp)
                .background(TerminalHeaderBg)
                .padding(horizontal = 6.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            // Distro / PRoot Container Switcher Pill
            Box {
                Row(
                    modifier = Modifier
                        .clip(RoundedCornerShape(6.dp))
                        .background(
                            if (activeTab.isLiveContainer) Color(0xFF1B5E20).copy(alpha = 0.72f)
                            else Color(0xFF1F3A52).copy(alpha = 0.72f)
                        )
                        .border(
                            0.75.dp,
                            if (activeTab.isLiveContainer) Color(0xFF66BB6A) else Color(0xFF5FA8D3),
                            RoundedCornerShape(6.dp)
                        )
                        .clickable { showDistroMenu = true }
                        .padding(horizontal = 7.dp, vertical = 4.dp)
                        .testTag("terminal_distro_switcher"),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Terminal,
                        contentDescription = "Switch Linux Distro",
                        tint = Color.White,
                        modifier = Modifier.size(12.dp)
                    )
                    Text(
                        text = if (activeTab.isLiveContainer) "PRoot" else "Distros",
                        color = Color.White,
                        fontFamily = MonoFontFamily,
                        fontSize = 10.sp,
                        fontWeight = FontWeight.Bold
                    )
                }

                DropdownMenu(
                    expanded = showDistroMenu,
                    onDismissRequest = { showDistroMenu = false }
                ) {
                    if (customInstances.isNotEmpty()) {
                        customInstances.forEach { custom ->
                            DropdownMenuItem(
                                text = {
                                    Column {
                                        Text(
                                            text = "Launch ${custom.name}",
                                            fontSize = 12.sp,
                                            fontWeight = FontWeight.SemiBold
                                        )
                                        Text(
                                            text = "Custom PRoot Container",
                                            fontSize = 10.sp,
                                            color = Color.Gray
                                        )
                                    }
                                },
                                leadingIcon = {
                                    Icon(
                                        imageVector = Icons.Rounded.PlayArrow,
                                        contentDescription = null,
                                        tint = Color(0xFF4CAF50),
                                        modifier = Modifier.size(18.dp)
                                    )
                                },
                                onClick = {
                                    showDistroMenu = false
                                    onLaunchInstance(custom)
                                }
                            )
                        }
                        HorizontalDivider()
                    }
                    LinuxDistro.entries.forEach { distro ->
                        val installed = distro.id in installedDistroIds
                        DropdownMenuItem(
                            text = {
                                Column {
                                    Text(
                                        text = if (installed) "Launch ${distro.displayName}" else "Install & Boot ${distro.displayName}",
                                        fontSize = 12.sp,
                                        fontWeight = FontWeight.SemiBold
                                    )
                                    Text(
                                        text = if (installed) "PRoot Rootless • ${distro.packageManager}" else "~${distro.approxSizeMb} MB • ${distro.packageManager} (auto-boots)",
                                        fontSize = 10.sp,
                                        color = Color.Gray
                                    )
                                }
                            },
                            leadingIcon = {
                                Icon(
                                    imageVector = if (installed) Icons.Rounded.PlayArrow else Icons.Rounded.CloudDownload,
                                    contentDescription = null,
                                    tint = if (installed) Color(0xFF4CAF50) else Color(distro.accentHex),
                                    modifier = Modifier.size(18.dp)
                                )
                            },
                            onClick = {
                                showDistroMenu = false
                                if (installed) onLaunchDistro(distro) else onInstallDistro(distro)
                            }
                        )
                    }
                    HorizontalDivider()
                    DropdownMenuItem(
                        text = { Text("Install Any Linux (OCI / URL / File)…", fontSize = 12.sp, fontWeight = FontWeight.SemiBold) },
                        leadingIcon = {
                            Icon(
                                imageVector = Icons.Rounded.Hub,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.primary,
                                modifier = Modifier.size(16.dp)
                            )
                        },
                        onClick = {
                            showDistroMenu = false
                            onOpenSoftwareCenter()
                        }
                    )
                    DropdownMenuItem(
                        text = { Text("New BusyBox Tab (${capabilities.busyboxAppletCount.coerceAtLeast(396)} cmds)", fontSize = 12.sp) },
                        leadingIcon = { Icon(Icons.Rounded.Add, contentDescription = null, modifier = Modifier.size(16.dp)) },
                        onClick = {
                            showDistroMenu = false
                            onAddTab()
                        }
                    )
                }
            }

            Spacer(Modifier.width(6.dp))

            Row(
                modifier = Modifier
                    .weight(1f)
                    .horizontalScroll(rememberScrollState()),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                tabs.forEach { tab ->
                    val selected = tab.id == activeTab.id
                    Row(
                        modifier = Modifier
                            .clip(RoundedCornerShape(topStart = 7.dp, topEnd = 7.dp))
                            .background(if (selected) TerminalBg else Color.White.copy(alpha = 0.06f))
                            .clickable { onSelectTab(tab.id) }
                            .padding(horizontal = 8.dp, vertical = 5.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        if (tab.isLiveContainer) {
                            Box(
                                modifier = Modifier
                                    .size(6.dp)
                                    .clip(RoundedCornerShape(3.dp))
                                    .background(Color(0xFF66BB6A))
                            )
                            Spacer(Modifier.width(5.dp))
                        }
                        Text(
                            text = tab.title.removePrefix("ubuntu@linuxdesk: "),
                            color = if (selected) Color.White else Color.White.copy(alpha = 0.65f),
                            fontSize = 11.sp,
                            fontFamily = MonoFontFamily,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        if (tabs.size > 1) {
                            Spacer(Modifier.width(6.dp))
                            Icon(
                                imageVector = Icons.Rounded.Close,
                                contentDescription = "Close Tab",
                                tint = Color.White.copy(alpha = 0.6f),
                                modifier = Modifier
                                    .size(13.dp)
                                    .clickable { onCloseTab(tab.id) }
                            )
                        }
                    }
                }
                Box(
                    modifier = Modifier
                        .minimumInteractiveComponentSize()
                        .size(28.dp)
                        .clip(RoundedCornerShape(6.dp))
                        .clickable(onClick = onAddTab)
                        .testTag("terminal_add_tab"),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Add,
                        contentDescription = "New Terminal Tab",
                        tint = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.size(16.dp)
                    )
                }
            }

            // Quick Snippets Dropdown
            Box {
                IconButton(
                    onClick = { showSnippetsMenu = true },
                    modifier = Modifier.testTag("terminal_snippets_btn")
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Bolt,
                        contentDescription = "Quick Linux Commands",
                        tint = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.size(18.dp)
                    )
                }
                DropdownMenu(
                    expanded = showSnippetsMenu,
                    onDismissRequest = { showSnippetsMenu = false }
                ) {
                    quickSnippets.forEach { (cmd, desc) ->
                        DropdownMenuItem(
                            text = {
                                Column {
                                    Text(cmd, fontFamily = MonoFontFamily, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
                                    Text(desc, fontSize = 10.sp, color = Color.Gray)
                                }
                            },
                            onClick = {
                                showSnippetsMenu = false
                                onSubmitCommand(activeTab.id, cmd)
                            }
                        )
                    }
                }
            }

            // Paste into command input
            IconButton(
                onClick = {
                    val clip = clipboard.getText()?.text
                    if (!clip.isNullOrEmpty()) {
                        setCommandText(commandField.text + clip.replace("\n", " "))
                    }
                }
            ) {
                Icon(
                    imageVector = Icons.Rounded.ContentPaste,
                    contentDescription = "Paste Clipboard",
                    tint = Color.White.copy(alpha = 0.72f),
                    modifier = Modifier.size(17.dp)
                )
            }

            // Copy buffer
            IconButton(
                onClick = {
                    val plainText = activeTab.lines.takeLast(80).joinToString("\n") {
                        it.rawAnsi.replace(TERMINAL_ANSI_STRIP_REGEX, "")
                    }
                    clipboard.setText(AnnotatedString(plainText))
                }
            ) {
                Icon(
                    imageVector = Icons.Rounded.ContentCopy,
                    contentDescription = "Copy Terminal Output",
                    tint = Color.White.copy(alpha = 0.72f),
                    modifier = Modifier.size(17.dp)
                )
            }

            // Toggle Extra Keys Bar
            IconButton(
                onClick = onToggleExtraKeys
            ) {
                Icon(
                    imageVector = Icons.Rounded.Keyboard,
                    contentDescription = "Toggle Extra Keys Bar",
                    tint = if (showExtraKeys) MaterialTheme.colorScheme.primary else Color.White.copy(alpha = 0.55f),
                    modifier = Modifier.size(18.dp)
                )
            }
        }

        // Live RAM / Swap, Thermal / Memory Guardrail & Session Service Wake/Wi-Fi Lock Status Bar
        val showGuardrailPills = guardrail.thermalLevel.isWarning || guardrail.memoryPressure != MemoryPressureLevel.NORMAL
        if (serviceSnapshot.isRunning || serviceSnapshot.memorySwap.ramTotalMb > 0L || showGuardrailPills) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(Color(0xFF0C141E))
                    .horizontalScroll(rememberScrollState())
                    .padding(horizontal = 8.dp, vertical = 3.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                if (serviceSnapshot.memorySwap.ramTotalMb > 0L) {
                    Text(
                        text = serviceSnapshot.memorySwap.compactSummary(),
                        color = if (serviceSnapshot.memorySwap.lowMemory) Color(0xFFFFB74D) else Color(0xFFB0BEC5),
                        fontFamily = MonoFontFamily,
                        fontSize = 10.sp
                    )
                }
                if (guardrail.thermalLevel.isWarning) {
                    val thermColor = if (guardrail.thermalLevel.isSevereOrHigher) Color(0xFFEF5350) else Color(0xFFFFB74D)
                    Text(
                        text = guardrail.thermalLevel.badge,
                        color = thermColor,
                        fontFamily = MonoFontFamily,
                        fontSize = 10.sp,
                        fontWeight = FontWeight.Bold,
                        modifier = Modifier
                            .clip(RoundedCornerShape(4.dp))
                            .background(thermColor.copy(alpha = 0.16f))
                            .padding(horizontal = 5.dp, vertical = 1.dp)
                            .testTag("terminal_thermal_pill")
                    )
                }
                if (guardrail.memoryPressure != MemoryPressureLevel.NORMAL) {
                    val memColor = if (guardrail.memoryPressure == MemoryPressureLevel.CRITICAL) Color(0xFFEF5350) else Color(0xFFFFB74D)
                    Text(
                        text = guardrail.memoryPressure.badge,
                        color = memColor,
                        fontFamily = MonoFontFamily,
                        fontSize = 10.sp,
                        fontWeight = FontWeight.Bold,
                        modifier = Modifier
                            .clip(RoundedCornerShape(4.dp))
                            .background(memColor.copy(alpha = 0.16f))
                            .padding(horizontal = 5.dp, vertical = 1.dp)
                            .testTag("terminal_mem_pressure_pill")
                    )
                }
                if (serviceSnapshot.isRunning) {
                    Text(
                        text = "Sessions: ${serviceSnapshot.activeSessionCount}",
                        color = Color(0xFF81C784),
                        fontFamily = MonoFontFamily,
                        fontSize = 10.sp
                    )
                    Text(
                        text = if (serviceSnapshot.wakeLockHeld) "WAKE:ON" else "WAKE:OFF",
                        color = if (serviceSnapshot.wakeLockHeld) Color(0xFF4CAF50) else Color(0xFF90A4AE),
                        fontFamily = MonoFontFamily,
                        fontSize = 10.sp,
                        fontWeight = FontWeight.SemiBold,
                        modifier = Modifier
                            .clip(RoundedCornerShape(4.dp))
                            .background(Color.White.copy(alpha = 0.08f))
                            .clickable(onClick = onToggleWakeLock)
                            .padding(horizontal = 5.dp, vertical = 1.dp)
                            .testTag("terminal_wakelock_pill")
                    )
                    Text(
                        text = if (serviceSnapshot.wifiLockHeld) "WIFI:ON" else "WIFI:OFF",
                        color = if (serviceSnapshot.wifiLockHeld) Color(0xFF64B5F6) else Color(0xFF90A4AE),
                        fontFamily = MonoFontFamily,
                        fontSize = 10.sp,
                        fontWeight = FontWeight.SemiBold,
                        modifier = Modifier
                            .clip(RoundedCornerShape(4.dp))
                            .background(Color.White.copy(alpha = 0.08f))
                            .clickable(onClick = onToggleWifiLock)
                            .padding(horizontal = 5.dp, vertical = 1.dp)
                            .testTag("terminal_wifilock_pill")
                    )
                }
            }
        }

        // Live download/extraction status strip if a distro is currently installing
        val activeInstall = distroInstallStatus.entries.firstOrNull { (_, msg) ->
            msg.startsWith("Downloading") || msg.startsWith("Extracting") || msg.startsWith("Verifying") || msg.startsWith("Configuring") || msg.startsWith("Cloning")
        }
        if (activeInstall != null) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(Color(0xFF132436))
                    .padding(horizontal = 10.dp, vertical = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Text(
                    text = "${activeInstall.key}: ${activeInstall.value}",
                    color = Color(0xFF90CAF9),
                    fontFamily = MonoFontFamily,
                    fontSize = 11.sp
                )
            }
        }

        // Scrollable ANSI/Truecolor Terminal Output with Pinch-to-Zoom & Text Selection
        Box(
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth()
                .pointerInput(Unit) {
                    detectTransformGestures { _, _, zoom, _ ->
                        if (zoom != 1f) {
                            val updated = (liveFontSp * zoom).coerceIn(10f, 22f)
                            liveFontSp = updated
                            onFontSizeChanged(updated.toInt())
                        }
                    }
                }
        ) {
            SelectionContainer(modifier = Modifier.fillMaxSize()) {
                LazyColumn(
                    state = listState,
                    contentPadding = PaddingValues(horizontal = 10.dp, vertical = 8.dp),
                    verticalArrangement = Arrangement.spacedBy(2.dp),
                    modifier = Modifier.fillMaxSize()
                ) {
                    items(activeTab.lines, key = { it.id }) { line ->
                        val styled = remember(line.id, line.rawAnsi) {
                            parseAnsiToAnnotatedString(line.rawAnsi)
                        }
                        Text(
                            text = styled,
                            fontFamily = MonoFontFamily,
                            fontSize = liveFontSp.sp,
                            lineHeight = (liveFontSp + 5f).sp
                        )
                    }
                }
            }
        }

        // Interactive Prompt Input Line (Direct Android Soft & Hardware Keyboard Support)
        val promptPath = if (activeTab.isLiveContainer) activeTab.workingDir else filesystem.displayPromptPath(activeTab.workingDir)
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .background(if (activeTab.isLiveContainer) Color(0xFF0E1B24) else Color(0xFF25071C))
                .padding(horizontal = 10.dp, vertical = 7.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = if (activeTab.isLiveContainer) activeTab.promptLabel else "ubuntu",
                color = TerminalGreen,
                fontFamily = MonoFontFamily,
                fontSize = liveFontSp.sp,
                fontWeight = FontWeight.Bold
            )
            if (!activeTab.isLiveContainer) {
                Text(text = ":", color = TerminalText, fontFamily = MonoFontFamily, fontSize = liveFontSp.sp)
                Text(
                    text = promptPath,
                    color = TerminalBlue,
                    fontFamily = MonoFontFamily,
                    fontSize = liveFontSp.sp,
                    fontWeight = FontWeight.Bold
                )
            }
            Text(
                text = if (activeTab.isLiveContainer) "# " else "$ ",
                color = TerminalText,
                fontFamily = MonoFontFamily,
                fontSize = liveFontSp.sp
            )

            BasicTextField(
                value = commandField,
                onValueChange = { incoming ->
                    val insertedChar: Char? = if (incoming.text.length > commandField.text.length) {
                        val cursorPos = incoming.selection.start.coerceIn(1, incoming.text.length)
                        incoming.text.getOrNull(cursorPos - 1) ?: incoming.text.lastOrNull()
                    } else null

                    if (ctrlSticky && insertedChar != null) {
                        val added = insertedChar.lowercaseChar()
                        ctrlSticky = false
                        when (added) {
                            'c' -> {
                                onInterrupt(activeTab.id)
                                setCommandText("")
                            }
                            'l' -> {
                                onClear(activeTab.id)
                                setCommandText("")
                            }
                            'd' -> {
                                if (activeTab.isLiveContainer) {
                                    onSendRawKey(activeTab.id, byteArrayOf(0x04))
                                } else {
                                    onCloseTab(activeTab.id)
                                }
                                setCommandText("")
                            }
                            'u' -> setCommandText("")
                            else -> {
                                if (activeTab.isLiveContainer && added in 'a'..'z') {
                                    val ctrlByte = (added.code - 'a'.code + 1).toByte()
                                    onSendRawKey(activeTab.id, byteArrayOf(ctrlByte))
                                } else {
                                    commandField = incoming
                                }
                            }
                        }
                    } else if (altSticky && insertedChar != null) {
                        val added = insertedChar
                        altSticky = false
                        if (activeTab.isLiveContainer) {
                            onSendRawKey(activeTab.id, byteArrayOf(0x1B, added.code.toByte()))
                        } else {
                            commandField = incoming
                        }
                    } else {
                        commandField = incoming
                    }
                },
                singleLine = true,
                textStyle = TextStyle(
                    color = TerminalText,
                    fontFamily = MonoFontFamily,
                    fontSize = liveFontSp.sp
                ),
                cursorBrush = SolidColor(MaterialTheme.colorScheme.primary),
                keyboardOptions = KeyboardOptions(
                    keyboardType = KeyboardType.Ascii,
                    autoCorrectEnabled = false,
                    imeAction = ImeAction.Send
                ),
                keyboardActions = KeyboardActions(
                    onSend = { submitCurrent() },
                    onDone = { submitCurrent() }
                ),
                modifier = Modifier
                    .weight(1f)
                    .onPreviewKeyEvent { event ->
                        if (event.type != KeyEventType.KeyDown) return@onPreviewKeyEvent false
                        when {
                            event.key == Key.Enter || event.key == Key.NumPadEnter -> {
                                submitCurrent()
                                true
                            }
                            event.key == Key.DirectionUp -> {
                                if (activeTab.isLiveContainer && commandField.text.isEmpty()) {
                                    onSendRawKey(activeTab.id, "\u001B[A".toByteArray())
                                } else {
                                    navigateHistory(-1)
                                }
                                true
                            }
                            event.key == Key.DirectionDown -> {
                                if (activeTab.isLiveContainer && commandField.text.isEmpty()) {
                                    onSendRawKey(activeTab.id, "\u001B[B".toByteArray())
                                } else {
                                    navigateHistory(1)
                                }
                                true
                            }
                            event.key == Key.DirectionLeft && activeTab.isLiveContainer && commandField.text.isEmpty() -> {
                                onSendRawKey(activeTab.id, "\u001B[D".toByteArray())
                                true
                            }
                            event.key == Key.DirectionRight && activeTab.isLiveContainer && commandField.text.isEmpty() -> {
                                onSendRawKey(activeTab.id, "\u001B[C".toByteArray())
                                true
                            }
                            event.key == Key.Escape && activeTab.isLiveContainer -> {
                                onSendRawKey(activeTab.id, byteArrayOf(0x1B))
                                true
                            }
                            event.key == Key.Tab -> {
                                if (activeTab.isLiveContainer) {
                                    if (commandField.text.isNotEmpty()) {
                                        onSendRawKey(activeTab.id, (commandField.text + "\t").toByteArray(Charsets.UTF_8))
                                        setCommandText("")
                                    } else {
                                        onSendRawKey(activeTab.id, byteArrayOf(0x09))
                                    }
                                } else {
                                    setCommandText(onTabComplete(activeTab.id, commandField.text))
                                }
                                true
                            }
                            event.isCtrlPressed && event.key == Key.C -> {
                                onInterrupt(activeTab.id)
                                setCommandText("")
                                true
                            }
                            event.isCtrlPressed && event.key == Key.L -> {
                                onClear(activeTab.id)
                                true
                            }
                            event.isCtrlPressed && event.key == Key.D -> {
                                if (activeTab.isLiveContainer) {
                                    onSendRawKey(activeTab.id, byteArrayOf(0x04))
                                } else {
                                    onCloseTab(activeTab.id)
                                }
                                true
                            }
                            else -> false
                        }
                    }
                    .testTag("terminal_command_input")
            )

            if (activeTab.isRunning) {
                IconButton(
                    onClick = { onInterrupt(activeTab.id) },
                    modifier = Modifier.testTag("terminal_interrupt_btn")
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Stop,
                        contentDescription = "Interrupt Ctrl+C",
                        tint = TerminalRed,
                        modifier = Modifier.size(18.dp)
                    )
                }
            } else {
                IconButton(
                    onClick = { submitCurrent() },
                    modifier = Modifier.testTag("terminal_send_btn")
                ) {
                    Icon(
                        imageVector = Icons.AutoMirrored.Rounded.Send,
                        contentDescription = "Execute Command",
                        tint = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.size(18.dp)
                    )
                }
            }
        }

        // Customizable Collapsible Extra Keys Bar (persisted in DataStore)
        if (showExtraKeys) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(Color(0xFF101822))
                    .horizontalScroll(rememberScrollState())
                    .padding(horizontal = 6.dp, vertical = 5.dp),
                horizontalArrangement = Arrangement.spacedBy(5.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                configuredExtraKeys.forEach { extraKey ->
                    val isAccent = when (extraKey) {
                        TerminalExtraKey.CTRL -> ctrlSticky
                        TerminalExtraKey.ALT -> altSticky
                        TerminalExtraKey.TAB -> true
                        else -> false
                    }
                    ExtraKeyChip(
                        label = extraKey.label,
                        accent = isAccent,
                        danger = extraKey.isDanger
                    ) {
                        when (extraKey) {
                            TerminalExtraKey.CTRL -> ctrlSticky = !ctrlSticky
                            TerminalExtraKey.ALT -> altSticky = !altSticky
                            TerminalExtraKey.ESC -> {
                                ctrlSticky = false
                                altSticky = false
                                if (activeTab.isLiveContainer) {
                                    onSendRawKey(activeTab.id, byteArrayOf(0x1B))
                                }
                            }
                            TerminalExtraKey.TAB -> {
                                if (activeTab.isLiveContainer) {
                                    if (commandField.text.isNotEmpty()) {
                                        onSendRawKey(activeTab.id, (commandField.text + "\t").toByteArray(Charsets.UTF_8))
                                        setCommandText("")
                                    } else {
                                        onSendRawKey(activeTab.id, byteArrayOf(0x09))
                                    }
                                } else {
                                    setCommandText(onTabComplete(activeTab.id, commandField.text))
                                }
                            }
                            TerminalExtraKey.UP -> {
                                if (activeTab.isLiveContainer && commandField.text.isEmpty()) {
                                    onSendRawKey(activeTab.id, "\u001B[A".toByteArray())
                                } else {
                                    navigateHistory(-1)
                                }
                            }
                            TerminalExtraKey.DOWN -> {
                                if (activeTab.isLiveContainer && commandField.text.isEmpty()) {
                                    onSendRawKey(activeTab.id, "\u001B[B".toByteArray())
                                } else {
                                    navigateHistory(1)
                                }
                            }
                            TerminalExtraKey.LEFT -> {
                                if (activeTab.isLiveContainer && commandField.text.isEmpty()) {
                                    onSendRawKey(activeTab.id, "\u001B[D".toByteArray())
                                } else {
                                    moveCursor(-1)
                                }
                            }
                            TerminalExtraKey.RIGHT -> {
                                if (activeTab.isLiveContainer && commandField.text.isEmpty()) {
                                    onSendRawKey(activeTab.id, "\u001B[C".toByteArray())
                                } else {
                                    moveCursor(1)
                                }
                            }
                            TerminalExtraKey.HOME -> {
                                if (activeTab.isLiveContainer && commandField.text.isEmpty()) {
                                    onSendRawKey(activeTab.id, "\u001B[H".toByteArray())
                                } else {
                                    commandField = commandField.copy(selection = TextRange(0))
                                }
                            }
                            TerminalExtraKey.END -> {
                                if (activeTab.isLiveContainer && commandField.text.isEmpty()) {
                                    onSendRawKey(activeTab.id, "\u001B[F".toByteArray())
                                } else {
                                    commandField = commandField.copy(selection = TextRange(commandField.text.length))
                                }
                            }
                            TerminalExtraKey.PGUP -> {
                                if (activeTab.isLiveContainer) {
                                    onSendRawKey(activeTab.id, "\u001B[5~".toByteArray())
                                }
                            }
                            TerminalExtraKey.PGDN -> {
                                if (activeTab.isLiveContainer) {
                                    onSendRawKey(activeTab.id, "\u001B[6~".toByteArray())
                                }
                            }
                            TerminalExtraKey.SLASH -> setCommandText(commandField.text + "/")
                            TerminalExtraKey.PIPE -> setCommandText(commandField.text + " | ")
                            TerminalExtraKey.TILDE -> setCommandText(commandField.text + "~/")
                            TerminalExtraKey.DASH -> setCommandText(commandField.text + "-")
                            TerminalExtraKey.CTRL_C -> {
                                onInterrupt(activeTab.id)
                                setCommandText("")
                            }
                            TerminalExtraKey.CLEAR -> onClear(activeTab.id)
                        }
                    }
                }
                Box(
                    modifier = Modifier
                        .clip(RoundedCornerShape(6.dp))
                        .background(MaterialTheme.colorScheme.primary.copy(alpha = 0.20f))
                        .clickable { showExtraKeysEditor = true }
                        .padding(horizontal = 8.dp, vertical = 6.dp)
                        .testTag("terminal_customize_extra_keys_btn"),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Tune,
                        contentDescription = "Customize Extra Keys",
                        tint = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.size(14.dp)
                    )
                }
            }
        }
    }
}

@Composable
private fun ExtraKeyChip(
    label: String,
    accent: Boolean = false,
    danger: Boolean = false,
    onClick: () -> Unit
) {
    val bg = when {
        danger -> TerminalRed.copy(alpha = 0.24f)
        accent -> MaterialTheme.colorScheme.primary.copy(alpha = 0.34f)
        else -> Color.White.copy(alpha = 0.10f)
    }
    val fg = when {
        danger -> Color(0xFFFF8A80)
        accent -> Color(0xFFFFD8C8)
        else -> Color.White
    }
    Box(
        modifier = Modifier
            .clip(RoundedCornerShape(6.dp))
            .background(bg)
            .clickable(onClick = onClick)
            .padding(horizontal = 10.dp, vertical = 6.dp),
        contentAlignment = Alignment.Center
    ) {
        Text(
            text = label,
            color = fg,
            fontFamily = MonoFontFamily,
            fontSize = 11.sp,
            fontWeight = FontWeight.SemiBold
        )
    }
}
