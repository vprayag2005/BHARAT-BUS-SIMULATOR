package com.bharatbussim.game.scenery

import com.bharatbussim.game.model.ThrissurCollisionSystem
import com.bharatbussim.game.model.ThrissurOsmRoad
import com.bharatbussim.game.model.ThrissurRoadRepository
import com.bharatbussim.game.model.Vec3
import com.bharatbussim.game.scenery.buildings.BuildingAtlasLayers
import com.bharatbussim.game.scenery.buildings.KeralaZone1KitBuilder
import com.bharatbussim.game.scenery.signs.KeralaScenerySignBaker
import com.bharatbussim.game.scenery.signs.SignAtlasLayers
import com.bharatbussim.game.ui.ThrissurFuelStationSystem
import com.bharatbussim.game.ui.VADAKKE_BAY_1_CENTER_X
import com.bharatbussim.game.ui.VADAKKE_BAY_CENTER_Z
import com.bharatbussim.game.ui.VADAKKE_BAY_PITCH_X
import com.bharatbussim.game.ui.isPointClearOfAllRoads
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.util.Locale
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.floor
import kotlin.math.hypot
import kotlin.math.min
import kotlin.math.sin

class KeralaZone1VerificationTest {

    private fun loadRealThrissurRoads(): List<ThrissurOsmRoad> {
        val candidates = listOf(
            File("src/main/assets/thrissur_osm_roads.json"),
            File("app/src/main/assets/thrissur_osm_roads.json"),
            File("/app/applet/app/src/main/assets/thrissur_osm_roads.json")
        )
        val assetFile = candidates.firstOrNull { it.exists() }
            ?: error("Could not locate thrissur_osm_roads.json")
        return ThrissurRoadRepository.loadFromJson(assetFile.readText(Charsets.UTF_8))
    }

    @Test
    fun zone1KitModels_validMeshes_atlasLayers_andSlotBudget() {
        val z1Models = KeralaZone1KitBuilder.buildAllZone1Models()
        assertTrue("Expected >= 28 Zone 1 models, got ${z1Models.size}", z1Models.size >= 28)
        for ((id, asset) in z1Models) {
            assertTrue("Zone 1 model ID must start with z1_: $id", id.startsWith("z1_"))
            assertTrue("$id must be static-merged", KeralaSceneryGlSystem.isMergedStaticModel(id, asset.atlasGroup))
            val lod = asset.lod0
            assertTrue("$id must have vertices", lod.vertexCount > 0)
            assertTrue("$id must have valid triangle indices", lod.indexCount > 0 && lod.indexCount % 3 == 0)
            assertEquals("$id vertex stride mismatch", lod.vertexCount * 10, lod.vertices.size)
            for (v in 0 until lod.vertexCount) {
                val packed = lod.vertices[v * 10 + 8].toInt()
                val layer = packed ushr 4
                assertTrue(
                    "$id vertex $v references out-of-range atlas layer $layer (total=${BuildingAtlasLayers.TOTAL_LAYERS})",
                    layer in 0 until BuildingAtlasLayers.TOTAL_LAYERS
                )
            }
            for (idxS in lod.indices) {
                val idx = idxS.toInt() and 0xFFFF
                assertTrue("$id index $idx out of bounds (${lod.vertexCount})", idx < lod.vertexCount)
            }
        }

        val allAssets = KeralaWorldSceneryProvider.getAllModelAssets()
        println("Total registered SceneryModelAssets = ${allAssets.size} / ${KeralaSceneryGlSystem.MAX_MODEL_SLOTS}")
        assertTrue(
            "Total model assets (${allAssets.size}) must fit in ${KeralaSceneryGlSystem.MAX_MODEL_SLOTS} GL slots",
            allAssets.size <= KeralaSceneryGlSystem.MAX_MODEL_SLOTS
        )
        assertEquals(SignAtlasLayers.TOTAL_LAYERS, KeralaScenerySignBaker.SIGN_CATALOG.size)
    }

    @Test
    fun zone1Landmarks_allPresent_roadClear_andSakthanVadakkeBaysUnobstructed() {
        val roads = loadRealThrissurRoads()
        ThrissurFuelStationSystem.ensurePlacements(roads)
        val bundle = KeralaWorldSceneryProvider.buildContent(roads)
        val instances = bundle.instances
        val assets = bundle.assets

        // Verify every single placed instance resolves to a valid model asset
        val missingModels = instances.map { it.modelId }.filter { assets[it] == null }.distinct()
        assertTrue("Missing model assets: $missingModels", missingModels.isEmpty())

        fun countModel(id: String) = instances.count { it.modelId == id }

        // 1. Swaraj Round & Maidan
        assertTrue("Swaraj bollards >= 40", countModel(KeralaZone1KitBuilder.MODEL_SWARAJ_BOLLARD) >= 40)
        assertTrue("Maidan Chuttumathil arc >= 16", countModel(KeralaZone1KitBuilder.MODEL_MAIDAN_CHUTTUMATHIL_ARC) >= 16)
        assertEquals("6 Aalthara platforms", 6, countModel(KeralaZone1KitBuilder.MODEL_MAIDAN_AALTHARA))
        assertEquals("Nehru Park pavilion", 1, countModel(KeralaZone1KitBuilder.MODEL_NEHRU_PARK_PAVILION))
        assertEquals("Nehru Park benches", 4, countModel(KeralaZone1KitBuilder.MODEL_PARK_BENCH))

        // Outer Swaraj Round continuous commercial frontage (R in 75..125m around 3.1, 18.0)
        val swarajOuterBuildings = instances.count {
            it.modelId.startsWith("bldg_") && hypot(it.cx - 3.1f, it.cz - 18.0f) in 75f..125f
        }
        println("Swaraj Round outer commercial buildings = $swarajOuterBuildings")
        assertTrue("Expected continuous Swaraj Round outer frontage (>= 16), got $swarajOuterBuildings", swarajOuterBuildings >= 16)

        // 2. Vadakkumnathan Temple
        assertEquals("4 Temple Gopurams", 4, countModel(KeralaZone1KitBuilder.MODEL_TEMPLE_GOPURAM))
        assertEquals(1, countModel(KeralaZone1KitBuilder.MODEL_TEMPLE_CHUTTUMATHIL))
        assertEquals(1, countModel(KeralaZone1KitBuilder.MODEL_TEMPLE_VILAKKUMADAM))
        assertEquals(1, countModel(KeralaZone1KitBuilder.MODEL_TEMPLE_VATTA_SREEKOVIL))
        assertEquals(1, countModel(KeralaZone1KitBuilder.MODEL_TEMPLE_KOOTHAMBALAM))
        assertEquals(1, countModel(KeralaZone1KitBuilder.MODEL_TEMPLE_KODIMARAM))
        assertEquals(2, countModel(KeralaZone1KitBuilder.MODEL_TEMPLE_DEEPASTAMBHAM))
        assertEquals(4, countModel(KeralaZone1KitBuilder.MODEL_KULAM_CORNER_LAMP))

        // 3. Puthanpally Basilica
        assertEquals(1, countModel(KeralaZone1KitBuilder.MODEL_BASILICA_PUTHANPALLY))

        // 4. Sakthan Bus Stand (rebuilt to premium terminal suite while preserving clock tower & Bay 1 spawn)
        assertEquals(1, countModel("term_sakthan_apron_main"))
        assertEquals(1, countModel("term_sakthan_apron_south"))
        assertEquals(1, countModel("term_sakthan_redbrick_clocktower"))
        assertEquals(1, countModel("term_sakthan_space_truss_gate"))
        assertEquals(1, countModel("term_sakthan_block_a_spacetruss"))
        assertEquals(2, countModel("term_sakthan_block_bc_shed"))
        assertEquals(1, countModel("term_sakthan_municipal_office"))
        assertEquals(1, countModel("term_sakthan_outer_shops"))
        assertTrue(
            "Sakthan Red-Brick Clock Tower must remain at (-27.2, -146.5)",
            instances.any {
                it.modelId == "term_sakthan_redbrick_clocktower" &&
                    hypot(it.cx - (-27.2f), it.cz - (-146.5f)) < 0.25f
            }
        )
        assertTrue("High-mast terminal floodlights >= 10", countModel("term_prop_high_mast") >= 10)

        // 5. Vadakke Bus Stand (rebuilt to premium terminal suite with angled echelon bays 1..8 preserved)
        assertEquals(1, countModel("term_vadakke_apron"))
        assertEquals(1, countModel("term_vadakke_brick_gateway"))
        assertEquals(1, countModel("term_vadakke_brick_commercial"))
        assertEquals(1, countModel("term_vadakke_cantilever_canopy"))
        assertEquals(1, countModel("term_vadakke_parcel_tea_row"))

        // 6. Thrissur Central Railway Station
        assertEquals(1, countModel(KeralaZone1KitBuilder.MODEL_RAIL_COLONIAL_STATION))
        assertEquals(1, countModel(KeralaZone1KitBuilder.MODEL_RAIL_PLATFORMS))
        assertEquals(1, countModel(KeralaZone1KitBuilder.MODEL_RAIL_FOB))
        assertEquals(5, countModel(KeralaZone1KitBuilder.MODEL_RAIL_OHE_GANTRY))
        assertEquals(1, countModel(KeralaZone1KitBuilder.MODEL_RAIL_WAP7_LOCO))
        assertEquals(4, countModel(KeralaZone1KitBuilder.MODEL_RAIL_ICF_COACH))

        // 7. Manikandanal Junction
        assertEquals(1, countModel(KeralaZone1KitBuilder.MODEL_MANIKANDANAL_AUTO_STAND))

        // 8. Verify EVERY Zone 1 ground-level obstacle (except portal-spanning superstructures) is strictly clear of all OSM roads!
        val checkGroundIds = setOf(
            KeralaZone1KitBuilder.MODEL_SWARAJ_BOLLARD,
            KeralaZone1KitBuilder.MODEL_MAIDAN_CHUTTUMATHIL_ARC,
            KeralaZone1KitBuilder.MODEL_MAIDAN_AALTHARA,
            KeralaZone1KitBuilder.MODEL_NEHRU_PARK_PAVILION,
            KeralaZone1KitBuilder.MODEL_PARK_BENCH,
            KeralaZone1KitBuilder.MODEL_TEMPLE_GOPURAM,
            KeralaZone1KitBuilder.MODEL_BASILICA_PUTHANPALLY,
            "term_sakthan_redbrick_clocktower",
            "term_sakthan_municipal_office",
            KeralaZone1KitBuilder.MODEL_MANIKANDANAL_AUTO_STAND
        )
        val badRoadHits = ArrayList<String>()
        for (inst in instances) {
            if (inst.modelId in checkGroundIds) {
                val margin = if (inst.modelId == KeralaZone1KitBuilder.MODEL_SWARAJ_BOLLARD) 0.1f else 0.5f
                if (!isPointClearOfAllRoads(inst.cx, inst.cz, roads, margin)) {
                    badRoadHits.add("${inst.modelId}@(${inst.cx},${inst.cz})")
                }
            }
        }
        assertTrue("Zone 1 ground objects intrude on roads: $badRoadHits", badRoadHits.isEmpty())

        // 9. Build real collision system & verify Hino RM2 Bay 1..8 spawns at Sakthan and Bays 1..8 at Vadakke + Swaraj Round lane!
        val buildingObbs = KeralaWorldSceneryProvider.getBuildingColliders(roads)
        val propTreeCircles = KeralaWorldSceneryProvider.getPropAndTreeColliders(roads)
        ThrissurCollisionSystem.rebuild(buildingObbs, propTreeCircles, emptyList(), emptyList())

        for (bay in 1..8) {
            val bayX = -19.75f + (bay - 1) * 5.0f
            val res = ThrissurCollisionSystem.resolveBusCollision(Vec3(bayX, 0.06f, -181.5f), 0f, 0f, 0f)
            assertFalse("Sakthan Bay $bay at ($bayX, -181.5) blocked by ${res.obstacleLabel}", res.hit)
        }
        // Sakthan North Entry portal (7.0, -140.0) & South Exit portal (26.5, -207.5)
        assertFalse("Sakthan North Entry blocked", ThrissurCollisionSystem.resolveBusCollision(Vec3(7.0f, 0.06f, -140.0f), 0f, 0f, 0f).hit)
        assertFalse("Sakthan South Exit blocked", ThrissurCollisionSystem.resolveBusCollision(Vec3(26.5f, 0.06f, -207.5f), 0f, 0f, 0f).hit)

        // Vadakke Bays 1..8 + East Entry (-21.5, 200.5) + West Exit (-47.5, 200.5)
        val vadakkeSpawnYaw = (PI + 0.24).toFloat()
        for (bay in 0..7) {
            val bx = VADAKKE_BAY_1_CENTER_X + bay * VADAKKE_BAY_PITCH_X
            val res = ThrissurCollisionSystem.resolveBusCollision(Vec3(bx, 0.06f, VADAKKE_BAY_CENTER_Z), vadakkeSpawnYaw, 0f, 0f)
            assertFalse("Vadakke Bay ${bay + 1} at ($bx, $VADAKKE_BAY_CENTER_Z) blocked by ${res.obstacleLabel}", res.hit)
        }
        assertFalse("Vadakke East Entry blocked", ThrissurCollisionSystem.resolveBusCollision(Vec3(-21.5f, 0.06f, 200.5f), 0f, 0f, 0f).hit)
        assertFalse("Vadakke West Exit blocked", ThrissurCollisionSystem.resolveBusCollision(Vec3(-47.5f, 0.06f, 200.5f), 0f, 0f, 0f).hit)

        // Swaraj Round full 360-degree carriageway drive-through check (centerline R=66m)
        for (deg in 0 until 360 step 10) {
            val rad = Math.toRadians(deg.toDouble()).toFloat()
            val px = 3.1f + cos(rad) * 66.0f
            val pz = 18.0f + sin(rad) * 66.0f
            val yaw = rad + (PI * 0.5).toFloat()
            val res = ThrissurCollisionSystem.resolveBusCollision(Vec3(px, 0.06f, pz), yaw, 0f, 0f)
            assertFalse("Swaraj Round carriageway blocked at deg=$deg ($px,$pz) by ${res.obstacleLabel}", res.hit)
        }
    }

    @Test
    fun swarajRoundWorstCase_profilesDrawCallsAndTrianglesWithinUltraBudget() {
        val roads = loadRealThrissurRoads()
        val bundle = KeralaWorldSceneryProvider.buildContent(roads)
        val assets = bundle.assets
        val instances = bundle.instances

        val chunkMap = HashMap<Long, ArrayList<SceneryInstance>>(2048)
        for (inst in instances) {
            val gx = floor(inst.cx / 100f).toInt()
            val gz = floor(inst.cz / 100f).toInt()
            val key = (gx.toLong() shl 32) or (gz.toLong() and 0xFFFFFFFFL)
            chunkMap.getOrPut(key) { ArrayList(32) }.add(inst)
        }

        val grid = RoadGraphChunkGrid(chunkSizeM = 100f)
        grid.rebuildFromRoads(roads, corridorPaddingCells = KeralaSceneryGlSystem.CORRIDOR_PADDING_CELLS)

        val quality = GraphicsQualityPreset.ULTRA
        val chunksOut = ArrayList<RoadGraphChunkCell>(128)
        val baselineNonSceneryDc = 42
        val baselineNonSceneryTris = 42_000L

        var worstDc = 0
        var worstTris = 0L
        var worstProbe = ""

        val probes = ArrayList<Triple<String, Pair<Float, Float>, Pair<Float, Float>>>()
        // 8 angles around Swaraj Round looking tangent AND inward toward Vadakkumnathan Temple
        for (deg in 0 until 360 step 45) {
            val rad = Math.toRadians(deg.toDouble()).toFloat()
            val px = 3.1f + cos(rad) * 66f
            val pz = 18.0f + sin(rad) * 66f
            probes.add(Triple("Swaraj_Tangent_$deg", px to pz, -sin(rad) to cos(rad)))
            probes.add(Triple("Swaraj_Inward_$deg", px to pz, -cos(rad) to -sin(rad)))
        }
        probes.add(Triple("Sakthan_Bay1", -19.75f to -181.5f, 0f to 1f))
        probes.add(Triple("Vadakke_Entry", -21.5f to 200.5f, 0f to 1f))
        probes.add(Triple("Thrissur_Rail", -66f to -142f, -1f to 0f))
        probes.add(Triple("Manikandanal_N", 18f to -72f, 0f to 1f))

        for ((label, pos, fwd) in probes) {
            val camX = pos.first; val camZ = pos.second
            val fwdX = fwd.first; val fwdZ = fwd.second
            val rightX = fwdZ; val rightZ = -fwdX

            grid.queryChunksInRadius(camX, camZ, quality.streamRadiusM, chunksOut)
            val activeCount = min(chunksOut.size, quality.maxActiveChunks)

            val staticMergedChunks = HashSet<String>(32)
            val instancedBuckets = HashMap<String, Int>(128)
            val shadowBuckets = HashSet<String>(64)
            var lod0Trees = 0
            var sceneryTris = 0L
            var shadowTris = 0L

            for (ci in 0 until activeCount) {
                val c = chunksOut[ci]
                val key = (c.cellX.toLong() shl 32) or (c.cellZ.toLong() and 0xFFFFFFFFL)
                val list = chunkMap[key] ?: continue
                for (inst in list) {
                    val asset = assets[inst.modelId] ?: continue
                    val dx = inst.cx - camX; val dz = inst.cz - camZ
                    val dist = hypot(dx, dz)
                    if (dist > asset.maxDrawDist * quality.sceneryDrawDistScale) continue
                    val czFwd = dx * fwdX + dz * fwdZ
                    val rad = (asset.halfX * inst.scale).coerceAtLeast(1.5f)
                    if (czFwd < -rad) continue
                    val cxRight = dx * rightX + dz * rightZ
                    if (abs(cxRight) > czFwd * 0.94f + rad + 2.0f) continue

                    val isStaticMerged = KeralaSceneryGlSystem.isMergedStaticModel(inst.modelId, asset.atlasGroup)
                    if (isStaticMerged) {
                        staticMergedChunks.add("$key#${asset.atlasGroup.ordinal}")
                        val mesh = if (dist > asset.lod0MaxDist && asset.lod1 != null) asset.lod1!! else asset.lod0
                        sceneryTris += (mesh.indexCount / 3).toLong()
                    } else {
                        val isTree = inst.modelId.startsWith("tree_")
                        var lodTier = when {
                            dist <= asset.lod0MaxDist -> 0
                            dist <= asset.lod1MaxDist -> 1
                            dist <= asset.lod2MaxDist -> 2
                            else -> 3
                        }
                        if (lodTier == 0 && isTree) {
                            if (lod0Trees >= KeralaSceneryGlSystem.MAX_LOD0_TREES_ULTRA) lodTier = 1 else lod0Trees++
                        }
                        val mesh = when (lodTier) {
                            0 -> asset.lod0
                            1 -> asset.lod1 ?: asset.lod0
                            2 -> asset.lod2 ?: asset.lod1 ?: asset.lod0
                            else -> asset.billboard ?: asset.lod2 ?: asset.lod0
                        }
                        instancedBuckets["${asset.id}#$lodTier"] = (instancedBuckets["${asset.id}#$lodTier"] ?: 0) + 1
                        sceneryTris += (mesh.indexCount / 3).toLong()
                    }

                    if (dist <= 78f && asset.shadowProxy != null) {
                        shadowBuckets.add(asset.id)
                        shadowTris += (asset.shadowProxy.indexCount / 3).toLong()
                    }
                }
            }

            val totalDc = baselineNonSceneryDc + staticMergedChunks.size + instancedBuckets.size + shadowBuckets.size
            val totalTris = baselineNonSceneryTris + sceneryTris + shadowTris
            if (totalDc > worstDc || (totalDc == worstDc && totalTris > worstTris)) {
                worstDc = totalDc
                worstTris = totalTris
                worstProbe = label
            }
        }

        println(
            String.format(
                Locale.US,
                "Zone1WorstCase[%s]: DC=%d (limit <= 175) | TRI=%.1fK (limit <= 155K)",
                worstProbe, worstDc, worstTris / 1000f
            )
        )
        assertTrue("Zone 1 worst-case DC ($worstDc at $worstProbe) <= 175", worstDc <= 175)
        assertTrue("Zone 1 worst-case Tris (${worstTris / 1000}K at $worstProbe) <= 155K", worstTris <= 155_000L)
    }
}
