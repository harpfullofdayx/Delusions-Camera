# DELUSIONS — image-processing architecture

The application separates camera state, artistic image processing and monitoring overlays.

| System | State holder | Saved-photo path | Main package |
|---|---|---|---|
| Camera state | `CameraSessionState` | Camera configuration only | `state/` |
| Artistic LOOK | `LookState` | Yes | `look/`, `preview/PreviewEffects.kt` |
| Monitoring overlay | `MonitorState` | Never | `monitor/`, `preview/PreviewEffects.kt` |

## Architecture invariants
1. Photo-processing code must not depend on monitoring state.
2. LOOK definitions and parameters should have a single source of truth wherever preview and photo implementations share behavior.
3. If a preview effect cannot be applied, the UI must not imply that the corresponding LOOK is active.
4. With `Look.NONE`, the unmodified camera capture path is used.
5. If LOOK processing fails, preserve the original capture and report the processing failure.
6. Monitoring tools such as Zebra or Peaking belong to the monitoring layer and must not alter saved-photo processing.

## Platform and processing constraints
- AGSL preview effects require a compatible Android version and runtime.
- Monitoring overlays are viewfinder-only and must not be included in captured image data.
- Photo LOOK processing runs after capture and may require decode, transform and encode stages.
- Preview/photo parity must be evaluated with allowance for resolution-dependent behavior and numeric rounding.

## Camera inventory
- Camera inventory is read from CameraManager and CameraCharacteristics.
- CameraX binding may filter available CameraInfo entries using Camera2CameraInfo.
- Camera labels inferred from focal-length ordering are approximate and device-dependent.
- Settings persistence should store user-facing preferences, not assume hardware identifiers are portable.
