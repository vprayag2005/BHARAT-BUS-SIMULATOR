package com.bharatbussim.game.ui

import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * Procedural 3D Hino RM2 Luxury Coach mesh fallback matching the exact `HRM4` vertex
 * layout (16 floats/vertex), kinematic pivots (`HINO_BUS_VS`), and material IDs (`HINO_BUS_FS`).
 *
 * Used automatically whenever `hino_rm2_real_mesh.bin` is absent or corrupted so Cam 1 (Chase)
 * and Cam 3 (Orbit) always render a complete articulated coach with animated wheels, steering,
 * passenger door, optical lights, rooftop AC, mirrors, solar glass, and interior seating.
 */
internal object HinoProceduralFallbackMeshBuilder {
    private const val PART_BODY_STATIC = 0
    private const val PART_HEADLIGHT = 1
    private const val PART_BRAKELIGHT = 2
    private const val PART_REVERSE_LIGHT = 3
    private const val PART_BLINKER_LEFT = 4
    private const val PART_BLINKER_RIGHT = 5
    private const val PART_WHEEL_FL = 6
    private const val PART_WHEEL_FR = 7
    private const val PART_WHEEL_ML = 8
    private const val PART_WHEEL_RL = 9
    private const val PART_WHEEL_MR = 10
    private const val PART_WHEEL_RR = 11
    private const val PART_STEERING_WHEEL = 12
    private const val PART_GLASS_SEMI = 13

    private const val MAT_BODY_PAINT = 0
    private const val MAT_MATTE_RUBBER = 1
    private const val MAT_CHROME = 2
    private const val MAT_LAMP_HEADLIGHT = 3
    private const val MAT_LAMP_TAIL = 4
    private const val MAT_LAMP_REVERSE = 5
    private const val MAT_LAMP_AMBER = 6
    private const val MAT_MIRROR_GLASS = 7
    private const val MAT_SOLAR_GLASS = 8
    private const val MAT_INTERIOR = 9
    private const val MAT_AC_ROOF = 10
    private const val MAT_AC_GRILLE = 11

    private const val FLOATS_PER_VERT = 16

    private data class V3(val x: Float, val y: Float, val z: Float)

    private class MeshAccumulator {
        private var floats = FloatArray(16384 * FLOATS_PER_VERT)
        private var vertCount = 0
        private var cullIdx = IntArray(24576)
        private var cullCount = 0
        private var doubleIdx = IntArray(4096)
        private var doubleCount = 0
        private var glassIdx = IntArray(4096)
        private var glassCount = 0

        private fun addVert(
            px: Float, py: Float, pz: Float,
            nx: Float, ny: Float, nz: Float,
            u: Float, v: Float,
            r: Float, g: Float, b: Float, a: Float,
            partId: Int, matType: Int, doorFlag: Float, bias: Float
        ): Int {
            val idx = vertCount
            val needed = (idx + 1) * FLOATS_PER_VERT
            if (needed > floats.size) {
                floats = floats.copyOf(floats.size * 2)
            }
            var c = idx * FLOATS_PER_VERT
            floats[c++] = px; floats[c++] = py; floats[c++] = pz
            floats[c++] = nx; floats[c++] = ny; floats[c++] = nz
            floats[c++] = u; floats[c++] = v
            floats[c++] = r; floats[c++] = g; floats[c++] = b; floats[c++] = a
            floats[c++] = partId.toFloat(); floats[c++] = matType.toFloat()
            floats[c++] = doorFlag; floats[c] = bias
            vertCount++
            return idx
        }

        private fun pushIdx(target: Int, idx: Int) {
            when (target) {
                0 -> {
                    if (cullCount >= cullIdx.size) cullIdx = cullIdx.copyOf(cullIdx.size * 2)
                    cullIdx[cullCount++] = idx
                }
                1 -> {
                    if (doubleCount >= doubleIdx.size) doubleIdx = doubleIdx.copyOf(doubleIdx.size * 2)
                    doubleIdx[doubleCount++] = idx
                }
                else -> {
                    if (glassCount >= glassIdx.size) glassIdx = glassIdx.copyOf(glassIdx.size * 2)
                    glassIdx[glassCount++] = idx
                }
            }
        }

        fun addTri(
            p0: V3, p1: V3, p2: V3,
            uv0: Pair<Float, Float>, uv1: Pair<Float, Float>, uv2: Pair<Float, Float>,
            outwardHint: V3,
            r: Float, g: Float, b: Float, a: Float,
            partId: Int, matType: Int, doorFlag: Float = 0f,
            doubleSided: Boolean = false, bias: Float = 0f,
            smoothNormals: Triple<V3, V3, V3>? = null
        ) {
            val ux = p1.x - p0.x; val uy = p1.y - p0.y; val uz = p1.z - p0.z
            val vx = p2.x - p0.x; val vy = p2.y - p0.y; val vz = p2.z - p0.z
            // LH GL_CCW normal = (p2 - p0) x (p1 - p0)
            var cx = uz * vy - uy * vz
            var cy = ux * vz - uz * vx
            var cz = uy * vx - ux * vy
            val len = sqrt(cx * cx + cy * cy + cz * cz)
            if (len < 1e-6f) return

            val dot = cx * outwardHint.x + cy * outwardHint.y + cz * outwardHint.z
            val flip = dot < 0f
            val aP = p0
            val bP = if (flip) p2 else p1
            val cP = if (flip) p1 else p2
            val aUv = uv0
            val bUv = if (flip) uv2 else uv1
            val cUv = if (flip) uv1 else uv2
            if (flip) {
                cx = -cx; cy = -cy; cz = -cz
            }
            val nx = cx / len; val ny = cy / len; val nz = cz / len
            val n0 = smoothNormals?.first ?: V3(nx, ny, nz)
            val n1 = smoothNormals?.let { if (flip) it.third else it.second } ?: V3(nx, ny, nz)
            val n2 = smoothNormals?.let { if (flip) it.second else it.third } ?: V3(nx, ny, nz)

            val bucket = when {
                partId == PART_GLASS_SEMI || a < 0.96f -> 2
                doubleSided -> 1
                else -> 0
            }
            val i0 = addVert(aP.x, aP.y, aP.z, n0.x, n0.y, n0.z, aUv.first, aUv.second, r, g, b, a, partId, matType, doorFlag, bias)
            val i1 = addVert(bP.x, bP.y, bP.z, n1.x, n1.y, n1.z, bUv.first, bUv.second, r, g, b, a, partId, matType, doorFlag, bias)
            val i2 = addVert(cP.x, cP.y, cP.z, n2.x, n2.y, n2.z, cUv.first, cUv.second, r, g, b, a, partId, matType, doorFlag, bias)
            pushIdx(bucket, i0); pushIdx(bucket, i1); pushIdx(bucket, i2)

            if (doorFlag == 1f && bucket != 2) {
                val j0 = addVert(aP.x, aP.y, aP.z, -n0.x, -n0.y, -n0.z, aUv.first, aUv.second, 0.14f, 0.16f, 0.19f, 1f, partId, MAT_INTERIOR, 2f, bias + 0.004f)
                val j1 = addVert(cP.x, cP.y, cP.z, -n2.x, -n2.y, -n2.z, cUv.first, cUv.second, 0.14f, 0.16f, 0.19f, 1f, partId, MAT_INTERIOR, 2f, bias + 0.004f)
                val j2 = addVert(bP.x, bP.y, bP.z, -n1.x, -n1.y, -n1.z, bUv.first, bUv.second, 0.14f, 0.16f, 0.19f, 1f, partId, MAT_INTERIOR, 2f, bias + 0.004f)
                pushIdx(0, j0); pushIdx(0, j1); pushIdx(0, j2)
            }
        }

        fun addQuad(
            p0: V3, p1: V3, p2: V3, p3: V3,
            uv0: Pair<Float, Float>, uv1: Pair<Float, Float>,
            uv2: Pair<Float, Float>, uv3: Pair<Float, Float>,
            outwardHint: V3,
            r: Float, g: Float, b: Float, a: Float,
            partId: Int, matType: Int, doorFlag: Float = 0f,
            doubleSided: Boolean = false, bias: Float = 0f,
            norms: Array<V3>? = null
        ) {
            val s0 = norms?.let { Triple(it[0], it[1], it[2]) }
            val s1 = norms?.let { Triple(it[0], it[2], it[3]) }
            addTri(p0, p1, p2, uv0, uv1, uv2, outwardHint, r, g, b, a, partId, matType, doorFlag, doubleSided, bias, s0)
            addTri(p0, p2, p3, uv0, uv2, uv3, outwardHint, r, g, b, a, partId, matType, doorFlag, doubleSided, bias, s1)
        }

        fun addBox(
            x0: Float, y0: Float, z0: Float,
            x1: Float, y1: Float, z1: Float,
            r: Float, g: Float, b: Float, a: Float,
            partId: Int, matType: Int,
            uvMapper: ((V3) -> Pair<Float, Float>)? = null,
            bias: Float = 0f,
            doubleSided: Boolean = false
        ) {
            val c000 = V3(x0, y0, z0); val c100 = V3(x1, y0, z0)
            val c110 = V3(x1, y1, z0); val c010 = V3(x0, y1, z0)
            val c001 = V3(x0, y0, z1); val c101 = V3(x1, y0, z1)
            val c111 = V3(x1, y1, z1); val c011 = V3(x0, y1, z1)
            fun uv(p: V3) = uvMapper?.invoke(p) ?: (0.5f to 0.5f)
            // +Z Front, -Z Back, -X Left, +X Right, +Y Top, -Y Bottom
            addQuad(c001, c101, c111, c011, uv(c001), uv(c101), uv(c111), uv(c011), V3(0f, 0f, 1f), r, g, b, a, partId, matType, 0f, doubleSided, bias)
            addQuad(c100, c000, c010, c110, uv(c100), uv(c000), uv(c010), uv(c110), V3(0f, 0f, -1f), r, g, b, a, partId, matType, 0f, doubleSided, bias)
            addQuad(c000, c001, c011, c010, uv(c000), uv(c001), uv(c011), uv(c010), V3(-1f, 0f, 0f), r, g, b, a, partId, matType, 0f, doubleSided, bias)
            addQuad(c101, c100, c110, c111, uv(c101), uv(c100), uv(c110), uv(c111), V3(1f, 0f, 0f), r, g, b, a, partId, matType, 0f, doubleSided, bias)
            addQuad(c011, c111, c110, c010, uv(c011), uv(c111), uv(c110), uv(c010), V3(0f, 1f, 0f), r, g, b, a, partId, matType, 0f, doubleSided, bias)
            addQuad(c000, c100, c101, c001, uv(c000), uv(c100), uv(c101), uv(c001), V3(0f, -1f, 0f), r, g, b, a, partId, matType, 0f, doubleSided, bias)
        }

        fun build(): HinoRealIndexedMesh {
            return HinoRealIndexedMesh(
                vertexCount = vertCount,
                vertexFloats = floats.copyOf(vertCount * FLOATS_PER_VERT),
                opaqueCullIndices = cullIdx.copyOf(cullCount),
                opaqueDoubleIndices = doubleIdx.copyOf(doubleCount),
                glassIndices = glassIdx.copyOf(glassCount)
            )
        }
    }

    private fun bodyUv(p: V3): Pair<Float, Float> {
        val u = 0.12f + 0.86f * ((p.z + 6.25f) / 12.10f).coerceIn(0f, 1f)
        val v = 0.98f - 0.96f * ((p.y - 0.35f) / 3.10f).coerceIn(0f, 1f)
        return u to v
    }

    private fun bodySillY(z: Float): Float {
        if (z <= 2.35f) return 2.114f
        val t = ((z - 2.35f) / (4.38f - 2.35f)).coerceIn(0f, 1f)
        return 2.114f + (1.56f - 2.114f) * t
    }

    private fun frontProfileZ(x: Float, baseZ: Float): Float {
        val nx = (x / 1.24f).coerceIn(-1f, 1f)
        return baseZ + 0.14f * (1f - nx * nx)
    }

    private fun rearProfileZ(x: Float, baseZ: Float): Float {
        val nx = (x / 1.24f).coerceIn(-1f, 1f)
        return baseZ - 0.06f * (1f - nx * nx)
    }

    private fun roofY(x: Float): Float {
        val nx = (x / 1.24f).coerceIn(-1f, 1f)
        return 3.10f + 0.24f * (1f - nx * nx)
    }

    fun buildFallbackIndexedMesh(): HinoRealIndexedMesh {
        val m = MeshAccumulator()

        // 1. Side Lower Coachwork Walls with Circular Wheel-Arch Cutouts (z in [-6.14 .. +5.62])
        buildSideWallsWithArches(m)

        // 2. Front Fascia, Bumper Intake, Grille, Lamps & Sloped Panoramic Windshield
        buildFrontFascia(m)

        // 3. Rear Engine Hatch, Exhaust, Taillights & Curved Rear Windshield
        buildRearFascia(m)

        // 4. Arched Roof Crown & Rooftop AC Unit + Perforated Condenser Grilles
        buildRoofAndAc(m)

        // 5. Animated Passenger Entry Door Leaf (Left x = -1.24, z in [4.382..5.240], doorFlag=1)
        buildEntryDoorLeaf(m)

        // 6. Wing Mirrors (Arms + Reflective Silver Glass)
        buildWingMirrors(m)

        // 7. Interior Floor, Wheel-Well Tubs, Dashboard, Passenger Seats & 3D Steering Wheel
        buildInteriorAndSteering(m)

        // 8. Six Detailed 3D Wheels (Grooved Rubber Tires + Brushed Alloy Rims & Hubs)
        buildSixWheels(m)

        return m.build()
    }

    private fun buildSideWallsWithArches(m: MeshAccumulator) {
        val sideX = 1.24f
        val archRadius = 0.60f
        val archCenterY = 0.52f
        val botY = 0.44f

        for (isLeft in listOf(true, false)) {
            val x = if (isLeft) -sideX else sideX
            val outN = V3(if (isLeft) -1f else 1f, 0f, 0f)

            // Solid lower body spans (excluding wheel arches & left passenger door bay [4.382..5.240])
            val spans = mutableListOf(
                -6.14f to -3.40f,
                -2.20f to 2.40f,
                3.60f to 4.382f
            )
            if (!isLeft) {
                spans.add(4.382f to 5.64f)
            } else {
                spans.add(5.240f to 5.64f)
            }

            for ((zA, zB) in spans) {
                val sillA = bodySillY(zA)
                val sillB = bodySillY(zB)
                val p0 = V3(x, botY, zA); val p1 = V3(x, botY, zB)
                val p2 = V3(x, sillB, zB); val p3 = V3(x, sillA, zA)
                m.addQuad(p0, p1, p2, p3, bodyUv(p0), bodyUv(p1), bodyUv(p2), bodyUv(p3), outN, 1f, 1f, 1f, 1f, PART_BODY_STATIC, MAT_BODY_PAINT)
            }

            // Sculpted wheel-arch spandrels above Front (z=3.00) & Rear (z=-2.80) axles
            val archSegs = 10
            for (zAx in floatArrayOf(-2.80f, 3.00f)) {
                for (i in 0 until archSegs) {
                    val a0 = PI.toFloat() * (1f - i.toFloat() / archSegs)
                    val a1 = PI.toFloat() * (1f - (i + 1).toFloat() / archSegs)
                    val z0 = zAx + cos(a0) * archRadius
                    val y0 = (archCenterY + sin(a0) * archRadius).coerceAtLeast(botY)
                    val z1 = zAx + cos(a1) * archRadius
                    val y1 = (archCenterY + sin(a1) * archRadius).coerceAtLeast(botY)
                    val s0 = bodySillY(z0)
                    val s1 = bodySillY(z1)
                    val p0 = V3(x, y0, z0); val p1 = V3(x, y1, z1)
                    val p2 = V3(x, s1, z1); val p3 = V3(x, s0, z0)
                    m.addQuad(p0, p1, p2, p3, bodyUv(p0), bodyUv(p1), bodyUv(p2), bodyUv(p3), outN, 1f, 1f, 1f, 1f, PART_BODY_STATIC, MAT_BODY_PAINT)
                }
            }

            // Upper window header cantrail above all side windows (y = 2.94 .. 3.10)
            val cantrailZ1 = 5.26f
            val c0 = V3(x, 2.94f, -6.14f); val c1 = V3(x, 2.94f, cantrailZ1)
            val c2 = V3(x, 3.10f, cantrailZ1); val c3 = V3(x, 3.10f, -6.14f)
            m.addQuad(c0, c1, c2, c3, bodyUv(c0), bodyUv(c1), bodyUv(c2), bodyUv(c3), outN, 1f, 1f, 1f, 1f, PART_BODY_STATIC, MAT_BODY_PAINT)

            // Window pillars (matte obsidian rubber) & tinted solar glass panes
            val pillars = floatArrayOf(-6.14f, -5.62f, -4.50f, -3.02f, -1.70f, -0.38f, 0.94f, 2.04f, 4.382f)
            for (k in pillars.indices) {
                val pz = pillars[k]
                val pWidth = if (k == 0 || k == pillars.lastIndex) 0.14f else 0.08f
                val sill = bodySillY(pz)
                val q0 = V3(x, sill, pz - pWidth * 0.5f); val q1 = V3(x, sill, pz + pWidth * 0.5f)
                val q2 = V3(x, 2.94f, pz + pWidth * 0.5f); val q3 = V3(x, 2.94f, pz - pWidth * 0.5f)
                m.addQuad(q0, q1, q2, q3, 0.5f to 0.5f, 0.5f to 0.5f, 0.5f to 0.5f, 0.5f to 0.5f, outN, 0.09f, 0.10f, 0.12f, 1f, PART_BODY_STATIC, MAT_MATTE_RUBBER)

                if (k < pillars.lastIndex) {
                    val gZ0 = pz + pWidth * 0.5f
                    val nextW = if (k + 1 == pillars.lastIndex) 0.14f else 0.08f
                    val gZ1 = pillars[k + 1] - nextW * 0.5f
                    val gs0 = bodySillY(gZ0); val gs1 = bodySillY(gZ1)
                    val gp0 = V3(x * 0.985f, gs0, gZ0); val gp1 = V3(x * 0.985f, gs1, gZ1)
                    val gp2 = V3(x * 0.985f, 2.94f, gZ1); val gp3 = V3(x * 0.985f, 2.94f, gZ0)
                    m.addQuad(gp0, gp1, gp2, gp3, 0.5f to 0.5f, 0.5f to 0.5f, 0.5f to 0.5f, 0.5f to 0.5f, outN, 0.06f, 0.11f, 0.16f, 0.78f, PART_GLASS_SEMI, MAT_SOLAR_GLASS, bias = -0.006f)
                }
            }
            if (!isLeft) {
                // Driver right-side angled front window pane + front A-pillar rubber surround
                val gp0 = V3(x * 0.985f, bodySillY(4.45f), 4.45f)
                val gp1 = V3(x * 0.985f, 1.56f, 5.42f)
                val gp2 = V3(x * 0.985f, 2.94f, 5.20f)
                val gp3 = V3(x * 0.985f, 2.94f, 4.45f)
                m.addQuad(gp0, gp1, gp2, gp3, 0.5f to 0.5f, 0.5f to 0.5f, 0.5f to 0.5f, 0.5f to 0.5f, outN, 0.06f, 0.11f, 0.16f, 0.78f, PART_GLASS_SEMI, MAT_SOLAR_GLASS, bias = -0.006f)
            }
            // Forward A-pillar closing side edge cleanly into windshield slope (z = 5.24..5.64)
            val ap0 = V3(x, 1.48f, 5.42f); val ap1 = V3(x, 1.48f, 5.64f)
            val ap2 = V3(x, 3.04f, 5.32f); val ap3 = V3(x, 3.04f, 5.20f)
            m.addQuad(ap0, ap1, ap2, ap3, 0.5f to 0.5f, 0.5f to 0.5f, 0.5f to 0.5f, 0.5f to 0.5f, outN, 0.09f, 0.10f, 0.12f, 1f, PART_BODY_STATIC, MAT_MATTE_RUBBER)

            // Orange side clearance markers along skirt & chrome belt trim
            for (mz in floatArrayOf(-4.80f, -0.80f, 1.60f, 3.90f)) {
                val b0 = V3(x + (if (isLeft) -0.008f else 0.008f), 0.62f, mz - 0.06f)
                val b1 = V3(b0.x, 0.62f, mz + 0.06f)
                val b2 = V3(b0.x, 0.67f, mz + 0.06f)
                val b3 = V3(b0.x, 0.67f, mz - 0.06f)
                m.addQuad(b0, b1, b2, b3, 0.02f to 0.44f, 0.08f to 0.44f, 0.08f to 0.56f, 0.02f to 0.56f, outN, 0.98f, 0.62f, 0.07f, 1f, if (isLeft) PART_BLINKER_LEFT else PART_BLINKER_RIGHT, MAT_LAMP_AMBER, bias = -0.006f)
            }
        }
    }

    private fun buildFrontFascia(m: MeshAccumulator) {
        val segs = 6
        val frontN = V3(0f, 0f, 1f)

        // Curved lower nose & bumper (y = 0.44 .. 1.48)
        for (i in 0 until segs) {
            val x0 = -1.24f + 2.48f * i / segs
            val x1 = -1.24f + 2.48f * (i + 1) / segs
            val z0Bot = frontProfileZ(x0, 5.64f)
            val z1Bot = frontProfileZ(x1, 5.64f)
            val z0Top = frontProfileZ(x0, 5.60f)
            val z1Top = frontProfileZ(x1, 5.60f)
            val p0 = V3(x0, 0.44f, z0Bot); val p1 = V3(x1, 0.44f, z1Bot)
            val p2 = V3(x1, 1.48f, z1Top); val p3 = V3(x0, 1.48f, z0Top)
            m.addQuad(p0, p1, p2, p3, bodyUv(p0), bodyUv(p1), bodyUv(p2), bodyUv(p3), frontN, 1f, 1f, 1f, 1f, PART_BODY_STATIC, MAT_BODY_PAINT)

            // Sloped curved panoramic front windshield (y = 1.48 .. 3.04)
            val z0WinBot = z0Top - 0.01f; val z1WinBot = z1Top - 0.01f
            val z0WinTop = frontProfileZ(x0, 5.36f); val z1WinTop = frontProfileZ(x1, 5.36f)
            val w0 = V3(x0, 1.48f, z0WinBot); val w1 = V3(x1, 1.48f, z1WinBot)
            val w2 = V3(x1, 2.74f, z1WinTop); val w3 = V3(x0, 2.74f, z0WinTop)
            m.addQuad(w0, w1, w2, w3, 0.5f to 0.5f, 0.5f to 0.5f, 0.5f to 0.5f, 0.5f to 0.5f, frontN, 0.08f, 0.14f, 0.20f, 0.62f, PART_GLASS_SEMI, MAT_SOLAR_GLASS, bias = -0.008f)

            // Top smoked windshield sunband (y = 2.74 .. 3.04)
            val s2 = V3(x1, 3.04f, z1WinTop - 0.04f); val s3 = V3(x0, 3.04f, z0WinTop - 0.04f)
            m.addQuad(w3, w2, s2, s3, 0.5f to 0.5f, 0.5f to 0.5f, 0.5f to 0.5f, 0.5f to 0.5f, frontN, 0.05f, 0.09f, 0.14f, 0.86f, PART_GLASS_SEMI, MAT_SOLAR_GLASS, bias = -0.008f)

            // Upper eyebrow header above windshield (y = 3.04 .. roofY)
            val h2 = V3(x1, roofY(x1), z1WinTop - 0.12f); val h3 = V3(x0, roofY(x0), z0WinTop - 0.12f)
            m.addQuad(s3, s2, h2, h3, bodyUv(s3), bodyUv(s2), bodyUv(h2), bodyUv(h3), frontN, 1f, 1f, 1f, 1f, PART_BODY_STATIC, MAT_BODY_PAINT)
        }

        // Front bumper dark grille recess + chrome center V-badge + plate holder
        m.addBox(-0.56f, 0.48f, 5.75f, 0.56f, 0.66f, 5.82f, 0.07f, 0.08f, 0.10f, 1f, PART_BODY_STATIC, MAT_MATTE_RUBBER, bias = -0.004f)
        m.addBox(-0.62f, 0.88f, 5.76f, 0.62f, 1.10f, 5.83f, 0.08f, 0.09f, 0.11f, 1f, PART_BODY_STATIC, MAT_MATTE_RUBBER, bias = -0.004f)
        m.addBox(-0.22f, 1.18f, 5.77f, 0.22f, 1.28f, 5.84f, 0.88f, 0.90f, 0.94f, 1f, PART_BODY_STATIC, MAT_CHROME, bias = -0.006f)
        m.addBox(-0.28f, 0.68f, 5.77f, 0.28f, 0.80f, 5.83f, 0.94f, 0.78f, 0.10f, 1f, PART_BODY_STATIC, MAT_BODY_PAINT, bias = -0.006f)

        // Left & Right dual headlamps + outer amber turn indicators
        for (isLeft in listOf(true, false)) {
            val s = if (isLeft) -1f else 1f
            val xIn = 0.70f * s
            val xOut = 1.12f * s
            val xLo = minOf(xIn, xOut); val xHi = maxOf(xIn, xOut)
            val zF = frontProfileZ(0.75f, 5.66f)
            // Matte black bezel + crystal projector lens
            m.addBox(xLo - 0.03f, 0.72f, zF - 0.02f, xHi + 0.03f, 0.98f, zF + 0.03f, 0.09f, 0.10f, 0.12f, 1f, PART_BODY_STATIC, MAT_MATTE_RUBBER, bias = -0.006f)
            val p0 = V3(xLo + 0.02f, 0.75f, zF + 0.038f); val p1 = V3(xHi - 0.02f, 0.75f, zF + 0.038f)
            val p2 = V3(xHi - 0.02f, 0.95f, zF + 0.038f); val p3 = V3(xLo + 0.02f, 0.95f, zF + 0.038f)
            m.addQuad(p0, p1, p2, p3, 0.02f to 0.03f, 0.08f to 0.03f, 0.08f to 0.17f, 0.02f to 0.17f, frontN, 0.94f, 0.97f, 1.0f, 1f, PART_HEADLIGHT, MAT_LAMP_HEADLIGHT, bias = -0.010f)

            // Outer amber blinker bar above headlamp
            val axLo = minOf(0.86f * s, 1.14f * s); val axHi = maxOf(0.86f * s, 1.14f * s)
            val a0 = V3(axLo, 1.00f, zF + 0.034f); val a1 = V3(axHi, 1.00f, zF + 0.034f)
            val a2 = V3(axHi, 1.08f, zF + 0.034f); val a3 = V3(axLo, 1.08f, zF + 0.034f)
            m.addQuad(a0, a1, a2, a3, 0.02f to 0.43f, 0.08f to 0.43f, 0.08f to 0.57f, 0.02f to 0.57f, frontN, 0.98f, 0.62f, 0.06f, 1f, if (isLeft) PART_BLINKER_LEFT else PART_BLINKER_RIGHT, MAT_LAMP_AMBER, bias = -0.012f)
        }

        // Dual windshield wipers
        for (wx in listOf(-0.48f, 0.18f)) {
            m.addBox(wx - 0.34f, 1.50f, 5.74f, wx + 0.30f, 1.54f, 5.77f, 0.07f, 0.08f, 0.10f, 1f, PART_BODY_STATIC, MAT_MATTE_RUBBER, bias = -0.010f)
        }
    }

    private fun buildRearFascia(m: MeshAccumulator) {
        val segs = 6
        val backN = V3(0f, 0f, -1f)
        for (i in 0 until segs) {
            val x0 = -1.24f + 2.48f * i / segs
            val x1 = -1.24f + 2.48f * (i + 1) / segs
            val z0 = rearProfileZ(x0, -6.14f)
            val z1 = rearProfileZ(x1, -6.14f)
            val p0 = V3(x0, 0.44f, z0); val p1 = V3(x1, 0.44f, z1)
            val p2 = V3(x1, 2.11f, z1); val p3 = V3(x0, 2.11f, z0)
            m.addQuad(p0, p1, p2, p3, bodyUv(p0), bodyUv(p1), bodyUv(p2), bodyUv(p3), backN, 1f, 1f, 1f, 1f, PART_BODY_STATIC, MAT_BODY_PAINT)

            // Rear glass band (inner 0.96m) & outer painted pillars
            val midX = 0.5f * (x0 + x1)
            if (abs(midX) < 0.96f) {
                val g0 = V3(x0, 2.11f, z0); val g1 = V3(x1, 2.11f, z1)
                val g2 = V3(x1, 3.02f, z1); val g3 = V3(x0, 3.02f, z0)
                m.addQuad(g0, g1, g2, g3, 0.5f to 0.5f, 0.5f to 0.5f, 0.5f to 0.5f, 0.5f to 0.5f, backN, 0.07f, 0.12f, 0.18f, 0.84f, PART_GLASS_SEMI, MAT_SOLAR_GLASS, bias = -0.006f)
            } else {
                val q0 = V3(x0, 2.11f, z0); val q1 = V3(x1, 2.11f, z1)
                val q2 = V3(x1, 3.02f, z1); val q3 = V3(x0, 3.02f, z0)
                m.addQuad(q0, q1, q2, q3, bodyUv(q0), bodyUv(q1), bodyUv(q2), bodyUv(q3), backN, 1f, 1f, 1f, 1f, PART_BODY_STATIC, MAT_BODY_PAINT)
            }
            val r2 = V3(x1, roofY(x1), z1); val r3 = V3(x0, roofY(x0), z0)
            val u0 = V3(x0, 3.02f, z0); val u1 = V3(x1, 3.02f, z1)
            m.addQuad(u0, u1, r2, r3, bodyUv(u0), bodyUv(u1), bodyUv(r2), bodyUv(r3), backN, 1f, 1f, 1f, 1f, PART_BODY_STATIC, MAT_BODY_PAINT)
        }

        // Rear taillight clusters: Red LED brake bars + White reverse + Amber turn blinkers + High-mount brake strip
        for (isLeft in listOf(true, false)) {
            val s = if (isLeft) -1f else 1f
            val xLo = minOf(0.88f * s, 1.16f * s); val xHi = maxOf(0.88f * s, 1.16f * s)
            val zR = rearProfileZ(1.02f, -6.16f)
            val r0 = V3(xLo, 1.02f, zR); val r1 = V3(xHi, 1.02f, zR)
            val r2 = V3(xHi, 1.56f, zR); val r3 = V3(xLo, 1.56f, zR)
            m.addQuad(r0, r1, r2, r3, 0.02f to 0.23f, 0.08f to 0.23f, 0.08f to 0.37f, 0.02f to 0.37f, backN, 0.85f, 0.09f, 0.11f, 1f, PART_BRAKELIGHT, MAT_LAMP_TAIL, bias = -0.008f)

            val w0 = V3(xLo, 0.78f, zR - 0.004f); val w1 = V3(xHi, 0.78f, zR - 0.004f)
            val w2 = V3(xHi, 0.90f, zR - 0.004f); val w3 = V3(xLo, 0.90f, zR - 0.004f)
            m.addQuad(w0, w1, w2, w3, 0.02f to 0.43f, 0.08f to 0.43f, 0.08f to 0.57f, 0.02f to 0.57f, backN, 0.92f, 0.94f, 0.98f, 1f, PART_REVERSE_LIGHT, MAT_LAMP_REVERSE, bias = -0.010f)

            val a0 = V3(xLo, 0.91f, zR - 0.004f); val a1 = V3(xHi, 0.91f, zR - 0.004f)
            val a2 = V3(xHi, 1.01f, zR - 0.004f); val a3 = V3(xLo, 1.01f, zR - 0.004f)
            m.addQuad(a0, a1, a2, a3, 0.02f to 0.43f, 0.08f to 0.43f, 0.08f to 0.57f, 0.02f to 0.57f, backN, 0.98f, 0.62f, 0.06f, 1f, if (isLeft) PART_BLINKER_LEFT else PART_BLINKER_RIGHT, MAT_LAMP_AMBER, bias = -0.010f)
        }
        // Upper rear brake bar + chrome engine handle + exhaust tip
        val zMid = rearProfileZ(0f, -6.16f)
        m.addQuad(V3(-0.36f, 3.04f, zMid), V3(0.36f, 3.04f, zMid), V3(0.36f, 3.12f, zMid), V3(-0.36f, 3.12f, zMid), 0.02f to 0.23f, 0.08f to 0.23f, 0.08f to 0.37f, 0.02f to 0.37f, backN, 0.86f, 0.09f, 0.11f, 1f, PART_BRAKELIGHT, MAT_LAMP_TAIL, bias = -0.008f)
        m.addBox(-0.14f, 0.86f, zMid - 0.03f, 0.14f, 0.94f, zMid, 0.86f, 0.89f, 0.94f, 1f, PART_BODY_STATIC, MAT_CHROME, bias = -0.006f)
        m.addBox(-0.96f, 0.38f, zMid - 0.10f, -0.78f, 0.47f, zMid + 0.05f, 0.78f, 0.80f, 0.84f, 1f, PART_BODY_STATIC, MAT_CHROME, bias = -0.004f)
    }

    private fun buildRoofAndAc(m: MeshAccumulator) {
        val segs = 6
        val upN = V3(0f, 1f, 0f)
        for (i in 0 until segs) {
            val x0 = -1.24f + 2.48f * i / segs
            val x1 = -1.24f + 2.48f * (i + 1) / segs
            val y0 = roofY(x0); val y1 = roofY(x1)
            val z0Rear = rearProfileZ(x0, -6.14f)
            val z1Rear = rearProfileZ(x1, -6.14f)
            val z0Front = frontProfileZ(x0, 5.36f) - 0.12f
            val z1Front = frontProfileZ(x1, 5.36f) - 0.12f
            val p0 = V3(x0, y0, z0Rear); val p1 = V3(x1, y1, z1Rear)
            val p2 = V3(x1, y1, z1Front); val p3 = V3(x0, y0, z0Front)
            val pearlUv = 0.50f to 0.08f
            m.addQuad(p0, p1, p2, p3, pearlUv, pearlUv, pearlUv, pearlUv, upN, 1f, 1f, 1f, 1f, PART_BODY_STATIC, MAT_BODY_PAINT)
        }

        // Sculpted Pearl White rooftop AC condenser housing
        m.addBox(-0.92f, 3.31f, -3.10f, 0.92f, 3.62f, 2.50f, 0.95f, 0.96f, 0.99f, 1f, PART_BODY_STATIC, MAT_AC_ROOF, bias = -0.004f)
        // Three dark perforated AC fan condenser grilles on top (Tile 5 UVs)
        for (gz in floatArrayOf(-2.0f, -0.3f, 1.4f)) {
            m.addQuad(
                V3(-0.68f, 3.626f, gz - 0.52f), V3(0.68f, 3.626f, gz - 0.52f),
                V3(0.68f, 3.626f, gz + 0.52f), V3(-0.68f, 3.626f, gz + 0.52f),
                0.02f to 0.83f, 0.08f to 0.83f, 0.08f to 0.97f, 0.02f to 0.97f,
                upN, 0.90f, 0.92f, 0.94f, 1f, PART_BODY_STATIC, MAT_AC_GRILLE, bias = -0.008f
            )
        }
    }

    private fun buildEntryDoorLeaf(m: MeshAccumulator) {
        // Left side x = -1.24, z in [4.382..5.240], slanting upper front edge per HINO_BUS_VS
        val x = -1.24f
        val leftN = V3(-1f, 0f, 0f)
        val p0 = V3(x, 0.46f, 4.382f); val p1 = V3(x, 0.46f, 5.240f)
        val p2 = V3(x, 1.56f, 5.240f); val p3 = V3(x, 1.56f, 4.382f)
        m.addQuad(p0, p1, p2, p3, bodyUv(p0), bodyUv(p1), bodyUv(p2), bodyUv(p3), leftN, 1f, 1f, 1f, 1f, PART_BODY_STATIC, MAT_BODY_PAINT, doorFlag = 1f)

        // Upper door window frame + glass leaf
        val g0 = V3(x, 1.56f, 4.44f); val g1 = V3(x, 1.56f, 5.20f)
        val g2 = V3(x, 2.49f, 5.068f); val g3 = V3(x, 2.49f, 4.44f)
        m.addQuad(g0, g1, g2, g3, 0.5f to 0.5f, 0.5f to 0.5f, 0.5f to 0.5f, 0.5f to 0.5f, leftN, 0.06f, 0.11f, 0.16f, 0.78f, PART_GLASS_SEMI, MAT_SOLAR_GLASS, doorFlag = 1f, bias = -0.006f)

        // Door top header above glass
        val h0 = V3(x, 2.49f, 4.382f); val h1 = V3(x, 2.49f, 5.068f)
        val h2 = V3(x, 2.94f, 4.98f); val h3 = V3(x, 2.94f, 4.382f)
        m.addQuad(h0, h1, h2, h3, bodyUv(h0), bodyUv(h1), bodyUv(h2), bodyUv(h3), leftN, 1f, 1f, 1f, 1f, PART_BODY_STATIC, MAT_BODY_PAINT, doorFlag = 1f)
    }

    private fun buildWingMirrors(m: MeshAccumulator) {
        for (isLeft in listOf(true, false)) {
            val s = if (isLeft) -1f else 1f
            // Support arm & housing
            val armX0 = 1.24f * s; val armX1 = 1.46f * s
            m.addBox(minOf(armX0, armX1), 2.40f, 5.42f, maxOf(armX0, armX1), 2.46f, 5.56f, 0.08f, 0.09f, 0.11f, 1f, PART_BODY_STATIC, MAT_MATTE_RUBBER)
            m.addBox(minOf(1.40f * s, 1.50f * s), 2.02f, 5.52f, maxOf(1.40f * s, 1.50f * s), 2.44f, 5.62f, 0.08f, 0.09f, 0.11f, 1f, PART_BODY_STATIC, MAT_MATTE_RUBBER)
            // Reflective mirror glass facing rearward (-Z)
            val mLo = minOf(1.41f * s, 1.49f * s); val mHi = maxOf(1.41f * s, 1.49f * s)
            m.addQuad(
                V3(mLo, 2.04f, 5.515f), V3(mHi, 2.04f, 5.515f),
                V3(mHi, 2.42f, 5.515f), V3(mLo, 2.42f, 5.515f),
                0.5f to 0.5f, 0.5f to 0.5f, 0.5f to 0.5f, 0.5f to 0.5f,
                V3(0f, 0f, -1f), 0.78f, 0.85f, 0.92f, 1f, PART_BODY_STATIC, MAT_MIRROR_GLASS, bias = -0.014f
            )
        }
    }

    private fun buildInteriorAndSteering(m: MeshAccumulator) {
        // Dark underbody chassis floor + wheel-well tubs
        m.addBox(-1.14f, 0.42f, -6.05f, 1.14f, 0.52f, 5.45f, 0.07f, 0.08f, 0.10f, 1f, PART_BODY_STATIC, MAT_MATTE_RUBBER, bias = 0.02f)
        // Interior floor & dashboard cowl
        m.addBox(-1.15f, 1.12f, -5.80f, 1.15f, 1.22f, 4.40f, 0.14f, 0.16f, 0.19f, 1f, PART_BODY_STATIC, MAT_INTERIOR, bias = 0.02f)
        m.addBox(-0.85f, 1.22f, 4.75f, 1.15f, 1.82f, 5.52f, 0.14f, 0.16f, 0.20f, 1f, PART_BODY_STATIC, MAT_INTERIOR, bias = 0.02f)

        // 9 rows of 2+2 burgundy passenger seats visible through tinted windows
        for (row in 0 until 9) {
            val sz = -5.10f + row * 1.02f
            m.addBox(-1.10f, 1.24f, sz - 0.22f, -0.30f, 2.08f, sz + 0.16f, 0.34f, 0.15f, 0.15f, 1f, PART_BODY_STATIC, MAT_INTERIOR, bias = 0.025f)
            m.addBox(0.30f, 1.24f, sz - 0.22f, 1.10f, 2.08f, sz + 0.16f, 0.34f, 0.15f, 0.15f, 1f, PART_BODY_STATIC, MAT_INTERIOR, bias = 0.025f)
        }

        // Driver steering wheel (PART_STEERING_WHEEL = 12) tilted 38 deg at (0.62, 1.94, 5.12)
        val swCx = 0.62f; val swCy = 1.94f; val swCz = 5.12f
        val tilt = Math.toRadians(38.0).toFloat()
        val ct = cos(tilt); val st = sin(tilt)
        fun swWorld(lx: Float, ly: Float, lz: Float) = V3(
            swCx + lx,
            swCy + ly * ct - lz * st,
            swCz - ly * st - lz * ct
        )
        val uSegs = 14
        val rimR = 0.23f
        val tubeR = 0.022f
        for (iu in 0 until uSegs) {
            val u0 = (2.0 * PI * iu / uSegs).toFloat()
            val u1 = (2.0 * PI * (iu + 1) / uSegs).toFloat()
            val p00 = swWorld((rimR - tubeR) * cos(u0), (rimR - tubeR) * sin(u0), 0f)
            val p10 = swWorld((rimR + tubeR) * cos(u0), (rimR + tubeR) * sin(u0), 0f)
            val p11 = swWorld((rimR + tubeR) * cos(u1), (rimR + tubeR) * sin(u1), 0f)
            val p01 = swWorld((rimR - tubeR) * cos(u1), (rimR - tubeR) * sin(u1), 0f)
            m.addQuad(p00, p10, p11, p01, 0.5f to 0.5f, 0.5f to 0.5f, 0.5f to 0.5f, 0.5f to 0.5f, V3(0f, 0.6f, -0.8f), 0.10f, 0.12f, 0.14f, 1f, PART_STEERING_WHEEL, MAT_MATTE_RUBBER, doubleSided = true, bias = 0.015f)
        }
        val hub = swWorld(0f, 0f, 0.01f)
        m.addQuad(
            swWorld(-0.06f, -0.05f, 0.01f), swWorld(0.06f, -0.05f, 0.01f),
            swWorld(0.06f, 0.05f, 0.01f), swWorld(-0.06f, 0.05f, 0.01f),
            0.5f to 0.5f, 0.5f to 0.5f, 0.5f to 0.5f, 0.5f to 0.5f,
            V3(0f, 0.6f, -0.8f), 0.14f, 0.16f, 0.20f, 1f, PART_STEERING_WHEEL, MAT_INTERIOR, doubleSided = true, bias = 0.015f
        )
        // Two horizontal spokes
        val _unused = hub
        m.addQuad(swWorld(-0.22f, -0.018f, 0f), swWorld(0.22f, -0.018f, 0f), swWorld(0.22f, 0.018f, 0f), swWorld(-0.22f, 0.018f, 0f), 0.5f to 0.5f, 0.5f to 0.5f, 0.5f to 0.5f, 0.5f to 0.5f, V3(0f, 0.6f, -0.8f), 0.14f, 0.16f, 0.20f, 1f, PART_STEERING_WHEEL, MAT_INTERIOR, doubleSided = true, bias = 0.015f)
    }

    private fun buildSixWheels(m: MeshAccumulator) {
        data class WheelDef(val partId: Int, val cx: Float, val cy: Float, val cz: Float, val isLeft: Boolean)
        val defs = listOf(
            WheelDef(PART_WHEEL_FL, -1.02f, 0.52f, 3.00f, true),
            WheelDef(PART_WHEEL_FR, 1.02f, 0.52f, 3.00f, false),
            WheelDef(PART_WHEEL_ML, -1.02f, 0.52f, -2.80f, true),
            WheelDef(PART_WHEEL_RL, -0.76f, 0.52f, -2.80f, true),
            WheelDef(PART_WHEEL_MR, 1.02f, 0.52f, -2.80f, false),
            WheelDef(PART_WHEEL_RR, 0.76f, 0.52f, -2.80f, false)
        )

        val segs = 20
        val tireR = 0.52f
        val rimR = 0.31f
        val halfW = 0.135f

        for (wd in defs) {
            val xOut = wd.cx + (if (wd.isLeft) -halfW else halfW)
            val xIn = wd.cx + (if (wd.isLeft) halfW else -halfW)
            val sideOutN = V3(if (wd.isLeft) -1f else 1f, 0f, 0f)
            val sideInN = V3(if (wd.isLeft) 1f else -1f, 0f, 0f)

            for (i in 0 until segs) {
                val a0 = (2.0 * PI * i / segs).toFloat()
                val a1 = (2.0 * PI * (i + 1) / segs).toFloat()
                val c0 = cos(a0); val s0 = sin(a0)
                val c1 = cos(a1); val s1 = sin(a1)
                val radOut = V3(0f, 0.5f * (s0 + s1), 0.5f * (c0 + c1))

                // Outer tread cylinder strip (Tile 4 UV)
                val t0 = V3(xIn, wd.cy + s0 * tireR, wd.cz + c0 * tireR)
                val t1 = V3(xOut, wd.cy + s0 * tireR, wd.cz + c0 * tireR)
                val t2 = V3(xOut, wd.cy + s1 * tireR, wd.cz + c1 * tireR)
                val t3 = V3(xIn, wd.cy + s1 * tireR, wd.cz + c1 * tireR)
                val vUv0 = 0.63f + 0.14f * (i.toFloat() / segs)
                val vUv1 = 0.63f + 0.14f * ((i + 1).toFloat() / segs)
                val nT0 = V3(0f, s0, c0); val nT1 = V3(0f, s1, c1)
                m.addQuad(
                    t0, t1, t2, t3,
                    0.02f to vUv0, 0.08f to vUv0, 0.08f to vUv1, 0.02f to vUv1,
                    radOut, 0.16f, 0.17f, 0.19f, 1f, wd.partId, MAT_MATTE_RUBBER,
                    bias = -0.001f, norms = arrayOf(nT0, nT0, nT1, nT1)
                )

                // Outer & Inner rubber tire sidewalls
                val rOut0 = V3(xOut, wd.cy + s0 * rimR, wd.cz + c0 * rimR)
                val rOut1 = V3(xOut, wd.cy + s1 * rimR, wd.cz + c1 * rimR)
                m.addQuad(
                    rOut0, t1, t2, rOut1,
                    0.02f to vUv0, 0.08f to vUv0, 0.08f to vUv1, 0.02f to vUv1,
                    sideOutN, 0.14f, 0.15f, 0.17f, 1f, wd.partId, MAT_MATTE_RUBBER, bias = -0.001f
                )

                val rIn0 = V3(xIn, wd.cy + s0 * rimR, wd.cz + c0 * rimR)
                val rIn1 = V3(xIn, wd.cy + s1 * rimR, wd.cz + c1 * rimR)
                m.addQuad(
                    t0, rIn0, rIn1, t3,
                    0.02f to vUv0, 0.08f to vUv0, 0.08f to vUv1, 0.02f to vUv1,
                    sideInN, 0.14f, 0.15f, 0.17f, 1f, wd.partId, MAT_MATTE_RUBBER, bias = -0.001f
                )

                // Brushed alloy wheel rim dish + raised center hub
                val hubR = 0.11f
                val xDish = xOut + (if (wd.isLeft) 0.04f else -0.04f)
                val h0 = V3(xDish, wd.cy + s0 * hubR, wd.cz + c0 * hubR)
                val h1 = V3(xDish, wd.cy + s1 * hubR, wd.cz + c1 * hubR)
                m.addQuad(
                    h0, rOut0, rOut1, h1,
                    0.5f to 0.5f, 0.5f to 0.5f, 0.5f to 0.5f, 0.5f to 0.5f,
                    sideOutN, 0.83f, 0.86f, 0.91f, 1f, wd.partId, MAT_CHROME, bias = -0.004f
                )

                // Center hub cap wedge
                val hCap = V3(xOut, wd.cy, wd.cz)
                val hOut0 = V3(xOut, wd.cy + s0 * hubR, wd.cz + c0 * hubR)
                val hOut1 = V3(xOut, wd.cy + s1 * hubR, wd.cz + c1 * hubR)
                m.addTri(
                    hCap, hOut0, hOut1,
                    0.5f to 0.5f, 0.5f to 0.5f, 0.5f to 0.5f,
                    sideOutN, 0.78f, 0.82f, 0.88f, 1f, wd.partId, MAT_CHROME, bias = -0.004f
                )
            }
        }
    }
}
