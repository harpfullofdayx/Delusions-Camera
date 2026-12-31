package com.delusions.camera.look

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.content.ContentValues
import android.content.Context
import android.os.Build
import android.provider.MediaStore
import android.widget.Toast
import androidx.camera.core.ImageCapture
import androidx.camera.core.ImageCaptureException
import androidx.core.content.ContextCompat
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.concurrent.ExecutorService
import java.util.concurrent.Executors
import com.delusions.camera.diagnostics.DebugLog
import com.delusions.camera.segmentation.SegmentationTarget

/**
 * Photo path used ONLY when a Look is active (Look.NONE keeps the original CameraX -> MediaStore path).
 * Flow: CameraX writes the untouched JPEG to cache -> Look is applied on a worker thread ->
 * result is inserted into Pictures/DELUSIONS. If the Look cannot be applied, the ORIGINAL is saved
 * and the user is told so; a shot is never lost and never silently saved with a different look.
 *
 * This file knows nothing about monitoring tools (False Color etc.): they cannot reach the photo.
 */
object LookPhotoSaver {
    private val worker: ExecutorService = Executors.newSingleThreadExecutor()

    private enum class Outcome { LOOK_SAVED, ORIGINAL_SAVED, FAILED }

    private fun reportProgress(onProgress: ((String, Float) -> Unit)?, stage: String, value: Float) {
        onProgress?.invoke(stage, value.coerceIn(0f, 1f))
    }

    fun capture(context: Context, imageCapture: ImageCapture, look: Look, noExif: Boolean = false, jpegQuality: Int = 95, adjustments: ImageAdjustments = ImageAdjustments.DEFAULT, outputFormat: Bitmap.CompressFormat = Bitmap.CompressFormat.JPEG, outputHeif: Boolean = false, metadataOptions: MetadataOptions = MetadataOptions.FULL, previewWidth: Int = 0, previewHeight: Int = 0, segmentationTarget: SegmentationTarget = SegmentationTarget.NONE, signatureFrameEnabled: Boolean = false, signatureFrameColor: String = "WHITE", signatureText: String = "Made with Delusions®",
        signatureFont: String = "CURSIVE", onStatus: (String) -> Unit, onProgress: ((String, Float) -> Unit)? = null) {
        val appContext = context.applicationContext
        val mainExecutor = ContextCompat.getMainExecutor(appContext)
        val safeProgress: ((String, Float) -> Unit)? = onProgress?.let { callback -> { stage, value -> mainExecutor.execute { callback(stage, value) } } }

        val source = try {
            File.createTempFile("look_src_", ".jpg", appContext.cacheDir)
        } catch (e: Exception) {
            onStatus("CAPTURE FAILED")
            Toast.makeText(appContext, "Capture failed: cannot create temp file", Toast.LENGTH_LONG).show()
            return
        }

        val queuedAt = System.nanoTime()
        val options = ImageCapture.OutputFileOptions.Builder(source).build()
        imageCapture.takePicture(options, mainExecutor, object : ImageCapture.OnImageSavedCallback {
            override fun onImageSaved(output: ImageCapture.OutputFileResults) {
                DebugLog.info("CAMERA", "Capture completed; starting image pipeline")
                reportProgress(safeProgress, "DECODING", 0f)
                onStatus(if (outputFormat == Bitmap.CompressFormat.PNG) "ENCODING PNG…" else "APPLYING ${look.label}…")
                worker.execute {
                    DebugLog.perf("QUEUE", "Capture processing worker wait=${(System.nanoTime() - queuedAt) / 1_000_000}ms · LOOK=${look.name}")
                    val outcome = process(appContext, source, look, noExif, jpegQuality, adjustments, outputFormat, outputHeif, metadataOptions, previewWidth, previewHeight, segmentationTarget, signatureFrameEnabled, signatureFrameColor, signatureText, signatureFont, safeProgress)
                    if (outcome != Outcome.FAILED) source.delete()
                    mainExecutor.execute {
                        when (outcome) {
                            Outcome.LOOK_SAVED -> {
                                onStatus(if (outputFormat == Bitmap.CompressFormat.PNG) "SAVED / PNG" else "SAVED / ${look.label}")
                                Toast.makeText(appContext, "Saved to Pictures/DELUSIONS", Toast.LENGTH_SHORT).show()
                            }
                            Outcome.ORIGINAL_SAVED -> {
                                onStatus("SAVED / LOOK NOT APPLIED")
                                Toast.makeText(appContext, "Look failed: original saved without it", Toast.LENGTH_LONG).show()
                            }
                            Outcome.FAILED -> {
                                onStatus("SAVE FAILED")
                                Toast.makeText(appContext, "Save failed", Toast.LENGTH_LONG).show()
                            }
                        }
                    }
                }
            }

            override fun onError(exception: ImageCaptureException) {
                source.delete()
                DebugLog.error("CAMERA", "Capture failed: ${exception.javaClass.simpleName}")
                safeProgress?.invoke("FAILED", 1f)
                onStatus("CAPTURE FAILED")
                Toast.makeText(appContext, "Capture failed: ${exception.message}", Toast.LENGTH_LONG).show()
            }
        })
    }

    /**
     * Processes a JPEG produced by the isolated Camera2 backend using the same
     * LOOKS / IMAGE CONTROL / EXIF policy and gallery destination as CameraX captures.
     * The source file is owned by this method and is deleted after processing.
     */
    fun captureFromSourceFile(
        context: Context,
        source: File,
        look: Look = Look.NONE,
        noExif: Boolean = false,
        jpegQuality: Int = 95,
        adjustments: ImageAdjustments = ImageAdjustments.DEFAULT,
        outputFormat: Bitmap.CompressFormat = Bitmap.CompressFormat.JPEG,
        outputHeif: Boolean = false,
        metadataOptions: MetadataOptions = MetadataOptions.FULL,
        signatureFrameEnabled: Boolean = false,
        signatureFrameColor: String = "WHITE",
        signatureText: String = "Made with Delusions®",
        onStatus: (String) -> Unit
    ) {
        val appContext = context.applicationContext
        val mainExecutor = ContextCompat.getMainExecutor(appContext)
        onStatus("PROCESSING CAMERA2 IMAGE…")
        val queuedAt = System.nanoTime()
        worker.execute {
            DebugLog.perf("QUEUE", "Camera2 processing worker wait=${(System.nanoTime() - queuedAt) / 1_000_000}ms · LOOK=${look.name}")
            val outcome = process(
                appContext, source, look, noExif, jpegQuality,
                adjustments, outputFormat, outputHeif, metadataOptions,
                signatureFrameEnabled = signatureFrameEnabled,
                signatureFrameColor = signatureFrameColor,
                signatureText = signatureText
            )
            if (outcome != Outcome.FAILED) source.delete()
            mainExecutor.execute {
                when (outcome) {
                    Outcome.LOOK_SAVED -> {
                        onStatus("SAVED / ${look.label}")
                        Toast.makeText(appContext, "Saved to Pictures/DELUSIONS", Toast.LENGTH_SHORT).show()
                    }
                    Outcome.ORIGINAL_SAVED -> {
                        onStatus("SAVED / ORIGINAL")
                        Toast.makeText(appContext, "Saved original photo", Toast.LENGTH_SHORT).show()
                    }
                    Outcome.FAILED -> {
                        onStatus("SAVE FAILED")
                        Toast.makeText(appContext, "Camera2 photo save failed", Toast.LENGTH_LONG).show()
                    }
                }
            }
        }
    }

    private fun process(
        context: Context, source: File, look: Look, noExif: Boolean, jpegQuality: Int,
        adjustments: ImageAdjustments, outputFormat: Bitmap.CompressFormat, outputHeif: Boolean, metadataOptions: MetadataOptions,
        previewWidth: Int = 0, previewHeight: Int = 0,
        segmentationTarget: SegmentationTarget = SegmentationTarget.NONE,
        signatureFrameEnabled: Boolean = false,
        signatureFrameColor: String = "WHITE",
        signatureText: String = "Made with Delusions®",
        signatureFont: String = "CURSIVE",
        onProgress: ((String, Float) -> Unit)? = null
    ): Outcome {
        var processed: File? = null
        var heifBitmap: Bitmap? = null
        DebugLog.beginProcessing()
        return try {
            if (outputHeif && Build.VERSION.SDK_INT < Build.VERSION_CODES.P) return Outcome.FAILED
            val intermediateFormat = if (outputHeif) Bitmap.CompressFormat.JPEG else outputFormat
            val extension = if (intermediateFormat == Bitmap.CompressFormat.PNG) ".png" else ".jpg"
            val out = File.createTempFile("look_out_", extension, context.cacheDir)
            processed = out
            val applied = LookPhotoProcessor.apply(
                source, out, look, preserveExif = !noExif, jpegQuality = jpegQuality,
                adjustments = adjustments, outputFormat = intermediateFormat,
                forceEncode = outputFormat == Bitmap.CompressFormat.PNG || outputHeif || !metadataOptions.isFull || noExif || signatureFrameEnabled,
                metadataOptions = metadataOptions,
                referenceWidth = previewWidth,
                referenceHeight = previewHeight,
                segmentationTarget = segmentationTarget,
                signatureFrameEnabled = signatureFrameEnabled,
                signatureFrameColor = signatureFrameColor,
                signatureText = signatureText,
            signatureFont = signatureFont,
                onProgress = { stage, value ->
                    val weighted = when (stage) {
                        "DECODING" -> value * 0.12f
                        "SEGMENTING" -> 0.12f + value * 0.12f
                        "PROCESSING" -> 0.24f + value * 0.56f
                        "ENCODING" -> 0.80f + value * 0.13f
                        "METADATA" -> 0.93f + value * 0.03f
                        "SAVING" -> 0.96f + value * 0.04f
                        "COMPLETE", "FAILED" -> 1f
                        else -> 0f
                    }
                    reportProgress(onProgress, stage, weighted)
                    if (stage == "PROCESSING" && value >= 0.999f) DebugLog.perf("PROCESSING", "LOOK pixel pipeline completed")
                }
            )
            if (!applied) {
                // Preserve the camera JPEG when a large image cannot enter the Look pipeline.
                // Strip metadata whenever the selected privacy policy is not FULL.
                val fallback = if (noExif || !metadataOptions.isFull) {
                    File.createTempFile("delusions_private_original_", ".jpg", context.cacheDir).also {
                        processed?.delete()
                        processed = it
                        if (!JpegPrivacy.stripMetadata(source, it)) return Outcome.FAILED
                    }
                } else source
                reportProgress(onProgress, "SAVING", 0.0f)
                val saved = saveToGallery(context, fallback, Bitmap.CompressFormat.JPEG)
                reportProgress(onProgress, if (saved) "COMPLETE" else "FAILED", 1f)
                return if (saved) Outcome.ORIGINAL_SAVED else Outcome.FAILED
            }

            reportProgress(onProgress, "SAVING", 0.0f)
            val saveStartedAt = System.nanoTime()
            val finalFile: File
            val saved: Boolean
            if (outputHeif) {
                heifBitmap = BitmapFactory.decodeFile(out.absolutePath) ?: return Outcome.FAILED
                val heif = File.createTempFile("delusions_export_", ".heic", context.cacheDir)
                processed?.delete()
                processed = heif
                val exif = if (noExif) null else HeifPhotoEncoder.extractExifBlock(out)
                val encoded = HeifPhotoEncoder.encode(heifBitmap!!, heif, jpegQuality, exif)
                finalFile = heif
                saved = encoded && saveToGallery(context, finalFile, outputFormat, outputHeif = true)
            } else {
                finalFile = out
                saved = saveToGallery(context, finalFile, outputFormat)
            }
            DebugLog.perf("STORAGE", "Gallery encoding/publish step ${(System.nanoTime() - saveStartedAt) / 1_000_000} ms")
            reportProgress(onProgress, if (saved) "COMPLETE" else "FAILED", 1f)
            if (saved) Outcome.LOOK_SAVED else Outcome.FAILED
        } catch (error: Throwable) {
            DebugLog.exception("STORAGE", "Photo save failed: ${error.javaClass.simpleName}", error)
            Outcome.FAILED
        } finally {
            heifBitmap?.recycle()
            // Source deletion is handled by the caller only after a confirmed save.
            processed?.delete()
            // Release the deferred journal writer only after every processing exit path.
            DebugLog.endProcessing()
        }
    }

    private fun saveToGallery(context: Context, file: File, outputFormat: Bitmap.CompressFormat, outputHeif: Boolean = false): Boolean {
        val name = "DELUSIONS_" + SimpleDateFormat("yyyyMMdd_HHmmss_SSS", Locale.US).format(Date())
        val isPng = outputFormat == Bitmap.CompressFormat.PNG
        val extension = if (outputHeif) "heic" else if (isPng) "png" else "jpg"
        val mimeType = if (outputHeif) "image/heic" else if (isPng) "image/png" else "image/jpeg"
        return com.delusions.camera.storage.GalleryStorage.save(
            context = context,
            source = file,
            displayName = "$name.$extension",
            mimeType = mimeType
        )
    }
}
