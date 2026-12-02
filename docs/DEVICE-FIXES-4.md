# TwinTake — Device bug batch 4 (orientation, lifecycle, ContentCam layouts)

All reported issues are addressed on branch `arena/104fffab-twintake`. CI run **46818128596** is
green: **81/81 unit tests**, full Compose + Camera2 + GL + MediaCodec app compiled,
`TwinTake-debug-apk` artifact produced (14,442,274 bytes).

## 1. 180° upside-down preview — fixed at the root cause

The batch-3 fix *subtracted* a rotation angle estimated from the SurfaceTexture (ST) matrix. On your
phone that estimate had the wrong sign, so the subtraction over-rotated by 180°. Batch 4 removes the
subtraction entirely and replaces it with a **baked-rotation detector**:

- Every frame the renderer reads **`SurfaceTexture.getTransformMatrix(stMatrix)` first**.
- `Orientation.stHasBakedRotation(st)` inspects the matrix: a pure flip/stride-scale is **diagonal**
  (off-diagonals ≈ 0); a buffer that the HAL already rotated to display orientation makes the
  **off-diagonal terms dominate**. When that is detected, the ST transform **already contains
  `SENSOR_ORIENTATION`**, so the shader adds **nothing** on top (`appliedRotation(desired, baked, …)`
  returns 0 + calibration). On a standard device (diagonal ST) the full upright rotation derived from
  `SENSOR_ORIENTATION` + `LENS_FACING` + `Display.getRotation()` is applied.
- The vertical flip is always left to the ST matrix; the quad UVs are the standard `0..1` with **no
  manual `1 - v`** (that double-flip was a second way to land upside-down).
- The user **calibration offset** (Settings → Preview & video rotation) is always added on top, baked
  or not, as a per-device fallback.
- This is applied **independently per stream** (back and front each use their own ST matrix + sensor
  characteristics), so Rear and Front are both upright in portrait without tilting the phone.

**Recorded MP4 orientation:** the GL pipeline bakes the upright orientation into the pixels, so the
encoder now sets **`MediaFormat.KEY_ROTATION = 0`** explicitly (with a comment). A non-zero hint would
make players rotate the already-upright video a second time. Files are display-ready as-is.

## 2. Camera2 lifecycle / session crashes — eliminated

- **Open on `ON_RESUME`, close on `ON_PAUSE`**, driven by a `LifecycleEventObserver` in the camera
  screen; the screen also closes the camera when it leaves composition (navigating to Settings/Review)
  so the device is never held while invisible.
- All open/close work is **serialized on the camera thread inside a `synchronized(lock)`**. `close()`
  stops repeating, then closes session **and** device under the lock with an `isClosing` flag.
- **Every `setRepeatingRequest`** (zoom, manual dials, tap-to-focus, torch) is guarded by
  `if (isClosing) return` + a session-null check, wrapped in
  `try/catch (IllegalStateException | CameraAccessException)`. A closing/closed session is treated as
  expected teardown (sets `needsReopen`), **not** surfaced as "Session has been closed; further changes
  are illegal" / "Capture failed".
- **`onDisconnected` / `onError`** perform a clean per-device release and set a **`needsReopen`** flag;
  the ViewModel **auto re-initializes when the app regains focus** (no error spam, no
  "CameraDevice was already closed"). `onConfigured`/`onConfigureFailed` also bail out cleanly if a
  close raced the configuration.
- The resume path re-opens only after a pause/close or a device drop — it never races the initial
  session configuration (no double-open on cold launch).

## 3. Thermal — never nags on a cold launch

- Thresholds (API 29+ `PowerManager`): **warn only at ≥ `THERMAL_STATUS_SEVERE`**, **throttle
  resolution/FPS only at ≥ `CRITICAL`**, safe-stop recording at ≥ `EMERGENCY`.
  `NONE`/`LIGHT`/`MODERATE` (a warm phone at launch) stay **silent**.
- Added an **8-second cold-launch grace**: the banner is suppressed for the first few seconds after
  the monitor starts, so a stale/cached warm reading at launch can't flash "Phone getting hot".
  Safety fallbacks still apply during the grace window.

## 4. ContentCam-style layout system (PiP default ↔ Split, both camera modes)

A **Layout Switcher** button now sits **immediately right of the red Record button, between Record and
the Projects/library icon**, and toggles **PiP ↔ Split** in *both* Single Lens and Front/Back:

- **Single Lens — PiP (default):** full-screen edge-to-edge **9:16** main preview behind the
  translucent HUD bars, plus a **floating, draggable 16:9 mini** (rounded corners, subtle border, its
  **own crosshair/grid**, and an **expand/swap icon** bottom-right that promotes the mini to main).
- **Single Lens — Split:** **9:16 stacked over 16:9**, centered between the bars.
- **Front/Back — PiP:** full-screen **Rear** + floating **9:16 Front** mini above the bottom controls.
- **Front/Back — Split:** **Back | Front** side-by-side 9:16, centered.
- Split panels live in the region **between** the top and bottom bars, so they **never overlap** the
  zoom pills or Record button. The PiP mini is draggable within that region (clamped so it can't cover
  the controls) and uses `setZOrderMediaOverlay(true)` so it stacks above the main surface while the
  Compose guides/HUD stay on top.
- The GL renderer draws **each output's exact crop** into its surface, so every panel is WYSIWYG; the
  16:9 mini is no longer gated by the "landscape file" toggle (it always shows).

## 5. HUD polish

- Kept the top bar (4K RES / 30 FPS pill + format drawer, flash, teleprompter, timelapse, flip,
  settings) and the **"My Project / Untitled"** pill, all dark-translucent.
- **Tap-and-hold** the viewfinder to toggle **AE/AF lock**, with a **yellow "AE/AF LOCK" badge** at the
  top of the viewfinder (replaces the old green banner).
- Kept the **1x/2x/5x/10x/30x/100x** zoom selector and the **remaining-recording-time** estimate
  (now formatted **"20h 23 min"**) floating above the bottom bar — in PiP they overlay the full-screen
  preview **without shrinking it**.

## Tests & verification

- **81/81 domain unit tests** pass locally and in CI. New/updated coverage:
  `OrientationTest` (baked-rotation detection on diagonal vs off-diagonal ST matrices; applied-rotation
  skips the sensor rotation when baked; calibration always added; display rotation included) and
  `TimeFormatTest` ("5h 54 min" spacing).
- Framework (`camera/`, `gl/`, `record/`, `domain/`) compile-checked against AOSP `android.jar` (API 35).
- Full Compose UI compiled in CI (run 46818128596, success).

## Honest limits / on-device retest checklist

Camera/GL behavior can't run in CI — please verify on the phone:
- [ ] Portrait preview is **upright** (scene-top = screen-top) for **Rear and Front**; no 180° flip.
- [ ] Recorded `_P` / `_L` MP4s play upright in the gallery and in third-party players (rotation = 0).
- [ ] Background the app mid-preview and return → preview resumes, **no** "Camera error (3)" /
      "already closed" / "Session has been closed" toasts.
- [ ] Force a camera drop (open another camera app, return) → TwinTake **auto-recovers** on focus.
- [ ] Cold launch on a warm phone → **no** "Phone getting hot" banner; it appears only when genuinely
      severe, and quality drops only at critical.
- [ ] Layout Switcher toggles PiP ↔ Split in **both** modes; mini is **draggable**, has rounded
      corners + own grid + expand/swap; Split panels don't overlap zoom/Record.
- [ ] Tap-and-hold → yellow **AE/AF LOCK** badge; hold again to release.
- Approximations unchanged: radial blur ≠ depth blur, sharpen ≠ true super-resolution, horizon lock
  ±15°, Front/Back is HD ≤ 30 fps (hardware-gated), MP4 can't finalize after a hard crash.
