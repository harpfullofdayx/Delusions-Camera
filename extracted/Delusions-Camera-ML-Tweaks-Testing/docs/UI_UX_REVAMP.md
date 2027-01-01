# DELUSIONS UI/UX Revamp — Professional Cinema

Status: experimental design baseline.

## Design direction
- Professional camera interface with restrained, tool-oriented presentation.
- Monochrome palette: near-black background, charcoal surfaces, white active states and neutral-gray secondary labels.
- Compact information hierarchy that preserves viewfinder visibility.
- Compact typography and tabular numeric values for camera settings.
- Restrained corner radii, thin separators and minimal elevation.
- Short transitions without decorative motion.

## Screen architecture

### Camera
- Viewfinder remains the dominant surface.
- Brand and mode occupy a compact top rail.
- Lens selection uses a single segmented row.
- Exposure and capture controls form a stable bottom control deck.
- Secondary tools remain accessible without covering the shutter.

### Image Control
- Group controls into Exposure, Color, Tonal Range, Detail and Finish.
- Use a consistent label, value and slider structure.
- Keep reset actions visually secondary.

### Color Mixer
- Present hue ranges as compact, distinct sections.
- Keep Hue, Saturation and Luminance controls consistent.
- State shared/global behavior once in the screen header.

### Looks
- Browseable list with clear active state and concise technical descriptions.
- Effect identity should be communicated through preview output and naming.

### Profiles
- Use compact rows or cards with Apply as the primary action.
- Rename, duplicate, favorite and delete remain secondary actions.

### Settings
- Group controls by Photo, Capture, Viewfinder and Diagnostics.
- Keep technical notes readable but visually subordinate.

## Design tokens
- Background: #080808
- Surface: #151515
- Elevated surface: #202020
- Primary text: #F5F5F5
- Secondary text: #888888
- Divider: #292929
- Corner radius: 6–8dp
- Horizontal inset: 18–20dp

## Implementation constraints
- UI-only changes must not alter CameraX use cases, capture pipeline, image processing, LOOKS, Color Mixer math, persistence formats or camera capability discovery.
- Stable branches remain unchanged.
- Build and Compose previews do not replace device-level layout and interaction testing.

## Compact panel pass
- Editing tools use compact bottom panels over the live viewfinder.
- Looks and Color Mixer use horizontally scrollable selection rails.
- Image Control exposes one selected adjustment at a time with a single live slider.
- Profiles use compact horizontally browsable cards.
- Settings uses a dedicated full-screen page.
- This pass is UI-only; camera, capture and image-processing behavior remain unchanged.
