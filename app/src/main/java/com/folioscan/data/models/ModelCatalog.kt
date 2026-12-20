package com.folioscan.data.models

/**
 * On-device inference runtime backing a PaddleOCR model tier.
 */
enum class ModelRuntime(val label: String) {
    LLAMA_CPP("llama.cpp + Vulkan"),
    ONNX_RUNTIME("ONNX Runtime Mobile"),
}

/**
 * Specification for a single downloadable offline model artifact (GGUF or ONNX file).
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
)

/**
 * Catalog descriptor for one of FolioScan's 3 offline PaddleOCR pipeline tiers:
 * - [ModelCatalog.MODEL_ID_PADDLE_VL] (`PaddleOCR-VL-1.6` 0.9B via `llama.cpp`)
 * - [ModelCatalog.MODEL_ID_PP_STRUCTURE_V3] (`PP-StructureV3` modular ONNX)
 * - [ModelCatalog.MODEL_ID_PP_OCR_V5] (`PP-OCRv5 Mobile` fast ONNX INT8)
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
 * Registry of FolioScan's strictly PaddleOCR-based Apache 2.0 offline models.
 *
 * Weights are downloaded on demand rather than bundled in the APK. URLs point to public
 * Hugging Face repositories and may be overridden via [ModelDownloadManager.downloadModel]
 * when self-hosting mirrors.
 */
object ModelCatalog {

    const val MODEL_ID_PADDLE_VL = "paddle_ocr_vl"
    const val MODEL_ID_PP_STRUCTURE_V3 = "pp_structure_v3"
    const val MODEL_ID_PP_OCR_V5 = "pp_ocr_v5"

    const val FILE_PADDLE_VL_GGUF = "paddleocr-vl-1.6-0.9b-q4_k_m.gguf"
    const val FILE_PADDLE_VL_MMPROJ = "mmproj-paddleocr-vl-1.6-f16.gguf"

    const val FILE_PP_DOCLAYOUT = "pp_doclayout.onnx"
    const val FILE_SLANET_PLUS_TABLE = "slanet_plus_table.onnx"
    const val FILE_PP_FORMULANET = "pp_formulanet.onnx"
    const val FILE_PP_OCRV5_DET = "pp_ocrv5_det.onnx"
    const val FILE_PP_OCRV5_CLS = "pp_ocrv5_cls.onnx"
    const val FILE_PP_OCRV5_REC = "pp_ocrv5_rec.onnx"

    val models: List<ModelSpec> = listOf(
        ModelSpec(
            id = MODEL_ID_PADDLE_VL,
            name = "PaddleOCR-VL-1.6",
            token = "PADDLE-VL-1.6",
            params = "0.9B",
            license = "Apache 2.0",
            sizeLabel = "920 MB",
            totalBytes = 920_000_000L,
            quant = "Q4_K_M + mmproj",
            runtime = ModelRuntime.LLAMA_CPP,
            ramRequiredMb = 1300,
            ramLabel = "1.3 GB",
            recommendedMinRamGb = 8,
            speed12Gb = "~7 s/pg",
            speed8Gb = "~14 s/pg",
            note = "Flagship academic VLM: bold/italic, merged tables, LaTeX & multi-column order.",
            artifacts = listOf(
                ModelArtifact(
                    fileName = FILE_PADDLE_VL_GGUF,
                    url = "https://huggingface.co/PaddlePaddle/PaddleOCR-VL-1.6-GGUF/resolve/main/$FILE_PADDLE_VL_GGUF",
                    expectedSizeBytes = 640_000_000L,
                    expectedSha256 = null,
                ),
                ModelArtifact(
                    fileName = FILE_PADDLE_VL_MMPROJ,
                    url = "https://huggingface.co/PaddlePaddle/PaddleOCR-VL-1.6-GGUF/resolve/main/$FILE_PADDLE_VL_MMPROJ",
                    expectedSizeBytes = 280_000_000L,
                    expectedSha256 = null,
                ),
            ),
        ),
        ModelSpec(
            id = MODEL_ID_PP_STRUCTURE_V3,
            name = "PP-StructureV3",
            token = "PP-STRUCT-V3",
            params = "Modular",
            license = "Apache 2.0",
            sizeLabel = "140 MB",
            totalBytes = 140_000_000L,
            quant = "ONNX FP16/INT8",
            runtime = ModelRuntime.ONNX_RUNTIME,
            ramRequiredMb = 480,
            ramLabel = "0.5 GB",
            recommendedMinRamGb = 4,
            speed12Gb = "~2.5 s/pg",
            speed8Gb = "~4 s/pg",
            note = "Modular layout (PP-DocLayout) + SLANet-Plus HTML tables + PP-FormulaNet LaTeX.",
            artifacts = listOf(
                ModelArtifact(
                    fileName = FILE_PP_DOCLAYOUT,
                    url = "https://huggingface.co/PaddlePaddle/PP-StructureV3-ONNX/resolve/main/$FILE_PP_DOCLAYOUT",
                    expectedSizeBytes = 38_000_000L,
                    expectedSha256 = null,
                ),
                ModelArtifact(
                    fileName = FILE_SLANET_PLUS_TABLE,
                    url = "https://huggingface.co/PaddlePaddle/PP-StructureV3-ONNX/resolve/main/$FILE_SLANET_PLUS_TABLE",
                    expectedSizeBytes = 32_000_000L,
                    expectedSha256 = null,
                ),
                ModelArtifact(
                    fileName = FILE_PP_FORMULANET,
                    url = "https://huggingface.co/PaddlePaddle/PP-StructureV3-ONNX/resolve/main/$FILE_PP_FORMULANET",
                    expectedSizeBytes = 52_000_000L,
                    expectedSha256 = null,
                ),
                ModelArtifact(
                    fileName = FILE_PP_OCRV5_REC,
                    url = "https://huggingface.co/PaddlePaddle/PP-OCRv5-Mobile-ONNX/resolve/main/$FILE_PP_OCRV5_REC",
                    expectedSizeBytes = 18_000_000L,
                    expectedSha256 = null,
                ),
            ),
        ),
        ModelSpec(
            id = MODEL_ID_PP_OCR_V5,
            name = "PP-OCRv5 Mobile",
            token = "PP-OCR-V5",
            params = "Mobile",
            license = "Apache 2.0",
            sizeLabel = "35 MB",
            totalBytes = 35_000_000L,
            quant = "ONNX INT8",
            runtime = ModelRuntime.ONNX_RUNTIME,
            ramRequiredMb = 220,
            ramLabel = "0.2 GB",
            recommendedMinRamGb = 3,
            speed12Gb = "~0.8 s/pg",
            speed8Gb = "~1.4 s/pg",
            note = "Ultra-fast multilingual text OCR (det + cls + rec) via ONNX Runtime Mobile.",
            artifacts = listOf(
                ModelArtifact(
                    fileName = FILE_PP_OCRV5_DET,
                    url = "https://huggingface.co/PaddlePaddle/PP-OCRv5-Mobile-ONNX/resolve/main/$FILE_PP_OCRV5_DET",
                    expectedSizeBytes = 12_000_000L,
                    expectedSha256 = null,
                ),
                ModelArtifact(
                    fileName = FILE_PP_OCRV5_CLS,
                    url = "https://huggingface.co/PaddlePaddle/PP-OCRv5-Mobile-ONNX/resolve/main/$FILE_PP_OCRV5_CLS",
                    expectedSizeBytes = 5_000_000L,
                    expectedSha256 = null,
                ),
                ModelArtifact(
                    fileName = FILE_PP_OCRV5_REC,
                    url = "https://huggingface.co/PaddlePaddle/PP-OCRv5-Mobile-ONNX/resolve/main/$FILE_PP_OCRV5_REC",
                    expectedSizeBytes = 18_000_000L,
                    expectedSha256 = null,
                ),
            ),
        ),
    )

    fun findById(modelId: String): ModelSpec? =
        models.firstOrNull { it.id == modelId }

    fun requireById(modelId: String): ModelSpec =
        findById(modelId) ?: throw IllegalArgumentException("Unknown PaddleOCR model id: $modelId")
}
