# TwinTake Photo Mode — Architecture

_Status: implemented (Iterations 22–23). The core one-frame-two-aspects pipeline shipped in Iter-22;
Iter-23 added genuine RAW/DNG, HEIC (native or software HEIF), Ultra HDR (gain-map-preserving), the
dynamic zoom guide, smooth interpolated zoom, separate Photo/Video camera state, and a reversible PIP
toggle. Read `PHOTO-RESEARCH.md` / `ITER23-RESEARCH.md` for evidence and `AUDIT-PHOTO-02.md` for the
Iter-23 root causes + device status. Hardware claims remain **[needs device]**._

## Iteration 23 additions (format + zoom + lifecycle)

- **Independent format probe** (`domain/PhotoFormatSelection.kt`): `PhotoCapabilities` carries
  `rawSizes`/`heicSizes`/`jpegRSizes`/`heicSoftwareEncodable`; `resolve`/`disabledOptions`/`formatOptions`
  evaluate RAW, HEIC, and Ultra HDR **independently** with accurate labels + reasons.
- **Capture** (`photo/PhotoCaptureEngine.kt`): JPEG_R stream for Ultra HDR, RAW_SENSOR stream at the
  advertised `rawSize`; `Image`+`TotalCaptureResult` paired via `CompletableDeferred`; `DngCreator`
  writes a genuine DNG. `configure(config, characteristics)` builds the streams.
- **Processing** (`photo/PhotoProcessor.kt` + `photo/HeifEncoder.kt`): gain-map-preserving crop/grade;
  native HEIC or reflective `HeifWriter` software HEIF; honest JPEG fallback with correct extension/MIME
  (`ProcessedPhoto.format` → `PhotoOutputGenerator` MIME).
- **Zoom** (`domain/ZoomInterp.kt`, `camera/CameraEngine.setHardwareZoom`): UI zoom immediate, render
  zoom exponentially interpolated, hardware crop coalesced (latest-wins, ~30/s).
- **State** (`domain/CameraSelection.kt`, `CameraUiState.activeFacingFront/activeFrontBack`): Photo and
  Video keep separate camera selection; mode switches restore each config.
- **Diagnostic** (`domain/CameraDiagnostic.kt`, `camera/CapabilityProbe.probeDiagnostics/saveDiagnostic`,
  `ui/settings/CameraDiagnosticsScreen.kt`): per-camera capabilities to a developer screen + file.

## 1. Design principles

1. **Reuse, don't duplicate.** Crop math, zoom split, orientation, manual mappings, white balance,
   Styles model, filenames, take numbering, MediaStore pattern, and the whole GL viewfinder are reused.
2. **Logically separate pipelines, shared device.** Photo and video are separate subsystems that share
   the open `CameraDevice` and the GL preview. The video recording path is untouched.
3. **One frame, two crops.** A single full-resolution JPEG is the source; both aspect outputs are
   independent crops of it. The full-res source is retained until both outputs are generated.
4. **Never fake.** Every offered option is gated on a probed capability; unsupported options are
   disabled with a reason. No silent quality downgrade while showing the requested setting.
5. **Simplest reliable strategy.** No new dependencies, no reprocessing session, no Hilt/nav. Pure
   domain logic is unit-tested locally + CI; framework code is compile-checked against `android.jar`.
6. **Bounded resources.** `ImageReader` `maxImages` small; every `Image` closed; one full-res bitmap at
   a time; processing off the main thread; the GL preview never blocks.

## 2. The core pipeline (one shutter → two files)

```
PHOTO shutter
   │  (debounce, haptic, capture animation)
   ▼
CameraEngine.capturePhoto(config)                 [camera thread]
   │  optional AF trigger + AE precapture (auto/flash)
   │  TEMPLATE_STILL_CAPTURE, JPEG_ORIENTATION = 0
   │  apply current zoom (CONTROL_ZOOM_RATIO / crop region), manual, WB, flash, style-independent
   ▼
ImageReader(JPEG, full sensor size)  ──one Image──►  PhotoCaptureEngine
   │                                                  [processing thread / Dispatchers.Default]
   │  acquireNextImage() → bytes → close Image promptly
   ▼
PhotoProcessor.process(bytes, plan, grade, metadata)
   1. BitmapFactory.decode → bitmap
   2. read EXIF orientation → normalize bitmap to NATIVE SENSOR orientation (deterministic W×H)
   3. for each enabled output (P and/or L):
        a. normRect = CropGeometry.portraitCrop/landscapeCrop(W, H, quarterTurns)
        b. apply digital-zoom scale (ZoomModel glCropScale) + pan  → same framing as preview
        c. PhotoCropGeometry.pixelRect(normRect, W, H)            → integer crop, no distortion
        d. Bitmap.createBitmap(source, x, y, w, h)                → crop (never upscale)
        e. rotate to upright (CropGeometry.outputRotation) + front mirror via Matrix
        f. optional downscale to the selected resolution tier (only ever DOWN)
        g. apply StyleGrade on CPU (exact shader math)            → WYSIWYG
        h. encode JPEG (quality ~95) / HEIC / JPEG_R; write real EXIF (orientation=1, ISO, shutter, …)
   4. recycle source + intermediate bitmaps promptly
   ▼
PhotoRepository.save(...)  →  MediaStore.Images pending item (or app-private Pictures dir)
   │  finalize IS_PENDING=0 on success, delete on failure
   ▼
PhotoReviewPayload(portraitRef, landscapeRef, project, takeNumber)  →  photo viewer
```

**Guarantees:**
- Both outputs come from the *same* decoded bitmap (one sensor frame). Neither is a crop of the other.
- The source bitmap is full resolution; crops only remove pixels or downscale — never upscale.
- The original (un-graded) capture can be preserved alongside the styled output (see §6).
- Overlays (grid/level) are Compose-only and never drawn into the bitmap.

## 3. Module map (new + extended)

```
domain/                         (pure Kotlin, JUnit-tested locally + CI)
  PhotoCropGeometry.kt   NEW    normalized sensor rect → integer pixel rect (rounding/clamp);
                                output size after rotation; downscale-to-tier (never upscale);
                                aspect guarantee 9:16 / 16:9
  PhotoFormatSelection.kt NEW   resolve requested photo format/resolution against probed caps;
                                disable+reason; real dims + megapixels
  PhotoSettings.kt       NEW    PhotoSettings data class + enums (CaptureMode, PhotoAspects,
                                PhotoFormat, PhotoFlash, PhotoResolution) + defaults
  PhotoOutputPlan.kt     NEW    which outputs (P/L/Both), naming, take number, format, grade
  PhotoMetadata.kt       NEW    pure helpers: megapixels label, shutter/EV formatting for review,
                                EXIF tag mapping (values come from CaptureResult, never invented)
  FileNaming.kt          EXTEND photoFileName(project, take, portrait, ts, ext) reusing takeFileBase
  PhotographicStyle.kt   EXTEND pure gradeRgb(r,g,b,grade) mirroring Shaders.kt (unit-tested)

photo/                          (framework; compile-checked against android.jar)
  PhotoCaptureEngine.kt  NEW    owns JPEG/RAW ImageReaders; issues capture()/captureBurst();
                                serializes requests; bounded queue; closes Images; callbacks
  PhotoProcessor.kt      NEW    decode→normalize→crop→rotate→downscale→grade→encode (off-main)
  PhotoOutputGenerator.kt NEW   turns processed bitmaps into saved files via PhotoRepository
  PhotoMetadataReader.kt NEW    ExifInterface read-back for the viewer (real values only)
  PhotoConfig.kt         NEW    resolved per-capture config (size, format, flash, manual, zoom, grade)
  PhotoResult.kt         NEW    capture result (refs, dims, metadata, success/error)

camera/
  CapabilityProbe.kt     EXTEND read JPEG/RAW/HEIC/JPEG_R sizes, scene modes, dynamic-range profiles,
                                HW level, flash; expose PhotoCapabilities per lens
  CameraEngine.kt        EXTEND enterPhotoMode()/enterVideoMode() session reconfigure (device stays
                                open); capturePhoto()/captureBurst() via the active session;
                                precapture wait; never interrupt recording

data/
  PhotoSettingsRepository.kt NEW  separate DataStore ("twintake_photo"); no cross-reset with video
  PhotoRepository.kt     NEW      MediaStore.Images pending items, export, orphan cleanup (mirrors
                                  TakeRepository); app-private Pictures/TwinTake/<project> fallback

ui/
  camera/CameraUiState.kt EXTEND mode: CaptureMode, photo sub-state (aspects, format, resolution,
                                  flash, timer, capturing, lastPhoto, photoSettingsOpen, photoReview)
  camera/CameraViewModel.kt EXTEND onShutter branches PHOTO vs VIDEO; photo capture orchestration;
                                  mode switch; photo settings; photo review routing
  camera/components/
    ModeSelector.kt      NEW    PHOTO/VIDEO selector near the bottom (glass, one accent)
    PhotoShutter.kt      NEW    white ring + disc, haptics, capture animation, debounce
    PhotoControls.kt     NEW    aspect chips (Both/9:16/16:9), timer, flash, gallery thumbnail
    PhotoSettingsDrawer.kt NEW  resolution/format/RAW/grid (gated, real dims+MP, reasons)
  photo/
    PhotoReviewScreen.kt NEW    fullscreen viewer; pinch/double-tap zoom + pan; swipe P↔L grouped as
                                one take; side-by-side compare (no stretch); metadata; delete/share/
                                export/favorite
    PhotoReviewViewModel.kt NEW loads bitmaps (sampled), reads real metadata, grouped take navigation
  review/ReviewScreen.kt  (video review unchanged)
```

**Reuse unchanged:** `gl/*` (viewfinder), `record/*` (video), `domain/{CropGeometry,ZoomModel,GuideMap,
Orientation,ManualControls,WhiteBalance,LevelMath}`, `ui/components/*`, `ui/theme/*`,
`ui/camera/components/{TopBar,ZoomBar,ManualDrawer,StylesSheet,Overlays,Countdown}`.

## 4. Session strategy (no regression, no unnecessary reopen)

The current video session has a **single output**: the GL preview `Surface`. Encoders are fed by GL,
not by the camera, so the camera session is simple.

- **VIDEO mode (default, unchanged):** session = `[GL preview surface]`. Exactly today's behavior.
- **PHOTO mode:** session = `[GL preview surface, JPEG ImageReader (+ RAW ImageReader when enabled)]`.
  `PRIVATE + JPEG` is a commonly guaranteed stream combination; the JPEG reader is full sensor size
  while the preview stream can stay at its current size. The viewfinder keeps rendering via GL.
- **Mode switch:** reconfigure the session on the **same open device** (`createCaptureSession` closes
  the previous session). This is a session reconfigure, **not** a device reopen, so it is fast and
  preserves compatible settings (zoom, manual, WB, style, facing). The device is only reopened when
  facing/lens changes, exactly as today.
- **Never interrupt recording:** the mode selector is disabled while `isRecording` or while a photo is
  processing. Switching to PHOTO stops nothing (there is nothing to stop); switching to VIDEO discards
  the photo readers cleanly.
- **Front/Back concurrent mode:** photo capture initially targets the **primary** lens (the one feeding
  the main preview). Concurrent dual-photo is a later feasibility item; the spec's core dual-aspect
  feature is per-lens and does not require two cameras.

`CameraEngine` additions (sketch, not code):
```
fun enterPhotoMode(readers: List<Surface>)   // reconfigure session = preview + readers
fun enterVideoMode()                          // reconfigure session = preview only
fun capturePhoto(req: PhotoRequest, cb)       // one-shot capture() on the active session
fun captureBurst(reqs: List<PhotoRequest>, cb)// bounded burst
```
All guarded by the existing `isClosing`/`lock` discipline; all on the camera `HandlerThread`.

## 5. Orientation & crop math (the crux, fully testable)

Source of truth: `CropGeometry` (already unit-tested, 169-test suite). For a landscape sensor W×H and
phone upright (`quarterTurns = 0`):
- `portraitCrop` keeps **full sensor width**, crops height to `width·9/16`; after the 90° upright
  rotation this is a 9:16 file. (Upright: full height, sides cropped — matches the spec.)
- `landscapeCrop` keeps **full sensor height**, crops width to `height·9/16`; after rotation this is a
  16:9 file. (Upright: full width, top/bottom cropped — matches the spec.)
- Odd `quarterTurns` swaps the roles so files stay upright relative to gravity (already handled).

`PhotoCropGeometry` (new, pure) adds the bitmap-side mapping:
```
pixelRect(norm: CropGeometry.Rect, bmpW, bmpH): IntRect   // floor/ceil with clamp, ≥1px, no overflow
rotatedSize(w, h, rotationDeg): Pair<Int,Int>             // 90/270 swap axes
downscaleToTier(w, h, maxPixels): Pair<Int,Int>           // only shrink; preserve aspect; never upscale
```
Rounding rule: compute the ideal float rect, round left/top down and right/bottom to nearest, clamp to
`[0, bmpW/H]`, guarantee width/height ≥ 1 and exact target aspect within 1px. The crop is taken from the
**normalized sensor bitmap** (EXIF normalized), then rotated by `outputRotation(sensorOrientation,
front, quarterTurns, displayRotationDeg = 0)` and front-mirrored when `mirrorFront`. EXIF orientation is
written as 1 (already upright) so viewers don't double-rotate.

> **Iteration 24:** `displayRotationDeg` is now **always 0** — `quarterTurns` (gravity) is the single
> device-rotation source for preview *and* photo, so unlocking the UI to landscape cannot double-rotate
> the still. The upright buckets gained 10° hysteresis (`Orientation.quarterTurnsStable`). The photo
> orientation **order is unchanged and verified correct**: sensor JPEG → EXIF normalize → upright pixel
> rotation → mirror → upright-space crop → style grade → encode (EXIF NORMAL). No double rotate/mirror;
> full-resolution composition preserved. The preview's horizon roll moved to an isotropic screen-space
> rotation (`SamplerRoll`); a still is never rolled (EIS/horizon is video-only). See
> [`AUDIT-ORIENTATION-01.md`](AUDIT-ORIENTATION-01.md). Per-orientation/lens/format capture is **[needs device]**.

**Zoom/pan parity:** the preview's effective crop = base dual-aspect crop → `scaledAboutCenter(glScale)`
(digital zoom beyond hardware max) → `shifted(pan)` (guide-map range). The photo applies the **same**
chain to the JPEG (hardware zoom is already baked into the JPEG by the capture request). EIS warp/inset
is a video-only stabilization effect and is **not** applied to a still. This makes the still framing
match the preview zoom; the small EIS-headroom difference is documented.

## 6. Styles parity (WYSIWYG) and original preservation

The GL grade (`Shaders.kt`) is, per channel on 0..1 samples:
```
r *= 1 + warmth*0.18;  b *= 1 - warmth*0.18
g *= 1 + tint*0.12;    r *= 1 - tint*0.06;  b *= 1 - tint*0.06
luma = 0.299r + 0.587g + 0.114b
rgb  = mix(luma, rgb, clamp(1+saturation, 0, 2))
rgb  = (rgb - 0.5)*(1 + contrast*0.5) + 0.5 + brightness*0.25
rgb  = clamp(rgb, 0, 1)
```
`PhotographicStyle.gradeRgb` (new pure function) implements exactly this; `PhotoProcessor` applies it
per pixel on the cropped bitmap before encoding. Neutral grade is a no-op (skip the loop). Unit tests
assert neutral = identity and known grades match hand-computed values.

**Original preservation:** when a non-neutral style is active, the plan can emit the styled JPEG **and**
keep the original un-graded capture (a `_orig` sibling) so the user never loses the unstyled frame. The
original is never overwritten. Default behavior (neutral style) saves the single styled=original output.
Preview-vs-JPEG differences (sRGB gamma, ISP tone mapping on the JPEG vs the GL texture) are documented
in `PHOTO-MODE.md`; the grade itself is identical.

## 7. Memory & threading model

- **Camera thread** (`TwinTake-Camera` HandlerThread): session + capture requests only.
- **ImageReader callback**: acquire image, copy bytes, **close immediately**, hand off to processing.
- **Processing** (`Dispatchers.Default`, serialized via a mutex/queue): one full-res bitmap at a time;
  crops are smaller; recycle source + intermediates in `finally`. Burst closes each image before the
  next is processed; bounded in-flight count.
- **Save** (`Dispatchers.IO`): MediaStore insert/write/finalize. Non-blocking; the shutter re-arms after
  the capture is handed off, not after the save completes (with a small "saving" indicator).
- **GL preview**: never blocked by photo processing (separate threads; `render.params` stays `@Volatile`).
- **Peak memory**: ~1 full-res ARGB bitmap (≈48 MB at 12MP) + 2 crops + encoded byte arrays. Bounded and
  short-lived. Measured on device in Phase D **[needs device]**.

## 8. Capability probing additions

`CapabilityProbe.readLens` gains a `PhotoCapabilities`:
```
jpegSizes: List<Size>            // getOutputSizes(JPEG), largest first (always present)
rawSizes: List<Size>             // getOutputSizes(RAW_SENSOR) when RAW cap present
heicSizes: List<Size>            // getOutputSizes(HEIC) when advertised
jpegRSizes: List<Size>           // getOutputSizes(JPEG_R) when API 34 + advertised
sceneModes: IntArray             // CONTROL_AVAILABLE_SCENE_MODES (HDR, NIGHT, …)
dynamicRangeProfiles: Set<Long>  // API 33+ REQUEST_AVAILABLE_DYNAMIC_RANGE_PROFILES
hardwareLevel: Int               // INFO_SUPPORTED_HARDWARE_LEVEL
hasFlash, isoRange, exposureRangeNs, aeCompRange/Step, minFocusDistance  // already probed
```
`PhotoFormatSelection.resolve` uses these to offer only real options, each with real dimensions + MP,
and a plain-language reason for anything disabled. The UI never shows a fake "48MP" or a fake HDR.

## 9. Persistence (separate, no cross-reset)

`PhotoSettingsRepository` owns DataStore file `twintake_photo` (video uses `twintake_settings`). Fields:
`lastMode`, `aspects` (BOTH/P_ONLY/L_ONLY), `resolutionKey`, `format` (JPEG/HEIC/ULTRA_HDR),
`rawEnabled`, `flash` (OFF/ON/AUTO), `timerSeconds` (0/3/5/10), `grid`, `saveToGallery`,
photo `manual` (ISO/shutter/EV/WB/focus), photo `style` (preset/pad/undertone). Defaults are independent
of video; changing a photo pref never writes a video key and vice-versa. `lastMode` restores the app to
the last-used mode on launch.

## 10. Data flow / state

`CameraUiState` gains a `mode: CaptureMode` and a nested `photo: PhotoUiState` (aspects, format,
resolution options + disabled reasons, flash, timer, capturing/saving flags, lastPhoto,
photoSettingsOpen, photoReviewPayload). `CameraViewModel.onShutter()`:
```
when (mode) {
  PHOTO -> if (capturing) ignore else startPhotoCapture()   // timer → countdown → capture
  VIDEO -> existing recording flow (unchanged)
}
```
Photo review routes through `MainActivity` like video review (a new `Screen.PhotoReview`). The video
`ReviewPayload`/`ReviewScreen` are untouched.

## 11. What stays exactly the same (regression guard)

- `gl/RenderThread`, `gl/Shaders`, `gl/RenderParams`, `record/*` — no changes to the recording path.
- Video session configuration, encoder sizes/bitrates, audio sync, EIS, guide map, PiP, trim/export.
- `domain/CropGeometry` behavior (only *used* by photos, not modified).
- The accepted Iter-19 UI (compact badges, Styles tuner, zoom ring, Settings icon).
- 169 existing domain tests must still pass; new photo tests are additive.

## 12. Open questions resolved by research

- **Why a JPEG ImageReader and not a GL readback?** GL readback would be limited to the preview stream
  size (upscaled = fake resolution) and would stall the GL thread. A full-res JPEG reader is the honest,
  non-blocking source. (§3.1, §7)
- **Why normalize EXIF to sensor space?** `JPEG_ORIENTATION` is unreliable across HALs; deterministic
  sensor-space cropping + our own rotation is the only robust path. (§3.2, §5)
- **Why no reprocessing session?** It adds a second session type and YUV/RAW input plumbing for no
  benefit to the core feature; simplest reliable strategy wins. (§3.6)
