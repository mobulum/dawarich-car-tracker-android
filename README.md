# Dawarich Car Tracker (Android)

Lightweight, open-source Android GPS logger designed for cars and in-dash tablets connected to a self-hosted [Dawarich](https://dawarich.app) instance (`com.mobulum.dawarichcartracker`).

No web dashboards duplicated, no Google Play Services dependency, no ads, and no third-party tracking. Sign in once, let it start automatically when your tablet boots, and log high-precision 1 Hz vehicle tracks in offline-resilient batches.

## Features

- **Adaptive 1 Hz Tracking:** Captures GPS fixes every ~1 second (900 ms jitter tolerance) while driving and automatically throttles to 30 seconds while stationary (`< 0.3 m/s` and `< 5 m` displacement).
- **Offline SQLite Queue (WAL):** Buffers up to 100,000 points locally in tunnels or areas without cellular coverage, then drains batches automatically on reconnection.
- **Batch Uploads via Overland API:** Sends GeoJSON `Feature` batches to `POST /api/v1/overland/batches` with `Authorization: Bearer <api_key>`, minimizing HTTP overhead.
- **No Google Play Services Required:** Built purely on Android's native `LocationManager` (`GPS_PROVIDER`).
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

## Fastlane & Google Play Release

See [fastlane/README.md](fastlane/README.md) for deployment lanes (`beta`, `betainc`, `storetexts`, `store`, `screenshots`).

## Privacy

See [PRIVACY_POLICY.md](PRIVACY_POLICY.md). Location data is sent solely to the Dawarich server URL you configure.

## License

MIT
