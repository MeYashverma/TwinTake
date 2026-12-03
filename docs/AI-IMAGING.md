# AI Imaging / Zoom Enhancement — technical design (Iteration 25, Priority 3)

**Status:** domain core **[implemented+tested]**; framework burst + enhancer **[implemented, needs device]**
(compiled on CI; photographic quality on the CPH2731 unverified). No physical-device verification or performance
numbers are claimed until measured on hardware.

> **REVISION after on-device feedback ("doesn't feel any better" at 5×+):** two root causes were fixed.
> **(1) No real detail to recover:** at 5×+ the HAL zooms+upscales the JPEG, so the burst frames were already
> soft. The burst now captures **full sensor** (`CameraEngine.applyFullSensorZoom`) and applies the zoom as a
> software crop (`glScale = 1/totalZoom`), so MFSR gets genuine subpixel detail. **(2) Too weak to see:** the old
> 0.35 box unsharp was replaced by `domain/DetailEnhance.kt` — multi-scale Gaussian unsharp + mid-tone clarity,
> stronger for Enhanced than Auto. Working budget 1200→1400px. *On-device quality still needs re-testing.*

## The honest distinction (what this is, and is not)
The brief forbids presenting sharpening as super-resolution, or generated texture as real photographic
information. So this feature is built on **classical multi-frame super-resolution (MFSR)** — the Google
Handheld Multi-Frame SR / Pixel Super Res Zoom approach — which recovers **measured** subpixel detail:

| Technique | What it does | TwinTake |
|---|---|---|
| Sharpening | Amplifies existing edges; adds no information. | Multi-scale Gaussian unsharp + mid-tone clarity (`DetailEnhance`), clearly labeled as sharpening/contrast. |
| Denoise | Averages noise across aligned frames (~√N). | Part of the robust merge. |
| Upscale | Interpolates one frame to more pixels; no new detail. | Only used to fill holes where no measurement landed. |
| Single-image neural SR | A network *hallucinates* plausible texture. | **Not used** (would risk presenting invented detail as real). |
| **Multi-frame SR** | Aligns a burst with subpixel offsets and reconstructs a finer grid from real samples. | **The core.** Every output sample comes from a measured input sample. |

OPPO's own Find X9 Pro disclosure is the precedent: 10–60× is "AI resolution enhancement", 60–120× is
on-device pixel-level reconstruction that the user can toggle off. We follow the same honesty: a real
computational pipeline, an explicit Off/Auto/Enhanced control, and the original always preserved.

## Pipeline (`photo/PhotoEnhancer.kt` over `domain/MultiFrameSR.kt`)
1. **Burst capture at FULL SENSOR.** At high zoom, `CameraEngine.capturePhoto` issues `captureBurst` of N
   requests (N from `EnhanceMode.recommendedFrames`, capped at 8) with **no hardware zoom** (`applyFullSensorZoom`),
   so each frame carries real sensor detail — a HAL-zoomed JPEG is already upscaled/soft. The zoom is applied as a
   software crop in step 2. Natural hand tremor supplies the subpixel offsets MFSR needs. RAW only on the first frame.
2. **Decode + upright + software zoom-crop** each frame (crop scale `1/totalZoom`) into a working region bounded
   to **≤1400px** long edge (memory/latency budget on an 8 GB device). All frames share orientation/zoom, so they register.
3. **Base selection.** Pick the sharpest frame by Laplacian variance (`MultiFrameSR.sharpness`); blurrier
   frames are still usable as offset samples but the sharpest anchors the reconstruction.
4. **Alignment.** Integer SAD search + 1D parabola subpixel refinement (`alignSubpixel`), computed on a
   half-resolution proxy for speed, then scaled back. Recovers fractional tremor shifts.
5. **Motion gate.** Per-frame alignment residuals → a scene-motion fraction. If too high, enhancement
   **declines** and the original is kept (avoids ghosting on moving subjects). AUTO also requires zoom ≥1.5×.
6. **Robust SR reconstruction.** `MultiFrameSR.reconstruct` splats each sample at its subpixel position on a
   **2× grid**, weighted by a Gaussian M-estimator vs the base (small noise/aliasing differences merge; large
   motion/occlusion differences are rejected → anti-ghost). Holes fall back to bilinear interpolation of the
   base — never invented texture.
7. **Detail stage + colour.** Apply `DetailEnhance.enhance` to the super-resolved luma — multi-scale Gaussian
   unsharp (fine + medium) then mid-tone clarity; strength 1.0 for Enhanced, 0.6 for Auto. This is honest
   sharpening/contrast that makes the recovered detail visible (the old 0.35 box unsharp was too weak to see).
   Then transfer the luma onto the base colour (per-pixel luma ratio preserves hue/saturation) and encode through
   the **same** crop→grade→encode path as a normal photo (`PhotoProcessor.processRegion`), preserving the Ultra HDR
   gain map on API 34+.
8. **Keep the original.** The full-resolution un-enhanced base frame is processed normally and saved alongside
   (`originalBytes`/`originalFileName`), so the enhancement is fully non-destructive.

## Control (`domain/EnhanceMode.kt`)
- **Off** (default): ordinary single-frame capture; nothing changes for existing users.
- **Auto**: enhance only when it can help — zoom ≥1.5×, enough aligned frames, low scene motion.
- **Enhanced**: always attempt when a usable burst exists (still motion-gated to avoid ghosts).

The ViewModel only bursts when SR can genuinely add resolution: JPEG (not RAW/HDR), rear lens, and the zoomed
crop fits the working budget (so 2× SR yields more real pixels than the single-frame crop, rather than
downscaling a full-res frame). At low zoom the full-resolution capture already holds maximum detail, so no
burst is taken — honest, not a decorative control.

## Why classical MFSR, not a neural model
- **Honesty:** recovers measured information; no hallucinated texture presented as real (the brief's hard rule).
- **No dependency / license risk:** no model download, no LiteRT/QNN runtime to verify per device, no cloud.
- **Memory:** bounded by the working crop, independent of frame count; no large model weights in RAM.
- **Proven:** the exact Pixel approach; ~100 ms/12 MP frame on a mobile GPU in the literature (our CPU/GPU
  timing on the CPH2731 is **[needs device]**).
- A neural single-image SR option (Real-ESRGAN class) may be added later **only** as an explicitly labeled
  "reconstructive" mode after verifying a suitable LiteRT model, its license, and GPU-delegate compatibility
  on the target device. QNN access is probed, never assumed from the chipset.

## Limitations (honest)
- Best for **static subjects at high zoom**; moving subjects are motion-gated out (original kept) or may ghost
  at the edges of motion. Low light benefits from more frames but needs a steady hand.
- The working crop is bounded (≤1400px → ≤2800px SR output). At very high zoom the crop is naturally small, so
  SR adds real resolution; the benefit shrinks as zoom approaches 1× (where it is correctly disabled).
- It does not create optical detail beyond what the burst measured; it is not "optical-quality" zoom.
- Burst capture adds latency and battery/thermal cost vs a single frame; post-capture processing keeps the
  preview/recording unaffected.

## Device test plan (CPH2731) — all [needs device]
Capture original-vs-enhanced at 2/5/10/30×, static vs moving subjects, bright vs low light; inspect at equal
display size for real detail gain vs artifacts/ghosting; verify the original is preserved with EXIF; measure
burst latency, processing time, peak RAM, and thermal/battery impact; confirm cancellation and graceful
fallback; test JPEG/HEIC/Ultra HDR/RAW gating. Record numbers in AUDIT-25.md only after measuring.
