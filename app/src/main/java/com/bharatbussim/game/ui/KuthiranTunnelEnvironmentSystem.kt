package com.bharatbussim.game.ui

import android.content.Context
import java.io.BufferedInputStream
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.sin

/**
 * Low-Poly 3D Environment & Drivable Tunnel Interior System for the
 * Kuthiran Twin Tunnel (NH 544, Thrissur-Palakkad, Kerala, India).
 *
 * Loads the compiled KTN2 binary mesh asset (`kuthiran_tunnel_entrance_meshes.bin`) and
 * pairs it with two 1024x1024 stylized monsoon-Kerala texture atlases:
 *   - Atlas 0 (`kuthiran_exterior_atlas.png`): terracotta brick facades (19m x 13m, 14m x 9m arches),
 *     irregular non-tiling mossy rock cliffs, ragged forested hills, 5-shade dense overlapping trees,
 *     3-lane weathered asphalt, kerbs, rough reddish-orange laterite cut bank, gravel shoulder,
 *     tapered monsoon grass island & blue-roofed control building with paved footpath.
 *   - Atlas 1 (`kuthiran_interior_atlas.png`): drivable 3-lane 12m wet-sheen asphalt, pale grey-white
 *     concrete arched vault, lower 2m dark-grey tiled dado, 0.8m raised yellow-white side walkways,
 *     continuous warm-white LED strips, ceiling jet fans, green exit signs, fire boxes, SOS niches,
 *     blue-white chainage markers, midpoint cross-passage fire doors, overhead 3-lane green arrows & cat-eyes.
 */
internal object KuthiranTunnelEnvironmentSystem {

    const val PORTAL_HALF_SEP = 22.0f            // 44.0m center-to-center between Left & Right portals
    const val ROAD_SURFACE_Y = 0.08f             // Clean elevation matching textured 3D road deck
    const val ROAD_Z_STRAIGHT_END = 24.0f
    const val ROAD_Z_MAX = 136.0f
    const val TUBE_BASE_LENGTH = 200.0f

    const val ATLAS_EXTERIOR = 0
    const val ATLAS_INTERIOR = 1

    class LoadedPartMesh(
        val name: String,
        val atlasId: Int,
        val vertCount: Int,
        val triCount: Int,
        val vertexFloats: FloatArray, // 10 floats/vert: px,py,pz, nx,ny,nz, u,v, ao,emissiveOrWet
        val indicesShorts: ShortArray
    )

    data class PortalEntranceTransform(
        val label: String,
        val pivotX: Float,
        val pivotZ: Float,
        val dirZtoX: Float, // Scale+direction mapping local Z -> world X
        val dirXtoZ: Float  // Direction mapping local X -> world Z
    )

    // Exterior environments at West (Thrissur) & East (Palakkad) tunnel entrances
    val ENTRANCE_PLACEMENTS: List<PortalEntranceTransform> = listOf(
        PortalEntranceTransform(
            label = "Kuthiran West Portal (Thrissur Side)",
            pivotX = Zone2Nh544KuthiranRenderer.KUTHIRAN_WEST_PORTAL_X,
            pivotZ = Zone2Nh544KuthiranRenderer.KUTHIRAN_CORRIDOR_CENTER_Z,
            dirZtoX = -1.0f,
            dirXtoZ = -1.0f
        ),
        PortalEntranceTransform(
            label = "Kuthiran East Portal (Palakkad Side)",
            pivotX = Zone2Nh544KuthiranRenderer.KUTHIRAN_EAST_PORTAL_X,
            pivotZ = Zone2Nh544KuthiranRenderer.KUTHIRAN_CORRIDOR_CENTER_Z,
            dirZtoX = 1.0f,
            dirXtoZ = 1.0f
        )
    )

    // Seamless end-to-end 955m drivable tunnel interior tiled cleanly from X=2160 to X=3115
    // (Zero gaps, zero overlaps: 200m + 200m + 200m + 155m + 200m = 955m!)
    val TUNNEL_INTERIOR_SEGMENTS: List<PortalEntranceTransform> = listOf(
        PortalEntranceTransform(
            label = "Interior West 0-200m",
            pivotX = 2160.0f,
            pivotZ = Zone2Nh544KuthiranRenderer.KUTHIRAN_CORRIDOR_CENTER_Z,
            dirZtoX = -1.0f,     // local Z=[0..-200] -> world X=[2160..2360]
            dirXtoZ = -1.0f
        ),
        PortalEntranceTransform(
            label = "Interior Mid 200-400m",
            pivotX = 2360.0f,
            pivotZ = Zone2Nh544KuthiranRenderer.KUTHIRAN_CORRIDOR_CENTER_Z,
            dirZtoX = -1.0f,     // world X=[2360..2560]
            dirXtoZ = -1.0f
        ),
        PortalEntranceTransform(
            label = "Interior Mid 400-600m",
            pivotX = 2560.0f,
            pivotZ = Zone2Nh544KuthiranRenderer.KUTHIRAN_CORRIDOR_CENTER_Z,
            dirZtoX = -1.0f,     // world X=[2560..2760]
            dirXtoZ = -1.0f
        ),
        PortalEntranceTransform(
            label = "Interior Mid 600-755m",
            pivotX = 2760.0f,
            pivotZ = Zone2Nh544KuthiranRenderer.KUTHIRAN_CORRIDOR_CENTER_Z,
            dirZtoX = -0.775f,   // local Z=[0..-200] -> world X=[2760..2915] (exact 155m fit!)
            dirXtoZ = -1.0f
        ),
        PortalEntranceTransform(
            label = "Interior East 755-955m",
            pivotX = 3115.0f,
            pivotZ = Zone2Nh544KuthiranRenderer.KUTHIRAN_CORRIDOR_CENTER_Z,
            dirZtoX = 1.0f,      // local Z=[0..-200] -> world X=[3115..2915]
            dirXtoZ = 1.0f
        )
    )

    @Volatile
    private var cachedParts: List<LoadedPartMesh>? = null

    fun ensureLoaded(context: Context): List<LoadedPartMesh> {
        return cachedParts ?: synchronized(this) {
            cachedParts ?: try {
                context.assets.open("kuthiran_tunnel_entrance_meshes.bin").use { raw ->
                    BufferedInputStream(raw, 65536).use { input ->
                        parseKtn2Meshes(input.readBytes())
                    }
                }
            } catch (_: Throwable) {
                emptyList()
            }.also { cachedParts = it }
        }
    }

    fun getLoadedParts(): List<LoadedPartMesh> = cachedParts ?: emptyList()

    /**
     * Exact local carriageway centerline X matching `tools/build_kuthiran_tunnel_environment.py`.
     * `side = -1f` for Left portal carriageway, `+1f` for Right portal carriageway.
     */
    fun localCarriagewayCenterX(side: Float, localZ: Float): Float {
        if (localZ <= ROAD_Z_STRAIGHT_END) return side * PORTAL_HALF_SEP
        val t = ((localZ - ROAD_Z_STRAIGHT_END) / (ROAD_Z_MAX - ROAD_Z_STRAIGHT_END)).coerceIn(0f, 1f)
        val s = t * t * (3f - 2f * t)
        val flare = PORTAL_HALF_SEP + 5.5f * s
        val valleyCurve = 3.2f * sin(s * PI.toFloat() * 0.85f) * (0.35f + 0.65f * s)
        return side * flare + valleyCurve
    }

    /**
     * Returns `ROAD_SURFACE_Y` (0.08f) across both Kuthiran approaches AND through the entire
     * 955m drivable twin-tube tunnel so bus wheels rest flush on the 3-lane textured asphalt.
     */
    fun computeKuthiranRoadDeckY(wx: Float, wz: Float): Float {
        if (abs(wz - Zone2Nh544KuthiranRenderer.KUTHIRAN_CORRIDOR_CENTER_Z) > 44.0f) return 0.06f
        val xMin = Zone2Nh544KuthiranRenderer.KUTHIRAN_WEST_PORTAL_X - ROAD_Z_MAX
        val xMax = Zone2Nh544KuthiranRenderer.KUTHIRAN_EAST_PORTAL_X + ROAD_Z_MAX
        return if (wx in xMin..xMax) ROAD_SURFACE_Y else 0.06f
    }

    private fun parseKtn2Meshes(bytes: ByteArray): List<LoadedPartMesh> {
        if (bytes.size < 8) return emptyList()
        val buf = ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN)
        val m0 = buf.get().toInt().toChar()
        val m1 = buf.get().toInt().toChar()
        val m2 = buf.get().toInt().toChar()
        val m3 = buf.get().toInt().toChar()
        if (m0 != 'K' || m1 != 'T' || m2 != 'N' || (m3 != '2' && m3 != '1')) {
            return emptyList()
        }
        val isV2 = (m3 == '2')
        val partCount = buf.int
        val out = ArrayList<LoadedPartMesh>(partCount)
        for (p in 0 until partCount) {
            val nameLen = buf.short.toInt() and 0xFFFF
            val nameBytes = ByteArray(nameLen)
            buf.get(nameBytes)
            val name = String(nameBytes, Charsets.UTF_8)
            val atlasId = if (isV2) (buf.get().toInt() and 0xFF) else ATLAS_EXTERIOR
            val vertCount = buf.int
            val triCount = buf.int

            val verts = FloatArray(vertCount * 10)
            for (i in verts.indices) {
                verts[i] = buf.float
            }
            val indices = ShortArray(triCount * 3)
            for (i in indices.indices) {
                indices[i] = buf.short
            }
            out.add(LoadedPartMesh(name, atlasId, vertCount, triCount, verts, indices))
        }
        return out
    }
}
