# Energy Meter Scanner

Android 8+ meter journal. The `ml-recognizer` application ID is `ds.meterscanner.ml`. It installs separately from the original Anyline app. The recognition model is bundled. CameraX uses a five-digit window and a LiteRT runtime supplied by Google Play services.

## Build

Use the Gradle wrapper, Android SDK specified in app/build.gradle.kts, JDK 17 and a local app/google-services.json matching the application ID. Configure Firebase email authentication, Realtime Database and Storage for your project. Keep each user's data restricted to that user. Set weather.appid in local.properties to enable weather lookup. No Anyline credentials are used.

```powershell
.\gradlew.bat :app:assembleDebug :app:testDebugUnitTest :app:lintDebug
.\gradlew.bat :app:assembleRelease
```

For a local walkthrough, tap **Demo** on the sign-in screen in either debug or release. Its sample readings exist only in memory. Demo scans with photos are temporary and separate from account data. Production sign-in uses Firebase. The app reads users/{uid}/snapshots, retains old image URLs and uses images/{uid}/{key} for new uploads. Scans save automatically after matching frames. A repeat of the same value within 30 seconds is skipped when already in the journal. Use Manual for an editable draft or open History to correct a saved scan. Changes are queued as private per-record files in noBackupFilesDir and retried with WorkManager. Keep the application installed until outstanding changes have synced.

## Charts

Consumption bars show volumes for individual intervals, days, Monday-based weeks, months, September–August seasons or calendar years. The chart header totals the selected range. The selected bar shows its own total and a separate average per 24 hours of covered time. Meter readings shows the actual digits, with a separate adjusted series when correction is enabled. Select a period, zoom or scrub the chart, then inspect its source readings. The overview covers the season starting September 1. With correction enabled a decrease is estimated using adjacent rates when possible. Unsupported intervals stay unknown. Calendar allocation stops at the last reading. See [calculation rules](docs/rethink/03-engine.md) and [irregular samples](docs/rethink/07-intervals.md).

## Tests

SeriesTest uses synthetic inputs. HistoryTest also checks totals against ml/data/snapshots.json if available. MeterRecognizerTest requires a private device test set as described in its source. Never commit credentials, exports or training images.

For the optional transaction integration test run a disposable Firebase Database emulator on localhost port 19091 with a demo project. On an isolated test emulator with the debug and instrumentation APKs installed, run

```powershell
adb reverse tcp:19091 tcp:19091
adb shell am instrument -w -e localDb true -e class ds.meterscanner.db.TransactionTest ds.meterscanner.ml.test/androidx.test.runner.AndroidJUnitRunner
adb reverse --remove tcp:19091
```

Only the debug variant permits cleartext to the loopback test server. See the [design and implementation notes](docs/rethink/README.md) for scope and remaining checks.

## Release

Push a tag `vMAJOR.MINOR.PATCH` (for example `git tag v2.1.0 && git push origin v2.1.0`). GitHub Actions runs the unit tests, builds a signed release APK and attaches it to a GitHub Release. The version code is derived from the tag (`v2.1.0` → `20100`).

CI secrets: `GOOGLE_SERVICES_JSON` (base64), `WEATHER_APPID`, `RELEASE_KEYSTORE_BASE64`, `RELEASE_KEYSTORE_PASSWORD`, `RELEASE_KEY_ALIAS`, `RELEASE_KEY_PASSWORD`. Local release builds are signed when `local.properties` sets `signing.file` to a properties file with `storeFile`, `storePassword`, `keyAlias` and `keyPassword`; otherwise the release APK is unsigned.
