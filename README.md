# RailWake 0.1.0 (first build, not yet compiled as an Android app)

## Build the APK without Android Studio
1. Create a GitHub repository and upload the CONTENTS of this folder (including `.github`).
2. Open Actions > "Build APK" > Run workflow.
3. Download `railwake-debug-apk`, unzip, install on your phone.
If it fails, copy the red error lines and send them to Claude.

## Or with Android Studio
Open this folder, let Gradle sync, press Run. Needs JDK 17 and SDK 36.
`./gradlew :core:test` runs the engine tests.

## Fixing common errors
- "SDK location not found": Android Studio creates `local.properties`; or set ANDROID_HOME.
- "Unsupported class file version": set Gradle JDK to 17.
- "Could not resolve ...": check internet on the first build.
- "Permission denied: gradlew" (on GitHub or Mac): `chmod +x gradlew` (the workflow already does).

## Files
- `core/` pure Kotlin: route matching, speed, ETA, halts, alarm policy, validation, tests
- `app/.../data` Room database and import
- `app/.../tracking` foreground service
- `app/.../alarm` backup alarm, notifications, sound, boot, full-screen alarm
- `app/.../ui` screens

## Data pack format (JSON, formatVersion 1)
See `app/src/main/assets/sample_pack.json` (FICTIONAL data). Stations: id, code, name, city, state, lat, lon.
Routes: id, name, stops [{station, km}], optional geometry [{lat, lon, km}].
`km` is rail distance from the route start. Importing replaces the installed data.
No verified Indian Railways data is included.

## Safety
Do not rely on this for a real journey until it has passed the tests in `docs/TESTING.md`.
Keep a second alarm.
