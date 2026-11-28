package com.bharatbussim.game.scenery

import android.opengl.GLES30
import android.util.Log
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.max
import kotlin.math.min

/**
 * Hardware ETC2 Block Compression + Complete CPU Mipmap Chain Helper (GLES 3.0 Guaranteed).
 *
 * Converts uncompressed RGBA8 procedural atlases (Trees/Flora 31x512, Bark Albedo 7x1024,
 * Bark PBR 7x1024, Buildings 32x512, Environment Splat 1024) to native GLES 3.0 ETC2:
 * - `GL_COMPRESSED_RGB8_ETC2` (0x9274): 8 bytes / 4x4 block (8x memory/bandwidth reduction vs RGBA8)
 * - `GL_COMPRESSED_RGBA8_ETC2_EAC` (0x9278): 16 bytes / 4x4 block (4x memory/bandwidth reduction vs RGBA8)
 *
 * OpenGL ES 3.0 does NOT allow `glGenerateMipmap` on compressed internal formats, so full mip chains
 * down to 1x1 are downsampled cleanly on CPU (with alpha-coverage preservation) and uploaded per level.
 */
internal object SceneryCompressedTexHelper {

    private const val TAG = "SceneryETC2"

    const val GL_COMPRESSED_RGB8_ETC2 = 0x9274
    const val GL_COMPRESSED_RGBA8_ETC2_EAC = 0x9278
    private const val GL_TEXTURE_MAX_ANISOTROPY_EXT = 0x84FE

    @Volatile var compressedArrayCount: Int = 0
        private set
    @Volatile var totalArrayCount: Int = 0
        private set
    @Volatile var estimatedVramSavedKb: Long = 0L
        private set
    @Volatile var lastGlErrorCode: Int = 0
        private set
    @Volatile var lastUploadDiagnostics: String = "OK"
        private set

    fun resetMetrics() {
        compressedArrayCount = 0
        totalArrayCount = 0
        estimatedVramSavedKb = 0L
        lastGlErrorCode = 0
        lastUploadDiagnostics = "OK"
    }

    // Standard ETC1/ETC2 intensity modifier pairs (tblIdx 0..7): positive (+small, +large); negative (-small, -large)
    private val ETC_MOD_POS_SMALL = intArrayOf(2, 5, 9, 13, 18, 24, 33, 47)
    private val ETC_MOD_POS_LARGE = intArrayOf(8, 17, 29, 42, 60, 80, 106, 183)

    // Khronos OpenGL ES 3.0 Appendix C.3 EAC Alpha modifier table 0
    private val EAC_TABLE0 = intArrayOf(-3, -6, -9, -15, 2, 5, 8, 14)

    fun mipLevelCount(width: Int, height: Int): Int {
        var m = 1
        var s = max(width, height)
        while (s > 1) {
            s = max(1, s ushr 1)
            m++
        }
        return m
    }

    fun compressedSizeBytes(width: Int, height: Int, withAlpha: Boolean): Int {
        val bx = max(1, (width + 3) ushr 2)
        val by = max(1, (height + 3) ushr 2)
        return bx * by * (if (withAlpha) 16 else 8)
    }

    /**
     * Downsamples ARGB integer image (`w x h`) by 2x into [dstArgb] (`nw x nh`) using box filter.
     * When [preserveAlphaCoverage] is true, boosts mipmap alpha slightly to preserve thin leaf silhouettes.
     */
    fun downsample2xArgb(
        srcArgb: IntArray,
        w: Int,
        h: Int,
        dstArgb: IntArray,
        preserveAlphaCoverage: Boolean = false
    ): Pair<Int, Int> {
        val nw = max(1, w ushr 1)
        val nh = max(1, h ushr 1)
        for (y in 0 until nh) {
            val sy0 = min(h - 1, y shl 1)
            val sy1 = min(h - 1, sy0 + 1)
            val row0 = sy0 * w
            val row1 = sy1 * w
            val dstRow = y * nw
            for (x in 0 until nw) {
                val sx0 = min(w - 1, x shl 1)
                val sx1 = min(w - 1, sx0 + 1)
                val p00 = srcArgb[row0 + sx0]
                val p10 = srcArgb[row0 + sx1]
                val p01 = srcArgb[row1 + sx0]
                val p11 = srcArgb[row1 + sx1]

                val a0 = (p00 ushr 24) and 0xFF
                val a1 = (p10 ushr 24) and 0xFF
                val a2 = (p01 ushr 24) and 0xFF
                val a3 = (p11 ushr 24) and 0xFF
                var a = (a0 + a1 + a2 + a3 + 2) ushr 2
                if (preserveAlphaCoverage && a in 24..215) {
                    val maxA = max(max(a0, a1), max(a2, a3))
                    a = min(255, (a * 3 + maxA) ushr 2)
                }

                // Weight RGB by opaque coverage when filtering cutouts so transparent black never darkens edges
                val r: Int
                val g: Int
                val b: Int
                if (preserveAlphaCoverage) {
                    val wSum = max(1, a0 + a1 + a2 + a3)
                    r = (((p00 ushr 16) and 0xFF) * a0 + ((p10 ushr 16) and 0xFF) * a1 +
                        ((p01 ushr 16) and 0xFF) * a2 + ((p11 ushr 16) and 0xFF) * a3 + (wSum ushr 1)) / wSum
                    g = (((p00 ushr 8) and 0xFF) * a0 + ((p10 ushr 8) and 0xFF) * a1 +
                        ((p01 ushr 8) and 0xFF) * a2 + ((p11 ushr 8) and 0xFF) * a3 + (wSum ushr 1)) / wSum
                    b = ((p00 and 0xFF) * a0 + (p10 and 0xFF) * a1 +
                        (p01 and 0xFF) * a2 + (p11 and 0xFF) * a3 + (wSum ushr 1)) / wSum
                } else {
                    r = (((p00 ushr 16) and 0xFF) + ((p10 ushr 16) and 0xFF) + ((p01 ushr 16) and 0xFF) + ((p11 ushr 16) and 0xFF) + 2) ushr 2
                    g = (((p00 ushr 8) and 0xFF) + ((p10 ushr 8) and 0xFF) + ((p01 ushr 8) and 0xFF) + ((p11 ushr 8) and 0xFF) + 2) ushr 2
                    b = ((p00 and 0xFF) + (p10 and 0xFF) + (p01 and 0xFF) + (p11 and 0xFF) + 2) ushr 2
                }
                dstArgb[dstRow + x] = (a shl 24) or (r shl 16) or (g shl 8) or b
            }
        }
        return nw to nh
    }

    /**
     * Encodes an entire `width x height` ARGB image into a single tightly packed ETC2 compressed buffer
     * (`RGB8_ETC2` if [withAlpha] == false, `RGBA8_ETC2_EAC` if [withAlpha] == true).
     */
    fun encodeArgbToEtc2(
        argb: IntArray,
        width: Int,
        height: Int,
        withAlpha: Boolean,
        outBuf: ByteBuffer
    ) {
        outBuf.clear()
        val bxCount = max(1, (width + 3) ushr 2)
        val byCount = max(1, (height + 3) ushr 2)
        val blkR = IntArray(16)
        val blkG = IntArray(16)
        val blkB = IntArray(16)
        val blkA = IntArray(16)
        val blkL = IntArray(16)

        for (by in 0 until byCount) {
            val yBase = by shl 2
            for (bx in 0 until bxCount) {
                val xBase = bx shl 2
                // Extract 4x4 block in column-major order (idx = x * 4 + y)
                var minA = 255
                var maxA = 0
                for (lx in 0 until 4) {
                    val sx = min(width - 1, xBase + lx)
                    for (ly in 0 until 4) {
                        val sy = min(height - 1, yBase + ly)
                        val p = argb[sy * width + sx]
                        val i = (lx shl 2) or ly
                        val r = (p ushr 16) and 0xFF
                        val g = (p ushr 8) and 0xFF
                        val b = p and 0xFF
                        val a = (p ushr 24) and 0xFF
                        blkR[i] = r
                        blkG[i] = g
                        blkB[i] = b
                        blkA[i] = a
                        blkL[i] = (r * 77 + g * 150 + b * 29) ushr 8
                        if (a < minA) minA = a
                        if (a > maxA) maxA = a
                    }
                }
                if (withAlpha) {
                    writeEacAlphaBlock(blkA, minA, maxA, outBuf)
                }
                writeEtcRgbIndividualBlock(blkR, blkG, blkB, blkL, outBuf)
            }
        }
        outBuf.flip()
    }

    private fun writeEacAlphaBlock(blkA: IntArray, minA: Int, maxA: Int, out: ByteBuffer) {
        if (minA == maxA) {
            out.put(minA.toByte())
            if (minA == 0) {
                out.put(0x10.toByte()) // mul = 1, table = 0; index 3 (-15) -> clamp(0 - 15) = 0 exact
                val bits = 0x6DB6DB6DB6DBL // 16x 3-bit code 3 (0b011)
                out.put(((bits ushr 40) and 0xFFL).toByte())
                out.put(((bits ushr 32) and 0xFFL).toByte())
                out.put(((bits ushr 24) and 0xFFL).toByte())
                out.put(((bits ushr 16) and 0xFFL).toByte())
                out.put(((bits ushr 8) and 0xFFL).toByte())
                out.put((bits and 0xFFL).toByte())
            } else {
                // mul = 0 (spec uses 1/8 multiplier); index 4 (+2 * 1/8 -> +0.25 -> truncates/rounds to minA, or clamps at 255)
                out.put(0.toByte())
                val bits = 0x924924924924L // 16x 3-bit code 4 (0b100)
                out.put(((bits ushr 40) and 0xFFL).toByte())
                out.put(((bits ushr 32) and 0xFFL).toByte())
                out.put(((bits ushr 24) and 0xFFL).toByte())
                out.put(((bits ushr 16) and 0xFFL).toByte())
                out.put(((bits ushr 8) and 0xFFL).toByte())
                out.put((bits and 0xFFL).toByte())
            }
            return
        }
        val base = ((minA + maxA + 1) ushr 1).coerceIn(0, 255)
        val span = max(maxA - base, base - minA)
        val mul = max(1, ceil(span / 14.0).toInt()).coerceIn(1, 15)
        out.put(base.toByte())
        out.put(((mul shl 4) and 0xF0).toByte()) // table = 0

        val p0 = (base - 3 * mul).coerceIn(0, 255)
        val p1 = (base - 6 * mul).coerceIn(0, 255)
        val p2 = (base - 9 * mul).coerceIn(0, 255)
        val p3 = (base - 15 * mul).coerceIn(0, 255)
        val p4 = (base + 2 * mul).coerceIn(0, 255)
        val p5 = (base + 5 * mul).coerceIn(0, 255)
        val p6 = (base + 8 * mul).coerceIn(0, 255)
        val p7 = (base + 14 * mul).coerceIn(0, 255)

        var bits48 = 0L
        for (i in 0 until 16) {
            val a = blkA[i]
            var bestCode = 0
            var bestErr = abs(a - p0)
            val e1 = abs(a - p1); if (e1 < bestErr) { bestErr = e1; bestCode = 1 }
            val e2 = abs(a - p2); if (e2 < bestErr) { bestErr = e2; bestCode = 2 }
            val e3 = abs(a - p3); if (e3 < bestErr) { bestErr = e3; bestCode = 3 }
            val e4 = abs(a - p4); if (e4 < bestErr) { bestErr = e4; bestCode = 4 }
            val e5 = abs(a - p5); if (e5 < bestErr) { bestErr = e5; bestCode = 5 }
            val e6 = abs(a - p6); if (e6 < bestErr) { bestErr = e6; bestCode = 6 }
            val e7 = abs(a - p7); if (e7 < bestErr) { bestCode = 7 }
            bits48 = (bits48 shl 3) or bestCode.toLong()
        }
        out.put(((bits48 ushr 40) and 0xFFL).toByte())
        out.put(((bits48 ushr 32) and 0xFFL).toByte())
        out.put(((bits48 ushr 24) and 0xFFL).toByte())
        out.put(((bits48 ushr 16) and 0xFFL).toByte())
        out.put(((bits48 ushr 8) and 0xFFL).toByte())
        out.put((bits48 and 0xFFL).toByte())
    }

    private fun writeEtcRgbIndividualBlock(
        blkR: IntArray,
        blkG: IntArray,
        blkB: IntArray,
        blkL: IntArray,
        out: ByteBuffer
    ) {
        // Choose flip=0 (vertical 2x4 halves) vs flip=1 (horizontal 4x2 halves) by lowest luminance spread
        var spanFlip0 = 0
        run {
            var mn0 = 255; var mx0 = 0; var mn1 = 255; var mx1 = 0
            for (i in 0 until 8) {
                val l = blkL[i]; if (l < mn0) mn0 = l; if (l > mx0) mx0 = l
            }
            for (i in 8 until 16) {
                val l = blkL[i]; if (l < mn1) mn1 = l; if (l > mx1) mx1 = l
            }
            spanFlip0 = (mx0 - mn0) + (mx1 - mn1)
        }
        var spanFlip1 = 0
        run {
            var mn0 = 255; var mx0 = 0; var mn1 = 255; var mx1 = 0
            for (x in 0 until 4) {
                for (y in 0 until 2) {
                    val l = blkL[(x shl 2) or y]; if (l < mn0) mn0 = l; if (l > mx0) mx0 = l
                }
                for (y in 2 until 4) {
                    val l = blkL[(x shl 2) or y]; if (l < mn1) mn1 = l; if (l > mx1) mx1 = l
                }
            }
            spanFlip1 = (mx0 - mn0) + (mx1 - mn1)
        }
        val flip = if (spanFlip1 < spanFlip0) 1 else 0

        var rSum0 = 0; var gSum0 = 0; var bSum0 = 0
        var rSum1 = 0; var gSum1 = 0; var bSum1 = 0
        if (flip == 0) {
            for (i in 0 until 8) { rSum0 += blkR[i]; gSum0 += blkG[i]; bSum0 += blkB[i] }
            for (i in 8 until 16) { rSum1 += blkR[i]; gSum1 += blkG[i]; bSum1 += blkB[i] }
        } else {
            for (x in 0 until 4) {
                val col = x shl 2
                for (y in 0 until 2) {
                    val i = col or y
                    rSum0 += blkR[i]; gSum0 += blkG[i]; bSum0 += blkB[i]
                }
                for (y in 2 until 4) {
                    val i = col or y
                    rSum1 += blkR[i]; gSum1 += blkG[i]; bSum1 += blkB[i]
                }
            }
        }

        val r0q = ((rSum0 / 8 + 8) ushr 4).coerceIn(0, 15)
        val g0q = ((gSum0 / 8 + 8) ushr 4).coerceIn(0, 15)
        val b0q = ((bSum0 / 8 + 8) ushr 4).coerceIn(0, 15)
        val r1q = ((rSum1 / 8 + 8) ushr 4).coerceIn(0, 15)
        val g1q = ((gSum1 / 8 + 8) ushr 4).coerceIn(0, 15)
        val b1q = ((bSum1 / 8 + 8) ushr 4).coerceIn(0, 15)

        val baseR0 = (r0q shl 4) or r0q
        val baseG0 = (g0q shl 4) or g0q
        val baseB0 = (b0q shl 4) or b0q
        val baseR1 = (r1q shl 4) or r1q
        val baseG1 = (g1q shl 4) or g1q
        val baseB1 = (b1q shl 4) or b1q
        val baseL0 = (baseR0 * 77 + baseG0 * 150 + baseB0 * 29) ushr 8
        val baseL1 = (baseR1 * 77 + baseG1 * 150 + baseB1 * 29) ushr 8

        var bestTbl0 = 0
        var bestErr0 = Int.MAX_VALUE
        var bestTbl1 = 0
        var bestErr1 = Int.MAX_VALUE

        for (t in 0 until 8) {
            val sMod = ETC_MOD_POS_SMALL[t]
            val lMod = ETC_MOD_POS_LARGE[t]
            var err0 = 0
            var err1 = 0
            for (i in 0 until 16) {
                val isSub0 = if (flip == 0) (i < 8) else ((i and 2) == 0)
                val baseL = if (isSub0) baseL0 else baseL1
                val mag = abs(blkL[i] - baseL)
                val dS = abs(mag - sMod)
                val dL = abs(mag - lMod)
                val e = if (dS < dL) dS else dL
                if (isSub0) err0 += e else err1 += e
            }
            if (err0 < bestErr0) { bestErr0 = err0; bestTbl0 = t }
            if (err1 < bestErr1) { bestErr1 = err1; bestTbl1 = t }
        }

        val s0 = ETC_MOD_POS_SMALL[bestTbl0]; val l0 = ETC_MOD_POS_LARGE[bestTbl0]
        val s1 = ETC_MOD_POS_SMALL[bestTbl1]; val l1 = ETC_MOD_POS_LARGE[bestTbl1]

        val p0s0 = (baseL0 + s0).coerceIn(0, 255); val p0l0 = (baseL0 + l0).coerceIn(0, 255)
        val n0s0 = (baseL0 - s0).coerceIn(0, 255); val n0l0 = (baseL0 - l0).coerceIn(0, 255)
        val p1s1 = (baseL1 + s1).coerceIn(0, 255); val p1l1 = (baseL1 + l1).coerceIn(0, 255)
        val n1s1 = (baseL1 - s1).coerceIn(0, 255); val n1l1 = (baseL1 - l1).coerceIn(0, 255)

        var wordLow = 0
        for (i in 0 until 16) {
            val isSub0 = if (flip == 0) (i < 8) else ((i and 2) == 0)
            val target = blkL[i]
            val e0: Int; val e1: Int; val e2: Int; val e3: Int
            if (isSub0) {
                e0 = abs(target - p0s0); e1 = abs(target - p0l0); e2 = abs(target - n0s0); e3 = abs(target - n0l0)
            } else {
                e0 = abs(target - p1s1); e1 = abs(target - p1l1); e2 = abs(target - n1s1); e3 = abs(target - n1l1)
            }
            var bestC = 0; var minE = e0
            if (e1 < minE) { minE = e1; bestC = 1 }
            if (e2 < minE) { minE = e2; bestC = 2 }
            if (e3 < minE) { bestC = 3 }
            val lsb = bestC and 1
            val msb = (bestC ushr 1) and 1
            wordLow = wordLow or (lsb shl i) or (msb shl (16 + i))
        }

        val wordHigh = (r0q shl 28) or (r1q shl 24) or
            (g0q shl 20) or (g1q shl 16) or
            (b0q shl 12) or (b1q shl 8) or
            (bestTbl0 shl 5) or (bestTbl1 shl 2) or flip

        writeIntBE(out, wordHigh)
        writeIntBE(out, wordLow)
    }

    private fun writeIntBE(out: ByteBuffer, v: Int) {
        out.put(((v ushr 24) and 0xFF).toByte())
        out.put(((v ushr 16) and 0xFF).toByte())
        out.put(((v ushr 8) and 0xFF).toByte())
        out.put((v and 0xFF).toByte())
    }

    /**
     * Pure CPU decode helper (used by unit verification tests to verify zero corruption on ETC2 blocks).
     */
    fun decodeBlockRgba(blockBytes: ByteArray, blockOffset: Int, withAlpha: Boolean, outArgb16: IntArray) {
        var off = blockOffset
        val aValues = IntArray(16) { 255 }
        if (withAlpha) {
            val base = blockBytes[off].toInt() and 0xFF
            val mulTbl = blockBytes[off + 1].toInt() and 0xFF
            val mul = (mulTbl ushr 4) and 0xF
            var bits48 = 0L
            for (k in 0 until 6) {
                bits48 = (bits48 shl 8) or (blockBytes[off + 2 + k].toLong() and 0xFFL)
            }
            for (i in 0 until 16) {
                val shift = (15 - i) * 3
                val code = ((bits48 ushr shift) and 7L).toInt()
                aValues[i] = (base + EAC_TABLE0[code] * mul).coerceIn(0, 255)
            }
            off += 8
        }
        val wh = ((blockBytes[off].toInt() and 0xFF) shl 24) or
            ((blockBytes[off + 1].toInt() and 0xFF) shl 16) or
            ((blockBytes[off + 2].toInt() and 0xFF) shl 8) or
            (blockBytes[off + 3].toInt() and 0xFF)
        val wl = ((blockBytes[off + 4].toInt() and 0xFF) shl 24) or
            ((blockBytes[off + 5].toInt() and 0xFF) shl 16) or
            ((blockBytes[off + 6].toInt() and 0xFF) shl 8) or
            (blockBytes[off + 7].toInt() and 0xFF)

        val r0q = (wh ushr 28) and 0xF; val r1q = (wh ushr 24) and 0xF
        val g0q = (wh ushr 20) and 0xF; val g1q = (wh ushr 16) and 0xF
        val b0q = (wh ushr 12) and 0xF; val b1q = (wh ushr 8) and 0xF
        val t0 = (wh ushr 5) and 7; val t1 = (wh ushr 2) and 7
        val flip = wh and 1

        val bR0 = (r0q shl 4) or r0q; val bG0 = (g0q shl 4) or g0q; val bB0 = (b0q shl 4) or b0q
        val bR1 = (r1q shl 4) or r1q; val bG1 = (g1q shl 4) or g1q; val bB1 = (b1q shl 4) or b1q

        for (i in 0 until 16) {
            val x = i ushr 2
            val y = i and 3
            val isSub0 = if (flip == 0) (x < 2) else (y < 2)
            val tbl = if (isSub0) t0 else t1
            val lsb = (wl ushr i) and 1
            val msb = (wl ushr (16 + i)) and 1
            val mag = if (lsb == 0) ETC_MOD_POS_SMALL[tbl] else ETC_MOD_POS_LARGE[tbl]
            val delta = if (msb == 0) mag else -mag
            val r = ((if (isSub0) bR0 else bR1) + delta).coerceIn(0, 255)
            val g = ((if (isSub0) bG0 else bG1) + delta).coerceIn(0, 255)
            val b = ((if (isSub0) bB0 else bB1) + delta).coerceIn(0, 255)
            outArgb16[i] = (aValues[i] shl 24) or (r shl 16) or (g shl 8) or b
        }
    }

    /**
     * Immutable CPU-prebaked ETC2 mipmap payload for an entire `GL_TEXTURE_2D_ARRAY`.
     * Pre-baked on background worker threads across all CPU cores so the GL thread only performs
     * fast `glTexStorage3D` + `glCompressedTexSubImage3D` transfers in a few milliseconds.
     */
    class PrebakedCompressedTexArray(
        val baseSize: Int,
        val layerCount: Int,
        val withAlpha: Boolean,
        val mips: Int,
        val levelWidths: IntArray,
        val levelHeights: IntArray,
        val levelBytes: IntArray,
        val layerMipBuffers: Array<Array<ByteBuffer>>
    )

    private val ENCODE_WORKER_COUNT = Runtime.getRuntime().availableProcessors().coerceIn(2, 8)
    private val encodePool = java.util.concurrent.Executors.newFixedThreadPool(ENCODE_WORKER_COUNT) { r ->
        Thread(r, "Etc2PrebakeWorker").apply { isDaemon = true }
    }

    /**
     * Encodes an entire `layerCount x baseSize x baseSize` texture array and all mip levels down to 1x1
     * in parallel across CPU cores. Safe to call from any background worker thread (0 GL calls).
     */
    fun prebakeCompressedTex2DArray(
        baseSize: Int,
        layerCount: Int,
        withAlpha: Boolean,
        preserveAlphaCoverage: Boolean,
        renderLayerArgbThreadSafe: (layer: Int, outArgb: IntArray) -> Unit
    ): PrebakedCompressedTexArray {
        val mips = mipLevelCount(baseSize, baseSize)
        val levelWidths = IntArray(mips)
        val levelHeights = IntArray(mips)
        val levelBytes = IntArray(mips)
        var tw = baseSize
        var th = baseSize
        for (lvl in 0 until mips) {
            levelWidths[lvl] = tw
            levelHeights[lvl] = th
            levelBytes[lvl] = compressedSizeBytes(tw, th, withAlpha)
            tw = max(1, tw ushr 1)
            th = max(1, th ushr 1)
        }

        val nextLayer = java.util.concurrent.atomic.AtomicInteger(0)
        val layerMipBuffers = Array(layerCount) {
            Array(mips) { lvl ->
                ByteBuffer.allocateDirect(levelBytes[lvl]).order(ByteOrder.BIG_ENDIAN)
            }
        }
        val workerCount = min(ENCODE_WORKER_COUNT, max(1, layerCount))
        val latch = java.util.concurrent.CountDownLatch(workerCount)
        for (wIdx in 0 until workerCount) {
            encodePool.execute {
                try {
                    val bufA = IntArray(baseSize * baseSize)
                    val bufB = IntArray(max(1, (baseSize * baseSize) ushr 2))
                    while (true) {
                        val layer = nextLayer.getAndIncrement()
                        if (layer >= layerCount) break
                        renderLayerArgbThreadSafe(layer, bufA)
                        encodeLayerMipChainFromBaseArgb(
                            baseArgb = bufA,
                            scratchQuarterArgb = bufB,
                            baseSize = baseSize,
                            mips = mips,
                            withAlpha = withAlpha,
                            preserveAlphaCoverage = preserveAlphaCoverage,
                            outMipBuffers = layerMipBuffers[layer]
                        )
                    }
                } finally {
                    latch.countDown()
                }
            }
        }
        latch.await()
        return PrebakedCompressedTexArray(
            baseSize = baseSize,
            layerCount = layerCount,
            withAlpha = withAlpha,
            mips = mips,
            levelWidths = levelWidths,
            levelHeights = levelHeights,
            levelBytes = levelBytes,
            layerMipBuffers = layerMipBuffers
        )
    }

    fun encodeLayerMipChainFromBaseArgb(
        baseArgb: IntArray,
        scratchQuarterArgb: IntArray,
        baseSize: Int,
        mips: Int,
        withAlpha: Boolean,
        preserveAlphaCoverage: Boolean,
        outMipBuffers: Array<ByteBuffer>
    ) {
        var curSrc = baseArgb
        var curDst = scratchQuarterArgb
        var w = baseSize
        var h = baseSize
        for (lvl in 0 until mips) {
            encodeArgbToEtc2(curSrc, w, h, withAlpha, outMipBuffers[lvl])
            if (lvl + 1 < mips) {
                val (nw, nh) = downsample2xArgb(curSrc, w, h, curDst, preserveAlphaCoverage)
                w = nw
                h = nh
                val tmp = curSrc
                curSrc = curDst
                curDst = tmp
            }
        }
    }

    /**
     * Fast GL-thread upload of a [PrebakedCompressedTexArray] using `glTexStorage3D` and
     * `glCompressedTexSubImage3D` (completes in a few milliseconds on the GL thread).
     */
    fun uploadPrebakedCompressedTex2DArray(
        prebaked: PrebakedCompressedTexArray,
        maxAnisotropy: Float
    ): Int {
        totalArrayCount++
        val ids = IntArray(1)
        GLES30.glGenTextures(1, ids, 0)
        val texId = ids[0]
        if (texId == 0) return 0

        while (GLES30.glGetError() != GLES30.GL_NO_ERROR) {
            // drain stale GL errors
        }

        val baseSize = prebaked.baseSize
        val layerCount = prebaked.layerCount
        val withAlpha = prebaked.withAlpha
        val mips = prebaked.mips
        val internalFmt = if (withAlpha) GL_COMPRESSED_RGBA8_ETC2_EAC else GL_COMPRESSED_RGB8_ETC2
        val fmtName = if (withAlpha) "RGBA8_ETC2_EAC" else "RGB8_ETC2"

        GLES30.glBindTexture(GLES30.GL_TEXTURE_2D_ARRAY, texId)
        GLES30.glTexStorage3D(
            GLES30.GL_TEXTURE_2D_ARRAY,
            mips,
            internalFmt,
            baseSize,
            baseSize,
            layerCount
        )
        var glErr = GLES30.glGetError()
        var ok = (glErr == GLES30.GL_NO_ERROR)
        if (!ok) {
            lastGlErrorCode = glErr
            lastUploadDiagnostics = "$fmtName glTexStorage3D err=0x${Integer.toHexString(glErr)} (${baseSize}x${baseSize}x$layerCount mips=$mips)"
            Log.e(TAG, lastUploadDiagnostics)
        }

        if (ok) {
            outer@ for (layer in 0 until layerCount) {
                val mipBufs = prebaked.layerMipBuffers[layer]
                for (lvl in 0 until mips) {
                    val w = prebaked.levelWidths[lvl]
                    val h = prebaked.levelHeights[lvl]
                    val lvlBytes = prebaked.levelBytes[lvl]
                    val compBuf = mipBufs[lvl]
                    compBuf.position(0)
                    compBuf.limit(lvlBytes)
                    GLES30.glCompressedTexSubImage3D(
                        GLES30.GL_TEXTURE_2D_ARRAY,
                        lvl,
                        0, 0, layer,
                        w, h, 1,
                        internalFmt,
                        lvlBytes,
                        compBuf
                    )
                    val mipErr = GLES30.glGetError()
                    if (mipErr != GLES30.GL_NO_ERROR) {
                        ok = false
                        lastGlErrorCode = mipErr
                        lastUploadDiagnostics = "$fmtName subImage err=0x${Integer.toHexString(mipErr)} layer=$layer lvl=$lvl ${w}x$h"
                        Log.e(TAG, lastUploadDiagnostics)
                        break@outer
                    }
                }
            }
            if (ok) {
                GLES30.glTexParameteri(GLES30.GL_TEXTURE_2D_ARRAY, GLES30.GL_TEXTURE_BASE_LEVEL, 0)
                GLES30.glTexParameteri(GLES30.GL_TEXTURE_2D_ARRAY, GLES30.GL_TEXTURE_MAX_LEVEL, mips - 1)
                GLES30.glTexParameteri(GLES30.GL_TEXTURE_2D_ARRAY, GLES30.GL_TEXTURE_MIN_FILTER, GLES30.GL_LINEAR_MIPMAP_LINEAR)
                GLES30.glTexParameteri(GLES30.GL_TEXTURE_2D_ARRAY, GLES30.GL_TEXTURE_MAG_FILTER, GLES30.GL_LINEAR)
                GLES30.glTexParameteri(GLES30.GL_TEXTURE_2D_ARRAY, GLES30.GL_TEXTURE_WRAP_S, GLES30.GL_REPEAT)
                GLES30.glTexParameteri(GLES30.GL_TEXTURE_2D_ARRAY, GLES30.GL_TEXTURE_WRAP_T, GLES30.GL_REPEAT)
                if (maxAnisotropy > 1.0f) {
                    GLES30.glTexParameterf(GLES30.GL_TEXTURE_2D_ARRAY, GL_TEXTURE_MAX_ANISOTROPY_EXT, maxAnisotropy)
                }
                glErr = GLES30.glGetError()
                GLES30.glBindTexture(GLES30.GL_TEXTURE_2D_ARRAY, 0)
                if (glErr == GLES30.GL_NO_ERROR) {
                    compressedArrayCount++
                    val rawBytes = baseSize.toLong() * baseSize * layerCount * 4L * 4L / 3L
                    val compBytes = if (withAlpha) rawBytes / 4L else rawBytes / 8L
                    estimatedVramSavedKb += (rawBytes - compBytes) / 1024L
                    lastUploadDiagnostics = "$fmtName OK (${baseSize}x${baseSize}x$layerCount mips=$mips)"
                    return texId
                } else {
                    lastGlErrorCode = glErr
                    lastUploadDiagnostics = "$fmtName param err=0x${Integer.toHexString(glErr)}"
                    Log.e(TAG, lastUploadDiagnostics)
                }
            }
        }

        Log.w(TAG, "Compressed ETC2 array (${baseSize}x${baseSize}x$layerCount) fell back to RGBA8: $lastUploadDiagnostics")
        GLES30.glBindTexture(GLES30.GL_TEXTURE_2D_ARRAY, 0)
        GLES30.glDeleteTextures(1, ids, 0)
        return 0
    }

    /**
     * Uploads an entire `GL_TEXTURE_2D_ARRAY` compressed as ETC2 (`RGB8_ETC2` or `RGBA8_ETC2_EAC`)
     * with complete CPU-generated mipmap chain down to 1x1. Falls back to `RGBA8` if any GL error occurs.
     */
    fun uploadCompressedTex2DArray(
        baseSize: Int,
        layerCount: Int,
        withAlpha: Boolean,
        preserveAlphaCoverage: Boolean,
        maxAnisotropy: Float,
        renderLayerArgb: (layer: Int, outArgb: IntArray) -> Unit
    ): Int {
        val renderLock = Any()
        val prebaked = prebakeCompressedTex2DArray(
            baseSize = baseSize,
            layerCount = layerCount,
            withAlpha = withAlpha,
            preserveAlphaCoverage = preserveAlphaCoverage
        ) { layer, outArgb ->
            synchronized(renderLock) {
                renderLayerArgb(layer, outArgb)
            }
        }
        return uploadPrebakedCompressedTex2DArray(prebaked, maxAnisotropy)
    }
}
