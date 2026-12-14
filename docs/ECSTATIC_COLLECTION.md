# ECSTATIC — technical effect specifications

This document records the visual-processing behavior and implementation status of effects assigned to the ECSTATIC collection. Descriptions are technical specifications, not claims of final visual quality.

## SALVATION
- Highlight-driven luminous treatment.
- Bright neighboring regions contribute to a broad warm aura.
- CPU photo processing and AGSL preview should use equivalent luminance thresholds and glow behavior.
- Legacy HALO naming is retained only where required for saved-profile compatibility.

## FRACTURE
- Segmented diagonal displacement of image regions.
- Separate bands use independent displacement values.
- CPU processing samples from an immutable source frame; AGSL applies coordinate displacement.
- Avoid VHS scanlines and generic RGB-noise overlays.

## WRONG
- Local luminance gradients estimate the apparent direction of illumination.
- Tonal response deliberately contradicts the inferred lighting: selected shadow regions are lifted while selected highlight regions are reduced.
- The effect is based on image content, not a static overlay.

## ELSEWHEN
- Combines spatially displaced samples representing multiple image states.
- Channel contributions are offset and blended with a spatially varying weight.
- Primary mechanism is multi-sample image composition, not a simple global RGB split.

## NEVER YOUNG — LOST SUMMER
- Strong golden, yellow and orange color transformation with red accents.
- Highlight clipping/overexposure, warm halation and bloom.
- Lifted shadows, visible grain and diagonal light-leak components.
- Maintain separation from restrained warm-film color grading.

## DISCARDED — GOD COMPLEX
- Nonlinear radial perspective expansion.
- The central region remains comparatively stable while outer regions receive stronger spatial displacement.
- Uses chromatic edge displacement and highlight treatment in addition to geometry.
- Keep distinct from generic digital-glitch effects.

## CAMEL BROWN — MEMORY OF HOPE
- Muted amber, camel-brown and ochre palette.
- Reduced contrast, lifted shadows and restrained warm highlight haze.
- Fine grain may be applied as a separate texture stage.
- Keep intensity lower than NEVER YOUNG.

## RHOTMANS RED — BEAUTIFUL DISGUST
- Near-black graphite and charcoal tonal base.
- Selective deep-crimson and burgundy color contribution.
- Strong shadow compression and restrained grain.
- Red regions should remain localized rather than becoming a global tint.

## TTDL
- Near-monochrome luminance remapping.
- Silver, ash-gray and pale highlight range with controlled shadow separation.
- Dense fine grain across the image.
- Preserve edge and material detail; avoid blur, bloom, light leaks and channel splitting.
- Processing is based on luminance transformation and grain rather than decorative overlays.

## Implementation status
- B221: DISSOCIATE and COTARD processing implementations and the associated face-detection dependency were removed. Retired identifiers may remain where required for compatibility with existing saved settings.
- B222: SALVATION, FRACTURE, WRONG and ELSEWHEN were added with CPU photo-processing and AGSL preview implementations.
- DETACHED remains a separate pending redesign.
- Build verification and physical-device visual QA are tracked independently from source implementation.
