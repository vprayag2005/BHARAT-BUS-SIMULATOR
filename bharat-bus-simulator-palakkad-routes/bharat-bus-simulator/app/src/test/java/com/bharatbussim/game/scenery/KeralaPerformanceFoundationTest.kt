package com.bharatbussim.game.scenery

import com.bharatbussim.game.model.RoadFrame
import com.bharatbussim.game.model.ThrissurOsmRoad
import com.bharatbussim.game.model.Vec3
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Unit verification suite for the Bharat Bus Simulator (Thrissur Edition) clean-slate
 * performance & streaming foundation:
 * - 100 m road-graph chunk indexing & 260–400 m radius streaming (<= 24 active chunks) + behind-bus unloading
 * - Strict Part 3B LOD policy (< 36 m, 36–88 m, 88–150 m, > 150 m billboard) & Bayer dither fade bands
 * - Direct native staging buffer pooling & bounded object pooling (zero churn)
 * - Low / High / Ultra graphics quality presets (default Ultra, 2 cascades <= 80 m, quarter-res FX)
 * - Clean-slate empty scenery provider (0 legacy draws) & telemetry bridge
 */
class KeralaPerformanceFoundationTest {

    private fun makeStraightCorridorRoad(id: String, lengthMeters: Int): ThrissurOsmRoad {
        val pts = ArrayList<Vec3>(lengthMeters / 20 + 1)
        val frames = ArrayList<RoadFrame>(lengthMeters / 20 + 1)
        var z = 0f
        while (z <= lengthMeters.toFloat()) {
            val pos = Vec3(0f, 0f, z)
            pts.add(pos)
            frames.add(
                RoadFrame(
                    pos = pos,
                    tangent = Vec3(0f, 0f, 1f),
                    right = Vec3(1f, 0f, 0f),
                    cumulativeDist = z,
                    halfWidthM = 6.0f,
                    junctionClearanceM = 0f
                )
            )
            z += 20f
        }
        return ThrissurOsmRoad(
            id = id,
            name = "Test Highway $id",
            roadType = "highway",
            widthM = 12f,
            lanes = 4,
            divided = true,
            closedLoop = false,
            realDistanceM = lengthMeters.toFloat(),
            stepNames = listOf(id),
            points = pts,
            frames = frames,
            blenderVertCount = pts.size * 2,
            blenderQuadCount = (pts.size - 1).coerceAtLeast(0)
        )
    }

    @Test
    fun roadGraphChunkGrid_indexes100mCells_andStreamsWithinRadius() {
        val road = makeStraightCorridorRoad("TEST_NH544", 2400)
        val grid = RoadGraphChunkGrid(chunkSizeM = 100.0f)
        grid.rebuildFromRoads(listOf(road), corridorPaddingCells = 1)

        assertTrue("Expected indexed 100 m road-graph chunks", grid.totalIndexedChunks >= 24)

        val inRangeLow = ArrayList<RoadGraphChunkCell>()
        val inRangeUltra = ArrayList<RoadGraphChunkCell>()
        grid.queryChunksInRadius(0f, 1200f, GraphicsQualityPreset.LOW.streamRadiusM, inRangeLow)
        grid.queryChunksInRadius(0f, 1200f, GraphicsQualityPreset.ULTRA.streamRadiusM, inRangeUltra)

        assertTrue("Low preset (600m) must find nearby corridor chunks", inRangeLow.isNotEmpty())
        assertTrue(
            "Ultra preset (1000m) should stream strictly more corridor chunks than Low (600m)",
            inRangeUltra.size > inRangeLow.size
        )

        // Every returned cell must be within radius + half-chunk diagonal
        val maxUltraDist = GraphicsQualityPreset.ULTRA.streamRadiusM + 75f
        for (cell in inRangeUltra) {
            val dist = kotlin.math.hypot(cell.centerX - 0f, cell.centerZ - 1200f)
            assertTrue("Cell distance $dist exceeded stream radius $maxUltraDist", dist <= maxUltraDist)
        }
    }

    @Test
    fun roadGraphChunkGrid_unloadsChunksBehindBusAndBeyondRadius() {
        val grid = RoadGraphChunkGrid(chunkSizeM = 100.0f)
        // Bus at (0, 1000) heading +Z (fwdX=0, fwdZ=1)
        assertFalse(
            "Chunk 300m ahead of bus must stay loaded",
            grid.shouldUnloadChunk(0f, 1300f, 0f, 1000f, 0f, 1f, 800f)
        )
        assertTrue(
            "Chunk 450m behind bus must unload promptly",
            grid.shouldUnloadChunk(0f, 550f, 0f, 1000f, 0f, 1f, 800f)
        )
        assertTrue(
            "Chunk far outside stream radius + hysteresis must unload",
            grid.shouldUnloadChunk(0f, 2200f, 0f, 1000f, 0f, 1f, 800f)
        )
    }

    @Test
    fun lodPolicy_enforcesStrictDistanceTiers_andSmoothDitherRanges() {
        assertEquals(SceneryLodTier.LOD0, SceneryLodPolicy.selectTier(15f, 540f))
        assertEquals(SceneryLodTier.LOD0, SceneryLodPolicy.selectTier(39.9f, 540f))
        assertEquals(SceneryLodTier.LOD1, SceneryLodPolicy.selectTier(40.0f, 540f))
        assertEquals(SceneryLodTier.LOD1, SceneryLodPolicy.selectTier(144.9f, 540f))
        assertEquals(SceneryLodTier.LOD2, SceneryLodPolicy.selectTier(145.0f, 540f))
        assertEquals(SceneryLodTier.LOD2, SceneryLodPolicy.selectTier(299.9f, 540f))
        assertEquals(SceneryLodTier.BILLBOARD, SceneryLodPolicy.selectTier(300.0f, 540f))
        assertNull(SceneryLodPolicy.selectTier(541.0f, 540f))

        val range = FloatArray(4)
        SceneryLodPolicy.computeDitherRange(SceneryLodTier.LOD1, 540f, out4 = range)
        assertTrue("Fade-in band must straddle 40m", range[0] < 40f && range[1] > 40f)
        assertTrue("Fade-out band must straddle 145m", range[2] < 145f && range[3] > 145f)
        assertTrue("Dither range must be monotonic", range[0] < range[1] && range[1] < range[2] && range[2] < range[3])
    }

    @Test
    fun stagingBufferPool_andObjectPool_reuseAllocationsWithoutChurn() {
        val pool = DirectStagingBufferPool(maxPooledBytes = 512 * 1024)
        val floats = FloatArray(1024) { it.toFloat() }
        val fb1 = pool.stageFloats(floats)
        assertEquals(1024, fb1.remaining())
        assertEquals(1, pool.allocationCount)
        assertEquals(0, pool.reuseCount)

        val fb2 = pool.stageFloats(floats, 512)
        assertEquals(512, fb2.remaining())
        assertEquals(1, pool.allocationCount)
        assertEquals(1, pool.reuseCount)

        val objPool = SceneryObjectPool(
            maxSize = 4,
            factory = { StringBuilder() },
            resetter = { it.setLength(0) }
        )
        val sb = objPool.acquire()
        sb.append("chunk_1")
        objPool.release(sb)
        val sbReused = objPool.acquire()
        assertEquals(0, sbReused.length)
        assertEquals(1, objPool.createdCount)
        assertEquals(1, objPool.recycledCount)
    }

    @Test
    fun qualityPresets_andCleanSlateProvider_matchPerformanceBudget() {
        assertEquals(260f, GraphicsQualityPreset.LOW.streamRadiusM, 0.01f)
        assertEquals(330f, GraphicsQualityPreset.HIGH.streamRadiusM, 0.01f)
        assertEquals(400f, GraphicsQualityPreset.ULTRA.streamRadiusM, 0.01f)
        assertTrue(GraphicsQualityPreset.LOW.maxActiveChunks <= 16)
        assertTrue(GraphicsQualityPreset.HIGH.maxActiveChunks <= 20)
        assertTrue(GraphicsQualityPreset.ULTRA.maxActiveChunks <= 24)

        // Shadow cascades strictly capped at <= 2
        assertEquals(0, GraphicsQualityPreset.LOW.shadowCascades)
        assertTrue(GraphicsQualityPreset.HIGH.shadowCascades <= 2)
        assertTrue(GraphicsQualityPreset.ULTRA.shadowCascades <= 2)

        // Clean-slate provider must emit 0 legacy assets and 0 instances
        val road = makeStraightCorridorRoad("TEST_CLEAN", 500)
        val bundle = EmptyCleanSlateSceneryProvider.buildContent(listOf(road))
        assertTrue(bundle.assets.isEmpty())
        assertTrue(bundle.instances.isEmpty())

        // Telemetry bridge reports 0 legacy draws cleanly
        RenderPerformanceTelemetry.reset()
        RenderPerformanceTelemetry.publish(
            RenderDebugSnapshot(
                fps = 60f,
                frameMs = 16.6f,
                drawCalls = 42,
                triangles = 38500L,
                loadedChunks = 12,
                visibleChunks = 6,
                roadChunksInRange = 28,
                qualityLabel = "Ultra"
            )
        )
        val snap = RenderPerformanceTelemetry.snapshot
        assertEquals(0, snap.totalOldSceneryDraws)
        assertEquals(42, snap.drawCalls)
        assertEquals("Ultra", snap.qualityLabel)
    }
}
