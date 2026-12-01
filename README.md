# MeetPoint

MeetPoint is an Android app that helps friends pick a place to meet in Bandung or Jabodetabek.
Add each person's starting point and travel mode, then compare venues by the longest estimated
trip. The app shows nearby alternatives, opens directions, and can replay the road search.

[Download the demo APK](https://github.com/nomedcode/MeetPoint/releases/tag/v0.1.0-demo)

## Build and run on Windows

1. Install JDK 25 and Android SDK Platform 36. Set `JAVA_HOME` to the JDK and `ANDROID_HOME` to
   the Android SDK.
2. Open this folder in Android Studio, select an emulator or connected device running Android
   8.0 (API 26) or later, and run the `app` configuration.
3. To build a debug APK from PowerShell, run `.\gradlew.bat assembleDebug` from the repo root.
   The APK is written to `app/build/outputs/apk/debug/app-debug.apk`.

The city assets ship with the app. Routing and venue ranking run on the phone. The online map
uses OpenFreeMap and data from © OpenStreetMap contributors.

## Verify the build

```powershell
.\gradlew.bat clean assembleDebug test lint :engine:koverVerify :pipeline:koverVerify
```

With a device or emulator connected, run `.\gradlew.bat :app:connectedDebugAndroidTest`
for the instrumentation tests.

## Project structure

`app → engine ← pipeline`

- `app` contains the Android UI, map, and bundled city data.
- `engine` contains the Kotlin road search, venue ranking, replay, and asset reader.
- `pipeline` imports OpenStreetMap data and generates the city assets.

## Regenerate city assets

Follow [the regeneration steps](docs/algorithm.md#regenerate-the-assets) to verify the dated
Geofabrik extract, build the pipeline, and generate the assets for both cities. See the
[design brief](docs/design.md) and [specification](docs/spec.md) for product requirements.
