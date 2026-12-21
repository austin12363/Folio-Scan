package com.folioscan.ocr

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class PaddleYamlParserTest {

    @Test
    fun parseCharacterDict_handlesQuotedEscapedAndBareEntries() {
        val yaml = """
            Global:
              model_name: PP-OCRv5_mobile_rec
            PostProcess:
              name: CTCLabelDecode
              character_dict:
              - '0'
              - ''''
              - ' '
              - " colspan=\"2\""
              - <td>
              - A
            NextSection:
              enabled: true
        """.trimIndent()

        val dict = PaddleYamlParser.parseCharacterDict(yaml)
        assertEquals(6, dict.size)
        assertEquals("0", dict[0])
        assertEquals("'", dict[1])
        assertEquals(" ", dict[2])
        assertEquals(" colspan=\"2\"", dict[3])
        assertEquals("<td>", dict[4])
        assertEquals("A", dict[5])
    }

    @Test
    fun parseLabelList_extractsDocLayoutLabelsAndStopsAtNextKey() {
        val yaml = """
            PostProcess:
              label_list:
              - paragraph_title
              - image
              - text
              - table
              - display_formula
              threshold: 0.5
        """.trimIndent()

        val labels = PaddleYamlParser.parseLabelList(yaml)
        assertEquals(
            listOf("paragraph_title", "image", "text", "table", "display_formula"),
            labels,
        )
    }

    @Test
    fun parseCharacterDict_returnsEmptyForBlankInput() {
        assertTrue(PaddleYamlParser.parseCharacterDict("").isEmpty())
    }
}
