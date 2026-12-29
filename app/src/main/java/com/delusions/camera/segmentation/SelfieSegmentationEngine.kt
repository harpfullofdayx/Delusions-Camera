package com.delusions.camera.segmentation

import android.graphics.Bitmap
import android.os.SystemClock
import com.google.mlkit.vision.common.InputImage
import com.google.mlkit.vision.segmentation.Segmentation
import com.google.mlkit.vision.segmentation.SegmentationMask
import com.google.mlkit.vision.segmentation.selfie.SelfieSegmenterOptions
import java.nio.ByteOrder

/**
 * Camera-preview proof of concept. Processes one explicitly requested frame;
 * it does not add an ImageAnalysis stream or change the capture pipeline.
 */
class SelfieSegmentationEngine : AutoCloseable {
    data class Result(
        val confidence: FloatArray,
        val width: Int,
        val height: Int,
        val processingTimeMs: Long
    )

    private val segmenter = Segmentation.getClient(
        SelfieSegmenterOptions.Builder()
            .setDetectorMode(SelfieSegmenterOptions.SINGLE_IMAGE_MODE)
            .enableRawSizeMask()
            .build()
    )

    fun process(
        bitmap: Bitmap,
        onSuccess: (Result) -> Unit,
        onFailure: (String) -> Unit
    ) {
        val startedAt = SystemClock.elapsedRealtime()
        try {
            segmenter.process(InputImage.fromBitmap(bitmap, 0))
                .addOnSuccessListener { mask ->
                    try {
                        onSuccess(readMask(mask, SystemClock.elapsedRealtime() - startedAt))
                    } catch (error: Exception) {
                        onFailure(error.message ?: "Could not read ML Kit mask")
                    } finally {
                        if (!bitmap.isRecycled) bitmap.recycle()
                    }
                }
                .addOnFailureListener { error ->
                    if (!bitmap.isRecycled) bitmap.recycle()
                    onFailure(error.message ?: "ML Kit segmentation failed")
                }
        } catch (error: Exception) {
            if (!bitmap.isRecycled) bitmap.recycle()
            onFailure(error.message ?: error.javaClass.simpleName)
        }
    }

    private fun readMask(mask: SegmentationMask, elapsedMs: Long): Result {
        val width = mask.width
        val height = mask.height
        require(width > 0 && height > 0) { "ML Kit returned an empty mask" }
        val buffer = mask.buffer.duplicate().order(ByteOrder.nativeOrder())
        buffer.rewind()
        val confidence = FloatArray(width * height)
        for (index in confidence.indices) {
            confidence[index] = buffer.getFloat().coerceIn(0f, 1f)
        }
        return Result(confidence, width, height, elapsedMs)
    }

    override fun close() {
        segmenter.close()
    }
}
