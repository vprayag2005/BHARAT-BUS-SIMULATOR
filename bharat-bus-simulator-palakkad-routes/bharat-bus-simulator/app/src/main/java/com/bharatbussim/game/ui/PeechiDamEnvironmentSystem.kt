package com.bharatbussim.game.ui

import com.bharatbussim.game.model.CircleObstacleInput
import com.bharatbussim.game.model.ImpactMaterial
import com.bharatbussim.game.model.ObbObstacleInput
import com.bharatbussim.game.model.RoadsideBarrierInput
import com.bharatbussim.game.model.ThrissurOsmRoad
import com.bharatbussim.game.model.Vec3
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * Realistic, official-proportion 1:1 3D environment system for **Peechi Dam, Thrissur, Kerala**
 * built for BHARAT BUS SIMULATOR.
 *
 * Official structural proportions (Kerala Irrigation Dept. reference):
 *   - Dam length:            213.36 m (Z = 18.32 .. 231.68 m, centered at Z = 125.0 m)
 *   - Maximum dam height:     40.85 m (Y = 0.00 m downstream toe -> Y = 40.85 m crest walkway)
 *   - Crest walkway width:     4.27 m (X = 3496.18 .. 3500.45 m, preserved pedestrian crest!)
 *   - Gravity base width:     34.45 m (X = 3466.00 .. 3500.45 m, straight gravity rubble masonry)
 *   - Spillway gates:          4 gates × 10.05 m clear span, 5 masonry piers × 2.80 m = 54.20 m
 *                              (Z = 97.90 .. 152.10 m, centered straight ahead of bus viewpoint!)
 *   - Reservoir water level:  33.80 m (Y = 33.20 m spillway crest sill -> natural full reservoir)
 *
 * Road & Gameplay Rules (Zero Road Intrusion):
 *   - Connects seamlessly to `ROAD_MANNUTHY_TO_PEECHI_DAM` (end 3398.6, 125.0),
 *     `ROAD_PEECHI_DAM_ENTRY` (3386.45,120.18 -> 3428.0,98.0), and
 *     `ROAD_PEECHI_DAM_EXIT` (3428.0,152.0 -> 3386.45,120.18).
 *   - Swept, unobstructed 20 m wide East Viewpoint Turning Loop connects Entry -> Promenade -> Exit
 *     with zero bumps, zero dead ends, zero poles/trees/structures inside any driving lane.
 *   - DTPC Tourist Reception & Waiting Shelter sits cleanly inside the central loop island
 *     (X = 3415..3423.8, Z = 113..137), keeping the East Viewpoint completely open to the dam.
 *   - All 4 steel spillway gates can animate open/closed smoothly, synchronized with animated
 *     curved ogee spillway cascades & rising spray mist in [ThrissurAnimatedWaterBuilder] / GL pass.
 */
internal object PeechiDamEnvironmentSystem {

    // Official Peechi Dam Dimensions (1:1 metric scale)
    const val DAM_CENTER_Z = 125.0f
    const val DAM_LENGTH_M = 213.36f
    const val DAM_Z_SOUTH = DAM_CENTER_Z - DAM_LENGTH_M * 0.5f   // 18.32 m
    const val DAM_Z_NORTH = DAM_CENTER_Z + DAM_LENGTH_M * 0.5f   // 231.68 m
    const val DAM_HEIGHT_M = 40.85f
    const val DAM_TOP_WIDTH_M = 4.27f
    const val DAM_BOTTOM_WIDTH_M = 34.45f

    const val DAM_UPSTREAM_X = 3500.45f                          // Vertical upstream face meeting reservoir
    const val DAM_CREST_DOWNSTREAM_X = DAM_UPSTREAM_X - DAM_TOP_WIDTH_M // 3496.18 m
    const val DAM_TOE_X = DAM_UPSTREAM_X - DAM_BOTTOM_WIDTH_M    // 3466.00 m

    // 4 Main Spillway Gates (10.05 m clear width each + 5 piers of 2.80 m)
    const val SPILLWAY_GATE_COUNT = 4
    const val SPILLWAY_GATE_WIDTH_M = 10.05f
    const val SPILLWAY_PIER_WIDTH_M = 2.80f
    const val SPILLWAY_TOTAL_WIDTH_M =
        SPILLWAY_GATE_COUNT * SPILLWAY_GATE_WIDTH_M + (SPILLWAY_GATE_COUNT + 1) * SPILLWAY_PIER_WIDTH_M // 54.20 m
    const val SPILLWAY_Z_START = DAM_CENTER_Z - SPILLWAY_TOTAL_WIDTH_M * 0.5f // 97.90 m
    const val SPILLWAY_Z_END = DAM_CENTER_Z + SPILLWAY_TOTAL_WIDTH_M * 0.5f   // 152.10 m
    const val SPILLWAY_SILL_Y = 33.20f
    const val RESERVOIR_WATER_Y = 33.80f
    const val SPILLWAY_GATE_HEIGHT_M = 7.40f
    const val SPILLWAY_OPEN_LIFT_M = 4.20f

    // Bus Courtyard & Promenade Compound (aligned precisely with ROAD_PEECHI_DAM_ENTRY/EXIT!)
    const val COMPOUND_WEST_X = 3412.0f
    const val COMPOUND_EAST_X = 3454.0f
    const val COMPOUND_SOUTH_Z = 72.0f
    const val COMPOUND_NORTH_Z = 178.0f
    const val ENTRY_GATE_Z = 98.0f       // Clear 12.0 m opening: Z = 92.0 .. 104.0
    const val EXIT_GATE_Z = 152.0f       // Clear 12.0 m opening: Z = 146.0 .. 158.0
    const val GATE_HALF_CLEAR = 6.0f
    const val GATE_CLEAR_HEIGHT_M = 5.85f
    const val ROAD_DECK_Y = 0.062f

    // Stilling Basin (between East promenade retaining wall X=3454.6 and dam toe X=3466.0)
    const val BASIN_WEST_X = 3455.0f
    const val BASIN_EAST_X = 3466.6f
    const val BASIN_Z_SOUTH = 94.0f
    const val BASIN_Z_NORTH = 156.5f
    const val BASIN_FLOOR_Y = 0.04f

    // Wildlife Sanctuary Check-Post on SH 51
    const val CHECKPOST_X = Zone2Nh544KuthiranRenderer.PEECHI_CHECKPOST_X
    const val CHECKPOST_Z = Zone2Nh544KuthiranRenderer.PEECHI_CHECKPOST_Z
    const val CHECKPOST_TX = Zone2Nh544KuthiranRenderer.PEECHI_CHECKPOST_TX
    const val CHECKPOST_TZ = Zone2Nh544KuthiranRenderer.PEECHI_CHECKPOST_TZ
    const val CHECKPOST_RX = Zone2Nh544KuthiranRenderer.PEECHI_CHECKPOST_RX
    const val CHECKPOST_RZ = Zone2Nh544KuthiranRenderer.PEECHI_CHECKPOST_RZ

    // Vertex layout: 10 floats/vert = (px, py, pz, nx, ny, nz, u, v, layerOrSign, aoOrEmissive)
    //   layerOrSign: 0..15 for material tile array; 100..103 for signage atlas (slot = val - 100)
    //   aoOrEmissive: [0.0..1.0] baked AO; negative (< -0.1) means warm emissive glow intensity
    const val FLOATS_PER_VERTEX = 10

    class BuiltPeechiMeshes(
        val staticFloats: FloatArray,
        val staticVertexCount: Int,
        val gatesFloats: FloatArray,
        val gatesVertexCount: Int,
        val signFloats: FloatArray,
        val signVertexCount: Int,
        val cascadeFloats: FloatArray,
        val cascadeVertexCount: Int,
        val mistFloats: FloatArray,
        val mistVertexCount: Int
    )

    @Volatile
    private var cachedMeshes: BuiltPeechiMeshes? = null

    fun getOrBuildMeshes(roads: List<ThrissurOsmRoad>): BuiltPeechiMeshes {
        return cachedMeshes ?: synchronized(this) {
            cachedMeshes ?: buildAllMeshes(roads).also { cachedMeshes = it }
        }
    }

    /** Exact X coordinate of the straight-gravity downstream batter face at elevation `y`. */
    fun downstreamFaceXAtY(y: Float): Float {
        val t = (y / DAM_HEIGHT_M).coerceIn(0f, 1f)
        return DAM_TOE_X + (DAM_CREST_DOWNSTREAM_X - DAM_TOE_X) * t
    }

    /** Gate bay clear Z interval [zStart, zEnd] for gate index 0..3. */
    fun spillwayGateSpanZ(gateIdx: Int): Pair<Float, Float> {
        val z0 = SPILLWAY_Z_START + SPILLWAY_PIER_WIDTH_M + gateIdx * (SPILLWAY_GATE_WIDTH_M + SPILLWAY_PIER_WIDTH_M)
        return Pair(z0, z0 + SPILLWAY_GATE_WIDTH_M)
    }

    /** True when the player is near Peechi Dam (for showing the spillway gate toggle HUD chip). */
    fun isNearPeechiDam(x: Float, z: Float): Boolean =
        x in 3260f..3620f && z in -20f..280f

    private class MeshAcc(initialFloats: Int = 65536) {
        var data = FloatArray(initialFloats)
        var size = 0

        private fun ensure(extra: Int) {
            if (size + extra > data.size) {
                var cap = data.size * 2
                while (cap < size + extra) cap *= 2
                data = data.copyOf(cap)
            }
        }

        fun addVert(
            px: Float, py: Float, pz: Float,
            nx: Float, ny: Float, nz: Float,
            u: Float, v: Float,
            layer: Float,
            aoOrEmissive: Float
        ) {
            ensure(FLOATS_PER_VERTEX)
            var c = size
            data[c++] = px; data[c++] = py; data[c++] = pz
            data[c++] = nx; data[c++] = ny; data[c++] = nz
            data[c++] = u; data[c++] = v
            data[c++] = layer; data[c++] = aoOrEmissive
            size = c
        }

        fun addQuad(
            p0: Vec3, p1: Vec3, p2: Vec3, p3: Vec3,
            n: Vec3,
            u0: Float, v0: Float, u1: Float, v1: Float,
            layer: Float, ao: Float = 1.0f
        ) {
            addVert(p0.x, p0.y, p0.z, n.x, n.y, n.z, u0, v0, layer, ao)
            addVert(p1.x, p1.y, p1.z, n.x, n.y, n.z, u1, v0, layer, ao)
            addVert(p2.x, p2.y, p2.z, n.x, n.y, n.z, u1, v1, layer, ao)

            addVert(p0.x, p0.y, p0.z, n.x, n.y, n.z, u0, v0, layer, ao)
            addVert(p2.x, p2.y, p2.z, n.x, n.y, n.z, u1, v1, layer, ao)
            addVert(p3.x, p3.y, p3.z, n.x, n.y, n.z, u0, v1, layer, ao)
        }

        fun addQuad(
            p0: Vec3, p1: Vec3, p2: Vec3, p3: Vec3,
            n: Vec3,
            u0: Float, v0: Float, u1: Float, v1: Float,
            layer: Int, ao: Float = 1.0f
        ) {
            addQuad(p0, p1, p2, p3, n, u0, v0, u1, v1, layer.toFloat(), ao)
        }

        fun addQuadUv(
            p0: Vec3, u0: Float, v0: Float,
            p1: Vec3, u1: Float, v1: Float,
            p2: Vec3, u2: Float, v2: Float,
            p3: Vec3, u3: Float, v3: Float,
            n: Vec3,
            layer: Float, ao: Float = 1.0f
        ) {
            addVert(p0.x, p0.y, p0.z, n.x, n.y, n.z, u0, v0, layer, ao)
            addVert(p1.x, p1.y, p1.z, n.x, n.y, n.z, u1, v1, layer, ao)
            addVert(p2.x, p2.y, p2.z, n.x, n.y, n.z, u2, v2, layer, ao)

            addVert(p0.x, p0.y, p0.z, n.x, n.y, n.z, u0, v0, layer, ao)
            addVert(p2.x, p2.y, p2.z, n.x, n.y, n.z, u2, v2, layer, ao)
            addVert(p3.x, p3.y, p3.z, n.x, n.y, n.z, u3, v3, layer, ao)
        }

        fun addBox(
            x0: Float, y0: Float, z0: Float,
            x1: Float, y1: Float, z1: Float,
            layerTop: Int,
            layerSide: Int,
            tileM: Float = 4.0f,
            aoTop: Float = 1.0f,
            aoSide: Float = 0.94f,
            includeBottom: Boolean = false,
            emissive: Boolean = false
        ) {
            val lTop = layerTop.toFloat()
            val lSide = layerSide.toFloat()
            val aTop = if (emissive) -1.0f else aoTop
            val aSide = if (emissive) -1.0f else aoSide
            val dx = (x1 - x0) / tileM
            val dy = (y1 - y0) / tileM
            val dz = (z1 - z0) / tileM

            // Top (+Y)
            addQuad(Vec3(x0, y1, z1), Vec3(x1, y1, z1), Vec3(x1, y1, z0), Vec3(x0, y1, z0), Vec3(0f, 1f, 0f), 0f, 0f, dx, dz, lTop, aTop)
            if (includeBottom) {
                addQuad(Vec3(x0, y0, z0), Vec3(x1, y0, z0), Vec3(x1, y0, z1), Vec3(x0, y0, z1), Vec3(0f, -1f, 0f), 0f, 0f, dx, dz, lSide, aSide * 0.7f)
            }
            // West (-X)
            addQuad(Vec3(x0, y0, z0), Vec3(x0, y0, z1), Vec3(x0, y1, z1), Vec3(x0, y1, z0), Vec3(-1f, 0f, 0f), 0f, 0f, dz, dy, lSide, aSide)
            // East (+X)
            addQuad(Vec3(x1, y0, z1), Vec3(x1, y0, z0), Vec3(x1, y1, z0), Vec3(x1, y1, z1), Vec3(1f, 0f, 0f), 0f, 0f, dz, dy, lSide, aSide * 0.95f)
            // South (-Z)
            addQuad(Vec3(x1, y0, z0), Vec3(x0, y0, z0), Vec3(x0, y1, z0), Vec3(x1, y1, z0), Vec3(0f, 0f, -1f), 0f, 0f, dx, dy, lSide, aSide * 0.92f)
            // North (+Z)
            addQuad(Vec3(x0, y0, z1), Vec3(x1, y0, z1), Vec3(x1, y1, z1), Vec3(x0, y1, z1), Vec3(0f, 0f, 1f), 0f, 0f, dx, dy, lSide, aSide * 0.97f)
        }

        fun addPitchedRoofX(
            x0: Float, x1: Float, z0: Float, z1: Float,
            eaveY: Float, ridgeY: Float,
            layerRoof: Int, layerGable: Int
        ) {
            val midZ = (z0 + z1) * 0.5f
            val slopeLen = hypot((z1 - z0) * 0.5f, ridgeY - eaveY)
            val ny = (z1 - z0) * 0.5f / slopeLen.coerceAtLeast(0.01f)
            val nz = (ridgeY - eaveY) / slopeLen.coerceAtLeast(0.01f)
            val uSpan = (x1 - x0) / 3.0f
            val vSpan = slopeLen / 2.2f
            // South slope
            addQuadUv(
                Vec3(x0, eaveY, z0), 0f, 0f,
                Vec3(x1, eaveY, z0), uSpan, 0f,
                Vec3(x1, ridgeY, midZ), uSpan, vSpan,
                Vec3(x0, ridgeY, midZ), 0f, vSpan,
                Vec3(0f, ny, -nz), layerRoof.toFloat(), 1.0f
            )
            // North slope
            addQuadUv(
                Vec3(x1, eaveY, z1), 0f, 0f,
                Vec3(x0, eaveY, z1), uSpan, 0f,
                Vec3(x0, ridgeY, midZ), uSpan, vSpan,
                Vec3(x1, ridgeY, midZ), 0f, vSpan,
                Vec3(0f, ny, nz), layerRoof.toFloat(), 0.96f
            )
            // West & East gables
            addVert(x0, eaveY, z0, -1f, 0f, 0f, 0f, 0f, layerGable.toFloat(), 0.9f)
            addVert(x0, eaveY, z1, -1f, 0f, 0f, 1f, 0f, layerGable.toFloat(), 0.9f)
            addVert(x0, ridgeY, midZ, -1f, 0f, 0f, 0.5f, 0.5f, layerGable.toFloat(), 0.9f)
            addVert(x1, eaveY, z1, 1f, 0f, 0f, 0f, 0f, layerGable.toFloat(), 0.88f)
            addVert(x1, eaveY, z0, 1f, 0f, 0f, 1f, 0f, layerGable.toFloat(), 0.88f)
            addVert(x1, ridgeY, midZ, 1f, 0f, 0f, 0.5f, 0.5f, layerGable.toFloat(), 0.88f)
        }

        fun addOrientedBox(
            cx: Float, cz: Float,
            tx: Float, tz: Float,
            rx: Float, rz: Float,
            halfLen: Float, halfWid: Float,
            y0: Float, y1: Float,
            layerTop: Int, layerSide: Int,
            tileM: Float = 3.5f
        ) {
            val c00x = cx - tx * halfLen - rx * halfWid; val c00z = cz - tz * halfLen - rz * halfWid
            val c10x = cx + tx * halfLen - rx * halfWid; val c10z = cz + tz * halfLen - rz * halfWid
            val c11x = cx + tx * halfLen + rx * halfWid; val c11z = cz + tz * halfLen + rz * halfWid
            val c01x = cx - tx * halfLen + rx * halfWid; val c01z = cz - tz * halfLen + rz * halfWid
            val uL = (halfLen * 2f) / tileM
            val uW = (halfWid * 2f) / tileM
            val vH = (y1 - y0) / tileM
            addQuad(Vec3(c00x, y1, c00z), Vec3(c10x, y1, c10z), Vec3(c11x, y1, c11z), Vec3(c01x, y1, c01z), Vec3(0f, 1f, 0f), 0f, 0f, uL, uW, layerTop.toFloat(), 1.0f)
            addQuad(Vec3(c00x, y0, c00z), Vec3(c10x, y0, c10z), Vec3(c10x, y1, c10z), Vec3(c00x, y1, c00z), Vec3(-rx, 0f, -rz), 0f, 0f, uL, vH, layerSide.toFloat(), 0.92f)
            addQuad(Vec3(c11x, y0, c11z), Vec3(c01x, y0, c01z), Vec3(c01x, y1, c01z), Vec3(c11x, y1, c11z), Vec3(rx, 0f, rz), 0f, 0f, uL, vH, layerSide.toFloat(), 0.95f)
            addQuad(Vec3(c10x, y0, c10z), Vec3(c11x, y0, c11z), Vec3(c11x, y1, c11z), Vec3(c10x, y1, c10z), Vec3(tx, 0f, tz), 0f, 0f, uW, vH, layerSide.toFloat(), 0.90f)
            addQuad(Vec3(c01x, y0, c01z), Vec3(c00x, y0, c00z), Vec3(c00x, y1, c00z), Vec3(c01x, y1, c01z), Vec3(-tx, 0f, -tz), 0f, 0f, uW, vH, layerSide.toFloat(), 0.94f)
        }

        fun trim(): FloatArray = data.copyOf(size)
    }

    private class WaterAcc(initialFloats: Int = 16384) {
        var data = FloatArray(initialFloats)
        var size = 0
        private fun ensure(extra: Int) {
            if (size + extra > data.size) {
                var cap = data.size * 2
                while (cap < size + extra) cap *= 2
                data = data.copyOf(cap)
            }
        }
        fun addVert(
            x: Float, y: Float, z: Float,
            nx: Float, ny: Float, nz: Float,
            u: Float, v: Float,
            wType: Float, intensity: Float
        ) {
            ensure(10)
            var c = size
            data[c++] = x; data[c++] = y; data[c++] = z
            data[c++] = nx; data[c++] = ny; data[c++] = nz
            data[c++] = u; data[c++] = v
            data[c++] = wType; data[c++] = intensity
            size = c
        }
        fun addQuad(
            p0: Vec3, n0: Vec3, u0: Float, v0: Float, i0: Float,
            p1: Vec3, n1: Vec3, u1: Float, v1: Float, i1: Float,
            p2: Vec3, n2: Vec3, u2: Float, v2: Float, i2: Float,
            p3: Vec3, n3: Vec3, u3: Float, v3: Float, i3: Float,
            wType: Float
        ) {
            addVert(p0.x, p0.y, p0.z, n0.x, n0.y, n0.z, u0, v0, wType, i0)
            addVert(p1.x, p1.y, p1.z, n1.x, n1.y, n1.z, u1, v1, wType, i1)
            addVert(p2.x, p2.y, p2.z, n2.x, n2.y, n2.z, u2, v2, wType, i2)
            addVert(p0.x, p0.y, p0.z, n0.x, n0.y, n0.z, u0, v0, wType, i0)
            addVert(p2.x, p2.y, p2.z, n2.x, n2.y, n2.z, u2, v2, wType, i2)
            addVert(p3.x, p3.y, p3.z, n3.x, n3.y, n3.z, u3, v3, wType, i3)
        }
        fun trim(): FloatArray = data.copyOf(size)
    }

    private fun buildAllMeshes(roads: List<ThrissurOsmRoad>): BuiltPeechiMeshes {
        val mesh = MeshAcc(131072)
        val gates = MeshAcc(16384)
        val signs = MeshAcc(4096)
        val cascade = WaterAcc(16384)
        val mist = WaterAcc(4096)

        buildWildlifeCheckPost(mesh, signs, roads)
        buildDrivableBusLoopAndPromenade(mesh)
        buildCompoundWallsAndGates(mesh, signs)
        buildDtpcReceptionPavilion(mesh, signs)
        buildBotanicalGardensAndBenches(mesh)
        buildMainGravityMasonryDam(mesh, gates)
        buildCrestWalkwayRailingsAndLamps(mesh)
        buildStillingBasinAndTailraceBanks(mesh)
        buildReservoirHillsAndShoreline(mesh)
        buildSpillwayCascadesAndMist(cascade, mist)

        return BuiltPeechiMeshes(
            staticFloats = mesh.trim(),
            staticVertexCount = mesh.size / FLOATS_PER_VERTEX,
            gatesFloats = gates.trim(),
            gatesVertexCount = gates.size / FLOATS_PER_VERTEX,
            signFloats = signs.trim(),
            signVertexCount = signs.size / FLOATS_PER_VERTEX,
            cascadeFloats = cascade.trim(),
            cascadeVertexCount = cascade.size / 10,
            mistFloats = mist.trim(),
            mistVertexCount = mist.size / 10
        )
    }

    // =========================================================================
    // 1. PEECHI-VAZHANI WILDLIFE SANCTUARY CHECK-POST ARCH (SH 51)
    // =========================================================================
    private fun buildWildlifeCheckPost(
        out: MeshAcc,
        signs: MeshAcc,
        roads: List<ThrissurOsmRoad>
    ) {
        val cx = CHECKPOST_X; val cz = CHECKPOST_Z
        val rx = CHECKPOST_RX; val rz = CHECKPOST_RZ
        val tx = CHECKPOST_TX; val tz = CHECKPOST_TZ

        val leftX = cx - rx * 10.6f; val leftZ = cz - rz * 10.6f
        val rightX = cx + rx * 10.6f; val rightZ = cz + rz * 10.6f

        // Twin masonry pillars (+3.35 m strictly clear outside 14.5 m SH 51 carriageway!)
        for ((px, pz) in arrayOf(Pair(leftX, leftZ), Pair(rightX, rightZ))) {
            out.addOrientedBox(px, pz, tx, tz, rx, rz, 0.92f, 0.92f, 0f, 1.35f, PeechiDamAtlasBaker.LAYER_LATERITE_WALL, PeechiDamAtlasBaker.LAYER_LATERITE_WALL)
            out.addOrientedBox(px, pz, tx, tz, rx, rz, 0.72f, 0.72f, 1.35f, 7.65f, PeechiDamAtlasBaker.LAYER_CREAM_PARAPET, PeechiDamAtlasBaker.LAYER_CREAM_PARAPET)
            out.addOrientedBox(px, pz, tx, tz, rx, rz, 1.15f, 1.15f, 7.65f, 8.20f, PeechiDamAtlasBaker.LAYER_MANGALORE_TILE, PeechiDamAtlasBaker.LAYER_MANGALORE_TILE)
        }
        // Overhead arch beam (clear height Y = 6.20 m)
        out.addOrientedBox(cx, cz, tx, tz, rx, rz, 0.62f, 11.4f, 6.20f, 7.75f, PeechiDamAtlasBaker.LAYER_CREAM_PARAPET, PeechiDamAtlasBaker.LAYER_CREAM_PARAPET, tileM = 5.0f)
        out.addOrientedBox(cx, cz, tx, tz, rx, rz, 1.05f, 11.8f, 7.75f, 8.35f, PeechiDamAtlasBaker.LAYER_MANGALORE_TILE, PeechiDamAtlasBaker.LAYER_MANGALORE_TILE, tileM = 3.5f)

        // Check-post forest guard booth tucked strictly clear outside right pillar
        val boothX = cx + rx * 14.2f; val boothZ = cz + rz * 14.2f
        out.addOrientedBox(boothX, boothZ, tx, tz, rx, rz, 2.3f, 2.1f, 0f, 0.30f, PeechiDamAtlasBaker.LAYER_LATERITE_WALL, PeechiDamAtlasBaker.LAYER_LATERITE_WALL)
        out.addOrientedBox(boothX, boothZ, tx, tz, rx, rz, 2.0f, 1.85f, 0.30f, 3.15f, PeechiDamAtlasBaker.LAYER_CREAM_PARAPET, PeechiDamAtlasBaker.LAYER_CREAM_PARAPET)
        out.addOrientedBox(boothX, boothZ, tx, tz, rx, rz, 2.6f, 2.4f, 3.15f, 3.72f, PeechiDamAtlasBaker.LAYER_MANGALORE_TILE, PeechiDamAtlasBaker.LAYER_MANGALORE_TILE)

        // Bilingual signboard panel on West-facing side (slot 3: u=0.5..1, v=0.5..1)
        val pL = Vec3(leftX + rx * 0.9f - tx * 0.68f, 6.32f, leftZ + rz * 0.9f - tz * 0.68f)
        val pR = Vec3(rightX - rx * 0.9f - tx * 0.68f, 6.32f, rightZ - rz * 0.9f - tz * 0.68f)
        signs.addQuadUv(
            pL, 0.50f, 1.00f,
            pR, 1.00f, 1.00f,
            Vec3(pR.x, 7.64f, pR.z), 1.00f, 0.50f,
            Vec3(pL.x, 7.64f, pL.z), 0.50f, 0.50f,
            Vec3(-tx, 0f, -tz), 103f, 1.0f
        )

        // Subtle chevron curve delineators strictly outside SH 51 shoulders on sharp forest bends
        val peechiRoad = roads.firstOrNull { it.id == "ROAD_MANNUTHY_TO_PEECHI_DAM" } ?: return
        val frames = peechiRoad.frames
        var fIdx = 32
        while (fIdx < frames.size - 16) {
            val f = frames[fIdx]
            if (hypot(f.pos.x - CHECKPOST_X, f.pos.z - CHECKPOST_Z) > 28f) {
                val pF = frames[max(0, fIdx - 4)]
                val nF = frames[min(frames.size - 1, fIdx + 4)]
                if (pF.tangent.dotXZ(nF.tangent) < 0.93f) {
                    val outerSide = if ((pF.tangent.x * nF.tangent.z - pF.tangent.z * nF.tangent.x) >= 0f) 1f else -1f
                    val sx = f.pos.x + f.right.x * outerSide * 9.8f
                    val sz = f.pos.z + f.right.z * outerSide * 9.8f
                    out.addBox(sx - 0.08f, 0f, sz - 0.08f, sx + 0.08f, 2.25f, sz + 0.08f, PeechiDamAtlasBaker.LAYER_PAINTED_METAL, PeechiDamAtlasBaker.LAYER_PAINTED_METAL, 1.0f)
                    out.addBox(sx - 0.34f, 1.50f, sz - 0.34f, sx + 0.34f, 2.20f, sz + 0.34f, PeechiDamAtlasBaker.LAYER_BLACK_WHITE_KERB, PeechiDamAtlasBaker.LAYER_BLACK_WHITE_KERB, 0.7f)
                }
            }
            fIdx += 20
        }
    }

    // =========================================================================
    // 2. SEAMLESS, OBSTACLE-FREE DRIVABLE BUS LOOP & VIEWPOINT PROMENADE
    // =========================================================================
    private fun buildDrivableBusLoopAndPromenade(out: MeshAcc) {
        val y = ROAD_DECK_Y
        // Continuous smooth weathered Kerala asphalt courtyard seamlessly joining:
        //   - ROAD_PEECHI_DAM_ENTRY end (3428.0, 98.0) through ENTRY gate (3412.0, 98.0)
        //   - Wide 20 m East Panoramic Viewpoint Loop (X = 3430..3450.5, Z = 88..162)
        //   - ROAD_PEECHI_DAM_EXIT start (3428.0, 152.0) through EXIT gate (3412.0, 152.0)
        // Slightly overlaps gate threshold X = 3409.5 to prevent any hairline crack or gap!
        out.addQuad(
            Vec3(3409.5f, y, 88.0f), Vec3(3451.0f, y, 88.0f),
            Vec3(3451.0f, y, 162.0f), Vec3(3409.5f, y, 162.0f),
            Vec3(0f, 1f, 0f), 0f, 0f, 5.2f, 9.2f,
            PeechiDamAtlasBaker.LAYER_KERALA_ASPHALT, 1.0f
        )

        // Seamless asphalt entry/exit aprons bridging SH 51 gate openings (Z=92..104, Z=146..158)
        // flush with ROAD_PEECHI_DAM_ENTRY and EXIT centerline elevations (Y=0.062)
        out.addQuad(
            Vec3(3405.5f, y - 0.002f, 92.2f), Vec3(3412.2f, y - 0.002f, 92.2f),
            Vec3(3412.2f, y - 0.002f, 103.8f), Vec3(3405.5f, y - 0.002f, 103.8f),
            Vec3(0f, 1f, 0f), 0f, 0f, 1.2f, 2.0f,
            PeechiDamAtlasBaker.LAYER_KERALA_ASPHALT, 1.0f
        )
        out.addQuad(
            Vec3(3405.5f, y - 0.002f, 146.2f), Vec3(3412.2f, y - 0.002f, 146.2f),
            Vec3(3412.2f, y - 0.002f, 157.8f), Vec3(3405.5f, y - 0.002f, 157.8f),
            Vec3(0f, 1f, 0f), 0f, 0f, 1.2f, 2.0f,
            PeechiDamAtlasBaker.LAYER_KERALA_ASPHALT, 1.0f
        )

        // Subtle pale painted lane edge guidance markings along the East loop (flat flush strips, zero bump!)
        val markY = y + 0.008f
        // Outer East solid cream-white edge line (X = 3448.6, Z = 90 .. 160)
        out.addQuad(
            Vec3(3448.50f, markY, 91.0f), Vec3(3448.72f, markY, 91.0f),
            Vec3(3448.72f, markY, 159.0f), Vec3(3448.50f, markY, 159.0f),
            Vec3(0f, 1f, 0f), 0f, 0f, 0.2f, 2.0f,
            PeechiDamAtlasBaker.LAYER_CREAM_PARAPET, 1.0f
        )
        // Dashed lane divider along East viewpoint boulevard (X = 3439.5)
        var mz = 96.0f
        while (mz < 154.0f) {
            out.addQuad(
                Vec3(3439.42f, markY, mz), Vec3(3439.62f, markY, mz),
                Vec3(3439.62f, markY, mz + 3.4f), Vec3(3439.42f, markY, mz + 3.4f),
                Vec3(0f, 1f, 0f), 0f, 0f, 0.2f, 0.5f,
                PeechiDamAtlasBaker.LAYER_CREAM_PARAPET, 1.0f
            )
            mz += 7.2f
        }

        // Raised pedestrian interlock viewpoint promenade strip strictly OUTSIDE driving loop (X = 3450.8 .. 3454.6)
        out.addBox(3451.0f, 0.0f, 72.5f, 3454.6f, 0.22f, 177.5f, PeechiDamAtlasBaker.LAYER_INTERLOCK_PAVER, PeechiDamAtlasBaker.LAYER_BLACK_WHITE_KERB, tileM = 3.2f)
        // South & North garden walkways framing outer edges of courtyard (Z = 87.2..88.2 & 161.8..162.8)
        out.addBox(3412.2f, 0.0f, 86.8f, 3451.2f, 0.20f, 88.2f, PeechiDamAtlasBaker.LAYER_INTERLOCK_PAVER, PeechiDamAtlasBaker.LAYER_BLACK_WHITE_KERB, tileM = 2.8f)
        out.addBox(3412.2f, 0.0f, 161.8f, 3451.2f, 0.20f, 163.2f, PeechiDamAtlasBaker.LAYER_INTERLOCK_PAVER, PeechiDamAtlasBaker.LAYER_BLACK_WHITE_KERB, tileM = 2.8f)

        // Central Loop Island Curb (X = 3413.4 .. 3426.2, Z = 109.5 .. 140.5)
        // Strictly clear of Entry lane (Z=92..104), Exit lane (Z=146..158), and East loop (X=3430..3450.5)!
        out.addBox(3413.4f, 0.0f, 109.5f, 3426.2f, 0.22f, 140.5f, PeechiDamAtlasBaker.LAYER_INTERLOCK_PAVER, PeechiDamAtlasBaker.LAYER_BLACK_WHITE_KERB, tileM = 3.0f)

        // Low Panoramic Stone & Cream-White Viewpoint Balustrade along East Promenade (X = 3453.7 .. 3454.5)
        // Kept low (1.18 m) so the bus driver & passengers enjoy a FULL unobstructed view of the 40.85m dam!
        out.addBox(3453.65f, 0.22f, 72.5f, 3454.55f, 0.88f, 177.5f, PeechiDamAtlasBaker.LAYER_CREAM_PARAPET, PeechiDamAtlasBaker.LAYER_CREAM_PARAPET, tileM = 4.0f)
        out.addBox(3453.55f, 0.88f, 72.5f, 3454.65f, 1.00f, 177.5f, PeechiDamAtlasBaker.LAYER_SPILLWAY_CONCRETE, PeechiDamAtlasBaker.LAYER_SPILLWAY_CONCRETE, tileM = 3.0f)
        // Painted tubular safety top rail above low stone wall (Y = 1.24 m)
        out.addBox(3454.02f, 1.22f, 72.5f, 3454.18f, 1.30f, 177.5f, PeechiDamAtlasBaker.LAYER_PAINTED_METAL, PeechiDamAtlasBaker.LAYER_PAINTED_METAL, tileM = 4.0f)
        var vpZ = 76.0f
        while (vpZ <= 174.0f) {
            out.addBox(3453.95f, 1.00f, vpZ - 0.08f, 3454.25f, 1.32f, vpZ + 0.08f, PeechiDamAtlasBaker.LAYER_PAINTED_METAL, PeechiDamAtlasBaker.LAYER_PAINTED_METAL, 1.0f)
            if (((vpZ - 76f).toInt() % 18) == 0) {
                // Colonial globe lamp post mounted neatly on balustrade wall (never on the road!)
                out.addBox(3453.96f, 1.00f, vpZ - 0.14f, 3454.24f, 4.35f, vpZ + 0.14f, PeechiDamAtlasBaker.LAYER_PAINTED_METAL, PeechiDamAtlasBaker.LAYER_PAINTED_METAL, 2.0f)
                out.addBox(3453.78f, 4.35f, vpZ - 0.28f, 3454.42f, 4.78f, vpZ + 0.28f, PeechiDamAtlasBaker.LAYER_CREAM_PARAPET, PeechiDamAtlasBaker.LAYER_CREAM_PARAPET, 1.0f, emissive = true)
            }
            vpZ += 6.0f
        }
    }

    // =========================================================================
    // 3. PERIMETER WALLS, 12m ENTRY/EXIT GATE PORTALS & WELCOME MONUMENT
    // =========================================================================
    private fun buildCompoundWallsAndGates(out: MeshAcc, signs: MeshAcc) {
        fun addPerimeterWallZ(x: Float, z0: Float, z1: Float) {
            out.addBox(x - 0.36f, 0f, z0, x + 0.36f, 1.05f, z1, PeechiDamAtlasBaker.LAYER_LATERITE_WALL, PeechiDamAtlasBaker.LAYER_LATERITE_WALL, tileM = 3.0f)
            out.addBox(x - 0.26f, 1.05f, z0, x + 0.26f, 2.25f, z1, PeechiDamAtlasBaker.LAYER_CREAM_PARAPET, PeechiDamAtlasBaker.LAYER_CREAM_PARAPET, tileM = 4.0f)
            out.addBox(x - 0.38f, 2.25f, z0, x + 0.38f, 2.40f, z1, PeechiDamAtlasBaker.LAYER_SPILLWAY_CONCRETE, PeechiDamAtlasBaker.LAYER_SPILLWAY_CONCRETE, tileM = 3.0f)
            out.addBox(x - 0.06f, 2.68f, z0, x + 0.06f, 2.80f, z1, PeechiDamAtlasBaker.LAYER_PAINTED_METAL, PeechiDamAtlasBaker.LAYER_PAINTED_METAL, 2.0f)
            var pz = z0 + 4.5f
            while (pz < z1 - 2.0f) {
                out.addBox(x - 0.42f, 0f, pz - 0.42f, x + 0.42f, 2.90f, pz + 0.42f, PeechiDamAtlasBaker.LAYER_CREAM_PARAPET, PeechiDamAtlasBaker.LAYER_CREAM_PARAPET, 2.0f)
                out.addBox(x - 0.18f, 2.90f, pz - 0.18f, x + 0.18f, 3.24f, pz + 0.18f, PeechiDamAtlasBaker.LAYER_CREAM_PARAPET, PeechiDamAtlasBaker.LAYER_CREAM_PARAPET, 1.0f, emissive = true)
                pz += 9.5f
            }
        }

        fun addPerimeterWallX(z: Float, x0: Float, x1: Float) {
            out.addBox(x0, 0f, z - 0.36f, x1, 1.05f, z + 0.36f, PeechiDamAtlasBaker.LAYER_LATERITE_WALL, PeechiDamAtlasBaker.LAYER_LATERITE_WALL, tileM = 3.0f)
            out.addBox(x0, 1.05f, z - 0.26f, x1, 2.25f, z + 0.26f, PeechiDamAtlasBaker.LAYER_CREAM_PARAPET, PeechiDamAtlasBaker.LAYER_CREAM_PARAPET, tileM = 4.0f)
            out.addBox(x0, 2.25f, z - 0.38f, x1, 2.40f, z + 0.38f, PeechiDamAtlasBaker.LAYER_SPILLWAY_CONCRETE, PeechiDamAtlasBaker.LAYER_SPILLWAY_CONCRETE, tileM = 3.0f)
        }

        // West compound wall strictly split around 12m Entry (Z=92..104) & Exit (Z=146..158) openings
        addPerimeterWallZ(COMPOUND_WEST_X, COMPOUND_SOUTH_Z, ENTRY_GATE_Z - GATE_HALF_CLEAR - 0.8f)
        addPerimeterWallZ(COMPOUND_WEST_X, ENTRY_GATE_Z + GATE_HALF_CLEAR + 0.8f, EXIT_GATE_Z - GATE_HALF_CLEAR - 0.8f)
        addPerimeterWallZ(COMPOUND_WEST_X, EXIT_GATE_Z + GATE_HALF_CLEAR + 0.8f, COMPOUND_NORTH_Z)
        addPerimeterWallX(COMPOUND_SOUTH_Z, COMPOUND_WEST_X, COMPOUND_EAST_X + 0.55f)
        addPerimeterWallX(COMPOUND_NORTH_Z, COMPOUND_WEST_X, COMPOUND_EAST_X + 0.55f)

        // Entry & Exit Portal Arches (12.0 m wide × 5.85 m clear height — generous for tall tourist buses!)
        buildGatePortal(out, signs, COMPOUND_WEST_X, ENTRY_GATE_Z, isEntry = true)
        buildGatePortal(out, signs, COMPOUND_WEST_X, EXIT_GATE_Z, isEntry = false)

        // Iconic Welcome Monument Plinth facing SH 51 approach (strictly between the two gates, X=3408.8..3411.6, Z=119..131)
        out.addBox(3408.6f, 0f, 118.8f, 3411.8f, 0.90f, 131.2f, PeechiDamAtlasBaker.LAYER_BOTANICAL_LAWN, PeechiDamAtlasBaker.LAYER_LATERITE_WALL, tileM = 2.8f)
        out.addBox(3409.5f, 0.90f, 120.4f, 3411.5f, 3.60f, 129.6f, PeechiDamAtlasBaker.LAYER_CREAM_PARAPET, PeechiDamAtlasBaker.LAYER_CREAM_PARAPET, tileM = 3.0f)
        out.addBox(3409.2f, 3.60f, 120.0f, 3411.8f, 4.05f, 130.0f, PeechiDamAtlasBaker.LAYER_MANGALORE_TILE, PeechiDamAtlasBaker.LAYER_MANGALORE_TILE, tileM = 2.2f)
        // Main Peechi Dam Monument Sign (slot 0: u=0..0.5, v=0..0.5)
        signs.addQuadUv(
            Vec3(3409.42f, 1.35f, 129.1f), 0.0f, 0.5f,
            Vec3(3409.42f, 1.35f, 120.9f), 0.5f, 0.5f,
            Vec3(3409.42f, 3.45f, 120.9f), 0.5f, 0.0f,
            Vec3(3409.42f, 3.45f, 129.1f), 0.0f, 0.0f,
            Vec3(-1f, 0f, 0f), 100f, 1.0f
        )
    }

    private fun buildGatePortal(out: MeshAcc, signs: MeshAcc, gateX: Float, centerZ: Float, isEntry: Boolean) {
        val zS = centerZ - GATE_HALF_CLEAR - 0.85f
        val zN = centerZ + GATE_HALF_CLEAR + 0.85f
        for (pz in floatArrayOf(zS, zN)) {
            out.addBox(gateX - 1.05f, 0f, pz - 1.05f, gateX + 1.05f, 1.35f, pz + 1.05f, PeechiDamAtlasBaker.LAYER_LATERITE_WALL, PeechiDamAtlasBaker.LAYER_LATERITE_WALL, tileM = 2.2f)
            out.addBox(gateX - 0.82f, 1.35f, pz - 0.82f, gateX + 0.82f, 6.20f, pz + 0.82f, PeechiDamAtlasBaker.LAYER_CREAM_PARAPET, PeechiDamAtlasBaker.LAYER_CREAM_PARAPET, tileM = 3.0f)
            out.addBox(gateX - 1.25f, 6.20f, pz - 1.25f, gateX + 1.25f, 6.85f, pz + 1.25f, PeechiDamAtlasBaker.LAYER_MANGALORE_TILE, PeechiDamAtlasBaker.LAYER_MANGALORE_TILE, tileM = 2.0f)
            out.addBox(gateX - 0.55f, 6.85f, pz - 0.55f, gateX + 0.55f, 7.35f, pz + 0.55f, PeechiDamAtlasBaker.LAYER_MANGALORE_TILE, PeechiDamAtlasBaker.LAYER_MANGALORE_TILE, tileM = 2.0f)
            out.addBox(gateX - 0.22f, 7.35f, pz - 0.22f, gateX + 0.22f, 7.75f, pz + 0.22f, PeechiDamAtlasBaker.LAYER_CREAM_PARAPET, PeechiDamAtlasBaker.LAYER_CREAM_PARAPET, 1.0f, emissive = true)
        }
        // Overhead Portal Lintel & Terracotta Pitched Roof
        out.addBox(gateX - 0.88f, GATE_CLEAR_HEIGHT_M, zS, gateX + 0.88f, 7.65f, zN, PeechiDamAtlasBaker.LAYER_CREAM_PARAPET, PeechiDamAtlasBaker.LAYER_CREAM_PARAPET, tileM = 4.0f)
        out.addBox(gateX - 1.38f, 7.65f, zS - 0.45f, gateX + 1.38f, 8.30f, zN + 0.45f, PeechiDamAtlasBaker.LAYER_MANGALORE_TILE, PeechiDamAtlasBaker.LAYER_MANGALORE_TILE, tileM = 2.5f)

        // Bilingual signage (Entry = slot 1 top-right, Exit = slot 2 bottom-left)
        val u0 = if (isEntry) 0.5f else 0.0f
        val u1 = if (isEntry) 1.0f else 0.5f
        val v0 = if (isEntry) 0.0f else 0.5f
        val v1 = if (isEntry) 0.5f else 1.0f
        val layer = if (isEntry) 101f else 102f
        val sZ0 = centerZ - 5.4f; val sZ1 = centerZ + 5.4f
        // West-facing (approaching from SH 51)
        signs.addQuadUv(
            Vec3(gateX - 0.94f, 6.02f, sZ1), u0, v1,
            Vec3(gateX - 0.94f, 6.02f, sZ0), u1, v1,
            Vec3(gateX - 0.94f, 7.50f, sZ0), u1, v0,
            Vec3(gateX - 0.94f, 7.50f, sZ1), u0, v0,
            Vec3(-1f, 0f, 0f), layer, 1.0f
        )
        // East-facing (from inside courtyard)
        signs.addQuadUv(
            Vec3(gateX + 0.94f, 6.02f, sZ0), u0, v1,
            Vec3(gateX + 0.94f, 6.02f, sZ1), u1, v1,
            Vec3(gateX + 0.94f, 7.50f, sZ1), u1, v0,
            Vec3(gateX + 0.94f, 7.50f, sZ0), u0, v0,
            Vec3(1f, 0f, 0f), layer, 1.0f
        )

        // Raised open security boom barrier strictly tucked behind gate pillar
        val barZ = if (isEntry) zN - 1.1f else zS + 1.1f
        val armDirZ = if (isEntry) -1f else 1f
        out.addBox(gateX + 0.92f, 0f, barZ - 0.28f, gateX + 1.48f, 1.25f, barZ + 0.28f, PeechiDamAtlasBaker.LAYER_SPILLWAY_CONCRETE, PeechiDamAtlasBaker.LAYER_BLACK_WHITE_KERB, 1.0f)
        out.addBox(gateX + 1.14f, 1.25f, barZ - 0.08f, gateX + 1.26f, 5.20f, barZ + 0.08f + armDirZ * 0.4f, PeechiDamAtlasBaker.LAYER_BLACK_WHITE_KERB, PeechiDamAtlasBaker.LAYER_BLACK_WHITE_KERB, 1.4f)
    }

    // =========================================================================
    // 4. KERALA HERITAGE DTPC RECEPTION & WAITING SHELTER (INSIDE LOOP ISLAND)
    //    Located at X=3415..3424.2, Z=113..137 — keeps East Dam View 100% OPEN!
    // =========================================================================
    private fun buildDtpcReceptionPavilion(out: MeshAcc, signs: MeshAcc) {
        val x0 = 3415.0f; val x1 = 3424.2f
        val z0 = 113.0f; val z1 = 137.0f
        // Raised laterite plinth
        out.addBox(x0 - 0.6f, 0.20f, z0 - 1.0f, x1 + 0.6f, 0.60f, z1 + 1.0f, PeechiDamAtlasBaker.LAYER_INTERLOCK_PAVER, PeechiDamAtlasBaker.LAYER_LATERITE_WALL, tileM = 2.6f)
        // Core reception building (recessed West inside island so East veranda overlooks the dam bays!)
        out.addBox(x0 + 0.2f, 0.60f, z0 + 3.0f, x1 - 3.0f, 4.15f, z1 - 3.0f, PeechiDamAtlasBaker.LAYER_CREAM_PARAPET, PeechiDamAtlasBaker.LAYER_CREAM_PARAPET, tileM = 3.5f)
        // Laterite base dado band
        out.addBox(x0 + 0.14f, 0.60f, z0 + 2.94f, x1 - 2.94f, 1.45f, z1 - 2.94f, PeechiDamAtlasBaker.LAYER_LATERITE_WALL, PeechiDamAtlasBaker.LAYER_LATERITE_WALL, tileM = 2.4f)
        // Dark-tinted ticketing windows facing the bus bays (+X)
        for (wz in floatArrayOf(118.2f, 125.0f, 131.8f)) {
            out.addBox(x1 - 3.02f, 1.75f, wz - 1.6f, x1 - 2.86f, 3.25f, wz + 1.6f, PeechiDamAtlasBaker.LAYER_PAINTED_METAL, PeechiDamAtlasBaker.LAYER_PAINTED_METAL, 2.0f)
        }
        // Veranda granite/ivory columns facing East toward the turning loop
        for (cz in floatArrayOf(114.2f, 119.6f, 125.0f, 130.4f, 135.8f)) {
            out.addBox(x1 - 0.55f, 0.60f, cz - 0.28f, x1, 4.20f, cz + 0.28f, PeechiDamAtlasBaker.LAYER_CREAM_PARAPET, PeechiDamAtlasBaker.LAYER_CREAM_PARAPET, 2.0f)
            out.addBox(x1 - 0.65f, 0.60f, cz - 0.36f, x1 + 0.10f, 1.15f, cz + 0.36f, PeechiDamAtlasBaker.LAYER_LATERITE_WALL, PeechiDamAtlasBaker.LAYER_LATERITE_WALL, 1.5f)
        }
        // Traditional Kerala Double-Tier Pitched Mangalore-Tile Roof
        out.addPitchedRoofX(x0 - 1.4f, x1 + 1.2f, z0 - 1.4f, z1 + 1.4f, eaveY = 4.05f, ridgeY = 6.25f, layerRoof = PeechiDamAtlasBaker.LAYER_MANGALORE_TILE, layerGable = PeechiDamAtlasBaker.LAYER_CREAM_PARAPET)
        out.addBox(x0 + 1.8f, 5.55f, z0 + 6.5f, x1 - 2.6f, 6.40f, z1 - 6.5f, PeechiDamAtlasBaker.LAYER_CREAM_PARAPET, PeechiDamAtlasBaker.LAYER_CREAM_PARAPET, 2.5f)
        out.addPitchedRoofX(x0 + 1.3f, x1 - 2.1f, z0 + 5.8f, z1 - 5.8f, eaveY = 6.32f, ridgeY = 7.35f, layerRoof = PeechiDamAtlasBaker.LAYER_MANGALORE_TILE, layerGable = PeechiDamAtlasBaker.LAYER_CREAM_PARAPET)

        // Bilingual Fascia Sign facing East bus bays (slot 0)
        signs.addQuadUv(
            Vec3(x1 + 1.24f, 4.10f, 118.5f), 0.0f, 0.5f,
            Vec3(x1 + 1.24f, 4.10f, 131.5f), 0.5f, 0.5f,
            Vec3(x1 + 1.24f, 5.50f, 131.5f), 0.5f, 0.0f,
            Vec3(x1 + 1.24f, 5.50f, 118.5f), 0.0f, 0.0f,
            Vec3(1f, 0f, 0f), 100f, 1.0f
        )

        // Passenger benches strictly under the veranda canopy inside the island
        for (bz in floatArrayOf(116.8f, 122.3f, 127.7f, 133.2f)) {
            out.addBox(x1 - 1.95f, 0.60f, bz - 1.3f, x1 - 1.35f, 1.08f, bz + 1.3f, PeechiDamAtlasBaker.LAYER_LATERITE_WALL, PeechiDamAtlasBaker.LAYER_CREAM_PARAPET, 1.5f)
        }
    }

    // =========================================================================
    // 5. SOUTH & NORTH BOTANICAL GARDEN LAWNS & SEATING (OUTSIDE DRIVING LOOP)
    // =========================================================================
    private fun buildBotanicalGardensAndBenches(out: MeshAcc) {
        // South Garden Strip (Z = 72.5 .. 86.6) & North Garden Strip (Z = 163.4 .. 177.5)
        for ((zMin, zMax) in arrayOf(Pair(72.6f, 86.6f), Pair(163.4f, 177.4f))) {
            out.addQuad(
                Vec3(3412.6f, 0.14f, zMin), Vec3(3450.8f, 0.14f, zMin),
                Vec3(3450.8f, 0.14f, zMax), Vec3(3412.6f, 0.14f, zMax),
                Vec3(0f, 1f, 0f), 0f, 0f, 6.0f, 2.5f,
                PeechiDamAtlasBaker.LAYER_BOTANICAL_LAWN, 1.0f
            )
            // Ornamental stone garden footpath cutting cleanly through the lawn
            val pMidZ = (zMin + zMax) * 0.5f
            out.addBox(3416.0f, 0.14f, pMidZ - 1.0f, 3448.0f, 0.22f, pMidZ + 1.0f, PeechiDamAtlasBaker.LAYER_INTERLOCK_PAVER, PeechiDamAtlasBaker.LAYER_SPILLWAY_CONCRETE, tileM = 2.4f)
            // Low garden planter curbs & concrete benches
            for (bx in floatArrayOf(3422f, 3432f, 3442f)) {
                out.addBox(bx - 1.2f, 0.22f, pMidZ + 1.35f, bx + 1.2f, 0.68f, pMidZ + 1.95f, PeechiDamAtlasBaker.LAYER_CREAM_PARAPET, PeechiDamAtlasBaker.LAYER_LATERITE_WALL, 1.5f)
            }
        }
    }

    // =========================================================================
    // 6. MONUMENTAL 40.85m × 213.36m PEECHI DAM — STRAIGHT GRAVITY RUBBLE MASONRY
    //    WITH 4 × 10.05m SPILLWAY GATES, OGEE CHUTES, PIERS & HOIST BRIDGE
    // =========================================================================
    private fun buildMainGravityMasonryDam(out: MeshAcc, gates: MeshAcc) {
        // A. South & North Non-Overflow Straight Gravity Rubble Masonry Wings
        //    (Z = 18.32 .. 97.90 and Z = 152.10 .. 231.68) + rock-keyed abutments into hills!
        addGravityDamWing(out, z0 = -40.0f, z1 = DAM_Z_SOUTH, abutmentTaperSouth = true, abutmentTaperNorth = false)
        addGravityDamWing(out, z0 = DAM_Z_SOUTH, z1 = SPILLWAY_Z_START, abutmentTaperSouth = false, abutmentTaperNorth = false)
        addGravityDamWing(out, z0 = SPILLWAY_Z_END, z1 = DAM_Z_NORTH, abutmentTaperSouth = false, abutmentTaperNorth = false)
        addGravityDamWing(out, z0 = DAM_Z_NORTH, z1 = 290.0f, abutmentTaperSouth = false, abutmentTaperNorth = true)

        // Vertical structural expansion joints & weathered masonry pilasters every ~16m along wings
        val jointZs = floatArrayOf(34f, 50f, 66f, 82f, 168f, 184f, 200f, 216f)
        for (jz in jointZs) {
            val steps = 5
            for (s in 0 until steps) {
                val y0 = s * (DAM_HEIGHT_M / steps)
                val y1 = (s + 1) * (DAM_HEIGHT_M / steps)
                val x0 = downstreamFaceXAtY(y0) - 0.35f
                val x1 = downstreamFaceXAtY(y1) - 0.35f
                val nLen = hypot(x1 - x0, y1 - y0).coerceAtLeast(0.01f)
                val nx = -(y1 - y0) / nLen
                val ny = (x1 - x0) / nLen
                // Narrow vertical recessed expansion joint rib
                val jLayer = if (s == 0) PeechiDamAtlasBaker.LAYER_MASONRY_DAMP_MOSS else PeechiDamAtlasBaker.LAYER_SPILLWAY_CONCRETE
                out.addQuad(
                    Vec3(x0, y0, jz - 0.55f), Vec3(x0, y0, jz + 0.55f),
                    Vec3(x1, y1, jz + 0.55f), Vec3(x1, y1, jz - 0.55f),
                    Vec3(nx, ny, 0f), 0f, s.toFloat(), 0.25f, (s + 1).toFloat(),
                    jLayer, 0.80f
                )
            }
        }

        // B. Concrete Maintenance Access Staircase hugging the South Abutment Wing (Z = 48..78m)
        val stairSteps = 18
        for (k in 0 until stairSteps) {
            val t = k.toFloat() / stairSteps
            val yBot = t * (DAM_HEIGHT_M - 1.2f)
            val yTop = yBot + (DAM_HEIGHT_M / stairSteps) * 0.9f
            val xFront = downstreamFaceXAtY(yBot) - 1.6f
            val zStart = 52.0f + t * 24.0f
            out.addBox(xFront, yBot, zStart, downstreamFaceXAtY(yBot) + 0.5f, yTop, zStart + 2.4f, PeechiDamAtlasBaker.LAYER_SPILLWAY_CONCRETE, PeechiDamAtlasBaker.LAYER_SPILLWAY_CONCRETE, 2.2f)
        }

        // C. Central Spillway Section (Z = 97.90 .. 152.10 m):
        //    5 Massive Battered Concrete/Masonry Piers + Hoist Operator Cabins + Overhead Hoist Bridge!
        for (p in 0..SPILLWAY_GATE_COUNT) {
            val pz0 = SPILLWAY_Z_START + p * (SPILLWAY_GATE_WIDTH_M + SPILLWAY_PIER_WIDTH_M)
            val pz1 = pz0 + SPILLWAY_PIER_WIDTH_M
            // Main pier rising from stilling basin (Y=0) past crest (Y=40.85) to hoist platform (Y=42.8)
            addBatteredSpillwayPier(out, pz0, pz1)

            // White/Cream Kerala Irrigation Dept Gate Hoist Motor Housing on top of each pier
            val cx0 = DAM_CREST_DOWNSTREAM_X - 1.0f
            val cx1 = DAM_UPSTREAM_X + 0.8f
            out.addBox(cx0, DAM_HEIGHT_M + 1.8f, pz0 + 0.25f, cx1, DAM_HEIGHT_M + 5.1f, pz1 - 0.25f, PeechiDamAtlasBaker.LAYER_CREAM_PARAPET, PeechiDamAtlasBaker.LAYER_CREAM_PARAPET, tileM = 3.0f)
            // Classic Kerala terracotta sloped cap atop each pier motor house
            out.addPitchedRoofX(cx0 - 0.45f, cx1 + 0.45f, pz0 - 0.20f, pz1 + 0.20f, eaveY = DAM_HEIGHT_M + 5.05f, ridgeY = DAM_HEIGHT_M + 6.05f, layerRoof = PeechiDamAtlasBaker.LAYER_MANGALORE_TILE, layerGable = PeechiDamAtlasBaker.LAYER_CREAM_PARAPET)
        }

        // Overhead Steel Hoist Bridge & Lifting Catwalk connecting all 5 spillway piers
        out.addBox(DAM_CREST_DOWNSTREAM_X - 0.2f, DAM_HEIGHT_M + 3.4f, SPILLWAY_Z_START, DAM_UPSTREAM_X - 0.2f, DAM_HEIGHT_M + 4.05f, SPILLWAY_Z_END, PeechiDamAtlasBaker.LAYER_SPILLWAY_CONCRETE, PeechiDamAtlasBaker.LAYER_PAINTED_METAL, tileM = 4.0f)
        out.addBox(DAM_CREST_DOWNSTREAM_X - 0.15f, DAM_HEIGHT_M + 4.05f, SPILLWAY_Z_START, DAM_CREST_DOWNSTREAM_X + 0.02f, DAM_HEIGHT_M + 5.05f, SPILLWAY_Z_END, PeechiDamAtlasBaker.LAYER_PAINTED_METAL, PeechiDamAtlasBaker.LAYER_PAINTED_METAL, 3.0f)
        out.addBox(DAM_UPSTREAM_X - 0.35f, DAM_HEIGHT_M + 4.05f, SPILLWAY_Z_START, DAM_UPSTREAM_X - 0.18f, DAM_HEIGHT_M + 5.05f, SPILLWAY_Z_END, PeechiDamAtlasBaker.LAYER_PAINTED_METAL, PeechiDamAtlasBaker.LAYER_PAINTED_METAL, 3.0f)

        // D. 4 Curved Ogee Spillway Chutes + 4 Animated Steel Spillway Gates!
        for (g in 0 until SPILLWAY_GATE_COUNT) {
            val (gz0, gz1) = spillwayGateSpanZ(g)
            // Solid masonry base supporting the curved ogee concrete spillway chute
            val vSegs = 12
            for (i in 0 until vSegs) {
                val t0 = i.toFloat() / vSegs
                val t1 = (i + 1).toFloat() / vSegs
                val (x0, y0) = ogeeChutePoint(t0)
                val (x1, y1) = ogeeChutePoint(t1)
                val dx = x1 - x0; val dy = y1 - y0
                val nLen = hypot(dx, dy).coerceAtLeast(0.01f)
                // Outward normal facing downstream (-X) and upward (+Y)
                val n = Vec3(dy / nLen, -dx / nLen, 0f)
                val chuteLayer = if (t1 > 0.72f) PeechiDamAtlasBaker.LAYER_WET_BASIN_CONCRETE else PeechiDamAtlasBaker.LAYER_SPILLWAY_CONCRETE
                out.addQuad(
                    Vec3(x0, y0, gz0), Vec3(x0, y0, gz1),
                    Vec3(x1, y1, gz1), Vec3(x1, y1, gz0),
                    n, 0f, t0 * 4.5f, (gz1 - gz0) / 5.0f, t1 * 4.5f,
                    chuteLayer, if (t1 > 0.75f) 0.78f else 0.94f
                )
            }
            // Flat sill crest connecting upstream reservoir wall cleanly to ogee top lip
            out.addQuad(
                Vec3(DAM_CREST_DOWNSTREAM_X - 0.5f, SPILLWAY_SILL_Y, gz0),
                Vec3(DAM_UPSTREAM_X, SPILLWAY_SILL_Y, gz0),
                Vec3(DAM_UPSTREAM_X, SPILLWAY_SILL_Y, gz1),
                Vec3(DAM_CREST_DOWNSTREAM_X - 0.5f, SPILLWAY_SILL_Y, gz1),
                Vec3(0f, 1f, 0f), 0f, 0f, 1.5f, 2.5f,
                PeechiDamAtlasBaker.LAYER_WET_BASIN_CONCRETE, 0.85f
            )
            // Upstream vertical submerged spillway block (Y=0 .. 33.20m) holding back the reservoir
            out.addQuad(
                Vec3(DAM_UPSTREAM_X, 0f, gz1), Vec3(DAM_UPSTREAM_X, 0f, gz0),
                Vec3(DAM_UPSTREAM_X, SPILLWAY_SILL_Y, gz0), Vec3(DAM_UPSTREAM_X, SPILLWAY_SILL_Y, gz1),
                Vec3(1f, 0f, 0f), 0f, 0f, 2.5f, 6.0f,
                PeechiDamAtlasBaker.LAYER_MASONRY_DAMP_MOSS, 0.85f
            )

            // Dynamic animateable steel vertical spillway gate (rendered in separate lift-offset pass!)
            val gx0 = DAM_CREST_DOWNSTREAM_X + 0.35f
            val gx1 = DAM_UPSTREAM_X - 0.45f
            val gy0 = SPILLWAY_SILL_Y
            val gy1 = SPILLWAY_SILL_Y + SPILLWAY_GATE_HEIGHT_M
            gates.addBox(gx0, gy0, gz0 + 0.05f, gx1, gy1, gz1 - 0.05f, PeechiDamAtlasBaker.LAYER_SLUICE_STEEL, PeechiDamAtlasBaker.LAYER_SLUICE_STEEL, tileM = 3.2f, includeBottom = true)
            // Horizontal steel I-beam stiffening ribs across downstream face of each gate
            for (ribY in floatArrayOf(gy0 + 1.2f, gy0 + 2.8f, gy0 + 4.4f, gy0 + 6.0f)) {
                gates.addBox(gx0 - 0.36f, ribY, gz0 + 0.08f, gx0 + 0.05f, ribY + 0.38f, gz1 - 0.08f, PeechiDamAtlasBaker.LAYER_PAINTED_METAL, PeechiDamAtlasBaker.LAYER_PAINTED_METAL, 2.0f)
            }
            // Twin vertical lifting wire-rope hoist rods rising straight into overhead hoist bridge
            for (hz in floatArrayOf(gz0 + 1.6f, gz1 - 1.6f)) {
                gates.addBox(gx0 + 0.45f, gy1, hz - 0.12f, gx0 + 0.72f, gy1 + 6.2f, hz + 0.12f, PeechiDamAtlasBaker.LAYER_PAINTED_METAL, PeechiDamAtlasBaker.LAYER_PAINTED_METAL, 2.0f)
            }
        }
    }

    private fun addGravityDamWing(
        out: MeshAcc,
        z0: Float, z1: Float,
        abutmentTaperSouth: Boolean,
        abutmentTaperNorth: Boolean
    ) {
        val vTiers = 4
        val uSegs = max(2, ((z1 - z0) / 18.0f).toInt())
        val dz = (z1 - z0) / uSegs

        for (iz in 0 until uSegs) {
            val sz0 = z0 + iz * dz
            val sz1 = sz0 + dz
            val u0 = (sz0 - DAM_Z_SOUTH) / 10.0f
            val u1 = (sz1 - DAM_Z_SOUTH) / 10.0f

            // Slightly curve/tuck outer rock-keyed abutments into Western Ghats hills
            val hScale0 = when {
                abutmentTaperSouth -> 0.85f + 0.15f * ((sz0 - z0) / (z1 - z0)).coerceIn(0f, 1f)
                abutmentTaperNorth -> 1.0f - 0.15f * ((sz0 - z0) / (z1 - z0)).coerceIn(0f, 1f)
                else -> 1.0f
            }
            val hScale1 = when {
                abutmentTaperSouth -> 0.85f + 0.15f * ((sz1 - z0) / (z1 - z0)).coerceIn(0f, 1f)
                abutmentTaperNorth -> 1.0f - 0.15f * ((sz1 - z0) / (z1 - z0)).coerceIn(0f, 1f)
                else -> 1.0f
            }

            // Battered straight-gravity downstream rubble masonry face (lower tier damp/mossy!)
            for (iy in 0 until vTiers) {
                val ft0 = iy.toFloat() / vTiers
                val ft1 = (iy + 1).toFloat() / vTiers
                val y00 = ft0 * DAM_HEIGHT_M * hScale0
                val y01 = ft0 * DAM_HEIGHT_M * hScale1
                val y10 = ft1 * DAM_HEIGHT_M * hScale0
                val y11 = ft1 * DAM_HEIGHT_M * hScale1
                val x00 = downstreamFaceXAtY(y00)
                val x01 = downstreamFaceXAtY(y01)
                val x10 = downstreamFaceXAtY(y10)
                val x11 = downstreamFaceXAtY(y11)
                val nx = -(DAM_HEIGHT_M)
                val ny = (DAM_CREST_DOWNSTREAM_X - DAM_TOE_X)
                val nLen = hypot(nx, ny)
                val layer = if (iy == 0) PeechiDamAtlasBaker.LAYER_MASONRY_DAMP_MOSS else PeechiDamAtlasBaker.LAYER_RUBBLE_MASONRY
                out.addQuadUv(
                    Vec3(x00, y00, sz0), u0, ft0 * 6.0f,
                    Vec3(x01, y01, sz1), u1, ft0 * 6.0f,
                    Vec3(x11, y11, sz1), u1, ft1 * 6.0f,
                    Vec3(x10, y10, sz0), u0, ft1 * 6.0f,
                    Vec3(nx / nLen, ny / nLen, 0f), layer.toFloat(), 0.88f + ft1 * 0.12f
                )
            }

            // Vertical upstream face (holding back the 33.8m reservoir)
            out.addQuad(
                Vec3(DAM_UPSTREAM_X, 0f, sz1), Vec3(DAM_UPSTREAM_X, 0f, sz0),
                Vec3(DAM_UPSTREAM_X, DAM_HEIGHT_M * hScale0, sz0), Vec3(DAM_UPSTREAM_X, DAM_HEIGHT_M * hScale1, sz1),
                Vec3(1f, 0f, 0f), u0, 0f, u1, 6.0f,
                PeechiDamAtlasBaker.LAYER_MASONRY_DAMP_MOSS, 0.86f
            )

            // Crest walkway deck (exact 4.27m authentic pedestrian width!)
            out.addQuadUv(
                Vec3(DAM_CREST_DOWNSTREAM_X, DAM_HEIGHT_M * hScale0, sz0), u0, 0f,
                Vec3(DAM_UPSTREAM_X, DAM_HEIGHT_M * hScale0, sz0), u0, 1.4f,
                Vec3(DAM_UPSTREAM_X, DAM_HEIGHT_M * hScale1, sz1), u1, 1.4f,
                Vec3(DAM_CREST_DOWNSTREAM_X, DAM_HEIGHT_M * hScale1, sz1), u1, 0f,
                Vec3(0f, 1f, 0f), PeechiDamAtlasBaker.LAYER_INTERLOCK_PAVER.toFloat(), 1.0f
            )
        }
    }

    private fun addBatteredSpillwayPier(out: MeshAcc, pz0: Float, pz1: Float) {
        val steps = 4
        for (s in 0 until steps) {
            val y0 = (s.toFloat() / steps) * DAM_HEIGHT_M
            val y1 = ((s + 1).toFloat() / steps) * DAM_HEIGHT_M
            val xW = downstreamFaceXAtY(y0) - 1.2f
            val xE = DAM_UPSTREAM_X + 0.6f
            val layer = if (s == 0) PeechiDamAtlasBaker.LAYER_MASONRY_DAMP_MOSS else PeechiDamAtlasBaker.LAYER_SPILLWAY_CONCRETE
            out.addBox(xW, y0, pz0, xE, y1, pz1, PeechiDamAtlasBaker.LAYER_SPILLWAY_CONCRETE, layer, tileM = 5.0f)
        }
        // Upper pier cap pedestal
        out.addBox(DAM_CREST_DOWNSTREAM_X - 1.2f, DAM_HEIGHT_M, pz0 - 0.1f, DAM_UPSTREAM_X + 0.8f, DAM_HEIGHT_M + 1.8f, pz1 + 0.1f, PeechiDamAtlasBaker.LAYER_CREAM_PARAPET, PeechiDamAtlasBaker.LAYER_CREAM_PARAPET, tileM = 3.5f)
    }

    /** True parabolic hydraulic ogee profile from sill lip (t=0) down to stilling basin flip-bucket (t=1). */
    fun ogeeChutePoint(t: Float): Pair<Float, Float> {
        val xStart = DAM_CREST_DOWNSTREAM_X - 0.4f
        val xEnd = DAM_TOE_X - 2.4f
        val yStart = SPILLWAY_SILL_Y
        val yEnd = BASIN_FLOOR_Y + 0.12f
        val x = xStart + (xEnd - xStart) * (t * 0.82f + t * t * 0.18f)
        val y = yStart * (1f - t * t * 0.88f - t * 0.12f) + yEnd * (t * t * 0.88f + t * 0.12f)
        return Pair(x, y)
    }

    // =========================================================================
    // 7. AUTHENTIC 213.36m CREST WALKWAY, CREAM PARAPET, RAILINGS & COLONIAL LAMPS
    // =========================================================================
    private fun buildCrestWalkwayRailingsAndLamps(out: MeshAcc) {
        val y = DAM_HEIGHT_M
        // Concrete overhanging cornice lip along downstream crest edge
        out.addBox(DAM_CREST_DOWNSTREAM_X - 0.48f, y - 0.55f, DAM_Z_SOUTH, DAM_CREST_DOWNSTREAM_X + 0.06f, y + 0.05f, DAM_Z_NORTH, PeechiDamAtlasBaker.LAYER_CREAM_PARAPET, PeechiDamAtlasBaker.LAYER_CREAM_PARAPET, tileM = 4.0f)

        // Classic Peechi Dam painted cream-white parapet walls along both crest sides (strictly on the wings;
        // piers & hoist bridge take over across spillway Z=97.9..152.1!)
        for ((z0, z1) in arrayOf(Pair(DAM_Z_SOUTH, SPILLWAY_Z_START), Pair(SPILLWAY_Z_END, DAM_Z_NORTH))) {
            // Downstream parapet + metal top rail
            out.addBox(DAM_CREST_DOWNSTREAM_X - 0.32f, y, z0, DAM_CREST_DOWNSTREAM_X + 0.08f, y + 0.88f, z1, PeechiDamAtlasBaker.LAYER_CREAM_PARAPET, PeechiDamAtlasBaker.LAYER_CREAM_PARAPET, tileM = 4.0f)
            out.addBox(DAM_CREST_DOWNSTREAM_X - 0.20f, y + 1.18f, z0, DAM_CREST_DOWNSTREAM_X - 0.04f, y + 1.28f, z1, PeechiDamAtlasBaker.LAYER_PAINTED_METAL, PeechiDamAtlasBaker.LAYER_PAINTED_METAL, 3.0f)
            // Upstream reservoir parapet + rail
            out.addBox(DAM_UPSTREAM_X - 0.38f, y, z0, DAM_UPSTREAM_X + 0.02f, y + 0.92f, z1, PeechiDamAtlasBaker.LAYER_CREAM_PARAPET, PeechiDamAtlasBaker.LAYER_CREAM_PARAPET, tileM = 4.0f)
            out.addBox(DAM_UPSTREAM_X - 0.26f, y + 1.20f, z0, DAM_UPSTREAM_X - 0.10f, y + 1.30f, z1, PeechiDamAtlasBaker.LAYER_PAINTED_METAL, PeechiDamAtlasBaker.LAYER_PAINTED_METAL, 3.0f)

            // Regular painted railing posts & iconic colonial globe lamp posts every 16 m
            var lz = z0 + 4.0f
            while (lz < z1 - 2.0f) {
                out.addBox(DAM_CREST_DOWNSTREAM_X - 0.20f, y + 0.88f, lz - 0.06f, DAM_CREST_DOWNSTREAM_X - 0.04f, y + 1.32f, lz + 0.06f, PeechiDamAtlasBaker.LAYER_PAINTED_METAL, PeechiDamAtlasBaker.LAYER_PAINTED_METAL, 1.0f)
                out.addBox(DAM_UPSTREAM_X - 0.26f, y + 0.92f, lz - 0.06f, DAM_UPSTREAM_X - 0.10f, y + 1.34f, lz + 0.06f, PeechiDamAtlasBaker.LAYER_PAINTED_METAL, PeechiDamAtlasBaker.LAYER_PAINTED_METAL, 1.0f)
                if (((lz - z0).toInt() % 16) == 4) {
                    out.addBox(DAM_CREST_DOWNSTREAM_X - 0.22f, y + 0.90f, lz - 0.11f, DAM_CREST_DOWNSTREAM_X + 0.02f, y + 4.95f, lz + 0.11f, PeechiDamAtlasBaker.LAYER_PAINTED_METAL, PeechiDamAtlasBaker.LAYER_PAINTED_METAL, 2.0f)
                    out.addBox(DAM_CREST_DOWNSTREAM_X - 0.42f, y + 4.95f, lz - 0.24f, DAM_CREST_DOWNSTREAM_X + 0.22f, y + 5.38f, lz + 0.24f, PeechiDamAtlasBaker.LAYER_CREAM_PARAPET, PeechiDamAtlasBaker.LAYER_CREAM_PARAPET, 1.0f, emissive = true)
                }
                lz += 4.0f
            }
        }
    }

    // =========================================================================
    // 8. STILLING BASIN, ENERGY BAFFLES, RETAINING WALLS & TAILRACE CHANNEL
    // =========================================================================
    private fun buildStillingBasinAndTailraceBanks(out: MeshAcc) {
        // Dark wet concrete stilling basin floor strictly East of promenade wall (X=3455..3466.6)
        out.addQuad(
            Vec3(BASIN_WEST_X, BASIN_FLOOR_Y, BASIN_Z_SOUTH), Vec3(BASIN_EAST_X, BASIN_FLOOR_Y, BASIN_Z_SOUTH),
            Vec3(BASIN_EAST_X, BASIN_FLOOR_Y, BASIN_Z_NORTH), Vec3(BASIN_WEST_X, BASIN_FLOOR_Y, BASIN_Z_NORTH),
            Vec3(0f, 1f, 0f), 0f, 0f, 3.0f, 14.0f,
            PeechiDamAtlasBaker.LAYER_WET_BASIN_CONCRETE, 0.85f
        )
        // Concrete promenade retaining wall separating bus deck (X=3454.5) from deep stilling basin
        out.addBox(3454.55f, -0.30f, 18.0f, 3455.35f, 0.40f, 232.0f, PeechiDamAtlasBaker.LAYER_SPILLWAY_CONCRETE, PeechiDamAtlasBaker.LAYER_MASONRY_DAMP_MOSS, tileM = 4.5f)
        // South end training wall closing stilling basin cleanly
        out.addBox(3454.5f, 0f, BASIN_Z_SOUTH - 1.2f, BASIN_EAST_X, 3.8f, BASIN_Z_SOUTH + 0.4f, PeechiDamAtlasBaker.LAYER_SPILLWAY_CONCRETE, PeechiDamAtlasBaker.LAYER_MASONRY_DAMP_MOSS, tileM = 4.0f)
        // Energy-dissipating concrete baffle blocks at toe of ogee chutes
        var bz = SPILLWAY_Z_START + 3.0f
        while (bz < SPILLWAY_Z_END - 2.0f) {
            out.addBox(3460.2f, BASIN_FLOOR_Y, bz - 0.9f, 3462.1f, BASIN_FLOOR_Y + 1.35f, bz + 0.9f, PeechiDamAtlasBaker.LAYER_WET_BASIN_CONCRETE, PeechiDamAtlasBaker.LAYER_WET_BASIN_CONCRETE, 2.0f)
            bz += 5.2f
        }
        // Subtle green grass embankment apron between South dam toe (Z=18..94) and compound east edge
        out.addQuad(
            Vec3(3454.6f, 0.02f, 18.0f), Vec3(3466.5f, 0.02f, 18.0f),
            Vec3(3466.5f, 0.02f, 93.0f), Vec3(3454.6f, 0.02f, 93.0f),
            Vec3(0f, 1f, 0f), 0f, 0f, 2.5f, 12.0f,
            PeechiDamAtlasBaker.LAYER_BOTANICAL_LAWN, 0.92f
        )
        // Weathered river boulder banks bordering North tailrace exit (strictly North of Z=179!)
        val boulderCoords = arrayOf(
            Triple(3452.0f, 188.0f, 2.2f), Triple(3444.0f, 196.0f, 2.8f),
            Triple(3428.0f, 212.0f, 2.5f), Triple(3461.5f, 206.0f, 3.0f),
            Triple(3459.0f, 232.0f, 3.2f), Triple(3405.0f, 224.0f, 2.6f),
            Triple(3446.0f, 266.0f, 3.5f), Triple(3378.0f, 240.0f, 2.8f)
        )
        for ((bx, bzPos, r) in boulderCoords) {
            out.addBox(bx - r, -0.2f, bzPos - r * 0.85f, bx + r, r * 0.58f, bzPos + r * 0.85f, PeechiDamAtlasBaker.LAYER_GRANITE_CLIFF, PeechiDamAtlasBaker.LAYER_GRANITE_CLIFF, tileM = 3.0f)
        }
    }

    // =========================================================================
    // 9. ASYMMETRIC WESTERN GHATS FORESTED HILLS & SHORELINE AROUND RESERVOIR
    // =========================================================================
    private fun buildReservoirHillsAndShoreline(out: MeshAcc) {
        val waterY = RESERVOIR_WATER_Y
        // East shore undulating Western Ghats ridge amphitheatre (X = 3990 .. 4190, Z = -240 .. 520)
        val eastPoints = arrayOf(
            floatArrayOf(3985f, -240f, 52f),
            floatArrayOf(4015f, -140f, 68f),
            floatArrayOf(3995f, -35f, 79f),
            floatArrayOf(4028f, 75f, 88f),
            floatArrayOf(4002f, 185f, 84f),
            floatArrayOf(4025f, 295f, 92f),
            floatArrayOf(3998f, 405f, 76f),
            floatArrayOf(4015f, 520f, 60f)
        )
        for (i in 0 until eastPoints.size - 1) {
            val a = eastPoints[i]; val b = eastPoints[i + 1]
            // Exposed warm laterite shoreline bank (Y = waterY - 1.5 .. waterY + 6.5m)
            out.addQuad(
                Vec3(a[0] - 58f, waterY - 1.5f, a[1]), Vec3(b[0] - 58f, waterY - 1.5f, b[1]),
                Vec3(b[0] - 30f, waterY + 6.5f, b[1]), Vec3(a[0] - 30f, waterY + 6.5f, a[1]),
                Vec3(-0.35f, 0.93f, 0f), 0f, 0f, 5.0f, 1.5f,
                PeechiDamAtlasBaker.LAYER_SHORELINE_SOIL, 0.96f
            )
            // Lower lush forested foothill slope
            out.addQuad(
                Vec3(a[0] - 30f, waterY + 6.5f, a[1]), Vec3(b[0] - 30f, waterY + 6.5f, b[1]),
                Vec3(b[0] + 45f, a[2] * 0.85f + 10f, b[1]), Vec3(a[0] + 45f, a[2] * 0.85f + 10f, a[1]),
                Vec3(-0.55f, 0.83f, 0f), 0f, 0f, 6.0f, 4.0f,
                PeechiDamAtlasBaker.LAYER_GHATS_FOREST, 0.94f
            )
            // Upper summit ridge
            out.addQuad(
                Vec3(a[0] + 45f, a[2] * 0.85f + 10f, a[1]), Vec3(b[0] + 45f, a[2] * 0.85f + 10f, b[1]),
                Vec3(b[0] + 150f, b[2] + 14f, b[1]), Vec3(a[0] + 150f, a[2] + 14f, a[1]),
                Vec3(-0.45f, 0.89f, 0f), 0f, 0f, 7.0f, 4.0f,
                PeechiDamAtlasBaker.LAYER_GHATS_FOREST, 0.88f
            )
        }

        // South & North flanking Western Ghats hillsides anchoring both dam abutments seamlessly!
        fun addFlankHill(zWater: Float, zCrest: Float, normalZ: Float, seedOff: Float) {
            val segs = 7
            val xStart = 3458.0f
            val xEnd = 4060.0f
            val step = (xEnd - xStart) / segs
            for (s in 0 until segs) {
                val x0 = xStart + s * step
                val x1 = x0 + step
                val h0 = 56f + sin(s * 1.15f + seedOff) * 14f + (s % 2) * 8f
                val h1 = 56f + sin((s + 1) * 1.15f + seedOff) * 14f + ((s + 1) % 2) * 8f
                val shoreY0 = if (x0 < DAM_UPSTREAM_X) 0.0f else waterY - 1.2f
                val shoreY1 = if (x1 < DAM_UPSTREAM_X) 0.0f else waterY - 1.2f
                // Exposed bank edge
                out.addQuad(
                    Vec3(x0, shoreY0, zWater), Vec3(x1, shoreY1, zWater),
                    Vec3(x1, max(shoreY1, waterY + 4.5f), zWater - normalZ * 26f),
                    Vec3(x0, max(shoreY0, waterY + 4.5f), zWater - normalZ * 26f),
                    Vec3(0f, 0.86f, normalZ * 0.5f), 0f, 0f, 4.0f, 1.5f,
                    PeechiDamAtlasBaker.LAYER_SHORELINE_SOIL, 0.94f
                )
                // Forested mountain flank rising smoothly behind abutment
                out.addQuad(
                    Vec3(x0, max(shoreY0, waterY + 4.5f), zWater - normalZ * 26f),
                    Vec3(x1, max(shoreY1, waterY + 4.5f), zWater - normalZ * 26f),
                    Vec3(x1, h1, zCrest), Vec3(x0, h0, zCrest),
                    Vec3(0f, 0.82f, normalZ * 0.56f), 0f, 0f, 5.0f, 3.8f,
                    PeechiDamAtlasBaker.LAYER_GHATS_FOREST, 0.91f
                )
            }
        }
        // South shore hill (faces +Z across reservoir)
        addFlankHill(zWater = -28.0f, zCrest = -215.0f, normalZ = 1.0f, seedOff = 0.4f)
        // North shore hill (faces -Z across reservoir)
        addFlankHill(zWater = 278.0f, zCrest = 485.0f, normalZ = -1.0f, seedOff = 2.1f)
    }

    // =========================================================================
    // 10. DYNAMIC 4-GATE OGEE SPILLWAY WATER CASCADES & RISING SPRAY MIST
    //     Reuses ThrissurGlWorldRenderer's animated flowing water shader (`waterProg`)!
    // =========================================================================
    private fun buildSpillwayCascadesAndMist(cascade: WaterAcc, mist: WaterAcc) {
        val vSegs = 14
        val uSegs = 6

        for (g in 0 until SPILLWAY_GATE_COUNT) {
            val (gz0, gz1) = spillwayGateSpanZ(g)
            val widthM = gz1 - gz0
            val intensity = if (g == 1 || g == 2) 1.0f else 0.78f

            fun cascadePoint(t: Float): Pair<Float, Float> {
                val (cx, cy) = ogeeChutePoint(t)
                // Lift water sheet cleanly slightly outward above concrete chute so ZERO z-fighting!
                val jetLift = sin(t * PI.toFloat()) * 0.85f + 0.22f
                return Pair(cx - jetLift, cy + 0.28f)
            }

            fun cascadeNormal(t: Float): Vec3 {
                val a = cascadePoint((t - 0.02f).coerceAtLeast(0f))
                val b = cascadePoint((t + 0.02f).coerceAtMost(1f))
                val dx = b.first - a.first
                val dy = b.second - a.second
                val len = hypot(dx, dy).coerceAtLeast(1e-4f)
                return Vec3(dy / len, -dx / len, 0f)
            }

            for (iv in 0 until vSegs) {
                val t0 = iv.toFloat() / vSegs
                val t1 = (iv + 1).toFloat() / vSegs
                val (x0, y0) = cascadePoint(t0)
                val (x1, y1) = cascadePoint(t1)
                val n0 = cascadeNormal(t0)
                val n1 = cascadeNormal(t1)
                for (iu in 0 until uSegs) {
                    val s0 = iu.toFloat() / uSegs
                    val s1 = (iu + 1).toFloat() / uSegs
                    val zA = gz0 + s0 * widthM
                    val zB = gz0 + s1 * widthM
                    val edgeA = if (iu == 0) 0.76f else 1.0f
                    val edgeB = if (iu == uSegs - 1) 0.76f else 1.0f
                    cascade.addQuad(
                        Vec3(x0, y0, zA), n0, s0 * widthM, t0, intensity * edgeA,
                        Vec3(x0, y0, zB), n0, s1 * widthM, t0, intensity * edgeB,
                        Vec3(x1, y1, zB), n1, s1 * widthM, t1, intensity * edgeB,
                        Vec3(x1, y1, zA), n1, s0 * widthM, t1, intensity * edgeA,
                        ThrissurAnimatedWaterBuilder.TYPE_WATERFALL_CASCADE
                    )
                }
            }

            // Rising translucent spray mist plumes at the plunge toe of every spillway bay
            val (toeX, toeY) = cascadePoint(1.0f)
            val mNorm = Vec3(-1f, 0.22f, 0f)
            for (layer in 0..1) {
                val ox = toeX - layer * 1.15f
                val h = if (g == 1 || g == 2) 5.8f else 4.2f
                val str = (if (g == 1 || g == 2) 0.92f else 0.65f) * (if (layer == 0) 1.0f else 0.72f)
                mist.addQuad(
                    Vec3(ox, toeY, gz0 - 0.5f), mNorm, 0f, 0f, str,
                    Vec3(ox, toeY, gz1 + 0.5f), mNorm, 1f, 0f, str,
                    Vec3(ox - 0.9f, toeY + h, gz1 + 0.5f), mNorm, 1f, 1f, str,
                    Vec3(ox - 0.9f, toeY + h, gz0 - 0.5f), mNorm, 0f, 1f, str,
                    ThrissurAnimatedWaterBuilder.TYPE_SPRAY_MIST
                )
            }
        }
    }

    // =========================================================================
    // 11. SOLID COLLISION GEOMETRY (ZERO INVISIBLE BARRIERS ON DRIVING LANES!)
    // =========================================================================
    fun appendPeechiColliders(
        buildingObbs: MutableList<ObbObstacleInput>,
        signPostCircles: MutableList<CircleObstacleInput>,
        barrierSegments: MutableList<RoadsideBarrierInput>
    ) {
        // West perimeter walls split strictly OUTSIDE 12m Entry (Z=92..104) & Exit (Z=146..158) openings
        barrierSegments.add(RoadsideBarrierInput(COMPOUND_WEST_X, COMPOUND_SOUTH_Z, COMPOUND_WEST_X, ENTRY_GATE_Z - GATE_HALF_CLEAR - 0.8f, 0.45f, "Peechi Compound Wall", ImpactMaterial.STONE_WALL))
        barrierSegments.add(RoadsideBarrierInput(COMPOUND_WEST_X, ENTRY_GATE_Z + GATE_HALF_CLEAR + 0.8f, COMPOUND_WEST_X, EXIT_GATE_Z - GATE_HALF_CLEAR - 0.8f, 0.45f, "Peechi Compound Wall", ImpactMaterial.STONE_WALL))
        barrierSegments.add(RoadsideBarrierInput(COMPOUND_WEST_X, EXIT_GATE_Z + GATE_HALF_CLEAR + 0.8f, COMPOUND_WEST_X, COMPOUND_NORTH_Z, 0.45f, "Peechi Compound Wall", ImpactMaterial.STONE_WALL))
        // South & North compound walls
        barrierSegments.add(RoadsideBarrierInput(COMPOUND_WEST_X, COMPOUND_SOUTH_Z, COMPOUND_EAST_X, COMPOUND_SOUTH_Z, 0.45f, "Peechi Compound Wall", ImpactMaterial.STONE_WALL))
        barrierSegments.add(RoadsideBarrierInput(COMPOUND_WEST_X, COMPOUND_NORTH_Z, COMPOUND_EAST_X, COMPOUND_NORTH_Z, 0.45f, "Peechi Compound Wall", ImpactMaterial.STONE_WALL))
        // East viewpoint balustrade protecting bus from driving into the spillway stilling basin!
        barrierSegments.add(RoadsideBarrierInput(3454.1f, COMPOUND_SOUTH_Z, 3454.1f, COMPOUND_NORTH_Z, 0.55f, "Peechi Dam Viewpoint Wall", ImpactMaterial.STONE_WALL))

        // Gate portal pillars (strictly outside 12m clear openings!)
        for (gz in floatArrayOf(ENTRY_GATE_Z, EXIT_GATE_Z)) {
            signPostCircles.add(CircleObstacleInput(COMPOUND_WEST_X, gz - GATE_HALF_CLEAR - 0.85f, 1.05f, ImpactMaterial.STONE_WALL, "Peechi Gate Pillar"))
            signPostCircles.add(CircleObstacleInput(COMPOUND_WEST_X, gz + GATE_HALF_CLEAR + 0.85f, 1.05f, ImpactMaterial.STONE_WALL, "Peechi Gate Pillar"))
        }

        // Welcome monument plinth (strictly between Entry & Exit gates)
        buildingObbs.add(ObbObstacleInput(3410.2f, 125.0f, 1f, 0f, 1.6f, 6.2f, ImpactMaterial.STONE_WALL, "Peechi Dam Welcome Monument"))

        // Central loop island & DTPC Reception Pavilion (leaves 20m clear East boulevard + Entry/Exit lanes!)
        buildingObbs.add(ObbObstacleInput(3419.6f, 125.0f, 1f, 0f, 5.2f, 13.0f, ImpactMaterial.CONCRETE_BUILDING, "Peechi Dam Tourist Pavilion"))

        // Wildlife Sanctuary Check-Post pillars & guard booth (strictly outside 14.5m SH 51 carriageway!)
        val lx = CHECKPOST_X - CHECKPOST_RX * 10.6f; val lz = CHECKPOST_Z - CHECKPOST_RZ * 10.6f
        val rx = CHECKPOST_X + CHECKPOST_RX * 10.6f; val rz = CHECKPOST_Z + CHECKPOST_RZ * 10.6f
        signPostCircles.add(CircleObstacleInput(lx, lz, 0.95f, ImpactMaterial.STONE_WALL, "Wildlife Check-Post Pillar"))
        signPostCircles.add(CircleObstacleInput(rx, rz, 0.95f, ImpactMaterial.STONE_WALL, "Wildlife Check-Post Pillar"))
        val bx = CHECKPOST_X + CHECKPOST_RX * 14.2f; val bz = CHECKPOST_Z + CHECKPOST_RZ * 14.2f
        buildingObbs.add(ObbObstacleInput(bx, bz, CHECKPOST_TX, CHECKPOST_TZ, 2.2f, 2.0f, ImpactMaterial.CONCRETE_BUILDING, "Forest Guard Booth"))
    }
}
