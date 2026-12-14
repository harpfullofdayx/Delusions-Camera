# DELUSIONS Lens Engine 2.0

## Development status
Channel: TESTING
Target app version: 0.6.1

## Architecture
- `LensEngineCatalog.kt` maintains a camera-module inventory model.
- `Camera2LensBackend.kt` provides an isolated Camera2 open, preview and JPEG-capture path.
- Autofocus mode is selected from each module's advertised supported AF modes.
- The backend owns a dedicated handler thread, CameraDevice, CameraCaptureSession and ImageReader.
- Captured JPEG files are passed to `LookPhotoSaver.captureFromSourceFile`.
- The photo processor receives the active LOOK, IMAGE CONTROL adjustments, JPEG quality and metadata options.
- A dedicated Lens Engine test panel is available in Settings.
- The main CameraX session and lens selector remain separate from the experimental backend.

## CameraX and Camera2 boundary
The main camera path uses CameraX ProcessCameraProvider, PreviewView and ImageCapture, with CameraX camera control for focus, zoom and flash.

Some camera modules may be accessible through direct Camera2 `openCamera` while not being exposed by the CameraX provider. A device-specific numeric camera ID must not be assumed to be portable or available through CameraX.

The isolated Camera2 backend remains experimental until a unified preview and capture path is implemented and verified.

## Planned stages
1. Inventory and architecture — complete.
2. Isolated Camera2 backend — implemented in source; device QA required.
3. Capture pipeline bridge — implemented in source; verify LOOKS, IMAGE CONTROL, metadata handling, orientation and gallery save.
4. Main lens selector integration — pending.
5. Unified camera controls — pending; adapt focus, zoom, exposure, flash and preview effects to module capabilities.
6. Device QA — pending; verify switching, preview, capture dimensions, orientation, processing and resource cleanup.

## Stability rules
- This is a TESTING feature.
- Stable branches remain unchanged.
- Do not mark a module selectable in the main camera UI until the integrated path has been tested.
- Keep unsupported or unverified capabilities explicitly marked as unverified.
