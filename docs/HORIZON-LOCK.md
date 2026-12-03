# Horizon Lock — technical design (Iteration 25, Priority 1)

**Status:** geometry + mode model **[implemented+tested]** (unit-tested; full suite **346** green locally + CI,
shipped in v1.3.0); sensor→render integration **[implemented, needs device]** (compiled on CI; behavior on the
CPH2731 unverified). No physical-device verification is claimed yet.

## What it is
A dedicated stabilization mode that keeps the recorded horizon **level through a full 360° device rotation**
— the behavior of Samsung "Super Steady with Horizontal Lock" and vivo "360° Horizon Level Stabilization".
It is distinct from ordinary EIS (shake smoothing) and from the small-angle horizon *leveling* TwinTake had
before (clamped to ±~11°).

## Modes (`domain/StabilizationMode.kt`)
| Mode | Behavior | Crop cost |
|---|---|---|
| **Off** | No software stabilization (hardware OIS/EIS may still run). | none |
| **Standard** | Everyday EIS + small-angle horizon leveling inside the fixed crop margin (the pre-25 behavior). | fixed margin only |
| **Horizon Lock** | Continuous, unclamped counter-roll; dynamic inscribed-rectangle crop. | grows with roll angle |

Legacy `horizonLock = true` migrates to **Standard** (it was only leveling), so upgraders keep familiar framing
and opt into Horizon Lock explicitly. The mode is the single source of truth; `stabilization`/`horizonLock`
are derived from it.

## How it works
1. **Gravity-referenced roll.** `GyroStabilizer` fuses `TYPE_GYROSCOPE` (high-rate) with `TYPE_ROTATION_VECTOR`
   (drift-free, gravity-referenced). The horizon roll comes from `LevelMath.rollFromRotationMatrix` — the
   gravity vector projected onto the screen plane — which is robust at every pitch (no gimbal degeneracy),
   remapped to the upright display frame and low-passed with angle wrapping so it never jumps at ±180.
2. **Continuous counter-roll.** In Horizon Lock the published roll is **unclamped** (`fullHorizon` branch),
   independent of the translational warp. The renderer applies it in **screen-pixel space** via `SamplerRoll`
   (proven isotropic — a square stays a square at any angle, no squeeze).
3. **Dynamic crop (`domain/HorizonLock.kt`).** To keep the rotated window covered, the cover viewport is zoomed
   by the exact inscribed-rectangle factor. With the upright image of aspect `a` (half-size `A=a/2, B=1/2`) and
   output aspect `r`, a window corner `(x,y)=(r·y, y)` lies inside the image rotated by θ iff
   `x·|cosθ| + y·|sinθ| ≤ A` and `x·|sinθ| + y·|cosθ| ≤ B`, giving
   `y_max(θ) = min(A/(r·c+s), B/(r·s+c))` and `cropScale(θ) = y_max(0)/y_max(θ) ≥ 1`.
   The renderer multiplies the viewport by this; the fixed overscan then handles translation only.
4. **WYSIWYG.** `drawCoverClip` is shared by the preview and both encoders, so the locked horizon is exactly
   what each file contains. The whole 4:3 sensor is the buffer (`TexTransform.FULL`), like Samsung's 8K→4K.

## Verified crop trade-offs (pure math, unit-tested)
| Output from 4:3 sensor | Crop at 0° | Worst crop | Worst angle |
|---|---|---|---|
| 16:9 | 1.00× | **~1.53×** (≈43% area) | ~60° |
| 9:16 | 1.00× | ~1.10× | ~45° |
| 1:1 (from 1:1) | 1.00× | √2 ≈ 1.41× | 45° |

Coverage is proven at every angle (0–360°, both aspects) by corner-projection tests: the rotated window never
exposes black. At 180° the crop returns to 1.00× (axis-aligned again). `HorizonLock.isSupported(...)` gates a
configuration if its worst crop exceeds a budget (default 2×).

## OIS / EIS interaction
Hardware-first is preserved (`CameraEngine` prefers `PREVIEW_STABILIZATION`/`ON`+OIS). Horizon Lock adds only
the software **roll**; when hardware EIS handles translation, the software translational warp stays off
(`enabled=false`) so there is **no double translation correction**. The roll is independent of `enabled`, so
Horizon Lock works even on devices with hardware EIS. Rolling shutter, zoom and lens switching are device
effects to verify on hardware.

## UX
- Settings → Stabilisation: a dedicated **Off / Standard / Horizon Lock** selector with an honest description
  of the crop trade-off.
- An always-visible TopBar badge shows the active mode ("Horizon" amber / "Stab"), including while recording.
  The selected mode is never silently changed or reset.

## Limitations (honest)
- Horizon Lock narrows the field of view (the crop). Worst case ~1.53× for 16:9 from 4:3; more at high digital
  zoom (the crop compounds). It does not create resolution.
- Near face-up/face-down the gravity roll is physically undefined (`levelValid=false`); the roll holds its last
  valid value rather than spinning.
- Low light: heavy stabilization can favor faster shutter → more noise (same trade-off Samsung documents).
- Front camera and extreme zoom + Horizon Lock combinations need on-device validation.

## Device test plan (CPH2731) — all [needs device]
Record and inspect the **saved file** (not just preview) for: gradual 90/180/270/360° roll, upside-down,
walking, running, fast rotation, stationary, low light, each supported res/fps, long duration, and camera
interruption/recovery. Measure horizon deviation (°), stabilization latency, crop %, frame drops, output
resolution, and thermal/battery impact. Compare Standard vs Horizon Lock. Confirm no black corners, no
squeeze, no double-correction with hardware EIS, and that the mode indicator stays correct while recording.
