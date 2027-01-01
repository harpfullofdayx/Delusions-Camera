package com.delusions.camera.look

import android.graphics.Bitmap

/**
 * Memory-bounded CPU sharpening pass used after the main Look pipeline.
 * Processes overlapping row tiles so the full-resolution frame is never duplicated.
 */
object BitmapSharpen {
    fun apply(b: Bitmap, amount: Float) {
        val w = b.width
        val h = b.height
        if (w < 3 || h < 3) return

        // Process overlapping row tiles. The previous tile's final source row is retained
        // before writing, so sharpening never samples pixels that were already sharpened.
        val blockRows = 32
        val rowsCapacity = minOf(blockRows, h - 2)
        val source = IntArray(w * (rowsCapacity + 2))
        val output = IntArray(w * rowsCapacity)
        val strength = amount.coerceIn(0f, 1f) * 0.8f
        var previousOriginalRow: IntArray? = null
        var top = 1

        while (top < h - 1) {
            val rows = minOf(rowsCapacity, h - 1 - top)
            b.getPixels(source, 0, w, 0, top - 1, w, rows + 2)
            previousOriginalRow?.let { System.arraycopy(it, 0, source, 0, w) }

            for (localY in 0 until rows) {
                val row = (localY + 1) * w
                val outRow = localY * w
                System.arraycopy(source, row, output, outRow, w)
                for (x in 1 until w - 1) {
                    val i = row + x
                    val center = source[i]
                    val left = source[i - 1]
                    val right = source[i + 1]
                    val up = source[i - w]
                    val down = source[i + w]

                    val cr = (center shr 16) and 255
                    val cg = (center shr 8) and 255
                    val cb = center and 255
                    val nr = (((left shr 16) and 255) + ((right shr 16) and 255) +
                        ((up shr 16) and 255) + ((down shr 16) and 255)) / 4f
                    val ng = (((left shr 8) and 255) + ((right shr 8) and 255) +
                        ((up shr 8) and 255) + ((down shr 8) and 255)) / 4f
                    val nb = ((left and 255) + (right and 255) + (up and 255) + (down and 255)) / 4f
                    val red = (cr + (cr - nr) * strength).toInt().coerceIn(0, 255)
                    val green = (cg + (cg - ng) * strength).toInt().coerceIn(0, 255)
                    val blue = (cb + (cb - nb) * strength).toInt().coerceIn(0, 255)
                    output[outRow + x] = (center and -0x1000000) or (red shl 16) or (green shl 8) or blue
                }
            }

            if (top + rows < h - 1) {
                val halo = previousOriginalRow ?: IntArray(w).also { previousOriginalRow = it }
                System.arraycopy(source, rows * w, halo, 0, w)
            }
            b.setPixels(output, 0, w, 0, top, w, rows)
            top += rows
        }
    }
}
