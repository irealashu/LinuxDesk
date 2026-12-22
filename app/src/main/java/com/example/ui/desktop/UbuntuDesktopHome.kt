package com.example.ui.desktop

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.horizontalScroll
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
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.ArrowForward
import androidx.compose.material.icons.automirrored.rounded.NoteAdd
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.ContentPaste
import androidx.compose.material.icons.rounded.CreateNewFolder
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material.icons.rounded.Description
import androidx.compose.material.icons.rounded.DragIndicator
import androidx.compose.material.icons.rounded.DriveFileRenameOutline
import androidx.compose.material.icons.rounded.Folder
import androidx.compose.material.icons.rounded.Image
import androidx.compose.material.icons.rounded.Info
import androidx.compose.material.icons.rounded.Memory
import androidx.compose.material.icons.rounded.OpenInNew
import androidx.compose.material.icons.rounded.OpenWith
import androidx.compose.material.icons.rounded.Palette
import androidx.compose.material.icons.rounded.Terminal
import androidx.compose.material.icons.rounded.Tune
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.BiasAlignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shadow
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.zIndex
import com.example.data.local.DesktopItemEntity
import com.example.desktop.FileClipboard
import com.example.desktop.LinuxAppId
import com.example.domain.model.DesktopItemType
import com.example.linux.LinuxFileEntry
import com.example.linux.LinuxFilesystem
import com.example.linux.formatBytes
import com.example.ui.theme.HudDisplayFontFamily
import com.example.ui.theme.HudLightSansFontFamily
import com.example.ui.theme.LocalYaruColors
import com.example.ui.theme.UbuntuOrange
import com.example.ui.theme.UbuntuWallpaper
import kotlin.math.roundToInt

private sealed class DesktopGridTileModel(val id: String, val label: String) {
    data class PersistedShortcut(val entity: DesktopItemEntity) :
        DesktopGridTileModel(entity.id, entity.label)

    data class LiveDesktopFile(val entry: LinuxFileEntry) :
        DesktopGridTileModel("fs_${entry.virtualPath}", entry.name)
}

/**
 * Windows 11 Pro Desktop Canvas + Midnight Dragon HUD:
 * - No left sidebar — full edge-to-edge desktop workspace
 * - Icons arranged in vertical top-to-bottom columns anchored along the LEFT edge (authentic Windows 11 Pro flow)
 * - Midnight Dragon theme displays the centered futuristic uppercase weekday, light geometric date,
 *   and hyphenated clock matching the reference screenshot above the centered white dragon crest
 * - Supports tap-to-launch, interactive drag-to-rearrange, per-icon context menu, and desktop context menu.
 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
fun UbuntuDesktopHome(
    wallpaper: UbuntuWallpaper,
    persistedItems: List<DesktopItemEntity>,
    desktopFiles: List<LinuxFileEntry>,
    timeText: String,
    dateText: String,
    weekdayText: String,
    fullDateText: String,
    kernelRelease: String,
    clipboard: FileClipboard?,
    isLandscape: Boolean,
    onLaunchApp: (LinuxAppId) -> Unit,
    onOpenPath: (String) -> Unit,
    onOpenTerminalAt: (String) -> Unit,
    onCreateFolderOnDesktop: (String) -> Unit,
    onCreateFileOnDesktop: (String) -> Unit,
    onPasteOnDesktop: () -> Unit,
    onRenameFile: (String, String) -> Unit,
    onDeleteFile: (String) -> Unit,
    onMoveGridItem: (String, Int) -> Unit,
    onMoveGridItemToIndex: (String, Int) -> Unit,
    onOpenEngineStatus: () -> Unit,
    modifier: Modifier = Modifier
) {
    val yaru = LocalYaruColors.current
    val density = LocalDensity.current
    var showDesktopMenu by remember { mutableStateOf(false) }
    var rearrangeMode by remember { mutableStateOf(false) }
    var dialogMode by remember { mutableStateOf<String?>(null) }
    var dialogInput by remember { mutableStateOf("") }
    var renameTargetPath by remember { mutableStateOf<String?>(null) }
    var propertiesTile by remember { mutableStateOf<DesktopGridTileModel?>(null) }

    val isMidnightDragon = wallpaper == UbuntuWallpaper.MIDNIGHT_DRAGON

    val gridTiles = remember(persistedItems, desktopFiles) {
        val userPersistedItems = persistedItems.filter {
            !it.isSystemDefault && DesktopItemType.fromName(it.itemType) != DesktopItemType.APP_SHORTCUT
        }
        val persistedPaths = userPersistedItems.map { it.targetPayload }.toSet()
        buildList {
            userPersistedItems.forEach { add(DesktopGridTileModel.PersistedShortcut(it)) }
            desktopFiles
                .filterNot { it.virtualPath in persistedPaths || it.name == "Welcome.md" }
                .forEach { add(DesktopGridTileModel.LiveDesktopFile(it)) }
        }
    }

    BoxWithConstraints(
        modifier = modifier
            .fillMaxSize()
            .combinedClickable(
                interactionSource = remember { androidx.compose.foundation.interaction.MutableInteractionSource() },
                indication = null,
                onClick = { showDesktopMenu = false },
                onLongClick = { showDesktopMenu = true }
            )
            .testTag("ubuntu_desktop_surface")
    ) {
        val availableHeightDp = maxHeight.value
        val iconTileWidthDp = 78f
        val iconTileHeightDp = 88f

        // Windows 11 Pro layout: compute how many vertical icons fit per column cleanly
        val hudTopReserveDp = if (isLandscape) 12f else 164f
        val rowsPerColumn = ((availableHeightDp - hudTopReserveDp - 32f) / iconTileHeightDp)
            .toInt()
            .coerceIn(3, 7)

        val cellWidthPx = with(density) { iconTileWidthDp.dp.toPx() }.roundToInt().coerceAtLeast(100)
        val cellHeightPx = with(density) { iconTileHeightDp.dp.toPx() }.roundToInt().coerceAtLeast(100)

        // 1. Centered Futuristic HUD Clock positioned slightly above vertical center
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp)
                .align(BiasAlignment(horizontalBias = 0f, verticalBias = -0.24f)),
            contentAlignment = Alignment.Center
        ) {
            if (isMidnightDragon) {
                AnuratiHudClock(
                    weekdayText = weekdayText,
                    fullDateText = fullDateText,
                    timeText = timeText,
                    isLandscape = isLandscape
                )
            } else {
                Column(
                    horizontalAlignment = Alignment.CenterHorizontally,
                    modifier = Modifier.testTag("desktop_hero_clock")
                ) {
                    Text(
                        text = timeText,
                        style = TextStyle(
                            fontSize = if (isLandscape) 40.sp else 36.sp,
                            fontWeight = FontWeight.Light,
                            color = Color.White,
                            letterSpacing = (-0.5).sp,
                            shadow = Shadow(Color.Black.copy(alpha = 0.40f), Offset(0f, 2f), 6f)
                        )
                    )
                    Spacer(Modifier.height(2.dp))
                    Text(
                        text = dateText,
                        style = TextStyle(
                            fontSize = 12.sp,
                            color = Color.White.copy(alpha = 0.85f),
                            shadow = Shadow(Color.Black.copy(alpha = 0.45f), Offset(0f, 1f), 4f)
                        ),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.testTag("desktop_date_subtitle")
                    )
                }
            }
        }

        // Rearrange Mode "Done" Floating Pill (Top-Right)
        if (rearrangeMode) {
            Surface(
                shape = RoundedCornerShape(20.dp),
                color = yaru.accent,
                shadowElevation = 6.dp,
                modifier = Modifier
                    .align(Alignment.TopEnd)
                    .padding(top = 12.dp, end = 12.dp)
                    .clickable { rearrangeMode = false }
                    .testTag("desktop_rearrange_done_btn")
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Icon(Icons.Rounded.Check, contentDescription = "Done Rearranging", tint = Color.White, modifier = Modifier.size(16.dp))
                    Spacer(Modifier.width(4.dp))
                    Text("Done", color = Color.White, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
                }
            }
        }

        // 2. Windows 11 Pro Vertical Top-to-Bottom Desktop Icon Columns (Left-Anchored)
        val iconColumns = remember(gridTiles, rowsPerColumn) {
            gridTiles.chunked(rowsPerColumn)
        }

        Row(
            modifier = Modifier
                .align(Alignment.TopStart)
                .fillMaxHeight()
                .padding(
                    start = 8.dp,
                    top = if (isLandscape) 10.dp else 154.dp,
                    end = 8.dp,
                    bottom = 26.dp
                )
                .horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(4.dp),
            verticalAlignment = Alignment.Top
        ) {
            iconColumns.forEachIndexed { colIdx, colTiles ->
                Column(
                    verticalArrangement = Arrangement.spacedBy(4.dp),
                    horizontalAlignment = Alignment.CenterHorizontally
                ) {
                    colTiles.forEachIndexed { rowIdx, tile ->
                        val flatIndex = colIdx * rowsPerColumn + rowIdx
                        DesktopWin11IconItem(
                            tile = tile,
                            gridIndex = flatIndex,
                            rowsPerColumn = rowsPerColumn,
                            cellWidthPx = cellWidthPx,
                            cellHeightPx = cellHeightPx,
                            rearrangeMode = rearrangeMode,
                            accentColor = yaru.accent,
                            onOpen = {
                                if (rearrangeMode) return@DesktopWin11IconItem
                                when (tile) {
                                    is DesktopGridTileModel.PersistedShortcut -> {
                                        when (DesktopItemType.fromName(tile.entity.itemType)) {
                                            DesktopItemType.APP_SHORTCUT -> {
                                                val app = LinuxAppId.entries.firstOrNull { it.name == tile.entity.targetPayload }
                                                if (app != null) onLaunchApp(app)
                                            }
                                            DesktopItemType.FOLDER, DesktopItemType.FILE -> onOpenPath(tile.entity.targetPayload)
                                            DesktopItemType.LINUX_DESKTOP_ENTRY -> onLaunchApp(LinuxAppId.TERMINAL)
                                        }
                                    }
                                    is DesktopGridTileModel.LiveDesktopFile -> onOpenPath(tile.entry.virtualPath)
                                }
                            },
                            onOpenInTerminal = {
                                val dir = when (tile) {
                                    is DesktopGridTileModel.PersistedShortcut -> {
                                        if (tile.entity.targetPayload.startsWith("/")) {
                                            if (DesktopItemType.fromName(tile.entity.itemType) == DesktopItemType.FOLDER) {
                                                tile.entity.targetPayload
                                            } else {
                                                tile.entity.targetPayload.substringBeforeLast('/')
                                            }
                                        } else LinuxFilesystem.DESKTOP_VIRTUAL
                                    }
                                    is DesktopGridTileModel.LiveDesktopFile -> {
                                        if (tile.entry.isDirectory) tile.entry.virtualPath
                                        else LinuxFilesystem.DESKTOP_VIRTUAL
                                    }
                                }
                                onOpenTerminalAt(dir)
                            },
                            onStartRearrange = { rearrangeMode = true },
                            onDropToIndex = { targetIdx ->
                                if (tile is DesktopGridTileModel.PersistedShortcut) {
                                    onMoveGridItemToIndex(tile.entity.id, targetIdx)
                                }
                            },
                            onMoveEarlier = {
                                if (tile is DesktopGridTileModel.PersistedShortcut) {
                                    onMoveGridItem(tile.entity.id, -1)
                                }
                            },
                            onMoveLater = {
                                if (tile is DesktopGridTileModel.PersistedShortcut) {
                                    onMoveGridItem(tile.entity.id, +1)
                                }
                            },
                            onRename = {
                                val path = when (tile) {
                                    is DesktopGridTileModel.PersistedShortcut -> tile.entity.targetPayload.takeIf { it.startsWith("/") }
                                    is DesktopGridTileModel.LiveDesktopFile -> tile.entry.virtualPath
                                }
                                if (path != null) {
                                    renameTargetPath = path
                                    dialogInput = tile.label
                                    dialogMode = "rename"
                                }
                            },
                            onProperties = { propertiesTile = tile },
                            onMoveToTrash = {
                                when (tile) {
                                    is DesktopGridTileModel.LiveDesktopFile -> onDeleteFile(tile.entry.virtualPath)
                                    is DesktopGridTileModel.PersistedShortcut -> {
                                        if (tile.entity.targetPayload.startsWith("/") && !tile.entity.isSystemDefault) {
                                            onDeleteFile(tile.entity.targetPayload)
                                        }
                                    }
                                }
                            }
                        )
                    }
                }
            }
        }

        // Rearrange Mode Bottom Hint (hidden during normal desktop view for a clean wallpaper)
        if (rearrangeMode) {
            Text(
                text = "Drag any desktop icon to reorder • Tap Done when finished",
                color = Color.White.copy(alpha = 0.90f),
                fontSize = 10.sp,
                textAlign = TextAlign.Center,
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .padding(bottom = 6.dp, start = 12.dp, end = 12.dp)
            )
        }

        // Empty-Wallpaper Long-Press Glassmorphic Context Menu
        Box(modifier = Modifier.align(Alignment.Center)) {
            DropdownMenu(
                expanded = showDesktopMenu,
                onDismissRequest = { showDesktopMenu = false }
            ) {
                DropdownMenuItem(
                    text = { Text("New Folder") },
                    leadingIcon = { Icon(Icons.Rounded.CreateNewFolder, contentDescription = null, tint = yaru.accent) },
                    onClick = {
                        showDesktopMenu = false
                        dialogInput = "NewFolder"
                        dialogMode = "folder"
                    }
                )
                DropdownMenuItem(
                    text = { Text("New Document") },
                    leadingIcon = { Icon(Icons.AutoMirrored.Rounded.NoteAdd, contentDescription = null, tint = yaru.accent) },
                    onClick = {
                        showDesktopMenu = false
                        dialogInput = "document.md"
                        dialogMode = "file"
                    }
                )
                DropdownMenuItem(
                    text = { Text("Open in Terminal") },
                    leadingIcon = { Icon(Icons.Rounded.Terminal, contentDescription = null) },
                    onClick = {
                        showDesktopMenu = false
                        onOpenTerminalAt(LinuxFilesystem.DESKTOP_VIRTUAL)
                    }
                )
                if (clipboard != null) {
                    DropdownMenuItem(
                        text = { Text("Paste") },
                        leadingIcon = { Icon(Icons.Rounded.ContentPaste, contentDescription = null, tint = yaru.accent) },
                        onClick = {
                            showDesktopMenu = false
                            onPasteOnDesktop()
                        }
                    )
                }
                HorizontalDivider()
                DropdownMenuItem(
                    text = { Text(if (rearrangeMode) "Finish Rearranging Icons" else "Rearrange Desktop Icons") },
                    leadingIcon = { Icon(Icons.Rounded.OpenWith, contentDescription = null, tint = yaru.accent) },
                    onClick = {
                        showDesktopMenu = false
                        rearrangeMode = !rearrangeMode
                    }
                )
                DropdownMenuItem(
                    text = { Text("Personalize / Theme") },
                    leadingIcon = { Icon(Icons.Rounded.Palette, contentDescription = null) },
                    onClick = {
                        showDesktopMenu = false
                        onLaunchApp(LinuxAppId.SETTINGS)
                    }
                )
                DropdownMenuItem(
                    text = { Text("Display Settings") },
                    leadingIcon = { Icon(Icons.Rounded.Tune, contentDescription = null) },
                    onClick = {
                        showDesktopMenu = false
                        onLaunchApp(LinuxAppId.SETTINGS)
                    }
                )
                DropdownMenuItem(
                    text = { Text("Linux Engine Status") },
                    leadingIcon = { Icon(Icons.Rounded.Memory, contentDescription = null, tint = yaru.accent) },
                    onClick = {
                        showDesktopMenu = false
                        onOpenEngineStatus()
                    }
                )
            }
        }
    }

    if (dialogMode != null) {
        val title = when (dialogMode) {
            "folder" -> "New Folder on Desktop"
            "file" -> "New Document on Desktop"
            else -> "Rename Item"
        }
        AlertDialog(
            onDismissRequest = { dialogMode = null },
            title = { Text(title) },
            text = {
                OutlinedTextField(
                    value = dialogInput,
                    onValueChange = { dialogInput = it },
                    singleLine = true,
                    label = { Text("Name") }
                )
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        val name = dialogInput.trim()
                        if (name.isNotEmpty()) {
                            when (dialogMode) {
                                "folder" -> onCreateFolderOnDesktop(name)
                                "file" -> onCreateFileOnDesktop(name)
                                "rename" -> renameTargetPath?.let { onRenameFile(it, name) }
                            }
                        }
                        dialogMode = null
                    }
                ) { Text("Confirm") }
            },
            dismissButton = {
                TextButton(onClick = { dialogMode = null }) { Text("Cancel") }
            }
        )
    }

    propertiesTile?.let { tile ->
        AlertDialog(
            onDismissRequest = { propertiesTile = null },
            title = { Text(tile.label) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    when (tile) {
                        is DesktopGridTileModel.PersistedShortcut -> {
                            Text("Type: ${tile.entity.itemType}")
                            Text("Target: ${tile.entity.targetPayload}")
                            Text("Slot: #${tile.entity.gridOrder + 1}")
                        }
                        is DesktopGridTileModel.LiveDesktopFile -> {
                            Text("Path: ${tile.entry.virtualPath}")
                            Text("Permissions: ${tile.entry.permissions}")
                            Text("Size: ${formatBytes(tile.entry.sizeBytes)}")
                        }
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = { propertiesTile = null }) { Text("Close") }
            }
        )
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun DesktopWin11IconItem(
    tile: DesktopGridTileModel,
    gridIndex: Int,
    rowsPerColumn: Int,
    cellWidthPx: Int,
    cellHeightPx: Int,
    rearrangeMode: Boolean,
    accentColor: Color,
    onOpen: () -> Unit,
    onOpenInTerminal: () -> Unit,
    onStartRearrange: () -> Unit,
    onDropToIndex: (Int) -> Unit,
    onMoveEarlier: () -> Unit,
    onMoveLater: () -> Unit,
    onRename: () -> Unit,
    onProperties: () -> Unit,
    onMoveToTrash: () -> Unit
) {
    var menuExpanded by remember { mutableStateOf(false) }
    var isDragging by remember { mutableStateOf(false) }
    var dragOffsetX by remember { mutableFloatStateOf(0f) }
    var dragOffsetY by remember { mutableFloatStateOf(0f) }

    val canDrag = rearrangeMode && tile is DesktopGridTileModel.PersistedShortcut

    Box(
        contentAlignment = Alignment.Center,
        modifier = Modifier
            .width(76.dp)
            .zIndex(if (isDragging) 20f else 0f)
            .graphicsLayer {
                translationX = dragOffsetX
                translationY = dragOffsetY
                scaleX = if (isDragging) 1.08f else 1f
                scaleY = if (isDragging) 1.08f else 1f
            }
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(8.dp))
                .then(
                    if (canDrag) {
                        Modifier
                            .background(Color.White.copy(alpha = if (isDragging) 0.18f else 0.08f))
                            .border(
                                width = 1.dp,
                                color = if (isDragging) accentColor else Color.White.copy(alpha = 0.28f),
                                shape = RoundedCornerShape(8.dp)
                            )
                            .pointerInput(tile.id, gridIndex, rowsPerColumn, cellWidthPx, cellHeightPx) {
                                detectDragGestures(
                                    onDragStart = { isDragging = true },
                                    onDragCancel = {
                                        isDragging = false
                                        dragOffsetX = 0f
                                        dragOffsetY = 0f
                                    },
                                    onDragEnd = {
                                        val colShift = (dragOffsetX / cellWidthPx.toFloat()).roundToInt()
                                        val rowShift = (dragOffsetY / cellHeightPx.toFloat()).roundToInt()
                                        val targetIdx = (gridIndex + rowShift + (colShift * rowsPerColumn)).coerceAtLeast(0)
                                        isDragging = false
                                        dragOffsetX = 0f
                                        dragOffsetY = 0f
                                        if (targetIdx != gridIndex) {
                                            onDropToIndex(targetIdx)
                                        }
                                    },
                                    onDrag = { change, amount ->
                                        change.consume()
                                        dragOffsetX += amount.x
                                        dragOffsetY += amount.y
                                    }
                                )
                            }
                    } else {
                        Modifier.combinedClickable(
                            onClick = onOpen,
                            onLongClick = { menuExpanded = true }
                        )
                    }
                )
                .padding(vertical = 6.dp, horizontal = 4.dp)
                .testTag("desktop_item_${tile.id}"),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Box {
                when (tile) {
                    is DesktopGridTileModel.PersistedShortcut -> {
                        val isThemeShortcut = tile.entity.iconKey == "THEME" || tile.entity.id == "desk_theme"
                        val matchedApp = LinuxAppId.entries.firstOrNull { it.name == tile.entity.iconKey }
                        when {
                            isThemeShortcut -> ThemeDesktopSquircle()
                            matchedApp != null -> UbuntuAppBadge(appId = matchedApp, size = 46.dp, cornerRadius = 10.dp)
                            else -> {
                                val baseColor = Color(tile.entity.badgeColorHex)
                                val icon = when (tile.entity.iconKey) {
                                    "FOLDER" -> Icons.Rounded.Folder
                                    "MARKDOWN" -> Icons.Rounded.Description
                                    else -> Icons.Rounded.Description
                                }
                                DesktopCustomSquircle(baseColor, icon, tile.label)
                            }
                        }
                    }
                    is DesktopGridTileModel.LiveDesktopFile -> {
                        val isImg = tile.entry.extension in setOf("png", "jpg", "jpeg", "webp")
                        val bgColor = when {
                            tile.entry.isDirectory -> Color(0xFFE0A82E) // Windows 11 Pro warm amber folder
                            tile.entry.extension == "sh" -> Color(0xFF2E7D32)
                            isImg -> Color(0xFF8E24AA)
                            else -> Color(0xFF37474F)
                        }
                        val icon = when {
                            tile.entry.isDirectory -> Icons.Rounded.Folder
                            isImg -> Icons.Rounded.Image
                            else -> Icons.Rounded.Description
                        }
                        DesktopCustomSquircle(bgColor, icon, tile.label)
                    }
                }

                if (canDrag) {
                    Icon(
                        imageVector = Icons.Rounded.DragIndicator,
                        contentDescription = "Drag Icon",
                        tint = Color.White,
                        modifier = Modifier
                            .align(Alignment.TopEnd)
                            .size(15.dp)
                            .clip(RoundedCornerShape(4.dp))
                            .background(accentColor)
                    )
                }
            }

            Spacer(Modifier.height(5.dp))
            Text(
                text = tile.label,
                style = TextStyle(
                    fontSize = 11.sp,
                    fontWeight = FontWeight.Medium,
                    color = Color.White,
                    shadow = Shadow(Color.Black.copy(alpha = 0.85f), Offset(0f, 1.5f), 4f)
                ),
                textAlign = TextAlign.Center,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis
            )
        }

        DropdownMenu(
            expanded = menuExpanded,
            onDismissRequest = { menuExpanded = false }
        ) {
            DropdownMenuItem(
                text = { Text("Open") },
                leadingIcon = { Icon(Icons.Rounded.OpenInNew, contentDescription = null, tint = accentColor) },
                onClick = { menuExpanded = false; onOpen() }
            )
            DropdownMenuItem(
                text = { Text("Open in Terminal") },
                leadingIcon = { Icon(Icons.Rounded.Terminal, contentDescription = null) },
                onClick = { menuExpanded = false; onOpenInTerminal() }
            )
            if (tile is DesktopGridTileModel.PersistedShortcut) {
                DropdownMenuItem(
                    text = { Text("Drag to Rearrange") },
                    leadingIcon = { Icon(Icons.Rounded.OpenWith, contentDescription = null, tint = accentColor) },
                    onClick = { menuExpanded = false; onStartRearrange() }
                )
                DropdownMenuItem(
                    text = { Text("Move Up / Earlier") },
                    leadingIcon = { Icon(Icons.AutoMirrored.Rounded.ArrowBack, contentDescription = null) },
                    onClick = { menuExpanded = false; onMoveEarlier() }
                )
                DropdownMenuItem(
                    text = { Text("Move Down / Later") },
                    leadingIcon = { Icon(Icons.AutoMirrored.Rounded.ArrowForward, contentDescription = null) },
                    onClick = { menuExpanded = false; onMoveLater() }
                )
            }
            if (tile is DesktopGridTileModel.LiveDesktopFile) {
                DropdownMenuItem(
                    text = { Text("Rename") },
                    leadingIcon = { Icon(Icons.Rounded.DriveFileRenameOutline, contentDescription = null) },
                    onClick = { menuExpanded = false; onRename() }
                )
                DropdownMenuItem(
                    text = { Text("Move to Trash") },
                    leadingIcon = { Icon(Icons.Rounded.Delete, contentDescription = null, tint = Color(0xFFEF5350)) },
                    onClick = { menuExpanded = false; onMoveToTrash() }
                )
            }
            DropdownMenuItem(
                text = { Text("Properties") },
                leadingIcon = { Icon(Icons.Rounded.Info, contentDescription = null) },
                onClick = { menuExpanded = false; onProperties() }
            )
        }
    }
}

@Composable
private fun ThemeDesktopSquircle() {
    val shape = RoundedCornerShape(10.dp)
    Box(
        modifier = Modifier
            .size(46.dp)
            .clip(shape)
            .background(
                Brush.linearGradient(
                    listOf(Color(0xFF38BDF8), Color(0xFF3B82F6), Color(0xFF1E3A8A))
                )
            )
            .border(0.75.dp, Color.White.copy(alpha = 0.28f), shape),
        contentAlignment = Alignment.Center
    ) {
        Icon(
            imageVector = Icons.Rounded.Palette,
            contentDescription = "Theme",
            tint = Color.White,
            modifier = Modifier.size(25.dp)
        )
    }
}

@Composable
private fun DesktopCustomSquircle(
    baseColor: Color,
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    contentDescription: String
) {
    val shape = RoundedCornerShape(10.dp)
    Box(
        modifier = Modifier
            .size(46.dp)
            .clip(shape)
            .background(
                Brush.linearGradient(
                    listOf(
                        baseColor,
                        baseColor.copy(
                            red = (baseColor.red * 0.78f).coerceIn(0f, 1f),
                            green = (baseColor.green * 0.78f).coerceIn(0f, 1f),
                            blue = (baseColor.blue * 0.78f).coerceIn(0f, 1f)
                        )
                    )
                )
            )
            .border(0.75.dp, Color.White.copy(alpha = 0.22f), shape),
        contentAlignment = Alignment.Center
    ) {
        Icon(
            imageVector = icon,
            contentDescription = contentDescription,
            tint = Color.White,
            modifier = Modifier.size(25.dp)
        )
    }
}
