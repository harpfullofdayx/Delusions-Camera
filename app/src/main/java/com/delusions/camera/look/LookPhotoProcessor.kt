package com.delusions.camera.look

import android.graphics.Bitmap
import android.os.Debug
import android.graphics.BitmapFactory
import android.graphics.Matrix
import androidx.exifinterface.media.ExifInterface
import java.io.File
import java.io.FileOutputStream
import java.util.Locale
import com.delusions.camera.diagnostics.DebugLog
import com.delusions.camera.preview.PreviewShaders
import com.delusions.camera.segmentation.SegmentationTarget
import com.delusions.camera.segmentation.SegmentationPhotoProcessor
import com.delusions.camera.segmentation.SegmentationMaskData

/**
 * Applies a Look to a JPEG file. Orientation is normalized into the pixels before
 * processing, so the output is upright even when EXIF is removed later.
 */
object LookPhotoProcessor {
    private const val MAX_PIXELS = 16_000_000L
    private const val JPEG_QUALITY = 95

    private val DATE_TAGS = arrayOf(
        "DateTime", "DateTimeOriginal", "DateTimeDigitized",
        "SubSecTime", "SubSecTimeOriginal", "SubSecTimeDigitized",
        "OffsetTime", "OffsetTimeOriginal", "OffsetTimeDigitized"
    )
    private val CAMERA_TAGS = arrayOf(
        "Make", "Model", "LensMake", "LensModel", "LensSpecification",
        "ExposureTime", "FNumber", "FocalLength", "Flash", "WhiteBalance",
        "ISOSpeedRatings", "PhotographicSensitivity", "ExposureProgram",
        "ExposureMode", "MeteringMode", "SceneCaptureType", "DigitalZoomRatio"
    )
    private val GPS_TAGS = arrayOf(
        "GPSLatitude", "GPSLatitudeRef", "GPSLongitude", "GPSLongitudeRef",
        "GPSAltitude", "GPSAltitudeRef", "GPSTimeStamp", "GPSDateStamp",
        "GPSSpeed", "GPSSpeedRef", "GPSTrack", "GPSTrackRef",
        "GPSImgDirection", "GPSImgDirectionRef", "GPSProcessingMethod"
    )
    private val ADDITIONAL_TAGS = arrayOf(
        "Artist", "Copyright", "ImageDescription", "UserComment", "Software",
        "DocumentName", "ImageUniqueID", "BodySerialNumber", "CameraOwnerName"
    )

    fun apply(source: File, target: File, look: Look, preserveExif: Boolean = true, jpegQuality: Int = 95, adjustments: ImageAdjustments = ImageAdjustments.DEFAULT, outputFormat: Bitmap.CompressFormat = Bitmap.CompressFormat.JPEG, forceEncode: Boolean = false, metadataOptions: MetadataOptions = MetadataOptions.FULL, referenceWidth: Int = 0, referenceHeight: Int = 0, segmentationTarget: SegmentationTarget = SegmentationTarget.NONE, signatureFrameEnabled: Boolean = false, signatureFrameColor: String = "WHITE", signatureText: String = "Made with Delusions®",
        signatureFont: String = "CURSIVE", onProgress: ((String, Float) -> Unit)? = null): Boolean {
        val totalStarted = System.nanoTime()
        val deepProfiling = DebugLog.isProfilingEnabled(com.delusions.camera.diagnostics.ProfilingCategory.PIPELINE)
        val memoryProfiling = DebugLog.isProfilingEnabled(com.delusions.camera.diagnostics.ProfilingCategory.MEMORY)
        val threadProfiling = DebugLog.isProfilingEnabled(com.delusions.camera.diagnostics.ProfilingCategory.THREADS)
        val effectProfiling = DebugLog.isProfilingEnabled(com.delusions.camera.diagnostics.ProfilingCategory.EFFECT_INTERNALS)
        val deepRuntimeStart = if (memoryProfiling) DebugLog.runtimeSnapshot() else null
        val deepCpuStart = if (threadProfiling) DebugLog.threadCpuTimeNanos() else 0L
        DebugLog.info("PROCESSING", "Started image pipeline · LOOK=${look.name} · FORMAT=${outputFormat.name}")
        if (look == Look.NONE && adjustments.isDefault && !forceEncode && segmentationTarget == SegmentationTarget.NONE) return false
        var decoded: Bitmap? = null
        var segmentationOriginal: Bitmap? = null
        try {
            val boundsStarted = System.nanoTime()
            val boundsCpuStarted = if (threadProfiling) DebugLog.threadCpuTimeNanos() else 0L
            val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            BitmapFactory.decodeFile(source.path, bounds)
            if (threadProfiling) DebugLog.perf("THREADS", "Stage=BOUNDS_SCAN · ThreadCPU=${(DebugLog.threadCpuTimeNanos() - boundsCpuStarted).coerceAtLeast(0L) / 1_000_000}ms")
            if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return false
            onProgress?.invoke("DECODING", 0.08f)
            val inputPixels = bounds.outWidth.toLong() * bounds.outHeight.toLong()
            if (inputPixels > MAX_PIXELS) {
                DebugLog.error("PROCESSING", "Image exceeds safe processing limit · Pixels=$inputPixels · Limit=$MAX_PIXELS")
                return false
            }

            val decodeStarted = System.nanoTime()
            val decodeCpuStarted = if (threadProfiling) DebugLog.threadCpuTimeNanos() else 0L
            val decodeRuntimeStart = if (memoryProfiling) DebugLog.runtimeSnapshot() else null
            val options = BitmapFactory.Options().apply {
                inPreferredConfig = Bitmap.Config.ARGB_8888
                inMutable = true
            }
            val sourceBitmap = BitmapFactory.decodeFile(source.path, options) ?: return false
            decoded = sourceBitmap
            onProgress?.invoke("DECODING", 1f)
            DebugLog.perf("PROCESSING", "Stage=DECODE · elapsed ${(System.nanoTime() - decodeStarted) / 1_000_000}ms · Resolution=${sourceBitmap.width}x${sourceBitmap.height}")
            if (threadProfiling) DebugLog.perf("THREADS", "Stage=DECODE · ThreadCPU=${(DebugLog.threadCpuTimeNanos() - decodeCpuStarted).coerceAtLeast(0L) / 1_000_000}ms")
            if (memoryProfiling) DebugLog.perf("MEMORY", "Stage=DECODE · ${DebugLog.formatRuntimeDelta(decodeRuntimeStart!!, DebugLog.runtimeSnapshot())}")

            // Normalize EXIF orientation into actual pixels before applying the Look.
            val orientationStarted = System.nanoTime()
            val orientationCpuStarted = if (threadProfiling) DebugLog.threadCpuTimeNanos() else 0L
            val orientation = ExifInterface(source.path).getAttributeInt(
                ExifInterface.TAG_ORIENTATION,
                ExifInterface.ORIENTATION_NORMAL
            )
            val matrix = Matrix()
            when (orientation) {
                ExifInterface.ORIENTATION_ROTATE_90 -> matrix.setRotate(90f)
                ExifInterface.ORIENTATION_ROTATE_180 -> matrix.setRotate(180f)
                ExifInterface.ORIENTATION_ROTATE_270 -> matrix.setRotate(270f)
                ExifInterface.ORIENTATION_FLIP_HORIZONTAL -> matrix.setScale(-1f, 1f)
                ExifInterface.ORIENTATION_FLIP_VERTICAL -> matrix.setScale(1f, -1f)
                ExifInterface.ORIENTATION_TRANSPOSE -> { matrix.setRotate(90f); matrix.postScale(-1f, 1f) }
                ExifInterface.ORIENTATION_TRANSVERSE -> { matrix.setRotate(270f); matrix.postScale(-1f, 1f) }
            }
            var bmp = if (!matrix.isIdentity) {
                Bitmap.createBitmap(sourceBitmap, 0, 0, sourceBitmap.width, sourceBitmap.height, matrix, true).also {
                    if (it !== sourceBitmap) {
                        sourceBitmap.recycle()
                        decoded = it
                    }
                }
            } else sourceBitmap
            val segmentationMask: SegmentationMaskData? = if (segmentationTarget != SegmentationTarget.NONE) {
                onProgress?.invoke("SEGMENTING", 0f)
                DebugLog.info("ML_KIT", "Still-image segmentation started · Target=${segmentationTarget.name} · Resolution=${bmp.width}x${bmp.height}")
                SegmentationPhotoProcessor.createMask(bmp).also {
                    segmentationOriginal = bmp.copy(Bitmap.Config.ARGB_8888, false)
                        ?: throw IllegalStateException("Could not preserve original image for region compositing")
                    onProgress?.invoke("SEGMENTING", 1f)
                    DebugLog.info("ML_KIT", "Still-image mask ready · ${it.width}x${it.height}")
                }
            } else null
            if (effectProfiling) DebugLog.perf("EFFECT_INTERNALS", "Stage=ORIENTATION · Wall=${(System.nanoTime() - orientationStarted) / 1_000_000}ms · Rotated=${!matrix.isIdentity}")
            if (threadProfiling) DebugLog.perf("THREADS", "Stage=ORIENTATION · ThreadCPU=${(DebugLog.threadCpuTimeNanos() - orientationCpuStarted).coerceAtLeast(0L) / 1_000_000}ms")

            val lookStarted = System.nanoTime()
            val lookCpuStarted = if (threadProfiling) DebugLog.threadCpuTimeNanos() else 0L
            val gpuEligible = GpuLookRenderer.isSupported()
            var gpuSucceeded = false
            val applied = if (gpuEligible) {
                onProgress?.invoke("PROCESSING", 0.03f)
                var gpuBitmap: Bitmap? = null
                try {
                    val shader = PreviewShaders.build(look, false, adjustments)
                    val spatialScale = if (referenceWidth > 0 && referenceHeight > 0) minOf(bmp.width, bmp.height).toFloat() / minOf(referenceWidth, referenceHeight).toFloat() else 1f
                    DebugLog.info("RENDER_PARITY", "Reference=${referenceWidth}x${referenceHeight} · Photo=${bmp.width}x${bmp.height} · SpatialScale=$spatialScale")
                    val firstPass = GpuLookRenderer.render(bmp, shader, spatialScale)
                    gpuBitmap = firstPass
                    var finalPass: Bitmap = firstPass
                    if (adjustments.sharpness > 0f) {
                        val sharpened = GpuLookRenderer.render(
                            firstPass,
                            GpuLookRenderer.sharpenShader(adjustments.sharpness),
                            spatialScale
                        )
                        firstPass.recycle()
                        finalPass = sharpened
                        gpuBitmap = sharpened
                    }
                    if (finalPass !== bmp) {
                        bmp.recycle()
                        bmp = finalPass
                        decoded = finalPass
                    }
                    gpuBitmap = null
                    gpuSucceeded = true
                    onProgress?.invoke("PROCESSING", 1f)
                    true
                } catch (gpuError: Exception) {
                    gpuBitmap?.let { if (it !== bmp && !it.isRecycled) it.recycle() }
                    DebugLog.exception("PROCESSING", "GPU AGSL render failed for ${look.name}; using CPU compatibility fallback", gpuError)
                    ImagePipeline.apply(bmp, look, adjustments) { progress -> onProgress?.invoke("PROCESSING", progress) }
                }
            } else if (look == Look.RED && adjustments.isDefault) {
                // Older Android versions retain the proven parallel RED path.
                onProgress?.invoke("PROCESSING", 0.05f)
                runCatching {
                    ParallelImageEngine.applyRed(bmp)
                }.isSuccess.also { onProgress?.invoke("PROCESSING", 1f) }
            } else {
                ImagePipeline.apply(bmp, look, adjustments) { progress -> onProgress?.invoke("PROCESSING", progress) }
            }
            if (!applied) { DebugLog.error("PROCESSING", "LOOK pipeline returned failure"); return false }
            val lookElapsedNanos = System.nanoTime() - lookStarted
            val lookPixelCount = bmp.width.toLong() * bmp.height.toLong()
            val lookThroughput = if (lookElapsedNanos > 0L) lookPixelCount * 1_000_000_000.0 / lookElapsedNanos else 0.0
            DebugLog.perf("PROCESSING", "Stage=LOOK · LOOK=${look.name} · Resolution=${bmp.width}x${bmp.height} · Pixels=${lookPixelCount} · elapsed ${lookElapsedNanos / 1_000_000}ms · Throughput=${"%.0f".format(Locale.US, lookThroughput)} px/s")
            if (effectProfiling) DebugLog.perf("EFFECT_INTERNALS", "Stage=LOOK · LOOK=${look.name} · Route=${if (gpuSucceeded) "GPU_AGSL" else if (!gpuEligible && look == Look.RED && adjustments.isDefault) "PARALLEL_RED" else "CPU_COMPATIBILITY"}")
            if (threadProfiling) DebugLog.perf("THREADS", "Stage=LOOK · ThreadCPU=${(DebugLog.threadCpuTimeNanos() - lookCpuStarted).coerceAtLeast(0L) / 1_000_000}ms")

            if (segmentationMask != null && segmentationOriginal != null) {
                SegmentationPhotoProcessor.composite(segmentationOriginal!!, bmp, segmentationMask, segmentationTarget)
                segmentationOriginal?.recycle()
                segmentationOriginal = null
                DebugLog.info("ML_KIT", "Region composite completed · Target=${segmentationTarget.name}")
            }

            if (signatureFrameEnabled) {
                val framed = SignatureFrameRenderer.apply(bmp, signatureFrameColor, signatureText, signatureFont)
                if (framed !== bmp) {
                    bmp.recycle()
                    bmp = framed
                    decoded = framed
                }
                DebugLog.info("EXPORT", "Signature Frame applied · finish=$signatureFrameColor")
            }

            val encodingStarted = System.nanoTime()
            val encodingCpuStarted = if (threadProfiling) DebugLog.threadCpuTimeNanos() else 0L
            val encodingRuntimeStart = if (memoryProfiling) DebugLog.runtimeSnapshot() else null
            onProgress?.invoke("ENCODING", 0f)
            val written = FileOutputStream(target).use { out ->
                bmp.compress(outputFormat, jpegQuality.coerceIn(50, 100), out)
            }
            if (!written) return false
            onProgress?.invoke("ENCODING", 1f)
            DebugLog.perf("PROCESSING", "Stage=ENCODING · elapsed ${(System.nanoTime() - encodingStarted) / 1_000_000}ms")
            if (threadProfiling) DebugLog.perf("THREADS", "Stage=ENCODING · ThreadCPU=${(DebugLog.threadCpuTimeNanos() - encodingCpuStarted).coerceAtLeast(0L) / 1_000_000}ms")
            if (memoryProfiling) DebugLog.perf("MEMORY", "Stage=ENCODING · ${DebugLog.formatRuntimeDelta(encodingRuntimeStart!!, DebugLog.runtimeSnapshot())}")

            if (preserveExif) {
                val metadataStarted = System.nanoTime()
                val metadataCpuStarted = if (deepProfiling) DebugLog.threadCpuTimeNanos() else 0L
                onProgress?.invoke("METADATA", 0f)
                copyExif(source, target, metadataOptions)
                onProgress?.invoke("METADATA", 1f)
                DebugLog.perf("PROCESSING", "Stage=METADATA · elapsed ${(System.nanoTime() - metadataStarted) / 1_000_000}ms")
                if (deepProfiling) DebugLog.perf("PROCESSING_DEEP", "Stage=METADATA_DETAIL · CPU=${(DebugLog.threadCpuTimeNanos() - metadataCpuStarted).coerceAtLeast(0L) / 1_000_000}ms")
            } else if (deepProfiling) {
                DebugLog.perf("PROCESSING_DEEP", "Stage=METADATA · skipped by privacy/output policy")
            }
            DebugLog.perf("PROCESSING", "Stage=TOTAL_PIPELINE · elapsed ${(System.nanoTime() - totalStarted) / 1_000_000}ms")
            if (threadProfiling) DebugLog.perf("THREADS", "Stage=TOTAL_PIPELINE · ThreadCPU=${(DebugLog.threadCpuTimeNanos() - deepCpuStart).coerceAtLeast(0L) / 1_000_000}ms")
            if (memoryProfiling) DebugLog.perf("MEMORY", "Stage=TOTAL_PIPELINE · ${DebugLog.formatRuntimeDelta(deepRuntimeStart!!, DebugLog.runtimeSnapshot())}")
            return true
        } catch (e: Exception) {
            DebugLog.exception("PROCESSING", "Pipeline exception: ${e.javaClass.simpleName}", e)
            return false
        } catch (e: OutOfMemoryError) {
            DebugLog.error("PROCESSING", "Out of memory while processing image")
            return false
        } finally {
            segmentationOriginal?.takeIf { !it.isRecycled }?.recycle()
            decoded?.takeIf { !it.isRecycled }?.recycle()
        }
    }

    private fun copyExif(source: File, target: File, metadataOptions: MetadataOptions) {
        val from = ExifInterface(source.path)
        val to = ExifInterface(target.path)
        val selectedTags = buildList {
            if (metadataOptions.dateTime) addAll(DATE_TAGS)
            if (metadataOptions.cameraInfo) addAll(CAMERA_TAGS)
            if (metadataOptions.location) addAll(GPS_TAGS)
            if (metadataOptions.additional) addAll(ADDITIONAL_TAGS)
        }
        for (tag in selectedTags) {
            val value = from.getAttribute(tag)
            if (value != null) to.setAttribute(tag, value)
        }
        // Pixels have already been rotated. Never carry the source orientation tag over.
        to.setAttribute(ExifInterface.TAG_ORIENTATION, ExifInterface.ORIENTATION_NORMAL.toString())
        to.saveAttributes()
    }
}
