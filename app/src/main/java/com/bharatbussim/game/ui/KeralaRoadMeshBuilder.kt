package com.bharatbussim.game.ui

import com.bharatbussim.game.model.BusTerminalRegistry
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

    fun packMatBias(matId: Int, biasM: Float = 0f): Float = matId * 16.0f + biasM

    data class BuiltRoadNetwork(
        val vertexFloats: FloatArray,
        val vertexCount: Int,
        val corridorBarriers: List<RoadsideBarrierInput>,
        val bellmouthCount: Int,
        val mergeGoreCount: Int,
        val endCapCount: Int
    )

    private class DynamicFloatBuffer(initialFloats: Int = 1_500_000) {
        var data = FloatArray(initialFloats)
        var size = 0

        fun ensure(extra: Int) {
            val need = size + extra
            if (need > data.size) {
                var cap = data.size
                while (cap < need) cap = (cap * 3) / 2 + 65536
                data = data.copyOf(cap)
            }
        }

        fun emitVertex(
            x: Float, y: Float, z: Float,
            nx: Float, ny: Float, nz: Float,
            u: Float, v: Float,
            r: Float, g: Float, b: Float,
            matBias: Float
        ) {
            ensure(FLOATS_PER_VERTEX)
            var c = size
            data[c++] = x; data[c++] = y; data[c++] = z
            data[c++] = nx; data[c++] = ny; data[c++] = nz
            data[c++] = u; data[c++] = v
            data[c++] = r; data[c++] = g; data[c++] = b
            data[c++] = matBias
            size = c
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
            emitVertex(x1, y1, z1, nx, ny, nz, u1, v1, r, g, b, matBias)
            emitVertex(x2, y2, z2, nx, ny, nz, u2, v2, r, g, b, matBias)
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

        fun toTrimmedArray(): FloatArray = data.copyOf(size)
    }

    private data class EdgeSample(
        val x: Float,
        val y: Float,
        val z: Float,
        val outX: Float,
        val outZ: Float,
        val distM: Float,
        val maxOutRadiusM: Float = 999f
    )

    private fun effOffset(d: Float, maxR: Float): Float {
        val safeR = maxR.coerceAtLeast(0.45f)
        val knee = safeR * 0.70f
        if (d <= knee) return d
        return (knee + (d - knee) * 0.14f).coerceAtMost(safeR * 0.86f)
    }

    private fun computeSegmentFocalRadius(
        x0: Float, z0: Float, ox0: Float, oz0: Float,
        x1: Float, z1: Float, ox1: Float, oz1: Float
    ): Float {
        val dx = x1 - x0
        val dz = z1 - z0
        val segLen = hypot(dx, dz)
        if (segLen < 1e-4f) return 999f
        val tx = dx / segLen
        val tz = dz / segLen
        val dOutDotT = (ox1 - ox0) * tx + (oz1 - oz0) * tz
        if (dOutDotT >= -1e-4f) return 999f
        return (-segLen / dOutDotT).coerceIn(0.45f, 999f)
    }

    private fun attachNonCrossingRadii(raw: List<EdgeSample>): List<EdgeSample> {
        val n = raw.size
        if (n < 2) return raw
        val segR = FloatArray(n - 1) { i ->
            val a = raw[i]
            val b = raw[i + 1]
            computeSegmentFocalRadius(a.x, a.z, a.outX, a.outZ, b.x, b.z, b.outX, b.outZ)
        }
        val baseR = FloatArray(n) { i ->
            val rPrev = if (i > 0) segR[i - 1] else segR[0]
            val rNext = if (i < n - 1) segR[i] else segR[n - 2]
            min(raw[i].maxOutRadiusM, min(rPrev, rNext))
        }
        return List(n) { i ->
            val rL = if (i > 0) baseR[i - 1] else baseR[i]
            val rC = baseR[i]
            val rR = if (i < n - 1) baseR[i + 1] else baseR[i]
            // Smooth sudden focal-radius drops while remaining bounded by the local non-crossing limit
            val smoothR = min(rC, rL * 0.25f + rC * 0.50f + rR * 0.25f)
            raw[i].copy(maxOutRadiusM = smoothR)
        }
    }

    // Colors (sRGB-consistent base tints consumed by ROAD_PBR_FS)
    private const val ASPHALT_R = 0.215f
    private const val ASPHALT_G = 0.220f
    private const val ASPHALT_B = 0.232f

    private const val PAINT_WHITE_R = 0.93f
    private const val PAINT_WHITE_G = 0.94f
    private const val PAINT_WHITE_B = 0.91f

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
        if (roads.isEmpty()) {
            return BuiltRoadNetwork(FloatArray(0), 0, emptyList(), 0, 0, 0)
        }

        val buf = DynamicFloatBuffer(2_400_000)
        val barriers = ArrayList<RoadsideBarrierInput>(4096)
        val roadById = roads.associateBy { it.id }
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
            emitRoadCarriagewayAndMarkings(buf, road, iStart, iEnd, bellmouths, plan, stripeOffset, zebraSpansByRoad[road.id].orEmpty())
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
                    barriers = barriers,
                    road = road,
                    plan = plan,
                    iStart = iStart,
                    iEnd = iEnd,
                    fuelPlacements = fuelPlacements,
                    isInsideFuelApron = ::isInsideFuelStationApron
                )
            }
            emitRoadContinuousEdgesAndBarriers(buf, barriers, road, iStart, iEnd, fuelPlacements, plan, roads)
        }

        // 2. Watertight Shared-Vertex Junction Bellmouths (Asphalt + Curved Markings + Continuous Kerbs/Drains/Footpaths/Shoulders + Barriers)
        for (bm in bellmouths) {
            val branchRoad = roadById[bm.branchRoadId] ?: continue
            val trunkRoad = roadById[bm.trunkRoadId]
            val trunkRoadAfter = roadById[bm.trunkRoadIdAfter] ?: trunkRoad
            emitWatertightBellmouth(buf, barriers, bm, trunkRoad, trunkRoadAfter, branchRoad, roads, bellmouths)
        }

        // 4. Sealed Road End Caps (Turnaround Apron + Continuous Kerb Wrap + Chevron Barricade + Containment Barrier)
        for (cap in endCaps) {
            emitSealedRoadEndCap(buf, barriers, cap, roads, bellmouths)
        }

        // 5. Swaraj Round 8 Pedestrian Zebra Crossings & Major Junction Crosswalks + Directional Lane Arrows + Speed Breakers
        emitJunctionZebraCrossingsAndArrows(buf, roads, bellmouths)
        emitApproachSpeedBreakers(buf, roads, bellmouths)

        val trimmed = buf.toTrimmedArray()
        return BuiltRoadNetwork(
            vertexFloats = trimmed,
            vertexCount = trimmed.size / FLOATS_PER_VERTEX,
            corridorBarriers = barriers,
            bellmouthCount = bellmouths.size,
            mergeGoreCount = mergeGores.size,
            endCapCount = endCaps.size
        )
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

    private fun kuthiranDistanceToJoin(worldX: Float): Float =
        min(abs(worldX - 1950f), abs(worldX - 3325f))

    private fun isInsideElevatedBridgeOrTunnel(roadId: String, x: Float, y: Float, z: Float): Boolean {
        if (y > 0.42f) return true // Elevated bridges, ROBs & approach ramps
        if (isKuthiranTube(roadId) &&
            x in 2154f..3122f
        ) return true
        return false
    }

    private fun isInsideTollPlazaFlare(roadId: String, z: Float): Boolean {
        if ((roadId == "ROAD_NH544_MANNUTHY_TO_PALIYEKKARA" || roadId == "ROAD_NH544_PALIYEKKARA_TO_CHALAKUDY") &&
            z in Zone3Nh544SouthRenderer.TOLL_FLARE_SOUTH_END_Z..Zone3Nh544SouthRenderer.TOLL_FLARE_NORTH_START_Z
        ) return true
        if (roadId == "ROAD_NH66_CHAVAKKAD_TO_TRIPRAYAR" &&
            z in Zone5Nh66CoastalRenderer.NATTIKA_FLARE_SOUTH_END_Z..Zone5Nh66CoastalRenderer.NATTIKA_FLARE_NORTH_START_Z
        ) return true
        return false
    }

    private fun isInsideFuelStationApron(
        x: Float,
        z: Float,
        fuelPlacements: List<ThrissurFuelStationSystem.FuelStationPlacement>
    ): Boolean {
        for (i in 0 until fuelPlacements.size) {
            val st = fuelPlacements[i]
            val dx = x - st.cx
            val dz = z - st.cz
            if (dx * dx + dz * dz > 58f * 58f) continue
            // Transform into station local coordinates (front curb is local Z = -9.50, frontage X in [-24.3..+24.3]).
            // Matches ThrissurFuelStationSystem.isGuardrailClearOfFuelStations so kerbs, barriers, and W-beam
            // guardrails all open cleanly across the full entry/exit taper while keeping the opposite roadside intact.
            val lx = dx * st.cosYaw + dz * st.sinYaw
            val lz = -dx * st.sinYaw + dz * st.cosYaw
            if (lx in -27.5f..27.5f && lz in -20.5f..4.0f) return true
        }
        return false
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
        bellmouths: List<RoadJunctionBellmouth>,
        plan: KeralaMedianAndServiceBuilder.DividedMedianPlan?,
        stripeOffset: Float,
        zebraSpans: List<Pair<Float, Float>> = emptyList()
    ) {
        val frames = road.frames
        val asphaltMat = packMatBias(MAT_ASPHALT, 0f)
        // Give the overlapping strip depth priority without changing its driving surface height.
        val overlapMat = packMatBias(MAT_ASPHALT, -0.003f)
        val paintMat = packMatBias(MAT_PAINT, -0.014f)
        val pqcMat = packMatBias(MAT_PQC_CONCRETE, -0.004f)

        val isDivided = road.divided && road.widthM >= 18f
        val isTypeA = road.roadClass == "A"
        val kuthiranTrunk = isKuthiranTrunk(road.id)
        val kuthiranTube = isKuthiranTube(road.id)
        val gateAtStart = BusTerminalRegistry.isTerminalExitRoad(road.id)
        val gateAtEnd = BusTerminalRegistry.isTerminalEntryRoad(road.id)
        fun gateDistance(index: Int): Float = when {
            gateAtStart -> frames[index].cumulativeDist
            gateAtEnd -> frames.last().cumulativeDist - frames[index].cumulativeDist
            else -> Float.POSITIVE_INFINITY
        }

        for (i in iStart until iEnd) {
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

            val inNattikaPqc = road.id == "ROAD_NH66_CHAVAKKAD_TO_TRIPRAYAR" &&
                f0.pos.z in -1918f..-1782f && f1.pos.z in -1918f..-1782f
            val surfMat = when {
                inNattikaPqc -> pqcMat
                min(g0, g1) <= 1.5f -> overlapMat
                else -> asphaltMat
            }
            val sr = if (inNattikaPqc) PQC_R else ASPHALT_R
            val sg = if (inNattikaPqc) PQC_G else ASPHALT_G
            val sb = if (inNattikaPqc) PQC_B else ASPHALT_B

            if (kuthiranTrunk) {
                // Each shoulder and set of wheel tracks carries across the welded junction.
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
                // Left carriageway half (u: -1 .. 0)
                buf.emitAutoNormalQuad(
                    lx0, y0, lz0, -1f, v0,
                    f0.pos.x, y0 + c0, f0.pos.z, 0f, v0,
                    f1.pos.x, y1 + c1, f1.pos.z, 0f, v1,
                    lx1, y1, lz1, -1f, v1,
                    sr, sg, sb, surfMat
                )
                // Right carriageway half (u: 0 .. +1)
                buf.emitAutoNormalQuad(
                    f0.pos.x, y0 + c0, f0.pos.z, 0f, v0,
                    rx0, y0, rz0, 1f, v0,
                    rx1, y1, rz1, 1f, v1,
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

            val midZ = (f0.pos.z + f1.pos.z) * 0.5f
            val inToll = isInsideTollPlazaFlare(road.id, midZ)

            // Road Markings (White Edge Lines, Yellow Centerlines, Dashed White Lane Dividers)
            val segLen = hypot(f1.pos.x - f0.pos.x, f1.pos.z - f0.pos.z)
            if (segLen < 0.05f) continue

            // 1. Continuous Solid White Edge Lines (keeps 1.65m outer paved shoulder outside edge line on 6-lane Type A NH)
            fun outerInset(hw: Float, y: Float, x: Float): Float = when {
                isTypeA && !inToll && y > 0.35f -> 1.25f
                kuthiranTrunk -> 0.36f + 1.26f * (kuthiranDistanceToJoin(x) / 90f).coerceIn(0f, 1f)
                isTypeA && !inToll && hw > 12.6f -> 1.62f
                else -> 0.36f
            }
            val edgeIn0 = outerInset(hw0, y0, f0.pos.x)
            val edgeIn1 = outerInset(hw1, y1, f1.pos.x)
            val isLeftTube = road.id == "ROAD_NH544_KUTHIRAN_LEFT_TUBE"
            fun edgeInset(outer: Float, x: Float, edgeSign: Float): Float {
                val inner = kuthiranTube && ((edgeSign > 0f) == isLeftTube)
                return if (inner) 0.36f * (kuthiranDistanceToJoin(x) / 15f).coerceIn(0f, 1f) else outer
            }
            val lineHalfW = 0.085f
            if (!(f0.leftEdgeCovered && f1.leftEdgeCovered)) {
                emitRoadStripe(
                    buf, f0, f1, y0, y1, c0, c1,
                    -(hw0 - edgeInset(edgeIn0, f0.pos.x, -1f)) - lineHalfW, -(hw0 - edgeInset(edgeIn0, f0.pos.x, -1f)) + lineHalfW,
                    -(hw1 - edgeInset(edgeIn1, f1.pos.x, -1f)) - lineHalfW, -(hw1 - edgeInset(edgeIn1, f1.pos.x, -1f)) + lineHalfW,
                    PAINT_WHITE_R, PAINT_WHITE_G, PAINT_WHITE_B, paintMat
                )
            }
            if (!(f0.rightEdgeCovered && f1.rightEdgeCovered)) {
                emitRoadStripe(
                    buf, f0, f1, y0, y1, c0, c1,
                    (hw0 - edgeInset(edgeIn0, f0.pos.x, 1f)) - lineHalfW, (hw0 - edgeInset(edgeIn0, f0.pos.x, 1f)) + lineHalfW,
                    (hw1 - edgeInset(edgeIn1, f1.pos.x, 1f)) - lineHalfW, (hw1 - edgeInset(edgeIn1, f1.pos.x, 1f)) + lineHalfW,
                    PAINT_WHITE_R, PAINT_WHITE_G, PAINT_WHITE_B, paintMat
                )
            }
            // Outer shoulder reflective cat's-eye studs every ~22m on Type A NH
            if (isTypeA && !inToll && kotlin.math.floor(v0 / 22f) != kotlin.math.floor(v1 / 22f)) {
                val s = 0.075f
                for (side in floatArrayOf(-1f, 1f)) {
                    val lat = side * (hw0 - edgeIn0)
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

            if (inToll) continue // Toll plaza fan-out lines handled by toll pavement markings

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
            if (road.id == "ROAD_SWARAJ_ROUND") {
                // Swaraj Round: 3 concentric dashed white lane dividers across 15m 4-lane one-way ring
                for (laneOff in floatArrayOf(-3.75f, 0.0f, 3.75f)) {
                    emitDashedStripe(
                        buf, f0, f1, y0, y1, c0, c1,
                        laneOff, 0.075f, dashLenM = 3.2f, gapLenM = 4.2f,
                        PAINT_WHITE_R, PAINT_WHITE_G, PAINT_WHITE_B, paintMat
                    )
                }
            } else if (kuthiranTrunk) {
                fun innerLine(frame: RoadFrame): Float {
                    val fade = (kuthiranDistanceToJoin(frame.pos.x) / 85f).coerceIn(0f, 1f)
                    return frame.medianHalfWidthM + 0.36f * fade
                }
                for (side in floatArrayOf(-1f, 1f)) {
                    val inner0 = innerLine(f0)
                    val inner1 = innerLine(f1)
                    emitRoadStripe(
                        buf, f0, f1, y0, y1, c0, c1,
                        side * inner0 - 0.075f, side * inner0 + 0.075f,
                        side * inner1 - 0.075f, side * inner1 + 0.075f,
                        PAINT_WHITE_R, PAINT_WHITE_G, PAINT_WHITE_B, paintMat
                    )
                    // The lane centers are at ±4 m and ±8 m where the 24 m deck divides.
                    for (fraction in floatArrayOf(1f / 3f, 2f / 3f)) {
                        val off0 = inner0 + (hw0 - inner0) * fraction
                        val off1 = inner1 + (hw1 - inner1) * fraction
                        emitDashedStripeVar(
                            buf, f0, f1, y0, y1, c0, c1, side * off0, side * off1, 0.075f,
                            3f, 7.5f, PAINT_WHITE_R, PAINT_WHITE_G, PAINT_WHITE_B, paintMat, stripeOffset
                        )
                    }
                }
            } else if (isDivided) {
                // Divided 6-lane / 4-lane NH: Solid yellow-white inner shoulder lines flanking median + broken white lane lines (3m dash, 7.5m gap)
                val medShoulder = if (isTypeA) 0.55f else 0.30f
                val medEdge0 = f0.medianHalfWidthM + medShoulder
                val medEdge1 = f1.medianHalfWidthM + medShoulder
                val isOpenMedianHere = plan?.findOpeningAt((v0 + v1) * 0.5f) != null
                if (centerOk && !isOpenMedianHere && f0.medianHalfWidthM >= 0.35f) {
                    emitRoadStripe(
                        buf, f0, f1, y0, y1, c0, c1,
                        -medEdge0 - 0.075f, -medEdge0 + 0.075f,
                        -medEdge1 - 0.075f, -medEdge1 + 0.075f,
                        PAINT_YELLOW_R, PAINT_YELLOW_G, PAINT_YELLOW_B, paintMat
                    )
                    emitRoadStripe(
                        buf, f0, f1, y0, y1, c0, c1,
                        medEdge0 - 0.075f, medEdge0 + 0.075f,
                        medEdge1 - 0.075f, medEdge1 + 0.075f,
                        PAINT_YELLOW_R, PAINT_YELLOW_G, PAINT_YELLOW_B, paintMat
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
                val lanesPerSide = (road.lanes / 2).coerceIn(2, 3)
                val usableW0 = (hw0 - edgeIn0 - medEdge0).coerceAtLeast(3.5f)
                val usableW1 = (hw1 - edgeIn1 - medEdge1).coerceAtLeast(3.5f)
                for (l in 1 until lanesPerSide) {
                    val frac = l.toFloat() / lanesPerSide.toFloat()
                    val off0 = medEdge0 + usableW0 * frac
                    val off1 = medEdge1 + usableW1 * frac
                    emitDashedStripeVar(
                        buf, f0, f1, y0, y1, c0, c1,
                        -off0, -off1, 0.075f, 3.0f, 7.5f,
                        PAINT_WHITE_R, PAINT_WHITE_G, PAINT_WHITE_B, paintMat
                    )
                    emitDashedStripeVar(
                        buf, f0, f1, y0, y1, c0, c1,
                        off0, off1, 0.075f, 3.0f, 7.5f,
                        PAINT_WHITE_R, PAINT_WHITE_G, PAINT_WHITE_B, paintMat
                    )
                }
                // Straight-ahead directional lane arrows on every 6-lane carriageways every ~240m
                if (isTypeA && centerOk && kotlin.math.floor(v0 / 240f) != kotlin.math.floor(v1 / 240f) && !f0.leftEdgeCovered && !f0.rightEdgeCovered) {
                    val laneW = usableW0 / lanesPerSide
                    for (l in 0 until lanesPerSide) {
                        val centerLat = medEdge0 + laneW * (l + 0.5f)
                        emitDirectionalLaneArrow(
                            buf,
                            Vec3(f0.pos.x - f0.right.x * centerLat, y0 + c0, f0.pos.z - f0.right.z * centerLat),
                            f0.tangent, f0.right, paintMat
                        )
                        emitDirectionalLaneArrow(
                            buf,
                            Vec3(f0.pos.x + f0.right.x * centerLat, y0 + c0, f0.pos.z + f0.right.z * centerLat),
                            f0.tangent * -1f, f0.right * -1f, paintMat
                        )
                    }
                }
            } else if (kuthiranTube) {
                for (laneOff in floatArrayOf(-2f, 2f)) {
                    emitDashedStripeVar(
                        buf, f0, f1, y0, y1, c0, c1, laneOff, laneOff, 0.075f,
                        3f, 7.5f, PAINT_WHITE_R, PAINT_WHITE_G, PAINT_WHITE_B, paintMat, stripeOffset
                    )
                }
            } else {
                val isOneLaneOneWay = road.lanes == 1 ||
                    (road.id == "ROAD_SWARAJ_TO_VADAKKE" && f0.pos.z >= 178.0f)
                val isSakthanOllurBend = road.id == "ROAD_SAKTHAN_TO_SWARAJ" &&
                    f0.cumulativeDist in 30.0f..56.0f && (f0.leftEdgeCovered || f0.rightEdgeCovered)
                val isTwoLaneOneWay = (road.lanes == 2 && (BusTerminalRegistry.isTerminalAccessRoad(road.id) || road.id == "ROAD_SAKTHAN_STAND_ENTRY")) ||
                    (road.id == "ROAD_SAKTHAN_TO_SWARAJ" && (f0.halfWidthM < 6.2f || f0.cumulativeDist < 36.0f))

                if (isOneLaneOneWay || isSakthanOllurBend) {
                    // 1-lane one-way bus stand / station entry or exit road (or Ollur bend junction mouth): outer white edge lines only
                } else if (isTwoLaneOneWay && centerOk) {
                    // 2-lane one-way bus stand entry or exit road (connecting to a 4-lane/6-lane arterial): single dashed white lane divider
                    emitDashedStripe(
                        buf, f0, f1, y0, y1, c0, c1,
                        0f, 0.075f, dashLenM = 3.0f, gapLenM = 4.5f,
                        PAINT_WHITE_R, PAINT_WHITE_G, PAINT_WHITE_B, paintMat
                    )
                } else if (road.lanes >= 4 && centerOk) {
                    // 4-lane undivided urban arterial (e.g., Sakthan -> Swaraj main section): double solid yellow centerline + 2 dashed white lane dividers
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
                    val midLane0 = hw0 * 0.50f
                    val midLane1 = hw1 * 0.50f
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
                } else if (centerOk) {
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

    /**
     * Emits continuous 3D roadside edges on BOTH sides of the road (kerbs, storm drains with slab covers,
     * concrete footpaths in towns, black-and-yellow kerbs on highways, graded laterite/mud shoulders in rural stretches)
     * and generates matching road-corridor collision barriers!
     */
    private fun emitRoadContinuousEdgesAndBarriers(
        buf: DynamicFloatBuffer,
        barriers: MutableList<RoadsideBarrierInput>,
        road: ThrissurOsmRoad,
        iStart: Int,
        iEnd: Int,
        fuelPlacements: List<ThrissurFuelStationSystem.FuelStationPlacement>,
        plan: KeralaMedianAndServiceBuilder.DividedMedianPlan?,
        allRoads: List<ThrissurOsmRoad> = emptyList()
    ) {
        val frames = road.frames
        val kuthiranTube = isKuthiranTube(road.id)
        val whiteGrey = kuthiranTube || isKuthiranTrunk(road.id)
        val isHwKerb = !whiteGrey && isHighwayBlackYellowKerb(road.roadType, road.id)
        val kerbMat = packMatBias(MAT_KERB, -0.002f)
        val drainMat = packMatBias(MAT_DRAIN_SLAB, -0.001f)
        val footpathMat = packMatBias(MAT_FOOTPATH, -0.001f)
        val lateriteMat = packMatBias(MAT_LATERITE_SHOULDER, 0.002f)

        val nearbyOtherRoads = if (allRoads.isEmpty()) emptyList() else allRoads.filter { other ->
            other.id != road.id && !isKuthiranTube(other.id)
        }

        fun maxSafeRoadsideRadiusAt(px: Float, pz: Float, ox: Float, oz: Float): Float {
            var limit = 999f
            for (other in nearbyOtherRoads) {
                for (of in other.frames) {
                    val dx = of.pos.x - px
                    val dz = of.pos.z - pz
                    if (dx * dx + dz * dz > 26f * 26f) continue
                    val proj = dx * ox + dz * oz
                    if (proj <= 0.15f) continue
                    val dist = hypot(dx, dz)
                    val clear = (dist - of.halfWidthM - 0.18f).coerceAtLeast(0.45f)
                    if (clear < limit) limit = clear
                }
            }
            return limit
        }

        for (sideSign in floatArrayOf(-1f, 1f)) {
            val isInnerTubeEdge = kuthiranTube && ((sideSign > 0f) ==
                (road.id == "ROAD_NH544_KUTHIRAN_LEFT_TUBE"))

            // Precompute continuous per-frame EdgeSamples along the entire road side so adjacent
            // segments share identical maxOutRadiusM at frame i (zero radial steps on curved roads!)
            val rawSideSamples = ArrayList<EdgeSample>(frames.size)
            for (idx in frames.indices) {
                val f = frames[idx]
                val ex = f.pos.x + f.right.x * sideSign * f.halfWidthM
                val ez = f.pos.z + f.right.z * sideSign * f.halfWidthM
                val ox = f.right.x * sideSign
                val oz = f.right.z * sideSign
                val clearR = maxSafeRoadsideRadiusAt(ex, ez, ox, oz)
                rawSideSamples.add(EdgeSample(ex, f.pos.y, ez, ox, oz, f.cumulativeDist, clearR))
            }
            val sideSamples = attachNonCrossingRadii(rawSideSamples)

            for (i in iStart until iEnd) {
                val f0 = frames[i]
                val f1 = frames[i + 1]
                if (isInnerTubeEdge && min(kuthiranDistanceToJoin(f0.pos.x), kuthiranDistanceToJoin(f1.pos.x)) < 16f) {
                    continue
                }
                val covered0 = if (sideSign < 0f) f0.leftEdgeCovered else f0.rightEdgeCovered
                val covered1 = if (sideSign < 0f) f1.leftEdgeCovered else f1.rightEdgeCovered
                if (covered0 && covered1) continue
                if (plan != null && (plan.serviceOffsetAt(f0.cumulativeDist, sideSign) > 0.35f &&
                        plan.serviceOffsetAt(f1.cumulativeDist, sideSign) > 0.35f)
                ) {
                    // Parallel service road + separator kerb + slip ramp owns this edge
                    continue
                }

                val s0 = sideSamples[i]
                val s1 = sideSamples[i + 1]
                val e0x = s0.x; val e0z = s0.z
                val e1x = s1.x; val e1z = s1.z
                val out0x = s0.outX; val out0z = s0.outZ
                val out1x = s1.outX; val out1z = s1.outZ
                val midX = (e0x + e1x) * 0.5f
                val midZ = (e0z + e1z) * 0.5f
                val midY = (f0.pos.y + f1.pos.y) * 0.5f

                // Skip raised kerb/barrier across preserved Fuel Station apron cutouts & Shoranur Station gates
                if (isInsideFuelStationApron(e0x, e0z, fuelPlacements) ||
                    isInsideFuelStationApron(midX, midZ, fuelPlacements) ||
                    isInsideFuelStationApron(e1x, e1z, fuelPlacements)
                ) {
                    // Emit flush paved apron transition into fuel station forecourt
                    buf.emitAutoNormalQuad(
                        e0x, f0.pos.y, e0z, 0f, f0.cumulativeDist,
                        e0x + out0x * 2.4f, f0.pos.y - 0.01f, e0z + out0z * 2.4f, 1f, f0.cumulativeDist,
                        e1x + out1x * 2.4f, f1.pos.y - 0.01f, e1z + out1z * 2.4f, 1f, f1.cumulativeDist,
                        e1x, f1.pos.y, e1z, 0f, f1.cumulativeDist,
                        FOOTPATH_R, FOOTPATH_G, FOOTPATH_B, footpathMat
                    )
                    continue
                }
                if (isShoranurStationYardPortal(road.id, midX, midZ)) continue
                val isNearTerminalGateEnd =
                    (BusTerminalRegistry.isTerminalExitRoad(road.id) && i <= 4) ||
                        (BusTerminalRegistry.isTerminalEntryRoad(road.id) && i >= frames.size - 5)
                if (isNearTerminalGateEnd &&
                    (BusTerminalRegistry.isInsideAnyTerminalApron(e0x, e0z, marginM = 1.6f) ||
                        BusTerminalRegistry.isInsideAnyTerminalApron(midX, midZ, marginM = 1.6f) ||
                        BusTerminalRegistry.isInsideAnyTerminalApron(e1x, e1z, marginM = 1.6f))
                ) {
                    if (!BusTerminalRegistry.isInsideAnyTerminalApron(midX, midZ, marginM = -0.1f)) {
                        buf.emitAutoNormalQuad(
                            e0x, f0.pos.y, e0z, 0f, f0.cumulativeDist,
                            e0x + out0x * 2.2f, f0.pos.y - 0.004f, e0z + out0z * 2.2f, 1f, f0.cumulativeDist,
                            e1x + out1x * 2.2f, f1.pos.y - 0.004f, e1z + out1z * 2.2f, 1f, f1.cumulativeDist,
                            e1x, f1.pos.y, e1z, 0f, f1.cumulativeDist,
                            FOOTPATH_R, FOOTPATH_G, FOOTPATH_B, footpathMat
                        )
                    }
                    continue
                }

                val elevatedOrTunnel = isInsideElevatedBridgeOrTunnel(road.id, midX, midY, midZ)
                val urban = isUrbanTownRoad(road.id, road.roadType, midX, midZ)
                val inToll = isInsideTollPlazaFlare(road.id, midZ)

                if (elevatedOrTunnel) {
                    // Elevated bridge/ROB/tunnel: flush concrete deck curb only (bridge parapets/tunnel walkways sit right outside)
                    emitEdgeProfileSegment(
                        buf, s0, s1,
                        urban = false,
                        highwayBlackYellow = isHwKerb,
                        whiteGrey = whiteGrey,
                        emitDrainAndFootpath = false,
                        emitLateriteShoulder = false,
                        kerbMat = kerbMat, drainMat = drainMat, footpathMat = footpathMat, lateriteMat = lateriteMat
                    )
                } else {
                    emitEdgeProfileSegment(
                        buf, s0, s1,
                        urban = urban && !kuthiranTube,
                        highwayBlackYellow = isHwKerb,
                        whiteGrey = whiteGrey,
                        emitDrainAndFootpath = urban && !inToll && !kuthiranTube,
                        emitLateriteShoulder = (!urban || inToll) && !kuthiranTube,
                        kerbMat = kerbMat, drainMat = drainMat, footpathMat = footpathMat, lateriteMat = lateriteMat
                    )
                }

                // Register exact solid road-corridor kerb collision barrier (strictly outside carriageway edge!)
                // Allows bus wheels up to the kerb face without snagging, prevents bus from ever leaving the road corridor!
                if (!covered0 && !covered1) {
                    val barrierOut = if (urban || elevatedOrTunnel) 0.72f else 1.25f
                    barriers.add(
                        RoadsideBarrierInput(
                            x0 = e0x + out0x * barrierOut,
                            z0 = e0z + out0z * barrierOut,
                            x1 = e1x + out1x * barrierOut,
                            z1 = e1z + out1z * barrierOut,
                            halfThick = 0.55f,
                            label = if (urban) "Roadside Kerb" else if (isHwKerb) "Highway Kerb & Shoulder" else "Roadside Shoulder"
                        )
                    )
                }
            }
        }
    }

    /**
     * Emits a 3D roadside edge profile between two edge samples `s0` -> `s1`:
     *  - 3D raised kerb (0.24m wide, 0.15m tall, black-and-yellow blocks on highways/arterials, granite in towns)
     *  - In towns: recessed concrete storm drain channel with slotted slab covers (0.58m wide) + concrete footpath (2.0m wide) + earth skirt to -0.14m
     *  - In rural stretches: graded red-laterite & mud shoulder (2.6m wide) tapering smoothly to terrain (-0.14m)
     */
    private fun emitEdgeProfileSegment(
        buf: DynamicFloatBuffer,
        s0: EdgeSample,
        s1: EdgeSample,
        urban: Boolean,
        highwayBlackYellow: Boolean,
        emitDrainAndFootpath: Boolean,
        emitLateriteShoulder: Boolean,
        kerbMat: Float,
        drainMat: Float,
        footpathMat: Float,
        lateriteMat: Float,
        whiteGrey: Boolean = false
    ) {
        val segLen = hypot(s1.x - s0.x, s1.z - s0.z)
        if (segLen < 0.05f) return

        val kerbH = if (urban) 0.15f else 0.13f
        val kerbChamferX = 0.05f
        val kerbWidth = 0.24f

        // Compute angular curvature between s0 and s1 outward normals so curved platforms, drains,
        // and kerbs are subdivided along a smooth cubic Hermite arc (zero angular steps or tile fan distortion!)
        val outDot = (s0.outX * s1.outX + s0.outZ * s1.outZ).coerceIn(-1f, 1f)
        val turnRad = kotlin.math.acos(outDot)
        val curveSubSteps = if (turnRad > 0.015f) ceil(turnRad / 0.05f).toInt().coerceIn(2, 10) else 1
        val paintSubSteps = if (highwayBlackYellow || whiteGrey) max(1, ceil(segLen / 1.85f).toInt()).coerceAtMost(10) else 1
        val steps = max(curveSubSteps, paintSubSteps)

        val drainStart = kerbWidth
        val drainEnd = kerbWidth + 0.62f
        val fpStart = drainEnd
        val fpEnd = drainEnd + 2.05f
        val skirtEnd = fpEnd + 0.90f

        for (k in 0 until steps) {
            val t0 = k.toFloat() / steps
            val t1 = (k + 1).toFloat() / steps
            val d0 = s0.distM + (s1.distM - s0.distM) * t0
            val d1 = s0.distM + (s1.distM - s0.distM) * t1

            // Linear base interpolation keeps kerb inner edge 100% welded (0.000m seam) to carriageway quad edge
            val x0 = s0.x + (s1.x - s0.x) * t0
            val z0 = s0.z + (s1.z - s0.z) * t0
            val y0 = s0.y + (s1.y - s0.y) * t0

            val x1 = s0.x + (s1.x - s0.x) * t1
            val z1 = s0.z + (s1.z - s0.z) * t1
            val y1 = s0.y + (s1.y - s0.y) * t1

            val ox0r = s0.outX + (s1.outX - s0.outX) * t0; val oz0r = s0.outZ + (s1.outZ - s0.outZ) * t0
            val ol0 = hypot(ox0r, oz0r).coerceAtLeast(1e-4f); val ox0 = ox0r / ol0; val oz0 = oz0r / ol0
            val ox1r = s0.outX + (s1.outX - s0.outX) * t1; val oz1r = s0.outZ + (s1.outZ - s0.outZ) * t1
            val ol1 = hypot(ox1r, oz1r).coerceAtLeast(1e-4f); val ox1 = ox1r / ol1; val oz1 = oz1r / ol1

            val maxR0 = s0.maxOutRadiusM + (s1.maxOutRadiusM - s0.maxOutRadiusM) * t0
            val maxR1 = s0.maxOutRadiusM + (s1.maxOutRadiusM - s0.maxOutRadiusM) * t1

            val kc0 = effOffset(kerbChamferX, maxR0); val kc1 = effOffset(kerbChamferX, maxR1)
            val kw0 = effOffset(kerbWidth, maxR0); val kw1 = effOffset(kerbWidth, maxR1)

            val kr: Float; val kg: Float; val kb: Float
            val paintedBlock = (kotlin.math.floor((d0 + d1) * 0.25f).toInt() and 1) == 0
            if (whiteGrey && paintedBlock) {
                kr = 0.88f; kg = 0.89f; kb = 0.88f
            } else if (highwayBlackYellow) {
                if (paintedBlock) {
                    kr = KERB_YELLOW_R; kg = KERB_YELLOW_G; kb = KERB_YELLOW_B
                } else {
                    kr = KERB_BLACK_R; kg = KERB_BLACK_G; kb = KERB_BLACK_B
                }
            } else {
                kr = KERB_GRANITE_R; kg = KERB_GRANITE_G; kb = KERB_GRANITE_B
            }

            // 1. Kerb inner vertical/chamfered riser facing road
            buf.emitAutoNormalQuad(
                x0, y0, z0, 0f, d0,
                x0 + ox0 * kc0, y0 + kerbH, z0 + oz0 * kc0, 0.35f, d0,
                x1 + ox1 * kc1, y1 + kerbH, z1 + oz1 * kc1, 0.35f, d1,
                x1, y1, z1, 0f, d1,
                kr, kg, kb, kerbMat, preferUpY = false
            )
            // 2. Kerb top horizontal cap
            buf.emitQuad(
                x0 + ox0 * kc0, y0 + kerbH, z0 + oz0 * kc0, 0.35f, d0,
                x0 + ox0 * kw0, y0 + kerbH, z0 + oz0 * kw0, 1.0f, d0,
                x1 + ox1 * kw1, y1 + kerbH, z1 + oz1 * kw1, 1.0f, d1,
                x1 + ox1 * kc1, y1 + kerbH, z1 + oz1 * kc1, 0.35f, d1,
                0f, 1f, 0f, kr, kg, kb, kerbMat
            )

            // 3. Urban Town Concrete Storm Drain with Slab Covers + Concrete Footpath + Ground Skirt
            //    Clamped by effOffset(d, maxR) so converging inner corner normals never self-intersect into a bowtie (><)!
            if (emitDrainAndFootpath) {
                val ds0 = effOffset(drainStart, maxR0); val ds1 = effOffset(drainStart, maxR1)
                val de0 = effOffset(drainEnd, maxR0); val de1 = effOffset(drainEnd, maxR1)
                val fs0 = effOffset(fpStart, maxR0); val fs1 = effOffset(fpStart, maxR1)
                val fe0 = effOffset(fpEnd, maxR0); val fe1 = effOffset(fpEnd, maxR1)
                val se0 = effOffset(skirtEnd, maxR0); val se1 = effOffset(skirtEnd, maxR1)

                val drainY0 = y0 + kerbH - 0.025f
                val drainY1 = y1 + kerbH - 0.025f
                buf.emitQuad(
                    x0 + ox0 * ds0, drainY0, z0 + oz0 * ds0, 0f, d0,
                    x0 + ox0 * de0, drainY0, z0 + oz0 * de0, 1f, d0,
                    x1 + ox1 * de1, drainY1, z1 + oz1 * de1, 1f, d1,
                    x1 + ox1 * ds1, drainY1, z1 + oz1 * ds1, 0f, d1,
                    0f, 1f, 0f, DRAIN_SLAB_R, DRAIN_SLAB_G, DRAIN_SLAB_B, drainMat
                )

                val fpY0 = y0 + kerbH + 0.01f
                val fpY1 = y1 + kerbH + 0.01f
                buf.emitQuad(
                    x0 + ox0 * fs0, fpY0, z0 + oz0 * fs0, 0f, d0,
                    x0 + ox0 * fe0, fpY0, z0 + oz0 * fe0, 1f, d0,
                    x1 + ox1 * fe1, fpY1, z1 + oz1 * fe1, 1f, d1,
                    x1 + ox1 * fs1, fpY1, z1 + oz1 * fs1, 0f, d1,
                    0f, 1f, 0f, FOOTPATH_R, FOOTPATH_G, FOOTPATH_B, footpathMat
                )

                val groundY0 = min(y0 - 0.18f, -0.14f)
                val groundY1 = min(y1 - 0.18f, -0.14f)
                // Omit downward brown laterite skirt inside tight urban junction gores where two platforms meet,
                // keeping the tiled surface clean with zero sunken brown dirt trenches!
                if (min(maxR0, maxR1) >= fpEnd + 0.55f) {
                    buf.emitAutoNormalQuad(
                        x0 + ox0 * fe0, fpY0, z0 + oz0 * fe0, 0f, d0,
                        x0 + ox0 * se0, groundY0, z0 + oz0 * se0, 1f, d0,
                        x1 + ox1 * se1, groundY1, z1 + oz1 * se1, 1f, d1,
                        x1 + ox1 * fe1, fpY1, z1 + oz1 * fe1, 0f, d1,
                        LATERITE_R, LATERITE_G, LATERITE_B, lateriteMat
                    )
                }
            }
        }

        if (emitLateriteShoulder) {
            // Rural / Highway: back drop of kerb + contoured recessed stormwater drain trough +
            // natural graded Kerala laterite/mud/gravel shoulder tapering into grassy verge
            val segFocalR = computeSegmentFocalRadius(s0.x, s0.z, s0.outX, s0.outZ, s1.x, s1.z, s1.outX, s1.outZ)
            val maxR0 = min(s0.maxOutRadiusM, segFocalR)
            val maxR1 = min(s1.maxOutRadiusM, segFocalR)

            val gs0 = effOffset(kerbWidth, maxR0); val gs1 = effOffset(kerbWidth, maxR1)
            val gm0 = effOffset(kerbWidth + 0.24f, maxR0); val gm1 = effOffset(kerbWidth + 0.24f, maxR1)
            val ge0 = effOffset(kerbWidth + 0.48f, maxR0); val ge1 = effOffset(kerbWidth + 0.48f, maxR1)
            val sm0 = effOffset(kerbWidth + 1.80f, maxR0); val sm1 = effOffset(kerbWidth + 1.80f, maxR1)
            val so0 = effOffset(kerbWidth + 3.23f, maxR0); val so1 = effOffset(kerbWidth + 3.23f, maxR1)

            val gutterBotY0 = s0.y - 0.055f
            val gutterBotY1 = s1.y - 0.055f
            val gutterLipY0 = s0.y + 0.015f
            val gutterLipY1 = s1.y + 0.015f

            // Kerb back face sloping down into recessed stormwater drain invert
            buf.emitAutoNormalQuad(
                s0.x + s0.outX * gs0, s0.y + kerbH, s0.z + s0.outZ * gs0, 0f, s0.distM,
                s0.x + s0.outX * gm0, gutterBotY0, s0.z + s0.outZ * gm0, 0.50f, s0.distM,
                s1.x + s1.outX * gm1, gutterBotY1, s1.z + s1.outZ * gm1, 0.50f, s1.distM,
                s1.x + s1.outX * gs1, s1.y + kerbH, s1.z + s1.outZ * gs1, 0f, s1.distM,
                DRAIN_SLAB_R * 0.88f, DRAIN_SLAB_G * 0.88f, DRAIN_SLAB_B * 0.88f, drainMat, preferUpY = true
            )
            // Outer drain wall rising gently to compacted laterite shoulder lip
            buf.emitAutoNormalQuad(
                s0.x + s0.outX * gm0, gutterBotY0, s0.z + s0.outZ * gm0, 0.50f, s0.distM,
                s0.x + s0.outX * ge0, gutterLipY0, s0.z + s0.outZ * ge0, 1.0f, s0.distM,
                s1.x + s1.outX * ge1, gutterLipY1, s1.z + s1.outZ * ge1, 1.0f, s1.distM,
                s1.x + s1.outX * gm1, gutterBotY1, s1.z + s1.outZ * gm1, 0.50f, s1.distM,
                DRAIN_SLAB_R * 0.94f, DRAIN_SLAB_G * 0.94f, DRAIN_SLAB_B * 0.94f, drainMat, preferUpY = true
            )
            // Graded Kerala Red-Laterite & Mud Shoulder with organic micro-crown and feathered grassy verge
            val shMidY0 = s0.y - 0.035f
            val shMidY1 = s1.y - 0.035f
            val groundY0 = min(s0.y - 0.19f, -0.14f)
            val groundY1 = min(s1.y - 0.19f, -0.14f)

            buf.emitAutoNormalQuad(
                s0.x + s0.outX * ge0, gutterLipY0, s0.z + s0.outZ * ge0, 0f, s0.distM,
                s0.x + s0.outX * sm0, shMidY0, s0.z + s0.outZ * sm0, 0.52f, s0.distM,
                s1.x + s1.outX * sm1, shMidY1, s1.z + s1.outZ * sm1, 0.52f, s1.distM,
                s1.x + s1.outX * ge1, gutterLipY1, s1.z + s1.outZ * ge1, 0f, s1.distM,
                LATERITE_R * 0.94f, LATERITE_G * 0.92f, LATERITE_B * 0.90f, lateriteMat
            )
            buf.emitAutoNormalQuad(
                s0.x + s0.outX * sm0, shMidY0, s0.z + s0.outZ * sm0, 0.52f, s0.distM,
                s0.x + s0.outX * so0, groundY0, s0.z + s0.outZ * so0, 1.0f, s0.distM,
                s1.x + s1.outX * so1, groundY1, s1.z + s1.outZ * so1, 1.0f, s1.distM,
                s1.x + s1.outX * sm1, shMidY1, s1.z + s1.outZ * sm1, 0.52f, s1.distM,
                LATERITE_R * 0.78f, LATERITE_G * 0.80f, LATERITE_B * 0.76f, lateriteMat
            )
        }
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
        allBellmouths: List<RoadJunctionBellmouth>
    ) {
        val asphaltMat = packMatBias(MAT_ASPHALT, 0f)
        val paintMat = packMatBias(MAT_PAINT, -0.014f)
        val kerbMat = packMatBias(MAT_KERB, -0.002f)
        val drainMat = packMatBias(MAT_DRAIN_SLAB, -0.001f)
        val footpathMat = packMatBias(MAT_FOOTPATH, -0.001f)
        val lateriteMat = packMatBias(MAT_LATERITE_SHOULDER, 0.002f)

        // 1. Collect exact trunk edge boundary vertices from tBeforeIdx -> tAfterIdx (zero cracks along trunk edge!)
        val trunkEdgePts = ArrayList<Vec3>(16)
        if (trunkRoad != null && bm.tBeforeIdx >= 0 && bm.tAfterIdx >= 0) {
            if (bm.trunkRoadId == bm.trunkRoadIdAfter) {
                val tf = trunkRoad.frames
                val n = tf.size
                if (trunkRoad.closedLoop && bm.tBeforeIdx > bm.tAfterIdx) {
                    for (idx in bm.tBeforeIdx until n) {
                        val f = tf[idx]
                        trunkEdgePts.add(
                            Vec3(
                                f.pos.x + f.right.x * bm.trunkCenterSideSign * f.halfWidthM,
                                f.pos.y,
                                f.pos.z + f.right.z * bm.trunkCenterSideSign * f.halfWidthM
                            )
                        )
                    }
                    for (idx in 1..bm.tAfterIdx) {
                        val f = tf[idx]
                        trunkEdgePts.add(
                            Vec3(
                                f.pos.x + f.right.x * bm.trunkCenterSideSign * f.halfWidthM,
                                f.pos.y,
                                f.pos.z + f.right.z * bm.trunkCenterSideSign * f.halfWidthM
                            )
                        )
                    }
                } else {
                    val step = if (bm.tAfterIdx >= bm.tBeforeIdx) 1 else -1
                    var idx = bm.tBeforeIdx
                    while (true) {
                        val f = tf[idx.coerceIn(0, n - 1)]
                        trunkEdgePts.add(
                            Vec3(
                                f.pos.x + f.right.x * bm.trunkCenterSideSign * f.halfWidthM,
                                f.pos.y,
                                f.pos.z + f.right.z * bm.trunkCenterSideSign * f.halfWidthM
                            )
                        )
                        if (idx == bm.tAfterIdx) break
                        idx += step
                    }
                }
            } else if (trunkRoadAfter != null) {
                // Mannuthy 4-Way split across Swaraj->Mannuthy and Mannuthy->Peechi
                val wf = trunkRoad.frames
                for (idx in bm.tBeforeIdx until wf.size) {
                    val f = wf[idx]
                    trunkEdgePts.add(
                        Vec3(
                            f.pos.x + f.right.x * bm.trunkBeforeSideSign * f.halfWidthM,
                            f.pos.y,
                            f.pos.z + f.right.z * bm.trunkBeforeSideSign * f.halfWidthM
                        )
                    )
                }
                val ef = trunkRoadAfter.frames
                for (idx in 1..bm.tAfterIdx.coerceAtMost(ef.size - 1)) {
                    val f = ef[idx]
                    trunkEdgePts.add(
                        Vec3(
                            f.pos.x + f.right.x * bm.trunkAfterSideSign * f.halfWidthM,
                            f.pos.y,
                            f.pos.z + f.right.z * bm.trunkAfterSideSign * f.halfWidthM
                        )
                    )
                }
            }
        }
        if (trunkEdgePts.size < 2) {
            // Fallback using tBefore, tCenter, tAfter directly
            trunkEdgePts.clear()
            trunkEdgePts.add(edgePoint(bm.tBefore, bm.trunkBeforeSideSign))
            trunkEdgePts.add(edgePoint(bm.tCenter, bm.trunkCenterSideSign))
            trunkEdgePts.add(edgePoint(bm.tAfter, bm.trunkAfterSideSign))
        }

        // Exact branch throat left/right endpoints matching branchRoad.frames[bThroatIdx]
        val bThroat = bm.bThroat
        val bBeforePt = edgePoint(bThroat, bm.bBeforeSign)
        val bAfterPt = edgePoint(bThroat, bm.bAfterSign)
        val tBeforeEdge = trunkEdgePts.first()
        val tAfterEdge = trunkEdgePts.last()

        // Smooth C1-tangent-aligned corner fillets:
        //  - At tBeforeEdge, the curve departs along the trunk toward the junction (+tBefore.tangent, or reversed if tAfterIdx < tBeforeIdx)
        //  - At tAfterEdge, the curve departs backward along the trunk toward the junction (-tAfter.tangent)
        //  - At bBeforePt / bAfterPt, the curve departs from the branch throat toward the trunk junction
        val trunkDirSign = if (bm.trunkRoadId == bm.trunkRoadIdAfter && !trunkRoad?.closedLoop.orFalse() && bm.tAfterIdx < bm.tBeforeIdx) -1f else 1f
        val dirTBefore = Vec3(bm.tBefore.tangent.x * trunkDirSign, 0f, bm.tBefore.tangent.z * trunkDirSign)
        val dirTAfter = Vec3(-bm.tAfter.tangent.x * trunkDirSign, 0f, -bm.tAfter.tangent.z * trunkDirSign)
        val branchToJunctionSign = if (bm.isBranchStart) -1f else 1f
        val dirBranchIntoJunction = Vec3(bThroat.tangent.x * branchToJunctionSign, 0f, bThroat.tangent.z * branchToJunctionSign)

        val cBefore = computeCornerControlPoint(
            pTrunk = tBeforeEdge,
            tTrunk = dirTBefore,
            pBranch = bBeforePt,
            tBranch = dirBranchIntoJunction,
            fallbackMid = edgePoint(bm.tCenter, bm.trunkCenterSideSign)
        )
        val cAfter = computeCornerControlPoint(
            pTrunk = tAfterEdge,
            tTrunk = dirTAfter,
            pBranch = bAfterPt,
            tBranch = dirBranchIntoJunction,
            fallbackMid = edgePoint(bm.tCenter, bm.trunkCenterSideSign)
        )

        val steps = 16
        val curveBefore = sampleTerminalFillet(tBeforeEdge, cBefore, bBeforePt, steps, dirTBefore, dirBranchIntoJunction)
        val curveAfter = sampleTerminalFillet(tAfterEdge, cAfter, bAfterPt, steps, dirTAfter, dirBranchIntoJunction)

        // 2. Watertight Asphalt Bellmouth Polygon Fan from exact interior centroid (zero cracks along EVERY boundary edge!)
        val polyRing = ArrayList<Vec3>(trunkEdgePts.size + steps * 2 + 2)
        // Walk: trunkEdgePts[0..end] -> curveAfter[1..end] -> bThroat center -> curveBefore[end..1]
        for (p in trunkEdgePts) polyRing.add(p)
        for (k in 1..steps) polyRing.add(curveAfter[k])
        polyRing.add(bThroat.pos) // Exact shared center vertex of bThroat!
        for (k in steps downTo 1) polyRing.add(curveBefore[k])

        var sumX = 0f; var sumY = 0f; var sumZ = 0f
        for (p in polyRing) {
            sumX += p.x; sumY += p.y; sumZ += p.z
        }
        val invN = 1f / polyRing.size.coerceAtLeast(1)
        val midPt = Vec3(sumX * invN, ShoranurRailwaySystem.computeRoadSurfaceY(sumX * invN, sumZ * invN), sumZ * invN)

        for (i in 0 until polyRing.size) {
            val a = polyRing[i]
            val b = polyRing[(i + 1) % polyRing.size]
            val dA = hypot(a.x - midPt.x, a.z - midPt.z)
            val dB = hypot(b.x - midPt.x, b.z - midPt.z)
            // Keep interior bellmouth u in [0..0.32] so outer edge dust never creates orange-brown radial fan smears on junctions!
            buf.emitTri(
                midPt.x, midPt.y, midPt.z, 0f, 0f,
                a.x, a.y, a.z, 0.32f, dA,
                b.x, b.y, b.z, 0.32f, dB,
                0f, 1f, 0f, ASPHALT_R, ASPHALT_G, ASPHALT_B, asphaltMat
            )
        }

        // 3. Sweep Continuous Curved White Edge Lines + 3D Kerbs + Drains/Footpaths/Shoulders + Collision Barriers along BOTH corner curves!
        val urban = isUrbanTownRoad(branchRoad.id, branchRoad.roadType, bm.centerPos.x, bm.centerPos.z) ||
            (trunkRoad != null && isUrbanTownRoad(trunkRoad.id, trunkRoad.roadType, bm.centerPos.x, bm.centerPos.z))
        val isHwKerb = isHighwayBlackYellowKerb(branchRoad.roadType, branchRoad.id) ||
            (trunkRoad != null && isHighwayBlackYellowKerb(trunkRoad.roadType, trunkRoad.id))
        val inElevated = bm.centerPos.y > 0.42f

        // Pre-filter nearby OTHER roads & neighboring bellmouths so multi-leg junctions / Y-forks
        // (e.g. Peechi Dam Entry+Exit) never emit a corner kerb or barrier across an adjacent lane!
        val cxBm = bm.centerPos.x
        val czBm = bm.centerPos.z
        val nearbyOtherRoads = allRoads.filter { other ->
            other.id != branchRoad.id &&
                other.id != trunkRoad?.id &&
                other.id != trunkRoadAfter?.id &&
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
            // 1. Check against any adjacent third road's carriageway
            for (other in nearbyOtherRoads) {
                for (of in other.frames) {
                    val dx = px - of.pos.x
                    val dz = pz - of.pos.z
                    val clearR = of.halfWidthM + 0.15f + extraMarginM
                    if (dx * dx + dz * dz < clearR * clearR) return true
                }
            }
            // 2. Check against any neighboring bellmouth mouth (e.g. Y-fork twin branch at Peechi Dam)
            for (ob in nearbyOtherBellmouths) {
                val mx = (ob.bThroat.pos.x + ob.tCenter.pos.x) * 0.5f
                val mz = (ob.bThroat.pos.z + ob.tCenter.pos.z) * 0.5f
                val dx = px - mx
                val dz = pz - mz
                val clearR = ob.bThroat.halfWidthM + 0.35f + extraMarginM
                if (dx * dx + dz * dz < clearR * clearR) return true
            }
            if (BusTerminalRegistry.isInsideAnyTerminalApron(px, pz, marginM = 1.6f)) return true
            return false
        }

        // Compute maximum safe outward platform/kerb width at a corner sample so diverging footpaths
        // smoothly taper instead of ever crossing another road's carriageway or another corner kerb!
        fun maxSafeOutwardRadiusAt(px: Float, pz: Float, ox: Float, oz: Float): Float {
            var limit = 999f
            for (other in nearbyOtherRoads) {
                for (of in other.frames) {
                    val dx = of.pos.x - px
                    val dz = of.pos.z - pz
                    val proj = dx * ox + dz * oz
                    if (proj <= 0f) continue
                    val dist = hypot(dx, dz)
                    val clear = (dist - of.halfWidthM - 0.18f).coerceAtLeast(0.45f)
                    if (clear < limit) limit = clear
                }
            }
            return limit
        }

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

            // Match exact focal radius of the adjoining trunk segment at k=0 and branch segment at k=nPts-1
            // so the bellmouth platform welds with 0.000m width step to both connecting road platforms!
            val tOwner = if (isBeforeCorner) trunkRoad else (trunkRoadAfter ?: trunkRoad)
            val tAnchorIdx = if (isBeforeCorner) bm.tBeforeIdx else bm.tAfterIdx
            val tAdjStep = if (isBeforeCorner) -1 else 1
            val startFocalLimit = if (tOwner != null && tAnchorIdx in tOwner.frames.indices) {
                val adjIdx = if (tOwner.closedLoop) {
                    (tAnchorIdx + tAdjStep + tOwner.frames.size) % tOwner.frames.size
                } else {
                    (tAnchorIdx + tAdjStep).coerceIn(0, tOwner.frames.lastIndex)
                }
                if (adjIdx != tAnchorIdx) {
                    val fA = tOwner.frames[min(tAnchorIdx, adjIdx)]
                    val fB = tOwner.frames[max(tAnchorIdx, adjIdx)]
                    computeSegmentFocalRadius(
                        fA.pos.x + fA.right.x * trunkSgn * fA.halfWidthM,
                        fA.pos.z + fA.right.z * trunkSgn * fA.halfWidthM,
                        fA.right.x * trunkSgn,
                        fA.right.z * trunkSgn,
                        fB.pos.x + fB.right.x * trunkSgn * fB.halfWidthM,
                        fB.pos.z + fB.right.z * trunkSgn * fB.halfWidthM,
                        fB.right.x * trunkSgn,
                        fB.right.z * trunkSgn
                    )
                } else 999f
            } else 999f

            val bAnchorIdx = bm.bThroatIdx
            val bAdjIdx = (bAnchorIdx + if (bm.isBranchStart) 1 else -1).coerceIn(0, branchRoad.frames.lastIndex)
            val endFocalLimit = if (bAnchorIdx in branchRoad.frames.indices && bAdjIdx != bAnchorIdx) {
                val fA = branchRoad.frames[min(bAnchorIdx, bAdjIdx)]
                val fB = branchRoad.frames[max(bAnchorIdx, bAdjIdx)]
                computeSegmentFocalRadius(
                    fA.pos.x + fA.right.x * branchSgn * fA.halfWidthM,
                    fA.pos.z + fA.right.z * branchSgn * fA.halfWidthM,
                    fA.right.x * branchSgn,
                    fA.right.z * branchSgn,
                    fB.pos.x + fB.right.x * branchSgn * fB.halfWidthM,
                    fB.pos.z + fB.right.z * branchSgn * fB.halfWidthM,
                    fB.right.x * branchSgn,
                    fB.right.z * branchSgn
                )
            } else 999f

            val rawSamples = ArrayList<EdgeSample>(nPts)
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
                    ox = nStartX
                    oz = nStartZ
                } else if (k == nPts - 1) {
                    ox = nEndX
                    oz = nEndZ
                } else {
                    val pPrev = curve[k - 1]
                    val pNext = curve[k + 1]
                    val tx = pNext.x - pPrev.x
                    val tz = pNext.z - pPrev.z
                    val tLen = hypot(tx, tz).coerceAtLeast(1e-4f)
                    var gx = tz / tLen
                    var gz = -tx / tLen
                    // Orient normal strictly along the monotonic outward reference (nStart -> nEnd), never using p - midPt!
                    if (gx * refOutX + gz * refOutZ < 0f) {
                        gx = -gx
                        gz = -gz
                    }
                    val bx = gx * 0.72f + refOutX * 0.28f
                    val bz = gz * 0.72f + refOutZ * 0.28f
                    val bLen = hypot(bx, bz).coerceAtLeast(1e-4f)
                    ox = bx / bLen
                    oz = bz / bLen
                }
                var roadLimit = maxSafeOutwardRadiusAt(p.x, p.z, ox, oz)
                if (k == 0) roadLimit = min(roadLimit, startFocalLimit)
                if (k == nPts - 1) roadLimit = min(roadLimit, endFocalLimit)
                rawSamples.add(EdgeSample(p.x, p.y, p.z, ox, oz, distAcc, roadLimit))
            }
            val samples = attachNonCrossingRadii(rawSamples)

            // Emit continuous curved 3D kerb + drain/footpath/shoulder + curved white edge line + barrier segments
            for (k in 0 until nPts - 1) {
                val s0 = samples[k]
                val s1 = samples[k + 1]
                val midX = (s0.x + s1.x) * 0.5f
                val midZ = (s0.z + s1.z) * 0.5f
                if (isCornerPointObstructingLane(s0.x, s0.z) ||
                    isCornerPointObstructingLane(midX, midZ) ||
                    isCornerPointObstructingLane(s1.x, s1.z)
                ) {
                    // Never emit a kerb, footpath slab, or white edge line inside any driving lane
                    continue
                }

                emitEdgeProfileSegment(
                    buf, s0, s1,
                    urban = urban,
                    highwayBlackYellow = isHwKerb,
                    emitDrainAndFootpath = urban && !inElevated,
                    emitLateriteShoulder = !urban && !inElevated,
                    kerbMat = kerbMat, drainMat = drainMat, footpathMat = footpathMat, lateriteMat = lateriteMat
                )

                // Curved solid white edge line 0.36m inward from bellmouth edge
                val in0 = 0.28f; val in1 = 0.45f
                buf.emitQuad(
                    s0.x - s0.outX * in0, s0.y, s0.z - s0.outZ * in0, 0f, s0.distM,
                    s0.x - s0.outX * in1, s0.y, s0.z - s0.outZ * in1, 1f, s0.distM,
                    s1.x - s1.outX * in1, s1.y, s1.z - s1.outZ * in1, 1f, s1.distM,
                    s1.x - s1.outX * in0, s1.y, s1.z - s1.outZ * in0, 0f, s1.distM,
                    0f, 1f, 0f, PAINT_WHITE_R, PAINT_WHITE_G, PAINT_WHITE_B, paintMat
                )

                // Continuous curved corner kerb collider so the bus slides smoothly around junction corners!
                val bOut = if (urban) 0.72f else 1.25f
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
                            x0 = bx0,
                            z0 = bz0,
                            x1 = bx1,
                            z1 = bz1,
                            halfThick = 0.55f,
                            label = "Junction Corner Kerb"
                        )
                    )
                }
            }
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
        bellmouths: List<RoadJunctionBellmouth>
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
        val paintMat = packMatBias(MAT_PAINT, -0.014f)
        val kerbMat = packMatBias(MAT_KERB, -0.002f)
        val drainMat = packMatBias(MAT_DRAIN_SLAB, -0.001f)
        val footpathMat = packMatBias(MAT_FOOTPATH, -0.001f)
        val lateriteMat = packMatBias(MAT_LATERITE_SHOULDER, 0.002f)

        // The access carriageway already overlaps the flush apron at this open end.
        if (BusTerminalRegistry.isTerminalGateEndCap(cap.roadId, cap.isStart)) return

        val urban = isUrbanTownRoad(cap.roadId, cap.roadType, cx, cz)
        val segs = 10
        val depth = hw.coerceIn(5.0f, 11.0f)

        // Collect nearby other roads & bellmouth throats so a Y-fork terminus (e.g. Peechi Dam Entry/Exit)
        // stays 100% open to turning buses while outer non-connecting arc edges remain sealed!
        val nearbyRoads = roads.filter { other ->
            other.id != cap.roadId && other.frames.any { of ->
                val dx = of.pos.x - cx
                val dz = of.pos.z - cz
                dx * dx + dz * dz < (depth + hw + 24f) * (depth + hw + 24f)
            }
        }
        val nearbyBellmouths = bellmouths.filter { bm ->
            val dx = bm.tCenter.pos.x - cx
            val dz = bm.tCenter.pos.z - cz
            dx * dx + dz * dz < (depth + hw + 28f) * (depth + hw + 28f)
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
            // Angle from -PI/2 (-perp) through 0 (+out) to +PI/2 (+perp)
            val ang = -PI.toFloat() * 0.5f + (k.toFloat() / segs) * PI.toFloat()
            val sa = sin(ang) // -1 .. +1 along perp
            val ca = cos(ang) // 0 .. 1 .. 0 along out
            val px = cx + perpX * (sa * hw) + out.x * (ca * depth)
            val pz = cz + perpZ * (sa * hw) + out.z * (ca * depth)
            val py = ShoranurRailwaySystem.computeRoadSurfaceY(px, pz)
            val ox = perpX * sa + out.x * ca
            val oz = perpZ * sa + out.z * ca
            val oLen = hypot(ox, oz).coerceAtLeast(1e-4f)
            if (k > 0) distAcc += hypot(px - arcPts[k - 1].x, pz - arcPts[k - 1].z)
            arcPts.add(EdgeSample(px, py, pz, ox / oLen, oz / oLen, distAcc))
        }

        // 1. Watertight asphalt turnaround fan sharing exact end-frame center & left/right vertices
        for (k in 0 until segs) {
            val a = arcPts[k]
            val b = arcPts[k + 1]
            // Use clean interior asphalt UV u = 0.32f (no orange-brown radial smear)
            buf.emitTri(
                cx, cy, cz, 0f, f.cumulativeDist,
                a.x, a.y, a.z, 0.32f, a.distM,
                b.x, b.y, b.z, 0.32f, b.distM,
                0f, 1f, 0f, ASPHALT_R, ASPHALT_G, ASPHALT_B, asphaltMat
            )

            // Leave connecting branch mouths completely open (no raised kerb or barrier blocking turning buses!)
            val midX = (a.x + b.x) * 0.5f
            val midZ = (a.z + b.z) * 0.5f
            if (isArcPointCrossingBranch(a.x, a.z) ||
                isArcPointCrossingBranch(midX, midZ) ||
                isArcPointCrossingBranch(b.x, b.z)
            ) {
                continue
            }

            // 2. Continuous 3D kerb + footpath/shoulder around the entire turnaround arc
            emitEdgeProfileSegment(
                buf, a, b,
                urban = urban,
                highwayBlackYellow = true, // Always high-visibility black-and-yellow warning kerb at road ends
                emitDrainAndFootpath = urban,
                emitLateriteShoulder = !urban,
                kerbMat = kerbMat, drainMat = drainMat, footpathMat = footpathMat, lateriteMat = lateriteMat
            )

            // 3. Curved white edge line inside turnaround
            buf.emitQuad(
                a.x - a.outX * 0.28f, a.y, a.z - a.outZ * 0.28f, 0f, a.distM,
                a.x - a.outX * 0.45f, a.y, a.z - a.outZ * 0.45f, 1f, a.distM,
                b.x - b.outX * 0.45f, b.y, b.z - b.outZ * 0.45f, 1f, b.distM,
                b.x - b.outX * 0.28f, b.y, b.z - b.outZ * 0.28f, 0f, b.distM,
                0f, 1f, 0f, PAINT_WHITE_R, PAINT_WHITE_G, PAINT_WHITE_B, paintMat
            )

            // 4. Solid end-cap barrier so the bus cannot drive off the end of the road
            barriers.add(
                RoadsideBarrierInput(
                    x0 = a.x + a.outX * 0.65f,
                    z0 = a.z + a.outZ * 0.65f,
                    x1 = b.x + b.outX * 0.65f,
                    z1 = b.z + b.outZ * 0.65f,
                    halfThick = 0.60f,
                    label = "Road Terminus Kerb"
                )
            )
        }

        // 5. Raised kerbed central traffic island with lush green grass interior inside wide turnaround loops
        if (hw >= 7.5f && nearbyRoads.isEmpty()) {
            val islR = (hw - 4.4f).coerceIn(1.4f, 4.8f)
            val islCx = cx + out.x * (depth * 0.38f)
            val islCz = cz + out.z * (depth * 0.38f)
            val islY = cy + 0.16f
            val plazaGrassMat = packMatBias(MAT_PLAZA, -0.004f)
            val islSegs = 12
            for (k in 0 until islSegs) {
                val a0 = (k.toFloat() / islSegs) * 2f * PI.toFloat()
                val a1 = ((k + 1).toFloat() / islSegs) * 2f * PI.toFloat()
                val x0 = islCx + cos(a0) * islR; val z0 = islCz + sin(a0) * islR
                val x1 = islCx + cos(a1) * islR; val z1 = islCz + sin(a1) * islR
                val isYellow = (k and 1) == 0
                val kr = if (isYellow) KERB_YELLOW_R else KERB_BLACK_R
                val kg = if (isYellow) KERB_YELLOW_G else KERB_BLACK_G
                val kb = if (isYellow) KERB_YELLOW_B else KERB_BLACK_B
                // Kerb ring
                buf.emitAutoNormalQuad(
                    x0, cy, z0, 0f, 0f,
                    x1, cy, z1, 1f, 0f,
                    x1, islY, z1, 1f, 1f,
                    x0, islY, z0, 0f, 1f,
                    kr, kg, kb, kerbMat, preferUpY = false
                )
                // Lush Bermuda grass planted interior (never flat brown!)
                buf.emitTri(
                    islCx, islY, islCz, 0.5f, 0.5f,
                    x0, islY, z0, 0f, 1f,
                    x1, islY, z1, 1f, 1f,
                    0f, 1f, 0f, 0.22f, 0.44f, 0.14f, plazaGrassMat
                )
            }
        }

        // 6. Low-LOD 2.2 km Outskirts Highway Continuation beyond map-boundary terminations so roads never look closed or cut off!
        val isMapBoundaryEnd =
            (cap.roadId == "ROAD_NH544_KUTHIRAN_EAST_PALAKKAD" && !cap.isStart) ||
                (cap.roadId == "ROAD_NH544_PALIYEKKARA_TO_CHALAKUDY" && !cap.isStart) ||
                (cap.roadId == "ROAD_NH66_CHAVAKKAD_TO_TRIPRAYAR" && cap.isStart) ||
                (cap.roadId == "ROAD_NH66_TRIPRAYAR_TO_KOTTAPURAM" && !cap.isStart) ||
                (cap.roadId == "ROAD_THRISSUR_TO_SHORANUR" && !cap.isStart) ||
                (cap.roadId == "ROAD_MANNUTHY_TO_PEECHI_DAM" && !cap.isStart) ||
                (cap.roadId == "ROAD_SAKTHAN_TO_OLLUR" && !cap.isStart)
        if (isMapBoundaryEnd) {
            // Road-work / check-post diversion chevron barricade boards across the outbound throat
            val bY0 = cy + 0.15f
            val bY1 = cy + 1.15f
            val barZ = depth + 0.45f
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
            var prevEx = cx + out.x * (depth + 0.30f)
            var prevEz = cz + out.z * (depth + 0.30f)
            var prevEy = cy
            var prevRx = perpX
            var prevRz = perpZ
            var prevDist = f.cumulativeDist + depth
            for (s in 1..extSteps) {
                val t = s.toFloat() / extSteps
                val along = (depth + 0.30f) + extLenM * t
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
    private fun emitJunctionZebraCrossingsAndArrows(
        buf: DynamicFloatBuffer,
        roads: List<ThrissurOsmRoad>,
        bellmouths: List<RoadJunctionBellmouth>
    ) {
        val paintMat = packMatBias(MAT_PAINT, -0.015f)
        val roadById = roads.associateBy { it.id }

        for (bm in bellmouths) {
            val branch = roadById[bm.branchRoadId] ?: continue
            val frames = branch.frames
            if (BusTerminalRegistry.isTerminalAccessRoad(branch.id)) {
                if (BusTerminalRegistry.isTerminalExitRoad(branch.id) && !bm.isBranchStart) {
                    val approach = frames[bm.bThroatIdx.coerceIn(0, frames.lastIndex)]
                    emitZebraCrossingAtFrame(buf, approach, paintMat, intoJunctionSign = +1f, isOneWay = true)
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
                // Approach direction INTO the junction is (-dir * tangent)
                val intoDir = if (bm.isBranchStart) af.tangent * -1f else af.tangent
                val laneLat = (af.halfWidthM * 0.48f).coerceIn(2.0f, 3.6f)
                // Indian LHT: traffic approaching the junction uses the LEFT lane relative to intoDir!
                val intoRight = Vec3(intoDir.z, 0f, -intoDir.x)
                val arrowCenter = Vec3(
                    af.pos.x - intoRight.x * laneLat,
                    af.pos.y,
                    af.pos.z - intoRight.z * laneLat
                )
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
        val stripeLen = 3.2f
        val halfLen = stripeLen * 0.5f
        val stripeW = 0.48f
        val pitch = 1.04f
        val usableHalfW = (f.halfWidthM - 0.72f).coerceAtLeast(1.8f)
        var lat = -usableHalfW + stripeW * 0.5f
        while (lat <= usableHalfW - stripeW * 0.5f) {
            if (f.medianHalfWidthM > 0.25f && abs(lat) < f.medianHalfWidthM + 0.35f) {
                lat += pitch
                continue
            }
            val l0 = lat - stripeW * 0.5f
            val l1 = lat + stripeW * 0.5f
            val x0 = f.pos.x - f.tangent.x * halfLen + f.right.x * l0
            val z0 = f.pos.z - f.tangent.z * halfLen + f.right.z * l0
            val x1 = f.pos.x - f.tangent.x * halfLen + f.right.x * l1
            val z1 = f.pos.z - f.tangent.z * halfLen + f.right.z * l1
            val x2 = f.pos.x + f.tangent.x * halfLen + f.right.x * l1
            val z2 = f.pos.z + f.tangent.z * halfLen + f.right.z * l1
            val x3 = f.pos.x + f.tangent.x * halfLen + f.right.x * l0
            val z3 = f.pos.z + f.tangent.z * halfLen + f.right.z * l0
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

        // Stop line bar 1.0m back from zebra on the APPROACHING side (Indian LHT: left approaching half for 2-way roads)
        val stopOff = halfLen + 0.95f
        val sw = 0.34f
        val backTx = -f.tangent.x * intoJunctionSign
        val backTz = -f.tangent.z * intoJunctionSign
        // For intoJunctionSign == +1, driver's left is -f.right (lat in [-usableHalfW, -median]);
        // for intoJunctionSign == -1, driver's left is +f.right (lat in [+median, +usableHalfW]).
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
        val sx0 = f.pos.x + backTx * (stopOff + sw) + f.right.x * latStart
        val sz0 = f.pos.z + backTz * (stopOff + sw) + f.right.z * latStart
        val sx1 = f.pos.x + backTx * (stopOff + sw) + f.right.x * latEnd
        val sz1 = f.pos.z + backTz * (stopOff + sw) + f.right.z * latEnd
        val sx2 = f.pos.x + backTx * stopOff + f.right.x * latEnd
        val sz2 = f.pos.z + backTz * stopOff + f.right.z * latEnd
        val sx3 = f.pos.x + backTx * stopOff + f.right.x * latStart
        val sz3 = f.pos.z + backTz * stopOff + f.right.z * latStart
        val y = f.pos.y + 0.014f
        buf.emitQuad(
            sx0, y, sz0, 0f, 0f,
            sx1, y, sz1, 1f, 0f,
            sx2, y, sz2, 1f, 1f,
            sx3, y, sz3, 0f, 1f,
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
        val y0a = y0 + c0 * (1f - (abs(l0a) / hw0).coerceIn(0f, 1f)) + 0.008f
        val y0b = y0 + c0 * (1f - (abs(l0b) / hw0).coerceIn(0f, 1f)) + 0.008f
        val y1a = y1 + c1 * (1f - (abs(l1a) / hw1).coerceIn(0f, 1f)) + 0.008f
        val y1b = y1 + c1 * (1f - (abs(l1b) / hw1).coerceIn(0f, 1f)) + 0.008f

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
        var cycleStart = kotlin.math.floor(dStart / period) * period
        while (cycleStart < dEnd) {
            val a = max(dStart, cycleStart)
            val bDist = min(dEnd, cycleStart + dashLenM)
            if (bDist - a > 0.01f) {
                val t0 = (a - dStart) / segLen
                val t1 = (bDist - dStart) / segLen
                val cx0 = f0.pos.x + (f1.pos.x - f0.pos.x) * t0
                val cz0 = f0.pos.z + (f1.pos.z - f0.pos.z) * t0
                val cy0 = y0 + (y1 - y0) * t0
                val rx0 = f0.right.x + (f1.right.x - f0.right.x) * t0
                val rz0 = f0.right.z + (f1.right.z - f0.right.z) * t0
                val latA = lat0 + (lat1 - lat0) * t0
                val hwA = (f0.halfWidthM + (f1.halfWidthM - f0.halfWidthM) * t0).coerceAtLeast(1f)
                val crownA = (c0 + (c1 - c0) * t0) * (1f - (abs(latA) / hwA).coerceIn(0f, 1f)) + 0.008f

                val cx1 = f0.pos.x + (f1.pos.x - f0.pos.x) * t1
                val cz1 = f0.pos.z + (f1.pos.z - f0.pos.z) * t1
                val cy1 = y0 + (y1 - y0) * t1
                val rx1 = f0.right.x + (f1.right.x - f0.right.x) * t1
                val rz1 = f0.right.z + (f1.right.z - f0.right.z) * t1
                val latB = lat0 + (lat1 - lat0) * t1
                val hwB = (f0.halfWidthM + (f1.halfWidthM - f0.halfWidthM) * t1).coerceAtLeast(1f)
                val crownB = (c0 + (c1 - c0) * t1) * (1f - (abs(latB) / hwB).coerceIn(0f, 1f)) + 0.008f

                buf.emitQuad(
                    cx0 + rx0 * (latA - halfW), cy0 + crownA, cz0 + rz0 * (latA - halfW), 0f, a,
                    cx0 + rx0 * (latA + halfW), cy0 + crownA, cz0 + rz0 * (latA + halfW), 1f, a,
                    cx1 + rx1 * (latB + halfW), cy1 + crownB, cz1 + rz1 * (latB + halfW), 1f, bDist,
                    cx1 + rx1 * (latB - halfW), cy1 + crownB, cz1 + rz1 * (latB - halfW), 0f, bDist,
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
    private fun appendConvertedLegacyPlazas(buf: DynamicFloatBuffer, legacy8: FloatArray) {
        val vertCount = legacy8.size / 8
        if (vertCount < 3) return
        buf.ensure(vertCount * FLOATS_PER_VERTEX)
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

    private fun computeCornerControlPoint(
        pTrunk: Vec3,
        tTrunk: Vec3,
        pBranch: Vec3,
        tBranch: Vec3,
        fallbackMid: Vec3
    ): Vec3 {
        val dx = pBranch.x - pTrunk.x
        val dz = pBranch.z - pTrunk.z
        val chordSq = dx * dx + dz * dz
        val chord = sqrt(chordSq).coerceAtLeast(1e-3f)
        // Orient both tangent rays strictly inward toward the opposite endpoint so the corner handle
        // is guaranteed C1-smooth and convex without backward loops or sharp V-kinks!
        val dirT = if (tTrunk.x * dx + tTrunk.z * dz >= 0f) tTrunk else Vec3(-tTrunk.x, 0f, -tTrunk.z)
        val dirB = if (tBranch.x * (-dx) + tBranch.z * (-dz) >= 0f) tBranch else Vec3(-tBranch.x, 0f, -tBranch.z)
        val det = dirT.x * dirB.z - dirT.z * dirB.x
        if (abs(det) > 0.14f) {
            // Solve pTrunk + s * dirT = pBranch + r * dirB  =>  s * dirT - r * dirB = pBranch - pTrunk
            val s = (dx * (-dirB.z) - dz * (-dirB.x)) / (-det)
            val r = (dirT.x * dz - dirT.z * dx) / (-det)
            if (s > 0.12f * chord && r > 0.12f * chord && s <= 0.85f * chord && r <= 0.85f * chord) {
                val ix = pTrunk.x + dirT.x * s
                val iz = pTrunk.z + dirT.z * s
                return Vec3(ix, ShoranurRailwaySystem.computeRoadSurfaceY(ix, iz), iz)
            }
        }
        val armLen = (chord * 0.36f).coerceIn(1.2f, 9.0f)
        val ax = pTrunk.x + dirT.x * armLen
        val az = pTrunk.z + dirT.z * armLen
        val bx = pBranch.x + dirB.x * armLen
        val bz = pBranch.z + dirB.z * armLen
        val mx = (ax + bx) * 0.42f + fallbackMid.x * 0.16f
        val mz = (az + bz) * 0.42f + fallbackMid.z * 0.16f
        return Vec3(mx, ShoranurRailwaySystem.computeRoadSurfaceY(mx, mz), mz)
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

    private fun sampleTerminalFillet(
        start: Vec3,
        corner: Vec3,
        end: Vec3,
        steps: Int,
        dirStart: Vec3? = null,
        dirEnd: Vec3? = null
    ): List<Vec3> {
        val chord = hypot(end.x - start.x, end.z - start.z).coerceAtLeast(1e-3f)
        val a: Vec3
        val b: Vec3
        if (dirStart != null && dirEnd != null) {
            val sLen = hypot(dirStart.x, dirStart.z).coerceAtLeast(1e-4f)
            val eLen = hypot(dirEnd.x, dirEnd.z).coerceAtLeast(1e-4f)
            val sx = dirStart.x / sLen; val sz = dirStart.z / sLen
            val ex = dirEnd.x / eLen; val ez = dirEnd.z / eLen
            val dx = end.x - start.x; val dz = end.z - start.z
            val det = sx * ez - sz * ex
            val sRay = if (abs(det) > 0.12f) (dx * (-ez) - dz * (-ex)) / (-det) else -1f
            val rRay = if (abs(det) > 0.12f) (sx * dz - sz * dx) / (-det) else -1f
            if (sRay > 0.08f * chord && rRay > 0.08f * chord && sRay <= 0.95f * chord && rRay <= 0.95f * chord) {
                a = Vec3(start.x + sx * (sRay * 0.5522848f), start.y, start.z + sz * (sRay * 0.5522848f))
                b = Vec3(end.x + ex * (rRay * 0.5522848f), end.y, end.z + ez * (rRay * 0.5522848f))
            } else {
                val handleLen = (chord * 0.35f).coerceIn(0.6f, 8.5f)
                a = Vec3(start.x + sx * handleLen, start.y, start.z + sz * handleLen)
                b = Vec3(end.x + ex * handleLen, end.y, end.z + ez * handleLen)
            }
        } else {
            val startArm = corner - start
            val endArm = corner - end
            a = start + startArm * 0.5522848f
            b = end + endArm * 0.5522848f
        }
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
