# TwinTake — Device batch 10 (wider 16:9 FOV + larger Split top box)

Branch `arena/104fffab-twintake`, commit `86c0c21`. CI run **46844284642**: **95/95 unit tests**, full app
compiled, `TwinTake-debug-apk` artifact produced. Device retest required (no device/emulator here).

Proportions are confirmed fixed (squares stay square in both views). This batch adjusts **framing** to
match ContentCam, without touching the now-proven viewport-clip mechanism that guarantees no distortion.

---

## 1. Wider 16:9 landscape view (full horizontal FOV, not cropped from inside 9:16)

**Before:** the 16:9 preview rendered the narrow 9:16 crop and clipped top/bottom, so it looked zoomed-in
(only the portrait's width).

**Now:** `RenderThread.drawLandscapeCrop` renders the **FULL sensor frame upright** — the camera's wide
horizontal view (more to the left and right, ContentCam-style) — using the **same guaranteed
viewport-clip mechanism**:
- A virtual viewport is sized to the **full upright frame's aspect** (`screenAspect`, reliable because the
  9:16 main provably renders correct proportions with the same rotation).
- That virtual viewport overflows the 16:9 window on the longer axis; GL clips the overflow → a true
  center crop. Because the viewport aspect matches the content, **nothing is stretched** (squares stay
  squares) — it just shows more horizontal scene.
- The 9:16 preview keeps its taller vertical framing; the 16:9 now uses the full wider horizontal FOV
  (e.g. the full sensor height on screen vs the 9:16 crop's narrower width).
- WYSIWYG: the 16:9 **encoder** uses the same path, so the saved file matches the wider preview.

The crop is still distortion-proof (viewport + clip, no UV scaling); only the *source region* widened from
the portrait crop to the full frame.

## 2. Larger 9:16 top box in Split View

`stackedGeo` redesigned to match ContentCam's split:
- The **bottom 16:9 box is full width** (capped at 38% of the stage height so it never crowds the top).
- The **top 9:16 box fills ALL the remaining height** above it — taller/larger than before, with no empty
  space above the 16:9 box.
- Both stay centered; the top keeps the majority of the stage.

---

## Tests & verification
- **95/95** domain tests pass (+1 `CropGeometry`: the full upright frame is wider than the portrait crop,
  documenting the wider-FOV guarantee). The viewport-clip / aspect helpers are unchanged.
- Local framework harness compiles `domain/camera/gl/record` cleanly; `ui/` is CI-compiled.
- **Device retest checklist:**
  1. 16:9 mini + Split bottom box → shows **more left/right** than the 9:16 (wider scene), squares still
     true squares (no squash). 9:16 keeps the tall framing.
  2. Split View → the top 9:16 box is **taller/larger**, filling the space above the full-width 16:9 box.
  3. Record 16:9 → the saved file matches the wider preview.

## Limits / notes
- With stabilization on, the 16:9 retains the ~12% EIS overscan margin (so the very edges are reserved for
  the warp); the horizontal FOV is still substantially wider than the 9:16 crop.
- The wider FOV is bounded by the camera stream's actual sensor rectangle — it shows the full available
  horizontal view, not beyond the lens.