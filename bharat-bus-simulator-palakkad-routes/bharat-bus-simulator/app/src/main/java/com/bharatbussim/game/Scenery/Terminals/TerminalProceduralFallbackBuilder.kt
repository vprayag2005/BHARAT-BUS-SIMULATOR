package com.bharatbussim.game.scenery.terminals

import com.bharatbussim.game.scenery.SceneryAtlasGroup
import com.bharatbussim.game.scenery.SceneryMatFlags
import com.bharatbussim.game.scenery.SceneryMeshLod
import com.bharatbussim.game.scenery.SceneryModelAsset
import com.bharatbussim.game.scenery.buildings.BuildingAtlasLayers
import com.bharatbussim.game.model.BusTerminalSpec
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * Pure-Kotlin procedural fallback generator for all 29 Kerala bus stand models
 * (`*_apron_v2`, `*_platform_v2`, `*_shops_v2`, `*_compound_wall_v2`, `term_stand_street_light_v2`)
 * matching `tools/blender/build_kerala_bus_stands.py` (`KBS1`).
 *
 * Used automatically whenever `assets/kerala_bus_stands.bin` is corrupted or unavailable so all
 * 7 Kerala bus terminals always render with full 10-bay aprons, covered platforms, shops, walls,
 * open entry/exit gates, and lighting.
 */
internal object TerminalProceduralFallbackBuilder {

    private data class GateCfg(val side: Char, val pos: Float, val overhead: Boolean)

    private data class StandCfg(
        val prefix: String,
        val centerX: Float,
        val centerZ: Float,
        val plotMinX: Float,
        val plotMaxX: Float,
        val plotMinZ: Float,
        val plotMaxZ: Float,
        val wallLayer: Int,
        val roofStyle: String,
        val roofTint: Triple<Float, Float, Float>,
        val steelTint: Triple<Float, Float, Float>,
        val trimTint: Triple<Float, Float, Float>,
        val standYaw: Float,
        val bayCenterX: Float,
        val bayCenterZ: Float,
        val bayPitch: Float,
        val baySawtooth: Float,
        val shopCount: Int,
        val gates: List<GateCfg>,
        val islands: List<FloatArray>,
        val arrows: List<FloatArray>
    )

    private val NO_TINT = Triple(1f, 1f, 1f)

    private val STAND_CONFIGS = listOf(
        StandCfg(
            prefix = "term_sakthan",
            centerX = 1.0f, centerZ = -175.0f,
            plotMinX = -42.0f, plotMaxX = 44.0f, plotMinZ = -214.0f, plotMaxZ = -136.0f,
            wallLayer = BuildingAtlasLayers.TERM_WALL_CREAM_1K,
            roofStyle = "cantilever_truss",
            roofTint = Triple(0.76f, 0.82f, 0.90f),
            steelTint = Triple(0.78f, 0.81f, 0.85f),
            trimTint = Triple(0.78f, 0.81f, 0.85f),
            standYaw = 0.0f,
            bayCenterX = -1.75f, bayCenterZ = -181.5f,
            bayPitch = 4.0f, baySawtooth = 0.0f,
            shopCount = 5,
            gates = listOf(GateCfg('N', 7.0f, true), GateCfg('S', 26.5f, false)),
            islands = listOf(
                floatArrayOf(20.6f, 22.4f, -211.0f, -174.0f),
                floatArrayOf(12.6f, 14.6f, -154.0f, -138.0f)
            ),
            arrows = listOf(
                floatArrayOf(7.0f, -148.0f, PI.toFloat()),
                floatArrayOf(-8.0f, -156.0f, (PI * 0.5).toFloat()),
                floatArrayOf(6.0f, -165.0f, (-PI * 0.5).toFloat()),
                floatArrayOf(26.5f, -180.0f, PI.toFloat()),
                floatArrayOf(26.5f, -200.0f, PI.toFloat())
            )
        ),
        StandCfg(
            prefix = "term_vadakke",
            centerX = -36.0f, centerZ = 244.0f,
            plotMinX = -84.0f, plotMaxX = 12.0f, plotMinZ = 200.0f, plotMaxZ = 288.0f,
            wallLayer = BuildingAtlasLayers.TERM_WALL_OCHRE_1K,
            roofStyle = "cantilever_sweep",
            roofTint = Triple(0.72f, 0.62f, 0.56f),
            steelTint = Triple(0.76f, 0.78f, 0.80f),
            trimTint = Triple(0.86f, 0.72f, 0.56f),
            standYaw = PI.toFloat(),
            bayCenterX = -38.0f, bayCenterZ = 233.5f,
            bayPitch = 4.0f, baySawtooth = 0.24f,
            shopCount = 5,
            gates = listOf(GateCfg('S', -21.5f, true), GateCfg('S', -47.5f, false)),
            islands = listOf(
                floatArrayOf(-35.5f, -33.5f, 202.0f, 217.5f),
                floatArrayOf(-15.5f, -13.5f, 202.0f, 215.0f)
            ),
            arrows = listOf(
                floatArrayOf(-21.5f, 210.0f, 0.0f),
                floatArrayOf(-28.0f, 219.0f, (PI * 0.5).toFloat()),
                floatArrayOf(-47.5f, 218.0f, PI.toFloat()),
                floatArrayOf(-47.5f, 209.0f, PI.toFloat())
            )
        ),
        StandCfg(
            prefix = "term_guruvayur",
            centerX = -2731.0f, centerZ = 1324.0f,
            plotMinX = -2796.0f, plotMaxX = -2666.0f, plotMinZ = 1278.0f, plotMaxZ = 1370.0f,
            wallLayer = BuildingAtlasLayers.TERM_WALL_CREAM_1K,
            roofStyle = "pitched_gable",
            roofTint = Triple(0.76f, 0.58f, 0.46f),
            steelTint = Triple(0.76f, 0.74f, 0.70f),
            trimTint = Triple(0.88f, 0.74f, 0.52f),
            standYaw = PI.toFloat(),
            bayCenterX = -2731.0f, bayCenterZ = 1325.5f,
            bayPitch = 4.0f, baySawtooth = 0.0f,
            shopCount = 6,
            gates = listOf(GateCfg('S', -2688.0f, true), GateCfg('S', -2776.0f, false)),
            islands = listOf(
                floatArrayOf(-2733.0f, -2731.0f, 1280.0f, 1296.0f),
                floatArrayOf(-2695.0f, -2693.0f, 1280.0f, 1296.0f)
            ),
            arrows = listOf(
                floatArrayOf(-2688.0f, 1290.0f, 0.0f),
                floatArrayOf(-2710.0f, 1306.0f, (PI * 0.5).toFloat()),
                floatArrayOf(-2776.0f, 1304.0f, PI.toFloat()),
                floatArrayOf(-2776.0f, 1288.0f, PI.toFloat())
            )
        ),
        StandCfg(
            prefix = "term_chalakudy",
            centerX = 2675.0f, centerZ = -5331.0f,
            plotMinX = 2620.0f, plotMaxX = 2730.0f, plotMinZ = -5390.0f, plotMaxZ = -5272.0f,
            wallLayer = BuildingAtlasLayers.TERM_WALL_GREEN_1K,
            roofStyle = "clerestory_portal",
            roofTint = Triple(0.85f, 0.88f, 0.86f),
            steelTint = Triple(0.80f, 0.82f, 0.82f),
            trimTint = Triple(0.72f, 0.80f, 0.74f),
            standYaw = (PI * 0.5).toFloat(),
            bayCenterX = 2673.5f, bayCenterZ = -5331.0f,
            bayPitch = 4.0f, baySawtooth = 0.0f,
            shopCount = 5,
            gates = listOf(GateCfg('W', -5294.0f, true), GateCfg('W', -5368.0f, false)),
            islands = listOf(
                floatArrayOf(2623.0f, 2644.0f, -5332.0f, -5330.0f),
                floatArrayOf(2623.0f, 2639.0f, -5301.0f, -5299.0f)
            ),
            arrows = listOf(
                floatArrayOf(2632.0f, -5294.0f, (-PI * 0.5).toFloat()),
                floatArrayOf(2652.0f, -5310.0f, PI.toFloat()),
                floatArrayOf(2644.0f, -5368.0f, (PI * 0.5).toFloat()),
                floatArrayOf(2628.0f, -5368.0f, (PI * 0.5).toFloat())
            )
        ),
        StandCfg(
            prefix = "term_chavakkad",
            centerX = -4301.0f, centerZ = 940.0f,
            plotMinX = -4362.0f, plotMaxX = -4240.0f, plotMinZ = 898.0f, plotMaxZ = 982.0f,
            wallLayer = BuildingAtlasLayers.TERM_WALL_BLUEGREY_1K,
            roofStyle = "arched_vault",
            roofTint = Triple(0.80f, 0.86f, 0.90f),
            steelTint = Triple(0.82f, 0.84f, 0.86f),
            trimTint = Triple(0.72f, 0.82f, 0.92f),
            standYaw = PI.toFloat(),
            bayCenterX = -4301.0f, bayCenterZ = 941.5f,
            bayPitch = 4.0f, baySawtooth = 0.0f,
            shopCount = 4,
            gates = listOf(GateCfg('S', -4340.0f, true), GateCfg('S', -4262.9f, false)),
            islands = listOf(
                floatArrayOf(-4302.5f, -4300.5f, 900.0f, 916.0f),
                floatArrayOf(-4333.5f, -4331.5f, 900.0f, 915.0f)
            ),
            arrows = listOf(
                floatArrayOf(-4340.0f, 910.0f, 0.0f),
                floatArrayOf(-4322.0f, 922.0f, (-PI * 0.5).toFloat()),
                floatArrayOf(-4262.9f, 918.0f, PI.toFloat()),
                floatArrayOf(-4262.9f, 907.0f, PI.toFloat())
            )
        ),
        StandCfg(
            prefix = "term_triprayar",
            centerX = -2144.0f, centerZ = -2461.0f,
            plotMinX = -2194.0f, plotMaxX = -2094.0f, plotMinZ = -2514.0f, plotMaxZ = -2408.0f,
            wallLayer = BuildingAtlasLayers.TERM_WALL_CREAM_1K,
            roofStyle = "monoslope_shed",
            roofTint = Triple(0.78f, 0.62f, 0.54f),
            steelTint = Triple(0.76f, 0.74f, 0.72f),
            trimTint = Triple(0.82f, 0.66f, 0.54f),
            standYaw = (PI * 0.5).toFloat(),
            bayCenterX = -2144.5f, bayCenterZ = -2461.0f,
            bayPitch = 4.0f, baySawtooth = 0.22f,
            shopCount = 4,
            gates = listOf(GateCfg('W', -2424.0f, true), GateCfg('W', -2498.0f, false)),
            islands = listOf(
                floatArrayOf(-2191.0f, -2172.0f, -2462.0f, -2460.0f),
                floatArrayOf(-2191.0f, -2176.0f, -2431.0f, -2429.0f)
            ),
            arrows = listOf(
                floatArrayOf(-2182.0f, -2424.0f, (-PI * 0.5).toFloat()),
                floatArrayOf(-2162.0f, -2442.0f, PI.toFloat()),
                floatArrayOf(-2170.0f, -2498.0f, (PI * 0.5).toFloat()),
                floatArrayOf(-2184.0f, -2498.0f, (PI * 0.5).toFloat())
            )
        ),
        StandCfg(
            prefix = "term_shoranur",
            centerX = 173.0f, centerZ = 3075.0f,
            plotMinX = 120.0f, plotMaxX = 226.0f, plotMinZ = 3018.0f, plotMaxZ = 3132.0f,
            wallLayer = BuildingAtlasLayers.TERM_WALL_BLUEGREY_1K,
            roofStyle = "butterfly_v",
            roofTint = Triple(0.72f, 0.76f, 0.80f),
            steelTint = Triple(0.78f, 0.80f, 0.84f),
            trimTint = Triple(0.88f, 0.80f, 0.54f),
            standYaw = (PI * 0.5).toFloat(),
            bayCenterX = 169.5f, bayCenterZ = 3075.0f,
            bayPitch = 4.0f, baySawtooth = 0.0f,
            shopCount = 5,
            gates = listOf(GateCfg('W', 3044.0f, true), GateCfg('W', 3106.0f, false)),
            islands = listOf(
                floatArrayOf(123.0f, 144.0f, 3074.0f, 3076.0f),
                floatArrayOf(123.0f, 139.0f, 3050.5f, 3052.5f)
            ),
            arrows = listOf(
                floatArrayOf(132.0f, 3044.0f, (-PI * 0.5).toFloat()),
                floatArrayOf(152.0f, 3060.0f, PI.toFloat()),
                floatArrayOf(144.0f, 3106.0f, (PI * 0.5).toFloat()),
                floatArrayOf(129.0f, 3106.0f, (PI * 0.5).toFloat())
            )
        )
    )

    private class StandPart(val modelId: String) {
        private var verts = FloatArray(1024 * 10)
        private var vCount = 0
        private var indices = ShortArray(1536)
        private var iCount = 0
        private var minX = Float.POSITIVE_INFINITY
        private var maxX = Float.NEGATIVE_INFINITY
        private var minY = Float.POSITIVE_INFINITY
        private var maxY = Float.NEGATIVE_INFINITY
        private var minZ = Float.POSITIVE_INFINITY
        private var maxZ = Float.NEGATIVE_INFINITY

        private fun hasTint(tint: Triple<Float, Float, Float>): Boolean =
            abs(tint.first - 1f) > 0.02f || abs(tint.second - 1f) > 0.02f || abs(tint.third - 1f) > 0.02f

        fun addVertex(
            px: Float, py: Float, pz: Float,
            nx: Float, ny: Float, nz: Float,
            u: Float, v: Float,
            layer: Int,
            flags: Int = SceneryMatFlags.OPAQUE_MATTE,
            ao: Float = 1f,
            tint: Triple<Float, Float, Float> = NO_TINT
        ): Int {
            if (vCount >= 65000) return vCount - 1
            val need = (vCount + 1) * 10
            if (need > verts.size) verts = verts.copyOf(max(verts.size * 2, need + 1024))
            val nl = sqrt(nx * nx + ny * ny + nz * nz)
            val ux = if (nl < 1e-5f) 0f else nx / nl
            val uy = if (nl < 1e-5f) 1f else ny / nl
            val uz = if (nl < 1e-5f) 0f else nz / nl
            val b = vCount * 10
            verts[b] = px; verts[b + 1] = py; verts[b + 2] = pz
            verts[b + 3] = ux; verts[b + 4] = uy; verts[b + 5] = uz
            verts[b + 6] = u; verts[b + 7] = v
            verts[b + 8] = SceneryMatFlags.packMat(layer, flags)
            verts[b + 9] = if (hasTint(tint)) {
                SceneryMatFlags.packAoWindWithStaticTint(ao, tint.first, tint.second, tint.third)
            } else {
                SceneryMatFlags.packAoWind(ao, 0f)
            }
            if (px < minX) minX = px; if (px > maxX) maxX = px
            if (py < minY) minY = py; if (py > maxY) maxY = py
            if (pz < minZ) minZ = pz; if (pz > maxZ) maxZ = pz
            return vCount++
        }

        private fun pushTri(a: Int, b: Int, c: Int) {
            if (iCount + 3 > indices.size) indices = indices.copyOf(max(indices.size * 2, iCount + 1024))
            indices[iCount++] = a.toShort()
            indices[iCount++] = b.toShort()
            indices[iCount++] = c.toShort()
        }

        fun addQuad(
            x0: Float, y0: Float, z0: Float, u0: Float, v0: Float, ao0: Float,
            x1: Float, y1: Float, z1: Float, u1: Float, v1: Float, ao1: Float,
            x2: Float, y2: Float, z2: Float, u2: Float, v2: Float, ao2: Float,
            x3: Float, y3: Float, z3: Float, u3: Float, v3: Float, ao3: Float,
            nx: Float, ny: Float, nz: Float,
            layer: Int, flags: Int, tint: Triple<Float, Float, Float> = NO_TINT
        ) {
            val i0 = addVertex(x0, y0, z0, nx, ny, nz, u0, v0, layer, flags, ao0, tint)
            val i1 = addVertex(x1, y1, z1, nx, ny, nz, u1, v1, layer, flags, ao1, tint)
            val i2 = addVertex(x2, y2, z2, nx, ny, nz, u2, v2, layer, flags, ao2, tint)
            val i3 = addVertex(x3, y3, z3, nx, ny, nz, u3, v3, layer, flags, ao3, tint)
            val ax = x1 - x0; val ay = y1 - y0; val az = z1 - z0
            val bx = x2 - x0; val by = y2 - y0; val bz = z2 - z0
            val cx = ay * bz - az * by
            val cy = az * bx - ax * bz
            val cz = ax * by - ay * bx
            if (cx * nx + cy * ny + cz * nz >= 0f) {
                pushTri(i0, i1, i2)
                pushTri(i0, i2, i3)
            } else {
                pushTri(i0, i2, i1)
                pushTri(i0, i3, i2)
            }
        }

        fun addAutoQuad(
            x0: Float, y0: Float, z0: Float, u0: Float, v0: Float, ao0: Float,
            x1: Float, y1: Float, z1: Float, u1: Float, v1: Float, ao1: Float,
            x2: Float, y2: Float, z2: Float, u2: Float, v2: Float, ao2: Float,
            x3: Float, y3: Float, z3: Float, u3: Float, v3: Float, ao3: Float,
            layer: Int, flags: Int, tint: Triple<Float, Float, Float> = NO_TINT
        ) {
            val ax = x2 - x0; val ay = y2 - y0; val az = z2 - z0
            val bx = x1 - x0; val by = y1 - y0; val bz = z1 - z0
            addQuad(
                x0, y0, z0, u0, v0, ao0,
                x1, y1, z1, u1, v1, ao1,
                x2, y2, z2, u2, v2, ao2,
                x3, y3, z3, u3, v3, ao3,
                ay * bz - az * by, az * bx - ax * bz, ax * by - ay * bx,
                layer, flags, tint
            )
        }

        fun addBox(
            x0: Float, y0: Float, z0: Float, x1: Float, y1: Float, z1: Float,
            matFront: Int, matBack: Int = matFront, matLeft: Int = matFront, matRight: Int = matFront, matTop: Int = matFront,
            flags: Int = SceneryMatFlags.OPAQUE_MATTE,
            uFront: Float = 1f, vFront: Float = 1f,
            uSide: Float = 1f, vSide: Float = 1f,
            uTop: Float = 1f, vTop: Float = 1f,
            aoBot: Float = 0.76f, aoTop: Float = 1.0f,
            tint: Triple<Float, Float, Float> = NO_TINT
        ) {
            val mnx = min(x0, x1); val mxx = max(x0, x1)
            val mny = min(y0, y1); val mxy = max(y0, y1)
            val mnz = min(z0, z1); val mxz = max(z0, z1)
            addQuad(mnx, mny, mnz, 0f, vFront, aoBot, mxx, mny, mnz, uFront, vFront, aoBot, mxx, mxy, mnz, uFront, 0f, aoTop, mnx, mxy, mnz, 0f, 0f, aoTop, 0f, 0f, -1f, matFront, flags, tint)
            addQuad(mxx, mny, mxz, 0f, vFront, aoBot, mnx, mny, mxz, uFront, vFront, aoBot, mnx, mxy, mxz, uFront, 0f, aoTop, mxx, mxy, mxz, 0f, 0f, aoTop, 0f, 0f, 1f, matBack, flags, tint)
            addQuad(mnx, mny, mxz, 0f, vSide, aoBot, mnx, mny, mnz, uSide, vSide, aoBot, mnx, mxy, mnz, uSide, 0f, aoTop, mnx, mxy, mxz, 0f, 0f, aoTop, -1f, 0f, 0f, matLeft, flags, tint)
            addQuad(mxx, mny, mnz, 0f, vSide, aoBot, mxx, mny, mxz, uSide, vSide, aoBot, mxx, mxy, mxz, uSide, 0f, aoTop, mxx, mxy, mnz, 0f, 0f, aoTop, 1f, 0f, 0f, matRight, flags, tint)
            addQuad(mnx, mxy, mnz, 0f, 0f, aoTop, mxx, mxy, mnz, uTop, 0f, aoTop, mxx, mxy, mxz, uTop, vTop, aoTop, mnx, mxy, mxz, 0f, vTop, aoTop, 0f, 1f, 0f, matTop, flags, tint)
        }

        fun addRotatedBoxXz(
            cx: Float, y0: Float, cz: Float, hx: Float, y1: Float, hz: Float, yaw: Float,
            layer: Int, flags: Int = SceneryMatFlags.OPAQUE_MATTE,
            us: Float = 1f, vs: Float = 1f, aoBot: Float = 0.78f, aoTop: Float = 1f,
            tint: Triple<Float, Float, Float> = NO_TINT
        ) {
            val c = cos(yaw); val s = sin(yaw)
            val x00 = cx + (-hx) * c - (-hz) * s; val z00 = cz + (-hx) * s + (-hz) * c
            val x10 = cx + hx * c - (-hz) * s; val z10 = cz + hx * s + (-hz) * c
            val x11 = cx + hx * c - hz * s; val z11 = cz + hx * s + hz * c
            val x01 = cx + (-hx) * c - hz * s; val z01 = cz + (-hx) * s + hz * c
            addAutoQuad(x00, y0, z00, 0f, vs, aoBot, x10, y0, z10, us, vs, aoBot, x10, y1, z10, us, 0f, aoTop, x00, y1, z00, 0f, 0f, aoTop, layer, flags, tint)
            addAutoQuad(x11, y0, z11, 0f, vs, aoBot, x01, y0, z01, us, vs, aoBot, x01, y1, z01, us, 0f, aoTop, x11, y1, z11, 0f, 0f, aoTop, layer, flags, tint)
            addAutoQuad(x01, y0, z01, 0f, vs, aoBot, x00, y0, z00, us, vs, aoBot, x00, y1, z00, us, 0f, aoTop, x01, y1, z01, 0f, 0f, aoTop, layer, flags, tint)
            addAutoQuad(x10, y0, z10, 0f, vs, aoBot, x11, y0, z11, us, vs, aoBot, x11, y1, z11, us, 0f, aoTop, x10, y1, z10, 0f, 0f, aoTop, layer, flags, tint)
            addAutoQuad(x00, y1, z00, 0f, 0f, aoTop, x10, y1, z10, us, 0f, aoTop, x11, y1, z11, us, vs, aoTop, x01, y1, z01, 0f, vs, aoTop, layer, flags, tint)
        }

        fun addGroundQuadXz(
            cx: Float, y: Float, cz: Float, hx: Float, hz: Float,
            u0: Float, v0: Float, u1: Float, v1: Float,
            layer: Int, yaw: Float = 0f, ao: Float = 0.96f
        ) {
            val c = cos(yaw); val s = sin(yaw)
            val x0 = cx + (-hx) * c - (-hz) * s; val z0 = cz + (-hx) * s + (-hz) * c
            val x1 = cx + hx * c - (-hz) * s; val z1 = cz + hx * s + (-hz) * c
            val x2 = cx + hx * c - hz * s; val z2 = cz + hx * s + hz * c
            val x3 = cx + (-hx) * c - hz * s; val z3 = cz + (-hx) * s + hz * c
            addQuad(
                x0, y, z0, u0, v1, ao,
                x1, y, z1, u1, v1, ao,
                x2, y, z2, u1, v0, ao,
                x3, y, z3, u0, v0, ao,
                0f, 1f, 0f, layer, SceneryMatFlags.ROUGH_RELIEF
            )
        }

        fun addBeam(
            x0: Float, y0: Float, z0: Float, x1: Float, y1: Float, z1: Float,
            radius: Float, layer: Int, flags: Int = SceneryMatFlags.GLOSSY_METAL,
            tint: Triple<Float, Float, Float> = NO_TINT
        ) {
            val dx = x1 - x0; val dy = y1 - y0; val dz = z1 - z0
            val len = sqrt(dx * dx + dy * dy + dz * dz)
            if (len < 1e-4f) return
            val tx = dx / len; val ty = dy / len; val tz = dz / len
            val refX = if (abs(ty) < 0.92f) 0f else 1f
            val refY = if (abs(ty) < 0.92f) 1f else 0f
            var ux = refY * tz
            var uy = -refX * tz
            var uz = refX * ty - refY * tx
            val ul = sqrt(ux * ux + uy * uy + uz * uz).coerceAtLeast(1e-4f)
            ux = ux / ul * radius; uy = uy / ul * radius; uz = uz / ul * radius
            val vx = ty * uz - tz * uy; val vy = tz * ux - tx * uz; val vz = tx * uy - ty * ux
            val vMax = max(1f, len)
            val a0x = x0 - ux - vx; val a0y = y0 - uy - vy; val a0z = z0 - uz - vz
            val a1x = x0 + ux - vx; val a1y = y0 + uy - vy; val a1z = z0 + uz - vz
            val a2x = x0 + ux + vx; val a2y = y0 + uy + vy; val a2z = z0 + uz + vz
            val a3x = x0 - ux + vx; val a3y = y0 - uy + vy; val a3z = z0 - uz + vz
            val b0x = x1 - ux - vx; val b0y = y1 - uy - vy; val b0z = z1 - uz - vz
            val b1x = x1 + ux - vx; val b1y = y1 + uy - vy; val b1z = z1 + uz - vz
            val b2x = x1 + ux + vx; val b2y = y1 + uy + vy; val b2z = z1 + uz + vz
            val b3x = x1 - ux + vx; val b3y = y1 - uy + vy; val b3z = z1 - uz + vz
            addAutoQuad(a0x, a0y, a0z, 0f, 0f, 0.85f, a1x, a1y, a1z, 1f, 0f, 0.85f, b1x, b1y, b1z, 1f, vMax, 0.85f, b0x, b0y, b0z, 0f, vMax, 0.85f, layer, flags, tint)
            addAutoQuad(a1x, a1y, a1z, 0f, 0f, 0.85f, a2x, a2y, a2z, 1f, 0f, 0.85f, b2x, b2y, b2z, 1f, vMax, 0.85f, b1x, b1y, b1z, 0f, vMax, 0.85f, layer, flags, tint)
            addAutoQuad(a2x, a2y, a2z, 0f, 0f, 0.85f, a3x, a3y, a3z, 1f, 0f, 0.85f, b3x, b3y, b3z, 1f, vMax, 0.85f, b2x, b2y, b2z, 0f, vMax, 0.85f, layer, flags, tint)
            addAutoQuad(a3x, a3y, a3z, 0f, 0f, 0.85f, a0x, a0y, a0z, 1f, 0f, 0.85f, b0x, b0y, b0z, 1f, vMax, 0.85f, b3x, b3y, b3z, 0f, vMax, 0.85f, layer, flags, tint)
        }

        fun rotateXz(yaw: Float) {
            if (abs(yaw) < 1e-5f) return
            val c = cos(yaw); val s = sin(yaw)
            minX = Float.POSITIVE_INFINITY; maxX = Float.NEGATIVE_INFINITY
            minZ = Float.POSITIVE_INFINITY; maxZ = Float.NEGATIVE_INFINITY
            for (v in 0 until vCount) {
                val b = v * 10
                val px = verts[b]; val pz = verts[b + 2]
                val nx = verts[b + 3]; val nz = verts[b + 5]
                val rpx = px * c - pz * s; val rpz = px * s + pz * c
                verts[b] = rpx; verts[b + 2] = rpz
                verts[b + 3] = nx * c - nz * s; verts[b + 5] = nx * s + nz * c
                if (rpx < minX) minX = rpx; if (rpx > maxX) maxX = rpx
                if (rpz < minZ) minZ = rpz; if (rpz > maxZ) maxZ = rpz
            }
        }

        fun toAsset(): SceneryModelAsset {
            val hx = if (vCount == 0) 1f else max(abs(minX), max(abs(maxX), 0.5f))
            val hz = if (vCount == 0) 1f else max(abs(minZ), max(abs(maxZ), 0.5f))
            val hy = if (vCount == 0) 1f else max(0.5f, maxY - min(0f, minY))
            val lod = SceneryMeshLod(
                vertices = verts.copyOf(vCount * 10),
                indices = indices.copyOf(iCount),
                vertexCount = vCount,
                indexCount = iCount,
                opaqueIndexCount = iCount
            )
            return SceneryModelAsset(
                id = modelId,
                atlasGroup = SceneryAtlasGroup.BUILDINGS_AND_PROPS,
                halfX = hx, halfZ = hz, heightY = hy,
                lod0 = lod, lod1 = lod, lod2 = lod,
                lod0MaxDist = 90f, lod1MaxDist = 190f, lod2MaxDist = 340f, maxDrawDist = 420f
            )
        }
    }

    /** Emergency representation when the KBS1 file cannot be read. Keep the actual bay and gate coordinates. */
    fun placeHillRouteStand(spec: BusTerminalSpec, ctx: TerminalBuildContext) {
        val id = "term_${spec.town.lowercase()}_fallback"
        val mesh = StandPart(id)
        val ox = spec.center.x
        val oz = spec.center.z
        val plot = spec.apronBounds
        mesh.addBox(plot.minX-ox,-.22f,plot.minZ-oz,plot.maxX-ox,0f,plot.maxZ-oz,
            BuildingAtlasLayers.TERM_APRON_CONCRETE_1K)
        val wall = BuildingAtlasLayers.TERM_WALL_CREAM_1K
        for (bay in spec.bays) {
            mesh.addGroundQuadXz(bay.cx-ox,.01f,bay.cz-oz,1.85f,6.7f,0f,0f,1f,1f,
                BuildingAtlasLayers.TERM_BAY_CONCRETE_1K,-bay.headingRad)
            val x = bay.cx-9.5f*sin(bay.headingRad)
            val z = bay.cz-9.5f*cos(bay.headingRad)
            mesh.addBox(x-ox-1.9f,0f,z-oz-1.9f,x-ox+1.9f,4f,z-oz+1.9f,wall)
            mesh.addBox(x-ox-2.15f,5.55f,z-oz-2.15f,x-ox+2.15f,5.8f,z-oz+2.15f,wall)
            ctx.addObb(x,z,1.9f,1.9f,label="${spec.id} fallback rear wall")
        }
        ctx.registerModel(mesh.toAsset())
        ctx.place(id,ox,oz,baseY=spec.center.y)
        ctx.signatures[spec.id] = TerminalVisualSignature(spec.id,spec.roofType,spec.paletteId,
            spec.bays.size,setOf(id),emptySet())
    }

    fun buildAllModels(): Map<String, SceneryModelAsset> {
        val out = LinkedHashMap<String, SceneryModelAsset>(32)
        for (cfg in STAND_CONFIGS) {
            out["${cfg.prefix}_apron_v2"] = buildApron(cfg)
            out["${cfg.prefix}_platform_v2"] = buildPlatform(cfg)
            out["${cfg.prefix}_shops_v2"] = buildShops(cfg)
            out["${cfg.prefix}_compound_wall_v2"] = buildCompoundWall(cfg)
        }
        out["term_stand_street_light_v2"] = buildStreetLight()
        return out
    }

    private fun buildApron(cfg: StandCfg): SceneryModelAsset {
        val part = StandPart("${cfg.prefix}_apron_v2")
        val ox = cfg.centerX; val oz = cfg.centerZ
        val lmnX = cfg.plotMinX - ox; val lmxX = cfg.plotMaxX - ox
        val lmnZ = cfg.plotMinZ - oz; val lmxZ = cfg.plotMaxZ - oz
        part.addBox(
            lmnX, -0.22f, lmnZ, lmxX, -0.010f, lmxZ,
            BuildingAtlasLayers.TERM_APRON_CONCRETE_1K,
            flags = SceneryMatFlags.ROUGH_RELIEF,
            uTop = (cfg.plotMaxX - cfg.plotMinX) / 8f,
            vTop = (cfg.plotMaxZ - cfg.plotMinZ) / 8f,
            aoBot = 0.84f, aoTop = 0.96f
        )

        val cStand = cos(cfg.standYaw); val sStand = sin(cfg.standYaw)
        val stepX = cfg.bayPitch * cStand
        val stepZ = cfg.bayPitch * sStand
        val totalBayYaw = cfg.standYaw + cfg.baySawtooth
        val cBay = cos(totalBayYaw); val sBay = sin(totalBayYaw)
        fun bayX(bxW: Float, lx: Float, lz: Float) = bxW - ox + lx * cBay - lz * sBay
        fun bayZ(bzW: Float, lx: Float, lz: Float) = bzW - oz + lx * sBay + lz * cBay

        for (b in 0 until 10) {
            val bxW = cfg.bayCenterX + (-4.5f + b) * stepX
            val bzW = cfg.bayCenterZ + (-4.5f + b) * stepZ
            part.addGroundQuadXz(bxW - ox, -0.005f, bzW - oz, 1.80f, 6.50f, 0f, 0f, 1f, 1f, BuildingAtlasLayers.TERM_BAY_CONCRETE_1K, totalBayYaw)
            part.addGroundQuadXz(bayX(bxW, -1.84f, 0f), 0.001f, bayZ(bzW, -1.84f, 0f), 0.07f, 6.50f, 0f, 0f, 0.2f, 4f, BuildingAtlasLayers.TERM_ROAD_PAINT_1K, totalBayYaw, 0.98f)
            part.addGroundQuadXz(bayX(bxW, 1.84f, 0f), 0.001f, bayZ(bzW, 1.84f, 0f), 0.07f, 6.50f, 0f, 0f, 0.2f, 4f, BuildingAtlasLayers.TERM_ROAD_PAINT_1K, totalBayYaw, 0.98f)
            part.addGroundQuadXz(bayX(bxW, 0f, -6.45f), 0.001f, bayZ(bzW, 0f, -6.45f), 1.84f, 0.07f, 0f, 0f, 1f, 0.2f, BuildingAtlasLayers.TERM_ROAD_PAINT_1K, totalBayYaw, 0.98f)

            val col = b % 4; val row = b / 4; val pad = 0.012f
            part.addGroundQuadXz(
                bayX(bxW, 0f, 4.30f), 0.0005f, bayZ(bzW, 0f, 4.30f),
                1.05f, 1.35f,
                col * 0.25f + pad, row * 0.25f + pad, (col + 1) * 0.25f - pad, (row + 1) * 0.25f - pad,
                BuildingAtlasLayers.TERM_BAY_NUMBERS_1K, totalBayYaw + PI.toFloat()
            )
            part.addRotatedBoxXz(
                bayX(bxW, -1.83f, -1.85f), -0.02f, bayZ(bzW, -1.83f, -1.85f),
                0.17f, 0.14f, 4.65f, totalBayYaw,
                BuildingAtlasLayers.TERM_APRON_CONCRETE_1K, SceneryMatFlags.ROUGH_RELIEF, 0.3f, 2.5f
            )
        }
        val b10x = cfg.bayCenterX + 4.5f * stepX; val b10z = cfg.bayCenterZ + 4.5f * stepZ
        part.addRotatedBoxXz(bayX(b10x, 1.83f, -1.85f), -0.02f, bayZ(b10z, 1.83f, -1.85f), 0.17f, 0.14f, 4.65f, totalBayYaw, BuildingAtlasLayers.TERM_APRON_CONCRETE_1K, SceneryMatFlags.ROUGH_RELIEF, 0.3f, 2.5f)

        for (arr in cfg.arrows) {
            part.addGroundQuadXz(arr[0] - ox, -0.002f, arr[1] - oz, 1.25f, 1.75f, 0.515f, 0.620f, 0.735f, 0.985f, BuildingAtlasLayers.TERM_BAY_NUMBERS_1K, arr[2])
        }
        for (isl in cfg.islands) {
            part.addBox(isl[0] - ox, -0.02f, isl[2] - oz, isl[1] - ox, 0.20f, isl[3] - oz, BuildingAtlasLayers.TERM_APRON_CONCRETE_1K, flags = SceneryMatFlags.ROUGH_RELIEF, uFront = 0.8f, vFront = 0.2f, uSide = 6f, vSide = 0.2f, uTop = 0.8f, vTop = 6f)
        }
        val gSides = cfg.gates.map { it.side }.toSet()
        if ('N' !in gSides) part.addGroundQuadXz(0f, -0.0035f, lmxZ - 1.8f, (lmxX - lmnX) * 0.44f, 0.48f, 0f, 0f, 14f, 1f, BuildingAtlasLayers.TERM_DRAIN_SLAB_1K, 0f, 0.94f)
        if ('S' !in gSides) part.addGroundQuadXz(0f, -0.0035f, lmnZ + 1.8f, (lmxX - lmnX) * 0.44f, 0.48f, 0f, 0f, 14f, 1f, BuildingAtlasLayers.TERM_DRAIN_SLAB_1K, 0f, 0.94f)
        if ('E' !in gSides) part.addGroundQuadXz(lmxX - 1.8f, -0.0035f, 0f, 0.48f, (lmxZ - lmnZ) * 0.44f, 0f, 0f, 1f, 14f, BuildingAtlasLayers.TERM_DRAIN_SLAB_1K, 0f, 0.94f)
        if ('W' !in gSides) part.addGroundQuadXz(lmnX + 1.8f, -0.0035f, 0f, 0.48f, (lmxZ - lmnZ) * 0.44f, 0f, 0f, 1f, 14f, BuildingAtlasLayers.TERM_DRAIN_SLAB_1K, 0f, 0.94f)
        return part.toAsset()
    }

    private fun buildPlatform(cfg: StandCfg): SceneryModelAsset {
        val part = StandPart("${cfg.prefix}_platform_v2")
        val pitch = cfg.bayPitch
        val halfLen = max(21.5f, pitch * 5f + 1.8f)
        val rW = halfLen + 0.5f
        val roof = BuildingAtlasLayers.TERM_CORRUGATED_ROOF_1K
        val steel = BuildingAtlasLayers.TERM_PAINTED_STEEL_1K
        val apronC = BuildingAtlasLayers.TERM_APRON_CONCRETE_1K
        val glossy = SceneryMatFlags.GLOSSY_METAL

        part.addBox(-halfLen, -0.20f, -3.0f, halfLen, 0.12f, 3.0f, apronC, flags = SceneryMatFlags.ROUGH_RELIEF, uFront = 14f, vFront = 0.3f, uSide = 2f, vSide = 0.3f, uTop = 14f, vTop = 2f)
        part.addBox(-halfLen + 0.1f, 0.12f, -2.92f, halfLen - 0.1f, 0.16f, 2.92f, BuildingAtlasLayers.TERM_PLATFORM_PAVER_1K, flags = SceneryMatFlags.ROUGH_RELIEF, uFront = 14f, vFront = 0.1f, uSide = 2f, vSide = 0.1f, uTop = 14f, vTop = 2f)

        val colXs = FloatArray(11) { (-4.5f * pitch) - pitch * 0.5f + it * pitch }
        when (cfg.roofStyle) {
            "cantilever_sweep" -> {
                for (cx in colXs) {
                    part.addBox(cx - 0.22f, 0.16f, 1.35f, cx + 0.22f, 0.54f, 1.85f, apronC, flags = SceneryMatFlags.ROUGH_RELIEF)
                    part.addBox(cx - 0.14f, 0.54f, 1.42f, cx + 0.14f, 4.55f, 1.78f, steel, flags = glossy, tint = cfg.steelTint)
                    part.addBeam(cx, 4.50f, -3.2f, cx, 5.45f, 5.4f, 0.085f, steel, glossy, cfg.steelTint)
                    part.addBeam(cx, 3.65f, 1.6f, cx, 5.05f, 4.1f, 0.06f, steel, glossy, cfg.steelTint)
                }
                part.addAutoQuad(-rW, 4.52f, -3.5f, 0f, 0f, 0.94f, rW, 4.52f, -3.5f, 14f, 0f, 0.94f, rW, 5.56f, 5.7f, 14f, 3f, 1f, -rW, 5.56f, 5.7f, 0f, 3f, 1f, roof, glossy, cfg.roofTint)
                part.addBox(-rW - 0.05f, 5.40f, 5.62f, rW + 0.05f, 5.65f, 5.78f, steel, flags = glossy, tint = cfg.trimTint)
            }
            "arched_vault" -> {
                for (cx in colXs) {
                    for (zc in floatArrayOf(-2.3f, 2.3f)) {
                        part.addBox(cx - 0.16f, 0.16f, zc - 0.16f, cx + 0.16f, 0.48f, zc + 0.16f, apronC, flags = SceneryMatFlags.ROUGH_RELIEF)
                        part.addBox(cx - 0.10f, 0.48f, zc - 0.10f, cx + 0.10f, 4.50f, zc + 0.10f, steel, flags = glossy, tint = cfg.steelTint)
                    }
                    part.addBeam(cx, 4.50f, -3.4f, cx, 4.50f, 5.2f, 0.07f, steel, glossy, cfg.steelTint)
                }
                val segs = 6; val zMin = -3.6f; val zMax = 5.4f; val eaveY = 4.52f; val crownY = 6.22f
                for (si in 0 until segs) {
                    val t0 = si.toFloat() / segs; val t1 = (si + 1).toFloat() / segs
                    val za0 = zMin + (zMax - zMin) * t0; val ya0 = eaveY + (crownY - eaveY) * sin(t0 * PI.toFloat())
                    val za1 = zMin + (zMax - zMin) * t1; val ya1 = eaveY + (crownY - eaveY) * sin(t1 * PI.toFloat())
                    part.addAutoQuad(-rW, ya0, za0, 0f, 0f, 0.94f, rW, ya0, za0, 14f, 0f, 0.94f, rW, ya1, za1, 14f, 0.6f, 0.98f, -rW, ya1, za1, 0f, 0.6f, 0.98f, roof, glossy, cfg.roofTint)
                }
                part.addBox(-rW - 0.05f, eaveY - 0.10f, zMax - 0.06f, rW + 0.05f, eaveY + 0.08f, zMax + 0.08f, steel, flags = glossy, tint = cfg.trimTint)
            }
            "clerestory_portal" -> {
                for (cx in colXs) {
                    for (zc in floatArrayOf(-2.3f, 2.2f)) {
                        part.addBox(cx - 0.16f, 0.16f, zc - 0.16f, cx + 0.16f, 0.48f, zc + 0.16f, apronC, flags = SceneryMatFlags.ROUGH_RELIEF)
                        part.addBox(cx - 0.10f, 0.48f, zc - 0.10f, cx + 0.10f, 4.45f, zc + 0.10f, steel, flags = glossy, tint = cfg.steelTint)
                    }
                    part.addBeam(cx, 4.45f, -3.5f, cx, 4.45f, 5.4f, 0.075f, steel, glossy, cfg.steelTint)
                }
                part.addAutoQuad(-rW, 4.46f, -3.6f, 0f, 0f, 0.94f, rW, 4.46f, -3.6f, 14f, 0f, 0.94f, rW, 5.10f, -0.4f, 14f, 1.5f, 0.98f, -rW, 5.10f, -0.4f, 0f, 1.5f, 0.98f, roof, glossy, cfg.roofTint)
                part.addAutoQuad(-rW, 5.10f, 2.2f, 0f, 0f, 0.98f, rW, 5.10f, 2.2f, 14f, 0f, 0.98f, rW, 4.46f, 5.6f, 14f, 1.5f, 0.94f, -rW, 4.46f, 5.6f, 0f, 1.5f, 0.94f, roof, glossy, cfg.roofTint)
                part.addAutoQuad(-rW, 5.68f, -0.8f, 0f, 0f, 0.96f, rW, 5.68f, -0.8f, 14f, 0f, 0.96f, rW, 6.08f, 0.9f, 14f, 1f, 1f, -rW, 6.08f, 0.9f, 0f, 1f, 1f, roof, glossy, cfg.roofTint)
                part.addAutoQuad(-rW, 6.08f, 0.9f, 0f, 0f, 1f, rW, 6.08f, 0.9f, 14f, 0f, 1f, rW, 5.68f, 2.6f, 14f, 1f, 0.96f, -rW, 5.68f, 2.6f, 0f, 1f, 0.96f, roof, glossy, cfg.roofTint)
                part.addBox(-rW - 0.05f, 4.38f, 5.52f, rW + 0.05f, 4.54f, 5.66f, steel, flags = glossy, tint = cfg.trimTint)
            }
            "butterfly_v" -> {
                for (cx in colXs) {
                    part.addBox(cx - 0.18f, 0.16f, -0.25f, cx + 0.18f, 0.54f, 0.25f, apronC, flags = SceneryMatFlags.ROUGH_RELIEF)
                    part.addBox(cx - 0.12f, 0.54f, -0.15f, cx + 0.12f, 4.45f, 0.15f, steel, flags = glossy, tint = cfg.steelTint)
                    part.addBeam(cx, 4.45f, 0f, cx, 5.45f, -3.5f, 0.07f, steel, glossy, cfg.steelTint)
                    part.addBeam(cx, 4.45f, 0f, cx, 5.50f, 5.4f, 0.07f, steel, glossy, cfg.steelTint)
                }
                part.addAutoQuad(-rW, 5.50f, -3.6f, 0f, 0f, 0.98f, rW, 5.50f, -3.6f, 14f, 0f, 0.98f, rW, 4.50f, 0f, 14f, 2f, 0.90f, -rW, 4.50f, 0f, 0f, 2f, 0.90f, roof, glossy, cfg.roofTint)
                part.addAutoQuad(-rW, 4.50f, 0f, 0f, 0f, 0.90f, rW, 4.50f, 0f, 14f, 0f, 0.90f, rW, 5.55f, 5.5f, 14f, 2f, 0.98f, -rW, 5.55f, 5.5f, 0f, 2f, 0.98f, roof, glossy, cfg.roofTint)
                part.addBox(-rW - 0.05f, 5.36f, 5.42f, rW + 0.05f, 5.62f, 5.58f, steel, flags = glossy, tint = cfg.trimTint)
            }
            "monoslope_shed" -> {
                for (cx in colXs) {
                    for (zc in floatArrayOf(-2.3f, 2.2f)) {
                        part.addBox(cx - 0.16f, 0.16f, zc - 0.16f, cx + 0.16f, 0.48f, zc + 0.16f, apronC, flags = SceneryMatFlags.ROUGH_RELIEF)
                        part.addBox(cx - 0.10f, 0.48f, zc - 0.10f, cx + 0.10f, if (zc < 0f) 4.25f else 4.95f, zc + 0.10f, steel, flags = glossy, tint = cfg.steelTint)
                    }
                    part.addBeam(cx, 4.18f, -3.5f, cx, 5.25f, 5.4f, 0.075f, steel, glossy, cfg.steelTint)
                }
                part.addAutoQuad(-rW, 4.22f, -3.6f, 0f, 0f, 0.94f, rW, 4.22f, -3.6f, 14f, 0f, 0.94f, rW, 5.32f, 5.5f, 14f, 3f, 1f, -rW, 5.32f, 5.5f, 0f, 3f, 1f, roof, glossy, cfg.roofTint)
                part.addBox(-rW - 0.05f, 5.16f, 5.42f, rW + 0.05f, 5.38f, 5.58f, steel, flags = glossy, tint = cfg.trimTint)
            }
            else -> {
                val ridgeY = if (cfg.roofStyle == "pitched_gable") 6.05f else 5.54f
                for (cx in colXs) {
                    for (zc in floatArrayOf(-2.4f, 2.2f)) {
                        part.addBox(cx - 0.16f, 0.16f, zc - 0.16f, cx + 0.16f, 0.48f, zc + 0.16f, apronC, flags = SceneryMatFlags.ROUGH_RELIEF)
                        part.addBox(cx - 0.10f, 0.48f, zc - 0.10f, cx + 0.10f, 4.42f, zc + 0.10f, steel, flags = glossy, tint = cfg.steelTint)
                    }
                    part.addBeam(cx, 4.42f, -3.4f, cx, 4.42f, 5.4f, 0.075f, steel, glossy, cfg.steelTint)
                    part.addBeam(cx, 4.42f, -3.4f, cx, ridgeY, 0.8f, 0.075f, steel, glossy, cfg.steelTint)
                    part.addBeam(cx, ridgeY, 0.8f, cx, 4.45f, 5.4f, 0.075f, steel, glossy, cfg.steelTint)
                }
                part.addAutoQuad(-rW, 4.44f, -3.6f, 0f, 0f, 0.94f, rW, 4.44f, -3.6f, 14f, 0f, 0.94f, rW, ridgeY + 0.05f, 0.8f, 14f, 2f, 1f, -rW, ridgeY + 0.05f, 0.8f, 0f, 2f, 1f, roof, glossy, cfg.roofTint)
                part.addAutoQuad(-rW, ridgeY + 0.05f, 0.8f, 0f, 0f, 1f, rW, ridgeY + 0.05f, 0.8f, 14f, 0f, 1f, rW, 4.48f, 5.6f, 14f, 2f, 0.94f, -rW, 4.48f, 5.6f, 0f, 2f, 0.94f, roof, glossy, cfg.roofTint)
                part.addBox(-rW - 0.05f, 4.36f, 5.52f, rW + 0.05f, 4.54f, 5.66f, steel, flags = glossy, tint = cfg.trimTint)
                part.addBox(-rW - 0.05f, ridgeY, 0.65f, rW + 0.05f, ridgeY + 0.14f, 0.95f, steel, flags = glossy, tint = cfg.roofTint)
            }
        }

        for (b in 0 until 10) {
            val pxL = -4.5f * pitch + b * pitch - 1.72f
            part.addBox(pxL - 0.045f, 0.16f, 2.60f, pxL + 0.045f, 3.16f, 2.70f, steel, flags = glossy, tint = cfg.steelTint)
            part.addBox(pxL - 0.03f, 2.82f, 2.70f, pxL + 0.03f, 2.88f, 2.95f, steel, flags = glossy, tint = cfg.steelTint)
        }
        part.rotateXz(cfg.standYaw)
        return part.toAsset()
    }

    private fun buildShops(cfg: StandCfg): SceneryModelAsset {
        val part = StandPart("${cfg.prefix}_shops_v2")
        val shopW = 7.2f
        val count = cfg.shopCount
        val halfW = (count * shopW) * 0.5f + 0.25f
        val apronC = BuildingAtlasLayers.TERM_APRON_CONCRETE_1K
        val wallL = cfg.wallLayer
        val steel = BuildingAtlasLayers.TERM_PAINTED_STEEL_1K

        part.addBox(-halfW - 0.2f, -0.20f, -2.55f, halfW + 0.2f, 0.16f, 2.55f, apronC, flags = SceneryMatFlags.ROUGH_RELIEF, uFront = 10f, vFront = 0.3f, uTop = 10f, vTop = 2f)
        part.addBox(-halfW, 0.16f, -2.50f, halfW, 3.60f, -2.18f, wallL, flags = SceneryMatFlags.ROUGH_RELIEF, uFront = 9f, vFront = 1f)
        for (sxEnd in floatArrayOf(-halfW, halfW - 0.32f)) {
            part.addBox(sxEnd, 0.16f, -2.20f, sxEnd + 0.32f, 3.60f, 2.40f, wallL, flags = SceneryMatFlags.ROUGH_RELIEF)
        }

        val startX = -0.5f * (count - 1) * shopW
        for (sIdx in 0 until count) {
            val bx = startX + sIdx * shopW
            if (sIdx > 0) {
                val pDiv = bx - shopW * 0.5f
                part.addBox(pDiv - 0.14f, 0.16f, -2.20f, pDiv + 0.14f, 3.60f, 2.42f, wallL, flags = SceneryMatFlags.ROUGH_RELIEF)
            }
            val frontL = if (sIdx != count - 1) BuildingAtlasLayers.TERM_SHOP_OPEN_1K else BuildingAtlasLayers.TERM_SHOP_CLOSED_1K
            val bw = shopW * 0.5f - 0.18f
            part.addBox(bx - bw, 0.16f, -2.18f, bx + bw, 3.25f, 2.35f, wallL, frontL, wallL, wallL, apronC, SceneryMatFlags.ROUGH_RELIEF, 2f, 1f, 1.5f, 1f, 2f, 1.5f)
            part.addBox(bx - bw - 0.10f, 3.25f, 2.25f, bx + bw + 0.10f, 3.98f, 2.52f, wallL, flags = SceneryMatFlags.ROUGH_RELIEF, uFront = 2f, vFront = 0.35f)
            part.addAutoQuad(bx - bw, 3.14f, 2.45f, 0f, 0f, 0.94f, bx + bw, 3.14f, 2.45f, 2.5f, 0f, 0.94f, bx + bw, 2.74f, 3.95f, 2.5f, 1f, 0.90f, bx - bw, 2.74f, 3.95f, 0f, 1f, 0.90f, BuildingAtlasLayers.TERM_CORRUGATED_ROOF_1K, SceneryMatFlags.GLOSSY_METAL, cfg.roofTint)
            part.addBeam(bx - bw + 0.3f, 2.45f, 2.45f, bx - bw + 0.3f, 2.74f, 3.85f, 0.035f, steel, SceneryMatFlags.GLOSSY_METAL, cfg.steelTint)
            part.addBeam(bx + bw - 0.3f, 2.45f, 2.45f, bx + bw - 0.3f, 2.74f, 3.85f, 0.035f, steel, SceneryMatFlags.GLOSSY_METAL, cfg.steelTint)
        }
        part.addAutoQuad(-halfW - 0.4f, 4.18f, -2.85f, 0f, 0f, 0.95f, halfW + 0.4f, 4.18f, -2.85f, 12f, 0f, 0.95f, halfW + 0.4f, 3.96f, 2.75f, 12f, 2f, 0.95f, -halfW - 0.4f, 3.96f, 2.75f, 0f, 2f, 0.95f, BuildingAtlasLayers.TERM_CORRUGATED_ROOF_1K, SceneryMatFlags.GLOSSY_METAL, cfg.roofTint)
        part.addBox(-halfW - 0.2f, 3.60f, -2.60f, halfW + 0.2f, 3.98f, 2.55f, apronC, flags = SceneryMatFlags.ROUGH_RELIEF, uFront = 10f, vFront = 0.2f)
        part.rotateXz(cfg.standYaw)
        return part.toAsset()
    }

    private fun buildCompoundWall(cfg: StandCfg): SceneryModelAsset {
        val part = StandPart("${cfg.prefix}_compound_wall_v2")
        val ox = cfg.centerX; val oz = cfg.centerZ
        val lmnX = cfg.plotMinX - ox; val lmxX = cfg.plotMaxX - ox
        val lmnZ = cfg.plotMinZ - oz; val lmxZ = cfg.plotMaxZ - oz
        val gateHw = 2.05f
        val clearance = gateHw + 0.92f
        val localGates = cfg.gates.map { g ->
            val p = g.pos - if (g.side == 'N' || g.side == 'S') ox else oz
            GateCfg(g.side, p, g.overhead)
        }

        fun wallRun(x0: Float, z0: Float, x1: Float, z1: Float) {
            val dx = x1 - x0; val dz = z1 - z0
            val len = hypot(dx, dz)
            if (len < 0.4f) return
            val yaw = atan2(dz, dx)
            val cx = (x0 + x1) * 0.5f; val cz = (z0 + z1) * 0.5f
            val thick = 0.28f
            part.addRotatedBoxXz(cx, -0.22f, cz, len * 0.5f, 0.28f, thick * 0.62f, yaw, BuildingAtlasLayers.TERM_APRON_CONCRETE_1K, SceneryMatFlags.ROUGH_RELIEF, max(1f, len / 4f), 0.5f)
            part.addRotatedBoxXz(cx, 0.0f, cz, len * 0.5f, 2.0f, thick * 0.5f, yaw, cfg.wallLayer, SceneryMatFlags.ROUGH_RELIEF, max(1f, len / 4.5f), 1f)
            part.addRotatedBoxXz(cx, 2.0f, cz, len * 0.5f + 0.04f, 2.14f, thick * 0.68f, yaw, BuildingAtlasLayers.TERM_APRON_CONCRETE_1K, SceneryMatFlags.ROUGH_RELIEF, max(1f, len / 3f), 0.4f)
            val nPil = max(1, (len / 5.4f).roundToInt())
            for (i in 0..nPil) {
                val t = i.toFloat() / nPil.toFloat()
                part.addRotatedBoxXz(x0 + dx * t, -0.22f, z0 + dz * t, 0.24f, 2.24f, thick * 0.82f, yaw, cfg.wallLayer, SceneryMatFlags.ROUGH_RELIEF, 0.5f, 1f)
            }
        }

        fun gateAssembly(gx: Float, gz: Float, yaw: Float, overhead: Boolean) {
            val c = cos(yaw); val s = sin(yaw)
            val pOff = gateHw + 0.48f
            for (sx in floatArrayOf(-1f, 1f)) {
                val px = gx + sx * pOff * c; val pz = gz + sx * pOff * s
                part.addRotatedBoxXz(px, -0.22f, pz, 0.52f, 0.36f, 0.52f, yaw, BuildingAtlasLayers.TERM_APRON_CONCRETE_1K, SceneryMatFlags.ROUGH_RELIEF)
                part.addRotatedBoxXz(px, 0.0f, pz, 0.44f, 2.75f, 0.44f, yaw, cfg.wallLayer, SceneryMatFlags.ROUGH_RELIEF)
                part.addRotatedBoxXz(px, 2.75f, pz, 0.54f, 2.95f, 0.54f, yaw, BuildingAtlasLayers.TERM_APRON_CONCRETE_1K, SceneryMatFlags.ROUGH_RELIEF)
                val leafLen = min(2.05f, gateHw * 0.92f)
                val hx = gx + sx * (gateHw + 0.02f) * c - 0.35f * s
                val hz = gz + sx * (gateHw + 0.02f) * s + 0.35f * c
                val lYaw = yaw + (if (sx < 0f) 1f else -1f) * (PI.toFloat() * 0.47f)
                val lcx = hx + cos(yaw + PI.toFloat() * 0.5f) * leafLen * 0.48f
                val lcz = hz + sin(yaw + PI.toFloat() * 0.5f) * leafLen * 0.48f
                part.addRotatedBoxXz(lcx, 0.32f, lcz, leafLen * 0.5f, 0.42f, 0.04f, lYaw, BuildingAtlasLayers.TERM_PAINTED_STEEL_1K, SceneryMatFlags.GLOSSY_METAL, tint = cfg.steelTint)
                part.addRotatedBoxXz(lcx, 1.78f, lcz, leafLen * 0.5f, 1.88f, 0.04f, lYaw, BuildingAtlasLayers.TERM_PAINTED_STEEL_1K, SceneryMatFlags.GLOSSY_METAL, tint = cfg.steelTint)
            }
            if (overhead) {
                for (sx in floatArrayOf(-1f, 1f)) {
                    val px = gx + sx * (gateHw + 1.05f) * c; val pz = gz + sx * (gateHw + 1.05f) * s
                    part.addRotatedBoxXz(px, -0.22f, pz, 0.16f, 5.45f, 0.16f, yaw, BuildingAtlasLayers.TERM_PAINTED_STEEL_1K, SceneryMatFlags.GLOSSY_METAL, tint = cfg.steelTint)
                }
                part.addRotatedBoxXz(gx, 5.05f, gz, gateHw + 1.25f, 5.42f, 0.18f, yaw, BuildingAtlasLayers.TERM_PAINTED_STEEL_1K, SceneryMatFlags.GLOSSY_METAL, tint = cfg.steelTint)
            }
        }

        fun edge(side: Char, p0: Float, p1: Float, fixedVal: Float) {
            val isNs = side == 'N' || side == 'S'
            val yaw = when (side) {
                'N' -> PI.toFloat(); 'S' -> 0f; 'E' -> (-PI * 0.5).toFloat(); else -> (PI * 0.5).toFloat()
            }
            var cur = p0
            for (g in localGates.filter { it.side == side }.sortedBy { it.pos }) {
                val gs = g.pos - clearance; val ge = g.pos + clearance
                if (gs > cur + 0.4f) {
                    if (isNs) wallRun(cur, fixedVal, gs, fixedVal) else wallRun(fixedVal, cur, fixedVal, gs)
                }
                if (isNs) gateAssembly(g.pos, fixedVal, yaw, g.overhead) else gateAssembly(fixedVal, g.pos, yaw, g.overhead)
                cur = max(cur, ge)
            }
            if (p1 > cur + 0.4f) {
                if (isNs) wallRun(cur, fixedVal, p1, fixedVal) else wallRun(fixedVal, cur, fixedVal, p1)
            }
        }

        edge('N', lmnX, lmxX, lmxZ)
        edge('S', lmnX, lmxX, lmnZ)
        edge('W', lmnZ, lmxZ, lmnX)
        edge('E', lmnZ, lmxZ, lmxX)
        return part.toAsset()
    }

    private fun buildStreetLight(): SceneryModelAsset {
        val part = StandPart("term_stand_street_light_v2")
        // Buried placeholder so binary asset key contract remains intact with zero visible stand pole props.
        part.addBox(-0.05f, -0.35f, -0.05f, 0.05f, -0.25f, 0.05f, BuildingAtlasLayers.TERM_APRON_CONCRETE_1K)
        return part.toAsset()
    }
}
