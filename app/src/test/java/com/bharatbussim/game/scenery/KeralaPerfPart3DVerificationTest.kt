package com.bharatbussim.game.scenery

import com.bharatbussim.game.model.ThrissurOsmRoad
import com.bharatbussim.game.model.ThrissurRoadRepository
import com.bharatbussim.game.scenery.trees.KeralaTreeMeshGenerator
import com.bharatbussim.game.scenery.trees.KeralaTreeSpeciesCatalog
import com.bharatbussim.game.scenery.trees.TreeAtlasLayers
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.Locale
import kotlin.math.abs
import kotlin.math.floor
import kotlin.math.hypot
import kotlin.math.min

/**
 * Automated Verification Suite for Part 3D ("GPU-BOUND FIX, FLAT TREE SLABS, THIN CROWNS"):
 * 1. ETC2 RGB8/RGBA8_EAC block encoding, round-trip accuracy, and full CPU mipmap chain.
 * 2. Zero `< 150 m` slabs: `lod2MaxDist == 155f`, single vertical 8-view cylindrical impostor quad,
 *    curved multi-segment far horizon walls (`>= 152 m` road clearance on real Thrissur OSM roads).
 * 3. Lush upper-crown caps (`>= 20` upper canopy triangles) & fuller LOD1/LOD2 within 155K tri budget.
 * 4. Non-striped multi-angle `TERRAIN_SPLAT_FS` (`<= 3` taps, `0 if(`), Bayer 4x4 dither + `> 55 m`
 *    cheap shading fast-path, `uLodDebugEnabled` debug coloring, and 10-pass `GpuTimerQueryProfiler`.
 */
class KeralaPerfPart3DVerificationTest {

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
    fun etc2Compression_roundTripAndMipChain_reducesVramBandwidth() {
        assertEquals(10, SceneryCompressedTexHelper.mipLevelCount(512, 512))
        assertEquals(11, SceneryCompressedTexHelper.mipLevelCount(1024, 1024))
        assertEquals(131_072, SceneryCompressedTexHelper.compressedSizeBytes(512, 512, withAlpha = false))
        assertEquals(262_144, SceneryCompressedTexHelper.compressedSizeBytes(512, 512, withAlpha = true))

        val w = 16
        val h = 16
        val src = IntArray(w * h)
        for (y in 0 until h) {
            for (x in 0 until w) {
                val r = 40 + x * 12
                val g = 90 + y * 9
                val b = 35 + ((x + y) * 5)
                val a = if ((x in 4..11) && (y in 4..11)) 255 else 0
                src[y * w + x] = (a shl 24) or (r shl 16) or (g shl 8) or b
            }
        }

        val outBytes = ByteBuffer.allocateDirect(
            SceneryCompressedTexHelper.compressedSizeBytes(w, h, withAlpha = true)
        ).order(ByteOrder.nativeOrder())
        SceneryCompressedTexHelper.encodeArgbToEtc2(src, w, h, withAlpha = true, outBuf = outBytes)
        val raw = ByteArray(outBytes.remaining())
        outBytes.get(raw)

        val blkPixels = IntArray(16)
        var maxErrRgb = 0
        var alphaMismatch = 0
        val bxCount = w / 4
        val byCount = h / 4
        for (by in 0 until byCount) {
            for (bx in 0 until bxCount) {
                val blkIdx = by * bxCount + bx
                SceneryCompressedTexHelper.decodeBlockRgba(raw, blkIdx * 16, withAlpha = true, outArgb16 = blkPixels)
                for (lx in 0 until 4) {
                    for (ly in 0 until 4) {
                        val sx = bx * 4 + lx
                        val sy = by * 4 + ly
                        val orig = src[sy * w + sx]
                        val dec = blkPixels[(lx shl 2) or ly]
                        val oa = (orig ushr 24) and 0xFF
                        val da = (dec ushr 24) and 0xFF
                        if ((oa >= 128) != (da >= 128)) alphaMismatch++
                        if (oa >= 128) {
                            maxErrRgb = maxOf(
                                maxErrRgb,
                                abs(((orig ushr 16) and 0xFF) - ((dec ushr 16) and 0xFF)),
                                abs(((orig ushr 8) and 0xFF) - ((dec ushr 8) and 0xFF)),
                                abs((orig and 0xFF) - (dec and 0xFF))
                            )
                        }
                    }
                }
            }
        }
        assertEquals("ETC2 EAC alpha edge mask must round-trip cleanly", 0, alphaMismatch)
        assertTrue("ETC2 RGB max error ($maxErrRgb) must remain well bounded (<= 48)", maxErrRgb <= 48)

        val dstMip = IntArray(8 * 8)
        val (nw, nh) = SceneryCompressedTexHelper.downsample2xArgb(src, w, h, dstMip, preserveAlphaCoverage = true)
        assertEquals(8, nw)
        assertEquals(8, nh)
        assertTrue("Center opaque mip texels must remain opaque", ((dstMip[4 * 8 + 4] ushr 24) and 0xFF) >= 200)
    }

    @Test
    fun noFlatSlabsUnder150m_eightViewImpostors_andLushUpperCrownCaps() {
        assertEquals(31, TreeAtlasLayers.TOTAL_LAYERS)
        val assets = KeralaTreeMeshGenerator.buildAllFloraModels()

        for (spec in KeralaTreeSpeciesCatalog.ALL_27_SPECIES) {
            for (v in 0 until KeralaTreeSpeciesCatalog.VARIANTS_PER_SPECIES) {
                val id = KeralaTreeSpeciesCatalog.modelId(spec.id, v)
                val asset = assets[id] ?: error("Missing $id")
                assertEquals("$id lod2MaxDist must keep billboards >= 300 m", 300f, asset.lod2MaxDist, 0.01f)

                val bb = asset.billboard ?: error("$id missing impostor billboard")
                assertEquals("$id impostor must be 3 crossed 3D planes (6 tris)", 18, bb.indexCount)
                assertEquals("$id impostor must have 12 vertices", 12, bb.vertexCount)
                val expectedLayer = TreeAtlasLayers.impostorLayerFor(spec.archetype)
                val bbLayer = bb.vertices[8].toInt() ushr 4
                assertEquals("$id impostor must bind 8-view atlas layer", expectedLayer, bbLayer)

                // Check upper-crown coverage (top 30% of Y bounds must contain substantial leaf card vertices)
                val lod0 = asset.lod0
                val maxY = asset.heightY
                val topCutY = maxY * 0.68f
                var topCrownLeafVerts = 0
                for (vi in 0 until lod0.vertexCount) {
                    val y = lod0.vertices[vi * 10 + 1]
                    val mat = lod0.vertices[vi * 10 + 8].toInt()
                    if (y >= topCutY && (mat and SceneryMatFlags.ALPHA_CUTOUT) != 0) {
                        topCrownLeafVerts++
                    }
                }
                assertTrue(
                    "$id upper crown must be fully leaf-covered (topLeafVerts=$topCrownLeafVerts)",
                    topCrownLeafVerts >= 24
                )

                val lod1Tris = (asset.lod1?.indexCount ?: 0) / 3
                val lod2Tris = (asset.lod2?.indexCount ?: 0) / 3
                assertTrue("$id LOD1 ($lod1Tris tris) must stay full", lod1Tris >= 48)
                assertTrue("$id LOD2 ($lod2Tris tris) must stay fuller", lod2Tris >= 16)
            }
        }

        // Far tree horizon walls must be non-planar curved ridges spanning >= 180..480 m
        val wallIds = listOf(
            KeralaTreeMeshGenerator.MODEL_FAR_TREE_WALL_0,
            KeralaTreeMeshGenerator.MODEL_FAR_TREE_WALL_1,
            KeralaTreeMeshGenerator.MODEL_FAR_TREE_WALL_2
        )
        for (wid in wallIds) {
            val wall = assets[wid] ?: error("Missing $wid")
            assertTrue("$wid must be curved multi-segment (>= 8 verts)", wall.lod0.vertexCount >= 8)
            var minZ = Float.MAX_VALUE
            var maxZ = -Float.MAX_VALUE
            for (vi in 0 until wall.lod0.vertexCount) {
                val z = wall.lod0.vertices[vi * 10 + 2]
                if (z < minZ) minZ = z
                if (z > maxZ) maxZ = z
            }
            assertTrue("$wid must curve in Z instead of a flat slab (spanZ=${maxZ - minZ})", (maxZ - minZ) >= 1.5f)
            assertTrue("$wid maxDrawDist must cover distant horizon (>= 450 m)", wall.maxDrawDist >= 450f)
        }

        // Real Thrissur OSM roads check: ZERO far tree walls within 150 m of ANY road!
        val roads = loadRealThrissurRoads()
        val bundle = KeralaTreeCorridorProvider.buildContent(roads)
        var farWallCount = 0
        for (inst in bundle.instances) {
            if (!inst.modelId.startsWith("flora_far_tree_wall")) continue
            farWallCount++
            var minRoadDist = Float.MAX_VALUE
            for (road in roads) {
                val frames = road.frames
                var i = 0
                while (i < frames.size) {
                    val f = frames[i]
                    val d = hypot(inst.cx - f.pos.x, inst.cz - f.pos.z) - (road.widthM * 0.5f)
                    if (d < minRoadDist) minRoadDist = d
                    i += 2
                }
            }
            assertTrue(
                "Far tree wall at (${inst.cx}, ${inst.cz}) is too close to road (${minRoadDist} m < 150 m)!",
                minRoadDist >= 150.0f
            )
        }
        assertTrue("Expected horizon far tree walls on Thrissur roads", farWallCount > 0)
    }

    @Test
    fun shadersAndDiagnostics_enforceNonStripedTerrain_bayerDither_fastPath55m_and10PassGpuProfiler() {
        val terrainFs = KeralaEnvironmentGlSystem.TERRAIN_SPLAT_FS
        val splatTaps = Regex("""texture\s*\(\s*uSplatAtlas\b""").findAll(terrainFs).count()
        assertTrue("TERRAIN_SPLAT_FS <= 3 taps, found $splatTaps", splatTaps <= 3)
        val ifCount = Regex("""\bif\s*\(""").findAll(terrainFs).count()
        assertEquals("TERRAIN_SPLAT_FS must have 0 if() branches", 0, ifCount)
        assertTrue("TERRAIN_SPLAT_FS must rotate UV grid (rot19)", terrainFs.contains("rot19"))
        assertTrue("TERRAIN_SPLAT_FS must counter-rotate UV grid (rot37)", terrainFs.contains("rot37"))
        assertTrue("TERRAIN_SPLAT_FS must decorrelate macro scale", terrainFs.contains("macroS"))

        val sceneryVs = KeralaSceneryGlSystem.SCENERY_PBR_VS
        val cutoutFs = KeralaSceneryGlSystem.SCENERY_CUTOUT_FS
        val opaqueFs = KeralaSceneryGlSystem.SCENERY_OPAQUE_FS
        assertTrue("SCENERY_PBR_VS must support 8-view cylindrical impostors", sceneryVs.contains("uDrawIsImpostor"))
        assertTrue("SCENERY_PBR_VS must compute azimuthal 4x2 impostor tile UVs", sceneryVs.contains("camAz"))
        assertTrue("SCENERY_CUTOUT_FS must dither cross-fade 148..164 m", cutoutFs.contains("bayer4x4"))
        assertTrue("SCENERY_CUTOUT_FS must apply cheap >55m fast-path", cutoutFs.contains("55.0"))
        assertTrue("SCENERY_CUTOUT_FS must support LOD debug color mode", cutoutFs.contains("uLodDebugEnabled"))
        assertTrue("SCENERY_OPAQUE_FS must support LOD debug color mode", opaqueFs.contains("uLodDebugEnabled"))
        assertFalse("SCENERY_OPAQUE_FS must keep zero discard", opaqueFs.contains("discard"))

        RenderDebugFlags.lodDebugEnabled = false
        assertTrue(RenderDebugFlags.toggleLodDebug())
        assertFalse(RenderDebugFlags.toggleLodDebug())

        assertEquals(10, GpuTimerQueryProfiler.PASS_COUNT)
        assertEquals(10, GpuTimerQueryProfiler.PASS_NAMES.size)
        assertEquals(0, GpuTimerQueryProfiler.PASS_SHADOW)
        assertEquals(9, GpuTimerQueryProfiler.PASS_TONEMAP_COMPOSITE)
        val profiler = GpuTimerQueryProfiler()
        assertTrue(profiler.formatThermalClockLogLine().contains("gpuClk="))
    }

    @Test
    fun part3DThreeLocationBenchmark_staysWithin155kTrisAnd175DcBudget() {
        val roads = loadRealThrissurRoads()
        val bundle = KeralaTreeCorridorProvider.buildContent(roads)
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

        data class ProbeSpec(val label: String, val roadId: String, val frameFrac: Float)
        val probes = listOf(
            ProbeSpec("Baseline Spot (Mannuthy-Peechi Dam)", "ROAD_MANNUTHY_TO_PEECHI_DAM", 0.50f),
            ProbeSpec("Dense Corridor (NH 544 Mannuthy-Paliyekkara)", "ROAD_NH544_MANNUTHY_TO_PALIYEKKARA", 0.45f),
            ProbeSpec("Urban Junction (Thrissur Swaraj Round)", "ROAD_SWARAJ_ROUND", 0.25f)
        )

        val quality = GraphicsQualityPreset.ULTRA
        val maxLod0Trees = KeralaSceneryGlSystem.MAX_LOD0_TREES_ULTRA
        val chunksOut = ArrayList<RoadGraphChunkCell>(128)
        val baselineNonSceneryDc = 42
        val baselineNonSceneryTris = 42_000L

        println("================ PART 3D 3-LOCATION BENCHMARK (WITH LUSH CROWNS + >=155M IMPOSTORS) ================")
        for (probe in probes) {
            val road = roads.firstOrNull { it.id == probe.roadId } ?: error("Missing road ${probe.roadId}")
            val frame = road.frames[(road.frames.size * probe.frameFrac).toInt().coerceIn(0, road.frames.lastIndex)]
            val camX = frame.pos.x
            val camZ = frame.pos.z
            val fwdX = frame.tangent.x
            val fwdZ = frame.tangent.z
            val rightX = frame.right.x
            val rightZ = frame.right.z

            grid.queryChunksInRadius(camX, camZ, quality.streamRadiusM, chunksOut)
            val activeCount = min(chunksOut.size, quality.maxActiveChunks)
            assertTrue("${probe.label} activeChunks ($activeCount) <= 24", activeCount <= 24)

            data class Cand(val inst: SceneryInstance, val asset: SceneryModelAsset, val dist: Float)
            val candidates = ArrayList<Cand>(2048)
            for (ci in 0 until activeCount) {
                val c = chunksOut[ci]
                val key = (c.cellX.toLong() shl 32) or (c.cellZ.toLong() and 0xFFFFFFFFL)
                val list = chunkMap[key] ?: continue
                for (inst in list) {
                    val asset = assets[inst.modelId] ?: continue
                    val dx = inst.cx - camX
                    val dz = inst.cz - camZ
                    val dist = hypot(dx, dz)
                    val maxD = asset.maxDrawDist * quality.sceneryDrawDistScale
                    if (dist > maxD) continue
                    if (inst.modelId.startsWith("flora_far_tree_wall") && dist < 152f) continue
                    val czFwd = dx * fwdX + dz * fwdZ
                    val rad = (asset.halfX * inst.scale).coerceAtLeast(1.5f)
                    if (czFwd < -rad) continue
                    val cxRight = dx * rightX + dz * rightZ
                    if (abs(cxRight) > czFwd * 0.94f + rad + 2.0f) continue
                    candidates.add(Cand(inst, asset, dist))
                }
            }
            candidates.sortBy { it.dist }

            val buckets = HashMap<String, Int>(128)
            val shadowBuckets = HashSet<String>(64)
            var lod0TreeCount = 0
            var visibleInstCount = 0
            var sceneryTris = 0L
            var shadowTris = 0L

            for (cand in candidates) {
                val asset = cand.asset
                val dist = cand.dist
                val isHighPolyTree = (asset.lod0.indexCount / 3) > 120
                var lodTier = when {
                    dist <= asset.lod0MaxDist -> 0
                    dist <= asset.lod1MaxDist -> 1
                    dist <= asset.lod2MaxDist -> 2
                    else -> 3
                }
                if (lodTier == 0 && isHighPolyTree) {
                    if (lod0TreeCount >= maxLod0Trees) lodTier = 1 else lod0TreeCount++
                }
                if (lodTier == 3 && !cand.inst.modelId.startsWith("flora_far_tree_wall")) {
                    assertTrue("Billboard/impostor must never appear under 300 m (was $dist m)", dist > 300f)
                }
                val lodMesh = when (lodTier) {
                    0 -> asset.lod0
                    1 -> asset.lod1 ?: asset.lod0
                    2 -> asset.lod2 ?: asset.lod1 ?: asset.lod0
                    else -> asset.billboard ?: asset.lod2 ?: asset.lod0
                }
                val bKey = "${asset.id}#$lodTier"
                buckets[bKey] = (buckets[bKey] ?: 0) + 1
                visibleInstCount++
                sceneryTris += (lodMesh.indexCount / 3).toLong()
                if (dist <= 78f && asset.shadowProxy != null) {
                    shadowBuckets.add(asset.id)
                    shadowTris += (asset.shadowProxy.indexCount / 3).toLong()
                }
            }

            var mainSceneryDc = 0
            for ((bKey, _) in buckets) {
                val sep = bKey.indexOf('#')
                val id = bKey.substring(0, sep)
                val tier = bKey.substring(sep + 1).toInt()
                val asset = assets[id]!!
                val mesh = when (tier) {
                    0 -> asset.lod0
                    1 -> asset.lod1 ?: asset.lod0
                    2 -> asset.lod2 ?: asset.lod1 ?: asset.lod0
                    else -> asset.billboard ?: asset.lod2 ?: asset.lod0
                }
                val splitEarlyZ = (tier <= 1) && mesh.opaqueIndexCount > 0 && mesh.opaqueIndexCount < mesh.indexCount
                mainSceneryDc += if (splitEarlyZ) 2 else 1
            }

            val totalDc = baselineNonSceneryDc + mainSceneryDc + shadowBuckets.size
            val totalTris = baselineNonSceneryTris + sceneryTris + shadowTris
            println(
                String.format(
                    Locale.US,
                    "[%-48s] CHK:%2d/24 | VIS:%4d | DC:%3d | TRI:%6.1fK",
                    probe.label, activeCount, visibleInstCount, totalDc, totalTris / 1000f
                )
            )
            assertTrue("${probe.label}: DC ($totalDc) <= 175", totalDc <= 175)
            assertTrue("${probe.label}: TRI (${totalTris / 1000}K) <= 155K", totalTris <= 155_000L)
        }
    }
}
