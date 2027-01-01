package com.delusions.camera.preview

import android.graphics.Bitmap
import android.graphics.BitmapShader
import android.graphics.Shader
import android.graphics.RenderEffect
import android.graphics.RuntimeShader
import android.os.Build
import android.util.Log
import android.view.View
import androidx.annotation.RequiresApi
import com.delusions.camera.look.Look
import com.delusions.camera.look.LookTables
import com.delusions.camera.look.ImageAdjustments
import com.delusions.camera.look.GpuLookRenderer
import com.delusions.camera.monitor.FalseColor
import com.delusions.camera.segmentation.SegmentationTarget
import com.delusions.camera.segmentation.FaceData
import com.delusions.camera.segmentation.isFresh
import java.util.Locale
import java.util.WeakHashMap

/**
 * Live-preview post effect (Look or False Color) applied to the PreviewView as a GPU RenderEffect.
 * It only changes how the preview view is DRAWN; the camera pipeline, ImageCapture and saved files
 * are untouched, so nothing set here can leak into a photo by itself.
 * Needs API 33 (AGSL RuntimeShader). Below that [isSupported] is false and the UI hides the controls.
 */
object PreviewEffects {
    private const val TAG = "DELUSIONS_PreviewFX"
    private val resizeListeners = WeakHashMap<View, View.OnLayoutChangeListener>()

    private fun removeResizeListener(view: View) {
        resizeListeners.remove(view)?.let(view::removeOnLayoutChangeListener)
    }

    @Volatile
    var lastError: String? = null
        private set

    val isSupported: Boolean get() = Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU

    /** @return false if the requested effect could not be applied (caller must reset its state). */
    fun apply(view: View, look: Look, falseColor: Boolean, adjustments: ImageAdjustments = ImageAdjustments.DEFAULT, segmentationTarget: SegmentationTarget = SegmentationTarget.NONE, segmentationMask: Bitmap? = null, faceData: FaceData? = null): Boolean {
        val faceMeshOverlay = faceData?.takeIf { it.isFresh() }?.overlayBitmap
        // Segmentation is itself a preview effect, even when no LOOK or adjustment is active.
        if (look == Look.NONE && !falseColor && adjustments.isDefault &&
            segmentationTarget == SegmentationTarget.NONE && faceMeshOverlay == null) {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) view.setRenderEffect(null)
            removeResizeListener(view)
            lastError = null
            return true
        }
        if (!isSupported) {
            removeResizeListener(view)
            lastError = "Android API ${Build.VERSION.SDK_INT}; AGSL needs API 33+"
            Log.e(TAG, lastError!!)
            return false
        }
        return try {
            val masked = segmentationTarget != SegmentationTarget.NONE && segmentationMask != null
            val source = PreviewShaders.build(look, falseColor, adjustments, masked, faceMeshOverlay != null)
            Log.d(TAG, "Applying look=$look falseColor=$falseColor; " +
                "api=${Build.VERSION.SDK_INT}; hardwareAccelerated=${view.isHardwareAccelerated}; " +
                "attached=${view.isAttachedToWindow}")
            val shader = RuntimeShader(source)
            if (source.contains("uniform float intensity;")) shader.setFloatUniform("intensity", 1f)
            if (masked) {
                shader.setInputShader("maskImage", BitmapShader(segmentationMask!!, Shader.TileMode.CLAMP, Shader.TileMode.CLAMP))
                shader.setFloatUniform("maskInvert", if (segmentationTarget == SegmentationTarget.BACKGROUND) 1f else 0f)
            }
            if (faceMeshOverlay != null) {
                shader.setInputShader("faceMeshImage", BitmapShader(faceMeshOverlay, Shader.TileMode.CLAMP, Shader.TileMode.CLAMP))
            }
            val width = view.width.coerceAtLeast(1).toFloat()
            val height = view.height.coerceAtLeast(1).toFloat()
            // Preview is the reference coordinate canvas. Still-photo rendering maps its
            // full-resolution pixels back into this same virtual space via spatialScale.
            shader.setFloatUniform("resolution", width, height)
            if (source.contains("uniform float spatialScale;")) shader.setFloatUniform("spatialScale", 1f)
            val lookEffect = RenderEffect.createRuntimeShaderEffect(shader, "sourceImage")
            val activeShaders = mutableListOf(shader)
            val effect = if (adjustments.sharpness > 0f) {
                val sharpen = RuntimeShader(GpuLookRenderer.sharpenShader(adjustments.sharpness))
                sharpen.setFloatUniform("resolution", width, height)
                sharpen.setFloatUniform("spatialScale", 1f)
                activeShaders.add(sharpen)
                val sharpenEffect = RenderEffect.createRuntimeShaderEffect(sharpen, "sourceImage")
                RenderEffect.createChainEffect(sharpenEffect, lookEffect)
            } else {
                lookEffect
            }
            removeResizeListener(view)
            val resizeListener = View.OnLayoutChangeListener { _, left, top, right, bottom, _, _, _, _ ->
                val newWidth = (right - left).coerceAtLeast(1).toFloat()
                val newHeight = (bottom - top).coerceAtLeast(1).toFloat()
                activeShaders.forEach { active ->
                    active.setFloatUniform("resolution", newWidth, newHeight)
                    if (source.contains("uniform float spatialScale;")) active.setFloatUniform("spatialScale", 1f)
                }
            }
            resizeListeners[view] = resizeListener
            view.addOnLayoutChangeListener(resizeListener)
            view.setRenderEffect(effect)
            lastError = null
            Log.i(TAG, "RenderEffect applied successfully")
            true
        } catch (t: Throwable) {
            val detail = "${t.javaClass.simpleName}: ${t.message ?: "(no message)"}"
            lastError = detail
            Log.e(TAG, "Failed applying look=$look falseColor=$falseColor: $detail", t)
            Log.e(TAG, "Generated AGSL source:\n${PreviewShaders.build(look, falseColor, adjustments)}")
            false
        }
    }

    @RequiresApi(Build.VERSION_CODES.TIRAMISU)
    private fun buildEffect(look: Look, falseColor: Boolean): RenderEffect {
        val shader = RuntimeShader(PreviewShaders.build(look, falseColor))
        return RenderEffect.createRuntimeShaderEffect(shader, "sourceImage")
    }
}

/** Builds AGSL source text from the shared tables, so shader and photo code cannot drift apart. */
internal object PreviewShaders {
    fun build(look: Look, falseColor: Boolean, adjustments: ImageAdjustments = ImageAdjustments.DEFAULT, masked: Boolean = false, faceMeshOverlay: Boolean = false): String {
        val sb = StringBuilder()
        sb.append("uniform shader sourceImage;\n")
        sb.append("uniform float2 resolution;\n")
        sb.append("uniform float spatialScale;\n")
        if (masked) { sb.append("uniform shader maskImage;\n"); sb.append("uniform float maskInvert;\n") }
        if (faceMeshOverlay) sb.append("uniform shader faceMeshImage;\n")
        if (!falseColor && look == Look.HANDLE) sb.append("uniform float intensity;\n")
        sb.append("half4 sampleVirtual(float2 p) { return sourceImage.eval(p * spatialScale); }\n")
        if (!adjustments.colorMixer.normalized().isDefault) appendHsvHelpers(sb)
        if (!falseColor && look == Look.BLACKSTAR) appendBlackstarHelper(sb)
        if (!falseColor && look == Look.DISSOLVE) appendDissolveHelpers(sb)
        if (!falseColor && look == Look.HANDLE) appendHandleHelpers(sb)
        sb.append("half4 main(float2 fragCoord) {\n")
        sb.append("  float2 effectCoord = fragCoord / max(spatialScale, 0.0001);\n")
        sb.append("  half4 c = sourceImage.eval(fragCoord);\n")
        sb.append("  float l = dot(float3(c.rgb), float3(")
            .append(f(LookTables.LUMA_R / LookTables.LUMA_SCALE.toFloat())).append(", ")
            .append(f(LookTables.LUMA_G / LookTables.LUMA_SCALE.toFloat())).append(", ")
            .append(f(LookTables.LUMA_B / LookTables.LUMA_SCALE.toFloat())).append("));\n")
        sb.append("  l = floor(l * 255.0 + 0.5) / 255.0;\n")
        sb.append("  float3 o = float3(c.rgb);\n")
        if (falseColor) appendFalseColor(sb) else appendLook(sb, look)
        appendColorMixer(sb, adjustments.colorMixer.normalized())
        appendAdjustments(sb, adjustments.normalized())
        if (masked) {
            sb.append("  float mask = maskImage.eval(fragCoord).a;\n")
            sb.append("  mask = mix(mask, 1.0 - mask, maskInvert);\n")
            sb.append("  float blend = smoothstep(0.38, 0.72, mask);\n")
            sb.append("  o = mix(float3(c.rgb), o, blend);\n")
        }
        if (faceMeshOverlay) {
            sb.append("  float meshAlpha = faceMeshImage.eval(fragCoord).a;\n")
            sb.append("  o = mix(o, float3(0.36, 0.92, 0.86), clamp(meshAlpha, 0.0, 1.0));\n")
        }
        sb.append("  return half4(half3(o), c.a);\n")
        sb.append("}\n")
        // All spatial formulas operate in the PreviewView-sized virtual canvas.
        // Source samples are mapped back to the real input bitmap by sampleVirtual().
        val generated = sb.toString()
        val mainStart = generated.indexOf("half4 main(float2 fragCoord) {")
        if (mainStart < 0) return generated
        val mainEnd = generated.lastIndexOf("}")
        if (mainEnd <= mainStart) return generated
        val prefix = generated.substring(0, mainStart)
        val body = generated.substring(mainStart, mainEnd + 1)
        val mainSignature = "half4 main(float2 fragCoord) {"
        val coordinateDeclaration = "float2 effectCoord = fragCoord / max(spatialScale, 0.0001);"
        val baseSample = "half4 c = sourceImage.eval(fragCoord);"
        val protectedBody = body
            .replace(mainSignature, "__MAIN_SIGNATURE__")
            .replace(coordinateDeclaration, "__EFFECT_COORD_DECLARATION__")
            .replace(baseSample, "half4 c = __BASE_SAMPLE__;", ignoreCase = false)
        val virtualBody = protectedBody
            .replace("sourceImage.eval(", "sampleVirtual(")
            .replace("fragCoord", "effectCoord")
            .replace("__MAIN_SIGNATURE__", mainSignature)
            .replace("__EFFECT_COORD_DECLARATION__", coordinateDeclaration)
            .replace("half4 c = __BASE_SAMPLE__;", baseSample)
        return prefix + virtualBody + generated.substring(mainEnd + 1)
    }

    private fun appendHandleHelpers(sb: StringBuilder) {
        sb.append("float handleLum(float3 c) { return dot(c, float3(0.2126, 0.7152, 0.0722)); }\n")
        sb.append("float handleHash(float2 p) { return fract(sin(dot(p, float2(127.1, 311.7))) * 43758.5453); }\n")
    }

    private fun appendDissolveHelpers(sb: StringBuilder) {
        sb.append("float dissolveHash(float2 p) { return fract(sin(dot(p,float2(127.1,311.7)))*43758.5453)*2.0-1.0; }\n")
        sb.append("float dissolveNoise(float2 p) { float2 i=floor(p); float2 f=fract(p); f=f*f*(3.0-2.0*f); float a=dissolveHash(i); float b=dissolveHash(i+float2(1.0,0.0)); float c=dissolveHash(i+float2(0.0,1.0)); float d=dissolveHash(i+float2(1.0,1.0)); return mix(mix(a,b,f.x),mix(c,d,f.x),f.y); }\n")
    }

    private fun appendBlackstarHelper(sb: StringBuilder) {
        sb.append("float blackstarBright(float2 coord){ float3 q=sampleVirtual(coord).rgb; return max(dot(q,float3(0.2126,0.7152,0.0722))-0.72,0.0); }\n")
    }

    private fun appendLook(sb: StringBuilder, look: Look) {
        when (look) {
            Look.DISSOCIATE -> sb.append("  float gray=dot(c.rgb,float3(0.2126,0.7152,0.0722)); float separation=(c.r-c.b)*0.10; o=clamp(float3(gray*0.84+c.r*0.16+separation+0.025,gray*0.90+c.g*0.10+0.035,gray*1.08+c.b*0.12-separation+0.055),0.0,1.0);\n")
            Look.COTARD -> sb.append("  float gray=dot(c.rgb,float3(0.2126,0.7152,0.0722)); float shadow=1.0-l; o=clamp(float3(gray*0.88+0.07+shadow*0.025,gray*0.92+0.08+shadow*0.035,gray*1.02+0.10+shadow*0.055),0.0,1.0);\n")
            Look.NONE -> Unit
            Look.HANDLE -> sb.append("  float y = handleLum(float3(c.rgb));\n" +
                "  float contrast = clamp((y - 0.30) * 1.65 + 0.30, 0.0, 1.0);\n" +
                "  contrast = smoothstep(0.015, 0.88, contrast);\n" +
                "  float3 black = float3(0.004, 0.006, 0.012);\n" +
                "  float3 blue = float3(0.20, 0.34, 0.53);\n" +
                "  float3 pale = float3(0.40, 0.55, 0.73);\n" +
                "  float3 mapped = mix(black, blue, contrast);\n" +
                "  mapped = mix(mapped, pale, smoothstep(0.55, 0.96, contrast) * 0.42);\n" +
                "  float other = max(c.g, c.b);\n" +
                "  float redDominance = c.r - other;\n" +
                "  float saturation = max(c.r, max(c.g, c.b)) - min(c.r, min(c.g, c.b));\n" +
                "  float redMask = smoothstep(0.035, 0.19, redDominance);\n" +
                "  redMask *= smoothstep(0.055, 0.24, saturation);\n" +
                "  float3 driedDark = float3(0.045, 0.006, 0.009);\n" +
                "  float3 driedBrown = float3(0.105, 0.018, 0.015);\n" +
                "  float3 driedLight = float3(0.19, 0.038, 0.028);\n" +
                "  float redLevel = smoothstep(0.12, 0.65, c.r);\n" +
                "  float3 driedRed = mix(driedDark, driedBrown, redLevel);\n" +
                "  driedRed = mix(driedRed, driedLight, smoothstep(0.65, 0.95, c.r) * 0.25);\n" +
                "  mapped = mix(mapped, driedRed, redMask * 0.96);\n" +
                "  float grain = handleHash(floor(effectCoord)) - 0.5;\n" +
                "  float fineGrain = handleHash(floor(effectCoord * 1.7) + 19.0) - 0.5;\n" +
                "  mapped += grain * 0.045;\n" +
                "  mapped += fineGrain * 0.018;\n" +
                "  mapped = clamp(mapped, 0.0, 1.0);\n" +
                "  o = mix(float3(c.rgb), mapped, clamp(intensity, 0.0, 1.0));\n")
            Look.DOLLIE -> sb.append("  float dollieLum = dot(float3(c.rgb), float3(0.299, 0.587, 0.114)); float bands = fract(dollieLum * 8.0); float edge = 1.0 - smoothstep(0.0, 0.10, min(bands, 1.0 - bands)); float3 low = float3(0.015, 0.02, 0.12); float3 mid = float3(0.05, 0.8, 0.75); float3 high = float3(1.0, 0.22, 0.08); float3 mapped = mix(low, mid, smoothstep(0.05, 0.55, dollieLum)); mapped = mix(mapped, high, smoothstep(0.55, 0.95, dollieLum)); mapped += edge * 0.8; o = clamp(mapped, 0.0, 1.0);\n")
            Look.SCAR_TISSUE -> sb.append("  half4 n = sourceImage.eval(fragCoord + float2(0.0, -4.0)); half4 s = sourceImage.eval(fragCoord + float2(0.0, 4.0)); half4 e = sourceImage.eval(fragCoord + float2(4.0, 0.0)); half4 w = sourceImage.eval(fragCoord + float2(-4.0, 0.0)); float scarLum = dot(c.rgb, float3(0.299, 0.587, 0.114)); float ln = dot(float3(n.rgb), float3(0.299, 0.587, 0.114)); float ls = dot(float3(s.rgb), float3(0.299, 0.587, 0.114)); float le = dot(float3(e.rgb), float3(0.299, 0.587, 0.114)); float lw = dot(float3(w.rgb), float3(0.299, 0.587, 0.114)); float ridge = abs(ln - ls) + abs(le - lw); float scar = smoothstep(0.06, 0.42, ridge); float3 dark = float3(0.012, 0.008, 0.018); float3 tissue = float3(0.32, 0.075, 0.095); float3 ash = float3(0.82, 0.69, 0.57); float3 base = mix(dark, tissue, smoothstep(0.08, 0.58, scarLum)); base = mix(base, ash, smoothstep(0.62, 0.95, scarLum)); o = mix(base, dark, scar * 0.85); o += ash * smoothstep(0.28, 0.65, ridge) * 0.22;\n")
            Look.NEGATIVE -> sb.append("  o = 1.0 - c.rgb;\n")
            Look.GREY -> sb.append("  o = float3(l);\n")
            Look.RED -> sb.append("  o = float3(c.r, 0.0, 0.0);\n")
            Look.THERMAL -> {
                val s = LookTables.THERMAL_STOPS
                for (i in 0 until s.size - 1) {
                    val a = s[i]
                    val b = s[i + 1]
                    val head = when {
                        i == 0 -> "  if (l <= ${f(b.pos)}) {"
                        i == s.size - 2 -> "  else {"
                        else -> "  else if (l <= ${f(b.pos)}) {"
                    }
                    sb.append(head)
                        .append(" o = mix(float3(${f(a.r / 255f)}, ${f(a.g / 255f)}, ${f(a.b / 255f)}), ")
                        .append("float3(${f(b.r / 255f)}, ${f(b.g / 255f)}, ${f(b.b / 255f)}), ")
                        .append("clamp((l - ${f(a.pos)}) / ${f(b.pos - a.pos)}, 0.0, 1.0)); }\n")
                }
            }
            Look.WARM_FILM -> sb.append("  o = clamp(c.rgb * float3(1.08, 1.015, 0.91) + float3(0.035, 0.008, 0.0), 0.0, 1.0);\n")
            Look.CINEMATIC -> sb.append("  o = clamp(c.rgb * float3(0.94, 0.99, 1.07) + float3(0.012, 0.0, 0.018), 0.0, 1.0);\n")
            Look.FADED -> sb.append("  o = 0.12 + c.rgb * float3(0.78, 0.78, 0.76);\n")
            Look.NOIR -> sb.append("  o = float3(clamp((l - 0.5) * 1.65 + 0.5, 0.0, 1.0));\n")
            Look.COLD_CITY -> sb.append("  o = clamp(c.rgb * float3(0.91, 1.015, 1.12) + float3(0.0, 0.0, 0.012), 0.0, 1.0);\n")
            Look.DREAM -> sb.append("  o = clamp(c.rgb * float3(0.96, 0.98, 1.03) + float3(0.035, 0.025, 0.04), 0.0, 1.0);\n")
            Look.TRIPWIRE -> sb.append("  o = clamp(float3(c.r * 1.12 + c.b * 0.22 + 0.04, c.g * 0.72 + c.b * 0.20, c.b * 1.08 + c.r * 0.12 + 0.06), 0.0, 1.0);\n")
            Look.LSD_DREAM -> sb.append("  o = 0.5 + 0.5 * sin(float3(l * 6.28318, l * 6.28318 + 2.094, l * 6.28318 + 4.188)); o = mix(o, c.rgb, 0.22);\n")
            Look.REDSHIFT -> sb.append("  o = clamp(float3(l * 1.28 + 0.12, l * 0.20 + c.g * 0.12, c.b * 0.62 + max(0.22 - l, 0.0) * 0.18), 0.0, 1.0);\n")
            Look.GLITCH -> sb.append("  float2 shift = float2(4.0, 0.0); half4 leftPx = sourceImage.eval(fragCoord - shift); half4 rightPx = sourceImage.eval(fragCoord + shift); o = float3(leftPx.r, c.g * 0.92 + 0.025, rightPx.b); if (mod(fragCoord.y, 7.0) < 1.0) o *= 0.75;\n")
            Look.LUCID -> sb.append("  float glow = max(l - 0.58, 0.0) * 0.24; o = clamp(c.rgb * float3(0.88, 0.86, 0.98) + float3(0.07 + glow, 0.045 + glow * 0.55, 0.09 + glow), 0.0, 1.0);\n")
            Look.ACID_VISION -> sb.append("  o = clamp(float3(l * 2.2 - 0.62, 1.15 - l * 1.45, 0.18 + l * 1.55), 0.0, 1.0);\n")
            Look.AFTERIMAGE -> sb.append("  half4 leftPx = sourceImage.eval(fragCoord - float2(3.0, 0.0)); half4 rightPx = sourceImage.eval(fragCoord + float2(3.0, 0.0)); o = float3(mix(c.r, leftPx.r, 0.78), c.g * 0.92 + 0.025, mix(c.b, rightPx.b, 0.78));\n")
            Look.SOLARIS -> sb.append("  float3 solar = mix(clamp(c.rgb * 1.65, 0.0, 1.0), clamp(1.0 - (c.rgb - 0.52) * 1.55, 0.0, 1.0), step(float3(0.52), c.rgb)); o = clamp(float3(solar.r * 1.08, solar.g * 0.82, 1.0 - solar.b * 0.82), 0.0, 1.0);\n")
            Look.CHROMA -> sb.append("  half4 leftPx = sourceImage.eval(fragCoord - float2(2.0, 0.0)); half4 rightPx = sourceImage.eval(fragCoord + float2(2.0, 0.0)); o = float3(leftPx.r, c.g * 0.94 + 0.035, rightPx.b);\n")
            Look.VOID -> sb.append("  float neon = max(l - 0.62, 0.0) * 0.9; o = clamp(float3(c.r * 0.16 + l * 0.03 + neon * 0.9, c.g * 0.12 + l * 0.02, c.b * 0.24 + l * 0.05 + neon * 1.2), 0.0, 1.0);\n")
            Look.VAPOR -> sb.append("  o = clamp(float3(0.58 + c.r * 0.42, 0.38 + c.g * 0.48, 0.62 + c.b * 0.38) + (1.0 - l) * 0.08, 0.0, 1.0);\n")
            Look.INFRARED -> sb.append("  float redMask=clamp((c.r-max(c.g,c.b)-0.045)*5.8,0.0,1.0); float irGray=clamp((l-0.5)*1.42+0.5,0.0,1.0); float hot=clamp(max(c.r,l)*1.42+0.04,0.0,1.0); o=mix(float3(irGray),float3(hot,hot*0.015,hot*0.012),redMask);\n")
            Look.FILM_35MM -> sb.append("  float n=fract(sin(dot(floor(fragCoord),float2(12.9898,78.233)))*43758.5453)-0.5; float curve=clamp((l-0.46)*1.12+0.48,0.0,1.0); o=clamp(c.rgb*float3(1.045,1.015,0.965)+float3(0.018,0.009,0.012)+float3((curve-l)*0.10,(curve-l)*0.035,-(curve-l)*0.025)+n*0.072,0.0,1.0);\n")
            Look.KODACHROME -> sb.append("  o = clamp(c.rgb * float3(1.13,1.02,0.91) + float3(0.025,0.006,0.012), 0.0, 1.0);\n")
            Look.PORTRA_400 -> sb.append("  float soft=clamp((l-0.48)*0.88+0.50,0.0,1.0); float sh=1.0-l; o=mix(c.rgb,float3(soft*0.96+0.045,soft*0.91+0.035,soft*0.88+0.025),0.34)+float3(l*0.035,sh*0.018,sh*0.035); float pg=dot(o,float3(0.2126,0.7152,0.0722)); o=mix(float3(pg),o,0.92); float n=fract(sin(dot(floor(fragCoord),float2(27.1,91.7)))*43758.5453)-0.5; o+=n*0.038;\n")
            Look.BLEACH_BYPASS -> sb.append("  float bg=dot(c.rgb,float3(0.2126,0.7152,0.0722)); float hard=clamp((bg-0.46)*1.82+0.48,0.0,1.0); float3 bleach=mix(c.rgb,float3(hard*1.04,hard*0.99,hard*0.94),0.48); o=mix(float3(bg),bleach,0.72);\n")
            Look.X_RAY_DREAM -> sb.append("  o = clamp(float3(0.72-l*0.42,0.88-l*0.18,0.92-l*0.02),0.0,1.0);\n")
            Look.FALSE_MEMORY -> sb.append("  float memory=clamp((l-0.42)*1.36+0.46,0.0,1.0); float sh=1.0-l; float grain=fract(sin(dot(floor(fragCoord/2.0),float2(17.1,43.7)))*43758.5453)-0.5; o=clamp(float3(memory*0.98+0.10+grain*0.055,memory*0.76+0.055+grain*0.04,memory*0.56+0.035+sh*0.12+grain*0.025),0.0,1.0);\n")
            Look.HALATION -> sb.append("  float h1=max(sourceImage.eval(fragCoord+float2(4.0,0.0)).r-0.62,0.0); float h2=max(sourceImage.eval(fragCoord-float2(4.0,0.0)).r-0.62,0.0); float h3=max(sourceImage.eval(fragCoord+float2(0.0,4.0)).r-0.62,0.0); float h4=max(sourceImage.eval(fragCoord-float2(0.0,4.0)).r-0.62,0.0); float halo=clamp(max(max(h1,h2),max(h3,h4))*2.8,0.0,0.85); o=clamp(c.rgb+float3(halo,halo*0.34,halo*0.12),0.0,1.0);\n")
            Look.SOFT_FOCUS -> sb.append("  float3 blur=(sourceImage.eval(fragCoord+float2(4.0,4.0)).rgb+sourceImage.eval(fragCoord+float2(-4.0,4.0)).rgb+sourceImage.eval(fragCoord+float2(4.0,-4.0)).rgb+sourceImage.eval(fragCoord+float2(-4.0,-4.0)).rgb+sourceImage.eval(fragCoord+float2(0.0,4.0)).rgb+sourceImage.eval(fragCoord+float2(0.0,-4.0)).rgb+sourceImage.eval(fragCoord+float2(4.0,0.0)).rgb+sourceImage.eval(fragCoord+float2(-4.0,0.0)).rgb)*0.125; o=mix(c.rgb,blur,0.68);\n")
            Look.BLOOM -> sb.append("  float3 glow=max(sourceImage.eval(fragCoord+float2(2.0,0.0)).rgb-0.58,0.0)+max(sourceImage.eval(fragCoord+float2(-2.0,0.0)).rgb-0.58,0.0)+max(sourceImage.eval(fragCoord+float2(0.0,2.0)).rgb-0.58,0.0)+max(sourceImage.eval(fragCoord+float2(0.0,-2.0)).rgb-0.58,0.0); o=clamp(c.rgb+glow*0.22,0.0,1.0);\n")
            Look.HAZE -> sb.append("  float atmosphere=0.28+clamp(1.0-fragCoord.y/2200.0,0.0,1.0)*0.12; float3 fog=float3(0.62,0.72,0.86)+(1.0-l)*float3(0.10,0.10,0.08); o=clamp(mix(c.rgb,fog,atmosphere)+(1.0-l)*float3(0.03,0.05,0.075),0.0,1.0);\n")
            Look.GHOSTING -> sb.append("  half4 ghost=sourceImage.eval(fragCoord-float2(5.0,0.0)); o=mix(c.rgb,ghost.rgb,0.32)+float3(0.0,0.0,0.025);\n")
            Look.DATAMOSH -> sb.append("  float block=floor(fragCoord.y/12.0)*31.0+floor(fragCoord.x/24.0); float off=mod(floor(sin(block*12.9898)*43758.5453*13.0),13.0)-6.0; o=sourceImage.eval(fragCoord+float2(off,0.0)).rgb; if(mod(floor(fragCoord.y/12.0),4.0)<1.0)o=mix(o,float3(1.0,0.3,0.5),0.12);\n")
            Look.RGB_SPLIT -> sb.append("  o=float3(sourceImage.eval(fragCoord-float2(12.0,0.0)).r,c.g*0.92+0.025,sourceImage.eval(fragCoord+float2(12.0,0.0)).b); float fringe=clamp(abs(o.r-o.b)*0.22,0.0,0.16); o+=float3(fringe,0.0,fringe*0.55);\n")
            Look.VHS -> sb.append("  float row=mod(floor(fragCoord.y/3.0),7.0); float track=row<1.0?10.0:(row<2.0?-6.0:0.0); half4 v=sourceImage.eval(fragCoord+float2(track+mod(floor(fragCoord.y*13.0),5.0)-2.0,0.0)); float scan=mod(floor(fragCoord.y),3.0)<1.0?0.70:(mod(floor(fragCoord.y),3.0)<2.0?0.88:1.0); float n=fract(sin(dot(floor(fragCoord/float2(9.0,2.0)),float2(12.9898,78.233)))*43758.5453)-0.5; o=clamp(mix(c.rgb,v.rgb,0.62)*scan+float3(n*0.075,n*0.05+0.018,n*0.085),0.0,1.0); if(mod(floor(fragCoord.y),97.0)<3.0)o=clamp(o+float3(0.12,0.08,0.14),0.0,1.0);\n")
            Look.PIXEL_SORT -> sb.append("  if(l>0.42){float seg=floor(fragCoord.x/24.0);float len=18.0+mod(floor(fragCoord.y*37.0+seg*17.0),72.0);float dir=mod(floor(fragCoord.y/5.0),2.0)<1.0?1.0:-1.0;float off=mod(floor(fragCoord.x),24.0)+mod(floor(fragCoord.y),4.0)*7.0;float amount=clamp((l-0.42)*2.1,0.0,0.92);o=mix(c.rgb,sourceImage.eval(fragCoord+float2(dir*mod(off,len),0.0)).rgb,amount);}\n")
            Look.SCANLINES -> sb.append("  float scan=mod(floor(fragCoord.y),4.0)<2.0?0.78:1.0; o=clamp(c.rgb*scan,0.0,1.0);\n")
            Look.PRISM -> sb.append("  float shift=(l-0.5)*5.0; o=float3(sourceImage.eval(fragCoord+float2(shift,0.0)).r,c.g,sourceImage.eval(fragCoord-float2(shift,0.0)).b); float sp=clamp(1.0-abs(l-0.5)*1.65,0.0,1.0); o+=float3(sp*0.045,0.0,sp*0.06);\n")
            Look.LIQUID_CHROME -> sb.append("  float wave=abs(sin(l*24.0+0.35)); float edge=clamp(abs(c.r-c.g)+abs(c.g-c.b)+abs(c.b-c.r),0.0,1.0); float metal=clamp((l-0.42)*2.45+0.46,0.0,1.0); float refl=clamp(wave*0.34+edge*0.16+max(l-0.72,0.0)*0.9,0.0,0.72); o=clamp(float3(metal*0.72+refl*0.62+0.08,metal*0.78+refl*0.72+0.10,metal*0.84+refl*0.86+0.13),0.0,1.0);\n")
            Look.PAPER_MOON -> sb.append("  float q=clamp((l-0.5)*1.35+0.5,0.0,1.0); o=float3(0.20+q*0.78,0.19+q*0.70,0.28+q*0.55)+float3(0.0,0.0,(1.0-l)*0.045);\n")
            Look.NIGHT_BLOOM -> sb.append("  float glow=max(sourceImage.eval(fragCoord).r-0.62,0.0)+max(sourceImage.eval(fragCoord+float2(3.0,0.0)).r-0.62,0.0)+max(sourceImage.eval(fragCoord-float2(3.0,0.0)).r-0.62,0.0)+max(sourceImage.eval(fragCoord+float2(0.0,3.0)).r-0.62,0.0)+max(sourceImage.eval(fragCoord-float2(0.0,3.0)).r-0.62,0.0); float base=l*0.30; o=clamp(float3(base*0.52+glow*0.12,base*0.72+glow*0.20,base*1.28+glow*0.34),0.0,1.0);\n")
            Look.SOLAR_FLARE -> sb.append("  float s1=max(sourceImage.eval(fragCoord+float2(14.0,0.0)).r-0.62,0.0); float s2=max(sourceImage.eval(fragCoord-float2(14.0,0.0)).r-0.62,0.0); float s3=max(sourceImage.eval(fragCoord+float2(28.0,0.0)).r-0.62,0.0); float s4=max(sourceImage.eval(fragCoord-float2(28.0,0.0)).r-0.62,0.0); float streak=clamp(max(max(s1,s2),max(s3,s4))*2.2,0.0,0.78); float core=clamp(streak*0.54,0.0,0.42); o=clamp(c.rgb+float3(streak+core*0.38,streak*0.48+core*0.28,streak*0.12+core*0.18),0.0,1.0);\n")
            Look.TOPOGRAPHIC -> sb.append("  float band=floor(l*12.0); float q=fract(l*12.0); float3 pal=band-mod(band,6.0)<0.5?float3(0.04,0.10,0.24):float3(0.08,0.32,0.42); if(mod(band,6.0)>1.5)pal=float3(0.22,0.52,0.42); if(mod(band,6.0)>2.5)pal=float3(0.72,0.68,0.38); if(mod(band,6.0)>3.5)pal=float3(0.82,0.38,0.26); if(mod(band,6.0)>4.5)pal=float3(0.42,0.22,0.48); o=pal*(q<0.055?0.42:1.0);\n")
            Look.ECHO_MAP -> sb.append("  half4 echo=sourceImage.eval(fragCoord-float2(9.0,0.0)); half4 up=sourceImage.eval(fragCoord-float2(0.0,3.0)); half4 down=sourceImage.eval(fragCoord+float2(0.0,3.0)); float edge=clamp(abs(dot(up.rgb-down.rgb,float3(0.2126,0.7152,0.0722)))*3.5,0.0,1.0); float contour=1.0-abs(fract(l*9.0)-0.5)*2.0; float ink=contour>0.90?0.78:0.18; o=mix(c.rgb*0.42,float3(0.10+edge*0.08,0.42+edge*0.32,0.72+edge*0.22),0.52)+ink*float3(0.06,0.12,0.08); o=mix(o,float3(echo.r,up.g,up.b),0.14);\n")
            Look.MONOLITH -> sb.append("  float shadow=1.0-l; float hi=clamp((l-0.58)*2.1,0.0,1.0); o=clamp(float3(0.025+c.r*0.24+hi*0.58+shadow*0.015,0.075+c.g*0.32+hi*0.38+shadow*0.025,0.095+c.b*0.38+hi*0.22+shadow*0.035),0.0,1.0);\n")
            Look.DREAMSTATE -> sb.append("  float wave=sin(fragCoord.y*0.018+fragCoord.x*0.004)*0.5+0.5; float aurora=clamp(wave*0.72+l*0.28,0.0,1.0); float base=clamp((l-0.34)*1.35+0.34,0.0,1.0); o=clamp(float3(base*(0.18+aurora*0.62)+(1.0-wave)*0.10,base*(0.26+wave*0.92)+aurora*0.08,base*(0.42+(1.0-aurora)*0.70)+wave*0.12),0.0,1.0);\n")
            Look.CHROMA_FOG -> sb.append("  float fog=clamp(0.34+(1.0-l)*0.20,0.0,0.56); float horizon=sin(fragCoord.y*0.009+fragCoord.x*0.002)*0.5+0.5; float3 veil=float3(0.12+horizon*0.18,0.52+horizon*0.18,0.72+horizon*0.22); o=clamp(mix(c.rgb,veil,fog)+((1.0-l)*0.10)*float3(0.012,0.024,0.042),0.0,1.0);\n")
            Look.AFTER_HOURS -> sb.append("  float shadow=1.0-l; float lamp=clamp((l-0.48)*1.8,0.0,0.8); o=clamp(c.rgb*float3(0.62,0.70,1.12)+float3(lamp*0.34+0.008,lamp*0.18+0.012,shadow*0.045+0.025),0.0,1.0);\n")
            Look.DAYDREAM -> sb.append("  float glow=max(l-0.30,0.0)*0.42; float veil=(1.0-l)*0.10; o=clamp(c.rgb*float3(0.78,0.76,0.82)+float3(0.16+glow*0.72+veil,0.13+glow*0.52+veil*0.72,0.12+glow*0.68+veil*0.90),0.0,1.0);\n")
            Look.BLUE_HOUR -> sb.append("  float shadow=1.0-l; float warm=max(l-0.56,0.0); o=clamp(c.rgb*float3(0.66,0.86,1.28)+float3(warm*0.30+0.015,shadow*0.035,shadow*0.14),0.0,1.0);\n")
            Look.RED_ROOM -> sb.append("  float rr=dot(c.rgb,float3(0.62,0.0,0.0))+l*0.38; o=clamp(float3(rr*1.08+0.025,c.g*0.62+l*0.055,c.b*0.68+l*0.035),0.0,1.0);\n")
            Look.OIL_SLICK -> sb.append("  float thickness=l*2.5+sin((fragCoord.x+fragCoord.y)*0.015)*0.25; float3 d=float3(0.0,0.33,0.67); float3 interference=0.5+0.5*cos(6.28318*(thickness+d)); float mask=smoothstep(0.15,0.9,l); float3 target=c.rgb*0.6+interference*0.7; o=mix(c.rgb,target,mask);\n")
            Look.FROST -> sb.append("  float3 blur=(sourceImage.eval(fragCoord+float2(6.0,0.0)).rgb+sourceImage.eval(fragCoord-float2(6.0,0.0)).rgb+sourceImage.eval(fragCoord+float2(0.0,6.0)).rgb+sourceImage.eval(fragCoord-float2(0.0,6.0)).rgb+sourceImage.eval(fragCoord+float2(4.0,4.0)).rgb+sourceImage.eval(fragCoord-float2(4.0,4.0)).rgb)*0.1667; o=clamp(mix(c.rgb,blur,0.62)*float3(0.78,0.90,1.16)+float3(0.06,0.07,0.12),0.0,1.0);\n")
            Look.MERCURY -> sb.append("  float ridge=abs(sin(l*18.0+(c.r-c.b)*2.2)); float metal=clamp((l-0.38)*1.55+0.43,0.0,1.0); float spec=ridge*0.12+max(l-0.72,0.0)*0.26; o=clamp(float3(metal*0.84+spec*0.82,metal*0.89+spec*0.90,metal*0.96+spec),0.0,1.0);\n")
            Look.ARCHIVE -> sb.append("  float curve=clamp((l-0.44)*0.88+0.50,0.0,1.0); float n=fract(sin(dot(floor(fragCoord/2.0),float2(17.1,43.7)))*43758.5453)-0.5; o=clamp(mix(c.rgb,float3(curve*0.94+0.045,curve*0.91+0.035,curve*0.86+0.025),0.32)+n*0.028,0.0,1.0);\n")
            Look.GHOST_FRAME -> sb.append("  half4 gh=sourceImage.eval(fragCoord+float2(-12.0,3.0)); float edge=clamp(abs(l-dot(gh.rgb,float3(0.2126,0.7152,0.0722))-0.06)*3.2,0.0,1.0); o=clamp(mix(c.rgb,float3(gh.r*0.72+0.28,gh.g*0.78+0.18,gh.b*0.72+0.30),0.48+edge*0.20),0.0,1.0);\n")
            Look.PRISMATIC -> sb.append("  float shift=8.0+l*10.0; float spectral=clamp(1.0-abs(l-0.5)*1.45,0.0,1.0); o=clamp(float3(sourceImage.eval(fragCoord+float2(shift,0.0)).r+spectral*0.22,mix(c.g,0.5+l*0.5,0.24),sourceImage.eval(fragCoord-float2(shift,0.0)).b+spectral*0.26),0.0,1.0);\n")
            Look.DEAD_NATURE -> sb.append("  float greenAdv=max(c.g-max(c.r*0.82,c.b)-0.018,0.0); float vegetation=clamp(greenAdv*3.9,0.0,1.0)*clamp((max(max(c.r,c.g),c.b)-min(min(c.r,c.g),c.b))*2.2,0.0,1.0); float3 muted=clamp(float3(mix(c.r,l,0.58)*1.02+0.025,mix(c.g,l,0.58)*0.91+0.012,mix(c.b,l,0.58)*0.84+0.010),0.0,1.0); float3 foliage=float3(clamp(0.22+l*0.78,0.0,1.0),0.018+l*0.19,0.035+l*0.24); o=mix(muted,foliage,vegetation);\n")
            Look.PARALLAX -> sb.append("  float band=sin(fragCoord.y*0.018+fragCoord.x*0.004)*0.5+0.5; float dx=band>0.68?5.0:(band<0.22?-3.0:0.0); float dy=band>0.82?2.0:0.0; float3 q=sourceImage.eval(fragCoord+float2(dx,dy)).rgb; o=clamp(mix(c.rgb,q,0.58)+float3(dx==0.0?0.0:0.035,0.0,dx==0.0?0.0:0.045),0.0,1.0);\n")
            Look.SEVENTY -> sb.append("  float curve=clamp((l-0.42)*0.92+0.49,0.0,1.0); float n=fract(sin(dot(floor(fragCoord),float2(12.9,78.2)))*43758.5453)-0.5; o=clamp(c.rgb*float3(0.78,0.72,0.64)+float3(curve*0.28+0.045,curve*0.30+0.028,curve*0.30+0.012)+n*0.032,0.0,1.0);\n")
            Look.SILVER_SCREEN -> sb.append("  float silver=clamp((l-0.46)*1.24+0.49,0.0,1.0); float cool=(1.0-l)*0.018; o=clamp(float3(silver*0.98+cool*0.25,silver,silver*1.015+cool),0.0,1.0);\n")
            Look.TOKYO_98 -> sb.append("  float curve=clamp((l-0.46)*1.02+0.48,0.0,1.0); float n=fract(sin(dot(floor(fragCoord/2.0),float2(12.9,78.2)))*43758.5453)-0.5; o=clamp(c.rgb*float3(0.91,0.94,1.04)+float3(curve*0.055+0.012,curve*0.025+0.012,curve*0.045+0.022)+n*0.018,0.0,1.0);\n")
            Look.TUNGSTEN -> sb.append("  float warm=l*0.72+c.r*0.28; float shadow=1.0-l; o=clamp(c.rgb*float3(1.12,0.96,0.72)+float3(warm*0.14+0.035,warm*0.045+0.008,shadow*0.045),0.0,1.0);\n")
            Look.HALO -> sb.append("  float3 sl=float3(0.2126,0.7152,0.0722); float hc=max(dot(c.rgb,sl)-0.62,0.0); float h1=max(dot(sourceImage.eval(fragCoord+float2(6.0,0.0)).rgb,sl)-0.62,0.0); float h2=max(dot(sourceImage.eval(fragCoord-float2(6.0,0.0)).rgb,sl)-0.62,0.0); float h3=max(dot(sourceImage.eval(fragCoord+float2(0.0,6.0)).rgb,sl)-0.62,0.0); float h4=max(dot(sourceImage.eval(fragCoord-float2(0.0,6.0)).rgb,sl)-0.62,0.0); float glow=max(max(hc,h1),max(max(h2,h3),h4)); float aura=clamp(glow*2.8,0.0,0.78); o=clamp(c.rgb+float3(aura,aura*0.72,aura*0.46),0.0,1.0);\n")
            Look.SALVATION -> sb.append("  float3 sl=float3(0.2126,0.7152,0.0722); float hc=max(dot(sourceImage.eval(fragCoord).rgb,sl)-0.62,0.0); float h1=max(dot(sourceImage.eval(fragCoord+float2(6.0,0.0)).rgb,sl)-0.62,0.0); float h2=max(dot(sourceImage.eval(fragCoord-float2(6.0,0.0)).rgb,sl)-0.62,0.0); float h3=max(dot(sourceImage.eval(fragCoord+float2(12.0,0.0)).rgb,sl)-0.62,0.0); float h4=max(dot(sourceImage.eval(fragCoord-float2(12.0,0.0)).rgb,sl)-0.62,0.0); float h5=max(dot(sourceImage.eval(fragCoord+float2(0.0,6.0)).rgb,sl)-0.62,0.0); float h6=max(dot(sourceImage.eval(fragCoord-float2(0.0,6.0)).rgb,sl)-0.62,0.0); float h7=max(dot(sourceImage.eval(fragCoord+float2(0.0,12.0)).rgb,sl)-0.62,0.0); float h8=max(dot(sourceImage.eval(fragCoord-float2(0.0,12.0)).rgb,sl)-0.62,0.0); float glow=hc; glow=max(glow,h1); glow=max(glow,h2); glow=max(glow,h3); glow=max(glow,h4); glow=max(glow,h5); glow=max(glow,h6); glow=max(glow,h7); glow=max(glow,h8); float aura=clamp(glow*2.8,0.0,0.78); o=clamp(c.rgb+float3(aura,aura*0.72,aura*0.46),0.0,1.0);\n")
            Look.CROSSFADE -> sb.append("  float shadow=1.0-l; float hi=l; o=clamp(mix(c.rgb,float3(0.10+hi*0.98,0.10+hi*0.78+shadow*0.04,0.18+shadow*0.82),0.48),0.0,1.0);\n")
            Look.DEEPWATER -> sb.append("  float depth=1.0-l; o=clamp(c.rgb*float3(0.42,0.78,1.34)+float3(depth*0.012,0.055+depth*0.08,0.12+depth*0.10),0.0,1.0);\n")
            Look.PRINT_ERROR -> sb.append("  float n=fract(sin(dot(floor(fragCoord/3.0),float2(12.9,78.2)))*43758.5453)-0.5; float dotp=mod(floor(fragCoord.x/3.0)+floor(fragCoord.y/3.0),2.0)<1.0?0.025:-0.012; float sr=mod(floor(fragCoord.x/9.0),2.0)<1.0?0.035:-0.012; float sb=mod(floor(fragCoord.y/7.0),2.0)<1.0?0.028:-0.018; o=clamp(c.rgb+float3(n*0.035+dotp+sr,n*0.012+dotp*0.25,n*0.035-dotp+sb),0.0,1.0);\n")
            Look.SOLARIZE -> sb.append("  float band=clamp(1.0-abs(l-0.52)*1.55,0.0,1.0); float inv=1.0-l; float solar=l>0.52?mix(l,inv,0.72):clamp(l*1.08,0.0,1.0); float tone=mix(l,solar,0.82); o=mix(c.rgb,float3(tone*1.06+band*0.035,tone*0.98+band*0.018,tone*0.92+band*0.055),0.58);\n")
            Look.CRT_PHOSPHOR -> sb.append("  float triad=mod(floor(fragCoord.x),3.0); float3 mask=triad<1.0?float3(1.10,0.94,0.94):(triad<2.0?float3(0.94,1.10,0.94):float3(0.94,0.94,1.10)); float scan=mod(floor(fragCoord.y),3.0)<1.0?0.91:1.0; float2 p=fragCoord/float2(1080.0,1920.0)*2.0-1.0; float curve=clamp(1.0-dot(p,p)*0.055,0.84,1.0); o=clamp(c.rgb*mask*scan*curve,0.0,1.0);\n")
            Look.PIXEL_MELT -> sb.append("  float column=floor(fragCoord.x/8.0); float seed=fract(sin(column*127.1+311.7)*43758.5453); float drip=8.0+floor(seed*31.0); float displacement=l>0.34?floor((l-0.34)*22.0)+floor(seed*9.0):0.0; float sy=mod(displacement,drip); half4 q=sourceImage.eval(fragCoord-float2(0.0,sy)); float amount=displacement>0.0?clamp(0.22+l*0.42,0.0,0.62):0.0; o=mix(c.rgb,q.rgb,amount);\n")
            Look.WHITE_TRASH -> sb.append("  float greenMask=smoothstep(0.02,0.25,c.g-c.b*0.85); float yellowMask=smoothstep(0.05,0.35,(c.r+c.g)*0.5-c.b); float foliage=clamp(max(greenMask,yellowMask*0.85),0.0,1.0); float skyMask=smoothstep(0.05,0.35,c.b-max(c.r,c.g)*0.85); float white=pow(clamp(l*1.35+foliage*0.35,0.0,1.0),0.85); float3 foliageColor=float3(white,white*0.96,white*0.95); float3 skyColor=c.rgb*float3(0.15,0.42,0.55); float3 baseIR=float3(mix(c.b,l,0.65)*0.95,mix(c.g,l,0.65)*0.92,mix(c.r,l,0.65)*0.90); o=mix(mix(baseIR,foliageColor,foliage),skyColor,skyMask); o=smoothstep(float3(0.03),float3(0.97),o); o.b+=(1.0-l)*0.04; o=clamp(o,0.0,1.0);\n")
            Look.PHOSPHOROUS -> sb.append("  float phosphorSignal=pow(max(l,0.0),0.72); float2 uv=fragCoord/resolution; float2 grainCell=floor(uv*1000.0); float grain=(fract(sin(dot(grainCell,float2(12.9898,78.233))+1.0)*43758.5453)-0.5)*0.07; phosphorSignal=clamp(phosphorSignal+grain,0.0,1.0); float aspect=resolution.x/max(resolution.y,1.0); float dist=length((uv-float2(0.5))*float2(aspect,1.0)); float vignette=1.0-0.32*smoothstep(0.35,0.78,dist); float glow=pow(phosphorSignal,3.0)*0.18; o=clamp((float3(0.035,0.72,0.22)*phosphorSignal+float3(0.025,0.20,0.07)*glow)*vignette,0.0,1.0);\n")
            Look.SHADEWAVE -> sb.append("""
                float sampleRadius = max(spatialScale, 0.25);
                float2 pR = clamp(fragCoord + float2(sampleRadius, 0.0), float2(0.5), resolution - float2(0.5));
                float2 pL = clamp(fragCoord - float2(sampleRadius, 0.0), float2(0.5), resolution - float2(0.5));
                float2 pD = clamp(fragCoord + float2(0.0, sampleRadius), float2(0.5), resolution - float2(0.5));
                float2 pU = clamp(fragCoord - float2(0.0, sampleRadius), float2(0.5), resolution - float2(0.5));
                float lumR = floor(dot(sourceImage.eval(pR).rgb, float3(0.299, 0.587, 0.114)) * 255.0 + 0.5) / 255.0;
                float lumL = floor(dot(sourceImage.eval(pL).rgb, float3(0.299, 0.587, 0.114)) * 255.0 + 0.5) / 255.0;
                float lumD = floor(dot(sourceImage.eval(pD).rgb, float3(0.299, 0.587, 0.114)) * 255.0 + 0.5) / 255.0;
                float lumU = floor(dot(sourceImage.eval(pU).rgb, float3(0.299, 0.587, 0.114)) * 255.0 + 0.5) / 255.0;
                float dx = lumR - lumL;
                float dy = lumD - lumU;
                float grad = length(float2(dx, dy)) * 4.5;
                float angle = atan(dy, dx) / 6.28318 + 0.5;
                float3 flowColor = 0.5 + 0.5 * cos(6.28318 * (angle + float3(0.0, 0.33, 0.67)));
                o = float3(0.08, 0.09, 0.11) + flowColor * clamp(grad, 0.0, 1.5);
            """.trimIndent() + "\n")
            Look.DYINGLIGHT -> sb.append("  float shadowMask=1.0-smoothstep(0.08,0.62,l); float highlightMask=smoothstep(0.58,0.94,l); float3 nightBase=c.rgb*float3(0.78,0.86,1.12); float3 coolLift=float3(0.006,0.018,0.052)*shadowMask; float3 warmLift=float3(0.075,0.026,0.004)*highlightMask; float3 graded=(nightBase-float3(0.5))*1.16+float3(0.5); graded+=coolLift+warmLift; float2 uv=fragCoord/resolution; float aspect=resolution.x/max(resolution.y,1.0); float dist=length((uv-float2(0.5))*float2(aspect,1.0)); float vignette=1.0-0.20*smoothstep(0.30,0.82,dist); float grain=(fract(sin(dot(floor(uv*1100.0),float2(12.9898,78.233)))*43758.5453)-0.5)*0.018; o=clamp(graded*vignette+grain,0.0,1.0);\n")
            Look.BLACKSTAR -> sb.append("  float shadowMask=1.0-smoothstep(0.10,0.72,l); float3 base=c.rgb*mix(float3(0.82,0.88,1.02),float3(0.40,0.48,0.68),shadowMask); float rayStep=clamp(min(resolution.x,resolution.y)*0.003,2.0,10.0); float streak=blackstarBright(fragCoord+float2(rayStep,0.0))+blackstarBright(fragCoord-float2(rayStep,0.0))+blackstarBright(fragCoord+float2(0.0,rayStep))+blackstarBright(fragCoord-float2(0.0,rayStep)); streak*=0.18; streak+=(blackstarBright(fragCoord+float2(rayStep*2.0,0.0))+blackstarBright(fragCoord-float2(rayStep*2.0,0.0))+blackstarBright(fragCoord+float2(0.0,rayStep*2.0))+blackstarBright(fragCoord-float2(0.0,rayStep*2.0)))*0.09; float core=smoothstep(0.76,0.99,l); o=clamp(base+float3(0.30,0.43,0.72)*(streak+core*0.10),0.0,1.0);\n")

            Look.NEVER_YOUNG -> sb.append("  float2 uv=fragCoord/resolution; float band=clamp(1.0-abs(uv.x*0.82+uv.y*0.48-0.48)/0.34,0.0,1.0); float leak=clamp(band*band*0.82+(1.0-uv.x)*(1.0-uv.x)*0.22,0.0,1.0); float glow=max(dot(sourceImage.eval(fragCoord+float2(6.0,0.0)).rgb,float3(0.2126,0.7152,0.0722))-0.62,0.0)+max(dot(sourceImage.eval(fragCoord-float2(6.0,0.0)).rgb,float3(0.2126,0.7152,0.0722))-0.62,0.0)+max(dot(sourceImage.eval(fragCoord+float2(0.0,6.0)).rgb,float3(0.2126,0.7152,0.0722))-0.62,0.0)+max(dot(sourceImage.eval(fragCoord-float2(0.0,6.0)).rgb,float3(0.2126,0.7152,0.0722))-0.62,0.0); float grain=(fract(sin(dot(floor(fragCoord/2.0),float2(12.9,78.2)))*43758.5453)-0.5)*0.052; float fade=(1.0-l)*0.075; o=clamp(c.rgb*float3(1.20,1.06,0.76)+float3(0.105+glow*0.92+leak*0.42+fade,0.045+glow*0.38+leak*0.16+fade*0.72,0.025+glow*0.12+leak*0.045+fade*0.42)+grain*float3(1.0,0.72,0.48),0.0,1.0);\n")
            Look.FRACTURE -> sb.append("  float2 cell=floor(fragCoord/float2(max(resolution.x/8.0,1.0),max(resolution.y/13.0,1.0))); float seed=fract(sin(dot(cell,float2(127.1,311.7)))*43758.5453); float seam=sin(cell.y*1.71+cell.x*0.83+(seed-0.5)*2.4); float active=(mod(cell.x+cell.y*3.0+floor(seed*5.0),7.0)<1.0||seam>0.91)?1.0:0.0; float2 delta=float2(active*(seam*resolution.x*0.042+(seed-0.5)*resolution.x*0.036),active*mod(cell.y,3.0)*((seed-0.5)*resolution.y*0.012)); float2 p=clamp(fragCoord+delta,float2(0.0),resolution-float2(1.0)); float3 q=sourceImage.eval(p).rgb; float edge=active*step(mod(fragCoord.x, max(resolution.x/8.0,1.0)),2.0)*0.055; o=clamp(q+float3(edge,edge*0.30,-edge*0.45),0.0,1.0);\n")
            Look.WRONG -> sb.append("  float wrongLeft=dot(sourceImage.eval(fragCoord-float2(2.0,0.0)).rgb,float3(0.2126,0.7152,0.0722)); float wrongRight=dot(sourceImage.eval(fragCoord+float2(2.0,0.0)).rgb,float3(0.2126,0.7152,0.0722)); float wrongUp=dot(sourceImage.eval(fragCoord-float2(0.0,2.0)).rgb,float3(0.2126,0.7152,0.0722)); float wrongDown=dot(sourceImage.eval(fragCoord+float2(0.0,2.0)).rgb,float3(0.2126,0.7152,0.0722)); float wrongGx=wrongRight-wrongLeft; float wrongGy=wrongDown-wrongUp; float wrongDetail=l-(wrongLeft+wrongRight+wrongUp+wrongDown)*0.25; float wrongBand=floor(l*7.0+0.5)/7.0; float wrongTonal=l*0.72+wrongBand*0.28; float wrongShadow=1.0-smoothstep(0.22,0.52,l); float wrongHighlight=smoothstep(0.48,0.82,l); float wrongMiddle=clamp(1.0-wrongShadow-wrongHighlight,0.0,1.0); float wrongWarm=smoothstep(0.025,0.24,c.r-c.b*0.72); float wrongCool=smoothstep(0.025,0.22,c.b-c.r*0.68); float wrongGreen=smoothstep(0.02,0.20,c.g-max(c.r,c.b)*0.78); float3 wrongShadowColor=float3(0.16+wrongTonal*0.28,0.17+wrongTonal*0.22,0.23+wrongTonal*0.34); float3 wrongMiddleColor=float3(0.18+wrongTonal*0.42,0.27+wrongTonal*0.39,0.25+wrongTonal*0.28); float3 wrongHighColor=float3(0.53+wrongTonal*0.43,0.59+wrongTonal*0.35,0.19+wrongTonal*0.22); float3 wrongMapped=wrongShadowColor*wrongShadow+wrongMiddleColor*wrongMiddle+wrongHighColor*wrongHighlight; float wrongEdge=clamp((abs(wrongGx)+abs(wrongGy))*3.2,0.0,0.22); float wrongTexture=wrongDetail*0.72; o=clamp(wrongMapped+(c.rgb-float3(l))*0.30+float3(wrongTexture+wrongWarm*0.07-wrongCool*0.05+wrongGreen*0.09+wrongEdge*0.15,wrongTexture-wrongWarm*0.05+wrongCool*0.04+wrongGreen*0.08+wrongEdge*0.04,wrongTexture+wrongWarm*0.08+wrongCool*0.09-wrongGreen*0.07+wrongEdge*0.20),0.0,1.0);\n")
            Look.ELSEWHEN -> sb.append("  float2 uv=fragCoord/resolution; float2 pastPos=clamp(fragCoord-float2(resolution.x/42.0,resolution.y/68.0),float2(0.0),resolution-float2(1.0)); float2 futurePos=clamp(fragCoord+float2(resolution.x/35.0,resolution.y/54.0),float2(0.0),resolution-float2(1.0)); float past=dot(sourceImage.eval(pastPos).rgb,float3(0.2126,0.7152,0.0722)); float future=dot(sourceImage.eval(futurePos).rgb,float3(0.2126,0.7152,0.0722)); float temporal=sin(uv.x*28.0+uv.y*19.0)*0.5+0.5; float oldWeight=0.18+temporal*0.18; float futureWeight=0.12+(1.0-temporal)*0.14; float composite=clamp(l*(1.0-oldWeight-futureWeight)+past*oldWeight+future*futureWeight,0.0,1.0); float pastTrace=max(past-l,0.0)*0.16; float futureTrace=max(future-l,0.0)*0.12; o=clamp(float3(composite*0.96+pastTrace*0.42+futureTrace*0.12,composite*0.98+pastTrace*0.18+futureTrace*0.22,composite*1.02+pastTrace*0.10+futureTrace*0.34),0.0,1.0);\n")
            Look.DISCARDED -> sb.append("  float2 uv=fragCoord/resolution; float minDim=min(resolution.x,resolution.y); float2 p=(fragCoord-resolution*0.5)/(minDim*0.5); float radius=length(p); float angle=atan(p.y,p.x); float scale=1.0+0.34*radius*radius+0.055*sin(angle*3.0+radius*7.0)*radius; float2 pos=clamp(resolution*0.5+p*scale*(minDim*0.5),float2(0.0),resolution-float2(1.0)); float chroma=2.0+radius*5.0; float3 warped=float3(sourceImage.eval(pos+float2(chroma,0.0)).r,sourceImage.eval(pos).g,sourceImage.eval(pos-float2(chroma,0.0)).b); float discardedLuma=dot(warped,float3(0.2126,0.7152,0.0722)); float halo=max(dot(sourceImage.eval(pos).rgb,float3(0.2126,0.7152,0.0722))-0.72,0.0); o=clamp(warped*float3(0.70,0.66,0.92)+float3(discardedLuma*0.52+0.10+radius*0.10+halo*0.72,discardedLuma*0.20+0.025+halo*0.28,discardedLuma*0.38+0.16+radius*0.072+halo*0.92),0.0,1.0);\n")
            Look.DETACHED -> sb.append("  float2 detachedUv=fragCoord/resolution; float2 detachedP=detachedUv*2.0-1.0; float detachedRadius2=dot(detachedP,detachedP); float detachedPull=1.0-0.12*detachedRadius2; float2 detachedPos=clamp(resolution*0.5+detachedP*resolution*0.5*detachedPull,float2(0.0),resolution-float2(1.0)); float detachedScale=min(resolution.x,resolution.y)/1000.0; float detachedRad=(1.5+10.0*detachedRadius2)*detachedScale; float3 detachedBase=sourceImage.eval(detachedPos).rgb; float3 detachedBlur=(sourceImage.eval(detachedPos+float2(-detachedRad,-detachedRad*0.72)).rgb+sourceImage.eval(detachedPos+float2(detachedRad,-detachedRad*0.72)).rgb+sourceImage.eval(detachedPos+float2(-detachedRad,detachedRad*0.72)).rgb+sourceImage.eval(detachedPos+float2(detachedRad,detachedRad*0.72)).rgb)*0.25; float detachedMix=clamp(detachedRadius2*1.6+0.12,0.0,0.85); float3 detachedGhost=sourceImage.eval(detachedPos-float2(9.0*detachedScale,0.0)).rgb; float3 detachedColor=mix(mix(detachedBase,detachedBlur,detachedMix),detachedGhost,0.22); float detachedGray=dot(detachedColor,float3(0.2126,0.7152,0.0722)); detachedColor=mix(float3(detachedGray),detachedColor,0.35); detachedColor=(detachedColor-float3(0.45))*0.82+float3(0.45); float detachedVignette=clamp(1.0-detachedRadius2*0.12,0.62,1.0); o=clamp(detachedColor*float3(0.94,1.015,0.98)*detachedVignette+float3(0.018,0.025,0.022),0.0,1.0);\n")
            Look.FRIENDS -> sb.append("  float friendsRadius=max(floor(min(resolution.x,resolution.y)/900.0),1.0); float3 friendsL=sourceImage.eval(fragCoord+float2(-friendsRadius,0.0)).rgb; float3 friendsR=sourceImage.eval(fragCoord+float2(friendsRadius,0.0)).rgb; float3 friendsU=sourceImage.eval(fragCoord+float2(0.0,-friendsRadius)).rgb; float3 friendsD=sourceImage.eval(fragCoord+float2(0.0,friendsRadius)).rgb; float3 friendsNW=sourceImage.eval(fragCoord+float2(-friendsRadius,-friendsRadius)).rgb; float3 friendsNE=sourceImage.eval(fragCoord+float2(friendsRadius,-friendsRadius)).rgb; float3 friendsSW=sourceImage.eval(fragCoord+float2(-friendsRadius,friendsRadius)).rgb; float3 friendsSE=sourceImage.eval(fragCoord+float2(friendsRadius,friendsRadius)).rgb; float friendsLL=dot(friendsL,float3(0.2126,0.7152,0.0722)); float friendsLR=dot(friendsR,float3(0.2126,0.7152,0.0722)); float friendsLU=dot(friendsU,float3(0.2126,0.7152,0.0722)); float friendsLD=dot(friendsD,float3(0.2126,0.7152,0.0722)); float friendsLNW=dot(friendsNW,float3(0.2126,0.7152,0.0722)); float friendsLNE=dot(friendsNE,float3(0.2126,0.7152,0.0722)); float friendsLSW=dot(friendsSW,float3(0.2126,0.7152,0.0722)); float friendsLSE=dot(friendsSE,float3(0.2126,0.7152,0.0722)); float friendsWL=0.82*clamp(1.0-abs(friendsLL-l)*2.6,0.12,1.0); float friendsWR=0.82*clamp(1.0-abs(friendsLR-l)*2.6,0.12,1.0); float friendsWU=0.82*clamp(1.0-abs(friendsLU-l)*2.6,0.12,1.0); float friendsWD=0.82*clamp(1.0-abs(friendsLD-l)*2.6,0.12,1.0); float friendsWNW=0.58*clamp(1.0-abs(friendsLNW-l)*2.6,0.12,1.0); float friendsWNE=0.58*clamp(1.0-abs(friendsLNE-l)*2.6,0.12,1.0); float friendsWSW=0.58*clamp(1.0-abs(friendsLSW-l)*2.6,0.12,1.0); float friendsWSE=0.58*clamp(1.0-abs(friendsLSE-l)*2.6,0.12,1.0); float friendsWeight=friendsWL+friendsWR+friendsWU+friendsWD+friendsWNW+friendsWNE+friendsWSW+friendsWSE; float3 friendsAvg=(friendsL*friendsWL+friendsR*friendsWR+friendsU*friendsWU+friendsD*friendsWD+friendsNW*friendsWNW+friendsNE*friendsWNE+friendsSW*friendsWSW+friendsSE*friendsWSE)/friendsWeight; float friendsMean=(friendsLL+friendsLR+friendsLU+friendsLD)*0.25; float friendsGx=(friendsLR-friendsLL)*0.5; float friendsGy=(friendsLD-friendsLU)*0.5; float friendsEdge=length(float2(friendsGx,friendsGy)); float friendsTexture=clamp(abs(l-friendsMean)*4.2+friendsEdge*2.0,0.0,1.0); float friendsSoft=clamp((0.20+(1.0-friendsTexture)*0.09)*(1.0-friendsEdge*0.55),0.12,0.28); float friendsDetail=(l-friendsMean)*(0.10+friendsTexture*0.18); float3 friendsVelvet=mix(c.rgb,friendsAvg,friendsSoft)+float3(friendsDetail); float friendsGlow=max(max(max(friendsLL,friendsLR),max(friendsLU,friendsLD))-0.68,0.0)*(0.18+friendsTexture*0.08); float friendsShadow=(1.0-l)*0.022; o=clamp(float3(friendsVelvet.r*1.035+0.018+friendsGlow*0.22+friendsShadow+friendsDetail*0.12,friendsVelvet.g*1.012+0.012+friendsGlow*0.13+friendsShadow*0.78+friendsDetail*0.10,friendsVelvet.b*0.965+0.012+friendsGlow*0.055+friendsShadow*0.58+friendsDetail*0.08),0.0,1.0);\n")
            Look.DISSOLVE -> sb.append("  float radius=max(floor(min(resolution.x,resolution.y)/220.0),2.0); float3 qL=sourceImage.eval(fragCoord+float2(-radius,0.0)).rgb; float3 qR=sourceImage.eval(fragCoord+float2(radius,0.0)).rgb; float3 qU=sourceImage.eval(fragCoord+float2(0.0,-radius)).rgb; float3 qD=sourceImage.eval(fragCoord+float2(0.0,radius)).rgb; float3 qNW=sourceImage.eval(fragCoord+float2(-radius,-radius)).rgb; float3 qNE=sourceImage.eval(fragCoord+float2(radius,-radius)).rgb; float3 qSW=sourceImage.eval(fragCoord+float2(-radius,radius)).rgb; float3 qSE=sourceImage.eval(fragCoord+float2(radius,radius)).rgb; float3 meanColor=(qL+qR+qU+qD+qNW+qNE+qSW+qSE)*0.125; float best=1e6; float3 target=qL; float dist=dot((c.rgb-qL)*(c.rgb-qL),float3(0.30,0.59,0.11)); if(dist<best){best=dist;target=qL;} dist=dot((c.rgb-qR)*(c.rgb-qR),float3(0.30,0.59,0.11)); if(dist<best){best=dist;target=qR;} dist=dot((c.rgb-qU)*(c.rgb-qU),float3(0.30,0.59,0.11)); if(dist<best){best=dist;target=qU;} dist=dot((c.rgb-qD)*(c.rgb-qD),float3(0.30,0.59,0.11)); if(dist<best){best=dist;target=qD;} dist=dot((c.rgb-qNW)*(c.rgb-qNW),float3(0.30,0.59,0.11)); if(dist<best){best=dist;target=qNW;} dist=dot((c.rgb-qNE)*(c.rgb-qNE),float3(0.30,0.59,0.11)); if(dist<best){best=dist;target=qNE;} dist=dot((c.rgb-qSW)*(c.rgb-qSW),float3(0.30,0.59,0.11)); if(dist<best){best=dist;target=qSW;} dist=dot((c.rgb-qSE)*(c.rgb-qSE),float3(0.30,0.59,0.11)); if(dist<best){target=qSE;} float outlier=sqrt(max(dot((c.rgb-meanColor)*(c.rgb-meanColor),float3(0.30,0.59,0.11)),0.0)); float cell=max(min(resolution.x,resolution.y)/42.0,5.0); float2 p=fragCoord/cell; float organic=dissolveNoise(p*0.72)*0.52+dissolveNoise(p*1.65+float2(19.7,-8.3))*0.31+dissolveNoise(p*3.4+float2(-4.1,13.2))*0.17; float patch=smoothstep(-0.18,0.30,organic+outlier*1.25-0.10); float chromatic=smoothstep(0.055,0.28,outlier); float amount=clamp(patch*chromatic*0.82,0.0,0.78); float targetL=dot(target,float3(0.2126,0.7152,0.0722)); float sourceL=dot(c.rgb,float3(0.2126,0.7152,0.0722)); float meanL=dot(meanColor,float3(0.2126,0.7152,0.0722)); float correction=(sourceL-targetL)*0.42+(l-meanL)*0.22; float3 dissolved=clamp(target+float3(correction),0.0,1.0); o=mix(c.rgb,dissolved,amount);\n")
            Look.ESSENCE -> sb.append("  float essenceRadius=max(floor(min(resolution.x,resolution.y)/900.0),1.0); float essenceLeft=dot(sourceImage.eval(fragCoord-float2(essenceRadius,0.0)).rgb,float3(0.2126,0.7152,0.0722)); float essenceRight=dot(sourceImage.eval(fragCoord+float2(essenceRadius,0.0)).rgb,float3(0.2126,0.7152,0.0722)); float essenceUp=dot(sourceImage.eval(fragCoord-float2(0.0,essenceRadius)).rgb,float3(0.2126,0.7152,0.0722)); float essenceDown=dot(sourceImage.eval(fragCoord+float2(0.0,essenceRadius)).rgb,float3(0.2126,0.7152,0.0722)); float essenceFar=essenceRadius*3.0; float essenceFarLeft=dot(sourceImage.eval(fragCoord-float2(essenceFar,0.0)).rgb,float3(0.2126,0.7152,0.0722)); float essenceFarRight=dot(sourceImage.eval(fragCoord+float2(essenceFar,0.0)).rgb,float3(0.2126,0.7152,0.0722)); float essenceFarUp=dot(sourceImage.eval(fragCoord-float2(0.0,essenceFar)).rgb,float3(0.2126,0.7152,0.0722)); float essenceFarDown=dot(sourceImage.eval(fragCoord+float2(0.0,essenceFar)).rgb,float3(0.2126,0.7152,0.0722)); float essenceMean=(essenceLeft+essenceRight+essenceUp+essenceDown)*0.25; float essenceFarMean=(essenceFarLeft+essenceFarRight+essenceFarUp+essenceFarDown)*0.25; float essenceGx=(essenceRight-essenceLeft)*0.5; float essenceGy=(essenceDown-essenceUp)*0.5; float essenceCurvature=essenceMean-l; float essenceBroad=essenceFarMean-l; float essenceHeight=clamp(l+essenceCurvature*0.85+essenceBroad*0.38,0.0,1.0); float essenceTexture=clamp(abs(essenceCurvature)*5.0+(abs(essenceGx)+abs(essenceGy))*2.4+abs(essenceBroad)*1.2,0.0,1.0); float essencePhase=essenceHeight*11.5+(essenceMean-essenceFarMean)*1.8; float essencePart=fract(essencePhase); float essenceDistance=min(essencePart,1.0-essencePart); float essenceContour=1.0-smoothstep(0.018,0.085,essenceDistance); float essenceFinePart=fract(essenceHeight*27.0+essenceCurvature*2.5); float essenceFineDistance=min(essenceFinePart,1.0-essenceFinePart); float essenceFine=(1.0-smoothstep(0.012,0.055,essenceFineDistance))*smoothstep(0.12,0.48,essenceTexture)*0.42; float essenceRelief=clamp(0.30+essenceHeight*0.72,0.0,1.0); float essenceLight=clamp(0.82-essenceGx*3.2-essenceGy*2.2+essenceBroad*1.8,0.48,1.18); float essenceRidge=clamp(abs(essenceCurvature)*2.4+essenceTexture*0.12,0.0,0.25); float essenceTone=clamp(essenceRelief*essenceLight+essenceRidge*0.16-essenceContour*(0.34+essenceTexture*0.14)-essenceFine*0.16,0.0,1.0); o=clamp(float3(essenceTone*1.02+0.008,essenceTone*0.99+0.008,essenceTone*0.94+0.012),0.0,1.0);\n")
            Look.TTDL -> sb.append("  float ttdlRadius=max(min(resolution.x,resolution.y)/512.0,1.0); float ttdlLeft=dot(sourceImage.eval(fragCoord-float2(ttdlRadius,0.0)).rgb,float3(0.2126,0.7152,0.0722)); float ttdlRight=dot(sourceImage.eval(fragCoord+float2(ttdlRadius,0.0)).rgb,float3(0.2126,0.7152,0.0722)); float ttdlUp=dot(sourceImage.eval(fragCoord-float2(0.0,ttdlRadius)).rgb,float3(0.2126,0.7152,0.0722)); float ttdlDown=dot(sourceImage.eval(fragCoord+float2(0.0,ttdlRadius)).rgb,float3(0.2126,0.7152,0.0722)); float ttdlMean=(ttdlLeft+ttdlRight+ttdlUp+ttdlDown)*0.25; float ttdlEdge=abs(ttdlRight-ttdlLeft)+abs(ttdlDown-ttdlUp); float ttdlChroma=max(c.r,max(c.g,c.b))-min(c.r,min(c.g,c.b)); float ttdlLocal=abs(l-ttdlMean); float ttdlTexture=clamp(ttdlLocal*3.2+ttdlEdge*1.8+ttdlChroma*0.16,0.0,1.0); float ttdlCoarseNoise=fract(sin(dot(floor(fragCoord/3.0),float2(12.9898,78.233)))*43758.5453)-0.5; float ttdlFineNoise=fract(sin(dot(floor(fragCoord),float2(12.9898,78.233)))*43758.5453)-0.5; float ttdlChemistry=smoothstep(0.025,0.17,ttdlLocal*1.15+ttdlEdge*0.55+ttdlChroma*0.12)*(0.55+abs(ttdlCoarseNoise)*0.45); float ttdlTone=clamp((l-0.34)*1.68+0.43,0.0,1.0); float ttdlShape=clamp(ttdlTone*(0.90+0.10*ttdlTone),0.0,1.0); float ttdlScreen=sin((fragCoord.x*0.73+fragCoord.y*0.41)*3.14159265); float ttdlQuant=clamp(floor((ttdlShape+ttdlScreen*0.035+0.0375)/0.075)*0.075,0.0,1.0); float ttdlHalftone=smoothstep(0.04,0.26,ttdlTexture)*0.20; float ttdlBroken=mix(ttdlShape,ttdlQuant,ttdlHalftone); float ttdlEmulsion=ttdlCoarseNoise*smoothstep(0.07,0.30,ttdlTexture+ttdlChroma*0.18)*0.045; float ttdlChemical=ttdlCoarseNoise*ttdlChemistry*0.028; float ttdlGrain=ttdlFineNoise*(0.008+(1.0-l)*0.020+ttdlTexture*0.010); float ttdlBase=clamp(ttdlBroken+ttdlEmulsion+ttdlChemical+ttdlGrain,0.0,1.0); float ttdlPeak=max(max(ttdlLeft,ttdlRight),max(ttdlUp,ttdlDown)); float ttdlSilver=smoothstep(0.66,0.94,l+ttdlPeak*0.035)*(0.10+ttdlTexture*0.08); float ttdlSilverTone=mix(ttdlBase,1.0,ttdlSilver); float ttdlShadow=1.0-smoothstep(0.06,0.48,l); float ttdlWarm=smoothstep(0.02,0.16,c.r-max(c.g,c.b)*0.72); float ttdlBrown=clamp(ttdlShadow*0.055+ttdlChemistry*0.040+ttdlWarm*0.025,0.0,0.12); o=clamp(float3(ttdlSilverTone+ttdlBrown*0.85,ttdlSilverTone+ttdlBrown*0.32,ttdlSilverTone-ttdlBrown*0.38),0.0,1.0);\n")
            Look.CAMEL_BROWN -> sb.append("  float2 uv=fragCoord/resolution; float band=clamp(1.0-abs(uv.x*0.72+uv.y*0.54-0.46)/0.42,0.0,1.0); float leak=band*band*0.34+(1.0-uv.x)*(1.0-uv.x)*0.12; float glow=max(dot(sourceImage.eval(fragCoord+float2(5.0,0.0)).rgb,float3(0.2126,0.7152,0.0722))-0.72,0.0)+max(dot(sourceImage.eval(fragCoord-float2(5.0,0.0)).rgb,float3(0.2126,0.7152,0.0722))-0.72,0.0)+max(dot(sourceImage.eval(fragCoord+float2(0.0,5.0)).rgb,float3(0.2126,0.7152,0.0722))-0.72,0.0)+max(dot(sourceImage.eval(fragCoord-float2(0.0,5.0)).rgb,float3(0.2126,0.7152,0.0722))-0.72,0.0); float grain=(fract(sin(dot(floor(fragCoord/2.0),float2(17.1,43.7)))*43758.5453)-0.5)*0.052; float faded=(1.0-l)*0.045; float soft=(l-0.48)*0.86+0.49; o=clamp(c.rgb*float3(0.78,0.70,0.56)+float3(0.095+soft*0.20+glow*0.48+leak*0.28+faded,0.060+soft*0.17+glow*0.23+leak*0.12+faded*0.72,0.025+soft*0.11+glow*0.07+leak*0.035+faded*0.40)+grain*float3(1.0,0.72,0.42),0.0,1.0);\n")
            Look.RHOTMANS_RED -> sb.append("  float rhGray=dot(c.rgb,float3(0.2126,0.7152,0.0722)); float redSignal=max(c.r-max(c.g,c.b)*0.72-0.10,0.0); float localRed=(sourceImage.eval(fragCoord+float2(3.0,0.0)).r+sourceImage.eval(fragCoord-float2(3.0,0.0)).r)*0.5; float redPulse=clamp(redSignal*1.55+max(localRed-0.58,0.0)*0.42,0.0,0.72); float grain=(fract(sin(dot(floor(fragCoord/2.0),float2(12.9,78.2)))*43758.5453)-0.5)*0.09; float dirty=(1.0-rhGray)*0.035; float crushed=clamp((rhGray-0.12)*0.62+0.018,0.0,0.34); o=clamp(float3(crushed*0.62+redPulse*0.72+dirty+grain,crushed*0.36+redPulse*0.075+dirty*0.30+grain*0.42,crushed*0.42+redPulse*0.11+0.012+grain*0.55),float3(0.0),float3(0.82,0.34,0.38));\n")
            Look.PIXEL_SOUL -> sb.append("  float d = fract(sin(dot(floor(fragCoord / 3.0), float2(12.9898, 78.233))) * 43758.5453) * 0.035; o = floor(clamp(c.rgb + d, 0.0, 1.0) * 5.0) / 4.0;\n")
        }
    }



    private fun appendColorMixer(sb: StringBuilder, mixer: com.delusions.camera.look.ColorMixerSettings) {
        if (mixer.isDefault) return
        sb.append("  float3 hsv = rgb2hsv(clamp(o, 0.0, 1.0));\n")
        sb.append("  float totalW=0.0; float hd=0.0; float sd=0.0; float ld=0.0;\n")
        val centers=floatArrayOf(0f,30f,60f,120f,180f,240f,270f,315f)
        for(i in centers.indices){val a=mixer.ranges.getOrNull(i)?:continue
            val hh=String.format(Locale.US,"%.4f",a.hue);val ss=String.format(Locale.US,"%.4f",a.saturation);val ll=String.format(Locale.US,"%.4f",a.luminance);val c=centers[i]
            sb.append("  { float d=abs(hsv.x-$c); d=min(d,360.0-d); float w=exp(-(d*d)/1152.0)*(0.35+hsv.y*0.65); totalW+=w; hd+=w*$hh; sd+=w*$ss; ld+=w*$ll; }\n")
        }
        sb.append("  if(totalW>0.0001){ hsv.x=mod(hsv.x+hd/max(1.0,totalW)+360.0,360.0); hsv.y=clamp(hsv.y*(1.0+sd/max(1.0,totalW)),0.0,1.0); hsv.z=clamp(hsv.z+ld/max(1.0,totalW)*0.35,0.0,1.0); o=hsv2rgb(hsv); }\n")
    }
    private fun appendHsvHelpers(sb: StringBuilder) {
        sb.append("float3 rgb2hsv(float3 c){float4 K=float4(0.0,-1.0/3.0,2.0/3.0,-1.0);float4 p=mix(float4(c.bg,K.wz),float4(c.gb,K.xy),step(c.b,c.g));float4 q=mix(float4(p.xyw,c.r),float4(c.r,p.yzx),step(p.x,c.r));float d=q.x-min(q.w,q.y);float e=1.0e-10;return float3(abs(q.z+(q.w-q.y)/(6.0*d+e))*360.0,d/(q.x+e),q.x);}\n")
        sb.append("float3 hsv2rgb(float3 c){float3 p=abs(mod(c.xxx+float3(0.0,240.0,120.0),360.0)/60.0-3.0);return c.z*mix(float3(1.0),clamp(p-1.0,0.0,1.0),c.y);}\n")
    }

    private fun appendAdjustments(sb: StringBuilder, p: ImageAdjustments) {
        val exposure = String.format(Locale.US, "%.5f", Math.pow(2.0, p.exposure.toDouble()).toFloat())
        fun f(v: Float) = String.format(Locale.US, "%.5f", v)
        sb.append("  float adjustmentLum = dot(o, float3(0.2126, 0.7152, 0.0722));\n")
        sb.append("  o = (o * ${exposure} - 0.5) * ${f(p.contrast)} + 0.5;\n")
        sb.append("  float gray = dot(o, float3(0.2126, 0.7152, 0.0722));\n")
        sb.append("  o = mix(float3(gray), o, ${f(p.saturation)});\n")
        sb.append("  o += float3(${f(p.temperature * 0.075f + p.tint * 0.03f)}, ${f(p.tint * 0.055f)}, ${f(-p.temperature * 0.075f + p.tint * 0.025f)});\n")
        sb.append("  o += ${f(p.shadows)} * (1.0 - adjustmentLum) * 0.22 + ${f(p.highlights)} * adjustmentLum * 0.18;\n")
        if (p.vignette > 0f) {
            sb.append("  float2 vignetteUV = fragCoord / max(resolution - float2(1.0), float2(1.0)); float2 vignetteDelta = (vignetteUV - 0.5) * 2.0; float vignetteFactor = clamp(1.0 - ${f(p.vignette * 0.58f)} * clamp(dot(vignetteDelta, vignetteDelta), 0.0, 2.0), 0.25, 1.0); o *= vignetteFactor;\n")
        }
        if (p.grain > 0f) sb.append("  float grainNoise = fract(sin(dot(fragCoord, float2(12.9898,78.233))) * 43758.5453) - 0.5; o += grainNoise * ${f(p.grain * 0.075f)};\n")
        sb.append("  o = clamp(o, 0.0, 1.0);\n")
    }

    private fun appendFalseColor(sb: StringBuilder) {
        for (band in FalseColor.BANDS) {
            sb.append("  if (l >= ${f(band.from)} && l < ${f(band.to)}) { o = float3(")
                .append(f(band.r / 255f)).append(", ")
                .append(f(band.g / 255f)).append(", ")
                .append(f(band.b / 255f)).append("); }\n")
        }
    }

    // Locale.US on purpose: on a phone with a Russian locale "%f" would print a decimal comma
    // and the shader would not compile.
    private fun f(v: Float): String = String.format(Locale.US, "%.6f", v)
}
