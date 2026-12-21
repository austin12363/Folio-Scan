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
 * `pp_doclayout.onnx` is not downloaded on device).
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
                OcrRegionType.HEADING -> "Heading (H1)"
                OcrRegionType.TABLE -> "Merged Table"
                OcrRegionType.EQUATION -> "LaTeX Equation"
                OcrRegionType.EMPHASIS -> "Bold / Italic"
                OcrRegionType.FIGURE -> "Figure Plate"
                OcrRegionType.TEXT -> "Body Text"
            }

            val confidence = when (type) {
                OcrRegionType.TABLE -> if (horizRuleCount >= 2 && vertRuleCount >= 2) 0.96f else 0.89f
                OcrRegionType.HEADING -> 0.95f
                OcrRegionType.EQUATION -> 0.86f
                OcrRegionType.EMPHASIS, OcrRegionType.TEXT -> 0.94f
                OcrRegionType.FIGURE -> 0.88f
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
                    confidence = confidence,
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
        return if (index <= 1) OcrRegionType.EMPHASIS else OcrRegionType.TEXT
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
 * FolioScan's offline 3-tier **PaddleOCR** pipeline:
 * 1. `pp_ocr_v5` -> [PaddleOnnxRuntime.runPpOcrV5] (`det -> cls -> rec`, ONNX Runtime Mobile)
 * 2. `pp_structure_v3` -> [PaddleOnnxRuntime.runPpStructureV3] (`PP-DocLayout -> SLANet-Plus + PP-FormulaNet + PP-OCRv5`)
 * 3. `paddle_ocr_vl` -> Stage 1 layout (`PP-DocLayout` ONNX if installed, else [ProjectionProfileSegmenter])
 *    -> Stage 2 native-resolution crops dispatched to [LlamaJniBridge] with official PaddleOCR-VL prompts:
 *    `<__media__>OCR:`, `<__media__>Table Recognition:`, `<__media__>Formula Recognition:`.
 */
class TwoStageOcrPipeline(
    private val modelDownloadManager: ModelDownloadManager,
    private val preprocessor: DocumentPreprocessor = DocumentPreprocessor(),
    private val scanRepository: ScanRepository? = null,
    private val onnxRuntime: PaddleOnnxRuntime = PaddleOnnxRuntime(preprocessor),
) : OcrEngine {

    private val cancelled = AtomicBoolean(false)

    override fun checkStatus(modelId: String): OcrEngineStatus {
        return when (modelId) {
            ModelCatalog.MODEL_ID_PP_OCR_V5,
            ModelCatalog.MODEL_ID_PP_STRUCTURE_V3,
            -> if (modelDownloadManager.isModelInstalled(modelId)) {
                OcrEngineStatus.READY
            } else {
                OcrEngineStatus.MODEL_WEIGHTS_MISSING
            }

            ModelCatalog.MODEL_ID_PADDLE_VL -> when {
                !LlamaJniBridge.isLibraryLoaded || !LlamaJniBridge.isLlamaCppLinked() ->
                    OcrEngineStatus.NATIVE_LIB_UNAVAILABLE
                modelDownloadManager.isModelInstalled(modelId) -> OcrEngineStatus.READY
                else -> OcrEngineStatus.MODEL_WEIGHTS_MISSING
            }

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
        val modelSpec = ModelCatalog.findById(options.modelId)
            ?: ModelCatalog.requireById(ModelCatalog.MODEL_ID_PP_OCR_V5)
        val engineToken = modelSpec.token
        val initialStatus = checkStatus(modelSpec.id)

        onProgress(
            OcrProgress(
                stage = OcrStage.PREPROCESSING,
                currentRegionIndex = 0,
                totalRegions = 0,
                activeLabel = "Dewarp & Soft Grayscale",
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
            fileName = "plate_processed.jpg",
            bitmap = pageBitmap,
        )

        val result = when (modelSpec.id) {
            ModelCatalog.MODEL_ID_PP_OCR_V5 ->
                runOnnxPpOcrV5(pageBitmap, options, engineToken, onProgress)

            ModelCatalog.MODEL_ID_PP_STRUCTURE_V3 ->
                runOnnxPpStructureV3(pageBitmap, options, engineToken, onProgress)

            else ->
                runPaddleOcrVl(pageBitmap, options, engineToken, initialStatus, onProgress)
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

    private fun deriveSuggestedTitle(regions: List<ExtractedRegion>): String? {
        val heading = regions.firstOrNull { it.type == OcrRegionType.HEADING && it.rawText.isNotBlank() }?.rawText
        val candidate = heading
            ?: regions.firstOrNull {
                val t = it.rawText.trim()
                t.isNotEmpty() && !t.startsWith("<!--") && !t.startsWith("<table")
            }?.rawText
            ?: return null
        val cleaned = candidate
            .removePrefix("#")
            .replace(Regex("[*_`]+"), "")
            .replace(Regex("\\s+"), " ")
            .trim()
        return cleaned.takeIf { it.isNotEmpty() }?.take(60)
    }

    private fun runOnnxPpOcrV5(
        pageBitmap: Bitmap,
        options: OcrRunOptions,
        engineToken: String,
        onProgress: (OcrProgress) -> Unit,
    ): OcrResult {
        onProgress(
            OcrProgress(
                stage = OcrStage.LAYOUT_DETECTION,
                currentRegionIndex = 0,
                totalRegions = 0,
                activeLabel = "PP-OCRv5 DBNet",
                progressFraction = 0.20f,
                message = "Running ONNX Mobile text detection (det -> cls -> rec)",
                engineToken = engineToken,
                status = checkStatus(ModelCatalog.MODEL_ID_PP_OCR_V5),
            ),
        )
        checkCancelled()

        val installed = modelDownloadManager.installedFiles(ModelCatalog.MODEL_ID_PP_OCR_V5)
        return when (
            val outcome = onnxRuntime.runPpOcrV5(pageBitmap, installed, options) { idx, total, label ->
                val frac = 0.25f + (idx.toFloat() / total.toFloat()) * 0.65f
                onProgress(
                    OcrProgress(
                        stage = OcrStage.REGION_OCR,
                        currentRegionIndex = idx,
                        totalRegions = total,
                        activeLabel = label,
                        progressFraction = frac,
                        message = "PP-OCRv5 rec $idx/$total · $label",
                        engineToken = engineToken,
                        status = OcrEngineStatus.READY,
                    ),
                )
            }
        ) {
            is OnnxInferenceResult.Success -> OcrResult(
                documentId = options.documentId,
                modelToken = engineToken,
                regions = outcome.value,
                rawMarkdown = outcome.value.joinToString("\n\n") { it.rawText },
                dpi = options.dpi,
                elapsedMs = 1L,
                status = OcrEngineStatus.READY,
                usedNativeInference = true,
                statusMessage = "PP-OCRv5 Mobile ONNX completed (${outcome.value.size} regions).",
            )

            is OnnxInferenceResult.Unavailable -> buildOfflineFallbackResult(
                pageBitmap = pageBitmap,
                options = options,
                engineToken = engineToken,
                status = outcome.status,
                reason = outcome.reason,
            )

            is OnnxInferenceResult.Error -> buildOfflineFallbackResult(
                pageBitmap = pageBitmap,
                options = options,
                engineToken = engineToken,
                status = OcrEngineStatus.MODEL_LOAD_FAILED,
                reason = outcome.reason,
            )
        }
    }

    private fun runOnnxPpStructureV3(
        pageBitmap: Bitmap,
        options: OcrRunOptions,
        engineToken: String,
        onProgress: (OcrProgress) -> Unit,
    ): OcrResult {
        onProgress(
            OcrProgress(
                stage = OcrStage.LAYOUT_DETECTION,
                currentRegionIndex = 0,
                totalRegions = 0,
                activeLabel = "PP-DocLayout ONNX",
                progressFraction = 0.20f,
                message = "Running PP-StructureV3 (layout + SLANet-Plus + PP-FormulaNet)",
                engineToken = engineToken,
                status = checkStatus(ModelCatalog.MODEL_ID_PP_STRUCTURE_V3),
            ),
        )
        checkCancelled()

        val installed = modelDownloadManager.installedFiles(ModelCatalog.MODEL_ID_PP_STRUCTURE_V3)
        return when (
            val outcome = onnxRuntime.runPpStructureV3(pageBitmap, installed, options) { idx, total, label ->
                val frac = 0.25f + (idx.toFloat() / total.toFloat()) * 0.65f
                onProgress(
                    OcrProgress(
                        stage = OcrStage.REGION_OCR,
                        currentRegionIndex = idx,
                        totalRegions = total,
                        activeLabel = label,
                        progressFraction = frac,
                        message = "PP-StructureV3 $idx/$total · $label",
                        engineToken = engineToken,
                        status = OcrEngineStatus.READY,
                    ),
                )
            }
        ) {
            is OnnxInferenceResult.Success -> OcrResult(
                documentId = options.documentId,
                modelToken = engineToken,
                regions = outcome.value,
                rawMarkdown = outcome.value.joinToString("\n\n") { it.rawText },
                dpi = options.dpi,
                elapsedMs = 1L,
                status = OcrEngineStatus.READY,
                usedNativeInference = true,
                statusMessage = "PP-StructureV3 ONNX completed (${outcome.value.size} regions).",
            )

            is OnnxInferenceResult.Unavailable -> buildOfflineFallbackResult(
                pageBitmap = pageBitmap,
                options = options,
                engineToken = engineToken,
                status = outcome.status,
                reason = outcome.reason,
            )

            is OnnxInferenceResult.Error -> buildOfflineFallbackResult(
                pageBitmap = pageBitmap,
                options = options,
                engineToken = engineToken,
                status = OcrEngineStatus.MODEL_LOAD_FAILED,
                reason = outcome.reason,
            )
        }
    }

    private suspend fun runPaddleOcrVl(
        pageBitmap: Bitmap,
        options: OcrRunOptions,
        engineToken: String,
        initialStatus: OcrEngineStatus,
        onProgress: (OcrProgress) -> Unit,
    ): OcrResult {
        val docLayoutFile = modelDownloadManager.findArtifactFile(
            ModelCatalog.MODEL_ID_PP_STRUCTURE_V3,
            ModelCatalog.FILE_PP_DOCLAYOUT,
        )
        val docLayoutYml = modelDownloadManager.findArtifactFile(
            ModelCatalog.MODEL_ID_PP_STRUCTURE_V3,
            ModelCatalog.FILE_PP_DOCLAYOUT_YML,
        )
        val layoutLabel = if (docLayoutFile != null) "PP-DocLayout ONNX" else "Projection Layout"

        onProgress(
            OcrProgress(
                stage = OcrStage.LAYOUT_DETECTION,
                currentRegionIndex = 0,
                totalRegions = 0,
                activeLabel = layoutLabel,
                progressFraction = 0.22f,
                message = "Stage 1: $layoutLabel splitting heading, text, table & formula boxes",
                engineToken = engineToken,
                status = initialStatus,
            ),
        )
        checkCancelled()

        val detectedRegions = when (val onnx = onnxRuntime.detectLayoutRegions(pageBitmap, docLayoutFile, docLayoutYml, options.nThreads)) {
            is OnnxInferenceResult.Success -> onnx.value.ifEmpty { detectRegionsProjectionProfile(pageBitmap) }
            else -> detectRegionsProjectionProfile(pageBitmap)
        }
        val total = detectedRegions.size.coerceAtLeast(1)

        val installedFiles = modelDownloadManager.installedFiles(ModelCatalog.MODEL_ID_PADDLE_VL)
        val ggufFile = installedFiles?.ggufFile
        val mmprojFile = installedFiles?.mmprojFile

        val extractedRegions = mutableListOf<ExtractedRegion>()
        var usedNativeAny = false
        var finalStatus = initialStatus
        var statusMessage = when (initialStatus) {
            OcrEngineStatus.READY -> "PaddleOCR-VL-1.6 offline inference completed."
            OcrEngineStatus.NATIVE_LIB_UNAVAILABLE ->
                "Layout detected offline (${detectedRegions.size} blocks via $layoutLabel). Build native llama.cpp bridge to run $engineToken."
            OcrEngineStatus.MODEL_WEIGHTS_MISSING ->
                "Layout detected offline (${detectedRegions.size} blocks via $layoutLabel). Download $engineToken weights in Models tab."
            else -> "Layout detected offline (${detectedRegions.size} blocks)."
        }

        for ((idx, region) in detectedRegions.withIndex()) {
            checkCancelled()
            val progressFraction = 0.25f + (idx.toFloat() / total.toFloat()) * 0.65f
            onProgress(
                OcrProgress(
                    stage = OcrStage.REGION_OCR,
                    currentRegionIndex = idx + 1,
                    totalRegions = total,
                    activeLabel = region.label,
                    progressFraction = progressFraction,
                    message = "Stage 2: ${region.code} · ${region.label}",
                    engineToken = engineToken,
                    status = finalStatus,
                ),
            )

            val crop = preprocessor.cropNormalizedRegion(
                source = pageBitmap,
                normLeft = region.rect.left,
                normTop = region.rect.top,
                normRight = region.rect.right,
                normBottom = region.rect.bottom,
                maxEdgePx = options.maxCropResolutionPx,
            )
            val cropPath = if (options.saveRegionCrops && scanRepository != null) {
                scanRepository.saveBitmap(
                    documentId = options.documentId,
                    fileName = "region_${region.code}.png",
                    bitmap = crop,
                    format = Bitmap.CompressFormat.PNG,
                    quality = 100,
                )
            } else {
                null
            }

            val rawText: String
            val verified: Boolean

            if (ggufFile != null && mmprojFile != null && LlamaJniBridge.isLlamaCppLinked()) {
                val pixels = IntArray(crop.width * crop.height)
                crop.getPixels(pixels, 0, crop.width, 0, 0, crop.width, crop.height)
                val prompt = paddleOcrVlPrompt(region.type)
                when (
                    val result = LlamaJniBridge.inferRegion(
                        modelFile = ggufFile,
                        mmprojFile = mmprojFile,
                        argbPixels = pixels,
                        width = crop.width,
                        height = crop.height,
                        prompt = prompt,
                        useVulkan = options.useVulkan,
                        nThreads = options.nThreads,
                        nCtx = options.nCtx,
                    )
                ) {
                    is NativeInferenceResult.Success -> {
                        rawText = result.text
                        verified = region.confidence >= 0.90f
                        usedNativeAny = true
                        finalStatus = OcrEngineStatus.READY
                    }
                    is NativeInferenceResult.Unavailable -> {
                        rawText = formatOfflinePlaceholder(region, engineToken, result.reason)
                        verified = false
                        finalStatus = result.status
                        statusMessage = result.reason
                    }
                    is NativeInferenceResult.Error -> {
                        rawText = formatOfflinePlaceholder(region, engineToken, result.reason)
                        verified = false
                        finalStatus = OcrEngineStatus.MODEL_LOAD_FAILED
                        statusMessage = result.reason
                    }
                }
            } else {
                rawText = formatOfflinePlaceholder(region, engineToken, statusMessage)
                verified = false
            }

            if (crop !== pageBitmap) {
                crop.recycle()
            }

            extractedRegions.add(
                ExtractedRegion(
                    index = region.index,
                    code = region.code,
                    label = region.label,
                    type = region.type,
                    rect = region.rect,
                    rawText = rawText,
                    confidence = region.confidence,
                    verified = verified,
                    cropImagePath = cropPath,
                ),
            )
        }

        onProgress(
            OcrProgress(
                stage = OcrStage.ASSEMBLING,
                currentRegionIndex = total,
                totalRegions = total,
                activeLabel = "Assembling Markdown",
                progressFraction = 0.95f,
                message = "Combining ${extractedRegions.size} regions into offline plate draft",
                engineToken = engineToken,
                status = finalStatus,
            ),
        )

        return OcrResult(
            documentId = options.documentId,
            modelToken = engineToken,
            regions = extractedRegions,
            rawMarkdown = extractedRegions.joinToString("\n\n") { it.rawText },
            dpi = options.dpi,
            elapsedMs = 1L,
            status = finalStatus,
            usedNativeInference = usedNativeAny,
            statusMessage = statusMessage,
        )
    }

    private fun buildOfflineFallbackResult(
        pageBitmap: Bitmap,
        options: OcrRunOptions,
        engineToken: String,
        status: OcrEngineStatus,
        reason: String,
    ): OcrResult {
        val detected = detectRegionsProjectionProfile(pageBitmap)
        val regions = detected.map { region ->
            ExtractedRegion(
                index = region.index,
                code = region.code,
                label = region.label,
                type = region.type,
                rect = region.rect,
                rawText = formatOfflinePlaceholder(region, engineToken, reason),
                confidence = region.confidence,
                verified = false,
            )
        }
        return OcrResult(
            documentId = options.documentId,
            modelToken = engineToken,
            regions = regions,
            rawMarkdown = regions.joinToString("\n\n") { it.rawText },
            dpi = options.dpi,
            elapsedMs = 1L,
            status = status,
            usedNativeInference = false,
            statusMessage = reason,
        )
    }

    private fun detectRegionsProjectionProfile(pageBitmap: Bitmap): List<DetectedRegion> {
        val working = preprocessor.capResolution(pageBitmap, 512)
        val w = working.width
        val h = working.height
        val pixels = IntArray(w * h)
        working.getPixels(pixels, 0, w, 0, 0, w, h)
        if (working !== pageBitmap) {
            working.recycle()
        }
        val gray = FloatArray(w * h)
        for (i in pixels.indices) {
            val c = pixels[i]
            gray[i] = (0.299f * Color.red(c) + 0.587f * Color.green(c) + 0.114f * Color.blue(c)) / 255f
        }
        return ProjectionProfileSegmenter.segment(gray, w, h)
    }

    private fun formatOfflinePlaceholder(
        region: DetectedRegion,
        engineToken: String,
        reason: String,
    ): String = "<!-- Region ${region.code} (${region.label}) detected offline; $engineToken pending: $reason -->"

    private fun checkCancelled() {
        if (cancelled.get()) {
            throw CancellationException("OCR pipeline cancelled")
        }
    }

    companion object {
        const val PROMPT_PADDLE_OCR = "<__media__>OCR:"
        const val PROMPT_PADDLE_TABLE = "<__media__>Table Recognition:"
        const val PROMPT_PADDLE_FORMULA = "<__media__>Formula Recognition:"

        /**
         * Official PaddleOCR-VL-1.6 region-scoped multimodal prompt tokens.
         */
        fun paddleOcrVlPrompt(type: OcrRegionType): String = when (type) {
            OcrRegionType.TABLE -> PROMPT_PADDLE_TABLE
            OcrRegionType.EQUATION -> PROMPT_PADDLE_FORMULA
            OcrRegionType.HEADING,
            OcrRegionType.EMPHASIS,
            OcrRegionType.TEXT,
            OcrRegionType.FIGURE,
            -> PROMPT_PADDLE_OCR
        }
    }
}
