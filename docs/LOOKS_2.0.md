# DELUSIONS LOOKS 2.0 — quality pass

This document describes the visual-effects implementation pass. UI redesign work is tracked separately.

## Preserved effects
- THERMAL, RED and REDSHIFT — rendering unchanged.
- TOPOGRAPHIC — rendering unchanged.
- NIGHT_BLOOM — rendering preserved; display name changed to NOCTILUX.
- BLOOM — rendering unchanged.
- LIGHT_LEAK and PIXEL_SORT — effect concepts retained and revised.

## Revised effects
- INFRARED — monochrome base with isolated red regions.
- 35MM — visible film grain and revised tonal curve.
- PORTRA 400 — warm highlights, gentle contrast and subtle grain.
- BLEACH BYPASS — high-contrast desaturated color, not monochrome.
- LIGHT LEAK — layered warm light leaks and a defined flare core.
- FALSE MEMORY — aged warm palette and grain.
- HALATION — highlight-driven red-orange halo.
- SOFT FOCUS — optical diffusion.
- HAZE — cool atmospheric veil.
- RGB SPLIT — stronger channel separation.
- VHS — tracking shifts, scanlines, noise and tape artifacts.
- PIXEL SORT — threshold-driven horizontal pixel displacement.
- LIQUID CHROME — metallic tonal response and specular bands.
- SOLAR FLARE — highlight-driven anamorphic streaks.
- ECHO MAP — cool contour/echo mapping distinct from TOPOGRAPHIC.
- GLASSHOUSE — refractive distortion and glass-like highlights.
- MONOLITH — dark teal/bronze palette.
- DREAMSTATE — layered cyan, teal and magenta color movement.
- CHROMA FOG — chromatic atmospheric veil.

## Removed
POLAROID X is removed from the active selector and rendering pipelines. Existing saved profiles referencing unknown LOOK identifiers must fall back safely through ProfileStore handling.

## Verification
Each effect requires corresponding CPU photo-processing and AGSL preview behavior. Build success verifies compilation only; final visual parity, effect strength and device performance require on-device testing.
