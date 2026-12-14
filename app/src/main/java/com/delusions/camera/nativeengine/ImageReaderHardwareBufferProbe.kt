package com.delusions.camera.nativeengine

import android.graphics.ImageFormat
import android.hardware.HardwareBuffer
import android.media.ImageReader
import android.opengl.EGL14
import android.opengl.EGLConfig
import android.opengl.EGLContext
import android.opengl.EGLDisplay
import android.opengl.EGLSurface
import android.opengl.GLES20
import android.os.Build
import androidx.opengl.EGLExt

/**
 * Creates a GPU-produced ImageReader frame, obtains its HardwareBuffer, and imports
 * that exact buffer as an EGLImage/GLES texture. API 29+ because the ImageReader
 * usage-aware constructor is required to request GPU access explicitly.
 */
internal object ImageReaderHardwareBufferProbe {
    fun run(width: Int = 64, height: Int = 64): String {
        check(Build.VERSION.SDK_INT >= 29) { "ImageReader HardwareBuffer usage requires Android 10 (API 29)+" }
        val usage = HardwareBuffer.USAGE_GPU_SAMPLED_IMAGE or HardwareBuffer.USAGE_GPU_COLOR_OUTPUT
        val reader = ImageReader.newInstance(width, height, ImageFormat.PRIVATE, 2, usage)
        var display: EGLDisplay = EGL14.EGL_NO_DISPLAY
        var context: EGLContext = EGL14.EGL_NO_CONTEXT
        var surface: EGLSurface = EGL14.EGL_NO_SURFACE
        var image: androidx.opengl.EGLImageKHR? = null
        var texture = 0
        try {
            display = EGL14.eglGetDisplay(EGL14.EGL_DEFAULT_DISPLAY)
            check(display != EGL14.EGL_NO_DISPLAY) { "No EGL display" }
            val versions = IntArray(2)
            check(EGL14.eglInitialize(display, versions, 0, versions, 1)) { "EGL initialize failed" }
            val extensions = EGL14.eglQueryString(display, EGL14.EGL_EXTENSIONS).orEmpty().split(' ')
            val required = listOf("EGL_ANDROID_get_native_client_buffer", "EGL_ANDROID_image_native_buffer", "EGL_KHR_image_base")
            check(required.all(extensions::contains)) { "Required EGL HardwareBuffer extensions unavailable" }
            check(EGL14.eglBindAPI(EGL14.EGL_OPENGL_ES_API))
            val configAttrs = intArrayOf(
                EGL14.EGL_RENDERABLE_TYPE, 4,
                EGL14.EGL_SURFACE_TYPE, EGL14.EGL_WINDOW_BIT,
                EGL14.EGL_RED_SIZE, 8, EGL14.EGL_GREEN_SIZE, 8,
                EGL14.EGL_BLUE_SIZE, 8, EGL14.EGL_ALPHA_SIZE, 8, EGL14.EGL_NONE
            )
            val configs = arrayOfNulls<EGLConfig>(1)
            val count = IntArray(1)
            check(EGL14.eglChooseConfig(display, configAttrs, 0, configs, 0, 1, count, 0) && count[0] > 0) {
                "No EGL window config"
            }
            context = EGL14.eglCreateContext(display, configs[0], EGL14.EGL_NO_CONTEXT,
                intArrayOf(EGL14.EGL_CONTEXT_CLIENT_VERSION, 2, EGL14.EGL_NONE), 0)
            check(context != EGL14.EGL_NO_CONTEXT) { "EGL context creation failed" }
            surface = EGL14.eglCreateWindowSurface(display, configs[0], reader.surface, intArrayOf(EGL14.EGL_NONE), 0)
            check(surface != EGL14.EGL_NO_SURFACE) { "Unable to create EGL window surface for ImageReader" }
            check(EGL14.eglMakeCurrent(display, surface, surface, context))
            GLES20.glViewport(0, 0, width, height)
            GLES20.glClearColor(0.25f, 0.5f, 0.75f, 1f)
            GLES20.glClear(GLES20.GL_COLOR_BUFFER_BIT)
            check(EGL14.eglSwapBuffers(display, surface)) { "Unable to queue GPU frame into ImageReader" }

            val frame = reader.acquireNextImage() ?: error("ImageReader did not return the submitted frame")
            try {
                val hardwareBuffer = frame.hardwareBuffer ?: error("ImageReader frame has no HardwareBuffer")
                try {
                    image = EGLExt.eglCreateImageFromHardwareBuffer(display, hardwareBuffer)
                        ?: error("EGL could not import ImageReader HardwareBuffer")
                    val ids = IntArray(1)
                    GLES20.glGenTextures(1, ids, 0)
                    texture = ids[0]
                    GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, texture)
                    EGLExt.glEGLImageTargetTexture2DOES(GLES20.GL_TEXTURE_2D, image)
                    val error = GLES20.glGetError()
                    check(error == GLES20.GL_NO_ERROR) { "EGLImage texture bind failed: 0x${error.toString(16)}" }
                    return "IMAGEREADER → HARDWAREBUFFER → EGLIMAGE → GLES: PASS\n" +
                        "ImageReader: ${width}x$height PRIVATE\n" +
                        "Queued producer frame: GPU clear color (0.25, 0.5, 0.75, 1.0)\n" +
                        "Imported the acquired Image.hardwareBuffer as a GLES texture.\n\n" +
                        "This validates an Android ImageReader surface frame hand-off. CameraX integration and full zero-copy photo processing remain separate steps."
                } finally {
                    hardwareBuffer.close()
                }
            } finally {
                frame.close()
            }
        } finally {
            if (display != EGL14.EGL_NO_DISPLAY && context != EGL14.EGL_NO_CONTEXT) {
                EGL14.eglMakeCurrent(display, surface, surface, context)
                if (texture != 0) GLES20.glDeleteTextures(1, intArrayOf(texture), 0)
                image?.let { EGLExt.eglDestroyImageKHR(display, it) }
                EGL14.eglMakeCurrent(display, EGL14.EGL_NO_SURFACE, EGL14.EGL_NO_SURFACE, EGL14.EGL_NO_CONTEXT)
                if (surface != EGL14.EGL_NO_SURFACE) EGL14.eglDestroySurface(display, surface)
                EGL14.eglDestroyContext(display, context)
                EGL14.eglTerminate(display)
            }
            reader.close()
        }
    }
}
