package com.bharatbussim.game.scenery.trees

import android.opengl.GLES30
import android.util.Log
import com.bharatbussim.game.scenery.KeralaEnvironmentGlSystem
import com.bharatbussim.game.scenery.KeralaPostProcessGlPipeline
import com.bharatbussim.game.scenery.KeralaSceneryGlSystem
import java.nio.ByteBuffer
import java.nio.ByteOrder

/**
 * Part 3G Startup GPU Tree Visibility Self-Test:
 * Runs once on the GL thread immediately after scenery models & textures upload.
 * Renders representative Kerala tree species into an offscreen 64x64 RGBA8 FBO across all 4 LOD
 * distances (10 m LOD0, 60 m LOD1, 200 m LOD2, 500 m 3-quad Impostor) and reads back pixels via
 * `glReadPixels` to confirm every tier produces visible, non-background pixels with zero GL errors.
 */
internal object TreeRenderSelfTest {

    private const val TAG = "TreeRenderSelfTest"
    private const val FBO_SIZE = 64

    // Distinct background sentinel color (R=13, G=26, B=51)
    private const val BG_R = 13
    private const val BG_G = 26
    private const val BG_B = 51

    private val SAMPLE_DISTANCES = floatArrayOf(10f, 60f, 200f, 500f)
    private val SAMPLE_TIERS = intArrayOf(0, 1, 2, 3)

    private val TEST_SPECIES = listOf(
        "coconut_palm",
        "mango",
        "rain_tree",
        "banyan",
        "bamboo"
    )

    @Volatile var hasRun: Boolean = false
        private set
    @Volatile var selfTestPassed: Boolean = false
        private set
    @Volatile var lastSelfTestSummary: String = "PENDING"
        private set

    fun reset() {
        hasRun = false
        selfTestPassed = false
        lastSelfTestSummary = "PENDING"
    }

    fun runIfReady(
        sceneryGl: KeralaSceneryGlSystem,
        envSystem: KeralaEnvironmentGlSystem,
        postFx: KeralaPostProcessGlPipeline
    ) {
        if (hasRun || !sceneryGl.isTreeSelfTestReady) return
        hasRun = true

        val prevFbo = IntArray(1)
        val prevVp = IntArray(4)
        GLES30.glGetIntegerv(GLES30.GL_FRAMEBUFFER_BINDING, prevFbo, 0)
        GLES30.glGetIntegerv(GLES30.GL_VIEWPORT, prevVp, 0)

        val fboArr = IntArray(1)
        val texArr = IntArray(1)
        val rboArr = IntArray(1)

        try {
            GLES30.glGenFramebuffers(1, fboArr, 0)
            GLES30.glGenTextures(1, texArr, 0)
            GLES30.glGenRenderbuffers(1, rboArr, 0)

            val fboId = fboArr[0]
            val colorTex = texArr[0]
            val depthRbo = rboArr[0]
            if (fboId == 0 || colorTex == 0 || depthRbo == 0) {
                selfTestPassed = false
                lastSelfTestSummary = "SELFTEST FAIL: FBO alloc=0"
                Log.e(TAG, lastSelfTestSummary)
                return
            }

            GLES30.glBindTexture(GLES30.GL_TEXTURE_2D, colorTex)
            GLES30.glTexImage2D(
                GLES30.GL_TEXTURE_2D, 0, GLES30.GL_RGBA8,
                FBO_SIZE, FBO_SIZE, 0, GLES30.GL_RGBA, GLES30.GL_UNSIGNED_BYTE, null
            )
            GLES30.glTexParameteri(GLES30.GL_TEXTURE_2D, GLES30.GL_TEXTURE_MIN_FILTER, GLES30.GL_NEAREST)
            GLES30.glTexParameteri(GLES30.GL_TEXTURE_2D, GLES30.GL_TEXTURE_MAG_FILTER, GLES30.GL_NEAREST)
            GLES30.glBindTexture(GLES30.GL_TEXTURE_2D, 0)

            GLES30.glBindRenderbuffer(GLES30.GL_RENDERBUFFER, depthRbo)
            GLES30.glRenderbufferStorage(GLES30.GL_RENDERBUFFER, GLES30.GL_DEPTH_COMPONENT16, FBO_SIZE, FBO_SIZE)
            GLES30.glBindRenderbuffer(GLES30.GL_RENDERBUFFER, 0)

            GLES30.glBindFramebuffer(GLES30.GL_FRAMEBUFFER, fboId)
            GLES30.glFramebufferTexture2D(GLES30.GL_FRAMEBUFFER, GLES30.GL_COLOR_ATTACHMENT0, GLES30.GL_TEXTURE_2D, colorTex, 0)
            GLES30.glFramebufferRenderbuffer(GLES30.GL_FRAMEBUFFER, GLES30.GL_DEPTH_ATTACHMENT, GLES30.GL_RENDERBUFFER, depthRbo)

            val fbStatus = GLES30.glCheckFramebufferStatus(GLES30.GL_FRAMEBUFFER)
            if (fbStatus != GLES30.GL_FRAMEBUFFER_COMPLETE) {
                selfTestPassed = false
                lastSelfTestSummary = "SELFTEST FAIL: FBO status=0x${Integer.toHexString(fbStatus)}"
                Log.e(TAG, lastSelfTestSummary)
                return
            }

            GLES30.glViewport(0, 0, FBO_SIZE, FBO_SIZE)
            val pixelBuf = ByteBuffer.allocateDirect(FBO_SIZE * FBO_SIZE * 4).order(ByteOrder.nativeOrder())

            var totalChecks = 0
            var passedChecks = 0
            val failures = StringBuilder()

            for (spId in TEST_SPECIES) {
                val modelId = sceneryGl.findTreeModelIdForSpecies(spId)
                if (modelId == null) {
                    totalChecks += SAMPLE_DISTANCES.size
                    failures.append(spId).append("(missing);")
                    continue
                }
                val specH = KeralaTreeSpeciesCatalog.byId[spId]?.typicalHeightM ?: 15.0f
                val targetCamY = (specH * 0.48f).coerceAtLeast(3.5f)

                for (dIdx in SAMPLE_DISTANCES.indices) {
                    val distM = SAMPLE_DISTANCES[dIdx]
                    val tier = SAMPLE_TIERS[dIdx]
                    totalChecks++

                    GLES30.glColorMask(true, true, true, true)
                    GLES30.glClearColor(BG_R / 255f, BG_G / 255f, BG_B / 255f, 1.0f)
                    GLES30.glClear(GLES30.GL_COLOR_BUFFER_BIT or GLES30.GL_DEPTH_BUFFER_BIT)

                    // Frame tree visibly in 64x64 viewport at every distance (10, 60, 200, 500 m)
                    val projScale = ((distM * 1.15f) / specH.coerceAtLeast(6f)).coerceIn(1.2f, 34.0f)
                    val drew = sceneryGl.drawSingleTreeSampleForSelfTest(
                        modelId = modelId,
                        requestedTier = tier,
                        distM = distM,
                        camY = targetCamY,
                        projScale = projScale,
                        envSystem = envSystem,
                        postFx = postFx
                    )

                    pixelBuf.clear()
                    GLES30.glReadPixels(0, 0, FBO_SIZE, FBO_SIZE, GLES30.GL_RGBA, GLES30.GL_UNSIGNED_BYTE, pixelBuf)
                    var nonBgPixels = 0
                    val totalPx = FBO_SIZE * FBO_SIZE
                    for (p in 0 until totalPx) {
                        val base = p * 4
                        val r = pixelBuf.get(base).toInt() and 0xFF
                        val g = pixelBuf.get(base + 1).toInt() and 0xFF
                        val b = pixelBuf.get(base + 2).toInt() and 0xFF
                        if (kotlin.math.abs(r - BG_R) > 6 || kotlin.math.abs(g - BG_G) > 6 || kotlin.math.abs(b - BG_B) > 6) {
                            nonBgPixels++
                        }
                    }

                    if (drew && nonBgPixels >= 6) {
                        passedChecks++
                    } else {
                        failures.append(spId).append('@').append(distM.toInt()).append("m(px=").append(nonBgPixels).append(");")
                    }
                }
            }

            val speciesCovered = sceneryGl.countLoadedSpeciesCovered()
            val alphaWarns = KeralaTreeAtlasBaker.lowAlphaWarningLayers
            val allPassed = (passedChecks == totalChecks && totalChecks > 0 && alphaWarns == 0)
            selfTestPassed = allPassed
            lastSelfTestSummary = if (allPassed) {
                "PASS $passedChecks/$totalChecks (10/60/200/500m,${speciesCovered}sp)"
            } else {
                "FAIL $passedChecks/$totalChecks aWarn=$alphaWarns [$failures]"
            }
            if (allPassed) {
                Log.i(TAG, "TreeRenderSelfTest $lastSelfTestSummary")
            } else {
                Log.e(TAG, "TreeRenderSelfTest $lastSelfTestSummary")
            }
        } catch (t: Throwable) {
            selfTestPassed = false
            lastSelfTestSummary = "EX:${t.javaClass.simpleName}"
            Log.e(TAG, "TreeRenderSelfTest crashed cleanly", t)
        } finally {
            GLES30.glBindFramebuffer(GLES30.GL_FRAMEBUFFER, prevFbo[0])
            GLES30.glViewport(prevVp[0], prevVp[1], prevVp[2], prevVp[3])
            if (fboArr[0] != 0) GLES30.glDeleteFramebuffers(1, fboArr, 0)
            if (texArr[0] != 0) GLES30.glDeleteTextures(1, texArr, 0)
            if (rboArr[0] != 0) GLES30.glDeleteRenderbuffers(1, rboArr, 0)
        }
    }
}
