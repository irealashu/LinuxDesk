package com.example.ui.apps

/**
 * Configurable Extra-Keys bar definitions for the LinuxDesk terminal.
 * Users can toggle individual keys on/off, reorder them, or reset to defaults,
 * persisted in DataStore as a compact CSV string.
 */
enum class TerminalExtraKey(
    val id: String,
    val label: String,
    val description: String,
    val isModifier: Boolean = false,
    val isDanger: Boolean = false
) {
    CTRL("CTRL", "CTRL", "Sticky Ctrl modifier", isModifier = true),
    ALT("ALT", "ALT", "Sticky Alt / Meta modifier", isModifier = true),
    ESC("ESC", "ESC", "Escape (0x1B) for Vim/Nano"),
    TAB("TAB", "TAB", "Shell Tab Completion"),
    UP("UP", "↑", "Previous command / Arrow Up"),
    DOWN("DOWN", "↓", "Next command / Arrow Down"),
    LEFT("LEFT", "←", "Move cursor left"),
    RIGHT("RIGHT", "→", "Move cursor right"),
    HOME("HOME", "HOME", "Start of line"),
    END("END", "END", "End of line"),
    PGUP("PGUP", "PGUP", "Page Up (scroll pager/tmux)"),
    PGDN("PGDN", "PGDN", "Page Down (scroll pager/tmux)"),
    SLASH("SLASH", "/", "Forward slash"),
    PIPE("PIPE", "|", "Pipe operator"),
    TILDE("TILDE", "~", "Home directory (~/)"),
    DASH("DASH", "-", "Option flag dash (-)"),
    CTRL_C("CTRL_C", "Ctrl+C", "Send SIGINT interrupt", isDanger = true),
    CLEAR("CLEAR", "Clear", "Clear terminal screen");

    companion object {
        val DEFAULT_ORDER: List<TerminalExtraKey> = entries.toList()

        val DEFAULT_CSV: String = DEFAULT_ORDER.joinToString(",") { it.id }

        fun parseCsv(csv: String?): List<TerminalExtraKey> {
            if (csv.isNullOrBlank()) return DEFAULT_ORDER
            val byId = entries.associateBy { it.id }
            val parsed = csv.split(',')
                .map { it.trim().uppercase() }
                .mapNotNull { byId[it] }
                .distinct()
            return if (parsed.isEmpty()) DEFAULT_ORDER else parsed
        }

        fun toCsv(keys: List<TerminalExtraKey>): String =
            keys.distinct().joinToString(",") { it.id }

        fun moveKey(keys: List<TerminalExtraKey>, index: Int, delta: Int): List<TerminalExtraKey> {
            val target = index + delta
            if (index !in keys.indices || target !in keys.indices) return keys
            val mutable = keys.toMutableList()
            val item = mutable.removeAt(index)
            mutable.add(target, item)
            return mutable
        }
    }
}
