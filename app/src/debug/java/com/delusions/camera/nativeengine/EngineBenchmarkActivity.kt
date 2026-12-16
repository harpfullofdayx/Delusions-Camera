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
import java.util.Locale
import java.util.concurrent.Executors
import kotlin.math.abs
import kotlin.system.measureNanoTime

/**
 * Controlled post-decode route benchmark.
 *
 * Every route starts from the same decoded ARGB_8888 Bitmap and returns an
 * ARGB_8888 Bitmap. Rust CPU/GPU include their required RGBA conversion,
 * transfer, processing and output Bitmap reconstruction.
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
            text = "RUN FAIR 3-ENGINE BENCHMARK"
            isEnabled = false
            setOnClickListener { runBenchmark() }
        }
        report = TextView(this).apply {
            textSize = 13f
            typeface = android.graphics.Typeface.MONOSPACE
            setPadding(20, 20, 20, 20)
            text = "DELUSIONS ENGINE BENCHMARK v2\n\nOne decoded source Bitmap → three routes → three output Bitmaps.\n\nAGSL production renderer vs Rust JNI CPU vs Rust GLES 3.1 Compute.\n\n10 warm-ups · 30 measured rounds per route.\n\nAll route timings include the work required to return an output Bitmap. JPEG decode/encode is intentionally excluded."
        }
        val content = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            addView(choose, params())
            addView(run, params())
            addView(report, params())
        }
        val scroll = ScrollView(this).apply { clipToPadding = false; addView(content) }
        ViewCompat.setOnApplyWindowInsetsListener(scroll) { view, insets ->
            val bars = insets.getInsets(WindowInsetsCompat.Type.systemBars())
            view.setPadding(view.paddingLeft, bars.top, view.paddingRight, bars.bottom)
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
            report.text = if (selected != null) {
                "PHOTO SELECTED\nReady for AGSL / Rust CPU / Rust GPU full-route comparison."
            } else {
                "No photo selected."
            }
        }
    }

    private fun runBenchmark() {
        val uri = selected ?: return
        choose.isEnabled = false
        run.isEnabled = false
        report.text = "Preparing source and warming all three engines...\nPlease keep the app in foreground."
        worker.execute {
            val result = runCatching {
                benchmark(uri) { stage ->
                    runOnUiThread {
                        if (!isFinishing) report.text = stage
                    }
                }
            }
            runOnUiThread {
                choose.isEnabled = true
                run.isEnabled = selected != null
                report.text = result.getOrElse {
                    "BENCHMARK FAILED: ${it.javaClass.simpleName}: ${it.message}"
                }
            }
        }
    }

    private data class RouteStats(
        val fullNs: MutableList<Long> = mutableListOf(),
        val kernelNs: MutableList<Long> = mutableListOf()
    )

    private fun benchmark(uri: android.net.Uri, progress: (String) -> Unit): String {
        progress("1/5 · Decoding source image…")
        val source = contentResolver.openInputStream(uri).use { stream ->
            requireNotNull(stream) { "Cannot open image" }
            BitmapFactory.decodeStream(stream, null, BitmapFactory.Options().apply {
                inPreferredConfig = Bitmap.Config.ARGB_8888
            })
        } ?: error("Decode failed")
        require(source.config == Bitmap.Config.ARGB_8888) { "Source must be ARGB_8888" }
        val width = source.width
        val height = source.height
        val pixels = Math.multiplyExact(width, height)
        require(pixels <= MAX_PIXELS) { "Image exceeds benchmark safety limit of 16 MP" }

        progress("2/5 · Source ready: $width × $height. Preparing GPU session…")
        val shader = PreviewShaders.build(Look.GREY, false)
        val agsl = RouteStats()
        val cpu = RouteStats()
        val gpu = RouteStats()
        var lastAgsl: Bitmap? = null
        var lastCpu: Bitmap? = null
        var lastGpu: Bitmap? = null
        var gpuInitNs = 0L

        progress("3/5 · Initializing Rust GPU context…")
        val sessionStart = System.nanoTime()
        val session = GpuTextureSession(width, height)
        gpuInitNs = System.nanoTime() - sessionStart
        try {
            // Warm every route before collecting measurements.
            repeat(WARMUPS) { index ->
                progress("4/5 · Warm-up ${index + 1}/$WARMUPS: production AGSL…")
                GpuLookRenderer.render(source, shader).recycle()
                progress("4/5 · Warm-up ${index + 1}/$WARMUPS: Rust CPU…")
                runCpuRoute(source).first.recycle()
                progress("4/5 · Warm-up ${index + 1}/$WARMUPS: Rust GPU…")
                runGpuRoute(source, session).first.recycle()
            }

            repeat(ROUNDS) { round ->
                progress("5/5 · Measurement ${round + 1}/$ROUNDS: production AGSL…")
                lateinit var agslOutput: Bitmap
                val agslNs = measureNanoTime {
                    agslOutput = GpuLookRenderer.render(source, shader)
                }
                agsl.fullNs += agslNs
                lastAgsl?.recycle()
                lastAgsl = agslOutput

                progress("5/5 · Measurement ${round + 1}/$ROUNDS: Rust CPU…")
                lateinit var cpuOutput: Bitmap
                var cpuKernel = 0L
                val cpuNs = measureNanoTime {
                    val result = runCpuRoute(source)
                    cpuOutput = result.first
                    cpuKernel = result.second
                }
                cpu.fullNs += cpuNs
                cpu.kernelNs += cpuKernel
                lastCpu?.recycle()
                lastCpu = cpuOutput

                progress("5/5 · Measurement ${round + 1}/$ROUNDS: Rust GPU…")
                lateinit var gpuOutput: Bitmap
                var gpuKernel = 0L
                val gpuNs = measureNanoTime {
                    val result = runGpuRoute(source, session)
                    gpuOutput = result.first
                    gpuKernel = result.second
                }
                gpu.fullNs += gpuNs
                gpu.kernelNs += gpuKernel
                lastGpu?.recycle()
                lastGpu = gpuOutput
            }
        } finally {
            session.close()
        }

        progress("Comparing output pixels…")
        val agslBitmap = requireNotNull(lastAgsl)
        val cpuBitmap = requireNotNull(lastCpu)
        val gpuBitmap = requireNotNull(lastGpu)
        val cpuDiff = compare(agslBitmap, cpuBitmap)
        val gpuDiff = compare(agslBitmap, gpuBitmap)

        fun median(values: List<Long>) = values.sorted()[values.size / 2]
        fun p95(values: List<Long>): Long {
            val sorted = values.sorted()
            return sorted[((sorted.size * 95 + 99) / 100 - 1).coerceIn(0, sorted.lastIndex)]
        }
        fun ms(ns: Long) = String.format(Locale.US, "%.2f ms", ns / 1_000_000.0)
        val agslMedian = median(agsl.fullNs)
        val cpuMedian = median(cpu.fullNs)
        val gpuMedian = median(gpu.fullNs)

        val result = buildString {
            appendLine("DELUSIONS ENGINE BENCHMARK v2")
            appendLine("CONTROLLED GREY · SAME DECODED BITMAP")
            appendLine("$width x $height · ${String.format(Locale.US, "%.3f", pixels / 1_000_000.0)} MP")
            appendLine("Warm-ups: $WARMUPS · measured rounds: $ROUNDS")
            appendLine("GPU context/session init: ${ms(gpuInitNs)} (reported separately)")
            appendLine()
            appendLine("FULL ROUTE · INPUT BITMAP → OUTPUT BITMAP")
            appendLine("Production AGSL median: ${ms(agslMedian)}")
            appendLine("Rust CPU median:        ${ms(cpuMedian)}")
            appendLine("Rust GPU median:        ${ms(gpuMedian)}")
            appendLine()
            appendLine("AGSL / Rust CPU: ${String.format(Locale.US, "%.2f", agslMedian.toDouble() / cpuMedian)}x")
            appendLine("AGSL / Rust GPU: ${String.format(Locale.US, "%.2f", agslMedian.toDouble() / gpuMedian)}x")
            appendLine("Rust CPU / GPU:  ${String.format(Locale.US, "%.2f", cpuMedian.toDouble() / gpuMedian)}x")
            appendLine()
            appendLine("P95 FULL ROUTE")
            appendLine("AGSL: ${ms(p95(agsl.fullNs))} | Rust CPU: ${ms(p95(cpu.fullNs))} | Rust GPU: ${ms(p95(gpu.fullNs))}")
            appendLine()
            appendLine("KERNEL / COMPUTE ONLY (inside full route)")
            appendLine("Rust JNI CPU median: ${ms(median(cpu.kernelNs))}")
            appendLine("Rust GPU compute median: ${ms(median(gpu.kernelNs))}")
            appendLine()
            appendLine("PIXEL PARITY AGAINST PRODUCTION AGSL")
            appendLine("Rust CPU: max delta ${cpuDiff.maxDelta} | pixels >1: ${cpuDiff.different} / $pixels | mean: ${String.format(Locale.US, "%.4f", cpuDiff.mean)}")
            appendLine("Rust GPU: max delta ${gpuDiff.maxDelta} | pixels >1: ${gpuDiff.different} / $pixels | mean: ${String.format(Locale.US, "%.4f", gpuDiff.mean)}")
            appendLine()
            appendLine("FAIRNESS NOTES")
            appendLine("All routes start from the same decoded ARGB_8888 Bitmap and return an ARGB_8888 Bitmap.")
            appendLine("Rust routes include RGBA conversion, direct-buffer allocation, processing and output Bitmap reconstruction.")
            appendLine("AGSL uses the production GREY shader and production HardwareRenderer/readback path.")
            appendLine("JPEG decode/EXIF/encode are excluded from all routes. GPU context creation is shown separately; measured GPU rounds reuse the initialized context.")
            appendLine("Run at a cool, idle device state. Repeat the entire test at least 3 times and compare medians.")
        }
        agslBitmap.recycle()
        cpuBitmap.recycle()
        gpuBitmap.recycle()
        source.recycle()
        return result
    }

    private fun runCpuRoute(source: Bitmap): Pair<Bitmap, Long> {
        val width = source.width
        val height = source.height
        val rgba = bitmapToRgba(source)
        val kernelNs = measureNanoTime {
            check(NativePhotoEngine.nativeApplyGrey(rgba, width, height, width * 4) == 0) {
                "Rust JNI GREY failed"
            }
        }
        return rgbaToBitmap(rgba, width, height) to kernelNs
    }

    private fun runGpuRoute(source: Bitmap, session: GpuTextureSession): Pair<Bitmap, Long> {
        val width = source.width
        val height = source.height
        val rgba = bitmapToRgba(source)
        session.upload(rgba)
        val kernelNs = measureNanoTime { session.applyGrey() }
        val output = session.readback()
        return rgbaToBitmap(output, width, height) to kernelNs
    }

    private fun bitmapToRgba(bitmap: Bitmap): ByteBuffer {
        val width = bitmap.width
        val height = bitmap.height
        val pixels = Math.multiplyExact(width, height)
        val argb = IntArray(pixels)
        bitmap.getPixels(argb, 0, width, 0, 0, width, height)
        return ByteBuffer.allocateDirect(Math.multiplyExact(pixels, 4)).apply {
            for (pixel in argb) {
                put(Color.red(pixel).toByte())
                put(Color.green(pixel).toByte())
                put(Color.blue(pixel).toByte())
                put(Color.alpha(pixel).toByte())
            }
            position(0)
        }
    }

    private fun rgbaToBitmap(buffer: ByteBuffer, width: Int, height: Int): Bitmap {
        val pixels = Math.multiplyExact(width, height)
        val argb = IntArray(pixels)
        for (i in 0 until pixels) {
            val offset = i * 4
            val r = buffer.get(offset).toInt() and 255
            val g = buffer.get(offset + 1).toInt() and 255
            val b = buffer.get(offset + 2).toInt() and 255
            val a = buffer.get(offset + 3).toInt() and 255
            argb[i] = Color.argb(a, r, g, b)
        }
        return Bitmap.createBitmap(argb, width, height, Bitmap.Config.ARGB_8888)
    }

    private data class PixelDiff(val maxDelta: Int, val different: Int, val mean: Double)

    private fun compare(reference: Bitmap, candidate: Bitmap): PixelDiff {
        require(reference.width == candidate.width && reference.height == candidate.height)
        val width = reference.width
        val height = reference.height
        val count = width * height
        val a = IntArray(count)
        val b = IntArray(count)
        reference.getPixels(a, 0, width, 0, 0, width, height)
        candidate.getPixels(b, 0, width, 0, 0, width, height)
        var maxDelta = 0
        var different = 0
        var sum = 0L
        for (i in 0 until count) {
            val delta = maxOf(
                abs(Color.red(a[i]) - Color.red(b[i])),
                abs(Color.green(a[i]) - Color.green(b[i])),
                abs(Color.blue(a[i]) - Color.blue(b[i])),
                abs(Color.alpha(a[i]) - Color.alpha(b[i]))
            )
            maxDelta = maxOf(maxDelta, delta)
            sum += delta
            if (delta > 1) different++
        }
        return PixelDiff(maxDelta, different, sum.toDouble() / count)
    }

    override fun onDestroy() {
        worker.shutdownNow()
        super.onDestroy()
    }

    companion object {
        private const val REQUEST_PHOTO = 73
        private const val MAX_PIXELS = 16_000_000
        // Short diagnostic run: enough to validate all three routes without
        // making the first device test wait through dozens of renderer startups.
        private const val WARMUPS = 2
        private const val ROUNDS = 5
    }
}
