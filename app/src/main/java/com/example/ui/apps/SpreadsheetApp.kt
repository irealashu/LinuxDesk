package com.example.ui.apps

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowLeft
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowRight
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.KeyboardArrowDown
import androidx.compose.material.icons.rounded.KeyboardArrowUp
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.linux.LinuxFilesystem
import com.example.ui.theme.MonoFontFamily
import java.io.File

/**
 * Complete Windows Excel-style Desktop Spreadsheet:
 * - Always opens completely BLANK (Book1 / Sheet1, 26 cols A..Z x 100 rows) unless a specific CSV/workbook file was opened.
 * - Full Home / Formulas / Data / File Ribbon, Undo/Redo, Cut/Copy/Paste, Bold/Italic/Underline/Align/Fill/Number Formats,
 *   AutoSum + 30+ Excel formulas + cross-sheet refs, Insert/Delete Row & Column, Sort A-Z/Z-A, Freeze Row 1,
 *   Find & Replace, Multi-Sheet tabs, and live Excel Status Bar.
 */
@Composable
fun SpreadsheetApp(
    filesystem: LinuxFilesystem,
    initialFilePath: String?,
    onFilesChanged: () -> Unit,
    onNotify: (String, String) -> Unit,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    var sheets by remember { mutableStateOf(listOf(SheetData("Sheet1"))) }
    var activeSheetIndex by remember { mutableIntStateOf(0) }
    var selectedCell by remember { mutableStateOf("A1") }
    var activeFileName by remember { mutableStateOf("Book1") }
    var isDirty by remember { mutableStateOf(false) }

    var activeRibbonTab by remember { mutableStateOf(RibbonTab.HOME) }
    var colWidthDp by remember { mutableIntStateOf(104) }
    var clipboardPair by remember { mutableStateOf<Pair<String, CellStyle>?>(null) }

    val undoStack = remember { mutableStateListOf<List<SheetData>>() }
    val redoStack = remember { mutableStateListOf<List<SheetData>>() }

    var showOpenDialog by remember { mutableStateOf(false) }
    var showSaveDialog by remember { mutableStateOf(false) }
    var saveNameInput by remember { mutableStateOf("Book1") }
    var showFindBar by remember { mutableStateOf(false) }
    var findQuery by remember { mutableStateOf("") }
    var replaceText by remember { mutableStateOf("") }
    var findCursor by remember { mutableIntStateOf(0) }
    var renameSheetIndex by remember { mutableStateOf<Int?>(null) }
    var renameSheetInput by remember { mutableStateOf("") }

    val safeIndex = activeSheetIndex.coerceIn(0, sheets.lastIndex.coerceAtLeast(0))
    val activeSheet = sheets[safeIndex]
    val allSheetsMap = remember(sheets) { sheets.associate { it.name to it.cells } }

    fun pushUndoSnapshot() {
        undoStack.add(sheets)
        if (undoStack.size > 50) undoStack.removeAt(0)
        redoStack.clear()
    }

    fun mutateActiveSheet(recordUndo: Boolean = true, transform: (SheetData) -> SheetData) {
        if (recordUndo) pushUndoSnapshot()
        sheets = sheets.mapIndexed { idx, s -> if (idx == safeIndex) transform(s) else s }
        isDirty = true
    }

    fun loadFileIntoWorkbook(file: File) {
        if (!file.exists() || !file.isFile) return
        val content = runCatching { file.readText() }.getOrDefault("")
        undoStack.clear()
        redoStack.clear()
        if (file.extension.equals("lxsheet", ignoreCase = true)) {
            sheets = SpreadsheetEngine.workbookFromJson(content)
        } else {
            sheets = listOf(SheetData(name = "Sheet1", cells = SpreadsheetEngine.fromCsv(content)))
        }
        activeSheetIndex = 0
        selectedCell = "A1"
        activeFileName = file.nameWithoutExtension
        saveNameInput = file.nameWithoutExtension
        isDirty = false
    }

    LaunchedEffect(initialFilePath) {
        if (!initialFilePath.isNullOrBlank()) {
            loadFileIntoWorkbook(filesystem.resolveToRealFile(initialFilePath))
        }
    }

    val csvImportLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument()
    ) { uri ->
        if (uri != null) {
            runCatching {
                context.contentResolver.openInputStream(uri)?.bufferedReader()?.use { it.readText() }
            }.getOrNull()?.let { text ->
                pushUndoSnapshot()
                sheets = listOf(SheetData("Sheet1", cells = SpreadsheetEngine.fromCsv(text)))
                activeSheetIndex = 0
                selectedCell = "A1"
                activeFileName = "Imported"
                isDirty = true
                onNotify("CSV Imported", "Loaded CSV into blank workbook")
            }
        }
    }

    fun moveSelection(dRow: Int, dCol: Int) {
        val (r, c) = SpreadsheetEngine.parseCellId(selectedCell) ?: (0 to 0)
        val nr = (r + dRow).coerceIn(0, SpreadsheetEngine.MAX_ROWS - 1)
        val nc = (c + dCol).coerceIn(0, SpreadsheetEngine.MAX_COLS - 1)
        selectedCell = SpreadsheetEngine.cellId(nr, nc)
    }

    fun saveAs(asWorkbook: Boolean) {
        val base = saveNameInput.trim()
            .removeSuffix(".csv")
            .removeSuffix(".lxsheet")
            .ifBlank { "Book1" }
        val ext = if (asWorkbook) "lxsheet" else "csv"
        val target = File(filesystem.documentsDir, "$base.$ext")
        val payload = if (asWorkbook) SpreadsheetEngine.workbookToJson(sheets) else SpreadsheetEngine.toCsv(activeSheet.cells)
        runCatching { target.writeText(payload) }
        activeFileName = base
        isDirty = false
        showSaveDialog = false
        onFilesChanged()
        onNotify("Saved", "~/Documents/$base.$ext")
    }

    val accent = MaterialTheme.colorScheme.primary
    val hScroll = rememberScrollState()
    val activeRawValue = activeSheet.cells[selectedCell].orEmpty()
    val activeStyle = activeSheet.styles[selectedCell] ?: CellStyle()
    val (selRow, selCol) = SpreadsheetEngine.parseCellId(selectedCell) ?: (0 to 0)

    val findMatches = remember(findQuery, activeSheet.cells) {
        if (findQuery.isBlank()) emptyList()
        else activeSheet.cells.entries
            .filter { it.value.contains(findQuery, ignoreCase = true) }
            .map { it.key }
            .sortedBy { k -> SpreadsheetEngine.parseCellId(k)?.let { it.first * 100 + it.second } ?: 0 }
    }

    // Live sheet stats for Excel bottom status bar
    val sheetStats = remember(activeSheet.cells, allSheetsMap, activeSheet.name) {
        val nums = activeSheet.cells.keys.mapNotNull { key ->
            val raw = activeSheet.cells[key]?.trim().orEmpty()
            if (raw.isEmpty()) null
            else SpreadsheetEngine.evaluateCell(key, activeSheet.cells, allSheetsMap, activeSheet.name).asDoubleOrNull()
        }
        Triple(activeSheet.cells.size, nums.sum(), if (nums.isEmpty()) 0.0 else nums.sum() / nums.size)
    }

    Column(
        modifier = modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background)
            .testTag("spreadsheet_app")
    ) {
        // 1. Windows Excel-Style Tabbed Ribbon
        SpreadsheetRibbon(
            activeTab = activeRibbonTab,
            onSelectTab = { activeRibbonTab = it },
            fileName = activeFileName,
            isDirty = isDirty,
            canUndo = undoStack.isNotEmpty(),
            canRedo = redoStack.isNotEmpty(),
            hasClipboard = clipboardPair != null,
            currentStyle = activeStyle,
            frozenHeaderRow = activeSheet.frozenHeaderRow,
            colWidthDp = colWidthDp,
            onUndo = {
                if (undoStack.isNotEmpty()) {
                    redoStack.add(sheets)
                    sheets = undoStack.removeAt(undoStack.lastIndex)
                }
            },
            onRedo = {
                if (redoStack.isNotEmpty()) {
                    undoStack.add(sheets)
                    sheets = redoStack.removeAt(redoStack.lastIndex)
                }
            },
            onCut = {
                clipboardPair = activeRawValue to activeStyle
                mutateActiveSheet { s ->
                    s.copy(cells = s.cells - selectedCell, styles = s.styles - selectedCell)
                }
            },
            onCopy = {
                clipboardPair = activeRawValue to activeStyle
                onNotify("Copied", "Copied cell $selectedCell")
            },
            onPaste = {
                clipboardPair?.let { (v, st) ->
                    mutateActiveSheet { s ->
                        val nextCells = if (v.isEmpty()) s.cells - selectedCell else s.cells + (selectedCell to v)
                        val nextStyles = if (st.isDefault) s.styles - selectedCell else s.styles + (selectedCell to st)
                        s.copy(cells = nextCells, styles = nextStyles)
                    }
                }
            },
            onUpdateStyle = { transform ->
                mutateActiveSheet { s ->
                    val next = transform(s.styles[selectedCell] ?: CellStyle())
                    val map = if (next.isDefault) s.styles - selectedCell else s.styles + (selectedCell to next)
                    s.copy(styles = map)
                }
            },
            onAutoSum = {
                val formula = SpreadsheetEngine.buildAutoSumFormula(selectedCell, activeSheet.cells)
                mutateActiveSheet { s -> s.copy(cells = s.cells + (selectedCell to formula)) }
            },
            onInsertFormulaTemplate = { tpl ->
                mutateActiveSheet { s -> s.copy(cells = s.cells + (selectedCell to tpl)) }
            },
            onInsertRow = { mutateActiveSheet { SpreadsheetEngine.insertRow(it, selRow) } },
            onDeleteRow = { mutateActiveSheet { SpreadsheetEngine.deleteRow(it, selRow) } },
            onInsertCol = { mutateActiveSheet { SpreadsheetEngine.insertColumn(it, selCol) } },
            onDeleteCol = { mutateActiveSheet { SpreadsheetEngine.deleteColumn(it, selCol) } },
            onSortAsc = { mutateActiveSheet { SpreadsheetEngine.sortByColumn(it, selCol, ascending = true) } },
            onSortDesc = { mutateActiveSheet { SpreadsheetEngine.sortByColumn(it, selCol, ascending = false) } },
            onToggleFreezeHeader = { mutateActiveSheet(recordUndo = false) { it.copy(frozenHeaderRow = !it.frozenHeaderRow) } },
            onToggleFindBar = { showFindBar = !showFindBar },
            onCycleColWidth = { colWidthDp = when (colWidthDp) { 80 -> 104; 104 -> 136; else -> 80 } },
            onNewBlankWorkbook = {
                pushUndoSnapshot()
                sheets = listOf(SheetData("Sheet1"))
                activeSheetIndex = 0
                selectedCell = "A1"
                activeFileName = "Book1"
                saveNameInput = "Book1"
                isDirty = false
                onNotify("New Workbook", "Opened blank Sheet1")
            },
            onOpenLocalDialog = { showOpenDialog = true },
            onImportSafCsv = { csvImportLauncher.launch(arrayOf("text/*", "application/csv", "*/*")) },
            onSaveWorkbook = {
                saveNameInput = activeFileName
                if (sheets.size > 1 || activeSheet.styles.isNotEmpty()) saveAs(asWorkbook = true)
                else saveAs(asWorkbook = false)
            },
            onSaveAsDialog = {
                saveNameInput = activeFileName
                showSaveDialog = true
            },
            onClearCell = {
                mutateActiveSheet { s -> s.copy(cells = s.cells - selectedCell, styles = s.styles - selectedCell) }
            },
            onClearSheet = {
                mutateActiveSheet { s -> s.copy(cells = emptyMap(), styles = emptyMap()) }
            }
        )

        if (showFindBar) {
            FindReplaceStrip(
                findQuery = findQuery,
                replaceText = replaceText,
                matchCount = findMatches.size,
                onFindChange = { findQuery = it; findCursor = 0 },
                onReplaceChange = { replaceText = it },
                onFindNext = {
                    if (findMatches.isNotEmpty()) {
                        selectedCell = findMatches[findCursor % findMatches.size]
                        findCursor++
                    }
                },
                onReplaceAll = {
                    if (findQuery.isNotEmpty()) {
                        var replaced = 0
                        mutateActiveSheet { s ->
                            val updated = s.cells.mapValues { (_, v) ->
                                if (v.contains(findQuery, ignoreCase = true)) {
                                    replaced++
                                    v.replace(findQuery, replaceText, ignoreCase = true)
                                } else v
                            }
                            s.copy(cells = updated)
                        }
                        onNotify("Replaced", "Updated $replaced cells")
                    }
                },
                onClose = { showFindBar = false }
            )
        }

        // 2. Formula Bar + Directional Cell Navigation
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .background(MaterialTheme.colorScheme.surface)
                .padding(horizontal = 8.dp, vertical = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            Box(
                modifier = Modifier
                    .clip(RoundedCornerShape(6.dp))
                    .background(accent.copy(alpha = 0.18f))
                    .padding(horizontal = 9.dp, vertical = 6.dp)
            ) {
                Text(selectedCell, fontFamily = MonoFontFamily, fontWeight = FontWeight.Bold, fontSize = 12.sp, color = accent)
            }
            Text("fx", fontFamily = MonoFontFamily, fontWeight = FontWeight.Bold, fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
            Box(
                modifier = Modifier
                    .weight(1f)
                    .clip(RoundedCornerShape(8.dp))
                    .background(MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.55f))
                    .border(0.75.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.45f), RoundedCornerShape(8.dp))
                    .padding(horizontal = 10.dp, vertical = 8.dp)
            ) {
                if (activeRawValue.isEmpty()) {
                    Text(
                        text = "Enter value or =formula",
                        fontSize = 12.sp,
                        color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.55f)
                    )
                }
                BasicTextField(
                    value = activeRawValue,
                    onValueChange = { next ->
                        mutateActiveSheet(recordUndo = activeRawValue.isEmpty() != next.isEmpty()) { s ->
                            val nextCells = if (next.isEmpty()) s.cells - selectedCell else s.cells + (selectedCell to next)
                            s.copy(cells = nextCells)
                        }
                    },
                    singleLine = true,
                    textStyle = TextStyle(
                        color = MaterialTheme.colorScheme.onSurface,
                        fontFamily = MonoFontFamily,
                        fontSize = 13.sp
                    ),
                    cursorBrush = SolidColor(accent),
                    keyboardOptions = KeyboardOptions(imeAction = ImeAction.Next),
                    keyboardActions = KeyboardActions(onNext = { moveSelection(1, 0) }),
                    modifier = Modifier.fillMaxWidth().testTag("sheet_formula_input")
                )
            }
            IconButton(onClick = { moveSelection(0, -1) }) {
                Icon(Icons.AutoMirrored.Rounded.KeyboardArrowLeft, contentDescription = "Cell Left", modifier = Modifier.size(18.dp))
            }
            IconButton(onClick = { moveSelection(0, 1) }) {
                Icon(Icons.AutoMirrored.Rounded.KeyboardArrowRight, contentDescription = "Cell Right", modifier = Modifier.size(18.dp))
            }
            IconButton(onClick = { moveSelection(-1, 0) }) {
                Icon(Icons.Rounded.KeyboardArrowUp, contentDescription = "Cell Up", modifier = Modifier.size(18.dp))
            }
            IconButton(onClick = { moveSelection(1, 0) }) {
                Icon(Icons.Rounded.KeyboardArrowDown, contentDescription = "Cell Down", modifier = Modifier.size(18.dp))
            }
        }

        HorizontalDivider(color = MaterialTheme.colorScheme.outline.copy(alpha = 0.35f))

        // 3. Virtualized 26x100 Spreadsheet Grid (Sticky Column Headers + Optional Frozen Row 1)
        Column(
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth()
                .horizontalScroll(hScroll)
        ) {
            // Sticky Column Header Row (A..Z)
            Row(modifier = Modifier.background(MaterialTheme.colorScheme.surfaceVariant)) {
                Box(
                    modifier = Modifier
                        .width(44.dp)
                        .height(30.dp)
                        .border(0.5.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.4f)),
                    contentAlignment = Alignment.Center
                ) {
                    Text("", fontSize = 11.sp)
                }
                for (c in 0 until SpreadsheetEngine.MAX_COLS) {
                    val letter = SpreadsheetEngine.colLetter(c)
                    val isColSelected = c == selCol
                    Box(
                        modifier = Modifier
                            .width(colWidthDp.dp)
                            .height(30.dp)
                            .background(if (isColSelected) accent.copy(alpha = 0.18f) else MaterialTheme.colorScheme.surfaceVariant)
                            .border(0.5.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.4f))
                            .clickable { selectedCell = SpreadsheetEngine.cellId(selRow, c) },
                        contentAlignment = Alignment.Center
                    ) {
                        Text(
                            text = letter,
                            fontWeight = FontWeight.Bold,
                            fontSize = 12.sp,
                            color = if (isColSelected) accent else MaterialTheme.colorScheme.onSurface
                        )
                    }
                }
            }

            // Optional Frozen Header Row 1
            if (activeSheet.frozenHeaderRow) {
                SpreadsheetGridRow(
                    rowIndex = 0,
                    selectedCell = selectedCell,
                    selRow = selRow,
                    colWidthDp = colWidthDp,
                    sheet = activeSheet,
                    allSheetsMap = allSheetsMap,
                    accent = accent,
                    onSelectCell = { selectedCell = it }
                )
                HorizontalDivider(thickness = 1.5.dp, color = accent.copy(alpha = 0.65f))
            }

            // Virtualized Rows (1..100 or 2..100 if Row 1 frozen)
            val startRowIdx = if (activeSheet.frozenHeaderRow) 1 else 0
            LazyColumn(modifier = Modifier.weight(1f)) {
                items(
                    count = SpreadsheetEngine.MAX_ROWS - startRowIdx,
                    key = { offset -> startRowIdx + offset }
                ) { offset ->
                    val r = startRowIdx + offset
                    SpreadsheetGridRow(
                        rowIndex = r,
                        selectedCell = selectedCell,
                        selRow = selRow,
                        colWidthDp = colWidthDp,
                        sheet = activeSheet,
                        allSheetsMap = allSheetsMap,
                        accent = accent,
                        onSelectCell = { selectedCell = it }
                    )
                }
            }
        }

        HorizontalDivider(color = MaterialTheme.colorScheme.outline.copy(alpha = 0.35f))

        // 4. Multi-Sheet Tabs Bar (Sheet1, Sheet2, +)
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .background(MaterialTheme.colorScheme.surface)
                .horizontalScroll(rememberScrollState())
                .padding(horizontal = 8.dp, vertical = 2.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            IconButton(
                onClick = {
                    val nextNum = sheets.size + 1
                    var candidate = "Sheet$nextNum"
                    var suffix = nextNum
                    while (sheets.any { it.name.equals(candidate, ignoreCase = true) }) {
                        suffix++
                        candidate = "Sheet$suffix"
                    }
                    pushUndoSnapshot()
                    sheets = sheets + SheetData(candidate)
                    activeSheetIndex = sheets.lastIndex
                    selectedCell = "A1"
                    isDirty = true
                },
                modifier = Modifier.testTag("sheet_add_tab_btn")
            ) {
                Icon(Icons.Rounded.Add, contentDescription = "Add Sheet", tint = accent, modifier = Modifier.size(18.dp))
            }
            sheets.forEachIndexed { idx, sheet ->
                val selected = idx == safeIndex
                Row(
                    modifier = Modifier
                        .minimumInteractiveComponentSize()
                        .clip(RoundedCornerShape(8.dp))
                        .background(if (selected) accent.copy(alpha = 0.16f) else MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.5f))
                        .border(
                            width = if (selected) 1.dp else 0.5.dp,
                            color = if (selected) accent else MaterialTheme.colorScheme.outline.copy(alpha = 0.3f),
                            shape = RoundedCornerShape(8.dp)
                        )
                        .clickable {
                            if (selected) {
                                renameSheetIndex = idx
                                renameSheetInput = sheet.name
                            } else {
                                activeSheetIndex = idx
                                selectedCell = "A1"
                            }
                        }
                        .padding(horizontal = 10.dp, vertical = 6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    Text(
                        text = sheet.name,
                        fontSize = 12.sp,
                        fontWeight = if (selected) FontWeight.Bold else FontWeight.Normal,
                        color = if (selected) accent else MaterialTheme.colorScheme.onSurface
                    )
                    if (sheets.size > 1 && selected) {
                        Icon(
                            imageVector = Icons.Rounded.Close,
                            contentDescription = "Delete Sheet",
                            tint = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier
                                .size(14.dp)
                                .clickable {
                                    pushUndoSnapshot()
                                    sheets = sheets.filterIndexed { i, _ -> i != idx }
                                    activeSheetIndex = (idx - 1).coerceAtLeast(0)
                                    isDirty = true
                                }
                        )
                    }
                }
            }
        }

        // 5. Excel-Style Bottom Status Bar
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .background(MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.65f))
                .padding(horizontal = 12.dp, vertical = 4.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = "Ready • ${activeSheet.name}!$selectedCell",
                fontFamily = MonoFontFamily,
                fontSize = 10.sp,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            Text(
                text = "Count: ${sheetStats.first}   Sum: ${SpreadsheetEngine.formatRawNumber(sheetStats.second)}   Avg: ${SpreadsheetEngine.formatRawNumber(sheetStats.third)}",
                fontFamily = MonoFontFamily,
                fontSize = 10.sp,
                color = accent,
                fontWeight = FontWeight.SemiBold,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
    }

    if (showSaveDialog) {
        SpreadsheetSaveDialog(
            fileName = saveNameInput,
            onFileNameChange = { saveNameInput = it },
            onDismiss = { showSaveDialog = false },
            onSaveCsv = { saveAs(asWorkbook = false) },
            onSaveWorkbook = { saveAs(asWorkbook = true) }
        )
    }

    if (showOpenDialog) {
        val localFiles = remember(showOpenDialog) {
            filesystem.documentsDir.listFiles { f ->
                f.isFile && (f.extension.equals("csv", true) || f.extension.equals("lxsheet", true))
            }?.sortedByDescending { it.lastModified() }.orEmpty()
        }
        SpreadsheetOpenDialog(
            files = localFiles,
            onDismiss = { showOpenDialog = false },
            onSelectFile = { f ->
                loadFileIntoWorkbook(f)
                showOpenDialog = false
                onNotify("Opened", f.name)
            }
        )
    }

    renameSheetIndex?.let { idx ->
        AlertDialog(
            onDismissRequest = { renameSheetIndex = null },
            title = { Text("Rename Sheet") },
            text = {
                OutlinedTextField(
                    value = renameSheetInput,
                    onValueChange = { renameSheetInput = it },
                    label = { Text("Sheet Name") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
            },
            confirmButton = {
                Button(onClick = {
                    val clean = renameSheetInput.trim().replace("!", "").ifBlank { "Sheet${idx + 1}" }
                    sheets = sheets.mapIndexed { i, s -> if (i == idx) s.copy(name = clean) else s }
                    isDirty = true
                    renameSheetIndex = null
                }) { Text("Rename") }
            },
            dismissButton = { TextButton(onClick = { renameSheetIndex = null }) { Text("Cancel") } }
        )
    }
}

@Composable
private fun SpreadsheetGridRow(
    rowIndex: Int,
    selectedCell: String,
    selRow: Int,
    colWidthDp: Int,
    sheet: SheetData,
    allSheetsMap: Map<String, Map<String, String>>,
    accent: Color,
    onSelectCell: (String) -> Unit
) {
    val isRowSelected = rowIndex == selRow
    Row {
        Box(
            modifier = Modifier
                .width(44.dp)
                .height(34.dp)
                .background(if (isRowSelected) accent.copy(alpha = 0.16f) else MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.65f))
                .border(0.5.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.35f))
                .clickable { onSelectCell(SpreadsheetEngine.cellId(rowIndex, 0)) },
            contentAlignment = Alignment.Center
        ) {
            Text(
                text = (rowIndex + 1).toString(),
                fontSize = 11.sp,
                fontFamily = MonoFontFamily,
                color = if (isRowSelected) accent else MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
        for (c in 0 until SpreadsheetEngine.MAX_COLS) {
            val id = SpreadsheetEngine.cellId(rowIndex, c)
            val isSelected = id == selectedCell
            val style = sheet.styles[id] ?: CellStyle()
            val display = SpreadsheetEngine.evaluateDisplay(id, sheet.cells, style, allSheetsMap, sheet.name)
            val isError = display.startsWith("#")
            val isNumeric = display.replace("$", "").replace(",", "").replace("%", "").toDoubleOrNull() != null
            val alignment = when (style.align) {
                CellAlign.LEFT -> Alignment.CenterStart
                CellAlign.CENTER -> Alignment.Center
                CellAlign.RIGHT -> Alignment.CenterEnd
                CellAlign.AUTO -> if (isNumeric) Alignment.CenterEnd else Alignment.CenterStart
            }
            val textAlign = when (style.align) {
                CellAlign.LEFT -> TextAlign.Start
                CellAlign.CENTER -> TextAlign.Center
                CellAlign.RIGHT -> TextAlign.End
                CellAlign.AUTO -> if (isNumeric) TextAlign.End else TextAlign.Start
            }
            val bgColor = when {
                isSelected -> accent.copy(alpha = 0.18f)
                style.bgColorArgb != null -> Color(style.bgColorArgb.toInt())
                else -> MaterialTheme.colorScheme.background
            }
            Box(
                modifier = Modifier
                    .width(colWidthDp.dp)
                    .height(34.dp)
                    .background(bgColor)
                    .border(
                        width = if (isSelected) 1.75.dp else 0.5.dp,
                        color = if (isSelected) accent else MaterialTheme.colorScheme.outline.copy(alpha = 0.3f)
                    )
                    .clickable { onSelectCell(id) }
                    .padding(horizontal = 6.dp),
                contentAlignment = alignment
            ) {
                if (display.isNotEmpty()) {
                    Text(
                        text = display,
                        fontSize = 12.sp,
                        fontFamily = if (isNumeric) MonoFontFamily else null,
                        fontWeight = if (style.bold) FontWeight.Bold else FontWeight.Normal,
                        fontStyle = if (style.italic) FontStyle.Italic else FontStyle.Normal,
                        textDecoration = if (style.underline) TextDecoration.Underline else TextDecoration.None,
                        textAlign = textAlign,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        color = when {
                            isError -> MaterialTheme.colorScheme.error
                            style.textColorArgb != null -> Color(style.textColorArgb.toInt())
                            else -> MaterialTheme.colorScheme.onSurface
                        }
                    )
                }
            }
        }
    }
}
