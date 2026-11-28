package com.bharatbussim.game.scenery

import com.bharatbussim.game.model.ThrissurOsmRoad
import com.bharatbussim.game.model.Vec3
import com.bharatbussim.game.scenery.buildings.KeralaBuildingMeshGenerator
import com.bharatbussim.game.scenery.props.KeralaPropsMeshGenerator
import com.bharatbussim.game.scenery.trees.KeralaTreeMeshGenerator
import com.bharatbussim.game.scenery.trees.KeralaTreeSpeciesCatalog
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.abs
import kotlin.math.hypot

class KeralaSceneryPass2VerificationTest {

    private fun assertValidLod(label: String, lod: SceneryMeshLod) {
        assertTrue("$label must have vertices", lod.vertexCount > 0)
        assertTrue("$label must have triangles", lod.indexCount > 0 && lod.indexCount % 3 == 0)
        assertEquals("$label vertex buffer stride mismatch", lod.vertexCount * 10, lod.vertices.size)
        assertEquals("$label index count mismatch", lod.indexCount, lod.indices.size)
        for (i in lod.indices.indices) {
            val idx = lod.indices[i].toInt() and 0xFFFF
            assertTrue("$label index $idx out of bounds [0, ${lod.vertexCount})", idx < lod.vertexCount)
        }
    }

    @Test
    fun all25KeralaTreeSpeciesAnd4VariantsBuildWithDenseLeafCardsAndStrictLods() {
        assertEquals(25, KeralaTreeSpeciesCatalog.ALL_25_SPECIES.size)
        assertEquals(27, KeralaTreeSpeciesCatalog.ALL_27_SPECIES.size)
        val flora = KeralaTreeMeshGenerator.buildAllFloraModels()
        // 27 species x 4 variants = 108 trees + 12 understory/paddy/backdrop models = 120 total
        assertEquals(120, flora.size)

        // Verify coconut palm is towering 20m - 30m tall
        val coconutSpec = KeralaTreeSpeciesCatalog.ALL_25_SPECIES.first { it.id == "coconut_palm" }
        assertTrue("Coconut min height must be >= 20m", coconutSpec.minHeightM >= 20f)
        assertTrue("Coconut max height must be >= 28m", coconutSpec.maxHeightM >= 28f)

        var minBroadleafLod0Verts = Int.MAX_VALUE
        for (spec in KeralaTreeSpeciesCatalog.ALL_27_SPECIES) {
            for (v in 0 until KeralaTreeMeshGenerator.VARIANTS_PER_SPECIES) {
                val id = KeralaTreeMeshGenerator.treeModelId(spec.id, v)
                val model = flora[id]
                assertNotNull("Missing tree variant $id", model)
                model!!
                assertValidLod("$id.lod0", model.lod0)
                assertNotNull("$id must have lod1", model.lod1)
                assertNotNull("$id must have lod2", model.lod2)
                assertNotNull("$id must have billboard", model.billboard)
                assertValidLod("$id.lod1", model.lod1!!)
                assertValidLod("$id.lod2", model.lod2!!)
                assertValidLod("$id.billboard", model.billboard!!)

                // Strict LOD triangle reduction: lod0 > lod1 > lod2 > billboard
                assertTrue(
                    "$id LOD0 (${model.lod0.indexCount}) must have strictly more tris than LOD1 (${model.lod1!!.indexCount})",
                    model.lod0.indexCount > model.lod1!!.indexCount
                )
                assertTrue(
                    "$id LOD1 (${model.lod1!!.indexCount}) must have strictly more tris than LOD2 (${model.lod2!!.indexCount})",
                    model.lod1!!.indexCount > model.lod2!!.indexCount
                )
                assertTrue(
                    "$id LOD2 (${model.lod2!!.indexCount}) must have strictly more tris than Billboard (${model.billboard!!.indexCount})",
                    model.lod2!!.indexCount > model.billboard!!.indexCount
                )

                // Verify strict LOD distance thresholds for 60 FPS
                assertTrue("$id lod0MaxDist should be <= 50m", model.lod0MaxDist <= 50f)
                assertTrue("$id lod1MaxDist should be <= 150m", model.lod1MaxDist <= 150f)

                // Every tree species must emit 300..1000 leaf cards at LOD0
                val cardCount = KeralaTreeMeshGenerator.lod0LeafCardCounts[id] ?: 0
                assertTrue(
                    "$id LOD0 leaf cards ($cardCount) must be in [300, 1000]",
                    cardCount in 300..1000
                )

                // Broadleaf & non-palm trees must have 300+ leaf cards (> 1200 leaf vertices) at LOD0
                if (spec.id != "coconut_palm" && spec.id != "bamboo" && spec.id != "banana_tree") {
                    if (model.lod0.vertexCount < minBroadleafLod0Verts) {
                        minBroadleafLod0Verts = model.lod0.vertexCount
                    }
                    assertTrue(
                        "$id LOD0 must have >= 1300 vertices (300+ leaf cards + trunk/branches), got ${model.lod0.vertexCount}",
                        model.lod0.vertexCount >= 1300
                    )
                }
            }
        }

        // Verify all understory & backdrop models exist and have valid meshes
        val requiredUnderstory = listOf(
            KeralaTreeMeshGenerator.MODEL_BANANA_CLUMP,
            KeralaTreeMeshGenerator.MODEL_FERN_CLUSTER,
            KeralaTreeMeshGenerator.MODEL_ROADSIDE_SHRUB,
            KeralaTreeMeshGenerator.MODEL_TALL_GRASS,
            KeralaTreeMeshGenerator.MODEL_CREEPER_VINE,
            KeralaTreeMeshGenerator.MODEL_LATERITE_ROCK,
            KeralaTreeMeshGenerator.MODEL_FALLEN_LOG,
            KeralaTreeMeshGenerator.MODEL_FALLEN_LEAVES,
            KeralaTreeMeshGenerator.MODEL_PADDY_BUND,
            KeralaTreeMeshGenerator.MODEL_FAR_TREE_WALL_0,
            KeralaTreeMeshGenerator.MODEL_FAR_TREE_WALL_1,
            KeralaTreeMeshGenerator.MODEL_FAR_TREE_WALL_2
        )
        for (uId in requiredUnderstory) {
            val uModel = flora[uId]
            assertNotNull("Missing flora model $uId", uModel)
            assertValidLod("$uId.lod0", uModel!!.lod0)
        }
    }

    @Test
    fun weatheredKeralaBuildingsBuildWith3DReliefAndLightweightLod1() {
        val buildings = KeralaBuildingMeshGenerator.buildAllBuildingModels()

        val commercialIds = KeralaBuildingMeshGenerator.allCommercialArchetypes.map { it.id }.toSet()
        assertEquals(commercialIds.size + 26, buildings.size)
        var commercialChecked = 0
        for ((id, asset) in buildings) {
            assertTrue("Building ID $id must start with bldg_", id.startsWith("bldg_"))
            assertValidLod("$id.lod0", asset.lod0)
            assertNotNull("$id must have lod1", asset.lod1)
            assertValidLod("$id.lod1", asset.lod1!!)

            if (id in commercialIds) {
                commercialChecked++
                assertTrue(
                    "$id LOD0 must have rich 3D architectural relief (>= 150 indices), got ${asset.lod0.indexCount}",
                    asset.lod0.indexCount >= 150
                )
                assertTrue(
                    "$id LOD1 (${asset.lod1!!.indexCount}) must be lighter than LOD0 (${asset.lod0.indexCount})",
                    asset.lod1!!.indexCount < asset.lod0.indexCount
                )
            }
        }
        assertEquals(commercialIds.size, commercialChecked)
    }

    @Test
    fun allStreetPropsBuildValidlyWithTightCullDistances() {
        val props = KeralaPropsMeshGenerator.buildAllPropModels()
        assertEquals(30, props.size)
        for ((id, asset) in props) {
            assertValidLod("$id.lod0", asset.lod0)
            assertTrue("$id maxDrawDist should be <= 360m", asset.maxDrawDist <= 360f)
        }
        assertTrue(props[KeralaPropsMeshGenerator.MODEL_GARBAGE_BIN]!!.maxDrawDist <= 120f)
        assertTrue(props[KeralaPropsMeshGenerator.MODEL_MILESTONE_STONE]!!.maxDrawDist <= 120f)
        assertTrue(props[KeralaPropsMeshGenerator.MODEL_PARKED_SCOOTER_BIKE]!!.maxDrawDist <= 145f)
    }

    @Test
    fun seededPlacerGeneratesDenseTreeTunnelRandomizedTownAndZeroRoadObstructions() {
        // Road 1: 1000m Rural Highway corridor (far from town centers, e.g. x = 3500..4500, z = -2000)
        val ruralPts = (0..100).map { i -> Vec3(3500f + i * 10f, 0f, -2000f) }
        val ruralRoad = ThrissurOsmRoad(
            id = "test_rural_hwy",
            name = "Test Rural Kerala Highway",
            roadType = "state_highway",
            widthM = 12.0f,
            lanes = 2,
            divided = false,
            closedLoop = false,
            oneWayClockwise = false,
            realDistanceM = 1000f,
            stepNames = emptyList(),
            points = ruralPts,
            frames = emptyList(),
            blenderVertCount = 0,
            blenderQuadCount = 0
        )

        // Road 2: 900m Town stretch running straight through Ollur Town (center at x=620, z=-1150, radius=460m)
        val townPts = (0..90).map { i -> Vec3(620f, 0f, -1600f + i * 10f) }
        val townRoad = ThrissurOsmRoad(
            id = "test_ollur_town",
            name = "Ollur Main Road",
            roadType = "arterial",
            widthM = 14.0f,
            lanes = 2,
            divided = false,
            closedLoop = false,
            oneWayClockwise = false,
            realDistanceM = 900f,
            stepNames = emptyList(),
            points = townPts,
            frames = emptyList(),
            blenderVertCount = 0,
            blenderQuadCount = 0
        )

        val roads = listOf(ruralRoad, townRoad)
        val placement = KeralaScenerySeededPlacer.ensureBuilt(roads)
        assertTrue("Expected rich scenery instance count", placement.instances.size > 1500)

        // 1. Check dense roadside tree belt + understory along rural corridor
        var ruralTrees = 0
        var ruralUnderstory = 0
        val ruralSpeciesSeen = HashSet<String>()
        var townBuildings = 0
        val townArchetypesSeen = HashSet<String>()

        for (inst in placement.instances) {
            // CRITICAL ROAD CLEARANCE INVARIANT: ZERO objects on drivable road surfaces!
            // Rural road runs along z = -2000, x in [3500, 4500], halfWidth = 6.0m
            if (inst.cx in 3500f..4500f && abs(inst.cz - (-2000f)) < 6.0f) {
                throw AssertionError("Scenery ${inst.modelId} overlaps rural road at (${inst.cx}, ${inst.cz})")
            }
            // Town road runs along x = 620, z in [-1600, -700], halfWidth = 7.0m
            if (inst.cz in -1600f..-700f && abs(inst.cx - 620f) < 7.0f) {
                throw AssertionError("Scenery ${inst.modelId} overlaps town road at (${inst.cx}, ${inst.cz})")
            }

            if (inst.cx in 3500f..4500f && abs(inst.cz - (-2000f)) < 80f) {
                if (inst.modelId.startsWith("tree_")) {
                    ruralTrees++
                    ruralSpeciesSeen.add(inst.modelId.substringBeforeLast("_v"))
                } else if (inst.modelId.startsWith("flora_") && !inst.modelId.startsWith("flora_far_")) {
                    ruralUnderstory++
                }
            }
            if (inst.cz in -1600f..-700f && abs(inst.cx - 620f) < 40f) {
                if (inst.modelId.startsWith("bldg_")) {
                    townBuildings++
                    townArchetypesSeen.add(inst.modelId)
                }
            }
        }

        // 1000m both sides = 2000m of edge; double+ rows should yield > 500 mature trees and > 1000 understory items
        assertTrue("Expected dense rural tree tunnel (> 500 trees), got $ruralTrees", ruralTrees > 500)
        assertTrue("Expected multi-species rural biodiversity (>= 12 species), got ${ruralSpeciesSeen.size}", ruralSpeciesSeen.size >= 12)
        assertTrue("Expected zero-gap rural understory carpet (> 900 items), got $ruralUnderstory", ruralUnderstory > 900)

        // Town stretch should have rich organic non-repeating variety of buildings
        assertTrue("Expected bustling town corridor (>= 45 buildings), got $townBuildings", townBuildings >= 45)
        assertTrue("Expected high non-repeating architectural variety (>= 15 unique models), got ${townArchetypesSeen.size}", townArchetypesSeen.size >= 15)
    }
}
