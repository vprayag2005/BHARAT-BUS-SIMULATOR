package com.bharatbussim.game.scenery

import android.os.Debug
import android.os.Trace
import android.util.Log
import java.lang.management.ManagementFactory
import java.util.Locale
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicLong

/**
 * End-to-end startup phase profiler with Perfetto/Systrace markers (`Trace.beginSection`),
 * thread attribution, CPU/IO/GPU/UI/AUDIO categorization, heap delta tracking, and GC counters.
 *
 * Safe to execute both on Android devices (ART) and in local JVM unit tests.
 */
object StartupProfiler {

    private const val TAG = "StartupProfiler"

    enum class Category {
        IO,
        CPU,
        GPU,
        UI,
        AUDIO,
        WAIT
    }

    data class PhaseRecord(
        val phase: String,
        val category: Category,
        val threadName: String,
        val startOffsetMs: Double,
        val durationMs: Double,
        val heapBeforeMb: Double,
        val heapAfterMb: Double,
        val gcCountDelta: Long,
        val gcTimeMsDelta: Long,
        val notes: String = ""
    )

    private val originNs = AtomicLong(System.nanoTime())
    private val firstPlayableRecorded = AtomicBoolean(false)
    private val firstPlayableMs = AtomicLong(-1L)
    private val loadingVisibleMs = AtomicLong(-1L)
    private val records = CopyOnWriteArrayList<PhaseRecord>()

    @Volatile
    var peakHeapMb: Double = 0.0
        private set

    private val initialGcCount = AtomicLong(0L)
    private val initialGcTimeMs = AtomicLong(0L)

    fun reset() {
        originNs.set(System.nanoTime())
        firstPlayableRecorded.set(false)
        firstPlayableMs.set(-1L)
        loadingVisibleMs.set(-1L)
        records.clear()
        peakHeapMb = currentHeapUsedMb()
        val (gcCount, gcTime) = readGcStats()
        initialGcCount.set(gcCount)
        initialGcTimeMs.set(gcTime)
    }

    fun markAppStart() {
        if (records.isEmpty() && firstPlayableMs.get() < 0L) {
            reset()
        }
    }

    fun markLoadingUiVisible() {
        val elapsedMs = ((System.nanoTime() - originNs.get()) * 1e-6).toLong()
        loadingVisibleMs.compareAndSet(-1L, elapsedMs)
    }

    fun markFirstPlayableFrame(extraSummary: String = "") {
        if (firstPlayableRecorded.compareAndSet(false, true)) {
            val totalMs = ((System.nanoTime() - originNs.get()) * 1e-6).toLong()
            firstPlayableMs.set(totalMs)
            val report = formatReportTable(extraSummary)
            safeLogI(report)
        }
    }

    fun getFirstPlayableMs(): Long = firstPlayableMs.get()
    fun getLoadingVisibleMs(): Long = loadingVisibleMs.get()
    fun snapshot(): List<PhaseRecord> = records.toList()

    inline fun <T> measure(
        phase: String,
        category: Category,
        notes: String = "",
        block: () -> T
    ): T {
        val token = begin(phase, category, notes)
        return try {
            block()
        } finally {
            end(token)
        }
    }

    class SpanToken(
        val phase: String,
        val category: Category,
        val notes: String,
        val startNs: Long,
        val startOffsetMs: Double,
        val heapBeforeMb: Double,
        val gcBeforeCount: Long,
        val gcBeforeTimeMs: Long
    )

    fun begin(phase: String, category: Category, notes: String = ""): SpanToken {
        safeTraceBegin("BBS_Start_$phase")
        val now = System.nanoTime()
        val offsetMs = (now - originNs.get()) * 1e-6
        val heapMb = currentHeapUsedMb()
        if (heapMb > peakHeapMb) peakHeapMb = heapMb
        val (gcCount, gcTime) = readGcStats()
        return SpanToken(
            phase = phase,
            category = category,
            notes = notes,
            startNs = now,
            startOffsetMs = offsetMs,
            heapBeforeMb = heapMb,
            gcBeforeCount = gcCount,
            gcBeforeTimeMs = gcTime
        )
    }

    fun end(token: SpanToken, extraNotes: String = "") {
        safeTraceEnd()
        val endNs = System.nanoTime()
        val durMs = (endNs - token.startNs) * 1e-6
        val heapAfterMb = currentHeapUsedMb()
        if (heapAfterMb > peakHeapMb) peakHeapMb = heapAfterMb
        val (gcAfterCount, gcAfterTime) = readGcStats()
        val combinedNotes = when {
            token.notes.isEmpty() -> extraNotes
            extraNotes.isEmpty() -> token.notes
            else -> "${token.notes}; $extraNotes"
        }
        records.add(
            PhaseRecord(
                phase = token.phase,
                category = token.category,
                threadName = Thread.currentThread().name,
                startOffsetMs = token.startOffsetMs,
                durationMs = durMs,
                heapBeforeMb = token.heapBeforeMb,
                heapAfterMb = heapAfterMb,
                gcCountDelta = (gcAfterCount - token.gcBeforeCount).coerceAtLeast(0L),
                gcTimeMsDelta = (gcAfterTime - token.gcBeforeTimeMs).coerceAtLeast(0L),
                notes = combinedNotes
            )
        )
    }

    fun recordManual(
        phase: String,
        category: Category,
        durationMs: Double,
        threadName: String = Thread.currentThread().name,
        notes: String = ""
    ) {
        val heap = currentHeapUsedMb()
        if (heap > peakHeapMb) peakHeapMb = heap
        records.add(
            PhaseRecord(
                phase = phase,
                category = category,
                threadName = threadName,
                startOffsetMs = (System.nanoTime() - originNs.get()) * 1e-6,
                durationMs = durationMs,
                heapBeforeMb = heap,
                heapAfterMb = heap,
                gcCountDelta = 0L,
                gcTimeMsDelta = 0L,
                notes = notes
            )
        )
    }

    fun formatReportTable(extraSummary: String = ""): String {
        val snap = records.toList()
        val sb = StringBuilder(4096)
        val totalWallMs = if (firstPlayableMs.get() >= 0L) {
            firstPlayableMs.get().toDouble()
        } else {
            (System.nanoTime() - originNs.get()) * 1e-6
        }
        val (gcNowCount, gcNowTime) = readGcStats()
        val totalGcCount = (gcNowCount - initialGcCount.get()).coerceAtLeast(0L)
        val totalGcTimeMs = (gcNowTime - initialGcTimeMs.get()).coerceAtLeast(0L)

        sb.appendLine("================ STARTUP PROFILE REPORT ================")
        sb.appendLine(
            String.format(
                Locale.US,
                "Wall-to-Playable: %.1f ms | Loading-UI: %d ms | Peak Heap: %.1f MB | Total GCs: %d (%d ms)",
                totalWallMs, loadingVisibleMs.get(), peakHeapMb, totalGcCount, totalGcTimeMs
            )
        )
        if (extraSummary.isNotBlank()) sb.appendLine(extraSummary)

        val byCategory = HashMap<Category, Double>()
        for (r in snap) {
            byCategory[r.category] = (byCategory[r.category] ?: 0.0) + r.durationMs
        }
        sb.appendLine("Category Cumulative Time (ms):")
        for (cat in Category.values()) {
            val ms = byCategory[cat] ?: 0.0
            if (ms > 0.0) {
                sb.appendLine(String.format(Locale.US, "  %-6s : %10.2f ms", cat.name, ms))
            }
        }

        sb.appendLine("")
        sb.appendLine(
            String.format(
                Locale.US,
                "%-38s | %-5s | %-18s | %9s | %9s | %7s | %4s | %s",
                "Phase", "Cat", "Thread", "OffsetMs", "DurMs", "HeapMB", "GCs", "Notes"
            )
        )
        sb.appendLine("-".repeat(126))
        for (r in snap) {
            sb.appendLine(
                String.format(
                    Locale.US,
                    "%-38s | %-5s | %-18s | %9.1f | %9.2f | %+7.1f | %4d | %s",
                    r.phase.take(38),
                    r.category.name,
                    r.threadName.take(18),
                    r.startOffsetMs,
                    r.durationMs,
                    r.heapAfterMb - r.heapBeforeMb,
                    r.gcCountDelta,
                    r.notes
                )
            )
        }

        sb.appendLine("")
        sb.appendLine("Top 10 Slowest Phases:")
        val top10 = snap.sortedByDescending { it.durationMs }.take(10)
        top10.forEachIndexed { idx, r ->
            sb.appendLine(
                String.format(
                    Locale.US,
                    "  %2d. %-38s %10.2f ms  [%s] (%s)",
                    idx + 1, r.phase, r.durationMs, r.category.name, r.notes
                )
            )
        }
        sb.appendLine("========================================================")
        return sb.toString()
    }

    private fun currentHeapUsedMb(): Double {
        val rt = Runtime.getRuntime()
        val used = (rt.totalMemory() - rt.freeMemory()).coerceAtLeast(0L)
        return used / (1024.0 * 1024.0)
    }

    private fun readGcStats(): Pair<Long, Long> {
        try {
            val countStr = Debug.getRuntimeStat("art.gc.gc-count")
            val timeStr = Debug.getRuntimeStat("art.gc.gc-time")
            if (countStr != null && timeStr != null) {
                return (countStr.toLongOrNull() ?: 0L) to (timeStr.toLongOrNull() ?: 0L)
            }
        } catch (_: Throwable) {
            // Running on local JVM unit test
        }
        return try {
            var count = 0L
            var time = 0L
            for (bean in ManagementFactory.getGarbageCollectorMXBeans()) {
                val c = bean.collectionCount
                val t = bean.collectionTime
                if (c > 0) count += c
                if (t > 0) time += t
            }
            count to time
        } catch (_: Throwable) {
            0L to 0L
        }
    }

    private fun safeTraceBegin(sectionName: String) {
        try {
            Trace.beginSection(sectionName.take(127))
        } catch (_: Throwable) {
        }
    }

    private fun safeTraceEnd() {
        try {
            Trace.endSection()
        } catch (_: Throwable) {
        }
    }

    private fun safeLogI(msg: String) {
        try {
            Log.i(TAG, msg)
        } catch (_: Throwable) {
            println(msg)
        }
    }
}
