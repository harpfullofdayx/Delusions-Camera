package com.delusions.camera.look

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Matrix
import android.media.ExifInterface
import java.io.BufferedInputStream
import java.io.BufferedOutputStream
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.io.PushbackInputStream

/**
 * Removes descriptive/private JPEG metadata while preserving the JFIF header,
 * ICC color profile and Adobe color-transform marker needed for faithful rendering.
 * JPEG marker parsing continues across progressive/multi-scan image data, so APP
 * metadata between scans and trailing data after EOI are not copied.
 *
 * EXIF orientation is normalized into pixels before metadata is removed.
 */
object JpegPrivacy {
    private data class Marker(val code: Int, val prefixLength: Int)

    fun stripMetadata(source: File, target: File): Boolean {
        return try {
            val exif = ExifInterface(source.absolutePath)
            val orientation = exif.getAttributeInt(
                ExifInterface.TAG_ORIENTATION,
                ExifInterface.ORIENTATION_NORMAL
            )
            val normalized = if (orientation != ExifInterface.ORIENTATION_NORMAL &&
                orientation != ExifInterface.ORIENTATION_UNDEFINED) {
                normalizeOrientation(source, orientation) ?: return false
            } else source

            try {
                stripJpegSegments(normalized, target)
            } finally {
                if (normalized != source) normalized.delete()
            }
        } catch (_: Exception) {
            target.delete()
            false
        }
    }

    private fun normalizeOrientation(source: File, orientation: Int): File? {
        val bitmap = BitmapFactory.decodeFile(source.absolutePath) ?: return null
        val matrix = Matrix()
        when (orientation) {
            ExifInterface.ORIENTATION_ROTATE_90 -> matrix.setRotate(90f)
            ExifInterface.ORIENTATION_ROTATE_180 -> matrix.setRotate(180f)
            ExifInterface.ORIENTATION_ROTATE_270 -> matrix.setRotate(270f)
            ExifInterface.ORIENTATION_FLIP_HORIZONTAL -> matrix.setScale(-1f, 1f)
            ExifInterface.ORIENTATION_FLIP_VERTICAL -> matrix.setScale(1f, -1f)
            ExifInterface.ORIENTATION_TRANSPOSE -> { matrix.setRotate(90f); matrix.postScale(-1f, 1f) }
            ExifInterface.ORIENTATION_TRANSVERSE -> { matrix.setRotate(270f); matrix.postScale(-1f, 1f) }
            else -> {
                bitmap.recycle()
                return null
            }
        }
        return try {
            val transformed = Bitmap.createBitmap(bitmap, 0, 0, bitmap.width, bitmap.height, matrix, true)
            val temp = File.createTempFile("orientation_fixed_", ".jpg", source.parentFile)
            val ok = FileOutputStream(temp).use { transformed.compress(Bitmap.CompressFormat.JPEG, 100, it) }
            if (transformed !== bitmap) transformed.recycle()
            if (ok) temp else { temp.delete(); null }
        } catch (_: Exception) {
            null
        } finally {
            bitmap.recycle()
        }
    }

    private fun stripJpegSegments(source: File, target: File): Boolean {
        target.delete()
        val success = try {
            stripJpegSegmentsInternal(source, target)
        } catch (_: Exception) {
            false
        }
        if (!success) target.delete()
        return success
    }

    private fun stripJpegSegmentsInternal(source: File, target: File): Boolean {
        BufferedInputStream(FileInputStream(source)).use { rawInput ->
            PushbackInputStream(rawInput, 4).use { input ->
                BufferedOutputStream(FileOutputStream(target)).use { output ->
                    if (input.read() != 0xFF || input.read() != 0xD8) return false
                    output.write(0xFF)
                    output.write(0xD8)

                    var marker = readMarker(input) ?: return false
                    var sawScan = false
                    var sawEoi = false

                    while (true) {
                        val code = marker.code
                        if (code == 0xD9) {
                            writeMarkerPrefix(output, marker.prefixLength, code)
                            sawEoi = true
                            break
                        }
                        if (code == 0xD8 || code == 0x00) return false

                        if (isStandaloneMarker(code)) {
                            writeMarkerPrefix(output, marker.prefixLength, code)
                        } else {
                            val high = input.read()
                            val low = input.read()
                            if (high < 0 || low < 0) return false
                            val segmentLength = (high shl 8) or low
                            if (segmentLength < 2) return false
                            val payload = ByteArray(segmentLength - 2)
                            var offset = 0
                            while (offset < payload.size) {
                                val count = input.read(payload, offset, payload.size - offset)
                                if (count < 0) return false
                                offset += count
                            }

                            if (shouldKeepSegment(code, payload)) {
                                writeMarkerPrefix(output, marker.prefixLength, code)
                                output.write(high)
                                output.write(low)
                                output.write(payload)
                            }

                            if (code == 0xDA) {
                                sawScan = true
                                marker = copyScanUntilNextMarker(input, output) ?: return false
                                continue
                            }
                        }

                        marker = readMarker(input) ?: return false
                    }
                    output.flush()
                    return sawScan && sawEoi && target.length() > 4
                }
            }
        }
    }

    /** Reads a marker outside entropy-coded scan data. */
    private fun readMarker(input: PushbackInputStream): Marker? {
        if (input.read() != 0xFF) return null
        var prefixLength = 1
        var code = input.read()
        while (code == 0xFF) {
            prefixLength++
            code = input.read()
        }
        if (code < 0 || code == 0x00) return null
        return Marker(code, prefixLength)
    }

    /**
     * Copies entropy-coded bytes, honoring FF00 byte stuffing and restart markers.
     * The first non-stuffed marker is returned to the outer parser for inspection.
     */
    private fun copyScanUntilNextMarker(input: PushbackInputStream, output: BufferedOutputStream): Marker? {
        while (true) {
            val value = input.read()
            if (value < 0) return null
            if (value != 0xFF) {
                output.write(value)
                continue
            }

            var prefixLength = 1
            var code = input.read()
            if (code < 0) return null
            while (code == 0xFF) {
                prefixLength++
                code = input.read()
                if (code < 0) return null
            }

            if (code == 0x00 || code in 0xD0..0xD7) {
                repeat(prefixLength) { output.write(0xFF) }
                output.write(code)
            } else {
                return Marker(code, prefixLength)
            }
        }
    }

    private fun shouldKeepSegment(marker: Int, payload: ByteArray): Boolean {
        return when (marker) {
            0xE0 -> payload.startsWithAscii("JFIF\u0000")
            0xE2 -> payload.startsWithAscii("ICC_PROFILE\u0000")
            0xEE -> payload.startsWithAscii("Adobe")
            else -> marker !in 0xE1..0xEF && marker != 0xFE
        }
    }

    private fun ByteArray.startsWithAscii(value: String): Boolean {
        if (size < value.length) return false
        for (index in value.indices) {
            if ((this[index].toInt() and 0xFF) != value[index].code) return false
        }
        return true
    }

    private fun isStandaloneMarker(code: Int): Boolean =
        code == 0x01 || code in 0xD0..0xD7

    private fun writeMarkerPrefix(output: BufferedOutputStream, prefixLength: Int, code: Int) {
        repeat(prefixLength) { output.write(0xFF) }
        output.write(code)
    }
}
