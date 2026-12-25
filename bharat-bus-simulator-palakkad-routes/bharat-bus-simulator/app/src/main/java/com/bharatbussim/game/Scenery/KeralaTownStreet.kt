package com.bharatbussim.game.scenery

import com.bharatbussim.game.model.RoadFrame
import com.bharatbussim.game.model.ThrissurOsmRoad
import kotlin.math.abs

/** Playable town streets on the existing road network. */
internal enum class KeralaTownStreet(
    val townId: KeralaTownId,
    val mapName: String,
    val mapDescription: String,
    val roadId: String,
    val targetX: Float,
    val targetZ: Float,
    val modelPrefix: String
) {
    THRISSUR(KeralaTownId.SWARAJ_ROUND, "Thrissur", "Swaraj heritage shops", "ROAD_SWARAJ_ROUND", 76f, 15f, "bldg_tcr_"),
    TRIPRAYAR(KeralaTownId.TRIPRAYAR, "Triprayar", "Temple-market street", "ROAD_NH66_CHAVAKKAD_TO_TRIPRAYAR", -2220f, -2240f, "bldg_tpr_"),
    CHAVAKKAD(KeralaTownId.CHAVAKKAD, "Chavakkad", "Coastal bazaar", "ROAD_KANJANI_TO_GURUVAYUR_CHAVAKKAD", -4310f, 1050f, "bldg_cvk_"),
    CHALAKUDY(KeralaTownId.CHALAKUDY, "Chalakudy", "Timber and highway shops", "ROAD_NH544_PALIYEKKARA_TO_CHALAKUDY", 2590f, -4580f, "bldg_cdk_"),
    WADAKKANCHERY(KeralaTownId.WADAKKANCHERY, "Wadakkanchery", "SH 22 market street", "ROAD_THRISSUR_TO_SHORANUR", 92f, 1860f, "bldg_wky_"),
    SHORANUR(KeralaTownId.SHORANUR, "Shoranur", "Railway-town shops", "ROAD_THRISSUR_TO_SHORANUR", 100f, 3278f, "bldg_srr_"),
    MANNUTHY(KeralaTownId.MANNUTHY, "Mannuthy", "Nursery and agri shops", "ROAD_SWARAJ_TO_MANNUTHY", 900f, 160f, "bldg_mnt_"),
    OLLUR(KeralaTownId.OLLUR, "Ollur", "Bakery and workshops", "ROAD_SAKTHAN_TO_OLLUR", 505f, -885f, "bldg_olr_");

    val mapId: String get() = "${name}_TOWN"

    fun spawnFrame(
        road: ThrissurOsmRoad,
        landUse: KeralaRoadLandUseMap,
        instances: List<SceneryInstance>
    ): RoadFrame? {
        val end = road.frames.lastOrNull()?.cumulativeDist ?: return null
        val shops = instances.filter { it.modelId.startsWith(modelPrefix) }
        return road.frames.asSequence().filter { frame ->
            val arc = frame.cumulativeDist
            val leftEdge = landUse.queryRoadEdge(road.id, arc, -1)
            !frame.centerCovered && !frame.leftEdgeCovered && frame.pos.y <= 0.25f &&
                (road.closedLoop || (arc >= 14f && end - arc >= 22f)) &&
                leftEdge?.type == LandUseSegmentType.TOWN_CORE && leftEdge.townId == townId &&
                !KeralaGroundHeightSampler.isOverBridgeEmbankmentOrWater(frame.pos.x, frame.pos.z, 8f)
        }.minByOrNull { frame ->
            val dx = frame.pos.x - targetX
            val dz = frame.pos.z - targetZ
            val distanceSq = dx * dx + dz * dz
            if (hasShopfrontsAhead(frame, shops)) distanceSq else distanceSq + 1_000_000f
        }
    }

    private fun hasShopfrontsAhead(frame: RoadFrame, shops: List<SceneryInstance>): Boolean {
        var count = 0
        for (shop in shops) {
            val dx = shop.cx - frame.pos.x
            val dz = shop.cz - frame.pos.z
            val forward = dx * frame.tangent.x + dz * frame.tangent.z
            val lateral = dx * frame.right.x + dz * frame.right.z
            if (forward in 12f..100f && abs(lateral) <= forward * 0.85f && ++count >= 2) return true
        }
        return false
    }

    fun laneOffset(road: ThrissurOsmRoad, frame: RoadFrame): Float = when {
        road.oneWayClockwise -> -2.6f
        road.divided && road.lanes >= 6 -> -7.05f
        road.divided -> -(frame.halfWidthM * 0.70f).coerceIn(3.4f, 6.4f)
        else -> -(frame.halfWidthM * 0.46f).coerceIn(0.9f, 3.2f)
    }

    companion object {
        private val byTown = entries.associateBy { it.townId }

        fun forTown(id: KeralaTownId): KeralaTownStreet? = byTown[id]
    }
}
