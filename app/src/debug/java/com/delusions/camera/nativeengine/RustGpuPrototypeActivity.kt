package com.delusions.camera.nativeengine

import android.app.Activity
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Color
import android.net.Uri
import android.os.Bundle
import android.view.ViewGroup
import android.widget.Button
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import java.nio.ByteBuffer
import java.util.concurrent.Executors
import kotlin.math.abs
import kotlin.system.measureNanoTime

/** Debug-only photo comparison harness. It never changes the production camera pipeline. */
class RustGpuPrototypeActivity : Activity() {
    private val worker = Executors.newSingleThreadExecutor()
    private var selectedPhoto: Uri? = null
    private lateinit var chooseButton: Button
    private lateinit var runButton: Button
    private lateinit var output: TextView
    private lateinit var cpuImage: ImageView
    private lateinit var gpuImage: ImageView

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        title = "DELUSIONS | Rust GPU Prototype"
        chooseButton = Button(this).apply {
            text = "CHOOSE PHOTO"
            setOnClickListener {
                val intent = Intent(Intent.ACTION_OPEN_DOCUMENT).apply {
                    addCategory(Intent.CATEGORY_OPENABLE)
                    type = "image/*"
                }
                startActivityForResult(intent, REQUEST_PHOTO)
            }
        }
        runButton = Button(this).apply {
            text = "PROCESS PHOTO: RUST CPU / GPU"
            isEnabled = false
            setOnClickListener { processSelectedPhoto() }
        }
        output = TextView(this).apply {
            textSize = 13f
            typeface = android.graphics.Typeface.MONOSPACE
            text = "EXPERIMENTAL PHOTO ENGINE\n\nChoose a photo. The prototype scales its longest edge to at most 1536 px, then processes identical RGBA8 pixels through Rust tiled CPU and GLES 3.1 compute.\n\nNo camera or production files are modified."
            setPadding(20, 16, 20, 16)
        }
        cpuImage = makeImageView()
        gpuImage = makeImageView()
        val layout = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            addView(chooseButton, matchWrap())
            addView(runButton, matchWrap())
            addView(output, matchWrap())
            addView(TextView(this@RustGpuPrototypeActivity).apply { text = "RUST CPU OUTPUT"; textSize = 12f; setPadding(16, 12, 16, 4) }, matchWrap())
            addView(cpuImage, matchWrap())
            addView(TextView(this@RustGpuPrototypeActivity).apply { text = "GLES GPU OUTPUT"; textSize = 12f; setPadding(16, 12, 16, 4) }, matchWrap())
            addView(gpuImage, matchWrap())
        }
        setContentView(ScrollView(this).apply { addView(layout) })
    }

    private fun makeImageView() = ImageView(this).apply {
        adjustViewBounds = true
        scaleType = ImageView.ScaleType.FIT_CENTER
        setBackgroundColor(Color.rgb(24, 24, 27))
    }

    private fun matchWrap() = LinearLayout.LayoutParams(
        ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT
    )

    @Deprecated("Uses the platform document picker result for broad API 26 compatibility")
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        if (requestCode == REQUEST_PHOTO && resultCode == RESULT_OK) {
            selectedPhoto = data?.data
            runButton.isEnabled = selectedPhoto != null
            output.text = if (selectedPhoto != null) {
                "PHOTO SELECTED\nReady to run the same source pixels through Rust CPU and GLES GPU."
            } else {
                "No photo selected."
            }
        }
    }

    private fun processSelectedPhoto() {
        val uri = selectedPhoto ?: return
        chooseButton.isEnabled = false
        runButton.isEnabled = false
        output.text = "Decoding and processing photo...\nPlease keep the app in foreground."
        worker.execute {
            val result = runCatching { executePhotoComparison(uri) }
            runOnUiThread {
                chooseButton.isEnabled = true
                runButton.isEnabled = selectedPhoto != null
                result.onSuccess { comparison ->
                    cpuImage.setImageBitmap(comparison.cpuBitmap)
                    gpuImage.setImageBitmap(comparison.gpuBitmap)
                    output.text = comparison.report
                }.onFailure {
                    output.text = "FAILED: ${it.javaClass.simpleName}: ${it.message}"
                }
            }
        }
    }

    private data class Comparison(
        val cpuBitmap: Bitmap,
        val gpuBitmap: Bitmap,
        val report: String
    )

    private fun executePhotoComparison(uri: Uri): Comparison {
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        contentResolver.openInputStream(uri).use { stream ->
            requireNotNull(stream) { "Unable to open selected photo" }
            BitmapFactory.decodeStream(stream, null, bounds)
        }
        require(bounds.outWidth > 0 && bounds.outHeight > 0) { "Unsupported or unreadable image" }
        var sample = 1
        while (maxOf(bounds.outWidth, bounds.outHeight) / sample > MAX_EDGE) sample *= 2
        val decoded = contentResolver.openInputStream(uri).use { stream ->
            requireNotNull(stream) { "Unable to reopen selected photo" }
            BitmapFactory.decodeStream(stream, null, BitmapFactory.Options().apply {
                inSampleSize = sample
                inPreferredConfig = Bitmap.Config.ARGB_8888
            })
        } ?: error("Image decode failed")
        val bitmap = if (decoded.config == Bitmap.Config.ARGB_8888) decoded
            else decoded.copy(Bitmap.Config.ARGB_8888, false) ?: error("ARGB_8888 conversion failed")
        val width = bitmap.width
        val height = bitmap.height
        val count = Math.multiplyExact(width, height)
        val byteCount = Math.multiplyExact(count, 4)
        val argb = IntArray(count)
        bitmap.getPixels(argb, 0, width, 0, 0, width, height)
        val source = ByteBuffer.allocateDirect(byteCount)
        for (pixel in argb) {
            source.put(Color.red(pixel).toByte())
            source.put(Color.green(pixel).toByte())
            source.put(Color.blue(pixel).toByte())
            source.put(Color.alpha(pixel).toByte())
        }
        source.position(0)

        val cpuBuffer = ByteBuffer.allocateDirect(byteCount)
        cpuBuffer.put(source.duplicate().apply { position(0) }).position(0)
        val cpuNs = measureNanoTime {
            check(NativePhotoEngine.nativeApplyExposureTiled(cpuBuffer, width, height, width * 4, EXPOSURE, 0) == 0) {
                "Rust tiled processing returned an error"
            }
        }

        var uploadNs = 0L
        var computeNs = 0L
        var readbackNs = 0L
        val gpuBuffer = GpuTextureSession(width, height).use { gpu ->
            uploadNs = measureNanoTime { gpu.upload(source) }
            computeNs = measureNanoTime {
                gpu.applyExposure(GPU_PASS_ONE)
                gpu.applyExposure(GPU_PASS_TWO)
            }
            lateinit var readback: ByteBuffer
            readbackNs = measureNanoTime { readback = gpu.readback() }
            readback
        }

        val cpuPixels = IntArray(count)
        val gpuPixels = IntArray(count)
        var maxDelta = 0
        var totalDelta = 0L
        var differentPixels = 0
        for (i in 0 until count) {
            val offset = i * 4
            val cr = cpuBuffer.get(offset).toInt() and 255
            val cg = cpuBuffer.get(offset + 1).toInt() and 255
            val cb = cpuBuffer.get(offset + 2).toInt() and 255
            val ca = cpuBuffer.get(offset + 3).toInt() and 255
            val gr = gpuBuffer.get(offset).toInt() and 255
            val gg = gpuBuffer.get(offset + 1).toInt() and 255
            val gb = gpuBuffer.get(offset + 2).toInt() and 255
            val ga = gpuBuffer.get(offset + 3).toInt() and 255
            cpuPixels[i] = Color.argb(ca, cr, cg, cb)
            gpuPixels[i] = Color.argb(ga, gr, gg, gb)
            val delta = maxOf(abs(cr - gr), abs(cg - gg), abs(cb - gb), abs(ca - ga))
            if (delta > maxDelta) maxDelta = delta
            totalDelta += delta
            if (delta > 1) differentPixels++
        }
        val cpuBitmap = Bitmap.createBitmap(cpuPixels, width, height, Bitmap.Config.ARGB_8888)
        val gpuBitmap = Bitmap.createBitmap(gpuPixels, width, height, Bitmap.Config.ARGB_8888)
        fun ms(ns: Long) = "%.2f ms".format(ns / 1_000_000.0)
        val report = buildString {
            appendLine("REAL PHOTO COMPARISON")
            appendLine("$width x $height | RGBA8 | ${byteCount / 1024} KiB per buffer")
            appendLine("Source: scaled for prototype (max edge $MAX_EDGE px)")
            appendLine()
            appendLine("Rust tiled CPU: ${ms(cpuNs)}")
            appendLine("GPU upload:     ${ms(uploadNs)}")
            appendLine("GPU compute x2: ${ms(computeNs)}")
            appendLine("GPU readback:   ${ms(readbackNs)}")
            appendLine()
            appendLine("Max channel delta: $maxDelta")
            appendLine("Pixels delta > 1:  $differentPixels / $count")
            appendLine("Mean max-channel delta: ${"%.3f".format(totalDelta.toDouble() / count)}")
            appendLine()
            appendLine("Both paths apply exposure 1.5; GPU keeps the texture resident between two passes.")
            appendLine("GPU upload and readback are included separately, not hidden.")
            appendLine("Exploratory timings; one run, no warm-up or thermal normalization.")
        }
        if (bitmap !== decoded) bitmap.recycle()
        decoded.recycle()
        return Comparison(cpuBitmap, gpuBitmap, report)
    }

    override fun onDestroy() {
        worker.shutdownNow()
        super.onDestroy()
    }

    companion object {
        private const val REQUEST_PHOTO = 41
        private const val MAX_EDGE = 1536
        private const val EXPOSURE = 1.5f
        private const val GPU_PASS_ONE = 1.25f
        private const val GPU_PASS_TWO = 1.2f
    }
}
