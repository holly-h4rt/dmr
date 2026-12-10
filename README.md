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

## Notes / roadmap
- Finished files go to the folder chosen in settings (Storage Access Framework, persisted grant, works on Android 8+). With no folder chosen they are saved to the public Downloads folder via MediaStore (Android 10+, no permission needed). If the chosen folder becomes unavailable (grant revoked, folder removed), the file falls back to the default. In-progress/partial files live in the app-specific folder so resume keeps working. On Android 8–9 files stay in the app-specific folder (removed on uninstall).
- Resume validates ETag/Last-Modified (`If-Range`); if the file changed on the server, the download restarts from zero.
- Ideas: auto-retry on reconnect, Wi-Fi-only option, segmented (multi-connection) downloads, Content-Disposition filenames.
