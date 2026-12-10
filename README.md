# drm

A small, modern download manager for Android.

## Features
- Resumable downloads (HTTP `Range`), survives app restarts
- Up to 3 parallel downloads, the rest queue
- Pause / resume / retry / cancel / delete
- Live speed and ETA per download and in the notification (smoothed)
- Foreground service with aggregate progress notification
- Share a link from any app into the manager
- Open finished files via `FileProvider`
- Uses the server's file name from `Content-Disposition` when you don't type one
- Choose the download folder (gear icon): any folder via the system picker, or the default Downloads

## Stack
Kotlin · Jetpack Compose (Material 3) · Room · OkHttp · Coroutines

## Build
Requires JDK 17 and the Android SDK (API 35). Easiest: open the folder in Android Studio and run.

Command line (generate the Gradle wrapper once):

```bash
gradle wrapper --gradle-version 8.9
./gradlew assembleDebug
```

CI builds a debug APK on every push (`.github/workflows/build.yml`).

## Layout
```
app/src/main/java/com/s0ph13/drm/
  App.kt                  Application: DB, engine, notification channel
  data/                   Room entity, DAO, database, settings (download folder)
  download/DownloadEngine.kt   Download logic (resume, queue, pause)
  download/DownloadService.kt  Foreground service + notification
  ui/                     Compose screen, ViewModel, MainActivity
```

## roadmap
- Ideas: auto-retry on reconnect, Wi-Fi-only option, segmented (multi-connection) downloads.
