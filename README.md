# FolioScan

Offline Android academic document scanner built with Jetpack Compose (Material 3) in the **Proof Plate** visual system. Captures pages with CameraX, dewarps and levels luminance with stroke-weight-preserving Soft Grayscale, runs a 3-tier **PaddleOCR-only** local pipeline, and exports pure-Kotlin `.docx` (native OMML math + merged OOXML tables) and `.md` (HTML tables + LaTeX) completely offline.

## 3-Tier Offline PaddleOCR Pipeline

Models are downloaded on demand inside the app with resumable HTTP Range transfers and SHA-256 verification:

| Engine | Token | Runtime | Size | Best For |
| --- | --- | --- | --- | --- |
| **PaddleOCR-VL-1.6 (0.9B)** | `PADDLE-VL-1.6` | `llama.cpp` (GGUF `Q4_K_M` + `mmproj`, Vulkan optional) | ~920 MB | Default academic papers: bold/italic emphasis, merged tables, LaTeX equations |
| **PP-StructureV3** | `PP-STRUCT-V3` | ONNX Runtime Android (`onnxruntime-android:1.20.0`) | ~140 MB | Modular layout (`PP-DocLayout`), HTML tables (`SLANet-Plus`), LaTeX formulas (`PP-FormulaNet`), text (`PP-OCRv5`) |
| **PP-OCRv5 Mobile** | `PP-OCR-V5` | ONNX Runtime Android (`INT8`) | ~35 MB | Ultra-fast multilingual text OCR (`det` / `cls` / `rec`) |

See `docs/PADDLE_INTEGRATION.md` for `paddle2onnx` conversion, GGUF quantization, on-device storage layout, and exact prompts.

## Building Locally

Requirements:
- JDK 21 (Temurin 21)
- Android SDK (`platforms/android-35`, `build-tools/35.0.0`, optional `ndk/27.2.12479018` + `cmake`)

```bash
./gradlew :app:testDebugUnitTest :app:assembleDebug
```

Release signing is read from environment variables (`FOLIO_KEYSTORE_PATH`, `FOLIO_KEYSTORE_PASSWORD`, `FOLIO_KEY_ALIAS`, `FOLIO_KEY_PASSWORD`) or an untracked `keystore.properties` file. Version overrides accept Gradle properties:

```bash
./gradlew :app:assembleRelease -PversionName=1.0.0 -PversionCode=10000
```

## Signed Releases (GitHub Actions)

`.github/workflows/android-release.yml` runs on pushes to `main`, tags matching `v*`, and manual `workflow_dispatch`:

1. Runs `:app:testDebugUnitTest` and `:app:assembleDebug`.
2. Decodes the release keystore from the encrypted `FOLIO_KEYSTORE_BASE64` secret and builds the signed `app-release.apk`.
3. Verifies the signature with `apksigner verify --print-certs` and computes a `.sha256` checksum.
4. Uploads `FolioScan-<version>-release.apk` and its checksum as workflow artifacts on every run.
5. Creates or updates a GitHub Release when pushing a `v*` tag or triggering `workflow_dispatch` with `create_release=true`.

Required repository secrets:
- `FOLIO_KEYSTORE_BASE64`
- `FOLIO_KEYSTORE_PASSWORD`
- `FOLIO_KEY_ALIAS`
- `FOLIO_KEY_PASSWORD`

## In-App Updates

In **Models -> App Updates**, FolioScan checks `austin12363/Folio-Scan` GitHub Releases, compares SemVer tags against `BuildConfig.VERSION_NAME`, downloads the signed `.apk` into app cache, verifies readiness via `FileProvider`, and launches Android's package installer (prompting for unknown-sources permission if needed). For private repositories, an optional GitHub Personal Access Token can be entered in-app and stored locally via DataStore.
