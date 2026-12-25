package com.bharatbussim.game.ui

import com.bharatbussim.game.scenery.terminals.TerminalMeshLoader
import com.bharatbussim.game.scenery.terminals.TerminalProceduralFallbackBuilder
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.nio.ByteBuffer
import java.nio.ByteOrder

class TrafficAndTerminalFallbackTest {

    @Test
    fun terminalProceduralFallback_buildsAll29ValidStandModels() {
        val models = TerminalProceduralFallbackBuilder.buildAllModels()
        assertEquals(29, models.size)

        val prefixes = listOf(
            "term_sakthan", "term_vadakke", "term_guruvayur",
            "term_chalakudy", "term_chavakkad", "term_triprayar", "term_shoranur"
        )
        for (p in prefixes) {
            for (part in listOf("apron_v2", "platform_v2", "shops_v2", "compound_wall_v2")) {
                val id = "${p}_$part"
                val asset = models[id] ?: error("Missing model $id")
                assertTrue("$id must have vertices", asset.lod0.vertexCount > 0)
                assertTrue("$id must have triangles", asset.lod0.indexCount > 0 && asset.lod0.indexCount % 3 == 0)
                assertEquals(asset.lod0.vertexCount * 10, asset.lod0.vertices.size)
                assertTrue(asset.halfX > 1f && asset.halfZ > 1f && asset.heightY >= 0.5f)
                for (f in asset.lod0.vertices) {
                    assertTrue("$id contains non-finite vertex value", f.isFinite())
                }
                for (idx in asset.lod0.indices) {
                    val ui = idx.toInt() and 0xFFFF
                    assertTrue("$id index $ui >= vertexCount ${asset.lod0.vertexCount}", ui < asset.lod0.vertexCount)
                }
            }
        }
        assertTrue(models.containsKey("term_stand_street_light_v2"))
    }

    @Test
    fun terminalMeshLoader_rejectsCorruptBinarySafelyAndFallsBack() {
        val garbage = ByteBuffer.allocate(64).order(ByteOrder.LITTLE_ENDIAN).apply {
            put("KBS1".toByteArray(Charsets.US_ASCII))
            putInt(1)
            putInt(7)
            putShort(12)
            put("term_broken_".toByteArray(Charsets.US_ASCII))
            putFloat(10f); putFloat(10f); putFloat(5f)
            putInt(0x7FFFFFF) // malicious / UTF-8 damaged huge vertex count
            putInt(0x7FFFFFF)
            flip()
        }
        val parseThrew = runCatching { TerminalMeshLoader.parseKbs1(garbage) }.isFailure
        assertTrue("Corrupt KBS1 buffer must fail cleanly before OOM", parseThrew)

        TerminalMeshLoader.resetForTests()
        val loaded = TerminalMeshLoader.loadAll(null)
        val stands = com.bharatbussim.game.model.BusTerminalRegistry.allTerminals()
        assertEquals(1 + stands.size * 9, loaded.size)
        for (stand in stands) {
            val layout = checkNotNull(TerminalMeshLoader.getLayout(stand.id))
            assertEquals(9, layout.modelIds.size)
            val triangles = layout.modelIds.sumOf { loaded.getValue(it).lod0.indexCount / 3 }
            assertTrue("${stand.id} has $triangles triangles", triangles < 15_000)
        }
    }
}
