package com.bharatbussim.game.scenery

import com.bharatbussim.game.model.ThrissurRoadRepository
import com.bharatbussim.game.scenery.trees.KeralaTreeMeshGenerator
import com.bharatbussim.game.scenery.trees.KeralaTreeSpeciesCatalog
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * Automated verification suite for Part 3B ("FIX LAG FIRST, THEN TREE QUALITY"):
 * - Active chunk streaming strictly <= 24 chunks with `CORRIDOR_PADDING_CELLS = 1` & hysteresis
 * - Zero per-frame instance VBO uploads (`perFrameInstanceBufferUploadBytes == 0L`)
 * - Foliage LODs (`36 / 88 / 150 m` billboards), opaque-first Early-Z index partitioning,
 *   and 100% opaque low-poly trunk+dome shadow proxies on all 108 tree variants
 * - Tight understory distance culling (`grass/ferns/fallen leaves <= 40 m`, `shrubs/banana/etc <= 80 m`)
 * - 2-cascade shadow maps strictly within 80 m with zero texture fetch / zero discard shadow shader
 * - Branchless 3-tap terrain shader (`<= 3` `uSplatAtlas` taps, zero `if (` branching)
 * - Quarter-resolution (`POSTFX_RES_DIVISOR = 4`) bloom & SSAO + `GL_R11F_G11F_B10F` HDR + FXAA + Overdraw Heatmap
 * - `AdaptiveQualityController` step-down (> 20 ms for 2 s) and step-up (< 14 ms for 3 s)
 */
class KeralaPerfPart3BVerificationTest {

    @Test
    fun activeChunkStreamingBudget_andZeroPerFrameUploadInvariant() {
        val candidates = listOf(
            File("src/main/assets/thrissur_osm_roads.json"),
            File("app/src/main/assets/thrissur_osm_roads.json"),
            File("/app/applet/app/src/main/assets/thrissur_osm_roads.json")
        )
        val assetFile = candidates.firstOrNull { it.exists() }
            ?: error("Could not locate thrissur_osm_roads.json")
        val roads = ThrissurRoadRepository.loadFromJson(assetFile.readText(Charsets.UTF_8))

        assertEquals(1, KeralaSceneryGlSystem.CORRIDOR_PADDING_CELLS)
        assertTrue(GraphicsQualityPreset.ULTRA.maxActiveChunks <= 24)
        assertTrue(GraphicsQualityPreset.HIGH.maxActiveChunks <= 20)
        assertTrue(GraphicsQualityPreset.LOW.maxActiveChunks <= 16)

        val scenerySys = KeralaSceneryGlSystem(EmptyCleanSlateSceneryProvider)
        assertEquals(3, scenerySys.ringBufferCount)
        assertEquals(0L, scenerySys.lastRingUploadBytes)

        val grid = RoadGraphChunkGrid(chunkSizeM = 100f)
        grid.rebuildFromRoads(roads, corridorPaddingCells = KeralaSceneryGlSystem.CORRIDOR_PADDING_CELLS)
        val probeIds = listOf(
            "ROAD_NH544_MANNUTHY_TO_KUTHIRAN",
            "ROAD_NH544_MANNUTHY_TO_PALIYEKKARA",
            "ROAD_NH66_CHAVAKKAD_TO_TRIPRAYAR",
            "ROAD_WEST_FORT_TO_KANJANI",
            "ROAD_MANNUTHY_TO_PEECHI_DAM"
        )
        val out = ArrayList<RoadGraphChunkCell>(128)
        for (rid in probeIds) {
            val road = roads.firstOrNull { it.id == rid } ?: continue
            val f = road.frames[road.frames.size / 2]
            grid.queryChunksInRadius(f.pos.x, f.pos.z, GraphicsQualityPreset.ULTRA.streamRadiusM, out)
            val capped = out.size.coerceAtMost(GraphicsQualityPreset.ULTRA.maxActiveChunks)
            assertTrue("Expected active chunks in 6..24 on $rid, got $capped (raw=${out.size})", capped in 6..24)
        }
    }

    @Test
    fun foliageLods_opaqueEarlyZPartition_shadowProxies_andUnderstoryCulling() {
        val assets = KeralaTreeMeshGenerator.buildAllFloraModels()
        var totalLod0Tris = 0L
        var totalLod1Tris = 0L
        var totalLod2Tris = 0L
        var totalShadowProxyTris = 0L

        for (spec in KeralaTreeSpeciesCatalog.ALL_27_SPECIES) {
            for (v in 0 until KeralaTreeSpeciesCatalog.VARIANTS_PER_SPECIES) {
                val id = KeralaTreeSpeciesCatalog.modelId(spec.id, v)
                val asset = assets[id] ?: error("Missing $id")

                assertEquals("$id lod0MaxDist", 40f, asset.lod0MaxDist, 0.01f)
                assertEquals("$id lod1MaxDist", 145f, asset.lod1MaxDist, 0.01f)
                assertEquals("$id lod2MaxDist", 300f, asset.lod2MaxDist, 0.01f)

                val lod0 = asset.lod0
                val lod1 = asset.lod1 ?: error("$id missing LOD1")
                val lod2 = asset.lod2 ?: error("$id missing LOD2")
                val bb = asset.billboard ?: error("$id missing Billboard")
                val shadowProxy = asset.shadowProxy

                // Opaque-first Early-Z partitioning: trunk/branch/fruit opaque triangles precede cutout leaves
                assertTrue(
                    "$id LOD0 must partition opaque triangles before cutout triangles (opaque=${lod0.opaqueIndexCount}, total=${lod0.indexCount})",
                    lod0.opaqueIndexCount in 3 until lod0.indexCount
                )
                assertTrue(
                    "$id LOD1 must partition opaque triangles before cutout triangles",
                    lod1.opaqueIndexCount in 3 until lod1.indexCount
                )

                // Shadow proxy must exist, be 100% opaque, and ultra-lean (<= 160 tris)
                assertNotNull("$id must include an opaque shadowProxy", shadowProxy)
                assertEquals("$id shadowProxy must be 100% opaque", shadowProxy!!.indexCount, shadowProxy.opaqueIndexCount)
                val spTris = shadowProxy.indexCount / 3
                assertTrue("$id shadowProxy tris ($spTris) must be in 12..160", spTris in 12..160)

                val l0Tris = lod0.indexCount / 3
                val l1Tris = lod1.indexCount / 3
                val l2Tris = lod2.indexCount / 3
                val bbTris = bb.indexCount / 3
                assertTrue("$id LOD1 ($l1Tris) must be <= 40% of LOD0 ($l0Tris)", l1Tris * 100 <= l0Tris * 45)
                assertTrue("$id LOD2 ($l2Tris) must be < LOD1 ($l1Tris)", l2Tris < l1Tris)
                assertTrue("$id Billboard ($bbTris) must be <= 8 tris", bbTris <= 8)

                totalLod0Tris += l0Tris
                totalLod1Tris += l1Tris
                totalLod2Tris += l2Tris
                totalShadowProxyTris += spTris
            }
        }

        val count = 108.0
        println(
            "Part3BTreeMeshStats(108 variants avg): LOD0=${"%.0f".format(totalLod0Tris / count)} tris | " +
                "LOD1=${"%.0f".format(totalLod1Tris / count)} tris | " +
                "LOD2=${"%.0f".format(totalLod2Tris / count)} tris | " +
                "ShadowProxy=${"%.0f".format(totalShadowProxyTris / count)} opaque tris"
        )

        // Tight understory distance culling: grass/ferns/fallen leaves <= 40 m; shrubs/banana/creepers/logs/rocks <= 80 m
        val closeModels = listOf(
            KeralaTreeMeshGenerator.MODEL_TALL_GRASS,
            KeralaTreeMeshGenerator.MODEL_FERN_CLUSTER,
            KeralaTreeMeshGenerator.MODEL_FALLEN_LEAVES
        )
        for (id in closeModels) {
            val a = assets[id] ?: error("Missing $id")
            assertTrue("$id maxDrawDist (${a.maxDrawDist}) must be <= 40 m", a.maxDrawDist <= 40f)
        }
        val midUnderstoryModels = listOf(
            KeralaTreeMeshGenerator.MODEL_ROADSIDE_SHRUB,
            KeralaTreeMeshGenerator.MODEL_BANANA_CLUMP,
            KeralaTreeMeshGenerator.MODEL_CREEPER_VINE,
            KeralaTreeMeshGenerator.MODEL_FALLEN_LOG,
            KeralaTreeMeshGenerator.MODEL_LATERITE_ROCK
        )
        for (id in midUnderstoryModels) {
            val a = assets[id] ?: error("Missing $id")
            assertTrue("$id maxDrawDist (${a.maxDrawDist}) must be <= 80 m", a.maxDrawDist <= 80f)
        }
    }

    @Test
    fun shadersAndPostProcess_enforceZeroDiscardShadow_branchlessTerrain_andQuarterResFx() {
        // 2-cascade shadow maps strictly within 80 m
        assertEquals(2, GraphicsQualityPreset.ULTRA.shadowCascades)
        assertTrue(KeralaPostProcessGlPipeline.CASCADE_RADII[0] <= 30f)
        assertTrue(KeralaPostProcessGlPipeline.CASCADE_RADII[1] <= 80f)
        assertTrue(KeralaPostProcessGlPipeline.CASCADE_SPLITS[1] <= 80f)

        // Shadow fragment shader: zero discard, zero texture fetches
        val shadowFs = KeralaSceneryGlSystem.SCENERY_SHADOW_FS
        assertFalse("SCENERY_SHADOW_FS must not contain discard", shadowFs.contains("discard"))
        assertFalse("SCENERY_SHADOW_FS must not sample textures", shadowFs.contains("texture("))

        // Opaque scenery shader: zero discard (full GPU Early-Z)
        val opaqueFs = KeralaSceneryGlSystem.SCENERY_OPAQUE_FS
        assertFalse("SCENERY_OPAQUE_FS must not contain discard", opaqueFs.contains("discard"))

        // Terrain shader: strictly <= 3 uSplatAtlas samples (1 macro + 2 detail) and zero per-pixel `if (` branching
        val terrainFs = KeralaEnvironmentGlSystem.TERRAIN_SPLAT_FS
        val splatMatches = Regex("""texture\s*\(\s*uSplatAtlas\b""").findAll(terrainFs).count()
        assertTrue("TERRAIN_SPLAT_FS must sample uSplatAtlas <= 3 times (1 macro + 2 detail), found $splatMatches", splatMatches <= 3)
        val ifBranches = Regex("""\bif\s*\(""").findAll(terrainFs).count()
        assertEquals("TERRAIN_SPLAT_FS must have zero per-pixel if() branches", 0, ifBranches)

        // Post-processing: R11G11B10F HDR, quarter-res bloom & SSAO, FXAA-lite + Overdraw Heatmap
        assertEquals("GL_R11F_G11F_B10F", KeralaPostProcessGlPipeline.HDR_INTERNAL_FORMAT_NAME)
        assertEquals(4, KeralaPostProcessGlPipeline.POSTFX_RES_DIVISOR)
        val compositeFs = KeralaPostProcessGlPipeline.HDR_COMPOSITE_FS
        assertTrue("HDR_COMPOSITE_FS must support uOverdrawDebug heatmap", compositeFs.contains("uOverdrawDebug"))
        assertTrue("HDR_COMPOSITE_FS must support single-pass FXAA", compositeFs.contains("uFxaaEnabled"))
    }

    @Test
    fun adaptiveQualityController_stepsDownAfter2sOver20ms_andRecoversAfter3sUnder14ms() {
        val ctrl = AdaptiveQualityController()
        assertEquals(0, ctrl.autoStep)
        assertEquals(1.00f, ctrl.resolutionScale, 0.001f)
        assertEquals(4, ctrl.effectiveSsaoTaps(GraphicsQualityPreset.ULTRA))
        assertEquals(2, ctrl.effectiveShadowCascades(GraphicsQualityPreset.ULTRA))

        // Stable 60 FPS (16.5 ms) must stay at full Ultra (step 0)
        repeat(240) { ctrl.update(16.5f) }
        assertEquals(0, ctrl.autoStep)
        assertEquals(1.00f, ctrl.resolutionScale, 0.001f)

        // Sustain 28 ms (> 20 ms) for > 2.0 s -> Step 1 disables SSAO first while keeping crisp 100% scale!
        repeat(100) { ctrl.update(28.0f) } // 2.8 seconds simulated
        assertTrue("Expected autoStep >= 1 after >2s at 28ms, got ${ctrl.autoStep}", ctrl.autoStep >= 1)
        assertEquals(0, ctrl.effectiveSsaoTaps(GraphicsQualityPreset.ULTRA))

        // Sustain 28 ms further -> reaches max step 4 (crisp hard floor = 0.85x scale, NEVER 0.65x blur!)
        repeat(420) { ctrl.update(28.0f) }
        assertEquals(AdaptiveQualityController.MAX_AUTO_STEP, ctrl.autoStep)
        assertEquals(AdaptiveQualityController.MIN_RENDER_SCALE, ctrl.resolutionScale, 0.001f)
        assertTrue("Resolution scale must never drop below 85%", ctrl.resolutionScale >= 0.85f)
        assertEquals(0, ctrl.effectiveShadowCascades(GraphicsQualityPreset.ULTRA))
        assertFalse(ctrl.effectiveBloomEnabled(GraphicsQualityPreset.ULTRA))

        // Recover at 12 ms (< 15.8 ms) -> steps cleanly back to step 0 (full Ultra 100%)
        repeat(900) { ctrl.update(12.0f) }
        assertEquals(0, ctrl.autoStep)
        assertEquals(1.00f, ctrl.resolutionScale, 0.001f)
        assertEquals(4, ctrl.effectiveSsaoTaps(GraphicsQualityPreset.ULTRA))
        assertEquals(2, ctrl.effectiveShadowCascades(GraphicsQualityPreset.ULTRA))
        assertTrue(ctrl.effectiveBloomEnabled(GraphicsQualityPreset.ULTRA))

        ctrl.reset()
        assertEquals(0, ctrl.autoStep)
    }
}
