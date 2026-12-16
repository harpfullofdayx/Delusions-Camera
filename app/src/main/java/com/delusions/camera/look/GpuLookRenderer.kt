package com.delusions.camera.look

import android.graphics.Bitmap
import android.graphics.ColorSpace
import android.graphics.HardwareRenderer
import android.graphics.Paint
import android.graphics.Rect
import android.graphics.RenderEffect
import android.graphics.RenderNode
import android.graphics.RuntimeShader
import android.hardware.HardwareBuffer
import android.media.Image
import android.media.ImageReader
import android.os.Build
import android.graphics.PixelFormat
import androidx.annotation.RequiresApi

/**
 * Still-photo AGSL renderer. The Look math executes in Android's GPU pipeline;
 * decoding, EXIF, GPU readback and encoding remain ordinary platform work.
 */
internal object GpuLookRenderer {
    fun isSupported(): Boolean = Build.VERSION.SDK_INT >= 33

    fun sharpenShader(amount: Float): String {
        val strength = amount.coerceIn(0f, 1f) * 0.8f
        return """
            uniform shader sourceImage;
            uniform float2 resolution;
            half4 main(float2 p) {
                half4 c = sourceImage.eval(p);
                if (p.x < 1.0 || p.y < 1.0 || p.x >= resolution.x - 1.0 || p.y >= resolution.y - 1.0) {
                    return c;
                }
                float3 blur = (
                    sourceImage.eval(p + float2(-1.0, 0.0)).rgb +
                    sourceImage.eval(p + float2(1.0, 0.0)).rgb +
                    sourceImage.eval(p + float2(0.0, -1.0)).rgb +
                    sourceImage.eval(p + float2(0.0, 1.0)).rgb
                ) * 0.25;
                float3 result = clamp(float3(c.rgb) + (float3(c.rgb) - blur) * $strength, 0.0, 1.0);
                return half4(half3(result), c.a);
            }
        """.trimIndent()
    }

    @RequiresApi(33)
    fun render(input: Bitmap, shaderSource: String, spatialScale: Float = 1f): Bitmap {
        return Session(input, shaderSource, spatialScale).use { it.render() }
    }

    /**
     * Reusable source-to-HardwareBuffer upload session. It draws the decoded
     * Bitmap into ImageReader-owned GPU buffers without applying a Look.
     */
    @RequiresApi(29)
    internal class HardwareBufferSourceSession(input: Bitmap) : AutoCloseable {
        private val width = input.width
        private val height = input.height
        private val node: RenderNode
        private val reader: ImageReader
        private val renderer: HardwareRenderer
        private var closed = false

        init {
            require(width > 0 && height > 0) { "Invalid HardwareBuffer input dimensions" }
            node = RenderNode("DELUSIONS_HardwareBufferSource").apply {
                setPosition(0, 0, width, height)
                val canvas = beginRecording(width, height)
                canvas.drawBitmap(input, null, Rect(0, 0, width, height), Paint(Paint.FILTER_BITMAP_FLAG))
                endRecording()
            }
            val usage = HardwareBuffer.USAGE_GPU_SAMPLED_IMAGE or HardwareBuffer.USAGE_GPU_COLOR_OUTPUT
            reader = ImageReader.newInstance(
                width,
                height,
                PixelFormat.RGBA_8888,
                3,
                usage or HardwareBuffer.USAGE_CPU_READ_OFTEN
            )
            renderer = HardwareRenderer().apply {
                setSurface(reader.surface)
                setContentRoot(node)
            }
        }

        fun render(): Image {
            check(!closed) { "HardwareBuffer source session is closed" }
            val result = renderer.createRenderRequest().setWaitForPresent(true).syncAndDraw()
            check(result == HardwareRenderer.SYNC_OK) { "HardwareBuffer source render failed: $result" }
            return reader.acquireLatestImage() ?: error("HardwareBuffer source produced no image")
        }

        override fun close() {
            if (closed) return
            closed = true
            renderer.destroy()
            reader.close()
            node.discardDisplayList()
        }
    }

    /**
     * Reusable still-photo AGSL session. The RenderNode, RuntimeShader,
     * HardwareRenderer and ImageReader survive across frames; only the output
     * Image/Bitmap copy is produced per render.
     */
    @RequiresApi(33)
    internal class Session(
        input: Bitmap,
        shaderSource: String,
        spatialScale: Float = 1f
    ) : AutoCloseable {
        private val width = input.width
        private val height = input.height
        private val node: RenderNode
        private val reader: ImageReader
        private val renderer: HardwareRenderer
        private var closed = false

        init {
            require(width > 0 && height > 0) { "Invalid GPU input dimensions" }
            val shader = RuntimeShader(shaderSource).apply {
                setFloatUniform("resolution", width.toFloat(), height.toFloat())
                if (shaderSource.contains("uniform float spatialScale;")) {
                    setFloatUniform("spatialScale", spatialScale.coerceIn(0.25f, 32f))
                }
            }
            node = RenderNode("DELUSIONS_StillPhoto").apply {
                setPosition(0, 0, width, height)
                setRenderEffect(RenderEffect.createRuntimeShaderEffect(shader, "sourceImage"))
                val canvas = beginRecording(width, height)
                canvas.drawBitmap(input, null, Rect(0, 0, width, height), Paint(Paint.FILTER_BITMAP_FLAG))
                endRecording()
            }

            val usage = HardwareBuffer.USAGE_GPU_SAMPLED_IMAGE or HardwareBuffer.USAGE_GPU_COLOR_OUTPUT
            reader = ImageReader.newInstance(
                width,
                height,
                PixelFormat.RGBA_8888,
                3,
                usage or HardwareBuffer.USAGE_CPU_READ_OFTEN
            )
            renderer = HardwareRenderer().apply {
                setSurface(reader.surface)
                setContentRoot(node)
            }
        }

        fun render(): Bitmap {
            check(!closed) { "AGSL session is closed" }
            val result = renderer.createRenderRequest().setWaitForPresent(true).syncAndDraw()
            check(result == HardwareRenderer.SYNC_OK) { "GPU render failed: $result" }

            val image = reader.acquireLatestImage() ?: error("GPU did not return an image")
            image.use {
                val hardwareBuffer = it.hardwareBuffer ?: error("GPU image has no HardwareBuffer")
                try {
                    val hardwareBitmap = Bitmap.wrapHardwareBuffer(
                        hardwareBuffer,
                        ColorSpace.get(ColorSpace.Named.SRGB)
                    ) ?: error("Could not wrap GPU image")
                    return hardwareBitmap.copy(Bitmap.Config.ARGB_8888, true)
                        ?: error("Could not copy GPU image into a mutable bitmap")
                } finally {
                    hardwareBuffer.close()
                }
            }
        }

        override fun close() {
            if (closed) return
            closed = true
            renderer.destroy()
            reader.close()
            node.discardDisplayList()
        }
    }
}
