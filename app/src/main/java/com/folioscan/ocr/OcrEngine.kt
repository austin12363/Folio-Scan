package com.folioscan.ocr

import android.graphics.Bitmap
import com.folioscan.data.models.ModelCatalog
import com.folioscan.imaging.QuadPoints

enum class OcrRegionType {
    HEADING,
    EMPHASIS,
    TABLE,
    EQUATION,
    CHART,
    SEAL,
    FIGURE,
    TEXT,
}

/**
 * Official PaddleOCR-VL-1.8 task prompts plus automatic PP-DocLayoutV4 routing.
 */
enum class PaddleVlTaskMode(
    val label: String,
    val prompt: String,
) {
    AUTO("Auto", ""),
    OCR("Text", "<__media__>OCR:"),
    TABLE("Table", "<__media__>Table Recognition:"),
    FORMULA("Formula", "<__media__>Formula Recognition:"),
    CHART("Chart", "<__media__>Chart Recognition:"),
    SEAL("Seal", "<__media__>Seal Recognition:"),
    SPOTTING("Spotting", "<__media__>Spotting:"),
    ;

    companion object {
        fun fromName(name: String?): PaddleVlTaskMode =
            entries.firstOrNull { it.name.equals(name, ignoreCase = true) } ?: AUTO
    }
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
    val quad: QuadPoints? = null,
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
    val taskMode: PaddleVlTaskMode = PaddleVlTaskMode.AUTO,
    val pageIndex: Int = 0,
)

data class OcrRunOptions(
    val documentId: String,
    val modelId: String = ModelCatalog.MODEL_ID_PADDLE_VL_1_8,
    val useVulkan: Boolean = false,
    val maxCropResolutionPx: Int = 1600,
    val softGrayscale: Boolean = true,
    val dpi: Int = 300,
    val nThreads: Int = Runtime.getRuntime().availableProcessors().coerceIn(2, 6),
    val nCtx: Int = 4096,
    val saveRegionCrops: Boolean = true,
    val overrideQuad: QuadPoints? = null,
    val taskMode: PaddleVlTaskMode = PaddleVlTaskMode.AUTO,
    val recognizeCharts: Boolean = true,
    val recognizeSeals: Boolean = true,
    val pageIndex: Int = 0,
    val appendToDocumentId: String? = null,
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
 * Contract for FolioScan's offline PaddleOCR-VL-1.8 + PP-DocLayoutV4 engine.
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
