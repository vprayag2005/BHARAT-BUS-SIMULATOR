package com.bharatbussim.game.model

import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * Pure-Kotlin procedural fallback builder for all 13 Kerala traffic vehicle 3D meshes (`0..12`)
 * and the matching 16x16 swatch atlas (`256x256`). Used automatically whenever
 * `assets/thrissur_traffic_vehicles.bin` or `assets/thrissur_traffic_atlas.png` is missing or corrupt.
 */
internal object TrafficProceduralFallbackBuilder {

    const val MAT_MATTE = 0
    const val MAT_GLOSSY_PAINT = 1
    const val MAT_GLASS = 2
    const val MAT_EMISSIVE_WHITE = 3
    const val MAT_BRAKE_TAIL = 4
    const val MAT_EMISSIVE_AMBER = 5
    const val MAT_BEACON_BLUE = 6
    const val MAT_BEACON_RED = 7

    // Swatch coordinates in the 16x16 grid (col, row)
    private const val SW_TYRE = 0
    private const val SW_RIM = 1
    private const val SW_BUMPER = 2
    private const val SW_AUTO_HOOD = 3
    private const val SW_AUTO_YELLOW = 4
    private const val SW_SUV_WHITE = 5
    private const val SW_COUPE_BLUE = 6
    private const val SW_OMNI_MAROON = 7
    private const val SW_KSRTC_RED = 8
    private const val SW_KSRTC_YELLOW = 9
    private const val SW_KSRTC_BLUE = 10
    private const val SW_WHITE_BAND = 11
    private const val SW_PRIV_PINK = 12
    private const val SW_PRIV_BLUE = 13
    private const val SW_PRIV_GREEN = 14
    private const val SW_CREAM = 15

    private const val SW_LORRY_ORANGE = 16
    private const val SW_LORRY_WOOD = 17
    private const val SW_LORRY_GREEN = 18
    private const val SW_TARP_BLUE = 19
    private const val SW_AMB_WHITE = 20
    private const val SW_AMB_RED = 21
    private const val SW_POLICE_NAVY = 22
    private const val SW_POLICE_GOLD = 23
    private const val SW_HEADLIGHT = 24
    private const val SW_TAILLIGHT = 25
    private const val SW_AMBER = 26
    private const val SW_CHROME = 27
    private const val SW_WINDSHIELD = 28
    private const val SW_SIDE_GLASS = 29
    private const val SW_AC_WHITE = 30
    private const val SW_DEST_GLOW = 31

    private val SWATCH_COLORS = intArrayOf(
        0xFF1A1C1F.toInt(), 0xFFB8C0C8.toInt(), 0xFF262A2E.toInt(), 0xFF1B1C1E.toInt(),
        0xFFF4B818.toInt(), 0xFFEEF1F5.toInt(), 0xFF184C8C.toInt(), 0xFF7E1F28.toInt(),
        0xFFC42B22.toInt(), 0xFFF2C838.toInt(), 0xFF1952A4.toInt(), 0xFFF1F4F8.toInt(),
        0xFFC92468.toInt(), 0xFF1E89C8.toInt(), 0xFF1A7A4A.toInt(), 0xFFF3EFE2.toInt(),
        0xFFDC5A1C.toInt(), 0xFF6E4424.toInt(), 0xFF246A40.toInt(), 0xFF1E4D7C.toInt(),
        0xFFF6F8FA.toInt(), 0xFFD61F26.toInt(), 0xFF142648.toInt(), 0xFFF4BE20.toInt(),
        0xFFFFFCE8.toInt(), 0xFFB81216.toInt(), 0xFFF59418.toInt(), 0xFFD6DCE4.toInt(),
        0xFF1C2A36.toInt(), 0xFF223240.toInt(), 0xFFE6EAF0.toInt(), 0xFFFFE48C.toInt()
    )

    fun buildFallbackAtlasTileArgb(size: Int = 256): IntArray {
        val pixels = IntArray(size * size)
        val cells = 16
        val cellPx = max(1, size / cells)
        for (py in 0 until size) {
            val row = (py / cellPx).coerceIn(0, 15)
            for (px in 0 until size) {
                val col = (px / cellPx).coerceIn(0, 15)
                val idx = row * 16 + col
                pixels[py * size + px] = if (idx < SWATCH_COLORS.size) SWATCH_COLORS[idx] else 0xFF262A2E.toInt()
            }
        }
        return pixels
    }

    fun buildFallbackModels(): List<TrafficGpuModel> = List(TrafficVehicleCatalog.MODEL_COUNT) { idx ->
        buildModel(TrafficVehicleCatalog.specFor(idx))
    }

    private class MeshBuilder(val spec: TrafficVehicleCatalog.VehicleSpec) {
        private var verts = FloatArray(1024 * 9)
        private var indices = ShortArray(2048)
        private var vCount = 0
        private var iCount = 0
        private var minY = Float.POSITIVE_INFINITY
        private var maxY = Float.NEGATIVE_INFINITY

        private fun uvForSwatch(sw: Int): Pair<Float, Float> {
            val col = sw % 16
            val row = sw / 16
            return ((col + 0.5f) / 16f) to ((row + 0.5f) / 16f)
        }

        private fun addVert(px: Float, py: Float, pz: Float, nx: Float, ny: Float, nz: Float, u: Float, v: Float, matFlag: Int): Int {
            val need = (vCount + 1) * 9
            if (need > verts.size) verts = verts.copyOf(max(verts.size * 2, need + 512))
            val nl = sqrt(nx * nx + ny * ny + nz * nz)
            val inv = if (nl < 1e-5f) 1f else 1f / nl
            val b = vCount * 9
            verts[b] = px; verts[b + 1] = py; verts[b + 2] = pz
            verts[b + 3] = nx * inv; verts[b + 4] = ny * inv; verts[b + 5] = nz * inv
            verts[b + 6] = u; verts[b + 7] = v
            verts[b + 8] = matFlag.toFloat() // texLayer = 0
            if (py < minY) minY = py
            if (py > maxY) maxY = py
            return vCount++
        }

        private fun pushTri(a: Int, b: Int, c: Int) {
            if (iCount + 3 > indices.size) indices = indices.copyOf(max(indices.size * 2, iCount + 512))
            indices[iCount++] = a.toShort()
            indices[iCount++] = b.toShort()
            indices[iCount++] = c.toShort()
        }

        fun addQuad(
            x0: Float, y0: Float, z0: Float,
            x1: Float, y1: Float, z1: Float,
            x2: Float, y2: Float, z2: Float,
            x3: Float, y3: Float, z3: Float,
            nx: Float, ny: Float, nz: Float,
            swatch: Int, matFlag: Int
        ) {
            val (u, v) = uvForSwatch(swatch)
            val i0 = addVert(x0, y0, z0, nx, ny, nz, u, v, matFlag)
            val i1 = addVert(x1, y1, z1, nx, ny, nz, u, v, matFlag)
            val i2 = addVert(x2, y2, z2, nx, ny, nz, u, v, matFlag)
            val i3 = addVert(x3, y3, z3, nx, ny, nz, u, v, matFlag)
            val ax = x1 - x0; val ay = y1 - y0; val az = z1 - z0
            val bx = x2 - x0; val by = y2 - y0; val bz = z2 - z0
            val cx = ay * bz - az * by; val cy = az * bx - ax * bz; val cz = ax * by - ay * bx
            if (cx * nx + cy * ny + cz * nz >= 0f) {
                pushTri(i0, i1, i2); pushTri(i0, i2, i3)
            } else {
                pushTri(i0, i2, i1); pushTri(i0, i3, i2)
            }
        }

        fun addBox(
            x0: Float, y0: Float, z0: Float,
            x1: Float, y1: Float, z1: Float,
            sw: Int, matFlag: Int,
            swTop: Int = sw, matTop: Int = matFlag,
            swFront: Int = sw, matFront: Int = matFlag,
            swRear: Int = sw, matRear: Int = matFlag
        ) {
            val mnx = min(x0, x1); val mxx = max(x0, x1)
            val mny = min(y0, y1); val mxy = max(y0, y1)
            val mnz = min(z0, z1); val mxz = max(z0, z1)
            // +Z Front nose
            addQuad(mnx, mny, mxz, mxx, mny, mxz, mxx, mxy, mxz, mnx, mxy, mxz, 0f, 0f, 1f, swFront, matFront)
            // -Z Rear tail
            addQuad(mxx, mny, mnz, mnx, mny, mnz, mnx, mxy, mnz, mxx, mxy, mnz, 0f, 0f, -1f, swRear, matRear)
            // -X Left
            addQuad(mnx, mny, mnz, mnx, mny, mxz, mnx, mxy, mxz, mnx, mxy, mnz, -1f, 0f, 0f, sw, matFlag)
            // +X Right
            addQuad(mxx, mny, mxz, mxx, mny, mnz, mxx, mxy, mnz, mxx, mxy, mxz, 1f, 0f, 0f, sw, matFlag)
            // +Y Top
            addQuad(mnx, mxy, mxz, mxx, mxy, mxz, mxx, mxy, mnz, mnx, mxy, mnz, 0f, 1f, 0f, swTop, matTop)
            // -Y Bottom
            addQuad(mnx, mny, mnz, mxx, mny, mnz, mxx, mny, mxz, mnx, mny, mxz, 0f, -1f, 0f, SW_BUMPER, MAT_MATTE)
        }

        fun addSlopedBox(
            x0Bot: Float, x1Bot: Float, x0Top: Float, x1Top: Float,
            yBot: Float, yTop: Float,
            zRearBot: Float, zFrontBot: Float, zRearTop: Float, zFrontTop: Float,
            swBody: Int, matBody: Int,
            swFrontGlass: Int = swBody, matFrontGlass: Int = matBody,
            swRearGlass: Int = swBody, matRearGlass: Int = matBody,
            swSideGlass: Int = swBody, matSideGlass: Int = matBody,
            swRoof: Int = swBody, matRoof: Int = matBody
        ) {
            fun autoQuad(ax: Float, ay: Float, az: Float, bx: Float, by: Float, bz: Float, cx: Float, cy: Float, cz: Float, dx: Float, dy: Float, dz: Float, sw: Int, mf: Int) {
                val u1x = cx - ax; val u1y = cy - ay; val u1z = cz - az
                val u2x = bx - ax; val u2y = by - ay; val u2z = bz - az
                addQuad(ax, ay, az, bx, by, bz, cx, cy, cz, dx, dy, dz, u2y * u1z - u2z * u1y, u2z * u1x - u2x * u1z, u2x * u1y - u2y * u1x, sw, mf)
            }
            // Front (+Z), Rear (-Z), Left (-X), Right (+X), Top (+Y)
            autoQuad(x0Bot, yBot, zFrontBot, x1Bot, yBot, zFrontBot, x1Top, yTop, zFrontTop, x0Top, yTop, zFrontTop, swFrontGlass, matFrontGlass)
            autoQuad(x1Bot, yBot, zRearBot, x0Bot, yBot, zRearBot, x0Top, yTop, zRearTop, x1Top, yTop, zRearTop, swRearGlass, matRearGlass)
            autoQuad(x0Bot, yBot, zRearBot, x0Bot, yBot, zFrontBot, x0Top, yTop, zFrontTop, x0Top, yTop, zRearTop, swSideGlass, matSideGlass)
            autoQuad(x1Bot, yBot, zFrontBot, x1Bot, yBot, zRearBot, x1Top, yTop, zRearTop, x1Top, yTop, zFrontTop, swSideGlass, matSideGlass)
            addQuad(x0Top, yTop, zFrontTop, x1Top, yTop, zFrontTop, x1Top, yTop, zRearTop, x0Top, yTop, zRearTop, 0f, 1f, 0f, swRoof, matRoof)
        }

        fun addWheel(cx: Float, cy: Float, cz: Float, radius: Float, halfWidth: Float) {
            val segs = 10
            val (uTyre, vTyre) = uvForSwatch(SW_TYRE)
            val (uRim, vRim) = uvForSwatch(SW_RIM)
            val rimR = radius * 0.56f
            val xL = cx - halfWidth
            val xR = cx + halfWidth
            for (s in 0 until segs) {
                val a0 = (s.toFloat() / segs) * 2f * PI.toFloat()
                val a1 = ((s + 1).toFloat() / segs) * 2f * PI.toFloat()
                val y0 = cy + cos(a0) * radius; val z0 = cz + sin(a0) * radius
                val y1 = cy + cos(a1) * radius; val z1 = cz + sin(a1) * radius
                val ny = cos((a0 + a1) * 0.5f); val nz = sin((a0 + a1) * 0.5f)
                addQuad(xL, y0, z0, xR, y0, z0, xR, y1, z1, xL, y1, z1, 0f, ny, nz, SW_TYRE, MAT_MATTE)
                // Sidewalls + metallic rim cap
                val cL = addVert(xL, cy, cz, -1f, 0f, 0f, uRim, vRim, MAT_GLOSSY_PAINT)
                val pL0 = addVert(xL, y0, z0, -1f, 0f, 0f, uTyre, vTyre, MAT_MATTE)
                val pL1 = addVert(xL, y1, z1, -1f, 0f, 0f, uTyre, vTyre, MAT_MATTE)
                pushTri(cL, pL1, pL0)
                val cR = addVert(xR, cy, cz, 1f, 0f, 0f, uRim, vRim, MAT_GLOSSY_PAINT)
                val pR0 = addVert(xR, y0, z0, 1f, 0f, 0f, uTyre, vTyre, MAT_MATTE)
                val pR1 = addVert(xR, y1, z1, 1f, 0f, 0f, uTyre, vTyre, MAT_MATTE)
                pushTri(cR, pR0, pR1)
                // Inner hub ring
                val ry0 = cy + cos(a0) * rimR; val rz0 = cz + sin(a0) * rimR
                val ry1 = cy + cos(a1) * rimR; val rz1 = cz + sin(a1) * rimR
                val rL = addVert(xL - 0.01f, cy, cz, -1f, 0f, 0f, uRim, vRim, MAT_GLOSSY_PAINT)
                val rl0 = addVert(xL - 0.01f, ry0, rz0, -1f, 0f, 0f, uRim, vRim, MAT_GLOSSY_PAINT)
                val rl1 = addVert(xL - 0.01f, ry1, rz1, -1f, 0f, 0f, uRim, vRim, MAT_GLOSSY_PAINT)
                pushTri(rL, rl1, rl0)
                val rR = addVert(xR + 0.01f, cy, cz, 1f, 0f, 0f, uRim, vRim, MAT_GLOSSY_PAINT)
                val rr0 = addVert(xR + 0.01f, ry0, rz0, 1f, 0f, 0f, uRim, vRim, MAT_GLOSSY_PAINT)
                val rr1 = addVert(xR + 0.01f, ry1, rz1, 1f, 0f, 0f, uRim, vRim, MAT_GLOSSY_PAINT)
                pushTri(rR, rr0, rr1)
            }
        }

        fun toGpuModel(): TrafficGpuModel {
            val groundedShift = if (minY.isFinite()) -minY else 0f
            if (groundedShift != 0f) {
                for (i in 0 until vCount) {
                    verts[i * 9 + 1] += groundedShift
                }
            }
            val heightY = if (minY.isFinite() && maxY.isFinite()) max(0.5f, maxY - minY) else 1.8f
            return TrafficGpuModel(
                modelIndex = spec.modelIndex,
                name = spec.displayName,
                halfX = spec.defaultHalfX,
                halfZ = spec.defaultHalfZ,
                heightY = heightY,
                gpuVertexFloats = verts.copyOf(vCount * 9),
                gpuIndicesShorts = indices.copyOf(iCount)
            )
        }
    }

    private fun buildModel(spec: TrafficVehicleCatalog.VehicleSpec): TrafficGpuModel {
        val b = MeshBuilder(spec)
        when (spec.modelIndex) {
            TrafficVehicleCatalog.MODEL_AUTO -> buildAutoRickshaw(b, spec)
            TrafficVehicleCatalog.MODEL_CAR1 -> buildSuv(b, spec, SW_SUV_WHITE, isPolice = false)
            TrafficVehicleCatalog.MODEL_CAR2 -> buildGranCoupe(b, spec)
            TrafficVehicleCatalog.MODEL_OMINI -> buildVan(b, spec, SW_OMNI_MAROON, SW_WHITE_BAND, isAmbulance = false)
            TrafficVehicleCatalog.MODEL_KSRTC_RED -> buildBus(b, spec, SW_KSRTC_RED, SW_KSRTC_YELLOW, SW_KSRTC_RED)
            TrafficVehicleCatalog.MODEL_KSRTC_BLUE -> buildBus(b, spec, SW_KSRTC_BLUE, SW_WHITE_BAND, SW_KSRTC_BLUE)
            TrafficVehicleCatalog.MODEL_PRIVATE_BUS_1 -> buildBus(b, spec, SW_PRIV_PINK, SW_CREAM, SW_CREAM)
            TrafficVehicleCatalog.MODEL_PRIVATE_BUS_2 -> buildBus(b, spec, SW_PRIV_BLUE, SW_CREAM, SW_CREAM)
            TrafficVehicleCatalog.MODEL_PRIVATE_BUS_3 -> buildBus(b, spec, SW_PRIV_GREEN, SW_CREAM, SW_CREAM)
            TrafficVehicleCatalog.MODEL_TRUCK1 -> buildIndianLorry(b, spec, hasBonnet = false)
            TrafficVehicleCatalog.MODEL_TRUCK2 -> buildIndianLorry(b, spec, hasBonnet = true)
            TrafficVehicleCatalog.MODEL_AMBULANCE -> buildVan(b, spec, SW_AMB_WHITE, SW_AMB_RED, isAmbulance = true)
            TrafficVehicleCatalog.MODEL_POLICE -> buildSuv(b, spec, SW_POLICE_NAVY, isPolice = true)
        }
        return b.toGpuModel()
    }

    private fun buildAutoRickshaw(b: MeshBuilder, s: TrafficVehicleCatalog.VehicleSpec) {
        val hx = s.defaultHalfX; val hz = s.defaultHalfZ
        // Front center wheel + rear wide wheels
        b.addWheel(0f, 0.21f, hz - 0.34f, 0.21f, 0.08f)
        b.addWheel(-hx + 0.11f, 0.21f, -hz + 0.36f, 0.21f, 0.09f)
        b.addWheel(hx - 0.11f, 0.21f, -hz + 0.36f, 0.21f, 0.09f)
        // Lower yellow floor & rear passenger compartment
        b.addBox(-hx + 0.06f, 0.22f, -hz + 0.06f, hx - 0.06f, 0.42f, hz - 0.12f, SW_BUMPER, MAT_MATTE)
        b.addBox(-hx + 0.04f, 0.42f, -hz + 0.04f, hx - 0.04f, 0.88f, -0.05f, SW_AUTO_YELLOW, MAT_GLOSSY_PAINT)
        // Iconic sloped narrow front yellow shield + mudguard
        b.addSlopedBox(-0.34f, 0.34f, -0.26f, 0.26f, 0.36f, 0.96f, 0.56f, hz - 0.04f, 0.60f, hz - 0.26f, SW_AUTO_YELLOW, MAT_GLOSSY_PAINT)
        b.addBox(-0.18f, 0.36f, hz - 0.50f, 0.18f, 0.45f, hz - 0.02f, SW_AUTO_YELLOW, MAT_GLOSSY_PAINT)
        // Windshield apron & glass
        b.addSlopedBox(-0.46f, 0.46f, -0.52f, 0.52f, 0.94f, 1.50f, 0.62f, hz - 0.28f, 0.52f, hz - 0.44f, SW_WINDSHIELD, MAT_GLASS)
        // Center headlamp + twin front amber indicators
        b.addBox(-0.11f, 0.54f, hz - 0.12f, 0.11f, 0.72f, hz + 0.01f, SW_HEADLIGHT, MAT_EMISSIVE_WHITE)
        b.addBox(-0.30f, 0.66f, hz - 0.22f, -0.22f, 0.75f, hz - 0.14f, SW_AMBER, MAT_EMISSIVE_AMBER)
        b.addBox(0.22f, 0.66f, hz - 0.22f, 0.30f, 0.75f, hz - 0.14f, SW_AMBER, MAT_EMISSIVE_AMBER)
        // Rear black rexine canopy arch & rear window
        b.addBox(-hx + 0.05f, 0.88f, -hz + 0.05f, hx - 0.05f, 1.56f, -hz + 0.22f, SW_AUTO_HOOD, MAT_MATTE)
        b.addBox(-0.28f, 1.05f, -hz + 0.02f, 0.28f, 1.32f, -hz + 0.07f, SW_WINDSHIELD, MAT_GLASS)
        b.addBox(-hx + 0.05f, 1.48f, -hz + 0.08f, hx - 0.05f, 1.66f, hz - 0.45f, SW_AUTO_HOOD, MAT_MATTE)
        // Tail lamps
        b.addBox(-hx + 0.12f, 0.44f, -hz - 0.01f, -hx + 0.30f, 0.56f, -hz + 0.05f, SW_TAILLIGHT, MAT_BRAKE_TAIL)
        b.addBox(hx - 0.30f, 0.44f, -hz - 0.01f, hx - 0.12f, 0.56f, -hz + 0.05f, SW_TAILLIGHT, MAT_BRAKE_TAIL)
    }

    private fun buildSuv(b: MeshBuilder, s: TrafficVehicleCatalog.VehicleSpec, bodySw: Int, isPolice: Boolean) {
        val hx = s.defaultHalfX; val hz = s.defaultHalfZ
        val wFz = hz * 0.60f; val wRz = -hz * 0.58f
        b.addWheel(-hx + 0.12f, 0.38f, wFz, 0.38f, 0.12f)
        b.addWheel(hx - 0.12f, 0.38f, wFz, 0.38f, 0.12f)
        b.addWheel(-hx + 0.12f, 0.38f, wRz, 0.38f, 0.12f)
        b.addWheel(hx - 0.12f, 0.38f, wRz, 0.38f, 0.12f)

        // Bumpers + lower body + sculpted bonnet
        b.addBox(-hx, 0.24f, -hz, hx, 0.42f, hz, SW_BUMPER, MAT_MATTE)
        b.addBox(-hx + 0.02f, 0.42f, -hz + 0.02f, hx - 0.02f, 1.02f, hz - 0.04f, bodySw, MAT_GLOSSY_PAINT)
        if (isPolice) {
            b.addBox(-hx, 0.72f, -hz + 0.04f, hx, 0.86f, hz * 0.48f, SW_POLICE_GOLD, MAT_GLOSSY_PAINT)
        }
        // Upper greenhouse (sloped A & D pillars)
        b.addSlopedBox(
            -hx + 0.06f, hx - 0.06f, -hx + 0.18f, hx - 0.18f,
            1.02f, 1.72f,
            -hz + 0.08f, hz * 0.34f, -hz + 0.36f, hz * 0.04f,
            bodySw, MAT_GLOSSY_PAINT,
            swFrontGlass = SW_WINDSHIELD, matFrontGlass = MAT_GLASS,
            swRearGlass = SW_SIDE_GLASS, matRearGlass = MAT_GLASS,
            swSideGlass = SW_SIDE_GLASS, matSideGlass = MAT_GLASS
        )
        // Grille, headlights & rear brake lights
        b.addBox(-0.46f, 0.58f, hz - 0.02f, 0.46f, 0.88f, hz + 0.02f, SW_CHROME, MAT_GLOSSY_PAINT)
        b.addBox(-hx + 0.08f, 0.68f, hz - 0.02f, -hx + 0.36f, 0.86f, hz + 0.03f, SW_HEADLIGHT, MAT_EMISSIVE_WHITE)
        b.addBox(hx - 0.36f, 0.68f, hz - 0.02f, hx - 0.08f, 0.86f, hz + 0.03f, SW_HEADLIGHT, MAT_EMISSIVE_WHITE)
        b.addBox(-hx + 0.08f, 0.66f, -hz - 0.02f, -hx + 0.38f, 0.88f, -hz + 0.04f, SW_TAILLIGHT, MAT_BRAKE_TAIL)
        b.addBox(hx - 0.38f, 0.66f, -hz - 0.02f, hx - 0.08f, 0.88f, -hz + 0.04f, SW_TAILLIGHT, MAT_BRAKE_TAIL)

        if (isPolice) {
            b.addBox(-0.56f, 1.72f, -0.05f, -0.14f, 1.88f, 0.25f, SW_BUMPER, MAT_BEACON_BLUE)
            b.addBox(-0.14f, 1.72f, -0.05f, 0.14f, 1.86f, 0.25f, SW_CHROME, MAT_GLOSSY_PAINT)
            b.addBox(0.14f, 1.72f, -0.05f, 0.56f, 1.88f, 0.25f, SW_BUMPER, MAT_BEACON_RED)
        } else {
            b.addBox(-hx + 0.22f, 1.72f, -hz + 0.45f, -hx + 0.28f, 1.79f, hz * 0.02f, SW_BUMPER, MAT_MATTE)
            b.addBox(hx - 0.28f, 1.72f, -hz + 0.45f, hx - 0.22f, 1.79f, hz * 0.02f, SW_BUMPER, MAT_MATTE)
        }
    }

    private fun buildGranCoupe(b: MeshBuilder, s: TrafficVehicleCatalog.VehicleSpec) {
        val hx = s.defaultHalfX; val hz = s.defaultHalfZ
        b.addWheel(-hx + 0.11f, 0.34f, hz * 0.60f, 0.34f, 0.11f)
        b.addWheel(hx - 0.11f, 0.34f, hz * 0.60f, 0.34f, 0.11f)
        b.addWheel(-hx + 0.11f, 0.34f, -hz * 0.58f, 0.34f, 0.11f)
        b.addWheel(hx - 0.11f, 0.34f, -hz * 0.58f, 0.34f, 0.11f)

        b.addBox(-hx, 0.18f, -hz, hx, 0.34f, hz, SW_BUMPER, MAT_MATTE)
        b.addBox(-hx + 0.02f, 0.34f, -hz + 0.02f, hx - 0.02f, 0.86f, hz - 0.04f, SW_COUPE_BLUE, MAT_GLOSSY_PAINT)
        b.addSlopedBox(
            -hx + 0.06f, hx - 0.06f, -hx + 0.20f, hx - 0.20f,
            0.86f, 1.40f,
            -hz * 0.72f, hz * 0.26f, -hz * 0.34f, -0.08f,
            SW_COUPE_BLUE, MAT_GLOSSY_PAINT,
            swFrontGlass = SW_WINDSHIELD, matFrontGlass = MAT_GLASS,
            swRearGlass = SW_SIDE_GLASS, matRearGlass = MAT_GLASS,
            swSideGlass = SW_SIDE_GLASS, matSideGlass = MAT_GLASS
        )
        b.addBox(-0.44f, 0.48f, hz - 0.02f, 0.44f, 0.72f, hz + 0.02f, SW_BUMPER, MAT_MATTE)
        b.addBox(-hx + 0.08f, 0.56f, hz - 0.02f, -hx + 0.40f, 0.72f, hz + 0.02f, SW_HEADLIGHT, MAT_EMISSIVE_WHITE)
        b.addBox(hx - 0.40f, 0.56f, hz - 0.02f, hx - 0.08f, 0.72f, hz + 0.02f, SW_HEADLIGHT, MAT_EMISSIVE_WHITE)
        b.addBox(-hx + 0.10f, 0.58f, -hz - 0.02f, hx - 0.10f, 0.72f, -hz + 0.04f, SW_TAILLIGHT, MAT_BRAKE_TAIL)
    }

    private fun buildVan(b: MeshBuilder, s: TrafficVehicleCatalog.VehicleSpec, bodySw: Int, stripeSw: Int, isAmbulance: Boolean) {
        val hx = s.defaultHalfX; val hz = s.defaultHalfZ
        val wheelR = if (isAmbulance) 0.36f else 0.28f
        b.addWheel(-hx + 0.10f, wheelR, hz * 0.58f, wheelR, 0.10f)
        b.addWheel(hx - 0.10f, wheelR, hz * 0.58f, wheelR, 0.10f)
        b.addWheel(-hx + 0.10f, wheelR, -hz * 0.58f, wheelR, 0.10f)
        b.addWheel(hx - 0.10f, wheelR, -hz * 0.58f, wheelR, 0.10f)

        val hRoof = if (isAmbulance) 2.28f else 1.76f
        val beltY = if (isAmbulance) 1.05f else 0.90f
        b.addBox(-hx, 0.22f, -hz, hx, 0.38f, hz, SW_BUMPER, MAT_MATTE)
        b.addBox(-hx + 0.02f, 0.38f, -hz + 0.02f, hx - 0.02f, beltY, hz - 0.02f, bodySw, MAT_GLOSSY_PAINT)
        b.addBox(-hx, beltY * 0.80f, -hz + 0.04f, hx, beltY * 0.96f, hz - 0.04f, stripeSw, MAT_GLOSSY_PAINT)
        // Flat cab-over glass greenhouse + roof
        b.addSlopedBox(
            -hx + 0.03f, hx - 0.03f, -hx + 0.10f, hx - 0.10f,
            beltY, hRoof - 0.12f,
            -hz + 0.03f, hz - 0.04f, -hz + 0.12f, hz - 0.28f,
            bodySw, MAT_GLOSSY_PAINT,
            swFrontGlass = SW_WINDSHIELD, matFrontGlass = MAT_GLASS,
            swRearGlass = SW_SIDE_GLASS, matRearGlass = MAT_GLASS,
            swSideGlass = SW_SIDE_GLASS, matSideGlass = MAT_GLASS
        )
        b.addBox(-hx + 0.10f, hRoof - 0.12f, -hz + 0.12f, hx - 0.10f, hRoof, hz - 0.28f, bodySw, MAT_GLOSSY_PAINT)
        b.addBox(-hx + 0.08f, 0.52f, hz - 0.01f, -hx + 0.32f, 0.70f, hz + 0.02f, SW_HEADLIGHT, MAT_EMISSIVE_WHITE)
        b.addBox(hx - 0.32f, 0.52f, hz - 0.01f, hx - 0.08f, 0.70f, hz + 0.02f, SW_HEADLIGHT, MAT_EMISSIVE_WHITE)
        b.addBox(-hx + 0.08f, 0.50f, -hz - 0.02f, -hx + 0.28f, 0.78f, -hz + 0.03f, SW_TAILLIGHT, MAT_BRAKE_TAIL)
        b.addBox(hx - 0.28f, 0.50f, -hz - 0.02f, hx - 0.08f, 0.78f, -hz + 0.03f, SW_TAILLIGHT, MAT_BRAKE_TAIL)

        if (isAmbulance) {
            b.addBox(-0.62f, hRoof, hz * 0.35f, -0.15f, hRoof + 0.18f, hz * 0.55f, SW_BUMPER, MAT_BEACON_BLUE)
            b.addBox(-0.15f, hRoof, hz * 0.35f, 0.15f, hRoof + 0.16f, hz * 0.55f, SW_AC_WHITE, MAT_GLOSSY_PAINT)
            b.addBox(0.15f, hRoof, hz * 0.35f, 0.62f, hRoof + 0.18f, hz * 0.55f, SW_BUMPER, MAT_BEACON_RED)
            // Rear red beacons
            b.addBox(-0.55f, hRoof, -hz + 0.25f, -0.35f, hRoof + 0.15f, -hz + 0.45f, SW_BUMPER, MAT_BEACON_RED)
            b.addBox(0.35f, hRoof, -hz + 0.25f, 0.55f, hRoof + 0.15f, -hz + 0.45f, SW_BUMPER, MAT_BEACON_BLUE)
        }
    }

    private fun buildBus(b: MeshBuilder, s: TrafficVehicleCatalog.VehicleSpec, lowerSw: Int, beltSw: Int, roofSw: Int) {
        val hx = s.defaultHalfX; val hz = s.defaultHalfZ
        b.addWheel(-hx + 0.14f, 0.50f, hz * 0.56f, 0.50f, 0.16f)
        b.addWheel(hx - 0.14f, 0.50f, hz * 0.56f, 0.50f, 0.16f)
        b.addWheel(-hx + 0.14f, 0.50f, -hz * 0.52f, 0.50f, 0.18f)
        b.addWheel(hx - 0.14f, 0.50f, -hz * 0.52f, 0.50f, 0.18f)

        // Heavy skirt, lower coachwork, mid livery belt, window zone, upper roof
        b.addBox(-hx, 0.32f, -hz, hx, 0.56f, hz, SW_BUMPER, MAT_MATTE)
        b.addBox(-hx + 0.02f, 0.56f, -hz + 0.02f, hx - 0.02f, 1.18f, hz - 0.02f, lowerSw, MAT_GLOSSY_PAINT)
        b.addBox(-hx + 0.01f, 1.18f, -hz + 0.01f, hx - 0.01f, 1.54f, hz - 0.01f, beltSw, MAT_GLOSSY_PAINT)
        b.addSlopedBox(
            -hx + 0.02f, hx - 0.02f, -hx + 0.08f, hx - 0.08f,
            1.54f, 2.74f,
            -hz + 0.02f, hz - 0.02f, -hz + 0.10f, hz - 0.18f,
            roofSw, MAT_GLOSSY_PAINT,
            swFrontGlass = SW_WINDSHIELD, matFrontGlass = MAT_GLASS,
            swRearGlass = SW_SIDE_GLASS, matRearGlass = MAT_GLASS,
            swSideGlass = SW_SIDE_GLASS, matSideGlass = MAT_GLASS
        )
        // Curved roof + luggage/AC pods
        b.addBox(-hx + 0.08f, 2.74f, -hz + 0.10f, hx - 0.08f, 3.16f, hz - 0.18f, roofSw, MAT_GLOSSY_PAINT)
        b.addBox(-0.85f, 3.16f, -1.6f, 0.85f, 3.36f, 1.8f, SW_AC_WHITE, MAT_MATTE)
        // Destination board + front grille + headlights + amber roof clearance markers
        b.addBox(-0.78f, 2.80f, hz - 0.18f, 0.78f, 3.04f, hz - 0.08f, SW_DEST_GLOW, MAT_EMISSIVE_WHITE)
        b.addBox(-0.56f, 0.66f, hz - 0.02f, 0.56f, 1.06f, hz + 0.02f, SW_CHROME, MAT_GLOSSY_PAINT)
        b.addBox(-hx + 0.14f, 0.68f, hz - 0.02f, -hx + 0.52f, 0.90f, hz + 0.03f, SW_HEADLIGHT, MAT_EMISSIVE_WHITE)
        b.addBox(hx - 0.52f, 0.68f, hz - 0.02f, hx - 0.14f, 0.90f, hz + 0.03f, SW_HEADLIGHT, MAT_EMISSIVE_WHITE)
        b.addBox(-hx + 0.16f, 3.06f, hz - 0.20f, -hx + 0.30f, 3.16f, hz - 0.12f, SW_AMBER, MAT_EMISSIVE_AMBER)
        b.addBox(hx - 0.30f, 3.06f, hz - 0.20f, hx - 0.16f, 3.16f, hz - 0.12f, SW_AMBER, MAT_EMISSIVE_AMBER)
        // Rear engine grille + dual taillights
        b.addBox(-0.68f, 0.62f, -hz - 0.01f, 0.68f, 1.12f, -hz + 0.04f, SW_BUMPER, MAT_MATTE)
        b.addBox(-hx + 0.12f, 0.68f, -hz - 0.02f, -hx + 0.44f, 1.02f, -hz + 0.04f, SW_TAILLIGHT, MAT_BRAKE_TAIL)
        b.addBox(hx - 0.44f, 0.68f, -hz - 0.02f, hx - 0.12f, 1.02f, -hz + 0.04f, SW_TAILLIGHT, MAT_BRAKE_TAIL)
    }

    private fun buildIndianLorry(b: MeshBuilder, s: TrafficVehicleCatalog.VehicleSpec, hasBonnet: Boolean) {
        val hx = s.defaultHalfX; val hz = s.defaultHalfZ
        val cabSw = if (hasBonnet) SW_LORRY_GREEN else SW_LORRY_ORANGE
        b.addWheel(-hx + 0.14f, 0.48f, hz * 0.55f, 0.48f, 0.16f)
        b.addWheel(hx - 0.14f, 0.48f, hz * 0.55f, 0.48f, 0.16f)
        b.addWheel(-hx + 0.16f, 0.48f, -hz * 0.44f, 0.48f, 0.20f)
        b.addWheel(hx - 0.16f, 0.48f, -hz * 0.44f, 0.48f, 0.20f)
        b.addWheel(-hx + 0.16f, 0.48f, -hz * 0.72f, 0.48f, 0.20f)
        b.addWheel(hx - 0.16f, 0.48f, -hz * 0.72f, 0.48f, 0.20f)

        // Heavy steel chassis + bumper
        b.addBox(-hx + 0.22f, 0.46f, -hz, hx - 0.22f, 0.88f, hz, SW_BUMPER, MAT_MATTE)
        b.addBox(-hx, 0.36f, hz - 0.18f, hx, 0.62f, hz, SW_CHROME, MAT_GLOSSY_PAINT)

        // Cargo bed (wooden planks + tarpaulin load cover)
        val bedFrontZ = if (hasBonnet) hz - 2.45f else hz - 1.95f
        b.addBox(-hx, 0.88f, -hz, hx, 2.38f, bedFrontZ, SW_LORRY_WOOD, MAT_MATTE)
        b.addBox(-hx + 0.12f, 2.38f, -hz + 0.10f, hx - 0.12f, 3.16f, bedFrontZ - 0.10f, SW_TARP_BLUE, MAT_MATTE)

        // Cab
        val cabRearZ = bedFrontZ + 0.10f
        if (hasBonnet) {
            // Long nose bonnet + recessed cab
            b.addBox(-0.76f, 0.62f, hz - 1.15f, 0.76f, 1.62f, hz - 0.04f, cabSw, MAT_GLOSSY_PAINT)
            b.addBox(-hx + 0.12f, 0.62f, cabRearZ, hx - 0.12f, 1.54f, hz - 1.10f, cabSw, MAT_GLOSSY_PAINT)
            b.addSlopedBox(
                -hx + 0.14f, hx - 0.14f, -hx + 0.20f, hx - 0.20f,
                1.54f, 2.66f,
                cabRearZ + 0.04f, hz - 1.12f, cabRearZ + 0.10f, hz - 1.24f,
                cabSw, MAT_GLOSSY_PAINT, swFrontGlass = SW_WINDSHIELD, matFrontGlass = MAT_GLASS, swSideGlass = SW_SIDE_GLASS, matSideGlass = MAT_GLASS
            )
            b.addBox(-0.66f, 0.84f, hz - 0.06f, 0.66f, 1.44f, hz + 0.01f, SW_CHROME, MAT_GLOSSY_PAINT)
        } else {
            b.addBox(-hx + 0.06f, 0.62f, cabRearZ, hx - 0.06f, 1.60f, hz - 0.04f, cabSw, MAT_GLOSSY_PAINT)
            b.addSlopedBox(
                -hx + 0.08f, hx - 0.08f, -hx + 0.14f, hx - 0.14f,
                1.60f, 2.74f,
                cabRearZ + 0.04f, hz - 0.06f, cabRearZ + 0.10f, hz - 0.22f,
                cabSw, MAT_GLOSSY_PAINT, swFrontGlass = SW_WINDSHIELD, matFrontGlass = MAT_GLASS, swSideGlass = SW_SIDE_GLASS, matSideGlass = MAT_GLASS
            )
            // Classic Kerala ornate lorry roof crown over cab
            b.addBox(-hx + 0.16f, 2.74f, cabRearZ + 0.12f, hx - 0.16f, 3.06f, hz - 0.22f, SW_KSRTC_YELLOW, MAT_GLOSSY_PAINT)
            b.addBox(-0.68f, 0.84f, hz - 0.06f, 0.68f, 1.38f, hz + 0.01f, SW_CHROME, MAT_GLOSSY_PAINT)
        }
        // Headlights, roof amber markers & rear taillights
        b.addBox(-hx + 0.14f, 0.68f, hz - 0.06f, -hx + 0.44f, 0.88f, hz + 0.02f, SW_HEADLIGHT, MAT_EMISSIVE_WHITE)
        b.addBox(hx - 0.44f, 0.68f, hz - 0.06f, hx - 0.14f, 0.88f, hz + 0.02f, SW_HEADLIGHT, MAT_EMISSIVE_WHITE)
        val markerZ = if (hasBonnet) hz - 1.24f else hz - 0.22f
        val markerY = if (hasBonnet) 2.68f else 3.06f
        b.addBox(-0.42f, markerY, markerZ, -0.26f, markerY + 0.12f, markerZ + 0.10f, SW_AMBER, MAT_EMISSIVE_AMBER)
        b.addBox(0.26f, markerY, markerZ, 0.42f, markerY + 0.12f, markerZ + 0.10f, SW_AMBER, MAT_EMISSIVE_AMBER)
        b.addBox(-hx + 0.18f, 0.56f, -hz - 0.02f, -hx + 0.50f, 0.78f, -hz + 0.04f, SW_TAILLIGHT, MAT_BRAKE_TAIL)
        b.addBox(hx - 0.50f, 0.56f, -hz - 0.02f, hx - 0.18f, 0.78f, -hz + 0.04f, SW_TAILLIGHT, MAT_BRAKE_TAIL)
    }
}
