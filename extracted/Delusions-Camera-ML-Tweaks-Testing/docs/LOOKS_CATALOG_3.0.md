# DELUSIONS LOOKS — Visual Catalog

## 0.12.0 — curated catalog and experimental looks

The selector is now organized into eight categories: **CORE**, **FILM**, **COLOR**, **LIGHT**, **OPTICAL**, **GLITCH**, **TEXTURE**, and **EXPERIMENTAL**.

Five new looks are implemented in source (preview and saved-photo paths):
- **SOLARIZE** — partial luminance solarization with a restrained metallic response.
- **CRT PHOSPHOR** — RGB phosphor triads, scanline modulation and subtle screen curvature.
- **PIXEL MELT** — luminance-driven vertical pixel displacement.

The visible selector hides a set of overlapping legacy looks. Their enum entries are deliberately retained so old profiles and JSON backups can still be read. This is a catalog retirement, not deletion of their historical identifiers.

**Status:** source implementation only. Build, AGSL compilation and on-device preview/photo parity remain unverified until the TESTING APK is built and checked.

---


Catalog status: design documentation
Base: `delusions-looks-memory-qol-0.9.1`
Catalog branch: `delusions-looks-catalog-3.0`

This document separates effects already present in the application from concepts approved for a future collection. A catalog entry describes intended visual character; it is not proof of preview/photo parity or final device QA.

## Entry standard

Every LOOK must have:
- **Visual identity:** the primary thing the effect changes.
- **Character:** palette, contrast, texture, light, or spatial behavior.
- **Boundary:** what it must not turn into.
- **Distinctness:** a clear difference from its closest neighboring LOOK.
- **Status:** implemented, renamed, or planned.

Intensity target for the future COLLECTION 3.0 is **BALANCED**. Effects should be visible on ordinary photographs without destroying their subject or composition.

---

# A. Existing LOOKS

These entries describe the LOOK enum currently present in the application. Descriptions are concise product-level summaries based on the existing effect set and documented quality pass. Actual visual strength and preview/photo parity still require device QA.

## Core / tonal

| LOOK | Visual identity | Boundary / distinction |
|---|---|---|
| OFF | Original image without a LOOK treatment. | Baseline, not an effect. |
| GREY | Neutral grayscale conversion retaining luminance structure. | No color tint or thermal mapping. |
| RED | Red-channel monochrome treatment. | Not selective-red INFRARED. |
| THERMAL | False-color heat-map palette from dark blue through violet/red/orange to pale highlights. | Luminance-driven palette, not natural color grading. |
| WARM FILM | Warmed highlights and midtones with softened blue contribution. | General warm film character, not a specific film stock simulation. |
| CINEMATIC | Cool-leaning cinematic balance with restrained contrast and tonal shaping. | Broad movie-like grade, not the strong urban look of COLD CITY. |
| FADED | Lifted blacks and softened contrast for a washed, aged image. | No mandatory dust or grain. |
| NOIR | High-contrast monochrome with deep shadows. | Strict black-and-white character. |
| COLD CITY | Cool urban color balance with blue emphasis. | Retains color; not BLUE HOUR's twilight lighting concept. |
| DREAM | Soft, gentle, slightly ethereal color treatment. | Subtle dreamy grade, not the stronger surreal palette of DREAMSTATE. |

## Altered reality

| LOOK | Visual identity | Boundary / distinction |
|---|---|---|
| TRIPWIRE | Unnatural color cross-mixing for an unstable, surreal image. | Broad color transformation, not a localized optical distortion. |
| LSD DREAM | Luminance-driven psychedelic cycling through vivid color relationships. | More overtly psychedelic than DREAM or LUCID. |
| REDSHIFT | Red-dominant spectral shift with compressed secondary colors. | Red-toned transformation, not selective red isolation. |
| GLITCH.exe | Digital signal displacement and intermittent horizontal disruption. | Digital corruption, not analog tape wear. |
| LUCID | Soft luminous color with restrained glow and pastel-like lift. | Dreamlike clarity, not strong haze or diffusion. |
| ACID VISION | Aggressive false-color mapping with highly separated hues. | More intense and synthetic than TRIPWIRE. |
| AFTERIMAGE | Offset color information suggesting a lingering visual imprint. | Channel/edge displacement, not a temporal ghost copy. |
| SOLARIS | Unusual luminance-dependent color inversion and warm/cool remapping. | Abstract color transformation, not a realistic infrared treatment. |
| CHROMA | Chromatic edge displacement with altered channel balance. | Color-channel treatment, not optical prism refraction. |
| VOID | Darkened image with restrained colored highlights. | Near-dark atmosphere, not monochrome NOIR. |
| VAPOR | Soft pastel wash with lifted tones and gentle luminous character. | Airy pastel grade, not the structured fog of CHROMA FOG. |
| PIXEL SOUL | Posterized, reduced-color image with subtle digital texture. | Tonal quantization, not pixel sorting or scanlines. |

## Film / light / optical

| LOOK | Visual identity | Boundary / distinction |
|---|---|---|
| INFRARED | Strong selective-red interpretation: red subjects remain vivid while much of the rest becomes monochrome. | Selective red is essential; not a global red tint. |
| 35MM | General analog film character with visible grain and a deliberate filmic curve. | Broad film stock mood, not the softer PORTRA 400 palette. |
| KODACHROME | Warm, vivid film-inspired color with richer reds and restrained cool tones. | More saturated and punchy than PORTRA 400. |
| PORTRA 400 | Soft warm highlights, gentle contrast and subtle grain. | Portrait-friendly, restrained film character. |
| BLEACH BYPASS | High-contrast, desaturated but still colored image. | Must not collapse into black-and-white NOIR. |
| X-RAY DREAM | Cool cyan/blue false-color transformation with an X-ray-like tonal impression. | Stylized false color, not literal medical imaging. |
| FALSE MEMORY | Warm aged-memory palette with grain and a slightly archival character. | More sepia/nostalgic than DREAM; less neutral than ARCHIVE. |
| HALATION | Red-orange glow around bright image regions. | Highlight-dependent halo, not general softening. |
| SOFT FOCUS | Optical diffusion that visibly softens detail while preserving the scene. | Whole-image diffusion, not highlight-only BLOOM. |
| BLOOM | Light spreads outward from bright areas, creating a luminous glow. | Brightness-driven glow, not the red edge halo of HALATION. |
| HAZE | Cool atmospheric veil that reduces clarity and contrast. | Atmospheric wash, not the more chromatic CHROMA FOG. |

## Signal / distortion / texture

| LOOK | Visual identity | Boundary / distinction |
|---|---|---|
| GHOSTING | Subtle offset image contribution that creates a lingering contour. | Existing static ghost-like blend; future GHOST FRAME is intended to have a more deliberate temporal double-image identity. |
| DATAMOSH | Block-based digital image displacement and corrupted data-like regions. | Chunky digital corruption, not analog VHS tracking. |
| RGB SPLIT | Strong red/blue channel separation along displaced image positions. | Global channel split, not PRISMATIC's optical refraction. |
| VHS | Analog tape character with scanlines, tracking shifts, noise and tape artifacts. | Video tape degradation, not PRINT ERROR's print registration. |
| PIXEL SORT | Threshold-driven horizontal pixel streaks and stretched image segments. | Pixel displacement, not general digital glitch. |
| SCANLINES | Repeating dark/light horizontal line texture with restrained noise. | Texture overlay, not full VHS simulation. |
| PRISM | Existing subtle channel displacement and spectral accent. | Future PRISMATIC is planned as a more explicitly optical refraction effect, not merely a renamed PRISM. |
| LIQUID CHROME | Metallic silver/cold reflective tonal transformation. | Monochrome-metal character; future MERCURY must have its own reflective identity rather than duplicate it. |
| PAPER MOON | Soft muted lunar palette with pale, dusty tonal shaping. | Gentle stylization, not full monochrome or archival wear. |
| NOCTILUX | Display name for the preserved former NIGHT BLOOM rendering. | Name changed; rendering was intentionally preserved. |
| SOLAR FLARE | Brightness-driven anamorphic-style highlight streaks. | Streaks originate from bright content; no flat decorative sun graphic. |
| TOPOGRAPHIC | Layered contour bands mapped from image luminance. | Topographic contour mapping; ECHO MAP uses a different echo/edge concept. |
| ECHO MAP | Cool contour/echo mapping with displaced image echoes and edge emphasis. | Must remain distinct from TOPOGRAPHIC's clean luminance bands. |
| MONOLITH | Dark teal/bronze stone-metal palette with colored highlights. | Must remain colored; not a monochrome NOIR variant. |
| DREAMSTATE | Layered cyan/teal/magenta aurora-like color movement. | Richer and more surreal than the restrained DREAM. |
| CHROMA FOG | Stronger chromatic atmospheric veil with cyan/blue color presence. | Colored fog, not neutral HAZE. |

---

## TEST author-pack redesigns

| LOOK | Visual identity | Character | Boundary / distinction | Status |
|---|---|---|---|---|
| DYINGLIGHT | Cinematic color night grade. | Cool blue shadows, cyan-biased cooler midtones, preserved scene color and warm practical highlights; restrained vignette and fine grain. | Not a monochrome silver filter and not a simple blue wash; tonal separation should remain visible. | Reworked in TESTING 0.14.3; device QA pending. |
| PHOSPHOROUS | Green phosphor / night-vision image. | Luminance-driven emerald phosphor, controlled glow, normalized fine grain and soft edge falloff. | Distinct from CRT_PHOSPHOR: no RGB triad or scanline simulation. | Repaired in TESTING 0.14.3; device QA pending. |
| BLACKSTAR | Deep-space highlight star filter. | Inky blue-black shadows with restrained four-point streaks radiating around bright light sources; no geometric image warp. | Not a vignette-only filter or a distortion effect. | Reworked in TESTING 0.14.3; device QA pending. |

# B. COLLECTION 3.0 — approved concepts

**Collection direction:** MIXED  
**Target intensity:** BALANCED  
**Distinctness rule:** DISTINCT — no two LOOKS should share the same primary visual mechanism or overall character.

All 20 concepts below are **PLANNED**, not implemented. They must not be represented as available in the app until implemented and tested.

## Atmospheric

| LOOK | Visual identity | Character | Boundary / distinction |
|---|---|---|---|
| AFTER HOURS | Night-city atmosphere. | Muted urban colors, deep but readable shadows, restrained halos around practical lights. | Not COLD CITY: this is a night-light mood, not simply a cool grade. |
| DAYDREAM | Warm sunlit memory. | Soft golden light, gentle contrast and a light atmospheric veil. | Not DREAM: stronger sunlight and warm photographic memory. |
| BLUE HOUR | Twilight color and light. | Deep blue/cyan shadows while preserving warm lamps and natural highlights. | Not COLD CITY: tied to dusk lighting and warm/cool light separation. |
| RED ROOM | Red-lit environment. | Deep burgundy shadows and controlled red light accents. | Not RED: preserve dimensional color and selective lighting, not red monochrome. |

## Material

| LOOK | Visual identity | Character | Boundary / distinction |
|---|---|---|---|
| OIL SLICK | Iridescent liquid-film color. | Cyan, violet, green and amber spectral shifts concentrated in highlights and midtones. | Not MERCURY: colorful interference, not silver metal. |
| FROST | Frosted glass diffusion. | Cool light scattering, softened edges and restrained optical veil. | Not SOFT FOCUS: should suggest a translucent surface rather than uniform blur. |
| MERCURY | Cold reflective metal. | Silver/chrome tonal reflections, bright specular accents and cool midtones. | Not OIL SLICK: metallic silver reflection, not rainbow iridescence; must also differ from LIQUID CHROME. |
| ARCHIVE | Aged photographic document. | Fine grain, restrained dust, faded color and softened density. | Not FALSE MEMORY: more neutral archival print, less warm sepia nostalgia. |

## Experimental

| LOOK | Visual identity | Character | Boundary / distinction |
|---|---|---|---|
| GHOST FRAME | Temporal double-image impression. | Main image remains legible while selected contours carry a translucent offset echo and restrained color shift. | Not GHOSTING or AFTERIMAGE: stronger designed double-frame identity, not a simple static channel/edge offset. |
| PRISMATIC | Optical refraction through a prism. | Local spectral separation, refracted highlights and subtle rainbow glints. | Not PRISM or RGB SPLIT: refraction should feel optical and localized, not a global channel shift. |
| DEAD NATURE | Alternate natural color science. | Unusual vegetation and sky mapping, surreal landscape color, controlled treatment of non-nature subjects. | Not INFRARED: broader independent nature palette, not only selective red vegetation. |
| PARALLAX | Broken spatial planes. | Local fragments receive restrained geometric offsets that make the scene feel split into different depths. | Not GLITCH: spatial dislocation, not digital signal failure. |

## Cinema

| LOOK | Visual identity | Character | Boundary / distinction |
|---|---|---|---|
| SEVENTY | 1970s film atmosphere. | Warm midtones, soft contrast, organic grain and gently aged color. | Not WARM FILM: more specific period-film texture and tonal character. |
| SILVER SCREEN | Silver-rich cinematic monochrome. | Rich grayscale midtones, deep shadows and controlled highlight detail. | Not NOIR: prioritize silver tonal richness over maximum contrast. |
| TOKYO 98 | Late-1990s urban analog mood. | Muted city colors, cool shadows and understated film texture. | Not AFTER HOURS: should work in daylight as well as night; identity is period urban film color. |
| TUNGSTEN | Mixed color-temperature lighting. | Warm practical lamps against cooler surrounding shadows and ambient light. | Not a global warm filter: preserve distinct warm/cool light sources. |

## Additional dimensions

| LOOK | Visual identity | Character | Boundary / distinction |
|---|---|---|---|
| HALO | Soft luminous edge aura. | Subtle light diffusion around bright subjects and highlights. | Not HALATION: avoid its red-orange film halo; HALO is a softer, more neutral luminous aura. |
| CROSSFADE | Cross-processed film color. | Unexpected shadow/highlight hue relationships with vivid but controlled color. | Not CROSSFADE-like transitions or motion; this is a still-image color chemistry concept, distinct from KODACHROME. |
| DEEPWATER | Submerged atmosphere. | Deep blue-green palette, diffuse light and gentle distance haze. | Not BLUE HOUR: underwater depth and light scattering rather than twilight sky. |
| PRINT ERROR | Misregistered print layers. | Restrained halftone, paper/ink texture and small color-layer registration offsets. | Not VHS or GLITCH: print-production imperfection, not video or digital corruption. |

---

# C. Collection-wide acceptance rules

1. **One primary identity per LOOK.** If two effects are described with the same core mechanism, redesign one before implementation.
2. **Balanced by default.** The effect should be clearly visible but should not routinely erase the subject, skin tones, or scene structure.
3. **Ordinary-photo test.** Each effect must be evaluated on portraits, architecture, foliage, daylight, indoor mixed light and night scenes where relevant.
4. **Preview/photo parity.** Live preview and saved photo should express the same visual identity. Differences in resolution-dependent detail must be documented.
5. **No name-only effects.** A LOOK is not complete until its catalog entry, preview behavior, photo-processing behavior and QA notes exist.
6. **Document before release.** Update this catalog whenever a LOOK is added, renamed, removed or materially redesigned.
7. **No accidental duplicates.** Specifically compare: GHOST FRAME vs GHOSTING/AFTERIMAGE; PRISMATIC vs PRISM/RGB SPLIT; MERCURY vs LIQUID CHROME; ARCHIVE vs FALSE MEMORY; HALO vs HALATION/BLOOM; DEAD NATURE vs INFRARED; PRINT ERROR vs VHS/GLITCH.

## D. Status summary

- Existing LOOKS: cataloged from the current enum and documented visual specifications; device-level visual QA remains separate.
- COLLECTION 3.0: 20 concepts approved for planning; not implemented.
- Collection rule: MIXED / 20 / BALANCED / DISTINCT.


## Performance guardrails

- Do not add CPU-heavy per-pixel neighborhood filters (for example Kuwahara-style multi-region sampling) to full-resolution photo processing without profiling on representative mid-range devices first.
- Treat algorithms with repeated neighboring-pixel sampling, multiple full-frame buffers, or nested per-pixel loops as high-risk for capture-to-save latency and memory pressure.
- Prefer single-pass operations, reuse buffers where ownership is clear, and measure decode, effect processing, encode, and file-write time separately.
- Never trade away output resolution, JPEG quality, or the established visual look silently for speed. Any such trade-off requires explicit product approval and image-quality comparison.
- KUWAHARA was removed from the active LOOKS catalog and photo pipeline in REVAMP 2.0 performance work due to its high processing cost.
