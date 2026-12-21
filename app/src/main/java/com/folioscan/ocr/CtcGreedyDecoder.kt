package com.folioscan.ocr

import kotlin.math.abs
import kotlin.math.exp

/**
 * Decoded single text line from `PP-OCRv5_mobile_rec`.
 */
data class DecodedLine(
    val text: String,
    val confidence: Float,
)

/**
 * Pure-Kotlin CTC greedy decoder for `PP-OCRv5_mobile_rec` plus 180° orientation helper
 * for `PP-LCNet_x0_25_textline_ori`.
 */
object CtcGreedyDecoder {

    const val DEFAULT_ROTATE_180_THRESHOLD = 0.85f

    /**
     * Decodes a `[T, vocabSize]` logit or probability matrix where:
     * - index `0` is the CTC blank token
     * - indices `1..dict.size` map to `dict[idx - 1]`
     * - index `dict.size + 1` maps to space `" "` (PaddleOCR `use_space_char: true`)
     */
    fun decode(
        logits: FloatArray,
        timeSteps: Int,
        vocabSize: Int,
        dict: List<String>,
    ): DecodedLine {
        if (timeSteps <= 0 || vocabSize <= 0 || logits.size < timeSteps * vocabSize) {
            return DecodedLine(text = "", confidence = 0f)
        }

        val sb = StringBuilder()
        var prevIdx = -1
        var confSum = 0f
        var keptCount = 0

        for (t in 0 until timeSteps) {
            val rowStart = t * vocabSize
            var bestIdx = 0
            var bestVal = logits[rowStart]
            var minVal = bestVal
            var sum = bestVal

            for (v in 1 until vocabSize) {
                val x = logits[rowStart + v]
                sum += x
                if (x < minVal) minVal = x
                if (x > bestVal) {
                    bestVal = x
                    bestIdx = v
                }
            }

            if (bestIdx != 0 && bestIdx != prevIdx) {
                val ch = when {
                    bestIdx in 1..dict.size -> dict[bestIdx - 1]
                    bestIdx == dict.size + 1 -> " "
                    else -> ""
                }
                if (ch.isNotEmpty()) {
                    sb.append(ch)
                    val prob = if (minVal >= -0.001f && bestVal <= 1.001f && abs(sum - 1f) < 0.02f) {
                        bestVal.coerceIn(0f, 1f)
                    } else {
                        // Numerically stable softmax probability for the argmax class.
                        var expSum = 0.0
                        for (v in 0 until vocabSize) {
                            expSum += exp((logits[rowStart + v] - bestVal).toDouble())
                        }
                        if (expSum > 0.0) (1.0 / expSum).toFloat() else 0f
                    }
                    confSum += prob
                    keptCount++
                }
            }
            prevIdx = bestIdx
        }

        val avgConf = if (keptCount > 0) confSum / keptCount.toFloat() else 0f
        return DecodedLine(text = sb.toString().trim(), confidence = avgConf)
    }

    /**
     * Convenience overload for `Array<FloatArray>` shape `[T][vocabSize]`.
     */
    fun decode(
        steps: Array<FloatArray>,
        dict: List<String>,
    ): DecodedLine {
        if (steps.isEmpty() || steps[0].isEmpty()) return DecodedLine("", 0f)
        val t = steps.size
        val c = steps[0].size
        val flat = FloatArray(t * c)
        for (i in 0 until t) {
            System.arraycopy(steps[i], 0, flat, i * c, minOf(c, steps[i].size))
        }
        return decode(flat, t, c, dict)
    }

    /**
     * Evaluates `PP-LCNet_x0_25_textline_ori` output `[1, 2]` (`[p_0deg, p_180deg]`).
     * Returns true when the 180° orientation probability exceeds [threshold].
     */
    fun shouldRotate180(
        oriLogits: FloatArray,
        threshold: Float = DEFAULT_ROTATE_180_THRESHOLD,
    ): Boolean {
        if (oriLogits.size < 2) return false
        val l0 = oriLogits[0]
        val l1 = oriLogits[1]
        val prob180 = if (l0 in 0f..1f && l1 in 0f..1f && abs((l0 + l1) - 1f) < 0.02f) {
            l1
        } else {
            val m = maxOf(l0, l1)
            val e0 = exp((l0 - m).toDouble())
            val e1 = exp((l1 - m).toDouble())
            (e1 / (e0 + e1)).toFloat()
        }
        return prob180 > threshold
    }
}
