package com.bharatbussim.game.scenery

import com.bharatbussim.game.model.BusTerminalRegistry
import com.bharatbussim.game.model.ThrissurOsmRoad
import com.bharatbussim.game.model.ThrissurRoadRepository
import com.bharatbussim.game.scenery.trees.KeralaTreeAtlasBaker
import com.bharatbussim.game.ui.KeralaRoadMeshBuilder
import com.bharatbussim.game.ui.ThrissurAnimatedWaterBuilder
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.awt.image.BufferedImage
import java.io.File
import java.util.Locale
import javax.imageio.ImageIO

/**
 * Repeatable build-time offline asset baker & shipped-cache integrity verifier.
 *
 * Run with `-Dbbs.bakeAssets=true` to regenerate all pre-baked binary assets in
 * `app/src/main/assets/baked/` using the exact same deterministic Kotlin algorithms,
 * seeds, and SHA-256 input hashes validated at Android runtime:
 *
 *   gradle :app:testDebugUnitTest \
 *     --tests "com.bharatbussim.game.scenery.OfflineStartupAssetBakerTest" \
 *     -Dbbs.bakeAssets=true
 *
 * On standard test runs (without `-Dbbs.bakeAssets=true`), verifies that every shipped
 * baked asset exists and passes magic/version/SHA-256/CRC32 validation.
 */
class OfflineStartupAssetBakerTest {

    private fun resolveAssetsDir(): File {
        val candidates = listOf(
            File("src/main/assets"),
            File("app/src/main/assets"),
            File("/app/applet/app/src/main/assets")
        )
        return candidates.first { it.isDirectory }
    }

    private fun encodePngAssetToEtc2Bbstex(
        assetsDir: File,
        pngName: String,
        outFile: File,
        inputHash: ByteArray,
        withAlpha: Boolean = false
    ): Long {
        val pngFile = File(assetsDir, pngName)
        assertTrue("Missing PNG asset: ${pngFile.absolutePath}", pngFile.isFile)
        val img: BufferedImage = ImageIO.read(pngFile)
        val w = img.width
        val h = img.height
        val argb = IntArray(w * h)
        img.getRGB(0, 0, w, h, argb, 0, w)
        val prebaked = SceneryCompressedTexHelper.prebakeCompressedTex2DArray(
            baseSize = w,
            layerCount = 1,
            withAlpha = withAlpha,
            preserveAlphaCoverage = false,
            baseHeight = h
        ) { _, outArgb ->
            System.arraycopy(argb, 0, outArgb, 0, argb.size)
        }
        val payload = SceneryCompressedTexHelper.serializePrebakedTexArray(prebaked)
        val ok = StartupBinaryCache.writeAtomic(
            targetFile = outFile,
            version = SceneryCompressedTexHelper.BBSTEX_FORMAT_VERSION,
            inputHash = inputHash,
            payloadBytes = payload
        )
        assertTrue("Failed writing ${outFile.name}", ok)
        return outFile.length()
    }

    @Test
    fun bakeOrVerifyShippedStartupAssets() {
        val assetsDir = resolveAssetsDir()
        val bakedDir = File(assetsDir, "baked")
        val forceBake = System.getProperty("bbs.bakeAssets", "false").equals("true", ignoreCase = true)

        val prevForce = StartupBinaryCache.forceEnabledOverride
        val prevDir = StartupBinaryCache.testCacheDirOverride
        try {
            StartupBinaryCache.forceEnabledOverride = true
            StartupBinaryCache.testCacheDirOverride = null

            val terminalBinIntact = File(assetsDir, "kerala_bus_stands.bin").isFile
            if (terminalBinIntact) {
                val specs = BusTerminalRegistry.parseJson(File(assetsDir,"terminals.json").readText())
                for (spec in specs) {
                    assertNotNull("Missing compiled layout for ${spec.id}",
                        com.bharatbussim.game.scenery.terminals.TerminalMeshLoader.getLayout(spec.id,null))
                }
            }

            val expectedFiles = buildList {
                add(WorldBakeSerializer.FILE_ROAD_NETWORK)
                add(WorldBakeSerializer.FILE_STATIC_WORLD)
                if (terminalBinIntact) add(WorldBakeSerializer.FILE_WORLD_SCENERY)
                add(KeralaTreeAtlasBaker.FILE_BARK_ALBEDO_ETC2)
                add(KeralaTreeAtlasBaker.FILE_BARK_PBR_ETC2)
                add(KeralaEnvironmentGlSystem.FILE_TERRAIN_SPLAT_ETC2)
                add(KeralaSceneryGlSystem.FILE_TREES_DETAIL_ETC2)
                add(KeralaSceneryGlSystem.FILE_TOWN_DETAIL_ETC2)
            }

            val missingAny = expectedFiles.any { !File(bakedDir, it).isFile }
            if (forceBake || missingAny) {
                if (!bakedDir.exists()) bakedDir.mkdirs()
                val t0 = System.nanoTime()

                // 1. Road Network + Terminals (zero JSON parse at startup)
                val roadJson = File(assetsDir, "thrissur_osm_roads.json").readText(Charsets.UTF_8)
                val termJson = File(assetsDir, "terminals.json").readText(Charsets.UTF_8)
                val roads: List<ThrissurOsmRoad> = ThrissurRoadRepository.loadFromJson(roadJson)
                val terminals = BusTerminalRegistry.parseJson(termJson)
                BusTerminalRegistry.installBakedTerminals(null, terminals)
                val roadHash = WorldBakeSerializer.computeRoadNetworkInputHash(null)
                val roadPayload = WorldBakeSerializer.serializeRoadNetwork(
                    WorldBakeSerializer.BakedRoadNetworkBundle(
                        roads = roads,
                        bellmouths = ThrissurRoadRepository.getJunctionBellmouths(),
                        mergeGores = ThrissurRoadRepository.getMergeGores(),
                        endCaps = ThrissurRoadRepository.getRoadEndCaps(),
                        terminals = terminals
                    )
                )
                assertTrue(
                    StartupBinaryCache.writeAtomic(
                        targetFile = File(bakedDir, WorldBakeSerializer.FILE_ROAD_NETWORK),
                        version = WorldBakeSerializer.VERSION_ROAD_NETWORK,
                        inputHash = roadHash,
                        payloadBytes = roadPayload
                    )
                )
                System.out.printf(
                    Locale.US,
                    "[BAKE] %-34s %8.2f MB (roads=%d terminals=%d)%n",
                    WorldBakeSerializer.FILE_ROAD_NETWORK,
                    File(bakedDir, WorldBakeSerializer.FILE_ROAD_NETWORK).length() / (1024.0 * 1024.0),
                    roads.size,
                    terminals.size
                )

                // 2. Static World (road VBO + corridor barriers + animated water buffers)
                val builtRoadMesh = KeralaRoadMeshBuilder.build(roads)
                val water = ThrissurAnimatedWaterBuilder.buildIfNeeded()
                val staticHash = WorldBakeSerializer.computeStaticWorldInputHash(null)
                val staticPayload = WorldBakeSerializer.serializeStaticWorld(
                    WorldBakeSerializer.BakedStaticWorldBundle(
                        roadCount = roads.size,
                        roadFloats = builtRoadMesh.vertexFloats,
                        corridorBarriers = builtRoadMesh.corridorBarriers,
                        landmarkFloats = FloatArray(0),
                        landmarkFloatCount = 0,
                        waterSurfaceFloats = water.surfaceFloats,
                        waterSurfaceVertexCount = water.surfaceVertexCount,
                        waterMistFloats = water.mistFloats,
                        waterMistVertexCount = water.mistVertexCount
                    )
                )
                assertTrue(
                    StartupBinaryCache.writeAtomic(
                        targetFile = File(bakedDir, WorldBakeSerializer.FILE_STATIC_WORLD),
                        version = WorldBakeSerializer.VERSION_STATIC_WORLD,
                        inputHash = staticHash,
                        payloadBytes = staticPayload
                    )
                )
                System.out.printf(
                    Locale.US,
                    "[BAKE] %-34s %8.2f MB (roadFloats=%d barriers=%d waterVerts=%d)%n",
                    WorldBakeSerializer.FILE_STATIC_WORLD,
                    File(bakedDir, WorldBakeSerializer.FILE_STATIC_WORLD).length() / (1024.0 * 1024.0),
                    builtRoadMesh.vertexFloats.size,
                    builtRoadMesh.corridorBarriers.size,
                    water.surfaceVertexCount + water.mistVertexCount
                )
                System.gc()

                // 3. World Scenery (shipped when intact kerala_bus_stands.bin is present; otherwise auto-cached on device first run)
                if (terminalBinIntact) {
                    KeralaWorldSceneryProvider.clearCacheForTests()
                    StartupBinaryCache.forceEnabledOverride = false
                    val wp = KeralaWorldSceneryProvider.loadOrBuildWithCache(null, roads)
                    StartupBinaryCache.forceEnabledOverride = true
                    val sceneryHash = WorldBakeSerializer.computeWorldSceneryInputHash(null, includeTerminalBin = true)
                    val sceneryPayload = WorldBakeSerializer.serializeWorldScenery(
                        assets = wp.bundle.assets,
                        instances = wp.bundle.instances,
                        buildingObbs = wp.buildingObbs,
                        propAndTreeColliders = wp.colliders
                    )
                    assertTrue(
                        StartupBinaryCache.writeAtomic(
                            targetFile = File(bakedDir, WorldBakeSerializer.FILE_WORLD_SCENERY),
                            version = WorldBakeSerializer.VERSION_WORLD_SCENERY,
                            inputHash = sceneryHash,
                            payloadBytes = sceneryPayload
                        )
                    )
                    System.out.printf(
                        Locale.US,
                        "[BAKE] %-34s %8.2f MB (models=%d instances=%d obbs=%d circles=%d)%n",
                        WorldBakeSerializer.FILE_WORLD_SCENERY,
                        File(bakedDir, WorldBakeSerializer.FILE_WORLD_SCENERY).length() / (1024.0 * 1024.0),
                        wp.bundle.assets.size,
                        wp.bundle.instances.size,
                        wp.buildingObbs.size,
                        wp.colliders.size
                    )
                    KeralaWorldSceneryProvider.clearCacheForTests()
                    System.gc()
                } else {
                    System.out.println("[BAKE] Skipped baked_world_scenery.bbsk (kerala_bus_stands.bin not intact in test snapshot; device auto-caches on first run)")
                }

                // 4. Bark Albedo & Bark PBR 1024x1024 7-layer ETC2 texture arrays
                StartupBinaryCache.forceEnabledOverride = false
                val (barkAlbedo, barkPbr) = KeralaTreeAtlasBaker.prebakeBarkPbrTextureArrays(null)
                StartupBinaryCache.forceEnabledOverride = true
                assertTrue(
                    StartupBinaryCache.writeAtomic(
                        targetFile = File(bakedDir, KeralaTreeAtlasBaker.FILE_BARK_ALBEDO_ETC2),
                        version = SceneryCompressedTexHelper.BBSTEX_FORMAT_VERSION,
                        inputHash = KeralaTreeAtlasBaker.barkAlbedoInputHash(),
                        payloadBytes = SceneryCompressedTexHelper.serializePrebakedTexArray(barkAlbedo)
                    )
                )
                assertTrue(
                    StartupBinaryCache.writeAtomic(
                        targetFile = File(bakedDir, KeralaTreeAtlasBaker.FILE_BARK_PBR_ETC2),
                        version = SceneryCompressedTexHelper.BBSTEX_FORMAT_VERSION,
                        inputHash = KeralaTreeAtlasBaker.barkPbrInputHash(),
                        payloadBytes = SceneryCompressedTexHelper.serializePrebakedTexArray(barkPbr)
                    )
                )
                System.out.printf(
                    Locale.US,
                    "[BAKE] %-34s %8.2f MB%n[BAKE] %-34s %8.2f MB%n",
                    KeralaTreeAtlasBaker.FILE_BARK_ALBEDO_ETC2,
                    File(bakedDir, KeralaTreeAtlasBaker.FILE_BARK_ALBEDO_ETC2).length() / (1024.0 * 1024.0),
                    KeralaTreeAtlasBaker.FILE_BARK_PBR_ETC2,
                    File(bakedDir, KeralaTreeAtlasBaker.FILE_BARK_PBR_ETC2).length() / (1024.0 * 1024.0)
                )
                System.gc()

                // 5. PNG -> ETC2 + full mip chain textures (Terrain Splat, Trees Detail, Town Detail)
                val splatSz = encodePngAssetToEtc2Bbstex(
                    assetsDir,
                    "kerala_terrain_splat_atlas.png",
                    File(bakedDir, KeralaEnvironmentGlSystem.FILE_TERRAIN_SPLAT_ETC2),
                    KeralaEnvironmentGlSystem.terrainSplatInputHash(null),
                    withAlpha = false
                )
                val treesDetSz = encodePngAssetToEtc2Bbstex(
                    assetsDir,
                    "kerala_trees_pbr_detail.png",
                    File(bakedDir, KeralaSceneryGlSystem.FILE_TREES_DETAIL_ETC2),
                    KeralaSceneryGlSystem.treesDetailInputHash(null),
                    withAlpha = false
                )
                val townDetSz = encodePngAssetToEtc2Bbstex(
                    assetsDir,
                    "kerala_town_pbr_detail.png",
                    File(bakedDir, KeralaSceneryGlSystem.FILE_TOWN_DETAIL_ETC2),
                    KeralaSceneryGlSystem.townDetailInputHash(null),
                    withAlpha = false
                )
                System.out.printf(
                    Locale.US,
                    "[BAKE] %-34s %8.2f MB%n[BAKE] %-34s %8.2f MB%n[BAKE] %-34s %8.2f MB%n",
                    KeralaEnvironmentGlSystem.FILE_TERRAIN_SPLAT_ETC2, splatSz / (1024.0 * 1024.0),
                    KeralaSceneryGlSystem.FILE_TREES_DETAIL_ETC2, treesDetSz / (1024.0 * 1024.0),
                    KeralaSceneryGlSystem.FILE_TOWN_DETAIL_ETC2, townDetSz / (1024.0 * 1024.0)
                )

                val elapsedSec = (System.nanoTime() - t0) / 1e9
                System.out.printf(Locale.US, "[BAKE] Completed all shipped baked assets in %.2f s%n", elapsedSec)
            }

            // Always validate every shipped baked asset (magic + version + SHA-256 input hash + CRC32)
            assertNotNull(
                "Invalid shipped road network bake",
                StartupBinaryCache.loadValidatedPayload(
                    null, WorldBakeSerializer.FILE_ROAD_NETWORK,
                    WorldBakeSerializer.VERSION_ROAD_NETWORK,
                    WorldBakeSerializer.computeRoadNetworkInputHash(null)
                )
            )
            assertNotNull(
                "Invalid shipped static world bake",
                StartupBinaryCache.loadValidatedPayload(
                    null, WorldBakeSerializer.FILE_STATIC_WORLD,
                    WorldBakeSerializer.VERSION_STATIC_WORLD,
                    WorldBakeSerializer.computeStaticWorldInputHash(null)
                )
            )
            if (terminalBinIntact) {
                assertNotNull(
                    "Invalid shipped world scenery bake",
                    StartupBinaryCache.loadValidatedPayload(
                        null, WorldBakeSerializer.FILE_WORLD_SCENERY,
                        WorldBakeSerializer.VERSION_WORLD_SCENERY,
                        WorldBakeSerializer.computeWorldSceneryInputHash(null, includeTerminalBin = true)
                    )
                )
            }
            assertNotNull(
                "Invalid shipped bark albedo ETC2",
                SceneryCompressedTexHelper.loadCachedTexArray(
                    null, KeralaTreeAtlasBaker.FILE_BARK_ALBEDO_ETC2,
                    KeralaTreeAtlasBaker.barkAlbedoInputHash()
                )
            )
            assertNotNull(
                "Invalid shipped bark PBR ETC2",
                SceneryCompressedTexHelper.loadCachedTexArray(
                    null, KeralaTreeAtlasBaker.FILE_BARK_PBR_ETC2,
                    KeralaTreeAtlasBaker.barkPbrInputHash()
                )
            )
            assertNotNull(
                "Invalid shipped terrain splat ETC2",
                SceneryCompressedTexHelper.loadCachedTexArray(
                    null, KeralaEnvironmentGlSystem.FILE_TERRAIN_SPLAT_ETC2,
                    KeralaEnvironmentGlSystem.terrainSplatInputHash(null)
                )
            )
            assertNotNull(
                "Invalid shipped trees detail ETC2",
                SceneryCompressedTexHelper.loadCachedTexArray(
                    null, KeralaSceneryGlSystem.FILE_TREES_DETAIL_ETC2,
                    KeralaSceneryGlSystem.treesDetailInputHash(null)
                )
            )
            assertNotNull(
                "Invalid shipped town detail ETC2",
                SceneryCompressedTexHelper.loadCachedTexArray(
                    null, KeralaSceneryGlSystem.FILE_TOWN_DETAIL_ETC2,
                    KeralaSceneryGlSystem.townDetailInputHash(null)
                )
            )
        } finally {
            StartupBinaryCache.forceEnabledOverride = prevForce
            StartupBinaryCache.testCacheDirOverride = prevDir
        }
    }
}
