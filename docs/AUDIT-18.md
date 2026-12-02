# TwinTake — Iteration 18 Audit & Delivery

**4K fast-path + compact top status + compact Styles tuner + moving zoom ring with haptics**

Branch `arena/d15cba90-twintake` · base `8e487ae` · previous HEAD `eef0e04` (Iter-17) · PR **#2 (OPEN, not merged)**

> **Verification status — read first.** No Android device/emulator, no SDK/Gradle in this sandbox.
> Verified by (a) local Kotlin compile of `domain/camera/gl/record`, (b) **168** domain unit tests, and
> (c) CI run **46907214772** (authoritative for `ui/` + APK; compile-error step skipped, all tests green).
> **No physical-device verification.** Hardware/visual claims are **[needs device]**. Green CI ≠ done.

---

## The four reported issues → what changed

### 1 · 4K recording still problematic  `[mitigation — needs device]`
Two contained, low-risk changes (no risky multi-context refactor):
- **Offscreen-target fast path:** the graded/zoomed upright back crop is rendered **once** per frame to
  a `FrameTarget` (FBO), then **cheap-blitted** (`BlitProgram`, single sampler2D sample, no sharpen/grade)
  to **both encoders**. This halves the expensive external-OES sampling + unsharp/grade passes at 4K
  (previously each encoder re-sampled the camera texture with the full effect chain). Previews stay on
  the proven direct path, so the live view can never be broken by the FBO. If the FBO/blit is unavailable
  the renderer **falls back to direct draws** — recording never breaks.
- **Previews before encoders:** the live viewfinder now updates *before* any (possibly blocking) 4K
  encoder swap, so pressing Record never stalls the preview.
- Retained: low-latency encoder keys, operating-rate hint, immediate sync frame, coalescing, and the full
  `TwinTakeRec` diagnostic set. **This is a throughput mitigation, not a proven fix.** Acceptance requires
  the device log set (first-frame delay ≈ 1 period, `glDropped ≈ 0`, `videoFrames ≈ expected`). If 4K still
  drops, the next step is a dedicated encoder thread with a shared EGL context (full decoupling).

### 2 · Photographic Styles too big  `[fixed — needs device look]`
`StylesSheet` rebuilt **compact**: small 2D dot pad (120dp) + thin undertone slider (22dp) + a compact
preset strip, in a tight glass panel seated low (bottom 118dp) so it no longer covers the viewfinder.
Header reduced to the current preset name + a small close button. Matches the iOS reference proportions.

### 3 · Zoom ring should move, with haptics  `[fixed — needs device feel]`
`ArcZoomSlider` inverted: the **tick ring now scrolls** along the fixed concave arc under a **fixed centre
indicator** (physical-dial feel). Dragging moves the ring with the finger (drag left = zoom in). A haptic
tick fires whenever a major division crosses the centre (covers drag, presets, pinch). Geometry still
pure in `ArcZoomMath`.

### 4 · Top quality button too big  `[fixed — needs device look]`
The wide "HD RES 30 FPS" pill is replaced by **compact glass badges** (resolution + fps) with a small
dropdown caret — icon-indicator style per the reference. Tapping opens the format drawer. Frees
horizontal space in the top bar.

## Tests
**168 pass** locally + CI (unchanged — this iteration is GL/UI, no new pure-domain logic; the arc math and
styles grade remain covered by `ArcZoomMathTest` / `PhotographicStyleTest`).

## Limitations (honest)
- No device: 4K timing, FBO correctness/orientation, ring feel/haptics, compact layouts all **[needs device]**.
- The FBO path is single-threaded; it reduces GPU cost but does not fully decouple encoder blocking. If
  device logs still show opening drops, implement the shared-context encoder thread next.
- FBO orientation/cover-clip must be confirmed on device (a wrong flip would show in the RECORDING only;
  previews are unaffected and act as the visual reference).

## Modified / new files
- **gl (new):** `FrameTarget.kt`; `Shaders.kt` (+`BlitProgram`); `RenderThread.kt` (FBO fast path, previews-first)
- **ui/components:** `ArcZoomSlider.kt` (moving ring + haptics)
- **ui/camera/components:** `TopBar.kt` (compact badges), `StylesSheet.kt` (compact)
- **ui/camera:** `CameraScreen.kt` (styles sheet position)
- **docs:** `AUDIT-18.md`, `TESTING.md`, `.claude/napkin.md`, `ARCHITECTURE.md`

## Commits & PR
- Code **`cfc3f67`**; CI **46907214772 → SUCCESS** (assembleDebug + testDebugUnitTest, pipefail; 168 tests).
- **PR #2 remains OPEN. Nothing merged, released, or branch-deleted.**

> Delivered, not verified. Run the Iteration-18 device checklist (especially the 4K log capture and the
> recording-vs-preview orientation check) before acceptance.