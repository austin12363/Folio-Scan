package com.folioscan.ocr

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class SlaNetTableDecoderTest {

    @Test
    fun decodeToHtml_buildsTableAndPlacesOcrTextInMatchingCells() {
        // 0=sos, 1..dict.size=tags, dict.size+1=eos
        val tableDict = listOf("<tbody>", "</tbody>", "<tr>", "</tr>", "<td></td>")
        val vocab = tableDict.size + 2 // 7
        val eos = tableDict.size + 1

        // <tbody><tr><td></td><td></td></tr></tbody><eos>
        val tokenIds = intArrayOf(1, 3, 5, 5, 4, 2, eos)
        val tSteps = tokenIds.size
        val logits = FloatArray(tSteps * vocab) { -5f }
        for ((t, id) in tokenIds.withIndex()) {
            logits[t * vocab + id] = 5f
        }

        // Quads in 488x488 canvas space: left cell [0..244], right cell [244..488]
        val quads = FloatArray(tSteps * 8)
        // Step 2: left cell
        setQuad(quads, step = 2, x0 = 0f, y0 = 0f, x1 = 244f, y1 = 100f)
        // Step 3: right cell
        setQuad(quads, step = 3, x0 = 244f, y0 = 0f, x1 = 488f, y1 = 100f)

        val ocrTokens = listOf(
            TableOcrToken("Cu-101", NormalizedRect(0.05f, 0.2f, 0.40f, 0.6f)),
            TableOcrToken("398.4 & <ok>", NormalizedRect(0.55f, 0.2f, 0.90f, 0.6f)),
        )

        val html = SlaNetTableDecoder.decodeToHtml(
            structureLogits = logits,
            cellQuads = quads,
            timeSteps = tSteps,
            vocabSize = vocab,
            tableDict = tableDict,
            contentWidth = 488f,
            contentHeight = 100f,
            ocrTokens = ocrTokens,
        )

        assertTrue("Should wrap in <table>", html.startsWith("<table>") && html.endsWith("</table>"))
        assertTrue("Left cell text missing: $html", html.contains("<td>Cu-101</td>"))
        assertTrue("Right cell text should be HTML-escaped: $html", html.contains("<td>398.4 &amp; &lt;ok&gt;</td>"))
    }

    @Test
    fun docLayoutPostProcessor_mapsLabelsAndSortsReadingOrder() {
        val labels = listOf("paragraph_title", "text", "table")
        val rows = arrayOf(
            floatArrayOf(2f, 0.91f, 50f, 400f, 750f, 700f), // table below
            floatArrayOf(0f, 0.96f, 50f, 40f, 600f, 110f),  // heading top
            floatArrayOf(1f, 0.20f, 50f, 150f, 400f, 220f), // low score -> dropped
        )
        val parsed = DocLayoutPostProcessor.parseBoxes(rows, origWidth = 800, origHeight = 1000, labels = labels)
        assertEquals(2, parsed.size)
        assertEquals(OcrRegionType.HEADING, parsed[0].type)
        assertEquals(OcrRegionType.TABLE, parsed[1].type)
        assertEquals("01", parsed[0].code)
        assertEquals("02", parsed[1].code)
    }

    private fun setQuad(arr: FloatArray, step: Int, x0: Float, y0: Float, x1: Float, y1: Float) {
        val b = step * 8
        arr[b] = x0; arr[b + 1] = y0
        arr[b + 2] = x1; arr[b + 3] = y0
        arr[b + 4] = x1; arr[b + 5] = y1
        arr[b + 6] = x0; arr[b + 7] = y1
    }
}
