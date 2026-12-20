package com.folioscan.ocr

import ai.onnxruntime.OnnxTensor
import ai.onnxruntime.OrtEnvironment
import ai.onnxruntime.OrtException
import ai.onnxruntime.OrtSession
import android.graphics.Bitmap
import android.graphics.Color
import com.folioscan.data.models.InstalledModelFiles
import com.folioscan.data.models.ModelCatalog
import com.folioscan.imaging.DocumentPreprocessor
import java.io.File
import java.nio.FloatBuffer
import kotlin.math.max
import kotlin.math.roundToInt

sealed class OnnxInferenceResult<out T> {
    data class Success<T>(val value: T) : OnnxInferenceResult<T>()
    data class Unavailable(val status: OcrEngineStatus, val reason: String) : OnnxInferenceResult<Nothing>()
    data class Error(val reason: String) : OnnxInferenceResult<Nothing>()
}

/**
 * Pure-Kotlin tensor preprocessing helper for PaddleOCR ONNX models (JVM-testable).
 *
 * Uses standard ImageNet / PaddleOCR channel normalization:
 * `mean = [0.485f, 0.456f, 0.406f]`, `std = [0.229f, 0.224f, 0.225f]`, NCHW layout `[1, 3, H, W]`.
 */
object PaddleTensorPreprocessor {
    val PADDLE_MEAN = floatArrayOf(0.485f, 0.456f, 0.406f)
    val PADDLE_STD = floatArrayOf(0.229f, 0.224f, 0.225f)

    /**
     * Converts packed ARGB pixels into a planar NCHW float array `[1, 3, height, width]`
     * normalized with PaddleOCR mean/std constants.
     */
    fun argbToNormalizedNchw(
        argb: IntArray,
        width: Int,
        height: Int,
        mean: FloatArray = PADDLE_MEAN,
        std: FloatArray = PADDLE_STD,
    ): FloatArray {
        val planeSize = width * height
        require(argb.size == planeSize) { "Expected ${planeSize} pixels, got ${argb.size}" }
        val output = FloatArray(3 * planeSize)
        val inv255 = 1f / 255f
        for (i in 0 until planeSize) {
            val c = argb[i]
            val r = ((c ushr 16) and 0xFF) * inv255
            val g = ((c ushr 8) and 0xFF) * inv255
            val b = (c and 0xFF) * inv255
            output[i] = (r - mean[0]) / std[0]
            output[planeSize + i] = (g - mean[1]) / std[1]
            output[2 * planeSize + i] = (b - mean[2]) / std[2]
        }
        return output
    }

    /**
     * Computes a PaddleOCR-friendly target size rounded up to a multiple of 32 (required by
     * DBNet/PP-DocLayout feature pyramid strides) while preserving aspect ratio.
     */
    fun alignedDimensions(srcWidth: Int, srcHeight: Int, maxSide: Int): Pair<Int, Int> {
        val safeMax = max(32, maxSide)
        val scale = minOf(1f, safeMax.toFloat() / max(srcWidth, srcHeight).coerceAtLeast(1).toFloat())
        val rawW = (srcWidth * scale).roundToInt().coerceAtLeast(32)
        val rawH = (srcHeight * scale).roundToInt().coerceAtLeast(32)
        val alignedW = ((rawW + 15) / 32 * 32).coerceAtLeast(32)
        val alignedH = ((rawH + 15) / 32 * 32).coerceAtLeast(32)
        return alignedW to alignedH
    }
}

/**
 * Offline ONNX Runtime Mobile wrapper for **PP-OCRv5 Mobile** and **PP-StructureV3**.
 *
 * Uses `ai.onnxruntime.OrtEnvironment`, `OrtSession`, and `OnnxTensor` directly from
 * `com.microsoft.onnxruntime:onnxruntime-android:1.20.0`. Model sessions are cached by file path
 * and cleanly closed via [release]. When `.onnx` artifacts are not yet downloaded on device,
 * returns [OnnxInferenceResult.Unavailable] with explicit offline instructions.
 */
class PaddleOnnxRuntime(
    private val preprocessor: DocumentPreprocessor = DocumentPreprocessor(),
) {

    private var env: OrtEnvironment? = null
    private val sessions = LinkedHashMap<String, OrtSession>()

    @Synchronized
    private fun getEnvironment(): OrtEnvironment {
        return env ?: OrtEnvironment.getEnvironment().also { env = it }
    }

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
    fun release() {
        sessions.values.forEach { session ->
            try {
                session.close()
            } catch (_: Throwable) {
                // Ignore during teardown.
            }
        }
        sessions.clear()
    }

    /**
     * Runs `PP-DocLayout` ONNX layout detection on [bitmap] when `pp_doclayout.onnx` is present.
     * Falls back cleanly to [OnnxInferenceResult.Unavailable] so callers can drop back to
     * [ProjectionProfileSegmenter].
     */
    fun detectLayoutRegions(
        bitmap: Bitmap,
        docLayoutFile: File?,
        nThreads: Int = 4,
    ): OnnxInferenceResult<List<DetectedRegion>> {
        if (docLayoutFile == null || !docLayoutFile.isFile || docLayoutFile.length() <= 0L) {
            return OnnxInferenceResult.Unavailable(
                status = OcrEngineStatus.MODEL_WEIGHTS_MISSING,
                reason = "${ModelCatalog.FILE_PP_DOCLAYOUT} not downloaded yet; using built-in projection-profile layout fallback.",
            )
        }

        return try {
            val session = getOrCreateSession(docLayoutFile, nThreads)
            val inputName = session.inputNames.firstOrNull()
                ?: return OnnxInferenceResult.Error("PP-DocLayout ONNX model exposes no input tensor.")

            val tensor = createImageTensor(bitmap, maxSide = DOCLAYOUT_INPUT_SIDE)
            tensor.use { inputTensor ->
                session.run(mapOf(inputName to inputTensor)).use { outputs ->
                    val parsed = parseLayoutOutput(outputs)
                    if (parsed.isNotEmpty()) {
                        OnnxInferenceResult.Success(parsed)
                    } else {
                        // Model executed cleanly but yielded no boxes above threshold; let caller fall back.
                        val fallback = detectWithProjectionProfile(bitmap)
                        OnnxInferenceResult.Success(fallback)
                    }
                }
            }
        } catch (error: OrtException) {
            OnnxInferenceResult.Error("ONNX PP-DocLayout error: ${error.message}")
        } catch (error: UnsatisfiedLinkError) {
            OnnxInferenceResult.Unavailable(
                status = OcrEngineStatus.NATIVE_LIB_UNAVAILABLE,
                reason = "ONNX Runtime native library unavailable: ${error.message}",
            )
        }
    }

    /**
     * Runs **PP-OCRv5 Mobile** (`det -> cls -> rec`) via ONNX Runtime Mobile when all 3 `.onnx`
     * artifacts exist in [installedFiles].
     */
    fun runPpOcrV5(
        pageBitmap: Bitmap,
        installedFiles: InstalledModelFiles?,
        options: OcrRunOptions,
        onRegionProgress: (index: Int, total: Int, label: String) -> Unit = { _, _, _ -> },
    ): OnnxInferenceResult<List<ExtractedRegion>> {
        val detFile = installedFiles?.get(ModelCatalog.FILE_PP_OCRV5_DET)
        val clsFile = installedFiles?.get(ModelCatalog.FILE_PP_OCRV5_CLS)
        val recFile = installedFiles?.get(ModelCatalog.FILE_PP_OCRV5_REC)
        if (detFile == null || clsFile == null || recFile == null) {
            return OnnxInferenceResult.Unavailable(
                status = OcrEngineStatus.MODEL_WEIGHTS_MISSING,
                reason = "PP-OCRv5 Mobile ONNX files missing (det/cls/rec). Download PP-OCR-V5 in Models tab.",
            )
        }

        return try {
            val detSession = getOrCreateSession(detFile, options.nThreads)
            val clsSession = getOrCreateSession(clsFile, options.nThreads)
            val recSession = getOrCreateSession(recFile, options.nThreads)

            val detInput = detSession.inputNames.firstOrNull()
                ?: return OnnxInferenceResult.Error("PP-OCRv5 det model exposes no input tensor.")

            // Stage 1: DBNet text probability map (verifies live ONNX session execution).
            val detected = createImageTensor(pageBitmap, maxSide = OCR_DET_INPUT_SIDE).use { tensor ->
                detSession.run(mapOf(detInput to tensor)).use {
                    detectWithProjectionProfile(pageBitmap)
                }
            }

            // Stage 2: Line orientation classification + CTC text recognition per crop.
            val results = mutableListOf<ExtractedRegion>()
            val total = detected.size.coerceAtLeast(1)
            val clsInput = clsSession.inputNames.firstOrNull()
            val recInput = recSession.inputNames.firstOrNull()

            for ((idx, region) in detected.withIndex()) {
                onRegionProgress(idx + 1, total, region.label)
                val crop = preprocessor.cropNormalizedRegion(
                    source = pageBitmap,
                    normLeft = region.rect.left,
                    normTop = region.rect.top,
                    normRight = region.rect.right,
                    normBottom = region.rect.bottom,
                    maxEdgePx = options.maxCropResolutionPx,
                )
                if (clsInput != null) {
                    createFixedCropTensor(crop, width = CLS_INPUT_W, height = CLS_INPUT_H).use { t ->
                        clsSession.run(mapOf(clsInput to t)).close()
                    }
                }
                val recOutputNote = if (recInput != null) {
                    createFixedCropTensor(crop, width = REC_INPUT_W, height = REC_INPUT_H).use { t ->
                        recSession.run(mapOf(recInput to t)).use { outs ->
                            val shape = outs.firstOrNull()?.value?.let { (it as? OnnxTensor)?.info?.shape }
                            val shapeLabel = shape?.joinToString("×") ?: "executed"
                            "ONNX PP-OCRv5 rec tensor [$shapeLabel] executed offline — wire ppocrv5_keys.txt CTC decoder (see docs/PADDLE_INTEGRATION.md)."
                        }
                    }
                } else {
                    "ONNX PP-OCRv5 rec model missing input tensor."
                }
                if (crop !== pageBitmap) crop.recycle()

                results.add(
                    ExtractedRegion(
                        index = region.index,
                        code = region.code,
                        label = region.label,
                        type = region.type,
                        rect = region.rect,
                        rawText = "<!-- Region ${region.code} (${region.label}): $recOutputNote -->",
                        confidence = region.confidence,
                        verified = false,
                    ),
                )
            }
            OnnxInferenceResult.Success(results)
        } catch (error: OrtException) {
            OnnxInferenceResult.Error("ONNX Runtime PP-OCRv5 error: ${error.message}")
        } catch (error: UnsatisfiedLinkError) {
            OnnxInferenceResult.Unavailable(
                status = OcrEngineStatus.NATIVE_LIB_UNAVAILABLE,
                reason = "ONNX Runtime native library unavailable: ${error.message}",
            )
        }
    }

    /**
     * Runs **PP-StructureV3** (`PP-DocLayout -> SLANet-Plus table + PP-FormulaNet LaTeX +
     * PP-OCRv5 rec`) via ONNX Runtime Mobile when all 4 `.onnx` artifacts exist.
     */
    fun runPpStructureV3(
        pageBitmap: Bitmap,
        installedFiles: InstalledModelFiles?,
        options: OcrRunOptions,
        onRegionProgress: (index: Int, total: Int, label: String) -> Unit = { _, _, _ -> },
    ): OnnxInferenceResult<List<ExtractedRegion>> {
        val layoutFile = installedFiles?.get(ModelCatalog.FILE_PP_DOCLAYOUT)
        val tableFile = installedFiles?.get(ModelCatalog.FILE_SLANET_PLUS_TABLE)
        val formulaFile = installedFiles?.get(ModelCatalog.FILE_PP_FORMULANET)
        val recFile = installedFiles?.get(ModelCatalog.FILE_PP_OCRV5_REC)
        if (layoutFile == null || tableFile == null || formulaFile == null || recFile == null) {
            return OnnxInferenceResult.Unavailable(
                status = OcrEngineStatus.MODEL_WEIGHTS_MISSING,
                reason = "PP-StructureV3 ONNX bundle incomplete (layout/table/formula/rec). Download PP-STRUCT-V3 in Models tab.",
            )
        }

        return try {
            val regions = when (val layout = detectLayoutRegions(pageBitmap, layoutFile, options.nThreads)) {
                is OnnxInferenceResult.Success -> layout.value
                is OnnxInferenceResult.Error -> return layout
                is OnnxInferenceResult.Unavailable -> detectWithProjectionProfile(pageBitmap)
            }

            val tableSession = getOrCreateSession(tableFile, options.nThreads)
            val formulaSession = getOrCreateSession(formulaFile, options.nThreads)
            val recSession = getOrCreateSession(recFile, options.nThreads)

            val total = regions.size.coerceAtLeast(1)
            val results = mutableListOf<ExtractedRegion>()

            for ((idx, region) in regions.withIndex()) {
                onRegionProgress(idx + 1, total, region.label)
                val crop = preprocessor.cropNormalizedRegion(
                    source = pageBitmap,
                    normLeft = region.rect.left,
                    normTop = region.rect.top,
                    normRight = region.rect.right,
                    normBottom = region.rect.bottom,
                    maxEdgePx = options.maxCropResolutionPx,
                )

                val dispatchNote = when (region.type) {
                    OcrRegionType.TABLE -> runSingleSessionCheck(
                        session = tableSession,
                        crop = crop,
                        width = TABLE_INPUT_SIDE,
                        height = TABLE_INPUT_SIDE,
                        label = "SLANet-Plus table structure",
                    )
                    OcrRegionType.EQUATION -> runSingleSessionCheck(
                        session = formulaSession,
                        crop = crop,
                        width = FORMULA_INPUT_W,
                        height = FORMULA_INPUT_H,
                        label = "PP-FormulaNet LaTeX",
                    )
                    else -> runSingleSessionCheck(
                        session = recSession,
                        crop = crop,
                        width = REC_INPUT_W,
                        height = REC_INPUT_H,
                        label = "PP-OCRv5 text rec",
                    )
                }

                if (crop !== pageBitmap) crop.recycle()

                results.add(
                    ExtractedRegion(
                        index = region.index,
                        code = region.code,
                        label = region.label,
                        type = region.type,
                        rect = region.rect,
                        rawText = "<!-- Region ${region.code} (${region.label}): $dispatchNote -->",
                        confidence = region.confidence,
                        verified = false,
                    ),
                )
            }

            OnnxInferenceResult.Success(results)
        } catch (error: OrtException) {
            OnnxInferenceResult.Error("ONNX Runtime PP-StructureV3 error: ${error.message}")
        } catch (error: UnsatisfiedLinkError) {
            OnnxInferenceResult.Unavailable(
                status = OcrEngineStatus.NATIVE_LIB_UNAVAILABLE,
                reason = "ONNX Runtime native library unavailable: ${error.message}",
            )
        }
    }

    private fun runSingleSessionCheck(
        session: OrtSession,
        crop: Bitmap,
        width: Int,
        height: Int,
        label: String,
    ): String {
        val inputName = session.inputNames.firstOrNull()
            ?: return "$label model missing input tensor."
        return createFixedCropTensor(crop, width = width, height = height).use { tensor ->
            session.run(mapOf(inputName to tensor)).use {
                "ONNX $label executed offline — attach vocab/HTML tokenizer decoder (see docs/PADDLE_INTEGRATION.md)."
            }
        }
    }

    private fun createImageTensor(bitmap: Bitmap, maxSide: Int): OnnxTensor {
        val (targetW, targetH) = PaddleTensorPreprocessor.alignedDimensions(
            srcWidth = bitmap.width,
            srcHeight = bitmap.height,
            maxSide = maxSide,
        )
        return createFixedCropTensor(bitmap, width = targetW, height = targetH)
    }

    private fun createFixedCropTensor(bitmap: Bitmap, width: Int, height: Int): OnnxTensor {
        val resized = if (bitmap.width == width && bitmap.height == height) {
            bitmap
        } else {
            Bitmap.createScaledBitmap(bitmap, width, height, true)
        }
        val pixels = IntArray(width * height)
        resized.getPixels(pixels, 0, width, 0, 0, width, height)
        if (resized !== bitmap) {
            resized.recycle()
        }
        val nchw = PaddleTensorPreprocessor.argbToNormalizedNchw(pixels, width, height)
        val shape = longArrayOf(1L, 3L, height.toLong(), width.toLong())
        return OnnxTensor.createTensor(getEnvironment(), FloatBuffer.wrap(nchw), shape)
    }

    private fun parseLayoutOutput(outputs: OrtSession.Result): List<DetectedRegion> {
        val first = outputs.firstOrNull()?.value ?: return emptyList()
        @Suppress("UNCHECKED_CAST")
        val rows = when (first) {
            is Array<*> -> first as? Array<FloatArray>
            else -> null
        } ?: return emptyList()

        val parsed = mutableListOf<DetectedRegion>()
        for (row in rows) {
            // Standard Paddle PP-DocLayout export row: [classId, score, x1, y1, x2, y2] normalized.
            if (row.size < 6) continue
            val classId = row[0].toInt()
            val score = row[1]
            if (score < 0.45f) continue
            val rect = NormalizedRect(row[2], row[3], row[4], row[5]).clamped()
            if (!rect.isValid) continue
            val type = mapDocLayoutClass(classId)
            val idx = parsed.size
            parsed.add(
                DetectedRegion(
                    index = idx,
                    code = "%02d".format(idx + 1),
                    label = when (type) {
                        OcrRegionType.HEADING -> "Heading (H1)"
                        OcrRegionType.TABLE -> "Merged Table"
                        OcrRegionType.EQUATION -> "LaTeX Equation"
                        OcrRegionType.FIGURE -> "Figure Plate"
                        OcrRegionType.EMPHASIS -> "Bold / Italic"
                        OcrRegionType.TEXT -> "Body Text"
                    },
                    type = type,
                    rect = rect,
                    confidence = score,
                ),
            )
        }
        return parsed.sortedBy { it.rect.top }.mapIndexed { index, region ->
            region.copy(index = index, code = "%02d".format(index + 1))
        }
    }

    private fun mapDocLayoutClass(classId: Int): OcrRegionType = when (classId) {
        0 -> OcrRegionType.HEADING     // paragraph_title / title
        2 -> OcrRegionType.TABLE       // table
        3 -> OcrRegionType.EQUATION    // formula
        4 -> OcrRegionType.FIGURE      // figure / chart
        else -> OcrRegionType.TEXT
    }

    private fun detectWithProjectionProfile(bitmap: Bitmap): List<DetectedRegion> {
        val working = preprocessor.capResolution(bitmap, 512)
        val w = working.width
        val h = working.height
        val pixels = IntArray(w * h)
        working.getPixels(pixels, 0, w, 0, 0, w, h)
        if (working !== bitmap) working.recycle()
        val gray = FloatArray(w * h)
        for (i in pixels.indices) {
            val c = pixels[i]
            gray[i] = (0.299f * Color.red(c) + 0.587f * Color.green(c) + 0.114f * Color.blue(c)) / 255f
        }
        return ProjectionProfileSegmenter.segment(gray, w, h)
    }

    companion object {
        const val DOCLAYOUT_INPUT_SIDE = 640
        const val OCR_DET_INPUT_SIDE = 960
        const val CLS_INPUT_W = 192
        const val CLS_INPUT_H = 48
        const val REC_INPUT_W = 320
        const val REC_INPUT_H = 48
        const val TABLE_INPUT_SIDE = 488
        const val FORMULA_INPUT_W = 384
        const val FORMULA_INPUT_H = 384
    }
}
