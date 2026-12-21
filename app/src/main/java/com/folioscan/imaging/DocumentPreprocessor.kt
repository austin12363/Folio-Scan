package com.folioscan.imaging

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Matrix
import android.graphics.Paint
import kotlin.math.abs
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.roundToInt
import kotlin.math.sqrt

/**
 * Normalized 2D coordinate in `[0f, 1f]` relative to source image width and height.
 */
data class NormPoint(
    val x: Float,
    val y: Float,
) {
    fun clamped(): NormPoint = NormPoint(x.coerceIn(0f, 1f), y.coerceIn(0f, 1f))
}

/**
 * Ordered 4-corner document quadrilateral in normalized `[0f, 1f]` coordinates.
 * Order is strictly clockwise starting at top-left: TL -> TR -> BR -> BL.
 */
data class QuadPoints(
    val topLeft: NormPoint,
    val topRight: NormPoint,
    val bottomRight: NormPoint,
    val bottomLeft: NormPoint,
) {
    fun asList(): List<NormPoint> = listOf(topLeft, topRight, bottomRight, bottomLeft)

    /**
     * Converts normalized corners into the 8-element `[x0, y0, x1, y1, ...]` pixel array
     * expected by [Matrix.setPolyToPoly].
     */
    fun toPixelArray(width: Int, height: Int): FloatArray = floatArrayOf(
        topLeft.x * width,
        topLeft.y * height,
        topRight.x * width,
        topRight.y * height,
        bottomRight.x * width,
        bottomRight.y * height,
        bottomLeft.x * width,
        bottomLeft.y * height,
    )

    /**
     * Signed shoelace area in normalized square units (`0f..1f`). Always positive for valid
     * clockwise screen-space quads.
     */
    fun area(): Float {
        val pts = asList()
        var sum = 0f
        for (i in pts.indices) {
            val a = pts[i]
            val b = pts[(i + 1) % pts.size]
            sum += (a.x * b.y) - (b.x * a.y)
        }
        return abs(sum) * 0.5f
    }

    /**
     * Returns true if all 4 corners form a strictly convex quadrilateral without self-intersections.
     */
    fun isConvex(): Boolean {
        val pts = asList()
        var sign = 0f
        for (i in pts.indices) {
            val a = pts[i]
            val b = pts[(i + 1) % pts.size]
            val c = pts[(i + 2) % pts.size]
            val cross = (b.x - a.x) * (c.y - b.y) - (b.y - a.y) * (c.x - b.x)
            if (abs(cross) < 1e-6f) return false
            if (sign == 0f) {
                sign = cross
            } else if (cross * sign < 0f) {
                return false
            }
        }
        return true
    }

    /**
     * Estimates the rectified page width-to-height aspect ratio from opposite edge lengths.
     */
    fun estimatedAspectRatio(srcWidth: Int, srcHeight: Int): Float {
        fun dist(a: NormPoint, b: NormPoint): Float =
            hypot((b.x - a.x) * srcWidth, (b.y - a.y) * srcHeight)

        val avgW = (dist(topLeft, topRight) + dist(bottomLeft, bottomRight)) * 0.5f
        val avgH = (dist(topLeft, bottomLeft) + dist(topRight, bottomRight)) * 0.5f
        return if (avgH <= 1f) 0.77f else (avgW / avgH).coerceIn(0.4f, 2.5f)
    }

    companion object {
        fun defaultInset(inset: Float = 0.04f): QuadPoints {
            val safe = inset.coerceIn(0f, 0.2f)
            return QuadPoints(
                topLeft = NormPoint(safe, safe),
                topRight = NormPoint(1f - safe, safe),
                bottomRight = NormPoint(1f - safe, 1f - safe),
                bottomLeft = NormPoint(safe, 1f - safe),
            )
        }
    }
}

/**
 * Result of automatic document boundary detection including consensus confidence and lock status.
 */
data class QuadDetectionResult(
    val quad: QuadPoints,
    val confidence: Float,
    val isLocked: Boolean,
)

/**
 * Temporal EMA output emitted by [QuadSmoother] for the live CameraX viewfinder overlay.
 */
data class SmoothedQuadState(
    val quad: QuadPoints,
    val isLocked: Boolean,
    val isStableLock: Boolean,
    val confidence: Float,
)

/**
 * Exponential moving-average stabilizer for frame-by-frame live document quad detection.
 *
 * Snaps immediately on the first lock or when any corner jumps past [snapThreshold] (e.g., moving
 * to a new page), declares [SmoothedQuadState.isStableLock] after [stableFramesRequired]
 * consecutive low-jitter frames, and resets cleanly after [maxLostFrames] missed frames.
 */
class QuadSmoother(
    private val alpha: Float = 0.35f,
    private val snapThreshold: Float = 0.18f,
    private val stableThreshold: Float = 0.022f,
    private val stableFramesRequired: Int = 3,
    private val maxLostFrames: Int = 5,
) {
    private var currentQuad: QuadPoints? = null
    private var lastConfidence: Float = 0f
    private var stableFrames: Int = 0
    private var lostFrames: Int = 0

    fun update(detection: QuadDetectionResult): SmoothedQuadState {
        if (!detection.isLocked) {
            lostFrames++
            stableFrames = 0
            if (lostFrames >= maxLostFrames || currentQuad == null) {
                val fallback = currentQuad ?: detection.quad
                if (lostFrames >= maxLostFrames) {
                    reset()
                    return SmoothedQuadState(
                        quad = detection.quad,
                        isLocked = false,
                        isStableLock = false,
                        confidence = detection.confidence,
                    )
                }
                return SmoothedQuadState(
                    quad = fallback,
                    isLocked = false,
                    isStableLock = false,
                    confidence = detection.confidence,
                )
            }
            // Hold last locked quad briefly across transient dropped frames.
            return SmoothedQuadState(
                quad = currentQuad!!,
                isLocked = true,
                isStableLock = false,
                confidence = lastConfidence * 0.85f,
            )
        }

        lostFrames = 0
        val prev = currentQuad
        val next = if (prev == null || maxCornerDelta(prev, detection.quad) > snapThreshold) {
            stableFrames = 1
            detection.quad
        } else {
            val blended = lerpQuad(prev, detection.quad, alpha.coerceIn(0.05f, 1f))
            if (maxCornerDelta(prev, detection.quad) <= stableThreshold) {
                stableFrames++
            } else {
                stableFrames = 1
            }
            blended
        }

        currentQuad = next
        lastConfidence = detection.confidence
        return SmoothedQuadState(
            quad = next,
            isLocked = true,
            isStableLock = stableFrames >= stableFramesRequired,
            confidence = detection.confidence,
        )
    }

    fun reset() {
        currentQuad = null
        lastConfidence = 0f
        stableFrames = 0
        lostFrames = 0
    }

    private fun maxCornerDelta(a: QuadPoints, b: QuadPoints): Float = maxOf(
        hypot(a.topLeft.x - b.topLeft.x, a.topLeft.y - b.topLeft.y),
        hypot(a.topRight.x - b.topRight.x, a.topRight.y - b.topRight.y),
        hypot(a.bottomRight.x - b.bottomRight.x, a.bottomRight.y - b.bottomRight.y),
        hypot(a.bottomLeft.x - b.bottomLeft.x, a.bottomLeft.y - b.bottomLeft.y),
    )

    private fun lerpQuad(a: QuadPoints, b: QuadPoints, t: Float): QuadPoints = QuadPoints(
        topLeft = lerpPoint(a.topLeft, b.topLeft, t),
        topRight = lerpPoint(a.topRight, b.topRight, t),
        bottomRight = lerpPoint(a.bottomRight, b.bottomRight, t),
        bottomLeft = lerpPoint(a.bottomLeft, b.bottomLeft, t),
    )

    private fun lerpPoint(a: NormPoint, b: NormPoint, t: Float): NormPoint = NormPoint(
        x = (a.x + (b.x - a.x) * t).coerceIn(0f, 1f),
        y = (a.y + (b.y - a.y) * t).coerceIn(0f, 1f),
    )
}

/**
 * Pure-Kotlin geometry and V3 edge-based quad detection routines (JVM unit-testable without Robolectric).
 */
object QuadGeometry {

    private const val MIN_QUAD_AREA = 0.14f
    private const val MIN_LOCK_CONFIDENCE = 0.40f
    private const val FALLBACK_CONFIDENCE_THRESHOLD = 0.35f
    private const val MAX_EDGE_TILT_SLOPE = 0.45f
    private const val SCAN_MARGIN_START = 0.14f
    private const val SCAN_MARGIN_END = 0.86f
    private const val MAX_RANSAC_SAMPLES = 22

    /**
     * Orders 4 arbitrary corner points into consistent clockwise TL -> TR -> BR -> BL order
     * using sum (`x + y`) for TL/BR and difference (`y - x`) for TR/BL.
     */
    fun orderCorners(points: List<NormPoint>): QuadPoints {
        require(points.size == 4) { "Expected exactly 4 corner points, got ${points.size}" }
        val clamped = points.map { it.clamped() }

        val topLeft = clamped.minBy { it.x + it.y }
        val bottomRight = clamped.maxBy { it.x + it.y }
        val remaining = clamped.filter { it !== topLeft && it !== bottomRight }.ifEmpty { clamped }

        val topRight = remaining.minBy { it.y - it.x }
        val bottomLeft = remaining.maxBy { it.y - it.x }

        // Guard against duplicate selections when points lie on degenerate diagonals.
        val distinct = listOf(topLeft, topRight, bottomRight, bottomLeft).distinct()
        if (distinct.size < 4) {
            val sortedByY = clamped.sortedBy { it.y }
            val topPair = sortedByY.take(2).sortedBy { it.x }
            val bottomPair = sortedByY.takeLast(2).sortedBy { it.x }
            return QuadPoints(
                topLeft = topPair[0],
                topRight = topPair[1],
                bottomRight = bottomPair[1],
                bottomLeft = bottomPair[0],
            )
        }

        return QuadPoints(
            topLeft = topLeft,
            topRight = topRight,
            bottomRight = bottomRight,
            bottomLeft = bottomLeft,
        )
    }

    /**
     * Detects the dominant document page quadrilateral from a normalized luminance array (`0f..1f`).
     * Delegates to [detectQuadWithConfidence].
     */
    fun detectQuadFromLuminance(
        gray: FloatArray,
        width: Int,
        height: Int,
    ): QuadPoints = detectQuadWithConfidence(gray, width, height).quad

    /**
     * V3 Morphologically-Closed Directional-Gradient + 4-Line Deterministic RANSAC detector.
     *
     * Runs a primary bright-page-on-dark-desk pass on a morphologically closed luminance buffer
     * (suppressing dark text, watermarks, column rules, and spiral-comb gaps), with an automatic
     * dark-on-bright opened-luminance fallback when primary confidence is low.
     */
    fun detectQuadWithConfidence(
        gray: FloatArray,
        width: Int,
        height: Int,
    ): QuadDetectionResult {
        if (width < 12 || height < 12 || gray.size != width * height) {
            return QuadDetectionResult(QuadPoints.defaultInset(), 0f, false)
        }

        val radius = (min(width, height) / 36).coerceIn(2, 6)

        // Primary pass: bright page on darker background (morphological closing erases dark print).
        val closed = morphologicalClose(gray, width, height, radius)
        val primary = runDirectionalRansac(
            image = closed,
            width = width,
            height = height,
            brightOnDark = true,
        )
        if (primary != null && primary.confidence >= FALLBACK_CONFIDENCE_THRESHOLD) {
            return primary
        }

        // Fallback pass: dark page/screen on brighter background (morphological opening).
        val opened = morphologicalOpen(gray, width, height, radius)
        val fallback = runDirectionalRansac(
            image = opened,
            width = width,
            height = height,
            brightOnDark = false,
        )

        val winner = listOfNotNull(primary, fallback).maxByOrNull { it.confidence }
        return winner ?: QuadDetectionResult(QuadPoints.defaultInset(), 0f, false)
    }

    private data class EdgeSample(val u: Float, val v: Float)

    /**
     * Line fit parameterized as `v = m * u + b`:
     * - Horizontal edge (`top`/`bottom`): `u = x`, `v = y`
     * - Vertical edge (`left`/`right`): `u = y`, `v = x`
     */
    private data class LineFit(
        val slope: Float,
        val intercept: Float,
        val inlierRatio: Float,
    )

    private fun runDirectionalRansac(
        image: FloatArray,
        width: Int,
        height: Int,
        brightOnDark: Boolean,
    ): QuadDetectionResult? {
        val total = width * height
        val gx = FloatArray(total)
        val gy = FloatArray(total)
        var maxG = 0f

        for (y in 1 until height - 1) {
            val row = y * width
            for (x in 1 until width - 1) {
                val tl = image[row - width + x - 1]
                val tc = image[row - width + x]
                val tr = image[row - width + x + 1]
                val ml = image[row + x - 1]
                val mr = image[row + x + 1]
                val bl = image[row + width + x - 1]
                val bc = image[row + width + x]
                val br = image[row + width + x + 1]

                val dx = -tl + tr - 2f * ml + 2f * mr - bl + br
                val dy = -tl - 2f * tc - tr + bl + 2f * bc + br
                gx[row + x] = dx
                gy[row + x] = dy
                val adx = abs(dx)
                val ady = abs(dy)
                if (adx > maxG) maxG = adx
                if (ady > maxG) maxG = ady
            }
        }

        if (maxG < 0.08f) return null

        val minStep = max(0.18f, maxG * 0.18f)
        val sign = if (brightOnDark) 1f else -1f

        val xStart = max(1, (width * SCAN_MARGIN_START).roundToInt())
        val xEnd = min(width - 2, (width * SCAN_MARGIN_END).roundToInt())
        val yStart = max(1, (height * SCAN_MARGIN_START).roundToInt())
        val yEnd = min(height - 2, (height * SCAN_MARGIN_END).roundToInt())
        val halfW = width / 2
        val halfH = height / 2

        val topSamples = mutableListOf<EdgeSample>()
        val bottomSamples = mutableListOf<EdgeSample>()
        for (x in xStart..xEnd) {
            var bestTopY = -1
            var bestTopScore = minStep
            for (y in 1 until halfH) {
                val idx = y * width + x
                val vGrad = gy[idx]
                val hGrad = gx[idx]
                val s = vGrad * sign
                if (s > bestTopScore && abs(vGrad) > abs(hGrad) * 1.2f) {
                    bestTopScore = s
                    bestTopY = y
                }
            }
            if (bestTopY >= 0) topSamples.add(EdgeSample(x.toFloat(), bestTopY.toFloat()))

            var bestBotY = -1
            var bestBotScore = minStep
            for (y in (height - 2) downTo halfH) {
                val idx = y * width + x
                val vGrad = gy[idx]
                val hGrad = gx[idx]
                val s = -vGrad * sign
                if (s > bestBotScore && abs(vGrad) > abs(hGrad) * 1.2f) {
                    bestBotScore = s
                    bestBotY = y
                }
            }
            if (bestBotY >= 0) bottomSamples.add(EdgeSample(x.toFloat(), bestBotY.toFloat()))
        }

        val leftSamples = mutableListOf<EdgeSample>()
        val rightSamples = mutableListOf<EdgeSample>()
        for (y in yStart..yEnd) {
            val row = y * width
            var bestLeftX = -1
            var bestLeftScore = minStep
            for (x in 1 until halfW) {
                val idx = row + x
                val hGrad = gx[idx]
                val vGrad = gy[idx]
                val s = hGrad * sign
                if (s > bestLeftScore && abs(hGrad) > abs(vGrad) * 1.2f) {
                    bestLeftScore = s
                    bestLeftX = x
                }
            }
            if (bestLeftX >= 0) leftSamples.add(EdgeSample(y.toFloat(), bestLeftX.toFloat()))

            var bestRightX = -1
            var bestRightScore = minStep
            for (x in (width - 2) downTo halfW) {
                val idx = row + x
                val hGrad = gx[idx]
                val vGrad = gy[idx]
                val s = -hGrad * sign
                if (s > bestRightScore && abs(hGrad) > abs(vGrad) * 1.2f) {
                    bestRightScore = s
                    bestRightX = x
                }
            }
            if (bestRightX >= 0) rightSamples.add(EdgeSample(y.toFloat(), bestRightX.toFloat()))
        }

        val expectedHoriz = max(1, xEnd - xStart + 1)
        val expectedVert = max(1, yEnd - yStart + 1)
        val tol = max(2.0f, min(width, height) * 0.014f)

        val topLine = fitLineRansac(topSamples, expectedHoriz, tol) ?: return null
        val bottomLine = fitLineRansac(bottomSamples, expectedHoriz, tol) ?: return null
        val leftLine = fitLineRansac(leftSamples, expectedVert, tol) ?: return null
        val rightLine = fitLineRansac(rightSamples, expectedVert, tol) ?: return null

        val invW = 1f / (width - 1).coerceAtLeast(1).toFloat()
        val invH = 1f / (height - 1).coerceAtLeast(1).toFloat()

        val tl = intersectHV(topLine, leftLine, invW, invH) ?: return null
        val tr = intersectHV(topLine, rightLine, invW, invH) ?: return null
        val br = intersectHV(bottomLine, rightLine, invW, invH) ?: return null
        val bl = intersectHV(bottomLine, leftLine, invW, invH) ?: return null

        val quad = orderCorners(listOf(tl, tr, br, bl))
        if (!quad.isConvex() || quad.area() < MIN_QUAD_AREA) return null

        val confidence = ((topLine.inlierRatio + bottomLine.inlierRatio + leftLine.inlierRatio + rightLine.inlierRatio) * 0.25f)
            .coerceIn(0f, 1f)
        return QuadDetectionResult(
            quad = quad,
            confidence = confidence,
            isLocked = confidence >= MIN_LOCK_CONFIDENCE,
        )
    }

    /**
     * Deterministic pair-sampled RANSAC followed by OLS refit on the winning inlier set.
     */
    private fun fitLineRansac(
        samples: List<EdgeSample>,
        expectedCount: Int,
        tolerancePx: Float,
    ): LineFit? {
        if (samples.size < 4) return null

        val probeIndices = if (samples.size <= MAX_RANSAC_SAMPLES) {
            samples.indices.toList()
        } else {
            val step = (samples.size - 1).toFloat() / (MAX_RANSAC_SAMPLES - 1).toFloat()
            (0 until MAX_RANSAC_SAMPLES).map { (it * step).roundToInt().coerceIn(0, samples.lastIndex) }.distinct()
        }

        var bestSlope = 0f
        var bestIntercept = 0f
        var bestCount = 0

        for (i in probeIndices.indices) {
            val p1 = samples[probeIndices[i]]
            for (j in i + 1 until probeIndices.size) {
                val p2 = samples[probeIndices[j]]
                val du = p2.u - p1.u
                if (abs(du) < 4f) continue
                val slope = (p2.v - p1.v) / du
                if (abs(slope) > MAX_EDGE_TILT_SLOPE) continue
                val intercept = p1.v - slope * p1.u
                val invNorm = 1f / sqrt(1f + slope * slope)

                var count = 0
                for (k in samples.indices) {
                    val s = samples[k]
                    val dist = abs(s.v - (slope * s.u + intercept)) * invNorm
                    if (dist <= tolerancePx) count++
                }
                if (count > bestCount) {
                    bestCount = count
                    bestSlope = slope
                    bestIntercept = intercept
                }
            }
        }

        if (bestCount < 3) return null

        // Collect all inliers against the winning consensus line and refit with OLS.
        val bestInvNorm = 1f / sqrt(1f + bestSlope * bestSlope)
        var sumU = 0.0
        var sumV = 0.0
        var inlierCount = 0
        val inliers = ArrayList<EdgeSample>(bestCount)
        for (s in samples) {
            val dist = abs(s.v - (bestSlope * s.u + bestIntercept)) * bestInvNorm
            if (dist <= tolerancePx) {
                inliers.add(s)
                sumU += s.u
                sumV += s.v
                inlierCount++
            }
        }
        if (inlierCount < 3) return null

        val meanU = sumU / inlierCount
        val meanV = sumV / inlierCount
        var num = 0.0
        var den = 0.0
        for (s in inliers) {
            val du = s.u - meanU
            num += du * (s.v - meanV)
            den += du * du
        }
        val refitSlope = if (den > 1e-6) (num / den).toFloat() else bestSlope
        if (abs(refitSlope) > MAX_EDGE_TILT_SLOPE) return null
        val refitIntercept = (meanV - refitSlope * meanU).toFloat()

        return LineFit(
            slope = refitSlope,
            intercept = refitIntercept,
            inlierRatio = (inlierCount.toFloat() / expectedCount.coerceAtLeast(1).toFloat()).coerceIn(0f, 1f),
        )
    }

    /**
     * Intersects horizontal line `y = mH * x + bH` and vertical line `x = mV * y + bV`, returning
     * a clamped normalized point.
     */
    private fun intersectHV(
        horiz: LineFit,
        vert: LineFit,
        invW: Float,
        invH: Float,
    ): NormPoint? {
        val denom = 1f - vert.slope * horiz.slope
        if (abs(denom) < 1e-4f) return null
        val x = (vert.slope * horiz.intercept + vert.intercept) / denom
        val y = horiz.slope * x + horiz.intercept
        return NormPoint(x * invW, y * invH).clamped()
    }

    private fun morphologicalClose(src: FloatArray, width: Int, height: Int, radius: Int): FloatArray =
        erodeSeparable(dilateSeparable(src, width, height, radius), width, height, radius)

    private fun morphologicalOpen(src: FloatArray, width: Int, height: Int, radius: Int): FloatArray =
        dilateSeparable(erodeSeparable(src, width, height, radius), width, height, radius)

    private fun dilateSeparable(src: FloatArray, width: Int, height: Int, radius: Int): FloatArray {
        val tmp = FloatArray(src.size)
        val out = FloatArray(src.size)
        for (y in 0 until height) {
            val row = y * width
            for (x in 0 until width) {
                var m = src[row + x]
                val x0 = max(0, x - radius)
                val x1 = min(width - 1, x + radius)
                for (kx in x0..x1) {
                    val v = src[row + kx]
                    if (v > m) m = v
                }
                tmp[row + x] = m
            }
        }
        for (y in 0 until height) {
            val row = y * width
            val y0 = max(0, y - radius)
            val y1 = min(height - 1, y + radius)
            for (x in 0 until width) {
                var m = tmp[row + x]
                for (ky in y0..y1) {
                    val v = tmp[ky * width + x]
                    if (v > m) m = v
                }
                out[row + x] = m
            }
        }
        return out
    }

    private fun erodeSeparable(src: FloatArray, width: Int, height: Int, radius: Int): FloatArray {
        val tmp = FloatArray(src.size)
        val out = FloatArray(src.size)
        for (y in 0 until height) {
            val row = y * width
            for (x in 0 until width) {
                var m = src[row + x]
                val x0 = max(0, x - radius)
                val x1 = min(width - 1, x + radius)
                for (kx in x0..x1) {
                    val v = src[row + kx]
                    if (v < m) m = v
                }
                tmp[row + x] = m
            }
        }
        for (y in 0 until height) {
            val row = y * width
            val y0 = max(0, y - radius)
            val y1 = min(height - 1, y + radius)
            for (x in 0 until width) {
                var m = tmp[row + x]
                for (ky in y0..y1) {
                    val v = tmp[ky * width + x]
                    if (v < m) m = v
                }
                out[row + x] = m
            }
        }
        return out
    }
}

/**
 * Stroke-weight-preserving Soft Grayscale illumination leveling (pure Kotlin, JVM-testable).
 *
 * Estimates a smooth 20×20 background illumination surface using an 80th-percentile 64-bin
 * histogram per tile to level uneven shadows, watermarks, and back-page bleed-through cleanly
 * while preserving full 8-bit anti-aliased stroke weight and italic gradations.
 */
object SoftGrayscaleFilter {

    private const val GRID_SIZE = 20
    private const val TARGET_PAPER_LUMA = 244f
    private const val HIST_BINS = 64

    /**
     * Converts packed ARGB pixels into leveled Soft Grayscale ARGB pixels without binary cutoff.
     */
    fun apply(
        argb: IntArray,
        width: Int,
        height: Int,
        gamma: Float = 1.08f,
        levelStrength: Float = 0.72f,
    ): IntArray {
        val total = width * height
        if (width <= 0 || height <= 0 || argb.size != total) return argb.copyOf()

        val luma = FloatArray(total)
        for (i in 0 until total) {
            val c = argb[i]
            val r = (c ushr 16) and 0xFF
            val g = (c ushr 8) and 0xFF
            val b = c and 0xFF
            luma[i] = 0.299f * r + 0.587f * g + 0.114f * b
        }

        // Build coarse local paper-brightness grid using 80th-percentile histogram estimation.
        val gw = min(GRID_SIZE, max(2, width / 16))
        val gh = min(GRID_SIZE, max(2, height / 16))
        val bgGrid = FloatArray(gw * gh)
        val hist = IntArray(HIST_BINS)

        for (gy in 0 until gh) {
            val y0 = (gy * height) / gh
            val y1 = ((gy + 1) * height) / gh
            for (gx in 0 until gw) {
                val x0 = (gx * width) / gw
                val x1 = ((gx + 1) * width) / gw
                hist.fill(0)
                var count = 0
                val stepY = max(1, (y1 - y0) / 14)
                val stepX = max(1, (x1 - x0) / 14)
                var y = y0
                while (y < y1) {
                    val row = y * width
                    var x = x0
                    while (x < x1) {
                        val bin = ((luma[row + x] / 255f) * (HIST_BINS - 1)).roundToInt().coerceIn(0, HIST_BINS - 1)
                        hist[bin]++
                        count++
                        x += stepX
                    }
                    y += stepY
                }
                val estBg = if (count > 0) {
                    val target = (count * 0.80f).roundToInt().coerceAtLeast(1)
                    var accum = 0
                    var p80Bin = HIST_BINS - 1
                    for (b in 0 until HIST_BINS) {
                        accum += hist[b]
                        if (accum >= target) {
                            p80Bin = b
                            break
                        }
                    }
                    ((p80Bin.toFloat() / (HIST_BINS - 1).toFloat()) * 255f).coerceIn(110f, 255f)
                } else {
                    TARGET_PAPER_LUMA
                }
                bgGrid[gy * gw + gx] = estBg
            }
        }

        val out = IntArray(total)
        val clampedStrength = levelStrength.coerceIn(0f, 1f)
        val clampedGamma = gamma.coerceIn(0.7f, 1.6f)

        for (y in 0 until height) {
            val fy = if (gh > 1) (y.toFloat() / (height - 1).coerceAtLeast(1)) * (gh - 1) else 0f
            val y0 = fy.toInt().coerceIn(0, gh - 1)
            val y1 = (y0 + 1).coerceIn(0, gh - 1)
            val wy = fy - y0
            val row = y * width

            for (x in 0 until width) {
                val fx = if (gw > 1) (x.toFloat() / (width - 1).coerceAtLeast(1)) * (gw - 1) else 0f
                val x0 = fx.toInt().coerceIn(0, gw - 1)
                val x1 = (x0 + 1).coerceIn(0, gw - 1)
                val wx = fx - x0

                val top = bgGrid[y0 * gw + x0] * (1f - wx) + bgGrid[y0 * gw + x1] * wx
                val bot = bgGrid[y1 * gw + x0] * (1f - wx) + bgGrid[y1 * gw + x1] * wx
                val localBg = top * (1f - wy) + bot * wy

                val srcLuma = luma[row + x]
                // Gentle ratio leveling: never applies a hard threshold cutoff.
                val gain = (TARGET_PAPER_LUMA / localBg).coerceIn(0.85f, 1.85f)
                val leveled = srcLuma * (1f - clampedStrength + clampedStrength * gain)
                val normalized = (leveled / 255f).coerceIn(0f, 1f)
                // Smooth gentle gamma deepens ink slightly while retaining full 8-bit anti-aliasing.
                val toneMapped = normalized.pow(clampedGamma)
                val grayByte = (toneMapped * 255f).roundToInt().coerceIn(0, 255)
                out[row + x] = (0xFF shl 24) or (grayByte shl 16) or (grayByte shl 8) or grayByte
            }
        }

        return out
    }
}

data class PreprocessResult(
    val bitmap: Bitmap,
    val quad: QuadPoints,
    val softGrayscaleApplied: Boolean,
    val outputWidth: Int,
    val outputHeight: Int,
)

/**
 * Pure-Kotlin/Android document preprocessing pipeline:
 * 1. Edge-based 4-corner quad detection
 * 2. Perspective dewarp via [Matrix.setPolyToPoly]
 * 3. Stroke-weight-preserving Soft Grayscale illumination leveling
 * 4. Aspect-preserving max resolution cap (`1600px` / `2048px`)
 */
class DocumentPreprocessor {

    /**
     * Detects the dominant document quad in [source] and returns normalized [QuadPoints].
     */
    fun detectDocumentQuad(source: Bitmap): QuadPoints =
        detectDocumentQuadWithConfidence(source).quad

    /**
     * Detects the dominant document quad in [source] along with consensus confidence and lock state.
     */
    fun detectDocumentQuadWithConfidence(source: Bitmap): QuadDetectionResult {
        val workingMax = 192
        val scaled = capResolution(source, workingMax)
        val w = scaled.width
        val h = scaled.height
        val pixels = IntArray(w * h)
        scaled.getPixels(pixels, 0, w, 0, 0, w, h)
        if (scaled !== source) {
            scaled.recycle()
        }

        val gray = FloatArray(w * h)
        for (i in pixels.indices) {
            val c = pixels[i]
            val r = Color.red(c)
            val g = Color.green(c)
            val b = Color.blue(c)
            gray[i] = (0.299f * r + 0.587f * g + 0.114f * b) / 255f
        }
        return QuadGeometry.detectQuadWithConfidence(gray, w, h)
    }

    /**
     * Rotates [source] clockwise by [degrees] (normalized mod 360). Returns [source] unchanged
     * when the normalized angle is 0°.
     */
    fun rotateBitmap(source: Bitmap, degrees: Int): Bitmap {
        val normalized = ((degrees % 360) + 360) % 360
        if (normalized == 0) return source
        val matrix = Matrix().apply { postRotate(normalized.toFloat()) }
        return Bitmap.createBitmap(source, 0, 0, source.width, source.height, matrix, true)
    }

    /**
     * Rectifies perspective distortion defined by [quad] using [Matrix.setPolyToPoly], capping
     * the longest output edge at [maxEdgePx].
     */
    fun dewarpPerspective(
        source: Bitmap,
        quad: QuadPoints,
        maxEdgePx: Int = DEFAULT_MAX_RESOLUTION_PX,
    ): Bitmap {
        val safeQuad = if (quad.isConvex() && quad.area() >= 0.05f) {
            quad
        } else {
            QuadPoints.defaultInset(0f)
        }
        val aspect = safeQuad.estimatedAspectRatio(source.width, source.height)
        val (dstW, dstH) = if (aspect >= 1f) {
            val w = min(maxEdgePx, max(source.width, 64))
            val h = max(64, (w / aspect).roundToInt())
            w to h
        } else {
            val h = min(maxEdgePx, max(source.height, 64))
            val w = max(64, (h * aspect).roundToInt())
            w to h
        }

        val srcPts = safeQuad.toPixelArray(source.width, source.height)
        val dstPts = floatArrayOf(
            0f, 0f,
            dstW.toFloat(), 0f,
            dstW.toFloat(), dstH.toFloat(),
            0f, dstH.toFloat(),
        )

        val matrix = Matrix()
        val mapped = matrix.setPolyToPoly(srcPts, 0, dstPts, 0, 4)
        if (!mapped) {
            return capResolution(source, maxEdgePx)
        }

        val output = Bitmap.createBitmap(dstW, dstH, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(output)
        canvas.drawColor(Color.WHITE)
        val paint = Paint(Paint.FILTER_BITMAP_FLAG or Paint.ANTI_ALIAS_FLAG)
        canvas.drawBitmap(source, matrix, paint)
        return output
    }

    /**
     * Applies stroke-weight-preserving Soft Grayscale illumination leveling without binary
     * thresholding, keeping bold vs. regular and italic recognition intact for VLMs.
     */
    fun applySoftGrayscale(
        source: Bitmap,
        gamma: Float = 1.08f,
        levelStrength: Float = 0.72f,
    ): Bitmap {
        val w = source.width
        val h = source.height
        val argb = IntArray(w * h)
        source.getPixels(argb, 0, w, 0, 0, w, h)
        val leveled = SoftGrayscaleFilter.apply(
            argb = argb,
            width = w,
            height = h,
            gamma = gamma,
            levelStrength = levelStrength,
        )
        return Bitmap.createBitmap(leveled, w, h, Bitmap.Config.ARGB_8888)
    }

    /**
     * Caps the longest dimension of [source] to [maxDimensionPx] while preserving aspect ratio.
     * Returns [source] unchanged if it already fits within bounds.
     */
    fun capResolution(
        source: Bitmap,
        maxDimensionPx: Int = DEFAULT_MAX_RESOLUTION_PX,
    ): Bitmap {
        val maxEdge = maxDimensionPx.coerceAtLeast(64)
        val srcMax = max(source.width, source.height)
        if (srcMax <= maxEdge) return source

        val scale = maxEdge.toFloat() / srcMax.toFloat()
        val targetW = max(1, (source.width * scale).roundToInt())
        val targetH = max(1, (source.height * scale).roundToInt())
        return Bitmap.createScaledBitmap(source, targetW, targetH, true)
    }

    /**
     * Crops a normalized region box from [source] with small padding to avoid clipping ascenders,
     * subscripts, or table outer borders, capped at [maxEdgePx].
     */
    fun cropNormalizedRegion(
        source: Bitmap,
        normLeft: Float,
        normTop: Float,
        normRight: Float,
        normBottom: Float,
        paddingFraction: Float = 0.015f,
        maxEdgePx: Int = DEFAULT_MAX_RESOLUTION_PX,
    ): Bitmap {
        val pad = paddingFraction.coerceIn(0f, 0.08f)
        val left = ((normLeft - pad).coerceIn(0f, 1f) * source.width).roundToInt()
        val top = ((normTop - pad).coerceIn(0f, 1f) * source.height).roundToInt()
        val right = ((normRight + pad).coerceIn(0f, 1f) * source.width).roundToInt()
        val bottom = ((normBottom + pad).coerceIn(0f, 1f) * source.height).roundToInt()

        val cropW = (right - left).coerceAtLeast(1).coerceAtMost(source.width - left)
        val cropH = (bottom - top).coerceAtLeast(1).coerceAtMost(source.height - top)
        val cropped = Bitmap.createBitmap(source, left, top, cropW, cropH)
        val capped = capResolution(cropped, maxEdgePx)
        if (capped !== cropped) {
            cropped.recycle()
        }
        return capped
    }

    /**
     * Runs the complete preprocessing pipeline on a captured page image.
     */
    fun preprocess(
        source: Bitmap,
        overrideQuad: QuadPoints? = null,
        softGrayscale: Boolean = true,
        maxResolutionPx: Int = DEFAULT_MAX_RESOLUTION_PX,
    ): PreprocessResult {
        val quad = overrideQuad ?: detectDocumentQuad(source)
        val dewarped = dewarpPerspective(source, quad, maxResolutionPx)
        val processed = if (softGrayscale) {
            applySoftGrayscale(dewarped).also {
                if (it !== dewarped && dewarped !== source) dewarped.recycle()
            }
        } else {
            dewarped
        }
        val capped = capResolution(processed, maxResolutionPx)
        if (capped !== processed && processed !== source) {
            processed.recycle()
        }
        return PreprocessResult(
            bitmap = capped,
            quad = quad,
            softGrayscaleApplied = softGrayscale,
            outputWidth = capped.width,
            outputHeight = capped.height,
        )
    }

    companion object {
        const val DEFAULT_MAX_RESOLUTION_PX = 1600
        const val HIGH_MAX_RESOLUTION_PX = 2048
    }
}
