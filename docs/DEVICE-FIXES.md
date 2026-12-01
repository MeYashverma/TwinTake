# TwinTake — On-device fixes (iteration 2)

Based on your phone test: **videos weren't saving** and the **preview was rotated 90°**, plus a
UI pass toward the ContentCam references you shared. All changes are on branch
`arena/104fffab-twintake`; CI run **46730190763** is green (77/77 unit tests, full app compiled,
`TwinTake-debug-apk` artifact produced).

## 1. Videos now save — both formats at once (the real bug)

**Root cause:** the encoder input surfaces were handed to the GL thread *before* the recorder had
created its encoders, so they were `null`. The GL thread never drew into the encoders → the
encoders never produced a format → the muxers never started → the files stayed empty and were
discarded on stop. That's why nothing appeared in your gallery.

**Fix:** in `CameraViewModel.startRecording()` the order is now
`rec.start()` → `render.setEncoderSurfaces(rec.portraitSurface, rec.landscapeSurface)` →
`render.clock = rec`. `VideoEncoder` creates its input surface synchronously, so both the 9:16 and
16:9 encoders now receive every frame, both muxers start, and both files finalize together
(`IS_PENDING` cleared) when you stop. The mic-failure video-only fallback still applies.

**Verify:** record ~10s in Single Lens → two playable files in `Movies/TwinTake/<project>/`
(`_P` 1080×1920, `_L` 1920×1080), both with audio.

## 2. Rotation — correct math + a per-phone calibration

I re-derived the transform against the SurfaceTexture buffer flip and grafika: for a standard
Camera2 rear sensor (`sensorOrientation = 90`) the 90° clockwise rotation is correct and the image
is upright. A 90° offset on a specific phone means that phone's HAL pre-rotates the buffer.

Rather than guess and break other phones, there's now a calibration:
**Settings → Preview & video rotation → Auto / +90° / +180° / +270°.** It applies to the live
preview *and* both recordings. If your phone still looks sideways, pick the offset that makes it
upright — it sticks across sessions.

## 3. ContentCam-style dual viewfinder

Replaced the old "full sensor + framing guides" with **two live previews that show exactly what
each file will contain**:

- **Single Lens:** 9:16 panel stacked above the 16:9 panel.
- **Front/Back:** Back | Front side by side.
- Rounded panels with a hairline border that turns **red while recording**, a small format label,
  and per-panel grid/crosshair/level guides (Compose-only — never burned into the video).
- Pinch-to-zoom and tap-to-focus on the panels; the tap is mapped through that panel's crop and
  output rotation so focus lands where you tapped.

## 4. Front/Back is now two real files

Previously Front/Back composited a picture-in-picture into both files. Now it records **two
separate upright 9:16 files** — Back (`_P`) and Front (`_L`) — matching the side-by-side reference.
Both cameras always record in this mode (even if you'd switched the landscape output off), HD/30
is enforced on hardware that needs it, and the review screen labels them **Back / Front**.

## 5. Also fixed

- **Landscape "Off" persistence:** turning the landscape file off no longer silently reverts to HD
  on the next launch (the decoder confused the stored `OFF` value with a missing key).

## Re-test checklist on your phone

1. Install the new `TwinTake-debug-apk` from the latest Actions run.
2. Single Lens, record 10s → confirm **both** files appear and play, with audio.
3. If the preview/files are sideways → Settings → Preview & video rotation → pick the upright offset.
4. Front/Back (on a supporting phone) → two upright files, side-by-side review.
5. Landscape Off → only the 9:16 file; restart the app → it stays off.

## Honest limits

- The rotation calibration is manual per device; auto-detecting pre-rotated HAL buffers is a
  possible future improvement.
- Front/Back still requires a phone that declares concurrent camera support (API 30+); otherwise
  it falls back to Single Lens with a one-line reason.
- MP4 can't be finalized after a hard process crash; orphaned pending items are cleaned on launch.
