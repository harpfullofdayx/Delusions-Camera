package com.delusions.camera.look

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Typeface
import kotlin.math.max

/**
 * Adds a restrained instant-photo frame to the processed image.
 * The input bitmap is never modified; ownership of the returned bitmap belongs to the caller.
 */
object SignatureFrameRenderer {
    fun apply(source: Bitmap, finish: String, signature: String, fontKey: String = "CURSIVE"): Bitmap {
        val side = max(24, (minOf(source.width, source.height) * 0.045f).toInt())
        val top = side
        val bottom = max(side * 2, (source.height * 0.17f).toInt())
        val output = Bitmap.createBitmap(source.width + side * 2, source.height + top + bottom, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(output)
        val frameColor = if (finish.equals("BLACK", true)) Color.rgb(9, 9, 10) else Color.rgb(239, 237, 232)
        val inkColor = if (finish.equals("BLACK", true)) Color.rgb(239, 237, 232) else Color.rgb(24, 23, 22)
        canvas.drawColor(frameColor)
        val imageRect = RectF(side.toFloat(), top.toFloat(), (side + source.width).toFloat(), (top + source.height).toFloat())
        val imagePaint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG or Paint.DITHER_FLAG)
        canvas.drawBitmap(source, null, imageRect, imagePaint)

        val caption = signature.trim().take(32)
        if (caption.isNotEmpty()) {
            val textPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = inkColor
                textAlign = Paint.Align.CENTER
                textSize = max(24f, source.width * 0.035f)
                typeface = typefaceFor(fontKey)
                setShadowLayer(0.35f, 0f, 0.25f, if (finish.equals("BLACK", true)) Color.BLACK else Color.WHITE)
            }
            val baseline = source.height + top + (bottom * 0.64f)
            canvas.drawText(caption, output.width / 2f, baseline, textPaint)
        }
        return output
    }

    private fun typefaceFor(key: String): Typeface {
        val (family, style) = when (key) {
            "SERIF" -> "serif" to Typeface.NORMAL
            "EDITORIAL" -> "serif" to Typeface.BOLD_ITALIC
            "SANS" -> "sans-serif" to Typeface.NORMAL
            "CONDENSED" -> "sans-serif-condensed" to Typeface.NORMAL
            "TYPEWRITER" -> "serif-monospace" to Typeface.NORMAL
            "CURSIVE" -> "cursive" to Typeface.NORMAL
            "HAND" -> "casual" to Typeface.NORMAL
            "GOTHIC" -> "fantasy" to Typeface.NORMAL
            "CASUAL" -> "sans-serif-black" to Typeface.NORMAL
            "MONO" -> "monospace" to Typeface.NORMAL
            else -> "cursive" to Typeface.NORMAL
        }
        return Typeface.create(family, style)
    }
}
