# Product

<!-- impeccable:product-schema 1 -->

## Platform

android

## Stack

Kotlin + Jetpack Compose (Material 3), CameraX + pure-Kotlin quad detection & dewarp, 3-tier offline **PaddleOCR** engine (`PP-OCRv5 Mobile` + `PP-StructureV3` via ONNX Runtime Mobile `1.20.0`, and `PaddleOCR-VL-1.6` via on-device `llama.cpp` + Vulkan GPU offload), Room + DataStore persistence, native offline OOXML/OMML `.docx` + UTF-8 `.md` export, and signed GitHub Releases in-app auto-updater (`austin12363/Folio-Scan`). Targeting Android phones first.

## Users

Students and academic researchers digitizing printed papers, textbooks, problem sets, and lab notes at a desk, library, or seminar room — capturing physical pages on an Android phone to turn them into editable softcopies without retyping equations or rebuilding tables.

## Product Purpose

Convert photographed or scanned physical academic pages into structurally faithful `.md` and `.docx` softcopies completely offline, preserving merged tables (`colspan`/`rowspan`), **bold** and *italic* emphasis, multi-column reading order, and editable LaTeX/OMML mathematical equations. Success means a user can photograph a dense page, verify visual parity against the scan, and export a ready-to-edit `.md` or Word `.docx` file with zero cloud upload.

## Positioning

A 100% air-gapped, on-device **PaddleOCR** document scanner offering three swappable Apache 2.0 tiers — `PaddleOCR-VL-1.6` (0.9B VLM via `llama.cpp` + Vulkan), `PP-StructureV3` (modular ONNX layout, `SLANet-Plus` tables, and `PP-FormulaNet` LaTeX), and `PP-OCRv5 Mobile` (ultra-fast INT8 text OCR) — reconstructing complex tables, inline bold/italic styling, and native editable Word equations locally without cloud OCR APIs.

## Operating Context

Used on Android phones (8 GB+ RAM target for `PaddleOCR-VL-1.6`, 4 GB+ for `PP-StructureV3`, 3 GB+ for `PP-OCRv5 Mobile`) in libraries, dorm rooms, lecture halls, and labs under varied lighting. Exports move into academic tools such as Obsidian, LaTeX editors, and Microsoft Word / LibreOffice Writer. Model weights (35 MB to 920 MB) are downloaded on demand inside the app via resumable HTTP `Range` requests with SHA-256 verification rather than bundled in the APK. Signed APK updates are distributed via GitHub Releases (`austin12363/Folio-Scan`) and checked in-app via `GitHubUpdateManager`.

## Capabilities and Constraints

- 100% offline inference and export — zero scan data leaves the device.
- Strictly PaddleOCR Apache 2.0 on-demand models:
  - **PaddleOCR-VL-1.6 (0.9B, `PADDLE-VL-1.6`, ~920 MB GGUF + mmproj)** — default flagship VLM for multi-column academic papers, bold/italic, merged tables, and LaTeX equations via `llama.cpp` + Vulkan.
  - **PP-StructureV3 (`PP-STRUCT-V3`, ~140 MB ONNX)** — modular `PP-DocLayout` + `SLANet-Plus` HTML tables + `PP-FormulaNet` LaTeX + `PP-OCRv5` recognition via ONNX Runtime Mobile.
  - **PP-OCRv5 Mobile (`PP-OCR-V5`, ~35 MB ONNX INT8)** — ultra-fast multilingual text OCR (`det` + `cls` + `rec`) via ONNX Runtime Mobile.
- Image preprocessing preserves soft grayscale stroke weights (avoiding harsh binary thresholding) so VLMs and ONNX OCR retain bold vs. regular and italic recognition.
- Inference runs in an isolated `:ocr` Android process / Foreground Service with Vulkan GPU offload and bounded resolution (`1600px` / `2048px`) to avoid UI crashes or OOM on 8 GB phones.
- Offline export to `.md` (with HTML `<table>` for merged cells and `$`/`$$` LaTeX) and `.docx` (native `<w:gridSpan>`, `<w:vMerge>`, `<w:b/>`, `<w:i/>`, and OMML equations).
- In-app GitHub Releases updater (`GitHubUpdateManager`) checking `austin12363/Folio-Scan/releases/latest` (supporting optional private-repo GitHub token in DataStore), downloading signed release APKs, and launching the Android package installer safely via `FileProvider`.
- Android phones first; tablet/foldable adaptive layouts are out of initial scope.

## Brand Commitments

Working name: **FolioScan** (Proof Plate visual world).

## Evidence on Hand

Sample scanned documents, tables, and equations seeded on first launch are illustrative synthetic academic material and must not be mistaken for measured production benchmarks.

## Product Principles

1. **Verifiable fidelity over magic:** Let users inspect and compare extracted tables, styling, and equations directly against the original scan before exporting.
2. **Offline truth, zero hidden cloud:** Make local execution, active PaddleOCR tier, and on-device resource usage transparent and controllable.
3. **Preserve typographic and mathematical structure:** Never flatten bold/italic, merged cells, or math equations into plain text.
4. **Native Android fluency:** Respect Material 3 navigation, edge-to-edge insets, predictive Back, and touch/type accessibility so the tool disappears into the study workflow.

## Accessibility & Inclusion

Follow Material 3 Android accessibility baselines: minimum 48×48 dp touch targets, `sp`-scaled typography supporting system font scaling up to 1.3× without clipped labels, first-class light and dark schemes, and honoring Android's Remove Animations setting.
