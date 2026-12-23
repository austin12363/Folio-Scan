package com.folioscan.export

import java.io.ByteArrayOutputStream
import java.io.File
import java.io.FileOutputStream
import java.io.OutputStream
import java.nio.charset.StandardCharsets
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

/**
 * Pure-Kotlin OOXML (`.docx`) writer using only JDK [ZipOutputStream].
 *
 * Generates valid Microsoft Word packages containing:
 * - `[Content_Types].xml`
 * - `_rels/.rels`
 * - `word/_rels/document.xml.rels`
 * - `word/styles.xml`
 * - `word/document.xml`
 * - Optional `word/media/imageN.{png|jpeg}` for cropped figure regions
 *
 * Supports Heading1–3, inline bold/italic (`<w:b/>`, `<w:i/>`), bordered tables with
 * `<w:gridSpan>` and `<w:vMerge>` (`restart` / `continue`), and native inline `<m:oMath>`
 * + display `<m:oMathPara>` equations via [LatexToOmmlConverter].
 */
object DocxOoxmlWriter {

    private const val PAGE_CONTENT_WIDTH_DXA = 9360 // 6.5 in at 1440 twips/in (Letter w/ 1 in margins)
    private const val DEFAULT_IMAGE_WIDTH_EMU = 4572000L // 5.0 in
    private const val DEFAULT_IMAGE_HEIGHT_EMU = 2743200L // 3.0 in

    /**
     * Parsed inline segment inside a Markdown paragraph or heading.
     */
    sealed class InlineSegment {
        data class Text(
            val value: String,
            val bold: Boolean = false,
            val italic: Boolean = false,
        ) : InlineSegment()

        data class Math(
            val latex: String,
            val display: Boolean = false,
        ) : InlineSegment()
    }

    private data class EmbeddedMedia(
        val rId: String,
        val entryPath: String, // e.g. word/media/image1.png
        val targetPath: String, // e.g. media/image1.png
        val extension: String, // e.g. png
        val contentType: String, // e.g. image/png
        val bytes: ByteArray,
    )

    /**
     * Builds a `.docx` archive completely in memory and returns its raw bytes.
     */
    fun writeToBytes(
        document: ExportDocument,
        options: ExportOptions = ExportOptions(format = ExportFormat.DOCX),
    ): ByteArray {
        val baos = ByteArrayOutputStream(8192)
        writeToStream(document, baos, options)
        return baos.toByteArray()
    }

    /**
     * Writes a valid `.docx` archive to [outputFile], creating parent directories if needed.
     */
    fun writeToFile(
        document: ExportDocument,
        outputFile: File,
        options: ExportOptions = ExportOptions(format = ExportFormat.DOCX),
    ) {
        outputFile.parentFile?.let { parent ->
            if (!parent.exists()) parent.mkdirs()
        }
        FileOutputStream(outputFile).use { fos ->
            writeToStream(document, fos, options)
        }
    }

    /**
     * Streams a valid `.docx` archive into [outputStream] (does not close [outputStream]).
     */
    fun writeToStream(
        document: ExportDocument,
        outputStream: OutputStream,
        options: ExportOptions = ExportOptions(format = ExportFormat.DOCX),
    ) {
        val visibleRegions = document.regions
            .sortedBy { it.index }
            .filterNot { options.stripHeadersFooters && MarkdownAssembler.isLikelyHeaderOrFooter(it) }

        val mediaList = mutableListOf<EmbeddedMedia>()
        val mediaByRegion = mutableMapOf<Int, EmbeddedMedia>()

        if (options.embedCroppedFigures) {
            for (region in visibleRegions) {
                if (region.type != ExportRegionType.FIGURE && region.type != ExportRegionType.SEAL) continue
                val bytes = resolveFigureBytes(region) ?: continue
                val index = mediaList.size + 1
                val (ext, mime) = resolveImageExtensionAndMime(region.imageMimeType, region.imagePath)
                val media = EmbeddedMedia(
                    rId = "rIdImg$index",
                    entryPath = "word/media/image$index.$ext",
                    targetPath = "media/image$index.$ext",
                    extension = ext,
                    contentType = mime,
                    bytes = bytes,
                )
                mediaList.add(media)
                mediaByRegion[region.index] = media
            }
        }

        val documentXml = buildDocumentXml(document, visibleRegions, options, mediaByRegion)
        val contentTypesXml = buildContentTypesXml(mediaList)
        val rootRelsXml = buildRootRelsXml()
        val documentRelsXml = buildDocumentRelsXml(mediaList)
        val stylesXml = buildStylesXml()

        val zip = ZipOutputStream(outputStream)
        putXmlEntry(zip, "[Content_Types].xml", contentTypesXml)
        putXmlEntry(zip, "_rels/.rels", rootRelsXml)
        putXmlEntry(zip, "word/_rels/document.xml.rels", documentRelsXml)
        putXmlEntry(zip, "word/styles.xml", stylesXml)
        putXmlEntry(zip, "word/document.xml", documentXml)
        for (media in mediaList) {
            zip.putNextEntry(ZipEntry(media.entryPath))
            zip.write(media.bytes)
            zip.closeEntry()
        }
        zip.finish()
        zip.flush()
    }

    /**
     * Parses inline Markdown bold/italic (`***`, `**`, `*`) and math (`$...$`, `$$...$$`, `\(...\)`).
     */
    fun parseMarkdownInlineSegments(text: String): List<InlineSegment> {
        val segments = mutableListOf<InlineSegment>()
        val buf = StringBuilder()
        var bold = false
        var italic = false
        var i = 0

        fun flush() {
            if (buf.isEmpty()) return
            val str = buf.toString()
            buf.setLength(0)
            val prev = segments.lastOrNull()
            if (prev is InlineSegment.Text && prev.bold == bold && prev.italic == italic) {
                segments[segments.lastIndex] = prev.copy(value = prev.value + str)
            } else {
                segments.add(InlineSegment.Text(str, bold = bold, italic = italic))
            }
        }

        while (i < text.length) {
            // Display math $$...$$
            if (text.startsWith("$$", i)) {
                val end = text.indexOf("$$", i + 2)
                if (end > i + 2) {
                    flush()
                    segments.add(InlineSegment.Math(text.substring(i + 2, end).trim(), display = true))
                    i = end + 2
                    continue
                }
            }
            // Display math \[...\]
            if (text.startsWith("\\[", i)) {
                val end = text.indexOf("\\]", i + 2)
                if (end > i + 2) {
                    flush()
                    segments.add(InlineSegment.Math(text.substring(i + 2, end).trim(), display = true))
                    i = end + 2
                    continue
                }
            }
            // Inline math \(...\)
            if (text.startsWith("\\(", i)) {
                val end = text.indexOf("\\)", i + 2)
                if (end > i + 2) {
                    flush()
                    segments.add(InlineSegment.Math(text.substring(i + 2, end).trim(), display = false))
                    i = end + 2
                    continue
                }
            }
            // Inline math $...$
            if (text[i] == '$' && (i == 0 || text[i - 1] != '\\')) {
                val end = findClosingDollar(text, i + 1)
                if (end > i + 1) {
                    flush()
                    segments.add(InlineSegment.Math(text.substring(i + 1, end).trim(), display = false))
                    i = end + 1
                    continue
                }
            }
            // Emphasis markers ***, **, *
            if (text.startsWith("***", i)) {
                if (bold && italic) {
                    flush()
                    bold = false
                    italic = false
                    i += 3
                    continue
                } else if (text.indexOf("***", i + 3) != -1) {
                    flush()
                    bold = true
                    italic = true
                    i += 3
                    continue
                }
            }
            if (text.startsWith("**", i)) {
                if (bold) {
                    flush()
                    bold = false
                    i += 2
                    continue
                } else if (text.indexOf("**", i + 2) != -1) {
                    flush()
                    bold = true
                    i += 2
                    continue
                }
            }
            if (text[i] == '*') {
                if (italic) {
                    flush()
                    italic = false
                    i += 1
                    continue
                } else if (text.indexOf('*', i + 1) != -1 && (i + 1 < text.length && !text[i + 1].isWhitespace())) {
                    flush()
                    italic = true
                    i += 1
                    continue
                }
            }

            buf.append(text[i])
            i++
        }
        flush()
        return segments
    }

    private fun findClosingDollar(text: String, start: Int): Int {
        var i = start
        while (i < text.length) {
            if (text[i] == '$' && text[i - 1] != '\\') {
                return i
            }
            if (text[i] == '\n') return -1
            i++
        }
        return -1
    }

    private fun putXmlEntry(zip: ZipOutputStream, entryName: String, content: String) {
        zip.putNextEntry(ZipEntry(entryName))
        zip.write(content.toByteArray(StandardCharsets.UTF_8))
        zip.closeEntry()
    }

    private fun resolveFigureBytes(region: ExportRegion): ByteArray? {
        region.imageBytes?.let { if (it.isNotEmpty()) return it }
        val path = region.imagePath?.trim() ?: return null
        val file = File(path)
        return if (file.exists() && file.isFile && file.canRead()) file.readBytes() else null
    }

    private fun resolveImageExtensionAndMime(mimeType: String, imagePath: String?): Pair<String, String> {
        val lowerMime = mimeType.lowercase()
        val lowerPath = imagePath?.lowercase() ?: ""
        return when {
            lowerMime.contains("jpeg") || lowerMime.contains("jpg") ||
                lowerPath.endsWith(".jpg") || lowerPath.endsWith(".jpeg") -> "jpeg" to "image/jpeg"
            else -> "png" to "image/png"
        }
    }

    // -----------------------------------------------------------------------
    // Package XML builders
    // -----------------------------------------------------------------------

    private fun buildContentTypesXml(mediaList: List<EmbeddedMedia>): String = buildString {
        append("<?xml version=\"1.0\" encoding=\"UTF-8\" standalone=\"yes\"?>")
        append("<Types xmlns=\"http://schemas.openxmlformats.org/package/2006/content-types\">")
        append("<Default Extension=\"rels\" ContentType=\"application/vnd.openxmlformats-package.relationships+xml\"/>")
        append("<Default Extension=\"xml\" ContentType=\"application/xml\"/>")
        val addedExts = mutableSetOf<String>()
        for (media in mediaList) {
            if (addedExts.add(media.extension)) {
                append("<Default Extension=\"")
                append(media.extension)
                append("\" ContentType=\"")
                append(media.contentType)
                append("\"/>")
            }
        }
        append("<Override PartName=\"/word/document.xml\" ContentType=\"application/vnd.openxmlformats-officedocument.wordprocessingml.document.main+xml\"/>")
        append("<Override PartName=\"/word/styles.xml\" ContentType=\"application/vnd.openxmlformats-officedocument.wordprocessingml.styles+xml\"/>")
        append("</Types>")
    }

    private fun buildRootRelsXml(): String =
        "<?xml version=\"1.0\" encoding=\"UTF-8\" standalone=\"yes\"?>" +
            "<Relationships xmlns=\"http://schemas.openxmlformats.org/package/2006/relationships\">" +
            "<Relationship Id=\"rId1\" " +
            "Type=\"http://schemas.openxmlformats.org/officeDocument/2006/relationships/officeDocument\" " +
            "Target=\"word/document.xml\"/>" +
            "</Relationships>"

    private fun buildDocumentRelsXml(mediaList: List<EmbeddedMedia>): String = buildString {
        append("<?xml version=\"1.0\" encoding=\"UTF-8\" standalone=\"yes\"?>")
        append("<Relationships xmlns=\"http://schemas.openxmlformats.org/package/2006/relationships\">")
        append("<Relationship Id=\"rIdStyles\" ")
        append("Type=\"http://schemas.openxmlformats.org/officeDocument/2006/relationships/styles\" ")
        append("Target=\"styles.xml\"/>")
        for (media in mediaList) {
            append("<Relationship Id=\"")
            append(media.rId)
            append("\" Type=\"http://schemas.openxmlformats.org/officeDocument/2006/relationships/image\" Target=\"")
            append(media.targetPath)
            append("\"/>")
        }
        append("</Relationships>")
    }

    private fun buildStylesXml(): String = buildString {
        append("<?xml version=\"1.0\" encoding=\"UTF-8\" standalone=\"yes\"?>")
        append("<w:styles xmlns:w=\"http://schemas.openxmlformats.org/wordprocessingml/2006/main\">")
        append("<w:docDefaults>")
        append("<w:rPrDefault><w:rPr>")
        append("<w:rFonts w:ascii=\"Public Sans\" w:hAnsi=\"Public Sans\" w:cs=\"Public Sans\"/>")
        append("<w:sz w:val=\"22\"/><w:szCs w:val=\"22\"/>")
        append("<w:color w:val=\"16181A\"/>")
        append("</w:rPr></w:rPrDefault>")
        append("<w:pPrDefault><w:pPr><w:spacing w:after=\"120\" w:line=\"276\" w:lineRule=\"auto\"/></w:pPr></w:pPrDefault>")
        append("</w:docDefaults>")
        append("<w:style w:type=\"paragraph\" w:default=\"1\" w:styleId=\"Normal\">")
        append("<w:name w:val=\"Normal\"/>")
        append("<w:qFormat/>")
        append("</w:style>")
        appendHeadingStyle("Heading1", "heading 1", 36, 240, 120)
        appendHeadingStyle("Heading2", "heading 2", 28, 200, 80)
        appendHeadingStyle("Heading3", "heading 3", 24, 160, 60)
        append("<w:style w:type=\"paragraph\" w:styleId=\"Caption\">")
        append("<w:name w:val=\"caption\"/>")
        append("<w:basedOn w:val=\"Normal\"/>")
        append("<w:pPr><w:spacing w:before=\"60\" w:after=\"160\"/></w:pPr>")
        append("<w:rPr><w:i/><w:sz w:val=\"20\"/><w:color w:val=\"565758\"/></w:rPr>")
        append("</w:style>")
        append("<w:style w:type=\"table\" w:default=\"1\" w:styleId=\"TableNormal\">")
        append("<w:name w:val=\"Normal Table\"/>")
        append("<w:tblPr><w:tblInd w:w=\"0\" w:type=\"dxa\"/></w:tblPr>")
        append("</w:style>")
        append("</w:styles>")
    }

    private fun StringBuilder.appendHeadingStyle(
        styleId: String,
        name: String,
        sizeHalfPoints: Int,
        spaceBefore: Int,
        spaceAfter: Int,
    ) {
        append("<w:style w:type=\"paragraph\" w:styleId=\"$styleId\">")
        append("<w:name w:val=\"$name\"/>")
        append("<w:basedOn w:val=\"Normal\"/>")
        append("<w:next w:val=\"Normal\"/>")
        append("<w:qFormat/>")
        append("<w:pPr><w:keepNext/><w:spacing w:before=\"$spaceBefore\" w:after=\"$spaceAfter\"/></w:pPr>")
        append("<w:rPr><w:b/><w:sz w:val=\"$sizeHalfPoints\"/><w:szCs w:val=\"$sizeHalfPoints\"/></w:rPr>")
        append("</w:style>")
    }

    // -----------------------------------------------------------------------
    // word/document.xml builder
    // -----------------------------------------------------------------------

    private fun buildDocumentXml(
        document: ExportDocument,
        regions: List<ExportRegion>,
        options: ExportOptions,
        mediaByRegion: Map<Int, EmbeddedMedia>,
    ): String = buildString {
        append("<?xml version=\"1.0\" encoding=\"UTF-8\" standalone=\"yes\"?>")
        append("<w:document")
        append(" xmlns:w=\"http://schemas.openxmlformats.org/wordprocessingml/2006/main\"")
        append(" xmlns:m=\"http://schemas.openxmlformats.org/officeDocument/2006/math\"")
        append(" xmlns:r=\"http://schemas.openxmlformats.org/officeDocument/2006/relationships\"")
        append(" xmlns:wp=\"http://schemas.openxmlformats.org/drawingml/2006/wordprocessingDrawing\"")
        append(" xmlns:a=\"http://schemas.openxmlformats.org/drawingml/2006/main\"")
        append(" xmlns:pic=\"http://schemas.openxmlformats.org/drawingml/2006/picture\">")
        append("<w:body>")

        val hasLeadingH1 = regions.firstOrNull()?.let {
            it.type == ExportRegionType.HEADING && MarkdownAssembler.effectiveHeadingLevel(it) == 1
        } == true
        if (!hasLeadingH1 && document.title.isNotBlank()) {
            appendHeadingParagraph(document.title.trim(), level = 1, includeOmml = options.includeOmmlEquations)
        }

        var drawingDocPrId = 1
        for (region in regions) {
            when (region.type) {
                ExportRegionType.HEADING -> {
                    val level = MarkdownAssembler.effectiveHeadingLevel(region)
                    val clean = region.content.trim().replace(Regex("^#{1,6}\\s+"), "")
                    if (clean.isNotEmpty()) {
                        appendHeadingParagraph(clean, level, options.includeOmmlEquations)
                    }
                }
                ExportRegionType.PARAGRAPH -> {
                    val lines = region.content.trim().split('\n')
                    for (line in lines) {
                        val trimmed = line.trim()
                        if (trimmed.isNotEmpty()) {
                            appendContentParagraph(trimmed, options.includeOmmlEquations)
                        }
                    }
                }
                ExportRegionType.TABLE -> {
                    appendTableRegion(region, options)
                }
                ExportRegionType.EQUATION -> {
                    appendEquationParagraph(region.content, region.isDisplayEquation, options.includeOmmlEquations)
                }
                ExportRegionType.CHART -> {
                    val raw = region.content.trim()
                    if (raw.contains("<table", ignoreCase = true) ||
                        raw.contains("<tr", ignoreCase = true) ||
                        (raw.contains("|") && raw.contains("---"))
                    ) {
                        appendTableRegion(region, options)
                    } else {
                        region.caption?.trim()?.takeIf { it.isNotEmpty() }?.let { caption ->
                            appendCaptionParagraph(caption)
                        }
                        if (raw.isNotEmpty()) {
                            appendContentParagraph(raw, options.includeOmmlEquations)
                        }
                    }
                }
                ExportRegionType.SEAL -> {
                    val media = mediaByRegion[region.index]
                    if (media != null) {
                        appendDrawingParagraph(
                            rId = media.rId,
                            docPrId = drawingDocPrId++,
                            name = region.caption ?: "Seal ${region.index}",
                        )
                    }
                    val sealText = region.content.trim()
                    if (sealText.isNotEmpty()) {
                        appendSealCalloutParagraph(sealText)
                    } else if (media == null) {
                        val label = region.caption?.trim()?.takeIf { it.isNotEmpty() } ?: "Seal ${region.index}"
                        appendCaptionParagraph("[Seal: $label]")
                    }
                }
                ExportRegionType.FIGURE -> {
                    val media = mediaByRegion[region.index]
                    if (media != null) {
                        appendDrawingParagraph(
                            rId = media.rId,
                            docPrId = drawingDocPrId++,
                            name = region.caption ?: "Figure ${region.index}",
                        )
                        region.caption?.trim()?.takeIf { it.isNotEmpty() }?.let { caption ->
                            appendCaptionParagraph(caption)
                        }
                    } else if (!options.embedCroppedFigures) {
                        region.caption?.trim()?.takeIf { it.isNotEmpty() }?.let { caption ->
                            appendCaptionParagraph("[Figure omitted: $caption]")
                        }
                    } else {
                        val label = region.caption?.trim()?.takeIf { it.isNotEmpty() } ?: "Figure ${region.index}"
                        appendCaptionParagraph("[Figure: $label]")
                    }
                }
            }
        }

        // Standard Letter section properties (8.5 x 11 in, 1 in margins).
        append("<w:sectPr>")
        append("<w:pgSz w:w=\"12240\" w:h=\"15840\"/>")
        append("<w:pgMar w:top=\"1440\" w:right=\"1440\" w:bottom=\"1440\" w:left=\"1440\" w:header=\"720\" w:footer=\"720\" w:gutter=\"0\"/>")
        append("</w:sectPr>")
        append("</w:body></w:document>")
    }

    private fun StringBuilder.appendHeadingParagraph(text: String, level: Int, includeOmml: Boolean) {
        val styleId = "Heading${level.coerceIn(1, 3)}"
        append("<w:p><w:pPr><w:pStyle w:val=\"$styleId\"/></w:pPr>")
        appendInlineSegments(parseMarkdownInlineSegments(text), includeOmml)
        append("</w:p>")
    }

    private fun StringBuilder.appendContentParagraph(text: String, includeOmml: Boolean) {
        append("<w:p>")
        appendInlineSegments(parseMarkdownInlineSegments(text), includeOmml)
        append("</w:p>")
    }

    private fun StringBuilder.appendCaptionParagraph(text: String) {
        append("<w:p><w:pPr><w:pStyle w:val=\"Caption\"/></w:pPr>")
        appendTextRun(text, bold = false, italic = true)
        append("</w:p>")
    }

    private fun StringBuilder.appendSealCalloutParagraph(text: String) {
        append("<w:p><w:pPr>")
        append("<w:pBdr><w:left w:val=\"single\" w:sz=\"12\" w:space=\"8\" w:color=\"1A5F7A\"/></w:pBdr>")
        append("<w:shd w:val=\"clear\" w:color=\"auto\" w:fill=\"EFECE6\"/>")
        append("<w:ind w:left=\"240\" w:right=\"240\"/>")
        append("<w:spacing w:before=\"80\" w:after=\"120\"/>")
        append("</w:pPr>")
        appendTextRun("Seal: ", bold = true, italic = false)
        appendInlineSegments(parseMarkdownInlineSegments(text), includeOmml = false)
        append("</w:p>")
    }

    private fun StringBuilder.appendEquationParagraph(rawLatex: String, display: Boolean, includeOmml: Boolean) {
        append("<w:p>")
        if (includeOmml) {
            append(LatexToOmmlConverter.convert(rawLatex, display = display))
        } else {
            val normalized = MarkdownAssembler.normalizeLatexBlock(rawLatex, display = display)
            appendTextRun(normalized, bold = false, italic = false)
        }
        append("</w:p>")
    }

    private fun StringBuilder.appendInlineSegments(segments: List<InlineSegment>, includeOmml: Boolean) {
        for (segment in segments) {
            when (segment) {
                is InlineSegment.Text -> appendTextRun(segment.value, segment.bold, segment.italic)
                is InlineSegment.Math -> {
                    if (includeOmml) {
                        append(LatexToOmmlConverter.convert(segment.latex, display = segment.display))
                    } else {
                        val wrapped = if (segment.display) "\$\$${segment.latex}\$\$" else "\$${segment.latex}\$"
                        appendTextRun(wrapped, bold = false, italic = false)
                    }
                }
            }
        }
    }

    private fun StringBuilder.appendTextRun(text: String, bold: Boolean, italic: Boolean) {
        if (text.isEmpty()) return
        val lines = text.split('\n')
        append("<w:r>")
        if (bold || italic) {
            append("<w:rPr>")
            if (bold) append("<w:b/>")
            if (italic) append("<w:i/>")
            append("</w:rPr>")
        }
        for ((idx, line) in lines.withIndex()) {
            if (idx > 0) append("<w:br/>")
            if (line.isNotEmpty()) {
                val preserve = line.first().isWhitespace() || line.last().isWhitespace() || line.contains("  ")
                if (preserve) {
                    append("<w:t xml:space=\"preserve\">")
                } else {
                    append("<w:t>")
                }
                append(xmlEscape(line))
                append("</w:t>")
            }
        }
        append("</w:r>")
    }

    private fun StringBuilder.appendTableRegion(region: ExportRegion, options: ExportOptions) {
        region.caption?.trim()?.takeIf { it.isNotEmpty() }?.let { caption ->
            appendCaptionParagraph(caption)
        }

        val raw = region.content.trim()
        if (raw.isEmpty()) return

        val parsed = if (raw.contains("<table", ignoreCase = true) || raw.contains("<tr", ignoreCase = true)) {
            HtmlTableParser.parse(raw, preserveMergedSpans = options.preserveMergedSpans)
        } else {
            parsePipeTableFallback(raw)
        }

        if (parsed.rows.isEmpty() || parsed.columnCount == 0) {
            appendContentParagraph(raw, options.includeOmmlEquations)
            return
        }

        val colWidthDxa = PAGE_CONTENT_WIDTH_DXA / parsed.columnCount

        append("<w:tbl>")
        append("<w:tblPr>")
        append("<w:tblW w:w=\"$PAGE_CONTENT_WIDTH_DXA\" w:type=\"dxa\"/>")
        append("<w:tblLayout w:type=\"fixed\"/>")
        append("<w:tblBorders>")
        append("<w:top w:val=\"single\" w:sz=\"4\" w:space=\"0\" w:color=\"C9C7C4\"/>")
        append("<w:left w:val=\"single\" w:sz=\"4\" w:space=\"0\" w:color=\"C9C7C4\"/>")
        append("<w:bottom w:val=\"single\" w:sz=\"4\" w:space=\"0\" w:color=\"C9C7C4\"/>")
        append("<w:right w:val=\"single\" w:sz=\"4\" w:space=\"0\" w:color=\"C9C7C4\"/>")
        append("<w:insideH w:val=\"single\" w:sz=\"4\" w:space=\"0\" w:color=\"C9C7C4\"/>")
        append("<w:insideV w:val=\"single\" w:sz=\"4\" w:space=\"0\" w:color=\"C9C7C4\"/>")
        append("</w:tblBorders>")
        append("<w:tblCellMar>")
        append("<w:top w:w=\"80\" w:type=\"dxa\"/>")
        append("<w:left w:w=\"120\" w:type=\"dxa\"/>")
        append("<w:bottom w:w=\"80\" w:type=\"dxa\"/>")
        append("<w:right w:w=\"120\" w:type=\"dxa\"/>")
        append("</w:tblCellMar>")
        append("</w:tblPr>")

        append("<w:tblGrid>")
        repeat(parsed.columnCount) {
            append("<w:gridCol w:w=\"$colWidthDxa\"/>")
        }
        append("</w:tblGrid>")

        for (row in parsed.rows) {
            val isHeaderRow = row.isNotEmpty() && row.all { it.isHeader }
            append("<w:tr>")
            if (isHeaderRow) {
                append("<w:trPr><w:tblHeader/></w:trPr>")
            }
            for (cell in row) {
                val cellWidth = colWidthDxa * cell.gridSpan
                append("<w:tc>")
                append("<w:tcPr>")
                append("<w:tcW w:w=\"$cellWidth\" w:type=\"dxa\"/>")
                if (cell.gridSpan > 1) {
                    append("<w:gridSpan w:val=\"${cell.gridSpan}\"/>")
                }
                when (cell.vMerge) {
                    VMergeState.RESTART -> append("<w:vMerge w:val=\"restart\"/>")
                    VMergeState.CONTINUE -> append("<w:vMerge w:val=\"continue\"/>")
                    VMergeState.NONE -> Unit
                }
                if (cell.isHeader) {
                    append("<w:shd w:val=\"clear\" w:color=\"auto\" w:fill=\"F5F4F6\"/>")
                }
                append("<w:vAlign w:val=\"center\"/>")
                append("</w:tcPr>")

                if (cell.vMerge == VMergeState.CONTINUE) {
                    append("<w:p/>")
                } else {
                    append("<w:p><w:pPr><w:spacing w:before=\"0\" w:after=\"0\"/></w:pPr>")
                    if (cell.runs.isEmpty()) {
                        if (cell.text.isNotEmpty()) {
                            appendInlineSegments(
                                parseMarkdownInlineSegments(cell.text).map { seg ->
                                    if (seg is InlineSegment.Text && cell.isHeader) seg.copy(bold = true) else seg
                                },
                                options.includeOmmlEquations,
                            )
                        }
                    } else {
                        for (span in cell.runs) {
                            val effectiveBold = span.bold || cell.isHeader
                            if (span.text.contains('$') || span.text.contains("\\(")) {
                                val nested = parseMarkdownInlineSegments(span.text).map { seg ->
                                    if (seg is InlineSegment.Text) {
                                        seg.copy(bold = effectiveBold || seg.bold, italic = span.italic || seg.italic)
                                    } else {
                                        seg
                                    }
                                }
                                appendInlineSegments(nested, options.includeOmmlEquations)
                            } else {
                                appendTextRun(span.text, bold = effectiveBold, italic = span.italic)
                            }
                        }
                    }
                    append("</w:p>")
                }
                append("</w:tc>")
            }
            append("</w:tr>")
        }
        append("</w:tbl>")
    }

    private fun parsePipeTableFallback(raw: String): ParsedTable {
        val lines = raw.lines().map { it.trim() }.filter { it.startsWith("|") && it.endsWith("|") }
        if (lines.isEmpty()) return ParsedTable(emptyList(), 0)
        val dataLines = lines.filterNot { line ->
            line.trim('|').split('|').all { cell -> cell.trim().matches(Regex(":?-{2,}:?")) }
        }
        val rows = mutableListOf<List<ParsedTableCell>>()
        var maxCols = 0
        for ((rowIdx, line) in dataLines.withIndex()) {
            val parts = line.trim('|').split('|').map { it.trim() }
            if (parts.size > maxCols) maxCols = parts.size
            val cells = parts.mapIndexed { colIdx, text ->
                ParsedTableCell(
                    rowIndex = rowIdx,
                    colIndex = colIdx,
                    text = text,
                    runs = emptyList(),
                    isHeader = rowIdx == 0,
                    gridSpan = 1,
                    vMerge = VMergeState.NONE,
                )
            }
            rows.add(cells)
        }
        return ParsedTable(rows, maxCols)
    }

    private fun StringBuilder.appendDrawingParagraph(rId: String, docPrId: Int, name: String) {
        val safeName = xmlEscape(name)
        append("<w:p><w:pPr><w:jc w:val=\"center\"/></w:pPr><w:r><w:drawing>")
        append("<wp:inline distT=\"0\" distB=\"0\" distL=\"0\" distR=\"0\">")
        append("<wp:extent cx=\"$DEFAULT_IMAGE_WIDTH_EMU\" cy=\"$DEFAULT_IMAGE_HEIGHT_EMU\"/>")
        append("<wp:docPr id=\"$docPrId\" name=\"$safeName\"/>")
        append("<wp:cNvGraphicFramePr><a:graphicFrameLocks noChangeAspect=\"1\"/></wp:cNvGraphicFramePr>")
        append("<a:graphic><a:graphicData uri=\"http://schemas.openxmlformats.org/drawingml/2006/picture\">")
        append("<pic:pic>")
        append("<pic:nvPicPr><pic:cNvPr id=\"$docPrId\" name=\"$safeName\"/><pic:cNvPicPr/></pic:nvPicPr>")
        append("<pic:blipFill><a:blip r:embed=\"$rId\"/><a:stretch><a:fillRect/></a:stretch></pic:blipFill>")
        append("<pic:spPr>")
        append("<a:xfrm><a:off x=\"0\" y=\"0\"/><a:ext cx=\"$DEFAULT_IMAGE_WIDTH_EMU\" cy=\"$DEFAULT_IMAGE_HEIGHT_EMU\"/></a:xfrm>")
        append("<a:prstGeom prst=\"rect\"><a:avLst/></a:prstGeom>")
        append("</pic:spPr>")
        append("</pic:pic>")
        append("</a:graphicData></a:graphic>")
        append("</wp:inline>")
        append("</w:drawing></w:r></w:p>")
    }
}
