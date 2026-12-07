# FastenTracker

A privacy-friendly **intermittent fasting tracker for Android**, built with React Native (Expo). All data stays on your device: no account, no cloud, no ads, no tracking.

> This is a personal hobby project. It is shared as-is, without warranty or support commitments (see [License](#license)).

## Download

Get the latest APK from the [Releases](https://github.com/RogerF81/FastenTracker/releases) page and install it on your Android device (you may need to allow installing apps from unknown sources).

**Updating from a build before 3.1.0:** APKs are now signed with a release key, so they cannot be installed over older builds. Export a backup in the app, uninstall the old version, install the new one and restore the backup.

## Features

**Fasting**
- Fasting timer with a configurable goal (e.g. 16:8, 18:6) and the current fasting phase
- Optional fixed fasting window with reminders before start and end
- Up to 10 minutes short of your goal still counts as a full fast

**Streak & jokers**
- Every successful fasting day extends your streak
- Jokers save your streak on an off day (max. 3 per week)
- Earn jokers: +1 per 7 fasting days, plus bonuses for 90 days in a row, overtime weeks, 7 days without a joker, new personal records and your app anniversary
- Earned jokers expire depending on your streak length; a joker history with a balance chart and forecast shows where they come from and go
- Grace period: once a week, missing your goal by up to 1 hour still counts

**Vacation mode**
- Protects your streak while you're away: up to 5 vacations and 42 days per year, 3–21 days each

**Statistics**
- Success rate, median duration, consistency score, weekday analysis, monthly trends
- Weekly report comparing key metrics with the previous week, with a notification every Monday at 10:00

**Data**
- Full backup and restore of all app data as a JSON file, with an optional weekly backup reminder
- Optional Health Connect sync: writes each fasting start as "last meal" so other apps can use it
- German and English, following your device language

## Privacy

FastenTracker stores everything locally on your device. There is no server communication, no analytics and no third-party sharing. Backups are only created when you choose to, and you decide where to keep them. Health Connect sync is off by default; when enabled, data is written to Health Connect on your device only.

## Building from source

Requirements: Node.js, Android Studio with an Android SDK, and an Android device or emulator.

```bash
git clone https://github.com/RogerF81/FastenTracker.git
cd FastenTracker
npm install
npx expo run:android
```

The app uses native modules (e.g. Health Connect), so it does not run in Expo Go.

### Signed release build

Release builds require your own keystore. Add its details to `android/local.properties` (this file is git-ignored and must never be committed):

```properties
signing.storeFile=/absolute/path/to/your.jks
signing.storePassword=...
signing.keyAlias=...
signing.keyPassword=...
```

Then build:

```bash
cd android
./gradlew assembleRelease
```

The APK is written to `android/app/build/outputs/apk/release/`. Without signing details, the release build stops with an error instead of falling back to the debug key.

## Project structure

| Path | Description |
| --- | --- |
| `app/(tabs)/index.tsx` | Main component: app logic and UI |
| `app/(tabs)/translations.js` | Translations (German / English) |
| `lib/healthConnectSync.ts` | Optional Health Connect sync |
| `android/` | Native Android project |

## Tech stack

React Native with Expo · AsyncStorage · expo-notifications · react-native-health-connect · i18n-js with expo-localization · Android only (developed on a Pixel 9 with Android 16)

## License

Released under the [MIT License](LICENSE).