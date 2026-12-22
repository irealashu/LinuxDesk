package com.example.linux.nativebridge

/**
 * Immutable terminal line paired with a monotonic ID so Compose LazyColumn skips recomposing
 * unchanged scrollback lines during live PTY streaming.
 */
data class NumberedLine(
    val id: Long,
    val text: String
)

/**
 * Stateful VT100/ANSI stream processor for live interactive PRoot / BusyBox / Chroot PTY output.
 * - Preserves SGR color/style codes (\u001B[...m) for rich terminal rendering
 * - Correctly handles both CRLF (\r\n) PTY newlines AND standalone \r carriage-return overwrites
 *   (e.g., apt / apk / wget progress bars), \b backspaces, and \t tabs
 * - Handles CSI clear-screen (2J/3J), erase-line (K), and strips OSC window titles / DEC private modes
 */
class TerminalStreamBuffer(private val maxLines: Int = 10_000) {

    private val completedLines = ArrayDeque<NumberedLine>()
    private val currentLine = StringBuilder()
    private var savedMainLines: List<NumberedLine>? = null
    private var savedMainCurrentLine: String? = null
    private var inAltScreen = false
    private var nextLineId = 1L
    private var activeLineId = nextLineId++
    private var pendingCarriageReturn = false

    private enum class State { NORMAL, ESC, ESC_CHARSET, CSI, OSC, OSC_ESC }
    private var state = State.NORMAL
    private val escBuf = StringBuilder()

    @Synchronized
    fun clear() {
        completedLines.clear()
        currentLine.clear()
        savedMainLines = null
        savedMainCurrentLine = null
        inAltScreen = false
        activeLineId = nextLineId++
        pendingCarriageReturn = false
        state = State.NORMAL
        escBuf.clear()
    }

    @Synchronized
    fun appendLine(line: String) {
        completedLines.addLast(NumberedLine(nextLineId++, line))
        trimScrollback()
    }

    @Synchronized
    fun feed(text: String) {
        for (ch in text) {
            when (state) {
                State.NORMAL -> when (ch) {
                    '\u001B' -> {
                        state = State.ESC
                        escBuf.clear()
                    }
                    '\r' -> {
                        // Defer overwrite until a non-\n character arrives so CRLF (\r\n) keeps line content intact
                        pendingCarriageReturn = true
                    }
                    '\n' -> {
                        pendingCarriageReturn = false
                        completedLines.addLast(NumberedLine(activeLineId, currentLine.toString()))
                        currentLine.clear()
                        activeLineId = nextLineId++
                        trimScrollback()
                    }
                    '\b' -> {
                        pendingCarriageReturn = false
                        deleteLastVisibleChar()
                    }
                    '\u0007' -> {
                        // Bell - ignore
                    }
                    '\t' -> {
                        consumePendingCr()
                        currentLine.append("    ")
                    }
                    else -> {
                        if (ch.code >= 0x20) {
                            consumePendingCr()
                            currentLine.append(ch)
                        }
                    }
                }

                State.ESC -> when (ch) {
                    '[' -> {
                        state = State.CSI
                        escBuf.clear()
                    }
                    ']' -> {
                        state = State.OSC
                        escBuf.clear()
                    }
                    '(', ')', '*', '+' -> {
                        // Consume the following G0/G1/G2/G3 charset designator byte (e.g. 'B', '0')
                        state = State.ESC_CHARSET
                    }
                    else -> {
                        state = State.NORMAL
                    }
                }

                State.ESC_CHARSET -> {
                    state = State.NORMAL
                }

                State.CSI -> {
                    if (ch.code in 0x40..0x7E) {
                        handleCsi(escBuf.toString(), ch)
                        state = State.NORMAL
                    } else {
                        escBuf.append(ch)
                    }
                }

                State.OSC -> when (ch) {
                    '\u0007' -> state = State.NORMAL
                    '\u001B' -> state = State.OSC_ESC
                    else -> { /* ignore title payload */ }
                }

                State.OSC_ESC -> {
                    state = State.NORMAL
                }
            }
        }
    }

    private fun consumePendingCr() {
        if (pendingCarriageReturn) {
            currentLine.clear()
            pendingCarriageReturn = false
        }
    }

    private fun deleteLastVisibleChar() {
        if (currentLine.isEmpty()) return
        // Skip backward over any trailing ANSI SGR escape sequence so backspace never corrupts ESC[...m
        var idx = currentLine.length - 1
        while (idx >= 0) {
            if (currentLine[idx] == 'm') {
                val escStart = currentLine.lastIndexOf("\u001B[", idx)
                if (escStart >= 0) {
                    val body = currentLine.substring(escStart + 2, idx)
                    if (body.all { it in '0'..'9' || it == ';' || it == ':' }) {
                        idx = escStart - 1
                        continue
                    }
                }
            }
            currentLine.deleteCharAt(idx)
            return
        }
    }

    private fun handleCsi(params: String, finalChar: Char) {
        when (finalChar) {
            'm' -> {
                consumePendingCr()
                currentLine.append("\u001B[").append(params).append('m')
            }
            'J' -> {
                when (params) {
                    "2", "3" -> {
                        completedLines.clear()
                        currentLine.clear()
                        activeLineId = nextLineId++
                        pendingCarriageReturn = false
                    }
                    "", "0", "1" -> {
                        // Erase from/to cursor on active line without wiping scrollback history
                        if (pendingCarriageReturn || params == "1") {
                            currentLine.clear()
                            pendingCarriageReturn = false
                        }
                    }
                }
            }
            'K' -> {
                when (params) {
                    "2", "1" -> {
                        currentLine.clear()
                        pendingCarriageReturn = false
                    }
                    "", "0" -> {
                        if (pendingCarriageReturn) {
                            currentLine.clear()
                            pendingCarriageReturn = false
                        }
                    }
                }
            }
            'h' -> {
                if (params == "?1049" || params == "?47" || params == "?1047") {
                    if (!inAltScreen) {
                        savedMainLines = completedLines.toList()
                        savedMainCurrentLine = currentLine.toString()
                        completedLines.clear()
                        currentLine.clear()
                        activeLineId = nextLineId++
                        pendingCarriageReturn = false
                        inAltScreen = true
                    }
                }
            }
            'l' -> {
                if (params == "?1049" || params == "?47" || params == "?1047") {
                    if (inAltScreen) {
                        completedLines.clear()
                        savedMainLines?.let { completedLines.addAll(it) }
                        currentLine.clear()
                        savedMainCurrentLine?.let { currentLine.append(it) }
                        savedMainLines = null
                        savedMainCurrentLine = null
                        activeLineId = nextLineId++
                        pendingCarriageReturn = false
                        inAltScreen = false
                    }
                }
            }
            else -> {
                // Other cursor moves / DEC private modes safely ignored in scrollback mode
            }
        }
    }

    private fun trimScrollback() {
        while (completedLines.size > maxLines) {
            completedLines.removeFirst()
        }
    }

    @Synchronized
    fun snapshotNumberedLines(): List<NumberedLine> {
        val out = ArrayList<NumberedLine>(completedLines.size + 1)
        out.addAll(completedLines)
        if (currentLine.isNotEmpty()) {
            out.add(NumberedLine(activeLineId, currentLine.toString()))
        }
        return out
    }

    @Synchronized
    fun snapshotLines(): List<String> {
        val out = ArrayList<String>(completedLines.size + 1)
        for (entry in completedLines) {
            out.add(entry.text)
        }
        if (currentLine.isNotEmpty()) {
            out.add(currentLine.toString())
        }
        return out
    }
}
