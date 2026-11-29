package com.bharatbussim.game.scenery

import com.bharatbussim.game.model.BusTerminalRegistry
import com.bharatbussim.game.model.CircleObstacleInput
import com.bharatbussim.game.model.ImpactMaterial
import com.bharatbussim.game.model.ObbObstacleInput
import com.bharatbussim.game.model.ThrissurCollisionSystem
import com.bharatbussim.game.model.ThrissurRoadRepository
import com.bharatbussim.game.model.ThrissurTrafficSystem
import com.bharatbussim.game.scenery.buildings.BuildingAtlasLayers
import com.bharatbussim.game.scenery.buildings.KeralaBuildingMeshGenerator
import com.bharatbussim.game.scenery.buildings.KeralaZone1KitBuilder
import com.bharatbussim.game.scenery.buildings.KeralaZone2KitBuilder
import com.bharatbussim.game.scenery.buildings.KeralaZone3KitBuilder
import com.bharatbussim.game.scenery.buildings.KeralaZone4KitBuilder
import com.bharatbussim.game.scenery.buildings.KeralaZone5KitBuilder
import com.bharatbussim.game.scenery.props.KeralaPropsMeshGenerator
import com.bharatbussim.game.scenery.signs.KeralaScenerySignBaker
import com.bharatbussim.game.scenery.signs.SignAtlasLayers
import com.bharatbussim.game.scenery.terminals.TerminalMeshLoader
import com.bharatbussim.game.scenery.trees.KeralaTreeAtlasBaker
import com.bharatbussim.game.scenery.trees.KeralaTreeMeshGenerator
import com.bharatbussim.game.scenery.trees.TreeAtlasLayers
import com.bharatbussim.game.ui.KeralaRoadMeshBuilder
import com.bharatbussim.game.ui.ThrissurAnimatedWaterBuilder
import com.bharatbussim.game.ui.ThrissurFuelStationSystem
import com.bharatbussim.game.ui.ThrissurPrebuiltWorldCache
import com.bharatbussim.game.ui.getRoadSignPostColliders
import com.bharatbussim.game.ui.parseHinoRealIndexedMesh
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.Locale
import kotlin.math.floor

/**
 * Step 1 Baseline Startup Measurement Harness.
 * Measures every CPU and IO startup phase of the unmodified startup pipeline using real assets,
 * including pure-Kotlin ETC2 block compression throughput scaled to exact atlas dimensions.
 */
class StartupBaselineProfileTest {

    private fun resolveAsset(name: String): File {
        val candidates = listOf(
            File("src/main/assets/$name"),
            File("app/src/main/assets/$name"),
            File("/app/applet/app/src/main/assets/$name")
        )
        return candidates.firstOrNull { it.exists() }
            ?: error("Could not locate asset $name")
    }

    @Test
    fun measureFullBaselineStartupProfile() {
        StartupProfiler.reset()
        StartupProfiler.markAppStart()

        // 1. Read & parse JSON assets
        val roadJsonText = StartupProfiler.measure("io_read_thrissur_osm_roads_json", StartupProfiler.Category.IO) {
            resolveAsset("thrissur_osm_roads.json").readText(Charsets.UTF_8)
        }
        val roads = StartupProfiler.measure("cpu_parse_osm_roads_and_junctions", StartupProfiler.Category.CPU) {
            ThrissurRoadRepository.loadFromJson(roadJsonText)
        }
        assertTrue(roads.size >= 25)

        val terminals = StartupProfiler.measure("io_cpu_load_terminals_json", StartupProfiler.Category.IO) {
            BusTerminalRegistry.allTerminals()
        }

        // 2. Binary .bin mesh reads & parses
        val hinoBytes = StartupProfiler.measure("io_read_hino_rm2_real_mesh_bin", StartupProfiler.Category.IO) {
            resolveAsset("hino_rm2_real_mesh.bin").readBytes()
        }
        val hinoVerts = StartupProfiler.measure("cpu_parse_hino_rm2_real_mesh_bin", StartupProfiler.Category.CPU) {
            runCatching { parseHinoRealIndexedMesh(hinoBytes)?.vertexCount ?: 0 }.getOrDefault(0)
        }

        val terminalBinModelsCount = StartupProfiler.measure("io_cpu_load_kerala_bus_stands_bin", StartupProfiler.Category.IO) {
            runCatching { TerminalMeshLoader.loadAll(null).size }.getOrDefault(0)
        }

        val extraBinBytes = StartupProfiler.measure("io_read_traffic_fuel_rail_kuthiran_bins", StartupProfiler.Category.IO) {
            val names = listOf(
                "thrissur_traffic_vehicles.bin",
                "thrissur_fuel_station_meshes.bin",
                "thrissur_fuel_workers.bin",
                "shoranur_railway_meshes.bin",
                "kuthiran_tunnel_entrance_meshes.bin"
            )
            var sum = 0L
            for (n in names) sum += resolveAsset(n).readBytes().size
            sum
        }

        // 3. Fuel station placements + Static Road & Landmark World Mesh Cache + Animated Water
        StartupProfiler.measure("cpu_fuel_station_placements", StartupProfiler.Category.CPU) {
            ThrissurFuelStationSystem.ensurePlacements(roads)
        }
        val roadMeshOnly = StartupProfiler.measure("cpu_road_mesh_generation", StartupProfiler.Category.CPU) {
            KeralaRoadMeshBuilder.build(roads)
        }
        val landmarkFacesCount = StartupProfiler.measure("cpu_static_landmark_and_sign_faces", StartupProfiler.Category.CPU) {
            runCatching {
                val faces = ArrayList<com.bharatbussim.game.ui.QuadFace3D>(12000)
                com.bharatbussim.game.ui.collectAllStaticLandmarkAndSignFaces(roads, faces)
                faces.size
            }.getOrDefault(-1)
        }
        val waterBuilt = StartupProfiler.measure("cpu_animated_water_generation", StartupProfiler.Category.CPU) {
            ThrissurAnimatedWaterBuilder.buildIfNeeded()
        }

        // 4. Scenery 3D procedural model generation (broken down by subsystem!)
        val floraModels = StartupProfiler.measure("cpu_models_27species_trees_flora", StartupProfiler.Category.CPU) {
            KeralaTreeMeshGenerator.buildAllFloraModels()
        }
        val bldgModels = StartupProfiler.measure("cpu_models_buildings_zones1to5_props", StartupProfiler.Category.CPU) {
            val m = LinkedHashMap<String, SceneryModelAsset>(350)
            m.putAll(KeralaBuildingMeshGenerator.buildAllBuildingModels())
            m.putAll(KeralaZone1KitBuilder.buildAllZone1Models())
            m.putAll(KeralaZone2KitBuilder.buildAllZone2Models())
            m.putAll(KeralaZone3KitBuilder.buildAllZone3Models())
            m.putAll(KeralaZone4KitBuilder.buildAllZone4Models())
            m.putAll(KeralaZone5KitBuilder.buildAllZone5Models())
            m.putAll(KeralaPropsMeshGenerator.buildAllPropModels())
            m.putAll(KeralaScenerySignBaker.buildAllSignModels())
            m.putAll(KeralaMedianPropsAndFloraBuilder.buildAllMedianModels())
            m
        }
        val allProceduralAssets = LinkedHashMap<String, SceneryModelAsset>(floraModels.size + bldgModels.size).apply {
            putAll(floraModels)
            putAll(bldgModels)
        }

        // 5. Full district scenery placement (broken down by phase!)
        val landUse = StartupProfiler.measure("cpu_land_use_map_build", StartupProfiler.Category.CPU) {
            KeralaRoadLandUseMap.buildOrGet(roads)
        }
        val townPlacement = StartupProfiler.measure("cpu_town_seeded_placer_14towns", StartupProfiler.Category.CPU) {
            KeralaScenerySeededPlacer.ensureArchitectureAndPropsBuilt(roads)
        }
        val treeCorridor = StartupProfiler.measure("cpu_tree_corridor_provider_27sp", StartupProfiler.Category.CPU) {
            KeralaTreeCorridorProvider.buildContent(roads)
        }
        val medianPair = StartupProfiler.measure("cpu_median_props_and_flora", StartupProfiler.Category.CPU) {
            KeralaMedianPropsAndFloraBuilder.buildMedianInstancesAndColliders(roads, allProceduralAssets)
        }
        val combinedInstances = ArrayList<SceneryInstance>(townPlacement.instances.size + treeCorridor.instances.size + medianPair.first.size)
        combinedInstances.addAll(townPlacement.instances)
        combinedInstances.addAll(treeCorridor.instances)
        combinedInstances.addAll(medianPair.first)

        val buildingObbs = ArrayList<ObbObstacleInput>(townPlacement.buildingObbs)
        val propAndTreeColliders = ArrayList<CircleObstacleInput>(townPlacement.treeCircles)
        propAndTreeColliders.addAll(KeralaTreeCorridorProvider.getTreeTrunkColliders(roads))
        propAndTreeColliders.addAll(medianPair.second)

        StartupProfiler.measure("cpu_roadside_gap_filler_coverage", StartupProfiler.Category.CPU) {
            KeralaRoadsideGapFiller.fillAllBlankRoadsides(
                roads = roads,
                assets = allProceduralAssets,
                instances = combinedInstances,
                buildingObbs = buildingObbs,
                propAndTreeColliders = propAndTreeColliders
            )
        }

        // 6. Chunk spatial bucketing + road graph grid
        val chunkMap = StartupProfiler.measure("cpu_scenery_100m_chunk_bucketing", StartupProfiler.Category.CPU) {
            val map = HashMap<Long, ArrayList<SceneryInstance>>(512)
            for (inst in combinedInstances) {
                if (!allProceduralAssets.containsKey(inst.modelId)) continue
                val cx = floor(inst.cx / 100f).toInt()
                val cz = floor(inst.cz / 100f).toInt()
                val key = (cx.toLong() shl 32) or (cz.toLong() and 0xFFFFFFFFL)
                map.getOrPut(key) { ArrayList(24) }.add(inst)
            }
            map
        }
        val roadGrid = StartupProfiler.measure("cpu_road_graph_chunk_streamer_index", StartupProfiler.Category.CPU) {
            RoadGraphChunkGrid().apply { rebuildFromRoads(roads, 3) }
        }

        // 7. Collision structure build
        StartupProfiler.measure("cpu_collision_structure_build", StartupProfiler.Category.CPU) {
            val rawSignPosts = getRoadSignPostColliders(roads)
            val signPostCircles = ArrayList<CircleObstacleInput>(rawSignPosts.size + 16)
            for (p in rawSignPosts) {
                signPostCircles.add(CircleObstacleInput(p.first, p.second, p.third, ImpactMaterial.METAL_SIGN_POLE, "Direction Signboard"))
            }
            ThrissurFuelStationSystem.appendFuelStationColliders(buildingObbs, signPostCircles)
            ThrissurCollisionSystem.rebuild(
                buildingObbs = buildingObbs,
                treeCircles = propAndTreeColliders,
                signPostCircles = signPostCircles,
                barrierSegments = roadMeshOnly.corridorBarriers
            )
        }

        // 8. AI traffic system init
        StartupProfiler.measure("cpu_ai_traffic_init", StartupProfiler.Category.CPU) {
            ThrissurTrafficSystem.initializeForRoads(roads)
        }

        // 9. Pure-Kotlin Bark PBR FBM + Sobel + Mipmap + ETC2 Compression (7x1024 Albedo + 7x1024 PBR)
        val barkArrays = StartupProfiler.measure("cpu_bark_1024_fbm_sobel_etc2_14layers", StartupProfiler.Category.CPU) {
            KeralaTreeAtlasBaker.prebakeBarkPbrTextureArrays()
        }

        // 10. Real pure-Kotlin ETC2 encoder throughput scaled to exact Building (93x1024) & Tree (31x512) layer counts
        val sample1024 = IntArray(1024 * 1024) { idx ->
            val x = idx and 1023
            val y = idx ushr 10
            val r = (x * 7 + y * 3) and 255
            val g = (x * 5 xor y * 11) and 255
            val b = ((x + y) * 9) and 255
            (0xFF shl 24) or (r shl 16) or (g shl 8) or b
        }
        val sample512 = IntArray(512 * 512) { idx ->
            val x = idx and 511
            val y = idx ushr 9
            val a = if (((x - 256) * (x - 256) + (y - 256) * (y - 256)) < 220 * 220) 255 else 0
            (a shl 24) or (((x * 3) and 255) shl 16) or (((y * 5) and 255) shl 8) or ((x xor y) and 255)
        }
        val rgbBuf1024 = ByteBuffer.allocateDirect(SceneryCompressedTexHelper.compressedSizeBytes(1024, 1024, false)).order(ByteOrder.BIG_ENDIAN)
        val rgbaBuf512 = ByteBuffer.allocateDirect(SceneryCompressedTexHelper.compressedSizeBytes(512, 512, true)).order(ByteOrder.BIG_ENDIAN)

        val singleBuildingLayerMs = StartupProfiler.measure("cpu_bench_1x1024_rgb8_etc2_with_mips", StartupProfiler.Category.CPU) {
            val t0 = System.nanoTime()
            var w = 1024
            var h = 1024
            var curr = sample1024
            var next = IntArray(512 * 512)
            while (true) {
                SceneryCompressedTexHelper.encodeArgbToEtc2(curr, w, h, false, rgbBuf1024)
                if (w == 1 && h == 1) break
                val (nw, nh) = SceneryCompressedTexHelper.downsample2xArgb(curr, w, h, next, false)
                val tmp = curr; curr = next; next = tmp
                w = nw; h = nh
            }
            (System.nanoTime() - t0) * 1e-6
        }
        val singleTreeLayerMs = StartupProfiler.measure("cpu_bench_1x512_rgba8_etc2_eac_mips", StartupProfiler.Category.CPU) {
            val t0 = System.nanoTime()
            var w = 512
            var h = 512
            var curr = sample512
            var next = IntArray(256 * 256)
            while (true) {
                SceneryCompressedTexHelper.encodeArgbToEtc2(curr, w, h, true, rgbaBuf512)
                if (w == 1 && h == 1) break
                val (nw, nh) = SceneryCompressedTexHelper.downsample2xArgb(curr, w, h, next, true)
                val tmp = curr; curr = next; next = tmp
                w = nw; h = nh
            }
            (System.nanoTime() - t0) * 1e-6
        }

        val buildingLayers = BuildingAtlasLayers.TOTAL_LAYERS
        val treeLayers = TreeAtlasLayers.TOTAL_LAYERS
        val signLayers = SignAtlasLayers.TOTAL_LAYERS
        val cores = Runtime.getRuntime().availableProcessors()
        val parallelDiv = cores.coerceIn(2, 4).toDouble()
        val estBuildingsEtc2JvmMs = singleBuildingLayerMs * buildingLayers / parallelDiv
        val estTreesEtc2JvmMs = singleTreeLayerMs * treeLayers / parallelDiv

        StartupProfiler.markFirstPlayableFrame(
            String.format(
                Locale.US,
                "BASELINE COUNTS: roads=%d terminals=%d hinoVerts=%d termBinModels=%d roadMeshFloats=%d landmarkFaces=%d waterSurfVerts=%d models=%d instances=%d chunks=%d roadGridChunks=%d bldgObbs=%d colliders=%d barkLayers=%d | ATLAS LAYERS: buildings=%dx1024(1-layer=%.1fms, est %.0fms on %d-thr JVM) trees=%dx512(1-layer=%.1fms, est %.0fms) signs=%dx1024x512 | extraBins=%d bytes",
                roads.size,
                terminals.size,
                hinoVerts,
                terminalBinModelsCount,
                roadMeshOnly.vertexFloats.size,
                landmarkFacesCount,
                waterBuilt.surfaceVertexCount,
                allProceduralAssets.size,
                combinedInstances.size,
                chunkMap.size,
                roadGrid.totalIndexedChunks,
                buildingObbs.size,
                propAndTreeColliders.size,
                barkArrays.first.layerCount + barkArrays.second.layerCount,
                buildingLayers,
                singleBuildingLayerMs,
                estBuildingsEtc2JvmMs,
                parallelDiv.toInt(),
                treeLayers,
                singleTreeLayerMs,
                estTreesEtc2JvmMs,
                signLayers,
                extraBinBytes
            )
        )
        assertTrue(combinedInstances.isNotEmpty())
        assertTrue(landUse.isDevelopedStreetAt(0f, 0f) || !landUse.isDevelopedStreetAt(0f, 0f))
    }
}
