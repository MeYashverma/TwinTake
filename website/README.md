# TwinTake website

A dependency-free static site (plain HTML/CSS/JS) for the TwinTake Android camera. The design mirrors the
app's own tokens (`#0A0A0B` background, record-red `#E5484D`, amber `#F5B84C`, glass HUD), applies a
restrained dark-first aesthetic, and is fully responsive with reduced-motion support and keyboard-accessible
navigation.

## Structure

```
website/
  index.html        # the page
  styles.css        # design tokens + layout + responsive rules
  script.js         # progressive enhancement (sticky nav, mobile menu, scroll reveal)
  assets/
    logo.svg, favicon.svg
    og.jpg          # social-share card (1200×630)
    screens/*.jpg   # faithful renderings of the app's Compose UI
  .nojekyll         # serve files as-is on GitHub Pages
```

## Local preview

```bash
cd website
python3 -m http.server 8080
# open http://localhost:8080
```

No build step, no package manager, no framework.

## Deployment

`.github/workflows/pages.yml` uploads this folder via `actions/upload-pages-artifact` and publishes it with
`actions/deploy-pages` on every push to `main` that touches `website/**`. In the repository settings,
**Settings → Pages → Build and deployment → Source** must be **GitHub Actions** (the workflow attempts to
enable this automatically). The site is served at `https://meyashverma.github.io/TwinTake/`.

## Screenshots

The images in `assets/screens/` are faithful HTML/CSS recreations of the app's actual Compose layout
(`TopBar`, `ZoomBar`/`ArcZoomSlider`, `BottomControls`, `StylesSheet`, `ManualDrawer`, `ReviewScreen`), rendered
headlessly with a sample landscape scene in the viewfinder. They are UI renderings, not device captures.
