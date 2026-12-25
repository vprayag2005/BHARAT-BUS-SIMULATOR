package com.bharatbussim.game.model

import kotlin.math.abs

/** Lateral lane boundaries on the same frame cross section used by the road mesh. */
internal class ThrissurLaneLayout(road: ThrissurOsmRoad) {
    private val typeA = road.roadClass == "A"
    private val divided = road.divided
    private val fourLaneGate = road.id == "ROAD_SAKTHAN_TO_SWARAJ"
    private val vadakkeApproach = road.id == "ROAD_SWARAJ_TO_VADAKKE"
    private val rightTube = road.id == "ROAD_NH544_KUTHIRAN_RIGHT_TUBE"
    private val leftTube = road.id == "ROAD_NH544_KUTHIRAN_LEFT_TUBE"
    private val chavakkadNh66Link = road.id == "ROAD_KANJANI_TO_GURUVAYUR_CHAVAKKAD"
    val tunnelApproach = road.id == "ROAD_NH544_MANNUTHY_TO_KUTHIRAN" ||
        road.id == "ROAD_NH544_KUTHIRAN_EAST_PALAKKAD"
    val oneWayDirection = road.oneWayDirection
    val lanesPerDirection = if (oneWayDirection == 0) road.lanes / 2 else road.lanes
    val hasCenterLine = road.roadClass != "F" && oneWayDirection == 0

    fun edgeOffset(frame: RoadFrame, side: Int, atToll: Boolean = false): Float {
        val inset = when {
            leftTube && side > 0 || rightTube && side < 0 ->
                0.36f * (kuthiranDistanceToJoin(frame.pos.x) / 15f).coerceIn(0f, 1f)
            tunnelApproach ->
                0.36f + 1.26f * (kuthiranDistanceToJoin(frame.pos.x) / 90f).coerceIn(0f, 1f)
            chavakkadNh66Link && !atToll && frame.halfWidthM > 11.8f ->
                0.36f + 1.26f * ((frame.halfWidthM - 11.8f) / 4.2f).coerceIn(0f, 1f)
            typeA && !atToll && frame.pos.y > 0.35f -> 1.25f
            typeA && !atToll && frame.halfWidthM > 12.6f -> 1.62f
            else -> 0.36f
        }
        return side * (frame.halfWidthM - inset)
    }

    fun innerOffset(frame: RoadFrame): Float = when {
        tunnelApproach -> frame.medianHalfWidthM +
            0.36f * (kuthiranDistanceToJoin(frame.pos.x) / 85f).coerceIn(0f, 1f)
        divided -> frame.medianHalfWidthM + if (typeA) 0.55f else 0.30f
        else -> 0f
    }

    fun boundary(frame: RoadFrame, direction: Int, fraction: Float): Float {
        val start: Float
        val end: Float
        if (oneWayDirection != 0 || isOneWayGate(frame)) {
            // Preserve the full bore cross-section at the join. Striping first tapers into
            // the two shoulder lines away from the common deck.
            start = if (leftTube || rightTube) -frame.halfWidthM else edgeOffset(frame, -1)
            end = if (leftTube || rightTube) frame.halfWidthM else edgeOffset(frame, 1)
        } else {
            val side = -direction
            start = side * innerOffset(frame)
            end = if (tunnelApproach) side * frame.halfWidthM else edgeOffset(frame, side)
        }
        return start + (end - start) * fraction
    }

    fun isOneWayGate(frame: RoadFrame): Boolean =
        isOneWayGate(frame.cumulativeDist, frame.pos.z)

    private fun isOneWayGate(distance: Float, z: Float): Boolean =
        fourLaneGate && distance < ThrissurGeoConstants.SAKTHAN_GATE_APPROACH_M ||
            vadakkeApproach && z >= ThrissurGeoConstants.VADAKKE_GATE_APPROACH_Z

    fun lanesAt(frame: RoadFrame): Int =
        if (vadakkeApproach && isOneWayGate(frame)) 1 else lanesPerDirection

    fun isGateLaneClosed(distance: Float, z: Float, direction: Int): Boolean =
        direction < 0 && isOneWayGate(distance, z)

    fun laneCenter(frame: RoadFrame, direction: Int, lane: Int): Float =
        boundary(frame, direction, (lane + 0.5f) / lanesAt(frame))

}

internal val ThrissurOsmRoad.oneWayDirection: Int
    get() = when {
        id == "ROAD_NH544_KUTHIRAN_RIGHT_TUBE" -> -1
        oneWayClockwise || roadClass == "D" || roadClass == "G" || roadClass == "R" -> 1
        else -> 0
    }

internal fun kuthiranDistanceToJoin(x: Float): Float = minOf(abs(x - 1950f), abs(x - 3325f))
