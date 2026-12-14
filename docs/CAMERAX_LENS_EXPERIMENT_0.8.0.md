# CameraX Lens Experiment 0.8.0

## Objective
Evaluate whether additional camera modules exposed by Camera2 can be opened through the existing CameraX pipeline.

## Experiment design
- Camera-module discovery reads Camera2 metadata.
- The main preview uses CameraX ProcessCameraProvider, Preview and ImageCapture.
- `cameraSelectorForId()` filters available CameraX CameraInfo objects by Camera2CameraInfo.cameraId.
- No automatic Camera2 fallback is performed during this experiment; this keeps CameraX availability results explicit.
- On bind failure, camera status reports the provider inventory and the exception.

## Test procedure
1. Select the primary camera and confirm preview and capture.
2. Select each additional module exposed by the device and note whether preview starts.
3. If a module binds, test still capture, focus, zoom, flash availability, output resolution, LOOKS and IMAGE CONTROL.
4. Switch between available modules repeatedly and observe lifecycle stability, freezes and delays.

## Interpretation
- If the CameraX provider exposes a module and it binds successfully, CameraX can drive that module in the tested configuration.
- If the provider does not expose it, the existing direct Camera2 path may still be required.
- A successful APK build verifies compilation only, not device-level camera availability.

## Build
- Branch: delusions-camerax-lens-experiment-0.8.0
- Channel: TESTING
- App version: 0.8.0 (versionCode 17)
- Device-level validation is required for final conclusions.
