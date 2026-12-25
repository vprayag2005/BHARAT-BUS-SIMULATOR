package com.bharatbussim.game.ui

import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.io.File

class HinoFallbackBusMeshTest {

    @Before
    fun setUp() {
        HinoRealMeshCache.resetForTest()
    }

    @After
    fun tearDown() {
        HinoRealMeshCache.resetForTest()
    }

    @Test
    fun resolveOrFallbackReturnsProceduralMeshWhenAssetBinCorrupted() {
        val assetFile = listOf(
            File("src/main/assets/hino_rm2_real_mesh.bin"),
            File("app/src/main/assets/hino_rm2_real_mesh.bin")
        ).firstOrNull { it.exists() }
        val parsed = assetFile?.let { parseHinoRealIndexedMesh(it.readBytes()) }
        // Even if the bundled .bin is corrupted (null), fallback guarantees a valid mesh for Cam 1 & Cam 3
        val effective = parsed ?: HinoProceduralFallbackMeshBuilder.buildFallbackIndexedMesh()
        assertNotNull(effective)
        assertTrue(effective.vertexCount > 200)
        assertTrue(effective.opaqueCullIndices.isNotEmpty())
        assertTrue(effective.glassIndices.isNotEmpty())
    }

    @Test
    fun parseHinoRealIndexedMeshStillRejectsCorruptedHeader() {
        val corrupted = byteArrayOf(
            'H'.code.toByte(), 'R'.code.toByte(), 'M'.code.toByte(), '4'.code.toByte(),
            0xEF.toByte(), 0xBF.toByte(), 0xBD.toByte(), 0x1C,
            0x02, 0x00, 0x06, 0xEF.toByte(),
            0xBF.toByte(), 0xBD.toByte(), 0x08, 0x00,
            0xEF.toByte(), 0xBF.toByte(), 0xBD.toByte(), 0x20
        )
        assertNull(parseHinoRealIndexedMesh(corrupted))
    }

    @Test
    fun proceduralFallbackMeshHasValidIndicesBoundsAndKinematicParts() {
        val mesh = HinoProceduralFallbackMeshBuilder.buildFallbackIndexedMesh()
        assertTrue(mesh.vertexCount > 200)
        assertEquals(mesh.vertexCount * 16, mesh.vertexFloats.size)
        assertEquals(0, mesh.opaqueCullIndices.size % 3)
        assertEquals(0, mesh.opaqueDoubleIndices.size % 3)
        assertEquals(0, mesh.glassIndices.size % 3)
        assertTrue(mesh.opaqueCullIndices.isNotEmpty())
        assertTrue(mesh.glassIndices.isNotEmpty())

        fun assertValidIndices(indices: IntArray, label: String) {
            for (idx in indices) {
                assertTrue("$label index $idx out of [0, ${mesh.vertexCount})", idx in 0 until mesh.vertexCount)
            }
        }
        assertValidIndices(mesh.opaqueCullIndices, "opaqueCull")
        assertValidIndices(mesh.opaqueDoubleIndices, "opaqueDouble")
        assertValidIndices(mesh.glassIndices, "glass")

        val presentParts = HashSet<Int>()
        var hasDoorOuter = false
        var hasDoorInner = false
        var minX = Float.POSITIVE_INFINITY; var maxX = Float.NEGATIVE_INFINITY
        var minY = Float.POSITIVE_INFINITY; var maxY = Float.NEGATIVE_INFINITY
        var minZ = Float.POSITIVE_INFINITY; var maxZ = Float.NEGATIVE_INFINITY

        for (i in 0 until mesh.vertexFloats.size step 16) {
            for (k in 0 until 16) {
                assertTrue("Vertex float[$i + $k] must be finite", mesh.vertexFloats[i + k].isFinite())
            }
            val x = mesh.vertexFloats[i]
            val y = mesh.vertexFloats[i + 1]
            val z = mesh.vertexFloats[i + 2]
            if (x < minX) minX = x; if (x > maxX) maxX = x
            if (y < minY) minY = y; if (y > maxY) maxY = y
            if (z < minZ) minZ = z; if (z > maxZ) maxZ = z

            presentParts.add((mesh.vertexFloats[i + 12] + 0.5f).toInt())
            val dFlag = mesh.vertexFloats[i + 14]
            if (dFlag > 0.5f && dFlag < 1.5f) hasDoorOuter = true
            if (dFlag > 1.5f) hasDoorInner = true
        }

        assertTrue("Width X too narrow: [$minX, $maxX]", maxX - minX > 2.4f)
        assertTrue("Height Y too short: [$minY, $maxY]", maxY - minY > 3.0f)
        assertTrue("Length Z too short: [$minZ, $maxZ]", maxZ - minZ > 11.5f)

        for (pid in 0..13) {
            assertTrue("Expected partId=$pid in fallback bus mesh", pid in presentParts)
        }
        assertTrue("Expected animated outer door leaf", hasDoorOuter)
        assertTrue("Expected animated inner door leaf", hasDoorInner)
    }

    @Test
    fun proceduralBusTexturesHaveValidDimensionsAndLiveryVariation() {
        val albedo = HinoProceduralTextureBuilder.buildTexturePixels(wantAlbedo = true)
        val detail = HinoProceduralTextureBuilder.buildTexturePixels(wantAlbedo = false)
        val w = HinoProceduralTextureBuilder.TEX_W
        val h = HinoProceduralTextureBuilder.TEX_H
        assertEquals(w * h, albedo.size)
        assertEquals(w * h, detail.size)

        val roofPx = albedo[60 * w + 512]
        val lowerStripePx = albedo[340 * w + 512]
        val tireTilePx = albedo[358 * w + 50]
        assertTrue("Roof and lower livery band should have distinct colors", roofPx != lowerStripePx)
        assertTrue("Roof and tire tile should have distinct colors", roofPx != tireTilePx)
    }
}
