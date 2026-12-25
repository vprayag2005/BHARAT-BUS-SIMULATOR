package com.bharatbussim.game.scenery

import com.bharatbussim.game.model.BusTerminalRegistry
import com.bharatbussim.game.model.ThrissurOsmRoad
import com.bharatbussim.game.ui.ThrissurFuelStationSystem
import com.bharatbussim.game.ui.Zone3Nh544SouthRenderer
import com.bharatbussim.game.ui.Zone4KoleRailHeritageRenderer
import com.bharatbussim.game.ui.Zone5Nh66CoastalRenderer
import kotlin.math.abs
import kotlin.math.floor
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min

/**
 * Explicit land-use classification assigned to every road edge BEFORE any building, tree,
 * prop, or ground clutter is placed. Eliminates messy random mixing of trees and buildings.
 */
internal enum class LandUseSegmentType {
    /** Wall-to-wall 0..2m setback town commercial core. NO random roadside trees; only planned footpath tree pits or a single feature banyan/peepal at a junction/temple. */
    TOWN_CORE,
    /** 50..100m+ explicit transition between TOWN_CORE and rural/village stretches. Buildings face road with spaced setbacks; deep background trees only behind Row 2. */
    TOWN_EDGE,
    /** Small rural village cluster / homestead shops along rural highways. */
    VILLAGE,
    /** Long uninterrupted 1..3 km Kerala rural tree corridor. Trees & forest understory ONLY — NO buildings within 60 m of road. */
    RURAL_TREE_BELT,
    /** Special infrastructure: toll plazas, railway stations/yards, tunnel portals, major bridge approaches, fuel stations. */
    SPECIAL,
    /** Reserved bus terminal plots (7 Thrissur district terminals). Generic town/tree/prop generators strictly skip these plots. */
    SPECIAL_TERMINAL
}

internal data class LandUseSegment(
    val roadId: String,
    val side: Int, // -1 (left) or +1 (right)
    val startDistM: Float,
    val endDistM: Float,
    val type: LandUseSegmentType,
    val townId: KeralaTownId?,
    val transitionBandM: Float = 75f
) {
    val lengthM: Float get() = endDistM - startDistM
}

internal data class LandUseQueryResult(
    val type: LandUseSegmentType,
    val townId: KeralaTownId?,
    val profile: KeralaTownProfile?,
    val distToRoadM: Float,
    val isInTransitionBand: Boolean
)

/**
 * Single authoritative Per-Road-Edge Land-Use Map built BEFORE any scenery placement runs.
 * Shared identically by:
 * - [KeralaScenerySeededPlacer] (town buildings, row 2, corner buildings, street furniture)
 * - [KeralaTreeCorridorProvider] (multi-row rural tree belts & understory)
 * - [KeralaGroundClutterProvider] (roadside grass/ferns/litter)
 * - [KeralaWorldSceneryProvider] (final exclusion & merging)
 */
internal class KeralaRoadLandUseMap private constructor(
    val segmentsByRoadSide: Map<Pair<String, Int>, List<LandUseSegment>>,
    private val spatialGrid: HashMap<Long, ArrayList<SpatialRoadSample>>,
    private val fuelSites: List<Pair<Float, Float>>
) {
    private data class SpatialRoadSample(
        val x: Float,
        val z: Float,
        val halfWidthM: Float,
        val typeLeft: LandUseSegmentType,
        val typeRight: LandUseSegmentType,
        val townId: KeralaTownId?,
        val rx: Float,
        val rz: Float
    )

    fun queryRoadEdge(roadId: String, distM: Float, side: Int): LandUseSegment? {
        val list = segmentsByRoadSide[roadId to side] ?: return null
        if (list.isEmpty()) return null
        var lo = 0
        var hi = list.size - 1
        while (lo <= hi) {
            val mid = (lo + hi) ushr 1
            val seg = list[mid]
            when {
                distM < seg.startDistM -> hi = mid - 1
                distM > seg.endDistM -> lo = mid + 1
                else -> return seg
            }
        }
        return list.lastOrNull { distM >= it.startDistM } ?: list.first()
    }

    fun queryWorldPoint(x: Float, z: Float): LandUseQueryResult {
        // Check reserved bus terminal plots first -> SPECIAL_TERMINAL
        if (BusTerminalRegistry.isInsideAnyTerminalPlot(x, z, marginM = 0f)) {
            val townMatch = KeralaTownProfiles.matchTown(x, z)
            return LandUseQueryResult(
                type = LandUseSegmentType.SPECIAL_TERMINAL,
                townId = townMatch?.profile?.id,
                profile = townMatch?.profile,
                distToRoadM = 0f,
                isInTransitionBand = false
            )
        }
        // Check special infrastructure first (toll plazas, tunnel portals, stations, fuel stations)
        if (isSpecialInfrastructurePoint(x, z, fuelSites)) {
            val townMatch = KeralaTownProfiles.matchTown(x, z)
            return LandUseQueryResult(
                type = LandUseSegmentType.SPECIAL,
                townId = townMatch?.profile?.id,
                profile = townMatch?.profile,
                distToRoadM = 0f,
                isInTransitionBand = false
            )
        }

        val gx = floor(x * INV_CELL_M).toInt()
        val gz = floor(z * INV_CELL_M).toInt()
        var bestDistSq = Float.MAX_VALUE
        var bestSample: SpatialRoadSample? = null
        var bestSideSign = 1f

        for (dx in -2..2) {
            for (dz in -2..2) {
                val cell = spatialGrid[packCell(gx + dx, gz + dz)] ?: continue
                for (i in 0 until cell.size) {
                    val s = cell[i]
                    val vx = x - s.x
                    val vz = z - s.z
                    val dSq = vx * vx + vz * vz
                    if (dSq < bestDistSq) {
                        bestDistSq = dSq
                        bestSample = s
                        bestSideSign = if (vx * s.rx + vz * s.rz >= 0f) 1f else -1f
                    }
                }
            }
        }

        if (bestSample != null) {
            val type = if (bestSideSign >= 0f) bestSample.typeRight else bestSample.typeLeft
            val distToEdge = max(0f, hypot(x - bestSample.x, z - bestSample.z) - bestSample.halfWidthM)
            val profile = bestSample.townId?.let { KeralaTownProfiles.profileById(it) }
            return LandUseQueryResult(
                type = type,
                townId = bestSample.townId,
                profile = profile,
                distToRoadM = distToEdge,
                isInTransitionBand = type == LandUseSegmentType.TOWN_EDGE
            )
        }

        // Far away from any road -> fallback to town anchor check or rural tree belt
        val tm = KeralaTownProfiles.matchTown(x, z)
        return when (tm?.zone) {
            RoadsideZoneKind.TOWN_CORE -> LandUseQueryResult(LandUseSegmentType.TOWN_CORE, tm.profile.id, tm.profile, 80f, false)
            RoadsideZoneKind.TOWN_TRANSITION -> LandUseQueryResult(LandUseSegmentType.TOWN_EDGE, tm.profile.id, tm.profile, 80f, true)
            else -> LandUseQueryResult(LandUseSegmentType.RURAL_TREE_BELT, null, null, 80f, false)
        }
    }

    fun isDevelopedStreetAt(x: Float, z: Float): Boolean {
        val match = KeralaTownProfiles.matchTown(x, z) ?: return false
        if (match.zone != RoadsideZoneKind.TOWN_CORE || KeralaTownStreet.forTown(match.profile.id) == null) return false
        val landUse = queryWorldPoint(x, z)
        return landUse.distToRoadM <= 65f &&
            (landUse.type == LandUseSegmentType.TOWN_CORE ||
                landUse.type == LandUseSegmentType.SPECIAL ||
                landUse.type == LandUseSegmentType.SPECIAL_TERMINAL)
    }

    /** Fast check used by TreeCorridorProvider & GroundClutterProvider. */
    fun isTownCoreAt(x: Float, z: Float): Boolean =
        queryWorldPoint(x, z).type == LandUseSegmentType.TOWN_CORE

    fun isRuralTreeBeltAt(x: Float, z: Float): Boolean =
        queryWorldPoint(x, z).type == LandUseSegmentType.RURAL_TREE_BELT

    companion object {
        private const val CELL_M = 48.0f
        private const val INV_CELL_M = 1.0f / CELL_M
        private const val SAMPLE_STEP_M = 16.0f
        private const val MIN_SEGMENT_M = 280.0f

        @Volatile
        private var cachedMap: KeralaRoadLandUseMap? = null
        @Volatile
        private var cachedHash: Int = 0

        fun buildOrGet(roads: List<ThrissurOsmRoad>): KeralaRoadLandUseMap {
            val h = System.identityHashCode(roads) xor (roads.size * 31)
            cachedMap?.let { if (cachedHash == h) return it }
            synchronized(this) {
                cachedMap?.let { if (cachedHash == h) return it }
                val built = build(roads)
                cachedMap = built
                cachedHash = h
                return built
            }
        }

        private fun isSpecialInfrastructurePoint(
            x: Float,
            z: Float,
            fuelSites: List<Pair<Float, Float>>
        ): Boolean {
            // 1. All 6 Fuel Stations (keep only the fuel station's own side apron clear; opposite side stays populated!)
            for (i in 0 until fuelSites.size) {
                val fs = fuelSites[i]
                if (hypot(x - fs.first, z - fs.second) < 24f) return true
            }
            // 2. Kuthiran Twin Tunnels & portals (X = 2145..3128, Z = 1095..1185)
            if (x in 2145f..3128f && z in 1095f..1185f) return true
            // 3. Paliyekkara Toll Plaza & flare (Z = -1935..-1680)
            if (z in -1935f..-1680f && abs(x - Zone3Nh544SouthRenderer.TOLL_CENTER_X) < 52f) return true
            // 4. Nattika Toll Plaza & flare (Z = -1995..-1705)
            if (z in -1995f..-1705f && abs(x - Zone5Nh66CoastalRenderer.NATTIKA_CENTER_X) < 48f) return true
            // 5. Shoranur Railway Station yard & tracks
            if (x in -38f..74f && z in 3140f..3420f) return true
            // 6. Major elevated bridges & ROB approaches
            if (KeralaGroundHeightSampler.isOverBridgeEmbankmentOrWater(x, z, 5f)) return true
            return false
        }

        private fun rawClassifySample(
            road: ThrissurOsmRoad,
            x: Float,
            z: Float,
            y: Float,
            fuelSites: List<Pair<Float, Float>>
        ): Pair<LandUseSegmentType, KeralaTownId?> {
            // Reserved bus terminal plots -> SPECIAL_TERMINAL
            if (BusTerminalRegistry.isInsideAnyTerminalPlot(x, z, marginM = 0f)) {
                val tm = KeralaTownProfiles.matchTown(x, z)
                return LandUseSegmentType.SPECIAL_TERMINAL to tm?.profile?.id
            }
            // Elevated bridge deck or special infrastructure -> SPECIAL
            if (y > 0.45f || isSpecialInfrastructurePoint(x, z, fuelSites)) {
                val tm = KeralaTownProfiles.matchTown(x, z)
                return LandUseSegmentType.SPECIAL to tm?.profile?.id
            }

            // Kuthiran ghat forest belt (East of Mannuthy edge X > 1640) -> RURAL_TREE_BELT
            // (Preserving Kuthiran hills forest feel with zero unplanned town sprawl inside forest)
            if (road.id == "ROAD_NH544_MANNUTHY_TO_KUTHIRAN" && x > 1620f) {
                return LandUseSegmentType.RURAL_TREE_BELT to null
            }
            if (road.id == "ROAD_MANNUTHY_TO_PEECHI_DAM" && x > 1620f) {
                return LandUseSegmentType.RURAL_TREE_BELT to null
            }
            if (road.id == "ROAD_NH544_KUTHIRAN_EAST_PALAKKAD") {
                return LandUseSegmentType.RURAL_TREE_BELT to null
            }

            // Thrissur & station arterial roads are ALWAYS TOWN_CORE
            if (road.id == "ROAD_SWARAJ_ROUND" ||
                road.id == "ROAD_SAKTHAN_TO_SWARAJ" ||
                road.id == "ROAD_SAKTHAN_STAND_ENTRY" ||
                road.id == "ROAD_SWARAJ_TO_VADAKKE" ||
                road.id == "ROAD_VADAKKE_STAND_EXIT" ||
                road.id == "ROAD_RAILWAY_STATION_ACCESS" ||
                road.id == "ROAD_RAILWAY_STATION_EXIT" ||
                road.id == "ROAD_PUTHANPALLI_LINK" ||
                road.id == "ROAD_SWARAJ_TO_WEST_FORT" ||
                road.id == "ROAD_STATION_ROAD"
            ) {
                val tm = KeralaTownProfiles.matchTown(x, z)
                return LandUseSegmentType.TOWN_CORE to (tm?.profile?.id ?: KeralaTownId.SWARAJ_ROUND)
            }

            // Match against all 14 town profiles (including the 8 Premium Towns with 1.0..2.5 km stretches)
            val tm = KeralaTownProfiles.matchTown(x, z)
            if (tm != null) {
                val id = tm.profile.id
                // Keep Kuthiran corridor as rural forest belt except its explicit station/ghat edge
                if (id == KeralaTownId.KUTHIRAN) {
                    return LandUseSegmentType.RURAL_TREE_BELT to null
                }
                // Keep Paliyekkara toll outer stretch as rural/special (toll plaza itself is SPECIAL)
                if (id == KeralaTownId.PALIYEKKARA) {
                    return if (tm.distToAnchor < 115f) {
                        LandUseSegmentType.SPECIAL to id
                    } else {
                        LandUseSegmentType.RURAL_TREE_BELT to null
                    }
                }
                return when (tm.zone) {
                    RoadsideZoneKind.TOWN_CORE -> LandUseSegmentType.TOWN_CORE to id
                    RoadsideZoneKind.TOWN_TRANSITION -> LandUseSegmentType.TOWN_EDGE to id
                    RoadsideZoneKind.TREE_BELT -> LandUseSegmentType.RURAL_TREE_BELT to null
                }
            }

            // Between towns: long uninterrupted RURAL_TREE_BELT (1..3 km)
            return LandUseSegmentType.RURAL_TREE_BELT to null
        }

        private fun build(roads: List<ThrissurOsmRoad>): KeralaRoadLandUseMap {
            val fuelSites = ThrissurFuelStationSystem.ensurePlacements(roads).map { it.cx to it.cz }
            val segmentsByRoadSide = LinkedHashMap<Pair<String, Int>, List<LandUseSegment>>(roads.size * 2)
            val spatialGrid = HashMap<Long, ArrayList<SpatialRoadSample>>(2048)

            for (road in roads) {
                if (road.frames.size < 2) continue
                val totalLen = road.frames.last().cumulativeDist

                val leftTypes = ArrayList<Pair<Float, Pair<LandUseSegmentType, KeralaTownId?>>>()
                val rightTypes = ArrayList<Pair<Float, Pair<LandUseSegmentType, KeralaTownId?>>>()

                var nextSampleD = 0f
                for (f in road.frames) {
                    if (f.cumulativeDist < nextSampleD && f !== road.frames.last()) continue
                    nextSampleD = f.cumulativeDist + SAMPLE_STEP_M

                    val lx = f.pos.x - f.right.x * (f.halfWidthM + 8f)
                    val lz = f.pos.z - f.right.z * (f.halfWidthM + 8f)
                    val rx = f.pos.x + f.right.x * (f.halfWidthM + 8f)
                    val rz = f.pos.z + f.right.z * (f.halfWidthM + 8f)

                    val cL = rawClassifySample(road, lx, lz, f.pos.y, fuelSites)
                    val cR = rawClassifySample(road, rx, rz, f.pos.y, fuelSites)
                    leftTypes.add(f.cumulativeDist to cL)
                    rightTypes.add(f.cumulativeDist to cR)
                }

                val leftSegs = consolidateSegments(road.id, -1, leftTypes, totalLen)
                val rightSegs = consolidateSegments(road.id, +1, rightTypes, totalLen)
                segmentsByRoadSide[road.id to -1] = leftSegs
                segmentsByRoadSide[road.id to +1] = rightSegs

                // Populate spatial lookup grid using consolidated (smoothed) segment labels
                var nextGridD = 0f
                for (f in road.frames) {
                    if (f.cumulativeDist < nextGridD && f !== road.frames.last()) continue
                    nextGridD = f.cumulativeDist + 20f
                    val segL = findInList(leftSegs, f.cumulativeDist)
                    val segR = findInList(rightSegs, f.cumulativeDist)
                    val sample = SpatialRoadSample(
                        x = f.pos.x,
                        z = f.pos.z,
                        halfWidthM = f.halfWidthM,
                        typeLeft = segL?.type ?: LandUseSegmentType.RURAL_TREE_BELT,
                        typeRight = segR?.type ?: LandUseSegmentType.RURAL_TREE_BELT,
                        townId = segL?.townId ?: segR?.townId,
                        rx = f.right.x,
                        rz = f.right.z
                    )
                    val gx = floor(f.pos.x * INV_CELL_M).toInt()
                    val gz = floor(f.pos.z * INV_CELL_M).toInt()
                    spatialGrid.getOrPut(packCell(gx, gz)) { ArrayList(6) }.add(sample)
                }
            }

            return KeralaRoadLandUseMap(segmentsByRoadSide, spatialGrid, fuelSites)
        }

        /**
         * Consolidates raw samples into contiguous land-use segments, removing tiny noisy
         * slivers (< 75m except SPECIAL infrastructure) and ensuring clean explicit
         * 50..100m TOWN_EDGE transitions between TOWN_CORE and RURAL_TREE_BELT.
         */
        private fun consolidateSegments(
            roadId: String,
            side: Int,
            samples: List<Pair<Float, Pair<LandUseSegmentType, KeralaTownId?>>>,
            totalLen: Float
        ): List<LandUseSegment> {
            if (samples.isEmpty()) return emptyList()
            val raw = ArrayList<LandUseSegment>()
            var curStart = 0f
            var curType = samples[0].second.first
            var curTown = samples[0].second.second

            for (i in 1 until samples.size) {
                val (d, pair) = samples[i]
                if (pair.first != curType || pair.second != curTown) {
                    raw.add(LandUseSegment(roadId, side, curStart, d, curType, curTown))
                    curStart = d
                    curType = pair.first
                    curTown = pair.second
                }
            }
            raw.add(LandUseSegment(roadId, side, curStart, totalLen, curType, curTown))

            // Absorb tiny non-SPECIAL micro-slivers (< 60m) into their neighbors so land use never flickers
            val merged = ArrayList<LandUseSegment>(raw.size)
            for (seg in raw) {
                if (merged.isEmpty()) {
                    merged.add(seg)
                    continue
                }
                val prev = merged.last()
                if (seg.type == prev.type && seg.townId == prev.townId) {
                    merged[merged.lastIndex] = prev.copy(endDistM = seg.endDistM)
                } else if (seg.type != LandUseSegmentType.SPECIAL &&
                    seg.type != LandUseSegmentType.SPECIAL_TERMINAL &&
                    seg.lengthM < 55f &&
                    prev.type != LandUseSegmentType.SPECIAL &&
                    prev.type != LandUseSegmentType.SPECIAL_TERMINAL
                ) {
                    merged[merged.lastIndex] = prev.copy(endDistM = seg.endDistM)
                } else {
                    merged.add(seg)
                }
            }

            // Guarantee explicit 65m TOWN_EDGE transition whenever TOWN_CORE directly meets RURAL_TREE_BELT
            val finalSegs = ArrayList<LandUseSegment>(merged.size + 4)
            for (i in merged.indices) {
                val seg = merged[i]
                if (finalSegs.isNotEmpty()) {
                    val prev = finalSegs.last()
                    if (prev.type == LandUseSegmentType.TOWN_CORE && seg.type == LandUseSegmentType.RURAL_TREE_BELT && seg.lengthM > 140f) {
                        val transLen = 75f
                        finalSegs.add(LandUseSegment(roadId, side, seg.startDistM, seg.startDistM + transLen, LandUseSegmentType.TOWN_EDGE, prev.townId, transLen))
                        finalSegs.add(seg.copy(startDistM = seg.startDistM + transLen))
                        continue
                    } else if (prev.type == LandUseSegmentType.RURAL_TREE_BELT && seg.type == LandUseSegmentType.TOWN_CORE && prev.lengthM > 140f) {
                        val transLen = 75f
                        finalSegs[finalSegs.lastIndex] = prev.copy(endDistM = prev.endDistM - transLen)
                        finalSegs.add(LandUseSegment(roadId, side, prev.endDistM - transLen, prev.endDistM, LandUseSegmentType.TOWN_EDGE, seg.townId, transLen))
                        finalSegs.add(seg)
                        continue
                    }
                }
                finalSegs.add(seg)
            }

            // Keep the existing forest belts continuous through the Kuthiran and Peechi approaches.
            if (roadId == "ROAD_NH544_KUTHIRAN_LEFT_TUBE" || roadId == "ROAD_NH544_KUTHIRAN_RIGHT_TUBE" ||
                roadId == "ROAD_NH544_MANNUTHY_TO_KUTHIRAN" || roadId == "ROAD_MANNUTHY_TO_PEECHI_DAM" ||
                roadId == "ROAD_NH544_KUTHIRAN_EAST_PALAKKAD") return finalSegs

            val interleaved = ArrayList<LandUseSegment>(finalSegs.size + 8)
            for (seg in finalSegs) {
                if (seg.type == LandUseSegmentType.TOWN_EDGE && seg.lengthM >= 150f) {
                    var cursor = seg.startDistM
                    val end = seg.endDistM
                    val edgeTreeM = 75f
                    val villageBlockM = 36f
                    while (cursor + edgeTreeM + villageBlockM + 35f <= end) {
                        interleaved.add(LandUseSegment(roadId, side, cursor, cursor + edgeTreeM, LandUseSegmentType.TOWN_EDGE, seg.townId))
                        cursor += edgeTreeM
                        interleaved.add(LandUseSegment(roadId, side, cursor, cursor + villageBlockM, LandUseSegmentType.VILLAGE, seg.townId))
                        cursor += villageBlockM
                    }
                    if (cursor < end) {
                        interleaved.add(LandUseSegment(roadId, side, cursor, end, LandUseSegmentType.TOWN_EDGE, seg.townId))
                    }
                    continue
                }
                if (seg.type != LandUseSegmentType.RURAL_TREE_BELT || seg.lengthM < 180f) {
                    interleaved.add(seg)
                    continue
                }
                var cursor = seg.startDistM
                val end = seg.endDistM
                val treeBlockM = if (side > 0) 175f else 210f
                val villageBlockM = 38f
                while (cursor + 120f + villageBlockM + 55f <= end) {
                    val tLen = min(treeBlockM, end - cursor - villageBlockM - 55f)
                    if (tLen >= 90f) {
                        interleaved.add(LandUseSegment(roadId, side, cursor, cursor + tLen, LandUseSegmentType.RURAL_TREE_BELT, null))
                        cursor += tLen
                    }
                    interleaved.add(LandUseSegment(roadId, side, cursor, cursor + villageBlockM, LandUseSegmentType.VILLAGE, null))
                    cursor += villageBlockM
                }
                if (cursor < end) {
                    interleaved.add(LandUseSegment(roadId, side, cursor, end, LandUseSegmentType.RURAL_TREE_BELT, null))
                }
            }
            return interleaved
        }

        private fun findInList(list: List<LandUseSegment>, distM: Float): LandUseSegment? {
            for (i in 0 until list.size) {
                val s = list[i]
                if (distM >= s.startDistM && distM <= s.endDistM) return s
            }
            return list.lastOrNull()
        }

        private fun packCell(gx: Int, gz: Int): Long =
            (gx.toLong() shl 32) or (gz.toLong() and 0xFFFFFFFFL)
    }
}
