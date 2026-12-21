package com.folioscan.ocr

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class DbNetPostProcessorTest {

    @Test
    fun extractBoxes_findsTwoLinesAndSortsReadingOrder() {
        val w = 100
        val h = 100
        val prob = FloatArray(w * h) { 0.05f }

        // Line 2 (lower on page) painted first to test sorting.
        fillRect(prob, w, x0 = 10, y0 = 60, x1 = 70, y1 = 72, value = 0.90f)
        // Line 1 (higher on page)
        fillRect(prob, w, x0 = 10, y0 = 16, x1 = 80, y1 = 28, value = 0.88f)
        // Tiny 2x2 dust speck — must be ignored by minSizePx = 3
        fillRect(prob, w, x0 = 90, y0 = 90, x1 = 91, y1 = 91, value = 0.95f)
        // Low-confidence smudge (mean 0.42 < 0.55) — must be ignored
        fillRect(prob, w, x0 = 10, y0 = 40, x1 = 40, y1 = 46, value = 0.42f)

        val boxes = DbNetPostProcessor.extractBoxes(prob, w, h)
        assertEquals("Expected exactly 2 valid text lines", 2, boxes.size)
        assertTrue("First box should be above second box", boxes[0].top < boxes[1].top)
        assertTrue("Boxes should be clamped to [0, 1]", boxes.all { it.left >= 0f && it.right <= 1f && it.top >= 0f && it.bottom <= 1f })
        // DBNet unclip expands slightly beyond original bounds [0.10..0.80]
        assertTrue("Unclip should expand box left", boxes[0].left < 0.10f)
        assertTrue("Unclip should expand box right", boxes[0].right > 0.80f)
    }

    @Test
    fun extractBoxes_sortsSameRowLeftToRight() {
        val boxes = listOf(
            NormalizedRect(0.55f, 0.20f, 0.85f, 0.28f),
            NormalizedRect(0.10f, 0.21f, 0.40f, 0.29f),
            NormalizedRect(0.10f, 0.05f, 0.50f, 0.12f),
        )
        val sorted = DbNetPostProcessor.sortReadingOrder(boxes)
        assertEquals(0.05f, sorted[0].top, 1e-4f)
        assertEquals(0.10f, sorted[1].left, 1e-4f)
        assertEquals(0.55f, sorted[2].left, 1e-4f)
    }

    @Test
    fun sortReadingOrder_readsThreeColumnPaperWithHeaderAndFooterInColumnOrder() {
        val header = NormalizedRect(0.08f, 0.03f, 0.92f, 0.09f)
        val footer = NormalizedRect(0.20f, 0.91f, 0.80f, 0.95f)

        val col1 = listOf(
            NormalizedRect(0.06f, 0.16f, 0.30f, 0.21f),
            NormalizedRect(0.06f, 0.26f, 0.30f, 0.31f),
            NormalizedRect(0.06f, 0.36f, 0.30f, 0.41f),
        )
        val col2 = listOf(
            NormalizedRect(0.37f, 0.16f, 0.61f, 0.21f),
            NormalizedRect(0.37f, 0.26f, 0.61f, 0.31f),
            NormalizedRect(0.37f, 0.36f, 0.61f, 0.41f),
        )
        val col3 = listOf(
            NormalizedRect(0.68f, 0.16f, 0.92f, 0.21f),
            NormalizedRect(0.68f, 0.26f, 0.92f, 0.31f),
            NormalizedRect(0.68f, 0.36f, 0.92f, 0.41f),
        )

        // Interleave deliberately to verify XY-Cut separates header -> col1 -> col2 -> col3 -> footer.
        val scrambled = listOf(
            col3[2], footer, col1[1], col2[0], header, col3[0], col1[2], col2[2], col1[0], col3[1], col2[1],
        )

        val sorted = DbNetPostProcessor.sortReadingOrder(scrambled)
        val expected = listOf(header) + col1 + col2 + col3 + listOf(footer)
        assertEquals(expected, sorted)
    }

    private fun fillRect(
        map: FloatArray,
        width: Int,
        x0: Int,
        y0: Int,
        x1: Int,
        y1: Int,
        value: Float,
    ) {
        for (y in y0..y1) {
            for (x in x0..x1) {
                map[y * width + x] = value
            }
        }
    }
}
