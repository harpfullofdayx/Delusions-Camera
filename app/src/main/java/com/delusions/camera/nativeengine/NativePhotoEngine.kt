package com.delusions.camera.nativeengine

import java.nio.ByteBuffer

/**
 * Experimental JNI entry point for the isolated Rust photo-engine prototype.
 *
 * The supplied buffer must be direct, writable, RGBA8, and exclusively owned by
 * the caller for the duration of the native call. This API is not connected to
 * the production photo pipeline.
 */
internal object NativePhotoEngine {
    init {
        System.loadLibrary("delusions_photo_engine")
    }

    /** Returns the native bridge ABI version, or throws if the library is unavailable. */
    @JvmStatic
    external fun nativeVersion(): Int

    /**
     * Applies an exposure multiplier to a direct RGBA8 buffer in place.
     *
     * @return 0 on success, -1 for invalid dimensions/stride/data, -2 for an
     * invalid or non-direct buffer.
     */
    @JvmStatic
    external fun nativeApplyExposure(
        buffer: ByteBuffer,
        width: Int,
        height: Int,
        rowStride: Int,
        exposure: Float,
    ): Int
}
