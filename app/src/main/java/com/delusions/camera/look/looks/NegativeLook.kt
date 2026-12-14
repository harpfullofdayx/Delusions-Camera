package com.delusions.camera.look

/**
 * CPU implementation of the NEGATIVE Look.
 *
 * Kept channel-wise to avoid per-pixel objects or temporary arrays in ImagePipeline.
 * The operations intentionally preserve the original floating-point precision.
 */
object NegativeLook {
    fun red(value: Float): Float = 1f - value
    fun green(value: Float): Float = 1f - value
    fun blue(value: Float): Float = 1f - value
}
