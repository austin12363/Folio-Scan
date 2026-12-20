package com.folioscan.imaging

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class QuadGeometryTest {

    @Test
    fun orderCorners_sortsScrambledPointsClockwise() {
        val scrambled = listOf(
            NormPoint(0.90f, 0.85f), // BR
            NormPoint(0.12f, 0.14f), // TL
            NormPoint(0.08f, 0.88f), // BL
            NormPoint(0.86f, 0.11f), // TR
        )

        val ordered = QuadGeometry.orderCorners(scrambled)

        assertEquals(0.12f, ordered.topLeft.x, 1e-4f)
        assertEquals(0.14f, ordered.topLeft.y, 1e-4f)
        assertEquals(0.86f, ordered.topRight.x, 1e-4f)
        assertEquals(0.11f, ordered.topRight.y, 1e-4f)
        assertEquals(0.90f, ordered.bottomRight.x, 1e-4f)
        assertEquals(0.85f, ordered.bottomRight.y, 1e-4f)
        assertEquals(0.08f, ordered.bottomLeft.x, 1e-4f)
        assertEquals(0.88f, ordered.bottomLeft.y, 1e-4f)
        assertTrue(ordered.isConvex())
        assertTrue(ordered.area() > 0.5f)
    }

    @Test
    fun isConvex_detectsBowtieSelfIntersection() {
        val bowtie = QuadPoints(
            topLeft = NormPoint(0.1f, 0.1f),
            topRight = NormPoint(0.9f, 0.9f),
            bottomRight = NormPoint(0.9f, 0.1f),
            bottomLeft = NormPoint(0.1f, 0.9f),
        )
        assertFalse(bowtie.isConvex())
    }

    @Test
    fun toPixelArray_scalesNormalizedCornersCorrectly() {
        val quad = QuadPoints.defaultInset(0.1f)
        val pts = quad.toPixelArray(width = 1000, height = 2000)
        assertEquals(8, pts.size)
        assertEquals(100f, pts[0], 1e-3f)
        assertEquals(200f, pts[1], 1e-3f)
        assertEquals(900f, pts[2], 1e-3f)
        assertEquals(200f, pts[3], 1e-3f)
        assertEquals(900f, pts[4], 1e-3f)
        assertEquals(1800f, pts[5], 1e-3f)
        assertEquals(100f, pts[6], 1e-3f)
        assertEquals(1800f, pts[7], 1e-3f)
    }

    @Test
    fun detectQuadFromLuminance_findsBrightPageOnDarkDesk() {
        val w = 120
        val h = 160
        val gray = FloatArray(w * h) { 0.12f } // dark desk background

        // Paint bright white rectangular page inside margins [18..102] x [22..138]
        for (y in 22 until 138) {
            for (x in 18 until 102) {
                gray[y * w + x] = 0.95f
            }
        }

        val quad = QuadGeometry.detectQuadFromLuminance(gray, w, h)
        assertTrue("Detected quad should be convex", quad.isConvex())
        assertEquals(18f / (w - 1), quad.topLeft.x, 0.05f)
        assertEquals(22f / (h - 1), quad.topLeft.y, 0.05f)
        assertEquals(102f / (w - 1), quad.bottomRight.x, 0.05f)
        assertEquals(138f / (h - 1), quad.bottomRight.y, 0.05f)
    }

    @Test
    fun detectQuadFromLuminance_fallsBackOnUniformScene() {
        val w = 64
        val h = 64
        val flat = FloatArray(w * h) { 0.5f }
        val quad = QuadGeometry.detectQuadFromLuminance(flat, w, h)
        assertEquals(QuadPoints.defaultInset(), quad)
    }

    @Test
    fun softGrayscaleFilter_preservesMidtoneStrokeGradations() {
        val w = 64
        val h = 64
        val argb = IntArray(w * h) { (0xFF shl 24) or (200 shl 16) or (200 shl 8) or 200 }
        // Place three distinct stroke intensities: regular anti-aliased edge, mid gray, bold ink.
        for (x in 10 until 54) {
            argb[20 * w + x] = (0xFF shl 24) or (140 shl 16) or (140 shl 8) or 140
            argb[30 * w + x] = (0xFF shl 24) or (80 shl 16) or (80 shl 8) or 80
            argb[40 * w + x] = (0xFF shl 24) or (20 shl 16) or (20 shl 8) or 20
        }

        val out = SoftGrayscaleFilter.apply(argb, w, h)
        val edge = out[20 * w + 25] and 0xFF
        val mid = out[30 * w + 25] and 0xFF
        val bold = out[40 * w + 25] and 0xFF
        val paper = out[5 * w + 25] and 0xFF

        assertTrue("Paper should remain lighter than light edge", paper > edge)
        assertTrue("Light edge should remain lighter than mid stroke (no binary crush)", edge > mid)
        assertTrue("Mid stroke should remain lighter than bold ink", mid > bold)
        assertTrue("Edge should not collapse to pure white or black", edge in 40..240)
    }
}
