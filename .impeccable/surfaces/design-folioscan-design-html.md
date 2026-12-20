---
version: 1
slug: "design-folioscan-design-html"
primary_target: "design/folioscan-design.html"
related_targets: ["app/src/main/java/com/folioscan/ui/theme/Theme.kt"]
---

# FolioScan — Proof Plate Surface Brief

- **Primary target:** `design/folioscan-design.html`
- **Related target:** `app/src/main/java/com/folioscan/ui/theme/Theme.kt`
- **Mode:** `operate`
- **Platform:** `android` (phones first, `390×844` baseline)
- **Audience & Job:** Students and academic researchers scanning printed papers, textbooks, and lab notes completely offline into verified `.md` and `.docx` softcopies with merged tables, **bold**/*italic* emphasis, and editable LaTeX/OMML equations.
- **Outcome & Proof:** Open directly to Library home, tap **Scan Paper** for stroke-preserving soft grayscale capture, watch two-stage on-device OCR stream regions, verify merged tables/bold-italic/equations at 1:1 scale in **Split Compare**, and export `.docx` or `.md` offline with 0 B uploaded.

## Direction contract

- **THESIS:** FolioScan is an archival proof-plate document scanner for Android that treats every photographed academic page like a verified print plate — refusing both generic corporate-blue scanner clutter and gimmicky neon AI chrome.
- **OWN-WORLD:** Uncoated near-white stock (`#F5F4F6` with subtle tonal drift `#FAF6F5`/`#EEF3EF`; first-class darkroom counterpart `#131517` / `#1B1E21`), deep ink `#16181A`, 1px structural hairlines `#C9C7C4`, single periwinkle verification seal `#DCDDF3` (dark `#2C2F4A` with `#DCDDF3` ink), one crisp grotesque (`Public Sans` / `Roboto` Android scale) paired with tabular uppercase monospace tokens (`Roboto Mono`), corner `+` registration crosshairs, and native Material 3 Android navigation and controls.
- **STORY:** A student opens FolioScan to their Library home, sees exact offline model and structural parity tokens (`MINERU-2.5 · 4×4 SPAN · OMML PASS`), taps **Scan Paper** to capture in stroke-preserving soft grayscale with locked registration crosshairs, watches two-stage on-device extraction stream region-by-region, verifies merged tables, bold/italic, and LaTeX/OMML at 1:1 scale in Split Compare, and exports `.docx` or `.md` offline with 0 B uploaded.
- **FIRST VIEWPORT:** Portrait `390×844` Material 3 Library screen on uncoated `#F5F4F6` stock: top bar with `FolioScan` grotesque wordmark, circular `#DCDDF3` `LOCAL PROOF` seal, and hairline-divided mono telemetry bar (`MINERU-2.5 · 1.6 GB RAM · 300 DPI`); underlined search input and hairline-tab filter row (`ALL / TABLES / LATEX / VERIFIED`); hairline-separated scan rows with `+` corner-registered thumbnails, `PL. 01` index, grotesque title, mono fidelity tokens, and periwinkle `PASS` seal; compact `ACTIVE PROOF · PLATE 01` split parity strip; high-contrast `#16181A` **SCAN PAPER** FAB anchored above the 4-destination Material 3 bottom navigation bar (`LIBRARY / SCAN / COMPARE / MODELS`).
- **FORM:** `design-annual-s-plate-section` (Proof Plate — competitive catalog challenger, `seed:af6ee391dc24c405`).
- **FINISH:** `"unreviewed and undocumented is unfinished; this build ends with the finish review, the verdict, DESIGN.md, and every shipping raster carrying its provenance"`

## Open decisions & constraints

- Working product name is **FolioScan** (final release name open).
- Synthetic sample academic scans, metrics, and model telemetry are illustrative demonstration material, not measured production benchmarks.
- Android emulator screenshot verification (`adb exec-out screencap -p`) is deferred until the Android SDK/Gradle app module is installed and built.
