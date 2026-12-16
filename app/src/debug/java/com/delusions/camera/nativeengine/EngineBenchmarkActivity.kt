package com.delusions.camera.nativeengine

import android.app.Activity
import android.content.Intent
import android.content.ClipData
import android.content.ClipboardManager
import android.content.ContentValues
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Color
import android.os.Bundle
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import android.view.ViewGroup
import android.widget.Button
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import com.delusions.camera.look.GpuLookRenderer
import com.delusions.camera.look.Look
import com.delusions.camera.preview.PreviewShaders
import java.io.File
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
    private lateinit var saveAll: Button
    private lateinit var report: TextView
    private lateinit var outputs: LinearLayout
    private var lastOutputFiles: List<File> = emptyList()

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
            text = "RUN 5-ROUTE BENCHMARK"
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
        saveAll = Button(this).apply {
            text = "SAVE ALL PNG"
            isEnabled = false
            setOnClickListener { saveOutputFiles(lastOutputFiles) }
        }
        outputs = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(16, 8, 16, 24)
        }
        report = TextView(this).apply {
            textSize = 13f
            typeface = android.graphics.Typeface.MONOSPACE
            setPadding(20, 20, 20, 20)
            text = "DELUSIONS ENGINE BENCHMARK v5\n\nSame decoded ARGB_8888 Bitmap → AGSL / Rust CPU Buffer / Rust CPU Direct Bitmap / Rust GLES Compute.\n\n3 warm-ups · 30 measured rounds.\n\nJPEG decode/EXIF/PNG export excluded from timing."
        }
        val content = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            addView(choose, params())
            addView(run, params())
            addView(copy, params())
            addView(saveAll, params())
            addView(report, params())
            addView(outputs, params())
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
                "PHOTO SELECTED\nReady for AGSL / Rust CPU Buffer / Rust CPU Direct Bitmap / Rust GPU full-route comparison."
            } else {
                "No photo selected."
            }
        }
    }

    private fun runBenchmark() {
        val uri = selected ?: return
        choose.isEnabled = false
        run.isEnabled = false
        copy.isEnabled = false
        saveAll.isEnabled = false
        outputs.removeAllViews()
        lastOutputFiles.forEach { it.delete() }
        lastOutputFiles = emptyList()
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
                saveAll.isEnabled = result.isSuccess && lastOutputFiles.isNotEmpty()
                if (result.isSuccess) showOutputPreviews()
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

    private data class HardwareBufferResult(
        val bitmap: Bitmap,
        val sourceNs: Long,
        val importNs: Long,
        val computeNs: Long,
        val readbackNs: Long,
        val copyOutNs: Long
    )

    /**
     * Reusable per-resolution resources for the warm route. The pool is scoped
     * to one benchmark run and never shared with production camera processing.
     */
    private class BenchmarkMemoryPool(width: Int, height: Int) : AutoCloseable {
        private val byteCount = Math.multiplyExact(Math.multiplyExact(width, height), 4)
        // Routes run sequentially, so one input buffer, one output buffer and
        // one output Bitmap can safely serve every Rust route.
        val input = ByteBuffer.allocateDirect(byteCount).order(ByteOrder.nativeOrder())
        val output = ByteBuffer.allocateDirect(byteCount).order(ByteOrder.nativeOrder())
        val outputBitmap = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)

        override fun close() {
            outputBitmap.recycle()
        }
    }

    private fun benchmark(uri: android.net.Uri, progress: (String) -> Unit): String {
        progress("1/5 · Decoding source…")
        val source = contentResolver.openInputStream(uri).use { stream ->
            requireNotNull(stream) { "Cannot open image" }
            BitmapFactory.decodeStream(stream, null, BitmapFactory.Options().apply {
                inPreferredConfig = Bitmap.Config.ARGB_8888
            })
        } ?: error("Decode failed")
        require(GpuLookRenderer.isSupported()) { "AGSL still renderer requires Android 13+" }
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
        val gpuPbo = RouteStats()
        val warmGpuPbo = RouteStats()
        val warmAgsl = RouteStats()
        val warmCpu = RouteStats()
        val warmDirectBitmap = RouteStats()
        val warmGpu = RouteStats()
        val hardwareBuffer = RouteStats()
        val warmHardwareBuffer = RouteStats()
        var hardwareBufferDiffResult: PixelDiff? = null
        var hardwareBufferSession: GpuLookRenderer.HardwareBufferSourceSession? = null
        var hardwareBufferStatus = "UNAVAILABLE · required EGL extensions not present"
        var hardwareBufferInitNs = 0L
        var agslDiffResult: PixelDiff? = null
        var cpuDiffResult: PixelDiff? = null
        var directBitmapDiffResult: PixelDiff? = null
        var gpuDiffResult: PixelDiff? = null
        var gpuPboDiffResult: PixelDiff? = null
        var gpuInitNs = 0L
        var poolInitNs = 0L
        var agslSessionInitNs = 0L
        var agslBitmapInfo = ""
        var cpuBitmapInfo = ""
        var referenceInfo = ""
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

            if (Build.VERSION.SDK_INT >= 29 && session.supportsHardwareBuffer) {
                val initStart = System.nanoTime()
                runCatching {
                    val sourceSession = GpuLookRenderer.HardwareBufferSourceSession(source)
                    hardwareBufferSession = sourceSession
                    val probe = runHardwareBufferRoute(source, sourceSession, session)
                    probe.bitmap.recycle()
                    hardwareBufferStatus = "AVAILABLE · EGLImage import"
                }.onFailure { error ->
                    hardwareBufferSession?.close()
                    hardwareBufferSession = null
                    hardwareBufferStatus = "UNAVAILABLE · ${error.javaClass.simpleName}: ${error.message}"
                }
                hardwareBufferInitNs = System.nanoTime() - initStart
            }

            progress("4/5 · Warm resource reuse pass…")
            val agslSessionStartNs = System.nanoTime()
            val agslSession = GpuLookRenderer.Session(source, shader)
            agslSessionInitNs = System.nanoTime() - agslSessionStartNs
            try {
                val poolStartNs = System.nanoTime()
                val memoryPool = BenchmarkMemoryPool(width, height)
                poolInitNs = System.nanoTime() - poolStartNs
                try {
                    repeat(ROUNDS) { round ->
                        progress("4/5 · Warm pass ${round + 1}/$ROUNDS: AGSL…")
                        lateinit var warmAgslOutput: Bitmap
                        val agslNs = measureNanoTime {
                            warmAgslOutput = agslSession.render()
                        }
                        warmAgslOutput.recycle()
                        warmAgsl.fullNs += agslNs

                progress("4/5 · Warm pass ${round + 1}/$ROUNDS: Rust CPU…")
                val cpuResult: CpuResult
                val cpuNs = measureNanoTime { cpuResult = runCpuRoute(source, memoryPool) }
                warmCpu.fullNs += cpuNs
                warmCpu.copyInNs += cpuResult.copyInNs
                warmCpu.kernelNs += cpuResult.kernelNs
                warmCpu.copyOutNs += cpuResult.copyOutNs

                progress("4/5 · Warm pass ${round + 1}/$ROUNDS: Rust direct Bitmap…")
                val directResult: DirectBitmapResult
                val directNs = measureNanoTime {
                    directResult = runDirectBitmapRoute(source, memoryPool)
                }
                warmDirectBitmap.fullNs += directNs
                warmDirectBitmap.kernelNs += directResult.kernelNs

                progress("4/5 · Warm pass ${round + 1}/$ROUNDS: Rust GPU…")
                val gpuResult: GpuResult
                val gpuNs = measureNanoTime { gpuResult = runGpuRoute(source, session, memoryPool) }
                warmGpu.fullNs += gpuNs
                warmGpu.copyInNs += gpuResult.copyInNs
                warmGpu.uploadNs += gpuResult.uploadNs
                warmGpu.readbackNs += gpuResult.readbackNs
                warmGpu.kernelNs += gpuResult.computeNs
                warmGpu.copyOutNs += gpuResult.copyOutNs

                progress("4/5 · Warm pass ${round + 1}/$ROUNDS: Rust GPU PBO…")
                val pboResult: GpuResult
                val pboNs = measureNanoTime {
                    pboResult = runGpuRoute(source, session, memoryPool, usePbo = true)
                }
                warmGpuPbo.fullNs += pboNs
                warmGpuPbo.copyInNs += pboResult.copyInNs
                warmGpuPbo.uploadNs += pboResult.uploadNs
                warmGpuPbo.readbackNs += pboResult.readbackNs
                warmGpuPbo.kernelNs += pboResult.computeNs
                warmGpuPbo.copyOutNs += pboResult.copyOutNs

                hardwareBufferSession?.let { sourceSession ->
                    val result: HardwareBufferResult
                    val elapsed = measureNanoTime {
                        result = runHardwareBufferRoute(source, sourceSession, session, memoryPool)
                    }
                    warmHardwareBuffer.fullNs += elapsed
                    warmHardwareBuffer.copyInNs += result.sourceNs
                    warmHardwareBuffer.uploadNs += result.importNs
                    warmHardwareBuffer.kernelNs += result.computeNs
                    warmHardwareBuffer.readbackNs += result.readbackNs
                    warmHardwareBuffer.copyOutNs += result.copyOutNs
                }
                    }
                } finally {
                    memoryPool.close()
                }
            } finally {
                agslSession.close()
            }

            repeat(ROUNDS) { round ->
                progress("4/5 · Round ${round + 1}/$ROUNDS: AGSL…")
                lateinit var agslOutput: Bitmap
                val agslNs = measureNanoTime {
                    agslOutput = GpuLookRenderer.render(source, shader)
                }
                agslOutput.recycle()
                agsl.fullNs += agslNs

                progress("4/5 · Round ${round + 1}/$ROUNDS: Rust CPU…")
                val cpuResult: CpuResult
                val cpuNs = measureNanoTime { cpuResult = runCpuRoute(source) }
                cpu.fullNs += cpuNs
                cpu.copyInNs += cpuResult.copyInNs
                cpu.kernelNs += cpuResult.kernelNs
                cpu.copyOutNs += cpuResult.copyOutNs
                cpuResult.bitmap.recycle()

                progress("4/5 · Round ${round + 1}/$ROUNDS: Rust direct Bitmap…")
                val directResult: DirectBitmapResult
                val directNs = measureNanoTime { directResult = runDirectBitmapRoute(source) }
                directBitmap.fullNs += directNs
                directBitmap.kernelNs += directResult.kernelNs
                directResult.bitmap.recycle()

                progress("4/5 · Round ${round + 1}/$ROUNDS: Rust GPU…")
                lateinit var gpuResult: GpuResult
                val gpuNs = measureNanoTime { gpuResult = runGpuRoute(source, session) }
                gpu.fullNs += gpuNs
                gpu.copyInNs += gpuResult.copyInNs
                gpu.uploadNs += gpuResult.uploadNs
                gpu.readbackNs += gpuResult.readbackNs
                gpu.kernelNs += gpuResult.computeNs
                gpu.copyOutNs += gpuResult.copyOutNs
                gpuResult.bitmap.recycle()

                progress("4/5 · Round ${round + 1}/$ROUNDS: Rust GPU PBO…")
                lateinit var gpuPboResult: GpuResult
                val gpuPboNs = measureNanoTime {
                    gpuPboResult = runGpuRoute(source, session, usePbo = true)
                }
                gpuPbo.fullNs += gpuPboNs
                gpuPbo.copyInNs += gpuPboResult.copyInNs
                gpuPbo.uploadNs += gpuPboResult.uploadNs
                gpuPbo.readbackNs += gpuPboResult.readbackNs
                gpuPbo.kernelNs += gpuPboResult.computeNs
                gpuPbo.copyOutNs += gpuPboResult.copyOutNs
                gpuPboResult.bitmap.recycle()

                hardwareBufferSession?.let { sourceSession ->
                    val result: HardwareBufferResult
                    val elapsed = measureNanoTime {
                        result = runHardwareBufferRoute(source, sourceSession, session)
                    }
                    hardwareBuffer.fullNs += elapsed
                    hardwareBuffer.copyInNs += result.sourceNs
                    hardwareBuffer.uploadNs += result.importNs
                    hardwareBuffer.kernelNs += result.computeNs
                    hardwareBuffer.readbackNs += result.readbackNs
                    hardwareBuffer.copyOutNs += result.copyOutNs
                    result.bitmap.recycle()
                }
            }

            progress("5/5 · Validation and PNG output pass…")
            val agslBitmap = GpuLookRenderer.render(source, shader)
            agslBitmapInfo = bitmapDiagnostics("AGSL", agslBitmap)
            val outputStamp = System.currentTimeMillis()
            fun saveOutput(label: String, bitmap: Bitmap): File {
                val file = File(cacheDir, "DELUSIONS_BENCH_${outputStamp}_${label}.png")
                try {
                    file.outputStream().buffered().use { stream ->
                        check(bitmap.compress(Bitmap.CompressFormat.PNG, 100, stream)) {
                            "PNG export failed for $label"
                        }
                    }
                } finally {
                    bitmap.recycle()
                }
                return file
            }

            val files = mutableMapOf<String, File>()

            // Rust Direct Bitmap is the independent opaque reference. AGSL is
            // validated against it, never used as the reference for other routes.
            val directBitmapOutput = runDirectBitmapRoute(source).bitmap
            val parityReference = directBitmapOutput.copy(Bitmap.Config.ARGB_8888, false)
                ?: error("Could not copy Rust Direct Bitmap parity reference")
            referenceInfo = bitmapDiagnostics("Rust Direct Bitmap reference", parityReference)

            agslDiffResult = compare(parityReference, agslBitmap)
            files["DIFF_AGSL_RGB"] = saveOutput("DIFF_AGSL_RGB", rgbDiffMap(parityReference, agslBitmap))
            files["DIFF_AGSL_ALPHA"] = saveOutput("DIFF_AGSL_ALPHA", alphaDiffMap(parityReference, agslBitmap))
            files["AGSL"] = saveOutput("AGSL", agslBitmap)

            val cpuBitmap = runCpuRoute(source).bitmap
            cpuDiffResult = compare(parityReference, cpuBitmap)
            cpuBitmapInfo = bitmapDiagnostics("CPU Buffer", cpuBitmap)
            files["DIFF_CPU_BUFFER_RGB"] = saveOutput("DIFF_CPU_BUFFER_RGB", rgbDiffMap(parityReference, cpuBitmap))
            files["DIFF_CPU_BUFFER_ALPHA"] = saveOutput("DIFF_CPU_BUFFER_ALPHA", alphaDiffMap(parityReference, cpuBitmap))
            files["RUST_CPU_BUFFER"] = saveOutput("RUST_CPU_BUFFER", cpuBitmap)

            directBitmapDiffResult = compare(parityReference, directBitmapOutput)
            files["DIFF_DIRECT_BITMAP_RGB"] = saveOutput("DIFF_DIRECT_BITMAP_RGB", rgbDiffMap(parityReference, directBitmapOutput))
            files["DIFF_DIRECT_BITMAP_ALPHA"] = saveOutput("DIFF_DIRECT_BITMAP_ALPHA", alphaDiffMap(parityReference, directBitmapOutput))
            files["RUST_CPU_DIRECT_BITMAP"] = saveOutput("RUST_CPU_DIRECT_BITMAP", directBitmapOutput)

            val gpuBitmap = runGpuRoute(source, session).bitmap
            gpuDiffResult = compare(parityReference, gpuBitmap)
            files["DIFF_GPU_RGB"] = saveOutput("DIFF_GPU_RGB", rgbDiffMap(parityReference, gpuBitmap))
            files["DIFF_GPU_ALPHA"] = saveOutput("DIFF_GPU_ALPHA", alphaDiffMap(parityReference, gpuBitmap))
            files["RUST_GPU"] = saveOutput("RUST_GPU", gpuBitmap)

            val gpuPboBitmap = runGpuRoute(source, session, usePbo = true).bitmap
            gpuPboDiffResult = compare(parityReference, gpuPboBitmap)
            files["DIFF_GPU_PBO_RGB"] = saveOutput("DIFF_GPU_PBO_RGB", rgbDiffMap(parityReference, gpuPboBitmap))
            files["DIFF_GPU_PBO_ALPHA"] = saveOutput("DIFF_GPU_PBO_ALPHA", alphaDiffMap(parityReference, gpuPboBitmap))
            files["RUST_GPU_PBO"] = saveOutput("RUST_GPU_PBO", gpuPboBitmap)

            hardwareBufferSession?.let { sourceSession ->
                val hbBitmap = runHardwareBufferRoute(source, sourceSession, session).bitmap
                hardwareBufferDiffResult = compare(parityReference, hbBitmap)
                val hbDiff = requireNotNull(hardwareBufferDiffResult)
                val totalPixels = width * height
                hardwareBufferStatus = if (
                    hbDiff.candidateOpaque > 0 &&
                    hbDiff.candidateBlack < (totalPixels * 0.99).toInt()
                ) {
                    "PASS · output contains opaque image data"
                } else {
                    "FAIL · output is blank/near-black (excluded from parity winner)"
                }
                files["DIFF_HARDWAREBUFFER_RGB"] =
                    saveOutput("DIFF_HARDWAREBUFFER_RGB", rgbDiffMap(parityReference, hbBitmap))
                files["DIFF_HARDWAREBUFFER_ALPHA"] =
                    saveOutput("DIFF_HARDWAREBUFFER_ALPHA", alphaDiffMap(parityReference, hbBitmap))
                files["RUST_GPU_HARDWAREBUFFER"] =
                    saveOutput("RUST_GPU_HARDWAREBUFFER", hbBitmap)
            }

            parityReference.recycle()
            lastOutputFiles = listOf(
                requireNotNull(files["AGSL"]),
                requireNotNull(files["DIFF_AGSL_RGB"]),
                requireNotNull(files["DIFF_AGSL_ALPHA"]),
                requireNotNull(files["RUST_CPU_BUFFER"]),
                requireNotNull(files["DIFF_CPU_BUFFER_RGB"]),
                requireNotNull(files["DIFF_CPU_BUFFER_ALPHA"]),
                requireNotNull(files["RUST_CPU_DIRECT_BITMAP"]),
                requireNotNull(files["DIFF_DIRECT_BITMAP_RGB"]),
                requireNotNull(files["DIFF_DIRECT_BITMAP_ALPHA"]),
                requireNotNull(files["RUST_GPU"]),
                requireNotNull(files["DIFF_GPU_RGB"]),
                requireNotNull(files["DIFF_GPU_ALPHA"]),
                requireNotNull(files["RUST_GPU_PBO"]),
                requireNotNull(files["DIFF_GPU_PBO_RGB"]),
                requireNotNull(files["DIFF_GPU_PBO_ALPHA"])
            ) + listOfNotNull(
                files["RUST_GPU_HARDWAREBUFFER"],
                files["DIFF_HARDWAREBUFFER_RGB"],
                files["DIFF_HARDWAREBUFFER_ALPHA"]
            )
        } finally {
            hardwareBufferSession?.close()
            if (!source.isRecycled) source.recycle()
            session.close()
        }

        val cpuDiff = requireNotNull(cpuDiffResult)
        val directBitmapDiff = requireNotNull(directBitmapDiffResult)
        val gpuDiff = requireNotNull(gpuDiffResult)
        val gpuPboDiff = requireNotNull(gpuPboDiffResult)
        val hardwareBufferDiff = hardwareBufferDiffResult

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
            appendLine("DELUSIONS ENGINE BENCHMARK v6")
            appendLine("CONTROLLED GREY · SAME DECODED BITMAP")
            appendLine("$width x $height · ${String.format(Locale.US, "%.3f", pixels / 1_000_000.0)} MP")
            appendLine("Warm-ups: $WARMUPS · measured rounds: $ROUNDS")
            appendLine("Android API: ${Build.VERSION.SDK_INT}")
            appendLine("Runtime processor hint: ${Runtime.getRuntime().availableProcessors()}")
            appendLine("GLES vendor: ${session.glesVendor}")
            appendLine("GLES renderer: ${session.glesRenderer}")
            appendLine("GLES version: ${session.glesVersion}")
            appendLine("AGSL reusable session init: ${ms(agslSessionInitNs)} (separate)")
            appendLine("GLES context/init: ${ms(gpuInitNs)} (separate)")
            appendLine("Warm memory-pool allocation: ${ms(poolInitNs)} (separate)")
            appendLine("HardwareBuffer route: $hardwareBufferStatus")
            appendLine("HardwareBuffer session + probe: ${ms(hardwareBufferInitNs)} (separate)")
            appendLine()
            appendLine("COLD FULL ROUTE · PER-CALL BUFFERS/BITMAPS ALLOCATED")
            appendLine("AGSL: ${ms(agslMedian)} | Rust CPU Buffer: ${ms(cpuMedian)} | Rust Direct Bitmap: ${ms(directBitmapMedian)} | Rust GPU: ${ms(gpuMedian)}")
            appendLine("Note: GLES context, shader, texture, framebuffer and PBO storage are shared/warm in both passes; HardwareBuffer source session is reused if available.")
            appendLine()
            appendLine("WARM FULL ROUTE · REUSED RUST BUFFERS + OUTPUT BITMAPS")
            appendLine("AGSL · reusable HardwareRenderer session: ${ms(median(warmAgsl.fullNs))}")
            appendLine("Rust CPU · DirectBuffer: ${ms(median(warmCpu.fullNs))}")
            appendLine("Rust CPU · Direct Bitmap: ${ms(median(warmDirectBitmap.fullNs))}")
            appendLine("Rust GLES GPU · client readback: ${ms(median(warmGpu.fullNs))}")
            appendLine("Rust GLES GPU · PBO + fence: ${ms(median(warmGpuPbo.fullNs))}")
            if (hardwareBufferDiff != null) {
                appendLine("Rust GLES GPU · HardwareBuffer: ${ms(median(warmHardwareBuffer.fullNs))}")
            }
            appendLine("Warm P95 · AGSL: ${ms(p95(warmAgsl.fullNs))} | CPU Buffer: ${ms(p95(warmCpu.fullNs))} | Direct Bitmap: ${ms(p95(warmDirectBitmap.fullNs))} | GPU: ${ms(p95(warmGpu.fullNs))} | GPU PBO: ${ms(p95(warmGpuPbo.fullNs))}")
            appendLine()
            appendLine("FULL ROUTE · INPUT BITMAP → OUTPUT BITMAP")
            appendLine("Production AGSL: ${ms(agslMedian)}")
            appendLine("Rust CPU · DirectBuffer: ${ms(cpuMedian)}")
            appendLine("Rust CPU · Direct Bitmap: ${ms(directBitmapMedian)}")
            appendLine("Rust GLES GPU · client readback: ${ms(gpuMedian)}")
            appendLine("Rust GLES GPU · PBO + fence:     ${ms(median(gpuPbo.fullNs))}")
            if (hardwareBufferDiff != null) {
                appendLine("Rust GLES GPU · HardwareBuffer: ${ms(median(hardwareBuffer.fullNs))}")
            }
            appendLine()
            appendLine("AGSL / Rust CPU Buffer: ${String.format(Locale.US, "%.2f", agslMedian.toDouble() / cpuMedian)}x")
            appendLine("AGSL / Rust Direct Bitmap: ${String.format(Locale.US, "%.2f", agslMedian.toDouble() / directBitmapMedian)}x")
            appendLine("AGSL / Rust GPU: ${String.format(Locale.US, "%.2f", agslMedian.toDouble() / gpuMedian)}x")
            appendLine("AGSL / Rust GPU PBO: ${String.format(Locale.US, "%.2f", agslMedian.toDouble() / median(gpuPbo.fullNs))}x")
            if (hardwareBufferDiff != null) {
                appendLine("AGSL / Rust HardwareBuffer: ${String.format(Locale.US, "%.2f", agslMedian.toDouble() / median(hardwareBuffer.fullNs))}x")
            }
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
            appendLine("PBO + fence readback:    ${ms(median(gpuPbo.readbackNs))}")
            appendLine("Direct buffer → Bitmap: ${ms(median(gpu.copyOutNs))}")
            if (hardwareBufferDiff != null) {
                appendLine()
                appendLine("RUST HARDWAREBUFFER BREAKDOWN · MEDIANS")
                appendLine("Bitmap → ImageReader buffer: ${ms(median(hardwareBuffer.copyInNs))}")
                appendLine("EGLImage import:            ${ms(median(hardwareBuffer.uploadNs))}")
                appendLine("GPU compute:                ${ms(median(hardwareBuffer.kernelNs))}")
                appendLine("HardwareBuffer readback:    ${ms(median(hardwareBuffer.readbackNs))}")
                appendLine("Output buffer → Bitmap:     ${ms(median(hardwareBuffer.copyOutNs))}")
            }
            appendLine()
            appendLine("P95 FULL ROUTE")
            appendLine("AGSL: ${ms(p95(agsl.fullNs))} | CPU buffer: ${ms(p95(cpu.fullNs))} | CPU direct Bitmap: ${ms(p95(directBitmap.fullNs))} | GPU: ${ms(p95(gpu.fullNs))} | GPU PBO: ${ms(p95(gpuPbo.fullNs))}")
            if (hardwareBufferDiff != null) {
                appendLine("HardwareBuffer: ${ms(p95(hardwareBuffer.fullNs))}")
            }
            appendLine()
            appendLine("PIXEL PARITY AGAINST RUST CPU DIRECT BITMAP · RGBA CHANNEL-BY-CHANNEL")
            val agslValidation = requireNotNull(agslDiffResult)
            appendLine(
                "AGSL output validation: " + if (agslValidation.candidateOpaque == 0) {
                    "FAIL · fully transparent output"
                } else {
                    "HAS OPAQUE PIXELS · inspect RGB/alpha parity below"
                }
            )
            appendLine("HardwareBuffer output validation: $hardwareBufferStatus")
            appendLine("Bitmap metadata:")
            appendLine("  " + referenceInfo)
            appendLine("  " + agslBitmapInfo)
            appendLine("  " + cpuBitmapInfo)
            appendLine("  Compare uses Bitmap.getPixels() logical ARGB values, not raw backing bytes.")
            appendLine()
            appendParityDetails(this, "AGSL output (must be independently validated)", requireNotNull(agslDiffResult))
            appendParityDetails(this, "Rust CPU Buffer", cpuDiff)
            appendParityDetails(this, "Rust CPU Direct Bitmap", directBitmapDiff)
            appendParityDetails(this, "Rust GPU", gpuDiff)
            appendParityDetails(this, "Rust GPU PBO", gpuPboDiff)
            hardwareBufferDiff?.let {
                appendParityDetails(this, "Rust GPU HardwareBuffer", it)
            }
            appendLine()
            appendLine("METHOD")
            appendLine("Rust CPU Buffer uses Bitmap.copyPixelsToBuffer/copyPixelsFromBuffer bulk copies.")
            appendLine("Rust CPU Direct Bitmap uses Android NDK lockPixels and parallel row-band processing with row-stride awareness.")
            appendLine("No Kotlin getPixels/setPixels or per-pixel channel conversion in timed Rust routes.")
            appendLine("CPU kernel timing excludes bitmap copies; full route includes both copies and output Bitmap creation.")
            appendLine("GPU full route includes upload, compute, synchronous client-memory readback and output Bitmap reconstruction.")
            appendLine("GPU dispatch timing is CPU submission time; completion is included in readback timing.")
            appendLine("PBO route includes fence wait, map and copy into the output buffer; it is a latency experiment, not overlapped batch throughput.")
            appendLine("HardwareBuffer route is marked PASS only when its output contains opaque non-black image data; otherwise it is reported as FAIL.")
            appendLine("Warm pass reuses AGSL HardwareRenderer/ImageReader and HardwareBuffer source sessions, plus Rust direct buffers/output Bitmap.")
            appendLine("AGSL output is compared against the independent Rust Direct Bitmap reference; a transparent AGSL frame cannot invalidate the other routes.")
            appendLine("PNG encoding and saving are excluded from all route timings.")
            appendLine("JPEG decode/EXIF excluded equally. Repeat on a cool device and compare medians.")
        }
        return result + "\n\nOUTPUTS\nPNG · Full resolution · encoding excluded from timings\n" +
            lastOutputFiles.joinToString("\n") { it.name }
    }

    private fun showOutputPreviews() {
        outputs.removeAllViews()
        val labels = listOf("AGSL OUTPUT", "DIFF · AGSL RGB", "DIFF · AGSL ALPHA", "RUST CPU · BUFFER", "DIFF · CPU BUFFER RGB", "DIFF · CPU BUFFER ALPHA", "RUST CPU · DIRECT BITMAP", "DIFF · DIRECT BITMAP RGB", "DIFF · DIRECT BITMAP ALPHA", "RUST GPU", "DIFF · GPU RGB", "DIFF · GPU ALPHA", "RUST GPU · PBO + FENCE", "DIFF · GPU PBO RGB", "DIFF · GPU PBO ALPHA", "RUST GPU · HARDWAREBUFFER", "DIFF · HARDWAREBUFFER RGB", "DIFF · HARDWAREBUFFER ALPHA")
        lastOutputFiles.forEachIndexed { index, file ->
            val label = TextView(this).apply {
                text = labels.getOrElse(index) { file.name }
                textSize = 14f
                setPadding(8, 12, 8, 4)
            }
            val image = ImageView(this).apply {
                adjustViewBounds = true
                scaleType = ImageView.ScaleType.FIT_CENTER
                val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
                BitmapFactory.decodeFile(file.absolutePath, bounds)
                var sample = 1
                while (bounds.outWidth / sample > 900 || bounds.outHeight / sample > 900) sample *= 2
                val preview = BitmapFactory.decodeFile(
                    file.absolutePath,
                    BitmapFactory.Options().apply { inSampleSize = sample }
                )
                setImageBitmap(preview)
                maxHeight = 520
            }
            val saveOne = Button(this).apply {
                text = "SAVE ${labels.getOrElse(index) { file.name }}"
                setOnClickListener { saveOutputFiles(listOf(file)) }
            }
            outputs.addView(label, params())
            outputs.addView(image, params())
            outputs.addView(saveOne, params())
        }
    }

    private fun saveOutputFiles(files: List<File>) {
        if (files.isEmpty()) return
        saveAll.isEnabled = false
        report.append("\n\nSAVING ${files.size} PNG FILE(S)…")
        worker.execute {
            val result = runCatching {
                files.map { file ->
                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                        val values = ContentValues().apply {
                            put(MediaStore.Images.Media.DISPLAY_NAME, file.name)
                            put(MediaStore.Images.Media.MIME_TYPE, "image/png")
                            put(
                                MediaStore.Images.Media.RELATIVE_PATH,
                                Environment.DIRECTORY_PICTURES + "/DELUSIONS Benchmark"
                            )
                            put(MediaStore.Images.Media.IS_PENDING, 1)
                        }
                        val uri = contentResolver.insert(
                            MediaStore.Images.Media.EXTERNAL_CONTENT_URI,
                            values
                        ) ?: error("MediaStore insert failed for ${file.name}")
                        try {
                            contentResolver.openOutputStream(uri, "w").use { output ->
                                requireNotNull(output) { "Cannot open output for ${file.name}" }
                                file.inputStream().buffered().use { input -> input.copyTo(output) }
                            }
                            contentResolver.update(
                                uri,
                                ContentValues().apply {
                                    put(MediaStore.Images.Media.IS_PENDING, 0)
                                },
                                null,
                                null
                            )
                            file.name
                        } catch (error: Throwable) {
                            contentResolver.delete(uri, null, null)
                            throw error
                        }
                    } else {
                        val parent = requireNotNull(
                            getExternalFilesDir(Environment.DIRECTORY_PICTURES)
                        ) { "App-specific Pictures directory unavailable" }
                        val directory = File(parent, "DELUSIONS Benchmark").apply { mkdirs() }
                        file.copyTo(File(directory, file.name), overwrite = true).name
                    }
                }
            }
            runOnUiThread {
                saveAll.isEnabled = lastOutputFiles.isNotEmpty()
                report.append(
                    result.fold(
                        onSuccess = { "\nSAVED TO Pictures/DELUSIONS Benchmark:\n" + it.joinToString("\n") },
                        onFailure = { "\nSAVE FAILED: ${it.javaClass.simpleName}: ${it.message}" }
                    )
                )
            }
        }
    }

    private fun runCpuRoute(
        source: Bitmap,
        pool: BenchmarkMemoryPool? = null
    ): CpuResult {
        val width = source.width
        val height = source.height
        val bytes = Math.multiplyExact(Math.multiplyExact(width, height), 4)
        val input = pool?.input ?: ByteBuffer.allocateDirect(bytes).order(ByteOrder.nativeOrder())
        val copyInNs = measureNanoTime {
            input.clear()
            source.copyPixelsToBuffer(input)
            input.position(0)
        }
        val kernelNs = measureNanoTime {
            check(NativePhotoEngine.nativeApplyGrey(input, width, height, width * 4) == 0) {
                "Rust JNI GREY failed"
            }
        }
        input.position(0)
        val output = pool?.outputBitmap ?: Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
        val copyOutNs = measureNanoTime { output.copyPixelsFromBuffer(input) }
        return CpuResult(output, copyInNs, kernelNs, copyOutNs)
    }

    private fun runDirectBitmapRoute(
        source: Bitmap,
        pool: BenchmarkMemoryPool? = null
    ): DirectBitmapResult {
        val output = pool?.outputBitmap
            ?: Bitmap.createBitmap(source.width, source.height, Bitmap.Config.ARGB_8888)
        val kernelNs = measureNanoTime {
            check(NativePhotoEngine.nativeApplyGreyBitmap(source, output) == 0) {
                "Rust NDK Bitmap GREY failed"
            }
        }
        return DirectBitmapResult(output, kernelNs)
    }

    private fun runHardwareBufferRoute(
        source: Bitmap,
        sourceSession: GpuLookRenderer.HardwareBufferSourceSession,
        session: GpuTextureSession,
        pool: BenchmarkMemoryPool? = null
    ): HardwareBufferResult {
        lateinit var image: android.media.Image
        val sourceNs = measureNanoTime { image = sourceSession.render() }
        val bytes = Math.multiplyExact(Math.multiplyExact(source.width, source.height), 4)
        val outputBuffer = pool?.output
            ?: ByteBuffer.allocateDirect(bytes).order(ByteOrder.nativeOrder())
        outputBuffer.clear()
        val timings = image.use {
            val hardwareBuffer = it.hardwareBuffer
                ?: error("ImageReader did not expose a HardwareBuffer")
            try {
                session.processHardwareBuffer(hardwareBuffer, outputBuffer)
            } finally {
                hardwareBuffer.close()
            }
        }
        outputBuffer.position(0)
        val output = pool?.outputBitmap
            ?: Bitmap.createBitmap(source.width, source.height, Bitmap.Config.ARGB_8888)
        val copyOutNs = measureNanoTime { output.copyPixelsFromBuffer(outputBuffer) }
        return HardwareBufferResult(
            output,
            sourceNs,
            timings.importNs,
            timings.computeNs,
            timings.readbackNs,
            copyOutNs
        )
    }

    private fun runGpuRoute(
        source: Bitmap,
        session: GpuTextureSession,
        pool: BenchmarkMemoryPool? = null,
        usePbo: Boolean = false
    ): GpuResult {
        val width = source.width
        val height = source.height
        val bytes = Math.multiplyExact(Math.multiplyExact(width, height), 4)
        val input = pool?.input ?: ByteBuffer.allocateDirect(bytes).order(ByteOrder.nativeOrder())
        val copyInNs = measureNanoTime {
            input.clear()
            source.copyPixelsToBuffer(input)
            input.position(0)
        }
        val uploadNs = measureNanoTime { session.upload(input) }
        val computeNs = measureNanoTime { session.applyGrey() }
        val outputBuffer = pool?.output
            ?: ByteBuffer.allocateDirect(bytes).order(ByteOrder.nativeOrder())
        val readbackNs = measureNanoTime {
            outputBuffer.clear()
            if (usePbo) session.readbackPbo(outputBuffer) else session.readback(outputBuffer)
        }
        outputBuffer.position(0)
        val output = pool?.outputBitmap
            ?: Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
        val copyOutNs = measureNanoTime { output.copyPixelsFromBuffer(outputBuffer) }
        return GpuResult(output, copyInNs, uploadNs, computeNs, readbackNs, copyOutNs)
    }

    private data class ChannelDiff(val maxDelta: Int, val different: Int, val mean: Double)
    private data class PixelSample(val x: Int, val y: Int, val reference: Int, val candidate: Int)
    private data class PixelDiff(
        val red: ChannelDiff,
        val green: ChannelDiff,
        val blue: ChannelDiff,
        val alpha: ChannelDiff,
        val pixelsDifferent: Int,
        val maxDelta: Int,
        val mean: Double,
        val referenceTransparent: Int,
        val candidateTransparent: Int,
        val referenceOpaque: Int,
        val candidateOpaque: Int,
        val referenceBlack: Int,
        val candidateBlack: Int,
        val referenceWhite: Int,
        val candidateWhite: Int,
        val referenceInfo: String,
        val candidateInfo: String,
        val samples: List<PixelSample>
    )

    private fun compare(reference: Bitmap, candidate: Bitmap): PixelDiff {
        require(reference.width == candidate.width && reference.height == candidate.height)
        require(reference.config == Bitmap.Config.ARGB_8888 && candidate.config == Bitmap.Config.ARGB_8888) {
            "Parity requires ARGB_8888: reference=${reference.config}, candidate=${candidate.config}"
        }
        val width = reference.width
        val height = reference.height
        val count = width.toLong() * height
        val a = IntArray(width)
        val b = IntArray(width)
        val max = IntArray(4)
        val different = LongArray(4)
        val sums = LongArray(4)
        var pixelsDifferent = 0L
        var maxDelta = 0
        var sumMax = 0L
        var refTransparent = 0
        var candidateTransparent = 0
        var refOpaque = 0
        var candidateOpaque = 0
        var referenceBlack = 0
        var candidateBlack = 0
        var referenceWhite = 0
        var candidateWhite = 0
        val samples = ArrayList<PixelSample>(10)
        for (y in 0 until height) {
            reference.getPixels(a, 0, width, 0, y, width, 1)
            candidate.getPixels(b, 0, width, 0, y, width, 1)
            for (x in 0 until width) {
                val av = a[x]
                val bv = b[x]
                val dr = abs(Color.red(av) - Color.red(bv))
                val dg = abs(Color.green(av) - Color.green(bv))
                val db = abs(Color.blue(av) - Color.blue(bv))
                val da = abs(Color.alpha(av) - Color.alpha(bv))
                max[0] = maxOf(max[0], dr); sums[0] += dr; if (dr > 1) different[0]++
                max[1] = maxOf(max[1], dg); sums[1] += dg; if (dg > 1) different[1]++
                max[2] = maxOf(max[2], db); sums[2] += db; if (db > 1) different[2]++
                max[3] = maxOf(max[3], da); sums[3] += da; if (da > 1) different[3]++
                val pixelDelta = maxOf(dr, dg, db, da)
                if (Color.alpha(av) == 0) refTransparent++
                if (Color.alpha(bv) == 0) candidateTransparent++
                if (Color.alpha(av) == 255) refOpaque++
                if (Color.alpha(bv) == 255) candidateOpaque++
                if (Color.red(av) <= 8 && Color.green(av) <= 8 && Color.blue(av) <= 8) referenceBlack++
                if (Color.red(bv) <= 8 && Color.green(bv) <= 8 && Color.blue(bv) <= 8) candidateBlack++
                if (Color.red(av) >= 247 && Color.green(av) >= 247 && Color.blue(av) >= 247) referenceWhite++
                if (Color.red(bv) >= 247 && Color.green(bv) >= 247 && Color.blue(bv) >= 247) candidateWhite++
                if (pixelDelta > 1) {
                    pixelsDifferent++
                    if (samples.size < 10) samples += PixelSample(x, y, av, bv)
                }
                maxDelta = maxOf(maxDelta, pixelDelta)
                sumMax += pixelDelta
            }
        }
        fun channel(i: Int) = ChannelDiff(max[i], different[i].toInt(), sums[i].toDouble() / count)
        return PixelDiff(
            channel(0), channel(1), channel(2), channel(3),
            pixelsDifferent.toInt(), maxDelta, sumMax.toDouble() / count,
            refTransparent, candidateTransparent, refOpaque, candidateOpaque,
            referenceBlack, candidateBlack, referenceWhite, candidateWhite,
            bitmapDiagnostics("Reference", reference),
            bitmapDiagnostics("Candidate", candidate),
            samples
        )
    }

    /** RGB-only heat map. Alpha is visualized separately so it cannot hide RGB errors. */
    private fun rgbDiffMap(reference: Bitmap, candidate: Bitmap): Bitmap {
        require(reference.width == candidate.width && reference.height == candidate.height)
        val width = reference.width
        val height = reference.height
        val a = IntArray(width)
        val b = IntArray(width)
        val row = IntArray(width)
        val output = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
        for (y in 0 until height) {
            reference.getPixels(a, 0, width, 0, y, width, 1)
            candidate.getPixels(b, 0, width, 0, y, width, 1)
            for (x in 0 until width) {
                val delta = maxOf(
                    abs(Color.red(a[x]) - Color.red(b[x])),
                    abs(Color.green(a[x]) - Color.green(b[x])),
                    abs(Color.blue(a[x]) - Color.blue(b[x]))
                )
                val heat = (delta * 4).coerceAtMost(255)
                row[x] = Color.rgb(heat, heat, heat)
            }
            output.setPixels(row, 0, width, 0, y, width, 1)
        }
        return output
    }

    /** Alpha-only grayscale heat map. */
    private fun alphaDiffMap(reference: Bitmap, candidate: Bitmap): Bitmap {
        require(reference.width == candidate.width && reference.height == candidate.height)
        val width = reference.width
        val height = reference.height
        val a = IntArray(width)
        val b = IntArray(width)
        val row = IntArray(width)
        val output = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
        for (y in 0 until height) {
            reference.getPixels(a, 0, width, 0, y, width, 1)
            candidate.getPixels(b, 0, width, 0, y, width, 1)
            for (x in 0 until width) {
                val delta = abs(Color.alpha(a[x]) - Color.alpha(b[x]))
                row[x] = Color.rgb(delta, delta, delta)
            }
            output.setPixels(row, 0, width, 0, y, width, 1)
        }
        return output
    }

    private fun rgba(value: Int): String =
        "${Color.red(value)},${Color.green(value)},${Color.blue(value)},${Color.alpha(value)}"

    private fun appendParityDetails(out: StringBuilder, label: String, diff: PixelDiff) {
        fun channel(name: String, value: ChannelDiff) {
            out.appendLine("  $name: max=${value.maxDelta}, >1=${value.different}, mean=${String.format(Locale.US, "%.4f", value.mean)}")
        }
        out.appendLine("$label channel diagnostics:")
        out.appendLine("  ${diff.referenceInfo}")
        out.appendLine("  ${diff.candidateInfo}")
        out.appendLine("  Near-black pixels (RGB <= 8): reference=${diff.referenceBlack}, candidate=${diff.candidateBlack}")
        out.appendLine("  Near-white pixels (RGB >= 247): reference=${diff.referenceWhite}, candidate=${diff.candidateWhite}")
        channel("R", diff.red); channel("G", diff.green); channel("B", diff.blue); channel("A", diff.alpha)
        out.appendLine("  Pixels >1: ${diff.pixelsDifferent} · max RGBA delta: ${diff.maxDelta} · mean max-channel delta: ${String.format(Locale.US, "%.4f", diff.mean)}")
        out.appendLine("  Alpha counts · reference transparent/opaque: ${diff.referenceTransparent}/${diff.referenceOpaque} · candidate: ${diff.candidateTransparent}/${diff.candidateOpaque}")
        diff.samples.forEachIndexed { index, sample ->
            out.appendLine("  Sample ${index + 1} @(${sample.x},${sample.y}) Reference=[${rgba(sample.reference)}] Candidate=[${rgba(sample.candidate)}]")
        }
    }

    private fun bitmapDiagnostics(label: String, bitmap: Bitmap): String {
        val rowBytes = bitmap.rowBytes
        val minRowBytes = Math.multiplyExact(bitmap.width, 4)
        return "$label: config=${bitmap.config}, size=${bitmap.width}x${bitmap.height}, rowBytes=$rowBytes, minRowBytes=$minRowBytes, byteCount=${bitmap.byteCount}, hasAlpha=${bitmap.hasAlpha()}, premultiplied=${bitmap.isPremultiplied}, colorSpace=${bitmap.colorSpace}"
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
