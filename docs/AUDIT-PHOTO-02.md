# Iteration 23 — Advanced Camera Compatibility, Dynamic Zoom Guide & Lifecycle Fixes

Target device: **OPPO K13 Turbo Pro 5G (CPH2731), Android 16 / ColorOS 16**.
Branch `arena/b894fdff-twintake`, PR **#3** (open). Research: [`ITER23-RESEARCH.md`](ITER23-RESEARCH.md).

> **Honesty rule:** a green Gradle build is *not* device verification. Every hardware-dependent claim
> below is marked **[needs device]** until confirmed on the OPPO with logcat + ExifTool/MediaInfo.
> Nothing is faked: no JPEG→DNG, no JPEG renamed to `.heic`, no filename-only "Ultra HDR", no fake
> centered 1/zoom guide rectangle, no fake zoom animation.

---

## P0 — RAW / HEIC / Ultra HDR (highest priority)

### Root causes found
1. **HEIC could never work.** The old code called `Bitmap.CompressFormat.valueOf("HEIC")`. `HEIC` is
   **not** a `Bitmap.CompressFormat` (only JPEG/PNG/WEBP/WEBP_LOSSY/WEBP_LOSSLESS exist), so the call
   threw and the code silently fell back to JPEG bytes labeled `.heic`. Android's supported-formats
   doc confirms HEIF encode is via **MediaCodec / `HeifWriter`**, never `Bitmap.compress`.
2. **RAW and Ultra HDR were stubbed off** (`rawEnabled = false`, no `JPEG_R` stream, no gain-map
   handling) even on capable hardware, and a single `supportsAdvanced` gate disabled *all* formats
   together — a RAW failure disabled HEIC/Ultra HDR too.
3. **No per-camera, per-format probe.** Capability detection only checked a coarse SDK/level gate, so
   the UI could not give an accurate, independent status per format.

### Implementation
- **Independent capability model** (`domain/PhotoFormatSelection.kt`, rewritten): `PhotoCapabilities`
  now carries `heicSizes`, `jpegRSizes`, `rawSizes`, `heicSoftwareEncodable`, and
  `heicAvailable`/`heicIsSoftware`/`supportsUltraHdr`/`supportsHeic`. `resolve(...)` and
  `disabledOptions(...)` evaluate **each format independently**; `formatOptions()` produces accurate
  labels + reasons (e.g. **"HEIF (software)"** when there is no native HEIC stream but a real HEVC
  encoder). A RAW failure never disables HEIC or Ultra HDR.
- **RAW/DNG** (`photo/PhotoCaptureEngine.kt`, rewritten): when `REQUEST_AVAILABLE_CAPABILITIES_RAW`
  and an advertised `RAW_SENSOR` size exist, a real RAW stream is configured at that size. The
  capture pairs the `Image` and the `TotalCaptureResult` (either may arrive first) via
  `CompletableDeferred`, then writes a genuine DNG with `DngCreator(characteristics, result)` to
  `cacheDir/photo/raw_*.dng`. **RAW+JPEG come from the same capture sequence.** Never JPEG→DNG.
  `PhotoConfig.rawSize` carries the advertised RAW size; the VM sets `rawEnabled`/`rawSize` from the
  selected lens's caps and passes `engine.currentCharacteristics()` + `photoEngine.rawSurface`.
- **HEIC/HEIF** (`photo/HeifEncoder.kt` new + `PhotoProcessor.kt` rewritten): native HEIC is used when
  `getOutputSizes(HEIC)` is non-empty; otherwise a **real software HEIF** is encoded via reflective
  `androidx.heifwriter.HeifWriter` (`INPUT_MODE_BITMAP`, quality, `start/addBitmap/stop/close`). If
  neither is available, the file is honestly saved as **JPEG with a `.jpg` extension and JPEG MIME**
  (`renameForFormat`) — never a renamed JPEG. `ProcessedPhoto.format` records the *actual* format and
  `PhotoOutputGenerator` derives the MediaStore MIME from it.
- **Ultra HDR** (`PhotoCaptureEngine` + `PhotoProcessor`): when `JPEG_R` sizes + a dynamic-range
  profile exist (API 34+), the capture uses a `JPEG_R` stream. Crop/grade preserve the **gain map**:
  `Bitmap.createBitmap` transforms carry the gain map automatically; the grade step copies ARGB_8888
  and **re-attaches `getGainmap()`** so Styles do not destroy it. Final encode uses
  `Bitmap.compress(JPEG, …)` on API 34+ which writes the Ultra HDR container. `Bitmap.hasGainMap()`
  is the validity check. No silent downgrade to plain JPEG while displaying "Ultra HDR".
- **Per-camera probe** (`camera/CapabilityProbe.kt`): `probePhoto` reads RAW/JPEG/HEIC/JPEG_R sizes,
  dynamic-range profiles, manual-sensor/exposure/ISO/AF/flash/focus per lens. `heifEncoderPresent`
  lazily checks `MediaCodecList` for a real `image/vnd.android.heic` / `video/hevc` encoder.
- **Mandatory diagnostic** (`domain/CameraDiagnostic.kt` + `CapabilityProbe.probeDiagnostics` /
  `saveDiagnostic`): per camera — ID, logical/physical, facing, hardware level, sensor dims, RAW
  support+sizes, JPEG/HEIC sizes, JPEG_R/Ultra HDR, DR profiles, manual sensor, exposure/ISO range, AF
  modes, min focus distance, flash, max resolution, zoom range. Saved to
  `getExternalFilesDir(null)/camera-diagnostic.txt` at startup **and** shown in a developer-only
  **Settings → Developer → Camera diagnostics** screen (`ui/settings/CameraDiagnosticsScreen.kt`).
  Never in the normal camera UI.

### Status
- Capability detection, format selection, RAW/HEIC/Ultra HDR code paths: **implemented, compile-green**.
- Actual DNG sensor data, valid HEIF container, real Ultra HDR gain map on the OPPO: **[needs device]**.
- OPPO rear is a 50MP wide + 2MP mono (no ultrawide/telephoto); front 16MP fixed-focus. The HEVC
  encoder makes **software HEIF feasible**; native HEIC/RAW/JPEG_R depend on the ColorOS HAL exposing
  the streams — the diagnostic reports exactly what is available. **[needs device]**

---

## P1 — Dynamic zoom guide map (Samsung-100x inspired)

### Root cause
The old guide only appeared past **15×** and was a static centered rectangle; it did not animate from
low zoom, had no minimum size at extreme zoom, and the window-drag gesture fought the crop-pan gesture.

### Implementation
- **Engages at 2×** with hysteresis (`ZoomModel.GUIDE_THRESHOLD = 2f`, `GUIDE_RELEASE = 1.7f`,
  `guideActive(total, wasActive)`), so it animates continuously from low→medium→high→extreme zoom.
- **Geometry is the real sampler chain** (`domain/GuideMap.kt`): `effectiveCrop` derives the rectangle
  from sensor crop + hardware/digital zoom + GL scale + EIS warp + rotation + front mirror, so it
  represents the **actual final framing** (WYSIWYG). No fake centered 1/zoom box, no gyro position.
- **GL rebuild** (`gl/RenderThread.drawGuideMap`): wide overview + animated crop rectangle with rounded
  corners, a minimum visible size at 100× (without falsifying geometry), crosshair/center indicator,
  and a live zoom readout. Translucent background, no black corners/wedges.
- **Gestures** (`CameraScreen.GuideMapWindow`): **drag inside the map pans the real crop** toward the
  finger (`CameraViewModel.dragGuidePan`, clamped to pan room); **tap recenters**; **double-tap resets**;
  the **hand handle moves the window**; expand/collapse icon enlarges. Window-move and crop-pan no
  longer fight. Live zoom label (bottom-center) stays legible at 100×.

### Status
Geometry + animation state are unit-tested (`GuideMapDynamicTest`); GL rendering and on-device
smoothness/accuracy: **[needs device]**.

---

## P2 — Front/back camera state leakage

### Root cause
PHOTO and VIDEO shared `facingFront`/`lensMode`, so Video Front/Back leaked the front camera into
Photo. There was no separate photo-camera state.

### Implementation
- **Separate explicit state** (`domain/CameraSelection.kt`): `targetFor(mode, photoFacingFront,
  videoLensMode, videoFacingFront)` and `reopenNeeded(...)`. `PhotoSettings.photoFacingFront` is
  persisted (`photo_facing_front`). `CameraUiState.activeFacingFront` / `activeFrontBack` are derived
  from the **mode + mode-specific facing**.
- `CameraViewModel.openCamera`/`flipCamera`/`setMode` are mode-aware: PHOTO toggles/persists its own
  facing; VIDEO keeps its own. `CameraScreen` (PreviewStage, GuideMapWindow, TopBar) uses the active
  props, so PHOTO never renders the video F/B dual layout. Tap-focus uses the active facing.

### Status
Mode-state separation + transitions are unit-tested (`CameraSelectionTest`, `CameraUiStateTest`);
on-device camera reopen on the OPPO: **[needs device]**.

---

## P3 — Zoom jitter (Photo AND Video)

### Root cause
Zoom pushed a Camera2 crop update on **every pointer event**, and the render zoom snapped, causing
repeating-request churn and visible jitter.

### Implementation
- **Three separated zoom planes:** UI zoom (immediate), **render zoom** (`domain/ZoomInterp.step`,
  exponential smoothing, dt-based), **hardware zoom** (`HardwareZoomThrottle`, 33 ms coalescing,
  latest-wins `zoomPending` in `CameraEngine.setHardwareZoom`). Presets animate through `ZoomInterp`
  without snapping through intermediates. Lens thresholds keep the 2×/1.7× hysteresis.
- The ticker computes `dt` from real elapsed ms, steps `ZoomInterp`, and only pushes a hardware crop
  when `HardwareZoomThrottle.shouldPush` allows — not one per pointer event.

### Status
Interpolation/throttle math is unit-tested (`ZoomInterpTest`); **frame-timing and camera-request-rate
measurement on the OPPO (4K / 1080p60 / Photo / guide / Front-Back) is still owed** — `RenderThread.
frameStats` instrumentation. **[needs device]** — smoothness is *not* claimed without measurement.

---

## P4 — Photo PIP re-enable bug

### Root cause
`showExpand = pip` made the mini's expand icon appear **only** in PIP, so switching to Split was a
one-way trap: there was no control to get back to PIP without restarting.

### Implementation
- **Reversible toggle** (`PreviewLayout.toggled()`, used by `CameraViewModel.toggleLayout`) exposed as
  a **PIP button in the Photo controls row** (`PhotoControls.kt`), independent of the current layout,
  so enable→disable→enable works indefinitely in PHOTO mode. Toggling layout does **not** change camera
  selection, zoom, or settings, and does not reopen the camera.

### Status
Reversibility + selection-preservation are unit-tested (`CameraUiStateTest`); surface lifecycle on
rotation/review/background on the OPPO: **[needs device]**.

---

## P5 — No regressions

Video (4K, 1080p60, audio+sync, Front/Back, manual, AF/MF, zoom, guide, stabilization, horizon, review,
export) and Photo (full-res, dual-aspect, P/L, review, manual, flash, timer, Styles, projects, export,
camera switching) are preserved: the single-pass `drawCoverClip` + `drawFront` viewport-clip path,
encoder geometry/bitrates, and the one-frame-two-aspects photo pipeline are unchanged. The 15×
`PIP_TRACKER_THRESHOLD` used by `EisMath` is kept. Full on-device regression: **[needs device]**.

---

## P6 — Testing

- **Domain harness: 260 tests / 0 failures (32 classes)** locally (Kotlin 2.3.10-RC syntax check vs
  android-35 stub jar). New: `ZoomInterpTest`, `CameraSelectionTest`, `CameraDiagnosticTest`,
  `GuideMapDynamicTest`, expanded `PhotoFormatSelectionTest`.
- **UI-state tests** (`CameraUiStateTest`, 7) run on CI (`testDebugUnitTest`) — mode-state separation,
  front/back transitions, PIP reversibility, selection preservation. **Total: 267 unit tests.**
- **Framework compile harness: 0 errors / 127 classes** (domain+camera+gl+record+photo+data).
- UI/androidx code is **CI-authoritative** (not compile-checkable locally); UI↔VM names kept in sync.
- **Physical-device verification on the OPPO is pending** for all 14 listed items (real DNG data,
  valid HEIF container, actual Ultra HDR gain map, guide accuracy, zoom smoothness at 4K/60, mode
  transitions, PIP lifecycle). Use logcat (`TwinTakeRec`, `ENC geom`) + ExifTool/MediaInfo.

## Build / test results

| Check | Result |
|---|---|
| Domain unit tests (local) | **260 / 0** (32 classes) |
| UI-state unit tests (CI) | 7 (total **267**) |
| Framework compile (local, android-35) | **0 errors / 127 classes** |
| CI build + `testDebugUnitTest` (run 46955094111) | **SUCCESS — 267 passed / 0 failed**, APK 14,729,620 B |
| On-device (OPPO CPH2731) | **[needs device]** |

CI caught two real issues the local stub jar masked, both fixed: the `@hide`
`REQUEST_AVAILABLE_DYNAMIC_RANGE_PROFILES_MAP` key (now resolved by name via reflection) and a test
class-name typo (`PhotoUi` → `PhotoUiState`). PR **#3** remains **OPEN / MERGEABLE**.

## Remaining limitations
- Native HEIC / RAW / JPEG_R availability is HAL-dependent; the diagnostic reports exactly what the
  ColorOS camera exposes. Software HEIF needs a real HEVC encoder (not an emulator).
- Zoom frame-timing/request-rate measurement (P3) is not yet instrumented on-device.
- Burst / Bracketing / Night remain gated (out of scope for Iter-23).
- The OPPO has no optical zoom (digital ≤10×); 30×/100× presets are capability-labeled honestly.
