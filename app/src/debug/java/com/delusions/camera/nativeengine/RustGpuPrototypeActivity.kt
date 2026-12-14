package com.delusions.camera.nativeengine

import android.app.Activity
import android.os.Bundle
import android.view.ViewGroup
import android.widget.Button
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import java.nio.ByteBuffer
import java.util.concurrent.Executors
import kotlin.math.abs
import kotlin.math.roundToInt
import kotlin.system.measureNanoTime

/** Debug-only, standalone benchmark entry point. Does not touch the camera pipeline. */
class RustGpuPrototypeActivity : Activity() {
    private val worker = Executors.newSingleThreadExecutor()
    private lateinit var output: TextView
    private lateinit var runButton: Button

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        title = "DELUSIONS | Rust GPU Prototype"
        output = TextView(this).apply {
            textSize = 13f
            typeface = android.graphics.Typeface.MONOSPACE
            text = "Experimental engine\n\nCPU Rust + GLES 3.1 texture benchmark.\nNo camera or production files are modified."
            setPadding(24, 20, 24, 20)
        }
        runButton = Button(this).apply {
            text = "RUN CPU / GPU COMPARISON"
            setOnClickListener { runBenchmark() }
        }
        val layout = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            addView(runButton, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
            addView(output, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
        }
        setContentView(ScrollView(this).apply { addView(layout) })
    }

    private fun runBenchmark() {
        runButton.isEnabled = false
        output.text = "Running 1024 x 1024 RGBA8 benchmark...\nKeep the app in foreground."
        worker.execute {
            val report = runCatching { executeBenchmark() }
                .getOrElse { "FAILED: ${it.javaClass.simpleName}: ${it.message}" }
            runOnUiThread {
                output.text = report
                runButton.isEnabled = true
            }
        }
    }

    private fun executeBenchmark(): String {
        val width = 1024
        val height = 1024
        val stride = width * 4
        val bytes = stride * height
        val source = ByteBuffer.allocateDirect(bytes)
        for (i in 0 until bytes step 4) {
            source.put(i, ((i / 4 * 13) % 192 + 32).toByte())
            source.put(i + 1, ((i / 4 * 7) % 160 + 48).toByte())
            source.put(i + 2, ((i / 4 * 3) % 128 + 64).toByte())
            source.put(i + 3, 255.toByte())
        }

        val kotlinBuffer = ByteBuffer.allocateDirect(bytes)
        kotlinBuffer.put(source.duplicate().apply { position(0) }).position(0)
        val kotlinNs = measureNanoTime {
            for (i in 0 until bytes step 4) {
                for (channel in 0..2) {
                    val value = kotlinBuffer.get(i + channel).toInt() and 0xff
                    kotlinBuffer.put(i + channel, (value * 1.5f).roundToInt().coerceIn(0, 255).toByte())
                }
            }
        }

        val rustBuffer = ByteBuffer.allocateDirect(bytes)
        rustBuffer.put(source.duplicate().apply { position(0) }).position(0)
        val rustNs = measureNanoTime {
            check(NativePhotoEngine.nativeApplyExposureTiled(rustBuffer, width, height, stride, 1.5f, 0) == 0) {
                "Rust JNI processing failed"
            }
        }

        var uploadNs = 0L
        var computeNs = 0L
        var readbackNs = 0L
        val gpuResult = GpuTextureSession(width, height).use { gpu ->
            uploadNs = measureNanoTime { gpu.upload(source) }
            computeNs = measureNanoTime {
                gpu.applyExposure(1.25f)
                gpu.applyExposure(1.2f)
            }
            lateinit var result: ByteBuffer
            readbackNs = measureNanoTime { result = gpu.readback() }
            result
        }

        var maxDiff = 0
        var differentPixels = 0
        for (i in 0 until bytes step 4) {
            var pixelDiff = 0
            for (channel in 0..3) {
                val a = rustBuffer.get(i + channel).toInt() and 0xff
                val b = gpuResult.get(i + channel).toInt() and 0xff
                val diff = abs(a - b)
                if (diff > pixelDiff) pixelDiff = diff
            }
            if (pixelDiff > 1) differentPixels++
            if (pixelDiff > maxDiff) maxDiff = pixelDiff
        }

        fun ms(ns: Long) = "%.2f ms".format(ns / 1_000_000.0)
        return buildString {
            appendLine("DELUSIONS RUST / GPU PROTOTYPE")
            appendLine("1024 x 1024 | RGBA8 | ${bytes / 1024} KiB per image buffer")
            appendLine()
            appendLine("Kotlin CPU:       ${ms(kotlinNs)}")
            appendLine("Rust tiled CPU:   ${ms(rustNs)}")
            appendLine("GPU upload:       ${ms(uploadNs)}")
            appendLine("GPU compute x2:   ${ms(computeNs)}")
            appendLine("GPU readback:     ${ms(readbackNs)}")
            appendLine()
            appendLine("GPU texture bytes: ${bytes / 1024} KiB")
            appendLine("Max channel delta: $maxDiff")
            appendLine("Pixels delta > 1:  $differentPixels")
            appendLine()
            appendLine("GPU upload + compute + readback are separated.")
            appendLine("GPU texture stays resident between its two compute passes.")
            appendLine("This is an isolated synthetic benchmark, not a camera test.")
        }
    }

    override fun onDestroy() {
        worker.shutdownNow()
        super.onDestroy()
    }
}
