package com.folioscan.imaging

import com.folioscan.ocr.OcrRegionType
import com.folioscan.ocr.ProjectionProfileSegmenter
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class ProjectionProfileSegmenterTest {

    @Test
    fun segment_blankPageReturnsSingleFallbackRegion() {
        val w = 100
        val h = 140
        val blank = FloatArray(w * h) { 0.96f }
        val regions = ProjectionProfileSegmenter.segment(blank, w, h)
        assertEquals(1, regions.size)
        assertTrue(regions[0].rect.isValid)
    }

    @Test
    fun segment_splitsAcademicPageIntoHeadingTableAndEquation() {
        val w = 120
        val h = 200
        val gray = FloatArray(w * h) { 0.96f }

        // Block 1: Heading band near top (y: 12..24)
        fillStrokes(gray, w, xStart = 12, xEnd = 90, yStart = 12, yEnd = 24, stride = 4, luma = 0.15f)

        // Block 2: Ruled table with strong horizontal + vertical grid lines (y: 48..112)
        val tableRows = listOf(48, 68, 90, 112)
        val tableCols = listOf(12, 46, 78, 108)
        for (y in tableRows) {
            for (x in 12..108) {
                gray[y * w + x] = 0.10f
                gray[(y + 1) * w + x] = 0.10f
            }
        }
        for (x in tableCols) {
            for (y in 48..113) {
                gray[y * w + x] = 0.10f
                gray[y * w + x + 1] = 0.10f
            }
        }

        // Block 3: Centered sparse display equation (y: 148..164)
        fillStrokes(gray, w, xStart = 34, xEnd = 86, yStart = 148, yEnd = 164, stride = 6, luma = 0.18f)

        val regions = ProjectionProfileSegmenter.segment(gray, w, h)
        assertEquals("Expected 3 distinct academic blocks", 3, regions.size)

        assertEquals(OcrRegionType.HEADING, regions[0].type)
        assertEquals(OcrRegionType.TABLE, regions[1].type)
        assertEquals(OcrRegionType.EQUATION, regions[2].type)

        // Verify strict top-to-bottom reading order and valid normalized coordinates.
        for (i in regions.indices) {
            val r = regions[i].rect
            assertTrue("Region $i rect should be valid", r.isValid)
            assertTrue(r.left >= 0f && r.right <= 1f)
            assertTrue(r.top >= 0f && r.bottom <= 1f)
            if (i > 0) {
                assertTrue(
                    "Regions should be ordered top-to-bottom",
                    regions[i].rect.top >= regions[i - 1].rect.top,
                )
            }
        }
    }

    @Test
    fun horizontalAndVerticalProjections_measureInkDensityAccurately() {
        val w = 10
        val h = 10
        val gray = FloatArray(w * h) { 1.0f }
        // Fill row 3 completely with ink.
        for (x in 0 until w) {
            gray[3 * w + x] = 0.1f
        }
        val hProj = ProjectionProfileSegmenter.horizontalProjection(gray, w, h)
        assertEquals(1.0f, hProj[3], 1e-4f)
        assertEquals(0.0f, hProj[0], 1e-4f)

        val vProj = ProjectionProfileSegmenter.verticalProjection(gray, w, h, yStart = 2, yEnd = 5)
        assertEquals(1f / 3f, vProj[5], 1e-4f)
    }

    private fun fillStrokes(
        gray: FloatArray,
        width: Int,
        xStart: Int,
        xEnd: Int,
        yStart: Int,
        yEnd: Int,
        stride: Int,
        luma: Float,
    ) {
        var y = yStart
        while (y < yEnd) {
            for (x in xStart until xEnd step 2) {
                gray[y * width + x] = luma
            }
            y += stride
        }
    }
}
