package com.delusions.camera.look

import androidx.compose.runtime.Immutable
import org.json.JSONArray
import org.json.JSONObject
import kotlin.math.abs
import kotlin.math.exp
import kotlin.math.max
import kotlin.math.min

enum class ColorRange(val label: String, val centerHue: Float) {
    RED("RED", 0f), ORANGE("ORANGE", 30f), YELLOW("YELLOW", 60f), GREEN("GREEN", 120f),
    CYAN("CYAN / TURQUOISE", 180f), BLUE("BLUE", 240f), PURPLE("PURPLE", 270f), MAGENTA("MAGENTA", 315f)
}
@Immutable
data class ColorRangeAdjustment(val hue: Float=0f, val saturation: Float=0f, val luminance: Float=0f) {
    fun normalized()=copy(hue=hue.coerceIn(-180f,180f),saturation=saturation.coerceIn(-1f,1f),luminance=luminance.coerceIn(-1f,1f))
    fun toJson()=JSONObject().put("hue",hue.toDouble()).put("saturation",saturation.toDouble()).put("luminance",luminance.toDouble())
    companion object { fun fromJson(o:JSONObject?)=o?.let{ColorRangeAdjustment(it.optDouble("hue",0.0).toFloat(),it.optDouble("saturation",0.0).toFloat(),it.optDouble("luminance",0.0).toFloat()).normalized()}?:ColorRangeAdjustment() }
}
@Immutable
data class ColorMixerSettings(val ranges:List<ColorRangeAdjustment> = List(ColorRange.values().size){ColorRangeAdjustment()}) {
    val isDefault get()=ranges.all{it==ColorRangeAdjustment()}
    fun normalized()=copy(ranges=ColorRange.values().indices.map{ranges.getOrNull(it)?.normalized()?:ColorRangeAdjustment()})
    fun toJson()=JSONArray().also{a->normalized().ranges.forEach{a.put(it.toJson())}}
    fun adjustment(range:ColorRange)=ranges.getOrNull(range.ordinal)?:ColorRangeAdjustment()
    fun update(range:ColorRange,value:ColorRangeAdjustment)=copy(ranges=ColorRange.values().indices.map{i->if(i==range.ordinal)value.normalized() else ranges.getOrNull(i)?:ColorRangeAdjustment()})
    companion object { val DEFAULT=ColorMixerSettings(); fun fromJson(a:JSONArray?)=if(a==null)DEFAULT else ColorMixerSettings(ColorRange.values().indices.map{ColorRangeAdjustment.fromJson(a.optJSONObject(it))}).normalized() }
}
object ColorMixerMath {
    /**
     * Precomputed hue weights for one photo. The old implementation evaluated eight exp()
     * calls and allocated several FloatArrays for every single pixel.
     */
    class Prepared internal constructor(
        internal val hueWeights: FloatArray,
        internal val hueAdjustments: FloatArray,
        internal val saturationAdjustments: FloatArray,
        internal val luminanceAdjustments: FloatArray
    )

    fun prepare(settings: ColorMixerSettings): Prepared? {
        if (settings.isDefault) return null
        val ranges = ColorRange.values()
        val weights = FloatArray(360 * ranges.size)
        val hue = FloatArray(ranges.size)
        val saturation = FloatArray(ranges.size)
        val luminance = FloatArray(ranges.size)
        for (i in ranges.indices) {
            val adjustment = settings.adjustment(ranges[i])
            hue[i] = adjustment.hue
            saturation[i] = adjustment.saturation
            luminance[i] = adjustment.luminance
            for (degree in 0 until 360) {
                val distance0 = abs(degree.toFloat() - ranges[i].centerHue)
                val distance = min(distance0, 360f - distance0)
                weights[degree * ranges.size + i] =
                    exp((-(distance * distance) / (2f * 24f * 24f)).toDouble()).toFloat()
            }
        }
        return Prepared(weights, hue, saturation, luminance)
    }

    /** Writes into a reusable output array; this method allocates nothing per pixel. */
    fun apply(r: Float, g: Float, b: Float, prepared: Prepared, output: FloatArray) {
        val maximum = max(r, max(g, b))
        val minimum = min(r, min(g, b))
        val delta = maximum - minimum
        var h = when {
            delta == 0f -> 0f
            maximum == r -> 60f * (((g - b) / delta) % 6f)
            maximum == g -> 60f * ((b - r) / delta + 2f)
            else -> 60f * ((r - g) / delta + 4f)
        }
        if (h < 0f) h += 360f
        val saturation = if (maximum == 0f) 0f else delta / maximum

        val baseDegree = h.toInt().coerceIn(0, 359)
        val nextDegree = (baseDegree + 1) % 360
        val fraction = h - baseDegree
        val count = prepared.hueAdjustments.size
        val saturationWeight = 0.35f + saturation * 0.65f
        var hueDelta = 0f
        var saturationDelta = 0f
        var luminanceDelta = 0f
        var total = 0f

        for (i in 0 until count) {
            val base = prepared.hueWeights[baseDegree * count + i]
            val next = prepared.hueWeights[nextDegree * count + i]
            val weight = (base + (next - base) * fraction) * saturationWeight
            hueDelta += prepared.hueAdjustments[i] * weight
            saturationDelta += prepared.saturationAdjustments[i] * weight
            luminanceDelta += prepared.luminanceAdjustments[i] * weight
            total += weight
        }
        val divisor = max(1f, total)
        hueDelta /= divisor
        saturationDelta /= divisor
        luminanceDelta /= divisor

        h = (h + hueDelta + 360f) % 360f
        val outSaturation = (saturation * (1f + saturationDelta)).coerceIn(0f, 1f)
        val value = (maximum + luminanceDelta * 0.35f).coerceIn(0f, 1f)

        val sector = h / 60f
        val chroma = value * outSaturation
        val x = chroma * (1f - abs(sector % 2f - 1f))
        val match = value - chroma
        val sectorRgb = when (sector.toInt()) {
            0 -> 0
            1 -> 1
            2 -> 2
            3 -> 3
            4 -> 4
            else -> 5
        }
        when (sectorRgb) {
            0 -> { output[0] = chroma + match; output[1] = x + match; output[2] = match }
            1 -> { output[0] = x + match; output[1] = chroma + match; output[2] = match }
            2 -> { output[0] = match; output[1] = chroma + match; output[2] = x + match }
            3 -> { output[0] = match; output[1] = x + match; output[2] = chroma + match }
            4 -> { output[0] = x + match; output[1] = match; output[2] = chroma + match }
            else -> { output[0] = chroma + match; output[1] = match; output[2] = x + match }
        }
    }
}
