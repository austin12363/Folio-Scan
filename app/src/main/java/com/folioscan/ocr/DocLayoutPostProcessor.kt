package com.folioscan.ocr

import com.folioscan.imaging.NormPoint
import com.folioscan.imaging.QuadGeometry
import com.folioscan.imaging.QuadPoints
import java.util.PriorityQueue
import kotlin.math.exp
import kotlin.math.max
import kotlin.math.min

/**
 * Pure-Kotlin post-processor for **`PP-DocLayoutV4`** ONNX outputs (verified schema #77/#80):
 * - `fetch_name_0`: `FLOAT [300, 10]` — `[classId, score, x1, y1, x2, y2, x3, y3, x4, y4]`
 *   in original pixel coordinates (`TL, TR, BR, BL`).
 * - `fetch_name_1`: `INT32 [1]` — valid detection count.
 * - `fetch_name_2`: `INT64 [1, 300]` — query index (`qi`) of each row.
 * - `fetch_name_3`: `FLOAT [1, 300, 300]` — relative order logits (`rel_logits`).
 * - `fetch_name_4`: `FLOAT [1, 300, 300]` — ROOR precedence logits (`roor_logits`).
 *
 * Implements PaddleX D²RO reading order reconstruction (`computeReadingOrder`), class/same-box
 * NMS (`iouSame = 0.6f`, `iouDiff = 0.92f`), all 25 `PP-DocLayoutV4` class mappings, and legacy
 * `[N, 6]` / `[N, 7]` / `[N, 11]` tensor fallbacks.
 */
object DocLayoutPostProcessor {

    const val DEFAULT_SCORE_THRESHOLD = 0.45f
    const val NMS_IOU_SAME_CLASS = 0.60f
    const val NMS_IOU_DIFF_CLASS = 0.92f

    val DEFAULT_V4_LABELS: List<String> = listOf(
        "abstract",
        "algorithm",
        "aside_text",
        "chart",
        "content",
        "display_formula",
        "doc_title",
        "figure_title",
        "footer",
        "footer_image",
        "footnote",
        "formula_number",
        "header",
        "header_image",
        "image",
        "inline_formula",
        "number",
        "paragraph_title",
        "reference",
        "reference_content",
        "seal",
        "table",
        "text",
        "vertical_text",
        "vision_footnote",
    )

    private data class CandidateBox(
        val rowIndex: Int,
        val queryIndex: Int,
        val classId: Int,
        val score: Float,
        val rect: NormalizedRect,
        val quad: QuadPoints?,
        val explicitOrder: Float?,
        val type: OcrRegionType,
        val displayLabel: String,
    )

    /**
     * Full `PP-DocLayoutV4` parser consuming `fetch_name_0..4` with NMS and D²RO reading order.
     */
    fun parseDocLayoutV4(
        rowsFlat: FloatArray,
        rowCount: Int,
        queryIndices: LongArray? = null,
        relLogits: FloatArray? = null,
        roorLogits: FloatArray? = null,
        nQueries: Int = 300,
        origWidth: Int,
        origHeight: Int,
        labels: List<String> = DEFAULT_V4_LABELS,
        scoreThreshold: Float = DEFAULT_SCORE_THRESHOLD,
        iouSame: Float = NMS_IOU_SAME_CLASS,
        iouDiff: Float = NMS_IOU_DIFF_CLASS,
    ): List<DetectedRegion> {
        val safeRows = min(rowCount.coerceAtLeast(0), rowsFlat.size / 10)
        if (safeRows <= 0) return emptyList()
        val effectiveLabels = labels.ifEmpty { DEFAULT_V4_LABELS }
        val safeW = origWidth.coerceAtLeast(1).toFloat()
        val safeH = origHeight.coerceAtLeast(1).toFloat()

        val rawCandidates = mutableListOf<CandidateBox>()
        for (r in 0 until safeRows) {
            val base = r * 10
            val classId = rowsFlat[base].toInt()
            val score = rowsFlat[base + 1]
            if (score < scoreThreshold) continue

            val quad = extractQuadFromCoords(rowsFlat, base + 2, safeW, safeH)
            val rect = quadToRect(quad)
            if (!rect.isValid || rect.area < 0.0008f) continue

            val rawLabel = effectiveLabels.getOrNull(classId)?.lowercase()?.trim().orEmpty()
            val type = mapLabelToRegionType(rawLabel, classId)
            val qi = queryIndices?.getOrNull(r)?.toInt() ?: r

            rawCandidates.add(
                CandidateBox(
                    rowIndex = r,
                    queryIndex = qi,
                    classId = classId,
                    score = score.coerceIn(0f, 1f),
                    rect = rect,
                    quad = quad,
                    explicitOrder = null,
                    type = type,
                    displayLabel = formatDisplayLabel(rawLabel, type),
                ),
            )
        }

        if (rawCandidates.isEmpty()) return emptyList()
        val deduped = applyNms(rawCandidates, iouSame, iouDiff)

        // Apply PaddleX D²RO reading order when relation/ROOR matrices are present.
        val ordered = if (relLogits != null && roorLogits != null &&
            nQueries > 0 &&
            relLogits.size >= nQueries * nQueries &&
            roorLogits.size >= nQueries * nQueries
        ) {
            val activeQi = IntArray(deduped.size) { deduped[it].queryIndex }
            val orderIndices = computeReadingOrder(
                qi = activeQi,
                relLogits = relLogits,
                roorLogits = roorLogits,
                nQueries = nQueries,
            )
            orderIndices.map { deduped[it] }
        } else {
            deduped.sortedWith(compareBy<CandidateBox> { it.rect.top }.thenBy { it.rect.left })
        }

        return ordered.mapIndexed { idx, c ->
            DetectedRegion(
                index = idx,
                code = "%02d".format(idx + 1),
                label = c.displayLabel,
                type = c.type,
                rect = c.rect,
                confidence = c.score,
                quad = c.quad,
            )
        }
    }

    /**
     * Computes PaddleX D²RO reading order over the subset of active detections identified by [qi]:
     * 1. Build candidate directed precedence edges `(u -> v)` where `roorLogits[qi[u], qi[v]] > 0`.
     * 2. Remove cycles by iteratively dropping the weakest positive edge involved in a cycle.
     * 3. Find connected components over the undirected edge view.
     * 4. Compute numerically-stable sigmoid column sums of `relLogits` as `nodeVotes`.
     * 5. Topologically sort nodes inside each component using ascending `nodeVotes` tie-breaker.
     * 6. Order components by ascending mean `nodeVotes`.
     *
     * Returns permutation indices into `0 until qi.size`.
     */
    fun computeReadingOrder(
        qi: IntArray,
        relLogits: FloatArray,
        roorLogits: FloatArray,
        nQueries: Int,
    ): List<Int> {
        val m = qi.size
        if (m <= 1) return List(m) { it }
        if (nQueries <= 0 || relLogits.size < nQueries * nQueries || roorLogits.size < nQueries * nQueries) {
            return List(m) { it }
        }

        // Validate indices stay within matrix bounds.
        if (qi.any { it !in 0 until nQueries }) {
            return List(m) { it }
        }

        // 1. Collect candidate directed edges from ROOR precedence logits.
        val adj = Array(m) { mutableSetOf<Int>() }
        val edgeWeights = HashMap<Long, Float>()
        fun edgeKey(u: Int, v: Int): Long = (u.toLong() shl 32) or (v.toLong() and 0xFFFFFFFFL)

        for (u in 0 until m) {
            val qu = qi[u]
            val rowOff = qu * nQueries
            for (v in 0 until m) {
                if (u == v) continue
                val qv = qi[v]
                val w = roorLogits[rowOff + qv]
                if (w > 0f) {
                    adj[u].add(v)
                    edgeWeights[edgeKey(u, v)] = w
                }
            }
        }

        // 2. Greedy cycle removal: drop the lowest-weight edge inside any detected cycle.
        while (true) {
            val cycleEdge = findWeakestEdgeInCycle(adj, edgeWeights) ?: break
            adj[cycleEdge.first].remove(cycleEdge.second)
            edgeWeights.remove(edgeKey(cycleEdge.first, cycleEdge.second))
        }

        // 3. Connected components (undirected view over surviving DAG edges).
        val undirected = Array(m) { mutableSetOf<Int>() }
        for (u in 0 until m) {
            for (v in adj[u]) {
                undirected[u].add(v)
                undirected[v].add(u)
            }
        }
        val visited = BooleanArray(m)
        val components = mutableListOf<List<Int>>()
        val queue = ArrayDeque<Int>()
        for (start in 0 until m) {
            if (visited[start]) continue
            val comp = mutableListOf<Int>()
            visited[start] = true
            queue.add(start)
            while (queue.isNotEmpty()) {
                val u = queue.removeFirst()
                comp.add(u)
                for (nxt in undirected[u]) {
                    if (!visited[nxt]) {
                        visited[nxt] = true
                        queue.add(nxt)
                    }
                }
            }
            components.add(comp)
        }

        // 4. Column sums of numerically-stable sigmoid(relLogits[qi[i], qi[j]]) -> nodeVotes[j].
        val nodeVotes = DoubleArray(m)
        for (i in 0 until m) {
            val rowOff = qi[i] * nQueries
            for (j in 0 until m) {
                if (i == j) continue
                nodeVotes[j] += stableSigmoid(relLogits[rowOff + qi[j]])
            }
        }

        // 5. Topological sort within each component using ascending nodeVotes tie-breaker.
        val sortedComponents = components.map { comp ->
            val compSet = comp.toSet()
            val indegree = HashMap<Int, Int>(comp.size)
            for (node in comp) indegree[node] = 0
            for (u in comp) {
                for (v in adj[u]) {
                    if (v in compSet) {
                        indegree[v] = (indegree[v] ?: 0) + 1
                    }
                }
            }
            val pq = PriorityQueue<Int>(compareBy<Int> { nodeVotes[it] }.thenBy { it })
            for (node in comp) {
                if ((indegree[node] ?: 0) == 0) pq.add(node)
            }
            val topo = mutableListOf<Int>()
            while (pq.isNotEmpty()) {
                val u = pq.poll()!!
                topo.add(u)
                for (v in adj[u]) {
                    if (v !in compSet) continue
                    val nextDeg = (indegree[v] ?: 1) - 1
                    indegree[v] = nextDeg
                    if (nextDeg == 0) pq.add(v)
                }
            }
            // Append any nodes left over (defensive; DAG already ensured above).
            if (topo.size < comp.size) {
                comp.filter { it !in topo }.sortedBy { nodeVotes[it] }.forEach { topo.add(it) }
            }
            val meanVote = comp.sumOf { nodeVotes[it] } / comp.size.toDouble()
            meanVote to topo
        }

        // 6. Sort components by ascending mean nodeVotes.
        return sortedComponents
            .sortedBy { it.first }
            .flatMap { it.second }
    }

    private fun findWeakestEdgeInCycle(
        adj: Array<MutableSet<Int>>,
        edgeWeights: Map<Long, Float>,
    ): Pair<Int, Int>? {
        val n = adj.size
        val state = IntArray(n) // 0=unvisited, 1=visiting, 2=done
        val stack = mutableListOf<Int>()

        fun edgeKey(u: Int, v: Int): Long = (u.toLong() shl 32) or (v.toLong() and 0xFFFFFFFFL)

        fun dfs(u: Int): Pair<Int, Int>? {
            state[u] = 1
            stack.add(u)
            for (v in adj[u]) {
                if (state[v] == 1) {
                    // Found cycle starting at index of v in stack.
                    val startIdx = stack.indexOf(v)
                    var weakestU = u
                    var weakestV = v
                    var weakestW = edgeWeights[edgeKey(u, v)] ?: Float.POSITIVE_INFINITY
                    for (i in startIdx until stack.size - 1) {
                        val a = stack[i]
                        val b = stack[i + 1]
                        val w = edgeWeights[edgeKey(a, b)] ?: Float.POSITIVE_INFINITY
                        if (w < weakestW) {
                            weakestW = w
                            weakestU = a
                            weakestV = b
                        }
                    }
                    return weakestU to weakestV
                }
                if (state[v] == 0) {
                    val found = dfs(v)
                    if (found != null) return found
                }
            }
            stack.removeAt(stack.lastIndex)
            state[u] = 2
            return null
        }

        for (i in 0 until n) {
            if (state[i] == 0) {
                val found = dfs(i)
                if (found != null) return found
            }
        }
        return null
    }

    private fun stableSigmoid(x: Float): Double {
        val d = x.toDouble()
        return if (d >= 0.0) {
            1.0 / (1.0 + exp(-d))
        } else {
            val e = exp(d)
            e / (1.0 + e)
        }
    }

    /**
     * Unified tensor parser supporting `[N, 11]` (V4 quads + order), `[N, 10]` (V4 quads),
     * `[N, 7]` (bbox + order), and `[N, 6]` (legacy bbox).
     */
    fun parseTensor(
        flat: FloatArray,
        shape: LongArray,
        origWidth: Int,
        origHeight: Int,
        labels: List<String> = DEFAULT_V4_LABELS,
        scoreThreshold: Float = DEFAULT_SCORE_THRESHOLD,
    ): List<DetectedRegion> {
        val cols = when {
            shape.size >= 2 -> shape.last().toInt()
            flat.size % 11 == 0 && flat.isNotEmpty() -> 11
            flat.size % 10 == 0 && flat.isNotEmpty() -> 10
            flat.size % 7 == 0 && flat.isNotEmpty() -> 7
            else -> 6
        }
        if (cols !in listOf(6, 7, 10, 11)) return emptyList()
        val count = flat.size / cols
        if (count <= 0) return emptyList()

        if (cols == 10) {
            return parseDocLayoutV4(
                rowsFlat = flat,
                rowCount = count,
                origWidth = origWidth,
                origHeight = origHeight,
                labels = labels,
                scoreThreshold = scoreThreshold,
            )
        }

        val effectiveLabels = labels.ifEmpty { DEFAULT_V4_LABELS }
        val safeW = origWidth.coerceAtLeast(1).toFloat()
        val safeH = origHeight.coerceAtLeast(1).toFloat()
        val candidates = mutableListOf<CandidateBox>()

        for (r in 0 until count) {
            val base = r * cols
            val classId = flat[base].toInt()
            val score = flat[base + 1]
            if (score < scoreThreshold) continue

            val quad: QuadPoints?
            val rect: NormalizedRect
            val explicitOrder: Float?

            when (cols) {
                11 -> {
                    quad = extractQuadFromCoords(flat, base + 2, safeW, safeH)
                    rect = quadToRect(quad)
                    explicitOrder = flat[base + 10]
                }
                7 -> {
                    quad = null
                    rect = extractRectFromCoords(flat, base + 2, safeW, safeH)
                    explicitOrder = flat[base + 6]
                }
                else -> {
                    quad = null
                    rect = extractRectFromCoords(flat, base + 2, safeW, safeH)
                    explicitOrder = null
                }
            }

            if (!rect.isValid || rect.area < 0.0008f) continue
            val rawLabel = effectiveLabels.getOrNull(classId)?.lowercase()?.trim().orEmpty()
            val type = mapLabelToRegionType(rawLabel, classId)
            candidates.add(
                CandidateBox(
                    rowIndex = r,
                    queryIndex = r,
                    classId = classId,
                    score = score.coerceIn(0f, 1f),
                    rect = rect,
                    quad = quad,
                    explicitOrder = explicitOrder,
                    type = type,
                    displayLabel = formatDisplayLabel(rawLabel, type),
                ),
            )
        }

        val deduped = applyNms(candidates, NMS_IOU_SAME_CLASS, NMS_IOU_DIFF_CLASS)
        val hasOrder = deduped.all { it.explicitOrder != null }
        val sorted = if (hasOrder) {
            deduped.sortedWith(compareBy<CandidateBox> { it.explicitOrder!! }.thenBy { it.rect.top })
        } else {
            deduped.sortedWith(compareBy<CandidateBox> { it.rect.top }.thenBy { it.rect.left })
        }

        return sorted.mapIndexed { idx, c ->
            DetectedRegion(
                index = idx,
                code = "%02d".format(idx + 1),
                label = c.displayLabel,
                type = c.type,
                rect = c.rect,
                confidence = c.score,
                quad = c.quad,
            )
        }
    }

    /** Backwards-compatible helper for `[N, 6]` float row arrays. */
    fun parseBoxes(
        rows: Array<FloatArray>,
        origWidth: Int,
        origHeight: Int,
        labels: List<String> = DEFAULT_V4_LABELS,
        scoreThreshold: Float = DEFAULT_SCORE_THRESHOLD,
    ): List<DetectedRegion> {
        if (rows.isEmpty() || rows[0].size < 6) return emptyList()
        val cols = rows[0].size
        val flat = FloatArray(rows.size * cols)
        for (r in rows.indices) {
            val row = rows[r]
            System.arraycopy(row, 0, flat, r * cols, min(cols, row.size))
        }
        return parseTensor(
            flat = flat,
            shape = longArrayOf(rows.size.toLong(), cols.toLong()),
            origWidth = origWidth,
            origHeight = origHeight,
            labels = labels,
            scoreThreshold = scoreThreshold,
        )
    }

    /** Backwards-compatible helper for flat `[count * 6]` buffers. */
    fun parseFlatBoxes(
        flat: FloatArray,
        origWidth: Int,
        origHeight: Int,
        labels: List<String> = DEFAULT_V4_LABELS,
        scoreThreshold: Float = DEFAULT_SCORE_THRESHOLD,
    ): List<DetectedRegion> = parseTensor(
        flat = flat,
        shape = longArrayOf((flat.size / 6).toLong(), 6L),
        origWidth = origWidth,
        origHeight = origHeight,
        labels = labels,
        scoreThreshold = scoreThreshold,
    )

    private fun applyNms(
        candidates: List<CandidateBox>,
        iouSame: Float,
        iouDiff: Float,
    ): List<CandidateBox> {
        val sorted = candidates.sortedByDescending { it.score }
        val kept = mutableListOf<CandidateBox>()
        for (c in sorted) {
            val suppressed = kept.any { existing ->
                val iou = computeIoU(c.rect, existing.rect)
                if (c.classId == existing.classId) iou > iouSame else iou > iouDiff
            }
            if (!suppressed) kept.add(c)
        }
        return kept
    }

    private fun computeIoU(a: NormalizedRect, b: NormalizedRect): Float {
        val ix = max(0f, min(a.right, b.right) - max(a.left, b.left))
        val iy = max(0f, min(a.bottom, b.bottom) - max(a.top, b.top))
        val inter = ix * iy
        if (inter <= 0f) return 0f
        val union = a.area + b.area - inter
        return if (union > 0f) inter / union else 0f
    }

    private fun extractQuadFromCoords(
        flat: FloatArray,
        offset: Int,
        origW: Float,
        origH: Float,
    ): QuadPoints {
        val xs = floatArrayOf(flat[offset], flat[offset + 2], flat[offset + 4], flat[offset + 6])
        val ys = floatArrayOf(flat[offset + 1], flat[offset + 3], flat[offset + 5], flat[offset + 7])
        val isNormalized = xs.all { it in -0.05f..1.05f } && ys.all { it in -0.05f..1.05f }
        val pts = (0 until 4).map { i ->
            NormPoint(
                x = if (isNormalized) xs[i] else xs[i] / origW,
                y = if (isNormalized) ys[i] else ys[i] / origH,
            ).clamped()
        }
        return QuadGeometry.orderCorners(pts)
    }

    private fun extractRectFromCoords(
        flat: FloatArray,
        offset: Int,
        origW: Float,
        origH: Float,
    ): NormalizedRect {
        val x1 = flat[offset]
        val y1 = flat[offset + 1]
        val x2 = flat[offset + 2]
        val y2 = flat[offset + 3]
        val isNormalized = x2 <= 1.05f && y2 <= 1.05f && x1 >= -0.05f && y1 >= -0.05f
        return NormalizedRect(
            left = if (isNormalized) x1 else x1 / origW,
            top = if (isNormalized) y1 else y1 / origH,
            right = if (isNormalized) x2 else x2 / origW,
            bottom = if (isNormalized) y2 else y2 / origH,
        ).clamped()
    }

    private fun quadToRect(quad: QuadPoints): NormalizedRect {
        val pts = quad.asList()
        return NormalizedRect(
            left = pts.minOf { it.x },
            top = pts.minOf { it.y },
            right = pts.maxOf { it.x },
            bottom = pts.maxOf { it.y },
        ).clamped()
    }

    internal fun mapLabelToRegionType(label: String, classId: Int): OcrRegionType {
        if (label.isNotEmpty()) {
            return when {
                "chart" in label -> OcrRegionType.CHART
                "seal" in label -> OcrRegionType.SEAL
                "table" in label -> OcrRegionType.TABLE
                "formula" in label || "equation" in label -> OcrRegionType.EQUATION
                "title" in label || "heading" in label || "abstract" in label -> OcrRegionType.HEADING
                "image" in label || "figure" in label -> OcrRegionType.FIGURE
                "emphasis" in label -> OcrRegionType.EMPHASIS
                else -> OcrRegionType.TEXT
            }
        }
        return when (classId) {
            0, 6, 17 -> OcrRegionType.HEADING
            3 -> OcrRegionType.CHART
            5, 15 -> OcrRegionType.EQUATION
            9, 13, 14 -> OcrRegionType.FIGURE
            20 -> OcrRegionType.SEAL
            21 -> OcrRegionType.TABLE
            else -> OcrRegionType.TEXT
        }
    }

    private fun formatDisplayLabel(rawLabel: String, type: OcrRegionType): String = when (type) {
        OcrRegionType.HEADING -> when {
            "doc_title" in rawLabel -> "Title"
            "abstract" in rawLabel -> "Abstract"
            "figure_title" in rawLabel -> "Caption"
            else -> "Heading"
        }
        OcrRegionType.TABLE -> "Table"
        OcrRegionType.EQUATION -> "Formula"
        OcrRegionType.CHART -> "Chart"
        OcrRegionType.SEAL -> "Seal"
        OcrRegionType.FIGURE -> "Figure"
        OcrRegionType.EMPHASIS -> "Emphasis"
        OcrRegionType.TEXT -> when {
            "header" in rawLabel -> "Header"
            "footer" in rawLabel -> "Footer"
            "footnote" in rawLabel -> "Footnote"
            "algorithm" in rawLabel -> "Algorithm"
            "reference" in rawLabel -> "Reference"
            else -> "Text"
        }
    }
}
