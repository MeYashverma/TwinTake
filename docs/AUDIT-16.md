# TwinTake — Iteration 16 Audit & Delivery

**Fix 4K Recording & Rebuild the Zoom Guide Map Properly**

Branch `arena/d15cba90-twintake` · base `8e487ae` · previous HEAD `dbdbc29` (Iter-15) · PR **#2 (OPEN, not merged)**

> **Verification status — read first.** This sandbox has **no Android device or emulator** and no
> Android SDK/Gradle. Everything below is verified by (a) local Kotlin compilation of the
> `domain/camera/gl/record` modules, (b) **153** pure-domain unit tests, and (c) CI run **46893824266**
> (authoritative for `ui/` + `data/` and the APK). **No physical-device verification was performed.**
> Every hardware-dependent claim is marked **[needs device]**. Per the user's explicit instruction,
> **green CI ≠ done**: Iteration 16 is NOT declared complete until the device checklist in
> `docs/TESTING.md` passes on a real phone. The two device screenshots supplied this iteration are the
> starting evidence, not a re-verification of the fix.

---

## 1 · Root causes (re-investigated from scratch — Iter-15 hypotheses NOT trusted)

### P1 — 4K opening fast-forward / skipped  `[root cause revised]`
Iter-15 attributed this to a **PTS-labeling offset** (first video PTS large, audio near 0) and fixed it
by re-anchoring the origin to the first written video frame + trimming the audio lead-in. The user
correctly objected: **shifting a late first frame to PTS 0 does not recover the missing frames, and
trimming the audio lead can hide the offset while shortening the take.**

Re-reading the full startup path (`CameraViewModel.startRecording` → `DualRecorder.start` →
`VideoEncoder` init → `RenderThread.drawFrame` → `eglSwapBuffers` → `Muxer.writeSample`) gives a
different, deeper cause:

- The GL thread renders each camera frame to the **encoder input surfaces** with `eglSwapBuffers`.
  At 4K the **first keyframe is expensive** (codec initialization + a large I-frame). While it is being
  produced, the encoder's **input BufferQueue fills**, and `eglSwapBuffers` **blocks the GL thread**.
- While the GL thread is blocked, camera frames keep arriving; `SurfaceTexture.updateTexImage()`
  latches only the **latest** frame, so the intermediate frames are **dropped**. The first frame that
  actually reaches the muxer is therefore **late** — the opening of the take is genuinely lost.
- The Iter-15 PTS re-anchor then relabels that late start as 0 and trims the audio that preceded it.
  That makes A/V *line up*, but it **cannot restore the dropped opening** — it conceals it.

So the real problem is **encoder warm-up backpressure dropping opening frames**, not merely a
timestamp offset. The fix must reduce the warm-up so frames are not lost, and **measure** what remains.

### P2 — guide map rejected three times  `[architecture, not cosmetics]`
Iter-13 (size-only centered box), Iter-14 (invented gyro center), Iter-15 (correct `effectiveCrop`
math but **visually useless**): it was drawn as an **inset inside the main SurfaceView** (`drawTracker`),
with a faint translucent rectangle, a dominating grid, no visible yellow frame, and it overlapped the
level readout. The math was right; the **presentation and rendering architecture** were wrong.

### P3 — black hard corners on every rounded floating preview  `[GL/composition, not Compose clip]`
Confirmed in **both** supplied screenshots (38× HD60 PiP, and 4K30 **1×** 16:9 mini in Single Lens — so
it is layout-wide, not zoom-specific). Code-level cause:

- The mini (slot B) is a `TextureView` with `clipToOutline`, but the GL clears to **opaque black**
  (`glClearColor(0,0,0,1)`). The outline clip leaves those **cleared opaque-black pixels** in the
  corner wedges → black corners. The main preview is a `SurfaceView` composited **below** the app
  window; for the corners to reveal it they must be **genuinely transparent (alpha-0)**, which an
  opaque-black clear never produces. Compose/`ViewOutlineProvider` clipping alone cannot fix this.

### P4 — interface
The guide map overlapped the level readout and competed with the PiP mini; a decorative grid dominated
it. Needs repositioning + de-cluttering, not a full redesign.

---

## 2 · Pipeline changes (what actually changed in code)

**P1 — reduce warm-up + measure (never hide):**
- `VideoEncoder` init adds low-latency keys: `KEY_PRIORITY=0` (realtime), `KEY_LATENCY=1`,
  `KEY_MAX_B_FRAMES=0` (no reorder delay), and `KEY_LOW_LATENCY=1` (API 30+, `runCatching`). These
  minimize encoder buffering so the first frame flows ASAP and fewer opening frames are lost.
- `RenderThread.scheduleDraw()` **coalesces** camera-frame bursts into a single pending GL draw
  (`AtomicBoolean`): a slow 4K swap cannot queue many redundant draws; the pending draw always consumes
  the **latest** frame. At 1080p (fast draws) this is a no-op — one draw per frame, no pacing change.
- **Diagnostics (tag `TwinTakeRec`)** now report the truth instead of concealing it:
  `REC start` (config + startNs), `first video frame delayMs` (record-button → first encodable frame),
  first-90 per-frame `dUs` + a `first90 intervals min/max/avg/irregular` summary, GL sensor-gap
  **drop counts** (`GL drop ~N frames …`), `encoder first out … sinceDrainMs` (warm-up), muxer origin
  shift + `audioLeadDrops`, `audio start` + `first audio ptsUs`, and a `REC stop durationMs /
  videoFrames / expected~ / glConsumed / glDropped` summary.
- The Iter-15 `PtsAnchor` re-anchor is **kept as a sync safety-net** (it becomes a ~0 shift when the
  first frame is prompt), but the origin shift and any audio lead trim are **logged**, so nothing is
  silently discarded.

**P2 — dedicated guide-map window:** new `previewC` `WindowSurface` + `RenderThread.drawGuideMap`,
`setPreviewSurfaceC`, `CameraViewModel.attachPreviewC` / `tapGuideMap` / `dragGuide` /
`toggleGuideExpanded` / `resetGuide`, `CameraScreen.GuideMapWindow` (a third `TextureView`),
`GuideMap.maxPan/clampPan`, and `RenderParams.panX/panY/fps`. The old in-main `drawTracker` and the
`ZoomTrackerFrame` black-sliver overlay are **removed**.

**P3 — GL rounding:** `FrameProgram` rounded SDF rewritten to **window space** (`gl_FragCoord` +
`uResolution` + `uRadius` in pixels → circular corners at any aspect, independent of the cover
viewport overflow). Floating windows (`previewB` mini, `previewC` map) clear **transparent** and draw
with `rounded=true`; discarded corner fragments keep **alpha-0**. `clipToOutline` removed from the mini
TextureView. `RenderThread.setOverlayRadii` + `CameraViewModel.setOverlayRadii` keep the GL radius equal
to the Compose border stroke.

---

## 3 · Before / after timestamps  `[schematic — needs device]`

The mechanism is established from code; **real numbers must come from a device** (`adb logcat -s
TwinTakeRec`). Illustrative, **not measured**:

```
BEFORE (4K warm-up blocks GL; opening frames dropped; Iter-15 anchor relabels the late start):
  record button pressed ............ t = 0 ms
  first frame actually encoded ..... t ≈ 1500–2500 ms   (opening LOST)
  muxer origin shift ............... ≈ 1500–2500 ms      (relabelled to 0)
  audio lead trimmed ............... ≈ 1500–2500 ms      (silently dropped)
  => file "starts at 0" but the first ~2 s of real motion never existed in the file.

AFTER (low-latency encoder + coalescing; first frame prompt; drops measured):
  record button pressed ............ t = 0 ms
  first video frame delayMs ........ ≈ 33 ms (≈1 frame period)   [needs device confirmation]
  glDropped over a 10 s take ....... ≈ 0                          [needs device confirmation]
  origin shift / audioLeadDrops .... ≈ 0                          (nothing to trim)
  => continuous motion from frame 1; genuine drops REPORTED if any remain.
```

## 4 · First-5-s comparison  `[needs device]`
Mandatory device test (in `docs/TESTING.md`): record a **moving object immediately after pressing
Record**, 1080p30 vs 4K30 (and 60 variants), 10 s each. `ffprobe` the **first 5 s, middle, last 5 s**
frame-by-frame; compare actual vs expected frame count (10 s @30 fps ≈ 300). Acceptance: continuous
motion from frame 1, `videoFrames ≈ expected`, `glDropped ≈ 0`, `audioLeadDrops ≈ 0`, correct duration,
A/V in sync. **If 4K still drops, the numbers are recorded and the fix is NOT claimed.**

---

## 5 · Guide-map architecture
A **third, independent floating window** (`previewC`), separate from the main `SurfaceView` (A) and the
16:9/front mini (B). It is a `TextureView` (`GuideMapWindow`) hosting its own EGL window; GL renders the
wide overview + yellow rectangle into it. It is **never recorded**, never an inset in the main view, and
fully decoupled from Front/Back PiP state/texture/aspect/clipping. Shown only at ≥15× in Single Lens
(`trackerActive && !frontReady`); hidden otherwise (GPU saved). Default upper-left, clear of the
middle-right PiP mini and the zoom bar below the stage.

## 6 · Overview generation (genuinely wide)
While the map is active the ViewModel **pins hardware zoom at its minimum** and carries the zoom
**digitally** on the same camera texture (`ZoomSplit`), so the single texture **is** the widest live
feed. `drawGuideMap` draws it with `glScale=1`, no warp/pan, cover-fit to the map window. The map window
is sized to the **upright full-feed aspect** (`guideMapAspect`, computed from the real sensor size +
effective rotation incl. baked-rotation HALs), so the cover-fit is a **no-op** and the **whole wide
scene** is shown — not the zoomed crop, not a second camera stream (none was needed; proven from the
code path). The recording pipeline is untouched.

## 7 · Rectangle math (the exact final sampling transform)
`GuideMap.effectiveCrop` derives the yellow rectangle from the **same sampler chain** the renderer
uses: guard inset → digital zoom (`glScale`) → EIS warp **+ intentional pan** → horizon roll (AABB) →
cover-clip (primary window aspect + overscan) → overview cover-fit. It **shrinks with zoom** and
**moves with the real crop** (pan + EIS), never a centered `1/zoom` box and **never an invented gyro
offset**. A visibility floor (12% of the map width, aspect-preserving) keeps it legible at 100× where
the true crop is sub-pixel; a small center marker shows the precise aim point. Bold yellow frame
(`1.0, 0.92, 0.10`) with a dark outline for contrast on bright and dark scenes. No grid.

## 8 · Positional-alignment proof  `[math + needs device]`
- The rectangle uses `mainAspect` captured from the **actual primary preview window** each frame, and
  the **same** `guardInset`/`overscan`/`warpX/warpY` (incl. pan) as `drawCoverClip`, so it reflects the
  exact visible framing.
- Tap-to-recenter is exact because the map aspect == full-feed aspect (cover-fit no-op): a tap at
  window-normalized `(fx, fy)` maps **linearly** to an upright pan `(fx−0.5, 0.5−fy)`, clamped to
  `GuideMap.maxPan(zoom) = 0.5 − 0.5/zoom − 0.10`. The clamp guarantees the crop edge never passes the
  guarded feed edge (0.9 for a 0.10 guard) — **panning never exposes black** (unit-tested:
  `pannedCropStaysInsideGuardedFeed`). The same pan drives the **recorded** crop (WYSIWYG).
- Device proof required: at 30/50/100×, pan/tilt — the scene moves under the rectangle and the rectangle
  stays aligned with the main view; tap a landmark and confirm the crop recenters there.

## 9 · Before / after screenshots  `[needs device]`
- **Before (supplied):** `image-1.png` (38× HD60) — PiP black corners + faint grid map overlapping the
  level; `Screenshot_2026-12-02-14-55-49-72…jpg` (4K30 1×) — 16:9 mini with black hard corners.
- **After:** must be captured on device per the checklist (rounded corners revealing the main feed;
  bold yellow rectangle on a clean wide overview). **Not available in this sandbox.**

## 10 · Clipping fix
Window-space rounded-rect SDF in `FrameProgram` (`gl_FragCoord` + `uResolution` + pixel radius) with a
**transparent clear** for floating windows. Discarded corner fragments are **alpha-0**, so the
`TextureView` (`isOpaque=false`) genuinely reveals the main `SurfaceView` through the window's
transparent hole — never black wedges. `clipToOutline` (which clipped over opaque black) is removed;
the dead `ZoomTrackerFrame` black-sliver overlay is removed. In **Split**, panels are square (radius 0,
opaque) on the black stage — no floating-corner case. Applies to Single Lens + Front/Back mini and the
guide map, all aspects/orientations.

## 11 · Performance
- Main view stays a **SurfaceView** (lowest latency). Only the mini + map are TextureViews.
- Guide map drawn **only when active** (≥15×, Single Lens); one extra full-screen quad + a few solid
  rects per frame — negligible GPU; **no per-frame allocations** (rects reuse the program/quad).
- `scheduleDraw` coalescing **reduces** redundant GL work at 4K; no-op at 1080p.
- Low-latency encoder keys reduce buffering (no quality/bitrate change; B-frames were already absent in
  the realtime path). **No new camera stream, no session restarts** for the map. Battery/latency impact
  must be confirmed on device **[needs device]**.

## 12 · Tests
- **153 domain tests pass** locally and on CI (was 149). New: `GuideMapTest` +4
  (`maxPanZeroAt1x`, `maxPanGrowsWithZoom`, `clampPanBoundsSymmetric`,
  `pannedCropStaysInsideGuardedFeed`). All prior suites (crop, EIS, format, zoom, audio-clock,
  start-sync, level, PiP, aspects) still pass — no regression in the pure logic.
- These tests prove the **math**, not the on-device rendering/timing. **They are not acceptance.**

## 13 · Device verification  `[mandatory — not performed here]`
No device/emulator in this sandbox. The exact procedure is in `docs/TESTING.md` → "Iteration 16 device
checklist" (P1 moving-object start + ffprobe first/middle/last 5 s + the full `TwinTakeRec` log set;
P2 map tracking/tap/drag/expand at 30/50/100× + rotation + camera switch; P3 the corner matrix incl.
the two failing screenshots; P4 regression). **Iteration 16 is complete only when these pass.**

## 14 · Limitations (honest)
- **No device here:** 4K opening timing, drop counts, guide-map tracking/alignment, corner clipping,
  TextureView latency, and battery impact are all **[needs device]**. The §3 table is a **schematic**.
- The P1 fix is a **hypothesis-driven mitigation** (low-latency warm-up). If device logs still show a
  large `first video frame delayMs` or `glDropped > 0` at 4K, the cause is not fully resolved and must
  be revisited — it is **not** claimed fixed by compilation.
- Tap-to-recenter assumes the map aspect == full-feed aspect (guaranteed by `guideMapAspect`); on a
  baked-rotation HAL the aspect is computed from the effective rotation, so it still holds. The yellow
  rectangle is correct for any overview aspect regardless.
- TextureView mini/map may add slight preview latency vs SurfaceView; verify on device.
- Unchanged physical limits: horizon lock ±~11.3°, Front/Back HD ≤30, ~10% edge-guard overscan, MP4
  crash-unfinalizable, HEVC gated on 4K support.

## 15 · Modified / new files
- **gl:** `RenderThread.kt` (previewC, drawGuideMap, coalescing, drop stats, GL rounding, pan),
  `Shaders.kt` (window-space SDF + uResolution), `RenderParams.kt` (fps/panX/panY)
- **record:** `VideoEncoder.kt` (low-latency keys), `DualRecorder.kt` (startup/interval/stop
  diagnostics + GL stats), `AudioCapture.kt` (audio-start/first-pts logs)
- **domain:** `GuideMap.kt` (maxPan/clampPan)
- **ui:** `CameraScreen.kt` (GuideMapWindow, guideMapGeo, GL-radius wiring, removed clipToOutline +
  ZoomTrackerFrame call), `CameraViewModel.kt` (attachPreviewC, tap/drag/expand/reset, pan clamp,
  guideMapAspect, setOverlayRadii, frame-stats wiring), `CameraUiState.kt` (guide state),
  `components/Overlays.kt` (removed ZoomTrackerFrame)
- **tests:** `GuideMapTest.kt` (+4)
- **docs:** `AUDIT-16.md` (this), `TESTING.md` (153 + Iter-16 checklist), `.claude/napkin.md`

## 16 · Final hash + PR
- Code commit **`7e8127d`** on `arena/d15cba90-twintake` (docs commit follows).
- **CI run 46893824266 → SUCCESS** (`Build & Test`, `set -o pipefail`): `assembleDebug` +
  `testDebugUnitTest` both green, "Surface compile errors" step **skipped** (no compile errors), so
  every `ui/` change compiled and **all 153 tests passed on CI**. Local harness: **153/153**.
- **PR #2 remains OPEN. Nothing merged, released, or branch-deleted.**

> **Bottom line:** the guide map is rebuilt as a real floating wide overview with a correct, prominent
> yellow rectangle; the black corners are fixed at the GL/composition level; the 4K opening is
> addressed at the warm-up/backpressure level and is now fully instrumented to report genuine drops.
> **All three remain [needs device] for final acceptance — this iteration is delivered, not verified.**