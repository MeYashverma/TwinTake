# Iteration 25 — Architecture Audit, Implementation & Verification Report

**Branch:** `arena/10e380f3-twintake` (from `main` @ `b1dba3a`, the v1.2.0 merge).
**Target device:** OPPO K13 Turbo Pro 5G (CPH2731), Snapdragon 8s Gen 4, 8 GB, Android 16 / ColorOS 16, Camera2 LEVEL 3.
**Release status:** merged to `main` and shipped as the signed **v1.3.0** APK (versionCode 4) with explicit
user authorization ("release a stable release apk. and merge the branch."). Earlier iterations held at PR-only.

> **Verification legend:** **[implemented+tested]** = pure logic, unit-tested locally AND on CI.
> **[implemented, needs device]** = framework code compiled on CI; behavior/quality on the CPH2731 NOT yet
> verified. **[partial]**, **[not feasible]**, **[needs device]** as marked. **No physical-device verification,
> performance number, screenshot, or original-vs-enhanced photo is claimed anywhere until actually measured on
> the CPH2731.** This report states design-time bounds and the measurement methodology instead of fabricating results.

---

## 0. REVISION after on-device feedback (supersedes the original P2 / P3 below)

The user tested on the CPH2731 and gave two directives; both are implemented (CI **346/346**):

1. **Auto-rotation removed — camera locked to portrait.** The original Priority 2 (per-icon rotation) and the
   Iteration-24 landscape reflow were **deleted**: `UiOrientation` + tests, `LocalIconRotation`, the animated
   `HudIconButton` glyph, `LandscapeCameraHud`/`LandscapeModeChips`/`LandscapeLensChips`, the `isLandscape`
   branches, the gravity `OrientationEventListener`, and the inert `CameraUiState.quarterTurns`. Manifest
   `screenOrientation` is now `portrait`. **Kept:** display-referenced upright (0 when locked), the
   `rotationOffset` calibration, and Horizon Lock. See `ORIENTATION-UX.md`. The P2 section below is historical.
2. **Zoom enhancement overhauled (root cause + strength).** At 5×+ the enhancement *did* run but looked flat
   because the HAL zooms+upscales the JPEG, so the burst frames were already soft and SR had no real detail to
   recover. **Fix:** the burst now captures **full sensor** (`CameraEngine.applyFullSensorZoom`) and applies the
   zoom as a software crop (`glScale = 1/totalZoom`), giving MFSR genuine subpixel detail. **Plus** a new honest
   detail stage `domain/DetailEnhance.kt` (multi-scale Gaussian unsharp + mid-tone clarity; Enhanced stronger than
   Auto) replaces the too-weak 0.35 box unsharp so the recovered detail is visible. Working budget 1200→1400px;
   non-base frames freed early. *Core tested; on-device quality still [needs device] — re-test required.*

---

## 1. Architecture audit (summary)
Full detail in `docs/ITER25-RESEARCH.md`. Key findings that shaped the work:
- The roll/orientation math (`LevelMath`, `SamplerRoll`, `Orientation`) and the WYSIWYG cover-clip renderer
  (`RenderThread.drawCoverClip`, shared by preview AND both encoders) are a strong reusable base. Horizon Lock
  is an **extension** (unclamp roll + dynamic crop), not a rewrite.
- The photo pipeline was strictly single-frame (`PhotoCaptureEngine` → `PhotoProcessor.process`); genuine SR
  needed a new burst source + align/merge core.
- Iteration 24 already shipped the adaptive portrait/landscape layout + hysteresis; P2 adds per-control icon
  rotation on top, reusing (not duplicating) that foundation.
- Hardware-first stabilization (`CameraEngine` prefers `PREVIEW_STABILIZATION`/`ON`+OIS) is preserved; software
  Horizon Lock adds only roll, independent of the translational warp, so there is no double translation correction.

## 2. Implementation summaries

### Priority 1 — Horizon Lock  ·  docs/HORIZON-LOCK.md
- `domain/HorizonLock.kt` **[implemented+tested]**: exact inscribed-rectangle crop for full 360° counter-roll.
- `domain/StabilizationMode.kt` **[implemented+tested]**: Off / Standard / Horizon Lock; legacy migration keeps
  familiar framing (old `horizonLock=true` → Standard).
- `GyroStabilizer.fullHorizon`, `RenderParams.horizonLock`, `RenderThread.drawCoverClip` dynamic crop
  **[implemented, needs device]**: continuous unclamped gravity roll + angle-driven crop, preview AND recordings.
- `SettingsRepository.stabilizationMode`, Settings selector, persistent TopBar badge **[implemented, needs device]**.
- Verified crop trade-off (pure math): 4:3→16:9 worst **~1.53× at ~60°**; 4:3→9:16 ~1.10×; coverage proven at
  every angle. Max verified correction range: **full 360° in geometry**; on-device range/latency **[needs device]**.

### Priority 2 — Orientation-aware UI  ·  docs/ORIENTATION-UX.md
- Five orientation concepts kept separate (physical / sensor / preview / UI-layout / recording).
- `domain/UiOrientation.kt` **[implemented+tested]**: per-icon angle + shortest-path delta + landscape buckets.
- `LocalIconRotation` + animated `HudIconButton` glyph rotation, provided at the screen root
  **[implemented, needs device]**: individual glyphs rotate (fixed click targets), layout reflows separately,
  no whole-UI rotation, no camera restarts. Rotation sign + full coverage **[needs device]**.

### Priority 3 — AI zoom enhancement  ·  docs/AI-IMAGING.md
- `domain/MultiFrameSR.kt` **[implemented+tested]**: sharpness/base selection, integer+subpixel alignment,
  Gaussian M-estimator anti-ghost robustness, robust merge (√N denoise), and TRUE 2× SR grid reconstruction
  (measured subpixel samples; holes interpolated, never hallucinated). Tests prove SR beats plain upscale.
- `domain/EnhanceMode.kt` **[implemented+tested]**: Off/Auto/Enhanced; zoom/frame/motion gating; bounded budget.
- `photo/PhotoEnhancer.kt`, burst capture (`CameraEngine.captureBurst`), `PhotoCaptureEngine` accumulation,
  `PhotoProcessor.processRegion` refactor **[implemented, needs device]**: bounded ≤1200px working crop, ≤8
  frames, cancellable, off-main-thread, graceful fallback, full-res original preserved with EXIF.
- Honest: classical MFSR (Pixel Super Res Zoom approach), **not** neural hallucination; no model/license/cloud.

## 3. Test & build results (real, measured)
- **Local domain harness:** `bash /tmp/harness/run.sh` → **335 pass / 0 fail** (pure domain + tests; the harness
  compiles domain only). Rebuilt this iteration after a sandbox reset (jdk4py + kotlin-jupyter fat jar + JUnit shim).
- **CI (authoritative for framework/Compose):**
  - P1 `6e59d34` → run 47065192989 **SUCCESS**, **316/316**.
  - P3 `5965989` → run 47068095716 **FAILURE** (PixelRect vs android.graphics.Rect) → fixed `fce447c` →
    run 47068660560 **SUCCESS**, **336/336**.
  - P2 `fc20afb` → run 47070097591 **SUCCESS**, **342/342**.
- Net new tests this iteration: **44** (12 HorizonLock + 6 StabilizationMode + 13 MultiFrameSR + 7 EnhanceMode
  + 6 UiOrientation), 298 → 342. All green.
- Build: debug APK compiles on CI for every landed commit. No local SDK/Gradle/emulator/device in the sandbox;
  Compose/UI is CI-verified, not locally compiled.

## 4. Device verification report (CPH2731) — ALL [needs device]
**No on-device testing has been performed yet.** The following is the planned protocol; results will be appended
here only after measurement. Nothing below is a claimed result.

### Horizon Lock
Record + inspect the SAVED file for: gradual 90/180/270/360° roll, upside-down, walking, running, fast/slow
rotation, stationary, low light, each res/fps, long duration, camera interruption/recovery. Measure horizon
deviation (°), stabilization latency, crop %, frame drops, output resolution, thermal/battery. Compare Standard
vs Horizon Lock; confirm no black corners/squeeze, no double-correction with hardware EIS, badge stays correct.

### Orientation UI
Capture screenshots in portrait / landscape-left / landscape-right / upside-down. Verify icons readable, layout
correct, preview upright, recording orientation correct, no flicker near boundaries, smooth glyph rotation, and
preserved manual/zoom/focus/exposure/recording state with no camera restart (including while recording/burst).
Confirm the rotation sign; correct `UiOrientation.iconRotationDeg` if needed and re-test.

### AI enhancement
Capture original-vs-enhanced at 2/5/10/30×, static vs moving subjects, bright vs low light; inspect at equal
display size for real detail gain vs artifacts/ghosting. Verify the original is preserved with EXIF; measure
burst latency, processing time, peak RAM, thermal/battery; confirm cancellation + graceful fallback; test
JPEG/HEIC/Ultra HDR/RAW gating.

## 5. Performance / memory / thermal — design bounds (NOT measured)
No device numbers are claimed. Design-time bounds enforced in code:
- **Horizon Lock:** one extra multiply per frame in `drawCoverClip` (the crop scale); no extra passes. Crop is
  the only cost (FOV), bounded by `HorizonLock.maxCropScale` (≤2× budget gate). Preview/encoder share the path.
- **Enhancement:** working crop ≤1200px long edge, ≤8 frames; SR output ≤2400px. Luma planes + sum/weight grids
  are bounded by the working crop, independent of burst length; frames recycled promptly; processing off the
  main thread; post-capture so preview/recording are unaffected. Burst adds capture latency + battery/thermal
  cost vs a single frame (to be measured).
- **Orientation:** one `animateFloatAsState` per visible glyph (220 ms); hysteresis prevents thrash; no camera
  restart, no surface recreation.

## 6. Original-vs-enhanced comparisons & orientation screenshots
**Pending device capture** — cannot be produced honestly without the CPH2731. The methodology is in §4 and the
per-feature docs. No synthetic/illustrative images are presented as real results.

## 7. Compatibility / non-regression
- Existing video paths, resolutions, bitrates, audio, and recording reliability are untouched (Horizon Lock is
  opt-in; Standard/Off behave exactly as before; legacy settings migrate without reset).
- Photo single-frame path is unchanged when enhancement is Off (the default); burst only at high zoom with the
  honest gate. Original always preserved; EXIF/formats maintained; HEIC→JPEG fallback still honest.
- No new dependencies; no root/ADB/cloud/paid APIs; on-device only.

## 8. Deliverables index
`docs/ITER25-RESEARCH.md` (research + OEM matrix) · `docs/AUDIT-25.md` (this) · `docs/HORIZON-LOCK.md` ·
`docs/AI-IMAGING.md` · `docs/ORIENTATION-UX.md` · README / CHANGELOG / website updates · PR (link in the
conversation). Architecture/testing docs updated to reference the new domain objects and test counts.
