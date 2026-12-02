# TwinTake — Device bug batch 9 (16:9 squash via viewport-clip + visible zoom reticle)

Branch `arena/104fffab-twintake`, commit `5e97d8a`. CI run **46840382398**: **94/94 unit tests**, full app
compiled, `TwinTake-debug-apk` artifact produced. Device retest required (no device/emulator here).

The square-grid test was the decisive clue: in 9:16 squares are true squares, but in 16:9 the **entire
vertical height** was still compressed into the short box (squares → flat rectangles). That means the
crop simply wasn't taking effect on-device — every aspect-*computation* approach (batches 5/7/8) kept
mismatching the device's actual rendering. So this batch removes aspect computation from the 16:9 path
entirely.

---

## 1. 16:9 preview — guaranteed-undistorted viewport-clip crop

**New mechanism (`RenderThread.drawLandscapeCrop`):** render the **exact same content as the
proven-correct 9:16 main** (`portraitCrop` + `rotationPortrait` + the same zoom/EIS transform) into a
**9:16 virtual viewport** that is *taller* than the 16:9 window, centered vertically. OpenGL clips the
rendering to the window's surface bounds, so only the **center horizontal band** is visible — a genuine
**top/bottom crop**, not a squeeze.

Why this **cannot** squash:
- The virtual viewport has the **same 9:16 aspect** the main preview renders into. Whatever makes the
  main show true squares makes this show true squares — it's literally the same rendering.
- Clipping a correctly-proportioned image to a shorter window preserves proportions exactly. A square
  grid stays a perfect square grid in both 9:16 and 16:9.
- **No aspect math, no rotation-parity guess, no UV scaling** — just viewport geometry + GL clipping, so
  there is nothing left to mismatch on a peculiar HAL.

Applied to the **16:9 preview mini, the Stacked Split bottom box, AND the 16:9 encoder** (WYSIWYG — the
saved file matches the preview). The view is a natural horizontal center-crop of the scene with the same
horizontal framing as the portrait, exactly the "crop the top and bottom" behavior requested.

## 2. Zoom mini viewfinder reticle at 30x–100x — now clearly visible

The previous reticle used the literal zoomed-region size (`1/zoom`), which is only **a few pixels** at
30x–100x — effectively invisible. Replaced with a **clearly visible bright-yellow framing box** plus a
**center crosshair**:
- Size shrinks as zoom rises (`1/sqrt(zoom)` with a generous floor), so it's smaller at 100x than at 15x
  but always **≥ 20 px** with **3–5 px** high-contrast edges.
- Centered in the wide-feed mini, with a crosshair marking the exact aim point.
- Preview-only (GL-drawn on the main view), never recorded.

---

## Tests & verification
- **94/94** domain tests pass (geometry helpers unchanged; the 16:9 path is now pure GL viewport math).
- Local framework harness compiles `domain/camera/gl/record` cleanly; `ui/` is CI-compiled.
- **Device retest checklist (square grid):**
  1. Point at a square grid. 9:16 main → true squares. 16:9 mini **and** Split bottom box → **true
     squares** (top/bottom cropped, never flattened). Toggle PiP↔Split → still square.
  2. Zoom to 30x and 100x → a clear yellow framing box + crosshair is visible in the top-right wide
     mini, smaller at 100x than at 30x.
  3. Record 16:9 → the saved file shows the same undistorted center-crop.

## Limits / notes
- The 16:9 view shares the portrait's horizontal framing and crops top/bottom (the requested behavior).
  It is no longer the wider full-sensor-width landscape FOV from earlier batches — that wider framing was
  the source of the on-device distortion; this trades it for a guaranteed-correct center crop.
- If a wider 16:9 FOV is wanted later, it can be reintroduced carefully, but only with on-device
  verification of the crop math.