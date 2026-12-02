# MeetPoint

MeetPoint helps groups find a fair place to meet in Bandung or Jabodetabek. It estimates travel
times on the device, ranks venues by the group's longest trip, and shows nearby alternatives.
You can replay the road search to see how the app found the result.

## Download

[Download v0.1.0 APK](https://github.com/nomedcode/MeetPoint/releases/download/v0.1.0/app-debug.apk)
for Android 8.0 (API 26) or later. This is a debug build for testing.

## Development

Use JDK 25 and Android SDK Platform 36. Set `JAVA_HOME` and `ANDROID_HOME`, then run the Gradle
wrapper from the repository root in PowerShell.

```powershell
.\gradlew.bat assembleDebug
.\gradlew.bat test lint :engine:koverVerify :pipeline:koverVerify
```

The debug APK is written to `app/build/outputs/apk/debug/app-debug.apk`.

To render Mapbox Standard in a debug build, set `MAPBOX_PUBLIC_TOKEN` in the local shell or CI
environment before building. Use a project-specific public Mapbox token with only the scopes needed
for maps. The debug APK embeds the public token, so keep it out of source control and distribute
that APK only to the classroom demo group. Release builds omit the token. The SDK download does
not require credentials. A build without a runtime token shows **Map unavailable** and can still
search for places and compare venues with its bundled data.

Run `.\gradlew.bat :app:connectedDebugAndroidTest` on an OpenGL ES 3 emulator or device.
The renderer tests use a local style and can run without a Mapbox token.

## Data

The app bundles road and venue data for both areas. See [how to regenerate the city assets](docs/algorithm.md#regenerate-the-assets).
Bundled road, place, and venue data © [OpenStreetMap contributors](https://www.openstreetmap.org/copyright).
The basemap uses Mapbox Standard. Its attribution control includes Mapbox's telemetry opt-out.
