package com.folioscan.ocr

import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min

/**
 * Recognized OCR line with its normalized bounding box inside a table crop (`[0f..1f]`).
 */
data class TableOcrToken(
    val text: String,
    val rect: NormalizedRect,
)

/**
 * Pure-Kotlin decoder for `SLANet_plus` table structure recognition outputs:
 * - `fetch_name_0`: cell quad coordinates `[1, T, 8]` in padded `488x488` space
 * - `fetch_name_1`: HTML structure logits `[1, T, vocabSize]` (`0=sos`, `1..dict.size=tableDict`, `dict.size+1=eos`)
 *
 * Matches recognized OCR text lines inside the table crop into each predicted cell box by best
 * IoU / center containment / nearest center distance and emits clean HTML `<table>...</table>`.
 */
object SlaNetTableDecoder {

    /**
     * Decodes SLANet-Plus structure logits + quads and fills cells with matched [ocrTokens].
     *
     * @param structureLogits Flattened `[timeSteps * vocabSize]` logits from `fetch_name_1`.
     * @param cellQuads Flattened `[timeSteps * 8]` quads from `fetch_name_0` in padded canvas space.
     * @param timeSteps Number of decoded sequence steps `T`.
     * @param vocabSize Vocabulary dimension (typically 50 for SLANet-Plus: sos + 48 tags + eos).
     * @param tableDict HTML structure tokens parsed from `slanet_plus_table.yml` (`table_dict`).
     * @param contentWidth Scaled (unpadded) image width placed at top-left of the `canvasSize` canvas.
     * @param contentHeight Scaled (unpadded) image height placed at top-left of the `canvasSize` canvas.
     * @param ocrTokens OCR lines recognized inside the table crop in normalized `[0, 1]` coordinates.
     */
    fun decodeToHtml(
        structureLogits: FloatArray,
        cellQuads: FloatArray,
        timeSteps: Int,
        vocabSize: Int,
        tableDict: List<String>,
        contentWidth: Float,
        contentHeight: Float,
        ocrTokens: List<TableOcrToken>,
    ): String {
        if (timeSteps <= 0 || vocabSize <= 2 || tableDict.isEmpty()) {
            return fallbackGridHtml(ocrTokens)
        }

        val eosIdx = tableDict.size + 1
        val tokens = mutableListOf<String>()
        val cellBoxes = mutableListOf<NormalizedRect>()
        val cellTokenIndices = mutableListOf<Int>() // index in `tokens` where cell content goes

        val safeW = contentWidth.coerceAtLeast(1f)
        val safeH = contentHeight.coerceAtLeast(1f)

        for (t in 0 until timeSteps) {
            val rowStart = t * vocabSize
            if (rowStart + vocabSize > structureLogits.size) break
            var bestIdx = 0
            var bestVal = structureLogits[rowStart]
            for (v in 1 until vocabSize) {
                val x = structureLogits[rowStart + v]
                if (x > bestVal) {
                    bestVal = x
                    bestIdx = v
                }
            }
            if (bestIdx == 0) continue // sos
            if (bestIdx == eosIdx) break // eos

            val tagIdx = bestIdx - 1
            if (tagIdx !in tableDict.indices) continue
            val tag = tableDict[tagIdx]

            val isClosingEmptyCell = tag == "<td></td>"
            val isOpeningCellCloseBracket = tag == ">" && tokens.isNotEmpty() && isInsideOpenTd(tokens)

            if (isClosingEmptyCell) {
                val cellBox = quadToNormalizedRect(cellQuads, t, safeW, safeH)
                cellBoxes.add(cellBox)
                cellTokenIndices.add(tokens.size)
                tokens.add("<td>")
                tokens.add("</td>")
            } else {
                tokens.add(tag)
                if (isOpeningCellCloseBracket) {
                    val cellBox = quadToNormalizedRect(cellQuads, t, safeW, safeH)
                    cellBoxes.add(cellBox)
                    cellTokenIndices.add(tokens.size - 1) // insert text immediately after '>'
                }
            }
        }

        if (tokens.isEmpty() || cellBoxes.isEmpty()) {
            return fallbackGridHtml(ocrTokens)
        }

        // Assign each OCR line to the single best-matching predicted cell box.
        val cellContents = Array(cellBoxes.size) { mutableListOf<TableOcrToken>() }
        for (ocr in ocrTokens) {
            if (ocr.text.isBlank()) continue
            val matchIdx = findBestCellIndex(ocr.rect, cellBoxes)
            if (matchIdx >= 0) {
                cellContents[matchIdx].add(ocr)
            }
        }

        // Insert escaped text into the token stream from right to left so indices stay valid.
        val insertionMap = linkedMapOf<Int, MutableList<String>>()
        for (cellIdx in cellBoxes.indices) {
            val matched = cellContents[cellIdx]
            if (matched.isEmpty()) continue
            val orderedText = matched
                .sortedWith(compareBy<TableOcrToken> { it.rect.top }.thenBy { it.rect.left })
                .joinToString(" ") { escapeHtml(it.text.trim()) }
            val insertAfterIdx = cellTokenIndices[cellIdx]
            insertionMap.getOrPut(insertAfterIdx) { mutableListOf() }.add(orderedText)
        }

        val sb = StringBuilder()
        val hasOuterTable = tokens.any { it.contains("<table") }
        if (!hasOuterTable) sb.append("<table>")

        for (i in tokens.indices) {
            val tok = tokens[i]
            if (tok == "<td>" && insertionMap.containsKey(i)) {
                sb.append("<td>")
                sb.append(insertionMap[i]!!.joinToString(" "))
            } else {
                sb.append(tok)
                insertionMap[i]?.let { texts ->
                    sb.append(texts.joinToString(" "))
                }
            }
        }

        if (!hasOuterTable && !sb.contains("</table>")) {
            sb.append("</table>")
        } else if (sb.contains("<table>") && !sb.contains("</table>")) {
            sb.append("</table>")
        }
        return sb.toString().trim()
    }

    private fun isInsideOpenTd(tokens: List<String>): Boolean {
        for (i in tokens.lastIndex downTo max(0, tokens.lastIndex - 6)) {
            val t = tokens[i]
            if (t == "<td" || t.startsWith("<td ")) return true
            if (t == ">" || t.contains("</td>") || t.contains("<tr>")) return false
        }
        return false
    }

    private fun quadToNormalizedRect(
        quads: FloatArray,
        step: Int,
        contentWidth: Float,
        contentHeight: Float,
    ): NormalizedRect {
        val base = step * 8
        if (base + 7 >= quads.size) {
            return NormalizedRect(0f, 0f, 1f, 1f)
        }
        val xs = floatArrayOf(quads[base], quads[base + 2], quads[base + 4], quads[base + 6])
        val ys = floatArrayOf(quads[base + 1], quads[base + 3], quads[base + 5], quads[base + 7])

        // Handle both absolute [0..488] and already-normalized [0..1] quad exports cleanly.
        val isNormalized = xs.all { it in -0.1f..1.1f } && ys.all { it in -0.1f..1.1f }
        val left = xs.minOrNull()!! / if (isNormalized) 1f else contentWidth
        val right = xs.maxOrNull()!! / if (isNormalized) 1f else contentWidth
        val top = ys.minOrNull()!! / if (isNormalized) 1f else contentHeight
        val bottom = ys.maxOrNull()!! / if (isNormalized) 1f else contentHeight
        return NormalizedRect(left, top, right, bottom).clamped()
    }

    private fun findBestCellIndex(ocrRect: NormalizedRect, cells: List<NormalizedRect>): Int {
        val cx = (ocrRect.left + ocrRect.right) * 0.5f
        val cy = (ocrRect.top + ocrRect.bottom) * 0.5f

        var bestIoU = 0f
        var bestIoUIdx = -1
        for (i in cells.indices) {
            val c = cells[i]
            val ix = max(0f, min(ocrRect.right, c.right) - max(ocrRect.left, c.left))
            val iy = max(0f, min(ocrRect.bottom, c.bottom) - max(ocrRect.top, c.top))
            val inter = ix * iy
            if (inter > 0f) {
                val union = ocrRect.area + c.area - inter
                val iou = if (union > 0f) inter / union else 0f
                val centerBonus = if (cx in c.left..c.right && cy in c.top..c.bottom) 0.5f else 0f
                val score = iou + centerBonus
                if (score > bestIoU) {
                    bestIoU = score
                    bestIoUIdx = i
                }
            }
        }
        if (bestIoUIdx >= 0) return bestIoUIdx

        // Fallback to nearest cell center when predicted quad slightly misses line baseline.
        var bestDist = Float.POSITIVE_INFINITY
        var bestDistIdx = -1
        for (i in cells.indices) {
            val c = cells[i]
            val ccx = (c.left + c.right) * 0.5f
            val ccy = (c.top + c.bottom) * 0.5f
            val d = hypot(cx - ccx, cy - ccy)
            if (d < bestDist) {
                bestDist = d
                bestDistIdx = i
            }
        }
        return bestDistIdx
    }

    private fun fallbackGridHtml(ocrTokens: List<TableOcrToken>): String {
        if (ocrTokens.isEmpty()) return "<table><tr><td></td></tr></table>"
        val sorted = ocrTokens.sortedWith(compareBy<TableOcrToken> { it.rect.top }.thenBy { it.rect.left })
        val rows = mutableListOf<MutableList<TableOcrToken>>()
        for (tok in sorted) {
            val cy = (tok.rect.top + tok.rect.bottom) * 0.5f
            val row = rows.firstOrNull { existing ->
                val ref = existing.first()
                val refCy = (ref.rect.top + ref.rect.bottom) * 0.5f
                kotlin.math.abs(cy - refCy) <= min(ref.rect.height, tok.rect.height).coerceAtLeast(0.02f) * 0.6f
            }
            if (row != null) row.add(tok) else rows.add(mutableListOf(tok))
        }
        val sb = StringBuilder("<table><tbody>")
        for (row in rows) {
            sb.append("<tr>")
            for (cell in row.sortedBy { it.rect.left }) {
                sb.append("<td>").append(escapeHtml(cell.text.trim())).append("</td>")
            }
            sb.append("</tr>")
        }
        sb.append("</tbody></table>")
        return sb.toString()
    }

    private fun escapeHtml(text: String): String = text
        .replace("&", "&amp;")
        .replace("<", "&lt;")
        .replace(">", "&gt;")
}
