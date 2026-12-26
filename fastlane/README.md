# Fastlane — Dawarich Car Tracker

Fastlane automates building, uploading Play Store metadata (9 languages), graphics, and internal track releases for `com.mobulum.dawarichcartracker`.

## Local Credentials Required (gitignored)

- `keystore.properties` (root) + upload keystore (`fastlane/dawarich-car-tracker-upload-key.keystore`)
- `fastlane/play-store-credentials.json` (Google Play service account JSON)

## Common Commands

```bash
# Run unit tests
bundle exec fastlane test

# Build & upload AAB to Internal Testing track
bundle exec fastlane beta

# Auto-increment versionCode, build & upload AAB
bundle exec fastlane betainc

# Upload Play Store texts only (all 9 locales)
bundle exec fastlane storetexts

# Upload texts, icon (512x512), featureGraphic (1024x500), and screenshots
bundle exec fastlane store
```

> **Note:** For a brand-new app in Google Play Console, upload the very first signed `app-release.aab` manually once in the Console UI to initialize the package before running automated Fastlane uploads.
