package com.delusions.camera.look

import android.graphics.Bitmap
import com.delusions.camera.diagnostics.DebugLog
import java.util.concurrent.ConcurrentLinkedQueue
import java.util.concurrent.Callable
import java.util.concurrent.ExecutionException
import java.util.concurrent.Executors
import java.util.concurrent.Future
import kotlin.math.ceil
import kotlin.math.max
import kotlin.math.min

/**
 * Experimental bounded row scheduler for the parallel image pipeline.
 *
 * Bitmap access is serialized because mutable Bitmap instances are not a safe
 * shared-memory work queue. Pixel math runs outside the lock on independent rows.
 * This first implementation deliberately supports only RED with default controls.
 */
internal object ParallelImageEngine {
    private const val MAX_WORKERS = 4
    private const val MIN_ROWS_PER_TASK = 64

    private val workerCount: Int by lazy {
        min(MAX_WORKERS, Runtime.getRuntime().availableProcessors().coerceAtLeast(1))
    }

    private val executor by lazy {
        Executors.newFixedThreadPool(workerCount) { runnable ->
            Thread(runnable, "DELUSIONS-ImageWorker").apply { priority = Thread.NORM_PRIORITY }
        }
    }

    internal data class RowRange(val startInclusive: Int, val endExclusive: Int)

    private data class TaskProfile(
        val threadName: String,
        val threadId: Long,
        val rows: Int,
        val pixels: Long,
        val allocationNanos: Long,
        val readNanos: Long,
        val transformNanos: Long,
        val writeNanos: Long,
        val wallNanos: Long,
        val cpuNanos: Long
    )

    /** Builds deterministic, non-overlapping ranges covering every row exactly once. */
    internal fun createRowRanges(height: Int, requestedWorkers: Int = workerCount): List<RowRange> {
        if (height <= 0) return emptyList()
        val usefulWorkers = max(1, height / MIN_ROWS_PER_TASK)
        val count = min(min(requestedWorkers.coerceAtLeast(1), workerCount), usefulWorkers)
            .coerceAtMost(height)
        val rowsPerTask = ceil(height.toDouble() / count).toInt()
        return buildList {
            var start = 0
            while (start < height) {
                val end = min(height, start + rowsPerTask)
                add(RowRange(start, end))
                start = end
            }
        }
    }

    /**
     * Exact first-stage parallel implementation: Look.RED + default adjustments.
     * Each task owns its row buffer. Bitmap reads/writes are guarded; channel
     * arithmetic is identical to the serial RED branch and output remains opaque.
     */
    internal fun applyRed(bitmap: Bitmap) {
        val width = bitmap.width
        val height = bitmap.height
        require(width > 0 && height > 0) { "Invalid bitmap dimensions" }
        val bitmapLock = Any()
        val deepProfiling = DebugLog.isProfilingEnabled(com.delusions.camera.diagnostics.ProfilingCategory.EFFECT_INTERNALS)
        val deepStarted = if (deepProfiling) System.nanoTime() else 0L
        val runtimeBefore = if (deepProfiling) DebugLog.runtimeSnapshot() else null
        val taskProfiles = ConcurrentLinkedQueue<TaskProfile>()

        runRows(height) { range ->
            val taskStarted = if (deepProfiling) System.nanoTime() else 0L
            val taskCpuStarted = if (deepProfiling) DebugLog.threadCpuTimeNanos() else 0L
            val allocationStarted = if (deepProfiling) System.nanoTime() else 0L
            val row = IntArray(width)
            val allocationNanos = if (deepProfiling) System.nanoTime() - allocationStarted else 0L
            var readNanos = 0L
            var transformNanos = 0L
            var writeNanos = 0L
            for (y in range.startInclusive until range.endExclusive) {
                if (deepProfiling) {
                    val readStarted = System.nanoTime()
                    synchronized(bitmapLock) { bitmap.getPixels(row, 0, width, 0, y, width, 1) }
                    readNanos += System.nanoTime() - readStarted
                    val transformStarted = System.nanoTime()
                    for (x in 0 until width) {
                        val color = row[x]
                        val red = (color shr 16) and 255
                        row[x] = (0xFF shl 24) or (red shl 16)
                    }
                    transformNanos += System.nanoTime() - transformStarted
                    val writeStarted = System.nanoTime()
                    synchronized(bitmapLock) { bitmap.setPixels(row, 0, width, 0, y, width, 1) }
                    writeNanos += System.nanoTime() - writeStarted
                } else {
                    synchronized(bitmapLock) { bitmap.getPixels(row, 0, width, 0, y, width, 1) }
                    for (x in 0 until width) {
                        val color = row[x]
                        val red = (color shr 16) and 255
                        row[x] = (0xFF shl 24) or (red shl 16)
                    }
                    synchronized(bitmapLock) { bitmap.setPixels(row, 0, width, 0, y, width, 1) }
                }
            }
            if (deepProfiling) {
                taskProfiles.add(TaskProfile(
                    threadName = Thread.currentThread().name,
                    threadId = Thread.currentThread().id,
                    rows = range.endExclusive - range.startInclusive,
                    pixels = width.toLong() * (range.endExclusive - range.startInclusive),
                    allocationNanos = allocationNanos,
                    readNanos = readNanos,
                    transformNanos = transformNanos,
                    writeNanos = writeNanos,
                    wallNanos = System.nanoTime() - taskStarted,
                    cpuNanos = (DebugLog.threadCpuTimeNanos() - taskCpuStarted).coerceAtLeast(0L)
                ))
            }
        }

        if (deepProfiling) {
            val profiles = taskProfiles.toList()
            val runtimeAfter = DebugLog.runtimeSnapshot()
            val totalWallNanos = System.nanoTime() - deepStarted
            val totalCpuNanos = profiles.sumOf { it.cpuNanos }
            val readTotal = profiles.sumOf { it.readNanos }
            val transformTotal = profiles.sumOf { it.transformNanos }
            val writeTotal = profiles.sumOf { it.writeNanos }
            val maxTask = profiles.maxOfOrNull { it.wallNanos } ?: 0L
            DebugLog.perf("LOOK_DEEP", "PARALLEL LOOK=RED · Resolution=${width}x${height} · Pixels=${width.toLong() * height} · Tasks=${profiles.size} · Wall=${totalWallNanos / 1_000_000}ms · WorkerCPU(sum)=${totalCpuNanos / 1_000_000}ms · Read=${readTotal / 1_000_000}ms · Transform=${transformTotal / 1_000_000}ms · Write=${writeTotal / 1_000_000}ms · SlowestTask=${maxTask / 1_000_000}ms · ${DebugLog.formatRuntimeDelta(runtimeBefore!!, runtimeAfter)}")
            profiles.forEachIndexed { index, profile ->
                DebugLog.perf("LOOK_DEEP", "RED TASK=${index + 1}/${profiles.size} · Thread=${profile.threadName}#${profile.threadId} · Rows=${profile.rows} · Pixels=${profile.pixels} · BufferAlloc=${profile.allocationNanos / 1_000_000}ms · Read=${profile.readNanos / 1_000_000}ms · Transform=${profile.transformNanos / 1_000_000}ms · Write=${profile.writeNanos / 1_000_000}ms · Wall=${profile.wallNanos / 1_000_000}ms · CPU=${profile.cpuNanos / 1_000_000}ms")
            }
        }
    }

    private fun channel8(value: Float): Int = (value.coerceIn(0f, 1f) * 255f + 0.5f).toInt()

    /** Runs independent row ranges and propagates worker failures to the caller. */
    private fun runRows(height: Int, action: (RowRange) -> Unit) {
        val ranges = createRowRanges(height)
        if (ranges.isEmpty()) return
        if (ranges.size == 1) {
            action(ranges[0])
            return
        }

        val futures = ArrayList<Future<*>>(ranges.size)
        try {
            for (range in ranges) {
                futures += executor.submit(Callable { action(range) })
            }
            for (future in futures) future.get()
        } catch (error: Exception) {
            futures.forEach { it.cancel(true) }
            val cause = (error as? ExecutionException)?.cause ?: error
            throw IllegalStateException("Parallel image row processing failed", cause)
        }
    }
}
