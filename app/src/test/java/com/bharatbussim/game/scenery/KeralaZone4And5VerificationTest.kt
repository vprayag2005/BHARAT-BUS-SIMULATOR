package com.bharatbussim.game.scenery

import com.bharatbussim.game.model.ThrissurCollisionSystem
import com.bharatbussim.game.model.ThrissurOsmRoad
import com.bharatbussim.game.model.ThrissurRoadRepository
import com.bharatbussim.game.model.Vec3
import com.bharatbussim.game.scenery.buildings.BuildingAtlasLayers
import com.bharatbussim.game.scenery.buildings.KeralaZone4KitBuilder
import com.bharatbussim.game.scenery.buildings.KeralaZone5KitBuilder
import com.bharatbussim.game.scenery.signs.KeralaScenerySignBaker
import com.bharatbussim.game.scenery.signs.SignAtlasLayers
import com.bharatbussim.game.ui.ThrissurAnimatedWaterBuilder
import com.bharatbussim.game.ui.ThrissurFuelStationSystem
import com.bharatbussim.game.ui.Zone5Nh66CoastalRenderer
import com.bharatbussim.game.ui.isPointClearOfAllRoads
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.util.Locale
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.floor
import kotlin.math.hypot
import kotlin.math.min

class KeralaZone4And5VerificationTest {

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
    fun zone4And5KitModels_validMeshes_atlasLayers_staticMerged_andSlotBudget() {
        val z4Models = KeralaZone4KitBuilder.buildAllZone4Models()
        val z5Models = KeralaZone5KitBuilder.buildAllZone5Models()
        assertEquals("Expected 15 Zone 4 curated models", 15, z4Models.size)
        assertEquals("Expected 15 Zone 5 curated models", 15, z5Models.size)

        val combined = LinkedHashMap<String, SceneryModelAsset>()
        combined.putAll(z4Models)
        combined.putAll(z5Models)

        for ((id, asset) in combined) {
            assertTrue("Model ID must start with z4_ or z5_: $id", id.startsWith("z4_") || id.startsWith("z5_"))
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
        println("Total registered SceneryModelAssets (Zones 1..5) = ${allAssets.size} / ${KeralaSceneryGlSystem.MAX_MODEL_SLOTS}")
        assertTrue(
            "Total model assets (${allAssets.size}) must fit in ${KeralaSceneryGlSystem.MAX_MODEL_SLOTS} GL slots",
            allAssets.size <= KeralaSceneryGlSystem.MAX_MODEL_SLOTS
        )

        // Verify Sign Catalog integrity across all 110 layers
        assertEquals(SignAtlasLayers.TOTAL_LAYERS, KeralaScenerySignBaker.SIGN_CATALOG.size)
        val forbiddenTerms = listOf("lorem", "ipsum", "placeholder", "todo", "sample", "test sign")
        for ((layer, spec) in KeralaScenerySignBaker.SIGN_CATALOG) {
            assertTrue("Sign layer $layer has blank text", spec.displayText.isNotBlank())
            val lower = spec.displayText.lowercase(Locale.US)
            for (bad in forbiddenTerms) {
                assertFalse("Sign layer $layer contains forbidden term '$bad': ${spec.displayText}", lower.contains(bad))
            }
        }

        // Verify animated water builder covers Kole wetlands, Bharathappuzha, Chettuva, Canoli, Kottapuram, Arabian Sea
        val water = ThrissurAnimatedWaterBuilder.buildIfNeeded()
        assertTrue("Animated water surface vertices must be populated", water.surfaceVertexCount > 1500)
        assertTrue("Animated water mist vertices must be populated", water.mistVertexCount > 0)
    }

    @Test
    fun zone4And5Corridors_allLandmarksPresent_zeroRoadAndCorridorIntrusion() {
        val roads = loadRealThrissurRoads()
        ThrissurFuelStationSystem.ensurePlacements(roads)
        val bundle = KeralaWorldSceneryProvider.buildContent(roads)
        val instances = bundle.instances
        val assets = bundle.assets

        val missingModels = instances.map { it.modelId }.filter { assets[it] == null }.distinct()
        assertTrue("Missing model assets: $missingModels", missingModels.isEmpty())

        fun countModel(id: String) = instances.count { it.modelId == id }
        val z4z5Counts = instances.filter { it.modelId.startsWith("z4_") || it.modelId.startsWith("z5_") }
            .groupingBy { it.modelId }.eachCount().toSortedMap()
        println("=== ZONE 4 & 5 MODEL COUNTS ===")
        for ((k, v) in z4z5Counts) println("  $k = $v")

        // --- ZONE 4 CHECKS (Wadakkanchery, Shoranur, Kole Wetlands & Rail Corridor) ---
        assertTrue("Wadakkanchery Market Arcades >= 6 (got ${countModel(KeralaZone4KitBuilder.MODEL_WKY_MARKET_ARCADE)})", countModel(KeralaZone4KitBuilder.MODEL_WKY_MARKET_ARCADE) >= 6)
        assertTrue("Wadakkanchery Bakeries & Coolbars >= 3", countModel(KeralaZone4KitBuilder.MODEL_WKY_BAKERY_COOLBAR) >= 3)
        assertTrue("Wadakkanchery Thattukadas >= 3", countModel(KeralaZone4KitBuilder.MODEL_WKY_THATTUKADA) >= 3)
        assertTrue("Wadakkanchery Milma Booths >= 2", countModel(KeralaZone4KitBuilder.MODEL_WKY_MILMA_BOOTH) >= 2)
        assertTrue("Wadakkanchery Auto Stands >= 2", countModel(KeralaZone4KitBuilder.MODEL_WKY_AUTO_STAND) >= 2)
        assertTrue("Wadakkanchery Bus Stops >= 2", countModel(KeralaZone4KitBuilder.MODEL_WKY_BUS_STOP) >= 2)

        assertTrue("Shoranur Rail Yard Tracks >= 6", countModel(KeralaZone4KitBuilder.MODEL_SRR_RAIL_YARD_TRACKS) >= 6)
        assertTrue("Shoranur Signal Gantries >= 3", countModel(KeralaZone4KitBuilder.MODEL_SRR_SIGNAL_GANTRY) >= 3)
        assertTrue("Shoranur Railway Quarters >= 5", countModel(KeralaZone4KitBuilder.MODEL_SRR_RAILWAY_QUARTERS) >= 5)
        assertTrue("Shoranur Junction Lodges & Shops >= 4", countModel(KeralaZone4KitBuilder.MODEL_SRR_JUNCTION_LODGE) >= 4)

        assertTrue("Kole Flooded Paddy Bunds >= 10", countModel(KeralaZone4KitBuilder.MODEL_KOLE_PADDY_FLOODED) >= 10)
        assertTrue("Kole Sprouting/Lush Paddy Bunds >= 10", countModel(KeralaZone4KitBuilder.MODEL_KOLE_PADDY_SPROUT_LUSH) >= 10)
        assertTrue("Kole Golden Harvest Paddy Bunds >= 10", countModel(KeralaZone4KitBuilder.MODEL_KOLE_PADDY_GOLDEN) >= 10)
        assertTrue("Kole Rustic Canal Bridges >= 4", countModel(KeralaZone4KitBuilder.MODEL_KOLE_RUSTIC_BRIDGE) >= 4)
        assertTrue("Kole Egret & Homestead Clusters >= 6", countModel(KeralaZone4KitBuilder.MODEL_KOLE_EGRET_HOMESTEAD) >= 6)

        // --- ZONE 5 CHECKS (Guruvayur, Chavakkad, Chettuva, Nattika, Triprayar, Kottapuram) ---
        assertEquals("Guruvayur East Nada Temple Gopuram", 1, countModel(KeralaZone5KitBuilder.MODEL_GVR_EAST_NADA_TEMPLE))
        assertEquals("Guruvayur Bus Stand Apron", 1, countModel("term_guruvayur_apron_v2"))
        assertEquals("Guruvayur Bus Stand Platform", 1, countModel("term_guruvayur_platform_v2"))
        assertEquals("Guruvayur Bus Stand Shops", 1, countModel("term_guruvayur_shops_v2"))
        assertEquals("Guruvayur Bus Stand Compound Wall", 1, countModel("term_guruvayur_compound_wall_v2"))
        assertTrue("Guruvayur Pilgrim Lodges >= 4", countModel(KeralaZone5KitBuilder.MODEL_GVR_PILGRIM_LODGE) >= 4)
        assertTrue("Guruvayur Prasadam & Flower Stalls >= 4", countModel(KeralaZone5KitBuilder.MODEL_GVR_PRASADAM_FLOWER_STALL) >= 4)
        assertTrue("Guruvayur Silk & Gold Showrooms >= 2", countModel(KeralaZone5KitBuilder.MODEL_GVR_SILK_GOLD_SHOWROOM) >= 2)

        assertTrue("Chavakkad Fish Market Halls >= 1", countModel(KeralaZone5KitBuilder.MODEL_CVK_FISH_MARKET_HALL) >= 1)
        assertTrue("Chavakkad Juma Masjid >= 1", countModel(KeralaZone5KitBuilder.MODEL_CVK_JUMA_MASJID) >= 1)
        assertTrue("Chavakkad Gulf Villas >= 4", countModel(KeralaZone5KitBuilder.MODEL_CVK_GULF_VILLA) >= 4)
        assertTrue("Chavakkad Seawall Boats & Nets >= 4", countModel(KeralaZone5KitBuilder.MODEL_CVK_SEAWALL_BOATS_NETS) >= 4)

        assertTrue("Chettuva Chinese Fishing Nets >= 4", countModel(KeralaZone5KitBuilder.MODEL_CHT_CHINESE_NET) >= 4)
        assertTrue("Chettuva Harbour Boathouses >= 3", countModel(KeralaZone5KitBuilder.MODEL_CHT_HARBOUR_BOATHOUSE) >= 3)
        assertTrue("Nattika Toll Admin & Rest Bays >= 2", countModel(KeralaZone5KitBuilder.MODEL_NTK_TOLL_ADMIN_BAY) >= 2)

        assertTrue("Triprayar Sree Rama Temple Ghat >= 1", countModel(KeralaZone5KitBuilder.MODEL_TPR_SRIRAMA_TEMPLE_GHAT) >= 1)
        assertTrue("Triprayar Riverside Jetty & Fish Stalls >= 3", countModel(KeralaZone5KitBuilder.MODEL_TPR_RIVERSIDE_JETTY_STALLS) >= 3)
        assertTrue("Kottapuram Lagoon Revetments & Quays >= 6", countModel(KeralaZone5KitBuilder.MODEL_KTP_LAGOON_REVETMENT_QUAY) >= 6)

        // Verify ZERO Zone 4 or Zone 5 placed ground structures intrude onto ANY road carriageway!
        val badRoadHits = ArrayList<String>()
        for (inst in instances) {
            if (inst.modelId.startsWith("z4_") || inst.modelId.startsWith("z5_")) {
                if (!isPointClearOfAllRoads(inst.cx, inst.cz, roads, 0.5f)) {
                    badRoadHits.add("${inst.modelId}@(${inst.cx},${inst.cz})")
                }
            }
        }
        assertTrue("Zone 4/5 structures intrude on roads: $badRoadHits", badRoadHits.isEmpty())

        // --- COLLISION DRIVE-THROUGH SWEEP ACROSS ALL ZONE 4 & ZONE 5 CORRIDORS ---
        val buildingObbs = KeralaWorldSceneryProvider.getBuildingColliders(roads)
        val propTreeCircles = KeralaWorldSceneryProvider.getPropAndTreeColliders(roads)
        ThrissurCollisionSystem.rebuild(buildingObbs, propTreeCircles, emptyList(), emptyList())

        val driveRoadIds = listOf(
            "ROAD_THRISSUR_TO_SHORANUR",
            "ROAD_WEST_FORT_TO_KANJANI",
            "ROAD_SH69_THRISSUR_MUTHUVARA_GURUVAYUR",
            "ROAD_KANJANI_TO_GURUVAYUR_CHAVAKKAD",
            "ROAD_NH66_CHAVAKKAD_TO_TRIPRAYAR",
            "ROAD_NH66_TRIPRAYAR_TO_KOTTAPURAM",
            "ROAD_SH61_TRIPRAYAR_TO_KANJANI"
        )
        for (rid in driveRoadIds) {
            val road = roads.find { it.id == rid } ?: error("Missing road $rid")
            val isNh66Divided = rid == "ROAD_NH66_CHAVAKKAD_TO_TRIPRAYAR" || rid == "ROAD_NH66_TRIPRAYAR_TO_KOTTAPURAM"
            var i = 0
            while (i < road.frames.size) {
                val f = road.frames[i]
                val yaw = atan2(f.tangent.x, f.tangent.z)
                val rx = f.tangent.z
                val rz = -f.tangent.x
                val inNattikaBoothZone = rid == "ROAD_NH66_CHAVAKKAD_TO_TRIPRAYAR" &&
                    abs(f.pos.z - Zone5Nh66CoastalRenderer.NATTIKA_CENTER_Z) < 42f
                if (inNattikaBoothZone) {
                    val px = Zone5Nh66CoastalRenderer.NATTIKA_CENTER_X + 2.7f
                    val res = ThrissurCollisionSystem.resolveBusCollision(Vec3(px, f.pos.y + 0.06f, f.pos.z), yaw, 0f, 0f)
                    assertFalse("Road $rid blocked at frame $i ($px, ${f.pos.z}) by ${res.obstacleLabel}", res.hit)
                } else if (isNh66Divided) {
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

        // Drive through ALL 10 Nattika FASTag Toll Lanes (laneIdx 0..9 at Z = -1850)
        for (laneIdx in 0 until Zone5Nh66CoastalRenderer.NATTIKA_LANE_COUNT) {
            val lx = Zone5Nh66CoastalRenderer.NATTIKA_CENTER_X +
                (laneIdx - (Zone5Nh66CoastalRenderer.NATTIKA_LANE_COUNT - 1) * 0.5f) *
                Zone5Nh66CoastalRenderer.NATTIKA_LANE_PITCH
            for (dz in floatArrayOf(-28f, 0f, 28f)) {
                val res = ThrissurCollisionSystem.resolveBusCollision(
                    Vec3(lx, 0.06f, Zone5Nh66CoastalRenderer.NATTIKA_CENTER_Z + dz),
                    PI.toFloat(), 0f, 0f
                )
                assertFalse(
                    "Nattika Toll Lane $laneIdx at ($lx, ${Zone5Nh66CoastalRenderer.NATTIKA_CENTER_Z + dz}) blocked by ${res.obstacleLabel}",
                    res.hit
                )
            }
        }

        // Verify Zone 4 & 5 Fuel Station aprons remain 100% clear
        for ((name, fx, fz) in listOf(
            Triple("Wadakkanchery Fuel Station", 94.5f, 2110f),
            Triple("Mundur Fuel Station", -1740f, 1025f),
            Triple("Vadanappally Fuel Station", -3225f, -665f),
            Triple("Mathilakam Fuel Station", -1815f, -3335f)
        )) {
            val intruding = instances.filter {
                (it.modelId.startsWith("z4_") || it.modelId.startsWith("z5_")) &&
                    hypot(it.cx - fx, it.cz - fz) < 32f
            }
            assertTrue("$name obstructed by: ${intruding.map { it.modelId }}", intruding.isEmpty())
        }
    }

    @Test
    fun zone4And5UltraProfiling_driverAndChaseProbesWithin60FpsBudget() {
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
            Triple("Wadakkanchery_Market_Driver", 52.0f to 1365.0f, 0.0f to 1.0f),
            Triple("Wadakkanchery_Market_Chase", 52.0f to 1345.0f, 0.0f to 1.0f),
            Triple("Shoranur_Junction_Driver", 215.0f to 3190.0f, 0.25f to 0.97f),
            Triple("Shoranur_Junction_Chase", 210.0f to 3165.0f, 0.25f to 0.97f),
            Triple("Kole_SH75_Paddy_Driver", -1250.0f to 110.0f, -1.0f to 0.0f),
            Triple("Kole_Enamavu_Bridge_Chase", -1610.0f to 120.0f, -1.0f to 0.0f),
            Triple("Guruvayur_EastNada_Driver", -2666.0f to 1145.0f, -1.0f to 0.0f),
            Triple("Guruvayur_EastNada_Chase", -2645.0f to 1145.0f, -1.0f to 0.0f),
            Triple("Chavakkad_Market_Driver", -4320.0f to 1020.0f, -1.0f to 0.0f),
            Triple("Chettuva_Bridge_Driver", -3664.0f to 220.0f, 0.0f to -1.0f),
            Triple("Nattika_Toll_Driver", -2536.0f to -1780.0f, 0.0f to -1.0f),
            Triple("Triprayar_Canoli_Driver", -2220.0f to -2580.0f, 0.0f to -1.0f),
            Triple("Kottapuram_Bridge_Driver", -1520.0f to -3980.0f, 0.0f to -1.0f)
        )

        var worstDc = 0
        var worstTris = 0L
        var worstProbe = ""

        println("=== ZONE 4 & ZONE 5 ULTRA PROFILING (AFTER) ===")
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
        println(String.format(Locale.US, "ZONE 4+5 WORST: DC=%d (%s) | TRI=%.1fK", worstDc, worstProbe, worstTris / 1000.0))
    }
}
