package com.folioscan.ocr

import ai.onnxruntime.OnnxTensor
import ai.onnxruntime.OnnxValue
import ai.onnxruntime.OrtEnvironment
import ai.onnxruntime.OrtException
import ai.onnxruntime.OrtSession
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Matrix
import com.folioscan.data.models.InstalledModelFiles
import com.folioscan.data.models.ModelCatalog
import com.folioscan.imaging.DocumentPreprocessor
import java.io.File
import java.nio.FloatBuffer
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.roundToInt

sealed class OnnxInferenceResult<out T> {
    data class Success<T>(val value: T) : OnnxInferenceResult<T>()
    data class Unavailable(val status: OcrEngineStatus, val reason: String) : OnnxInferenceResult<Nothing>()
    data class Error(val reason: String) : OnnxInferenceResult<Nothing>()
}

/**
 * Pure-Kotlin tensor preprocessing helpers matching verified PaddleOCR ONNX protobuf specs
 * (JVM-testable without Robolectric).
 */
object PaddleTensorPreprocessor {
    val PADDLE_MEAN = floatArrayOf(0.485f, 0.456f, 0.406f)
    val PADDLE_STD = floatArrayOf(0.229f, 0.224f, 0.225f)

    /**
     * Converts packed ARGB pixels into planar NCHW `[1, 3, H, W]` in **RGB** order
     * normalized to `[0, 1]` (used by `PP-DocLayout_plus-L`).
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

    /**
     * Converts packed ARGB pixels into planar NCHW `[1, 3, H, W]` in **BGR** order with
     * ImageNet mean/std normalization (used by `PP-OCRv5_mobile_det`, `textline_ori`, `SLANet_plus`).
     */
    fun argbToBgrImageNetNchw(
        argb: IntArray,
        width: Int,
        height: Int,
        mean: FloatArray = PADDLE_MEAN,
        std: FloatArray = PADDLE_STD,
    ): FloatArray {
        val planeSize = width * height
        require(argb.size == planeSize) { "Expected $planeSize pixels, got ${argb.size}" }
        val output = FloatArray(3 * planeSize)
        val inv255 = 1f / 255f
        for (i in 0 until planeSize) {
            val c = argb[i]
            val b = (c and 0xFF) * inv255
            val g = ((c ushr 8) and 0xFF) * inv255
            val r = ((c ushr 16) and 0xFF) * inv255
            output[i] = (b - mean[0]) / std[0]
            output[planeSize + i] = (g - mean[1]) / std[1]
            output[2 * planeSize + i] = (r - mean[2]) / std[2]
        }
        return output
    }

    /**
     * Converts packed ARGB pixels into planar NCHW `[1, 3, H, W]` in **BGR** order normalized
     * to `[-1, 1]` via `(px / 255f - 0.5f) / 0.5f` (used by `PP-OCRv5_mobile_rec`).
     */
    fun argbToBgrSymmetricNchw(argb: IntArray, width: Int, height: Int): FloatArray {
        val planeSize = width * height
        require(argb.size == planeSize) { "Expected $planeSize pixels, got ${argb.size}" }
        val output = FloatArray(3 * planeSize)
        val inv255 = 1f / 255f
        for (i in 0 until planeSize) {
            val c = argb[i]
            val b = ((c and 0xFF) * inv255 - 0.5f) / 0.5f
            val g = (((c ushr 8) and 0xFF) * inv255 - 0.5f) / 0.5f
            val r = (((c ushr 16) and 0xFF) * inv255 - 0.5f) / 0.5f
            output[i] = b
            output[planeSize + i] = g
            output[2 * planeSize + i] = r
        }
        return output
    }

    /**
     * Computes a PaddleOCR-friendly target size rounded to a multiple of 32 (required by DBNet)
     * while preserving aspect ratio.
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
 * Recognized text line with geometry and stroke ink density for Markdown structure grouping.
 */
data class RecognizedOcrLine(
    val text: String,
    val rect: NormalizedRect,
    val confidence: Float,
    val inkDensity: Float,
)

/**
 * End-to-end real ONNX Runtime Mobile engine for **PP-OCRv5 Mobile** and **PP-StructureV3**.
 *
 * Uses `ai.onnxruntime` (`onnxruntime-android:1.20.0`) with real:
 * - [PaddleYamlParser] character/HTML/layout dictionary loading
 * - [DbNetPostProcessor] BFS connected-component text detection + unclipping
 * - [CtcGreedyDecoder] greedy CTC decoding + 180° orientation rotation
 * - [SlaNetTableDecoder] HTML table structure + cell text matching
 * - [DocLayoutPostProcessor] PP-DocLayout multi-input parsing
 *
 * Returns [OnnxInferenceResult.Unavailable] cleanly when `.onnx`/`.yml` files are not downloaded yet.
 */
class PaddleOnnxRuntime(
    private val preprocessor: DocumentPreprocessor = DocumentPreprocessor(),
) {

    private var env: OrtEnvironment? = null
    private val sessions = LinkedHashMap<String, OrtSession>()
    private val dictCache = LinkedHashMap<String, List<String>>()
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
    private fun getCharacterDict(ymlFile: File): List<String> {
        val key = ymlFile.absolutePath
        dictCache[key]?.let { return it }
        val parsed = PaddleYamlParser.parseCharacterDict(ymlFile.readText(Charsets.UTF_8))
        dictCache[key] = parsed
        return parsed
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
        dictCache.clear()
        labelCache.clear()
    }

    /**
     * Runs `PP-DocLayout_plus-L` ONNX layout detection on [bitmap].
     * Dynamically supplies `im_shape`, `image` (`[1,3,800,800]` RGB `[0,1]`), and `scale_factor`.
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
                reason = "${ModelCatalog.FILE_PP_DOCLAYOUT} not downloaded yet; using projection-profile layout fallback.",
            )
        }

        return try {
            val session = getOrCreateSession(docLayoutFile, nThreads)
            val labels = if (docLayoutYmlFile != null && docLayoutYmlFile.isFile) {
                getLabelList(docLayoutYmlFile)
            } else {
                emptyList()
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
                    val boxValue = outputs.get("fetch_name_0").orElse(null)
                        ?: outputs.firstOrNull()?.value
                        ?: return OnnxInferenceResult.Success(emptyList())
                    val tensorData = readFloatTensor(boxValue)
                    val regions = DocLayoutPostProcessor.parseFlatBoxes(
                        flat = tensorData.data,
                        origWidth = bitmap.width,
                        origHeight = bitmap.height,
                        labels = labels,
                    )
                    OnnxInferenceResult.Success(regions)
                }
            } finally {
                imageTensor.close()
                imShapeTensor.close()
                scaleTensor.close()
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
     * Runs real **PP-OCRv5 Mobile** (`det -> cls -> rec`) and groups recognized lines into
     * structured Heading / Bold-Emphasis / Paragraph regions with real Markdown output.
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
        val ymlFile = installedFiles?.get(ModelCatalog.FILE_PP_OCRV5_REC_YML)
        if (detFile == null || clsFile == null || recFile == null || ymlFile == null) {
            return OnnxInferenceResult.Unavailable(
                status = OcrEngineStatus.MODEL_WEIGHTS_MISSING,
                reason = "PP-OCRv5 Mobile weights incomplete. Download PP-OCR-V5 (22.5 MB) in Models tab.",
            )
        }

        return try {
            val lines = recognizeTextLines(
                bitmap = pageBitmap,
                detFile = detFile,
                clsFile = clsFile,
                recFile = recFile,
                recYmlFile = ymlFile,
                nThreads = options.nThreads,
                maxCropResolutionPx = options.maxCropResolutionPx,
                onLineProgress = onRegionProgress,
            )
            if (lines.isEmpty()) {
                return OnnxInferenceResult.Success(
                    listOf(
                        ExtractedRegion(
                            index = 0,
                            code = "01",
                            label = "Page Text",
                            type = OcrRegionType.TEXT,
                            rect = NormalizedRect(0.04f, 0.04f, 0.96f, 0.96f),
                            rawText = "",
                            confidence = 0f,
                            verified = false,
                        ),
                    ),
                )
            }
            OnnxInferenceResult.Success(groupLinesIntoRegions(lines))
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
     * Runs real **PP-StructureV3** (`PP-DocLayout -> SLANet-Plus HTML tables + PP-OCRv5 text`).
     */
    fun runPpStructureV3(
        pageBitmap: Bitmap,
        installedFiles: InstalledModelFiles?,
        options: OcrRunOptions,
        onRegionProgress: (index: Int, total: Int, label: String) -> Unit = { _, _, _ -> },
    ): OnnxInferenceResult<List<ExtractedRegion>> {
        val layoutFile = installedFiles?.get(ModelCatalog.FILE_PP_DOCLAYOUT)
        val layoutYml = installedFiles?.get(ModelCatalog.FILE_PP_DOCLAYOUT_YML)
        val tableFile = installedFiles?.get(ModelCatalog.FILE_SLANET_PLUS_TABLE)
        val tableYml = installedFiles?.get(ModelCatalog.FILE_SLANET_PLUS_TABLE_YML)
        val detFile = installedFiles?.get(ModelCatalog.FILE_PP_OCRV5_DET)
        val clsFile = installedFiles?.get(ModelCatalog.FILE_PP_OCRV5_CLS)
        val recFile = installedFiles?.get(ModelCatalog.FILE_PP_OCRV5_REC)
        val recYml = installedFiles?.get(ModelCatalog.FILE_PP_OCRV5_REC_YML)

        if (layoutFile == null || layoutYml == null || tableFile == null || tableYml == null ||
            detFile == null || clsFile == null || recFile == null || recYml == null
        ) {
            return OnnxInferenceResult.Unavailable(
                status = OcrEngineStatus.MODEL_WEIGHTS_MISSING,
                reason = "PP-StructureV3 bundle incomplete. Download PP-STRUCT-V3 in Models tab.",
            )
        }

        return try {
            val layoutRegions = when (val layout = detectLayoutRegions(pageBitmap, layoutFile, layoutYml, options.nThreads)) {
                is OnnxInferenceResult.Success -> layout.value.ifEmpty { detectWithProjectionProfile(pageBitmap) }
                is OnnxInferenceResult.Error -> return layout
                is OnnxInferenceResult.Unavailable -> detectWithProjectionProfile(pageBitmap)
            }

            val total = layoutRegions.size.coerceAtLeast(1)
            val results = mutableListOf<ExtractedRegion>()

            for ((idx, region) in layoutRegions.withIndex()) {
                onRegionProgress(idx + 1, total, region.label)
                val crop = preprocessor.cropNormalizedRegion(
                    source = pageBitmap,
                    normLeft = region.rect.left,
                    normTop = region.rect.top,
                    normRight = region.rect.right,
                    normBottom = region.rect.bottom,
                    maxEdgePx = options.maxCropResolutionPx,
                )

                val lines = recognizeTextLines(
                    bitmap = crop,
                    detFile = detFile,
                    clsFile = clsFile,
                    recFile = recFile,
                    recYmlFile = recYml,
                    nThreads = options.nThreads,
                    maxCropResolutionPx = options.maxCropResolutionPx,
                )

                val rawText: String
                val confidence: Float
                when (region.type) {
                    OcrRegionType.TABLE -> {
                        val tableTokens = lines.map { TableOcrToken(text = it.text, rect = it.rect) }
                        rawText = runSlaNetTable(
                            tableCrop = crop,
                            tableFile = tableFile,
                            tableYml = tableYml,
                            ocrTokens = tableTokens,
                            nThreads = options.nThreads,
                        )
                        confidence = averageConfidence(lines, region.confidence)
                    }

                    OcrRegionType.HEADING -> {
                        val text = lines.joinToString(" ") { it.text }.trim()
                        rawText = if (text.isNotEmpty()) "# $text" else ""
                        confidence = averageConfidence(lines, region.confidence)
                    }

                    OcrRegionType.EQUATION -> {
                        val text = lines.joinToString(" ") { it.text }.trim()
                        rawText = if (text.isNotEmpty()) "\$\$$text\$\$" else ""
                        confidence = averageConfidence(lines, region.confidence)
                    }

                    OcrRegionType.FIGURE -> {
                        val caption = lines.joinToString(" ") { it.text }.trim()
                        rawText = if (caption.isNotEmpty()) "*Figure:* $caption" else "*[Figure]*"
                        confidence = averageConfidence(lines, region.confidence)
                    }

                    OcrRegionType.EMPHASIS, OcrRegionType.TEXT -> {
                        rawText = joinLinesWithEmphasis(lines)
                        confidence = averageConfidence(lines, region.confidence)
                    }
                }

                if (crop !== pageBitmap) crop.recycle()

                results.add(
                    ExtractedRegion(
                        index = region.index,
                        code = region.code,
                        label = region.label,
                        type = region.type,
                        rect = region.rect,
                        rawText = rawText,
                        confidence = confidence,
                        verified = confidence >= 0.85f && rawText.isNotBlank(),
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

    private fun recognizeTextLines(
        bitmap: Bitmap,
        detFile: File,
        clsFile: File,
        recFile: File,
        recYmlFile: File,
        nThreads: Int,
        maxCropResolutionPx: Int,
        onLineProgress: (index: Int, total: Int, label: String) -> Unit = { _, _, _ -> },
    ): List<RecognizedOcrLine> {
        val detSession = getOrCreateSession(detFile, nThreads)
        val clsSession = getOrCreateSession(clsFile, nThreads)
        val recSession = getOrCreateSession(recFile, nThreads)
        val dict = getCharacterDict(recYmlFile)

        val (detW, detH) = PaddleTensorPreprocessor.alignedDimensions(
            srcWidth = bitmap.width,
            srcHeight = bitmap.height,
            maxSide = OCR_DET_INPUT_SIDE,
        )
        val detInputName = detSession.inputNames.firstOrNull() ?: return emptyList()
        val lineBoxes = createBgrImageNetTensor(bitmap, width = detW, height = detH).use { tensor ->
            detSession.run(mapOf(detInputName to tensor)).use { outputs ->
                val outVal = outputs.get("fetch_name_0").orElse(null) ?: outputs.firstOrNull()?.value
                if (outVal == null) {
                    emptyList()
                } else {
                    val data = readFloatTensor(outVal)
                    DbNetPostProcessor.extractBoxes(
                        probMap = data.data,
                        width = detW,
                        height = detH,
                    )
                }
            }
        }

        if (lineBoxes.isEmpty()) return emptyList()

        val clsInputName = clsSession.inputNames.firstOrNull()
        val recInputName = recSession.inputNames.firstOrNull() ?: return emptyList()
        val total = lineBoxes.size
        val recognized = mutableListOf<RecognizedOcrLine>()

        for ((idx, box) in lineBoxes.withIndex()) {
            onLineProgress(idx + 1, total, "Line ${idx + 1}/$total")
            var crop = preprocessor.cropNormalizedRegion(
                source = bitmap,
                normLeft = box.left,
                normTop = box.top,
                normRight = box.right,
                normBottom = box.bottom,
                paddingFraction = 0f,
                maxEdgePx = maxCropResolutionPx,
            )

            // 180° orientation check via PP-LCNet_x0_25_textline_ori (EXACT 80x160 BGR ImageNet).
            if (clsInputName != null) {
                val shouldRotate = createBgrImageNetTensor(crop, width = CLS_INPUT_W, height = CLS_INPUT_H).use { clsTensor ->
                    clsSession.run(mapOf(clsInputName to clsTensor)).use { clsOut ->
                        val v = clsOut.firstOrNull()?.value
                        if (v != null) {
                            CtcGreedyDecoder.shouldRotate180(readFloatTensor(v).data)
                        } else {
                            false
                        }
                    }
                }
                if (shouldRotate) {
                    val rotated = rotateBitmap180(crop)
                    if (crop !== bitmap) crop.recycle()
                    crop = rotated
                }
            }

            // Compute stroke ink density before scaling for subtle bold-emphasis detection.
            val inkDensity = estimateInkDensity(crop)

            // Scale to exact height 48, aspect-preserving width clamped [32..1600].
            val targetRecW = ((crop.width.toFloat() / crop.height.coerceAtLeast(1).toFloat()) * REC_INPUT_H)
                .roundToInt()
                .coerceIn(32, REC_MAX_WIDTH)

            val decoded = createBgrSymmetricTensor(crop, width = targetRecW, height = REC_INPUT_H).use { recTensor ->
                recSession.run(mapOf(recInputName to recTensor)).use { recOut ->
                    val outVal = recOut.get("fetch_name_0").orElse(null) ?: recOut.firstOrNull()?.value
                    if (outVal == null) {
                        DecodedLine("", 0f)
                    } else {
                        val tensorData = readFloatTensor(outVal)
                        val shape = tensorData.shape
                        val timeSteps = when {
                            shape.size >= 3 -> shape[1].toInt()
                            shape.size == 2 -> shape[0].toInt()
                            else -> 0
                        }
                        val vocabSize = when {
                            shape.size >= 3 -> shape[2].toInt()
                            shape.size == 2 -> shape[1].toInt()
                            else -> 0
                        }
                        CtcGreedyDecoder.decode(
                            logits = tensorData.data,
                            timeSteps = timeSteps,
                            vocabSize = vocabSize,
                            dict = dict,
                        )
                    }
                }
            }

            if (crop !== bitmap) crop.recycle()

            if (decoded.text.isNotBlank()) {
                recognized.add(
                    RecognizedOcrLine(
                        text = decoded.text,
                        rect = box,
                        confidence = decoded.confidence,
                        inkDensity = inkDensity,
                    ),
                )
            }
        }

        return recognized
    }

    private fun runSlaNetTable(
        tableCrop: Bitmap,
        tableFile: File,
        tableYml: File,
        ocrTokens: List<TableOcrToken>,
        nThreads: Int,
    ): String {
        val tableSession = getOrCreateSession(tableFile, nThreads)
        val tableDict = getCharacterDict(tableYml)
        val inputName = tableSession.inputNames.firstOrNull()
            ?: return SlaNetTableDecoder.decodeToHtml(FloatArray(0), FloatArray(0), 0, 0, emptyList(), 1f, 1f, ocrTokens)

        val (paddedBitmap, contentW, contentH) = padTopLeftSquare(tableCrop, TABLE_INPUT_SIDE)
        return try {
            createBgrImageNetTensor(paddedBitmap, width = TABLE_INPUT_SIDE, height = TABLE_INPUT_SIDE).use { tensor ->
                tableSession.run(mapOf(inputName to tensor)).use { outs ->
                    val quadsVal = outs.get("fetch_name_0").orElse(null)
                    val logitsVal = outs.get("fetch_name_1").orElse(null)
                    if (quadsVal == null || logitsVal == null) {
                        return@use SlaNetTableDecoder.decodeToHtml(
                            FloatArray(0), FloatArray(0), 0, 0, emptyList(), contentW, contentH, ocrTokens,
                        )
                    }
                    val quadsData = readFloatTensor(quadsVal)
                    val logitsData = readFloatTensor(logitsVal)
                    val shape = logitsData.shape
                    val timeSteps = if (shape.size >= 3) shape[1].toInt() else 0
                    val vocabSize = if (shape.size >= 3) shape[2].toInt() else 0
                    SlaNetTableDecoder.decodeToHtml(
                        structureLogits = logitsData.data,
                        cellQuads = quadsData.data,
                        timeSteps = timeSteps,
                        vocabSize = vocabSize,
                        tableDict = tableDict,
                        contentWidth = contentW,
                        contentHeight = contentH,
                        ocrTokens = ocrTokens,
                    )
                }
            }
        } finally {
            if (paddedBitmap !== tableCrop) paddedBitmap.recycle()
        }
    }

    /**
     * Groups individual OCR lines into cohesive Heading, Bold Emphasis, and Paragraph regions
     * using relative line height (`> 1.35x` median) and stroke ink density (`> 1.28x` median).
     */
    internal fun groupLinesIntoRegions(lines: List<RecognizedOcrLine>): List<ExtractedRegion> {
        val sortedHeights = lines.map { it.rect.height }.sorted()
        val medianHeight = sortedHeights[sortedHeights.size / 2].coerceAtLeast(0.01f)
        val sortedInk = lines.map { it.inkDensity }.sorted()
        val medianInk = sortedInk[sortedInk.size / 2].coerceAtLeast(0.02f)

        val regions = mutableListOf<ExtractedRegion>()
        val paraBuffer = mutableListOf<RecognizedOcrLine>()

        fun flushParagraph() {
            if (paraBuffer.isEmpty()) return
            val rect = NormalizedRect(
                left = paraBuffer.minOf { it.rect.left },
                top = paraBuffer.minOf { it.rect.top },
                right = paraBuffer.maxOf { it.rect.right },
                bottom = paraBuffer.maxOf { it.rect.bottom },
            ).clamped()
            val hasBold = paraBuffer.any { it.inkDensity > medianInk * 1.28f }
            val text = buildString {
                for ((i, line) in paraBuffer.withIndex()) {
                    val formatted = if (line.inkDensity > medianInk * 1.28f && paraBuffer.size > 1) {
                        "**${line.text}**"
                    } else {
                        line.text
                    }
                    if (i > 0) {
                        val startsStructured = STRUCTURED_LINE_REGEX.containsMatchIn(line.text.trimStart())
                        append(if (startsStructured) "\n" else " ")
                    }
                    append(formatted)
                }
            }
            val avgConf = paraBuffer.map { it.confidence }.average().toFloat()
            val idx = regions.size
            regions.add(
                ExtractedRegion(
                    index = idx,
                    code = "%02d".format(idx + 1),
                    label = if (hasBold) "Bold / Text" else "Text Block",
                    type = if (hasBold) OcrRegionType.EMPHASIS else OcrRegionType.TEXT,
                    rect = rect,
                    rawText = if (hasBold && paraBuffer.size == 1) "**$text**" else text,
                    confidence = avgConf,
                    verified = avgConf >= 0.80f,
                ),
            )
            paraBuffer.clear()
        }

        for (line in lines) {
            val isHeading = line.rect.height > medianHeight * 1.35f && line.text.length <= 120
            if (isHeading) {
                flushParagraph()
                val idx = regions.size
                regions.add(
                    ExtractedRegion(
                        index = idx,
                        code = "%02d".format(idx + 1),
                        label = "Heading",
                        type = OcrRegionType.HEADING,
                        rect = line.rect,
                        rawText = "# ${line.text}",
                        confidence = line.confidence,
                        verified = line.confidence >= 0.80f,
                    ),
                )
                continue
            }

            if (paraBuffer.isNotEmpty()) {
                val prev = paraBuffer.last()
                val verticalGap = line.rect.top - prev.rect.bottom
                val sameLine = abs(line.rect.top - prev.rect.top) < medianHeight * 0.5f
                val columnJumpUp = line.rect.top < prev.rect.top - medianHeight * 2.0f
                val columnJumpHoriz = abs(line.rect.left - prev.rect.left) > 0.22f && !sameLine
                if (columnJumpUp || columnJumpHoriz || (!sameLine && verticalGap > medianHeight * 1.4f)) {
                    flushParagraph()
                }
            }
            paraBuffer.add(line)
        }
        flushParagraph()
        return regions
    }

    private fun joinLinesWithEmphasis(lines: List<RecognizedOcrLine>): String {
        if (lines.isEmpty()) return ""
        val sortedInk = lines.map { it.inkDensity }.sorted()
        val medianInk = sortedInk[sortedInk.size / 2].coerceAtLeast(0.02f)
        return lines.joinToString(" ") { line ->
            if (lines.size >= 3 && line.inkDensity > medianInk * 1.28f) {
                "**${line.text}**"
            } else {
                line.text
            }
        }
    }

    private fun averageConfidence(lines: List<RecognizedOcrLine>, fallback: Float): Float =
        if (lines.isEmpty()) fallback else lines.map { it.confidence }.average().toFloat()

    private fun estimateInkDensity(crop: Bitmap): Float {
        val sample = preprocessor.capResolution(crop, 128)
        val w = sample.width
        val h = sample.height
        val pixels = IntArray(w * h)
        sample.getPixels(pixels, 0, w, 0, 0, w, h)
        if (sample !== crop) sample.recycle()
        var dark = 0
        for (c in pixels) {
            val luma = 0.299f * Color.red(c) + 0.587f * Color.green(c) + 0.114f * Color.blue(c)
            if (luma < 160f) dark++
        }
        return if (pixels.isEmpty()) 0f else dark.toFloat() / pixels.size.toFloat()
    }

    private fun rotateBitmap180(source: Bitmap): Bitmap {
        val matrix = Matrix().apply { postRotate(180f) }
        return Bitmap.createBitmap(source, 0, 0, source.width, source.height, matrix, true)
    }

    private fun padTopLeftSquare(source: Bitmap, targetSize: Int): Triple<Bitmap, Float, Float> {
        val scale = minOf(
            targetSize.toFloat() / source.width.coerceAtLeast(1).toFloat(),
            targetSize.toFloat() / source.height.coerceAtLeast(1).toFloat(),
        )
        val scaledW = (source.width * scale).roundToInt().coerceIn(1, targetSize)
        val scaledH = (source.height * scale).roundToInt().coerceIn(1, targetSize)
        val scaled = Bitmap.createScaledBitmap(source, scaledW, scaledH, true)
        val canvasBitmap = Bitmap.createBitmap(targetSize, targetSize, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(canvasBitmap)
        canvas.drawColor(Color.BLACK)
        canvas.drawBitmap(scaled, 0f, 0f, null)
        if (scaled !== source) scaled.recycle()
        return Triple(canvasBitmap, scaledW.toFloat(), scaledH.toFloat())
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
        return OnnxTensor.createTensor(getEnvironment(), FloatBuffer.wrap(nchw), longArrayOf(1L, 3L, height.toLong(), width.toLong()))
    }

    private fun createBgrImageNetTensor(bitmap: Bitmap, width: Int, height: Int): OnnxTensor {
        val resized = if (bitmap.width == width && bitmap.height == height) {
            bitmap
        } else {
            Bitmap.createScaledBitmap(bitmap, width, height, true)
        }
        val pixels = IntArray(width * height)
        resized.getPixels(pixels, 0, width, 0, 0, width, height)
        if (resized !== bitmap) resized.recycle()
        val nchw = PaddleTensorPreprocessor.argbToBgrImageNetNchw(pixels, width, height)
        return OnnxTensor.createTensor(getEnvironment(), FloatBuffer.wrap(nchw), longArrayOf(1L, 3L, height.toLong(), width.toLong()))
    }

    private fun createBgrSymmetricTensor(bitmap: Bitmap, width: Int, height: Int): OnnxTensor {
        val resized = if (bitmap.width == width && bitmap.height == height) {
            bitmap
        } else {
            Bitmap.createScaledBitmap(bitmap, width, height, true)
        }
        val pixels = IntArray(width * height)
        resized.getPixels(pixels, 0, width, 0, 0, width, height)
        if (resized !== bitmap) resized.recycle()
        val nchw = PaddleTensorPreprocessor.argbToBgrSymmetricNchw(pixels, width, height)
        return OnnxTensor.createTensor(getEnvironment(), FloatBuffer.wrap(nchw), longArrayOf(1L, 3L, height.toLong(), width.toLong()))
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
        const val DOCLAYOUT_INPUT_SIDE = 800
        const val OCR_DET_INPUT_SIDE = 1280
        const val CLS_INPUT_W = 160
        const val CLS_INPUT_H = 80
        const val REC_INPUT_H = 48
        const val REC_MAX_WIDTH = 1600
        const val TABLE_INPUT_SIDE = 488

        private val STRUCTURED_LINE_REGEX = Regex("^(\\d+\\.\\s|[A-D]\\.\\s)")
    }
}
