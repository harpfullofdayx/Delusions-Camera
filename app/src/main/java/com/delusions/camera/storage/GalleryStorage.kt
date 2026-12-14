package com.delusions.camera.storage

import android.content.ContentValues
import android.content.Context
import android.media.MediaScannerConnection
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import java.io.File

/**
 * Publishes an already-encoded image into Pictures/DELUSIONS.
 * Android 10+ uses scoped-storage MediaStore publishing; Android 8-9 uses
 * the public Pictures directory and therefore requires WRITE_EXTERNAL_STORAGE.
 */
object GalleryStorage {
    fun save(context: Context, source: File, displayName: String, mimeType: String): Boolean {
        if (!source.isFile || !source.canRead()) return false
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            saveScoped(context, source, displayName, mimeType)
        } else {
            saveLegacy(context, source, displayName, mimeType)
        }
    }

    private fun saveScoped(context: Context, source: File, displayName: String, mimeType: String): Boolean {
        val resolver = context.contentResolver
        val values = ContentValues().apply {
            put(MediaStore.MediaColumns.DISPLAY_NAME, displayName)
            put(MediaStore.MediaColumns.MIME_TYPE, mimeType)
            put(MediaStore.Images.Media.RELATIVE_PATH, "Pictures/DELUSIONS")
            put(MediaStore.MediaColumns.IS_PENDING, 1)
        }
        val uri = resolver.insert(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, values) ?: return false
        var published = false
        return try {
            val output = resolver.openOutputStream(uri) ?: error("Cannot open MediaStore output")
            output.use { stream -> source.inputStream().use { input -> input.copyTo(stream) } }
            val done = ContentValues().apply { put(MediaStore.MediaColumns.IS_PENDING, 0) }
            check(resolver.update(uri, done, null, null) > 0) { "Cannot publish MediaStore item" }
            published = true
            true
        } catch (_: Exception) {
            false
        } finally {
            if (!published) runCatching { resolver.delete(uri, null, null) }
        }
    }

    @Suppress("DEPRECATION")
    private fun saveLegacy(context: Context, source: File, displayName: String, mimeType: String): Boolean {
        if (context.checkSelfPermission(android.Manifest.permission.WRITE_EXTERNAL_STORAGE) !=
            android.content.pm.PackageManager.PERMISSION_GRANTED) return false

        val pictures = Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_PICTURES)
        val directory = File(pictures, "DELUSIONS")
        if (!directory.exists() && !directory.mkdirs()) return false
        val requested = File(directory, displayName)
        val stem = requested.nameWithoutExtension
        val extension = requested.extension
        var destination = requested
        var suffix = 1
        while (destination.exists()) {
            destination = File(directory, "${stem}_${suffix}.${extension}")
            suffix++
        }
        return try {
            source.copyTo(destination, overwrite = false)
            MediaScannerConnection.scanFile(
                context,
                arrayOf(destination.absolutePath),
                arrayOf(mimeType),
                null
            )
            true
        } catch (_: Exception) {
            runCatching { destination.delete() }
            false
        }
    }
}
