# FolioScan

Offline Android academic document scanner built with Jetpack Compose (Material 3) in the **Proof Plate** visual system. Captures pages with CameraX, dewarps and levels luminance with stroke-weight-preserving Soft Grayscale, runs a local **PaddleOCR-only** pipeline, and exports pure-Kotlin `.docx` (native OMML math + merged OOXML tables) and `.md` (HTML tables + LaTeX) completely offline.

## What's new in v1.1.0

- **First-run Setup Wizard:** grants `Camera` permission and downloads **PP-OCRv5 Mobile** (~22.5 MB) in one tap, so the first scan works right away.
- **Verified official model downloads:** resumable, SHA-256-checked downloads of the official PaddlePaddle ONNX exports on HuggingFace (`PP-OCRv5`, `PP-StructureV3`), with actionable error messages.
- **Real on-device decoders:** DBNet text detection, CTC recognition, SLANet-Plus table structure and PP-DocLayout layout decoding run through ONNX Runtime Android. No placeholder output.
- **Dynamic Split Compare & inline editing:** the Compare screen shows your actual scan and OCR regions, and you can edit region text inline. There are no mock sample screens.
- **In-app updates:** checks GitHub Releases on `austin12363/Folio-Scan`, downloads the signed APK and launches the installer.

## Offline PaddleOCR Pipeline

Models are downloaded on demand inside the app (resumable HTTP Range transfers, SHA-256 verification):

| Engine | Token | Runtime | Best For |
| --- | --- | --- | --- |
| **PP-OCRv5 Mobile** (default) | `PP-OCR-V5` | ONNX Runtime Android | Fast multilingual text OCR (det / cls / rec) |
| **PP-StructureV3** | `PP-STRUCT-V3` | ONNX Runtime Android | Layout (`PP-DocLayout`), HTML tables (`SLANet-Plus`), text (`PP-OCRv5`) |
| **PaddleOCR-VL-1.6 (0.9B)** | `PADDLE-VL-1.6` | `llama.cpp` (GGUF `Q4_K_M` + `mmproj`) | VLM for academic papers; requires the native `llama.cpp` build to be linked |

See `docs/PADDLE_INTEGRATION.md` for tensor specs, model URLs, and on-device storage layout.

## Building Locally

Requirements:
- JDK 21 (Temurin 21)
- Android SDK (`platforms/android-35`, `build-tools/35.0.0`, optional `ndk/27.2.12479018` + `cmake`)

```bash
./gradlew :app:testDebugUnitTest :app:assembleDebug
```

Release signing is read from environment variables (`FOLIO_KEYSTORE_PATH`, `FOLIO_KEYSTORE_PASSWORD`, `FOLIO_KEY_ALIAS`, `FOLIO_KEY_PASSWORD`) or an untracked `keystore.properties` file. Version defaults are `1.1.0` / `10100` and can be overridden:

```bash
./gradlew :app:assembleRelease -PversionName=1.1.0 -PversionCode=10100
```

## Signed Releases (GitHub Actions)

`.github/workflows/android-release.yml` runs on pushes to `main`, tags matching `v*`, and manual `workflow_dispatch`:

1. Runs `:app:testDebugUnitTest` and `:app:assembleDebug`.
2. Decodes the release keystore from the encrypted `FOLIO_KEYSTORE_BASE64` secret and builds the signed `app-release.apk`.
3. Verifies the signature with `apksigner verify --print-certs` and computes a `.sha256` checksum.
4. Uploads `FolioScan-<version>-release.apk` and its checksum as workflow artifacts on every run.
5. Creates or updates a GitHub Release when pushing a `v*` tag or triggering `workflow_dispatch` with `create_release=true`.

Required repository secrets: `FOLIO_KEYSTORE_BASE64`, `FOLIO_KEYSTORE_PASSWORD`, `FOLIO_KEY_ALIAS`, `FOLIO_KEY_PASSWORD`.

## In-App Updates

In **Models -> App Updates**, FolioScan checks `austin12363/Folio-Scan` GitHub Releases, compares SemVer tags against `BuildConfig.VERSION_NAME`, downloads the signed `.apk` into app cache, and launches Android's package installer (prompting for unknown-sources permission if needed). For private repositories, an optional GitHub Personal Access Token can be entered in-app and is stored locally via DataStore.
