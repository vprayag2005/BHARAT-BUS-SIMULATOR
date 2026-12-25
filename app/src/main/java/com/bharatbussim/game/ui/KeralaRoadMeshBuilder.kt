package com.bharatbussim.game.ui

import com.bharatbussim.game.model.ThrissurLaneLayout
import com.bharatbussim.game.model.kuthiranDistanceToJoin
import com.bharatbussim.game.model.BusTerminalRegistry
import com.bharatbussim.game.model.BusTerminalSpec
import com.bharatbussim.game.model.RoadEndCap
import com.bharatbussim.game.model.RoadFrame
import com.bharatbussim.game.model.RoadJunctionBellmouth
import com.bharatbussim.game.model.RoadMergeGore
import com.bharatbussim.game.model.RoadsideBarrierInput
import com.bharatbussim.game.model.ThrissurOsmRoad
import com.bharatbussim.game.model.ThrissurRoadRepository
import com.bharatbussim.game.model.Vec3
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * Watertight Procedural PBR Road, Junction, Kerb, Drain, Footpath, Shoulder & Marking Mesh Builder
 * for Bharat Bus Simulator — Thrissur Edition (OpenGL ES 3.0).
 *
 * Vertex Layout (12 floats = 48 bytes per vertex):
 *  [0..2]  px, py, pz      World position in meters (exact ShoranurRailwaySystem.computeRoadSurfaceY)
 *  [3..5]  nx, ny, nz      Unit surface normal
 *  [6..7]  uAcross, vAlong Road-space UVs (asphalt u in [-1..+1], edge strips u in [0..1], v in meters)
 *  [8..10] r, g, b         Base linear/sRGB surface color tint
 *  [11]    packedMatBias   `matId * 16.0f + depthBiasM`
 *                          matId:
 *                            0 = Weathered Kerala bitumen asphalt
 *                            1 = Road paint (white/yellow lines, zebra, arrows)
 *                            2 = Raised 3D kerb (black/yellow highway or granite urban)
 *                            3 = Concrete town footpath with tile joints
 *                            4 = Roadside concrete storm drain & slotted slab covers
 *                            5 = Rural red-laterite & mud shoulder
 *                            6 = Divided highway median curb & planter concrete
 *                            7 = Painted yellow-and-black 3D speed breaker
 *                            8 = Rigid PQC toll concrete pavement
 *                            9 = Preserved landmark ground plaza / rail ballast
 */
internal object KeralaRoadMeshBuilder {

    const val FLOATS_PER_VERTEX = 12

    const val MAT_ASPHALT = 0
    const val MAT_PAINT = 1
    const val MAT_KERB = 2
    const val MAT_FOOTPATH = 3
    const val MAT_DRAIN_SLAB = 4
    const val MAT_LATERITE_SHOULDER = 5
    const val MAT_MEDIAN = 6
    const val MAT_SPEED_BREAKER = 7
    const val MAT_PQC_CONCRETE = 8
    const val MAT_PLAZA = 9
    const val MAT_TACTILE = 10
    const val MAT_TERMINAL_THRESHOLD = 11

    internal const val TERMINAL_FOOTPATH_CROSSING_M = RoadPlatformConfig.TERMINAL_FOOTPATH_CROSSING_M

    fun packMatBias(matId: Int, biasM: Float = 0f): Float = matId * 16.0f + biasM

    data class BuiltRoadNetwork(
        val vertexFloats: FloatArray,
        val vertexCount: Int,
        val corridorBarriers: List<RoadsideBarrierInput>,
        val bellmouthCount: Int,
        val mergeGoreCount: Int,
        val endCapCount: Int
    )

    data class BuiltRoadNetworkChunked(
        val vertexChunks: List<FloatArray>,
        val totalFloats: Int,
        val vertexCount: Int,
        val corridorBarriers: List<RoadsideBarrierInput>,
        val bellmouthCount: Int,
        val mergeGoreCount: Int,
        val endCapCount: Int
    )

    private val EMPTY_FLOATS = FloatArray(0)
    private const val TRI_FLOATS = FLOATS_PER_VERTEX * 3
    // 7,282 triangles * 36 floats = 262,152 floats (~1.0 MB per chunk; exact multiple of 36 so no triangle splits across chunks)
    private const val CHUNK_FLOATS = 7_282 * TRI_FLOATS

    private class PrimitiveLongHashSet(expectedSize: Int) {
        private var keys: LongArray
        private var mask: Int
        private var size = 0
        private var maxFill: Int
        private var hasZero = false

        init {
            var cap = 16
            val target = max(16, (expectedSize / 0.65).toInt() + 1)
            while (cap < target && cap < (1 shl 28)) cap = cap shl 1
            keys = LongArray(cap)
            mask = cap - 1
            maxFill = (cap * 0.65).toInt()
        }

        private fun mix64(z0: Long): Long {
            var z = z0
            z = (z xor (z ushr 33)) * 0xff51afd7ed558ccdUL.toLong()
            z = (z xor (z ushr 33)) * 0xc4ceb9fe1a85ec53UL.toLong()
            return z xor (z ushr 33)
        }

        fun add(key: Long): Boolean {
            if (key == 0L) {
                if (hasZero) return false
                hasZero = true
                return true
            }
            if (size >= maxFill) rehash()
            var slot = mix64(key).toInt() and mask
            while (true) {
                val cur = keys[slot]
                if (cur == 0L) {
                    keys[slot] = key
                    size++
                    return true
                }
                if (cur == key) return false
                slot = (slot + 1) and mask
            }
        }

        private fun rehash() {
            val oldKeys = keys
            val newCap = oldKeys.size shl 1
            val newKeys = LongArray(newCap)
            val newMask = newCap - 1
            for (k in oldKeys) {
                if (k != 0L) {
                    var slot = mix64(k).toInt() and newMask
                    while (newKeys[slot] != 0L) {
                        slot = (slot + 1) and newMask
                    }
                    newKeys[slot] = k
                }
            }
            keys = newKeys
            mask = newMask
            maxFill = (newCap * 0.65).toInt()
        }
    }

    internal class DynamicFloatBuffer(initialFloats: Int = CHUNK_FLOATS) {
        val chunkCap: Int = if (initialFloats in 1 until CHUNK_FLOATS) {
            (((initialFloats + TRI_FLOATS - 1) / TRI_FLOATS) * TRI_FLOATS).coerceAtLeast(TRI_FLOATS * 64)
        } else {
            CHUNK_FLOATS
        }
        val chunks = ArrayList<FloatArray>(64)
        var activeChunk = FloatArray(chunkCap)
        var activeOffset = 0
        var totalFloats = 0

        init {
            chunks.add(activeChunk)
        }

        fun emitVertex(
            x: Float, y: Float, z: Float,
            nx: Float, ny: Float, nz: Float,
            u: Float, v: Float,
            r: Float, g: Float, b: Float,
            matBias: Float
        ) {
            if (activeOffset + FLOATS_PER_VERTEX > chunkCap) {
                activeChunk = FloatArray(chunkCap)
                chunks.add(activeChunk)
                activeOffset = 0
            }
            val arr = activeChunk
            var c = activeOffset
            arr[c++] = x; arr[c++] = y; arr[c++] = z
            arr[c++] = nx; arr[c++] = ny; arr[c++] = nz
            arr[c++] = u; arr[c++] = v
            arr[c++] = r; arr[c++] = g; arr[c++] = b
            arr[c++] = matBias
            activeOffset = c
            totalFloats += FLOATS_PER_VERTEX
        }

        fun emitTri(
            x0: Float, y0: Float, z0: Float, u0: Float, v0: Float,
            x1: Float, y1: Float, z1: Float, u1: Float, v1: Float,
            x2: Float, y2: Float, z2: Float, u2: Float, v2: Float,
            nx: Float, ny: Float, nz: Float,
            r: Float, g: Float, b: Float,
            matBias: Float
        ) {
            val e1x = x1 - x0; val e1y = y1 - y0; val e1z = z1 - z0
            val e2x = x2 - x0; val e2y = y2 - y0; val e2z = z2 - z0
            val cx = e1y * e2z - e1z * e2y
            val cy = e1z * e2x - e1x * e2z
            val cz = e1x * e2y - e1y * e2x
            if (cx * cx + cy * cy + cz * cz < 1e-10f) return
            emitVertex(x0, y0, z0, nx, ny, nz, u0, v0, r, g, b, matBias)
            if (cx * nx + cy * ny + cz * nz < 0f) {
                emitVertex(x2, y2, z2, nx, ny, nz, u2, v2, r, g, b, matBias)
                emitVertex(x1, y1, z1, nx, ny, nz, u1, v1, r, g, b, matBias)
            } else {
                emitVertex(x1, y1, z1, nx, ny, nz, u1, v1, r, g, b, matBias)
                emitVertex(x2, y2, z2, nx, ny, nz, u2, v2, r, g, b, matBias)
            }
        }

        fun emitQuad(
            x0: Float, y0: Float, z0: Float, u0: Float, v0: Float,
            x1: Float, y1: Float, z1: Float, u1: Float, v1: Float,
            x2: Float, y2: Float, z2: Float, u2: Float, v2: Float,
            x3: Float, y3: Float, z3: Float, u3: Float, v3: Float,
            nx: Float, ny: Float, nz: Float,
            r: Float, g: Float, b: Float,
            matBias: Float
        ) {
            emitTri(x0, y0, z0, u0, v0, x1, y1, z1, u1, v1, x2, y2, z2, u2, v2, nx, ny, nz, r, g, b, matBias)
            emitTri(x0, y0, z0, u0, v0, x2, y2, z2, u2, v2, x3, y3, z3, u3, v3, nx, ny, nz, r, g, b, matBias)
        }

        fun emitSmoothNormalTri(
            x0: Float, y0: Float, z0: Float, n0x: Float, n0y: Float, n0z: Float, u0: Float, v0: Float,
            x1: Float, y1: Float, z1: Float, n1x: Float, n1y: Float, n1z: Float, u1: Float, v1: Float,
            x2: Float, y2: Float, z2: Float, n2x: Float, n2y: Float, n2z: Float, u2: Float, v2: Float,
            r: Float, g: Float, b: Float,
            matBias: Float
        ) {
            val e1x = x1 - x0; val e1y = y1 - y0; val e1z = z1 - z0
            val e2x = x2 - x0; val e2y = y2 - y0; val e2z = z2 - z0
            val cx = e1y * e2z - e1z * e2y
            val cy = e1z * e2x - e1x * e2z
            val cz = e1x * e2y - e1y * e2x
            if (cx * cx + cy * cy + cz * cz < 1e-10f) return
            val avgNx = n0x + n1x + n2x
            val avgNy = n0y + n1y + n2y
            val avgNz = n0z + n1z + n2z
            emitVertex(x0, y0, z0, n0x, n0y, n0z, u0, v0, r, g, b, matBias)
            if (cx * avgNx + cy * avgNy + cz * avgNz < 0f) {
                emitVertex(x2, y2, z2, n2x, n2y, n2z, u2, v2, r, g, b, matBias)
                emitVertex(x1, y1, z1, n1x, n1y, n1z, u1, v1, r, g, b, matBias)
            } else {
                emitVertex(x1, y1, z1, n1x, n1y, n1z, u1, v1, r, g, b, matBias)
                emitVertex(x2, y2, z2, n2x, n2y, n2z, u2, v2, r, g, b, matBias)
            }
        }

        fun emitSmoothNormalQuad(
            x0: Float, y0: Float, z0: Float, n0x: Float, n0y: Float, n0z: Float, u0: Float, v0: Float,
            x1: Float, y1: Float, z1: Float, n1x: Float, n1y: Float, n1z: Float, u1: Float, v1: Float,
            x2: Float, y2: Float, z2: Float, n2x: Float, n2y: Float, n2z: Float, u2: Float, v2: Float,
            x3: Float, y3: Float, z3: Float, n3x: Float, n3y: Float, n3z: Float, u3: Float, v3: Float,
            r: Float, g: Float, b: Float,
            matBias: Float
        ) {
            emitSmoothNormalTri(
                x0, y0, z0, n0x, n0y, n0z, u0, v0,
                x1, y1, z1, n1x, n1y, n1z, u1, v1,
                x2, y2, z2, n2x, n2y, n2z, u2, v2,
                r, g, b, matBias
            )
            emitSmoothNormalTri(
                x0, y0, z0, n0x, n0y, n0z, u0, v0,
                x2, y2, z2, n2x, n2y, n2z, u2, v2,
                x3, y3, z3, n3x, n3y, n3z, u3, v3,
                r, g, b, matBias
            )
        }

        fun emitAutoNormalQuad(
            x0: Float, y0: Float, z0: Float, u0: Float, v0: Float,
            x1: Float, y1: Float, z1: Float, u1: Float, v1: Float,
            x2: Float, y2: Float, z2: Float, u2: Float, v2: Float,
            x3: Float, y3: Float, z3: Float, u3: Float, v3: Float,
            r: Float, g: Float, b: Float,
            matBias: Float,
            preferUpY: Boolean = true
        ) {
            val ax = x2 - x0; val ay = y2 - y0; val az = z2 - z0
            val bx = x3 - x1; val by = y3 - y1; val bz = z3 - z1
            var nx = ay * bz - az * by
            var ny = az * bx - ax * bz
            var nz = ax * by - ay * bx
            val len = sqrt(nx * nx + ny * ny + nz * nz)
            if (len < 1e-5f) {
                nx = 0f; ny = 1f; nz = 0f
            } else {
                nx /= len; ny /= len; nz /= len
                if (preferUpY && ny < 0f) {
                    nx = -nx; ny = -ny; nz = -nz
                }
            }
            emitQuad(
                x0, y0, z0, u0, v0,
                x1, y1, z1, u1, v1,
                x2, y2, z2, u2, v2,
                x3, y3, z3, u3, v3,
                nx, ny, nz, r, g, b, matBias
            )
        }

        fun toTrimmedArray(): FloatArray {
            val total = totalFloats
            if (total == 0) return EMPTY_FLOATS
            val out = FloatArray(total)
            var dst = 0
            val lastIdx = chunks.lastIndex
            for (i in 0..lastIdx) {
                val len = if (i == lastIdx) activeOffset else chunkCap
                if (len > 0) {
                    System.arraycopy(chunks[i], 0, out, dst, len)
                    dst += len
                }
                chunks[i] = EMPTY_FLOATS
            }
            chunks.clear()
            activeChunk = EMPTY_FLOATS
            activeOffset = 0
            totalFloats = 0
            return out
        }
    }

    internal data class EdgeSample(
        val x: Float,
        val y: Float,
        val z: Float,
        val outX: Float,
        val outZ: Float,
        val distM: Float,
        val maxOutRadiusM: Float = 999f,
        val islandWidthM: Float = 0f
    )

    internal fun terminalVergeLimit(
        x: Float,
        z: Float,
        outX: Float,
        outZ: Float,
        minFloorM: Float = 0.24f
    ): Float {
        val width = 8f
        val wallExteriorMarginM = 0.56f // Compound wall half-thickness (0.25m) + pillar overhang (0.20m) + 0.11m clear gap
        val cornerClearR = wallExteriorMarginM + 0.08f
        var limit = 999f
        for (terminal in BusTerminalRegistry.allTerminals()) {
            if (x < terminal.plotMinX - width || x > terminal.plotMaxX + width ||
                z < terminal.plotMinZ - width || z > terminal.plotMaxZ + width
            ) continue
            val polygon = terminal.plotPolygon
            for (index in polygon.indices) {
                val a = polygon[index]
                val b = polygon[(index + 1) % polygon.size]
                // Corner-pillar spherical clearance so angled rays grazing wall corners never spike past them
                val vx = a.x - x
                val vz = a.z - z
                val cornerProj = vx * outX + vz * outZ
                if (cornerProj >= -cornerClearR) {
                    val perpSq = (vx * vx + vz * vz) - cornerProj * cornerProj
                    if (perpSq <= cornerClearR * cornerClearR) {
                        val hitCorner = (cornerProj - kotlin.math.sqrt(max(0f, cornerClearR * cornerClearR - perpSq)))
                            .coerceAtLeast(minFloorM)
                        limit = min(limit, hitCorner)
                    }
                }
                val dx = b.x - a.x
                val dz = b.z - a.z
                val edgeLen = hypot(dx, dz).coerceAtLeast(1e-4f)
                val cross = outX * dz - outZ * dx
                if (abs(cross) < 0.05f * edgeLen) continue
                val alongEdge = (vx * outZ - vz * outX) / cross
                val distance = (vx * dz - vz * dx) / cross
                val extT = wallExteriorMarginM / edgeLen
                if (alongEdge in -extT..(1f + extT) && distance >= 0f) {
                    val probeDist = distance + 0.25f
                    if (terminal.containsPlotPoint(x + outX * probeDist, z + outZ * probeDist, marginM = wallExteriorMarginM)) {
                        // Stop cleanly at the exterior face of the compound wall & corner pillars with zero overlap
                        limit = min(limit, (distance - wallExteriorMarginM).coerceAtLeast(minFloorM))
                    }
                }
            }
        }
        return limit.coerceAtMost(999f)
    }

    // Colors (sRGB-consistent base tints consumed by ROAD_PBR_FS)
    private const val ASPHALT_R = com.bharatbussim.game.model.RoadBoardStripConfig.ASPHALT_BLACK_R
    private const val ASPHALT_G = com.bharatbussim.game.model.RoadBoardStripConfig.ASPHALT_BLACK_G
    private const val ASPHALT_B = com.bharatbussim.game.model.RoadBoardStripConfig.ASPHALT_BLACK_B

    private const val PAINT_WHITE_R = 0.96f
    private const val PAINT_WHITE_G = 0.96f
    private const val PAINT_WHITE_B = 0.95f

    private const val PAINT_YELLOW_R = 0.95f
    private const val PAINT_YELLOW_G = 0.74f
    private const val PAINT_YELLOW_B = 0.14f

    private const val KERB_BLACK_R = 0.13f
    private const val KERB_BLACK_G = 0.135f
    private const val KERB_BLACK_B = 0.145f

    private const val KERB_YELLOW_R = 0.92f
    private const val KERB_YELLOW_G = 0.72f
    private const val KERB_YELLOW_B = 0.13f

    private const val KERB_GRANITE_R = 0.56f
    private const val KERB_GRANITE_G = 0.55f
    private const val KERB_GRANITE_B = 0.52f

    private const val FOOTPATH_R = 0.62f
    private const val FOOTPATH_G = 0.60f
    private const val FOOTPATH_B = 0.56f

    private const val DRAIN_SLAB_R = 0.48f
    private const val DRAIN_SLAB_G = 0.47f
    private const val DRAIN_SLAB_B = 0.45f

    private const val LATERITE_R = 0.50f
    private const val LATERITE_G = 0.26f
    private const val LATERITE_B = 0.15f

    private const val MEDIAN_TOP_R = 0.46f
    private const val MEDIAN_TOP_G = 0.45f
    private const val MEDIAN_TOP_B = 0.42f

    private const val PQC_R = 0.68f
    private const val PQC_G = 0.67f
    private const val PQC_B = 0.63f

    fun build(
        roads: List<ThrissurOsmRoad>,
        bellmouths: List<RoadJunctionBellmouth> = ThrissurRoadRepository.getJunctionBellmouths(),
        mergeGores: List<RoadMergeGore> = ThrissurRoadRepository.getMergeGores(),
        endCaps: List<RoadEndCap> = ThrissurRoadRepository.getRoadEndCaps(),
        legacyPlaza8FloatVerts: FloatArray = FloatArray(0)
    ): BuiltRoadNetwork {
        val chunked = buildChunked(roads, bellmouths, mergeGores, endCaps, legacyPlaza8FloatVerts)
        val flat = flattenChunks(chunked.vertexChunks, chunked.totalFloats)
        return BuiltRoadNetwork(
            vertexFloats = flat,
            vertexCount = chunked.vertexCount,
            corridorBarriers = chunked.corridorBarriers,
            bellmouthCount = chunked.bellmouthCount,
            mergeGoreCount = chunked.mergeGoreCount,
            endCapCount = chunked.endCapCount
        )
    }

    fun buildChunked(
        roads: List<ThrissurOsmRoad>,
        bellmouths: List<RoadJunctionBellmouth> = ThrissurRoadRepository.getJunctionBellmouths(),
        mergeGores: List<RoadMergeGore> = ThrissurRoadRepository.getMergeGores(),
        endCaps: List<RoadEndCap> = ThrissurRoadRepository.getRoadEndCaps(),
        legacyPlaza8FloatVerts: FloatArray = FloatArray(0)
    ): BuiltRoadNetworkChunked {
        if (roads.isEmpty()) {
            return BuiltRoadNetworkChunked(emptyList(), 0, 0, emptyList(), 0, 0, 0)
        }

        val buf = DynamicFloatBuffer(2_400_000)
        val barriers = ArrayList<RoadsideBarrierInput>(4096)
        val roadById = roads.associateBy { it.id }
        val terminalByGateRoad = buildMap {
            for (terminal in BusTerminalRegistry.allTerminals()) {
                put(terminal.entryRoadId, terminal)
                put(terminal.exitRoadId, terminal)
            }
        }
        val medianPlans = KeralaMedianAndServiceBuilder.ensurePlans(roads)

        // Precompute exact branch trim bounds from bellmouths so branch carriageways stop cleanly
        // at bThroatIdx (0.000m overlap over trunk asphalt => zero z-fighting!)
        val startTrimIdx = HashMap<String, Int>(roads.size)
        val endTrimIdx = HashMap<String, Int>(roads.size)
        for (r in roads) {
            startTrimIdx[r.id] = 0
            endTrimIdx[r.id] = (r.frames.size - 1).coerceAtLeast(0)
        }
        for (bm in bellmouths) {
            if (bm.bThroatIdx < 0) continue
            if (bm.isBranchStart) {
                val prev = startTrimIdx[bm.branchRoadId] ?: 0
                startTrimIdx[bm.branchRoadId] = max(prev, bm.bThroatIdx)
            } else {
                val prev = endTrimIdx[bm.branchRoadId] ?: 0
                endTrimIdx[bm.branchRoadId] = min(prev, bm.bThroatIdx)
            }
        }

        // Fuel station placements for flush apron kerb cutouts (bus drives smoothly onto fuel forecourts)
        val fuelPlacements = ThrissurFuelStationSystem.ensurePlacements(roads)

        // 0. Preserved landmark ground plazas (railway ballast, Shoranur station yard, riverbeds, Paliyekkara PQC overlay)
        appendConvertedLegacyPlazas(buf, legacyPlaza8FloatVerts)

        // Precompute zebra crossing + stop-line longitudinal exclusion spans per road so yellow centerlines
        // and dashed lane dividers NEVER cut across white pedestrian zebra stripes!
        val zebraSpansByRoad = HashMap<String, MutableList<Pair<Float, Float>>>(bellmouths.size)
        for (bm in bellmouths) {
            val branch = roadById[bm.branchRoadId] ?: continue
            val frames = branch.frames
            if (BusTerminalRegistry.isTerminalAccessRoad(branch.id)) {
                if (BusTerminalRegistry.isTerminalExitRoad(branch.id) && !bm.isBranchStart && frames.isNotEmpty()) {
                    val zf = frames[bm.bThroatIdx.coerceIn(0, frames.lastIndex)]
                    zebraSpansByRoad.getOrPut(branch.id) { ArrayList() }
                        .add((zf.cumulativeDist - 3.6f) to (zf.cumulativeDist + 3.6f))
                }
                continue
            }
            if (frames.size < 8 || bm.bThroatIdx < 0) continue
            val dir = if (bm.isBranchStart) +1 else -1
            val zebraFrameIdx = stepFramesByDist(frames, bm.bThroatIdx, dir, 4.5f)
            val zf = frames[zebraFrameIdx]
            if (zf.halfWidthM >= 4.4f && zf.pos.y < 0.40f) {
                val lo = zf.cumulativeDist - if (bm.isBranchStart) 2.2f else 3.6f
                val hi = zf.cumulativeDist + if (bm.isBranchStart) 3.6f else 2.2f
                zebraSpansByRoad.getOrPut(branch.id) { ArrayList() }.add(lo to hi)
            }
        }

        // 1. Continuous Watertight Road Carriageways, Mixed Medians, Service Roads, 3D Kerbs, Drains, Footpaths, Laterite Shoulders & Markings
        val crossingFrames = junctionCrossingFrames(roadById, bellmouths)
        val straightEdges = HashMap<Pair<String, Float>, List<EdgeSample>>(roads.size * 2)
        val platformSegments = ArrayList<PlatformRibbonSegment>(roads.size * 4 + bellmouths.size * 2)
        val westTrunkDistance = roadById["ROAD_NH544_MANNUTHY_TO_KUTHIRAN"]?.frames?.lastOrNull()?.cumulativeDist ?: 0f
        val tubeDistance = roadById["ROAD_NH544_KUTHIRAN_LEFT_TUBE"]?.frames?.lastOrNull()?.cumulativeDist ?: 0f
        for (road in roads) {
            val frames = road.frames
            if (frames.size < 2) continue
            val iStart = (startTrimIdx[road.id] ?: 0).coerceIn(0, frames.size - 2)
            val iEnd = (endTrimIdx[road.id] ?: (frames.size - 1)).coerceIn(iStart + 1, frames.size - 1)
            val plan = medianPlans[road.id]

            val stripeOffset = when {
                isKuthiranTube(road.id) -> westTrunkDistance
                road.id == "ROAD_NH544_KUTHIRAN_EAST_PALAKKAD" -> westTrunkDistance + tubeDistance
                else -> 0f
            }
            emitRoadCarriagewayAndMarkings(buf, road, iStart, iEnd, plan, stripeOffset, zebraSpansByRoad[road.id].orEmpty())
            val terminal = terminalByGateRoad[road.id]
            if (terminal != null && frames.size >= 3) {
                val entering = terminal.entryRoadId == road.id
                val threshold = if (entering) frames[frames.lastIndex - 1] else frames[1]
                val inward = threshold.tangent * if (entering) 1f else -1f
                emitTerminalApronTransition(buf, terminal, threshold, inward)
                val approach = if (entering) frames[frames.lastIndex - 2] else frames[2]
                emitTerminalFootpathCrossing(buf, approach, threshold)
            }
            val stations = fuelPlacements.filter { it.roadId == road.id }
            for (station in stations) emitFuelStationDriveways(buf, road, plan, station)
            if (road.id == "ROAD_PALAKKAD_SHORANUR_OTTAPALAM") {
                com.bharatbussim.game.scenery.GhatRelief.emitPalakkad(buf)
            }
            if (road.id == "ROAD_GHAT_NH85") {
                // The last town street uses the same pavement as the terminal gates.
                val townStart = frames.indexOfFirst { it.cumulativeDist >= frames.last().cumulativeDist - 180f }
                    .coerceIn(iStart, iEnd - 1)
                com.bharatbussim.game.scenery.GhatRelief.emit(buf, road, barriers, townStart)
                emitRoadContinuousEdgesAndBarriers(barriers, road, townStart, iEnd, stations, plan,
                    roads, bellmouths, crossingFrames[road.id].orEmpty(), straightEdges, platformSegments)
            } else {
                emitRoadContinuousEdgesAndBarriers(barriers, road, iStart, iEnd, stations, plan, roads, bellmouths, crossingFrames[road.id].orEmpty(), straightEdges, platformSegments)
            }
            if (plan != null) {
                KeralaMedianAndServiceBuilder.emitDividedMediansAndOpenings(
                    emitQuad = { x0, y0, z0, u0, v0, x1, y1, z1, u1, v1, x2, y2, z2, u2, v2, x3, y3, z3, u3, v3, nx, ny, nz, r, g, b, matBias, autoNorm ->
                        if (autoNorm) {
                            buf.emitAutoNormalQuad(x0, y0, z0, u0, v0, x1, y1, z1, u1, v1, x2, y2, z2, u2, v2, x3, y3, z3, u3, v3, r, g, b, matBias)
                        } else {
                            buf.emitQuad(x0, y0, z0, u0, v0, x1, y1, z1, u1, v1, x2, y2, z2, u2, v2, x3, y3, z3, u3, v3, nx, ny, nz, r, g, b, matBias)
                        }
                    },
                    emitTri = { x0, y0, z0, u0, v0, x1, y1, z1, u1, v1, x2, y2, z2, u2, v2, nx, ny, nz, r, g, b, matBias ->
                        buf.emitTri(x0, y0, z0, u0, v0, x1, y1, z1, u1, v1, x2, y2, z2, u2, v2, nx, ny, nz, r, g, b, matBias)
                    },
                    barriers = barriers,
                    road = road,
                    plan = plan,
                    iStart = iStart,
                    iEnd = iEnd,
                    crownHeightAt = { idx -> crownHeightAt(road, idx, iStart, iEnd) },
                    isInTollFlare = { z -> isInsideTollPlazaFlare(road.id, z) }
                )
                KeralaMedianAndServiceBuilder.emitServiceRoadsAndSeparators(
                    emitQuad = { x0, y0, z0, u0, v0, x1, y1, z1, u1, v1, x2, y2, z2, u2, v2, x3, y3, z3, u3, v3, nx, ny, nz, r, g, b, matBias, autoNorm ->
                        if (autoNorm) {
                            buf.emitAutoNormalQuad(x0, y0, z0, u0, v0, x1, y1, z1, u1, v1, x2, y2, z2, u2, v2, x3, y3, z3, u3, v3, r, g, b, matBias)
                        } else {
                            buf.emitQuad(x0, y0, z0, u0, v0, x1, y1, z1, u1, v1, x2, y2, z2, u2, v2, x3, y3, z3, u3, v3, nx, ny, nz, r, g, b, matBias)
                        }
                    },
                    emitTri = { x0, y0, z0, u0, v0, x1, y1, z1, u1, v1, x2, y2, z2, u2, v2, nx, ny, nz, r, g, b, matBias ->
                        buf.emitTri(x0, y0, z0, u0, v0, x1, y1, z1, u1, v1, x2, y2, z2, u2, v2, nx, ny, nz, r, g, b, matBias)
                    },
                    barriers = barriers,
                    road = road,
                    plan = plan,
                    iStart = iStart,
                    iEnd = iEnd,
                    fuelPlacements = fuelPlacements,
                    platformSegments = platformSegments,
                    sideEdgeLookup = { side -> straightEdges[road.id to side].orEmpty() },
                    scaleAt = { x, y, z -> bridgeFadeScale(road.id, x, y, z) }
                )
            }
        }

        // 2. Watertight Shared-Vertex Junction Bellmouths (Asphalt + Curved Markings + Continuous Kerbs/Drains/Footpaths/Shoulders + Barriers)
        for (bm in bellmouths) {
            val branchRoad = roadById[bm.branchRoadId] ?: continue
            val trunkRoad = roadById[bm.trunkRoadId]
            val trunkRoadAfter = roadById[bm.trunkRoadIdAfter] ?: trunkRoad
            emitWatertightBellmouth(buf, barriers, bm, trunkRoad, trunkRoadAfter, branchRoad, roads, bellmouths, straightEdges, platformSegments)
        }

        // 4. Sealed Road End Caps (Turnaround Apron + Continuous Kerb Wrap + Chevron Barricade + Containment Barrier)
        for (cap in endCaps) {
            emitSealedRoadEndCap(buf, barriers, cap, roads, bellmouths, platformSegments)
        }

        // 4b. Stitch ALL road, bellmouth, and end-cap platform ribbons into unified chains & closed island loops
        stitchAndEmitUnifiedPlatforms(buf, platformSegments, roads)

        // 5. Swaraj Round 8 Pedestrian Zebra Crossings & Major Junction Crosswalks + Directional Lane Arrows + Speed Breakers
        emitJunctionZebraCrossingsAndArrows(buf, roadById, bellmouths)
        emitApproachSpeedBreakers(buf, roads, bellmouths)

        val (chunks, totalFloats) = finalizeAndWeldMeshToChunks(buf)
        return BuiltRoadNetworkChunked(
            vertexChunks = chunks,
            totalFloats = totalFloats,
            vertexCount = totalFloats / FLOATS_PER_VERTEX,
            corridorBarriers = barriers,
            bellmouthCount = bellmouths.size,
            mergeGoreCount = mergeGores.size,
            endCapCount = endCaps.size
        )
    }

    private fun flattenChunks(chunks: List<FloatArray>, totalFloats: Int): FloatArray {
        if (totalFloats <= 0 || chunks.isEmpty()) return EMPTY_FLOATS
        if (chunks.size == 1 && chunks[0].size == totalFloats) return chunks[0]
        val out = FloatArray(totalFloats)
        var dst = 0
        for (i in 0 until chunks.size) {
            val c = chunks[i]
            val n = min(c.size, totalFloats - dst)
            if (n > 0) {
                System.arraycopy(c, 0, out, dst, n)
                dst += n
            }
        }
        return out
    }

    private fun finalizeAndWeldMeshToChunks(buf: DynamicFloatBuffer): Pair<List<FloatArray>, Int> {
        val rawTotal = buf.totalFloats
        val triStride = TRI_FLOATS
        if (rawTotal < triStride) {
            buf.chunks.clear()
            buf.activeChunk = EMPTY_FLOATS
            buf.activeOffset = 0
            buf.totalFloats = 0
            return Pair(emptyList(), 0)
        }

        val chunkCap = buf.chunkCap
        val chunkCount = buf.chunks.size
        val lastChunkFilled = buf.activeOffset

        var wChunkIdx = 0
        var wOff = 0
        var outSize = 0

        run {
            val seen = PrimitiveLongHashSet(rawTotal / triStride)
            val swapVert = FloatArray(FLOATS_PER_VERTEX)
            var wChunk = buf.chunks[0]

            fun quantizeMm(v: Float): Int = kotlin.math.round(v.toDouble() * 1000.0).toInt()
            fun hashVert(qx: Int, qy: Int, qz: Int): Long =
                (qx.toLong() * 73856093L) xor (qy.toLong() * 19349663L) xor (qz.toLong() * 83492791L)

            for (rChunkIdx in 0 until chunkCount) {
                val rChunk = buf.chunks[rChunkIdx]
                val rLimit = if (rChunkIdx == chunkCount - 1) lastChunkFilled else chunkCap
                var t = 0
                while (t + triStride <= rLimit) {
                    val qx0 = quantizeMm(rChunk[t]); val qy0 = quantizeMm(rChunk[t + 1]); val qz0 = quantizeMm(rChunk[t + 2])
                    val qx1 = quantizeMm(rChunk[t + 12]); val qy1 = quantizeMm(rChunk[t + 13]); val qz1 = quantizeMm(rChunk[t + 14])
                    val qx2 = quantizeMm(rChunk[t + 24]); val qy2 = quantizeMm(rChunk[t + 25]); val qz2 = quantizeMm(rChunk[t + 26])

                    val x0 = (qx0 / 1000.0).toFloat(); val y0 = (qy0 / 1000.0).toFloat(); val z0 = (qz0 / 1000.0).toFloat()
                    val x1 = (qx1 / 1000.0).toFloat(); val y1 = (qy1 / 1000.0).toFloat(); val z1 = (qz1 / 1000.0).toFloat()
                    val x2 = (qx2 / 1000.0).toFloat(); val y2 = (qy2 / 1000.0).toFloat(); val z2 = (qz2 / 1000.0).toFloat()

                    val e1x = x1 - x0; val e1y = y1 - y0; val e1z = z1 - z0
                    val e2x = x2 - x0; val e2y = y2 - y0; val e2z = z2 - z0
                    val cx = e1y * e2z - e1z * e2y
                    val cy = e1z * e2x - e1x * e2z
                    val cz = e1x * e2y - e1y * e2x
                    if (cx * cx + cy * cy + cz * cz < 1e-10f) { t += triStride; continue }

                    val matId = kotlin.math.floor((rChunk[t + 11] + 0.5f) / 16f).toInt()
                    var h0 = hashVert(qx0, qy0, qz0)
                    var h1 = hashVert(qx1, qy1, qz1)
                    var h2 = hashVert(qx2, qy2, qz2)
                    if (h0 > h1) { val tmp = h0; h0 = h1; h1 = tmp }
                    if (h1 > h2) { val tmp = h1; h1 = h2; h2 = tmp }
                    if (h0 > h1) { val tmp = h0; h0 = h1; h1 = tmp }
                    if (!seen.add(((h0 * 31L + h1) * 31L + h2) xor (matId.toLong() shl 56))) {
                        t += triStride; continue
                    }

                    val avgNx = rChunk[t + 3] + rChunk[t + 15] + rChunk[t + 27]
                    val avgNy = rChunk[t + 4] + rChunk[t + 16] + rChunk[t + 28]
                    val avgNz = rChunk[t + 5] + rChunk[t + 17] + rChunk[t + 29]
                    val flip = (cx * avgNx + cy * avgNy + cz * avgNz) < 0f
                    val fLen = sqrt(cx * cx + cy * cy + cz * cz)
                    val sign = if (flip) -1f else 1f
                    val fx = (cx / fLen) * sign
                    val fy = (cy / fLen) * sign
                    val fz = (cz / fLen) * sign

                    if (wOff + triStride > chunkCap) {
                        wChunkIdx++
                        wOff = 0
                        wChunk = buf.chunks[wChunkIdx]
                    }

                    if (wChunk === rChunk && wOff == t) {
                        if (flip) {
                            System.arraycopy(rChunk, t + 12, swapVert, 0, FLOATS_PER_VERTEX)
                            System.arraycopy(rChunk, t + 24, wChunk, wOff + 12, FLOATS_PER_VERTEX)
                            System.arraycopy(swapVert, 0, wChunk, wOff + 24, FLOATS_PER_VERTEX)
                        }
                        wChunk[wOff] = x0; wChunk[wOff + 1] = y0; wChunk[wOff + 2] = z0
                        wChunk[wOff + 12] = if (flip) x2 else x1
                        wChunk[wOff + 13] = if (flip) y2 else y1
                        wChunk[wOff + 14] = if (flip) z2 else z1
                        wChunk[wOff + 24] = if (flip) x1 else x2
                        wChunk[wOff + 25] = if (flip) y1 else y2
                        wChunk[wOff + 26] = if (flip) z1 else z2
                    } else {
                        System.arraycopy(rChunk, t, wChunk, wOff, FLOATS_PER_VERTEX)
                        wChunk[wOff] = x0; wChunk[wOff + 1] = y0; wChunk[wOff + 2] = z0
                        val offA = if (flip) t + 24 else t + 12
                        val offB = if (flip) t + 12 else t + 24
                        System.arraycopy(rChunk, offA, wChunk, wOff + 12, FLOATS_PER_VERTEX)
                        wChunk[wOff + 12] = if (flip) x2 else x1
                        wChunk[wOff + 13] = if (flip) y2 else y1
                        wChunk[wOff + 14] = if (flip) z2 else z1
                        System.arraycopy(rChunk, offB, wChunk, wOff + 24, FLOATS_PER_VERTEX)
                        wChunk[wOff + 24] = if (flip) x1 else x2
                        wChunk[wOff + 25] = if (flip) y1 else y2
                        wChunk[wOff + 26] = if (flip) z1 else z2
                    }

                    // Guarantee every vertex normal agrees with the oriented geometric face normal
                    for (k in 0..2) {
                        val vo = wOff + k * FLOATS_PER_VERTEX
                        val dot = wChunk[vo + 3] * fx + wChunk[vo + 4] * fy + wChunk[vo + 5] * fz
                        if (dot <= 0.01f) {
                            wChunk[vo + 3] = fx
                            wChunk[vo + 4] = fy
                            wChunk[vo + 5] = fz
                        }
                    }
                    wOff += triStride
                    outSize += triStride
                    t += triStride
                }
            }
        }

        // Release unused trailing chunks and return 1 MB chunks directly (ZERO monolithic FloatArray copy!)
        val usedChunkCount = if (outSize == 0) 0 else wChunkIdx + 1
        val resultChunks = ArrayList<FloatArray>(usedChunkCount)
        for (ci in 0 until usedChunkCount) {
            val chunk = buf.chunks[ci]
            if (ci == usedChunkCount - 1 && wOff < chunk.size) {
                if (wOff > 0) resultChunks.add(chunk.copyOf(wOff))
            } else {
                resultChunks.add(chunk)
            }
        }
        buf.chunks.clear()
        buf.activeChunk = EMPTY_FLOATS
        buf.activeOffset = 0
        buf.totalFloats = 0
        return Pair(resultChunks, outSize)
    }

    internal fun isUrbanTownRoad(roadId: String, roadType: String, x: Float, z: Float): Boolean {
        if (roadId == "ROAD_SWARAJ_ROUND" ||
            roadId == "ROAD_SAKTHAN_TO_SWARAJ" ||
            roadId == "ROAD_SAKTHAN_STAND_ENTRY" ||
            roadId == "ROAD_SWARAJ_TO_VADAKKE" ||
            roadId == "ROAD_VADAKKE_STAND_EXIT" ||
            roadId == "ROAD_RAILWAY_STATION_ACCESS" ||
            roadId == "ROAD_RAILWAY_STATION_EXIT" ||
            roadId == "ROAD_STATION_ROAD" ||
            roadId == "ROAD_PUTHANPALLI_LINK" ||
            roadId == "ROAD_SWARAJ_TO_WEST_FORT" ||
            roadId == "ROAD_SHORANUR_STATION_ENTRY" ||
            roadId == "ROAD_SHORANUR_STATION_EXIT" ||
            roadId == "ROAD_SHORANUR_TERMINAL_ENTRY" ||
            roadId == "ROAD_SHORANUR_TERMINAL_EXIT" ||
            roadId == "ROAD_TRIPRAYAR_TERMINAL_ENTRY" ||
            roadId == "ROAD_TRIPRAYAR_TERMINAL_EXIT" ||
            roadId == "ROAD_CHAVAKKAD_TERMINAL_ENTRY" ||
            roadId == "ROAD_CHAVAKKAD_TERMINAL_EXIT" ||
            roadId == "ROAD_CHALAKUDY_TERMINAL_ENTRY" ||
            roadId == "ROAD_CHALAKUDY_TERMINAL_EXIT" ||
            roadId == "ROAD_GURUVAYUR_TERMINAL_ENTRY" ||
            roadId == "ROAD_GURUVAYUR_TERMINAL_EXIT"
        ) return true
        if (roadType == "city_arterial" || roadType == "urban_roundabout") return true
        // Urban town zones around Thrissur core, Mannuthy, Ollur, Wadakkanchery, Shoranur, Guruvayur, Triprayar, Chalakudy, Kunnamkulam, etc.
        if (hypot(x, z) < 520f) return true
        if (hypot(x - 1050f, z - 198f) < 160f) return true // Mannuthy town
        if (hypot(x - 100f, z - 3230f) < 220f) return true // Shoranur town
        if (hypot(x - (-2666f), z - 1196f) < 180f) return true // Guruvayur town
        val townMatch = com.bharatbussim.game.scenery.KeralaTownProfiles.matchTown(x, z)
        if (townMatch != null &&
            townMatch.zone == com.bharatbussim.game.scenery.RoadsideZoneKind.TOWN_CORE &&
            townMatch.profile.id != com.bharatbussim.game.scenery.KeralaTownId.KUTHIRAN &&
            townMatch.profile.id != com.bharatbussim.game.scenery.KeralaTownId.PALIYEKKARA
        ) {
            return true
        }
        return false
    }

    private fun isHighwayBlackYellowKerb(roadType: String, roadId: String): Boolean {
        return roadType == "national_highway" ||
            roadType == "state_highway" ||
            roadId == "ROAD_SWARAJ_ROUND" ||
            roadId == "ROAD_SAKTHAN_TO_SWARAJ" ||
            roadId == "ROAD_SWARAJ_TO_MANNUTHY"
    }

    private fun isKuthiranTube(roadId: String): Boolean =
        roadId == "ROAD_NH544_KUTHIRAN_LEFT_TUBE" || roadId == "ROAD_NH544_KUTHIRAN_RIGHT_TUBE"

    private fun isKuthiranTrunk(roadId: String): Boolean =
        roadId == "ROAD_NH544_MANNUTHY_TO_KUTHIRAN" || roadId == "ROAD_NH544_KUTHIRAN_EAST_PALAKKAD"

    private fun isInsideElevatedBridgeOrTunnel(roadId: String, x: Float, y: Float, z: Float): Boolean {
        if (y > 0.42f) return true // Elevated bridges, ROBs & approach ramps
        if (isKuthiranTube(roadId) &&
            x in 2154f..3122f
        ) return true
        return false
    }

    internal fun isInsideTollPlazaFlare(roadId: String, z: Float): Boolean {
        if ((roadId == "ROAD_NH544_MANNUTHY_TO_PALIYEKKARA" || roadId == "ROAD_NH544_PALIYEKKARA_TO_CHALAKUDY") &&
            z in Zone3Nh544SouthRenderer.TOLL_FLARE_SOUTH_END_Z..Zone3Nh544SouthRenderer.TOLL_FLARE_NORTH_START_Z
        ) return true
        if (roadId == "ROAD_NH66_CHAVAKKAD_TO_TRIPRAYAR" &&
            z in Zone5Nh66CoastalRenderer.NATTIKA_FLARE_SOUTH_END_Z..Zone5Nh66CoastalRenderer.NATTIKA_FLARE_NORTH_START_Z
        ) return true
        return false
    }

    internal fun isRigidConcreteSegment(roadId: String, z: Float): Boolean = when (roadId) {
        "ROAD_NH66_CHAVAKKAD_TO_TRIPRAYAR" -> z in -1918f..-1782f
        "ROAD_NH544_MANNUTHY_TO_PALIYEKKARA", "ROAD_NH544_PALIYEKKARA_TO_CHALAKUDY" ->
            z in Zone3Nh544SouthRenderer.TOLL_CONCRETE_SOUTH_Z..Zone3Nh544SouthRenderer.TOLL_CONCRETE_NORTH_Z
        else -> false
    }

    internal fun carriagewayEdgeMag(road: ThrissurOsmRoad, frame: RoadFrame, sideSign: Float): Float {
        val inTollOrRigid = isInsideTollPlazaFlare(road.id, frame.pos.z) || isRigidConcreteSegment(road.id, frame.pos.z)
        return com.bharatbussim.game.model.RoadBoardStripConfig.curbInnerOffsetM(road, frame, sideSign, inToll = inTollOrRigid)
    }

    internal fun signboardIslandWidthAt(road: ThrissurOsmRoad, frame: RoadFrame, sideSign: Float): Float {
        val inTollOrRigid = isInsideTollPlazaFlare(road.id, frame.pos.z) || isRigidConcreteSegment(road.id, frame.pos.z)
        return com.bharatbussim.game.model.RoadBoardStripConfig.islandWidthM(road, frame, sideSign, inToll = inTollOrRigid)
    }

    private fun carriagewayEdgePt(owner: ThrissurOsmRoad?, frame: RoadFrame, sideSign: Float): Vec3 {
        val mag = if (owner != null) carriagewayEdgeMag(owner, frame, sideSign) else frame.halfWidthM
        return Vec3(
            frame.pos.x + frame.right.x * sideSign * mag,
            frame.pos.y,
            frame.pos.z + frame.right.z * sideSign * mag
        )
    }

    private fun emitFuelStationDriveways(
        buf: DynamicFloatBuffer,
        road: ThrissurOsmRoad,
        plan: KeralaMedianAndServiceBuilder.DividedMedianPlan?,
        station: ThrissurFuelStationSystem.FuelStationPlacement
    ) {
        val mat = packMatBias(MAT_ASPHALT, 0f)
        val frames = road.frames
        val side = station.roadSide
        val centers = floatArrayOf(-ThrissurFuelStationSystem.DRIVEWAY_CENTER_X, ThrissurFuelStationSystem.DRIVEWAY_CENTER_X)
        val frontZ = ThrissurFuelStationSystem.STATION_FRONT_Z
        val frontY = station.baseY + 0.025f
        fun edge(frame: RoadFrame): Vec3 {
            val service = plan?.serviceOffsetAt(frame.cumulativeDist, side, includePlatform = false) ?: 0f
            return if (service > 0f) {
                val strip = com.bharatbussim.game.model.RoadBoardStripConfig.extraStripBeyondHalfWidth(road, frame, side)
                val point = frame.pos + frame.right * (side * (frame.halfWidthM + strip + service))
                point + Vec3(0f, -0.002f, 0f)
            } else {
                carriagewayEdgePt(road, frame, side)
            }
        }

        for (i in 0 until frames.lastIndex) {
            val a = edge(frames[i])
            val b = edge(frames[i + 1])
            for (center in centers) {
                val (from, to) = station.drivewayRange(a, b, center) ?: continue
                val road0 = a + (b - a) * from
                val road1 = a + (b - a) * to
                if (max(station.localZ(road0.x, road0.z), station.localZ(road1.x, road1.z)) >= frontZ) continue
                fun sample(point: Vec3, t: Float): Vec3 {
                    val lx = station.localX(point.x, point.z)
                    val lz = station.localZ(point.x, point.z)
                    val ease = t * t * (3f - 2f * t)
                    val fraction = (lx - center) / ThrissurFuelStationSystem.DRIVEWAY_ROAD_HALF_WIDTH
                    val shift = ThrissurFuelStationSystem.DRIVEWAY_GATE_HALF_WIDTH -
                        ThrissurFuelStationSystem.DRIVEWAY_ROAD_HALF_WIDTH
                    return station.world(lx + fraction * shift * ease, point.y + (frontY - point.y) * t,
                        lz + (frontZ - lz) * t)
                }
                var a0 = road0
                var b0 = road1
                repeat(6) { step ->
                    val t = (step + 1) / 6f
                    val a1 = sample(road0, t)
                    val b1 = sample(road1, t)
                    buf.emitAutoNormalQuad(
                        a0.x, a0.y, a0.z, 0f, a0.z,
                        b0.x, b0.y, b0.z, 0.32f, b0.z,
                        b1.x, b1.y, b1.z, 0.32f, b1.z,
                        a1.x, a1.y, a1.z, 0f, a1.z,
                        ASPHALT_R, ASPHALT_G, ASPHALT_B, mat
                    )
                    a0 = a1
                    b0 = b1
                }
            }
        }

        for (center in centers) {
            val dir = if (center < 0f) 1f else -1f
            val arrow = station.world(center, frontY + 0.012f, frontZ - 3.1f)
            emitDirectionalLaneArrow(buf, arrow, Vec3(-station.sinYaw * dir, 0f, station.cosYaw * dir),
                Vec3(station.cosYaw * dir, 0f, station.sinYaw * dir), packMatBias(MAT_PAINT, -0.014f))
        }
    }

    private fun emitTerminalApronTransition(
        buf: DynamicFloatBuffer,
        terminal: BusTerminalSpec,
        threshold: RoadFrame,
        inward: Vec3
    ) {
        val depth = BusTerminalRegistry.GATE_TRANSITION_DEPTH_M
        val shoulder = BusTerminalRegistry.GATE_TRANSITION_HALF_WIDTH_M - threshold.halfWidthM
        val mat = packMatBias(MAT_TERMINAL_THRESHOLD, -0.003f)
        fun edge(t: Float, side: Float): Vec3 {
            // The pillars and bollards sit at the throat. Fan out after clearing them.
            val flare = ((t * depth - 0.9f) / (depth - 0.9f)).coerceIn(0f, 1f)
            val width = threshold.halfWidthM + shoulder * flare * flare * (3f - 2f * flare)
            val mid = threshold.pos + inward * (t * depth) + Vec3(0f, min(t * 0.035f, 0.007f), 0f)
            val outward = threshold.right * side
            fun point(offset: Float) = mid + outward * offset
            val full = point(width)
            if (t == 0f || terminal.containsPlotPoint(full.x, full.z)) return full

            // A gate near a compound corner can only flare toward the open side of its plot.
            var inside = 0f
            var outside = width
            repeat(12) {
                val probe = (inside + outside) * 0.5f
                val p = point(probe)
                if (terminal.containsPlotPoint(p.x, p.z)) inside = probe else outside = probe
            }
            return point((inside - 0.03f).coerceAtLeast(0f))
        }
        for (i in 0 until 12) {
            val a = i / 12f
            val b = (i + 1) / 12f
            val l0 = edge(a, -1f)
            val r0 = edge(a, 1f)
            val l1 = edge(b, -1f)
            val r1 = edge(b, 1f)
            for (half in -1..1 step 2) {
                val outer0 = if (half < 0) l0 else r0
                val outer1 = if (half < 0) l1 else r1
                val middle0 = (l0 + r0) * 0.5f
                val middle1 = (l1 + r1) * 0.5f
                buf.emitQuad(
                    outer0.x, outer0.y, outer0.z, half.toFloat(), a,
                    middle0.x, middle0.y, middle0.z, 0f, a,
                    middle1.x, middle1.y, middle1.z, 0f, b,
                    outer1.x, outer1.y, outer1.z, half.toFloat(), b,
                    0f, 1f, 0f, ASPHALT_R, ASPHALT_G, ASPHALT_B, mat
                )
            }
        }
    }

    private fun emitTerminalFootpathCrossing(buf: DynamicFloatBuffer, approach: RoadFrame, gate: RoadFrame) {
        val length = (approach.pos - gate.pos).lengthXZ()
        if (length < 0.1f) return
        val t = (TERMINAL_FOOTPATH_CROSSING_M / length).coerceAtMost(1f)
        val nearLeft = edgePoint(gate, -1f)
        val nearRight = edgePoint(gate, 1f)
        val farLeft = nearLeft + (edgePoint(approach, -1f) - nearLeft) * t
        val farRight = nearRight + (edgePoint(approach, 1f) - nearRight) * t
        val lift = 0.004f
        // A flush, tiled crossing joins both lowered platforms at the entrance.
        buf.emitQuad(
            nearLeft.x, nearLeft.y + lift, nearLeft.z, 0f, 0f,
            nearRight.x, nearRight.y + lift, nearRight.z, gate.halfWidthM * 2f / RoadPlatformConfig.FOOTPATH_WIDTH_M, 0f,
            farRight.x, farRight.y + lift, farRight.z, gate.halfWidthM * 2f / RoadPlatformConfig.FOOTPATH_WIDTH_M, length * t,
            farLeft.x, farLeft.y + lift, farLeft.z, 0f, length * t,
            0f, 1f, 0f, RoadPlatformConfig.FOOTPATH_R, RoadPlatformConfig.FOOTPATH_G, RoadPlatformConfig.FOOTPATH_B,
            packMatBias(MAT_FOOTPATH, -0.004f)
        )
    }

    private fun isShoranurStationYardPortal(roadId: String, x: Float, z: Float): Boolean {
        if (roadId == "ROAD_SHORANUR_STATION_ENTRY" && x < 79f && z in 3190f..3206f) return true
        if (roadId == "ROAD_SHORANUR_STATION_EXIT" && x < 79f && z in 3264f..3280f) return true
        return false
    }

    /**
     * Computes exact crown height at frame `f` (zero at joints/throats/flares so all shared joints weld to 0.000m).
     */
    private fun crownHeightAt(road: ThrissurOsmRoad, idx: Int, iStart: Int, iEnd: Int): Float {
        if (isKuthiranTube(road.id)) return 0f
        if (road.closedLoop) return 0.015f
        val distFromStart = idx - iStart
        val distFromEnd = iEnd - idx
        val edgeFade = min(min(distFromStart, distFromEnd), 3) / 3.0f
        if (isInsideTollPlazaFlare(road.id, road.frames[idx].pos.z)) return 0f
        return 0.022f * edgeFade
    }

    /**
     * Emits the continuous 3-strip crowned asphalt carriageway, divided median (if applicable),
     * and non-z-fighting IRC road markings for `road.frames[iStart..iEnd]`.
     */
    private fun emitRoadCarriagewayAndMarkings(
        buf: DynamicFloatBuffer,
        road: ThrissurOsmRoad,
        iStart: Int,
        iEnd: Int,
        plan: KeralaMedianAndServiceBuilder.DividedMedianPlan?,
        stripeOffset: Float,
        zebraSpans: List<Pair<Float, Float>> = emptyList()
    ) {
        val frames = road.frames
        val asphaltMat = packMatBias(MAT_ASPHALT, 0f)
        val paintMat = packMatBias(MAT_PAINT, -0.014f)
        val pqcMat = packMatBias(MAT_PQC_CONCRETE, -0.004f)

        val layout = ThrissurLaneLayout(road)
        val isTypeA = road.roadClass == "A"
        val kuthiranTrunk = layout.tunnelApproach
        val kuthiranTube = isKuthiranTube(road.id)
        val normalRingPeriod = 3.2f + 4.2f
        val ringLength = frames.last().cumulativeDist
        val ringPatternScale = if (road.closedLoop) {
            ringLength / (normalRingPeriod * kotlin.math.round(ringLength / normalRingPeriod).coerceAtLeast(1f))
        } else 1f
        val gateAtStart = BusTerminalRegistry.isTerminalExitRoad(road.id)
        val gateAtEnd = BusTerminalRegistry.isTerminalEntryRoad(road.id)
        fun gateDistance(index: Int): Float = when {
            gateAtStart -> frames[index].cumulativeDist - BusTerminalRegistry.GATE_APRON_OVERLAP_M
            gateAtEnd -> frames.last().cumulativeDist - frames[index].cumulativeDist -
                BusTerminalRegistry.GATE_APRON_OVERLAP_M
            else -> Float.POSITIVE_INFINITY
        }

        for (i in iStart until iEnd) {
            // The strip inside the gate belongs to the terminal apron mesh.
            if (gateAtStart && i == 0 || gateAtEnd && i == frames.lastIndex - 1) continue
            val f0 = frames[i]
            val f1 = frames[i + 1]
            val hw0 = f0.halfWidthM
            val hw1 = f1.halfWidthM
            val y0 = f0.pos.y
            val y1 = f1.pos.y
            val g0 = gateDistance(i)
            val g1 = gateDistance(i + 1)
            val c0 = crownHeightAt(road, i, iStart, iEnd) * ((g0 - 3f) / 9f).coerceIn(0f, 1f)
            val c1 = crownHeightAt(road, i + 1, iStart, iEnd) * ((g1 - 3f) / 9f).coerceIn(0f, 1f)
            val v0 = f0.cumulativeDist
            val v1 = f1.cumulativeDist

            val lx0 = f0.pos.x - f0.right.x * hw0
            val lz0 = f0.pos.z - f0.right.z * hw0
            val rx0 = f0.pos.x + f0.right.x * hw0
            val rz0 = f0.pos.z + f0.right.z * hw0

            val lx1 = f1.pos.x - f1.right.x * hw1
            val lz1 = f1.pos.z - f1.right.z * hw1
            val rx1 = f1.pos.x + f1.right.x * hw1
            val rz1 = f1.pos.z + f1.right.z * hw1

            val pavementMidZ = (f0.pos.z + f1.pos.z) * 0.5f
            val concrete = isRigidConcreteSegment(road.id, pavementMidZ)
            val surfMat = if (concrete) pqcMat else asphaltMat
            val sr = if (concrete) PQC_R else ASPHALT_R
            val sg = if (concrete) PQC_G else ASPHALT_G
            val sb = if (concrete) PQC_B else ASPHALT_B
            val lineHalfW = 0.085f

            if (kuthiranTrunk) {
                val lat0 = floatArrayOf(-hw0, -(hw0 + f0.medianHalfWidthM) * 0.5f, 0f,
                    (hw0 + f0.medianHalfWidthM) * 0.5f, hw0)
                val lat1 = floatArrayOf(-hw1, -(hw1 + f1.medianHalfWidthM) * 0.5f, 0f,
                    (hw1 + f1.medianHalfWidthM) * 0.5f, hw1)
                val roadUv = floatArrayOf(-1f, 0f, 1f, 0f, 1f)
                for (k in 0..3) {
                    val a = lat0[k]; val b = lat0[k + 1]
                    val c = lat1[k + 1]; val d = lat1[k]
                    buf.emitAutoNormalQuad(
                        f0.pos.x + f0.right.x * a, y0 + c0 * (1f - abs(a) / hw0), f0.pos.z + f0.right.z * a, roadUv[k], v0,
                        f0.pos.x + f0.right.x * b, y0 + c0 * (1f - abs(b) / hw0), f0.pos.z + f0.right.z * b, roadUv[k+1], v0,
                        f1.pos.x + f1.right.x * c, y1 + c1 * (1f - abs(c) / hw1), f1.pos.z + f1.right.z * c, roadUv[k+1], v1,
                        f1.pos.x + f1.right.x * d, y1 + c1 * (1f - abs(d) / hw1), f1.pos.z + f1.right.z * d, roadUv[k], v1,
                        sr, sg, sb, surfMat
                    )
                }
            } else {
                val lMag0 = carriagewayEdgeMag(road, f0, -1f)
                val lMag1 = carriagewayEdgeMag(road, f1, -1f)
                val rMag0 = carriagewayEdgeMag(road, f0, 1f)
                val rMag1 = carriagewayEdgeMag(road, f1, 1f)
                val ly0 = y0 + c0 * (1f - (lMag0 / hw0).coerceIn(0f, 1f))
                val ly1 = y1 + c1 * (1f - (lMag1 / hw1).coerceIn(0f, 1f))
                val ry0 = y0 + c0 * (1f - (rMag0 / hw0).coerceIn(0f, 1f))
                val ry1 = y1 + c1 * (1f - (rMag1 / hw1).coerceIn(0f, 1f))

                buf.emitAutoNormalQuad(
                    f0.pos.x - f0.right.x * lMag0, ly0, f0.pos.z - f0.right.z * lMag0, -1f, v0,
                    f0.pos.x, y0 + c0, f0.pos.z, 0f, v0,
                    f1.pos.x, y1 + c1, f1.pos.z, 0f, v1,
                    f1.pos.x - f1.right.x * lMag1, ly1, f1.pos.z - f1.right.z * lMag1, -1f, v1,
                    sr, sg, sb, surfMat
                )
                buf.emitAutoNormalQuad(
                    f0.pos.x, y0 + c0, f0.pos.z, 0f, v0,
                    f0.pos.x + f0.right.x * rMag0, ry0, f0.pos.z + f0.right.z * rMag0, 1f, v0,
                    f1.pos.x + f1.right.x * rMag1, ry1, f1.pos.z + f1.right.z * rMag1, 1f, v1,
                    f1.pos.x, y1 + c1, f1.pos.z, 0f, v1,
                    sr, sg, sb, surfMat
                )
            }

            if (kuthiranTrunk || kuthiranTube) {
                for (side in floatArrayOf(-1f, 1f)) {
                    val a = edgePoint(f0, side)
                    val b = edgePoint(f1, side)
                    val outerA = f0.pos + f0.right * (side * (hw0 + 0.53f))
                    val outerB = f1.pos + f1.right * (side * (hw1 + 0.53f))
                    buf.emitAutoNormalQuad(
                        a.x, y0 - 0.006f, a.z, side, v0,
                        outerA.x, y0 - 0.30f, outerA.z, side, v0,
                        outerB.x, y1 - 0.30f, outerB.z, side, v1,
                        b.x, y1 - 0.006f, b.z, side, v1,
                        sr, sg, sb, surfMat
                    )
                }
            }

            val terminalThreshold = gateAtStart && i == 1 || gateAtEnd && i == frames.lastIndex - 2
            val midZ = (f0.pos.z + f1.pos.z) * 0.5f
            val inToll = isInsideTollPlazaFlare(road.id, midZ)

            // Road Markings (White Edge Lines, Yellow Centerlines, Dashed White Lane Dividers)
            val segLen = hypot(f1.pos.x - f0.pos.x, f1.pos.z - f0.pos.z)
            if (segLen < 0.05f) continue

            // 1. Continuous Solid White Edge Lines (joins seamlessly to junction fillet white curves & terminal crossings)
            fun lerpEdgeFrame(a: RoadFrame, b: RoadFrame, u: Float): RoadFrame {
                val tx = a.tangent.x + (b.tangent.x - a.tangent.x) * u
                val tz = a.tangent.z + (b.tangent.z - a.tangent.z) * u
                val tLen = hypot(tx, tz).coerceAtLeast(1e-4f)
                val nt = Vec3(tx / tLen, 0f, tz / tLen)
                val nr = Vec3(nt.z, 0f, -nt.x)
                return a.copy(
                    pos = Vec3(a.pos.x + (b.pos.x - a.pos.x) * u, a.pos.y + (b.pos.y - a.pos.y) * u, a.pos.z + (b.pos.z - a.pos.z) * u),
                    tangent = nt,
                    right = nr,
                    cumulativeDist = a.cumulativeDist + (b.cumulativeDist - a.cumulativeDist) * u,
                    halfWidthM = a.halfWidthM + (b.halfWidthM - a.halfWidthM) * u,
                    medianHalfWidthM = a.medianHalfWidthM + (b.medianHalfWidthM - a.medianHalfWidthM) * u
                )
            }
            val (edgeU0, edgeU1) = if (terminalThreshold) {
                val flatFraction = (TERMINAL_FOOTPATH_CROSSING_M / segLen).coerceIn(0f, 1f)
                if (gateAtStart) flatFraction to 1f else 0f to (1f - flatFraction)
            } else {
                0f to 1f
            }
            if (edgeU1 - edgeU0 > 0.02f) {
                val ef0 = if (edgeU0 > 0f) lerpEdgeFrame(f0, f1, edgeU0) else f0
                val ef1 = if (edgeU1 < 1f) lerpEdgeFrame(f0, f1, edgeU1) else f1
                val ey0 = y0 + (y1 - y0) * edgeU0
                val ey1 = y0 + (y1 - y0) * edgeU1
                val ec0 = c0 + (c1 - c0) * edgeU0
                val ec1 = c0 + (c1 - c0) * edgeU1
                for (side in -1..1 step 2) {
                    val cov0 = if (side < 0) f0.leftEdgeCovered else f0.rightEdgeCovered
                    val cov1 = if (side < 0) f1.leftEdgeCovered else f1.rightEdgeCovered
                    if (cov0 && cov1) continue
                    val edge0 = layout.edgeOffset(ef0, side, inToll)
                    val edge1 = layout.edgeOffset(ef1, side, inToll)
                    emitRoadStripe(
                        buf, ef0, ef1, ey0, ey1, ec0, ec1,
                        edge0 - lineHalfW, edge0 + lineHalfW, edge1 - lineHalfW, edge1 + lineHalfW,
                        PAINT_WHITE_R, PAINT_WHITE_G, PAINT_WHITE_B, paintMat
                    )
                }
            }
            // Outer shoulder reflective cat's-eye studs every ~22m on Type A NH
            if (isTypeA && !inToll && kotlin.math.floor(v0 / 22f) != kotlin.math.floor(v1 / 22f)) {
                val s = 0.075f
                for (side in floatArrayOf(-1f, 1f)) {
                    val lat = layout.edgeOffset(f0, side.toInt())
                    val sx = f0.pos.x + f0.right.x * lat
                    val sz = f0.pos.z + f0.right.z * lat
                    buf.emitQuad(
                        sx - f0.right.x * s - f0.tangent.x * s, y0 + c0 + 0.020f, sz - f0.right.z * s - f0.tangent.z * s, 0f, 0f,
                        sx + f0.right.x * s - f0.tangent.x * s, y0 + c0 + 0.020f, sz + f0.right.z * s - f0.tangent.z * s, 1f, 0f,
                        sx + f0.right.x * s + f0.tangent.x * s, y0 + c0 + 0.020f, sz + f0.right.z * s + f0.tangent.z * s, 1f, 1f,
                        sx - f0.right.x * s + f0.tangent.x * s, y0 + c0 + 0.020f, sz - f0.right.z * s + f0.tangent.z * s, 0f, 1f,
                        0f, 1f, 0f, PAINT_WHITE_R, PAINT_WHITE_G, PAINT_WHITE_B, paintMat
                    )
                }
            }

            val junctionCore0 = f0.centerCovered && f0.leftEdgeCovered && f0.rightEdgeCovered
            val junctionCore1 = f1.centerCovered && f1.leftEdgeCovered && f1.rightEdgeCovered
            if (terminalThreshold || inToll || junctionCore0 && junctionCore1) continue

            // Suppress interior centerlines & dashed lane dividers cleanly across pedestrian zebra crossings + stop lines
            var inZebraSpan = false
            for (zIdx in 0 until zebraSpans.size) {
                val span = zebraSpans[zIdx]
                if (v1 >= span.first && v0 <= span.second) {
                    inZebraSpan = true
                    break
                }
            }
            if (inZebraSpan) continue

            // 2. Centerlines & Lane Dividers
            val centerOk = !f0.centerCovered && !f1.centerCovered
            if (kuthiranTrunk) {
                for (direction in -1..1 step 2) {
                    val inner0 = -direction * layout.innerOffset(f0)
                    val inner1 = -direction * layout.innerOffset(f1)
                    emitRoadStripe(
                        buf, f0, f1, y0, y1, c0, c1,
                        inner0 - 0.075f, inner0 + 0.075f, inner1 - 0.075f, inner1 + 0.075f,
                        PAINT_WHITE_R, PAINT_WHITE_G, PAINT_WHITE_B, paintMat
                    )
                    for (lane in 1 until layout.lanesPerDirection) {
                        val fraction = lane.toFloat() / layout.lanesPerDirection
                        emitDashedStripeVar(
                            buf, f0, f1, y0, y1, c0, c1,
                            layout.boundary(f0, direction, fraction), layout.boundary(f1, direction, fraction),
                            0.075f, 3f, 7.5f, PAINT_WHITE_R, PAINT_WHITE_G, PAINT_WHITE_B, paintMat, stripeOffset
                        )
                    }
                }
            } else if (road.divided) {
                val medEdge0 = layout.innerOffset(f0)
                val medEdge1 = layout.innerOffset(f1)
                val isOpenMedianHere = plan?.findOpeningAt((v0 + v1) * 0.5f) != null
                if (centerOk && !isOpenMedianHere && f0.medianHalfWidthM >= 0.35f) {
                    emitRoadStripe(
                        buf, f0, f1, y0, y1, c0, c1,
                        -medEdge0 - 0.075f, -medEdge0 + 0.075f,
                        -medEdge1 - 0.075f, -medEdge1 + 0.075f,
                        PAINT_WHITE_R, PAINT_WHITE_G, PAINT_WHITE_B, paintMat
                    )
                    emitRoadStripe(
                        buf, f0, f1, y0, y1, c0, c1,
                        medEdge0 - 0.075f, medEdge0 + 0.075f,
                        medEdge1 - 0.075f, medEdge1 + 0.075f,
                        PAINT_WHITE_R, PAINT_WHITE_G, PAINT_WHITE_B, paintMat
                    )
                } else if (centerOk && isOpenMedianHere) {
                    // Dotted white guide lines flanking a median U-turn pocket
                    emitDashedStripeVar(
                        buf, f0, f1, y0, y1, c0, c1,
                        -medEdge0, -medEdge1, 0.075f, 1.5f, 1.5f,
                        PAINT_WHITE_R, PAINT_WHITE_G, PAINT_WHITE_B, paintMat
                    )
                    emitDashedStripeVar(
                        buf, f0, f1, y0, y1, c0, c1,
                        medEdge0, medEdge1, 0.075f, 1.5f, 1.5f,
                        PAINT_WHITE_R, PAINT_WHITE_G, PAINT_WHITE_B, paintMat
                    )
                }
                for (direction in -1..1 step 2) {
                    for (lane in 1 until layout.lanesPerDirection) {
                        val fraction = lane.toFloat() / layout.lanesPerDirection
                        emitDashedStripeVar(
                            buf, f0, f1, y0, y1, c0, c1,
                            layout.boundary(f0, direction, fraction), layout.boundary(f1, direction, fraction),
                            0.075f, 3f, 7.5f, PAINT_WHITE_R, PAINT_WHITE_G, PAINT_WHITE_B, paintMat, stripeOffset
                        )
                    }
                    if (isTypeA && centerOk && kotlin.math.floor(v0 / 240f) != kotlin.math.floor(v1 / 240f) &&
                        !f0.leftEdgeCovered && !f0.rightEdgeCovered
                    ) {
                        for (lane in 0 until layout.lanesPerDirection) {
                            val lat = layout.laneCenter(f0, direction, lane)
                            emitDirectionalLaneArrow(
                                buf, f0.pos + f0.right * lat + Vec3(0f, c0 * (1f - abs(lat) / hw0), 0f),
                                f0.tangent * direction.toFloat(), f0.right * direction.toFloat(), paintMat
                            )
                        }
                    }
                }
            } else if (layout.oneWayDirection != 0) {
                val direction = layout.oneWayDirection
                val dash = if (road.closedLoop) 3.2f * ringPatternScale else 3f
                val gap = if (road.closedLoop) 4.2f * ringPatternScale else 7.5f
                for (lane in 1 until layout.lanesPerDirection) {
                    val fraction = lane.toFloat() / layout.lanesPerDirection
                    emitDashedStripeVar(
                        buf, f0, f1, y0, y1, c0, c1,
                        layout.boundary(f0, direction, fraction), layout.boundary(f1, direction, fraction),
                        0.075f, dash, gap, PAINT_WHITE_R, PAINT_WHITE_G, PAINT_WHITE_B, paintMat, stripeOffset
                    )
                }
            } else {
                val isOneLaneOneWay = road.lanes == 1 || layout.isOneWayGate(f0) && layout.lanesAt(f0) == 1
                val isTwoLaneOneWay = (road.lanes == 2 && (BusTerminalRegistry.isTerminalAccessRoad(road.id) || road.id == "ROAD_SAKTHAN_STAND_ENTRY")) ||
                    (layout.isOneWayGate(f0) && layout.lanesAt(f0) == 2)
                val continuousThruJunction = centerOk || (!(f0.leftEdgeCovered && f0.rightEdgeCovered) && !(f1.leftEdgeCovered && f1.rightEdgeCovered))

                if (isOneLaneOneWay) {
                    // 1-lane one-way bus stand / station entry or exit road: outer white edge lines only
                } else if (isTwoLaneOneWay && continuousThruJunction) {
                    emitDashedStripe(
                        buf, f0, f1, y0, y1, c0, c1,
                        0f, 0.075f, dashLenM = 3.0f, gapLenM = 4.5f,
                        PAINT_WHITE_R, PAINT_WHITE_G, PAINT_WHITE_B, paintMat
                    )
                } else if (road.lanes >= 4 && continuousThruJunction) {
                    emitRoadStripe(
                        buf, f0, f1, y0, y1, c0, c1,
                        -0.21f, -0.07f, -0.21f, -0.07f,
                        PAINT_YELLOW_R, PAINT_YELLOW_G, PAINT_YELLOW_B, paintMat
                    )
                    emitRoadStripe(
                        buf, f0, f1, y0, y1, c0, c1,
                        0.07f, 0.21f, 0.07f, 0.21f,
                        PAINT_YELLOW_R, PAINT_YELLOW_G, PAINT_YELLOW_B, paintMat
                    )
                    val midLane0 = layout.boundary(f0, -1, 0.5f)
                    val midLane1 = layout.boundary(f1, -1, 0.5f)
                    emitDashedStripeVar(
                        buf, f0, f1, y0, y1, c0, c1,
                        -midLane0, -midLane1, 0.07f, 3.0f, 4.5f,
                        PAINT_WHITE_R, PAINT_WHITE_G, PAINT_WHITE_B, paintMat
                    )
                    emitDashedStripeVar(
                        buf, f0, f1, y0, y1, c0, c1,
                        midLane0, midLane1, 0.07f, 3.0f, 4.5f,
                        PAINT_WHITE_R, PAINT_WHITE_G, PAINT_WHITE_B, paintMat
                    )
                } else if (continuousThruJunction) {
                    // 2-lane 2-way Kerala State Highway / Urban Arterial: solid yellow on curves/bridges, dashed yellow on straight stretches
                    val turnDot = f0.tangent.dotXZ(f1.tangent).coerceIn(-1f, 1f)
                    val isTightCurveOrBridge = turnDot < 0.9965f || y0 > 0.35f || road.roadType == "state_highway" && (i < iStart + 5 || i > iEnd - 5)
                    if (isTightCurveOrBridge) {
                        emitRoadStripe(
                            buf, f0, f1, y0, y1, c0, c1,
                            -0.085f, 0.085f, -0.085f, 0.085f,
                            PAINT_YELLOW_R, PAINT_YELLOW_G, PAINT_YELLOW_B, paintMat
                        )
                    } else {
                        emitDashedStripe(
                            buf, f0, f1, y0, y1, c0, c1,
                            0f, 0.085f, dashLenM = 3.2f, gapLenM = 4.2f,
                            PAINT_YELLOW_R, PAINT_YELLOW_G, PAINT_YELLOW_B, paintMat
                        )
                    }
                }
            }
        }
    }

    private fun emitRaisedMedianSegment(
        buf: DynamicFloatBuffer,
        f0: RoadFrame,
        f1: RoadFrame,
        y0: Float,
        y1: Float,
        halfW: Float,
        kerbMat: Float,
        medianMat: Float
    ) {
        val h = 0.24f
        val topHalfW = halfW - 0.12f
        val segLen = (f1.cumulativeDist - f0.cumulativeDist).coerceAtLeast(0.1f)
        // Subdivide every ~2.0m for crisp alternating black-and-yellow Kerala highway kerb blocks
        val steps = max(1, ceil(segLen / 2.2f).toInt()).coerceAtMost(8)
        for (s in 0 until steps) {
            val t0 = s.toFloat() / steps
            val t1 = (s + 1).toFloat() / steps
            val d0 = f0.cumulativeDist + segLen * t0
            val d1 = f0.cumulativeDist + segLen * t1
            val blockIdx = kotlin.math.floor((d0 + d1) * 0.5f / 2.0f).toInt()
            val isYellow = (blockIdx and 1) == 0
            val kr = if (isYellow) KERB_YELLOW_R else KERB_BLACK_R
            val kg = if (isYellow) KERB_YELLOW_G else KERB_BLACK_G
            val kb = if (isYellow) KERB_YELLOW_B else KERB_BLACK_B

            val cx0 = f0.pos.x + (f1.pos.x - f0.pos.x) * t0
            val cz0 = f0.pos.z + (f1.pos.z - f0.pos.z) * t0
            val cy0 = y0 + (y1 - y0) * t0
            val rx0 = f0.right.x + (f1.right.x - f0.right.x) * t0
            val rz0 = f0.right.z + (f1.right.z - f0.right.z) * t0
            val rLen0 = hypot(rx0, rz0).coerceAtLeast(1e-4f)
            val nrX0 = rx0 / rLen0; val nrZ0 = rz0 / rLen0

            val cx1 = f0.pos.x + (f1.pos.x - f0.pos.x) * t1
            val cz1 = f0.pos.z + (f1.pos.z - f0.pos.z) * t1
            val cy1 = y0 + (y1 - y0) * t1
            val rx1 = f0.right.x + (f1.right.x - f0.right.x) * t1
            val rz1 = f0.right.z + (f1.right.z - f0.right.z) * t1
            val rLen1 = hypot(rx1, rz1).coerceAtLeast(1e-4f)
            val nrX1 = rx1 / rLen1; val nrZ1 = rz1 / rLen1

            // Left sloped kerb face
            buf.emitAutoNormalQuad(
                cx0 - nrX0 * halfW, cy0, cz0 - nrZ0 * halfW, 0f, d0,
                cx0 - nrX0 * topHalfW, cy0 + h, cz0 - nrZ0 * topHalfW, 1f, d0,
                cx1 - nrX1 * topHalfW, cy1 + h, cz1 - nrZ1 * topHalfW, 1f, d1,
                cx1 - nrX1 * halfW, cy1, cz1 - nrZ1 * halfW, 0f, d1,
                kr, kg, kb, kerbMat, preferUpY = false
            )
            // Right sloped kerb face
            buf.emitAutoNormalQuad(
                cx0 + nrX0 * topHalfW, cy0 + h, cz0 + nrZ0 * topHalfW, 1f, d0,
                cx0 + nrX0 * halfW, cy0, cz0 + nrZ0 * halfW, 0f, d0,
                cx1 + nrX1 * halfW, cy1, cz1 + nrZ1 * halfW, 0f, d1,
                cx1 + nrX1 * topHalfW, cy1 + h, cz1 + nrZ1 * topHalfW, 1f, d1,
                kr, kg, kb, kerbMat, preferUpY = false
            )
            // Top median cap
            buf.emitQuad(
                cx0 - nrX0 * topHalfW, cy0 + h, cz0 - nrZ0 * topHalfW, 0f, d0,
                cx0 + nrX0 * topHalfW, cy0 + h, cz0 + nrZ0 * topHalfW, 1f, d0,
                cx1 + nrX1 * topHalfW, cy1 + h, cz1 + nrZ1 * topHalfW, 1f, d1,
                cx1 - nrX1 * topHalfW, cy1 + h, cz1 - nrZ1 * topHalfW, 0f, d1,
                0f, 1f, 0f, MEDIAN_TOP_R, MEDIAN_TOP_G, MEDIAN_TOP_B, medianMat
            )
        }
    }

    private fun bridgeFadeScale(roadId: String, x: Float, y: Float, z: Float): Float {
        if (com.bharatbussim.game.model.GhatSurface.regionalOrPalakkad(roadId)) return 1f
        var s = if (y > 0.14f) ((0.42f - y) / 0.28f).coerceIn(0f, 1f) else 1f
        if (isKuthiranTube(roadId) && x in 2154f..3122f) return 0f
        if (roadId == "ROAD_NH544_MANNUTHY_TO_KUTHIRAN" && x > 2144f) {
            s = min(s, ((2154f - x) / 10f).coerceIn(0f, 1f))
        }
        if (roadId == "ROAD_NH544_KUTHIRAN_EAST_PALAKKAD" && x < 3132f) {
            s = min(s, ((x - 3122f) / 10f).coerceIn(0f, 1f))
        }
        if (isInsideTollPlazaFlare(roadId, z)) return 0f
        if (roadId == "ROAD_NH544_MANNUTHY_TO_PALIYEKKARA" || roadId == "ROAD_NH544_PALIYEKKARA_TO_CHALAKUDY") {
            val dNorth = Zone3Nh544SouthRenderer.TOLL_FLARE_NORTH_START_Z - z
            val dSouth = z - Zone3Nh544SouthRenderer.TOLL_FLARE_SOUTH_END_Z
            if (dNorth in -8f..0f) s = min(s, (-dNorth / 8f).coerceIn(0f, 1f))
            if (dSouth in -8f..0f) s = min(s, (-dSouth / 8f).coerceIn(0f, 1f))
        } else if (roadId == "ROAD_NH66_CHAVAKKAD_TO_TRIPRAYAR") {
            val dNorth = Zone5Nh66CoastalRenderer.NATTIKA_FLARE_NORTH_START_Z - z
            val dSouth = z - Zone5Nh66CoastalRenderer.NATTIKA_FLARE_SOUTH_END_Z
            if (dNorth in -8f..0f) s = min(s, (-dNorth / 8f).coerceIn(0f, 1f))
            if (dSouth in -8f..0f) s = min(s, (-dSouth / 8f).coerceIn(0f, 1f))
        }
        return s
    }

    internal data class PlatformRibbonSegment(
        val nodes: MutableList<RoadPlatformConfig.PlatformEdgeNode>,
        var closed: Boolean,
        var capStart: Boolean,
        var capEnd: Boolean,
        var clampToTerminalVerge: Boolean
    )

    /**
     * Stitches adjacent straight-road, bellmouth-corner, and end-cap platform runs into continuous
     * chains and closed island loops, recomputing seamless metric `distM` across every transition so
     * curb stripes, paving outlines, and grass insets agree 100% with zero open ends or diagonal seams.
     */
    private fun stitchAndEmitUnifiedPlatforms(
        buf: DynamicFloatBuffer,
        segments: List<PlatformRibbonSegment>,
        allRoads: List<ThrissurOsmRoad>
    ) {
        val kerbMat = packMatBias(MAT_KERB, -0.002f)
        val islandMat = packMatBias(MAT_PQC_CONCRETE, -0.002f)
        val drainMat = packMatBias(MAT_DRAIN_SLAB, -0.001f)
        val tactileMat = packMatBias(MAT_TACTILE, -0.001f)
        val footpathMat = packMatBias(MAT_FOOTPATH, -0.001f)
        val lateriteMat = packMatBias(MAT_LATERITE_SHOULDER, 0.002f)

        val chains = ArrayList<PlatformRibbonSegment>(segments.size)
        val openChains = ArrayList<PlatformRibbonSegment>(segments.size)
        for (seg in segments) {
            if (seg.nodes.size < 2) continue
            val copy = PlatformRibbonSegment(
                nodes = ArrayList(seg.nodes),
                closed = seg.closed,
                capStart = seg.capStart,
                capEnd = seg.capEnd,
                clampToTerminalVerge = seg.clampToTerminalVerge
            )
            if (copy.closed) {
                chains.add(copy)
            } else {
                openChains.add(copy)
            }
        }

        fun nodesMatch(a: RoadPlatformConfig.PlatformEdgeNode, b: RoadPlatformConfig.PlatformEdgeNode): Boolean {
            val dx = a.x - b.x
            val dz = a.z - b.z
            if (dx * dx + dz * dz > 0.48f * 0.48f) return false
            if (abs(a.y - b.y) > 0.10f) return false
            if (abs(a.kerbScale - b.kerbScale) > 0.25f) return false
            val dot = a.outX * b.outX + a.outZ * b.outZ
            return dot >= 0.15f
        }

        fun weldPair(a: RoadPlatformConfig.PlatformEdgeNode, b: RoadPlatformConfig.PlatformEdgeNode): RoadPlatformConfig.PlatformEdgeNode {
            val oxRaw = a.outX + b.outX
            val ozRaw = a.outZ + b.outZ
            val oLen = hypot(oxRaw, ozRaw).coerceAtLeast(1e-4f)
            return RoadPlatformConfig.PlatformEdgeNode(
                x = (a.x + b.x) * 0.5f,
                y = (a.y + b.y) * 0.5f,
                z = (a.z + b.z) * 0.5f,
                outX = oxRaw / oLen,
                outZ = ozRaw / oLen,
                distM = a.distM,
                externalClearR = min(a.externalClearR, b.externalClearR),
                kerbScale = max(a.kerbScale, b.kerbScale),
                tactile = false,
                islandWidthM = (a.islandWidthM + b.islandWidthM) * 0.5f
            )
        }

        // Greedy endpoint stitching across all open chains
        var mergedAny = true
        while (mergedAny) {
            mergedAny = false
            var i = 0
            while (i < openChains.size) {
                val a = openChains[i]
                var bestJ = -1
                var bestMode = -1 // 0: aEnd->bStart, 1: aEnd->bEnd, 2: aStart->bEnd, 3: aStart->bStart
                var bestDistSq = Float.POSITIVE_INFINITY

                val aFirst = a.nodes.first()
                val aLast = a.nodes.last()
                for (j in i + 1 until openChains.size) {
                    val b = openChains[j]
                    val bFirst = b.nodes.first()
                    val bLast = b.nodes.last()

                    if (!a.capEnd && !b.capStart && nodesMatch(aLast, bFirst)) {
                        val d2 = (aLast.x - bFirst.x) * (aLast.x - bFirst.x) + (aLast.z - bFirst.z) * (aLast.z - bFirst.z)
                        if (d2 < bestDistSq) { bestDistSq = d2; bestJ = j; bestMode = 0 }
                    }
                    if (!a.capEnd && !b.capEnd && nodesMatch(aLast, bLast)) {
                        val d2 = (aLast.x - bLast.x) * (aLast.x - bLast.x) + (aLast.z - bLast.z) * (aLast.z - bLast.z)
                        if (d2 < bestDistSq) { bestDistSq = d2; bestJ = j; bestMode = 1 }
                    }
                    if (!a.capStart && !b.capEnd && nodesMatch(aFirst, bLast)) {
                        val d2 = (aFirst.x - bLast.x) * (aFirst.x - bLast.x) + (aFirst.z - bLast.z) * (aFirst.z - bLast.z)
                        if (d2 < bestDistSq) { bestDistSq = d2; bestJ = j; bestMode = 2 }
                    }
                    if (!a.capStart && !b.capStart && nodesMatch(aFirst, bFirst)) {
                        val d2 = (aFirst.x - bFirst.x) * (aFirst.x - bFirst.x) + (aFirst.z - bFirst.z) * (aFirst.z - bFirst.z)
                        if (d2 < bestDistSq) { bestDistSq = d2; bestJ = j; bestMode = 3 }
                    }
                }

                if (bestJ >= 0) {
                    val b = openChains.removeAt(bestJ)
                    val bNodes = b.nodes
                    when (bestMode) {
                        0 -> { // aEnd -> bStart
                            a.nodes[a.nodes.lastIndex] = weldPair(a.nodes.last(), bNodes.first())
                            for (k in 1 until bNodes.size) a.nodes.add(bNodes[k])
                            a.capEnd = b.capEnd
                        }
                        1 -> { // aEnd -> bEnd (reverse b)
                            a.nodes[a.nodes.lastIndex] = weldPair(a.nodes.last(), bNodes.last())
                            for (k in bNodes.lastIndex - 1 downTo 0) a.nodes.add(bNodes[k])
                            a.capEnd = b.capStart
                        }
                        2 -> { // bStart..bEnd -> aStart..aEnd
                            val welded = weldPair(bNodes.last(), a.nodes.first())
                            val merged = ArrayList<RoadPlatformConfig.PlatformEdgeNode>(bNodes.size + a.nodes.size)
                            for (k in 0 until bNodes.lastIndex) merged.add(bNodes[k])
                            merged.add(welded)
                            for (k in 1 until a.nodes.size) merged.add(a.nodes[k])
                            a.nodes.clear()
                            a.nodes.addAll(merged)
                            a.capStart = b.capStart
                        }
                        3 -> { // bEnd..bStart -> aStart..aEnd (reverse b prepend)
                            val welded = weldPair(bNodes.first(), a.nodes.first())
                            val merged = ArrayList<RoadPlatformConfig.PlatformEdgeNode>(bNodes.size + a.nodes.size)
                            for (k in bNodes.lastIndex downTo 1) merged.add(bNodes[k])
                            merged.add(welded)
                            for (k in 1 until a.nodes.size) merged.add(a.nodes[k])
                            a.nodes.clear()
                            a.nodes.addAll(merged)
                            a.capStart = b.capEnd
                        }
                    }
                    a.clampToTerminalVerge = a.clampToTerminalVerge || b.clampToTerminalVerge
                    mergedAny = true
                } else {
                    i++
                }
            }
        }

        // Detect and close closed island loops!
        for (chain in openChains) {
            if (!chain.closed && !chain.capStart && !chain.capEnd && chain.nodes.size >= 6) {
                val first = chain.nodes.first()
                val last = chain.nodes.last()
                if (nodesMatch(first, last)) {
                    val welded = weldPair(first, last)
                    chain.nodes[0] = welded
                    chain.nodes[chain.nodes.lastIndex] = welded
                    // Rotate closed loop seam onto the straightest, widest node so no concave corner
                    // (e.g. Ollur Junction) ever straddles the 0/lastIndex seam during loop pruning.
                    val ringCount = chain.nodes.size - 1
                    if (ringCount >= 6) {
                        var bestIdx = 0
                        var bestScore = -Float.MAX_VALUE
                        for (k in 0 until ringCount) {
                            val prev = chain.nodes[(k - 1 + ringCount) % ringCount]
                            val cur = chain.nodes[k]
                            val next = chain.nodes[(k + 1) % ringCount]
                            val d1 = prev.outX * cur.outX + prev.outZ * cur.outZ
                            val d2 = cur.outX * next.outX + cur.outZ * next.outZ
                            val s1 = hypot(cur.x - prev.x, cur.z - prev.z)
                            val s2 = hypot(next.x - cur.x, next.z - cur.z)
                            val clrBonus = min(cur.externalClearR, 12f) * 0.25f
                            val islBonus = min(cur.islandWidthM, 4f) * 0.5f
                            val score = (d1 + d2) * 10f + min(s1, s2).coerceAtMost(4f) + clrBonus + islBonus
                            if (score > bestScore) {
                                bestScore = score
                                bestIdx = k
                            }
                        }
                        if (bestIdx > 0) {
                            val rotated = ArrayList<RoadPlatformConfig.PlatformEdgeNode>(chain.nodes.size)
                            for (off in 0 until ringCount) {
                                rotated.add(chain.nodes[(bestIdx + off) % ringCount])
                            }
                            rotated.add(rotated[0])
                            chain.nodes.clear()
                            chain.nodes.addAll(rotated)
                        }
                    }
                    chain.closed = true
                    chain.capStart = false
                    chain.capEnd = false
                }
            }
            chains.add(chain)
        }

        // Build 50m spatial hash over non-tunnel road frames so fpOutwardClearance checks all roads in O(1)
        val bucketSizeM = 50f
        fun bucketKey(bx: Int, bz: Int): Long = (bx.toLong() shl 32) xor (bz.toLong() and 0xFFFF_FFFFL)
        val roadGrid = HashMap<Long, MutableList<Pair<ThrissurOsmRoad, Int>>>(1024)
        for (r in allRoads) {
            if (isKuthiranTube(r.id)) continue
            val rFrames = r.frames
            for (fi in rFrames.indices) {
                val p = rFrames[fi].pos
                val bx = kotlin.math.floor(p.x / bucketSizeM).toInt()
                val bz = kotlin.math.floor(p.z / bucketSizeM).toInt()
                roadGrid.getOrPut(bucketKey(bx, bz)) { ArrayList(8) }.add(r to fi)
            }
        }

        fun fpOutwardClearanceAt(px: Float, pz: Float, ox: Float, oz: Float, checkTerminals: Boolean): Float {
            if (checkTerminals && BusTerminalRegistry.isInsideAnyTerminalPlot(px, pz, marginM = 0.54f)) {
                return 0f
            }
            var limit = if (checkTerminals) terminalVergeLimit(px, pz, ox, oz, minFloorM = 0f) else 999f
            val cx = kotlin.math.floor(px / bucketSizeM).toInt()
            val cz = kotlin.math.floor(pz / bucketSizeM).toInt()
            for (dxB in -1..1) {
                for (dzB in -1..1) {
                    val entries = roadGrid[bucketKey(cx + dxB, cz + dzB)] ?: continue
                    for (k in entries.indices) {
                        val (other, idx) = entries[k]
                        val otherFrames = other.frames
                        val of = otherFrames[idx]
                        val dx = of.pos.x - px
                        val dz = of.pos.z - pz
                        if (dx * dx + dz * dz > 28f * 28f) continue

                        val otherSide = if (-dx * of.right.x - dz * of.right.z >= 0f) 1f else -1f
                        val otherEdge = carriagewayEdgeMag(other, of, otherSide)
                        val halfLat = otherEdge + 0.14f
                        val n = otherFrames.size
                        val halfLon = if (n >= 2) {
                            val prev = otherFrames[(idx - 1).coerceAtLeast(0)]
                            val next = otherFrames[(idx + 1).coerceAtMost(n - 1)]
                            (hypot(next.pos.x - prev.pos.x, next.pos.z - prev.pos.z) * 0.32f).coerceIn(1.5f, 4.5f)
                        } else 2.5f

                        val rx = of.right.x; val rz = of.right.z
                        val tx = of.tangent.x; val tz = of.tangent.z
                        val relX = px - of.pos.x
                        val relZ = pz - of.pos.z
                        val r0 = relX * rx + relZ * rz
                        val rd = ox * rx + oz * rz
                        val l0 = relX * tx + relZ * tz
                        val ld = ox * tx + oz * tz

                        var tMin = 0f
                        var tMax = 16f
                        if (abs(rd) < 1e-5f) {
                            if (abs(r0) > halfLat) continue
                        } else {
                            val invRd = 1f / rd
                            val t1 = (-halfLat - r0) * invRd
                            val t2 = (halfLat - r0) * invRd
                            tMin = max(tMin, min(t1, t2))
                            tMax = min(tMax, max(t1, t2))
                        }
                        if (tMin > tMax) continue
                        if (abs(ld) < 1e-5f) {
                            if (abs(l0) > halfLon) continue
                        } else {
                            val invLd = 1f / ld
                            val t1 = (-halfLon - l0) * invLd
                            val t2 = (halfLon - l0) * invLd
                            tMin = max(tMin, min(t1, t2))
                            tMax = min(tMax, max(t1, t2))
                        }
                        if (tMin > tMax || tMax <= 0.15f) continue

                        val dotSide = ox * rx * otherSide + oz * rz * otherSide
                        // Skip own carriageway directly behind fp (tMin near 0 on same-facing side)
                        if (tMin <= 0.05f && dotSide > -0.35f) continue

                        val hitDist = tMin
                        val facingOpposite = dotSide < -0.55f
                        val c = if (facingOpposite && hitDist < 3.6f) {
                            min(hitDist - 0.18f, max(0.18f, (hitDist - 2.05f) * 0.45f)).coerceAtLeast(0f)
                        } else {
                            (hitDist - 0.18f).coerceAtLeast(0f)
                        }
                        if (c < limit) limit = c
                    }
                }
            }
            return limit
        }

        // Recompute seamless metric distM along every unified chain / closed loop and emit
        for (chain in chains) {
            val cleaned = ArrayList<RoadPlatformConfig.PlatformEdgeNode>(chain.nodes.size)
            var distAcc = 0f
            for (idx in chain.nodes.indices) {
                val cur = chain.nodes[idx]
                val prev = cleaned.lastOrNull()
                if (prev != null) {
                    val seg = hypot(cur.x - prev.x, cur.z - prev.z)
                    if (seg < 0.015f && idx < chain.nodes.lastIndex) continue
                    distAcc += seg
                }
                cleaned.add(cur.copy(distM = distAcc))
            }
            if (cleaned.size < 2) continue
            if (chain.closed) {
                val first = cleaned.first()
                val last = cleaned.last()
                val closeGap = hypot(last.x - first.x, last.z - first.z)
                if (closeGap > 0.015f) {
                    cleaned.add(first.copy(distM = distAcc + closeGap))
                } else {
                    cleaned[cleaned.lastIndex] = first.copy(distM = last.distM)
                }
            }

            val checkTerminals = chain.clampToTerminalVerge
            RoadPlatformConfig.emitSmoothPlatformRibbon(
                nodes = cleaned,
                closed = chain.closed,
                emitTri = { x0, y0, z0, u0, v0, x1, y1, z1, u1, v1, x2, y2, z2, u2, v2, nx, ny, nz, r, g, b, mb ->
                    buf.emitTri(x0, y0, z0, u0, v0, x1, y1, z1, u1, v1, x2, y2, z2, u2, v2, nx, ny, nz, r, g, b, mb)
                },
                emitAutoQuad = { x0, y0, z0, u0, v0, x1, y1, z1, u1, v1, x2, y2, z2, u2, v2, x3, y3, z3, u3, v3, r, g, b, mb, up ->
                    buf.emitAutoNormalQuad(x0, y0, z0, u0, v0, x1, y1, z1, u1, v1, x2, y2, z2, u2, v2, x3, y3, z3, u3, v3, r, g, b, mb, up)
                },
                kerbMat = kerbMat,
                drainMat = drainMat,
                tactileMat = tactileMat,
                footpathMat = footpathMat,
                lateriteMat = lateriteMat,
                islandMat = islandMat,
                clampClearance = if (chain.clampToTerminalVerge) { px, pz, ox, oz -> terminalVergeLimit(px, pz, ox, oz) } else null,
                fpOutwardClearance = { fpX, fpZ, nx, nz -> fpOutwardClearanceAt(fpX, fpZ, nx, nz, checkTerminals) },
                capStart = chain.capStart && !chain.closed,
                capEnd = chain.capEnd && !chain.closed,
                allowConcaveIslandPinch = true,
                emitSmoothQuad = { x0, y0, z0, n0x, n0y, n0z, u0, v0, x1, y1, z1, n1x, n1y, n1z, u1, v1, x2, y2, z2, n2x, n2y, n2z, u2, v2, x3, y3, z3, n3x, n3y, n3z, u3, v3, r, g, b, mb ->
                    buf.emitSmoothNormalQuad(
                        x0, y0, z0, n0x, n0y, n0z, u0, v0,
                        x1, y1, z1, n1x, n1y, n1z, u1, v1,
                        x2, y2, z2, n2x, n2y, n2z, u2, v2,
                        x3, y3, z3, n3x, n3y, n3z, u3, v3,
                        r, g, b, mb
                    )
                }
            )
        }
    }

    /**
     * Exact 2D ray-OBB slab clearance from curb point `(px, pz)` along outward unit ray `(ox, oz)`
     * to another road's carriageway boundary, preventing false cone-hits across 90-degree junction
     * corners while guaranteeing footpaths and skirts never encroach on any driving lane.
     */
    private fun rayClearanceAgainstRoad(
        px: Float,
        pz: Float,
        ox: Float,
        oz: Float,
        other: ThrissurOsmRoad,
        sharedBellmouthCenters: List<Vec3>?
    ): Float {
        var limit = 999f
        val otherFrames = other.frames
        val n = otherFrames.size
        for (idx in 0 until n) {
            val of = otherFrames[idx]
            val dx = of.pos.x - px
            val dz = of.pos.z - pz
            val distSq = dx * dx + dz * dz
            if (distSq > 28f * 28f) continue

            val otherSide = if (-dx * of.right.x - dz * of.right.z >= 0f) 1f else -1f
            val otherCovered = if (otherSide < 0f) of.leftEdgeCovered else of.rightEdgeCovered

            val rx = of.right.x; val rz = of.right.z
            val dotSideEarly = ox * rx * otherSide + oz * rz * otherSide
            val isNearSharedBm = sharedBellmouthCenters != null &&
                dotSideEarly > -0.92f &&
                !BusTerminalRegistry.isInsideAnyTerminalPlot(px, pz, 12f) &&
                sharedBellmouthCenters.any { c ->
                    val dpx = px - c.x; val dpz = pz - c.z
                    val dox = of.pos.x - c.x; val doz = of.pos.z - c.z
                    dpx * dpx + dpz * dpz < 38f * 38f && dox * dox + doz * doz < 38f * 38f
                }
            // Shared bellmouth partners on diverging legs are welded into one continuous platform ribbon around
            // the corner, where pruneOffsetRail computes the exact concave intersection inside the grass wedge
            // without sacrificing the canonical 3.575m island width. Parallel narrow slots (dotSide <= -0.92)
            // and terminal gate wall throats still clamp cleanly 50/50 so opposite platforms never overlap.
            if (isNearSharedBm) continue

            val otherEdge = carriagewayEdgeMag(other, of, otherSide)
            val halfLat = otherEdge + 0.14f
            val halfLon = if (n >= 2) {
                val prev = otherFrames[(idx - 1).coerceAtLeast(0)]
                val next = otherFrames[(idx + 1).coerceAtMost(n - 1)]
                (hypot(next.pos.x - prev.pos.x, next.pos.z - prev.pos.z) * 0.32f).coerceIn(1.5f, 4.5f)
            } else 2.5f

            val tx = of.tangent.x; val tz = of.tangent.z
            val relX = px - of.pos.x
            val relZ = pz - of.pos.z

            val r0 = relX * rx + relZ * rz
            val rd = ox * rx + oz * rz
            val l0 = relX * tx + relZ * tz
            val ld = ox * tx + oz * tz

            var tMin = 0f
            var tMax = 26f

            if (abs(rd) < 1e-5f) {
                if (abs(r0) > halfLat) continue
            } else {
                val invRd = 1f / rd
                val t1 = (-halfLat - r0) * invRd
                val t2 = (halfLat - r0) * invRd
                tMin = max(tMin, min(t1, t2))
                tMax = min(tMax, max(t1, t2))
            }
            if (tMin > tMax) continue

            if (abs(ld) < 1e-5f) {
                if (abs(l0) > halfLon) continue
            } else {
                val invLd = 1f / ld
                val t1 = (-halfLon - l0) * invLd
                val t2 = (halfLon - l0) * invLd
                tMin = max(tMin, min(t1, t2))
                tMax = min(tMax, max(t1, t2))
            }
            if (tMin > tMax || tMax <= 0.15f) continue

            val hitDist = tMin
            val dotSide = ox * rx * otherSide + oz * rz * otherSide
            val facingAcrossV = dotSide < -0.25f
            val clear = when {
                otherCovered -> (hitDist - 0.18f).coerceAtLeast(0.45f)
                !facingAcrossV -> (hitDist - 0.20f).coerceAtLeast(0.45f)
                else -> min(hitDist - 0.18f, (hitDist - 0.08f) * 0.50f).coerceAtLeast(0.24f)
            }
            if (clear < limit) limit = clear
        }
        return limit
    }

    /**
     * Collects continuous, notch-free 3D roadside platform segments on BOTH sides of every road
     * for unified endpoint stitching and emission via [RoadPlatformConfig.emitSmoothPlatformRibbon].
     */
    private fun emitRoadContinuousEdgesAndBarriers(
        barriers: MutableList<RoadsideBarrierInput>,
        road: ThrissurOsmRoad,
        iStart: Int,
        iEnd: Int,
        fuelPlacements: List<ThrissurFuelStationSystem.FuelStationPlacement>,
        plan: KeralaMedianAndServiceBuilder.DividedMedianPlan?,
        allRoads: List<ThrissurOsmRoad>,
        bellmouths: List<RoadJunctionBellmouth>,
        @Suppress("UNUSED_PARAMETER") crossings: List<RoadFrame>,
        straightEdges: MutableMap<Pair<String, Float>, List<EdgeSample>>,
        platformSegments: MutableList<PlatformRibbonSegment>
    ) {
        val frames = road.frames
        val kuthiranTube = isKuthiranTube(road.id)
        val gateAtStart = BusTerminalRegistry.isTerminalExitRoad(road.id)
        val gateAtEnd = BusTerminalRegistry.isTerminalEntryRoad(road.id)
        val edgeStart = if (gateAtStart) max(iStart, 1) else iStart
        val edgeEnd = if (gateAtEnd) min(iEnd, frames.lastIndex - 1) else iEnd

        val nearbyOtherRoads = if (allRoads.isEmpty()) emptyList() else allRoads.filter { other ->
            other.id != road.id &&
                !isKuthiranTube(other.id) &&
                !ThrissurRoadRepository.isContinuationPair(road.id, other.id)
        }
        val sharedBellmouthCentersByOther = HashMap<String, MutableList<Vec3>>()
        for (bm in bellmouths) {
            val ids = listOfNotNull(bm.branchRoadId, bm.trunkRoadId, bm.trunkRoadIdAfter)
            if (road.id in ids) {
                for (otherId in ids) {
                    if (otherId != road.id) {
                        sharedBellmouthCentersByOther.getOrPut(otherId) { ArrayList(2) }.add(bm.centerPos)
                    }
                }
            }
        }

        fun maxSafeRoadsideRadiusAt(px: Float, pz: Float, ox: Float, oz: Float): Float {
            var limit = terminalVergeLimit(px, pz, ox, oz)
            for (other in nearbyOtherRoads) {
                limit = min(limit, rayClearanceAgainstRoad(px, pz, ox, oz, other, sharedBellmouthCentersByOther[other.id]))
            }
            return limit
        }

        fun emitRibbonRun(
            run: MutableList<RoadPlatformConfig.PlatformEdgeNode>,
            closed: Boolean,
            capStart: Boolean,
            capEnd: Boolean
        ) {
            if (run.size >= 2) {
                platformSegments.add(
                    PlatformRibbonSegment(
                        nodes = ArrayList(run),
                        closed = closed,
                        capStart = capStart && !closed,
                        capEnd = capEnd && !closed,
                        clampToTerminalVerge = true
                    )
                )
            }
            run.clear()
        }

        for (sideSign in floatArrayOf(-1f, 1f)) {
            val isInnerTubeEdge = kuthiranTube && ((sideSign > 0f) ==
                (road.id == "ROAD_NH544_KUTHIRAN_LEFT_TUBE"))

            val sideSamples = ArrayList<EdgeSample>(frames.size)
            for (idx in frames.indices) {
                val f = frames[idx]
                val innerMag = carriagewayEdgeMag(road, f, sideSign)
                val islW = signboardIslandWidthAt(road, f, sideSign)
                val ex = f.pos.x + f.right.x * sideSign * innerMag
                val ez = f.pos.z + f.right.z * sideSign * innerMag
                val ox = f.right.x * sideSign
                val oz = f.right.z * sideSign
                val inToll = isInsideTollPlazaFlare(road.id, f.pos.z)
                val clearR = if (inToll) {
                    RoadPlatformConfig.KERB_WIDTH_M
                } else {
                    var cr = maxSafeRoadsideRadiusAt(ex, ez, ox, oz)
                    val tollBoundaryDist = when (road.id) {
                        "ROAD_NH544_MANNUTHY_TO_PALIYEKKARA", "ROAD_NH544_PALIYEKKARA_TO_CHALAKUDY" -> {
                            val dn = f.pos.z - Zone3Nh544SouthRenderer.TOLL_FLARE_NORTH_START_Z
                            val ds = Zone3Nh544SouthRenderer.TOLL_FLARE_SOUTH_END_Z - f.pos.z
                            when {
                                dn in 0f..28f -> dn
                                ds in 0f..28f -> ds
                                else -> -1f
                            }
                        }
                        "ROAD_NH66_CHAVAKKAD_TO_TRIPRAYAR" -> {
                            val dn = f.pos.z - Zone5Nh66CoastalRenderer.NATTIKA_FLARE_NORTH_START_Z
                            val ds = Zone5Nh66CoastalRenderer.NATTIKA_FLARE_SOUTH_END_Z - f.pos.z
                            when {
                                dn in 0f..28f -> dn
                                ds in 0f..28f -> ds
                                else -> -1f
                            }
                        }
                        else -> -1f
                    }
                    if (tollBoundaryDist in 0f..28f && cr > RoadPlatformConfig.KERB_WIDTH_M) {
                        val u = (tollBoundaryDist / 28f).coerceIn(0f, 1f)
                        val s = u * u * (3f - 2f * u)
                        val cappedTarget = min(cr, RoadPlatformConfig.TOTAL_WITH_ISLAND_M)
                        cr = RoadPlatformConfig.KERB_WIDTH_M + (cappedTarget - RoadPlatformConfig.KERB_WIDTH_M) * s
                    }
                    cr
                }
                sideSamples.add(EdgeSample(ex, f.pos.y, ez, ox, oz, f.cumulativeDist, clearR, islW))
            }
            straightEdges[road.id to sideSign] = sideSamples

            val sideServiceSpans = plan?.serviceSpans?.filter { it.sideSign == sideSign }.orEmpty()
            val runNodes = ArrayList<RoadPlatformConfig.PlatformEdgeNode>(edgeEnd - edgeStart + 8)
            var isFullContinuous = true
            var runCapStart = false

            fun appendNode(node: RoadPlatformConfig.PlatformEdgeNode) {
                val last = runNodes.lastOrNull()
                if (last != null && abs(last.distM - node.distM) < 0.01f &&
                    hypot(last.x - node.x, last.z - node.z) < 0.01f
                ) {
                    runNodes[runNodes.lastIndex] = node
                } else {
                    runNodes.add(node)
                }
            }

            fun makeNode(s: EdgeSample, scaleOverride: Float? = null, tactile: Boolean = false): RoadPlatformConfig.PlatformEdgeNode {
                val baseScale = scaleOverride ?: bridgeFadeScale(road.id, s.x, s.y, s.z)
                return RoadPlatformConfig.PlatformEdgeNode(
                    x = s.x,
                    y = s.y,
                    z = s.z,
                    outX = s.outX,
                    outZ = s.outZ,
                    distM = s.distM,
                    externalClearR = s.maxOutRadiusM,
                    kerbScale = baseScale,
                    tactile = tactile,
                    islandWidthM = s.islandWidthM * baseScale
                )
            }

            for (i in edgeStart until edgeEnd) {
                val f0 = frames[i]
                val f1 = frames[i + 1]
                val s0 = sideSamples[i]
                val s1 = sideSamples[i + 1]
                val e0x = s0.x; val e0z = s0.z
                val e1x = s1.x; val e1z = s1.z
                val midX = (e0x + e1x) * 0.5f
                val midZ = (e0z + e1z) * 0.5f

                val covered0 = if (sideSign < 0f) f0.leftEdgeCovered else f0.rightEdgeCovered
                val covered1 = if (sideSign < 0f) f1.leftEdgeCovered else f1.rightEdgeCovered
                val isJunctionWeld = covered0 && covered1
                val isStationPortal = isShoranurStationYardPortal(road.id, midX, midZ)
                val skipSegment =
                    (isInnerTubeEdge && min(kuthiranDistanceToJoin(f0.pos.x), kuthiranDistanceToJoin(f1.pos.x)) < 16f) ||
                    isJunctionWeld ||
                    isStationPortal ||
                    kuthiranTube ||
                    (s0.y > 0.68f && s1.y > 0.68f && !com.bharatbussim.game.model.GhatSurface.regionalOrPalakkad(road.id))

                if (skipSegment) {
                    isFullContinuous = false
                    val capHere = !isJunctionWeld && isStationPortal
                    emitRibbonRun(runNodes, closed = false, capStart = runCapStart, capEnd = capHere)
                    runCapStart = capHere
                    continue
                }

                // Subtract any exact [span.startDistM .. span.endDistM] intervals covered by parallel service road
                // transitions so main platforms split seamlessly onto the service slip node with zero end-curb wall.
                var segIntervals = listOf(0f to 1f)
                val segSpanD = s1.distM - s0.distM
                if (sideServiceSpans.isNotEmpty() && segSpanD > 1e-4f) {
                    for (sp in sideServiceSpans) {
                        val ex0 = ((sp.startDistM - s0.distM) / segSpanD).coerceIn(0f, 1f)
                        val ex1 = ((sp.endDistM - s0.distM) / segSpanD).coerceIn(0f, 1f)
                        if (ex1 <= ex0 + 1e-4f) continue
                        val next = ArrayList<Pair<Float, Float>>(segIntervals.size + 1)
                        for ((aInt, bInt) in segIntervals) {
                            if (ex1 <= aInt + 1e-4f || ex0 >= bInt - 1e-4f) {
                                next.add(aInt to bInt)
                            } else {
                                if (ex0 > aInt + 1e-4f) next.add(aInt to ex0)
                                if (ex1 < bInt - 1e-4f) next.add(ex1 to bInt)
                            }
                        }
                        segIntervals = next
                    }
                }

                if (segIntervals.isEmpty()) {
                    isFullContinuous = false
                    emitRibbonRun(runNodes, closed = false, capStart = runCapStart, capEnd = false)
                    runCapStart = false
                    continue
                }

                val a = Vec3(e0x, s0.y, e0z)
                val b = Vec3(e1x, s1.y, e1z)
                val drivewayCuts = fuelPlacements.asSequence().filter { it.roadSide == sideSign }.flatMap { station ->
                    sequenceOf(-ThrissurFuelStationSystem.DRIVEWAY_CENTER_X, ThrissurFuelStationSystem.DRIVEWAY_CENTER_X)
                        .mapNotNull { station.drivewayRange(a, b, it) }
                }.sortedBy { it.first }.toList()

                val terminalThreshold = gateAtStart && i == 1 || gateAtEnd && i == frames.lastIndex - 2
                val n0 = makeNode(s0)
                val n1 = makeNode(s1)

                for ((subStart, subEnd) in segIntervals) {
                    if (subStart > 1e-4f) {
                        isFullContinuous = false
                        emitRibbonRun(runNodes, closed = false, capStart = runCapStart, capEnd = false)
                        runCapStart = false
                    }

                    fun appendSubspan(from: Float, to: Float) {
                        if (to - from <= 1e-4f) return
                        val steps = if (terminalThreshold) 8 else 1
                        for (st in 0..steps) {
                            val u = from + (to - from) * (st.toFloat() / steps)
                            val interp = when {
                                u <= 1e-5f -> n0
                                u >= 1f - 1e-5f -> n1
                                else -> RoadPlatformConfig.interpolateNode(n0, n1, s0.distM + segSpanD * u)
                            }
                            val finalNode = if (terminalThreshold) {
                                val fraction = if (gateAtStart) u else 1f - u
                                val flatFraction = RoadPlatformConfig.TERMINAL_FOOTPATH_CROSSING_M / segSpanD.coerceAtLeast(0.1f)
                                val ramp = ((fraction - flatFraction) / (1f - flatFraction).coerceAtLeast(0.01f)).coerceIn(0f, 1f)
                                val sRamp = ramp * ramp * (3f - 2f * ramp)
                                interp.copy(kerbScale = interp.kerbScale * sRamp, islandWidthM = interp.islandWidthM * sRamp)
                            } else interp
                            appendNode(finalNode)
                        }
                    }

                    if (terminalThreshold || drivewayCuts.isNotEmpty()) {
                        isFullContinuous = false
                        var from = subStart
                        for ((cutStart, cutEnd) in drivewayCuts) {
                            val cs = cutStart.coerceIn(subStart, subEnd)
                            val ce = cutEnd.coerceIn(subStart, subEnd)
                            if (ce <= from + 1e-4f || cs >= subEnd - 1e-4f) continue
                            if (cs > from + 1e-4f) appendSubspan(from, cs)
                            emitRibbonRun(runNodes, closed = false, capStart = runCapStart, capEnd = true)
                            runCapStart = true
                            from = max(from, ce)
                        }
                        appendSubspan(from, subEnd)
                        if (drivewayCuts.isNotEmpty()) {
                            emitRibbonRun(runNodes, closed = false, capStart = runCapStart, capEnd = false)
                            runCapStart = false
                        }
                    } else {
                        appendSubspan(subStart, subEnd)
                    }

                    if (subEnd < 1f - 1e-4f) {
                        isFullContinuous = false
                        emitRibbonRun(runNodes, closed = false, capStart = runCapStart, capEnd = false)
                        runCapStart = false
                    }
                }

                if (!covered0 && !covered1 && !terminalThreshold && drivewayCuts.isEmpty() &&
                    segIntervals.size == 1 && segIntervals[0].first < 0.01f && segIntervals[0].second > 0.99f
                ) {
                    val gateClearance = BusTerminalRegistry.GATE_APRON_OVERLAP_M +
                        BusTerminalRegistry.GATE_STRAIGHT_APPROACH_M + 8f
                    if (gateAtStart && s0.distM < gateClearance ||
                        gateAtEnd && frames.last().cumulativeDist - s1.distM < gateClearance
                    ) continue

                    val availClear = min(s0.maxOutRadiusM, s1.maxOutRadiusM)
                    if (availClear < 1.10f) continue
                    val avgIslandW = (s0.islandWidthM + s1.islandWidthM) * 0.5f
                    val maxBarrierThick = ((availClear - RoadPlatformConfig.KERB_CHAMFER_M - 0.22f) * 0.5f).coerceIn(0.25f, 0.72f)
                    val islandHalfThick = max(0.45f, (RoadPlatformConfig.KERB_WIDTH_M + avgIslandW) * 0.5f).coerceAtMost(maxBarrierThick)
                    val barrierOut = RoadPlatformConfig.KERB_CHAMFER_M + islandHalfThick + 0.12f
                    if (min(terminalVergeLimit(e0x, e0z, s0.outX, s0.outZ),
                            terminalVergeLimit(e1x, e1z, s1.outX, s1.outZ)) < RoadPlatformConfig.KERB_WIDTH_M + 0.55f
                    ) continue
                    val x0 = e0x + s0.outX * barrierOut
                    val z0 = e0z + s0.outZ * barrierOut
                    val x1 = e1x + s1.outX * barrierOut
                    val z1 = e1z + s1.outZ * barrierOut
                    if (BusTerminalRegistry.isInsideAnyTerminalPlot(x0, z0, 0.55f) ||
                        BusTerminalRegistry.isInsideAnyTerminalPlot(x1, z1, 0.55f) ||
                        BusTerminalRegistry.isInsideAnyTerminalPlot((x0 + x1) * 0.5f, (z0 + z1) * 0.5f, 0.55f)
                    ) continue
                    val bmx = (x0 + x1) * 0.5f
                    val bmz = (z0 + z1) * 0.5f
                    var hitsOtherRoad = false
                    for (other in nearbyOtherRoads) {
                        val oFrames = other.frames
                        for (oi in oFrames.indices) {
                            val of = oFrames[oi]
                            val pad = of.halfWidthM + islandHalfThick + 0.35f
                            val dxm = bmx - of.pos.x
                            val dzm = bmz - of.pos.z
                            if (dxm * dxm + dzm * dzm < pad * pad) {
                                hitsOtherRoad = true
                                break
                            }
                        }
                        if (hitsOtherRoad) break
                    }
                    if (hitsOtherRoad) continue
                    barriers.add(
                        RoadsideBarrierInput(
                            x0 = x0, z0 = z0, x1 = x1, z1 = z1,
                            halfThick = islandHalfThick,
                            label = "Roadside Kerb"
                        )
                    )
                }
            }
            emitRibbonRun(runNodes, closed = road.closedLoop && isFullContinuous, capStart = runCapStart, capEnd = false)
        }
    }

    private fun interpolateEdgeSample(a: EdgeSample, b: EdgeSample, d: Float): EdgeSample {
        val t = ((d - a.distM) / (b.distM - a.distM).coerceAtLeast(1e-4f)).coerceIn(0f, 1f)
        return EdgeSample(
            a.x + (b.x - a.x) * t, a.y + (b.y - a.y) * t, a.z + (b.z - a.z) * t,
            a.outX + (b.outX - a.outX) * t, a.outZ + (b.outZ - a.outZ) * t, d,
            a.maxOutRadiusM + (b.maxOutRadiusM - a.maxOutRadiusM) * t,
            a.islandWidthM + (b.islandWidthM - a.islandWidthM) * t
        )
    }

    /**
     * Builds a watertight shared-vertex T-junction / Roundabout bellmouth:
     *  - Shares exact vertices along trunk frames `tBeforeIdx..tAfterIdx` and exact branch `bThroat` edge vertices!
     *  - Zero overlap over trunk asphalt (zero z-fighting!) and zero gaps/steps in X, Y, or Z!
     *  - Sweeps continuous curved white edge fillets, 3D kerbs, drains, footpaths/shoulders, and collision barriers
     *    around both Bezier corner flares!
     */
    private fun emitWatertightBellmouth(
        buf: DynamicFloatBuffer,
        barriers: MutableList<RoadsideBarrierInput>,
        bm: RoadJunctionBellmouth,
        trunkRoad: ThrissurOsmRoad?,
        trunkRoadAfter: ThrissurOsmRoad?,
        branchRoad: ThrissurOsmRoad,
        allRoads: List<ThrissurOsmRoad>,
        allBellmouths: List<RoadJunctionBellmouth>,
        straightEdges: Map<Pair<String, Float>, List<EdgeSample>>,
        platformSegments: MutableList<PlatformRibbonSegment>
    ) {
        val asphaltMat = packMatBias(MAT_ASPHALT, 0f)
        val paintMat = packMatBias(MAT_PAINT, -0.016f)

        // 1. Collect exact trunk carriageway edge vertices matching emitRoadCarriagewayAndMarkings & straightEdges
        val trunkEdgePts = ArrayList<Vec3>(20)
        if (trunkRoad != null && bm.tBeforeIdx >= 0 && bm.tAfterIdx >= 0) {
            if (bm.trunkRoadId == bm.trunkRoadIdAfter) {
                val tf = trunkRoad.frames
                val n = tf.size
                if (trunkRoad.closedLoop && bm.tBeforeIdx > bm.tAfterIdx) {
                    for (idx in bm.tBeforeIdx until n) {
                        trunkEdgePts.add(carriagewayEdgePt(trunkRoad, tf[idx], bm.trunkCenterSideSign))
                    }
                    for (idx in 1..bm.tAfterIdx) {
                        trunkEdgePts.add(carriagewayEdgePt(trunkRoad, tf[idx], bm.trunkCenterSideSign))
                    }
                } else {
                    val step = if (bm.tAfterIdx >= bm.tBeforeIdx) 1 else -1
                    var idx = bm.tBeforeIdx
                    while (true) {
                        trunkEdgePts.add(carriagewayEdgePt(trunkRoad, tf[idx.coerceIn(0, n - 1)], bm.trunkCenterSideSign))
                        if (idx == bm.tAfterIdx) break
                        idx += step
                    }
                }
            } else if (trunkRoadAfter != null) {
                val wf = trunkRoad.frames
                for (idx in bm.tBeforeIdx until wf.size) {
                    trunkEdgePts.add(carriagewayEdgePt(trunkRoad, wf[idx], bm.trunkBeforeSideSign))
                }
                val ef = trunkRoadAfter.frames
                for (idx in 1..bm.tAfterIdx.coerceAtMost(ef.size - 1)) {
                    trunkEdgePts.add(carriagewayEdgePt(trunkRoadAfter, ef[idx], bm.trunkAfterSideSign))
                }
            }
        }
        if (trunkEdgePts.size < 3) {
            trunkEdgePts.clear()
            trunkEdgePts.add(carriagewayEdgePt(trunkRoad, bm.tBefore, bm.trunkBeforeSideSign))
            trunkEdgePts.add(carriagewayEdgePt(trunkRoad, bm.tCenter, bm.trunkCenterSideSign))
            trunkEdgePts.add(carriagewayEdgePt(trunkRoadAfter ?: trunkRoad, bm.tAfter, bm.trunkAfterSideSign))
        }

        val tBeforeEdge = trunkEdgePts.first()
        val tAfterEdge = trunkEdgePts.last()
        val bThroat = bm.bThroat
        val bBeforeEdge = carriagewayEdgePt(branchRoad, bThroat, bm.bBeforeSign)
        val bAfterEdge = carriagewayEdgePt(branchRoad, bThroat, bm.bAfterSign)

        val trunkDirSign = if (bm.trunkRoadId == bm.trunkRoadIdAfter && !trunkRoad?.closedLoop.orFalse() && bm.tAfterIdx < bm.tBeforeIdx) -1f else 1f
        fun tangentAtJoin(owner: ThrissurOsmRoad?, index: Int, side: Float, away: Int, fallback: Vec3): Vec3 {
            val edges = owner?.let { straightEdges[it.id to side] } ?: return fallback
            val end = edges.getOrNull(index) ?: return fallback
            val stepAway = if (owner.closedLoop) {
                edges.getOrNull(Math.floorMod(index + away * 2, edges.lastIndex))
                    ?: edges.getOrNull(Math.floorMod(index + away, edges.lastIndex))
            } else {
                edges.getOrNull(index + away * 2) ?: edges.getOrNull(index + away)
            }
            val next = stepAway ?: return fallback
            val dx = end.x - next.x
            val dz = end.z - next.z
            return if (dx * dx + dz * dz < 1e-4f) fallback else Vec3(dx, 0f, dz).normalizedXZ()
        }
        val dirTBefore = tangentAtJoin(trunkRoad, bm.tBeforeIdx, bm.trunkBeforeSideSign, -trunkDirSign.toInt(),
            bm.tBefore.tangent * trunkDirSign)
        val dirTAfter = tangentAtJoin(trunkRoadAfter ?: trunkRoad, bm.tAfterIdx, bm.trunkAfterSideSign, trunkDirSign.toInt(),
            bm.tAfter.tangent * -trunkDirSign)
        val branchOutside = if (bm.isBranchStart) 1 else -1
        val dirBranchBefore = tangentAtJoin(branchRoad, bm.bThroatIdx, bm.bBeforeSign, branchOutside,
            bThroat.tangent * -branchOutside.toFloat())
        val dirBranchAfter = tangentAtJoin(branchRoad, bm.bThroatIdx, bm.bAfterSign, branchOutside,
            bThroat.tangent * -branchOutside.toFloat())

        val steps = RoadPlatformConfig.CURVE_SUBDIVS_PER_QUARTER_TURN.coerceAtLeast(24)
        val curveBefore = sampleJunctionFillet(tBeforeEdge, bBeforeEdge, steps, dirTBefore, dirBranchBefore)
        val curveAfter = sampleJunctionFillet(tAfterEdge, bAfterEdge, steps, dirTAfter, dirBranchAfter)

        // 2. Watertight Asphalt Bellmouth Polygon sharing exact trunk & branch carriageway vertices
        val polyRing = ArrayList<Vec3>(trunkEdgePts.size + steps * 2 + 4)
        fun addUniquePolyPt(p: Vec3) {
            val last = polyRing.lastOrNull()
            if (last == null || hypot(p.x - last.x, p.z - last.z) > 0.04f) {
                polyRing.add(p)
            }
        }
        for (p in trunkEdgePts) addUniquePolyPt(p)
        for (k in 1..steps) addUniquePolyPt(curveAfter[k])
        addUniquePolyPt(bThroat.pos)
        for (k in steps downTo 1) addUniquePolyPt(curveBefore[k])
        if (polyRing.size > 2 && hypot(polyRing.last().x - polyRing.first().x, polyRing.last().z - polyRing.first().z) < 0.04f) {
            polyRing.removeAt(polyRing.lastIndex)
        }

        var sumX = 0f; var sumZ = 0f
        for (p in polyRing) { sumX += p.x; sumZ += p.z }
        val invN = 1f / polyRing.size.coerceAtLeast(1)
        val midPt = Vec3(sumX * invN, ShoranurRailwaySystem.computeRoadSurfaceY(sumX * invN, sumZ * invN), sumZ * invN)

        val triangles = triangulateJunction(polyRing)
        if (triangles != null) {
            for (triangle in triangles) {
                emitJunctionTriangle(buf, polyRing[triangle[0]], polyRing[triangle[1]], polyRing[triangle[2]], asphaltMat)
            }
        } else {
            for (i in polyRing.indices) {
                emitJunctionTriangle(buf, midPt, polyRing[i], polyRing[(i + 1) % polyRing.size], asphaltMat)
            }
        }

        // 3. Sweep strictly concentric White Edge Lines + 0.15m Yellow/Black Curbs + Welded Grey Signboard Islands + Footpaths
        val inElevated = bm.centerPos.y > 0.42f && !com.bharatbussim.game.model.GhatSurface.regionalOrPalakkad(branchRoad.id)
        val cxBm = bm.centerPos.x
        val czBm = bm.centerPos.z
        val nearbyOtherRoads = allRoads.filter { other ->
            other.id != branchRoad.id &&
                other.id != trunkRoad?.id &&
                other.id != trunkRoadAfter?.id &&
                !ThrissurRoadRepository.isContinuationPair(branchRoad.id, other.id) &&
                (trunkRoad == null || !ThrissurRoadRepository.isContinuationPair(trunkRoad.id, other.id)) &&
                (trunkRoadAfter == null || !ThrissurRoadRepository.isContinuationPair(trunkRoadAfter.id, other.id)) &&
                other.frames.any { of ->
                    val dx = of.pos.x - cxBm
                    val dz = of.pos.z - czBm
                    dx * dx + dz * dz < 45f * 45f
                }
        }
        val nearbyOtherBellmouths = allBellmouths.filter { other ->
            other !== bm &&
                hypot(other.centerPos.x - cxBm, other.centerPos.z - czBm) < 42f
        }

        fun isCornerPointObstructingLane(px: Float, pz: Float, extraMarginM: Float = 0f): Boolean {
            for (other in nearbyOtherRoads) {
                for (of in other.frames) {
                    val dx = px - of.pos.x
                    val dz = pz - of.pos.z
                    val clearR = of.halfWidthM + 0.15f + extraMarginM
                    if (dx * dx + dz * dz < clearR * clearR) return true
                }
            }
            for (ob in nearbyOtherBellmouths) {
                val mx = (ob.bThroat.pos.x + ob.tCenter.pos.x) * 0.5f
                val mz = (ob.bThroat.pos.z + ob.tCenter.pos.z) * 0.5f
                val dx = px - mx
                val dz = pz - mz
                val clearR = ob.bThroat.halfWidthM + 0.35f + extraMarginM
                if (dx * dx + dz * dz < clearR * clearR) return true
            }
            if (BusTerminalRegistry.isInsideAnyTerminalPlot(px, pz, marginM = -0.10f)) return true
            return false
        }

        fun maxSafeOutwardRadiusAt(px: Float, pz: Float, ox: Float, oz: Float): Float {
            var limit = terminalVergeLimit(px, pz, ox, oz)
            for (other in nearbyOtherRoads) {
                limit = min(limit, rayClearanceAgainstRoad(px, pz, ox, oz, other, null))
            }
            return limit
        }

        val whiteLineHalfW = 0.085f
        for (isBeforeCorner in booleanArrayOf(true, false)) {
            val curve = if (isBeforeCorner) curveBefore else curveAfter
            val nPts = curve.size
            val tf = if (isBeforeCorner) bm.tBefore else bm.tAfter
            val trunkSgn = if (isBeforeCorner) bm.trunkBeforeSideSign else bm.trunkAfterSideSign
            val branchSgn = if (isBeforeCorner) bm.bBeforeSign else bm.bAfterSign
            val nStartX = tf.right.x * trunkSgn
            val nStartZ = tf.right.z * trunkSgn
            val nEndX = bThroat.right.x * branchSgn
            val nEndZ = bThroat.right.z * branchSgn

            val tOwner = if (isBeforeCorner) trunkRoad else (trunkRoadAfter ?: trunkRoad)
            val tAnchorIdx = if (isBeforeCorner) bm.tBeforeIdx else bm.tAfterIdx
            val trunkJoin = tOwner?.let { straightEdges[it.id to trunkSgn]?.getOrNull(tAnchorIdx) }
            val branchJoin = straightEdges[branchRoad.id to branchSgn]?.getOrNull(bm.bThroatIdx)

            val tIslandW = trunkJoin?.islandWidthM ?: tOwner?.let { signboardIslandWidthAt(it, tf, trunkSgn) } ?: 0f
            val bIslandW = branchJoin?.islandWidthM ?: signboardIslandWidthAt(branchRoad, bThroat, branchSgn)

            val tCurbMag = tOwner?.let { carriagewayEdgeMag(it, tf, trunkSgn) } ?: tf.halfWidthM
            val bCurbMag = carriagewayEdgeMag(branchRoad, bThroat, branchSgn)
            val tWhiteMag = abs(tOwner?.let { ThrissurLaneLayout(it).edgeOffset(tf, trunkSgn.toInt()) }
                ?: (tf.halfWidthM - 0.36f))
            val bWhiteMag = abs(ThrissurLaneLayout(branchRoad).edgeOffset(bThroat, branchSgn.toInt()))
            val tWhiteInset = (tCurbMag - tWhiteMag).coerceAtLeast(whiteLineHalfW)
            val bWhiteInset = (bCurbMag - bWhiteMag).coerceAtLeast(whiteLineHalfW)

            val rawNodes = ArrayList<RoadPlatformConfig.PlatformEdgeNode>(nPts)
            var distAcc = tf.cumulativeDist
            for (k in 0 until nPts) {
                val p = curve[k]
                if (k > 0) distAcc += hypot(p.x - curve[k - 1].x, p.z - curve[k - 1].z)
                val u = k.toFloat() / (nPts - 1).coerceAtLeast(1)
                val rx = nStartX * (1f - u) + nEndX * u
                val rz = nStartZ * (1f - u) + nEndZ * u
                val rLen = hypot(rx, rz).coerceAtLeast(1e-4f)
                val refOutX = rx / rLen
                val refOutZ = rz / rLen

                val ox: Float
                val oz: Float
                if (k == 0) {
                    ox = nStartX; oz = nStartZ
                } else if (k == nPts - 1) {
                    ox = nEndX; oz = nEndZ
                } else {
                    val pPrev = curve[k - 1]
                    val pNext = curve[k + 1]
                    val tx = pNext.x - pPrev.x
                    val tz = pNext.z - pPrev.z
                    val tLen = hypot(tx, tz).coerceAtLeast(1e-4f)
                    var gx = tz / tLen
                    var gz = -tx / tLen
                    if (gx * refOutX + gz * refOutZ < 0f) { gx = -gx; gz = -gz }
                    val bx = gx * 0.85f + refOutX * 0.15f
                    val bz = gz * 0.85f + refOutZ * 0.15f
                    val bLen = hypot(bx, bz).coerceAtLeast(1e-4f)
                    ox = bx / bLen
                    oz = bz / bLen
                }
                val roadLimit = when (k) {
                    0 -> min(maxSafeOutwardRadiusAt(p.x, p.z, ox, oz), trunkJoin?.maxOutRadiusM ?: 999f)
                    nPts - 1 -> min(maxSafeOutwardRadiusAt(p.x, p.z, ox, oz), branchJoin?.maxOutRadiusM ?: 999f)
                    else -> maxSafeOutwardRadiusAt(p.x, p.z, ox, oz)
                }
                val kScale = if (inElevated) 0f else bridgeFadeScale(branchRoad.id, p.x, p.y, p.z)
                val islW = (tIslandW * (1f - u) + bIslandW * u) * kScale
                rawNodes.add(
                    RoadPlatformConfig.PlatformEdgeNode(
                        x = p.x, y = p.y, z = p.z,
                        outX = ox, outZ = oz,
                        distM = distAcc,
                        externalClearR = roadLimit,
                        kerbScale = kScale,
                        islandWidthM = islW
                    )
                )
            }

            val runNodes = ArrayList<RoadPlatformConfig.PlatformEdgeNode>(nPts)
            var runStartsMidCurve = false
            fun flushCornerRun(endsMidCurve: Boolean) {
                if (!inElevated && runNodes.size >= 2) {
                    platformSegments.add(
                        PlatformRibbonSegment(
                            nodes = ArrayList(runNodes),
                            closed = false,
                            capStart = runStartsMidCurve,
                            capEnd = endsMidCurve,
                            clampToTerminalVerge = true
                        )
                    )
                }
                runNodes.clear()
            }

            for (k in 0 until nPts - 1) {
                val s0 = rawNodes[k]
                val s1 = rawNodes[k + 1]
                val midX = (s0.x + s1.x) * 0.5f
                val midZ = (s0.z + s1.z) * 0.5f
                if (isCornerPointObstructingLane(s0.x, s0.z) ||
                    isCornerPointObstructingLane(midX, midZ) ||
                    isCornerPointObstructingLane(s1.x, s1.z)
                ) {
                    flushCornerRun(endsMidCurve = true)
                    runStartsMidCurve = true
                    continue
                }
                if (runNodes.isEmpty()) runNodes.add(s0)
                runNodes.add(s1)

                val u0 = k.toFloat() / (nPts - 1).coerceAtLeast(1)
                val u1 = (k + 1).toFloat() / (nPts - 1).coerceAtLeast(1)
                val inCenter0 = tWhiteInset * (1f - u0) + bWhiteInset * u0
                val inCenter1 = tWhiteInset * (1f - u1) + bWhiteInset * u1
                val wOut0 = inCenter0 - whiteLineHalfW
                val wIn0 = inCenter0 + whiteLineHalfW
                val wOut1 = inCenter1 - whiteLineHalfW
                val wIn1 = inCenter1 + whiteLineHalfW

                val wx0a = s0.x - s0.outX * wIn0; val wz0a = s0.z - s0.outZ * wIn0
                val wx0b = s0.x - s0.outX * wOut0; val wz0b = s0.z - s0.outZ * wOut0
                val wx1b = s1.x - s1.outX * wOut1; val wz1b = s1.z - s1.outZ * wOut1
                val wx1a = s1.x - s1.outX * wIn1; val wz1a = s1.z - s1.outZ * wIn1
                if (!isCornerPointObstructingLane((wx0a + wx1b) * 0.5f, (wz0a + wz1b) * 0.5f)) {
                    buf.emitQuad(
                        wx0a, s0.y + 0.010f, wz0a, 0f, s0.distM,
                        wx0b, s0.y + 0.010f, wz0b, 1f, s0.distM,
                        wx1b, s1.y + 0.010f, wz1b, 1f, s1.distM,
                        wx1a, s1.y + 0.010f, wz1a, 0f, s1.distM,
                        0f, 1f, 0f, PAINT_WHITE_R, PAINT_WHITE_G, PAINT_WHITE_B, paintMat
                    )
                }

                val bOut = RoadPlatformConfig.KERB_WIDTH_M + 0.48f
                val bx0 = s0.x + s0.outX * bOut
                val bz0 = s0.z + s0.outZ * bOut
                val bx1 = s1.x + s1.outX * bOut
                val bz1 = s1.z + s1.outZ * bOut
                if (!isCornerPointObstructingLane(bx0, bz0, extraMarginM = 0.55f) &&
                    !isCornerPointObstructingLane((bx0 + bx1) * 0.5f, (bz0 + bz1) * 0.5f, extraMarginM = 0.55f) &&
                    !isCornerPointObstructingLane(bx1, bz1, extraMarginM = 0.55f)
                ) {
                    barriers.add(
                        RoadsideBarrierInput(
                            x0 = bx0, z0 = bz0,
                            x1 = bx1, z1 = bz1,
                            halfThick = 0.55f,
                            label = "Junction Corner Kerb"
                        )
                    )
                }
            }
            flushCornerRun(endsMidCurve = false)
        }
    }

    /**
     * Seals every true open road terminus with a semi-circular turnaround apron, continuous kerb wrap,
     * shoulder skirt, and solid containment barrier so there are zero raw open road cuts and the bus
     * can cleanly turn around without leaving the road corridor.
     */
    private fun emitSealedRoadEndCap(
        buf: DynamicFloatBuffer,
        barriers: MutableList<RoadsideBarrierInput>,
        cap: RoadEndCap,
        roads: List<ThrissurOsmRoad>,
        bellmouths: List<RoadJunctionBellmouth>,
        platformSegments: MutableList<PlatformRibbonSegment>
    ) {
        val f = cap.frame
        val hw = f.halfWidthM
        val out = cap.outwardDir
        // Compute right vector perpendicular to outwardDir so arc sweeps smoothly from -hw to +hw
        val perpX = out.z
        val perpZ = -out.x
        val cx = f.pos.x
        val cy = f.pos.y
        val cz = f.pos.z

        val asphaltMat = packMatBias(MAT_ASPHALT, 0f)
        val paintMat = packMatBias(MAT_PAINT, -0.016f)
        val kerbMat = packMatBias(MAT_KERB, -0.002f)
        val footpathMat = packMatBias(MAT_FOOTPATH, -0.001f)
        val lateriteMat = packMatBias(MAT_LATERITE_SHOULDER, 0.002f)

        if (BusTerminalRegistry.isTerminalGateEndCap(cap.roadId, cap.isStart)) return

        val capRoad = roads.firstOrNull { it.id == cap.roadId }
        val outerHw = if (capRoad != null) carriagewayEdgeMag(capRoad, f, 1f) else hw
        val capIslandW = if (capRoad != null) signboardIslandWidthAt(capRoad, f, 1f) else 0f
        val whiteInsetM = if (capRoad != null) {
            (outerHw - com.bharatbussim.game.model.RoadBoardStripConfig.whiteEdgeLineMagM(capRoad, f, 1f)).coerceAtLeast(0.085f)
        } else {
            0.36f
        }

        val segs = RoadPlatformConfig.CURVE_SUBDIVS_PER_QUARTER_TURN.coerceAtLeast(24) * 2
        val depth = outerHw.coerceIn(6.0f, 12.5f)

        val nearbyRoads = roads.filter { other ->
            other.id != cap.roadId && other.frames.any { of ->
                val dx = of.pos.x - cx
                val dz = of.pos.z - cz
                dx * dx + dz * dz < (depth + outerHw + 24f) * (depth + outerHw + 24f)
            }
        }
        val nearbyBellmouths = bellmouths.filter { bm ->
            val dx = bm.tCenter.pos.x - cx
            val dz = bm.tCenter.pos.z - cz
            dx * dx + dz * dz < (depth + outerHw + 28f) * (depth + outerHw + 28f)
        }

        fun isArcPointCrossingBranch(px: Float, pz: Float): Boolean {
            for (other in nearbyRoads) {
                for (of in other.frames) {
                    val dx = px - of.pos.x
                    val dz = pz - of.pos.z
                    val clearR = of.halfWidthM + 1.8f
                    if (dx * dx + dz * dz < clearR * clearR) return true
                }
            }
            for (bm in nearbyBellmouths) {
                val mx = (bm.bThroat.pos.x + bm.tCenter.pos.x) * 0.5f
                val mz = (bm.bThroat.pos.z + bm.tCenter.pos.z) * 0.5f
                val dx = px - mx
                val dz = pz - mz
                val clearR = bm.bThroat.halfWidthM + 3.5f
                if (dx * dx + dz * dz < clearR * clearR) return true
            }
            return false
        }

        val arcPts = ArrayList<EdgeSample>(segs + 1)
        var distAcc = f.cumulativeDist
        for (k in 0..segs) {
            val ang = -PI.toFloat() * 0.5f + (k.toFloat() / segs) * PI.toFloat()
            val sa = sin(ang)
            val ca = cos(ang)
            val px = cx + perpX * (sa * outerHw) + out.x * (ca * depth)
            val pz = cz + perpZ * (sa * outerHw) + out.z * (ca * depth)
            val py = ShoranurRailwaySystem.computeRoadSurfaceY(px, pz)
            val ox = perpX * (sa / outerHw.coerceAtLeast(1f)) + out.x * (ca / depth.coerceAtLeast(1f))
            val oz = perpZ * (sa / outerHw.coerceAtLeast(1f)) + out.z * (ca / depth.coerceAtLeast(1f))
            val oLen = hypot(ox, oz).coerceAtLeast(1e-4f)
            if (k > 0) distAcc += hypot(px - arcPts[k - 1].x, pz - arcPts[k - 1].z)
            arcPts.add(EdgeSample(px, py, pz, ox / oLen, oz / oLen, distAcc, islandWidthM = capIslandW))
        }

        val capRun = ArrayList<RoadPlatformConfig.PlatformEdgeNode>(segs + 1)
        var capStartsMidArc = false
        fun flushCapRun(endsMidArc: Boolean) {
            if (capRun.size >= 2) {
                platformSegments.add(
                    PlatformRibbonSegment(
                        nodes = ArrayList(capRun),
                        closed = false,
                        capStart = capStartsMidArc,
                        capEnd = endsMidArc,
                        clampToTerminalVerge = true
                    )
                )
            }
            capRun.clear()
        }

        for (k in 0 until segs) {
            val a = arcPts[k]
            val b = arcPts[k + 1]
            buf.emitTri(
                cx, cy, cz, 0f, f.cumulativeDist,
                a.x, a.y, a.z, 0.32f, a.distM,
                b.x, b.y, b.z, 0.32f, b.distM,
                0f, 1f, 0f, ASPHALT_R, ASPHALT_G, ASPHALT_B, asphaltMat
            )

            val midX = (a.x + b.x) * 0.5f
            val midZ = (a.z + b.z) * 0.5f
            if (isArcPointCrossingBranch(a.x, a.z) ||
                isArcPointCrossingBranch(midX, midZ) ||
                isArcPointCrossingBranch(b.x, b.z)
            ) {
                flushCapRun(endsMidArc = true)
                capStartsMidArc = true
                continue
            }

            if (capRun.isEmpty()) {
                capRun.add(
                    RoadPlatformConfig.PlatformEdgeNode(
                        a.x, a.y, a.z, a.outX, a.outZ, a.distM,
                        terminalVergeLimit(a.x, a.z, a.outX, a.outZ),
                        islandWidthM = a.islandWidthM
                    )
                )
            }
            capRun.add(
                RoadPlatformConfig.PlatformEdgeNode(
                    b.x, b.y, b.z, b.outX, b.outZ, b.distM,
                    terminalVergeLimit(b.x, b.z, b.outX, b.outZ),
                    islandWidthM = b.islandWidthM
                )
            )

            val wIn0 = whiteInsetM - 0.085f
            val wIn1 = whiteInsetM + 0.085f
            buf.emitQuad(
                a.x - a.outX * wIn0, a.y + 0.010f, a.z - a.outZ * wIn0, 0f, a.distM,
                a.x - a.outX * wIn1, a.y + 0.010f, a.z - a.outZ * wIn1, 1f, a.distM,
                b.x - b.outX * wIn1, b.y + 0.010f, b.z - b.outZ * wIn1, 1f, b.distM,
                b.x - b.outX * wIn0, b.y + 0.010f, b.z - b.outZ * wIn0, 0f, b.distM,
                0f, 1f, 0f, PAINT_WHITE_R, PAINT_WHITE_G, PAINT_WHITE_B, paintMat
            )

            barriers.add(
                RoadsideBarrierInput(
                    x0 = a.x + a.outX * (RoadPlatformConfig.KERB_WIDTH_M + 0.48f),
                    z0 = a.z + a.outZ * (RoadPlatformConfig.KERB_WIDTH_M + 0.48f),
                    x1 = b.x + b.outX * (RoadPlatformConfig.KERB_WIDTH_M + 0.48f),
                    z1 = b.z + b.outZ * (RoadPlatformConfig.KERB_WIDTH_M + 0.48f),
                    halfThick = 0.55f,
                    label = "Road Terminus Kerb"
                )
            )
        }
        flushCapRun(endsMidArc = false)

        if (hw >= 7.5f && nearbyRoads.isEmpty()) {
            // Single closed smooth circular island: 0.15m chamfered yellow/black curb -> paved border -> inset grass
            val islR = (hw - 4.4f).coerceIn(1.4f, 4.8f)
            val kcR = (islR - RoadPlatformConfig.KERB_CHAMFER_M).coerceAtLeast(0.4f)
            val kwR = (islR - RoadPlatformConfig.KERB_WIDTH_M).coerceAtLeast(0.35f)
            val grassR = (kwR - 0.35f).coerceAtLeast(0.25f)
            val islCx = cx + out.x * (depth * 0.38f)
            val islCz = cz + out.z * (depth * 0.38f)
            val islY = cy + RoadPlatformConfig.KERB_RISE_M
            val grassY = islY + 0.008f
            val plazaGrassMat = packMatBias(MAT_PLAZA, -0.004f)
            val islSegs = 96
            val arcPerSeg = (2f * PI.toFloat() * islR) / islSegs
            for (k in 0 until islSegs) {
                val a0 = (k.toFloat() / islSegs) * 2f * PI.toFloat()
                val a1 = ((k + 1).toFloat() / islSegs) * 2f * PI.toFloat()
                val c0 = cos(a0); val s0 = sin(a0)
                val c1 = cos(a1); val s1 = sin(a1)
                val x0 = islCx + c0 * islR; val z0 = islCz + s0 * islR
                val x1 = islCx + c1 * islR; val z1 = islCz + s1 * islR
                val kcx0 = islCx + c0 * kcR; val kcz0 = islCz + s0 * kcR
                val kcx1 = islCx + c1 * kcR; val kcz1 = islCz + s1 * kcR
                val kwx0 = islCx + c0 * kwR; val kwz0 = islCz + s0 * kwR
                val kwx1 = islCx + c1 * kwR; val kwz1 = islCz + s1 * kwR
                val gx0 = islCx + c0 * grassR; val gz0 = islCz + s0 * grassR
                val gx1 = islCx + c1 * grassR; val gz1 = islCz + s1 * grassR
                val v0 = k * arcPerSeg; val v1 = (k + 1) * arcPerSeg
                val isYellow = (kotlin.math.floor((v0 + v1) * 0.5f / RoadPlatformConfig.KERB_STRIPE_PITCH_M).toInt() and 1) == 0
                val kr = if (isYellow) KERB_YELLOW_R else KERB_BLACK_R
                val kg = if (isYellow) KERB_YELLOW_G else KERB_BLACK_G
                val kb = if (isYellow) KERB_YELLOW_B else KERB_BLACK_B
                // Smooth chamfered yellow/black curb riser + top face (zero exposed vertical walls)
                buf.emitSmoothNormalQuad(
                    x0, cy, z0, c0 * 0.949f, 0.316f, s0 * 0.949f, 0f, v0,
                    x1, cy, z1, c1 * 0.949f, 0.316f, s1 * 0.949f, 0f, v1,
                    kcx1, islY, kcz1, c1 * 0.949f, 0.316f, s1 * 0.949f, 0.35f, v1,
                    kcx0, islY, kcz0, c0 * 0.949f, 0.316f, s0 * 0.949f, 0.35f, v0,
                    kr, kg, kb, kerbMat
                )
                buf.emitQuad(
                    kcx0, islY, kcz0, 0.35f, v0,
                    kcx1, islY, kcz1, 0.35f, v1,
                    kwx1, islY, kwz1, 1.0f, v1,
                    kwx0, islY, kwz0, 1.0f, v0,
                    0f, 1f, 0f, kr, kg, kb, kerbMat
                )
                // Concentric paved border ring + non-coplanar inset grass disc
                buf.emitQuad(
                    kwx0, islY, kwz0, 0f, v0,
                    kwx1, islY, kwz1, 0f, v1,
                    gx1, islY, gz1, 1f, v1,
                    gx0, islY, gz0, 1f, v0,
                    0f, 1f, 0f, RoadPlatformConfig.FOOTPATH_R, RoadPlatformConfig.FOOTPATH_G, RoadPlatformConfig.FOOTPATH_B, footpathMat
                )
                buf.emitTri(
                    islCx, grassY, islCz, 0.5f, 0.5f,
                    gx0, grassY, gz0, 0f, 1f,
                    gx1, grassY, gz1, 1f, 1f,
                    0f, 1f, 0f, 0.22f, 0.44f, 0.14f, plazaGrassMat
                )
            }
        }

        // 6. Low-LOD 2.2 km Outskirts Highway Continuation beyond true map-boundary terminations (never on Peechi Dam terminal!)
        val isMapBoundaryEnd =
            (cap.roadId == "ROAD_NH544_KUTHIRAN_EAST_PALAKKAD" && !cap.isStart) ||
                (cap.roadId == "ROAD_NH544_PALIYEKKARA_TO_CHALAKUDY" && !cap.isStart) ||
                (cap.roadId == "ROAD_NH66_CHAVAKKAD_TO_TRIPRAYAR" && cap.isStart) ||
                (cap.roadId == "ROAD_NH66_TRIPRAYAR_TO_KOTTAPURAM" && !cap.isStart) ||
                (cap.roadId == "ROAD_THRISSUR_TO_SHORANUR" && !cap.isStart) ||
                (cap.roadId == "ROAD_SAKTHAN_TO_OLLUR" && !cap.isStart)
        if (isMapBoundaryEnd) {
            // Road-work / check-post diversion chevron barricade boards positioned cleanly past the end-cap platform
            val outStart = depth + RoadPlatformConfig.TOTAL_WITH_ISLAND_M + 0.35f
            val bY0 = cy + 0.15f
            val bY1 = cy + 1.15f
            val barZ = outStart + 0.20f
            val barHalfW = (hw * 0.72f).coerceIn(3.5f, 9.5f)
            val barSegs = 6
            for (bIdx in 0 until barSegs) {
                val u0 = -1f + (2f * bIdx) / barSegs
                val u1 = -1f + (2f * (bIdx + 1)) / barSegs
                val bx0 = cx + out.x * barZ + perpX * (u0 * barHalfW)
                val bz0 = cz + out.z * barZ + perpZ * (u0 * barHalfW)
                val bx1 = cx + out.x * barZ + perpX * (u1 * barHalfW)
                val bz1 = cz + out.z * barZ + perpZ * (u1 * barHalfW)
                val isYellow = (bIdx and 1) == 0
                val br = if (isYellow) KERB_YELLOW_R else KERB_BLACK_R
                val bg = if (isYellow) KERB_YELLOW_G else KERB_BLACK_G
                val bb = if (isYellow) KERB_YELLOW_B else KERB_BLACK_B
                buf.emitQuad(
                    bx0, bY0, bz0, 0f, 0f,
                    bx1, bY0, bz1, 1f, 0f,
                    bx1, bY1, bz1, 1f, 1f,
                    bx0, bY1, bz0, 0f, 1f,
                    -out.x, 0f, -out.z, br, bg, bb, kerbMat
                )
            }

            // Simplified 2,200m low-LOD outskirts road strip curving gently into distant hills/fog (18 segments = minimal GPU cost)
            val extLenM = 2200.0f
            val extSteps = 18
            val curveLateralM = 165.0f * (if ((cap.roadId.hashCode() and 1) == 0) 1f else -1f)
            var prevEx = cx + out.x * outStart
            var prevEz = cz + out.z * outStart
            var prevEy = cy
            var prevRx = perpX
            var prevRz = perpZ
            var prevDist = f.cumulativeDist + outStart
            for (s in 1..extSteps) {
                val t = s.toFloat() / extSteps
                val along = outStart + extLenM * t
                val latShift = curveLateralM * (t * t)
                val curEx = cx + out.x * along + perpX * latShift
                val curEz = cz + out.z * along + perpZ * latShift
                val curEy = cy - 0.02f * t
                val dEx = curEx - prevEx
                val dEz = curEz - prevEz
                val segL = hypot(dEx, dEz).coerceAtLeast(1e-3f)
                val curRx = dEz / segL
                val curRz = -dEx / segL
                val curDist = prevDist + segL

                // Low-LOD asphalt strip
                buf.emitQuad(
                    prevEx - prevRx * hw, prevEy, prevEz - prevRz * hw, -0.35f, prevDist,
                    prevEx + prevRx * hw, prevEy, prevEz + prevRz * hw, 0.35f, prevDist,
                    curEx + curRx * hw, curEy, curEz + curRz * hw, 0.35f, curDist,
                    curEx - curRx * hw, curEy, curEz - curRz * hw, -0.35f, curDist,
                    0f, 1f, 0f, ASPHALT_R, ASPHALT_G, ASPHALT_B, asphaltMat
                )
                // Solid white outer edge lines
                val eIn = (hw - 0.45f).coerceAtLeast(2.0f)
                for (side in floatArrayOf(-1f, 1f)) {
                    val l0 = side * (eIn - 0.08f); val l1 = side * (eIn + 0.08f)
                    buf.emitQuad(
                        prevEx + prevRx * l0, prevEy + 0.010f, prevEz + prevRz * l0, 0f, prevDist,
                        prevEx + prevRx * l1, prevEy + 0.010f, prevEz + prevRz * l1, 1f, prevDist,
                        curEx + curRx * l1, curEy + 0.010f, curEz + curRz * l1, 1f, curDist,
                        curEx + curRx * l0, curEy + 0.010f, curEz + curRz * l0, 0f, curDist,
                        0f, 1f, 0f, PAINT_WHITE_R, PAINT_WHITE_G, PAINT_WHITE_B, paintMat
                    )
                    // Graded shoulder verge
                    val sh0 = side * hw
                    val sh1 = side * (hw + 2.4f)
                    buf.emitAutoNormalQuad(
                        prevEx + prevRx * min(sh0, sh1), prevEy, prevEz + prevRz * min(sh0, sh1), 0f, prevDist,
                        prevEx + prevRx * max(sh0, sh1), prevEy - 0.12f, prevEz + prevRz * max(sh0, sh1), 1f, prevDist,
                        curEx + curRx * max(sh0, sh1), curEy - 0.12f, curEz + curRz * max(sh0, sh1), 1f, curDist,
                        curEx + curRx * min(sh0, sh1), curEy, curEz + curRz * min(sh0, sh1), 0f, curDist,
                        LATERITE_R * 0.85f, LATERITE_G * 0.85f, LATERITE_B * 0.85f, lateriteMat
                    )
                }

                prevEx = curEx; prevEz = curEz; prevEy = curEy
                prevRx = curRx; prevRz = curRz; prevDist = curDist
            }
        }
    }

    /**
     * Emits crisp white pedestrian zebra crossings at ALL 8 Swaraj Round mouths AND major urban/highway
     * junction approaches, plus painted white directional lane arrows on junction approaches.
     */
    private fun junctionCrossingFrames(
        roadById: Map<String, ThrissurOsmRoad>,
        bellmouths: List<RoadJunctionBellmouth>
    ): Map<String, List<RoadFrame>> {
        val crossings = HashMap<String, MutableList<RoadFrame>>()
        for (bm in bellmouths) {
            val road = roadById[bm.branchRoadId] ?: continue
            val frames = road.frames
            val direction = if (bm.isBranchStart) 1 else -1
            val index = if (BusTerminalRegistry.isTerminalAccessRoad(road.id)) {
                if (bm.isBranchStart || !BusTerminalRegistry.isTerminalExitRoad(road.id)) continue
                bm.bThroatIdx
            } else {
                if (frames.size < 8 || bm.bThroatIdx !in frames.indices) continue
                stepFramesByDist(frames, bm.bThroatIdx, direction, 4.5f)
            }
            val frame = frames.getOrNull(index) ?: continue
            val terminalExit = BusTerminalRegistry.isTerminalExitRoad(road.id)
            val clearTerminalExit = terminalExit && frame.cumulativeDist >= BusTerminalRegistry.GATE_APRON_OVERLAP_M + 4f
            if ((clearTerminalExit || !terminalExit && frame.halfWidthM >= 4.4f) && frame.pos.y < 0.40f) {
                crossings.getOrPut(road.id) { ArrayList() }.add(frame)
            }
        }
        return crossings
    }

    private fun emitJunctionZebraCrossingsAndArrows(
        buf: DynamicFloatBuffer,
        roadById: Map<String, ThrissurOsmRoad>,
        bellmouths: List<RoadJunctionBellmouth>
    ) {
        val paintMat = packMatBias(MAT_PAINT, -0.015f)
        for (bm in bellmouths) {
            val branch = roadById[bm.branchRoadId] ?: continue
            val frames = branch.frames
            if (BusTerminalRegistry.isTerminalAccessRoad(branch.id)) {
                if (BusTerminalRegistry.isTerminalExitRoad(branch.id) && !bm.isBranchStart) {
                    val approach = frames[bm.bThroatIdx.coerceIn(0, frames.lastIndex)]
                    if (approach.cumulativeDist >= BusTerminalRegistry.GATE_APRON_OVERLAP_M + 4f) {
                        emitZebraCrossingAtFrame(buf, approach, paintMat, intoJunctionSign = +1f, isOneWay = true)
                    }
                }
                continue
            }
            if (frames.size < 8 || bm.bThroatIdx < 0) continue

            val dir = if (bm.isBranchStart) +1 else -1
            val intoJunctionSign = if (bm.isBranchStart) -1f else +1f
            val isOneWayBranch = branch.lanes == 1 || branch.id == "ROAD_SAKTHAN_STAND_ENTRY"
            // Place zebra crossing ~4.5m back from throat on every major urban/roundabout branch
            val zebraFrameIdx = stepFramesByDist(frames, bm.bThroatIdx, dir, 4.5f)
            val zf = frames[zebraFrameIdx]
            if (zf.halfWidthM >= 4.4f && zf.pos.y < 0.40f) {
                emitZebraCrossingAtFrame(buf, zf, paintMat, intoJunctionSign = intoJunctionSign, isOneWay = isOneWayBranch)
            }

            // Place crisp white directional lane arrows ~16m and ~28m back from throat on major roads
            val arrowDist1 = 16.0f
            val arrowIdx = stepFramesByDist(frames, bm.bThroatIdx, dir, arrowDist1)
            if (abs(arrowIdx - bm.bThroatIdx) >= 2 && frames[arrowIdx].pos.y < 0.40f) {
                val af = frames[arrowIdx]
                // A short access road can run out of frames before reaching the requested arrow distance.
                if (BusTerminalRegistry.isTerminalExitRoad(branch.id) &&
                    af.cumulativeDist < BusTerminalRegistry.GATE_APRON_OVERLAP_M + 6f
                ) continue
                // Approach direction INTO the junction is (-dir * tangent)
                val layout = ThrissurLaneLayout(branch)
                val approachDirection = -dir
                if (layout.oneWayDirection != 0 && layout.oneWayDirection != approachDirection) continue
                val intoDir = af.tangent * approachDirection.toFloat()
                val intoRight = af.right * approachDirection.toFloat()
                val laneLat = layout.laneCenter(af, approachDirection, layout.lanesPerDirection - 1)
                val arrowCenter = af.pos + af.right * laneLat
                emitDirectionalLaneArrow(buf, arrowCenter, intoDir, intoRight, paintMat)
            }
        }
    }

    private fun emitZebraCrossingAtFrame(
        buf: DynamicFloatBuffer,
        f: RoadFrame,
        paintMat: Float,
        intoJunctionSign: Float = +1f,
        isOneWay: Boolean = false
    ) {
        // Strictly orthonormal tangent & perpendicular right vector in XZ so zebra stripes
        // and stop lines are always exactly 90 degrees perpendicular to the lane direction.
        val tLen = hypot(f.tangent.x, f.tangent.z).coerceAtLeast(1e-4f)
        val tx = f.tangent.x / tLen
        val tz = f.tangent.z / tLen
        var rx = tz
        var rz = -tx
        if (rx * f.right.x + rz * f.right.z < 0f) {
            rx = -rx; rz = -rz
        }

        val stripeLen = 3.2f
        val halfLen = stripeLen * 0.5f
        val stripeW = 0.48f
        val pitch = 1.04f
        val usableHalfW = (f.halfWidthM - 1.10f).coerceAtLeast(1.8f)
        var lat = -usableHalfW + stripeW * 0.5f
        while (lat <= usableHalfW - stripeW * 0.5f) {
            if (f.medianHalfWidthM > 0.25f && abs(lat) < f.medianHalfWidthM + 0.35f) {
                lat += pitch
                continue
            }
            val l0 = lat - stripeW * 0.5f
            val l1 = lat + stripeW * 0.5f
            val x0 = f.pos.x - tx * halfLen + rx * l0
            val z0 = f.pos.z - tz * halfLen + rz * l0
            val x1 = f.pos.x - tx * halfLen + rx * l1
            val z1 = f.pos.z - tz * halfLen + rz * l1
            val x2 = f.pos.x + tx * halfLen + rx * l1
            val z2 = f.pos.z + tz * halfLen + rz * l1
            val x3 = f.pos.x + tx * halfLen + rx * l0
            val z3 = f.pos.z + tz * halfLen + rz * l0
            val y = f.pos.y + 0.014f
            buf.emitQuad(
                x0, y, z0, 0f, 0f,
                x1, y, z1, 1f, 0f,
                x2, y, z2, 1f, 1f,
                x3, y, z3, 0f, 1f,
                0f, 1f, 0f, PAINT_WHITE_R, PAINT_WHITE_G, PAINT_WHITE_B, paintMat
            )
            lat += pitch
        }

        // Bold crisp stop line bar 1.0m back from zebra on the APPROACHING side (Indian LHT)
        val stopOff = halfLen + 0.95f
        val sw = 0.44f
        val backTx = -tx * intoJunctionSign
        val backTz = -tz * intoJunctionSign
        val medClear = if (f.medianHalfWidthM > 0.25f) f.medianHalfWidthM + 0.30f else 0.15f
        val latStart: Float
        val latEnd: Float
        if (isOneWay) {
            latStart = -usableHalfW
            latEnd = usableHalfW
        } else if (intoJunctionSign >= 0f) {
            latStart = -usableHalfW
            latEnd = -medClear
        } else {
            latStart = medClear
            latEnd = usableHalfW
        }
        val sx0 = f.pos.x + backTx * (stopOff + sw) + rx * latStart
        val sz0 = f.pos.z + backTz * (stopOff + sw) + rz * latStart
        val sx1 = f.pos.x + backTx * (stopOff + sw) + rx * latEnd
        val sz1 = f.pos.z + backTz * (stopOff + sw) + rz * latEnd
        val sx2 = f.pos.x + backTx * stopOff + rx * latEnd
        val sz2 = f.pos.z + backTz * stopOff + rz * latEnd
        val sx3 = f.pos.x + backTx * stopOff + rx * latStart
        val sz3 = f.pos.z + backTz * stopOff + rz * latStart
        val y = f.pos.y + 0.014f
        buf.emitQuad(
            sx0, y, sz0, 0f, 0f,
            sx1, y, sz1, 0f, 1f,
            sx2, y, sz2, 1f, 1f,
            sx3, y, sz3, 1f, 0f,
            0f, 1f, 0f, PAINT_WHITE_R, PAINT_WHITE_G, PAINT_WHITE_B, paintMat
        )
    }

    private fun emitDirectionalLaneArrow(
        buf: DynamicFloatBuffer,
        center: Vec3,
        fwd: Vec3,
        right: Vec3,
        paintMat: Float
    ) {
        val y = center.y + 0.014f
        // Stem: 3.0m long x 0.36m wide
        val stemBack = -1.6f
        val stemFront = 0.7f
        val stemHW = 0.18f
        fun p(lx: Float, lz: Float) = Vec3(center.x + right.x * lx + fwd.x * lz, y, center.z + right.z * lx + fwd.z * lz)
        val s0 = p(-stemHW, stemBack); val s1 = p(stemHW, stemBack)
        val s2 = p(stemHW, stemFront); val s3 = p(-stemHW, stemFront)
        buf.emitQuad(
            s0.x, y, s0.z, 0f, 0f,
            s1.x, y, s1.z, 1f, 0f,
            s2.x, y, s2.z, 1f, 1f,
            s3.x, y, s3.z, 0f, 1f,
            0f, 1f, 0f, PAINT_WHITE_R, PAINT_WHITE_G, PAINT_WHITE_B, paintMat
        )
        // Arrowhead triangle: base 1.15m wide at stemFront, tip at +2.15m
        val hL = p(-0.58f, stemFront)
        val hR = p(0.58f, stemFront)
        val hTip = p(0f, 2.15f)
        buf.emitTri(
            hL.x, y, hL.z, 0f, 0f,
            hR.x, y, hR.z, 1f, 0f,
            hTip.x, y, hTip.z, 0.5f, 1f,
            0f, 1f, 0f, PAINT_WHITE_R, PAINT_WHITE_G, PAINT_WHITE_B, paintMat
        )
    }

    /**
     * Emits realistic Kerala 3D painted yellow-and-black speed breakers (rumble humps)
     * ~24m ahead of town junctions and urban pedestrian approaches (never on bridges/tunnels/tolls).
     */
    private fun emitApproachSpeedBreakers(
        buf: DynamicFloatBuffer,
        roads: List<ThrissurOsmRoad>,
        bellmouths: List<RoadJunctionBellmouth>
    ) {
        val sbMat = packMatBias(MAT_SPEED_BREAKER, -0.010f)
        val roadById = roads.associateBy { it.id }

        for (bm in bellmouths) {
            val branch = roadById[bm.branchRoadId] ?: continue
            if (branch.roadType == "national_highway") continue // No speed humps on expressway lanes
            val frames = branch.frames
            if (frames.size < 10 || bm.bThroatIdx < 0) continue

            val dir = if (bm.isBranchStart) +1 else -1
            val idx = stepFramesByDist(frames, bm.bThroatIdx, dir, 24.0f)
            if (idx <= 2 || idx >= frames.size - 3) continue
            val f = frames[idx]
            if (f.pos.y > 0.35f || f.leftEdgeCovered || f.rightEdgeCovered) continue

            val halfW = (f.halfWidthM - 0.35f).coerceAtLeast(2.4f)
            val humpHalfL = 0.85f
            val humpH = 0.075f

            // Two-slope raised trapezoidal speed breaker profile across full carriageway width
            val stripeCount = max(4, (halfW * 2f / 0.85f).toInt())
            val stripeW = (halfW * 2f) / stripeCount
            for (s in 0 until stripeCount) {
                val lat0 = -halfW + s * stripeW
                val lat1 = lat0 + stripeW
                val isYellow = (s and 1) == 0
                val r = if (isYellow) KERB_YELLOW_R else KERB_BLACK_R
                val g = if (isYellow) KERB_YELLOW_G else KERB_BLACK_G
                val b = if (isYellow) KERB_YELLOW_B else KERB_BLACK_B

                fun pt(lat: Float, lon: Float, dy: Float) = Vec3(
                    f.pos.x + f.right.x * lat + f.tangent.x * lon,
                    f.pos.y + dy,
                    f.pos.z + f.right.z * lat + f.tangent.z * lon
                )

                val p00 = pt(lat0, -humpHalfL, 0.008f); val p10 = pt(lat1, -humpHalfL, 0.008f)
                val p01 = pt(lat0, -0.25f, humpH); val p11 = pt(lat1, -0.25f, humpH)
                val p02 = pt(lat0, 0.25f, humpH); val p12 = pt(lat1, 0.25f, humpH)
                val p03 = pt(lat0, humpHalfL, 0.008f); val p13 = pt(lat1, humpHalfL, 0.008f)

                // Up-ramp
                buf.emitAutoNormalQuad(
                    p00.x, p00.y, p00.z, 0f, 0f,
                    p10.x, p10.y, p10.z, 1f, 0f,
                    p11.x, p11.y, p11.z, 1f, 0.35f,
                    p01.x, p01.y, p01.z, 0f, 0.35f,
                    r, g, b, sbMat
                )
                // Flat crown
                buf.emitQuad(
                    p01.x, p01.y, p01.z, 0f, 0.35f,
                    p11.x, p11.y, p11.z, 1f, 0.35f,
                    p12.x, p12.y, p12.z, 1f, 0.65f,
                    p02.x, p02.y, p02.z, 0f, 0.65f,
                    0f, 1f, 0f, r, g, b, sbMat
                )
                // Down-ramp
                buf.emitAutoNormalQuad(
                    p02.x, p02.y, p02.z, 0f, 0.65f,
                    p12.x, p12.y, p12.z, 1f, 0.65f,
                    p13.x, p13.y, p13.z, 1f, 1f,
                    p03.x, p03.y, p03.z, 0f, 1f,
                    r, g, b, sbMat
                )
            }
        }
    }

    private fun emitRoadStripe(
        buf: DynamicFloatBuffer,
        f0: RoadFrame,
        f1: RoadFrame,
        y0: Float,
        y1: Float,
        c0: Float,
        c1: Float,
        l0a: Float, l0b: Float,
        l1a: Float, l1b: Float,
        r: Float, g: Float, b: Float,
        matBias: Float
    ) {
        val hw0 = f0.halfWidthM.coerceAtLeast(1f)
        val hw1 = f1.halfWidthM.coerceAtLeast(1f)
        val y0a = y0 + c0 * (1f - (abs(l0a) / hw0).coerceIn(0f, 1f)) + 0.010f
        val y0b = y0 + c0 * (1f - (abs(l0b) / hw0).coerceIn(0f, 1f)) + 0.010f
        val y1a = y1 + c1 * (1f - (abs(l1a) / hw1).coerceIn(0f, 1f)) + 0.010f
        val y1b = y1 + c1 * (1f - (abs(l1b) / hw1).coerceIn(0f, 1f)) + 0.010f

        buf.emitQuad(
            f0.pos.x + f0.right.x * l0a, y0a, f0.pos.z + f0.right.z * l0a, 0f, f0.cumulativeDist,
            f0.pos.x + f0.right.x * l0b, y0b, f0.pos.z + f0.right.z * l0b, 1f, f0.cumulativeDist,
            f1.pos.x + f1.right.x * l1b, y1b, f1.pos.z + f1.right.z * l1b, 1f, f1.cumulativeDist,
            f1.pos.x + f1.right.x * l1a, y1a, f1.pos.z + f1.right.z * l1a, 0f, f1.cumulativeDist,
            0f, 1f, 0f, r, g, b, matBias
        )
    }

    private fun emitDashedStripe(
        buf: DynamicFloatBuffer,
        f0: RoadFrame,
        f1: RoadFrame,
        y0: Float,
        y1: Float,
        c0: Float,
        c1: Float,
        latOff: Float,
        halfW: Float,
        dashLenM: Float,
        gapLenM: Float,
        r: Float, g: Float, b: Float,
        matBias: Float
    ) = emitDashedStripeVar(buf, f0, f1, y0, y1, c0, c1, latOff, latOff, halfW, dashLenM, gapLenM, r, g, b, matBias)

    private fun emitDashedStripeVar(
        buf: DynamicFloatBuffer,
        f0: RoadFrame,
        f1: RoadFrame,
        y0: Float,
        y1: Float,
        c0: Float,
        c1: Float,
        lat0: Float,
        lat1: Float,
        halfW: Float,
        dashLenM: Float,
        gapLenM: Float,
        r: Float, g: Float, b: Float,
        matBias: Float,
        distanceOffset: Float = 0f
    ) {
        val dStart = f0.cumulativeDist + distanceOffset
        val dEnd = f1.cumulativeDist + distanceOffset
        val segLen = dEnd - dStart
        if (segLen < 0.05f) return

        val period = dashLenM + gapLenM
        val left0 = lat0 - halfW
        val right0 = lat0 + halfW
        val left1 = lat1 - halfW
        val right1 = lat1 + halfW
        val hw0 = f0.halfWidthM.coerceAtLeast(1f)
        val hw1 = f1.halfWidthM.coerceAtLeast(1f)
        val a0 = f0.pos + f0.right * left0 + Vec3(0f, y0 - f0.pos.y + c0 * (1f - (abs(left0) / hw0).coerceIn(0f, 1f)) + 0.010f, 0f)
        val b0 = f0.pos + f0.right * right0 + Vec3(0f, y0 - f0.pos.y + c0 * (1f - (abs(right0) / hw0).coerceIn(0f, 1f)) + 0.010f, 0f)
        val a1 = f1.pos + f1.right * left1 + Vec3(0f, y1 - f1.pos.y + c1 * (1f - (abs(left1) / hw1).coerceIn(0f, 1f)) + 0.010f, 0f)
        val b1 = f1.pos + f1.right * right1 + Vec3(0f, y1 - f1.pos.y + c1 * (1f - (abs(right1) / hw1).coerceIn(0f, 1f)) + 0.010f, 0f)
        val leftDelta = a1 - a0
        val rightDelta = b1 - b0
        var cycleStart = kotlin.math.floor(dStart / period) * period
        while (cycleStart < dEnd) {
            val a = max(dStart, cycleStart)
            val bDist = min(dEnd, cycleStart + dashLenM)
            if (bDist - a > 0.01f) {
                val t0 = (a - dStart) / segLen
                val t1 = (bDist - dStart) / segLen
                val leftStart = a0 + leftDelta * t0
                val rightStart = b0 + rightDelta * t0
                val leftEnd = a0 + leftDelta * t1
                val rightEnd = b0 + rightDelta * t1
                buf.emitQuad(
                    leftStart.x, leftStart.y, leftStart.z, 0f, a,
                    rightStart.x, rightStart.y, rightStart.z, 1f, a,
                    rightEnd.x, rightEnd.y, rightEnd.z, 1f, bDist,
                    leftEnd.x, leftEnd.y, leftEnd.z, 0f, bDist,
                    0f, 1f, 0f, r, g, b, matBias
                )
            }
            cycleStart += period
        }
    }

    /**
     * Converts preserved 8-float landmark ground plazas (Shoranur rail ballast, station yard, riverbeds,
     * Paliyekkara PQC toll concrete overlay) into the unified 12-float PBR vertex stream.
     */
    fun convertLegacyPlazas(legacy8: FloatArray): FloatArray {
        val buf = DynamicFloatBuffer(legacy8.size / 8 * FLOATS_PER_VERTEX)
        appendConvertedLegacyPlazas(buf, legacy8)
        return buf.toTrimmedArray()
    }

    private fun appendConvertedLegacyPlazas(buf: DynamicFloatBuffer, legacy8: FloatArray) {
        val vertCount = legacy8.size / 8
        if (vertCount < 3) return
        var i = 0
        while (i + 2 < vertCount) {
            for (k in 0..2) {
                val base = (i + k) * 8
                val x = legacy8[base]
                val y = legacy8[base + 1]
                val z = legacy8[base + 2]
                val r = legacy8[base + 3]
                val g = legacy8[base + 4]
                val b = legacy8[base + 5]
                val bias = legacy8[base + 7]
                val luma = r * 0.299f + g * 0.587f + b * 0.114f
                val matId = when {
                    luma > 0.72f -> MAT_PAINT
                    luma > 0.52f && abs(r - b) < 0.10f -> MAT_PQC_CONCRETE
                    else -> MAT_PLAZA
                }
                buf.emitVertex(
                    x, y, z,
                    0f, 1f, 0f,
                    x * 0.1f, z * 0.1f,
                    r, g, b,
                    packMatBias(matId, bias)
                )
            }
            i += 3
        }
    }

    private fun edgePoint(f: RoadFrame, sideSign: Float): Vec3 = Vec3(
        f.pos.x + f.right.x * sideSign * f.halfWidthM,
        f.pos.y,
        f.pos.z + f.right.z * sideSign * f.halfWidthM
    )

    private fun emitJunctionTriangle(buf: DynamicFloatBuffer, a: Vec3, b: Vec3, c: Vec3, mat: Float) {
        buf.emitTri(
            a.x, a.y, a.z, 0.16f, a.z,
            b.x, b.y, b.z, 0.16f, b.z,
            c.x, c.y, c.z, 0.16f, c.z,
            0f, 1f, 0f, ASPHALT_R, ASPHALT_G, ASPHALT_B, mat
        )
    }

    private fun triangulateJunction(outline: List<Vec3>): List<IntArray>? {
        fun cross(a: Vec3, b: Vec3, c: Vec3) =
            (b.x - a.x) * (c.z - a.z) - (b.z - a.z) * (c.x - a.x)
        val origin = outline.first()
        val area = outline.indices.sumOf { cross(origin, outline[it], outline[(it + 1) % outline.size]).toDouble() }
        val winding = if (area >= 0) 1f else -1f
        val remaining = outline.indices.toMutableList()
        val triangles = ArrayList<IntArray>(outline.size - 2)
        while (remaining.size > 3) {
            var ear = -1
            for (i in remaining.indices) {
                val ia = remaining[(i + remaining.size - 1) % remaining.size]
                val ib = remaining[i]
                val ic = remaining[(i + 1) % remaining.size]
                val a = outline[ia]
                val b = outline[ib]
                val c = outline[ic]
                if (cross(a, b, c) * winding < 1e-5f) continue
                if (remaining.any { j ->
                    if (j == ia || j == ib || j == ic) false else {
                        val q = outline[j]
                        cross(a, b, q) * winding >= -1e-5f && cross(b, c, q) * winding >= -1e-5f &&
                            cross(c, a, q) * winding >= -1e-5f
                    }
                }) continue
                triangles.add(intArrayOf(ia, ib, ic))
                ear = i
                break
            }
            if (ear < 0) return null
            remaining.removeAt(ear)
        }
        triangles.add(remaining.toIntArray())
        return triangles
    }

    private fun sampleQuadBezier(p0: Vec3, c: Vec3, p1: Vec3, steps: Int): List<Vec3> {
        val out = ArrayList<Vec3>(steps + 1)
        out.add(p0) // Exact start vertex
        for (k in 1 until steps) {
            val t = k.toFloat() / steps
            val omt = 1f - t
            val x = omt * omt * p0.x + 2f * omt * t * c.x + t * t * p1.x
            val z = omt * omt * p0.z + 2f * omt * t * c.z + t * t * p1.z
            val y = ShoranurRailwaySystem.computeRoadSurfaceY(x, z)
            out.add(Vec3(x, y, z))
        }
        out.add(p1) // Exact end vertex
        return out
    }

    private fun Boolean?.orFalse(): Boolean = this == true

    private fun sampleJunctionFillet(
        start: Vec3,
        end: Vec3,
        steps: Int,
        dirStart: Vec3,
        dirEnd: Vec3
    ): List<Vec3> {
        val delta = end - start
        val chord = delta.lengthXZ().coerceAtLeast(1e-3f)
        val along = delta * (1f / chord)
        fun forward(direction: Vec3, chordDirection: Vec3): Vec3 {
            val tangent = direction.normalizedXZ()
            val component = tangent.dotXZ(chordDirection)
            return if (component >= 0.22f) tangent else
                (tangent + chordDirection * (0.42f - component)).normalizedXZ()
        }
        val s = forward(dirStart, along)
        val e = forward(dirEnd, along * -1f)
        val det = s.x * e.z - s.z * e.x
        val startRay = if (abs(det) > 0.12f) (delta.x * e.z - delta.z * e.x) / det else -1f
        val endRay = if (abs(det) > 0.12f) (s.z * delta.x - s.x * delta.z) / det else -1f
        fun handle(ray: Float): Float {
            val ideal = if (ray > 0f) ray * 0.5523f else chord * 0.40f
            return ideal.coerceIn(chord * 0.22f, chord * 0.62f)
        }
        val a = start + s * handle(startRay)
        val b = end + e * handle(endRay)
        return List(steps + 1) { step ->
            if (step == 0) start else if (step == steps) end else {
                val t = step.toFloat() / steps
                val u = 1f - t
                val point = start * (u * u * u) + a * (3f * u * u * t) +
                    b * (3f * u * t * t) + end * (t * t * t)
                Vec3(point.x, ShoranurRailwaySystem.computeRoadSurfaceY(point.x, point.z), point.z)
            }
        }
    }

    private fun stepFramesByDist(frames: List<RoadFrame>, startIdx: Int, dir: Int, targetDistM: Float): Int {
        var idx = startIdx
        var acc = 0f
        while (acc < targetDistM) {
            val next = idx + dir
            if (next < 0 || next >= frames.size) break
            acc += hypot(frames[next].pos.x - frames[idx].pos.x, frames[next].pos.z - frames[idx].pos.z)
            idx = next
        }
        return idx
    }
}
