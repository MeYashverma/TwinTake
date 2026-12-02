# TwinTake Photo Mode — Research Report (Phase A)

_Status: Phase A research. No code has been changed. This report grounds the architecture
(`PHOTO-ARCHITECTURE.md`) and the implementation plan (`PHOTO-PLAN.md`)._

## 1. Goal

Turn TwinTake from a dual-file **video** camera into a complete **photo + video** camera without
regressing the video pipeline. The signature photo feature is **one shutter → one full-resolution
sensor frame → two independent crops**: an upright **9:16 portrait** and an upright **16:9 landscape**,
both derived from the *same* captured frame (never two sequential captures, never a crop of the first
output, never an upscaled preview).

Everything below is written against the real code in this repo (read in full during Phase A) and
against the Android Camera2 / media APIs. Hardware-only claims are marked **[needs device]** because
this sandbox has no Android device, no Android SDK, and no local Gradle build — CI is the compile/test
authority and the user's phone is the acceptance authority.

## 2. What the existing app already gives us (reuse inventory)

| Concern | Existing asset | Reuse decision |
|---|---|---|
| Sensor→9:16 / 16:9 crop rects | `domain/CropGeometry.kt` (`portraitCrop`, `landscapeCrop`, `outputRotation`, `coverToAspect`, `Rect.scaledAboutCenter/shifted/inset`) | **Reuse directly.** Both crops are already independent crops of the sensor, centered, rotation-aware. |
| Zoom hardware/digital split | `domain/ZoomModel.kt` (`split`, `glCropScale`) | **Reuse** so the still's total zoom matches the preview. |
| Intentional crop pan | `domain/GuideMap.kt` (`clampPan`) | **Reuse** for high-zoom framing parity. |
| Orientation | `domain/Orientation.kt`, `CropGeometry.outputRotation` | **Reuse** for upright rotation + front mirroring. |
| Manual controls | `domain/ManualControls.kt` (`ManualState`, `ManualMapping`, `FocusMapping`) | **Reuse** the mappings; persist a separate photo copy. |
| White balance | `domain/WhiteBalance.kt` (temp/tint → RGGB gains) | **Reuse** unchanged. |
| Styles grade | `domain/PhotographicStyle.kt` (`StyleGrade`, `resolve`) + GL math in `gl/Shaders.kt` | **Reuse the model**; replicate the exact shader math on CPU for the saved JPEG. |
| Filenames | `domain/FileNaming.kt` (`takeFileBase`, `sanitizeProject`, `timestamp`) | **Extend** with a photo extension (`.jpg`/`.heic`/`.dng`). |
| Take numbering | `data/ProjectRepository.nextTakeNumber` | **Reuse** — one number shared by the P+L pair. |
| MediaStore pending items | `data/TakeRepository.kt` (insert `IS_PENDING`, finalize/delete, orphan cleanup) | **Mirror** for `MediaStore.Images` (new `PhotoRepository`). |
| Settings persistence | `data/SettingsRepository.kt` (DataStore) | **Add a separate** `PhotoSettingsRepository` (own DataStore file) so photo prefs never cross-reset video prefs. |
| Capability probe | `camera/CapabilityProbe.kt` | **Extend** to read JPEG/RAW/HEIC/JPEG_R sizes, scene modes, dynamic-range profiles, HW level. |
| Camera session | `camera/CameraEngine.kt` | **Extend** with a photo-session path (add ImageReader outputs, issue `capture()`), reusing the open device. |
| GL preview | `gl/RenderThread.kt`, `RenderParams` | **Reuse unchanged** as the viewfinder in both modes. |
| HUD / design system | `ui/components/{LiquidGlass,Hud,ArcZoomSlider,DialSlider}`, `ui/camera/components/*`, `ui/theme/*` | **Reuse**; add a distinct photo shutter + photo controls. |
| Review pattern | `ui/review/ReviewScreen.kt` (side-by-side P/L panes) | **Mirror** for a photo viewer (grouped P↔L take). |

**Conclusion:** the photo subsystem is mostly *new orchestration around proven domain math*. The only
genuinely new framework code is: still-capture session wiring, an `ImageReader`→Bitmap→crop→grade→encode
processor, photo MediaStore storage, photo capability probing, and photo UI. No new third-party
dependencies are required.

## 3. External Camera2 still-capture findings

### 3.1 Still capture basics (ImageReader + JPEG)
- A still is captured by adding an `ImageReader` (format `ImageFormat.JPEG`, `maxImages` 2–3) surface to
  the capture session, then issuing a one-shot `capture()` with `CameraDevice.TEMPLATE_STILL_CAPTURE`
  targeting that surface. The repeating preview request keeps running; a `capture()` is higher priority
  than the repeating request, so the preview is not torn down. [2](https://reintech.io/blog/mastering-camera2-api-android) [3](https://iut-fbleau.fr/docs/android/reference/android/hardware/camera2/package-summary.html)
- `ImageReader.acquireNextImage()`/`acquireLatestImage()` **must** be paired with `Image.close()` or the
  pipeline stalls (buffer starvation). Process off the camera callback thread. [2](https://reintech.io/blog/mastering-camera2-api-android) [5](https://www.programmersought.com/article/92006224810/)
- The camera2 package summary explicitly names `ImageReader` with `JPEG` and `RAW_SENSOR` as the still
  and RAW paths, and `DngCreator` for writing DNG. [3](https://iut-fbleau.fr/docs/android/reference/android/hardware/camera2/package-summary.html)

**Decision:** a dedicated full-resolution JPEG `ImageReader` is the honest source of the "one
full-resolution sensor frame". It is independent of the (smaller) GL video stream size, so photos get
true sensor resolution rather than an upscaled preview.

### 3.2 JPEG orientation is unreliable — normalize explicitly
- `CaptureRequest.JPEG_ORIENTATION` is a *recommendation*: some HALs rotate the pixel data, some only
  write the EXIF orientation tag, and some do neither. The documented `(sensorOrientation +
  deviceOrientation + 360) % 360` formula fails on some devices (e.g. Pixel C). EXIF orientation is not
  respected by all viewers. [1](https://medium.com/@kenodoggy/solving-image-rotation-on-android-using-camera2-api-7b3ed3518ab6) [4](https://stackoverflow.com/questions/49510515/how-setting-camera2-api-the-standard-camera)
- `SENSOR_ORIENTATION` is a fixed hardware property (back typically 90°, front typically 270°); it must
  be combined with device rotation and front-mirroring. [3](https://reintech.io/blog/handling-camera-sensor-orientations-android-apps)

**Decision:** request `JPEG_ORIENTATION = 0`, decode the JPEG, **read EXIF and normalize the bitmap back
to native sensor orientation** (undo any rotation the HAL applied), then do all crop math in sensor
space with the proven `CropGeometry`, rotate each crop to upright ourselves, and write EXIF orientation
= 1 (upright). This is deterministic across HALs and fully unit-testable in the domain layer. This
directly answers the spec's "handle sensor orientation, device rotation, front mirroring, JPEG
orientation, rounding — no distortion".

### 3.3 Focus / exposure before capture
- Best practice: lock AF (one-shot `CONTROL_AF_TRIGGER_START`) and run an AE **precapture** sequence
  (`CONTROL_AE_PRECAPTURE_TRIGGER_START`, wait for `AE_STATE` to leave `PRECAPTURE`) before the still,
  especially for flash. The existing engine already does one-shot AF correctly (it does **not** leave
  `AF_TRIGGER_START` in the repeating request — a previously fixed bug). [2](https://reintech.io/blog/mastering-camera2-api-android) [5](https://stackoverflow.com/questions/43069429/camera2-api-problems-firing-flash-no-flash-images)
- Flash has two control layers: `CONTROL_AE_MODE` (auto/always-flash) vs `FLASH_MODE` (off/torch/single).
  For a forced-flash still use `AE_MODE_ON_ALWAYS_FLASH` (or `ON` + `FLASH_MODE_SINGLE`) and run
  precapture so the pre-flash meters flash power. [5](https://stackoverflow.com/questions/43069429/camera2-api-problems-firing-flash-no-flash-images)

**Decision:** reuse the engine's AF trigger; add a bounded precapture wait for flash/auto; in manual
exposure mode skip AE precapture (the user owns exposure). Debounce the shutter and serialize captures.

### 3.4 RAW / DNG
- `REQUEST_AVAILABLE_CAPABILITIES_RAW` gates RAW. `ImageFormat.RAW_SENSOR` buffers are 16-bit/pixel;
  `DngCreator(characteristics, captureResult).writeByteBuffer(out, size, pixels, offset)` writes a DNG
  with metadata from the `CaptureResult`. Insufficient metadata throws `IllegalStateException`.
  [4](https://developer.android.com/reference/android/hardware/camera2/DngCreator.html) [1](https://developer.android.com/reference/android/hardware/camera2/CameraMetadata)
- RAW+JPEG is a `captureBurst()` targeting both readers in the same sequence.

**Decision:** offer RAW/DNG **only** when the capability is present; write a real DNG via `DngCreator`
from the matching `TotalCaptureResult`. Never fake a DNG. RAW is the un-cropped sensor frame (the two
aspect crops are a JPEG-side concept); document that RAW is the full frame, JPEGs are the crops.

### 3.5 Ultra HDR (JPEG_R) and HEIC
- Android 14 (API 34) adds `ImageFormat.JPEG_R` ("JPEG with embedded Recovery map"): an SDR JPEG plus a
  gain map, backward compatible with SDR viewers. Capture support is gated on the device advertising a
  `JPEG_R` output stream (or the framework composite-stream path). [1](https://source.android.com/docs/core/camera/ultra-hdr) [4](https://android.googlesource.com/platform/frameworks/base/+/refs/heads/master/graphics/java/android/graphics/ImageFormat.java) [5](https://en.wikipedia.org/wiki/Ultra_HDR)
- HDR stills can also use `DynamicRangeProfiles` (10-bit) and the HDR scene mode; older devices fuse
  multiple exposures in the HAL. [3](https://source.android.com/docs/core/camera/hdr-modes)
- `ImageFormat.HEIC` is a public compressed format; `HEIC_ULTRAHDR` (HEIF + gain map) is newer/flagged.
  [4](https://android.googlesource.com/platform/frameworks/base/+/refs/heads/master/graphics/java/android/graphics/ImageFormat.java)

**Decision:** JPEG is the default and always available. Offer **Ultra HDR only** when a `JPEG_R` stream
is advertised (API 34+); offer **HEIC only** when a `HEIC` stream is advertised. The hard part is that
cropping a gain-mapped image must crop/transform the **gain map too** and re-attach it
(`Bitmap.getGainmap()` on API 34+). This is feasibility-gated and may land in Phase C; if the gain map
cannot be preserved through the crop, the option is disabled with a clear reason rather than silently
saving SDR. **Never** label an SDR JPEG as HDR.

### 3.6 Burst, bracketing, night, reprocessing
- `captureBurst()` submits multiple requests; each produces its own frame + result. Burst FPS is
  device-dependent — **never claim an unmeasured FPS**. Bound memory (close each image promptly).
  [3](https://iut-fbleau.fr/docs/android/reference/android/hardware/camera2/package-summary.html)
- Exposure bracketing = several captures at different `CONTROL_AE_EXPOSURE_COMPENSATION` steps (or
  manual shutter). This is **bracketing, not HDR merge** — label it honestly.
- Night = real long exposure (`SENSOR_EXPOSURE_TIME` up to the probed max) + the HAL's noise-reduction
  scene mode (`CONTROL_SCENE_MODE`), or an engineered single-frame long exposure. **Never** a fake
  brightness boost.
- Reprocessing (`createReprocessableCaptureSession`, `createReprocessCaptureRequest`) exists but adds a
  second session type and YUV/RAW input plumbing; it is **out of scope** for the simplest reliable
  strategy. [2](https://developer.android.com/reference/android/hardware/camera2/CaptureRequest)

**Decision:** Phase C, feasibility-gated. Burst with bounded queue + timestamps; bracketing labeled as
bracketing; Night via real long exposure / NR scene mode when advertised. No reprocessing.

### 3.7 EXIF / metadata
- Real metadata must come from the captured image: `TotalCaptureResult` (ISO =
  `SENSOR_SENSITIVITY`, shutter = `SENSOR_EXPOSURE_TIME`, aperture = `LENS_APERTURE`, focal length =
  `LENS_FOCAL_LENGTH`, EV) and `ExifInterface` on the saved file (dimensions, timestamp, orientation).
  Never invent values. The review viewer reads these back from the file.

### 3.8 MediaStore / scoped storage
- The existing `TakeRepository` pattern (insert with `IS_PENDING=1`, write, finalize `IS_PENDING=0` on
  success / delete on failure, clean orphans on launch) is the correct scoped-storage model and is
  mirrored for `MediaStore.Images` so an interrupted capture never leaves a corrupt/incomplete file.

## 4. Competitive UX (what to borrow, not copy)

| App | Pattern worth borrowing | TwinTake adaptation |
|---|---|---|
| Google Pixel Camera | Mode dial near the shutter; clean glass HUD; Night Sight as an explicit mode; HDR+ automatic | PHOTO/VIDEO selector near the bottom; Night as a feasibility-gated toggle, not a fake |
| Samsung Galaxy Camera | Resolution/format picker in a compact settings sheet; Super HDR (Ultra HDR) toggle; pro mode with ISO/shutter/EV/WB/focus | Separate Photo Settings sheet; Pro controls reuse `ManualDrawer`; format gated on real caps |
| Apple iPhone Camera | Photographic Styles (tone/color pad + undertone); distinct white photo shutter vs red video; aspect chips (4:3/16:9/1:1) | Styles already modeled on iOS; white photo shutter; **Both / 9:16 / 16:9** aspect chips |
| Sony Photography Pro | Explicit shutter-speed/ISO dials, focus peaking, RAW+JPEG, histogram-like exposure readout | Reuse `DialSlider`; peaking only if efficient; RAW+JPEG when supported |

Design identity stays **dark-first, glass HUD, one functional accent** (the website is the reference).
The photo shutter is visually distinct from the red video record button (white ring + white disc), with
haptics, a capture animation, debounce, and non-blocking save.

## 5. Feasibility matrix (feature → API → gate → decision)

| Feature | API | Gate | Phase | Decision |
|---|---|---|---|---|
| Dual-aspect from one JPEG | `ImageReader(JPEG)` + `CropGeometry` | always (JPEG guaranteed) | **B** | Core, always on |
| Photo shutter + haptics + animation | Compose + `HapticFeedback` | always | **B** | Core |
| Aspect Both/P/L | `PhotoOutputPlan` | always | **B** | Core |
| Resolution from real sizes | `StreamConfigurationMap.getOutputSizes(JPEG)` | always | **B** | Show real dims + MP |
| Flash off/on/auto | `FLASH_INFO_AVAILABLE`, AE precapture | per lens | **B** | Disable if no flash |
| Timer 0/3/5/10 | coroutine countdown | always | **B** | Cancellable |
| Manual ISO/shutter/EV/WB/focus | `MANUAL_SENSOR`/`MANUAL_POST_PROCESSING`, ranges | per lens | **B** | Reuse mappings |
| Styles on final photo | CPU grade == shader | always | **B** | WYSIWYG, keep original |
| Zoom parity | `ZoomModel.split` + crop | always | **B** | Match preview |
| Photo review + metadata | `ExifInterface`, `BitmapFactory` | always | **B** | Grouped P↔L |
| Separate persistence | new DataStore | always | **B** | No cross-reset |
| HEIC | `ImageFormat.HEIC` stream | advertised | **C** | Else disabled+reason |
| Ultra HDR | `JPEG_R` stream + gainmap crop | API 34 + advertised | **C** | Else disabled+reason |
| RAW / RAW+JPEG | `RAW` cap + `DngCreator` | advertised | **C** | Real DNG only |
| Burst | `captureBurst` | always (bounded) | **C** | No FPS claims |
| Bracketing | AE comp steps | `aeCompRange` | **C** | Labeled bracketing |
| Night | long exposure + NR scene mode | exposure range / scene modes | **C** | No fake brightness |
| Grid/level overlays | Compose | always | **B** | Never burned in |
| Volume-key shutter | `KeyEvent` | always | **B** | If practical |
| Focus peaking | GL edge detect | efficient only | **C** | Optional |
| Reprocessing | reprocessable session | — | **out** | Not needed |

## 6. Key risks & honest limitations

1. **Orientation across HALs** — mitigated by normalizing EXIF→sensor space, cropping with proven math,
   rotating ourselves. Still **[needs device]** on front camera + all four rotations.
2. **Styles parity** — CPU grade must equal the GL grade bit-for-bit-ish; the math is copied exactly
   from `Shaders.kt`. Minor sRGB/gamma differences are possible; document preview-vs-JPEG differences.
3. **Gain-map cropping (Ultra HDR)** — complex; gated to Phase C, disabled if not preservable.
4. **Memory** — a full-res ARGB_8888 bitmap (e.g. 4032×3024 ≈ 48 MB) plus two crops; bounded, recycled
   promptly, off-main-thread. Burst must close images immediately.
5. **Session reconfigure on mode switch** — must not reopen the device unnecessarily and must never
   interrupt an active recording (mode switch disabled while recording).
6. **Zoom/pan parity at high digital zoom** — the still crop reuses the preview's normalized crop chain;
   EIS warp is a video-only effect and is not applied to a still (a single frame has no motion).
7. **No device in sandbox** — every hardware behavior is **[needs device]**; CI green is necessary but
   not acceptance. The 24-item device checklist in `PHOTO-PLAN.md` is the acceptance gate.

## 7. Sources

1. Solving image rotation on Android using Camera2 API — https://medium.com/@kenodoggy/solving-image-rotation-on-android-using-camera2-api-7b3ed3518ab6
2. Mastering Camera2 API for High-Quality Photography Apps — https://reintech.io/blog/mastering-camera2-api-android
3. android.hardware.camera2 package summary — https://iut-fbleau.fr/docs/android/reference/android/hardware/camera2/package-summary.html
4. How setting Camera2 API the standard camera (Stack Overflow) — https://stackoverflow.com/questions/49510515/how-setting-camera2-api-the-standard-camera
5. Camera2 preview/capture tutorial — https://www.programmersought.com/article/92006224810/
6. Handling Different Camera Sensor Orientations — https://reintech.io/blog/handling-camera-sensor-orientations-android-apps
7. Ultra HDR (Android Open Source Project) — https://source.android.com/docs/core/camera/ultra-hdr
8. High dynamic range modes (AOSP) — https://source.android.com/docs/core/camera/hdr-modes
9. ImageFormat.java (AOSP) — https://android.googlesource.com/platform/frameworks/base/+/refs/heads/master/graphics/java/android/graphics/ImageFormat.java
10. Ultra HDR (Wikipedia) — https://en.wikipedia.org/wiki/Ultra_HDR
11. DngCreator (Android Developers) — https://developer.android.com/reference/android/hardware/camera2/DngCreator.html
12. CameraMetadata (Android Developers) — https://developer.android.com/reference/android/hardware/camera2/CameraMetadata
13. CaptureRequest (Android Developers) — https://developer.android.com/reference/android/hardware/camera2/CaptureRequest
14. Camera2 flash/no-flash precapture (Stack Overflow) — https://stackoverflow.com/questions/43069429/camera2-api-problems-firing-flash-no-flash-images
