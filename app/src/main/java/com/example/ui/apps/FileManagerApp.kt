package com.example.ui.apps

import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.NoteAdd
import androidx.compose.material.icons.automirrored.rounded.ViewList
import androidx.compose.material.icons.rounded.Archive
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Code
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.ContentCut
import androidx.compose.material.icons.rounded.ContentPaste
import androidx.compose.material.icons.rounded.CreateNewFolder
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material.icons.rounded.DeleteSweep
import androidx.compose.material.icons.rounded.Description
import androidx.compose.material.icons.rounded.DesktopWindows
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.DriveFileRenameOutline
import androidx.compose.material.icons.rounded.Folder
import androidx.compose.material.icons.rounded.FolderZip
import androidx.compose.material.icons.rounded.GridView
import androidx.compose.material.icons.rounded.History
import androidx.compose.material.icons.rounded.Home
import androidx.compose.material.icons.rounded.Image
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.Menu
import androidx.compose.material.icons.rounded.MoreVert
import androidx.compose.material.icons.rounded.Movie
import androidx.compose.material.icons.rounded.MusicNote
import androidx.compose.material.icons.rounded.PhoneAndroid
import androidx.compose.material.icons.rounded.RestoreFromTrash
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.Storage
import androidx.compose.material.icons.rounded.Terminal
import androidx.compose.material.icons.rounded.Unarchive
import androidx.compose.material.icons.rounded.UploadFile
import androidx.compose.material.icons.rounded.Visibility
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CheckboxDefaults
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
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
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.desktop.FileClipboard
import com.example.linux.LinuxFileEntry
import com.example.linux.LinuxFilesystem
import com.example.linux.StorageStats
import com.example.linux.formatBytes
import com.example.ui.theme.LocalYaruColors
import com.example.ui.theme.MonoFontFamily
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

private data class PlaceItem(
    val label: String,
    val path: String,
    val icon: ImageVector,
    val isRecent: Boolean = false
)

/**
 * Nautilus-style Linux File Manager:
 * Places sidebar (Recent, Home, Desktop, Documents, Downloads, Music, Pictures, Videos, Projects,
 * /mnt/android, Root /, Trash + Local Disk meter) + inline search, POSIX chmod permissions editor,
 * symlink indicators, ZIP/TAR archive extraction, ZIP compression, and zero-permission Android import.
 */
@Composable
fun FileManagerApp(
    currentDir: String,
    showRecent: Boolean,
    entries: List<LinuxFileEntry>,
    showHidden: Boolean,
    clipboard: FileClipboard?,
    storageStats: StorageStats,
    onNavigate: (String, Boolean) -> Unit,
    onOpenEntry: (String) -> Unit,
    onCreateFolder: (String, String) -> Unit,
    onCreateFile: (String, String) -> Unit,
    onRename: (String, String) -> Unit,
    onCopyOrCut: (String, Boolean) -> Unit,
    onPaste: (String) -> Unit,
    onExtractArchive: (String) -> Unit,
    onCompressToZip: (String) -> Unit,
    onUpdatePermissions: (String, Boolean, Boolean, Boolean) -> Unit,
    onDelete: (String) -> Unit,
    onRestore: (String) -> Unit,
    onEmptyTrash: () -> Unit,
    onToggleHidden: () -> Unit,
    onOpenTerminalHere: (String) -> Unit,
    onImportUri: (Uri, String) -> Unit,
    onInstallLinuxFile: (String) -> Unit = {},
    modifier: Modifier = Modifier
) {
    val yaru = LocalYaruColors.current
    var isGridView by remember { mutableStateOf(false) }
    var showCompactSidebar by remember { mutableStateOf(false) }
    var searchOpen by remember { mutableStateOf(false) }
    var searchQuery by remember { mutableStateOf("") }
    var dialogType by remember { mutableStateOf<String?>(null) }
    var dialogValue by remember { mutableStateOf("") }
    var renameTargetPath by remember { mutableStateOf<String?>(null) }
    var permTarget by remember { mutableStateOf<LinuxFileEntry?>(null) }

    val filteredEntries = remember(entries, searchQuery) {
        if (searchQuery.isBlank()) entries
        else entries.filter { it.name.contains(searchQuery.trim(), ignoreCase = true) }
    }

    // Zero-permission Android Photo Picker & SAF Document Picker (Play Policy compliant)
    val photoPicker = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.PickVisualMedia()
    ) { uri ->
        if (uri != null) onImportUri(uri, currentDir)
    }
    val docPicker = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument()
    ) { uri ->
        if (uri != null) onImportUri(uri, currentDir)
    }

    val places = remember {
        listOf(
            PlaceItem("Recent", LinuxFilesystem.HOME_VIRTUAL, Icons.Rounded.History, isRecent = true),
            PlaceItem("Home", LinuxFilesystem.HOME_VIRTUAL, Icons.Rounded.Home),
            PlaceItem("Desktop", LinuxFilesystem.DESKTOP_VIRTUAL, Icons.Rounded.DesktopWindows),
            PlaceItem("Documents", LinuxFilesystem.DOCUMENTS_VIRTUAL, Icons.Rounded.Description),
            PlaceItem("Downloads", LinuxFilesystem.DOWNLOADS_VIRTUAL, Icons.Rounded.Download),
            PlaceItem("Music", LinuxFilesystem.MUSIC_VIRTUAL, Icons.Rounded.MusicNote),
            PlaceItem("Pictures", LinuxFilesystem.PICTURES_VIRTUAL, Icons.Rounded.Image),
            PlaceItem("Videos", LinuxFilesystem.VIDEOS_VIRTUAL, Icons.Rounded.Movie),
            PlaceItem("Projects", LinuxFilesystem.PROJECTS_VIRTUAL, Icons.Rounded.Code),
            PlaceItem("Android", LinuxFilesystem.MNT_ANDROID_VIRTUAL, Icons.Rounded.PhoneAndroid),
            PlaceItem("Root (/)", LinuxFilesystem.ROOT_VIRTUAL, Icons.Rounded.Storage),
            PlaceItem("Trash", LinuxFilesystem.TRASH_VIRTUAL, Icons.Rounded.Delete)
        )
    }

    val isTrash = !showRecent && currentDir == LinuxFilesystem.TRASH_VIRTUAL

    BoxWithConstraints(modifier = modifier.fillMaxSize().testTag("file_manager_app")) {
        val showPermanentSidebar = maxWidth >= 460.dp

        Row(modifier = Modifier.fillMaxSize()) {
            if (showPermanentSidebar || showCompactSidebar) {
                PlacesSidebar(
                    places = places,
                    currentDir = currentDir,
                    showRecent = showRecent,
                    storageStats = storageStats,
                    sidebarBg = yaru.sidebarBg,
                    onSelectPlace = { place ->
                        searchQuery = ""
                        onNavigate(place.path, place.isRecent)
                        showCompactSidebar = false
                    },
                    modifier = Modifier.width(if (showPermanentSidebar) 168.dp else 156.dp)
                )
            }

            Column(modifier = Modifier.weight(1f).fillMaxHeight()) {
                // Toolbar
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .background(MaterialTheme.colorScheme.surface)
                        .padding(horizontal = 6.dp, vertical = 4.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    if (!showPermanentSidebar) {
                        IconButton(
                            onClick = { showCompactSidebar = !showCompactSidebar },
                            modifier = Modifier.size(36.dp)
                        ) {
                            Icon(Icons.Rounded.Menu, contentDescription = "Toggle Places Sidebar", modifier = Modifier.size(20.dp))
                        }
                    }

                    if (!showRecent && currentDir != "/") {
                        IconButton(
                            onClick = {
                                val parent = currentDir.substringBeforeLast('/').ifBlank { "/" }
                                onNavigate(parent, false)
                            },
                            modifier = Modifier.size(36.dp)
                        ) {
                            Icon(Icons.AutoMirrored.Rounded.ArrowBack, contentDescription = "Navigate Up", modifier = Modifier.size(19.dp))
                        }
                    }

                    if (searchOpen) {
                        Row(
                            modifier = Modifier
                                .weight(1f)
                                .clip(RoundedCornerShape(8.dp))
                                .background(MaterialTheme.colorScheme.surfaceVariant)
                                .padding(horizontal = 10.dp, vertical = 7.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Icon(Icons.Rounded.Search, contentDescription = null, tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(15.dp))
                            Spacer(Modifier.width(6.dp))
                            BasicTextField(
                                value = searchQuery,
                                onValueChange = { searchQuery = it },
                                singleLine = true,
                                textStyle = TextStyle(color = MaterialTheme.colorScheme.onSurface, fontSize = 13.sp),
                                cursorBrush = SolidColor(MaterialTheme.colorScheme.primary),
                                modifier = Modifier.weight(1f).testTag("files_search_input")
                            )
                            Icon(
                                imageVector = Icons.Rounded.Close,
                                contentDescription = "Close Search",
                                modifier = Modifier
                                    .size(16.dp)
                                    .clickable {
                                        searchQuery = ""
                                        searchOpen = false
                                    }
                            )
                        }
                    } else {
                        Row(
                            modifier = Modifier
                                .weight(1f)
                                .clip(RoundedCornerShape(8.dp))
                                .background(MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.65f))
                                .horizontalScroll(rememberScrollState())
                                .padding(horizontal = 10.dp, vertical = 7.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                text = if (showRecent) "Recent Files" else currentDir,
                                style = MaterialTheme.typography.labelMedium,
                                fontWeight = FontWeight.Medium,
                                maxLines = 1
                            )
                        }

                        IconButton(
                            onClick = { searchOpen = true },
                            modifier = Modifier.size(36.dp).testTag("files_search_btn")
                        ) {
                            Icon(Icons.Rounded.Search, contentDescription = "Filter Files", modifier = Modifier.size(19.dp))
                        }
                    }

                    IconButton(
                        onClick = { isGridView = !isGridView },
                        modifier = Modifier.size(36.dp)
                    ) {
                        Icon(
                            imageVector = if (isGridView) Icons.AutoMirrored.Rounded.ViewList else Icons.Rounded.GridView,
                            contentDescription = "Toggle View Mode",
                            modifier = Modifier.size(19.dp)
                        )
                    }

                    IconButton(
                        onClick = { onOpenTerminalHere(currentDir) },
                        modifier = Modifier.size(36.dp).testTag("files_open_terminal_btn")
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Terminal,
                            contentDescription = "Open Terminal Here",
                            tint = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.size(19.dp)
                        )
                    }
                }

                // Secondary Action Bar
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .background(MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.35f))
                        .horizontalScroll(rememberScrollState())
                        .padding(horizontal = 8.dp, vertical = 5.dp),
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    if (isTrash) {
                        FileToolbarChip(Icons.Rounded.DeleteSweep, "Empty Trash", accent = true) {
                            onEmptyTrash()
                        }
                    } else if (!showRecent) {
                        FileToolbarChip(Icons.Rounded.CreateNewFolder, "New Folder", accent = true) {
                            dialogValue = "NewFolder"
                            dialogType = "folder"
                        }
                        FileToolbarChip(Icons.AutoMirrored.Rounded.NoteAdd, "New File") {
                            dialogValue = "script.sh"
                            dialogType = "file"
                        }
                        FileToolbarChip(Icons.Rounded.Image, "Import Photo") {
                            photoPicker.launch(
                                PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)
                            )
                        }
                        FileToolbarChip(Icons.Rounded.UploadFile, "Import Doc") {
                            docPicker.launch(arrayOf("*/*"))
                        }
                        if (clipboard != null) {
                            FileToolbarChip(Icons.Rounded.ContentPaste, "Paste", accent = true) {
                                onPaste(currentDir)
                            }
                        }
                        FileToolbarChip(Icons.Rounded.Visibility, if (showHidden) "Hide Dotfiles" else "Show Dotfiles") {
                            onToggleHidden()
                        }
                    }
                }

                HorizontalDivider()

                // File List or Grid
                if (filteredEntries.isEmpty()) {
                    Box(
                        modifier = Modifier.fillMaxSize(),
                        contentAlignment = Alignment.Center
                    ) {
                        Column(horizontalAlignment = Alignment.CenterHorizontally) {
                            Icon(
                                imageVector = if (isTrash) Icons.Rounded.Delete else Icons.Rounded.Folder,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.45f),
                                modifier = Modifier.size(54.dp)
                            )
                            Spacer(Modifier.height(8.dp))
                            Text(
                                text = when {
                                    searchQuery.isNotBlank() -> "No matching files"
                                    isTrash -> "Trash is empty"
                                    else -> "Folder is empty"
                                },
                                style = MaterialTheme.typography.titleMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                            if (!isTrash && !showRecent && searchQuery.isBlank()) {
                                Text(
                                    text = "Create a new folder, script, or import files above",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.75f)
                                )
                            }
                        }
                    }
                } else if (isGridView) {
                    LazyVerticalGrid(
                        columns = GridCells.Adaptive(minSize = 98.dp),
                        contentPadding = PaddingValues(10.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp),
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                        modifier = Modifier.fillMaxSize()
                    ) {
                        items(filteredEntries, key = { it.virtualPath }) { entry ->
                            FileGridTile(
                                entry = entry,
                                isTrash = isTrash,
                                onClick = { onOpenEntry(entry.virtualPath) },
                                onRenameClick = {
                                    renameTargetPath = entry.virtualPath
                                    dialogValue = entry.name
                                    dialogType = "rename"
                                },
                                onCopy = { onCopyOrCut(entry.virtualPath, false) },
                                onCut = { onCopyOrCut(entry.virtualPath, true) },
                                onExtract = { onExtractArchive(entry.virtualPath) },
                                onInstallLinux = { onInstallLinuxFile(entry.virtualPath) },
                                onCompress = { onCompressToZip(entry.virtualPath) },
                                onPermissions = { permTarget = entry },
                                onDelete = { onDelete(entry.virtualPath) },
                                onRestore = { onRestore(entry.virtualPath) }
                            )
                        }
                    }
                } else {
                    LazyColumn(
                        contentPadding = PaddingValues(vertical = 4.dp),
                        modifier = Modifier.fillMaxSize()
                    ) {
                        items(filteredEntries, key = { it.virtualPath }) { entry ->
                            FileListRow(
                                entry = entry,
                                isTrash = isTrash,
                                onClick = { onOpenEntry(entry.virtualPath) },
                                onRenameClick = {
                                    renameTargetPath = entry.virtualPath
                                    dialogValue = entry.name
                                    dialogType = "rename"
                                },
                                onCopy = { onCopyOrCut(entry.virtualPath, false) },
                                onCut = { onCopyOrCut(entry.virtualPath, true) },
                                onExtract = { onExtractArchive(entry.virtualPath) },
                                onInstallLinux = { onInstallLinuxFile(entry.virtualPath) },
                                onCompress = { onCompressToZip(entry.virtualPath) },
                                onPermissions = { permTarget = entry },
                                onDelete = { onDelete(entry.virtualPath) },
                                onRestore = { onRestore(entry.virtualPath) }
                            )
                        }
                    }
                }
            }
        }
    }

    if (dialogType != null) {
        val title = when (dialogType) {
            "folder" -> "New Folder"
            "file" -> "New File"
            else -> "Rename Item"
        }
        AlertDialog(
            onDismissRequest = { dialogType = null },
            title = { Text(title) },
            text = {
                OutlinedTextField(
                    value = dialogValue,
                    onValueChange = { dialogValue = it },
                    singleLine = true,
                    label = { Text("Name") }
                )
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        val v = dialogValue.trim()
                        if (v.isNotEmpty()) {
                            when (dialogType) {
                                "folder" -> onCreateFolder(currentDir, v)
                                "file" -> onCreateFile(currentDir, v)
                                "rename" -> renameTargetPath?.let { onRename(it, v) }
                            }
                        }
                        dialogType = null
                    }
                ) { Text("Confirm") }
            },
            dismissButton = {
                TextButton(onClick = { dialogType = null }) { Text("Cancel") }
            }
        )
    }

    permTarget?.let { entry ->
        PermissionsChmodDialog(
            entry = entry,
            onDismiss = { permTarget = null },
            onApply = { r, w, x ->
                onUpdatePermissions(entry.virtualPath, r, w, x)
                permTarget = null
            }
        )
    }
}

@Composable
private fun PermissionsChmodDialog(
    entry: LinuxFileEntry,
    onDismiss: () -> Unit,
    onApply: (Boolean, Boolean, Boolean) -> Unit
) {
    var canRead by remember(entry.virtualPath) { mutableStateOf(entry.realFile.canRead()) }
    var canWrite by remember(entry.virtualPath) { mutableStateOf(entry.realFile.canWrite()) }
    var canExec by remember(entry.virtualPath) { mutableStateOf(entry.realFile.canExecute()) }

    val ownerOctal = (if (canRead) 4 else 0) + (if (canWrite) 2 else 0) + (if (canExec) 1 else 0)
    val otherOctal = (if (canRead) 4 else 0) + (if (canExec) 1 else 0)
    val octalLabel = "0$ownerOctal$otherOctal$otherOctal"

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("POSIX Permissions (chmod)") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text(entry.name, fontWeight = FontWeight.SemiBold, fontFamily = MonoFontFamily)
                Text(
                    text = "Mode: $octalLabel  •  Current: ${entry.permissions}",
                    fontFamily = MonoFontFamily,
                    fontSize = 12.sp,
                    color = MaterialTheme.colorScheme.primary
                )
                PermCheckRow("Read (r)", canRead) { canRead = it }
                PermCheckRow("Write (w)", canWrite) { canWrite = it }
                PermCheckRow("Execute (x)", canExec) { canExec = it }
            }
        },
        confirmButton = {
            TextButton(onClick = { onApply(canRead, canWrite, canExec) }) {
                Text("Apply chmod")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("Cancel") }
        }
    )
}

@Composable
private fun PermCheckRow(label: String, checked: Boolean, onCheckedChange: (Boolean) -> Unit) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier.fillMaxWidth().clickable { onCheckedChange(!checked) }
    ) {
        Checkbox(
            checked = checked,
            onCheckedChange = onCheckedChange,
            colors = CheckboxDefaults.colors(checkedColor = MaterialTheme.colorScheme.primary)
        )
        Text(label, style = MaterialTheme.typography.bodyMedium)
    }
}

@Composable
private fun PlacesSidebar(
    places: List<PlaceItem>,
    currentDir: String,
    showRecent: Boolean,
    storageStats: StorageStats,
    sidebarBg: Color,
    onSelectPlace: (PlaceItem) -> Unit,
    modifier: Modifier = Modifier
) {
    Column(
        modifier = modifier
            .fillMaxHeight()
            .background(sidebarBg)
            .verticalScroll(rememberScrollState())
            .padding(vertical = 8.dp, horizontal = 6.dp)
    ) {
        places.forEach { place ->
            val selected = if (place.isRecent) showRecent else (!showRecent && currentDir == place.path)
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(8.dp))
                    .background(if (selected) MaterialTheme.colorScheme.primary else Color.Transparent)
                    .clickable { onSelectPlace(place) }
                    .padding(horizontal = 10.dp, vertical = 9.dp)
                    .testTag("files_place_${place.label.lowercase()}"),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Icon(
                    imageVector = place.icon,
                    contentDescription = place.label,
                    tint = if (selected) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.size(18.dp)
                )
                Spacer(Modifier.width(10.dp))
                Text(
                    text = place.label,
                    color = if (selected) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onSurface,
                    fontSize = 13.sp,
                    fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }

        HorizontalDivider(modifier = Modifier.padding(vertical = 10.dp))

        Column(modifier = Modifier.padding(horizontal = 8.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(
                    imageVector = Icons.Rounded.Storage,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.size(16.dp)
                )
                Spacer(Modifier.width(6.dp))
                Text(
                    text = "Local Disk",
                    style = MaterialTheme.typography.labelMedium,
                    fontWeight = FontWeight.SemiBold
                )
            }
            Spacer(Modifier.height(6.dp))
            val fraction = if (storageStats.totalBytes > 0) {
                (storageStats.usedBytes.toFloat() / storageStats.totalBytes.toFloat()).coerceIn(0f, 1f)
            } else 0f
            LinearProgressIndicator(
                progress = { fraction },
                color = MaterialTheme.colorScheme.primary,
                modifier = Modifier
                    .fillMaxWidth()
                    .height(6.dp)
                    .clip(RoundedCornerShape(4.dp))
            )
            Spacer(Modifier.height(4.dp))
            Text(
                text = "${formatBytes(storageStats.freeBytes)} free",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
    }
}

@Composable
private fun FileToolbarChip(
    icon: ImageVector,
    label: String,
    accent: Boolean = false,
    onClick: () -> Unit
) {
    Row(
        modifier = Modifier
            .clip(RoundedCornerShape(8.dp))
            .background(
                if (accent) MaterialTheme.colorScheme.primary.copy(alpha = 0.16f)
                else MaterialTheme.colorScheme.surface
            )
            .clickable(onClick = onClick)
            .padding(horizontal = 9.dp, vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Icon(
            imageVector = icon,
            contentDescription = label,
            tint = if (accent) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface,
            modifier = Modifier.size(15.dp)
        )
        Spacer(Modifier.width(5.dp))
        Text(
            text = label,
            fontSize = 12.sp,
            fontWeight = FontWeight.Medium,
            color = if (accent) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface
        )
    }
}

@Composable
private fun FileListRow(
    entry: LinuxFileEntry,
    isTrash: Boolean,
    onClick: () -> Unit,
    onRenameClick: () -> Unit,
    onCopy: () -> Unit,
    onCut: () -> Unit,
    onExtract: () -> Unit,
    onInstallLinux: () -> Unit = {},
    onCompress: () -> Unit,
    onPermissions: () -> Unit,
    onDelete: () -> Unit,
    onRestore: () -> Unit
) {
    var menuExpanded by remember { mutableStateOf(false) }
    val dateFmt = remember { SimpleDateFormat("MMM d, HH:mm", Locale.US) }

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
            .padding(horizontal = 12.dp, vertical = 9.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Icon(
            imageVector = fileIconFor(entry),
            contentDescription = null,
            tint = fileTintFor(entry),
            modifier = Modifier.size(28.dp)
        )
        Spacer(Modifier.width(12.dp))
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = entry.name + (entry.symlinkTarget?.let { " → $it" } ?: ""),
                style = MaterialTheme.typography.bodyMedium,
                fontWeight = FontWeight.Medium,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            val meta = if (entry.isDirectory) {
                "${entry.sizeBytes} items • ${entry.permissions} • ${dateFmt.format(Date(entry.lastModified))}"
            } else {
                "${formatBytes(entry.sizeBytes)} • ${entry.permissions}"
            }
            Text(
                text = meta,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }

        Box {
            IconButton(
                onClick = { menuExpanded = true },
                modifier = Modifier.size(36.dp)
            ) {
                Icon(Icons.Rounded.MoreVert, contentDescription = "File Actions", modifier = Modifier.size(19.dp))
            }
            FileItemMenu(
                expanded = menuExpanded,
                entry = entry,
                isTrash = isTrash,
                onDismiss = { menuExpanded = false },
                onRenameClick = { menuExpanded = false; onRenameClick() },
                onCopy = { menuExpanded = false; onCopy() },
                onCut = { menuExpanded = false; onCut() },
                onExtract = { menuExpanded = false; onExtract() },
                onInstallLinux = { menuExpanded = false; onInstallLinux() },
                onCompress = { menuExpanded = false; onCompress() },
                onPermissions = { menuExpanded = false; onPermissions() },
                onDelete = { menuExpanded = false; onDelete() },
                onRestore = { menuExpanded = false; onRestore() }
            )
        }
    }
}

@Composable
private fun FileGridTile(
    entry: LinuxFileEntry,
    isTrash: Boolean,
    onClick: () -> Unit,
    onRenameClick: () -> Unit,
    onCopy: () -> Unit,
    onCut: () -> Unit,
    onExtract: () -> Unit,
    onInstallLinux: () -> Unit = {},
    onCompress: () -> Unit,
    onPermissions: () -> Unit,
    onDelete: () -> Unit,
    onRestore: () -> Unit
) {
    var menuExpanded by remember { mutableStateOf(false) }

    Box(
        modifier = Modifier
            .clip(RoundedCornerShape(12.dp))
            .background(MaterialTheme.colorScheme.surface)
            .clickable(onClick = onClick)
            .padding(8.dp)
    ) {
        Column(
            modifier = Modifier.fillMaxWidth(),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Icon(
                imageVector = fileIconFor(entry),
                contentDescription = entry.name,
                tint = fileTintFor(entry),
                modifier = Modifier.size(38.dp)
            )
            Spacer(Modifier.height(6.dp))
            Text(
                text = entry.name,
                style = MaterialTheme.typography.labelMedium,
                maxLines = 2,
                textAlign = TextAlign.Center,
                overflow = TextOverflow.Ellipsis
            )
        }
        Box(modifier = Modifier.align(Alignment.TopEnd)) {
            Icon(
                imageVector = Icons.Rounded.MoreVert,
                contentDescription = "Actions",
                modifier = Modifier
                    .size(20.dp)
                    .clickable { menuExpanded = true }
            )
            FileItemMenu(
                expanded = menuExpanded,
                entry = entry,
                isTrash = isTrash,
                onDismiss = { menuExpanded = false },
                onRenameClick = { menuExpanded = false; onRenameClick() },
                onCopy = { menuExpanded = false; onCopy() },
                onCut = { menuExpanded = false; onCut() },
                onExtract = { menuExpanded = false; onExtract() },
                onInstallLinux = { menuExpanded = false; onInstallLinux() },
                onCompress = { menuExpanded = false; onCompress() },
                onPermissions = { menuExpanded = false; onPermissions() },
                onDelete = { menuExpanded = false; onDelete() },
                onRestore = { menuExpanded = false; onRestore() }
            )
        }
    }
}

@Composable
private fun FileItemMenu(
    expanded: Boolean,
    entry: LinuxFileEntry,
    isTrash: Boolean,
    onDismiss: () -> Unit,
    onRenameClick: () -> Unit,
    onCopy: () -> Unit,
    onCut: () -> Unit,
    onExtract: () -> Unit,
    onInstallLinux: () -> Unit = {},
    onCompress: () -> Unit,
    onPermissions: () -> Unit,
    onDelete: () -> Unit,
    onRestore: () -> Unit
) {
    val isArchive = !entry.isDirectory && (
        entry.name.endsWith(".zip", true) ||
            entry.name.endsWith(".tar.gz", true) ||
            entry.name.endsWith(".tgz", true) ||
            entry.name.endsWith(".tar", true) ||
            entry.name.endsWith(".tar.xz", true)
        )
    val isLinuxInstallable = !entry.isDirectory &&
        com.example.linux.runtime.LinuxPackageFileInstaller.isInstallableOrRunnable(entry.name)
    val isPackageFile = !entry.isDirectory &&
        com.example.linux.runtime.LinuxPackageFileInstaller.preferredPackageManagerForFile(entry.name) != null

    DropdownMenu(expanded = expanded, onDismissRequest = onDismiss) {
        if (isTrash) {
            DropdownMenuItem(
                text = { Text("Restore to Home") },
                leadingIcon = { Icon(Icons.Rounded.RestoreFromTrash, contentDescription = null) },
                onClick = onRestore
            )
        } else {
            if (isLinuxInstallable) {
                DropdownMenuItem(
                    text = { Text(if (isPackageFile) "Install Package in Linux" else "Run in Linux Container") },
                    leadingIcon = { Icon(Icons.Rounded.Terminal, contentDescription = null, tint = MaterialTheme.colorScheme.primary) },
                    onClick = onInstallLinux
                )
            }
            DropdownMenuItem(
                text = { Text("Rename") },
                leadingIcon = { Icon(Icons.Rounded.DriveFileRenameOutline, contentDescription = null) },
                onClick = onRenameClick
            )
            DropdownMenuItem(
                text = { Text("Copy") },
                leadingIcon = { Icon(Icons.Rounded.ContentCopy, contentDescription = null) },
                onClick = onCopy
            )
            DropdownMenuItem(
                text = { Text("Cut") },
                leadingIcon = { Icon(Icons.Rounded.ContentCut, contentDescription = null) },
                onClick = onCut
            )
            if (isArchive) {
                DropdownMenuItem(
                    text = { Text("Extract Archive Here") },
                    leadingIcon = { Icon(Icons.Rounded.Unarchive, contentDescription = null, tint = MaterialTheme.colorScheme.primary) },
                    onClick = onExtract
                )
            } else {
                DropdownMenuItem(
                    text = { Text("Compress to .zip") },
                    leadingIcon = { Icon(Icons.Rounded.Archive, contentDescription = null) },
                    onClick = onCompress
                )
            }
            DropdownMenuItem(
                text = { Text("Permissions (chmod)") },
                leadingIcon = { Icon(Icons.Rounded.Lock, contentDescription = null) },
                onClick = onPermissions
            )
        }
        HorizontalDivider()
        DropdownMenuItem(
            text = { Text(if (isTrash) "Delete Permanently" else "Move to Trash") },
            leadingIcon = { Icon(Icons.Rounded.Delete, contentDescription = null, tint = Color(0xFFEF5350)) },
            onClick = onDelete
        )
    }
}

private fun fileIconFor(entry: LinuxFileEntry): ImageVector = when {
    entry.isDirectory -> Icons.Rounded.Folder
    entry.extension in setOf("deb", "rpm", "apk", "appimage", "run") -> Icons.Rounded.Archive
    entry.extension in setOf("zip", "gz", "tgz", "tar", "xz") -> Icons.Rounded.FolderZip
    entry.extension == "sh" -> Icons.Rounded.Terminal
    entry.extension in setOf("png", "jpg", "jpeg", "webp", "gif") -> Icons.Rounded.Image
    entry.extension in setOf("mp3", "wav", "ogg", "flac") -> Icons.Rounded.MusicNote
    entry.extension in setOf("mp4", "mkv", "webm") -> Icons.Rounded.Movie
    entry.extension in setOf("kt", "java", "py", "js", "json", "xml", "md", "c", "cpp") -> Icons.Rounded.Code
    else -> Icons.Rounded.Description
}

@Composable
private fun fileTintFor(entry: LinuxFileEntry): Color = when {
    entry.isDirectory -> MaterialTheme.colorScheme.primary
    entry.extension in setOf("deb", "rpm", "apk", "appimage", "run") -> Color(0xFF26A69A)
    entry.extension in setOf("zip", "gz", "tgz", "tar", "xz") -> Color(0xFFFF8F00)
    entry.extension == "sh" -> Color(0xFF43A047)
    entry.extension == "py" -> Color(0xFF1E88E5)
    entry.extension in setOf("png", "jpg", "jpeg", "webp", "gif") -> Color(0xFFAB47BC)
    else -> Color(0xFF607D8B)
}
