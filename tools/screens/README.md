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

Outputs: `main`, `photo`, `landscape`, `recording`, `manual`, `styles`, `zoom`,
`review` (824×1830 / 1830×824), plus `banner` (1280×420) and `og` (1200×630).
