package com.folioscan.ocr

import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min

/**
 * Pure-Kotlin DBNet probability-map post-processor for `PP-OCRv5_mobile_det`.
 *
 * Uses iterative BFS connected-component extraction (stack-safe on full-resolution maps),
 * filters by box mean score and minimum pixel size, applies DBNet unclip expansion
 * (`distance = area * unclipRatio / perimeter`), clamps to `[0, 1]`, and sorts boxes in
 * top-to-bottom / left-to-right reading order.
 */
object DbNetPostProcessor {

    const val DEFAULT_BIN_THRESHOLD = 0.30f
    const val DEFAULT_BOX_THRESHOLD = 0.55f
    const val DEFAULT_UNCLIP_RATIO = 1.5f
    const val DEFAULT_MIN_SIZE_PX = 3

    /**
     * Extracts normalized text-line bounding boxes (`[0f..1f]`) from a `[H * W]` DBNet probability map.
     */
    fun extractBoxes(
        probMap: FloatArray,
        width: Int,
        height: Int,
        binThreshold: Float = DEFAULT_BIN_THRESHOLD,
        boxThreshold: Float = DEFAULT_BOX_THRESHOLD,
        unclipRatio: Float = DEFAULT_UNCLIP_RATIO,
        minSizePx: Int = DEFAULT_MIN_SIZE_PX,
    ): List<NormalizedRect> {
        val total = width * height
        if (width <= 0 || height <= 0 || probMap.size < total) return emptyList()

        val visited = BooleanArray(total)
        val queue = IntArray(total)
        val boxes = mutableListOf<NormalizedRect>()
        val invW = 1f / width.toFloat()
        val invH = 1f / height.toFloat()

        for (startY in 0 until height) {
            val rowOffset = startY * width
            for (startX in 0 until width) {
                val startIdx = rowOffset + startX
                if (visited[startIdx] || probMap[startIdx] < binThreshold) continue

                var head = 0
                var tail = 0
                queue[tail++] = startIdx
                visited[startIdx] = true

                var minX = startX
                var maxX = startX
                var minY = startY
                var maxY = startY
                var scoreSum = 0f
                var pixelCount = 0

                while (head < tail) {
                    val idx = queue[head++]
                    val px = idx % width
                    val py = idx / width
                    scoreSum += probMap[idx]
                    pixelCount++

                    if (px < minX) minX = px
                    if (px > maxX) maxX = px
                    if (py < minY) minY = py
                    if (py > maxY) maxY = py

                    if (px > 0) {
                        val n = idx - 1
                        if (!visited[n] && probMap[n] >= binThreshold) {
                            visited[n] = true
                            queue[tail++] = n
                        }
                    }
                    if (px + 1 < width) {
                        val n = idx + 1
                        if (!visited[n] && probMap[n] >= binThreshold) {
                            visited[n] = true
                            queue[tail++] = n
                        }
                    }
                    if (py > 0) {
                        val n = idx - width
                        if (!visited[n] && probMap[n] >= binThreshold) {
                            visited[n] = true
                            queue[tail++] = n
                        }
                    }
                    if (py + 1 < height) {
                        val n = idx + width
                        if (!visited[n] && probMap[n] >= binThreshold) {
                            visited[n] = true
                            queue[tail++] = n
                        }
                    }
                }

                val boxW = (maxX - minX + 1).toFloat()
                val boxH = (maxY - minY + 1).toFloat()
                if (boxW < minSizePx || boxH < minSizePx) continue

                val meanScore = scoreSum / pixelCount.toFloat()
                if (meanScore < boxThreshold) continue

                // Anisotropic DBNet unclip: expand wide/short text lines modestly in Y so
                // adjacent lines in tight academic columns are never swallowed into the crop.
                val area = boxW * boxH
                val perimeter = 2f * (boxW + boxH)
                val rawExpand = if (perimeter > 0f) (area * unclipRatio) / perimeter else 0f
                val expandX = min(rawExpand, boxH * 0.9f)
                val expandY = min(rawExpand, boxH * 0.30f)

                val left = max(0f, (minX - expandX) * invW)
                val top = max(0f, (minY - expandY) * invH)
                val right = min(1f, (maxX + 1f + expandX) * invW)
                val bottom = min(1f, (maxY + 1f + expandY) * invH)

                val rect = NormalizedRect(left, top, right, bottom).clamped()
                if (rect.isValid) {
                    boxes.add(rect)
                }
            }
        }

        return sortReadingOrder(boxes)
    }

    /**
     * Sorts boxes in reading order using multi-column XY-Cut when `boxes.size >= 8`:
     * - Full-width spanning boxes (`width >= 0.48f`) split the page into vertical bands so headers
     *   stay before columns and footers stay after columns.
     * - Each non-spanning band with `>= 6` boxes builds a 200-bin horizontal coverage histogram
     *   (slightly shrunk inside each box so DBNet unclip doesn't bridge gutters) to locate up to
     *   2 vertical gutters (`x in [0.18f, 0.82f]`, coverage `<= 1`, `>= 3` boxes and `>= 0.14f`
     *   width on each side), supporting 2-column and 3-column academic papers.
     */
    fun sortReadingOrder(boxes: List<NormalizedRect>): List<NormalizedRect> {
        if (boxes.size < 8) return sortSingleColumn(boxes)

        val spanning = boxes.filter { it.width >= 0.48f }.sortedBy { it.top }
        if (spanning.isEmpty()) {
            return sortColumnBand(boxes)
        }

        val ordered = mutableListOf<NormalizedRect>()
        val remaining = boxes.filter { it.width < 0.48f }
        var bandTop = 0f

        for (span in spanning) {
            val spanMidY = (span.top + span.bottom) * 0.5f
            val above = remaining.filter { box ->
                val cy = (box.top + box.bottom) * 0.5f
                cy >= bandTop && cy < spanMidY
            }
            if (above.isNotEmpty()) {
                ordered.addAll(sortColumnBand(above))
            }
            ordered.add(span)
            bandTop = spanMidY
        }

        val below = remaining.filter { box ->
            val cy = (box.top + box.bottom) * 0.5f
            cy >= bandTop
        }
        if (below.isNotEmpty()) {
            ordered.addAll(sortColumnBand(below))
        }
        return ordered
    }

    private fun sortColumnBand(boxes: List<NormalizedRect>): List<NormalizedRect> {
        if (boxes.size < 6) return sortSingleColumn(boxes)

        val numBins = 200
        val coverage = IntArray(numBins)
        val shrink = 0.004f
        for (b in boxes) {
            val l = (b.left + shrink).coerceIn(0f, 1f)
            val r = (b.right - shrink).coerceIn(l, 1f)
            val i0 = (l * (numBins - 1)).toInt().coerceIn(0, numBins - 1)
            val i1 = (r * (numBins - 1)).toInt().coerceIn(i0, numBins - 1)
            for (i in i0..i1) {
                coverage[i]++
            }
        }

        val minBin = (0.18f * numBins).toInt()
        val maxBin = (0.82f * numBins).toInt()

        data class Gutter(val centerX: Float, val widthBins: Int, val minCov: Int)

        val gutters = mutableListOf<Gutter>()
        var bin = minBin
        while (bin <= maxBin) {
            if (coverage[bin] <= 1) {
                val start = bin
                var minCov = coverage[bin]
                while (bin <= maxBin && coverage[bin] <= 1) {
                    if (coverage[bin] < minCov) minCov = coverage[bin]
                    bin++
                }
                val end = bin - 1
                val centerX = ((start + end) * 0.5f) / (numBins - 1).toFloat()
                val leftCount = boxes.count { (it.left + it.right) * 0.5f < centerX }
                val rightCount = boxes.count { (it.left + it.right) * 0.5f >= centerX }
                if (leftCount >= 3 && rightCount >= 3) {
                    gutters.add(Gutter(centerX, end - start + 1, minCov))
                }
            } else {
                bin++
            }
        }

        if (gutters.isEmpty()) return sortSingleColumn(boxes)

        // Pick up to 2 strongest/widest gutters that leave columns at least 0.14 wide.
        val chosen = mutableListOf<Float>()
        for (g in gutters.sortedWith(compareBy<Gutter> { it.minCov }.thenByDescending { it.widthBins })) {
            if (chosen.size >= 2) break
            val boundaries = (chosen + g.centerX + listOf(0f, 1f)).sorted()
            val minSpan = boundaries.zipWithNext().minOf { (a, b) -> b - a }
            if (minSpan >= 0.14f) {
                val leftOk = boxes.count { (it.left + it.right) * 0.5f < g.centerX } >= 3
                val rightOk = boxes.count { (it.left + it.right) * 0.5f >= g.centerX } >= 3
                if (leftOk && rightOk) {
                    chosen.add(g.centerX)
                }
            }
        }

        if (chosen.isEmpty()) return sortSingleColumn(boxes)
        val sortedSplits = chosen.sorted()
        val columnCount = sortedSplits.size + 1
        val buckets = Array(columnCount) { mutableListOf<NormalizedRect>() }

        for (b in boxes) {
            val cx = (b.left + b.right) * 0.5f
            var col = 0
            while (col < sortedSplits.size && cx >= sortedSplits[col]) {
                col++
            }
            buckets[col].add(b)
        }

        return buckets.flatMap { sortSingleColumn(it) }
    }

    /**
     * Sorts boxes top-to-bottom by row band, then left-to-right within the same text line.
     */
    fun sortSingleColumn(boxes: List<NormalizedRect>): List<NormalizedRect> {
        if (boxes.size <= 1) return boxes
        val sortedByTop = boxes.sortedBy { it.top + it.bottom }
        val rows = mutableListOf<MutableList<NormalizedRect>>()

        for (box in sortedByTop) {
            val cy = (box.top + box.bottom) * 0.5f
            val targetRow = rows.firstOrNull { row ->
                val ref = row.first()
                val refCy = (ref.top + ref.bottom) * 0.5f
                val threshold = min(ref.height, box.height).coerceAtLeast(0.01f) * 0.6f
                abs(cy - refCy) <= threshold
            }
            if (targetRow != null) {
                targetRow.add(box)
            } else {
                rows.add(mutableListOf(box))
            }
        }

        return rows
            .sortedBy { row -> row.minOf { it.top } }
            .flatMap { row -> row.sortedBy { it.left } }
    }
}
