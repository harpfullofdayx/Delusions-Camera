package com.delusions.camera.nativeengine

import android.app.Activity
import android.content.Intent
import android.content.ClipData
import android.content.ClipboardManager
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Color
import android.os.Bundle
import android.os.Build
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
import java.nio.ByteOrder
import java.util.Locale
import java.util.concurrent.Executors
import kotlin.math.abs
import kotlin.system.measureNanoTime

/**
 * Controlled post-decode benchmark.
 *
 * Every route starts with the same decoded ARGB_8888 Bitmap and returns an
 * ARGB_8888 Bitmap. Android's bulk Bitmap pixel-copy API is used for Rust
 * routes; no per-pixel Kotlin channel extraction or repacking is performed.
 */
class EngineBenchmarkActivity : Activity() {
    private val worker = Executors.newSingleThreadExecutor()
    private var selected: android.net.Uri? = null
    private lateinit var choose: Button
    private lateinit var run: Button
    private lateinit var copy: Button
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
        copy = Button(this).apply {
            text = "COPY REPORT"
            isEnabled = false
            setOnClickListener {
                val clipboard = getSystemService(CLIPBOARD_SERVICE) as ClipboardManager
                clipboard.setPrimaryClip(ClipData.newPlainText("DELUSIONS benchmark report", report.text))
                text = "COPIED"
                postDelayed({ text = "COPY REPORT" }, 1400)
            }
        }
        report = TextView(this).apply {
            textSize = 13f
            typeface = android.graphics.Typeface.MONOSPACE
            setPadding(20, 20, 20, 20)
            text = "DELUSIONS ENGINE BENCHMARK v3\n\nSame decoded ARGB_8888 Bitmap → AGSL / Rust CPU / Rust GLES Compute.\n\nRust routes use bulk Bitmap.copyPixelsToBuffer/copyPixelsFromBuffer. No Kotlin per-pixel conversion.\n\n2 warm-ups · 5 measured rounds.\n\nJPEG decode/EXIF/encode excluded equally."
        }
        val content = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            addView(choose, params())
            addView(run, params())
            addView(copy, params())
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
        report.text = "Preparing benchmark…"
        worker.execute {
            val result = runCatching {
                benchmark(uri) { stage ->
                    runOnUiThread { if (!isFinishing) report.text = stage }
                }
            }
            runOnUiThread {
                choose.isEnabled = true
                run.isEnabled = selected != null
                report.text = result.getOrElse {
                    "BENCHMARK FAILED: ${it.javaClass.simpleName}: ${it.message}"
                }
                copy.isEnabled = result.isSuccess
            }
        }
    }

    private data class RouteStats(
        val fullNs: MutableList<Long> = mutableListOf(),
        val copyInNs: MutableList<Long> = mutableListOf(),
        val kernelNs: MutableList<Long> = mutableListOf(),
        val uploadNs: MutableList<Long> = mutableListOf(),
        val readbackNs: MutableList<Long> = mutableListOf(),
        val copyOutNs: MutableList<Long> = mutableListOf()
    )

    private data class CpuResult(
        val bitmap: Bitmap,
        val copyInNs: Long,
        val kernelNs: Long,
        val copyOutNs: Long
    )

    private data class GpuResult(
        val bitmap: Bitmap,
        val copyInNs: Long,
        val uploadNs: Long,
        val computeNs: Long,
        val readbackNs: Long,
        val copyOutNs: Long
    )

    private data class DirectBitmapResult(
        val bitmap: Bitmap,
        val kernelNs: Long
    )

    private fun benchmark(uri: android.net.Uri, progress: (String) -> Unit): String {
        progress("1/5 · Decoding source…")
        val source = contentResolver.openInputStream(uri).use { stream ->
            requireNotNull(stream) { "Cannot open image" }
            BitmapFactory.decodeStream(stream, null, BitmapFactory.Options().apply {
                inPreferredConfig = Bitmap.Config.ARGB_8888
            })
        } ?: error("Decode failed")
        require(source.config == Bitmap.Config.ARGB_8888) { "Source must be ARGB_8888" }
        require(ByteOrder.nativeOrder() == ByteOrder.LITTLE_ENDIAN) {
            "Raw RGBA benchmark path currently requires little-endian Android"
        }
        val width = source.width
        val height = source.height
        val pixels = Math.multiplyExact(width, height)
        require(pixels <= MAX_PIXELS) { "Image exceeds benchmark safety limit of 16 MP" }

        progress("2/5 · Source ready: $width × $height. Initializing GLES…")
        val shader = PreviewShaders.build(Look.GREY, false)
        val agsl = RouteStats()
        val cpu = RouteStats()
        val directBitmap = RouteStats()
        val gpu = RouteStats()
        var lastAgsl: Bitmap? = null
        var lastCpu: Bitmap? = null
        var lastDirectBitmap: Bitmap? = null
        var lastGpu: Bitmap? = null
        var gpuInitNs = 0L
        val sessionStart = System.nanoTime()
        val session = GpuTextureSession(width, height)
        gpuInitNs = System.nanoTime() - sessionStart

        try {
            repeat(WARMUPS) { index ->
                progress("3/5 · Warm-up ${index + 1}/$WARMUPS: AGSL…")
                GpuLookRenderer.render(source, shader).recycle()
                progress("3/5 · Warm-up ${index + 1}/$WARMUPS: Rust CPU…")
                runCpuRoute(source).bitmap.recycle()
                progress("3/5 · Warm-up ${index + 1}/$WARMUPS: Rust direct Bitmap…")
                runDirectBitmapRoute(source).bitmap.recycle()
                progress("3/5 · Warm-up ${index + 1}/$WARMUPS: Rust GPU…")
                runGpuRoute(source, session).bitmap.recycle()
            }

            repeat(ROUNDS) { round ->
                progress("4/5 · Round ${round + 1}/$ROUNDS: AGSL…")
                lateinit var agslOutput: Bitmap
                val agslNs = measureNanoTime { agslOutput = GpuLookRenderer.render(source, shader) }
                agsl.fullNs += agslNs
                lastAgsl?.recycle()
                lastAgsl = agslOutput

                progress("4/5 · Round ${round + 1}/$ROUNDS: Rust CPU…")
                lateinit var cpuResult: CpuResult
                val cpuNs = measureNanoTime { cpuResult = runCpuRoute(source) }
                cpu.fullNs += cpuNs
                cpu.copyInNs += cpuResult.copyInNs
                cpu.kernelNs += cpuResult.kernelNs
                cpu.copyOutNs += cpuResult.copyOutNs
                lastCpu?.recycle()
                lastCpu = cpuResult.bitmap

                progress("4/5 · Round ${round + 1}/$ROUNDS: Rust direct Bitmap…")
                lateinit var directResult: DirectBitmapResult
                val directNs = measureNanoTime { directResult = runDirectBitmapRoute(source) }
                directBitmap.fullNs += directNs
                directBitmap.kernelNs += directResult.kernelNs
                lastDirectBitmap?.recycle()
                lastDirectBitmap = directResult.bitmap

                progress("4/5 · Round ${round + 1}/$ROUNDS: Rust GPU…")
                lateinit var gpuResult: GpuResult
                val gpuNs = measureNanoTime { gpuResult = runGpuRoute(source, session) }
                gpu.fullNs += gpuNs
                gpu.copyInNs += gpuResult.copyInNs
                gpu.uploadNs += gpuResult.uploadNs
                gpu.readbackNs += gpuResult.readbackNs
                gpu.kernelNs += gpuResult.computeNs
                gpu.copyOutNs += gpuResult.copyOutNs
                lastGpu?.recycle()
                lastGpu = gpuResult.bitmap
            }
        } finally {
            session.close()
        }

        progress("5/5 · Checking pixel parity…")
        val agslBitmap = requireNotNull(lastAgsl)
        val cpuBitmap = requireNotNull(lastCpu)
        val directBitmapOutput = requireNotNull(lastDirectBitmap)
        val gpuBitmap = requireNotNull(lastGpu)
        val cpuDiff = compare(agslBitmap, cpuBitmap)
        val directBitmapDiff = compare(agslBitmap, directBitmapOutput)
        val gpuDiff = compare(agslBitmap, gpuBitmap)

        fun median(values: List<Long>): Long {
            val sorted = values.sorted()
            val lower = sorted[(sorted.size - 1) / 2]
            val upper = sorted[sorted.size / 2]
            return lower + (upper - lower) / 2
        }
        fun p95(values: List<Long>): Long {
            val sorted = values.sorted()
            return sorted[((sorted.size * 95 + 99) / 100 - 1).coerceIn(0, sorted.lastIndex)]
        }
        fun ms(ns: Long) = String.format(Locale.US, "%.2f ms", ns / 1_000_000.0)
        val agslMedian = median(agsl.fullNs)
        val cpuMedian = median(cpu.fullNs)
        val gpuMedian = median(gpu.fullNs)
        val directBitmapMedian = median(directBitmap.fullNs)

        val result = buildString {
            appendLine("DELUSIONS ENGINE BENCHMARK v4")
            appendLine("CONTROLLED GREY · SAME DECODED BITMAP")
            appendLine("$width x $height · ${String.format(Locale.US, "%.3f", pixels / 1_000_000.0)} MP")
            appendLine("Warm-ups: $WARMUPS · measured rounds: $ROUNDS")
            appendLine("Android API: ${Build.VERSION.SDK_INT}")
            appendLine("GLES vendor: ${session.glesVendor}")
            appendLine("GLES renderer: ${session.glesRenderer}")
            appendLine("GLES version: ${session.glesVersion}")
            appendLine("GLES context/init: ${ms(gpuInitNs)} (separate)")
            appendLine()
            appendLine("FULL ROUTE · INPUT BITMAP → OUTPUT BITMAP")
            appendLine("Production AGSL: ${ms(agslMedian)}")
            appendLine("Rust CPU · DirectBuffer: ${ms(cpuMedian)}")
            appendLine("Rust CPU · Direct Bitmap: ${ms(directBitmapMedian)}")
            appendLine("Rust GLES GPU:           ${ms(gpuMedian)}")
            appendLine()
            appendLine("AGSL / Rust CPU Buffer: ${String.format(Locale.US, "%.2f", agslMedian.toDouble() / cpuMedian)}x")
            appendLine("AGSL / Rust Direct Bitmap: ${String.format(Locale.US, "%.2f", agslMedian.toDouble() / directBitmapMedian)}x")
            appendLine("AGSL / Rust GPU: ${String.format(Locale.US, "%.2f", agslMedian.toDouble() / gpuMedian)}x")
            appendLine()
            appendLine("RUST CPU BREAKDOWN · MEDIANS")
            appendLine("Bitmap → direct buffer: ${ms(median(cpu.copyInNs))}")
            appendLine("Rust JNI kernel:        ${ms(median(cpu.kernelNs))}")
            appendLine("Direct buffer → Bitmap: ${ms(median(cpu.copyOutNs))}")
            appendLine()
            appendLine("RUST DIRECT BITMAP · MEDIANS")
            appendLine("NDK lock + row copy + GREY kernel + unlock: ${ms(median(directBitmap.kernelNs))}")
            appendLine()
            appendLine("RUST GPU BREAKDOWN · MEDIANS")
            appendLine("Bitmap → direct buffer: ${ms(median(gpu.copyInNs))}")
            appendLine("GPU upload:             ${ms(median(gpu.uploadNs))}")
            appendLine("GPU readback:            ${ms(median(gpu.readbackNs))}")
            appendLine("GPU dispatch submit:     ${ms(median(gpu.kernelNs))}")
            appendLine("Direct buffer → Bitmap: ${ms(median(gpu.copyOutNs))}")
            appendLine()
            appendLine("P95 FULL ROUTE")
            appendLine("AGSL: ${ms(p95(agsl.fullNs))} | CPU buffer: ${ms(p95(cpu.fullNs))} | CPU direct Bitmap: ${ms(p95(directBitmap.fullNs))} | GPU: ${ms(p95(gpu.fullNs))}")
            appendLine()
            appendLine("PIXEL PARITY AGAINST PRODUCTION AGSL")
            appendLine("Rust CPU buffer: max delta ${cpuDiff.maxDelta} | pixels >1: ${cpuDiff.different}/$pixels | mean: ${String.format(Locale.US, "%.4f", cpuDiff.mean)}")
            appendLine("Rust CPU direct Bitmap: max delta ${directBitmapDiff.maxDelta} | pixels >1: ${directBitmapDiff.different}/$pixels | mean: ${String.format(Locale.US, "%.4f", directBitmapDiff.mean)}")
            appendLine("Rust GPU: max delta ${gpuDiff.maxDelta} | pixels >1: ${gpuDiff.different}/$pixels | mean: ${String.format(Locale.US, "%.4f", gpuDiff.mean)}")
            appendLine()
            appendLine("METHOD")
            appendLine("Rust CPU Buffer uses Bitmap.copyPixelsToBuffer/copyPixelsFromBuffer bulk copies.")
            appendLine("Rust CPU Direct Bitmap uses Android NDK Bitmap lockPixels and row-stride-aware native processing.")
            appendLine("No Kotlin getPixels/setPixels or per-pixel channel conversion in timed Rust routes.")
            appendLine("CPU kernel timing excludes bitmap copies; full route includes both copies and output Bitmap creation.")
            appendLine("GPU full route includes upload, compute, synchronous client-memory readback and output Bitmap reconstruction.")
            appendLine("GPU dispatch timing is CPU submission time; completion is included in synchronous readback timing.")
            appendLine("JPEG decode/EXIF/encode excluded equally. Run 3 times on a cool device and compare medians.")
        }
        agslBitmap.recycle()
        cpuBitmap.recycle()
        directBitmapOutput.recycle()
        gpuBitmap.recycle()
        source.recycle()
        return result
    }

    private fun runCpuRoute(source: Bitmap): CpuResult {
        val width = source.width
        val height = source.height
        val bytes = Math.multiplyExact(Math.multiplyExact(width, height), 4)
        val input = ByteBuffer.allocateDirect(bytes).order(ByteOrder.nativeOrder())
        val copyInNs = measureNanoTime {
            source.copyPixelsToBuffer(input)
            input.position(0)
        }
        val kernelNs = measureNanoTime {
            check(NativePhotoEngine.nativeApplyGrey(input, width, height, width * 4) == 0) {
                "Rust JNI GREY failed"
            }
        }
        input.position(0)
        val output = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
        val copyOutNs = measureNanoTime { output.copyPixelsFromBuffer(input) }
        return CpuResult(output, copyInNs, kernelNs, copyOutNs)
    }

    private fun runDirectBitmapRoute(source: Bitmap): DirectBitmapResult {
        val output = Bitmap.createBitmap(source.width, source.height, Bitmap.Config.ARGB_8888)
        val kernelNs = measureNanoTime {
            check(NativePhotoEngine.nativeApplyGreyBitmap(source, output) == 0) {
                "Rust NDK Bitmap GREY failed"
            }
        }
        return DirectBitmapResult(output, kernelNs)
    }

    private fun runGpuRoute(source: Bitmap, session: GpuTextureSession): GpuResult {
        val width = source.width
        val height = source.height
        val bytes = Math.multiplyExact(Math.multiplyExact(width, height), 4)
        val input = ByteBuffer.allocateDirect(bytes).order(ByteOrder.nativeOrder())
        val copyInNs = measureNanoTime {
            source.copyPixelsToBuffer(input)
            input.position(0)
        }
        val uploadNs = measureNanoTime { session.upload(input) }
        val computeNs = measureNanoTime { session.applyGrey() }
        val outputBuffer = ByteBuffer.allocateDirect(bytes).order(ByteOrder.nativeOrder())
        val readbackNs = measureNanoTime { session.readback(outputBuffer) }
        outputBuffer.position(0)
        val output = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
        val copyOutNs = measureNanoTime { output.copyPixelsFromBuffer(outputBuffer) }
        return GpuResult(output, copyInNs, uploadNs, computeNs, readbackNs, copyOutNs)
    }

    private data class PixelDiff(val maxDelta: Int, val different: Int, val mean: Double)

    private fun compare(reference: Bitmap, candidate: Bitmap): PixelDiff {
        require(reference.width == candidate.width && reference.height == candidate.height)
        val width = reference.width
        val height = reference.height
        val count = width.toLong() * height
        // Compare one scanline at a time. Two full-size IntArrays would add
        // up to 128 MB at 16 MP and can distort both memory pressure and timing.
        val a = IntArray(width)
        val b = IntArray(width)
        var maxDelta = 0
        var different = 0L
        var sum = 0L
        for (y in 0 until height) {
            reference.getPixels(a, 0, width, 0, y, width, 1)
            candidate.getPixels(b, 0, width, 0, y, width, 1)
            for (x in 0 until width) {
                val delta = maxOf(
                    abs(Color.red(a[x]) - Color.red(b[x])),
                    abs(Color.green(a[x]) - Color.green(b[x])),
                    abs(Color.blue(a[x]) - Color.blue(b[x])),
                    abs(Color.alpha(a[x]) - Color.alpha(b[x]))
                )
                maxDelta = maxOf(maxDelta, delta)
                sum += delta
                if (delta > 1) different++
            }
        }
        return PixelDiff(maxDelta, different.toInt(), sum.toDouble() / count)
    }

    override fun onDestroy() {
        worker.shutdownNow()
        super.onDestroy()
    }

    companion object {
        private const val REQUEST_PHOTO = 73
        private const val MAX_PIXELS = 16_000_000
        private const val WARMUPS = 3
        private const val ROUNDS = 30
    }
}
