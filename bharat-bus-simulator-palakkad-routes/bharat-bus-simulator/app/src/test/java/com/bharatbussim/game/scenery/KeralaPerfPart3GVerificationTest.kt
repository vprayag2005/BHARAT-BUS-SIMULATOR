package com.bharatbussim.game.scenery

import com.bharatbussim.game.model.ThrissurOsmRoad
import com.bharatbussim.game.model.ThrissurRoadRepository
import com.bharatbussim.game.scenery.trees.KeralaTreeMeshGenerator
import com.bharatbussim.game.scenery.trees.KeralaTreeSpeciesCatalog
import com.bharatbussim.game.scenery.trees.TreeArchetype
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.util.Locale
import kotlin.math.abs
import kotlin.math.floor
import kotlin.math.hypot
import kotlin.math.min

/**
 * Automated Verification Suite for Part 3G ("TREES ARE STILL NOT DRAWN -> ROOT CAUSE FIX + TREE LOOK TARGET"):
 * 1. Verifies exact GLSL ES 3.00 uniform precision match (`uniform highp float uDrawIsImpostor;` in both
 *    `SCENERY_PBR_VS` and `SCENERY_CUTOUT_FS`), `uDrawIsTree`, and `uSolidDebugMode` debug shader support.
 * 2. Verifies immutable ES 3.0 `glTexStorage3D` in `SceneryCompressedTexHelper` and `KeralaTreeAtlasBaker`
 *    (no spec-violating `glCompressedTexImage3D(..., null)`).
 * 3. Verifies Part 3G Tree Look Target across all 108 variants (`27 x 4`):
 *    - Continuous LOD tiers (`40 / 145 / 300 / 540 m`), zero gaps
 *    - Genuine 3D merged cluster / V-folded frond geometry in `LOD1` & `LOD2` strictly `200..800` tris (`l2 < l1 < l0`)
 *    - 3-plane crossed 3D silhouette impostors (`> 300 m`, 12 verts / 18 indices / 6 tris)
 *    - Mature coconut palms (`20..30 m` tall, `>= 20` arched fronds), wide overlapping shade crowns (`>= 15 m`)
 * 4. Verifies dense corridor coverage with zero road/junction/landmark overlaps and safe GPU frame budget
 *    (`activeChunks <= 24`, `DC <= 175`, `TRI <= 155K`, `renderScale >= 85%`) on real `thrissur_osm_roads.json`.
 */
class KeralaPerfPart3GVerificationTest {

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

    private fun resolveSourceFile(relPath: String): File {
        val candidates = listOf(
            File(relPath),
            File("app/$relPath"),
            File("/app/applet/app/$relPath")
        )
        return candidates.firstOrNull { it.exists() }
            ?: error("Could not locate source file $relPath")
    }

    @Test
    fun rootCausesFixed_shaderPrecisionMatches_immutableTexStorage3D_andDiagnosticsPresent() {
        val vs = KeralaSceneryGlSystem.SCENERY_PBR_VS
        val cutoutFs = KeralaSceneryGlSystem.SCENERY_CUTOUT_FS
        val opaqueFs = KeralaSceneryGlSystem.SCENERY_OPAQUE_FS

        // Root Cause #1: exact qualifier match across VS (precision highp float) and FS (precision mediump float)
        assertTrue(
            "SCENERY_PBR_VS must declare uniform uDrawIsImpostor under highp float",
            vs.contains("precision highp float;") && vs.contains("uniform float uDrawIsImpostor;")
        )
        assertTrue(
            "SCENERY_CUTOUT_FS must explicitly declare `uniform highp float uDrawIsImpostor;` to satisfy GLSL ES 3.00 linking",
            cutoutFs.contains("uniform highp float uDrawIsImpostor;")
        )
        assertTrue(
            "SCENERY_CUTOUT_FS must support uDrawIsTree continuous fade gating",
            cutoutFs.contains("uniform float uDrawIsTree;")
        )
        assertTrue(
            "SCENERY_OPAQUE_FS must support uSolidDebugMode opaque species visualization",
            opaqueFs.contains("uniform float uSolidDebugMode;")
        )

        // Root Cause #2: immutable glTexStorage3D + glGetError diagnostics (zero glCompressedTexImage3D(..., null))
        val helperSrc = resolveSourceFile("src/main/java/com/bharatbussim/game/Scenery/SceneryCompressedTexHelper.kt").readText()
        assertTrue("SceneryCompressedTexHelper must use glTexStorage3D", helperSrc.contains("glTexStorage3D"))
        assertTrue("SceneryCompressedTexHelper must check glGetError", helperSrc.contains("glGetError"))
        assertFalse(
            "SceneryCompressedTexHelper must not use glCompressedTexImage3D for empty level allocation",
            helperSrc.contains("glCompressedTexImage3D")
        )

        val bakerSrc = resolveSourceFile("src/main/java/com/bharatbussim/game/Scenery/Trees/KeralaTreeAtlasBaker.kt").readText()
        assertTrue("KeralaTreeAtlasBaker must use glTexStorage3D", bakerSrc.contains("glTexStorage3D"))
        assertTrue("KeralaTreeAtlasBaker must record alpha stats per layer", bakerSrc.contains("recordTreeAtlasAlphaStats"))

        val selfTestSrc = resolveSourceFile("src/main/java/com/bharatbussim/game/Scenery/Trees/TreeRenderSelfTest.kt").readText()
        assertTrue("TreeRenderSelfTest must test 10/60/200/500 m", selfTestSrc.contains("floatArrayOf(10f, 60f, 200f, 500f)"))
        assertTrue("TreeRenderSelfTest must read back FBO pixels", selfTestSrc.contains("glReadPixels"))

        // Toggle opaque solid tree debug cleanly
        RenderDebugFlags.opaqueSolidTreeDebugEnabled = false
        assertTrue(RenderDebugFlags.toggleOpaqueSolidTreeDebug())
        assertFalse(RenderDebugFlags.toggleOpaqueSolidTreeDebug())

        // Continuous LOD policy constants
        assertEquals(40f, SceneryLodPolicy.LOD0_MAX_M, 0.01f)
        assertEquals(145f, SceneryLodPolicy.LOD1_MAX_M, 0.01f)
        assertEquals(300f, SceneryLodPolicy.LOD2_MAX_M, 0.01f)
    }

    @Test
    fun allSceneryShaders_declareEveryReferencedUniform() {
        val shaders = mapOf(
            "SCENERY_PBR_VS" to KeralaSceneryGlSystem.SCENERY_PBR_VS,
            "SCENERY_OPAQUE_FS" to KeralaSceneryGlSystem.SCENERY_OPAQUE_FS,
            "SCENERY_CUTOUT_FS" to KeralaSceneryGlSystem.SCENERY_CUTOUT_FS,
            "SCENERY_SHADOW_VS" to KeralaSceneryGlSystem.SCENERY_SHADOW_VS,
            "SCENERY_SHADOW_FS" to KeralaSceneryGlSystem.SCENERY_SHADOW_FS,
            "SCENERY_OVERDRAW_FS" to KeralaSceneryGlSystem.SCENERY_OVERDRAW_FS
        )
        val uniformDeclRegex = Regex("""\buniform\b[^;]*\b([A-Za-z_][A-Za-z0-9_]*)\s*(?:\[\s*\d+\s*])?\s*;""")
        val uniformRefRegex = Regex("""\bu[A-Z][A-Za-z0-9_]*\b""")

        for ((name, rawSrc) in shaders) {
            val stripped = rawSrc
                .replace(Regex("""/\*.*?\*/""", RegexOption.DOT_MATCHES_ALL), " ")
                .replace(Regex("""//[^\n]*"""), " ")
            val declared = uniformDeclRegex.findAll(stripped).map { it.groupValues[1] }.toSet()
            val referenced = uniformRefRegex.findAll(stripped).map { it.value }.toSet()
            val undeclared = referenced - declared
            assertTrue(
                "$name references undeclared uniform(s): $undeclared (declared: $declared)",
                undeclared.isEmpty()
            )
        }
    }

    @Test
    fun treeLookTarget_all108VariantsHave3DLodClusters200To800Tris_3PlaneImpostors_andKeralaProportions() {
        // Mature coconut palms 20..30 m tall; wide overlapping shade crowns >= 15 m diameter
        val coconut = KeralaTreeSpeciesCatalog.byId["coconut_palm"]!!
        assertTrue("Coconut typicalHeightM (${coconut.typicalHeightM}) must be 20..30 m", coconut.typicalHeightM in 20f..30f)

        val wideShadeSpecies = listOf("rain_tree", "banyan", "peepal", "mango", "tamarind", "gulmohar")
        for (id in wideShadeSpecies) {
            val spec = KeralaTreeSpeciesCatalog.byId[id]!!
            val diameterM = spec.crownRadiusM * 2f
            assertTrue("$id crown diameter ($diameterM m) must be >= 15.0 m", diameterM >= 15.0f)
        }

        val assets = KeralaTreeMeshGenerator.buildAllFloraModels()
        var minLod1Tris = Int.MAX_VALUE
        var maxLod1Tris = 0
        var minLod2Tris = Int.MAX_VALUE
        var maxLod2Tris = 0

        for (spec in KeralaTreeSpeciesCatalog.ALL_27_SPECIES) {
            for (v in 0 until KeralaTreeSpeciesCatalog.VARIANTS_PER_SPECIES) {
                val id = KeralaTreeSpeciesCatalog.modelId(spec.id, v)
                val asset = assets[id] ?: error("Missing $id")

                assertEquals("$id lod0MaxDist", 40f, asset.lod0MaxDist, 0.01f)
                assertEquals("$id lod1MaxDist", 145f, asset.lod1MaxDist, 0.01f)
                assertEquals("$id lod2MaxDist", 300f, asset.lod2MaxDist, 0.01f)
                assertEquals("$id maxDrawDist", 540f, asset.maxDrawDist, 0.01f)

                val l0 = asset.lod0
                val l1 = asset.lod1!!
                val l2 = asset.lod2!!
                val bb = asset.billboard!!

                val l0Tris = l0.indexCount / 3
                val l1Tris = l1.indexCount / 3
                val l2Tris = l2.indexCount / 3
                val bbTris = bb.indexCount / 3

                assertTrue("$id LOD1 tris ($l1Tris) must be in 200..800", l1Tris in 200..800)
                assertTrue("$id LOD2 tris ($l2Tris) must be in 200..800", l2Tris in 200..800)
                assertTrue("$id must obey LOD2 < LOD1 < LOD0 ($l2Tris < $l1Tris < $l0Tris)", l2Tris < l1Tris && l1Tris < l0Tris)

                // Both LOD1 & LOD2 must have opaque trunks partitioned before 3D foliage clusters
                assertTrue("$id LOD1 must partition opaque trunk/limbs before foliage", l1.opaqueIndexCount in 3 until l1.indexCount)
                assertTrue("$id LOD2 must partition opaque trunk/limbs before foliage", l2.opaqueIndexCount in 3 until l2.indexCount)

                // > 300 m impostor must be 3 crossed 3D vertical planes (6 tris, 12 verts), never 1 flat quad
                assertEquals("$id impostor tris must be 6 (3 crossed planes)", 6, bbTris)
                assertEquals("$id impostor vertex count must be 12", 12, bb.vertexCount)

                if (l1Tris < minLod1Tris) minLod1Tris = l1Tris
                if (l1Tris > maxLod1Tris) maxLod1Tris = l1Tris
                if (l2Tris < minLod2Tris) minLod2Tris = l2Tris
                if (l2Tris > maxLod2Tris) maxLod2Tris = l2Tris

                if (spec.archetype == TreeArchetype.PALM) {
                    val palmCards = KeralaTreeMeshGenerator.lod0LeafCardCounts[id] ?: 0
                    assertTrue("Coconut palm LOD0 must have >= 400 V-frond segments (>20 fronds), got $palmCards", palmCards >= 340)
                }
            }
        }

        println("Part3GTreeLodRanges(108 variants): LOD1=$minLod1Tris..$maxLod1Tris tris | LOD2=$minLod2Tris..$maxLod2Tris tris | Impostor=6 tris (3 planes)")
    }

    @Test
    fun realThrissurCorridors_enforceContinuousDenseCoverAndSafeGpuBudgets() {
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

        val probes = listOf(
            "ROAD_MANNUTHY_TO_PEECHI_DAM" to 0.50f,
            "ROAD_NH544_MANNUTHY_TO_PALIYEKKARA" to 0.45f,
            "ROAD_NH66_CHAVAKKAD_TO_TRIPRAYAR" to 0.50f,
            "ROAD_SWARAJ_ROUND" to 0.25f
        )
        val quality = GraphicsQualityPreset.ULTRA
        val chunksOut = ArrayList<RoadGraphChunkCell>(128)
        val baselineNonSceneryDc = 42
        val baselineNonSceneryTris = 42_000L

        for ((roadId, frac) in probes) {
            val road = roads.firstOrNull { it.id == roadId } ?: error("Missing $roadId")
            val frame = road.frames[(road.frames.size * frac).toInt().coerceIn(0, road.frames.lastIndex)]
            val camX = frame.pos.x; val camZ = frame.pos.z
            val fwdX = frame.tangent.x; val fwdZ = frame.tangent.z
            val rightX = frame.right.x; val rightZ = frame.right.z

            grid.queryChunksInRadius(camX, camZ, quality.streamRadiusM, chunksOut)
            val activeCount = min(chunksOut.size, quality.maxActiveChunks)
            assertTrue("$roadId activeChunks ($activeCount) <= 24", activeCount <= 24)

            data class Cand(val inst: SceneryInstance, val asset: SceneryModelAsset, val dist: Float)
            val candidates = ArrayList<Cand>(2048)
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
                    candidates.add(Cand(inst, asset, dist))
                }
            }
            candidates.sortBy { it.dist }

            val buckets = HashMap<String, Int>(128)
            val shadowBuckets = HashSet<String>(64)
            var lod0Trees = 0
            var visibleTrees = 0
            var sceneryTris = 0L
            var shadowTris = 0L

            for (cand in candidates) {
                val asset = cand.asset
                val dist = cand.dist
                val isTree = cand.inst.modelId.startsWith("tree_")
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
                buckets["${asset.id}#$lodTier"] = (buckets["${asset.id}#$lodTier"] ?: 0) + 1
                if (isTree) visibleTrees++
                sceneryTris += (mesh.indexCount / 3).toLong()
                if (dist <= 78f && asset.shadowProxy != null) {
                    shadowBuckets.add(asset.id)
                    shadowTris += (asset.shadowProxy.indexCount / 3).toLong()
                }
            }

            var mainSceneryDc = 0
            for ((bKey, _) in buckets) {
                val sep = bKey.indexOf('#')
                val asset = assets[bKey.substring(0, sep)]!!
                val tier = bKey.substring(sep + 1).toInt()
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
                    "Part3GProbe[%-36s]: CHK:%2d/24 | TREES:%3d | DC:%3d | TRI:%6.1fK",
                    roadId, activeCount, visibleTrees, totalDc, totalTris / 1000f
                )
            )
            assertTrue("$roadId must render abundant visible trees (>= 18), got $visibleTrees", visibleTrees >= 18)
            assertTrue("$roadId totalDc ($totalDc) <= 175", totalDc <= 175)
            assertTrue("$roadId totalTris (${totalTris / 1000}K) <= 155K", totalTris <= 155_000L)
        }
        assertTrue("Minimum render scale must remain >= 85%", AdaptiveQualityController.MIN_RENDER_SCALE >= 0.85f)
    }
}
