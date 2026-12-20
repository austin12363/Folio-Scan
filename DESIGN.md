---
name: FolioScan
description: Offline Android academic document scanner styled as uncoated archival proof plates with hairline structure and a single periwinkle verification seal.
colors:
  uncoated-stock: "#f5f4f6"
  drift-warm: "#faf6f5"
  drift-cool: "#eef3ef"
  plate-white: "#ffffff"
  plate-soft: "#faf9fb"
  plate-ink: "#16181a"
  ink-muted: "#4e525a"
  hairline-rule: "#c9c7c4"
  verification-seal: "#dcddf3"
  seal-border: "#b5b8de"
  verified-pass: "#1e6b4b"
  verified-pass-bg: "#e6f2ec"
  caution-ink: "#8f5100"
  caution-bg: "#fbf1e1"
  error-ink: "#b42318"
  error-bg: "#fceceb"
  darkroom-ground: "#131517"
  darkroom-plate: "#1b1e21"
  darkroom-ink: "#eeedf0"
  darkroom-muted: "#a5a8b0"
  darkroom-hairline: "#32363c"
  darkroom-seal: "#2c2f4a"
typography:
  display:
    fontFamily: "Public Sans, Helvetica Neue, Roboto, sans-serif"
    fontSize: "1.875rem"
    fontWeight: 400
    lineHeight: 1.05
    letterSpacing: "-0.025em"
  headline:
    fontFamily: "Public Sans, Helvetica Neue, Roboto, sans-serif"
    fontSize: "1.375rem"
    fontWeight: 400
    lineHeight: 1.25
    letterSpacing: "-0.015em"
  title:
    fontFamily: "Public Sans, Helvetica Neue, Roboto, sans-serif"
    fontSize: "0.9375rem"
    fontWeight: 500
    lineHeight: 1.25
    letterSpacing: "-0.01em"
  body:
    fontFamily: "Public Sans, Helvetica Neue, Roboto, sans-serif"
    fontSize: "0.875rem"
    fontWeight: 400
    lineHeight: 1.5
    letterSpacing: "0em"
  label-mono:
    fontFamily: "Roboto Mono, ui-monospace, monospace"
    fontSize: "0.6875rem"
    fontWeight: 500
    lineHeight: 1.3
    letterSpacing: "0.1em"
    fontFeature: "tnum"
  math:
    fontFamily: "Cambria Math, Georgia, serif"
    fontSize: "1.0625rem"
    fontWeight: 400
    lineHeight: 1.35
    letterSpacing: "0em"
rounded:
  plate: "0px"
  seal: "999px"
spacing:
  xs: "4px"
  sm: "8px"
  md: "12px"
  lg: "18px"
  xl: "28px"
components:
  button-primary:
    backgroundColor: "{colors.plate-ink}"
    textColor: "{colors.uncoated-stock}"
    typography: "{typography.label-mono}"
    rounded: "{rounded.plate}"
    padding: "0px 16px"
    height: "48px"
  button-secondary:
    backgroundColor: "transparent"
    textColor: "{colors.plate-ink}"
    typography: "{typography.label-mono}"
    rounded: "{rounded.plate}"
    padding: "0px 16px"
    height: "48px"
  fab-scan:
    backgroundColor: "{colors.plate-ink}"
    textColor: "{colors.uncoated-stock}"
    typography: "{typography.label-mono}"
    rounded: "{rounded.plate}"
    padding: "0px 20px"
    height: "52px"
  seal-badge:
    backgroundColor: "{colors.verification-seal}"
    textColor: "{colors.plate-ink}"
    typography: "{typography.label-mono}"
    rounded: "{rounded.plate}"
    padding: "4px 8px"
  seal-stamp:
    backgroundColor: "{colors.verification-seal}"
    textColor: "{colors.plate-ink}"
    rounded: "{rounded.seal}"
    size: "52px"
---

# Design System: FolioScan

## Overview
**Creative North Star: "The Archival Proof Plate"**

FolioScan treats every photographed academic page as a verified print plate resting on uncoated near-white stock. Instead of borrowing corporate-blue scanner templates or glowing AI effects, the interface stays calm, legible, and sharply registered: razor-thin structural rules divide content, tabular monospace tokens expose engine and structural fidelity plainly, and a single periwinkle seal marks human-ready local proof.

The visual system is engineered for Android phones used across daylight libraries, fluorescent labs, and late-night desks. Both **Uncoated Stock** (light) and **Darkroom Plate** (dark) are first-class Material 3 schemes, preserving contrast above 7:1 for body and secondary ink while keeping native navigation, edge-to-edge insets, predictive Back, and 48 dp touch targets intact.

**Key Characteristics:**
- Uncoated near-white ground with subtle warm and cool paper drift, paired with a true Darkroom counterpart.
- Single-pixel structural hairlines replacing drop-shadowed card stacks and nested containers.
- Sharp rectangular plate geometry reserved for actions and scan frames, contrasted by the circular periwinkle proof seal and Material 3 nav pill.
- Crisp 400-weight grotesque headlines paired exclusively with tabular uppercase monospace for telemetry, indices, table metrics, and code.

## Colors
Restrained uncoated neutrals carry the entire shell so ink hierarchy, hairline structure, and a single periwinkle verification seal do all the communicative work.

### Primary
- **Plate Ink** (`#16181A` light / `#EEEDF0` dark): Primary text, active tab underlines, rectangular primary buttons, Scan Paper FAB, and registration crosshairs. Never pure `#000000`.
- **Verification Seal** (`#DCDDF3` light / `#2C2F4A` dark): Single brand accent reserved for the circular `LOCAL PROOF` stamp, verified `PASS` badges, and the Material 3 bottom navigation active indicator pill.

### Neutral
- **Uncoated Ground** (`#F5F4F6` light / `#131517` dark): Primary app canvas with subtle tonal drift toward **Warm Drift** (`#FAF6F5`) at top-left and **Cool Drift** (`#EEF3EF`) at bottom-right.
- **Plate White** (`#FFFFFF` light / `#1B1E21` dark) and **Plate Soft** (`#FAF9FB` light / `#171A1D` dark): Unbounded scan preview surfaces and elevated modal bottom sheets.
- **Muted Ink** (`#4E525A` light / `#A5A8B0` dark): Secondary metadata, placeholder text, and inactive navigation destinations (≥ 7:1 contrast on ground).
- **Hairline Rule** (`#C9C7C4` light / `#32363C` dark): Structural 1px dividers separating rows, token bars, table cells, and navigation edges.

### Semantic State Roles
- **Verified Pass** (`#1E6B4B` on `#E6F2EC` light / `#62D4A0` on `#172B22` dark): SHA-256 verified weights, completed OCR stages, and verified 1:1 parity checks.
- **Caution Ink** (`#8F5100` on `#FBF1E1` light / `#F2B45A` on `#2C2214` dark): Tight 8 GB RAM warnings for MinerU 2.5 and pending subscript/equation review flags.
- **Error Ink** (`#B42318` on `#FCECEB` light / `#FF847A` on `#321A18` dark): Failed downloads, OOM recovery, or malformed LaTeX/HTML export errors.

**The Uncoated Stock Rule.** Never use pure `#000000` ink or flat `#FFFFFF` full-screen grounds; keep ink at `#16181A` and allow subtle warm/cool surface drift so scanned paper thumbnails sit naturally inside the app shell.

**The Single Seal Rule.** Reserve periwinkle (`#DCDDF3` / `#2C2F4A`) strictly for proof verification and active Material 3 navigation state — never scatter accent colors onto inactive chrome, decorative icons, or marketing banners.

## Typography
**Display / Body Font:** `Public Sans` (fallback: `Helvetica Neue`, `Roboto`, sans-serif) for quiet grotesque precision without italics in UI headings or display roles.
**Label-Mono Font:** `Roboto Mono` (fallback: `ui-monospace`, monospace) with `tabular-nums` (`tnum`) enabled on every number, index, table cell, and hardware metric.
**Math Font:** `Cambria Math` (fallback: `Georgia`, serif) for typeset academic equations and inline mathematical symbols (`R²`, integrals, Greek glyphs).

### Hierarchy
- **Display** (`400`, `30sp`, `32sp` line-height, `-0.75sp` tracking): Library wordmark (`FolioScan`) only.
- **Headline** (`400`, `22sp`, `28sp` line-height, `-0.33sp` tracking): Companion spec and section titles.
- **Title** (`500`, `15–20sp`, tight `-0.15sp` to `-0.3sp` tracking): Screen headers and scan plate row titles.
- **Body** (`400`, `13.5–14sp`, `20–21sp` line-height): Descriptions, extracted softcopy paragraphs, and modal explanations (scaled in `sp` for Android `font_scale 1.3`).
- **Label Mono** (`500–600`, `11–12sp`, `0.08–0.12em` tracking, uppercase): Fidelity tokens (`MINERU-2.5`, `4×4 SPAN`, `OMML`), plate indices (`PL. 01`), buttons, and bottom navigation labels.
- **Math** (`400`, `17sp` / `1.0625rem`, `1.35` line-height): Typeset academic equations and inline mathematical notation (`Cambria Math`, `Georgia`, serif).

## Layout
Mobile-first single-column Android shell (`390×844` baseline) with generous horizontal gutters (`18px`), edge-to-edge system bar insets, and fixed Material 3 bottom navigation (`76px` height). List rows separate with full-bleed `1px` hairlines rather than inset rounded cards, maintaining crisp rhythm even at `1.3×` system font scale.

On wide desktop documentation views, the `390×844` phone prototype sits beside a clean two-column spec sheet divided by top hairlines with zero nested boxes.

## Elevation & Depth
**Flat hairline architecture.** Structural hierarchy comes from `1px` `#C9C7C4` rules and subtle surface shifts (`#F5F4F6` → `#FAF9FB` → `#FFFFFF`), not drop shadows.

- **Transient Overlays Only:** The rectangular **Scan Paper** FAB uses a soft ink shadow (`0 8px 22px -6px rgba(22, 24, 26, 0.32)`), and the Snackbar uses `0 10px 24px rgba(0, 0, 0, 0.24)` so floating elements separate cleanly from scrolling rows.
- **Zero Glows or Blur:** Avoid frosted glass panels, colored zero-offset glows, or hard comic offset shadows.

**The Hairline Hierarchy Rule.** Separate sibling rows, table cells, and sections with `1px` horizontal rules before introducing any enclosing box; never nest cards inside cards.

## Shapes
- **Architectural Plate (`0px` radius):** Buttons, FAB, scan thumbnails, proof previews, tables, and modal bottom sheets use sharp `90°` corners matching printed proof plates.
- **Verification Seal & Nav Indicator (`999px` / `50%` circle):** Circular geometry belongs exclusively to the rotating `LOCAL PROOF` stamp, the camera shutter button, and Material 3's active bottom navigation indicator pill.
- **Registration Crosshairs:** Delicate `9×9px` `+` corner ticks mark scan plate thumbnails, active proof previews, camera quad locks, and equation inspection frames.

## Components
- **Primary Button & Scan FAB:** Sharp `0px` **Plate Ink** rectangle (`48px` min button height, `52px` FAB height), uppercase **Label Mono** text (`0.1em` tracking), crisp hover opacity (`0.90–0.92`) and active slight press scale (`0.98`).
- **Secondary Outline Button:** Transparent ground, `1px solid` **Plate Ink** border, `48px` min height, uppercase **Label Mono** text, tinting to **Plate Soft** on hover.
- **Hairline Tabs & Underlined Search:** Full-width `1px` bottom rule with `2px` **Plate Ink** active underline (`44px`+ touch height) — replacing pill-shaped filter carousels.
- **Local Proof Seal Stamp:** `52px` circular **Verification Seal** (`#DCDDF3`) with `1px` `#B5B8DE` border and rotating SVG `textPath` ring (`28s linear infinite`, paused under reduced motion); tapping jumps directly to Offline Models.
- **Plate Row:** Three-column grid (`52px` crosshair-marked thumbnail, title + mono fidelity tokens, and **Seal Badge** `PASS` / `CHECK`), minimum row height comfortably exceeding `48dp` with full-row press target.
- **Material 3 Bottom Navigation:** Four destinations (`LIBRARY`, `SCAN`, `COMPARE`, `MODELS`) at `76px` total height, `48dp+` hit areas, uppercase mono labels, and periwinkle active pill indicator.
- **Split Compare Region Row:** Fixed-scale 1:1 numbered row (`01`–`04`) where selecting any region highlights its twin in the scan crop and dims uninspected items (`opacity: 0.42`) to protect visual focus.

## Do's and Don'ts
### Do:
- **Do** keep Soft Grayscale enabled by default in Camera capture (**The Stroke-Weight Preservation Rule.**) so VLMs retain **bold** vs. regular weight and *italic* slant.
- **Do** use tabular monospace (`Roboto Mono`, `tnum`) for plate indices, RAM telemetry, DPI, and table values so columns stay vertically aligned.
- **Do** verify every screen at `font_scale 1.3` and in both **Uncoated Stock** and **Darkroom Plate** themes.
- **Do** honor Android `Remove Animations` / `prefers-reduced-motion` by pausing the circular seal ring and sweeping scan indicator.

### Don't:
- **Don't** place rounded elevated card grids, drop shadows, or nested boxes where a `1px` `#C9C7C4` hairline cleanly divides content.
- **Don't** introduce neon glows, gradient text, decorative glass blur, or kicker/eyebrow labels above headings.
- **Don't** replace readable mono tokens (`MINERU-2.5`, `4×4 SPAN`, `OMML`) with cryptic color-only dots or emoji icons.
- **Don't** hide offline model identity, RAM limits on 8 GB devices, or unverified equation flags behind optimistic `Done` states.
