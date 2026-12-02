# TwinTake — Stable release process

## What a "stable release" is here

A **signed, non-debuggable** `release`-variant APK (`applicationId com.twintake.camera`, no `.debug`
suffix), built by CI from a version tag and published as a **GitHub Release** with the APK attached.
v1.0.0 ships with minification OFF so the release APK is exactly the device-verified code (no R8
stripping surprises); re-enable minification once a minified build is device-verified.

## Signing

`app/build.gradle.kts` → `signingConfigs.release` uses the committed reproducible key
`keystore/twintake-release.keystore` (alias `twintake`, password `twintake-release`). Same key every
release → in-place upgrades work. It is a **project demo key**, not a secret; see `keystore/README.md`
for replacing it with a private production keystore via CI secrets.

## Cutting a release

1. Land the change on `main` (merge the PR).
2. Push a version tag at `main` HEAD: `git tag v1.0.0 && git push origin v1.0.0`.
3. `.github/workflows/release.yml` runs on the tag: `:app:assembleRelease` + unit tests, stages
   `dist/TwinTake-<tag>-release.apk`, uploads it as an artifact, and publishes a GitHub Release
   (`softprops/action-gh-release`) with the APK attached.
4. Manual fallback: run the "Stable Release" workflow via `workflow_dispatch` with input `tag`.

## Verify

- Release job green; GitHub Release page lists `TwinTake-v1.0.0-release.apk`.
- `apksigner verify` / install on device: package `com.twintake.camera`, versionName 1.0.0, debuggable=false.
- 99/99 domain unit tests reported in the release job log.

## History

- **v1.0.0** — first stable: dual-format record, 100x zoom + PiP tracker, manual dials, pro HUD, thermal,
  review+trim, settings; ContentCam-parity framing (true squares both aspects, edge-to-edge 16:9 mini,
  no black under stabilization); hardware-first OIS+EIS with opt-in software gyro EIS.