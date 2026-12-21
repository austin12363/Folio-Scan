package com.folioscan.ocr

import android.graphics.Bitmap

enum class OcrRegionType {
    HEADING,
    EMPHASIS,
    TABLE,
    EQUATION,
    FIGURE,
    TEXT,
}

enum class OcrStage {
    PREPROCESSING,
    LAYOUT_DETECTION,
    REGION_OCR,
    ASSEMBLING,
    COMPLETE,
    FAILED,
}

enum class OcrEngineStatus {
    READY,
    NATIVE_LIB_UNAVAILABLE,
    MODEL_WEIGHTS_MISSING,
    MODEL_LOAD_FAILED,
    VULKAN_UNAVAILABLE,
}

data class NormalizedRect(
    val left: Float,
    val top: Float,
    val right: Float,
    val bottom: Float,
) {
    val width: Float get() = (right - left).coerceIn(0f, 1f)
    val height: Float get() = (bottom - top).coerceIn(0f, 1f)
    val area: Float get() = width * height
    val isValid: Boolean get() = right > left && bottom > top

    fun clamped(): NormalizedRect = NormalizedRect(
        left = left.coerceIn(0f, 1f),
        top = top.coerceIn(0f, 1f),
        right = right.coerceIn(0f, 1f),
        bottom = bottom.coerceIn(0f, 1f),
    )
}

data class DetectedRegion(
    val index: Int,
    val code: String,
    val label: String,
    val type: OcrRegionType,
    val rect: NormalizedRect,
    val confidence: Float,
)

data class ExtractedRegion(
    val index: Int,
    val code: String,
    val label: String,
    val type: OcrRegionType,
    val rect: NormalizedRect,
    val rawText: String,
    val confidence: Float,
    val verified: Boolean,
    val cropImagePath: String? = null,
)

data class OcrRunOptions(
    val documentId: String,
    val modelId: String = "pp_ocr_v5",
    val useVulkan: Boolean = true,
    val maxCropResolutionPx: Int = 1600,
    val softGrayscale: Boolean = true,
    val dpi: Int = 300,
    val nThreads: Int = Runtime.getRuntime().availableProcessors().coerceIn(2, 6),
    val nCtx: Int = 4096,
    val saveRegionCrops: Boolean = false,
    val overrideQuad: com.folioscan.imaging.QuadPoints? = null,
)

data class OcrProgress(
    val stage: OcrStage,
    val currentRegionIndex: Int,
    val totalRegions: Int,
    val activeLabel: String,
    val progressFraction: Float,
    val message: String,
    val engineToken: String,
    val status: OcrEngineStatus,
)

data class OcrResult(
    val documentId: String,
    val modelToken: String,
    val regions: List<ExtractedRegion>,
    val rawMarkdown: String,
    val dpi: Int,
    val elapsedMs: Long,
    val status: OcrEngineStatus,
    val usedNativeInference: Boolean,
    val statusMessage: String,
    val processedImagePath: String? = null,
    val suggestedTitle: String? = null,
)

/**
 * Contract for FolioScan's offline two-stage Vision-Language OCR engine.
 */
interface OcrEngine {
    fun checkStatus(modelId: String): OcrEngineStatus

    suspend fun run(
        sourceBitmap: Bitmap,
        options: OcrRunOptions,
        onProgress: (OcrProgress) -> Unit = {},
    ): OcrResult

    fun cancel()
}
