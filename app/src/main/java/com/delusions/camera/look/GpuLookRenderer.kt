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
            uniform float spatialScale;
            half4 main(float2 p) {
                half4 c = sourceImage.eval(p);
                float radius = max(spatialScale, 0.25);
                if (p.x < radius || p.y < radius || p.x >= resolution.x * spatialScale - radius || p.y >= resolution.y * spatialScale - radius) {
                    return c;
                }
                float3 blur = (
                    sourceImage.eval(p + float2(-radius, 0.0)).rgb +
                    sourceImage.eval(p + float2(radius, 0.0)).rgb +
                    sourceImage.eval(p + float2(0.0, -radius)).rgb +
                    sourceImage.eval(p + float2(0.0, radius)).rgb
                ) * 0.25;
                float3 result = clamp(float3(c.rgb) + (float3(c.rgb) - blur) * $strength, 0.0, 1.0);
                return half4(half3(result), c.a);
            }
        """.trimIndent()
    }

    @RequiresApi(33)
    fun render(input: Bitmap, shaderSource: String, spatialScale: Float = 1f): Bitmap {
        val width = input.width
        val height = input.height
        require(width > 0 && height > 0) { "Invalid GPU input dimensions" }

        val shader = RuntimeShader(shaderSource).apply {
            val scale = spatialScale.coerceIn(0.25f, 32f)
            // AGSL coordinates are normalized to the live PreviewView-sized virtual canvas.
            setFloatUniform("resolution", width.toFloat() / scale, height.toFloat() / scale)
            if (shaderSource.contains("uniform float spatialScale;")) setFloatUniform("spatialScale", scale)
            if (shaderSource.contains("uniform float intensity;")) setFloatUniform("intensity", 1f)
        }
        val node = RenderNode("DELUSIONS_StillPhoto")
        node.setPosition(0, 0, width, height)
        node.setRenderEffect(RenderEffect.createRuntimeShaderEffect(shader, "sourceImage"))

        val canvas = node.beginRecording(width, height)
        canvas.drawBitmap(input, null, Rect(0, 0, width, height), Paint(Paint.FILTER_BITMAP_FLAG))
        node.endRecording()

        val usage = HardwareBuffer.USAGE_GPU_SAMPLED_IMAGE or HardwareBuffer.USAGE_GPU_COLOR_OUTPUT
        val reader = ImageReader.newInstance(width, height, PixelFormat.RGBA_8888, 2, usage)
        val renderer = HardwareRenderer()
        try {
            renderer.setSurface(reader.surface)
            renderer.setContentRoot(node)
            val result = renderer.createRenderRequest().setWaitForPresent(true).syncAndDraw()
            check(result == HardwareRenderer.SYNC_OK) { "GPU render failed: $result" }

            val image = reader.acquireNextImage() ?: error("GPU did not return an image")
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
        } finally {
            renderer.destroy()
            reader.close()
            node.discardDisplayList()
        }
    }
}
