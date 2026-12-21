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

    @Test
    fun detectQuadWithConfidence_ignoresLeftSpiralNoiseAndShadedCorner() {
        val w = 144
        val h = 192
        // Dark desk background.
        val gray = FloatArray(w * h) { 0.14f }

        // Bright page starting after left spiral margin (x: 20..136, y: 8..180) with uneven shading.
        for (y in 8 until 180) {
            for (x in 20 until 136) {
                val shade = if (x > 95 && y > 130) 0.72f else 0.94f
                gray[y * w + x] = shade
            }
        }
        // Dark text lines inside the page (morphological closing must erase these).
        for (y in 30 until 160 step 10) {
            for (x in 32 until 124) {
                gray[y * w + x] = 0.22f
                gray[(y + 1) * w + x] = 0.22f
            }
        }
        // Left spiral binding rings / comb teeth (x: 3..14) outside the true left page edge (x = 20).
        for (y in 14 until 176 step 12) {
            for (dy in 0..4) {
                for (x in 4..12) {
                    gray[(y + dy) * w + x] = 0.78f
                }
            }
        }

        val result = QuadGeometry.detectQuadWithConfidence(gray, w, h)
        assertTrue("Should lock confidently onto page boundary (conf=${result.confidence})", result.isLocked)
        assertTrue("Detected quad should be convex", result.quad.isConvex())
        assertEquals(20f / (w - 1), result.quad.topLeft.x, 0.05f)
        assertEquals(8f / (h - 1), result.quad.topLeft.y, 0.05f)
        assertEquals(136f / (w - 1), result.quad.bottomRight.x, 0.05f)
        assertEquals(180f / (h - 1), result.quad.bottomRight.y, 0.05f)
    }

    @Test
    fun quadSmoother_stabilizesAndLocksAfterConsecutiveFrames() {
        val smoother = QuadSmoother(
            alpha = 0.35f,
            snapThreshold = 0.18f,
            stableThreshold = 0.022f,
            stableFramesRequired = 3,
            maxLostFrames = 5,
        )
        val base = QuadPoints(
            topLeft = NormPoint(0.10f, 0.10f),
            topRight = NormPoint(0.90f, 0.10f),
            bottomRight = NormPoint(0.90f, 0.90f),
            bottomLeft = NormPoint(0.10f, 0.90f),
        )
        val jittered = QuadPoints(
            topLeft = NormPoint(0.105f, 0.103f),
            topRight = NormPoint(0.896f, 0.104f),
            bottomRight = NormPoint(0.904f, 0.897f),
            bottomLeft = NormPoint(0.097f, 0.905f),
        )

        val s1 = smoother.update(QuadDetectionResult(base, confidence = 0.85f, isLocked = true))
        assertTrue(s1.isLocked)
        assertFalse("First frame should not yet be stable lock", s1.isStableLock)

        val s2 = smoother.update(QuadDetectionResult(jittered, confidence = 0.86f, isLocked = true))
        assertTrue(s2.isLocked)
        assertFalse("Second frame should not yet be stable lock", s2.isStableLock)

        val s3 = smoother.update(QuadDetectionResult(base, confidence = 0.88f, isLocked = true))
        assertTrue(s3.isLocked)
        assertTrue("Third consecutive stable frame should achieve stable lock", s3.isStableLock)

        // Reset after 5 consecutive unlocked frames.
        repeat(4) {
            val held = smoother.update(QuadDetectionResult(QuadPoints.defaultInset(), confidence = 0.1f, isLocked = false))
            assertTrue("Brief drop should hold previous lock", held.isLocked)
            assertFalse("Drop should clear stableLock", held.isStableLock)
        }
        val lost = smoother.update(QuadDetectionResult(QuadPoints.defaultInset(), confidence = 0.1f, isLocked = false))
        assertFalse("Should unlock after maxLostFrames missed frames", lost.isLocked)
    }
}
