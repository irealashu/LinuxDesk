package com.example.ui.apps

import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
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
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.NoteAdd
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Code
import androidx.compose.material.icons.rounded.Description
import androidx.compose.material.icons.rounded.FindReplace
import androidx.compose.material.icons.rounded.Folder
import androidx.compose.material.icons.rounded.FolderOpen
import androidx.compose.material.icons.rounded.PhoneAndroid
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Save
import androidx.compose.material.icons.rounded.Visibility
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.desktop.EditorTabState
import com.example.linux.LinuxFilesystem
import com.example.linux.formatBytes
import com.example.ui.theme.MonoFontFamily

/**
 * Clean Multi-Tab Linux Code & Markdown Editor:
 * - Starts completely empty (no pre-filled welcome file) with New File + Linux & Android file pickers
 * - Multi-tab buffer strip with dirty indicators and close buttons
 * - Live syntax highlighting (Shell, Python, Markdown, JSON, C/Kotlin/JS)
 * - Built-in Linux Filesystem Picker + zero-permission Android SAF Document Picker
 * - Collapsible Find & Replace bar, live Markdown Preview, and one-tap Run in Terminal.
 */
@Composable
fun CodeEditorApp(
    tabs: List<EditorTabState>,
    activeTabId: String,
    isDarkTheme: Boolean,
    filesystem: LinuxFilesystem,
    onSelectTab: (String) -> Unit,
    onCloseTab: (String) -> Unit,
    onContentChange: (String) -> Unit,
    onSave: (String) -> Unit,
    onRunScript: (String) -> Unit,
    onCreateNewFile: (String) -> Unit,
    onOpenLinuxFile: (String) -> Unit,
    onOpenAndroidUri: (Uri) -> Unit,
    modifier: Modifier = Modifier
) {
    val activeTab = tabs.firstOrNull { it.id == activeTabId } ?: tabs.firstOrNull()

    var showNewDialog by remember { mutableStateOf(false) }
    var newFileDir by remember { mutableStateOf(LinuxFilesystem.PROJECTS_VIRTUAL) }
    var newFileName by remember { mutableStateOf("") }
    var showLinuxPicker by remember { mutableStateOf(false) }
    var showOpenMenu by remember { mutableStateOf(false) }
    var showFindReplace by remember { mutableStateOf(false) }
    var findQuery by remember { mutableStateOf("") }
    var replaceQuery by remember { mutableStateOf("") }
    var markdownPreview by remember(activeTab?.id) { mutableStateOf(false) }

    val androidFilePicker = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument()
    ) { uri ->
        if (uri != null) {
            onOpenAndroidUri(uri)
        }
    }

    Column(
        modifier = modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background)
            .testTag("code_editor_app")
    ) {
        if (activeTab == null) {
            // Clean Empty Workspace — no pre-filled file
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(24.dp)
                    .testTag("editor_empty_state"),
                contentAlignment = Alignment.Center
            ) {
                Column(
                    modifier = Modifier.widthIn(max = 360.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    Box(
                        modifier = Modifier
                            .size(56.dp)
                            .clip(RoundedCornerShape(16.dp))
                            .background(MaterialTheme.colorScheme.primary.copy(alpha = 0.14f))
                            .border(1.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.35f), RoundedCornerShape(16.dp)),
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Code,
                            contentDescription = "Code Editor",
                            tint = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.size(28.dp)
                        )
                    }

                    Text(
                        text = "Code Editor",
                        style = MaterialTheme.typography.titleLarge,
                        fontWeight = FontWeight.SemiBold,
                        color = MaterialTheme.colorScheme.onBackground
                    )

                    Text(
                        text = "Start a blank file or open an existing file from your Linux filesystem or Android storage.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        textAlign = TextAlign.Center
                    )

                    Spacer(Modifier.height(6.dp))

                    Button(
                        onClick = {
                            newFileName = ""
                            showNewDialog = true
                        },
                        colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.primary),
                        shape = RoundedCornerShape(12.dp),
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(48.dp)
                            .testTag("editor_empty_new_file_btn")
                    ) {
                        Icon(Icons.AutoMirrored.Rounded.NoteAdd, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(8.dp))
                        Text("Create New File", fontWeight = FontWeight.SemiBold)
                    }

                    OutlinedButton(
                        onClick = { showLinuxPicker = true },
                        shape = RoundedCornerShape(12.dp),
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(48.dp)
                            .testTag("editor_empty_open_linux_btn")
                    ) {
                        Icon(Icons.Rounded.FolderOpen, contentDescription = null, tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(8.dp))
                        Text("Open from Linux Filesystem")
                    }

                    OutlinedButton(
                        onClick = { androidFilePicker.launch(arrayOf("*/*")) },
                        shape = RoundedCornerShape(12.dp),
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(48.dp)
                            .testTag("editor_empty_open_android_btn")
                    ) {
                        Icon(Icons.Rounded.PhoneAndroid, contentDescription = null, tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(8.dp))
                        Text("Open from Android Storage")
                    }
                }
            }
        } else {
            val filePath = activeTab.filePath
            val content = activeTab.content
            val isDirty = activeTab.isDirty
            val language = remember(filePath) { CodeLanguage.fromPath(filePath) }
            val visualTransformation = remember(language, isDarkTheme) {
                CodeSyntaxVisualTransformation(language, isDarkTheme)
            }
            val lineCount = remember(content) { content.count { it == '\n' } + 1 }
            val isRunnable = language == CodeLanguage.SHELL || language == CodeLanguage.PYTHON
            val isMarkdown = language == CodeLanguage.MARKDOWN
            val matchCount = remember(content, findQuery) {
                if (findQuery.isEmpty()) 0
                else Regex(Regex.escape(findQuery), RegexOption.IGNORE_CASE).findAll(content).count()
            }

            // Multi-Tab Document Strip
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.55f))
                    .horizontalScroll(rememberScrollState())
                    .padding(horizontal = 6.dp, vertical = 4.dp),
                horizontalArrangement = Arrangement.spacedBy(4.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                tabs.forEach { tab ->
                    val selected = tab.id == activeTab.id
                    val fileName = tab.filePath.substringAfterLast('/').ifBlank { "untitled.txt" }
                    Row(
                        modifier = Modifier
                            .clip(RoundedCornerShape(8.dp))
                            .background(if (selected) MaterialTheme.colorScheme.surface else Color.Transparent)
                            .clickable { onSelectTab(tab.id) }
                            .padding(horizontal = 10.dp, vertical = 5.dp)
                            .testTag("editor_tab_${tab.id}"),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = fileName + if (tab.isDirty) " •" else "",
                            fontSize = 12.sp,
                            fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
                            color = if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        Spacer(Modifier.width(6.dp))
                        Icon(
                            imageVector = Icons.Rounded.Close,
                            contentDescription = "Close $fileName",
                            tint = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier
                                .size(14.dp)
                                .clickable { onCloseTab(tab.id) }
                        )
                    }
                }
            }

            // Editor Action Toolbar
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(MaterialTheme.colorScheme.surface)
                    .padding(horizontal = 10.dp, vertical = 5.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Text(
                    text = filePath.ifBlank { "~/Documents/untitled.txt" },
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f)
                )

                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(2.dp)
                ) {
                    IconButton(
                        onClick = { showFindReplace = !showFindReplace },
                        modifier = Modifier.size(34.dp).testTag("editor_find_btn")
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.FindReplace,
                            contentDescription = "Find and Replace",
                            tint = if (showFindReplace) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface,
                            modifier = Modifier.size(19.dp)
                        )
                    }

                    if (isMarkdown) {
                        IconButton(
                            onClick = { markdownPreview = !markdownPreview },
                            modifier = Modifier.size(34.dp).testTag("editor_md_preview_btn")
                        ) {
                            Icon(
                                imageVector = if (markdownPreview) Icons.Rounded.Code else Icons.Rounded.Visibility,
                                contentDescription = if (markdownPreview) "Edit Source" else "Preview Markdown",
                                tint = if (markdownPreview) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface,
                                modifier = Modifier.size(19.dp)
                            )
                        }
                    }

                    // Open File Menu (Linux Filesystem or Android Storage)
                    Box {
                        IconButton(
                            onClick = { showOpenMenu = true },
                            modifier = Modifier.size(34.dp).testTag("editor_open_file_btn")
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.FolderOpen,
                                contentDescription = "Open File",
                                modifier = Modifier.size(19.dp)
                            )
                        }
                        DropdownMenu(
                            expanded = showOpenMenu,
                            onDismissRequest = { showOpenMenu = false }
                        ) {
                            DropdownMenuItem(
                                text = { Text("Open from Linux Filesystem") },
                                leadingIcon = { Icon(Icons.Rounded.Folder, contentDescription = null, tint = MaterialTheme.colorScheme.primary) },
                                onClick = {
                                    showOpenMenu = false
                                    showLinuxPicker = true
                                }
                            )
                            DropdownMenuItem(
                                text = { Text("Open from Android Storage") },
                                leadingIcon = { Icon(Icons.Rounded.PhoneAndroid, contentDescription = null, tint = MaterialTheme.colorScheme.primary) },
                                onClick = {
                                    showOpenMenu = false
                                    androidFilePicker.launch(arrayOf("*/*"))
                                }
                            )
                        }
                    }

                    IconButton(
                        onClick = {
                            newFileName = ""
                            showNewDialog = true
                        },
                        modifier = Modifier.size(34.dp).testTag("editor_new_file_btn")
                    ) {
                        Icon(Icons.AutoMirrored.Rounded.NoteAdd, contentDescription = "New File", modifier = Modifier.size(19.dp))
                    }

                    IconButton(
                        onClick = { onSave(filePath) },
                        modifier = Modifier.size(34.dp).testTag("editor_save_btn")
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Save,
                            contentDescription = "Save File",
                            tint = if (isDirty) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface,
                            modifier = Modifier.size(19.dp)
                        )
                    }

                    if (isRunnable) {
                        Button(
                            onClick = { onRunScript(filePath) },
                            colors = ButtonDefaults.buttonColors(
                                containerColor = Color(0xFF2E7D32),
                                contentColor = Color.White
                            ),
                            shape = RoundedCornerShape(8.dp),
                            contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp),
                            modifier = Modifier.testTag("editor_run_script_btn")
                        ) {
                            Icon(Icons.Rounded.PlayArrow, contentDescription = null, modifier = Modifier.size(15.dp))
                            Spacer(Modifier.width(3.dp))
                            Text("Run", fontSize = 12.sp)
                        }
                    }
                }
            }

            // Collapsible Find & Replace Bar
            if (showFindReplace) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .background(MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.45f))
                        .padding(horizontal = 10.dp, vertical = 6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    SmallFindInput(
                        value = findQuery,
                        placeholder = "Find ($matchCount)",
                        onValueChange = { findQuery = it },
                        modifier = Modifier.weight(1f)
                    )
                    SmallFindInput(
                        value = replaceQuery,
                        placeholder = "Replace",
                        onValueChange = { replaceQuery = it },
                        modifier = Modifier.weight(1f)
                    )
                    TextButton(
                        onClick = {
                            if (findQuery.isNotEmpty() && matchCount > 0) {
                                val updated = content.replace(findQuery, replaceQuery, ignoreCase = true)
                                onContentChange(updated)
                            }
                        },
                        contentPadding = PaddingValues(horizontal = 8.dp, vertical = 2.dp)
                    ) {
                        Text("All", fontSize = 11.sp, color = MaterialTheme.colorScheme.primary, fontWeight = FontWeight.SemiBold)
                    }
                }
            }

            HorizontalDivider()

            // Main Editor Body or Live Markdown Preview
            if (isMarkdown && markdownPreview) {
                MarkdownPreviewPane(
                    markdown = content,
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxWidth()
                )
            } else {
                val verticalScroll = rememberScrollState()
                Row(
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxWidth()
                        .verticalScroll(verticalScroll)
                        .padding(vertical = 8.dp)
                ) {
                    Column(
                        modifier = Modifier
                            .background(MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.4f))
                            .padding(horizontal = 8.dp, vertical = 4.dp),
                        horizontalAlignment = Alignment.End
                    ) {
                        for (i in 1..lineCount) {
                            Text(
                                text = i.toString(),
                                fontFamily = MonoFontFamily,
                                fontSize = 13.sp,
                                lineHeight = 20.sp,
                                color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.65f)
                            )
                        }
                    }

                    Box(
                        modifier = Modifier
                            .weight(1f)
                            .horizontalScroll(rememberScrollState())
                            .padding(horizontal = 10.dp, vertical = 4.dp)
                    ) {
                        BasicTextField(
                            value = content,
                            onValueChange = onContentChange,
                            visualTransformation = visualTransformation,
                            textStyle = TextStyle(
                                color = MaterialTheme.colorScheme.onBackground,
                                fontFamily = MonoFontFamily,
                                fontSize = 13.sp,
                                lineHeight = 20.sp
                            ),
                            cursorBrush = SolidColor(MaterialTheme.colorScheme.primary),
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("editor_text_input")
                        )
                    }
                }
            }

            // Status Footer
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.55f))
                    .padding(horizontal = 12.dp, vertical = 5.dp),
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Text(
                    text = "UTF-8  •  LF  •  ${language.displayName}",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Text(
                    text = "$lineCount lines, ${content.length} chars",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }
    }

    // Create New File Dialog
    if (showNewDialog) {
        val quickDirs = listOf(
            "Projects" to LinuxFilesystem.PROJECTS_VIRTUAL,
            "Documents" to LinuxFilesystem.DOCUMENTS_VIRTUAL,
            "Home" to LinuxFilesystem.HOME_VIRTUAL
        )
        AlertDialog(
            onDismissRequest = { showNewDialog = false },
            title = { Text("Create New File") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Row(
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        modifier = Modifier
                            .fillMaxWidth()
                            .horizontalScroll(rememberScrollState())
                    ) {
                        quickDirs.forEach { (label, dirPath) ->
                            FilterChip(
                                selected = newFileDir == dirPath,
                                onClick = { newFileDir = dirPath },
                                label = { Text(label, fontSize = 12.sp, maxLines = 1, softWrap = false) }
                            )
                        }
                    }
                    Text(
                        text = "Folder: $newFileDir",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    OutlinedTextField(
                        value = newFileName,
                        onValueChange = { newFileName = it },
                        singleLine = true,
                        label = { Text("File name") },
                        placeholder = { Text("e.g. main.py, script.sh, notes.md") },
                        modifier = Modifier.fillMaxWidth().testTag("editor_new_file_name_input")
                    )
                }
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        val trimmed = newFileName.trim()
                        if (trimmed.isNotEmpty()) {
                            val fullPath = if (trimmed.startsWith("/")) trimmed else "$newFileDir/$trimmed"
                            onCreateNewFile(fullPath)
                            showNewDialog = false
                        }
                    }
                ) { Text("Create") }
            },
            dismissButton = {
                TextButton(onClick = { showNewDialog = false }) { Text("Cancel") }
            }
        )
    }

    // Built-in Linux Filesystem File Picker Dialog
    if (showLinuxPicker) {
        LinuxFilePickerDialog(
            filesystem = filesystem,
            onDismiss = { showLinuxPicker = false },
            onSelectFile = { virtualPath ->
                showLinuxPicker = false
                onOpenLinuxFile(virtualPath)
            }
        )
    }
}

@Composable
private fun LinuxFilePickerDialog(
    filesystem: LinuxFilesystem,
    onDismiss: () -> Unit,
    onSelectFile: (String) -> Unit
) {
    var currentDir by remember { mutableStateOf(LinuxFilesystem.HOME_VIRTUAL) }
    val entries = remember(currentDir) {
        filesystem.listDirectory(currentDir, showHidden = false)
    }
    val quickLocations = listOf(
        "Home" to LinuxFilesystem.HOME_VIRTUAL,
        "Projects" to LinuxFilesystem.PROJECTS_VIRTUAL,
        "Documents" to LinuxFilesystem.DOCUMENTS_VIRTUAL,
        "Downloads" to LinuxFilesystem.DOWNLOADS_VIRTUAL,
        "Root /" to LinuxFilesystem.ROOT_VIRTUAL
    )

    AlertDialog(
        onDismissRequest = onDismiss,
        title = {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                if (currentDir != LinuxFilesystem.ROOT_VIRTUAL) {
                    IconButton(
                        onClick = {
                            val parent = currentDir.substringBeforeLast('/').ifBlank { LinuxFilesystem.ROOT_VIRTUAL }
                            currentDir = parent
                        },
                        modifier = Modifier.size(32.dp)
                    ) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Rounded.ArrowBack,
                            contentDescription = "Parent Folder",
                            modifier = Modifier.size(18.dp)
                        )
                    }
                }
                Column(modifier = Modifier.weight(1f)) {
                    Text("Linux File Picker", style = MaterialTheme.typography.titleMedium)
                    Text(
                        text = currentDir,
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }
        },
        text = {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = 240.dp, max = 380.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    quickLocations.forEach { (label, path) ->
                        FilterChip(
                            selected = currentDir == path,
                            onClick = { currentDir = path },
                            label = { Text(label, fontSize = 11.sp, maxLines = 1, softWrap = false) }
                        )
                    }
                }

                HorizontalDivider()

                if (entries.isEmpty()) {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .weight(1f),
                        contentAlignment = Alignment.Center
                    ) {
                        Text(
                            text = "Empty directory",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                } else {
                    LazyColumn(
                        modifier = Modifier
                            .fillMaxWidth()
                            .weight(1f),
                        verticalArrangement = Arrangement.spacedBy(2.dp)
                    ) {
                        items(entries, key = { it.virtualPath }) { entry ->
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clip(RoundedCornerShape(8.dp))
                                    .clickable {
                                        if (entry.isDirectory) {
                                            currentDir = entry.virtualPath
                                        } else {
                                            onSelectFile(entry.virtualPath)
                                        }
                                    }
                                    .padding(horizontal = 8.dp, vertical = 9.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(10.dp)
                            ) {
                                Icon(
                                    imageVector = if (entry.isDirectory) Icons.Rounded.Folder else Icons.Rounded.Description,
                                    contentDescription = null,
                                    tint = if (entry.isDirectory) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
                                    modifier = Modifier.size(20.dp)
                                )
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(
                                        text = entry.name,
                                        style = MaterialTheme.typography.bodyMedium,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                    Text(
                                        text = if (entry.isDirectory) "Folder" else formatBytes(entry.sizeBytes),
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                            }
                        }
                    }
                }
            }
        },
        confirmButton = {
            TextButton(onClick = onDismiss) { Text("Close") }
        }
    )
}

@Composable
private fun SmallFindInput(
    value: String,
    placeholder: String,
    onValueChange: (String) -> Unit,
    modifier: Modifier = Modifier
) {
    Box(
        modifier = modifier
            .clip(RoundedCornerShape(6.dp))
            .background(MaterialTheme.colorScheme.surface)
            .padding(horizontal = 8.dp, vertical = 6.dp)
    ) {
        if (value.isEmpty()) {
            Text(placeholder, fontSize = 11.sp, color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.65f))
        }
        BasicTextField(
            value = value,
            onValueChange = onValueChange,
            singleLine = true,
            textStyle = TextStyle(color = MaterialTheme.colorScheme.onSurface, fontSize = 12.sp),
            cursorBrush = SolidColor(MaterialTheme.colorScheme.primary),
            modifier = Modifier.fillMaxWidth()
        )
    }
}

@Composable
private fun MarkdownPreviewPane(
    markdown: String,
    modifier: Modifier = Modifier
) {
    Column(
        modifier = modifier
            .verticalScroll(rememberScrollState())
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        var inCodeBlock = false
        val codeBuffer = StringBuilder()

        markdown.lines().forEach { line ->
            val trimmed = line.trim()
            if (trimmed.startsWith("```")) {
                if (inCodeBlock) {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(8.dp))
                            .background(Color(0xFF1E1A1E))
                            .padding(10.dp)
                    ) {
                        Text(
                            text = codeBuffer.toString().trimEnd(),
                            fontFamily = MonoFontFamily,
                            fontSize = 12.sp,
                            color = Color(0xFF8AE234)
                        )
                    }
                    codeBuffer.clear()
                    inCodeBlock = false
                } else {
                    inCodeBlock = true
                }
            } else if (inCodeBlock) {
                codeBuffer.appendLine(line)
            } else {
                when {
                    trimmed.startsWith("# ") -> Text(
                        text = trimmed.removePrefix("# "),
                        style = MaterialTheme.typography.headlineSmall,
                        fontWeight = FontWeight.Bold,
                        color = MaterialTheme.colorScheme.primary
                    )
                    trimmed.startsWith("## ") -> Text(
                        text = trimmed.removePrefix("## "),
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.SemiBold
                    )
                    trimmed.startsWith("- ") || trimmed.startsWith("* ") -> {
                        val accent = MaterialTheme.colorScheme.primary
                        Row(modifier = Modifier.padding(start = 6.dp)) {
                            Text("• ", color = accent, fontWeight = FontWeight.Bold)
                            Text(
                                text = renderInlineMarkdown(trimmed.drop(2), accent),
                                style = MaterialTheme.typography.bodyMedium
                            )
                        }
                    }
                    trimmed.isEmpty() -> Spacer(Modifier.height(4.dp))
                    else -> Text(
                        text = renderInlineMarkdown(line, MaterialTheme.colorScheme.primary),
                        style = MaterialTheme.typography.bodyMedium
                    )
                }
            }
        }
    }
}

private fun renderInlineMarkdown(text: String, accentColor: Color) = buildAnnotatedString {
    var i = 0
    while (i < text.length) {
        when {
            text.startsWith("**", i) -> {
                val end = text.indexOf("**", i + 2)
                if (end > i + 2) {
                    withStyle(SpanStyle(fontWeight = FontWeight.Bold)) {
                        append(text.substring(i + 2, end))
                    }
                    i = end + 2
                } else {
                    append(text[i++])
                }
            }
            text[i] == '`' -> {
                val end = text.indexOf('`', i + 1)
                if (end > i + 1) {
                    withStyle(SpanStyle(fontFamily = MonoFontFamily, color = accentColor)) {
                        append(text.substring(i + 1, end))
                    }
                    i = end + 1
                } else {
                    append(text[i++])
                }
            }
            else -> append(text[i++])
        }
    }
}
