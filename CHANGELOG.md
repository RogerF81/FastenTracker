# Changelog

## 4.0.0-beta1

Complete native rewrite in Kotlin and Jetpack Compose (previously React Native/Expo).

- Installs as an update over 3.1.0 and imports existing data automatically on first launch
- New design based on Material 3 Expressive, new app icon and notification icon
- Four-page introduction on first launch
- Optional goal per weekday (off by default, minimum 12 hours); the day a fast starts determines its goal
- Silent countdown notification in the last hour before the goal or the end of the eating window
- Automatic weekly backup into a chosen folder; app state included in Android device backup
- Deleting a history entry can be undone instead of confirming first
- Health Connect: additionally writes fasting end and joker days
- Statistics: same metrics as 3.x; consistency score now handles start times around midnight correctly
- Fixes: the first day of a new streak now counts toward the 7-day joker; a joker after a manual streak migration no longer gets lost
