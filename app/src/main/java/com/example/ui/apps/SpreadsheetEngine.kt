package com.example.ui.apps

import org.json.JSONArray
import org.json.JSONObject
import java.text.DecimalFormat
import java.util.Locale
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.exp
import kotlin.math.floor
import kotlin.math.ln
import kotlin.math.log10
import kotlin.math.pow
import kotlin.math.roundToLong
import kotlin.math.sqrt

enum class CellAlign { AUTO, LEFT, CENTER, RIGHT }

enum class CellNumberFormat(val label: String) {
    GENERAL("General"),
    NUMBER("0.00"),
    INTEGER("#,##0"),
    CURRENCY("$"),
    PERCENT("%")
}

data class CellStyle(
    val bold: Boolean = false,
    val italic: Boolean = false,
    val underline: Boolean = false,
    val align: CellAlign = CellAlign.AUTO,
    val bgColorArgb: Long? = null,
    val textColorArgb: Long? = null,
    val numberFormat: CellNumberFormat = CellNumberFormat.GENERAL
) {
    val isDefault: Boolean
        get() = !bold && !italic && !underline && align == CellAlign.AUTO &&
            bgColorArgb == null && textColorArgb == null && numberFormat == CellNumberFormat.GENERAL
}

data class SheetData(
    val name: String,
    val cells: Map<String, String> = emptyMap(),
    val styles: Map<String, CellStyle> = emptyMap(),
    val frozenHeaderRow: Boolean = false
)

/**
 * Full-featured desktop spreadsheet engine:
 * - 26 columns (A..Z) x 100 rows (1..100), always starts completely blank.
 * - Supports Excel formulas: SUM, AVG/AVERAGE, MIN, MAX, COUNT, COUNTA, MEDIAN, PRODUCT, STDEV,
 *   IF, AND, OR, NOT, IFERROR, SUMIF, COUNTIF, ABS, ROUND, FLOOR, CEIL, SQRT, POWER, MOD, INT,
 *   PI, LN, LOG, EXP, CONCAT, UPPER, LOWER, LEN, TRIM, LEFT, RIGHT, cross-sheet refs (Sheet2!A1),
 *   comparisons (=, !=, <>, <, <=, >, >=), string literals, and circular-ref protection.
 * - Row/column insert & delete, numeric-aware column sort, AutoSum detection, CSV & .lxsheet JSON I/O.
 */
object SpreadsheetEngine {

    const val MAX_COLS = 26
    const val MAX_ROWS = 100

    fun colLetter(colIndex: Int): String = ('A' + colIndex.coerceIn(0, 25)).toString()

    fun cellId(row: Int, col: Int): String = "${colLetter(col)}${row + 1}"

    fun parseCellId(ref: String): Pair<Int, Int>? {
        val clean = ref.trim().removePrefix("$").uppercase(Locale.US)
        val match = Regex("^\\$?([A-Z])\\$?([1-9][0-9]{0,2})$").matchEntire(clean) ?: return null
        val col = match.groupValues[1][0] - 'A'
        val row = (match.groupValues[2].toIntOrNull() ?: return null) - 1
        if (row !in 0 until MAX_ROWS || col !in 0 until MAX_COLS) return null
        return row to col
    }

    fun expandRange(rangeSpec: String): List<String> {
        val parts = rangeSpec.split(":")
        if (parts.size != 2) return listOf(rangeSpec.trim().uppercase(Locale.US))
        val start = parseCellId(parts[0]) ?: return emptyList()
        val end = parseCellId(parts[1]) ?: return emptyList()
        val rMin = minOf(start.first, end.first)
        val rMax = maxOf(start.first, end.first)
        val cMin = minOf(start.second, end.second)
        val cMax = maxOf(start.second, end.second)
        val out = ArrayList<String>((rMax - rMin + 1) * (cMax - cMin + 1))
        for (r in rMin..rMax) {
            for (c in cMin..cMax) {
                out.add(cellId(r, c))
            }
        }
        return out
    }

    sealed class EvalValue {
        data class Num(val value: Double) : EvalValue()
        data class Str(val value: String) : EvalValue()
        data class Bool(val value: Boolean) : EvalValue()
        data class Err(val code: String = "#ERR") : EvalValue()

        fun asDoubleOrNull(): Double? = when (this) {
            is Num -> value
            is Bool -> if (value) 1.0 else 0.0
            is Str -> value.trim().toDoubleOrNull()
            is Err -> null
        }

        fun asText(): String = when (this) {
            is Num -> formatRawNumber(value)
            is Str -> value
            is Bool -> if (value) "TRUE" else "FALSE"
            is Err -> code
        }
    }

    fun evaluateDisplay(
        cellKey: String,
        cells: Map<String, String>,
        style: CellStyle = CellStyle(),
        allSheets: Map<String, Map<String, String>> = emptyMap(),
        activeSheetName: String = "Sheet1"
    ): String {
        val raw = cells[cellKey] ?: return ""
        val trimmed = raw.trim()
        if (trimmed.isEmpty()) return ""
        if (!trimmed.startsWith("=")) {
            val numeric = trimmed.toDoubleOrNull()
            return if (numeric != null) formatWithStyle(numeric, style.numberFormat) else raw
        }
        val eval = evaluateCell(cellKey, cells, allSheets, activeSheetName, mutableSetOf())
        return when (eval) {
            is EvalValue.Num -> formatWithStyle(eval.value, style.numberFormat)
            is EvalValue.Str -> eval.value
            is EvalValue.Bool -> if (eval.value) "TRUE" else "FALSE"
            is EvalValue.Err -> eval.code
        }
    }

    fun evaluateCell(
        cellKey: String,
        cells: Map<String, String>,
        allSheets: Map<String, Map<String, String>> = emptyMap(),
        activeSheetName: String = "Sheet1",
        visiting: MutableSet<String> = mutableSetOf()
    ): EvalValue {
        val cleanKey = cellKey.trim().replace("$", "").uppercase(Locale.US)
        val visitToken = "$activeSheetName!$cleanKey"
        if (visitToken in visiting) return EvalValue.Err("#CYCLE!")
        val raw = cells[cleanKey]?.trim().orEmpty()
        if (raw.isEmpty()) return EvalValue.Num(0.0)
        if (!raw.startsWith("=")) {
            val num = raw.toDoubleOrNull()
            return when {
                num != null -> EvalValue.Num(num)
                raw.equals("TRUE", ignoreCase = true) -> EvalValue.Bool(true)
                raw.equals("FALSE", ignoreCase = true) -> EvalValue.Bool(false)
                else -> EvalValue.Str(raw)
            }
        }
        visiting.add(visitToken)
        val expr = raw.substring(1).trim()
        val result = FormulaParser(expr, cells, allSheets, activeSheetName, visiting).parseExpression()
        visiting.remove(visitToken)
        return result
    }

    /**
     * Excel-style AutoSum: inspects contiguous numeric cells directly above (or to the left if none above).
     */
    fun buildAutoSumFormula(targetCell: String, cells: Map<String, String>): String {
        val (row, col) = parseCellId(targetCell) ?: return "=SUM()"
        // Look upwards first
        var r = row - 1
        while (r >= 0 && isNumericCell(cellId(r, col), cells)) r--
        if (r < row - 1) {
            return "=SUM(${cellId(r + 1, col)}:${cellId(row - 1, col)})"
        }
        // Otherwise look left
        var c = col - 1
        while (c >= 0 && isNumericCell(cellId(row, c), cells)) c--
        if (c < col - 1) {
            return "=SUM(${cellId(row, c + 1)}:${cellId(row, col - 1)})"
        }
        return "=SUM()"
    }

    private fun isNumericCell(key: String, cells: Map<String, String>): Boolean {
        val raw = cells[key]?.trim().orEmpty()
        if (raw.isEmpty()) return false
        return raw.toDoubleOrNull() != null || raw.startsWith("=")
    }

    fun insertRow(sheet: SheetData, atRow: Int): SheetData {
        val newCells = mutableMapOf<String, String>()
        val newStyles = mutableMapOf<String, CellStyle>()
        sheet.cells.forEach { (k, v) ->
            val (r, c) = parseCellId(k) ?: return@forEach
            val nextR = if (r >= atRow) r + 1 else r
            if (nextR < MAX_ROWS) newCells[cellId(nextR, c)] = v
        }
        sheet.styles.forEach { (k, st) ->
            val (r, c) = parseCellId(k) ?: return@forEach
            val nextR = if (r >= atRow) r + 1 else r
            if (nextR < MAX_ROWS) newStyles[cellId(nextR, c)] = st
        }
        return sheet.copy(cells = newCells, styles = newStyles)
    }

    fun deleteRow(sheet: SheetData, atRow: Int): SheetData {
        val newCells = mutableMapOf<String, String>()
        val newStyles = mutableMapOf<String, CellStyle>()
        sheet.cells.forEach { (k, v) ->
            val (r, c) = parseCellId(k) ?: return@forEach
            when {
                r == atRow -> Unit
                r > atRow -> newCells[cellId(r - 1, c)] = v
                else -> newCells[k] = v
            }
        }
        sheet.styles.forEach { (k, st) ->
            val (r, c) = parseCellId(k) ?: return@forEach
            when {
                r == atRow -> Unit
                r > atRow -> newStyles[cellId(r - 1, c)] = st
                else -> newStyles[k] = st
            }
        }
        return sheet.copy(cells = newCells, styles = newStyles)
    }

    fun insertColumn(sheet: SheetData, atCol: Int): SheetData {
        val newCells = mutableMapOf<String, String>()
        val newStyles = mutableMapOf<String, CellStyle>()
        sheet.cells.forEach { (k, v) ->
            val (r, c) = parseCellId(k) ?: return@forEach
            val nextC = if (c >= atCol) c + 1 else c
            if (nextC < MAX_COLS) newCells[cellId(r, nextC)] = v
        }
        sheet.styles.forEach { (k, st) ->
            val (r, c) = parseCellId(k) ?: return@forEach
            val nextC = if (c >= atCol) c + 1 else c
            if (nextC < MAX_COLS) newStyles[cellId(r, nextC)] = st
        }
        return sheet.copy(cells = newCells, styles = newStyles)
    }

    fun deleteColumn(sheet: SheetData, atCol: Int): SheetData {
        val newCells = mutableMapOf<String, String>()
        val newStyles = mutableMapOf<String, CellStyle>()
        sheet.cells.forEach { (k, v) ->
            val (r, c) = parseCellId(k) ?: return@forEach
            when {
                c == atCol -> Unit
                c > atCol -> newCells[cellId(r, c - 1)] = v
                else -> newCells[k] = v
            }
        }
        sheet.styles.forEach { (k, st) ->
            val (r, c) = parseCellId(k) ?: return@forEach
            when {
                c == atCol -> Unit
                c > atCol -> newStyles[cellId(r, c - 1)] = st
                else -> newStyles[k] = st
            }
        }
        return sheet.copy(cells = newCells, styles = newStyles)
    }

    /**
     * Sorts populated rows by the specified column (preserving row 0 if frozenHeaderRow is active).
     */
    fun sortByColumn(sheet: SheetData, colIndex: Int, ascending: Boolean): SheetData {
        val startRow = if (sheet.frozenHeaderRow) 1 else 0
        val populatedRows = sheet.cells.keys.mapNotNull { parseCellId(it)?.first }
            .filter { it >= startRow }.distinct().sorted()
        if (populatedRows.size < 2) return sheet

        val rowPayloads = populatedRows.map { r ->
            val rowCells = (0 until MAX_COLS).mapNotNull { c ->
                sheet.cells[cellId(r, c)]?.let { c to it }
            }.toMap()
            val rowStyles = (0 until MAX_COLS).mapNotNull { c ->
                sheet.styles[cellId(r, c)]?.let { c to it }
            }.toMap()
            val sortDisplay = evaluateDisplay(cellId(r, colIndex), sheet.cells)
            Triple(sortDisplay, rowCells, rowStyles)
        }

        val comparator = Comparator<Triple<String, Map<Int, String>, Map<Int, CellStyle>>> { a, b ->
            val na = a.first.toDoubleOrNull()
            val nb = b.first.toDoubleOrNull()
            val cmp = when {
                na != null && nb != null -> na.compareTo(nb)
                else -> a.first.compareTo(b.first, ignoreCase = true)
            }
            if (ascending) cmp else -cmp
        }

        val sorted = rowPayloads.sortedWith(comparator)
        val newCells = sheet.cells.toMutableMap()
        val newStyles = sheet.styles.toMutableMap()
        populatedRows.forEach { r ->
            for (c in 0 until MAX_COLS) {
                newCells.remove(cellId(r, c))
                newStyles.remove(cellId(r, c))
            }
        }
        populatedRows.forEachIndexed { idx, targetRow ->
            val (_, rCells, rStyles) = sorted[idx]
            rCells.forEach { (c, v) -> newCells[cellId(targetRow, c)] = v }
            rStyles.forEach { (c, st) -> newStyles[cellId(targetRow, c)] = st }
        }
        return sheet.copy(cells = newCells, styles = newStyles)
    }

    fun formatRawNumber(value: Double): String {
        if (value.isNaN() || value.isInfinite()) return "#ERR"
        if (abs(value - value.roundToLong().toDouble()) < 1e-9 && abs(value) < 1e15) {
            return value.roundToLong().toString()
        }
        return String.format(Locale.US, "%.6f", value).trimEnd('0').trimEnd('.')
    }

    fun formatWithStyle(value: Double, format: CellNumberFormat): String {
        if (value.isNaN() || value.isInfinite()) return "#ERR"
        return when (format) {
            CellNumberFormat.GENERAL -> formatRawNumber(value)
            CellNumberFormat.NUMBER -> String.format(Locale.US, "%,.2f", value)
            CellNumberFormat.INTEGER -> DecimalFormat("#,##0").format(value.roundToLong())
            CellNumberFormat.CURRENCY -> String.format(Locale.US, "$%,.2f", value)
            CellNumberFormat.PERCENT -> String.format(Locale.US, "%.1f%%", value * 100.0)
        }
    }

    fun toCsv(cells: Map<String, String>, rows: Int = MAX_ROWS, cols: Int = MAX_COLS): String {
        if (cells.isEmpty()) return ""
        var lastRow = 0
        var lastCol = 0
        cells.forEach { (k, v) ->
            if (v.isNotEmpty()) {
                val (r, c) = parseCellId(k) ?: return@forEach
                if (r > lastRow) lastRow = r
                if (c > lastCol) lastCol = c
            }
        }
        val sb = StringBuilder()
        for (r in 0..lastRow.coerceAtMost(rows - 1)) {
            val rowVals = (0..lastCol.coerceAtMost(cols - 1)).map { c ->
                val raw = cells[cellId(r, c)].orEmpty()
                if (raw.contains(",") || raw.contains("\"") || raw.contains("\n")) {
                    "\"${raw.replace("\"", "\"\"")}\""
                } else raw
            }
            sb.appendLine(rowVals.joinToString(","))
        }
        return sb.toString()
    }

    fun fromCsv(csv: String): Map<String, String> {
        val map = mutableMapOf<String, String>()
        csv.lines().forEachIndexed { rowIdx, line ->
            if (rowIdx >= MAX_ROWS || line.isEmpty()) return@forEachIndexed
            val fields = parseCsvLine(line)
            fields.forEachIndexed { colIdx, value ->
                if (colIdx < MAX_COLS && value.isNotEmpty()) {
                    map[cellId(rowIdx, colIdx)] = value
                }
            }
        }
        return map
    }

    fun workbookToJson(sheets: List<SheetData>): String {
        val root = JSONObject()
        root.put("version", 1)
        val arr = JSONArray()
        sheets.forEach { sheet ->
            val sObj = JSONObject()
            sObj.put("name", sheet.name)
            sObj.put("frozenHeaderRow", sheet.frozenHeaderRow)
            val cObj = JSONObject()
            sheet.cells.forEach { (k, v) -> cObj.put(k, v) }
            sObj.put("cells", cObj)
            val stObj = JSONObject()
            sheet.styles.filterValues { !it.isDefault }.forEach { (k, st) ->
                stObj.put(k, JSONObject().apply {
                    if (st.bold) put("b", true)
                    if (st.italic) put("i", true)
                    if (st.underline) put("u", true)
                    if (st.align != CellAlign.AUTO) put("a", st.align.name)
                    if (st.bgColorArgb != null) put("bg", st.bgColorArgb)
                    if (st.textColorArgb != null) put("fg", st.textColorArgb)
                    if (st.numberFormat != CellNumberFormat.GENERAL) put("nf", st.numberFormat.name)
                })
            }
            sObj.put("styles", stObj)
            arr.put(sObj)
        }
        root.put("sheets", arr)
        return root.toString(2)
    }

    fun workbookFromJson(jsonText: String): List<SheetData> {
        return runCatching {
            val root = JSONObject(jsonText)
            val arr = root.getJSONArray("sheets")
            (0 until arr.length()).map { idx ->
                val sObj = arr.getJSONObject(idx)
                val cells = mutableMapOf<String, String>()
                sObj.optJSONObject("cells")?.let { cObj ->
                    cObj.keys().forEach { k -> cells[k] = cObj.optString(k) }
                }
                val styles = mutableMapOf<String, CellStyle>()
                sObj.optJSONObject("styles")?.let { stObj ->
                    stObj.keys().forEach { k ->
                        val o = stObj.getJSONObject(k)
                        styles[k] = CellStyle(
                            bold = o.optBoolean("b", false),
                            italic = o.optBoolean("i", false),
                            underline = o.optBoolean("u", false),
                            align = runCatching { CellAlign.valueOf(o.optString("a", "AUTO")) }.getOrDefault(CellAlign.AUTO),
                            bgColorArgb = if (o.has("bg")) o.optLong("bg") else null,
                            textColorArgb = if (o.has("fg")) o.optLong("fg") else null,
                            numberFormat = runCatching { CellNumberFormat.valueOf(o.optString("nf", "GENERAL")) }.getOrDefault(CellNumberFormat.GENERAL)
                        )
                    }
                }
                SheetData(
                    name = sObj.optString("name", "Sheet${idx + 1}"),
                    cells = cells,
                    styles = styles,
                    frozenHeaderRow = sObj.optBoolean("frozenHeaderRow", false)
                )
            }
        }.getOrDefault(listOf(SheetData("Sheet1")))
    }

    private fun parseCsvLine(line: String): List<String> {
        val result = mutableListOf<String>()
        val cur = StringBuilder()
        var inQuotes = false
        var i = 0
        while (i < line.length) {
            val ch = line[i]
            when {
                inQuotes && ch == '"' && i + 1 < line.length && line[i + 1] == '"' -> {
                    cur.append('"'); i++
                }
                ch == '"' -> inQuotes = !inQuotes
                ch == ',' && !inQuotes -> { result.add(cur.toString()); cur.clear() }
                else -> cur.append(ch)
            }
            i++
        }
        result.add(cur.toString())
        return result
    }

    // =========================================================================
    // Recursive-Descent Excel Formula Parser
    // =========================================================================

    private class FormulaParser(
        private val input: String,
        private val cells: Map<String, String>,
        private val allSheets: Map<String, Map<String, String>>,
        private val activeSheetName: String,
        private val visiting: MutableSet<String>
    ) {
        private var pos = 0

        fun parseExpression(): EvalValue {
            val v = parseComparison()
            skipWs()
            return if (pos == input.length) v else EvalValue.Err("#SYNTAX")
        }

        private fun skipWs() {
            while (pos < input.length && input[pos].isWhitespace()) pos++
        }

        private fun parseComparison(): EvalValue {
            var left = parseConcat()
            while (true) {
                skipWs()
                val op = when {
                    matchStr("<=") -> "<="
                    matchStr(">=") -> ">="
                    matchStr("<>") || matchStr("!=") -> "<>"
                    matchStr("=") -> "="
                    matchStr("<") -> "<"
                    matchStr(">") -> ">"
                    else -> break
                }
                val right = parseConcat()
                if (left is EvalValue.Err) return left
                if (right is EvalValue.Err) return right
                val ln = left.asDoubleOrNull()
                val rn = right.asDoubleOrNull()
                val cmp = if (ln != null && rn != null) {
                    ln.compareTo(rn)
                } else {
                    left.asText().compareTo(right.asText(), ignoreCase = true)
                }
                val b = when (op) {
                    "=" -> cmp == 0
                    "<>" -> cmp != 0
                    "<" -> cmp < 0
                    "<=" -> cmp <= 0
                    ">" -> cmp > 0
                    ">=" -> cmp >= 0
                    else -> false
                }
                left = EvalValue.Bool(b)
            }
            return left
        }

        private fun parseConcat(): EvalValue {
            var left = parseAddSub()
            while (true) {
                skipWs()
                if (!matchStr("&")) break
                val right = parseAddSub()
                if (left is EvalValue.Err) return left
                if (right is EvalValue.Err) return right
                left = EvalValue.Str(left.asText() + right.asText())
            }
            return left
        }

        private fun parseAddSub(): EvalValue {
            var left = parseMulDiv()
            while (true) {
                skipWs()
                if (pos >= input.length) break
                val op = input[pos]
                if (op != '+' && op != '-') break
                pos++
                val right = parseMulDiv()
                if (left is EvalValue.Err) return left
                if (right is EvalValue.Err) return right
                val l = left.asDoubleOrNull() ?: return EvalValue.Err("#VALUE!")
                val r = right.asDoubleOrNull() ?: return EvalValue.Err("#VALUE!")
                left = EvalValue.Num(if (op == '+') l + r else l - r)
            }
            return left
        }

        private fun parseMulDiv(): EvalValue {
            var left = parsePower()
            while (true) {
                skipWs()
                if (pos >= input.length) break
                val op = input[pos]
                if (op != '*' && op != '/') break
                pos++
                val right = parsePower()
                if (left is EvalValue.Err) return left
                if (right is EvalValue.Err) return right
                val l = left.asDoubleOrNull() ?: return EvalValue.Err("#VALUE!")
                val r = right.asDoubleOrNull() ?: return EvalValue.Err("#VALUE!")
                left = if (op == '*') EvalValue.Num(l * r) else {
                    if (abs(r) < 1e-12) return EvalValue.Err("#DIV/0!") else EvalValue.Num(l / r)
                }
            }
            return left
        }

        private fun parsePower(): EvalValue {
            val base = parseUnary()
            skipWs()
            if (pos < input.length && input[pos] == '^') {
                pos++
                val expVal = parsePower()
                if (base is EvalValue.Err) return base
                if (expVal is EvalValue.Err) return expVal
                val b = base.asDoubleOrNull() ?: return EvalValue.Err("#VALUE!")
                val e = expVal.asDoubleOrNull() ?: return EvalValue.Err("#VALUE!")
                return EvalValue.Num(b.pow(e))
            }
            return base
        }

        private fun parseUnary(): EvalValue {
            skipWs()
            if (pos >= input.length) return EvalValue.Err("#ERR")
            return when (input[pos]) {
                '+' -> { pos++; parseUnary() }
                '-' -> {
                    pos++
                    val v = parseUnary()
                    if (v is EvalValue.Err) v
                    else v.asDoubleOrNull()?.let { EvalValue.Num(-it) } ?: EvalValue.Err("#VALUE!")
                }
                else -> parsePrimary()
            }
        }

        private fun parsePrimary(): EvalValue {
            skipWs()
            if (pos >= input.length) return EvalValue.Err("#ERR")
            val ch = input[pos]
            if (ch == '(') {
                pos++
                val inner = parseComparison()
                skipWs()
                if (pos >= input.length || input[pos] != ')') return EvalValue.Err("#ERR")
                pos++
                return inner
            }
            if (ch == '"') {
                pos++
                val sb = StringBuilder()
                while (pos < input.length) {
                    val c = input[pos++]
                    if (c == '"') {
                        if (pos < input.length && input[pos] == '"') { sb.append('"'); pos++ }
                        else return EvalValue.Str(sb.toString())
                    } else sb.append(c)
                }
                return EvalValue.Err("#ERR")
            }
            if (ch.isDigit() || ch == '.') {
                val start = pos
                while (pos < input.length && (input[pos].isDigit() || input[pos] == '.')) pos++
                val n = input.substring(start, pos).toDoubleOrNull() ?: return EvalValue.Err("#NUM!")
                return EvalValue.Num(n)
            }
            // Identifier: Function call, boolean literal, Sheet2!A1, or cell reference
            val start = pos
            while (pos < input.length && (input[pos].isLetterOrDigit() || input[pos] in setOf('_', '$', '!'))) pos++
            val ident = input.substring(start, pos)
            if (ident.isEmpty()) return EvalValue.Err("#ERR")
            skipWs()
            if (pos < input.length && input[pos] == '(') {
                pos++
                return parseFunctionCall(ident.uppercase(Locale.US))
            }
            if (ident.equals("TRUE", ignoreCase = true)) return EvalValue.Bool(true)
            if (ident.equals("FALSE", ignoreCase = true)) return EvalValue.Bool(false)

            // Cross-sheet reference e.g. Sheet2!A1
            if (ident.contains("!")) {
                val (sheetRef, cellRef) = ident.split("!", limit = 2)
                val targetEntry = allSheets.entries.firstOrNull { it.key.equals(sheetRef, ignoreCase = true) }
                    ?: return EvalValue.Err("#REF!")
                return evaluateCell(cellRef, targetEntry.value, allSheets, targetEntry.key, visiting)
            }
            if (parseCellId(ident) != null) {
                return evaluateCell(ident, cells, allSheets, activeSheetName, visiting)
            }
            return EvalValue.Err("#NAME?")
        }

        private fun parseFunctionCall(fnName: String): EvalValue {
            val rawArgs = mutableListOf<String>()
            val startPos = pos
            var depth = 1
            var inQuotes = false
            val cur = StringBuilder()
            while (pos < input.length && depth > 0) {
                val c = input[pos++]
                when {
                    c == '"' -> { inQuotes = !inQuotes; cur.append(c) }
                    !inQuotes && c == '(' -> { depth++; cur.append(c) }
                    !inQuotes && c == ')' -> {
                        depth--
                        if (depth == 0) {
                            if (cur.isNotBlank() || rawArgs.isNotEmpty()) rawArgs.add(cur.toString().trim())
                        } else cur.append(c)
                    }
                    !inQuotes && c == ',' && depth == 1 -> {
                        rawArgs.add(cur.toString().trim())
                        cur.clear()
                    }
                    else -> cur.append(c)
                }
            }
            if (depth != 0) return EvalValue.Err("#ERR")
            if (pos == startPos + 1 && rawArgs.size == 1 && rawArgs[0].isEmpty()) rawArgs.clear()

            fun evalArg(arg: String): EvalValue =
                FormulaParser(arg, cells, allSheets, activeSheetName, visiting).parseExpression()

            fun collectValues(args: List<String>, numericOnly: Boolean): List<EvalValue> {
                val list = mutableListOf<EvalValue>()
                args.forEach { a ->
                    val trimmed = a.trim()
                    if (trimmed.contains(":") && !trimmed.startsWith("\"")) {
                        val (sheetMap, sheetName, rangePart) = resolveSheetTarget(trimmed)
                        expandRange(rangePart).forEach { ref ->
                            val raw = sheetMap[ref]?.trim().orEmpty()
                            if (raw.isNotEmpty()) {
                                val v = evaluateCell(ref, sheetMap, allSheets, sheetName, visiting)
                                if (!numericOnly || v.asDoubleOrNull() != null) list.add(v)
                            }
                        }
                    } else {
                        val v = evalArg(trimmed)
                        if (!numericOnly || v.asDoubleOrNull() != null || v is EvalValue.Err) list.add(v)
                    }
                }
                return list
            }

            fun collectNums(args: List<String>): Pair<List<Double>, EvalValue.Err?> {
                val vals = collectValues(args, numericOnly = true)
                vals.firstOrNull { it is EvalValue.Err }?.let { return emptyList<Double>() to (it as EvalValue.Err) }
                return vals.mapNotNull { it.asDoubleOrNull() } to null
            }

            return when (fnName) {
                "SUM" -> {
                    val (nums, err) = collectNums(rawArgs)
                    err ?: EvalValue.Num(nums.sum())
                }
                "AVG", "AVERAGE" -> {
                    val (nums, err) = collectNums(rawArgs)
                    err ?: if (nums.isEmpty()) EvalValue.Err("#DIV/0!") else EvalValue.Num(nums.sum() / nums.size)
                }
                "MIN" -> {
                    val (nums, err) = collectNums(rawArgs)
                    err ?: EvalValue.Num(nums.minOrNull() ?: 0.0)
                }
                "MAX" -> {
                    val (nums, err) = collectNums(rawArgs)
                    err ?: EvalValue.Num(nums.maxOrNull() ?: 0.0)
                }
                "COUNT" -> {
                    val (nums, err) = collectNums(rawArgs)
                    err ?: EvalValue.Num(nums.size.toDouble())
                }
                "COUNTA" -> EvalValue.Num(collectValues(rawArgs, numericOnly = false).size.toDouble())
                "PRODUCT" -> {
                    val (nums, err) = collectNums(rawArgs)
                    err ?: EvalValue.Num(if (nums.isEmpty()) 0.0 else nums.fold(1.0) { acc, d -> acc * d })
                }
                "MEDIAN" -> {
                    val (nums, err) = collectNums(rawArgs)
                    if (err != null) return err
                    if (nums.isEmpty()) return EvalValue.Num(0.0)
                    val s = nums.sorted()
                    val mid = s.size / 2
                    EvalValue.Num(if (s.size % 2 == 1) s[mid] else (s[mid - 1] + s[mid]) / 2.0)
                }
                "STDEV" -> {
                    val (nums, err) = collectNums(rawArgs)
                    if (err != null) return err
                    if (nums.size < 2) return EvalValue.Err("#DIV/0!")
                    val mean = nums.sum() / nums.size
                    val variance = nums.sumOf { (it - mean).pow(2) } / (nums.size - 1)
                    EvalValue.Num(sqrt(variance))
                }
                "IF" -> {
                    if (rawArgs.size < 2) return EvalValue.Err("#ARGS")
                    val cond = evalArg(rawArgs[0])
                    if (cond is EvalValue.Err) return cond
                    val truthy = when (cond) {
                        is EvalValue.Bool -> cond.value
                        is EvalValue.Num -> abs(cond.value) > 1e-12
                        is EvalValue.Str -> cond.value.isNotEmpty()
                        is EvalValue.Err -> false
                    }
                    if (truthy) evalArg(rawArgs[1])
                    else if (rawArgs.size >= 3) evalArg(rawArgs[2]) else EvalValue.Bool(false)
                }
                "IFERROR" -> {
                    if (rawArgs.size < 2) return EvalValue.Err("#ARGS")
                    val first = evalArg(rawArgs[0])
                    if (first is EvalValue.Err) evalArg(rawArgs[1]) else first
                }
                "AND" -> {
                    val bools = rawArgs.map { evalArg(it) }
                    bools.firstOrNull { it is EvalValue.Err }?.let { return it }
                    EvalValue.Bool(bools.all { (it as? EvalValue.Bool)?.value ?: ((it.asDoubleOrNull() ?: 0.0) != 0.0) })
                }
                "OR" -> {
                    val bools = rawArgs.map { evalArg(it) }
                    bools.firstOrNull { it is EvalValue.Err }?.let { return it }
                    EvalValue.Bool(bools.any { (it as? EvalValue.Bool)?.value ?: ((it.asDoubleOrNull() ?: 0.0) != 0.0) })
                }
                "NOT" -> {
                    if (rawArgs.isEmpty()) return EvalValue.Err("#ARGS")
                    val v = evalArg(rawArgs[0])
                    val b = (v as? EvalValue.Bool)?.value ?: ((v.asDoubleOrNull() ?: 0.0) != 0.0)
                    EvalValue.Bool(!b)
                }
                "SUMIF", "COUNTIF" -> {
                    if (rawArgs.size < 2) return EvalValue.Err("#ARGS")
                    val (sheetMap, sheetName, rangePart) = resolveSheetTarget(rawArgs[0])
                    val criteria = evalArg(rawArgs[1]).asText().trim()
                    val matchedNums = mutableListOf<Double>()
                    var count = 0
                    expandRange(rangePart).forEach { ref ->
                        if (!sheetMap[ref].isNullOrBlank()) {
                            val v = evaluateCell(ref, sheetMap, allSheets, sheetName, visiting)
                            if (matchesCriteria(v, criteria)) {
                                count++
                                v.asDoubleOrNull()?.let { matchedNums.add(it) }
                            }
                        }
                    }
                    EvalValue.Num(if (fnName == "COUNTIF") count.toDouble() else matchedNums.sum())
                }
                "ABS" -> singleNumFn(rawArgs, ::evalArg) { abs(it) }
                "SQRT" -> singleNumFn(rawArgs, ::evalArg) { if (it < 0) Double.NaN else sqrt(it) }
                "FLOOR" -> singleNumFn(rawArgs, ::evalArg) { floor(it) }
                "CEIL", "CEILING" -> singleNumFn(rawArgs, ::evalArg) { ceil(it) }
                "INT" -> singleNumFn(rawArgs, ::evalArg) { floor(it) }
                "LN" -> singleNumFn(rawArgs, ::evalArg) { ln(it) }
                "LOG" -> singleNumFn(rawArgs, ::evalArg) { log10(it) }
                "EXP" -> singleNumFn(rawArgs, ::evalArg) { exp(it) }
                "PI" -> EvalValue.Num(PI)
                "ROUND" -> {
                    if (rawArgs.isEmpty()) return EvalValue.Err("#ARGS")
                    val n = evalArg(rawArgs[0]).asDoubleOrNull() ?: return EvalValue.Err("#VALUE!")
                    val digits = if (rawArgs.size >= 2) (evalArg(rawArgs[1]).asDoubleOrNull()?.toInt() ?: 0) else 0
                    val factor = 10.0.pow(digits.coerceIn(-6, 9))
                    EvalValue.Num((n * factor).roundToLong() / factor)
                }
                "POWER" -> {
                    if (rawArgs.size < 2) return EvalValue.Err("#ARGS")
                    val a = evalArg(rawArgs[0]).asDoubleOrNull() ?: return EvalValue.Err("#VALUE!")
                    val b = evalArg(rawArgs[1]).asDoubleOrNull() ?: return EvalValue.Err("#VALUE!")
                    EvalValue.Num(a.pow(b))
                }
                "MOD" -> {
                    if (rawArgs.size < 2) return EvalValue.Err("#ARGS")
                    val a = evalArg(rawArgs[0]).asDoubleOrNull() ?: return EvalValue.Err("#VALUE!")
                    val b = evalArg(rawArgs[1]).asDoubleOrNull() ?: return EvalValue.Err("#VALUE!")
                    if (abs(b) < 1e-12) EvalValue.Err("#DIV/0!") else EvalValue.Num(a % b)
                }
                "CONCAT", "CONCATENATE" -> {
                    val vals = collectValues(rawArgs, numericOnly = false)
                    EvalValue.Str(vals.joinToString("") { it.asText() })
                }
                "UPPER" -> EvalValue.Str(rawArgs.firstOrNull()?.let { evalArg(it).asText().uppercase(Locale.US) }.orEmpty())
                "LOWER" -> EvalValue.Str(rawArgs.firstOrNull()?.let { evalArg(it).asText().lowercase(Locale.US) }.orEmpty())
                "TRIM" -> EvalValue.Str(rawArgs.firstOrNull()?.let { evalArg(it).asText().trim() }.orEmpty())
                "LEN" -> EvalValue.Num((rawArgs.firstOrNull()?.let { evalArg(it).asText().length } ?: 0).toDouble())
                "LEFT" -> {
                    if (rawArgs.isEmpty()) return EvalValue.Err("#ARGS")
                    val s = evalArg(rawArgs[0]).asText()
                    val n = rawArgs.getOrNull(1)?.let { evalArg(it).asDoubleOrNull()?.toInt() } ?: 1
                    EvalValue.Str(s.take(n.coerceAtLeast(0)))
                }
                "RIGHT" -> {
                    if (rawArgs.isEmpty()) return EvalValue.Err("#ARGS")
                    val s = evalArg(rawArgs[0]).asText()
                    val n = rawArgs.getOrNull(1)?.let { evalArg(it).asDoubleOrNull()?.toInt() } ?: 1
                    EvalValue.Str(s.takeLast(n.coerceAtLeast(0)))
                }
                else -> EvalValue.Err("#NAME?")
            }
        }

        private fun singleNumFn(
            args: List<String>,
            evalArg: (String) -> EvalValue,
            op: (Double) -> Double
        ): EvalValue {
            if (args.isEmpty()) return EvalValue.Err("#ARGS")
            val n = evalArg(args[0]).asDoubleOrNull() ?: return EvalValue.Err("#VALUE!")
            val out = op(n)
            return if (out.isNaN() || out.isInfinite()) EvalValue.Err("#NUM!") else EvalValue.Num(out)
        }

        private fun resolveSheetTarget(spec: String): Triple<Map<String, String>, String, String> {
            val trimmed = spec.trim()
            if (trimmed.contains("!")) {
                val (sheetRef, rangePart) = trimmed.split("!", limit = 2)
                val target = allSheets.entries.firstOrNull { it.key.equals(sheetRef, ignoreCase = true) }
                if (target != null) return Triple(target.value, target.key, rangePart)
            }
            return Triple(cells, activeSheetName, trimmed)
        }

        private fun matchesCriteria(v: EvalValue, criteria: String): Boolean {
            val num = v.asDoubleOrNull()
            return when {
                criteria.startsWith(">=") -> num != null && num >= (criteria.drop(2).trim().toDoubleOrNull() ?: return false)
                criteria.startsWith("<=") -> num != null && num <= (criteria.drop(2).trim().toDoubleOrNull() ?: return false)
                criteria.startsWith("<>") -> !v.asText().equals(criteria.drop(2).trim(), ignoreCase = true)
                criteria.startsWith(">") -> num != null && num > (criteria.drop(1).trim().toDoubleOrNull() ?: return false)
                criteria.startsWith("<") -> num != null && num < (criteria.drop(1).trim().toDoubleOrNull() ?: return false)
                criteria.startsWith("=") -> v.asText().equals(criteria.drop(1).trim(), ignoreCase = true)
                else -> v.asText().equals(criteria, ignoreCase = true)
            }
        }

        private fun matchStr(token: String): Boolean {
            if (input.startsWith(token, pos)) {
                pos += token.length
                return true
            }
            return false
        }
    }
}
