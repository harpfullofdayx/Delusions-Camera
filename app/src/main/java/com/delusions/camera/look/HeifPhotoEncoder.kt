package com.delusions.camera.look

import android.graphics.Bitmap
import androidx.heifwriter.HeifWriter
import java.io.File
import java.io.RandomAccessFile

/** Isolated Bitmap-to-HEIF encoder. CameraX capture remains JPEG-based. */
object HeifPhotoEncoder {
    fun extractExifBlock(jpeg: File): ByteArray? = runCatching {
        RandomAccessFile(jpeg, "r").use { file ->
            if (file.length() < 4 || file.readUnsignedByte() != 0xFF || file.readUnsignedByte() != 0xD8) return@use null
            while (file.filePointer + 4 <= file.length()) {
                if (file.readUnsignedByte() != 0xFF) return@use null
                var marker = file.readUnsignedByte()
                while (marker == 0xFF) marker = file.readUnsignedByte()
                if (marker == 0xDA || marker == 0xD9) return@use null
                val length = file.readUnsignedShort()
                if (length < 2 || file.filePointer + length - 2 > file.length()) return@use null
                val payload = ByteArray(length - 2)
                file.readFully(payload)
                if (marker == 0xE1 && payload.size >= 6 &&
                    payload[0] == 0x45.toByte() && payload[1] == 0x78.toByte() &&
                    payload[2] == 0x69.toByte() && payload[3] == 0x66.toByte() &&
                    payload[4] == 0.toByte() && payload[5] == 0.toByte()) return@use payload
            }
            null
        }
    }.getOrNull()

    fun encode(bitmap: Bitmap, target: File, quality: Int = 95, exifData: ByteArray? = null): Boolean {
        var writer: HeifWriter? = null
        return try {
            writer = HeifWriter.Builder(
                target.absolutePath, bitmap.width, bitmap.height, HeifWriter.INPUT_MODE_BITMAP
            ).setQuality(quality.coerceIn(0, 100)).setMaxImages(1).build()
            writer.start()
            if (exifData != null && exifData.isNotEmpty()) {
                writer.addExifData(0, exifData, 0, exifData.size)
            }
            writer.addBitmap(bitmap)
            writer.stop(10_000)
            target.length() > 0L
        } catch (_: Throwable) {
            target.delete()
            false
        } finally {
            runCatching { writer?.close() }
        }
    }
}
