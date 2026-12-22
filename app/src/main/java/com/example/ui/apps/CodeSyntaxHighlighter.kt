package com.example.ui.apps

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.OffsetMapping
import androidx.compose.ui.text.input.TransformedText
import androidx.compose.ui.text.input.VisualTransformation
import java.util.Locale

enum class CodeLanguage(val displayName: String) {
    SHELL("POSIX Shell"),
    PYTHON("Python"),
    MARKDOWN("Markdown"),
    JSON("JSON"),
    C_KOTLIN("Code"),
    PLAIN("Plain Text");

    companion object {
        fun fromPath(path: String): CodeLanguage {
            val ext = path.substringAfterLast('.', "").lowercase(Locale.US)
            return when (ext) {
                "sh", "bash", "zsh", "bashrc", "profile" -> SHELL
                "py" -> PYTHON
                "md", "markdown" -> MARKDOWN
                "json" -> JSON
                "kt", "java", "c", "cpp", "h", "hpp", "js", "ts", "rs", "go" -> C_KOTLIN
                else -> PLAIN
            }
        }
    }
}

private val ShellKeywords = setOf(
    "if", "then", "else", "elif", "fi", "for", "in", "do", "done", "while", "until",
    "case", "esac", "function", "export", "local", "return", "exit", "echo", "cd",
    "pwd", "ls", "grep", "awk", "sed", "cat", "sh", "bash", "exec", "alias", "true", "false"
)

private val PythonKeywords = setOf(
    "def", "class", "import", "from", "as", "return", "if", "elif", "else", "for",
    "while", "in", "not", "and", "or", "try", "except", "finally", "with", "yield",
    "lambda", "pass", "break", "continue", "True", "False", "None", "print", "async", "await"
)

private val GenericCodeKeywords = setOf(
    "fun", "val", "var", "class", "object", "interface", "return", "if", "else", "when",
    "for", "while", "package", "import", "public", "private", "override", "const", "let",
    "function", "int", "void", "char", "struct", "include", "true", "false", "null", "try", "catch"
)

/**
 * Lightweight, zero-offset-mutation Compose VisualTransformation providing Ubuntu Monokai/Yaru
 * syntax highlighting for Shell, Python, Markdown, JSON, and C/Kotlin/JS source files.
 */
class CodeSyntaxVisualTransformation(
    private val language: CodeLanguage,
    private val isDarkTheme: Boolean
) : VisualTransformation {

    private val keywordColor = if (isDarkTheme) Color(0xFFFF79C6) else Color(0xFFAD1457)
    private val stringColor = if (isDarkTheme) Color(0xFFF1FA8C) else Color(0xFF2E7D32)
    private val commentColor = if (isDarkTheme) Color(0xFF8B949E) else Color(0xFF6A737D)
    private val numberColor = if (isDarkTheme) Color(0xFFBD93F9) else Color(0xFF5E35B1)
    private val variableColor = if (isDarkTheme) Color(0xFF8BE9FD) else Color(0xFF0277BD)
    private val headingColor = Color(0xFFE95420)
    private val codeSpanColor = if (isDarkTheme) Color(0xFF50FA7B) else Color(0xFF00695C)

    private val headingStyle = SpanStyle(color = headingColor, fontWeight = FontWeight.Bold)
    private val fenceStyle = SpanStyle(color = variableColor, fontWeight = FontWeight.SemiBold)
    private val codeSpanStyle = SpanStyle(color = codeSpanColor)
    private val boldKeywordStyle = SpanStyle(fontWeight = FontWeight.Bold, color = keywordColor)
    private val keywordStyle = SpanStyle(color = keywordColor, fontWeight = FontWeight.SemiBold)
    private val jsonKeyStyle = SpanStyle(color = variableColor, fontWeight = FontWeight.Medium)
    private val stringStyle = SpanStyle(color = stringColor)
    private val numberStyle = SpanStyle(color = numberColor)
    private val variableStyle = SpanStyle(color = variableColor)
    private val commentStyle = SpanStyle(color = commentColor, fontStyle = FontStyle.Italic)

    @Volatile
    private var lastRaw: String? = null
    @Volatile
    private var lastTransformed: TransformedText? = null

    override fun filter(text: AnnotatedString): TransformedText {
        val raw = text.text
        if (language == CodeLanguage.PLAIN || raw.isEmpty() || raw.length > MAX_HIGHLIGHT_CHARS) {
            return TransformedText(text, OffsetMapping.Identity)
        }
        if (raw == lastRaw) {
            lastTransformed?.let { return it }
        }
        val highlighted = buildAnnotatedString {
            append(raw)
            when (language) {
                CodeLanguage.MARKDOWN -> highlightMarkdown(raw)
                CodeLanguage.JSON -> highlightJson(raw)
                CodeLanguage.SHELL -> highlightCode(raw, ShellKeywords, hashComments = true, slashComments = false, dollarVars = true)
                CodeLanguage.PYTHON -> highlightCode(raw, PythonKeywords, hashComments = true, slashComments = false, dollarVars = false)
                CodeLanguage.C_KOTLIN -> highlightCode(raw, GenericCodeKeywords, hashComments = false, slashComments = true, dollarVars = false)
                CodeLanguage.PLAIN -> Unit
            }
        }
        val result = TransformedText(highlighted, OffsetMapping.Identity)
        lastRaw = raw
        lastTransformed = result
        return result
    }

    private fun AnnotatedString.Builder.highlightMarkdown(raw: String) {
        var idx = 0
        raw.lines().forEach { line ->
            val start = idx
            val end = start + line.length
            val trimmed = line.trimStart()
            when {
                trimmed.startsWith("#") -> addStyle(headingStyle, start, end)
                trimmed.startsWith("```") -> addStyle(fenceStyle, start, end)
                trimmed.startsWith("- ") || trimmed.startsWith("* ") -> {
                    val bulletIdx = line.indexOfFirst { it == '-' || it == '*' }
                    if (bulletIdx >= 0) {
                        addStyle(headingStyle, start + bulletIdx, start + bulletIdx + 1)
                    }
                }
            }
            if (line.contains('`')) {
                MD_INLINE_CODE_REGEX.findAll(line).forEach { m ->
                    addStyle(codeSpanStyle, start + m.range.first, start + m.range.last + 1)
                }
            }
            if (line.contains("**")) {
                MD_BOLD_REGEX.findAll(line).forEach { m ->
                    addStyle(boldKeywordStyle, start + m.range.first, start + m.range.last + 1)
                }
            }
            idx = end + 1
        }
    }

    private fun AnnotatedString.Builder.highlightJson(raw: String) {
        JSON_KEY_REGEX.findAll(raw).forEach { m ->
            addStyle(jsonKeyStyle, m.range.first, m.range.last)
        }
        JSON_STRING_VALUE_REGEX.findAll(raw).forEach { m ->
            val quoteIdx = raw.indexOf('"', m.range.first)
            if (quoteIdx >= 0) {
                addStyle(stringStyle, quoteIdx, m.range.last + 1)
            }
        }
        JSON_LITERAL_REGEX.findAll(raw).forEach { m ->
            addStyle(keywordStyle, m.range.first, m.range.last + 1)
        }
        JSON_NUMBER_REGEX.findAll(raw).forEach { m ->
            addStyle(numberStyle, m.range.first, m.range.last + 1)
        }
    }

    private fun AnnotatedString.Builder.highlightCode(
        raw: String,
        keywords: Set<String>,
        hashComments: Boolean,
        slashComments: Boolean,
        dollarVars: Boolean
    ) {
        CODE_WORD_REGEX.findAll(raw).forEach { m ->
            if (m.value in keywords) {
                addStyle(keywordStyle, m.range.first, m.range.last + 1)
            }
        }
        CODE_NUMBER_REGEX.findAll(raw).forEach { m ->
            addStyle(numberStyle, m.range.first, m.range.last + 1)
        }
        if (dollarVars && raw.contains('$')) {
            SHELL_VAR_REGEX.findAll(raw).forEach { m ->
                addStyle(variableStyle, m.range.first, m.range.last + 1)
            }
        }
        if (raw.contains('"') || raw.contains('\'')) {
            CODE_STRING_REGEX.findAll(raw).forEach { m ->
                addStyle(stringStyle, m.range.first, m.range.last + 1)
            }
        }
        if (hashComments && raw.contains('#')) {
            HASH_COMMENT_REGEX.findAll(raw).forEach { m ->
                addStyle(commentStyle, m.range.first, m.range.last + 1)
            }
        }
        if (slashComments && raw.contains("//")) {
            SLASH_COMMENT_REGEX.findAll(raw).forEach { m ->
                addStyle(commentStyle, m.range.first, m.range.last + 1)
            }
        }
    }

    private companion object {
        const val MAX_HIGHLIGHT_CHARS = 65_536
        val MD_INLINE_CODE_REGEX = Regex("`[^`]+`")
        val MD_BOLD_REGEX = Regex("\\*\\*[^*]+\\*\\*")
        val JSON_KEY_REGEX = Regex("\"(\\\\.|[^\"\\\\])*\"\\s*:")
        val JSON_STRING_VALUE_REGEX = Regex(":\\s*\"(\\\\.|[^\"\\\\])*\"")
        val JSON_LITERAL_REGEX = Regex("\\b(true|false|null)\\b")
        val JSON_NUMBER_REGEX = Regex("\\b-?\\d+(\\.\\d+)?\\b")
        val CODE_WORD_REGEX = Regex("\\b[A-Za-z_][A-Za-z0-9_]*\\b")
        val CODE_NUMBER_REGEX = Regex("\\b\\d+(\\.\\d+)?\\b")
        val SHELL_VAR_REGEX = Regex("\\$(\\{[^}]+\\}|[A-Za-z_][A-Za-z0-9_]*|\\([^)]+\\))")
        val CODE_STRING_REGEX = Regex("\"(\\\\.|[^\"\\\\])*\"|'[^']*'")
        val HASH_COMMENT_REGEX = Regex("#[^\\n]*")
        val SLASH_COMMENT_REGEX = Regex("//[^\\n]*")
    }
}
