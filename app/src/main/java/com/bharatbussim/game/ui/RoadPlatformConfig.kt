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
    const val SKIRT_WIDTH_M = 0.90f
    const val TOTAL_WITH_SKIRT_M = TOTAL_WIDTH_M + SKIRT_WIDTH_M // 3.81m

    const val KERB_RISE_M = 0.15f
    const val FOOTPATH_ABOVE_KERB_M = 0.01f
    const val PLATFORM_HEIGHT_M = KERB_RISE_M + FOOTPATH_ABOVE_KERB_M // +0.16m
    const val DRAIN_TOP_HEIGHT_M = KERB_RISE_M - 0.025f // +0.125m

    const val KERB_STRIPE_PITCH_M = 2.0f
    const val CROSSING_LENGTH_M = 3.2f
    const val TERMINAL_FOOTPATH_CROSSING_M = 2.0f
    const val KERB_RAMP_RUN_M = PLATFORM_HEIGHT_M * 12f // 1.92m (IRC 103:2012 1:12 slope)

    // Uniform Colors (consumed by ROAD_PBR_FS)
    const val KERB_YELLOW_R = 0.92f
    const val KERB_YELLOW_G = 0.72f
    const val KERB_YELLOW_B = 0.13f
    const val KERB_BLACK_R = 0.13f
    const val KERB_BLACK_G = 0.135f
    const val KERB_BLACK_B = 0.145f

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
        val tactile: Boolean = false
    )

    private data class RailSample(
        val baseX: Float,
        val baseY: Float,
        val baseZ: Float,
        val distM: Float,
        val kerbScale: Float,
        val tactile: Boolean,
        val maxClearR: Float,
        var ox: Float,
        var oz: Float,
        var kcX: Float = 0f, var kcZ: Float = 0f,
        var kwX: Float = 0f, var kwZ: Float = 0f,
        var dwX: Float = 0f, var dwZ: Float = 0f,
        var fpX: Float = 0f, var fpZ: Float = 0f,
        var skX: Float = 0f, var skZ: Float = 0f,
        var hasSkirt: Boolean = true
    )

    fun interpolateNode(a: PlatformEdgeNode, b: PlatformEdgeNode, d: Float): PlatformEdgeNode {
        val len = (b.distM - a.distM).coerceAtLeast(1e-4f)
        val t = ((d - a.distM) / len).coerceIn(0f, 1f)
        val oxr = a.outX + (b.outX - a.outX) * t
        val ozr = a.outZ + (b.outZ - a.outZ) * t
        val oLen = hypot(oxr, ozr).coerceAtLeast(1e-4f)
        return PlatformEdgeNode(
            x = a.x + (b.x - a.x) * t,
            y = a.y + (b.y - a.y) * t,
            z = a.z + (b.z - a.z) * t,
            outX = oxr / oLen,
            outZ = ozr / oLen,
            distM = d,
            externalClearR = min(a.externalClearR.coerceAtMost(999f), b.externalClearR.coerceAtMost(999f)) * (1f - t) +
                max(a.externalClearR.coerceAtMost(999f), b.externalClearR.coerceAtMost(999f)) * t,
            kerbScale = a.kerbScale + (b.kerbScale - a.kerbScale) * t,
            tactile = if (t < 0.5f) a.tactile else b.tactile
        )
    }

    /**
     * Emits a continuous, smooth, non-pinching uniform platform ribbon along [nodes].
     *
     * Key guarantees:
     * 1. Never shrinks width due to self-curvature (eliminates concave V-notches/spikes).
     * 2. Uses circular round joins (spherical outward-normal rotation) on convex bends.
     * 3. Uses 2D XZ offset loop pruning on any tight concave bend so outer offset rails
     *    never cross or invert triangles (`opposingWinding == 0`).
     * 4. Splits cleanly along 2.0m yellow-black stripe boundaries with continuous metric UV `v`.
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
        stripeDistOffsetM: Float = 0f,
        emitSkirtWhenClear: Boolean = true
    ) {
        if (nodes.size < 2) return

        fun emitUpQuad(
            x0: Float, y0: Float, z0: Float, u0: Float, v0: Float,
            x1: Float, y1: Float, z1: Float, u1: Float, v1: Float,
            x2: Float, y2: Float, z2: Float, u2: Float, v2: Float,
            x3: Float, y3: Float, z3: Float, u3: Float, v3: Float,
            r: Float, g: Float, b: Float, matBias: Float
        ) {
            emitTri(x0, y0, z0, u0, v0, x1, y1, z1, u1, v1, x2, y2, z2, u2, v2, 0f, 1f, 0f, r, g, b, matBias)
            emitTri(x0, y0, z0, u0, v0, x2, y2, z2, u2, v2, x3, y3, z3, u3, v3, 0f, 1f, 0f, r, g, b, matBias)
        }

        // 1. Subdivide curves cleanly (smooth ~3-degree angular steps + exact 2.0m Y/B kerb stripe boundaries)
        val dense = ArrayList<RailSample>(nodes.size * 2)
        for (i in 0 until nodes.lastIndex) {
            val a = nodes[i]
            val b = nodes[i + 1]
            val segLen = hypot(b.x - a.x, b.z - a.z)
            if (segLen < 0.02f) continue

            val dot = (a.outX * b.outX + a.outZ * b.outZ).coerceIn(-1f, 1f)
            val turnRad = acos(dot)
            val angSteps = if (turnRad > 0.02f) ceil(turnRad / 0.055f).toInt().coerceIn(2, 16) else 1
            val lenSteps = if (segLen > 3.5f) ceil(segLen / 3.0f).toInt().coerceAtMost(8) else 1
            val subSteps = max(angSteps, lenSteps)

            // Collect exact t parameters in [0, 1) merging uniform angular/length subdivision + 2.0m stripe boundaries
            val ts = ArrayList<Float>(subSteps + 6)
            for (k in 0 until subSteps) ts.add(k.toFloat() / subSteps)

            val spanD = b.distM - a.distM
            if (spanD > 0.04f) {
                val g0 = a.distM + stripeDistOffsetM
                val g1 = b.distM + stripeDistOffsetM
                var sb = (floor(g0 / KERB_STRIPE_PITCH_M) + 1f) * KERB_STRIPE_PITCH_M
                while (sb < g1 - 0.02f) {
                    val t = ((sb - g0) / spanD).coerceIn(0f, 1f)
                    if (t > 0.01f && t < 0.99f) ts.add(t)
                    sb += KERB_STRIPE_PITCH_M
                }
            }
            ts.sort()

            var prevT = -1f
            for (t in ts) {
                if (t - prevT < 0.008f) continue
                prevT = t
                dense.add(makeSample(a, b, t))
            }
            if (i == nodes.lastIndex - 1) {
                dense.add(makeSample(a, b, 1f))
            }
        }
        if (dense.size < 2) return

        // Smooth ONLY external collision taper along arclength (never pinches concave bends!)
        val m = dense.size
        val clearArr = FloatArray(m) { dense[it].maxClearR }
        fun smoothExternalTaper() {
            for (i in 1 until m) {
                val ds = hypot(dense[i].baseX - dense[i - 1].baseX, dense[i].baseZ - dense[i - 1].baseZ)
                clearArr[i] = min(clearArr[i], clearArr[i - 1] + 0.60f * ds)
            }
            for (i in m - 2 downTo 0) {
                val ds = hypot(dense[i + 1].baseX - dense[i].baseX, dense[i + 1].baseZ - dense[i].baseZ)
                clearArr[i] = min(clearArr[i], clearArr[i + 1] + 0.60f * ds)
            }
        }
        smoothExternalTaper()
        if (closed && m > 2) {
            val seam = min(clearArr[0], clearArr[m - 1])
            clearArr[0] = seam
            clearArr[m - 1] = seam
            smoothExternalTaper()
        }

        // 2. Compute raw rail XZ coordinates for every sample based ONLY on external clearance
        for (i in 0 until m) {
            val s = dense[i]
            val c = clearArr[i].coerceAtLeast(0.45f)
            val kcOff = min(KERB_CHAMFER_M, c * 0.18f)
            val kwOff = min(KERB_WIDTH_M, c * 0.45f)
            val fpEndOff = min(TOTAL_WIDTH_M, c)
            val drainW = (fpEndOff - kwOff - CLEAR_FOOTPATH_WIDTH_M).coerceIn(0f, DRAIN_WIDTH_M)
            val dwOff = kwOff + drainW
            val canSkirt = emitSkirtWhenClear && c >= TOTAL_WIDTH_M + 0.35f
            val skOff = if (canSkirt) min(TOTAL_WITH_SKIRT_M, c) else fpEndOff

            s.kcX = s.baseX + s.ox * kcOff; s.kcZ = s.baseZ + s.oz * kcOff
            s.kwX = s.baseX + s.ox * kwOff; s.kwZ = s.baseZ + s.oz * kwOff
            s.dwX = s.baseX + s.ox * dwOff; s.dwZ = s.baseZ + s.oz * dwOff
            s.fpX = s.baseX + s.ox * fpEndOff; s.fpZ = s.baseZ + s.oz * fpEndOff
            s.skX = s.baseX + s.ox * skOff; s.skZ = s.baseZ + s.oz * skOff
            s.hasSkirt = canSkirt && skOff > fpEndOff + 0.05f
        }

        // 3. Prune 2D XZ self-intersections & foldbacks on each offset rail independently so tight
        //    concave bends never produce spikes, bowties, V-notches, or inverted triangles!
        pruneOffsetRail(dense, rail = 0)
        pruneOffsetRail(dense, rail = 1)
        pruneOffsetRail(dense, rail = 2)
        pruneOffsetRail(dense, rail = 3)
        pruneOffsetRail(dense, rail = 4)

        // Ensure monotone nesting across rails (kerb outer stays inside drain outer inside footpath outer)
        enforceMonotoneRailNesting(dense)

        // 4. Emit watertight geometry along the pruned ribbon
        for (k in 0 until m - 1) {
            val s0 = dense[k]
            val s1 = dense[k + 1]
            val segLen = hypot(s1.baseX - s0.baseX, s1.baseZ - s0.baseZ)
            if (segLen < 0.02f) continue

            val d0 = s0.distM
            val d1 = s1.distM
            val gdMid = (d0 + d1) * 0.5f + stripeDistOffsetM
            val stripeIdx = floor(gdMid / KERB_STRIPE_PITCH_M).toInt()
            val isYellow = (stripeIdx and 1) == 0
            val kr = if (isYellow) KERB_YELLOW_R else KERB_BLACK_R
            val kg = if (isYellow) KERB_YELLOW_G else KERB_BLACK_G
            val kb = if (isYellow) KERB_YELLOW_B else KERB_BLACK_B

            val h0 = KERB_RISE_M * s0.kerbScale
            val h1 = KERB_RISE_M * s1.kerbScale
            val drainY0 = s0.baseY + DRAIN_TOP_HEIGHT_M * s0.kerbScale
            val drainY1 = s1.baseY + DRAIN_TOP_HEIGHT_M * s1.kerbScale
            val fpY0 = s0.baseY + PLATFORM_HEIGHT_M * s0.kerbScale
            val fpY1 = s1.baseY + PLATFORM_HEIGHT_M * s1.kerbScale
            val useTactile = s0.tactile || s1.tactile

            // Kerb inner chamfer riser
            emitAutoQuad(
                s0.baseX, s0.baseY, s0.baseZ, 0f, d0,
                s0.kcX, s0.baseY + h0, s0.kcZ, 0.35f, d0,
                s1.kcX, s1.baseY + h1, s1.kcZ, 0.35f, d1,
                s1.baseX, s1.baseY, s1.baseZ, 0f, d1,
                kr, kg, kb, kerbMat, false
            )
            // Kerb top face
            emitUpQuad(
                s0.kcX, s0.baseY + h0, s0.kcZ, 0.35f, d0,
                s0.kwX, s0.baseY + h0, s0.kwZ, 1.0f, d0,
                s1.kwX, s1.baseY + h1, s1.kwZ, 1.0f, d1,
                s1.kcX, s1.baseY + h1, s1.kcZ, 0.35f, d1,
                kr, kg, kb, kerbMat
            )
            // Concrete storm drain channel (or yellow tactile strip at zebra crossings)
            emitUpQuad(
                s0.kwX, drainY0, s0.kwZ, 0f, d0,
                s0.dwX, drainY0, s0.dwZ, 1f, d0,
                s1.dwX, drainY1, s1.dwZ, 1f, d1,
                s1.kwX, drainY1, s1.kwZ, 0f, d1,
                DRAIN_SLAB_R, DRAIN_SLAB_G, DRAIN_SLAB_B,
                if (useTactile) tactileMat else drainMat
            )
            // Uniform interlocking brick footpath (u = 0 inner, u = 1 outer, shared exact v = d)
            emitUpQuad(
                s0.dwX, fpY0, s0.dwZ, 0f, d0,
                s0.fpX, fpY0, s0.fpZ, 1f, d0,
                s1.fpX, fpY1, s1.fpZ, 1f, d1,
                s1.dwX, fpY1, s1.dwZ, 0f, d1,
                FOOTPATH_R, FOOTPATH_G, FOOTPATH_B, footpathMat
            )
            // Outer terrain skirt sloping smoothly into ground
            if (s0.hasSkirt && s1.hasSkirt) {
                val gY0 = min(s0.baseY - 0.18f, -0.14f)
                val gY1 = min(s1.baseY - 0.18f, -0.14f)
                emitAutoQuad(
                    s0.fpX, fpY0, s0.fpZ, 0f, d0,
                    s0.skX, gY0, s0.skZ, 1f, d0,
                    s1.skX, gY1, s1.skZ, 1f, d1,
                    s1.fpX, fpY1, s1.fpZ, 0f, d1,
                    LATERITE_R, LATERITE_G, LATERITE_B, lateriteMat, true
                )
            }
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
        return RailSample(
            baseX = a.x + (b.x - a.x) * t,
            baseY = a.y + (b.y - a.y) * t,
            baseZ = a.z + (b.z - a.z) * t,
            distM = a.distM + (b.distM - a.distM) * t,
            kerbScale = a.kerbScale + (b.kerbScale - a.kerbScale) * t,
            tactile = if (t < 0.5f) a.tactile else b.tactile,
            maxClearR = a.externalClearR.coerceAtMost(999f) +
                (b.externalClearR.coerceAtMost(999f) - a.externalClearR.coerceAtMost(999f)) * t,
            ox = ox,
            oz = oz
        )
    }

    private fun getRailXZ(s: RailSample, rail: Int): Pair<Float, Float> = when (rail) {
        0 -> s.kcX to s.kcZ
        1 -> s.kwX to s.kwZ
        2 -> s.dwX to s.dwZ
        3 -> s.fpX to s.fpZ
        else -> s.skX to s.skZ
    }

    private fun setRailXZ(s: RailSample, rail: Int, x: Float, z: Float) {
        when (rail) {
            0 -> { s.kcX = x; s.kcZ = z }
            1 -> { s.kwX = x; s.kwZ = z }
            2 -> { s.dwX = x; s.dwZ = z }
            3 -> { s.fpX = x; s.fpZ = z }
            else -> { s.skX = x; s.skZ = z }
        }
    }

    private fun collapseCrossingLoops(samples: List<RailSample>, rail: Int, limitAhead: Int) {
        val n = samples.size
        var i = 0
        while (i < n - 3) {
            val (ax, az) = getRailXZ(samples[i], rail)
            val (bx, bz) = getRailXZ(samples[i + 1], rail)
            val limitJ = min(n - 2, i + limitAhead)
            var foundJ = -1
            var ix = 0f
            var iz = 0f
            for (j in limitJ downTo i + 2) {
                val (cx, cz) = getRailXZ(samples[j], rail)
                val (dx, dz) = getRailXZ(samples[j + 1], rail)
                val hit = segmentIntersectionXZ(ax, az, bx, bz, cx, cz, dx, dz)
                if (hit != null) {
                    foundJ = j
                    ix = hit.first
                    iz = hit.second
                    break
                }
            }
            if (foundJ > i + 1) {
                for (k in (i + 1)..foundJ) {
                    setRailXZ(samples[k], rail, ix, iz)
                }
                i = foundJ
            } else {
                i++
            }
        }
    }

    private fun pruneOffsetRail(samples: List<RailSample>, rail: Int) {
        val n = samples.size
        if (n < 4) return

        // Pass 1: Look ahead in 2D XZ to find genuine offset segment crossings on tight concave turns
        //         and collapse crossed loops cleanly onto the exact 2D intersection point.
        collapseCrossingLoops(samples, rail, limitAhead = 96)

        // Pass 2: Prevent single-step backward reversals when an offset chord opposes base direction
        repeat(4) {
            for (k in 0 until n - 1) {
                val bdx = samples[k + 1].baseX - samples[k].baseX
                val bdz = samples[k + 1].baseZ - samples[k].baseZ
                if (bdx * bdx + bdz * bdz < 1e-6f) continue
                val (px0, pz0) = getRailXZ(samples[k], rail)
                val (px1, pz1) = getRailXZ(samples[k + 1], rail)
                val odx = px1 - px0
                val odz = pz1 - pz0
                if (odx * bdx + odz * bdz < -1e-4f) {
                    val mx = (px0 + px1) * 0.5f
                    val mz = (pz0 + pz1) * 0.5f
                    setRailXZ(samples[k], rail, mx, mz)
                    setRailXZ(samples[k + 1], rail, mx, mz)
                }
            }
        }

        // Pass 3: Re-collapse any residual crossings exposed by Pass 2 midpoint averaging
        collapseCrossingLoops(samples, rail, limitAhead = 96)
    }

    private fun enforceMonotoneRailNesting(samples: List<RailSample>) {
        // Make sure outer rails stay at or beyond inner rails along each sample's outward normal direction
        for (s in samples) {
            val ox = s.ox
            val oz = s.oz
            var minProj = 0f
            val kcProj = max(minProj, (s.kcX - s.baseX) * ox + (s.kcZ - s.baseZ) * oz)
            if (kcProj == minProj) {
                s.kcX = s.baseX + ox * minProj
                s.kcZ = s.baseZ + oz * minProj
            }
            minProj = kcProj

            val kwProj = max(minProj, (s.kwX - s.baseX) * ox + (s.kwZ - s.baseZ) * oz)
            if (kwProj <= minProj + 1e-4f) {
                s.kwX = s.kcX
                s.kwZ = s.kcZ
            }
            minProj = kwProj

            val dwProj = max(minProj, (s.dwX - s.baseX) * ox + (s.dwZ - s.baseZ) * oz)
            if (dwProj <= minProj + 1e-4f) {
                s.dwX = s.kwX
                s.dwZ = s.kwZ
            }
            minProj = dwProj

            val fpProj = max(minProj, (s.fpX - s.baseX) * ox + (s.fpZ - s.baseZ) * oz)
            if (fpProj <= minProj + 1e-4f) {
                s.fpX = s.dwX
                s.fpZ = s.dwZ
            }
            minProj = fpProj

            if (s.hasSkirt) {
                val skProj = max(minProj, (s.skX - s.baseX) * ox + (s.skZ - s.baseZ) * oz)
                if (skProj <= minProj + 1e-4f) {
                    s.skX = s.fpX
                    s.skZ = s.fpZ
                    s.hasSkirt = false
                }
            }
        }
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
