# TwinTake Photo Mode — Implementation Plan (Phase A)

_Status: Phase A plan. No code changed yet. Execute Phases B→E in order. Branch
`arena/b894fdff-twintake` (from main `524ce31`). **Keep the PR OPEN. No merge, no release, no branch
deletion without explicit permission.**_

## Guiding rules (from the spec + standing constraints)

- Research first (this Phase A). Reuse existing infra; no duplicate implementations; no new deps.
- Both photo outputs from ONE sensor frame; full-res source retained until both generated; no upscaling.
- Styles affect the saved photo; preserve the original; never overwrite.
- Video pipeline must not regress; never disrupt active recording; GL preview stays responsive.
- Never fake capabilities/metadata/megapixels/FPS; disable unsupported with a reason; no silent downgrade.
- Use the existing design system (dark-first glass HUD, one accent; distinct photo shutter).
- Green CI ≠ acceptance; hardware claims marked **[needs device]**; the device checklist is the gate.
- Domain logic pure + unit-tested locally and on CI; framework code compile-checked vs `android.jar`.

---

## Phase B — Core photo experience

**Goal:** a complete, reliable PHOTO mode: mode switch, one-frame dual-aspect capture, saving, distinct
shutter, photo settings, manual controls, Styles on the final photo, review, gallery shortcut.

### B1. Domain (pure, test-first)
| File | Responsibility | Tests |
|---|---|---|
| `domain/PhotoSettings.kt` | `CaptureMode`, `PhotoAspects`, `PhotoFormat`, `PhotoFlash`, `PhotoResolution`, `PhotoSettings` + defaults | defaults, enum stability, independence from video |
| `domain/PhotoCropGeometry.kt` | normalized→pixel rect (round/clamp), rotated size, downscale-to-tier (never upscale), aspect guarantee | rounding, clamping, 9:16/16:9 exactness, all 4 rotations, no-upscale, tiny/huge sensors |
| `domain/PhotoFormatSelection.kt` | resolve format/resolution vs caps; real dims+MP; disable+reason | JPEG always; HEIC/JPEG_R/RAW gated; MP labels; downgrade notes |
| `domain/PhotoOutputPlan.kt` | P/L/Both plan, naming, take number, format, grade, original-preservation flag | Both/P-only/L-only; naming; original kept when styled |
| `domain/PhotoMetadata.kt` | MP label, shutter/EV formatting, EXIF tag mapping (values from CaptureResult) | formatting; never-invented fields |
| `domain/FileNaming.kt` (extend) | `photoFileName(...ext)` reusing `takeFileBase` | `.jpg/.heic/.dng`, P/L, timestamp, sanitize |
| `domain/PhotographicStyle.kt` (extend) | pure `gradeRgb` mirroring `Shaders.kt` | neutral=identity; known grades; clamping; mono |

### B2. Capabilities + camera session
- `camera/CapabilityProbe.kt`: add `PhotoCapabilities` (jpeg/raw/heic/jpegR sizes, scene modes, dynamic
  range profiles, HW level). Keep existing video probing intact.
- `camera/CameraEngine.kt`: add `enterPhotoMode(readers)`, `enterVideoMode()`, `capturePhoto(...)`,
  bounded `captureBurst(...)`, AE precapture wait. Reconfigure session on the open device; guard with
  `isClosing`/`lock`; never touch the recording path. Mode switch disabled while recording.

### B3. Photo subsystem (framework)
- `photo/PhotoConfig.kt`, `photo/PhotoResult.kt`: resolved per-capture config + result types.
- `photo/PhotoCaptureEngine.kt`: owns JPEG (+RAW) ImageReaders; serialize captures; acquire→copy→close;
  hand off to processor; callbacks for success/error/progress.
- `photo/PhotoProcessor.kt`: decode→EXIF-normalize→crop (reuse `CropGeometry`+`PhotoCropGeometry`)→
  rotate/mirror→downscale→CPU grade→encode; recycle in `finally`; off-main; one bitmap at a time.
- `photo/PhotoOutputGenerator.kt`: save via `PhotoRepository`; build `PhotoReviewPayload`.
- `photo/PhotoMetadataReader.kt`: `ExifInterface` read-back for the viewer.

### B4. Data
- `data/PhotoSettingsRepository.kt`: separate DataStore `twintake_photo`; no cross-reset.
- `data/PhotoRepository.kt`: `MediaStore.Images` pending insert/finalize/delete + orphan cleanup;
  app-private `Pictures/TwinTake/<project>` fallback; export-to-gallery.
- `TwinTakeApp.AppContainer`: wire `photoSettings`, `photos`; clean photo orphans on launch.

### B5. UI (reuse design system)
- `ui/camera/components/ModeSelector.kt`: PHOTO/VIDEO near the bottom; glass; one accent; disabled while
  recording/processing.
- `ui/camera/components/PhotoShutter.kt`: white ring+disc; haptics; capture animation; debounce.
- `ui/camera/components/PhotoControls.kt`: aspect chips Both/9:16/16:9; timer; flash; gallery thumbnail.
- `ui/camera/components/PhotoSettingsDrawer.kt`: resolution/format/RAW/grid; real dims+MP; reasons.
- Reuse `TopBar`, `ZoomBar`, `ManualDrawer`, `StylesSheet`, `Overlays`, `Countdown`.
- `ui/camera/CameraUiState.kt` + `CameraViewModel.kt`: `mode`, photo sub-state, `onShutter` branch,
  photo orchestration, mode switch, photo settings, photo review routing; volume-key shutter if practical.
- `MainActivity.kt`: add `Screen.PhotoReview`; route photo review payload.
- `ui/photo/PhotoReviewScreen.kt` + `PhotoReviewViewModel.kt`: fullscreen; pinch/double-tap zoom + pan;
  swipe P↔L grouped as one take; side-by-side compare (no stretch); real metadata; delete/share/export/
  favorite-if-practical; recent-capture thumbnail → viewer.

### B6. Persistence + settings screen
- Restore `lastMode` on launch; photo prefs independent; add a Photo section to `SettingsScreen` only if
  it fits without regressing the video settings (else keep photo settings in the camera drawer).

**Phase B acceptance:** PHOTO/VIDEO switch is instant (no device reopen); one shutter produces both
enabled outputs from one frame; files saved with correct naming/orientation; Styles visible in the saved
photo; review shows the grouped take with real metadata; video recording is unchanged. All new domain
tests pass locally + CI; framework compiles on CI. Hardware behaviors **[needs device]**.

---

## Phase C — Advanced (feasibility-gated, honest)

Only implement what the device genuinely supports; disable the rest with a reason.

| Feature | Gate | Notes |
|---|---|---|
| HEIC output | `HEIC` stream advertised | encode via `Bitmap.compress(HEIC)`/reader; else disabled |
| Ultra HDR | API 34 + `JPEG_R` stream | crop/transform gain map (`Bitmap.getGainmap`) + re-attach; if not preservable, disable with reason; never SDR-labeled-as-HDR |
| RAW / RAW+JPEG | `RAW` cap | real `DngCreator` DNG from matching `TotalCaptureResult`; RAW is full frame, JPEGs are crops |
| Burst | always (bounded) | `captureBurst`, bounded queue, timestamps; **no FPS claims** |
| Exposure bracketing | `aeCompRange` | ±EV via AE steps; labeled **bracketing, not HDR merge** |
| Night | exposure range / NR scene mode | real long exposure + `CONTROL_SCENE_MODE` NR; or engineered single-frame; never fake brightness |
| Focus peaking | efficient only | GL edge overlay; optional, preview-only |

Each Phase C feature ships with: capability gate + reason, domain tests where pure, and a device-checklist
row. If a feature cannot be made reliable, it is **documented as not implemented** rather than faked.

---

## Phase D — Polish, regression, build, CI

1. **Video regression sweep:** record P/L single-lens + Front/Back, 4K + 1080p60, audio sync, manual,
   AF/MF, guide map, zoom lock, stabilization, horizon, Styles, PiP, projects, review/trim/export. Confirm
   no change to `gl/`/`record/` behavior. **[needs device]** for capture quality.
2. **Photo polish:** responsive portrait + landscape UI (no overlap/clipping/stretch); capture animation;
   saving indicator; error banners; empty states; accessibility (≥48dp targets, labels, tabular nums,
   reduced-motion).
3. **Performance/memory:** measure capture latency, peak memory, processing time, burst throughput on
   device **[needs device]**; record real numbers in `AUDIT-PHOTO-01.md` (no invented metrics).
4. **Build + CI:** `./gradlew` compile + unit tests on CI (Build & Test workflow). Fix via check-run
   annotations (`/tmp/harness/ci_errors.sh`). Keep all 169 existing tests green + new photo tests.
5. **Local checks:** domain tests via `/tmp/harness/run_domain_tests.sh`; framework syntax/compile via
   `compile_framework.sh` against `android-35.jar`.

---

## Phase E — Documentation (only verified features)

- `docs/PHOTO-MODE.md` NEW — user-facing feature doc: modes, dual-aspect, controls, formats, manual,
  Styles, review, limitations, preview-vs-JPEG differences. Only verified features.
- `docs/PHOTO-ARCHITECTURE.md` — refine this proposal to match what shipped.
- `docs/AUDIT-PHOTO-01.md` NEW — audit: what was built, real measurements, test results, CI run IDs,
  device-checklist status, limitations, remaining work, commit hash + PR number.
- Update `docs/ARCHITECTURE.md`, `docs/TESTING.md`, `README.md`, and `website/` to advertise **only real,
  verified** photo functionality (website screenshot renders must be faithful, disclosed).
- Update `.claude/napkin.md` with durable photo-subsystem lessons.

---

## Test plan

### Domain unit tests (local + CI, additive to the 169)
- `PhotoCropGeometryTest`: pixel-rect rounding/clamp; exact 9:16/16:9 after rotation; all 4 quarter-turns;
  front mirror parity; downscale-only (never upscale); 1px floor; odd sensor sizes; zoom/pan crop chain.
- `PhotoFormatSelectionTest`: JPEG always; HEIC/JPEG_R/RAW gated; real dims+MP; disable reasons; no fake MP.
- `PhotoOutputPlanTest`: Both/P-only/L-only; naming via `FileNaming`; take number shared; original kept
  when styled; neutral style → single output.
- `PhotoSettingsTest`: defaults; enum stability; independence from video settings; lastMode restore.
- `PhotoMetadataTest`: MP/shutter/EV formatting; EXIF mapping uses provided values (never invented).
- `FileNamingTest` (extend): photo extensions, P/L, timestamp, sanitize.
- `PhotographicStyleTest` (extend): `gradeRgb` neutral=identity; known grades; clamp; mono; parity with
  the shader constants.

### Instrumentation (where possible on CI emulator / device)
- Capture produces two files with expected aspects/orientation; EXIF orientation=1; metadata present.
- Mode switch does not reopen the device (log assertion); recording unaffected by photo mode presence.
- ImageReader images always closed (no buffer starvation under repeated captures).

### 24-item physical device checklist (acceptance gate) **[needs device]**
1. PHOTO/VIDEO selector switches instantly; no black frame / device reopen.
2. Video recording still works after switching modes (P/L single-lens).
3. Front/Back video still works after photo mode added.
4. 4K video still records (TwinTakeRec logs) — no regression.
5. 1080p60 video still records — no regression.
6. One photo shutter → both P and L files exist.
7. P file is upright 9:16; L file is upright 16:9 (no stretch, circles round).
8. Both files derive from the same frame (identical scene/moment).
9. P-only and L-only modes each produce exactly one file.
10. Back camera orientation correct in all 4 device rotations.
11. Front camera orientation + mirroring correct in all 4 rotations.
12. Zoom in preview matches zoom in saved photo (1x, 2x, 5x, 10x, high digital).
13. Flash off/on/auto behaves correctly (precapture) on a flash-capable lens.
14. Timer 3/5/10s counts down and is cancellable; capture fires at 0.
15. Manual ISO/shutter/EV/WB/focus affect the saved photo; ranges are real.
16. Selected Style visibly matches the preview in the saved JPEG; original preserved.
17. Resolution picker shows real dims+MP; selected size honored (no upscale).
18. HEIC/Ultra HDR/RAW appear only when supported; disabled with reason otherwise.
19. RAW+JPEG (if supported) writes a real DNG + JPEGs from the same sequence.
20. Review: pinch/double-tap zoom + pan; swipe P↔L grouped as one take; side-by-side no stretch.
21. Review metadata is real (res/MP/size/ISO/shutter/aperture/focal/EV/timestamp).
22. Delete/share/export work; gallery thumbnail opens the viewer; files in gallery are complete.
23. Interrupted capture (background/kill) leaves no corrupt/incomplete file (pending cleanup).
24. GL preview stays responsive during photo processing; no leak after many captures; settings persist
    across restart and never cross-reset video prefs.

---

## Risk register

| Risk | Mitigation |
|---|---|
| Orientation wrong on some HAL | EXIF→sensor normalize + proven crop math + own rotation; device checklist rows 10–11 |
| Styles mismatch preview | exact shader math in `gradeRgb`; document gamma/ISP differences; row 16 |
| Gain-map crop corrupts Ultra HDR | gate to Phase C; disable if not preservable; never fake HDR |
| Memory spike / OOM on burst | one bitmap at a time; close Images promptly; bounded queue; recycle in finally |
| Session reconfigure regresses video | video session unchanged; mode switch disabled while recording; regression sweep |
| Zoom parity at high digital zoom | reuse preview crop chain (glScale + pan); row 12 |
| No device in sandbox | mark [needs device]; CI compile/test authority; user phone acceptance |
| Compose can't compile locally | keep UI thin; logic in domain; CI compiles UI; read errors via annotations |

## Definition of done

Not "the shutter produces a JPEG". Done = a complete photo experience: instant mode switch with no video
regression; one-frame dual-aspect capture with correct orientation/zoom/Styles; real capability-gated
formats; manual controls; a real photo reviewer with real metadata; durable separate persistence; bounded
memory; all domain tests green on CI; framework compiles on CI; docs + website advertise only verified
features; the 24-item device checklist passes on the user's phone; an honest audit with real measurements,
limitations, remaining work, commit hash, and an **open** PR.

## Workflow / git

- All work on `arena/b894fdff-twintake`. Commit incrementally; push only to this branch.
- Open a **new** PR (PR #2 is already merged) describing Photo Mode; **keep it open**.
- No merge, no release tag, no branch deletion without explicit permission.
- CI: Build & Test on every push; read failures via check-run annotations. Two runs per SHA is normal.
