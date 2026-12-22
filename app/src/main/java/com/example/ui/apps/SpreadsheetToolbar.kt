package com.example.ui.apps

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
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.FormatAlignLeft
import androidx.compose.material.icons.automirrored.rounded.FormatAlignRight
import androidx.compose.material.icons.automirrored.rounded.Redo
import androidx.compose.material.icons.automirrored.rounded.Undo
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.ContentCut
import androidx.compose.material.icons.rounded.ContentPaste
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.DeleteSweep
import androidx.compose.material.icons.rounded.FolderOpen
import androidx.compose.material.icons.rounded.FormatAlignCenter
import androidx.compose.material.icons.rounded.FormatBold
import androidx.compose.material.icons.rounded.FormatItalic
import androidx.compose.material.icons.rounded.FormatUnderlined
import androidx.compose.material.icons.rounded.Functions
import androidx.compose.material.icons.rounded.NoteAdd
import androidx.compose.material.icons.rounded.Save
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.SortByAlpha
import androidx.compose.material.icons.rounded.UploadFile
import androidx.compose.material.icons.rounded.ViewHeadline
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.ui.theme.MonoFontFamily
import java.io.File

internal enum class RibbonTab(val label: String) {
    HOME("Home"),
    FORMULAS("Formulas"),
    DATA("Data"),
    FILE("File")
}

internal val FILL_SWATCHES: List<Long?> = listOf(
    null,
    0x3338BDF8L,
    0x3322C55EL,
    0x33FACC15L,
    0x33F97316L,
    0x33EF4444L,
    0x33A855F7L
)

@Composable
internal fun SpreadsheetRibbon(
    activeTab: RibbonTab,
    onSelectTab: (RibbonTab) -> Unit,
    fileName: String,
    isDirty: Boolean,
    canUndo: Boolean,
    canRedo: Boolean,
    hasClipboard: Boolean,
    currentStyle: CellStyle,
    frozenHeaderRow: Boolean,
    colWidthDp: Int,
    onUndo: () -> Unit,
    onRedo: () -> Unit,
    onCut: () -> Unit,
    onCopy: () -> Unit,
    onPaste: () -> Unit,
    onUpdateStyle: ((CellStyle) -> CellStyle) -> Unit,
    onAutoSum: () -> Unit,
    onInsertFormulaTemplate: (String) -> Unit,
    onInsertRow: () -> Unit,
    onDeleteRow: () -> Unit,
    onInsertCol: () -> Unit,
    onDeleteCol: () -> Unit,
    onSortAsc: () -> Unit,
    onSortDesc: () -> Unit,
    onToggleFreezeHeader: () -> Unit,
    onToggleFindBar: () -> Unit,
    onCycleColWidth: () -> Unit,
    onNewBlankWorkbook: () -> Unit,
    onOpenLocalDialog: () -> Unit,
    onImportSafCsv: () -> Unit,
    onSaveWorkbook: () -> Unit,
    onSaveAsDialog: () -> Unit,
    onClearCell: () -> Unit,
    onClearSheet: () -> Unit
) {
    val accent = MaterialTheme.colorScheme.primary
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .background(MaterialTheme.colorScheme.surface)
    ) {
        // Top Ribbon Tabs + Workbook Title + Quick Undo/Redo/Save
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 8.dp, vertical = 2.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Row(
                modifier = Modifier
                    .weight(1f)
                    .horizontalScroll(rememberScrollState()),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                RibbonTab.entries.forEach { tab ->
                    val selected = tab == activeTab
                    Text(
                        text = tab.label,
                        fontSize = 12.sp,
                        fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
                        color = if (selected) accent else MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier
                            .minimumInteractiveComponentSize()
                            .clip(RoundedCornerShape(8.dp))
                            .background(if (selected) accent.copy(alpha = 0.14f) else Color.Transparent)
                            .clickable { onSelectTab(tab) }
                            .padding(horizontal = 10.dp, vertical = 6.dp)
                            .testTag("sheet_ribbon_${tab.name.lowercase()}")
                    )
                }
                Spacer(Modifier.width(6.dp))
                Text(
                    text = if (isDirty) "$fileName*" else fileName,
                    fontSize = 11.sp,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1
                )
            }
            Row(verticalAlignment = Alignment.CenterVertically) {
                IconButton(onClick = onUndo, enabled = canUndo) {
                    Icon(Icons.AutoMirrored.Rounded.Undo, contentDescription = "Undo", modifier = Modifier.size(19.dp))
                }
                IconButton(onClick = onRedo, enabled = canRedo) {
                    Icon(Icons.AutoMirrored.Rounded.Redo, contentDescription = "Redo", modifier = Modifier.size(19.dp))
                }
                IconButton(onClick = onSaveWorkbook, modifier = Modifier.testTag("sheet_save_btn")) {
                    Icon(Icons.Rounded.Save, contentDescription = "Save Workbook", tint = accent, modifier = Modifier.size(19.dp))
                }
            }
        }

        // Ribbon Action Strip
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .background(MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.45f))
                .horizontalScroll(rememberScrollState())
                .padding(horizontal = 8.dp, vertical = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(4.dp)
        ) {
            when (activeTab) {
                RibbonTab.HOME -> {
                    IconButton(onClick = onCut) {
                        Icon(Icons.Rounded.ContentCut, contentDescription = "Cut Cell", modifier = Modifier.size(18.dp))
                    }
                    IconButton(onClick = onCopy) {
                        Icon(Icons.Rounded.ContentCopy, contentDescription = "Copy Cell", modifier = Modifier.size(18.dp))
                    }
                    IconButton(onClick = onPaste, enabled = hasClipboard) {
                        Icon(Icons.Rounded.ContentPaste, contentDescription = "Paste Cell", tint = if (hasClipboard) accent else MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.size(18.dp))
                    }
                    IconButton(onClick = { onUpdateStyle { it.copy(bold = !it.bold) } }, modifier = Modifier.testTag("sheet_bold_btn")) {
                        Icon(Icons.Rounded.FormatBold, contentDescription = "Bold", tint = if (currentStyle.bold) accent else MaterialTheme.colorScheme.onSurface, modifier = Modifier.size(20.dp))
                    }
                    IconButton(onClick = { onUpdateStyle { it.copy(italic = !it.italic) } }) {
                        Icon(Icons.Rounded.FormatItalic, contentDescription = "Italic", tint = if (currentStyle.italic) accent else MaterialTheme.colorScheme.onSurface, modifier = Modifier.size(20.dp))
                    }
                    IconButton(onClick = { onUpdateStyle { it.copy(underline = !it.underline) } }) {
                        Icon(Icons.Rounded.FormatUnderlined, contentDescription = "Underline", tint = if (currentStyle.underline) accent else MaterialTheme.colorScheme.onSurface, modifier = Modifier.size(20.dp))
                    }
                    IconButton(onClick = { onUpdateStyle { it.copy(align = CellAlign.LEFT) } }) {
                        Icon(Icons.AutoMirrored.Rounded.FormatAlignLeft, contentDescription = "Align Left", tint = if (currentStyle.align == CellAlign.LEFT) accent else MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.size(18.dp))
                    }
                    IconButton(onClick = { onUpdateStyle { it.copy(align = CellAlign.CENTER) } }) {
                        Icon(Icons.Rounded.FormatAlignCenter, contentDescription = "Align Center", tint = if (currentStyle.align == CellAlign.CENTER) accent else MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.size(18.dp))
                    }
                    IconButton(onClick = { onUpdateStyle { it.copy(align = CellAlign.RIGHT) } }) {
                        Icon(Icons.AutoMirrored.Rounded.FormatAlignRight, contentDescription = "Align Right", tint = if (currentStyle.align == CellAlign.RIGHT) accent else MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.size(18.dp))
                    }
                    // Number format chips
                    CellNumberFormat.entries.forEach { nf ->
                        FilterChip(
                            selected = currentStyle.numberFormat == nf,
                            onClick = { onUpdateStyle { it.copy(numberFormat = nf) } },
                            label = { Text(nf.label, fontSize = 11.sp) }
                        )
                    }
                    Spacer(Modifier.width(4.dp))
                    // Cell fill swatches
                    FILL_SWATCHES.forEach { argb ->
                        val selected = currentStyle.bgColorArgb == argb
                        Box(
                            modifier = Modifier
                                .minimumInteractiveComponentSize()
                                .size(22.dp)
                                .clip(CircleShape)
                                .background(argb?.let { Color(it.toInt()) } ?: MaterialTheme.colorScheme.surface)
                                .border(if (selected) 2.dp else 1.dp, if (selected) accent else MaterialTheme.colorScheme.outline, CircleShape)
                                .clickable { onUpdateStyle { it.copy(bgColorArgb = argb) } }
                        )
                    }
                    IconButton(onClick = onClearCell) {
                        Icon(Icons.Rounded.DeleteOutline, contentDescription = "Clear Cell", modifier = Modifier.size(18.dp))
                    }
                }

                RibbonTab.FORMULAS -> {
                    RibbonActionChip("Σ AutoSum", Icons.Rounded.Functions, accent, onAutoSum, "sheet_autosum_btn")
                    listOf(
                        "=SUM()", "=AVERAGE()", "=MIN()", "=MAX()", "=COUNT()",
                        "=IF(A1>0,\"Yes\",\"No\")", "=ROUND(A1,2)", "=IFERROR(A1/B1,0)",
                        "=SUMIF(A1:A10,\">0\")", "=CONCAT(A1,\" \",B1)"
                    ).forEach { tpl ->
                        FilterChip(
                            selected = false,
                            onClick = { onInsertFormulaTemplate(tpl) },
                            label = { Text(tpl.substringBefore("("), fontFamily = MonoFontFamily, fontSize = 11.sp) }
                        )
                    }
                }

                RibbonTab.DATA -> {
                    RibbonActionChip("Sort A→Z", Icons.Rounded.SortByAlpha, accent, onSortAsc)
                    RibbonActionChip("Sort Z→A", Icons.Rounded.SortByAlpha, accent, onSortDesc)
                    RibbonActionChip("+ Row", Icons.Rounded.Add, accent, onInsertRow)
                    RibbonActionChip("- Row", Icons.Rounded.DeleteOutline, Color(0xFFEF5350), onDeleteRow)
                    RibbonActionChip("+ Col", Icons.Rounded.Add, accent, onInsertCol)
                    RibbonActionChip("- Col", Icons.Rounded.DeleteOutline, Color(0xFFEF5350), onDeleteCol)
                    FilterChip(
                        selected = frozenHeaderRow,
                        onClick = onToggleFreezeHeader,
                        leadingIcon = { Icon(Icons.Rounded.ViewHeadline, contentDescription = null, modifier = Modifier.size(15.dp)) },
                        label = { Text(if (frozenHeaderRow) "Row 1 Frozen" else "Freeze Row 1", fontSize = 11.sp) }
                    )
                    RibbonActionChip("Find/Replace", Icons.Rounded.Search, accent, onToggleFindBar)
                    FilterChip(
                        selected = false,
                        onClick = onCycleColWidth,
                        label = { Text("Col ${colWidthDp}dp", fontSize = 11.sp) }
                    )
                }

                RibbonTab.FILE -> {
                    RibbonActionChip("New Blank", Icons.Rounded.NoteAdd, accent, onNewBlankWorkbook, "sheet_new_blank_btn")
                    RibbonActionChip("Open", Icons.Rounded.FolderOpen, accent, onOpenLocalDialog, "sheet_open_btn")
                    RibbonActionChip("Import CSV", Icons.Rounded.UploadFile, accent, onImportSafCsv)
                    RibbonActionChip("Save As", Icons.Rounded.Save, accent, onSaveAsDialog)
                    RibbonActionChip("Clear Sheet", Icons.Rounded.DeleteSweep, Color(0xFFEF5350), onClearSheet, "sheet_clear_btn")
                }
            }
        }
    }
}

@Composable
private fun RibbonActionChip(
    label: String,
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    tint: Color,
    onClick: () -> Unit,
    tag: String? = null
) {
    OutlinedButton(
        onClick = onClick,
        shape = RoundedCornerShape(8.dp),
        contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp),
        modifier = if (tag != null) Modifier.testTag(tag) else Modifier
    ) {
        Icon(icon, contentDescription = null, tint = tint, modifier = Modifier.size(15.dp))
        Spacer(Modifier.width(4.dp))
        Text(label, fontSize = 11.sp, maxLines = 1)
    }
}

@Composable
internal fun FindReplaceStrip(
    findQuery: String,
    replaceText: String,
    matchCount: Int,
    onFindChange: (String) -> Unit,
    onReplaceChange: (String) -> Unit,
    onFindNext: () -> Unit,
    onReplaceAll: () -> Unit,
    onClose: () -> Unit
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .background(MaterialTheme.colorScheme.surface)
            .padding(horizontal = 8.dp, vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(6.dp)
    ) {
        OutlinedTextField(
            value = findQuery,
            onValueChange = onFindChange,
            placeholder = { Text("Find ($matchCount)", fontSize = 12.sp) },
            singleLine = true,
            modifier = Modifier.weight(1f)
        )
        OutlinedTextField(
            value = replaceText,
            onValueChange = onReplaceChange,
            placeholder = { Text("Replace", fontSize = 12.sp) },
            singleLine = true,
            modifier = Modifier.weight(1f)
        )
        OutlinedButton(onClick = onFindNext, contentPadding = PaddingValues(horizontal = 8.dp, vertical = 6.dp)) {
            Text("Next", fontSize = 11.sp)
        }
        Button(onClick = onReplaceAll, contentPadding = PaddingValues(horizontal = 8.dp, vertical = 6.dp)) {
            Text("All", fontSize = 11.sp)
        }
        IconButton(onClick = onClose) {
            Icon(Icons.Rounded.Close, contentDescription = "Close Find Bar", modifier = Modifier.size(18.dp))
        }
    }
}

@Composable
internal fun SpreadsheetSaveDialog(
    fileName: String,
    onFileNameChange: (String) -> Unit,
    onDismiss: () -> Unit,
    onSaveCsv: () -> Unit,
    onSaveWorkbook: () -> Unit
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Save to ~/Documents") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(
                    value = fileName,
                    onValueChange = onFileNameChange,
                    label = { Text("Filename (base name)") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                Text(
                    text = "Save active sheet as standard .csv, or save all sheets & cell formatting as .lxsheet workbook.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        },
        confirmButton = {
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                OutlinedButton(onClick = onSaveCsv) { Text("Save .csv") }
                Button(onClick = onSaveWorkbook) { Text("Save Workbook") }
            }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } }
    )
}

@Composable
internal fun SpreadsheetOpenDialog(
    files: List<File>,
    onDismiss: () -> Unit,
    onSelectFile: (File) -> Unit
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Open Spreadsheet from ~/Documents") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                if (files.isEmpty()) {
                    Text(
                        "No saved .csv or .lxsheet files in ~/Documents yet.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                } else {
                    files.take(12).forEach { file ->
                        TextButton(
                            onClick = { onSelectFile(file) },
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Text(file.name, modifier = Modifier.fillMaxWidth())
                        }
                    }
                }
            }
        },
        confirmButton = { TextButton(onClick = onDismiss) { Text("Close") } }
    )
}
