# TwinTake — Iteration 17 Audit & Delivery

**4K recording (continued) + Zoom-UI rebuild + arc slider + icon language + Photographic Styles + liquid glass**

Branch `arena/d15cba90-twintake` · base `8e487ae` · previous HEAD `0e57d63` (Iter-16) · PR **#2 (OPEN, not merged)**

> **Verification status — read first.** No Android device/emulator and no SDK/Gradle in this sandbox.
> Verified by (a) local Kotlin compile of `domain/camera/gl/record`, (b) **168** domain unit tests, and
> (c) CI run **46900464007** (authoritative for `ui/` + the APK; compile-error step skipped, all tests
> green). **No physical-device verification.** Every hardware/visual claim is **[needs device]**.
> Green CI ≠ done. The user's reference screenshots (Samsung zoom map, Huawei arc ruler, pro icons,
> iOS Photographic Styles, iOS liquid glass) are the design targets, not a re-verification.

---

## What was asked → what was built

| Ask | Delivery |
|-----|----------|
| 4K still broken | Encoder warm-up: `KEY_OPERATING_RATE` + immediate `PARAMETER_KEY_REQUEST_SYNC_FRAME` so the first IDR emits promptly; Iter-16 diagnostics retained. **[needs device]** — not claimed fixed. |
| Zoom UI like Samsung (img 1) | Guide map restyled: white framing rect + thin quadrant grid + hand (drag) icon; glass zoom-value pill + glass preset row. |
| 3D circular zoom slider (img 2) | `ArcZoomMath` + `ArcZoomSlider`: concave-up tick arc, log-scale, red indicator rides the arc, drag to scrub. |
| Icons like img 3 | `ViewfinderCorners` bracket overlay; badge-style glass pills; circular glass buttons (`GlassIconButton`). |
| Photographic Styles (img 4–6) | `PhotographicStyle` domain + GL grade uniforms (WYSIWYG) + `StylesSheet` (2D dot pad + undertone slider + presets), opened from a TopBar palette button. |
| Liquid glass like iOS (img 7) | `LiquidGlass.kt` design system (`liquidGlass`, `GlassPanel`, `GlassIconButton`) applied to zoom pill, manual drawer, styles sheet. |

## Architecture notes

- **Photographic Styles grade** lives in `FrameProgram` (5 uniforms: warmth/tint/sat/contrast/bright),
  set once per frame via `setGrade`, applied to every texture draw (preview + both encoders) so the
  recording matches the preview. Neutral (all 0) is a no-op; solid overlays (guide rect) are never
  graded. `PhotographicStyle.resolve(preset, padX, padY, undertone)` composes preset + pad + undertone
  and clamps to [-1,1]. Pure + unit-tested.
- **Arc ruler** geometry is pure (`ArcZoomMath`): log zoom↔t, concave-up `arcY`, tick/label layout. The
  Compose canvas only draws what the helpers return; horizontal drag scrubs (right = in).
- **Liquid glass** uses a translucent gradient + rim light + soft shadow (Compose has no universal
  backdrop blur), so it reads as glass on every API level without sampling the camera — cheap and
  consistent. True backdrop blur is a possible future enhancement on API 31+.
- **Guide map** keeps the Iter-16 dedicated GL window + real-crop math; only the presentation changed
  to the Samsung reference (white rect, thin grid, hand icon). Tap/drag/expand unchanged.

## 4K — honest status

The timing path (sensor-ts PTS, EGL presentation time, FPS lock, TEMPLATE_RECORD) was re-verified
correct in code. The remaining risk is **encoder warm-up / throughput dropping opening frames**. This
iteration adds an immediate sync-frame request + operating-rate hint to shorten the first-GOP latency,
on top of Iter-16 low-latency keys + coalescing + diagnostics. **Without device logs this is a
mitigation, not a proven fix.** The `TwinTakeRec` log set (first-frame delay, first-90 intervals, GL
drops, origin shift, audio lead, stop summary) is the acceptance evidence; if 4K still drops, those
numbers must drive the next fix.

## Tests
**168 pass** locally + CI (was 153). New: `PhotographicStyleTest` (8), `ArcZoomMathTest` (7). All prior
suites still pass. These prove the math, not on-device rendering/timing.

## Limitations (honest)
- No device: 4K timing, grade look, glass readability, arc feel, map alignment all **[needs device]**.
- Liquid glass is gradient-based (no true backdrop blur) by design for cross-API consistency.
- Photographic Styles grade is a tasteful bounded look, not a pixel-match of Apple's proprietary pipeline.
- The arc ruler is a shallow concave arc (reads as a circle segment), not a full 3D wheel; drag is
  horizontal for reliability.
- 4K fix is a warm-up mitigation; acceptance requires the device log set.

## Modified / new files
- **domain (new):** `PhotographicStyle.kt`, `ArcZoomMath.kt`
- **gl:** `Shaders.kt` (grade uniforms), `RenderParams.kt` (style), `RenderThread.kt` (setGrade + white map)
- **record:** `VideoEncoder.kt` (operating rate + sync frame)
- **ui/components (new):** `LiquidGlass.kt`, `ArcZoomSlider.kt`
- **ui/camera/components:** `StylesSheet.kt` (new), `ZoomControls.kt` (arc + glass), `TopBar.kt` (palette),
  `ManualDrawer.kt` (glass), `Overlays.kt` (ViewfinderCorners)
- **ui/camera:** `CameraScreen.kt` (styles sheet, corners, hand icon), `CameraViewModel.kt` (style setters),
  `CameraUiState.kt` (style state)
- **tests (new):** `PhotographicStyleTest`, `ArcZoomMathTest`
- **docs:** `AUDIT-17.md`, `TESTING.md`, `.claude/napkin.md`, `ARCHITECTURE.md`, `README.md`

## Commits & PR
- Code **`e778c3d`**; CI **46900464007 → SUCCESS** (assembleDebug + testDebugUnitTest, pipefail; 168 tests).
- **PR #2 remains OPEN. Nothing merged, released, or branch-deleted.**

> Delivered, not verified. Run the Iteration-17 device checklist in `docs/TESTING.md` before acceptance.