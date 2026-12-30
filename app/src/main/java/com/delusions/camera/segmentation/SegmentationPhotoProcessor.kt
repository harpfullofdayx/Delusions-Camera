package com.delusions.camera.segmentation

import android.graphics.Bitmap
import com.google.android.gms.tasks.Tasks
import com.google.mlkit.vision.common.InputImage
import com.google.mlkit.vision.segmentation.Segmentation
import com.google.mlkit.vision.segmentation.selfie.SelfieSegmenterOptions
import java.nio.ByteOrder
import kotlin.math.min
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
        val width = processed.width
        val originalRow = IntArray(width)
        val processedRow = IntArray(width)
        for (y in 0 until processed.height) {
            original.getPixels(originalRow, 0, width, 0, y, width, 1)
            processed.getPixels(processedRow, 0, width, 0, y, width, 1)
            val maskY = min(mask.height - 1, (y.toLong() * mask.height / processed.height).toInt())
            val maskRow = maskY * mask.width
            for (x in 0 until width) {
                val maskX = min(mask.width - 1, (x.toLong() * mask.width / width).toInt())
                val confidence = (mask.confidence[maskRow + maskX].toInt() and 0xff) / 255f
                val selected = if (target == SegmentationTarget.PERSON) confidence else 1f - confidence
                val amount = smoothstep(0.18f, 0.82f, selected)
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

    private fun smoothstep(edge0: Float, edge1: Float, value: Float): Float {
        val t = ((value - edge0) / (edge1 - edge0)).coerceIn(0f, 1f)
        return t * t * (3f - 2f * t)
    }
}
