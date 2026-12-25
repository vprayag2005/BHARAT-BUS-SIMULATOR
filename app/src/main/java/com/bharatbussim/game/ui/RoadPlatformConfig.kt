package com.bharatbussim.game.ui

import com.bharatbussim.game.model.Vec3
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.acos
import kotlin.math.ceil
import kotlin.math.floor
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin

/**
 * Single canonical platform specification shared across EVERY road and bus-stand perimeter
 * in Bharat Bus Simulator (uniform height, width, 2.0m alternating yellow-black kerb,
 * recessed concrete storm drain, interlocking brick footpath, and outer terrain skirt).
 */
internal object RoadPlatformConfig {

    // Canonical Cross-Section Dimensions (strictly uniform across every road)
    const val KERB_CHAMFER_M = 0.05f
    const val KERB_WIDTH_M = 0.24f
    const val DRAIN_WIDTH_M = 0.62f
    const val FOOTPATH_WIDTH_M = 2.05f
    const val CLEAR_FOOTPATH_WIDTH_M = 1.85f
    const val DRAIN_AND_KERB_M = KERB_WIDTH_M + DRAIN_WIDTH_M // 0.86m
    const val TOTAL_WIDTH_M = DRAIN_AND_KERB_M + FOOTPATH_WIDTH_M // 2.91m
    const val ISLAND_WIDTH_M = com.bharatbussim.game.model.RoadBoardStripConfig.CANONICAL_ISLAND_WIDTH_M // 3.575m
    const val TOTAL_WITH_ISLAND_M = TOTAL_WIDTH_M + ISLAND_WIDTH_M // 6.485m
    const val SKIRT_WIDTH_M = 0.90f
    const val TOTAL_WITH_SKIRT_M = TOTAL_WIDTH_M + SKIRT_WIDTH_M // 3.81m

    const val KERB_RISE_M = 0.15f
    const val FOOTPATH_ABOVE_KERB_M = 0.0f
    const val PLATFORM_HEIGHT_M = KERB_RISE_M // Uniform +0.15m welded height across curb, island, drain & footpath
    const val DRAIN_TOP_HEIGHT_M = KERB_RISE_M // Exact welded top elevation (zero step cracks!)

    const val KERB_STRIPE_PITCH_M = 2.0f
    const val CROSSING_LENGTH_M = 3.2f
    const val TERMINAL_FOOTPATH_CROSSING_M = 2.0f
    const val KERB_RAMP_RUN_M = PLATFORM_HEIGHT_M * 12f // 1.80m (IRC 103:2012 1:12 slope)

    // Configurable smooth curve subdivision density (>= 24 segments per quarter turn / 90 deg)
    const val CURVE_SUBDIVS_PER_QUARTER_TURN = 24

    // Uniform Colors (consumed by ROAD_PBR_FS)
    const val KERB_YELLOW_R = 0.92f
    const val KERB_YELLOW_G = 0.72f
    const val KERB_YELLOW_B = 0.13f
    const val KERB_BLACK_R = 0.13f
    const val KERB_BLACK_G = 0.135f
    const val KERB_BLACK_B = 0.145f

    const val ISLAND_CONCRETE_R = 0.25f
    const val ISLAND_CONCRETE_G = 0.26f
    const val ISLAND_CONCRETE_B = 0.27f

    const val DRAIN_SLAB_R = 0.48f
    const val DRAIN_SLAB_G = 0.47f
    const val DRAIN_SLAB_B = 0.45f

    const val FOOTPATH_R = 0.62f
    const val FOOTPATH_G = 0.60f
    const val FOOTPATH_B = 0.56f

    const val LATERITE_R = 0.50f
    const val LATERITE_G = 0.26f
    const val LATERITE_B = 0.15f

    data class PlatformEdgeNode(
        val x: Float,
        val y: Float,
        val z: Float,
        val outX: Float,
        val outZ: Float,
        val distM: Float,
        val externalClearR: Float = 999f,
        val kerbScale: Float = 1f,
        val tactile: Boolean = false,
        val islandWidthM: Float = 0f
    )

    private data class RailSample(
        val baseX: Float,
        val baseY: Float,
        val baseZ: Float,
        val distM: Float,
        val kerbScale: Float,
        val tactile: Boolean,
        val maxClearR: Float,
        val desiredIslandW: Float,
        var ox: Float,
        var oz: Float,
        var kcX: Float = 0f, var kcZ: Float = 0f,
        var kwX: Float = 0f, var kwZ: Float = 0f,
        var islX: Float = 0f, var islZ: Float = 0f,
        var dwX: Float = 0f, var dwZ: Float = 0f,
        var fpX: Float = 0f, var fpZ: Float = 0f,
        var skX: Float = 0f, var skZ: Float = 0f,
        var skNx: Float = 0f, var skNz: Float = 0f,
        var hasIsland: Boolean = false,
        var hasDrain: Boolean = false,
        var hasFootpath: Boolean = false,
        var hasSkirt: Boolean = true,
        var canSkirtRaw: Boolean = true
    )

    fun interpolateNode(a: PlatformEdgeNode, b: PlatformEdgeNode, d: Float): PlatformEdgeNode {
        val len = (b.distM - a.distM).coerceAtLeast(1e-4f)
        val t = ((d - a.distM) / len).coerceIn(0f, 1f)
        val oxr = a.outX + (b.outX - a.outX) * t
        val ozr = a.outZ + (b.outZ - a.outZ) * t
        val oLen = hypot(oxr, ozr).coerceAtLeast(1e-4f)
        val aClear = a.externalClearR.coerceAtMost(999f)
        val bClear = b.externalClearR.coerceAtMost(999f)
        return PlatformEdgeNode(
            x = a.x + (b.x - a.x) * t,
            y = a.y + (b.y - a.y) * t,
            z = a.z + (b.z - a.z) * t,
            outX = oxr / oLen,
            outZ = ozr / oLen,
            distM = d,
            externalClearR = aClear + (bClear - aClear) * t,
            kerbScale = a.kerbScale + (b.kerbScale - a.kerbScale) * t,
            tactile = if (t < 0.5f) a.tactile else b.tactile,
            islandWidthM = a.islandWidthM + (b.islandWidthM - a.islandWidthM) * t
        )
    }

    /**
     * Emits a continuous, smooth, watertight platform ribbon (or closed island loop) along [nodes],
     * welding together:
     *   Road Asphalt Edge -> 0.15m Yellow/Black Curb -> Grey Signboard Island (when islandWidthM > 0)
     *   -> Concrete Storm Drain -> Interlocking Brick Footpath -> Smooth Inset Grass Border Skirt.
     *
     * Unified outline guarantees:
     * 1. Uses >= 24 segments per 90° on curves (spherical outward-normal rotation).
     * 2. Generates ONE smooth, rounded master outer paving outline (`fp`) with concave-corner Bezier
     *    rounding (preserving straight roads and smooth convex curbs untouched).
     * 3. Derives ALL interior layers (`isl`, `dw`, `fp`) strictly from that SAME `kw -> fp` outline
     *    so curb, island, drain, and brick paving share welded vertices and never disagree or overlap.
     * 4. Insets the outer grass border (`fp -> sk`) by a fixed, curvature-safe margin along the
     *    smooth rounded `fp` outward normal — no jagged triangles, no mid-corner cutouts, no z-fighting.
     * 5. Keeps uniform 0.15m welded yellow/black curbs around closed loops and deliberate returns
     *    with zero exposed vertical side faces.
     */
    fun emitSmoothPlatformRibbon(
        nodes: List<PlatformEdgeNode>,
        closed: Boolean,
        emitTri: (
            x0: Float, y0: Float, z0: Float, u0: Float, v0: Float,
            x1: Float, y1: Float, z1: Float, u1: Float, v1: Float,
            x2: Float, y2: Float, z2: Float, u2: Float, v2: Float,
            nx: Float, ny: Float, nz: Float,
            r: Float, g: Float, b: Float, matBias: Float
        ) -> Unit,
        emitAutoQuad: (
            x0: Float, y0: Float, z0: Float, u0: Float, v0: Float,
            x1: Float, y1: Float, z1: Float, u1: Float, v1: Float,
            x2: Float, y2: Float, z2: Float, u2: Float, v2: Float,
            x3: Float, y3: Float, z3: Float, u3: Float, v3: Float,
            r: Float, g: Float, b: Float, matBias: Float, preferUpY: Boolean
        ) -> Unit,
        kerbMat: Float,
        drainMat: Float,
        tactileMat: Float,
        footpathMat: Float,
        lateriteMat: Float,
        islandMat: Float = kerbMat,
        stripeDistOffsetM: Float = 0f,
        emitSkirtWhenClear: Boolean = true,
        clampClearance: ((Float, Float, Float, Float) -> Float)? = null,
        fpOutwardClearance: ((Float, Float, Float, Float) -> Float)? = null,
        capStart: Boolean = false,
        capEnd: Boolean = false,
        allowConcaveIslandPinch: Boolean = true,
        emitSmoothQuad: ((
            x0: Float, y0: Float, z0: Float, n0x: Float, n0y: Float, n0z: Float, u0: Float, v0: Float,
            x1: Float, y1: Float, z1: Float, n1x: Float, n1y: Float, n1z: Float, u1: Float, v1: Float,
            x2: Float, y2: Float, z2: Float, n2x: Float, n2y: Float, n2z: Float, u2: Float, v2: Float,
            x3: Float, y3: Float, z3: Float, n3x: Float, n3y: Float, n3z: Float, u3: Float, v3: Float,
            r: Float, g: Float, b: Float, matBias: Float
        ) -> Unit)? = null
    ) {
        if (nodes.size < 2) return

        fun emitUpQuad(
            x0: Float, y0: Float, z0: Float, u0: Float, v0: Float,
            x1: Float, y1: Float, z1: Float, u1: Float, v1: Float,
            x2: Float, y2: Float, z2: Float, u2: Float, v2: Float,
            x3: Float, y3: Float, z3: Float, u3: Float, v3: Float,
            r: Float, g: Float, b: Float, matBias: Float
        ) {
            fun emitCheckedUpTri(
                ax: Float, ay: Float, az: Float, au: Float, av: Float,
                bx: Float, by: Float, bz: Float, bu: Float, bv: Float,
                cx: Float, cy: Float, cz: Float, cu: Float, cv: Float
            ) {
                val e1x = bx - ax; val e1y = by - ay; val e1z = bz - az
                val e2x = cx - ax; val e2y = cy - ay; val e2z = cz - az
                val nx = e1y * e2z - e1z * e2y
                val ny = e1z * e2x - e1x * e2z
                val nz = e1x * e2y - e1y * e2x
                val nLen = kotlin.math.sqrt(nx * nx + ny * ny + nz * nz)
                if (nLen < 1e-6f) return
                // Reject degenerate vertical slivers created when an island/drain tapers to 0m on a sloped ramp
                if (abs(ny) < 0.65f * nLen) return
                if (ny > 0f) {
                    emitTri(ax, ay, az, au, av, bx, by, bz, bu, bv, cx, cy, cz, cu, cv, 0f, 1f, 0f, r, g, b, matBias)
                } else {
                    emitTri(ax, ay, az, au, av, cx, cy, cz, cu, cv, bx, by, bz, bu, bv, 0f, 1f, 0f, r, g, b, matBias)
                }
            }
            emitCheckedUpTri(x0, y0, z0, u0, v0, x1, y1, z1, u1, v1, x2, y2, z2, u2, v2)
            emitCheckedUpTri(x0, y0, z0, u0, v0, x2, y2, z2, u2, v2, x3, y3, z3, u3, v3)
        }

        // 1. Subdivide curves cleanly (>= 24 segments per 90 deg + exact 2.0m Y/B kerb stripe boundaries)
        val maxStepRad = (PI.toFloat() * 0.5f) / CURVE_SUBDIVS_PER_QUARTER_TURN.coerceAtLeast(24)
        val dense = ArrayList<RailSample>(nodes.size * 3)
        for (i in 0 until nodes.lastIndex) {
            val a = nodes[i]
            val b = nodes[i + 1]
            val segLen = hypot(b.x - a.x, b.z - a.z)
            if (segLen < 0.015f) continue

            val dot = (a.outX * b.outX + a.outZ * b.outZ).coerceIn(-1f, 1f)
            val turnRad = acos(dot)
            val spanD = b.distM - a.distM
            val angSteps = if (turnRad > 0.012f) ceil(turnRad / maxStepRad).toInt().coerceIn(2, 64) else 1
            val lenSteps = if (spanD <= 0.04f && segLen > 3.5f) ceil(segLen / 3.0f).toInt().coerceAtMost(8) else 1
            val subSteps = max(angSteps, lenSteps)

            val ts = ArrayList<Float>(subSteps + 6)
            for (k in 0 until subSteps) ts.add(k.toFloat() / subSteps)

            if (spanD > 0.04f) {
                val g0 = a.distM + stripeDistOffsetM
                val g1 = b.distM + stripeDistOffsetM
                var sb = (floor(g0 / KERB_STRIPE_PITCH_M) + 1f) * KERB_STRIPE_PITCH_M
                while (sb < g1 - 0.02f) {
                    val t = ((sb - g0) / spanD).coerceIn(0f, 1f)
                    if (t > 0.008f && t < 0.992f) ts.add(t)
                    sb += KERB_STRIPE_PITCH_M
                }
            }
            ts.sort()

            var prevT = -1f
            for (t in ts) {
                if (t - prevT < 0.004f) continue
                prevT = t
                val sample = makeSample(a, b, t)
                val last = dense.lastOrNull()
                if (last != null &&
                    hypot(sample.baseX - last.baseX, sample.baseZ - last.baseZ) < 0.008f &&
                    (sample.ox * last.ox + sample.oz * last.oz) > 0.9995f
                ) {
                    continue
                }
                dense.add(sample)
            }
            if (i == nodes.lastIndex - 1) {
                val endSample = makeSample(a, b, 1f)
                val last = dense.lastOrNull()
                if (last != null &&
                    hypot(endSample.baseX - last.baseX, endSample.baseZ - last.baseZ) < 0.008f &&
                    (endSample.ox * last.ox + endSample.oz * last.oz) > 0.9995f
                ) {
                    dense[dense.lastIndex] = endSample
                } else {
                    dense.add(endSample)
                }
            }
        }
        if (dense.size < 2) return

        // Smooth external clearance along arclength (including any clampClearance callback)
        val m = dense.size
        val rawClearArr = FloatArray(m) { i ->
            val s = dense[i]
            var c = s.maxClearR.coerceAtLeast(KERB_WIDTH_M)
            if (clampClearance != null) {
                c = min(c, clampClearance(s.baseX, s.baseZ, s.ox, s.oz)).coerceAtLeast(KERB_WIDTH_M)
            }
            c
        }
        // Work on capped effective clearance so 999f open stretches don't pull sharp spikes next to walls/corners
        val clearCap = TOTAL_WITH_ISLAND_M + 3.0f
        val clearArr = FloatArray(m) { i -> min(rawClearArr[i], clearCap) }
        fun smoothExternalTaper() {
            for (i in 1 until m) {
                val ds = hypot(dense[i].baseX - dense[i - 1].baseX, dense[i].baseZ - dense[i - 1].baseZ)
                clearArr[i] = min(clearArr[i], clearArr[i - 1] + 0.42f * ds)
            }
            for (i in m - 2 downTo 0) {
                val ds = hypot(dense[i + 1].baseX - dense[i].baseX, dense[i + 1].baseZ - dense[i].baseZ)
                clearArr[i] = min(clearArr[i], clearArr[i + 1] + 0.42f * ds)
            }
        }
        smoothExternalTaper()
        if (closed && m > 2) {
            val seam = min(clearArr[0], clearArr[m - 1])
            clearArr[0] = seam
            clearArr[m - 1] = seam
            smoothExternalTaper()
        }
        // C2 smooth clearance transitions (strictly <= rawClearArr so we never encroach on walls or adjacent roads;
        // bounded to short/dense steps <= 2.5m so 5m straight highway frames never bleed tapers 40m from driveways)
        if (m >= 4) {
            repeat(3) {
                val prev = clearArr.copyOf()
                for (i in 1 until m - 1) {
                    val dsL = hypot(dense[i].baseX - dense[i - 1].baseX, dense[i].baseZ - dense[i - 1].baseZ)
                    val dsR = hypot(dense[i + 1].baseX - dense[i].baseX, dense[i + 1].baseZ - dense[i].baseZ)
                    if (dsL > 2.5f && dsR > 2.5f) continue
                    val sm = 0.25f * prev[i - 1] + 0.50f * prev[i] + 0.25f * prev[i + 1]
                    clearArr[i] = min(rawClearArr[i], sm).coerceAtLeast(KERB_WIDTH_M)
                }
            }
        }

        // Smooth island taper transitions strictly on dense corner/threshold samples (dsL + dsR <= 2.2m)
        // while keeping full open-road islands (>= 3.455m) and coarse highway stretches untouched.
        val rawWantIsl = FloatArray(m) { i ->
            val s = dense[i]
            val availForIsl = (clearArr[i] - TOTAL_WIDTH_M).coerceAtLeast(0f)
            min(s.desiredIslandW.coerceAtLeast(0f), availForIsl)
        }
        val effWantIsl = rawWantIsl.copyOf()
        if (m >= 4) {
            repeat(3) {
                val prev = effWantIsl.copyOf()
                for (i in 1 until m - 1) {
                    if (rawWantIsl[i] >= ISLAND_WIDTH_M - 0.12f) continue
                    val dsL = hypot(dense[i].baseX - dense[i - 1].baseX, dense[i].baseZ - dense[i - 1].baseZ)
                    val dsR = hypot(dense[i + 1].baseX - dense[i].baseX, dense[i + 1].baseZ - dense[i].baseZ)
                    if (dsL + dsR > 1.85f) continue
                    val sm = 0.25f * prev[i - 1] + 0.50f * prev[i] + 0.25f * prev[i + 1]
                    effWantIsl[i] = min(rawWantIsl[i], sm).coerceAtLeast(0f)
                }
            }
        }
        for (i in 0 until m) {
            if (effWantIsl[i] < 0.08f) effWantIsl[i] = 0f
        }

        // 2. Compute curb rails (kc, kw) and single master outer paving outline (fp)
        for (i in 0 until m) {
            val s = dense[i]
            val c = clearArr[i].coerceAtLeast(KERB_WIDTH_M)
            val kcOff = min(KERB_CHAMFER_M, c * 0.22f)
            val kwOff = min(KERB_WIDTH_M, c)
            val availAfterKerb = (c - kwOff).coerceAtLeast(0f)

            val wantIsl = effWantIsl[i]
            val totalWant = wantIsl + DRAIN_WIDTH_M + FOOTPATH_WIDTH_M
            val outerAfterKerb = min(availAfterKerb, totalWant)
            val fpEndOff = kwOff + outerAfterKerb

            s.kcX = s.baseX + s.ox * kcOff; s.kcZ = s.baseZ + s.oz * kcOff
            s.kwX = s.baseX + s.ox * kwOff; s.kwZ = s.baseZ + s.oz * kwOff
            s.fpX = s.baseX + s.ox * fpEndOff; s.fpZ = s.baseZ + s.oz * fpEndOff
            s.canSkirtRaw = emitSkirtWhenClear &&
                s.maxClearR > KERB_WIDTH_M + 0.25f &&
                outerAfterKerb > 0.25f &&
                (fpOutwardClearance != null || rawClearArr[i] >= fpEndOff + 0.10f)
        }

        // 3. Prune 2D XZ self-intersections on curb rails (kc, kw) and master outer paving outline (fp)
        pruneOffsetRail(dense, 0)
        pruneOffsetRail(dense, 1)
        val fpCollapsed = pruneOffsetRail(dense, 4)

        // Round ONLY collapsed / sharp concave V-corners on fp using uniform Bezier arc-length LUT
        // redistribution so curves never stack vertices, shear triangles, or balloon island width.
        if (allowConcaveIslandPinch) {
            smoothConcaveCornersOnFp(dense, closed, clearArr, effWantIsl, fpCollapsed, fpOutwardClearance)
        }

        // Ensure closed loop seam vertices weld identically
        if (closed && m > 2) {
            val f = dense[0]; val l = dense[m - 1]
            val mkcX = (f.kcX + l.kcX) * 0.5f; val mkcZ = (f.kcZ + l.kcZ) * 0.5f
            val mkwX = (f.kwX + l.kwX) * 0.5f; val mkwZ = (f.kwZ + l.kwZ) * 0.5f
            val mfpX = (f.fpX + l.fpX) * 0.5f; val mfpZ = (f.fpZ + l.fpZ) * 0.5f
            f.kcX = mkcX; f.kcZ = mkcZ; l.kcX = mkcX; l.kcZ = mkcZ
            f.kwX = mkwX; f.kwZ = mkwZ; l.kwX = mkwX; l.kwZ = mkwZ
            f.fpX = mfpX; f.fpZ = mfpZ; l.fpX = mfpX; l.fpZ = mfpZ
        }

        // 4. Derive storm drain (`dw`, 0.62m) and signboard island (`isl`) concentrically inward from the
        //    smooth rounded `fp` outline (expanding curvature inward -> zero self-crossings, exact widths!).
        deriveInteriorLayersFromMasterOutline(dense, effWantIsl, closed)

        // 5. Inset outer grass/laterite border (`fp -> sk`) directly from the smooth rounded `fp` outward normal
        deriveOuterGrassBorderFromFp(dense, closed, clearArr, fpOutwardClearance)

        // 6. Emit watertight geometry along the unified ribbon with smooth normals on curved curbs
        val kerbNY = 0.316f
        val kerbNLat = 0.949f // unit normal facing road (-ox, +0.316, -oz) along 1:3 chamfer
        val skirtNY = 0.91f
        val skirtNLat = 0.415f
        for (k in 0 until m - 1) {
            val s0 = dense[k]
            val s1 = dense[k + 1]
            val segLen = hypot(s1.baseX - s0.baseX, s1.baseZ - s0.baseZ)
            if (segLen < 1e-4f && hypot(s1.kwX - s0.kwX, s1.kwZ - s0.kwZ) < 1e-4f) continue

            val d0 = s0.distM
            val d1 = s1.distM
            val gdMid = (d0 + d1) * 0.5f + stripeDistOffsetM
            val stripeIdx = floor(gdMid / KERB_STRIPE_PITCH_M).toInt()
            val isYellow = (stripeIdx and 1) == 0
            val kr = if (isYellow) KERB_YELLOW_R else KERB_BLACK_R
            val kg = if (isYellow) KERB_YELLOW_G else KERB_BLACK_G
            val kb = if (isYellow) KERB_YELLOW_B else KERB_BLACK_B

            val topY0 = s0.baseY + KERB_RISE_M * s0.kerbScale
            val topY1 = s1.baseY + KERB_RISE_M * s1.kerbScale

            // (A) Continuous 0.15m yellow/black curb inner chamfer riser (smooth normals along curves)
            if (emitSmoothQuad != null) {
                val n0x = -s0.ox * kerbNLat; val n0z = -s0.oz * kerbNLat
                val n1x = -s1.ox * kerbNLat; val n1z = -s1.oz * kerbNLat
                emitSmoothQuad(
                    s0.baseX, s0.baseY, s0.baseZ, n0x, kerbNY, n0z, 0f, d0,
                    s0.kcX, topY0, s0.kcZ, n0x, kerbNY, n0z, 0.35f, d0,
                    s1.kcX, topY1, s1.kcZ, n1x, kerbNY, n1z, 0.35f, d1,
                    s1.baseX, s1.baseY, s1.baseZ, n1x, kerbNY, n1z, 0f, d1,
                    kr, kg, kb, kerbMat
                )
            } else {
                emitAutoQuad(
                    s0.baseX, s0.baseY, s0.baseZ, 0f, d0,
                    s0.kcX, topY0, s0.kcZ, 0.35f, d0,
                    s1.kcX, topY1, s1.kcZ, 0.35f, d1,
                    s1.baseX, s1.baseY, s1.baseZ, 0f, d1,
                    kr, kg, kb, kerbMat, false
                )
            }
            // (B) Continuous 0.15m yellow/black curb top face
            emitUpQuad(
                s0.kcX, topY0, s0.kcZ, 0.35f, d0,
                s0.kwX, topY0, s0.kwZ, 1.0f, d0,
                s1.kwX, topY1, s1.kwZ, 1.0f, d1,
                s1.kcX, topY1, s1.kcZ, 0.35f, d1,
                kr, kg, kb, kerbMat
            )
        }

        // Coalesce collinear straight runs (<= 24m, <= 0.4mm chord error) for non-striped strips
        // (C) island, (D) drain, (E) footpath, and (F) outer grass border skirt so straight highways
        // use 4x fewer triangles while preserving exact sub-millimeter geometry and linear UVs.
        // The southern corridor has a local cut surface, not the sea-level ground plane.
        fun skirtY(s: RailSample) = if ((s.baseZ <= -5398f && s.baseX > 2500f) || (s.baseZ > 1450f && s.baseX > 120f))
            s.baseY - 0.72f else min(s.baseY - 0.16f, -0.10f)
        fun isLinearStripRun(
            startIdx: Int,
            endIdx: Int,
            inX: (RailSample) -> Float,
            inZ: (RailSample) -> Float,
            outX: (RailSample) -> Float,
            outZ: (RailSample) -> Float,
            checkSkirt: Boolean
        ): Boolean {
            if (endIdx <= startIdx + 1) return true
            val a = dense[startIdx]
            val b = dense[endIdx]
            val span = b.distM - a.distM
            if (span < 1e-4f || span > 24.0f) return false
            val invSpan = 1f / span
            val ax0 = inX(a); val az0 = inZ(a); val ax1 = outX(a); val az1 = outZ(a)
            val bx0 = inX(b); val bz0 = inZ(b); val bx1 = outX(b); val bz1 = outZ(b)
            val ayTop = a.baseY + KERB_RISE_M * a.kerbScale
            val byTop = b.baseY + KERB_RISE_M * b.kerbScale
            val aySk = if (checkSkirt) skirtY(a) else 0f
            val bySk = if (checkSkirt) skirtY(b) else 0f
            for (j in (startIdx + 1) until endIdx) {
                val sj = dense[j]
                val t = (sj.distM - a.distM) * invSpan
                if (t < 0f || t > 1f) return false
                if (abs(inX(sj) - (ax0 + (bx0 - ax0) * t)) > 0.0004f) return false
                if (abs(inZ(sj) - (az0 + (bz0 - az0) * t)) > 0.0004f) return false
                if (abs(outX(sj) - (ax1 + (bx1 - ax1) * t)) > 0.0004f) return false
                if (abs(outZ(sj) - (az1 + (bz1 - az1) * t)) > 0.0004f) return false
                val jyTop = sj.baseY + KERB_RISE_M * sj.kerbScale
                if (abs(jyTop - (ayTop + (byTop - ayTop) * t)) > 0.0004f) return false
                if (checkSkirt) {
                    val jySk = skirtY(sj)
                    if (abs(jySk - (aySk + (bySk - aySk) * t)) > 0.0004f) return false
                    if (abs(sj.skNx - a.skNx) > 0.002f || abs(sj.skNz - a.skNz) > 0.002f) return false
                }
            }
            if (checkSkirt && (abs(b.skNx - a.skNx) > 0.002f || abs(b.skNz - a.skNz) > 0.002f)) return false
            if (checkSkirt &&
                min(hypot(a.skX - a.fpX, a.skZ - a.fpZ), hypot(b.skX - b.fpX, b.skZ - b.fpZ)) < 0.17f &&
                span > 1.8f
            ) return false
            return true
        }

        // (C) Continuous welded grey signboard island surface
        run {
            var k = 0
            while (k < m - 1) {
                val s0 = dense[k]
                val sNext = dense[k + 1]
                if (!s0.hasIsland && !sNext.hasIsland) {
                    k++
                    continue
                }
                if (s0.hasIsland != sNext.hasIsland && abs(sNext.distM - s0.distM) < 0.05f) {
                    k++
                    continue
                }
                var end = k + 1
                if (s0.hasIsland && sNext.hasIsland) {
                    while (end + 1 < m &&
                        dense[end + 1].hasIsland &&
                        isLinearStripRun(k, end + 1, { it.kwX }, { it.kwZ }, { it.islX }, { it.islZ }, false)
                    ) {
                        end++
                    }
                }
                val s1 = dense[end]
                val topY0 = s0.baseY + KERB_RISE_M * s0.kerbScale
                val topY1 = s1.baseY + KERB_RISE_M * s1.kerbScale
                emitUpQuad(
                    s0.kwX, topY0, s0.kwZ, 0f, s0.distM,
                    s0.islX, topY0, s0.islZ, 1f, s0.distM,
                    s1.islX, topY1, s1.islZ, 1f, s1.distM,
                    s1.kwX, topY1, s1.kwZ, 0f, s1.distM,
                    ISLAND_CONCRETE_R, ISLAND_CONCRETE_G, ISLAND_CONCRETE_B, islandMat
                )
                k = end
            }
        }

        // (D) Welded concrete storm drain channel (strictly uniform drain slab, no stray yellow patches)
        run {
            var k = 0
            while (k < m - 1) {
                val s0 = dense[k]
                val sNext = dense[k + 1]
                if (!s0.hasDrain && !sNext.hasDrain) {
                    k++
                    continue
                }
                if (s0.hasDrain != sNext.hasDrain && abs(sNext.distM - s0.distM) < 0.05f) {
                    k++
                    continue
                }
                val useTactile = s0.tactile || sNext.tactile
                var end = k + 1
                if (s0.hasDrain && sNext.hasDrain && s0.tactile == sNext.tactile) {
                    while (end + 1 < m &&
                        dense[end + 1].hasDrain &&
                        dense[end + 1].tactile == s0.tactile &&
                        isLinearStripRun(k, end + 1, { it.islX }, { it.islZ }, { it.dwX }, { it.dwZ }, false)
                    ) {
                        end++
                    }
                }
                val s1 = dense[end]
                val topY0 = s0.baseY + KERB_RISE_M * s0.kerbScale
                val topY1 = s1.baseY + KERB_RISE_M * s1.kerbScale
                emitUpQuad(
                    s0.islX, topY0, s0.islZ, 0f, s0.distM,
                    s0.dwX, topY0, s0.dwZ, 1f, s0.distM,
                    s1.dwX, topY1, s1.dwZ, 1f, s1.distM,
                    s1.islX, topY1, s1.islZ, 0f, s1.distM,
                    DRAIN_SLAB_R, DRAIN_SLAB_G, DRAIN_SLAB_B,
                    if (useTactile) tactileMat else drainMat
                )
                k = end
            }
        }

        // (E) Welded interlocking brick footpath (exact shared vertices at topY0/topY1)
        run {
            var k = 0
            while (k < m - 1) {
                val s0 = dense[k]
                val sNext = dense[k + 1]
                if (!s0.hasFootpath && !sNext.hasFootpath) {
                    k++
                    continue
                }
                if (s0.hasFootpath != sNext.hasFootpath && abs(sNext.distM - s0.distM) < 0.05f) {
                    k++
                    continue
                }
                var end = k + 1
                if (s0.hasFootpath && sNext.hasFootpath) {
                    while (end + 1 < m &&
                        dense[end + 1].hasFootpath &&
                        isLinearStripRun(k, end + 1, { it.dwX }, { it.dwZ }, { it.fpX }, { it.fpZ }, false)
                    ) {
                        end++
                    }
                }
                val s1 = dense[end]
                val topY0 = s0.baseY + KERB_RISE_M * s0.kerbScale
                val topY1 = s1.baseY + KERB_RISE_M * s1.kerbScale
                emitUpQuad(
                    s0.dwX, topY0, s0.dwZ, 0f, s0.distM,
                    s0.fpX, topY0, s0.fpZ, 1f, s0.distM,
                    s1.fpX, topY1, s1.fpZ, 1f, s1.distM,
                    s1.dwX, topY1, s1.dwZ, 0f, s1.distM,
                    FOOTPATH_R, FOOTPATH_G, FOOTPATH_B, footpathMat
                )
                k = end
            }
        }

        // (F) Smooth inset outer terrain border sloping cleanly below Y=0.00 grass plane (zero jagged cuts or dropouts)
        run {
            var k = 0
            while (k < m - 1) {
                val s0 = dense[k]
                val sNext = dense[k + 1]
                if (s0.hasSkirt && sNext.hasSkirt) {
                    var end = k + 1
                    while (end + 1 < m &&
                        dense[end + 1].hasSkirt &&
                        isLinearStripRun(k, end + 1, { it.fpX }, { it.fpZ }, { it.skX }, { it.skZ }, true)
                    ) {
                        end++
                    }
                    val s1 = dense[end]
                    val topY0 = s0.baseY + KERB_RISE_M * s0.kerbScale
                    val topY1 = s1.baseY + KERB_RISE_M * s1.kerbScale
                    val gY0 = skirtY(s0)
                    val gY1 = skirtY(s1)
                    val fpSpan = hypot(s1.fpX - s0.fpX, s1.fpZ - s0.fpZ)
                    val skSpan = hypot(s1.skX - s0.skX, s1.skZ - s0.skZ)
                    val diag01 = hypot(s1.skX - s0.fpX, s1.skZ - s0.fpZ)
                    val diag10 = hypot(s0.skX - s1.fpX, s0.skZ - s1.fpZ)
                    val maxSpan = max(max(fpSpan, skSpan), max(diag01, diag10))
                    val minSkW = min(hypot(s0.skX - s0.fpX, s0.skZ - s0.fpZ), hypot(s1.skX - s1.fpX, s1.skZ - s1.fpZ))
                    val a2A = abs((s0.skX - s0.fpX) * (s1.skZ - s0.fpZ) - (s0.skZ - s0.fpZ) * (s1.skX - s0.fpX))
                    val a2B = abs((s1.skX - s0.fpX) * (s1.fpZ - s0.fpZ) - (s1.skZ - s0.fpZ) * (s1.fpX - s0.fpX))
                    val minAlt = min(a2A, a2B) / maxSpan.coerceAtLeast(1e-4f)
                    val splitSteps = if (maxSpan > 1.9f && (minSkW < 0.26f || minAlt < 0.22f)) {
                        ceil(maxSpan / 1.35f).toInt().coerceIn(2, 12)
                    } else 1
                    val sn0x = s0.skNx * skirtNLat; val sn0z = s0.skNz * skirtNLat
                    val sn1x = s1.skNx * skirtNLat; val sn1z = s1.skNz * skirtNLat
                    for (st in 0 until splitSteps) {
                        val u0 = st.toFloat() / splitSteps
                        val u1 = (st + 1).toFloat() / splitSteps
                        val fpX0 = s0.fpX + (s1.fpX - s0.fpX) * u0; val fpZ0 = s0.fpZ + (s1.fpZ - s0.fpZ) * u0
                        val fpX1 = s0.fpX + (s1.fpX - s0.fpX) * u1; val fpZ1 = s0.fpZ + (s1.fpZ - s0.fpZ) * u1
                        val skX0 = s0.skX + (s1.skX - s0.skX) * u0; val skZ0 = s0.skZ + (s1.skZ - s0.skZ) * u0
                        val skX1 = s0.skX + (s1.skX - s0.skX) * u1; val skZ1 = s0.skZ + (s1.skZ - s0.skZ) * u1
                        val ty0 = topY0 + (topY1 - topY0) * u0; val ty1 = topY0 + (topY1 - topY0) * u1
                        val gy0 = gY0 + (gY1 - gY0) * u0; val gy1 = gY0 + (gY1 - gY0) * u1
                        val d0 = s0.distM + (s1.distM - s0.distM) * u0; val d1 = s0.distM + (s1.distM - s0.distM) * u1
                        if (emitSmoothQuad != null) {
                            val mx0 = sn0x + (sn1x - sn0x) * u0; val mz0 = sn0z + (sn1z - sn0z) * u0
                            val mx1 = sn0x + (sn1x - sn0x) * u1; val mz1 = sn0z + (sn1z - sn0z) * u1
                            emitSmoothQuad(
                                fpX0, ty0, fpZ0, mx0, skirtNY, mz0, 0f, d0,
                                skX0, gy0, skZ0, mx0, skirtNY, mz0, 1f, d0,
                                skX1, gy1, skZ1, mx1, skirtNY, mz1, 1f, d1,
                                fpX1, ty1, fpZ1, mx1, skirtNY, mz1, 0f, d1,
                                LATERITE_R, LATERITE_G, LATERITE_B, lateriteMat
                            )
                        } else {
                            emitAutoQuad(
                                fpX0, ty0, fpZ0, 0f, d0,
                                skX0, gy0, skZ0, 1f, d0,
                                skX1, gy1, skZ1, 1f, d1,
                                fpX1, ty1, fpZ1, 0f, d1,
                                LATERITE_R, LATERITE_G, LATERITE_B, lateriteMat, true
                            )
                        }
                    }
                    k = end
                } else {
                    k++
                }
            }
        }

        // 7. Rounded / tapered continuous yellow-black curb end-caps at deliberate gaps (driveways, portals)
        if (!closed && m >= 2) {
            fun emitEndReturnCurb(endSample: RailSample, adjacentSample: RailSample) {
                if (endSample.kerbScale <= 0.08f) return
                val outTotal = hypot(endSample.fpX - endSample.baseX, endSample.fpZ - endSample.baseZ)
                if (outTotal < 0.28f) return
                val txRaw = endSample.baseX - adjacentSample.baseX
                val tzRaw = endSample.baseZ - adjacentSample.baseZ
                val tLen = hypot(txRaw, tzRaw).coerceAtLeast(1e-4f)
                val capDirX = txRaw / tLen
                val capDirZ = tzRaw / tLen
                val h = KERB_RISE_M * endSample.kerbScale
                val topY = endSample.baseY + h
                val cornerR = min(0.45f, outTotal * 0.22f).coerceAtLeast(KERB_WIDTH_M)
                val segSteps = 8
                val distBase = endSample.distM + stripeDistOffsetM

                val outDirX = (endSample.fpX - endSample.baseX) / outTotal
                val outDirZ = (endSample.fpZ - endSample.baseZ) / outTotal
                val pivotX = endSample.baseX + outDirX * cornerR
                val pivotZ = endSample.baseZ + outDirZ * cornerR

                val arcPts = ArrayList<Pair<Float, Float>>(segSteps + 2)
                val arcNorms = ArrayList<Pair<Float, Float>>(segSteps + 2)
                for (st in 0..segSteps) {
                    val ang = (st.toFloat() / segSteps) * (PI.toFloat() * 0.5f)
                    val ca = kotlin.math.cos(ang)
                    val sa = sin(ang)
                    val nx = -outDirX * ca + capDirX * sa
                    val nz = -outDirZ * ca + capDirZ * sa
                    val nLen = hypot(nx, nz).coerceAtLeast(1e-4f)
                    val unx = nx / nLen
                    val unz = nz / nLen
                    arcPts.add((pivotX + unx * cornerR) to (pivotZ + unz * cornerR))
                    arcNorms.add(unx to unz)
                }
                // Straight curbed return along the entire transverse end out to fp (plus matching outer return seal)
                val endX = endSample.fpX + capDirX * cornerR
                val endZ = endSample.fpZ + capDirZ * cornerR
                arcPts.add(endX to endZ)
                arcNorms.add(capDirX to capDirZ)

                var vAcc = distBase
                for (idx in 0 until arcPts.lastIndex) {
                    val (x0, z0) = arcPts[idx]
                    val (x1, z1) = arcPts[idx + 1]
                    val (nx0, nz0) = arcNorms[idx]
                    val (nx1, nz1) = arcNorms[idx + 1]
                    val segD = hypot(x1 - x0, z1 - z0)
                    if (segD < 0.01f) continue
                    val vNext = vAcc + segD
                    val isYellow = (floor((vAcc + vNext) * 0.5f / KERB_STRIPE_PITCH_M).toInt() and 1) == 0
                    val kr = if (isYellow) KERB_YELLOW_R else KERB_BLACK_R
                    val kg = if (isYellow) KERB_YELLOW_G else KERB_BLACK_G
                    val kb = if (isYellow) KERB_YELLOW_B else KERB_BLACK_B

                    val ix0 = x0 - nx0 * KERB_CHAMFER_M
                    val iz0 = z0 - nz0 * KERB_CHAMFER_M
                    val ix1 = x1 - nx1 * KERB_CHAMFER_M
                    val iz1 = z1 - nz1 * KERB_CHAMFER_M
                    val tx0 = x0 - nx0 * KERB_WIDTH_M
                    val tz0 = z0 - nz0 * KERB_WIDTH_M
                    val tx1 = x1 - nx1 * KERB_WIDTH_M
                    val tz1 = z1 - nz1 * KERB_WIDTH_M

                    emitAutoQuad(
                        x0, endSample.baseY, z0, 0f, vAcc,
                        ix0, topY, iz0, 0.35f, vAcc,
                        ix1, topY, iz1, 0.35f, vNext,
                        x1, endSample.baseY, z1, 0f, vNext,
                        kr, kg, kb, kerbMat, false
                    )
                    emitUpQuad(
                        ix0, topY, iz0, 0.35f, vAcc,
                        tx0, topY, tz0, 1.0f, vAcc,
                        tx1, topY, tz1, 1.0f, vNext,
                        ix1, topY, iz1, 0.35f, vNext,
                        kr, kg, kb, kerbMat
                    )
                    if (idx < segSteps) {
                        emitTri(
                            pivotX, topY, pivotZ, 0.5f, vAcc,
                            tx0, topY, tz0, 0f, vAcc,
                            tx1, topY, tz1, 1f, vNext,
                            0f, 1f, 0f,
                            if (endSample.hasIsland) ISLAND_CONCRETE_R else FOOTPATH_R,
                            if (endSample.hasIsland) ISLAND_CONCRETE_G else FOOTPATH_G,
                            if (endSample.hasIsland) ISLAND_CONCRETE_B else FOOTPATH_B,
                            if (endSample.hasIsland) islandMat else footpathMat
                        )
                    } else {
                        val sInX = pivotX; val sInZ = pivotZ
                        val sOutX = endSample.fpX; val sOutZ = endSample.fpZ
                        val spanX = sOutX - sInX
                        val spanZ = sOutZ - sInZ
                        val spanLen = hypot(spanX, spanZ)
                        if (spanLen > 0.01f) {
                            val ux = spanX / spanLen
                            val uz = spanZ / spanLen
                            val offX = tx0 - sInX
                            val offZ = tz0 - sInZ
                            val tIsl = if (endSample.hasIsland) {
                                (((endSample.islX - sInX) * ux + (endSample.islZ - sInZ) * uz) / spanLen).coerceIn(0f, 1f)
                            } else 0f
                            val tDw = if (endSample.hasDrain) {
                                (((endSample.dwX - sInX) * ux + (endSample.dwZ - sInZ) * uz) / spanLen).coerceIn(tIsl, 1f)
                            } else tIsl

                            fun emitCapBand(t0: Float, t1: Float, r: Float, g: Float, b: Float, mat: Float) {
                                if (t1 - t0 < 1e-3f) return
                                val aX = sInX + spanX * t0; val aZ = sInZ + spanZ * t0
                                val bX = sInX + spanX * t1; val bZ = sInZ + spanZ * t1
                                val aTx = aX + offX; val aTz = aZ + offZ
                                val bTx = bX + offX; val bTz = bZ + offZ
                                emitUpQuad(
                                    aX, topY, aZ, 0f, vAcc,
                                    bX, topY, bZ, 1f, vAcc,
                                    bTx, topY, bTz, 1f, vNext,
                                    aTx, topY, aTz, 0f, vNext,
                                    r, g, b, mat
                                )
                            }
                            if (tIsl > 1e-3f) {
                                emitCapBand(0f, tIsl, ISLAND_CONCRETE_R, ISLAND_CONCRETE_G, ISLAND_CONCRETE_B, islandMat)
                            }
                            if (tDw - tIsl > 1e-3f) {
                                emitCapBand(tIsl, tDw, DRAIN_SLAB_R, DRAIN_SLAB_G, DRAIN_SLAB_B, drainMat)
                            }
                            if (1f - tDw > 1e-3f) {
                                emitCapBand(tDw, 1f, FOOTPATH_R, FOOTPATH_G, FOOTPATH_B, footpathMat)
                            }
                        }
                        // Seal the short outer return side face (endX -> endSample.fpX) in yellow/black curb
                        val outerReturnLen = hypot(endX - sOutX, endZ - sOutZ)
                        if (outerReturnLen > 0.02f) {
                            val vEnd = vNext + outerReturnLen
                            emitAutoQuad(
                                endX, endSample.baseY, endZ, 0f, vNext,
                                tx1, topY, tz1, 0.35f, vNext,
                                sOutX, topY, sOutZ, 0.35f, vEnd,
                                sOutX + outDirX * KERB_CHAMFER_M, endSample.baseY, sOutZ + outDirZ * KERB_CHAMFER_M, 0f, vEnd,
                                kr, kg, kb, kerbMat, false
                            )
                        }
                    }
                    vAcc = vNext
                }
            }
            if (capStart) emitEndReturnCurb(dense.first(), dense[1])
            if (capEnd) emitEndReturnCurb(dense.last(), dense[m - 2])
        }
    }

    /**
     * Computes globally winding-consistent smooth unit outward normals directly on [rail].
     */
    private fun computeSmoothPolylineOutwardNormals(
        samples: List<RailSample>,
        rail: Int,
        closed: Boolean,
        lookDistM: Float = 0.80f,
        smoothPasses: Int = 4
    ): Pair<FloatArray, FloatArray> {
        val n = samples.size
        val nx = FloatArray(n)
        val nz = FloatArray(n)
        if (n < 2) return nx to nz

        var crossSignAcc = 0f
        for (i in 0 until n) {
            val s = samples[i]
            val iPrev = if (i > 0) i - 1 else if (closed) n - 2 else 0
            val iNext = if (i < n - 1) i + 1 else if (closed) 1 else n - 1
            val (px, pz) = getRailXZ(samples[iPrev], rail)
            val (qx, qz) = getRailXZ(samples[iNext], rail)
            val tx = qx - px
            val tz = qz - pz
            if (hypot(tx, tz) > 0.05f) {
                crossSignAcc += (tz * s.ox - tx * s.oz)
            }
        }
        val windingSign = if (crossSignAcc >= 0f) 1f else -1f

        for (i in 0 until n) {
            val s = samples[i]
            val (cx, cz) = getRailXZ(s, rail)
            var iPrev = i
            var tries = 0
            val maxTries = min(64, n / 2 + 1)
            while (tries < maxTries) {
                val cand = if (iPrev > 0) iPrev - 1 else if (closed) n - 2 else break
                iPrev = cand
                tries++
                val (px, pz) = getRailXZ(samples[iPrev], rail)
                if (hypot(cx - px, cz - pz) >= lookDistM) break
            }
            var iNext = i
            tries = 0
            while (tries < maxTries) {
                val cand = if (iNext < n - 1) iNext + 1 else if (closed) 1 else break
                iNext = cand
                tries++
                val (qx, qz) = getRailXZ(samples[iNext], rail)
                if (hypot(qx - cx, qz - cz) >= lookDistM) break
            }
            val (px, pz) = getRailXZ(samples[iPrev], rail)
            val (qx, qz) = getRailXZ(samples[iNext], rail)
            val tx = qx - px
            val tz = qz - pz
            val tLen = hypot(tx, tz)
            if (tLen > 1e-3f) {
                nx[i] = windingSign * (tz / tLen)
                nz[i] = windingSign * (-tx / tLen)
            } else {
                nx[i] = s.ox
                nz[i] = s.oz
            }
        }

        repeat(smoothPasses) {
            val px = nx.copyOf()
            val pz = nz.copyOf()
            for (i in 0 until n) {
                val iL = if (i > 0) i - 1 else if (closed) n - 2 else 0
                val iR = if (i < n - 1) i + 1 else if (closed) 1 else n - 1
                val rx = 0.25f * px[iL] + 0.50f * px[i] + 0.25f * px[iR]
                val rz = 0.25f * pz[iL] + 0.50f * pz[i] + 0.25f * pz[iR]
                val rLen = hypot(rx, rz).coerceAtLeast(1e-4f)
                nx[i] = rx / rLen
                nz[i] = rz / rLen
            }
        }
        return nx to nz
    }

    /**
     * Rounds collapsed / angular concave corners on the master outer paving outline (`fp`)
     * using a uniform arc-length quadratic Bezier fillet mapped monotonically from `kw` arc-length,
     * eliminating stacked apex vertices, diagonal shear triangles, and excessive corner bloating
     * while preserving smooth straight roads and convex curves untouched.
     */
    private fun smoothConcaveCornersOnFp(
        samples: List<RailSample>,
        closed: Boolean,
        clearArr: FloatArray,
        effWantIsl: FloatArray,
        fpCollapsed: BooleanArray,
        fpOutwardClearance: ((Float, Float, Float, Float) -> Float)?
    ) {
        val n = samples.size
        if (n < 6) return

        val flagged = BooleanArray(n)
        for (i in 1 until n - 1) {
            val s = samples[i]
            val sPrev = samples[i - 1]
            val sNext = samples[i + 1]
            val baseStep0 = hypot(s.baseX - sPrev.baseX, s.baseZ - sPrev.baseZ)
            val baseStep1 = hypot(sNext.baseX - s.baseX, sNext.baseZ - s.baseZ)

            val bt0x = (s.baseX - sPrev.baseX) / baseStep0.coerceAtLeast(1e-4f)
            val bt0z = (s.baseZ - sPrev.baseZ) / baseStep0.coerceAtLeast(1e-4f)
            val bt1x = (sNext.baseX - s.baseX) / baseStep1.coerceAtLeast(1e-4f)
            val bt1z = (sNext.baseZ - s.baseZ) / baseStep1.coerceAtLeast(1e-4f)
            val baseConcave = (bt1x - bt0x) * s.ox + (bt1z - bt0z) * s.oz > 0.001f

            if (fpCollapsed[i]) {
                flagged[i] = true
                continue
            }
            if (hypot(s.fpX - sPrev.fpX, s.fpZ - sPrev.fpZ) < 0.025f &&
                hypot(s.kwX - sPrev.kwX, s.kwZ - sPrev.kwZ) > 0.025f
            ) {
                flagged[i] = true
                continue
            }

            var pIdx = i - 1
            var pSteps = 0
            while (pIdx > 0 && pSteps < 4 && hypot(s.fpX - samples[pIdx].fpX, s.fpZ - samples[pIdx].fpZ) < 0.14f) {
                pIdx--
                pSteps++
            }
            var nIdx = i + 1
            var nSteps = 0
            while (nIdx < n - 1 && nSteps < 4 && hypot(samples[nIdx].fpX - s.fpX, samples[nIdx].fpZ - s.fpZ) < 0.14f) {
                nIdx++
                nSteps++
            }

            val inDx = s.fpX - samples[pIdx].fpX
            val inDz = s.fpZ - samples[pIdx].fpZ
            val outDx = samples[nIdx].fpX - s.fpX
            val outDz = samples[nIdx].fpZ - s.fpZ
            val inLen = hypot(inDx, inDz)
            val outLen = hypot(outDx, outDz)
            if (inLen > 0.10f && outLen > 0.10f) {
                val uInX = inDx / inLen; val uInZ = inDz / inLen
                val uOutX = outDx / outLen; val uOutZ = outDz / outLen
                val dot = (uInX * uOutX + uInZ * uOutZ).coerceIn(-1f, 1f)
                val fpConcave = (uOutX - uInX) * s.ox + (uOutZ - uInZ) * s.oz > 0.12f
                if (dot < 0.913f && (fpConcave || baseConcave)) {
                    flagged[i] = true
                }
            }
        }

        val spans = ArrayList<Pair<Int, Int>>()
        var idx = 1
        while (idx < n - 1) {
            if (!flagged[idx]) {
                idx++
                continue
            }
            val start = idx
            var end = idx
            var scan = idx + 1
            while (scan < n - 1) {
                if (flagged[scan]) {
                    end = scan
                    scan++
                } else if (samples[scan].distM - samples[end].distM < 1.2f) {
                    scan++
                } else {
                    break
                }
            }
            spans.add(start to end)
            idx = end + 1
        }

        val origFpX = FloatArray(n) { samples[it].fpX }
        val origFpZ = FloatArray(n) { samples[it].fpZ }

        fun canonicalFromKwAt(j: Int): Float {
            val c = clearArr[j].coerceAtLeast(KERB_WIDTH_M)
            val avail = (c - KERB_WIDTH_M).coerceAtLeast(0f)
            return min(avail, effWantIsl[j] + DRAIN_WIDTH_M + FOOTPATH_WIDTH_M)
        }

        val smoothedRanges = ArrayList<Pair<Int, Int>>()
        var prevB = 1
        for ((rawStart, rawEnd) in spans) {
            // Estimate corner interior half-angle from incoming/outgoing tangents around the collapsed span
            var preIdx = (rawStart - 1).coerceAtLeast(0)
            while (preIdx > 0 && hypot(origFpX[rawStart] - origFpX[preIdx], origFpZ[rawStart] - origFpZ[preIdx]) < 0.8f) preIdx--
            var postIdx = (rawEnd + 1).coerceAtMost(n - 1)
            while (postIdx < n - 1 && hypot(origFpX[postIdx] - origFpX[rawEnd], origFpZ[postIdx] - origFpZ[rawEnd]) < 0.8f) postIdx++
            val inX = origFpX[rawStart] - origFpX[preIdx]; val inZ = origFpZ[rawStart] - origFpZ[preIdx]
            val outX = origFpX[postIdx] - origFpX[rawEnd]; val outZ = origFpZ[postIdx] - origFpZ[rawEnd]
            val inL = hypot(inX, inZ).coerceAtLeast(1e-4f)
            val outL = hypot(outX, outZ).coerceAtLeast(1e-4f)
            val turnDot = ((inX * outX + inZ * outZ) / (inL * outL)).coerceIn(-1f, 1f)
            val cosHalf = kotlin.math.sqrt(((1f + turnDot) * 0.5f).coerceIn(0f, 1f))
            val sinHalf = kotlin.math.sqrt(((1f - turnDot) * 0.5f).coerceIn(0f, 1f))
            // Target Bezier apex radius R_mid = L * cos(a/2)^2 / sin(a/2) >= 1.45m (well above 0.52m skirt width)
            // so concave corners stay cleanly rounded with 100% continuous grass border and zero corner dents.
            val legExtent = (1.45f * sinHalf / (cosHalf * cosHalf).coerceAtLeast(0.18f)).coerceIn(1.15f, 3.10f)

            var a = rawStart
            var accBack = 0f
            while (a > prevB && (accBack < legExtent || hypot(origFpX[rawStart] - origFpX[a], origFpZ[rawStart] - origFpZ[a]) < 0.30f)) {
                accBack += hypot(origFpX[a] - origFpX[a - 1], origFpZ[a] - origFpZ[a - 1])
                a--
                if (accBack >= 0.80f && !samples[a].canSkirtRaw) break
            }
            var b = rawEnd
            var accFwd = 0f
            while (b < n - 2 && (accFwd < legExtent || hypot(origFpX[b] - origFpX[rawEnd], origFpZ[b] - origFpZ[rawEnd]) < 0.30f)) {
                accFwd += hypot(origFpX[b + 1] - origFpX[b], origFpZ[b + 1] - origFpZ[b])
                b++
                if (accFwd >= 0.80f && !samples[b].canSkirtRaw) break
            }
            if (b - a < 2) continue
            prevB = b
            smoothedRanges.add(a to b)

            val ax = origFpX[a]; val az = origFpZ[a]
            val bx = origFpX[b]; val bz = origFpZ[b]
            val chordLen = hypot(bx - ax, bz - az)
            if (chordLen < 0.25f) continue

            var aPrev = (a - 1).coerceAtLeast(0)
            while (aPrev > 0 && hypot(ax - origFpX[aPrev], az - origFpZ[aPrev]) < 0.20f) aPrev--
            var bNext = (b + 1).coerceAtMost(n - 1)
            while (bNext < n - 1 && hypot(origFpX[bNext] - bx, origFpZ[bNext] - bz) < 0.20f) bNext++

            val tAxRaw = ax - origFpX[aPrev]; val tAzRaw = az - origFpZ[aPrev]
            val tBxRaw = origFpX[bNext] - bx; val tBzRaw = origFpZ[bNext] - bz
            val tALen = hypot(tAxRaw, tAzRaw)
            val tBLen = hypot(tBxRaw, tBzRaw)

            val midIdx = (rawStart + rawEnd) / 2
            var cx = origFpX[midIdx]
            var cz = origFpZ[midIdx]

            if (tALen > 0.05f && tBLen > 0.05f) {
                val uAx = tAxRaw / tALen; val uAz = tAzRaw / tALen
                val uBx = tBxRaw / tBLen; val uBz = tBzRaw / tBLen
                val denom = uAx * uBz - uAz * uBx
                if (abs(denom) > 0.12f) {
                    val qx = bx - ax; val qz = bz - az
                    val sHit = (qx * uBz - qz * uBx) / denom
                    val tHit = (qx * uAz - qz * uAx) / denom
                    val maxLegHit = max(chordLen * 1.25f, legExtent * 1.90f)
                    if (sHit > 0.08f && sHit < maxLegHit && tHit < -0.08f && -tHit < maxLegHit) {
                        val candCx = ax + uAx * sHit
                        val candCz = az + uAz * sHit
                        if (hypot(candCx - origFpX[midIdx], candCz - origFpZ[midIdx]) < legExtent * 1.35f) {
                            cx = candCx
                            cz = candCz
                        }
                    }
                }
            }

            // Build uniform arc-length LUT along the smooth quadratic Bezier [A -> C -> B]
            val lutSteps = 32
            val lutX = FloatArray(lutSteps + 1)
            val lutZ = FloatArray(lutSteps + 1)
            val lutCum = FloatArray(lutSteps + 1)
            for (k in 0..lutSteps) {
                val u = k.toFloat() / lutSteps
                val omt = 1f - u
                lutX[k] = omt * omt * ax + 2f * omt * u * cx + u * u * bx
                lutZ[k] = omt * omt * az + 2f * omt * u * cz + u * u * bz
                if (k > 0) {
                    lutCum[k] = lutCum[k - 1] + hypot(lutX[k] - lutX[k - 1], lutZ[k] - lutZ[k - 1])
                }
            }
            val bezTotLen = lutCum[lutSteps]

            // Non-shearing parameterization: preserve 1:1 origFp spacing on uncollapsed legs and allocate
            // smooth uniform arc steps only across collapsed apex samples (zero 45-60 deg leg shear!)
            val spanCount = b - a
            val paramCum = FloatArray(spanCount + 1)
            for (k in 1..spanCount) {
                val idxCur = a + k
                val idxPrev = idxCur - 1
                val fpStep = hypot(origFpX[idxCur] - origFpX[idxPrev], origFpZ[idxCur] - origFpZ[idxPrev])
                val kwStep = hypot(samples[idxCur].kwX - samples[idxPrev].kwX, samples[idxCur].kwZ - samples[idxPrev].kwZ)
                val stepW = if (fpStep > 0.02f) fpStep else (kwStep * 0.18f).coerceAtLeast(0.02f)
                paramCum[k] = paramCum[k - 1] + stepW
            }
            val paramTotLen = paramCum[spanCount]

            for (j in (a + 1) until b) {
                val s = samples[j]
                val frac = if (paramTotLen > 1e-4f) (paramCum[j - a] / paramTotLen).coerceIn(0f, 1f) else (j - a).toFloat() / spanCount
                var px: Float
                var pz: Float
                if (bezTotLen < 1e-4f) {
                    px = ax + (bx - ax) * frac
                    pz = az + (bz - az) * frac
                } else {
                    val targetArc = frac * bezTotLen
                    var seg = 0
                    while (seg < lutSteps - 1 && lutCum[seg + 1] < targetArc) seg++
                    val segLen = (lutCum[seg + 1] - lutCum[seg]).coerceAtLeast(1e-5f)
                    val segT = ((targetArc - lutCum[seg]) / segLen).coerceIn(0f, 1f)
                    px = lutX[seg] + (lutX[seg + 1] - lutX[seg]) * segT
                    pz = lutZ[seg] + (lutZ[seg + 1] - lutZ[seg]) * segT
                }

                // Quadratic Bezier [A -> C -> B] lies strictly inside convex triangle (A, C, B), so never apply
                // a radial distFromBase clamp on acute (< 90 deg) corners where M is further from base_tip than P_ix
                // (that radial clamp yanked acute midpoints backward into keyhole/mushroom dents!).
                if (fpOutwardClearance != null) {
                    val stepX = px - origFpX[j]
                    val stepZ = pz - origFpZ[j]
                    val stepLen = hypot(stepX, stepZ)
                    val outwardDot = stepX * s.ox + stepZ * s.oz
                    if (stepLen > 0.05f && outwardDot > 0.02f) {
                        val allow = fpOutwardClearance(origFpX[j], origFpZ[j], stepX / stepLen, stepZ / stepLen)
                        if (allow < stepLen + 0.15f) {
                            val clamped = (allow - 0.15f).coerceAtLeast(0f)
                            val sc = clamped / stepLen
                            px = origFpX[j] + stepX * sc
                            pz = origFpZ[j] + stepZ * sc
                        }
                    }
                } else if (clearArr[j] < TOTAL_WITH_ISLAND_M - 0.05f) {
                    val distFromBase = hypot(px - s.baseX, pz - s.baseZ)
                    if (distFromBase > clearArr[j] && distFromBase > 1e-4f) {
                        val sc = clearArr[j] / distFromBase
                        px = s.baseX + (px - s.baseX) * sc
                        pz = s.baseZ + (pz - s.baseZ) * sc
                    }
                }

                s.fpX = px
                s.fpZ = pz
            }
        }

        // Arc-length-weighted C2 leg smoothing across rounded Bezier spans + 2 neighbors
        if (smoothedRanges.isNotEmpty()) {
            val touchMask = BooleanArray(n)
            for ((aRange, bRange) in smoothedRanges) {
                val lo = (aRange - 2).coerceAtLeast(1)
                val hi = (bRange + 2).coerceAtMost(n - 2)
                for (j in lo..hi) touchMask[j] = true
            }
            repeat(2) {
                val tmpX = FloatArray(n) { samples[it].fpX }
                val tmpZ = FloatArray(n) { samples[it].fpZ }
                for (j in 1 until n - 1) {
                    if (!touchMask[j]) continue
                    val dsL = hypot(tmpX[j] - tmpX[j - 1], tmpZ[j] - tmpZ[j - 1])
                    val dsR = hypot(tmpX[j + 1] - tmpX[j], tmpZ[j + 1] - tmpZ[j])
                    val dsTot = dsL + dsR
                    if (dsTot < 1e-4f) continue
                    val u = (dsL / dsTot).coerceIn(0f, 1f)
                    val interpX = tmpX[j - 1] + (tmpX[j + 1] - tmpX[j - 1]) * u
                    val interpZ = tmpZ[j - 1] + (tmpZ[j + 1] - tmpZ[j - 1]) * u
                    val nx = 0.50f * tmpX[j] + 0.50f * interpX
                    val nz = 0.50f * tmpZ[j] + 0.50f * interpZ
                    val s = samples[j]
                    val curFromKw = hypot(tmpX[j] - s.kwX, tmpZ[j] - s.kwZ)
                    val minKeep = min(canonicalFromKwAt(j), curFromKw)
                    var clearOk = true
                    if (fpOutwardClearance != null) {
                        val dxS = nx - tmpX[j]; val dzS = nz - tmpZ[j]
                        val dS = hypot(dxS, dzS)
                        if (dS > 0.02f && (dxS * s.ox + dzS * s.oz) > 0.01f) {
                            clearOk = fpOutwardClearance(tmpX[j], tmpZ[j], dxS / dS, dzS / dS) >= dS + 0.12f
                        }
                    } else if (clearArr[j] < TOTAL_WITH_ISLAND_M - 0.05f) {
                        clearOk = hypot(nx - s.baseX, nz - s.baseZ) <= clearArr[j]
                    }
                    if (clearOk && hypot(nx - s.kwX, nz - s.kwZ) >= minKeep) {
                        s.fpX = nx
                        s.fpZ = nz
                    }
                }
            }
        }

        // Guarantee strictly advancing distinct fp vertices where kw advances (eliminates stacked apex shear!)
        var kRun = 0
        while (kRun < n - 1) {
            if (hypot(samples[kRun + 1].fpX - samples[kRun].fpX, samples[kRun + 1].fpZ - samples[kRun].fpZ) < 0.008f &&
                hypot(samples[kRun + 1].kwX - samples[kRun].kwX, samples[kRun + 1].kwZ - samples[kRun].kwZ) > 0.02f
            ) {
                var runEnd = kRun + 1
                while (runEnd < n - 1 &&
                    hypot(samples[runEnd].fpX - samples[kRun].fpX, samples[runEnd].fpZ - samples[kRun].fpZ) < 0.02f
                ) {
                    runEnd++
                }
                val count = runEnd - kRun
                if (count >= 2) {
                    val ax = samples[kRun].fpX; val az = samples[kRun].fpZ
                    val bx = samples[runEnd].fpX; val bz = samples[runEnd].fpZ
                    if (hypot(bx - ax, bz - az) >= 0.02f) {
                        for (st in 1 until count) {
                            val f = st.toFloat() / count
                            samples[kRun + st].fpX = ax + (bx - ax) * f
                            samples[kRun + st].fpZ = az + (bz - az) * f
                        }
                    }
                }
                kRun = runEnd
            } else {
                kRun++
            }
        }
    }

    /**
     * Derives storm drain (`dw`, 0.62m) and signboard island (`isl`) concentrically inward from the
     * smooth rounded master outer paving outline (`fp`), preserving strictly uniform footpath (2.05m)
     * and drain (0.62m) widths around every curve, corner, and taper without discontinuities.
     */
    private fun deriveInteriorLayersFromMasterOutline(
        samples: List<RailSample>,
        effWantIsl: FloatArray,
        closed: Boolean
    ) {
        val n = samples.size
        if (n < 2) return

        // 1. Ensure kc <= kw <= fp ordering along outward normal
        for (i in 0 until n) {
            val s = samples[i]
            val kcProj = (s.kcX - s.baseX) * s.ox + (s.kcZ - s.baseZ) * s.oz
            if (kcProj < 0f) {
                s.kcX = s.baseX; s.kcZ = s.baseZ
            }
            val kwProj = (s.kwX - s.baseX) * s.ox + (s.kwZ - s.baseZ) * s.oz
            if (kwProj < kcProj) {
                s.kwX = s.kcX; s.kwZ = s.kcZ
            }
            if (hypot(s.fpX - s.kwX, s.fpZ - s.kwZ) < 1.2f &&
                (s.fpX - s.kwX) * s.ox + (s.fpZ - s.kwZ) * s.oz <= 1e-4f
            ) {
                s.fpX = s.kwX; s.fpZ = s.kwZ
            }
        }

        // 2. Compute smooth unit outward normal directly from the smooth rounded `fp` polyline
        val (fpNx, fpNz) = computeSmoothPolylineOutwardNormals(samples, rail = 4, closed = closed, lookDistM = 0.80f, smoothPasses = 4)

        fun cleanInteriorRail(rail: Int, refRail: Int) {
            collapseCrossingLoops(samples, rail, limitAhead = 48)
            repeat(3) {
                for (k in 0 until n - 1) {
                    val (ref0x, ref0z) = getRailXZ(samples[k], refRail)
                    val (ref1x, ref1z) = getRailXZ(samples[k + 1], refRail)
                    val fdx = ref1x - ref0x
                    val fdz = ref1z - ref0z
                    if (fdx * fdx + fdz * fdz < 1e-6f) continue
                    val (rx0, rz0) = getRailXZ(samples[k], rail)
                    val (rx1, rz1) = getRailXZ(samples[k + 1], rail)
                    val rdx = rx1 - rx0
                    val rdz = rz1 - rz0
                    if (rdx * fdx + rdz * fdz < -1e-4f) {
                        val mx = (rx0 + rx1) * 0.5f
                        val mz = (rz0 + rz1) * 0.5f
                        setRailXZ(samples[k], rail, mx, mz)
                        setRailXZ(samples[k + 1], rail, mx, mz)
                    }
                }
            }
            collapseCrossingLoops(samples, rail, limitAhead = 48)
            // Spread collapsed stacked runs along chord so interior rails never form zero-width sheared triangle fans
            var rRun = 0
            while (rRun < n - 1) {
                val (rx0, rz0) = getRailXZ(samples[rRun], rail)
                val (rx1, rz1) = getRailXZ(samples[rRun + 1], rail)
                val (ref0x, ref0z) = getRailXZ(samples[rRun], refRail)
                val (ref1x, ref1z) = getRailXZ(samples[rRun + 1], refRail)
                if (hypot(rx1 - rx0, rz1 - rz0) < 0.008f &&
                    hypot(ref1x - ref0x, ref1z - ref0z) > 0.02f
                ) {
                    var runEnd = rRun + 1
                    while (runEnd < n - 1) {
                        val (rxe, rze) = getRailXZ(samples[runEnd], rail)
                        if (hypot(rxe - rx0, rze - rz0) >= 0.02f) break
                        runEnd++
                    }
                    val lo = (rRun - 1).coerceAtLeast(0)
                    val hi = runEnd.coerceAtMost(n - 1)
                    val span = hi - lo
                    if (span >= 2) {
                        val (ax, az) = getRailXZ(samples[lo], rail)
                        val (bx, bz) = getRailXZ(samples[hi], rail)
                        if (hypot(bx - ax, bz - az) >= 0.02f) {
                            var totRef = 0f
                            val cumRef = FloatArray(span + 1)
                            for (st in 1..span) {
                                val (pxA, pzA) = getRailXZ(samples[lo + st - 1], refRail)
                                val (pxB, pzB) = getRailXZ(samples[lo + st], refRail)
                                totRef += hypot(pxB - pxA, pzB - pzA).coerceAtLeast(0.01f)
                                cumRef[st] = totRef
                            }
                            for (st in 1 until span) {
                                val f = (cumRef[st] / totRef).coerceIn(0f, 1f)
                                setRailXZ(samples[lo + st], rail, ax + (bx - ax) * f, az + (bz - az) * f)
                            }
                        }
                    }
                    rRun = runEnd
                } else {
                    rRun++
                }
            }
        }

        // Precompute local platform width L and width-taper slope |dL/ds| so steep gate/teardrop
        // tapers keep dw/isl along the cross-section ray instead of shooting sideways onto neighbor quads.
        val widthL = FloatArray(n) { i -> hypot(samples[i].fpX - samples[i].kwX, samples[i].fpZ - samples[i].kwZ) }
        val widthSlope = FloatArray(n)
        for (i in 0 until n) {
            val iPrev = (i - 2).coerceAtLeast(0)
            val iNext = (i + 2).coerceAtMost(n - 1)
            val ds = hypot(samples[iNext].kwX - samples[iPrev].kwX, samples[iNext].kwZ - samples[iPrev].kwZ).coerceAtLeast(0.10f)
            widthSlope[i] = abs(widthL[iNext] - widthL[iPrev]) / ds
        }

        // 3. STAGE 1: Offset `dw` (2.05m footpath inner edge) concentrically inward from `fp` along `fpN`.
        for (i in 0 until n) {
            val s = samples[i]
            val dx = s.fpX - s.kwX
            val dz = s.fpZ - s.kwZ
            val L = widthL[i]
            if (L <= 1e-4f) {
                s.islX = s.kwX; s.islZ = s.kwZ
                s.dwX = s.kwX; s.dwZ = s.kwZ
                s.hasIsland = false; s.hasDrain = false; s.hasFootpath = false
                continue
            }

            val ux = dx / L
            val uz = dz / L
            val nx = fpNx[i]
            val nz = fpNz[i]
            val alignDot = ux * nx + uz * nz

            val fpW = min(FOOTPATH_WIDTH_M, L)
            val remAfterFp = (L - fpW).coerceAtLeast(0f)
            val drainW = min(DRAIN_WIDTH_M, remAfterFp)

            val alignBlend = ((alignDot - 0.45f) / 0.30f).coerceIn(0f, 1f)
            val widthBlend = ((L - (FOOTPATH_WIDTH_M - 0.08f)) / 0.22f).coerceIn(0f, 1f)
            val taperBlend = (1f - (widthSlope[i] - 0.25f) / 0.35f).coerceIn(0f, 1f)
            var blendT = alignBlend * widthBlend * taperBlend

            fun computeDir(bt: Float): Pair<Float, Float> {
                val rx = ux * (1f - bt) + nx * bt
                val rz = uz * (1f - bt) + nz * bt
                val rl = hypot(rx, rz).coerceAtLeast(1e-4f)
                return (rx / rl) to (rz / rl)
            }

            var (dirX, dirZ) = computeDir(blendT)
            repeat(5) {
                val cDwX = s.fpX - dirX * fpW
                val cDwZ = s.fpZ - dirZ * fpW
                val dwOk = (cDwX - s.kwX) * nx + (cDwZ - s.kwZ) * nz >= 0.01f &&
                    (cDwX - s.kwX) * ux + (cDwZ - s.kwZ) * uz >= 0.01f
                if (dwOk) return@repeat
                blendT *= 0.5f
                val d = computeDir(blendT)
                dirX = d.first; dirZ = d.second
            }
            if (blendT < 0.03f) {
                dirX = ux; dirZ = uz
            }

            s.dwX = s.fpX - dirX * fpW
            s.dwZ = s.fpZ - dirZ * fpW
            s.hasDrain = drainW > 0.03f
            s.hasFootpath = fpW > 0.03f
        }

        fun clampDwStrictlyInsideFp() {
            for (i in 0 until n) {
                val s = samples[i]
                val lFull = hypot(s.fpX - s.kwX, s.fpZ - s.kwZ)
                if (lFull <= 1e-4f) {
                    s.dwX = s.kwX; s.dwZ = s.kwZ
                    s.hasFootpath = false; s.hasDrain = false
                    continue
                }
                val ux = (s.fpX - s.kwX) / lFull
                val uz = (s.fpZ - s.kwZ) / lFull
                val dFp = hypot(s.dwX - s.fpX, s.dwZ - s.fpZ)
                if (dFp > FOOTPATH_WIDTH_M) {
                    val sc = FOOTPATH_WIDTH_M / dFp
                    s.dwX = s.fpX + (s.dwX - s.fpX) * sc
                    s.dwZ = s.fpZ + (s.dwZ - s.fpZ) * sc
                }
                // Guarantee dw stays strictly between kw and fp (never crossing outside fp or behind kw)
                val inwardFromFp = (s.fpX - s.dwX) * fpNx[i] + (s.fpZ - s.dwZ) * fpNz[i]
                val outwardFromKw = (s.dwX - s.kwX) * ux + (s.dwZ - s.kwZ) * uz
                if ((s.hasFootpath && inwardFromFp < 0.01f) || outwardFromKw < -0.01f) {
                    val fpKeep = min(FOOTPATH_WIDTH_M, lFull)
                    s.dwX = s.fpX - ux * fpKeep
                    s.dwZ = s.fpZ - uz * fpKeep
                }
            }
        }

        // Clean & smooth `dw` completely BEFORE deriving `isl` so convex corners never cause dw/isl overlap
        if (n >= 4) {
            cleanInteriorRail(rail = 3, refRail = 4)
            clampDwStrictlyInsideFp()
            val baseFpDist = FloatArray(n) { i -> hypot(samples[i].dwX - samples[i].fpX, samples[i].dwZ - samples[i].fpZ) }
            repeat(4) {
                val dwPx = FloatArray(n) { samples[it].dwX }
                val dwPz = FloatArray(n) { samples[it].dwZ }
                for (i in 1 until n - 1) {
                    val s = samples[i]
                    val dsL = hypot(s.fpX - samples[i - 1].fpX, s.fpZ - samples[i - 1].fpZ)
                    val dsR = hypot(samples[i + 1].fpX - s.fpX, samples[i + 1].fpZ - s.fpZ)
                    val dsTot = dsL + dsR
                    if (dsTot < 1e-4f || dsL < 0.005f || dsR < 0.005f) continue
                    val u = (dsL / dsTot).coerceIn(0f, 1f)
                    if (s.hasDrain && hypot(s.fpX - s.kwX, s.fpZ - s.kwZ) > 0.6f) {
                        val interpDwX = dwPx[i - 1] + (dwPx[i + 1] - dwPx[i - 1]) * u
                        val interpDwZ = dwPz[i - 1] + (dwPz[i + 1] - dwPz[i - 1]) * u
                        val candDwX = 0.50f * dwPx[i] + 0.50f * interpDwX
                        val candDwZ = 0.50f * dwPz[i] + 0.50f * interpDwZ
                        val candFpDist = hypot(candDwX - s.fpX, candDwZ - s.fpZ)
                        val minFpKeep = if (effWantIsl[i] > 0.05f) {
                            min(FOOTPATH_WIDTH_M - 0.01f, baseFpDist[i] - 0.01f)
                        } else 0f
                        if (candFpDist <= FOOTPATH_WIDTH_M &&
                            candFpDist >= minFpKeep &&
                            (s.fpX - candDwX) * fpNx[i] + (s.fpZ - candDwZ) * fpNz[i] >= 0.02f &&
                            (candDwX - s.kwX) * fpNx[i] + (candDwZ - s.kwZ) * fpNz[i] >= -0.02f
                        ) {
                            s.dwX = candDwX; s.dwZ = candDwZ
                        }
                    }
                }
            }
            cleanInteriorRail(rail = 3, refRail = 4)
            clampDwStrictlyInsideFp()
        } else {
            clampDwStrictlyInsideFp()
        }

        // 4. STAGE 2: Derive `isl` (0.62m drain inner edge) directly from the ALREADY-CLEAN `dw` polyline,
        //    guaranteeing strict radial ordering `kw <= isl <= dw <= fp` with zero overlap or z-fighting speckles!
        val (dwNx, dwNz) = computeSmoothPolylineOutwardNormals(samples, rail = 3, closed = closed, lookDistM = 0.70f, smoothPasses = 4)
        for (i in 0 until n) {
            val s = samples[i]
            val dxDw = s.dwX - s.kwX
            val dzDw = s.dwZ - s.kwZ
            val lDw = hypot(dxDw, dzDw)
            if (!s.hasDrain || lDw <= 0.015f) {
                s.islX = s.kwX; s.islZ = s.kwZ
                s.hasIsland = false
                s.hasDrain = lDw > 0.03f
                continue
            }
            if (lDw <= DRAIN_WIDTH_M + 0.005f) {
                s.islX = s.kwX; s.islZ = s.kwZ
                s.hasIsland = false
                s.hasDrain = lDw > 0.03f
                continue
            }
            val uxDw = dxDw / lDw
            val uzDw = dzDw / lDw
            val nx = dwNx[i]
            val nz = dwNz[i]
            val alignDot = uxDw * nx + uzDw * nz
            val alignBlend = ((alignDot - 0.45f) / 0.30f).coerceIn(0f, 1f)
            val widthBlend = ((lDw - (DRAIN_WIDTH_M + 0.05f)) / 0.25f).coerceIn(0f, 1f)
            val taperBlend = (1f - (widthSlope[i] - 0.25f) / 0.35f).coerceIn(0f, 1f)
            var blendT = alignBlend * widthBlend * taperBlend

            fun computeDwDir(bt: Float): Pair<Float, Float> {
                val rx = uxDw * (1f - bt) + nx * bt
                val rz = uzDw * (1f - bt) + nz * bt
                val rl = hypot(rx, rz).coerceAtLeast(1e-4f)
                return (rx / rl) to (rz / rl)
            }

            var (dirX, dirZ) = computeDwDir(blendT)
            repeat(5) {
                val cIslX = s.dwX - dirX * DRAIN_WIDTH_M
                val cIslZ = s.dwZ - dirZ * DRAIN_WIDTH_M
                val islOk = (cIslX - s.kwX) * nx + (cIslZ - s.kwZ) * nz >= 0.01f &&
                    (cIslX - s.kwX) * uxDw + (cIslZ - s.kwZ) * uzDw >= 0.01f &&
                    (s.dwX - cIslX) * fpNx[i] + (s.dwZ - cIslZ) * fpNz[i] >= 0.01f &&
                    hypot(cIslX - s.kwX, cIslZ - s.kwZ) > 0.015f
                if (islOk) return@repeat
                blendT *= 0.5f
                val d = computeDwDir(blendT)
                dirX = d.first; dirZ = d.second
            }
            if (blendT < 0.03f) {
                dirX = uxDw; dirZ = uzDw
            }
            val cIslX = s.dwX - dirX * DRAIN_WIDTH_M
            val cIslZ = s.dwZ - dirZ * DRAIN_WIDTH_M
            if ((cIslX - s.kwX) * uxDw + (cIslZ - s.kwZ) * uzDw > 0.01f &&
                hypot(cIslX - s.kwX, cIslZ - s.kwZ) > 0.015f
            ) {
                s.islX = cIslX; s.islZ = cIslZ
                s.hasIsland = true
            } else {
                val fIslX = s.dwX - uxDw * DRAIN_WIDTH_M
                val fIslZ = s.dwZ - uzDw * DRAIN_WIDTH_M
                if (hypot(fIslX - s.kwX, fIslZ - s.kwZ) > 0.015f) {
                    s.islX = fIslX; s.islZ = fIslZ
                    s.hasIsland = true
                } else {
                    s.islX = s.kwX; s.islZ = s.kwZ
                    s.hasIsland = false
                }
            }
        }

        fun clampIslStrictlyInsideDw() {
            for (i in 0 until n) {
                val s = samples[i]
                val dxDw = s.dwX - s.kwX
                val dzDw = s.dwZ - s.kwZ
                val lDw = hypot(dxDw, dzDw)
                if (!s.hasIsland || lDw <= DRAIN_WIDTH_M + 0.005f) {
                    s.islX = s.kwX; s.islZ = s.kwZ
                    s.hasIsland = false
                    if (lDw > DRAIN_WIDTH_M + 0.005f && s.hasDrain) {
                        val uxDw = dxDw / lDw
                        val uzDw = dzDw / lDw
                        s.islX = s.dwX - uxDw * DRAIN_WIDTH_M
                        s.islZ = s.dwZ - uzDw * DRAIN_WIDTH_M
                        s.hasIsland = true
                    }
                    continue
                }
                val uxDw = dxDw / lDw
                val uzDw = dzDw / lDw
                val dDw = hypot(s.islX - s.dwX, s.islZ - s.dwZ)
                if (dDw > DRAIN_WIDTH_M) {
                    val sc = DRAIN_WIDTH_M / dDw
                    s.islX = s.dwX + (s.islX - s.dwX) * sc
                    s.islZ = s.dwZ + (s.islZ - s.dwZ) * sc
                }
                // Strictly forbid isl from ever crossing outward past dw (prevents grey/tan z-fighting speckles!)
                val inwardFromDw = (s.dwX - s.islX) * dwNx[i] + (s.dwZ - s.islZ) * dwNz[i]
                val inwardFromFpN = (s.dwX - s.islX) * fpNx[i] + (s.dwZ - s.islZ) * fpNz[i]
                val outwardFromKw = (s.islX - s.kwX) * uxDw + (s.islZ - s.kwZ) * uzDw
                if (inwardFromDw < 0.02f || inwardFromFpN < 0.01f || outwardFromKw < 0.005f) {
                    val drKeep = min(DRAIN_WIDTH_M, (lDw - 0.01f).coerceAtLeast(0f))
                    s.islX = s.dwX - uxDw * drKeep
                    s.islZ = s.dwZ - uzDw * drKeep
                    if (hypot(s.islX - s.kwX, s.islZ - s.kwZ) <= 0.01f) {
                        s.islX = s.kwX; s.islZ = s.kwZ
                        s.hasIsland = false
                    }
                }
            }
        }

        if (n >= 4) {
            cleanInteriorRail(rail = 2, refRail = 3)
            clampIslStrictlyInsideDw()
            val baseIslDist = FloatArray(n) { i -> hypot(samples[i].islX - samples[i].kwX, samples[i].islZ - samples[i].kwZ) }
            repeat(4) {
                val islPx = FloatArray(n) { samples[it].islX }
                val islPz = FloatArray(n) { samples[it].islZ }
                for (i in 1 until n - 1) {
                    val s = samples[i]
                    if (!s.hasIsland) continue
                    val dsL = hypot(s.dwX - samples[i - 1].dwX, s.dwZ - samples[i - 1].dwZ)
                    val dsR = hypot(samples[i + 1].dwX - s.dwX, samples[i + 1].dwZ - s.dwZ)
                    val dsTot = dsL + dsR
                    if (dsTot < 1e-4f || dsL < 0.005f || dsR < 0.005f) continue
                    val u = (dsL / dsTot).coerceIn(0f, 1f)
                    val interpIslX = islPx[i - 1] + (islPx[i + 1] - islPx[i - 1]) * u
                    val interpIslZ = islPz[i - 1] + (islPz[i + 1] - islPz[i - 1]) * u
                    val candIslX = 0.50f * islPx[i] + 0.50f * interpIslX
                    val candIslZ = 0.50f * islPz[i] + 0.50f * interpIslZ
                    val candIslDist = hypot(candIslX - s.kwX, candIslZ - s.kwZ)
                    val maxIslKeep = if (effWantIsl[i] > 0.05f) {
                        max(ISLAND_WIDTH_M, baseIslDist[i])
                    } else {
                        Float.POSITIVE_INFINITY
                    }
                    if (hypot(candIslX - s.dwX, candIslZ - s.dwZ) <= DRAIN_WIDTH_M &&
                        candIslDist <= maxIslKeep &&
                        (s.dwX - candIslX) * dwNx[i] + (s.dwZ - candIslZ) * dwNz[i] >= 0.03f &&
                        (candIslX - s.kwX) * (s.dwX - s.kwX) + (candIslZ - s.kwZ) * (s.dwZ - s.kwZ) >= 0.002f
                    ) {
                        s.islX = candIslX; s.islZ = candIslZ
                    }
                }
            }
            cleanInteriorRail(rail = 2, refRail = 3)
            clampIslStrictlyInsideDw()
        } else {
            clampIslStrictlyInsideDw()
        }

        if (closed && n > 2) {
            val f = samples[0]; val l = samples[n - 1]
            val mix = (f.islX + l.islX) * 0.5f; val miz = (f.islZ + l.islZ) * 0.5f
            val mdx = (f.dwX + l.dwX) * 0.5f; val mdz = (f.dwZ + l.dwZ) * 0.5f
            f.islX = mix; f.islZ = miz; l.islX = mix; l.islZ = miz
            f.dwX = mdx; f.dwZ = mdz; l.dwX = mdx; l.dwZ = mdz
        }
    }

    /**
     * Insets the outer grass-border skirt (`fp -> sk`) directly from the smooth rounded `fp` polyline's
     * own outward normal by a fixed, curvature-safe margin so the grass boundary smoothly mirrors the
     * paving edge with zero jagged triangles, zero overlap, and zero mid-corner dropouts.
     */
    private fun deriveOuterGrassBorderFromFp(
        samples: List<RailSample>,
        closed: Boolean,
        clearArr: FloatArray,
        fpOutwardClearance: ((Float, Float, Float, Float) -> Float)?
    ) {
        val n = samples.size
        if (n < 2) return

        val nxArr = FloatArray(n)
        val nzArr = FloatArray(n)

        // 1. Compute globally-consistent unit outward normal directly from the smooth rounded `fp` polyline
        //    (avoiding per-vertex 180-deg flips at tight hairpins where base s.ox turns past 90 deg from fp tangent)
        var crossSignAcc = 0f
        for (i in 0 until n) {
            val s = samples[i]
            val iPrev = if (i > 0) i - 1 else if (closed) n - 2 else 0
            val iNext = if (i < n - 1) i + 1 else if (closed) 1 else n - 1
            val tx = samples[iNext].fpX - samples[iPrev].fpX
            val tz = samples[iNext].fpZ - samples[iPrev].fpZ
            val tLen = hypot(tx, tz)
            if (tLen > 0.05f) {
                crossSignAcc += (tz * s.ox - tx * s.oz)
            }
        }
        val windingSign = if (crossSignAcc >= 0f) 1f else -1f

        for (i in 0 until n) {
            val s = samples[i]
            var iPrev = if (i > 0) i - 1 else if (closed) n - 2 else 0
            var iNext = if (i < n - 1) i + 1 else if (closed) 1 else n - 1
            var tries = 0
            while (tries < 6 && iPrev > 0 && hypot(s.fpX - samples[iPrev].fpX, s.fpZ - samples[iPrev].fpZ) < 0.15f) {
                iPrev--
                tries++
            }
            tries = 0
            while (tries < 6 && iNext < n - 1 && hypot(samples[iNext].fpX - s.fpX, samples[iNext].fpZ - s.fpZ) < 0.15f) {
                iNext++
                tries++
            }
            val tx = samples[iNext].fpX - samples[iPrev].fpX
            val tz = samples[iNext].fpZ - samples[iPrev].fpZ
            val tLen = hypot(tx, tz)
            if (tLen > 1e-3f) {
                nxArr[i] = windingSign * (tz / tLen)
                nzArr[i] = windingSign * (-tx / tLen)
            } else {
                nxArr[i] = s.ox
                nzArr[i] = s.oz
            }
        }

        // Smooth outward normals along fp
        repeat(2) {
            val px = nxArr.copyOf()
            val pz = nzArr.copyOf()
            for (i in 0 until n) {
                val iL = if (i > 0) i - 1 else if (closed) n - 2 else 0
                val iR = if (i < n - 1) i + 1 else if (closed) 1 else n - 1
                val rx = 0.25f * px[iL] + 0.50f * px[i] + 0.25f * px[iR]
                val rz = 0.25f * pz[iL] + 0.50f * pz[i] + 0.25f * pz[iR]
                val rLen = hypot(rx, rz).coerceAtLeast(1e-4f)
                nxArr[i] = rx / rLen
                nzArr[i] = rz / rLen
            }
        }

        // 2. Compute smooth curvature-safe border margin (~0.52m, tapering cleanly at terminal gates/walls & tight U-pockets)
        fun selfPocketClearance(i: Int, nx: Float, nz: Float): Float {
            val si = samples[i]
            var best = 999f
            val window = 180
            val jLo = if (closed) i - window else (i - window).coerceAtLeast(0)
            val jHi = if (closed) i + window else (i + window).coerceAtMost(n - 1)
            for (rawJ in jLo..jHi) {
                val j = if (closed) ((rawJ % n) + n) % n else rawJ
                if (abs(j - i) < 5) continue
                val sj = samples[j]
                if (abs(sj.distM - si.distM) < 2.2f) continue
                val dx = sj.fpX - si.fpX
                val dz = sj.fpZ - si.fpZ
                if (dx * dx + dz * dz > 2.0f * 2.0f) continue
                val fwd = dx * nx + dz * nz
                if (fwd <= 0.02f || fwd >= 1.60f) continue
                val lat = abs(dx * (-nz) + dz * nx)
                val oppFace = (nx * nxArr[j] + nz * nzArr[j] < -0.25f) || (nx * sj.ox + nz * sj.oz < -0.25f)
                if (lat < 1.15f && oppFace) {
                    best = min(best, (fwd * 0.44f - 0.02f).coerceAtLeast(0f))
                }
            }
            return best
        }

        val targetBorderM = 0.52f
        val availOutArr = FloatArray(n)
        val marginArr = FloatArray(n)
        for (i in 0 until n) {
            val s = samples[i]
            // Smoothly taper outer grass skirt to 0 before terminal gate crossings / bridge drops
            val kerbFade = ((s.kerbScale - 0.50f) / 0.48f).coerceIn(0f, 1f)
            val localTarget = targetBorderM * kerbFade
            val fpDist = hypot(s.fpX - s.baseX, s.fpZ - s.baseZ)
            val fpWidthFromKerb = hypot(s.fpX - s.kwX, s.fpZ - s.kwZ)
            val availOut = when {
                !s.canSkirtRaw || localTarget <= 0.02f -> 0f
                fpOutwardClearance != null -> {
                    val extClear = fpOutwardClearance(s.fpX, s.fpZ, nxArr[i], nzArr[i])
                    val selfClear = selfPocketClearance(i, nxArr[i], nzArr[i])
                    val widthCap = (fpWidthFromKerb - 0.15f).coerceAtLeast(0f)
                    min(min(extClear, selfClear), widthCap).coerceAtLeast(0f)
                }
                else -> (clearArr[i] - fpDist).coerceAtLeast(0f)
            }
            availOutArr[i] = availOut
            if (availOut <= 0.03f || localTarget <= 0.02f) {
                marginArr[i] = 0f
                continue
            }
            var mW = min(localTarget, availOut)
            if (availOut < 0.22f) {
                val pinchFade = ((availOut - 0.03f) / 0.19f).coerceIn(0f, 1f)
                mW *= pinchFade
            }
            if (i > 0 && i < n - 1) {
                val ds = hypot(samples[i + 1].fpX - samples[i - 1].fpX, samples[i + 1].fpZ - samples[i - 1].fpZ)
                if (ds > 0.10f) {
                    val dnx = nxArr[i + 1] - nxArr[i - 1]
                    val dnz = nzArr[i + 1] - nzArr[i - 1]
                    // Negative dot of dNormal with tangent means normals converge (concave pocket)
                    val tx = (samples[i + 1].fpX - samples[i - 1].fpX) / ds
                    val tz = (samples[i + 1].fpZ - samples[i - 1].fpZ) / ds
                    val convergeKappa = -(dnx * tx + dnz * tz) / ds
                    if (convergeKappa > 0.04f) {
                        val safeMax = (0.30f / convergeKappa).coerceIn(min(0.05f, localTarget), localTarget)
                        mW = min(mW, safeMax)
                    }
                }
            }
            marginArr[i] = mW
        }

        // Smooth margin along arclength so the grass border never steps or drops out abruptly
        repeat(4) {
            val prevM = marginArr.copyOf()
            for (i in 0 until n) {
                val iL = if (i > 0) i - 1 else if (closed) n - 2 else 0
                val iR = if (i < n - 1) i + 1 else if (closed) 1 else n - 1
                val cap = min(targetBorderM * ((samples[i].kerbScale - 0.50f) / 0.48f).coerceIn(0f, 1f), availOutArr[i])
                if (availOutArr[i] > 0.03f) {
                    val sm = 0.25f * prevM[iL] + 0.50f * prevM[i] + 0.25f * prevM[iR]
                    marginArr[i] = sm.coerceIn(0f, cap)
                }
            }
        }

        for (i in 0 until n) {
            val s = samples[i]
            s.skNx = nxArr[i]
            s.skNz = nzArr[i]
            val mW = marginArr[i]
            if (mW > 0.025f) {
                s.skX = s.fpX + nxArr[i] * mW
                s.skZ = s.fpZ + nzArr[i] * mW
                s.hasSkirt = true
            } else {
                s.skX = s.fpX
                s.skZ = s.fpZ
                s.hasSkirt = false
            }
        }

        // 3. Prune 2D XZ self-crossings and backward reversals on sk without torn vertex dropouts
        if (n >= 4) {
            collapseCrossingLoops(samples, 5, limitAhead = 96)
            repeat(4) {
                for (k in 0 until n - 1) {
                    val fdx = samples[k + 1].fpX - samples[k].fpX
                    val fdz = samples[k + 1].fpZ - samples[k].fpZ
                    if (fdx * fdx + fdz * fdz < 1e-6f) continue
                    val skdx = samples[k + 1].skX - samples[k].skX
                    val skdz = samples[k + 1].skZ - samples[k].skZ
                    if (skdx * fdx + skdz * fdz < -1e-4f) {
                        val mx = (samples[k].skX + samples[k + 1].skX) * 0.5f
                        val mz = (samples[k].skZ + samples[k + 1].skZ) * 0.5f
                        samples[k].skX = mx; samples[k].skZ = mz
                        samples[k + 1].skX = mx; samples[k + 1].skZ = mz
                    }
                }
            }
            for (i in 0 until n) {
                val s = samples[i]
                if (!s.hasSkirt) continue
                val proj = (s.skX - s.fpX) * s.skNx + (s.skZ - s.fpZ) * s.skNz
                val skDist = hypot(s.skX - s.fpX, s.skZ - s.fpZ)
                if (proj < 0.02f) {
                    s.skX = s.fpX + s.skNx * 0.02f
                    s.skZ = s.fpZ + s.skNz * 0.02f
                } else if (skDist > 0.60f) {
                    val sc = 0.60f / skDist
                    s.skX = s.fpX + (s.skX - s.fpX) * sc
                    s.skZ = s.fpZ + (s.skZ - s.fpZ) * sc
                }
            }
            collapseCrossingLoops(samples, 5, limitAhead = 96)
            repeat(4) {
                val skPx = FloatArray(n) { samples[it].skX }
                val skPz = FloatArray(n) { samples[it].skZ }
                for (i in 1 until n - 1) {
                    val s = samples[i]
                    if (!s.hasSkirt || !samples[i - 1].hasSkirt || !samples[i + 1].hasSkirt) continue
                    val candX = 0.30f * skPx[i - 1] + 0.40f * skPx[i] + 0.30f * skPx[i + 1]
                    val candZ = 0.30f * skPz[i - 1] + 0.40f * skPz[i] + 0.30f * skPz[i + 1]
                    val dCand = hypot(candX - s.fpX, candZ - s.fpZ)
                    val projCand = (candX - s.fpX) * s.skNx + (candZ - s.fpZ) * s.skNz
                    if (projCand >= 0.015f && dCand <= min(0.60f, availOutArr[i])) {
                        s.skX = candX
                        s.skZ = candZ
                    }
                }
            }
            collapseCrossingLoops(samples, 5, limitAhead = 96)
            for (i in 0 until n) {
                val s = samples[i]
                if (!s.hasSkirt) continue
                val proj = (s.skX - s.fpX) * s.skNx + (s.skZ - s.fpZ) * s.skNz
                val skDist = hypot(s.skX - s.fpX, s.skZ - s.fpZ)
                if (proj < 0.015f) {
                    if (availOutArr[i] > 0.05f && s.canSkirtRaw) {
                        val keepM = min(0.14f, availOutArr[i] * 0.5f).coerceAtLeast(0.03f)
                        s.skX = s.fpX + s.skNx * keepM
                        s.skZ = s.fpZ + s.skNz * keepM
                    } else {
                        s.skX = s.fpX
                        s.skZ = s.fpZ
                        s.hasSkirt = false
                    }
                } else if (skDist > 0.60f) {
                    val sc = 0.60f / skDist
                    s.skX = s.fpX + (s.skX - s.fpX) * sc
                    s.skZ = s.fpZ + (s.skZ - s.fpZ) * sc
                }
            }
            // Suppress tiny 1-2 sample isolated skirt stubs surrounded by false
            var si = 0
            while (si < n) {
                if (!samples[si].hasSkirt) {
                    si++
                    continue
                }
                val start = si
                var runLen = 0f
                while (si < n && samples[si].hasSkirt) {
                    if (si > start) {
                        runLen += hypot(samples[si].fpX - samples[si - 1].fpX, samples[si].fpZ - samples[si - 1].fpZ)
                    }
                    si++
                }
                val end = si - 1
                if (start > 0 && end < n - 1 && runLen < 0.40f) {
                    for (j in start..end) {
                        samples[j].skX = samples[j].fpX
                        samples[j].skZ = samples[j].fpZ
                        samples[j].hasSkirt = false
                    }
                }
            }
        }

        if (closed && n > 2) {
            val f = samples[0]; val l = samples[n - 1]
            val mx = (f.skX + l.skX) * 0.5f; val mz = (f.skZ + l.skZ) * 0.5f
            f.skX = mx; f.skZ = mz; l.skX = mx; l.skZ = mz
            val hs = f.hasSkirt && l.hasSkirt
            f.hasSkirt = hs; l.hasSkirt = hs
        }
    }

    private fun makeSample(a: PlatformEdgeNode, b: PlatformEdgeNode, t: Float): RailSample {
        // Spherical normal interpolation (round join arc on bends)
        val dot = (a.outX * b.outX + a.outZ * b.outZ).coerceIn(-0.9999f, 0.9999f)
        val omega = acos(dot)
        val ox: Float
        val oz: Float
        if (omega < 1e-3f) {
            ox = a.outX; oz = a.outZ
        } else {
            val sinOmega = sin(omega).coerceAtLeast(1e-4f)
            val w0 = sin((1f - t) * omega) / sinOmega
            val w1 = sin(t * omega) / sinOmega
            val rx = a.outX * w0 + b.outX * w1
            val rz = a.outZ * w0 + b.outZ * w1
            val rLen = hypot(rx, rz).coerceAtLeast(1e-4f)
            ox = rx / rLen
            oz = rz / rLen
        }
        val aClear = a.externalClearR.coerceAtMost(999f)
        val bClear = b.externalClearR.coerceAtMost(999f)
        return RailSample(
            baseX = a.x + (b.x - a.x) * t,
            baseY = a.y + (b.y - a.y) * t,
            baseZ = a.z + (b.z - a.z) * t,
            distM = a.distM + (b.distM - a.distM) * t,
            kerbScale = a.kerbScale + (b.kerbScale - a.kerbScale) * t,
            tactile = if (t < 0.5f) a.tactile else b.tactile,
            maxClearR = aClear + (bClear - aClear) * t,
            desiredIslandW = a.islandWidthM + (b.islandWidthM - a.islandWidthM) * t,
            ox = ox,
            oz = oz
        )
    }

    private fun getRailXZ(s: RailSample, rail: Int): Pair<Float, Float> = when (rail) {
        0 -> s.kcX to s.kcZ
        1 -> s.kwX to s.kwZ
        2 -> s.islX to s.islZ
        3 -> s.dwX to s.dwZ
        4 -> s.fpX to s.fpZ
        else -> s.skX to s.skZ
    }

    private fun setRailXZ(s: RailSample, rail: Int, x: Float, z: Float) {
        when (rail) {
            0 -> { s.kcX = x; s.kcZ = z }
            1 -> { s.kwX = x; s.kwZ = z }
            2 -> { s.islX = x; s.islZ = z }
            3 -> { s.dwX = x; s.dwZ = z }
            4 -> { s.fpX = x; s.fpZ = z }
            else -> { s.skX = x; s.skZ = z }
        }
    }

    private fun collapseCrossingLoops(
        samples: List<RailSample>,
        rail: Int,
        limitAhead: Int,
        collapsedMask: BooleanArray? = null
    ) {
        val n = samples.size
        var i = 0
        while (i < n - 3) {
            if (rail == 5 && (!samples[i].hasSkirt || !samples[i + 1].hasSkirt)) {
                i++
                continue
            }
            val (ax, az) = getRailXZ(samples[i], rail)
            val (bx, bz) = getRailXZ(samples[i + 1], rail)
            val limitJ = min(n - 2, i + limitAhead)
            var foundJ = -1
            var ix = 0f
            var iz = 0f
            for (j in limitJ downTo i + 2) {
                if (rail == 5 && (!samples[j].hasSkirt || !samples[j + 1].hasSkirt)) continue
                val (cx, cz) = getRailXZ(samples[j], rail)
                val (dx, dz) = getRailXZ(samples[j + 1], rail)
                val hit = segmentIntersectionXZ(ax, az, bx, bz, cx, cz, dx, dz)
                if (hit != null) {
                    if (rail == 5) {
                        var tooFar = false
                        for (k in (i + 1)..j) {
                            val fk = samples[k]
                            if (hypot(hit.first - fk.fpX, hit.second - fk.fpZ) > 0.85f) {
                                tooFar = true
                                break
                            }
                        }
                        if (tooFar) continue
                    }
                    foundJ = j
                    ix = hit.first
                    iz = hit.second
                    break
                }
            }
            if (foundJ > i + 1) {
                for (k in (i + 1)..foundJ) {
                    setRailXZ(samples[k], rail, ix, iz)
                    if (collapsedMask != null) collapsedMask[k] = true
                }
                i = foundJ
            } else {
                i++
            }
        }
    }

    private fun pruneOffsetRail(samples: List<RailSample>, rail: Int): BooleanArray {
        val n = samples.size
        val collapsedMask = BooleanArray(n)
        if (n < 4) return collapsedMask

        // Pass 1: Look ahead in 2D XZ to find genuine offset segment crossings on tight concave turns
        //         (including long acute bellmouth V-wedges on 6-lane highways) and collapse crossed loops cleanly onto the intersection.
        collapseCrossingLoops(samples, rail, limitAhead = 280, collapsedMask = collapsedMask)

        // Compute consistent ribbon tangent orientation: tx = ribbonSign * oz, tz = -ribbonSign * ox
        // satisfies dot(baseStep, t) > 0 everywhere along the chain.
        var signAcc = 0f
        for (k in 0 until n - 1) {
            val bdx = samples[k + 1].baseX - samples[k].baseX
            val bdz = samples[k + 1].baseZ - samples[k].baseZ
            val aox = (samples[k].ox + samples[k + 1].ox) * 0.5f
            val aoz = (samples[k].oz + samples[k + 1].oz) * 0.5f
            signAcc += bdx * aoz - bdz * aox
        }
        val ribbonSign = if (signAcc >= 0f) 1f else -1f

        // Pass 2: Prevent backward reversals & expanding-radius concave evolute spirals
        // (where offset moves backwards along local tangent `t` even when increasing width prevents fp self-crossing)
        repeat(6) {
            var k = 0
            while (k < n - 1) {
                fun isBackward(idx: Int): Boolean {
                    val bdx = samples[idx + 1].baseX - samples[idx].baseX
                    val bdz = samples[idx + 1].baseZ - samples[idx].baseZ
                    val (px0, pz0) = getRailXZ(samples[idx], rail)
                    val (px1, pz1) = getRailXZ(samples[idx + 1], rail)
                    val odx = px1 - px0
                    val odz = pz1 - pz0
                    if (odx * odx + odz * odz < 1e-8f) return false
                    if (bdx * bdx + bdz * bdz >= 1e-6f && odx * bdx + odz * bdz < -1e-4f) return true
                    val aox = samples[idx].ox + samples[idx + 1].ox
                    val aoz = samples[idx].oz + samples[idx + 1].oz
                    val al = hypot(aox, aoz)
                    if (al > 1e-4f) {
                        val tx = ribbonSign * (aoz / al)
                        val tz = -ribbonSign * (aox / al)
                        if (odx * tx + odz * tz < -1e-4f) return true
                    }
                    return false
                }
                if (!isBackward(k)) {
                    k++
                    continue
                }
                val rStart = k
                var rEnd = k + 1
                while (rEnd < n - 1 && isBackward(rEnd)) {
                    rEnd++
                }
                val (ax, az) = getRailXZ(samples[rStart], rail)
                val (bx, bz) = getRailXZ(samples[rEnd], rail)
                val mx = (ax + bx) * 0.5f
                val mz = (az + bz) * 0.5f
                for (j in rStart..rEnd) {
                    setRailXZ(samples[j], rail, mx, mz)
                    collapsedMask[j] = true
                }
                k = rEnd
            }
        }

        // Pass 3: Re-collapse any residual crossings exposed by Pass 2 collapsing
        collapseCrossingLoops(samples, rail, limitAhead = 280, collapsedMask = collapsedMask)
        return collapsedMask
    }

    private fun segmentIntersectionXZ(
        ax: Float, az: Float, bx: Float, bz: Float,
        cx: Float, cz: Float, dx: Float, dz: Float
    ): Pair<Float, Float>? {
        val rdx = bx - ax
        val rdz = bz - az
        val sdx = dx - cx
        val sdz = dz - cz
        val denom = rdx * sdz - rdz * sdx
        if (abs(denom) < 1e-6f) return null
        val qpx = cx - ax
        val qpz = cz - az
        val t = (qpx * sdz - qpz * sdx) / denom
        val u = (qpx * rdz - qpz * rdx) / denom
        if (t in 0f..1f && u in 0f..1f) {
            return (ax + t * rdx) to (az + t * rdz)
        }
        return null
    }
}
