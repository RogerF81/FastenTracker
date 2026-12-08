# FastenTracker

A privacy-friendly **intermittent fasting tracker for Android**, written natively in Kotlin with Jetpack Compose and Material 3 Expressive. All data stays on your device: no account, no cloud, no ads, no tracking.

> This is a personal hobby project. It is shared as-is, without warranty or support commitments (see [License](#license)).

## Download

Get the latest APK from the [Releases](https://github.com/RogerF81/FastenTracker/releases) page and install it on your Android device (you may need to allow installing apps from unknown sources).

**Updating from 3.x:** Version 4 installs as a regular update over 3.1.0 and takes over your data automatically on first launch. To be safe, export a backup in 3.x before updating.

**Updating from a build before 3.1.0:** Those builds were signed with a different key. Export a backup, uninstall the old version, install the new one and restore the backup.

## Features

**Fasting**
- Fasting timer with a configurable goal (e.g. 16:8, 18:6) and the current fasting phase
- Optional goal per weekday, e.g. shorter fasts on training days
- Optional fixed fasting window with reminders before start and end
- A silent countdown notification during the last hour before your goal or the end of your eating window
- Up to 10 minutes short of your goal still counts as a full fast

**Streak & jokers**
- Every successful fasting day extends your streak
- Jokers save your streak on an off day (max. 3 per week)
- Earn jokers: +1 per 7 fasting days, plus bonuses for 7 days without a joker, overtime weeks, 90 days in a row, new personal records and your app anniversary
- Earned jokers expire depending on your streak length; a joker history with a balance chart and forecast shows where they come from and go
- Grace period: once a week, missing your goal by up to 1 hour still counts

**Vacation mode**
- Protects your streak while you're away: up to 5 vacations and 42 days per year, 3–21 days each

**Statistics**
- Success rate, median duration, consistency and quality score, weekday analysis, 4-week and 6-month trends, activity calendar
- Weekly report comparing key metrics with the previous week, with a notification every Monday at 10:00

**Data**
- Full backup and restore of all app data as a JSON file (compatible with 3.x backups)
- Automatic weekly backup into a folder of your choice (e.g. Google Drive); the last 8 backups are kept
- App state is included in Android's own device backup
- Optional Health Connect sync: writes fasting start ("Fastenstart"), fasting end ("Fastenende") and joker days ("Joker") as nutrition entries so other apps can use them
- German and English, following your device language

## Privacy

FastenTracker stores everything locally on your device. There is no server communication, no analytics and no third-party sharing. Backups only go where you choose. Health Connect sync is off by default; when enabled, data is written to Health Connect on your device only.

## Building from source

Requirements: Android Studio (with its bundled JDK 21) and an Android device or emulator.

```bash
git clone https://github.com/RogerF81/FastenTracker.git
```

Open the folder in Android Studio and run the `app` configuration. Toolchain: AGP 9 with built-in Kotlin, Gradle 9.6, compileSdk 37.1, minSdk 26.

### Signed release build

Release builds require your own keystore. Add its details to `local.properties` in the project root (this file is git-ignored and must never be committed):

```properties
signing.storeFile=/absolute/path/to/your.jks
signing.storePassword=...
signing.keyAlias=...
signing.keyPassword=...
```

Then run **Build › Generate APKs** or `./gradlew assembleRelease`. A copy with a readable name, e.g. `FastenTracker_v4.0.0_20261208_0930.apk`, is placed in the `apk/` folder. Without signing details, the release build stops with an error instead of falling back to the debug key.

### Continuous integration

GitHub Actions runs the unit tests and a debug build on every push. Pushing a tag like `v4.0.0-beta.1` additionally builds a signed release and attaches it to a GitHub release. This requires the repository secrets `KEYSTORE_BASE64`, `KEYSTORE_PASSWORD`, `KEY_ALIAS` and `KEY_PASSWORD`.

## Project structure

| Path | Description |
| --- | --- |
| `app/src/main/java/.../domain/` | Fasting engine (streak, jokers, grace, vacation), statistics, weekly report, Health Connect plan – pure Kotlin, unit-tested |
| `app/src/main/java/.../data/` | Backup format (compatible with 3.x), local storage, one-time import of 3.x data |
| `app/src/main/java/.../platform/` | Reminders, countdown, automatic backup, Health Connect sync |
| `app/src/main/java/.../ui/` | Compose screens, view model, theme |
| `app/src/test/` | Unit tests for the domain logic |

The 3.x React Native version remains available under the tag `v3.1.0`.

## License

See [LICENSE](LICENSE).
