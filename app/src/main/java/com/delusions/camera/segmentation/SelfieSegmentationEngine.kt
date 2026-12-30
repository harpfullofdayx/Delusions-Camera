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
import android.graphics.RectF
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
class SelfieSegmentationEngine(
    private val onMask: (Bitmap, Long) -> Unit,
    private val onError: (String) -> Unit
) : AutoCloseable {
    private val enabled = AtomicBoolean(false)
    private val transformFactory = ImageProxyTransformFactory().apply {
        // ML Kit raw-size masks cover the complete ImageProxy buffer, not only cropRect.
        // Applying a cropRect-based transform shifts/scales the mask away from the preview.
        setUsingCropRect(false)
        setUsingRotationDegrees(true)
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
                            val bitmap = createPreviewMask(mask, imageProxy, previewView)
                            if (bitmap != null) onMask(bitmap, SystemClock.elapsedRealtime() - startedAt)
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
    ): Bitmap? {
        val target = previewView.outputTransform ?: return null
        val viewWidth = previewView.width
        val viewHeight = previewView.height
        if (viewWidth <= 0 || viewHeight <= 0) return null

        val maskWidth = mask.width
        val maskHeight = mask.height
        if (maskWidth <= 0 || maskHeight <= 0) return null

        val buffer = mask.buffer.duplicate().order(ByteOrder.nativeOrder())
        buffer.rewind()
        val pixels = IntArray(maskWidth * maskHeight)
        for (index in pixels.indices) {
            val personConfidence = buffer.getFloat().coerceIn(0f, 1f)
            // Raw confidence in alpha is shared by the diagnostic overlay and GPU compositor.
            val alpha = (personConfidence * 255f).toInt().coerceIn(0, 255)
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

        // CameraX's ImageProxyTransformFactory below is configured for ORIGINAL buffer
        // coordinates (setUsingRotationDegrees(true)). Convert the mask from ML Kit's
        // rotated coordinates back to the original ImageProxy buffer before using it.
        val rotatedToRawImage = Matrix().apply {
            setRotate(-rotation.toFloat())
            val rotatedBounds = RectF(
                0f, 0f,
                rotatedWidth.toFloat(),
                rotatedHeight.toFloat()
            )
            mapRect(rotatedBounds)
            postTranslate(-rotatedBounds.left, -rotatedBounds.top)
        }
        val maskToRawImage = Matrix().apply {
            setConcat(rotatedToRawImage, maskToRotatedImage)
        }

        val rawMask = Bitmap.createBitmap(rawWidth, rawHeight, Bitmap.Config.ARGB_8888)
        Canvas(rawMask).drawBitmap(maskBitmap, maskToRawImage, Paint(Paint.FILTER_BITMAP_FLAG))

        val source = transformFactory.getOutputTransform(imageProxy)
        val imageToPreview = Matrix()
        CoordinateTransform(source, target).transform(imageToPreview)
        // The coordinate transform now receives raw ImageProxy coordinates, exactly as configured.
        Canvas(output).drawBitmap(rawMask, imageToPreview, Paint(Paint.FILTER_BITMAP_FLAG))
        rawMask.recycle()
        maskBitmap.recycle()
        return output
    }

    override fun close() {
        enabled.set(false)
        segmenter.close()
    }
}
