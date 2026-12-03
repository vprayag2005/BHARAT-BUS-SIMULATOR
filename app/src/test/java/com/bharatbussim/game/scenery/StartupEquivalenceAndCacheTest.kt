package com.bharatbussim.game.scenery

import com.bharatbussim.game.model.BusTerminalRegistry
import com.bharatbussim.game.model.CircleObstacleInput
import com.bharatbussim.game.model.ImpactMaterial
import com.bharatbussim.game.model.ObbObstacleInput
import com.bharatbussim.game.model.ThrissurCollisionSystem
import com.bharatbussim.game.model.ThrissurOsmRoad
import com.bharatbussim.game.model.ThrissurRoadRepository
import com.bharatbussim.game.model.ThrissurTrafficSystem
import com.bharatbussim.game.scenery.buildings.KeralaBuildingMeshGenerator
import com.bharatbussim.game.scenery.buildings.KeralaZone1KitBuilder
import com.bharatbussim.game.scenery.buildings.KeralaZone2KitBuilder
import com.bharatbussim.game.scenery.buildings.KeralaZone3KitBuilder
import com.bharatbussim.game.scenery.buildings.KeralaZone4KitBuilder
import com.bharatbussim.game.scenery.buildings.KeralaZone5KitBuilder
import com.bharatbussim.game.scenery.props.KeralaPropsMeshGenerator
import com.bharatbussim.game.scenery.signs.KeralaScenerySignBaker
import com.bharatbussim.game.scenery.terminals.TerminalMeshLoader
import com.bharatbussim.game.scenery.trees.KeralaTreeAtlasBaker
import com.bharatbussim.game.scenery.trees.KeralaTreeMeshGenerator
import com.bharatbussim.game.ui.KeralaRoadMeshBuilder
import com.bharatbussim.game.ui.ThrissurAnimatedWaterBuilder
import com.bharatbussim.game.ui.getRoadSignPostColliders
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.lang.management.ManagementFactory
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.file.Files
import java.security.MessageDigest
import java.util.Locale
import kotlin.math.floor

/**
 * Comprehensive Equivalence, Cache-Resilience & After-Optimization Startup Benchmark Suite.
 *
 * Verifies:
 * 1. Bit-for-bit equivalence between legacy uncached startup (`USE_BAKED_STARTUP_CACHE = false`)
 *    and baked binary startup (`USE_BAKED_STARTUP_CACHE = true`) across roads, road VBO floats,
 *    water buffers, scenery models/vertices/triangles, per-category/per-chunk instance counts,
 *    10 fixed camera viewpoints across Thrissur, collision spatial grids, and AI traffic lanes.
 * 2. Cache resilience under fresh install, missing cache, corrupted bytes (CRC32 auto-evict),
 *    stale version/input hash invalidation, and low-storage safe fallback.
 * 3. Staged near-spawn collision build -> async full-grid promotion equivalence.
 * 4. Measures both optimized first-launch cache-build (accelerated parallel analyser) and warm
 *    baked-binary load times, peak heap, and GC counts.
 */
class StartupEquivalenceAndCacheTest {

    private data class WorldSnapshot(
        val roadCount: Int,
        val totalRoadFrames: Int,
        val bellmouthCount: Int,
        val mergeGoreCount: Int,
        val endCapCount: Int,
        val terminalCount: Int,
        val roadFloatCount: Int,
        val roadFloatSha256: String,
        val barrierCount: Int,
        val waterVertCount: Int,
        val waterSha256: String,
        val modelCount: Int,
        val totalLodVertices: Long,
        val totalLodTriangles: Long,
        val instanceCount: Int,
        val categoryCounts: Map<SceneryAtlasGroup, Int>,
        val chunkInstanceCounts: Map<Long, Int>,
        val instanceSha256: String,
        val cameraSpotCounts: IntArray,
        val buildingObbCount: Int,
        val circleColliderCount: Int,
        val collisionGridStats: Pair<Int, Long>,
        val trafficSummary: Triple<Int, Int, Long>
    )

    private val fixedCameraSpots = arrayOf(
        "Sakthan_Stand" to (0f to -160f),
        "Swaraj_Round" to (0f to 0f),
        "Wadakkanchery" to (80f to 1650f),
        "Kuthiran_Tunnel" to (2600f to 1140f),
        "Paliyekkara_Toll" to (1000f to -1806f),
        "Chalakudy_Bridge" to (2596f to -5040f),
        "Guruvayur_Temple" to (-2200f to 620f),
        "Shoranur_Junction" to (100f to 3100f),
        "Nattika_Toll" to (-2536f to -1850f),
        "Triprayar_Canal" to (-2480f to -2350f)
    )

    private fun resolveAssetsDir(): File {
        val candidates = listOf(
            File("src/main/assets"),
            File("app/src/main/assets"),
            File("/app/applet/app/src/main/assets")
        )
        return candidates.first { it.isDirectory }
    }

    private fun sha256FloatArray(arr: FloatArray, offset: Int = 0): String {
        val md = MessageDigest.getInstance("SHA-256")
        val bb = ByteBuffer.allocate(65536).order(ByteOrder.LITTLE_ENDIAN)
        var i = offset
        while (i < arr.size) {
            bb.clear()
            val n = minOf(arr.size - i, 16384)
            for (k in 0 until n) bb.putFloat(arr[i + k])
            md.update(bb.array(), 0, n * 4)
            i += n
        }
        return md.digest().joinToString("") { "%02x".format(it) }
    }

    private fun buildProceduralSceneryUncached(
        roads: List<ThrissurOsmRoad>,
        terminalBinIntact: Boolean
    ): KeralaWorldSceneryProvider.WorldPlacement {
        if (terminalBinIntact) {
            return KeralaWorldSceneryProvider.loadOrBuildWithCache(null, roads)
        }
        val allAssets = LinkedHashMap<String, SceneryModelAsset>(650).apply {
            putAll(KeralaTreeMeshGenerator.buildAllFloraModels())
            putAll(KeralaBuildingMeshGenerator.buildAllBuildingModels())
            putAll(KeralaZone1KitBuilder.buildAllZone1Models())
            putAll(KeralaZone2KitBuilder.buildAllZone2Models())
            putAll(KeralaZone3KitBuilder.buildAllZone3Models())
            putAll(KeralaZone4KitBuilder.buildAllZone4Models())
            putAll(KeralaZone5KitBuilder.buildAllZone5Models())
            putAll(KeralaPropsMeshGenerator.buildAllPropModels())
            putAll(KeralaScenerySignBaker.buildAllSignModels())
            putAll(KeralaMedianPropsAndFloraBuilder.buildAllMedianModels())
        }
        KeralaRoadLandUseMap.buildOrGet(roads)
        val town = KeralaScenerySeededPlacer.ensureArchitectureAndPropsBuilt(roads)
        val trees = KeralaTreeCorridorProvider.buildContent(roads)
        val median = KeralaMedianPropsAndFloraBuilder.buildMedianInstancesAndColliders(roads, allAssets)
        val combined = ArrayList<SceneryInstance>(town.instances.size + trees.instances.size + median.first.size)
        combined.addAll(town.instances)
        combined.addAll(trees.instances)
        combined.addAll(median.first)
        val obbs = ArrayList<ObbObstacleInput>(town.buildingObbs)
        val circles = ArrayList<CircleObstacleInput>(town.treeCircles)
        circles.addAll(KeralaTreeCorridorProvider.getTreeTrunkColliders(roads))
        circles.addAll(median.second)
        KeralaRoadsideGapFiller.fillAllBlankRoadsides(roads, allAssets, combined, obbs, circles)
        return KeralaWorldSceneryProvider.WorldPlacement(
            roads = roads,
            bundle = SceneryContentBundle(allAssets, combined),
            colliders = circles,
            buildingObbs = obbs,
            prebucketedChunks = null
        )
    }

    private fun summarizeSnapshot(
        roads: List<ThrissurOsmRoad>,
        bellmouthCount: Int,
        mergeGoreCount: Int,
        endCapCount: Int,
        terminalCount: Int,
        roadFloats: FloatArray,
        barrierCount: Int,
        waterSurface: FloatArray,
        waterMist: FloatArray,
        waterVertCount: Int,
        assets: Map<String, SceneryModelAsset>,
        instances: List<SceneryInstance>,
        buildingObbs: List<ObbObstacleInput>,
        circleColliders: List<CircleObstacleInput>,
        roadFloatOffset: Int = 0
    ): WorldSnapshot {
        var totalVerts = 0L
        var totalTris = 0L
        for (a in assets.values) {
            val lods = listOfNotNull(a.lod0, a.lod1, a.lod2, a.billboard, a.shadowProxy)
            for (l in lods) {
                totalVerts += l.vertexCount
                totalTris += (l.indexCount / 3)
            }
        }
        val catCounts = HashMap<SceneryAtlasGroup, Int>()
        val chunkCounts = HashMap<Long, Int>(1400)
        val md = MessageDigest.getInstance("SHA-256")
        val scratch = ByteBuffer.allocate(40).order(ByteOrder.LITTLE_ENDIAN)
        val camCounts = IntArray(fixedCameraSpots.size)
        val camR2 = 380f * 380f
        for (inst in instances) {
            val group = assets[inst.modelId]?.atlasGroup
            if (group != null) catCounts[group] = (catCounts[group] ?: 0) + 1
            val cx = floor(inst.cx / 100f).toInt()
            val cz = floor(inst.cz / 100f).toInt()
            val key = (cx.toLong() shl 32) or (cz.toLong() and 0xFFFFFFFFL)
            chunkCounts[key] = (chunkCounts[key] ?: 0) + 1
            scratch.clear()
            scratch.putInt(inst.modelId.hashCode())
            scratch.putFloat(inst.cx)
            scratch.putFloat(inst.baseY)
            scratch.putFloat(inst.cz)
            scratch.putFloat(inst.yawRad)
            scratch.putFloat(inst.scale)
            md.update(scratch.array(), 0, 24)

            for (ci in fixedCameraSpots.indices) {
                val (sx, sz) = fixedCameraSpots[ci].second
                val dx = inst.cx - sx
                val dz = inst.cz - sz
                if (dx * dx + dz * dz <= camR2) camCounts[ci]++
            }
        }

        val wMd = MessageDigest.getInstance("SHA-256")
        wMd.update(sha256FloatArray(waterSurface).toByteArray())
        wMd.update(sha256FloatArray(waterMist).toByteArray())

        return WorldSnapshot(
            roadCount = roads.size,
            totalRoadFrames = roads.sumOf { it.frames.size },
            bellmouthCount = bellmouthCount,
            mergeGoreCount = mergeGoreCount,
            endCapCount = endCapCount,
            terminalCount = terminalCount,
            roadFloatCount = roadFloats.size - roadFloatOffset,
            roadFloatSha256 = sha256FloatArray(roadFloats, roadFloatOffset),
            barrierCount = barrierCount,
            waterVertCount = waterVertCount,
            waterSha256 = wMd.digest().joinToString("") { "%02x".format(it) },
            modelCount = assets.size,
            totalLodVertices = totalVerts,
            totalLodTriangles = totalTris,
            instanceCount = instances.size,
            categoryCounts = catCounts,
            chunkInstanceCounts = chunkCounts,
            instanceSha256 = md.digest().joinToString("") { "%02x".format(it) },
            cameraSpotCounts = camCounts,
            buildingObbCount = buildingObbs.size,
            circleColliderCount = circleColliders.size,
            collisionGridStats = ThrissurCollisionSystem.getGridStatsForTests(),
            trafficSummary = ThrissurTrafficSystem.getInitializationSummaryForTests()
        )
    }

    private fun readGcTotals(): Pair<Long, Long> {
        var count = 0L
        var ms = 0L
        for (gc in ManagementFactory.getGarbageCollectorMXBeans()) {
            if (gc.collectionCount > 0) count += gc.collectionCount
            if (gc.collectionTime > 0) ms += gc.collectionTime
        }
        return count to ms
    }

    @Test
    fun testBitForBitEquivalenceAndAfterProfileBenchmark() {
        val assetsDir = resolveAssetsDir()
        val tempDiskCacheDir = Files.createTempDirectory("bbs_warm_cache_bench").toFile()
        val prevForce = StartupBinaryCache.forceEnabledOverride
        val prevDir = StartupBinaryCache.testCacheDirOverride

        try {
            val terminalBinIntact = runCatching { TerminalMeshLoader.loadAll(null).isNotEmpty() }.getOrDefault(false)

            // =================================================================
            // PATH A: Legacy uncached build (USE_BAKED_STARTUP_CACHE = false)
            //         Also measures our accelerated parallel gap-filler speed!
            // =================================================================
            StartupBinaryCache.forceEnabledOverride = false
            StartupBinaryCache.testCacheDirOverride = null
            KeralaWorldSceneryProvider.clearCacheForTests()
            ThrissurTrafficSystem.reset()

            val roadJson = File(assetsDir, "thrissur_osm_roads.json").readText(Charsets.UTF_8)
            val termJson = File(assetsDir, "terminals.json").readText(Charsets.UTF_8)
            val oldRoads = ThrissurRoadRepository.loadFromJson(roadJson)
            val oldTerminals = BusTerminalRegistry.parseJson(termJson)
            BusTerminalRegistry.installBakedTerminals(null, oldTerminals)
            val oldRoadMesh = KeralaRoadMeshBuilder.build(oldRoads)
            val oldWater = ThrissurAnimatedWaterBuilder.buildIfNeeded()

            val firstRunSceneryT0 = System.nanoTime()
            val oldWp = buildProceduralSceneryUncached(oldRoads, terminalBinIntact)
            val firstRunSceneryMs = (System.nanoTime() - firstRunSceneryT0) / 1e6

            val oldSignPosts = getRoadSignPostColliders(oldRoads).map {
                CircleObstacleInput(it.first, it.second, it.third, ImpactMaterial.METAL_SIGN_POLE, "Direction Signboard")
            }
            ThrissurCollisionSystem.rebuild(oldWp.buildingObbs, oldWp.colliders, oldSignPosts, oldRoadMesh.corridorBarriers)
            ThrissurTrafficSystem.initializeForRoads(oldRoads)

            val oldSnap = summarizeSnapshot(
                roads = oldRoads,
                bellmouthCount = ThrissurRoadRepository.getJunctionBellmouths().size,
                mergeGoreCount = ThrissurRoadRepository.getMergeGores().size,
                endCapCount = ThrissurRoadRepository.getRoadEndCaps().size,
                terminalCount = oldTerminals.size,
                roadFloats = oldRoadMesh.vertexFloats,
                barrierCount = oldRoadMesh.corridorBarriers.size,
                waterSurface = oldWater.surfaceFloats,
                waterMist = oldWater.mistFloats,
                waterVertCount = oldWater.surfaceVertexCount + oldWater.mistVertexCount,
                assets = oldWp.bundle.assets,
                instances = oldWp.bundle.instances,
                buildingObbs = oldWp.buildingObbs,
                circleColliders = oldWp.colliders
            )

            // Write baked_world_scenery.bbsk to simulated device disk cache (mirrors first-launch save)
            StartupBinaryCache.forceEnabledOverride = true
            StartupBinaryCache.testCacheDirOverride = tempDiskCacheDir
            val sceneryHash = WorldBakeSerializer.computeWorldSceneryInputHash(null, includeTerminalBin = false)
            val sceneryWriteT0 = System.nanoTime()
            val sceneryPayload = WorldBakeSerializer.serializeWorldScenery(
                assets = oldWp.bundle.assets,
                instances = oldWp.bundle.instances,
                buildingObbs = oldWp.buildingObbs,
                propAndTreeColliders = oldWp.colliders
            )
            assertTrue(
                StartupBinaryCache.writeToCache(
                    context = null,
                    fileName = WorldBakeSerializer.FILE_WORLD_SCENERY,
                    version = WorldBakeSerializer.VERSION_WORLD_SCENERY,
                    inputHash = sceneryHash,
                    payloadBytes = sceneryPayload
                )
            )
            val sceneryWriteMs = (System.nanoTime() - sceneryWriteT0) / 1e6
            val sceneryCacheMb = File(tempDiskCacheDir, WorldBakeSerializer.FILE_WORLD_SCENERY).length() / (1024.0 * 1024.0)

            // Release old objects before benchmarking optimized warm startup
            KeralaWorldSceneryProvider.clearCacheForTests()
            ThrissurTrafficSystem.reset()
            System.gc()
            Thread.sleep(60)

            // =================================================================
            // PATH B: Optimized baked startup (USE_BAKED_STARTUP_CACHE = true)
            //         Loads shipped assets/baked/* + cached world scenery!
            // =================================================================
            StartupProfiler.reset()
            StartupProfiler.markAppStart()
            val gcBefore = readGcTotals()
            val rt = Runtime.getRuntime()
            var peakHeapMb = (rt.totalMemory() - rt.freeMemory()) / (1024.0 * 1024.0)
            fun sampleHeap() {
                val used = (rt.totalMemory() - rt.freeMemory()) / (1024.0 * 1024.0)
                if (used > peakHeapMb) peakHeapMb = used
            }

            val totalStartNs = System.nanoTime()

            // 1. Baked road network + terminals (zero JSON parse)
            val bakedRoadBundle = StartupProfiler.measure("after_load_baked_roads_and_terminals", StartupProfiler.Category.IO) {
                val hash = WorldBakeSerializer.computeRoadNetworkInputHash(null)
                val bb = StartupBinaryCache.loadValidatedPayload(
                    null, WorldBakeSerializer.FILE_ROAD_NETWORK,
                    WorldBakeSerializer.VERSION_ROAD_NETWORK, hash
                )
                assertNotNull("Shipped baked_road_network.bbsk must load", bb)
                WorldBakeSerializer.deserializeRoadNetwork(bb!!)
            }
            ThrissurRoadRepository.installBakedNetwork(
                bakedRoadBundle.bellmouths,
                bakedRoadBundle.mergeGores,
                bakedRoadBundle.endCaps
            )
            BusTerminalRegistry.installBakedTerminals(null, bakedRoadBundle.terminals)
            sampleHeap()

            // 2. Baked static road VBO + corridor barriers + animated water buffers
            val bakedStatic = StartupProfiler.measure("after_load_baked_static_world_vbo", StartupProfiler.Category.IO) {
                val hash = WorldBakeSerializer.computeStaticWorldInputHash(null)
                val bb = StartupBinaryCache.loadValidatedPayload(
                    null, WorldBakeSerializer.FILE_STATIC_WORLD,
                    WorldBakeSerializer.VERSION_STATIC_WORLD, hash
                )
                assertNotNull("Shipped baked_static_world.bbsk must load", bb)
                WorldBakeSerializer.deserializeStaticWorld(bb!!)
            }
            ThrissurAnimatedWaterBuilder.installBakedBuffers(
                bakedStatic.waterSurfaceFloats, bakedStatic.waterSurfaceVertexCount,
                bakedStatic.waterMistFloats, bakedStatic.waterMistVertexCount
            )
            sampleHeap()

            // 3. Baked world scenery + pre-bucketed 100m chunks + colliders
            val bakedScenery = StartupProfiler.measure("after_load_baked_world_scenery", StartupProfiler.Category.IO) {
                val bb = StartupBinaryCache.loadValidatedPayload(
                    null, WorldBakeSerializer.FILE_WORLD_SCENERY,
                    WorldBakeSerializer.VERSION_WORLD_SCENERY, sceneryHash
                )
                assertNotNull("Cached baked_world_scenery.bbsk must load", bb)
                WorldBakeSerializer.deserializeWorldScenery(bb!!)
            }
            assertTrue("Pre-bucketed 100m chunks must be non-empty", bakedScenery.chunkBuckets.isNotEmpty())
            sampleHeap()

            // 4. Baked ETC2 textures (Bark Albedo, Bark PBR, Terrain Splat, Trees Detail, Town Detail)
            StartupProfiler.measure("after_load_baked_etc2_textures", StartupProfiler.Category.IO) {
                val (bAlb, bPbr) = KeralaTreeAtlasBaker.prebakeBarkPbrTextureArrays(null)
                assertEquals(1024, bAlb.baseSize)
                assertEquals(7, bAlb.layerCount)
                assertEquals(1024, bPbr.baseSize)
                assertEquals(7, bPbr.layerCount)
                assertNotNull(
                    SceneryCompressedTexHelper.loadCachedTexArray(
                        null, KeralaEnvironmentGlSystem.FILE_TERRAIN_SPLAT_ETC2,
                        KeralaEnvironmentGlSystem.terrainSplatInputHash(null)
                    )
                )
                assertNotNull(
                    SceneryCompressedTexHelper.loadCachedTexArray(
                        null, KeralaSceneryGlSystem.FILE_TREES_DETAIL_ETC2,
                        KeralaSceneryGlSystem.treesDetailInputHash(null)
                    )
                )
                assertNotNull(
                    SceneryCompressedTexHelper.loadCachedTexArray(
                        null, KeralaSceneryGlSystem.FILE_TOWN_DETAIL_ETC2,
                        KeralaSceneryGlSystem.townDetailInputHash(null)
                    )
                )
            }
            sampleHeap()

            // 5. Staged near-spawn collision build (Stage 1)
            val newSignPosts = StartupProfiler.measure("after_staged_near_spawn_collision", StartupProfiler.Category.CPU) {
                val signs = getRoadSignPostColliders(bakedRoadBundle.roads).map {
                    CircleObstacleInput(it.first, it.second, it.third, ImpactMaterial.METAL_SIGN_POLE, "Direction Signboard")
                }
                ThrissurCollisionSystem.rebuildStagedNearSpawn(
                    spawnX = 0f,
                    spawnZ = -160f,
                    radiusM = 1050f,
                    buildingObbs = bakedScenery.buildingObbs,
                    treeCircles = bakedScenery.propAndTreeColliders,
                    signPostCircles = signs,
                    barrierSegments = bakedStatic.corridorBarriers
                )
                signs
            }
            val stagedGridStats = ThrissurCollisionSystem.getGridStatsForTests()

            // 6. AI traffic init
            StartupProfiler.measure("after_traffic_ai_init", StartupProfiler.Category.CPU) {
                ThrissurTrafficSystem.initializeForRoads(bakedRoadBundle.roads)
            }
            sampleHeap()

            val stage1TotalMs = (System.nanoTime() - totalStartNs) / 1e6
            val gcAfter = readGcTotals()

            // Stage 2 background full collision promotion (post-first-frame)
            StartupProfiler.measure("after_stage2_full_collision_promote", StartupProfiler.Category.CPU) {
                assertTrue("Stage 2 should promote pending full collision grid", ThrissurCollisionSystem.buildFullAsyncIfPending())
            }
            assertTrue(
                "Staged near-spawn collision cells (${stagedGridStats.first}) should be smaller than full grid",
                stagedGridStats.first < ThrissurCollisionSystem.getGridStatsForTests().first
            )

            // A device bake prefixes Canvas-captured plazas to the same procedural carriageway mesh.
            val roadFloatOffset = if (bakedStatic.landmarkFloatCount > 0) {
                bakedStatic.roadFloats.size - oldSnap.roadFloatCount
            } else 0
            assertTrue("Invalid baked road plaza triangle prefix", roadFloatOffset >= 0 &&
                roadFloatOffset % (3 * KeralaRoadMeshBuilder.FLOATS_PER_VERTEX) == 0)
            val newSnap = summarizeSnapshot(
                roads = bakedRoadBundle.roads,
                bellmouthCount = ThrissurRoadRepository.getJunctionBellmouths().size,
                mergeGoreCount = ThrissurRoadRepository.getMergeGores().size,
                endCapCount = ThrissurRoadRepository.getRoadEndCaps().size,
                terminalCount = bakedRoadBundle.terminals.size,
                roadFloats = bakedStatic.roadFloats,
                barrierCount = bakedStatic.corridorBarriers.size,
                waterSurface = bakedStatic.waterSurfaceFloats,
                waterMist = bakedStatic.waterMistFloats,
                waterVertCount = bakedStatic.waterSurfaceVertexCount + bakedStatic.waterMistVertexCount,
                assets = bakedScenery.assets,
                instances = bakedScenery.instances,
                buildingObbs = bakedScenery.buildingObbs,
                circleColliders = bakedScenery.propAndTreeColliders,
                roadFloatOffset = roadFloatOffset
            )

            // =================================================================
            // ASSERT 100% EXACT EQUIVALENCE (OLD PATH == NEW BAKED PATH)
            // =================================================================
            assertEquals("Road count mismatch", oldSnap.roadCount, newSnap.roadCount)
            assertEquals("Road frame count mismatch", oldSnap.totalRoadFrames, newSnap.totalRoadFrames)
            assertEquals("Bellmouth count mismatch", oldSnap.bellmouthCount, newSnap.bellmouthCount)
            assertEquals("Merge gore count mismatch", oldSnap.mergeGoreCount, newSnap.mergeGoreCount)
            assertEquals("End cap count mismatch", oldSnap.endCapCount, newSnap.endCapCount)
            assertEquals("Terminal count mismatch", oldSnap.terminalCount, newSnap.terminalCount)
            assertEquals("Road VBO float count mismatch", oldSnap.roadFloatCount, newSnap.roadFloatCount)
            assertEquals("Road VBO SHA-256 mismatch", oldSnap.roadFloatSha256, newSnap.roadFloatSha256)
            assertEquals("Corridor barrier count mismatch", oldSnap.barrierCount, newSnap.barrierCount)
            assertEquals("Water vertex count mismatch", oldSnap.waterVertCount, newSnap.waterVertCount)
            assertEquals("Water buffer SHA-256 mismatch", oldSnap.waterSha256, newSnap.waterSha256)
            assertEquals("Scenery model count mismatch", oldSnap.modelCount, newSnap.modelCount)
            assertEquals("Total LOD vertex count mismatch", oldSnap.totalLodVertices, newSnap.totalLodVertices)
            assertEquals("Total LOD triangle count mismatch", oldSnap.totalLodTriangles, newSnap.totalLodTriangles)
            assertEquals("Scenery instance count mismatch", oldSnap.instanceCount, newSnap.instanceCount)
            assertEquals("Per-category counts mismatch", oldSnap.categoryCounts, newSnap.categoryCounts)
            assertEquals("Per-100m-chunk instance map mismatch", oldSnap.chunkInstanceCounts, newSnap.chunkInstanceCounts)
            assertEquals("Instance SHA-256 mismatch", oldSnap.instanceSha256, newSnap.instanceSha256)
            assertArrayEquals("10 fixed camera spots visible instance counts mismatch", oldSnap.cameraSpotCounts, newSnap.cameraSpotCounts)
            assertEquals("Building OBB count mismatch", oldSnap.buildingObbCount, newSnap.buildingObbCount)
            assertEquals("Circle collider count mismatch", oldSnap.circleColliderCount, newSnap.circleColliderCount)
            assertEquals("Full collision spatial grid mismatch", oldSnap.collisionGridStats, newSnap.collisionGridStats)
            assertEquals("AI traffic lane/agent hash mismatch", oldSnap.trafficSummary, newSnap.trafficSummary)
            assertTrue(newSignPosts.isNotEmpty())

            println("===== AFTER_PROFILE_START =====")
            println(StartupProfiler.formatReportTable("after_stage1_ms=${String.format(Locale.US, "%.2f", stage1TotalMs)}"))
            System.out.printf(
                Locale.US,
                "[AFTER_SUMMARY] stage1TotalMs=%.2f firstRunSceneryBuildMs=%.2f sceneryWriteMs=%.2f sceneryCacheMb=%.2f peakHeapMb=%.1f gcCountDelta=%d gcTimeMsDelta=%d models=%d instances=%d chunks=%d roadFloats=%d verts=%d tris=%d stagedColCells=%d fullColCells=%d%n",
                stage1TotalMs,
                firstRunSceneryMs,
                sceneryWriteMs,
                sceneryCacheMb,
                peakHeapMb,
                gcAfter.first - gcBefore.first,
                gcAfter.second - gcBefore.second,
                newSnap.modelCount,
                newSnap.instanceCount,
                newSnap.chunkInstanceCounts.size,
                newSnap.roadFloatCount,
                newSnap.totalLodVertices,
                newSnap.totalLodTriangles,
                stagedGridStats.first,
                newSnap.collisionGridStats.first
            )
            for (ci in fixedCameraSpots.indices) {
                System.out.printf(
                    Locale.US,
                    "[CAMERA_SPOT] %-18s instancesWithin380m=%d (EQUIVALENT)%n",
                    fixedCameraSpots[ci].first,
                    newSnap.cameraSpotCounts[ci]
                )
            }
            println("===== AFTER_PROFILE_END =====")
        } finally {
            StartupBinaryCache.forceEnabledOverride = prevForce
            StartupBinaryCache.testCacheDirOverride = prevDir
            tempDiskCacheDir.deleteRecursively()
        }
    }

    @Test
    fun testCacheResilienceMissingCorruptStaleAndLowStorage() {
        val tempDir = Files.createTempDirectory("bbs_cache_resilience_test").toFile()
        val prevForce = StartupBinaryCache.forceEnabledOverride
        val prevDir = StartupBinaryCache.testCacheDirOverride
        val prevLow = StartupBinaryCache.simulateLowStorageBytes

        try {
            StartupBinaryCache.forceEnabledOverride = true
            StartupBinaryCache.testCacheDirOverride = tempDir
            StartupBinaryCache.simulateLowStorageBytes = null

            val fileName = "unit_test_blob.bbsk"
            val hashV1 = FastAssetReader.sha256("input_v1".toByteArray())
            val hashV2 = FastAssetReader.sha256("input_v2".toByteArray())
            val payload = ByteArray(4096) { (it * 31 + 7).toByte() }

            // 1. Missing cache -> returns null cleanly
            assertNull(
                StartupBinaryCache.loadValidatedPayload(
                    context = null,
                    fileName = fileName,
                    expectedVersion = 1,
                    expectedInputHash = hashV1,
                    allowShippedAsset = false
                )
            )

            // 2. Write valid cache -> read succeeds and bytes match 100%
            assertTrue(StartupBinaryCache.writeToCache(null, fileName, 1, hashV1, payload))
            val loaded = StartupBinaryCache.loadValidatedPayload(null, fileName, 1, hashV1, allowShippedAsset = false)
            assertNotNull("Valid cache should load", loaded)
            val readBack = ByteArray(loaded!!.remaining())
            loaded.get(readBack)
            assertArrayEquals(payload, readBack)

            // 3. Stale version -> rejected and auto-evicted
            assertNull(StartupBinaryCache.loadValidatedPayload(null, fileName, 2, hashV1, allowShippedAsset = false))
            assertFalse("Stale version cache file must be auto-deleted", File(tempDir, fileName).exists())

            // 4. Stale input hash -> rejected and auto-evicted
            assertTrue(StartupBinaryCache.writeToCache(null, fileName, 1, hashV1, payload))
            assertNull(StartupBinaryCache.loadValidatedPayload(null, fileName, 1, hashV2, allowShippedAsset = false))
            assertFalse("Stale hash cache file must be auto-deleted", File(tempDir, fileName).exists())

            // 5. Corrupted payload bit flip -> CRC32 mismatch rejected and auto-evicted cleanly
            assertTrue(StartupBinaryCache.writeToCache(null, fileName, 1, hashV1, payload))
            val diskFile = File(tempDir, fileName)
            val raw = diskFile.readBytes()
            raw[raw.size - 17] = (raw[raw.size - 17].toInt() xor 0x5A).toByte()
            diskFile.writeBytes(raw)
            assertNull(StartupBinaryCache.loadValidatedPayload(null, fileName, 1, hashV1, allowShippedAsset = false))
            assertFalse("Corrupted cache file must be auto-deleted", diskFile.exists())

            // 6. Low storage guard -> skips write safely without throwing or leaving temp files
            StartupBinaryCache.simulateLowStorageBytes = 1024L
            assertFalse(StartupBinaryCache.writeToCache(null, fileName, 1, hashV1, payload))
            assertFalse("Low storage must not leave partial file", File(tempDir, fileName).exists())
            assertTrue(
                "Low storage must not leave .tmp files",
                tempDir.listFiles()?.none { it.name.endsWith(".tmp") } ?: true
            )
        } finally {
            StartupBinaryCache.simulateLowStorageBytes = prevLow
            StartupBinaryCache.forceEnabledOverride = prevForce
            StartupBinaryCache.testCacheDirOverride = prevDir
            tempDir.deleteRecursively()
        }
    }

    @Test
    fun testStreamingBinaryCacheAndWorldBakeRoundTrip() {
        val tempDir = Files.createTempDirectory("bbs_stream_bake_test").toFile()
        val prevForce = StartupBinaryCache.forceEnabledOverride
        val prevDir = StartupBinaryCache.testCacheDirOverride

        try {
            StartupBinaryCache.forceEnabledOverride = true
            StartupBinaryCache.testCacheDirOverride = tempDir

            val payload = ByteArray(150_000) { ((it * 131 + 17) and 0xFF).toByte() }
            val inputHash = FastAssetReader.sha256(payload)
            assertTrue(
                StartupBinaryCache.writeToCacheStream(
                    context = null,
                    fileName = "stream_blob.bbsk",
                    version = 7,
                    inputHash = inputHash,
                    estimatedPayloadBytes = payload.size.toLong()
                ) { out ->
                    out.write(payload, 0, 50_000)
                    out.write(payload, 50_000, 100_000)
                }
            )
            val readBackBuf = StartupBinaryCache.loadValidatedPayload(
                context = null,
                fileName = "stream_blob.bbsk",
                expectedVersion = 7,
                expectedInputHash = inputHash,
                allowShippedAsset = false
            )
            assertNotNull("Streaming cache file must pass header + CRC32 validation", readBackBuf)
            val readBackBytes = ByteArray(readBackBuf!!.remaining())
            readBackBuf.get(readBackBytes)
            assertArrayEquals(payload, readBackBytes)

            val dummyLod = SceneryMeshLod(
                vertices = floatArrayOf(0f, 0f, 0f, 0f, 1f, 0f, 0.25f, 0.75f, 16f, 0f),
                indices = shortArrayOf(0, 0, 0),
                vertexCount = 1,
                indexCount = 3,
                opaqueIndexCount = 3
            )
            val dummyAsset = SceneryModelAsset(
                id = "test_model_1",
                atlasGroup = SceneryAtlasGroup.BUILDINGS_AND_PROPS,
                halfX = 2.0f,
                halfZ = 3.0f,
                heightY = 4.0f,
                lod0 = dummyLod,
                lod1 = dummyLod,
                lod2 = dummyLod,
                billboard = null,
                shadowProxy = null,
                lod0MaxDist = 80f,
                lod1MaxDist = 160f,
                lod2MaxDist = 280f,
                maxDrawDist = 360f
            )
            val assets = mapOf(dummyAsset.id to dummyAsset)
            val instances = listOf(
                SceneryInstance(
                    modelId = dummyAsset.id,
                    cx = 12.5f,
                    baseY = 0.05f,
                    cz = -45.0f,
                    yawRad = 0.4f,
                    scale = 1.1f,
                    tintR = 0.9f,
                    tintG = 0.95f,
                    tintB = 1.0f,
                    leanX = 0.01f,
                    leanZ = -0.02f,
                    staticWidthScale = 1.0f
                )
            )
            val obbs = listOf(ObbObstacleInput(12.5f, -45.0f, 1.0f, 0.0f, 2.0f, 3.0f, ImpactMaterial.CONCRETE_BUILDING, "Test"))
            val circles = listOf(CircleObstacleInput(5.0f, 6.0f, 0.8f, ImpactMaterial.TREE_WOOD, "Tree"))

            assertTrue(
                WorldBakeSerializer.writeWorldSceneryToCache(
                    context = null,
                    fileName = "stream_scenery.bbsk",
                    version = WorldBakeSerializer.VERSION_WORLD_SCENERY,
                    inputHash = inputHash,
                    assets = assets,
                    instances = instances,
                    buildingObbs = obbs,
                    propAndTreeColliders = circles
                )
            )
            val loadedSceneryBuf = StartupBinaryCache.loadValidatedPayload(
                context = null,
                fileName = "stream_scenery.bbsk",
                expectedVersion = WorldBakeSerializer.VERSION_WORLD_SCENERY,
                expectedInputHash = inputHash,
                allowShippedAsset = false
            )
            assertNotNull("Streaming world scenery cache must pass validation", loadedSceneryBuf)
            val decoded = WorldBakeSerializer.deserializeWorldScenery(loadedSceneryBuf!!)
            assertEquals(1, decoded.assets.size)
            assertEquals(1, decoded.instances.size)
            assertEquals(1, decoded.buildingObbs.size)
            assertEquals(1, decoded.propAndTreeColliders.size)
            assertEquals("test_model_1", decoded.instances[0].modelId)
            assertEquals(12.5f, decoded.instances[0].cx, 1e-4f)
        } finally {
            StartupBinaryCache.forceEnabledOverride = prevForce
            StartupBinaryCache.testCacheDirOverride = prevDir
            tempDir.deleteRecursively()
        }
    }
}
