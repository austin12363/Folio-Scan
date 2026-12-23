package com.folioscan.ocr

import android.graphics.Bitmap
import android.graphics.Color
import com.folioscan.data.ScanRepository
import com.folioscan.data.models.ModelCatalog
import com.folioscan.data.models.ModelDownloadManager
import com.folioscan.imaging.DocumentPreprocessor
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min

/**
 * Pure-Kotlin projection-profile layout segmenter (JVM-testable fallback when
 * `pp_doclayout_v4.onnx` is not downloaded on device).
 */
object ProjectionProfileSegmenter {

    fun horizontalProjection(
        gray: FloatArray,
        width: Int,
        height: Int,
        inkThreshold: Float = 0.78f,
    ): FloatArray {
        val profile = FloatArray(height)
        if (width <= 0 || height <= 0 || gray.size != width * height) return profile
        val invW = 1f / width.toFloat()
        for (y in 0 until height) {
            val row = y * width
            var dark = 0
            for (x in 0 until width) {
                if (gray[row + x] < inkThreshold) dark++
            }
            profile[y] = dark * invW
        }
        return profile
    }

    fun verticalProjection(
        gray: FloatArray,
        width: Int,
        height: Int,
        yStart: Int,
        yEnd: Int,
        inkThreshold: Float = 0.78f,
    ): FloatArray {
        val profile = FloatArray(width)
        val top = yStart.coerceIn(0, height)
        val bottom = yEnd.coerceIn(top, height)
        val span = bottom - top
        if (width <= 0 || span <= 0 || gray.size != width * height) return profile
        val invH = 1f / span.toFloat()
        for (x in 0 until width) {
            var dark = 0
            for (y in top until bottom) {
                if (gray[y * width + x] < inkThreshold) dark++
            }
            profile[x] = dark * invH
        }
        return profile
    }

    fun segment(
        gray: FloatArray,
        width: Int,
        height: Int,
        inkThreshold: Float = 0.78f,
        minBandHeightFraction: Float = 0.025f,
        mergeGapFraction: Float = 0.028f,
    ): List<DetectedRegion> {
        if (width < 8 || height < 8 || gray.size != width * height) {
            return listOf(fullPageFallback())
        }

        val hProj = horizontalProjection(gray, width, height, inkThreshold)
        val maxRowInk = hProj.maxOrNull() ?: 0f
        if (maxRowInk < 0.015f) {
            return listOf(fullPageFallback(confidence = 0.50f))
        }

        val rowThreshold = max(0.010f, maxRowInk * 0.08f)
        val rawBands = mutableListOf<IntRange>()
        var bandStart = -1
        for (y in 0 until height) {
            if (hProj[y] >= rowThreshold) {
                if (bandStart == -1) bandStart = y
            } else if (bandStart != -1) {
                rawBands.add(bandStart until y)
                bandStart = -1
            }
        }
        if (bandStart != -1) {
            rawBands.add(bandStart until height)
        }
        if (rawBands.isEmpty()) return listOf(fullPageFallback())

        val maxMergeGapPx = max(2, (height * mergeGapFraction).toInt())
        val mergedBands = mutableListOf<IntRange>()
        var currentStart = rawBands[0].first
        var currentEnd = rawBands[0].last
        for (i in 1 until rawBands.size) {
            val next = rawBands[i]
            val gap = next.first - currentEnd - 1
            if (gap <= maxMergeGapPx) {
                currentEnd = next.last
            } else {
                mergedBands.add(currentStart..currentEnd)
                currentStart = next.first
                currentEnd = next.last
            }
        }
        mergedBands.add(currentStart..currentEnd)

        val minBandPx = max(2, (height * minBandHeightFraction).toInt())
        val validBands = mergedBands.filter { (it.last - it.first + 1) >= minBandPx }
            .ifEmpty { listOf(mergedBands.first().first..mergedBands.last().last) }

        val regions = mutableListOf<DetectedRegion>()
        val invW = 1f / width.toFloat()
        val invH = 1f / height.toFloat()

        for ((idx, band) in validBands.withIndex()) {
            val y0 = band.first
            val y1 = band.last + 1
            val vProj = verticalProjection(gray, width, height, y0, y1, inkThreshold)
            val maxColInk = vProj.maxOrNull() ?: 0f
            val colThreshold = max(0.01f, maxColInk * 0.06f)

            var x0 = 0
            while (x0 < width && vProj[x0] < colThreshold) x0++
            var x1 = width - 1
            while (x1 > x0 && vProj[x1] < colThreshold) x1--
            if (x1 <= x0) {
                x0 = 0
                x1 = width - 1
            }

            val bandHeightPx = y1 - y0
            val bandWidthPx = (x1 - x0 + 1).coerceAtLeast(1)

            val hFrac = bandHeightPx * invH
            val topFrac = y0 * invH
            val leftFrac = x0 * invW
            val rightFrac = (x1 + 1) * invW
            val bottomFrac = y1 * invH

            val avgInk = (y0 until y1).map { hProj[it] }.average().toFloat()
            val peakHorizLine = (y0 until y1).maxOf { hProj[it] }
            val horizRuleCount = (y0 until y1).count { hProj[it] > max(0.48f, (rightFrac - leftFrac) * 0.65f) }
            val vertRuleCount = (x0..x1).count { vProj[it] > 0.52f }

            val leftMargin = leftFrac
            val rightMargin = 1f - rightFrac
            val isCentered = abs(leftMargin - rightMargin) < 0.14f && (rightFrac - leftFrac) < 0.78f

            val type = classifyRegion(
                index = idx,
                topFrac = topFrac,
                heightFrac = hFrac,
                widthFrac = rightFrac - leftFrac,
                avgInk = avgInk,
                peakHorizLine = peakHorizLine,
                horizRuleCount = horizRuleCount,
                vertRuleCount = vertRuleCount,
                isCentered = isCentered,
                bandAspect = bandWidthPx.toFloat() / bandHeightPx.toFloat(),
            )

            val label = when (type) {
                OcrRegionType.HEADING -> "Heading"
                OcrRegionType.TABLE -> "Table"
                OcrRegionType.EQUATION -> "Formula"
                OcrRegionType.CHART -> "Chart"
                OcrRegionType.SEAL -> "Seal"
                OcrRegionType.EMPHASIS -> "Bold / Italic"
                OcrRegionType.FIGURE -> "Figure"
                OcrRegionType.TEXT -> "Text"
            }

            val rect = NormalizedRect(
                left = max(0f, leftFrac - 0.01f),
                top = max(0f, topFrac - 0.008f),
                right = min(1f, rightFrac + 0.01f),
                bottom = min(1f, bottomFrac + 0.008f),
            ).clamped()

            regions.add(
                DetectedRegion(
                    index = idx,
                    code = "%02d".format(idx + 1),
                    label = label,
                    type = type,
                    rect = rect,
                    confidence = 0.90f,
                ),
            )
        }

        return regions
    }

    private fun classifyRegion(
        index: Int,
        topFrac: Float,
        heightFrac: Float,
        widthFrac: Float,
        avgInk: Float,
        peakHorizLine: Float,
        horizRuleCount: Int,
        vertRuleCount: Int,
        isCentered: Boolean,
        bandAspect: Float,
    ): OcrRegionType {
        if ((horizRuleCount >= 2 && vertRuleCount >= 2) ||
            (horizRuleCount >= 3 && heightFrac >= 0.14f) ||
            (peakHorizLine >= 0.62f && vertRuleCount >= 3 && heightFrac >= 0.12f)
        ) {
            return OcrRegionType.TABLE
        }
        if (index == 0 && topFrac < 0.25f && heightFrac in 0.025f..0.14f && widthFrac >= 0.25f) {
            return OcrRegionType.HEADING
        }
        if (isCentered && heightFrac in 0.04f..0.24f && avgInk < 0.26f && bandAspect > 1.4f) {
            return OcrRegionType.EQUATION
        }
        if (avgInk > 0.42f && heightFrac >= 0.18f) {
            return OcrRegionType.FIGURE
        }
        return OcrRegionType.TEXT
    }

    private fun fullPageFallback(confidence: Float = 0.70f): DetectedRegion = DetectedRegion(
        index = 0,
        code = "01",
        label = "Full Page",
        type = OcrRegionType.TEXT,
        rect = NormalizedRect(0.03f, 0.03f, 0.97f, 0.97f),
        confidence = confidence,
    )
}

/**
 * FolioScan v2.0 exclusive **PaddleOCR-VL-1.8 + PP-DocLayoutV4** offline pipeline:
 * - `AUTO`: Stage 1 `PP-DocLayoutV4` ONNX (D²RO reading order, with `ProjectionProfileSegmenter`
 *   fallback) -> Stage 2 per-region skewed-quad rectification + `LlamaJniBridge` VLM prompt dispatch
 *   + specialized post-processors (`OtslToHtmlConverter`, `FormulaFormatter`, `ChartOutputFormatter`,
 *   `SpottingOutputParser`).
 * - Direct modes (`OCR`, `TABLE`, `FORMULA`, `CHART`, `SEAL`, `SPOTTING`): sends the full cropped
 *   page directly with that official prompt.
 * - `reRunSingleRegion`: re-executes one cropped region with a chosen task mode from `DocumentScreen`.
 */
class TwoStageOcrPipeline(
    private val modelDownloadManager: ModelDownloadManager,
    private val preprocessor: DocumentPreprocessor = DocumentPreprocessor(),
    private val scanRepository: ScanRepository? = null,
    private val onnxRuntime: PaddleOnnxRuntime = PaddleOnnxRuntime(),
) : OcrEngine {

    private val cancelled = AtomicBoolean(false)

    override fun checkStatus(modelId: String): OcrEngineStatus {
        return when {
            !LlamaJniBridge.isLibraryLoaded || !LlamaJniBridge.isLlamaCppLinked() ->
                OcrEngineStatus.NATIVE_LIB_UNAVAILABLE
            modelDownloadManager.isModelInstalled(ModelCatalog.MODEL_ID_PADDLE_VL_1_8) ->
                OcrEngineStatus.READY
            else -> OcrEngineStatus.MODEL_WEIGHTS_MISSING
        }
    }

    override fun cancel() {
        cancelled.set(true)
        LlamaJniBridge.requestCancel()
    }

    override suspend fun run(
        sourceBitmap: Bitmap,
        options: OcrRunOptions,
        onProgress: (OcrProgress) -> Unit,
    ): OcrResult = withContext(Dispatchers.Default) {
        cancelled.set(false)
        val startMs = System.currentTimeMillis()
        val modelSpec = ModelCatalog.defaultModel
        val engineToken = modelSpec.token
        val initialStatus = checkStatus(modelSpec.id)

        onProgress(
            OcrProgress(
                stage = OcrStage.PREPROCESSING,
                currentRegionIndex = 0,
                totalRegions = 0,
                activeLabel = "Dewarp & Enhance",
                progressFraction = 0.08f,
                message = "Leveling illumination & capping edge at ${options.maxCropResolutionPx}px",
                engineToken = engineToken,
                status = initialStatus,
            ),
        )
        checkCancelled()

        val preprocessed = preprocessor.preprocess(
            source = sourceBitmap,
            overrideQuad = options.overrideQuad,
            softGrayscale = options.softGrayscale,
            maxResolutionPx = options.maxCropResolutionPx,
        )
        val pageBitmap = preprocessed.bitmap
        val processedPath = scanRepository?.saveBitmap(
            documentId = options.documentId,
            fileName = "page_${options.pageIndex}.jpg",
            bitmap = pageBitmap,
        )

        val result = if (options.taskMode != PaddleVlTaskMode.AUTO) {
            runDirectTaskMode(pageBitmap, options, engineToken, initialStatus, onProgress)
        } else {
            runAutoTwoStage(pageBitmap, options, engineToken, initialStatus, onProgress)
        }

        if (pageBitmap !== sourceBitmap) {
            pageBitmap.recycle()
        }

        val elapsedMs = (System.currentTimeMillis() - startMs).coerceAtLeast(1L)
        val suggestedTitle = deriveSuggestedTitle(result.regions)

        onProgress(
            OcrProgress(
                stage = OcrStage.COMPLETE,
                currentRegionIndex = result.regions.size,
                totalRegions = result.regions.size,
                activeLabel = "Complete",
                progressFraction = 1.0f,
                message = result.statusMessage,
                engineToken = engineToken,
                status = result.status,
            ),
        )

        result.copy(
            elapsedMs = elapsedMs,
            processedImagePath = processedPath,
            suggestedTitle = suggestedTitle,
        )
    }

    /**
     * Re-runs a single region crop with an explicit [taskMode] from `DocumentScreen`.
     * Returns `(formattedRawText, usedNativeInference)`.
     */
    suspend fun reRunSingleRegion(
        cropBitmap: Bitmap,
        taskMode: PaddleVlTaskMode,
        options: OcrRunOptions,
    ): Pair<String, Boolean> = withContext(Dispatchers.Default) {
        val effectiveMode = if (taskMode == PaddleVlTaskMode.AUTO) PaddleVlTaskMode.OCR else taskMode
        val installed = modelDownloadManager.installedFiles(ModelCatalog.MODEL_ID_PADDLE_VL_1_8)
        val ggufFile = installed?.ggufFile
        val mmprojFile = installed?.mmprojFile

        if (ggufFile == null || mmprojFile == null || !LlamaJniBridge.isLlamaCppLinked()) {
            return@withContext ("PaddleOCR-VL-1.8 weights not downloaded yet. Open Settings to download (987 MB)." to false)
        }

        val pixels = IntArray(cropBitmap.width * cropBitmap.height)
        cropBitmap.getPixels(pixels, 0, cropBitmap.width, 0, 0, cropBitmap.width, cropBitmap.height)
        when (
            val outcome = LlamaJniBridge.inferRegion(
                modelFile = ggufFile,
                mmprojFile = mmprojFile,
                argbPixels = pixels,
                width = cropBitmap.width,
                height = cropBitmap.height,
                prompt = effectiveMode.prompt,
                useVulkan = false,
                nThreads = options.nThreads,
                nCtx = options.nCtx,
            )
        ) {
            is NativeInferenceResult.Success -> formatOutput(outcome.text, effectiveMode) to true
            is NativeInferenceResult.Unavailable -> outcome.reason to false
            is NativeInferenceResult.Error -> "Inference error: ${outcome.reason}" to false
        }
    }

    private suspend fun runDirectTaskMode(
        pageBitmap: Bitmap,
        options: OcrRunOptions,
        engineToken: String,
        initialStatus: OcrEngineStatus,
        onProgress: (OcrProgress) -> Unit,
    ): OcrResult {
        val mode = options.taskMode
        onProgress(
            OcrProgress(
                stage = OcrStage.REGION_OCR,
                currentRegionIndex = 1,
                totalRegions = 1,
                activeLabel = mode.label,
                progressFraction = 0.50f,
                message = "Running PaddleOCR-VL-1.8 · ${mode.label}",
                engineToken = engineToken,
                status = initialStatus,
            ),
        )
        checkCancelled()

        val (rawText, usedNative) = reRunSingleRegion(pageBitmap, mode, options)
        val regionType = when (mode) {
            PaddleVlTaskMode.TABLE -> OcrRegionType.TABLE
            PaddleVlTaskMode.FORMULA -> OcrRegionType.EQUATION
            PaddleVlTaskMode.CHART -> OcrRegionType.CHART
            PaddleVlTaskMode.SEAL -> OcrRegionType.SEAL
            else -> OcrRegionType.TEXT
        }
        val region = ExtractedRegion(
            index = 0,
            code = "01",
            label = mode.label,
            type = regionType,
            rect = NormalizedRect(0.0f, 0.0f, 1.0f, 1.0f),
            rawText = rawText,
            confidence = if (usedNative) 0.94f else 0f,
            verified = usedNative,
            taskMode = mode,
            pageIndex = options.pageIndex,
        )
        return OcrResult(
            documentId = options.documentId,
            modelToken = engineToken,
            regions = listOf(region),
            rawMarkdown = rawText,
            dpi = options.dpi,
            elapsedMs = 1L,
            status = if (usedNative) OcrEngineStatus.READY else initialStatus,
            usedNativeInference = usedNative,
            statusMessage = if (usedNative) "Complete (${mode.label})" else rawText,
        )
    }

    private suspend fun runAutoTwoStage(
        pageBitmap: Bitmap,
        options: OcrRunOptions,
        engineToken: String,
        initialStatus: OcrEngineStatus,
        onProgress: (OcrProgress) -> Unit,
    ): OcrResult {
        val docLayoutFile = modelDownloadManager.findArtifactFile(
            ModelCatalog.MODEL_ID_PADDLE_VL_1_8,
            ModelCatalog.FILE_PP_DOCLAYOUT_V4,
        )
        val docLayoutYml = modelDownloadManager.findArtifactFile(
            ModelCatalog.MODEL_ID_PADDLE_VL_1_8,
            ModelCatalog.FILE_PP_DOCLAYOUT_V4_YML,
        )
        val layoutLabel = if (docLayoutFile != null) "PP-DocLayoutV4" else "Projection Layout"

        onProgress(
            OcrProgress(
                stage = OcrStage.LAYOUT_DETECTION,
                currentRegionIndex = 0,
                totalRegions = 0,
                activeLabel = layoutLabel,
                progressFraction = 0.20f,
                message = "Analyzing layout with $layoutLabel",
                engineToken = engineToken,
                status = initialStatus,
            ),
        )
        checkCancelled()

        val detectedRegions = when (
            val onnx = onnxRuntime.detectLayoutRegions(
                bitmap = pageBitmap,
                docLayoutFile = docLayoutFile,
                docLayoutYmlFile = docLayoutYml,
                nThreads = options.nThreads,
            )
        ) {
            is OnnxInferenceResult.Success -> onnx.value.ifEmpty { detectRegionsProjectionProfile(pageBitmap) }
            else -> detectRegionsProjectionProfile(pageBitmap)
        }
        val total = detectedRegions.size.coerceAtLeast(1)

        val installed = modelDownloadManager.installedFiles(ModelCatalog.MODEL_ID_PADDLE_VL_1_8)
        val ggufFile = installed?.ggufFile
        val mmprojFile = installed?.mmprojFile

        val extracted = mutableListOf<ExtractedRegion>()
        var usedNativeAny = false
        var finalStatus = initialStatus
        var statusMessage = when (initialStatus) {
            OcrEngineStatus.READY -> "Parsed ${detectedRegions.size} regions with $engineToken"
            OcrEngineStatus.NATIVE_LIB_UNAVAILABLE ->
                "Detected ${detectedRegions.size} regions ($layoutLabel). Native llama.cpp unavailable."
            OcrEngineStatus.MODEL_WEIGHTS_MISSING ->
                "Detected ${detectedRegions.size} regions ($layoutLabel). Download PaddleOCR-VL-1.8 in Settings."
            else -> "Detected ${detectedRegions.size} regions."
        }

        for ((idx, region) in detectedRegions.withIndex()) {
            checkCancelled()
            val progressFraction = 0.24f + (idx.toFloat() / total.toFloat()) * 0.68f
            onProgress(
                OcrProgress(
                    stage = OcrStage.REGION_OCR,
                    currentRegionIndex = idx + 1,
                    totalRegions = total,
                    activeLabel = region.label,
                    progressFraction = progressFraction,
                    message = "Reading ${region.label} (${idx + 1}/$total)",
                    engineToken = engineToken,
                    status = finalStatus,
                ),
            )

            // Rectify skewed quad crops when PP-DocLayoutV4 supplied a 4-corner quad.
            val crop = if (region.quad != null && region.quad.isConvex() && region.quad.area() >= 0.002f) {
                preprocessor.dewarpPerspective(pageBitmap, region.quad, options.maxCropResolutionPx)
            } else {
                preprocessor.cropNormalizedRegion(
                    source = pageBitmap,
                    normLeft = region.rect.left,
                    normTop = region.rect.top,
                    normRight = region.rect.right,
                    normBottom = region.rect.bottom,
                    maxEdgePx = options.maxCropResolutionPx,
                )
            }

            val shouldSaveCrop = options.saveRegionCrops ||
                region.type == OcrRegionType.FIGURE ||
                region.type == OcrRegionType.CHART ||
                region.type == OcrRegionType.SEAL
            val cropPath = if (shouldSaveCrop && scanRepository != null) {
                scanRepository.saveBitmap(
                    documentId = options.documentId,
                    fileName = "p${options.pageIndex}_region_${region.code}.png",
                    bitmap = crop,
                    format = Bitmap.CompressFormat.PNG,
                    quality = 100,
                )
            } else {
                null
            }

            val taskMode = taskModeForRegionType(region.type)
            val skipVlm = region.type == OcrRegionType.FIGURE ||
                (region.type == OcrRegionType.CHART && !options.recognizeCharts) ||
                (region.type == OcrRegionType.SEAL && !options.recognizeSeals)

            val rawText: String
            val verified: Boolean
            if (skipVlm) {
                rawText = if (cropPath != null) "![${region.label}]($cropPath)" else "[${region.label}]"
                verified = true
            } else if (ggufFile != null && mmprojFile != null && LlamaJniBridge.isLlamaCppLinked()) {
                val pixels = IntArray(crop.width * crop.height)
                crop.getPixels(pixels, 0, crop.width, 0, 0, crop.width, crop.height)
                when (
                    val result = LlamaJniBridge.inferRegion(
                        modelFile = ggufFile,
                        mmprojFile = mmprojFile,
                        argbPixels = pixels,
                        width = crop.width,
                        height = crop.height,
                        prompt = taskMode.prompt,
                        useVulkan = false,
                        nThreads = options.nThreads,
                        nCtx = options.nCtx,
                    )
                ) {
                    is NativeInferenceResult.Success -> {
                        val formatted = formatOutput(result.text, taskMode)
                        rawText = if (region.type == OcrRegionType.HEADING && !formatted.startsWith("#")) {
                            "# $formatted"
                        } else {
                            formatted
                        }
                        verified = region.confidence >= 0.85f && rawText.isNotBlank()
                        usedNativeAny = true
                        finalStatus = OcrEngineStatus.READY
                    }
                    is NativeInferenceResult.Unavailable -> {
                        rawText = statusMessage
                        verified = false
                        finalStatus = result.status
                        statusMessage = result.reason
                    }
                    is NativeInferenceResult.Error -> {
                        rawText = "Error: ${result.reason}"
                        verified = false
                        finalStatus = OcrEngineStatus.MODEL_LOAD_FAILED
                        statusMessage = result.reason
                    }
                }
            } else {
                rawText = "<!-- Region ${region.code} (${region.label}) awaiting $engineToken -->"
                verified = false
            }

            if (crop !== pageBitmap) {
                crop.recycle()
            }

            extracted.add(
                ExtractedRegion(
                    index = idx,
                    code = region.code,
                    label = region.label,
                    type = region.type,
                    rect = region.rect,
                    rawText = rawText,
                    confidence = region.confidence,
                    verified = verified,
                    cropImagePath = cropPath,
                    taskMode = taskMode,
                    pageIndex = options.pageIndex,
                ),
            )
        }

        onProgress(
            OcrProgress(
                stage = OcrStage.ASSEMBLING,
                currentRegionIndex = total,
                totalRegions = total,
                activeLabel = "Assembling",
                progressFraction = 0.96f,
                message = "Saving ${extracted.size} regions",
                engineToken = engineToken,
                status = finalStatus,
            ),
        )

        return OcrResult(
            documentId = options.documentId,
            modelToken = engineToken,
            regions = extracted,
            rawMarkdown = extracted.joinToString("\n\n") { it.rawText },
            dpi = options.dpi,
            elapsedMs = 1L,
            status = finalStatus,
            usedNativeInference = usedNativeAny,
            statusMessage = statusMessage,
        )
    }

    private fun formatOutput(raw: String, mode: PaddleVlTaskMode): String = when (mode) {
        PaddleVlTaskMode.TABLE -> OtslToHtmlConverter.convert(raw)
        PaddleVlTaskMode.FORMULA -> FormulaFormatter.format(raw, isDisplay = true)
        PaddleVlTaskMode.CHART -> ChartOutputFormatter.format(raw)
        PaddleVlTaskMode.SPOTTING -> SpottingOutputParser.parse(raw).plainText
        PaddleVlTaskMode.SEAL,
        PaddleVlTaskMode.OCR,
        PaddleVlTaskMode.AUTO,
        -> raw.trim()
    }

    private fun detectRegionsProjectionProfile(pageBitmap: Bitmap): List<DetectedRegion> {
        val working = preprocessor.capResolution(pageBitmap, 512)
        val w = working.width
        val h = working.height
        val pixels = IntArray(w * h)
        working.getPixels(pixels, 0, w, 0, 0, w, h)
        if (working !== pageBitmap) working.recycle()
        val gray = FloatArray(w * h)
        for (i in pixels.indices) {
            val c = pixels[i]
            gray[i] = (0.299f * Color.red(c) + 0.587f * Color.green(c) + 0.114f * Color.blue(c)) / 255f
        }
        return ProjectionProfileSegmenter.segment(gray, w, h)
    }

    private fun deriveSuggestedTitle(regions: List<ExtractedRegion>): String? {
        val heading = regions.firstOrNull { it.type == OcrRegionType.HEADING && it.rawText.isNotBlank() }?.rawText
        val candidate = heading
            ?: regions.firstOrNull {
                val t = it.rawText.trim()
                t.isNotEmpty() && !t.startsWith("<!--") && !t.startsWith("<table") && !t.startsWith("![")
            }?.rawText
            ?: return null
        val cleaned = candidate
            .removePrefix("#")
            .replace(Regex("[*_`]+"), "")
            .replace(Regex("\\s+"), " ")
            .trim()
        return cleaned.takeIf { it.isNotEmpty() }?.take(60)
    }

    private fun checkCancelled() {
        if (cancelled.get()) {
            throw CancellationException("OCR pipeline cancelled")
        }
    }

    companion object {
        const val PROMPT_PADDLE_OCR = "<__media__>OCR:"
        const val PROMPT_PADDLE_TABLE = "<__media__>Table Recognition:"
        const val PROMPT_PADDLE_FORMULA = "<__media__>Formula Recognition:"
        const val PROMPT_PADDLE_CHART = "<__media__>Chart Recognition:"
        const val PROMPT_PADDLE_SEAL = "<__media__>Seal Recognition:"
        const val PROMPT_PADDLE_SPOTTING = "<__media__>Spotting:"

        fun taskModeForRegionType(type: OcrRegionType): PaddleVlTaskMode = when (type) {
            OcrRegionType.TABLE -> PaddleVlTaskMode.TABLE
            OcrRegionType.EQUATION -> PaddleVlTaskMode.FORMULA
            OcrRegionType.CHART -> PaddleVlTaskMode.CHART
            OcrRegionType.SEAL -> PaddleVlTaskMode.SEAL
            else -> PaddleVlTaskMode.OCR
        }

        fun paddleOcrVlPrompt(type: OcrRegionType): String = taskModeForRegionType(type).prompt
    }
}
