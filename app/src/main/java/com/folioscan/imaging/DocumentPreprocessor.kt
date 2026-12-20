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
 * Pure-Kotlin geometry and edge-based quad detection routines (JVM unit-testable without Robolectric).
 */
object QuadGeometry {

    private const val MIN_QUAD_AREA = 0.16f
    private const val EDGE_PERCENTILE_THRESHOLD = 0.88f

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
     * Detects the dominant document page quadrilateral from a normalized luminance array (`0f..1f`)
     * using Sobel gradient magnitudes and quadrant extremal corner extraction.
     *
     * Falls back to [QuadPoints.defaultInset] when the scene is uniform or lacks a valid convex
     * document boundary.
     */
    fun detectQuadFromLuminance(
        gray: FloatArray,
        width: Int,
        height: Int,
    ): QuadPoints {
        if (width < 12 || height < 12 || gray.size != width * height) {
            return QuadPoints.defaultInset()
        }

        val grad = FloatArray(width * height)
        var maxGrad = 0f

        for (y in 1 until height - 1) {
            val row = y * width
            for (x in 1 until width - 1) {
                val tl = gray[row - width + x - 1]
                val tc = gray[row - width + x]
                val tr = gray[row - width + x + 1]
                val ml = gray[row + x - 1]
                val mr = gray[row + x + 1]
                val bl = gray[row + width + x - 1]
                val bc = gray[row + width + x]
                val br = gray[row + width + x + 1]

                val gx = -tl + tr - 2f * ml + 2f * mr - bl + br
                val gy = -tl - 2f * tc - tr + bl + 2f * bc + br
                val mag = sqrt(gx * gx + gy * gy)
                grad[row + x] = mag
                if (mag > maxGrad) maxGrad = mag
            }
        }

        // Uniform or extremely low-contrast scene: fall back cleanly.
        if (maxGrad < 0.12f) {
            return QuadPoints.defaultInset()
        }

        // Compute adaptive edge threshold from a coarse histogram so strong page edges isolate cleanly.
        val bins = IntArray(64)
        for (i in grad.indices) {
            val normalized = (grad[i] / maxGrad).coerceIn(0f, 1f)
            val bin = (normalized * 63f).roundToInt().coerceIn(0, 63)
            bins[bin]++
        }
        val targetCount = (grad.size * EDGE_PERCENTILE_THRESHOLD).roundToInt()
        var accum = 0
        var thresholdBin = 20
        for (b in bins.indices) {
            accum += bins[b]
            if (accum >= targetCount) {
                thresholdBin = b
                break
            }
        }
        val edgeThreshold = max(0.10f * maxGrad, (thresholdBin / 63f) * maxGrad)

        // Track extremal strong edge points nearest each image corner.
        val marginX = 1
        val marginY = 1
        val maxSum = (width - 1 + height - 1).toFloat()

        var bestTlScore = Float.POSITIVE_INFINITY
        var bestTrScore = Float.NEGATIVE_INFINITY
        var bestBrScore = Float.NEGATIVE_INFINITY
        var bestBlScore = Float.NEGATIVE_INFINITY

        var tlPt: NormPoint? = null
        var trPt: NormPoint? = null
        var brPt: NormPoint? = null
        var blPt: NormPoint? = null
        var edgeCount = 0

        val invW = 1f / (width - 1).toFloat()
        val invH = 1f / (height - 1).toFloat()

        for (y in marginY until height - marginY) {
            val row = y * width
            for (x in marginX until width - marginX) {
                if (grad[row + x] < edgeThreshold) continue
                edgeCount++

                val sum = (x + y).toFloat()
                val diff = (x - y).toFloat()

                if (sum < bestTlScore) {
                    bestTlScore = sum
                    tlPt = NormPoint(x * invW, y * invH)
                }
                if (diff > bestTrScore) {
                    bestTrScore = diff
                    trPt = NormPoint(x * invW, y * invH)
                }
                if (sum > bestBrScore) {
                    bestBrScore = sum
                    brPt = NormPoint(x * invW, y * invH)
                }
                if (-diff > bestBlScore) {
                    bestBlScore = -diff
                    blPt = NormPoint(x * invW, y * invH)
                }
            }
        }

        if (edgeCount < max(16, (width + height) / 4) ||
            tlPt == null || trPt == null || brPt == null || blPt == null
        ) {
            return QuadPoints.defaultInset()
        }

        // Guard against wildly degenerate edge noise spanning almost nothing.
        if (bestTlScore > maxSum * 0.7f && bestBrScore < maxSum * 0.3f) {
            return QuadPoints.defaultInset()
        }

        val candidate = orderCorners(listOf(tlPt, trPt, brPt, blPt))
        return if (candidate.isConvex() && candidate.area() >= MIN_QUAD_AREA) {
            candidate
        } else {
            QuadPoints.defaultInset()
        }
    }
}

/**
 * Stroke-weight-preserving Soft Grayscale illumination leveling (pure Kotlin, JVM-testable).
 *
 * Unlike destructive binary thresholding (which crushes anti-aliased edges and collapses bold vs.
 * regular and italic stroke weights), this filter estimates a smooth coarse background illumination
 * surface, gently levels uneven desk-lamp/shadow falloff, and applies a smooth tone curve so VLMs
 * keep crisp typographic emphasis intact.
 */
object SoftGrayscaleFilter {

    private const val GRID_SIZE = 16
    private const val TARGET_PAPER_LUMA = 242f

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

        // Build coarse local paper-brightness grid using upper-percentile sampling per tile.
        val gw = min(GRID_SIZE, max(2, width / 16))
        val gh = min(GRID_SIZE, max(2, height / 16))
        val bgGrid = FloatArray(gw * gh)

        for (gy in 0 until gh) {
            val y0 = (gy * height) / gh
            val y1 = ((gy + 1) * height) / gh
            for (gx in 0 until gw) {
                val x0 = (gx * width) / gw
                val x1 = ((gx + 1) * width) / gw
                var maxTile = 0f
                var sumTile = 0f
                var count = 0
                val stepY = max(1, (y1 - y0) / 12)
                val stepX = max(1, (x1 - x0) / 12)
                var y = y0
                while (y < y1) {
                    val row = y * width
                    var x = x0
                    while (x < x1) {
                        val v = luma[row + x]
                        if (v > maxTile) maxTile = v
                        sumTile += v
                        count++
                        x += stepX
                    }
                    y += stepY
                }
                val meanTile = if (count > 0) sumTile / count else TARGET_PAPER_LUMA
                // Blend bright paper peak with mean so dark margins do not blow out noise.
                val estBg = (maxTile * 0.72f + meanTile * 0.28f).coerceIn(110f, 255f)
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
    fun detectDocumentQuad(source: Bitmap): QuadPoints {
        val workingMax = 256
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
        return QuadGeometry.detectQuadFromLuminance(gray, w, h)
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
