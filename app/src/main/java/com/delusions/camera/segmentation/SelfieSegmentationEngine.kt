/*
 * Adapted from Google's ML Kit Vision Quickstart.
 * Copyright 2020 Google LLC. Licensed under the Apache License, Version 2.0.
 * https://www.apache.org/licenses/LICENSE-2.0
 */
package com.delusions.camera.segmentation

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Matrix
import android.graphics.Paint
import android.os.SystemClock
import androidx.camera.core.ImageProxy
import androidx.camera.view.PreviewView
import androidx.camera.view.transform.CoordinateTransform
import androidx.camera.view.transform.ImageProxyTransformFactory
import com.google.mlkit.vision.common.InputImage
import com.google.mlkit.vision.segmentation.Segmentation
import com.google.mlkit.vision.segmentation.SegmentationMask
import com.google.mlkit.vision.segmentation.selfie.SelfieSegmenterOptions
import java.nio.ByteOrder
import java.util.concurrent.atomic.AtomicBoolean

/**
 * CameraX stream processor based on Google's SegmenterProcessor / SegmentationGraphic.
 * The caller owns ImageProxy lifetime; every frame is closed after ML Kit completes.
 */
data class PreviewMaskFrame(
    val bitmap: Bitmap,
    /** Maps PreviewView pixels back into the ImageAnalysis buffer coordinate space. */
    val previewToAnalysis: Matrix,
    /** Maps camera sensor coordinates into the ImageAnalysis buffer. */
    val sensorToAnalysis: Matrix
)

class SelfieSegmentationEngine(
    private val onMask: (PreviewMaskFrame, Long) -> Unit,
    private val onError: (String) -> Unit
) : AutoCloseable {
    private val enabled = AtomicBoolean(false)
    private val transformFactory = ImageProxyTransformFactory().apply {
        // ML Kit receives rotationDegrees in InputImage.fromMediaImage(), so its mask is
        // already expressed in the rotated input-image coordinate space.
        // CameraX requires rotation=false when the coordinates are already rotated;
        // enabling it here applies the same rotation a second time.
        // Keep the full buffer because ML Kit processes the media.Image, not cropRect.
        setUsingCropRect(false)
        setUsingRotationDegrees(false)
    }
    private val segmenter = Segmentation.getClient(
        SelfieSegmenterOptions.Builder()
            .setDetectorMode(SelfieSegmenterOptions.STREAM_MODE)
            .enableRawSizeMask()
            .build()
    )

    fun setEnabled(value: Boolean) {
        enabled.set(value)
    }

    fun analyze(imageProxy: ImageProxy, previewView: PreviewView) {
        if (!enabled.get()) {
            imageProxy.close()
            return
        }
        val mediaImage = imageProxy.image
        if (mediaImage == null) {
            imageProxy.close()
            return
        }

        val startedAt = SystemClock.elapsedRealtime()
        try {
            val input = InputImage.fromMediaImage(mediaImage, imageProxy.imageInfo.rotationDegrees)
            segmenter.process(input)
                .addOnSuccessListener { mask ->
                    try {
                        if (enabled.get()) {
                            val frame = createPreviewMask(mask, imageProxy, previewView)
                            if (frame != null) onMask(frame, SystemClock.elapsedRealtime() - startedAt)
                        }
                    } catch (error: Exception) {
                        onError(error.message ?: "Could not render segmentation mask")
                    }
                }
                .addOnFailureListener { error ->
                    onError(error.message ?: "ML Kit segmentation failed")
                }
                .addOnCompleteListener {
                    imageProxy.close()
                }
        } catch (error: Exception) {
            imageProxy.close()
            onError(error.message ?: error.javaClass.simpleName)
        }
    }

    private fun createPreviewMask(
        mask: SegmentationMask,
        imageProxy: ImageProxy,
        previewView: PreviewView
    ): PreviewMaskFrame? {
        val target = previewView.outputTransform ?: return null
        val viewWidth = previewView.width
        val viewHeight = previewView.height
        if (viewWidth <= 0 || viewHeight <= 0) return null

        val maskWidth = mask.width
        val maskHeight = mask.height
        if (maskWidth <= 0 || maskHeight <= 0) return null

        val buffer = mask.buffer.duplicate().order(ByteOrder.nativeOrder())
        buffer.rewind()
        val confidence = FloatArray(maskWidth * maskHeight) {
            buffer.getFloat().coerceIn(0f, 1f)
        }
        // Match the still-photo segmentation path: soften ML Kit confidence with the same
        // separable [1 2 1] / 4 kernel before scaling it into display coordinates.
        val softened = softenMask(maskWidth, maskHeight, confidence)
        val pixels = IntArray(maskWidth * maskHeight)
        for (index in pixels.indices) {
            // Raw confidence in alpha is shared by the diagnostic overlay and GPU compositor.
            val alpha = (softened[index] * 255f).toInt().coerceIn(0, 255)
            pixels[index] = Color.argb(alpha, 255, 255, 255)
        }
        val maskBitmap = Bitmap.createBitmap(pixels, maskWidth, maskHeight, Bitmap.Config.ARGB_8888)
        val output = Bitmap.createBitmap(viewWidth, viewHeight, Bitmap.Config.ARGB_8888)
        // InputImage.fromMediaImage(mediaImage, rotationDegrees) tells ML Kit to process
        // the frame in display orientation. Its mask therefore belongs to the ROTATED image
        // coordinate space, even when enableRawSizeMask() returns a small 256x256 mask.
        // Never infer orientation by comparing mask dimensions with ImageProxy dimensions:
        // raw-size mask dimensions describe the model output, not the camera frame.
        val rawWidth = imageProxy.width
        val rawHeight = imageProxy.height
        val rotation = ((imageProxy.imageInfo.rotationDegrees % 360) + 360) % 360
        val isQuarterTurn = rotation == 90 || rotation == 270
        val rotatedWidth = if (isQuarterTurn) rawHeight else rawWidth
        val rotatedHeight = if (isQuarterTurn) rawWidth else rawHeight

        // Expand the low-resolution ML Kit mask into the full rotated input-image space.
        val maskToRotatedImage = Matrix().apply {
            setScale(
                rotatedWidth.toFloat() / maskWidth,
                rotatedHeight.toFloat() / maskHeight
            )
        }

        // ML Kit's mask is already in the rotated InputImage coordinate space.
        // ImageProxyTransformFactory is also configured with rotation degrees enabled,
        // so CoordinateTransform expects that same rotated coordinate space. Applying an
        // extra inverse rotation here rotates the mask twice and displaces it in preview.
        val source = transformFactory.getOutputTransform(imageProxy)
        val imageToPreview = Matrix()
        CoordinateTransform(source, target).transform(imageToPreview)
        val maskToPreview = Matrix().apply {
            setConcat(imageToPreview, maskToRotatedImage)
        }
        Canvas(output).drawBitmap(maskBitmap, maskToPreview, Paint(Paint.FILTER_BITMAP_FLAG))

        // CoordinateTransform above uses the rotated ImageProxy coordinate space because
        // transformFactory.setUsingRotationDegrees(true). CameraX sensor-to-buffer matrices,
        // however, use the actual ImageAnalysis buffer coordinates. Convert PreviewView back
        // through the inverse rotation so both matrices describe the same coordinate system.
        val previewToRotated = Matrix()
        if (!imageToPreview.invert(previewToRotated)) {
            maskBitmap.recycle()
            output.recycle()
            return null
        }
        val rotatedToAnalysis = Matrix().apply {
            val values = when (rotation) {
                90 -> floatArrayOf(
                    0f, 1f, 0f,
                    -1f, 0f, rawHeight.toFloat(),
                    0f, 0f, 1f
                )
                180 -> floatArrayOf(
                    -1f, 0f, rawWidth.toFloat(),
                    0f, -1f, rawHeight.toFloat(),
                    0f, 0f, 1f
                )
                270 -> floatArrayOf(
                    0f, -1f, rawWidth.toFloat(),
                    1f, 0f, 0f,
                    0f, 0f, 1f
                )
                else -> floatArrayOf(
                    1f, 0f, 0f,
                    0f, 1f, 0f,
                    0f, 0f, 1f
                )
            }
            setValues(values)
        }
        val previewToAnalysis = Matrix().apply {
            setConcat(rotatedToAnalysis, previewToRotated)
        }
        val sensorToAnalysis = imageProxy.imageInfo.sensorToBufferTransformMatrix

        maskBitmap.recycle()
        return PreviewMaskFrame(output, previewToAnalysis, sensorToAnalysis)
    }

    private fun softenMask(width: Int, height: Int, source: FloatArray): FloatArray {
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

    override fun close() {
        enabled.set(false)
        segmenter.close()
    }
}
