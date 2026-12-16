package com.delusions.camera.nativeengine

import android.app.Activity
import android.content.ClipData
import android.content.ClipboardManager
import android.content.ContentValues
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Color
import android.graphics.Matrix
import android.os.Build
import android.os.Bundle
import android.os.Environment
import android.provider.MediaStore
import android.view.ViewGroup
import android.widget.Button
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import androidx.exifinterface.media.ExifInterface
import com.delusions.camera.look.GpuLookRenderer
import com.delusions.camera.look.Look
import com.delusions.camera.preview.PreviewShaders
import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.Locale
import java.util.concurrent.Executors
import kotlin.system.measureNanoTime

/** DISSOLVE benchmark: identical effect, three compute routes, two modes. */
class DissolvePipelineBenchmarkActivity : Activity() {
    private val worker = Executors.newSingleThreadExecutor()
    private var selectedFile: File? = null
    private lateinit var chooseButton: Button
    private lateinit var lookButton: Button
    private lateinit var pipelineButton: Button
    private lateinit var copyButton: Button
    private lateinit var report: TextView
    private val shader by lazy { PreviewShaders.build(Look.DISSOLVE, false) }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        title = "DELUSIONS | DISSOLVE BENCH"
        chooseButton = Button(this).apply {
            text = "CHOOSE TEST PHOTO"
            setOnClickListener {
                val intent = Intent(Intent.ACTION_OPEN_DOCUMENT).apply {
                    addCategory(Intent.CATEGORY_OPENABLE)
                    type = "image/*"
                }
                startActivityForResult(intent, REQUEST_PHOTO)
            }
        }
        lookButton = Button(this).apply {
            text = "1 · LOOK BENCHMARK"
            isEnabled = false
            setOnClickListener { startRun(false) }
        }
        pipelineButton = Button(this).apply {
            text = "2 · FULL PIPELINE BENCHMARK"
            isEnabled = false
            setOnClickListener { startRun(true) }
        }
        copyButton = Button(this).apply {
            text = "COPY REPORT"
            isEnabled = false
            setOnClickListener {
                val clipboard = getSystemService(CLIPBOARD_SERVICE) as ClipboardManager
                clipboard.setPrimaryClip(ClipData.newPlainText("DISSOLVE benchmark", report.text))
                text = "COPIED"
                postDelayed({ text = "COPY REPORT" }, 1200)
            }
        }
        report = TextView(this).apply {
            textSize = 13f
            typeface = android.graphics.Typeface.MONOSPACE
            setPadding(18, 18, 18, 24)
            text = "DELUSIONS · DISSOLVE BENCHMARK v1\n\nAGSL · Rust CPU Direct Bitmap · GLSL GLES Compute\n\nChoose a photo to begin. Full pipeline includes JPEG encoding and metadata."
        }
        val content = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            addView(chooseButton, params())
            addView(lookButton, params())
            addView(pipelineButton, params())
            addView(copyButton, params())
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
        if (requestCode != REQUEST_PHOTO || resultCode != RESULT_OK) return
        val uri = data?.data ?: return
        chooseButton.isEnabled = false
        report.text = "Copying source photo…"
        worker.execute {
            val result = runCatching {
                val file = File(cacheDir, "dissolve_benchmark_source_" + System.currentTimeMillis() + ".img")
                contentResolver.openInputStream(uri).use { input ->
                    requireNotNull(input) { "Cannot open selected photo" }
                    file.outputStream().buffered().use { output -> input.copyTo(output) }
                }
                file
            }
            runOnUiThread {
                chooseButton.isEnabled = true
                selectedFile = result.getOrNull()
                lookButton.isEnabled = selectedFile != null
                pipelineButton.isEnabled = selectedFile != null
                report.text = result.fold(
                    { "SOURCE READY\n" + it.length() / 1024 + " KB\n\nAGSL · Rust CPU Direct Bitmap · GLSL GLES Compute" },
                    { "SOURCE FAILED: " + it.javaClass.simpleName + ": " + it.message }
                )
            }
        }
    }

    private fun startRun(fullPipeline: Boolean) {
        val source = selectedFile ?: return
        chooseButton.isEnabled = false
        lookButton.isEnabled = false
        pipelineButton.isEnabled = false
        copyButton.isEnabled = false
        report.text = if (fullPipeline) "Preparing full pipeline benchmark…" else "Preparing isolated Look benchmark…"
        worker.execute {
            val result = runCatching {
                if (fullPipeline) runFullPipeline(source) else runLookBenchmark(source)
            }
            runOnUiThread {
                chooseButton.isEnabled = true
                lookButton.isEnabled = selectedFile != null
                pipelineButton.isEnabled = selectedFile != null
                copyButton.isEnabled = result.isSuccess
                report.text = result.getOrElse {
                    "BENCHMARK FAILED\n" + it.javaClass.simpleName + ": " + it.message
                }
            }
        }
    }

    private enum class Route(val title: String) {
        AGSL("AGSL"), RUST("RUST CPU DIRECT BITMAP"), GLES("GLSL GLES COMPUTE")
    }

    private class AgslDissolveRunner(source: Bitmap, shader: String) : AutoCloseable {
        private val session = GpuLookRenderer.Session(source, shader)
        fun process(): Bitmap = session.render()
        override fun close() = session.close()
    }

    private class GlesDissolveRunner(width: Int, height: Int) : AutoCloseable {
        private val session = GpuTextureSession(width, height)
        private val input = ByteBuffer.allocateDirect(Math.multiplyExact(Math.multiplyExact(width, height), 4))
            .order(ByteOrder.nativeOrder())
        private val output = ByteBuffer.allocateDirect(Math.multiplyExact(Math.multiplyExact(width, height), 4))
            .order(ByteOrder.nativeOrder())
        val renderer: String get() = session.glesRenderer + " · " + session.glesVersion

        fun process(source: Bitmap): Bitmap {
            input.clear()
            source.copyPixelsToBuffer(input)
            input.position(0)
            session.upload(input)
            session.applyDissolve()
            output.clear()
            session.readback(output)
            output.position(0)
            return Bitmap.createBitmap(source.width, source.height, Bitmap.Config.ARGB_8888).also {
                it.copyPixelsFromBuffer(output)
            }
        }

        override fun close() = session.close()
    }

    private fun decodeUpright(file: File): Bitmap {
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeFile(file.absolutePath, bounds)
        require(bounds.outWidth > 0 && bounds.outHeight > 0) { "Invalid image dimensions" }
        require(bounds.outWidth.toLong() * bounds.outHeight.toLong() <= MAX_PIXELS) {
            "Photo exceeds benchmark limit of 16 MP"
        }
        val decoded = BitmapFactory.decodeFile(
            file.absolutePath,
            BitmapFactory.Options().apply {
                inPreferredConfig = Bitmap.Config.ARGB_8888
                inMutable = true
            }
        ) ?: error("Image decode failed")
        return orient(file, decoded)
    }

    private fun orient(file: File, decoded: Bitmap): Bitmap {
        val orientation = ExifInterface(file.absolutePath).getAttributeInt(
            ExifInterface.TAG_ORIENTATION, ExifInterface.ORIENTATION_NORMAL
        )
        val matrix = Matrix()
        when (orientation) {
            ExifInterface.ORIENTATION_ROTATE_90 -> matrix.setRotate(90f)
            ExifInterface.ORIENTATION_ROTATE_180 -> matrix.setRotate(180f)
            ExifInterface.ORIENTATION_ROTATE_270 -> matrix.setRotate(270f)
            ExifInterface.ORIENTATION_FLIP_HORIZONTAL -> matrix.setScale(-1f, 1f)
            ExifInterface.ORIENTATION_FLIP_VERTICAL -> matrix.setScale(1f, -1f)
            ExifInterface.ORIENTATION_TRANSPOSE -> { matrix.setRotate(90f); matrix.postScale(-1f, 1f) }
            ExifInterface.ORIENTATION_TRANSVERSE -> { matrix.setRotate(270f); matrix.postScale(-1f, 1f) }
        }
        if (matrix.isIdentity) return decoded
        val upright = Bitmap.createBitmap(decoded, 0, 0, decoded.width, decoded.height, matrix, true)
        if (upright !== decoded) decoded.recycle()
        return upright
    }

    private fun applyRoute(route: Route, source: Bitmap, gles: GlesDissolveRunner?): Bitmap {
        return when (route) {
            Route.AGSL -> GpuLookRenderer.render(source, shader)
            Route.RUST -> Bitmap.createBitmap(source.width, source.height, Bitmap.Config.ARGB_8888).also { output ->
                check(NativePhotoEngine.nativeApplyDissolveBitmap(source, output) == 0) {
                    "Rust Direct Bitmap DISSOLVE failed"
                }
            }
            Route.GLES -> requireNotNull(gles) { "GLSL backend unavailable" }.process(source)
        }
    }

    private fun runLookBenchmark(file: File): String {
        check(GpuLookRenderer.isSupported()) { "AGSL benchmark requires Android 13 or newer" }
        val source = decodeUpright(file)
        val agslInitStart = System.nanoTime()
        val agsl = AgslDissolveRunner(source, shader)
        val agslInitNs = System.nanoTime() - agslInitStart
        val glesInitStart = System.nanoTime()
        val gles = GlesDissolveRunner(source.width, source.height)
        val glesInitNs = System.nanoTime() - glesInitStart
        try {
            fun render(route: Route): Bitmap = when (route) {
                Route.AGSL -> agsl.process()
                Route.RUST -> applyRoute(route, source, gles)
                Route.GLES -> gles.process(source)
            }
            val report = StringBuilder()
            report.appendLine("DELUSIONS · DISSOLVE LOOK BENCHMARK")
            report.appendLine("Image: " + source.width + " × " + source.height + " · " + source.width.toLong() * source.height + " px")
            report.appendLine("GL: " + gles.renderer)
            report.appendLine("Warm-ups: " + LOOK_WARMUPS + " · measured rounds: " + LOOK_ROUNDS)
            report.appendLine("Session initialization excluded from steady-state Look timings:")
            report.appendLine("  AGSL session init: " + nsToMs(agslInitNs) + " ms")
            report.appendLine("  GLES context/resources init: " + nsToMs(glesInitNs) + " ms")
            report.appendLine("Timing includes route-specific upload/readback and output Bitmap creation.")
            val reference = agsl.process()
            for (route in Route.values()) {
                repeat(LOOK_WARMUPS) { render(route).recycle() }
                val samples = ArrayList<Long>(LOOK_ROUNDS)
                repeat(LOOK_ROUNDS) {
                    val started = System.nanoTime()
                    val output = render(route)
                    samples += System.nanoTime() - started
                    output.recycle()
                }
                val checkOutput = if (route == Route.AGSL) reference else render(route)
                val diff = sampledDifference(reference, checkOutput)
                if (route != Route.AGSL) checkOutput.recycle()
                report.appendLine()
                report.appendLine(route.title)
                report.appendLine("  median: " + medianMs(samples) + " ms · P95: " + p95Ms(samples) + " ms")
                report.appendLine("  sampled RGB delta vs AGSL: mean=" + String.format(Locale.US, "%.3f", diff.first) + " · max=" + diff.second)
            }
            reference.recycle()
            report.appendLine()
            report.appendLine("DISSOLVE is ported independently to Rust and GLSL. Visual parity must be judged separately from timing.")
            return report.toString()
        } finally {
            agsl.close()
            gles.close()
            source.recycle()
        }
    }

    private data class PipelineSample(
        val decode: Long, val orientation: Long, val look: Long,
        val encode: Long, val metadata: Long, val total: Long
    )

    private fun runOnePipeline(
        sourceFile: File, outputFile: File, route: Route, gles: GlesDissolveRunner?
    ): PipelineSample {
        val totalStart = System.nanoTime()
        var bitmap: Bitmap? = null
        try {
            val decodeStart = System.nanoTime()
            val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            BitmapFactory.decodeFile(sourceFile.absolutePath, bounds)
            require(bounds.outWidth > 0 && bounds.outHeight > 0) { "Invalid source image" }
            require(bounds.outWidth.toLong() * bounds.outHeight.toLong() <= MAX_PIXELS) { "Image exceeds 16 MP" }
            val decoded = BitmapFactory.decodeFile(
                sourceFile.absolutePath,
                BitmapFactory.Options().apply { inPreferredConfig = Bitmap.Config.ARGB_8888; inMutable = true }
            ) ?: error("Decode failed")
            val decodeNs = System.nanoTime() - decodeStart

            val orientationStart = System.nanoTime()
            val upright = orient(sourceFile, decoded)
            val orientationNs = System.nanoTime() - orientationStart
            bitmap = upright

            val lookStart = System.nanoTime()
            val effected = applyRoute(route, upright, gles)
            val lookNs = System.nanoTime() - lookStart
            upright.recycle()
            bitmap = effected

            val encodeStart = System.nanoTime()
            outputFile.outputStream().buffered().use { output ->
                check(effected.compress(Bitmap.CompressFormat.JPEG, JPEG_QUALITY, output)) {
                    "JPEG encode failed for " + route.title
                }
            }
            val encodeNs = System.nanoTime() - encodeStart

            val metadataStart = System.nanoTime()
            copyMetadataAndNormalizeOrientation(sourceFile, outputFile)
            val metadataNs = System.nanoTime() - metadataStart

            return PipelineSample(
                decodeNs, orientationNs, lookNs, encodeNs, metadataNs,
                System.nanoTime() - totalStart
            )
        } finally {
            bitmap?.let { if (!it.isRecycled) it.recycle() }
        }
    }

    private fun copyMetadataAndNormalizeOrientation(source: File, output: File) {
        val from = ExifInterface(source.absolutePath)
        val to = ExifInterface(output.absolutePath)
        val tags = arrayOf(
            ExifInterface.TAG_DATETIME, ExifInterface.TAG_DATETIME_ORIGINAL,
            ExifInterface.TAG_DATETIME_DIGITIZED, ExifInterface.TAG_OFFSET_TIME,
            ExifInterface.TAG_OFFSET_TIME_ORIGINAL, ExifInterface.TAG_OFFSET_TIME_DIGITIZED,
            ExifInterface.TAG_MAKE, ExifInterface.TAG_MODEL
        )
        tags.forEach { tag -> from.getAttribute(tag)?.let { to.setAttribute(tag, it) } }
        to.setAttribute(ExifInterface.TAG_ORIENTATION, ExifInterface.ORIENTATION_NORMAL.toString())
        to.saveAttributes()
    }

    private fun runFullPipeline(file: File): String {
        check(GpuLookRenderer.isSupported()) { "AGSL benchmark requires Android 13 or newer" }
        val probe = decodeUpright(file)
        val glesInitStart = System.nanoTime()
        val gles = GlesDissolveRunner(probe.width, probe.height)
        val glesInitNs = System.nanoTime() - glesInitStart
        probe.recycle()
        try {
            val report = StringBuilder()
            report.appendLine("DELUSIONS · DISSOLVE FULL PIPELINE")
            report.appendLine("Source: " + file.name + " · " + file.length() / 1024 + " KB")
            report.appendLine("Normalized dimensions: " + glesDimensions(file))
            report.appendLine("GL: " + gles.renderer)
            report.appendLine("JPEG quality: " + JPEG_QUALITY + " · warm-ups: " + PIPELINE_WARMUPS + " · measured rounds: " + PIPELINE_ROUNDS)
            report.appendLine("Stages: Decode → Orientation → Look → JPEG Encode → Metadata")
            report.appendLine("Gallery publication is measured separately after repeated pipeline runs.")
            report.appendLine("GL session initialization: " + nsToMs(glesInitNs) + " ms")
            for (route in Route.values()) {
                repeat(PIPELINE_WARMUPS) { index ->
                    val temp = File(cacheDir, "dissolve_warm_" + route.name + "_" + index + ".jpg")
                    runOnePipeline(file, temp, route, gles)
                    temp.delete()
                }
                val samples = ArrayList<PipelineSample>(PIPELINE_ROUNDS)
                var finalOutput: File? = null
                repeat(PIPELINE_ROUNDS) { round ->
                    val temp = File(cacheDir, "DISSOLVE_BENCH_" + route.name + "_" + System.currentTimeMillis() + "_" + round + ".jpg")
                    samples += runOnePipeline(file, temp, route, gles)
                    finalOutput?.delete()
                    finalOutput = temp
                }
                val saved = requireNotNull(finalOutput)
                val publishStart = System.nanoTime()
                val publishedName = publishToGallery(saved, route)
                val publishNs = System.nanoTime() - publishStart
                report.appendLine()
                report.appendLine(route.title)
                report.appendLine("  Decode median: " + medianStage(samples) { it.decode } + " ms")
                report.appendLine("  Orientation median: " + medianStage(samples) { it.orientation } + " ms")
                report.appendLine("  Look median: " + medianStage(samples) { it.look } + " ms")
                report.appendLine("  JPEG encode median: " + medianStage(samples) { it.encode } + " ms")
                report.appendLine("  Metadata median: " + medianStage(samples) { it.metadata } + " ms")
                report.appendLine("  Full pipeline median: " + medianStage(samples) { it.total } + " ms · P95: " + p95Stage(samples) { it.total } + " ms")
                report.appendLine("  Gallery publish: " + nsToMs(publishNs) + " ms · " + publishedName)
                saved.delete()
            }
            report.appendLine()
            report.appendLine("Queue wait is excluded: this benchmark starts after the source file is available. Production shutter-to-result latency needs a separate capture-queue measurement.")
            report.appendLine("No backend is a winner until visual parity and repeated thermal runs are checked on-device.")
            return report.toString()
        } finally {
            gles.close()
        }
    }

    private fun glesDimensions(file: File): String {
        val bitmap = decodeUpright(file)
        return try { bitmap.width.toString() + " × " + bitmap.height } finally { bitmap.recycle() }
    }

    private fun publishToGallery(file: File, route: Route): String {
        val name = "DELUSIONS_DISSOLVE_" + route.name + "_" + System.currentTimeMillis() + ".jpg"
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            val values = ContentValues().apply {
                put(MediaStore.Images.Media.DISPLAY_NAME, name)
                put(MediaStore.Images.Media.MIME_TYPE, "image/jpeg")
                put(MediaStore.Images.Media.RELATIVE_PATH, Environment.DIRECTORY_PICTURES + "/DELUSIONS Benchmark")
                put(MediaStore.Images.Media.IS_PENDING, 1)
            }
            val uri = contentResolver.insert(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, values)
                ?: error("MediaStore insert failed")
            try {
                contentResolver.openOutputStream(uri, "w").use { output ->
                    requireNotNull(output) { "Gallery output unavailable" }
                    file.inputStream().buffered().use { input -> input.copyTo(output) }
                }
                contentResolver.update(uri, ContentValues().apply {
                    put(MediaStore.Images.Media.IS_PENDING, 0)
                }, null, null)
            } catch (error: Throwable) {
                contentResolver.delete(uri, null, null)
                throw error
            }
        } else {
            val parent = getExternalFilesDir(Environment.DIRECTORY_PICTURES)
                ?: error("App-specific Pictures directory unavailable")
            val directory = File(parent, "DELUSIONS Benchmark").apply { mkdirs() }
            file.copyTo(File(directory, name), overwrite = true)
        }
        return name
    }

    private fun sampledDifference(reference: Bitmap, candidate: Bitmap): Pair<Double, Int> {
        val xs = 48
        val ys = 48
        var total = 0L
        var count = 0
        var max = 0
        for (iy in 0 until ys) for (ix in 0 until xs) {
            val x = ((ix.toLong() * (reference.width - 1)) / (xs - 1)).toInt()
            val y = ((iy.toLong() * (reference.height - 1)) / (ys - 1)).toInt()
            val a = reference.getPixel(x, y)
            val b = candidate.getPixel(x, y)
            val delta = maxOf(
                kotlin.math.abs(Color.red(a) - Color.red(b)),
                kotlin.math.abs(Color.green(a) - Color.green(b)),
                kotlin.math.abs(Color.blue(a) - Color.blue(b))
            )
            total += delta
            max = maxOf(max, delta)
            count++
        }
        return total.toDouble() / count to max
    }

    private fun medianMs(values: List<Long>) = nsToMs(values.sorted()[values.size / 2])
    private fun p95Ms(values: List<Long>) = nsToMs(values.sorted()[((values.size * 0.95).toInt()).coerceAtMost(values.lastIndex)])
    private fun medianStage(values: List<PipelineSample>, pick: (PipelineSample) -> Long) =
        nsToMs(values.map(pick).sorted()[values.size / 2])
    private fun p95Stage(values: List<PipelineSample>, pick: (PipelineSample) -> Long) =
        nsToMs(values.map(pick).sorted()[((values.size * 0.95).toInt()).coerceAtMost(values.lastIndex)])
    private fun nsToMs(value: Long) = String.format(Locale.US, "%.2f", value / 1_000_000.0)

    override fun onDestroy() {
        worker.shutdownNow()
        super.onDestroy()
    }

    companion object {
        private const val REQUEST_PHOTO = 74
        private const val MAX_PIXELS = 16_000_000L
        private const val JPEG_QUALITY = 95
        private const val LOOK_WARMUPS = 3
        private const val LOOK_ROUNDS = 10
        private const val PIPELINE_WARMUPS = 1
        private const val PIPELINE_ROUNDS = 5
    }
}
