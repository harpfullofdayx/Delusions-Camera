package com.delusions.camera.segmentation

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Color
import android.graphics.Matrix
import android.net.Uri
import android.os.SystemClock
import androidx.exifinterface.media.ExifInterface
import com.google.mlkit.vision.common.InputImage
import com.google.mlkit.vision.segmentation.Segmentation
import com.google.mlkit.vision.segmentation.SelfieSegmenterOptions
import java.util.concurrent.Executors

/**
 * Isolated ML Kit adapter for the first segmentation prototype.
 * It returns the upright input bitmap and the model's confidence map.
 * No camera, Look, or image-rendering pipeline is modified here.
 */
object SelfieSegmentationEngine {
    data class Result(
        val source: Bitmap,
        val confidenceMap: Bitmap,
        val processingTimeMs: Long,
        val inputWidth: Int,
        val inputHeight: Int,
        val maskWidth: Int,
        val maskHeight: Int
    )

    private val worker = Executors.newSingleThreadExecutor()

    fun process(
        context: Context,
        uri: Uri,
        onSuccess: (Result) -> Unit,
        onFailure: (String) -> Unit
    ) {
        val appContext = context.applicationContext
        val mainExecutor = androidx.core.content.ContextCompat.getMainExecutor(appContext)

        worker.execute {
            var decodedSource: Bitmap? = null
            var createdSegmenter: com.google.mlkit.vision.segmentation.Segmenter? = null
            try {
                val source = decodeUprightBitmap(appContext, uri)
                    ?: throw IllegalArgumentException("The selected image could not be decoded")
                decodedSource = source

                val options = SelfieSegmenterOptions.Builder()
                    .setDetectorMode(SelfieSegmenterOptions.SINGLE_IMAGE_MODE)
                    .enableRawSizeMask()
                    .build()
                val activeSegmenter = Segmentation.getClient(options)
                createdSegmenter = activeSegmenter

                val input = InputImage.fromBitmap(source, 0)
                val startedAt = SystemClock.elapsedRealtime()

                activeSegmenter.process(input)
                    .addOnSuccessListener { mask ->
                        try {
                            val confidenceMap = createConfidenceBitmap(mask)
                            val result = Result(
                                source = source,
                                confidenceMap = confidenceMap,
                                processingTimeMs = SystemClock.elapsedRealtime() - startedAt,
                                inputWidth = source.width,
                                inputHeight = source.height,
                                maskWidth = mask.width,
                                maskHeight = mask.height
                            )
                            activeSegmenter.close()
                            createdSegmenter = null
                            decodedSource = null
                            mainExecutor.execute { onSuccess(result) }
                        } catch (error: Exception) {
                            activeSegmenter.close()
                            createdSegmenter = null
                            source.recycle()
                            decodedSource = null
                            mainExecutor.execute {
                                onFailure(error.message ?: "Could not read the segmentation mask")
                            }
                        }
                    }
                    .addOnFailureListener { error ->
                        activeSegmenter.close()
                        createdSegmenter = null
                        source.recycle()
                        decodedSource = null
                        mainExecutor.execute {
                            onFailure(error.message ?: "ML Kit segmentation failed")
                        }
                    }
            } catch (error: Exception) {
                runCatching { createdSegmenter?.close() }
                decodedSource?.recycle()
                mainExecutor.execute {
                    onFailure(error.message ?: error.javaClass.simpleName)
                }
            }
        }
    }

    private fun createConfidenceBitmap(mask: com.google.mlkit.vision.segmentation.SegmentationMask): Bitmap {
        val width = mask.width
        val height = mask.height
        require(width > 0 && height > 0) { "ML Kit returned an empty mask" }

        val buffer = mask.buffer.duplicate()
        buffer.rewind()
        val pixels = IntArray(width * height)
        for (index in pixels.indices) {
            val confidence = buffer.getFloat().coerceIn(0f, 1f)
            val value = (confidence * 255f).toInt().coerceIn(0, 255)
            pixels[index] = Color.rgb(value, value, value)
        }
        return Bitmap.createBitmap(pixels, width, height, Bitmap.Config.ARGB_8888)
    }

    private fun decodeUprightBitmap(context: Context, uri: Uri): Bitmap? {
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        context.contentResolver.openInputStream(uri)?.use {
            BitmapFactory.decodeStream(it, null, bounds)
        }
        if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return null

        var sampleSize = 1
        while (maxOf(bounds.outWidth / sampleSize, bounds.outHeight / sampleSize) > MAX_INPUT_DIMENSION) {
            sampleSize *= 2
        }
        val options = BitmapFactory.Options().apply {
            inSampleSize = sampleSize
            inPreferredConfig = Bitmap.Config.ARGB_8888
        }
        val decoded = context.contentResolver.openInputStream(uri)?.use {
            BitmapFactory.decodeStream(it, null, options)
        } ?: return null

        val orientation = context.contentResolver.openInputStream(uri)?.use {
            ExifInterface(it).getAttributeInt(
                ExifInterface.TAG_ORIENTATION,
                ExifInterface.ORIENTATION_NORMAL
            )
        } ?: ExifInterface.ORIENTATION_NORMAL

        val matrix = Matrix()
        when (orientation) {
            ExifInterface.ORIENTATION_ROTATE_90 -> matrix.setRotate(90f)
            ExifInterface.ORIENTATION_ROTATE_180 -> matrix.setRotate(180f)
            ExifInterface.ORIENTATION_ROTATE_270 -> matrix.setRotate(270f)
            ExifInterface.ORIENTATION_FLIP_HORIZONTAL -> matrix.setScale(-1f, 1f)
            ExifInterface.ORIENTATION_FLIP_VERTICAL -> matrix.setScale(1f, -1f)
            ExifInterface.ORIENTATION_TRANSPOSE -> {
                matrix.setRotate(90f)
                matrix.postScale(-1f, 1f)
            }
            ExifInterface.ORIENTATION_TRANSVERSE -> {
                matrix.setRotate(270f)
                matrix.postScale(-1f, 1f)
            }
        }

        return if (matrix.isIdentity) {
            decoded
        } else {
            Bitmap.createBitmap(decoded, 0, 0, decoded.width, decoded.height, matrix, true).also {
                if (it !== decoded) decoded.recycle()
            }
        }
    }

    private const val MAX_INPUT_DIMENSION = 2048
}
