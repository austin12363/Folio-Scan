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

                // DBNet unclip expansion along all 4 sides using bounding box area/perimeter.
                val area = boxW * boxH
                val perimeter = 2f * (boxW + boxH)
                val expand = if (perimeter > 0f) (area * unclipRatio) / perimeter else 0f

                val left = max(0f, (minX - expand) * invW)
                val top = max(0f, (minY - expand) * invH)
                val right = min(1f, (maxX + 1f + expand) * invW)
                val bottom = min(1f, (maxY + 1f + expand) * invH)

                val rect = NormalizedRect(left, top, right, bottom).clamped()
                if (rect.isValid) {
                    boxes.add(rect)
                }
            }
        }

        return sortReadingOrder(boxes)
    }

    /**
     * Sorts boxes top-to-bottom by row band, then left-to-right within the same text line.
     */
    fun sortReadingOrder(boxes: List<NormalizedRect>): List<NormalizedRect> {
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
