package com.delusions.camera.monitor

class FalseColorBand(val from: Float, val to: Float, val r: Int, val g: Int, val b: Int)

/**
 * Monitoring only: shown on the live preview, never read by the photo pipeline.
 * Bands are applied to Rec.709 luma of the (already processed) preview signal.
 * This is an exposure aid, NOT a calibrated IRE/waveform measurement.
 */
object FalseColor {
    val BANDS = listOf(
        FalseColorBand(0.00f, 0.03f, 130, 0, 170),   // crushed blacks
        FalseColorBand(0.03f, 0.10f, 0, 80, 210),    // deep shadows
        FalseColorBand(0.38f, 0.46f, 0, 170, 70),    // mid grey
        FalseColorBand(0.52f, 0.60f, 235, 150, 175), // skin-tone range
        FalseColorBand(0.90f, 0.97f, 245, 225, 0),   // near clipping
        FalseColorBand(0.97f, 1.01f, 255, 0, 0)      // clipping
    )
}
