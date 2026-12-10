# Android Download Manager

A small, modern download manager for Android.

## Features
- Resumable downloads (HTTP `Range`), survives app restarts
- Up to 3 parallel downloads, the rest queue
- Pause / resume / retry / cancel / delete
- Foreground service with aggregate progress notification
- Share a link from any app into the manager
- Open finished files via `FileProvider`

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
app/src/main/java/com/example/downloadmanager/
  App.kt                  Application: DB, engine, notification channel
  data/                   Room entity, DAO, database
  download/DownloadEngine.kt   Download logic (resume, queue, pause)
  download/DownloadService.kt  Foreground service + notification
  ui/                     Compose screen, ViewModel, MainActivity
```

## Notes / roadmap
- Files go to the app-specific downloads folder (removed on uninstall). Next step: save to public Downloads via MediaStore.
- Resume doesn't validate ETag/Last-Modified yet.
- Ideas: auto-retry on reconnect, Wi-Fi-only option, speed/ETA, segmented (multi-connection) downloads, Content-Disposition filenames.
