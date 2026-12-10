# MediaScrollerMobile

A native Android media browser with an immersive, TikTok-inspired vertical feed. It is for browsing your own local media, not a social network.

## Features

- Swipe vertically through images and videos, one item at a time.
- Videos play automatically, loop, and can be paused or resumed by tapping.
- Browse images, videos, and audio in one library.
- Filter the feed by All, Images, Videos, or Audio.
- Add multiple folders to one library and remove individual folders later.
- Keep folder access between launches using Android's Storage Access Framework.
- Like and favorite individual media items.
- Save private notes against individual media items.
- No account, uploads, social feed, or broad storage permission required.

## Selecting multiple folders

Android's standard system folder picker selects one folder per picker session. In the app, open **Your folders**, choose **Add another folder**, and repeat for each folder you want. All selected folders are combined into the same feed.

## Build without Android Studio

Install JDK 17 and Android SDK Platform 35 plus Build Tools 35.0.0. Set `ANDROID_HOME` to your SDK folder and ensure `platform-tools` and `cmdline-tools\latest\bin` are on PATH.

From PowerShell, run:

```powershell
.\build.ps1
```

The APK is produced at `app/build/outputs/apk/debug/app-debug.apk`.
