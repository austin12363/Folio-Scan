package com.folioscan.data.models

/**
 * On-device inference runtime backing FolioScan's model bundle.
 */
enum class ModelRuntime(val label: String) {
    LLAMA_CPP("llama.cpp + PP-DocLayoutV4"),
    ONNX_RUNTIME("ONNX Runtime Mobile"),
}

/**
 * Specification for a single downloadable offline model artifact (ONNX, YAML dict, or GGUF).
 */
data class ModelArtifact(
    val fileName: String,
    val url: String,
    val expectedSizeBytes: Long,
    val expectedSha256: String? = null,
    val sharedFromModelId: String? = null,
)

/**
 * Catalog descriptor for FolioScan's unified offline **PaddleOCR-VL-1.8 + PP-DocLayoutV4** bundle.
 */
data class ModelSpec(
    val id: String,
    val name: String,
    val token: String,
    val params: String,
    val license: String,
    val sizeLabel: String,
    val totalBytes: Long,
    val quant: String,
    val runtime: ModelRuntime,
    val ramRequiredMb: Int,
    val ramLabel: String,
    val recommendedMinRamGb: Int,
    val speed12Gb: String,
    val speed8Gb: String,
    val note: String,
    val artifacts: List<ModelArtifact>,
    val requiresNativeLlamaCpp: Boolean = false,
) {
    val primaryArtifact: ModelArtifact
        get() = artifacts.first()

    val ggufArtifact: ModelArtifact?
        get() = artifacts.firstOrNull { it.fileName.endsWith(".gguf") && !it.fileName.startsWith("mmproj") }

    val mmprojArtifact: ModelArtifact?
        get() = artifacts.firstOrNull { it.fileName.startsWith("mmproj") }

    fun findArtifact(fileName: String): ModelArtifact? =
        artifacts.firstOrNull { it.fileName == fileName }
}

/**
 * Registry of FolioScan v2.0's exclusive **PaddleOCR-VL-1.8 + PP-DocLayoutV4** offline bundle.
 *
 * All 4 artifacts are HTTP-200 verified Hugging Face URLs with exact byte sizes totaling 987 MB:
 * - `pp_doclayout_v4.onnx` (130.5 MB) + `pp_doclayout_v4.yml` (1.5 KB) via ONNX Runtime Mobile
 * - `PaddleOCR-VL-1.8-Q4_K_M.gguf` (286.3 MB) + `mmproj-Q8_0.gguf` (569.9 MB) via bundled `llama.cpp + libmtmd`
 */
object ModelCatalog {

    const val MODEL_ID_PADDLE_VL_1_8 = "paddle_ocr_vl_1_8"

    const val FILE_PP_DOCLAYOUT_V4 = "pp_doclayout_v4.onnx"
    const val FILE_PP_DOCLAYOUT_V4_YML = "pp_doclayout_v4.yml"
    const val FILE_PADDLE_VL_GGUF = "PaddleOCR-VL-1.8-Q4_K_M.gguf"
    const val FILE_PADDLE_VL_MMPROJ = "mmproj-Q8_0.gguf"

    private const val URL_PP_DOCLAYOUT_V4 =
        "https://huggingface.co/PaddlePaddle/PP-DocLayoutV4_onnx/resolve/main/inference.onnx"
    private const val URL_PP_DOCLAYOUT_V4_YML =
        "https://huggingface.co/PaddlePaddle/PP-DocLayoutV4_onnx/resolve/main/inference.yml"
    private const val URL_PADDLE_VL_GGUF =
        "https://huggingface.co/sinkect/PaddleOCR-VL-1.8-GGUF-Q4/resolve/main/PaddleOCR-VL-1.8-Q4_K_M.gguf"
    private const val URL_PADDLE_VL_MMPROJ =
        "https://huggingface.co/sinkect/PaddleOCR-VL-1.8-GGUF-Q4/resolve/main/mmproj-Q8_0.gguf"

    val defaultModel: ModelSpec = ModelSpec(
        id = MODEL_ID_PADDLE_VL_1_8,
        name = "PaddleOCR-VL-1.8",
        token = "PADDLE-VL-1.8",
        params = "0.9B",
        license = "Apache 2.0",
        sizeLabel = "987 MB",
        totalBytes = 1_034_619_637L,
        quant = "Q4_K_M + PP-DocLayoutV4",
        runtime = ModelRuntime.LLAMA_CPP,
        ramRequiredMb = 1400,
        ramLabel = "1.4 GB",
        recommendedMinRamGb = 6,
        speed12Gb = "~6 s/pg",
        speed8Gb = "~12 s/pg",
        note = "Unified on-device academic parser: text, tables, LaTeX formulas, charts, seals & multi-column order.",
        artifacts = listOf(
            ModelArtifact(
                fileName = FILE_PP_DOCLAYOUT_V4,
                url = URL_PP_DOCLAYOUT_V4,
                expectedSizeBytes = 136_832_715L,
            ),
            ModelArtifact(
                fileName = FILE_PP_DOCLAYOUT_V4_YML,
                url = URL_PP_DOCLAYOUT_V4_YML,
                expectedSizeBytes = 1_482L,
            ),
            ModelArtifact(
                fileName = FILE_PADDLE_VL_GGUF,
                url = URL_PADDLE_VL_GGUF,
                expectedSizeBytes = 300_219_040L,
            ),
            ModelArtifact(
                fileName = FILE_PADDLE_VL_MMPROJ,
                url = URL_PADDLE_VL_MMPROJ,
                expectedSizeBytes = 597_566_400L,
            ),
        ),
        requiresNativeLlamaCpp = true,
    )

    val models: List<ModelSpec> = listOf(defaultModel)

    fun findById(modelId: String): ModelSpec? =
        models.firstOrNull { it.id == modelId }

    fun requireById(modelId: String): ModelSpec =
        findById(modelId) ?: defaultModel
}
