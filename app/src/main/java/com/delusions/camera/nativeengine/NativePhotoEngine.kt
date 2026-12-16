package com.delusions.camera.nativeengine
import java.nio.ByteBuffer
internal object NativePhotoEngine {
    init { System.loadLibrary("delusions_photo_engine") }
    @JvmStatic external fun nativeVersion(): Int
    @JvmStatic external fun nativeApplyGrey(buffer: ByteBuffer, width: Int, height: Int, rowStride: Int): Int
    @JvmStatic external fun nativeApplyGreyBitmap(input: android.graphics.Bitmap, output: android.graphics.Bitmap): Int
    @JvmStatic external fun nativeApplyDissolveBitmap(input: android.graphics.Bitmap, output: android.graphics.Bitmap): Int
    @JvmStatic external fun nativeApplyExposure(buffer: ByteBuffer, width: Int, height: Int, rowStride: Int, exposure: Float): Int
    @JvmStatic external fun nativeApplyExposureTiled(buffer: ByteBuffer, width: Int, height: Int, rowStride: Int, exposure: Float, threads: Int): Int
}
