package com.delusions.camera.nativeengine

import android.app.Activity
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Color
import android.os.Bundle
import android.view.ViewGroup
import android.widget.Button
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import com.delusions.camera.look.GpuLookRenderer
import com.delusions.camera.look.Look
import com.delusions.camera.preview.PreviewShaders
import java.nio.ByteBuffer
import java.util.concurrent.Executors
import kotlin.system.measureNanoTime

/**
 * Side-by-side benchmark using the actual production AGSL GREY shader and the Rust JNI GREY kernel.
 * The input is decoded once; both engines receive the same upright RGBA8 pixels.
 */
class EngineBenchmarkActivity : Activity() {
    private val worker = Executors.newSingleThreadExecutor()
    private var selected: android.net.Uri? = null
    private lateinit var choose: Button
    private lateinit var run: Button
    private lateinit var report: TextView

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        title = "DELUSIONS | ENGINE BENCH"
        choose = Button(this).apply {
            text = "CHOOSE TEST PHOTO"
            setOnClickListener {
                val intent = Intent(Intent.ACTION_OPEN_DOCUMENT).apply {
                    addCategory(Intent.CATEGORY_OPENABLE)
                    type = "image/*"
                }
                startActivityForResult(intent, REQUEST_PHOTO)
            }
        }
        run = Button(this).apply {
            text = "RUN AGSL vs RUST CPU"
            isEnabled = false
            setOnClickListener { runBenchmark() }
        }
        report = TextView(this).apply {
            textSize = 14f
            typeface = android.graphics.Typeface.MONOSPACE
            setPadding(20, 20, 20, 20)
            text = "DELUSIONS ENGINE BENCHMARK\n\nCONTROLLED GREY TEST\n\nOne decoded source → identical RGBA8 input → production AGSL vs Rust JNI.\n\n10 warm-up rounds · 30 measured rounds.\n\nGPU compute route will be added after this baseline is validated."
        }
        val content = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            addView(choose, params())
            addView(run, params())
            addView(report, params())
        }
        val scroll = ScrollView(this).apply { clipToPadding = false; addView(content) }
        ViewCompat.setOnApplyWindowInsetsListener(scroll) { v, insets ->
            val bars = insets.getInsets(WindowInsetsCompat.Type.systemBars())
            v.setPadding(v.paddingLeft, bars.top, v.paddingRight, bars.bottom)
            insets
        }
        setContentView(scroll)
        ViewCompat.requestApplyInsets(scroll)
    }

    private fun params() = LinearLayout.LayoutParams(
        ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT
    )

    @Deprecated("Uses platform document picker for API 26 compatibility")
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        if (requestCode == REQUEST_PHOTO && resultCode == RESULT_OK) {
            selected = data?.data
            run.isEnabled = selected != null
            report.text = if (selected != null) "PHOTO SELECTED\nReady for identical AGSL / Rust GREY benchmark." else "No photo selected."
        }
    }

    private fun runBenchmark() {
        val uri = selected ?: return
        choose.isEnabled = false
        run.isEnabled = false
        report.text = "Preparing identical RGBA8 input and running benchmark..."
        worker.execute {
            val result = runCatching { benchmark(uri) }
            runOnUiThread {
                choose.isEnabled = true
                run.isEnabled = selected != null
                report.text = result.getOrElse { "BENCHMARK FAILED: ${it.javaClass.simpleName}: ${it.message}" }
            }
        }
    }

    private fun benchmark(uri: android.net.Uri): String {
        val source = contentResolver.openInputStream(uri).use { stream ->
            requireNotNull(stream) { "Cannot open image" }
            BitmapFactory.decodeStream(stream, null, BitmapFactory.Options().apply {
                inPreferredConfig = Bitmap.Config.ARGB_8888
            })
        } ?: error("Decode failed")
        require(source.config == Bitmap.Config.ARGB_8888) { "Source must decode as RGBA-compatible ARGB_8888" }
        val width = source.width
        val height = source.height
        val pixels = Math.multiplyExact(width, height)
        require(pixels <= MAX_PIXELS) { "Image exceeds benchmark safety limit of 16 MP" }
        val argb = IntArray(pixels)
        source.getPixels(argb, 0, width, 0, 0, width, height)
        val rgba = ByteBuffer.allocateDirect(pixels * 4)
        for (p in argb) {
            rgba.put(Color.red(p).toByte())
            rgba.put(Color.green(p).toByte())
            rgba.put(Color.blue(p).toByte())
            rgba.put(Color.alpha(p).toByte())
        }
        rgba.position(0)
        val shader = PreviewShaders.build(Look.GREY, false)
        val agslTimes = ArrayList<Long>()
        val rustTimes = ArrayList<Long>()
        var agslResult: Bitmap? = null
        var rustResult: ByteBuffer? = null

        repeat(WARMUPS) {
            GpuLookRenderer.render(source, shader).recycle()
            val b = copyBuffer(rgba)
            check(NativePhotoEngine.nativeApplyGrey(b, width, height, width * 4) == 0) { "Rust warm-up failed" }
        }
        repeat(ROUNDS) {
            lateinit var rendered: Bitmap
            val agslNs = measureNanoTime { rendered = GpuLookRenderer.render(source, shader) }
            agslTimes += agslNs
            agslResult?.recycle()
            agslResult = rendered

            val rustBuffer = copyBuffer(rgba)
            val rustNs = measureNanoTime {
                check(NativePhotoEngine.nativeApplyGrey(rustBuffer, width, height, width * 4) == 0) {
                    "Rust GREY kernel failed"
                }
            }
            rustTimes += rustNs
            rustResult = rustBuffer
        }

        val out = IntArray(pixels)
        agslResult!!.getPixels(out, 0, width, 0, 0, width, height)
        val agslBytes = ByteBuffer.allocate(pixels * 4)
        for (p in out) {
            agslBytes.put(Color.red(p).toByte())
            agslBytes.put(Color.green(p).toByte())
            agslBytes.put(Color.blue(p).toByte())
            agslBytes.put(Color.alpha(p).toByte())
        }
        agslBytes.position(0)
        val rust = rustResult!!
        var maxDelta = 0
        var totalDelta = 0L
        var different = 0
        for (i in 0 until pixels) {
            val o = i * 4
            val delta = maxOf(
                kotlin.math.abs((agslBytes.get(o).toInt() and 255) - (rust.get(o).toInt() and 255)),
                kotlin.math.abs((agslBytes.get(o + 1).toInt() and 255) - (rust.get(o + 1).toInt() and 255)),
                kotlin.math.abs((agslBytes.get(o + 2).toInt() and 255) - (rust.get(o + 2).toInt() and 255)),
                kotlin.math.abs((agslBytes.get(o + 3).toInt() and 255) - (rust.get(o + 3).toInt() and 255))
            )
            maxDelta = maxOf(maxDelta, delta)
            totalDelta += delta
            if (delta > 1) different++
        }
        val agslMs = median(agslTimes) / 1_000_000.0
        val rustMs = median(rustTimes) / 1_000_000.0
        val meanDelta = totalDelta.toDouble() / pixels
        agslResult?.recycle()
        source.recycle()
        return buildString {
            appendLine("DELUSIONS ENGINE BENCHMARK")
            appendLine("CONTROLLED GREY · SAME SOURCE / SAME RGBA8")
            appendLine("$width x $height · ${pixels / 1_000_000.0} MP · ${pixels * 4 / 1024} KiB")
            appendLine("Warm-ups: $WARMUPS · measured rounds: $ROUNDS")
            appendLine()
            appendLine("PRODUCTION AGSL median: ${"%.2f".format(agslMs)} ms")
            appendLine("RUST JNI CPU median:    ${"%.2f".format(rustMs)} ms")
            appendLine("AGSL / Rust ratio:      ${"%.2f".format(agslMs / rustMs)}x")
            appendLine()
            appendLine("Max channel delta: $maxDelta")
            appendLine("Pixels delta > 1: $different / $pixels")
            appendLine("Mean max-channel delta: ${"%.4f".format(meanDelta)}")
            appendLine()
            appendLine("AGSL time includes production HardwareRenderer setup, GPU render and bitmap readback.")
            appendLine("Rust time measures the native kernel only; buffer copy is excluded.")
            appendLine("This is an engine-kernel comparison, not an end-to-end photo pipeline comparison.")
        }
    }

    private fun copyBuffer(source: ByteBuffer) = ByteBuffer.allocateDirect(source.capacity()).apply {
        put(source.duplicate().apply { position(0) })
        position(0)
    }

    private fun median(values: List<Long>) = values.sorted()[values.size / 2]

    override fun onDestroy() {
        worker.shutdownNow()
        super.onDestroy()
    }

    companion object {
        private const val REQUEST_PHOTO = 73
        private const val MAX_PIXELS = 16_000_000
        private const val WARMUPS = 10
        private const val ROUNDS = 30
    }
}
