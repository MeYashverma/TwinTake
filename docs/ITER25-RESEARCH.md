# Iteration 25 — Research & Architecture Audit (Phase A)

**Priorities:** (1) Pro video stabilization with full Horizon Lock · (2) Intelligent orientation-aware UI ·
(3) AI image enhancement / super-resolution for high zoom.
**Target device:** OPPO K13 Turbo Pro 5G (CPH2731), Snapdragon 8s Gen 4, 8 GB, Android 16 / ColorOS 16,
Camera2 LEVEL 3. **Constraints:** Android-native, on-device, no root/ADB/cloud/paid APIs, preserve existing
features, keep battery/heat/recording reliability under control.

> Status legend used throughout: **[implemented+tested]** (pure logic, unit-tested locally + CI) ·
> **[implemented, needs device]** (framework code compiled on CI, behavior unverified on hardware) ·
> **[planned]** · **[not feasible]**. No physical-device verification is claimed anywhere in this iteration
> until it actually happens on the CPH2731.

---

## 1. Verified project state (not assumed)

- Latest stable release: **v1.2.0** (`TwinTake-v1.2.0-release.apk`, signed). Releases v1.0.0 / v1.1.0 / v1.2.0 exist.
- Working branch `arena/10e380f3-twintake` from `main` @ `b1dba3a` (the v1.2.0 merge). Tree clean at start.
- Domain unit tests at start: **298** (CI). Local harness rebuilt this iteration (JDK via `jdk4py`, Kotlin
  compiler from the `kotlin-jupyter-kernel` fat jar, a faithful JUnit shim + reflection runner) → **291** domain
  tests green before changes, **309** after the Phase-B core landed.

## 2. Existing architecture audit (what already exists)

### Stabilization / orientation (the relevant core)
| Component | What it does today | Gap for Iteration 25 |
|---|---|---|
| `camera/GyroStabilizer.kt` | Gyro (FASTEST) + `TYPE_ROTATION_VECTOR` complementary filter. Translational warp `dx/dy` from smoothed azimuth/pitch; horizon "lock" = gravity-projection roll remapped to display, **clamped to ±~11°** (`rollCapacityDeg`). Flags `enabled/horizonLock/zoomLock/ultra/quarterTurns`. | Roll is clamped — **not** full rotation. No Off/Standard/Horizon-Lock mode model. |
| `domain/EisMath.kt` | Margins (0.12 base / 0.20 horizon), `MAX_HORIZON_DEG=15`, `rollCapacityDeg`, `coverOverscan`, rate-independent smoothing. | Fixed margin can't absorb large roll; needs a dynamic, angle-driven crop. |
| `domain/SamplerRoll.kt` | Screen-pixel-space isotropic roll matrix (proven anisotropy 1.0 at any ψ). | Reusable as-is for the full roll — already isotropic. |
| `domain/LevelMath.kt` | Gravity-projection roll from the rotation matrix (robust at all pitches), `normalize`, `forDisplay`, angle-wrapping `smooth`. | Already continuous across ±180 — reusable for full-range tracking. |
| `domain/Orientation.kt` | Upright rotation, baked-ST detection, `quarterTurnsFor`/`quarterTurnsStable` (hysteresis). | Solid; reuse. |
| `gl/RenderThread.drawCoverClip` | Renders full upright sensor into a cover viewport, clips to window; applies roll (SamplerRoll) + translation overscan. **Used by preview AND both encoders** (WYSIWYG). | Add a dynamic horizon crop scale here. |
| `camera/CameraEngine.kt` | Prefers `PREVIEW_STABILIZATION` (API 33+) → `VIDEO_STABILIZATION_ON`+OIS → OIS-only; disables both when stabilization off. | Hardware-first is correct; software horizon roll must not double-correct translation. |
| `data/SettingsRepository.kt` | Booleans `stabilization/ultraStabilization/softwareEis/horizonLock/zoomLock`. | Replace with a 3-mode model (derive legacy flags). |
| `domain/UiLayout.kt` + `CameraScreen.LandscapeCameraHud` | Iteration 24 already added width/height-driven portrait vs landscape **rails**, hysteresis, display-referenced upright. | Layout reposition exists; **per-control icon rotation** + smoother transitions are the Priority-2 gap. |

### Photo pipeline (Priority 3 base)
| Component | Today | Gap |
|---|---|---|
| `photo/PhotoCaptureEngine.kt` | Captures **one** full-res JPEG (or JPEG_R / RAW). | No burst → no multi-frame source. |
| `photo/PhotoProcessor.kt` | Decode → EXIF/upright → mirror → zoom crop → dual-aspect crops → style grade → encode (JPEG/HEIC/Ultra HDR). Crops only remove pixels. | No alignment / merge / denoise / SR. |
| `domain/PhotoCropGeometry.kt`, `PhotoOutputPlan.kt` | Pure crop/plan math. | Reusable; enhancement inserts before encode. |

**Conclusion:** the orientation/roll math and the WYSIWYG cover-clip renderer are a strong, reusable base.
Horizon Lock is an *extension* (unclamp roll + dynamic crop), not a rewrite. Orientation UI needs per-control
rotation on top of the existing adaptive layout. Photo SR is genuinely new (burst + align + merge).

## 3. OEM comparison matrix (documented behavior, not marketing)

| Area | Samsung Galaxy (S26) | vivo (X80 Pro / X300 Ultra) | Google Pixel | Xiaomi 14 Ultra | OPPO Find X9 Pro |
|---|---|---|---|---|---|
| **Horizon Lock** | Super Steady **Horizontal Lock**: level through **full 360°**; gyro+accel gravity; counter-rotating crop in a larger sensor buffer (8K→4K). | **360° Horizon Level Stabilization** ("digital gimbal"); sensor data + smart crop; X80 Pro capped **1080p30**. | **Active** keeps frame level (resists tilt), capped **1080p**; not a full 360° lock. | ShootSteady (strong EIS); no documented 360° lock. | OIS+EIS dual stab; no documented 360° lock. |
| **Video stab modes** | Super Steady (QHD/FHD, no HDR10+, zoom ≤2×). | Standard + HLS (buried in menus). | **Standard / Locked / Active / Cinematic Pan**; gated by res/fps. | ShootSteady / Pro. | OIS+EIS, 4K120 Dolby Vision. |
| **Orientation UI** | Controls reposition; icons rotate to stay readable. | Similar. | Icons rotate individually; layout adapts. | Similar. | Similar. |
| **Zoom photography** | Enhanced Zoom, multi-frame SR, Zoom Lock. | Hybrid zoom falls off past optical. | **Super Res Zoom** = multi-frame SR (≥1.2×); Fusion Zoom merges cameras. | 120× digital; Lightning Burst. | 200MP tele crop; **10–60× AI resolution enhance; 60–120× on-device pixel reconstruction (toggleable)**. |
| **AI enhancement** | Multi-frame + AI ISP. | V1+ chip MEMC/NR. | HDR+ / Night Sight merge; **Video Boost = cloud** (excluded for us). | Imaging Engine, Leica profiles. | Hasselblad color; on-device reconstruction at extreme zoom. |
| **Performance/thermal** | Real-time ISP crop; low-light noise ↑. | 1080p30 cap for HLS. | Active 1080p; SR ~100 ms/12 MP frame (GPU). | — | — |
| **UX** | Running-figure icon → mode pick; clear limits. | HLS hidden (criticized). | Hand icon → 4 modes; per-mode level. | Pro controls accessible. | Zoom AI toggle. |

### Per-feature: what TwinTake can realistically reproduce
- **Full Horizon Lock** — **Reproducible.** Gyro+accel gravity (already have `TYPE_ROTATION_VECTOR` +
  `LevelMath`), continuous roll (already wraps), and a **dynamic inscribed-rectangle crop** computed from the
  whole-sensor buffer (the renderer already draws from `TexTransform.FULL`). APIs: `SensorManager`,
  `Camera2`, OpenGL ES. **Device test:** roll 90/180/270/360°, upside-down, walking/running, low light,
  each res/fps; measure horizon deviation, crop %, frame drops.
- **Stabilization mode selector (Off/Standard/Horizon Lock)** — **Reproducible** as a dedicated selector +
  always-visible indicator. Honest gating: Horizon Lock costs a dynamic crop (documented), never silently reset.
- **Orientation-aware UI** — **Reproducible.** Layout reposition exists (Iter 24); add per-control rotation +
  hysteresis (exists) + smooth transitions. APIs: Compose, `DisplayManager`, `OrientationEventListener`.
- **Multi-frame super-resolution** — **Reproducible (classical).** Burst capture + align-to-base +
  robustness-weighted edge-aware merge (Wronski 2019). Recovers *real* subpixel detail + denoise. APIs:
  Camera2 burst, `Bitmap`/`RenderScript`-free CPU or GPU merge. **Device test:** real photos at 2/5/10/30×,
  static vs moving subjects, low light; original-vs-enhanced at equal display size.
- **Single-image neural SR (Real-ESRGAN etc.)** — **Deferred / optional.** It *hallucinates* textures; the
  brief explicitly forbids presenting generated detail as real. OPPO itself gates its 60–120× reconstruction
  behind a toggle. We prefer MFSR (real information) and will only add a neural path as a clearly-labeled,
  optional "reconstructive" mode if a suitable LiteRT model + license is verified on-device.
- **Cloud Video Boost** — **Not feasible** under the no-cloud constraint. Excluded.

## 4. Implementation plan & key decisions

### Phase B — Horizon Lock (this iteration, first slice)
- **Geometry (`domain/HorizonLock.kt`)** [implemented+tested]: the largest output-aspect rectangle inscribed
  in the upright image rotated by roll θ gives the exact crop zoom `cropScale(imageAspect, outputAspect, θ)`.
  Closed form via the two axis-projection constraints; symmetric in ±θ, 180°-periodic; coverage proven by
  corner-projection tests at every angle. For 16:9 from a 4:3 sensor the worst crop is **~1.53× at ~60°**
  (≈43% area); 9:16 from 4:3 peaks ~1.10× (lots of horizontal headroom). Full 360° is supported; the cost is
  the crop, exactly like Samsung/vivo.
- **Mode model (`domain/StabilizationMode.kt`)** [implemented+tested]: Off / Standard / Horizon Lock. Legacy
  `horizonLock=true` migrates to **Standard** (it was only small-angle leveling) so upgraders keep familiar
  framing and opt into Horizon Lock explicitly.
- **Pipeline** [implemented, needs device]: `GyroStabilizer.fullHorizon` publishes the **unclamped** gravity
  roll (independent of the translational warp, so hardware EIS can keep handling translation);
  `RenderThread.drawCoverClip` multiplies the cover viewport by `HorizonLock.cropScale` and applies the roll
  isotropically (SamplerRoll). Applies to preview **and** encoders (WYSIWYG). Standard/Off paths unchanged.
- **UX** [implemented, needs device]: Settings mode selector + an always-visible TopBar badge ("Horizon"/"Stab").

### Phase C — Orientation-aware UI [planned]
Separate physical / sensor / preview / UI-layout / recording orientation (mostly already separated in Iter 24);
add per-control icon rotation with hysteresis and restrained transitions; verify state preservation during
recording/capture. No camera-session restarts.

### Phase D — AI enhancement [planned]
Classical **multi-frame SR** as the honest core: burst → base-frame selection (sharpest) → subpixel alignment
→ robustness rejection (anti-ghosting) → edge-aware weighted merge → restrained sharpen, preserve color/EXIF,
keep the original. Off / Auto / Enhanced control. Post-capture first (no preview/recording burden).

### Phase E/F — Optimization, device validation, docs, release [done, device validation pending]
Docs (AUDIT-25 / HORIZON-LOCK / AI-IMAGING / ORIENTATION-UX), README and website updated; PR #4 merged to `main`
and shipped as the signed **v1.3.0** APK with explicit user authorization. On-device measurement on the CPH2731
remains **[needs device]** — the release does not claim device-verified zoom quality.

## 5. Model / algorithm selection rationale (Priority 3)
- **Chosen: classical multi-frame SR** (align + robust merge). Reasons: recovers *measured* subpixel information
  (the brief's "do not invent details"); no model download, no licensing risk, no mandatory dependency;
  memory independent of frame count; the exact, proven Pixel approach; runs within mobile CPU/GPU budgets.
- **Rejected as default: Real-ESRGAN / ESRGAN single-image SR.** Hallucinates plausible textures (the brief
  forbids presenting these as real); large models, GPU-delegate compatibility and licensing must be verified
  per device; risk of artifacts on moving subjects. May be offered later as an explicit, labeled option.
- **LiteRT/QNN:** evaluated as the runtime *if* a neural option is added; QNN access is not assumed just because
  the chipset supports it — must be probed on the CPH2731. No cloud.

## 6. Sources
Samsung Super Steady Horizontal Lock (news.samsung.com/us; theverge.com; samsungphotographyacademy.com),
vivo 360° HLS (indiatoday.in X80 Pro review; stuff.tv; beebom X300 Ultra), Pixel stabilization + Super Res Zoom
(support.google.com/pixelcamera; research.google/blog Super Res Zoom; androidauthority.com), Handheld
Multi-Frame Super-Resolution (Wronski et al., arxiv 1905.03277), Xiaomi 14 Ultra specs (mi.com), OPPO Find X9
Pro (oppo.com — 10–60× AI enhance, 60–120× on-device reconstruction, toggleable).
