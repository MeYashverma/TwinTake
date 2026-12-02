# AUDIT-PHOTO-01 — Photo Mode implementation audit (Iteration 22)

Honest engineering audit of the Photo Mode subsystem as committed on `arena/b894fdff-twintake`
(commit `f995d87`, PR #3). Separates **implemented + verified**, **implemented but device-pending**,
and **gated / not yet available**. No capability is claimed without evidence.

## 1. Verification evidence

| Check | Result | Evidence |
|-------|--------|----------|
| Domain unit tests | **230 passed / 0 failed** (28 classes) | CI run `46942925155`, local harness |
| Framework compile vs android-35 | **0 errors, 114 classes** | local `compile_framework.sh` |
| Full debug build (incl. Compose UI) | **success** | CI `Build debug APK + run unit tests` |
| Debug APK artifact | **14,672,949 bytes** | `TwinTake-debug-apk` |
| PR state | **OPEN, MERGEABLE** | PR #3 |

The Compose UI is **not** compile-checkable by the local `/tmp` harness (no androidx jars); CI is the
authoritative check for `ui/`, and it passed.

## 2. What was built

**Domain (pure, Android-free, unit-tested):**
- `PhotoCropGeometry.kt` (126 L) — upright-space dual crop: `zoomedRegion` → `aspectCrop` →
  `uprightRotation`; independent P/L crops of one frame, never nested/upscaled.
- `PhotoFormatSelection.kt` (111 L) — real-cap resolution/format resolution with honest downgrade
  notes; `ultraHdrImplemented` / `rawImplemented` gates (both `false`).
- `PhotoOutputPlan.kt` (56 L) — `_P` / `_L` / `_RAW.dng` / `_orig` naming via the take system.
- `PhotoSettings.kt` (72 L) — persisted photo prefs, separate from video.
- `PhotoMetadata.kt` (48 L) — real metadata model + labels.
- `PhotographicStyle.kt` (+`StyleGrade.applyRgb`/`applyToPixels`) — CPU grade mirroring the GL shader.
- `FileNaming.kt` (+photo/raw/original names).

**Framework (`camera/photo/`, 518 L total):**
- `PhotoCaptureEngine.kt` (141 L) — JPEG `ImageReader` (maxImages 2), serialized + debounced capture,
  off-main process/save, main-thread callback, `HandlerThread`.
- `PhotoProcessor.kt` (133 L) — decode once → EXIF/upright normalize → front mirror → zoom/aspect
  crops → style grade → compress (HEIC via `valueOf` on SDK≥30, else JPEG); recycles in `finally`.
- `PhotoOutputGenerator.kt` (92 L) — temp file → real EXIF write → save; cleanup in `finally`.
- `PhotoMetadataReader.kt` (58 L) — reads real EXIF (`TAG_ISO_SPEED_RATINGS`, exposure, aperture,
  focal, bias, datetime).
- `PhotoConfig.kt` / `PhotoResult.kt` — capture config + result/`CaptureMeta`.

**Data:**
- `PhotoRepository.kt` — `MediaStore.Images` pending-item save/export/delete + `cleanupOrphans`.
- `PhotoSettingsRepository.kt` — DataStore **`twintake_photo`** (separate from `twintake_settings`).

**Camera integration:**
- `CapabilityProbe.kt` — fills `LensCapabilities.photo` (JPEG/RAW/HEIC/JPEG_R sizes, scene modes, flash).
- `CameraEngine.kt` (+149 L) — `enterPhotoMode`/`enterVideoMode` rebuild the PRIMARY session on the
  **same open device**; `capturePhoto` uses `TEMPLATE_STILL_CAPTURE`, `JPEG_ORIENTATION=0`;
  `applyPhotoFlash`; `onOpened` callback; photo-state reset on close. **Video path unchanged.**

**UI:**
- `CameraUiState.kt` — `mode` + `PhotoUiState` + `PhotoReviewPayload`.
- `CameraViewModel.kt` (+236 L) — full PHOTO orchestration; mode switch blocked while
  recording/capturing; photo-aware ticker; `onOpened` reconfig; cleanup in `onCleared`.
- `PhotoControls.kt` — `ModeSelector`, white `PhotoShutter` (84 dp, haptic), quick row,
  `GalleryThumbnail` (BitmapFactory sample-8, no coil dependency).
- `PhotoSettingsDrawer.kt` — real-dims resolution picker, gated format toggles with reasons.
- `ui/photo/PhotoReviewViewModel.kt` + `PhotoReviewScreen.kt` — decode ≤2560 px, real metadata,
  zoom/pan/swipe/compare, delete/share/export.
- Mode-aware `TopBar`, `ManualDrawer` (`manualOverride`), `StylesSheet`; `MainActivity` routing.

**Tests:** 7 new photo test files, **61 new tests** (16 crop, 12 format, 9 output-plan, 9 style-grade,
6 settings, 5 naming, 4 metadata) → 230 total.

## 3. Key correctness decisions

- **One frame, two crops.** Both outputs derive from a single decoded sensor frame held until both
  are generated. Verified by `PhotoCropGeometryTest` (e.g. 4032×3024 → upright 3024×4032 →
  P 2268×4032, L 3024×1701, shared center x=1512; 2× digital P 1134×2016).
- **Upright-space geometry.** `JPEG_ORIENTATION`/EXIF orientation are unreliable across HALs, so the
  processor normalizes to upright from decoded dimensions vs. expected, then crops. Sensor-space
  cropping was explicitly abandoned.
- **Styles affect the saved file.** `StyleGrade.applyToPixels` replicates the preview shader and is
  unit-tested; the original is preserved as `_orig` when styled + keep-original.
- **No fake capabilities.** Resolution tiers map to real advertised sizes; HEIC/Ultra HDR/RAW are
  gated with plain-language reasons; no invented megapixels or metadata.
- **Bounded resources.** `ImageReader` maxImages 2, images always closed, processing off-main,
  serialized requests, temp-file cleanup in `finally`, orphan cleanup at startup.

## 4. Implemented but device-pending **[needs device]**

- Actual still capture on hardware (shutter → two files) and save integrity on interruption.
- Flash precapture state machine (AE mode is set; full precapture sequencing deferred).
- Preview-vs-still zoom parity (GL preview applies a guard inset/overscan; stills are marginally
  wider — documented, needs on-device confirmation).
- Front-lens mirroring and rotation across device orientations.
- Per-lens capability probing results on real phones.

## 5. Gated / not yet available (Phase C)

Probed but disabled with explanations; **never faked**:
- **RAW / DNG** and RAW+JPEG (`rawImplemented=false`).
- **Ultra HDR** JPEG_R (`ultraHdrImplemented=false`).
- **Burst**, **Exposure bracketing**, **Night**, **HDR scene-mode** capture.

## 6. Video non-regression

All photo behavior is additive and guarded by `mode == PHOTO`. The video capture/encode/render path
(`drawCoverClip`, `drawFront` viewport-clip, encoder geometry, audio sync, bitrates) is **unchanged**.
Mode switching rebuilds the session on the already-open device and is blocked during active
recording. CI build + the full existing video test suite pass. On-device video regression confirmation
remains part of the device checklist.

## 7. Remaining work

- **Phase C:** implement + device-verify the gated advanced features (or keep them honestly disabled).
- **Phase D:** on-device regression pass (photo + video), performance/memory measurement, the 24-item
  physical checklist, before/after screenshots.
- **Phase E:** update `ARCHITECTURE.md`, `TESTING.md`, `README.md`, and the website **only with
  device-verified features** (photo mode is CI-verified but not yet device-verified, so the website
  does not yet advertise it).
