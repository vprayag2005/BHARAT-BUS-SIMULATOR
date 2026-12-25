package com.bharatbussim.game.ui

import com.bharatbussim.game.model.BusTerminalRegistry
import com.bharatbussim.game.model.RoadFrame
import com.bharatbussim.game.model.RoadJunctionBellmouth
import com.bharatbussim.game.model.RoadsideBarrierInput
import com.bharatbussim.game.model.ThrissurOsmRoad
import com.bharatbussim.game.model.ThrissurRoadRepository
import com.bharatbussim.game.model.Vec3
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.cos
import kotlin.math.floor
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin

/**
 * Shared procedural layout and GLES 3.0 mesh emitter for:
 *  - Mixed central medians across all 6-lane NH and 4-lane divided highways
 *    (planted raised kerbed median with gutter & gratings, precast New Jersey barriers
 *     with anti-glare slats & delineators, galvanized W-beam barriers on bridge/fast
 *     approaches, flush hatched medians, pedestrian refuge cut-through islands, and
 *     rounded bullnose U-turn / junction openings),
 *  - 3+3 lane arrows, reflective cat's-eye studs, and merge chevron gores, and
 *  - Parallel town service roads (5.65m asphalt + 1.75m kerbed separator + 1.80m
 *    pedestrian platform) with 24m slip-road entry/exit tapers along NH 544 & NH 66.
 */
internal object KeralaMedianAndServiceBuilder {

    enum class MedianStyle {
        NONE,
        PLANTED_RAISED,
        NEW_JERSEY,
        W_BEAM,
        FLUSH_HATCHED,
        PEDESTRIAN_REFUGE,
        BRIDGE_OLLUR_NJ,
        BRIDGE_CUSTOM
    }

    data class MedianOpeningSpan(
        val roadId: String,
        val startDistM: Float,
        val endDistM: Float,
        val centerDistM: Float,
        val centerPos: Vec3,
        val isPedestrianRefuge: Boolean
    )

    data class ServiceRoadSpan(
        val sideSign: Float,
        val startDistM: Float,
        val endDistM: Float,
        val includePlatform: Boolean
    )

    private fun isKuthiranTrunk(roadId: String): Boolean =
        roadId == "ROAD_NH544_MANNUTHY_TO_KUTHIRAN" || roadId == "ROAD_NH544_KUTHIRAN_EAST_PALAKKAD"

    private fun isKuthiranMedianTaper(roadId: String, x: Float): Boolean =
        (roadId == "ROAD_NH544_MANNUTHY_TO_KUTHIRAN" && x >= 1835f) ||
            (roadId == "ROAD_NH544_KUTHIRAN_EAST_PALAKKAD" && x <= 3440f)

    data class DividedMedianPlan(
        val roadId: String,
        val openings: List<MedianOpeningSpan>,
        val styleZones: List<Triple<Float, Float, MedianStyle>>,
        val serviceSpans: List<ServiceRoadSpan>
    ) {
        fun findOpeningAt(distM: Float): MedianOpeningSpan? {
            for (i in 0 until openings.size) {
                val op = openings[i]
                if (distM >= op.startDistM && distM <= op.endDistM) return op
            }
            return null
        }

        fun styleAt(road: ThrissurOsmRoad, frame: RoadFrame, turnDot: Float, inToll: Boolean): MedianStyle {
            val kuthiranTaper = isKuthiranMedianTaper(road.id, frame.pos.x)
            val minHalfWidth = if (kuthiranTaper) 0.012f else 0.38f
            if (!road.divided || frame.centerCovered || frame.medianHalfWidthM < minHalfWidth || inToll) {
                return MedianStyle.NONE
            }
            val op = findOpeningAt(frame.cumulativeDist)
            if (op != null) {
                return if (op.isPedestrianRefuge) MedianStyle.PEDESTRIAN_REFUGE else MedianStyle.NONE
            }
            val px = frame.pos.x
            val pz = frame.pos.z
            val onZone3Or5CustomBridge =
                (road.id == "ROAD_NH544_PALIYEKKARA_TO_CHALAKUDY" &&
                    (pz in -2385f..-2115f || pz in -5245f..-4835f)) ||
                    (road.id == "ROAD_NH66_CHAVAKKAD_TO_TRIPRAYAR" && pz in 30f..405f) ||
                    (road.id == "ROAD_NH66_TRIPRAYAR_TO_KOTTAPURAM" &&
                        (pz in -2770f..-2550f || pz in -4330f..-3770f))
            if (onZone3Or5CustomBridge) return MedianStyle.BRIDGE_CUSTOM
            if (road.id == "ROAD_NH544_MANNUTHY_TO_PALIYEKKARA" &&
                pz in Zone3Nh544SouthRenderer.OLLUR_ROB_RAMP_SOUTH_Z..Zone3Nh544SouthRenderer.OLLUR_ROB_RAMP_NORTH_Z
            ) {
                return MedianStyle.BRIDGE_OLLUR_NJ
            }
            if (kuthiranTaper) return MedianStyle.PLANTED_RAISED
            // Bridge approach transitions (~95m before/after major bridges) use W-beam barrier
            val nearBridgeApproach =
                (road.id == "ROAD_NH544_MANNUTHY_TO_PALIYEKKARA" &&
                    (pz in -1625f..-1530f || pz in -1330f..-1235f)) ||
                    (road.id == "ROAD_NH544_PALIYEKKARA_TO_CHALAKUDY" &&
                        (pz in -2480f..-2385f || pz in -2115f..-2020f || pz in -4835f..-4740f || pz in -5340f..-5245f)) ||
                    (road.id == "ROAD_NH66_CHAVAKKAD_TO_TRIPRAYAR" &&
                        (pz in 405f..495f || pz in -60f..30f)) ||
                    (road.id == "ROAD_NH66_TRIPRAYAR_TO_KOTTAPURAM" &&
                        (pz in -2865f..-2770f || pz in -2550f..-2470f || pz in -3770f..-3675f || pz in -4395f..-4330f))
            if (nearBridgeApproach) return MedianStyle.W_BEAM

            if (road.roadClass == "B") {
                val endLen = (road.frames.lastOrNull()?.cumulativeDist ?: 0f)
                if (frame.cumulativeDist < 75f || frame.cumulativeDist > endLen - 75f) {
                    return MedianStyle.FLUSH_HATCHED
                }
            }

            if (turnDot < 0.9965f || frame.medianHalfWidthM < 0.92f) {
                return MedianStyle.NEW_JERSEY
            }

            for (i in 0 until styleZones.size) {
                val z = styleZones[i]
                if (frame.cumulativeDist in z.first..z.second) return z.third
            }
            return MedianStyle.PLANTED_RAISED
        }

        fun serviceOffsetAt(distM: Float, sideSign: Float, includePlatform: Boolean = true): Float {
            var best = 0f
            for (i in 0 until serviceSpans.size) {
                val s = serviceSpans[i]
                if (s.sideSign * sideSign <= 0f) continue
                if (distM < s.startDistM || distM > s.endDistM) continue
                val taperLen = 24.0f
                val fadeIn = ((distM - s.startDistM) / taperLen).coerceIn(0f, 1f)
                val fadeOut = ((s.endDistM - distM) / taperLen).coerceIn(0f, 1f)
                val fade = min(fadeIn, fadeOut)
                val totalExtent = if (includePlatform && s.includePlatform) SERVICE_TOTAL_WITH_PLATFORM_M else SERVICE_TOTAL_NO_PLATFORM_M
                val ext = totalExtent * (0.5f - 0.5f * cos(fade * PI.toFloat()))
                if (ext > best) best = ext
            }
            return best
        }
    }

    const val SERVICE_SEP_INNER_OFF_M = 0.0f
    // Outer 0.24m kerb beyond `base0` (= mainEdge + 0.24m inner kerb + 3.575m canonical island)
    // so every service-road separator island has the EXACT SAME 3.575m concrete width as every roadside island.
    const val SERVICE_SEP_OUTER_OFF_M = RoadPlatformConfig.KERB_WIDTH_M // 0.24m
    const val SERVICE_ROAD_WIDTH_M = 5.65f
    const val SERVICE_ROAD_OUTER_OFF_M = SERVICE_SEP_OUTER_OFF_M + SERVICE_ROAD_WIDTH_M // 5.89m
    const val SERVICE_PLATFORM_WIDTH_M = RoadPlatformConfig.TOTAL_WIDTH_M // 2.91m (canonical kerb+drain+footpath)
    const val SERVICE_TOTAL_WITH_PLATFORM_M = SERVICE_ROAD_OUTER_OFF_M + SERVICE_PLATFORM_WIDTH_M // 8.80m
    const val SERVICE_TOTAL_NO_PLATFORM_M = SERVICE_ROAD_OUTER_OFF_M // 5.89m

    private const val GALV_R = 0.72f
    private const val GALV_G = 0.75f
    private const val GALV_B = 0.79f
    private const val GALV_DARK_R = 0.44f
    private const val GALV_DARK_G = 0.47f
    private const val GALV_DARK_B = 0.51f

    private const val NJ_CONCRETE_R = 0.66f
    private const val NJ_CONCRETE_G = 0.66f
    private const val NJ_CONCRETE_B = 0.64f
    private const val NJ_TOP_R = 0.74f
    private const val NJ_TOP_G = 0.74f
    private const val NJ_TOP_B = 0.71f

    private const val GRASS_R = 0.23f
    private const val GRASS_G = 0.42f
    private const val GRASS_B = 0.14f

    private const val ANTI_GLARE_R = 0.08f
    private const val ANTI_GLARE_G = 0.34f
    private const val ANTI_GLARE_B = 0.16f

    private const val KERB_YELLOW_R = 0.90f
    private const val KERB_YELLOW_G = 0.70f
    private const val KERB_YELLOW_B = 0.14f
    private const val KERB_BLACK_R = 0.13f
    private const val KERB_BLACK_G = 0.135f
    private const val KERB_BLACK_B = 0.145f
    private const val KERB_CONCRETE_R = 0.60f
    private const val KERB_CONCRETE_G = 0.59f
    private const val KERB_CONCRETE_B = 0.56f

    private const val WHITE_R = 0.92f
    private const val WHITE_G = 0.93f
    private const val WHITE_B = 0.90f
    private const val YELLOW_R = 0.94f
    private const val YELLOW_G = 0.73f
    private const val YELLOW_B = 0.14f
    private const val ASPHALT_SRV_R = com.bharatbussim.game.model.RoadBoardStripConfig.ASPHALT_BLACK_R
    private const val ASPHALT_SRV_G = com.bharatbussim.game.model.RoadBoardStripConfig.ASPHALT_BLACK_G
    private const val ASPHALT_SRV_B = com.bharatbussim.game.model.RoadBoardStripConfig.ASPHALT_BLACK_B

    @Volatile
    private var cachedPlans: Map<String, DividedMedianPlan> = emptyMap()
    @Volatile
    private var cachedRoadListIdentity: Int = -1

    fun ensurePlans(roads: List<ThrissurOsmRoad>): Map<String, DividedMedianPlan> {
        val key = roads.size * 31 + (roads.firstOrNull()?.frames?.size ?: 0)
        if (cachedPlans.isNotEmpty() && cachedRoadListIdentity == key) return cachedPlans
        val out = HashMap<String, DividedMedianPlan>(roads.size)
        for (road in roads) {
            if (!road.divided || road.frames.size < 6) continue
            out[road.id] = buildPlanForRoad(road, roads)
        }
        cachedPlans = out
        cachedRoadListIdentity = key
        return out
    }

    fun getPlan(road: ThrissurOsmRoad, allRoads: List<ThrissurOsmRoad>? = null): DividedMedianPlan? {
        cachedPlans[road.id]?.let { return it }
        if (allRoads != null) return ensurePlans(allRoads)[road.id]
        return if (road.divided) buildPlanForRoad(road, emptyList()) else null
    }

    fun serviceRoadSideExtentM(road: ThrissurOsmRoad, frame: RoadFrame, sideSign: Float): Float {
        if (road.roadClass != "A") return 0f
        val plan = getPlan(road) ?: return 0f
        return plan.serviceOffsetAt(frame.cumulativeDist, sideSign)
    }

    private fun buildPlanForRoad(road: ThrissurOsmRoad, allRoads: List<ThrissurOsmRoad>): DividedMedianPlan {
        val frames = road.frames
        val totalLen = frames.last().cumulativeDist
        val openings = ArrayList<MedianOpeningSpan>()
        val styleZones = ArrayList<Triple<Float, Float, MedianStyle>>()
        val serviceSpans = buildServiceSpansForRoad(road)

        // 0. Open median cleanly at ALL intersecting T-junctions, cross-roads, and terminal access throats
        val continuationPairs = ThrissurRoadRepository.getContinuationPairs()
        fun isCont(idA: String, idB: String): Boolean =
            continuationPairs.any { (it.first == idA && it.second == idB) || (it.first == idB && it.second == idA) }

        val juncCentersDist = ArrayList<Float>()
        for (bm in ThrissurRoadRepository.getJunctionBellmouths()) {
            if (bm.trunkRoadId == road.id) {
                val idx = bm.tCenterIdx.coerceIn(0, frames.size - 1)
                juncCentersDist.add(frames[idx].cumulativeDist)
            } else if (bm.trunkRoadIdAfter == road.id) {
                var bestIdx = 0; var bestDSq = Float.MAX_VALUE
                for (fi in frames.indices) {
                    val dx = frames[fi].pos.x - bm.centerPos.x
                    val dz = frames[fi].pos.z - bm.centerPos.z
                    val dSq = dx * dx + dz * dz
                    if (dSq < bestDSq) { bestDSq = dSq; bestIdx = fi }
                }
                if (bestDSq < 36f * 36f) juncCentersDist.add(frames[bestIdx].cumulativeDist)
            }
        }
        for (other in allRoads) {
            if (other.id == road.id || other.frames.isEmpty() || isCont(road.id, other.id)) continue
            for (endPt in arrayOf(other.frames.first().pos, other.frames.last().pos)) {
                var bestIdx = -1; var bestDSq = Float.MAX_VALUE
                for (fi in frames.indices) {
                    val f = frames[fi]
                    val dx = f.pos.x - endPt.x
                    val dz = f.pos.z - endPt.z
                    val dSq = dx * dx + dz * dz
                    if (dSq < bestDSq) { bestDSq = dSq; bestIdx = fi }
                }
                if (bestIdx >= 0) {
                    val bf = frames[bestIdx]
                    val snapR = bf.halfWidthM + 6.5f
                    if (bestDSq <= snapR * snapR) {
                        juncCentersDist.add(bf.cumulativeDist)
                    }
                }
            }
        }
        juncCentersDist.sort()
        val dedupJunc = ArrayList<Float>()
        for (d in juncCentersDist) {
            if (d < 10f || d > totalLen - 10f) continue
            if (dedupJunc.isEmpty() || d - dedupJunc.last() >= 28f) {
                dedupJunc.add(d)
                val jf = frames[frameIndexAtDist(frames, d)]
                openings.add(
                    MedianOpeningSpan(
                        roadId = road.id,
                        startDistM = d - 17.5f,
                        endDistM = d + 17.5f,
                        centerDistM = d,
                        centerPos = jf.pos,
                        isPedestrianRefuge = false
                    )
                )
            }
        }

        // Build alternating realistic median regime zones (~350-650m blocks along NH corridors):
        // ~62% planted raised median (wider open stretches), ~20% NJ barrier (urban/tight), ~18% W-beam (fast stretches)
        var cursor = 0f
        var blockIdx = abs(road.id.hashCode()) % 5
        while (cursor < totalLen) {
            val blockLen = 360f + ((blockIdx * 137) % 240)
            val endBlock = min(totalLen, cursor + blockLen)
            val style = when (blockIdx % 6) {
                0, 2, 4 -> MedianStyle.PLANTED_RAISED
                1 -> MedianStyle.NEW_JERSEY
                3 -> MedianStyle.W_BEAM
                else -> if (road.roadClass == "A") MedianStyle.PLANTED_RAISED else MedianStyle.NEW_JERSEY
            }
            styleZones.add(Triple(cursor, endBlock, style))
            cursor = endBlock
            blockIdx++
        }

        // Place U-turn median openings & town pedestrian refuge crossings every 650m..1100m
        // Strictly clear of bridges, toll plazas, Kuthiran merges, and tight bends!
        var nextCheckDist = 420f
        var townOpeningCount = 0
        while (nextCheckDist < totalLen - 220f) {
            val idx = frameIndexAtDist(frames, nextCheckDist)
            val f = frames[idx]
            val fPrev = frames[(idx - 2).coerceAtLeast(0)]
            val fNext = frames[(idx + 2).coerceAtMost(frames.size - 1)]
            val straightness = fPrev.tangent.dotXZ(fNext.tangent)
            val nearEndpoint = nextCheckDist < 180f || nextCheckDist > totalLen - 180f
            val onElevatedOrToll = f.pos.y > 0.25f ||
                isInTollBuffer(road.id, f.pos.z) ||
                (road.id == "ROAD_NH544_MANNUTHY_TO_KUTHIRAN" && f.pos.x > 1790f) ||
                (road.id == "ROAD_NH544_KUTHIRAN_EAST_PALAKKAD" && f.pos.x < 3490f)

            if (!nearEndpoint && !onElevatedOrToll && straightness > 0.996f && !f.centerCovered &&
                dedupJunc.none { abs(it - nextCheckDist) < 55f }
            ) {
                val inTown = serviceSpans.any { nextCheckDist in (it.startDistM + 35f)..(it.endDistM - 35f) }
                val isPedRefuge = inTown && (townOpeningCount % 2 == 0)
                if (inTown) townOpeningCount++
                val halfOpen = if (isPedRefuge) 5.4f else 11.5f
                openings.add(
                    MedianOpeningSpan(
                        roadId = road.id,
                        startDistM = nextCheckDist - halfOpen,
                        endDistM = nextCheckDist + halfOpen,
                        centerDistM = nextCheckDist,
                        centerPos = f.pos,
                        isPedestrianRefuge = isPedRefuge
                    )
                )
                nextCheckDist += if (inTown) 640f else 920f
            } else {
                nextCheckDist += 140f
            }
        }

        return DividedMedianPlan(road.id, openings, styleZones, serviceSpans)
    }

    private fun isInTollBuffer(roadId: String, pz: Float): Boolean {
        if ((roadId == "ROAD_NH544_MANNUTHY_TO_PALIYEKKARA" || roadId == "ROAD_NH544_PALIYEKKARA_TO_CHALAKUDY") &&
            pz in (Zone3Nh544SouthRenderer.TOLL_FLARE_SOUTH_END_Z - 65f)..(Zone3Nh544SouthRenderer.TOLL_FLARE_NORTH_START_Z + 65f)
        ) return true
        if (roadId == "ROAD_NH66_CHAVAKKAD_TO_TRIPRAYAR" &&
            pz in (Zone5Nh66CoastalRenderer.NATTIKA_FLARE_SOUTH_END_Z - 65f)..(Zone5Nh66CoastalRenderer.NATTIKA_FLARE_NORTH_START_Z + 65f)
        ) return true
        return false
    }

    private fun buildServiceSpansForRoad(road: ThrissurOsmRoad): List<ServiceRoadSpan> {
        if (road.roadClass != "A") return emptyList()
        val frames = road.frames
        val out = ArrayList<ServiceRoadSpan>()

        fun scanSide(sideSign: Float, predicate: (RoadFrame) -> Boolean, includePlatform: Boolean) {
            var spanStart = -1f
            var lastValidDist = -1f
            for (i in 0 until frames.size) {
                val f = frames[i]
                val ok = !f.centerCovered && f.pos.y <= 0.25f && predicate(f)
                if (ok) {
                    if (spanStart < 0f) spanStart = f.cumulativeDist
                    lastValidDist = f.cumulativeDist
                } else if (spanStart >= 0f) {
                    if (lastValidDist - spanStart >= 85f) {
                        out.add(ServiceRoadSpan(sideSign, spanStart, lastValidDist, includePlatform))
                    }
                    spanStart = -1f
                }
            }
            if (spanStart >= 0f && lastValidDist - spanStart >= 85f) {
                out.add(ServiceRoadSpan(sideSign, spanStart, lastValidDist, includePlatform))
            }
        }

        for (side in floatArrayOf(-1f, 1f)) {
            scanSide(side, { f ->
                val x = f.pos.x
                val z = f.pos.z
                when (road.id) {
                    "ROAD_NH544_MANNUTHY_TO_KUTHIRAN" ->
                        (x in 790f..1040f) || (x in 1390f..1605f)
                    "ROAD_NH544_KUTHIRAN_EAST_PALAKKAD" ->
                        x in 3485f..3625f
                    "ROAD_NH544_MANNUTHY_TO_PALIYEKKARA" ->
                        (z in -275f..-85f) ||
                            (z in -1290f..-965f && abs(z + 927f) > 36f) ||
                            (z in -1655f..-1555f)
                    "ROAD_NH544_PALIYEKKARA_TO_CHALAKUDY" ->
                        (z in -2045f..-1955f) ||
                            (z in -2860f..-2470f) ||
                            (z in -3810f..-3210f) ||
                            (z in -4740f..-4270f) ||
                            (side > 0f && z in -5460f..-5270f)
                    "ROAD_NH66_CHAVAKKAD_TO_TRIPRAYAR" ->
                        (z in 495f..785f) ||
                            (z in -1155f..-115f) ||
                            (z in -1700f..-1285f) ||
                            (z in -2315f..-2005f)
                    "ROAD_NH66_TRIPRAYAR_TO_KOTTAPURAM" ->
                        (z in -3670f..-2800f)
                    else -> false
                }
            }, includePlatform = true)
        }
        return out
    }

    private fun frameIndexAtDist(frames: List<RoadFrame>, targetDist: Float): Int {
        var lo = 0
        var hi = frames.size - 1
        while (lo < hi) {
            val mid = (lo + hi) ushr 1
            if (frames[mid].cumulativeDist < targetDist) lo = mid + 1 else hi = mid
        }
        return lo
    }

    /**
     * Emits all central median styles (planted raised + gutters/gratings + B/Y end kerbs,
     * New Jersey barrier + seams + anti-glare + delineators, W-beam barrier + I-posts,
     * flush hatched markings, pedestrian refuge cut-throughs + zebra + railings, rounded
     * bullnose ends + hatched U-turn pockets, and solid median collision segments).
     */
    fun emitDividedMediansAndOpenings(
        emitQuad: (
            x0: Float, y0: Float, z0: Float, u0: Float, v0: Float,
            x1: Float, y1: Float, z1: Float, u1: Float, v1: Float,
            x2: Float, y2: Float, z2: Float, u2: Float, v2: Float,
            x3: Float, y3: Float, z3: Float, u3: Float, v3: Float,
            nx: Float, ny: Float, nz: Float,
            r: Float, g: Float, b: Float, matBias: Float, autoNormal: Boolean
        ) -> Unit,
        emitTri: (
            x0: Float, y0: Float, z0: Float, u0: Float, v0: Float,
            x1: Float, y1: Float, z1: Float, u1: Float, v1: Float,
            x2: Float, y2: Float, z2: Float, u2: Float, v2: Float,
            nx: Float, ny: Float, nz: Float,
            r: Float, g: Float, b: Float, matBias: Float
        ) -> Unit,
        barriers: MutableList<RoadsideBarrierInput>,
        road: ThrissurOsmRoad,
        plan: DividedMedianPlan,
        iStart: Int,
        iEnd: Int,
        crownHeightAt: (Int) -> Float,
        isInTollFlare: (Float) -> Boolean
    ) {
        if (!road.divided) return
        val frames = road.frames
        val kerbMat = KeralaRoadMeshBuilder.packMatBias(KeralaRoadMeshBuilder.MAT_KERB, -0.004f)
        val medianMat = KeralaRoadMeshBuilder.packMatBias(KeralaRoadMeshBuilder.MAT_MEDIAN, -0.005f)
        val paintMat = KeralaRoadMeshBuilder.packMatBias(KeralaRoadMeshBuilder.MAT_PAINT, -0.015f)
        val drainMat = KeralaRoadMeshBuilder.packMatBias(KeralaRoadMeshBuilder.MAT_DRAIN_SLAB, -0.003f)
        val footpathMat = KeralaRoadMeshBuilder.packMatBias(KeralaRoadMeshBuilder.MAT_FOOTPATH, -0.004f)

        var prevStyle = MedianStyle.NONE
        var lastPhysFrame: RoadFrame? = null
        var lastPhysY = 0f
        var lastPhysHw = 0.5f
        var lastPhysTaper = false

        fun lerpFrame(a: RoadFrame, b: RoadFrame, targetDist: Float): RoadFrame {
            val span = (b.cumulativeDist - a.cumulativeDist).coerceAtLeast(1e-4f)
            val t = ((targetDist - a.cumulativeDist) / span).coerceIn(0f, 1f)
            val tx = a.tangent.x + (b.tangent.x - a.tangent.x) * t
            val tz = a.tangent.z + (b.tangent.z - a.tangent.z) * t
            val tLen = hypot(tx, tz).coerceAtLeast(1e-4f)
            val nt = Vec3(tx / tLen, 0f, tz / tLen)
            val nr = Vec3(nt.z, 0f, -nt.x)
            return a.copy(
                pos = Vec3(a.pos.x + (b.pos.x - a.pos.x) * t, a.pos.y + (b.pos.y - a.pos.y) * t, a.pos.z + (b.pos.z - a.pos.z) * t),
                tangent = nt,
                right = nr,
                cumulativeDist = targetDist,
                halfWidthM = a.halfWidthM + (b.halfWidthM - a.halfWidthM) * t,
                medianHalfWidthM = a.medianHalfWidthM + (b.medianHalfWidthM - a.medianHalfWidthM) * t
            )
        }

        val cutDists = ArrayList<Float>(8)
        for (i in iStart until iEnd) {
            val fa = frames[i]
            val fb = frames[i + 1]
            val nearEndOfRoad = !road.closedLoop && (i < iStart + 2 || i >= iEnd - 2)
            if (nearEndOfRoad) {
                val wasPhys = prevStyle == MedianStyle.PLANTED_RAISED ||
                    prevStyle == MedianStyle.NEW_JERSEY || prevStyle == MedianStyle.W_BEAM
                if (wasPhys && !lastPhysTaper && lastPhysFrame != null) {
                    emitBullnoseCap(emitQuad, emitTri, lastPhysFrame!!, lastPhysFrame!!.tangent.x, lastPhysFrame!!.tangent.z, lastPhysHw, lastPhysY, prevStyle, kerbMat, medianMat, paintMat)
                }
                prevStyle = MedianStyle.NONE
                lastPhysFrame = null
                continue
            }

            cutDists.clear()
            cutDists.add(fa.cumulativeDist)
            for (opIdx in 0 until plan.openings.size) {
                val op = plan.openings[opIdx]
                if (op.endDistM < fa.cumulativeDist || op.startDistM > fb.cumulativeDist) continue
                for (cd in floatArrayOf(op.startDistM, op.centerDistM - 2.25f, op.centerDistM + 2.25f, op.endDistM)) {
                    if (cd > fa.cumulativeDist + 0.08f && cd < fb.cumulativeDist - 0.08f) {
                        cutDists.add(cd)
                    }
                }
            }
            cutDists.add(fb.cumulativeDist)
            if (cutDists.size > 2) cutDists.sort()

            val baseY0 = fa.pos.y + crownHeightAt(i)
            val baseY1 = fb.pos.y + crownHeightAt(i + 1)

            for (subIdx in 0 until cutDists.size - 1) {
                val dSub0 = cutDists[subIdx]
                val dSub1 = cutDists[subIdx + 1]
                if (dSub1 - dSub0 < 0.05f) continue
                val f0 = if (subIdx == 0) fa else lerpFrame(fa, fb, dSub0)
                val f1 = if (subIdx == cutDists.size - 2) fb else lerpFrame(fa, fb, dSub1)
                val spanTotal = (fb.cumulativeDist - fa.cumulativeDist).coerceAtLeast(1e-4f)
                val u0 = ((dSub0 - fa.cumulativeDist) / spanTotal).coerceIn(0f, 1f)
                val u1 = ((dSub1 - fa.cumulativeDist) / spanTotal).coerceIn(0f, 1f)
                val y0 = baseY0 + (baseY1 - baseY0) * u0
                val y1 = baseY0 + (baseY1 - baseY0) * u1

                val midZ = (f0.pos.z + f1.pos.z) * 0.5f
                val inToll = isInTollFlare(midZ)
                val turnDot = f0.tangent.dotXZ(f1.tangent).coerceIn(-1f, 1f)
                val midDist = (dSub0 + dSub1) * 0.5f
                val midFrame = lerpFrame(fa, fb, midDist)
                val style = plan.styleAt(road, midFrame, turnDot, inToll)

                val kuthiranTaper = isKuthiranMedianTaper(road.id, midFrame.pos.x)
                val minHw = if (kuthiranTaper) 0f else 0.50f
                val hwM0 = f0.medianHalfWidthM.coerceAtLeast(minHw)
                val hwM1 = f1.medianHalfWidthM.coerceAtLeast(minHw)

                // Always cap EVERY physical median start & end with a smooth rounded 0.15m yellow/black curbed bullnose
                val wasPhysical = prevStyle == MedianStyle.PLANTED_RAISED ||
                    prevStyle == MedianStyle.NEW_JERSEY ||
                    prevStyle == MedianStyle.W_BEAM
                val isPhysical = style == MedianStyle.PLANTED_RAISED ||
                    style == MedianStyle.NEW_JERSEY ||
                    style == MedianStyle.W_BEAM
                val openingHere = plan.findOpeningAt(midDist)
                if (wasPhysical && !isPhysical && !lastPhysTaper) {
                    val capF = lastPhysFrame ?: f0
                    emitBullnoseCap(emitQuad, emitTri, capF, capF.tangent.x, capF.tangent.z, lastPhysHw, lastPhysY, prevStyle, kerbMat, medianMat, paintMat)
                } else if (!wasPhysical && isPhysical && !kuthiranTaper) {
                    emitBullnoseCap(emitQuad, emitTri, f0, -f0.tangent.x, -f0.tangent.z, hwM0, y0, style, kerbMat, medianMat, paintMat)
                }
                prevStyle = style
                if (isPhysical) {
                    lastPhysFrame = f1
                    lastPhysY = y1
                    lastPhysHw = hwM1
                    lastPhysTaper = kuthiranTaper
                } else {
                    lastPhysFrame = null
                    lastPhysTaper = false
                }

                if (style == MedianStyle.NONE || style == MedianStyle.BRIDGE_CUSTOM) continue

                val segLen = hypot(f1.pos.x - f0.pos.x, f1.pos.z - f0.pos.z)
                if (segLen < 0.05f) continue

                val studIdx = floor(f0.cumulativeDist / 18f).toInt()
                if (!kuthiranTaper && floor(f1.cumulativeDist / 18f).toInt() != studIdx && !f0.centerCovered) {
                    emitMedianStud(emitQuad, f0, y0, -(hwM0 + 0.50f), 1.0f, 0.72f, 0.12f, paintMat)
                    emitMedianStud(emitQuad, f0, y0, (hwM0 + 0.50f), 1.0f, 0.72f, 0.12f, paintMat)
                }

                when (style) {
                    MedianStyle.PLANTED_RAISED -> {
                        emitPlantedMedianSegment(
                            emitQuad, f0, f1, y0, y1, hwM0, hwM1,
                            paintKerbsBlackYellow = !isKuthiranTrunk(road.id),
                            whiteGrey = isKuthiranTrunk(road.id),
                            taperToRoad = kuthiranTaper,
                            kerbMat = kerbMat, medianMat = medianMat, drainMat = drainMat
                        )
                        barriers.add(
                            RoadsideBarrierInput(
                                x0 = f0.pos.x, z0 = f0.pos.z,
                                x1 = f1.pos.x, z1 = f1.pos.z,
                                halfThick = if (kuthiranTaper) max(0.10f, min(hwM0, hwM1) - 0.10f) else max(0.70f, hwM0 - 0.10f),
                                label = "Divided Highway Planted Median"
                            )
                        )
                    }
                    MedianStyle.NEW_JERSEY, MedianStyle.BRIDGE_OLLUR_NJ -> {
                        emitNewJerseyMedianSegment(
                            emitQuad, f0, f1, y0, y1,
                            hwBot0 = min(0.50f, hwM0 * 0.65f),
                            hwBot1 = min(0.50f, hwM1 * 0.65f),
                            withAntiGlare = (style == MedianStyle.NEW_JERSEY && road.roadClass == "A"),
                            kerbMat = kerbMat, medianMat = medianMat, paintMat = paintMat
                        )
                        if (style == MedianStyle.BRIDGE_OLLUR_NJ && ((i and 7) == 0 && subIdx == 0)) {
                            val jw = f0.halfWidthM - 0.25f
                            emitQuad(
                                f0.pos.x - f0.right.x * jw - f0.tangent.x * 0.18f, y0 + 0.016f, f0.pos.z - f0.right.z * jw - f0.tangent.z * 0.18f, 0f, 0f,
                                f0.pos.x + f0.right.x * jw - f0.tangent.x * 0.18f, y0 + 0.016f, f0.pos.z + f0.right.z * jw - f0.tangent.z * 0.18f, 1f, 0f,
                                f0.pos.x + f0.right.x * jw + f0.tangent.x * 0.18f, y0 + 0.016f, f0.pos.z + f0.right.z * jw + f0.tangent.z * 0.18f, 1f, 1f,
                                f0.pos.x - f0.right.x * jw + f0.tangent.x * 0.18f, y0 + 0.016f, f0.pos.z - f0.right.z * jw + f0.tangent.z * 0.18f, 0f, 1f,
                                0f, 1f, 0f, 0.22f, 0.24f, 0.27f, medianMat, false
                            )
                        }
                        barriers.add(
                            RoadsideBarrierInput(
                                x0 = f0.pos.x, z0 = f0.pos.z,
                                x1 = f1.pos.x, z1 = f1.pos.z,
                                halfThick = 0.52f,
                                label = "New Jersey Concrete Median Barrier"
                            )
                        )
                    }
                    MedianStyle.W_BEAM -> {
                        emitWBeamMedianSegment(emitQuad, f0, f1, y0, y1, hwM0, medianMat, paintMat)
                        barriers.add(
                            RoadsideBarrierInput(
                                x0 = f0.pos.x, z0 = f0.pos.z,
                                x1 = f1.pos.x, z1 = f1.pos.z,
                                halfThick = 0.56f,
                                label = "Galvanized W-Beam Median Barrier"
                            )
                        )
                    }
                    MedianStyle.FLUSH_HATCHED -> {
                        emitFlushHatchedSegment(emitQuad, f0, f1, y0, y1, min(0.85f, hwM0), paintMat)
                    }
                    MedianStyle.PEDESTRIAN_REFUGE -> {
                        val isCutThrough = openingHere != null &&
                            abs(midDist - openingHere.centerDistM) <= 2.35f
                        emitPedestrianRefugeSegment(
                            emitQuad, f0, f1, y0, y1, hwM0,
                            isCutThrough = isCutThrough,
                            kerbMat = kerbMat, medianMat = medianMat, footpathMat = footpathMat, paintMat = paintMat
                        )
                    }
                    MedianStyle.BRIDGE_CUSTOM, MedianStyle.NONE -> {}
                }
            }
        }
        val endedPhys = prevStyle == MedianStyle.PLANTED_RAISED ||
            prevStyle == MedianStyle.NEW_JERSEY || prevStyle == MedianStyle.W_BEAM
        if (endedPhys && !lastPhysTaper && lastPhysFrame != null) {
            emitBullnoseCap(emitQuad, emitTri, lastPhysFrame!!, lastPhysFrame!!.tangent.x, lastPhysFrame!!.tangent.z, lastPhysHw, lastPhysY, prevStyle, kerbMat, medianMat, paintMat)
        }
    }

    private fun emitPlantedMedianSegment(
        emitQuad: (Float, Float, Float, Float, Float, Float, Float, Float, Float, Float, Float, Float, Float, Float, Float, Float, Float, Float, Float, Float, Float, Float, Float, Float, Float, Float, Float, Boolean) -> Unit,
        f0: RoadFrame,
        f1: RoadFrame,
        y0: Float,
        y1: Float,
        hw0: Float,
        hw1: Float,
        paintKerbsBlackYellow: Boolean,
        whiteGrey: Boolean,
        taperToRoad: Boolean,
        kerbMat: Float,
        medianMat: Float,
        drainMat: Float
    ) {
        val h = RoadPlatformConfig.KERB_RISE_M // Uniform 0.15m kerb height across all medians & islands
        val topHw0 = (hw0 - 0.08f).coerceAtLeast(if (taperToRoad) 0f else 0.32f)
        val topHw1 = (hw1 - 0.08f).coerceAtLeast(if (taperToRoad) 0f else 0.32f)
        val segLen = (f1.cumulativeDist - f0.cumulativeDist).coerceAtLeast(0.1f)

        val gutterW = if (taperToRoad) min(0.24f, min(hw0, hw1)) else 0.24f
        val isGrateHere = ((floor(f0.cumulativeDist / 16f).toInt()) != floor(f1.cumulativeDist / 16f).toInt())
        for (side in floatArrayOf(-1f, 1f)) {
            val gr = if (isGrateHere) 0.16f else 0.45f
            val gg = if (isGrateHere) 0.17f else 0.44f
            val gb = if (isGrateHere) 0.19f else 0.42f
            val i0 = side * (hw0 + 0.01f); val o0 = side * (hw0 + gutterW)
            val i1 = side * (hw1 + 0.01f); val o1 = side * (hw1 + gutterW)
            emitQuad(
                f0.pos.x + f0.right.x * min(i0, o0), y0 + 0.004f, f0.pos.z + f0.right.z * min(i0, o0), 0f, f0.cumulativeDist,
                f0.pos.x + f0.right.x * max(i0, o0), y0 + 0.004f, f0.pos.z + f0.right.z * max(i0, o0), 1f, f0.cumulativeDist,
                f1.pos.x + f1.right.x * max(i1, o1), y1 + 0.004f, f1.pos.z + f1.right.z * max(i1, o1), 1f, f1.cumulativeDist,
                f1.pos.x + f1.right.x * min(i1, o1), y1 + 0.004f, f1.pos.z + f1.right.z * min(i1, o1), 0f, f1.cumulativeDist,
                0f, 1f, 0f, gr, gg, gb, drainMat, false
            )
        }

        // Split cleanly on exact 2.0m yellow/black kerb stripe boundaries for continuous UVs & stripes
        val pitch = RoadPlatformConfig.KERB_STRIPE_PITCH_M
        val ts = ArrayList<Float>(8)
        ts.add(0f)
        var sb = (floor(f0.cumulativeDist / pitch) + 1f) * pitch
        while (sb < f1.cumulativeDist - 0.02f) {
            val t = ((sb - f0.cumulativeDist) / segLen).coerceIn(0f, 1f)
            if (t > 0.01f && t < 0.99f) ts.add(t)
            sb += pitch
        }
        ts.add(1f)

        for (s in 0 until ts.lastIndex) {
            val t0 = ts[s]
            val t1 = ts[s + 1]
            val d0 = f0.cumulativeDist + segLen * t0
            val d1 = f0.cumulativeDist + segLen * t1
            val blockIdx = floor((d0 + d1) * 0.5f / pitch).toInt()
            val (kr, kg, kb) = when {
                whiteGrey && (blockIdx and 1) == 0 -> Triple(0.88f, 0.89f, 0.88f)
                paintKerbsBlackYellow && (blockIdx and 1) == 0 -> Triple(KERB_YELLOW_R, KERB_YELLOW_G, KERB_YELLOW_B)
                paintKerbsBlackYellow -> Triple(KERB_BLACK_R, KERB_BLACK_G, KERB_BLACK_B)
                else -> Triple(KERB_CONCRETE_R, KERB_CONCRETE_G, KERB_CONCRETE_B)
            }

            val cx0 = f0.pos.x + (f1.pos.x - f0.pos.x) * t0; val cz0 = f0.pos.z + (f1.pos.z - f0.pos.z) * t0; val cy0 = y0 + (y1 - y0) * t0
            val cx1 = f0.pos.x + (f1.pos.x - f0.pos.x) * t1; val cz1 = f0.pos.z + (f1.pos.z - f0.pos.z) * t1; val cy1 = y0 + (y1 - y0) * t1
            val rx0 = f0.right.x + (f1.right.x - f0.right.x) * t0; val rz0 = f0.right.z + (f1.right.z - f0.right.z) * t0
            val rLen0 = hypot(rx0, rz0).coerceAtLeast(1e-4f); val nx0 = rx0 / rLen0; val nz0 = rz0 / rLen0
            val rx1 = f0.right.x + (f1.right.x - f0.right.x) * t1; val rz1 = f0.right.z + (f1.right.z - f0.right.z) * t1
            val rLen1 = hypot(rx1, rz1).coerceAtLeast(1e-4f); val nx1 = rx1 / rLen1; val nz1 = rz1 / rLen1

            val wB0 = hw0 + (hw1 - hw0) * t0; val wB1 = hw0 + (hw1 - hw0) * t1
            val wT0 = topHw0 + (topHw1 - topHw0) * t0; val wT1 = topHw0 + (topHw1 - topHw0) * t1

            val h0 = h * if (taperToRoad) (wB0 / 0.6f).coerceIn(0f, 1f) else 1f
            val h1 = h * if (taperToRoad) (wB1 / 0.6f).coerceIn(0f, 1f) else 1f
            emitQuad(
                cx0 - nx0 * wB0, cy0, cz0 - nz0 * wB0, 0f, d0,
                cx0 - nx0 * wT0, cy0 + h0, cz0 - nz0 * wT0, 1f, d0,
                cx1 - nx1 * wT1, cy1 + h1, cz1 - nz1 * wT1, 1f, d1,
                cx1 - nx1 * wB1, cy1, cz1 - nz1 * wB1, 0f, d1,
                0f, 1f, 0f, kr, kg, kb, kerbMat, true
            )
            emitQuad(
                cx0 + nx0 * wT0, cy0 + h0, cz0 + nz0 * wT0, 1f, d0,
                cx0 + nx0 * wB0, cy0, cz0 + nz0 * wB0, 0f, d0,
                cx1 + nx1 * wB1, cy1, cz1 + nz1 * wB1, 0f, d1,
                cx1 + nx1 * wT1, cy1 + h1, cz1 + nz1 * wT1, 1f, d1,
                0f, 1f, 0f, kr, kg, kb, kerbMat, true
            )
            emitQuad(
                cx0 - nx0 * wT0, cy0 + h0, cz0 - nz0 * wT0, 0f, d0,
                cx0 + nx0 * wT0, cy0 + h0, cz0 + nz0 * wT0, 1f, d0,
                cx1 + nx1 * wT1, cy1 + h1, cz1 + nz1 * wT1, 1f, d1,
                cx1 - nx1 * wT1, cy1 + h1, cz1 - nz1 * wT1, 0f, d1,
                0f, 1f, 0f, GRASS_R, GRASS_G, GRASS_B, medianMat, false
            )
        }
    }

    private fun emitNewJerseyMedianSegment(
        emitQuad: (Float, Float, Float, Float, Float, Float, Float, Float, Float, Float, Float, Float, Float, Float, Float, Float, Float, Float, Float, Float, Float, Float, Float, Float, Float, Float, Float, Boolean) -> Unit,
        f0: RoadFrame,
        f1: RoadFrame,
        y0: Float,
        y1: Float,
        hwBot0: Float,
        hwBot1: Float,
        withAntiGlare: Boolean,
        kerbMat: Float,
        medianMat: Float,
        paintMat: Float
    ) {
        val hMid = RoadPlatformConfig.KERB_RISE_M
        val hTop = 0.84f
        val hwMid0 = hwBot0 * 0.56f; val hwMid1 = hwBot1 * 0.56f
        val hwTop0 = 0.14f; val hwTop1 = 0.14f
        val d0 = f0.cumulativeDist; val d1 = f1.cumulativeDist

        val toeColIdx = floor((d0 + d1) * 0.5f / RoadPlatformConfig.KERB_STRIPE_PITCH_M).toInt() and 1
        val tr = if (toeColIdx == 0) KERB_YELLOW_R else KERB_BLACK_R
        val tg = if (toeColIdx == 0) KERB_YELLOW_G else KERB_BLACK_G
        val tb = if (toeColIdx == 0) KERB_YELLOW_B else KERB_BLACK_B

        for (side in floatArrayOf(-1f, 1f)) {
            emitQuad(
                f0.pos.x + f0.right.x * side * hwBot0, y0, f0.pos.z + f0.right.z * side * hwBot0, 0f, d0,
                f0.pos.x + f0.right.x * side * hwMid0, y0 + hMid, f0.pos.z + f0.right.z * side * hwMid0, 0.3f, d0,
                f1.pos.x + f1.right.x * side * hwMid1, y1 + hMid, f1.pos.z + f1.right.z * side * hwMid1, 0.3f, d1,
                f1.pos.x + f1.right.x * side * hwBot1, y1, f1.pos.z + f1.right.z * side * hwBot1, 0f, d1,
                0f, 1f, 0f, tr, tg, tb, kerbMat, true
            )
            emitQuad(
                f0.pos.x + f0.right.x * side * hwMid0, y0 + hMid, f0.pos.z + f0.right.z * side * hwMid0, 0.3f, d0,
                f0.pos.x + f0.right.x * side * hwTop0, y0 + hTop, f0.pos.z + f0.right.z * side * hwTop0, 1f, d0,
                f1.pos.x + f1.right.x * side * hwTop1, y1 + hTop, f1.pos.z + f1.right.z * side * hwTop1, 1f, d1,
                f1.pos.x + f1.right.x * side * hwMid1, y1 + hMid, f1.pos.z + f1.right.z * side * hwMid1, 0.3f, d1,
                0f, 1f, 0f, NJ_CONCRETE_R, NJ_CONCRETE_G, NJ_CONCRETE_B, medianMat, true
            )
        }
        // Top cap
        emitQuad(
            f0.pos.x - f0.right.x * hwTop0, y0 + hTop, f0.pos.z - f0.right.z * hwTop0, 0f, d0,
            f0.pos.x + f0.right.x * hwTop0, y0 + hTop, f0.pos.z + f0.right.z * hwTop0, 1f, d0,
            f1.pos.x + f1.right.x * hwTop1, y1 + hTop, f1.pos.z + f1.right.z * hwTop1, 1f, d1,
            f1.pos.x - f1.right.x * hwTop1, y1 + hTop, f1.pos.z - f1.right.z * hwTop1, 0f, d1,
            0f, 1f, 0f, NJ_TOP_R, NJ_TOP_G, NJ_TOP_B, medianMat, false
        )

        // Reflective barrier delineator strip every ~12m + anti-glare slats every ~3m
        val delinBucket = floor(d0 / 12f).toInt()
        if (delinBucket != floor(d1 / 12f).toInt()) {
            val rx = f0.pos.x; val rz = f0.pos.z
            val hB = y0 + hTop + 0.02f; val hT = y0 + hTop + 0.16f
            for (side in floatArrayOf(-1f, 1f)) {
                val px = rx + f0.right.x * side * 0.15f
                val pz = rz + f0.right.z * side * 0.15f
                emitQuad(
                    px - f0.tangent.x * 0.09f, hB, pz - f0.tangent.z * 0.09f, 0f, 0f,
                    px + f0.tangent.x * 0.09f, hB, pz + f0.tangent.z * 0.09f, 1f, 0f,
                    px + f0.tangent.x * 0.09f, hT, pz + f0.tangent.z * 0.09f, 1f, 1f,
                    px - f0.tangent.x * 0.09f, hT, pz - f0.tangent.z * 0.09f, 0f, 1f,
                    side * f0.right.x, 0.1f, side * f0.right.z, YELLOW_R, YELLOW_G, YELLOW_B, paintMat, false
                )
            }
        } else if (withAntiGlare && floor(d0 / 3.2f).toInt() != floor(d1 / 3.2f).toInt()) {
            val sx = f0.pos.x; val sz = f0.pos.z
            val vaneW = 0.11f; val vaneH = 0.56f
            emitQuad(
                sx - f0.right.x * vaneW, y0 + hTop, sz - f0.right.z * vaneW, 0f, 0f,
                sx + f0.right.x * vaneW, y0 + hTop, sz + f0.right.z * vaneW, 1f, 0f,
                sx + f0.right.x * vaneW, y0 + hTop + vaneH, sz + f0.right.z * vaneW, 1f, 1f,
                sx - f0.right.x * vaneW, y0 + hTop + vaneH, sz - f0.right.z * vaneW, 0f, 1f,
                f0.tangent.x, 0f, f0.tangent.z, ANTI_GLARE_R, ANTI_GLARE_G, ANTI_GLARE_B, medianMat, false
            )
        }
    }

    private fun emitWBeamMedianSegment(
        emitQuad: (Float, Float, Float, Float, Float, Float, Float, Float, Float, Float, Float, Float, Float, Float, Float, Float, Float, Float, Float, Float, Float, Float, Float, Float, Float, Float, Float, Boolean) -> Unit,
        f0: RoadFrame,
        f1: RoadFrame,
        y0: Float,
        y1: Float,
        hwM: Float,
        medianMat: Float,
        paintMat: Float
    ) {
        val d0 = f0.cumulativeDist; val d1 = f1.cumulativeDist
        val railOff0 = min(0.38f, hwM * 0.45f)
        val railOff1 = min(0.38f, hwM * 0.45f)
        val botY = 0.42f
        val topY = 0.78f

        // Compact compacted gravel strip under W-beam
        emitQuad(
            f0.pos.x - f0.right.x * 0.46f, y0 + 0.012f, f0.pos.z - f0.right.z * 0.46f, 0f, d0,
            f0.pos.x + f0.right.x * 0.46f, y0 + 0.012f, f0.pos.z + f0.right.z * 0.46f, 1f, d0,
            f1.pos.x + f1.right.x * 0.46f, y1 + 0.012f, f1.pos.z + f1.right.z * 0.46f, 1f, d1,
            f1.pos.x - f1.right.x * 0.46f, y1 + 0.012f, f1.pos.z - f1.right.z * 0.46f, 0f, d1,
            0f, 1f, 0f, 0.36f, 0.34f, 0.32f, medianMat, false
        )

        // Twin corrugated galvanized steel W-beam rails on left & right of central I-posts
        for (side in floatArrayOf(-1f, 1f)) {
            emitQuad(
                f0.pos.x + f0.right.x * side * railOff0, y0 + botY, f0.pos.z + f0.right.z * side * railOff0, 0f, d0,
                f0.pos.x + f0.right.x * side * railOff0, y0 + topY, f0.pos.z + f0.right.z * side * railOff0, 1f, d0,
                f1.pos.x + f1.right.x * side * railOff1, y1 + topY, f1.pos.z + f1.right.z * side * railOff1, 1f, d1,
                f1.pos.x + f1.right.x * side * railOff1, y1 + botY, f1.pos.z + f1.right.z * side * railOff1, 0f, d1,
                0f, 1f, 0f, GALV_R, GALV_G, GALV_B, medianMat, true
            )
        }
        // Galvanized vertical H-posts + spacer cross-straps every 4m + reflective delineator every 8m
        if (floor(d0 / 4f).toInt() != floor(d1 / 4f).toInt()) {
            val pw = 0.08f
            emitQuad(
                f0.pos.x - f0.right.x * pw, y0, f0.pos.z - f0.right.z * pw, 0f, 0f,
                f0.pos.x + f0.right.x * pw, y0, f0.pos.z + f0.right.z * pw, 1f, 0f,
                f0.pos.x + f0.right.x * pw, y0 + topY + 0.04f, f0.pos.z + f0.right.z * pw, 1f, 1f,
                f0.pos.x - f0.right.x * pw, y0 + topY + 0.04f, f0.pos.z - f0.right.z * pw, 0f, 1f,
                f0.tangent.x, 0f, f0.tangent.z, GALV_DARK_R, GALV_DARK_G, GALV_DARK_B, medianMat, false
            )
            // Short cross-channel spacer connecting twin W-beam faces at post
            emitQuad(
                f0.pos.x - f0.right.x * railOff0, y0 + topY - 0.02f, f0.pos.z - f0.right.z * railOff0, 0f, 0f,
                f0.pos.x + f0.right.x * railOff0, y0 + topY - 0.02f, f0.pos.z + f0.right.z * railOff0, 1f, 0f,
                f0.pos.x + f0.right.x * railOff0 + f0.tangent.x * 0.22f, y0 + topY - 0.02f, f0.pos.z + f0.right.z * railOff0 + f0.tangent.z * 0.22f, 1f, 1f,
                f0.pos.x - f0.right.x * railOff0 + f0.tangent.x * 0.22f, y0 + topY - 0.02f, f0.pos.z - f0.right.z * railOff0 + f0.tangent.z * 0.22f, 0f, 1f,
                0f, 1f, 0f, GALV_DARK_R, GALV_DARK_G, GALV_DARK_B, medianMat, false
            )
            if (floor(d0 / 8f).toInt() != floor(d1 / 8f).toInt()) {
                for (side in floatArrayOf(-1f, 1f)) {
                    val rx = f0.pos.x + f0.right.x * side * (railOff0 + 0.02f)
                    val rz = f0.pos.z + f0.right.z * side * (railOff0 + 0.02f)
                    emitQuad(
                        rx - f0.tangent.x * 0.08f, y0 + 0.56f, rz - f0.tangent.z * 0.08f, 0f, 0f,
                        rx + f0.tangent.x * 0.08f, y0 + 0.56f, rz + f0.tangent.z * 0.08f, 1f, 0f,
                        rx + f0.tangent.x * 0.08f, y0 + 0.68f, rz + f0.tangent.z * 0.08f, 1f, 1f,
                        rx - f0.tangent.x * 0.08f, y0 + 0.68f, rz - f0.tangent.z * 0.08f, 0f, 1f,
                        side * f0.right.x, 0f, side * f0.right.z, YELLOW_R, YELLOW_G, YELLOW_B, paintMat, false
                    )
                }
            }
        }
    }

    private fun emitFlushHatchedSegment(
        emitQuad: (Float, Float, Float, Float, Float, Float, Float, Float, Float, Float, Float, Float, Float, Float, Float, Float, Float, Float, Float, Float, Float, Float, Float, Float, Float, Float, Float, Boolean) -> Unit,
        f0: RoadFrame,
        f1: RoadFrame,
        y0: Float,
        y1: Float,
        hwM: Float,
        paintMat: Float
    ) {
        // Double outer yellow boundary lines + angled chevron bars every ~3m
        for (side in floatArrayOf(-1f, 1f)) {
            val l0 = side * (hwM - 0.14f); val l1 = side * hwM
            emitQuad(
                f0.pos.x + f0.right.x * min(l0, l1), y0 + 0.012f, f0.pos.z + f0.right.z * min(l0, l1), 0f, 0f,
                f0.pos.x + f0.right.x * max(l0, l1), y0 + 0.012f, f0.pos.z + f0.right.z * max(l0, l1), 1f, 0f,
                f1.pos.x + f1.right.x * max(l0, l1), y1 + 0.012f, f1.pos.z + f1.right.z * max(l0, l1), 1f, 1f,
                f1.pos.x + f1.right.x * min(l0, l1), y1 + 0.012f, f1.pos.z + f1.right.z * min(l0, l1), 0f, 1f,
                0f, 1f, 0f, YELLOW_R, YELLOW_G, YELLOW_B, paintMat, false
            )
        }
        val b0 = floor(f0.cumulativeDist / 3.0f).toInt()
        if (b0 != floor(f1.cumulativeDist / 3.0f).toInt()) {
            val barW = 0.28f
            val inner = (hwM - 0.16f).coerceAtLeast(0.25f)
            emitQuad(
                f0.pos.x - f0.right.x * inner, y0 + 0.012f, f0.pos.z - f0.right.z * inner, 0f, 0f,
                f0.pos.x + f0.right.x * inner + f0.tangent.x * 0.45f, y0 + 0.012f, f0.pos.z + f0.right.z * inner + f0.tangent.z * 0.45f, 1f, 0f,
                f0.pos.x + f0.right.x * inner + f0.tangent.x * (0.45f + barW), y0 + 0.012f, f0.pos.z + f0.right.z * inner + f0.tangent.z * (0.45f + barW), 1f, 1f,
                f0.pos.x - f0.right.x * inner + f0.tangent.x * barW, y0 + 0.012f, f0.pos.z - f0.right.z * inner + f0.tangent.z * barW, 0f, 1f,
                0f, 1f, 0f, YELLOW_R, YELLOW_G, YELLOW_B, paintMat, false
            )
        }
    }

    private fun emitPedestrianRefugeSegment(
        emitQuad: (Float, Float, Float, Float, Float, Float, Float, Float, Float, Float, Float, Float, Float, Float, Float, Float, Float, Float, Float, Float, Float, Float, Float, Float, Float, Float, Float, Boolean) -> Unit,
        f0: RoadFrame,
        f1: RoadFrame,
        y0: Float,
        y1: Float,
        hwM: Float,
        isCutThrough: Boolean,
        kerbMat: Float,
        medianMat: Float,
        footpathMat: Float,
        paintMat: Float
    ) {
        if (isCutThrough) {
            // Tactile yellow warning paving flush across pedestrian refuge cut-through + zebra stripes flanking both carriageways
            emitQuad(
                f0.pos.x - f0.right.x * hwM, y0 + 0.016f, f0.pos.z - f0.right.z * hwM, 0f, 0f,
                f0.pos.x + f0.right.x * hwM, y0 + 0.016f, f0.pos.z + f0.right.z * hwM, 1f, 0f,
                f1.pos.x + f1.right.x * hwM, y1 + 0.016f, f1.pos.z + f1.right.z * hwM, 1f, 1f,
                f1.pos.x - f1.right.x * hwM, y1 + 0.016f, f1.pos.z - f1.right.z * hwM, 0f, 1f,
                0f, 1f, 0f, YELLOW_R * 0.92f, YELLOW_G * 0.92f, YELLOW_B * 1.1f, paintMat, false
            )
            // Zebra crosswalk stripes on both Left & Right carriageways outside the refuge cut-through!
            val cwStart = hwM + 0.45f
            val cwEnd = (f0.halfWidthM - 1.55f).coerceAtLeast(cwStart + 2f)
            for (side in floatArrayOf(-1f, 1f)) {
                var lat = cwStart + 0.4f
                while (lat < cwEnd) {
                    val lA = side * lat; val lB = side * (lat + 0.50f)
                    emitQuad(
                        f0.pos.x + f0.right.x * min(lA, lB), y0 + 0.015f, f0.pos.z + f0.right.z * min(lA, lB), 0f, 0f,
                        f0.pos.x + f0.right.x * max(lA, lB), y0 + 0.015f, f0.pos.z + f0.right.z * max(lA, lB), 1f, 0f,
                        f1.pos.x + f1.right.x * max(lA, lB), y1 + 0.015f, f1.pos.z + f1.right.z * max(lA, lB), 1f, 1f,
                        f1.pos.x + f1.right.x * min(lA, lB), y1 + 0.015f, f1.pos.z + f1.right.z * min(lA, lB), 0f, 1f,
                        0f, 1f, 0f, WHITE_R, WHITE_G, WHITE_B, paintMat, false
                    )
                    lat += 1.05f
                }
            }
        } else {
            // Paved concrete pedestrian refuge island + galvanized steel safety railing at edges
            val h = RoadPlatformConfig.KERB_RISE_M
            val topHw = (hwM - 0.08f).coerceAtLeast(0.32f)
            val isYellow = (floor((f0.cumulativeDist + f1.cumulativeDist) * 0.5f / RoadPlatformConfig.KERB_STRIPE_PITCH_M).toInt() and 1) == 0
            val kr = if (isYellow) KERB_YELLOW_R else KERB_BLACK_R
            val kg = if (isYellow) KERB_YELLOW_G else KERB_BLACK_G
            val kb = if (isYellow) KERB_YELLOW_B else KERB_BLACK_B
            emitQuad(
                f0.pos.x - f0.right.x * hwM, y0, f0.pos.z - f0.right.z * hwM, 0f, f0.cumulativeDist,
                f0.pos.x - f0.right.x * topHw, y0 + h, f0.pos.z - f0.right.z * topHw, 1f, f0.cumulativeDist,
                f1.pos.x - f1.right.x * topHw, y1 + h, f1.pos.z - f1.right.z * topHw, 1f, f1.cumulativeDist,
                f1.pos.x - f1.right.x * hwM, y1, f1.pos.z - f1.right.z * hwM, 0f, f1.cumulativeDist,
                0f, 1f, 0f, kr, kg, kb, kerbMat, true
            )
            emitQuad(
                f0.pos.x + f0.right.x * topHw, y0 + h, f0.pos.z + f0.right.z * topHw, 1f, f0.cumulativeDist,
                f0.pos.x + f0.right.x * hwM, y0, f0.pos.z + f0.right.z * hwM, 0f, f0.cumulativeDist,
                f1.pos.x + f1.right.x * hwM, y1, f1.pos.z + f1.right.z * hwM, 0f, f1.cumulativeDist,
                f1.pos.x + f1.right.x * topHw, y1 + h, f1.pos.z + f1.right.z * topHw, 1f, f1.cumulativeDist,
                0f, 1f, 0f, kr, kg, kb, kerbMat, true
            )
            val refugeUMax = (topHw * 2f) / RoadPlatformConfig.FOOTPATH_WIDTH_M
            emitQuad(
                f0.pos.x - f0.right.x * topHw, y0 + h, f0.pos.z - f0.right.z * topHw, 0f, f0.cumulativeDist,
                f0.pos.x + f0.right.x * topHw, y0 + h, f0.pos.z + f0.right.z * topHw, refugeUMax, f0.cumulativeDist,
                f1.pos.x + f1.right.x * topHw, y1 + h, f1.pos.z + f1.right.z * topHw, refugeUMax, f1.cumulativeDist,
                f1.pos.x - f1.right.x * topHw, y1 + h, f1.pos.z - f1.right.z * topHw, 0f, f1.cumulativeDist,
                0f, 1f, 0f, 0.65f, 0.63f, 0.59f, footpathMat, false
            )
            for (side in floatArrayOf(-1f, 1f)) {
                val gx = side * (topHw - 0.12f)
                emitQuad(
                    f0.pos.x + f0.right.x * gx, y0 + 0.86f, f0.pos.z + f0.right.z * gx, 0f, f0.cumulativeDist,
                    f0.pos.x + f0.right.x * gx, y0 + 0.96f, f0.pos.z + f0.right.z * gx, 1f, f0.cumulativeDist,
                    f1.pos.x + f1.right.x * gx, y1 + 0.96f, f1.pos.z + f1.right.z * gx, 1f, f1.cumulativeDist,
                    f1.pos.x + f1.right.x * gx, y1 + 0.86f, f1.pos.z + f1.right.z * gx, 0f, f1.cumulativeDist,
                    0f, 1f, 0f, GALV_R, GALV_G, GALV_B, medianMat, true
                )
            }
        }
    }

    private fun emitBullnoseCap(
        emitQuad: (Float, Float, Float, Float, Float, Float, Float, Float, Float, Float, Float, Float, Float, Float, Float, Float, Float, Float, Float, Float, Float, Float, Float, Float, Float, Float, Float, Boolean) -> Unit,
        emitTri: (Float, Float, Float, Float, Float, Float, Float, Float, Float, Float, Float, Float, Float, Float, Float, Float, Float, Float, Float, Float, Float, Float) -> Unit,
        f: RoadFrame,
        outX: Float,
        outZ: Float,
        hwM: Float,
        y: Float,
        style: MedianStyle,
        kerbMat: Float,
        medianMat: Float,
        paintMat: Float
    ) {
        val h = RoadPlatformConfig.KERB_RISE_M
        val baseR = if (style == MedianStyle.NEW_JERSEY) min(0.50f, hwM * 0.65f) else hwM
        val topR = (baseR - 0.08f).coerceAtLeast(0.24f)
        val noseSteps = 24
        val cx = f.pos.x
        val cz = f.pos.z
        val tipY = y + h
        var arcDist = f.cumulativeDist

        for (k in 0 until noseSteps) {
            val a0 = -PI.toFloat() * 0.5f + (PI.toFloat() * k) / noseSteps
            val a1 = -PI.toFloat() * 0.5f + (PI.toFloat() * (k + 1)) / noseSteps
            val bx0 = cx + f.right.x * sin(a0) * baseR + outX * cos(a0) * baseR * 0.95f
            val bz0 = cz + f.right.z * sin(a0) * baseR + outZ * cos(a0) * baseR * 0.95f
            val bx1 = cx + f.right.x * sin(a1) * baseR + outX * cos(a1) * baseR * 0.95f
            val bz1 = cz + f.right.z * sin(a1) * baseR + outZ * cos(a1) * baseR * 0.95f

            val tx0 = cx + f.right.x * sin(a0) * topR + outX * cos(a0) * topR * 0.90f
            val tz0 = cz + f.right.z * sin(a0) * topR + outZ * cos(a0) * topR * 0.90f
            val tx1 = cx + f.right.x * sin(a1) * topR + outX * cos(a1) * topR * 0.90f
            val tz1 = cz + f.right.z * sin(a1) * topR + outZ * cos(a1) * topR * 0.90f

            val segD = hypot(bx1 - bx0, bz1 - bz0)
            val v0 = arcDist
            val v1 = arcDist + segD
            arcDist = v1
            val isYellow = (floor((v0 + v1) * 0.5f / RoadPlatformConfig.KERB_STRIPE_PITCH_M).toInt() and 1) == 0
            val kr = if (isYellow) KERB_YELLOW_R else KERB_BLACK_R
            val kg = if (isYellow) KERB_YELLOW_G else KERB_BLACK_G
            val kb = if (isYellow) KERB_YELLOW_B else KERB_BLACK_B

            emitQuad(
                bx0, y, bz0, 0f, v0,
                bx1, y, bz1, 0f, v1,
                tx1, tipY, tz1, 1f, v1,
                tx0, tipY, tz0, 1f, v0,
                0f, 1f, 0f, kr, kg, kb, kerbMat, true
            )
            emitTri(
                cx, tipY, cz, 0.5f, 0.5f,
                tx0, tipY, tz0, 0f, 1f,
                tx1, tipY, tz1, 1f, 1f,
                0f, 1f, 0f,
                if (style == MedianStyle.PLANTED_RAISED) GRASS_R else NJ_TOP_R,
                if (style == MedianStyle.PLANTED_RAISED) GRASS_G else NJ_TOP_G,
                if (style == MedianStyle.PLANTED_RAISED) GRASS_B else NJ_TOP_B,
                medianMat
            )
        }
        val tipX = cx + outX * (baseR * 0.96f)
        val tipZ = cz + outZ * (baseR * 0.96f)
        emitQuad(
            tipX - f.right.x * 0.35f, y + 0.014f, tipZ - f.right.z * 0.35f, 0f, 0f,
            tipX + f.right.x * 0.35f, y + 0.014f, tipZ + f.right.z * 0.35f, 1f, 0f,
            tipX + f.right.x * 0.25f + outX * 1.4f, y + 0.014f, tipZ + f.right.z * 0.25f + outZ * 1.4f, 1f, 1f,
            tipX - f.right.x * 0.25f + outX * 1.4f, y + 0.014f, tipZ - f.right.z * 0.25f + outZ * 1.4f, 0f, 1f,
            0f, 1f, 0f, YELLOW_R, YELLOW_G, YELLOW_B, paintMat, false
        )
    }

    private fun emitMedianStud(
        emitQuad: (Float, Float, Float, Float, Float, Float, Float, Float, Float, Float, Float, Float, Float, Float, Float, Float, Float, Float, Float, Float, Float, Float, Float, Float, Float, Float, Float, Boolean) -> Unit,
        f: RoadFrame,
        y: Float,
        latOffsetM: Float,
        r: Float,
        g: Float,
        b: Float,
        paintMat: Float
    ) {
        val px = f.pos.x + f.right.x * latOffsetM
        val pz = f.pos.z + f.right.z * latOffsetM
        val s = 0.08f
        emitQuad(
            px - f.right.x * s - f.tangent.x * s, y + 0.022f, pz - f.right.z * s - f.tangent.z * s, 0f, 0f,
            px + f.right.x * s - f.tangent.x * s, y + 0.022f, pz + f.right.z * s - f.tangent.z * s, 1f, 0f,
            px + f.right.x * s + f.tangent.x * s, y + 0.022f, pz + f.right.z * s + f.tangent.z * s, 1f, 1f,
            px - f.right.x * s + f.tangent.x * s, y + 0.022f, pz - f.right.z * s + f.tangent.z * s, 0f, 1f,
            0f, 1f, 0f, r, g, b, paintMat, false
        )
    }

    /**
     * Emits GLES 3.0 chunk-merged parallel town service roads (`5.65m`), kerbed separators (`1.75m`),
     * town pedestrian platforms (`1.75m`), slip-road entry/exit taper ramps, and solid collision
     * barriers outside the service road outer edge!
     */
    fun emitServiceRoadsAndSeparators(
        emitQuad: (
            x0: Float, y0: Float, z0: Float, u0: Float, v0: Float,
            x1: Float, y1: Float, z1: Float, u1: Float, v1: Float,
            x2: Float, y2: Float, z2: Float, u2: Float, v2: Float,
            x3: Float, y3: Float, z3: Float, u3: Float, v3: Float,
            nx: Float, ny: Float, nz: Float,
            r: Float, g: Float, b: Float, matBias: Float, autoNormal: Boolean
        ) -> Unit,
        emitTri: (
            x0: Float, y0: Float, z0: Float, u0: Float, v0: Float,
            x1: Float, y1: Float, z1: Float, u1: Float, v1: Float,
            x2: Float, y2: Float, z2: Float, u2: Float, v2: Float,
            nx: Float, ny: Float, nz: Float,
            r: Float, g: Float, b: Float, matBias: Float
        ) -> Unit,
        barriers: MutableList<RoadsideBarrierInput>,
        road: ThrissurOsmRoad,
        plan: DividedMedianPlan,
        iStart: Int,
        iEnd: Int,
        fuelPlacements: List<ThrissurFuelStationSystem.FuelStationPlacement>,
        platformSegments: MutableList<KeralaRoadMeshBuilder.PlatformRibbonSegment>,
        sideEdgeLookup: (Float) -> List<KeralaRoadMeshBuilder.EdgeSample>,
        scaleAt: (Float, Float, Float) -> Float
    ) {
        if (road.roadClass != "A" || plan.serviceSpans.isEmpty()) return
        val frames = road.frames
        val asphaltMat = KeralaRoadMeshBuilder.packMatBias(KeralaRoadMeshBuilder.MAT_ASPHALT, 0f)
        val paintMat = KeralaRoadMeshBuilder.packMatBias(KeralaRoadMeshBuilder.MAT_PAINT, -0.016f)
        val kerbMat = KeralaRoadMeshBuilder.packMatBias(KeralaRoadMeshBuilder.MAT_KERB, -0.002f)
        val islandMat = KeralaRoadMeshBuilder.packMatBias(KeralaRoadMeshBuilder.MAT_PQC_CONCRETE, -0.002f)
        val tactileMat = KeralaRoadMeshBuilder.packMatBias(KeralaRoadMeshBuilder.MAT_TACTILE, -0.001f)
        val footpathMat = KeralaRoadMeshBuilder.packMatBias(KeralaRoadMeshBuilder.MAT_FOOTPATH, -0.002f)
        val drainMat = KeralaRoadMeshBuilder.packMatBias(KeralaRoadMeshBuilder.MAT_DRAIN_SLAB, -0.002f)
        val lateriteMat = KeralaRoadMeshBuilder.packMatBias(KeralaRoadMeshBuilder.MAT_LATERITE_SHOULDER, 0.002f)

        fun emitSeparatorBullnose(f: RoadFrame, side: Float, inMag: Float, outMag: Float, dirSign: Float) {
            val midLat = (inMag + outMag) * 0.5f
            val rBase = ((outMag - inMag) * 0.5f).coerceAtLeast(0.28f)
            val rTop = (rBase - RoadPlatformConfig.KERB_WIDTH_M).coerceAtLeast(0.10f)
            val h = RoadPlatformConfig.KERB_RISE_M
            val cx = f.pos.x + f.right.x * side * midLat
            val cz = f.pos.z + f.right.z * side * midLat
            val ox = f.tangent.x * dirSign
            val oz = f.tangent.z * dirSign
            val y = f.pos.y
            val noseSteps = RoadPlatformConfig.CURVE_SUBDIVS_PER_QUARTER_TURN.coerceAtLeast(24) * 2
            var arcDist = f.cumulativeDist
            for (k in 0 until noseSteps) {
                val a0 = -PI.toFloat() * 0.5f + (PI.toFloat() * k) / noseSteps
                val a1 = -PI.toFloat() * 0.5f + (PI.toFloat() * (k + 1)) / noseSteps
                val bx0 = cx + f.right.x * side * sin(a0) * rBase + ox * cos(a0) * rBase
                val bz0 = cz + f.right.z * side * sin(a0) * rBase + oz * cos(a0) * rBase
                val bx1 = cx + f.right.x * side * sin(a1) * rBase + ox * cos(a1) * rBase
                val bz1 = cz + f.right.z * side * sin(a1) * rBase + oz * cos(a1) * rBase
                val tx0 = cx + f.right.x * side * sin(a0) * rTop + ox * cos(a0) * rTop
                val tz0 = cz + f.right.z * side * sin(a0) * rTop + oz * cos(a0) * rTop
                val tx1 = cx + f.right.x * side * sin(a1) * rTop + ox * cos(a1) * rTop
                val tz1 = cz + f.right.z * side * sin(a1) * rTop + oz * cos(a1) * rTop
                val segD = hypot(bx1 - bx0, bz1 - bz0)
                val v0 = arcDist; val v1 = arcDist + segD; arcDist = v1
                val isYellow = (floor((v0 + v1) * 0.5f / RoadPlatformConfig.KERB_STRIPE_PITCH_M).toInt() and 1) == 0
                val kr = if (isYellow) KERB_YELLOW_R else KERB_BLACK_R
                val kg = if (isYellow) KERB_YELLOW_G else KERB_BLACK_G
                val kb = if (isYellow) KERB_YELLOW_B else KERB_BLACK_B
                emitQuad(
                    bx0, y, bz0, 0f, v0,
                    bx1, y, bz1, 0f, v1,
                    tx1, y + h, tz1, 1f, v1,
                    tx0, y + h, tz0, 1f, v0,
                    0f, 1f, 0f, kr, kg, kb, kerbMat, true
                )
                emitTri(
                    cx, y + h, cz, 0.5f, v0,
                    tx0, y + h, tz0, 0f, v0,
                    tx1, y + h, tz1, 1f, v1,
                    0f, 1f, 0f,
                    RoadPlatformConfig.ISLAND_CONCRETE_R,
                    RoadPlatformConfig.ISLAND_CONCRETE_G,
                    RoadPlatformConfig.ISLAND_CONCRETE_B,
                    islandMat
                )
            }
        }

        val stations = fuelPlacements.filter { it.roadId == road.id }
        fun lerpFrame(a: RoadFrame, b: RoadFrame, targetDist: Float): RoadFrame {
            val span = (b.cumulativeDist - a.cumulativeDist).coerceAtLeast(1e-4f)
            val t = ((targetDist - a.cumulativeDist) / span).coerceIn(0f, 1f)
            val tx = a.tangent.x + (b.tangent.x - a.tangent.x) * t
            val tz = a.tangent.z + (b.tangent.z - a.tangent.z) * t
            val tLen = hypot(tx, tz).coerceAtLeast(1e-4f)
            val nt = Vec3(tx / tLen, 0f, tz / tLen)
            val nr = Vec3(nt.z, 0f, -nt.x)
            return a.copy(
                pos = Vec3(a.pos.x + (b.pos.x - a.pos.x) * t, a.pos.y + (b.pos.y - a.pos.y) * t, a.pos.z + (b.pos.z - a.pos.z) * t),
                tangent = nt,
                right = nr,
                cumulativeDist = targetDist,
                halfWidthM = a.halfWidthM + (b.halfWidthM - a.halfWidthM) * t,
                medianHalfWidthM = a.medianHalfWidthM + (b.medianHalfWidthM - a.medianHalfWidthM) * t
            )
        }

        for (span in plan.serviceSpans) {
            val side = span.sideSign
            val edgeSamples = sideEdgeLookup(side)
            fun edgeClearRAt(distM: Float): Float {
                if (edgeSamples.isEmpty()) return 999f
                var lo = 0
                var hi = edgeSamples.lastIndex
                while (lo < hi) {
                    val mid = (lo + hi) ushr 1
                    if (edgeSamples[mid].distM < distM) lo = mid + 1 else hi = mid
                }
                val b = edgeSamples[lo]
                if (lo == 0 || b.distM <= distM) return b.maxOutRadiusM
                val a = edgeSamples[lo - 1]
                val spanD = (b.distM - a.distM).coerceAtLeast(1e-4f)
                val t = ((distM - a.distM) / spanD).coerceIn(0f, 1f)
                return a.maxOutRadiusM + (b.maxOutRadiusM - a.maxOutRadiusM) * t
            }

            val svcPlatformNodes = ArrayList<RoadPlatformConfig.PlatformEdgeNode>(iEnd - iStart + 4)
            var svcCapStart = false
            fun flushServicePlatformRun(capEnd: Boolean) {
                if (svcPlatformNodes.size >= 2) {
                    platformSegments.add(
                        KeralaRoadMeshBuilder.PlatformRibbonSegment(
                            nodes = ArrayList(svcPlatformNodes),
                            closed = false,
                            capStart = svcCapStart,
                            capEnd = capEnd,
                            clampToTerminalVerge = true
                        )
                    )
                }
                svcPlatformNodes.clear()
            }
            fun appendServiceNode(node: RoadPlatformConfig.PlatformEdgeNode) {
                val last = svcPlatformNodes.lastOrNull()
                if (last != null && abs(last.distM - node.distM) < 0.01f &&
                    hypot(last.x - node.x, last.z - node.z) < 0.01f
                ) {
                    svcPlatformNodes[svcPlatformNodes.lastIndex] = node
                } else {
                    svcPlatformNodes.add(node)
                }
            }
            var prevHadSep = false
            var lastSepFrame: RoadFrame? = null
            var lastSepIn = 0f
            var lastSepOut = 0f

            for (i in iStart until iEnd) {
                val fa = frames[i]
                val fb = frames[i + 1]
                if (fb.cumulativeDist <= span.startDistM + 1e-4f || fa.cumulativeDist >= span.endDistM - 1e-4f) {
                    if (prevHadSep && lastSepFrame != null) {
                        emitSeparatorBullnose(lastSepFrame!!, side, lastSepIn, lastSepOut, +1f)
                        prevHadSep = false
                    }
                    flushServicePlatformRun(capEnd = false)
                    svcCapStart = false
                    continue
                }
                val d0 = max(fa.cumulativeDist, span.startDistM)
                val d1 = min(fb.cumulativeDist, span.endDistM)
                if (d1 - d0 < 1e-3f) continue
                val f0 = if (d0 > fa.cumulativeDist + 1e-4f) lerpFrame(fa, fb, d0) else fa
                val f1 = if (d1 < fb.cumulativeDist - 1e-4f) lerpFrame(fa, fb, d1) else fb

                if ((f0.leftEdgeCovered && side < 0f || f0.rightEdgeCovered && side > 0f) ||
                    (f1.leftEdgeCovered && side < 0f || f1.rightEdgeCovered && side > 0f)
                ) {
                    if (prevHadSep && lastSepFrame != null) {
                        emitSeparatorBullnose(lastSepFrame!!, side, lastSepIn, lastSepOut, +1f)
                        prevHadSep = false
                    }
                    flushServicePlatformRun(capEnd = false)
                    svcCapStart = false
                    continue
                }

                val fade0 = min((d0 - span.startDistM) / 24f, (span.endDistM - d0) / 24f).coerceIn(0f, 1f)
                val fade1 = min((d1 - span.startDistM) / 24f, (span.endDistM - d1) / 24f).coerceIn(0f, 1f)
                val isSlip = fade0 < 0.99f || fade1 < 0.99f
                val sBlend0 = 0.5f - 0.5f * cos(fade0 * PI.toFloat())
                val sBlend1 = 0.5f - 0.5f * cos(fade1 * PI.toFloat())

                val mainEdge0 = KeralaRoadMeshBuilder.carriagewayEdgeMag(road, f0, side)
                val mainEdge1 = KeralaRoadMeshBuilder.carriagewayEdgeMag(road, f1, side)
                val base0 = com.bharatbussim.game.model.RoadBoardStripConfig.pavedOuterOffsetM(road, f0, side)
                val base1 = com.bharatbussim.game.model.RoadBoardStripConfig.pavedOuterOffsetM(road, f1, side)
                val targetOut0 = base0 + SERVICE_ROAD_OUTER_OFF_M
                val targetOut1 = base1 + SERVICE_ROAD_OUTER_OFF_M
                val sOut0 = mainEdge0 + (targetOut0 - mainEdge0) * sBlend0
                val sOut1 = mainEdge1 + (targetOut1 - mainEdge1) * sBlend1

                fun pt(f: RoadFrame, latMag: Float, yOff: Float) = Vec3(
                    f.pos.x + f.right.x * side * latMag,
                    f.pos.y + yOff,
                    f.pos.z + f.right.z * side * latMag
                )

                val sepOut0 = base0 + SERVICE_SEP_OUTER_OFF_M
                val sepOut1 = base1 + SERVICE_SEP_OUTER_OFF_M
                val edge0 = pt(f0, sOut0, 0f)
                val edge1 = pt(f1, sOut1, 0f)
                val drivewayCuts = stations.asSequence().filter { it.roadSide == side }.flatMap { station ->
                    sequenceOf(-ThrissurFuelStationSystem.DRIVEWAY_CENTER_X, ThrissurFuelStationSystem.DRIVEWAY_CENTER_X)
                        .mapNotNull { station.drivewayRange(edge0, edge1, it) }
                }.sortedBy { it.first }.toList()
                val midAsph = pt(f0, (sepOut0 + sOut0) * 0.5f, 0f)
                val nearTerminalGate = BusTerminalRegistry.allTerminals().any { term ->
                    val gx0 = term.entryPoint.x; val gz0 = term.entryPoint.z
                    val gx1 = term.exitPoint.x; val gz1 = term.exitPoint.z
                    hypot(midAsph.x - gx0, midAsph.z - gz0) < 28f ||
                        hypot(midAsph.x - gx1, midAsph.z - gz1) < 28f ||
                        hypot(f0.pos.x - gx0, f0.pos.z - gz0) < 32f ||
                        hypot(f0.pos.x - gx1, f0.pos.z - gz1) < 32f
                }

                val hasSepHere = !isSlip && !nearTerminalGate
                if (hasSepHere && !prevHadSep) {
                    emitSeparatorBullnose(f0, side, mainEdge0, sepOut0, -1f)
                } else if (!hasSepHere && prevHadSep && lastSepFrame != null) {
                    emitSeparatorBullnose(lastSepFrame!!, side, lastSepIn, lastSepOut, +1f)
                }
                prevHadSep = hasSepHere
                if (hasSepHere) {
                    lastSepFrame = f1
                    lastSepIn = mainEdge1
                    lastSepOut = sepOut1
                }

                // 1. Unified +0.15m Raised Signboard & Separator Island with 2.0m alternating yellow/black curbs on BOTH faces
                if (hasSepHere) {
                    val h = RoadPlatformConfig.KERB_RISE_M
                    val kw = RoadPlatformConfig.KERB_WIDTH_M
                    val pitch = RoadPlatformConfig.KERB_STRIPE_PITCH_M
                    val segLen = (d1 - d0).coerceAtLeast(0.1f)
                    val ts = ArrayList<Float>(6)
                    ts.add(0f)
                    var sb = (floor(d0 / pitch) + 1f) * pitch
                    while (sb < d1 - 0.02f) {
                        val t = ((sb - d0) / segLen).coerceIn(0f, 1f)
                        if (t > 0.01f && t < 0.99f) ts.add(t)
                        sb += pitch
                    }
                    ts.add(1f)
                    for (sIdx in 0 until ts.lastIndex) {
                        val t0 = ts[sIdx]; val t1 = ts[sIdx + 1]
                        val sd0 = d0 + segLen * t0; val sd1 = d0 + segLen * t1
                        val isYellow = (floor((sd0 + sd1) * 0.5f / pitch).toInt() and 1) == 0
                        val kr = if (isYellow) KERB_YELLOW_R else KERB_BLACK_R
                        val kg = if (isYellow) KERB_YELLOW_G else KERB_BLACK_G
                        val kb = if (isYellow) KERB_YELLOW_B else KERB_BLACK_B
                        fun lerpPt(lat0: Float, lat1: Float, t: Float, yOff: Float): Vec3 {
                            val a = pt(f0, lat0, yOff); val b = pt(f1, lat1, yOff)
                            return Vec3(a.x + (b.x - a.x) * t, a.y + (b.y - a.y) * t, a.z + (b.z - a.z) * t)
                        }
                        val inBot0 = lerpPt(mainEdge0, mainEdge1, t0, 0f)
                        val inBot1 = lerpPt(mainEdge0, mainEdge1, t1, 0f)
                        val inTop0 = lerpPt(mainEdge0 + kw, mainEdge1 + kw, t0, h)
                        val inTop1 = lerpPt(mainEdge0 + kw, mainEdge1 + kw, t1, h)
                        val outTop0 = lerpPt(sepOut0 - kw, sepOut1 - kw, t0, h)
                        val outTop1 = lerpPt(sepOut0 - kw, sepOut1 - kw, t1, h)
                        val outBot0 = lerpPt(sepOut0, sepOut1, t0, 0f)
                        val outBot1 = lerpPt(sepOut0, sepOut1, t1, 0f)
                        // Main-highway-facing 0.15m yellow/black curb
                        emitQuad(
                            inBot0.x, inBot0.y, inBot0.z, 0f, sd0,
                            inTop0.x, inTop0.y, inTop0.z, 1f, sd0,
                            inTop1.x, inTop1.y, inTop1.z, 1f, sd1,
                            inBot1.x, inBot1.y, inBot1.z, 0f, sd1,
                            0f, 1f, 0f, kr, kg, kb, kerbMat, true
                        )
                        // Welded grey concrete signboard & separator island top surface
                        emitQuad(
                            inTop0.x, inTop0.y, inTop0.z, 0f, sd0,
                            outTop0.x, outTop0.y, outTop0.z, 1f, sd0,
                            outTop1.x, outTop1.y, outTop1.z, 1f, sd1,
                            inTop1.x, inTop1.y, inTop1.z, 0f, sd1,
                            0f, 1f, 0f,
                            RoadPlatformConfig.ISLAND_CONCRETE_R,
                            RoadPlatformConfig.ISLAND_CONCRETE_G,
                            RoadPlatformConfig.ISLAND_CONCRETE_B,
                            islandMat, false
                        )
                        // Service-road-facing 0.15m yellow/black curb
                        emitQuad(
                            outTop0.x, outTop0.y, outTop0.z, 1f, sd0,
                            outBot0.x, outBot0.y, outBot0.z, 0f, sd0,
                            outBot1.x, outBot1.y, outBot1.z, 0f, sd1,
                            outTop1.x, outTop1.y, outTop1.z, 1f, sd1,
                            0f, 1f, 0f, kr, kg, kb, kerbMat, true
                        )
                    }
                    if (!nearTerminalGate) {
                        val sepMid0 = (mainEdge0 + sepOut0) * 0.5f
                        val sepMid1 = (mainEdge1 + sepOut1) * 0.5f
                        val sepHalf = (((sepOut0 - mainEdge0) + (sepOut1 - mainEdge1)) * 0.25f - 0.10f).coerceAtLeast(0.35f)
                        val sp0 = pt(f0, sepMid0, 0f)
                        val sp1 = pt(f1, sepMid1, 0f)
                        barriers.add(
                            RoadsideBarrierInput(
                                x0 = sp0.x, z0 = sp0.z,
                                x1 = sp1.x, z1 = sp1.z,
                                halfThick = sepHalf,
                                label = "Service Road Separator Island"
                            )
                        )
                    }
                }

                // 2. Service road asphalt carriageway (starts flush at mainEdge on slip ramps & gates for 0.000m weld!)
                val sIn0 = if (hasSepHere) sepOut0 else mainEdge0
                val sIn1 = if (hasSepHere) sepOut1 else mainEdge1
                val aIn0 = pt(f0, sIn0, 0f)
                val aOut0 = pt(f0, sOut0, 0f)
                val aIn1 = pt(f1, sIn1, 0f)
                val aOut1 = pt(f1, sOut1, 0f)
                emitQuad(
                    aIn0.x, aIn0.y, aIn0.z, 0f, d0,
                    aOut0.x, aOut0.y, aOut0.z, 1f, d0,
                    aOut1.x, aOut1.y, aOut1.z, 1f, d1,
                    aIn1.x, aIn1.y, aIn1.z, 0f, d1,
                    0f, 1f, 0f, ASPHALT_SRV_R, ASPHALT_SRV_G, ASPHALT_SRV_B, asphaltMat, true
                )

                // 3. One-way 1-lane service road markings
                if (!isSlip) {
                    val inEdge0 = sIn0 + 0.35f; val inEdge1 = sIn1 + 0.35f
                    val outEdge0 = sOut0 - 0.35f; val outEdge1 = sOut1 - 0.35f
                    for (edgePair in arrayOf(Pair(inEdge0, inEdge1), Pair(outEdge0, outEdge1))) {
                        val e0 = edgePair.first; val e1 = edgePair.second
                        val mA0 = pt(f0, e0 - 0.06f, 0.010f); val mB0 = pt(f0, e0 + 0.06f, 0.010f)
                        val mA1 = pt(f1, e1 - 0.06f, 0.010f); val mB1 = pt(f1, e1 + 0.06f, 0.010f)
                        emitQuad(
                            mA0.x, mA0.y, mA0.z, 0f, d0,
                            mB0.x, mB0.y, mB0.z, 1f, d0,
                            mB1.x, mB1.y, mB1.z, 1f, d1,
                            mA1.x, mA1.y, mA1.z, 0f, d1,
                            0f, 1f, 0f, WHITE_R, WHITE_G, WHITE_B, paintMat, false
                        )
                    }
                    if (floor(d0 / 48.0f).toInt() != floor(d1 / 48.0f).toInt()) {
                        val midL = (sIn0 + sOut0) * 0.5f
                        val cPt = pt(f0, midL, 0.012f)
                        val dirSign = if (side < 0f) 1f else -1f
                        val ax = f0.tangent.x * dirSign; val az = f0.tangent.z * dirSign
                        val rx = f0.right.x * dirSign; val rz = f0.right.z * dirSign
                        emitQuad(
                            cPt.x - rx * 0.14f - ax * 1.1f, cPt.y, cPt.z - rz * 0.14f - az * 1.1f, 0f, 0f,
                            cPt.x + rx * 0.14f - ax * 1.1f, cPt.y, cPt.z + rz * 0.14f - az * 1.1f, 1f, 0f,
                            cPt.x + rx * 0.14f + ax * 0.8f, cPt.y, cPt.z + rz * 0.14f + az * 0.8f, 1f, 1f,
                            cPt.x - rx * 0.14f + ax * 0.8f, cPt.y, cPt.z - rz * 0.14f + az * 0.8f, 0f, 1f,
                            0f, 1f, 0f, WHITE_R, WHITE_G, WHITE_B, paintMat, false
                        )
                    }
                } else if (drivewayCuts.isEmpty() && !nearTerminalGate && (sBlend0 > 0.12f || sBlend1 > 0.12f)) {
                    val period = 6.0f
                    val dashLen = 2.5f
                    var cycle = floor(d0 / period) * period
                    while (cycle < d1) {
                        val aDist = max(d0, cycle)
                        val bDist = min(d1, cycle + dashLen)
                        if (bDist - aDist > 0.05f && (d1 - d0) > 1e-4f) {
                            val u0 = ((aDist - d0) / (d1 - d0)).coerceIn(0f, 1f)
                            val u1 = ((bDist - d0) / (d1 - d0)).coerceIn(0f, 1f)
                            val lat0 = (sOut0 - 0.35f) + ((sOut1 - 0.35f) - (sOut0 - 0.35f)) * u0
                            val lat1 = (sOut0 - 0.35f) + ((sOut1 - 0.35f) - (sOut0 - 0.35f)) * u1
                            val gf0 = lerpFrame(f0, f1, aDist)
                            val gf1 = lerpFrame(f0, f1, bDist)
                            val g0 = pt(gf0, lat0 - 0.06f, 0.010f)
                            val g1 = pt(gf0, lat0 + 0.06f, 0.010f)
                            val g2 = pt(gf1, lat1 + 0.06f, 0.010f)
                            val g3 = pt(gf1, lat1 - 0.06f, 0.010f)
                            emitQuad(
                                g0.x, g0.y, g0.z, 0f, aDist,
                                g1.x, g1.y, g1.z, 1f, aDist,
                                g2.x, g2.y, g2.z, 1f, bDist,
                                g3.x, g3.y, g3.z, 0f, bDist,
                                0f, 1f, 0f, WHITE_R, WHITE_G, WHITE_B, paintMat, false
                            )
                        }
                        cycle += period
                    }
                }

                // 4. Continuous canonical 0.15m B/Y kerb + storm drain + pedestrian platform + laterite skirt
                if (span.includePlatform) {
                    val ox0 = f0.right.x * side; val oz0 = f0.right.z * side
                    val ox1 = f1.right.x * side; val oz1 = f1.right.z * side
                    val ks0 = scaleAt(edge0.x, f0.pos.y, edge0.z)
                    val ks1 = scaleAt(edge1.x, f1.pos.y, edge1.z)
                    val islW0 = if (hasSepHere) 0f else KeralaRoadMeshBuilder.signboardIslandWidthAt(road, f0, side) * (1f - sBlend0) * ks0
                    val islW1 = if (hasSepHere) 0f else KeralaRoadMeshBuilder.signboardIslandWidthAt(road, f1, side) * (1f - sBlend1) * ks1
                    val clr0 = max(RoadPlatformConfig.KERB_WIDTH_M + 1.80f, edgeClearRAt(d0) - max(0f, sOut0 - mainEdge0))
                    val clr1 = max(RoadPlatformConfig.KERB_WIDTH_M + 1.80f, edgeClearRAt(d1) - max(0f, sOut1 - mainEdge1))
                    val n0 = RoadPlatformConfig.PlatformEdgeNode(edge0.x, f0.pos.y, edge0.z, ox0, oz0, d0, clr0, ks0, false, islW0)
                    val n1 = RoadPlatformConfig.PlatformEdgeNode(edge1.x, f1.pos.y, edge1.z, ox1, oz1, d1, clr1, ks1, false, islW1)
                    val barrierOut = RoadPlatformConfig.KERB_WIDTH_M + 0.48f

                    if (drivewayCuts.isEmpty()) {
                        appendServiceNode(n0)
                        appendServiceNode(n1)
                        if (!nearTerminalGate) {
                            barriers.add(
                                RoadsideBarrierInput(
                                    x0 = edge0.x + ox0 * barrierOut, z0 = edge0.z + oz0 * barrierOut,
                                    x1 = edge1.x + ox1 * barrierOut, z1 = edge1.z + oz1 * barrierOut,
                                    halfThick = 0.55f,
                                    label = "Service Road Town Platform"
                                )
                            )
                        }
                    } else {
                        var start = 0f
                        for ((cutStart, cutEnd) in drivewayCuts) {
                            if (cutStart > start + 1e-4f) {
                                val sub0 = RoadPlatformConfig.interpolateNode(n0, n1, d0 + (d1 - d0) * start)
                                val sub1 = RoadPlatformConfig.interpolateNode(n0, n1, d0 + (d1 - d0) * cutStart)
                                appendServiceNode(sub0)
                                appendServiceNode(sub1)
                                if (!nearTerminalGate) {
                                    barriers.add(
                                        RoadsideBarrierInput(
                                            x0 = sub0.x + sub0.outX * barrierOut, z0 = sub0.z + sub0.outZ * barrierOut,
                                            x1 = sub1.x + sub1.outX * barrierOut, z1 = sub1.z + sub1.outZ * barrierOut,
                                            halfThick = 0.55f,
                                            label = "Service Road Town Platform"
                                        )
                                    )
                                }
                            }
                            flushServicePlatformRun(capEnd = true)
                            svcCapStart = true
                            start = max(start, cutEnd)
                        }
                        if (start < 1f - 1e-4f) {
                            val sub0 = RoadPlatformConfig.interpolateNode(n0, n1, d0 + (d1 - d0) * start)
                            val sub1 = n1
                            appendServiceNode(sub0)
                            appendServiceNode(sub1)
                            if (!nearTerminalGate) {
                                barriers.add(
                                    RoadsideBarrierInput(
                                        x0 = sub0.x + sub0.outX * barrierOut, z0 = sub0.z + sub0.outZ * barrierOut,
                                        x1 = sub1.x + sub1.outX * barrierOut, z1 = sub1.z + sub1.outZ * barrierOut,
                                        halfThick = 0.55f,
                                        label = "Service Road Town Platform"
                                    )
                                )
                            }
                        }
                    }
                } else {
                    flushServicePlatformRun(capEnd = false)
                    svcCapStart = false
                    if (drivewayCuts.isEmpty() && !nearTerminalGate) {
                        barriers.add(
                            RoadsideBarrierInput(
                                x0 = aOut0.x + f0.right.x * side * 0.5f, z0 = aOut0.z + f0.right.z * side * 0.5f,
                                x1 = aOut1.x + f1.right.x * side * 0.5f, z1 = aOut1.z + f1.right.z * side * 0.5f,
                                halfThick = 0.50f,
                                label = "Service Road Outer Edge"
                            )
                        )
                    }
                }
            }
            if (prevHadSep && lastSepFrame != null) {
                emitSeparatorBullnose(lastSepFrame!!, side, lastSepIn, lastSepOut, +1f)
            }
            flushServicePlatformRun(capEnd = false)
        }
    }
}
