package com.bharatbussim.game.ui

import com.bharatbussim.game.model.ThrissurRoadRepository
import com.bharatbussim.game.model.TrafficMeshLoader
import com.bharatbussim.game.model.TrafficProceduralFallbackBuilder
import com.bharatbussim.game.model.ThrissurTrafficSystem
import com.bharatbussim.game.model.TrafficVehicleCatalog
import com.bharatbussim.game.model.Vec3
import com.bharatbussim.game.scenery.terminals.TerminalMeshLoader
import com.bharatbussim.game.scenery.terminals.TerminalProceduralFallbackBuilder
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder

class TrafficAndTerminalFallbackTest {

    private fun resolveAsset(relPath: String): File {
        val candidates = listOf(
            File("src/main/assets/$relPath"),
            File("app/src/main/assets/$relPath"),
            File("/app/applet/app/src/main/assets/$relPath")
        )
        return candidates.firstOrNull { it.isFile }
            ?: error("Could not locate asset $relPath")
    }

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
            assertTrue("${stand.id} has $triangles triangles", triangles < 10_000)
        }
    }

    @Test
    fun trafficProceduralFallback_buildsAll13GroundedModelsWithLightingAndSwatches() {
        val models = TrafficProceduralFallbackBuilder.buildFallbackModels()
        assertEquals(TrafficVehicleCatalog.MODEL_COUNT, models.size)

        for (i in 0 until TrafficVehicleCatalog.MODEL_COUNT) {
            val spec = TrafficVehicleCatalog.specFor(i)
            val m = models[i]
            assertEquals(i, m.modelIndex)
            assertEquals(spec.defaultHalfX, m.halfX, 1e-4f)
            assertEquals(spec.defaultHalfZ, m.halfZ, 1e-4f)
            assertTrue("${m.name} heightY must be positive", m.heightY > 0.8f)
            assertTrue("${m.name} vertices empty", m.gpuVertexFloats.isNotEmpty() && m.gpuVertexFloats.size % 9 == 0)
            assertTrue("${m.name} indices invalid", m.gpuIndicesShorts.isNotEmpty() && m.gpuIndicesShorts.size % 3 == 0)

            val vertCount = m.gpuVertexFloats.size / 9
            var minY = Float.POSITIVE_INFINITY
            val matFlagsSeen = HashSet<Int>()
            for (v in 0 until vertCount) {
                val base = v * 9
                for (k in 0 until 9) {
                    assertTrue("${m.name} non-finite vertex float", m.gpuVertexFloats[base + k].isFinite())
                }
                val py = m.gpuVertexFloats[base + 1]
                if (py < minY) minY = py
                matFlagsSeen.add((m.gpuVertexFloats[base + 8].toInt()) and 7)
            }
            for (idx in m.gpuIndicesShorts) {
                val ui = idx.toInt() and 0xFFFF
                assertTrue("${m.name} index $ui >= $vertCount", ui < vertCount)
            }
            assertTrue("${m.name} should be grounded near y=0 (minY=$minY)", minY in -0.02f..0.05f)
            assertTrue("${m.name} missing paint/gloss", matFlagsSeen.contains(TrafficProceduralFallbackBuilder.MAT_GLOSSY_PAINT))
            assertTrue("${m.name} missing glass", matFlagsSeen.contains(TrafficProceduralFallbackBuilder.MAT_GLASS))
            assertTrue("${m.name} missing headlights", matFlagsSeen.contains(TrafficProceduralFallbackBuilder.MAT_EMISSIVE_WHITE))
            assertTrue("${m.name} missing brake tails", matFlagsSeen.contains(TrafficProceduralFallbackBuilder.MAT_BRAKE_TAIL))
            if (spec.hasEmergencyBeacon) {
                assertTrue("${m.name} missing blue beacon", matFlagsSeen.contains(TrafficProceduralFallbackBuilder.MAT_BEACON_BLUE))
                assertTrue("${m.name} missing red beacon", matFlagsSeen.contains(TrafficProceduralFallbackBuilder.MAT_BEACON_RED))
            }
        }

        val atlasPixels = TrafficProceduralFallbackBuilder.buildFallbackAtlasTileArgb(256)
        assertEquals(256 * 256, atlasPixels.size)
        val uniqueColors = atlasPixels.toSet()
        assertTrue("Expected distinct swatch colors, got ${uniqueColors.size}", uniqueColors.size >= 24)
        assertTrue("Atlas pixels must be opaque", atlasPixels.all { (it ushr 24) == 0xFF })
    }

    @Test
    fun trafficMeshLoader_rejectsCorruptTvm1SafelyAndSystemSpawnsTrafficOnRoads() {
        val corruptTvm = ByteBuffer.allocate(64).order(ByteOrder.LITTLE_ENDIAN).apply {
            put("TVM1".toByteArray(Charsets.US_ASCII))
            putShort(1)
            putShort(13)
            putShort(4)
            put("Auto".toByteArray(Charsets.US_ASCII))
            putFloat(0.78f); putFloat(1.37f); putFloat(1.66f)
            putInt(0x7FFFFFF)
            putInt(0x7FFFFFF)
            flip()
        }
        assertTrue(TrafficMeshLoader.parseTvm1(corruptTvm).isEmpty())

        TrafficMeshLoader.resetForTests()
        val loaded = TrafficMeshLoader.ensureLoaded(null)
        assertEquals(TrafficVehicleCatalog.MODEL_COUNT, loaded.size)

        val roadJson = resolveAsset("thrissur_osm_roads.json").readText(Charsets.UTF_8)
        val roads = ThrissurRoadRepository.loadFromJson(roadJson)
        try {
            ThrissurTrafficSystem.reset()
            ThrissurTrafficSystem.initializeForRoads(roads)
            ThrissurTrafficSystem.step(
                dt = 0.05f,
                simTimeSec = 1.0f,
                roads = roads,
                playerPos = Vec3(-19.75f, 0.06f, -181.5f),
                playerHeadingRad = 0f,
                manikandanalSignal = com.bharatbussim.game.model.TrafficSignalAspect.Green,
                muthuvaraLcPhase = MuthuvaraLcPhase.STATE_OPEN,
                muthuvaraLcBarrierClosedFrac = 0f,
                playerPaliyekkaraLane = -1,
                playerPaliyekkaraOpenFrac = 1f,
                playerNattikaLane = -1,
                playerNattikaOpenFrac = 1f
            )
            val (_, activeCount) = ThrissurTrafficSystem.getReadSnapshot()
            assertTrue("Expected active AI traffic vehicles on Thrissur roads, got $activeCount", activeCount > 40)
        } finally {
            ThrissurTrafficSystem.reset()
            TrafficMeshLoader.resetForTests()
            TerminalMeshLoader.resetForTests()
        }
    }
}
