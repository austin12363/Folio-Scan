package com.folioscan.export

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class JsonDocumentExporterTest {

    private fun sampleDoc(): ExportDocument = ExportDocument(
        id = "doc-v2-01",
        title = "Quarterly Report",
        pageCount = 2,
        modelToken = "PADDLE-VL-1.8",
        regions = listOf(
            ExportRegion(
                index = 0,
                pageIndex = 0,
                type = ExportRegionType.PARAGRAPH,
                content = "Running Header",
                isHeaderOrFooter = true,
            ),
            ExportRegion(
                index = 1,
                pageIndex = 0,
                type = ExportRegionType.HEADING,
                headingLevel = 1,
                content = "Annual Summary",
                bbox = listOf(0.05f, 0.04f, 0.90f, 0.10f),
                confidence = 0.98f,
                verified = true,
            ),
            ExportRegion(
                index = 2,
                pageIndex = 0,
                type = ExportRegionType.CHART,
                caption = "Revenue by Quarter",
                content = "| Q | USD |\n| --- | --- |\n| Q1 | 120 |\n| Q2 | 145 |",
                bbox = listOf(0.10f, 0.25f, 0.85f, 0.65f),
                confidence = 0.91f,
                verified = false,
            ),
            ExportRegion(
                index = 3,
                pageIndex = 1,
                type = ExportRegionType.SEAL,
                caption = "Official Stamp",
                content = "Verified Seal #42",
                confidence = 0.87f,
                verified = true,
            ),
        ),
    )

    @Test
    fun exportsPrettyPrintedStructuredJsonWithMetadataAndRegions() {
        val raw = JsonDocumentExporter.export(
            document = sampleDoc(),
            options = ExportOptions(format = ExportFormat.JSON, stripHeadersFooters = false),
            exportedAtEpochMs = 1_700_000_000_000L,
        )

        val root = Json.parseToJsonElement(raw).jsonObject
        assertEquals("doc-v2-01", root["id"]!!.jsonPrimitive.content)
        assertEquals("Quarterly Report", root["title"]!!.jsonPrimitive.content)
        assertEquals("PADDLE-VL-1.8", root["model"]!!.jsonPrimitive.content)
        assertEquals(2, root["pageCount"]!!.jsonPrimitive.content.toInt())
        assertEquals(1_700_000_000_000L, root["exportedAtEpochMs"]!!.jsonPrimitive.content.toLong())

        val regions = root["regions"]!!.jsonArray
        assertEquals(4, regions.size)

        val chart = regions[2].jsonObject
        assertEquals(0, chart["pageIndex"]!!.jsonPrimitive.content.toInt())
        assertEquals("CHART", chart["type"]!!.jsonPrimitive.content)
        assertEquals("Revenue by Quarter", chart["label"]!!.jsonPrimitive.content)
        assertEquals(4, chart["bbox"]!!.jsonArray.size)
        assertEquals("false", chart["verified"]!!.jsonPrimitive.content)

        val seal = regions[3].jsonObject
        assertEquals(1, seal["pageIndex"]!!.jsonPrimitive.content.toInt())
        assertEquals("SEAL", seal["type"]!!.jsonPrimitive.content)
        assertEquals("Verified Seal #42", seal["content"]!!.jsonPrimitive.content)
        assertTrue("Expected pretty-printed multi-line JSON", raw.contains("\n    \"regions\":"))
    }

    @Test
    fun respectsStripHeadersFootersOption() {
        val raw = JsonDocumentExporter.export(
            document = sampleDoc(),
            options = ExportOptions(format = ExportFormat.JSON, stripHeadersFooters = true),
            exportedAtEpochMs = 1_700_000_000_000L,
        )
        assertFalse(raw.contains("Running Header"))
        val regions = Json.parseToJsonElement(raw).jsonObject["regions"]!!.jsonArray
        assertEquals(3, regions.size)
    }

    @Test
    fun markdownAndDocxSupportChartAndSealRegions() {
        val doc = sampleDoc()
        val md = MarkdownAssembler.assemble(doc, ExportOptions(format = ExportFormat.MD, stripHeadersFooters = true))
        assertTrue(md.contains("Revenue by Quarter"))
        assertTrue(md.contains("| Q1 | 120 |"))
        assertTrue(md.contains("> **Seal:** Verified Seal #42"))

        val docxBytes = DocxOoxmlWriter.writeToBytes(
            doc,
            ExportOptions(format = ExportFormat.DOCX, stripHeadersFooters = true),
        )
        assertTrue(docxBytes.isNotEmpty())
        val zip = java.util.zip.ZipInputStream(java.io.ByteArrayInputStream(docxBytes))
        var docXml = ""
        var entry = zip.nextEntry
        while (entry != null) {
            if (entry.name == "word/document.xml") {
                docXml = String(zip.readBytes(), Charsets.UTF_8)
            }
            zip.closeEntry()
            entry = zip.nextEntry
        }
        assertTrue("Expected chart rendered as Word table", docXml.contains("<w:tbl>"))
        assertTrue("Expected chart data Q1", docXml.contains("Q1"))
        assertTrue("Expected Seal callout", docXml.contains("Seal:"))
        assertTrue("Expected seal content", docXml.contains("Verified Seal #42"))
    }
}
