# AGENTS.md

## Project Overview

`dawarich-car-tracker-android` (`com.mobulum.dawarichcartracker`) is a lightweight, open-source (MIT) Android GPS logger for self-hosted Dawarich servers.

- **Stack:** Kotlin, AGP, Gradle, JDK 21, `compileSdk/targetSdk 36`, `minSdk 26`
- **Location:** Native `LocationManager` (`GPS_PROVIDER` 1 Hz moving / 30 s stationary + indoor `NETWORK_PROVIDER` / `FUSED_PROVIDER` fallback with strict GPS priority, no GMS dependency)
- **Storage & Sync:** Local SQLite WAL queue (`PointQueueDb`, up to 100,000 points), batch uploads to `POST /api/v1/overland/batches`
- **Languages (9):** `en-US`, `pl-PL`, `de-DE`, `es-ES`, `fr-FR`, `ar`, `hi-IN`, `ja-JP`, `zh-CN`
- **Repository:** `https://github.com/mobulum/dawarich-car-tracker-android` (public)

## Toolchain & Commands

Always export Android Studio's JBR as `JAVA_HOME` on macOS:

```bash
export JAVA_HOME="/Applications/Android Studio.app/Contents/jbr/Contents/Home"
./gradlew testDebugUnitTest assembleRelease bundleRelease --no-daemon
```

## Security & Hygiene Rules

- **Public repository:** NEVER commit keystores (`*.keystore`, `*.jks`), `keystore.properties`, `fastlane/play-store-credentials.json`, `local.properties`, private domains, LAN IPs, or raw API keys.
- Whenever new user-facing strings are added, translate them across all 9 `app/src/main/res/values*/strings.xml` files.

## Mandatory Release Procedure (Google Play AND GitHub Releases — Never Skip Either!)

1. Bump `versionCode`, `versionName`, and `buildConfigField("String", "APP_VERSION", ...)` in `app/build.gradle.kts`.
2. Ensure all UI strings are translated across all 9 `app/src/main/res/values*/strings.xml` files.
3. Add `fastlane/metadata/android/<locale>/changelogs/<versionCode>.txt` for all 9 locales (`en-US`, `pl-PL`, `de-DE`, `es-ES`, `fr-FR`, `ar`, `hi-IN`, `ja-JP`, `zh-CN`; keep each under 500 chars).
4. Run unit tests and build **both** the signed release APK and AAB:
   ```bash
   export JAVA_HOME="/Applications/Android Studio.app/Contents/jbr/Contents/Home"
   ./gradlew testDebugUnitTest assembleRelease bundleRelease --no-daemon
   ```
   Verify the APK signature with `apksigner verify --print-certs app/build/outputs/apk/release/app-release.apk`.
5. Audit `git status` and `git diff` (ensure zero secrets/private domains), commit, and push to `origin main`.
6. **Publish to Google Play (`internal` track):**
   ```bash
   export JAVA_HOME="/Applications/Android Studio.app/Contents/jbr/Contents/Home"
   fastlane beta
   ```
   Uploads the signed AAB and all 9 localized changelogs.
7. **Publish GitHub Release (signed APK for sideloading on car tablets/head units):**
   ```bash
   cp app/build/outputs/apk/release/app-release.apk /tmp/dawarich-car-tracker-vX.Y.Z.apk
   (cd /tmp && shasum -a 256 dawarich-car-tracker-vX.Y.Z.apk > SHA256SUMS.txt)
   git tag -a vX.Y.Z -m "Release vX.Y.Z"
   git push origin vX.Y.Z
   gh release create vX.Y.Z /tmp/dawarich-car-tracker-vX.Y.Z.apk /tmp/SHA256SUMS.txt \
     --repo mobulum/dawarich-car-tracker-android \
     --title "vX.Y.Z" \
     --notes "Release notes..."
   rm -f /tmp/dawarich-car-tracker-vX.Y.Z.apk /tmp/SHA256SUMS.txt
   gh release view vX.Y.Z --repo mobulum/dawarich-car-tracker-android
   ```
