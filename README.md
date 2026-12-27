# Dawarich Car Tracker (Android)

Lightweight, open-source Android GPS logger designed for cars and in-dash tablets connected to a self-hosted [Dawarich](https://dawarich.app) instance (`com.mobulum.dawarichcartracker`).

No web dashboards duplicated, no Google Play Services dependency, no ads, and no third-party tracking. Sign in once, let it start automatically when your tablet boots, and log high-precision 1 Hz vehicle tracks in offline-resilient batches.

## Features

- **Adaptive 1 Hz Tracking:** Captures GPS fixes every ~1 second (900 ms jitter tolerance) while driving and automatically throttles to 30 seconds while stationary (`< 0.3 m/s` and `< 5 m` displacement).
- **Offline SQLite Queue (WAL):** Buffers up to 100,000 points locally in tunnels or areas without cellular coverage, then drains batches automatically on reconnection.
- **Batch Uploads via Overland API:** Sends GeoJSON `Feature` batches to `POST /api/v1/overland/batches` with `Authorization: Bearer <api_key>`, minimizing HTTP overhead.
- **No Google Play Services Required:** Built purely on Android's native `LocationManager` (`GPS_PROVIDER` 1 Hz moving / 30 s stationary, plus indoor `NETWORK_PROVIDER` / `FUSED_PROVIDER` fallback with strict GPS priority).
- **Auto-Start on Boot:** Automatically resumes as a foreground location service on `BOOT_COMPLETED`, `QUICKBOOT_POWERON`, and app updates.
- **Simple Auth:** Supports Dawarich email + password (including 2FA OTP challenges) or direct API key authentication.
- **Minimal Dark Automotive UI:** Single screen showing live status, speed, GPS accuracy, buffered/sent counts, last upload time, and large touch controls.
- **Localized in 9 Languages:** English, Polish, German, Spanish, French, Arabic, Hindi, Japanese, and Simplified Chinese.

## Requirements

- Android 8.0 (API 26) or newer with a GPS receiver
- A self-hosted Dawarich server (or Dawarich Cloud account)
- JDK 21 and Android SDK (API 36) to build from source

## Building from Source

```bash
export JAVA_HOME="/Applications/Android Studio.app/Contents/jbr/Contents/Home"
./gradlew testDebugUnitTest assembleDebug assembleRelease bundleRelease
```

### Release Signing

Release signing reads `keystore.properties` (gitignored) from the repository root:

```properties
storeFile=fastlane/dawarich-car-tracker-upload-key.keystore
storePassword=YOUR_STORE_PASSWORD
keyAlias=upload
keyPassword=YOUR_KEY_PASSWORD
```

Alternatively, pass Gradle properties (`DAWARICH_UPLOAD_STORE_FILE`, `DAWARICH_UPLOAD_STORE_PASSWORD`, `DAWARICH_UPLOAD_KEY_ALIAS`, `DAWARICH_UPLOAD_KEY_PASSWORD`).

**Never commit keystores, `keystore.properties`, or `fastlane/play-store-credentials.json` to version control.**

## Installing on a Car Tablet

```bash
adb install -r app/build/outputs/apk/release/app-release.apk
```

First-time setup checklist on the tablet:
1. Open **Dawarich Car Tracker**, enter your server URL (e.g., `https://dawarich.example.com`) and sign in.
2. Grant **Precise location** and **Allow all the time** (background location) when prompted.
3. Disable **Battery optimization** for the app so Android does not kill the foreground service, then reboot once to confirm auto-start.

## Releasing (Google Play & GitHub Releases)

Every release must be published to **both** Google Play (`internal` track) and GitHub Releases (signed APK for sideloading on car head units/tablets without Google Play):

1. Bump `versionCode`, `versionName`, and `APP_VERSION` in `app/build.gradle.kts`.
2. Add any new strings to all 9 `app/src/main/res/values*/strings.xml` files.
3. Add `fastlane/metadata/android/<locale>/changelogs/<versionCode>.txt` for all 9 locales (max 500 chars each).
4. Test and build both signed APK and AAB:
   ```bash
   export JAVA_HOME="/Applications/Android Studio.app/Contents/jbr/Contents/Home"
   ./gradlew testDebugUnitTest assembleRelease bundleRelease --no-daemon
   ```
5. Commit and push to `origin main`.
6. Publish the signed AAB + changelogs to Google Play (`internal` track):
   ```bash
   fastlane beta
   ```
7. Tag the release and publish the signed APK + `SHA256SUMS.txt` to GitHub Releases:
   ```bash
   cp app/build/outputs/apk/release/app-release.apk /tmp/dawarich-car-tracker-vX.Y.Z.apk
   (cd /tmp && shasum -a 256 dawarich-car-tracker-vX.Y.Z.apk > SHA256SUMS.txt)
   git tag -a vX.Y.Z -m "Release vX.Y.Z"
   git push origin vX.Y.Z
   gh release create vX.Y.Z /tmp/dawarich-car-tracker-vX.Y.Z.apk /tmp/SHA256SUMS.txt \
     --repo mobulum/dawarich-car-tracker-android --title "vX.Y.Z" --notes "Release notes..."
   rm -f /tmp/dawarich-car-tracker-vX.Y.Z.apk /tmp/SHA256SUMS.txt
   ```

See [fastlane/README.md](fastlane/README.md) for additional Fastlane lanes (`betainc`, `storetexts`, `store`, `screenshots`).

## Privacy

See [PRIVACY_POLICY.md](PRIVACY_POLICY.md). Location data is sent solely to the Dawarich server URL you configure.

## License

MIT
