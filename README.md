# ALL IN ONE GAMES — Unified Cross-Platform Launcher

Single launcher app bundling all **101 board games** for **Android (signed APK via `ciRelease`)**, **Web**, and **Desktop (Tauri)** in **`4WS0M3C0D3R/ALL_IN_ONE_GAMES`**.

## Signing & CI Parity
- `android/app/build.gradle.kts` mirrors your `ciRelease` signing config (`KEYSTORE_PATH`, `KEYSTORE_PASSWORD`, `KEY_ALIAS`, `KEY_PASSWORD`, with `CI=true` enforcement on `debug` and `release`).
- `.github/workflows/build.yml` decodes `secrets.KEYSTORE_BASE64` to `/tmp/ci-release.jks`, builds the Android APK with `-PreleaseVersionName` / `-PreleaseVersionCode`, uploads the artifact & GitHub Release asset, and cleans up `/tmp/ci-release.jks` even on failure.
- `PUSH_COMPILE.sh` handles commits, `main` pushes, version tags, releases, and manual `workflow_dispatch` runs.
