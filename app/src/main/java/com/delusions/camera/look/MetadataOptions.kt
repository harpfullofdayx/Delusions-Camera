package com.delusions.camera.look

/** Selective EXIF categories copied into newly encoded JPEG/HEIF exports. */
data class MetadataOptions(
    val dateTime: Boolean = true,
    val cameraInfo: Boolean = true,
    val location: Boolean = true,
    val additional: Boolean = true
) {
    val isFull: Boolean get() = dateTime && cameraInfo && location && additional
    companion object {
        val FULL = MetadataOptions()
        val CLEAN = MetadataOptions(dateTime = true, cameraInfo = true, location = false, additional = false)
        val STRIP = MetadataOptions(false, false, false, false)
    }
}
