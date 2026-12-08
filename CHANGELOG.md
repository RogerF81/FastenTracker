# Changelog

## 4.0.0-beta.2

- Weekday goals: minimum of 12 hours per day
- History and Statistics remember which sections are expanded, across tab switches and restarts
- Joker balance chart: horizontally scrollable back to the oldest data, 12-week forecast, every week labelled; the y-axis adapts to the visible weeks
- Fix: dates in the joker chart were cut off (e.g. "30.1" instead of "30.11.")

## 4.0.0-beta1

Complete native rewrite in Kotlin and Jetpack Compose (previously React Native/Expo).

- Installs as an update over 3.1.0 and imports existing data automatically on first launch
- New design based on Material 3 Expressive, new app icon and notification icon
- Four-page introduction on first launch
- Optional goal per weekday (off by default); the day a fast starts determines its goal
- Silent countdown notification in the last hour before the goal or the end of the eating window
- Automatic weekly backup into a chosen folder; app state included in Android device backup
- Deleting a history entry can be undone instead of confirming first
- Health Connect: additionally writes fasting end and joker days
- Statistics: same metrics as 3.x; consistency score now handles start times around midnight correctly
- Fixes: the first day of a new streak now counts toward the 7-day joker; a joker after a manual streak migration no longer gets lost
