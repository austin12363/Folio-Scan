package com.folioscan.export

import java.io.File

/**
 * Pure-Kotlin UTF-8 Markdown assembler preserving emphasis, HTML merged tables,
 * normalized LaTeX equations, figure asset links, and optional header/footer stripping.
 */
object MarkdownAssembler {

    private val STANDALONE_PAGE_NUMBER_REGEX = Regex(
        pattern = "^(?:page\\s+\\d+(?:\\s+of\\s+\\d+)?|[—–\\-]\\s*\\d+\\s*[—–\\-]|\\d+\\s*/\\s*\\d+|\\d{1,4})$",
        option = RegexOption.IGNORE_CASE,
    )

    private val INLINE_PAREN_MATH_REGEX = Regex("""\\\((.+?)\\\)""", RegexOption.DOT_MATCHES_ALL)
    private val DISPLAY_BRACKET_MATH_REGEX = Regex("""\\\[(.+?)\\\]""", RegexOption.DOT_MATCHES_ALL)
    private val LEADING_HASH_REGEX = Regex("""^#{1,6}\s+""")

    /**
     * Assembles a complete UTF-8 Markdown document string according to [options].
     */
    fun assemble(
        document: ExportDocument,
        options: ExportOptions = ExportOptions(format = ExportFormat.MD),
    ): String {
        val visibleRegions = document.regions
            .sortedBy { it.index }
            .filterNot { options.stripHeadersFooters && isLikelyHeaderOrFooter(it) }

        val blocks = mutableListOf<String>()

        val hasLeadingH1 = visibleRegions.firstOrNull()?.let {
            it.type == ExportRegionType.HEADING && effectiveHeadingLevel(it) == 1
        } == true
        if (!hasLeadingH1 && document.title.isNotBlank()) {
            blocks.add("# ${document.title.trim()}")
        }

        for (region in visibleRegions) {
            when (region.type) {
                ExportRegionType.HEADING -> {
                    val level = effectiveHeadingLevel(region)
                    val prefix = "#".repeat(level)
                    val body = normalizeInlineLatex(
                        region.content.trim().replace(LEADING_HASH_REGEX, ""),
                    )
                    if (body.isNotEmpty()) {
                        blocks.add("$prefix $body")
                    }
                }
                ExportRegionType.PARAGRAPH -> {
                    val body = normalizeInlineLatex(region.content.trim())
                    if (body.isNotEmpty()) {
                        blocks.add(body)
                    }
                }
                ExportRegionType.TABLE -> {
                    val rendered = assembleTable(region, options.preserveMergedSpans)
                    if (rendered.isNotEmpty()) {
                        blocks.add(rendered)
                    }
                }
                ExportRegionType.EQUATION -> {
                    val normalized = normalizeLatexBlock(region.content, region.isDisplayEquation)
                    if (normalized.isNotEmpty()) {
                        blocks.add(normalized)
                    }
                }
                ExportRegionType.CHART -> {
                    val chartBlock = assembleChart(region, options.preserveMergedSpans)
                    if (chartBlock.isNotEmpty()) {
                        blocks.add(chartBlock)
                    }
                }
                ExportRegionType.SEAL -> {
                    val sealBlock = assembleSeal(region, options.embedCroppedFigures)
                    if (sealBlock != null) {
                        blocks.add(sealBlock)
                    }
                }
                ExportRegionType.FIGURE -> {
                    val figureBlock = assembleFigure(region, options.embedCroppedFigures)
                    if (figureBlock != null) {
                        blocks.add(figureBlock)
                    }
                }
            }
        }

        return if (blocks.isEmpty()) "" else blocks.joinToString("\n\n") + "\n"
    }

    /**
     * Returns `true` if [region] is explicitly flagged as a running header/footer
     * or matches a conservative standalone page-number pattern.
     */
    fun isLikelyHeaderOrFooter(region: ExportRegion): Boolean {
        if (region.isHeaderOrFooter) return true
        if (region.type == ExportRegionType.PARAGRAPH) {
            val trimmed = region.content.trim()
            if (trimmed.isNotEmpty() && trimmed.length <= 24 && STANDALONE_PAGE_NUMBER_REGEX.matches(trimmed)) {
                return true
            }
        }
        return false
    }

    /**
     * Normalizes LaTeX delimiters for Markdown output (`$$...$$` display or `$...$` inline).
     */
    fun normalizeLatexBlock(raw: String, display: Boolean = true): String {
        val core = LatexToOmmlConverter.normalizeLatex(raw)
        if (core.isEmpty()) return ""
        return if (display) {
            "\$\$$core\$\$"
        } else {
            "\$$core\$"
        }
    }

    /**
     * Converts `\(...\)` -> `$...$` and `\[...\]` -> `$$...$$` within prose while
     * preserving existing `**bold**`, `*italic*`, and `***bold italic***` markup.
     */
    fun normalizeInlineLatex(text: String): String {
        var out = DISPLAY_BRACKET_MATH_REGEX.replace(text) { match ->
            val inner = match.groupValues[1].trim()
            if (inner.isEmpty()) "" else "\$\$$inner\$\$"
        }
        out = INLINE_PAREN_MATH_REGEX.replace(out) { match ->
            val inner = match.groupValues[1].trim()
            if (inner.isEmpty()) "" else "\$$inner\$"
        }
        return out
    }

    internal fun effectiveHeadingLevel(region: ExportRegion): Int {
        val trimmed = region.content.trimStart()
        var hashCount = 0
        while (hashCount < trimmed.length && trimmed[hashCount] == '#') {
            hashCount++
        }
        return if (hashCount in 1..3 && hashCount < trimmed.length && trimmed[hashCount].isWhitespace()) {
            hashCount
        } else {
            region.headingLevel.coerceIn(1, 3)
        }
    }

    private fun assembleTable(region: ExportRegion, preserveMergedSpans: Boolean): String {
        val raw = region.content.trim()
        if (raw.isEmpty()) return ""
        val captionPrefix = region.caption?.trim()?.takeIf { it.isNotEmpty() }?.let { "$it\n\n" } ?: ""
        val isHtmlTable = raw.contains("<table", ignoreCase = true) || raw.contains("<tr", ignoreCase = true)

        val tableBody = if (isHtmlTable && preserveMergedSpans) {
            raw
        } else if (isHtmlTable) {
            val parsed = HtmlTableParser.parse(raw, preserveMergedSpans = false)
            renderGfmPipeTable(parsed)
        } else {
            raw
        }
        return if (tableBody.isEmpty()) "" else "$captionPrefix$tableBody"
    }

    private fun renderGfmPipeTable(table: ParsedTable): String {
        if (table.rows.isEmpty() || table.columnCount == 0) return ""
        val sb = StringBuilder()

        fun formatCell(cell: ParsedTableCell): String {
            if (cell.runs.isEmpty()) return cell.text.replace("|", "\\|").replace("\n", " ")
            return cell.runs.joinToString("") { span ->
                val safe = span.text.replace("|", "\\|").replace("\n", " ")
                when {
                    span.bold && span.italic -> "***$safe***"
                    span.bold -> "**$safe**"
                    span.italic -> "*$safe*"
                    else -> safe
                }
            }.trim()
        }

        val headerRow = table.rows.first()
        sb.append("| ")
        sb.append(headerRow.joinToString(" | ") { formatCell(it) })
        sb.append(" |\n")

        sb.append("| ")
        sb.append(List(table.columnCount) { "---" }.joinToString(" | "))
        sb.append(" |")

        for (rowIdx in 1 until table.rows.size) {
            val row = table.rows[rowIdx]
            sb.append("\n| ")
            sb.append(row.joinToString(" | ") { formatCell(it) })
            sb.append(" |")
        }
        return sb.toString()
    }

    private fun assembleChart(region: ExportRegion, preserveMergedSpans: Boolean): String {
        val raw = region.content.trim()
        if (raw.isEmpty()) return ""
        return assembleTable(region, preserveMergedSpans)
    }

    private fun assembleSeal(region: ExportRegion, embedCroppedFigures: Boolean): String? {
        val sealText = region.content.trim()
        if (sealText.isNotEmpty()) {
            val quoted = sealText.lines().joinToString("\n> ")
            return "> **Seal:** $quoted"
        }
        if (embedCroppedFigures && (region.imageBytes != null || !region.imagePath.isNullOrBlank())) {
            val alt = region.caption?.trim()?.takeIf { it.isNotEmpty() } ?: "Seal ${region.index}"
            return "![$alt](${resolveFigureAssetLink(region)})"
        }
        return region.caption?.trim()?.takeIf { it.isNotEmpty() }?.let { "> **Seal:** $it" }
    }

    private fun assembleFigure(region: ExportRegion, embedCroppedFigures: Boolean): String? {
        val alt = region.caption?.trim()?.takeIf { it.isNotEmpty() } ?: "Figure ${region.index}"
        if (!embedCroppedFigures) {
            return region.caption?.trim()?.takeIf { it.isNotEmpty() }?.let { "*[Figure omitted: $it]*" }
        }
        val assetLink = resolveFigureAssetLink(region)
        return "![$alt]($assetLink)"
    }

    private fun resolveFigureAssetLink(region: ExportRegion): String {
        val path = region.imagePath?.trim()
        if (!path.isNullOrEmpty()) {
            val fileName = File(path).name
            if (fileName.isNotEmpty()) {
                return "figures/$fileName"
            }
        }
        val ext = when {
            region.imageMimeType.contains("jpeg", ignoreCase = true) ||
                region.imageMimeType.contains("jpg", ignoreCase = true) -> "jpg"
            else -> "png"
        }
        return "figures/figure_${region.index.toString().padStart(2, '0')}.$ext"
    }
}
