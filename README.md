# Energy Meter Scanner

Point the camera at a gas meter and the reading lands in your journal. No typing. On-device recognition, a full history with photos and charts that tell you where the gas went.

| Overview | Charts | History | Rollback correction |
|---|---|---|---|
| ![Overview](docs/screenshots/overview.png) | ![Weekly consumption](docs/screenshots/charts-weeks.png) | ![History](docs/screenshots/history.png) | ![Meter rollback correction](docs/screenshots/correction-dark.png) |

**[Download the latest APK](https://github.com/mykola-dev/energy-meter-scanner/releases/latest)** · Android 8+

## Features

- **Camera scanning.** Frame the five black digits and the reading saves itself once several frames agree. A CRNN model bundled with the app runs on the phone through LiteRT. Nothing is sent to a recognition service. If the same value is scanned again within 30 seconds, it is not saved twice.
- **History with photos.** Every scan keeps its photo. Filter by drops, adjusted entries or issues and fix any reading by hand.
- **Charts.** Consumption by day, week, month, heating season (September–August), year or the raw interval between readings. Tap a bar for totals, the daily average, outside temperature and the readings behind it. Zoom and scrub with the navigator below the chart.
- **Rollback correction.** Some meters occasionally run backwards. With correction on, the app estimates the real consumption across a drop from neighbouring rates and keeps an adjusted series alongside the raw meter values. Intervals it can't estimate stay marked unknown instead of being guessed.
- **Weather.** Each reading stores the outside temperature, so cold snaps are visible next to the spikes they cause.
- **Offline first.** Changes are queued on the device and synced to Firebase when the network comes back.
- **Demo mode.** Tap **Explore demo** on the sign-in screen to try everything on sample data, no account needed.

How the numbers are calculated: [calculation rules](docs/rethink/03-engine.md), [irregular samples](docs/rethink/07-intervals.md).

## Build

Requirements: JDK 17 and the Android SDK with `platforms;android-37.2`.

1. Create a Firebase project with Email/Password auth, Realtime Database and Storage. Register the Android app `ds.meterscanner.ml` and put its `google-services.json` into `app/`. Restrict data so each user can only access their own records.
2. Optionally add an [OpenWeatherMap](https://openweathermap.org/api) key to `local.properties`:
   ```properties
   weather.appid=your-key
   ```
   Without it, the last known temperature is reused.
3. Build:
   ```sh
   ./gradlew assembleDebug testDebugUnitTest
   ```

Firebase layout: readings in `users/{uid}/snapshots`, photos in `images/{uid}/{key}`.

## Release

Push a version tag:

```sh
git tag v2.1.0
git push origin v2.1.0
```

GitHub Actions runs the unit tests, builds a signed APK and publishes it as a GitHub Release. The version code comes from the tag (`v2.1.0` → `20100`).

CI secrets: `GOOGLE_SERVICES_JSON` (base64), `WEATHER_APPID`, `RELEASE_KEYSTORE_BASE64`, `RELEASE_KEYSTORE_PASSWORD`, `RELEASE_KEY_ALIAS`, `RELEASE_KEY_PASSWORD`.

For local signed builds, put the keystore into `keystore/` (gitignored) together with `keystore/signing.properties`:

```properties
storeFile=release.jks
storePassword=...
keyAlias=release
keyPassword=...
```

Without that file the release APK is built unsigned.

## Tests

- `SeriesTest` and `HistoryTest` cover the consumption maths on synthetic data. `HistoryTest` also checks totals against `ml/data/snapshots.json` when it is present.
- `MeterRecognizerTest` compares the on-device recognizer with the training pipeline on a private test set pushed to the device (see its source).
- `TransactionTest` is an optional integration test against a local Firebase Database emulator:
  ```sh
  adb reverse tcp:19091 tcp:19091
  adb shell am instrument -w -e localDb true -e class ds.meterscanner.db.TransactionTest ds.meterscanner.ml.test/androidx.test.runner.AndroidJUnitRunner
  adb reverse --remove tcp:19091
  ```
  Only the debug build allows cleartext traffic to that loopback server.

## Recognition model

`ml/` holds the training pipeline: data export from Firebase, a day-based train/test split, CRNN + CTC training and LiteRT export with a PyTorch parity check. Training data and credentials stay out of git.

## Project notes

Design and implementation notes live in [docs/rethink](docs/rethink/README.md).

## License

[MIT](LICENSE)
