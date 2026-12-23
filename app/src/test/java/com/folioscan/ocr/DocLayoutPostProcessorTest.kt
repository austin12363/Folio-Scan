package com.folioscan.ocr

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

class DocLayoutPostProcessorTest {

    @Test
    fun parseDocLayoutV4_normalizesQuadsAppliesNmsAndFollowsD2RoOrder() {
        val nQueries = 4
        val relLogits = FloatArray(nQueries * nQueries)
        val roorLogits = FloatArray(nQueries * nQueries)

        // Enforce D²RO order: qi=2 (Title) -> qi=0 (Table) -> qi=1 (Chart) -> qi=3 (Seal).
        roorLogits[2 * nQueries + 0] = 4.0f
        roorLogits[0 * nQueries + 1] = 4.0f
        roorLogits[1 * nQueries + 3] = 4.0f
        relLogits[2 * nQueries + 0] = 2.0f
        relLogits[0 * nQueries + 1] = 2.0f
        relLogits[1 * nQueries + 3] = 2.0f

        // 5 rows (last row duplicates row 2 with lower score and different class -> NMS collapses it).
        val rows = floatArrayOf(
            // row 0 (qi=0): table (class 21)
            21f, 0.94f, 40f, 300f, 660f, 300f, 660f, 520f, 40f, 520f,
            // row 1 (qi=1): chart (class 3)
            3f, 0.91f, 40f, 550f, 660f, 550f, 660f, 760f, 40f, 760f,
            // row 2 (qi=2): doc_title (class 6)
            6f, 0.97f, 60f, 40f, 640f, 40f, 640f, 120f, 60f, 120f,
            // row 3 (qi=3): seal (class 20)
            20f, 0.88f, 480f, 800f, 640f, 800f, 640f, 920f, 480f, 920f,
            // row 4: duplicate header overlapping row 2 (IoU > 0.92) -> suppressed by NMS
            12f, 0.72f, 60f, 40f, 640f, 40f, 640f, 120f, 60f, 120f,
        )
        val qi = longArrayOf(0L, 1L, 2L, 3L, 2L)

        val regions = DocLayoutPostProcessor.parseDocLayoutV4(
            rowsFlat = rows,
            rowCount = 5,
            queryIndices = qi,
            relLogits = relLogits,
            roorLogits = roorLogits,
            nQueries = nQueries,
            origWidth = 700,
            origHeight = 1000,
            labels = DocLayoutPostProcessor.DEFAULT_V4_LABELS,
        )

        assertEquals(4, regions.size)
        assertEquals(OcrRegionType.HEADING, regions[0].type)
        assertEquals(OcrRegionType.TABLE, regions[1].type)
        assertEquals(OcrRegionType.CHART, regions[2].type)
        assertEquals(OcrRegionType.SEAL, regions[3].type)
        assertNotNull(regions[0].quad)
        assertTrue(regions[0].rect.left in 0f..1f && regions[0].rect.bottom in 0f..1f)
    }

    @Test
    fun computeReadingOrder_breaksCyclesByDroppingWeakestEdge() {
        val qi = intArrayOf(0, 1, 2)
        val rel = FloatArray(9)
        val roor = FloatArray(9)
        // Strong path 0 -> 1 -> 2, weak back-edge 2 -> 0 creating a cycle.
        roor[0 * 3 + 1] = 5.0f
        roor[1 * 3 + 2] = 5.0f
        roor[2 * 3 + 0] = 0.5f
        val order = DocLayoutPostProcessor.computeReadingOrder(qi, rel, roor, 3)
        assertEquals(listOf(0, 1, 2), order)
    }

    @Test
    fun parseTensor_supportsLegacy6ColAnd11ColFormats() {
        val legacy6 = floatArrayOf(
            21f, 0.9f, 50f, 200f, 650f, 400f,
            6f, 0.95f, 50f, 30f, 650f, 100f,
        )
        val parsed6 = DocLayoutPostProcessor.parseTensor(
            flat = legacy6,
            shape = longArrayOf(2L, 6L),
            origWidth = 700,
            origHeight = 1000,
        )
        assertEquals(2, parsed6.size)
        assertEquals(OcrRegionType.HEADING, parsed6[0].type)
        assertEquals(OcrRegionType.TABLE, parsed6[1].type)

        val v4Eleven = floatArrayOf(
            21f, 0.9f, 50f, 200f, 650f, 200f, 650f, 400f, 50f, 400f, 2f,
            6f, 0.95f, 50f, 30f, 650f, 30f, 650f, 100f, 50f, 100f, 1f,
        )
        val parsed11 = DocLayoutPostProcessor.parseTensor(
            flat = v4Eleven,
            shape = longArrayOf(2L, 11L),
            origWidth = 700,
            origHeight = 1000,
        )
        assertEquals(2, parsed11.size)
        assertEquals(OcrRegionType.HEADING, parsed11[0].type)
        assertEquals(OcrRegionType.TABLE, parsed11[1].type)
    }
}
