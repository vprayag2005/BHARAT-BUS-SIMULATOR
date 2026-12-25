package com.bharatbussim.game.scenery

import com.bharatbussim.game.model.*
import com.bharatbussim.game.ui.KeralaRoadMeshBuilder
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.*

/** Offline source for the normal static-world and scenery bakes. Never retained after building. */
internal object GhatRelief {
    const val FILE = "ghat_relief.bin"
    const val PALAKKAD_FILE = "palakkad_relief.bin"
    const val MAT_GROUND = 13
    private fun read(file: String = FILE): ByteBuffer {
        val bytes = requireNotNull(FastAssetReader.readAssetBytes(BusTerminalRegistry.getAppContext(), file))
        val b = ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN)
        require(b.int == 0x31544847)
        val trees = b.getInt(4)
        val faces = b.getInt(8)
        require(trees >= 0 && faces >= 0 && 12L + trees*12L + faces*40L == bytes.size.toLong())
        return b
    }

    fun plantPalakkad(out: MutableList<SceneryInstance>, assets: Map<String, SceneryModelAsset>) {
        val b = read(PALAKKAD_FILE)
        val count = b.int
        b.int
        val preferred = listOf("coconut_palm", "toddy_palm", "mango", "jackfruit", "rain_tree", "neem", "mahogany", "teak", "arecanut_palm")
        val pool = assets.keys.filter { k -> k.startsWith("tree_") && preferred.any { k.contains(it) } }.sorted()
            .ifEmpty { assets.keys.filter { it.startsWith("tree_") }.sorted() }
        if (pool.isEmpty()) return
        repeat(count) { i ->
            val x = b.float
            val y = b.float
            val z = b.float
            val id = pool[(i * 7 + (i / 5)) % pool.size]
            val asset = assets[id] ?: return@repeat
            val scale = 0.82f + (i * 41 % 52) / 100f
            val tint = 0.78f + (i * 17 % 20) * 0.01f
            out.add(SceneryInstance(id, x, y - 0.28f, z, (i * 2.17f) % 6.28f, scale,
                tint, 0.94f * tint + 0.08f, 0.88f * tint, asset.halfX * scale, asset.halfZ * scale))
        }
    }

    fun emitPalakkad(buf: KeralaRoadMeshBuilder.DynamicFloatBuffer) {
        val data = read(PALAKKAD_FILE)
        val trees = data.int
        val faces = data.int
        data.position(12 + trees * 12)
        fun point() = Vec3(data.float, data.float, data.float)
        fun tri(a: Vec3, b: Vec3, c: Vec3, color: Int, material: Float) {
            val u = b - a
            val v = c - a
            val nx = u.y * v.z - u.z * v.y
            val ny = u.z * v.x - u.x * v.z
            val nz = u.x * v.y - u.y * v.x
            val f = (if (ny < 0f) -1f else 1f) / sqrt(nx * nx + ny * ny + nz * nz).coerceAtLeast(1e-5f)
            buf.emitTri(a.x, a.y, a.z, a.x, a.z, b.x, b.y, b.z, b.x, b.z, c.x, c.y, c.z, c.x, c.z,
                f * nx, f * ny, f * nz, (color shr 16) / 255f, ((color shr 8) and 255) / 255f, (color and 255) / 255f, material)
        }
        val normals = HashMap<Vec3, Vec3>()
        fun terrain(col: Int) = col == 0x445535 || col == 0x585944 || col == 0x657442
        val start = data.position()
        repeat(faces) {
            val a = point(); val b = point(); val c = point()
            if (terrain(data.int)) {
                val u = b - a; val v = c - a
                val n = Vec3(u.y * v.z - u.z * v.y, u.z * v.x - u.x * v.z, u.x * v.y - u.y * v.x)
                val unit = n * ((if (n.y < 0f) -1f else 1f) / sqrt(n.dotXZ(n) + n.y * n.y).coerceAtLeast(1e-4f))
                for (p in arrayOf(a, b, c)) normals[p] = normals[p]?.plus(unit) ?: unit
            }
        }
        data.position(start)
        repeat(faces) {
            val a = point(); val b = point(); val c = point()
            val col = data.int
            if (terrain(col)) {
                val material = KeralaRoadMeshBuilder.packMatBias(if (col == 0x657442) 14 else MAT_GROUND)
                for (p in arrayOf(a, c, b)) {
                    val n = normals.getValue(p)
                    val normal = n * (1f / sqrt(n.dotXZ(n) + n.y * n.y).coerceAtLeast(1e-4f))
                    buf.emitVertex(p.x, p.y, p.z, normal.x, normal.y, normal.z, p.x, p.z, 0.20f, 0.30f, 0.14f, material)
                }
            } else {
                val surface = when (col) {
                    0x496C60 -> 17
                    0xB3CCCA -> 18
                    0xDCE9E6 -> 19
                    else -> 12
                }
                tri(a, b, c, col, KeralaRoadMeshBuilder.packMatBias(surface))
            }
        }
    }

    fun plant(out: MutableList<SceneryInstance>, assets: Map<String, SceneryModelAsset>) {
        val b = read()
        val count = b.int
        b.int
        val species = listOf("jackfruit", "mahogany", "jamun", "mesua", "bamboo", "indian_rosewood", "teak")
        repeat(count) { i ->
            val x = b.float
            val y = b.float
            val z = b.float
            val id = "tree_${species[i % species.size]}_v${(i / 3) % 4}"
            val asset = assets[id] ?: return@repeat
            val scale = 0.78f + (i * 37 % 61) / 100f
            val tint = .73f + (i * 19 % 24) * .01f
            out.add(SceneryInstance(id,x,y-.32f,z,(i*2.4f) % 6.28f,scale,
                tint,.91f*tint+.12f,.88f*tint,asset.halfX*scale,asset.halfZ*scale))
        }
    }

    fun emit(buf: KeralaRoadMeshBuilder.DynamicFloatBuffer, road: ThrissurOsmRoad,
             barriers: MutableList<RoadsideBarrierInput>, townStart: Int) {
        val data = read()
        val trees = data.int
        val faces = data.int
        data.position(12 + trees*12)
        val mat = KeralaRoadMeshBuilder.packMatBias(12)
        val elevations = HashMap<Long, Float>()
        fun cell(x: Float,z: Float) = (floor(x/16).toLong() shl 32) xor (floor(z/16).toLong() and 0xffffffffL)
        fun point(): Vec3 {
            val p = Vec3(data.float,data.float,data.float)
            elevations.putIfAbsent(cell(p.x,p.z),p.y)
            return p
        }
        fun tri(a: Vec3,b: Vec3,c: Vec3,color: Int, material: Float = mat, face: Vec3? = null) {
            val u = b-a
            val v = c-a
            val nx = u.y*v.z-u.z*v.y
            val ny = u.z*v.x-u.x*v.z
            val nz = u.x*v.y-u.y*v.x
            val sign = if (face != null) nx*face.x+nz*face.z else ny
            val f = (if (sign < 0f) -1f else 1f) / sqrt(nx*nx+ny*ny+nz*nz).coerceAtLeast(.00001f)
            buf.emitTri(a.x,a.y,a.z,a.x,a.z,b.x,b.y,b.z,b.x,b.z,c.x,c.y,c.z,c.x,c.z,
                f*nx,f*ny,f*nz,(color shr 16)/255f,((color shr 8) and 255)/255f,(color and 255)/255f,material)
        }
        // Share slope normals across DEM triangles, keeping rock ledges and hedges sharp.
        val normals = HashMap<Vec3,Vec3>()
        fun terrain(col: Int) = col == 0x445535 || col == 0x585944 || col == 0x657442
        val start = data.position()
        repeat(faces) {
            val a = point()
            val b = point()
            val c = point()
            if (terrain(data.int)) {
                val u = b-a
                val v = c-a
                val n = Vec3(u.y*v.z-u.z*v.y, u.z*v.x-u.x*v.z, u.x*v.y-u.y*v.x)
                val unit = n * ((if (n.y < 0f) -1f else 1f) /
                    sqrt(n.dotXZ(n)+n.y*n.y).coerceAtLeast(.0001f))
                for (p in arrayOf(a,b,c)) normals[p] = normals[p]?.plus(unit) ?: unit
            }
        }
        data.position(start)
        repeat(faces) {
            val a = point()
            val b = point()
            val c = point()
            val col = data.int
            if (terrain(col)) {
                val material = KeralaRoadMeshBuilder.packMatBias(if (col == 0x657442) 14 else MAT_GROUND)
                // scipy Delaunay is counterclockwise in XZ, hence reversed for positive Y.
                for (p in arrayOf(a,c,b)) {
                    val n = normals.getValue(p)
                    val normal = n * (1f / sqrt(n.dotXZ(n)+n.y*n.y).coerceAtLeast(.0001f))
                    buf.emitVertex(p.x,p.y,p.z,normal.x,normal.y,normal.z,p.x,p.z,
                        .18f,.28f,.12f,material)
                }
            } else {
                val surface = when (col) {
                    0x496C60 -> 17 // river
                    0xB3CCCA -> 18 // cascade
                    0xDCE9E6 -> 19 // aerated plunge pool
                    else -> 12
                }
                tri(a,b,c,col,KeralaRoadMeshBuilder.packMatBias(surface))
            }
        }
        val stone = KeralaRoadMeshBuilder.packMatBias(15)
        val drain = KeralaRoadMeshBuilder.packMatBias(16)
        val frames = road.frames
        for (side in listOf(-1f,1f)) {
            fun edge(f: RoadFrame, extra: Float) = f.pos + f.right*((f.halfWidthM+extra)*side)
            fun height(f: RoadFrame): Float {
                val probe = edge(f,21f)
                val ground = elevations[cell(probe.x,probe.z)] ?: f.pos.y
                return ((ground-f.pos.y)*.48f).coerceIn(.84f,4.8f)
            }
            for (i in 1..townStart) {
                val a = frames[i-1]
                val b = frames[i]
                if (min(a.junctionClearanceM,b.junctionClearanceM)<10f ||
                    (if (side<0) a.leftEdgeCovered || b.leftEdgeCovered else a.rightEdgeCovered || b.rightEdgeCovered)) continue
                val p = edge(a,1.15f)
                val q = edge(b,1.15f)
                val inside = a.right*(-side)
                val top = p.copy(y=p.y+height(a))
                val end = q.copy(y=q.y+height(b))
                val cap = inside * -.35f
                val capEnd = b.right * (.35f*side)
                val lowP = p.copy(y=p.y-.32f)
                val lowQ = q.copy(y=q.y-.32f)
                tri(edge(a,0f),p,q,0x77644e,drain)
                tri(edge(a,0f),q,edge(b,0f),0x77644e,drain)
                tri(lowP,top,end,0x676755,stone,inside)
                tri(lowP,end,lowQ,0x676755,stone,inside)
                tri(top,top+cap,end+capEnd,0x99978b,stone)
                tri(top,end+capEnd,end,0x99978b,stone)
                tri(lowP+cap,end+capEnd,top+cap,0x545746,stone,cap)
                tri(lowP+cap,lowQ+capEnd,end+capEnd,0x545746,stone,cap)
                barriers.add(RoadsideBarrierInput(p.x,p.z,q.x,q.z,.19f,"Ghat parapet",ImpactMaterial.STONE_WALL))
            }
        }
    }
}
