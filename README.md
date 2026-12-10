# Media Scroller Mobile

A native Android app for browsing media inside folders you choose.

## Features
- Select multiple folders with Android's system folder picker.
- Browse images, videos, and audio in one scrolling feed.
- Filter by media type or show everything.
- Keep folder access between launches.
- Open media with an installed compatible app.
- Uses the Storage Access Framework, not broad storage permissions.

## Build without Android Studio
Install JDK 17 and Android SDK Platform 35 plus Build Tools 35.0.0. Set `ANDROID_HOME` to your SDK folder and ensure `platform-tools` and `cmdline-tools\latest\bin` are on PATH.

If Gradle is installed, run:
```powershell
gradle assembleDebug
```

The APK is produced at `app/build/outputs/apk/debug/app-debug.apk`.

See the project files for the Gradle configuration.
