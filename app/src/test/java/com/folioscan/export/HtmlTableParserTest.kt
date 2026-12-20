package com.folioscan.export

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class HtmlTableParserTest {

    private val thermoSampleTable = """
        <table>
          <thead>
            <tr>
              <th rowspan="2">Sample</th>
              <th colspan="2">Conductivity (W/m&middot;K)</th>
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
            <tr>
              <td><strong>Al-6061</strong></td>
              <td>167.0</td>
              <td>165.8</td>
              <td><b><i>Verified</i></b></td>
            </tr>
          </tbody>
        </table>
    """.trimIndent()

    @Test
    fun parsesThermoTableWithExactGridSpanAndVMerge() {
        val parsed = HtmlTableParser.parse(thermoSampleTable, preserveMergedSpans = true)
        assertEquals(4, parsed.columnCount)
        assertEquals(4, parsed.rows.size)

        // Row 0: Sample (rowspan=2), Conductivity (colspan=2), Status (rowspan=2)
        val row0 = parsed.rows[0]
        assertEquals(3, row0.size)
        assertEquals(4, row0.sumOf { it.gridSpan })
        assertEquals("Sample", row0[0].text)
        assertEquals(VMergeState.RESTART, row0[0].vMerge)
        assertEquals(1, row0[0].gridSpan)
        assertTrue(row0[0].isHeader)

        assertEquals("Conductivity (W/m·K)", row0[1].text)
        assertEquals(2, row0[1].gridSpan)
        assertEquals(VMergeState.NONE, row0[1].vMerge)

        assertEquals("Status", row0[2].text)
        assertEquals(VMergeState.RESTART, row0[2].vMerge)
        assertEquals(1, row0[2].gridSpan)

        // Row 1: continue, Trial A, Trial B, continue
        val row1 = parsed.rows[1]
        assertEquals(4, row1.size)
        assertEquals(VMergeState.CONTINUE, row1[0].vMerge)
        assertEquals("Trial A", row1[1].text)
        assertEquals("Trial B", row1[2].text)
        assertEquals(VMergeState.CONTINUE, row1[3].vMerge)

        // Row 2: <b>Cu-101</b>, ..., <i>Pass</i>
        val row2 = parsed.rows[2]
        assertEquals(4, row2.size)
        assertFalse(row2[0].isHeader)
        assertTrue(row2[0].runs.single().bold)
        assertFalse(row2[0].runs.single().italic)
        assertEquals("Cu-101", row2[0].text)
        assertTrue(row2[3].runs.single().italic)
        assertFalse(row2[3].runs.single().bold)

        // Row 3: <strong>Al-6061</strong>, ..., <b><i>Verified</i></b>
        val row3 = parsed.rows[3]
        assertTrue(row3[0].runs.single().bold)
        assertTrue(row3[3].runs.single().bold)
        assertTrue(row3[3].runs.single().italic)
        assertEquals("Verified", row3[3].text)
    }

    @Test
    fun combinedColspanAndRowspanPropagatesGridSpanToContinuationRow() {
        val html = """
            <table>
              <tr><th colspan="2" rowspan="2">Block</th><th>C</th></tr>
              <tr><td>3</td></tr>
            </table>
        """.trimIndent()
        val parsed = HtmlTableParser.parse(html, preserveMergedSpans = true)
        assertEquals(3, parsed.columnCount)
        assertEquals(2, parsed.rows[0][0].gridSpan)
        assertEquals(VMergeState.RESTART, parsed.rows[0][0].vMerge)

        assertEquals(2, parsed.rows[1][0].gridSpan)
        assertEquals(VMergeState.CONTINUE, parsed.rows[1][0].vMerge)
        assertEquals("3", parsed.rows[1][1].text)
        assertEquals(3, parsed.rows[1].sumOf { it.gridSpan })
    }

    @Test
    fun flattenModeRemovesSpansWhileKeepingAlignedGrid() {
        val parsed = HtmlTableParser.parse(thermoSampleTable, preserveMergedSpans = false)
        assertEquals(4, parsed.columnCount)
        for (row in parsed.rows) {
            assertEquals(4, row.size)
            for (cell in row) {
                assertEquals(1, cell.gridSpan)
                assertEquals(VMergeState.NONE, cell.vMerge)
            }
        }
        assertEquals("Conductivity (W/m·K)", parsed.rows[0][1].text)
        assertEquals("", parsed.rows[0][2].text)
    }

    @Test
    fun decodesEntitiesAndHandlesEmptyTableGracefully() {
        val html = """<table><tr><td>&lt;a &amp; b&gt;&nbsp;&#x03C0;</td></tr></table>"""
        val parsed = HtmlTableParser.parse(html)
        assertEquals("<a & b> π", parsed.rows[0][0].text)

        val empty = HtmlTableParser.parse("<p>Not a table</p>")
        assertEquals(0, empty.columnCount)
        assertTrue(empty.rows.isEmpty())
    }
}
