# Iteration 23 — Research & Root-Cause Analysis

Advanced camera compatibility, dynamic zoom viewfinder, and camera-lifecycle fixes.
Target device: **OPPO K13 Turbo Pro 5G (CPH2731)**, Android 16 / ColorOS 16, Snapdragon 8s Gen 4.

Research-first: the actual implementation was inspected before any change. This file records the
root causes and the fix plan; `AUDIT-PHOTO-02.md` records what was implemented and verified.

## Target-device hardware reality (drives every decision)

From OPPO's spec page + GSMArena/ChooseYourMobile:
- Rear: **50 MP wide** (OmniVision OV50D40, 1/2.88", f/1.8, PDAF, 2-axis OIS) **+ 2 MP monochrome**
  (OV02B1B, fixed focus). **No ultra-wide, no telephoto. "Optical Zoom: No." Digital zoom ≤ 10×.**
- Front: 16 MP (Sony IMX480, fixed focus).
- SoC: Snapdragon 8s Gen 4 (SM8735), Adreno 825 — has a hardware **HEVC encoder** (records 4K60).
- Shipped ColorOS 15 / Android 15; user updated to Android 16 / ColorOS 16.

Consequences:
- **Zoom is digital-only on the rear** (single wide lens). Keeping the sensor feed wide and cropping
  in GL for the zoom guide therefore costs **no optical quality** on this device — the genuine wide
  overview is feasible without a second stream.
- **Software HEIF is feasible** (HEVC encoder present). Native camera HEIC output is unlikely to be
  advertised by ColorOS; the genuine path is `HeifWriter`/MediaCodec from the captured frame.
- **RAW** may be exposed on the 50 MP rear (stock PRO mode saves RAW); the 2 MP mono and front likely
  not. Must be probed per camera, never assumed.
- **Ultra HDR (JPEG_R)** may not be exposed through public Camera2 on ColorOS (vendor pipeline). Must
  be probed; if absent, document the exact limitation rather than fabricate a gain map.

## P0 — RAW / HEIC / Ultra HDR greyed out

Root causes found in code:
1. **Hardcoded "not implemented" gates.** `PhotoFormatSelection.resolve(..., ultraHdrImplemented=false,
   rawImplemented=false)` and `disabledOptions(...)` force RAW and Ultra HDR off regardless of hardware.
2. **HEIC gate is camera-native-only.** `PhotoCapabilities.supportsHeic = heicSizes.isNotEmpty()` reads
   `StreamConfigurationMap.getOutputSizes(ImageFormat.HEIC)`, which ColorOS does not advertise. So HEIC
   is disabled even though a genuine software HEIF encoder exists.
3. **HEIC encoding never actually worked.** `PhotoProcessor.encode` uses
   `Bitmap.CompressFormat.valueOf("HEIC")` — **there is no HEIC constant in `Bitmap.CompressFormat`**
   (Android docs: HEIF is "via MediaCodec or HeifWriter; not in Bitmap.compress"). `valueOf` throws →
   `runCatching` falls back to JPEG. So even if HEIC were enabled it silently produced JPEG.
4. The three formats were not evaluated fully independently (shared resolver path / notes).

Fix plan:
- **Capability diagnostic (mandatory):** probe every camera (id, logical/physical, facing, hardware
  level, sensor dims, RAW/HEIC/JPEG/JPEG_R sizes, dynamic-range profiles, manual sensor, exposure/ISO
  ranges, AF modes, min focus distance, flash, max resolution). Save a developer-readable report and
  expose a debug screen. Never surface this in the normal camera UI.
- **HEIC:** distinguish **native camera HEIC** (advertised sizes) from **software HEIF** (HEVC encoder
  present). Implement software HEIF with `androidx.heifwriter.HeifWriter` (`INPUT_MODE_BITMAP`,
  `start()/addBitmap()/stop()/close()`), full-resolution, correct `.heic` + `image/heic` MIME, EXIF.
- **RAW/DNG:** when `REQUEST_AVAILABLE_CAPABILITIES_RAW` + `RAW_SENSOR` sizes exist, add a RAW
  `ImageReader` at the sensor's RAW size, capture JPEG+RAW in the same sequence, and write a genuine
  DNG with `DngCreator(characteristics, totalCaptureResult).writeImage(...)`. Wait for BOTH the image
  and the result. Never convert JPEG→DNG.
- **Ultra HDR:** on API 34+, decode a native `JPEG_R` frame to a Bitmap (gain map attached), crop with
  `Bitmap.createBitmap` (the platform crops the gain map too) and re-encode with `Bitmap.compress(JPEG)`
  (writes the gain map back). Only enabled when the camera advertises `JPEG_R`. If absent, disabled
  with the exact reason. Never silently drop the gain map; never fabricate HDR from an SDR frame.
- **Independent gates:** each format resolves and reports its own status/reason.

## P1 — Zoom guide not useful / not dynamic

Root causes:
- The guide only appears at **zoom ≥ 15×** (`ZoomModel.PIP_TRACKER_THRESHOLD`). Below that there is no
  guide, so it never communicates framing as zoom increases from low→high.
- The genuine wide overview only exists in the tracker zone (hardware pinned at min). Below 15× the
  texture is hardware-zoomed, so no wide scene is available.
- Interaction is tap-to-recenter only; no drag-to-pan, no zoom readout on the map.

Fix plan (no second stream needed on this digital-only device):
- Lower the guide activation threshold (≈2×) with **hysteresis** so it engages early and never flickers
  at the boundary; extend the "hardware-at-min + digital GL zoom" zone to that threshold so the wide
  overview is genuine across the guide range. (On optical-zoom devices, optical is used below the
  threshold; documented trade-off.)
- Keep the rectangle derived from the **real sampler chain** (`GuideMap.effectiveCrop`) — never a fake
  centered 1/zoom box, never gyro-fabricated.
- Add **drag-to-pan** inside the map, a live **zoom readout**, smooth per-frame interpolation, a minimum
  visible size that preserves aspect (already present) and clean rounded visuals.

## P2 — Front/Back camera leaks into Photo mode

Root cause: `CameraViewModel.setMode(PHOTO)` calls `reconfigurePhotoSession()` →
`CameraEngine.enterPhotoMode()` → `reconfigureBackLocked()`, which **reuses the currently open
`backDevice`**. In Video Front/Back the open device set and GL routing are the concurrent pair; photo
inherits that stale device/routing and `facingFront`/`lensMode` are never re-selected for photo. There
is **no separate photo-camera selection state**.

Fix plan:
- Add explicit, persisted **photo camera facing** (`PhotoSettings.photoFacingFront`), independent of
  video `facingFront`/`lensMode`.
- On mode switch, re-select the correct camera: entering PHOTO always uses a single lens at the photo
  facing; entering VIDEO restores the video lens mode + facing. Reopen the device when the device set
  changes (Front/Back ↔ single, or facing change); otherwise just reconfigure the session. No hardcoded
  camera IDs — selection is by `LENS_FACING` from the probe.
- `flipCamera` updates the photo facing in PHOTO mode and the video facing in VIDEO mode.

## P3 — Zoom jitter

Root causes:
- `CameraEngine.setHardwareZoom` has **no coalescing** (unlike `setManual`). The 60 Hz ticker calls it
  whenever the hardware split changes > 0.005, so a drag floods `setRepeatingRequest` at ~60 Hz —
  the primary jitter source the task calls out.
- Smoothing uses a fixed `0.25` factor per tick with a non-frame-synced `delay(16)`, so interpolation
  speed varies with loop timing.
- The tracker boundary (15×) flips hardware between `hwMax` and `hwMin` with no hysteresis → a framing
  jump / repeated switching near the threshold.

Fix plan:
- Coalesce + throttle hardware-zoom updates (latest-value-wins, min interval ≈ 30 Hz, epsilon gate),
  preserving the last valid crop region. Separate **UI target** (instant), **render zoom** (smooth GL
  interpolation, dt-aware), and **hardware zoom** (coalesced Camera2 updates).
- Add hysteresis to the guide/tracker threshold. Keep total zoom continuous so framing never snaps.

## P4 — Photo PIP cannot be re-enabled

Root cause: in PHOTO mode the only layout control is the mini's expand icon, rendered **only when
`pip` is true** (`showExpand = pip`). `PhotoBottomControls` has **no layout toggle** (video
`BottomControls` does). So PIP→Split works, but Split→PIP has no control in photo mode — PIP "doesn't
return" until restart resets `layout` to its PIP default. The surface lifecycle itself is idempotent
and sound; the bug is a missing reversible affordance.

Fix plan:
- Add a reversible **PIP/Split toggle** to `PhotoBottomControls` (and keep the mini expand icon), so the
  layout can be toggled indefinitely in both modes. Verify surface re-attachment stays valid across
  toggle, rotation, review return, mode switch, and background/foreground.

## P5/P6/P7 — Regression, testing, delivery

- All changes are additive/guarded; the video capture/encode/render path is untouched.
- Domain unit tests for: capability/format selection (independent RAW/HEIC/Ultra HDR), zoom
  interpolation/mapping, guide geometry, camera-mode state separation, PIP toggle state.
- Physical-device verification on the OPPO is required for RAW/HEIC/Ultra HDR validity, zoom
  smoothness/accuracy, front/back + mode switching, PIP toggling, and 4K/1080p60 regression. CI green
  is necessary but not sufficient.
- Separate reviewable commits; keep PR #3 open; no merge/release/branch deletion.
