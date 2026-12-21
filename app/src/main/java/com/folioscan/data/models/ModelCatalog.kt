package com.folioscan.data.models

/**
 * On-device inference runtime backing a PaddleOCR model tier.
 */
enum class ModelRuntime(val label: String) {
    ONNX_RUNTIME("ONNX Runtime Mobile"),
    LLAMA_CPP("llama.cpp + Vulkan"),
}

/**
 * Specification for a single downloadable offline model artifact (ONNX, YAML dict, or GGUF).
 */
data class ModelArtifact(
    val fileName: String,
    val url: String,
    val expectedSizeBytes: Long,
    /**
     * Optional pinned lowercase SHA-256 hex digest. When provided, downloads are strictly rejected
     * and cleaned up if the computed digest mismatches. When null, the streaming SHA-256 digest is
     * still computed and returned in the download result for transparency.
     */
    val expectedSha256: String? = null,
    /**
     * Optional sibling model ID whose already-downloaded copy of [fileName] may be reused locally
     * instead of downloading the same file twice (e.g., `pp_structure_v3` reuses `pp_ocr_v5`).
     */
    val sharedFromModelId: String? = null,
)

/**
 * Catalog descriptor for one of FolioScan's 3 offline PaddleOCR pipeline tiers:
 * - [ModelCatalog.MODEL_ID_PP_OCR_V5] (`PP-OCRv5 Mobile`, 22.5 MB, default fast start)
 * - [ModelCatalog.MODEL_ID_PP_STRUCTURE_V3] (`PP-StructureV3`, 160 MB, layout + HTML tables)
 * - [ModelCatalog.MODEL_ID_PADDLE_VL] (`PaddleOCR-VL-1.6`, 856 MB, `llama.cpp` VLM)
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
 * Registry of FolioScan's verified HTTP-200 Apache 2.0 PaddleOCR offline models.
 *
 * **PP-OCRv5 Mobile** is listed first and set as the default engine so first-run setup downloads
 * only 22.5 MB and delivers immediate real offline OCR via ONNX Runtime Mobile.
 */
object ModelCatalog {

    const val MODEL_ID_PP_OCR_V5 = "pp_ocr_v5"
    const val MODEL_ID_PP_STRUCTURE_V3 = "pp_structure_v3"
    const val MODEL_ID_PADDLE_VL = "paddle_ocr_vl"

    const val FILE_PP_OCRV5_DET = "pp_ocrv5_det.onnx"
    const val FILE_PP_OCRV5_CLS = "pp_ocrv5_cls.onnx"
    const val FILE_PP_OCRV5_REC = "pp_ocrv5_rec.onnx"
    const val FILE_PP_OCRV5_REC_YML = "pp_ocrv5_rec.yml"

    const val FILE_PP_DOCLAYOUT = "pp_doclayout.onnx"
    const val FILE_PP_DOCLAYOUT_YML = "pp_doclayout.yml"
    const val FILE_SLANET_PLUS_TABLE = "slanet_plus_table.onnx"
    const val FILE_SLANET_PLUS_TABLE_YML = "slanet_plus_table.yml"

    const val FILE_PADDLE_VL_GGUF = "PaddleOCR-VL-1.6-Q4_K_M.gguf"
    const val FILE_PADDLE_VL_MMPROJ = "mmproj-Q8_0.gguf"

    private const val URL_PP_OCRV5_DET =
        "https://huggingface.co/PaddlePaddle/PP-OCRv5_mobile_det_onnx/resolve/main/inference.onnx"
    private const val URL_PP_OCRV5_CLS =
        "https://huggingface.co/PaddlePaddle/PP-LCNet_x0_25_textline_ori_onnx/resolve/main/inference.onnx"
    private const val URL_PP_OCRV5_REC =
        "https://huggingface.co/PaddlePaddle/PP-OCRv5_mobile_rec_onnx/resolve/main/inference.onnx"
    private const val URL_PP_OCRV5_REC_YML =
        "https://huggingface.co/PaddlePaddle/PP-OCRv5_mobile_rec_onnx/resolve/main/inference.yml"

    private const val URL_PP_DOCLAYOUT =
        "https://huggingface.co/PaddlePaddle/PP-DocLayout_plus-L_onnx/resolve/main/inference.onnx"
    private const val URL_PP_DOCLAYOUT_YML =
        "https://huggingface.co/PaddlePaddle/PP-DocLayout_plus-L_onnx/resolve/main/inference.yml"
    private const val URL_SLANET_PLUS_TABLE =
        "https://huggingface.co/PaddlePaddle/SLANet_plus_onnx/resolve/main/inference.onnx"
    private const val URL_SLANET_PLUS_TABLE_YML =
        "https://huggingface.co/PaddlePaddle/SLANet_plus_onnx/resolve/main/inference.yml"

    private const val URL_PADDLE_VL_GGUF =
        "https://huggingface.co/LunarOilRig/PaddleOCR-VL-1.6-GGUF-Q4/resolve/main/PaddleOCR-VL-1.6-Q4_K_M.gguf"
    private const val URL_PADDLE_VL_MMPROJ =
        "https://huggingface.co/LunarOilRig/PaddleOCR-VL-1.6-GGUF-Q4/resolve/main/mmproj-Q8_0.gguf"

    private val sharedOcrV5Artifacts: List<ModelArtifact> = listOf(
        ModelArtifact(
            fileName = FILE_PP_OCRV5_DET,
            url = URL_PP_OCRV5_DET,
            expectedSizeBytes = 4_826_518L,
            sharedFromModelId = MODEL_ID_PP_OCR_V5,
        ),
        ModelArtifact(
            fileName = FILE_PP_OCRV5_CLS,
            url = URL_PP_OCRV5_CLS,
            expectedSizeBytes = 1_019_454L,
            sharedFromModelId = MODEL_ID_PP_OCR_V5,
        ),
        ModelArtifact(
            fileName = FILE_PP_OCRV5_REC,
            url = URL_PP_OCRV5_REC,
            expectedSizeBytes = 16_534_782L,
            sharedFromModelId = MODEL_ID_PP_OCR_V5,
        ),
        ModelArtifact(
            fileName = FILE_PP_OCRV5_REC_YML,
            url = URL_PP_OCRV5_REC_YML,
            expectedSizeBytes = 148_345L,
            sharedFromModelId = MODEL_ID_PP_OCR_V5,
        ),
    )

    val models: List<ModelSpec> = listOf(
        ModelSpec(
            id = MODEL_ID_PP_OCR_V5,
            name = "PP-OCRv5 Mobile",
            token = "PP-OCR-V5",
            params = "Mobile",
            license = "Apache 2.0",
            sizeLabel = "22.5 MB",
            totalBytes = 22_529_099L,
            quant = "ONNX FP32",
            runtime = ModelRuntime.ONNX_RUNTIME,
            ramRequiredMb = 220,
            ramLabel = "0.2 GB",
            recommendedMinRamGb = 3,
            speed12Gb = "~1.2 s/pg",
            speed8Gb = "~2.0 s/pg",
            note = "Fast start: DBNet detection + orientation + CTC recognition on device.",
            artifacts = listOf(
                ModelArtifact(
                    fileName = FILE_PP_OCRV5_DET,
                    url = URL_PP_OCRV5_DET,
                    expectedSizeBytes = 4_826_518L,
                ),
                ModelArtifact(
                    fileName = FILE_PP_OCRV5_CLS,
                    url = URL_PP_OCRV5_CLS,
                    expectedSizeBytes = 1_019_454L,
                ),
                ModelArtifact(
                    fileName = FILE_PP_OCRV5_REC,
                    url = URL_PP_OCRV5_REC,
                    expectedSizeBytes = 16_534_782L,
                ),
                ModelArtifact(
                    fileName = FILE_PP_OCRV5_REC_YML,
                    url = URL_PP_OCRV5_REC_YML,
                    expectedSizeBytes = 148_345L,
                ),
            ),
        ),
        ModelSpec(
            id = MODEL_ID_PP_STRUCTURE_V3,
            name = "PP-StructureV3 · Layout + Tables",
            token = "PP-STRUCT-V3",
            params = "Modular",
            license = "Apache 2.0",
            sizeLabel = "160 MB",
            totalBytes = 160_051_439L,
            quant = "ONNX FP32",
            runtime = ModelRuntime.ONNX_RUNTIME,
            ramRequiredMb = 620,
            ramLabel = "0.6 GB",
            recommendedMinRamGb = 4,
            speed12Gb = "~4 s/pg",
            speed8Gb = "~7 s/pg",
            note = "PP-DocLayout + SLANet-Plus HTML tables (reuses PP-OCRv5 weights if installed).",
            artifacts = listOf(
                ModelArtifact(
                    fileName = FILE_PP_DOCLAYOUT,
                    url = URL_PP_DOCLAYOUT,
                    expectedSizeBytes = 129_736_329L,
                ),
                ModelArtifact(
                    fileName = FILE_PP_DOCLAYOUT_YML,
                    url = URL_PP_DOCLAYOUT_YML,
                    expectedSizeBytes = 1_838L,
                ),
                ModelArtifact(
                    fileName = FILE_SLANET_PLUS_TABLE,
                    url = URL_SLANET_PLUS_TABLE,
                    expectedSizeBytes = 7_782_138L,
                ),
                ModelArtifact(
                    fileName = FILE_SLANET_PLUS_TABLE_YML,
                    url = URL_SLANET_PLUS_TABLE_YML,
                    expectedSizeBytes = 2_035L,
                ),
            ) + sharedOcrV5Artifacts,
        ),
        ModelSpec(
            id = MODEL_ID_PADDLE_VL,
            name = "PaddleOCR-VL-1.6 · 0.9B VLM",
            token = "PADDLE-VL-1.6",
            params = "0.9B",
            license = "Apache 2.0",
            sizeLabel = "856 MB",
            totalBytes = 897_784_960L,
            quant = "Q4_K_M + mmproj",
            runtime = ModelRuntime.LLAMA_CPP,
            ramRequiredMb = 1300,
            ramLabel = "1.3 GB",
            recommendedMinRamGb = 8,
            speed12Gb = "~7 s/pg",
            speed8Gb = "~14 s/pg",
            note = "On-device 0.9B multimodal VLM powered by bundled llama.cpp + libmtmd (tables, bold/italic & LaTeX).",
            artifacts = listOf(
                ModelArtifact(
                    fileName = FILE_PADDLE_VL_GGUF,
                    url = URL_PADDLE_VL_GGUF,
                    expectedSizeBytes = 300_219_360L,
                ),
                ModelArtifact(
                    fileName = FILE_PADDLE_VL_MMPROJ,
                    url = URL_PADDLE_VL_MMPROJ,
                    expectedSizeBytes = 597_565_600L,
                ),
            ),
            requiresNativeLlamaCpp = true,
        ),
    )

    fun findById(modelId: String): ModelSpec? =
        models.firstOrNull { it.id == modelId }

    fun requireById(modelId: String): ModelSpec =
        findById(modelId) ?: throw IllegalArgumentException("Unknown PaddleOCR model id: $modelId")
}
