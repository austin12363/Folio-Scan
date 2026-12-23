package com.folioscan.ocr

import ai.onnxruntime.OnnxTensor
import ai.onnxruntime.OnnxValue
import ai.onnxruntime.OrtEnvironment
import ai.onnxruntime.OrtException
import ai.onnxruntime.OrtSession
import android.graphics.Bitmap
import com.folioscan.data.models.ModelCatalog
import java.io.File
import java.nio.FloatBuffer
import java.nio.IntBuffer
import java.nio.LongBuffer

sealed class OnnxInferenceResult<out T> {
    data class Success<T>(val value: T) : OnnxInferenceResult<T>()
    data class Unavailable(val status: OcrEngineStatus, val reason: String) : OnnxInferenceResult<Nothing>()
    data class Error(val reason: String) : OnnxInferenceResult<Nothing>()
}

/**
 * Pure-Kotlin tensor preprocessing helper for **`PP-DocLayoutV4`** ONNX input.
 */
object PaddleTensorPreprocessor {
    /**
     * Converts packed ARGB pixels into planar NCHW `[1, 3, H, W]` in **RGB** order
     * normalized to `[0, 1]` (`mean=0, std=1`, verified on `PP-DocLayoutV4_onnx`).
     */
    fun argbToRgbUnitNchw(argb: IntArray, width: Int, height: Int): FloatArray {
        val planeSize = width * height
        require(argb.size == planeSize) { "Expected $planeSize pixels, got ${argb.size}" }
        val output = FloatArray(3 * planeSize)
        val inv255 = 1f / 255f
        for (i in 0 until planeSize) {
            val c = argb[i]
            output[i] = ((c ushr 16) and 0xFF) * inv255
            output[planeSize + i] = ((c ushr 8) and 0xFF) * inv255
            output[2 * planeSize + i] = (c and 0xFF) * inv255
        }
        return output
    }
}

/**
 * ONNX Runtime Mobile wrapper for **`PP-DocLayoutV4`** (`pp_doclayout_v4.onnx`).
 *
 * Verified schema (#77/#80):
 * - Inputs: `im_shape [1,2]` (`[800,800]`), `image [1,3,800,800]` RGB `[0,1]`, `scale_factor [1,2]` (`[800/H,800/W]`)
 * - Outputs: `fetch_name_0 [300,10]` (quads in orig pixel coords), `fetch_name_1 [1]` (count),
 *   `fetch_name_2 [1,300]` (query indices), `fetch_name_3 [1,300,300]` (rel_logits),
 *   `fetch_name_4 [1,300,300]` (roor_logits).
 */
class PaddleOnnxRuntime {

    private var env: OrtEnvironment? = null
    private val sessions = LinkedHashMap<String, OrtSession>()
    private val labelCache = LinkedHashMap<String, List<String>>()

    @Synchronized
    private fun getEnvironment(): OrtEnvironment =
        env ?: OrtEnvironment.getEnvironment().also { env = it }

    @Synchronized
    private fun getOrCreateSession(onnxFile: File, nThreads: Int = 4): OrtSession {
        val key = onnxFile.absolutePath
        sessions[key]?.let { return it }
        val options = OrtSession.SessionOptions().apply {
            setIntraOpNumThreads(nThreads.coerceIn(1, 6))
            setOptimizationLevel(OrtSession.SessionOptions.OptLevel.ALL_OPT)
        }
        return getEnvironment().createSession(key, options).also {
            sessions[key] = it
        }
    }

    @Synchronized
    private fun getLabelList(ymlFile: File): List<String> {
        val key = ymlFile.absolutePath
        labelCache[key]?.let { return it }
        val parsed = PaddleYamlParser.parseLabelList(ymlFile.readText(Charsets.UTF_8))
        labelCache[key] = parsed
        return parsed
    }

    @Synchronized
    fun release() {
        sessions.values.forEach { session ->
            try {
                session.close()
            } catch (_: Throwable) {
                // Ignore during teardown.
            }
        }
        sessions.clear()
        labelCache.clear()
    }

    /**
     * Runs `PP-DocLayoutV4` layout detection + D²RO reading order on [bitmap].
     */
    fun detectLayoutRegions(
        bitmap: Bitmap,
        docLayoutFile: File?,
        docLayoutYmlFile: File? = null,
        nThreads: Int = 4,
    ): OnnxInferenceResult<List<DetectedRegion>> {
        if (docLayoutFile == null || !docLayoutFile.isFile || docLayoutFile.length() <= 0L) {
            return OnnxInferenceResult.Unavailable(
                status = OcrEngineStatus.MODEL_WEIGHTS_MISSING,
                reason = "${ModelCatalog.FILE_PP_DOCLAYOUT_V4} not downloaded yet; using projection-profile layout fallback.",
            )
        }

        return try {
            val session = getOrCreateSession(docLayoutFile, nThreads)
            val labels = if (docLayoutYmlFile != null && docLayoutYmlFile.isFile) {
                getLabelList(docLayoutYmlFile).ifEmpty { DocLayoutPostProcessor.DEFAULT_V4_LABELS }
            } else {
                DocLayoutPostProcessor.DEFAULT_V4_LABELS
            }

            val origW = bitmap.width.toFloat().coerceAtLeast(1f)
            val origH = bitmap.height.toFloat().coerceAtLeast(1f)
            val side = DOCLAYOUT_INPUT_SIDE

            val imageTensor = createRgbUnitTensor(bitmap, width = side, height = side)
            val imShapeTensor = OnnxTensor.createTensor(
                getEnvironment(),
                FloatBuffer.wrap(floatArrayOf(side.toFloat(), side.toFloat())),
                longArrayOf(1L, 2L),
            )
            val scaleTensor = OnnxTensor.createTensor(
                getEnvironment(),
                FloatBuffer.wrap(floatArrayOf(side.toFloat() / origH, side.toFloat() / origW)),
                longArrayOf(1L, 2L),
            )

            val feed = linkedMapOf<String, OnnxTensor>()
            for (name in session.inputNames) {
                when {
                    name.equals("image", ignoreCase = true) || name == "x" -> feed[name] = imageTensor
                    name.contains("im_shape", ignoreCase = true) -> feed[name] = imShapeTensor
                    name.contains("scale", ignoreCase = true) -> feed[name] = scaleTensor
                }
            }
            if (feed.isEmpty()) {
                session.inputNames.firstOrNull()?.let { feed[it] = imageTensor }
            }

            try {
                session.run(feed).use { outputs ->
                    val rowsVal = outputs.get("fetch_name_0").orElse(null)
                        ?: outputs.firstOrNull()?.value
                        ?: return OnnxInferenceResult.Success(emptyList())
                    val rowsTensor = readFloatTensor(rowsVal)
                    val cols = if (rowsTensor.shape.size >= 2) rowsTensor.shape.last().toInt() else 10

                    if (cols == 10) {
                        val countVal = outputs.get("fetch_name_1").orElse(null)
                        val rowCount = countVal?.let { readIntTensor(it).firstOrNull() }
                            ?: (rowsTensor.data.size / 10)
                        val qiVal = outputs.get("fetch_name_2").orElse(null)
                        val queryIndices = qiVal?.let { readLongTensor(it) }
                        val relVal = outputs.get("fetch_name_3").orElse(null)
                        val relTensor = relVal?.let { readFloatTensor(it) }
                        val roorVal = outputs.get("fetch_name_4").orElse(null)
                        val roorTensor = roorVal?.let { readFloatTensor(it) }
                        val nQueries = if (relTensor != null && relTensor.shape.size >= 3) {
                            relTensor.shape[1].toInt()
                        } else {
                            300
                        }

                        val regions = DocLayoutPostProcessor.parseDocLayoutV4(
                            rowsFlat = rowsTensor.data,
                            rowCount = rowCount,
                            queryIndices = queryIndices,
                            relLogits = relTensor?.data,
                            roorLogits = roorTensor?.data,
                            nQueries = nQueries,
                            origWidth = bitmap.width,
                            origHeight = bitmap.height,
                            labels = labels,
                        )
                        OnnxInferenceResult.Success(regions)
                    } else {
                        val regions = DocLayoutPostProcessor.parseTensor(
                            flat = rowsTensor.data,
                            shape = rowsTensor.shape,
                            origWidth = bitmap.width,
                            origHeight = bitmap.height,
                            labels = labels,
                        )
                        OnnxInferenceResult.Success(regions)
                    }
                }
            } finally {
                imageTensor.close()
                imShapeTensor.close()
                scaleTensor.close()
            }
        } catch (error: OrtException) {
            OnnxInferenceResult.Error("ONNX PP-DocLayoutV4 error: ${error.message}")
        } catch (error: UnsatisfiedLinkError) {
            OnnxInferenceResult.Unavailable(
                status = OcrEngineStatus.NATIVE_LIB_UNAVAILABLE,
                reason = "ONNX Runtime native library unavailable: ${error.message}",
            )
        }
    }

    private fun createRgbUnitTensor(bitmap: Bitmap, width: Int, height: Int): OnnxTensor {
        val resized = if (bitmap.width == width && bitmap.height == height) {
            bitmap
        } else {
            Bitmap.createScaledBitmap(bitmap, width, height, true)
        }
        val pixels = IntArray(width * height)
        resized.getPixels(pixels, 0, width, 0, 0, width, height)
        if (resized !== bitmap) resized.recycle()
        val nchw = PaddleTensorPreprocessor.argbToRgbUnitNchw(pixels, width, height)
        return OnnxTensor.createTensor(
            getEnvironment(),
            FloatBuffer.wrap(nchw),
            longArrayOf(1L, 3L, height.toLong(), width.toLong()),
        )
    }

    private data class FloatTensorData(val data: FloatArray, val shape: LongArray)

    private fun readFloatTensor(value: OnnxValue): FloatTensorData {
        if (value is OnnxTensor) {
            val shape = value.info.shape
            val buffer = value.floatBuffer
            if (buffer != null) {
                val dup = buffer.duplicate()
                dup.rewind()
                val arr = FloatArray(dup.remaining())
                dup.get(arr)
                return FloatTensorData(arr, shape)
            }
        }
        val raw = value.value
        val out = mutableListOf<Float>()
        val shape = mutableListOf<Long>()
        inferShape(raw, shape)
        flattenFloats(raw, out)
        return FloatTensorData(out.toFloatArray(), shape.toLongArray())
    }

    private fun readIntTensor(value: OnnxValue): IntArray {
        if (value is OnnxTensor) {
            val buf: IntBuffer? = value.intBuffer
            if (buf != null) {
                val dup = buf.duplicate()
                dup.rewind()
                val arr = IntArray(dup.remaining())
                dup.get(arr)
                return arr
            }
        }
        val out = mutableListOf<Int>()
        flattenInts(value.value, out)
        return out.toIntArray()
    }

    private fun readLongTensor(value: OnnxValue): LongArray {
        if (value is OnnxTensor) {
            val buf: LongBuffer? = value.longBuffer
            if (buf != null) {
                val dup = buf.duplicate()
                dup.rewind()
                val arr = LongArray(dup.remaining())
                dup.get(arr)
                return arr
            }
        }
        val out = mutableListOf<Long>()
        flattenLongs(value.value, out)
        return out.toLongArray()
    }

    private fun inferShape(obj: Any?, dims: MutableList<Long>) {
        when (obj) {
            is FloatArray -> dims.add(obj.size.toLong())
            is Array<*> -> {
                dims.add(obj.size.toLong())
                if (obj.isNotEmpty()) inferShape(obj[0], dims)
            }
        }
    }

    private fun flattenFloats(obj: Any?, out: MutableList<Float>) {
        when (obj) {
            is FloatArray -> for (f in obj) out.add(f)
            is Array<*> -> for (elem in obj) flattenFloats(elem, out)
            is Number -> out.add(obj.toFloat())
        }
    }

    private fun flattenInts(obj: Any?, out: MutableList<Int>) {
        when (obj) {
            is IntArray -> for (i in obj) out.add(i)
            is LongArray -> for (l in obj) out.add(l.toInt())
            is Array<*> -> for (elem in obj) flattenInts(elem, out)
            is Number -> out.add(obj.toInt())
        }
    }

    private fun flattenLongs(obj: Any?, out: MutableList<Long>) {
        when (obj) {
            is LongArray -> for (l in obj) out.add(l)
            is IntArray -> for (i in obj) out.add(i.toLong())
            is Array<*> -> for (elem in obj) flattenLongs(elem, out)
            is Number -> out.add(obj.toLong())
        }
    }

    companion object {
        const val DOCLAYOUT_INPUT_SIDE = 800
    }
}
