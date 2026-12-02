# Release signing key

`twintake-release.keystore` is the **reproducible release signing key** for TwinTake stable builds.
It is committed intentionally so that CI and every stable release sign with the *same* key, allowing
users to upgrade in place (Android rejects updates signed with a different key).

- Alias: `twintake`
- Store / key password: `twintake-release`
- Algorithm: RSA 2048, validity 10,000 days
- Referenced by `app/build.gradle.kts` → `signingConfigs.release`.

> **Security note:** this is a *project demo key* with a publicly documented password, suitable for
> sideloaded stable releases from this repository. It is **not** a secret. Before publishing to an app
> store (or if you need a private identity), generate a private keystore, keep it out of Git, and supply
> it to CI via encrypted secrets / `signingConfigs` overrides. Do not reuse this key for other apps.

The `.gitignore` has an explicit exception (`!keystore/twintake-release.keystore`) so this one file is
tracked while all other `*.keystore` files remain ignored.