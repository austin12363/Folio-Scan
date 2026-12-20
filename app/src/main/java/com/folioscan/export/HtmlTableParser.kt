package com.folioscan.export

/**
 * Styled inline text span parsed from HTML table cell content.
 */
data class InlineSpan(
    val text: String,
    val bold: Boolean = false,
    val italic: Boolean = false,
)

/**
 * OOXML vertical-merge state for a table cell.
 */
enum class VMergeState {
    NONE,
    RESTART,
    CONTINUE,
}

/**
 * Grid-aligned cell carrying exact OOXML `gridSpan` and `vMerge` flags.
 */
data class ParsedTableCell(
    val rowIndex: Int,
    val colIndex: Int,
    val text: String,
    val runs: List<InlineSpan>,
    val isHeader: Boolean,
    val gridSpan: Int = 1,
    val vMerge: VMergeState = VMergeState.NONE,
    val rowSpan: Int = 1,
)

/**
 * Result of parsing an HTML `<table>` into an aligned row-major cell grid.
 */
data class ParsedTable(
    val rows: List<List<ParsedTableCell>>,
    val columnCount: Int,
)

/**
 * Pure-Kotlin HTML `<table>` parser producing an OOXML-ready aligned grid.
 *
 * Handles `<thead>`, `<tbody>`, `<tfoot>`, `<tr>`, `<th>`, `<td>`, `rowspan`, `colspan`,
 * nested `<b>`/`<strong>`, `<i>`/`<em>`, `<br>`, and common HTML character entities.
 */
object HtmlTableParser {

    private const val MAX_SPAN = 100

    private data class RawCell(
        val innerHtml: String,
        val isHeader: Boolean,
        val colSpan: Int,
        val rowSpan: Int,
    )

    private data class RawRow(
        val cells: List<RawCell>,
        val inHeaderSection: Boolean,
    )

    private data class ActiveRowSpan(
        var remainingRows: Int,
        val gridSpan: Int,
        val isHeader: Boolean,
    )

    /**
     * Parses an HTML `<table>` string into a rectangular [ParsedTable].
     *
     * When [preserveMergedSpans] is `true`, cells carry exact OOXML `gridSpan` and
     * `vMerge` (`RESTART` / `CONTINUE`) flags. When `false`, merged slots are flattened
     * into individual `1x1` cells with `VMergeState.NONE`.
     */
    fun parse(html: String, preserveMergedSpans: Boolean = true): ParsedTable {
        val rawRows = extractRawRows(html)
        if (rawRows.isEmpty()) {
            return ParsedTable(rows = emptyList(), columnCount = 0)
        }

        val activeSpans = mutableMapOf<Int, ActiveRowSpan>()
        val occupiedCols = mutableSetOf<Int>()
        val gridRows = mutableListOf<MutableList<ParsedTableCell>>()
        var maxCols = 0

        for ((rowIndex, rawRow) in rawRows.withIndex()) {
            val rowCells = mutableListOf<ParsedTableCell>()
            var col = 0

            fun emitActiveSpansAtCurrentCol() {
                while (col in occupiedCols) {
                    val span = activeSpans[col]
                    if (span != null) {
                        val effectiveGridSpan = if (preserveMergedSpans) span.gridSpan else 1
                        if (preserveMergedSpans) {
                            rowCells.add(
                                ParsedTableCell(
                                    rowIndex = rowIndex,
                                    colIndex = col,
                                    text = "",
                                    runs = emptyList(),
                                    isHeader = span.isHeader,
                                    gridSpan = effectiveGridSpan,
                                    vMerge = VMergeState.CONTINUE,
                                    rowSpan = 1,
                                ),
                            )
                            for (c in col until col + span.gridSpan) {
                                occupiedCols.remove(c)
                            }
                            col += span.gridSpan
                        } else {
                            for (c in col until col + span.gridSpan) {
                                rowCells.add(
                                    ParsedTableCell(
                                        rowIndex = rowIndex,
                                        colIndex = c,
                                        text = "",
                                        runs = emptyList(),
                                        isHeader = span.isHeader,
                                        gridSpan = 1,
                                        vMerge = VMergeState.NONE,
                                        rowSpan = 1,
                                    ),
                                )
                                occupiedCols.remove(c)
                            }
                            col += span.gridSpan
                        }
                        span.remainingRows -= 1
                        if (span.remainingRows <= 0) {
                            activeSpans.remove(col - span.gridSpan)
                        }
                    } else {
                        occupiedCols.remove(col)
                        col++
                    }
                }
            }

            // Snapshot occupied columns belonging to rowspans carried over from earlier rows.
            occupiedCols.clear()
            for ((startCol, span) in activeSpans) {
                for (c in startCol until startCol + span.gridSpan) {
                    occupiedCols.add(c)
                }
            }

            for (rawCell in rawRow.cells) {
                emitActiveSpansAtCurrentCol()

                val isHeader = rawCell.isHeader || rawRow.inHeaderSection
                val colSpan = rawCell.colSpan.coerceIn(1, MAX_SPAN)
                val rowSpan = rawCell.rowSpan.coerceIn(1, MAX_SPAN)
                val runs = parseInlineRuns(rawCell.innerHtml)
                val plainText = runs.joinToString("") { it.text }.trim()

                if (preserveMergedSpans) {
                    val vMerge = if (rowSpan > 1) VMergeState.RESTART else VMergeState.NONE
                    rowCells.add(
                        ParsedTableCell(
                            rowIndex = rowIndex,
                            colIndex = col,
                            text = plainText,
                            runs = runs,
                            isHeader = isHeader,
                            gridSpan = colSpan,
                            vMerge = vMerge,
                            rowSpan = rowSpan,
                        ),
                    )
                } else {
                    rowCells.add(
                        ParsedTableCell(
                            rowIndex = rowIndex,
                            colIndex = col,
                            text = plainText,
                            runs = runs,
                            isHeader = isHeader,
                            gridSpan = 1,
                            vMerge = VMergeState.NONE,
                            rowSpan = 1,
                        ),
                    )
                    for (offset in 1 until colSpan) {
                        rowCells.add(
                            ParsedTableCell(
                                rowIndex = rowIndex,
                                colIndex = col + offset,
                                text = "",
                                runs = emptyList(),
                                isHeader = isHeader,
                                gridSpan = 1,
                                vMerge = VMergeState.NONE,
                                rowSpan = 1,
                            ),
                        )
                    }
                }

                if (rowSpan > 1) {
                    activeSpans[col] = ActiveRowSpan(
                        remainingRows = rowSpan - 1,
                        gridSpan = colSpan,
                        isHeader = isHeader,
                    )
                }
                col += colSpan
            }

            // Emit any trailing active rowspans to the right of the last explicit cell.
            while (occupiedCols.isNotEmpty()) {
                val nextOccupied = occupiedCols.minOrNull() ?: break
                while (col < nextOccupied) {
                    rowCells.add(
                        ParsedTableCell(
                            rowIndex = rowIndex,
                            colIndex = col,
                            text = "",
                            runs = emptyList(),
                            isHeader = rawRow.inHeaderSection,
                            gridSpan = 1,
                            vMerge = VMergeState.NONE,
                            rowSpan = 1,
                        ),
                    )
                    col++
                }
                emitActiveSpansAtCurrentCol()
            }

            if (col > maxCols) maxCols = col
            gridRows.add(rowCells)
        }

        // Pad short rows so every row sums to columnCount.
        for ((rowIndex, rowCells) in gridRows.withIndex()) {
            var width = rowCells.sumOf { it.gridSpan }
            while (width < maxCols) {
                rowCells.add(
                    ParsedTableCell(
                        rowIndex = rowIndex,
                        colIndex = width,
                        text = "",
                        runs = emptyList(),
                        isHeader = false,
                        gridSpan = 1,
                        vMerge = VMergeState.NONE,
                        rowSpan = 1,
                    ),
                )
                width++
            }
        }

        return ParsedTable(rows = gridRows, columnCount = maxCols)
    }

    /**
     * Parses inline HTML emphasis (`<b>`/`<strong>`, `<i>`/`<em>`, `<br>`) into styled runs.
     */
    fun parseInlineRuns(innerHtml: String): List<InlineSpan> {
        val runs = mutableListOf<InlineSpan>()
        val buffer = StringBuilder()
        var boldDepth = 0
        var italicDepth = 0
        var i = 0

        fun flush() {
            if (buffer.isEmpty()) return
            val decoded = decodeHtmlEntities(buffer.toString())
            buffer.setLength(0)
            if (decoded.isEmpty()) return
            val isBold = boldDepth > 0
            val isItalic = italicDepth > 0
            val last = runs.lastOrNull()
            if (last != null && last.bold == isBold && last.italic == isItalic) {
                runs[runs.lastIndex] = last.copy(text = last.text + decoded)
            } else {
                runs.add(InlineSpan(text = decoded, bold = isBold, italic = isItalic))
            }
        }

        while (i < innerHtml.length) {
            if (innerHtml[i] == '<') {
                val closeIdx = findTagEnd(innerHtml, i)
                if (closeIdx > i) {
                    val tagContent = innerHtml.substring(i + 1, closeIdx).trim()
                    val isClosing = tagContent.startsWith("/")
                    val tagBody = if (isClosing) tagContent.substring(1).trim() else tagContent
                    val nameEnd = tagBody.indexOfFirst { it.isWhitespace() || it == '/' }
                        .let { if (it == -1) tagBody.length else it }
                    val rawName = tagBody.substring(0, nameEnd).lowercase()

                    when (rawName) {
                        "b", "strong" -> {
                            flush()
                            if (isClosing) {
                                if (boldDepth > 0) boldDepth--
                            } else {
                                boldDepth++
                            }
                        }
                        "i", "em" -> {
                            flush()
                            if (isClosing) {
                                if (italicDepth > 0) italicDepth--
                            } else {
                                italicDepth++
                            }
                        }
                        "br" -> {
                            buffer.append('\n')
                        }
                        else -> Unit
                    }
                    i = closeIdx + 1
                    continue
                }
            }
            buffer.append(innerHtml[i])
            i++
        }
        flush()

        // Normalize surrounding whitespace across the full cell while keeping internal spaces.
        if (runs.isEmpty()) return emptyList()
        val firstTrimmed = runs.first().let { it.copy(text = it.text.replace(Regex("[ \\t\\r\\n]+"), " ")) }
        runs[0] = firstTrimmed
        for (idx in 1 until runs.size) {
            runs[idx] = runs[idx].copy(text = runs[idx].text.replace(Regex("[ \\t\\r]+"), " "))
        }
        // Trim leading whitespace on first run and trailing whitespace on last run.
        runs[0] = runs[0].copy(text = runs[0].text.trimStart(' ', '\t', '\r', '\n'))
        runs[runs.lastIndex] = runs.last().copy(text = runs.last().text.trimEnd(' ', '\t', '\r', '\n'))
        return runs.filter { it.text.isNotEmpty() }
    }

    /**
     * Decodes standard named and numeric HTML character entities.
     */
    internal fun decodeHtmlEntities(input: String): String {
        if (!input.contains('&')) return input
        val sb = StringBuilder(input.length)
        var i = 0
        while (i < input.length) {
            if (input[i] == '&') {
                val semi = input.indexOf(';', i + 1)
                if (semi in (i + 2)..(i + 12)) {
                    val entity = input.substring(i + 1, semi)
                    val decoded = resolveEntity(entity)
                    if (decoded != null) {
                        sb.append(decoded)
                        i = semi + 1
                        continue
                    }
                }
            }
            sb.append(input[i])
            i++
        }
        return sb.toString()
    }

    private fun resolveEntity(entity: String): String? {
        if (entity.startsWith("#x", ignoreCase = true)) {
            val code = entity.substring(2).toIntOrNull(16) ?: return null
            return if (code in 0..0x10FFFF) String(Character.toChars(code)) else null
        }
        if (entity.startsWith("#")) {
            val code = entity.substring(1).toIntOrNull(10) ?: return null
            return if (code in 0..0x10FFFF) String(Character.toChars(code)) else null
        }
        return when (entity) {
            "amp" -> "&"
            "lt" -> "<"
            "gt" -> ">"
            "quot" -> "\""
            "apos" -> "'"
            "nbsp" -> " "
            "middot" -> "·"
            "ndash" -> "–"
            "mdash" -> "—"
            "times" -> "×"
            "plusmn" -> "±"
            "deg" -> "°"
            "le" -> "≤"
            "ge" -> "≥"
            "ne" -> "≠"
            else -> null
        }
    }

    private fun extractRawRows(html: String): List<RawRow> {
        val rows = mutableListOf<RawRow>()
        var inThead = false
        var inRow = false
        var currentCells = mutableListOf<RawCell>()

        var currentCellHeader = false
        var currentCellColSpan = 1
        var currentCellRowSpan = 1
        var currentCellStart = -1
        var inCell = false

        var i = 0
        while (i < html.length) {
            if (html[i] == '<') {
                val closeIdx = findTagEnd(html, i)
                if (closeIdx > i) {
                    val rawTag = html.substring(i + 1, closeIdx).trim()
                    val isClosing = rawTag.startsWith("/")
                    val tagBody = if (isClosing) rawTag.substring(1).trim() else rawTag
                    val nameEnd = tagBody.indexOfFirst { it.isWhitespace() || it == '/' }
                        .let { if (it == -1) tagBody.length else it }
                    val tagName = tagBody.substring(0, nameEnd).lowercase()
                    val attrs = if (!isClosing && nameEnd < tagBody.length) {
                        parseAttributes(tagBody.substring(nameEnd))
                    } else {
                        emptyMap()
                    }

                    when (tagName) {
                        "thead" -> inThead = !isClosing
                        "tbody", "tfoot" -> if (!isClosing) inThead = false
                        "tr" -> {
                            if (isClosing) {
                                if (inCell && currentCellStart >= 0) {
                                    currentCells.add(
                                        RawCell(
                                            innerHtml = html.substring(currentCellStart, i),
                                            isHeader = currentCellHeader,
                                            colSpan = currentCellColSpan,
                                            rowSpan = currentCellRowSpan,
                                        ),
                                    )
                                    inCell = false
                                }
                                if (inRow) {
                                    rows.add(RawRow(cells = currentCells, inHeaderSection = inThead))
                                    currentCells = mutableListOf()
                                    inRow = false
                                }
                            } else {
                                if (inRow && currentCells.isNotEmpty()) {
                                    rows.add(RawRow(cells = currentCells, inHeaderSection = inThead))
                                    currentCells = mutableListOf()
                                }
                                inRow = true
                                inCell = false
                            }
                        }
                        "th", "td" -> {
                            if (isClosing) {
                                if (inCell && currentCellStart >= 0) {
                                    currentCells.add(
                                        RawCell(
                                            innerHtml = html.substring(currentCellStart, i),
                                            isHeader = currentCellHeader,
                                            colSpan = currentCellColSpan,
                                            rowSpan = currentCellRowSpan,
                                        ),
                                    )
                                    inCell = false
                                    currentCellStart = -1
                                }
                            } else {
                                // Implicitly close an unclosed previous cell.
                                if (inCell && currentCellStart >= 0) {
                                    currentCells.add(
                                        RawCell(
                                            innerHtml = html.substring(currentCellStart, i),
                                            isHeader = currentCellHeader,
                                            colSpan = currentCellColSpan,
                                            rowSpan = currentCellRowSpan,
                                        ),
                                    )
                                }
                                if (!inRow) inRow = true
                                inCell = true
                                currentCellHeader = tagName == "th"
                                currentCellColSpan = attrs["colspan"]?.toIntOrNull()?.coerceIn(1, MAX_SPAN) ?: 1
                                currentCellRowSpan = attrs["rowspan"]?.toIntOrNull()?.coerceIn(1, MAX_SPAN) ?: 1
                                currentCellStart = closeIdx + 1
                            }
                        }
                        else -> Unit
                    }

                    i = closeIdx + 1
                    continue
                }
            }
            i++
        }

        // Flush unclosed trailing cell / row gracefully.
        if (inCell && currentCellStart >= 0) {
            currentCells.add(
                RawCell(
                    innerHtml = html.substring(currentCellStart),
                    isHeader = currentCellHeader,
                    colSpan = currentCellColSpan,
                    rowSpan = currentCellRowSpan,
                ),
            )
        }
        if (inRow && currentCells.isNotEmpty()) {
            rows.add(RawRow(cells = currentCells, inHeaderSection = inThead))
        }

        return rows
    }

    private fun findTagEnd(html: String, start: Int): Int {
        var inSingle = false
        var inDouble = false
        var i = start + 1
        while (i < html.length) {
            val ch = html[i]
            when {
                ch == '\'' && !inDouble -> inSingle = !inSingle
                ch == '"' && !inSingle -> inDouble = !inDouble
                ch == '>' && !inSingle && !inDouble -> return i
            }
            i++
        }
        return -1
    }

    private fun parseAttributes(raw: String): Map<String, String> {
        val result = mutableMapOf<String, String>()
        var i = 0
        while (i < raw.length) {
            while (i < raw.length && (raw[i].isWhitespace() || raw[i] == '/')) i++
            if (i >= raw.length) break

            val nameStart = i
            while (i < raw.length && !raw[i].isWhitespace() && raw[i] != '=' && raw[i] != '/') i++
            val name = raw.substring(nameStart, i).lowercase()
            if (name.isEmpty()) break

            while (i < raw.length && raw[i].isWhitespace()) i++
            if (i >= raw.length || raw[i] != '=') {
                result[name] = ""
                continue
            }
            i++ // consume '='
            while (i < raw.length && raw[i].isWhitespace()) i++
            if (i >= raw.length) break

            val value = when (raw[i]) {
                '"', '\'' -> {
                    val quote = raw[i++]
                    val valStart = i
                    while (i < raw.length && raw[i] != quote) i++
                    val v = raw.substring(valStart, i)
                    if (i < raw.length) i++
                    v
                }
                else -> {
                    val valStart = i
                    while (i < raw.length && !raw[i].isWhitespace() && raw[i] != '/') i++
                    raw.substring(valStart, i)
                }
            }
            result[name] = value
        }
        return result
    }
}
