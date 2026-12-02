# TwinTake Photo Mode

Iteration 22 adds a full **PHOTO** mode alongside the existing video camera. TwinTake now opens in
VIDEO (its original identity) and a compact **PHOTO / VIDEO** selector near the bottom of the camera
screen switches between them instantly — no camera reopen, and compatible settings are preserved.

> Status: the Photo Mode **core is implemented and CI-verified** (build + 267 unit tests green).
> Hardware-dependent behavior (actual capture on a phone, flash, sensor sizes) is marked
> **[needs device]** until confirmed on real hardware.
>
> **Iteration 23** adds genuine **RAW/DNG**, **HEIC** (native stream or real software HEIF via
> `HeifWriter`), and **Ultra HDR** (`JPEG_R` + gain-map-preserving crop/grade) — each probed
> **independently** per camera, with accurate status + reasons, never faked. It also adds the
> **dynamic zoom guide map**, **smooth interpolated zoom**, **separate Photo/Video camera state**,
> and a **reversible PIP toggle**. See [`AUDIT-PHOTO-02.md`](AUDIT-PHOTO-02.md) and
> [`ITER23-RESEARCH.md`](ITER23-RESEARCH.md). Burst / Bracketing / Night remain gated.

---

## The signature feature: one shutter, two aspects

Pressing the photo shutter captures **one full-resolution sensor frame** and produces, from that
**same frame**:

- a **Portrait 9:16** image, and
- a **Landscape 16:9** image.

Each is an **independent crop of the same source** — never two sequential captures, never a crop of
the other output, and never an upscaled preview. You can choose **Both**, **9:16 only**, or
**16:9 only** from the aspect control. Files are named through the existing project/take system:

```
TT_<project>_<NNN>_P.jpg     (portrait)
TT_<project>_<NNN>_L.jpg     (landscape)
```

When a Photographic Style is applied and **Keep original** is on, the un-graded capture is also kept
as `…_orig.jpg` so the original is never overwritten.

## Photo controls

- **Shutter** — a distinct white photo shutter (not the red video record button), with haptics, a
  capture animation, and debounce. Saving happens off the main thread so the viewfinder stays live.
- **Front / back** switch, **zoom**, **flash** (Off / On / Auto), **aspect**, **resolution**,
  **timer**, **focus**, **EV**, **Styles**, **manual** controls, a **gallery thumbnail** shortcut to
  the last capture, and a **settings** drawer.
- **Timer** — Off / 3 / 5 / 10 s with a cancellable countdown.
- **Grid** — a rule-of-thirds overlay drawn in Compose only; it is **never burned into the photo**.

## Resolution & format

Photo resolution and format are **separate from video settings** and are resolved against the
camera's **real advertised capabilities** — the picker always shows actual dimensions + megapixels,
never invented numbers:

| Tier | Meaning |
|------|---------|
| **Max** | the largest advertised JPEG size |
| **12 MP** | largest size within a 12-megapixel budget |
| **8 MP** | largest size within an 8-megapixel budget |
| **4K** | largest size within ~8.3 MP (≈3840×2160) |

- **JPEG** — always available, the default.
- **HEIC** — offered only when the phone advertises HEIC output (Android 11+); otherwise it falls back
  to JPEG with a plain-language note.
- **Ultra HDR** and **RAW/DNG** — **not available in this build yet.** The options are shown disabled
  with an explanation; they are never silently faked or downgraded while displaying the requested
  setting.

## Manual controls & Styles

The manual drawer (ISO, photographic shutter values, EV with a zero point, white balance, focus)
works in PHOTO mode with its **own persisted state**, separate from video. Photographic Styles
(presets + tone/warmth pad + undertone) are applied to the **final saved photo**, matching the
preview grade — not preview-only.

## Zoom

Photo mode reuses the full video zoom system: 0.5–100×, lens switching, pinch, the arc dial, presets,
the guide map, and zoom lock. The still's framing is computed from the same zoom/pan state as the
preview so the captured crop matches what you framed. **[needs device]** — exact preview-vs-still
parity (the GL preview applies a small guard inset/overscan) should be confirmed on hardware.

## Review

The gallery thumbnail opens a fullscreen photo viewer:

- pinch and double-tap **zoom**, **pan**;
- **swipe** (or the P/L tabs) to switch between the take's portrait and landscape crops, grouped as
  one take;
- **side-by-side compare** without stretching;
- a **metadata panel** read from the actual image (resolution/MP, file size, ISO, shutter, aperture,
  focal length, EV, timestamp) — never invented;
- **delete**, **share**, and **export to gallery**.

## Saving & organization

Photos save through the existing project/take system and, when **Save to gallery** is on, through
`MediaStore.Images` using pending items so an interrupted save never leaves a corrupt gallery entry.
Orphaned pending items are cleaned up at startup.

## Settings persistence

Photo preferences live in their own DataStore (`twintake_photo`): last mode, aspects, resolution,
format, flash, timer, grid, manual controls, style, save-to-gallery, keep-original. Changing a photo
preference never resets a video preference, and vice versa.

---

## Not yet available (honest gating)

These are probed but **disabled with an explanation** until implemented and device-verified:

- **RAW / DNG** and **RAW+JPEG**
- **Ultra HDR** (JPEG_R gain map)
- **Burst**, **Exposure bracketing**, **Night**, **HDR scene-mode** capture

See `PHOTO-ARCHITECTURE.md` for the design and `AUDIT-PHOTO-01.md` for the implementation audit.
