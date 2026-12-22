package com.example.linux.runtime

import android.content.Context
import java.io.File
import java.io.FileInputStream
import java.security.MessageDigest

data class DistroCatalogEntry(
    val id: String,
    val name: String,
    val version: String,
    val url: String,
    val x86_64Url: String,
    val sha256: String,
    val sha256Url: String,
    val sizeBytes: Long,
    val defaultShell: String,
    val defaultUser: String,
    val packageManager: String,
    val compression: String,
    val isDefault: Boolean,
    val optional: Boolean
) {
    fun downloadUrlForAbi(isX86_64: Boolean): String =
        if (isX86_64 && x86_64Url.isNotBlank()) x86_64Url else url
}

data class DistroCatalog(
    val schemaVersion: Int,
    val updatedAt: String,
    val catalogUrl: String,
    val distros: List<DistroCatalogEntry>
)

/**
 * Parses and validates `assets/distros.json` (or refreshed remote catalog JSON)
 * using a self-contained RFC-8259 JSON parser (works identically on Android & JVM tests),
 * enforcing HTTPS-only URLs and SHA-256 checksum verification.
 */
object DistroCatalogParser {

    fun loadBundledCatalog(context: Context): Result<DistroCatalog> = runCatching {
        val json = context.assets.open("distros.json").bufferedReader().use { it.readText() }
        parseJson(json).getOrThrow()
    }

    @Suppress("UNCHECKED_CAST")
    fun parseJson(rawJson: String): Result<DistroCatalog> = runCatching {
        val root = SimpleJsonParser(rawJson).parseValue() as? Map<String, Any?>
            ?: error("Catalog JSON root must be an object")
        val schemaVersion = (root["schemaVersion"] as? Number)?.toInt() ?: 1
        val updatedAt = (root["updatedAt"] as? String).orEmpty()
        val catalogUrl = (root["catalogUrl"] as? String).orEmpty()
        val arr = root["distros"] as? List<Any?>
            ?: error("Catalog JSON missing 'distros' array")

        val entries = arr.map { rawItem ->
            val obj = rawItem as? Map<String, Any?> ?: error("Malformed distro entry")
            val id = (obj["id"] as? String)?.trim().orEmpty()
            require(id.isNotEmpty()) { "Catalog entry missing 'id'" }
            val name = (obj["name"] as? String)?.trim().orEmpty()
            val version = (obj["version"] as? String)?.trim().orEmpty()
            val url = (obj["url"] as? String)?.trim().orEmpty()
            require(isValidHttpsUrl(url)) {
                "Catalog entry '$id' must use HTTPS-only download URL: $url"
            }
            val x86Url = (obj["x86_64Url"] as? String)?.trim().orEmpty()
            if (x86Url.isNotEmpty()) {
                require(isValidHttpsUrl(x86Url)) {
                    "Catalog entry '$id' x86_64Url must use HTTPS: $x86Url"
                }
            }
            val sha = (obj["sha256"] as? String)?.trim()?.lowercase().orEmpty()
            if (sha.isNotEmpty()) {
                require(sha.length == 64 && sha.all { it in '0'..'9' || it in 'a'..'f' }) {
                    "Catalog entry '$id' has malformed SHA-256: $sha"
                }
            }
            DistroCatalogEntry(
                id = id,
                name = name.ifEmpty { id },
                version = version,
                url = url,
                x86_64Url = x86Url,
                sha256 = sha,
                sha256Url = (obj["sha256Url"] as? String)?.trim().orEmpty(),
                sizeBytes = (obj["sizeBytes"] as? Number)?.toLong() ?: 0L,
                defaultShell = (obj["defaultShell"] as? String)?.trim().orEmpty().ifEmpty { "/bin/sh" },
                defaultUser = (obj["defaultUser"] as? String)?.trim().orEmpty().ifEmpty { "root" },
                packageManager = (obj["packageManager"] as? String)?.trim().orEmpty().ifEmpty { "generic" },
                compression = (obj["compression"] as? String)?.trim().orEmpty().ifEmpty { "gzip" },
                isDefault = (obj["isDefault"] as? Boolean) ?: false,
                optional = (obj["optional"] as? Boolean) ?: false
            )
        }

        DistroCatalog(
            schemaVersion = schemaVersion,
            updatedAt = updatedAt,
            catalogUrl = catalogUrl,
            distros = entries
        )
    }

    fun isValidHttpsUrl(url: String): Boolean {
        val trimmed = url.trim()
        return trimmed.startsWith("https://", ignoreCase = true) && trimmed.length > "https://a.b".length
    }

    /**
     * Parses a standard `.sha256` or `SHA256SUMS` file and extracts the 64-char hex digest
     * matching [archiveFileName] (or the first valid digest in a single-line `.sha256` file).
     */
    fun extractSha256FromChecksumFile(content: String, archiveFileName: String): String? {
        val lines = content.lineSequence()
            .map { it.trim() }
            .filter { it.isNotEmpty() && !it.startsWith("#") }
            .toList()
        val hexRegex = Regex("^([0-9a-fA-F]{64})(?:\\s+\\*?(.+))?$")
        for (line in lines) {
            val match = hexRegex.find(line) ?: continue
            val hash = match.groupValues[1].lowercase()
            val filePart = match.groupValues.getOrNull(2)?.trim().orEmpty()
            if (filePart.isEmpty() || filePart == archiveFileName || filePart.endsWith("/$archiveFileName")) {
                return hash
            }
        }
        if (lines.size == 1) {
            val match = hexRegex.find(lines.first())
            if (match != null) return match.groupValues[1].lowercase()
        }
        return null
    }

    fun computeSha256(file: File): String {
        val digest = MessageDigest.getInstance("SHA-256")
        val buffer = ByteArray(64 * 1024)
        FileInputStream(file).use { input ->
            while (true) {
                val read = input.read(buffer)
                if (read <= 0) break
                digest.update(buffer, 0, read)
            }
        }
        return digest.digest().joinToString("") { "%02x".format(it) }
    }

    fun verifySha256(file: File, expectedHex: String): Boolean {
        val normalized = expectedHex.trim().lowercase()
        if (normalized.length != 64) return false
        return computeSha256(file).equals(normalized, ignoreCase = true)
    }

    private class SimpleJsonParser(private val src: String) {
        private var pos = 0

        fun parseValue(): Any? {
            skipWs()
            if (pos >= src.length) error("Unexpected end of JSON")
            return when (src[pos]) {
                '{' -> parseObject()
                '[' -> parseArray()
                '"' -> parseString()
                't' -> { expect("true"); true }
                'f' -> { expect("false"); false }
                'n' -> { expect("null"); null }
                else -> parseNumber()
            }
        }

        private fun parseObject(): Map<String, Any?> {
            pos++ // '{'
            val map = linkedMapOf<String, Any?>()
            skipWs()
            if (pos < src.length && src[pos] == '}') {
                pos++
                return map
            }
            while (true) {
                skipWs()
                val key = parseString()
                skipWs()
                if (pos >= src.length || src[pos] != ':') error("Expected ':' at $pos")
                pos++
                map[key] = parseValue()
                skipWs()
                if (pos >= src.length) error("Unterminated JSON object")
                when (src[pos]) {
                    ',' -> pos++
                    '}' -> { pos++; return map }
                    else -> error("Unexpected char '${src[pos]}' at $pos")
                }
            }
        }

        private fun parseArray(): List<Any?> {
            pos++ // '['
            val list = mutableListOf<Any?>()
            skipWs()
            if (pos < src.length && src[pos] == ']') {
                pos++
                return list
            }
            while (true) {
                list.add(parseValue())
                skipWs()
                if (pos >= src.length) error("Unterminated JSON array")
                when (src[pos]) {
                    ',' -> pos++
                    ']' -> { pos++; return list }
                    else -> error("Unexpected char '${src[pos]}' at $pos")
                }
            }
        }

        private fun parseString(): String {
            if (src[pos] != '"') error("Expected '\"' at $pos")
            pos++
            val sb = StringBuilder()
            while (pos < src.length) {
                val ch = src[pos++]
                if (ch == '"') return sb.toString()
                if (ch == '\\') {
                    if (pos >= src.length) error("Unterminated escape")
                    when (val esc = src[pos++]) {
                        '"', '\\', '/' -> sb.append(esc)
                        'b' -> sb.append('\b')
                        'f' -> sb.append('\u000C')
                        'n' -> sb.append('\n')
                        'r' -> sb.append('\r')
                        't' -> sb.append('\t')
                        'u' -> {
                            val hex = src.substring(pos, pos + 4)
                            sb.append(hex.toInt(16).toChar())
                            pos += 4
                        }
                        else -> sb.append(esc)
                    }
                } else {
                    sb.append(ch)
                }
            }
            error("Unterminated JSON string")
        }

        private fun parseNumber(): Number {
            val start = pos
            if (pos < src.length && src[pos] == '-') pos++
            while (pos < src.length && src[pos].isDigit()) pos++
            var isFloat = false
            if (pos < src.length && src[pos] == '.') {
                isFloat = true
                pos++
                while (pos < src.length && src[pos].isDigit()) pos++
            }
            if (pos < src.length && (src[pos] == 'e' || src[pos] == 'E')) {
                isFloat = true
                pos++
                if (pos < src.length && (src[pos] == '+' || src[pos] == '-')) pos++
                while (pos < src.length && src[pos].isDigit()) pos++
            }
            val token = src.substring(start, pos)
            return if (isFloat) token.toDouble() else token.toLong()
        }

        private fun expect(literal: String) {
            if (!src.startsWith(literal, pos)) error("Expected '$literal' at $pos")
            pos += literal.length
        }

        private fun skipWs() {
            while (pos < src.length && src[pos].isWhitespace()) pos++
        }
    }
}
