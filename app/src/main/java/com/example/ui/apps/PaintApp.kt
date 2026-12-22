package com.example.ui.apps

import android.graphics.Bitmap
import android.graphics.Canvas as AndroidCanvas
import android.graphics.Paint as AndroidPaint
import android.graphics.Path as AndroidPath
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.Redo
import androidx.compose.material.icons.automirrored.rounded.Undo
import androidx.compose.material.icons.rounded.Brush
import androidx.compose.material.icons.rounded.CheckBoxOutlineBlank
import androidx.compose.material.icons.rounded.CleaningServices
import androidx.compose.material.icons.rounded.DeleteSweep
import androidx.compose.material.icons.rounded.GridOn
import androidx.compose.material.icons.rounded.HorizontalRule
import androidx.compose.material.icons.rounded.RadioButtonUnchecked
import androidx.compose.material.icons.rounded.Save
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.linux.LinuxFilesystem
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileOutputStream
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

enum class PaintTool(val label: String) {
    BRUSH("Brush"),
    LINE("Line"),
    RECT("Rect"),
    CIRCLE("Circle"),
    ERASER("Eraser")
}

enum class CanvasBackdrop(val label: String, val bgColor: Color, val showGrid: Boolean) {
    LIGHT_PAPER("Paper", Color(0xFFFAFBFD), false),
    DARK_SLATE("Dark", Color(0xFF101620), false),
    BLUEPRINT("Grid", Color(0xFF0B1C2E), true)
}

data class PaintDrawElement(
    val tool: PaintTool,
    val colorArgb: Int,
    val strokeWidthPx: Float,
    val points: List<Offset>
)

/**
 * Deterministic software renderer for exporting Paint Studio drawings to PNG.
 * Scales stroke coordinates cleanly when clamping high-DPI canvas sizes, and renders
 * single-point tap dots as filled circles so AndroidCanvas never drops 1-point paths.
 */
object PaintExportEngine {

    fun computeExportSize(srcWidth: Int, srcHeight: Int, maxDim: Int = 2048): Pair<Int, Int> {
        val safeW = srcWidth.coerceAtLeast(320)
        val safeH = srcHeight.coerceAtLeast(320)
        val largest = max(safeW, safeH)
        if (largest <= maxDim) return safeW to safeH
        val scale = maxDim.toFloat() / largest.toFloat()
        return (safeW * scale).roundToInt().coerceAtLeast(1) to
            (safeH * scale).roundToInt().coerceAtLeast(1)
    }

    fun renderToBitmap(
        elements: List<PaintDrawElement>,
        backdropColorArgb: Int,
        showGrid: Boolean,
        sourceWidthPx: Int,
        sourceHeightPx: Int,
        maxDim: Int = 2048
    ): Bitmap {
        val srcW = sourceWidthPx.coerceAtLeast(320)
        val srcH = sourceHeightPx.coerceAtLeast(320)
        val (outW, outH) = computeExportSize(srcW, srcH, maxDim)
        val bmp = Bitmap.createBitmap(outW, outH, Bitmap.Config.ARGB_8888)
        val canvas = AndroidCanvas(bmp)
        canvas.drawColor(backdropColorArgb)

        val scaleX = outW.toFloat() / srcW.toFloat()
        val scaleY = outH.toFloat() / srcH.toFloat()
        canvas.save()
        canvas.scale(scaleX, scaleY)

        if (showGrid) {
            val gridPaint = AndroidPaint(AndroidPaint.ANTI_ALIAS_FLAG).apply {
                color = android.graphics.Color.argb(56, 125, 211, 252)
                strokeWidth = 1.5f
            }
            var x = 0f
            while (x < srcW) {
                canvas.drawLine(x, 0f, x, srcH.toFloat(), gridPaint)
                x += 48f
            }
            var y = 0f
            while (y < srcH) {
                canvas.drawLine(0f, y, srcW.toFloat(), y, gridPaint)
                y += 48f
            }
        }

        elements.forEach { el ->
            if (el.points.isEmpty()) return@forEach
            val drawArgb = if (el.tool == PaintTool.ERASER) backdropColorArgb else el.colorArgb
            val strokePaint = AndroidPaint(AndroidPaint.ANTI_ALIAS_FLAG).apply {
                color = drawArgb
                style = AndroidPaint.Style.STROKE
                strokeWidth = el.strokeWidthPx.coerceAtLeast(1f)
                strokeCap = AndroidPaint.Cap.ROUND
                strokeJoin = AndroidPaint.Join.ROUND
            }
            val first = el.points.first()
            val last = el.points.last()
            when (el.tool) {
                PaintTool.BRUSH, PaintTool.ERASER -> {
                    if (el.points.size == 1) {
                        val dotPaint = AndroidPaint(AndroidPaint.ANTI_ALIAS_FLAG).apply {
                            color = drawArgb
                            style = AndroidPaint.Style.FILL
                        }
                        canvas.drawCircle(first.x, first.y, (el.strokeWidthPx / 2f).coerceAtLeast(1f), dotPaint)
                    } else {
                        val path = AndroidPath().apply { moveTo(first.x, first.y) }
                        el.points.drop(1).forEach { pt -> path.lineTo(pt.x, pt.y) }
                        canvas.drawPath(path, strokePaint)
                    }
                }
                PaintTool.LINE -> canvas.drawLine(first.x, first.y, last.x, last.y, strokePaint)
                PaintTool.RECT -> canvas.drawRect(
                    min(first.x, last.x),
                    min(first.y, last.y),
                    max(first.x, last.x),
                    max(first.y, last.y),
                    strokePaint
                )
                PaintTool.CIRCLE -> {
                    val radius = hypot(last.x - first.x, last.y - first.y)
                    canvas.drawCircle(first.x, first.y, radius, strokePaint)
                }
            }
        }

        canvas.restore()
        return bmp
    }

    fun writePngFile(bitmap: Bitmap, outFile: File): Result<File> = runCatching {
        outFile.parentFile?.mkdirs()
        FileOutputStream(outFile).use { fos ->
            val ok = bitmap.compress(Bitmap.CompressFormat.PNG, 100, fos)
            fos.flush()
            if (!ok) error("PNG compression failed")
        }
        if (!outFile.exists() || outFile.length() == 0L) {
            error("Saved PNG file is empty")
        }
        outFile
    }
}

@Composable
fun PaintApp(
    filesystem: LinuxFilesystem,
    onFilesChanged: () -> Unit,
    onNotify: (String, String) -> Unit,
    modifier: Modifier = Modifier
) {
    val palette = remember {
        listOf(
            Color(0xFF111827),
            Color(0xFFFFFFFF),
            Color(0xFF2563EB),
            Color(0xFF38BDF8),
            Color(0xFF22C55E),
            Color(0xFFFACC15),
            Color(0xFFF97316),
            Color(0xFFEF4444),
            Color(0xFFEC4899),
            Color(0xFFA855F7),
            Color(0xFF14B8A6)
        )
    }
    var activeTool by remember { mutableStateOf(PaintTool.BRUSH) }
    var activeColor by remember { mutableStateOf(palette[2]) }
    var strokeWidthDp by remember { mutableFloatStateOf(5f) }
    var backdropIdx by remember { mutableIntStateOf(0) }
    val backdrop = CanvasBackdrop.entries[backdropIdx]

    val elements = remember { mutableStateListOf<PaintDrawElement>() }
    val redoStack = remember { mutableStateListOf<PaintDrawElement>() }
    var activeElement by remember { mutableStateOf<PaintDrawElement?>(null) }
    var canvasPixelSize by remember { mutableStateOf(IntSize(1080, 720)) }

    var showSaveDialog by remember { mutableStateOf(false) }
    var saveFileName by remember { mutableStateOf("drawing_${System.currentTimeMillis() / 1000}.png") }
    var saveFolderVirtual by remember { mutableStateOf(LinuxFilesystem.PICTURES_VIRTUAL) }

    val density = LocalDensity.current
    val scope = rememberCoroutineScope()
    val accent = MaterialTheme.colorScheme.primary

    val currentTool by rememberUpdatedState(activeTool)
    val currentColor by rememberUpdatedState(activeColor)
    val currentStrokePx by rememberUpdatedState((strokeWidthDp * density.density).coerceAtLeast(2f))

    fun exportPngToFolder(folderVirtual: String, rawFileName: String) {
        val cleanName = rawFileName.trim().ifBlank { "drawing_${System.currentTimeMillis() / 1000}.png" }
            .let { if (it.endsWith(".png", ignoreCase = true)) it else "$it.png" }
            .replace("/", "_")
        val snapshotElements = elements.toList() + listOfNotNull(activeElement)
        val snapBgArgb = backdrop.bgColor.toArgb()
        val snapGrid = backdrop.showGrid
        val snapW = canvasPixelSize.width.coerceAtLeast(320)
        val snapH = canvasPixelSize.height.coerceAtLeast(320)
        val targetDir = filesystem.resolveToRealFile(folderVirtual)
        val outFile = File(targetDir, cleanName)

        scope.launch {
            val result = withContext(Dispatchers.IO) {
                val bmp = PaintExportEngine.renderToBitmap(
                    elements = snapshotElements,
                    backdropColorArgb = snapBgArgb,
                    showGrid = snapGrid,
                    sourceWidthPx = snapW,
                    sourceHeightPx = snapH
                )
                try {
                    PaintExportEngine.writePngFile(bmp, outFile)
                } finally {
                    bmp.recycle()
                }
            }
            result.fold(
                onSuccess = { saved ->
                    onFilesChanged()
                    val vPath = filesystem.displayPromptPath(filesystem.toVirtualPath(saved))
                    onNotify("Drawing Saved", "Exported $vPath (${saved.length() / 1024} KB)")
                },
                onFailure = {
                    onNotify("Export Failed", it.message ?: "Unable to write PNG")
                }
            )
        }
    }

    Column(
        modifier = modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background)
            .testTag("paint_studio_app")
    ) {
        // Top Tools Bar
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .background(MaterialTheme.colorScheme.surface)
                .horizontalScroll(rememberScrollState())
                .padding(horizontal = 6.dp, vertical = 2.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            val toolIcons = listOf(
                PaintTool.BRUSH to Icons.Rounded.Brush,
                PaintTool.LINE to Icons.Rounded.HorizontalRule,
                PaintTool.RECT to Icons.Rounded.CheckBoxOutlineBlank,
                PaintTool.CIRCLE to Icons.Rounded.RadioButtonUnchecked,
                PaintTool.ERASER to Icons.Rounded.CleaningServices
            )
            toolIcons.forEach { (tool, icon) ->
                val selected = activeTool == tool
                IconButton(
                    onClick = { activeTool = tool },
                    modifier = Modifier.testTag("paint_tool_${tool.name.lowercase()}")
                ) {
                    Icon(
                        icon,
                        contentDescription = tool.label,
                        tint = if (selected) accent else MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
            IconButton(
                onClick = {
                    if (elements.isNotEmpty()) {
                        redoStack.add(elements.removeAt(elements.lastIndex))
                    }
                },
                enabled = elements.isNotEmpty()
            ) {
                Icon(Icons.AutoMirrored.Rounded.Undo, contentDescription = "Undo")
            }
            IconButton(
                onClick = {
                    if (redoStack.isNotEmpty()) {
                        elements.add(redoStack.removeAt(redoStack.lastIndex))
                    }
                },
                enabled = redoStack.isNotEmpty()
            ) {
                Icon(Icons.AutoMirrored.Rounded.Redo, contentDescription = "Redo")
            }
            IconButton(onClick = { backdropIdx = (backdropIdx + 1) % CanvasBackdrop.entries.size }) {
                Icon(
                    Icons.Rounded.GridOn,
                    contentDescription = "Canvas Theme (${backdrop.label})",
                    tint = accent
                )
            }
            IconButton(onClick = { elements.clear(); redoStack.clear(); activeElement = null }) {
                Icon(Icons.Rounded.DeleteSweep, contentDescription = "Clear Canvas")
            }
            IconButton(
                onClick = {
                    saveFileName = "drawing_${System.currentTimeMillis() / 1000}.png"
                    showSaveDialog = true
                },
                modifier = Modifier.testTag("paint_save_png_btn")
            ) {
                Icon(Icons.Rounded.Save, contentDescription = "Save PNG to Folder", tint = accent)
            }
        }

        // Color Palette + Stroke Width
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .background(MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.45f))
                .horizontalScroll(rememberScrollState())
                .padding(horizontal = 10.dp, vertical = 2.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(4.dp)
        ) {
            palette.forEach { color ->
                val selected = activeColor == color && activeTool != PaintTool.ERASER
                Box(
                    modifier = Modifier
                        .minimumInteractiveComponentSize()
                        .size(26.dp)
                        .clip(CircleShape)
                        .background(color)
                        .border(
                            width = if (selected) 2.5.dp else 1.dp,
                            color = if (selected) accent else Color.Gray.copy(alpha = 0.55f),
                            shape = CircleShape
                        )
                        .clickable {
                            activeColor = color
                            if (activeTool == PaintTool.ERASER) activeTool = PaintTool.BRUSH
                        }
                )
            }
            Text(
                "${strokeWidthDp.toInt()}pt",
                fontSize = 11.sp,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(start = 6.dp)
            )
            Slider(
                value = strokeWidthDp,
                onValueChange = { strokeWidthDp = it },
                valueRange = 1.5f..24f,
                colors = SliderDefaults.colors(thumbColor = accent, activeTrackColor = accent),
                modifier = Modifier.width(110.dp)
            )
            Text(
                backdrop.label,
                fontSize = 11.sp,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(start = 4.dp)
            )
        }

        // Interactive Drawing Canvas (instant tap dots + smooth zero-slop drag)
        Box(
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth()
                .clipToBounds()
                .background(backdrop.bgColor)
                .onSizeChanged {
                    if (it.width > 0 && it.height > 0) {
                        canvasPixelSize = it
                    }
                }
                .pointerInput(Unit) {
                    awaitEachGesture {
                        val down = awaitFirstDown(requireUnconsumed = false)
                        down.consume()
                        redoStack.clear()
                        val tool = currentTool
                        val colorArgb = currentColor.toArgb()
                        val strokePx = if (tool == PaintTool.ERASER) currentStrokePx * 2f else currentStrokePx
                        val startPos = down.position
                        activeElement = PaintDrawElement(
                            tool = tool,
                            colorArgb = colorArgb,
                            strokeWidthPx = strokePx,
                            points = listOf(startPos)
                        )
                        try {
                            while (true) {
                                val event = awaitPointerEvent()
                                val change = event.changes.firstOrNull { it.id == down.id } ?: break
                                if (!change.pressed) {
                                    change.consume()
                                    break
                                }
                                val pos = change.position
                                change.consume()
                                val cur = activeElement ?: break
                                val lastPt = cur.points.lastOrNull()
                                if (lastPt == null || hypot(pos.x - lastPt.x, pos.y - lastPt.y) >= 1.5f) {
                                    activeElement = when (cur.tool) {
                                        PaintTool.BRUSH, PaintTool.ERASER -> cur.copy(points = cur.points + pos)
                                        PaintTool.LINE, PaintTool.RECT, PaintTool.CIRCLE ->
                                            cur.copy(points = listOf(cur.points.first(), pos))
                                    }
                                }
                            }
                        } finally {
                            activeElement?.let { elements.add(it) }
                            activeElement = null
                        }
                    }
                }
        ) {
            Canvas(modifier = Modifier.fillMaxSize()) {
                if (backdrop.showGrid) {
                    val step = 48f
                    var x = 0f
                    while (x < size.width) {
                        drawLine(Color(0x387DD3FC), Offset(x, 0f), Offset(x, size.height), strokeWidth = 1.5f)
                        x += step
                    }
                    var y = 0f
                    while (y < size.height) {
                        drawLine(Color(0x387DD3FC), Offset(0f, y), Offset(size.width, y), strokeWidth = 1.5f)
                        y += step
                    }
                }
                val toRender = if (activeElement != null) elements + activeElement!! else elements
                toRender.forEach { el ->
                    if (el.points.isEmpty()) return@forEach
                    val drawColor = if (el.tool == PaintTool.ERASER) backdrop.bgColor else Color(el.colorArgb)
                    val stroke = Stroke(width = el.strokeWidthPx, cap = StrokeCap.Round, join = StrokeJoin.Round)
                    val first = el.points.first()
                    val last = el.points.last()
                    when (el.tool) {
                        PaintTool.BRUSH, PaintTool.ERASER -> {
                            if (el.points.size == 1) {
                                drawCircle(drawColor, radius = el.strokeWidthPx / 2f, center = first)
                            } else {
                                val path = Path().apply { moveTo(first.x, first.y) }
                                el.points.drop(1).forEach { pt -> path.lineTo(pt.x, pt.y) }
                                drawPath(path = path, color = drawColor, style = stroke)
                            }
                        }
                        PaintTool.LINE -> drawLine(
                            drawColor,
                            first,
                            last,
                            strokeWidth = el.strokeWidthPx,
                            cap = StrokeCap.Round
                        )
                        PaintTool.RECT -> {
                            val topLeft = Offset(min(first.x, last.x), min(first.y, last.y))
                            val rectSize = Size(max(first.x, last.x) - topLeft.x, max(first.y, last.y) - topLeft.y)
                            drawRect(color = drawColor, topLeft = topLeft, size = rectSize, style = stroke)
                        }
                        PaintTool.CIRCLE -> {
                            val radius = hypot(last.x - first.x, last.y - first.y)
                            drawCircle(color = drawColor, radius = radius, center = first, style = stroke)
                        }
                    }
                }
            }
        }
    }

    if (showSaveDialog) {
        val folderChoices = listOf(
            "Pictures" to LinuxFilesystem.PICTURES_VIRTUAL,
            "Desktop" to LinuxFilesystem.DESKTOP_VIRTUAL,
            "Documents" to LinuxFilesystem.DOCUMENTS_VIRTUAL,
            "Downloads" to LinuxFilesystem.DOWNLOADS_VIRTUAL
        )
        AlertDialog(
            onDismissRequest = { showSaveDialog = false },
            title = { Text("Save Paint Image") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    OutlinedTextField(
                        value = saveFileName,
                        onValueChange = { saveFileName = it },
                        label = { Text("File name (.png)") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                    Text(
                        "Destination folder:",
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        folderChoices.forEach { (label, virtualDir) ->
                            FilterChip(
                                selected = saveFolderVirtual == virtualDir,
                                onClick = { saveFolderVirtual = virtualDir },
                                label = { Text(label) }
                            )
                        }
                    }
                    Spacer(Modifier.height(2.dp))
                    Text(
                        "${filesystem.displayPromptPath(saveFolderVirtual)}/${saveFileName.trim()}",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.primary
                    )
                }
            },
            confirmButton = {
                Button(
                    onClick = {
                        showSaveDialog = false
                        exportPngToFolder(saveFolderVirtual, saveFileName)
                    },
                    modifier = Modifier.testTag("paint_confirm_save_btn")
                ) {
                    Text("Save PNG")
                }
            },
            dismissButton = {
                TextButton(onClick = { showSaveDialog = false }) {
                    Text("Cancel")
                }
            }
        )
    }
}
