package com.bharatbussim.game.scenery

import com.bharatbussim.game.model.CircleObstacleInput
import com.bharatbussim.game.model.ObbObstacleInput
import com.bharatbussim.game.model.ThrissurOsmRoad
import com.bharatbussim.game.scenery.buildings.KeralaBuildingMeshGenerator
import com.bharatbussim.game.scenery.buildings.KeralaZone1KitBuilder
import com.bharatbussim.game.scenery.buildings.KeralaZone2KitBuilder
import com.bharatbussim.game.scenery.buildings.KeralaZone3KitBuilder
import com.bharatbussim.game.scenery.buildings.KeralaZone4KitBuilder
import com.bharatbussim.game.scenery.buildings.KeralaZone5KitBuilder
import com.bharatbussim.game.scenery.props.KeralaPropsMeshGenerator
import com.bharatbussim.game.scenery.signs.KeralaScenerySignBaker
import com.bharatbussim.game.scenery.trees.KeralaTreeMeshGenerator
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
    private var cachedBundle: SceneryContentBundle? = null
    @Volatile
    private var cachedRoadsHash: Int = 0

    @Volatile
    private var cachedAssets: Map<String, SceneryModelAsset>? = null

    private data class BuildingMask(
        val cx: Float,
        val cz: Float,
        val halfX: Float,
        val halfZ: Float,
        val cosYaw: Float,
        val sinYaw: Float,
        val clearRadiusSq: Float
    )

    fun getAllModelAssets(): Map<String, SceneryModelAsset> {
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
            cachedAssets = merged
            return merged
        }
    }

    override fun buildContent(roads: List<ThrissurOsmRoad>): SceneryContentBundle {
        val hash = System.identityHashCode(roads) xor roads.size
        cachedBundle?.let { if (cachedRoadsHash == hash) return it }

        synchronized(this) {
            cachedBundle?.let { if (cachedRoadsHash == hash) return it }

            val allAssets = getAllModelAssets()
            if (roads.isEmpty()) {
                val empty = SceneryContentBundle(allAssets, emptyList())
                cachedBundle = empty
                cachedRoadsHash = hash
                return empty
            }

            val townPlacement = KeralaScenerySeededPlacer.ensureArchitectureAndPropsBuilt(roads)
            val treeCorridor = KeralaTreeCorridorProvider.buildContent(roads)

            // Build spatial mask from all placed buildings & obbs + road segment grid so ZERO trees
            // (including Zone 1..5 kit trees & corridor foliage) ever clip into buildings or intrude on roads!
            val maskGrid = buildBuildingMaskGrid(townPlacement.buildingObbs, townPlacement.instances)
            val roadSegGrid = KeralaTreeCorridorProvider.buildRoadSegmentGrid(roads)

            val combined = ArrayList<SceneryInstance>(
                townPlacement.instances.size + treeCorridor.instances.size
            )
            for (i in 0 until townPlacement.instances.size) {
                val inst = townPlacement.instances[i]
                val inInnerMaidan = hypot(inst.cx - 3.1f, inst.cz - 18.0f) < 56f
                if (inst.modelId.startsWith("tree_") && inst.baseY <= 10.0f) {
                    // Ground/foothill tree placed by town or zone kits: enforce 1.52m+ building & road clearance (allow Aalthara planters inside Maidan)!
                    val bldgMargin = if (inInnerMaidan) 0.15f else 1.55f
                    if (!isClearOfBuildingMasks(inst.cx, inst.cz, bldgMargin, maskGrid)) continue
                    if (!isPointClearOfAllRoads(inst.cx, inst.cz, roads, 0.25f)) continue
                    if (!KeralaTreeCorridorProvider.isClearOfRoadGrid(inst.cx, inst.cz, 0.15f, roadSegGrid)) continue
                } else if (inst.modelId.startsWith("flora_") && !inst.modelId.startsWith("flora_far_") && inst.baseY <= 10.0f) {
                    val clutterMargin = if (inInnerMaidan) 0.15f else 1.52f
                    if (!isClearOfBuildingMasks(inst.cx, inst.cz, clutterMargin, maskGrid)) continue
                }
                combined.add(inst)
            }

            for (i in 0 until treeCorridor.instances.size) {
                val inst = treeCorridor.instances[i]
                val isFarBackdrop = inst.modelId.startsWith("flora_far_")
                if (isFarBackdrop) {
                    combined.add(inst)
                    continue
                }
                val isTree = inst.modelId.startsWith("tree_")
                val clearanceM = if (isTree) 2.2f else 1.52f
                if (isClearOfBuildingMasks(inst.cx, inst.cz, clearanceM, maskGrid)) {
                    combined.add(inst)
                }
            }

            val bundle = SceneryContentBundle(allAssets, combined)
            cachedBundle = bundle
            cachedRoadsHash = hash
            return bundle
        }
    }

    fun getBuildingColliders(roads: List<ThrissurOsmRoad>): List<ObbObstacleInput> {
        if (roads.isEmpty()) return emptyList()
        return KeralaScenerySeededPlacer.ensureArchitectureAndPropsBuilt(roads).buildingObbs
    }

    fun getPropAndTreeColliders(roads: List<ThrissurOsmRoad>): List<CircleObstacleInput> {
        if (roads.isEmpty()) return emptyList()
        val townPlacement = KeralaScenerySeededPlacer.ensureArchitectureAndPropsBuilt(roads)
        val maskGrid = buildBuildingMaskGrid(townPlacement.buildingObbs, townPlacement.instances)
        val roadSegGrid = KeralaTreeCorridorProvider.buildRoadSegmentGrid(roads)
        val corridorTrunks = KeralaTreeCorridorProvider.getTreeTrunkColliders(roads)

        val out = ArrayList<CircleObstacleInput>(townPlacement.treeCircles.size + corridorTrunks.size)
        for (i in 0 until townPlacement.treeCircles.size) {
            val c = townPlacement.treeCircles[i]
            if (c.material == com.bharatbussim.game.model.ImpactMaterial.TREE_WOOD) {
                val inInnerMaidan = hypot(c.cx - 3.1f, c.cz - 18.0f) < 56f
                val bldgMargin = if (inInnerMaidan) 0.15f else 1.55f
                if (!isClearOfBuildingMasks(c.cx, c.cz, bldgMargin, maskGrid)) continue
                if (!isPointClearOfAllRoads(c.cx, c.cz, roads, 0.25f)) continue
                if (!KeralaTreeCorridorProvider.isClearOfRoadGrid(c.cx, c.cz, 0.15f, roadSegGrid)) continue
            }
            out.add(c)
        }
        for (i in 0 until corridorTrunks.size) {
            val c = corridorTrunks[i]
            if (isClearOfBuildingMasks(c.cx, c.cz, 1.8f, maskGrid)) {
                out.add(c)
            }
        }
        return out
    }

    private fun buildBuildingMaskGrid(
        obbs: List<ObbObstacleInput>,
        instances: List<SceneryInstance>
    ): HashMap<Long, ArrayList<BuildingMask>> {
        val grid = HashMap<Long, ArrayList<BuildingMask>>(1024)
        for (i in 0 until obbs.size) {
            val o = obbs[i]
            val r = hypot(o.halfX, o.halfZ) + 2.5f
            val mask = BuildingMask(o.cx, o.cz, o.halfX, o.halfZ, o.cosYaw, o.sinYaw, r * r)
            val gx0 = floor((o.cx - r) * INV_BLDG_CELL).toInt()
            val gx1 = floor((o.cx + r) * INV_BLDG_CELL).toInt()
            val gz0 = floor((o.cz - r) * INV_BLDG_CELL).toInt()
            val gz1 = floor((o.cz + r) * INV_BLDG_CELL).toInt()
            for (gx in gx0..gx1) {
                for (gz in gz0..gz1) {
                    grid.getOrPut(packCell(gx, gz)) { ArrayList(6) }.add(mask)
                }
            }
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
                    cos(inst.yawRad), sin(inst.yawRad), r * r
                )
                val gx0 = floor((inst.cx - r) * INV_BLDG_CELL).toInt()
                val gx1 = floor((inst.cx + r) * INV_BLDG_CELL).toInt()
                val gz0 = floor((inst.cz - r) * INV_BLDG_CELL).toInt()
                val gz1 = floor((inst.cz + r) * INV_BLDG_CELL).toInt()
                for (gx in gx0..gx1) {
                    for (gz in gz0..gz1) {
                        grid.getOrPut(packCell(gx, gz)) { ArrayList(6) }.add(mask)
                    }
                }
            }
        }
        return grid
    }

    private fun isClearOfBuildingMasks(
        x: Float,
        z: Float,
        marginM: Float,
        grid: HashMap<Long, ArrayList<BuildingMask>>
    ): Boolean {
        val cx = floor(x * INV_BLDG_CELL).toInt()
        val cz = floor(z * INV_BLDG_CELL).toInt()
        for (gx in (cx - 1)..(cx + 1)) {
            for (gz in (cz - 1)..(cz + 1)) {
                val list = grid[packCell(gx, gz)] ?: continue
                for (i in 0 until list.size) {
                    val m = list[i]
                    val dx = x - m.cx
                    val dz = z - m.cz
                    if (dx * dx + dz * dz > m.clearRadiusSq + marginM * marginM + 16f) continue
                    // Exact oriented box check
                    val lx = dx * m.cosYaw + dz * m.sinYaw
                    val lz = -dx * m.sinYaw + dz * m.cosYaw
                    if (abs(lx) < m.halfX + marginM && abs(lz) < m.halfZ + marginM) {
                        return false
                    }
                }
            }
        }
        return true
    }

    private fun packCell(gx: Int, gz: Int): Long =
        (gx.toLong() shl 32) or (gz.toLong() and 0xFFFFFFFFL)
}
