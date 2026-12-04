package com.bharatbussim.game.scenery

import com.bharatbussim.game.model.RoadEndCap
import com.bharatbussim.game.model.RoadFrame
import com.bharatbussim.game.model.RoadJunctionBellmouth
import com.bharatbussim.game.model.RoadMergeGore
import com.bharatbussim.game.model.ThrissurOsmRoad
import com.bharatbussim.game.model.ThrissurRoadRepository
import com.bharatbussim.game.scenery.trees.KeralaTreeSpeciesCatalog
import com.bharatbussim.game.ui.ShoranurRailwaySystem
import com.bharatbussim.game.ui.ThrissurFuelStationSystem
import com.bharatbussim.game.ui.Zone2Nh544KuthiranRenderer
import com.bharatbussim.game.ui.Zone3Nh544SouthRenderer
import com.bharatbussim.game.ui.Zone4KoleRailHeritageRenderer
import com.bharatbussim.game.ui.Zone5Nh66CoastalRenderer
import java.util.Locale
import java.util.concurrent.Callable
import java.util.concurrent.Executors
import java.util.concurrent.Future
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.cos
import kotlin.math.floor
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin
import kotlin.math.sqrt

internal enum class BlankReason {
    NO_FRONT_15M_COVERAGE,
    EDGE_GAP_GT_HALF_M,
    RAY_LEAK_TO_TERRAIN_OR_SKY,
    COMBINED
}

internal data class BlankRoadsideSegment(
    val roadId: String,
    val roadName: String,
    val side: Int, // -1 left, +1 right
    val startDistM: Float,
    val endDistM: Float,
    val lengthM: Float,
    val maxGapWidthM: Float,
    val zoneOrTownName: String,
    val neighborLandUse: String,
    val primaryLandUse: LandUseSegmentType,
    val townId: KeralaTownId?,
    val reason: BlankReason,
    val failedFront15mSteps: Int,
    val failedEdgeGapSteps: Int,
    val failedRayLeakCount: Int,
    val worldPoints: List<Pair<Float, Float>>
)

internal data class LeakingRaySpec(
    val roadId: String,
    val side: Int,
    val distM: Float,
    val angleDeg: Float,
    val ox: Float,
    val oy: Float,
    val oz: Float,
    val dx: Float,
    val dz: Float,
    val primaryLandUse: LandUseSegmentType,
    val townId: KeralaTownId?
)

internal data class RoadsideCoverageReport(
    val totalRoadsAudited: Int,
    val totalRoadEdgesAudited: Int,
    val totalAuditedLengthM: Float,
    val totalBlankSegments: Int,
    val totalBlankLengthM: Float,
    val maxEdgeGapM: Float,
    val totalRayCasts: Int,
    val totalRayLeaks: Int,
    val segments: List<BlankRoadsideSegment>,
    val summaryByLandUse: Map<LandUseSegmentType, Pair<Int, Float>>,
    val summaryByZone: Map<String, Pair<Int, Float>>,
    val worstSegments: List<BlankRoadsideSegment>,
    val leakingRays: List<LeakingRaySpec> = emptyList()
) {
    fun toMarkdownReport(title: String = "Kerala Roadside Coverage Audit Report"): String = buildString {
        appendLine("# $title")
        appendLine()
        appendLine("## Executive Summary")
        appendLine("| Metric | Value |")
        appendLine("| --- | ---: |")
        appendLine("| Roads Audited | $totalRoadsAudited |")
        appendLine("| Road Sides Audited | $totalRoadEdgesAudited |")
        appendLine("| Total Audited Edge Length | ${String.format(Locale.US, "%.1f m", totalAuditedLengthM)} |")
        appendLine("| Total Blank Segments | $totalBlankSegments |")
        appendLine("| Total Blank Length | ${String.format(Locale.US, "%.1f m", totalBlankLengthM)} |")
        val blankPct = if (totalAuditedLengthM > 0f) (totalBlankLengthM / totalAuditedLengthM) * 100f else 0f
        appendLine("| Blank Percentage | ${String.format(Locale.US, "%.2f%%", blankPct)} |")
        appendLine("| Worst Edge Gap (> 0.5 m) | ${String.format(Locale.US, "%.2f m", maxEdgeGapM)} |")
        appendLine("| Total 80 m Rays Cast | $totalRayCasts |")
        appendLine("| Rays Leaking to Bare Ground / Sky | $totalRayLeaks |")
        appendLine()

        appendLine("## Summary by Land-Use Type")
        appendLine("| Land-Use Type | Blank Segments | Total Blank Length (m) |")
        appendLine("| --- | ---: | ---: |")
        for (type in LandUseSegmentType.entries) {
            val (cnt, len) = summaryByLandUse[type] ?: (0 to 0f)
            appendLine("| ${type.name} | $cnt | ${String.format(Locale.US, "%.1f", len)} |")
        }
        appendLine()

        appendLine("## Summary by Zone / Town")
        appendLine("| Zone / Town | Blank Segments | Total Blank Length (m) |")
        appendLine("| --- | ---: | ---: |")
        summaryByZone.entries.sortedByDescending { it.value.second }.forEach { (zone, pair) ->
            appendLine("| $zone | ${pair.first} | ${String.format(Locale.US, "%.1f", pair.second)} |")
        }
        appendLine()

        appendLine("## Worst Blank Segments (Top 25)")
        appendLine("| # | Road ID | Side | Start (m) | End (m) | Length (m) | Gap Width (m) | Zone / Town | Neighbour Land-Use | Reason |")
        appendLine("| ---: | --- | --- | ---: | ---: | ---: | ---: | --- | --- | --- |")
        worstSegments.take(25).forEachIndexed { idx, seg ->
            val sideStr = if (seg.side < 0) "L" else "R"
            appendLine(
                "| ${idx + 1} | ${seg.roadId} | $sideStr | " +
                    "${String.format(Locale.US, "%.1f", seg.startDistM)} | " +
                    "${String.format(Locale.US, "%.1f", seg.endDistM)} | " +
                    "${String.format(Locale.US, "%.1f", seg.lengthM)} | " +
                    "${String.format(Locale.US, "%.2f", seg.maxGapWidthM)} | " +
                    "${seg.zoneOrTownName} | ${seg.neighborLandUse} | ${seg.reason.name} |"
            )
        }
        appendLine()

        appendLine("## All Blank Segments (${segments.size})")
        if (segments.isEmpty()) {
            appendLine("_None — 100% of audited roadsides are completely covered with zero gaps > 0.5 m and zero 80 m ray leaks._")
        } else {
            appendLine("| Road ID | Side | Start (m) | End (m) | Length (m) | Gap Width (m) | Zone / Town | Neighbour Land-Use | Reason | Front15mFails | EdgeGapFails | RayLeaks |")
            appendLine("| --- | --- | ---: | ---: | ---: | ---: | --- | --- | --- | ---: | ---: | ---: |")
            for (seg in segments) {
                val sideStr = if (seg.side < 0) "L" else "R"
                appendLine(
                    "| ${seg.roadId} | $sideStr | " +
                        "${String.format(Locale.US, "%.1f", seg.startDistM)} | " +
                        "${String.format(Locale.US, "%.1f", seg.endDistM)} | " +
                        "${String.format(Locale.US, "%.1f", seg.lengthM)} | " +
                        "${String.format(Locale.US, "%.2f", seg.maxGapWidthM)} | " +
                        "${seg.zoneOrTownName} | ${seg.neighborLandUse} | ${seg.reason.name} | " +
                        "${seg.failedFront15mSteps} | ${seg.failedEdgeGapSteps} | ${seg.failedRayLeakCount} |"
                )
            }
        }
    }

    fun toCsvReport(): String = buildString {
        appendLine("road_id,road_name,side,start_m,end_m,length_m,gap_width_m,zone_town,neighbor_land_use,primary_land_use,reason,front15m_fails,edge_gap_fails,ray_leaks")
        for (seg in segments) {
            val sideStr = if (seg.side < 0) "L" else "R"
            val escapedName = seg.roadName.replace(",", ";")
            val escapedZone = seg.zoneOrTownName.replace(",", ";")
            val escapedNb = seg.neighborLandUse.replace(",", ";")
            appendLine(
                "${seg.roadId},$escapedName,$sideStr," +
                    "${String.format(Locale.US, "%.2f", seg.startDistM)}," +
                    "${String.format(Locale.US, "%.2f", seg.endDistM)}," +
                    "${String.format(Locale.US, "%.2f", seg.lengthM)}," +
                    "${String.format(Locale.US, "%.2f", seg.maxGapWidthM)}," +
                    "$escapedZone,$escapedNb,${seg.primaryLandUse.name},${seg.reason.name}," +
                    "${seg.failedFront15mSteps},${seg.failedEdgeGapSteps},${seg.failedRayLeakCount}"
            )
        }
    }
}

/**
 * Exhaustive Data-Driven Roadside Coverage Analyser.
 *
 * Walks EVERY road in [ThrissurOsmRoad] along BOTH sides at 1.0 m steps and verifies:
 * 1. First 15 m depth strip from outer road edge has building footprint, tree trunk/canopy, wall, or planned prop.
 * 2. Adjacent objects along the 0..15 m edge have NO gap exceeding 0.5 m (canopy-edge to canopy-edge for trees,
 *    footprint-edge to footprint-edge for buildings/walls/props).
 * 3. Every 5.0 m along the road, rays cast from driver height (+2.2 m above road) at 0, 20, 45, 70, and 90 deg
 *    to each side hit solid scenery within 80 m before hitting bare terrain or open sky.
 */
internal object KeralaRoadsideCoverageAnalyser {

    private const val STEP_M = 1.0f
    private const val FRONT_STRIP_DEPTH_M = 15.0f
    private const val MAX_ALLOWED_EDGE_GAP_M = 0.50f
    private const val RAY_STEP_ALONG_ROAD_M = 5.0f
    private const val RAY_MAX_DIST_M = 80.0f
    private const val DRIVER_EYE_HEIGHT_M = 2.2f
    private const val CELL_M = 24.0f
    private const val INV_CELL = 1.0f / CELL_M

    private val RAY_ANGLES_DEG = floatArrayOf(0f, 20f, 45f, 70f, 90f)

    private val PALM_SPECIES_PREFIXES = arrayOf(
        "tree_coconut_palm_",
        "tree_arecanut_palm_",
        "tree_toddy_palm_",
        "tree_royal_palm_"
    )

    private val NON_OCCLUDING_MODEL_IDS = setOf(
        "prop_overhead_wire_span",
        "prop_footpath_drain_slab",
        "prop_drain_cover_grate",
        "prop_corner_bollard_post",
        "prop_milestone_stone",
        "prop_garbage_bin",
        "prop_streetlight_single",
        "prop_kseb_electric_pole",
        "flora_fallen_leaves",
        "flora_laterite_rock",
        "flora_fallen_log",
        "flora_paddy_bund",
        "prop_paddy_bund",
        "z1_swaraj_bollard",
        "z1_kulam_corner_lamp",
        "z1_park_bench",
        "z1_maidan_aalthara"
    )

    private sealed class Occluder {
        abstract val cx: Float
        abstract val cz: Float
        abstract val boundR: Float
        abstract val minY: Float
        abstract val maxY: Float

        /** True if 2D point (px, pz) lies inside the plan-view coverage footprint/canopy. */
        abstract fun coversPlan2D(px: Float, pz: Float): Boolean

        /** True if a ray at (px, py, pz) is blocked by this occluder (including vertical height!). */
        abstract fun blocksPoint3D(px: Float, py: Float, pz: Float): Boolean

        /** Exact analytic 2D ray-vs-footprint hit distance in [tMin, tMax] (returns -1f if no hit). */
        abstract fun rayIntersectDist(ox: Float, oz: Float, dx: Float, dz: Float, tMin: Float, tMax: Float): Float

        /** True if this occluder blocks a ray hitting at distance tHit with eye/ground elevations. */
        abstract fun blocksRayAtHit(ox: Float, oz: Float, dx: Float, dz: Float, tHit: Float, horizonY: Float, groundGazeY: Float): Boolean

        /** Half-extent projected along road tangent (tx, tz) for 1D edge-gap calculation. */
        abstract fun tangentHalfSpan(tx: Float, tz: Float): Float

        /** Half-extent projected along road outward normal (nx, nz). */
        abstract fun normalHalfSpan(nx: Float, nz: Float): Float

        class Box(
            override val cx: Float,
            override val cz: Float,
            val cosYaw: Float,
            val sinYaw: Float,
            val halfX: Float,
            val halfZ: Float,
            override val minY: Float,
            override val maxY: Float
        ) : Occluder() {
            override val boundR: Float = hypot(halfX, halfZ)

            override fun coversPlan2D(px: Float, pz: Float): Boolean {
                val dx = px - cx
                val dz = pz - cz
                val lx = dx * cosYaw + dz * sinYaw
                val lz = -dx * sinYaw + dz * cosYaw
                return abs(lx) <= halfX && abs(lz) <= halfZ
            }

            override fun blocksPoint3D(px: Float, py: Float, pz: Float): Boolean {
                if (py < minY - 0.15f || py > maxY + 0.15f) return false
                return coversPlan2D(px, pz)
            }

            override fun rayIntersectDist(ox: Float, oz: Float, dx: Float, dz: Float, tMin: Float, tMax: Float): Float {
                val rx = ox - cx
                val rz = oz - cz
                val lox = rx * cosYaw + rz * sinYaw
                val loz = -rx * sinYaw + rz * cosYaw
                val ldx = dx * cosYaw + dz * sinYaw
                val ldz = -dx * sinYaw + dz * cosYaw

                var t0 = tMin
                var t1 = tMax

                if (abs(ldx) < 1e-6f) {
                    if (abs(lox) > halfX) return -1f
                } else {
                    val inv = 1f / ldx
                    var tx0 = (-halfX - lox) * inv
                    var tx1 = (halfX - lox) * inv
                    if (tx0 > tx1) { val tmp = tx0; tx0 = tx1; tx1 = tmp }
                    if (tx0 > t0) t0 = tx0
                    if (tx1 < t1) t1 = tx1
                    if (t0 > t1) return -1f
                }

                if (abs(ldz) < 1e-6f) {
                    if (abs(loz) > halfZ) return -1f
                } else {
                    val inv = 1f / ldz
                    var tz0 = (-halfZ - loz) * inv
                    var tz1 = (halfZ - loz) * inv
                    if (tz0 > tz1) { val tmp = tz0; tz0 = tz1; tz1 = tmp }
                    if (tz0 > t0) t0 = tz0
                    if (tz1 < t1) t1 = tz1
                    if (t0 > t1) return -1f
                }

                return t0
            }

            override fun blocksRayAtHit(ox: Float, oz: Float, dx: Float, dz: Float, tHit: Float, horizonY: Float, groundGazeY: Float): Boolean {
                val yLo = minY - 0.15f
                val yHi = maxY + 0.15f
                return (horizonY in yLo..yHi) || (groundGazeY in yLo..yHi)
            }

            override fun tangentHalfSpan(tx: Float, tz: Float): Float =
                abs(tx * cosYaw + tz * sinYaw) * halfX + abs(-tx * sinYaw + tz * cosYaw) * halfZ

            override fun normalHalfSpan(nx: Float, nz: Float): Float =
                abs(nx * cosYaw + nz * sinYaw) * halfX + abs(-nx * sinYaw + nz * cosYaw) * halfZ
        }

        class Tree(
            override val cx: Float,
            override val cz: Float,
            val crownRadius: Float,
            val trunkRadius: Float,
            override val minY: Float,
            val crownMinY: Float,
            override val maxY: Float
        ) : Occluder() {
            override val boundR: Float = crownRadius

            override fun coversPlan2D(px: Float, pz: Float): Boolean {
                val dx = px - cx
                val dz = pz - cz
                return dx * dx + dz * dz <= crownRadius * crownRadius
            }

            override fun blocksPoint3D(px: Float, py: Float, pz: Float): Boolean {
                if (py < minY - 0.15f || py > maxY + 0.15f) return false
                val dx = px - cx
                val dz = pz - cz
                val dSq = dx * dx + dz * dz
                if (dSq <= trunkRadius * trunkRadius) return true
                return py >= crownMinY && dSq <= crownRadius * crownRadius
            }

            override fun rayIntersectDist(ox: Float, oz: Float, dx: Float, dz: Float, tMin: Float, tMax: Float): Float {
                val fx = ox - cx
                val fz = oz - cz
                val b = fx * dx + fz * dz
                val c = fx * fx + fz * fz - crownRadius * crownRadius
                val disc = b * b - c
                if (disc < 0f) return -1f
                val sq = sqrt(disc)
                val tEnter = -b - sq
                val tExit = -b + sq
                if (tExit < tMin || tEnter > tMax) return -1f
                return max(tMin, tEnter)
            }

            override fun blocksRayAtHit(ox: Float, oz: Float, dx: Float, dz: Float, tHit: Float, horizonY: Float, groundGazeY: Float): Boolean {
                val yLo = minY - 0.15f
                val yHi = maxY + 0.15f
                if ((horizonY !in yLo..yHi) && (groundGazeY !in yLo..yHi)) return false
                // Check crown vertical span first
                if ((horizonY >= crownMinY && horizonY <= yHi) || (groundGazeY >= crownMinY && groundGazeY <= yHi)) {
                    return true
                }
                // Below crown (e.g. tall palm): check exact ray intersection against trunk cylinder
                val fx = ox - cx
                val fz = oz - cz
                val b = fx * dx + fz * dz
                val c = fx * fx + fz * fz - trunkRadius * trunkRadius
                val disc = b * b - c
                if (disc < 0f) return false
                val sq = sqrt(disc)
                return (-b + sq) >= 2.0f && (-b - sq) <= RAY_MAX_DIST_M
            }

            override fun tangentHalfSpan(tx: Float, tz: Float): Float = crownRadius
            override fun normalHalfSpan(nx: Float, nz: Float): Float = crownRadius
        }

        class FoliageClump(
            override val cx: Float,
            override val cz: Float,
            val radius: Float,
            override val minY: Float,
            override val maxY: Float
        ) : Occluder() {
            override val boundR: Float = radius

            override fun coversPlan2D(px: Float, pz: Float): Boolean {
                val dx = px - cx
                val dz = pz - cz
                return dx * dx + dz * dz <= radius * radius
            }

            override fun blocksPoint3D(px: Float, py: Float, pz: Float): Boolean {
                if (py < minY - 0.2f || py > maxY + 0.25f) return false
                val dx = px - cx
                val dz = pz - cz
                return dx * dx + dz * dz <= radius * radius
            }

            override fun rayIntersectDist(ox: Float, oz: Float, dx: Float, dz: Float, tMin: Float, tMax: Float): Float {
                val fx = ox - cx
                val fz = oz - cz
                val b = fx * dx + fz * dz
                val c = fx * fx + fz * fz - radius * radius
                val disc = b * b - c
                if (disc < 0f) return -1f
                val sq = sqrt(disc)
                val tEnter = -b - sq
                val tExit = -b + sq
                if (tExit < tMin || tEnter > tMax) return -1f
                return max(tMin, tEnter)
            }

            override fun blocksRayAtHit(ox: Float, oz: Float, dx: Float, dz: Float, tHit: Float, horizonY: Float, groundGazeY: Float): Boolean {
                val yLo = minY - 0.2f
                val yHi = maxY + 0.25f
                return (horizonY in yLo..yHi) || (groundGazeY in yLo..yHi)
            }

            override fun tangentHalfSpan(tx: Float, tz: Float): Float = radius
            override fun normalHalfSpan(nx: Float, nz: Float): Float = radius
        }
    }

    private data class RoadSegInfo(
        val roadId: String,
        val ax: Float,
        val az: Float,
        val bx: Float,
        val bz: Float,
        val outerHalfW: Float
    )

    private class PrecomputedRoadSide(
        val side: Int,
        val stepCount: Int,
        val totalLen: Float,
        val frameAtStep: Array<RoadFrame>,
        val edgeX: FloatArray,
        val edgeZ: FloatArray,
        val isOpening: BooleanArray
    )

    private class PrecomputedRoadData(
        val roads: List<ThrissurOsmRoad>,
        val roadSegGrid: HashMap<Long, ArrayList<RoadSegInfo>>,
        val sidesByRoadIdx: Array<Array<PrecomputedRoadSide>?>
    )

    private class PerRoadResult(
        val audited: Boolean,
        val edgesAudited: Int,
        val auditedLengthM: Float,
        val maxEdgeGapM: Float,
        val rayCasts: Int,
        val rayLeaks: Int,
        val segments: ArrayList<BlankRoadsideSegment>,
        val leakingRays: ArrayList<LeakingRaySpec>
    )

    @Volatile
    private var cachedRoadData: PrecomputedRoadData? = null

    @Volatile
    private var cachedDebugReport: RoadsideCoverageReport? = null
    @Volatile
    private var cachedDebugInstanceCount: Int = -1

    fun invalidateCache() {
        cachedDebugReport = null
        cachedDebugInstanceCount = -1
    }

    private fun getOrBuildRoadData(
        roads: List<ThrissurOsmRoad>,
        junctions: List<RoadJunctionBellmouth>,
        mergeGores: List<RoadMergeGore>,
        endCaps: List<RoadEndCap>,
        fuelStations: List<ThrissurFuelStationSystem.FuelStationPlacement>
    ): PrecomputedRoadData {
        cachedRoadData?.let { if (it.roads === roads) return it }
        synchronized(this) {
            cachedRoadData?.let { if (it.roads === roads) return it }
            val roadSegGrid = buildAllRoadSegmentGrid(roads)
            val sidesByRoadIdx = arrayOfNulls<Array<PrecomputedRoadSide>>(roads.size)
            for (rIdx in 0 until roads.size) {
                val road = roads[rIdx]
                if (road.frames.size < 2 || road.id.endsWith("_TUBE")) continue
                val totalLen = road.frames.last().cumulativeDist
                if (totalLen < 2f) continue
                val stepCount = max(1, ceil(totalLen / STEP_M).toInt())
                val sides = Array(2) { sideIdx ->
                    val side = if (sideIdx == 0) -1 else 1
                    val frameAtStep = Array(stepCount + 1) { s ->
                        val d = min(totalLen, s * STEP_M)
                        KeralaTreeCorridorProvider.interpolateFrameAtDist(road.frames, d)
                    }
                    val outerAtStep = FloatArray(stepCount + 1) { s ->
                        KeralaTreeCorridorProvider.computeOuterShoulderOffsetM(road, frameAtStep[s], side.toFloat())
                    }
                    val edgeX = FloatArray(stepCount + 1) { s ->
                        val f = frameAtStep[s]
                        f.pos.x + f.right.x * side * outerAtStep[s]
                    }
                    val edgeZ = FloatArray(stepCount + 1) { s ->
                        val f = frameAtStep[s]
                        f.pos.z + f.right.z * side * outerAtStep[s]
                    }
                    val isOpening = BooleanArray(stepCount + 1) { s ->
                        val f = frameAtStep[s]
                        val nx = f.right.x * side
                        val nz = f.right.z * side
                        isLegitimateEdgeOpening(
                            road = road,
                            side = side,
                            frame = f,
                            ex = edgeX[s],
                            ez = edgeZ[s],
                            nx = nx,
                            nz = nz,
                            roadSegGrid = roadSegGrid,
                            junctions = junctions,
                            mergeGores = mergeGores,
                            endCaps = endCaps,
                            fuelStations = fuelStations
                        )
                    }
                    PrecomputedRoadSide(side, stepCount, totalLen, frameAtStep, edgeX, edgeZ, isOpening)
                }
                sidesByRoadIdx[rIdx] = sides
            }
            val built = PrecomputedRoadData(roads, roadSegGrid, sidesByRoadIdx)
            cachedRoadData = built
            return built
        }
    }

    fun getOrAnalyzeCached(roads: List<ThrissurOsmRoad>, bundle: SceneryContentBundle): RoadsideCoverageReport {
        val count = bundle.instances.size
        cachedDebugReport?.let { if (cachedDebugInstanceCount == count) return it }
        synchronized(this) {
            cachedDebugReport?.let { if (cachedDebugInstanceCount == count) return it }
            val rep = analyze(roads, bundle)
            cachedDebugReport = rep
            cachedDebugInstanceCount = count
            return rep
        }
    }

    fun analyze(
        roads: List<ThrissurOsmRoad>,
        bundle: SceneryContentBundle
    ): RoadsideCoverageReport {
        val landUse = KeralaRoadLandUseMap.buildOrGet(roads)
        val fuelStations = ThrissurFuelStationSystem.ensurePlacements(roads)
        val junctions = ThrissurRoadRepository.getJunctionBellmouths()
        val mergeGores = ThrissurRoadRepository.getMergeGores()
        val endCaps = ThrissurRoadRepository.getRoadEndCaps()

        val occGrid = buildOccluderGrid(bundle, fuelStations)
        val roadData = getOrBuildRoadData(roads, junctions, mergeGores, endCaps, fuelStations)
        val roadSegGrid = roadData.roadSegGrid

        val workers = min(8, max(1, Runtime.getRuntime().availableProcessors()))
        val results = arrayOfNulls<PerRoadResult>(roads.size)

        if (workers > 1 && roads.size >= 4) {
            val pool = Executors.newFixedThreadPool(workers)
            try {
                val futures = ArrayList<Pair<Int, Future<PerRoadResult>>>(roads.size)
                for (rIdx in 0 until roads.size) {
                    val sides = roadData.sidesByRoadIdx[rIdx] ?: continue
                    val road = roads[rIdx]
                    futures.add(
                        rIdx to pool.submit(Callable {
                            analyzeSingleRoad(
                                road = road,
                                sides = sides,
                                landUse = landUse,
                                occGrid = occGrid,
                                roadSegGrid = roadSegGrid,
                                junctions = junctions,
                                mergeGores = mergeGores,
                                endCaps = endCaps,
                                fuelStations = fuelStations
                            )
                        })
                    )
                }
                for ((rIdx, fut) in futures) {
                    results[rIdx] = fut.get()
                }
            } finally {
                pool.shutdownNow()
            }
        } else {
            for (rIdx in 0 until roads.size) {
                val sides = roadData.sidesByRoadIdx[rIdx] ?: continue
                results[rIdx] = analyzeSingleRoad(
                    road = roads[rIdx],
                    sides = sides,
                    landUse = landUse,
                    occGrid = occGrid,
                    roadSegGrid = roadSegGrid,
                    junctions = junctions,
                    mergeGores = mergeGores,
                    endCaps = endCaps,
                    fuelStations = fuelStations
                )
            }
        }

        val allSegments = ArrayList<BlankRoadsideSegment>(256)
        val allLeakingRays = ArrayList<LeakingRaySpec>(256)
        var totalRoadsAudited = 0
        var totalEdgesAudited = 0
        var totalAuditedLengthM = 0f
        var maxEdgeGapM = 0f
        var totalRayCasts = 0
        var totalRayLeaks = 0

        for (rIdx in 0 until results.size) {
            val res = results[rIdx] ?: continue
            if (res.audited) totalRoadsAudited++
            totalEdgesAudited += res.edgesAudited
            totalAuditedLengthM += res.auditedLengthM
            if (res.maxEdgeGapM > maxEdgeGapM) maxEdgeGapM = res.maxEdgeGapM
            totalRayCasts += res.rayCasts
            totalRayLeaks += res.rayLeaks
            allSegments.addAll(res.segments)
            allLeakingRays.addAll(res.leakingRays)
        }

        val totalBlankLengthM = allSegments.sumOf { it.lengthM.toDouble() }.toFloat()
        val byLandUse = EnumMapHelper.groupByLandUse(allSegments)
        val byZone = LinkedHashMap<String, Pair<Int, Float>>()
        for (seg in allSegments) {
            val prev = byZone[seg.zoneOrTownName] ?: (0 to 0f)
            byZone[seg.zoneOrTownName] = (prev.first + 1) to (prev.second + seg.lengthM)
        }
        val worst = allSegments.sortedByDescending { it.lengthM }.take(25)

        return RoadsideCoverageReport(
            totalRoadsAudited = totalRoadsAudited,
            totalRoadEdgesAudited = totalEdgesAudited,
            totalAuditedLengthM = totalAuditedLengthM,
            totalBlankSegments = allSegments.size,
            totalBlankLengthM = totalBlankLengthM,
            maxEdgeGapM = maxEdgeGapM,
            totalRayCasts = totalRayCasts,
            totalRayLeaks = totalRayLeaks,
            segments = allSegments,
            summaryByLandUse = byLandUse,
            summaryByZone = byZone,
            worstSegments = worst,
            leakingRays = allLeakingRays
        )
    }

    private fun analyzeSingleRoad(
        road: ThrissurOsmRoad,
        sides: Array<PrecomputedRoadSide>,
        landUse: KeralaRoadLandUseMap,
        occGrid: HashMap<Long, ArrayList<Occluder>>,
        roadSegGrid: HashMap<Long, ArrayList<RoadSegInfo>>,
        junctions: List<RoadJunctionBellmouth>,
        mergeGores: List<RoadMergeGore>,
        endCaps: List<RoadEndCap>,
        fuelStations: List<ThrissurFuelStationSystem.FuelStationPlacement>
    ): PerRoadResult {
        val roadSegments = ArrayList<BlankRoadsideSegment>(32)
        val roadLeakingRays = ArrayList<LeakingRaySpec>(32)
        var edgesAudited = 0
        var auditedLengthM = 0f
        var maxEdgeGapM = 0f
        var rayCasts = 0
        var rayLeaks = 0

        val seenOcc = HashSet<Occluder>(64)
        val visitedCellsScratch = LongArray(32)
        var ivStarts = FloatArray(4096)
        var ivEnds = FloatArray(4096)

        for (sideIdx in 0 until sides.size) {
            val pre = sides[sideIdx]
            val side = pre.side
            val stepCount = pre.stepCount
            val totalLen = pre.totalLen
            val frameAtStep = pre.frameAtStep
            val edgeX = pre.edgeX
            val edgeZ = pre.edgeZ
            val isOpening = pre.isOpening

            edgesAudited++
            auditedLengthM += totalLen

            val failFront15m = BooleanArray(stepCount + 1)
            val failEdgeGap = BooleanArray(stepCount + 1)
            val failRayLeak = BooleanArray(stepCount + 1)
            val gapWidthAtStep = FloatArray(stepCount + 1)
            val rayLeakCountAtStep = IntArray(stepCount + 1)

            var ivCount = 0
            fun addInterval(a: Float, b: Float) {
                if (ivCount >= ivStarts.size) {
                    val nextCap = ivStarts.size * 2
                    ivStarts = ivStarts.copyOf(nextCap)
                    ivEnds = ivEnds.copyOf(nextCap)
                }
                ivStarts[ivCount] = a
                ivEnds[ivCount] = b
                ivCount++
            }

            // Pass A: Walk at 1m steps, check 0..15m strip coverage and collect 1D projected intervals
            for (s in 0..stepCount) {
                if (isOpening[s]) {
                    addInterval(s * STEP_M - 0.6f, s * STEP_M + 0.6f)
                    continue
                }
                val f = frameAtStep[s]
                val d = min(totalLen, s * STEP_M)
                val nx = f.right.x * side
                val nz = f.right.z * side
                val tx = f.tangent.x
                val tz = f.tangent.z
                val ex = edgeX[s]
                val ez = edgeZ[s]

                val midX = ex + nx * (FRONT_STRIP_DEPTH_M * 0.5f)
                val midZ = ez + nz * (FRONT_STRIP_DEPTH_M * 0.5f)
                seenOcc.clear()
                queryOccludersNear(midX, midZ, 18.0f, occGrid, seenOcc)

                var frontCovered = false
                for (occ in seenOcc) {
                    val dx = occ.cx - ex
                    val dz = occ.cz - ez
                    val projN = dx * nx + dz * nz
                    val projT = dx * tx + dz * tz
                    val nSpan = occ.normalHalfSpan(nx, nz)
                    val tSpan = occ.tangentHalfSpan(tx, tz)

                    if (projN + nSpan >= -0.35f && projN - nSpan <= FRONT_STRIP_DEPTH_M) {
                        val iStart = (d + projT - tSpan).coerceIn(0f, totalLen)
                        val iEnd = (d + projT + tSpan).coerceIn(0f, totalLen)
                        if (iEnd > iStart + 0.05f) {
                            addInterval(iStart, iEnd)
                        }
                        if (abs(projT) <= tSpan + 0.02f) {
                            frontCovered = true
                        }
                    }
                }

                if (!frontCovered) {
                    var depth = 0.75f
                    while (depth <= FRONT_STRIP_DEPTH_M) {
                        val px = ex + nx * depth
                        val pz = ez + nz * depth
                        for (occ in seenOcc) {
                            if (occ.coversPlan2D(px, pz)) {
                                frontCovered = true
                                break
                            }
                        }
                        if (frontCovered) break
                        depth += 1.25f
                    }
                }

                if (!frontCovered) {
                    failFront15m[s] = true
                }
            }

            // Pass B: Merge 1D projected intervals and flag ANY uncovered gap > 0.50 m
            if (ivCount == 0) {
                for (s in 0..stepCount) {
                    if (!isOpening[s]) {
                        failEdgeGap[s] = true
                        gapWidthAtStep[s] = totalLen
                        if (totalLen > maxEdgeGapM) maxEdgeGapM = totalLen
                    }
                }
            } else {
                quickSortIntervals(ivStarts, ivEnds, 0, ivCount - 1)
                var curEnd = 0f
                for (idx in 0 until ivCount) {
                    val a = ivStarts[idx]
                    val b = ivEnds[idx]
                    if (a > curEnd + MAX_ALLOWED_EDGE_GAP_M) {
                        val gapLen = a - curEnd
                        markGapInterval(
                            curEnd, a, gapLen, stepCount, isOpening, failEdgeGap, gapWidthAtStep
                        ) { confirmedGap ->
                            if (confirmedGap > maxEdgeGapM) maxEdgeGapM = confirmedGap
                        }
                    }
                    if (b > curEnd) curEnd = b
                }
                if (totalLen - curEnd > MAX_ALLOWED_EDGE_GAP_M) {
                    val gapLen = totalLen - curEnd
                    markGapInterval(
                        curEnd, totalLen, gapLen, stepCount, isOpening, failEdgeGap, gapWidthAtStep
                    ) { confirmedGap ->
                        if (confirmedGap > maxEdgeGapM) maxEdgeGapM = confirmedGap
                    }
                }
            }

            // Pass C: Every 5 m along road, cast rays at 0, 20, 45, 70, 90 deg from driver height to 80 m
            var rayDist = 0f
            while (rayDist <= totalLen) {
                val s = (rayDist / STEP_M).toInt().coerceIn(0, stepCount)
                if (!isOpening[s]) {
                    val f = frameAtStep[s]
                    val nx = f.right.x * side
                    val nz = f.right.z * side
                    val tx = f.tangent.x
                    val tz = f.tangent.z
                    val eyeY = f.pos.y + DRIVER_EYE_HEIGHT_M
                    val originX = f.pos.x + nx * (f.halfWidthM * 0.5f)
                    val originZ = f.pos.z + nz * (f.halfWidthM * 0.5f)

                    for (angDeg in RAY_ANGLES_DEG) {
                        rayCasts++
                        val rad = angDeg * (PI.toFloat() / 180f)
                        val dirX = tx * cos(rad) + nx * sin(rad)
                        val dirZ = tz * cos(rad) + nz * sin(rad)
                        val leaked = castSightlineRayLeaks(
                            road = road,
                            ox = originX,
                            oy = eyeY,
                            oz = originZ,
                            dx = dirX,
                            dz = dirZ,
                            occGrid = occGrid,
                            roadSegGrid = roadSegGrid,
                            junctions = junctions,
                            mergeGores = mergeGores,
                            endCaps = endCaps,
                            fuelStations = fuelStations,
                            visitedCellsScratch = visitedCellsScratch
                        )
                        if (leaked) {
                            rayLeaks++
                            val luRay = landUse.queryRoadEdge(road.id, rayDist, side)
                            roadLeakingRays.add(
                                LeakingRaySpec(
                                    roadId = road.id,
                                    side = side,
                                    distM = rayDist,
                                    angleDeg = angDeg,
                                    ox = originX,
                                    oy = eyeY,
                                    oz = originZ,
                                    dx = dirX,
                                    dz = dirZ,
                                    primaryLandUse = luRay?.type ?: LandUseSegmentType.RURAL_TREE_BELT,
                                    townId = luRay?.townId
                                )
                            )
                            val sLo = (s - 2).coerceAtLeast(0)
                            val sHi = (s + 2).coerceAtMost(stepCount)
                            for (k in sLo..sHi) {
                                if (!isOpening[k]) {
                                    failRayLeak[k] = true
                                    if (k == s) rayLeakCountAtStep[k]++
                                }
                            }
                        }
                    }
                }
                rayDist += RAY_STEP_ALONG_ROAD_M
            }

            // Pass D: Consolidate contiguous BLANK steps into BlankRoadsideSegments
            var segStart = -1
            for (s in 0..(stepCount + 1)) {
                val isBlank = s <= stepCount && !isOpening[s] &&
                    (failFront15m[s] || failEdgeGap[s] || failRayLeak[s])
                if (isBlank && segStart < 0) {
                    segStart = s
                } else if (!isBlank && segStart >= 0) {
                    val segEnd = s - 1
                    val startD = min(totalLen, segStart * STEP_M)
                    val endD = min(totalLen, (segEnd + 1) * STEP_M)
                    val lengthM = max(1.0f, endD - startD)

                    var frontFails = 0
                    var gapFails = 0
                    var segRayLeaks = 0
                    var maxGapW = 0f
                    val pts = ArrayList<Pair<Float, Float>>(((segEnd - segStart) / 3) + 2)
                    for (k in segStart..segEnd) {
                        if (failFront15m[k]) frontFails++
                        if (failEdgeGap[k]) gapFails++
                        segRayLeaks += rayLeakCountAtStep[k]
                        if (gapWidthAtStep[k] > maxGapW) maxGapW = gapWidthAtStep[k]
                        if (k == segStart || k == segEnd || (k - segStart) % 4 == 0) {
                            pts.add(edgeX[k] to edgeZ[k])
                        }
                    }
                    if (maxGapW < 0.5f && (frontFails > 0 || segRayLeaks > 0)) {
                        maxGapW = lengthM
                    }

                    val midStep = (segStart + segEnd) / 2
                    val midDist = min(totalLen, midStep * STEP_M)
                    val luSeg = landUse.queryRoadEdge(road.id, midDist, side)
                    val prevLu = landUse.queryRoadEdge(road.id, max(0f, startD - 6f), side)
                    val nextLu = landUse.queryRoadEdge(road.id, min(totalLen, endD + 6f), side)
                    val primaryLu = luSeg?.type ?: LandUseSegmentType.RURAL_TREE_BELT
                    val townId = luSeg?.townId ?: prevLu?.townId ?: nextLu?.townId
                    val nbSet = linkedSetOf(
                        prevLu?.type?.name ?: primaryLu.name,
                        nextLu?.type?.name ?: primaryLu.name
                    )
                    val neighborLu = nbSet.joinToString(" / ")

                    val midEx = edgeX[midStep]
                    val midEz = edgeZ[midStep]
                    val zoneOrTown = resolveZoneOrTownLabel(road, townId, midEx, midEz)

                    val reasonCount = (if (frontFails > 0) 1 else 0) +
                        (if (gapFails > 0) 1 else 0) +
                        (if (segRayLeaks > 0) 1 else 0)
                    val reason = when {
                        reasonCount > 1 -> BlankReason.COMBINED
                        frontFails > 0 -> BlankReason.NO_FRONT_15M_COVERAGE
                        gapFails > 0 -> BlankReason.EDGE_GAP_GT_HALF_M
                        else -> BlankReason.RAY_LEAK_TO_TERRAIN_OR_SKY
                    }

                    roadSegments.add(
                        BlankRoadsideSegment(
                            roadId = road.id,
                            roadName = road.name,
                            side = side,
                            startDistM = startD,
                            endDistM = endD,
                            lengthM = lengthM,
                            maxGapWidthM = maxGapW,
                            zoneOrTownName = zoneOrTown,
                            neighborLandUse = neighborLu,
                            primaryLandUse = primaryLu,
                            townId = townId,
                            reason = reason,
                            failedFront15mSteps = frontFails,
                            failedEdgeGapSteps = gapFails,
                            failedRayLeakCount = segRayLeaks,
                            worldPoints = pts
                        )
                    )
                    segStart = -1
                }
            }
        }

        return PerRoadResult(
            audited = true,
            edgesAudited = edgesAudited,
            auditedLengthM = auditedLengthM,
            maxEdgeGapM = maxEdgeGapM,
            rayCasts = rayCasts,
            rayLeaks = rayLeaks,
            segments = roadSegments,
            leakingRays = roadLeakingRays
        )
    }

    private fun quickSortIntervals(starts: FloatArray, ends: FloatArray, low: Int, high: Int) {
        var lo = low
        var hi = high
        while (lo < hi) {
            if (hi - lo <= 16) {
                for (i in (lo + 1)..hi) {
                    val ks = starts[i]
                    val ke = ends[i]
                    var j = i - 1
                    while (j >= lo && starts[j] > ks) {
                        starts[j + 1] = starts[j]
                        ends[j + 1] = ends[j]
                        j--
                    }
                    starts[j + 1] = ks
                    ends[j + 1] = ke
                }
                return
            }
            val mid = (lo + hi) ushr 1
            val pivot = starts[mid]
            var i = lo
            var j = hi
            while (i <= j) {
                while (starts[i] < pivot) i++
                while (starts[j] > pivot) j--
                if (i <= j) {
                    val ts = starts[i]; starts[i] = starts[j]; starts[j] = ts
                    val te = ends[i]; ends[i] = ends[j]; ends[j] = te
                    i++
                    j--
                }
            }
            if (j - lo < hi - i) {
                if (lo < j) quickSortIntervals(starts, ends, lo, j)
                lo = i
            } else {
                if (i < hi) quickSortIntervals(starts, ends, i, hi)
                hi = j
            }
        }
    }

    private object EnumMapHelper {
        fun groupByLandUse(segs: List<BlankRoadsideSegment>): Map<LandUseSegmentType, Pair<Int, Float>> {
            val map = LinkedHashMap<LandUseSegmentType, Pair<Int, Float>>()
            for (t in LandUseSegmentType.entries) map[t] = 0 to 0f
            for (s in segs) {
                val prev = map[s.primaryLandUse] ?: (0 to 0f)
                map[s.primaryLandUse] = (prev.first + 1) to (prev.second + s.lengthM)
            }
            return map
        }
    }

    private inline fun markGapInterval(
        startD: Float,
        endD: Float,
        gapLen: Float,
        stepCount: Int,
        isOpening: BooleanArray,
        failEdgeGap: BooleanArray,
        gapWidthAtStep: FloatArray,
        onConfirmedGap: (Float) -> Unit
    ) {
        val s0 = floor(startD / STEP_M).toInt().coerceIn(0, stepCount)
        val s1 = ceil(endD / STEP_M).toInt().coerceIn(0, stepCount)
        var nonOpeningCount = 0
        for (k in s0..s1) {
            if (!isOpening[k]) nonOpeningCount++
        }
        if (nonOpeningCount == 0) return
        val effectiveGap = min(gapLen, nonOpeningCount * STEP_M)
        if (effectiveGap <= MAX_ALLOWED_EDGE_GAP_M) return
        onConfirmedGap(effectiveGap)
        for (k in s0..s1) {
            if (!isOpening[k]) {
                failEdgeGap[k] = true
                if (effectiveGap > gapWidthAtStep[k]) gapWidthAtStep[k] = effectiveGap
            }
        }
    }

    /**
     * Casts a sightline ray from driver height up to 80 m along (dx, dz).
     * Returns TRUE if the ray enters non-opening roadside space and reaches 80 m (sky/horizon)
     * or hits bare ground beyond 15 m without intersecting any solid scenery occluder.
     */
    private fun castSightlineRayLeaks(
        road: ThrissurOsmRoad,
        ox: Float,
        oy: Float,
        oz: Float,
        dx: Float,
        dz: Float,
        occGrid: HashMap<Long, ArrayList<Occluder>>,
        roadSegGrid: HashMap<Long, ArrayList<RoadSegInfo>>,
        junctions: List<RoadJunctionBellmouth>,
        mergeGores: List<RoadMergeGore>,
        endCaps: List<RoadEndCap>,
        fuelStations: List<ThrissurFuelStationSystem.FuelStationPlacement>,
        visitedCellsScratch: LongArray
    ): Boolean {
        // 1. Analytic raycast against all occluders in cells traversed by segment [2m..80m]
        var nearestHitT = Float.POSITIVE_INFINITY
        var visitedCount = 0
        var tCell = 2.0f
        while (tCell <= RAY_MAX_DIST_M + 4.0f) {
            val ct = min(tCell, RAY_MAX_DIST_M)
            val gx = floor((ox + dx * ct) * INV_CELL).toInt()
            val gz = floor((oz + dz * ct) * INV_CELL).toInt()
            val key = packCell(gx, gz)
            var seen = false
            for (v in 0 until visitedCount) {
                if (visitedCellsScratch[v] == key) {
                    seen = true
                    break
                }
            }
            if (!seen) {
                if (visitedCount < visitedCellsScratch.size) {
                    visitedCellsScratch[visitedCount++] = key
                }
                val list = occGrid[key]
                if (list != null) {
                    for (i in 0 until list.size) {
                        val o = list[i]
                        val tHit = o.rayIntersectDist(ox, oz, dx, dz, 2.0f, min(RAY_MAX_DIST_M, nearestHitT))
                        if (tHit > 0f && tHit < nearestHitT) {
                            val hx = ox + dx * tHit
                            val hz = oz + dz * tHit
                            val gY = max(KeralaGroundHeightSampler.sampleGroundY(hx, hz) + 0.55f, oy - 0.022f * tHit)
                            if (o.blocksRayAtHit(ox, oz, dx, dz, tHit, oy, gY)) {
                                nearestHitT = tHit
                            }
                        }
                    }
                }
            }
            tCell += 4.0f
        }

        // 2. Check whether ray hits rising bare terrain BEFORE nearestHitT, or reaches 80m without any hit
        val maxCheckT = min(RAY_MAX_DIST_M, nearestHitT)
        var t = 2.0f
        var enteredRoadside = false
        var exposedDistM = 0f

        while (t < maxCheckT) {
            val px = ox + dx * t
            val pz = oz + dz * t
            val onRoadOrOpening = isPointOnAnyRoadSurface(px, pz, roadSegGrid) ||
                isPointInLegitimateOpenArea(px, pz, junctions, mergeGores, endCaps, fuelStations)
            if (!onRoadOrOpening) {
                enteredRoadside = true
                exposedDistM += 2.0f
                val terrainY = KeralaGroundHeightSampler.sampleGroundY(px, pz)
                if (terrainY >= oy + 0.35f) {
                    return true // Rising bare terrain hill slope visible before any scenery!
                }
            }
            t += 2.0f
        }

        if (nearestHitT <= RAY_MAX_DIST_M) return false
        if (!enteredRoadside || exposedDistM < 6.0f) return false
        return true
    }

    private fun isBlockedByAnyOccluder(
        px: Float,
        horizonY: Float,
        groundGazeY: Float,
        pz: Float,
        occGrid: HashMap<Long, ArrayList<Occluder>>
    ): Boolean {
        val gx = floor(px * INV_CELL).toInt()
        val gz = floor(pz * INV_CELL).toInt()
        val list = occGrid[packCell(gx, gz)] ?: return false
        for (i in 0 until list.size) {
            val o = list[i]
            if (o.blocksPoint3D(px, horizonY, pz) || o.blocksPoint3D(px, groundGazeY, pz)) {
                return true
            }
        }
        return false
    }

    private fun isLegitimateEdgeOpening(
        road: ThrissurOsmRoad,
        side: Int,
        frame: RoadFrame,
        ex: Float,
        ez: Float,
        nx: Float,
        nz: Float,
        roadSegGrid: HashMap<Long, ArrayList<RoadSegInfo>>,
        junctions: List<RoadJunctionBellmouth>,
        mergeGores: List<RoadMergeGore>,
        endCaps: List<RoadEndCap>,
        fuelStations: List<ThrissurFuelStationSystem.FuelStationPlacement>
    ): Boolean {
        // 1. Side-road mouth directly marked on road frame
        if (side < 0 && frame.leftEdgeCovered) return true
        if (side > 0 && frame.rightEdgeCovered) return true

        // 2. Elevated bridge deck over river, canal, or railway ROB
        if (frame.pos.y > 0.65f) return true

        val probeX = ex + nx * 2.4f
        val probeZ = ez + nz * 2.4f

        // 3. Intersecting road carriageway or parallel service road throat
        if (isPointOnOtherRoad(probeX, probeZ, road.id, roadSegGrid)) return true

        // 4. Junction bellmouth, Y-merge gore mouth, or road end-cap
        if (!KeralaTreeCorridorProvider.isClearOfJunctions(probeX, probeZ, 0.25f, junctions, mergeGores, endCaps)) {
            return true
        }

        // 5. Bridge water channel / railway level crossing
        if (KeralaGroundHeightSampler.isOverBridgeEmbankmentOrWater(probeX, probeZ, 1.5f)) return true
        if (ShoranurRailwaySystem.isNearRailwayTrack(probeX, probeZ, 9.5f)) return true
        if (probeX in -970f..-150f && abs(probeZ - Zone4KoleRailHeritageRenderer.MUTHUVARA_LC_Z) < 11f) return true

        // 6. Legitimate open driveway / apron (fuel station front, bus stand / railway apron, toll lanes)
        if (isPointInLegitimateOpenArea(probeX, probeZ, junctions, mergeGores, endCaps, fuelStations)) return true

        return false
    }

    private fun isPointInLegitimateOpenArea(
        x: Float,
        z: Float,
        junctions: List<RoadJunctionBellmouth>,
        mergeGores: List<RoadMergeGore>,
        endCaps: List<RoadEndCap>,
        fuelStations: List<ThrissurFuelStationSystem.FuelStationPlacement>
    ): Boolean {
        // Paved junction bellmouths (center + tBefore + tAfter), Y-merge gores, and terminal end-caps
        if (!KeralaTreeCorridorProvider.isClearOfJunctions(x, z, 0.25f, junctions, mergeGores, endCaps)) return true
        // Paved bus stands & railway station aprons
        if (KeralaGroundHeightSampler.isOnPavedTerminalApron(x, z)) return true
        // Guruvayur bus stand & temple plaza apron
        if (x in -2785f..-2675f && z in 1245f..1315f) return true
        // Water channels / bridge embankments & elevated ROB approaches
        if (KeralaGroundHeightSampler.isOverBridgeEmbankmentOrWater(x, z, 1.5f)) return true
        if (ShoranurRailwaySystem.computeRoadSurfaceY(x, z) > 0.40f) return true
        // Chavakkad Arabian Sea west of seawall (X < -4505)
        if (x < -4505f && z in 700f..1450f) return true
        // Paliyekkara & Nattika toll plaza flared PQC asphalt lanes
        if (z in (Zone3Nh544SouthRenderer.TOLL_FLARE_SOUTH_END_Z - 6f)..(Zone3Nh544SouthRenderer.TOLL_FLARE_NORTH_START_Z + 6f) &&
            abs(x - Zone3Nh544SouthRenderer.TOLL_CENTER_X) < 42f
        ) return true
        if (z in (Zone5Nh66CoastalRenderer.NATTIKA_FLARE_SOUTH_END_Z - 6f)..(Zone5Nh66CoastalRenderer.NATTIKA_FLARE_NORTH_START_Z + 6f) &&
            abs(x - Zone5Nh66CoastalRenderer.NATTIKA_CENTER_X) < 36.5f
        ) return true
        // Active railway tracks (Shoranur & Muthuvara)
        if (ShoranurRailwaySystem.isNearRailwayTrack(x, z, 9.2f)) return true
        if (x in -970f..-150f && abs(z - Zone4KoleRailHeritageRenderer.MUTHUVARA_LC_Z) < 11.0f) return true
        // Fuel station front drive-through apron (local X in -23.8..23.8, local Z in -14.5..11.2)
        for (i in 0 until fuelStations.size) {
            val st = fuelStations[i]
            val dx = x - st.cx
            val dz = z - st.cz
            val lx = dx * st.cosYaw + dz * st.sinYaw
            val lz = -dx * st.sinYaw + dz * st.cosYaw
            if (lx in -23.8f..23.8f && lz in -14.5f..11.2f) return true
        }
        return false
    }

    private fun buildOccluderGrid(
        bundle: SceneryContentBundle,
        fuelStations: List<ThrissurFuelStationSystem.FuelStationPlacement>
    ): HashMap<Long, ArrayList<Occluder>> {
        val grid = HashMap<Long, ArrayList<Occluder>>(8192)
        val assets = bundle.assets

        fun insert(o: Occluder) {
            val r = o.boundR + 1.0f
            val gx0 = floor((o.cx - r) * INV_CELL).toInt()
            val gx1 = floor((o.cx + r) * INV_CELL).toInt()
            val gz0 = floor((o.cz - r) * INV_CELL).toInt()
            val gz1 = floor((o.cz + r) * INV_CELL).toInt()
            for (gx in gx0..gx1) {
                for (gz in gz0..gz1) {
                    grid.getOrPut(packCell(gx, gz)) { ArrayList(8) }.add(o)
                }
            }
        }

        // 1. All SceneryContentBundle instances
        for (i in 0 until bundle.instances.size) {
            val inst = bundle.instances[i]
            val id = inst.modelId
            if (id in NON_OCCLUDING_MODEL_IDS || id.startsWith("sign_")) continue
            val asset = assets[id] ?: continue

            when {
                id.startsWith("tree_") -> {
                    val crownR = max(asset.halfX, asset.halfZ) * inst.scale
                    val totalH = asset.heightY * inst.scale
                    val isPalm = PALM_SPECIES_PREFIXES.any { id.startsWith(it) }
                    val isBambooOrLow = id.startsWith("tree_bamboo_") ||
                        id.startsWith("tree_ashoka_") ||
                        id.startsWith("tree_plumeria_") ||
                        id.startsWith("tree_golden_shower_")
                    val crownStartFrac = when {
                        isPalm -> 0.64f
                        isBambooOrLow -> 0.08f
                        else -> 0.18f
                    }
                    val speciesKey = id.removePrefix("tree_").substringBeforeLast("_v")
                    val trunkR = ((KeralaTreeSpeciesCatalog.byId[speciesKey]?.trunkRadiusM ?: 0.28f) * inst.scale)
                        .coerceAtLeast(0.24f)
                    insert(
                        Occluder.Tree(
                            cx = inst.cx,
                            cz = inst.cz,
                            crownRadius = crownR,
                            trunkRadius = trunkR,
                            minY = inst.baseY,
                            crownMinY = inst.baseY + totalH * crownStartFrac,
                            maxY = inst.baseY + totalH
                        )
                    )
                }

                id.startsWith("flora_far_") -> {
                    // Culled < 152m by GPU renderer; never counts toward 0..80m roadside occlusion
                    continue
                }

                id.startsWith("flora_") -> {
                    // Volumetric understory (banana clump, shrub, fern, tall grass, creeper)
                    val rad = max(asset.halfX, asset.halfZ) * inst.scale
                    val h = asset.heightY * inst.scale
                    if (h >= 0.70f && rad >= 0.45f) {
                        insert(
                            Occluder.FoliageClump(
                                cx = inst.cx,
                                cz = inst.cz,
                                radius = rad,
                                minY = inst.baseY,
                                maxY = inst.baseY + h
                            )
                        )
                    }
                }

                else -> {
                    // Buildings (bldg_, z1_..z5_) and solid walls/shrines/transformers/shelters/stalls
                    val hx = max(inst.halfX, asset.halfX * inst.scale * inst.staticWidthScale)
                    val hz = max(inst.halfZ, asset.halfZ * inst.scale)
                    val h = max(asset.heightY * inst.scale, 1.8f)
                    insert(
                        Occluder.Box(
                            cx = inst.cx,
                            cz = inst.cz,
                            cosYaw = cos(inst.yawRad),
                            sinYaw = sin(inst.yawRad),
                            halfX = hx,
                            halfZ = hz,
                            minY = inst.baseY,
                            maxY = inst.baseY + h
                        )
                    )
                }
            }
        }

        // 2. Dedicated GL landmarks rendered outside SceneryContentBundle
        fun insertWorldAabb(minX: Float, maxX: Float, minZ: Float, maxZ: Float, minY: Float = -0.5f, maxY: Float = 14f) {
            insert(
                Occluder.Box(
                    cx = (minX + maxX) * 0.5f,
                    cz = (minZ + maxZ) * 0.5f,
                    cosYaw = 1f,
                    sinYaw = 0f,
                    halfX = (maxX - minX) * 0.5f,
                    halfZ = (maxZ - minZ) * 0.5f,
                    minY = minY,
                    maxY = maxY
                )
            )
        }

        // Fuel station rear buildings, U-walls, canopy & price monoliths
        for (st in fuelStations) {
            fun addFuelLocal(minLx: Float, maxLx: Float, minLz: Float, maxLz: Float, maxY: Float) {
                val midLx = (minLx + maxLx) * 0.5f
                val midLz = (minLz + maxLz) * 0.5f
                val wx = st.cx + midLx * st.cosYaw - midLz * st.sinYaw
                val wz = st.cz + midLx * st.sinYaw + midLz * st.cosYaw
                insert(
                    Occluder.Box(
                        cx = wx,
                        cz = wz,
                        cosYaw = st.cosYaw,
                        sinYaw = st.sinYaw,
                        halfX = (maxLx - minLx) * 0.5f,
                        halfZ = (maxLz - minLz) * 0.5f,
                        minY = st.baseY,
                        maxY = st.baseY + maxY
                    )
                )
            }
            addFuelLocal(-24.4f, 24.4f, 10.9f, 19.0f, 5.5f) // Rear building + utility + rear wall
            addFuelLocal(-24.5f, -23.4f, -9.0f, 19.0f, 3.0f) // Left perimeter wall
            addFuelLocal(23.4f, 24.5f, -9.0f, 19.0f, 3.0f)   // Right perimeter wall
            addFuelLocal(-12.0f, 12.0f, -6.0f, 6.0f, 6.2f)   // Overhead fuel canopy & islands
            // Entry & Exit 9.22m double-sided Fuel Price Signboard monoliths rendered right outside perimeter walls
            insert(
                Occluder.Box(
                    cx = st.signX, cz = st.signZ,
                    cosYaw = st.signCosYaw, sinYaw = st.signSinYaw,
                    halfX = 1.95f, halfZ = 0.85f,
                    minY = st.signBaseY, maxY = st.signBaseY + 9.22f
                )
            )
            insert(
                Occluder.Box(
                    cx = st.exitSignX, cz = st.exitSignZ,
                    cosYaw = st.exitSignCosYaw, sinYaw = st.exitSignSinYaw,
                    halfX = 1.95f, halfZ = 0.85f,
                    minY = st.exitSignBaseY, maxY = st.exitSignBaseY + 9.22f
                )
            )
        }

        // Kuthiran Twin Tunnel forested mountain & portal cliffs
        insertWorldAabb(2140f, 3130f, 1030f, 1250f, -1f, 38f)
        // Kuthiran exterior rock hills & portal approaches (north & south of portal cut)
        insertWorldAabb(1975f, 2165f, 1152f, 1275f, -1f, 28f)
        insertWorldAabb(1975f, 2165f, 1005f, 1126f, -1f, 28f)
        insertWorldAabb(3110f, 3265f, 1152f, 1275f, -1f, 28f)
        insertWorldAabb(3110f, 3265f, 1005f, 1126f, -1f, 28f)

        // Paliyekkara & Nattika Toll Plaza canopies & side admin blocks
        insertWorldAabb(
            Zone3Nh544SouthRenderer.TOLL_CENTER_X - 44f,
            Zone3Nh544SouthRenderer.TOLL_CENTER_X + 44f,
            Zone3Nh544SouthRenderer.TOLL_CENTER_Z - 14f,
            Zone3Nh544SouthRenderer.TOLL_CENTER_Z + 14f,
            -0.5f, 11f
        )
        insertWorldAabb(
            Zone5Nh66CoastalRenderer.NATTIKA_CENTER_X - 38f,
            Zone5Nh66CoastalRenderer.NATTIKA_CENTER_X + 38f,
            Zone5Nh66CoastalRenderer.NATTIKA_CENTER_Z - 14f,
            Zone5Nh66CoastalRenderer.NATTIKA_CENTER_Z + 14f,
            -0.5f, 11f
        )

        // Dedicated Zone 1 / Zone 4 / Zone 2 Landmark buildings
        insertWorldAabb(-34f, 44f, -210f, -180f, -0.5f, 12f)    // Sakthan Bus Stand building
        insertWorldAabb(-66f, -6f, 232f, 254f, -0.5f, 11f)      // Vadakke Bus Stand building
        insertWorldAabb(-134f, -84f, -212f, -82f, -0.5f, 12f)   // Thrissur Central Railway Station
        insertWorldAabb(110f, 174f, -198f, -124f, -0.5f, 32f)   // Puthanpally Basilica
        insertWorldAabb(0f, 48f, 3158f, 3315f, -0.5f, 12f)      // Shoranur Railway Station building
        insertWorldAabb(174f, 212f, 3004f, 3148f, -0.5f, 11f)   // Shoranur Bus Terminal building
        insertWorldAabb(-2640f, -2540f, 1218f, 1304f, -0.5f, 18f) // Guruvayur Sree Krishna Temple
        insertWorldAabb(-2782f, -2694f, 1295f, 1344f, -0.5f, 10f) // Guruvayur Stand building
        insertWorldAabb(3455f, 3550f, 20f, 235f, -0.5f, 22f)    // Peechi Dam masonry wall & hills
        insertWorldAabb(
            Zone2Nh544KuthiranRenderer.PEECHI_DAM_PLAZA_X - 18f,
            Zone2Nh544KuthiranRenderer.PEECHI_DAM_PLAZA_X + 26f,
            Zone2Nh544KuthiranRenderer.PEECHI_DAM_PLAZA_Z + 22f,
            Zone2Nh544KuthiranRenderer.PEECHI_DAM_PLAZA_Z + 44f,
            -0.5f, 9f
        )

        return grid
    }

    private fun buildAllRoadSegmentGrid(roads: List<ThrissurOsmRoad>): HashMap<Long, ArrayList<RoadSegInfo>> {
        val grid = HashMap<Long, ArrayList<RoadSegInfo>>(4096)
        for (road in roads) {
            val frames = road.frames
            if (frames.size < 2) continue
            for (i in 0 until frames.size - 1) {
                val a = frames[i]
                val b = frames[i + 1]
                val hw = max(
                    KeralaTreeCorridorProvider.computeOuterShoulderOffsetM(road, a),
                    KeralaTreeCorridorProvider.computeOuterShoulderOffsetM(road, b)
                )
                val seg = RoadSegInfo(road.id, a.pos.x, a.pos.z, b.pos.x, b.pos.z, hw)
                val minX = min(a.pos.x, b.pos.x) - hw - 1f
                val maxX = max(a.pos.x, b.pos.x) + hw + 1f
                val minZ = min(a.pos.z, b.pos.z) - hw - 1f
                val maxZ = max(a.pos.z, b.pos.z) + hw + 1f
                val gx0 = floor(minX * INV_CELL).toInt()
                val gx1 = floor(maxX * INV_CELL).toInt()
                val gz0 = floor(minZ * INV_CELL).toInt()
                val gz1 = floor(maxZ * INV_CELL).toInt()
                for (gx in gx0..gx1) {
                    for (gz in gz0..gz1) {
                        grid.getOrPut(packCell(gx, gz)) { ArrayList(6) }.add(seg)
                    }
                }
            }
        }
        return grid
    }

    private fun isPointOnAnyRoadSurface(
        x: Float,
        z: Float,
        roadSegGrid: HashMap<Long, ArrayList<RoadSegInfo>>
    ): Boolean {
        val list = roadSegGrid[packCell(floor(x * INV_CELL).toInt(), floor(z * INV_CELL).toInt())] ?: return false
        for (i in 0 until list.size) {
            val s = list[i]
            val r = s.outerHalfW + 0.45f
            if (distSqToSeg(x, z, s.ax, s.az, s.bx, s.bz) <= r * r) return true
        }
        return false
    }

    private fun isPointOnOtherRoad(
        x: Float,
        z: Float,
        selfRoadId: String,
        roadSegGrid: HashMap<Long, ArrayList<RoadSegInfo>>
    ): Boolean {
        val list = roadSegGrid[packCell(floor(x * INV_CELL).toInt(), floor(z * INV_CELL).toInt())] ?: return false
        for (i in 0 until list.size) {
            val s = list[i]
            if (s.roadId == selfRoadId) continue
            val r = s.outerHalfW + 1.5f
            if (distSqToSeg(x, z, s.ax, s.az, s.bx, s.bz) <= r * r) return true
        }
        return false
    }

    private fun distSqToSeg(px: Float, pz: Float, ax: Float, az: Float, bx: Float, bz: Float): Float {
        val abx = bx - ax
        val abz = bz - az
        val apx = px - ax
        val apz = pz - az
        val lenSq = abx * abx + abz * abz
        val t = if (lenSq > 1e-6f) ((apx * abx + apz * abz) / lenSq).coerceIn(0f, 1f) else 0f
        val dx = px - (ax + abx * t)
        val dz = pz - (az + abz * t)
        return dx * dx + dz * dz
    }

    private fun queryOccludersNear(
        cx: Float,
        cz: Float,
        radiusM: Float,
        occGrid: HashMap<Long, ArrayList<Occluder>>,
        out: MutableSet<Occluder>
    ) {
        val gx0 = floor((cx - radiusM) * INV_CELL).toInt()
        val gx1 = floor((cx + radiusM) * INV_CELL).toInt()
        val gz0 = floor((cz - radiusM) * INV_CELL).toInt()
        val gz1 = floor((cz + radiusM) * INV_CELL).toInt()
        for (gx in gx0..gx1) {
            for (gz in gz0..gz1) {
                val list = occGrid[packCell(gx, gz)] ?: continue
                for (i in 0 until list.size) {
                    out.add(list[i])
                }
            }
        }
    }

    private fun resolveZoneOrTownLabel(road: ThrissurOsmRoad, townId: KeralaTownId?, x: Float, z: Float): String {
        if (townId != null) {
            return townId.displayName
        }
        val biome = KeralaTreeCorridorProvider.classifyBiome(road, x, z, inTownCore = false)
        return when {
            hypot(x, z) < 420f -> "Zone 1 Thrissur Core"
            x > 1100f && z > -200f -> "Zone 2 Kuthiran / Peechi (${biome.name})"
            z < -600f && x > 400f -> "Zone 3 NH 544 South (${biome.name})"
            z > 650f && x > -250f && x < 450f -> "Zone 4 SH 22 Shoranur (${biome.name})"
            x < -2150f -> "Zone 5 NH 66 Coastal (${biome.name})"
            else -> "Zone 4 Kole / West (${biome.name})"
        }
    }

    private fun packCell(gx: Int, gz: Int): Long =
        (gx.toLong() shl 32) or (gz.toLong() and 0xFFFFFFFFL)
}
