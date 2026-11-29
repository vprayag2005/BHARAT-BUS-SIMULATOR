package com.bharatbussim.game.scenery.terminals

import android.content.Context
import com.bharatbussim.game.model.BusTerminalRegistry
import com.bharatbussim.game.scenery.SceneryAtlasGroup
import com.bharatbussim.game.scenery.SceneryMeshLod
import com.bharatbussim.game.scenery.SceneryModelAsset
import java.io.BufferedInputStream
import java.io.DataInputStream
import java.io.EOFException
import java.io.File
import java.io.InputStream
import java.nio.ByteBuffer
import java.nio.ByteOrder

/**
 * Loads Blender-compiled Kerala bus stand meshes (`assets/kerala_bus_stands.bin`, magic `KBS1`)
 * into [SceneryModelAsset]s ready for GLES 3.0 rendering and static 100 m chunk merging.
 */
internal object TerminalMeshLoader {

    private const val ASSET_NAME = "kerala_bus_stands.bin"
    private const val MAGIC = "KBS1"
    private const val FLOATS_PER_VERT = 10

    @Volatile
    private var cachedModels: Map<String, SceneryModelAsset>? = null

    fun loadAll(context: Context? = null): Map<String, SceneryModelAsset> {
        cachedModels?.let { return it }
        synchronized(this) {
            cachedModels?.let { return it }
            val bytes = readAssetBytes(context ?: BusTerminalRegistry.getAppContext())
            val parsed = parseKbs1(bytes)
            cachedModels = parsed
            return parsed
        }
    }

    fun getModel(modelId: String, context: Context? = null): SceneryModelAsset {
        return loadAll(context)[modelId]
            ?: error("Missing compiled bus stand model '$modelId' in $ASSET_NAME")
    }

    private fun readAssetBytes(context: Context?): ByteArray {
        if (context != null) {
            runCatching {
                context.assets.open(ASSET_NAME).use { return it.readBytes() }
            }
        }
        val candidates = listOf(
            File("src/main/assets/$ASSET_NAME"),
            File("app/src/main/assets/$ASSET_NAME"),
            File("/app/applet/app/src/main/assets/$ASSET_NAME")
        )
        for (f in candidates) {
            if (f.exists()) return f.readBytes()
        }
        val stream: InputStream? = TerminalMeshLoader::class.java.classLoader?.getResourceAsStream("assets/$ASSET_NAME")
            ?: TerminalMeshLoader::class.java.classLoader?.getResourceAsStream(ASSET_NAME)
        if (stream != null) {
            stream.use { return it.readBytes() }
        }
        error("Could not locate assets/$ASSET_NAME")
    }

    private fun parseKbs1(raw: ByteArray): Map<String, SceneryModelAsset> {
        val bb = ByteBuffer.wrap(raw).order(ByteOrder.LITTLE_ENDIAN)
        if (raw.size < 12) throw EOFException("$ASSET_NAME too small (${raw.size} bytes)")
        val magicBytes = ByteArray(4)
        bb.get(magicBytes)
        val magic = String(magicBytes, Charsets.US_ASCII)
        require(magic == MAGIC) { "Invalid $ASSET_NAME header magic: $magic" }

        val version = bb.int
        require(version == 1) { "Unsupported KBS1 version: $version" }
        val modelCount = bb.int
        val out = LinkedHashMap<String, SceneryModelAsset>(modelCount)

        for (m in 0 until modelCount) {
            val idLen = bb.short.toInt() and 0xFFFF
            val idBytes = ByteArray(idLen)
            bb.get(idBytes)
            val modelId = String(idBytes, Charsets.UTF_8)

            val halfX = bb.float
            val halfZ = bb.float
            val heightY = bb.float

            val lod0 = readLod(bb)
            val lod1 = readOptionalLod(bb)

            out[modelId] = SceneryModelAsset(
                id = modelId,
                atlasGroup = SceneryAtlasGroup.BUILDINGS_AND_PROPS,
                halfX = halfX,
                halfZ = halfZ,
                heightY = heightY,
                lod0 = lod0,
                lod1 = lod1,
                lod2 = lod1 ?: lod0,
                lod0MaxDist = 90f,
                lod1MaxDist = 190f,
                lod2MaxDist = 340f,
                maxDrawDist = 420f
            )
        }
        return out
    }

    private fun readOptionalLod(bb: ByteBuffer): SceneryMeshLod? {
        val vCount = bb.int
        val iCount = bb.int
        if (vCount <= 0 || iCount <= 0) return null
        return readLodPayload(bb, vCount, iCount)
    }

    private fun readLod(bb: ByteBuffer): SceneryMeshLod {
        val vCount = bb.int
        val iCount = bb.int
        require(vCount > 0 && iCount > 0) { "Empty LOD0 in $ASSET_NAME" }
        return readLodPayload(bb, vCount, iCount)
    }

    private fun readLodPayload(bb: ByteBuffer, vCount: Int, iCount: Int): SceneryMeshLod {
        val verts = FloatArray(vCount * FLOATS_PER_VERT)
        for (i in verts.indices) {
            verts[i] = bb.float
        }
        val indices = ShortArray(iCount)
        for (i in indices.indices) {
            indices[i] = bb.short
        }
        return SceneryMeshLod(
            vertices = verts,
            indices = indices,
            vertexCount = vCount,
            indexCount = iCount,
            opaqueIndexCount = iCount
        )
    }
}
