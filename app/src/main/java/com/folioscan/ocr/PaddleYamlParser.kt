package com.folioscan.ocr

/**
 * Pure-Kotlin parser for PaddleOCR `inference.yml` dictionaries and layout label lists.
 *
 * Handles single-quoted YAML entries (including escaped `''` -> `'`), double-quoted entries
 * (preserving attributes like `' colspan="2"'`), and bare unquoted entries.
 */
object PaddleYamlParser {

    private val DICT_KEY_CANDIDATES = listOf("character_dict:", "table_dict:")
    private val LABEL_KEY_CANDIDATES = listOf("label_list:")

    /**
     * Extracts character or HTML-tag dictionary entries from a PaddleOCR `inference.yml` file.
     * Supports both `character_dict:` (PP-OCRv5 rec) and `table_dict:` (SLANet-Plus).
     */
    fun parseCharacterDict(yamlText: String): List<String> {
        val entries = extractSequenceAfterKey(yamlText, DICT_KEY_CANDIDATES)
        if (entries.isNotEmpty()) return entries
        // Fallback: support legacy plain-text one-token-per-line dict files if supplied.
        return yamlText.lineSequence()
            .filter { it.isNotEmpty() && !it.startsWith("#") && !it.contains(":") }
            .toList()
    }

    /**
     * Extracts `label_list:` entries from a `PP-DocLayout_plus-L` `inference.yml` file.
     */
    fun parseLabelList(yamlText: String): List<String> =
        extractSequenceAfterKey(yamlText, LABEL_KEY_CANDIDATES)

    private fun extractSequenceAfterKey(
        yamlText: String,
        keys: List<String>,
    ): List<String> {
        val lines = yamlText.lineSequence().toList()
        var inSection = false
        var keyIndent = -1
        val result = mutableListOf<String>()

        for (rawLine in lines) {
            val trimmedStart = rawLine.trimStart()
            if (trimmedStart.isEmpty() || trimmedStart.startsWith("#")) continue
            val indent = rawLine.length - trimmedStart.length

            if (!inSection) {
                val matched = keys.any { key -> trimmedStart == key || trimmedStart.startsWith("$key ") }
                if (matched) {
                    inSection = true
                    keyIndent = indent
                }
                continue
            }

            if (trimmedStart == "-" || trimmedStart.startsWith("- ")) {
                val rawValue = if (trimmedStart.length > 2) trimmedStart.substring(2) else ""
                result.add(unescapeYamlScalar(rawValue))
            } else if (indent <= keyIndent || (result.isNotEmpty() && !trimmedStart.startsWith("-"))) {
                // Reached the next YAML key/section.
                break
            } else {
                break
            }
        }
        return result
    }

    internal fun unescapeYamlScalar(raw: String): String {
        val value = raw.trimEnd('\r')
        if (value.length >= 2 && value.first() == '\'' && value.last() == '\'') {
            return value.substring(1, value.length - 1).replace("''", "'")
        }
        if (value.length >= 2 && value.first() == '"' && value.last() == '"') {
            val inner = value.substring(1, value.length - 1)
            val sb = StringBuilder(inner.length)
            var i = 0
            while (i < inner.length) {
                val ch = inner[i]
                if (ch == '\\' && i + 1 < inner.length) {
                    when (inner[i + 1]) {
                        '"' -> sb.append('"')
                        '\\' -> sb.append('\\')
                        'n' -> sb.append('\n')
                        'r' -> sb.append('\r')
                        't' -> sb.append('\t')
                        else -> sb.append(inner[i + 1])
                    }
                    i += 2
                } else {
                    sb.append(ch)
                    i++
                }
            }
            return sb.toString()
        }
        return value.trim()
    }
}
