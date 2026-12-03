# Screen renderer

Reproduces the marketing screenshots in `website/assets/screens/` by drawing the app's
**actual Compose HUD** (layouts transcribed from `CameraScreen.kt`, `TopBar.kt`,
`BottomControls.kt`, `PhotoControls.kt`, `ZoomControls.kt`, `ManualDrawer.kt`,
`StylesSheet.kt`, `ReviewScreen.kt`) as SVG over sample viewfinder scenes, then
rasterizing with [`resvg`](https://github.com/RazrFalcon/resvg) and the Inter typeface.

These are faithful UI renderings, not device captures — the sandbox has no Android
emulator. The sample scenes (`scenes/`) are generated placeholders; every HUD element,
color (`Theme.kt` tokens), icon and layout matches the shipped app.

```bash
npm install        # resvg + Inter TTFs
npm run render     # prepare.sh (ImageMagick crops) + node render.js -> out/*.png
```

Outputs: `main`, `photo`, `recording`, `manual`, `styles`, `zoom`, `review`,
`enhance` (all 824×1830, portrait-locked UI), plus `banner` (1280×420) and
`og` (1200×630). The `main` and `recording` screens carry the Horizon Lock badge;
`enhance` shows the photo-settings drawer with the Off / Auto / Enhanced zoom
selector. The former `landscape` screen was removed when the UI was locked to
portrait (v1.3.0).

> The Inter package ships flat TTFs at its root (`Inter_600SemiBold.ttf`, …);
> `render.js` points `FONTS` there directly. An incorrect font path makes resvg
> draw every shape with **no text and no error** — verify text is present after
> any dependency bump.
