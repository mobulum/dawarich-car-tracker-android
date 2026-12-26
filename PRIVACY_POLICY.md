# Privacy Policy — Dawarich Car Tracker

**Last updated:** December 26, 2026

Dawarich Car Tracker (`com.mobulum.dawarichcartracker`) is an open-source, self-hosted GPS tracking client developed by Mobulum.

## Data Collection & Usage

- **Location Data:** The app collects precise GPS location data (latitude, longitude, timestamp, altitude, speed, bearing, accuracy, and basic battery status) solely to record your vehicle route and upload it to the **Dawarich server URL that you explicitly configure**.
- **Background Location:** Location data is collected in the background (even when the app is closed or after the device boots) so that vehicle trips are logged continuously while tracking is enabled.
- **Credentials:** Your Dawarich API key, server URL, device ID, and email address are stored locally on your device in private app storage (`SharedPreferences`, with `android:allowBackup="false"`). Your password is never stored — it is used only once to request an API key from your server.
- **Offline Queue:** While offline, unsent location points are buffered locally in a private SQLite database until they are successfully uploaded to your server.

## Data Sharing & Third Parties

- **No third-party servers:** Location data and credentials are **never** sent to Mobulum or any third-party service.
- **No ads or analytics:** The app contains no advertising SDKs, analytics SDKs, crash-reporting trackers, or Google Play Services tracking dependencies.

## Data Retention & Control

- You can stop tracking or sign out at any time from the app.
- Uploaded data is stored exclusively on your own Dawarich instance and governed by your server's retention settings.
- Uninstalling the app removes all locally stored credentials and queued location points.

## Contact

For questions or privacy inquiries, please open an issue at:
https://github.com/mobulum/dawarich-car-tracker-android/issues
