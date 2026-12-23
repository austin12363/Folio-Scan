package com.folioscan.ocr

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class PaddleVlPostProcessorTest {

    @Test
    fun otslToHtml_convertsColspanAndRowspanAccurately() {
        val otsl = "<fcel>Sample<fcel>Conductivity<lcel><nl>" +
            "<ucel><fcel>Trial A<fcel>Trial B<nl>" +
            "<fcel>Cu-101<fcel>398.4<fcel>401.2<nl>"

        val html = OtslToHtmlConverter.convert(otsl)
        assertTrue("Expected <table> wrapper: $html", html.startsWith("<table>") && html.endsWith("</table>"))
        assertTrue("Expected rowspan=2 on Sample: $html", html.contains("rowspan=\"2\">Sample</th>") || html.contains("rowspan=\"2\">Sample</td>"))
        assertTrue("Expected colspan=2 on Conductivity: $html", html.contains("colspan=\"2\">Conductivity</th>"))
        assertTrue("Expected Cu-101 cell: $html", html.contains("<td>Cu-101</td>"))
    }

    @Test
    fun otslToHtml_passesThroughExistingHtmlTable() {
        val html = "<table><tr><td>OK</td></tr></table>"
        assertEquals(html, OtslToHtmlConverter.convert(html))
    }

    @Test
    fun spottingOutputParser_extractsQuadsAndPlainText() {
        val raw = "<|LOC_100|><|LOC_200|><|LOC_400|><|LOC_200|><|LOC_400|><|LOC_260|><|LOC_100|><|LOC_260|>Hello World"
        val parsed = SpottingOutputParser.parse(raw)
        assertEquals(1, parsed.items.size)
        assertEquals("Hello World", parsed.items[0].text)
        assertEquals(0.10f, parsed.items[0].quad.topLeft.x, 1e-3f)
        assertEquals(0.20f, parsed.items[0].quad.topLeft.y, 1e-3f)
        assertEquals("Hello World", parsed.plainText)
    }

    @Test
    fun chartOutputFormatter_convertsCsvToMarkdownTable() {
        val csv = "Year,Revenue,Growth\n2024,10.2,12%\n2025,13.8,35%"
        val md = ChartOutputFormatter.format(csv)
        assertTrue(md.contains("| Year | Revenue | Growth |"))
        assertTrue(md.contains("| --- | --- | --- |"))
        assertTrue(md.contains("| 2025 | 13.8 | 35% |"))
    }

    @Test
    fun formulaFormatter_normalizesDisplayDelimiters() {
        assertEquals("\$\$E=mc^2\$\$", FormulaFormatter.format("\\[ E=mc^2 \\]", isDisplay = true))
        assertEquals("\$x_i\$", FormulaFormatter.format("\$\$x_i\$\$", isDisplay = false))
    }

    @Test
    fun multiPageReconstructor_mergesSplitTablesAndHyphenatedParagraphs() {
        val rect = NormalizedRect(0.1f, 0.1f, 0.9f, 0.5f)
        val p0 = listOf(
            ExtractedRegion(
                index = 0, code = "01", label = "Table", type = OcrRegionType.TABLE, rect = rect,
                rawText = "<table><tr><th>Item</th><th>Val</th></tr><tr><td>A</td><td>1</td></tr></table>",
                confidence = 0.95f, verified = true, pageIndex = 0,
            ),
            ExtractedRegion(
                index = 1, code = "02", label = "Text", type = OcrRegionType.TEXT, rect = rect,
                rawText = "The thermal conduc-",
                confidence = 0.95f, verified = true, pageIndex = 0,
            ),
        )
        val p1 = listOf(
            ExtractedRegion(
                index = 0, code = "01", label = "Text", type = OcrRegionType.TEXT, rect = rect,
                rawText = "tivity remained constant.",
                confidence = 0.95f, verified = true, pageIndex = 1,
            ),
        )
        val merged = MultiPageReconstructor.reconstruct(listOf(p0, p1))
        assertEquals(2, merged.size)
        assertEquals("The thermal conductivity remained constant.", merged[1].rawText)

        // Separate table-merge check dropping repeated header row.
        val t0 = listOf(p0[0])
        val t1 = listOf(
            p0[0].copy(
                rawText = "<table><tr><th>Item</th><th>Val</th></tr><tr><td>B</td><td>2</td></tr></table>",
                pageIndex = 1,
            ),
        )
        val mergedTables = MultiPageReconstructor.reconstruct(listOf(t0, t1))
        assertEquals(1, mergedTables.size)
        assertTrue(mergedTables[0].rawText.contains("<td>A</td>"))
        assertTrue(mergedTables[0].rawText.contains("<td>B</td>"))
        assertEquals(1, Regex("<th>Item</th>").findAll(mergedTables[0].rawText).count())
    }
}
