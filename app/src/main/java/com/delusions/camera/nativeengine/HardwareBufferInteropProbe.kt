package com.delusions.camera.nativeengine

import android.hardware.HardwareBuffer
import android.opengl.EGL14
import android.opengl.EGLConfig
import android.opengl.EGLContext
import android.opengl.EGLDisplay
import android.opengl.EGLSurface
import android.opengl.GLES31
import androidx.opengl.EGLExt
import java.nio.ByteBuffer

/** Debug-only proof of HardwareBuffer -> EGLImage -> GLES texture import. */
internal object HardwareBufferInteropProbe {
    fun run(width: Int = 64, height: Int = 64): String {
        require(width > 0 && height > 0)
        check(android.os.Build.VERSION.SDK_INT >= 26) { "HardwareBuffer requires API 26+" }
        val buffer = HardwareBuffer.create(
            width, height, HardwareBuffer.RGBA_8888, 1,
            HardwareBuffer.USAGE_GPU_SAMPLED_IMAGE or HardwareBuffer.USAGE_GPU_COLOR_OUTPUT
        )
        var display: EGLDisplay = EGL14.EGL_NO_DISPLAY
        var context: EGLContext = EGL14.EGL_NO_CONTEXT
        var surface: EGLSurface = EGL14.EGL_NO_SURFACE
        var image: androidx.opengl.EGLImageKHR? = null
        var texture = 0
        var framebuffer = 0
        var program = 0
        try {
            display = EGL14.eglGetDisplay(EGL14.EGL_DEFAULT_DISPLAY)
            check(display != EGL14.EGL_NO_DISPLAY) { "No EGL display" }
            val versions = IntArray(2)
            check(EGL14.eglInitialize(display, versions, 0, versions, 1)) { "EGL initialize failed" }
            val extensions = EGL14.eglQueryString(display, EGL14.EGL_EXTENSIONS).orEmpty().split(' ')
            val required = listOf("EGL_ANDROID_get_native_client_buffer", "EGL_ANDROID_image_native_buffer", "EGL_KHR_image_base")
            check(required.all(extensions::contains)) { "Required HardwareBuffer EGL extensions unavailable" }
            check(EGL14.eglBindAPI(EGL14.EGL_OPENGL_ES_API))
            val attrs = intArrayOf(
                EGL14.EGL_RENDERABLE_TYPE, 0x0040, EGL14.EGL_SURFACE_TYPE, EGL14.EGL_PBUFFER_BIT,
                EGL14.EGL_RED_SIZE, 8, EGL14.EGL_GREEN_SIZE, 8, EGL14.EGL_BLUE_SIZE, 8,
                EGL14.EGL_ALPHA_SIZE, 8, EGL14.EGL_NONE
            )
            val configs = arrayOfNulls<EGLConfig>(1)
            val count = IntArray(1)
            check(EGL14.eglChooseConfig(display, attrs, 0, configs, 0, 1, count, 0) && count[0] > 0)
            context = EGL14.eglCreateContext(display, configs[0], EGL14.EGL_NO_CONTEXT,
                intArrayOf(EGL14.EGL_CONTEXT_CLIENT_VERSION, 3, EGL14.EGL_NONE), 0)
            check(context != EGL14.EGL_NO_CONTEXT) { "GLES context creation failed" }
            surface = EGL14.eglCreatePbufferSurface(display, configs[0],
                intArrayOf(EGL14.EGL_WIDTH, 1, EGL14.EGL_HEIGHT, 1, EGL14.EGL_NONE), 0)
            check(surface != EGL14.EGL_NO_SURFACE)
            check(EGL14.eglMakeCurrent(display, surface, surface, context))
            val version = GLES31.glGetString(GLES31.GL_VERSION).orEmpty()
            check(version.contains("OpenGL ES 3.1") || version.contains("OpenGL ES 3.2")) { "GLES 3.1 required: $version" }

            image = EGLExt.eglCreateImageFromHardwareBuffer(display, buffer)
                ?: error("EGL rejected HardwareBuffer import")
            val ids = IntArray(1)
            GLES31.glGenTextures(1, ids, 0)
            texture = ids[0]
            GLES31.glBindTexture(GLES31.GL_TEXTURE_2D, texture)
            EGLExt.glEGLImageTargetTexture2DOES(GLES31.GL_TEXTURE_2D, image)
            checkGl("EGLImage texture binding")

            val fboIds = IntArray(1)
            GLES31.glGenFramebuffers(1, fboIds, 0)
            framebuffer = fboIds[0]
            GLES31.glBindFramebuffer(GLES31.GL_FRAMEBUFFER, framebuffer)
            GLES31.glFramebufferTexture2D(GLES31.GL_FRAMEBUFFER, GLES31.GL_COLOR_ATTACHMENT0,
                GLES31.GL_TEXTURE_2D, texture, 0)
            check(GLES31.glCheckFramebufferStatus(GLES31.GL_FRAMEBUFFER) == GLES31.GL_FRAMEBUFFER_COMPLETE) {
                "Imported buffer is not framebuffer complete"
            }

            program = createFillProgram()
            GLES31.glUseProgram(program)
            GLES31.glBindImageTexture(0, texture, 0, false, 0, GLES31.GL_WRITE_ONLY, GLES31.GL_RGBA8)
            GLES31.glDispatchCompute((width + 15) / 16, (height + 15) / 16, 1)
            GLES31.glMemoryBarrier(GLES31.GL_SHADER_IMAGE_ACCESS_BARRIER_BIT or GLES31.GL_FRAMEBUFFER_BARRIER_BIT)
            val pixel = ByteBuffer.allocateDirect(4)
            GLES31.glReadPixels(width / 2, height / 2, 1, 1, GLES31.GL_RGBA, GLES31.GL_UNSIGNED_BYTE, pixel)
            GLES31.glFinish()
            checkGl("GPU write/read")
            val rgba = (0..3).map { pixel.get(it).toInt() and 255 }
            check(rgba[0] in 63..65 && rgba[1] in 127..129 && rgba[2] in 190..192 && rgba[3] == 255) {
                "Unexpected GPU pixel: $rgba"
            }
            return "HARDWAREBUFFER → EGLIMAGE → GLES TEXTURE: PASS\n" +
                "Buffer: ${width}x$height RGBA_8888\nGLES: $version\nGPU-written pixel: $rgba\n\n" +
                "Proves allocation, EGL import, texture binding and compute access. CameraX import and zero-copy photo processing are not implemented yet."
        } finally {
            if (display != EGL14.EGL_NO_DISPLAY && context != EGL14.EGL_NO_CONTEXT) {
                EGL14.eglMakeCurrent(display, surface, surface, context)
                if (program != 0) GLES31.glDeleteProgram(program)
                if (framebuffer != 0) GLES31.glDeleteFramebuffers(1, intArrayOf(framebuffer), 0)
                if (texture != 0) GLES31.glDeleteTextures(1, intArrayOf(texture), 0)
                image?.let { EGLExt.eglDestroyImageKHR(display, it) }
                EGL14.eglMakeCurrent(display, EGL14.EGL_NO_SURFACE, EGL14.EGL_NO_SURFACE, EGL14.EGL_NO_CONTEXT)
                if (surface != EGL14.EGL_NO_SURFACE) EGL14.eglDestroySurface(display, surface)
                EGL14.eglDestroyContext(display, context)
                EGL14.eglTerminate(display)
            }
            buffer.close()
        }
    }

    private fun createFillProgram(): Int {
        val source = """#version 310 es
            layout(local_size_x=16, local_size_y=16) in;
            layout(rgba8, binding=0) writeonly uniform highp image2D uImage;
            void main() {
                ivec2 p = ivec2(gl_GlobalInvocationID.xy);
                ivec2 s = imageSize(uImage);
                if (p.x >= s.x || p.y >= s.y) return;
                imageStore(uImage, p, vec4(0.25, 0.5, 0.75, 1.0));
            }"""
        val shader = GLES31.glCreateShader(GLES31.GL_COMPUTE_SHADER)
        GLES31.glShaderSource(shader, source)
        GLES31.glCompileShader(shader)
        val status = IntArray(1)
        GLES31.glGetShaderiv(shader, GLES31.GL_COMPILE_STATUS, status, 0)
        check(status[0] == GLES31.GL_TRUE) { GLES31.glGetShaderInfoLog(shader) }
        val result = GLES31.glCreateProgram()
        GLES31.glAttachShader(result, shader)
        GLES31.glLinkProgram(result)
        GLES31.glGetProgramiv(result, GLES31.GL_LINK_STATUS, status, 0)
        GLES31.glDeleteShader(shader)
        check(status[0] == GLES31.GL_TRUE) { GLES31.glGetProgramInfoLog(result) }
        return result
    }

    private fun checkGl(stage: String) {
        val error = GLES31.glGetError()
        check(error == GLES31.GL_NO_ERROR) { "GL error 0x${error.toString(16)} at $stage" }
    }
}