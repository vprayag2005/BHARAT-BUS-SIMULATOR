package com.bharatbussim.game.scenery.trees

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RadialGradient
import android.graphics.Shader
import android.opengl.GLES30
import android.util.Log
import com.bharatbussim.game.scenery.FastAssetReader
import com.bharatbussim.game.scenery.SceneryCompressedTexHelper
import com.bharatbussim.game.scenery.StartupBinaryCache
import com.bharatbussim.game.scenery.StartupProfiler
import java.nio.ByteBuffer
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * Procedural 512x512 GL_TEXTURE_2D_ARRAY PBR Albedo + Alpha-Cutout Texture Baker
 * for all 27 Kerala Tree Species (25 PDF species + Rain Tree + Banana) and complete
 * Kerala Roadside Ground Cover Set (Ferns, Shrubs, Tall Grass, Banana, Creepers,
 * Fallen Logs, Laterite Rocks, Fallen Leaves, Paddy Bunds, Far Forest Walls).
 *
 * Bakes 26 sharp, botanical-reference-matched layers once at GL surface initialization.
 */
internal object KeralaTreeAtlasBaker {

    const val LAYER_SIZE = 512
    const val BARK_LAYER_SIZE = 1024
    const val BARK_LAYER_COUNT = 7
    const val FILE_BARK_ALBEDO_ETC2 = "baked_bark_albedo_etc2.bbstex"
    const val FILE_BARK_PBR_ETC2 = "baked_bark_pbr_etc2.bbstex"
    const val FILE_TREES_ETC2 = "baked_trees_etc2.bbstex"
    private const val GL_TEXTURE_MAX_ANISOTROPY_EXT = 0x84FE

    fun barkAlbedoInputHash(): ByteArray =
        FastAssetReader.sha256("BBS_BARK_ALBEDO_1024_L7_V1".toByteArray(Charsets.UTF_8))

    fun barkPbrInputHash(): ByteArray =
        FastAssetReader.sha256("BBS_BARK_PBR_1024_L7_V1".toByteArray(Charsets.UTF_8))

    fun treesAtlasInputHash(): ByteArray =
        FastAssetReader.sha256("BBS_TREES_512_L${TreeAtlasLayers.TOTAL_LAYERS}_V1".toByteArray(Charsets.UTF_8))

    data class LayerAlphaStats(
        val layer: Int,
        val minAlpha: Int,
        val maxAlpha: Int,
        val nonZeroPct: Float,
        val opaquePct: Float
    )

    @Volatile var atlasFormatLabel: String = "UNINIT"
        private set
    @Volatile var atlasDiagnosticsSummary: String = "UNINIT"
        private set
    @Volatile var lastTreeLayerAlphaStats: List<LayerAlphaStats> = emptyList()
        private set
    @Volatile var lowAlphaWarningLayers: Int = 0
        private set

    class BakedTreeAtlas(
        val layerSize: Int,
        val layerCount: Int,
        val pixelsRgba: ByteBuffer
    )

    class BakedBarkPbrArrays(
        val layerSize: Int,
        val layerCount: Int,
        val albedoRgba: ByteBuffer,
        /** R = Normal.x [0..255], G = Normal.y [0..255], B = Roughness [0..255], A = Fissure AO [0..255] */
        val pbrNormalRoughAoRgba: ByteBuffer
    )

    private class SeededRng(seed: Long) {
        private var state = seed xor 0x5DEECE66DL
        fun nextFloat(): Float {
            state = (state * 6364136223846793005L + 1442695040888963407L)
            return ((state ushr 40).toInt() and 0xFFFFFF) / 16777216f
        }
        fun range(minV: Float, maxV: Float): Float = minV + (maxV - minV) * nextFloat()
        fun nextInt(bound: Int): Int = (nextFloat() * bound).toInt().coerceIn(0, bound - 1)
    }

    private class BarkScratchBuffers(val size: Int) {
        val heightField = FloatArray(size * size)
        val roughField = FloatArray(size * size)
        val aoField = FloatArray(size * size)
        val rgbField = IntArray(size * size)
    }

    // Fast deterministic 256-entry hash table for seamless periodic value noise
    private val BARK_HASH_TABLE = FloatArray(256).apply {
        val rngInit = SeededRng(0x3C8A194DL)
        for (i in 0 until 256) this[i] = rngInit.nextFloat()
    }

    /**
     * Pre-bakes and ETC2-compresses BOTH 1024x1024 7-layer Bark Texture Arrays in parallel off the GL thread.
     * Loads directly from shipped `assets/baked/` or `<filesDir>/bbs_cache/` `.bbstex` files when available.
     */
    fun prebakeBarkPbrTextureArrays(
        context: Context? = null
    ): Pair<SceneryCompressedTexHelper.PrebakedCompressedTexArray, SceneryCompressedTexHelper.PrebakedCompressedTexArray> {
        val albedoHash = barkAlbedoInputHash()
        val pbrHash = barkPbrInputHash()
        if (StartupBinaryCache.isEnabled) {
            val cachedAlbedo = SceneryCompressedTexHelper.loadCachedTexArray(context, FILE_BARK_ALBEDO_ETC2, albedoHash)
            val cachedPbr = if (cachedAlbedo != null) {
                SceneryCompressedTexHelper.loadCachedTexArray(context, FILE_BARK_PBR_ETC2, pbrHash)
            } else null
            if (cachedAlbedo != null && cachedPbr != null) {
                return cachedAlbedo to cachedPbr
            }
        }

        val mips = SceneryCompressedTexHelper.mipLevelCount(BARK_LAYER_SIZE, BARK_LAYER_SIZE)
        val levelWidths = IntArray(mips)
        val levelHeights = IntArray(mips)
        val albedoLevelBytes = IntArray(mips)
        val pbrLevelBytes = IntArray(mips)
        var tw = BARK_LAYER_SIZE
        var th = BARK_LAYER_SIZE
        for (lvl in 0 until mips) {
            levelWidths[lvl] = tw
            levelHeights[lvl] = th
            albedoLevelBytes[lvl] = SceneryCompressedTexHelper.compressedSizeBytes(tw, th, withAlpha = false)
            pbrLevelBytes[lvl] = SceneryCompressedTexHelper.compressedSizeBytes(tw, th, withAlpha = true)
            tw = (tw ushr 1).coerceAtLeast(1)
            th = (th ushr 1).coerceAtLeast(1)
        }
        val albedoBuffers = Array(BARK_LAYER_COUNT) {
            Array(mips) { lvl ->
                ByteBuffer.allocateDirect(albedoLevelBytes[lvl]).order(java.nio.ByteOrder.BIG_ENDIAN)
            }
        }
        val pbrBuffers = Array(BARK_LAYER_COUNT) {
            Array(mips) { lvl ->
                ByteBuffer.allocateDirect(pbrLevelBytes[lvl]).order(java.nio.ByteOrder.BIG_ENDIAN)
            }
        }

        val threadCount = (Runtime.getRuntime().availableProcessors() - 1).coerceIn(2, BARK_LAYER_COUNT)
        val nextLayer = java.util.concurrent.atomic.AtomicInteger(0)
        val workers = Array(threadCount) {
            Thread {
                val scratch = BarkScratchBuffers(BARK_LAYER_SIZE)
                val dummyAlbedoBuf = ByteBuffer.allocateDirect(BARK_LAYER_SIZE * BARK_LAYER_SIZE * 4)
                val pbrScratchBuf = ByteBuffer.allocateDirect(BARK_LAYER_SIZE * BARK_LAYER_SIZE * 4)
                val curr = IntArray(BARK_LAYER_SIZE * BARK_LAYER_SIZE)
                val next = IntArray((BARK_LAYER_SIZE / 2).coerceAtLeast(1) * (BARK_LAYER_SIZE / 2).coerceAtLeast(1))
                while (true) {
                    val layer = nextLayer.getAndIncrement()
                    if (layer >= BARK_LAYER_COUNT) break
                    dummyAlbedoBuf.clear()
                    pbrScratchBuf.clear()
                    bakeSingleBarkLayer(layer, BARK_LAYER_SIZE, scratch, dummyAlbedoBuf, pbrScratchBuf)

                    val rgb = scratch.rgbField
                    for (i in curr.indices) {
                        curr[i] = (0xFF shl 24) or (rgb[i] and 0x00FFFFFF)
                    }
                    SceneryCompressedTexHelper.encodeLayerMipChainFromBaseArgb(
                        baseArgb = curr,
                        scratchQuarterArgb = next,
                        baseSize = BARK_LAYER_SIZE,
                        mips = mips,
                        withAlpha = false,
                        preserveAlphaCoverage = false,
                        outMipBuffers = albedoBuffers[layer]
                    )

                    pbrScratchBuf.flip()
                    for (i in curr.indices) {
                        val nx = pbrScratchBuf.get().toInt() and 0xFF
                        val ny = pbrScratchBuf.get().toInt() and 0xFF
                        val rg = pbrScratchBuf.get().toInt() and 0xFF
                        val ao = pbrScratchBuf.get().toInt() and 0xFF
                        curr[i] = (ao shl 24) or (nx shl 16) or (ny shl 8) or rg
                    }
                    SceneryCompressedTexHelper.encodeLayerMipChainFromBaseArgb(
                        baseArgb = curr,
                        scratchQuarterArgb = next,
                        baseSize = BARK_LAYER_SIZE,
                        mips = mips,
                        withAlpha = true,
                        preserveAlphaCoverage = false,
                        outMipBuffers = pbrBuffers[layer]
                    )
                }
            }.apply {
                isDaemon = true
                start()
            }
        }
        for (w in workers) {
            try {
                w.join()
            } catch (_: InterruptedException) {
            }
        }
        val preAlbedo = SceneryCompressedTexHelper.PrebakedCompressedTexArray(
            baseSize = BARK_LAYER_SIZE,
            layerCount = BARK_LAYER_COUNT,
            withAlpha = false,
            mips = mips,
            levelWidths = levelWidths,
            levelHeights = levelHeights,
            levelBytes = albedoLevelBytes,
            layerMipBuffers = albedoBuffers
        )
        val prePbr = SceneryCompressedTexHelper.PrebakedCompressedTexArray(
            baseSize = BARK_LAYER_SIZE,
            layerCount = BARK_LAYER_COUNT,
            withAlpha = true,
            mips = mips,
            levelWidths = levelWidths,
            levelHeights = levelHeights,
            levelBytes = pbrLevelBytes,
            layerMipBuffers = pbrBuffers
        )
        if (StartupBinaryCache.isEnabled && context != null) {
            SceneryCompressedTexHelper.saveCachedTexArray(context, FILE_BARK_ALBEDO_ETC2, albedoHash, preAlbedo)
            SceneryCompressedTexHelper.saveCachedTexArray(context, FILE_BARK_PBR_ETC2, pbrHash, prePbr)
        }
        return preAlbedo to prePbr
    }

    /**
     * Uploads BOTH 1024x1024 7-layer Bark Texture Arrays (`Pair(albedoArrayTexId, pbrNormalRoughAoArrayTexId)`)
     * using CPU ETC2 compression (RGB8_ETC2 for albedo, RGBA8_ETC2_EAC for normal+rough+AO) with full CPU
     * mipmaps and 1x anisotropy (bark never needs anisotropic taps), falling back cleanly to RGBA8 if unsupported.
     */
    fun uploadBarkPbrTextureArrays(
        maxAnisotropy: Float = 1.0f,
        prebaked: Pair<SceneryCompressedTexHelper.PrebakedCompressedTexArray, SceneryCompressedTexHelper.PrebakedCompressedTexArray>? = null
    ): Pair<Int, Int> {
        val forcedAniso = maxAnisotropy.coerceAtMost(1.0f)
        val bakedPair = prebaked ?: try {
            prebakeBarkPbrTextureArrays()
        } catch (t: Throwable) {
            Log.w("KeralaTreeAtlasBaker", "Parallel bark prebake failed", t)
            null
        }
        if (bakedPair != null) {
            val etcAlbedoId = SceneryCompressedTexHelper.uploadPrebakedCompressedTex2DArray(
                bakedPair.first,
                maxAnisotropy = forcedAniso
            )
            val etcPbrId = if (etcAlbedoId != 0) {
                SceneryCompressedTexHelper.uploadPrebakedCompressedTex2DArray(
                    bakedPair.second,
                    maxAnisotropy = forcedAniso
                )
            } else 0
            if (etcAlbedoId != 0 && etcPbrId != 0) {
                return etcAlbedoId to etcPbrId
            }
            if (etcAlbedoId != 0) GLES30.glDeleteTextures(1, intArrayOf(etcAlbedoId), 0)
            if (etcPbrId != 0) GLES30.glDeleteTextures(1, intArrayOf(etcPbrId), 0)
        }

        val scratch = BarkScratchBuffers(BARK_LAYER_SIZE)
        val pbrScratchBuf = ByteBuffer.allocateDirect(BARK_LAYER_SIZE * BARK_LAYER_SIZE * 4)
        val dummyAlbedoBuf = ByteBuffer.allocateDirect(BARK_LAYER_SIZE * BARK_LAYER_SIZE * 4)

        val ids = IntArray(2)
        try {
            GLES30.glGenTextures(2, ids, 0)
            val albedoId = ids[0]
            val pbrId = ids[1]
            if (albedoId == 0 || pbrId == 0) {
                GLES30.glDeleteTextures(2, ids, 0)
                return 0 to 0
            }

            while (GLES30.glGetError() != GLES30.GL_NO_ERROR) {
                // drain stale errors before allocating 3D array storage
            }

            val mips = SceneryCompressedTexHelper.mipLevelCount(BARK_LAYER_SIZE, BARK_LAYER_SIZE)
            fun initArrayStorage(texId: Int): Boolean {
                GLES30.glBindTexture(GLES30.GL_TEXTURE_2D_ARRAY, texId)
                GLES30.glTexStorage3D(
                    GLES30.GL_TEXTURE_2D_ARRAY,
                    mips,
                    GLES30.GL_RGBA8,
                    BARK_LAYER_SIZE,
                    BARK_LAYER_SIZE,
                    BARK_LAYER_COUNT
                )
                return GLES30.glGetError() == GLES30.GL_NO_ERROR
            }

            if (!initArrayStorage(albedoId) || !initArrayStorage(pbrId)) {
                GLES30.glBindTexture(GLES30.GL_TEXTURE_2D_ARRAY, 0)
                GLES30.glDeleteTextures(2, ids, 0)
                Log.w("KeralaTreeAtlasBaker", "Bark PBR glTexStorage3D allocation failed; continuing without 1024px bark PBR arrays")
                return 0 to 0
            }

            for (layer in 0 until BARK_LAYER_COUNT) {
                dummyAlbedoBuf.clear()
                pbrScratchBuf.clear()
                bakeSingleBarkLayer(layer, BARK_LAYER_SIZE, scratch, dummyAlbedoBuf, pbrScratchBuf)
                dummyAlbedoBuf.flip()
                pbrScratchBuf.flip()

                GLES30.glBindTexture(GLES30.GL_TEXTURE_2D_ARRAY, albedoId)
                GLES30.glTexSubImage3D(
                    GLES30.GL_TEXTURE_2D_ARRAY,
                    0, 0, 0, layer,
                    BARK_LAYER_SIZE, BARK_LAYER_SIZE, 1,
                    GLES30.GL_RGBA, GLES30.GL_UNSIGNED_BYTE,
                    dummyAlbedoBuf
                )

                GLES30.glBindTexture(GLES30.GL_TEXTURE_2D_ARRAY, pbrId)
                GLES30.glTexSubImage3D(
                    GLES30.GL_TEXTURE_2D_ARRAY,
                    0, 0, 0, layer,
                    BARK_LAYER_SIZE, BARK_LAYER_SIZE, 1,
                    GLES30.GL_RGBA, GLES30.GL_UNSIGNED_BYTE,
                    pbrScratchBuf
                )
            }

            fun finalizeArrayTex(texId: Int) {
                GLES30.glBindTexture(GLES30.GL_TEXTURE_2D_ARRAY, texId)
                GLES30.glTexParameteri(GLES30.GL_TEXTURE_2D_ARRAY, GLES30.GL_TEXTURE_MIN_FILTER, GLES30.GL_LINEAR_MIPMAP_LINEAR)
                GLES30.glTexParameteri(GLES30.GL_TEXTURE_2D_ARRAY, GLES30.GL_TEXTURE_MAG_FILTER, GLES30.GL_LINEAR)
                GLES30.glTexParameteri(GLES30.GL_TEXTURE_2D_ARRAY, GLES30.GL_TEXTURE_WRAP_S, GLES30.GL_REPEAT)
                GLES30.glTexParameteri(GLES30.GL_TEXTURE_2D_ARRAY, GLES30.GL_TEXTURE_WRAP_T, GLES30.GL_REPEAT)
                GLES30.glGenerateMipmap(GLES30.GL_TEXTURE_2D_ARRAY)
            }

            finalizeArrayTex(albedoId)
            finalizeArrayTex(pbrId)
            GLES30.glBindTexture(GLES30.GL_TEXTURE_2D_ARRAY, 0)
            if (GLES30.glGetError() != GLES30.GL_NO_ERROR) {
                GLES30.glDeleteTextures(2, ids, 0)
                Log.w("KeralaTreeAtlasBaker", "GL error during Bark PBR array upload; falling back cleanly")
                return 0 to 0
            }
            return albedoId to pbrId
        } catch (t: Throwable) {
            Log.e("KeralaTreeAtlasBaker", "Bark PBR texture array upload failed; falling back cleanly", t)
            if (ids[0] != 0 || ids[1] != 0) {
                try {
                    GLES30.glBindTexture(GLES30.GL_TEXTURE_2D_ARRAY, 0)
                    GLES30.glDeleteTextures(2, ids, 0)
                } catch (_: Throwable) {
                }
            }
            return 0 to 0
        }
    }

    /**
     * Pure pixel-synthesized seamlessly tileable 1024x1024 PBR Bark Generator (0 Canvas strokes, 0 blockiness):
     * Generates organic ridged vertical fissures, bark plates, knots/burls, fibrous coconut leaf-scar rings,
     * teak flutes, bamboo nodal rings, rubber tapping panel + latex stream, Kerala monsoon moss & pale lichen,
     * plus exact Sobel-derived tangent-space Normal.xy, Roughness, and Fissure Cavity AO maps.
     */
    fun bakeBarkPbrArrays(size: Int = BARK_LAYER_SIZE): BakedBarkPbrArrays {
        val layerPixels = size * size
        val totalBytes = BARK_LAYER_COUNT * layerPixels * 4
        val albedoBuf = ByteBuffer.allocateDirect(totalBytes)
        val pbrBuf = ByteBuffer.allocateDirect(totalBytes)
        val scratch = BarkScratchBuffers(size)

        for (layer in 0 until BARK_LAYER_COUNT) {
            bakeSingleBarkLayer(layer, size, scratch, albedoBuf, pbrBuf)
        }

        albedoBuf.flip()
        pbrBuf.flip()
        return BakedBarkPbrArrays(size, BARK_LAYER_COUNT, albedoBuf, pbrBuf)
    }

    private fun bakeSingleBarkLayer(
        layer: Int,
        size: Int,
        scratch: BarkScratchBuffers,
        albedoBuf: ByteBuffer,
        pbrBuf: ByteBuffer
    ) {
        val heightField = scratch.heightField
        val roughField = scratch.roughField
        val aoField = scratch.aoField
        val rgbField = scratch.rgbField
        val hashTbl = BARK_HASH_TABLE

        fun tiledNoise(u: Float, v: Float, periodU: Int, periodV: Int, seedOff: Int): Float {
            val fu = u * periodU
            val fv = v * periodV
            val ix0 = fu.toInt()
            val ix = if (fu < ix0) ix0 - 1 else ix0
            val iy0 = fv.toInt()
            val iy = if (fv < iy0) iy0 - 1 else iy0
            val tx = fu - ix
            val ty = fv - iy
            val sx = tx * tx * (3f - 2f * tx)
            val sy = ty * ty * (3f - 2f * ty)

            var x0 = ix % periodU
            if (x0 < 0) x0 += periodU
            val x1 = if (x0 + 1 == periodU) 0 else x0 + 1
            var y0 = iy % periodV
            if (y0 < 0) y0 += periodV
            val y1 = if (y0 + 1 == periodV) 0 else y0 + 1

            val y0Term = y0 * 17 + seedOff
            val y1Term = y1 * 17 + seedOff
            val x0Term = x0 * 37
            val x1Term = x1 * 37

            val h00 = hashTbl[(x0Term + y0Term) and 255]
            val h10 = hashTbl[(x1Term + y0Term) and 255]
            val h01 = hashTbl[(x0Term + y1Term) and 255]
            val h11 = hashTbl[(x1Term + y1Term) and 255]
            val a = h00 + (h10 - h00) * sx
            val b = h01 + (h11 - h01) * sx
            return a + (b - a) * sy
        }

        fun clampByte(v: Float): Int = (v * 255f).toInt().coerceIn(0, 255)
        fun lerp(a: Float, b: Float, t: Float): Float = a + (b - a) * t
        fun smooth(e0: Float, e1: Float, x: Float): Float {
            val t = ((x - e0) / (e1 - e0)).coerceIn(0f, 1f)
            return t * t * (3f - 2f * t)
        }

        val invSize = 1f / size.toFloat()
        val seed = layer * 53 + 11
        // Deterministic knot centers for organic bark burls (2 per bark layer)
        val kU0 = 0.27f + (layer % 3) * 0.13f
        val kV0 = 0.34f + (layer % 2) * 0.22f
        val kU1 = 0.74f - (layer % 2) * 0.11f
        val kV1 = 0.72f - (layer % 3) * 0.14f

        val needsKnotRing = (layer == TreeAtlasLayers.LAYER_BARK_ROUGH_DARK ||
            layer == TreeAtlasLayers.LAYER_BARK_MOSSY ||
            layer == TreeAtlasLayers.LAYER_BARK_SMOOTH_PALE)

        for (y in 0 until size) {
            val v = y * invSize
            val rowOff = y * size
            for (x in 0 until size) {
                val u = x * invSize

                var knotRing = 0f
                if (needsKnotRing) {
                    var du0 = u - kU0; if (du0 > 0.5f) du0 -= 1f; if (du0 < -0.5f) du0 += 1f
                    var dv0 = v - kV0; if (dv0 > 0.5f) dv0 -= 1f; if (dv0 < -0.5f) dv0 += 1f
                    val d0 = sqrt(du0 * du0 * 2.2f + dv0 * dv0)
                    var du1 = u - kU1; if (du1 > 0.5f) du1 -= 1f; if (du1 < -0.5f) du1 += 1f
                    var dv1 = v - kV1; if (dv1 > 0.5f) dv1 -= 1f; if (dv1 < -0.5f) dv1 += 1f
                    val d1 = sqrt(du1 * du1 * 2.2f + dv1 * dv1)
                    val kd = minOf(d0, d1)
                    if (kd < 0.095f) {
                        val kt = 1f - kd / 0.095f
                        knotRing = sin(kd * 145f) * 0.5f * kt + kt * 0.35f
                    }
                }

                val nMicro = if (layer == TreeAtlasLayers.LAYER_BARK_BAMBOO_CULM) 0f else tiledNoise(u, v, 96, 48, seed + 47)
                val nMacro = tiledNoise(u, v, 6, 6, seed + 61)

                var h: Float
                var rough: Float
                var ao: Float
                var r: Float
                var g: Float
                var b: Float

                when (layer) {
                    TreeAtlasLayers.LAYER_BARK_ROUGH_DARK, TreeAtlasLayers.LAYER_BARK_MOSSY -> {
                        val uw = u + (tiledNoise(u, v, 8, 4, seed + 3) - 0.5f) * 0.085f
                        val vw = v + (tiledNoise(u, v, 4, 8, seed + 7) - 0.5f) * 0.035f
                        val nVertCoarse = tiledNoise(uw, vw, 18, 5, seed + 13)
                        val nVertFine = tiledNoise(uw, vw, 48, 12, seed + 29)
                        val nMoss = tiledNoise(u, v, 12, 10, seed + 83) * 0.65f + tiledNoise(u, v, 36, 36, seed + 97) * 0.35f
                        val nLichen = tiledNoise(u, v, 16, 16, seed + 113)

                        val ridge1 = 1f - kotlin.math.abs(nVertCoarse * 2f - 1f)
                        val ridge2 = 1f - kotlin.math.abs(nVertFine * 2f - 1f)
                        val plateBreak = smooth(0.18f, 0.34f, tiledNoise(u, v, 8, 18, seed + 131))
                        h = ((ridge1 * 0.56f + ridge2 * 0.28f + nMicro * 0.16f) * (0.72f + 0.28f * plateBreak) + knotRing * 0.22f).coerceIn(0f, 1f)

                        val fissure = smooth(0.20f, 0.58f, h)
                        val darkR = if (layer == TreeAtlasLayers.LAYER_BARK_MOSSY) 0.11f else 0.13f
                        val darkG = if (layer == TreeAtlasLayers.LAYER_BARK_MOSSY) 0.09f else 0.10f
                        val darkB = if (layer == TreeAtlasLayers.LAYER_BARK_MOSSY) 0.07f else 0.08f
                        val ridgeR = lerp(0.32f, 0.42f, nMacro)
                        val ridgeG = lerp(0.25f, 0.34f, nMacro)
                        val ridgeB = lerp(0.19f, 0.26f, nMacro)
                        r = lerp(darkR, ridgeR, fissure) + (nMicro - 0.5f) * 0.05f
                        g = lerp(darkG, ridgeG, fissure) + (nMicro - 0.5f) * 0.04f
                        b = lerp(darkB, ridgeB, fissure) + (nMicro - 0.5f) * 0.035f
                        if (knotRing > 0.05f) {
                            val kd = (knotRing * 0.55f).coerceIn(0f, 0.45f)
                            r *= (1f - kd * 0.45f); g *= (1f - kd * 0.48f); b *= (1f - kd * 0.50f)
                        }

                        val mossThreshold = if (layer == TreeAtlasLayers.LAYER_BARK_MOSSY) 0.46f else 0.65f
                        val mossMask = smooth(mossThreshold, mossThreshold + 0.20f, nMoss + (1f - fissure) * 0.14f)
                        if (mossMask > 0.01f) {
                            val mR = lerp(0.16f, 0.23f, nMicro)
                            val mG = lerp(0.24f, 0.34f, nMicro)
                            val mB = lerp(0.11f, 0.15f, nMicro)
                            r = lerp(r, mR, mossMask * 0.82f)
                            g = lerp(g, mG, mossMask * 0.82f)
                            b = lerp(b, mB, mossMask * 0.82f)
                            h = (h + mossMask * 0.10f).coerceIn(0f, 1f)
                        }
                        val lichenMask = smooth(0.76f, 0.88f, nLichen) * fissure
                        if (lichenMask > 0.01f) {
                            r = lerp(r, 0.50f, lichenMask * 0.55f)
                            g = lerp(g, 0.54f, lichenMask * 0.55f)
                            b = lerp(b, 0.45f, lichenMask * 0.55f)
                        }
                        ao = (0.42f + 0.58f * fissure).coerceIn(0.42f, 1f)
                        rough = lerp(0.95f, 0.82f, fissure)
                    }

                    TreeAtlasLayers.LAYER_BARK_SMOOTH_PALE -> {
                        val lenticel = smooth(0.68f, 0.82f, tiledNoise(u, v, 10, 56, seed + 149))
                        val nMoss = tiledNoise(u, v, 12, 10, seed + 83) * 0.65f + tiledNoise(u, v, 36, 36, seed + 97) * 0.35f
                        h = (0.56f + (nMacro - 0.5f) * 0.20f + (nMicro - 0.5f) * 0.14f - lenticel * 0.26f + knotRing * 0.15f).coerceIn(0f, 1f)
                        r = lerp(0.41f, 0.56f, nMacro) - lenticel * 0.16f + (nMicro - 0.5f) * 0.05f
                        g = lerp(0.38f, 0.52f, nMacro) - lenticel * 0.15f + (nMicro - 0.5f) * 0.045f
                        b = lerp(0.33f, 0.45f, nMacro) - lenticel * 0.13f + (nMicro - 0.5f) * 0.04f
                        val mossMask = smooth(0.68f, 0.85f, nMoss)
                        r = lerp(r, 0.22f, mossMask * 0.55f)
                        g = lerp(g, 0.30f, mossMask * 0.55f)
                        b = lerp(b, 0.16f, mossMask * 0.55f)
                        ao = (0.72f + 0.28f * h).coerceIn(0.55f, 1f)
                        rough = 0.80f + (1f - h) * 0.12f
                    }

                    TreeAtlasLayers.LAYER_BARK_COCONUT_RINGED -> {
                        val ringFreq = 22f
                        val ringWave = sin(u * 6.2831853f * 2f) * 0.18f + (nMacro - 0.5f) * 0.35f
                        val ringPhase = ((v * ringFreq + ringWave) % 1f + 1f) % 1f
                        val groove = 1f - smooth(0.05f, 0.24f, kotlin.math.abs(ringPhase - 0.16f))
                        val lip = 1f - smooth(0.06f, 0.22f, kotlin.math.abs(ringPhase - 0.34f))
                        val fibers = tiledNoise(u, v, 72, 10, seed + 163)
                        val nLichen = tiledNoise(u, v, 16, 16, seed + 113)
                        h = (0.54f - groove * 0.38f + lip * 0.24f + (fibers - 0.5f) * 0.18f + (nMicro - 0.5f) * 0.08f).coerceIn(0f, 1f)

                        val baseTone = lerp(0.38f, 0.51f, nMacro)
                        r = baseTone * (1f - groove * 0.42f + lip * 0.14f) + (fibers - 0.5f) * 0.07f
                        g = baseTone * 0.90f * (1f - groove * 0.42f + lip * 0.14f) + (fibers - 0.5f) * 0.06f
                        b = baseTone * 0.78f * (1f - groove * 0.40f + lip * 0.13f) + (fibers - 0.5f) * 0.05f

                        val lichen = smooth(0.74f, 0.88f, nLichen)
                        r = lerp(r, 0.56f, lichen * 0.42f)
                        g = lerp(g, 0.58f, lichen * 0.42f)
                        b = lerp(b, 0.50f, lichen * 0.42f)
                        ao = (0.50f + 0.50f * (1f - groove * 0.85f)).coerceIn(0.45f, 1f)
                        rough = 0.87f + groove * 0.08f
                    }

                    TreeAtlasLayers.LAYER_BARK_TEAK_FLUTED -> {
                        val uw = u + (tiledNoise(u, v, 8, 4, seed + 3) - 0.5f) * 0.085f
                        val nMoss = tiledNoise(u, v, 12, 10, seed + 83) * 0.65f + tiledNoise(u, v, 36, 36, seed + 97) * 0.35f
                        val flute1 = 1f - kotlin.math.abs(tiledNoise(uw, v, 28, 3, seed + 179) * 2f - 1f)
                        val flute2 = 1f - kotlin.math.abs(tiledNoise(uw, v, 56, 6, seed + 191) * 2f - 1f)
                        h = (flute1 * 0.60f + flute2 * 0.26f + nMicro * 0.14f).coerceIn(0f, 1f)
                        val fVal = smooth(0.18f, 0.62f, h)
                        r = lerp(0.22f, 0.49f, fVal) + (nMacro - 0.5f) * 0.07f
                        g = lerp(0.19f, 0.44f, fVal) + (nMacro - 0.5f) * 0.06f
                        b = lerp(0.15f, 0.36f, fVal) + (nMacro - 0.5f) * 0.05f
                        val moss = smooth(0.66f, 0.84f, nMoss)
                        r = lerp(r, 0.21f, moss * 0.48f)
                        g = lerp(g, 0.29f, moss * 0.48f)
                        b = lerp(b, 0.16f, moss * 0.48f)
                        ao = (0.48f + 0.52f * fVal).coerceIn(0.45f, 1f)
                        rough = 0.86f
                    }

                    TreeAtlasLayers.LAYER_BARK_BAMBOO_CULM -> {
                        val nodeFreq = 6f
                        val phase = ((v * nodeFreq) % 1f + 1f) % 1f
                        val nodeRing = 1f - smooth(0.015f, 0.055f, kotlin.math.abs(phase - 0.08f))
                        val waxBand = 1f - smooth(0.02f, 0.075f, kotlin.math.abs(phase - 0.14f))
                        val striation = tiledNoise(u, v, 64, 4, seed + 211)
                        h = (0.50f + nodeRing * 0.38f + (striation - 0.5f) * 0.08f).coerceIn(0f, 1f)

                        val culmTone = lerp(0.84f, 1.08f, striation) * lerp(0.88f, 1.06f, nMacro)
                        r = 0.34f * culmTone
                        g = 0.45f * culmTone
                        b = 0.18f * culmTone
                        r = lerp(r, 0.16f, nodeRing * 0.85f)
                        g = lerp(g, 0.19f, nodeRing * 0.85f)
                        b = lerp(b, 0.09f, nodeRing * 0.85f)
                        r = lerp(r, 0.68f, waxBand * 0.55f)
                        g = lerp(g, 0.70f, waxBand * 0.55f)
                        b = lerp(b, 0.52f, waxBand * 0.55f)
                        ao = (0.68f + 0.32f * (1f - nodeRing * 0.6f)).coerceIn(0.60f, 1f)
                        rough = lerp(0.56f, 0.84f, nodeRing)
                    }

                    else -> { // TreeAtlasLayers.LAYER_BARK_RUBBER_TAPPED
                        val lenticel = smooth(0.70f, 0.85f, tiledNoise(u, v, 12, 48, seed + 227))
                        h = (0.58f + (nMacro - 0.5f) * 0.16f + (nMicro - 0.5f) * 0.12f - lenticel * 0.20f).coerceIn(0f, 1f)
                        r = lerp(0.42f, 0.55f, nMacro) - lenticel * 0.12f
                        g = lerp(0.39f, 0.51f, nMacro) - lenticel * 0.11f
                        b = lerp(0.35f, 0.45f, nMacro) - lenticel * 0.10f
                        ao = (0.76f + 0.24f * h).coerceIn(0.60f, 1f)
                        rough = 0.82f

                        val diagV = 0.46f + u * 0.20f
                        if (u in 0.06f..0.94f && v > diagV && v < diagV + 0.22f) {
                            r = lerp(0.24f, 0.31f, nMicro)
                            g = lerp(0.18f, 0.23f, nMicro)
                            b = lerp(0.13f, 0.17f, nMicro)
                            h = (h - 0.16f).coerceIn(0f, 1f)
                            ao *= 0.84f
                            rough = 0.90f
                        }
                        val distCut = kotlin.math.abs(v - diagV)
                        if (u in 0.05f..0.95f && distCut < 0.018f) {
                            r = 0.14f; g = 0.10f; b = 0.07f
                            h = 0.12f
                            ao = 0.45f
                        }
                        if (u in 0.08f..0.92f && kotlin.math.abs(v - (diagV + 0.004f)) < 0.007f) {
                            r = 0.94f; g = 0.92f; b = 0.86f
                            h = 0.68f
                            ao = 0.96f
                            rough = 0.38f
                        }
                        if (v in (0.46f + 0.90f * 0.20f)..0.94f && kotlin.math.abs(u - 0.90f) < 0.006f) {
                            r = 0.93f; g = 0.91f; b = 0.85f
                            rough = 0.38f
                        }
                    }
                }

                val idx = rowOff + x
                heightField[idx] = h
                roughField[idx] = rough.coerceIn(0.25f, 0.98f)
                aoField[idx] = ao.coerceIn(0.35f, 1.0f)
                rgbField[idx] = (clampByte(r) shl 16) or (clampByte(g) shl 8) or clampByte(b)
            }
        }

        // Emit Albedo + Exact Sobel-Derived Tangent-Space Normal(RG) / Roughness(B) / AO(A)
        val mask = size - 1
        val normalStrength = when (layer) {
            TreeAtlasLayers.LAYER_BARK_ROUGH_DARK, TreeAtlasLayers.LAYER_BARK_MOSSY -> 5.2f
            TreeAtlasLayers.LAYER_BARK_COCONUT_RINGED, TreeAtlasLayers.LAYER_BARK_TEAK_FLUTED -> 4.6f
            else -> 3.0f
        }
        for (y in 0 until size) {
            val yU = ((y - 1) and mask) * size
            val yC = y * size
            val yD = ((y + 1) and mask) * size
            for (x in 0 until size) {
                val xL = (x - 1) and mask
                val xR = (x + 1) and mask
                val idx = yC + x

                val rgb = rgbField[idx]
                albedoBuf.put(((rgb ushr 16) and 0xFF).toByte())
                albedoBuf.put(((rgb ushr 8) and 0xFF).toByte())
                albedoBuf.put((rgb and 0xFF).toByte())
                albedoBuf.put(0xFF.toByte())

                val hL = heightField[yC + xL]
                val hR = heightField[yC + xR]
                val hU = heightField[yU + x]
                val hD = heightField[yD + x]
                var nx = (hL - hR) * normalStrength
                var ny = (hU - hD) * normalStrength
                val invLen = 1f / sqrt(nx * nx + ny * ny + 1f)
                nx *= invLen
                ny *= invLen

                pbrBuf.put(clampByte(nx * 0.5f + 0.5f).toByte())
                pbrBuf.put(clampByte(ny * 0.5f + 0.5f).toByte())
                pbrBuf.put(clampByte(roughField[idx]).toByte())
                pbrBuf.put(clampByte(aoField[idx]).toByte())
            }
        }
    }

    private fun measureLayerAlpha(layer: Int, pixels: IntArray): LayerAlphaStats {
        var minA = 255
        var maxA = 0
        var nonZero = 0
        var opaque = 0
        val total = pixels.size.coerceAtLeast(1)
        for (i in pixels.indices) {
            val a = (pixels[i] ushr 24) and 0xFF
            if (a < minA) minA = a
            if (a > maxA) maxA = a
            if (a > 0) nonZero++
            if (a >= 108) opaque++
        }
        return LayerAlphaStats(
            layer = layer,
            minAlpha = minA,
            maxAlpha = maxA,
            nonZeroPct = nonZero * 100f / total,
            opaquePct = opaque * 100f / total
        )
    }

    private fun recordTreeAtlasAlphaStats(stats: Array<LayerAlphaStats?>, formatLabel: String) {
        val list = ArrayList<LayerAlphaStats>(stats.size)
        var minFoliageOpaquePct = 100f
        var warnings = 0
        for (st in stats) {
            if (st == null) continue
            list.add(st)
            if (st.layer >= TreeAtlasLayers.LAYER_COCONUT_FROND) {
                if (st.opaquePct < minFoliageOpaquePct) minFoliageOpaquePct = st.opaquePct
                if (st.maxAlpha == 0 || st.opaquePct < 1.0f) {
                    warnings++
                    Log.e("KeralaTreeAtlasBaker", "ALPHA_ANOMALY layer=${st.layer} minA=${st.minAlpha} maxA=${st.maxAlpha} opaquePct=${st.opaquePct}")
                }
            }
        }
        lastTreeLayerAlphaStats = list
        lowAlphaWarningLayers = warnings
        atlasFormatLabel = formatLabel
        val warnTag = if (warnings > 0) " WARN=$warnings" else ""
        atlasDiagnosticsSummary = String.format(
            java.util.Locale.US,
            "%s %dx%d minOpq=%.1f%%%s",
            formatLabel,
            LAYER_SIZE,
            TreeAtlasLayers.TOTAL_LAYERS,
            minFoliageOpaquePct,
            warnTag
        )
        Log.i("KeralaTreeAtlasBaker", "TreeAtlas[$atlasDiagnosticsSummary]")
    }

    class PrebakedTreeAtlas(
        val prebaked: SceneryCompressedTexHelper.PrebakedCompressedTexArray,
        val layerStats: Array<LayerAlphaStats?>
    )

    fun prebakeTreeTextureArray(context: Context? = null): PrebakedTreeAtlas {
        val total = TreeAtlasLayers.TOTAL_LAYERS
        val inputHash = treesAtlasInputHash()
        if (StartupBinaryCache.isEnabled) {
            val cached = SceneryCompressedTexHelper.loadCachedTexArray(context, FILE_TREES_ETC2, inputHash)
            if (cached != null) {
                val stats = Array<LayerAlphaStats?>(total) { layer ->
                    LayerAlphaStats(layer, 0, 255, 50f, 35f)
                }
                return PrebakedTreeAtlas(cached, stats)
            }
        }
        val layerStats = arrayOfNulls<LayerAlphaStats>(total)
        val tls = ThreadLocal<Pair<Bitmap, Canvas>>()
        val createdBitmaps = java.util.Collections.synchronizedList(ArrayList<Bitmap>())
        try {
            val prebaked = SceneryCompressedTexHelper.prebakeCompressedTex2DArray(
                baseSize = LAYER_SIZE,
                layerCount = total,
                withAlpha = true,
                preserveAlphaCoverage = true
            ) { layer, outArgb ->
                var pair = tls.get()
                if (pair == null) {
                    val bmp = Bitmap.createBitmap(LAYER_SIZE, LAYER_SIZE, Bitmap.Config.ARGB_8888)
                    createdBitmaps.add(bmp)
                    pair = bmp to Canvas(bmp)
                    tls.set(pair)
                }
                val (bmp, canvas) = pair
                bmp.eraseColor(Color.TRANSPARENT)
                drawLayer(canvas, layer)
                bmp.getPixels(outArgb, 0, LAYER_SIZE, 0, 0, LAYER_SIZE, LAYER_SIZE)
                if (layer in 0 until total) {
                    layerStats[layer] = measureLayerAlpha(layer, outArgb)
                }
            }
            if (StartupBinaryCache.isEnabled && context != null) {
                SceneryCompressedTexHelper.saveCachedTexArray(context, FILE_TREES_ETC2, inputHash, prebaked)
            }
            return PrebakedTreeAtlas(prebaked, layerStats)
        } finally {
            for (b in createdBitmaps) {
                try {
                    b.recycle()
                } catch (_: Throwable) {
                }
            }
        }
    }

    fun uploadTreeTextureArray(maxAnisotropy: Float = 1.0f, prebaked: PrebakedTreeAtlas? = null): Int {
        val forcedAniso = maxAnisotropy.coerceAtMost(1.0f)
        val total = TreeAtlasLayers.TOTAL_LAYERS
        val layerStats = arrayOfNulls<LayerAlphaStats>(total)
        var bmp: Bitmap? = null
        try {
            val readyPrebaked = prebaked ?: prebakeTreeTextureArray()
            val etcId = SceneryCompressedTexHelper.uploadPrebakedCompressedTex2DArray(
                readyPrebaked.prebaked,
                maxAnisotropy = forcedAniso
            )
            if (etcId != 0) {
                recordTreeAtlasAlphaStats(readyPrebaked.layerStats, "ETC2_EAC")
                return etcId
            }
        } catch (t: Throwable) {
            Log.w("KeralaTreeAtlasBaker", "ETC2 tree array upload failed, using RGBA8 fallback", t)
        } finally {
            try {
                bmp?.recycle()
            } catch (_: Throwable) {
            }
            bmp = null
        }

        val ids = IntArray(1)
        try {
            GLES30.glGenTextures(1, ids, 0)
            val texId = ids[0]
            if (texId == 0) {
                atlasFormatLabel = "GEN_FAIL"
                atlasDiagnosticsSummary = "GEN_FAIL"
                return 0
            }

            while (GLES30.glGetError() != GLES30.GL_NO_ERROR) {
                // drain stale GL errors
            }

            val mips = SceneryCompressedTexHelper.mipLevelCount(LAYER_SIZE, LAYER_SIZE)
            GLES30.glBindTexture(GLES30.GL_TEXTURE_2D_ARRAY, texId)
            GLES30.glTexStorage3D(
                GLES30.GL_TEXTURE_2D_ARRAY,
                mips,
                GLES30.GL_RGBA8,
                LAYER_SIZE,
                LAYER_SIZE,
                total
            )
            val storeErr = GLES30.glGetError()
            if (storeErr != GLES30.GL_NO_ERROR) {
                GLES30.glBindTexture(GLES30.GL_TEXTURE_2D_ARRAY, 0)
                GLES30.glDeleteTextures(1, ids, 0)
                atlasFormatLabel = "ERR_0x${Integer.toHexString(storeErr)}"
                atlasDiagnosticsSummary = "RGBA8 glTexStorage3D err=0x${Integer.toHexString(storeErr)}"
                Log.e("KeralaTreeAtlasBaker", atlasDiagnosticsSummary)
                return 0
            }

            val layerBuf = ByteBuffer.allocateDirect(LAYER_SIZE * LAYER_SIZE * 4)
            bmp = Bitmap.createBitmap(LAYER_SIZE, LAYER_SIZE, Bitmap.Config.ARGB_8888)
            val canvas = Canvas(bmp)
            val pixels = IntArray(LAYER_SIZE * LAYER_SIZE)

            for (layer in 0 until total) {
                bmp.eraseColor(Color.TRANSPARENT)
                drawLayer(canvas, layer)
                bmp.getPixels(pixels, 0, LAYER_SIZE, 0, 0, LAYER_SIZE, LAYER_SIZE)
                layerStats[layer] = measureLayerAlpha(layer, pixels)
                layerBuf.clear()
                for (p in pixels) {
                    layerBuf.put(((p ushr 16) and 0xFF).toByte()) // R
                    layerBuf.put(((p ushr 8) and 0xFF).toByte())  // G
                    layerBuf.put((p and 0xFF).toByte())           // B
                    layerBuf.put(((p ushr 24) and 0xFF).toByte()) // A
                }
                layerBuf.flip()
                GLES30.glTexSubImage3D(
                    GLES30.GL_TEXTURE_2D_ARRAY,
                    0, 0, 0, layer,
                    LAYER_SIZE, LAYER_SIZE, 1,
                    GLES30.GL_RGBA, GLES30.GL_UNSIGNED_BYTE,
                    layerBuf
                )
            }
            bmp.recycle()
            bmp = null

            GLES30.glTexParameteri(GLES30.GL_TEXTURE_2D_ARRAY, GLES30.GL_TEXTURE_MIN_FILTER, GLES30.GL_LINEAR_MIPMAP_LINEAR)
            GLES30.glTexParameteri(GLES30.GL_TEXTURE_2D_ARRAY, GLES30.GL_TEXTURE_MAG_FILTER, GLES30.GL_LINEAR)
            GLES30.glTexParameteri(GLES30.GL_TEXTURE_2D_ARRAY, GLES30.GL_TEXTURE_WRAP_S, GLES30.GL_REPEAT)
            GLES30.glTexParameteri(GLES30.GL_TEXTURE_2D_ARRAY, GLES30.GL_TEXTURE_WRAP_T, GLES30.GL_REPEAT)
            GLES30.glGenerateMipmap(GLES30.GL_TEXTURE_2D_ARRAY)
            val finErr = GLES30.glGetError()
            GLES30.glBindTexture(GLES30.GL_TEXTURE_2D_ARRAY, 0)
            if (finErr != GLES30.GL_NO_ERROR) {
                GLES30.glDeleteTextures(1, ids, 0)
                atlasFormatLabel = "ERR_0x${Integer.toHexString(finErr)}"
                atlasDiagnosticsSummary = "RGBA8 finalize err=0x${Integer.toHexString(finErr)}"
                Log.e("KeralaTreeAtlasBaker", atlasDiagnosticsSummary)
                return 0
            }
            recordTreeAtlasAlphaStats(layerStats, "RGBA8")
            return texId
        } catch (t: Throwable) {
            Log.e("KeralaTreeAtlasBaker", "Tree texture array upload failed", t)
            atlasFormatLabel = "EX"
            atlasDiagnosticsSummary = "EX: ${t.javaClass.simpleName}"
            try {
                bmp?.recycle()
            } catch (_: Throwable) {
            }
            if (ids[0] != 0) {
                try {
                    GLES30.glBindTexture(GLES30.GL_TEXTURE_2D_ARRAY, 0)
                    GLES30.glDeleteTextures(1, ids, 0)
                } catch (_: Throwable) {
                }
            }
            return 0
        }
    }

    fun bakeAllLayers(): BakedTreeAtlas {
        val total = TreeAtlasLayers.TOTAL_LAYERS
        val layerBytes = LAYER_SIZE * LAYER_SIZE * 4
        val buf = ByteBuffer.allocateDirect(total * layerBytes)
        val bmp = Bitmap.createBitmap(LAYER_SIZE, LAYER_SIZE, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bmp)
        val pixels = IntArray(LAYER_SIZE * LAYER_SIZE)

        for (layer in 0 until total) {
            bmp.eraseColor(Color.TRANSPARENT)
            drawLayer(canvas, layer)
            bmp.getPixels(pixels, 0, LAYER_SIZE, 0, 0, LAYER_SIZE, LAYER_SIZE)
            for (p in pixels) {
                buf.put(((p ushr 16) and 0xFF).toByte()) // R
                buf.put(((p ushr 8) and 0xFF).toByte())  // G
                buf.put((p and 0xFF).toByte())           // B
                buf.put(((p ushr 24) and 0xFF).toByte()) // A
            }
        }
        bmp.recycle()
        buf.flip()
        return BakedTreeAtlas(LAYER_SIZE, total, buf)
    }

    private fun drawLayer(c: Canvas, layer: Int) {
        val s = LAYER_SIZE.toFloat()
        val rng = SeededRng(42079L + layer * 9187L)
        when (layer) {
            TreeAtlasLayers.LAYER_BARK_ROUGH_DARK -> drawRoughBark(c, s, rng, 0xFF47372C.toInt(), 0xFF281D16.toInt(), mossAmount = 0.28f)
            TreeAtlasLayers.LAYER_BARK_SMOOTH_PALE -> drawSmoothBark(c, s, rng, 0xFF8A8378.toInt(), 0xFF5D574E.toInt())
            TreeAtlasLayers.LAYER_BARK_COCONUT_RINGED -> drawCoconutRingedBark(c, s, rng)
            TreeAtlasLayers.LAYER_BARK_TEAK_FLUTED -> drawTeakFlutedBark(c, s, rng)
            TreeAtlasLayers.LAYER_BARK_BAMBOO_CULM -> drawBambooCulmBark(c, s, rng)
            TreeAtlasLayers.LAYER_BARK_RUBBER_TAPPED -> drawRubberTappedBark(c, s, rng)
            TreeAtlasLayers.LAYER_BARK_MOSSY -> drawRoughBark(c, s, rng, 0xFF3E342A.toInt(), 0xFF201A14.toInt(), mossAmount = 0.68f)

            TreeAtlasLayers.LAYER_COCONUT_FROND -> drawCoconutFrondCutout(c, s, rng, dryDead = false)
            TreeAtlasLayers.LAYER_BROAD_GLOSSY_LEAF -> drawBroadGlossyLeaves(c, s, rng)
            TreeAtlasLayers.LAYER_FEATHERY_PINNATE -> drawFeatheryPinnateLeaves(c, s, rng)
            TreeAtlasLayers.LAYER_HEART_FIG_LEAF -> drawHeartFigLeaves(c, s, rng)
            TreeAtlasLayers.LAYER_TEAK_GIANT_LEAF -> drawTeakAndBreadfruitLeaves(c, s, rng)
            TreeAtlasLayers.LAYER_BAMBOO_FOLIAGE -> drawBambooFoliageSpray(c, s, rng)
            TreeAtlasLayers.LAYER_GULMOHAR_BLOOMS -> drawGulmoharBloomCutout(c, s, rng)
            TreeAtlasLayers.LAYER_GOLDEN_SHOWER_BLOOMS -> drawGoldenShowerCutout(c, s, rng)
            TreeAtlasLayers.LAYER_FLAME_ORANGE_BLOOMS -> drawFlameOrangeBlooms(c, s, rng)
            TreeAtlasLayers.LAYER_MESUA_CRIMSON_FLUSH -> drawMesuaCrimsonFlush(c, s, rng)
            TreeAtlasLayers.LAYER_BANANA_LEAF -> drawBananaLeafCutout(c, s, rng)
            TreeAtlasLayers.LAYER_FERN_SHRUB_GRASS -> drawFernShrubGrassCutout(c, s, rng)
            TreeAtlasLayers.LAYER_FRUIT_CLUSTERS -> drawFruitClusters(c, s, rng)
            TreeAtlasLayers.LAYER_ROCK_LOG_LITTER -> drawRockLogLitter(c, s, rng)
            TreeAtlasLayers.LAYER_FAR_FOREST_WALL -> drawFarForestWall(c, s, rng)
            TreeAtlasLayers.LAYER_PADDY_BUND -> drawPaddyBundTexture(c, s, rng)
            TreeAtlasLayers.LAYER_RAIN_TREE_CANOPY -> drawRainTreeCanopy(c, s, rng)
            TreeAtlasLayers.LAYER_CREEPER_VINE -> drawCreeperVineCutout(c, s, rng)
            TreeAtlasLayers.LAYER_DEAD_COCONUT_FROND -> drawCoconutFrondCutout(c, s, rng, dryDead = true)

            TreeAtlasLayers.LAYER_IMPOSTOR_BROADLEAF,
            TreeAtlasLayers.LAYER_IMPOSTOR_UMBRELLA,
            TreeAtlasLayers.LAYER_IMPOSTOR_PALM,
            TreeAtlasLayers.LAYER_IMPOSTOR_CONICAL,
            TreeAtlasLayers.LAYER_IMPOSTOR_BAMBOO -> drawImpostor8ViewSheet(c, s, rng, layer)
        }
    }

    // =========================================================================
    // BARK TEXTURES (with Kerala monsoon moss, fissures, coconut rings, rubber tap)
    // =========================================================================

    private fun drawRoughBark(
        c: Canvas,
        s: Float,
        rng: SeededRng,
        baseCol: Int,
        darkCol: Int,
        mossAmount: Float
    ) {
        c.drawColor(baseCol)
        val p = Paint(Paint.ANTI_ALIAS_FLAG)
        for (i in 0 until 210) {
            val x = rng.range(0f, s)
            val w = rng.range(3f, 16f)
            val y0 = rng.range(-40f, s)
            val y1 = y0 + rng.range(80f, 280f)
            p.color = if (rng.nextFloat() > 0.36f) darkCol else 0xFF5D4C3E.toInt()
            p.alpha = rng.range(105f, 225f).toInt()
            p.strokeWidth = w
            p.strokeCap = Paint.Cap.ROUND
            c.drawLine(x, y0, x + rng.range(-10f, 10f), y1, p)
        }
        // Horizontal bark plate cracks & lenticels
        p.strokeWidth = 2.4f
        for (i in 0 until 85) {
            p.color = darkCol
            p.alpha = rng.range(70f, 150f).toInt()
            val y = rng.range(0f, s)
            val x = rng.range(0f, s)
            c.drawLine(x, y, x + rng.range(14f, 46f), y + rng.range(-4f, 4f), p)
        }
        // Damp monsoon moss & tropical lichen patches (concentrated heavier near bottom half of UV)
        val mossCount = (55 * mossAmount + 12).toInt()
        for (i in 0 until mossCount) {
            val mx = rng.range(0f, s)
            val my = rng.range(s * (0.28f - mossAmount * 0.22f), s)
            val mr = rng.range(12f, 42f)
            p.color = if (rng.nextFloat() > 0.25f) 0xFF335C26.toInt() else 0xFF4D7730.toInt()
            p.alpha = rng.range(75f, 165f).toInt()
            c.drawOval(mx - mr, my - mr * 0.65f, mx + mr, my + mr * 0.65f, p)
        }
        // Pale tropical crustose lichen spots
        for (i in 0 until 24) {
            val lx = rng.range(0f, s)
            val ly = rng.range(0f, s)
            val lr = rng.range(5f, 14f)
            p.color = 0xFF8FA07E.toInt()
            p.alpha = rng.range(45f, 95f).toInt()
            c.drawCircle(lx, ly, lr, p)
        }
    }

    private fun drawSmoothBark(c: Canvas, s: Float, rng: SeededRng, baseCol: Int, mottleCol: Int) {
        c.drawColor(baseCol)
        val p = Paint(Paint.ANTI_ALIAS_FLAG)
        for (i in 0 until 135) {
            val cx = rng.range(0f, s)
            val cy = rng.range(0f, s)
            val rx = rng.range(16f, 68f)
            val ry = rng.range(12f, 48f)
            p.color = if (rng.nextFloat() > 0.42f) mottleCol else 0xFFA29B8E.toInt()
            p.alpha = rng.range(55f, 130f).toInt()
            c.drawOval(cx - rx, cy - ry, cx + rx, cy + ry, p)
        }
        p.strokeWidth = 2.6f
        for (i in 0 until 105) {
            p.color = 0xFF4D463E.toInt()
            p.alpha = rng.range(80f, 145f).toInt()
            val y = rng.range(0f, s)
            val x = rng.range(0f, s)
            c.drawLine(x, y, x + rng.range(16f, 54f), y + rng.range(-3f, 3f), p)
        }
        // Damp mossy streaks near trunk base
        for (i in 0 until 28) {
            val mx = rng.range(0f, s)
            val my = rng.range(s * 0.48f, s)
            p.color = 0xFF3E632A.toInt()
            p.alpha = rng.range(60f, 125f).toInt()
            c.drawOval(mx - 24f, my - 14f, mx + 24f, my + 14f, p)
        }
    }

    private fun drawCoconutRingedBark(c: Canvas, s: Float, rng: SeededRng) {
        c.drawColor(0xFF7B6F61.toInt())
        val p = Paint(Paint.ANTI_ALIAS_FLAG)
        // Prominent horizontal annular leaf-scar rings characteristic of Cocos nucifera
        val ringCount = 26
        val step = s / ringCount
        for (r in 0 until ringCount) {
            val y = r * step + rng.range(-1.8f, 1.8f)
            p.color = 0xFF473E34.toInt()
            p.alpha = 215
            p.strokeWidth = rng.range(3.6f, 6.2f)
            c.drawLine(0f, y, s, y + rng.range(-2.5f, 2.5f), p)

            p.color = 0xFF9E9282.toInt()
            p.alpha = 185
            p.strokeWidth = 2.8f
            c.drawLine(0f, y + 3.8f, s, y + 3.8f, p)
        }
        // Fine vertical palm fibers & monsoon damp moss patches
        for (i in 0 until 150) {
            val x = rng.range(0f, s)
            p.color = 0xFF564C41.toInt()
            p.alpha = rng.range(45f, 95f).toInt()
            p.strokeWidth = rng.range(1.2f, 2.8f)
            c.drawLine(x, 0f, x + rng.range(-4f, 4f), s, p)
        }
        for (i in 0 until 22) {
            val mx = rng.range(0f, s)
            val my = rng.range(s * 0.55f, s)
            p.color = 0xFF3D5E29.toInt()
            p.alpha = rng.range(55f, 115f).toInt()
            c.drawOval(mx - 26f, my - 10f, mx + 26f, my + 10f, p)
        }
    }

    private fun drawTeakFlutedBark(c: Canvas, s: Float, rng: SeededRng) {
        c.drawColor(0xFF7C7062.toInt())
        val p = Paint(Paint.ANTI_ALIAS_FLAG)
        for (i in 0 until 185) {
            val x = rng.range(0f, s)
            p.color = if (i % 3 == 0) 0xFF4B4237.toInt() else 0xFF9C8E7D.toInt()
            p.alpha = rng.range(110f, 200f).toInt()
            p.strokeWidth = rng.range(2.2f, 8.5f)
            c.drawLine(x, 0f, x + rng.range(-5f, 5f), s, p)
        }
        for (i in 0 until 26) {
            val mx = rng.range(0f, s)
            val my = rng.range(s * 0.45f, s)
            p.color = 0xFF3B5A28.toInt()
            p.alpha = rng.range(60f, 125f).toInt()
            c.drawOval(mx - 22f, my - 15f, mx + 22f, my + 15f, p)
        }
    }

    private fun drawBambooCulmBark(c: Canvas, s: Float, rng: SeededRng) {
        val grad = Paint().apply {
            shader = LinearGradient(
                0f, 0f, s, 0f,
                intArrayOf(0xFF4A6E26.toInt(), 0xFF83A842.toInt(), 0xFF6B8E32.toInt(), 0xFF436320.toInt()),
                floatArrayOf(0f, 0.35f, 0.72f, 1f),
                Shader.TileMode.CLAMP
            )
        }
        c.drawRect(0f, 0f, s, s, grad)
        val p = Paint(Paint.ANTI_ALIAS_FLAG)
        // Distinctive segmented bamboo nodal rings + pale waxy band below each node
        val nodes = 7
        for (n in 1 until nodes) {
            val y = n * (s / nodes)
            p.color = 0xFF283913.toInt()
            p.strokeWidth = 7f
            c.drawLine(0f, y, s, y, p)
            p.color = 0xFFD9DCA0.toInt()
            p.strokeWidth = 3.5f
            c.drawLine(0f, y + 5.5f, s, y + 5.5f, p)
        }
        // Subtle vertical golden-green striations
        for (i in 0 until 85) {
            val x = rng.range(0f, s)
            p.color = if (rng.nextFloat() > 0.5f) 0xFF9ABA54.toInt() else 0xFF3B5A1D.toInt()
            p.alpha = rng.range(35f, 85f).toInt()
            p.strokeWidth = rng.range(1.2f, 3.0f)
            c.drawLine(x, 0f, x, s, p)
        }
    }

    private fun drawRubberTappedBark(c: Canvas, s: Float, rng: SeededRng) {
        drawSmoothBark(c, s, rng, 0xFF878075.toInt(), 0xFF5D574F.toInt())
        val p = Paint(Paint.ANTI_ALIAS_FLAG)
        // Exposed dark-amber renewed tapping panel on lower trunk
        p.color = 0xFF473628.toInt()
        p.alpha = 215
        val panel = Path().apply {
            moveTo(s * 0.10f, s * 0.50f)
            lineTo(s * 0.90f, s * 0.68f)
            lineTo(s * 0.90f, s * 0.92f)
            lineTo(s * 0.10f, s * 0.74f)
            close()
        }
        c.drawPath(panel, p)
        // Diagonal dark cambium tapping groove
        p.color = 0xFF231811.toInt()
        p.alpha = 245
        p.strokeWidth = 10f
        c.drawLine(s * 0.08f, s * 0.49f, s * 0.92f, s * 0.67f, p)
        // Fresh creamy white rubber latex ribbon flowing into the spout
        p.color = 0xFFFBF8EF.toInt()
        p.alpha = 248
        p.strokeWidth = 5.5f
        c.drawLine(s * 0.10f, s * 0.50f, s * 0.90f, s * 0.68f, p)
        p.strokeWidth = 4.2f
        c.drawLine(s * 0.89f, s * 0.68f, s * 0.89f, s * 0.94f, p)
    }

    // =========================================================================
    // ALPHA-CUTOUT FOLIAGE, BLOOMS, FRUITS & GROUND COVER LAYERS
    // =========================================================================

    private fun drawLeafShape(
        c: Canvas,
        cx: Float,
        cy: Float,
        len: Float,
        wid: Float,
        angleRad: Float,
        color: Int,
        veinColor: Int? = null,
        microShadow: Boolean = false
    ) {
        c.save()
        c.translate(cx, cy)
        c.rotate(Math.toDegrees(angleRad.toDouble()).toFloat())
        val path = Path().apply {
            // Tapered tropical drip-tip botanical leaf profile (authentic Mango/Jackfruit/Fig silhouette)
            moveTo(0f, -len * 0.54f)
            cubicTo(wid * 0.78f, -len * 0.24f, wid * 0.86f, len * 0.16f, 0f, len * 0.50f)
            cubicTo(-wid * 0.86f, len * 0.16f, -wid * 0.78f, -len * 0.24f, 0f, -len * 0.54f)
            close()
        }
        val p = Paint(Paint.ANTI_ALIAS_FLAG)
        if (microShadow) {
            // Shaded contact edge defines individual overlapping leaves with rich botanical depth
            p.color = 0x3A071605
            p.style = Paint.Style.FILL
            c.save()
            c.translate(2.2f, 2.8f)
            c.drawPath(path, p)
            c.restore()
        }
        p.color = color
        p.style = Paint.Style.FILL
        c.drawPath(path, p)

        // Realistic dual-tone leaf fold (shaded left blade + subtle waxy right blade) for crisp close-up 3D volume
        val halfDark = Path().apply {
            moveTo(0f, -len * 0.54f)
            cubicTo(-wid * 0.78f, -len * 0.24f, -wid * 0.86f, len * 0.16f, 0f, len * 0.50f)
            close()
        }
        p.color = 0x28081906
        c.drawPath(halfDark, p)

        val halfSpec = Path().apply {
            moveTo(0f, -len * 0.48f)
            cubicTo(wid * 0.66f, -len * 0.20f, wid * 0.60f, len * 0.12f, 0f, len * 0.44f)
            close()
        }
        p.color = 0x20C2D97E
        c.drawPath(halfSpec, p)

        if (veinColor != null) {
            p.color = veinColor
            p.strokeWidth = (wid * 0.082f).coerceAtLeast(1.2f)
            p.style = Paint.Style.STROKE
            c.drawLine(0f, -len * 0.46f, 0f, len * 0.45f, p)
            p.strokeWidth = (wid * 0.044f).coerceAtLeast(0.8f)
            p.alpha = 185
            for (v in -2..2) {
                val vy = v * len * 0.14f
                c.drawLine(0f, vy, wid * 0.38f, vy - len * 0.075f, p)
                c.drawLine(0f, vy, -wid * 0.38f, vy - len * 0.075f, p)
            }
        }
        c.restore()
    }

    private fun drawCoconutFrondCutout(c: Canvas, s: Float, rng: SeededRng, dryDead: Boolean) {
        val p = Paint(Paint.ANTI_ALIAS_FLAG)
        // Central olive coconut rachis spine
        p.color = if (dryDead) 0xFF7D5D2E.toInt() else 0xFF6B882E.toInt()
        p.strokeWidth = 9.5f
        c.drawLine(s * 0.5f, s * 0.98f, s * 0.5f, s * 0.03f, p)

        // 48 lush pinnate coconut palm leaflet pairs in deep tropical Kerala greens
        val pairs = 48
        for (i in 0 until pairs) {
            val t = i / (pairs - 1).toFloat()
            val y = s * (0.95f - t * 0.90f)
            val env = sin(t * PI).toFloat().coerceAtLeast(0.24f)
            val leafLen = s * 0.48f * (0.34f + 0.66f * env)
            val leafWid = s * 0.029f * (0.72f + 0.28f * env)
            val droop = if (dryDead) 0.50f else 0.24f
            for (side in floatArrayOf(-1f, 1f)) {
                if (dryDead && rng.nextFloat() < 0.14f) continue
                val ang = side * (1.22f - t * 0.46f + rng.range(-0.07f, 0.07f))
                val lx = s * 0.5f + side * leafLen * 0.48f
                val ly = y - leafLen * (0.14f - droop)
                val col = if (dryDead) {
                    when (rng.nextInt(3)) {
                        0 -> 0xFF8C6631.toInt()
                        1 -> 0xFFA0783C.toInt()
                        else -> 0xFF725326.toInt()
                    }
                } else {
                    when (rng.nextInt(4)) {
                        0 -> 0xFF285C1B.toInt()
                        1 -> 0xFF336E22.toInt()
                        2 -> 0xFF42812A.toInt()
                        else -> 0xFF519234.toInt()
                    }
                }
                val vein = if (dryDead) 0xFFB08C52.toInt() else 0xFF79A842.toInt()
                drawLeafShape(c, lx, ly, leafLen, leafWid, ang, col, vein, microShadow = !dryDead && (i % 2 == 0))
            }
        }
    }

    private fun drawBroadGlossyLeaves(c: Canvas, s: Float, rng: SeededRng) {
        val p = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = 0xFF4F3D2B.toInt()
            strokeWidth = 5.5f
            strokeCap = Paint.Cap.ROUND
        }
        // Organic branching woody twig skeleton radiating into 6 natural sub-shoots (ragged natural bough silhouette!)
        val subCentersX = FloatArray(6)
        val subCentersY = FloatArray(6)
        c.drawLine(s * 0.50f, s * 0.90f, s * 0.50f, s * 0.22f, p)
        for (br in 0 until 6) {
            val ang = -PI.toFloat() * 0.5f + (br - 2.5f) * 0.92f + rng.range(-0.18f, 0.18f)
            val reach = s * rng.range(0.21f, 0.30f)
            val tx = s * 0.50f + cos(ang) * reach
            val ty = s * 0.50f + sin(ang) * reach
            subCentersX[br] = tx
            subCentersY[br] = ty
            p.strokeWidth = 4.2f
            c.drawLine(s * 0.50f, s * 0.54f, tx, ty, p)
        }

        // Deep rich Kerala evergreen canopy palette with crisp leaf separation
        val deepGreens = intArrayOf(
            0xFF193C15.toInt(), 0xFF20481A.toInt(), 0xFF285520.toInt(), 0xFF1D4118.toInt()
        )
        val midGreens = intArrayOf(
            0xFF2E6024.toInt(), 0xFF396E2B.toInt(), 0xFF447B32.toInt(), 0xFF51883A.toInt()
        )
        val tipGreens = intArrayOf(
            0xFF5E9641.toInt(), 0xFF6BA248.toInt(), 0xFF778B38.toInt()
        )
        // Layer 1: Rich inner core clustered around the 6 woody sub-shoots (zero canopy holes)
        for (i in 0 until 86) {
            val b = i % 6
            val ang = rng.range(0f, (PI * 2.0).toFloat())
            val rad = sqrt(rng.nextFloat()) * s * 0.17f
            val cx = (subCentersX[b] * 0.62f + s * 0.50f * 0.38f) + cos(ang) * rad
            val cy = (subCentersY[b] * 0.62f + s * 0.50f * 0.38f) + sin(ang) * rad
            val lLen = rng.range(46f, 76f)
            val lWid = lLen * rng.range(0.36f, 0.48f)
            drawLeafShape(c, cx, cy, lLen, lWid, ang + rng.range(-0.35f, 0.35f), deepGreens[rng.nextInt(deepGreens.size)], 0xFF355C26.toInt(), microShadow = false)
        }
        // Layer 2: 145 realistically-scaled crisp veined outer leaves arranged along the 6 shoots for lacy organic edges
        for (i in 0 until 145) {
            val b = i % 6
            val ang = rng.range(0f, (PI * 2.0).toFloat())
            val rad = sqrt(rng.nextFloat()) * s * 0.21f
            val cx = (subCentersX[b] + cos(ang) * rad).coerceIn(s * 0.06f, s * 0.94f)
            val cy = (subCentersY[b] + sin(ang) * rad).coerceIn(s * 0.06f, s * 0.94f)
            val lLen = rng.range(40f, 70f)
            val lWid = lLen * rng.range(0.34f, 0.46f)
            val colRoll = rng.nextFloat()
            val col = when {
                colRoll < 0.06f -> tipGreens[2]
                colRoll < 0.30f -> tipGreens[rng.nextInt(2)]
                else -> midGreens[rng.nextInt(midGreens.size)]
            }
            val vein = if (colRoll < 0.30f) 0xFF82AA54.toInt() else 0xFF5D8A3C.toInt()
            drawLeafShape(c, cx, cy, lLen, lWid, ang + rng.range(-0.35f, 0.35f), col, vein, microShadow = true)
        }
    }

    private fun drawFeatheryPinnateLeaves(c: Canvas, s: Float, rng: SeededRng) {
        val p = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = 0xFF52662E.toInt()
            strokeWidth = 2.8f
            strokeCap = Paint.Cap.ROUND
        }
        val deepGreens = intArrayOf(0xFF1B3F16.toInt(), 0xFF234D1C.toInt(), 0xFF2C5B22.toInt())
        val greens = intArrayOf(
            0xFF336727.toInt(), 0xFF3E752E.toInt(), 0xFF4A8335.toInt(),
            0xFF58913D.toInt(), 0xFF669E45.toInt(), 0xFF788E3C.toInt()
        )
        // Layer 1: Dense dark-shadowed inner pinnate core (gives volumetric depth with zero holes)
        for (i in 0 until 72) {
            val ang = rng.range(0f, (PI * 2.0).toFloat())
            val rad = sqrt(rng.nextFloat()) * s * 0.30f
            val cx = s * 0.5f + cos(ang) * rad
            val cy = s * 0.5f + sin(ang) * rad
            drawLeafShape(c, cx, cy, rng.range(44f, 70f), rng.range(18f, 28f), ang, deepGreens[rng.nextInt(deepGreens.size)], null, microShadow = false)
        }
        // Layer 2: 34 delicate compound pinnate fronds radiating irregularly for lacy Rain Tree / Tamarind silhouettes
        for (frond in 0 until 34) {
            val baseAng = (frond / 34f) * (PI * 2.0).toFloat() + rng.range(-0.14f, 0.14f)
            val fLen = rng.range(s * 0.26f, s * 0.45f)
            val sx = s * 0.5f + cos(baseAng) * s * 0.04f
            val sy = s * 0.5f + sin(baseAng) * s * 0.04f
            val ex = sx + cos(baseAng) * fLen
            val ey = sy + sin(baseAng) * fLen
            c.drawLine(sx, sy, ex, ey, p)
            val pairs = 15
            for (k in 1..pairs) {
                val t = k / pairs.toFloat()
                val mx = sx + (ex - sx) * t
                val my = sy + (ey - sy) * t
                val leafScale = 0.72f + 0.36f * sin(t * PI).toFloat()
                for (side in floatArrayOf(-1f, 1f)) {
                    val la = baseAng + side * 1.14f
                    val colRoll = rng.nextFloat()
                    val col = when {
                        colRoll < 0.04f -> greens[5]
                        colRoll < 0.22f -> greens[4]
                        else -> greens[rng.nextInt(4)]
                    }
                    drawLeafShape(
                        c,
                        mx + cos(la) * 13f * leafScale,
                        my + sin(la) * 13f * leafScale,
                        32f * leafScale,
                        12.5f * leafScale,
                        la,
                        col,
                        null,
                        microShadow = (k % 2 == 0)
                    )
                }
            }
        }
    }

    private fun drawHeartFigLeaves(c: Canvas, s: Float, rng: SeededRng) {
        val p = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = 0xFF503E2D.toInt()
            strokeWidth = 4.6f
            strokeCap = Paint.Cap.ROUND
        }
        val subX = FloatArray(5)
        val subY = FloatArray(5)
        for (b in 0 until 5) {
            val a = b * (PI * 2.0 / 5.0).toFloat() + rng.range(-0.22f, 0.22f)
            val r = s * rng.range(0.20f, 0.28f)
            subX[b] = s * 0.50f + cos(a) * r
            subY[b] = s * 0.50f + sin(a) * r
            c.drawLine(s * 0.50f, s * 0.52f, subX[b], subY[b], p)
        }
        val deepGreens = intArrayOf(0xFF1A3C15.toInt(), 0xFF234B1C.toInt(), 0xFF2C5822.toInt())
        val greens = intArrayOf(
            0xFF346627.toInt(), 0xFF40752E.toInt(), 0xFF4D8436.toInt(),
            0xFF5B923E.toInt(), 0xFF6AA046.toInt(), 0xFF7D903E.toInt()
        )
        // Rich inner layer (zero canopy holes)
        for (i in 0 until 72) {
            val b = i % 5
            val ang = rng.range(0f, (PI * 2.0).toFloat())
            val rad = sqrt(rng.nextFloat()) * s * 0.18f
            val cx = (subX[b] * 0.62f + s * 0.50f * 0.38f) + cos(ang) * rad
            val cy = (subY[b] * 0.62f + s * 0.50f * 0.38f) + sin(ang) * rad
            val len = rng.range(48f, 76f)
            drawLeafShape(c, cx, cy, len, len * 0.68f, ang, deepGreens[rng.nextInt(deepGreens.size)], 0xFF3B642A.toInt())
        }
        // Crisp glossy veined outer Banyan/Peepal cordate leaves
        for (i in 0 until 122) {
            val b = i % 5
            val ang = rng.range(0f, (PI * 2.0).toFloat())
            val rad = sqrt(rng.nextFloat()) * s * 0.21f
            val cx = (subX[b] + cos(ang) * rad).coerceIn(s * 0.06f, s * 0.94f)
            val cy = (subY[b] + sin(ang) * rad).coerceIn(s * 0.06f, s * 0.94f)
            val len = rng.range(44f, 72f)
            val wid = len * 0.66f
            val roll = rng.nextFloat()
            val col = when {
                roll < 0.06f -> greens[5]
                roll < 0.30f -> greens[3 + rng.nextInt(2)]
                else -> greens[rng.nextInt(3)]
            }
            drawLeafShape(c, cx, cy, len, wid, ang, col, 0xFF6F9848.toInt(), microShadow = true)
        }
    }

    private fun drawTeakAndBreadfruitLeaves(c: Canvas, s: Float, rng: SeededRng) {
        val p = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = 0xFF4A3826.toInt()
            strokeWidth = 5.0f
        }
        c.drawLine(s * 0.50f, s * 0.90f, s * 0.50f, s * 0.18f, p)
        val deepGreens = intArrayOf(0xFF204018.toInt(), 0xFF2A4D1E.toInt(), 0xFF345B24.toInt())
        val greens = intArrayOf(
            0xFF3E682A.toInt(), 0xFF4B7531.toInt(), 0xFF598439.toInt(),
            0xFF699142.toInt(), 0xFF7C8038.toInt()
        )
        // Rich inner tropical teak leaves
        for (i in 0 until 36) {
            val ang = rng.range(0f, (PI * 2.0).toFloat())
            val rad = sqrt(rng.nextFloat()) * s * 0.30f
            val cx = s * 0.5f + cos(ang) * rad
            val cy = s * 0.5f + sin(ang) * rad
            val len = rng.range(86f, 126f)
            drawLeafShape(c, cx, cy, len, len * 0.64f, ang, deepGreens[rng.nextInt(deepGreens.size)], 0xFF46692E.toInt())
        }
        // Crisp outer teak & breadfruit leaves
        for (i in 0 until 62) {
            val ang = rng.range(0f, (PI * 2.0).toFloat())
            val rad = sqrt(rng.nextFloat()) * s * 0.38f
            val cx = s * 0.5f + cos(ang) * rad
            val cy = s * 0.5f + sin(ang) * rad
            val len = rng.range(78f, 122f)
            val wid = len * 0.62f
            val roll = rng.nextFloat()
            val col = if (roll < 0.09f) greens[4] else greens[rng.nextInt(4)]
            drawLeafShape(c, cx, cy, len, wid, ang, col, 0xFF799649.toInt(), microShadow = true)
        }
    }

    private fun drawBambooFoliageSpray(c: Canvas, s: Float, rng: SeededRng) {
        val greens = intArrayOf(
            0xFF2B561B.toInt(), 0xFF376823.toInt(), 0xFF45792C.toInt(),
            0xFF548A34.toInt(), 0xFF649A3E.toInt(), 0xFF799442.toInt()
        )
        val p = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = 0xFF526E28.toInt()
            strokeWidth = 2.6f
        }
        for (cluster in 0 until 18) {
            val ox = s * rng.range(0.14f, 0.86f)
            val oy = s * rng.range(0.14f, 0.84f)
            c.drawLine(s * 0.5f, s * 0.92f, ox, oy, p)
            for (l in 0 until 18) {
                val a = rng.range(-2.3f, 2.3f)
                val lLen = rng.range(64f, 118f)
                val roll = rng.nextFloat()
                val col = if (roll < 0.08f) greens[5] else greens[rng.nextInt(5)]
                drawLeafShape(
                    c,
                    ox + cos(a) * lLen * 0.42f,
                    oy + sin(a) * lLen * 0.42f,
                    lLen,
                    15.5f,
                    a,
                    col,
                    0xFF7CA44E.toInt(),
                    microShadow = (l % 2 == 0)
                )
            }
        }
    }

    private fun drawGulmoharBloomCutout(c: Canvas, s: Float, rng: SeededRng) {
        drawFeatheryPinnateLeaves(c, s, rng)
        val reds = intArrayOf(
            0xFFFF381E.toInt(), 0xFFFF591E.toInt(), 0xFFE82616.toInt(),
            0xFFFF7A22.toInt(), 0xFFFFBE26.toInt()
        )
        val p = Paint(Paint.ANTI_ALIAS_FLAG)
        for (i in 0 until 98) {
            val ang = rng.range(0f, (PI * 2.0).toFloat())
            val rad = sqrt(rng.nextFloat()) * s * 0.42f
            val cx = s * 0.5f + cos(ang) * rad
            val cy = s * 0.5f + sin(ang) * rad
            val r = rng.range(12f, 26f)
            p.color = reds[rng.nextInt(reds.size)]
            for (pet in 0 until 5) {
                val pa = pet * (PI * 2.0 / 5.0).toFloat() + ang
                c.drawCircle(cx + cos(pa) * r * 0.56f, cy + sin(pa) * r * 0.56f, r * 0.52f, p)
            }
            p.color = 0xFFFFEC84.toInt()
            c.drawCircle(cx, cy, r * 0.26f, p)
        }
    }

    private fun drawGoldenShowerCutout(c: Canvas, s: Float, rng: SeededRng) {
        // Long cascading golden-yellow Vishu Kanikkonna flower racemes
        val yellows = intArrayOf(
            0xFFFFD814.toInt(), 0xFFFFC107.toInt(), 0xFFFFEA3B.toInt(), 0xFFF5A700.toInt()
        )
        val p = Paint(Paint.ANTI_ALIAS_FLAG)
        val racemes = 11
        for (r in 0 until racemes) {
            val rx = s * (0.11f + (r / (racemes - 1f)) * 0.78f) + rng.range(-10f, 10f)
            val topY = s * rng.range(0.04f, 0.16f)
            val botY = s * rng.range(0.76f, 0.96f)
            p.color = 0xFF4A6E22.toInt()
            p.strokeWidth = 3.2f
            c.drawLine(rx, topY, rx, botY, p)
            val blooms = 20
            for (b in 0 until blooms) {
                val t = b / blooms.toFloat()
                val by = topY + (botY - topY) * t
                val bx = rx + rng.range(-20f, 20f) * (1.1f - t * 0.45f)
                val br = rng.range(10f, 19f) * (1.05f - t * 0.35f)
                p.color = yellows[rng.nextInt(yellows.size)]
                c.drawCircle(bx, by, br, p)
                p.color = 0xFFFFF59D.toInt()
                c.drawCircle(bx - br * 0.2f, by - br * 0.2f, br * 0.38f, p)
            }
        }
        // Accent green leaflets near the top stem
        for (i in 0 until 20) {
            drawLeafShape(
                c,
                rng.range(s * 0.14f, s * 0.86f),
                rng.range(s * 0.07f, s * 0.24f),
                56f, 26f, rng.range(-1.4f, 1.4f), 0xFF2D6620.toInt(), 0xFF5D983A.toInt()
            )
        }
    }

    private fun drawFlameOrangeBlooms(c: Canvas, s: Float, rng: SeededRng) {
        drawBroadGlossyLeaves(c, s, rng)
        val oranges = intArrayOf(
            0xFFFF4D00.toInt(), 0xFFFF6D00.toInt(), 0xFFE63500.toInt(), 0xFFFF9100.toInt()
        )
        val p = Paint(Paint.ANTI_ALIAS_FLAG)
        for (i in 0 until 78) {
            val ang = rng.range(0f, (PI * 2.0).toFloat())
            val rad = sqrt(rng.nextFloat()) * s * 0.41f
            val cx = s * 0.5f + cos(ang) * rad
            val cy = s * 0.5f + sin(ang) * rad
            p.color = oranges[rng.nextInt(oranges.size)]
            drawLeafShape(c, cx, cy, rng.range(36f, 60f), rng.range(18f, 28f), ang, p.color, 0xFFFFD046.toInt())
        }
    }

    private fun drawMesuaCrimsonFlush(c: Canvas, s: Float, rng: SeededRng) {
        drawBroadGlossyLeaves(c, s, rng)
        val crimsons = intArrayOf(
            0xFFB83044.toInt(), 0xFFD44E5A.toInt(), 0xFF9E2638.toInt(), 0xFFE87878.toInt()
        )
        for (i in 0 until 32) {
            val ang = rng.range(0f, (PI * 2.0).toFloat())
            val rad = sqrt(rng.nextFloat()) * s * 0.41f
            val cx = s * 0.5f + cos(ang) * rad
            val cy = s * 0.5f + sin(ang) * rad
            drawLeafShape(c, cx, cy, rng.range(64f, 108f), rng.range(24f, 36f), ang, crimsons[rng.nextInt(crimsons.size)], 0xFFF2B2B2.toInt())
        }
        // Fragrant white Nagakeshar blossoms with golden stamens
        val p = Paint(Paint.ANTI_ALIAS_FLAG)
        for (i in 0 until 12) {
            val bx = rng.range(s * 0.2f, s * 0.8f)
            val by = rng.range(s * 0.2f, s * 0.8f)
            p.color = 0xFFF9F7EE.toInt()
            for (k in 0 until 4) {
                val a = k * (PI * 0.5).toFloat()
                c.drawCircle(bx + cos(a) * 10f, by + sin(a) * 10f, 10f, p)
            }
            p.color = 0xFFFFC107.toInt()
            c.drawCircle(bx, by, 7f, p)
        }
    }

    private fun drawBananaLeafCutout(c: Canvas, s: Float, rng: SeededRng) {
        val p = Paint(Paint.ANTI_ALIAS_FLAG)
        val path = Path().apply {
            moveTo(s * 0.5f, s * 0.96f)
            cubicTo(s * 0.14f, s * 0.78f, s * 0.10f, s * 0.22f, s * 0.5f, s * 0.04f)
            cubicTo(s * 0.90f, s * 0.22f, s * 0.86f, s * 0.78f, s * 0.5f, s * 0.96f)
            close()
        }
        p.shader = LinearGradient(
            0f, s * 0.5f, s, s * 0.5f,
            intArrayOf(0xFF315A23.toInt(), 0xFF4A782D.toInt(), 0xFF66903B.toInt(), 0xFF457029.toInt(), 0xFF2C521F.toInt()),
            floatArrayOf(0f, 0.3f, 0.5f, 0.7f, 1f),
            Shader.TileMode.CLAMP
        )
        c.drawPath(path, p)
        p.shader = null
        // Prominent yellow-green central midrib & parallel veins
        p.color = 0xFF88A652.toInt()
        p.strokeWidth = 10f
        c.drawLine(s * 0.5f, s * 0.96f, s * 0.5f, s * 0.07f, p)
        p.strokeWidth = 2.0f
        p.alpha = 115
        for (i in 0 until 32) {
            val y = s * (0.10f + i * 0.026f)
            c.drawLine(s * 0.5f, y, s * 0.14f, y - 16f, p)
            c.drawLine(s * 0.5f, y, s * 0.86f, y - 16f, p)
        }
        // Natural wind-split notches typical of Kerala roadside banana blades
        p.alpha = 255
        p.xfermode = android.graphics.PorterDuffXfermode(android.graphics.PorterDuff.Mode.CLEAR)
        p.strokeWidth = 6.5f
        for (split in 0 until 7) {
            val y = s * rng.range(0.18f, 0.80f)
            val side = if (split % 2 == 0) 0.10f else 0.90f
            val inner = if (split % 2 == 0) 0.42f else 0.58f
            c.drawLine(s * side, y - 12f, s * inner, y + 6f, p)
        }
    }

    private fun drawFernShrubGrassCutout(c: Canvas, s: Float, rng: SeededRng) {
        val bladeCols = intArrayOf(
            0xFF193714.toInt(), 0xFF234A1C.toInt(), 0xFF315A23.toInt(),
            0xFF416B2B.toInt(), 0xFF537B33.toInt(), 0xFF8C7E34.toInt()
        )
        val p = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            strokeCap = Paint.Cap.ROUND
        }
        // Layer 1: Dense dark grass roots & slender arching wild grass blades
        for (b in 0 until 88) {
            val bx = s * rng.range(0.08f, 0.92f)
            val lean = (bx - s * 0.5f) * rng.range(0.32f, 0.74f) + rng.range(-38f, 38f)
            val topY = s * rng.range(0.06f, 0.48f)
            val midX = bx + lean * 0.42f
            val midY = s * 0.99f - (s * 0.99f - topY) * 0.58f
            val roll = rng.nextFloat()
            val col = when {
                roll < 0.14f -> bladeCols[5] // Natural dry straw blade
                roll < 0.42f -> bladeCols[3 + rng.nextInt(2)]
                else -> bladeCols[rng.nextInt(3)]
            }
            val bladePath = Path().apply {
                val hw = rng.range(4.2f, 8.5f)
                moveTo(bx - hw, s)
                quadTo(midX - hw * 0.45f, midY, bx + lean, topY)
                quadTo(midX + hw * 0.45f, midY, bx + hw, s)
                close()
            }
            p.style = Paint.Style.FILL
            p.color = col
            c.drawPath(bladePath, p)
        }
        // Layer 2: Interleaved understory fern fronds so ferns & shrubs stay lush
        for (f in 0 until 12) {
            val fx = s * (0.12f + (f / 11f) * 0.76f)
            val lean = (fx - s * 0.5f) * 0.45f + rng.range(-20f, 20f)
            val topY = s * rng.range(0.14f, 0.36f)
            p.style = Paint.Style.STROKE
            p.color = bladeCols[rng.nextInt(3)]
            p.strokeWidth = 4.2f
            c.drawLine(fx, s * 0.99f, fx + lean, topY, p)
            p.style = Paint.Style.FILL
            for (k in 2..9) {
                val t = k / 9f
                val px = fx + lean * t
                val py = s * 0.98f + (topY - s * 0.98f) * t
                val w = 34f * (1f - t * 0.52f)
                val leafCol = bladeCols[1 + rng.nextInt(4)]
                drawLeafShape(c, px - w * 0.46f, py, w, 10.5f, -1.1f, leafCol, null)
                drawLeafShape(c, px + w * 0.46f, py, w, 10.5f, 1.1f, leafCol, null)
            }
        }
        // Subtle wild roadside tiny yellow/orange Lantana specks
        val flowerCols = intArrayOf(0xFFE24E26.toInt(), 0xFFF29C1E.toInt())
        for (fl in 0 until 7) {
            val fx = rng.range(s * 0.18f, s * 0.82f)
            val fy = rng.range(s * 0.32f, s * 0.68f)
            p.color = flowerCols[rng.nextInt(flowerCols.size)]
            for (d in 0 until 4) {
                c.drawCircle(fx + rng.range(-8f, 8f), fy + rng.range(-8f, 8f), rng.range(3.2f, 5.5f), p)
            }
        }
    }

    private fun drawFruitClusters(c: Canvas, s: Float, rng: SeededRng) {
        val p = Paint(Paint.ANTI_ALIAS_FLAG)
        // Quadrant 1 (top-left): Knobby tropical green-yellow Jackfruit
        p.shader = RadialGradient(s * 0.23f, s * 0.23f, s * 0.21f, 0xFF83A038.toInt(), 0xFF43591A.toInt(), Shader.TileMode.CLAMP)
        c.drawOval(s * 0.06f, s * 0.05f, s * 0.44f, s * 0.45f, p)
        p.shader = null
        p.color = 0xFF334712.toInt()
        for (i in 0 until 95) {
            val bx = rng.range(s * 0.09f, s * 0.41f)
            val by = rng.range(s * 0.08f, s * 0.42f)
            c.drawCircle(bx, by, 3.4f, p)
        }
        // Quadrant 2 (top-right): Green & Golden-Orange Coconut Bunch
        val cocoCols = intArrayOf(0xFF4F8727.toInt(), 0xFF6B9C2F.toInt(), 0xFFDA8522.toInt())
        val offsets = arrayOf(Pair(0.68f, 0.22f), Pair(0.81f, 0.25f), Pair(0.74f, 0.34f), Pair(0.62f, 0.32f))
        for ((idx, pos) in offsets.withIndex()) {
            p.color = cocoCols[idx % cocoCols.size]
            c.drawCircle(s * pos.first, s * pos.second, s * 0.088f, p)
        }
        // Quadrant 3 (bottom-left): Golden-Red Mangoes & Cashew Apples
        p.color = 0xFFE5941D.toInt()
        c.drawOval(s * 0.10f, s * 0.58f, s * 0.30f, s * 0.85f, p)
        p.color = 0xFFD93B22.toInt()
        c.drawOval(s * 0.26f, s * 0.62f, s * 0.43f, s * 0.87f, p)
        // Quadrant 4 (bottom-right): Green Kerala Banana Bunch + Deep Maroon Heart Bract
        p.color = 0xFF5D9628.toInt()
        for (row in 0 until 4) {
            for (finger in 0 until 5) {
                val fx = s * (0.58f + finger * 0.055f)
                val fy = s * (0.56f + row * 0.058f)
                c.drawOval(fx, fy, fx + s * 0.048f, fy + s * 0.072f, p)
            }
        }
        // Maroon banana flower bract hanging underneath
        p.color = 0xFF6E1A2A.toInt()
        c.drawOval(s * 0.67f, s * 0.80f, s * 0.79f, s * 0.96f, p)
    }

    private fun drawRockLogLitter(c: Canvas, s: Float, rng: SeededRng) {
        c.drawColor(0xFF7B442A.toInt())
        val p = Paint(Paint.ANTI_ALIAS_FLAG)
        for (i in 0 until 210) {
            val x = rng.range(0f, s)
            val y = rng.range(0f, s)
            val r = rng.range(8f, 36f)
            p.color = when (rng.nextInt(4)) {
                0 -> 0xFF5D311E.toInt()
                1 -> 0xFF945232.toInt()
                2 -> 0xFF3E5A25.toInt() // Damp Kerala monsoon moss
                else -> 0xFF684A2E.toInt()
            }
            p.alpha = rng.range(95f, 195f).toInt()
            c.drawCircle(x, y, r, p)
        }
        // Fallen dry leaves & twigs
        for (i in 0 until 65) {
            val col = if (i % 3 == 0) 0xFF8C6429.toInt() else 0xFF5B3F1A.toInt()
            drawLeafShape(c, rng.range(0f, s), rng.range(0f, s), rng.range(24f, 44f), rng.range(10f, 18f), rng.range(0f, 6.28f), col, null)
        }
    }

    private fun drawFarForestWall(c: Canvas, s: Float, rng: SeededRng) {
        val p = Paint(Paint.ANTI_ALIAS_FLAG)
        // 4 natural multi-layered Kerala trees in sunlit tropical daylight tones matching LOD0/LOD1/LOD2
        val colWidth = s * 0.25f
        val leafPalette = intArrayOf(
            0xFF1B3F16.toInt(), 0xFF254E1E.toInt(), 0xFF315E25.toInt(),
            0xFF3E6F2D.toInt(), 0xFF4D7F35.toInt(), 0xFF5E8E3E.toInt()
        )
        for (col in 0 until 4) {
            val cx = (col + 0.5f) * colWidth
            val trunkW = colWidth * 0.11f
            val trunkTopY = s * (if (col == 2) 0.26f else 0.42f)
            p.style = Paint.Style.FILL
            p.color = 0xFF564436.toInt()
            c.drawRect(cx - trunkW * 0.5f, trunkTopY, cx + trunkW * 0.5f, s * 0.98f, p)
            p.color = 0xFF705B49.toInt()
            c.drawRect(cx - trunkW * 0.5f, trunkTopY, cx - trunkW * 0.08f, s * 0.98f, p)
            p.style = Paint.Style.STROKE
            p.strokeWidth = 5.0f
            p.color = 0xFF4E3D2F.toInt()
            c.drawLine(cx, trunkTopY + 18f, cx - colWidth * 0.24f, trunkTopY - 22f, p)
            c.drawLine(cx, trunkTopY + 14f, cx + colWidth * 0.24f, trunkTopY - 26f, p)
            p.style = Paint.Style.FILL

            for (u in 0 until 20) {
                val ux = cx + rng.range(-colWidth * 0.36f, colWidth * 0.36f)
                val uy = s * rng.range(0.80f, 0.96f)
                drawLeafShape(c, ux, uy, rng.range(20f, 34f), rng.range(10f, 16f), rng.range(-1.4f, 1.4f), leafPalette[rng.nextInt(4)], null)
            }

            if (col == 2) {
                for (l in 0 until 48) {
                    val ang = rng.range(0f, (PI * 2.0).toFloat())
                    val rad = sqrt(rng.nextFloat())
                    val lx = cx + cos(ang) * rad * colWidth * 0.38f
                    val ly = s * 0.62f + sin(ang) * rad * s * 0.16f
                    val shade = if (ly < s * 0.58f) 2 + rng.nextInt(3) else rng.nextInt(3)
                    drawLeafShape(c, lx, ly, rng.range(20f, 36f), rng.range(10f, 16f), ang, leafPalette[shade], null, microShadow = true)
                }
                val palmY = s * 0.22f
                for (fr in 0 until 18) {
                    val a = (fr / 18f) * (PI * 2.0).toFloat()
                    val fLen = colWidth * rng.range(0.36f, 0.45f)
                    val ex = cx + cos(a) * fLen
                    val ey = palmY + sin(a) * fLen * 0.72f + 10f
                    p.style = Paint.Style.STROKE
                    p.color = 0xFF7B983B.toInt()
                    p.strokeWidth = 2.8f
                    c.drawLine(cx, palmY, ex, ey, p)
                    p.style = Paint.Style.FILL
                    for (seg in 1..7) {
                        val t = seg / 7f
                        val mx = cx + (ex - cx) * t
                        val my = palmY + (ey - palmY) * t
                        drawLeafShape(c, mx, my, 18f, 6.2f, a + 1.1f, leafPalette[2 + (fr % 4)], null)
                        drawLeafShape(c, mx, my, 18f, 6.2f, a - 1.1f, leafPalette[1 + (fr % 4)], null)
                    }
                }
            } else {
                // Irregular multi-lobe natural tropical tree crown (5 offset sub-clusters, zero egg/oval look!)
                val lobes = arrayOf(
                    Pair(0f, -0.14f), Pair(-0.24f, -0.04f), Pair(0.24f, -0.05f),
                    Pair(-0.15f, 0.08f), Pair(0.16f, 0.07f)
                )
                for (li in lobes.indices) {
                    val lcx = cx + lobes[li].first * colWidth
                    val lcy = s * 0.44f + lobes[li].second * s
                    for (l in 0 until 24) {
                        val phi = l * 2.39996f + col * 1.1f + li * 0.7f
                        val rad = sqrt((l + 0.5f) / 24f)
                        val lx = lcx + cos(phi) * rad * colWidth * 0.25f
                        val ly = lcy + sin(phi) * rad * s * 0.12f
                        val shadeIdx = when {
                            l < 8 -> rng.nextInt(2)
                            ly < lcy - s * 0.03f -> 3 + rng.nextInt(3)
                            else -> 1 + rng.nextInt(3)
                        }
                        val lLen = rng.range(18f, 32f)
                        val lWid = lLen * rng.range(0.42f, 0.56f)
                        drawLeafShape(c, lx, ly, lLen, lWid, phi + rng.range(-0.4f, 0.4f), leafPalette[shadeIdx], null, microShadow = l >= 8)
                    }
                }
            }
        }
    }

    private fun drawPaddyBundTexture(c: Canvas, s: Float, rng: SeededRng) {
        c.drawColor(0xFF4F7C22.toInt())
        val p = Paint(Paint.ANTI_ALIAS_FLAG)
        for (i in 0 until 320) {
            val x = rng.range(0f, s)
            val y = rng.range(0f, s)
            p.color = when (rng.nextInt(4)) {
                0 -> 0xFF66982A.toInt()
                1 -> 0xFF7CB034.toInt()
                2 -> 0xFF3E6819.toInt()
                else -> 0xFF93B83F.toInt()
            }
            p.strokeWidth = rng.range(2f, 4.5f)
            c.drawLine(x, y, x + rng.range(-6f, 6f), y - rng.range(16f, 36f), p)
        }
        // Earthen raised varambu bund strip across the middle
        p.color = 0xFF6B4C2E.toInt()
        c.drawRect(0f, s * 0.44f, s, s * 0.56f, p)
        for (i in 0 until 90) {
            p.color = if (i % 2 == 0) 0xFF477220.toInt() else 0xFF83603A.toInt()
            c.drawCircle(rng.range(0f, s), rng.range(s * 0.43f, s * 0.57f), rng.range(4f, 12f), p)
        }
    }

    private fun drawRainTreeCanopy(c: Canvas, s: Float, rng: SeededRng) {
        // Deep lush bipinnate Rain Tree (Mazhamaram) spray + delicate pink-white powderpuff blooms
        drawFeatheryPinnateLeaves(c, s, rng)
        val p = Paint(Paint.ANTI_ALIAS_FLAG)
        for (i in 0 until 46) {
            val ang = rng.range(0f, (PI * 2.0).toFloat())
            val rad = sqrt(rng.nextFloat()) * s * 0.40f
            val cx = s * 0.5f + cos(ang) * rad
            val cy = s * 0.5f + sin(ang) * rad
            val r = rng.range(9f, 16f)
            // Soft pink filament halo
            p.color = 0xFFF28FB0.toInt()
            p.alpha = 225
            for (ray in 0 until 9) {
                val ra = ray * (PI * 2.0 / 9.0).toFloat()
                p.strokeWidth = 2.0f
                c.drawLine(cx, cy, cx + cos(ra) * r, cy + sin(ra) * r, p)
            }
            // Pale cream-white puff center
            p.color = 0xFFFFF1F5.toInt()
            c.drawCircle(cx, cy, r * 0.42f, p)
        }
    }

    private fun drawCreeperVineCutout(c: Canvas, s: Float, rng: SeededRng) {
        val p = Paint(Paint.ANTI_ALIAS_FLAG)
        val greens = intArrayOf(
            0xFF215B1B.toInt(), 0xFF2E7124.toInt(), 0xFF428B30.toInt(), 0xFF569E3B.toInt(), 0xFF1A4B16.toInt()
        )
        // Multiple draping / climbing tropical Kerala pothos & morning-glory vine strands
        val strands = 8
        for (st in 0 until strands) {
            val baseX = s * (0.10f + st * 0.115f)
            var px = baseX
            var py = s * 0.04f
            p.color = 0xFF3A5220.toInt()
            p.strokeWidth = 3.8f
            for (seg in 1..14) {
                val nx = baseX + sin(seg * 0.72f + st * 1.1f) * 26f
                val ny = s * (0.04f + seg * 0.066f)
                c.drawLine(px, py, nx, ny, p)
                // Heart-shaped creeper leaves alternating along each vine strand
                val side = if (seg % 2 == 0) 1f else -1f
                drawLeafShape(
                    c,
                    nx + side * 18f,
                    ny,
                    rng.range(38f, 64f),
                    rng.range(26f, 44f),
                    side * 0.85f + rng.range(-0.25f, 0.25f),
                    greens[rng.nextInt(greens.size)],
                    0xFF79B84E.toInt()
                )
                px = nx
                py = ny
            }
        }
        // Subtle wild purple-blue tropical creeper blossoms
        for (fl in 0 until 9) {
            val fx = rng.range(s * 0.14f, s * 0.86f)
            val fy = rng.range(s * 0.14f, s * 0.84f)
            p.color = 0xFF8B62D6.toInt()
            c.drawCircle(fx, fy, 11f, p)
            p.color = 0xFFF7F0FF.toInt()
            c.drawCircle(fx, fy, 4.5f, p)
        }
    }

    /**
     * Renders a 4 columns × 2 rows = 8 azimuthal angle cylindrical impostor sheet (each tile 128×256 px)
     * so distant (>=150 m) camera-facing billboard trees show realistic 3D parallax, dappled foliage,
     * and species silhouette from any driving angle with ZERO rectangular wall slabs.
     */
    private fun drawImpostor8ViewSheet(c: Canvas, s: Float, rng: SeededRng, layer: Int) {
        val tileW = s * 0.25f
        val tileH = s * 0.50f
        val p = Paint(Paint.ANTI_ALIAS_FLAG)
        // Deep species-differentiated tropical forest palette matching LOD0/LOD1/LOD2
        val leafCols = when (layer) {
            TreeAtlasLayers.LAYER_IMPOSTOR_PALM -> intArrayOf(0xFF26561A.toInt(), 0xFF336B22.toInt(), 0xFF427F2B.toInt(), 0xFF539235.toInt())
            TreeAtlasLayers.LAYER_IMPOSTOR_UMBRELLA -> intArrayOf(0xFF1E4417.toInt(), 0xFF2A5820.toInt(), 0xFF386C29.toInt(), 0xFF497E33.toInt())
            TreeAtlasLayers.LAYER_IMPOSTOR_CONICAL -> intArrayOf(0xFF234719.toInt(), 0xFF315922.toInt(), 0xFF406B2B.toInt(), 0xFF527D35.toInt())
            TreeAtlasLayers.LAYER_IMPOSTOR_BAMBOO -> intArrayOf(0xFF2D591D.toInt(), 0xFF3B6B26.toInt(), 0xFF4C7F2F.toInt(), 0xFF5F923B.toInt())
            else -> intArrayOf(0xFF1B4016.toInt(), 0xFF26531E.toInt(), 0xFF346726.toInt(), 0xFF457A30.toInt())
        }

        for (view in 0 until 8) {
            val col = view % 4
            val row = view / 4
            val ox = col * tileW
            val oy = row * tileH
            val az = view * (PI * 0.25).toFloat()
            val leanShift = cos(az) * (tileW * 0.14f)
            val baseX = ox + tileW * 0.50f
            val baseY = oy + tileH * 0.96f

            c.save()
            c.clipRect(ox + 2f, oy + 2f, ox + tileW - 2f, oy + tileH - 2f)

            when (layer) {
                TreeAtlasLayers.LAYER_IMPOSTOR_PALM -> {
                    val crownX = baseX + leanShift * 1.15f
                    val crownY = oy + tileH * 0.22f
                    p.color = 0xFF6D5E4F.toInt()
                    p.style = Paint.Style.STROKE
                    p.strokeWidth = 6.2f
                    p.strokeCap = Paint.Cap.ROUND
                    val path = Path().apply {
                        moveTo(baseX, baseY)
                        quadTo(baseX + leanShift * 0.35f, oy + tileH * 0.58f, crownX, crownY)
                    }
                    c.drawPath(path, p)
                    for (fr in 0 until 15) {
                        val a = az + (fr / 15f) * (PI * 2.0).toFloat()
                        val fx = crownX + cos(a) * tileW * 0.40f
                        val fy = crownY + sin(a) * tileH * 0.15f + 13f
                        p.color = 0xFF7B983B.toInt()
                        p.strokeWidth = 3.0f
                        p.style = Paint.Style.STROKE
                        val fPath = Path().apply {
                            moveTo(crownX, crownY)
                            quadTo((crownX + fx) * 0.5f, crownY - 12f, fx, fy)
                        }
                        c.drawPath(fPath, p)
                        p.style = Paint.Style.FILL
                        for (seg in 1..5) {
                            val t = seg / 5f
                            val mx = crownX + (fx - crownX) * t
                            val my = crownY + (fy - crownY) * t - sin(t * PI).toFloat() * 6f
                            drawLeafShape(c, mx, my, 15f, 5.5f, a + 1.0f, leafCols[fr % leafCols.size], null)
                            drawLeafShape(c, mx, my, 15f, 5.5f, a - 1.0f, leafCols[(fr + 1) % leafCols.size], null)
                        }
                    }
                }
                TreeAtlasLayers.LAYER_IMPOSTOR_BAMBOO -> {
                    for (culm in 0 until 7) {
                        val spread = (culm - 3) * (tileW * 0.085f) + sin(az + culm) * 4f
                        val topX = baseX + spread * 1.75f
                        val topY = oy + tileH * (0.14f + (culm % 3) * 0.06f)
                        p.color = 0xFF78963A.toInt()
                        p.style = Paint.Style.STROKE
                        p.strokeWidth = 3.0f
                        val cPath = Path().apply {
                            moveTo(baseX + spread * 0.22f, baseY)
                            quadTo(baseX + spread * 0.7f, oy + tileH * 0.48f, topX, topY)
                        }
                        c.drawPath(cPath, p)
                        p.style = Paint.Style.FILL
                        for (cl in 0 until 10) {
                            val t = 0.34f + cl * 0.072f
                            val lx = baseX + spread * (0.3f + 1.45f * t) + rng.range(-10f, 10f)
                            val ly = oy + tileH * (0.95f - t * 0.76f) + rng.range(-8f, 8f)
                            drawLeafShape(c, lx, ly, 20f, 6.5f, rng.range(-1.4f, 1.4f), leafCols[(culm + cl) % leafCols.size], null)
                        }
                    }
                }
                else -> {
                    val trunkTopY = oy + when (layer) {
                        TreeAtlasLayers.LAYER_IMPOSTOR_CONICAL -> tileH * 0.44f
                        TreeAtlasLayers.LAYER_IMPOSTOR_UMBRELLA -> tileH * 0.58f
                        else -> tileH * 0.56f
                    }
                    val trunkTopX = baseX + leanShift * 0.55f
                    p.color = 0xFF5C4B3D.toInt()
                    p.style = Paint.Style.STROKE
                    p.strokeWidth = if (layer == TreeAtlasLayers.LAYER_IMPOSTOR_UMBRELLA) 8.0f else 9.0f
                    p.strokeCap = Paint.Cap.ROUND
                    c.drawLine(baseX, baseY, trunkTopX, trunkTopY, p)
                    p.strokeWidth = 4.2f
                    val branchTipsX = FloatArray(5)
                    val branchTipsY = FloatArray(5)
                    val ryCenter = when (layer) {
                        TreeAtlasLayers.LAYER_IMPOSTOR_UMBRELLA -> oy + tileH * 0.34f
                        TreeAtlasLayers.LAYER_IMPOSTOR_CONICAL -> oy + tileH * 0.36f
                        else -> oy + tileH * 0.38f
                    }
                    for (br in 0 until 5) {
                        val bAng = az + br * 1.25f
                        val spreadW = if (layer == TreeAtlasLayers.LAYER_IMPOSTOR_UMBRELLA) tileW * 0.30f else tileW * 0.24f
                        branchTipsX[br] = trunkTopX + cos(bAng) * spreadW
                        branchTipsY[br] = ryCenter + sin(bAng * 1.4f) * tileH * 0.10f - (if (br == 0) tileH * 0.08f else 0f)
                        c.drawLine(trunkTopX, trunkTopY, branchTipsX[br], branchTipsY[br], p)
                    }
                    p.style = Paint.Style.FILL
                    val leavesTotal = if (layer == TreeAtlasLayers.LAYER_IMPOSTOR_UMBRELLA) 105 else 95
                    for (bi in 0 until leavesTotal) {
                        val tipIdx = bi % 5
                        val phi = bi * 2.399f + az
                        val rad = sqrt(((bi / 5) + 0.5f) / (leavesTotal / 5f))
                        val rxSpread = tileW * (if (layer == TreeAtlasLayers.LAYER_IMPOSTOR_UMBRELLA) 0.21f else 0.19f)
                        val rySpan = tileH * (if (layer == TreeAtlasLayers.LAYER_IMPOSTOR_UMBRELLA) 0.10f else 0.13f)
                        val cx = branchTipsX[tipIdx] + cos(phi) * rad * rxSpread
                        val cy = branchTipsY[tipIdx] + sin(phi) * rad * rySpan
                        val shadeIdx = when {
                            bi < leavesTotal / 3 -> 0
                            cy < ryCenter - tileH * 0.07f -> 3
                            cy < ryCenter + tileH * 0.04f -> 2
                            else -> 1
                        }
                        val lLen = rng.range(15f, 26f)
                        val lWid = lLen * rng.range(0.42f, 0.56f)
                        drawLeafShape(c, cx, cy, lLen, lWid, phi + rng.range(-0.45f, 0.45f), leafCols[shadeIdx], null, microShadow = bi >= leavesTotal / 3)
                    }
                }
            }
            c.restore()
        }
    }
}
