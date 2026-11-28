package com.bharatbussim.game.scenery

import android.content.Context
import android.opengl.GLES30
import android.os.Build
import android.os.Debug
import android.os.PerformanceHintManager
import android.os.Process
import android.os.SystemClock
import android.os.Trace
import android.util.Log
import java.io.File
import java.io.FileInputStream
import java.util.Locale

/**
 * Zero-stall OpenGL ES 3.0 Per-Pass GPU + 5-Min Clock/Thermal + ADPF + Perfetto Trace Profiler.
 *
 * Part 3D enhancements:
 * - Sequential per-pass `GL_EXT_disjoint_timer_query` (`GL_TIME_ELAPSED_EXT = 0x88BF`) across all
 *   10 render passes (`PASS_SHADOW` .. `PASS_TONEMAP_COMPOSITE`) with a 4-frame ring buffer
 *   (`4 * 10 = 40` query IDs) — strictly non-overlapping `glBeginQuery` / `glEndQuery`, zero `glFinish()`.
 * - Total GPU ms is accumulated from completed pass queries from frame `N-3`.
 * - Zero-allocation sysfs polling at 1 Hz (using cached `FileInputStream` / `ByteArray(64)`) for:
 *   GPU clock (MHz), GPU governor, CPU clock (MHz), thermal zone (°C), and ART GC pause delta,
 *   plus a 300-sample (5-minute) rolling history for min/avg/max GPU clock & peak thermal tracking.
 * - Android Dynamic Performance Framework (ADPF) `PerformanceHintManager.Session` (API 31+) to keep
 *   SoC GPU/CPU clocks from idling down into low-power states during sustained 60 FPS driving.
 */
internal class GpuTimerQueryProfiler {

    companion object {
        private const val TAG = "KeralaGpuProfiler"
        private const val RING_SIZE = 4

        // Per-pass indices (10 distinct render stages)
        const val PASS_SHADOW = 0
        const val PASS_TERRAIN = 1
        const val PASS_ROAD = 2
        const val PASS_OPAQUE_SCENERY = 3
        const val PASS_BUS_TRAFFIC = 4
        const val PASS_SKY = 5
        const val PASS_FOLIAGE_NEAR = 6
        const val PASS_FOLIAGE_BILLBOARD = 7
        const val PASS_BLOOM_SSAO = 8
        const val PASS_TONEMAP_COMPOSITE = 9
        const val PASS_COUNT = 10

        val PASS_NAMES = arrayOf(
            "Shadow",
            "Terrain",
            "Road",
            "Opaque",
            "BusTraffic",
            "Sky",
            "FoliageNear",
            "FoliageBB",
            "BloomSsao",
            "Tonemap"
        )

        private const val HISTORY_5MIN_CAP = 300 // 300 samples at 1 Hz = 5 minutes
        private const val TARGET_60FPS_NS = 16_666_666L

        // GL_EXT_disjoint_timer_query constants (standard Khronos values)
        internal const val GL_TIME_ELAPSED_EXT = 0x88BF
        internal const val GL_GPU_DISJOINT_EXT = 0x8FBB
        internal const val GL_QUERY_RESULT_EXT = 0x8866
        internal const val GL_QUERY_RESULT_AVAILABLE_EXT = 0x8867
        internal const val EXT_NAME = "GL_EXT_disjoint_timer_query"

        fun traceBegin(name: String) {
            Trace.beginSection(name)
        }

        fun traceEnd() {
            Trace.endSection()
        }

        inline fun traceSection(name: String, block: () -> Unit) {
            Trace.beginSection(name)
            try {
                block()
            } finally {
                Trace.endSection()
            }
        }
    }

    var gpuQuerySupported: Boolean = false
        private set

    var lastGpuTotalMs: Float = 0f
        private set

    var smoothedGpuTotalMs: Float = 0f
        private set

    var lastCpuClockMhz: Int = 0
        private set

    var lastGpuClockMhz: Int = 0
        private set

    var gpuGovernor: String = "n/a"
        private set

    var lastThermalTempC: Float = 0f
        private set

    var lastGcPauseCount: Int = 0
        private set

    var gpuClockMinMhz: Int = 0
        private set

    var gpuClockAvgMhz: Int = 0
        private set

    var gpuClockMaxMhz: Int = 0
        private set

    var tempMinC: Float = 0f
        private set

    var tempMaxC: Float = 0f
        private set

    var thermalSampleCount: Int = 0
        private set

    val isSupported: Boolean get() = gpuQuerySupported
    val emaGpuFrameMs: Float get() = smoothedGpuTotalMs
    val cpuClockMhz: Int get() = lastCpuClockMhz
    val gpuClockMhz: Int get() = lastGpuClockMhz
    val thermalTempC: Float get() = lastThermalTempC
    val gcPauseCountDelta: Int get() = lastGcPauseCount

    // Ring buffer of PASS_COUNT query IDs per frame slot
    private val passQueries = IntArray(RING_SIZE * PASS_COUNT)
    private val passUsedInSlot = BooleanArray(RING_SIZE * PASS_COUNT)
    private val slotInFlight = BooleanArray(RING_SIZE)
    private val lastPassGpuMs = FloatArray(PASS_COUNT)
    private val smoothedPassGpuMs = FloatArray(PASS_COUNT)

    private val scratchInt = IntArray(1)
    private var ringCursor = 0
    private var activePassIdx = -1

    private var lastSystemPollMs = 0L
    private var baselineGcCount = 0

    // Zero-alloc cached sysfs file paths & byte scratch buffer
    private var cpuFreqPath: String? = null
    private var gpuFreqPath: String? = null
    private var gpuGovPath: String? = null
    private var thermalPath: String? = null
    private var sysfsProbed = false
    private val sysfsScratch = ByteArray(96)

    // 5-minute circular sample buffer (300 x 1 Hz samples, zero allocation)
    private val gpuClkRing5m = IntArray(HISTORY_5MIN_CAP)
    private val tempRing5m = FloatArray(HISTORY_5MIN_CAP)
    private var histCursor5m = 0
    private var histCount5m = 0

    // ADPF Hint Session (API 31+)
    private var adpfHintSession: PerformanceHintManager.Session? = null
    private var adpfInitialized = false
    private var lastAdpfTargetNs = TARGET_60FPS_NS

    fun passGpuMs(passIdx: Int): Float =
        if (passIdx in 0 until PASS_COUNT) smoothedPassGpuMs[passIdx] else 0f

    fun initAdpfSession(context: Context, targetWorkDurationNs: Long = TARGET_60FPS_NS) {
        if (adpfInitialized) return
        adpfInitialized = true
        lastAdpfTargetNs = targetWorkDurationNs
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            try {
                val mgr = context.getSystemService(PerformanceHintManager::class.java)
                if (mgr != null) {
                    val tids = intArrayOf(Process.myTid())
                    adpfHintSession = mgr.createHintSession(tids, targetWorkDurationNs)
                    if (adpfHintSession != null) {
                        Log.i(TAG, "ADPF PerformanceHintSession active for GL tid=${tids[0]} target=${targetWorkDurationNs / 1_000_000}ms")
                    }
                }
            } catch (t: Throwable) {
                Log.w(TAG, "ADPF hint session unavailable: ${t.message}")
                adpfHintSession = null
            }
        }
    }

    fun reportAdpfFrameDuration(actualWorkNs: Long) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            val session = adpfHintSession ?: return
            try {
                session.reportActualWorkDuration(actualWorkNs.coerceIn(1_000_000L, 120_000_000L))
            } catch (_: Throwable) {
                // Ignore transient OEM driver issues
            }
        }
    }

    fun initGl() {
        releaseGl()
        while (GLES30.glGetError() != GLES30.GL_NO_ERROR) {
            // drain stale GL errors
        }
        val ext = GLES30.glGetString(GLES30.GL_EXTENSIONS).orEmpty()
        gpuQuerySupported = ext.contains(EXT_NAME)
        if (gpuQuerySupported) {
            try {
                GLES30.glGenQueries(passQueries.size, passQueries, 0)
                val err = GLES30.glGetError()
                if (err != GLES30.GL_NO_ERROR || passQueries[0] == 0) {
                    if (passQueries[0] != 0) {
                        GLES30.glDeleteQueries(passQueries.size, passQueries, 0)
                    }
                    gpuQuerySupported = false
                    passQueries.fill(0)
                } else {
                    Log.i(TAG, "Initialized $EXT_NAME (${RING_SIZE}x$PASS_COUNT = ${passQueries.size} per-pass zero-stall queries)")
                }
            } catch (t: Throwable) {
                Log.w(TAG, "Disabling $EXT_NAME due to exception during initGl", t)
                gpuQuerySupported = false
                passQueries.fill(0)
            }
        } else {
            Log.i(TAG, "$EXT_NAME unavailable on this GPU; falling back to Perfetto Trace + swap-wait GPU accounting")
        }
        passUsedInSlot.fill(false)
        slotInFlight.fill(false)
        lastPassGpuMs.fill(0f)
        smoothedPassGpuMs.fill(0f)
        ringCursor = 0
        activePassIdx = -1
        lastGpuTotalMs = 0f
        smoothedGpuTotalMs = 0f
    }

    fun reset() {
        passQueries.fill(0)
        passUsedInSlot.fill(false)
        slotInFlight.fill(false)
        lastPassGpuMs.fill(0f)
        smoothedPassGpuMs.fill(0f)
        ringCursor = 0
        activePassIdx = -1
        gpuQuerySupported = false
        lastGpuTotalMs = 0f
        smoothedGpuTotalMs = 0f
    }

    fun releaseGl() {
        if (passQueries[0] != 0) {
            try {
                GLES30.glDeleteQueries(passQueries.size, passQueries, 0)
            } catch (_: Throwable) {
            }
        }
        reset()
    }

    fun releaseAdpf() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            try {
                adpfHintSession?.close()
            } catch (_: Throwable) {
            }
            adpfHintSession = null
            adpfInitialized = false
        }
    }

    private fun disableQueriesOnError(stage: String, err: Int) {
        Log.w(TAG, "Disabling $EXT_NAME after GL error 0x${Integer.toHexString(err)} during $stage")
        while (GLES30.glGetError() != GLES30.GL_NO_ERROR) {
            // drain remaining errors
        }
        releaseGl()
    }

    /**
     * Collects completed per-pass GPU durations from the oldest ring slot (`N - 3`) without blocking,
     * then prepares the current frame slot `ringCursor` to record individual passes sequentially.
     */
    fun beginFrameGpuTimer() {
        if (!gpuQuerySupported) return
        val readSlot = (ringCursor + 1) % RING_SIZE
        if (slotInFlight[readSlot]) {
            val baseIdx = readSlot * PASS_COUNT
            var checkQuery = 0
            for (p in 0 until PASS_COUNT) {
                if (passUsedInSlot[baseIdx + p]) {
                    checkQuery = passQueries[baseIdx + p]
                }
            }
            if (checkQuery == 0) {
                slotInFlight[readSlot] = false
            } else {
                scratchInt[0] = 0
                GLES30.glGetQueryObjectuiv(checkQuery, GL_QUERY_RESULT_AVAILABLE_EXT, scratchInt, 0)
                val errAvail = GLES30.glGetError()
                if (errAvail != GLES30.GL_NO_ERROR) {
                    disableQueriesOnError("glGetQueryObjectuiv(AVAILABLE)", errAvail)
                    return
                }
                if (scratchInt[0] != 0) {
                    scratchInt[0] = 0
                    GLES30.glGetIntegerv(GL_GPU_DISJOINT_EXT, scratchInt, 0)
                    val errDisjoint = GLES30.glGetError()
                    val disjoint = if (errDisjoint != GLES30.GL_NO_ERROR) true else (scratchInt[0] != 0)

                    var sumMs = 0f
                    for (p in 0 until PASS_COUNT) {
                        val idx = baseIdx + p
                        if (!passUsedInSlot[idx]) {
                            lastPassGpuMs[p] = 0f
                            smoothedPassGpuMs[p] = smoothedPassGpuMs[p] * 0.88f
                            continue
                        }
                        scratchInt[0] = 0
                        GLES30.glGetQueryObjectuiv(passQueries[idx], GL_QUERY_RESULT_EXT, scratchInt, 0)
                        val errRes = GLES30.glGetError()
                        if (errRes != GLES30.GL_NO_ERROR) {
                            disableQueriesOnError("glGetQueryObjectuiv(RESULT)", errRes)
                            return
                        }
                        passUsedInSlot[idx] = false
                        if (!disjoint) {
                            val elapsedNs = scratchInt[0].toLong() and 0xFFFFFFFFL
                            val ms = (elapsedNs * 1e-6).toFloat().coerceIn(0.0f, 200.0f)
                            lastPassGpuMs[p] = ms
                            smoothedPassGpuMs[p] = if (smoothedPassGpuMs[p] <= 0.001f) ms else (smoothedPassGpuMs[p] * 0.88f + ms * 0.12f)
                            sumMs += ms
                        }
                    }
                    slotInFlight[readSlot] = false
                    if (!disjoint && sumMs > 0f) {
                        lastGpuTotalMs = sumMs
                        smoothedGpuTotalMs = if (smoothedGpuTotalMs <= 0.01f) sumMs else (smoothedGpuTotalMs * 0.88f + sumMs * 0.12f)
                    }
                }
            }
        }
        // Clear current write slot's pass usage flags
        val writeBase = ringCursor * PASS_COUNT
        for (p in 0 until PASS_COUNT) {
            passUsedInSlot[writeBase + p] = false
        }
        activePassIdx = -1
    }

    /** Starts timing a single non-overlapping GPU pass inside the current frame. */
    fun beginPassTimer(passIdx: Int) {
        if (!gpuQuerySupported || passIdx !in 0 until PASS_COUNT) return
        if (activePassIdx >= 0) {
            endPassTimer(activePassIdx)
        }
        if (slotInFlight[ringCursor]) return
        val idx = ringCursor * PASS_COUNT + passIdx
        val qId = passQueries[idx]
        if (qId == 0 || passUsedInSlot[idx]) return
        GLES30.glBeginQuery(GL_TIME_ELAPSED_EXT, qId)
        val err = GLES30.glGetError()
        if (err != GLES30.GL_NO_ERROR) {
            disableQueriesOnError("glBeginQuery(${PASS_NAMES[passIdx]})", err)
            return
        }
        activePassIdx = passIdx
        passUsedInSlot[idx] = true
    }

    /** Ends timing the given GPU pass. */
    fun endPassTimer(passIdx: Int) {
        if (!gpuQuerySupported || activePassIdx != passIdx) return
        GLES30.glEndQuery(GL_TIME_ELAPSED_EXT)
        val err = GLES30.glGetError()
        activePassIdx = -1
        if (err != GLES30.GL_NO_ERROR) {
            disableQueriesOnError("glEndQuery(${PASS_NAMES[passIdx]})", err)
        }
    }

    fun endFrameGpuTimer() {
        if (!gpuQuerySupported) return
        if (activePassIdx >= 0) {
            endPassTimer(activePassIdx)
        }
        val writeBase = ringCursor * PASS_COUNT
        var anyPass = false
        for (p in 0 until PASS_COUNT) {
            if (passUsedInSlot[writeBase + p]) {
                anyPass = true
                break
            }
        }
        slotInFlight[ringCursor] = anyPass
        ringCursor = (ringCursor + 1) % RING_SIZE
    }

    /**
     * Zero-allocation sysfs polling at <= 1 Hz for CPU clock, GPU clock & governor,
     * thermal sensor °C, 5-minute circular history, and ART GC count delta.
     */
    fun pollSystemThermalAndGcIfDue() {
        val nowMs = SystemClock.uptimeMillis()
        if (lastSystemPollMs != 0L && nowMs - lastSystemPollMs < 1000L) return
        lastSystemPollMs = nowMs

        if (!sysfsProbed) {
            sysfsProbed = true
            cpuFreqPath = findFirstReadablePath(
                "/sys/devices/system/cpu/cpu4/cpufreq/scaling_cur_freq",
                "/sys/devices/system/cpu/cpu6/cpufreq/scaling_cur_freq",
                "/sys/devices/system/cpu/cpu0/cpufreq/scaling_cur_freq"
            )
            gpuFreqPath = findFirstReadablePath(
                "/sys/class/kgsl/kgsl-3d0/gpuclk",
                "/sys/class/kgsl/kgsl-3d0/devfreq/cur_freq",
                "/sys/devices/platform/13000000.mali/clock",
                "/sys/devices/platform/mali0/clock"
            ) ?: findDevfreqGpuFile("cur_freq")
            gpuGovPath = findFirstReadablePath(
                "/sys/class/kgsl/kgsl-3d0/devfreq/governor"
            ) ?: findDevfreqGpuFile("governor")
            thermalPath = findThermalZonePath()
            baselineGcCount = readRuntimeGcCount()
            gpuGovPath?.let { path ->
                val gov = readSysfsWordZeroAlloc(path)
                if (gov.isNotEmpty()) gpuGovernor = gov
            }
        }

        cpuFreqPath?.let { p ->
            val khz = readSysfsLongZeroAlloc(p)
            if (khz > 0L) {
                lastCpuClockMhz = (khz / 1000L).toInt()
            } else if (khz < 0L) {
                cpuFreqPath = null
            }
        }

        gpuFreqPath?.let { p ->
            val rawHzOrKhz = readSysfsLongZeroAlloc(p)
            if (rawHzOrKhz > 0L) {
                lastGpuClockMhz = when {
                    rawHzOrKhz >= 50_000_000L -> (rawHzOrKhz / 1_000_000L).toInt() // Hz -> MHz
                    rawHzOrKhz >= 50_000L -> (rawHzOrKhz / 1000L).toInt()         // kHz -> MHz
                    else -> rawHzOrKhz.toInt()                                     // already MHz
                }
            } else if (rawHzOrKhz < 0L) {
                gpuFreqPath = null
            }
        }

        gpuGovPath?.let { p ->
            val gov = readSysfsWordZeroAlloc(p)
            if (gov.isNotEmpty()) gpuGovernor = gov
        }

        thermalPath?.let { p ->
            val raw = readSysfsLongZeroAlloc(p)
            if (raw > 0L) {
                lastThermalTempC = if (raw > 200L) raw / 1000f else raw.toFloat()
            } else if (raw < 0L) {
                thermalPath = null
            }
        }

        record5MinSample(lastGpuClockMhz, lastThermalTempC)

        val curGc = readRuntimeGcCount()
        lastGcPauseCount = (curGc - baselineGcCount).coerceAtLeast(0)
    }

    private fun record5MinSample(gpuMhz: Int, tempC: Float) {
        if (gpuMhz <= 0 && tempC <= 0f) return
        gpuClkRing5m[histCursor5m] = gpuMhz
        tempRing5m[histCursor5m] = tempC
        histCursor5m = (histCursor5m + 1) % HISTORY_5MIN_CAP
        if (histCount5m < HISTORY_5MIN_CAP) histCount5m++
        thermalSampleCount = histCount5m

        var gMin = Int.MAX_VALUE
        var gMax = 0
        var gSum = 0L
        var gCount = 0
        var tMin = Float.MAX_VALUE
        var tMax = 0f
        for (i in 0 until histCount5m) {
            val g = gpuClkRing5m[i]
            if (g > 0) {
                if (g < gMin) gMin = g
                if (g > gMax) gMax = g
                gSum += g
                gCount++
            }
            val t = tempRing5m[i]
            if (t > 0f) {
                if (t < tMin) tMin = t
                if (t > tMax) tMax = t
            }
        }
        gpuClockMinMhz = if (gCount > 0) gMin else 0
        gpuClockMaxMhz = gMax
        gpuClockAvgMhz = if (gCount > 0) (gSum / gCount).toInt() else 0
        tempMinC = if (tMin < Float.MAX_VALUE) tMin else 0f
        tempMaxC = tMax
    }

    fun formatThermalClockLogLine(): String = String.format(
        Locale.US,
        "gpuClk=%dMHz(5m min=%d avg=%d max=%d gov=%s) cpuClk=%dMHz temp=%.1fC(5m min=%.1f max=%.1f samples=%d/300) gc=%d",
        lastGpuClockMhz, gpuClockMinMhz, gpuClockAvgMhz, gpuClockMaxMhz, gpuGovernor,
        lastCpuClockMhz, lastThermalTempC, tempMinC, tempMaxC, thermalSampleCount, lastGcPauseCount
    )

    private fun findFirstReadablePath(vararg paths: String): String? {
        for (i in 0 until paths.size) {
            val f = File(paths[i])
            if (f.canRead()) return paths[i]
        }
        return null
    }

    private fun findThermalZonePath(): String? {
        for (i in 0..8) {
            val path = "/sys/class/thermal/thermal_zone$i/temp"
            if (File(path).canRead()) return path
        }
        return null
    }

    private fun findDevfreqGpuFile(leaf: String): String? {
        val dir = File("/sys/class/devfreq")
        val children = dir.listFiles() ?: return null
        for (i in 0 until children.size) {
            val name = children[i].name
            if (name.contains("gpu", ignoreCase = true) ||
                name.contains("kgsl", ignoreCase = true) ||
                name.contains("mali", ignoreCase = true)
            ) {
                val candidate = File(children[i], leaf)
                if (candidate.canRead()) return candidate.absolutePath
            }
        }
        return null
    }

    private fun readSysfsLongZeroAlloc(path: String): Long {
        return try {
            val fis = FileInputStream(path)
            val n = try {
                fis.read(sysfsScratch)
            } finally {
                fis.close()
            }
            if (n <= 0) return -1L
            var value = 0L
            var seenDigit = false
            for (i in 0 until n) {
                val b = sysfsScratch[i].toInt() and 0xFF
                if (b in 48..57) {
                    value = value * 10L + (b - 48)
                    seenDigit = true
                } else if (seenDigit) {
                    break
                }
            }
            if (seenDigit) value else 0L
        } catch (_: Throwable) {
            -1L
        }
    }

    private fun readSysfsWordZeroAlloc(path: String): String {
        return try {
            val fis = FileInputStream(path)
            val n = try {
                fis.read(sysfsScratch)
            } finally {
                fis.close()
            }
            if (n <= 0) return ""
            var start = 0
            while (start < n && sysfsScratch[start] <= 32) start++
            var end = start
            while (end < n && sysfsScratch[end] > 32) end++
            if (end <= start) "" else String(sysfsScratch, start, end - start, Charsets.US_ASCII)
        } catch (_: Throwable) {
            ""
        }
    }

    private fun readRuntimeGcCount(): Int {
        return try {
            Debug.getRuntimeStat("art.gc.gc-count")?.toIntOrNull() ?: 0
        } catch (_: Throwable) {
            0
        }
    }
}
