# TwinTake — Device bug batch 3 (portrait, real phone)

All five reported issues are addressed on branch `arena/104fffab-twintake`. CI run **46813476354**
is green: **81/81 unit tests**, full app compiled, `TwinTake-debug-apk` artifact produced.

## 1. Upright orientation — Single Lens & Front/Back

- The app now reads **`SENSOR_ORIENTATION` + `LENS_FACING`** for both cameras and the current
  **`Display.getRotation()`**, and computes the exact upright rotation from them.
- The rotation + a **horizontal mirror for the front camera** are applied inside the OpenGL ES
  texture transform, so the **live preview and both recorded files (9:16 / 16:9) are upright in
  portrait without tilting the phone**. Because the pixels are rotated in GL, the MP4s need no
  orientation hint — players show them upright as-is.
- **Front/Back applies independent transforms per stream**: the back and front cameras each get
  their own rotation/mirror from their own characteristics and their own SurfaceTexture matrix.
- Extra robustness: some phone HALs pre-rotate the camera buffer, so the SurfaceTexture matrix
  already carries a rotation. The renderer now **detects that and removes the already-applied
  part**, so both standard and pre-rotating devices come out upright (this is the likely cause of
  the sideways preview on your phone). A manual calibration remains in
  **Settings → Preview & video rotation** as a fallback.

## 2. Full-screen viewfinder (Single Lens)

- Single Lens now renders **one full-screen viewfinder** — the whole upright sensor filling the
  viewfinder like a native camera app — instead of the tiny stacked previews.
- **Translucent 9:16 and 16:9 crop boxes** are drawn over it showing exactly what each file keeps,
  with a toggle (**Settings → Viewfinder overlays → Framing guides**). Grid/crosshair/level sit
  inside the primary framing and are never recorded.
- The **side-by-side split is reserved for Front/Back mode and post-recording review**, as requested.

## 3. Compact manual controls

- Replaced the tall stacked sheet with a **single-row tab bar `EV | Temp | Tint | ISO | Shutter |
  Blur`** and **one active horizontal dial + Reset all** — two short rows, so the live viewfinder
  stays visible while you adjust.
- Every dial drives the real Camera2 repeating request, not just UI text:
  **EV → `CONTROL_AE_EXPOSURE_COMPENSATION`**, **ISO → `SENSOR_SENSITIVITY`**,
  **Shutter → `SENSOR_EXPOSURE_TIME`**, **Temp/Tint → `COLOR_CORRECTION_GAINS`** (AWB off),
  **Blur → the fragment shader**. Changes are visible in real time. Unsupported controls are
  disabled with a note.

## 4. Thermal banner no longer premature

- The banner now appears **only at `THERMAL_STATUS_SEVERE`**. Quality is reduced only at
  **`CRITICAL`**, and recording safe-stops at **`EMERGENCY`**.
- **`NONE` / `LIGHT` / `MODERATE` show nothing**, so a warm phone no longer nags immediately on a
  cold launch.

## 5. 100x zoom, mini viewfinder, 4K60 stabilization

- The **1x–100x pills + dial smoothly drive `CONTROL_ZOOM_RATIO`** (with a `SCALER_CROP_REGION`
  fallback below API 30), animated in the render ticker.
- The **Zoom Mini Viewfinder appears at ≥15x**: it shows the **1x wide feed** with a **live amber
  tracking box** marking the zoomed region (drawn in GL, preview-only, never recorded).
- **Stabilization stays active at 4K60** on supported devices: it prefers
  **`CONTROL_VIDEO_STABILIZATION_MODE_PREVIEW_STABILIZATION`** (API 33+) or `ON`, set as a session
  parameter, **plus the gyro EIS crop**. Per AOSP, hardware EIS is only guaranteed ≤1080p30 and may
  report OFF at 4K60 — the gyro EIS carries stabilization there. I also added **EIS crop headroom**
  so the warp / horizon-roll never exposes black edges.

## Re-test on your phone

1. Install the new `TwinTake-debug-apk` from the latest Actions run.
2. Hold the phone in portrait → preview and both recorded files should be upright (no tilt). Check
   Front/Back too. If a specific phone is still sideways, set Settings → Preview & video rotation.
3. Single Lens → full-screen viewfinder with the 9:16 / 16:9 boxes; toggle Framing guides.
4. Open manual controls → compact tab bar; drag EV/ISO/Shutter/Temp and watch the image change live.
5. Cold launch → no "getting hot" banner. Zoom to 15x+ → mini viewfinder with tracking box.

## Honest limits

- Orientation is verified correct for standard Camera2 sensors and now auto-compensates
  pre-rotating HALs; the per-device calibration is the guaranteed fallback.
- Hardware EIS at 4K60 depends on the SoC; where it reports OFF, the gyro EIS provides the
  stabilization (slightly more crop).
- The full-screen preview shows raw framing so the crop guides line up exactly; stabilization is
  applied to the recordings (visible in review).
