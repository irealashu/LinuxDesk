package com.example.ui.apps

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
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
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.History
import androidx.compose.material.icons.rounded.SwapVert
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableDoubleStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.material3.Surface
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.ui.theme.MonoFontFamily

@Composable
fun CalculatorApp(modifier: Modifier = Modifier) {
    val clipboard = LocalClipboardManager.current

    var mode by remember { mutableStateOf(CalculatorMode.STANDARD) }
    var showHistory by remember { mutableStateOf(false) }
    var copiedFeedback by remember { mutableStateOf(false) }

    // Standard & Scientific expression state
    var expression by remember { mutableStateOf("") }
    var displayText by remember { mutableStateOf("0") }
    var lastEquation by remember { mutableStateOf("") }
    var justEvaluated by remember { mutableStateOf(false) }
    var angleDegrees by remember { mutableStateOf(true) }
    var secondFn by remember { mutableStateOf(false) }
    var memoryValue by remember { mutableDoubleStateOf(0.0) }
    var hasMemory by remember { mutableStateOf(false) }

    var historySeq by remember { mutableLongStateOf(1L) }
    val history = remember { mutableStateListOf<CalcHistoryItem>() }

    // Live preview for incomplete multi-step expressions
    val livePreview = remember(expression, angleDegrees, justEvaluated) {
        if (justEvaluated || expression.isBlank()) {
            ""
        } else {
            val hasOperatorOrFn = expression.any { it in "+-×÷^!(%π" } || expression.any { it.isLetter() }
            if (!hasOperatorOrFn) "" else {
                CalculatorEngine.evaluateExpression(expression, angleDegrees).getOrNull()?.let {
                    "= ${CalculatorEngine.formatResult(it)}"
                }.orEmpty()
            }
        }
    }

    LaunchedEffect(copiedFeedback) {
        if (copiedFeedback) {
            kotlinx.coroutines.delay(1400L)
            copiedFeedback = false
        }
    }

    fun currentNumericValue(): Double? {
        if (expression.isNotBlank()) {
            CalculatorEngine.evaluateExpression(expression, angleDegrees).getOrNull()?.let { return it }
        }
        return displayText.replace(",", "").toDoubleOrNull()
    }

    fun appendToken(token: String) {
        val isOperator = token in setOf("+", "-", "×", "÷", "^", " mod ")
        if (justEvaluated) {
            if (isOperator) {
                val seed = if (displayText == "Error") "0" else displayText.replace(",", "")
                expression = seed + token
                displayText = expression
                justEvaluated = false
                return
            } else {
                expression = ""
                lastEquation = ""
                justEvaluated = false
            }
        }
        if (expression == "0" && token.length == 1 && token[0].isDigit()) {
            expression = token
        } else if (isOperator && expression.isEmpty()) {
            expression = "0$token"
        } else if (isOperator && expression.isNotEmpty() && expression.last() in "+-×÷^") {
            expression = expression.dropLast(1) + token
        } else {
            expression += token
        }
        displayText = expression.ifEmpty { "0" }
    }

    fun evaluateNow() {
        val exprToEval = expression.ifBlank { displayText.replace(",", "") }
        if (exprToEval.isBlank() || exprToEval == "Error") return
        val res = CalculatorEngine.evaluateExpression(exprToEval, angleDegrees)
        res.fold(
            onSuccess = { num ->
                val formatted = CalculatorEngine.formatResult(num)
                lastEquation = "$exprToEval ="
                displayText = formatted
                expression = formatted.replace(",", "")
                justEvaluated = true
                if (exprToEval != formatted.replace(",", "")) {
                    history.add(0, CalcHistoryItem(historySeq++, exprToEval, formatted))
                    if (history.size > 40) history.removeAt(history.lastIndex)
                }
            },
            onFailure = {
                lastEquation = exprToEval
                displayText = "Error"
                expression = ""
                justEvaluated = true
            }
        )
    }

    fun applyImmediateUnary(labelPrefix: String, compute: (Double) -> Double) {
        val v = currentNumericValue() ?: return
        val out = compute(v)
        val formatted = CalculatorEngine.formatResult(out)
        val rawIn = CalculatorEngine.formatResult(v, groupThousands = false)
        lastEquation = "$labelPrefix($rawIn) ="
        displayText = formatted
        expression = if (formatted == "Error") "" else formatted.replace(",", "")
        justEvaluated = true
        if (formatted != "Error") {
            history.add(0, CalcHistoryItem(historySeq++, "$labelPrefix($rawIn)", formatted))
            if (history.size > 40) history.removeAt(history.lastIndex)
        }
    }

    fun handleStandardKey(key: String) {
        when (key) {
            "C" -> {
                expression = ""
                displayText = "0"
                lastEquation = ""
                justEvaluated = false
            }
            "CE" -> {
                expression = ""
                displayText = "0"
                justEvaluated = false
            }
            "⌫" -> {
                if (justEvaluated || displayText == "Error") {
                    expression = ""
                    displayText = "0"
                    justEvaluated = false
                } else if (expression.isNotEmpty()) {
                    expression = when {
                        expression.endsWith(" mod ") -> expression.dropLast(5)
                        else -> expression.dropLast(1)
                    }
                    displayText = expression.ifEmpty { "0" }
                }
            }
            "=" -> evaluateNow()
            "±" -> {
                val v = currentNumericValue() ?: return
                val neg = CalculatorEngine.formatResult(-v, groupThousands = false)
                expression = neg
                displayText = CalculatorEngine.formatResult(-v)
                justEvaluated = false
            }
            "1/x" -> applyImmediateUnary("1/") { if (it == 0.0) Double.NaN else 1.0 / it }
            "x²" -> applyImmediateUnary("sqr") { it * it }
            "x³" -> applyImmediateUnary("cube") { it * it * it }
            "√" -> {
                if (mode == CalculatorMode.SCIENTIFIC) appendToken("√(")
                else applyImmediateUnary("√") { if (it < 0.0) Double.NaN else kotlin.math.sqrt(it) }
            }
            "∛" -> appendToken("∛(")
            "xʸ" -> appendToken("^")
            "n!" -> appendToken("!")
            "|x|" -> appendToken("abs(")
            "mod" -> appendToken(" mod ")
            "sin", "cos", "tan", "asin", "acos", "atan", "ln", "log" -> appendToken("$key(")
            "eˣ" -> appendToken("exp(")
            "10ˣ" -> appendToken("10^(")
            "DEG", "RAD" -> angleDegrees = !angleDegrees
            "2nd" -> secondFn = !secondFn
            "." -> {
                val lastSegment = expression.takeLastWhile { it.isDigit() || it == '.' }
                if (justEvaluated) {
                    expression = "0."
                    displayText = expression
                    justEvaluated = false
                } else if (!lastSegment.contains('.')) {
                    if (lastSegment.isEmpty()) appendToken("0.") else appendToken(".")
                }
            }
            else -> appendToken(key)
        }
    }

    fun handleMemory(op: String) {
        val cur = currentNumericValue() ?: 0.0
        when (op) {
            "MC" -> { memoryValue = 0.0; hasMemory = false }
            "MR" -> {
                if (hasMemory) {
                    val raw = CalculatorEngine.formatResult(memoryValue, groupThousands = false)
                    if (justEvaluated || expression.isEmpty() || expression == "0") {
                        expression = raw
                    } else {
                        expression += raw
                    }
                    displayText = expression
                    justEvaluated = false
                }
            }
            "M+" -> { memoryValue += cur; hasMemory = true }
            "M-" -> { memoryValue -= cur; hasMemory = true }
            "MS" -> { memoryValue = cur; hasMemory = true }
        }
    }

    Column(
        modifier = modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background)
            .padding(horizontal = 10.dp, vertical = 8.dp)
            .testTag("calculator_app")
    ) {
        // Mode Switcher Bar + History & Copy Actions
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            LazyRow(
                modifier = Modifier.weight(1f),
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                items(CalculatorMode.entries) { m ->
                    val selected = mode == m
                    FilterChip(
                        selected = selected,
                        onClick = {
                            mode = m
                            showHistory = false
                        },
                        label = { Text(m.label, fontSize = 11.sp, maxLines = 1) },
                        colors = FilterChipDefaults.filterChipColors(
                            selectedContainerColor = MaterialTheme.colorScheme.primary.copy(alpha = 0.20f),
                            selectedLabelColor = MaterialTheme.colorScheme.primary
                        ),
                        modifier = Modifier.height(30.dp).testTag("calc_mode_${m.name.lowercase()}")
                    )
                }
            }

            if (mode == CalculatorMode.STANDARD || mode == CalculatorMode.SCIENTIFIC) {
                IconButton(
                    onClick = {
                        clipboard.setText(AnnotatedString(displayText))
                        copiedFeedback = true
                    },
                    modifier = Modifier.size(32.dp).testTag("calc_copy_btn")
                ) {
                    Icon(
                        imageVector = if (copiedFeedback) Icons.Rounded.Check else Icons.Rounded.ContentCopy,
                        contentDescription = "Copy Result",
                        tint = if (copiedFeedback) Color(0xFF4CAF50) else MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.size(17.dp)
                    )
                }
                IconButton(
                    onClick = { showHistory = !showHistory },
                    modifier = Modifier.size(32.dp).testTag("calc_history_btn")
                ) {
                    Icon(
                        imageVector = Icons.Rounded.History,
                        contentDescription = "Calculation History",
                        tint = if (showHistory) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.size(18.dp)
                    )
                }
            }
        }

        Spacer(Modifier.height(6.dp))

        when {
            showHistory && (mode == CalculatorMode.STANDARD || mode == CalculatorMode.SCIENTIFIC) -> {
                CalculatorHistoryPanel(
                    history = history,
                    onSelectResult = { item ->
                        val raw = item.result.replace(",", "")
                        expression = raw
                        displayText = item.result
                        lastEquation = "${item.expression} ="
                        justEvaluated = true
                        showHistory = false
                    },
                    onClearHistory = { history.clear() },
                    modifier = Modifier.weight(1f)
                )
            }

            mode == CalculatorMode.STANDARD || mode == CalculatorMode.SCIENTIFIC -> {
                // Zero-Overflow Adaptive Display Card
                CalculatorDisplayCard(
                    equationLine = lastEquation,
                    mainDisplay = displayText,
                    livePreview = livePreview,
                    memoryBadge = if (hasMemory) "M ${CalculatorEngine.formatResult(memoryValue)}" else null,
                    angleBadge = if (mode == CalculatorMode.SCIENTIFIC) (if (angleDegrees) "DEG" else "RAD") else null
                )

                Spacer(Modifier.height(6.dp))

                // Memory Register Bar
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    listOf("MC", "MR", "M+", "M-", "MS").forEach { memKey ->
                        val enabled = if (memKey == "MC" || memKey == "MR") hasMemory else true
                        Box(
                            modifier = Modifier
                                .weight(1f)
                                .height(30.dp)
                                .clip(RoundedCornerShape(8.dp))
                                .background(MaterialTheme.colorScheme.surface)
                                .clickable(enabled = enabled) { handleMemory(memKey) },
                            contentAlignment = Alignment.Center
                        ) {
                            Text(
                                text = memKey,
                                fontSize = 11.sp,
                                fontWeight = FontWeight.SemiBold,
                                color = if (enabled) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.35f)
                            )
                        }
                    }
                }

                Spacer(Modifier.height(6.dp))

                val rows = if (mode == CalculatorMode.STANDARD) {
                    listOf(
                        listOf("%", "CE", "C", "⌫"),
                        listOf("1/x", "x²", "√", "÷"),
                        listOf("7", "8", "9", "×"),
                        listOf("4", "5", "6", "-"),
                        listOf("1", "2", "3", "+"),
                        listOf("±", "0", ".", "=")
                    )
                } else {
                    val trig1 = if (secondFn) "asin" else "sin"
                    val trig2 = if (secondFn) "acos" else "cos"
                    val trig3 = if (secondFn) "atan" else "tan"
                    val log1 = if (secondFn) "eˣ" else "ln"
                    val log2 = if (secondFn) "10ˣ" else "log"
                    val rootKey = if (secondFn) "∛" else "√"
                    val powKey = if (secondFn) "x³" else "x²"
                    listOf(
                        listOf(if (angleDegrees) "DEG" else "RAD", "2nd", "(", ")", "C"),
                        listOf(trig1, trig2, trig3, log1, log2),
                        listOf("π", "e", powKey, "xʸ", "⌫"),
                        listOf(rootKey, "7", "8", "9", "÷"),
                        listOf("n!", "4", "5", "6", "×"),
                        listOf("|x|", "1", "2", "3", "-"),
                        listOf("mod", "±", "0", ".", "+"),
                        listOf("%", "1/x", "CE", "=")
                    )
                }

                Column(
                    modifier = Modifier.weight(1f),
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    rows.forEach { row ->
                        Row(
                            modifier = Modifier.weight(1f).fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            row.forEach { key ->
                                val isEquals = key == "="
                                val isDanger = key == "C" || key == "CE"
                                val isHighlight = (key == "2nd" && secondFn) || key == "DEG" || key == "RAD"
                                val isOp = key in setOf("÷", "×", "-", "+", "⌫", "%", "1/x", "x²", "x³", "√", "∛", "xʸ", "mod", "(", ")", "n!", "|x|", "π", "e", "sin", "cos", "tan", "asin", "acos", "atan", "ln", "log", "eˣ", "10ˣ")
                                val bg = when {
                                    isEquals -> MaterialTheme.colorScheme.primary
                                    isHighlight -> MaterialTheme.colorScheme.primary.copy(alpha = 0.22f)
                                    isOp || isDanger -> MaterialTheme.colorScheme.surfaceVariant
                                    else -> MaterialTheme.colorScheme.surface
                                }
                                val fg = when {
                                    isEquals -> MaterialTheme.colorScheme.onPrimary
                                    isDanger -> Color(0xFFEF5350)
                                    isHighlight || isOp -> MaterialTheme.colorScheme.primary
                                    else -> MaterialTheme.colorScheme.onSurface
                                }
                                val keyWeight = if (mode == CalculatorMode.SCIENTIFIC && isEquals) 2f else 1f
                                Box(
                                    modifier = Modifier
                                        .weight(keyWeight)
                                        .fillMaxSize()
                                        .clip(RoundedCornerShape(10.dp))
                                        .background(bg)
                                        .clickable { handleStandardKey(key) }
                                        .testTag("calc_key_$key"),
                                    contentAlignment = Alignment.Center
                                ) {
                                    Text(
                                        text = key,
                                        fontSize = if (mode == CalculatorMode.SCIENTIFIC) 14.sp else 18.sp,
                                        fontWeight = if (isEquals || !isOp) FontWeight.SemiBold else FontWeight.Medium,
                                        color = fg,
                                        maxLines = 1
                                    )
                                }
                            }
                        }
                    }
                }
            }

            mode == CalculatorMode.PROGRAMMER -> {
                ProgrammerCalculatorPane(modifier = Modifier.weight(1f))
            }

            mode == CalculatorMode.CONVERTER -> {
                UnitConverterPane(modifier = Modifier.weight(1f))
            }
        }
    }
}

@Composable
private fun CalculatorDisplayCard(
    equationLine: String,
    mainDisplay: String,
    livePreview: String,
    memoryBadge: String?,
    angleBadge: String?
) {
    val exprScroll = rememberScrollState()
    val mainScroll = rememberScrollState()

    val adaptiveFontSize = when {
        mainDisplay.length <= 10 -> 34.sp
        mainDisplay.length <= 14 -> 27.sp
        mainDisplay.length <= 18 -> 22.sp
        else -> 18.sp
    }

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(14.dp))
            .background(MaterialTheme.colorScheme.surface)
            .border(0.75.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.35f), RoundedCornerShape(14.dp))
            .padding(horizontal = 14.dp, vertical = 12.dp),
        horizontalAlignment = Alignment.End
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                if (angleBadge != null) {
                    Text(
                        text = angleBadge,
                        fontFamily = MonoFontFamily,
                        fontSize = 10.sp,
                        fontWeight = FontWeight.Bold,
                        color = MaterialTheme.colorScheme.primary,
                        modifier = Modifier
                            .clip(RoundedCornerShape(4.dp))
                            .background(MaterialTheme.colorScheme.primary.copy(alpha = 0.14f))
                            .padding(horizontal = 5.dp, vertical = 2.dp)
                    )
                }
                if (memoryBadge != null) {
                    Text(
                        text = memoryBadge,
                        fontFamily = MonoFontFamily,
                        fontSize = 10.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier
                            .clip(RoundedCornerShape(4.dp))
                            .background(MaterialTheme.colorScheme.surfaceVariant)
                            .padding(horizontal = 5.dp, vertical = 2.dp)
                    )
                }
            }

            Box(
                modifier = Modifier
                    .weight(1f)
                    .padding(start = 8.dp)
                    .horizontalScroll(exprScroll, reverseScrolling = true),
                contentAlignment = Alignment.CenterEnd
            ) {
                Text(
                    text = equationLine.ifEmpty { " " },
                    fontFamily = MonoFontFamily,
                    fontSize = 12.sp,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    softWrap = false
                )
            }
        }

        Spacer(Modifier.height(6.dp))

        Box(
            modifier = Modifier
                .fillMaxWidth()
                .horizontalScroll(mainScroll, reverseScrolling = true),
            contentAlignment = Alignment.CenterEnd
        ) {
            Text(
                text = mainDisplay,
                fontFamily = MonoFontFamily,
                fontSize = adaptiveFontSize,
                fontWeight = FontWeight.Bold,
                color = MaterialTheme.colorScheme.onSurface,
                textAlign = TextAlign.End,
                maxLines = 1,
                softWrap = false,
                modifier = Modifier.testTag("calculator_display")
            )
        }

        if (livePreview.isNotEmpty()) {
            Spacer(Modifier.height(2.dp))
            Text(
                text = livePreview,
                fontFamily = MonoFontFamily,
                fontSize = 14.sp,
                color = MaterialTheme.colorScheme.primary,
                maxLines = 1,
                softWrap = false,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}

@Composable
private fun CalculatorHistoryPanel(
    history: List<CalcHistoryItem>,
    onSelectResult: (CalcHistoryItem) -> Unit,
    onClearHistory: () -> Unit,
    modifier: Modifier = Modifier
) {
    Column(
        modifier = modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(14.dp))
            .background(MaterialTheme.colorScheme.surface)
            .padding(12.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = "Calculation History (${history.size})",
                style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.Bold,
                color = MaterialTheme.colorScheme.onSurface
            )
            if (history.isNotEmpty()) {
                IconButton(onClick = onClearHistory, modifier = Modifier.size(30.dp)) {
                    Icon(
                        imageVector = Icons.Rounded.DeleteOutline,
                        contentDescription = "Clear History",
                        tint = MaterialTheme.colorScheme.error,
                        modifier = Modifier.size(18.dp)
                    )
                }
            }
        }
        HorizontalDivider(modifier = Modifier.padding(vertical = 6.dp))
        if (history.isEmpty()) {
            Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                Text(
                    text = "No calculations yet. Tap '=' to record history.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        } else {
            LazyColumn(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                items(history, key = { it.id }) { item ->
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(10.dp))
                            .background(MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.55f))
                            .clickable { onSelectResult(item) }
                            .padding(horizontal = 12.dp, vertical = 8.dp),
                        horizontalAlignment = Alignment.End
                    ) {
                        Text(
                            text = "${item.expression} =",
                            fontFamily = MonoFontFamily,
                            fontSize = 12.sp,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        Text(
                            text = item.result,
                            fontFamily = MonoFontFamily,
                            fontSize = 18.sp,
                            fontWeight = FontWeight.Bold,
                            color = MaterialTheme.colorScheme.onSurface,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun ProgrammerCalculatorPane(modifier: Modifier = Modifier) {
    var activeBase by remember { mutableStateOf(ProgrammerBase.DEC) }
    var currentValue by remember { mutableLongStateOf(0L) }
    var storedValue by remember { mutableStateOf<Long?>(null) }
    var pendingOp by remember { mutableStateOf<String?>(null) }
    var resetNext by remember { mutableStateOf(false) }

    fun pressDigit(d: String) {
        val curText = if (resetNext || currentValue == 0L) "" else CalculatorEngine.formatInBase(currentValue, activeBase).replace(" ", "")
        resetNext = false
        val nextText = curText + d
        CalculatorEngine.parseFromBase(nextText, activeBase)?.let { currentValue = it }
    }

    fun pressOp(op: String) {
        when (op) {
            "C" -> {
                currentValue = 0L
                storedValue = null
                pendingOp = null
                resetNext = false
            }
            "⌫" -> {
                val raw = CalculatorEngine.formatInBase(currentValue, activeBase).replace(" ", "")
                val dropped = raw.dropLast(1)
                currentValue = CalculatorEngine.parseFromBase(dropped, activeBase) ?: 0L
            }
            "NOT" -> {
                currentValue = currentValue.inv()
                resetNext = true
            }
            "=" -> {
                val a = storedValue
                val p = pendingOp
                if (a != null && p != null) {
                    currentValue = CalculatorEngine.applyBitwiseOp(p, a, currentValue)
                    storedValue = null
                    pendingOp = null
                    resetNext = true
                }
            }
            else -> {
                val a = storedValue
                val p = pendingOp
                if (a != null && p != null && !resetNext) {
                    currentValue = CalculatorEngine.applyBitwiseOp(p, a, currentValue)
                }
                storedValue = currentValue
                pendingOp = op
                resetNext = true
            }
        }
    }

    Column(modifier = modifier.fillMaxWidth()) {
        // Simultaneous HEX / DEC / OCT / BIN Readout
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(12.dp))
                .background(MaterialTheme.colorScheme.surface)
                .border(0.75.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.35f), RoundedCornerShape(12.dp))
                .padding(10.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp)
        ) {
            if (pendingOp != null && storedValue != null) {
                Text(
                    text = "${CalculatorEngine.formatInBase(storedValue!!, activeBase)} $pendingOp",
                    fontFamily = MonoFontFamily,
                    fontSize = 11.sp,
                    color = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.align(Alignment.End)
                )
            }
            ProgrammerBase.entries.forEach { base ->
                val isSelected = base == activeBase
                val formatted = CalculatorEngine.formatInBase(currentValue, base)
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(6.dp))
                        .background(if (isSelected) MaterialTheme.colorScheme.primary.copy(alpha = 0.16f) else Color.Transparent)
                        .clickable { activeBase = base }
                        .padding(horizontal = 8.dp, vertical = 4.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = base.label,
                        fontFamily = MonoFontFamily,
                        fontSize = 11.sp,
                        fontWeight = FontWeight.Bold,
                        color = if (isSelected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.width(36.dp)
                    )
                    Box(
                        modifier = Modifier
                            .weight(1f)
                            .horizontalScroll(rememberScrollState(), reverseScrolling = true),
                        contentAlignment = Alignment.CenterEnd
                    ) {
                        Text(
                            text = formatted,
                            fontFamily = MonoFontFamily,
                            fontSize = if (isSelected) 16.sp else 12.sp,
                            fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Normal,
                            color = MaterialTheme.colorScheme.onSurface,
                            maxLines = 1,
                            softWrap = false
                        )
                    }
                }
            }
        }

        Spacer(Modifier.height(6.dp))

        // Bitwise Operators Row
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(5.dp)
        ) {
            listOf("AND", "OR", "XOR", "NOT", "<<", ">>").forEach { op ->
                Box(
                    modifier = Modifier
                        .weight(1f)
                        .height(34.dp)
                        .clip(RoundedCornerShape(8.dp))
                        .background(MaterialTheme.colorScheme.surfaceVariant)
                        .clickable { pressOp(op) },
                    contentAlignment = Alignment.Center
                ) {
                    Text(op, fontFamily = MonoFontFamily, fontSize = 11.sp, fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.primary)
                }
            }
        }

        Spacer(Modifier.height(6.dp))

        val rows = listOf(
            listOf("A", "B", "C", "⌫"),
            listOf("D", "E", "F", "÷"),
            listOf("7", "8", "9", "×"),
            listOf("4", "5", "6", "-"),
            listOf("1", "2", "3", "+"),
            listOf("C", "0", "=")
        )
        Column(
            modifier = Modifier.weight(1f),
            verticalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            rows.forEach { row ->
                Row(
                    modifier = Modifier.weight(1f).fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    row.forEach { key ->
                        val isHexLetter = key in setOf("A", "B", "C", "D", "E", "F") && row != rows.last()
                        val isClear = key == "C" && row == rows.last()
                        val isEquals = key == "="
                        val isOp = key in setOf("÷", "×", "-", "+", "⌫")
                        val digitVal = when {
                            isClear || isEquals || isOp -> null
                            key.length == 1 && key[0].isDigit() -> key[0] - '0'
                            isHexLetter -> 10 + (key[0] - 'A')
                            else -> null
                        }
                        val enabled = digitVal == null || digitVal < activeBase.radix
                        val bg = when {
                            isEquals -> MaterialTheme.colorScheme.primary
                            isOp || isClear -> MaterialTheme.colorScheme.surfaceVariant
                            !enabled -> MaterialTheme.colorScheme.surface.copy(alpha = 0.4f)
                            else -> MaterialTheme.colorScheme.surface
                        }
                        val fg = when {
                            isEquals -> MaterialTheme.colorScheme.onPrimary
                            isClear -> Color(0xFFEF5350)
                            isOp -> MaterialTheme.colorScheme.primary
                            !enabled -> MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.25f)
                            else -> MaterialTheme.colorScheme.onSurface
                        }
                        Box(
                            modifier = Modifier
                                .weight(if (isEquals) 2f else 1f)
                                .fillMaxSize()
                                .clip(RoundedCornerShape(10.dp))
                                .background(bg)
                                .clickable(enabled = enabled) {
                                    if (digitVal != null) pressDigit(key) else pressOp(key)
                                },
                            contentAlignment = Alignment.Center
                        ) {
                            Text(
                                text = key,
                                fontFamily = MonoFontFamily,
                                fontSize = 16.sp,
                                fontWeight = FontWeight.SemiBold,
                                color = fg
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun UnitConverterPane(modifier: Modifier = Modifier) {
    var category by remember { mutableStateOf(UnitCategory.LENGTH) }
    val units = remember(category) { CalculatorEngine.unitsFor(category) }
    var fromIdx by remember(category) { mutableIntStateOf(0) }
    var toIdx by remember(category) { mutableIntStateOf(1.coerceAtMost(units.lastIndex)) }
    var inputText by remember { mutableStateOf("1") }
    var showFromMenu by remember { mutableStateOf(false) }
    var showToMenu by remember { mutableStateOf(false) }

    val fromUnit = units[fromIdx.coerceIn(0, units.lastIndex)]
    val toUnit = units[toIdx.coerceIn(0, units.lastIndex)]
    val parsedInput = inputText.toDoubleOrNull() ?: 0.0
    val convertedVal = CalculatorEngine.convertUnit(parsedInput, category, fromUnit, toUnit)
    val convertedText = CalculatorEngine.formatResult(convertedVal)

    Column(modifier = modifier.fillMaxWidth()) {
        LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            items(UnitCategory.entries) { cat ->
                FilterChip(
                    selected = category == cat,
                    onClick = { category = cat },
                    label = { Text(cat.label, fontSize = 11.sp) },
                    colors = FilterChipDefaults.filterChipColors(
                        selectedContainerColor = MaterialTheme.colorScheme.primary.copy(alpha = 0.2f),
                        selectedLabelColor = MaterialTheme.colorScheme.primary
                    ),
                    modifier = Modifier.height(30.dp)
                )
            }
        }

        Spacer(Modifier.height(8.dp))

        // From & To Conversion Cards
        Surface(
            shape = RoundedCornerShape(14.dp),
            color = MaterialTheme.colorScheme.surface,
            modifier = Modifier
                .fillMaxWidth()
                .border(0.75.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.35f), RoundedCornerShape(14.dp))
        ) {
            Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                // FROM Row
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Box {
                        Text(
                            text = "${fromUnit.label} (${fromUnit.symbol}) ▾",
                            fontSize = 12.sp,
                            fontWeight = FontWeight.SemiBold,
                            color = MaterialTheme.colorScheme.primary,
                            modifier = Modifier
                                .clip(RoundedCornerShape(8.dp))
                                .background(MaterialTheme.colorScheme.primary.copy(alpha = 0.14f))
                                .clickable { showFromMenu = true }
                                .padding(horizontal = 10.dp, vertical = 6.dp)
                        )
                        DropdownMenu(expanded = showFromMenu, onDismissRequest = { showFromMenu = false }) {
                            units.forEachIndexed { idx, u ->
                                DropdownMenuItem(
                                    text = { Text("${u.label} (${u.symbol})", fontSize = 13.sp) },
                                    onClick = { fromIdx = idx; showFromMenu = false }
                                )
                            }
                        }
                    }
                    Box(
                        modifier = Modifier
                            .weight(1f)
                            .padding(start = 10.dp)
                            .horizontalScroll(rememberScrollState(), reverseScrolling = true),
                        contentAlignment = Alignment.CenterEnd
                    ) {
                        Text(
                            text = inputText.ifEmpty { "0" },
                            fontFamily = MonoFontFamily,
                            fontSize = 24.sp,
                            fontWeight = FontWeight.Bold,
                            color = MaterialTheme.colorScheme.onSurface,
                            maxLines = 1,
                            softWrap = false
                        )
                    }
                }

                // Swap Divider
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    HorizontalDivider(modifier = Modifier.weight(1f))
                    IconButton(
                        onClick = {
                            val tmp = fromIdx
                            fromIdx = toIdx
                            toIdx = tmp
                        },
                        modifier = Modifier.size(32.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.SwapVert,
                            contentDescription = "Swap Units",
                            tint = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.size(18.dp)
                        )
                    }
                    HorizontalDivider(modifier = Modifier.weight(1f))
                }

                // TO Row
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Box {
                        Text(
                            text = "${toUnit.label} (${toUnit.symbol}) ▾",
                            fontSize = 12.sp,
                            fontWeight = FontWeight.SemiBold,
                            color = MaterialTheme.colorScheme.onSurface,
                            modifier = Modifier
                                .clip(RoundedCornerShape(8.dp))
                                .background(MaterialTheme.colorScheme.surfaceVariant)
                                .clickable { showToMenu = true }
                                .padding(horizontal = 10.dp, vertical = 6.dp)
                        )
                        DropdownMenu(expanded = showToMenu, onDismissRequest = { showToMenu = false }) {
                            units.forEachIndexed { idx, u ->
                                DropdownMenuItem(
                                    text = { Text("${u.label} (${u.symbol})", fontSize = 13.sp) },
                                    onClick = { toIdx = idx; showToMenu = false }
                                )
                            }
                        }
                    }
                    Box(
                        modifier = Modifier
                            .weight(1f)
                            .padding(start = 10.dp)
                            .horizontalScroll(rememberScrollState(), reverseScrolling = true),
                        contentAlignment = Alignment.CenterEnd
                    ) {
                        Text(
                            text = convertedText,
                            fontFamily = MonoFontFamily,
                            fontSize = 24.sp,
                            fontWeight = FontWeight.Bold,
                            color = MaterialTheme.colorScheme.primary,
                            maxLines = 1,
                            softWrap = false
                        )
                    }
                }
            }
        }

        Spacer(Modifier.height(10.dp))

        // Clean Converter Numeric Keypad
        val pad = listOf(
            listOf("7", "8", "9"),
            listOf("4", "5", "6"),
            listOf("1", "2", "3"),
            listOf(if (category == UnitCategory.TEMP) "±" else "00", "0", "."),
            listOf("C", "⌫")
        )
        Column(
            modifier = Modifier.weight(1f),
            verticalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            pad.forEach { row ->
                Row(
                    modifier = Modifier.weight(1f).fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    row.forEach { key ->
                        val isAction = key in setOf("C", "⌫", "±")
                        Box(
                            modifier = Modifier
                                .weight(1f)
                                .fillMaxSize()
                                .clip(RoundedCornerShape(10.dp))
                                .background(if (isAction) MaterialTheme.colorScheme.surfaceVariant else MaterialTheme.colorScheme.surface)
                                .clickable {
                                    when (key) {
                                        "C" -> inputText = "0"
                                        "⌫" -> inputText = if (inputText.length <= 1 || inputText == "-0") "0" else inputText.dropLast(1)
                                        "±" -> inputText = if (inputText.startsWith("-")) inputText.removePrefix("-") else "-$inputText"
                                        "." -> if (!inputText.contains('.')) inputText += "."
                                        "00" -> inputText = if (inputText == "0" || inputText == "-0") inputText else inputText + "00"
                                        else -> inputText = if (inputText == "0") key else inputText + key
                                    }
                                },
                            contentAlignment = Alignment.Center
                        ) {
                            Text(
                                text = key,
                                fontSize = 18.sp,
                                fontWeight = FontWeight.SemiBold,
                                color = when (key) {
                                    "C" -> Color(0xFFEF5350)
                                    "⌫", "±" -> MaterialTheme.colorScheme.primary
                                    else -> MaterialTheme.colorScheme.onSurface
                                }
                            )
                        }
                    }
                }
            }
        }
    }
}
