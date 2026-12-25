package com.bharatbussim.game.model

import com.bharatbussim.game.ui.Zone3Nh544SouthRenderer
import com.bharatbussim.game.ui.Zone5Nh66CoastalRenderer
import kotlin.math.abs
import kotlin.math.max

/**
 * Shared geometric configuration for the dedicated roadside direction-board clear strip
 * between the white road edge line and the outer kerb / footpath platform edge on BOTH sides
 * of every road in KeralaBusDrive.
 *
 * Guarantees that:
 * - Driving lanes and white edge lines remain 100% unchanged.
 * - Every road automatically widens its platform side outward where needed so the full board
 *   and both pillar bases fit completely inside the clear strip without shrinking any board.
 * - Kerbs, drains, footpaths, guardrails, service roads, grass, trees, poles, and buildings
 *   stay strictly outside the strip.
 */
internal object RoadBoardStripConfig {

    // Configurable board & strip dimensions (meters)
    const val TYPE_A_BOARD_WIDTH_M = 2.60f
    const val TYPE_A_BOARD_HEIGHT_M = 1.85f
    const val TYPE_C_BOARD_WIDTH_M = 2.00f
    const val TYPE_C_BOARD_HEIGHT_M = 1.08f
    const val PILLAR_BASE_M = 0.34f
    const val INNER_GAP_FROM_WHITE_LINE_M = 0.48f
    const val OUTER_GAP_FROM_PLATFORM_EDGE_M = 0.48f
    const val WHITE_LINE_HALF_WIDTH_M = 0.085f

    /**
     * Total clear strip width outside the white edge line on both left and right sides:
     * boardWidth + pillarBase + innerGap + outerGap (3.90m).
     */
    const val STRIP_WIDTH_M =
        TYPE_A_BOARD_WIDTH_M + PILLAR_BASE_M + INNER_GAP_FROM_WHITE_LINE_M + OUTER_GAP_FROM_PLATFORM_EDGE_M

    /**
     * Single canonical raised grey concrete island width (3.575m) shared identically across
     * every road, junction bellmouth corner, turnaround cap, and service-road separator.
     */
    const val CANONICAL_ISLAND_WIDTH_M =
        STRIP_WIDTH_M - WHITE_LINE_HALF_WIDTH_M - com.bharatbussim.game.ui.RoadPlatformConfig.KERB_WIDTH_M

    /** Total kerb + canonical island width (0.24m + 3.575m = 3.815m). */
    const val CANONICAL_KERB_AND_ISLAND_M =
        com.bharatbussim.game.ui.RoadPlatformConfig.KERB_WIDTH_M + CANONICAL_ISLAND_WIDTH_M

    // Black asphalt color (~#141517) shared globally across all road surfaces
    const val ASPHALT_BLACK_R = 0.082f
    const val ASPHALT_BLACK_G = 0.083f
    const val ASPHALT_BLACK_B = 0.085f

    private fun isKuthiranTrunk(roadId: String): Boolean =
        roadId == "ROAD_NH544_MANNUTHY_TO_KUTHIRAN" || roadId == "ROAD_NH544_KUTHIRAN_EAST_PALAKKAD"

    private fun isInsideTollPlazaFlare(roadId: String, z: Float): Boolean {
        if ((roadId == "ROAD_NH544_MANNUTHY_TO_PALIYEKKARA" || roadId == "ROAD_NH544_PALIYEKKARA_TO_CHALAKUDY") &&
            z in Zone3Nh544SouthRenderer.TOLL_FLARE_SOUTH_END_Z..Zone3Nh544SouthRenderer.TOLL_FLARE_NORTH_START_Z
        ) return true
        if (roadId == "ROAD_NH66_CHAVAKKAD_TO_TRIPRAYAR" &&
            z in Zone5Nh66CoastalRenderer.NATTIKA_FLARE_SOUTH_END_Z..Zone5Nh66CoastalRenderer.NATTIKA_FLARE_NORTH_START_Z
        ) return true
        return false
    }

    /**
     * Returns the lateral distance from road centerline to the outer white edge line on `sideSign`.
     */
    fun whiteEdgeLineMagM(road: ThrissurOsmRoad, frame: RoadFrame, sideSign: Float): Float {
        val sideInt = if (sideSign < 0f) -1 else 1
        return abs(ThrissurLaneLayout(road).edgeOffset(frame, sideInt))
    }

    /**
     * Smooth 0..1 visibility/width fade factor for the raised grey signboard island strip.
     * Tapers smoothly to 0 across bridge ramps, Kuthiran tunnel portals, toll plaza flares,
     * and bus terminal gate thresholds so island ends taper cleanly with zero abrupt wedges.
     */
    fun islandFadeFactor(road: ThrissurOsmRoad, frame: RoadFrame): Float {
        if (road.id.endsWith("_TUBE")) return 0f
        if (GhatSurface.regional(road.id)) return 1f
        // The DEM gives ordinary Palakkad streets positive heights. Preserve the
        // raised strip there, but still apply the common gate taper below.
        val graded = GhatSurface.palakkad(road.id)
        if (!graded && frame.pos.y >= 0.68f) return 0f
        if (isInsideTollPlazaFlare(road.id, frame.pos.z)) return 0f

        var fade = 1f
        // Smooth taper on bridge approach ramps (gradual over 0.60m vertical climb ~10-15m along road)
        if (!graded && frame.pos.y > 0.08f) {
            fade *= ((0.68f - frame.pos.y) / 0.60f).coerceIn(0f, 1f)
        }
        // Smooth taper into Kuthiran tunnel portal join
        if (isKuthiranTrunk(road.id)) {
            val dJoin = kuthiranDistanceToJoin(frame.pos.x)
            if (dJoin < 45f) {
                fade *= ((dJoin - 8f) / 37f).coerceIn(0f, 1f)
            }
        }
        // Smooth taper into toll plaza flares (over 28m approach before flare)
        if (road.id == "ROAD_NH544_MANNUTHY_TO_PALIYEKKARA" || road.id == "ROAD_NH544_PALIYEKKARA_TO_CHALAKUDY") {
            val dNorth = frame.pos.z - Zone3Nh544SouthRenderer.TOLL_FLARE_NORTH_START_Z
            val dSouth = Zone3Nh544SouthRenderer.TOLL_FLARE_SOUTH_END_Z - frame.pos.z
            if (dNorth in 0f..28f) fade *= (dNorth / 28f).coerceIn(0f, 1f)
            if (dSouth in 0f..28f) fade *= (dSouth / 28f).coerceIn(0f, 1f)
        } else if (road.id == "ROAD_NH66_CHAVAKKAD_TO_TRIPRAYAR") {
            val dNorth = frame.pos.z - Zone5Nh66CoastalRenderer.NATTIKA_FLARE_NORTH_START_Z
            val dSouth = Zone5Nh66CoastalRenderer.NATTIKA_FLARE_SOUTH_END_Z - frame.pos.z
            if (dNorth in 0f..28f) fade *= (dNorth / 28f).coerceIn(0f, 1f)
            if (dSouth in 0f..28f) fade *= (dSouth / 28f).coerceIn(0f, 1f)
        }
        // Smooth taper strictly across the immediate bus terminal gate threshold (2.5m..10.5m) so gate pillars
        // stay flush and slope never exceeds 0.85 while curved terminal approaches and bellmouths preserve full width
        if (BusTerminalRegistry.isTerminalAccessRoad(road.id) && road.frames.size >= 3) {
            val totalLen = road.frames.last().cumulativeDist
            val distFromGate = if (BusTerminalRegistry.isTerminalExitRoad(road.id)) {
                frame.cumulativeDist
            } else {
                totalLen - frame.cumulativeDist
            }
            if (distFromGate < 10.5f) {
                fade *= ((distFromGate - 2.5f) / 8.0f).coerceIn(0f, 1f)
            }
        }
        // Cubic smoothstep for C1-continuous taper without sharp kinks
        val f = fade.coerceIn(0f, 1f)
        return f * f * (3f - 2f * f)
    }

    /**
     * Exact lateral offset from road centerline where the black asphalt carriageway ends and the
     * continuous 0.15m yellow/black curb begins.
     *
     * On normal roads (fade == 1), sits directly at the outer edge of the solid white edge line
     * (`whiteEdgeLineMag + 0.085m`), making white line, curb, grey signboard island, drain, and
     * brick footpath strictly concentric from one spline. On Kuthiran trunk (where driving lanes
     * extend to `frame.halfWidthM`), sits cleanly at `frame.halfWidthM`. Smoothly interpolates
     * back to `frame.halfWidthM` where the island tapers out on bridges, tunnels, toll flares, and gates.
     */
    fun curbInnerOffsetM(
        road: ThrissurOsmRoad,
        frame: RoadFrame,
        sideSign: Float,
        inToll: Boolean = false
    ): Float {
        if (inToll || road.id.endsWith("_TUBE") || isKuthiranTrunk(road.id)) return frame.halfWidthM
        val fade = islandFadeFactor(road, frame)
        if (fade <= 0.001f) return frame.halfWidthM
        val whiteOuter = (whiteEdgeLineMagM(road, frame, sideSign) + WHITE_LINE_HALF_WIDTH_M).coerceAtMost(frame.halfWidthM)
        return frame.halfWidthM * (1f - fade) + whiteOuter * fade
    }

    /**
     * Full paved road outer offset on `sideSign` including the canonical kerb + raised concrete
     * signboard island strip (where the grey signboard island joins the storm drain & brick footpath).
     * Guarantees identical `CANONICAL_KERB_AND_ISLAND_M` (3.815m) outside `curbInnerOffsetM` on every road.
     */
    fun pavedOuterOffsetM(
        road: ThrissurOsmRoad,
        frame: RoadFrame,
        sideSign: Float,
        ignoreEdgeCover: Boolean = false
    ): Float {
        if (road.id.endsWith("_TUBE")) return frame.halfWidthM
        val fade = islandFadeFactor(road, frame)
        if (fade <= 0.001f) return frame.halfWidthM
        val curbInner = curbInnerOffsetM(road, frame, sideSign, inToll = false)
        return curbInner + CANONICAL_KERB_AND_ISLAND_M * fade
    }

    /**
     * Extra dedicated clear-strip width beyond `frame.halfWidthM` needed on `sideSign` so the
     * canonical kerb + island strip fits cleanly between the carriageway edge and the outer drain/footpath.
     */
    fun extraStripBeyondHalfWidth(
        road: ThrissurOsmRoad,
        frame: RoadFrame,
        sideSign: Float,
        ignoreEdgeCover: Boolean = false
    ): Float = max(0f, pavedOuterOffsetM(road, frame, sideSign, ignoreEdgeCover) - frame.halfWidthM)

    /**
     * Width of the continuous raised grey concrete signboard island between the inner yellow/black
     * curb top outer edge (`curbInner + 0.24m`) and the welded storm drain / brick footpath inner edge.
     * Strictly equals `CANONICAL_ISLAND_WIDTH_M` (3.575m) wherever `fade == 1.0`.
     */
    fun islandWidthM(
        road: ThrissurOsmRoad,
        frame: RoadFrame,
        sideSign: Float,
        inToll: Boolean = false
    ): Float {
        if (inToll || road.id.endsWith("_TUBE")) return 0f
        val fade = islandFadeFactor(road, frame)
        if (fade <= 0.001f) return 0f
        val curbInner = curbInnerOffsetM(road, frame, sideSign, inToll)
        val pavedOuter = pavedOuterOffsetM(road, frame, sideSign, ignoreEdgeCover = true)
        return max(0f, pavedOuter - curbInner - com.bharatbussim.game.ui.RoadPlatformConfig.KERB_WIDTH_M)
    }

    /**
     * Vertical lift (meters) of the raised grey signboard island surface above road grade `frame.pos.y`
     * so direction-board steel plinths anchor flush on top of the 0.15m island surface without moving XZ.
     */
    fun islandSurfaceLiftM(
        road: ThrissurOsmRoad,
        frame: RoadFrame,
        sideSign: Float
    ): Float {
        val fade = islandFadeFactor(road, frame)
        if (fade <= 0.001f) return 0f
        if (islandWidthM(road, frame, sideSign) < 0.25f) return 0f
        return com.bharatbussim.game.ui.RoadPlatformConfig.KERB_RISE_M * fade
    }

    /**
     * Maximum extra strip width across both left and right sides for symmetric spatial queries.
     */
    fun maxExtraStripM(road: ThrissurOsmRoad, frame: RoadFrame): Float =
        max(
            extraStripBeyondHalfWidth(road, frame, -1f, ignoreEdgeCover = true),
            extraStripBeyondHalfWidth(road, frame, 1f, ignoreEdgeCover = true)
        )
}
