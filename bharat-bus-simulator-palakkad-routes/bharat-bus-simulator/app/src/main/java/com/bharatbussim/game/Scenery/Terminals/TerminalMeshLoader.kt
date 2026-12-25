package com.bharatbussim.game.scenery.terminals

import android.content.Context
import com.bharatbussim.game.model.BusTerminalRegistry
import com.bharatbussim.game.scenery.FastAssetReader
import com.bharatbussim.game.scenery.SceneryAtlasGroup
import com.bharatbussim.game.scenery.SceneryMeshLod
import com.bharatbussim.game.scenery.SceneryModelAsset
import java.io.EOFException
import java.nio.ByteBuffer
import java.nio.ByteOrder

/**
 * Loads Blender-compiled Kerala bus stand meshes (`assets/kerala_bus_stands.bin`, magic `KBS1`)
 * into [SceneryModelAsset]s ready for GLES 3.0 rendering and static 100 m chunk merging,
 * automatically falling back to [TerminalProceduralFallbackBuilder] when the binary asset is
 * corrupted or unavailable.
 */
internal object TerminalMeshLoader {

    private const val ASSET_NAME = "kerala_bus_stands.bin"
    private const val MAGIC = "KBS1"
    private const val FLOATS_PER_VERT = 10
    private const val MAX_LAYOUTS = 32
    private const val MAX_MODELS = MAX_LAYOUTS * 9 + 1
    private const val MAX_VERTS = 65535
    private const val MAX_INDICES = 500_000

    @Volatile
    private var cached: CompiledTerminals? = null

    private data class CompiledTerminals(
        val models: Map<String, SceneryModelAsset>,
        val layouts: Map<String, TerminalMeshLayout>
    )

    fun loadAll(context: Context? = null): Map<String, SceneryModelAsset> = load(context).models

    fun getLayout(terminalId: String, context: Context? = null): TerminalMeshLayout? =
        load(context, allowCacheFallback = false).layouts[terminalId]

    private fun readAndParse(resolvedCtx: Context?): CompiledTerminals? {
        val primaryAttempt = runCatching {
            val bb = FastAssetReader.readAssetBuffer(resolvedCtx, ASSET_NAME)
                ?: error("Could not locate assets/$ASSET_NAME (ctx=${resolvedCtx != null})")
            parseAll(bb)
        }
        primaryAttempt.getOrNull()?.let { return it }

        if (resolvedCtx != null) {
            primaryAttempt.exceptionOrNull()?.let { err ->
                runCatching { android.util.Log.w("TerminalMeshLoader", "Primary mmap read of $ASSET_NAME failed, retrying via stream", err) }
            }
            val streamAttempt = runCatching {
                val bytes = resolvedCtx.assets.open(ASSET_NAME).use { it.readBytes() }
                parseAll(ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN))
            }
            streamAttempt.getOrNull()?.let { return it }
            streamAttempt.exceptionOrNull()?.let { err ->
                runCatching { android.util.Log.e("TerminalMeshLoader", "Failed loading $ASSET_NAME; falling back to procedural builder", err) }
            }
        }
        return null
    }

    private fun parseAll(bb: ByteBuffer): CompiledTerminals {
        val models = parseKbs1(bb)
        require(isCompleteModelSet(models))
        val layouts = parseLayouts(bb)
        require(layouts.values.all { layout -> layout.modelIds.all(models::containsKey) })
        return CompiledTerminals(models, layouts)
    }

    private fun load(context: Context?, allowCacheFallback: Boolean = true): CompiledTerminals {
        cached?.let { return it }
        synchronized(this) {
            cached?.let { return it }
            val resolvedCtx = context ?: BusTerminalRegistry.getAppContext()
            val parsed = readAndParse(resolvedCtx)
            if (parsed != null) {
                cached = parsed
                return parsed
            }
            // Never permanently cache fallback when Android Context hasn't been registered yet!
            if (resolvedCtx == null) {
                return if (allowCacheFallback) {
                    CompiledTerminals(TerminalProceduralFallbackBuilder.buildAllModels(), emptyMap())
                } else {
                    CompiledTerminals(emptyMap(), emptyMap())
                }
            }
            val fallback = CompiledTerminals(TerminalProceduralFallbackBuilder.buildAllModels(), emptyMap())
            if (allowCacheFallback) {
                cached = fallback
            }
            return fallback
        }
    }

    fun getModel(modelId: String, context: Context? = null): SceneryModelAsset {
        return loadAll(context)[modelId]
            ?: error("Missing bus stand model '$modelId' in $ASSET_NAME or fallback")
    }

    internal fun resetForTests() {
        synchronized(this) {
            cached = null
        }
    }

    private fun isCompleteModelSet(models: Map<String, SceneryModelAsset>): Boolean {
        if (models.isEmpty()) return false
        return models.containsKey("term_sakthan_apron_v2") &&
            models.containsKey("term_stand_street_light_v2")
    }

    internal fun parseKbs1(bb: ByteBuffer): Map<String, SceneryModelAsset> {
        bb.order(ByteOrder.LITTLE_ENDIAN)
        if (bb.remaining() < 12) throw EOFException("$ASSET_NAME too small (${bb.remaining()} bytes)")
        val magicBytes = ByteArray(4)
        bb.get(magicBytes)
        val magic = String(magicBytes, Charsets.US_ASCII)
        require(magic == MAGIC) { "Invalid $ASSET_NAME header magic: $magic" }

        val version = bb.int
        require(version == 1) { "Unsupported KBS1 version: $version" }
        val modelCount = bb.int
        require(modelCount in 1..MAX_MODELS) { "Invalid KBS1 modelCount: $modelCount" }
        val out = LinkedHashMap<String, SceneryModelAsset>(modelCount)

        for (m in 0 until modelCount) {
            if (bb.remaining() < 2) throw EOFException("Truncated KBS1 model header")
            val idLen = bb.short.toInt() and 0xFFFF
            require(idLen in 1..256) { "Invalid KBS1 model id length: $idLen" }
            if (bb.remaining() < idLen + 12) throw EOFException("Truncated KBS1 model metadata")
            val idBytes = ByteArray(idLen)
            bb.get(idBytes)
            val modelId = String(idBytes, Charsets.UTF_8)

            val halfX = bb.float
            val halfZ = bb.float
            val heightY = bb.float
            require(halfX.isFinite() && halfX > 0f && halfZ.isFinite() && halfZ > 0f && heightY.isFinite() && heightY > 0f) {
                "Invalid KBS1 bounds for $modelId"
            }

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

    private fun parseLayouts(bb: ByteBuffer): Map<String, TerminalMeshLayout> {
        if (!bb.hasRemaining()) return emptyMap()
        val marker = ByteArray(4)
        bb.get(marker)
        require(marker.decodeToString() == "BSL1")
        val count = bb.int
        require(count in 1..MAX_LAYOUTS)
        fun readString(): String {
            val length = bb.short.toInt() and 0xFFFF
            require(length in 1..256)
            val bytes = ByteArray(length)
            bb.get(bytes)
            return bytes.decodeToString()
        }
        fun readPolygons(size: Int) = List(size) {
            FloatArray(8) { bb.float.also { value -> require(value.isFinite()) } }
        }
        val layouts = LinkedHashMap<String, TerminalMeshLayout>(count)
        repeat(count) {
            val terminalId = readString()
            val prefix = readString()
            val colliderCount = bb.int
            val ceilingCount = bb.int
            val platformCount = bb.int
            require(colliderCount in 1..256 && ceilingCount in 1..32 && platformCount in 1..32)
            val colliders = List(colliderCount) {
                val name = readString()
                val x = bb.float
                val z = bb.float
                val hx = bb.float
                val hz = bb.float
                val yaw = bb.float
                val material = bb.get().toInt()
                require(x.isFinite() && z.isFinite() && yaw.isFinite() && hx > 0f && hz > 0f && material in 0..3)
                TerminalMeshCollider(name, x, z, hx, hz, yaw, material)
            }
            require(layouts.put(terminalId, TerminalMeshLayout(prefix, colliders, readPolygons(ceilingCount),
                readPolygons(platformCount))) == null)
        }
        require(!bb.hasRemaining())
        return layouts
    }

    private fun readOptionalLod(bb: ByteBuffer): SceneryMeshLod? {
        if (bb.remaining() < 8) throw EOFException("Truncated KBS1 optional LOD header")
        val vCount = bb.int
        val iCount = bb.int
        if (vCount == 0 && iCount == 0) return null
        require(vCount in 1..MAX_VERTS && iCount in 3..MAX_INDICES && iCount % 3 == 0) {
            "Invalid optional KBS1 LOD counts: v=$vCount i=$iCount"
        }
        return readLodPayload(bb, vCount, iCount)
    }

    private fun readLod(bb: ByteBuffer): SceneryMeshLod {
        if (bb.remaining() < 8) throw EOFException("Truncated KBS1 LOD0 header")
        val vCount = bb.int
        val iCount = bb.int
        require(vCount in 1..MAX_VERTS && iCount in 3..MAX_INDICES && iCount % 3 == 0) {
            "Invalid KBS1 LOD0 counts: v=$vCount i=$iCount"
        }
        return readLodPayload(bb, vCount, iCount)
    }

    private fun readLodPayload(bb: ByteBuffer, vCount: Int, iCount: Int): SceneryMeshLod {
        val requiredBytes = vCount.toLong() * FLOATS_PER_VERT * 4L + iCount.toLong() * 2L
        if (bb.remaining().toLong() < requiredBytes) {
            throw EOFException("Truncated KBS1 LOD payload: need $requiredBytes, have ${bb.remaining()}")
        }
        val verts = FastAssetReader.readFloatArrayBulk(bb, vCount * FLOATS_PER_VERT)
        val indices = FastAssetReader.readShortArrayBulk(bb, iCount)
        for (idx in indices) {
            val uIdx = idx.toInt() and 0xFFFF
            require(uIdx < vCount) { "KBS1 index out of bounds: $uIdx >= $vCount" }
        }
        for (i in verts.indices) {
            require(verts[i].isFinite()) { "Non-finite KBS1 vertex float at $i" }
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
