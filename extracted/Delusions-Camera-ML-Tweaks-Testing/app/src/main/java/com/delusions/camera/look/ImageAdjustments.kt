package com.delusions.camera.look

import androidx.compose.runtime.Immutable
import org.json.JSONObject
import kotlin.math.pow

/**
 * Unified image-control state. Values are normalized and shared by preview, photo processing
 * and profile serialization.
 */
@Immutable
data class ImageAdjustments(
    val exposure: Float = 0f,       // -2..+2 EV
    val contrast: Float = 1f,       // 0.5..1.5
    val saturation: Float = 1f,     // 0..2
    val temperature: Float = 0f,    // -1..+1
    val tint: Float = 0f,           // -1..+1
    val highlights: Float = 0f,     // -1..+1
    val shadows: Float = 0f,        // -1..+1
    val sharpness: Float = 0f,      // 0..1
    val grain: Float = 0f,          // 0..1
    val vignette: Float = 0f,       // 0..1
    val colorMixer: ColorMixerSettings = ColorMixerSettings.DEFAULT
) {
    val isDefault: Boolean
        get() = this == DEFAULT

    fun normalized() = copy(
        exposure = exposure.coerceIn(-2f, 2f),
        contrast = contrast.coerceIn(0.5f, 1.5f),
        saturation = saturation.coerceIn(0f, 2f),
        temperature = temperature.coerceIn(-1f, 1f),
        tint = tint.coerceIn(-1f, 1f),
        highlights = highlights.coerceIn(-1f, 1f),
        shadows = shadows.coerceIn(-1f, 1f),
        sharpness = sharpness.coerceIn(0f, 1f),
        grain = grain.coerceIn(0f, 1f),
        vignette = vignette.coerceIn(0f, 1f),
        colorMixer = colorMixer.normalized()
    )

    fun toJson(): JSONObject = JSONObject().apply {
        put("exposure", exposure.toDouble()); put("contrast", contrast.toDouble())
        put("saturation", saturation.toDouble()); put("temperature", temperature.toDouble())
        put("tint", tint.toDouble()); put("highlights", highlights.toDouble())
        put("shadows", shadows.toDouble()); put("sharpness", sharpness.toDouble())
        put("grain", grain.toDouble()); put("vignette", vignette.toDouble()); put("colorMixer", colorMixer.toJson())
    }

    companion object {
        val DEFAULT = ImageAdjustments()
        fun fromJson(json: JSONObject) = ImageAdjustments(
            exposure = json.optDouble("exposure", 0.0).toFloat(),
            contrast = json.optDouble("contrast", 1.0).toFloat(),
            saturation = json.optDouble("saturation", 1.0).toFloat(),
            temperature = json.optDouble("temperature", 0.0).toFloat(),
            tint = json.optDouble("tint", 0.0).toFloat(),
            highlights = json.optDouble("highlights", 0.0).toFloat(),
            shadows = json.optDouble("shadows", 0.0).toFloat(),
            sharpness = json.optDouble("sharpness", 0.0).toFloat(),
            grain = json.optDouble("grain", 0.0).toFloat(),
            vignette = json.optDouble("vignette", 0.0).toFloat(),
            colorMixer = ColorMixerSettings.fromJson(json.optJSONArray("colorMixer"))
        ).normalized()
    }
}

/** A saved preset. Built-in presets are generated in the UI; this model stores user presets. */
@Immutable
data class UserProfile(
    val id: String,
    val name: String,
    val look: Look,
    val adjustments: ImageAdjustments,
    val favorite: Boolean = false
)
