package com.bharatbussim.game.scenery

import com.bharatbussim.game.model.ThrissurOsmRoad
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.FloatBuffer
import java.nio.IntBuffer
import java.nio.ShortBuffer
import java.util.ArrayDeque
import kotlin.math.floor

/**
 * Strict LOD tier enumeration matching the Thrissur Part 3G Tree Look Target:
 * - [LOD0]: `< 40 m` (Full 3D hero trees)
 * - [LOD1]: `40 – 145 m` (3D low-poly merged crown cluster meshes, 200..800 tris)
 * - [LOD2]: `145 – 300 m` (3D simplified crown cluster meshes, 200..800 tris)
 * - [BILLBOARD]: `> 300 m` (3 crossed angled 3D quads with 8-view azimuth atlas)
 */
enum class SceneryLodTier {
    LOD0,
    LOD1,
    LOD2,
    BILLBOARD
}

/**
 * Pure-Kotlin LOD + dither-fade band calculator shared between GPU draw calls and unit tests.
 * Uses crisp, narrow Bayer 4x4 transitions around 40 m, 145 m, 300 m, and far-cull edges
 * so LOD transitions never visibly pop and never leave gaps.
 */
object SceneryLodPolicy {
    const val LOD0_MAX_M = 40.0f
    const val LOD1_MAX_M = 145.0f
    const val LOD2_MAX_M = 300.0f

    const val LOD0_DITHER_HALF_BAND_M = 2.0f   // 38..42 m cross-fade
    const val LOD1_DITHER_HALF_BAND_M = 5.0f   // 140..150 m cross-fade
    const val LOD2_DITHER_HALF_BAND_M = 10.0f  // 290..310 m cross-fade
    const val FAR_FADE_BAND_M = 28.0f

    fun selectTier(
        distM: Float,
        maxDrawDistM: Float,
        lod0LimitM: Float = LOD0_MAX_M,
        lod1LimitM: Float = LOD1_MAX_M,
        lod2LimitM: Float = LOD2_MAX_M
    ): SceneryLodTier? {
        if (distM > maxDrawDistM) return null
        return when {
            distM < lod0LimitM -> SceneryLodTier.LOD0
            distM < lod1LimitM -> SceneryLodTier.LOD1
            distM < lod2LimitM -> SceneryLodTier.LOD2
            else -> SceneryLodTier.BILLBOARD
        }
    }

    /**
     * Computes `[fadeInStart, fadeInEnd, fadeOutStart, fadeOutEnd]` distances for the GLSL
     * screen-door fade shader uniform `uLodFadeRange`.
     */
    fun computeDitherRange(
        tier: SceneryLodTier,
        maxDrawDistM: Float,
        lod0LimitM: Float = LOD0_MAX_M,
        lod1LimitM: Float = LOD1_MAX_M,
        lod2LimitM: Float = LOD2_MAX_M,
        out4: FloatArray
    ) {
        val farStart = (maxDrawDistM - FAR_FADE_BAND_M).coerceAtLeast(0f)
        when (tier) {
            SceneryLodTier.LOD0 -> {
                out4[0] = -10f
                out4[1] = -5f
                out4[2] = (lod0LimitM - LOD0_DITHER_HALF_BAND_M).coerceAtMost(farStart)
                out4[3] = (lod0LimitM + LOD0_DITHER_HALF_BAND_M).coerceAtMost(maxDrawDistM)
            }
            SceneryLodTier.LOD1 -> {
                out4[0] = (lod0LimitM - LOD0_DITHER_HALF_BAND_M).coerceAtLeast(0f)
                out4[1] = lod0LimitM + LOD0_DITHER_HALF_BAND_M
                out4[2] = (lod1LimitM - LOD1_DITHER_HALF_BAND_M).coerceAtMost(farStart)
                out4[3] = (lod1LimitM + LOD1_DITHER_HALF_BAND_M).coerceAtMost(maxDrawDistM)
            }
            SceneryLodTier.LOD2 -> {
                out4[0] = (lod1LimitM - LOD1_DITHER_HALF_BAND_M).coerceAtLeast(0f)
                out4[1] = lod1LimitM + LOD1_DITHER_HALF_BAND_M
                out4[2] = (lod2LimitM - LOD2_DITHER_HALF_BAND_M).coerceAtMost(farStart)
                out4[3] = (lod2LimitM + LOD2_DITHER_HALF_BAND_M).coerceAtMost(maxDrawDistM)
            }
            SceneryLodTier.BILLBOARD -> {
                out4[0] = (lod2LimitM - LOD2_DITHER_HALF_BAND_M).coerceAtLeast(0f)
                out4[1] = lod2LimitM + LOD2_DITHER_HALF_BAND_M
                out4[2] = farStart
                out4[3] = maxDrawDistM
            }
        }
    }
}

/**
 * 100 m × 100 m chunk descriptor indexed along the Thrissur OSM road graph.
 */
data class RoadGraphChunkCell(
    val key: Long,
    val cellX: Int,
    val cellZ: Int,
    val centerX: Float,
    val centerZ: Float,
    val roadCount: Int
)

/**
 * Indexes 100 m spatial chunks directly along the road graph (`thrissur_osm_roads.json`) so
 * the streaming engine keeps <= 20–24 active corridor chunks within the tuned stream radius
 * with smooth load/unload hysteresis and behind-bus eviction.
 */
class RoadGraphChunkGrid(val chunkSizeM: Float = 100.0f) {

    private val invChunkSize = 1.0f / chunkSizeM
    private val chunkMap = HashMap<Long, RoadGraphChunkCell>(1024)
    private val chunkList = ArrayList<RoadGraphChunkCell>(1024)

    val totalIndexedChunks: Int
        get() = chunkList.size

    fun chunkKey(cx: Int, cz: Int): Long =
        (cx.toLong() shl 32) or (cz.toLong() and 0xFFFFFFFFL)

    fun rebuildFromRoads(roads: List<ThrissurOsmRoad>, corridorPaddingCells: Int = 1) {
        chunkMap.clear()
        chunkList.clear()
        if (roads.isEmpty()) return

        val counts = HashMap<Long, Int>(1024)
        for (rIdx in 0 until roads.size) {
            val road = roads[rIdx]
            val pts = road.points
            if (pts.isEmpty()) continue
            val visitedForRoad = HashSet<Long>(pts.size / 2 + 8)
            for (pIdx in 0 until pts.size) {
                val p = pts[pIdx]
                val baseCx = floor(p.x * invChunkSize).toInt()
                val baseCz = floor(p.z * invChunkSize).toInt()
                for (dz in -corridorPaddingCells..corridorPaddingCells) {
                    for (dx in -corridorPaddingCells..corridorPaddingCells) {
                        val key = chunkKey(baseCx + dx, baseCz + dz)
                        if (visitedForRoad.add(key)) {
                            counts[key] = (counts[key] ?: 0) + 1
                        }
                    }
                }
            }
        }

        for ((key, roadHits) in counts) {
            val cx = (key shr 32).toInt()
            val cz = key.toInt()
            val cell = RoadGraphChunkCell(
                key = key,
                cellX = cx,
                cellZ = cz,
                centerX = (cx + 0.5f) * chunkSizeM,
                centerZ = (cz + 0.5f) * chunkSizeM,
                roadCount = roadHits
            )
            chunkMap[key] = cell
            chunkList.add(cell)
        }
    }

    fun getCell(key: Long): RoadGraphChunkCell? = chunkMap[key]

    /**
     * Collects all road-graph 100 m chunks within [streamRadiusM] of `(camX, camZ)` into [outCells]
     * without allocating intermediate collections. Returns number of chunks in range.
     */
    fun queryChunksInRadius(
        camX: Float,
        camZ: Float,
        streamRadiusM: Float,
        outCells: MutableList<RoadGraphChunkCell>
    ): Int {
        outCells.clear()
        val clampedR = streamRadiusM.coerceIn(220f, 1500f)
        val lim = clampedR + chunkSizeM * 0.60f
        val limSq = lim * lim
        for (i in 0 until chunkList.size) {
            val cell = chunkList[i]
            val dx = cell.centerX - camX
            val dz = cell.centerZ - camZ
            if (dx * dx + dz * dz <= limSq) {
                outCells.add(cell)
            }
        }
        return outCells.size
    }

    /**
     * Returns true when a loaded chunk should be unloaded because it is either beyond
     * forward/lateral streaming limits OR well behind the bus moving away from it.
     */
    fun shouldUnloadChunk(
        centerX: Float,
        centerZ: Float,
        camX: Float,
        camZ: Float,
        fwdX: Float,
        fwdZ: Float,
        streamRadiusM: Float
    ): Boolean {
        val dx = centerX - camX
        val dz = centerZ - camZ
        val distSq = dx * dx + dz * dz
        val clampedR = streamRadiusM.coerceIn(220f, 1500f)
        val along = dx * fwdX + dz * fwdZ

        // Evict chunks behind the bus quickly so active chunk slots stay packed far ahead down the road
        val behindUnloadDist = (clampedR * 0.34f).coerceIn(125f, 175f)
        if (along < -behindUnloadDist) return true

        // Allow far-ahead road corridor chunks to stay loaded up to ~2.15x streamRadiusM (~860..980 m on Ultra)
        val maxLimit = if (along >= -60f) minOf(clampedR * 2.15f + 120f, 1050f) else (clampedR + 85f)
        if (distSq > maxLimit * maxLimit) return true
        return false
    }
}

/**
 * Reusable direct native-memory staging buffer pool eliminating per-chunk `ByteBuffer.allocateDirect`
 * GC churn during 100 m chunk GPU uploads.
 */
class DirectStagingBufferPool(private val maxPooledBytes: Int = 2 * 1024 * 1024) {

    private var byteBuf: ByteBuffer? = null
    var allocationCount: Int = 0
        private set
    var reuseCount: Int = 0
        private set

    private fun obtainRaw(requiredBytes: Int): ByteBuffer {
        val cur = byteBuf
        if (cur != null && cur.capacity() >= requiredBytes) {
            reuseCount++
            cur.clear()
            return cur
        }
        val allocBytes = maxOf(requiredBytes, 65536).let { req ->
            var pow2 = 65536
            while (pow2 < req && pow2 < maxPooledBytes) pow2 = pow2 shl 1
            if (pow2 < req) req else pow2
        }
        allocationCount++
        val fresh = ByteBuffer.allocateDirect(allocBytes).order(ByteOrder.nativeOrder())
        if (allocBytes <= maxPooledBytes) {
            byteBuf = fresh
        }
        return fresh
    }

    fun stageFloats(src: FloatArray, count: Int = src.size): FloatBuffer {
        val raw = obtainRaw(count * 4)
        val fb = raw.asFloatBuffer()
        fb.put(src, 0, count)
        fb.flip()
        return fb
    }

    fun stageInts(src: IntArray, count: Int = src.size): IntBuffer {
        val raw = obtainRaw(count * 4)
        val ib = raw.asIntBuffer()
        ib.put(src, 0, count)
        ib.flip()
        return ib
    }

    fun stageShorts(src: ShortArray, count: Int = src.size): ShortBuffer {
        val raw = obtainRaw(count * 2)
        val sb = raw.asShortBuffer()
        sb.put(src, 0, count)
        sb.flip()
        return sb
    }

    fun release() {
        byteBuf = null
    }
}

/**
 * Generic bounded object pool for chunk batch/container reuse to minimize GC churn when
 * streaming chunks in and out along long Thrissur routes.
 */
class SceneryObjectPool<T>(
    private val maxSize: Int,
    private val factory: () -> T,
    private val resetter: (T) -> Unit
) {
    private val pool = ArrayDeque<T>(maxSize)
    var createdCount: Int = 0
        private set
    var recycledCount: Int = 0
        private set

    fun acquire(): T {
        val existing = pool.pollFirst()
        if (existing != null) {
            recycledCount++
            return existing
        }
        createdCount++
        return factory()
    }

    fun release(item: T) {
        resetter(item)
        if (pool.size < maxSize) {
            pool.addFirst(item)
        }
    }

    fun clear() {
        pool.clear()
    }
}

/**
 * Pluggable content provider interface so future parts (new Kerala trees, buildings, props, signs)
 * plug directly into [KeralaSceneryGlSystem] without modifying the streaming, instancing, or LOD core.
 */
internal interface SceneryContentProvider {
    val providerName: String
    fun buildContent(roads: List<ThrissurOsmRoad>): SceneryContentBundle
}

internal data class SceneryContentBundle(
    val assets: Map<String, SceneryModelAsset>,
    val instances: List<SceneryInstance>
)

/**
 * Clean-slate empty content provider active after removing all legacy scenery:
 * guarantees 0 legacy scenery draws while keeping the 100 m road-graph streaming,
 * instancing, merged static mesh, and LOD+dither pipeline live and ready for future parts.
 */
internal object EmptyCleanSlateSceneryProvider : SceneryContentProvider {
    override val providerName: String = "CleanSlateEmpty"
    override fun buildContent(roads: List<ThrissurOsmRoad>): SceneryContentBundle =
        SceneryContentBundle(emptyMap(), emptyList())
}
