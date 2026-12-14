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

    fun capture(context: Context, imageCapture: ImageCapture, look: Look, noExif: Boolean = false, jpegQuality: Int = 95, adjustments: ImageAdjustments = ImageAdjustments.DEFAULT, outputFormat: Bitmap.CompressFormat = Bitmap.CompressFormat.JPEG, outputHeif: Boolean = false, metadataOptions: MetadataOptions = MetadataOptions.FULL, previewWidth: Int = 0, previewHeight: Int = 0, onStatus: (String) -> Unit, onProgress: ((String, Float) -> Unit)? = null) {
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
                    val outcome = process(appContext, source, look, noExif, jpegQuality, adjustments, outputFormat, outputHeif, metadataOptions, previewWidth, previewHeight, safeProgress)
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
                adjustments, outputFormat, outputHeif, metadataOptions
            )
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
                forceEncode = outputFormat == Bitmap.CompressFormat.PNG || outputHeif || !metadataOptions.isFull || noExif,
                metadataOptions = metadataOptions,
                referenceWidth = previewWidth,
                referenceHeight = previewHeight,
                onProgress = { stage, value ->
                    val weighted = when (stage) {
                        "DECODING" -> value * 0.12f
                        "PROCESSING" -> 0.12f + value * 0.68f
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
            // A requested metadata policy must never fall back to the untouched source:
            // doing so could silently restore GPS/camera/author fields the user disabled.
            // PNG/HEIF also require a newly encoded output, so failure is terminal there too.
            val metadataPolicyRequiresRewrite = noExif || !metadataOptions.isFull
            if ((outputFormat == Bitmap.CompressFormat.PNG || outputHeif ||
                    metadataPolicyRequiresRewrite) && !applied) {
                return Outcome.FAILED
            }
            reportProgress(onProgress, "SAVING", 0.0f)
            val saveStartedAt = System.nanoTime()
            val candidate = if (applied) out else source
            val finalFile: File
            val saved: Boolean
            if (outputHeif) {
                heifBitmap = BitmapFactory.decodeFile(candidate.absolutePath) ?: return Outcome.FAILED
                val heif = File.createTempFile("delusions_export_", ".heic", context.cacheDir)
                processed?.delete()
                processed = heif
                val exif = if (noExif) null else HeifPhotoEncoder.extractExifBlock(candidate)
                val encoded = HeifPhotoEncoder.encode(heifBitmap!!, heif, jpegQuality, exif)
                finalFile = heif
                saved = encoded && saveToGallery(context, finalFile, outputFormat, outputHeif = true)
            } else {
                // LookPhotoProcessor writes a fresh bitmap when metadata must be removed,
                // so a second JPEG strip/re-encode is unnecessary.
                finalFile = candidate
                saved = saveToGallery(context, finalFile, outputFormat)
            }
            DebugLog.perf("STORAGE", "Gallery encoding/publish step ${(System.nanoTime() - saveStartedAt) / 1_000_000} ms")
            reportProgress(onProgress, if (saved) "COMPLETE" else "FAILED", 1f)
            when {
                !saved -> Outcome.FAILED
                applied -> Outcome.LOOK_SAVED
                else -> Outcome.ORIGINAL_SAVED
            }
        } catch (error: Throwable) {
            DebugLog.exception("STORAGE", "Photo save failed: ${error.javaClass.simpleName}", error)
            Outcome.FAILED
        } finally {
            heifBitmap?.recycle()
            source.delete()
            processed?.delete()
            // Release the deferred journal writer only after every processing exit path.
            DebugLog.endProcessing()
        }
    }

    private fun saveToGallery(context: Context, file: File, outputFormat: Bitmap.CompressFormat, outputHeif: Boolean = false): Boolean {
        val resolver = context.contentResolver
        val name = "DELUSIONS_" + SimpleDateFormat("yyyyMMdd_HHmmss", Locale.US).format(Date())
        val isPng = outputFormat == Bitmap.CompressFormat.PNG
        val extension = if (outputHeif) "heic" else if (isPng) "png" else "jpg"
        val mimeType = if (outputHeif) "image/heic" else if (isPng) "image/png" else "image/jpeg"
        val values = ContentValues().apply {
            put(MediaStore.MediaColumns.DISPLAY_NAME, "$name.$extension")
            put(MediaStore.MediaColumns.MIME_TYPE, mimeType)
            put(MediaStore.Images.Media.RELATIVE_PATH, "Pictures/DELUSIONS")
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) put(MediaStore.MediaColumns.IS_PENDING, 1)
        }
        val uri = resolver.insert(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, values) ?: return false
        var published = false
        return try {
            val copyStarted = System.nanoTime()
            val out = resolver.openOutputStream(uri) ?: throw IllegalStateException("Cannot open MediaStore output")
            out.use { stream -> file.inputStream().use { input -> input.copyTo(stream) } }
            DebugLog.perf("STORAGE", "Stage=GALLERY_COPY · elapsed ${(System.nanoTime() - copyStarted) / 1_000_000}ms")
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                val publishStarted = System.nanoTime()
                val done = ContentValues().apply { put(MediaStore.MediaColumns.IS_PENDING, 0) }
                if (resolver.update(uri, done, null, null) <= 0) {
                    throw IllegalStateException("Cannot publish MediaStore item")
                }
                DebugLog.perf("STORAGE", "Stage=GALLERY_PUBLISH · elapsed ${(System.nanoTime() - publishStarted) / 1_000_000}ms")
            }
            published = true
            true
        } catch (_: Exception) {
            false
        } finally {
            if (!published) runCatching { resolver.delete(uri, null, null) }
        }
    }
}
