package com.bharatbussim.game.scenery

import android.content.Context
import com.bharatbussim.game.model.BusTerminalRegistry
import com.bharatbussim.game.model.CircleObstacleInput
import com.bharatbussim.game.model.ImpactMaterial
import com.bharatbussim.game.model.ObbObstacleInput
import com.bharatbussim.game.model.ThrissurOsmRoad
import com.bharatbussim.game.model.ThrissurRoadRepository
import com.bharatbussim.game.scenery.buildings.KeralaBuildingMeshGenerator
import com.bharatbussim.game.scenery.buildings.KeralaZone1KitBuilder
import com.bharatbussim.game.scenery.buildings.KeralaZone2KitBuilder
import com.bharatbussim.game.scenery.buildings.KeralaZone3KitBuilder
import com.bharatbussim.game.scenery.buildings.KeralaZone4KitBuilder
import com.bharatbussim.game.scenery.buildings.KeralaZone5KitBuilder
import com.bharatbussim.game.scenery.props.KeralaPropsMeshGenerator
import com.bharatbussim.game.scenery.signs.KeralaScenerySignBaker
import com.bharatbussim.game.scenery.terminals.BusTerminalsWorldProvider
import com.bharatbussim.game.scenery.trees.KeralaTreeMeshGenerator
import com.bharatbussim.game.scenery.trees.KeralaTreeSpeciesCatalog
import com.bharatbussim.game.ui.KuthiranTunnelEnvironmentSystem
import com.bharatbussim.game.ui.isPointClearOfAllRoads
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.floor
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.sin

/**
 * Unified Production Kerala World Scenery Content Provider.
 *
 * Combines:
 * 1. All 66 4-sided Kerala architectural buildings, 29 street props, and 64 bilingual Malayalam+English
 *    signage layers placed by [KeralaScenerySeededPlacer] using the 14 town-distinct [KeralaTownProfiles].
 * 2. All 27-species dense roadside tree corridors, understory ground cover, paddy bunds, and
 *    overlapping far-horizon canopy walls from [KeralaTreeCorridorProvider], cleanly masked around
 *    every town building footprint and footpath slab so zero foliage ever pokes through walls or roads.
 */
internal object KeralaWorldSceneryProvider : SceneryContentProvider {

    override val providerName: String = "KeralaWorldScenery"

    private const val BLDG_CELL_M = 28.0f
    private const val INV_BLDG_CELL = 1.0f / BLDG_CELL_M

    @Volatile
    private var cachedWorld: WorldPlacement? = null

    @Volatile
    private var cachedAssets: Map<String, SceneryModelAsset>? = null

    internal data class WorldPlacement(
        val roads: List<ThrissurOsmRoad>,
        val bundle: SceneryContentBundle,
        val colliders: List<CircleObstacleInput>,
        val buildingObbs: List<ObbObstacleInput>,
        val prebucketedChunks: HashMap<Long, ArrayList<SceneryInstance>>? = null
    )

    internal fun clearCacheForTests() {
        cachedWorld = null
        cachedAssets = null
    }

    private data class BuildingMask(
        val cx: Float,
        val cz: Float,
        val halfX: Float,
        val halfZ: Float,
        val cosYaw: Float,
        val sinYaw: Float,
        val treesOnly: Boolean = false
    )

    fun getAllModelAssets(context: Context? = null): Map<String, SceneryModelAsset> {
        cachedAssets?.let { return it }
        synchronized(this) {
            cachedAssets?.let { return it }
            val merged = LinkedHashMap<String, SceneryModelAsset>(460)
            merged.putAll(KeralaTreeMeshGenerator.buildAllFloraModels())
            merged.putAll(KeralaBuildingMeshGenerator.buildAllBuildingModels())
            merged.putAll(KeralaZone1KitBuilder.buildAllZone1Models())
            merged.putAll(KeralaZone2KitBuilder.buildAllZone2Models())
            merged.putAll(KeralaZone3KitBuilder.buildAllZone3Models())
            merged.putAll(KeralaZone4KitBuilder.buildAllZone4Models())
            merged.putAll(KeralaZone5KitBuilder.buildAllZone5Models())
            merged.putAll(KeralaPropsMeshGenerator.buildAllPropModels())
            merged.putAll(KeralaScenerySignBaker.buildAllSignModels())
            runCatching {
                merged.putAll(BusTerminalsWorldProvider.buildAllTerminalModels(context))
            }.onFailure { t ->
                runCatching { android.util.Log.e("KeralaWorldScenery", "Terminal models unavailable; continuing without compiled terminal .bin meshes", t) }
            }
            merged.putAll(KeralaMedianPropsAndFloraBuilder.buildAllMedianModels())
            cachedAssets = merged
            return merged
        }
    }

    override fun buildContent(roads: List<ThrissurOsmRoad>): SceneryContentBundle = resolveWorld(roads).bundle

    fun loadOrBuildWithCache(context: Context?, roads: List<ThrissurOsmRoad>): WorldPlacement {
        cachedWorld?.let { if (it.roads === roads) return it }
        if (roads.isEmpty()) {
            return WorldPlacement(roads, SceneryContentBundle(getAllModelAssets(context), emptyList()), emptyList(), emptyList())
        }
        if (StartupBinaryCache.isEnabled) {
            val hash = WorldBakeSerializer.computeWorldSceneryInputHash(context, includeTerminalBin = true)
            val payload = StartupBinaryCache.loadValidatedPayload(
                context = context,
                fileName = WorldBakeSerializer.FILE_WORLD_SCENERY,
                expectedVersion = WorldBakeSerializer.VERSION_WORLD_SCENERY,
                expectedInputHash = hash
            )
            if (payload != null) {
                val baked = runCatching { WorldBakeSerializer.deserializeWorldScenery(payload) }.getOrNull()
                val hasCompiledTerminals = baked != null && BusTerminalRegistry.allTerminals().all {
                    baked.assets.containsKey("term_${it.id.substringBefore('_')}_building_v2")
                }
                if (baked != null && hasCompiledTerminals && baked.instances.isNotEmpty() && baked.assets.isNotEmpty()) {
                    synchronized(this) {
                        cachedAssets = baked.assets
                        val wp = WorldPlacement(
                            roads = roads,
                            bundle = SceneryContentBundle(baked.assets, baked.instances),
                            colliders = baked.propAndTreeColliders,
                            buildingObbs = baked.buildingObbs,
                            prebucketedChunks = baked.chunkBuckets
                        )
                        cachedWorld = wp
                        return wp
                    }
                }
            }
            val built = resolveWorld(roads, context)
            runCatching {
                WorldBakeSerializer.writeWorldSceneryToCache(
                    context = context,
                    fileName = WorldBakeSerializer.FILE_WORLD_SCENERY,
                    version = WorldBakeSerializer.VERSION_WORLD_SCENERY,
                    inputHash = hash,
                    assets = built.bundle.assets,
                    instances = built.bundle.instances,
                    buildingObbs = built.buildingObbs,
                    propAndTreeColliders = built.colliders
                )
            }
            return built
        }
        return resolveWorld(roads, context)
    }

    private fun resolveWorld(roads: List<ThrissurOsmRoad>, context: Context? = null): WorldPlacement {
        cachedWorld?.let { if (it.roads === roads) return it }
        synchronized(this) {
            cachedWorld?.let { if (it.roads === roads) return it }

            val allAssets = getAllModelAssets(context)
            if (roads.isEmpty()) {
                return WorldPlacement(roads, SceneryContentBundle(allAssets, emptyList()), emptyList(), emptyList())
            }

            // Keep flat lowland filler out of the cut slopes and across close return legs.
            val lowland = roads.filterNot { it.id == "ROAD_GHAT_NH85" || it.id.contains("GHAT_MUNNAR") || it.id.startsWith("ROAD_PALAKKAD_") }
            val townPlacement = KeralaScenerySeededPlacer.ensureArchitectureAndPropsBuilt(
                lowland.filterNot { it.id.startsWith("ROAD_GHAT_") })
            val ghatInstances = ArrayList<SceneryInstance>()
            val ghatObbs = ArrayList<ObbObstacleInput>()
            if (roads.any { it.id == "ROAD_GHAT_NH85" }) {
                GhatSettlements.populate(allAssets, ghatInstances, ghatObbs)
            }
            if (roads.any { it.id.startsWith("ROAD_PALAKKAD_") }) {
                GhatSettlements.populate(allAssets, ghatInstances, ghatObbs, GhatSettlements.PALAKKAD_FILE)
            }
            val treeCorridor = KeralaTreeCorridorProvider.buildContent(lowland)
            val landUse = KeralaRoadLandUseMap.buildOrGet(lowland)
            val terminalsWorld = runCatching {
                BusTerminalsWorldProvider.ensureBuilt(context)
            }.onFailure { t ->
                runCatching { android.util.Log.e("KeralaWorldScenery", "Terminal world bundle unavailable; continuing without compiled terminal .bin instances", t) }
            }.getOrElse {
                com.bharatbussim.game.scenery.terminals.BusTerminalsWorldBundle(
                    models = emptyMap(),
                    instances = emptyList(),
                    buildingObbs = emptyList(),
                    circleObstacles = emptyList(),
                    signatures = emptyMap()
                )
            }

            // Build spatial mask from all placed buildings & terminal compound walls + road segment grid so ZERO trees
            // (including Zone 1..5 kit trees & corridor foliage) ever clip into buildings or terminal walls!
            val allMaskObbs = ArrayList<ObbObstacleInput>(townPlacement.buildingObbs.size + terminalsWorld.buildingObbs.size)
            allMaskObbs.addAll(townPlacement.buildingObbs)
            allMaskObbs.addAll(terminalsWorld.buildingObbs)
            allMaskObbs.addAll(ghatObbs)
            val maskGrid = buildBuildingMaskGrid(allMaskObbs, townPlacement.instances)
            val roadSegGrid = KeralaTreeCorridorProvider.buildRoadSegmentGrid(roads)

            val combined = ArrayList<SceneryInstance>(
                townPlacement.instances.size + treeCorridor.instances.size
            )
            fun crownClearance(inst: SceneryInstance): Float {
                val asset = allAssets.getValue(inst.modelId)
                val lean = hypot(inst.leanX, inst.leanZ) * asset.heightY
                return max(2.2f, (max(asset.halfX, asset.halfZ) + lean) * inst.scale + 0.35f)
            }

            for (i in 0 until townPlacement.instances.size) {
                val inst = townPlacement.instances[i]
                if (inst.modelId.startsWith("sign_board_L") || inst.modelId.startsWith("sign_banner_L")) continue
                val inInnerMaidan = hypot(inst.cx - 3.1f, inst.cz - 18.0f) < 56f
                if (inst.modelId.startsWith("tree_") || inst.modelId.startsWith("flora_far_")) {
                    if (KuthiranTunnelEnvironmentSystem.ownsApproachLandscape(inst.cx, inst.cz)) continue
                    if (landUse.isDevelopedStreetAt(inst.cx, inst.cz)) continue
                }
                if (inst.modelId.startsWith("tree_")) {
                    val bldgMargin = if (inInnerMaidan) 0.15f else crownClearance(inst)
                    if (!isClearOfBuildingMasks(inst.cx, inst.cz, bldgMargin, maskGrid, isTree = true)) continue
                    if (inst.baseY <= 10f &&
                        (!isPointClearOfAllRoads(inst.cx, inst.cz, roads, 0.25f) ||
                            !KeralaTreeCorridorProvider.isClearOfRoadGrid(inst.cx, inst.cz, 0.15f, roadSegGrid))) continue
                } else if (inst.modelId.startsWith("flora_") && !inst.modelId.startsWith("flora_far_") && inst.baseY <= 10.0f) {
                    val clutterMargin = if (inInnerMaidan) 0.15f else 1.52f
                    if (!isClearOfBuildingMasks(inst.cx, inst.cz, clutterMargin, maskGrid)) continue
                }
                combined.add(inst)
            }

            for (i in 0 until treeCorridor.instances.size) {
                val inst = treeCorridor.instances[i]
                val isTree = inst.modelId.startsWith("tree_")
                val isFarBackdrop = inst.modelId.startsWith("flora_far_")
                if (isTree || isFarBackdrop) {
                    if (KuthiranTunnelEnvironmentSystem.ownsApproachLandscape(inst.cx, inst.cz)) continue
                    if (landUse.isDevelopedStreetAt(inst.cx, inst.cz)) continue
                }
                if (isFarBackdrop) {
                    combined.add(inst)
                    continue
                }
                val clearanceM = if (isTree) crownClearance(inst) else 1.52f
                if (isClearOfBuildingMasks(inst.cx, inst.cz, clearanceM, maskGrid, isTree = isTree)) {
                    combined.add(inst)
                }
            }

            val treeLocations = HashSet<Pair<Float, Float>>()
            val relocatedTrees = HashMap<Pair<Float, Float>, Pair<Float, Float>>()
            // First identify crowns that contact the paved strip at the widened Sakthan approach.
            val changedEdgeGrid = KeralaTreeCorridorProvider.buildRoadSegmentGrid(
                roads.filter { it.id == "ROAD_SAKTHAN_TO_SWARAJ" },
                pavedOnly = true
            )
            val roadSigns = KeralaTreeCorridorProvider.buildSignClearanceCircles(roads)
            val junctions = ThrissurRoadRepository.getJunctionBellmouths()
            val merges = ThrissurRoadRepository.getMergeGores()
            val roadEnds = ThrissurRoadRepository.getRoadEndCaps()
            for (i in combined.indices) {
                val tree = combined[i]
                if (!tree.modelId.startsWith("tree_")) continue
                val original = tree.cx to tree.cz
                val crown = crownClearance(tree)
                val position = if (tree.baseY <= 10f &&
                    !KeralaTreeCorridorProvider.isClearOfRoadGrid(tree.cx, tree.cz, crown, changedEdgeGrid)
                ) {
                    KeralaTreeCorridorProvider.relocateCrownOutsideRoad(tree.cx, tree.cz, crown, roadSegGrid)
                } else null
                if (position != null &&
                    !landUse.isDevelopedStreetAt(position.first, position.second) &&
                    isClearOfBuildingMasks(position.first, position.second, crown, maskGrid, isTree = true) &&
                    KeralaTreeCorridorProvider.isClearOfJunctions(position.first, position.second, crown, junctions, merges, roadEnds) &&
                    KeralaTreeCorridorProvider.isClearOfSigns(position.first, position.second, roadSigns) &&
                    KeralaTreeCorridorProvider.isClearOfPreservedLandmarks(position.first, position.second, allowPaddyZone = false) &&
                    !KeralaGroundHeightSampler.isOverBridgeEmbankmentOrWater(position.first, position.second, crown)
                ) {
                    val (x, z) = position
                    combined[i] = tree.copy(cx = x, cz = z, baseY = KeralaGroundHeightSampler.sampleTreeBaseY(x, z))
                    relocatedTrees[original] = position
                    treeLocations.add(position)
                } else {
                    treeLocations.add(original)
                }
            }
            val colliders = ArrayList<CircleObstacleInput>()
            for (obstacle in townPlacement.treeCircles + KeralaTreeCorridorProvider.getTreeTrunkColliders(lowland)) {
                if (obstacle.material != ImpactMaterial.TREE_WOOD) {
                    colliders.add(obstacle)
                    continue
                }
                val position = obstacle.cx to obstacle.cz
                val moved = relocatedTrees[position]
                if (moved != null) {
                    colliders.add(obstacle.copy(cx = moved.first, cz = moved.second))
                } else if (position in treeLocations) {
                    colliders.add(obstacle)
                }
            }
            fillRoadsideGaps(lowland, maskGrid, roadSegGrid, allAssets, combined, colliders)
            if (roads.any { it.id == "ROAD_GHAT_NH85" }) {
                GhatRelief.plant(combined, allAssets)
            }
            if (roads.any { it.id.startsWith("ROAD_PALAKKAD_") }) {
                GhatRelief.plantPalakkad(combined, allAssets)
            }

            val combinedBuildingObbs = ArrayList<ObbObstacleInput>(townPlacement.buildingObbs.size + terminalsWorld.buildingObbs.size + 256)
            combinedBuildingObbs.addAll(townPlacement.buildingObbs)
            combinedBuildingObbs.addAll(terminalsWorld.buildingObbs)
            combinedBuildingObbs.addAll(ghatObbs)
            combined.addAll(ghatInstances)
            val (medianInstances, medianColliders) = KeralaMedianPropsAndFloraBuilder.buildMedianInstancesAndColliders(roads, allAssets)
            combined.addAll(medianInstances)
            colliders.addAll(medianColliders)

            combined.addAll(terminalsWorld.instances)
            colliders.addAll(terminalsWorld.circleObstacles)

            // Authoritative PlacementGuard audit across all merged world instances against RoadReservation
            val reservation = com.bharatbussim.game.model.RoadReservation.buildOrGet(roads)
            val filteredCombined = ArrayList<SceneryInstance>(combined.size)
            val rejectedKeys = HashSet<Long>(2048)
            val adjustedPos = HashMap<Long, Pair<Float, Float>>(2048)
            fun posKey(x: Float, z: Float): Long =
                (floor(x * 4f).toLong() shl 32) or (floor(z * 4f).toLong() and 0xFFFFFFFFL)

            var lastParentOld: SceneryInstance? = null
            var lastParentNew: SceneryInstance? = null
            var lastParentRejected = false

            for (i in 0 until combined.size) {
                val inst = combined[i]
                val asset = allAssets[inst.modelId]
                val cat = PlacementGuard.classifyModel(inst.modelId)
                val isAttachedUpperSign = (inst.modelId.startsWith("sign_fascia_") && inst.baseY >= 2.00f) ||
                    ((inst.modelId.startsWith("sign_hoarding_") || inst.modelId.startsWith("sign_bus_board_")) &&
                        inst.baseY >= 2.60f)

                if (isAttachedUpperSign) {
                    val pOld = lastParentOld
                    if (pOld != null && hypot(inst.cx - pOld.cx, inst.cz - pOld.cz) <= 18.0f) {
                        if (lastParentRejected) {
                            rejectedKeys.add(posKey(inst.cx, inst.cz))
                            continue
                        }
                        val pNew = lastParentNew
                        if (pNew != null && (pNew.cx != pOld.cx || pNew.cz != pOld.cz || pNew.baseY != pOld.baseY || pNew.yawRad != pOld.yawRad)) {
                            val dYaw = pNew.yawRad - pOld.yawRad
                            val cosD = cos(dYaw)
                            val sinD = sin(dYaw)
                            val rx = inst.cx - pOld.cx
                            val rz = inst.cz - pOld.cz
                            val shiftedInst = inst.copy(
                                cx = pNew.cx + (rx * cosD - rz * sinD),
                                baseY = inst.baseY + (pNew.baseY - pOld.baseY),
                                cz = pNew.cz + (rx * sinD + rz * cosD),
                                yawRad = inst.yawRad + dYaw
                            )
                            filteredCombined.add(shiftedInst)
                            continue
                        }
                    }
                }

                val isMedian = inst.modelId.startsWith("median_")
                val sysName = when {
                    isMedian -> "KeralaMedianPropsAndFloraBuilder"
                    inst.modelId.startsWith("term_") -> "BusTerminalsWorldProvider"
                    inst.modelId.startsWith("tree_") || inst.modelId.startsWith("flora_") -> "KeralaTreeCorridorProvider"
                    else -> "KeralaScenerySeededPlacer"
                }
                val isParentStructure = cat == PlacementCategory.BUILDING_SHOP ||
                    cat == PlacementCategory.SMALL_STALL_HUT ||
                    cat == PlacementCategory.BUS_SHELTER ||
                    cat == PlacementCategory.LANDMARK

                val decision = PlacementGuard.tryPlace(
                    type = cat,
                    footprint = com.bharatbussim.game.model.ReservationFootprintObb(
                        cx = inst.cx,
                        cz = inst.cz,
                        halfX = inst.halfX,
                        halfZ = inst.halfZ,
                        yawRad = inst.yawRad,
                        baseY = inst.baseY,
                        heightY = (asset?.heightY ?: 3.0f) * inst.scale
                    ),
                    height = (asset?.heightY ?: 3.0f) * inst.scale,
                    orientation = inst.yawRad,
                    context = PlacementContext(
                        systemName = sysName,
                        modelId = inst.modelId,
                        allowAdjust = true,
                        isPlantedMedian = isMedian
                    ),
                    reservation = reservation
                )
                when (decision) {
                    is PlacementDecision.Accepted -> {
                        filteredCombined.add(inst)
                        if (isParentStructure) {
                            lastParentOld = inst
                            lastParentNew = inst
                            lastParentRejected = false
                        }
                    }
                    is PlacementDecision.Adjusted -> {
                        val c = decision.correctedTransform
                        val newY = if (cat == PlacementCategory.TREE) {
                            KeralaGroundHeightSampler.sampleTreeBaseY(c.cx, c.cz)
                        } else {
                            KeralaGroundHeightSampler.samplePropBaseY(c.cx, c.cz)
                        }
                        adjustedPos[posKey(inst.cx, inst.cz)] = c.cx to c.cz
                        val adjustedInst = inst.copy(cx = c.cx, baseY = newY, cz = c.cz, yawRad = c.yawRad)
                        filteredCombined.add(adjustedInst)
                        if (isParentStructure) {
                            lastParentOld = inst
                            lastParentNew = adjustedInst
                            lastParentRejected = false
                        }
                    }
                    is PlacementDecision.Rejected -> {
                        rejectedKeys.add(posKey(inst.cx, inst.cz))
                        if (isParentStructure) {
                            lastParentOld = inst
                            lastParentNew = null
                            lastParentRejected = true
                        }
                    }
                }
            }

            // Keep colliders and building OBBs synchronized with PlacementGuard removals/adjustments
            val filteredColliders = ArrayList<CircleObstacleInput>(colliders.size)
            for (c in colliders) {
                val k = posKey(c.cx, c.cz)
                if (k in rejectedKeys) continue
                val moved = adjustedPos[k]
                if (moved != null) {
                    filteredColliders.add(c.copy(cx = moved.first, cz = moved.second))
                } else {
                    filteredColliders.add(c)
                }
            }
            val filteredObbs = ArrayList<ObbObstacleInput>(combinedBuildingObbs.size)
            for (o in combinedBuildingObbs) {
                val k = posKey(o.cx, o.cz)
                if (k in rejectedKeys) continue
                val moved = adjustedPos[k]
                if (moved != null) {
                    filteredObbs.add(o.copy(cx = moved.first, cz = moved.second))
                } else {
                    filteredObbs.add(o)
                }
            }

            KeralaRoadsideGapFiller.fillAllBlankRoadsides(
                roads = lowland,
                assets = allAssets,
                instances = filteredCombined,
                buildingObbs = filteredObbs,
                propAndTreeColliders = filteredColliders,
                reservation = reservation
            )

            purgeBuildingOverlappingWalls(filteredCombined, filteredObbs, filteredColliders, allAssets)

            // Guarantee zero legacy Thrissur building OBBs or instances ever block any Palakkad core road
            // (e.g., legacy Wadakkanchery town shops sitting across the SH 74 Thiruvilwamala turn at Z=2240).
            val palakkadCoreRoads = roads.filter { it.id.startsWith("ROAD_PALAKKAD_") && !it.id.contains("_TERMINAL_") }
            if (palakkadCoreRoads.isNotEmpty()) {
                val blockedObbs = HashSet<Long>()
                fun overlapsPalakkadCore(cx: Float, cz: Float, halfX: Float, halfZ: Float, cosY: Float, sinY: Float): Boolean {
                    val margin = maxOf(halfX, halfZ) + 2.5f
                    for (r in palakkadCoreRoads) {
                        val hw = r.widthM * 0.5f + margin
                        val hwSq = hw * hw
                        val frames = r.frames
                        for (fi in frames.indices step 2) {
                            val p = frames[fi].pos
                            val dx = p.x - cx
                            val dz = p.z - cz
                            if (dx * dx + dz * dz > hwSq * 1.4f) continue
                            val lx = kotlin.math.abs(dx * cosY + dz * sinY)
                            val lz = kotlin.math.abs(-dx * sinY + dz * cosY)
                            val pad = r.widthM * 0.5f + 1.5f
                            if (lx < halfX + pad && lz < halfZ + pad) return true
                        }
                    }
                    return false
                }
                filteredObbs.removeAll { o ->
                    val drop = !o.label.contains("_bus_stand_") &&
                        overlapsPalakkadCore(o.cx, o.cz, o.halfX, o.halfZ, o.cosYaw, o.sinYaw)
                    if (drop) blockedObbs.add(posKey(o.cx, o.cz))
                    drop
                }
                filteredCombined.removeAll { inst ->
                    !inst.modelId.startsWith("term_") &&
                        !inst.modelId.startsWith("tree_") &&
                        !inst.modelId.startsWith("flora_") &&
                        (posKey(inst.cx, inst.cz) in blockedObbs ||
                            overlapsPalakkadCore(inst.cx, inst.cz, inst.halfX, inst.halfZ, cos(inst.yawRad), sin(inst.yawRad)))
                }
            }

            // Last pass also catches trees inserted by the gap filler and adjusted placements.
            val frontages = buildBuildingMaskGrid(filteredObbs.map {
                it.copy(halfX = it.halfX + 1.5f, halfZ = it.halfZ + 10f)
            }, emptyList())
            val removedTrees = HashSet<Long>()
            filteredCombined.removeAll { tree ->
                val remove = (tree.modelId.startsWith("tree_") || tree.modelId.startsWith("flora_far_")) &&
                    !isClearOfBuildingMasks(tree.cx, tree.cz, maxOf(tree.halfX, tree.halfZ, 3f), frontages, true)
                if (remove) removedTrees.add(posKey(tree.cx, tree.cz))
                remove
            }
            filteredColliders.removeAll { posKey(it.cx, it.cz) in removedTrees }
            KeralaRoadsideCoverageAnalyser.invalidateCache()

            return WorldPlacement(
                roads = roads,
                bundle = SceneryContentBundle(allAssets, filteredCombined),
                colliders = filteredColliders,
                buildingObbs = filteredObbs
            ).also { cachedWorld = it }
        }
    }

    fun getBuildingColliders(roads: List<ThrissurOsmRoad>): List<ObbObstacleInput> {
        if (roads.isEmpty()) return emptyList()
        return resolveWorld(roads).buildingObbs
    }

    fun getPropAndTreeColliders(roads: List<ThrissurOsmRoad>): List<CircleObstacleInput> =
        if (roads.isEmpty()) emptyList() else resolveWorld(roads).colliders

    private fun fillRoadsideGaps(
        roads: List<ThrissurOsmRoad>,
        buildingMasks: HashMap<Long, ArrayList<BuildingMask>>,
        roadGrid: HashMap<Long, ArrayList<KeralaTreeCorridorProvider.RoadClearSeg>>,
        assets: Map<String, SceneryModelAsset>,
        instances: MutableList<SceneryInstance>,
        colliders: MutableList<CircleObstacleInput>
    ) {
        val frontages = instances.filter { it.modelId.startsWith("bldg_") }.map {
            ObbObstacleInput(it.cx, it.cz, cos(it.yawRad), sin(it.yawRad), it.halfX, it.halfZ,
                ImpactMaterial.CONCRETE_BUILDING, it.modelId)
        }
        val frontageGrid = buildBuildingMaskGrid(frontages, emptyList())
        val signs = KeralaTreeCorridorProvider.buildSignClearanceCircles(roads)
        val junctions = ThrissurRoadRepository.getJunctionBellmouths()
        val mergeGores = ThrissurRoadRepository.getMergeGores()
        val endCaps = ThrissurRoadRepository.getRoadEndCaps()
        val treeGrid = HashMap<Long, MutableList<SceneryInstance>>()
        fun registerTree(tree: SceneryInstance) {
            val gx = floor(tree.cx * INV_BLDG_CELL).toInt()
            val gz = floor(tree.cz * INV_BLDG_CELL).toInt()
            treeGrid.getOrPut(packCell(gx, gz)) { ArrayList() }.add(tree)
        }
        for (tree in instances) {
            if (tree.modelId.startsWith("tree_")) registerTree(tree)
        }

        fun hasTreeOnVerge(x: Float, z: Float, nx: Float, nz: Float): Boolean {
            val gx = floor(x * INV_BLDG_CELL).toInt()
            val gz = floor(z * INV_BLDG_CELL).toInt()
            for (cx in (gx - 1)..(gx + 1)) {
                for (cz in (gz - 1)..(gz + 1)) {
                    val trees = treeGrid[packCell(cx, cz)] ?: continue
                    for (tree in trees) {
                        val dx = tree.cx - x
                        val dz = tree.cz - z
                        if (dx * nx + dz * nz in -3.5f..4f && abs(dx * nz - dz * nx) <= 6.5f) return true
                    }
                }
            }
            return false
        }

        val speciesIds = listOf("coconut_palm", "jackfruit", "mango", "neem")
        val setbacks = floatArrayOf(4f, 6f, 9f, 12f, 16f, 21f, 27f, 35f, 44f, 58f, 76f)
        for (road in roads) {
            if (road.frames.size < 2 || road.id.endsWith("_TUBE")) continue
            val rng = DeterministicRng(road.id.hashCode().toLong() xor 28193L)
            val end = road.frames.last().cumulativeDist
            for (side in intArrayOf(-1, 1)) {
                var distance = 0f
                while (distance < end + 2f) {
                    val f = KeralaTreeCorridorProvider.interpolateFrameAtDist(road.frames, distance.coerceAtMost(end))
                    distance += 2f
                    val nx = f.right.x * side
                    val nz = f.right.z * side
                    val shoulder = KeralaTreeCorridorProvider.computeOuterShoulderOffsetM(road, f)
                    val probeX = f.pos.x + nx * (shoulder + 6f)
                    val probeZ = f.pos.z + nz * (shoulder + 6f)
                    if (hasTreeOnVerge(probeX, probeZ, nx, nz) ||
                        !isClearOfBuildingMasks(probeX, probeZ, 5f, frontageGrid)) continue

                    val species = KeralaTreeSpeciesCatalog.byId.getValue(speciesIds[rng.nextInt(speciesIds.size)])
                    val model = KeralaTreeSpeciesCatalog.modelId(species.id, rng.nextInt(KeralaTreeSpeciesCatalog.VARIANTS_PER_SPECIES))
                    val preferredScale = rng.range(0.84f, 1.06f)
                    val asset = assets.getValue(model)
                    val radius = max(asset.halfX, asset.halfZ)
                    for (setback in setbacks) {
                        val x = f.pos.x + nx * (shoulder + setback)
                        val z = f.pos.z + nz * (shoulder + setback)
                        if (hasTreeOnVerge(x, z, nx, nz)) break
                        val scale = if (setback <= 12f) minOf(preferredScale, 4.4f / radius) else preferredScale
                        val crown = radius * scale
                        if (!isClearOfBuildingMasks(x, z, crown + 0.5f, buildingMasks, isTree = true) ||
                            !KeralaTreeCorridorProvider.isClearOfRoadGrid(x, z, crown + 0.25f, roadGrid) ||
                            !isPointClearOfAllRoads(x, z, roads, 0.25f) ||
                            !KeralaTreeCorridorProvider.isClearOfJunctions(x, z, 2.5f, junctions, mergeGores, endCaps) ||
                            !KeralaTreeCorridorProvider.isClearOfSigns(x, z, signs) ||
                            !KeralaTreeCorridorProvider.isClearOfPreservedLandmarks(x, z, allowPaddyZone = false) ||
                            KeralaGroundHeightSampler.isOverBridgeEmbankmentOrWater(x, z, 2.5f)) continue

                        val tree = SceneryInstance(
                            model, x, KeralaGroundHeightSampler.sampleTreeBaseY(x, z), z, rng.range(0f, 6.283185f),
                            scale, species.leafTintR, species.leafTintG, species.leafTintB, crown, crown
                        )
                        instances.add(tree)
                        registerTree(tree)
                        colliders.add(CircleObstacleInput(x, z, (species.trunkRadiusM * scale).coerceAtLeast(0.24f),
                            ImpactMaterial.TREE_WOOD, species.commonName))
                        break
                    }
                }
            }
        }
    }

    private fun buildBuildingMaskGrid(
        obbs: List<ObbObstacleInput>,
        instances: List<SceneryInstance>
    ): HashMap<Long, ArrayList<BuildingMask>> {
        val grid = HashMap<Long, ArrayList<BuildingMask>>(1024)
        fun addMask(mask: BuildingMask, r: Float) {
            val gx0 = floor((mask.cx - r) * INV_BLDG_CELL).toInt()
            val gx1 = floor((mask.cx + r) * INV_BLDG_CELL).toInt()
            val gz0 = floor((mask.cz - r) * INV_BLDG_CELL).toInt()
            val gz1 = floor((mask.cz + r) * INV_BLDG_CELL).toInt()
            for (gx in gx0..gx1) {
                for (gz in gz0..gz1) {
                    grid.getOrPut(packCell(gx, gz)) { ArrayList(6) }.add(mask)
                }
            }
        }
        for (o in obbs) {
            val r = hypot(o.halfX, o.halfZ) + 2.5f
            addMask(BuildingMask(o.cx, o.cz, o.halfX, o.halfZ, o.cosYaw, o.sinYaw), r)
        }
        // Also mask roadside shop/vendor props & footpaths so corridor understory doesn't pop through stalls
        // (excluding intentional non-building Maidan stone platforms/bollards/lamps that anchor Maidan trees)
        val nonSuppressingMaidanFeatures = setOf(
            "z1_maidan_aalthara",
            "z1_maidan_chuttumathil_arc",
            "z1_swaraj_bollard",
            "z1_kulam_corner_lamp",
            "z1_park_bench",
            "z1_temple_chuttumathil",
            "z1_temple_kodimaram",
            "z1_temple_deepastambham"
        )
        for (i in 0 until instances.size) {
            val inst = instances[i]
            if (inst.modelId in nonSuppressingMaidanFeatures) continue
            if (inst.modelId.startsWith(KeralaScenerySignBaker.STREET_FASCIA_PREFIX)) {
                // Leave the space between the illuminated fascia and curb open to drivers.
                val c = cos(inst.yawRad)
                val s = sin(inst.yawRad)
                val halfX = inst.halfX + 1.5f
                val halfZ = 4.5f
                val r = hypot(halfX, halfZ) + 2.5f
                addMask(BuildingMask(inst.cx + s * halfZ, inst.cz - c * halfZ, halfX, halfZ, c, s, treesOnly = true), r)
                continue
            }
            if (inst.modelId.startsWith("prop_bus") ||
                inst.modelId.startsWith("prop_market") ||
                inst.modelId.startsWith("prop_harbour") ||
                inst.modelId.startsWith("prop_timber") ||
                inst.modelId.startsWith("prop_rural_pond") ||
                inst.modelId.startsWith("z1_") ||
                inst.modelId.startsWith("z2_mannuthy_") ||
                inst.modelId.startsWith("z2_kuthiran_forest_tea") ||
                inst.modelId.startsWith("z3_ollur_") ||
                inst.modelId.startsWith("z3_paliyekkara_") ||
                inst.modelId.startsWith("z3_nh544_") ||
                inst.modelId.startsWith("z3_chalakudy_") ||
                inst.modelId.startsWith("z4_") ||
                inst.modelId.startsWith("z5_")
            ) {
                val r = hypot(inst.halfX, inst.halfZ) + 2.5f
                val mask = BuildingMask(
                    inst.cx, inst.cz, inst.halfX, inst.halfZ,
                    cos(inst.yawRad), sin(inst.yawRad)
                )
                addMask(mask, r)
            }
        }
        return grid
    }

    private fun isClearOfBuildingMasks(
        x: Float,
        z: Float,
        marginM: Float,
        grid: HashMap<Long, ArrayList<BuildingMask>>,
        isTree: Boolean = false
    ): Boolean {
        val minX = floor((x - marginM) * INV_BLDG_CELL).toInt()
        val maxX = floor((x + marginM) * INV_BLDG_CELL).toInt()
        val minZ = floor((z - marginM) * INV_BLDG_CELL).toInt()
        val maxZ = floor((z + marginM) * INV_BLDG_CELL).toInt()
        for (gx in minX..maxX) {
            for (gz in minZ..maxZ) {
                val list = grid[packCell(gx, gz)] ?: continue
                for (i in 0 until list.size) {
                    val m = list[i]
                    if (m.treesOnly && !isTree) continue
                    val dx = x - m.cx
                    val dz = z - m.cz
                    val lx = dx * m.cosYaw + dz * m.sinYaw
                    val lz = -dx * m.sinYaw + dz * m.cosYaw
                    val gapX = max(0f, abs(lx) - m.halfX)
                    val gapZ = max(0f, abs(lz) - m.halfZ)
                    if (gapX * gapX + gapZ * gapZ <= marginM * marginM) {
                        return false
                    }
                }
            }
        }
        return true
    }

    internal data class LocalMeshBounds2D(
        val minX: Float,
        val maxX: Float,
        val minZ: Float,
        val maxZ: Float
    )

    internal fun computeExactMeshBoundsMap(assets: Map<String, SceneryModelAsset>): HashMap<String, LocalMeshBounds2D> {
        val out = HashMap<String, LocalMeshBounds2D>(assets.size)
        for ((id, asset) in assets) {
            val lod = asset.lod0
            val verts = lod.vertices
            val vCount = lod.vertexCount
            if (vCount <= 0 || verts.isEmpty()) {
                out[id] = LocalMeshBounds2D(-asset.halfX, asset.halfX, -asset.halfZ, asset.halfZ)
                continue
            }
            val stride = verts.size / vCount
            if (stride < 3) {
                out[id] = LocalMeshBounds2D(-asset.halfX, asset.halfX, -asset.halfZ, asset.halfZ)
                continue
            }
            var minX = Float.POSITIVE_INFINITY
            var maxX = Float.NEGATIVE_INFINITY
            var minZ = Float.POSITIVE_INFINITY
            var maxZ = Float.NEGATIVE_INFINITY
            var i = 0
            while (i + 2 < verts.size) {
                val vx = verts[i]
                val vz = verts[i + 2]
                if (vx < minX) minX = vx
                if (vx > maxX) maxX = vx
                if (vz < minZ) minZ = vz
                if (vz > maxZ) maxZ = vz
                i += stride
            }
            out[id] = if (minX.isFinite() && maxX.isFinite() && minZ.isFinite() && maxZ.isFinite()) {
                LocalMeshBounds2D(
                    minX = minOf(minX, -asset.halfX),
                    maxX = maxOf(maxX, asset.halfX),
                    minZ = minOf(minZ, -asset.halfZ),
                    maxZ = maxOf(maxZ, asset.halfZ)
                )
            } else {
                LocalMeshBounds2D(-asset.halfX, asset.halfX, -asset.halfZ, asset.halfZ)
            }
        }
        return out
    }

    internal fun isBuildingOrStructureModel(modelId: String): Boolean {
        if (modelId == KeralaPropsMeshGenerator.MODEL_STREET_PARTY_WALL ||
            modelId == KeralaPropsMeshGenerator.MODEL_COMPOUND_WALL_GATE
        ) return false
        return modelId.startsWith("bldg_") ||
            modelId.startsWith("prop_bus_stop_shelter") ||
            modelId.startsWith("prop_market_") ||
            modelId.startsWith("prop_wayside_shrine") ||
            modelId.startsWith("prop_kseb_transformer") ||
            (modelId.startsWith("term_") && !modelId.contains("apron") &&
                !modelId.contains("compound_wall") && !modelId.contains("street_light")) ||
            ((modelId.startsWith("z1_") || modelId.startsWith("z2_") || modelId.startsWith("z3_") ||
                modelId.startsWith("z4_") || modelId.startsWith("z5_")) &&
                !modelId.contains("bollard") && !modelId.contains("lamp") && !modelId.contains("bench") &&
                !modelId.contains("aalthara") && !modelId.contains("chuttumathil") && !modelId.contains("wall") &&
                !modelId.contains("tree") && !modelId.contains("sign") && !modelId.contains("post"))
    }

    internal fun isResidentialHomesteadModel(modelId: String): Boolean =
        modelId.startsWith("bldg_homestead_") || modelId.startsWith("bldg_gulf_house_")

    private data class VertexBounds3D(
        val minX: Float,
        val maxX: Float,
        val minY: Float,
        val maxY: Float,
        val minZ: Float,
        val maxZ: Float
    )

    private fun computeTrueVertexBoundsMap(assets: Map<String, SceneryModelAsset>): HashMap<String, VertexBounds3D> {
        val out = HashMap<String, VertexBounds3D>(assets.size)
        for ((id, asset) in assets) {
            val lod = asset.lod0
            val verts = lod.vertices
            val vCount = lod.vertexCount
            if (vCount <= 0 || verts.isEmpty()) {
                out[id] = VertexBounds3D(-asset.halfX, asset.halfX, 0f, asset.heightY, -asset.halfZ, asset.halfZ)
                continue
            }
            val stride = verts.size / vCount
            if (stride < 3) {
                out[id] = VertexBounds3D(-asset.halfX, asset.halfX, 0f, asset.heightY, -asset.halfZ, asset.halfZ)
                continue
            }
            var minX = Float.POSITIVE_INFINITY; var maxX = Float.NEGATIVE_INFINITY
            var minY = Float.POSITIVE_INFINITY; var maxY = Float.NEGATIVE_INFINITY
            var minZ = Float.POSITIVE_INFINITY; var maxZ = Float.NEGATIVE_INFINITY
            var i = 0
            while (i + 2 < verts.size) {
                val vx = verts[i]; val vy = verts[i + 1]; val vz = verts[i + 2]
                if (vx < minX) minX = vx; if (vx > maxX) maxX = vx
                if (vy < minY) minY = vy; if (vy > maxY) maxY = vy
                if (vz < minZ) minZ = vz; if (vz > maxZ) maxZ = vz
                i += stride
            }
            out[id] = if (minX.isFinite() && maxX.isFinite() && minZ.isFinite() && maxZ.isFinite()) {
                VertexBounds3D(minX, maxX, minY, maxY, minZ, maxZ)
            } else {
                VertexBounds3D(-asset.halfX, asset.halfX, 0f, asset.heightY, -asset.halfZ, asset.halfZ)
            }
        }
        return out
    }

    private fun isZoneKitNonBuildingSlabOrHoarding(modelId: String): Boolean =
        modelId == KeralaZone2KitBuilder.MODEL_KUTHIRAN_LATERITE_SLOPE ||
            modelId == KeralaZone2KitBuilder.MODEL_KUTHIRAN_ROCK_CUT ||
            modelId == KeralaZone3KitBuilder.MODEL_NH544_FLEX_HOARDING ||
            modelId == KeralaZone3KitBuilder.MODEL_OLLUR_ROB_WINGWALL ||
            modelId == KeralaZone3KitBuilder.MODEL_RIVER_REVETMENT ||
            modelId == KeralaZone4KitBuilder.MODEL_KOLE_PADDY_FLOODED ||
            modelId == KeralaZone4KitBuilder.MODEL_KOLE_PADDY_SPROUT_LUSH ||
            modelId == KeralaZone4KitBuilder.MODEL_KOLE_PADDY_GOLDEN ||
            modelId == KeralaZone5KitBuilder.MODEL_CVK_SEAWALL_BOATS_NETS

    private fun isZoneKitStructuralBuilding(modelId: String): Boolean {
        if (isZoneKitNonBuildingSlabOrHoarding(modelId)) return false
        return (modelId.startsWith("z1_") || modelId.startsWith("z2_") || modelId.startsWith("z3_") ||
            modelId.startsWith("z4_") || modelId.startsWith("z5_")) &&
            !modelId.contains("bollard") && !modelId.contains("lamp") && !modelId.contains("bench") &&
            !modelId.contains("aalthara") && !modelId.contains("chuttumathil") && !modelId.contains("wall") &&
            !modelId.contains("tree") && !modelId.contains("sign") && !modelId.contains("post") &&
            !modelId.contains("island") && !modelId.contains("highmast") && !modelId.contains("boulder") &&
            !modelId.contains("culvert") && !modelId.contains("track") && !modelId.contains("gantry") &&
            !modelId.contains("vallam") && !modelId.contains("lorry") && !modelId.contains("bridge") &&
            !modelId.contains("net") && !modelId.contains("quay") && !modelId.contains("kodimaram") &&
            !modelId.contains("deepastambham")
    }

    private data class WorldBox3D(
        val cx: Float,
        val cz: Float,
        val cosYaw: Float,
        val sinYaw: Float,
        val hx: Float,
        val hz: Float,
        val minY: Float,
        val maxY: Float,
        val instIndex: Int,
        val modelId: String
    )

    private fun purgeBuildingOverlappingWalls(
        instances: MutableList<SceneryInstance>,
        buildingObbs: MutableList<ObbObstacleInput>,
        colliders: MutableList<CircleObstacleInput>,
        assets: Map<String, SceneryModelAsset>
    ) {
        val exactBounds = computeExactMeshBoundsMap(assets)
        val trueBounds = computeTrueVertexBoundsMap(assets)

        fun worldBoxOf(inst: SceneryInstance, idx: Int): WorldBox3D {
            val tb = trueBounds[inst.modelId]
            val sx = inst.scale * inst.staticWidthScale
            val sz = inst.scale
            val minX = if (tb != null) tb.minX * sx else -inst.halfX
            val maxX = if (tb != null) tb.maxX * sx else inst.halfX
            val minZ = if (tb != null) tb.minZ * sz else -inst.halfZ
            val maxZ = if (tb != null) tb.maxZ * sz else inst.halfZ
            val lcx = (minX + maxX) * 0.5f
            val lcz = (minZ + maxZ) * 0.5f
            val hx = ((maxX - minX) * 0.5f).coerceAtLeast(0.05f)
            val hz = ((maxZ - minZ) * 0.5f).coerceAtLeast(0.05f)
            val c = cos(inst.yawRad)
            val s = sin(inst.yawRad)
            val wcx = inst.cx + lcx * c - lcz * s
            val wcz = inst.cz + lcx * s + lcz * c
            val minY = inst.baseY + (tb?.minY ?: 0f) * inst.scale
            val maxY = inst.baseY + (tb?.maxY ?: 3.0f) * inst.scale
            return WorldBox3D(wcx, wcz, c, s, hx, hz, minY, maxY, idx, inst.modelId)
        }

        fun worldExactBoxOf(inst: SceneryInstance, idx: Int): WorldBox3D {
            val eb = exactBounds[inst.modelId]
            val tb = trueBounds[inst.modelId]
            val sx = inst.scale * inst.staticWidthScale
            val sz = inst.scale
            val minX = if (eb != null) eb.minX * sx else -inst.halfX
            val maxX = if (eb != null) eb.maxX * sx else inst.halfX
            val minZ = if (eb != null) eb.minZ * sz else -inst.halfZ
            val maxZ = if (eb != null) eb.maxZ * sz else inst.halfZ
            val lcx = (minX + maxX) * 0.5f
            val lcz = (minZ + maxZ) * 0.5f
            val hx = ((maxX - minX) * 0.5f).coerceAtLeast(0.05f)
            val hz = ((maxZ - minZ) * 0.5f).coerceAtLeast(0.05f)
            val c = cos(inst.yawRad)
            val s = sin(inst.yawRad)
            val wcx = inst.cx + lcx * c - lcz * s
            val wcz = inst.cz + lcx * s + lcz * c
            val minY = inst.baseY + (tb?.minY ?: 0f) * inst.scale
            val maxY = inst.baseY + (tb?.maxY ?: (assets[inst.modelId]?.heightY ?: 3.0f)) * inst.scale
            return WorldBox3D(wcx, wcz, c, s, hx, hz, minY, maxY, idx, inst.modelId)
        }

        val acceptedZoneKitExactGrid = HashMap<Long, ArrayList<WorldBox3D>>(512)
        val acceptedBldgGrid = HashMap<Long, ArrayList<WorldBox3D>>(2048)
        val acceptedBldgExactGrid = HashMap<Long, ArrayList<WorldBox3D>>(2048)
        fun insertWorldBox(grid: HashMap<Long, ArrayList<WorldBox3D>>, b: WorldBox3D) {
            val r = hypot(b.hx, b.hz) + 2.5f
            val gx0 = floor((b.cx - r) * INV_BLDG_CELL).toInt()
            val gx1 = floor((b.cx + r) * INV_BLDG_CELL).toInt()
            val gz0 = floor((b.cz - r) * INV_BLDG_CELL).toInt()
            val gz1 = floor((b.cz + r) * INV_BLDG_CELL).toInt()
            for (gx in gx0..gx1) {
                for (gz in gz0..gz1) {
                    grid.getOrPut(packCell(gx, gz)) { ArrayList(6) }.add(b)
                }
            }
        }

        fun hitsWorldBoxGrid(
            grid: HashMap<Long, ArrayList<WorldBox3D>>,
            cx: Float, cz: Float, c: Float, s: Float, hx: Float, hz: Float, marginM: Float,
            excludeIdx: Int = -1,
            excludeNearRange: Int = 0
        ): WorldBox3D? {
            val r = hypot(hx, hz) + max(0f, marginM) + 2.5f
            val gx0 = floor((cx - r) * INV_BLDG_CELL).toInt()
            val gx1 = floor((cx + r) * INV_BLDG_CELL).toInt()
            val gz0 = floor((cz - r) * INV_BLDG_CELL).toInt()
            val gz1 = floor((cz + r) * INV_BLDG_CELL).toInt()
            for (gx in gx0..gx1) {
                for (gz in gz0..gz1) {
                    val list = grid[packCell(gx, gz)] ?: continue
                    for (j in 0 until list.size) {
                        val o = list[j]
                        if (excludeIdx >= 0 && kotlin.math.abs(o.instIndex - excludeIdx) <= excludeNearRange) continue
                        if (KeralaGroundHeightSampler.obbsOverlap2D(
                                cx, cz, c, s, hx, hz,
                                o.cx, o.cz, o.cosYaw, o.sinYaw, o.hx, o.hz,
                                marginM = marginM
                            )
                        ) return o
                    }
                }
            }
            return null
        }

        val removedIndices = BooleanArray(instances.size)
        val removedPoints = ArrayList<Pair<Float, Float>>(256)
        val removedHoardingCenters = ArrayList<Pair<Float, Float>>(16)
        val removedBusShelterCenters = ArrayList<Pair<Float, Float>>(32)

        // Pass 1: Lock in all curated Zone 1..5 structural buildings first (higher priority than generic shops)
        for (i in 0 until instances.size) {
            val inst = instances[i]
            if (isZoneKitStructuralBuilding(inst.modelId)) {
                insertWorldBox(acceptedZoneKitExactGrid, worldExactBoxOf(inst, i))
                insertWorldBox(acceptedBldgGrid, worldBoxOf(inst, i))
            }
        }

        // Pass 2: Accept all bldg_* that do NOT penetrate any curated Zone 1..5 building or another bldg_* body
        val acceptedBldgOnlyGrid = HashMap<Long, ArrayList<WorldBox3D>>(2048)
        for (i in 0 until instances.size) {
            val inst = instances[i]
            if (!inst.modelId.startsWith("bldg_")) continue
            val wb = worldBoxOf(inst, i)
            val wbe = worldExactBoxOf(inst, i)
            val hitZoneKit = hitsWorldBoxGrid(acceptedZoneKitExactGrid, wbe.cx, wbe.cz, wbe.cosYaw, wbe.sinYaw, wbe.hx, wbe.hz, marginM = 0.05f)
            val hitOtherBldg = hitZoneKit
                ?: hitsWorldBoxGrid(acceptedBldgExactGrid, wbe.cx, wbe.cz, wbe.cosYaw, wbe.sinYaw, wbe.hx, wbe.hz, marginM = -0.55f)
                ?: hitsWorldBoxGrid(acceptedBldgOnlyGrid, wb.cx, wb.cz, wb.cosYaw, wb.sinYaw, wb.hx, wb.hz, marginM = -0.45f)
            if (hitOtherBldg != null) {
                removedIndices[i] = true
                removedPoints.add(inst.cx to inst.cz)
                // Also drop immediately following attached fascia / rooftop hoarding signs belonging to this removed building
                var k = i + 1
                while (k < instances.size && k <= i + 4) {
                    val nxt = instances[k]
                    if ((nxt.modelId.startsWith("sign_fascia_") || nxt.modelId.startsWith("sign_hoarding_")) &&
                        hypot(nxt.cx - inst.cx, nxt.cz - inst.cz) <= hypot(wbe.hx, wbe.hz) + 4.5f
                    ) {
                        removedIndices[k] = true
                        k++
                    } else {
                        break
                    }
                }
            } else {
                insertWorldBox(acceptedBldgGrid, wb)
                insertWorldBox(acceptedBldgOnlyGrid, wb)
                insertWorldBox(acceptedBldgExactGrid, wbe)
            }
        }

        // Build front-sightline & OBB grids for compound-wall safety checks from surviving structures
        val obbGrid = HashMap<Long, ArrayList<ObbObstacleInput>>(2048)
        val bldgMeshGrid = HashMap<Long, ArrayList<ObbObstacleInput>>(2048)
        val commercialFrontGrid = HashMap<Long, ArrayList<ObbObstacleInput>>(2048)
        fun insert(grid: HashMap<Long, ArrayList<ObbObstacleInput>>, o: ObbObstacleInput) {
            val r = hypot(o.halfX, o.halfZ) + 2.5f
            val gx0 = floor((o.cx - r) * INV_BLDG_CELL).toInt()
            val gx1 = floor((o.cx + r) * INV_BLDG_CELL).toInt()
            val gz0 = floor((o.cz - r) * INV_BLDG_CELL).toInt()
            val gz1 = floor((o.cz + r) * INV_BLDG_CELL).toInt()
            for (gx in gx0..gx1) {
                for (gz in gz0..gz1) {
                    grid.getOrPut(packCell(gx, gz)) { ArrayList(6) }.add(o)
                }
            }
        }
        for (o in buildingObbs) insert(obbGrid, o)
        for (i in 0 until instances.size) {
            if (removedIndices[i]) continue
            val inst = instances[i]
            if (!isBuildingOrStructureModel(inst.modelId)) continue
            val b = exactBounds[inst.modelId]
            val sx = inst.scale * inst.staticWidthScale
            val sz = inst.scale
            val minX = if (b != null) minOf(b.minX * sx, -inst.halfX) else -inst.halfX
            val maxX = if (b != null) maxOf(b.maxX * sx, inst.halfX) else inst.halfX
            val minZ = if (b != null) minOf(b.minZ * sz, -inst.halfZ) else -inst.halfZ
            val maxZ = if (b != null) maxOf(b.maxZ * sz, inst.halfZ) else inst.halfZ
            val lcx = (minX + maxX) * 0.5f
            val lcz = (minZ + maxZ) * 0.5f
            val hx = (maxX - minX) * 0.5f
            val hz = (maxZ - minZ) * 0.5f
            val c = cos(inst.yawRad)
            val s = sin(inst.yawRad)
            val wcx = inst.cx + lcx * c - lcz * s
            val wcz = inst.cz + lcx * s + lcz * c
            insert(bldgMeshGrid, ObbObstacleInput(wcx, wcz, c, s, hx, hz, ImpactMaterial.CONCRETE_BUILDING, inst.modelId))
            if (inst.modelId.startsWith("bldg_")) {
                val frontDepth = if (isResidentialHomesteadModel(inst.modelId)) 2.8f else 15.0f
                val fzLocal = minZ - frontDepth * 0.5f
                val fcx = inst.cx + lcx * c - fzLocal * s
                val fcz = inst.cz + lcx * s + fzLocal * c
                val frontHx = (hx - 0.12f).coerceAtLeast(0.5f)
                insert(
                    commercialFrontGrid,
                    ObbObstacleInput(fcx, fcz, c, s, frontHx, frontDepth * 0.5f, ImpactMaterial.CONCRETE_BUILDING, "${inst.modelId}_front")
                )
            } else {
                val frontDepth = 10.0f
                val fzLocal = minZ - frontDepth * 0.5f
                val fcx = inst.cx + lcx * c - fzLocal * s
                val fcz = inst.cz + lcx * s + fzLocal * c
                insert(
                    commercialFrontGrid,
                    ObbObstacleInput(fcx, fcz, c, s, (hx - 0.12f).coerceAtLeast(0.5f), frontDepth * 0.5f, ImpactMaterial.CONCRETE_BUILDING, "${inst.modelId}_front")
                )
            }
        }

        fun hitsGrid(
            grid: HashMap<Long, ArrayList<ObbObstacleInput>>,
            cx: Float, cz: Float, c: Float, s: Float, hx: Float, hz: Float, marginM: Float
        ): Boolean {
            val r = hypot(hx, hz) + marginM + 2.5f
            val gx0 = floor((cx - r) * INV_BLDG_CELL).toInt()
            val gx1 = floor((cx + r) * INV_BLDG_CELL).toInt()
            val gz0 = floor((cz - r) * INV_BLDG_CELL).toInt()
            val gz1 = floor((cz + r) * INV_BLDG_CELL).toInt()
            for (gx in gx0..gx1) {
                for (gz in gz0..gz1) {
                    val list = grid[packCell(gx, gz)] ?: continue
                    for (j in 0 until list.size) {
                        val o = list[j]
                        if (KeralaGroundHeightSampler.obbsOverlap2D(
                                cx, cz, c, s, hx, hz,
                                o.cx, o.cz, o.cosYaw, o.sinYaw, o.halfX, o.halfZ,
                                marginM = marginM
                            )
                        ) return true
                    }
                }
            }
            return false
        }

        // Pass 3: Purge all party walls, invalid compound walls, overlapping zone-kit slabs/hoardings/paddy plots, and building-clipping props
        for (i in 0 until instances.size) {
            if (removedIndices[i]) continue
            val inst = instances[i]
            val id = inst.modelId

            if (id == KeralaPropsMeshGenerator.MODEL_STREET_PARTY_WALL) {
                removedIndices[i] = true
                continue
            }

            if (id == KeralaPropsMeshGenerator.MODEL_COMPOUND_WALL_GATE) {
                val a = assets[id]
                val hx = max(inst.halfX, (a?.halfX ?: 0.5f) * inst.scale * inst.staticWidthScale)
                val hz = max(inst.halfZ, (a?.halfZ ?: 0.07f) * inst.scale)
                val c = cos(inst.yawRad)
                val s = sin(inst.yawRad)
                val lxEnd = inst.cx + c * (hx * 0.94f)
                val lzEnd = inst.cz + s * (hx * 0.94f)
                val rxEnd = inst.cx - c * (hx * 0.94f)
                val rzEnd = inst.cz - s * (hx * 0.94f)
                if (!KeralaTreeCorridorProvider.isClearOfPreservedLandmarks(inst.cx, inst.cz, allowPaddyZone = false) ||
                    !KeralaTreeCorridorProvider.isClearOfPreservedLandmarks(lxEnd, lzEnd, allowPaddyZone = false) ||
                    !KeralaTreeCorridorProvider.isClearOfPreservedLandmarks(rxEnd, rzEnd, allowPaddyZone = false) ||
                    hitsGrid(obbGrid, inst.cx, inst.cz, c, s, hx, hz, 0.08f) ||
                    hitsGrid(bldgMeshGrid, inst.cx, inst.cz, c, s, hx, hz, 0.08f) ||
                    hitsGrid(commercialFrontGrid, inst.cx, inst.cz, c, s, hx, hz, 0.0f)
                ) {
                    removedIndices[i] = true
                    removedPoints.add(inst.cx to inst.cz)
                }
                continue
            }

            if (isZoneKitNonBuildingSlabOrHoarding(id)) {
                val wbe = worldExactBoxOf(inst, i)
                val hit = hitsWorldBoxGrid(acceptedBldgExactGrid, wbe.cx, wbe.cz, wbe.cosYaw, wbe.sinYaw, wbe.hx, wbe.hz, marginM = 0.04f)
                if (hit != null) {
                    removedIndices[i] = true
                    removedPoints.add(inst.cx to inst.cz)
                    if (id == KeralaZone3KitBuilder.MODEL_NH544_FLEX_HOARDING) {
                        removedHoardingCenters.add(inst.cx to inst.cz)
                    }
                }
                continue
            }

            if (id.startsWith("prop_") && id != KeralaPropsMeshGenerator.MODEL_OVERHEAD_WIRE_SPAN) {
                val hit = if (id == KeralaPropsMeshGenerator.MODEL_KSEB_ELECTRIC_POLE) {
                    // Check the concrete post trunk (not the 6.35m overhead streetlight arm)
                    val c = cos(inst.yawRad); val s = sin(inst.yawRad)
                    hitsWorldBoxGrid(acceptedBldgExactGrid, inst.cx, inst.cz, c, s, 0.24f, 0.24f, marginM = 0.08f)
                        ?: hitsWorldBoxGrid(acceptedZoneKitExactGrid, inst.cx, inst.cz, c, s, 0.24f, 0.24f, marginM = 0.08f)
                } else {
                    val wbe = worldExactBoxOf(inst, i)
                    hitsWorldBoxGrid(acceptedBldgExactGrid, wbe.cx, wbe.cz, wbe.cosYaw, wbe.sinYaw, wbe.hx, wbe.hz, marginM = 0.04f)
                        ?: hitsWorldBoxGrid(acceptedZoneKitExactGrid, wbe.cx, wbe.cz, wbe.cosYaw, wbe.sinYaw, wbe.hx, wbe.hz, marginM = 0.04f)
                }
                if (hit != null) {
                    removedIndices[i] = true
                    removedPoints.add(inst.cx to inst.cz)
                    if (id == KeralaPropsMeshGenerator.MODEL_BUS_STOP_SHELTER) {
                        removedBusShelterCenters.add(inst.cx to inst.cz)
                    }
                }
                continue
            }
        }

        // Pass 4: Purge any sign_hoarding_* / sign_bus_board_* / sign_fascia_* attached to removed structures or slicing through another building
        for (i in 0 until instances.size) {
            if (removedIndices[i]) continue
            val inst = instances[i]
            val id = inst.modelId
            if (!id.startsWith("sign_")) continue

            if (id.startsWith("sign_hoarding_")) {
                var orphaned = false
                for (j in 0 until removedHoardingCenters.size) {
                    val hc = removedHoardingCenters[j]
                    if (hypot(inst.cx - hc.first, inst.cz - hc.second) < 3.0f) {
                        orphaned = true
                        break
                    }
                }
                if (orphaned) {
                    removedIndices[i] = true
                    continue
                }
                val wbe = worldExactBoxOf(inst, i)
                val hit = hitsWorldBoxGrid(acceptedBldgExactGrid, wbe.cx, wbe.cz, wbe.cosYaw, wbe.sinYaw, wbe.hx, wbe.hz, marginM = 0.02f)
                if (hit != null && inst.baseY < hit.maxY - 0.35f) {
                    removedIndices[i] = true
                }
            } else if (id.startsWith("sign_busboard_")) {
                for (j in 0 until removedBusShelterCenters.size) {
                    val sc = removedBusShelterCenters[j]
                    if (hypot(inst.cx - sc.first, inst.cz - sc.second) < 3.2f) {
                        removedIndices[i] = true
                        break
                    }
                }
            } else if (id.startsWith("sign_fascia_")) {
                val wbe = worldExactBoxOf(inst, i)
                // A valid fascia mounts on the front exterior of its host building (within 4 indices); drop if it penetrates another building
                val hit = hitsWorldBoxGrid(
                    acceptedBldgExactGrid,
                    wbe.cx, wbe.cz, wbe.cosYaw, wbe.sinYaw, wbe.hx, wbe.hz,
                    marginM = -0.30f,
                    excludeIdx = i,
                    excludeNearRange = 4
                )
                if (hit != null) {
                    removedIndices[i] = true
                }
            }
        }

        // Compact surviving instances
        var writeIdx = 0
        for (i in 0 until instances.size) {
            if (!removedIndices[i]) {
                instances[writeIdx++] = instances[i]
            }
        }
        while (instances.size > writeIdx) {
            instances.removeAt(instances.size - 1)
        }

        // Remove OBBs and circle colliders corresponding to purged instances
        if (removedPoints.isNotEmpty()) {
            val removedKeys = HashSet<Long>(removedPoints.size * 2)
            for (p in removedPoints) {
                removedKeys.add((floor(p.first * 2f).toLong() shl 32) or (floor(p.second * 2f).toLong() and 0xFFFFFFFFL))
            }
            fun ptKey(x: Float, z: Float): Long =
                (floor(x * 2f).toLong() shl 32) or (floor(z * 2f).toLong() and 0xFFFFFFFFL)

            var obbW = 0
            for (i in 0 until buildingObbs.size) {
                val o = buildingObbs[i]
                if (ptKey(o.cx, o.cz) !in removedKeys) {
                    buildingObbs[obbW++] = o
                }
            }
            while (buildingObbs.size > obbW) buildingObbs.removeAt(buildingObbs.size - 1)

            var colW = 0
            for (i in 0 until colliders.size) {
                val col = colliders[i]
                if (ptKey(col.cx, col.cz) !in removedKeys) {
                    colliders[colW++] = col
                }
            }
            while (colliders.size > colW) colliders.removeAt(colliders.size - 1)
        }
    }

    private fun packCell(gx: Int, gz: Int): Long =
        (gx.toLong() shl 32) or (gz.toLong() and 0xFFFFFFFFL)
}
