# TwinTake — Iteration 14: Audio, Dynamic Zoom Viewfinder, Record-Start Lag, Slider Direction

Branch `arena/d15cba90-twintake` (PR #2, kept open). Continues from `d79dddd` / AUDIT-13.
Verification legend: [unit] domain test local+CI; [compile] framework local / full app CI; [device] needs
physical retest (NOT available in this sandbox — nothing here is claimed device-verified).

## P1 — Missing audio (CRITICAL)
**Root cause:** video PTS comes from camera **sensor timestamps**; audio PTS used `System.nanoTime()`. On
devices with `SENSOR_INFO_TIMESTAMP_SOURCE = REALTIME` (boottime), `audioNs - t0Ns` is negative, so
`DualRecorder.audioPtsUs` returned null and **no audio samples were ever written** — the AAC track existed
but was silent. (Pause/elapsed also mixed the two clocks.)
**Fix:**
- `CapabilityProbe` reads the timestamp source → `LensCapabilities.timestampRealtime`.
- `DualRecorder.nowNs()` = `elapsedRealtimeNanos()` for REALTIME else `nanoTime()`; used for audio PTS,
  pause offsets and elapsed so **one clock** drives audio+video. Passed into `AudioCapture(clockNs)`.
- `AudioCapture` tries CAMCORDER→MIC × stereo→mono and **verifies `RECORDSTATE_RECORDING`**; on failure it
  reports a meaningful error and records video-only (never silently claims audio).
- The shared encoded `ByteBuffer` is **re-positioned per muxer** so BOTH portrait and landscape receive every
  AAC sample (previously the second muxer could read 0 bytes → one silent file).
**Pipeline (unchanged architecture):** AudioRecord PCM → metering + AAC-LC 48kHz (stereo/mono) 192kbps →
encoded frames distributed to both `Muxer`s; each muxer starts only after video+audio tracks are added; EOS
drain on stop. Audio encoded once, shared to both outputs (no duplicate mic/encoder).
**Evidence / sync:** [compile+unit] only here. On-device verification REQUIRED: record 15s speaking + clap at
start/end, play BOTH files, confirm audible speech and clap alignment; repeat with pause/resume and varied
res/fps; inspect with ffprobe/MediaInfo (audio stream AAC, correct duration, non-silent, A/V aligned).

## P2 — Dynamic zoom mini-viewfinder
**Root cause of "worse" tracker:** the wide inset was drawn from `backTex`, but with hardware zoom active the
feed is already zoomed (not wide), and the box was fixed-center 1/zoom.
**Fix:** in the tracker range (≥15x) keep the sensor feed **wide** (hardware at min; zoom carried digitally in
GL) so one texture gives a genuine live wide overview + zoomed primary (total zoom unchanged → continuous
primary). The rectangle = `ZoomModel.trackerRect(zoom, centerX, centerY, primaryAspect)`: true 1/zoom size
(floored for legibility), **primary 9:16 aspect**, centered at the **effective crop center** (0.5 + EIS/pan
warp) clamped inside the wide frame → it **moves** with stabilization/pan and **shrinks** with zoom. Dark halo
+ yellow border + center crosshair + rounded Compose frame; reuses the existing texture (no extra stream).
**Note:** with a live wide feed, pure optical pan moves both views together (box centered) which is
geometrically correct; positional movement is driven by the real EIS/pan crop offset. [unit+compile]; device
retest required (zoom 5/10/15/30/50, pan, tilt, rotate, flip).

## P3 — Initial 4K record lag
**Root cause:** `startRecording` performed MediaStore inserts + two 4K `MediaCodec` encoder/input-surface
creation + `AudioRecord` + AAC + muxer init **on the main thread**.
**Fix:** the whole init runs on `Dispatchers.IO`; the UI thread is free so Record responds without freezing the
preview; camera is not restarted; GL/shaders already initialized once at startup (reused). Added logcat
instrumentation (`TwinTakeRec`: handles / encoders+audio / total ms) to measure 1080p30/60 vs 4K30/60 on device.
[compile]; before/after numbers must be captured on hardware (not measurable here).

## P4 — Manual slider direction
**Root cause:** fixed center needle with a tick ruler that shifted opposite the finger (value increased on
right-drag but the ruler moved left).
**Fix:** `DialSlider` is now a conventional slider — static ruler + **moving thumb** + filled track; drag right
→ value up AND thumb right; left → down. Same mapping drives the camera value (no visual-only inversion).
`rememberUpdatedState` responsiveness retained; haptic on drag start; applies to EV/Temp/Tint/ISO/Shutter/Blur/
Focus. [compile]; device feel retest required.

## P5 — Regression/reliability
Retained AUDIT-13 guards (STOPPING race, storage auto-stop). Audio dual-muxer buffer + clock fixes remove the
silent-file and drift-on-REALTIME regressions; pause/resume now on one clock. Tracker clamped inside the wide
frame after orientation/aspect changes (rect derived from primary aspect + clamped center).

## Tests / build
+4 `ZoomTrackerRect` tests → **120/120** local; existing 116 retained. Framework compiles vs android-35; full
Compose app + tests green in CI (branch run). No physical device here.

## Remaining limitations
Audio audibility/sync, tracker positional feel, 4K start timings, and slider feel all require on-device
confirmation (checklist in docs/TESTING.md). REALTIME vs UNKNOWN clock handled; exotic HAL timestamp sources
may still need tuning. Encoder per-orientation 4K60 relies on the landscape probe.