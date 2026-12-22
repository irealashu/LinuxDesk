package com.example.ui.apps

import androidx.activity.compose.BackHandler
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
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.CheckBox
import androidx.compose.material.icons.rounded.CheckBoxOutlineBlank
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.Description
import androidx.compose.material.icons.rounded.Save
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Checkbox
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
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
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.linux.LinuxFilesystem
import com.example.ui.theme.LocalYaruColors
import com.example.ui.theme.MonoFontFamily
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

private data class NoteDocument(
    val file: File,
    val title: String,
    val preview: String,
    val modifiedAt: Long,
    val checklistDone: Int,
    val checklistTotal: Int
)

private fun ensureNotesDir(filesystem: LinuxFilesystem): File {
    val dir = File(filesystem.documentsDir, "Notes")
    if (!dir.exists()) dir.mkdirs()
    val existing = dir.listFiles { f -> f.isFile && (f.extension == "md" || f.extension == "txt") }
    if (existing.isNullOrEmpty()) {
        File(dir, "Daily Checklist.md").writeText(
            """
            # Daily Checklist
            - [x] Boot LinuxDesk workspace
            - [ ] Review project tasks in Code Editor
            - [ ] Check system resources in System Monitor
            - [ ] Back up ~/Documents notes
            """.trimIndent()
        )
        File(dir, "Linux Shortcuts.md").writeText(
            """
            # LinuxDesk Keyboard & Shell Notes
            - Ctrl + Alt + T: Open Terminal
            - Alt + Tab: Cycle open desktop windows
            - Ctrl + Alt + D: Show Desktop
            - Super / Meta: Toggle Applications Launcher
            """.trimIndent()
        )
    }
    return dir
}

private fun loadNotesList(dir: File): List<NoteDocument> {
    val files = dir.listFiles { f -> f.isFile && (f.extension == "md" || f.extension == "txt") }
        ?.sortedByDescending { it.lastModified() }
        ?: emptyList()
    return files.map { f ->
        val content = runCatching { f.readText() }.getOrDefault("")
        val lines = content.lines()
        val done = lines.count { it.trimStart().startsWith("- [x]", ignoreCase = true) }
        val open = lines.count { it.trimStart().startsWith("- [ ]") }
        val preview = lines.firstOrNull { it.isNotBlank() && !it.startsWith("#") }
            ?.trim()?.take(80) ?: "Empty note"
        NoteDocument(
            file = f,
            title = f.nameWithoutExtension,
            preview = preview,
            modifiedAt = f.lastModified(),
            checklistDone = done,
            checklistTotal = done + open
        )
    }
}

@Composable
fun NotesApp(
    filesystem: LinuxFilesystem,
    onFilesChanged: () -> Unit,
    onNotify: (String, String) -> Unit,
    modifier: Modifier = Modifier
) {
    val notesDir = remember(filesystem) { ensureNotesDir(filesystem) }
    var notes by remember { mutableStateOf(loadNotesList(notesDir)) }
    var searchQuery by remember { mutableStateOf("") }
    var selectedFile by remember { mutableStateOf<File?>(notes.firstOrNull()?.file) }
    var compactEditing by remember { mutableStateOf(false) }
    var editorTitle by remember { mutableStateOf("") }
    var editorBody by remember { mutableStateOf("") }
    var isDirty by remember { mutableStateOf(false) }
    var showNewDialog by remember { mutableStateOf(false) }
    var newNoteName by remember { mutableStateOf("") }
    var showChecklistOnly by remember { mutableStateOf(false) }

    fun openNote(file: File?) {
        selectedFile = file
        if (file != null && file.exists()) {
            editorTitle = file.nameWithoutExtension
            editorBody = runCatching { file.readText() }.getOrDefault("")
            isDirty = false
        } else {
            editorTitle = ""
            editorBody = ""
            isDirty = false
        }
    }

    LaunchedEffect(Unit) {
        openNote(notes.firstOrNull()?.file)
    }

    fun reloadNotes(selectPath: File? = selectedFile) {
        val fresh = loadNotesList(notesDir)
        notes = fresh
        val target = selectPath?.takeIf { it.exists() } ?: fresh.firstOrNull()?.file
        openNote(target)
        onFilesChanged()
    }

    fun saveActiveNote() {
        val current = selectedFile ?: return
        val sanitized = editorTitle.trim().replace(Regex("[/\\\\:*?\"<>|]"), "_").ifBlank { current.nameWithoutExtension }
        val targetFile = if (sanitized != current.nameWithoutExtension) {
            val renamed = File(notesDir, "$sanitized.md")
            if (current.renameTo(renamed)) renamed else current
        } else {
            current
        }
        runCatching { targetFile.writeText(editorBody) }
        isDirty = false
        reloadNotes(targetFile)
        onNotify("Note Saved", "${targetFile.name} saved in ~/Documents/Notes")
    }

    val filteredNotes = remember(notes, searchQuery) {
        if (searchQuery.isBlank()) notes
        else notes.filter {
            it.title.contains(searchQuery, ignoreCase = true) ||
                it.preview.contains(searchQuery, ignoreCase = true)
        }
    }

    val dateFormatter = remember { SimpleDateFormat("MMM d, HH:mm", Locale.getDefault()) }

    BoxWithConstraints(
        modifier = modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background)
            .testTag("notes_app_root")
    ) {
        val isWide = maxWidth >= 620.dp
        BackHandler(enabled = !isWide && compactEditing) {
            if (isDirty) saveActiveNote()
            compactEditing = false
        }

        if (isWide) {
            Row(modifier = Modifier.fillMaxSize()) {
                NotesListPane(
                    notes = filteredNotes,
                    selectedFile = selectedFile,
                    searchQuery = searchQuery,
                    dateFormatter = dateFormatter,
                    onSearchChange = { searchQuery = it },
                    onNewNote = { showNewDialog = true },
                    onSelectNote = { doc ->
                        if (isDirty) saveActiveNote()
                        openNote(doc.file)
                    },
                    modifier = Modifier
                        .width(260.dp)
                        .fillMaxHeight()
                )
                Box(
                    modifier = Modifier
                        .width(1.dp)
                        .fillMaxHeight()
                        .background(MaterialTheme.colorScheme.outline.copy(alpha = 0.35f))
                )
                NotesEditorPane(
                    file = selectedFile,
                    title = editorTitle,
                    body = editorBody,
                    isDirty = isDirty,
                    showBackButton = false,
                    showChecklistMode = showChecklistOnly,
                    onBack = {},
                    onTitleChange = { editorTitle = it; isDirty = true },
                    onBodyChange = { editorBody = it; isDirty = true },
                    onToggleChecklistMode = { showChecklistOnly = !showChecklistOnly },
                    onAddChecklistItem = {
                        val prefix = if (editorBody.isNotEmpty() && !editorBody.endsWith("\n")) "\n" else ""
                        editorBody += "${prefix}- [ ] "
                        isDirty = true
                    },
                    onSave = { saveActiveNote() },
                    onDelete = {
                        selectedFile?.delete()
                        reloadNotes(null)
                        onNotify("Note Deleted", "Removed note from ~/Documents/Notes")
                    },
                    modifier = Modifier.weight(1f).fillMaxHeight()
                )
            }
        } else if (!compactEditing) {
            NotesListPane(
                notes = filteredNotes,
                selectedFile = selectedFile,
                searchQuery = searchQuery,
                dateFormatter = dateFormatter,
                onSearchChange = { searchQuery = it },
                onNewNote = { showNewDialog = true },
                onSelectNote = { doc ->
                    openNote(doc.file)
                    compactEditing = true
                },
                modifier = Modifier.fillMaxSize()
            )
        } else {
            NotesEditorPane(
                file = selectedFile,
                title = editorTitle,
                body = editorBody,
                isDirty = isDirty,
                showBackButton = true,
                showChecklistMode = showChecklistOnly,
                onBack = {
                    if (isDirty) saveActiveNote()
                    compactEditing = false
                },
                onTitleChange = { editorTitle = it; isDirty = true },
                onBodyChange = { editorBody = it; isDirty = true },
                onToggleChecklistMode = { showChecklistOnly = !showChecklistOnly },
                onAddChecklistItem = {
                    val prefix = if (editorBody.isNotEmpty() && !editorBody.endsWith("\n")) "\n" else ""
                    editorBody += "${prefix}- [ ] "
                    isDirty = true
                },
                onSave = { saveActiveNote() },
                onDelete = {
                    selectedFile?.delete()
                    compactEditing = false
                    reloadNotes(null)
                    onNotify("Note Deleted", "Removed note from ~/Documents/Notes")
                },
                modifier = Modifier.fillMaxSize()
            )
        }
    }

    if (showNewDialog) {
        AlertDialog(
            onDismissRequest = { showNewDialog = false },
            title = { Text("New Note") },
            text = {
                OutlinedTextField(
                    value = newNoteName,
                    onValueChange = { newNoteName = it },
                    label = { Text("Note title") },
                    placeholder = { Text("Meeting Notes") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth().testTag("notes_new_title_input")
                )
            },
            confirmButton = {
                Button(
                    onClick = {
                        val safe = newNoteName.trim().replace(Regex("[/\\\\:*?\"<>|]"), "_")
                            .ifBlank { "Note_${System.currentTimeMillis() % 10000}" }
                        val created = File(notesDir, "$safe.md")
                        if (!created.exists()) {
                            created.writeText("# $safe\n\n- [ ] First task\n")
                        }
                        newNoteName = ""
                        showNewDialog = false
                        reloadNotes(created)
                        compactEditing = true
                    },
                    modifier = Modifier.testTag("notes_confirm_create_btn")
                ) {
                    Text("Create")
                }
            },
            dismissButton = {
                TextButton(onClick = { showNewDialog = false }) { Text("Cancel") }
            }
        )
    }
}

@Composable
private fun NotesListPane(
    notes: List<NoteDocument>,
    selectedFile: File?,
    searchQuery: String,
    dateFormatter: SimpleDateFormat,
    onSearchChange: (String) -> Unit,
    onNewNote: () -> Unit,
    onSelectNote: (NoteDocument) -> Unit,
    modifier: Modifier = Modifier
) {
    val yaru = LocalYaruColors.current
    val accent = MaterialTheme.colorScheme.primary
    Column(
        modifier = modifier
            .background(yaru.sidebarBg)
            .padding(12.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column {
                Text("Notes & Tasks", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                Text("~/Documents/Notes (${notes.size})", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            IconButton(onClick = onNewNote, modifier = Modifier.testTag("notes_new_btn")) {
                Icon(Icons.Rounded.Add, contentDescription = "Create Note", tint = accent)
            }
        }

        OutlinedTextField(
            value = searchQuery,
            onValueChange = onSearchChange,
            placeholder = { Text("Search notes...", fontSize = 13.sp) },
            leadingIcon = { Icon(Icons.Rounded.Search, contentDescription = null, modifier = Modifier.size(18.dp)) },
            trailingIcon = {
                if (searchQuery.isNotEmpty()) {
                    IconButton(onClick = { onSearchChange("") }) {
                        Icon(Icons.Rounded.Close, contentDescription = "Clear Search", modifier = Modifier.size(16.dp))
                    }
                }
            },
            singleLine = true,
            shape = RoundedCornerShape(10.dp),
            modifier = Modifier.fillMaxWidth().testTag("notes_search_input")
        )

        if (notes.isEmpty()) {
            Box(modifier = Modifier.weight(1f).fillMaxWidth(), contentAlignment = Alignment.Center) {
                Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Icon(Icons.Rounded.Description, contentDescription = null, tint = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.size(32.dp))
                    Text("No notes found", color = MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.bodySmall)
                }
            }
        } else {
            LazyColumn(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                items(notes, key = { it.file.absolutePath }) { doc ->
                    val selected = doc.file.absolutePath == selectedFile?.absolutePath
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(12.dp))
                            .background(if (selected) accent.copy(alpha = 0.16f) else MaterialTheme.colorScheme.surface)
                            .border(
                                width = if (selected) 1.2.dp else 0.75.dp,
                                color = if (selected) accent else MaterialTheme.colorScheme.outline.copy(alpha = 0.35f),
                                shape = RoundedCornerShape(12.dp)
                            )
                            .clickable { onSelectNote(doc) }
                            .padding(12.dp)
                    ) {
                        Text(doc.title, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        Spacer(Modifier.height(3.dp))
                        Text(
                            text = doc.preview,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis
                        )
                        Spacer(Modifier.height(6.dp))
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                text = dateFormatter.format(Date(doc.modifiedAt)),
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                            if (doc.checklistTotal > 0) {
                                Text(
                                    text = "${doc.checklistDone}/${doc.checklistTotal} done",
                                    fontFamily = MonoFontFamily,
                                    fontSize = 10.sp,
                                    color = accent,
                                    fontWeight = FontWeight.SemiBold
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun NotesEditorPane(
    file: File?,
    title: String,
    body: String,
    isDirty: Boolean,
    showBackButton: Boolean,
    showChecklistMode: Boolean,
    onBack: () -> Unit,
    onTitleChange: (String) -> Unit,
    onBodyChange: (String) -> Unit,
    onToggleChecklistMode: () -> Unit,
    onAddChecklistItem: () -> Unit,
    onSave: () -> Unit,
    onDelete: () -> Unit,
    modifier: Modifier = Modifier
) {
    val accent = MaterialTheme.colorScheme.primary
    if (file == null) {
        Box(modifier = modifier, contentAlignment = Alignment.Center) {
            Text("Select or create a note to start writing", color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        return
    }

    val lines = remember(body) { body.lines() }
    val checklistIndices = remember(lines) {
        lines.mapIndexedNotNull { idx, line ->
            val trimmed = line.trimStart()
            if (trimmed.startsWith("- [ ] ") || trimmed.startsWith("- [x] ", ignoreCase = true) || trimmed == "- [ ]" || trimmed == "- [x]") {
                idx
            } else null
        }
    }
    val wordCount = remember(body) { body.trim().split(Regex("\\s+")).count { it.isNotBlank() } }

    Column(modifier = modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(4.dp)
        ) {
            if (showBackButton) {
                IconButton(onClick = onBack, modifier = Modifier.testTag("notes_back_btn")) {
                    Icon(Icons.AutoMirrored.Rounded.ArrowBack, contentDescription = "Back to Notes")
                }
            }
            OutlinedTextField(
                value = title,
                onValueChange = onTitleChange,
                singleLine = true,
                label = { Text("Title") },
                modifier = Modifier.weight(1f).testTag("notes_title_input")
            )
            IconButton(onClick = onAddChecklistItem, modifier = Modifier.testTag("notes_add_task_btn")) {
                Icon(Icons.Rounded.CheckBoxOutlineBlank, contentDescription = "Add Checklist Item", tint = accent)
            }
            IconButton(onClick = onToggleChecklistMode, modifier = Modifier.testTag("notes_checklist_mode_btn")) {
                Icon(
                    Icons.Rounded.CheckBox,
                    contentDescription = "Toggle Interactive Checklist",
                    tint = if (showChecklistMode) accent else MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            IconButton(onClick = onSave, modifier = Modifier.testTag("notes_save_btn")) {
                Icon(
                    Icons.Rounded.Save,
                    contentDescription = "Save Note",
                    tint = if (isDirty) accent else MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            IconButton(onClick = onDelete, modifier = Modifier.testTag("notes_delete_btn")) {
                Icon(Icons.Rounded.DeleteOutline, contentDescription = "Delete Note", tint = Color(0xFFEF5350))
            }
        }

        if (showChecklistMode && checklistIndices.isNotEmpty()) {
            Column(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(12.dp))
                    .background(MaterialTheme.colorScheme.surface)
                    .border(0.75.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.35f), RoundedCornerShape(12.dp))
                    .verticalScroll(rememberScrollState())
                    .padding(12.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                Text("Interactive Checklist", style = MaterialTheme.typography.labelMedium, color = accent, fontWeight = FontWeight.SemiBold)
                checklistIndices.forEach { idx ->
                    val raw = lines[idx]
                    val checked = raw.trimStart().startsWith("- [x]", ignoreCase = true)
                    val label = raw.trimStart().removePrefix("- [x]").removePrefix("- [X]").removePrefix("- [ ]").trim()
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(8.dp))
                            .clickable {
                                val updated = lines.toMutableList()
                                updated[idx] = if (checked) raw.replaceFirst(Regex("- \\[[xX]\\]"), "- [ ]")
                                else raw.replaceFirst("- [ ]", "- [x]")
                                onBodyChange(updated.joinToString("\n"))
                            }
                            .padding(vertical = 2.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Checkbox(
                            checked = checked,
                            onCheckedChange = {
                                val updated = lines.toMutableList()
                                updated[idx] = if (checked) raw.replaceFirst(Regex("- \\[[xX]\\]"), "- [ ]")
                                else raw.replaceFirst("- [ ]", "- [x]")
                                onBodyChange(updated.joinToString("\n"))
                            }
                        )
                        Text(
                            text = label.ifBlank { "(empty task)" },
                            textDecoration = if (checked) TextDecoration.LineThrough else TextDecoration.None,
                            color = if (checked) MaterialTheme.colorScheme.onSurfaceVariant else MaterialTheme.colorScheme.onSurface
                        )
                    }
                }
            }
        } else {
            OutlinedTextField(
                value = body,
                onValueChange = onBodyChange,
                placeholder = { Text("Write Markdown notes or '- [ ]' checklist tasks...") },
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth()
                    .testTag("notes_body_input"),
                shape = RoundedCornerShape(12.dp)
            )
        }

        HorizontalDivider(color = MaterialTheme.colorScheme.outline.copy(alpha = 0.25f))
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = "$wordCount words • ${checklistIndices.size} tasks • ${if (isDirty) "Unsaved changes" else "Saved"}",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            OutlinedButton(onClick = onSave, shape = RoundedCornerShape(8.dp)) {
                Text("Save .md", fontSize = 12.sp)
            }
        }
    }
}
