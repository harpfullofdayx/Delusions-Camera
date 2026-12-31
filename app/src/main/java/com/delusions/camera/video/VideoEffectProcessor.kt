package com.delusions.camera.video

import android.graphics.*
import android.graphics.Matrix
import android.hardware.HardwareBuffer
import android.media.ImageReader
import android.opengl.*
import android.os.Handler
import android.os.HandlerThread
import android.view.Surface
import androidx.annotation.RequiresApi
import androidx.camera.core.CameraEffect
import androidx.camera.core.SurfaceOutput
import androidx.camera.core.SurfaceProcessor
import androidx.camera.core.SurfaceRequest
import com.delusions.camera.diagnostics.DebugLog
import com.delusions.camera.look.GpuLookRenderer
import com.delusions.camera.look.ImageAdjustments
import com.delusions.camera.look.Look
import com.delusions.camera.preview.PreviewShaders
import com.delusions.camera.segmentation.SegmentationTarget
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.concurrent.Executor
import java.util.concurrent.atomic.AtomicReference

/**
 * Applies the live Look / adjustments / ML Kit region to the VideoCapture stream only.
 * Per frame: camera -> OES texture (GL applies CameraX crop + rotation) -> RGBA HardwareBuffer
 * -> same AGSL as the preview -> encoder surface. False Color is monitor-only and never recorded.
 * All state below is confined to [thread].
 */
@RequiresApi(33)
class VideoEffectProcessor : SurfaceProcessor {
    private val thread = HandlerThread("DELUSIONS_VideoFx").apply { start() }
    private val handler = Handler(thread.looper)
    private val executor = Executor { handler.post(it) }

    val effect: CameraEffect = VideoEffect(executor, this) { error ->
        DebugLog.error("VIDEO", "CameraEffect error: ${error.message}")
    }

    private class VideoEffect(
        executor: Executor,
        processor: SurfaceProcessor,
        onError: (Throwable) -> Unit
    ) : CameraEffect(CameraEffect.VIDEO_CAPTURE, executor, processor, { onError(it) })

    private data class Settings(
        val source: String?,
        val sharpness: Float,
        val target: SegmentationTarget,
        val referenceWidth: Int,
        val referenceHeight: Int
    )

    private var settings = Settings(null, 0f, SegmentationTarget.NONE, 0, 0)
    private var mask: Bitmap? = null
    private var maskSensorToAnalysis: Matrix? = null
    private data class PendingMask(val bitmap: Bitmap?, val sensorTransform: Matrix?)
    // Producers overwrite this slot; the render thread consumes only the newest mask.
    private val pendingMask = AtomicReference<PendingMask?>(null)
    private var dirty = true
    private var renderEffect: RenderEffect? = null

    fun update(
        look: Look,
        adjustments: ImageAdjustments,
        target: SegmentationTarget,
        referenceWidth: Int,
        referenceHeight: Int
    ) {
        val active = look != Look.NONE || !adjustments.isDefault || target != SegmentationTarget.NONE
        val source = if (active) {
            PreviewShaders.build(look, false, adjustments, target != SegmentationTarget.NONE)
        } else null
        handler.post {
            settings = Settings(source, adjustments.sharpness, target, referenceWidth, referenceHeight)
            dirty = true
        }
    }

    /** Raw ImageAnalysis-space mask plus its sensor transform, independent of preview aspect ratio. */
    fun setMask(value: Bitmap?, sensorToAnalysis: Matrix?) {
        // Do not enqueue one handler task per inference result. If rendering falls behind,
        // queued tasks would replay stale masks and make the subject appear to lag.
        pendingMask.set(PendingMask(value, sensorToAnalysis?.let(::Matrix)))
    }

    // ---- EGL ----
    private var display: EGLDisplay = EGL14.EGL_NO_DISPLAY
    private var context: EGLContext = EGL14.EGL_NO_CONTEXT
    private var config: EGLConfig? = null
    private var idleSurface: EGLSurface = EGL14.EGL_NO_SURFACE
    private var program = 0

    private fun ensureGl() {
        if (context != EGL14.EGL_NO_CONTEXT) return
        display = EGL14.eglGetDisplay(EGL14.EGL_DEFAULT_DISPLAY)
        val version = IntArray(2)
        check(EGL14.eglInitialize(display, version, 0, version, 1)) { "EGL init failed" }
        val attributes = intArrayOf(
            EGL14.EGL_RED_SIZE, 8, EGL14.EGL_GREEN_SIZE, 8, EGL14.EGL_BLUE_SIZE, 8, EGL14.EGL_ALPHA_SIZE, 8,
            EGL14.EGL_RENDERABLE_TYPE, EGL14.EGL_OPENGL_ES2_BIT,
            EGL14.EGL_SURFACE_TYPE, EGL14.EGL_WINDOW_BIT or EGL14.EGL_PBUFFER_BIT,
            EGL14.EGL_NONE
        )
        val configs = arrayOfNulls<EGLConfig>(1)
        val count = IntArray(1)
        check(EGL14.eglChooseConfig(display, attributes, 0, configs, 0, 1, count, 0) && count[0] > 0) { "No EGL config" }
        config = configs[0]
        context = EGL14.eglCreateContext(display, config, EGL14.EGL_NO_CONTEXT,
            intArrayOf(EGL14.EGL_CONTEXT_CLIENT_VERSION, 2, EGL14.EGL_NONE), 0)
        idleSurface = EGL14.eglCreatePbufferSurface(display, config,
            intArrayOf(EGL14.EGL_WIDTH, 1, EGL14.EGL_HEIGHT, 1, EGL14.EGL_NONE), 0)
        makeCurrent(idleSurface)
        program = GLES20.glCreateProgram()
        listOf(GLES20.GL_VERTEX_SHADER to VERTEX, GLES20.GL_FRAGMENT_SHADER to FRAGMENT).forEach { (type, code) ->
            val shader = GLES20.glCreateShader(type)
            GLES20.glShaderSource(shader, code)
            GLES20.glCompileShader(shader)
            GLES20.glAttachShader(program, shader)
            GLES20.glDeleteShader(shader)
        }
        GLES20.glLinkProgram(program)
        val status = IntArray(1)
        GLES20.glGetProgramiv(program, GLES20.GL_LINK_STATUS, status, 0)
        check(status[0] == GLES20.GL_TRUE) { "GL link failed" }
    }

    private fun makeCurrent(surface: EGLSurface) {
        check(EGL14.eglMakeCurrent(display, surface, surface, context)) { "eglMakeCurrent failed" }
    }

    // ---- input ----
    private class Input(val texture: Int, val surfaceTexture: SurfaceTexture, val surface: Surface)
    private var input: Input? = null

    override fun onInputSurface(request: SurfaceRequest) {
        try {
            ensureGl()
            makeCurrent(idleSurface)
            val ids = IntArray(1)
            GLES20.glGenTextures(1, ids, 0)
            GLES20.glBindTexture(GLES11Ext.GL_TEXTURE_EXTERNAL_OES, ids[0])
            listOf(
                GLES20.GL_TEXTURE_MIN_FILTER to GLES20.GL_LINEAR,
                GLES20.GL_TEXTURE_MAG_FILTER to GLES20.GL_LINEAR,
                GLES20.GL_TEXTURE_WRAP_S to GLES20.GL_CLAMP_TO_EDGE,
                GLES20.GL_TEXTURE_WRAP_T to GLES20.GL_CLAMP_TO_EDGE
            ).forEach { GLES20.glTexParameteri(GLES11Ext.GL_TEXTURE_EXTERNAL_OES, it.first, it.second) }
            val surfaceTexture = SurfaceTexture(ids[0])
            surfaceTexture.setDefaultBufferSize(request.resolution.width, request.resolution.height)
            val next = Input(ids[0], surfaceTexture, Surface(surfaceTexture))
            input = next
            surfaceTexture.setOnFrameAvailableListener({ onFrame(next) }, handler)
            request.provideSurface(next.surface, executor) {
                next.surfaceTexture.setOnFrameAvailableListener(null)
                next.surface.release()
                next.surfaceTexture.release()
                if (context != EGL14.EGL_NO_CONTEXT) {
                    makeCurrent(idleSurface)
                    GLES20.glDeleteTextures(1, intArrayOf(next.texture), 0)
                }
                if (input === next) input = null
            }
        } catch (error: Exception) {
            DebugLog.exception("VIDEO", "Video input setup failed", error)
            request.willNotProvideSurface()
        }
    }

    // ---- output ----
    private class Output(
        val owner: SurfaceOutput,
        val width: Int,
        val height: Int,
        val reader: ImageReader,
        val window: EGLSurface,
        val renderer: HardwareRenderer,
        val node: RenderNode
    )
    private var output: Output? = null

    override fun onOutputSurface(surfaceOutput: SurfaceOutput) {
        try {
            ensureGl()
            releaseOutput()
            val target = surfaceOutput.getSurface(executor) {
                if (output?.owner === surfaceOutput) releaseOutput() else surfaceOutput.close()
            }
            val width = surfaceOutput.size.width
            val height = surfaceOutput.size.height
            val reader = ImageReader.newInstance(width, height, PixelFormat.RGBA_8888, 3,
                HardwareBuffer.USAGE_GPU_SAMPLED_IMAGE or HardwareBuffer.USAGE_GPU_COLOR_OUTPUT)
            val window = EGL14.eglCreateWindowSurface(display, config, reader.surface, intArrayOf(EGL14.EGL_NONE), 0)
            val node = RenderNode("DELUSIONS_Video").apply { setPosition(0, 0, width, height) }
            val renderer = HardwareRenderer().apply {
                setSurface(target)
                setContentRoot(node)
            }
            val next = Output(surfaceOutput, width, height, reader, window, renderer, node)
            output = next
            dirty = true
            reader.setOnImageAvailableListener({ render(next) }, handler)
        } catch (error: Exception) {
            DebugLog.exception("VIDEO", "Video output setup failed", error)
            surfaceOutput.close()
        }
    }

    private fun releaseOutput() {
        val old = output ?: return
        output = null
        old.reader.setOnImageAvailableListener(null, null)
        old.renderer.destroy()
        old.node.discardDisplayList()
        makeCurrent(idleSurface)
        EGL14.eglDestroySurface(display, old.window)
        old.reader.close()
        old.owner.close()
    }

    // ---- frames ----
    private val textureMatrix = FloatArray(16)
    private val outputMatrix = FloatArray(16)
    private val quad = ByteBuffer.allocateDirect(64).order(ByteOrder.nativeOrder()).asFloatBuffer().apply {
        // x, y, u, v
        put(floatArrayOf(-1f, -1f, 0f, 0f, 1f, -1f, 1f, 0f, -1f, 1f, 0f, 1f, 1f, 1f, 1f, 1f))
    }

    private fun onFrame(source: Input) {
        if (input !== source) return
        try {
            val out = output
            makeCurrent(out?.window ?: idleSurface)
            source.surfaceTexture.updateTexImage()
            if (out == null) return
            source.surfaceTexture.getTransformMatrix(textureMatrix)
            out.owner.updateTransformMatrix(outputMatrix, textureMatrix)

            GLES20.glViewport(0, 0, out.width, out.height)
            GLES20.glUseProgram(program)
            GLES20.glActiveTexture(GLES20.GL_TEXTURE0)
            GLES20.glBindTexture(GLES11Ext.GL_TEXTURE_EXTERNAL_OES, source.texture)
            val position = GLES20.glGetAttribLocation(program, "position")
            val coordinate = GLES20.glGetAttribLocation(program, "coordinate")
            quad.position(0)
            GLES20.glVertexAttribPointer(position, 2, GLES20.GL_FLOAT, false, 16, quad)
            GLES20.glEnableVertexAttribArray(position)
            quad.position(2)
            GLES20.glVertexAttribPointer(coordinate, 2, GLES20.GL_FLOAT, false, 16, quad)
            GLES20.glEnableVertexAttribArray(coordinate)
            GLES20.glUniformMatrix4fv(GLES20.glGetUniformLocation(program, "transform"), 1, false, outputMatrix, 0)
            GLES20.glDrawArrays(GLES20.GL_TRIANGLE_STRIP, 0, 4)
            EGL14.eglSwapBuffers(display, out.window)
        } catch (error: Exception) {
            DebugLog.exception("VIDEO", "Video frame input failed", error)
        }
    }

    private fun render(out: Output) {
        if (output !== out) return
        try {
            val image = out.reader.acquireLatestImage() ?: return
            image.use {
                it.fence.awaitForever()
                val buffer = it.hardwareBuffer ?: return
                try {
                    // Consume only the most recent completed segmentation result for this
                    // output frame. Intermediate masks are intentionally dropped.
                    pendingMask.getAndSet(null)?.let { latest ->
                        mask = latest.bitmap
                        maskSensorToAnalysis = latest.sensorTransform
                        dirty = true
                    }
                    val bitmap = Bitmap.wrapHardwareBuffer(buffer, ColorSpace.get(ColorSpace.Named.SRGB)) ?: return
                    if (dirty) rebuildEffect(out)
                    out.node.setRenderEffect(renderEffect)
                    val canvas = out.node.beginRecording()
                    canvas.drawBitmap(bitmap, 0f, 0f, null)
                    out.node.endRecording()
                    out.renderer.createRenderRequest().setWaitForPresent(true).syncAndDraw()
                } finally {
                    buffer.close()
                }
            }
        } catch (error: Exception) {
            DebugLog.exception("VIDEO", "Video frame render failed", error)
        }
    }

    private fun rebuildEffect(out: Output) {
        dirty = false
        renderEffect = null
        val current = settings
        val source = current.source ?: return
        val currentMask = mask
        val sensorToAnalysis = maskSensorToAnalysis
        // A region was requested but no registered mask is ready: keep the clean frame.
        if (current.target != SegmentationTarget.NONE &&
            (currentMask == null || sensorToAnalysis == null)) return

        val scale = if (current.referenceWidth > 0 && current.referenceHeight > 0) {
            (minOf(out.width, out.height).toFloat() / minOf(current.referenceWidth, current.referenceHeight))
                .coerceIn(0.25f, 32f)
        } else 1f
        val virtualWidth = out.width / scale
        val virtualHeight = out.height / scale

        val shader = RuntimeShader(source)
        shader.setFloatUniform("resolution", virtualWidth, virtualHeight)
        shader.setFloatUniform("spatialScale", scale)
        if (source.contains("uniform float intensity;")) shader.setFloatUniform("intensity", 1f)
        if (current.target != SegmentationTarget.NONE && currentMask != null &&
            sensorToAnalysis != null) {
            // The mask is already rasterized in raw ImageAnalysis buffer coordinates.
            // Map it directly through CameraX's sensor transforms into the actual
            // VIDEO_CAPTURE output. This avoids stretching a portrait PreviewView bitmap
            // into a landscape recording surface.
            val sensorToEffect = out.owner.getSensorToBufferTransform()
            val analysisToEffect = Matrix()
            if (!sensorToAnalysis.invert(analysisToEffect)) return
            analysisToEffect.postConcat(sensorToEffect)

            // RuntimeShader samples maskImage in virtual output coordinates.
            val physicalToVirtual = Matrix().apply { setScale(1f / scale, 1f / scale) }
            val analysisToVirtual = Matrix().apply {
                setConcat(physicalToVirtual, analysisToEffect)
            }
            // ML Kit's video analysis orientation is quarter-turned relative to the
            // landscape VideoCapture surface on this path. Rotate the mapped mask
            // clockwise around the output centre so the person mask occupies the
            // same upright region as the photo-mode result instead of being displaced
            // toward the right edge of the recording.
            val videoOrientationCorrection = Matrix().apply {
                setRotate(90f, virtualWidth * 0.5f, virtualHeight * 0.5f)
            }
            val maskToVirtual = Matrix().apply {
                setConcat(videoOrientationCorrection, analysisToVirtual)
            }
            // Shader local matrices describe the bitmap's local-to-canvas transform.
            val maskShader = BitmapShader(currentMask, Shader.TileMode.CLAMP, Shader.TileMode.CLAMP)
            maskShader.setLocalMatrix(maskToVirtual)
            shader.setInputShader("maskImage", maskShader)
            shader.setFloatUniform("maskInvert", if (current.target == SegmentationTarget.BACKGROUND) 1f else 0f)
        }
        var result = RenderEffect.createRuntimeShaderEffect(shader, "sourceImage")
        if (current.sharpness > 0f) {
            val sharpen = RuntimeShader(GpuLookRenderer.sharpenShader(current.sharpness))
            sharpen.setFloatUniform("resolution", virtualWidth, virtualHeight)
            sharpen.setFloatUniform("spatialScale", scale)
            result = RenderEffect.createChainEffect(
                RenderEffect.createRuntimeShaderEffect(sharpen, "sourceImage"), result)
        }
        renderEffect = result
    }

    fun release() {
        // Delayed so CameraX can deliver its surface-release callbacks after unbind.
        handler.postDelayed({
            releaseOutput()
            if (context != EGL14.EGL_NO_CONTEXT) {
                EGL14.eglMakeCurrent(display, EGL14.EGL_NO_SURFACE, EGL14.EGL_NO_SURFACE, EGL14.EGL_NO_CONTEXT)
                EGL14.eglDestroySurface(display, idleSurface)
                EGL14.eglDestroyContext(display, context)
                EGL14.eglReleaseThread()
                context = EGL14.EGL_NO_CONTEXT
            }
            thread.quitSafely()
        }, 750)
    }

    private companion object {
        const val VERTEX = """
            attribute vec4 position;
            attribute vec4 coordinate;
            uniform mat4 transform;
            varying vec2 uv;
            void main() { gl_Position = position; uv = (transform * coordinate).xy; }
        """
        const val FRAGMENT = """#extension GL_OES_EGL_image_external : require
            precision mediump float;
            uniform samplerExternalOES frame;
            varying vec2 uv;
            void main() { gl_FragColor = texture2D(frame, uv); }
        """
    }
}
