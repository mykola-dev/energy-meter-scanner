# Energy Meter Scanner
#### The easy way to collect gas/electric/water/etc meter stats 🔥💧⚡

Powered by a home-made recognizer 🧠: our own neural network, trained on real photos of a real meter and running right on your phone. No third-party OCR SDK, no API keys, no cloud.

**[📦 Download the latest APK](https://github.com/mykola-dev/energy-meter-scanner/releases/latest)** · Android 8+

### The setup that started it all
| | |
|---|---|
| ![Phone on a gooseneck holder above the gas meter](media/IMG_20170127_135724.jpg) | ![The app reading the meter](media/IMG_20170127_140659.jpg) |

A phone on a gooseneck holder, staring at a gas meter since 2017. Those years of photos became the training set for the recognizer.

### Screenshots

| Overview | Charts | History | Rollback correction |
|---|---|---|---|
| ![Overview](docs/screenshots/overview.png) | ![Weekly consumption](docs/screenshots/charts-weeks.png) | ![History](docs/screenshots/history.png) | ![Meter rollback correction](docs/screenshots/correction-dark.png) |

### What it does
- 📷 **Point and forget.** Frame the five black digits and the reading saves itself as soon as a few frames agree. No buttons, no typing.
- 🗂 **History with photos.** Every scan keeps its picture, so you can always check what the meter really said. Drops, adjusted entries and issues have their own filters, and any reading can be fixed by hand.
- 📊 **Charts, charts and more charts.** Days, weeks, months, heating seasons (September–August), years or raw intervals. Tap a bar for the total, the daily average, the outside temperature and the readings behind it. Zoom and scrub with the navigator. Drawn by hand, no chart library.
- ↩️ **Rollback correction.** Old meters sometimes run backwards. The app spots the drop, estimates the real consumption from neighbouring days and draws an adjusted line next to the raw one. What it can't estimate stays honestly marked as unknown.
- 🌡 **Weather.** Every reading remembers the outside temperature, so you can see which cold snap ate your gas.
- 📴 **Offline first.** No network? Readings wait on the phone and sync to Firebase later.
- 🎮 **Demo mode.** Tap **Explore demo** on the sign-in screen and play with sample data, no account needed.

The maths behind the numbers: [calculation rules](docs/rethink/03-engine.md) and [irregular samples](docs/rethink/07-intervals.md).

### Quick Start
- Setup your Firebase project: Email authentication, Realtime Database and Storage are required. Register the Android app `ds.meterscanner.ml` and drop its `google-services.json` into `app/`.
- Optionally put an [OpenWeatherMap](https://openweathermap.org/api) key into `local.properties` as `weather.appid=...`. Without it the last known temperature is reused.
- Build with JDK 17: `./gradlew assembleDebug`

That's it! 🎉

### Release 🚀
Push a version tag and GitHub Actions does the rest: tests, signed APK, GitHub Release.

```sh
git tag v2.1.0
git push origin v2.1.0
```

The version code comes from the tag (`v2.1.0` → `20100`). CI secrets: `GOOGLE_SERVICES_JSON` (base64), `WEATHER_APPID`, `RELEASE_KEYSTORE_BASE64`, `RELEASE_KEYSTORE_PASSWORD`, `RELEASE_KEY_ALIAS`, `RELEASE_KEY_PASSWORD`.

For signed local builds keep the keystore in `keystore/` (gitignored) next to `keystore/signing.properties` with `storeFile`, `storePassword`, `keyAlias` and `keyPassword`. Without it the release APK is built unsigned.

### Tests 🧪
- `SeriesTest` and `HistoryTest` check the consumption maths.
- `MeterRecognizerTest` makes sure the phone reads digits exactly like the training pipeline does (needs a private test set on the device, see its source).
- `TransactionTest` is an optional integration test against a local Firebase Database emulator on port 19091.

### Technologies used in this project
- Kotlin 2.5
- Jetpack Compose
- Home-made CRNN + CTC recognizer (PyTorch → LiteRT, see `ml/`)
- CameraX
- Firebase (Auth, Realtime Database, Storage)
- Koin DI
- Kotlin Coroutines & Flow
- WorkManager
- Coil
- OpenWeatherMap API

Design notes live in [docs/rethink](docs/rethink/README.md). Licensed under [MIT](LICENSE).
