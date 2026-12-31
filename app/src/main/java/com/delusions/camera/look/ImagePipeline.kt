package com.delusions.camera.look

import android.graphics.Bitmap
import android.os.Debug
import kotlin.math.pow
import kotlin.math.sin
import kotlin.math.cos
import kotlin.math.atan2
import kotlin.math.abs
import com.delusions.camera.diagnostics.DebugLog

/** CPU counterpart of preview image controls. */
object ImagePipeline {
    // Immutable lookup shared by all captures; avoid rebuilding this set for every photo.
    private val SHIFTED_LOOKS = setOf(Look.GLITCH, Look.CHROMA, Look.AFTERIMAGE, Look.SOFT_FOCUS, Look.BLOOM, Look.GHOSTING, Look.DATAMOSH, Look.RGB_SPLIT, Look.VHS, Look.PIXEL_SORT, Look.PRISM, Look.NIGHT_BLOOM, Look.ECHO_MAP, Look.HALATION, Look.SOLAR_FLARE, Look.FROST, Look.GHOST_FRAME, Look.PRISMATIC, Look.PARALLAX, Look.ESSENCE, Look.HALO, Look.SALVATION, Look.FRACTURE, Look.WRONG, Look.ELSEWHEN, Look.PIXEL_MELT, Look.SHADEWAVE, Look.BLACKSTAR, Look.NEVER_YOUNG, Look.DISCARDED, Look.DETACHED, Look.CAMEL_BROWN, Look.RHOTMANS_RED, Look.TTDL, Look.FRIENDS, Look.DISSOLVE, Look.SCAR_TISSUE)

    fun apply(bitmap: Bitmap, look: Look, controls: ImageAdjustments, onProgress: ((Float) -> Unit)? = null): Boolean {
        val p=controls.normalized()
        val w=bitmap.width; val h=bitmap.height
        if(w<1||h<1)return false
        val pipelineStarted = System.nanoTime()
        val deepProfiling = DebugLog.isProfilingEnabled(com.delusions.camera.diagnostics.ProfilingCategory.EFFECT_INTERNALS)
        val profilingOptions = DebugLog.getProfilingOptions()
        val tracePixelEnabled = DebugLog.isProfilingEnabled(com.delusions.camera.diagnostics.ProfilingCategory.PIXEL_TRACE) &&
            profilingOptions.tracePixelX in 0 until w && profilingOptions.tracePixelY in 0 until h
        val tracePixelX = profilingOptions.tracePixelX
        val tracePixelY = profilingOptions.tracePixelY
        val deepRuntimeStart = if (deepProfiling) DebugLog.runtimeSnapshot() else null
        val deepCpuStarted = if (deepProfiling) DebugLog.threadCpuTimeNanos() else 0L
        // No pixel work is needed when the look and every adjustment are neutral.
        // Return success so forced re-encoding (PNG / metadata policy) can continue unchanged.
        if (look == Look.NONE && p.isDefault) {
            if (deepProfiling) DebugLog.perf("LOOK_DEEP", "LOOK=NONE · Pixel processing skipped · Reason=neutral settings")
            return true
        }
        // Read/write bounded multi-row blocks to reduce repeated Bitmap JNI crossings
        // without allocating a second full-resolution frame.
        val blockRows = 32
        val blockBufferStarted = System.nanoTime()
        val blockPixels = IntArray(w * minOf(blockRows, h))
        val blockBufferNanos = System.nanoTime() - blockBufferStarted
        val sourceSnapshotStarted = System.nanoTime()
        val sourcePixels = if (look in SHIFTED_LOOKS) IntArray(w * h).also { bitmap.getPixels(it, 0, w, 0, 0, w, h) } else null
        val sourceSnapshotNanos = System.nanoTime() - sourceSnapshotStarted
        val preparationStarted = System.nanoTime()
        val exposure = if (p.exposure != 0f) 2.0.pow(p.exposure.toDouble()).toFloat() else 1f
        // Prepare COLOR MIXER once per photo, not once per pixel.
        val preparedMixer = ColorMixerMath.prepare(p.colorMixer)
        val mixerOutput = if (preparedMixer != null) FloatArray(3) else null
        val hasToneAdjustments = p.exposure != 0f || p.contrast != 1f ||
            p.saturation != 1f || p.temperature != 0f || p.tint != 0f ||
            p.highlights != 0f || p.shadows != 0f
        val pixelLoopStarted = System.nanoTime()
        val preparationNanos = pixelLoopStarted - preparationStarted
        var slowestBlockNanos = 0L
        var totalBlockNanos = 0L
        var totalReadNanos = 0L
        var totalEffectNanos = 0L
        var totalWriteNanos = 0L
        var blockCount = 0
        var groupBlockCount = 0
        var groupRows = 0
        var groupStarted = System.nanoTime()
        var groupBlockNanos = 0L
        var groupReadNanos = 0L
        var groupEffectNanos = 0L
        var groupWriteNanos = 0L
        var groupCpuNanos = 0L
        var groupMinBlockNanos = Long.MAX_VALUE
        var groupMaxBlockNanos = 0L
        var firstIntervalWallRate = 0.0
        var runtimeCheckpoint = if (deepProfiling) DebugLog.runtimeSnapshot() else null
        for (blockTop in 0 until h step blockRows) {
            val blockStarted = System.nanoTime()
            val blockCpuStarted = if (deepProfiling) DebugLog.threadCpuTimeNanos() else 0L
            val rowsInBlock = minOf(blockRows, h - blockTop)
            val readStarted = if (deepProfiling) System.nanoTime() else 0L
            bitmap.getPixels(blockPixels, 0, w, 0, blockTop, w, rowsInBlock)
            val readNanos = if (deepProfiling) System.nanoTime() - readStarted else 0L
            val effectStarted = if (deepProfiling) System.nanoTime() else 0L
            for (localY in 0 until rowsInBlock) {
                val y = blockTop + localY
                val rowOffset = localY * w
                for(x in 0 until w) {
                val pixelIndex = rowOffset + x
                val c=blockPixels[pixelIndex]; var r=((c shr 16) and 255)/255f
                var g=((c shr 8) and 255)/255f; var b=(c and 255)/255f
                val l=(.2126f*r+.7152f*g+.0722f*b).coerceIn(0f,1f)
                when(look) {
                    Look.DISSOCIATE -> {
                        val separation = (r - b) * 0.10f
                        val gray = l
                        r = gray * 0.84f + r * 0.16f + separation + 0.025f
                        g = gray * 0.90f + g * 0.10f + 0.035f
                        b = gray * 1.08f + b * 0.12f - separation + 0.055f
                    }
                    Look.COTARD -> {
                        val shadow = 1f - l
                        r = l * 0.88f + 0.07f + shadow * 0.025f
                        g = l * 0.92f + 0.08f + shadow * 0.035f
                        b = l * 1.02f + 0.10f + shadow * 0.055f
                    }
                    Look.NONE -> Unit
                    Look.HANDLE -> {
                        // CPU export counterpart of Handle.agsl. Keep the same tonal mapping,
                        // red isolation and coordinate-based grain as the preview shader.
                        fun handleHash(px: Float, py: Float): Float {
                            val value = sin(px * 127.1f + py * 311.7f) * 43758.5453f
                            return value - kotlin.math.floor(value)
                        }
                        val handleY = .2126f * r + .7152f * g + .0722f * b
                        var handleContrast = ((handleY - .30f) * 1.65f + .30f).coerceIn(0f, 1f)
                        handleContrast = smoothstep(.015f, .88f, handleContrast)
                        val blackR = .004f; val blackG = .006f; val blackB = .012f
                        val blueR = .20f; val blueG = .34f; val blueB = .53f
                        val paleR = .40f; val paleG = .55f; val paleB = .73f
                        var mappedR = mix(blackR, blueR, handleContrast)
                        var mappedG = mix(blackG, blueG, handleContrast)
                        var mappedB = mix(blackB, blueB, handleContrast)
                        val paleMix = smoothstep(.55f, .96f, handleContrast) * .42f
                        mappedR = mix(mappedR, paleR, paleMix)
                        mappedG = mix(mappedG, paleG, paleMix)
                        mappedB = mix(mappedB, paleB, paleMix)

                        val other = maxOf(g, b)
                        val redDominance = r - other
                        val saturation = maxOf(r, maxOf(g, b)) - minOf(r, minOf(g, b))
                        var redMask = smoothstep(.035f, .19f, redDominance)
                        redMask *= smoothstep(.055f, .24f, saturation)

                        val redLevel = smoothstep(.12f, .65f, r)
                        var driedR = mix(.045f, .105f, redLevel)
                        var driedG = mix(.006f, .018f, redLevel)
                        var driedB = mix(.009f, .015f, redLevel)
                        val driedHighlight = smoothstep(.65f, .95f, r) * .25f
                        driedR = mix(driedR, .19f, driedHighlight)
                        driedG = mix(driedG, .038f, driedHighlight)
                        driedB = mix(driedB, .028f, driedHighlight)
                        mappedR = mix(mappedR, driedR, redMask * .96f)
                        mappedG = mix(mappedG, driedG, redMask * .96f)
                        mappedB = mix(mappedB, driedB, redMask * .96f)

                        val grain = handleHash(x.toFloat(), y.toFloat()) - .5f
                        val fineGrain = handleHash(kotlin.math.floor(x * 1.7f) + 19f, kotlin.math.floor(y * 1.7f) + 19f) - .5f
                        mappedR = (mappedR + grain * .045f + fineGrain * .018f).coerceIn(0f, 1f)
                        mappedG = (mappedG + grain * .045f + fineGrain * .018f).coerceIn(0f, 1f)
                        mappedB = (mappedB + grain * .045f + fineGrain * .018f).coerceIn(0f, 1f)
                        r = mappedR
                        g = mappedG
                        b = mappedB
                    }
                    Look.DOLLIE -> {
                        val dollieLum = .299f * r + .587f * g + .114f * b
                        val bands = dollieLum * 8f - kotlin.math.floor(dollieLum * 8f)
                        val edgeDistance = minOf(bands, 1f - bands)
                        val edgeT = smoothstep(0f, .10f, edgeDistance)
                        val edge = 1f - edgeT
                        val lowR = .015f; val lowG = .02f; val lowB = .12f
                        val midMix = smoothstep(.05f, .55f, dollieLum)
                        var mappedR = mix(lowR, .05f, midMix)
                        var mappedG = mix(lowG, .8f, midMix)
                        var mappedB = mix(lowB, .75f, midMix)
                        val highMix = smoothstep(.55f, .95f, dollieLum)
                        mappedR = mix(mappedR, 1f, highMix)
                        mappedG = mix(mappedG, .22f, highMix)
                        mappedB = mix(mappedB, .08f, highMix)
                        r = (mappedR + edge * .8f).coerceIn(0f, 1f)
                        g = (mappedG + edge * .8f).coerceIn(0f, 1f)
                        b = (mappedB + edge * .8f).coerceIn(0f, 1f)
                    }
                    Look.SCAR_TISSUE -> {
                        val src = sourcePixels!!
                        fun sampleLuma(sx: Int, sy: Int): Float {
                            val q = src[sy.coerceIn(0, h - 1) * w + sx.coerceIn(0, w - 1)]
                            val qr = ((q shr 16) and 255) / 255f
                            val qg = ((q shr 8) and 255) / 255f
                            val qb = (q and 255) / 255f
                            return .299f * qr + .587f * qg + .114f * qb
                        }
                        val lum = .299f * r + .587f * g + .114f * b
                        val ridge = abs(sampleLuma(x, y - 4) - sampleLuma(x, y + 4)) +
                            abs(sampleLuma(x + 4, y) - sampleLuma(x - 4, y))
                        val scar = smoothstep(.06f, .42f, ridge)
                        val tissueMix = smoothstep(.08f, .58f, lum)
                        val ashMix = smoothstep(.62f, .95f, lum)
                        val darkR = .012f; val darkG = .008f; val darkB = .018f
                        var baseR = mix(darkR, .32f, tissueMix)
                        var baseG = mix(darkG, .075f, tissueMix)
                        var baseB = mix(darkB, .095f, tissueMix)
                        baseR = mix(baseR, .82f, ashMix)
                        baseG = mix(baseG, .69f, ashMix)
                        baseB = mix(baseB, .57f, ashMix)
                        val ashGlow = smoothstep(.28f, .65f, ridge) * .22f
                        r = mix(baseR, darkR, scar * .85f) + .82f * ashGlow
                        g = mix(baseG, darkG, scar * .85f) + .69f * ashGlow
                        b = mix(baseB, darkB, scar * .85f) + .57f * ashGlow
                    }
                    Look.NEGATIVE -> {
                        r = NegativeLook.red(r)
                        g = NegativeLook.green(g)
                        b = NegativeLook.blue(b)
                    }
                    Look.GREY -> {r=l;g=l;b=l}
                    Look.RED -> {g=0f;b=0f}
                    Look.THERMAL -> {
                        val stops=LookTables.THERMAL_STOPS; var i=0
                        while(i<stops.size-2 && l>stops[i+1].pos)i++
                        val a=stops[i];val z=stops[i+1];val t=((l-a.pos)/(z.pos-a.pos)).coerceIn(0f,1f)
                        r=mix(a.r/255f,z.r/255f,t);g=mix(a.g/255f,z.g/255f,t);b=mix(a.b/255f,z.b/255f,t)
                    }
                    Look.WARM_FILM -> {r=r*1.08f+.035f;g=g*1.015f+.008f;b=b*.91f}
                    Look.CINEMATIC -> {r=r*.94f+.012f;g=g*.99f;b=b*1.07f+.018f}
                    Look.FADED -> {r=.12f+r*.78f;g=.12f+g*.78f;b=.14f+b*.76f}
                    Look.NOIR -> {val q=((l-.5f)*1.65f+.5f).coerceIn(0f,1f);r=q;g=q;b=q}
                    Look.COLD_CITY -> {r=r*.91f;g=g*1.015f;b=b*1.12f+.012f}
                    Look.DREAM -> {r=r*.96f+.035f;g=g*.98f+.025f;b=b*1.03f+.04f}
                    Look.TRIPWIRE -> {r=(r*1.12f+b*.22f+.04f);g=(g*.72f+b*.20f);b=(b*1.08f+r*.12f+.06f)}
                    Look.LSD_DREAM -> {
                        val t=l*6.28318f
                        r=.5f+.5f*kotlin.math.sin(t+0.0f)
                        g=.5f+.5f*kotlin.math.sin(t+2.094f)
                        b=.5f+.5f*kotlin.math.sin(t+4.188f)
                        r=r*.78f+((c shr 16) and 255)/255f*.22f
                        g=g*.78f+((c shr 8) and 255)/255f*.22f
                        b=b*.78f+(c and 255)/255f*.22f
                    }
                    Look.REDSHIFT -> {r=(l*1.28f+.12f);g=(r*.18f+g*.24f);b=(b*.62f+(.22f-l).coerceAtLeast(0f)*.18f)}
                    Look.GLITCH -> {
                        val src=sourcePixels!!
                        val left=src[y*w+(x-4).coerceIn(0,w-1)]
                        val right=src[y*w+(x+4).coerceIn(0,w-1)]
                        r=((left shr 16) and 255)/255f
                        b=(right and 255)/255f
                        g=g*.92f+.025f
                        if ((y % 7)==0) {r=(r*.75f).coerceIn(0f,1f);g=(g*.75f).coerceIn(0f,1f);b=(b*.75f).coerceIn(0f,1f)}
                    }
                    Look.LUCID -> {r=r*.88f+.07f;g=g*.86f+.045f;b=b*.98f+.09f;val glow=(l-.58f).coerceAtLeast(0f)*.24f;r+=glow;g+=glow*.55f;b+=glow}
                    Look.ACID_VISION -> {
                        val t=l.coerceIn(0f,1f)
                        r=(t*2.2f-.62f).coerceIn(0f,1f)
                        g=(1.15f-t*1.45f).coerceIn(0f,1f)
                        b=(.18f+t*1.55f).coerceIn(0f,1f)
                    }
                    Look.AFTERIMAGE -> {
                        val src=sourcePixels!!
                        val left=src[y*w+(x-3).coerceIn(0,w-1)]
                        val right=src[y*w+(x+3).coerceIn(0,w-1)]
                        r=((left shr 16) and 255)/255f*.78f+r*.22f
                        b=(right and 255)/255f*.78f+b*.22f
                        g=g*.92f+.025f
                    }
                    Look.SOLARIS -> {
                        fun solar(v:Float)=if(v>.52f) (1f-(v-.52f)*1.55f).coerceIn(0f,1f) else (v*1.65f).coerceIn(0f,1f)
                        r=solar(r)*1.08f;g=solar(g)*.82f;b=(1f-solar(b)*.82f).coerceIn(0f,1f)
                    }
                    Look.CHROMA -> {
                        val src=sourcePixels!!
                        val left=src[y*w+(x-2).coerceIn(0,w-1)]
                        val right=src[y*w+(x+2).coerceIn(0,w-1)]
                        r=((left shr 16) and 255)/255f
                        b=(right and 255)/255f
                        g=(g*.94f+.035f)
                    }
                    Look.VOID -> {
                        val dark=(l*.42f).coerceIn(0f,1f)
                        r=(r*.16f+dark*.08f).coerceIn(0f,1f)
                        g=(g*.12f+dark*.04f).coerceIn(0f,1f)
                        b=(b*.24f+dark*.12f).coerceIn(0f,1f)
                        val neon=(l-.62f).coerceAtLeast(0f)*.9f
                        r+=neon*.9f;b+=neon*1.2f
                    }
                    Look.VAPOR -> {
                        r=.58f+r*.42f
                        g=.38f+g*.48f
                        b=.62f+b*.38f
                        val glow=(1f-l)*.08f;r+=glow; b+=glow
                    }
                    Look.INFRARED -> {
                        val red = r
                        val nonRed = maxOf(g, b)
                        val mask = ((red - nonRed - 0.045f) * 5.8f).coerceIn(0f, 1f)
                        val gray = ((l - 0.5f) * 1.42f + 0.5f).coerceIn(0f, 1f)
                        val redHot = (maxOf(red, l) * 1.42f + 0.04f).coerceIn(0f, 1f)
                        r = mix(gray, redHot, mask)
                        g = mix(gray, redHot * 0.015f, mask)
                        b = mix(gray, redHot * 0.012f, mask)
                    }
                    Look.FILM_35MM -> {
                        val curve = ((l - 0.46f) * 1.12f + 0.48f).coerceIn(0f, 1f)
                        r = r * 1.045f + 0.018f + (curve - l) * 0.10f
                        g = g * 1.015f + 0.009f + (curve - l) * 0.035f
                        b = b * 0.965f + 0.012f - (curve - l) * 0.025f
                        val grain = noise(x, y) * 0.072f
                        r += grain; g += grain; b += grain
                    }
                    Look.KODACHROME -> {
                        r=(r*1.13f+.025f);g=(g*1.02f+.006f);b=(b*.91f+.012f)
                        val q=((l-.48f)*1.12f+.48f).coerceIn(0f,1f)
                        r=mix(r,q,.10f);g=mix(g,q,.04f)
                    }
                    Look.PORTRA_400 -> {
                        val soft = ((l - 0.48f) * 0.88f + 0.50f).coerceIn(0f, 1f)
                        val shadow = (1f - l).coerceIn(0f, 1f)
                        val highlight = l.coerceIn(0f, 1f)
                        r = mix(r, soft * 0.96f + 0.045f, 0.34f) + highlight * 0.035f
                        g = mix(g, soft * 0.91f + 0.035f, 0.28f) + shadow * 0.018f
                        b = mix(b, soft * 0.88f + 0.025f, 0.30f) + shadow * 0.035f
                        val grain = noise(x, y) * 0.038f
                        r += grain; g += grain; b += grain
                    }
                    Look.BLEACH_BYPASS -> {
                        val gray = .2126f * r + .7152f * g + .0722f * b
                        val hard = ((gray - 0.46f) * 1.82f + 0.48f).coerceIn(0f, 1f)
                        r = mix(r, hard * 1.04f, 0.48f)
                        g = mix(g, hard * 0.99f, 0.48f)
                        b = mix(b, hard * 0.94f, 0.48f)
                        val chroma = 0.72f
                        r = gray + (r - gray) * chroma
                        g = gray + (g - gray) * chroma
                        b = gray + (b - gray) * chroma
                    }
                    Look.X_RAY_DREAM -> {
                        r=(.72f-l*.42f).coerceIn(0f,1f)
                        g=(.88f-l*.18f).coerceIn(0f,1f)
                        b=(.92f-l*.02f).coerceIn(0f,1f)
                    }
                    Look.FALSE_MEMORY -> {
                        val memory = ((l - 0.42f) * 1.36f + 0.46f).coerceIn(0f, 1f)
                        r = memory * 0.98f + 0.10f
                        g = memory * 0.76f + 0.055f
                        b = memory * 0.56f + 0.035f
                        val shadow = (1f - l).coerceIn(0f, 1f)
                        b += shadow * 0.12f
                        g += shadow * 0.025f
                        val grain = noise(x / 2, y / 2) * 0.055f
                        r += grain; g += grain * 0.72f; b += grain * 0.45f
                    }
                    Look.HALATION -> {
                        val src = sourcePixels!!
                        val halo = maxOf(
                            brightLuma(src[y * w + (x - 4).coerceIn(0, w - 1)]),
                            brightLuma(src[y * w + (x + 4).coerceIn(0, w - 1)]),
                            brightLuma(src[(y - 4).coerceIn(0, h - 1) * w + x]),
                            brightLuma(src[(y + 4).coerceIn(0, h - 1) * w + x]),
                            brightLuma(src[(y - 3).coerceIn(0, h - 1) * w + (x - 3).coerceIn(0, w - 1)]),
                            brightLuma(src[(y + 3).coerceIn(0, h - 1) * w + (x + 3).coerceIn(0, w - 1)])
                        )
                        val glow = (halo * 2.8f).coerceIn(0f, 0.85f)
                        r += glow * 1.00f
                        g += glow * 0.34f
                        b += glow * 0.12f
                    }
                    Look.SOFT_FOCUS -> {
                        val src = sourcePixels!!
                        var ar = 0f; var ag = 0f; var ab = 0f
                        for (oy in -4..4 step 2) for (ox in -4..4 step 2) {
                            val q = src[(y + oy).coerceIn(0, h - 1) * w + (x + ox).coerceIn(0, w - 1)]
                            ar += ((q shr 16) and 255) / 255f
                            ag += ((q shr 8) and 255) / 255f
                            ab += (q and 255) / 255f
                        }
                        r = mix(r, ar / 25f, 0.68f)
                        g = mix(g, ag / 25f, 0.68f)
                        b = mix(b, ab / 25f, 0.68f)
                    }
                    Look.BLOOM -> {
                        val src=sourcePixels!!
                        var br=0f;var bg=0f;var bb=0f;var count=0f
                        for(oy in -2..2 step 2) for(ox in -2..2 step 2) {
                            val q=src[(y+oy).coerceIn(0,h-1)*w+(x+ox).coerceIn(0,w-1)]
                            val qr=((q shr 16) and 255)/255f;val qg=((q shr 8) and 255)/255f;val qb=(q and 255)/255f
                            val ql=.2126f*qr+.7152f*qg+.0722f*qb
                            val weight=(ql-.58f).coerceAtLeast(0f)
                            br+=qr*weight;bg+=qg*weight;bb+=qb*weight;count++
                        }
                        val strength=1.8f/count
                        r+=br*strength;g+=bg*strength;b+=bb*strength
                    }
                    Look.HAZE -> {
                        val atmosphere = 0.28f + (1f - y / h.toFloat().coerceAtLeast(1f)) * 0.12f
                        val fogR = 0.62f + (1f - l) * 0.10f
                        val fogG = 0.72f + (1f - l) * 0.10f
                        val fogB = 0.86f + (1f - l) * 0.08f
                        r = mix(r, fogR, atmosphere)
                        g = mix(g, fogG, atmosphere)
                        b = mix(b, fogB, atmosphere)
                        val veil = (1f - l) * 0.12f
                        r += veil * 0.25f; g += veil * 0.42f; b += veil * 0.62f
                    }
                    Look.GHOSTING -> {
                        val src=sourcePixels!!
                        val q=src[y*w+(x-5).coerceIn(0,w-1)]
                        r=mix(r,((q shr 16) and 255)/255f,.32f)
                        g=mix(g,((q shr 8) and 255)/255f,.32f)
                        b=mix(b,(q and 255)/255f,.32f)
                        b+=.025f
                    }
                    Look.DATAMOSH -> {
                        val src=sourcePixels!!
                        val block=(y/12)*31+(x/24)
                        val offset=((block*1103515245+12345) ushr 28) % 13
                        val q=src[y*w+(x+offset-6).coerceIn(0,w-1)]
                        r=((q shr 16) and 255)/255f;g=((q shr 8) and 255)/255f;b=(q and 255)/255f
                        if((y/12)%4==0){r=mix(r,1f,.12f);b=mix(b,1f,.12f)}
                    }
                    Look.RGB_SPLIT -> {
                        val src = sourcePixels!!
                        val shift = 12
                        val left = src[y * w + (x - shift).coerceIn(0, w - 1)]
                        val right = src[y * w + (x + shift).coerceIn(0, w - 1)]
                        r = ((left shr 16) and 255) / 255f
                        g = g * 0.92f + 0.025f
                        b = (right and 255) / 255f
                        val fringe = (kotlin.math.abs(r - b) * 0.22f).coerceIn(0f, 0.16f)
                        r += fringe; b += fringe * 0.55f
                    }
                    Look.VHS -> {
                        val src = sourcePixels!!
                        val rowPhase = (y / 3) % 7
                        val tracking = if (rowPhase == 0) 10 else if (rowPhase == 1) -6 else 0
                        val q = src[y * w + (x + tracking + ((y * 13) % 5 - 2)).coerceIn(0, w - 1)]
                        r = mix(r, ((q shr 16) and 255) / 255f, 0.62f)
                        g = mix(g, ((q shr 8) and 255) / 255f, 0.48f)
                        b = mix(b, (q and 255) / 255f, 0.62f)
                        val scan = if (y % 3 == 0) 0.70f else if (y % 3 == 1) 0.88f else 1f
                        val noise = noise(x / 9, y / 2) * 0.075f
                        r = r * scan + noise
                        g = g * scan + noise * 0.72f + 0.018f
                        b = b * scan + noise * 1.15f
                        if (y % 97 in 0..2) { r += 0.12f; g += 0.08f; b += 0.14f }
                    }
                    Look.PIXEL_SORT -> {
                        val src = sourcePixels!!
                        if (l > 0.42f) {
                            val segment = (x / 24) * 24
                            val rowSeed = (y * 37 + segment * 17)
                            val length = 18 + (kotlin.math.abs(rowSeed) % 72)
                            val direction = if ((y / 5) % 2 == 0) 1 else -1
                            val offset = (x % 24) + (y % 4) * 7
                            val sx = (x + direction * (offset % length)).coerceIn(0, w - 1)
                            val q = src[y * w + sx]
                            val amount = ((l - 0.42f) * 2.1f).coerceIn(0f, 0.92f)
                            r = mix(r, ((q shr 16) and 255) / 255f, amount)
                            g = mix(g, ((q shr 8) and 255) / 255f, amount)
                            b = mix(b, (q and 255) / 255f, amount)
                        }
                    }
                    Look.SCANLINES -> {
                        val scan=if(y%4<2) .78f else 1f
                        r*=scan;g*=scan;b*=scan
                        val n=noise(x/5,y/8)*.018f;r+=n;g+=n;b+=n
                    }
                    Look.PRISM -> {
                        val shift=(l-.5f)*5f
                        val src=sourcePixels!!
                        val pr=src[y*w+(x+shift.toInt()).coerceIn(0,w-1)]
                        val pb=src[y*w+(x-shift.toInt()).coerceIn(0,w-1)]
                        r=((pr shr 16) and 255)/255f
                        b=(pb and 255)/255f
                        g=mix(g,l,.12f)
                        val spectral=(1f-kotlin.math.abs(l-.5f)*1.65f).coerceIn(0f,1f)
                        r+=spectral*.045f;b+=spectral*.06f
                    }
                    Look.LIQUID_CHROME -> {
                        val wave = kotlin.math.abs(kotlin.math.sin(l * 24f + 0.35f))
                        val edge = (kotlin.math.abs(r - g) + kotlin.math.abs(g - b) + kotlin.math.abs(b - r)).coerceIn(0f, 1f)
                        val metal = ((l - 0.42f) * 2.45f + 0.46f).coerceIn(0f, 1f)
                        val reflection = (wave * 0.34f + edge * 0.16f + (l - 0.72f).coerceAtLeast(0f) * 0.9f).coerceIn(0f, 0.72f)
                        r = (metal * 0.72f + reflection * 0.62f + 0.08f).coerceIn(0f, 1f)
                        g = (metal * 0.78f + reflection * 0.72f + 0.10f).coerceIn(0f, 1f)
                        b = (metal * 0.84f + reflection * 0.86f + 0.13f).coerceIn(0f, 1f)
                    }
                    Look.PAPER_MOON -> {
                        val q=((l-.5f)*1.35f+.5f).coerceIn(0f,1f)
                        r=.20f+q*.78f;g=.19f+q*.70f;b=.28f+q*.55f
                        val shadow=(1f-l).coerceIn(0f,1f)*.10f
                        b+=shadow*.45f
                    }
                    Look.NIGHT_BLOOM -> {
                        val src=sourcePixels!!
                        val p0=src[y*w+x]
                        val p1=src[y*w+(x-3).coerceIn(0,w-1)]
                        val p2=src[y*w+(x+3).coerceIn(0,w-1)]
                        val p3=src[(y-3).coerceIn(0,h-1)*w+x]
                        val p4=src[(y+3).coerceIn(0,h-1)*w+x]
                        val glow=brightLuma(p0)+brightLuma(p1)+brightLuma(p2)+brightLuma(p3)+brightLuma(p4)
                        val base=(l*.30f).coerceIn(0f,1f)
                        r=base*.52f+glow*.12f
                        g=base*.72f+glow*.20f
                        b=base*1.28f+glow*.34f
                    }
                    Look.SOLAR_FLARE -> {
                        val src = sourcePixels!!
                        val streak = maxOf(
                            brightLuma(src[y * w + (x - 28).coerceIn(0, w - 1)]),
                            brightLuma(src[y * w + (x - 14).coerceIn(0, w - 1)]),
                            brightLuma(src[y * w + (x + 14).coerceIn(0, w - 1)]),
                            brightLuma(src[y * w + (x + 28).coerceIn(0, w - 1)])
                        )
                        val core = (streak * 2.2f).coerceIn(0f, 0.78f)
                        val line = (streak * 1.4f).coerceIn(0f, 0.42f)
                        r += core * 1.0f + line * 0.38f
                        g += core * 0.48f + line * 0.28f
                        b += core * 0.12f + line * 0.18f
                    }
                    Look.TOPOGRAPHIC -> {
                        val bands=(l*12f).toInt()
                        val line=1f-((l*12f)%1f)
                        val (qr,qg,qb)=when(bands%6) {
                            0 -> Triple(.04f,.10f,.24f)
                            1 -> Triple(.08f,.32f,.42f)
                            2 -> Triple(.22f,.52f,.42f)
                            3 -> Triple(.72f,.68f,.38f)
                            4 -> Triple(.82f,.38f,.26f)
                            else -> Triple(.42f,.22f,.48f)
                        }
                        val contour=if(line<.055f) .42f else 1f
                        r=qr*contour;g=qg*contour;b=qb*contour
                    }
                    Look.ECHO_MAP -> {
                        val src = sourcePixels!!
                        val echo = src[y * w + (x - 9).coerceIn(0, w - 1)]
                        val above = src[(y - 3).coerceIn(0, h - 1) * w + x]
                        val below = src[(y + 3).coerceIn(0, h - 1) * w + x]
                        val edge = (kotlin.math.abs(brightLuma(above) - brightLuma(below)) * 3.5f).coerceIn(0f, 1f)
                        val contour = 1f - (kotlin.math.abs(((l * 9f) % 1f) - 0.5f) * 2f)
                        val ink = if (contour > 0.90f) 0.78f else 0.18f
                        r = mix(r * 0.42f, 0.10f + edge * 0.08f, 0.45f) + ink * 0.06f
                        g = mix(g * 0.46f, 0.42f + edge * 0.32f, 0.52f) + ink * 0.12f
                        b = mix(b * 0.58f, 0.72f + edge * 0.22f, 0.52f) + ink * 0.08f
                        r = mix(r, ((echo shr 16) and 255) / 255f, 0.14f)
                        g = mix(g, ((above shr 8) and 255) / 255f, 0.10f)
                    }
                    Look.MONOLITH -> {
                        val shadow = (1f - l).coerceIn(0f, 1f)
                        val highlight = ((l - 0.58f) * 2.1f).coerceIn(0f, 1f)
                        r = 0.025f + r * 0.24f + highlight * 0.58f
                        g = 0.075f + g * 0.32f + highlight * 0.38f
                        b = 0.095f + b * 0.38f + highlight * 0.22f
                        r += shadow * 0.015f; g += shadow * 0.025f; b += shadow * 0.035f
                    }
                    Look.DREAMSTATE -> {
                        val wave = (kotlin.math.sin(y * 0.018f + x * 0.004f) * 0.5f + 0.5f)
                        val aurora = (wave * 0.72f + l * 0.28f).coerceIn(0f, 1f)
                        val base = ((l - 0.34f) * 1.35f + 0.34f).coerceIn(0f, 1f)
                        r = base * (0.18f + aurora * 0.62f) + (1f - wave) * 0.10f
                        g = base * (0.26f + wave * 0.92f) + aurora * 0.08f
                        b = base * (0.42f + (1f - aurora) * 0.70f) + wave * 0.12f
                    }
                    Look.CHROMA_FOG -> {
                        val fog = (0.34f + (1f - l) * 0.20f).coerceIn(0f, 0.56f)
                        val horizon = (0.5f + 0.5f * kotlin.math.sin(y * 0.009f + x * 0.002f))
                        val fogR = 0.12f + horizon * 0.18f
                        val fogG = 0.52f + horizon * 0.18f
                        val fogB = 0.72f + horizon * 0.22f
                        r = mix(r, fogR, fog)
                        g = mix(g, fogG, fog * 0.92f)
                        b = mix(b, fogB, fog)
                        val bloomMist = (1f - l) * 0.10f
                        r += bloomMist * 0.12f; g += bloomMist * 0.24f; b += bloomMist * 0.42f
                    }
                    Look.AFTER_HOURS -> {
                        val shadow = (1f - l).coerceIn(0f, 1f)
                        val lamp = ((l - 0.48f) * 1.8f).coerceIn(0f, 0.8f)
                        r = r * 0.62f + lamp * 0.34f + 0.008f
                        g = g * 0.70f + lamp * 0.18f + 0.012f
                        b = b * 1.12f + shadow * 0.045f + 0.025f
                    }
                    Look.DAYDREAM -> {
                        val glow = (l - 0.30f).coerceAtLeast(0f) * 0.42f
                        r = r * 0.78f + 0.16f + glow * 0.72f
                        g = g * 0.76f + 0.13f + glow * 0.52f
                        b = b * 0.82f + 0.12f + glow * 0.68f
                        val veil = (1f - l) * 0.10f
                        r += veil; g += veil * 0.72f; b += veil * 0.90f
                    }
                    Look.BLUE_HOUR -> {
                        val shadow = (1f - l).coerceIn(0f, 1f)
                        val warmHighlight = (l - 0.56f).coerceAtLeast(0f)
                        r = r * 0.66f + warmHighlight * 0.30f + 0.015f
                        g = g * 0.86f + shadow * 0.035f
                        b = b * 1.28f + shadow * 0.14f
                    }
                    Look.RED_ROOM -> {
                        val redLight = (r * 0.62f + l * 0.38f).coerceIn(0f, 1f)
                        r = redLight * 1.08f + 0.025f
                        g = g * 0.62f + l * 0.055f
                        b = b * 0.68f + l * 0.035f
                    }
                    Look.OIL_SLICK -> {
                        val thickness = l * 2.5f + sin(x * 0.015f + y * 0.015f) * 0.25f
                        val tau = 6.28318f
                        val ir = 0.5f + 0.5f * cos(tau * (thickness + 0.00f))
                        val ig = 0.5f + 0.5f * cos(tau * (thickness + 0.33f))
                        val ib = 0.5f + 0.5f * cos(tau * (thickness + 0.67f))
                        val mask = smoothstep(0.15f, 0.9f, l)
                        val rr = r * 0.6f + ir * 0.7f
                        val gg = g * 0.6f + ig * 0.7f
                        val bb = b * 0.6f + ib * 0.7f
                        r = mix(r, rr, mask)
                        g = mix(g, gg, mask)
                        b = mix(b, bb, mask)
                    }
                    Look.FROST -> {
                        val src = sourcePixels!!
                        var ar=0f; var ag=0f; var ab=0f
                        for (oy in -6..6 step 3) for (ox in -6..6 step 3) {
                            val q=src[(y+oy).coerceIn(0,h-1)*w+(x+ox).coerceIn(0,w-1)]
                            ar += ((q shr 16) and 255)/255f; ag += ((q shr 8) and 255)/255f; ab += (q and 255)/255f
                        }
                        r = mix(r, ar/25f, 0.62f)*0.78f+0.06f
                        g = mix(g, ag/25f, 0.62f)*0.90f+0.07f
                        b = mix(b, ab/25f, 0.62f)*1.16f+0.12f
                    }
                    Look.MERCURY -> {
                        val ridge = kotlin.math.abs(kotlin.math.sin(l * 18f + (r - b) * 2.2f))
                        val metal = ((l - 0.38f) * 1.55f + 0.43f).coerceIn(0f, 1f)
                        val spec = (ridge * 0.12f + (l - 0.72f).coerceAtLeast(0f) * 0.26f)
                        r = metal * 0.84f + spec * 0.82f
                        g = metal * 0.89f + spec * 0.90f
                        b = metal * 0.96f + spec
                    }
                    Look.ARCHIVE -> {
                        val curve = ((l - 0.44f) * 0.88f + 0.50f).coerceIn(0f, 1f)
                        val grain = noise(x / 2, y / 2) * 0.028f
                        r = mix(r, curve * 0.94f + 0.045f, 0.30f) + grain
                        g = mix(g, curve * 0.91f + 0.035f, 0.30f) + grain * 0.82f
                        b = mix(b, curve * 0.86f + 0.025f, 0.34f) + grain * 0.65f
                    }
                    Look.GHOST_FRAME -> {
                        val src = sourcePixels!!
                        val ghost = src[(y - 3).coerceIn(0, h - 1) * w + (x - 12).coerceIn(0, w - 1)]
                        val gr = ((ghost shr 16) and 255) / 255f
                        val gg = ((ghost shr 8) and 255) / 255f
                        val gb = (ghost and 255) / 255f
                        val edge = (kotlin.math.abs(l - brightLuma(ghost) - 0.06f) * 3.2f).coerceIn(0f, 1f)
                        r = mix(r, gr * 0.72f + 0.28f, 0.48f + edge * 0.22f)
                        g = mix(g, gg * 0.78f + 0.18f, 0.36f + edge * 0.16f)
                        b = mix(b, gb * 0.72f + 0.30f, 0.52f + edge * 0.22f)
                    }
                    Look.PRISMATIC -> {
                        val src = sourcePixels!!
                        val shift = (8f + l * 10f).toInt()
                        val pr = src[y * w + (x + shift).coerceIn(0, w - 1)]
                        val pb = src[y * w + (x - shift).coerceIn(0, w - 1)]
                        val spectral = (1f - kotlin.math.abs(l - 0.5f) * 1.45f).coerceIn(0f, 1f)
                        r = ((pr shr 16) and 255) / 255f + spectral * 0.22f
                        g = mix(g, 0.5f + l * 0.5f, 0.24f)
                        b = (pb and 255) / 255f + spectral * 0.26f
                    }
                    Look.DEAD_NATURE -> {
                        // Aerochrome-inspired false color: isolate green foliage, mute the rest.
                        val greenAdvantage = (g - maxOf(r * 0.82f, b) - 0.018f).coerceIn(0f, 0.34f)
                        val vegetation = (greenAdvantage * 3.9f).coerceIn(0f, 1f) *
                            ((maxOf(r, g, b) - minOf(r, g, b)) * 2.2f).coerceIn(0f, 1f)
                        val mutedR = (mix(r, l, 0.58f) * 1.02f + 0.025f).coerceIn(0f, 1f)
                        val mutedG = (mix(g, l, 0.58f) * 0.91f + 0.012f).coerceIn(0f, 1f)
                        val mutedB = (mix(b, l, 0.58f) * 0.84f + 0.010f).coerceIn(0f, 1f)
                        val foliageR = (0.22f + l * 0.78f).coerceIn(0f, 1f)
                        val foliageG = (0.018f + l * 0.19f).coerceIn(0f, 1f)
                        val foliageB = (0.035f + l * 0.24f).coerceIn(0f, 1f)
                        r = mix(mutedR, foliageR, vegetation)
                        g = mix(mutedG, foliageG, vegetation)
                        b = mix(mutedB, foliageB, vegetation)
                    }
                    Look.PARALLAX -> {
                        val src = sourcePixels!!
                        val nx = x / w.toFloat()
                        val ny = y / h.toFloat()
                        val band = (kotlin.math.sin(ny * 18f + nx * 5f) * 0.5f + 0.5f)
                        val dx = (if (band > 0.68f) 5 else if (band < 0.22f) -3 else 0)
                        val dy = if (band > 0.82f) 2 else 0
                        val q = src[(y + dy).coerceIn(0, h - 1) * w + (x + dx).coerceIn(0, w - 1)]
                        r = mix(r, ((q shr 16) and 255) / 255f, 0.58f)
                        g = mix(g, ((q shr 8) and 255) / 255f, 0.58f)
                        b = mix(b, (q and 255) / 255f, 0.58f)
                        if (dx != 0) { r += 0.035f; b += 0.045f }
                    }
                    Look.SEVENTY -> {
                        val curve = ((l - 0.42f) * 0.92f + 0.49f).coerceIn(0f, 1f)
                        val grain = noise(x, y) * 0.032f
                        r = r * 0.78f + curve * 0.28f + 0.045f + grain
                        g = g * 0.72f + curve * 0.30f + 0.028f + grain
                        b = b * 0.64f + curve * 0.30f + 0.012f + grain * 0.7f
                    }
                    Look.SILVER_SCREEN -> {
                        val silver = ((l - 0.46f) * 1.24f + 0.49f).coerceIn(0f, 1f)
                        val cool = (1f - l) * 0.018f
                        r = silver * 0.98f + cool * 0.25f
                        g = silver
                        b = silver * 1.015f + cool
                    }
                    Look.TOKYO_98 -> {
                        val curve = ((l - 0.46f) * 1.02f + 0.48f).coerceIn(0f, 1f)
                        r = r * 0.91f + curve * 0.055f + 0.012f
                        g = g * 0.94f + curve * 0.025f + 0.012f
                        b = b * 1.04f + curve * 0.045f + 0.022f
                        val grain = noise(x / 2, y / 2) * 0.018f
                        r += grain; g += grain; b += grain
                    }
                    Look.TUNGSTEN -> {
                        val warm = (l * 0.72f + r * 0.28f).coerceIn(0f,1f)
                        val coolShadow = (1f-l).coerceIn(0f,1f)
                        r = r*1.12f + warm*0.14f + 0.035f
                        g = g*0.96f + warm*0.045f + 0.008f
                        b = b*0.72f + coolShadow*0.045f
                    }
                    Look.HALO -> {
                        // Restored luminous halo treatment, mirrored by the AGSL shader.
                        val src = sourcePixels!!
                        val center = brightLuma(src[y * w + x])
                        val left = brightLuma(src[y * w + (x - 6).coerceIn(0, w - 1)])
                        val right = brightLuma(src[y * w + (x + 6).coerceIn(0, w - 1)])
                        val up = brightLuma(src[(y - 6).coerceIn(0, h - 1) * w + x])
                        val down = brightLuma(src[(y + 6).coerceIn(0, h - 1) * w + x])
                        val aura = maxOf(center, left, right, up, down).times(2.8f).coerceIn(0f, 0.78f)
                        r += aura
                        g += aura * 0.72f
                        b += aura * 0.46f
                    }
                    Look.SALVATION -> {
                        // The former HALO luminous treatment, retained under its new ECSTATIC identity.
                        val src = sourcePixels!!
                        // Source-driven plus-shaped highlight field: center and four axial arms.
                        val center = brightLuma(src[y * w + x])
                        val leftNear = brightLuma(src[y * w + (x - 6).coerceIn(0, w - 1)])
                        val leftFar = brightLuma(src[y * w + (x - 12).coerceIn(0, w - 1)])
                        val rightNear = brightLuma(src[y * w + (x + 6).coerceIn(0, w - 1)])
                        val rightFar = brightLuma(src[y * w + (x + 12).coerceIn(0, w - 1)])
                        val upNear = brightLuma(src[(y - 6).coerceIn(0, h - 1) * w + x])
                        val upFar = brightLuma(src[(y - 12).coerceIn(0, h - 1) * w + x])
                        val downNear = brightLuma(src[(y + 6).coerceIn(0, h - 1) * w + x])
                        val downFar = brightLuma(src[(y + 12).coerceIn(0, h - 1) * w + x])
                        val glow = maxOf(center, leftNear, leftFar, rightNear, rightFar, upNear, upFar, downNear, downFar)
                        val aura = (glow * 2.8f).coerceIn(0f, 0.78f)
                        r += aura; g += aura * 0.72f; b += aura * 0.46f
                    }
                    Look.CROSSFADE -> {
                        val shadow = (1f - l).coerceIn(0f, 1f)
                        val highlight = l.coerceIn(0f, 1f)
                        r = mix(r, 0.10f + highlight * 0.98f, 0.48f)
                        g = mix(g, 0.10f + highlight * 0.78f + shadow * 0.04f, 0.42f)
                        b = mix(b, 0.18f + shadow * 0.82f, 0.52f)
                    }
                    Look.DEEPWATER -> {
                        val depth = (1f-l).coerceIn(0f,1f)
                        r = r*0.42f + depth*0.012f
                        g = g*0.78f + 0.055f + depth*0.08f
                        b = b*1.34f + 0.12f + depth*0.10f
                    }
                    Look.PRINT_ERROR -> {
                        val n = noise(x / 3, y / 3) * 0.035f
                        val dot = if ((x / 3 + y / 3) % 2 == 0) 0.025f else -0.012f
                        val shiftR = if ((x / 9) % 2 == 0) 0.035f else -0.012f
                        val shiftB = if ((y / 7) % 2 == 0) 0.028f else -0.018f
                        r += n + dot + shiftR
                        g += n * 0.35f + dot * 0.25f
                        b += n - dot + shiftB
                    }
                    Look.SOLARIZE -> {
                        val threshold = 0.52f
                        val band = (1f - abs(l - threshold) * 1.55f).coerceIn(0f, 1f)
                        val inverted = 1f - l
                        val solar = if (l > threshold) mix(l, inverted, 0.72f) else (l * 1.08f).coerceIn(0f, 1f)
                        val tone = mix(l, solar, 0.82f)
                        r = mix(r, tone * 1.06f + band * 0.035f, 0.58f)
                        g = mix(g, tone * 0.98f + band * 0.018f, 0.58f)
                        b = mix(b, tone * 0.92f + band * 0.055f, 0.58f)
                    }
                    Look.CRT_PHOSPHOR -> {
                        val scan = if (y % 3 == 0) 0.91f else 1f
                        val edgeX = (x / w.toFloat() - 0.5f) * 2f
                        val edgeY = (y / h.toFloat() - 0.5f) * 2f
                        val curve = (1f - (edgeX * edgeX + edgeY * edgeY) * 0.055f).coerceIn(0.84f, 1f)
                        when (x % 3) {
                            0 -> { r *= 1.10f; g *= 0.94f; b *= 0.94f }
                            1 -> { r *= 0.94f; g *= 1.10f; b *= 0.94f }
                            else -> { r *= 0.94f; g *= 0.94f; b *= 1.10f }
                        }
                        r *= scan * curve
                        g *= scan * curve
                        b *= scan * curve
                    }
                    Look.PIXEL_MELT -> {
                        val src = sourcePixels!!
                        val column = x / 8
                        val seedWave = sin(column * 127.1f + 311.7f) * 43758.5453f
                        val random = seedWave - kotlin.math.floor(seedWave)
                        val dripLength = 8 + (random * 31f).toInt()
                        val displacement = if (l > 0.34f) ((l - 0.34f) * 22f).toInt() + (random * 9f).toInt() else 0
                        val sy = (y - (displacement % dripLength)).coerceIn(0, h - 1)
                        val q = src[sy * w + x]
                        val amount = if (displacement > 0) (0.22f + l * 0.42f).coerceIn(0f, 0.62f) else 0f
                        r = mix(r, ((q shr 16) and 255) / 255f, amount)
                        g = mix(g, ((q shr 8) and 255) / 255f, amount)
                        b = mix(b, (q and 255) / 255f, amount)
                    }
                    Look.WHITE_TRASH -> {
                        val greenMask = smoothstep(0.02f, 0.25f, g - b * 0.85f)
                        val yellowMask = smoothstep(0.05f, 0.35f, (r + g) * 0.5f - b)
                        val foliage = maxOf(greenMask, yellowMask * 0.85f).coerceIn(0f, 1f)
                        val skyMask = smoothstep(0.05f, 0.35f, b - maxOf(r, g) * 0.85f)
                        val white = ((l * 1.35f + foliage * 0.35f).coerceIn(0f, 1f)).pow(0.85f)
                        val fr = white
                        val fg = white * 0.96f
                        val fb = white * 0.95f
                        val br = (mix(b, l, 0.65f) * 0.95f)
                        val bg = (mix(g, l, 0.65f) * 0.92f)
                        val bb = (mix(r, l, 0.65f) * 0.90f)
                        val sr = r * 0.15f
                        val sg = g * 0.42f
                        val sb = b * 0.55f
                        r = mix(mix(br, fr, foliage), sr, skyMask)
                        g = mix(mix(bg, fg, foliage), sg, skyMask)
                        b = mix(mix(bb, fb, foliage), sb, skyMask)
                        r = smoothstep(0.03f, 0.97f, r).coerceIn(0f, 1f)
                        g = smoothstep(0.03f, 0.97f, g).coerceIn(0f, 1f)
                        b = (smoothstep(0.03f, 0.97f, b) + (1f - l) * 0.04f).coerceIn(0f, 1f)
                    }
                    Look.PHOSPHOROUS -> {
                        val uvx = x / w.toFloat()
                        val uvy = y / h.toFloat()
                        val cellX = kotlin.math.floor(uvx * 1000f)
                        val cellY = kotlin.math.floor(uvy * 1000f)
                        val hash = sin(cellX * 12.9898f + cellY * 78.233f + 1f) * 43758.5453f
                        val grain = (hash - kotlin.math.floor(hash) - 0.5f) * 0.07f
                        val signal = (l.coerceAtLeast(0f).pow(0.72f) + grain).coerceIn(0f, 1f)
                        val aspect = w.toFloat() / h.toFloat()
                        val dx = (uvx - 0.5f) * aspect
                        val dy = uvy - 0.5f
                        val dist = kotlin.math.sqrt(dx * dx + dy * dy)
                        val vignette = 1f - 0.32f * smoothstep(0.35f, 0.78f, dist)
                        val glow = signal.pow(3f) * 0.18f
                        r = (0.035f * signal + 0.025f * glow) * vignette
                        g = (0.72f * signal + 0.20f * glow) * vignette
                        b = (0.22f * signal + 0.07f * glow) * vignette
                    }
                    Look.SHADEWAVE -> {
                        val src = sourcePixels!!
                        fun lumAt(sx: Int, sy: Int): Float {
                            val q = src[sy.coerceIn(0, h - 1) * w + sx.coerceIn(0, w - 1)]
                            return (0.299f * ((q shr 16) and 255) + 0.587f * ((q shr 8) and 255) + 0.114f * (q and 255)) / 255f
                        }
                        val dx = lumAt(x + 1, y) - lumAt(x - 1, y)
                        val dy = lumAt(x, y + 1) - lumAt(x, y - 1)
                        val grad = kotlin.math.sqrt(dx * dx + dy * dy) * 4.5f
                        val angle = atan2(dy, dx) / 6.28318f + 0.5f
                        val rr = 0.5f + 0.5f * cos(6.28318f * angle)
                        val gg = 0.5f + 0.5f * cos(6.28318f * (angle + 0.33f))
                        val bb = 0.5f + 0.5f * cos(6.28318f * (angle + 0.67f))
                        val strength = grad.coerceIn(0f, 1.5f)
                        r = 0.08f + rr * strength
                        g = 0.09f + gg * strength
                        b = 0.11f + bb * strength
                    }
                    Look.DYINGLIGHT -> {
                        // Color night grade: cool blue shadows, cyan-biased mids, warm practical highlights.
                        val shadowMask = 1f - smoothstep(0.08f, 0.62f, l)
                        val highlightMask = smoothstep(0.58f, 0.94f, l)
                        var nr = r * 0.78f
                        var ng = g * 0.86f
                        var nb = b * 1.12f
                        nr = (nr - 0.5f) * 1.16f + 0.5f + 0.006f * shadowMask + 0.075f * highlightMask
                        ng = (ng - 0.5f) * 1.16f + 0.5f + 0.018f * shadowMask + 0.026f * highlightMask
                        nb = (nb - 0.5f) * 1.16f + 0.5f + 0.052f * shadowMask - 0.004f * highlightMask
                        val uvx = x / w.toFloat()
                        val uvy = y / h.toFloat()
                        val aspect = w.toFloat() / h.toFloat()
                        val dx = (uvx - 0.5f) * aspect
                        val dy = uvy - 0.5f
                        val dist = kotlin.math.sqrt(dx * dx + dy * dy)
                        val vignette = 1f - 0.20f * smoothstep(0.30f, 0.82f, dist)
                        val cellX = kotlin.math.floor(uvx * 1100f)
                        val cellY = kotlin.math.floor(uvy * 1100f)
                        val hash = sin(cellX * 12.9898f + cellY * 78.233f).toDouble() * 43758.5453
                        val grain = ((hash - kotlin.math.floor(hash)) - 0.5).toFloat() * 0.018f
                        r = (nr * vignette + grain).coerceIn(0f, 1f)
                        g = (ng * vignette + grain).coerceIn(0f, 1f)
                        b = (nb * vignette + grain).coerceIn(0f, 1f)
                    }
                    Look.BLACKSTAR -> {
                        val src = sourcePixels!!
                        val shadowMask = 1f - smoothstep(0.10f, 0.72f, l)
                        val baseR = r * (0.82f + (0.40f - 0.82f) * shadowMask)
                        val baseG = g * (0.88f + (0.48f - 0.88f) * shadowMask)
                        val baseB = b * (1.02f + (0.68f - 1.02f) * shadowMask)
                        val rayStep = (minOf(w, h) * 0.003f).coerceIn(2f, 10f).toInt()
                        val streak = (
                            brightAt(src, w, h, x + rayStep, y) +
                            brightAt(src, w, h, x - rayStep, y) +
                            brightAt(src, w, h, x, y + rayStep) +
                            brightAt(src, w, h, x, y - rayStep)
                        ) * 0.18f + (
                            brightAt(src, w, h, x + rayStep * 2, y) +
                            brightAt(src, w, h, x - rayStep * 2, y) +
                            brightAt(src, w, h, x, y + rayStep * 2) +
                            brightAt(src, w, h, x, y - rayStep * 2)
                        ) * 0.09f
                        val core = smoothstep(0.76f, 0.99f, l)
                        r = (baseR + 0.30f * (streak + core * 0.10f)).coerceIn(0f, 1f)
                        g = (baseG + 0.43f * (streak + core * 0.10f)).coerceIn(0f, 1f)
                        b = (baseB + 0.72f * (streak + core * 0.10f)).coerceIn(0f, 1f)
                    }

                    Look.NEVER_YOUNG -> {
                        val src = sourcePixels!!
                        val uvx = x / w.toFloat()
                        val uvy = y / h.toFloat()
                        val leakBand = (1f - kotlin.math.abs(uvx * 0.82f + uvy * 0.48f - 0.48f) / 0.34f).coerceIn(0f, 1f)
                        val edgeLeak = (1f - uvx).coerceIn(0f, 1f)
                        val leak = (leakBand * leakBand * 0.82f + edgeLeak * edgeLeak * 0.22f).coerceIn(0f, 1f)
                        val glow = (
                            brightAt(src, w, h, x - 6, y) + brightAt(src, w, h, x + 6, y) +
                            brightAt(src, w, h, x, y - 6) + brightAt(src, w, h, x, y + 6)
                        ) * 0.42f
                        val grain = noise(x / 2, y / 2) * 0.052f
                        val fadedShadow = (1f - l).coerceIn(0f, 1f) * 0.075f
                        r = (r * 1.20f + 0.105f + glow * 0.92f + leak * 0.42f + fadedShadow + grain).coerceIn(0f, 1f)
                        g = (g * 1.06f + 0.045f + glow * 0.38f + leak * 0.16f + fadedShadow * 0.72f + grain * 0.72f).coerceIn(0f, 1f)
                        b = (b * 0.76f + 0.025f + glow * 0.12f + leak * 0.045f + fadedShadow * 0.42f + grain * 0.48f).coerceIn(0f, 1f)
                    }
                    Look.FRIENDS -> {
                        // Edge-aware velvet diffusion: neighboring source colors are weighted by
                        // luminance similarity, while source micro-relief survives as tactile detail.
                        val src = sourcePixels!!
                        val radius = maxOf(1, minOf(w, h) / 900)
                        val qL = src[y * w + (x - radius).coerceIn(0, w - 1)]
                        val qR = src[y * w + (x + radius).coerceIn(0, w - 1)]
                        val qU = src[(y - radius).coerceIn(0, h - 1) * w + x]
                        val qD = src[(y + radius).coerceIn(0, h - 1) * w + x]
                        val qNW = src[(y - radius).coerceIn(0, h - 1) * w + (x - radius).coerceIn(0, w - 1)]
                        val qNE = src[(y - radius).coerceIn(0, h - 1) * w + (x + radius).coerceIn(0, w - 1)]
                        val qSW = src[(y + radius).coerceIn(0, h - 1) * w + (x - radius).coerceIn(0, w - 1)]
                        val qSE = src[(y + radius).coerceIn(0, h - 1) * w + (x + radius).coerceIn(0, w - 1)]
                        val colors = intArrayOf(qL, qR, qU, qD, qNW, qNE, qSW, qSE)
                        var sumR = 0f; var sumG = 0f; var sumB = 0f; var sumW = 0f
                        var maxNeighbor = 0f
                        for (i in colors.indices) {
                            val q = colors[i]
                            val qr = ((q shr 16) and 255) / 255f
                            val qg = ((q shr 8) and 255) / 255f
                            val qb = (q and 255) / 255f
                            val ql = lumaAt(src, w, h,
                                if (i == 0) x - radius else if (i == 1) x + radius else if (i == 4 || i == 6) x - radius else if (i == 5 || i == 7) x + radius else x,
                                if (i == 2) y - radius else if (i == 3) y + radius else if (i == 4 || i == 5) y - radius else if (i == 6 || i == 7) y + radius else y)
                            val spatial = if (i < 4) 0.82f else 0.58f
                            val weight = spatial * (1f - abs(ql - l) * 2.6f).coerceIn(0.12f, 1f)
                            sumR += qr * weight; sumG += qg * weight; sumB += qb * weight; sumW += weight
                            maxNeighbor = maxOf(maxNeighbor, ql)
                        }
                        val avgR = sumR / sumW
                        val avgG = sumG / sumW
                        val avgB = sumB / sumW
                        val localMean = (lumaAt(src, w, h, x - radius, y) +
                            lumaAt(src, w, h, x + radius, y) +
                            lumaAt(src, w, h, x, y - radius) +
                            lumaAt(src, w, h, x, y + radius)) * 0.25f
                        val gx = (lumaAt(src, w, h, x + radius, y) - lumaAt(src, w, h, x - radius, y)) * 0.5f
                        val gy = (lumaAt(src, w, h, x, y + radius) - lumaAt(src, w, h, x, y - radius)) * 0.5f
                        val edge = kotlin.math.sqrt(gx * gx + gy * gy)
                        val texture = (abs(l - localMean) * 4.2f + edge * 2.0f).coerceIn(0f, 1f)
                        val softAmount = ((0.20f + (1f - texture) * 0.09f) * (1f - edge * 0.55f)).coerceIn(0.12f, 0.28f)
                        val detail = (l - localMean) * (0.10f + texture * 0.18f)
                        val velvetR = mix(r, avgR, softAmount) + detail
                        val velvetG = mix(g, avgG, softAmount) + detail
                        val velvetB = mix(b, avgB, softAmount) + detail
                        val glow = (maxNeighbor - 0.68f).coerceAtLeast(0f) * (0.18f + texture * 0.08f)
                        val shadowLift = (1f - l) * 0.022f
                        r = velvetR * 1.035f + 0.018f + glow * 0.22f + shadowLift + detail * 0.12f
                        g = velvetG * 1.012f + 0.012f + glow * 0.13f + shadowLift * 0.78f + detail * 0.10f
                        b = velvetB * 0.965f + 0.012f + glow * 0.055f + shadowLift * 0.58f + detail * 0.08f
                    }
                    Look.DISSOLVE -> {
                        // Chromatic outliers dissolve into the nearest colors around them.
                        // A smooth multi-scale field creates irregular patches without a grid overlay.
                        val src = sourcePixels!!
                        val radius = maxOf(2, minOf(w, h) / 220)
                        val qL = src[y * w + (x - radius).coerceIn(0, w - 1)]
                        val qR = src[y * w + (x + radius).coerceIn(0, w - 1)]
                        val qU = src[(y - radius).coerceIn(0, h - 1) * w + x]
                        val qD = src[(y + radius).coerceIn(0, h - 1) * w + x]
                        val qNW = src[(y - radius).coerceIn(0, h - 1) * w + (x - radius).coerceIn(0, w - 1)]
                        val qNE = src[(y - radius).coerceIn(0, h - 1) * w + (x + radius).coerceIn(0, w - 1)]
                        val qSW = src[(y + radius).coerceIn(0, h - 1) * w + (x - radius).coerceIn(0, w - 1)]
                        val qSE = src[(y + radius).coerceIn(0, h - 1) * w + (x + radius).coerceIn(0, w - 1)]
                        var meanR = 0f; var meanG = 0f; var meanB = 0f
                        var nearest = qL
                        var nearestDistance = Float.MAX_VALUE
                        val currentR = r; val currentG = g; val currentB = b
                        val n0r = ((qL shr 16) and 255) / 255f; val n0g = ((qL shr 8) and 255) / 255f; val n0b = (qL and 255) / 255f
                        val n1r = ((qR shr 16) and 255) / 255f; val n1g = ((qR shr 8) and 255) / 255f; val n1b = (qR and 255) / 255f
                        val n2r = ((qU shr 16) and 255) / 255f; val n2g = ((qU shr 8) and 255) / 255f; val n2b = (qU and 255) / 255f
                        val n3r = ((qD shr 16) and 255) / 255f; val n3g = ((qD shr 8) and 255) / 255f; val n3b = (qD and 255) / 255f
                        val n4r = ((qNW shr 16) and 255) / 255f; val n4g = ((qNW shr 8) and 255) / 255f; val n4b = (qNW and 255) / 255f
                        val n5r = ((qNE shr 16) and 255) / 255f; val n5g = ((qNE shr 8) and 255) / 255f; val n5b = (qNE and 255) / 255f
                        val n6r = ((qSW shr 16) and 255) / 255f; val n6g = ((qSW shr 8) and 255) / 255f; val n6b = (qSW and 255) / 255f
                        val n7r = ((qSE shr 16) and 255) / 255f; val n7g = ((qSE shr 8) and 255) / 255f; val n7b = (qSE and 255) / 255f
                        meanR = (n0r+n1r+n2r+n3r+n4r+n5r+n6r+n7r) * 0.125f
                        meanG = (n0g+n1g+n2g+n3g+n4g+n5g+n6g+n7g) * 0.125f
                        meanB = (n0b+n1b+n2b+n3b+n4b+n5b+n6b+n7b) * 0.125f
                        var d=(currentR-n0r)*(currentR-n0r)*0.30f+(currentG-n0g)*(currentG-n0g)*0.59f+(currentB-n0b)*(currentB-n0b)*0.11f
                        nearestDistance=d
                        d=(currentR-n1r)*(currentR-n1r)*0.30f+(currentG-n1g)*(currentG-n1g)*0.59f+(currentB-n1b)*(currentB-n1b)*0.11f
                        if(d<nearestDistance){nearestDistance=d;nearest=qR}
                        d=(currentR-n2r)*(currentR-n2r)*0.30f+(currentG-n2g)*(currentG-n2g)*0.59f+(currentB-n2b)*(currentB-n2b)*0.11f
                        if(d<nearestDistance){nearestDistance=d;nearest=qU}
                        d=(currentR-n3r)*(currentR-n3r)*0.30f+(currentG-n3g)*(currentG-n3g)*0.59f+(currentB-n3b)*(currentB-n3b)*0.11f
                        if(d<nearestDistance){nearestDistance=d;nearest=qD}
                        d=(currentR-n4r)*(currentR-n4r)*0.30f+(currentG-n4g)*(currentG-n4g)*0.59f+(currentB-n4b)*(currentB-n4b)*0.11f
                        if(d<nearestDistance){nearestDistance=d;nearest=qNW}
                        d=(currentR-n5r)*(currentR-n5r)*0.30f+(currentG-n5g)*(currentG-n5g)*0.59f+(currentB-n5b)*(currentB-n5b)*0.11f
                        if(d<nearestDistance){nearestDistance=d;nearest=qNE}
                        d=(currentR-n6r)*(currentR-n6r)*0.30f+(currentG-n6g)*(currentG-n6g)*0.59f+(currentB-n6b)*(currentB-n6b)*0.11f
                        if(d<nearestDistance){nearestDistance=d;nearest=qSW}
                        d=(currentR-n7r)*(currentR-n7r)*0.30f+(currentG-n7g)*(currentG-n7g)*0.59f+(currentB-n7b)*(currentB-n7b)*0.11f
                        if(d<nearestDistance){nearest=qSE}
                        val meanLuma = meanR*0.2126f + meanG*0.7152f + meanB*0.0722f
                        val dr=currentR-meanR; val dg=currentG-meanG; val db=currentB-meanB
                        val outlier=kotlin.math.sqrt(dr*dr*0.30f+dg*dg*0.59f+db*db*0.11f)
                        val cell=maxOf(5,minOf(w,h)/42)
                        val px=x.toFloat()/cell; val py=y.toFloat()/cell
                        val organic=dissolveValueNoise(px*0.72f,py*0.72f)*0.52f+
                            dissolveValueNoise(px*1.65f+19.7f,py*1.65f-8.3f)*0.31f+
                            dissolveValueNoise(px*3.4f-4.1f,py*3.4f+13.2f)*0.17f
                        val patch=smoothstep(-0.18f,0.30f,organic+outlier*1.25f-0.10f)
                        val chromaticMask=smoothstep(0.055f,0.28f,outlier)
                        val amount=(patch*chromaticMask*0.82f).coerceIn(0f,0.78f)
                        val targetR=((nearest shr 16) and 255)/255f
                        val targetG=((nearest shr 8) and 255)/255f
                        val targetB=(nearest and 255)/255f
                        val targetLuma=targetR*0.2126f+targetG*0.7152f+targetB*0.0722f
                        val detail=(l-meanLuma)*0.22f
                        val preserveLuma=(l-targetLuma)*0.42f
                        r=mix(r,(targetR+preserveLuma+detail).coerceIn(0f,1f),amount)
                        g=mix(g,(targetG+preserveLuma+detail).coerceIn(0f,1f),amount)
                        b=mix(b,(targetB+preserveLuma+detail).coerceIn(0f,1f),amount)
                    }
                    Look.ESSENCE -> {
                        // Image-derived topographic relief: broad elevation, local curvature,
                        // and fine contours all come from neighboring source pixels.
                        val src = sourcePixels!!
                        val radius = maxOf(1, minOf(w, h) / 900)
                        val left = lumaAt(src, w, h, x - radius, y)
                        val right = lumaAt(src, w, h, x + radius, y)
                        val up = lumaAt(src, w, h, x, y - radius)
                        val down = lumaAt(src, w, h, x, y + radius)
                        val far = radius * 3
                        val farLeft = lumaAt(src, w, h, x - far, y)
                        val farRight = lumaAt(src, w, h, x + far, y)
                        val farUp = lumaAt(src, w, h, x, y - far)
                        val farDown = lumaAt(src, w, h, x, y + far)
                        val localMean = (left + right + up + down) * 0.25f
                        val farMean = (farLeft + farRight + farUp + farDown) * 0.25f
                        val gx = (right - left) * 0.5f
                        val gy = (down - up) * 0.5f
                        val curvature = localMean - l
                        val broadCurvature = farMean - l
                        val height = (l + curvature * 0.85f + broadCurvature * 0.38f).coerceIn(0f, 1f)
                        val texture = (abs(curvature) * 5f + (abs(gx) + abs(gy)) * 2.4f +
                            abs(broadCurvature) * 1.2f).coerceIn(0f, 1f)
                        val phase = height * 11.5f + (localMean - farMean) * 1.8f
                        val phasePart = phase - kotlin.math.floor(phase)
                        val contourDistance = minOf(phasePart, 1f - phasePart)
                        val contour = 1f - smoothstep(0.018f, 0.085f, contourDistance)
                        val finePhase = height * 27f + curvature * 2.5f
                        val finePart = finePhase - kotlin.math.floor(finePhase)
                        val fineDistance = minOf(finePart, 1f - finePart)
                        val fineContour = (1f - smoothstep(0.012f, 0.055f, fineDistance)) *
                            smoothstep(0.12f, 0.48f, texture) * 0.42f
                        val relief = (0.30f + height * 0.72f).coerceIn(0f, 1f)
                        val lighting = (0.82f - gx * 3.2f - gy * 2.2f + broadCurvature * 1.8f)
                            .coerceIn(0.48f, 1.18f)
                        val ridge = (abs(curvature) * 2.4f + texture * 0.12f).coerceIn(0f, 0.25f)
                        val tone = (relief * lighting + ridge * 0.16f -
                            contour * (0.34f + texture * 0.14f) - fineContour * 0.16f).coerceIn(0f, 1f)
                        r = tone * 1.02f + 0.008f
                        g = tone * 0.99f + 0.008f
                        b = tone * 0.94f + 0.012f
                    }
                    Look.TTDL -> {
                        // Fully image-driven silver-gelatin reconstruction. Every artifact is
                        // gated by source luminance, chroma, and local pixel structure.
                        val src = sourcePixels!!
                        val radius = maxOf(1, minOf(w, h) / 512)
                        val left = lumaAt(src, w, h, x - radius, y)
                        val right = lumaAt(src, w, h, x + radius, y)
                        val up = lumaAt(src, w, h, x, y - radius)
                        val down = lumaAt(src, w, h, x, y + radius)
                        val localMean = (left + right + up + down) * 0.25f
                        val edgeSignal = abs(right - left) + abs(down - up)
                        val chroma = maxOf(r, g, b) - minOf(r, g, b)
                        val localContrast = abs(l - localMean)
                        val texture = (localContrast * 3.2f + edgeSignal * 1.8f + chroma * 0.16f).coerceIn(0f, 1f)
                        val coarseNoise = shaderNoise(x / 3, y / 3)
                        val fineNoise = shaderNoise(x, y)
                        val chemistry = smoothstep(0.025f, 0.17f,
                            localContrast * 1.15f + edgeSignal * 0.55f + chroma * 0.12f) *
                            (0.55f + abs(coarseNoise) * 0.45f)

                        // Broken halftone only emerges where the source itself contains texture.
                        val tone = ((l - 0.34f) * 1.68f + 0.43f).coerceIn(0f, 1f)
                        val shaped = (tone * (0.90f + 0.10f * tone)).coerceIn(0f, 1f)
                        val screenWave = sin((x * 0.73f + y * 0.41f) * 3.14159265f)
                        val quantized = ((shaped + screenWave * 0.035f + 0.0375f) / 0.075f)
                            .let { kotlin.math.floor(it) * 0.075f }.coerceIn(0f, 1f)
                        val halftoneAmount = smoothstep(0.04f, 0.26f, texture) * 0.20f
                        val brokenTone = mix(shaped, quantized, halftoneAmount)

                        // Emulsion damage is signed and texture-gated, never a pasted pattern.
                        val emulsionMask = smoothstep(0.07f, 0.30f, texture + chroma * 0.18f)
                        val emulsionDamage = coarseNoise * emulsionMask * 0.045f
                        val chemicalShift = coarseNoise * chemistry * 0.028f
                        val grain = fineNoise * (0.008f + (1f - l) * 0.020f + texture * 0.010f)
                        val baseTone = (brokenTone + emulsionDamage + chemicalShift + grain).coerceIn(0f, 1f)

                        // Silvering is driven by actual source highlights and nearby bright pixels.
                        val neighborPeak = maxOf(left, right, up, down)
                        val silvering = smoothstep(0.66f, 0.94f, l + neighborPeak * 0.035f) *
                            (0.10f + texture * 0.08f)
                        val silverTone = mix(baseTone, 1f, silvering)

                        // Restrained brown remains a shadow/chroma response, not a global sepia wash.
                        val shadow = 1f - smoothstep(0.06f, 0.48f, l)
                        val warmSource = smoothstep(0.02f, 0.16f, r - maxOf(g, b) * 0.72f)
                        val brown = (shadow * 0.055f + chemistry * 0.040f + warmSource * 0.025f)
                            .coerceIn(0f, 0.12f)
                        r = silverTone + brown * 0.85f
                        g = silverTone + brown * 0.32f
                        b = silverTone - brown * 0.38f
                    }
                    Look.CAMEL_BROWN -> {
                        val src = sourcePixels!!
                        val uvx = x / w.toFloat()
                        val uvy = y / h.toFloat()
                        val band = (1f - kotlin.math.abs(uvx * 0.72f + uvy * 0.54f - 0.46f) / 0.42f).coerceIn(0f, 1f)
                        val leak = band * band * 0.34f + (1f - uvx).coerceIn(0f, 1f).pow(2) * 0.12f
                        val glow = (brightAt(src, w, h, x - 5, y) + brightAt(src, w, h, x + 5, y) +
                            brightAt(src, w, h, x, y - 5) + brightAt(src, w, h, x, y + 5)) * 0.30f
                        val grain = noise(x / 2, y / 2) * 0.026f
                        val faded = (1f - l) * 0.045f
                        val soft = (l - 0.48f) * 0.86f + 0.49f
                        r = (r * 0.78f + soft * 0.20f + 0.095f + glow * 0.48f + leak * 0.28f + faded + grain).coerceIn(0f, 1f)
                        g = (g * 0.70f + soft * 0.17f + 0.060f + glow * 0.23f + leak * 0.12f + faded * 0.72f + grain * 0.72f).coerceIn(0f, 1f)
                        b = (b * 0.56f + soft * 0.11f + 0.025f + glow * 0.07f + leak * 0.035f + faded * 0.40f + grain * 0.42f).coerceIn(0f, 1f)
                    }
                    Look.RHOTMANS_RED -> {
                        val src = sourcePixels!!
                        val gray = 0.2126f * r + 0.7152f * g + 0.0722f * b
                        val redSignal = (r - maxOf(g, b) * 0.72f - 0.10f).coerceAtLeast(0f)
                        val localRed = (
                            ((src[y * w + (x - 3).coerceAtLeast(0)] shr 16) and 255) / 255f +
                            ((src[y * w + (x + 3).coerceAtMost(w - 1)] shr 16) and 255) / 255f
                        ) * 0.5f
                        val grain = noise(x / 2, y / 2) * 0.045f
                        val redPulse = (redSignal * 1.55f + maxOf(0f, localRed - 0.58f) * 0.42f).coerceIn(0f, 0.72f)
                        val dirty = (1f - gray) * 0.035f
                        val crushed = ((gray - 0.12f) * 0.62f + 0.018f).coerceIn(0f, 0.34f)
                        r = (crushed * 0.62f + redPulse * 0.72f + dirty + grain).coerceIn(0f, 0.82f)
                        g = (crushed * 0.36f + redPulse * 0.075f + dirty * 0.30f + grain * 0.42f).coerceIn(0f, 0.34f)
                        b = (crushed * 0.42f + redPulse * 0.11f + 0.012f + grain * 0.55f).coerceIn(0f, 0.38f)
                    }
                    Look.FRACTURE -> {
                        // Irregular spatial plates: each region has its own offset and perspective.
                        val src = sourcePixels!!
                        val cellH = maxOf(1, h / 13)
                        val cellW = maxOf(1, w / 8)
                        val gy = y / cellH
                        val gx = x / cellW
                        val seed = ((gx * 73856093) xor (gy * 19349663)) and 0x7fffffff
                        val irregular = ((seed % 1000) / 1000f - 0.5f)
                        val seam = sin((gy * 1.71f + gx * 0.83f) + irregular * 2.4f)
                        val active = ((gx + gy * 3 + (seed % 5)) % 7 == 0) || (seam > 0.91f)
                        val dx = if (active) (seam * w * 0.042f + irregular * w * 0.018f).toInt() else 0
                        val dy = if (active && gy % 3 == 0) (irregular * h * 0.012f).toInt() else 0
                        val sx = (x + dx).coerceIn(0, w - 1)
                        val sy = (y + dy).coerceIn(0, h - 1)
                        val q = src[sy * w + sx]
                        val edge = if (active && (x % cellW < 2 || y % cellH < 2)) 0.055f else 0f
                        r = (((q shr 16) and 255) / 255f + edge).coerceIn(0f, 1f)
                        g = (((q shr 8) and 255) / 255f + edge * 0.30f).coerceIn(0f, 1f)
                        b = ((q and 255) / 255f - edge * 0.45f).coerceIn(0f, 1f)
                    }
                    Look.WRONG -> {
                        // Pixel-driven false-color remapping from source luminance, chroma and local detail.
                        val src = sourcePixels!!
                        fun wrongLum(q: Int) = (0.2126f * ((q shr 16) and 255) + 0.7152f * ((q shr 8) and 255) + 0.0722f * (q and 255)) / 255f
                        val left = src[y * w + (x - 2).coerceAtLeast(0)]
                        val right = src[y * w + (x + 2).coerceAtMost(w - 1)]
                        val up = src[(y - 2).coerceAtLeast(0) * w + x]
                        val down = src[(y + 2).coerceAtMost(h - 1) * w + x]
                        val gx = wrongLum(right) - wrongLum(left)
                        val gy = wrongLum(down) - wrongLum(up)
                        val localDetail = l - (wrongLum(left) + wrongLum(right) + wrongLum(up) + wrongLum(down)) * 0.25f
                        val tonalBand = kotlin.math.floor(l * 7f + 0.5f) / 7f
                        val tonal = l * 0.72f + tonalBand * 0.28f
                        val shadowMask = 1f - smoothstep(0.22f, 0.52f, l)
                        val highlightMask = smoothstep(0.48f, 0.82f, l)
                        val middleMask = (1f - shadowMask - highlightMask).coerceIn(0f, 1f)
                        val warmMask = smoothstep(0.025f, 0.24f, r - b * 0.72f)
                        val coolMask = smoothstep(0.025f, 0.22f, b - r * 0.68f)
                        val greenMask = smoothstep(0.02f, 0.20f, g - maxOf(r, b) * 0.78f)
                        val shadowR = 0.16f + tonal * 0.28f
                        val shadowG = 0.17f + tonal * 0.22f
                        val shadowB = 0.23f + tonal * 0.34f
                        val middleR = 0.18f + tonal * 0.42f
                        val middleG = 0.27f + tonal * 0.39f
                        val middleB = 0.25f + tonal * 0.28f
                        val highR = 0.53f + tonal * 0.43f
                        val highG = 0.59f + tonal * 0.35f
                        val highB = 0.19f + tonal * 0.22f
                        val mappedR = shadowR * shadowMask + middleR * middleMask + highR * highlightMask
                        val mappedG = shadowG * shadowMask + middleG * middleMask + highG * highlightMask
                        val mappedB = shadowB * shadowMask + middleB * middleMask + highB * highlightMask
                        val edge = (abs(gx) + abs(gy)).times(3.2f).coerceIn(0f, 0.22f)
                        val detail = localDetail * 0.72f
                        r = (mappedR + (r - l) * 0.30f + detail + warmMask * 0.07f - coolMask * 0.05f + greenMask * 0.09f + edge * 0.15f).coerceIn(0f, 1f)
                        g = (mappedG + (g - l) * 0.30f + detail - warmMask * 0.05f + coolMask * 0.04f + greenMask * 0.08f + edge * 0.04f).coerceIn(0f, 1f)
                        b = (mappedB + (b - l) * 0.30f + detail + warmMask * 0.08f + coolMask * 0.09f - greenMask * 0.07f + edge * 0.20f).coerceIn(0f, 1f)
                    }
                    Look.ELSEWHEN -> {
                        // Temporal persistence: three complete tonal states, not channel-separated RGB ghosts.
                        val src = sourcePixels!!
                        val px = (x - w / 42).coerceIn(0, w - 1)
                        val py = (y - h / 68).coerceIn(0, h - 1)
                        val fx = (x + w / 35).coerceIn(0, w - 1)
                        val fy = (y + h / 54).coerceIn(0, h - 1)
                        val past = src[py * w + px]
                        val future = src[fy * w + fx]
                        fun lum(q: Int) = (0.2126f * ((q shr 16) and 255) + 0.7152f * ((q shr 8) and 255) + 0.0722f * (q and 255)) / 255f
                        val p = lum(past)
                        val f = lum(future)
                        val current = l
                        val temporalMask = (sin(x * 0.009f + y * 0.006f) * 0.5f + 0.5f)
                        val oldWeight = 0.18f + temporalMask * 0.18f
                        val futureWeight = 0.12f + (1f - temporalMask) * 0.14f
                        val composite = (current * (1f - oldWeight - futureWeight) + p * oldWeight + f * futureWeight).coerceIn(0f, 1f)
                        val pastTrace = (p - current).coerceAtLeast(0f) * 0.16f
                        val futureTrace = (f - current).coerceAtLeast(0f) * 0.12f
                        r = (composite * 0.96f + pastTrace * 0.42f + futureTrace * 0.12f).coerceIn(0f, 1f)
                        g = (composite * 0.98f + pastTrace * 0.18f + futureTrace * 0.22f).coerceIn(0f, 1f)
                        b = (composite * 1.02f + pastTrace * 0.10f + futureTrace * 0.34f).coerceIn(0f, 1f)
                    }
                    Look.DISCARDED -> {
                        val src = sourcePixels!!
                        val minDim = minOf(w, h).toFloat()
                        val nx = (x - w * 0.5f) / (minDim * 0.5f)
                        val ny = (y - h * 0.5f) / (minDim * 0.5f)
                        val radius = kotlin.math.sqrt(nx * nx + ny * ny)
                        val angle = kotlin.math.atan2(ny, nx)
                        val radialScale = 1f + 0.34f * radius * radius + 0.055f * kotlin.math.sin(angle * 3f + radius * 7f) * radius
                        val sx = (w * 0.5f + nx * radialScale * minDim * 0.5f).toInt().coerceIn(0, w - 1)
                        val sy = (h * 0.5f + ny * radialScale * minDim * 0.5f).toInt().coerceIn(0, h - 1)
                        val chroma = (2f + radius * 5f).toInt()
                        val base = src[sy * w + sx]
                        val red = src[sy * w + (sx + chroma).coerceIn(0, w - 1)]
                        val blue = src[sy * w + (sx - chroma).coerceIn(0, w - 1)]
                        val rr = ((red shr 16) and 255) / 255f
                        val gg = ((base shr 8) and 255) / 255f
                        val bb = (blue and 255) / 255f
                        val warpedLuma = 0.2126f * rr + 0.7152f * gg + 0.0722f * bb
                        val near = src[(sy + 2).coerceIn(0, h - 1) * w + (sx - 2).coerceIn(0, w - 1)]
                        val blurR = ((near shr 16) and 255) / 255f
                        val blurG = ((near shr 8) and 255) / 255f
                        val blurB = (near and 255) / 255f
                        val blurAmount = (radius * 0.24f).coerceIn(0f, 0.24f)
                        val shift = (radius * 0.10f).coerceIn(0f, 0.10f)
                        r = (mix(rr, blurR, blurAmount) * 0.70f + warpedLuma * 0.52f + 0.10f + shift).coerceIn(0f, 1f)
                        g = (mix(gg, blurG, blurAmount) * 0.66f + warpedLuma * 0.20f + 0.025f).coerceIn(0f, 1f)
                        b = (mix(bb, blurB, blurAmount) * 0.92f + warpedLuma * 0.38f + 0.16f + shift * 0.72f).coerceIn(0f, 1f)
                        val halo = brightAt(src, w, h, sx, sy) * (0.18f + radius * 0.24f)
                        r = (r + halo * 0.72f).coerceIn(0f, 1f)
                        g = (g + halo * 0.28f).coerceIn(0f, 1f)
                        b = (b + halo * 0.92f).coerceIn(0f, 1f)
                    }
                    Look.DETACHED -> {
                        val src = sourcePixels!!
                        val scale = minOf(w, h) / 1000f
                        val nx = (x - w * 0.5f) / (w * 0.5f)
                        val ny = (y - h * 0.5f) / (h * 0.5f)
                        val radius2 = nx * nx + ny * ny
                        val pull = 1f - 0.12f * radius2
                        val sx = (w * 0.5f + (x - w * 0.5f) * pull).toInt().coerceIn(0, w - 1)
                        val sy = (h * 0.5f + (y - h * 0.5f) * pull).toInt().coerceIn(0, h - 1)
                        val blurRadius = (1.5f + 10f * radius2) * scale
                        fun sample(px: Int, py: Int): Int =
                            src[py.coerceIn(0, h - 1) * w + px.coerceIn(0, w - 1)]
                        val base = sample(sx, sy)
                        val ox = blurRadius.toInt().coerceAtLeast(1)
                        val oy = (blurRadius * 0.72f).toInt().coerceAtLeast(1)
                        val q1 = sample(sx - ox, sy - oy)
                        val q2 = sample(sx + ox, sy - oy)
                        val q3 = sample(sx - ox, sy + oy)
                        val q4 = sample(sx + ox, sy + oy)
                        val blurR = ((((q1 shr 16) and 255) + ((q2 shr 16) and 255) + ((q3 shr 16) and 255) + ((q4 shr 16) and 255)) / 4f) / 255f
                        val blurG = ((((q1 shr 8) and 255) + ((q2 shr 8) and 255) + ((q3 shr 8) and 255) + ((q4 shr 8) and 255)) / 4f) / 255f
                        val blurB = (((q1 and 255) + (q2 and 255) + (q3 and 255) + (q4 and 255)) / 4f) / 255f
                        val baseR = ((base shr 16) and 255) / 255f
                        val baseG = ((base shr 8) and 255) / 255f
                        val baseB = (base and 255) / 255f
                        val blurAmount = (radius2 * 1.6f + 0.12f).coerceIn(0f, 0.85f)
                        val ghost = sample(sx - (9f * scale).toInt(), sy)
                        var rr = mix(baseR, blurR, blurAmount) * 0.78f + (((ghost shr 16) and 255) / 255f) * 0.22f
                        var gg = mix(baseG, blurG, blurAmount) * 0.78f + (((ghost shr 8) and 255) / 255f) * 0.22f
                        var bb = mix(baseB, blurB, blurAmount) * 0.78f + ((ghost and 255) / 255f) * 0.22f
                        val gray = 0.2126f * rr + 0.7152f * gg + 0.0722f * bb
                        rr = (mix(gray, rr, 0.35f) - 0.45f) * 0.82f + 0.45f
                        gg = (mix(gray, gg, 0.35f) - 0.45f) * 0.82f + 0.45f
                        bb = (mix(gray, bb, 0.35f) - 0.45f) * 0.82f + 0.45f
                        val vignette = (1f - radius2 * 0.12f).coerceIn(0.62f, 1f)
                        r = (rr * 0.94f + 0.018f) * vignette
                        g = (gg * 1.015f + 0.025f) * vignette
                        b = (bb * 0.98f + 0.022f) * vignette
                    }
                    Look.PIXEL_SOUL -> {
                        val levels=5f
                        val d=(noise(x/3,y/3)*.035f)
                        r=((r+d)*levels).toInt()/ (levels-1f)
                        g=((g+d)*levels).toInt()/ (levels-1f)
                        b=((b+d)*levels).toInt()/ (levels-1f)
                    }
                }
                if (preparedMixer != null && mixerOutput != null) {
                    ColorMixerMath.apply(r, g, b, preparedMixer, mixerOutput)
                    r = mixerOutput[0]; g = mixerOutput[1]; b = mixerOutput[2]
                }
                if (hasToneAdjustments) {
                    val needsLumaForLift = p.shadows != 0f || p.highlights != 0f
                    val lum = if (needsLumaForLift) .2126f*r+.7152f*g+.0722f*b else 0f
                    if (p.exposure != 0f) {
                        r *= exposure; g *= exposure; b *= exposure
                    }
                    if (p.contrast != 1f) {
                        r=(r-.5f)*p.contrast+.5f
                        g=(g-.5f)*p.contrast+.5f
                        b=(b-.5f)*p.contrast+.5f
                    }
                    if (p.saturation != 1f) {
                        val gray=.2126f*r+.7152f*g+.0722f*b
                        r=gray+(r-gray)*p.saturation
                        g=gray+(g-gray)*p.saturation
                        b=gray+(b-gray)*p.saturation
                    }
                    if (p.temperature != 0f || p.tint != 0f) {
                        r+=p.temperature*.075f-p.tint*.025f+p.tint*.055f
                        g+=p.tint*.055f
                        b-=p.temperature*.075f-p.tint*.025f
                    }
                    if (needsLumaForLift) {
                        val lift=p.shadows*(1f-lum).coerceIn(0f,1f)*.22f+p.highlights*lum.coerceIn(0f,1f)*.18f
                        r+=lift;g+=lift;b+=lift
                    }
                }
                if(p.vignette>0f) {
                    val nx=(x/(w-1f)-.5f)*2f;val ny=(y/(h-1f)-.5f)*2f
                    val f=(1f-p.vignette*.58f*(nx*nx+ny*ny).coerceIn(0f,2f)).coerceIn(.25f,1f)
                    r*=f;g*=f;b*=f
                }
                if(p.grain>0f) {val n=noise(x,y)*p.grain*.075f;r+=n;g+=n;b+=n}
                val outputPixel = (0xFF shl 24) or (to8(r) shl 16) or (to8(g) shl 8) or to8(b)
                if (tracePixelEnabled && x == tracePixelX && y == tracePixelY) {
                    val sourceRed = (c shr 16) and 255
                    val sourceGreen = (c shr 8) and 255
                    val sourceBlue = c and 255
                    val outputRed = (outputPixel shr 16) and 255
                    val outputGreen = (outputPixel shr 8) and 255
                    val outputBlue = outputPixel and 255
                    DebugLog.perf("PIXEL_TRACE", "LOOK=${look.name} · Pixel=(${x},${y}) · Source=RGB(${sourceRed},${sourceGreen},${sourceBlue}) · Output=RGB(${outputRed},${outputGreen},${outputBlue})")
                }
                blockPixels[pixelIndex] = outputPixel
                }
            }
            val effectNanos = if (deepProfiling) System.nanoTime() - effectStarted else 0L
            val writeStarted = if (deepProfiling) System.nanoTime() else 0L
            bitmap.setPixels(blockPixels,0,w,0,blockTop,w,rowsInBlock)
            val writeNanos = if (deepProfiling) System.nanoTime() - writeStarted else 0L
            val blockElapsed = System.nanoTime() - blockStarted
            val blockCpuNanos = if (deepProfiling) DebugLog.threadCpuTimeNanos() - blockCpuStarted else 0L
            totalBlockNanos += blockElapsed
            totalReadNanos += readNanos
            totalEffectNanos += effectNanos
            totalWriteNanos += writeNanos
            slowestBlockNanos = maxOf(slowestBlockNanos, blockElapsed)
            blockCount++
            if (deepProfiling) {
                groupBlockCount++
                groupRows += rowsInBlock
                groupBlockNanos += blockElapsed
                groupReadNanos += readNanos
                groupEffectNanos += effectNanos
                groupWriteNanos += writeNanos
                groupCpuNanos += blockCpuNanos
                groupMinBlockNanos = minOf(groupMinBlockNanos, blockElapsed)
                groupMaxBlockNanos = maxOf(groupMaxBlockNanos, blockElapsed)
            }
            onProgress?.invoke((blockTop + rowsInBlock).toFloat() / h.toFloat())
            if (deepProfiling && (blockCount % 4 == 0 || blockTop + rowsInBlock >= h)) {
                val intervalWallNanos = (System.nanoTime() - groupStarted).coerceAtLeast(1L)
                val intervalPixels = groupRows.toLong() * w.toLong()
                val wallRate = intervalPixels * 1_000_000_000.0 / intervalWallNanos
                val activeRate = intervalPixels * 1_000_000_000.0 / groupBlockNanos.coerceAtLeast(1L)
                if (firstIntervalWallRate == 0.0) firstIntervalWallRate = wallRate
                val rateVsFirst = wallRate * 100.0 / firstIntervalWallRate
                val runtimeNow = DebugLog.runtimeSnapshot()
                val runtimeDelta = DebugLog.formatRuntimeDelta(runtimeCheckpoint!!, runtimeNow)
                DebugLog.perf("LOOK_DEEP", "LIVE LOOK=${look.name} · Blocks=${blockCount}/${((h + blockRows - 1) / blockRows)} · Progress=${(blockTop + rowsInBlock) * 100 / h}% · Pixels=${intervalPixels} · Wall=${intervalWallNanos / 1_000_000}ms · BlockAvg=${groupBlockNanos / groupBlockCount / 1_000_000}ms · BlockMin=${groupMinBlockNanos / 1_000_000}ms · BlockMax=${groupMaxBlockNanos / 1_000_000}ms · Read=${groupReadNanos / 1_000_000}ms · EffectMath=${groupEffectNanos / 1_000_000}ms · Write=${groupWriteNanos / 1_000_000}ms · ThreadCPU=${groupCpuNanos / 1_000_000}ms · WallRate=${ "%.0f".format(java.util.Locale.US, wallRate)}px/s · ActiveRate=${ "%.0f".format(java.util.Locale.US, activeRate)}px/s · VsFirst=${ "%.0f".format(java.util.Locale.US, rateVsFirst)}% · ${runtimeDelta}")
                groupBlockCount = 0
                groupRows = 0
                groupStarted = System.nanoTime()
                groupBlockNanos = 0L
                groupReadNanos = 0L
                groupEffectNanos = 0L
                groupWriteNanos = 0L
                groupCpuNanos = 0L
                groupMinBlockNanos = Long.MAX_VALUE
                groupMaxBlockNanos = 0L
                runtimeCheckpoint = runtimeNow
            }
        }
        val pixelLoopNanos = System.nanoTime() - pixelLoopStarted
        val pixelCount = w.toLong() * h.toLong()
        val throughput = if (pixelLoopNanos > 0L) pixelCount * 1_000_000_000.0 / pixelLoopNanos else 0.0
        DebugLog.perf("LOOK_PIPELINE", "LOOK=${look.name} · Resolution=${w}x${h} · Pixels=${pixelCount} · Pixel loop=${pixelLoopNanos / 1_000_000}ms · Throughput=${"%.0f".format(java.util.Locale.US, throughput)} px/s")
        if (deepProfiling) {
            val runtimeAfterPixels = DebugLog.runtimeSnapshot()
            val cpuAfterPixels = DebugLog.threadCpuTimeNanos()
            DebugLog.perf("LOOK_DEEP", "FINAL LOOK=${look.name} · Resolution=${w}x${h} · Pixels=${pixelCount} · Blocks=${blockCount} · BlockWall=${totalBlockNanos / 1_000_000}ms · Read=${totalReadNanos / 1_000_000}ms · EffectMath=${totalEffectNanos / 1_000_000}ms · Write=${totalWriteNanos / 1_000_000}ms · SourceSnapshot=${sourceSnapshotNanos / 1_000_000}ms · BlockBufferAlloc=${blockBufferNanos / 1_000_000}ms · Setup=${preparationNanos / 1_000_000}ms · ThreadCPU=${(cpuAfterPixels - deepCpuStarted).coerceAtLeast(0L) / 1_000_000}ms · SlowestBlock=${slowestBlockNanos / 1_000_000}ms · ${DebugLog.formatRuntimeDelta(deepRuntimeStart!!, runtimeAfterPixels)}")
        }
        val sharpenStarted = System.nanoTime()
        val sharpenCpuStarted = if (deepProfiling) DebugLog.threadCpuTimeNanos() else 0L
        if (p.sharpness > 0f) BitmapSharpen.apply(bitmap, p.sharpness)
        val sharpenNanos = System.nanoTime() - sharpenStarted
        if (deepProfiling) {
            val sharpenCpuNanos = (DebugLog.threadCpuTimeNanos() - sharpenCpuStarted).coerceAtLeast(0L)
            val runtimeAfterSharpen = DebugLog.runtimeSnapshot()
            DebugLog.perf("LOOK_DEEP", "POST LOOK=${look.name} · Sharpen=${sharpenNanos / 1_000_000}ms · SharpenCPU=${sharpenCpuNanos / 1_000_000}ms · Total=${(System.nanoTime() - pipelineStarted) / 1_000_000}ms · ${DebugLog.formatRuntimeDelta(deepRuntimeStart!!, runtimeAfterSharpen)}")
        }
        return true
    }
    private fun brightAt(src: IntArray, width: Int, height: Int, x: Int, y: Int): Float { val q=src[y.coerceIn(0,height-1)*width+x.coerceIn(0,width-1)]; val lum=(0.2126f*((q shr 16) and 255)+0.7152f*((q shr 8) and 255)+0.0722f*(q and 255))/255f; return (lum-0.72f).coerceAtLeast(0f) }
    private fun brightLuma(c:Int):Float { val q=.2126f*((c shr 16) and 255)/255f+.7152f*((c shr 8) and 255)/255f+.0722f*(c and 255)/255f; return (q-.62f).coerceAtLeast(0f) }
    private fun noise(x:Int,y:Int):Float {var n=x*374761393+y*668265263+0x5bd1e995;n=(n xor(n ushr 13))*1274126177;n=n xor(n ushr 16);return ((n and 65535)/32767.5f)-1f}
    private fun lumaAt(src: IntArray, width: Int, height: Int, x: Int, y: Int): Float {
        val pixel = src[y.coerceIn(0, height - 1) * width + x.coerceIn(0, width - 1)]
        val rr = ((pixel shr 16) and 255) / 255f
        val gg = ((pixel shr 8) and 255) / 255f
        val bb = (pixel and 255) / 255f
        return 0.2126f * rr + 0.7152f * gg + 0.0722f * bb
    }
    private fun dissolveValueNoise(x: Float, y: Float): Float {
        val ix=kotlin.math.floor(x).toInt(); val iy=kotlin.math.floor(y).toInt()
        val fx0=x-ix; val fy0=y-iy
        val fx=fx0*fx0*(3f-2f*fx0); val fy=fy0*fy0*(3f-2f*fy0)
        val a=noise(ix,iy); val b=noise(ix+1,iy)
        val c=noise(ix,iy+1); val d=noise(ix+1,iy+1)
        return mix(mix(a,b,fx),mix(c,d,fx),fy)
    }
    private fun shaderNoise(x: Int, y: Int): Float {
        val value = sin(x * 12.9898f + y * 78.233f) * 43758.5453f
        return value - kotlin.math.floor(value.toDouble()).toFloat() - 0.5f
    }
    private fun mix(a:Float,b:Float,t:Float)=a+(b-a)*t
    private fun smoothstep(edge0:Float,edge1:Float,x:Float):Float { val t=((x-edge0)/(edge1-edge0)).coerceIn(0f,1f); return t*t*(3f-2f*t) }
    private fun to8(v:Float)=(v.coerceIn(0f,1f)*255f+.5f).toInt()
}
