# TwinTake — Device batch 12 (edge-to-edge 16:9 mini + no black under stabilization)

Branch `arena/104fffab-twintake`, commit `3fa9d8c`. CI run **46853386252**: **99/99 unit tests**, full app
compiled, `TwinTake-debug-apk` artifact produced. Device retest required (no device/emulator here).

Batch 11's proportions + wider 16:9 framing were confirmed correct on-device (ContentCam parity). Two
edge artifacts remained, both now fixed:
1. A solid **black vertical strip on the left edge** of the floating 16:9 PiP mini.
2. **Black borders/corners** peeking in when stabilization / horizon lock shifts or tilts the frame.

---

## Root cause

The unified cover-clip (`drawCoverClip`) renders the full upright frame into a virtual viewport that
**overflows the window on one axis only**:
- 9:16 window → overflows horizontally (crops left/right). Its *vertical* axis is exact.
- 16:9 window → overflows vertically (crops top/bottom). Its *horizontal* axis is **exact — zero headroom**.

So on the 16:9 mini:
- Any EIS translation (`eisDx`) or horizon **roll** shifts/tilts the image and exposes the cleared black
  buffer on the left/right and at the corners (the strip + wedges in the screenshot). The 9:16 main crops
  left/right, so it never showed them.
- The 16:9 view samples the **full sensor width**, which on many HALs includes optical-black / dummy
  **border columns** at the edges — a solid black strip even at rest.
- Horizon roll was clamped to a fixed **±15°**, but a 0.20 crop margin only absorbs **~11.3°**
  (`maxRotationForMargin`), so a full tilt peeked black corners.

## Fix

**`RenderThread.drawCoverClip` — edge guard (both axes):**
- `guardInset = max(eisInset, EisMath.EDGE_GUARD_INSET = 0.10)`: inset the sampled region so the sensor's
  border columns/rows are never sampled (the mini fills its rounded box **edge-to-edge**) and EIS warps
  stay inside the active array.
- `EisMath.coverOverscan(dx, dy, roll, aspect, inset)`: a **uniform** viewport scale `(1 + 2·exposure)`
  applied to **both** axes, where `exposure` covers the current warp translation + roll corner-sweep. The
  previously-exact axis now always has per-side headroom ≥ the warp, so **no black bar or corner on any
  edge**. With no custom warp (hardware-only stabilization) exposure is just a 1% rounding safety →
  overscan ≈ 1.02, so the wide framing is essentially unchanged.
- Uniform scale preserves the virtual-viewport aspect → **true 1:1 proportions kept** (no squeeze
  reintroduced). Encoders use the same path → recordings stay WYSIWYG.

**`GyroStabilizer` + `EisMath.rollCapacityDeg` — clamp roll to the margin:**
- Horizon/gyro roll is now clamped to `min(MAX_HORIZON_DEG, maxRotationForMargin(margin))` (~11.3° for the
  0.20 horizon margin) instead of a fixed ±15° that exceeded the margin. The tilted frame always covers
  the window — "clamp to the edges" rather than exposing them. The cover-clip overscan covers the rest.

Net effect: the 16:9 PiP mini shows live video **100% edge-to-edge** (no left/right/top/bottom black bar),
and stabilization/horizon-lock movement never peeks black borders or corners, in preview and recordings.

## Tests & verification
- **99/99** domain tests (+3 `EisMath`: `coverOverscan` ≈ unity at rest, grows with warp & roll and is
  bounded; `rollCapacityDeg` never exceeds the margin's absorption and reaches ±15° only for generous
  margins).
- Local framework harness compiles `domain/camera/gl/record` cleanly; `ui/` compiled by CI.
- **Device retest checklist:**
  1. Floating 16:9 mini → live grid fills the rounded box **edge-to-edge**, no black strip on the left
     (or any edge), no black corner wedges.
  2. Hold / move / tilt the phone (and enable horizon lock) → no black borders/corners peek in at any
     point; frame stays slightly zoomed/clamped instead.
  3. 9:16 main + 16:9 mini/Split still show **true squares** (proportions unchanged).
  4. Record both formats → files match previews, edge-to-edge.

## Limits / notes
- The edge guard adds a small (~10%) sampling overscan so sensor border columns are never visible; this
  is the "slightly zoomed" trade-off the user accepted for guaranteed edge-to-edge video. It is uniform,
  so proportions are untouched. `EDGE_GUARD_INSET` is a single tunable constant.
- Roll is limited to what the crop margin absorbs (~11.3° with horizon lock); beyond that the horizon
  indicator still shows true level but the correction clamps rather than exposing black.
- Hardware-first stabilization (batch 11) is unchanged: with hardware OIS+EIS and the software toggle off
  there is no custom warp, so overscan stays ~1.02 and the wide framing is preserved.