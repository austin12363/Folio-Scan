package com.folioscan.ocr

/**
 * Pure-Kotlin post-processor for `PP-DocLayout_plus-L` `[N, 6]` bounding box outputs:
 * `[classId, score, x1, y1, x2, y2]`.
 *
 * Converts pixel-space coordinates (against `origWidth x origHeight`) or already-normalized
 * `[0, 1]` boxes into clamped [DetectedRegion] instances sorted in top-to-bottom reading order.
 */
object DocLayoutPostProcessor {

    const val DEFAULT_SCORE_THRESHOLD = 0.45f

    /**
     * Parses flattened `[count * 6]` or `Array<FloatArray>` rows into ordered [DetectedRegion]s.
     */
    fun parseBoxes(
        rows: Array<FloatArray>,
        origWidth: Int,
        origHeight: Int,
        labels: List<String>,
        scoreThreshold: Float = DEFAULT_SCORE_THRESHOLD,
    ): List<DetectedRegion> {
        val safeW = origWidth.coerceAtLeast(1).toFloat()
        val safeH = origHeight.coerceAtLeast(1).toFloat()
        val candidates = mutableListOf<DetectedRegion>()

        for (row in rows) {
            if (row.size < 6) continue
            val classId = row[0].toInt()
            val score = row[1]
            if (score < scoreThreshold) continue

            val rawX1 = row[2]
            val rawY1 = row[3]
            val rawX2 = row[4]
            val rawY2 = row[5]
            val isNormalized = rawX2 <= 1.05f && rawY2 <= 1.05f && rawX1 >= -0.05f && rawY1 >= -0.05f
            val rect = NormalizedRect(
                left = if (isNormalized) rawX1 else rawX1 / safeW,
                top = if (isNormalized) rawY1 else rawY1 / safeH,
                right = if (isNormalized) rawX2 else rawX2 / safeW,
                bottom = if (isNormalized) rawY2 else rawY2 / safeH,
            ).clamped()
            if (!rect.isValid || rect.area < 0.001f) continue

            val rawLabel = labels.getOrNull(classId)?.lowercase()?.trim().orEmpty()
            val regionType = mapLabelToRegionType(rawLabel, classId)
            val displayLabel = formatDisplayLabel(rawLabel, regionType)

            candidates.add(
                DetectedRegion(
                    index = 0,
                    code = "01",
                    label = displayLabel,
                    type = regionType,
                    rect = rect,
                    confidence = score.coerceIn(0f, 1f),
                ),
            )
        }

        // Sort top-to-bottom, left-to-right for single/multi-column readability.
        return candidates
            .sortedWith(compareBy<DetectedRegion> { it.rect.top }.thenBy { it.rect.left })
            .mapIndexed { idx, region ->
                region.copy(index = idx, code = "%02d".format(idx + 1))
            }
    }

    /**
     * Convenience overload accepting a flat `[count * 6]` float buffer.
     */
    fun parseFlatBoxes(
        flat: FloatArray,
        origWidth: Int,
        origHeight: Int,
        labels: List<String>,
        scoreThreshold: Float = DEFAULT_SCORE_THRESHOLD,
    ): List<DetectedRegion> {
        val count = flat.size / 6
        if (count <= 0) return emptyList()
        val rows = Array(count) { i ->
            FloatArray(6) { j -> flat[i * 6 + j] }
        }
        return parseBoxes(rows, origWidth, origHeight, labels, scoreThreshold)
    }

    internal fun mapLabelToRegionType(label: String, classId: Int): OcrRegionType {
        if (label.isNotEmpty()) {
            return when {
                "table" in label -> OcrRegionType.TABLE
                "formula" in label || "equation" in label -> OcrRegionType.EQUATION
                "title" in label || "heading" in label || "abstract" in label -> OcrRegionType.HEADING
                "image" in label || "figure" in label || "chart" in label || "seal" in label -> OcrRegionType.FIGURE
                "emphasis" in label -> OcrRegionType.EMPHASIS
                else -> OcrRegionType.TEXT
            }
        }
        // Fallback matching default PP-DocLayout_plus-L class ordering when YAML is missing.
        return when (classId) {
            0, 6 -> OcrRegionType.HEADING // paragraph_title, doc_title
            8 -> OcrRegionType.TABLE      // table
            5, 14 -> OcrRegionType.EQUATION // display_formula, inline_formula
            1, 4, 7, 13 -> OcrRegionType.FIGURE // image, chart, seal
            else -> OcrRegionType.TEXT
        }
    }

    private fun formatDisplayLabel(rawLabel: String, type: OcrRegionType): String = when (type) {
        OcrRegionType.HEADING -> if ("doc_title" in rawLabel) "Title (H1)" else "Heading"
        OcrRegionType.TABLE -> "Table"
        OcrRegionType.EQUATION -> "Formula"
        OcrRegionType.FIGURE -> if ("chart" in rawLabel) "Chart" else "Figure"
        OcrRegionType.EMPHASIS -> "Bold / Italic"
        OcrRegionType.TEXT -> "Text Block"
    }
}
