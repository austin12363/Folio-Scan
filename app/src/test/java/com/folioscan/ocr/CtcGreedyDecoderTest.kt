package com.folioscan.ocr

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class CtcGreedyDecoderTest {

    @Test
    fun decode_collapsesDuplicatesDropsBlankAndMapsSpace() {
        // dict = ["H", "i", "!"], blank = 0, space = 4
        val dict = listOf("H", "i", "!")
        val vocab = dict.size + 2 // 5
        // Sequence: blank(0), H(1), H(1), blank(0), i(2), space(4), !(3), !(3)
        val ids = intArrayOf(0, 1, 1, 0, 2, 4, 3, 3)
        val logits = FloatArray(ids.size * vocab) { -5f }
        for ((t, id) in ids.withIndex()) {
            logits[t * vocab + id] = 5f
        }

        val decoded = CtcGreedyDecoder.decode(logits, ids.size, vocab, dict)
        assertEquals("Hi !", decoded.text)
        assertTrue("Confidence should be high for sharp logits", decoded.confidence > 0.95f)
    }

    @Test
    fun shouldRotate180_respectsThresholdForProbsAndLogits() {
        assertTrue(CtcGreedyDecoder.shouldRotate180(floatArrayOf(0.10f, 0.90f)))
        assertFalse(CtcGreedyDecoder.shouldRotate180(floatArrayOf(0.25f, 0.75f)))
        assertTrue(CtcGreedyDecoder.shouldRotate180(floatArrayOf(-2.0f, 2.0f)))
        assertFalse(CtcGreedyDecoder.shouldRotate180(floatArrayOf(2.0f, -2.0f)))
    }
}
