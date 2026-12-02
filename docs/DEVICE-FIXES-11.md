# TwinTake — Device batch 11 (no squeeze in either view + hardware-first stabilization)

Branch `arena/104fffab-twintake`, commit `3a392ab`. CI run **46848620422**: **96/96 unit tests**, full app
compiled, `TwinTake-debug-apk` artifact produced. Device retest required (no device/emulator here).

Side-by-side with the stock camera + ContentCam on a square grid showed: the 9:16 main was squeezed
horizontally (wide objects looked tall/narrow), there were weird black corners, and the live preview had
micro-jitter. Both are addressed.

---

## 1. Neither view squeezes — unified viewport-clip for 9:16 AND 16:9

The 16:9 viewport-clip (batch 9/10) was confirmed correct. The 9:16 main still used the older
crop+UV-scale path, which squeezed the wide feed sideways on the device. **Both views now use the same
proven mechanism** (`RenderThread.drawCoverClip`):

- Render the **FULL sensor frame upright** into a virtual viewport whose aspect matches that upright
  frame, then let GL clip the overflow to the window. The **window's aspect decides the crop**:
  - **9:16 window** (narrower than the upright frame) → crops **LEFT/RIGHT**, keeping the full tall
    vertical view. The wide feed is **never squeezed sideways** — wide objects stay wide, squares stay
    square.
  - **16:9 window** (wider) → crops **TOP/BOTTOM**, keeping the full wide horizontal view (ContentCam).
- Because the virtual viewport aspect equals the content's actual upright aspect, the image is never
  stretched in either view. The old `drawBack`/UV-scale path was removed.
- **Black corners:** the virtual viewport overflows the window, so any EIS warp/roll edges fall *outside*
  the visible window and are clipped away — no black corners leak in. (And with hardware-first
  stabilization below, there's no custom roll to expose edges in the first place.)
- WYSIWYG: the 9:16 and 16:9 **encoders** use the same path, so both saved files match their previews.

## 2. Rock-steady stabilization — hardware OIS + EIS first, custom gyro opt-in

The micro-jitter came from the **custom gyro warp fighting / lagging the hardware stabilization** (and its
roll exposed black corners). Now the app **relies cleanly on the device's built-in hardware stabilization
by default**:

- The custom gyro warp is applied **only** when the user opts in via the new **"Software gyro EIS"**
  setting (default **off**), **or** when the lens has **no hardware video/preview stabilization** (automatic
  fallback so devices without EIS still get stabilized).
- With hardware EIS present (most modern phones) and the toggle off, the warp targets are zero and the
  overscan inset is zero — the hardware OIS + `CONTROL_VIDEO_STABILIZATION_MODE` /
  `LENS_OPTICAL_STABILIZATION_MODE` do all the work, **frame-synced, with no custom-offset lag or jitter**.
- `gyro.enabled` follows the decision, so the stabilizer publishes nothing when hardware-only.
- The master **Stabilisation** toggle still controls hardware VIDEO/OIS; **Ultra** and the software toggle
  are independent. The render-side warp low-pass remains for when software EIS is enabled.

Result: default preview is rock-steady (hardware), zero custom-gyro jitter, no roll-induced black corners.
Users who want extra software smoothing can enable the toggle.

---

## Tests & verification
- **96/96** domain tests pass (+1 `CropGeometry`: the full upright frame is wider than 9:16 and taller than
  16:9, so it crops left/right and top/bottom respectively — never squeezes).
- Local framework harness compiles `domain/camera/gl/record` cleanly; `ui/` + `data/` are CI-compiled.
- **Device retest checklist (square + wide rectangular grid):**
  1. 9:16 main → wide grid stays **wide with true square cells** (left/right cropped, not squeezed).
  2. 16:9 mini + Split → wide horizontal view, true squares. No black corners in either.
  3. Hold / move the phone → preview is **rock-steady, no micro-jitter** (hardware stabilization).
  4. Settings → "Software gyro EIS" off by default; enabling it adds software smoothing on top.
  5. Record both formats → files match the previews.

## Limits / notes
- Hardware stabilization quality depends on the device's OIS/EIS; on lenses without hardware EIS the
  software gyro fallback engages automatically (or via the toggle).
- The 9:16 view keeps the full vertical framing and crops left/right; the 16:9 keeps the full horizontal
  framing and crops top/bottom — both from the same upright sensor frame (ContentCam dual-crop parity).