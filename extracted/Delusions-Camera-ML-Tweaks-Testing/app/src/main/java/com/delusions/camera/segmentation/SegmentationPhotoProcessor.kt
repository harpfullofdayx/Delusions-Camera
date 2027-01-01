package com.delusions.camera.segmentation

import android.graphics.Bitmap
import com.google.android.gms.tasks.Tasks
import com.google.mlkit.vision.common.InputImage
import com.google.mlkit.vision.segmentation.Segmentation
import com.google.mlkit.vision.segmentation.selfie.SelfieSegmenterOptions
import java.nio.ByteOrder
import kotlin.math.floor
import kotlin.math.roundToInt

data class SegmentationMaskData(val width: Int, val height: Int, val confidence: ByteArray) {
    init { require(width > 0 && height > 0); require(confidence.size == width * height) }
}

/** Runs ML Kit on the final still image and composites any LOOK through one shared region mask. */
object SegmentationPhotoProcessor {
    fun createMask(bitmap: Bitmap): SegmentationMaskData {
        val segmenter = Segmentation.getClient(
            SelfieSegmenterOptions.Builder()
                .setDetectorMode(SelfieSegmenterOptions.SINGLE_IMAGE_MODE)
                .enableRawSizeMask()
                .build()
        )
        return try {
            val result = Tasks.await(segmenter.process(InputImage.fromBitmap(bitmap, 0)))
            val width = result.width
            val height = result.height
            require(width > 0 && height > 0) { "ML Kit returned an empty segmentation mask" }
            val buffer = result.buffer.duplicate().order(ByteOrder.nativeOrder()).apply { rewind() }
            val confidence = ByteArray(width * height)
            for (index in confidence.indices) confidence[index] = (buffer.getFloat().coerceIn(0f, 1f) * 255f).roundToInt().toByte()
            SegmentationMaskData(width, height, confidence)
        } finally { segmenter.close() }
    }

    fun composite(original: Bitmap, processed: Bitmap, mask: SegmentationMaskData, target: SegmentationTarget) {
        require(target != SegmentationTarget.NONE)
        require(original.width == processed.width && original.height == processed.height) { "Image dimensions differ" }

        // ML Kit confidence can contain abrupt pixel-to-pixel changes at the silhouette.
        // A tiny separable Gaussian smooths those changes without broadly bleeding the mask.
        val softMask = softenMask(mask)
        val width = processed.width
        val height = processed.height
        val originalRow = IntArray(width)
        val processedRow = IntArray(width)

        for (y in 0 until height) {
            original.getPixels(originalRow, 0, width, 0, y, width, 1)
            processed.getPixels(processedRow, 0, width, 0, y, width, 1)
            val maskY = ((y + 0.5f) * mask.height / height - 0.5f).coerceIn(0f, (mask.height - 1).toFloat())
            val y0 = floor(maskY).toInt()
            val y1 = (y0 + 1).coerceAtMost(mask.height - 1)
            val fy = maskY - y0

            for (x in 0 until width) {
                val maskX = ((x + 0.5f) * mask.width / width - 0.5f).coerceIn(0f, (mask.width - 1).toFloat())
                val x0 = floor(maskX).toInt()
                val x1 = (x0 + 1).coerceAtMost(mask.width - 1)
                val fx = maskX - x0

                val top = softMask[y0 * mask.width + x0] * (1f - fx) +
                    softMask[y0 * mask.width + x1] * fx
                val bottom = softMask[y1 * mask.width + x0] * (1f - fx) +
                    softMask[y1 * mask.width + x1] * fx
                val confidence = top * (1f - fy) + bottom * fy
                val selected = if (target == SegmentationTarget.PERSON) confidence else 1f - confidence
                val amount = smoothstep(0.04f, 0.96f, selected)

                if (amount <= 0f) processedRow[x] = originalRow[x]
                else if (amount < 1f) {
                    val a = originalRow[x]; val b = processedRow[x]; val inv = 1f - amount
                    val alpha = (((a ushr 24) and 255) * inv + ((b ushr 24) and 255) * amount).roundToInt()
                    val red = (((a ushr 16) and 255) * inv + ((b ushr 16) and 255) * amount).roundToInt()
                    val green = (((a ushr 8) and 255) * inv + ((b ushr 8) and 255) * amount).roundToInt()
                    val blue = ((a and 255) * inv + (b and 255) * amount).roundToInt()
                    processedRow[x] = (alpha shl 24) or (red shl 16) or (green shl 8) or blue
                }
            }
            processed.setPixels(processedRow, 0, width, 0, y, width, 1)
        }
    }

    private fun softenMask(mask: SegmentationMaskData): FloatArray {
        val width = mask.width
        val height = mask.height
        val source = FloatArray(mask.confidence.size) { (mask.confidence[it].toInt() and 0xff) / 255f }
        val horizontal = FloatArray(source.size)
        val result = FloatArray(source.size)

        for (y in 0 until height) {
            val row = y * width
            for (x in 0 until width) {
                val left = source[row + (x - 1).coerceAtLeast(0)]
                val center = source[row + x]
                val right = source[row + (x + 1).coerceAtMost(width - 1)]
                horizontal[row + x] = (left + 2f * center + right) * 0.25f
            }
        }
        for (y in 0 until height) {
            val above = (y - 1).coerceAtLeast(0) * width
            val row = y * width
            val below = (y + 1).coerceAtMost(height - 1) * width
            for (x in 0 until width) {
                result[row + x] = (horizontal[above + x] + 2f * horizontal[row + x] + horizontal[below + x]) * 0.25f
            }
        }
        return result
    }

    private fun smoothstep(edge0: Float, edge1: Float, value: Float): Float {
        val t = ((value - edge0) / (edge1 - edge0)).coerceIn(0f, 1f)
        return t * t * (3f - 2f * t)
    }
}
