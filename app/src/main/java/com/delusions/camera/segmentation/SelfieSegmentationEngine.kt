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
import android.graphics.Path
import android.graphics.Rect
import android.os.SystemClock
import androidx.camera.core.ImageProxy
import androidx.camera.view.PreviewView
import androidx.camera.view.transform.CoordinateTransform
import androidx.camera.view.transform.ImageProxyTransformFactory
import com.google.mlkit.vision.common.InputImage
import com.google.mlkit.vision.facemesh.FaceMesh
import com.google.mlkit.vision.facemesh.FaceMeshDetection
import com.google.mlkit.vision.facemesh.FaceMeshDetector
import com.google.mlkit.vision.segmentation.Segmentation
import com.google.mlkit.vision.segmentation.SegmentationMask
import com.google.mlkit.vision.segmentation.selfie.SelfieSegmenterOptions
import java.nio.ByteOrder
import java.util.concurrent.Executor
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicLong

/**
 * CameraX stream processor based on Google's SegmenterProcessor / SegmentationGraphic.
 * The caller owns ImageProxy lifetime; every frame is closed after ML Kit completes.
 */
data class PreviewMaskFrame(
    /** Mask rasterized in PreviewView coordinates for the live overlay. */
    val bitmap: Bitmap,
    /** The same mask rasterized directly in raw ImageAnalysis buffer coordinates for video. */
    val analysisBitmap: Bitmap,
    /** Maps camera sensor coordinates into the ImageAnalysis buffer. */
    val sensorToAnalysis: Matrix
)

/** Compact, immutable Face Mesh snapshot in the rotated InputImage coordinate space. */
data class FaceMeshFace(
    val bounds: Rect,
    /** XYZ triples indexed by the original ML Kit point index. */
    val points: FloatArray,
    /** Triangle vertex indices, three integers per triangle. */
    val triangleIndices: IntArray,
    /** Named ML Kit contours: face, eyes, brows, lips and nose bridge. */
    val contours: Map<String, FloatArray>
)

/** Model-independent face payload shared by preview, diagnostics and effect adapters. */
data class FaceData(
    val faces: List<FaceMeshFace>,
    val imageWidth: Int,
    val imageHeight: Int,
    val rotationDegrees: Int,
    val inferenceMs: Long,
    val timestampMs: Long,
    /** Optional transparent wireframe raster in PreviewView coordinates. */
    val overlayBitmap: Bitmap? = null
)

typealias FaceMeshFrame = FaceData

enum class FaceRegion(val key: String) {
    FACE("face"),
    LEFT_EYE("leftEye"),
    RIGHT_EYE("rightEye"),
    LEFT_BROW_TOP("leftBrowTop"),
    LEFT_BROW_BOTTOM("leftBrowBottom"),
    RIGHT_BROW_TOP("rightBrowTop"),
    RIGHT_BROW_BOTTOM("rightBrowBottom"),
    UPPER_LIP_TOP("upperLipTop"),
    UPPER_LIP_BOTTOM("upperLipBottom"),
    LOWER_LIP_TOP("lowerLipTop"),
    LOWER_LIP_BOTTOM("lowerLipBottom"),
    NOSE_BRIDGE("noseBridge")
}

data class FacePoint3D(val x: Float, val y: Float, val z: Float)

fun FaceMeshFace.point(index: Int): FacePoint3D? {
    val offset = index * 3
    if (offset < 0 || offset + 2 >= points.size) return null
    return FacePoint3D(points[offset], points[offset + 1], points[offset + 2])
}

fun FaceMeshFace.contour(region: FaceRegion): List<FacePoint3D> {
    val values = contours[region.key] ?: return emptyList()
    return values.indices.step(3).mapNotNull { offset ->
        if (offset + 2 < values.size) FacePoint3D(values[offset], values[offset + 1], values[offset + 2]) else null
    }
}

fun FaceMeshFace.normalizedPoint(index: Int, imageWidth: Int, imageHeight: Int): FacePoint3D? {
    if (imageWidth <= 0 || imageHeight <= 0) return null
    val value = point(index) ?: return null
    return FacePoint3D(value.x / imageWidth, value.y / imageHeight, value.z / imageWidth)
}

fun FaceData.primaryFace(): FaceMeshFace? = faces.maxByOrNull { it.bounds.width() * it.bounds.height() }

fun FaceData.isFresh(nowMs: Long = SystemClock.elapsedRealtime(), maxAgeMs: Long = 250L): Boolean =
    nowMs >= timestampMs && nowMs - timestampMs <= maxAgeMs

private object SegmentationResultExecutor {
    // ML Kit Task listeners default to the Android main thread. Mask rasterization is
    // deliberately kept off the UI thread; this executor is shared for the app lifetime.
    val executor: Executor = Executors.newSingleThreadExecutor { runnable ->
        Thread(runnable, "DELUSIONS_MLKitResults").apply { isDaemon = true }
    }
}

class SelfieSegmentationEngine(
    private val onMask: (PreviewMaskFrame, Long, Long) -> Unit,
    private val onError: (String) -> Unit,
    private val onFaceMesh: (FaceMeshFrame) -> Unit = {},
    private val onFaceMeshError: (String) -> Unit = {}
) : AutoCloseable {
    private val enabled = AtomicBoolean(false)
    private val faceMeshEnabled = AtomicBoolean(false)
    private val lastFaceMeshAt = AtomicLong(0L)
    private val transformFactory = ImageProxyTransformFactory().apply {
        // ML Kit returns segmentation coordinates in the rotated input-image space.
        // CameraX's transform must use the matching rotation when mapping those coordinates
        // into PreviewView. The separate rotatedToAnalysis matrix below is only used to
        // rasterize a second mask in the raw ImageAnalysis buffer for the video compositor.
        setUsingCropRect(false)
        setUsingRotationDegrees(true)
    }
    private val segmenter = Segmentation.getClient(
        SelfieSegmenterOptions.Builder()
            .setDetectorMode(SelfieSegmenterOptions.STREAM_MODE)
            .enableRawSizeMask()
            .build()
    )
    // Face Mesh is disabled while its ML Kit binary dependency conflicts with
    // the newer ML Kit Common required by Selfie Segmentation. Keep lazy as a
    // safety barrier so it cannot crash app startup if re-enabled accidentally.
    private val faceMeshDetectorDelegate = lazy(LazyThreadSafetyMode.SYNCHRONIZED) {
        FaceMeshDetection.getClient()
    }
    private val faceMeshDetector: FaceMeshDetector by faceMeshDetectorDelegate

    fun setEnabled(value: Boolean) {
        enabled.set(value)
    }

    /** Face Mesh is throttled independently so it never queues stale frames behind segmentation. */
    fun setFaceMeshEnabled(value: Boolean) {
        faceMeshEnabled.set(value)
        if (!value) lastFaceMeshAt.set(0L)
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
            val rotation = imageProxy.imageInfo.rotationDegrees
            val input = InputImage.fromMediaImage(mediaImage, rotation)
            val now = SystemClock.elapsedRealtime()
            val previousFaceMeshAt = lastFaceMeshAt.get()
            val runFaceMesh = faceMeshEnabled.get() &&
                now - previousFaceMeshAt >= FACE_MESH_INTERVAL_MS &&
                lastFaceMeshAt.compareAndSet(previousFaceMeshAt, now)

            // Both detectors share the same CameraX frame. Keep ImageProxy alive until
            // every detector that received this InputImage has completed.
            val pendingDetectors = AtomicInteger(if (runFaceMesh) 2 else 1)
            val finishDetector: () -> Unit = {
                if (pendingDetectors.decrementAndGet() == 0) imageProxy.close()
            }

            try {
                segmenter.process(input)
                    .addOnSuccessListener(SegmentationResultExecutor.executor) { mask ->
                        try {
                            if (enabled.get()) {
                                val inferenceMs = SystemClock.elapsedRealtime() - startedAt
                                val frame = createPreviewMask(mask, imageProxy, previewView)
                                if (frame != null) {
                                    val totalMs = SystemClock.elapsedRealtime() - startedAt
                                    onMask(frame, inferenceMs, totalMs)
                                }
                            }
                        } catch (error: Exception) {
                            onError(error.message ?: "Could not render segmentation mask")
                        }
                    }
                    .addOnFailureListener(SegmentationResultExecutor.executor) { error ->
                        onError(error.message ?: "ML Kit segmentation failed")
                    }
                    .addOnCompleteListener(SegmentationResultExecutor.executor) {
                        finishDetector()
                    }
            } catch (error: Exception) {
                onError(error.message ?: "ML Kit segmentation failed")
                finishDetector()
            }

            if (runFaceMesh) {
                try {
                    faceMeshDetector.process(input)
                        .addOnSuccessListener(SegmentationResultExecutor.executor) { meshes ->
                            try {
                                if (enabled.get() && faceMeshEnabled.get()) {
                                    val quarterTurn = rotation == 90 || rotation == 270
                                    val frameWidth = if (quarterTurn) imageProxy.height else imageProxy.width
                                    val frameHeight = if (quarterTurn) imageProxy.width else imageProxy.height
                                    val faces = meshes.map { mesh ->
                                        val points = FloatArray(mesh.allPoints.size * 3)
                                        mesh.allPoints.forEach { point ->
                                            val offset = point.index * 3
                                            val position = point.position
                                            if (offset >= 0 && offset + 2 < points.size) {
                                                points[offset] = position.x
                                                points[offset + 1] = position.y
                                                points[offset + 2] = position.z
                                            }
                                        }
                                        val triangles = IntArray(mesh.allTriangles.size * 3)
                                        var triangleOffset = 0
                                        mesh.allTriangles.forEach { triangle ->
                                            triangle.allPoints.forEach { point ->
                                                if (triangleOffset < triangles.size) {
                                                    triangles[triangleOffset++] = point.index
                                                }
                                            }
                                        }
                                        fun contour(type: Int): FloatArray {
                                            val contourPoints = mesh.getPoints(type)
                                            val values = FloatArray(contourPoints.size * 3)
                                            contourPoints.forEachIndexed { index, point ->
                                                val position = point.position
                                                val offset = index * 3
                                                values[offset] = position.x
                                                values[offset + 1] = position.y
                                                values[offset + 2] = position.z
                                            }
                                            return values
                                        }
                                        val contours = mapOf(
                                            "face" to contour(FaceMesh.FACE_OVAL),
                                            "leftEye" to contour(FaceMesh.LEFT_EYE),
                                            "rightEye" to contour(FaceMesh.RIGHT_EYE),
                                            "leftBrowTop" to contour(FaceMesh.LEFT_EYEBROW_TOP),
                                            "leftBrowBottom" to contour(FaceMesh.LEFT_EYEBROW_BOTTOM),
                                            "rightBrowTop" to contour(FaceMesh.RIGHT_EYEBROW_TOP),
                                            "rightBrowBottom" to contour(FaceMesh.RIGHT_EYEBROW_BOTTOM),
                                            "upperLipTop" to contour(FaceMesh.UPPER_LIP_TOP),
                                            "upperLipBottom" to contour(FaceMesh.UPPER_LIP_BOTTOM),
                                            "lowerLipTop" to contour(FaceMesh.LOWER_LIP_TOP),
                                            "lowerLipBottom" to contour(FaceMesh.LOWER_LIP_BOTTOM),
                                            "noseBridge" to contour(FaceMesh.NOSE_BRIDGE)
                                        )
                                        FaceMeshFace(Rect(mesh.boundingBox), points, triangles, contours)
                                    }
                                    val overlay = createFaceMeshOverlay(meshes, imageProxy, previewView)
                                    onFaceMesh(
                                        FaceData(
                                            faces = faces,
                                            imageWidth = frameWidth,
                                            imageHeight = frameHeight,
                                            rotationDegrees = rotation,
                                            inferenceMs = SystemClock.elapsedRealtime() - startedAt,
                                            timestampMs = SystemClock.elapsedRealtime(),
                                            overlayBitmap = overlay
                                        )
                                    )
                                }
                            } catch (error: Exception) {
                                onFaceMeshError(error.message ?: "Could not read Face Mesh result")
                            }
                        }
                        .addOnFailureListener(SegmentationResultExecutor.executor) { error ->
                            onFaceMeshError(error.message ?: "ML Kit Face Mesh failed")
                        }
                        .addOnCompleteListener(SegmentationResultExecutor.executor) {
                            finishDetector()
                        }
                } catch (error: Exception) {
                    onFaceMeshError(error.message ?: "ML Kit Face Mesh failed")
                    finishDetector()
                }
            }
        } catch (error: Exception) {
            imageProxy.close()
            onError(error.message ?: error.javaClass.simpleName)
        }
    }

    private fun createFaceMeshOverlay(
        meshes: List<FaceMesh>,
        imageProxy: ImageProxy,
        previewView: PreviewView
    ): Bitmap? {
        val width = previewView.width
        val height = previewView.height
        if (width <= 0 || height <= 0 || meshes.isEmpty()) return null
        val bitmap = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bitmap)
        val transform = previewView.outputTransform?.let { target ->
            Matrix().also { CoordinateTransform(transformFactory.getOutputTransform(imageProxy), target).transform(it) }
        } ?: run {
            val rotation = imageProxy.imageInfo.rotationDegrees
            val rawWidth = imageProxy.width
            val rawHeight = imageProxy.height
            val sourceWidth = if (rotation == 90 || rotation == 270) rawHeight else rawWidth
            val sourceHeight = if (rotation == 90 || rotation == 270) rawWidth else rawHeight
            val scale = maxOf(width.toFloat() / sourceWidth, height.toFloat() / sourceHeight)
            Matrix().apply {
                setScale(scale, scale)
                postTranslate((width - sourceWidth * scale) * 0.5f, (height - sourceHeight * scale) * 0.5f)
            }
        }
        val meshPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.argb(190, 90, 235, 220)
            style = Paint.Style.STROKE
            strokeWidth = 1.15f
        }
        val contourPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.argb(235, 255, 255, 255)
            style = Paint.Style.STROKE
            strokeWidth = 2.2f
        }
        canvas.save()
        canvas.concat(transform)
        meshes.forEach { mesh ->
            mesh.allTriangles.forEach { triangle ->
                val points = triangle.allPoints
                if (points.size == 3) {
                    val path = Path().apply {
                        moveTo(points[0].position.x, points[0].position.y)
                        lineTo(points[1].position.x, points[1].position.y)
                        lineTo(points[2].position.x, points[2].position.y)
                        close()
                    }
                    canvas.drawPath(path, meshPaint)
                }
            }
            val contourTypes = intArrayOf(
                FaceMesh.FACE_OVAL, FaceMesh.LEFT_EYE, FaceMesh.RIGHT_EYE,
                FaceMesh.LEFT_EYEBROW_TOP, FaceMesh.LEFT_EYEBROW_BOTTOM,
                FaceMesh.RIGHT_EYEBROW_TOP, FaceMesh.RIGHT_EYEBROW_BOTTOM,
                FaceMesh.UPPER_LIP_TOP, FaceMesh.UPPER_LIP_BOTTOM,
                FaceMesh.LOWER_LIP_TOP, FaceMesh.LOWER_LIP_BOTTOM, FaceMesh.NOSE_BRIDGE
            )
            contourTypes.forEach { type ->
                val points = mesh.getPoints(type)
                if (points.size >= 2) {
                    val path = Path().apply {
                        moveTo(points.first().position.x, points.first().position.y)
                        points.drop(1).forEach { lineTo(it.position.x, it.position.y) }
                        close()
                    }
                    canvas.drawPath(path, contourPaint)
                }
            }
        }
        canvas.restore()
        return bitmap
    }

    private fun createPreviewMask(
        mask: SegmentationMask,
        imageProxy: ImageProxy,
        previewView: PreviewView
    ): PreviewMaskFrame? {
        // outputTransform can be temporarily null while PreviewView is rebinding
        // (lens/resolution changes). Do not drop every ML Kit result during that window.
        val target = previewView.outputTransform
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

        // ML Kit's mask is already rotated. CameraX's source transform uses the same
        // rotation so this matrix maps the mask into PreviewView coordinates.
        if (target != null) {
            val source = transformFactory.getOutputTransform(imageProxy)
            val imageToPreview = Matrix()
            CoordinateTransform(source, target).transform(imageToPreview)
            val maskToPreview = Matrix().apply {
                setConcat(imageToPreview, maskToRotatedImage)
            }
            Canvas(output).drawBitmap(maskBitmap, maskToPreview, Paint(Paint.FILTER_BITMAP_FLAG))
        } else {
            // Temporary fallback only: keep the live mask visible until CameraX publishes
            // a valid output transform again. PreviewView uses FILL_CENTER, so mirror that
            // crop instead of stretching the mask to the viewfinder bounds.
            val scale = maxOf(
                viewWidth.toFloat() / rotatedWidth.toFloat(),
                viewHeight.toFloat() / rotatedHeight.toFloat()
            )
            val dx = (viewWidth - rotatedWidth * scale) * 0.5f
            val dy = (viewHeight - rotatedHeight * scale) * 0.5f
            val viewTransform = Matrix().apply {
                setScale(scale, scale)
                postTranslate(dx, dy)
            }
            val fallback = Matrix().apply {
                setConcat(viewTransform, maskToRotatedImage)
            }
            Canvas(output).drawBitmap(maskBitmap, fallback, Paint(Paint.FILTER_BITMAP_FLAG))
        }

        // Video must not reuse the PreviewView-sized raster: the preview can be portrait
        // while VideoCapture is landscape. Build a second mask in raw ImageAnalysis buffer
        // coordinates, then let CameraX sensor transforms map it into the video output.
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
        val maskToAnalysis = Matrix().apply {
            setConcat(rotatedToAnalysis, maskToRotatedImage)
        }
        // Keep the video mask at ML Kit's native resolution. Expanding it to the full
        // ImageAnalysis frame creates a multi-megapixel ARGB bitmap for every inference
        // result, even though the compositor samples it as a shader texture.
        // Convert the sensor transform into mask coordinates instead of rasterizing a
        // full-resolution analysis bitmap.
        val analysisToMask = Matrix()
        if (!maskToAnalysis.invert(analysisToMask)) {
            maskBitmap.recycle()
            output.recycle()
            return null
        }
        val sensorToAnalysis = imageProxy.imageInfo.sensorToBufferTransformMatrix
        val sensorToMask = Matrix().apply {
            setConcat(analysisToMask, sensorToAnalysis)
        }
        return PreviewMaskFrame(output, maskBitmap, sensorToMask)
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
        faceMeshEnabled.set(false)
        segmenter.close()
        if (faceMeshDetectorDelegate.isInitialized()) faceMeshDetector.close()
    }

    private companion object {
        const val FACE_MESH_INTERVAL_MS = 100L // 10 FPS maximum; segmentation remains full-rate.
    }
}
