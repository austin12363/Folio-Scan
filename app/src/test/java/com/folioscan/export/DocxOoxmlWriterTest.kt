package com.folioscan.export

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.w3c.dom.Document
import org.w3c.dom.Element
import java.io.ByteArrayInputStream
import java.util.zip.ZipInputStream
import javax.xml.parsers.DocumentBuilderFactory

class DocxOoxmlWriterTest {

    private val samplePngBytes = byteArrayOf(
        0x89.toByte(), 0x50, 0x4E, 0x47, 0x0D, 0x0A, 0x1A, 0x0A,
        0x00, 0x00, 0x00, 0x0D, 0x49, 0x48, 0x44, 0x52,
    )

    private fun sampleDocument(): ExportDocument = ExportDocument(
        id = "thermo-01",
        title = "Thermal Conductivity Results",
        plateLabel = "PL. 01",
        pageCount = 4,
        modelToken = "PADDLE-VL-1.6",
        regions = listOf(
            ExportRegion(
                index = 0,
                type = ExportRegionType.PARAGRAPH,
                content = "Journal of Applied Physics · Preprint",
                isHeaderOrFooter = true,
            ),
            ExportRegion(
                index = 1,
                type = ExportRegionType.HEADING,
                headingLevel = 1,
                content = "# 1. Thermal Conductivity Results",
            ),
            ExportRegion(
                index = 2,
                type = ExportRegionType.HEADING,
                headingLevel = 2,
                content = "1.1 Experimental Observations",
            ),
            ExportRegion(
                index = 3,
                type = ExportRegionType.PARAGRAPH,
                content = "The **measured flux** showed *near-linear* decay, confirming ***strong correlation*** (\$R^2 = 0.994\$).",
            ),
            ExportRegion(
                index = 4,
                type = ExportRegionType.TABLE,
                caption = "**Table 1.** Comparative heat-transfer trial summary.",
                content = """
                    <table>
                      <thead>
                        <tr>
                          <th rowspan="2">Sample</th>
                          <th colspan="2">Conductivity (W/m·K)</th>
                          <th rowspan="2">Status</th>
                        </tr>
                        <tr>
                          <th>Trial A</th>
                          <th>Trial B</th>
                        </tr>
                      </thead>
                      <tbody>
                        <tr>
                          <td><b>Cu-101</b></td>
                          <td>398.4</td>
                          <td>401.2</td>
                          <td><i>Pass</i></td>
                        </tr>
                      </tbody>
                    </table>
                """.trimIndent(),
            ),
            ExportRegion(
                index = 5,
                type = ExportRegionType.EQUATION,
                isDisplayEquation = true,
                content = "\$\$I = \\int_{-\\infty}^{\\infty} e^{-x^2}\\,dx = \\sqrt{\\pi}\$\$",
            ),
            ExportRegion(
                index = 6,
                type = ExportRegionType.EQUATION,
                isDisplayEquation = true,
                content = """\frac{\partial u}{\partial t} = \alpha \nabla^2 u""",
            ),
            ExportRegion(
                index = 7,
                type = ExportRegionType.FIGURE,
                content = "",
                caption = "Thermal gradient profile",
                imageBytes = samplePngBytes,
                imageMimeType = "image/png",
            ),
            ExportRegion(
                index = 8,
                type = ExportRegionType.PARAGRAPH,
                content = "Page 1 of 4",
            ),
        ),
    )

    private fun unzipEntries(bytes: ByteArray): Map<String, ByteArray> {
        val entries = linkedMapOf<String, ByteArray>()
        ZipInputStream(ByteArrayInputStream(bytes)).use { zis ->
            var entry = zis.nextEntry
            while (entry != null) {
                entries[entry.name] = zis.readBytes()
                zis.closeEntry()
                entry = zis.nextEntry
            }
        }
        return entries
    }

    private fun parseXml(bytes: ByteArray): Document {
        val factory = DocumentBuilderFactory.newInstance().apply {
            isNamespaceAware = true
        }
        return factory.newDocumentBuilder().parse(ByteArrayInputStream(bytes))
    }

    @Test
    fun generatesValidOoxmlPackageWithAllRequiredEntriesAndWellFormedXml() {
        val bytes = DocxOoxmlWriter.writeToBytes(sampleDocument(), ExportOptions(format = ExportFormat.DOCX))
        val entries = unzipEntries(bytes)

        val requiredEntries = listOf(
            "[Content_Types].xml",
            "_rels/.rels",
            "word/_rels/document.xml.rels",
            "word/styles.xml",
            "word/document.xml",
            "word/media/image1.png",
        )
        for (entryName in requiredEntries) {
            assertTrue("Missing ZIP entry: $entryName", entries.containsKey(entryName))
        }

        // Every XML entry must be well-formed and namespace-valid.
        for ((name, data) in entries) {
            if (name.endsWith(".xml") || name.endsWith(".rels")) {
                parseXml(data)
            }
        }

        val docXmlBytes = entries.getValue("word/document.xml")
        val docXml = String(docXmlBytes, Charsets.UTF_8)
        val xmlDoc = parseXml(docXmlBytes)

        // Headings 1 & 2
        val styles = xmlDoc.getElementsByTagName("w:pStyle")
        val styleValues = (0 until styles.length).map { (styles.item(it) as Element).getAttribute("w:val") }
        assertTrue(styleValues.contains("Heading1"))
        assertTrue(styleValues.contains("Heading2"))

        // Inline bold and italic runs
        assertTrue("Expected <w:b/> runs", xmlDoc.getElementsByTagName("w:b").length > 0)
        assertTrue("Expected <w:i/> runs", xmlDoc.getElementsByTagName("w:i").length > 0)

        // Table gridSpan and vMerge attributes
        val gridSpans = xmlDoc.getElementsByTagName("w:gridSpan")
        assertTrue("Expected <w:gridSpan>", gridSpans.length >= 1)
        assertEquals("2", (gridSpans.item(0) as Element).getAttribute("w:val"))

        val vMerges = xmlDoc.getElementsByTagName("w:vMerge")
        val vMergeVals = (0 until vMerges.length).map { (vMerges.item(it) as Element).getAttribute("w:val") }
        assertTrue("Expected vMerge restart", vMergeVals.contains("restart"))
        assertTrue("Expected vMerge continue", vMergeVals.contains("continue"))

        // Native OMML inline + display equations
        assertTrue("Expected <m:oMathPara>", xmlDoc.getElementsByTagName("m:oMathPara").length >= 2)
        assertTrue("Expected inline+display <m:oMath>", xmlDoc.getElementsByTagName("m:oMath").length >= 3)
        assertTrue("Expected <m:nary>", xmlDoc.getElementsByTagName("m:nary").length >= 1)
        assertTrue("Expected <m:rad>", xmlDoc.getElementsByTagName("m:rad").length >= 1)
        assertTrue("Expected <m:f>", xmlDoc.getElementsByTagName("m:f").length >= 1)

        // Embedded figure drawing & relationship
        assertTrue(xmlDoc.getElementsByTagName("w:drawing").length == 1)
        val relsText = String(entries.getValue("word/_rels/document.xml.rels"), Charsets.UTF_8)
        assertTrue(relsText.contains("media/image1.png"))
        val contentTypesText = String(entries.getValue("[Content_Types].xml"), Charsets.UTF_8)
        assertTrue(contentTypesText.contains("""Extension="png""""))
        assertTrue(docXml.contains("measured flux"))
    }

    @Test
    fun respectsStripHeadersAndDisableOmmlAndFiguresOptions() {
        val options = ExportOptions(
            format = ExportFormat.DOCX,
            includeOmmlEquations = false,
            preserveMergedSpans = false,
            embedCroppedFigures = false,
            stripHeadersFooters = true,
        )
        val entries = unzipEntries(DocxOoxmlWriter.writeToBytes(sampleDocument(), options))
        assertFalse("Should not embed image when disabled", entries.containsKey("word/media/image1.png"))

        val xmlDoc = parseXml(entries.getValue("word/document.xml"))
        assertEquals(0, xmlDoc.getElementsByTagName("m:oMathPara").length)
        assertEquals(0, xmlDoc.getElementsByTagName("m:oMath").length)
        assertEquals(0, xmlDoc.getElementsByTagName("w:gridSpan").length)
        assertEquals(0, xmlDoc.getElementsByTagName("w:vMerge").length)

        val fullText = xmlDoc.documentElement.textContent
        assertFalse("Explicit header should be stripped", fullText.contains("Journal of Applied Physics"))
        assertFalse("Standalone page number footer should be stripped", fullText.contains("Page 1 of 4"))
        assertTrue("LaTeX text fallback should remain", fullText.contains("\\int_{-\\infty}^{\\infty}"))
    }

    @Test
    fun markdownAssemblerPreservesEmphasisTableLatexAndStripping() {
        val md = MarkdownAssembler.assemble(
            sampleDocument(),
            ExportOptions(
                format = ExportFormat.MD,
                preserveMergedSpans = true,
                embedCroppedFigures = true,
                stripHeadersFooters = true,
            ),
        )
        assertFalse(md.contains("Journal of Applied Physics"))
        assertFalse(md.contains("Page 1 of 4"))
        assertTrue(md.contains("**measured flux**"))
        assertTrue(md.contains("*near-linear*"))
        assertTrue(md.contains("***strong correlation***"))
        assertTrue(md.contains("""rowspan="2""""))
        assertTrue(md.contains("""colspan="2""""))
        assertTrue(md.contains("\$R^2 = 0.994\$"))
        assertTrue(md.contains("\$\$I = \\int_{-\\infty}^{\\infty} e^{-x^2}\\,dx = \\sqrt{\\pi}\$\$"))
        assertTrue(md.contains("![Thermal gradient profile](figures/figure_07.png)"))

        val unmergedMd = MarkdownAssembler.assemble(
            sampleDocument(),
            ExportOptions(
                format = ExportFormat.MD,
                preserveMergedSpans = false,
                embedCroppedFigures = false,
                stripHeadersFooters = true,
            ),
        )
        assertFalse(unmergedMd.contains("<table"))
        assertTrue(unmergedMd.contains("| Sample |"))
        assertTrue(unmergedMd.contains("| --- |"))
        assertTrue(unmergedMd.contains("*[Figure omitted: Thermal gradient profile]*"))
    }
}
