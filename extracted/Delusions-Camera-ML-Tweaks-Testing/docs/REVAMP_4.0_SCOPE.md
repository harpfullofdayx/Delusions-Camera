# DELUSIONS UI/UX Revamp 4.0

Status: design and implementation in progress  
Target baseline: v0.25.0 / B244 (testing only)  
Working branch: `uiux-revamp-4.0-v0.25.0`

## Product direction

The visual reference is DARKROOM: a restrained dark photographic workspace with monochrome typography, subtle separators, compact controls, and the photograph as the dominant element. Avoid generic card-heavy layouts, decorative gradients, neon glow, and oversized empty panels.

Revamp 4.0 is one coordinated redesign of Camera, Library, Photo Viewer, Settings, and the shared design system. Library is not a separate follow-up project.

## Locked scope

### Camera
- Redesign the camera screen and its navigation while preserving existing camera behavior.
- Keep the viewfinder visually dominant and prevent tool panels from resizing or cropping it unexpectedly.
- Preserve existing Looks, Color Mixer, Control, Presets, capture, export, and diagnostics behavior.

### Library
- A dedicated Library destination in the app navigation.
- A camera-roll-style three-column grid.
- ALL contains photographs indexed from known camera folders only; screenshots and generic downloaded images are excluded.
- DELUSIONS contains photographs saved by DELUSIONS.
- FAVORITES is a user-managed filter.
- COLLECTIONS supports user-created collections and automatic date/source groupings.
- Do not duplicate original image files.

### Photo Viewer
- Open a photograph from the grid and from the latest-photo thumbnail on the Camera screen.
- Full-screen viewing, swipe navigation, zoom, favorite, details, share/export, and confirmed deletion.
- Deletion removes the original device file and must clearly explain this before confirmation.
- No photo editor or reprocessing in this release.

### Settings
- Redesign the presentation and information hierarchy without removing existing settings or changing their behavior.

## Technical boundaries

- Keep CameraX as the camera backend.
- Do not rewrite Camera Engine, Image Processing Engine, Look formulas, or export algorithms as part of the UI project.
- Use MediaStore for image discovery and references; do not create a second copy of original photos.
- Query only camera-folder candidates, deduplicate by MediaStore item URI, and sort by capture date with a safe added-date fallback.
- Respect Android media permissions, including Android 14+ selected-photo access. Never bypass platform permissions.
- Use thumbnail loading and bounded/paged queries; do not decode full-resolution images for grid cells.
- Preserve the existing Debug Console work already present in the parent testing branch.

## Delivery rules

- Work only on this feature branch. Do not modify or merge into `main`.
- Keep commits grouped by coherent milestones rather than one commit per file.
- Report implemented, not implemented, and verified separately.
- A successful GitHub Actions build is not equivalent to on-device validation.
- Do not claim device stability until the user tests the APK.

## Milestones

1. Design contract and current-code audit.
2. Shared DARKROOM design primitives and app-level navigation.
3. MediaStore-backed Library and photo viewer.
4. Camera screen redesign and latest-photo entry point.
5. Settings redesign and integration polish.
6. Build verification, regression review, and on-device test checklist.
