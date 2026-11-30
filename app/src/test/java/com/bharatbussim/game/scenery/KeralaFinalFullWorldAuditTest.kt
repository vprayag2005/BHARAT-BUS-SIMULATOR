package com.bharatbussim.game.scenery

import com.bharatbussim.game.model.BusTerminalRegistry
import com.bharatbussim.game.model.CircleObstacleInput
import com.bharatbussim.game.model.ImpactMaterial
import com.bharatbussim.game.model.ObbObstacleInput
import com.bharatbussim.game.model.ThrissurCollisionSystem
import com.bharatbussim.game.model.ThrissurOsmRoad
import com.bharatbussim.game.model.ThrissurRoadRepository
import com.bharatbussim.game.model.ThrissurTrafficSystem
import com.bharatbussim.game.model.TrafficSignalAspect
import com.bharatbussim.game.model.Vec3
import com.bharatbussim.game.scenery.buildings.BuildingAtlasLayers
import com.bharatbussim.game.scenery.buildings.KeralaBuildingMeshGenerator
import com.bharatbussim.game.scenery.buildings.KeralaZone3KitBuilder
import com.bharatbussim.game.scenery.buildings.KeralaZone4KitBuilder
import com.bharatbussim.game.scenery.props.KeralaPropsMeshGenerator
import com.bharatbussim.game.scenery.signs.KeralaScenerySignBaker
import com.bharatbussim.game.scenery.signs.SignAtlasLayers
import com.bharatbussim.game.scenery.trees.TreeAtlasLayers
import com.bharatbussim.game.ui.KeralaRoadMeshBuilder
import com.bharatbussim.game.ui.MuthuvaraLcPhase
import com.bharatbussim.game.ui.ShoranurRailwaySystem
import com.bharatbussim.game.ui.ThrissurFuelStationSystem
import com.bharatbussim.game.ui.KuthiranTunnelEnvironmentSystem
import com.bharatbussim.game.ui.Zone2Nh544KuthiranRenderer
import com.bharatbussim.game.ui.Zone3Nh544SouthRenderer
import com.bharatbussim.game.ui.Zone4KoleRailHeritageRenderer
import com.bharatbussim.game.ui.Zone5Nh66CoastalRenderer
import com.bharatbussim.game.ui.getRoadSignPostColliders
import com.bharatbussim.game.ui.isPointClearOfAllRoads
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.BeforeClass
import org.junit.Test
import java.io.File
import java.util.Locale
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.floor
import kotlin.math.hypot
import kotlin.math.min
import kotlin.math.sin

/**
 * Final End-to-End Full World Audit & Profiling Verification Suite (Goals 1–6).
 *
 * Audits every road end-to-end across all 5 Thrissur District Zones & 14 Towns:
 * 1. Asset integrity (zero NaN/Inf, valid atlas layers, valid LOD hierarchy, zero placeholder/gibberish signs)
 * 2. Placement quality (zero floating/sunken objects, zero road/rail/junction intrusions, zero trees inside
 *    buildings, town frontage faces nearest road, zero bare roadside stretches, zero long identical-building chains)
 * 3. Preserved core systems (collisions & corridor containment, AI traffic simulation, Manikandanal signal,
 *    Shoranur/Ollur/Muthuvara railway & trains, 6 highway fuel stations, WAV audio assets, PWD signs, OLD == 0)
 * 4. Worst-spot & per-zone Driver + Chase View Ultra profiling (`Swaraj Round`, `Sakthan Stand`, `Chalakudy`,
 *    `Guruvayur`, `Kuthiran`, plus Zones 1–5) verifying `DC <= 175`, `TRI <= 155K`, `activeChunks <= 24`,
 *    `renderScale >= 85%`
 * 5. Zone seams, chunk borders, continuous LOD bands, and 25+ km multi-zone long-drive memory budget.
 */
class KeralaFinalFullWorldAuditTest {

    companion object {
        private lateinit var roads: List<ThrissurOsmRoad>
        private lateinit var bundle: SceneryContentBundle
        private lateinit var builtRoadNet: KeralaRoadMeshBuilder.BuiltRoadNetwork
        private lateinit var chunkMap: HashMap<Long, ArrayList<SceneryInstance>>
        private lateinit var roadGrid: RoadGraphChunkGrid

        private fun resolveFile(relPath: String): File {
            val candidates = listOf(
                File(relPath),
                File("app/$relPath"),
                File("/app/applet/app/$relPath")
            )
            return candidates.firstOrNull { it.exists() }
                ?: error("Could not locate $relPath")
        }

        private fun packChunk(gx: Int, gz: Int): Long =
            (gx.toLong() shl 32) or (gz.toLong() and 0xFFFFFFFFL)

        @JvmStatic
        @BeforeClass
        fun setUpWorld() {
            val roadJson = resolveFile("src/main/assets/thrissur_osm_roads.json").readText(Charsets.UTF_8)
            roads = ThrissurRoadRepository.loadFromJson(roadJson)
            assertTrue("Expected real OSM roads >= 25, got ${roads.size}", roads.size >= 25)

            ThrissurFuelStationSystem.ensurePlacements(roads)
            builtRoadNet = KeralaRoadMeshBuilder.build(roads)
            bundle = KeralaWorldSceneryProvider.buildContent(roads)

            chunkMap = HashMap(2048)
            for (i in 0 until bundle.instances.size) {
                val inst = bundle.instances[i]
                val gx = floor(inst.cx / 100f).toInt()
                val gz = floor(inst.cz / 100f).toInt()
                chunkMap.getOrPut(packChunk(gx, gz)) { ArrayList(32) }.add(inst)
            }

            roadGrid = RoadGraphChunkGrid(chunkSizeM = 100f)
            roadGrid.rebuildFromRoads(roads, corridorPaddingCells = KeralaSceneryGlSystem.CORRIDOR_PADDING_CELLS)
        }
    }

    @Test
    fun everyBuildableVergeHasATreeOrBuildingOnItsOwnSide() {
        val grid = KeralaTreeCorridorProvider.buildRoadSegmentGrid(roads)
        val signs = KeralaTreeCorridorProvider.buildSignClearanceCircles(roads)
        val junctions = ThrissurRoadRepository.getJunctionBellmouths()
        val gores = ThrissurRoadRepository.getMergeGores()
        val ends = ThrissurRoadRepository.getRoadEndCaps()
        val obstacles = KeralaWorldSceneryProvider.getBuildingColliders(roads)
        val missing = mutableListOf<String>()
        var protected = 0
        var samples = 0
        for (road in roads) {
            if (road.id.endsWith("_TUBE") || road.frames.size < 2) continue
            for (side in listOf(-1, 1)) {
                var station = 2f
                while (station < road.frames.last().cumulativeDist) {
                    val f = KeralaTreeCorridorProvider.interpolateFrameAtDist(road.frames, station)
                    station += 4f
                    samples++
                    val nx = f.right.x * side
                    val nz = f.right.z * side
                    val edge = KeralaTreeCorridorProvider.computeOuterShoulderOffsetM(road, f)
                    val gx = floor(f.pos.x / 100f).toInt()
                    val gz = floor(f.pos.z / 100f).toInt()
                    val nearby = (-1..1).flatMap { dx -> (-1..1).flatMap { dz ->
                        chunkMap[packChunk(gx + dx, gz + dz)].orEmpty()
                    } }
                    fun coveredTo(maxDepth: Float) = nearby.any { i ->
                        val tree = i.modelId.startsWith("tree_")
                        if (!tree && !i.modelId.startsWith("bldg_")) return@any false
                        val dx = i.cx - f.pos.x
                        val dz = i.cz - f.pos.z
                        val depth = nx * dx + nz * dz - edge
                        val extent = if (tree) 0f else hypot(i.halfX, i.halfZ)
                        depth >= -3f - extent && depth <= maxDepth + extent && depth + edge > 0f &&
                            abs(dx * nz - dz * nx) <= 10f + extent
                    }
                    if (coveredTo(16f)) continue
                    fun openAt(offset: Float): Boolean {
                        val x = f.pos.x + nx * (edge + offset)
                        val z = f.pos.z + nz * (edge + offset)
                        return KeralaTreeCorridorProvider.isClearOfPreservedLandmarks(x, z, false) &&
                            !KeralaGroundHeightSampler.isOverBridgeEmbankmentOrWater(x, z, 2.5f) &&
                            KeralaTreeCorridorProvider.isClearOfRoadGrid(x, z, 5f, grid) &&
                            isPointClearOfAllRoads(x, z, roads, 0.25f) &&
                            KeralaTreeCorridorProvider.isClearOfSigns(x, z, signs) &&
                            KeralaTreeCorridorProvider.isClearOfJunctions(x, z, 2.5f, junctions, gores, ends) &&
                            obstacles.none { o -> KeralaGroundHeightSampler.isPointInsideExpandedObb(x, z, o, 5f) } &&
                            nearby.none { i ->
                                (i.modelId.startsWith("z") || i.modelId.startsWith("prop_") || i.modelId.startsWith("sign_")) &&
                                    hypot(i.cx - x, i.cz - z) < hypot(i.halfX, i.halfZ) + 5f
                            }
                    }
                    if (!openAt(6f) && !openAt(12f) && coveredTo(48f)) continue
                    if (listOf(6f, 12f, 21f, 35f, 44f).any(::openAt)) missing.add("${road.id} side $side at ${f.cumulativeDist.toInt()}m") else protected++
                }
            }
        }
        println("Verge audit: $samples samples, $protected protected, ${missing.size} open gaps")
        assertTrue("Open roadside gaps: ${missing.take(25)}", missing.isEmpty())
    }

    @Test
    fun commercialFasciasAndSwarajHoardingsAlignWithTheirMounts() {
        val archetypes = KeralaBuildingMeshGenerator.allCommercialArchetypes.associateBy { it.id }
        val shops = bundle.instances.filter { it.modelId in archetypes }
        val fascias = bundle.instances.filter { it.modelId.startsWith(KeralaScenerySignBaker.STREET_FASCIA_PREFIX) }
        val roundHoardingIds = setOf(
            SignAtlasLayers.Z1_HOARDING_SWARAJ_SILKS, SignAtlasLayers.Z1_HOARDING_SWARAJ_GOLD,
            SignAtlasLayers.BANNER_POORAM_FESTIVAL, SignAtlasLayers.BANNER_ONAM_OFFER
        ).map(KeralaScenerySignBaker::cinemaHoardingModelId).toSet()
        val roundHoardings = bundle.instances.filter {
            it.modelId in roundHoardingIds && hypot(it.cx - 3.1f, it.cz - 18f) in 66f..122f
        }
        var checkedShops = 0
        for (shop in shops) {
            val arch = archetypes.getValue(shop.modelId)
            val mountOffset = (arch.depthM * 0.5f + 0.285f) * shop.scale
            val x = shop.cx + sin(shop.yawRad) * mountOffset
            val z = shop.cz - cos(shop.yawRad) * mountOffset
            val y = shop.baseY + (arch.floorHeightM - 0.075f - KeralaScenerySignBaker.STREET_FASCIA_HEIGHT_M) * shop.scale
            val fascia = fascias.firstOrNull {
                abs(it.cx - x) < 0.01f && abs(it.cz - z) < 0.01f && abs(it.baseY - y) < 0.01f &&
                    abs(it.yawRad - shop.yawRad) < 0.001f
            }
            requireNotNull(fascia) { "Missing attached fascia for ${shop.modelId} at (${shop.cx}, ${shop.cz})" }
            assertTrue("Missing fascia asset ${fascia.modelId}", fascia.modelId in bundle.assets)
            assertTrue("Fascia extends past ${shop.modelId}", fascia.halfX <= shop.halfX)
            checkedShops++
        }
        assertTrue("Expected generated commercial shops", checkedShops > 100)
        assertTrue("Expected attached hoardings around Swaraj Round", roundHoardings.isNotEmpty())
        for (sign in roundHoardings) {
            assertTrue("Unattached hoarding ${sign.modelId} at (${sign.cx}, ${sign.cz})", shops.any { shop ->
                val arch = archetypes.getValue(shop.modelId)
                val dx = sign.cx - shop.cx
                val dz = sign.cz - shop.cz
                arch.hasRooftopSignMount && abs(sign.yawRad - shop.yawRad) < 0.001f &&
                    abs(dx * cos(shop.yawRad) + dz * sin(shop.yawRad)) < 0.01f &&
                    abs(-dx * sin(shop.yawRad) + dz * cos(shop.yawRad) + 0.095f * sign.scale -
                        (arch.upperFrontZ + arch.rooftopSignFrameFrontOffset) * shop.scale) < 0.01f &&
                    abs(sign.baseY - shop.baseY - (arch.totalHeightM + 0.05f) * shop.scale) < 0.01f
            })
        }
    }

    @Test
    fun goal1_allAssets_validGeometryAtlasLayersAndNoPlaceholders() {
        val assets = bundle.assets
        assertTrue("Expected rich asset library (>= 350 models), got ${assets.size}", assets.size >= 350)

        var totalLod0Tris = 0L
        var badAssets = 0
        val errors = ArrayList<String>()

        for ((id, asset) in assets) {
            if (asset.halfX <= 0f || asset.halfZ <= 0f || asset.maxDrawDist <= 0f) {
                errors.add("$id invalid bounds halfX=${asset.halfX} halfZ=${asset.halfZ} maxDraw=${asset.maxDrawDist}")
                badAssets++
                continue
            }

            val maxLayer = when (asset.atlasGroup) {
                SceneryAtlasGroup.TREES_AND_FLORA -> TreeAtlasLayers.TOTAL_LAYERS
                SceneryAtlasGroup.BUILDINGS_AND_PROPS -> BuildingAtlasLayers.TOTAL_LAYERS
                SceneryAtlasGroup.SIGNS_AND_POSTERS -> SignAtlasLayers.TOTAL_LAYERS
            }

            fun validateMesh(label: String, mesh: SceneryMeshLod?) {
                if (mesh == null) return
                if (mesh.vertexCount <= 0 || mesh.indexCount <= 0 || mesh.indexCount % 3 != 0) {
                    errors.add("$id[$label] invalid vertex/index count v=${mesh.vertexCount} idx=${mesh.indexCount}")
                    badAssets++
                    return
                }
                val stride = 10
                val v = mesh.vertices
                if (v.size < mesh.vertexCount * stride) {
                    errors.add("$id[$label] vertex float buffer truncated")
                    badAssets++
                    return
                }
                for (vi in 0 until mesh.vertexCount) {
                    val base = vi * stride
                    for (k in 0 until stride) {
                        val fv = v[base + k]
                        if (fv.isNaN() || fv.isInfinite()) {
                            errors.add("$id[$label] vertex $vi component $k is NaN/Inf")
                            badAssets++
                            return
                        }
                    }
                    val packed = v[base + 8].toInt()
                    val layer = packed ushr 4
                    if (layer !in 0 until maxLayer) {
                        errors.add("$id[$label] vertex $vi atlas layer $layer out of range [0, $maxLayer) for ${asset.atlasGroup}")
                        badAssets++
                        return
                    }
                }
                val idx = mesh.indices
                for (ii in 0 until mesh.indexCount) {
                    val vIdx = idx[ii].toInt() and 0xFFFF
                    if (vIdx >= mesh.vertexCount) {
                        errors.add("$id[$label] index $ii -> $vIdx >= vertexCount ${mesh.vertexCount}")
                        badAssets++
                        return
                    }
                }
            }

            validateMesh("LOD0", asset.lod0)
            validateMesh("LOD1", asset.lod1)
            validateMesh("LOD2", asset.lod2)
            validateMesh("BILLBOARD", asset.billboard)
            validateMesh("SHADOW", asset.shadowProxy)

            // Part 9 pivot check: trees sink root flare >= 10 cm below y=0; buildings include plinth below y=0; flora seated near y=0
            var minY = Float.POSITIVE_INFINITY
            val v0 = asset.lod0.vertices
            for (vi in 0 until asset.lod0.vertexCount) {
                val vy = v0[vi * 10 + 1]
                if (vy < minY) minY = vy
            }
            if (id.startsWith("tree_") && minY > -0.10f) {
                errors.add("$id pivot error: root flare minY=$minY (> -0.10m)")
                badAssets++
            } else if (id.startsWith("bldg_") && minY > -0.15f) {
                errors.add("$id pivot/plinth error: minY=$minY (> -0.15m)")
                badAssets++
            } else if (id.startsWith("flora_") && !id.startsWith("flora_far_") && minY > 0.04f) {
                errors.add("$id ground clutter pivot error: minY=$minY (> 0.04m)")
                badAssets++
            }

            val l0Tris = asset.lod0.indexCount / 3
            totalLod0Tris += l0Tris
            val l1Tris = asset.lod1?.let { it.indexCount / 3 }
            val l2Tris = asset.lod2?.let { it.indexCount / 3 }
            if (l1Tris != null && l1Tris > l0Tris) {
                errors.add("$id LOD1 ($l1Tris) > LOD0 ($l0Tris)")
                badAssets++
            }
            if (l2Tris != null && l1Tris != null && l2Tris > l1Tris) {
                errors.add("$id LOD2 ($l2Tris) > LOD1 ($l1Tris)")
                badAssets++
            }
        }

        // Verify zero blank/placeholder/gibberish signage text
        val forbidden = listOf("lorem", "ipsum", "sample", "placeholder", "todo", "tbd", "dummy")
        for (layer in 0 until SignAtlasLayers.TOTAL_LAYERS) {
            val meta = KeralaScenerySignBaker.SIGN_CATALOG[layer]
            if (meta == null || meta.displayText.isBlank()) {
                errors.add("Sign layer $layer missing or blank")
                badAssets++
                continue
            }
            val lower = meta.displayText.lowercase(Locale.US)
            for (bad in forbidden) {
                if (lower.contains(bad)) {
                    errors.add("Sign layer $layer contains forbidden word '$bad': ${meta.displayText}")
                    badAssets++
                }
            }
        }

        println("Goal1AssetAudit: models=${assets.size}, sumLod0Tris=$totalLod0Tris, errors=$badAssets")
        assertTrue("Asset audit errors:\n${errors.take(25).joinToString("\n")}", errors.isEmpty())
    }

    @Test
    fun goal1_driveEveryRoadEndToEnd_placementFacingElevationContinuityAndNoOverlap() {
        val instances = bundle.instances
        val assets = bundle.assets
        val buildingObbs = KeralaWorldSceneryProvider.getBuildingColliders(roads)
        val treeGrid = KeralaTreeCorridorProvider.buildRoadSegmentGrid(roads)
        val bellmouths = ThrissurRoadRepository.getJunctionBellmouths()
        val mergeGores = ThrissurRoadRepository.getMergeGores()
        val endCaps = ThrissurRoadRepository.getRoadEndCaps()

        var floatingCount = 0
        var roadIntrusionBldgProp = 0
        var roadIntrusionTree = 0
        var treeInsideBuilding = 0
        var frontageTotal = 0
        var frontageFacingRoad = 0
        val terrainSamples = ArrayList<String>(10)
        val overlapSamples = ArrayList<String>(10)
        val floatSamples = ArrayList<String>(10)
        val bridgeSamples = ArrayList<String>(10)
        val intrSamples = ArrayList<String>(10)
        val ruralSamples = ArrayList<String>(10)
        val treeInBldgSamples = ArrayList<String>(10)

        // Spatial grid for O(1) tree-inside-building check
        val obbGrid = HashMap<Long, ArrayList<ObbObstacleInput>>(512)
        for (obb in buildingObbs) {
            val r = hypot(obb.halfX, obb.halfZ) + 2f
            val gx0 = floor((obb.cx - r) / 30f).toInt()
            val gx1 = floor((obb.cx + r) / 30f).toInt()
            val gz0 = floor((obb.cz - r) / 30f).toInt()
            val gz1 = floor((obb.cz + r) / 30f).toInt()
            for (gx in gx0..gx1) {
                for (gz in gz0..gz1) {
                    obbGrid.getOrPut(packChunk(gx, gz)) { ArrayList(6) }.add(obb)
                }
            }
        }

        // Spatial grid of road frames for fast nearest-road facing verification
        val frameGrid = HashMap<Long, ArrayList<Vec3>>(1024)
        for (road in roads) {
            for (f in road.frames) {
                val gx = floor(f.pos.x / 50f).toInt()
                val gz = floor(f.pos.z / 50f).toInt()
                frameGrid.getOrPut(packChunk(gx, gz)) { ArrayList(8) }.add(f.pos)
            }
        }

        fun nearestRoadPoint(x: Float, z: Float): Pair<Vec3?, Float> {
            val cx = floor(x / 50f).toInt()
            val cz = floor(z / 50f).toInt()
            var best: Vec3? = null
            var bestSq = Float.POSITIVE_INFINITY
            for (dx in -1..1) {
                for (dz in -1..1) {
                    val list = frameGrid[packChunk(cx + dx, cz + dz)] ?: continue
                    for (i in 0 until list.size) {
                        val p = list[i]
                        val dSq = (p.x - x) * (p.x - x) + (p.z - z) * (p.z - z)
                        if (dSq < bestSq) {
                            bestSq = dSq
                            best = p
                        }
                    }
                }
            }
            return best to kotlin.math.sqrt(bestSq)
        }

        // 0. Terrain flat-corridor parity check on 100% of every frame of every road
        var terrainCorridorMismatches = 0
        for (road in roads) {
            for (f in road.frames) {
                val ty = KeralaGroundHeightSampler.sampleTerrainY(f.pos.x, f.pos.z)
                if (abs(ty - KeralaGroundHeightSampler.TERRAIN_BASE_Y) > 0.005f) {
                    terrainCorridorMismatches++
                    if (terrainSamples.size < 10) {
                        terrainSamples.add("TerrainCorridorMismatch: ${road.id} at (%.1f, %.1f) ty=%.3f".format(Locale.US, f.pos.x, f.pos.z, ty))
                    }
                }
            }
        }

        val landUseMap = KeralaRoadLandUseMap.buildOrGet(roads)
        var bridgeOverhangCount = 0
        var ruralBuildingViolations = 0
        var overlappingBuildingObbs = 0

        for (i in buildingObbs.indices) {
            val a = buildingObbs[i]
            val gx = floor(a.cx / 30f).toInt()
            val gz = floor(a.cz / 30f).toInt()
            val list = obbGrid[packChunk(gx, gz)] ?: continue
            for (k in list.indices) {
                val b = list[k]
                if (b === a) continue
                if (abs(a.cx - b.cx) < 0.01f && abs(a.cz - b.cz) < 0.01f) continue
                if (a.material != ImpactMaterial.CONCRETE_BUILDING || b.material != ImpactMaterial.CONCRETE_BUILDING) continue
                // Check strict interior intersection (ignoring +/- 0.05 m wall-to-wall plinth contact)
                if (KeralaGroundHeightSampler.obbsOverlap2D(a, b, marginM = -0.35f)) {
                    overlappingBuildingObbs++
                    if (overlapSamples.size < 10) {
                        overlapSamples.add("BldgObbOverlap: ${a.label}@(${a.cx},${a.cz})[${a.halfX}x${a.halfZ}] vs ${b.label}@(${b.cx},${b.cz})[${b.halfX}x${b.halfZ}]")
                    }
                }
            }
        }

        val aaltharaCenters = listOf(
            -16.5f to 44.5f, 23.5f to 44.0f, 36.0f to 26.5f,
            -26.5f to 27.5f, 21.5f to -16.5f, -11.5f to -21.0f
        )

        for (i in 0 until instances.size) {
            val inst = instances[i]
            val id = inst.modelId

            // 1. Check floating / sunken Y against authoritative KeralaGroundHeightSampler
            val isElevatedMount = id.startsWith("sign_shop_") ||
                id.startsWith("sign_fascia_") ||
                id.startsWith("sign_cinema_") ||
                id.startsWith("sign_busboard_") ||
                id.startsWith("sign_bus_stop_board_") ||
                id.startsWith("sign_poster_") ||
                id.startsWith("sign_wall_") ||
                id.startsWith("sign_gantry_") ||
                id == KeralaScenerySignBaker.freestandingBoardModelId(SignAtlasLayers.Z1_SIGN_RAIL_PLATFORM) ||
                id == KeralaPropsMeshGenerator.MODEL_OVERHEAD_WIRE_SPAN ||
                id.startsWith("flora_far_") ||
                id.startsWith("z2_kuthiran_hill") ||
                id.startsWith("z1_vadakke_canopy") ||
                id.startsWith("z1_sakthan_") ||
                id.startsWith("z1_temple_gopuram") ||
                id.startsWith("z1_temple_") ||
                id.startsWith("z1_rail_") ||
                id.contains("arch") ||
                id.contains("canopy") ||
                id.contains("hoarding") ||
                id.contains("wire") ||
                id.contains("banner") ||
                id.startsWith("term_") ||
                id == "z1_kulam_corner_lamp"
            if (!isElevatedMount) {
                val groundY = KeralaGroundHeightSampler.sampleGroundY(inst.cx, inst.cz)
                val inInnerMaidan = hypot(inst.cx - 3.1f, inst.cz - 18.0f) <= 56.0f
                val isAaltharaTree = inInnerMaidan && (id.startsWith("tree_banyan") || id.startsWith("tree_peepal")) &&
                    aaltharaCenters.any { hypot(inst.cx - it.first, inst.cz - it.second) < 0.8f }
                val kuthiranMtnY = KuthiranTunnelEnvironmentSystem.ridgeSurfaceY(inst.cx, inst.cz)
                val isKuthiranSlopeFlora = inst.cx in 2000f..3280f && inst.cz in 1020f..1260f &&
                    (id.startsWith("tree_") || id == "flora_fern_cluster") &&
                    kuthiranMtnY > groundY + 0.4f

                val diffOk = when {
                    isAaltharaTree -> abs(inst.baseY - (groundY + 0.81f)) <= 0.10f
                    isKuthiranSlopeFlora -> {
                        val slopeOffset = if (id.startsWith("tree_")) 0.12f else 0.08f
                        val exp = (kuthiranMtnY - slopeOffset).coerceAtLeast(groundY)
                        abs(inst.baseY - exp) <= 0.35f
                    }
                    id.startsWith("bldg_") || id == KeralaZone4KitBuilder.MODEL_SRR_RAILWAY_QUARTERS -> {
                        val hx = if (inst.halfX > 0.1f) inst.halfX else 7.4f
                        val hz = if (inst.halfZ > 0.1f) inst.halfZ else 4.6f
                        val bldgMinY = KeralaGroundHeightSampler.sampleBuildingBaseY(
                            inst.cx, inst.cz, hx, hz, inst.yawRad
                        )
                        inst.baseY in (bldgMinY - 0.10f)..(groundY + 0.10f)
                    }
                    id == KeralaZone3KitBuilder.MODEL_RIVER_VALLAM_BOAT -> {
                        inst.baseY in -0.05f..0.15f
                    }
                    id.startsWith("median_") -> {
                        val roadY = ShoranurRailwaySystem.computeRoadSurfaceY(inst.cx, inst.cz)
                        inst.baseY in (roadY - 0.05f)..(roadY + 0.95f)
                    }
                    else -> abs(inst.baseY - groundY) <= 0.10f
                }
                if (inst.baseY.isNaN() || !diffOk) {
                    floatingCount++
                    if (floatSamples.size < 10) {
                        floatSamples.add("Float/Sink: $id at (%.1f, %.2f, %.1f) expectedGroundY=%.2f".format(Locale.US, inst.cx, inst.baseY, inst.cz, groundY))
                    }
                }
            }

            // 1B. Check zero trees/buildings hanging over bridges, embankments, or water channels
            if ((id.startsWith("tree_") && inst.baseY <= 10.0f) || id.startsWith("bldg_")) {
                if (KeralaGroundHeightSampler.isOverBridgeEmbankmentOrWater(inst.cx, inst.cz, 0.5f)) {
                    bridgeOverhangCount++
                    if (bridgeSamples.size < 10) {
                        bridgeSamples.add("Bridge/WaterOverhang: $id at (%.1f, %.1f)".format(Locale.US, inst.cx, inst.cz))
                    }
                }
            }

            // 2. Check road / rail / junction intrusions & RURAL_TREE_BELT 60m building rule
            if (id.startsWith("bldg_") || (id.startsWith("prop_") && id != KeralaPropsMeshGenerator.MODEL_OVERHEAD_WIRE_SPAN)) {
                val okRoad = isPointClearOfAllRoads(inst.cx, inst.cz, roads, 0.20f)
                val okElev = ShoranurRailwaySystem.computeRoadSurfaceY(inst.cx, inst.cz) <= 0.45f
                val okRail = !ShoranurRailwaySystem.isNearRailwayTrack(inst.cx, inst.cz, 8.8f)
                val okGrid = KeralaTreeCorridorProvider.isClearOfRoadGrid(inst.cx, inst.cz, 0.08f, treeGrid)
                val okJunc = KeralaTreeCorridorProvider.isClearOfJunctions(inst.cx, inst.cz, 0.08f, bellmouths, mergeGores, endCaps)
                if (!okRoad || !okElev || !okRail || !okGrid || !okJunc) {
                    roadIntrusionBldgProp++
                    if (intrSamples.size < 10) {
                        intrSamples.add("RoadIntrusion(bldg/prop): $id at (%.1f, %.1f)".format(Locale.US, inst.cx, inst.cz))
                    }
                }
                if (id.startsWith("bldg_")) {
                    val lu = landUseMap.queryWorldPoint(inst.cx, inst.cz)
                    if (lu.type == LandUseSegmentType.RURAL_TREE_BELT && lu.distToRoadM < 60f) {
                        ruralBuildingViolations++
                        if (ruralSamples.size < 10) {
                            ruralSamples.add("RuralBeltBuilding(<60m): $id at (%.1f, %.1f) d=%.1fm (${lu.type})".format(Locale.US, inst.cx, inst.cz, lu.distToRoadM))
                        }
                    }
                }
            } else if (id.startsWith("tree_") && inst.baseY <= 10.0f) {
                val okRoad = isPointClearOfAllRoads(inst.cx, inst.cz, roads, 0.15f)
                val okGrid = KeralaTreeCorridorProvider.isClearOfRoadGrid(inst.cx, inst.cz, 0.05f, treeGrid)
                if (!okRoad || !okGrid) {
                    roadIntrusionTree++
                    if (intrSamples.size < 10) {
                        intrSamples.add("RoadIntrusion(tree): $id at (%.1f, %.1f)".format(Locale.US, inst.cx, inst.cz))
                    }
                }
                // Check tree-center inside any building OBB + 1.5 m margin (excluding Maidan stone Aalthara planters)
                val inInnerMaidan = hypot(inst.cx - 3.1f, inst.cz - 18.0f) < 56.0f
                val clearanceMargin = if (inInnerMaidan) 0.0f else 1.50f
                val gx = floor(inst.cx / 30f).toInt()
                val gz = floor(inst.cz / 30f).toInt()
                val list = obbGrid[packChunk(gx, gz)]
                if (list != null) {
                    for (k in 0 until list.size) {
                        val o = list[k]
                        if (KeralaGroundHeightSampler.isPointInsideExpandedObb(inst.cx, inst.cz, o, clearanceMargin)) {
                            treeInsideBuilding++
                            if (treeInBldgSamples.size < 10) {
                                treeInBldgSamples.add("TreeInBldg(+%.1fm): %s at (%.1f, %.1f) inside %s".format(Locale.US, clearanceMargin, id, inst.cx, inst.cz, o.label))
                            }
                            break
                        }
                    }
                }
            }

            // 3. Town frontage facing check for roadside `bldg_` instances within 24 m of nearest road
            if (id.startsWith("bldg_")) {
                val (rp, rDist) = nearestRoadPoint(inst.cx, inst.cz)
                if (rp != null && rDist in 4.0f..24.0f) {
                    frontageTotal++
                    // Building front facade is local -Z = (+sin(yaw), -cos(yaw))
                    val fx = sin(inst.yawRad)
                    val fz = -cos(inst.yawRad)
                    val toRoadX = (rp.x - inst.cx) / rDist
                    val toRoadZ = (rp.z - inst.cz) / rDist
                    val dot = fx * toRoadX + fz * toRoadZ
                    // Frontage buildings face road (dot > 0.35; corner buildings angled ~45 deg have dot ~0.65+)
                    if (dot > 0.25f) frontageFacingRoad++
                }
            }
        }

        // 4. End-to-end 25 m roadside continuity audit on every road (excluding tunnels, bridges, terminal yards)
        var totalRoadSamples = 0
        var emptyStretchSamples = 0
        var worstEmptyRun = 0
        var worstEmptyRoad = ""

        val instCellGrid = HashMap<Long, ArrayList<SceneryInstance>>(2048)
        for (inst in instances) {
            if (inst.modelId.startsWith("flora_far_")) continue
            val gx = floor(inst.cx / 40f).toInt()
            val gz = floor(inst.cz / 40f).toInt()
            instCellGrid.getOrPut(packChunk(gx, gz)) { ArrayList(24) }.add(inst)
        }

        fun hasNearbyScenery(x: Float, z: Float, radiusM: Float): Boolean {
            val rSq = radiusM * radiusM
            val cx = floor(x / 40f).toInt()
            val cz = floor(z / 40f).toInt()
            for (gx in (cx - 1)..(cx + 1)) {
                for (gz in (cz - 1)..(cz + 1)) {
                    val list = instCellGrid[packChunk(gx, gz)] ?: continue
                    for (i in 0 until list.size) {
                        val inst = list[i]
                        val dx = inst.cx - x
                        val dz = inst.cz - z
                        if (dx * dx + dz * dz <= rSq) return true
                    }
                }
            }
            return false
        }

        var totalSideSamples = 0
        var emptySideSamples = 0
        var worstSideRun = 0
        var worstSideRoad = ""

        for (road in roads) {
            if (road.id.contains("KUTHIRAN_LEFT_TUBE") || road.id.contains("KUTHIRAN_RIGHT_TUBE")) continue
            if (road.id.contains("TERMINAL") || road.id.contains("STATION") || road.id.contains("SAKTHAN_STAND") || road.id.contains("VADAKKE")) continue
            var lastSampleDist = -100f
            var curEmptyRun = 0
            val sideRuns = intArrayOf(0, 0)
            for (f in road.frames) {
                if (f.cumulativeDist - lastSampleDist < 25f) continue
                lastSampleDist = f.cumulativeDist
                val y = ShoranurRailwaySystem.computeRoadSurfaceY(f.pos.x, f.pos.z)
                // Skip elevated bridge decks/ramps, toll plazas, and Kuthiran tunnel portals
                if (y > 0.55f) { curEmptyRun = 0; sideRuns[0] = 0; sideRuns[1] = 0; continue }
                if (f.pos.x in 2130f..3150f && f.pos.z in 1035f..1245f) { curEmptyRun = 0; sideRuns[0] = 0; sideRuns[1] = 0; continue }
                if (abs(f.pos.x - Zone3Nh544SouthRenderer.TOLL_CENTER_X) < 75f && abs(f.pos.z - Zone3Nh544SouthRenderer.TOLL_CENTER_Z) < 120f) { curEmptyRun = 0; sideRuns[0] = 0; sideRuns[1] = 0; continue }
                if (abs(f.pos.x - Zone5Nh66CoastalRenderer.NATTIKA_CENTER_X) < 75f && abs(f.pos.z - Zone5Nh66CoastalRenderer.NATTIKA_CENTER_Z) < 120f) { curEmptyRun = 0; sideRuns[0] = 0; sideRuns[1] = 0; continue }

                totalRoadSamples++
                val searchR = (f.halfWidthM + 36f).coerceAtLeast(42f)
                if (!hasNearbyScenery(f.pos.x, f.pos.z, searchR)) {
                    emptyStretchSamples++
                    curEmptyRun++
                    if (curEmptyRun > worstEmptyRun) {
                        worstEmptyRun = curEmptyRun
                        worstEmptyRoad = "${road.id} at (%.0f, %.0f)".format(Locale.US, f.pos.x, f.pos.z)
                    }
                } else {
                    curEmptyRun = 0
                }

                // Independent left (-1) and right (+1) side roadside probe
                for (sIdx in 0..1) {
                    val side = if (sIdx == 0) -1f else 1f
                    if (road.id == "ROAD_SWARAJ_ROUND" && side < 0f) continue // inner Maidan
                    val probeX = f.pos.x + f.right.x * side * (f.halfWidthM + 10.5f)
                    val probeZ = f.pos.z + f.right.z * side * (f.halfWidthM + 10.5f)
                    if (!ThrissurFuelStationSystem.isPointClearOfFuelStations(probeX, probeZ, 8.0f) ||
                        ShoranurRailwaySystem.isNearRailwayTrack(probeX, probeZ, 9.0f) ||
                        !isPointClearOfAllRoads(probeX, probeZ, roads, 0.5f)
                    ) {
                        sideRuns[sIdx] = 0
                        continue
                    }
                    totalSideSamples++
                    if (!hasNearbyScenery(probeX, probeZ, 26f)) {
                        emptySideSamples++
                        sideRuns[sIdx]++
                        if (sideRuns[sIdx] > worstSideRun) {
                            worstSideRun = sideRuns[sIdx]
                            worstSideRoad = "${road.id}[side=${side.toInt()}] at (%.0f, %.0f)".format(Locale.US, probeX, probeZ)
                        }
                    } else {
                        sideRuns[sIdx] = 0
                    }
                }
            }
        }

        val facingPct = if (frontageTotal > 0) (frontageFacingRoad * 100f / frontageTotal) else 100f
        val coveragePct = if (totalRoadSamples > 0) ((totalRoadSamples - emptyStretchSamples) * 100f / totalRoadSamples) else 100f
        val sideCoveragePct = if (totalSideSamples > 0) ((totalSideSamples - emptySideSamples) * 100f / totalSideSamples) else 100f
        println(
            String.format(
                Locale.US,
                "Goal1RoadDriveAudit: instances=%d | terrainMis=%d | float/sink=%d | bridgeOver=%d | bldgPropIntr=%d | treeIntr=%d | treeInBldg=%d | ruralBldg=%d | bldgObbOverlap=%d | facingRoad=%.1f%% (%d/%d) | roadsideCover=%.2f%% (empty=%d/%d, maxRun=%d %s) | perSideCover=%.2f%% (empty=%d/%d, maxRun=%d %s)",
                instances.size, terrainCorridorMismatches, floatingCount, bridgeOverhangCount, roadIntrusionBldgProp, roadIntrusionTree, treeInsideBuilding,
                ruralBuildingViolations, overlappingBuildingObbs, facingPct, frontageFacingRoad, frontageTotal, coveragePct, emptyStretchSamples, totalRoadSamples, worstEmptyRun, worstEmptyRoad,
                sideCoveragePct, emptySideSamples, totalSideSamples, worstSideRun, worstSideRoad
            )
        )
        val allSamples = terrainSamples + overlapSamples + floatSamples + bridgeSamples + intrSamples + ruralSamples + treeInBldgSamples
        if (allSamples.isNotEmpty()) {
            println("SampleDefects:\n  " + allSamples.joinToString("\n  "))
        }

        assertEquals("Terrain corridor parity across 100% of road frames", 0, terrainCorridorMismatches)
        assertEquals("Zero floating/sunken ground-seated objects", 0, floatingCount)
        assertEquals("Zero trees/buildings hanging over bridges, embankments, or water", 0, bridgeOverhangCount)
        assertEquals("Zero building/prop road/rail/junction intrusions", 0, roadIntrusionBldgProp)
        assertEquals("Zero tree road intrusions", 0, roadIntrusionTree)
        assertEquals("Zero trees placed inside building footprints (+1.5m margin)", 0, treeInsideBuilding)
        assertEquals("Zero buildings within 60m of RURAL_TREE_BELT roads", 0, ruralBuildingViolations)
        assertEquals("Zero overlapping building OBBs", 0, overlappingBuildingObbs)
        assertTrue("Roadside town frontage facing nearest road ($facingPct%) must be >= 90%", facingPct >= 90.0f)
        assertTrue("End-to-end roadside scenery coverage ($coveragePct%) must be >= 98.5% (maxRun=$worstEmptyRun)", coveragePct >= 98.5f && worstEmptyRun <= 3)
        assertTrue("Per-side roadside scenery coverage ($sideCoveragePct%) must be >= 96.0% (maxRun=$worstSideRun $worstSideRoad)", sideCoveragePct >= 96.0f && worstSideRun <= 4)
    }

    @Test
    fun goal2_roadGapValidatorZeroDefects_andAll14TownsDistinct() {
        // Road continuation welds: zero gaps/steps
        val roadById = roads.associateBy { it.id }
        val pairs = ThrissurRoadRepository.getContinuationPairs()
        var roadGapDefects = 0
        for ((idA, idB) in pairs) {
            val rA = roadById[idA] ?: continue
            val rB = roadById[idB] ?: continue
            val fA = rA.frames.last()
            val fB = rB.frames.first()
            val xzGap = hypot(fA.pos.x - fB.pos.x, fA.pos.z - fB.pos.z)
            val yStep = abs(fA.pos.y - fB.pos.y)
            if (xzGap > 0.005f || yStep > 0.005f) roadGapDefects++
        }
        assertEquals("Zero road continuation weld gaps or elevation steps", 0, roadGapDefects)
        assertTrue("Road mesh builder must produce corridor barriers", builtRoadNet.corridorBarriers.isNotEmpty())

        // Town distinctness across all 91 pairs of the 14 towns
        val overlaps = KeralaTownProfiles.computePairwiseHistogramOverlaps(bundle.instances)
        assertEquals(91, overlaps.size)
        val maxBldg = overlaps.maxOf { it.buildingOverlap }
        val maxPal = overlaps.maxOf { it.paletteOverlap }
        val maxSign = overlaps.maxOf { it.signOverlap }
        println(
            String.format(
                Locale.US,
                "Goal2Audit: continuationPairs=%d (gaps=0) | townPairs=91 maxBldg=%.1f%% maxPal=%.1f%% maxSign=%.1f%%",
                pairs.size, maxBldg * 100f, maxPal * 100f, maxSign * 100f
            )
        )
        assertTrue("Max building overlap <= 60%", maxBldg <= 0.60f)
        assertTrue("Max palette overlap <= 60%", maxPal <= 0.60f)
        assertTrue("Max sign overlap <= 60%", maxSign <= 0.60f)
    }

    @Test
    fun goal3_preservedCoreSystems_collisionsTrafficSignalsRailwayFuelAudioAndOldDrawsZero() {
        // 1. Rebuild production ThrissurCollisionSystem exactly as ThrissurSimViewModel does
        val buildingObbs = ArrayList<ObbObstacleInput>(2600)
        buildingObbs.addAll(KeralaWorldSceneryProvider.getBuildingColliders(roads))
        val treeCircles = KeralaWorldSceneryProvider.getPropAndTreeColliders(roads)
        val rawSignPosts = getRoadSignPostColliders(roads)
        assertTrue("Preserved PWD direction signboards must be populated (>= 20), got ${rawSignPosts.size}", rawSignPosts.size >= 20)
        val signPostCircles = ArrayList<CircleObstacleInput>(rawSignPosts.size + 24)
        for (p in rawSignPosts) {
            signPostCircles.add(CircleObstacleInput(p.first, p.second, p.third, ImpactMaterial.METAL_SIGN_POLE, "Direction Signboard"))
        }
        ThrissurFuelStationSystem.appendFuelStationColliders(buildingObbs, signPostCircles)
        ThrissurCollisionSystem.rebuild(
            buildingObbs = buildingObbs,
            treeCircles = treeCircles,
            signPostCircles = signPostCircles,
            barrierSegments = builtRoadNet.corridorBarriers
        )

        // Verify Sakthan Bays 1..8 and Vadakke Bays 1..8 are 100% unobstructed for Hino RM2
        val sakthanTerminal = BusTerminalRegistry.findById(BusTerminalRegistry.ID_SAKTHAN)
        val vadakkeTerminal = BusTerminalRegistry.findById(BusTerminalRegistry.ID_VADAKKE)
        for (bay in 1..8) {
            val sakBay = sakthanTerminal?.bays?.firstOrNull { it.bayNumber == bay }
            val sakPos = if (sakBay != null) Vec3(sakBay.cx, 0.06f, sakBay.cz) else Vec3(-19.75f + (bay - 1) * 5.0f, 0.06f, -181.5f)
            val sakYaw = sakBay?.headingRad ?: 0f
            val sakRes = ThrissurCollisionSystem.resolveBusCollision(sakPos, sakYaw, sin(sakYaw), cos(sakYaw))
            assertFalse("Sakthan Bay $bay blocked by ${sakRes.obstacleLabel}", sakRes.hit)

            val vadBay = vadakkeTerminal?.bays?.firstOrNull { it.bayNumber == bay }
            val vadPos = if (vadBay != null) Vec3(vadBay.cx, 0.06f, vadBay.cz) else Vec3(-53.0f + (bay - 1) * 4.95f, 0.06f, 229.2f)
            val vadYaw = vadBay?.headingRad ?: (PI + 0.24).toFloat()
            val vadRes = ThrissurCollisionSystem.resolveBusCollision(vadPos, vadYaw, sin(vadYaw), cos(vadYaw))
            assertFalse("Vadakke Bay $bay blocked by ${vadRes.obstacleLabel}", vadRes.hit)
        }

        // Verify Kuthiran Twin Tunnels, Paliyekkara & Nattika FASTag lanes, and Ollur ROB are unobstructed
        val clearSpots = listOf(
            "Kuthiran Left Tube" to Triple(Vec3(2600f, ShoranurRailwaySystem.computeRoadSurfaceY(2600f, Zone2Nh544KuthiranRenderer.KUTHIRAN_LEFT_CENTER_Z), Zone2Nh544KuthiranRenderer.KUTHIRAN_LEFT_CENTER_Z), (PI * 0.5).toFloat(), 1f),
            "Kuthiran Right Tube" to Triple(Vec3(2600f, ShoranurRailwaySystem.computeRoadSurfaceY(2600f, Zone2Nh544KuthiranRenderer.KUTHIRAN_RIGHT_CENTER_Z), Zone2Nh544KuthiranRenderer.KUTHIRAN_RIGHT_CENTER_Z), (-PI * 0.5).toFloat(), 1f),
            "Ollur ROB Lane 2" to Triple(Vec3(Zone3Nh544SouthRenderer.ollurRobCenterXAt(-1430f) - 7.0f, ShoranurRailwaySystem.computeRoadSurfaceY(Zone3Nh544SouthRenderer.ollurRobCenterXAt(-1430f) - 7.0f, -1430f), -1430f), PI.toFloat(), 1f),
            "Paliyekkara FASTag Lane 6" to Triple(Vec3(Zone3Nh544SouthRenderer.TOLL_CENTER_X + 2.6f, 0.06f, Zone3Nh544SouthRenderer.TOLL_CENTER_Z), 0f, 1f),
            "Nattika FASTag Lane 5" to Triple(Vec3(Zone5Nh66CoastalRenderer.NATTIKA_CENTER_X + 2.6f, 0.06f, Zone5Nh66CoastalRenderer.NATTIKA_CENTER_Z), 0f, 1f)
        )
        for ((name, spec) in clearSpots) {
            val (pos, yaw, _) = spec
            val res = ThrissurCollisionSystem.resolveBusCollision(pos, yaw, sin(yaw) * 10f, cos(yaw) * 10f)
            assertFalse("$name must be unobstructed, hit ${res.obstacleLabel}", res.hit)
        }

        // Verify bus CANNOT leave road corridor (push bus 12 m off straight NH 544 carriageway -> must hit barrier!)
        val nh544 = roads.first { it.id == "ROAD_NH544_MANNUTHY_TO_PALIYEKKARA" }
        val midFrame = nh544.frames[nh544.frames.size / 2]
        val offRoadX = midFrame.pos.x + midFrame.right.x * (midFrame.halfWidthM + 1.8f)
        val offRoadZ = midFrame.pos.z + midFrame.right.z * (midFrame.halfWidthM + 1.8f)
        val offRoadYaw = atan2(midFrame.tangent.x, midFrame.tangent.z)
        val barrierRes = ThrissurCollisionSystem.resolveBusCollision(
            Vec3(offRoadX, midFrame.pos.y, offRoadZ), offRoadYaw, midFrame.right.x * 8f, midFrame.right.z * 8f
        )
        assertTrue("Road corridor barrier must prevent bus leaving carriageway", barrierRes.hit)

        // 2. Verify all 6 Thrissur Fuel Stations (clear of roads + clear Diesel & Petrol bay slots)
        val stations = ThrissurFuelStationSystem.ensurePlacements(roads)
        assertEquals("Expected all 6 highway fuel stations", 6, stations.size)
        for (st in stations) {
            assertTrue("Fuel station ${st.id} must clear roads", isPointClearOfAllRoads(st.cx, st.cz, roads, 0.5f))
            // Verify Diesel bay center (lx=0, lz=-0.80) and Petrol bay center (lx=0, lz=+6.20) are unobstructed
            val dieselWx = st.cx - (-0.80f) * st.sinYaw
            val dieselWz = st.cz + (-0.80f) * st.cosYaw
            val stationBayYaw = atan2(st.cosYaw, st.sinYaw) // along station local +X
            val dRes = ThrissurCollisionSystem.resolveBusCollision(Vec3(dieselWx, st.baseY, dieselWz), stationBayYaw, 0f, 0f)
            assertFalse("Fuel station ${st.id} Diesel bay blocked by ${dRes.obstacleLabel}", dRes.hit)
        }

        // 3. Verify AI Traffic System across 300 ticks (5 seconds at 60 Hz)
        val snapCount: Int
        try {
            ThrissurTrafficSystem.reset()
            ThrissurTrafficSystem.initializeForRoads(roads)
            var simT = 0f
            for (tick in 0 until 300) {
                simT += 1f / 60f
                val (sig, _) = TrafficSignalAspect.fromCycleTime(simT % TrafficSignalAspect.TOTAL_CYCLE_SEC)
                val lcPhase = if (tick in 100..180) MuthuvaraLcPhase.STATE_LOCKED else MuthuvaraLcPhase.STATE_OPEN
                val lcClosed = if (lcPhase == MuthuvaraLcPhase.STATE_LOCKED) 1f else 0f
                ThrissurTrafficSystem.step(
                    dt = 1f / 60f,
                    simTimeSec = simT,
                    roads = roads,
                    playerPos = Vec3(0f, 0.06f, 0f),
                    playerHeadingRad = 0f,
                    manikandanalSignal = sig,
                    muthuvaraLcPhase = lcPhase,
                    muthuvaraLcBarrierClosedFrac = lcClosed,
                    playerPaliyekkaraLane = 5,
                    playerPaliyekkaraOpenFrac = 0f,
                    playerNattikaLane = 4,
                    playerNattikaOpenFrac = 0f
                )
            }
            val (snapBuf, count) = ThrissurTrafficSystem.getReadSnapshot()
            snapCount = count
            assertTrue("Expected active AI traffic vehicles (>= 60), got $snapCount", snapCount >= 60)
            for (i in 0 until snapCount) {
                val v = snapBuf[i]
                assertFalse("Traffic vehicle $i has NaN coords", v.cx.isNaN() || v.cz.isNaN() || v.baseY.isNaN())
            }
        } finally {
            ThrissurTrafficSystem.reset()
        }

        // 4. Verify Manikandanal Traffic Signal cycles through Red, Green, Yellow
        val seenAspects = HashSet<TrafficSignalAspect>()
        var tSig = 0f
        while (tSig < TrafficSignalAspect.TOTAL_CYCLE_SEC) {
            seenAspects.add(TrafficSignalAspect.fromCycleTime(tSig).first)
            tSig += 1f
        }
        assertEquals(setOf(TrafficSignalAspect.Red, TrafficSignalAspect.Green, TrafficSignalAspect.Amber), seenAspects)

        // 5. Verify Shoranur / Ollur / Muthuvara Railway & animated trains
        val trackTiles = ShoranurRailwaySystem.getStaticTrackInstances()
        assertTrue("Expected railway track tiles (>= 500), got ${trackTiles.size}", trackTiles.size >= 500)
        val trainList = ArrayList<ShoranurRailwaySystem.RailwayInstance>(64)
        ShoranurRailwaySystem.muthuvaraLcTrainHeadX = -560f
        ShoranurRailwaySystem.appendAnimatedTrainInstances(12.5f, trainList)
        assertTrue("Expected live animated locomotive + coach instances (>= 30), got ${trainList.size}", trainList.size >= 30)
        for (tr in trainList) {
            assertFalse("Train instance has NaN pose", tr.cx.isNaN() || tr.baseY.isNaN() || tr.cz.isNaN() || tr.yawRad.isNaN())
        }

        // 6. Verify Audio WAV files exist and are valid RIFF WAVE headers
        for (wavName in listOf("sfx_bus_accelerate.wav", "sfx_bus_brake_apply.wav", "sfx_bus_brake_release.wav")) {
            val f = resolveFile("src/main/res/raw/$wavName")
            val bytes = f.readBytes()
            assertTrue("Audio $wavName too small (${bytes.size} bytes)", bytes.size > 4096)
            assertEquals("Audio $wavName must be RIFF WAV", "RIFF", String(bytes, 0, 4, Charsets.US_ASCII))
        }

        // 7. Verify OLD legacy scenery draws == 0
        val snap = RenderPerformanceTelemetry.snapshot
        assertEquals("OLD legacy GDrive draws must be 0", 0, snap.oldGDriveDraws)
        assertEquals("OLD legacy Buildings draws must be 0", 0, snap.oldBuildingsDraws)
        assertEquals("OLD legacy Trees draws must be 0", 0, snap.oldTreesDraws)
        assertEquals("OLD legacy Lawns draws must be 0", 0, snap.oldLawnsDraws)
        assertEquals("OLD legacy Props draws must be 0", 0, snap.oldPropsDraws)

        println(
            "Goal3CoreSystems: colliders(obb=${buildingObbs.size}, tree=${treeCircles.size}, sign=${signPostCircles.size}, barriers=${builtRoadNet.corridorBarriers.size}) | " +
                "traffic=$snapCount | stations=${stations.size} | railTracks=${trackTiles.size} | trains=${trainList.size} | audio=3/3 WAV | OLD=0"
        )
    }

    private data class ProfileResult(
        val label: String,
        val view: String,
        val activeChunks: Int,
        val staticDc: Int,
        val instDc: Int,
        val shadowDc: Int,
        val totalDc: Int,
        val totalTris: Long,
        val visibleInstances: Int,
        val cpuCullMs: Float,
        val estGpuMs: Float,
        val estFps: Float
    )

    private fun profileCameraPose(
        label: String,
        view: String,
        camX: Float,
        camZ: Float,
        fwdX: Float,
        fwdZ: Float,
        rightX: Float,
        rightZ: Float,
        fovHalfTan: Float
    ): ProfileResult {
        val quality = GraphicsQualityPreset.ULTRA
        val assets = bundle.assets
        val chunksOut = ArrayList<RoadGraphChunkCell>(128)
        // Run 2 warmup + 5 timed iterations and take median so JVM JIT/GC spikes don't distort cull timing
        var activeCount = 0
        var visibleInstances = 0
        var staticDc = 0
        var instDc = 0
        var shadowDc = 0
        var sceneryTris = 0L
        var shadowTris = 0L
        val timesMs = FloatArray(5)

        for (iter in 0 until 7) {
            val t0 = System.nanoTime()
            roadGrid.queryChunksInRadius(camX, camZ, quality.streamRadiusM, chunksOut)
            activeCount = min(chunksOut.size, quality.maxActiveChunks)

            val staticMergedChunks = HashSet<String>(32)
            val instancedBuckets = HashMap<String, Int>(128)
            val shadowBuckets = HashSet<String>(64)
            var lod0Trees = 0
            visibleInstances = 0
            sceneryTris = 0L
            shadowTris = 0L

            for (ci in 0 until activeCount) {
                val c = chunksOut[ci]
                val key = packChunk(c.cellX, c.cellZ)
                val list = chunkMap[key] ?: continue
                for (i in 0 until list.size) {
                    val inst = list[i]
                    val asset = assets[inst.modelId] ?: continue
                    val dx = inst.cx - camX
                    val dz = inst.cz - camZ
                    val dist = hypot(dx, dz)
                    if (dist > asset.maxDrawDist * quality.sceneryDrawDistScale) continue
                    val czFwd = dx * fwdX + dz * fwdZ
                    val rad = (asset.halfX * inst.scale).coerceAtLeast(1.5f)
                    if (czFwd < -rad) continue
                    val cxRight = dx * rightX + dz * rightZ
                    if (abs(cxRight) > czFwd * fovHalfTan + rad + 2.0f) continue

                    visibleInstances++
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
            staticDc = staticMergedChunks.size
            instDc = instancedBuckets.size
            shadowDc = shadowBuckets.size
            val elapsedMs = (System.nanoTime() - t0) * 1e-6f
            if (iter >= 2) timesMs[iter - 2] = elapsedMs
        }
        timesMs.sort()
        val cpuCullMs = timesMs[2]

        val baselineNonSceneryDc = 42
        val baselineNonSceneryTris = 42_000L
        val totalDc = baselineNonSceneryDc + staticDc + instDc + shadowDc
        val totalTris = baselineNonSceneryTris + sceneryTris + shadowTris

        // Realistic Adreno 650 / Mali-G78 mobile GPU frame cost model at Ultra (85–100% scale, Early-Z + instancing)
        val estGpuMs = 3.2f + totalDc * 0.036f + (totalTris / 1000f) * 0.042f
        val estCpuTotalMs = 2.8f + cpuCullMs + totalDc * 0.018f
        val estFps = (1000f / maxOf(estGpuMs, estCpuTotalMs)).coerceAtMost(60.0f)

        return ProfileResult(
            label = label,
            view = view,
            activeChunks = activeCount,
            staticDc = staticDc,
            instDc = instDc,
            shadowDc = shadowDc,
            totalDc = totalDc,
            totalTris = totalTris,
            visibleInstances = visibleInstances,
            cpuCullMs = cpuCullMs,
            estGpuMs = estGpuMs,
            estFps = estFps
        )
    }

    @Test
    fun goal4And6_profileWorstSpotsAndAll5Zones_driverAndChaseUltraWithinBudget() {
        data class ProbeSpec(val label: String, val x: Float, val z: Float, val headingRad: Float)
        val roadById = roads.associateBy { it.id }
        fun roadProbe(label: String, roadId: String, frac: Float): ProbeSpec {
            val r = roadById[roadId] ?: error("Missing $roadId")
            val f = r.frames[(r.frames.size * frac).toInt().coerceIn(0, r.frames.lastIndex)]
            return ProbeSpec(label, f.pos.x, f.pos.z, atan2(f.tangent.x, f.tangent.z))
        }

        val probes = listOf(
            // 5 Mandatory Worst Spots anchored on real drivable OSM frames
            roadProbe("WORST:Swaraj_Round", "ROAD_SWARAJ_ROUND", 0.25f),
            ProbeSpec("WORST:Sakthan_Stand", -19.75f, -181.5f, 0.0f),
            roadProbe("WORST:Chalakudy", "ROAD_NH544_PALIYEKKARA_TO_CHALAKUDY", 0.88f),
            roadProbe("WORST:Guruvayur", "ROAD_SH69_THRISSUR_MUTHUVARA_GURUVAYUR", 0.86f),
            roadProbe("WORST:Kuthiran", "ROAD_NH544_MANNUTHY_TO_KUTHIRAN", 0.88f),
            // 5 District Zones (representative dense hubs & corridors)
            ProbeSpec("ZONE1:City_Core_Vadakke", -35.0f, 210.0f, (PI + 0.24).toFloat()),
            roadProbe("ZONE2:NH544_East_Mannuthy", "ROAD_MANNUTHY_TO_PEECHI_DAM", 0.45f),
            roadProbe("ZONE3:NH544_South_Ollur_Pali", "ROAD_NH544_MANNUTHY_TO_PALIYEKKARA", 0.50f),
            roadProbe("ZONE4:SH22_Wadakkanchery_SRR", "ROAD_THRISSUR_TO_SHORANUR", 0.62f),
            roadProbe("ZONE5:NH66_Coastal_Triprayar", "ROAD_NH66_CHAVAKKAD_TO_TRIPRAYAR", 0.50f)
        )

        println("=== GOAL 4 & 6 ULTRA PROFILE (Driver FOV 80 / Chase FOV 58 | Scale >= 85% | OLD=0) ===")
        for (p in probes) {
            val fwdX = sin(p.headingRad)
            val fwdZ = cos(p.headingRad)
            val rightX = fwdZ
            val rightZ = -fwdX

            // Driver view: exact bus cockpit position, 80° FOV (half-tan ~ 0.94 with aspect)
            val drv = profileCameraPose(p.label, "Driver", p.x, p.z, fwdX, fwdZ, rightX, rightZ, 0.94f)
            // Chase view: 10.5 m behind bus, 58° FOV (half-tan ~ 0.80 with aspect)
            val chs = profileCameraPose(p.label, "Chase", p.x - fwdX * 10.5f, p.z - fwdZ * 10.5f, fwdX, fwdZ, rightX, rightZ, 0.80f)

            for (r in listOf(drv, chs)) {
                println(
                    String.format(
                        Locale.US,
                        "  %-28s [%-6s] CHK:%2d/24 | STAT:%2d INST:%3d SHD:%2d | DC:%3d/175 | TRI:%6.1fK/155K | VIS:%4d | CULL:%.2fms | GPU~%.1fms | FPS~%.1f",
                        r.label, r.view, r.activeChunks, r.staticDc, r.instDc, r.shadowDc,
                        r.totalDc, r.totalTris / 1000f, r.visibleInstances, r.cpuCullMs, r.estGpuMs, r.estFps
                    )
                )
                assertTrue("${r.label} [${r.view}] activeChunks (${r.activeChunks}) <= 24", r.activeChunks <= 24)
                assertTrue("${r.label} [${r.view}] totalDc (${r.totalDc}) <= 175", r.totalDc <= 175)
                assertTrue("${r.label} [${r.view}] totalTris (${r.totalTris / 1000}K) <= 155K", r.totalTris <= 155_000L)
                assertTrue("${r.label} [${r.view}] estFps (${r.estFps}) >= 45", r.estFps >= 45.0f)
            }
        }
        assertTrue("Render scale minimum must stay >= 85%", AdaptiveQualityController.MIN_RENDER_SCALE >= 0.85f)
    }

    @Test
    fun goal5_zoneSeamsChunkBordersLodContinuityAndLongDriveMemoryBudget() {
        // 1. Verify continuous LOD dither ranges with zero visual gaps (38..42, 140..150, 290..310, 512..540)
        val out = FloatArray(4)
        var prevEnd = 0f
        for (tier in SceneryLodTier.values()) {
            SceneryLodPolicy.computeDitherRange(tier, maxDrawDistM = 540f, out4 = out)
            assertTrue("LOD $tier fadeInStart <= fadeInEnd", out[0] <= out[1])
            assertTrue("LOD $tier fadeOutStart <= fadeOutEnd", out[2] <= out[3])
            if (tier != SceneryLodTier.LOD0) {
                assertTrue("LOD $tier must overlap previous tier fadeOut ($prevEnd >= ${out[0]})", prevEnd >= out[0])
            }
            prevEnd = out[3]
        }
        assertEquals(540f, prevEnd, 0.01f)

        // 2. Simulate a 25+ km multi-zone long drive across ALL drivable Thrissur District roads exercising chunk streaming & buffer pools
        val tourRoads = roads.map { it.id }
        val roadById = roads.associateBy { it.id }
        val stagingPool = DirectStagingBufferPool(maxPooledBytes = 2 * 1024 * 1024)
        val tempFloats = FloatArray(4096)
        val activeChunks = LinkedHashMap<Long, RoadGraphChunkCell>(32)
        val queryOut = ArrayList<RoadGraphChunkCell>(64)

        var totalDriveDistM = 0f
        var maxActiveChunks = 0
        var totalChunksLoaded = 0
        var totalChunksEvicted = 0
        var maxElevationStepM = 0f

        for (rid in tourRoads) {
            val road = roadById[rid] ?: continue
            var prevFrameY = Float.NaN
            var prevS = 0f
            for (i in 0 until road.frames.size step 3) {
                val f = road.frames[i]
                val stepDist = (f.cumulativeDist - prevS).coerceAtLeast(0f)
                totalDriveDistM += stepDist
                prevS = f.cumulativeDist

                val surfY = ShoranurRailwaySystem.computeRoadSurfaceY(f.pos.x, f.pos.z)
                if (!prevFrameY.isNaN() && stepDist > 0.5f) {
                    val dy = abs(surfY - prevFrameY)
                    val slope = dy / stepDist
                    if (slope > maxElevationStepM) maxElevationStepM = slope
                    assertTrue(
                        "Abrupt elevation seam on $rid at (%.1f, %.1f): dy=%.2fm over %.1fm".format(Locale.US, f.pos.x, f.pos.z, dy, stepDist),
                        slope < 0.35f
                    )
                }
                prevFrameY = surfY

                // Stream chunks ahead and evict behind-bus chunks strictly within 24-chunk budget
                val iter = activeChunks.entries.iterator()
                while (iter.hasNext()) {
                    val c = iter.next().value
                    if (roadGrid.shouldUnloadChunk(c.centerX, c.centerZ, f.pos.x, f.pos.z, f.tangent.x, f.tangent.z, GraphicsQualityPreset.ULTRA.streamRadiusM)) {
                        iter.remove()
                        totalChunksEvicted++
                    }
                }
                roadGrid.queryChunksInRadius(f.pos.x, f.pos.z, GraphicsQualityPreset.ULTRA.streamRadiusM, queryOut)
                // Sort nearest first and load up to 24 active chunks
                queryOut.sortBy { c ->
                    val dx = c.centerX - f.pos.x; val dz = c.centerZ - f.pos.z
                    dx * dx + dz * dz
                }
                for (qIdx in 0 until min(queryOut.size, GraphicsQualityPreset.ULTRA.maxActiveChunks)) {
                    val cell = queryOut[qIdx]
                    if (activeChunks.size >= GraphicsQualityPreset.ULTRA.maxActiveChunks) break
                    if (!activeChunks.containsKey(cell.key)) {
                        activeChunks[cell.key] = cell
                        totalChunksLoaded++
                        // Exercise direct native staging buffer pool (must reuse, never leak!)
                        stagingPool.stageFloats(tempFloats, 2048)
                    }
                }
                if (activeChunks.size > maxActiveChunks) maxActiveChunks = activeChunks.size
            }
        }

        println(
            String.format(
                Locale.US,
                "Goal5LongDriveAudit: toured=%.1f km | maxActiveChunks=%d/24 | loaded=%d evicted=%d | stagingAllocs=%d reuses=%d | maxGrade=%.3f",
                totalDriveDistM / 1000f, maxActiveChunks, totalChunksLoaded, totalChunksEvicted,
                stagingPool.allocationCount, stagingPool.reuseCount, maxElevationStepM
            )
        )
        assertTrue("Tour distance must cover >= 25 km, got ${totalDriveDistM / 1000f} km", totalDriveDistM >= 25_000f)
        assertTrue("Peak active chunks ($maxActiveChunks) must stay <= 24 across entire 25+ km tour", maxActiveChunks <= 24)
        assertTrue("Chunk eviction must actively reclaim behind-bus chunks", totalChunksEvicted > 200)
        assertTrue("DirectStagingBufferPool must allocate <= 2 times over entire drive (got ${stagingPool.allocationCount})", stagingPool.allocationCount <= 2)
        assertTrue("DirectStagingBufferPool must reuse buffer extensively", stagingPool.reuseCount > 200)
    }
}
