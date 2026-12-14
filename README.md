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

## Build and distribution
Run the **Build DELUSIONS APK** workflow manually with `workflow_dispatch`, or push to `delusions-icon-v0.25.4-release`.
The workflow builds the debug APK and publishes it as a GitHub Releases pre-release asset. It does not upload APKs to Actions artifact storage.

Persistent signing is configured separately through repository Actions secrets. Without those secrets, the build uses the temporary runner debug key and is not guaranteed to install as an in-place update.

## Project structure
- `app/` — Android application source and resources
- `docs/` — technical architecture, effect and UI documentation
- `.github/workflows/` — APK build workflow
- `BUILD_INFO.txt` — current build metadata
- `CHANGELOG.md` — recent project changes

Physical-device testing is required for camera behavior, AGSL preview parity and performance validation.
