package com.folioscan.ocr

import com.folioscan.imaging.NormPoint
import com.folioscan.imaging.QuadGeometry
import com.folioscan.imaging.QuadPoints

/**
 * Single spotted text instance extracted from `PaddleOCR-VL-1.8`'s `<__media__>Spotting:` prompt.
 */
data class SpottedTextItem(
    val text: String,
    val quad: QuadPoints,
)

/**
 * Parsed result from `SpottingOutputParser`.
 */
data class SpottingResult(
    val items: List<SpottedTextItem>,
    val plainText: String,
)

/**
 * Converts **PaddleOCR-VL-1.8 OTSL** (`<fcel>`, `<ecel>`, `<lcel>`, `<ucel>`, `<xcel>`, `<nl>`)
 * table markup into rectangular-padded HTML `<table>` with exact `colspan` and `rowspan`.
 * Passes through unchanged if `<table` HTML is already present.
 */
object OtslToHtmlConverter {

    private val OTSL_TOKEN_REGEX = Regex("(<fcel>|<ecel>|<lcel>|<ucel>|<xcel>|<nl>)")

    private data class CellEntry(
        val token: String,
        val text: String,
    )

    fun convert(raw: String): String {
        val trimmed = raw.trim()
        if (trimmed.isEmpty()) return ""
        if (trimmed.contains("<table", ignoreCase = true)) return trimmed
        if (!OTSL_TOKEN_REGEX.containsMatchIn(trimmed)) return trimmed

        // Parse rows separated by <nl>.
        val rows = mutableListOf<MutableList<CellEntry>>()
        var currentRow = mutableListOf<CellEntry>()
        val matches = OTSL_TOKEN_REGEX.findAll(trimmed).toList()

        for ((i, match) in matches.withIndex()) {
            val token = match.value
            if (token == "<nl>") {
                if (currentRow.isNotEmpty()) {
                    rows.add(currentRow)
                    currentRow = mutableListOf()
                }
                continue
            }
            val textStart = match.range.last + 1
            val textEnd = if (i + 1 < matches.size) matches[i + 1].range.first else trimmed.length
            val text = trimmed.substring(textStart, textEnd).trim()
            currentRow.add(CellEntry(token = token, text = text))
        }
        if (currentRow.isNotEmpty()) {
            rows.add(currentRow)
        }
        if (rows.isEmpty()) return trimmed

        val numRows = rows.size
        val numCols = rows.maxOf { it.size }.coerceAtLeast(1)

        // Pad short rows to rectangular grid with <ecel>.
        val grid = Array(numRows) { r ->
            Array(numCols) { c ->
                rows[r].getOrElse(c) { CellEntry("<ecel>", "") }
            }
        }

        // Compute colspan/rowspan for every anchor cell (<fcel> or <ecel>).
        val consumed = Array(numRows) { BooleanArray(numCols) }
        val sb = StringBuilder("<table>\n")

        for (r in 0 until numRows) {
            sb.append("  <tr>")
            for (c in 0 until numCols) {
                if (consumed[r][c]) continue
                val entry = grid[r][c]
                if (entry.token == "<lcel>" || entry.token == "<ucel>" || entry.token == "<xcel>") {
                    continue
                }

                // Expand right while cells are <lcel> (or <xcel> on the anchor row).
                var colspan = 1
                while (c + colspan < numCols && grid[r][c + colspan].token == "<lcel>") {
                    colspan++
                }

                // Expand down while anchor column has <ucel> (or <xcel> across spanned cols).
                var rowspan = 1
                while (r + rowspan < numRows) {
                    val anchorDown = grid[r + rowspan][c].token
                    if (anchorDown == "<ucel>") {
                        rowspan++
                    } else {
                        break
                    }
                }

                // Mark covered rectangle as consumed (including <xcel> interior cells).
                for (dr in 0 until rowspan) {
                    for (dc in 0 until colspan) {
                        consumed[r + dr][c + dc] = true
                    }
                }

                val tag = if (r == 0 && rowspan == 1 && entry.text.isNotEmpty() && numRows > 1) "th" else "td"
                sb.append('<').append(tag)
                if (colspan > 1) sb.append(" colspan=\"").append(colspan).append('"')
                if (rowspan > 1) sb.append(" rowspan=\"").append(rowspan).append('"')
                sb.append('>').append(escapeHtml(entry.text)).append("</").append(tag).append('>')
            }
            sb.append("</tr>\n")
        }

        sb.append("</table>")
        return sb.toString()
    }

    private fun escapeHtml(text: String): String = text
        .replace("&", "&amp;")
        .replace("<", "&lt;")
        .replace(">", "&gt;")
}

/**
 * Parses `PaddleOCR-VL-1.8` `<__media__>Spotting:` outputs containing `<|LOC_x|>` or `<LOC_x>`
 * 8-coordinate quads in `0..1000` normalized integer space.
 */
object SpottingOutputParser {

    private val LOC_TOKEN_REGEX = Regex("<\\|?LOC_(\\d+)\\|?>")

    fun parse(raw: String): SpottingResult {
        val trimmed = raw.trim()
        if (trimmed.isEmpty()) return SpottingResult(emptyList(), "")

        val items = mutableListOf<SpottedTextItem>()
        val locMatches = LOC_TOKEN_REGEX.findAll(trimmed).toList()

        // Group consecutive runs of 8 LOC tokens paired with preceding or following text.
        var i = 0
        while (i + 7 < locMatches.size) {
            val group = locMatches.subList(i, i + 8)
            val coords = group.map { it.groupValues[1].toFloat().coerceIn(0f, 1000f) / 1000f }
            val pts = (0 until 4).map { k -> NormPoint(coords[k * 2], coords[k * 2 + 1]) }
            val quad = QuadGeometry.orderCorners(pts)

            // Extract text immediately before this 8-token block or immediately after it.
            val prevEnd = if (i == 0) 0 else locMatches[i - 1].range.last + 1
            val beforeText = trimmed.substring(prevEnd, group.first().range.first).trim()
            val afterEnd = if (i + 8 < locMatches.size) locMatches[i + 8].range.first else trimmed.length
            val afterText = trimmed.substring(group.last().range.last + 1, afterEnd).trim()

            val text = when {
                afterText.isNotEmpty() -> afterText
                beforeText.isNotEmpty() -> beforeText
                else -> ""
            }.trim(' ', '\t', '\n', '\r', ',', ';')

            if (text.isNotEmpty()) {
                items.add(SpottedTextItem(text = text, quad = quad))
            }
            i += 8
        }

        val plainText = if (items.isNotEmpty()) {
            items.joinToString("\n") { it.text }
        } else {
            LOC_TOKEN_REGEX.replace(trimmed, "").lines().map { it.trim() }.filter { it.isNotEmpty() }.joinToString("\n")
        }

        return SpottingResult(items = items, plainText = plainText)
    }
}

/**
 * Formats `PaddleOCR-VL-1.8` `<__media__>Chart Recognition:` outputs (OTSL, HTML, pipe table, or CSV)
 * into clean Markdown/HTML tables ready for rendering and `.docx`/`.md` export.
 */
object ChartOutputFormatter {

    fun format(raw: String): String {
        val trimmed = raw.trim()
        if (trimmed.isEmpty()) return ""
        if (trimmed.contains("<table", ignoreCase = true)) return trimmed
        if (trimmed.contains("<fcel>") || trimmed.contains("<nl>")) {
            return OtslToHtmlConverter.convert(trimmed)
        }

        val lines = trimmed.lines().map { it.trim() }.filter { it.isNotEmpty() }
        if (lines.isEmpty()) return ""

        // Pipe-delimited Markdown table already formatted cleanly.
        if (lines.size >= 2 && lines[0].contains('|')) {
            return lines.joinToString("\n")
        }

        // Comma- or tab-delimited chart table -> Markdown table.
        val delimiter = when {
            lines.size >= 2 && lines.all { it.contains('\t') } -> '\t'
            lines.size >= 2 && lines.count { it.contains(',') } >= lines.size - 1 -> ','
            else -> return trimmed
        }

        val parsedRows = lines.map { line -> splitDelimitedLine(line, delimiter) }
        val maxCols = parsedRows.maxOf { it.size }.coerceAtLeast(1)
        if (maxCols < 2) return trimmed

        val header = parsedRows.first().padRight(maxCols)
        val sb = StringBuilder()
        sb.append("| ").append(header.joinToString(" | ")).append(" |\n")
        sb.append("| ").append(List(maxCols) { "---" }.joinToString(" | ")).append(" |")
        for (row in parsedRows.drop(1)) {
            sb.append("\n| ").append(row.padRight(maxCols).joinToString(" | ")).append(" |")
        }
        return sb.toString()
    }

    private fun splitDelimitedLine(line: String, delimiter: Char): List<String> {
        val out = mutableListOf<String>()
        val cur = StringBuilder()
        var inQuotes = false
        for (ch in line) {
            when {
                ch == '"' -> inQuotes = !inQuotes
                ch == delimiter && !inQuotes -> {
                    out.add(cur.toString().trim())
                    cur.setLength(0)
                }
                else -> cur.append(ch)
            }
        }
        out.add(cur.toString().trim())
        return out
    }

    private fun List<String>.padRight(size: Int): List<String> =
        if (this.size >= size) this else this + List(size - this.size) { "" }
}

/**
 * Normalizes `PaddleOCR-VL-1.8` `<__media__>Formula Recognition:` LaTeX output.
 */
object FormulaFormatter {

    fun format(raw: String, isDisplay: Boolean = true): String {
        var inner = raw.trim()
        if (inner.isEmpty()) return ""

        // Strip redundant outer math delimiters.
        inner = when {
            inner.startsWith("$$") && inner.endsWith("$$") && inner.length >= 4 ->
                inner.substring(2, inner.length - 2).trim()
            inner.startsWith("\\[") && inner.endsWith("\\]") && inner.length >= 4 ->
                inner.substring(2, inner.length - 2).trim()
            inner.startsWith("\\(") && inner.endsWith("\\)") && inner.length >= 4 ->
                inner.substring(2, inner.length - 2).trim()
            inner.startsWith("$") && inner.endsWith("$") && inner.length >= 2 ->
                inner.substring(1, inner.length - 1).trim()
            else -> inner
        }
        if (inner.isEmpty()) return ""
        return if (isDisplay) "\$\$$inner\$\$" else "\$$inner\$"
    }
}

/**
 * Reconstructs multi-page scanned documents by merging split cross-page HTML tables (dropping
 * duplicate repeated header rows) and reconnecting hyphenated or non-terminal paragraphs across
 * page breaks.
 */
object MultiPageReconstructor {

    private val TERMINAL_PUNCT = setOf('.', '!', '?', ':', ';', '"', '\'', ')', ']')
    private val TR_REGEX = Regex("<tr\\b[^>]*>.*?</tr>", setOf(RegexOption.IGNORE_CASE, RegexOption.DOT_MATCHES_ALL))
    private val CELL_REGEX = Regex("<t[hd]\\b[^>]*>(.*?)</t[hd]>", setOf(RegexOption.IGNORE_CASE, RegexOption.DOT_MATCHES_ALL))

    fun reconstruct(
        pages: List<List<ExtractedRegion>>,
        mergeTables: Boolean = true,
        mergeParagraphs: Boolean = true,
    ): List<ExtractedRegion> {
        val merged = mutableListOf<ExtractedRegion>()

        for ((pageIdx, pageRegions) in pages.withIndex()) {
            val normalizedPage = pageRegions.map { it.copy(pageIndex = if (it.pageIndex >= 0) it.pageIndex else pageIdx) }
            if (normalizedPage.isEmpty()) continue

            if (merged.isEmpty()) {
                merged.addAll(normalizedPage)
                continue
            }

            val prev = merged.last()
            val first = normalizedPage.first()
            var consumedFirst = false

            if (mergeTables &&
                prev.type == OcrRegionType.TABLE &&
                first.type == OcrRegionType.TABLE &&
                prev.pageIndex != first.pageIndex
            ) {
                val combined = tryMergeHtmlTables(prev.rawText, first.rawText)
                if (combined != null) {
                    merged[merged.lastIndex] = prev.copy(rawText = combined)
                    consumedFirst = true
                }
            } else if (mergeParagraphs &&
                (prev.type == OcrRegionType.TEXT || prev.type == OcrRegionType.EMPHASIS) &&
                (first.type == OcrRegionType.TEXT || first.type == OcrRegionType.EMPHASIS) &&
                prev.pageIndex != first.pageIndex &&
                shouldJoinParagraphs(prev.rawText, first.rawText)
            ) {
                merged[merged.lastIndex] = prev.copy(rawText = joinParagraphText(prev.rawText, first.rawText))
                consumedFirst = true
            }

            val startIdx = if (consumedFirst) 1 else 0
            for (i in startIdx until normalizedPage.size) {
                merged.add(normalizedPage[i])
            }
        }

        return merged.mapIndexed { idx, region ->
            region.copy(index = idx, code = "%02d".format(idx + 1))
        }
    }

    private fun tryMergeHtmlTables(firstHtml: String, secondHtml: String): String? {
        if (!firstHtml.contains("<table", ignoreCase = true) ||
            !secondHtml.contains("<table", ignoreCase = true)
        ) {
            return null
        }

        val rows1 = TR_REGEX.findAll(firstHtml).map { it.value }.toList()
        val rows2 = TR_REGEX.findAll(secondHtml).map { it.value }.toList()
        if (rows1.isEmpty() || rows2.isEmpty()) return null

        val cols1 = countCells(rows1.last())
        val cols2 = countCells(rows2.first())
        if (cols1 <= 0 || cols1 != cols2) return null

        val headerSig1 = normalizeRowSignature(rows1.first())
        val headerSig2 = normalizeRowSignature(rows2.first())
        val rowsToAppend = if (rows2.size > 1 && headerSig1.isNotEmpty() && headerSig1 == headerSig2) {
            rows2.drop(1)
        } else {
            rows2
        }

        val allRows = rows1 + rowsToAppend
        return buildString {
            append("<table>\n")
            for (row in allRows) {
                append("  ").append(row.trim()).append('\n')
            }
            append("</table>")
        }
    }

    private fun countCells(trHtml: String): Int =
        CELL_REGEX.findAll(trHtml).count()

    private fun normalizeRowSignature(trHtml: String): String =
        CELL_REGEX.findAll(trHtml)
            .joinToString("|") { it.groupValues[1].replace(Regex("<[^>]+>"), "").trim().lowercase() }

    private fun shouldJoinParagraphs(prevRaw: String, nextRaw: String): Boolean {
        val prev = prevRaw.trimEnd()
        val next = nextRaw.trimStart()
        if (prev.isEmpty() || next.isEmpty()) return false
        if (prev.endsWith("-")) return true
        val lastChar = prev.last()
        return lastChar !in TERMINAL_PUNCT && next.first().isLowerCase()
    }

    private fun joinParagraphText(prevRaw: String, nextRaw: String): String {
        val prev = prevRaw.trimEnd()
        val next = nextRaw.trimStart()
        return if (prev.endsWith("-") && prev.length >= 2 && prev[prev.lastIndex - 1].isLetter()) {
            prev.dropLast(1) + next
        } else {
            "$prev $next"
        }
    }
}
