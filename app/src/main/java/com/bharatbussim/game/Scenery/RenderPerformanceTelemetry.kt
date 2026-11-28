package com.bharatbussim.game.scenery

import androidx.compose.runtime.Immutable

/**
 * Immutable snapshot of real-time rendering & simulation telemetry published at ~4 Hz from the GL thread
 * to the in-game debug overlay (zero per-frame heap allocations on the GL thread).
 *
 * Part 3C Full-Frame Accounting:
 * - `frameMs` = `glCpuTotalMs` + `swapVsyncWaitMs` (100% of GL thread wall clock accounted for!)
 * - `gpuTotalMs` measured via `EXT_disjoint_timer_query` when supported (else honest swap-wait bound flag)
 * - Main-thread subsystems (`cpuPhysicsMs`, `cpuTrafficAiMs`, `cpuComposeHudMs`, `cpuMinimapMs`)
 *   recorded lock-free via [RenderPerformanceTelemetry] so UI/physics overhead is never hidden.
 */
@Immutable
data class RenderDebugSnapshot(
    val fps: Float = 0f,
    val frameMs: Float = 0f,
    val drawCalls: Int = 0,
    val triangles: Long = 0L,
    val loadedChunks: Int = 0,
    val visibleChunks: Int = 0,
    val roadChunksInRange: Int = 0,
    val qualityLabel: String = "Ultra",
    // Auto quality scaler & diagnostic state
    val renderScale: Float = 1.0f,
    val autoQualityStep: Int = 0,
    val overdrawDebug: Boolean = false,
    val showScaleDebug: Boolean = true,
    val lodDebugEnabled: Boolean = false,
    val opaqueSolidTreeDebug: Boolean = false,
    val blankRoadsideDebug: Boolean = false,
    val blankSegmentCount: Int = 0,
    // Complete GL-thread + GPU + Swap/VSync accounting (sum of glCpuTotalMs + swapVsyncWaitMs == frameMs)
    val glCpuTotalMs: Float = 0f,
    val swapVsyncWaitMs: Float = 0f,
    val gpuTotalMs: Float = 0f,
    val gpuQuerySupported: Boolean = false,
    // Per-pass hardware GPU timings (milliseconds from EXT_disjoint_timer_query)
    val gpuShadowMs: Float = 0f,
    val gpuTerrainMs: Float = 0f,
    val gpuRoadMs: Float = 0f,
    val gpuOpaqueSceneryMs: Float = 0f,
    val gpuBusTrafficMs: Float = 0f,
    val gpuSkyMs: Float = 0f,
    val gpuFoliageNearMs: Float = 0f,
    val gpuFoliageBillboardMs: Float = 0f,
    val gpuBloomSsaoMs: Float = 0f,
    val gpuTonemapCompositeMs: Float = 0f,
    // Per-stage GL CPU timings (milliseconds, EMA-smoothed on GL thread)
    val stageChunkUpdateMs: Float = 0f,
    val stageCullMs: Float = 0f,
    val stageUploadMs: Float = 0f,
    val stageShadowMs: Float = 0f,
    val stageMainPassMs: Float = 0f,
    val stageFoliageMs: Float = 0f,
    val stageBusMs: Float = 0f,
    val stageTrafficMs: Float = 0f,
    val stagePostFxMs: Float = 0f,
    // Main-thread simulation & Compose UI timings (milliseconds, EMA-smoothed)
    val cpuPhysicsMs: Float = 0f,
    val cpuTrafficAiMs: Float = 0f,
    val cpuComposeHudMs: Float = 0f,
    val cpuMinimapMs: Float = 0f,
    val hudRecomposeHz: Float = 0f,
    // Thermal, CPU/GPU clock, 5-min window & GC diagnostics (polled at 1 Hz)
    val cpuClockMhz: Int = 0,
    val gpuClockMhz: Int = 0,
    val gpuGovernor: String = "n/a",
    val gpuClockMinMhz: Int = 0,
    val gpuClockMaxMhz: Int = 0,
    val thermalTempC: Float = 0f,
    val tempMaxC: Float = 0f,
    val gcPauseCount: Int = 0,
    val etc2CompressedArrays: Int = 0,
    val etc2TotalTextureArrays: Int = 0,
    // Per-category draw counts for live auditing & verifying 0 old scenery draws
    val roadDraws: Int = 0,
    val landmarkDraws: Int = 0,
    val kuthiranDraws: Int = 0,
    val fuelStationDraws: Int = 0,
    val railwayDraws: Int = 0,
    val trafficDraws: Int = 0,
    val waterDraws: Int = 0,
    val signboardDraws: Int = 0,
    val busDraws: Int = 0,
    val sceneryStaticDraws: Int = 0,
    val sceneryInstancedDraws: Int = 0,
    val buildingDraws: Int = 0,
    val propDraws: Int = 0,
    val scenerySignDraws: Int = 0,
    val treeDraws: Int = 0,
    val understoryDraws: Int = 0,
    val farWallDraws: Int = 0,
    val visibleSceneryInstances: Int = 0,
    val postFxDraws: Int = 0,
    // Part 3G permanent tree rendering diagnostics
    val loadedTreesInChunks: Int = 0,
    val postCullTrees: Int = 0,
    val lod0TreesDrawn: Int = 0,
    val lod1TreesDrawn: Int = 0,
    val lod2TreesDrawn: Int = 0,
    val lod3ImpostorsDrawn: Int = 0,
    val treeVertsSubmitted: Long = 0L,
    val lastTreeGlError: Int = 0,
    val zeroTreesAnomaly: Boolean = false,
    val treeAtlasSummary: String = "",
    val treeSelfTestSummary: String = "",
    // Legacy removed categories — MUST remain strictly 0
    val oldGDriveDraws: Int = 0,
    val oldBuildingsDraws: Int = 0,
    val oldTreesDraws: Int = 0,
    val oldLawnsDraws: Int = 0,
    val oldPropsDraws: Int = 0
) {
    val totalOldSceneryDraws: Int
        get() = oldGDriveDraws + oldBuildingsDraws + oldTreesDraws + oldLawnsDraws + oldPropsDraws

    val accountedGlWallMs: Float
        get() = glCpuTotalMs + swapVsyncWaitMs

    val totalCpuAllThreadsMs: Float
        get() = glCpuTotalMs + cpuPhysicsMs + cpuComposeHudMs + cpuMinimapMs
}

/**
 * Shared lock-free telemetry bridge between [com.bharatbussim.game.ui.ThrissurGlWorldRenderer],
 * the main-thread physics/Compose loop, and the Compose debug overlay.
 * Zero per-frame heap allocations on either GL or UI threads.
 */
object RenderPerformanceTelemetry {
    @Volatile
    var snapshot: RenderDebugSnapshot = RenderDebugSnapshot()
        private set

    // Lock-free EMA accumulators written by Main/Physics/Compose threads & read by GL thread at 4 Hz
    @Volatile
    var emaPhysicsMs: Float = 0f
        private set

    @Volatile
    var emaTrafficAiMs: Float = 0f
        private set

    @Volatile
    var emaComposeHudMs: Float = 0f
        private set

    @Volatile
    var emaMinimapMs: Float = 0f
        private set

    @Volatile
    var measuredHudRecomposeHz: Float = 0f
        private set

    val hudRecomposeHz: Float get() = measuredHudRecomposeHz

    private var hudRecomposeCountWindow: Int = 0
    private var hudRecomposeWindowStartNs: Long = 0L

    fun recordPhysicsStepMs(totalMs: Float, trafficAiMs: Float) {
        emaPhysicsMs = emaPhysicsMs * 0.88f + totalMs.coerceIn(0f, 100f) * 0.12f
        emaTrafficAiMs = emaTrafficAiMs * 0.88f + trafficAiMs.coerceIn(0f, 100f) * 0.12f
    }

    fun recordComposeHudMs(ms: Float) {
        emaComposeHudMs = emaComposeHudMs * 0.85f + ms.coerceIn(0f, 100f) * 0.15f
        val now = System.nanoTime()
        if (hudRecomposeWindowStartNs == 0L) {
            hudRecomposeWindowStartNs = now
            hudRecomposeCountWindow = 1
        } else {
            hudRecomposeCountWindow++
            val elapsedNs = now - hudRecomposeWindowStartNs
            if (elapsedNs >= 1_000_000_000L) {
                measuredHudRecomposeHz = (hudRecomposeCountWindow * 1_000_000_000.0 / elapsedNs).toFloat()
                hudRecomposeCountWindow = 0
                hudRecomposeWindowStartNs = now
            }
        }
    }

    fun recordMinimapDrawMs(ms: Float) {
        emaMinimapMs = emaMinimapMs * 0.85f + ms.coerceIn(0f, 100f) * 0.15f
    }

    fun publish(newSnapshot: RenderDebugSnapshot) {
        snapshot = newSnapshot
    }

    fun reset() {
        snapshot = RenderDebugSnapshot()
        emaPhysicsMs = 0f
        emaTrafficAiMs = 0f
        emaComposeHudMs = 0f
        emaMinimapMs = 0f
        measuredHudRecomposeHz = 0f
        hudRecomposeCountWindow = 0
        hudRecomposeWindowStartNs = 0L
    }
}
