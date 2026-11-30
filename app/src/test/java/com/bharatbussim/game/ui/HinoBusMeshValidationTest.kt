package com.bharatbussim.game.ui

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

class HinoBusMeshValidationTest {

    private fun resolveAsset(relPath: String): File {
        val candidates = listOf(
            File(relPath),
            File("app/$relPath")
        )
        return candidates.firstOrNull { it.exists() }
            ?: error("Could not locate $relPath")
    }

    @Test
    fun hinoBusIndexedMeshAssetParsesCleanlyAndHasValidIndices() {
        val bytes = resolveAsset("src/main/assets/hino_rm2_real_mesh.bin").readBytes()
        val mesh = parseHinoRealIndexedMesh(bytes)
        assertNotNull("Expected hino_rm2_real_mesh.bin to parse as valid HRM4 mesh", mesh)
        val parsed = mesh!!

        assertTrue("Expected positive vertexCount", parsed.vertexCount > 0)
        assertEquals(parsed.vertexCount * 16, parsed.vertexFloats.size)
        assertTrue("Expected opaque cull triangles for bus body", parsed.opaqueCullIndices.isNotEmpty())
        assertTrue("Expected glass triangles for bus windows", parsed.glassIndices.isNotEmpty())
        assertEquals(0, parsed.opaqueCullIndices.size % 3)
        assertEquals(0, parsed.opaqueDoubleIndices.size % 3)
        assertEquals(0, parsed.glassIndices.size % 3)

        fun assertValidIndices(indices: IntArray, label: String) {
            for (idx in indices) {
                assertTrue("$label index $idx out of bounds [0, ${parsed.vertexCount})", idx in 0 until parsed.vertexCount)
            }
        }
        assertValidIndices(parsed.opaqueCullIndices, "opaqueCull")
        assertValidIndices(parsed.opaqueDoubleIndices, "opaqueDouble")
        assertValidIndices(parsed.glassIndices, "glass")

        for (i in 0 until parsed.vertexFloats.size step 16) {
            assertTrue("Non-finite vertex position", parsed.vertexFloats[i].isFinite())
            assertTrue("Non-finite vertex position", parsed.vertexFloats[i + 1].isFinite())
            assertTrue("Non-finite vertex position", parsed.vertexFloats[i + 2].isFinite())
        }
    }

    @Test
    fun parseHinoRealIndexedMeshRejectsCorruptedHeader() {
        // Simulates UTF-8 replacement corruption in HRM4 header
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
    fun coachLodsRetainWheelPartsAndStayInTheirTriangleBudgets() {
        for ((filename, budget) in listOf(
            "hino_rm2_real_mesh.bin" to 150_000..250_000,
            "hino_rm2_lod1.bin" to 47_500..52_500,
            "hino_rm2_lod2.bin" to 14_250..15_750,
        )) {
            val mesh = requireNotNull(parseHinoRealIndexedMesh(resolveAsset("src/main/assets/$filename").readBytes()))
            val solid = mesh.opaqueCullIndices
            val triangles = (solid.size + mesh.opaqueDoubleIndices.size + mesh.glassIndices.size) / 3
            assertTrue("$filename has $triangles triangles", triangles in budget)
            val parts = solid.mapTo(mutableSetOf()) { mesh.vertexFloats[it * 16 + 12].toInt() }
            assertTrue("$filename lacks animated wheel parts", (6..11).all { it in parts })
            assertTrue("$filename lacks the driver window or glass", mesh.glassIndices.isNotEmpty())
        }
    }
}
