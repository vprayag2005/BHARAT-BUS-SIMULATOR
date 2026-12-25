package com.bharatbussim.game.scenery

import com.bharatbussim.game.model.ThrissurCollisionSystem
import com.bharatbussim.game.model.ThrissurOsmRoad
import com.bharatbussim.game.model.ThrissurRoadRepository
import com.bharatbussim.game.model.Vec3
import com.bharatbussim.game.scenery.buildings.BuildingAtlasLayers
import com.bharatbussim.game.scenery.buildings.KeralaZone2KitBuilder
import com.bharatbussim.game.scenery.buildings.KeralaZone3KitBuilder
import com.bharatbussim.game.scenery.signs.KeralaScenerySignBaker
import com.bharatbussim.game.scenery.signs.SignAtlasLayers
import com.bharatbussim.game.ui.ThrissurAnimatedWaterBuilder
import com.bharatbussim.game.ui.ThrissurFuelStationSystem
import com.bharatbussim.game.ui.Zone2Nh544KuthiranRenderer
import com.bharatbussim.game.ui.Zone3Nh544SouthRenderer
import com.bharatbussim.game.ui.isPointClearOfAllRoads
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.util.Locale
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.floor
import kotlin.math.hypot
import kotlin.math.min

class KeralaZone2And3VerificationTest {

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
    fun zone2And3KitModels_validMeshes_atlasLayers_staticMerged_andSlotBudget() {
        val z2Models = KeralaZone2KitBuilder.buildAllZone2Models()
        val z3Models = KeralaZone3KitBuilder.buildAllZone3Models()
        assertEquals("Expected 11 Zone 2 curated models", 11, z2Models.size)
        assertEquals("Expected 13 Zone 3 curated models", 13, z3Models.size)

        val combined = LinkedHashMap<String, SceneryModelAsset>()
        combined.putAll(z2Models)
        combined.putAll(z3Models)

        for ((id, asset) in combined) {
            assertTrue("Model ID must start with z2_ or z3_: $id", id.startsWith("z2_") || id.startsWith("z3_"))
            assertTrue("$id must be static-merged per 100m chunk", KeralaSceneryGlSystem.isMergedStaticModel(id, asset.atlasGroup))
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
        println("Total registered SceneryModelAssets (Zones 1+2+3) = ${allAssets.size} / ${KeralaSceneryGlSystem.MAX_MODEL_SLOTS}")
        assertTrue(
            "Total model assets (${allAssets.size}) must fit in ${KeralaSceneryGlSystem.MAX_MODEL_SLOTS} GL slots",
            allAssets.size <= KeralaSceneryGlSystem.MAX_MODEL_SLOTS
        )

        // Verify Sign Catalog integrity: zero blank/placeholder/gibberish entries
        assertEquals(SignAtlasLayers.TOTAL_LAYERS, KeralaScenerySignBaker.SIGN_CATALOG.size)
        val forbiddenTerms = listOf("lorem", "ipsum", "placeholder", "todo", "sample", "test sign")
        for ((layer, spec) in KeralaScenerySignBaker.SIGN_CATALOG) {
            assertTrue("Sign layer $layer has blank text", spec.displayText.isNotBlank())
            val lower = spec.displayText.lowercase(Locale.US)
            for (bad in forbiddenTerms) {
                assertFalse("Sign layer $layer contains forbidden term '$bad': ${spec.displayText}", lower.contains(bad))
            }
        }

        // Verify animated water builder includes Kuthiran hillside streams & Zone 3 rivers
        val water = ThrissurAnimatedWaterBuilder.buildIfNeeded()
        assertTrue("Animated water surface vertices must be populated", water.surfaceVertexCount > 1500)
        assertTrue("Animated water mist vertices must be populated", water.mistVertexCount > 0)
    }

    @Test
    fun zone2And3Corridors_allLandmarksPresent_zeroRoadAndCorridorIntrusion() {
        val roads = loadRealThrissurRoads()
        ThrissurFuelStationSystem.ensurePlacements(roads)
        val bundle = KeralaWorldSceneryProvider.buildContent(roads)
        val instances = bundle.instances
        val assets = bundle.assets

        val missingModels = instances.map { it.modelId }.filter { assets[it] == null }.distinct()
        assertTrue("Missing model assets: $missingModels", missingModels.isEmpty())

        fun countModel(id: String) = instances.count { it.modelId == id }

        // --- ZONE 2 CHECKS ---
        assertTrue("Mannuthy 4-way quadrant islands >= 4", countModel(KeralaZone2KitBuilder.MODEL_MANNUTHY_ISLAND) >= 4)
        assertEquals("Mannuthy 25m High-Mast", 1, countModel(KeralaZone2KitBuilder.MODEL_MANNUTHY_HIGHMAST))
        assertTrue("Mannuthy KAU Gateway >= 1", countModel(KeralaZone2KitBuilder.MODEL_MANNUTHY_KAU_GATEWAY) >= 1)
        assertTrue("Mannuthy Speciality Hospital >= 1", countModel(KeralaZone2KitBuilder.MODEL_MANNUTHY_HOSPITAL) >= 1)
        assertTrue("Mannuthy Plant Nurseries >= 3", countModel(KeralaZone2KitBuilder.MODEL_MANNUTHY_NURSERY) >= 3)
        assertTrue("Mannuthy Highway Tyre Bays >= 2", countModel(KeralaZone2KitBuilder.MODEL_MANNUTHY_TYRE_BAY) >= 2)
        assertTrue("Kuthiran Granite Rock Cuttings >= 12", countModel(KeralaZone2KitBuilder.MODEL_KUTHIRAN_ROCK_CUT) >= 12)
        assertTrue("Kuthiran Red Laterite Slopes >= 10", countModel(KeralaZone2KitBuilder.MODEL_KUTHIRAN_LATERITE_SLOPE) >= 10)
        assertEquals("Legacy portal retaining walls", 0, countModel("z2_kuthiran_retaining_wall"))
        assertTrue("Rock-cut props must stay out of the sculpted portal approaches", instances.none {
            it.modelId == KeralaZone2KitBuilder.MODEL_KUTHIRAN_ROCK_CUT &&
                (it.cx in 2024f..2160f || it.cx in 3115f..3251f)
        })
        assertTrue("Kuthiran Hillside Stream Culverts >= 4", countModel(KeralaZone2KitBuilder.MODEL_KUTHIRAN_STREAM_CULVERT) >= 4)
        assertTrue("Kuthiran Forest Tea Stalls >= 2", countModel(KeralaZone2KitBuilder.MODEL_KUTHIRAN_TEA_STALL) >= 2)

        val kuthiranMountainTrees = instances.count {
            it.modelId.startsWith("tree_") && it.cx in 2000f..3280f && it.cz in 1020f..1260f
        }
        println("Kuthiran Mala mountain & portal canopy trees = $kuthiranMountainTrees")
        assertTrue("Expected dense Kuthiran Mala forest canopy (>= 180), got $kuthiranMountainTrees", kuthiranMountainTrees >= 180)

        // --- ZONE 3 CHECKS ---
        assertEquals("Ollur Forane Church Landmark", 1, countModel(KeralaZone3KitBuilder.MODEL_OLLUR_CHURCH))
        assertTrue("Ollur ROB Approach Wingwalls >= 4", countModel(KeralaZone3KitBuilder.MODEL_OLLUR_ROB_WINGWALL) >= 4)
        assertTrue("Ollur Bakery Arcades >= 3", countModel(KeralaZone3KitBuilder.MODEL_OLLUR_BAKERY_ARCADE) >= 3)
        assertEquals("Paliyekkara Toll Admin Office", 1, countModel(KeralaZone3KitBuilder.MODEL_PALIYEKKARA_TOLL_OFFICE))
        assertTrue("Paliyekkara Service Canopies >= 2", countModel(KeralaZone3KitBuilder.MODEL_PALIYEKKARA_SERVICE_CANOPY) >= 2)
        assertTrue("Paliyekkara/NH544 Highway Hotels >= 4", countModel(KeralaZone3KitBuilder.MODEL_PALIYEKKARA_HIGHWAY_HOTEL) >= 4)
        assertTrue("Paliyekkara Lorry Parking Bay Trucks >= 4", countModel(KeralaZone3KitBuilder.MODEL_PALIYEKKARA_PARKED_LORRY) >= 4)
        assertTrue("NH 544 Flex Hoardings >= 6", countModel(KeralaZone3KitBuilder.MODEL_NH544_FLEX_HOARDING) >= 6)
        assertTrue("NH 544 Commercial Showrooms >= 5", countModel(KeralaZone3KitBuilder.MODEL_NH544_SHOWROOM) >= 5)
        assertEquals("Chalakudy Bus Stand Apron", 1, countModel("term_chalakudy_apron_v2"))
        assertEquals("Chalakudy Bus Stand Platform", 1, countModel("term_chalakudy_platform_v2"))
        assertEquals("Chalakudy Bus Stand Shops", 1, countModel("term_chalakudy_shops_v2"))
        assertEquals("Chalakudy Bus Stand Compound Wall", 1, countModel("term_chalakudy_compound_wall_v2"))
        assertTrue("Chalakudy Timber Yards >= 2", countModel(KeralaZone3KitBuilder.MODEL_CHALAKUDY_TIMBER_YARD) >= 2)
        assertTrue("Kurumali & Chalakudy River Stone Revetments >= 30", countModel(KeralaZone3KitBuilder.MODEL_RIVER_REVETMENT) >= 30)
        assertTrue("Moored Wooden Vallam Boats >= 8", countModel(KeralaZone3KitBuilder.MODEL_RIVER_VALLAM_BOAT) >= 8)

        // Verify ZERO Zone 2 or Zone 3 placed ground structures intrude onto ANY road carriageway!
        val badRoadHits = ArrayList<String>()
        for (inst in instances) {
            if ((inst.modelId.startsWith("z2_") || inst.modelId.startsWith("z3_")) &&
                inst.modelId != KeralaZone3KitBuilder.MODEL_RIVER_VALLAM_BOAT
            ) {
                if (!isPointClearOfAllRoads(inst.cx, inst.cz, roads, 0.5f)) {
                    badRoadHits.add("${inst.modelId}@(${inst.cx},${inst.cz})")
                }
            }
        }
        assertTrue("Zone 2/3 structures intrude on roads: $badRoadHits", badRoadHits.isEmpty())

        // --- COLLISION DRIVE-THROUGH SWEEP ACROSS ALL ZONE 2 & ZONE 3 CORRIDORS ---
        val buildingObbs = KeralaWorldSceneryProvider.getBuildingColliders(roads)
        val propTreeCircles = KeralaWorldSceneryProvider.getPropAndTreeColliders(roads)
        ThrissurCollisionSystem.rebuild(buildingObbs, propTreeCircles, emptyList(), emptyList())

        // 1. Drive through Mannuthy -> Kuthiran, both Kuthiran Twin Tubes, Kuthiran East, Ollur ROB, Kurumali & Chalakudy Bridges
        val driveRoadIds = listOf(
            "ROAD_SWARAJ_TO_MANNUTHY",
            "ROAD_NH544_MANNUTHY_TO_KUTHIRAN",
            "ROAD_NH544_KUTHIRAN_LEFT_TUBE",
            "ROAD_NH544_KUTHIRAN_RIGHT_TUBE",
            "ROAD_NH544_KUTHIRAN_EAST_PALAKKAD",
            "ROAD_SAKTHAN_TO_OLLUR",
            "ROAD_NH544_MANNUTHY_TO_PALIYEKKARA",
            "ROAD_NH544_PALIYEKKARA_TO_CHALAKUDY"
        )
        for (rid in driveRoadIds) {
            val road = roads.find { it.id == rid } ?: error("Missing road $rid")
            val isDividedNh544 = rid == "ROAD_NH544_MANNUTHY_TO_KUTHIRAN" ||
                rid == "ROAD_NH544_KUTHIRAN_EAST_PALAKKAD" ||
                rid == "ROAD_NH544_MANNUTHY_TO_PALIYEKKARA" ||
                rid == "ROAD_NH544_PALIYEKKARA_TO_CHALAKUDY"
            var i = 0
            while (i < road.frames.size) {
                val f = road.frames[i]
                val yaw = kotlin.math.atan2(f.tangent.x, f.tangent.z)
                val rx = f.tangent.z
                val rz = -f.tangent.x
                val inTollBoothZone = (rid == "ROAD_NH544_MANNUTHY_TO_PALIYEKKARA" || rid == "ROAD_NH544_PALIYEKKARA_TO_CHALAKUDY") &&
                    kotlin.math.abs(f.pos.z - Zone3Nh544SouthRenderer.TOLL_CENTER_Z) < 44f
                if (inTollBoothZone) {
                    val px = Zone3Nh544SouthRenderer.TOLL_CENTER_X + 2.6f
                    val res = ThrissurCollisionSystem.resolveBusCollision(Vec3(px, f.pos.y + 0.06f, f.pos.z), yaw, 0f, 0f)
                    assertFalse("Road $rid blocked at frame $i ($px, ${f.pos.z}) by ${res.obstacleLabel}", res.hit)
                } else if (isDividedNh544) {
                    for (laneOff in floatArrayOf(-4.2f, 4.2f)) {
                        val px = f.pos.x + rx * laneOff
                        val pz = f.pos.z + rz * laneOff
                        val res = ThrissurCollisionSystem.resolveBusCollision(Vec3(px, f.pos.y + 0.06f, pz), yaw, 0f, 0f)
                        assertFalse("Road $rid lane ($laneOff) blocked at frame $i ($px, $pz) by ${res.obstacleLabel}", res.hit)
                    }
                } else {
                    val res = ThrissurCollisionSystem.resolveBusCollision(Vec3(f.pos.x, f.pos.y + 0.06f, f.pos.z), yaw, 0f, 0f)
                    assertFalse("Road $rid blocked at frame $i (${f.pos.x}, ${f.pos.z}) by ${res.obstacleLabel}", res.hit)
                }
                i += 2
            }
        }

        // 2. Drive through ALL 10 active Paliyekkara FASTag Toll Lanes (laneIdx 1..10 at Z = -1806)
        for (laneIdx in 1..10) {
            val lx = Zone3Nh544SouthRenderer.TOLL_CENTER_X + (laneIdx - 5.5f) * 5.2f
            for (dz in floatArrayOf(-30f, 0f, 30f)) {
                val res = ThrissurCollisionSystem.resolveBusCollision(
                    Vec3(lx, 0.06f, Zone3Nh544SouthRenderer.TOLL_CENTER_Z + dz),
                    PI.toFloat(), 0f, 0f
                )
                assertFalse(
                    "Paliyekkara Toll Lane $laneIdx at ($lx, ${Zone3Nh544SouthRenderer.TOLL_CENTER_Z + dz}) blocked by ${res.obstacleLabel}",
                    res.hit
                )
            }
        }

        // 3. Verify Pattikkad (1675, 1080) and Perambra (2315, -4040) fuel station aprons remain 100% clear!
        for ((name, fx, fz) in listOf(
            Triple("Pattikkad Fuel Station", 1675f, 1080f),
            Triple("Perambra Fuel Station", 2315f, -4040f)
        )) {
            val intruding = instances.filter {
                (it.modelId.startsWith("z2_") || it.modelId.startsWith("z3_")) &&
                    hypot(it.cx - fx, it.cz - fz) < 34f
            }
            assertTrue("$name obstructed by: ${intruding.map { it.modelId }}", intruding.isEmpty())
        }
    }

    @Test
    fun zone2And3UltraProfiling_driverAndChaseProbesWithin60FpsBudget() {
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

        val probes = listOf(
            Triple("Mannuthy_4Way_Driver", 1050.3f to 198.3f, 0.70f to 0.71f),
            Triple("Mannuthy_4Way_Chase", 1035.0f to 188.0f, 0.70f to 0.71f),
            Triple("Kuthiran_ForestGhat_Driver", 1365.0f to 915.0f, 0.80f to 0.60f),
            Triple("Kuthiran_WestPortal_Driver", 2060.0f to 1140.0f, 1.0f to 0.0f),
            Triple("Kuthiran_EastPortal_Chase", 3220.0f to 1140.0f, 1.0f to 0.0f),
            Triple("Ollur_TownEdge_Driver", 555.0f to -930.0f, 0.45f to -0.89f),
            Triple("Ollur_ROB_Approach", 958.8f to -1355.0f, 0.0f to -1.0f),
            Triple("Paliyekkara_Toll_Driver", 999.5f to -1730.0f, 0.0f to -1.0f),
            Triple("Paliyekkara_Toll_Chase", 999.5f to -1865.0f, 0.0f to 1.0f),
            Triple("Kurumali_Bridge_Driver", 1366.0f to -2160.0f, 0.0f to -1.0f),
            Triple("Kodakara_Junction_Driver", 2016.0f to -3437.0f, 0.45f to -0.89f),
            Triple("Chalakudy_Bridge_Driver", 2596.0f to -4920.0f, 0.0f to -1.0f),
            Triple("Chalakudy_SouthBusBay_Chase", 2596.0f to -5330.0f, 0.0f to -1.0f)
        )

        var worstDc = 0
        var worstTris = 0L
        var worstProbe = ""

        println("=== ZONE 2 & ZONE 3 ULTRA PROFILING (AFTER) ===")
        for ((label, pos, fwd) in probes) {
            val camX = pos.first; val camZ = pos.second
            val fwdX = fwd.first; val fwdZ = fwd.second
            val rightX = fwdZ; val rightZ = -fwdX

            grid.queryChunksInRadius(camX, camZ, quality.streamRadiusM, chunksOut)
            val activeCount = min(chunksOut.size, quality.maxActiveChunks)

            val staticMergedChunks = HashSet<String>(32)
            val instancedBuckets = HashMap<String, Int>(128)
            var sceneryTris = 0L

            for (ci in 0 until activeCount) {
                val cell = chunksOut[ci]
                val chunkCenterX = (cell.cellX + 0.5f) * 100f
                val chunkCenterZ = (cell.cellZ + 0.5f) * 100f
                val dxC = chunkCenterX - camX
                val dzC = chunkCenterZ - camZ
                val depthC = dxC * fwdX + dzC * fwdZ
                val latC = abs(dxC * rightX + dzC * rightZ)
                if (depthC < -80f || latC > depthC * 0.95f + 100f) continue

                val key = (cell.cellX.toLong() shl 32) or (cell.cellZ.toLong() and 0xFFFFFFFFL)
                val list = chunkMap[key] ?: continue

                for (inst in list) {
                    val asset = assets[inst.modelId] ?: continue
                    val dx = inst.cx - camX
                    val dz = inst.cz - camZ
                    val dist = hypot(dx, dz)
                    if (dist > asset.maxDrawDist * quality.sceneryDrawDistScale) continue

                    val depth = dx * fwdX + dz * fwdZ
                    if (depth < -16f) continue
                    val lat = abs(dx * rightX + dz * rightZ)
                    if (lat > depth * 0.85f + 22f) continue

                    val isStaticMerged = KeralaSceneryGlSystem.isMergedStaticModel(inst.modelId, asset.atlasGroup)
                    val lod = when {
                        dist <= asset.lod0MaxDist -> asset.lod0
                        dist <= asset.lod1MaxDist && asset.lod1 != null -> asset.lod1
                        dist <= asset.lod2MaxDist && asset.lod2 != null -> asset.lod2
                        asset.billboard != null -> asset.billboard
                        else -> asset.lod2 ?: asset.lod1 ?: asset.lod0
                    }
                    sceneryTris += (lod.indexCount / 3).toLong()

                    if (isStaticMerged) {
                        staticMergedChunks.add("${cell.cellX}_${cell.cellZ}_${asset.atlasGroup.ordinal}")
                    } else {
                        val tier = when {
                            dist <= asset.lod0MaxDist -> 0
                            dist <= asset.lod1MaxDist -> 1
                            dist <= asset.lod2MaxDist -> 2
                            else -> 3
                        }
                        val bKey = "${inst.modelId}_T$tier"
                        instancedBuckets[bKey] = (instancedBuckets[bKey] ?: 0) + 1
                    }
                }
            }

            val totalDc = baselineNonSceneryDc + staticMergedChunks.size + instancedBuckets.size
            val totalTris = baselineNonSceneryTris + sceneryTris
            if (totalDc > worstDc) {
                worstDc = totalDc
                worstProbe = label
            }
            if (totalTris > worstTris) worstTris = totalTris

            println(
                String.format(
                    Locale.US,
                    "  %-28s | CHK:%2d/24 | STAT_DC:%2d | INST_DC:%3d | TOTAL_DC:%3d | TRI:%6.1fK",
                    label, activeCount, staticMergedChunks.size, instancedBuckets.size, totalDc, totalTris / 1000.0
                )
            )
            assertTrue("Active chunks <= 24 at $label", activeCount <= 24)
            assertTrue("Total DC ($totalDc) <= 190 at $label", totalDc <= 190)
            assertTrue("Total Tris ($totalTris) <= 210K at $label", totalTris <= 210_000L)
        }
        println(String.format(Locale.US, "ZONE 2+3 WORST: DC=%d (%s) | TRI=%.1fK", worstDc, worstProbe, worstTris / 1000.0))
    }
}
