package com.bharatbussim.game.scenery

import com.bharatbussim.game.model.CircleObstacleInput
import com.bharatbussim.game.model.ImpactMaterial
import com.bharatbussim.game.model.ObbObstacleInput
import com.bharatbussim.game.model.RoadFrame
import com.bharatbussim.game.model.RoadEndCap
import com.bharatbussim.game.model.RoadJunctionBellmouth
import com.bharatbussim.game.model.RoadMergeGore
import com.bharatbussim.game.model.ThrissurOsmRoad
import com.bharatbussim.game.model.ThrissurRoadRepository
import com.bharatbussim.game.scenery.buildings.KeralaBuildingMeshGenerator
import com.bharatbussim.game.scenery.props.KeralaPropsMeshGenerator
import com.bharatbussim.game.scenery.signs.KeralaScenerySignBaker
import com.bharatbussim.game.scenery.trees.KeralaTreeBiome
import com.bharatbussim.game.scenery.trees.KeralaTreeMeshGenerator
import com.bharatbussim.game.scenery.trees.KeralaTreeSpeciesCatalog
import com.bharatbussim.game.ui.ShoranurRailwaySystem
import com.bharatbussim.game.ui.ThrissurFuelStationSystem
import com.bharatbussim.game.ui.Zone3Nh544SouthRenderer
import com.bharatbussim.game.ui.Zone4KoleRailHeritageRenderer
import com.bharatbussim.game.ui.Zone5Nh66CoastalRenderer
import com.bharatbussim.game.ui.isPointClearOfAllRoads
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.floor
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin

/**
 * Strictly-Additive Data-Driven Roadside Gap Filler.
 *
 * Driven directly by [KeralaRoadsideCoverageAnalyser], this pass NEVER deletes, moves, resizes,
 * restyles, or regenerates any pre-existing buildings, trees, props, signs, landmarks, or roads.
 * It appends authentic Kerala buildings, compound/party walls, shrines, kiosks, multi-row regional
 * trees, and dense tropical understory ONLY into detected blank roadside segments, > 0.5 m gaps,
 * and 80 m sightline ray leaks across the entire Thrissur OSM road network.
 */
internal object KeralaRoadsideGapFiller {

    private const val CELL_M = 28.0f
    private const val INV_CELL = 1.0f / CELL_M
    private const val RAY_STEP_ALONG_ROAD_M = 5.0f
    private const val RAY_MAX_DIST_M = 80.0f
    private val RAY_ANGLES_DEG = floatArrayOf(0f, 20f, 45f, 70f, 90f)

    // Biome-accurate, lush, full-crowned species pools (tightly batched for GPU instancing budget)
    private val FOREST_GHAT_SPECIES = arrayOf("teak", "jackfruit", "mango", "rubber", "bamboo_clump")
    private val COASTAL_SPECIES = arrayOf("coconut_palm", "cashew", "mango", "jackfruit", "bamboo_clump")
    private val MIDLAND_SPECIES = arrayOf("jackfruit", "mango", "coconut_palm", "rubber", "bamboo_clump")
    private val RIVER_PADDY_SPECIES = arrayOf("bamboo_clump", "coconut_palm", "mango", "rain_tree", "jackfruit")
    private val HIGHWAY_SPECIES = arrayOf("rain_tree", "mango", "jackfruit", "coconut_palm", "bamboo_clump")
    private val MAIDAN_SPECIES = arrayOf("banyan", "rain_tree", "peepal", "mango")
    // Full low-to-high canopy species (no tall bare-trunk palms) for reliable eye-height sightline closure
    private val DENSE_OCCLUDER_SPECIES = arrayOf("bamboo_clump", "mango", "jackfruit", "rain_tree")

    private val VILLAGE_HOMESTEAD_IDS = arrayOf(
        KeralaBuildingMeshGenerator.MODEL_HOMESTEAD_V0,
        KeralaBuildingMeshGenerator.MODEL_HOMESTEAD_V1,
        KeralaBuildingMeshGenerator.MODEL_HOMESTEAD_V2,
        KeralaBuildingMeshGenerator.MODEL_HOMESTEAD_V3
    )

    private val COMMERCIAL_BY_ID = KeralaBuildingMeshGenerator.allCommercialArchetypes.associateBy { it.id }
    private val STREET_BY_ID = KeralaBuildingMeshGenerator.streetArchetypes.values.flatten().associateBy { it.id }

    private data class TreePt(val x: Float, val z: Float, val crownR: Float)

    fun fillAllBlankRoadsides(
        roads: List<ThrissurOsmRoad>,
        assets: Map<String, SceneryModelAsset>,
        instances: MutableList<SceneryInstance>,
        buildingObbs: MutableList<ObbObstacleInput>,
        propAndTreeColliders: MutableList<CircleObstacleInput>,
        reservation: com.bharatbussim.game.model.RoadReservation = com.bharatbussim.game.model.RoadReservation.buildOrGet(roads)
    ) {
        if (roads.isEmpty()) return

        val landUse = KeralaRoadLandUseMap.buildOrGet(roads)
        val roadGrid = KeralaTreeCorridorProvider.buildRoadSegmentGrid(roads)
        val signs = KeralaTreeCorridorProvider.buildSignClearanceCircles(roads)
        val junctions = ThrissurRoadRepository.getJunctionBellmouths()
        val mergeGores = ThrissurRoadRepository.getMergeGores()
        val endCaps = ThrissurRoadRepository.getRoadEndCaps()
        val fuelStations = ThrissurFuelStationSystem.ensurePlacements(roads)
        val roadsById = roads.associateBy { it.id }

        fun passesPlacementGuard(
            modelId: String,
            cx: Float,
            cz: Float,
            halfX: Float,
            halfZ: Float,
            yawRad: Float,
            baseY: Float,
            scale: Float = 1.0f
        ): Boolean {
            val cat = PlacementGuard.classifyModel(modelId)
            val heightY = (assets[modelId]?.heightY ?: 3.0f) * scale
            val decision = PlacementGuard.tryPlace(
                type = cat,
                footprint = com.bharatbussim.game.model.ReservationFootprintObb(
                    cx = cx,
                    cz = cz,
                    halfX = halfX,
                    halfZ = halfZ,
                    yawRad = yawRad,
                    baseY = baseY,
                    heightY = heightY
                ),
                height = heightY,
                orientation = yawRad,
                context = PlacementContext(
                    systemName = "KeralaRoadsideGapFiller",
                    modelId = modelId,
                    allowAdjust = false
                ),
                reservation = reservation
            )
            return decision is PlacementDecision.Accepted
        }

        // Spatial grids maintained live as new items are appended
        val obbGrid = HashMap<Long, ArrayList<ObbObstacleInput>>(2048)
        val treeGrid = HashMap<Long, ArrayList<TreePt>>(4096)
        val floraGrid = HashMap<Long, ArrayList<Pair<Float, Float>>>(4096)

        fun registerObb(obb: ObbObstacleInput) {
            val r = hypot(obb.halfX, obb.halfZ) + 2.5f
            val gx0 = floor((obb.cx - r) * INV_CELL).toInt()
            val gx1 = floor((obb.cx + r) * INV_CELL).toInt()
            val gz0 = floor((obb.cz - r) * INV_CELL).toInt()
            val gz1 = floor((obb.cz + r) * INV_CELL).toInt()
            for (gx in gx0..gx1) {
                for (gz in gz0..gz1) {
                    obbGrid.getOrPut(packCell(gx, gz)) { ArrayList(6) }.add(obb)
                }
            }
        }

        fun registerTree(x: Float, z: Float, crownR: Float) {
            val gx = floor(x * INV_CELL).toInt()
            val gz = floor(z * INV_CELL).toInt()
            treeGrid.getOrPut(packCell(gx, gz)) { ArrayList(8) }.add(TreePt(x, z, crownR))
        }

        fun registerFlora(x: Float, z: Float) {
            val gx = floor(x * INV_CELL).toInt()
            val gz = floor(z * INV_CELL).toInt()
            floraGrid.getOrPut(packCell(gx, gz)) { ArrayList(8) }.add(x to z)
        }

        for (obb in buildingObbs) registerObb(obb)
        for (inst in instances) {
            if (inst.modelId.startsWith("tree_")) {
                val asset = assets[inst.modelId]
                val assetR = if (asset != null) max(asset.halfX, asset.halfZ) * inst.scale else 0f
                val crownR = max(assetR, max(inst.halfX, inst.halfZ))
                registerTree(inst.cx, inst.cz, crownR)
            } else if (inst.modelId.startsWith("flora_") && !inst.modelId.startsWith("flora_far_")) {
                registerFlora(inst.cx, inst.cz)
            }
        }

        fun isClearOfAllObbs(
            cx: Float, cz: Float, cosYaw: Float, sinYaw: Float, halfX: Float, halfZ: Float, marginM: Float
        ): Boolean {
            val r = hypot(halfX, halfZ) + marginM + 2.0f
            val gx0 = floor((cx - r) * INV_CELL).toInt()
            val gx1 = floor((cx + r) * INV_CELL).toInt()
            val gz0 = floor((cz - r) * INV_CELL).toInt()
            val gz1 = floor((cz + r) * INV_CELL).toInt()
            for (gx in gx0..gx1) {
                for (gz in gz0..gz1) {
                    val list = obbGrid[packCell(gx, gz)] ?: continue
                    for (i in 0 until list.size) {
                        val o = list[i]
                        if (KeralaGroundHeightSampler.obbsOverlap2D(
                                cx, cz, cosYaw, sinYaw, halfX, halfZ,
                                o.cx, o.cz, o.cosYaw, o.sinYaw, o.halfX, o.halfZ,
                                marginM = marginM
                            )
                        ) return false
                    }
                }
            }
            return true
        }

        fun isPointClearOfObbs(px: Float, pz: Float, marginM: Float): Boolean {
            val r = marginM + 2.0f
            val gx0 = floor((px - r) * INV_CELL).toInt()
            val gx1 = floor((px + r) * INV_CELL).toInt()
            val gz0 = floor((pz - r) * INV_CELL).toInt()
            val gz1 = floor((pz + r) * INV_CELL).toInt()
            for (gx in gx0..gx1) {
                for (gz in gz0..gz1) {
                    val list = obbGrid[packCell(gx, gz)] ?: continue
                    for (i in 0 until list.size) {
                        if (KeralaGroundHeightSampler.isPointInsideExpandedObb(px, pz, list[i], marginM)) {
                            return false
                        }
                    }
                }
            }
            return true
        }

        fun isObbClearOfTrees(
            cx: Float, cz: Float, cosYaw: Float, sinYaw: Float, halfX: Float, halfZ: Float, marginM: Float
        ): Boolean {
            val r = hypot(halfX, halfZ) + max(marginM, 12.0f) + 1.0f
            val gx0 = floor((cx - r) * INV_CELL).toInt()
            val gx1 = floor((cx + r) * INV_CELL).toInt()
            val gz0 = floor((cz - r) * INV_CELL).toInt()
            val gz1 = floor((cz + r) * INV_CELL).toInt()
            for (gx in gx0..gx1) {
                for (gz in gz0..gz1) {
                    val list = treeGrid[packCell(gx, gz)] ?: continue
                    for (i in 0 until list.size) {
                        val t = list[i]
                        val needMargin = max(marginM, t.crownR + 0.20f)
                        val dx = t.x - cx
                        val dz = t.z - cz
                        val lx = abs(dx * cosYaw + dz * sinYaw)
                        val lz = abs(-dx * sinYaw + dz * cosYaw)
                        val distToObb = hypot((lx - halfX).coerceAtLeast(0f), (lz - halfZ).coerceAtLeast(0f))
                        if (distToObb < needMargin) {
                            return false
                        }
                    }
                }
            }
            return true
        }

        fun hasTreeCloserThan(x: Float, z: Float, minSepM: Float): Boolean {
            val minSq = minSepM * minSepM
            val gx = floor(x * INV_CELL).toInt()
            val gz = floor(z * INV_CELL).toInt()
            for (dx in -1..1) {
                for (dz in -1..1) {
                    val list = treeGrid[packCell(gx + dx, gz + dz)] ?: continue
                    for (i in 0 until list.size) {
                        val t = list[i]
                        val vx = t.x - x
                        val vz = t.z - z
                        if (vx * vx + vz * vz < minSq) return true
                    }
                }
            }
            return false
        }

        fun hasFloraCloserThan(x: Float, z: Float, minSepM: Float): Boolean {
            val minSq = minSepM * minSepM
            val gx = floor(x * INV_CELL).toInt()
            val gz = floor(z * INV_CELL).toInt()
            for (dx in -1..1) {
                for (dz in -1..1) {
                    val list = floraGrid[packCell(gx + dx, gz + dz)] ?: continue
                    for (i in 0 until list.size) {
                        val f = list[i]
                        val vx = f.first - x
                        val vz = f.second - z
                        if (vx * vx + vz * vz < minSq) return true
                    }
                }
            }
            return false
        }

        fun isInsideFuelStationStrict(x: Float, z: Float, wallMargin: Float): Boolean {
            for (i in 0 until fuelStations.size) {
                val st = fuelStations[i]
                val dx = x - st.cx
                val dz = z - st.cz
                val maxR = st.boundingRadius + wallMargin + 1.0f
                if (dx * dx + dz * dz > maxR * maxR) continue
                val lx = dx * st.cosYaw + dz * st.sinYaw
                val lz = -dx * st.sinYaw + dz * st.cosYaw
                // Main U-walled fuel compound + front drive-through apron (-24.5..24.5, -14.5..19.0)
                if (lx in (-24.5f - wallMargin)..(24.5f + wallMargin) &&
                    lz in (-14.5f - wallMargin)..(19.0f + wallMargin)
                ) return true
                // Entry & Exit 9.22m double-sided Fuel Price Signboard monoliths at lx = +-26.25, lz = -7.85
                if ((abs(lx - 26.25f) < 0.85f + wallMargin || abs(lx + 26.25f) < 0.85f + wallMargin) &&
                    abs(lz + 7.85f) < 2.05f + wallMargin
                ) return true
            }
            return false
        }

        fun isInsideTollOrFuelOrTerminal(x: Float, z: Float, fuelMargin: Float = 0.75f, strictFuel: Boolean = false): Boolean {
            if (KeralaGroundHeightSampler.isOnPavedTerminalApron(x, z)) return true
            if (x in -2785f..-2675f && z in 1245f..1315f) return true // Guruvayur stand/temple apron (aligned with analyser)
            if (strictFuel) {
                if (isInsideFuelStationStrict(x, z, wallMargin = fuelMargin)) return true
            } else {
                if (!ThrissurFuelStationSystem.isPointClearOfFuelStations(x, z, extraMargin = fuelMargin)) return true
            }
            if (z in (Zone3Nh544SouthRenderer.TOLL_FLARE_SOUTH_END_Z - 6f)..(Zone3Nh544SouthRenderer.TOLL_FLARE_NORTH_START_Z + 6f) &&
                abs(x - Zone3Nh544SouthRenderer.TOLL_CENTER_X) < 42.2f
            ) return true
            if (z in (Zone5Nh66CoastalRenderer.NATTIKA_FLARE_SOUTH_END_Z - 6f)..(Zone5Nh66CoastalRenderer.NATTIKA_FLARE_NORTH_START_Z + 6f) &&
                abs(x - Zone5Nh66CoastalRenderer.NATTIKA_CENTER_X) < 36.8f
            ) return true
            if (x in -970f..-150f && abs(z - Zone4KoleRailHeritageRenderer.MUTHUVARA_LC_Z) < 11.2f) return true
            if (x < -4505f && z in 700f..1450f) return true // Chavakkad Arabian Sea
            return false
        }

        fun isSafeGroundBase(x: Float, z: Float, roadMargin: Float, juncMargin: Float, allowInnerMaidan: Boolean): Boolean {
            if (ShoranurRailwaySystem.computeRoadSurfaceY(x, z) > 0.40f) return false
            if (ShoranurRailwaySystem.isNearRailwayTrack(x, z, 9.5f)) return false
            if (KeralaGroundHeightSampler.isOverBridgeEmbankmentOrWater(x, z, 1.5f)) return false
            if (isInsideTollOrFuelOrTerminal(x, z)) return false
            if (!isPointClearOfAllRoads(x, z, roads, roadMargin)) return false
            if (!KeralaTreeCorridorProvider.isClearOfRoadGrid(x, z, roadMargin, roadGrid)) return false
            if (!KeralaTreeCorridorProvider.isClearOfJunctions(x, z, juncMargin, junctions, mergeGores, endCaps)) return false

            val inInnerMaidan = hypot(x - 3.1f, z - 18.0f) < 55.0f
            if (inInnerMaidan) {
                if (!allowInnerMaidan) return false
                // Stay clear of Vadakkunnathan central temple walls (< 26m)
                if (hypot(x - 3.1f, z - 18.0f) < 27.0f) return false
                return true
            }
            if (!KeralaTreeCorridorProvider.isClearOfPreservedLandmarks(x, z, allowPaddyZone = false)) return false
            return true
        }

        fun tryPlaceTree(
            road: ThrissurOsmRoad,
            x: Float,
            z: Float,
            rng: DeterministicRng,
            preferredSpecies: Array<String>? = null,
            minSepM: Float = 2.15f,
            maxCrownCapM: Float = 9.0f,
            allowInnerMaidan: Boolean = false
        ): Boolean {
            val inInnerMaidan = hypot(x - 3.1f, z - 18.0f) < 55.0f
            if (!inInnerMaidan && landUse.isDevelopedStreetAt(x, z)) return false
            if (hasTreeCloserThan(x, z, minSepM)) return false

            val biome = KeralaTreeCorridorProvider.classifyBiome(road, x, z, inTownCore = false)
            val pool = preferredSpecies ?: when {
                inInnerMaidan -> MAIDAN_SPECIES
                biome == KeralaTreeBiome.FOREST_GHATS -> FOREST_GHAT_SPECIES
                biome == KeralaTreeBiome.COASTAL_BACKWATER -> COASTAL_SPECIES
                biome == KeralaTreeBiome.RIVER_PADDY -> RIVER_PADDY_SPECIES
                biome == KeralaTreeBiome.MIDLAND_HOMESTEAD -> MIDLAND_SPECIES
                else -> HIGHWAY_SPECIES
            }

            // 480m macro-sector variant selection maximizes GPU instancing coalescing within Ultra 400m stream radius
            val sectorHash = ((floor(x / 480f).toInt() * 73856093) xor (floor(z / 480f).toInt() * 19349663))
            val spId = pool[rng.nextInt(pool.size)]
            val species = KeralaTreeSpeciesCatalog.byId[spId] ?: return false
            val variant = ((sectorHash + spId.hashCode()) and 0x7FFFFFFF) % KeralaTreeSpeciesCatalog.VARIANTS_PER_SPECIES
            val modelId = KeralaTreeSpeciesCatalog.modelId(species.id, variant)
            val asset = assets[modelId] ?: return false
            val baseR = max(asset.halfX, asset.halfZ)
            val scale = min(rng.range(0.84f, 1.08f), maxCrownCapM / baseR).coerceIn(0.62f, 1.15f)
            val crown = baseR * scale

            // Road Design Rule: keep tree crown completely off asphalt driving lanes!
            val roadClear = max(0.45f, crown * 0.85f)
            if (!isSafeGroundBase(x, z, roadMargin = roadClear, juncMargin = 1.6f, allowInnerMaidan = allowInnerMaidan)) {
                return false
            }
            if (!KeralaTreeCorridorProvider.isClearOfSigns(x, z, signs)) return false

            val bldgMargin = if (inInnerMaidan) 0.45f else max(crown + 0.35f, 1.75f)
            if (!isPointClearOfObbs(x, z, bldgMargin)) return false

            val baseY = KeralaGroundHeightSampler.sampleTreeBaseY(x, z)
            val treeYaw = rng.range(0f, (2.0 * PI).toFloat())
            if (!passesPlacementGuard(modelId, x, z, crown, crown, treeYaw, baseY, scale)) return false
            val inst = SceneryInstance(
                modelId = modelId,
                cx = x,
                baseY = baseY,
                cz = z,
                yawRad = treeYaw,
                scale = scale,
                tintR = species.leafTintR,
                tintG = species.leafTintG,
                tintB = species.leafTintB,
                halfX = crown,
                halfZ = crown
            )
            instances.add(inst)
            registerTree(x, z, crown)
            propAndTreeColliders.add(
                CircleObstacleInput(
                    cx = x,
                    cz = z,
                    radius = (species.trunkRadiusM * scale).coerceAtLeast(0.24f),
                    material = ImpactMaterial.TREE_WOOD,
                    label = species.commonName
                )
            )
            return true
        }

        fun tryPlaceUnderstory(
            x: Float,
            z: Float,
            rng: DeterministicRng,
            preferBanana: Boolean,
            minSepM: Float = 1.9f,
            allowInDevelopedStreet: Boolean = false,
            allowTightBuildingMargin: Boolean = false
        ): Boolean {
            val inInnerMaidan = hypot(x - 3.1f, z - 18.0f) < 55.0f
            if (!allowInDevelopedStreet && !inInnerMaidan && landUse.isDevelopedStreetAt(x, z)) return false
            if (hasFloraCloserThan(x, z, minSepM)) return false

            val modelId = if (preferBanana) {
                KeralaTreeMeshGenerator.MODEL_BANANA_CLUMP
            } else {
                KeralaTreeMeshGenerator.MODEL_ROADSIDE_SHRUB
            }
            val asset = assets[modelId] ?: return false
            val scale = if (preferBanana) rng.range(0.95f, 1.22f) else rng.range(1.22f, 1.42f)
            val rad = max(asset.halfX, asset.halfZ) * scale

            // Road Design Rule: keep foliage completely outside road carriageway!
            val roadClear = max(0.35f, rad * 0.50f)
            if (!isPointClearOfAllRoads(x, z, roads, roadClear)) return false
            if (!KeralaTreeCorridorProvider.isClearOfRoadGrid(x, z, roadClear, roadGrid)) return false
            if (!KeralaTreeCorridorProvider.isClearOfJunctions(x, z, 0.55f, junctions, mergeGores, endCaps)) return false
            if (ShoranurRailwaySystem.computeRoadSurfaceY(x, z) > 0.40f) return false
            if (ShoranurRailwaySystem.isNearRailwayTrack(x, z, 9.2f)) return false
            if (KeralaGroundHeightSampler.isOverBridgeEmbankmentOrWater(x, z, 1.2f)) return false
            if (isInsideTollOrFuelOrTerminal(x, z, fuelMargin = 0.25f, strictFuel = true)) return false
            if (inInnerMaidan && hypot(x - 3.1f, z - 18.0f) < 25.0f) return false

            val bldgMargin = when {
                inInnerMaidan -> 0.30f
                allowTightBuildingMargin -> 0.55f
                else -> 1.58f
            }
            if (!isPointClearOfObbs(x, z, bldgMargin)) return false

            val baseY = KeralaGroundHeightSampler.sampleGroundY(x, z)
            val floraYaw = rng.range(0f, (2.0 * PI).toFloat())
            if (!passesPlacementGuard(modelId, x, z, rad, rad, floraYaw, baseY, scale)) return false
            val tint = rng.range(0.88f, 1.06f)
            instances.add(
                SceneryInstance(
                    modelId = modelId,
                    cx = x,
                    baseY = baseY,
                    cz = z,
                    yawRad = floraYaw,
                    scale = scale,
                    tintR = tint * 0.96f,
                    tintG = tint * 1.03f,
                    tintB = tint * 0.92f,
                    halfX = rad,
                    halfZ = rad
                )
            )
            registerFlora(x, z)
            return true
        }

        fun tryPlacePartyOrCompoundWall(
            x: Float,
            z: Float,
            yawRad: Float,
            widthM: Float,
            useCompoundGate: Boolean,
            tintR: Float,
            tintG: Float,
            tintB: Float,
            allowTight: Boolean = false
        ): Boolean {
            val w = widthM.coerceIn(0.95f, 8.5f)
            val c = cos(yawRad)
            val s = sin(yawRad)
            val hx = w * 0.5f
            val hz = if (useCompoundGate) 0.35f else 0.08f
            val roadClear = if (allowTight) 0.28f else 0.40f

            // Check center + both ends strictly clear of roads, junctions, rail, water, and aprons
            if (!isPointClearOfAllRoads(x, z, roads, roadClear)) return false
            if (!KeralaTreeCorridorProvider.isFootprintClearOfRoadGrid(x, z, hx, hz, c, s, roadClear, roadGrid)) return false
            if (!KeralaTreeCorridorProvider.isClearOfJunctions(x, z, 0.25f, junctions, mergeGores, endCaps)) return false
            if (ShoranurRailwaySystem.computeRoadSurfaceY(x, z) > 0.40f) return false
            if (ShoranurRailwaySystem.isNearRailwayTrack(x, z, 9.2f)) return false
            if (KeralaGroundHeightSampler.isOverBridgeEmbankmentOrWater(x, z, 1.0f)) return false
            if (isInsideTollOrFuelOrTerminal(x, z, fuelMargin = 0.20f, strictFuel = true)) return false

            val lxEnd = x + c * (hx * 0.92f)
            val lzEnd = z + s * (hx * 0.92f)
            val rxEnd = x - c * (hx * 0.92f)
            val rzEnd = z - s * (hx * 0.92f)
            if (!isPointClearOfAllRoads(lxEnd, lzEnd, roads, 0.25f) ||
                !isPointClearOfAllRoads(rxEnd, rzEnd, roads, 0.25f)
            ) return false

            val baseY = KeralaGroundHeightSampler.samplePropBaseY(x, z)
            if (useCompoundGate) {
                val widthScale = (w / 6.5f).coerceIn(0.45f, 1.35f)
                val gateHx = 3.25f * widthScale
                if (!passesPlacementGuard(KeralaPropsMeshGenerator.MODEL_COMPOUND_WALL_GATE, x, z, gateHx, 0.35f, yawRad, baseY, 1.0f)) {
                    return false
                }
                instances.add(
                    SceneryInstance(
                        modelId = KeralaPropsMeshGenerator.MODEL_COMPOUND_WALL_GATE,
                        cx = x,
                        baseY = baseY,
                        cz = z,
                        yawRad = yawRad,
                        scale = 1.0f,
                        tintR = tintR,
                        tintG = tintG,
                        tintB = tintB,
                        halfX = gateHx,
                        halfZ = 0.35f,
                        staticWidthScale = widthScale
                    )
                )
                // Pair a full-height (3.25m) plastered privacy wall 0.32m behind compound gate so 2.2m eye rays don't leak over 1.85m gate!
                val backX = x - s * 0.36f
                val backZ = z + c * 0.36f
                val backY = KeralaGroundHeightSampler.samplePropBaseY(backX, backZ)
                if (isPointClearOfAllRoads(backX, backZ, roads, 0.25f) &&
                    KeralaTreeCorridorProvider.isClearOfRoadGrid(backX, backZ, 0.15f, roadGrid) &&
                    KeralaTreeCorridorProvider.isClearOfJunctions(backX, backZ, 0.15f, junctions, mergeGores, endCaps) &&
                    ShoranurRailwaySystem.computeRoadSurfaceY(backX, backZ) <= 0.40f &&
                    !ShoranurRailwaySystem.isNearRailwayTrack(backX, backZ, 9.0f) &&
                    passesPlacementGuard(KeralaPropsMeshGenerator.MODEL_STREET_PARTY_WALL, backX, backZ, hx, 0.07f, yawRad, backY, 1.0f)
                ) {
                    instances.add(
                        SceneryInstance(
                            modelId = KeralaPropsMeshGenerator.MODEL_STREET_PARTY_WALL,
                            cx = backX,
                            baseY = backY,
                            cz = backZ,
                            yawRad = yawRad,
                            scale = 1.0f,
                            tintR = tintR,
                            tintG = tintG,
                            tintB = tintB,
                            halfX = hx,
                            halfZ = 0.07f,
                            staticWidthScale = w
                        )
                    )
                }
            } else {
                if (!passesPlacementGuard(KeralaPropsMeshGenerator.MODEL_STREET_PARTY_WALL, x, z, hx, 0.07f, yawRad, baseY, 1.0f)) {
                    return false
                }
                instances.add(
                    SceneryInstance(
                        modelId = KeralaPropsMeshGenerator.MODEL_STREET_PARTY_WALL,
                        cx = x,
                        baseY = baseY,
                        cz = z,
                        yawRad = yawRad,
                        scale = 1.0f,
                        tintR = tintR,
                        tintG = tintG,
                        tintB = tintB,
                        halfX = hx,
                        halfZ = 0.07f,
                        staticWidthScale = w
                    )
                )
            }
            return true
        }

        fun tryPlaceSmallTownProp(
            x: Float,
            z: Float,
            yawRad: Float,
            modelId: String
        ): Boolean {
            val asset = assets[modelId] ?: return false
            val c = cos(yawRad)
            val s = sin(yawRad)
            if (!isPointClearOfAllRoads(x, z, roads, 0.45f)) return false
            if (!KeralaTreeCorridorProvider.isFootprintClearOfRoadGrid(x, z, asset.halfX, asset.halfZ, c, s, 0.35f, roadGrid)) return false
            if (!KeralaTreeCorridorProvider.isClearOfJunctions(x, z, 0.45f, junctions, mergeGores, endCaps)) return false
            if (ShoranurRailwaySystem.computeRoadSurfaceY(x, z) > 0.40f) return false
            if (ShoranurRailwaySystem.isNearRailwayTrack(x, z, 9.2f)) return false
            if (KeralaGroundHeightSampler.isOverBridgeEmbankmentOrWater(x, z, 1.0f)) return false
            if (isInsideTollOrFuelOrTerminal(x, z, fuelMargin = 3.5f)) return false
            if (!isClearOfAllObbs(x, z, c, s, asset.halfX, asset.halfZ, 0.15f)) return false

            val propY = KeralaGroundHeightSampler.samplePropBaseY(x, z)
            if (!passesPlacementGuard(modelId, x, z, asset.halfX, asset.halfZ, yawRad, propY, 1.0f)) return false
            instances.add(
                SceneryInstance(
                    modelId = modelId,
                    cx = x,
                    baseY = propY,
                    cz = z,
                    yawRad = yawRad,
                    scale = 1.0f,
                    halfX = asset.halfX,
                    halfZ = asset.halfZ
                )
            )
            return true
        }

        fun tryPlaceTownBuilding(
            profile: KeralaTownProfile,
            x: Float,
            z: Float,
            yawRad: Float,
            rng: DeterministicRng,
            recentModels: ArrayDeque<String>,
            isVillageHomestead: Boolean = false
        ): Float {
            // Strictly obey RURAL_TREE_BELT 60m building rule!
            val luAt = landUse.queryWorldPoint(x, z)
            if (luAt.type == LandUseSegmentType.RURAL_TREE_BELT && luAt.distToRoadM < 62f) return 0f
            // Never place buildings inside Swaraj Round inner Maidan
            if (hypot(x - 3.1f, z - 18.0f) < 62.0f) return 0f

            val candidatePool: List<String> = if (isVillageHomestead) {
                VILLAGE_HOMESTEAD_IDS.toList()
            } else {
                profile.buildingWeights.map { it.value }.filter { it in assets }
            }
            if (candidatePool.isEmpty()) return 0f

            val c = cos(yawRad)
            val s = sin(yawRad)

            // Try up to 4 candidate models (preferring models not seen in the last 5 plots)
            for (attempt in 0 until 4) {
                var modelId = candidatePool[rng.nextInt(candidatePool.size)]
                if (modelId in recentModels) {
                    val alt = candidatePool.firstOrNull { it !in recentModels }
                    if (alt != null) modelId = alt
                }
                val asset = assets[modelId] ?: continue
                val arch = COMMERCIAL_BY_ID[modelId]
                val isStreetArch = modelId in STREET_BY_ID
                val scale = if (isStreetArch) 1.0f else rng.range(0.92f, 1.06f)

                val hw = (arch?.widthM?.times(0.5f) ?: asset.halfX) * scale
                val hd = (arch?.depthM?.times(0.5f) ?: asset.halfZ) * scale
                val projection = (arch?.frontageProjectionM ?: 0.85f) * scale
                val rear = (arch?.rearProjectionM ?: 0.35f) * scale
                val footprintShift = (projection - rear) * 0.5f
                val footprintX = x + s * footprintShift
                val footprintZ = z - c * footprintShift
                val footprintD = hd + (projection + rear) * 0.5f

                // Check rural rule at center & shifted footprint
                val luFp = landUse.queryWorldPoint(footprintX, footprintZ)
                if (luFp.type == LandUseSegmentType.RURAL_TREE_BELT && luFp.distToRoadM < 62f) continue

                if (!isSafeGroundBase(footprintX, footprintZ, roadMargin = 0.45f, juncMargin = 1.4f, allowInnerMaidan = false)) continue
                if (!isPointClearOfAllRoads(x, z, roads, 0.45f)) continue
                if (!KeralaTreeCorridorProvider.isFootprintClearOfRoadGrid(footprintX, footprintZ, hw, footprintD, c, s, 0.35f, roadGrid)) continue
                // Check all 4 corners against all roads
                var cornersClear = true
                for (sx in floatArrayOf(-1f, 1f)) {
                    for (sz in floatArrayOf(-1f, 1f)) {
                        val wx = footprintX + sx * hw * c - sz * footprintD * s
                        val wz = footprintZ + sx * hw * s + sz * footprintD * c
                        if (!isPointClearOfAllRoads(wx, wz, roads, 0.35f) ||
                            KeralaGroundHeightSampler.isOverBridgeEmbankmentOrWater(wx, wz, 1.0f) ||
                            ShoranurRailwaySystem.isNearRailwayTrack(wx, wz, 9.2f) ||
                            ShoranurRailwaySystem.computeRoadSurfaceY(wx, wz) > 0.40f
                        ) {
                            cornersClear = false
                            break
                        }
                    }
                    if (!cornersClear) break
                }
                if (!cornersClear) continue

                // Zero OBB overlap with existing buildings AND zero existing trees inside OBB + 1.70m margin!
                if (!isClearOfAllObbs(footprintX, footprintZ, c, s, hw, footprintD, marginM = 0.08f)) continue
                if (!isObbClearOfTrees(footprintX, footprintZ, c, s, hw, footprintD, marginM = 1.72f)) continue

                val baseY = KeralaGroundHeightSampler.sampleBuildingBaseY(x, z, hw, hd, yawRad)
                val bldgHalfZ = hd + max(projection, rear)
                if (!passesPlacementGuard(modelId, x, z, hw, bldgHalfZ, yawRad, baseY, scale)) continue
                val pal = if (profile.palette.isNotEmpty()) profile.palette[rng.nextInt(profile.palette.size)] else null
                val tR = pal?.r ?: 0.96f
                val tG = pal?.g ?: 0.94f
                val tB = pal?.b ?: 0.90f

                instances.add(
                    SceneryInstance(
                        modelId = modelId,
                        cx = x,
                        baseY = baseY,
                        cz = z,
                        yawRad = yawRad,
                        scale = scale,
                        tintR = tR,
                        tintG = tG,
                        tintB = tB,
                        halfX = hw,
                        halfZ = hd + max(projection, rear)
                    )
                )

                val obb = ObbObstacleInput(
                    cx = footprintX,
                    cz = footprintZ,
                    cosYaw = c,
                    sinYaw = s,
                    halfX = hw,
                    halfZ = footprintD,
                    material = ImpactMaterial.CONCRETE_BUILDING,
                    label = "Kerala Gap-Fill Building"
                )
                buildingObbs.add(obb)
                registerObb(obb)

                // CRITICAL: Emit exact matching attached fascia sign for EVERY commercial archetype!
                if (arch != null) {
                    val signLayer = if (isStreetArch) {
                        arch.defaultSignLayer
                    } else if (profile.shopSignLayers.isNotEmpty()) {
                        KeralaTownProfiles.pickWeighted(profile.shopSignLayers, rng)
                    } else {
                        arch.defaultSignLayer
                    }
                    if (signLayer >= 0) {
                        val mountOffset = (arch.depthM * 0.5f + 0.285f) * scale
                        val signWx = x + s * mountOffset
                        val signWz = z - c * mountOffset
                        val signY = baseY + (arch.floorHeightM - 0.075f - KeralaScenerySignBaker.STREET_FASCIA_HEIGHT_M) * scale
                        val signWidthScale = ((arch.widthM * 0.90f) / 6.2f).coerceAtMost(1.38f)
                        instances.add(
                            SceneryInstance(
                                modelId = KeralaScenerySignBaker.streetFasciaModelId(signLayer),
                                cx = signWx,
                                baseY = signY,
                                cz = signWz,
                                yawRad = yawRad,
                                scale = scale,
                                halfX = min(hw, 3.1f * scale * signWidthScale),
                                halfZ = 0.08f,
                                staticWidthScale = signWidthScale
                            )
                        )
                    }
                }

                recentModels.addLast(modelId)
                while (recentModels.size > 5) recentModels.removeFirst()
                return hw * 2f
            }
            return 0f
        }

        // =========================================================================
        // ITERATIVE CLOSED-LOOP FILL PASSES (Pass 1 = Primary Structured Fill,
        // Pass 2..4 = Surgical Frontage Gap + Exact Leaking-Ray Closure)
        // =========================================================================
        val maxPasses = 5
        for (pass in 1..maxPasses) {
            val report = KeralaRoadsideCoverageAnalyser.analyze(roads, SceneryContentBundle(assets, instances))
            if (report.totalBlankSegments == 0) break

            for (seg in report.segments) {
                val road = roadsById[seg.roadId] ?: continue
                val totalLen = road.frames.last().cumulativeDist
                val rng = DeterministicRng(
                    road.id.hashCode().toLong() * 31L +
                        seg.side * 9973L +
                        (seg.startDistM * 10f).toLong() * 131L +
                        pass * 104729L
                )
                val profile = seg.townId?.let { KeralaTownProfiles.profileById(it) }
                    ?: KeralaTownProfiles.profileById(KeralaTownId.SWARAJ_ROUND)!!
                val recentModels = ArrayDeque<String>(6)

                val isTownMode = seg.primaryLandUse == LandUseSegmentType.TOWN_CORE ||
                    (seg.primaryLandUse == LandUseSegmentType.TOWN_EDGE && seg.neighborLandUse.contains("TOWN_CORE"))
                val isVillageMode = seg.primaryLandUse == LandUseSegmentType.VILLAGE
                val isSpecialMode = seg.primaryLandUse == LandUseSegmentType.SPECIAL ||
                    seg.primaryLandUse == LandUseSegmentType.SPECIAL_TERMINAL

                // -----------------------------------------------------------------
                // A. FRONTAGE & <= 0.5m EDGE GAP CLOSURE (0..15m depth strip)
                // -----------------------------------------------------------------
                if (seg.failedFront15mSteps > 0 || seg.failedEdgeGapSteps > 0) {
                    val shortPass2 = pass >= 2 && (seg.endDistM - seg.startDistM) <= 3.0f
                    var cursor = if (shortPass2) seg.startDistM else max(0f, seg.startDistM - 0.5f)
                    val endLimit = if (shortPass2) seg.endDistM else min(totalLen, seg.endDistM + 0.5f)
                    while (cursor <= endLimit) {
                        val f = KeralaTreeCorridorProvider.interpolateFrameAtDist(road.frames, cursor)
                        val nx = f.right.x * seg.side
                        val nz = f.right.z * seg.side
                        val outer = KeralaTreeCorridorProvider.computeOuterShoulderOffsetM(road, f, seg.side.toFloat())
                        val faceRoadYaw = atan2(-nx, nz)
                        val edgeX = f.pos.x + nx * outer
                        val edgeZ = f.pos.z + nz * outer
                        val inInnerMaidan = hypot(edgeX + nx * 3f - 3.1f, edgeZ + nz * 3f - 18.0f) < 57.0f

                        val pal = if (profile.palette.isNotEmpty()) profile.palette[rng.nextInt(profile.palette.size)] else null
                        val tintR = pal?.r ?: 0.94f
                        val tintG = pal?.g ?: 0.91f
                        val tintB = pal?.b ?: 0.86f

                        var advance = 2.6f

                        when {
                            inInnerMaidan -> {
                                var placed = false
                                for (sb in floatArrayOf(4.2f, 6.5f, 9.0f, 12.0f)) {
                                    if (tryPlaceTree(
                                            road, edgeX + nx * sb, edgeZ + nz * sb, rng,
                                            preferredSpecies = MAIDAN_SPECIES, minSepM = 3.2f,
                                            maxCrownCapM = 6.0f, allowInnerMaidan = true
                                        )
                                    ) {
                                        placed = true
                                        break
                                    }
                                }
                                for (sb in floatArrayOf(1.8f, 3.4f, 5.2f)) {
                                    if (tryPlaceUnderstory(
                                            edgeX + nx * sb, edgeZ + nz * sb, rng,
                                            preferBanana = rng.chance(0.35f), minSepM = 2.0f,
                                            allowInDevelopedStreet = true
                                        )
                                    ) {
                                        placed = true
                                        break
                                    }
                                }
                                if (!placed || pass >= 2) {
                                    for (sb in floatArrayOf(1.2f, 2.4f, 4.0f)) {
                                        if (tryPlacePartyOrCompoundWall(
                                                edgeX + nx * sb, edgeZ + nz * sb, faceRoadYaw,
                                                widthM = min(5.5f, max(2.2f, endLimit - cursor + 1.2f)),
                                                useCompoundGate = false, tintR = 0.88f, tintG = 0.82f, tintB = 0.72f,
                                                allowTight = pass >= 2
                                            )
                                        ) break
                                    }
                                }
                                advance = if (pass == 1) 3.4f else 2.0f
                            }

                            isTownMode -> {
                                val remLen = endLimit - cursor
                                var placedBuildingW = 0f
                                if (pass == 1 && remLen >= 5.2f) {
                                    for (depth in floatArrayOf(7.2f, 8.8f, 10.5f)) {
                                        placedBuildingW = tryPlaceTownBuilding(
                                            profile = profile,
                                            x = edgeX + nx * depth,
                                            z = edgeZ + nz * depth,
                                            yawRad = faceRoadYaw,
                                            rng = rng,
                                            recentModels = recentModels,
                                            isVillageHomestead = false
                                        )
                                        if (placedBuildingW > 0f) break
                                    }
                                }
                                if (placedBuildingW > 0f) {
                                    advance = max(4.2f, placedBuildingW - 0.35f)
                                } else {
                                    val spanW = min(6.2f, max(2.4f, remLen + 1.0f))
                                    var closed = false
                                    var placedSpanW = 0f
                                    if (pass == 1 && remLen in 2.2f..4.2f && rng.chance(0.28f)) {
                                        val propId = when (rng.nextInt(3)) {
                                            0 -> KeralaPropsMeshGenerator.MODEL_WAYSIDE_SHRINE_KURISHADI
                                            1 -> KeralaPropsMeshGenerator.MODEL_KSEB_TRANSFORMER
                                            else -> KeralaPropsMeshGenerator.MODEL_BUS_STOP_SHELTER
                                        }
                                        for (sb in floatArrayOf(2.0f, 3.2f, 4.5f)) {
                                            if (tryPlaceSmallTownProp(edgeX + nx * sb, edgeZ + nz * sb, faceRoadYaw, propId)) {
                                                closed = true
                                                placedSpanW = 2.4f
                                                break
                                            }
                                        }
                                    }
                                    val useGate = !closed && spanW >= 3.6f && rng.chance(0.45f)
                                    val wallSetbacks = floatArrayOf(1.1f, 2.0f, 3.2f, 4.8f, 6.8f, 9.2f, 12.0f, 14.0f)
                                    for (sb in wallSetbacks) {
                                        if (tryPlacePartyOrCompoundWall(
                                                edgeX + nx * sb, edgeZ + nz * sb, faceRoadYaw,
                                                widthM = spanW, useCompoundGate = useGate,
                                                tintR = tintR, tintG = tintG, tintB = tintB,
                                                allowTight = pass >= 2
                                            )
                                        ) {
                                            closed = true
                                            placedSpanW = spanW
                                            break
                                        }
                                    }
                                    if (!closed && pass >= 2) {
                                        val narrowSetbacks = floatArrayOf(0.45f, 0.9f, 1.6f, 2.5f, 4.0f, 6.0f, 8.5f, 11.2f, 13.8f, 14.6f)
                                        val alongNudges = if (pass >= 3) floatArrayOf(0f, -0.5f, 0.5f) else floatArrayOf(0f)
                                        val yawModes = if (pass >= 3) floatArrayOf(faceRoadYaw, faceRoadYaw + 0.35f, faceRoadYaw - 0.35f) else floatArrayOf(faceRoadYaw)
                                        narrowLoop@ for (nw in floatArrayOf(1.6f, 0.95f)) {
                                            for (sb in narrowSetbacks) {
                                                for (an in alongNudges) {
                                                    val wx = edgeX + nx * sb + f.tangent.x * an
                                                    val wz = edgeZ + nz * sb + f.tangent.z * an
                                                    for (yw in yawModes) {
                                                        if (tryPlacePartyOrCompoundWall(
                                                                wx, wz, yw,
                                                                widthM = nw, useCompoundGate = false,
                                                                tintR = tintR, tintG = tintG, tintB = tintB,
                                                                allowTight = true
                                                            )
                                                        ) {
                                                            closed = true
                                                            placedSpanW = nw
                                                            break@narrowLoop
                                                        }
                                                    }
                                                }
                                            }
                                        }
                                    }
                                    if (!closed) {
                                        val uMinSep = if (pass >= 2) 0.55f else 1.4f
                                        val tightBldg = pass >= 3
                                        val preferModes = if (pass >= 3) booleanArrayOf(true, false) else booleanArrayOf(false)
                                        underLoop@ for (prefB in preferModes) {
                                            for (sb in floatArrayOf(0.6f, 1.4f, 2.6f, 4.2f, 6.4f, 9.0f, 11.8f, 14.2f)) {
                                                if (tryPlaceUnderstory(
                                                        edgeX + nx * sb, edgeZ + nz * sb, rng,
                                                        preferBanana = prefB, minSepM = uMinSep,
                                                        allowInDevelopedStreet = true,
                                                        allowTightBuildingMargin = tightBldg
                                                    )
                                                ) {
                                                    closed = true
                                                    placedSpanW = if (prefB) 1.8f else 1.0f
                                                    break@underLoop
                                                }
                                            }
                                        }
                                    }
                                    advance = when {
                                        shortPass2 -> 0.5f
                                        closed -> max(0.8f, min(placedSpanW - 0.5f, 3.0f))
                                        pass >= 2 -> 0.6f
                                        else -> 1.2f
                                    }
                                }
                            }

                            isSpecialMode -> {
                                val spanW = min(6.0f, max(2.5f, endLimit - cursor + 1.0f))
                                var placed = false
                                for (sb in floatArrayOf(1.4f, 2.8f, 4.8f, 7.5f, 11.0f, 13.8f)) {
                                    if (tryPlacePartyOrCompoundWall(
                                            edgeX + nx * sb, edgeZ + nz * sb, faceRoadYaw,
                                            widthM = spanW, useCompoundGate = rng.chance(0.35f),
                                            tintR = 0.90f, tintG = 0.88f, tintB = 0.83f,
                                            allowTight = pass >= 2
                                        )
                                    ) {
                                        placed = true
                                        break
                                    }
                                }
                                for (sb in floatArrayOf(1.8f, 3.8f, 6.8f, 10.2f, 13.5f)) {
                                    if (tryPlaceUnderstory(
                                            edgeX + nx * sb, edgeZ + nz * sb, rng,
                                            preferBanana = rng.chance(0.45f), minSepM = 1.6f,
                                            allowInDevelopedStreet = true
                                        )
                                    ) {
                                        placed = true
                                        break
                                    }
                                }
                                if (pass == 1) {
                                    for (sb in floatArrayOf(5.0f, 8.2f, 11.5f)) {
                                        if (tryPlaceTree(
                                                road, edgeX + nx * sb, edgeZ + nz * sb, rng,
                                                minSepM = 2.8f, maxCrownCapM = 5.5f
                                            )
                                        ) break
                                    }
                                }
                                advance = if (placed) max(2.0f, spanW * 0.72f) else 1.6f
                            }

                            isVillageMode -> {
                                val remLen = endLimit - cursor
                                var placedW = 0f
                                if (pass == 1 && remLen >= 8.0f && rng.chance(0.42f)) {
                                    for (depth in floatArrayOf(7.2f, 9.5f)) {
                                        placedW = tryPlaceTownBuilding(
                                            profile = profile,
                                            x = edgeX + nx * depth,
                                            z = edgeZ + nz * depth,
                                            yawRad = faceRoadYaw,
                                            rng = rng,
                                            recentModels = recentModels,
                                            isVillageHomestead = true
                                        )
                                        if (placedW > 0f) break
                                    }
                                }
                                if (placedW > 0f) {
                                    tryPlacePartyOrCompoundWall(
                                        edgeX + nx * 1.8f, edgeZ + nz * 1.8f, faceRoadYaw,
                                        widthM = min(6.2f, placedW), useCompoundGate = true,
                                        tintR = 0.92f, tintG = 0.88f, tintB = 0.80f
                                    )
                                    advance = max(4.0f, placedW - 0.5f)
                                } else {
                                    for (sb in floatArrayOf(4.2f, 6.5f, 9.2f, 12.2f)) {
                                        if (tryPlaceTree(
                                                road, edgeX + nx * sb, edgeZ + nz * sb, rng,
                                                minSepM = if (pass == 1) 2.5f else 1.8f,
                                                maxCrownCapM = if (sb <= 5.5f) 4.4f else 7.5f
                                            )
                                        ) break
                                    }
                                    var uPlaced = false
                                    for (sb in floatArrayOf(1.6f, 3.2f, 5.4f, 8.2f, 11.4f, 13.8f)) {
                                        if (tryPlaceUnderstory(
                                                edgeX + nx * sb, edgeZ + nz * sb, rng,
                                                preferBanana = rng.chance(0.55f),
                                                minSepM = if (pass == 1) 2.1f else 1.35f
                                            )
                                        ) {
                                            uPlaced = true
                                            break
                                        }
                                    }
                                    if (!uPlaced && pass >= 2) {
                                        for (sb in floatArrayOf(1.3f, 2.6f, 4.8f, 8.0f, 11.5f)) {
                                            if (tryPlacePartyOrCompoundWall(
                                                    edgeX + nx * sb, edgeZ + nz * sb, faceRoadYaw,
                                                    widthM = 4.5f, useCompoundGate = true,
                                                    tintR = 0.90f, tintG = 0.85f, tintB = 0.76f,
                                                    allowTight = true
                                                )
                                            ) break
                                        }
                                    }
                                    advance = if (pass == 1) 2.8f else 1.8f
                                }
                            }

                            else -> {
                                // RURAL_TREE_BELT & TOWN_EDGE: dense full-crowned trees + banana/shrub understory
                                var treePlaced = false
                                for (sb in floatArrayOf(4.0f, 5.8f, 8.0f, 10.8f, 13.5f)) {
                                    if (tryPlaceTree(
                                            road, edgeX + nx * sb, edgeZ + nz * sb, rng,
                                            minSepM = if (pass == 1) 2.4f else 1.75f,
                                            maxCrownCapM = if (sb <= 5.5f) 4.3f else 7.8f
                                        )
                                    ) {
                                        treePlaced = true
                                        break
                                    }
                                }
                                var uPlaced = false
                                for (sb in floatArrayOf(1.5f, 2.8f, 4.8f, 7.4f, 10.5f, 13.5f)) {
                                    if (tryPlaceUnderstory(
                                            edgeX + nx * sb, edgeZ + nz * sb, rng,
                                            preferBanana = rng.chance(0.55f),
                                            minSepM = if (pass == 1) 2.1f else 1.35f,
                                            allowInDevelopedStreet = false
                                        )
                                    ) {
                                        uPlaced = true
                                        break
                                    }
                                }
                                if (!treePlaced && !uPlaced && pass >= 2) {
                                    for (sb in floatArrayOf(1.2f, 2.4f, 4.2f, 7.0f, 10.5f, 13.6f)) {
                                        if (tryPlaceUnderstory(
                                                edgeX + nx * sb, edgeZ + nz * sb, rng,
                                                preferBanana = false, minSepM = 1.1f,
                                                allowInDevelopedStreet = true
                                            )
                                        ) break
                                    }
                                    if (pass >= 3) {
                                        for (sb in floatArrayOf(1.2f, 2.6f, 5.2f, 9.0f, 13.0f)) {
                                            if (tryPlacePartyOrCompoundWall(
                                                    edgeX + nx * sb, edgeZ + nz * sb, faceRoadYaw,
                                                    widthM = 4.5f, useCompoundGate = true,
                                                    tintR = 0.88f, tintG = 0.84f, tintB = 0.76f,
                                                    allowTight = true
                                                )
                                            ) break
                                        }
                                    }
                                }
                                advance = if (pass == 1) 2.8f else 1.7f
                            }
                        }

                        cursor += advance
                    }
                }

                // -----------------------------------------------------------------
                // B. Pass 1: Structured 80m Multi-Row Depth Fill
                // -----------------------------------------------------------------
                if (pass == 1 && seg.failedRayLeakCount > 0) {
                    var d = max(0f, floor(seg.startDistM / RAY_STEP_ALONG_ROAD_M) * RAY_STEP_ALONG_ROAD_M)
                    val dMax = min(totalLen, seg.endDistM + RAY_STEP_ALONG_ROAD_M)
                    while (d <= dMax) {
                        val f = KeralaTreeCorridorProvider.interpolateFrameAtDist(road.frames, d)
                        val nx = f.right.x * seg.side
                        val nz = f.right.z * seg.side
                        val tx = f.tangent.x
                        val tz = f.tangent.z
                        val outer = KeralaTreeCorridorProvider.computeOuterShoulderOffsetM(road, f, seg.side.toFloat())
                        val faceRoadYaw = atan2(-nx, nz)
                        val edgeX = f.pos.x + nx * outer
                        val edgeZ = f.pos.z + nz * outer
                        val inInnerMaidan = hypot(edgeX + nx * 4f - 3.1f, edgeZ + nz * 4f - 18.0f) < 57.0f

                        when {
                            inInnerMaidan -> {
                                for (depth in floatArrayOf(8f, 16f, 26f)) {
                                    tryPlaceTree(
                                        road, edgeX + nx * depth, edgeZ + nz * depth, rng,
                                        preferredSpecies = MAIDAN_SPECIES, minSepM = 4.0f,
                                        maxCrownCapM = 7.0f, allowInnerMaidan = true
                                    )
                                    tryPlaceUnderstory(
                                        edgeX + nx * (depth - 3f), edgeZ + nz * (depth - 3f), rng,
                                        preferBanana = true, minSepM = 2.6f, allowInDevelopedStreet = true
                                    )
                                }
                            }

                            isTownMode -> {
                                val inDenseCityCore = hypot(edgeX, edgeZ) < 420f
                                val row2W = if (inDenseCityCore) 0f else tryPlaceTownBuilding(
                                    profile = profile,
                                    x = edgeX + nx * 21.5f,
                                    z = edgeZ + nz * 21.5f,
                                    yawRad = faceRoadYaw,
                                    rng = rng,
                                    recentModels = recentModels,
                                    isVillageHomestead = false
                                )
                                if (row2W <= 0f) {
                                    val pal = if (profile.palette.isNotEmpty()) profile.palette[rng.nextInt(profile.palette.size)] else null
                                    for (depth in floatArrayOf(12.5f, 18.5f, 26.0f)) {
                                        if (tryPlacePartyOrCompoundWall(
                                                edgeX + nx * depth, edgeZ + nz * depth, faceRoadYaw,
                                                widthM = 7.5f, useCompoundGate = false,
                                                tintR = pal?.r ?: 0.93f, tintG = pal?.g ?: 0.90f, tintB = pal?.b ?: 0.85f
                                            )
                                        ) break
                                    }
                                }
                                if (!inDenseCityCore) {
                                    for (depth in floatArrayOf(34f, 48f, 64f)) {
                                        tryPlaceTree(
                                            road, edgeX + nx * depth, edgeZ + nz * depth, rng,
                                            minSepM = 4.5f, maxCrownCapM = 8.5f
                                        )
                                    }
                                }
                            }

                            else -> {
                                for (depth in floatArrayOf(15f, 30f, 48f, 66f)) {
                                    val jitterT = rng.range(-2.2f, 2.2f)
                                    val px = edgeX + nx * depth + tx * jitterT
                                    val pz = edgeZ + nz * depth + tz * jitterT
                                    tryPlaceTree(
                                        road, px, pz, rng,
                                        minSepM = 4.4f, maxCrownCapM = 8.5f
                                    )
                                    if (depth <= 20f) {
                                        tryPlaceUnderstory(
                                            px - nx * 2.5f, pz - nz * 2.5f, rng,
                                            preferBanana = true, minSepM = 2.8f
                                        )
                                    }
                                }
                            }
                        }
                        d += RAY_STEP_ALONG_ROAD_M
                    }
                }
            }

            // -----------------------------------------------------------------
            // C. Pass 2..5: SURGICAL EXACT-LEAKING-RAY CLOSURE
            // Only touches the exact rays still leaking to bare terrain or sky,
            // guaranteeing eye-height vertical coverage without blocking roads.
            // -----------------------------------------------------------------
            if (pass >= 2 && report.leakingRays.isNotEmpty()) {
                val widthChoices = floatArrayOf(5.0f, 3.0f, 1.7f)
                for (ray in report.leakingRays) {
                    val road = roadsById[ray.roadId] ?: continue
                    val rng = DeterministicRng(
                        ray.roadId.hashCode().toLong() * 17L +
                            ray.side * 3571L +
                            (ray.distM * 10f).toLong() * 59L +
                            ray.angleDeg.toLong() * 13L +
                            pass * 65537L
                    )
                    val profile = ray.townId?.let { KeralaTownProfiles.profileById(it) }
                        ?: KeralaTownProfiles.profileById(KeralaTownId.SWARAJ_ROUND)!!
                    val pal = if (profile.palette.isNotEmpty()) profile.palette[rng.nextInt(profile.palette.size)] else null
                    val tintR = pal?.r ?: 0.93f
                    val tintG = pal?.g ?: 0.90f
                    val tintB = pal?.b ?: 0.85f
                    val perpYaw = atan2(-ray.dx, ray.dz)
                    val yawChoices = floatArrayOf(perpYaw, perpYaw + 0.65f, perpYaw - 0.65f)
                    val isTownRay = ray.primaryLandUse == LandUseSegmentType.TOWN_CORE
                    val isSpecialRay = ray.primaryLandUse == LandUseSegmentType.SPECIAL ||
                        ray.primaryLandUse == LandUseSegmentType.SPECIAL_TERMINAL

                    var placed = false
                    var t = 2.5f
                    val tStep = if (pass >= 4) 1.0f else 1.5f
                    while (t <= 79.8f && !placed) {
                        val rx = ray.ox + ray.dx * t
                        val rz = ray.oz + ray.dz * t
                        val rxInMaidan = hypot(rx - 3.1f, rz - 18.0f) < 55.0f
                        val gY = KeralaGroundHeightSampler.sampleGroundY(rx, rz)
                        val wallReachesEye = (gY + 3.20f) >= (ray.oy - 0.05f)
                        val bananaReachesEye = (gY + 4.10f) >= (ray.oy - 0.05f)

                        if ((isTownRay || isSpecialRay) && !rxInMaidan) {
                            if (wallReachesEye) {
                                outerWall@ for (w in widthChoices) {
                                    for (yw in yawChoices) {
                                        if (tryPlacePartyOrCompoundWall(
                                                rx, rz, yw, widthM = w,
                                                useCompoundGate = false, tintR = tintR, tintG = tintG, tintB = tintB,
                                                allowTight = true
                                            )
                                        ) {
                                            placed = true
                                            break@outerWall
                                        }
                                    }
                                }
                            }
                            if (!placed && bananaReachesEye) {
                                if (tryPlaceUnderstory(
                                        rx, rz, rng, preferBanana = true, minSepM = 1.15f,
                                        allowInDevelopedStreet = true
                                    )
                                ) {
                                    placed = true
                                }
                            }
                            if (!placed) {
                                if (tryPlaceTree(
                                        road, rx, rz, rng,
                                        preferredSpecies = DENSE_OCCLUDER_SPECIES,
                                        minSepM = 1.65f, maxCrownCapM = 6.5f,
                                        allowInnerMaidan = false
                                    )
                                ) {
                                    placed = true
                                }
                            }
                            if (!placed && pass >= 3 && !wallReachesEye) {
                                val recent = ArrayDeque<String>(2)
                                if (tryPlaceTownBuilding(
                                        profile = profile, x = rx, z = rz, yawRad = perpYaw,
                                        rng = rng, recentModels = recent, isVillageHomestead = false
                                    ) > 0f
                                ) {
                                    placed = true
                                }
                            }
                        } else {
                            if (tryPlaceTree(
                                    road, rx, rz, rng,
                                    preferredSpecies = if (rxInMaidan) MAIDAN_SPECIES else DENSE_OCCLUDER_SPECIES,
                                    minSepM = 1.65f, maxCrownCapM = 6.8f,
                                    allowInnerMaidan = rxInMaidan
                                )
                            ) {
                                placed = true
                            }
                            if (!placed && bananaReachesEye) {
                                if (tryPlaceUnderstory(
                                        rx, rz, rng, preferBanana = true, minSepM = 1.2f,
                                        allowInDevelopedStreet = rxInMaidan || isSpecialRay || pass >= 3
                                    )
                                ) {
                                    placed = true
                                }
                            }
                            if (!placed && pass >= 3 && wallReachesEye) {
                                outerRuralWall@ for (w in widthChoices) {
                                    for (yw in yawChoices) {
                                        if (tryPlacePartyOrCompoundWall(
                                                rx, rz, yw, widthM = w,
                                                useCompoundGate = false, tintR = 0.88f, tintG = 0.85f, tintB = 0.78f,
                                                allowTight = true
                                            )
                                        ) {
                                            placed = true
                                            break@outerRuralWall
                                        }
                                    }
                                }
                            }
                        }

                        // Pass 3..5 grazing-ray fallback: shift center slightly perpendicular to the ray
                        // so a wall end, banana clump, or tree canopy crosses (rx, rz) while staying strictly off-road.
                        if (!placed && pass >= 3) {
                            val pxN = -ray.dz
                            val pzN = ray.dx
                            for (latSign in floatArrayOf(1f, -1f)) {
                                if (placed) break
                                // 1. Offset broad-canopy tree (2.6..3.8m off ray so crown crosses ray without touching asphalt)
                                if (!isTownRay || rxInMaidan) {
                                    for (lat in floatArrayOf(2.6f, 3.8f)) {
                                        val tx = rx + pxN * latSign * lat
                                        val tz = rz + pzN * latSign * lat
                                        if (tryPlaceTree(
                                                road, tx, tz, rng,
                                                preferredSpecies = if (rxInMaidan) MAIDAN_SPECIES else DENSE_OCCLUDER_SPECIES,
                                                minSepM = 1.6f, maxCrownCapM = 6.8f,
                                                allowInnerMaidan = rxInMaidan
                                            )
                                        ) {
                                            placed = true
                                            break
                                        }
                                    }
                                }
                                // 2. Offset tall banana clump (1.2..2.2m off ray, 2.6m radius reaches across ray)
                                if (!placed && bananaReachesEye) {
                                    for (lat in floatArrayOf(1.2f, 1.8f, 2.2f)) {
                                        val bx = rx + pxN * latSign * lat
                                        val bz = rz + pzN * latSign * lat
                                        if (tryPlaceUnderstory(
                                                bx, bz, rng, preferBanana = true, minSepM = 1.15f,
                                                allowInDevelopedStreet = true
                                            )
                                        ) {
                                            placed = true
                                            break
                                        }
                                    }
                                }
                                // 3. Offset wall center laterally so its span crosses (rx, rz) cleanly off-road
                                if (!placed && wallReachesEye) {
                                    outerLatWall@ for (lat in floatArrayOf(0.55f, 1.15f, 1.75f, 2.25f)) {
                                        val wx = rx + pxN * latSign * lat
                                        val wz = rz + pzN * latSign * lat
                                        for (w in floatArrayOf(4.6f, 2.8f, 1.6f)) {
                                            if (w * 0.5f < lat - 0.1f) continue
                                            if (tryPlacePartyOrCompoundWall(
                                                    wx, wz, perpYaw, widthM = w,
                                                    useCompoundGate = false, tintR = tintR, tintG = tintG, tintB = tintB,
                                                    allowTight = true
                                                )
                                            ) {
                                                placed = true
                                                break@outerLatWall
                                            }
                                        }
                                    }
                                }
                            }
                        }
                        t += tStep
                    }
                }
            }
        }
    }

    private fun packCell(gx: Int, gz: Int): Long =
        (gx.toLong() shl 32) or (gz.toLong() and 0xFFFFFFFFL)
}
