# DELUSIONS

Android camera application built with Kotlin, Jetpack Compose and CameraX.

## Current testing build
- App version: 0.25.4
- Version code: 76
- Build: B248
- Channel: TESTING · Icon Refresh
- Package: `com.delusions.camera`
- Minimum Android: API 26
- Target Android: API 35
- Java: 17

## Branding
- New marble-portrait launcher icon.
- Adaptive icon uses the approved artwork on a black background.

## Build verification
Run the **Verify DELUSIONS build** workflow manually with `workflow_dispatch`.
It checks out the selected commit, configures Java 17 and Gradle 8.9, and runs `:app:assembleDebug`.

This workflow is verification only. It does not publish an APK, create a GitHub Release, or upload an Actions artifact. APK distribution must use a separate release workflow.

Persistent signing is configured separately through repository Actions secrets. Without those secrets, a debug build uses the temporary runner debug key and is not guaranteed to install as an in-place update.

## Project structure
- `app/` — Android application source and resources
- `docs/` — technical architecture, effect and UI documentation
- `.github/workflows/` — APK build workflow
- `BUILD_INFO.txt` — current build metadata
- `CHANGELOG.md` — recent project changes

Physical-device testing is required for camera behavior, AGSL preview parity and performance validation.
