# MeetPoint

MeetPoint helps groups find a fair place to meet in Bandung or Jabodetabek. It estimates travel
times on the device, ranks venues by the group's longest trip, and shows nearby alternatives.
You can replay the road search to see how the app found the result.

## Download

[Download the Alpha 1 APK](https://github.com/nomedcode/MeetPoint/releases/download/v0.1.0-alpha.1/app-debug.apk)
for Android 8.0 (API 26) or later. This is a debug build for testing.

## Development

Use JDK 25 and Android SDK Platform 36. Set `JAVA_HOME` and `ANDROID_HOME`, then run the Gradle
wrapper from the repository root in PowerShell.

```powershell
.\gradlew.bat assembleDebug
.\gradlew.bat test lint :engine:koverVerify :pipeline:koverVerify
```

The debug APK is written to `app/build/outputs/apk/debug/app-debug.apk`.

## Data

The app bundles road and venue data for both areas. See [how to regenerate the city assets](docs/algorithm.md#regenerate-the-assets).
Road and venue data © OpenStreetMap contributors. Basemap by OpenFreeMap.
