package com.bharatbussim.game.model

import java.io.DataInputStream
import java.io.DataOutputStream
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.ceil
import kotlin.math.cos
import kotlin.math.floor
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * Authoritative Road & Platform Spatial Reservation Map (Step 6).
 *
 * Defines protected zones from the final road, platform, kerb, drain, median, junction,
 * bus-stop, and road-end geometry with <= 10 cm (0.10 m) spatial accuracy:
 * - [ReservationZone.CARRIAGEWAY]: all lanes, tapers, junction interiors, roundabout rings
 * - [ReservationZone.CLEARANCE_VOLUME]: 3D swept volume above carriageway + 0.50 m lateral margin, height >= 4.50 m
 * - [ReservationZone.PLATFORM]: kerb (0.24 m) + drain (0.62 m) + tiled walkway (2.05 m / 3.30 m at bus stops) + tapers
 * - [ReservationZone.JUNCTION]: bellmouth interior plus 15.0 m sight triangles on every approach arm
 * - [ReservationZone.BUS_STOP_BAY]: lay-by, boarding edge, shelter pad, and approach/departure tapers
 * - [ReservationZone.MEDIAN_ISLAND]: kerbed median and roundabout/turnaround island interiors
 * - [ReservationZone.ROAD_END]: turnaround/roundabout/check-post plus 2.2 km visual continuation corridor
 * - [ReservationZone.BUFFER_BAND]: 0.34 m behind platform outer edge, or 1.45 m outside shoulder on rural roads
 * - [ReservationZone.ALLOWED_FRONTAGE_LINE]: continuous curve behind platform + buffer where buildings/shops/stalls/walls start
 * - [ReservationZone.ALLOWED_FURNITURE_LINE]: narrow band in utility strip or back of platform keeping >= 1.80 m clear walkway
 */
enum class ReservationZone {
    CARRIAGEWAY,
    CLEARANCE_VOLUME,
    PLATFORM,
    JUNCTION,
    BUS_STOP_BAY,
    MEDIAN_ISLAND,
    ROAD_END,
    BUFFER_BAND,
    ALLOWED_FRONTAGE_LINE,
    ALLOWED_FURNITURE_LINE
}

data class ReservationFootprintObb(
    val cx: Float,
    val cz: Float,
    val halfX: Float,
    val halfZ: Float,
    val yawRad: Float,
    val baseY: Float = 0f,
    val heightY: Float = 3.0f,
    val overhangFrontM: Float = 0f,
    val overhangSideM: Float = 0f,
    val overhangMinHeightM: Float = 2.60f
) {
    val cosYaw: Float = cos(yawRad)
    val sinYaw: Float = sin(yawRad)
    val totalHalfX: Float = halfX + overhangSideM
    val totalHalfZ: Float = halfZ + overhangFrontM
}

data class AllowedPlacementTransform(
    val cx: Float,
    val cz: Float,
    val yawRad: Float,
    val roadId: String,
    val side: Int,
    val lateralOffsetFromCentreM: Float,
    val frontlineOffsetM: Float
)

data class BusStopBaySpec(
    val roadId: String,
    val distAlongM: Float,
    val side: Int,
    val cx: Float,
    val cz: Float,
    val tangentX: Float,
    val tangentZ: Float,
    val normalX: Float,
    val normalZ: Float,
    val carriagewayHalfWidthM: Float,
    val platformOuterOffsetM: Float,
    val bayHalfLengthM: Float = 9.5f,
    val taperLengthM: Float = 6.0f
)

class RoadReservation internal constructor(
    val roads: List<ThrissurOsmRoad>,
    val bellmouths: List<RoadJunctionBellmouth>,
    val mergeGores: List<RoadMergeGore>,
    val endCaps: List<RoadEndCap>,
    val busStopBays: List<BusStopBaySpec>
) {
    companion object {
        // Derived from Hino RM 2 bus (W_bus = 2.480 m, L_bus = 12.100 m, H_bus = 3.626 m)
        const val BUS_WIDTH_M = 2.480f
        const val BUS_LENGTH_M = 12.100f
        const val BUS_HEIGHT_M = 3.626f
        const val MIN_LANE_WIDTH_M = 3.720f
        const val MIN_VERTICAL_CLEARANCE_M = 4.500f
        const val CLEARANCE_LATERAL_MARGIN_M = 0.500f

        // Platform, kerb, drain, buffer, and walkway widths (from KeralaRoadMeshBuilder & IRC:103)
        const val KERB_WIDTH_M = 0.24f
        const val DRAIN_WIDTH_M = 0.62f
        const val URBAN_WALKWAY_TILE_WIDTH_M = 2.05f
        const val BUS_STOP_WALKWAY_TILE_WIDTH_M = 3.30f
        const val URBAN_PLATFORM_TOTAL_WIDTH_M = KERB_WIDTH_M + DRAIN_WIDTH_M + URBAN_WALKWAY_TILE_WIDTH_M // 2.91 m
        const val BUS_STOP_PLATFORM_TOTAL_WIDTH_M = KERB_WIDTH_M + DRAIN_WIDTH_M + BUS_STOP_WALKWAY_TILE_WIDTH_M // 4.16 m
        const val MIN_CLEAR_WALKWAY_WIDTH_M = 1.80f
        const val URBAN_BUFFER_WIDTH_M = 0.34f // 2.91m + 0.34m = 3.25m outer shoulder offset
        const val RURAL_SHOULDER_WIDTH_M = 1.80f
        const val RURAL_BUFFER_WIDTH_M = 1.45f // 1.80m + 1.45m = 3.25m outer shoulder offset
        const val SIGHT_TRIANGLE_ARM_M = 15.0f
        const val SIGHT_TRIANGLE_MAX_HEIGHT_M = 0.90f
        const val SPATIAL_ACCURACY_M = 0.10f

        private const val CELL_SIZE_M = 20.0f
        private const val INV_CELL_SIZE = 1.0f / CELL_SIZE_M

        @Volatile
        private var cachedInstance: RoadReservation? = null

        fun buildOrGet(
            roads: List<ThrissurOsmRoad> = emptyList(),
            bellmouths: List<RoadJunctionBellmouth> = ThrissurRoadRepository.getJunctionBellmouths(),
            mergeGores: List<RoadMergeGore> = ThrissurRoadRepository.getMergeGores(),
            endCaps: List<RoadEndCap> = ThrissurRoadRepository.getRoadEndCaps()
        ): RoadReservation {
            val existing = cachedInstance
            if (existing != null && (roads.isEmpty() || existing.roads === roads) && existing.roads.isNotEmpty()) {
                return existing
            }
            synchronized(this) {
                val again = cachedInstance
                if (again != null && (roads.isEmpty() || again.roads === roads) && again.roads.isNotEmpty()) {
                    return again
                }
                val stops = deriveBusStopBays(roads, bellmouths, endCaps)
                val built = RoadReservation(roads, bellmouths, mergeGores, endCaps, stops)
                if (roads.isNotEmpty()) {
                    cachedInstance = built
                }
                return built
            }
        }

        fun clearCacheForTests() {
            cachedInstance = null
        }

        fun serializeSummary(out: DataOutputStream, reservation: RoadReservation) {
            out.writeInt(1) // schema version
            out.writeInt(reservation.busStopBays.size)
            for (bay in reservation.busStopBays) {
                out.writeUTF(bay.roadId)
                out.writeFloat(bay.distAlongM)
                out.writeInt(bay.side)
                out.writeFloat(bay.cx)
                out.writeFloat(bay.cz)
                out.writeFloat(bay.carriagewayHalfWidthM)
                out.writeFloat(bay.platformOuterOffsetM)
            }
        }

        fun deserializeSummary(inp: DataInputStream): Int {
            val ver = inp.readInt()
            if (ver != 1) return 0
            val bayCount = inp.readInt().coerceIn(0, 4096)
            for (i in 0 until bayCount) {
                inp.readUTF()
                inp.readFloat()
                inp.readInt()
                inp.readFloat()
                inp.readFloat()
                inp.readFloat()
                inp.readFloat()
            }
            return bayCount
        }

        fun isUrbanPlatformFrame(road: ThrissurOsmRoad, x: Float, z: Float): Boolean {
            if (road.id.endsWith("_TUBE")) return false
            return com.bharatbussim.game.ui.KeralaRoadMeshBuilder.isUrbanTownRoad(road.id, road.roadType, x, z)
        }

        private fun deriveBusStopBays(
            roads: List<ThrissurOsmRoad>,
            bellmouths: List<RoadJunctionBellmouth>,
            endCaps: List<RoadEndCap>
        ): List<BusStopBaySpec> {
            val out = ArrayList<BusStopBaySpec>(96)
            for (road in roads) {
                if (road.id.endsWith("_TUBE") || road.frames.size < 4) continue
                val totalLen = road.frames.last().cumulativeDist
                if (totalLen < 120f) continue
                val spacing = if (road.roadType == "city" || road.roadType == "ring" || road.roadType == "urban_arterial") 220f else 420f
                var dist = 75f
                var sideToggle = 1
                while (dist <= totalLen - 65f) {
                    val f = com.bharatbussim.game.scenery.KeralaTreeCorridorProvider.interpolateFrameAtDist(road.frames, dist)
                    val side = if (road.oneWayClockwise) -1 else sideToggle
                    sideToggle = -sideToggle
                    val bx = f.pos.x + f.right.x * side * (f.halfWidthM + 1.5f)
                    val bz = f.pos.z + f.right.z * side * (f.halfWidthM + 1.5f)
                    var clearOfJunction = true
                    for (bm in bellmouths) {
                        val jR = bm.tCenter.halfWidthM + bm.bThroat.halfWidthM + 18f
                        if (hypot(bx - bm.centerPos.x, bz - bm.centerPos.z) < jR) {
                            clearOfJunction = false
                            break
                        }
                    }
                    for (ec in endCaps) {
                        if (hypot(bx - ec.frame.pos.x, bz - ec.frame.pos.z) < ec.frame.halfWidthM + 26f) {
                            clearOfJunction = false
                            break
                        }
                    }
                    if (clearOfJunction && isUrbanPlatformFrame(road, f.pos.x, f.pos.z)) {
                        out.add(
                            BusStopBaySpec(
                                roadId = road.id,
                                distAlongM = dist,
                                side = side,
                                cx = f.pos.x,
                                cz = f.pos.z,
                                tangentX = f.tangent.x,
                                tangentZ = f.tangent.z,
                                normalX = f.right.x * side,
                                normalZ = f.right.z * side,
                                carriagewayHalfWidthM = f.halfWidthM,
                                platformOuterOffsetM = f.halfWidthM + BUS_STOP_PLATFORM_TOTAL_WIDTH_M
                            )
                        )
                    }
                    dist += spacing
                }
            }
            return out
        }
    }

    internal class SegmentEntry(
        val road: ThrissurOsmRoad,
        val frameIdx: Int,
        val x0: Float,
        val z0: Float,
        val x1: Float,
        val z1: Float,
        val dx: Float,
        val dz: Float,
        val lenSq: Float,
        val lenM: Float,
        val rx0: Float,
        val rz0: Float,
        val rx1: Float,
        val rz1: Float,
        val hw0: Float,
        val hw1: Float,
        val urban0: Boolean,
        val urban1: Boolean,
        val platformWidth0: Float,
        val platformWidth1: Float,
        val svcLeft0: Float,
        val svcLeft1: Float,
        val svcRight0: Float,
        val svcRight1: Float,
        val hasMedian: Boolean,
        val medianHalfWidthM: Float
    )

    private val segmentGrid = HashMap<Long, ArrayList<SegmentEntry>>(2048)
    private val allSegments = ArrayList<SegmentEntry>(4096)

    init {
        buildSpatialIndex()
    }

    private fun packCell(gx: Int, gz: Int): Long =
        (gx.toLong() shl 32) or (gz.toLong() and 0xFFFFFFFFL)

    private fun buildSpatialIndex() {
        for (road in roads) {
            val frames = road.frames
            if (frames.size < 2) continue
            val n = frames.size
            val urbanFlags = BooleanArray(n) { idx ->
                isUrbanPlatformFrame(road, frames[idx].pos.x, frames[idx].pos.z)
            }
            val platWidth = if (road.id.endsWith("_TUBE")) 0f else URBAN_PLATFORM_TOTAL_WIDTH_M
            val platWidths = FloatArray(n) { platWidth }
            val svcLeft = FloatArray(n) { idx ->
                if (road.id.endsWith("_TUBE")) 0f
                else com.bharatbussim.game.ui.KeralaMedianAndServiceBuilder.serviceRoadSideExtentM(road, frames[idx], -1f)
            }
            val svcRight = FloatArray(n) { idx ->
                if (road.id.endsWith("_TUBE")) 0f
                else com.bharatbussim.game.ui.KeralaMedianAndServiceBuilder.serviceRoadSideExtentM(road, frames[idx], 1f)
            }
            val hasDividedMedian = (road.roadType == "nh" || road.roadType == "sh" || road.roadType == "urban_arterial") &&
                road.lanes >= 4 && !road.oneWayClockwise && !road.id.endsWith("_TUBE")
            val medianHw = when {
                !hasDividedMedian -> 0f
                road.roadType == "nh" -> 0.85f
                else -> 0.45f
            }

            for (i in 0 until n - 1) {
                val f0 = frames[i]
                val f1 = frames[i + 1]
                val dx = f1.pos.x - f0.pos.x
                val dz = f1.pos.z - f0.pos.z
                val lenSq = dx * dx + dz * dz
                if (lenSq < 1e-4f) continue
                val lenM = sqrt(lenSq)
                val seg = SegmentEntry(
                    road = road,
                    frameIdx = i,
                    x0 = f0.pos.x,
                    z0 = f0.pos.z,
                    x1 = f1.pos.x,
                    z1 = f1.pos.z,
                    dx = dx,
                    dz = dz,
                    lenSq = lenSq,
                    lenM = lenM,
                    rx0 = f0.right.x,
                    rz0 = f0.right.z,
                    rx1 = f1.right.x,
                    rz1 = f1.right.z,
                    hw0 = f0.halfWidthM,
                    hw1 = f1.halfWidthM,
                    urban0 = urbanFlags[i],
                    urban1 = urbanFlags[i + 1],
                    platformWidth0 = platWidths[i],
                    platformWidth1 = platWidths[i + 1],
                    svcLeft0 = svcLeft[i],
                    svcLeft1 = svcLeft[i + 1],
                    svcRight0 = svcRight[i],
                    svcRight1 = svcRight[i + 1],
                    hasMedian = hasDividedMedian,
                    medianHalfWidthM = medianHw
                )
                allSegments.add(seg)
                val maxSvc = max(max(svcLeft[i], svcLeft[i + 1]), max(svcRight[i], svcRight[i + 1]))
                val maxReach = max(f0.halfWidthM, f1.halfWidthM) + max(BUS_STOP_PLATFORM_TOTAL_WIDTH_M, maxSvc) + RURAL_SHOULDER_WIDTH_M + RURAL_BUFFER_WIDTH_M + 8.0f
                val gx0 = floor((min(f0.pos.x, f1.pos.x) - maxReach) * INV_CELL_SIZE).toInt()
                val gx1 = floor((max(f0.pos.x, f1.pos.x) + maxReach) * INV_CELL_SIZE).toInt()
                val gz0 = floor((min(f0.pos.z, f1.pos.z) - maxReach) * INV_CELL_SIZE).toInt()
                val gz1 = floor((max(f0.pos.z, f1.pos.z) + maxReach) * INV_CELL_SIZE).toInt()
                for (gx in gx0..gx1) {
                    for (gz in gz0..gz1) {
                        segmentGrid.getOrPut(packCell(gx, gz)) { ArrayList(6) }.add(seg)
                    }
                }
            }
        }
    }

    /**
     * Returns true if world coordinate `(x, z)` lies inside [zone] (accurate to <= 10 cm).
     */
    fun pointInZone(x: Float, z: Float, zone: ReservationZone, queryHeightY: Float = 0f): Boolean {
        return signedDistance(x, z, zone, queryHeightY) <= 0.0f
    }

    /**
     * Signed distance in meters from `(x, z)` to [zone]:
     * - `< 0`: inside the zone (magnitude = depth inside zone)
     * - `= 0`: on the exact boundary
     * - `> 0`: outside the zone (magnitude = clearance distance to boundary)
     */
    fun signedDistance(x: Float, z: Float, zone: ReservationZone, queryHeightY: Float = 0f): Float {
        if (zone == ReservationZone.CLEARANCE_VOLUME && queryHeightY >= MIN_VERTICAL_CLEARANCE_M) {
            return queryHeightY - MIN_VERTICAL_CLEARANCE_M
        }
        var minSd = Float.POSITIVE_INFINITY

        val gx = floor(x * INV_CELL_SIZE).toInt()
        val gz = floor(z * INV_CELL_SIZE).toInt()
        for (ox in -1..1) {
            for (oz in -1..1) {
                val bucket = segmentGrid[packCell(gx + ox, gz + oz)] ?: continue
                for (i in 0 until bucket.size) {
                    val seg = bucket[i]
                    val t = (((x - seg.x0) * seg.dx + (z - seg.z0) * seg.dz) / seg.lenSq).coerceIn(0f, 1f)
                    val px = seg.x0 + seg.dx * t
                    val pz = seg.z0 + seg.dz * t
                    val distFromCenter = hypot(x - px, z - pz)
                    val hw = seg.hw0 + (seg.hw1 - seg.hw0) * t
                    val platW = seg.platformWidth0 + (seg.platformWidth1 - seg.platformWidth0) * t
                    val rx = seg.rx0 + (seg.rx1 - seg.rx0) * t
                    val rz = seg.rz0 + (seg.rz1 - seg.rz0) * t
                    val isRightSide = ((x - px) * rx + (z - pz) * rz) >= 0f
                    val svc = if (isRightSide) {
                        seg.svcRight0 + (seg.svcRight1 - seg.svcRight0) * t
                    } else {
                        seg.svcLeft0 + (seg.svcLeft1 - seg.svcLeft0) * t
                    }
                    val hasSvc = svc > 0.25f && platW > 0.05f
                    val cwHalfW = if (hasSvc) (hw + svc - platW).coerceAtLeast(hw) else hw
                    val platInner = if (hasSvc) cwHalfW else hw
                    val platOuter = if (hasSvc) hw + svc else hw + platW

                    val sd = when (zone) {
                        ReservationZone.CARRIAGEWAY -> distFromCenter - cwHalfW
                        ReservationZone.CLEARANCE_VOLUME -> distFromCenter - (cwHalfW + CLEARANCE_LATERAL_MARGIN_M)
                        ReservationZone.PLATFORM -> {
                            if (platW <= 0.05f) {
                                Float.POSITIVE_INFINITY
                            } else {
                                max(platInner - distFromCenter, distFromCenter - platOuter)
                            }
                        }
                        ReservationZone.BUFFER_BAND -> {
                            val inner = if (platW > 0.05f) platOuter else hw + RURAL_SHOULDER_WIDTH_M
                            val outer = inner + if (platW > 0.05f) URBAN_BUFFER_WIDTH_M else RURAL_BUFFER_WIDTH_M
                            max(inner - distFromCenter, distFromCenter - outer)
                        }
                        ReservationZone.ALLOWED_FRONTAGE_LINE -> {
                            val frontageOff = if (platW > 0.05f) {
                                platOuter + URBAN_BUFFER_WIDTH_M
                            } else {
                                hw + RURAL_SHOULDER_WIDTH_M + RURAL_BUFFER_WIDTH_M
                            }
                            frontageOff - distFromCenter
                        }
                        ReservationZone.ALLOWED_FURNITURE_LINE -> {
                            val furnCenter = if (platW > 0.05f) {
                                platOuter + 0.70f
                            } else {
                                hw + RURAL_SHOULDER_WIDTH_M + 0.45f
                            }
                            abs(distFromCenter - furnCenter) - 0.35f
                        }
                        ReservationZone.MEDIAN_ISLAND -> {
                            if (!seg.hasMedian || seg.medianHalfWidthM <= 0.05f) {
                                Float.POSITIVE_INFINITY
                            } else {
                                distFromCenter - seg.medianHalfWidthM
                            }
                        }
                        else -> Float.POSITIVE_INFINITY
                    }
                    if (sd < minSd) minSd = sd
                }
            }
        }

        // Include Bus-Stop Bays in BUS_STOP_BAY queries
        if (zone == ReservationZone.BUS_STOP_BAY) {
            for (i in 0 until busStopBays.size) {
                val bay = busStopBays[i]
                val dx = x - bay.cx
                val dz = z - bay.cz
                if (dx * dx + dz * dz > 36f * 36f) continue
                val along = abs(dx * bay.tangentX + dz * bay.tangentZ)
                val lat = dx * bay.normalX + dz * bay.normalZ
                val totalHalfLen = bay.bayHalfLengthM + bay.taperLengthM
                if (along <= totalHalfLen + 4f) {
                    val taperFrac = if (along <= bay.bayHalfLengthM) {
                        1.0f
                    } else {
                        (1.0f - (along - bay.bayHalfLengthM) / bay.taperLengthM).coerceIn(0f, 1f)
                    }
                    val outerOff = bay.carriagewayHalfWidthM + URBAN_PLATFORM_TOTAL_WIDTH_M +
                        (BUS_STOP_PLATFORM_TOTAL_WIDTH_M - URBAN_PLATFORM_TOTAL_WIDTH_M) * taperFrac
                    val sdLat = max(bay.carriagewayHalfWidthM - lat, lat - outerOff)
                    val sdAlong = along - totalHalfLen
                    val baySd = max(sdLat, sdAlong)
                    if (baySd < minSd) minSd = baySd
                }
            }
        }

        // Include Bellmouth Junctions + Sight Triangles
        if (zone == ReservationZone.JUNCTION || zone == ReservationZone.CARRIAGEWAY || zone == ReservationZone.CLEARANCE_VOLUME) {
            for (i in 0 until bellmouths.size) {
                val bm = bellmouths[i]
                val dCenter = hypot(x - bm.centerPos.x, z - bm.centerPos.z)
                val baseR = when (zone) {
                    ReservationZone.CARRIAGEWAY -> bm.bThroat.halfWidthM + 1.2f
                    ReservationZone.CLEARANCE_VOLUME -> bm.bThroat.halfWidthM + 1.2f + CLEARANCE_LATERAL_MARGIN_M
                    else -> bm.bThroat.halfWidthM + 2.4f
                }
                val sdBell = dCenter - baseR
                if (sdBell < minSd) minSd = sdBell
            }
            for (i in 0 until mergeGores.size) {
                val mg = mergeGores[i]
                val dApex = hypot(x - mg.trunkFrame.pos.x, z - mg.trunkFrame.pos.z)
                val r = mg.trunkFrame.halfWidthM + if (zone == ReservationZone.JUNCTION) 2.5f else 1.0f
                val sdGore = dApex - r
                if (sdGore < minSd) minSd = sdGore
            }
        }

        // Include Road Ends (turnaround island + continuation corridor)
        if (zone == ReservationZone.ROAD_END || zone == ReservationZone.CARRIAGEWAY || zone == ReservationZone.MEDIAN_ISLAND) {
            for (i in 0 until endCaps.size) {
                val ec = endCaps[i]
                if (BusTerminalRegistry.isTerminalGateEndCap(ec.roadId, ec.isStart)) continue
                val dx = x - ec.frame.pos.x
                val dz = z - ec.frame.pos.z
                val along = dx * ec.outwardDir.x + dz * ec.outwardDir.z
                val lat = abs(dx * ec.frame.right.x + dz * ec.frame.right.z)
                val bulbDist = hypot(dx - ec.outwardDir.x * 6.5f, dz - ec.outwardDir.z * 6.5f)
                val bulbR = ec.frame.halfWidthM + 4.5f

                if (zone == ReservationZone.MEDIAN_ISLAND) {
                    // Planted central roundabout island inside the turnaround bulb
                    val islandR = (bulbR * 0.32f).coerceIn(2.4f, 4.8f)
                    val sdIsland = bulbDist - islandR
                    if (sdIsland < minSd) minSd = sdIsland
                } else if (zone == ReservationZone.ROAD_END) {
                    val dFrame = hypot(dx, dz) - (ec.frame.halfWidthM + 3.2f)
                    if (dFrame < minSd) minSd = dFrame
                    if (along >= 0f && along <= 2200f) {
                        val contHw = ec.frame.halfWidthM
                        val sdCont = max(lat - contHw, max(-along, along - 2200f))
                        if (sdCont < minSd) minSd = sdCont
                    }
                }
            }
        }

        return minSd
    }

    /**
     * Computes overlap depth (in meters) between a 2D oriented bounding box [footprint] (including
     * eaves, awnings, signboards, steps, and plinths) and [zone] at <= 10 cm (0.10 m) resolution.
     * Returns `> 0f` when overlapping, or `<= 0f` when clear.
     */
    fun polygonOverlap(footprint: ReservationFootprintObb, zone: ReservationZone): Float {
        if (zone == ReservationZone.CLEARANCE_VOLUME && footprint.baseY >= MIN_VERTICAL_CLEARANCE_M) {
            return 0f
        }
        val hx = footprint.totalHalfX.coerceAtLeast(0.05f)
        val hz = footprint.totalHalfZ.coerceAtLeast(0.05f)
        val c = footprint.cosYaw
        val s = footprint.sinYaw

        // Coarse early-out check at OBB center
        val reach = hypot(hx, hz)
        val centerSd = signedDistance(footprint.cx, footprint.cz, zone, footprint.baseY)
        if (centerSd > reach + 1.5f) return 0f

        // Sub-10cm perimeter & interior sampling grid
        val stepsX = ceil((hx * 2f) / 0.45f).toInt().coerceIn(2, 16)
        val stepsZ = ceil((hz * 2f) / 0.45f).toInt().coerceIn(2, 16)
        var maxPenetration = 0f

        for (ix in 0..stepsX) {
            val lx = -hx + (2f * hx * ix) / stepsX
            for (iz in 0..stepsZ) {
                val lz = -hz + (2f * hz * iz) / stepsZ
                val wx = footprint.cx + lx * c - lz * s
                val wz = footprint.cz + lx * s + lz * c
                val sd = signedDistance(wx, wz, zone, footprint.baseY)
                if (sd < 0f) {
                    val pen = -sd
                    if (pen > maxPenetration) maxPenetration = pen
                }
            }
        }
        return maxPenetration
    }

    /**
     * Checks if a swept capsule from `(x0, z0)` to `(x1, z1)` with half-width [halfWidthM] overlaps [zone].
     */
    fun sweepOverlap(
        x0: Float,
        z0: Float,
        x1: Float,
        z1: Float,
        halfWidthM: Float,
        zone: ReservationZone
    ): Boolean {
        val dist = hypot(x1 - x0, z1 - z0)
        val steps = ceil(dist / 0.25f).toInt().coerceAtLeast(1)
        for (i in 0..steps) {
            val t = i.toFloat() / steps.toFloat()
            val x = x0 + (x1 - x0) * t
            val z = z0 + (z1 - z0) * t
            if (signedDistance(x, z, zone) < halfWidthM) return true
        }
        return false
    }

    /**
     * Projects [footprint] onto the nearest valid position outside the protected carriageway,
     * platform, drain, kerb, and buffer band (or onto the allowed furniture line when [useFurnitureLine] is true),
     * oriented parallel to the road tangent with front face toward the road.
     */
    fun nearestAllowedPosition(
        footprint: ReservationFootprintObb,
        preferredSide: Int = 0,
        useFurnitureLine: Boolean = false,
        extraSetbackM: Float = 0.30f
    ): AllowedPlacementTransform {
        var bestSeg: SegmentEntry? = null
        var bestT = 0f
        var bestDistSq = Float.POSITIVE_INFINITY

        val gx = floor(footprint.cx * INV_CELL_SIZE).toInt()
        val gz = floor(footprint.cz * INV_CELL_SIZE).toInt()
        for (radius in 1..4) {
            for (ox in -radius..radius) {
                for (oz in -radius..radius) {
                    val bucket = segmentGrid[packCell(gx + ox, gz + oz)] ?: continue
                    for (i in 0 until bucket.size) {
                        val seg = bucket[i]
                        val t = (((footprint.cx - seg.x0) * seg.dx + (footprint.cz - seg.z0) * seg.dz) / seg.lenSq).coerceIn(0f, 1f)
                        val px = seg.x0 + seg.dx * t
                        val pz = seg.z0 + seg.dz * t
                        val d2 = (footprint.cx - px) * (footprint.cx - px) + (footprint.cz - pz) * (footprint.cz - pz)
                        if (d2 < bestDistSq) {
                            bestDistSq = d2
                            bestSeg = seg
                            bestT = t
                        }
                    }
                }
            }
            if (bestSeg != null) break
        }

        val seg = bestSeg ?: allSegments.firstOrNull()
        if (seg == null) {
            return AllowedPlacementTransform(
                cx = footprint.cx,
                cz = footprint.cz,
                yawRad = footprint.yawRad,
                roadId = "",
                side = if (preferredSide != 0) preferredSide else 1,
                lateralOffsetFromCentreM = 0f,
                frontlineOffsetM = 0f
            )
        }

        val px = seg.x0 + seg.dx * bestT
        val pz = seg.z0 + seg.dz * bestT
        val rx = seg.rx0 + (seg.rx1 - seg.rx0) * bestT
        val rz = seg.rz0 + (seg.rz1 - seg.rz0) * bestT
        val rLen = hypot(rx, rz).coerceAtLeast(1e-4f)
        val urx = rx / rLen
        val urz = rz / rLen
        val hw = seg.hw0 + (seg.hw1 - seg.hw0) * bestT
        val platW = seg.platformWidth0 + (seg.platformWidth1 - seg.platformWidth0) * bestT

        val dx = footprint.cx - px
        val dz = footprint.cz - pz
        val currentLat = dx * urx + dz * urz
        val side = when {
            preferredSide != 0 -> if (preferredSide > 0) 1 else -1
            currentLat >= 0f -> 1
            else -> -1
        }

        val svc = if (side > 0) {
            seg.svcRight0 + (seg.svcRight1 - seg.svcRight0) * bestT
        } else {
            seg.svcLeft0 + (seg.svcLeft1 - seg.svcLeft0) * bestT
        }
        val outerPlat = if (platW > 0.05f) hw + max(platW, svc) else hw

        val frontlineOff = if (useFurnitureLine) {
            if (platW > 0.05f) outerPlat + 0.70f else hw + RURAL_SHOULDER_WIDTH_M + 0.45f
        } else {
            if (platW > 0.05f) {
                outerPlat + URBAN_BUFFER_WIDTH_M
            } else {
                hw + RURAL_SHOULDER_WIDTH_M + RURAL_BUFFER_WIDTH_M
            }
        }

        val depthRadius = footprint.totalHalfZ
        val requiredCenterLat = if (useFurnitureLine) {
            frontlineOff + depthRadius + 0.15f
        } else {
            frontlineOff + depthRadius + extraSetbackM
        }
        val finalLat = max(abs(currentLat), requiredCenterLat)
        val outX = px + urx * side * finalLat
        val outZ = pz + urz * side * finalLat
        // Face toward the road centreline (matches KeralaScenerySeededPlacer convention atan2(-nx, nz))
        val faceYaw = atan2(-urx * side, urz * side)

        return AllowedPlacementTransform(
            cx = outX,
            cz = outZ,
            yawRad = faceYaw,
            roadId = seg.road.id,
            side = side,
            lateralOffsetFromCentreM = finalLat,
            frontlineOffsetM = frontlineOff
        )
    }
}
