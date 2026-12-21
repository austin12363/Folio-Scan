# FolioScan PaddleOCR Integration Guide (v1.1.0)

FolioScan standardizes exclusively on the **Apache 2.0 PaddleOCR 3-tier offline pipeline** — zero cloud OCR calls and zero scan data ever leaves the device.

| Tier | Model ID | Token | Runtime | Total Size | Default | Status in v1.1.0 |
|---|---|---|---|---|---|---|
| Fast Mobile OCR | `pp_ocr_v5` | `PP-OCR-V5` | ONNX Runtime Mobile `1.20.0` | **22.5 MB** | Yes | Real DBNet + orientation + CTC decoding |
| Layout + HTML Tables | `pp_structure_v3` | `PP-STRUCT-V3` | ONNX Runtime Mobile `1.20.0` | **160 MB** (reuses PP-OCRv5) | Recommended on 4 GB+ | Real PP-DocLayout + SLANet-Plus HTML tables |
| Academic VLM | `paddle_ocr_vl` | `PADDLE-VL-1.6` | `llama.cpp` + Vulkan | **856 MB** | Optional | Downloads verified GGUF; requires native CMake build |

---

## 1. Verified HTTP-200 HuggingFace Artifacts (`ModelCatalog.kt`)

### `pp_ocr_v5` — PP-OCRv5 Mobile (22.5 MB)
| Local Filename | URL | Exact Bytes |
|---|---|---|
| `pp_ocrv5_det.onnx` | `https://huggingface.co/PaddlePaddle/PP-OCRv5_mobile_det_onnx/resolve/main/inference.onnx` | `4,826,518` |
| `pp_ocrv5_cls.onnx` | `https://huggingface.co/PaddlePaddle/PP-LCNet_x0_25_textline_ori_onnx/resolve/main/inference.onnx` | `1,019,454` |
| `pp_ocrv5_rec.onnx` | `https://huggingface.co/PaddlePaddle/PP-OCRv5_mobile_rec_onnx/resolve/main/inference.onnx` | `16,534,782` |
| `pp_ocrv5_rec.yml` | `https://huggingface.co/PaddlePaddle/PP-OCRv5_mobile_rec_onnx/resolve/main/inference.yml` | `148,345` |

### `pp_structure_v3` — PP-StructureV3 · Layout + Tables (160 MB standalone)
| Local Filename | URL | Exact Bytes |
|---|---|---|
| `pp_doclayout.onnx` | `https://huggingface.co/PaddlePaddle/PP-DocLayout_plus-L_onnx/resolve/main/inference.onnx` | `129,736,329` |
| `pp_doclayout.yml` | `https://huggingface.co/PaddlePaddle/PP-DocLayout_plus-L_onnx/resolve/main/inference.yml` | `1,838` |
| `slanet_plus_table.onnx` | `https://huggingface.co/PaddlePaddle/SLANet_plus_onnx/resolve/main/inference.onnx` | `7,782,138` |
| `slanet_plus_table.yml` | `https://huggingface.co/PaddlePaddle/SLANet_plus_onnx/resolve/main/inference.yml` | `2,035` |
| *(shared)* `pp_ocrv5_*` | Reused locally from `<filesDir>/models/pp_ocr_v5/` when already downloaded | `22,529,099` |

### `paddle_ocr_vl` — PaddleOCR-VL-1.6 · 0.9B VLM (856 MB)
| Local Filename | URL | Exact Bytes |
|---|---|---|
| `PaddleOCR-VL-1.6-Q4_K_M.gguf` | `https://huggingface.co/LunarOilRig/PaddleOCR-VL-1.6-GGUF-Q4/resolve/main/PaddleOCR-VL-1.6-Q4_K_M.gguf` | `300,219,360` |
| `mmproj-Q8_0.gguf` | `https://huggingface.co/LunarOilRig/PaddleOCR-VL-1.6-GGUF-Q4/resolve/main/mmproj-Q8_0.gguf` | `597,565,600` |

---

## 2. Verified ONNX Tensor Contracts & Decoders

| Model | Input Tensor(s) | Channel / Norm | Output Tensor(s) | Kotlin Decoder |
|---|---|---|---|---|
| `PP-OCRv5_mobile_det` | `"x"` `[1, 3, H, W]` (`resize_long=960`, mult-of-32) | BGR, ImageNet mean/std | `"fetch_name_0"` `[1, 1, H, W]` | `DbNetPostProcessor` (BFS, `bin=0.30`, `box=0.55`, `unclip=1.5`) |
| `PP-LCNet_x0_25_textline_ori` | `"x"` `[1, 3, 80, 160]` (exact `80×160`) | BGR, ImageNet mean/std | `[1, 2]` | `CtcGreedyDecoder.shouldRotate180` (`> 0.85` rotates 180°) |
| `PP-OCRv5_mobile_rec` | `"x"` `[1, 3, 48, W]` (`W ∈ [32..1600]`) | BGR, `(px/255 - 0.5) / 0.5` | `"fetch_name_0"` `[1, T, 18385]` | `CtcGreedyDecoder.decode` + `PaddleYamlParser` (`18,383` chars + blank + space) |
| `SLANet_plus` | `"x"` `[1, 3, 488, 488]` (bottom-right zero pad) | BGR, ImageNet mean/std | `"fetch_name_0"` `[1, T, 8]`, `"fetch_name_1"` `[1, T, 50]` | `SlaNetTableDecoder` (HTML tags + IoU/center OCR cell match) |
| `PP-DocLayout_plus-L` | `im_shape [1,2]`, `image [1,3,800,800]`, `scale_factor [1,2]` | RGB, `[0, 1]` | `[N, 6]` (`[cls, score, x1, y1, x2, y2]`) | `DocLayoutPostProcessor` (`score >= 0.45`, reading order) |

---

## 3. On-Device Storage Layout

```text
<filesDir>/models/
├── pp_ocr_v5/
│   ├── pp_ocrv5_det.onnx
│   ├── pp_ocrv5_cls.onnx
│   ├── pp_ocrv5_rec.onnx
│   └── pp_ocrv5_rec.yml
├── pp_structure_v3/
│   ├── pp_doclayout.onnx
│   ├── pp_doclayout.yml
│   ├── slanet_plus_table.onnx
│   ├── slanet_plus_table.yml
│   └── pp_ocrv5_{det,cls,rec.onnx,rec.yml}  (copied locally from pp_ocr_v5/ if present)
└── paddle_ocr_vl/
    ├── PaddleOCR-VL-1.6-Q4_K_M.gguf
    └── mmproj-Q8_0.gguf
```

---

## 4. Native `llama.cpp` Setup (for `PaddleOCR-VL-1.6`)

1. Fetch `llama.cpp` into `third_party/llama.cpp`: `./scripts/fetch_llama_cpp.sh`
2. Install Android **NDK 27** and **CMake 3.22.1+** via SDK Manager (`app/build.gradle.kts` enables CMake automatically when present).
3. Official `PaddleOCR-VL-1.6` prompt prefixes used in `TwoStageOcrPipeline.paddleOcrVlPrompt`:
   - `HEADING`, `EMPHASIS`, `TEXT`, `FIGURE`: `<__media__>OCR:`
   - `TABLE`: `<__media__>Table Recognition:`
   - `EQUATION`: `<__media__>Formula Recognition:`
