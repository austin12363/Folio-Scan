# FolioScan PaddleOCR Integration Guide

FolioScan standardizes exclusively on the **Apache 2.0 PaddleOCR 3-tier offline pipeline** — no cloud APIs and no scan data ever leaves the device.

| Tier | Model ID | Token | Runtime | Artifacts | Approx. Size | Best For |
|---|---|---|---|---|---|---|
| Flagship VLM | `paddle_ocr_vl` | `PADDLE-VL-1.6` | `llama.cpp` + Vulkan | `paddleocr-vl-1.6-0.9b-q4_k_m.gguf` + `mmproj-paddleocr-vl-1.6-f16.gguf` | ~920 MB | Multi-column academic papers, bold/italic, merged HTML tables, dense LaTeX |
| Modular Structure | `pp_structure_v3` | `PP-STRUCT-V3` | ONNX Runtime Mobile | `pp_doclayout.onnx`, `slanet_plus_table.onnx`, `pp_formulanet.onnx`, `pp_ocrv5_rec.onnx` | ~140 MB | Fast layout + HTML `<table>` + LaTeX formula extraction on 4–6 GB RAM phones |
| Fast Mobile OCR | `pp_ocr_v5` | `PP-OCR-V5` | ONNX Runtime Mobile | `pp_ocrv5_det.onnx`, `pp_ocrv5_cls.onnx`, `pp_ocrv5_rec.onnx` | ~35 MB | Ultra-fast multilingual text OCR on older hardware |

---

## 1. On-Device Storage Layout

Downloaded weights live inside app-private storage (managed by `ModelDownloadManager`):

```text
<filesDir>/models/
├── paddle_ocr_vl/
│   ├── paddleocr-vl-1.6-0.9b-q4_k_m.gguf
│   └── mmproj-paddleocr-vl-1.6-f16.gguf
├── pp_structure_v3/
│   ├── pp_doclayout.onnx
│   ├── slanet_plus_table.onnx
│   ├── pp_formulanet.onnx
│   └── pp_ocrv5_rec.onnx
└── pp_ocr_v5/
    ├── pp_ocrv5_det.onnx
    ├── pp_ocrv5_cls.onnx
    └── pp_ocrv5_rec.onnx
```

> When `pp_structure_v3/pp_doclayout.onnx` is present, **PaddleOCR-VL-1.6** automatically reuses it for Stage 1 layout segmentation; otherwise FolioScan falls back seamlessly to its built-in pure-Kotlin `ProjectionProfileSegmenter`.

---

## 2. Exporting PP-OCRv5 & PP-StructureV3 to ONNX Runtime Mobile

1. Install Paddle2ONNX and ONNX Runtime tools in a desktop Python environment:
   ```bash
   pip install paddlepaddle paddle2onnx onnx onnxruntime
   ```
2. Export each Paddle inference graph (`inference.pdmodel` / `inference.pdiparams`) at opset 16:
   ```bash
   # Text detection (DBNet)
   paddle2onnx --model_dir PP-OCRv5_mobile_det_infer \
     --model_filename inference.pdmodel \
     --params_filename inference.pdiparams \
     --save_file pp_ocrv5_det.onnx --opset_version 16 --enable_onnx_checker True

   # Orientation classifier & recognition
   paddle2onnx --model_dir PP-LCNet_x1_0_textline_ori_infer --save_file pp_ocrv5_cls.onnx --opset_version 16
   paddle2onnx --model_dir PP-OCRv5_mobile_rec_infer --save_file pp_ocrv5_rec.onnx --opset_version 16

   # Layout, table structure, and formula recognition
   paddle2onnx --model_dir PP-DocLayout_plus-L_infer --save_file pp_doclayout.onnx --opset_version 16
   paddle2onnx --model_dir SLANet_plus_infer --save_file slanet_plus_table.onnx --opset_version 16
   paddle2onnx --model_dir PP-FormulaNet_plus-M_infer --save_file pp_formulanet.onnx --opset_version 16
   ```
3. Optional INT8 dynamic quantization for smaller mobile footprints:
   ```python
   from onnxruntime.quantization import quantize_dynamic, QuantType
   quantize_dynamic("pp_ocrv5_rec.onnx", "pp_ocrv5_rec_int8.onnx", weight_type=QuantType.QInt8)
   ```
4. **Input preprocessing** (`PaddleTensorPreprocessor` in `ocr/PaddleOnnxRuntime.kt`):
   - Layout: planar NCHW `[1, 3, H, W]`, `H` and `W` rounded to multiples of 32 for `PP-DocLayout` / `DBNet`.
   - Channel normalization: `mean = [0.485, 0.456, 0.406]`, `std = [0.229, 0.224, 0.225]`.
   - Crop shapes used by `PaddleOnnxRuntime`:
     - `pp_doclayout.onnx`: max side `640`
     - `pp_ocrv5_det.onnx`: max side `960`
     - `pp_ocrv5_cls.onnx`: `192 × 48`
     - `pp_ocrv5_rec.onnx`: `320 × 48`
     - `slanet_plus_table.onnx`: `488 × 488`
     - `pp_formulanet.onnx`: `384 × 384`
5. **Post-processing decoders to attach**:
   - `pp_ocrv5_rec.onnx`: CTC greedy argmax using `ppocrv5_dict.txt` (skipping blank index 0 and repeated indices).
   - `slanet_plus_table.onnx`: token decoder mapping HTML structure tokens (`<thead>`, `<tr>`, `<td colspan="…">`, `<td rowspan="…">`) merged with OCR line text.
   - `pp_formulanet.onnx`: autoregressive LaTeX tokenizer emitting `$$...$$` strings consumed directly by FolioScan's `LatexToOmmlConverter`.

---

## 3. Integrating PaddleOCR-VL-1.6 via `llama.cpp` + Vulkan

1. Fetch `llama.cpp` into `third_party/llama.cpp`:
   ```bash
   ./scripts/fetch_llama_cpp.sh
   ```
2. Install Android **NDK 27** and **CMake 3.22.1+** through Android Studio SDK Manager (`app/build.gradle.kts` enables CMake automatically when both are present).
3. Quantize or obtain the GGUF language backbone + F16 vision projector:
   ```bash
   python third_party/llama.cpp/convert_hf_to_gguf.py PaddleOCR-VL-1.6 --outfile paddleocr-vl-1.6-f16.gguf
   ./build/bin/llama-quantize paddleocr-vl-1.6-f16.gguf paddleocr-vl-1.6-0.9b-q4_k_m.gguf Q4_K_M
   python third_party/llama.cpp/convert_hf_to_gguf.py PaddleOCR-VL-1.6 --mmproj --outfile mmproj-paddleocr-vl-1.6-f16.gguf
   ```
4. Pin exact SHA-256 hashes in `ModelCatalog.kt` (`expectedSha256`) whenever hosting verified release mirrors so `ModelDownloadManager` enforces strict checksum verification.

---

## 4. Official PaddleOCR-VL-1.6 Region Prompts

`TwoStageOcrPipeline.paddleOcrVlPrompt(type)` dispatches these exact multimodal prompt prefixes to `LlamaJniBridge`:

| Region Type | Prompt Prefix |
|---|---|
| `HEADING`, `EMPHASIS`, `TEXT`, `FIGURE` | `<__media__>OCR:` |
| `TABLE` | `<__media__>Table Recognition:` |
| `EQUATION` | `<__media__>Formula Recognition:` |

---

## 5. Preprocessing Best Practice

FolioScan applies **Soft Grayscale** (`SoftGrayscaleFilter`) instead of pure binary thresholding. Preserving 8-bit anti-aliased edge gradients keeps **bold** vs. regular weight and *italic* slant intact for both `PP-OCRv5` and `PaddleOCR-VL-1.6`.
