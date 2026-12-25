package com.bharatbussim.game.scenery

/**
 * User-selectable Graphics Quality presets exposed in the Pause / Settings menu.
 * Default preset is [ULTRA].
 *
 * Part 3C 60 FPS (45 FPS floor) crisp-visual budget:
 * - Minimum dynamic render scale strictly >= 85% (never blurry 65%!)
 * - Tight 100 m road-graph chunk streaming (`<= 20..24` active chunks with hysteresis)
 * - 3-frame ring-buffered coalesced instancing with per-instance frustum & LOD culling (0 sync stalls)
 * - Quarter-resolution bloom (2 passes) & quarter-resolution depth SSAO + R11G11B10F HDR + fast FXAA
 * - 2-cascade opaque shadow proxies within 78 m (1024..1536 atlas) with far-cascade frame-skip
 * - Non-blur quality savings applied FIRST (SSAO -> far shadow -> small 5% scale steps) with rapid recovery to 100%
 */
enum class GraphicsQualityPreset(
    val label: String,
    val farClipM: Float,
    val sceneryDrawDistScale: Float,
    val streamRadiusM: Float,
    val maxActiveChunks: Int,
    val terrainExtentM: Float,
    val shadowCascades: Int,
    val shadowAtlasSize: Int,
    val shadowMinMoveMeters: Float,
    val shadowStaticCadenceFrames: Int,
    val enableHdrPostProcess: Boolean,
    val enableBloom: Boolean,
    val ssaoTapCount: Int,
    val enableFxaa: Boolean,
    val enableWetAsphaltSheen: Boolean,
    val maxChunkUploadsPerFrame: Int,
    val chunkUploadBudgetMs: Float
) {
    LOW(
        label = "Low",
        farClipM = 620f,
        sceneryDrawDistScale = 0.78f,
        streamRadiusM = 260f,
        maxActiveChunks = 16,
        terrainExtentM = 640f,
        shadowCascades = 0,
        shadowAtlasSize = 0,
        shadowMinMoveMeters = 999f,
        shadowStaticCadenceFrames = 999,
        enableHdrPostProcess = false,
        enableBloom = false,
        ssaoTapCount = 0,
        enableFxaa = false,
        enableWetAsphaltSheen = false,
        maxChunkUploadsPerFrame = 3,
        chunkUploadBudgetMs = 1.5f
    ),
    HIGH(
        label = "High",
        farClipM = 860f,
        sceneryDrawDistScale = 0.94f,
        streamRadiusM = 330f,
        maxActiveChunks = 20,
        terrainExtentM = 880f,
        shadowCascades = 2,
        shadowAtlasSize = 1024,
        shadowMinMoveMeters = 3.0f,
        shadowStaticCadenceFrames = 14,
        enableHdrPostProcess = true,
        enableBloom = true,
        ssaoTapCount = 0,
        enableFxaa = true,
        enableWetAsphaltSheen = true,
        maxChunkUploadsPerFrame = 4,
        chunkUploadBudgetMs = 2.0f
    ),
    ULTRA(
        label = "Ultra",
        farClipM = 1050f,
        sceneryDrawDistScale = 1.00f,
        streamRadiusM = 400f,
        maxActiveChunks = 24,
        terrainExtentM = 1050f,
        shadowCascades = 2,
        shadowAtlasSize = 1536,
        shadowMinMoveMeters = 2.0f,
        shadowStaticCadenceFrames = 10,
        enableHdrPostProcess = true,
        enableBloom = true,
        ssaoTapCount = 4,
        enableFxaa = true,
        enableWetAsphaltSheen = true,
        maxChunkUploadsPerFrame = 4,
        chunkUploadBudgetMs = 2.4f
    )
}

/**
 * Live diagnostic switches toggled from the Debug HUD or Pause Menu (zero per-frame allocations).
 */
object RenderDebugFlags {
    /** Additive pixel overdraw heatmap overlay (blue = 1x, cyan = 2x, green = 3x, yellow = 5x, red >= 8x). */
    @Volatile
    var overdrawDebugEnabled: Boolean = false

    /** Debug toggle: when true, locks internal render scale to 100% native (bypasses auto-scale down to 85%). */
    @Volatile
    var showRenderScaleDebug: Boolean = false

    /** Debug toggle: color-codes tree/scenery LOD tiers (Blue=LOD0, Green=LOD1, Yellow=LOD2, Red=Billboard). */
    @Volatile
    var lodDebugEnabled: Boolean = false

    /** Optional synchronous glFinish() diagnostic (kept OFF by default to prevent pipeline stalls!). */
    @Volatile
    var gpuStageSyncProfileEnabled: Boolean = false

    /**
     * Part 3G Diagnostic Mode: draws EVERY tree instance in active loaded chunks as an opaque
     * species-colored solid mesh with NO alpha discard, NO LOD downgrade, and NO culling.
     */
    @Volatile
    var opaqueSolidTreeDebugEnabled: Boolean = false

    /** Debug toggle: draws detected blank roadside segments as red 3D markers along road edges. */
    @Volatile
    var blankRoadsideDebugEnabled: Boolean = false

    /** Dev-only debug overlay: draws RoadReservation zones (carriageway, platform, frontage line) and highlights any violations in red (zero cost when OFF). */
    @Volatile
    var roadReservationDebugEnabled: Boolean = false

    /** Diagnostic toggle: runs TreeRenderSelfTest GPU verification on startup (disabled on normal launches). */
    @Volatile
    var runStartupSelfTest: Boolean = false

    fun toggleOverdrawDebug(): Boolean {
        val next = !overdrawDebugEnabled
        overdrawDebugEnabled = next
        return next
    }

    fun toggleRenderScaleDebug(): Boolean {
        val next = !showRenderScaleDebug
        showRenderScaleDebug = next
        return next
    }

    fun toggleLodDebug(): Boolean {
        val next = !lodDebugEnabled
        lodDebugEnabled = next
        return next
    }

    fun toggleOpaqueSolidTreeDebug(): Boolean {
        val next = !opaqueSolidTreeDebugEnabled
        opaqueSolidTreeDebugEnabled = next
        return next
    }

    fun toggleBlankRoadsideDebug(): Boolean {
        val next = !blankRoadsideDebugEnabled
        blankRoadsideDebugEnabled = next
        return next
    }

    fun toggleRoadReservationDebug(): Boolean {
        val next = !roadReservationDebugEnabled
        roadReservationDebugEnabled = next
        return next
    }
}

/**
 * Crisp-First Automatic Dynamic Quality Scaler (Part 3C — zero allocations per frame).
 *
 * Keeps [GraphicsQualityPreset.ULTRA] at 100% render scale as the default target and **NEVER**
 * drops internal render scale below [MIN_RENDER_SCALE] (`85%`) so the image stays razor sharp:
 * - Step 0: `100%` scale, full Ultra (SSAO + Bloom + 2 Shadow Cascades + FXAA)
 * - Step 1: `100%` scale, disables quarter-res SSAO first (zero sharpness loss!)
 * - Step 2: `95%` scale, 1 near shadow cascade (<= 26 m) + Bloom
 * - Step 3: `90%` scale, 1 near shadow cascade, Bloom off
 * - Step 4: `85%` scale (hard floor — never blurrier!), shadows off, fast composite
 *
 * Recovers back to 100% rapidly (`< 15.8 ms` sustained for `1.5 s` per step).
 */
class AdaptiveQualityController {
    companion object {
        const val STEP_DOWN_THRESHOLD_MS = 20.0f
        const val STEP_DOWN_HOLD_SEC = 2.0f
        const val STEP_UP_THRESHOLD_MS = 15.8f
        const val STEP_UP_HOLD_SEC = 1.5f
        const val MIN_RENDER_SCALE = 0.85f
        const val MAX_AUTO_STEP = 4

        // Small 5% steps strictly >= 85%; Step 1 saves GPU via SSAO before touching resolution!
        private val RES_SCALES = floatArrayOf(1.00f, 1.00f, 0.95f, 0.90f, 0.85f)
    }

    var autoStep: Int = 0
        private set

    private var smoothedMs: Float = 16.0f
    private var overBudgetSec: Float = 0f
    private var underBudgetSec: Float = 0f

    val resolutionScale: Float
        get() = RES_SCALES[autoStep.coerceIn(0, MAX_AUTO_STEP)]

    fun effectiveSsaoTaps(preset: GraphicsQualityPreset): Int =
        if (autoStep >= 1) 0 else preset.ssaoTapCount

    fun effectiveShadowCascades(preset: GraphicsQualityPreset): Int = when {
        preset.shadowCascades == 0 -> 0
        autoStep >= 4 -> 0
        autoStep >= 2 -> 1
        else -> preset.shadowCascades.coerceAtMost(2)
    }

    fun effectiveBloomEnabled(preset: GraphicsQualityPreset): Boolean =
        preset.enableBloom && autoStep < 3

    fun reset() {
        autoStep = 0
        smoothedMs = 16.0f
        overBudgetSec = 0f
        underBudgetSec = 0f
    }

    /**
     * Feeds the latest frame duration in milliseconds and updates [autoStep] deterministically.
     * Returns true if [autoStep] changed on this tick.
     */
    fun update(frameMs: Float): Boolean {
        val clampedMs = frameMs.coerceIn(2.0f, 250.0f)
        val dtSec = (clampedMs * 0.001f).coerceIn(0.002f, 0.25f)
        smoothedMs = smoothedMs * 0.86f + clampedMs * 0.14f

        var changed = false
        if (smoothedMs > STEP_DOWN_THRESHOLD_MS) {
            overBudgetSec += dtSec
            underBudgetSec = 0f
            if (overBudgetSec >= STEP_DOWN_HOLD_SEC && autoStep < MAX_AUTO_STEP) {
                autoStep++
                overBudgetSec = 0f
                changed = true
            }
        } else if (smoothedMs < STEP_UP_THRESHOLD_MS) {
            underBudgetSec += dtSec
            overBudgetSec = 0f
            if (underBudgetSec >= STEP_UP_HOLD_SEC && autoStep > 0) {
                autoStep--
                underBudgetSec = 0f
                changed = true
            }
        } else {
            overBudgetSec = (overBudgetSec - dtSec * 0.5f).coerceAtLeast(0f)
            underBudgetSec = (underBudgetSec - dtSec * 0.5f).coerceAtLeast(0f)
        }
        return changed
    }
}
