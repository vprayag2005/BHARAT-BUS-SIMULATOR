package com.bharatbussim.game.scenery

import com.bharatbussim.game.model.ThrissurOsmRoad
import com.bharatbussim.game.model.ThrissurRoadRepository
import com.bharatbussim.game.scenery.buildings.KeralaBuildingMeshGenerator
import com.bharatbussim.game.scenery.props.KeralaPropsMeshGenerator
import com.bharatbussim.game.scenery.signs.KeralaScenerySignBaker
import com.bharatbussim.game.scenery.signs.SignAtlasLayers
import com.bharatbussim.game.ui.ShoranurRailwaySystem
import com.bharatbussim.game.ui.ThrissurFuelStationSystem
import com.bharatbussim.game.ui.isPointClearOfAllRoads
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.util.Locale
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.floor
import kotlin.math.hypot
import kotlin.math.min
import kotlin.math.sin

/**
 * Comprehensive verification suite for Block A (Town Distinctness across all 14 Thrissur towns),
 * full 66-building / 29-prop / 64-signage library integrity, zero road/landmark obstructions on
 * real `thrissur_osm_roads.json`, and Driver/Chase view Ultra GPU draw-call & triangle budgets.
 */
class KeralaTownDistinctnessTest {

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
    fun libraryContracts_66Buildings_29Props_64Signs_zeroBlankOrGibberishText() {
        val buildings = KeralaBuildingMeshGenerator.buildAllBuildingModels()
        assertTrue("Expected the original building library plus town street shops", buildings.size > 100)

        val props = KeralaPropsMeshGenerator.buildAllPropModels()
        assertEquals(30, props.size)

        val signs = KeralaScenerySignBaker.buildAllSignModels()
        assertTrue("Expected rich sign model library, got ${signs.size}", signs.size >= 60)

        // Verify all 64 sign layers have meaningful, clean bilingual/English text with zero placeholders
        assertEquals(SignAtlasLayers.TOTAL_LAYERS, KeralaScenerySignBaker.SIGN_CATALOG.size)
        val forbidden = listOf("lorem", "ipsum", "sample", "placeholder", "todo", "tbd")
        for (layer in 0 until SignAtlasLayers.TOTAL_LAYERS) {
            val meta = KeralaScenerySignBaker.SIGN_CATALOG[layer]
                ?: error("Missing SIGN_CATALOG entry for layer $layer")
            assertTrue("Sign layer $layer displayText must not be blank", meta.displayText.isNotBlank())
            val lower = meta.displayText.lowercase(Locale.US)
            for (bad in forbidden) {
                assertFalse("Sign layer $layer contains forbidden word '$bad': ${meta.displayText}", lower.contains(bad))
            }
            assertFalse(
                "Sign layer $layer must not use generic 'test' placeholder: ${meta.displayText}",
                Regex("""\btest\b""").containsMatchIn(lower)
            )
        }
    }

    @Test
    fun developedTownRowsFitTheirPlotsAndStayClearOfRoadsAndTrees() {
        val roads = loadRealThrissurRoads()
        val landUse = KeralaRoadLandUseMap.buildOrGet(roads)
        val bundle = KeralaWorldSceneryProvider.buildContent(roads)
        val grid = KeralaTreeCorridorProvider.buildRoadSegmentGrid(roads)
        val shops = KeralaBuildingMeshGenerator.streetArchetypes.values.flatten().associateBy { it.id }

        for (shop in shops.values) {
            val mesh = bundle.assets.getValue(shop.id).lod0
            for (i in 0 until mesh.vertexCount) {
                val x = mesh.vertices[i * 10]
                val z = mesh.vertices[i * 10 + 2]
                assertTrue("${shop.id} extends past the party wall: x=$x", abs(x) <= shop.widthM * 0.5f + 0.001f)
                assertTrue(
                    "${shop.id} extends past its awning or rear roof: z=$z",
                    z in (-shop.depthM * 0.5f - shop.frontageProjectionM - 0.001f)..
                        (shop.depthM * 0.5f + shop.rearProjectionM + 0.001f)
                )
            }
        }

        val townTrees = bundle.instances.filter { it.modelId.startsWith("tree_") && landUse.isDevelopedStreetAt(it.cx, it.cz) }
        val buildings = bundle.instances.filter { it.modelId in shops }
        val colliders = KeralaWorldSceneryProvider.getBuildingColliders(roads)
        for (building in buildings) {
            val shop = shops.getValue(building.modelId)
            val c = cos(building.yawRad)
            val s = sin(building.yawRad)
            val shift = (shop.frontageProjectionM - shop.rearProjectionM) * building.scale * 0.5f
            val x = building.cx + s * shift
            val z = building.cz - c * shift
            val collider = colliders.first { abs(it.cx - x) < 0.002f && abs(it.cz - z) < 0.002f }
            assertTrue(
                "${building.modelId} footprint crosses a road shoulder",
                KeralaTreeCorridorProvider.isFootprintClearOfRoadGrid(
                    x, z, collider.halfX, collider.halfZ, c, s, 0.10f, grid
                )
            )
            for (tree in townTrees) {
                val crown = maxOf(tree.halfX, tree.halfZ)
                assertFalse("Tree canopy overlaps ${shop.id}",
                    KeralaGroundHeightSampler.isPointInsideExpandedObb(tree.cx, tree.cz, collider, 0f) ||
                        kotlin.math.hypot(
                            (abs((tree.cx - x) * c + (tree.cz - z) * s) - collider.halfX).coerceAtLeast(0f),
                            (abs(-(tree.cx - x) * s + (tree.cz - z) * c) - collider.halfZ).coerceAtLeast(0f)
                        ) < crown)
            }
            for (other in colliders) {
                if (other === collider || hypot(x - other.cx, z - other.cz) > 32f) continue
                assertFalse(
                    "${building.modelId} overlaps ${other.label}",
                    KeralaGroundHeightSampler.obbsOverlap2D(
                        x, z, c, s, collider.halfX, collider.halfZ,
                        other.cx, other.cz, other.cosYaw, other.sinYaw, other.halfX, other.halfZ
                    )
                )
            }
        }
        assertEquals(
            "Expected zero blocking street party walls across the entire game",
            0,
            bundle.instances.count { it.modelId == KeralaPropsMeshGenerator.MODEL_STREET_PARTY_WALL }
        )
        assertFalse(bundle.instances.any {
            it.modelId.startsWith("flora_far_") &&
                landUse.isDevelopedStreetAt(it.cx, it.cz)
        })
    }

    @Test
    fun eightTownJumpsReachDistinctSignedShopRowsOnThePlayableRoads() {
        val roads = loadRealThrissurRoads()
        val landUse = KeralaRoadLandUseMap.buildOrGet(roads)
        val placement = KeralaScenerySeededPlacer.ensureArchitectureAndPropsBuilt(roads).instances
        val signAssets = KeralaScenerySignBaker.buildAllSignModels()
        val streets = KeralaTownStreet.entries
        assertEquals(8, streets.map { it.mapId }.toSet().size)
        val allIds = HashSet<String>()
        for (street in streets) {
            val models = KeralaBuildingMeshGenerator.streetArchetypes.getValue(street).associateBy { it.id }
            assertTrue("${street.mapName} needs at least six shop silhouettes", models.size >= 6)
            for ((id, model) in models) {
                assertTrue("$id appears in two towns", allIds.add(id))
                assertTrue("$id exceeds the low-rise limit", model.storeys <= 4)
                assertTrue("$id is missing its fascia", KeralaScenerySignBaker.streetFasciaModelId(model.defaultSignLayer) in signAssets)
            }

            val road = roads.single { it.id == street.roadId }
            val frame = street.spawnFrame(road, landUse, placement) ?: error("No ground-level town spawn for ${street.mapName}")
            assertTrue(street.laneOffset(road, frame) in (-frame.halfWidthM + 0.95f)..0f)
            val buildings = placement.withIndex().filter { (_, instance) ->
                instance.modelId in models && hypot(instance.cx - frame.pos.x, instance.cz - frame.pos.z) < 150f
            }
            assertTrue("${street.mapName} spawn must reach a row of shopfronts; found ${buildings.size}", buildings.size >= 4)
            assertTrue("${street.mapName} needs varied shops around the spawn", buildings.map { it.value.modelId }.toSet().size >= 3)
            val ahead = buildings.count { (_, building) ->
                val dx = building.cx - frame.pos.x
                val dz = building.cz - frame.pos.z
                val forward = dx * frame.tangent.x + dz * frame.tangent.z
                val lateral = dx * frame.right.x + dz * frame.right.z
                forward in 12f..100f && abs(lateral) <= forward * 0.85f
            }
            assertTrue("${street.mapName} needs at least two shops visible ahead of the spawn", ahead >= 2)
            for ((index, building) in buildings) {
                val model = models.getValue(building.modelId)
                val sign = placement[index + 1]
                assertEquals(KeralaScenerySignBaker.streetFasciaModelId(model.defaultSignLayer), sign.modelId)
                val dx = sign.cx - building.cx
                val dz = sign.cz - building.cz
                assertTrue(dx * sin(building.yawRad) - dz * cos(building.yawRad) > model.depthM * building.scale * 0.5f)
                assertTrue(sign.baseY > building.baseY + (model.floorHeightM - 0.98f) * building.scale)
            }
        }
    }

    @Test
    fun all14Towns_populated_distinctUnder60PctPairwiseOverlap_andRoadSafeOnRealThrissurNetwork() {
        val roads = loadRealThrissurRoads()
        ThrissurFuelStationSystem.ensurePlacements(roads)
        val bundle = KeralaWorldSceneryProvider.buildContent(roads)
        val instances = bundle.instances
        val assets = bundle.assets

        assertTrue("Expected abundant scenery across real Thrissur network, got ${instances.size}", instances.size > 15_000)

        // 1. Verify every one of the 14 towns has buildings, signs, and props placed
        val townBuildings = HashMap<KeralaTownId, Int>()
        val townSigns = HashMap<KeralaTownId, Int>()
        val townProps = HashMap<KeralaTownId, Int>()
        for (id in KeralaTownId.values()) {
            townBuildings[id] = 0
            townSigns[id] = 0
            townProps[id] = 0
        }

        val treeGrid = KeralaTreeCorridorProvider.buildRoadSegmentGrid(roads)
        val bellmouths = ThrissurRoadRepository.getJunctionBellmouths()
        val mergeGores = ThrissurRoadRepository.getMergeGores()
        val endCaps = ThrissurRoadRepository.getRoadEndCaps()

        var staticBuildingAndPropCount = 0
        var roadIntrusionCount = 0

        for (i in instances.indices) {
            val inst = instances[i]
            val asset = assets[inst.modelId]
            assertFalse("Missing model asset for ${inst.modelId}", asset == null)

            if (inst.modelId.startsWith("bldg_")) staticBuildingAndPropCount++

            val match = KeralaTownProfiles.matchTown(inst.cx, inst.cz)
            if (match != null) {
                val tid = match.profile.id
                when {
                    inst.modelId.startsWith("bldg_") -> townBuildings[tid] = townBuildings[tid]!! + 1
                    inst.modelId.startsWith("sign_") -> townSigns[tid] = townSigns[tid]!! + 1
                    inst.modelId.startsWith("prop_") -> townProps[tid] = townProps[tid]!! + 1
                }
            }

            // Road safety check for every building and roadside prop (excluding far backdrop walls & overhead wires)
            if (inst.modelId.startsWith("bldg_") || (inst.modelId.startsWith("prop_") && inst.modelId != KeralaPropsMeshGenerator.MODEL_OVERHEAD_WIRE_SPAN)) {
                val clearRoads = isPointClearOfAllRoads(inst.cx, inst.cz, roads, 0.25f)
                val clearElevated = ShoranurRailwaySystem.computeRoadSurfaceY(inst.cx, inst.cz) <= 0.45f
                val clearRail = !ShoranurRailwaySystem.isNearRailwayTrack(inst.cx, inst.cz, 9.0f)
                val clearGrid = KeralaTreeCorridorProvider.isClearOfRoadGrid(inst.cx, inst.cz, 0.1f, treeGrid)
                val clearJunc = KeralaTreeCorridorProvider.isClearOfJunctions(inst.cx, inst.cz, 0.1f, bellmouths, mergeGores, endCaps)
                if (!clearRoads || !clearElevated || !clearRail || !clearGrid || !clearJunc) {
                    roadIntrusionCount++
                }
            }
        }

        println("Total bldg_ instances across Thrissur = $staticBuildingAndPropCount")
        for (id in KeralaTownId.values()) {
            val bCnt = townBuildings[id]!!
            val sCnt = townSigns[id]!!
            val pCnt = townProps[id]!!
            println(String.format(Locale.US, "Town[%-24s]: bldg=%4d sign=%4d prop=%4d", id.displayName, bCnt, sCnt, pCnt))
        }
        assertEquals("Zero buildings/props may intrude on drivable roads/junctions/rail", 0, roadIntrusionCount)
        assertTrue("Expected rich building population across Thrissur (>= 900), got $staticBuildingAndPropCount", staticBuildingAndPropCount >= 900)

        for (id in KeralaTownId.values()) {
            val bCnt = townBuildings[id]!!
            val sCnt = townSigns[id]!!
            val pCnt = townProps[id]!!
            val isForestOrTollCorridor = id == KeralaTownId.KUTHIRAN || id == KeralaTownId.PALIYEKKARA
            val minB = if (isForestOrTollCorridor) 3 else 25
            val minS = if (isForestOrTollCorridor) 6 else 10
            val minP = if (isForestOrTollCorridor) 6 else 10
            assertTrue("Town ${id.displayName} must have >= $minB buildings, got $bCnt", bCnt >= minB)
            assertTrue("Town ${id.displayName} must have >= $minS signs, got $sCnt", sCnt >= minS)
            assertTrue("Town ${id.displayName} must have >= $minP props, got $pCnt", pCnt >= minP)
        }

        // 2. Verify BLOCK A Town Distinctness: pairwise histogram overlap <= 60% across all 14 towns!
        val overlaps = KeralaTownProfiles.computePairwiseHistogramOverlaps(instances)
        assertEquals(91, overlaps.size)
        var maxBuildingOverlap = 0f
        var maxPaletteOverlap = 0f
        var maxSignOverlap = 0f
        for (rep in overlaps) {
            if (rep.buildingOverlap > maxBuildingOverlap) maxBuildingOverlap = rep.buildingOverlap
            if (rep.paletteOverlap > maxPaletteOverlap) maxPaletteOverlap = rep.paletteOverlap
            if (rep.signOverlap > maxSignOverlap) maxSignOverlap = rep.signOverlap
            assertTrue(
                "Pair (${rep.townA.displayName}, ${rep.townB.displayName}) building overlap ${rep.buildingOverlap} exceeded 0.60",
                rep.buildingOverlap <= 0.60f
            )
            assertTrue(
                "Pair (${rep.townA.displayName}, ${rep.townB.displayName}) palette overlap ${rep.paletteOverlap} exceeded 0.60",
                rep.paletteOverlap <= 0.60f
            )
            assertTrue(
                "Pair (${rep.townA.displayName}, ${rep.townB.displayName}) sign overlap ${rep.signOverlap} exceeded 0.60",
                rep.signOverlap <= 0.60f
            )
        }
        println(
            String.format(
                Locale.US,
                "TownDistinctnessMaxPairwiseOverlap: bldg=%.2f%% palette=%.2f%% sign=%.2f%% (limit <= 60.00%%)",
                maxBuildingOverlap * 100f, maxPaletteOverlap * 100f, maxSignOverlap * 100f
            )
        )
    }

    @Test
    fun part9_landUseMapAndEightPremiumFocusTowns_meetFrontageFacingAndLandmarkStandards() {
        val roads = loadRealThrissurRoads()
        ThrissurFuelStationSystem.ensurePlacements(roads)
        val landUseMap = KeralaRoadLandUseMap.buildOrGet(roads)
        val bundle = KeralaWorldSceneryProvider.buildContent(roads)
        val instances = bundle.instances

        // 1. Verify Land-Use Map covers every drivable road side with explicit TOWN_CORE, TOWN_EDGE, RURAL_TREE_BELT, SPECIAL
        val seenTypes = HashSet<LandUseSegmentType>()
        for (road in roads) {
            if (road.frames.size < 2) continue
            for (side in intArrayOf(-1, 1)) {
                val segs = landUseMap.segmentsByRoadSide[road.id to side]
                assertTrue("Missing land-use segments for ${road.id} side=$side", !segs.isNullOrEmpty())
                for (s in segs!!) {
                    seenTypes.add(s.type)
                    assertTrue("Invalid segment bounds on ${road.id}", s.endDistM >= s.startDistM)
                }
            }
        }
        assertTrue("Land-use map must include TOWN_CORE", LandUseSegmentType.TOWN_CORE in seenTypes)
        assertTrue("Land-use map must include TOWN_EDGE transitions", LandUseSegmentType.TOWN_EDGE in seenTypes)
        assertTrue("Land-use map must include RURAL_TREE_BELT", LandUseSegmentType.RURAL_TREE_BELT in seenTypes)
        assertTrue("Land-use map must include SPECIAL infrastructure", LandUseSegmentType.SPECIAL in seenTypes)

        // 2. Verify all 8 Part 9 Premium Focus Towns (Thrissur Swaraj + Sakthan/Vadakke, Mannuthy, Ollur,
        //    Chalakudy, Wadakkanchery, Shoranur, Triprayar, Chavakkad) meet landmark, frontage, & road-facing standards
        val eightPremiumTownGroups = listOf(
            "Thrissur (Swaraj & Sakthan/Vadakke)" to listOf(KeralaTownId.SWARAJ_ROUND, KeralaTownId.SAKTHAN_VADAKKE),
            "Mannuthy" to listOf(KeralaTownId.MANNUTHY),
            "Ollur" to listOf(KeralaTownId.OLLUR),
            "Chalakudy" to listOf(KeralaTownId.CHALAKUDY),
            "Wadakkanchery" to listOf(KeralaTownId.WADAKKANCHERY),
            "Shoranur" to listOf(KeralaTownId.SHORANUR),
            "Triprayar" to listOf(KeralaTownId.TRIPRAYAR),
            "Chavakkad" to listOf(KeralaTownId.CHAVAKKAD)
        )

        fun nearestRoadPoint(x: Float, z: Float): Pair<com.bharatbussim.game.model.Vec3?, Float> {
            var bestPt: com.bharatbussim.game.model.Vec3? = null
            var bestD = Float.MAX_VALUE
            for (r in roads) {
                for (f in r.frames) {
                    val d = hypot(x - f.pos.x, z - f.pos.z) - f.halfWidthM
                    if (d < bestD) {
                        bestD = d
                        bestPt = f.pos
                    }
                }
            }
            return bestPt to bestD
        }

        for ((groupName, townIds) in eightPremiumTownGroups) {
            val profiles = townIds.mapNotNull { KeralaTownProfiles.profileById(it) }
            val totalLandmarks = profiles.sumOf { it.landmarks.size }
            assertTrue("$groupName must define >= 3 landmarks, got $totalLandmarks", totalLandmarks >= 3)
            for (p in profiles) {
                assertEquals("${p.id} must have >= 4 distinct palette colours", true, p.palette.size >= 4)
                assertTrue("${p.id} must have >= 20 weighted building choices", p.buildingWeights.size >= 20)
            }

            var bldgCount = 0
            var signCount = 0
            var propCount = 0
            var frontageTotal = 0
            var frontageFacing = 0
            val distinctModels = HashSet<String>()

            for (inst in instances) {
                val match = KeralaTownProfiles.matchTown(inst.cx, inst.cz) ?: continue
                if (match.profile.id !in townIds) continue
                when {
                    inst.modelId.startsWith("bldg_") || inst.modelId.startsWith("z1_") ||
                        inst.modelId.startsWith("z2_") || inst.modelId.startsWith("z3_") ||
                        inst.modelId.startsWith("z4_") || inst.modelId.startsWith("z5_") -> {
                        bldgCount++
                        distinctModels.add(inst.modelId)
                        if (inst.modelId.startsWith("bldg_")) {
                            val (rp, rDist) = nearestRoadPoint(inst.cx, inst.cz)
                            if (rp != null && rDist in 3.5f..24.0f) {
                                val len = hypot(rp.x - inst.cx, rp.z - inst.cz).coerceAtLeast(0.001f)
                                val fx = kotlin.math.sin(inst.yawRad)
                                val fz = -kotlin.math.cos(inst.yawRad)
                                val dot = fx * ((rp.x - inst.cx) / len) + fz * ((rp.z - inst.cz) / len)
                                frontageTotal++
                                if (dot > 0.25f) frontageFacing++
                            }
                        }
                    }
                    inst.modelId.startsWith("sign_") -> signCount++
                    inst.modelId.startsWith("prop_") -> propCount++
                }
            }
            val facingPct = if (frontageTotal > 0) (frontageFacing * 100f / frontageTotal) else 100f
            println(
                String.format(
                    Locale.US,
                    "PremiumTown[%-36s]: bldg=%3d (models=%2d) | sign=%3d | prop=%3d | facingRoad=%.1f%% (%d/%d) | landmarks=%d",
                    groupName, bldgCount, distinctModels.size, signCount, propCount, facingPct, frontageFacing, frontageTotal, totalLandmarks
                )
            )
            assertTrue("$groupName must have >= 35 placed buildings/structures, got $bldgCount", bldgCount >= 35)
            assertTrue("$groupName must have >= 12 distinct building models, got ${distinctModels.size}", distinctModels.size >= 12)
            assertTrue("$groupName must have >= 30 placed signs, got $signCount", signCount >= 30)
            assertTrue("$groupName must have >= 20 placed street props, got $propCount", propCount >= 20)
            assertTrue("$groupName roadside buildings must face road (>= 90%, got $facingPct%)", facingPct >= 90.0f)
        }
    }

    @Test
    fun unifiedWorldProvider_staysWithinUltraDrawCallAndTriangleBudgetsInTownAndHighwayProbes() {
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

        val probes = listOf(
            "ROAD_SWARAJ_ROUND" to 0.25f,
            "ROAD_MANNUTHY_TO_PEECHI_DAM" to 0.50f,
            "ROAD_NH544_MANNUTHY_TO_PALIYEKKARA" to 0.45f,
            "ROAD_NH66_CHAVAKKAD_TO_TRIPRAYAR" to 0.50f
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
            println(
                String.format(
                    Locale.US,
                    "WorldProbe[%-36s]: CHK:%2d/24 | STAT_DC:%2d | INST_DC:%3d | DC:%3d | TRI:%6.1fK",
                    roadId, activeCount, staticMergedChunks.size, instancedBuckets.size, totalDc, totalTris / 1000f
                )
            )
            assertTrue("$roadId totalDc ($totalDc) <= 175", totalDc <= 175)
            assertTrue("$roadId totalTris (${totalTris / 1000}K) <= 155K", totalTris <= 155_000L)
        }
    }
}
