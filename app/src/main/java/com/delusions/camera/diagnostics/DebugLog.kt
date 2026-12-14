package com.delusions.camera.diagnostics

import android.content.Context
import android.content.SharedPreferences
import android.os.Build
import android.os.Debug
import java.io.File
import java.io.FileOutputStream
import java.io.PrintWriter
import java.io.StringWriter
import java.text.SimpleDateFormat
import java.util.ArrayDeque
import java.util.Base64
import java.util.Date
import java.util.Locale
import java.util.concurrent.Executors
import java.util.concurrent.ScheduledFuture
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger

enum class DebugLevel { INFO, WARN, ERROR, PERF }
enum class ProfilingMode { NORMAL, DEEP }
enum class ProfilingCategory { PIPELINE, PIXEL_COUNTERS, PIXEL_TRACE, MEMORY, THREADS, EFFECT_INTERNALS, OUTPUT }

data class ProfilingOptions(
    val pipeline: Boolean = true,
    val pixelCounters: Boolean = true,
    val pixelTrace: Boolean = false,
    val memory: Boolean = false,
    val threads: Boolean = false,
    val effectInternals: Boolean = false,
    val output: Boolean = true,
    val tracePixelX: Int = -1,
    val tracePixelY: Int = -1
) {
    fun isEnabled(category: ProfilingCategory): Boolean = when (category) {
        ProfilingCategory.PIPELINE -> pipeline
        ProfilingCategory.PIXEL_COUNTERS -> pixelCounters
        ProfilingCategory.PIXEL_TRACE -> pixelTrace
        ProfilingCategory.MEMORY -> memory
        ProfilingCategory.THREADS -> threads
        ProfilingCategory.EFFECT_INTERNALS -> effectInternals
        ProfilingCategory.OUTPUT -> output
    }
}

data class DebugEntry(
    val timestamp: Long,
    val level: DebugLevel,
    val category: String,
    val message: String
)

data class DeepRuntimeSnapshot(
    val heapUsedBytes: Long,
    val heapCommittedBytes: Long,
    val heapMaxBytes: Long,
    val nativeAllocatedBytes: Long,
    val nativeFreeBytes: Long,
    val gcCount: Long,
    val gcTimeMs: Long,
    val blockingGcCount: Long,
    val blockingGcTimeMs: Long,
    val allocatedBytes: Long
)

object DebugLog {
    private const val MAX_ENTRIES = 1500
    private const val JOURNAL_FILE_NAME = "debug-session-journal.tsv"
    private const val FLUSH_DELAY_MS = 300L
    private const val RETRY_DELAY_MS = 1_000L
    private val uiEntries = ArrayDeque<DebugEntry>()
    private val pendingEntries = ArrayDeque<DebugEntry>()
    private val uiLock = Any()
    private val journalLock = Any()
    private val totalEntries = AtomicInteger(0)
    private var activeProcessingCount = 0
    private var flushFuture: ScheduledFuture<*>? = null
    private val writerExecutor = Executors.newSingleThreadScheduledExecutor { runnable ->
        Thread(runnable, "Delusions-DebugLog").apply {
            isDaemon = true
            priority = Thread.MIN_PRIORITY
        }
    }
    @Volatile private var journalFile: File? = null
    @Volatile private var profilingMode: ProfilingMode = ProfilingMode.NORMAL
    @Volatile private var profilingOptions: ProfilingOptions = ProfilingOptions()
    @Volatile private var preferences: SharedPreferences? = null
    private val formatter = SimpleDateFormat("HH:mm:ss.SSS", Locale.US)

    // A fresh private-cache journal is created once per app process. It is never uploaded.
    fun initialize(context: Context) {
        if (journalFile != null) return
        synchronized(journalLock) {
            if (journalFile == null) {
                val appContext = context.applicationContext
                preferences = appContext.getSharedPreferences("delusions_debug_console", Context.MODE_PRIVATE)
                profilingMode = runCatching {
                    ProfilingMode.valueOf(preferences?.getString("profiling_mode", "NORMAL") ?: "NORMAL")
                }.getOrDefault(ProfilingMode.NORMAL)
                profilingOptions = ProfilingOptions(
                    pipeline = preferences?.getBoolean("profile_pipeline", true) ?: true,
                    pixelCounters = preferences?.getBoolean("profile_pixel_counters", true) ?: true,
                    pixelTrace = preferences?.getBoolean("profile_pixel_trace", false) ?: false,
                    memory = preferences?.getBoolean("profile_memory", false) ?: false,
                    threads = preferences?.getBoolean("profile_threads", false) ?: false,
                    effectInternals = preferences?.getBoolean("profile_effect_internals", false) ?: false,
                    output = preferences?.getBoolean("profile_output", true) ?: true,
                    tracePixelX = preferences?.getInt("trace_pixel_x", -1) ?: -1,
                    tracePixelY = preferences?.getInt("trace_pixel_y", -1) ?: -1
                )
                val file = File(appContext.filesDir, JOURNAL_FILE_NAME)
                file.writeText("", Charsets.UTF_8)
                journalFile = file
                totalEntries.set(0)
                pendingEntries.clear()
                activeProcessingCount = 0
                synchronized(uiLock) { uiEntries.clear() }
            }
        }
    }

    // Captured once per process. Only non-unique device class and OS information is included.
    private val deviceProfile: String by lazy {
        val manufacturer = Build.MANUFACTURER.orEmpty().trim().ifBlank { "Unknown" }
        val model = Build.MODEL.orEmpty().trim().ifBlank { "Unknown" }
        val android = Build.VERSION.RELEASE.orEmpty().ifBlank { "Unknown" }
        "Device=$manufacturer $model · Android=$android · API=${Build.VERSION.SDK_INT}"
    }

    private val uriPattern = Regex("""(?i)\b[a-z][a-z0-9+.-]*://[^\s)\]}>,;]+""")
    private val absolutePathPattern = Regex("""(?i)(?:/storage/[^\s)\]}>,;]*|/sdcard/[^\s)\]}>,;]*|/data/(?:user|user_de|media|data)/[^\s)\]}>,;]*|/mnt/[^\s)\]}>,;]*|/emulated/[^\s)\]}>,;]*)""")
    private val quotedMediaNamePattern = Regex("""(?i)(["'])([^"']+\.(?:jpe?g|png|heic|heif|webp|dng|gif|bmp|mp4|mov|3gp|tmp|cache|dat|txt|pdf|xml|json|csv|zip|apk))\1""")
    private val mediaNamePattern = Regex("""(?i)(?<![\w./\\-])(?:[\p{L}\p{N}_-]+\s+){0,4}[\p{L}\p{N}_-]+\.(?:jpe?g|png|heic|heif|webp|dng|gif|bmp|mp4|mov|3gp)\b""")

    fun setProfilingMode(mode: ProfilingMode) {
        profilingMode = mode
        preferences?.edit()?.putString("profiling_mode", mode.name)?.apply()
    }
    fun getProfilingMode(): ProfilingMode = profilingMode
    fun isDeepProfiling(): Boolean = profilingMode == ProfilingMode.DEEP
    fun getProfilingOptions(): ProfilingOptions = profilingOptions
    fun setProfilingOptions(options: ProfilingOptions) {
        profilingOptions = options.copy(
            tracePixelX = options.tracePixelX.coerceAtLeast(-1),
            tracePixelY = options.tracePixelY.coerceAtLeast(-1)
        )
        preferences?.edit()
            ?.putBoolean("profile_pipeline", profilingOptions.pipeline)
            ?.putBoolean("profile_pixel_counters", profilingOptions.pixelCounters)
            ?.putBoolean("profile_pixel_trace", profilingOptions.pixelTrace)
            ?.putBoolean("profile_memory", profilingOptions.memory)
            ?.putBoolean("profile_threads", profilingOptions.threads)
            ?.putBoolean("profile_effect_internals", profilingOptions.effectInternals)
            ?.putBoolean("profile_output", profilingOptions.output)
            ?.putInt("trace_pixel_x", profilingOptions.tracePixelX)
            ?.putInt("trace_pixel_y", profilingOptions.tracePixelY)
            ?.apply()
    }
    fun isProfilingEnabled(category: ProfilingCategory): Boolean =
        isDeepProfiling() && profilingOptions.isEnabled(category)

    private fun shouldRecord(level: DebugLevel, category: String): Boolean {
        if (level != DebugLevel.PERF) return true
        val options = profilingOptions
        return when (category.uppercase(Locale.US)) {
            "LOOK_PIPELINE", "PROF_PIXEL_COUNTERS" -> options.pixelCounters
            "PIXEL_TRACE", "PROF_PIXEL_TRACE" -> options.pixelTrace
            "MEMORY", "PROF_MEMORY" -> options.memory
            "THREADS", "PROF_THREADS" -> options.threads
            "EFFECT_INTERNALS", "PROF_EFFECT_INTERNALS" -> options.effectInternals
            "OUTPUT", "STORAGE", "PROF_OUTPUT" -> options.output
            "PIPELINE", "PROCESSING", "PROCESSING_DEEP", "QUEUE", "PROF_PIPELINE" -> options.pipeline
            "LOOK_DEEP" -> options.effectInternals
            else -> true
        }
    }
    fun deviceSummary(): String = deviceProfile

    fun threadCpuTimeNanos(): Long = Debug.threadCpuTimeNanos().coerceAtLeast(0L)

    /** Heap, native allocation and ART GC counters; no identifiers or user content are collected. */
    fun runtimeSnapshot(): DeepRuntimeSnapshot {
        val runtime = Runtime.getRuntime()
        fun stat(name: String): Long = Debug.getRuntimeStat(name)?.toLongOrNull() ?: -1L
        return DeepRuntimeSnapshot(
            heapUsedBytes = runtime.totalMemory() - runtime.freeMemory(),
            heapCommittedBytes = runtime.totalMemory(),
            heapMaxBytes = runtime.maxMemory(),
            nativeAllocatedBytes = Debug.getNativeHeapAllocatedSize(),
            nativeFreeBytes = Debug.getNativeHeapFreeSize(),
            gcCount = stat("art.gc.gc-count"),
            gcTimeMs = stat("art.gc.gc-time"),
            blockingGcCount = stat("art.gc.blocking-gc-count"),
            blockingGcTimeMs = stat("art.gc.blocking-gc-time"),
            allocatedBytes = stat("art.gc.bytes-allocated")
        )
    }

    fun formatRuntimeDelta(before: DeepRuntimeSnapshot, after: DeepRuntimeSnapshot): String {
        fun mb(value: Long): String = String.format(Locale.US, "%.1f", value / 1_048_576.0)
        fun delta(a: Long, b: Long): String = if (a < 0L || b < 0L) "n/a" else (b - a).toString()
        fun mbDelta(a: Long, b: Long): String =
            if (a < 0L || b < 0L) "n/a" else String.format(Locale.US, "%+.1f", (b - a) / 1_048_576.0)
        return "Heap=${mb(after.heapUsedBytes)}/${mb(after.heapCommittedBytes)}/${mb(after.heapMaxBytes)}MB (Δ${mbDelta(before.heapUsedBytes, after.heapUsedBytes)}MB) · Native=${mb(after.nativeAllocatedBytes)}MB (Δ${mbDelta(before.nativeAllocatedBytes, after.nativeAllocatedBytes)}MB) · GC=${delta(before.gcCount, after.gcCount)}count/${delta(before.gcTimeMs, after.gcTimeMs)}ms · BlockingGC=${delta(before.blockingGcCount, after.blockingGcCount)}count/${delta(before.blockingGcTimeMs, after.blockingGcTimeMs)}ms · Alloc=${mbDelta(before.allocatedBytes, after.allocatedBytes)}MB"
    }

    private fun sanitize(raw: String): String {
        var value = raw.replace("\r", "")
        value = uriPattern.replace(value, "[REDACTED_URI]")
        value = absolutePathPattern.replace(value, "[REDACTED_PATH]")
        value = quotedMediaNamePattern.replace(value, "[REDACTED_FILE]")
        value = mediaNamePattern.replace(value, "[REDACTED_FILE]")
        return value.take(5000)
    }

    private fun encode(value: String): String =
        Base64.getEncoder().encodeToString(value.toByteArray(Charsets.UTF_8))

    private fun decode(value: String): String =
        String(Base64.getDecoder().decode(value), Charsets.UTF_8)

    private fun scheduleFlushLocked(delayMs: Long) {
        if (pendingEntries.isEmpty() || journalFile == null || activeProcessingCount > 0) return
        val current = flushFuture
        if (current != null && !current.isDone) return
        flushFuture = writerExecutor.schedule(
            { flushPending() },
            delayMs,
            TimeUnit.MILLISECONDS
        )
    }

    private fun flushPending() {
        synchronized(journalLock) {
            flushFuture = null
            if (pendingEntries.isEmpty() || journalFile == null) return
            if (activeProcessingCount > 0) return

            val file = journalFile ?: return
            try {
                FileOutputStream(file, true).bufferedWriter(Charsets.UTF_8).use { writer ->
                    pendingEntries.forEach { entry ->
                        writer.append(entry.timestamp.toString())
                        writer.append('\t')
                        writer.append(entry.level.name)
                        writer.append('\t')
                        writer.append(encode(entry.category))
                        writer.append('\t')
                        writer.append(encode(entry.message))
                        writer.newLine()
                    }
                }
                pendingEntries.clear()
                if (activeProcessingCount == 0 && pendingEntries.isNotEmpty()) {
                    scheduleFlushLocked(FLUSH_DELAY_MS)
                }
            } catch (_: Exception) {
                // Keep the queue intact; a later background retry can persist it.
                scheduleFlushLocked(RETRY_DELAY_MS)
            }
        }
    }

    /** Marks the start of photo processing. Disk writes are deferred until the last job finishes. */
    fun beginProcessing() {
        synchronized(journalLock) {
            activeProcessingCount++
        }
    }

    /** Releases the processing gate and schedules one batched background journal write. */
    fun endProcessing() {
        synchronized(journalLock) {
            if (activeProcessingCount > 0) activeProcessingCount--
            if (activeProcessingCount == 0) scheduleFlushLocked(0L)
        }
    }

    fun add(level: DebugLevel, category: String, message: String) {
        if (!shouldRecord(level, category)) return
        val safeMessage = sanitize(message)
        val enriched = if (level == DebugLevel.PERF) "$deviceProfile · $safeMessage" else safeMessage
        val entry = DebugEntry(
            System.currentTimeMillis(),
            level,
            category.uppercase(Locale.US).take(18),
            enriched
        )

        synchronized(journalLock) {
            synchronized(uiLock) {
                uiEntries.addLast(entry)
                while (uiEntries.size > MAX_ENTRIES) uiEntries.removeFirst()
            }
            totalEntries.incrementAndGet()
            pendingEntries.addLast(entry)
            // Do not even schedule a disk flush while photo processing is active.
            // The final endProcessing() call schedules one batched write.
            if (activeProcessingCount == 0) scheduleFlushLocked(FLUSH_DELAY_MS)
        }
    }

    fun info(category: String, message: String) = add(DebugLevel.INFO, category, message)
    fun warn(category: String, message: String) = add(DebugLevel.WARN, category, message)
    fun error(category: String, message: String) = add(DebugLevel.ERROR, category, message)
    fun exception(category: String, message: String, throwable: Throwable) {
        val trace = StringWriter().also { writer -> throwable.printStackTrace(PrintWriter(writer)) }.toString()
        add(DebugLevel.ERROR, category, "$message\n$trace")
    }
    fun perf(category: String, message: String) = add(DebugLevel.PERF, category, message)

    /** The live console is deliberately bounded to the newest 1500 records. */
    fun snapshot(): List<DebugEntry> = synchronized(uiLock) { uiEntries.toList() }

    /** O(1) total count for the complete current-process journal. */
    fun totalEntryCount(): Int = totalEntries.get()

    fun clear() {
        synchronized(journalLock) {
            flushFuture?.cancel(false)
            flushFuture = null
            pendingEntries.clear()
            journalFile?.writeText("", Charsets.UTF_8)
            totalEntries.set(0)
            synchronized(uiLock) { uiEntries.clear() }
        }
    }

    fun exportFileName(now: Date = Date()): String =
        "DELUSIONS_DEBUG_LOG_${SimpleDateFormat("yyyy-MM-dd_HH-mm-ss", Locale.US).format(now)}.txt"

    fun exportText(): String = synchronized(journalLock) {
        val file = journalFile
        val persisted = if (file != null && file.exists()) file.readLines(Charsets.UTF_8) else emptyList()
        buildString {
            val header = StringBuilder()
            header.appendLine("DELUSIONS DEBUG LOG")
            header.appendLine("Entries: ${totalEntries.get()}")
            header.appendLine("Pending in memory: ${pendingEntries.size}")
            header.appendLine("Profiling: ${profilingMode.name}")
            header.appendLine("Device: $deviceProfile")
            header.appendLine()
            append(header)

            fun appendEntry(timestamp: Long, entryLevel: DebugLevel, category: String, message: String) {
                append(formatter.format(Date(timestamp)))
                append(" [").append(entryLevel.name).append("]")
                append(" [").append(category).append("] ")
                appendLine(sanitize(message))
            }

            persisted.forEach { line ->
                val fields = line.split('\t')
                if (fields.size == 4) {
                    val timestamp = fields[0].toLongOrNull() ?: return@forEach
                    val entryLevel = runCatching { DebugLevel.valueOf(fields[1]) }.getOrNull() ?: return@forEach
                    val category = runCatching { decode(fields[2]) }.getOrDefault("[INVALID_CATEGORY]")
                    val message = runCatching { decode(fields[3]) }.getOrDefault("[INVALID_MESSAGE]")
                    appendEntry(timestamp, entryLevel, category, message)
                }
            }
            pendingEntries.forEach { entry ->
                appendEntry(entry.timestamp, entry.level, entry.category, entry.message)
            }
            val exportedLines = count { it == '\n' } + 1
            insert(0, "Exported lines: $exportedLines\n")
        }
    }
}
