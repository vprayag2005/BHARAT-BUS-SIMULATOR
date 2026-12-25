package com.bharatbussim.game.scenery

import com.bharatbussim.game.model.BusTerminalRegistry
import com.bharatbussim.game.model.ObbObstacleInput
import com.bharatbussim.game.model.ThrissurOsmRoad
import com.bharatbussim.game.ui.Zone3Nh544SouthRenderer
import com.bharatbussim.game.ui.Zone4KoleRailHeritageRenderer
import com.bharatbussim.game.ui.Zone5Nh66CoastalRenderer
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * Single authoritative ground height sampler & exact 2D OBB geometry helper for the entire
 * Thrissur world (terrain shader, buildings, trees, props, signs, ground clutter, and validators).
 *
 * CRITICAL INVARIANT:
 * [sampleTerrainY] mirrors the GLSL `computeKeralaTerrainY(vec2 wp)` function in
 * [KeralaEnvironmentGlSystem.TERRAIN_SPLAT_VS] with ZERO camera-position dependence so that
 * CPU object placement and GPU terrain mesh height match to < 1 cm everywhere in the world.
 */
internal object KeralaGroundHeightSampler {

    /** Canonical flat Kerala terrain elevation matching TERRAIN_SPLAT_VS (-0.12 m). */
    const val TERRAIN_BASE_Y: Float = -0.12f

    /** Standard flat road carriageway top surface elevation (+0.06 m). */
    const val ROAD_SURFACE_BASE_Y: Float = 0.06f

    /** Swaraj Round / Thekkinkadu Maidan center coordinates. */
    private const val MAIDAN_CX: Float = 3.1f
    private const val MAIDAN_CZ: Float = 18.0f
    private const val MAIDAN_OUTER_R: Float = 57.5f
    private const val MAIDAN_INNER_R: Float = 21.0f

    private fun smoothstep(edge0: Float, edge1: Float, x: Float): Float {
        val t = ((x - edge0) / (edge1 - edge0)).coerceIn(0f, 1f)
        return t * t * (3f - 2f * t)
    }

    /** Distance from point (px, pz) to 2D line segment (ax, az)-(bx, bz). */
    private fun distToSegment(px: Float, pz: Float, ax: Float, az: Float, bx: Float, bz: Float): Float {
        val abx = bx - ax
        val abz = bz - az
        val apx = px - ax
        val apz = pz - az
        val abLenSq = abx * abx + abz * abz
        val t = if (abLenSq > 1e-6f) ((apx * abx + apz * abz) / abLenSq).coerceIn(0f, 1f) else 0f
        val cx = ax + abx * t
        val cz = az + abz * t
        return hypot(px - cx, pz - cz)
    }

    /**
     * Analytic minimum distance from (x, z) to the major highway & town road spines.
     * Mirrors the identical GLSL function in `TERRAIN_SPLAT_VS` so terrain stays strictly at
     * [TERRAIN_BASE_Y] (-0.12 m) within 115 m of ALL drivable corridors & towns (zero terrain
     * poking through roads and zero camera-distance floating/sinking!) while rising smoothly
     * into authentic rolling Western Ghats foothills and midland ridges beyond 115..260 m.
     */
    fun minDistToRoadCorridorSpine(x: Float, z: Float): Float {
        var d = hypot(x, z) - 275f // Thrissur core / Swaraj / Sakthan / Vadakke / West Fort
        d = min(d, distToSegment(x, z, 64.6f, -6.0f, 453.2f, -94.3f))
        d = min(d, distToSegment(x, z, 453.2f, -94.3f, 839.6f, 37.9f))
        d = min(d, distToSegment(x, z, 839.6f, 37.9f, 1050.3f, 198.3f))
        d = min(d, distToSegment(x, z, 1050.3f, 198.3f, 950.1f, -567.5f))
        d = min(d, distToSegment(x, z, 950.1f, -567.5f, 701.4f, -639.6f))
        d = min(d, distToSegment(x, z, 701.4f, -639.6f, 538.3f, -866.6f))
        d = min(d, distToSegment(x, z, 538.3f, -866.6f, 586.2f, -998.9f))
        d = min(d, distToSegment(x, z, 586.2f, -998.9f, 937.7f, -1225.7f))
        d = min(d, distToSegment(x, z, 937.7f, -1225.7f, 999.5f, -1890.0f))
        d = min(d, distToSegment(x, z, 52.5f, -216.0f, 23.6f, -527.4f))
        d = min(d, distToSegment(x, z, 23.6f, -527.4f, 251.8f, -634.4f))
        d = min(d, distToSegment(x, z, 251.8f, -634.4f, 248.9f, -857.4f))
        d = min(d, distToSegment(x, z, 248.9f, -857.4f, 543.5f, -927.0f))
        d = min(d, distToSegment(x, z, 1050.3f, 198.3f, 2318.9f, 701.8f))
        d = min(d, distToSegment(x, z, 2318.9f, 701.8f, 2398.8f, 484.9f))
        d = min(d, distToSegment(x, z, 2398.8f, 484.9f, 3016.9f, 24.0f))
        d = min(d, distToSegment(x, z, 3016.9f, 24.0f, 3398.6f, 125.0f))
        d = min(d, distToSegment(x, z, -266.1f, -58.9f, -818.3f, -142.1f))
        d = min(d, distToSegment(x, z, -818.3f, -142.1f, -1006.3f, -78.3f))
        d = min(d, distToSegment(x, z, -1006.3f, -78.3f, -1127.4f, 151.7f))
        d = min(d, distToSegment(x, z, -1127.4f, 151.7f, -1787.2f, 101.0f))
        d = min(d, distToSegment(x, z, -1787.2f, 101.0f, -1933.9f, -149.9f))
        d = min(d, distToSegment(x, z, -1933.9f, -149.9f, -2120.0f, -158.6f))
        d = min(d, distToSegment(x, z, -2120.0f, -158.6f, -2434.5f, 643.0f))
        d = min(d, distToSegment(x, z, -2434.5f, 643.0f, -2610.3f, 698.8f))
        d = min(d, distToSegment(x, z, -2610.3f, 698.8f, -2757.6f, 1061.1f))
        d = min(d, distToSegment(x, z, -2757.6f, 1061.1f, -2640.0f, 1252.0f))
        d = min(d, distToSegment(x, z, -2640.0f, 1252.0f, -2825.0f, 1252.0f))
        d = min(d, distToSegment(x, z, -2825.0f, 1252.0f, -2926.1f, 1081.4f))
        d = min(d, distToSegment(x, z, -2926.1f, 1081.4f, -3173.8f, 1067.2f))
        d = min(d, distToSegment(x, z, -3173.8f, 1067.2f, -3420.8f, 1653.2f))
        d = min(d, distToSegment(x, z, -3420.8f, 1653.2f, -3788.7f, 1518.9f))
        d = min(d, distToSegment(x, z, -3788.7f, 1518.9f, -3990.9f, 1608.6f))
        d = min(d, distToSegment(x, z, -3990.9f, 1608.6f, -4173.1f, 1270.4f))
        d = min(d, distToSegment(x, z, -4173.1f, 1270.4f, -4488.0f, 1152.0f))
        d = min(d, distToSegment(x, z, -4488.0f, 1152.0f, -4500.0f, 1020.0f))
        d = min(d, distToSegment(x, z, -4500.0f, 1020.0f, -4385.0f, 970.0f))
        d = min(d, distToSegment(x, z, -4385.0f, 970.0f, -4086.5f, 1054.2f))
        d = min(d, distToSegment(x, z, -4086.5f, 1054.2f, -3707.3f, 401.1f))
        d = min(d, distToSegment(x, z, -3707.3f, 401.1f, -3638.9f, 62.8f))
        d = min(d, distToSegment(x, z, -3638.9f, 62.8f, -3249.3f, -663.1f))
        d = min(d, distToSegment(x, z, -3249.3f, -663.1f, -2937.3f, -1182.0f))
        d = min(d, distToSegment(x, z, -2937.3f, -1182.0f, -2798.0f, -1217.5f))
        d = min(d, distToSegment(x, z, -2798.0f, -1217.5f, -2354.2f, -2239.4f))
        d = min(d, distToSegment(x, z, -2354.2f, -2239.4f, -2220.0f, -2350.0f))
        d = min(d, distToSegment(x, z, -2220.0f, -2350.0f, -2220.0f, -2470.0f))
        d = min(d, distToSegment(x, z, -2802.2f, -1220.5f, -2502.2f, -1151.9f))
        d = min(d, distToSegment(x, z, -2502.2f, -1151.9f, -2435.0f, -945.0f))
        d = min(d, distToSegment(x, z, -2435.0f, -945.0f, -2334.1f, -905.9f))
        d = min(d, distToSegment(x, z, -2334.1f, -905.9f, -2471.0f, -616.2f))
        d = min(d, distToSegment(x, z, -2471.0f, -616.2f, -2116.1f, -394.6f))
        d = min(d, distToSegment(x, z, -2116.1f, -394.6f, -2064.0f, -182.3f))
        d = min(d, distToSegment(x, z, -12.0f, 162.0f, 87.0f, 1340.0f))
        d = min(d, distToSegment(x, z, 87.0f, 1340.0f, 100.0f, 3375.0f))
        d = min(d, distToSegment(x, z, 999.5f, -1890.0f, 1075.0f, -2002.0f))
        d = min(d, distToSegment(x, z, 1075.0f, -2002.0f, 1366.0f, -2100.0f))
        d = min(d, distToSegment(x, z, 1366.0f, -2100.0f, 1395.0f, -2465.0f))
        d = min(d, distToSegment(x, z, 1395.0f, -2465.0f, 2016.0f, -3437.0f))
        d = min(d, distToSegment(x, z, 2016.0f, -3437.0f, 2355.0f, -4120.0f))
        d = min(d, distToSegment(x, z, 2355.0f, -4120.0f, 2588.0f, -4765.0f))
        d = min(d, distToSegment(x, z, 2588.0f, -4765.0f, 2596.0f, -5398.0f))
        d = min(d, distToSegment(x, z, -266.1f, -58.9f, -560.0f, 480.0f))
        d = min(d, distToSegment(x, z, -560.0f, 480.0f, -610.0f, 795.0f))
        d = min(d, distToSegment(x, z, -610.0f, 795.0f, -2666.0f, 1196.0f))
        d = min(d, distToSegment(x, z, -2220.0f, -2470.0f, -2198.0f, -2865.0f))
        d = min(d, distToSegment(x, z, -2198.0f, -2865.0f, -1545.0f, -3655.0f))
        d = min(d, distToSegment(x, z, -1545.0f, -3655.0f, -1520.0f, -4455.0f))
        d = min(d, distToSegment(x, z, 1050.3f, 198.3f, 1078.0f, 565.0f))
        d = min(d, distToSegment(x, z, 1078.0f, 565.0f, 1265.0f, 830.0f))
        d = min(d, distToSegment(x, z, 1265.0f, 830.0f, 1610.0f, 1055.0f))
        d = min(d, distToSegment(x, z, 1610.0f, 1055.0f, 1950.0f, 1140.0f))
        d = min(d, distToSegment(x, z, -4500.0f, 1020.0f, -4350.0f, 855.0f))
        d = min(d, distToSegment(x, z, -4350.0f, 855.0f, -3920.0f, 605.0f))
        d = min(d, distToSegment(x, z, -3920.0f, 605.0f, -3664.0f, 415.0f))
        d = min(d, distToSegment(x, z, 1950.0f, 1140.0f, 3325.0f, 1140.0f))
        d = min(d, distToSegment(x, z, 3325.0f, 1140.0f, 3660.0f, 1140.0f))
        return max(0f, d)
    }

    /**
     * Exact deterministic world-space terrain elevation matching `TERRAIN_SPLAT_VS`.
     */
    fun sampleTerrainY(x: Float, z: Float): Float {
        // The southern extension supplies its own road-constrained relief.
        val south = smoothstep(1750f, 2250f, x) * (1f - smoothstep(-5100f, -4650f, z))
        val nh544East = smoothstep(3580f, 3760f, x) * smoothstep(320f, 520f, z)
        val palakkad = max(smoothstep(100f, 205f, x) * smoothstep(1260f, 1450f, z), nh544East)
        val legacy = 1f - max(south, palakkad)
        if (legacy == 0f) return TERRAIN_BASE_Y
        val distFromCenter = hypot(x, z)
        val eastHillMask = smoothstep(1850f, 3100f, x) * smoothstep(150f, 1250f, z)
        val northMidland = smoothstep(850f, 2200f, z) * smoothstep(260f, 700f, abs(x - 100f))
        val farOuterRing = smoothstep(1300f, 2500f, abs(x)) + smoothstep(1500f, 3100f, abs(z))
        val koleFlat = (1f - smoothstep(-1100f, -850f, x)) * smoothstep(-2150f, -1850f, x) *
            (1f - smoothstep(650f, 950f, z)) * smoothstep(-650f, -350f, z)
        val peechiFlat = smoothstep(3270f, 3360f, x) * (1f - smoothstep(3515f, 3605f, x)) *
            smoothstep(-130f, -40f, z) * (1f - smoothstep(295f, 385f, z))
        val safeMask = max(max(eastHillMask, northMidland * 0.45f), farOuterRing * 0.28f)
            .coerceIn(0f, 1f) * (1f - koleFlat) * (1f - peechiFlat)
        val corridorClear = smoothstep(115f, 260f, minDistToRoadCorridorSpine(x, z))
        val mound = (sin(x * 0.0040f + 0.4f) * cos(z * 0.0036f - 0.2f) * 0.5f + 0.5f) * 20.0f +
            (sin(x * 0.0115f + z * 0.0088f) * 0.5f + 0.5f) * 7.5f +
            (cos(x * 0.023f - z * 0.019f) * 0.5f + 0.5f) * 2.4f
        val baseY = TERRAIN_BASE_Y + legacy * mound * safeMask * corridorClear * smoothstep(220f, 480f, distFromCenter)
        val chavSea = (1f - smoothstep(-4578f, -4548f, x)) *
            smoothstep(-240f, -140f, z) * (1f - smoothstep(2340f, 2440f, z))
        val tripSea = (1f - smoothstep(-2302f, -2272f, x)) *
            smoothstep(-3640f, -3540f, z) * (1f - smoothstep(-2315f, -2285f, z))
        val seaDrop = max(chavSea, tripSea).coerceIn(0f, 1f)
        return baseY + (-1.5f - baseY) * seaDrop
    }

    /**
     * Elevation of the raised Thekkinkadu Maidan dome inside Swaraj Round.
     */
    fun sampleMaidanGroundY(wx: Float, wz: Float): Float {
        val dist = hypot(wx - MAIDAN_CX, wz - MAIDAN_CZ)
        if (dist >= MAIDAN_OUTER_R) return 0.36f
        val t = ((MAIDAN_OUTER_R - dist) / (MAIDAN_OUTER_R - MAIDAN_INNER_R)).coerceIn(0f, 1f)
        return 0.38f + t * (1.15f - 0.38f)
    }

    /**
     * True if (x, z) lies on one of the explicitly rendered concrete paved terminal aprons
     * (Sakthan Bus Stand, Vadakke Bus Stand, Thrissur Central Railway Station, Shoranur Station/Terminal)
     * whose concrete deck sits at [ROAD_SURFACE_BASE_Y] (+0.06 m).
     */
    fun isOnPavedTerminalApron(x: Float, z: Float): Boolean {
        // All 7 Thrissur district bus terminals (defined in assets/terminals.json)
        if (BusTerminalRegistry.isInsideAnyTerminalPlot(x, z, marginM = 2.0f)) return true
        // Sakthan Thampuran Bus Stand legacy perimeter road apron
        if (x in -42f..76f && z in -226f..-120f) return true
        // Vadakke Bus Stand concrete apron
        if (x in -70f..0f && z in 196f..258f) return true
        // Thrissur Central Railway Station concourse & platforms
        if (x in -138f..-72f && z in -228f..-90f) return true
        // Shoranur Railway Station & Bus Terminal concrete apron
        if (x in -42f..236f && z in 2995f..3420f) return true
        return false
    }

    /**
     * Authoritative final ground surface elevation at world coordinate (x, z).
     * Used by all grounded buildings, trees, props, signs, walls, and validators.
     */
    fun sampleGroundY(x: Float, z: Float): Float {
        val distMaidan = hypot(x - MAIDAN_CX, z - MAIDAN_CZ)
        if (distMaidan < MAIDAN_OUTER_R) {
            return sampleMaidanGroundY(x, z)
        }
        if (isOnPavedTerminalApron(x, z)) {
            return ROAD_SURFACE_BASE_Y
        }
        return sampleTerrainY(x, z)
    }

    /**
     * Samples the lowest ground height under a building's rotated footprint (center + 4 corners).
     * Buildings stay strictly vertical (never tilt) and rely on their deep plinth/foundation
     * (extending to y = -0.45m..-0.50m) to hide any slope gaps cleanly.
     */
    fun sampleBuildingBaseY(
        cx: Float,
        cz: Float,
        halfX: Float,
        halfZ: Float,
        yawRad: Float
    ): Float {
        val c = cos(yawRad)
        val s = sin(yawRad)
        var minY = sampleGroundY(cx, cz)
        for (sx in floatArrayOf(-1f, 1f)) {
            for (sz in floatArrayOf(-1f, 1f)) {
                val lx = sx * halfX
                val lz = sz * halfZ
                val wx = cx + lx * c - lz * s
                val wz = cz + lx * s + lz * c
                val gy = sampleGroundY(wx, wz)
                if (gy < minY) minY = gy
            }
        }
        return minY
    }

    /**
     * Ground elevation at a tree's trunk base. All tree meshes sink their trunk & root flare
     * 18–24 cm below local y = 0, so setting baseY = sampleTreeBaseY(x, z) embeds the root flare
     * cleanly 15–20 cm into the terrain with zero floating roots even at scale 0.72..1.35.
     */
    fun sampleTreeBaseY(x: Float, z: Float): Float = sampleGroundY(x, z)

    /**
     * Ground elevation for roadside props, poles, walls, shrines, vehicles, and freestanding signs.
     */
    fun samplePropBaseY(x: Float, z: Float): Float = sampleGroundY(x, z)

    /**
     * True if (x, z) lies inside a major river/canal water channel or elevated bridge ramp/embankment
     * where grounded trees or buildings must NOT hang over the drop-off or water.
     */
    fun isOverBridgeEmbankmentOrWater(x: Float, z: Float, marginM: Float = 2.0f): Boolean {
        // Kurumali River channel (Puthukkad, NH 544)
        if (z in (-2314f - marginM)..(-2186f + marginM) &&
            abs(x - Zone3Nh544SouthRenderer.KURUMALI_CENTER_X) < 180f
        ) return true
        // Chalakudy River channel (NH 544)
        if (z in (-5174f - marginM)..(-4906f + marginM) &&
            abs(x - Zone3Nh544SouthRenderer.CHALAKUDY_CENTER_X) < 205f
        ) return true
        // Ollur ROB elevated ramp embankment corridor
        if (z in (-1520f - marginM)..(-1340f + marginM) &&
            abs(x - Zone3Nh544SouthRenderer.ollurRobCenterXAt(z)) < 17.5f + marginM
        ) return true
        // Wadakkanchery ROB elevated ramp embankment corridor
        if (z in (1512f - marginM)..(1848f + marginM) && abs(x - 92f) < 16.5f + marginM) return true
        // Bharathappuzha river channel (SH 22)
        if (z in (2660f - marginM)..(2920f + marginM) && x in 78f..146f) return true
        // Chettuva backwater estuary channel (NH 66)
        if (z in (92f - marginM)..(338f + marginM) &&
            abs(x - Zone5Nh66CoastalRenderer.CHETTUVA_CENTER_X) < 170f
        ) return true
        // Canoli Canal channel (Triprayar, NH 66)
        if (z in (-2720f - marginM)..(-2610f + marginM) &&
            abs(x - Zone5Nh66CoastalRenderer.CANOLI_CENTER_X) < 190f
        ) return true
        // Kottapuram Periyar Lagoon channel (NH 66)
        if (z in (-4240f - marginM)..(-3850f + marginM) &&
            abs(x - Zone5Nh66CoastalRenderer.KOTTAPURAM_CENTER_X) < 220f
        ) return true
        // Enamavu Sluice Canal (SH 75)
        if (x in (-1735f - marginM)..(-1555f + marginM) &&
            abs(z - Zone4KoleRailHeritageRenderer.ENAMAVU_CENTER_Z) < 17.0f + marginM
        ) return true
        return false
    }

    /**
     * Exact 2D Separating Axis Theorem (SAT) overlap test between two oriented bounding boxes
     * with an optional safety padding [marginM] added to each half-extent.
     *
     * Note on OBB convention in this project:
     * An [ObbObstacleInput] with (cosYaw, sinYaw) has local X axis = (cosYaw, sinYaw) and
     * local Z axis = (-sinYaw, cosYaw) — matching `lx = dx*cosYaw + dz*sinYaw`,
     * `lz = -dx*sinYaw + dz*cosYaw` used in `ThrissurCollisionSystem` and `KeralaWorldSceneryProvider`.
     */
    fun obbsOverlap2D(
        ax: Float, az: Float, aCos: Float, aSin: Float, aHx: Float, aHz: Float,
        bx: Float, bz: Float, bCos: Float, bSin: Float, bHx: Float, bHz: Float,
        marginM: Float = 0f
    ): Boolean {
        val ahx = aHx + marginM
        val ahz = aHz + marginM
        val bhx = bHx + marginM
        val bhz = bHz + marginM

        // Quick bounding-circle rejection
        val dx = bx - ax
        val dz = bz - az
        val maxR = sqrt(ahx * ahx + ahz * ahz) + sqrt(bhx * bhx + bhz * bhz)
        if (dx * dx + dz * dz >= maxR * maxR) return false

        // Local axes of A and B
        val aUx = aCos; val aUz = aSin
        val aVx = -aSin; val aVz = aCos
        val bUx = bCos; val bUz = bSin
        val bVx = -bSin; val bVz = bCos

        // Test 4 separating axes: aU, aV, bU, bV
        if (separatedOnAxis(dx, dz, aUx, aUz, ahx, ahz, aUx, aUz, aVx, aVz, bhx, bhz, bUx, bUz, bVx, bVz)) return false
        if (separatedOnAxis(dx, dz, aVx, aVz, ahx, ahz, aUx, aUz, aVx, aVz, bhx, bhz, bUx, bUz, bVx, bVz)) return false
        if (separatedOnAxis(dx, dz, bUx, bUz, ahx, ahz, aUx, aUz, aVx, aVz, bhx, bhz, bUx, bUz, bVx, bVz)) return false
        if (separatedOnAxis(dx, dz, bVx, bVz, ahx, ahz, aUx, aUz, aVx, aVz, bhx, bhz, bUx, bUz, bVx, bVz)) return false
        return true
    }

    fun obbsOverlap2D(a: ObbObstacleInput, b: ObbObstacleInput, marginM: Float = 0f): Boolean =
        obbsOverlap2D(
            a.cx, a.cz, a.cosYaw, a.sinYaw, a.halfX, a.halfZ,
            b.cx, b.cz, b.cosYaw, b.sinYaw, b.halfX, b.halfZ,
            marginM
        )

    private fun separatedOnAxis(
        dx: Float, dz: Float,
        axisX: Float, axisZ: Float,
        ahx: Float, ahz: Float, aUx: Float, aUz: Float, aVx: Float, aVz: Float,
        bhx: Float, bhz: Float, bUx: Float, bUz: Float, bVx: Float, bVz: Float
    ): Boolean {
        val dist = abs(dx * axisX + dz * axisZ)
        val rA = ahx * abs(aUx * axisX + aUz * axisZ) + ahz * abs(aVx * axisX + aVz * axisZ)
        val rB = bhx * abs(bUx * axisX + bUz * axisZ) + bhz * abs(bVx * axisX + bVz * axisZ)
        return dist >= rA + rB
    }

    /**
     * Exact check whether point (px, pz) lies inside an OBB expanded by [marginM] on every face.
     */
    fun isPointInsideExpandedObb(
        px: Float,
        pz: Float,
        obb: ObbObstacleInput,
        marginM: Float
    ): Boolean {
        val dx = px - obb.cx
        val dz = pz - obb.cz
        val lx = dx * obb.cosYaw + dz * obb.sinYaw
        val lz = -dx * obb.sinYaw + dz * obb.cosYaw
        return abs(lx) < obb.halfX + marginM && abs(lz) < obb.halfZ + marginM
    }
}
