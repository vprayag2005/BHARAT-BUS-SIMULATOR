package com.bharatbussim.game.scenery

import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * Shared vertex/mesh/material primitives for the Thrissur Kerala Scenery System.
 *
 * Vertex layout (10 floats = 40 bytes per vertex):
 *  [0..2] px, py, pz      Model-local position in meters (ground datum at y = 0)
 *  [3..5] nx, ny, nz      Unit surface normal
 *  [6..7] u, v            Texture coordinates
 *  [8]    packedMat       `texLayer * 16 + matFlags`
 *                         bit 0 (1): alpha-cutout foliage/fence/grille (discard < 0.42)
 *                         bit 1 (2): metallic/specular sheen (metal shutters, glass, vehicle body, wet fruit)
 *                         bit 2 (4): emissive/backlit (LED shop boards, tube lights, temple lamps)
 *                         bit 3 (8): bark/rough concrete micro-relief normal perturbation
 *  [9]    packedAoWind    `ao + windWeight * 2.0f` where:
 *                         - fractional part / [0.25..1.0] = baked vertex ambient occlusion
 *                         - we encode cleanly as: `floor(windWeight * 63) * 2.0f + clamp(ao, 0.2f, 1.0f)`
 *                         Wait: simpler and exact in float32:
 *                         `windWeight` in [0..1] stored in integer part `round(windWeight * 100) * 2.0f`,
 *                         `ao` in [0.20..1.00] added directly!
 *                         In GLSL: `float ao = mod(aAoWind, 2.0); float wind = floor(aAoWind * 0.5) * 0.01;`
 */
internal object SceneryMatFlags {
    const val OPAQUE_MATTE = 0
    const val ALPHA_CUTOUT = 1
    const val GLOSSY_METAL = 2
    const val EMISSIVE_SIGN = 4
    const val ROUGH_RELIEF = 8

    fun packMat(texLayer: Int, flags: Int): Float = ((texLayer shl 4) or (flags and 15)).toFloat()

    fun packAoWind(ao: Float, windWeight: Float = 0f): Float {
        val clampedAo = ao.coerceIn(0.22f, 1.0f)
        val wInt = (windWeight.coerceIn(0f, 1f) * 100f + 0.5f).toInt()
        return (wInt * 2).toFloat() + clampedAo
    }

    /**
     * Packs an RGB architectural wall palette tint (`[0.72f..1.16f]`) into the integer wind slot
     * of a static merged building vertex while preserving its vertex AO `[0.22f..1.0f]`.
     */
    fun packAoWindWithStaticTint(ao: Float, tintR: Float, tintG: Float, tintB: Float): Float {
        val clampedAo = ao.coerceIn(0.22f, 1.0f)
        val qR = (((tintR - 0.72f) / 0.44f) * 15f + 0.5f).toInt().coerceIn(0, 15)
        val qG = (((tintG - 0.72f) / 0.44f) * 15f + 0.5f).toInt().coerceIn(0, 15)
        val qB = (((tintB - 0.72f) / 0.44f) * 15f + 0.5f).toInt().coerceIn(0, 15)
        val code = ((qR shl 8) or (qG shl 4) or qB) + 1
        return (code * 2).toFloat() + clampedAo
    }
}

internal enum class SceneryAtlasGroup {
    TREES_AND_FLORA,
    BUILDINGS_AND_PROPS,
    SIGNS_AND_POSTERS
}

internal data class SceneryMeshLod(
    val vertices: FloatArray,
    val indices: ShortArray,
    val vertexCount: Int,
    val indexCount: Int,
    /** Number of leading indices in [indices] belonging to 100% opaque geometry (trunks/branches/rocks). */
    val opaqueIndexCount: Int = indexCount
)

internal data class SceneryModelAsset(
    val id: String,
    val atlasGroup: SceneryAtlasGroup,
    val halfX: Float,
    val halfZ: Float,
    val heightY: Float,
    val lod0: SceneryMeshLod,
    val lod1: SceneryMeshLod? = null,
    val lod2: SceneryMeshLod? = null,
    val billboard: SceneryMeshLod? = null,
    /** 100% opaque low-poly trunk + major canopy cap proxy for zero-discard shadow map rendering. */
    val shadowProxy: SceneryMeshLod? = null,
    val lod0MaxDist: Float = 32f,
    val lod1MaxDist: Float = 76f,
    val lod2MaxDist: Float = 142f,
    val maxDrawDist: Float = 380f
)

/**
 * Per-instance transform, PBR color tint & natural trunk lean (10 floats = 40 bytes on GPU):
 *  cx, baseY, cz, yawRad, scale, tintR, tintG, tintB, leanX, leanZ
 */
internal data class SceneryInstance(
    val modelId: String,
    val cx: Float,
    val baseY: Float,
    val cz: Float,
    val yawRad: Float,
    val scale: Float,
    val tintR: Float = 1f,
    val tintG: Float = 1f,
    val tintB: Float = 1f,
    val halfX: Float = 1f,
    val halfZ: Float = 1f,
    val leanX: Float = 0f,
    val leanZ: Float = 0f,
    // Applied to rectangular panels when their vertices are merged into a static chunk.
    val staticWidthScale: Float = 1f
)

/**
 * Deterministic Xorshift/LCG PRNG so every tree, building, prop, and sign is reproducible.
 */
internal class DeterministicRng(seedInit: Long) {
    private var state: Long = seedInit xor 0x5DEECE66DL

    fun nextInt(): Int {
        state = state * 6364136223846793005L + 1442695040888963407L
        return (state ushr 32).toInt()
    }

    fun nextFloat(): Float {
        return ((nextInt() ushr 8) and 0xFFFFFF).toFloat() / 16777216.0f
    }

    fun range(minVal: Float, maxVal: Float): Float = minVal + nextFloat() * (maxVal - minVal)

    fun nextInt(bound: Int): Int {
        if (bound <= 1) return 0
        return ((nextInt().toLong() and 0x7FFFFFFFL) % bound.toLong()).toInt()
    }

    fun chance(p: Float): Boolean = nextFloat() < p
}

/**
 * Reusable high-speed indexed mesh builder generating 10-float PBR vertices and 16-bit indices.
 */
internal class SceneryMeshBuilder(
    initialVerts: Int = 256,
    initialTris: Int = 256
) {
    private var verts = FloatArray(initialVerts * 10)
    private var vertCount = 0
    private var opaqueIndices = ShortArray(initialTris * 3)
    private var opaqueIndexCount = 0
    private var cutoutIndices = ShortArray(initialTris * 3)
    private var cutoutIndexCount = 0

    var minX = Float.POSITIVE_INFINITY
    var maxX = Float.NEGATIVE_INFINITY
    var minY = Float.POSITIVE_INFINITY
    var maxY = Float.NEGATIVE_INFINITY
    var minZ = Float.POSITIVE_INFINITY
    var maxZ = Float.NEGATIVE_INFINITY

    fun addVertex(
        px: Float, py: Float, pz: Float,
        nx: Float, ny: Float, nz: Float,
        u: Float, v: Float,
        packedMat: Float,
        ao: Float = 1.0f,
        windWeight: Float = 0.0f
    ): Int {
        if (vertCount >= 65000) return vertCount - 1
        val needed = (vertCount + 1) * 10
        if (needed > verts.size) {
            verts = verts.copyOf(max(verts.size * 2, needed + 1024))
        }
        val nLen = sqrt(nx * nx + ny * ny + nz * nz).coerceAtLeast(1e-5f)
        val b = vertCount * 10
        verts[b] = px
        verts[b + 1] = py
        verts[b + 2] = pz
        verts[b + 3] = nx / nLen
        verts[b + 4] = ny / nLen
        verts[b + 5] = nz / nLen
        verts[b + 6] = u
        verts[b + 7] = v
        verts[b + 8] = packedMat
        verts[b + 9] = SceneryMatFlags.packAoWind(ao, windWeight)

        if (px < minX) minX = px; if (px > maxX) maxX = px
        if (py < minY) minY = py; if (py > maxY) maxY = py
        if (pz < minZ) minZ = pz; if (pz > maxZ) maxZ = pz

        return vertCount++
    }

    fun addTriangle(i0: Int, i1: Int, i2: Int) {
        val packedMat = if (i0 in 0 until vertCount) verts[i0 * 10 + 8].toInt() else 0
        val isCutout = (packedMat and SceneryMatFlags.ALPHA_CUTOUT) != 0
        if (isCutout) {
            if (cutoutIndexCount + 3 > cutoutIndices.size) {
                cutoutIndices = cutoutIndices.copyOf(max(cutoutIndices.size * 2, cutoutIndexCount + 1024))
            }
            cutoutIndices[cutoutIndexCount++] = i0.toShort()
            cutoutIndices[cutoutIndexCount++] = i1.toShort()
            cutoutIndices[cutoutIndexCount++] = i2.toShort()
        } else {
            if (opaqueIndexCount + 3 > opaqueIndices.size) {
                opaqueIndices = opaqueIndices.copyOf(max(opaqueIndices.size * 2, opaqueIndexCount + 1024))
            }
            opaqueIndices[opaqueIndexCount++] = i0.toShort()
            opaqueIndices[opaqueIndexCount++] = i1.toShort()
            opaqueIndices[opaqueIndexCount++] = i2.toShort()
        }
    }

    fun addQuad(
        x0: Float, y0: Float, z0: Float, u0: Float, v0: Float, ao0: Float, w0: Float,
        x1: Float, y1: Float, z1: Float, u1: Float, v1: Float, ao1: Float, w1: Float,
        x2: Float, y2: Float, z2: Float, u2: Float, v2: Float, ao2: Float, w2: Float,
        x3: Float, y3: Float, z3: Float, u3: Float, v3: Float, ao3: Float, w3: Float,
        nx: Float, ny: Float, nz: Float,
        packedMat: Float
    ) {
        val a = addVertex(x0, y0, z0, nx, ny, nz, u0, v0, packedMat, ao0, w0)
        val b = addVertex(x1, y1, z1, nx, ny, nz, u1, v1, packedMat, ao1, w1)
        val c = addVertex(x2, y2, z2, nx, ny, nz, u2, v2, packedMat, ao2, w2)
        val d = addVertex(x3, y3, z3, nx, ny, nz, u3, v3, packedMat, ao3, w3)
        addTriangle(a, b, c)
        addTriangle(a, c, d)
    }

    /**
     * Emits a full 6-faced textured 3D box (never a single-sided facade).
     */
    fun addTexturedBox(
        x0: Float, y0: Float, z0: Float,
        x1: Float, y1: Float, z1: Float,
        matFront: Float,
        matBack: Float = matFront,
        matLeft: Float = matFront,
        matRight: Float = matFront,
        matTop: Float = matFront,
        matBottom: Float? = null,
        uScaleFront: Float = 1f, vScaleFront: Float = 1f,
        uScaleSide: Float = 1f, vScaleSide: Float = 1f,
        uScaleTop: Float = 1f, vScaleTop: Float = 1f,
        aoBottom: Float = 0.72f,
        aoTop: Float = 1.0f
    ) {
        val mnX = min(x0, x1); val mxX = max(x0, x1)
        val mnY = min(y0, y1); val mxY = max(y0, y1)
        val mnZ = min(z0, z1); val mxZ = max(z0, z1)

        // Front (-Z face, facing road when building faces -Z)
        addQuad(
            mnX, mnY, mnZ, 0f, vScaleFront, aoBottom, 0f,
            mxX, mnY, mnZ, uScaleFront, vScaleFront, aoBottom, 0f,
            mxX, mxY, mnZ, uScaleFront, 0f, aoTop, 0f,
            mnX, mxY, mnZ, 0f, 0f, aoTop, 0f,
            0f, 0f, -1f, matFront
        )
        // Back (+Z face)
        addQuad(
            mxX, mnY, mxZ, 0f, vScaleFront, aoBottom, 0f,
            mnX, mnY, mxZ, uScaleFront, vScaleFront, aoBottom, 0f,
            mnX, mxY, mxZ, uScaleFront, 0f, aoTop, 0f,
            mxX, mxY, mxZ, 0f, 0f, aoTop, 0f,
            0f, 0f, 1f, matBack
        )
        // Left (-X face)
        addQuad(
            mnX, mnY, mxZ, 0f, vScaleSide, aoBottom, 0f,
            mnX, mnY, mnZ, uScaleSide, vScaleSide, aoBottom, 0f,
            mnX, mxY, mnZ, uScaleSide, 0f, aoTop, 0f,
            mnX, mxY, mxZ, 0f, 0f, aoTop, 0f,
            -1f, 0f, 0f, matLeft
        )
        // Right (+X face)
        addQuad(
            mxX, mnY, mnZ, 0f, vScaleSide, aoBottom, 0f,
            mxX, mnY, mxZ, uScaleSide, vScaleSide, aoBottom, 0f,
            mxX, mxY, mxZ, uScaleSide, 0f, aoTop, 0f,
            mxX, mxY, mnZ, 0f, 0f, aoTop, 0f,
            1f, 0f, 0f, matRight
        )
        // Top (+Y face)
        addQuad(
            mnX, mxY, mnZ, 0f, 0f, aoTop, 0f,
            mxX, mxY, mnZ, uScaleTop, 0f, aoTop, 0f,
            mxX, mxY, mxZ, uScaleTop, vScaleTop, aoTop, 0f,
            mnX, mxY, mxZ, 0f, vScaleTop, aoTop, 0f,
            0f, 1f, 0f, matTop
        )
        if (matBottom != null) {
            addQuad(
                mnX, mnY, mxZ, 0f, 0f, aoBottom, 0f,
                mxX, mnY, mxZ, uScaleTop, 0f, aoBottom, 0f,
                mxX, mnY, mnZ, uScaleTop, vScaleTop, aoBottom, 0f,
                mnX, mnY, mnZ, 0f, vScaleTop, aoBottom, 0f,
                0f, -1f, 0f, matBottom
            )
        }
    }

    /**
     * Emits a smooth tapered curved tube (trunks, branches, palm stems, bamboo culms, aerial prop roots, poles).
     */
    fun addCurvedTube(
        spineX: FloatArray,
        spineY: FloatArray,
        spineZ: FloatArray,
        radii: FloatArray,
        sides: Int,
        packedMat: Float,
        uTile: Float = 1f,
        vTilePerMeter: Float = 0.45f,
        aoBase: Float = 0.66f,
        aoTop: Float = 0.96f,
        windMax: Float = 0.08f,
        capTop: Boolean = true
    ) {
        val rings = spineX.size
        if (rings < 2) return
        val ringVerts = IntArray(rings * (sides + 1))
        var vAccum = 0f

        for (r in 0 until rings) {
            val tFrac = r.toFloat() / (rings - 1).toFloat()
            if (r > 0) {
                val dx = spineX[r] - spineX[r - 1]
                val dy = spineY[r] - spineY[r - 1]
                val dz = spineZ[r] - spineZ[r - 1]
                vAccum += sqrt(dx * dx + dy * dy + dz * dz) * vTilePerMeter
            }
            val iPrev = (r - 1).coerceAtLeast(0)
            val iNext = (r + 1).coerceAtMost(rings - 1)
            var tx = spineX[iNext] - spineX[iPrev]
            var ty = spineY[iNext] - spineY[iPrev]
            var tz = spineZ[iNext] - spineZ[iPrev]
            val tLen = sqrt(tx * tx + ty * ty + tz * tz).coerceAtLeast(1e-4f)
            tx /= tLen; ty /= tLen; tz /= tLen

            // Stable orthonormal basis around tangent
            val refX = if (abs(ty) < 0.92f) 0f else 1f
            val refY = if (abs(ty) < 0.92f) 1f else 0f
            val refZ = 0f
            var ux = ty * refZ - tz * refY
            var uy = tz * refX - tx * refZ
            var uz = tx * refY - ty * refX
            val uLen = sqrt(ux * ux + uy * uy + uz * uz).coerceAtLeast(1e-4f)
            ux /= uLen; uy /= uLen; uz /= uLen
            val vx = ty * uz - tz * uy
            val vy = tz * ux - tx * uz
            val vz = tx * uy - ty * ux

            val rad = radii[r]
            val ao = aoBase + (aoTop - aoBase) * tFrac
            val wind = windMax * tFrac * tFrac
            for (s in 0..sides) {
                val ang = (s.toFloat() / sides.toFloat()) * (2f * PI.toFloat())
                val ca = cos(ang)
                val sa = sin(ang)
                val nx = ux * ca + vx * sa
                val ny = uy * ca + vy * sa
                val nz = uz * ca + vz * sa
                val px = spineX[r] + nx * rad
                val py = spineY[r] + ny * rad
                val pz = spineZ[r] + nz * rad
                val u = (s.toFloat() / sides.toFloat()) * uTile
                ringVerts[r * (sides + 1) + s] = addVertex(px, py, pz, nx, ny, nz, u, vAccum, packedMat, ao, wind)
            }
        }

        for (r in 0 until rings - 1) {
            val row0 = r * (sides + 1)
            val row1 = (r + 1) * (sides + 1)
            for (s in 0 until sides) {
                val a = ringVerts[row0 + s]
                val b = ringVerts[row0 + s + 1]
                val c = ringVerts[row1 + s + 1]
                val d = ringVerts[row1 + s]
                addTriangle(a, b, c)
                addTriangle(a, c, d)
            }
        }

        if (capTop) {
            val last = rings - 1
            val tipCenter = addVertex(
                spineX[last], spineY[last], spineZ[last],
                0f, 1f, 0f, 0.5f, 0.5f, packedMat, aoTop, windMax
            )
            val row = last * (sides + 1)
            for (s in 0 until sides) {
                addTriangle(ringVerts[row + s], ringVerts[row + s + 1], tipCenter)
            }
        }
    }

    /**
     * Emits a 3D ellipsoid/fruit/cluster (jackfruit, coconut, mango, Sintex tank dome, rocks).
     */
    fun addEllipsoid(
        cx: Float, cy: Float, cz: Float,
        rx: Float, ry: Float, rz: Float,
        packedMat: Float,
        stacks: Int = 4,
        slices: Int = 6,
        aoBase: Float = 0.78f,
        windWeight: Float = 0.0f,
        uTile: Float = 1.0f,
        vTile: Float = 1.0f
    ) {
        val ring = IntArray((stacks + 1) * (slices + 1))
        for (i in 0..stacks) {
            val phi = (i.toFloat() / stacks.toFloat()) * PI.toFloat()
            val sp = if (i == 0 || i == stacks) 0f else sin(phi)
            val cp = cos(phi)
            val ao = (aoBase + 0.22f * ((cp + 1f) * 0.5f)).coerceIn(0.45f, 1.0f)
            val vCoord = if (vTile > 1.01f) {
                0.15f + (i.toFloat() / stacks.toFloat()) * vTile
            } else {
                i.toFloat() / stacks.toFloat()
            }
            for (j in 0..slices) {
                val theta = (j.toFloat() / slices.toFloat()) * (2f * PI.toFloat())
                val st = sin(theta)
                val ct = cos(theta)
                val nx = sp * ct
                val ny = cp
                val nz = sp * st
                ring[i * (slices + 1) + j] = addVertex(
                    cx + nx * rx, cy + ny * ry, cz + nz * rz,
                    nx, ny, nz,
                    (j.toFloat() / slices.toFloat()) * uTile,
                    vCoord,
                    packedMat, ao, windWeight
                )
            }
        }
        for (i in 0 until stacks) {
            for (j in 0 until slices) {
                val a = ring[i * (slices + 1) + j]
                val b = ring[i * (slices + 1) + j + 1]
                val c = ring[(i + 1) * (slices + 1) + j + 1]
                val d = ring[(i + 1) * (slices + 1) + j]
                // Every slice shares the same vertex position at each pole.
                if (i != 0) addTriangle(a, b, c)
                if (i != stacks - 1) addTriangle(a, c, d)
            }
        }
    }

    /**
     * Emits an alpha-cutout angled foliage/frond/flower card centered at `(cx, cy, cz)`.
     * Uses two crossed or folded planes for volumetric 3D fullness from every viewing angle!
     */
    fun addFoliageCard(
        cx: Float, cy: Float, cz: Float,
        halfW: Float, halfH: Float,
        yawRad: Float,
        pitchRad: Float,
        packedMat: Float,
        aoBottom: Float = 0.72f,
        aoTop: Float = 1.0f,
        windWeight: Float = 0.55f,
        normalOutX: Float = 0f,
        normalOutY: Float = 0.75f,
        normalOutZ: Float = 0f
    ) {
        val cyw = cos(yawRad); val syw = sin(yawRad)
        val cp = cos(pitchRad); val sp = sin(pitchRad)

        // Local right = (1, 0, 0), local up = (0, cosP, sinP)
        val rx = cyw
        val ry = 0f
        val rz = syw

        val ux = -syw * sp
        val uy = cp
        val uz = cyw * sp

        val x0 = cx - rx * halfW - ux * halfH
        val y0 = cy - ry * halfW - uy * halfH
        val z0 = cz - rz * halfW - uz * halfH

        val x1 = cx + rx * halfW - ux * halfH
        val y1 = cy + ry * halfW - uy * halfH
        val z1 = cz + rz * halfW - uz * halfH

        val x2 = cx + rx * halfW + ux * halfH
        val y2 = cy + ry * halfW + uy * halfH
        val z2 = cz + rz * halfW + uz * halfH

        val x3 = cx - rx * halfW + ux * halfH
        val y3 = cy - ry * halfW + uy * halfH
        val z3 = cz - rz * halfW + uz * halfH

        // Spherical dome-biased outward normal so canopy catches warm tropical sun naturally!
        val nLen = sqrt(normalOutX * normalOutX + normalOutY * normalOutY + normalOutZ * normalOutZ)
        val nx = if (nLen > 0.05f) normalOutX / nLen else 0f
        val ny = if (nLen > 0.05f) normalOutY / nLen else 0.88f
        val nz = if (nLen > 0.05f) normalOutZ / nLen else 0f

        addQuad(
            x0, y0, z0, 0f, 1f, aoBottom, windWeight * 0.75f,
            x1, y1, z1, 1f, 1f, aoBottom, windWeight * 0.75f,
            x2, y2, z2, 1f, 0f, aoTop, windWeight,
            x3, y3, z3, 0f, 0f, aoTop, windWeight,
            nx, ny, nz, packedMat
        )
    }

    /**
     * Emits a 3-plane crossed volumetric foliage tuft (6 triangles, rich from all angles & overhead).
     */
    fun addVolumetricFoliageCluster(
        cx: Float, cy: Float, cz: Float,
        radiusW: Float, radiusH: Float,
        baseYaw: Float,
        packedMat: Float,
        crownCenterX: Float, crownCenterY: Float, crownCenterZ: Float,
        aoCenter: Float = 0.76f,
        windWeight: Float = 0.65f,
        planeCount: Int = 3
    ) {
        val ox = cx - crownCenterX
        val oy = (cy - crownCenterY) + radiusH * 0.45f
        val oz = cz - crownCenterZ
        val step = PI.toFloat() / planeCount.toFloat()
        for (p in 0 until planeCount) {
            val yaw = baseYaw + p * step
            val pitch = if (p == 0) 0.22f else if (p == 1) -0.18f else 0.34f
            addFoliageCard(
                cx, cy, cz,
                halfW = radiusW,
                halfH = radiusH,
                yawRad = yaw,
                pitchRad = pitch,
                packedMat = packedMat,
                aoBottom = (aoCenter * 0.84f).coerceIn(0.45f, 0.95f),
                aoTop = (aoCenter * 1.12f).coerceIn(0.65f, 1.0f),
                windWeight = windWeight,
                normalOutX = ox,
                normalOutY = max(0.35f, oy),
                normalOutZ = oz
            )
        }
    }

    fun build(): SceneryMeshLod {
        val totalIdx = opaqueIndexCount + cutoutIndexCount
        val merged = ShortArray(totalIdx)
        if (opaqueIndexCount > 0) {
            System.arraycopy(opaqueIndices, 0, merged, 0, opaqueIndexCount)
        }
        if (cutoutIndexCount > 0) {
            System.arraycopy(cutoutIndices, 0, merged, opaqueIndexCount, cutoutIndexCount)
        }
        return SceneryMeshLod(
            vertices = verts.copyOf(vertCount * 10),
            indices = merged,
            vertexCount = vertCount,
            indexCount = totalIdx,
            opaqueIndexCount = opaqueIndexCount
        )
    }
}
