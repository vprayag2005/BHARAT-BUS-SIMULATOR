package com.bharatbussim.game.scenery

import com.bharatbussim.game.model.CircleObstacleInput
import com.bharatbussim.game.model.ImpactMaterial
import com.bharatbussim.game.model.ObbObstacleInput
import com.bharatbussim.game.model.RoadFrame
import com.bharatbussim.game.model.ThrissurOsmRoad
import com.bharatbussim.game.model.ThrissurRoadRepository
import com.bharatbussim.game.scenery.buildings.KeralaBuildingMeshGenerator
import com.bharatbussim.game.scenery.buildings.KeralaShopBuildingArchetype
import com.bharatbussim.game.scenery.buildings.KeralaZone1KitBuilder
import com.bharatbussim.game.scenery.buildings.KeralaZone2KitBuilder
import com.bharatbussim.game.scenery.buildings.KeralaZone3KitBuilder
import com.bharatbussim.game.scenery.buildings.KeralaZone4KitBuilder
import com.bharatbussim.game.scenery.buildings.KeralaZone5KitBuilder
import com.bharatbussim.game.scenery.props.KeralaPropsMeshGenerator
import com.bharatbussim.game.scenery.signs.KeralaScenerySignBaker
import com.bharatbussim.game.scenery.signs.SignAtlasLayers
import com.bharatbussim.game.scenery.trees.KeralaTreeBiome
import com.bharatbussim.game.scenery.trees.KeralaTreeMeshGenerator
import com.bharatbussim.game.scenery.trees.KeralaTreeSpeciesCatalog
import com.bharatbussim.game.scenery.trees.KeralaTreeSpeciesSpec
import com.bharatbussim.game.ui.ShoranurRailwaySystem
import com.bharatbussim.game.ui.Zone3Nh544SouthRenderer
import com.bharatbussim.game.ui.Zone5Nh66CoastalRenderer
import com.bharatbussim.game.ui.getRoadSignPostColliders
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

internal enum class RoadsideZoneKind {
    TOWN_CORE,
    TOWN_TRANSITION, // Village & town-edge residential/shop ribbon (2-8 m setback + dense trees between)
    TREE_BELT        // Rural highway / forest / paddy corridor
}

internal data class BarrierSegmentInput(
    val x0: Float,
    val z0: Float,
    val x1: Float,
    val z1: Float,
    val halfThick: Float = 0.65f,
    val label: String = "Roadside Forest Barrier"
)

internal data class SceneryWorldPlacement(
    val instances: List<SceneryInstance>,
    val buildingObbs: List<ObbObstacleInput>,
    val treeCircles: List<CircleObstacleInput>,
    val barrierSegments: List<BarrierSegmentInput>
)

private data class PlacedFootprint(
    val cx: Float,
    val cz: Float,
    val radius: Float,
    val isBuilding: Boolean
)

private data class SpecialBuildingMeta(
    val id: String,
    val halfX: Float,
    val halfZ: Float,
    val totalHeightM: Float,
    val fasciaY: Float,
    val defaultSignLayer: Int,
    val label: String
)

/**
 * Town-distinct deterministic seeded placement engine for Thrissur District Kerala roads.
 *
 * Implements:
 * 1. Continuous TOWN -> VILLAGE (`TOWN_TRANSITION`) -> RURAL (`TREE_BELT`) roadside sequencing.
 * 2. Strict per-town distinctness across all 14 Thrissur towns (`KeralaTownProfiles`):
 *    unique seed, building-type distribution, storey heights, plot widths, faded palette RGBs,
 *    weathering scales, bilingual signage mix, prop distribution, tree mix, and >= 3 landmarks/town.
 * 3. TOWN rules: 0-2 m setback beyond outer shoulder/footpath, wall-to-wall 3-15 m plots,
 *    road-normal facing (`atan2(-nx, nz)`), 45-degree corner buildings facing both roads near
 *    junctions, occasional alleys/gaps, and second-row buildings behind (`14-22 m`).
 * 4. VILLAGE rules: 2-8 m setbacks facing the road, compound walls/gates, and dense trees planted
 *    between houses and shops.
 * 5. Zero road/landmark intrusion guarantee across all carriageways, junctions, toll plazas,
 *    bridges, tunnels, railway corridors, and preserved monuments.
 */
internal object KeralaScenerySeededPlacer {

    private const val MASTER_SEED = 0x4B4552414C4125L
    private const val OCC_CELL_SIZE = 24.0f
    private const val INV_OCC_CELL = 1f / OCC_CELL_SIZE

    private val COMMERCIAL_BY_ID: Map<String, KeralaShopBuildingArchetype> =
        KeralaBuildingMeshGenerator.COMMERCIAL_ARCHETYPES.associateBy { it.id }

    private val SPECIAL_BUILDINGS: Map<String, SpecialBuildingMeta> = listOf(
        SpecialBuildingMeta(KeralaBuildingMeshGenerator.MODEL_CINEMA_THEATRE, 9.8f, 11.4f, 11.2f, 4.05f, SignAtlasLayers.SHOP_CINEMA_MARQUEE, "Cinema Theatre"),
        SpecialBuildingMeta(KeralaBuildingMeshGenerator.MODEL_KERALA_TEMPLE, 6.6f, 6.8f, 9.8f, -1f, -1, "Kerala Temple"),
        SpecialBuildingMeta(KeralaBuildingMeshGenerator.MODEL_KERALA_CHURCH, 6.9f, 9.0f, 16.5f, -1f, -1, "Kerala Church"),
        SpecialBuildingMeta(KeralaBuildingMeshGenerator.MODEL_KERALA_MOSQUE, 6.9f, 7.5f, 13.5f, -1f, -1, "Kerala Mosque"),
        SpecialBuildingMeta(KeralaBuildingMeshGenerator.MODEL_HOMESTEAD_V0, 7.5f, 6.5f, 7.2f, -1f, -1, "Kerala Homestead"),
        SpecialBuildingMeta(KeralaBuildingMeshGenerator.MODEL_HOMESTEAD_V1, 7.5f, 6.5f, 7.2f, -1f, -1, "Kerala Homestead"),
        SpecialBuildingMeta(KeralaBuildingMeshGenerator.MODEL_HOMESTEAD_V2, 7.5f, 6.5f, 7.2f, -1f, -1, "Kerala Homestead"),
        SpecialBuildingMeta(KeralaBuildingMeshGenerator.MODEL_HOMESTEAD_V3, 7.5f, 6.5f, 7.2f, -1f, -1, "Kerala Homestead"),
        SpecialBuildingMeta(KeralaBuildingMeshGenerator.MODEL_RURAL_PETTY_SHOP, 3.2f, 3.6f, 4.2f, 2.85f, SignAtlasLayers.SHOP_TEA_CHAYAKADA, "Petty Shop"),
        SpecialBuildingMeta(KeralaBuildingMeshGenerator.MODEL_RURAL_TEA_SHED, 3.4f, 3.6f, 4.4f, 2.85f, SignAtlasLayers.SHOP_TEA_CHAYAKADA, "Tea Shed"),
        SpecialBuildingMeta(KeralaBuildingMeshGenerator.MODEL_COLONIAL_2F_ARCHED, 6.6f, 5.2f, 9.2f, 3.7f, SignAtlasLayers.SHOP_SWARAJ_GOLD_HERITAGE, "Colonial Building"),
        SpecialBuildingMeta(KeralaBuildingMeshGenerator.MODEL_GULF_HOUSE_V0, 6.2f, 5.4f, 8.2f, -1f, -1, "Gulf Villa"),
        SpecialBuildingMeta(KeralaBuildingMeshGenerator.MODEL_GULF_HOUSE_V1, 6.4f, 5.6f, 8.5f, -1f, -1, "Gulf Villa"),
        SpecialBuildingMeta(KeralaBuildingMeshGenerator.MODEL_THATTUKADA_STALL, 2.8f, 2.2f, 3.2f, 2.35f, SignAtlasLayers.SHOP_KUTHIRAN_HIGHWAY_DHABA, "Thattukada Stall"),
        SpecialBuildingMeta(KeralaBuildingMeshGenerator.MODEL_MILMA_BOOTH, 1.9f, 1.8f, 3.0f, 2.25f, SignAtlasLayers.SHOP_MILMA_BOOTH, "Milma Booth"),
        SpecialBuildingMeta(KeralaBuildingMeshGenerator.MODEL_LOTTERY_FISH_STALL, 2.4f, 2.0f, 3.1f, 2.30f, SignAtlasLayers.SHOP_KERALA_LOTTERY, "Roadside Stall"),
        SpecialBuildingMeta(KeralaBuildingMeshGenerator.MODEL_LOCAL_PETROL_BUNK, 6.2f, 5.2f, 5.8f, 4.40f, SignAtlasLayers.SHOP_PETROL_BUNK_GENERIC, "Fuel Station"),
        SpecialBuildingMeta(KeralaBuildingMeshGenerator.MODEL_MARKET_HALL, 8.2f, 6.4f, 7.4f, 4.10f, SignAtlasLayers.SHOP_SAKTHAN_WHOLESALE, "Market Hall"),
        SpecialBuildingMeta(KeralaBuildingMeshGenerator.MODEL_HOSPITAL_COMPLEX, 8.6f, 6.2f, 12.2f, 3.65f, SignAtlasLayers.SHOP_HOSPITAL_CLINIC, "Hospital Complex"),
        SpecialBuildingMeta(KeralaBuildingMeshGenerator.MODEL_KERALA_SCHOOL, 9.2f, 5.4f, 8.4f, 3.60f, SignAtlasLayers.SIGN_GOVT_HIGH_SCHOOL, "Kerala School"),
        SpecialBuildingMeta(KeralaBuildingMeshGenerator.MODEL_CLOCK_TOWER, 2.4f, 2.4f, 15.5f, -1f, -1, "Heritage Clock Tower"),
        SpecialBuildingMeta(KeralaBuildingMeshGenerator.MODEL_PLANT_NURSERY_SHED, 6.4f, 4.8f, 4.4f, 2.95f, SignAtlasLayers.SHOP_MANNUTHY_NURSERY, "Plant Nursery"),
        SpecialBuildingMeta(KeralaBuildingMeshGenerator.MODEL_TYRE_RETREAD_SHOP, 5.2f, 4.6f, 4.8f, 3.45f, SignAtlasLayers.SHOP_AUTO_TYRE, "Tyre Retread Shop"),
        SpecialBuildingMeta(KeralaBuildingMeshGenerator.MODEL_TIMBER_SAWMILL, 7.4f, 5.6f, 5.6f, 3.85f, SignAtlasLayers.SHOP_OLLUR_TIMBER_SAW, "Timber Sawmill"),
        SpecialBuildingMeta(KeralaBuildingMeshGenerator.MODEL_BUS_BOOKING_AGENCY, 4.8f, 3.8f, 4.2f, 3.05f, SignAtlasLayers.SIGN_BUS_PARCEL_CARGO, "Parcel & Ticket Agency"),
        SpecialBuildingMeta(KeralaBuildingMeshGenerator.MODEL_HARBOUR_BOATHOUSE, 6.8f, 5.4f, 5.4f, 3.45f, SignAtlasLayers.SHOP_CHETTUVA_BOAT_TACKLE, "Harbour Boathouse")
    ).associateBy { it.id }

    @Volatile
    private var cachedFullPlacement: SceneryWorldPlacement? = null
    @Volatile
    private var cachedRoadsHash: Int = 0

    @Volatile
    private var cachedTownOnlyPlacement: SceneryWorldPlacement? = null
    @Volatile
    private var cachedTownRoadsHash: Int = 0

    /**
     * Full standalone build (towns + villages + rural landmarks + dense 25-species rural trees).
     */
    fun ensureBuilt(roads: List<ThrissurOsmRoad>): SceneryWorldPlacement {
        val h = System.identityHashCode(roads) xor roads.size
        cachedFullPlacement?.let { if (cachedRoadsHash == h) return it }
        synchronized(this) {
            cachedFullPlacement?.let { if (cachedRoadsHash == h) return it }
            val built = buildWorldPlacement(roads, includeRuralForest = true)
            cachedFullPlacement = built
            cachedRoadsHash = h
            return built
        }
    }

    /**
     * Builds all 14 distinct towns, villages, rural roadside props/shrines/kulams/petty shops,
     * town avenue trees, and village inter-house trees (without duplicating `KeralaTreeCorridorProvider`'s
     * deep rural forest corridor). Used by `KeralaWorldSceneryProvider`.
     */
    fun ensureArchitectureAndPropsBuilt(roads: List<ThrissurOsmRoad>): SceneryWorldPlacement {
        val h = System.identityHashCode(roads) xor roads.size
        cachedTownOnlyPlacement?.let { if (cachedTownRoadsHash == h) return it }
        synchronized(this) {
            cachedTownOnlyPlacement?.let { if (cachedTownRoadsHash == h) return it }
            val built = buildWorldPlacement(roads, includeRuralForest = false)
            cachedTownOnlyPlacement = built
            cachedTownRoadsHash = h
            return built
        }
    }

    fun getCachedPlacement(): SceneryWorldPlacement? = cachedFullPlacement ?: cachedTownOnlyPlacement

    private fun occKey(gx: Int, gz: Int): Long = (gx.toLong() shl 32) or (gz.toLong() and 0xFFFFFFFFL)

    private fun buildWorldPlacement(
        roads: List<ThrissurOsmRoad>,
        includeRuralForest: Boolean
    ): SceneryWorldPlacement {
        val rng = DeterministicRng(MASTER_SEED)
        val instances = ArrayList<SceneryInstance>(if (includeRuralForest) 38000 else 18000)
        val buildingObbs = ArrayList<ObbObstacleInput>(2600)
        val treeCircles = ArrayList<CircleObstacleInput>(9000)
        val barrierSegments = ArrayList<BarrierSegmentInput>(4000)

        val segGrid = KeralaTreeCorridorProvider.buildRoadSegmentGrid(roads)
        val bellmouths = ThrissurRoadRepository.getJunctionBellmouths()
        val mergeGores = ThrissurRoadRepository.getMergeGores()
        val endCaps = ThrissurRoadRepository.getRoadEndCaps()
        val signCircles = KeralaTreeCorridorProvider.buildSignClearanceCircles(roads)
        val landUseMap = KeralaRoadLandUseMap.buildOrGet(roads)

        val occGrid = HashMap<Long, ArrayList<PlacedFootprint>>(4096)
        val obbGrid = HashMap<Long, ArrayList<ObbObstacleInput>>(1024)

        fun registerObb(obb: ObbObstacleInput) {
            val r = hypot(obb.halfX, obb.halfZ) + 2.5f
            val gx0 = floor((obb.cx - r) * INV_OCC_CELL).toInt()
            val gx1 = floor((obb.cx + r) * INV_OCC_CELL).toInt()
            val gz0 = floor((obb.cz - r) * INV_OCC_CELL).toInt()
            val gz1 = floor((obb.cz + r) * INV_OCC_CELL).toInt()
            for (gx in gx0..gx1) {
                for (gz in gz0..gz1) {
                    obbGrid.getOrPut(occKey(gx, gz)) { ArrayList(6) }.add(obb)
                }
            }
        }

        fun isObbClear(
            cx: Float, cz: Float,
            halfX: Float, halfZ: Float,
            cosYaw: Float, sinYaw: Float,
            marginM: Float = 0.06f
        ): Boolean {
            val r = hypot(halfX, halfZ) + marginM + 16f
            val gx0 = floor((cx - r) * INV_OCC_CELL).toInt()
            val gx1 = floor((cx + r) * INV_OCC_CELL).toInt()
            val gz0 = floor((cz - r) * INV_OCC_CELL).toInt()
            val gz1 = floor((cz + r) * INV_OCC_CELL).toInt()
            for (gx in gx0..gx1) {
                for (gz in gz0..gz1) {
                    val bucket = obbGrid[occKey(gx, gz)] ?: continue
                    for (i in 0 until bucket.size) {
                        val other = bucket[i]
                        if (KeralaGroundHeightSampler.obbsOverlap2D(
                                cx, cz, cosYaw, sinYaw, halfX, halfZ,
                                other.cx, other.cz, other.cosYaw, other.sinYaw, other.halfX, other.halfZ,
                                marginM = marginM
                            )
                        ) {
                            return false
                        }
                    }
                }
            }
            return true
        }

        fun isPointClearOfBuildingObbGrid(px: Float, pz: Float, marginM: Float): Boolean {
            val r = marginM + 18f
            val gx0 = floor((px - r) * INV_OCC_CELL).toInt()
            val gx1 = floor((px + r) * INV_OCC_CELL).toInt()
            val gz0 = floor((pz - r) * INV_OCC_CELL).toInt()
            val gz1 = floor((pz + r) * INV_OCC_CELL).toInt()
            for (gx in gx0..gx1) {
                for (gz in gz0..gz1) {
                    val bucket = obbGrid[occKey(gx, gz)] ?: continue
                    for (i in 0 until bucket.size) {
                        if (KeralaGroundHeightSampler.isPointInsideExpandedObb(px, pz, bucket[i], marginM)) {
                            return false
                        }
                    }
                }
            }
            return true
        }

        fun registerOcc(cx: Float, cz: Float, radius: Float, isBuilding: Boolean) {
            val fp = PlacedFootprint(cx, cz, radius, isBuilding)
            val gx0 = floor((cx - radius) * INV_OCC_CELL).toInt()
            val gx1 = floor((cx + radius) * INV_OCC_CELL).toInt()
            val gz0 = floor((cz - radius) * INV_OCC_CELL).toInt()
            val gz1 = floor((cz + radius) * INV_OCC_CELL).toInt()
            for (gx in gx0..gx1) {
                for (gz in gz0..gz1) {
                    occGrid.getOrPut(occKey(gx, gz)) { ArrayList(8) }.add(fp)
                }
            }
        }

        fun isOccClear(cx: Float, cz: Float, radius: Float, allowCanopyOverlap: Boolean = false): Boolean {
            val gx0 = floor((cx - radius - 8f) * INV_OCC_CELL).toInt()
            val gx1 = floor((cx + radius + 8f) * INV_OCC_CELL).toInt()
            val gz0 = floor((cz - radius - 8f) * INV_OCC_CELL).toInt()
            val gz1 = floor((cz + radius + 8f) * INV_OCC_CELL).toInt()
            for (gx in gx0..gx1) {
                for (gz in gz0..gz1) {
                    val bucket = occGrid[occKey(gx, gz)] ?: continue
                    for (i in 0 until bucket.size) {
                        val fp = bucket[i]
                        val minDist = if (allowCanopyOverlap && !fp.isBuilding) {
                            (radius + fp.radius) * 0.58f
                        } else {
                            radius + fp.radius
                        }
                        val dx = cx - fp.cx
                        val dz = cz - fp.cz
                        if (dx * dx + dz * dz < minDist * minDist) return false
                    }
                }
            }
            return true
        }

        for (sign in getRoadSignPostColliders(roads)) {
            registerOcc(sign.first, sign.second, sign.third + 1.6f, isBuilding = false)
        }

        fun isExcludedCorridorZone(px: Float, pz: Float, allowPaddyZone: Boolean = false): Boolean {
            if (KeralaGroundHeightSampler.isOverBridgeEmbankmentOrWater(px, pz, 2.0f)) return true
            if (!KeralaTreeCorridorProvider.isClearOfPreservedLandmarks(px, pz, allowPaddyZone)) return true
            if (ShoranurRailwaySystem.computeRoadSurfaceY(px, pz) > 0.42f) return true
            if (!KeralaTreeCorridorProvider.isClearOfSigns(px, pz, signCircles)) return true
            return false
        }

        fun findNearestBellmouth(px: Float, pz: Float, maxDistM: Float): com.bharatbussim.game.model.RoadJunctionBellmouth? {
            var best: com.bharatbussim.game.model.RoadJunctionBellmouth? = null
            var bestD = maxDistM
            for (i in 0 until bellmouths.size) {
                val bm = bellmouths[i]
                val d = hypot(px - bm.centerPos.x, pz - bm.centerPos.z)
                if (d < bestD) {
                    bestD = d
                    best = bm
                }
            }
            return best
        }

        fun isPointSafeFromRoadAndJunction(
            px: Float, pz: Float,
            roadClearMargin: Float,
            junctionMargin: Float,
            allowPaddyZone: Boolean = false
        ): Boolean {
            if (isExcludedCorridorZone(px, pz, allowPaddyZone)) return false
            if (segGrid.isNotEmpty() && !KeralaTreeCorridorProvider.isClearOfRoadGrid(px, pz, roadClearMargin, segGrid)) return false
            if (!KeralaTreeCorridorProvider.isClearOfJunctions(px, pz, junctionMargin, bellmouths, mergeGores, endCaps)) return false
            if (!isPointClearOfAllRoads(px, pz, roads, 1.45f)) return false
            return true
        }

        fun isBoxClearOfRoadsAndWorld(
            cx: Float, cz: Float,
            halfW: Float, halfD: Float,
            yawRad: Float,
            roadClearMargin: Float,
            allowPaddyZone: Boolean = false
        ): Boolean {
            val jMargin = (roadClearMargin + 0.5f).coerceAtLeast(0.5f)
            if (!isPointSafeFromRoadAndJunction(cx, cz, roadClearMargin, jMargin, allowPaddyZone)) {
                return false
            }
            val c = cos(yawRad)
            val s = sin(yawRad)
            val checks = arrayOf(
                -halfW to -halfD,
                halfW to -halfD,
                halfW to halfD,
                -halfW to halfD,
                0f to -halfD,
                0f to halfD,
                -halfW to 0f,
                halfW to 0f
            )
            for ((lx, lz) in checks) {
                val wx = cx + lx * c - lz * s
                val wz = cz + lx * s + lz * c
                if (!isPointSafeFromRoadAndJunction(wx, wz, roadClearMargin, jMargin, allowPaddyZone)) return false
            }
            return true
        }

        // Precompute weighted CDF tables per biome across all 25 tree species
        val biomeCdf = HashMap<KeralaTreeBiome, FloatArray>(8)
        for (biome in KeralaTreeBiome.values()) {
            val cdf = FloatArray(KeralaTreeSpeciesCatalog.ALL_25_SPECIES.size)
            var sum = 0f
            for (i in KeralaTreeSpeciesCatalog.ALL_25_SPECIES.indices) {
                sum += KeralaTreeSpeciesCatalog.weightForBiome(KeralaTreeSpeciesCatalog.ALL_25_SPECIES[i], biome)
                cdf[i] = sum
            }
            for (i in cdf.indices) cdf[i] /= sum
            biomeCdf[biome] = cdf
        }

        fun pickSpeciesForBiome(biome: KeralaTreeBiome, localRng: DeterministicRng = rng): KeralaTreeSpeciesSpec {
            val cdf = biomeCdf[biome]!!
            val u = localRng.nextFloat()
            for (i in cdf.indices) {
                if (u <= cdf[i]) return KeralaTreeSpeciesCatalog.ALL_25_SPECIES[i]
            }
            return KeralaTreeSpeciesCatalog.ALL_25_SPECIES.last()
        }

        fun classifyRuralBiome(px: Float, pz: Float): KeralaTreeBiome {
            if (pz in 2480f..2990f || (px in -2500f..-650f && pz in -2600f..-350f)) {
                return KeralaTreeBiome.RIVER_PADDY
            }
            if (px < -1500f) return KeralaTreeBiome.COASTAL_BACKWATER
            if (px > 950f || (px > 180f && pz > 800f)) return KeralaTreeBiome.FOREST_GHATS
            return KeralaTreeBiome.MIDLAND_HOMESTEAD
        }

        fun pickPaletteColor(profile: KeralaTownProfile, townRng: DeterministicRng): Triple<Float, Float, Float> {
            val pal = profile.palette[townRng.nextInt(profile.palette.size)]
            val w = townRng.range(profile.weatheringMin, profile.weatheringMax)
            val jitter = 1.0f + (w - 0.88f) * 0.12f
            return Triple(
                (pal.r * jitter).coerceIn(0.72f, 1.16f),
                (pal.g * jitter).coerceIn(0.72f, 1.16f),
                (pal.b * jitter).coerceIn(0.72f, 1.16f)
            )
        }

        fun emitBuildingByModelId(
            modelId: String,
            cx: Float, cz: Float,
            yawRad: Float,
            profile: KeralaTownProfile?,
            townRng: DeterministicRng,
            forcedSignLayer: Int = -1,
            overrideScale: Float = 1.0f,
            allowTightSetback: Boolean = true,
            isCorner: Boolean = false
        ): Pair<Boolean, Float> {
            val arch = COMMERCIAL_BY_ID[modelId]
            val specMeta = SPECIAL_BUILDINGS[modelId]
            val hw = ((arch?.widthM?.times(0.5f)) ?: specMeta?.halfX ?: 4.0f) * overrideScale
            val hd = ((arch?.depthM?.times(0.5f)) ?: specMeta?.halfZ ?: 4.0f) * overrideScale
            val footR = hypot(hw, hd) * 0.78f
            val roadClearMargin = if (allowTightSetback) 0.05f else 1.05f

            if (KeralaGroundHeightSampler.isOverBridgeEmbankmentOrWater(cx, cz, max(hw, hd) + 1.2f)) {
                return false to 0f
            }
            val worldLu = landUseMap.queryWorldPoint(cx, cz)
            if (worldLu.type == LandUseSegmentType.RURAL_TREE_BELT && worldLu.distToRoadM < 62.0f) {
                return false to 0f
            }
            if (!isBoxClearOfRoadsAndWorld(cx, cz, hw + 0.12f, hd + 0.12f, yawRad, roadClearMargin)) {
                return false to 0f
            }
            val c = cos(yawRad)
            val s = sin(yawRad)
            if (!isOccClear(cx, cz, footR, allowCanopyOverlap = false)) return false to 0f
            if (!isObbClear(cx, cz, hw + 0.15f, hd + 0.35f, c, s, marginM = 0.05f)) return false to 0f

            val baseY = KeralaGroundHeightSampler.sampleBuildingBaseY(cx, cz, hw, hd, yawRad)
            val (tR, tG, tB) = if (profile != null) {
                pickPaletteColor(profile, townRng)
            } else {
                val t = townRng.range(0.90f, 1.05f)
                Triple(t, t * 0.98f, t * 0.94f)
            }

            instances.add(
                SceneryInstance(
                    modelId = modelId,
                    cx = cx, baseY = baseY, cz = cz,
                    yawRad = yawRad, scale = overrideScale,
                    tintR = tR, tintG = tG, tintB = tB,
                    halfX = hw, halfZ = hd + 0.5f
                )
            )
            registerOcc(cx, cz, footR, isBuilding = true)

            val obb = ObbObstacleInput(
                cx = cx, cz = cz,
                cosYaw = c, sinYaw = s,
                halfX = hw + 0.15f, halfZ = hd + 0.35f,
                material = ImpactMaterial.CONCRETE_BUILDING,
                label = specMeta?.label ?: "Kerala Town Building"
            )
            buildingObbs.add(obb)
            registerObb(obb)

            // Attach town-specific Malayalam + English shopfront fascia board
            val fasciaY = arch?.fasciaY ?: specMeta?.fasciaY ?: -1f
            val signLayer = when {
                forcedSignLayer >= 0 -> forcedSignLayer
                profile != null && townRng.chance(0.84f) -> KeralaTownProfiles.pickWeighted(profile.shopSignLayers, townRng)
                arch != null -> arch.defaultSignLayer
                else -> specMeta?.defaultSignLayer ?: -1
            }

            if (fasciaY > 0f && signLayer >= 0) {
                val localSignZ = -(hd + 0.24f)
                val signWx = cx - localSignZ * s
                val signWz = cz + localSignZ * c
                val signScale = ((hw * 2f) / 7.8f).coerceIn(0.60f, 1.38f)
                instances.add(
                    SceneryInstance(
                        modelId = KeralaScenerySignBaker.shopFasciaModelId(signLayer),
                        cx = signWx, baseY = baseY + fasciaY * overrideScale, cz = signWz,
                        yawRad = yawRad, scale = signScale,
                        halfX = 3.2f * signScale, halfZ = 0.25f
                    )
                )

                // Corner buildings facing two roads also carry a side-return fascia on +X local wall
                if (isCorner && hw >= 3.5f) {
                    val sideSignLayer = if (profile != null) KeralaTownProfiles.pickWeighted(profile.shopSignLayers, townRng) else signLayer
                    val lx = hw + 0.24f
                    val sWx = cx + lx * c
                    val sWz = cz + lx * s
                    instances.add(
                        SceneryInstance(
                            modelId = KeralaScenerySignBaker.shopFasciaModelId(sideSignLayer),
                            cx = sWx, baseY = baseY + fasciaY * overrideScale, cz = sWz,
                            yawRad = yawRad - (PI * 0.5).toFloat(), scale = (signScale * 0.85f).coerceIn(0.55f, 1.15f),
                            halfX = 2.6f, halfZ = 0.25f
                        )
                    )
                }
            }

            // Cinema posters on Cinema Theatre
            if (modelId == KeralaBuildingMeshGenerator.MODEL_CINEMA_THEATRE) {
                val fzP = -(hd - 0.18f)
                instances.add(SceneryInstance(KeralaScenerySignBaker.cinemaHoardingModelId(SignAtlasLayers.POSTER_CINEMA_ACTION), cx - 4.7f * c - fzP * s, baseY + 5.7f, cz - 4.7f * s + fzP * c, yawRad, 1.05f, halfX = 2.9f, halfZ = 0.2f))
                instances.add(SceneryInstance(KeralaScenerySignBaker.cinemaHoardingModelId(SignAtlasLayers.POSTER_CINEMA_DRAMA), cx + 4.7f * c - fzP * s, baseY + 5.7f, cz + 4.7f * s + fzP * c, yawRad, 1.05f, halfX = 2.9f, halfZ = 0.2f))
            }

            // Rooftop billboard hoarding on multi-storey urban towers
            if (arch != null && arch.hasRooftopSignFrame && townRng.chance(0.55f)) {
                val roofPool = profile?.bannerLayers ?: listOf(SignAtlasLayers.BANNER_ONAM_OFFER, SignAtlasLayers.WALL_AD_JEWEL_SAREE)
                val roofSignLayer = roofPool[townRng.nextInt(roofPool.size)]
                val rfZ = -(hd - 0.15f)
                instances.add(
                    SceneryInstance(
                        modelId = KeralaScenerySignBaker.cinemaHoardingModelId(roofSignLayer),
                        cx = cx - rfZ * s, baseY = baseY + arch.totalHeightM + 0.12f, cz = cz + rfZ * c,
                        yawRad = yawRad, scale = (arch.widthM / 9.2f).coerceIn(0.82f, 1.25f),
                        halfX = 3.0f, halfZ = 0.2f
                    )
                )
            }

            return true to (hw * 2f)
        }

        fun placeTreeInstance(
            spec: KeralaTreeSpeciesSpec,
            tx: Float, tz: Float,
            scale: Float,
            registerCollider: Boolean,
            roadClearMargin: Float,
            allowCanopyOverlap: Boolean = true,
            localRng: DeterministicRng = rng
        ): Boolean {
            if (isExcludedCorridorZone(tx, tz)) return false
            if (!isPointClearOfAllRoads(tx, tz, roads, roadClearMargin)) return false
            val trunkCheckR = (spec.trunkRadiusBaseM * 2.1f + 0.95f).coerceIn(1.35f, 2.25f)
            if (!isOccClear(tx, tz, trunkCheckR, allowCanopyOverlap = allowCanopyOverlap)) return false
            if (!isPointClearOfBuildingObbGrid(tx, tz, 1.55f + spec.trunkRadiusBaseM * scale)) return false

            val sectorHash = (kotlin.math.floor(tx * 0.002f).toInt() * 73856093) xor (kotlin.math.floor(tz * 0.002f).toInt() * 19349663)
            localRng.nextFloat() // preserve deterministic RNG phase for downstream building placement
            val variant = kotlin.math.abs(sectorHash + spec.id.hashCode()) % KeralaTreeMeshGenerator.VARIANTS_PER_SPECIES
            val baseY = KeralaGroundHeightSampler.sampleTreeBaseY(tx, tz)
            val yaw = localRng.range(0f, (2.0 * PI).toFloat())
            val tintR = localRng.range(0.84f, 1.12f)
            val tintG = localRng.range(0.88f, 1.12f)
            val tintB = localRng.range(0.82f, 1.06f)
            val crownR = (spec.maxHeightM * spec.crownWidthRatio * scale).coerceAtLeast(2.4f)

            instances.add(
                SceneryInstance(
                    modelId = KeralaTreeMeshGenerator.treeModelId(spec.id, variant),
                    cx = tx, baseY = baseY, cz = tz,
                    yawRad = yaw, scale = scale,
                    tintR = tintR, tintG = tintG, tintB = tintB,
                    halfX = crownR, halfZ = crownR
                )
            )
            registerOcc(tx, tz, trunkCheckR * 0.80f, isBuilding = false)

            if (registerCollider) {
                treeCircles.add(
                    CircleObstacleInput(
                        cx = tx, cz = tz,
                        radius = (spec.trunkRadiusBaseM * scale * 1.15f).coerceIn(0.32f, 1.15f),
                        material = ImpactMaterial.TREE_WOOD,
                        label = "${spec.englishName} (${spec.malayalamName})"
                    )
                )
            }
            return true
        }

        // =========================================================================
        // 0. ZONE 1 CURATED THRISSUR CITY CORE KIT (SWARAJ ROUND, VADAKKUMNATHAN,
        //    PUTHANPALLY, SAKTHAN, VADAKKE, THRISSUR CENTRAL RAIL, MANIKANDANAL)
        // =========================================================================
        KeralaZone1KitBuilder.appendZone1Placements(
            roads = roads,
            bellmouths = bellmouths,
            instances = instances,
            buildingObbs = buildingObbs,
            circleObstacles = treeCircles,
            registerOcc = ::registerOcc
        )

        // =========================================================================
        // 0B. ZONE 2 & ZONE 3 CURATED CORRIDOR KITS (MANNUTHY 4-WAY, KUTHIRAN FOREST
        //     & TUNNEL PORTALS, OLLUR & ROB, PALIYEKKARA TOLL SURROUNDINGS, KODAKARA,
        //     CHALAKUDY SOUTH BUS BAY & COMMERCIAL STRIP, KURUMALI/CHALAKUDY RIVERS)
        // =========================================================================
        val isCuratedKitRoadClear: (Float, Float, Float) -> Boolean = { x, z, r ->
            val clearOfPaliyekkaraFlare = z !in -1926f..-1686f ||
                abs(x - Zone3Nh544SouthRenderer.TOLL_CENTER_X) >
                Zone3Nh544SouthRenderer.paliyekkaraFlareHalfWidthAtZ(z) + r + 2.0f
            val clearOfNattikaFlare = z !in -1985f..-1715f ||
                abs(x - Zone5Nh66CoastalRenderer.NATTIKA_CENTER_X) >
                Zone5Nh66CoastalRenderer.nattikaFlareHalfWidthAtZ(z) + r + 2.5f
            clearOfPaliyekkaraFlare &&
                clearOfNattikaFlare &&
                isPointClearOfAllRoads(x, z, roads, r) &&
                KeralaTreeCorridorProvider.isClearOfJunctions(
                    x, z, (r * 0.45f).coerceAtLeast(1.0f), bellmouths, mergeGores, endCaps
                ) &&
                !ShoranurRailwaySystem.isNearRailwayTrack(x, z, 9.5f)
        }
        KeralaZone2KitBuilder.appendZone2Placements(
            roads = roads,
            outInstances = instances,
            outObbs = buildingObbs,
            outCircles = treeCircles,
            isRoadClear = isCuratedKitRoadClear,
            registerOcc = ::registerOcc
        )
        KeralaZone3KitBuilder.appendZone3Placements(
            roads = roads,
            outInstances = instances,
            outObbs = buildingObbs,
            outCircles = treeCircles,
            isRoadClear = isCuratedKitRoadClear,
            registerOcc = ::registerOcc
        )
        KeralaZone4KitBuilder.appendZone4Placements(
            roads = roads,
            outInstances = instances,
            outObbs = buildingObbs,
            outCircles = treeCircles,
            isRoadClear = isCuratedKitRoadClear,
            registerOcc = ::registerOcc
        )
        KeralaZone5KitBuilder.appendZone5Placements(
            roads = roads,
            outInstances = instances,
            outObbs = buildingObbs,
            outCircles = treeCircles,
            isRoadClear = isCuratedKitRoadClear,
            registerOcc = ::registerOcc
        )
        // Seed exact OBB grid with all Zone 1..5 structures so seeded buildings never overlap any kit building!
        for (i in 0 until buildingObbs.size) {
            registerObb(buildingObbs[i])
        }

        // =========================================================================
        // 1. EXPLICIT PER-TOWN LANDMARK PLACEMENT (>= 3 LANDMARKS PER TOWN)
        // =========================================================================
        val landmarkSearchRadii = floatArrayOf(0f, 8f, 16f, 26f, 38f)
        for (profile in KeralaTownProfiles.ALL_PROFILES) {
            val lmRng = DeterministicRng(profile.seed xor 0x31337L)
            for (lm in profile.landmarks) {
                var placed = false
                outer@ for (sr in landmarkSearchRadii) {
                    val angles = if (sr == 0f) 1 else 8
                    for (ai in 0 until angles) {
                        val a = (ai.toFloat() / angles.toFloat()) * (2f * PI.toFloat())
                        val lx = lm.preferredX + cos(a) * sr
                        val lz = lm.preferredZ + sin(a) * sr
                        val (ok, _) = emitBuildingByModelId(
                            modelId = lm.modelId,
                            cx = lx, cz = lz,
                            yawRad = lm.yawRad,
                            profile = profile,
                            townRng = lmRng,
                            forcedSignLayer = lm.signLayer,
                            overrideScale = lm.scale,
                            allowTightSetback = false,
                            isCorner = false
                        )
                        if (ok) {
                            placed = true
                            break@outer
                        }
                    }
                }
                // Even if synthetic test road set doesn't have nearby roads around a distant town landmark,
                // placed=true on real Thrissur roads when clear; if not placed yet, skip cleanly to avoid road overlaps.
                if (!placed) {
                    // Nothing placed on top of a road!
                }
            }
        }

        // =========================================================================
        // 2. MAIN ROAD-RELATIVE TOWN / VILLAGE / RURAL GENERATION PASS
        // =========================================================================
        val townRngs = KeralaTownProfiles.ALL_PROFILES.associate { it.id to DeterministicRng(it.seed) }

        for (road in roads) {
            val pts = road.points
            if (pts.size < 2) continue
            val frames = road.frames
            val fallbackHalfW = (road.widthM * 0.5f).coerceAtLeast(4.2f)
            val isSwarajRing = road.id.contains("swaraj", ignoreCase = true)

            val sides = if (isSwarajRing) intArrayOf(1, -1) else intArrayOf(-1, 1)
            for (side in sides) {
                var lastBuildingArc = -999f
                var lastSecondRowArc = -999f
                val recentModels = ArrayDeque<String>(6)
                var lastPoleArc = -999f
                var prevPoleX = Float.NaN
                var prevPoleY = 0f
                var prevPoleZ = Float.NaN
                var lastFootpathArc = -999f
                var lastBusStopArc = -999f
                var lastTreeBeltArc = -999f
                var lastUnderstoryArc = -999f
                var lastFarWallArc = -999f
                var lastMilestoneArc = -999f
                var lastPropArc = -999f
                var lastPwdBoardArc = -999f
                var lastBarrierX = Float.NaN
                var lastBarrierZ = Float.NaN
                var totalArc = 0f

                for (segIdx in 0 until pts.size - 1) {
                    val p0 = pts[segIdx]
                    val p1 = pts[segIdx + 1]
                    val dx = p1.x - p0.x
                    val dz = p1.z - p0.z
                    val segLen = hypot(dx, dz)
                    if (segLen < 0.25f) continue
                    val tx = dx / segLen
                    val tz = dz / segLen
                    val nx = -tz * side
                    val nz = tx * side
                    val faceRoadYaw = atan2(-nx, nz)
                    val alongRoadYaw = atan2(-tx, tz)

                    // Outer shoulder edge for this segment (respects NH66/NH544 service roads & footpaths!)
                    val outerEdgeM = if (frames.isNotEmpty()) {
                        val f0 = frames[segIdx.coerceAtMost(frames.lastIndex)]
                        val f1 = frames[(segIdx + 1).coerceAtMost(frames.lastIndex)]
                        max(
                            KeralaTreeCorridorProvider.computeOuterShoulderOffsetM(road, f0),
                            KeralaTreeCorridorProvider.computeOuterShoulderOffsetM(road, f1)
                        )
                    } else {
                        fallbackHalfW + 1.45f
                    }

                    var s = 0f
                    val stepM = 3.0f
                    while (s < segLen) {
                        val rx = p0.x + tx * s
                        val rz = p0.z + tz * s
                        val curArc = totalArc + s

                        if (isSwarajRing) {
                            val probeX = rx + nx * (outerEdgeM + 2.5f)
                            val probeZ = rz + nz * (outerEdgeM + 2.5f)
                            if (hypot(probeX - 3.1f, probeZ - 18.0f) < 66.0f) {
                                s += stepM
                                continue
                            }
                        }

                        val segLu = landUseMap.queryRoadEdge(road.id, curArc, side)
                        if (segLu?.type == LandUseSegmentType.SPECIAL) {
                            s += stepM
                            continue
                        }
                        val match = KeralaTownProfiles.matchTown(rx, rz)
                        val zone = when (segLu?.type) {
                            LandUseSegmentType.TOWN_CORE -> RoadsideZoneKind.TOWN_CORE
                            LandUseSegmentType.TOWN_EDGE, LandUseSegmentType.VILLAGE -> RoadsideZoneKind.TOWN_TRANSITION
                            LandUseSegmentType.RURAL_TREE_BELT -> RoadsideZoneKind.TREE_BELT
                            else -> match?.zone ?: RoadsideZoneKind.TREE_BELT
                        }
                        val profile = segLu?.townId?.let { KeralaTownProfiles.profileById(it) } ?: match?.profile
                        val localRng = if (profile != null) townRngs[profile.id]!! else rng
                        val biome = when {
                            profile != null && zone == RoadsideZoneKind.TOWN_CORE -> profile.primaryBiome
                            profile != null && zone == RoadsideZoneKind.TOWN_TRANSITION -> profile.secondaryBiome
                            else -> classifyRuralBiome(rx, rz)
                        }

                        // -------------------------------------------------------------
                        // A. TOWN CORE (0-2m setback, wall-to-wall plots, corners, 2nd row)
                        // -------------------------------------------------------------
                        if (zone == RoadsideZoneKind.TOWN_CORE && profile != null) {
                            lastBarrierX = Float.NaN
                            val effectiveSubArea = when {
                                findNearestBellmouth(rx, rz, 46.0f) != null -> SubAreaZone.JUNCTION
                                match != null -> match.subArea
                                else -> SubAreaZone.CORE
                            }
                            val isKuthiranGhat = profile.id == KeralaTownId.KUTHIRAN

                            // 1) Footpaths & Slotted Drain Grates along outer town shoulder (skip continuous urban footpaths in Kuthiran ghat forest)
                            if (!isKuthiranGhat && curArc - lastFootpathArc >= 8.0f) {
                                val fpOff = outerEdgeM - 0.55f
                                val fx = rx + nx * fpOff
                                val fz = rz + nz * fpOff
                                if (isPointSafeFromRoadAndJunction(fx, fz, 0.25f, 2.0f)) {
                                    val fy = KeralaGroundHeightSampler.samplePropBaseY(fx, fz)
                                    val slabModel = if (localRng.chance(0.28f)) {
                                        KeralaPropsMeshGenerator.MODEL_DRAIN_COVER_GRATE
                                    } else {
                                        KeralaPropsMeshGenerator.MODEL_FOOTPATH_DRAIN_SLAB
                                    }
                                    instances.add(SceneryInstance(slabModel, fx, fy, fz, faceRoadYaw, 1.0f, halfX = 3.8f, halfZ = 0.95f))
                                    lastFootpathArc = curArc
                                }
                            }

                            // 2) Wall-to-Wall Frontage Row varied by SubAreaZone (CORE / JUNCTION / MARKET_LANE / EDGE)
                            val minBldgStep = when {
                                isKuthiranGhat -> 28.0f
                                effectiveSubArea == SubAreaZone.MARKET_LANE -> 3.2f
                                effectiveSubArea == SubAreaZone.EDGE -> 6.8f
                                else -> 3.8f
                            }
                            if (curArc - lastBuildingArc >= minBldgStep) {
                                val sidePocketChance = when (effectiveSubArea) {
                                    SubAreaZone.EDGE -> 0.20f
                                    SubAreaZone.JUNCTION -> 0.14f
                                    SubAreaZone.MARKET_LANE -> 0.05f
                                    SubAreaZone.CORE -> 0.08f
                                }
                                // Narrow side-lane / laterite compound wall pocket (no random roadside tree clutter in TOWN_CORE)
                                if (!isKuthiranGhat && localRng.chance(sidePocketChance)) {
                                    val wallOff = outerEdgeM + localRng.range(0.6f, 2.0f)
                                    val wx = rx + nx * wallOff; val wz = rz + nz * wallOff
                                    if (isPointSafeFromRoadAndJunction(wx, wz, 1.3f, 3.0f) && isOccClear(wx, wz, 2.2f)) {
                                        val wy = KeralaGroundHeightSampler.samplePropBaseY(wx, wz)
                                        instances.add(SceneryInstance(KeralaPropsMeshGenerator.MODEL_COMPOUND_WALL_GATE, wx, wy, wz, faceRoadYaw, 1.0f, halfX = 3.25f, halfZ = 0.4f))
                                        registerOcc(wx, wz, 2.2f, isBuilding = false)
                                    }
                                    lastBuildingArc = curArc + localRng.range(2.2f, 4.5f)
                                } else {
                                    var chosenModel = KeralaTownProfiles.pickWeighted(profile.buildingWeights, localRng)
                                    for (attempt in 0 until 12) {
                                        val isDup = chosenModel in recentModels
                                        val st = COMMERCIAL_BY_ID[chosenModel]?.storeys ?: 2
                                        val subAreaMismatch = (effectiveSubArea == SubAreaZone.EDGE && st >= 4 && attempt < 4) ||
                                            (effectiveSubArea == SubAreaZone.CORE && st == 1 && profile.maxStoreys >= 4 && attempt < 3)
                                        if (!isDup && !subAreaMismatch) break
                                        chosenModel = KeralaTownProfiles.pickWeighted(profile.buildingWeights, localRng)
                                    }
                                    val arch = COMMERCIAL_BY_ID[chosenModel]
                                    val specMeta = SPECIAL_BUILDINGS[chosenModel]
                                    val rawW = (arch?.widthM ?: (specMeta?.halfX?.times(2f) ?: 8.0f))
                                    val rawD = (arch?.depthM ?: (specMeta?.halfZ?.times(2f) ?: 8.0f))
                                    val basePlotScale = if (rawW > profile.maxPlotWidthM) {
                                        (profile.maxPlotWidthM / rawW).coerceIn(0.75f, 1.0f)
                                    } else if (rawW < profile.minPlotWidthM) {
                                        (profile.minPlotWidthM / rawW).coerceIn(1.0f, 1.25f)
                                    } else 1.0f
                                    val plotScale = when (effectiveSubArea) {
                                        SubAreaZone.MARKET_LANE -> (basePlotScale * localRng.range(0.86f, 0.96f)).coerceIn(0.72f, 1.15f)
                                        SubAreaZone.CORE -> (basePlotScale * localRng.range(0.98f, 1.08f)).coerceIn(0.78f, 1.25f)
                                        else -> basePlotScale
                                    }

                                    val setback = when {
                                        isKuthiranGhat -> localRng.range(2.6f, 5.2f)
                                        effectiveSubArea == SubAreaZone.MARKET_LANE -> localRng.range(0.20f, 1.15f)
                                        effectiveSubArea == SubAreaZone.CORE -> localRng.range(0.25f, 1.55f)
                                        effectiveSubArea == SubAreaZone.JUNCTION -> localRng.range(1.35f, 2.75f)
                                        else -> localRng.range(1.90f, 3.95f)
                                    }
                                    val bOff = outerEdgeM + setback + (rawD * plotScale) * 0.5f
                                    val bx = rx + nx * bOff
                                    val bz = rz + nz * bOff

                                    // Corner building check near intersections: angle 45 deg toward junction so both roads are faced!
                                    val nearBm = findNearestBellmouth(bx, bz, 30.0f)
                                    val isCorner = nearBm != null && hypot(bx - nearBm.centerPos.x, bz - nearBm.centerPos.z) > 15.0f
                                    val bYaw = if (isCorner && nearBm != null) {
                                        val toJunctionYaw = atan2(nearBm.centerPos.x - bx, bz - nearBm.centerPos.z)
                                        var delta = (toJunctionYaw - faceRoadYaw) % (2f * PI.toFloat())
                                        if (delta > PI.toFloat()) delta -= (2f * PI.toFloat())
                                        if (delta < -PI.toFloat()) delta += (2f * PI.toFloat())
                                        faceRoadYaw + delta * 0.42f
                                    } else {
                                        faceRoadYaw + localRng.range(-0.03f, 0.03f)
                                    }

                                    val (placed, actualW) = emitBuildingByModelId(
                                        modelId = chosenModel,
                                        cx = bx, cz = bz,
                                        yawRad = bYaw,
                                        profile = profile,
                                        townRng = localRng,
                                        overrideScale = plotScale,
                                        allowTightSetback = !isKuthiranGhat && effectiveSubArea != SubAreaZone.EDGE,
                                        isCorner = isCorner
                                    )
                                    if (placed) {
                                        recentModels.addLast(chosenModel)
                                        if (recentModels.size > 5) recentModels.removeFirst()
                                        lastBuildingArc = when {
                                            isKuthiranGhat -> curArc + localRng.range(34f, 60f)
                                            effectiveSubArea == SubAreaZone.MARKET_LANE -> curArc + (actualW * 0.48f + localRng.range(0.15f, 0.95f)).coerceAtLeast(3.0f)
                                            effectiveSubArea == SubAreaZone.EDGE -> curArc + (actualW * 0.66f + localRng.range(1.6f, 3.8f)).coerceAtLeast(5.2f)
                                            else -> curArc + (actualW * 0.52f + localRng.range(0.25f, 1.6f)).coerceAtLeast(3.4f)
                                        }

                                        // Corner bollard post at corner intersections
                                        if (isCorner) {
                                            val bolX = rx + nx * (outerEdgeM + 0.45f)
                                            val bolZ = rz + nz * (outerEdgeM + 0.45f)
                                            if (isPointSafeFromRoadAndJunction(bolX, bolZ, 0.5f, 2.5f)) {
                                                val bolY = KeralaGroundHeightSampler.samplePropBaseY(bolX, bolZ)
                                                instances.add(SceneryInstance(KeralaPropsMeshGenerator.MODEL_CORNER_BOLLARD_POST, bolX, bolY, bolZ, faceRoadYaw, 1.0f, halfX = 0.2f, halfZ = 0.2f))
                                            }
                                        }

                                        // Second-row urban depth behind main road frontage (skip in forest-dominated Kuthiran)
                                        if (!isKuthiranGhat && effectiveSubArea != SubAreaZone.EDGE && curArc - lastSecondRowArc >= 14.0f) {
                                            val row2Model = KeralaTownProfiles.pickWeighted(profile.buildingWeights, localRng)
                                            val r2Depth = (COMMERCIAL_BY_ID[row2Model]?.depthM ?: SPECIAL_BUILDINGS[row2Model]?.halfZ?.times(2f) ?: 8.5f)
                                            val row2Off = bOff + rawD * plotScale * 0.5f + localRng.range(4.0f, 8.0f) + r2Depth * 0.5f
                                            val r2x = rx + nx * row2Off
                                            val r2z = rz + nz * row2Off
                                            val (ok2, _) = emitBuildingByModelId(
                                                modelId = row2Model,
                                                cx = r2x, cz = r2z,
                                                yawRad = faceRoadYaw + localRng.range(-0.08f, 0.08f),
                                                profile = profile,
                                                townRng = localRng,
                                                overrideScale = 0.95f,
                                                allowTightSetback = false
                                            )
                                            if (ok2) {
                                                lastSecondRowArc = curArc
                                            }
                                        }
                                    }
                                }
                            }

                            // 3) Town-specific PWD Boards, Twin-Post Hanging Flex Banners & Shopfront Banners
                            val pwdInterval = if (effectiveSubArea == SubAreaZone.JUNCTION) 76.0f else 115.0f
                            if (curArc - lastPwdBoardArc >= pwdInterval && localRng.chance(0.65f)) {
                                val brdOff = outerEdgeM + 0.85f
                                val bx = rx + nx * brdOff
                                val bz = rz + nz * brdOff
                                if (isPointSafeFromRoadAndJunction(bx, bz, 1.1f, 4.5f) && isOccClear(bx, bz, 1.8f)) {
                                    val by = KeralaGroundHeightSampler.samplePropBaseY(bx, bz)
                                    val bannerChance = if (effectiveSubArea == SubAreaZone.MARKET_LANE) 0.62f else 0.42f
                                    val useBanner = localRng.chance(bannerChance) && profile.bannerLayers.isNotEmpty()
                                    val modelId = if (useBanner) {
                                        KeralaScenerySignBaker.hangingBannerModelId(profile.bannerLayers[localRng.nextInt(profile.bannerLayers.size)])
                                    } else {
                                        KeralaScenerySignBaker.freestandingBoardModelId(profile.pwdBoardLayers[localRng.nextInt(profile.pwdBoardLayers.size)])
                                    }
                                    instances.add(SceneryInstance(modelId, bx, by, bz, faceRoadYaw, 0.92f, halfX = 2.0f, halfZ = 0.3f))
                                    registerOcc(bx, bz, 1.8f, isBuilding = false)
                                    lastPwdBoardArc = curArc
                                }
                            }

                            // 4) KSEB Concrete Poles + Sagging Overhead Wire Spans + Transformers (30 m)
                            if (curArc - lastPoleArc >= 30.0f) {
                                val poleOff = outerEdgeM + 0.65f
                                val px = rx + nx * poleOff
                                val pz = rz + nz * poleOff
                                if (isPointSafeFromRoadAndJunction(px, pz, 1.25f, 4.5f) && isOccClear(px, pz, 1.35f)) {
                                    val py = KeralaGroundHeightSampler.samplePropBaseY(px, pz)
                                    val isXfmr = localRng.chance(0.12f) && isOccClear(px + nx * 1.1f, pz + nz * 1.1f, 2.0f)
                                    if (isXfmr) {
                                        val xfY = KeralaGroundHeightSampler.samplePropBaseY(px + nx * 0.9f, pz + nz * 0.9f)
                                        instances.add(SceneryInstance(KeralaPropsMeshGenerator.MODEL_KSEB_TRANSFORMER, px + nx * 0.9f, xfY, pz + nz * 0.9f, faceRoadYaw, 1.0f, halfX = 1.5f, halfZ = 0.9f))
                                        registerOcc(px + nx * 0.9f, pz + nz * 0.9f, 1.7f, isBuilding = false)
                                        treeCircles.add(CircleObstacleInput(px + nx * 0.9f, pz + nz * 0.9f, 1.25f, ImpactMaterial.METAL_SIGN_POLE, "KSEB Transformer"))
                                    } else {
                                        instances.add(SceneryInstance(KeralaPropsMeshGenerator.MODEL_KSEB_ELECTRIC_POLE, px, py, pz, faceRoadYaw, 1.0f, halfX = 0.95f, halfZ = 1.45f))
                                        registerOcc(px, pz, 1.05f, isBuilding = false)
                                        treeCircles.add(CircleObstacleInput(px, pz, 0.35f, ImpactMaterial.METAL_SIGN_POLE, "KSEB Electric Post"))
                                    }

                                    if (!prevPoleX.isNaN()) {
                                        val wdx = px - prevPoleX; val wdz = pz - prevPoleZ
                                        val spanDist = hypot(wdx, wdz)
                                        if (spanDist in 22.0f..38.0f) {
                                            instances.add(
                                                SceneryInstance(
                                                    modelId = KeralaPropsMeshGenerator.MODEL_OVERHEAD_WIRE_SPAN,
                                                    cx = (prevPoleX + px) * 0.5f, baseY = (prevPoleY + py) * 0.5f, cz = (prevPoleZ + pz) * 0.5f,
                                                    yawRad = atan2(-wdx / spanDist, wdz / spanDist),
                                                    scale = (spanDist / 30.0f).coerceIn(0.75f, 1.25f),
                                                    halfX = 1.0f, halfZ = spanDist * 0.5f
                                                )
                                            )
                                        }
                                    }
                                    prevPoleX = px; prevPoleY = py; prevPoleZ = pz
                                    lastPoleArc = curArc
                                }
                            }

                            // 5) Bus Stop Shelters with Town-Matched Bus Route Boards
                            if (curArc - lastBusStopArc >= 145.0f && localRng.chance(0.55f)) {
                                val bsOff = outerEdgeM + 1.15f
                                val bsx = rx + nx * bsOff; val bsz = rz + nz * bsOff
                                val c = cos(faceRoadYaw); val sn = sin(faceRoadYaw)
                                if (isBoxClearOfRoadsAndWorld(bsx, bsz, 2.7f, 1.45f, faceRoadYaw, 1.35f) &&
                                    isOccClear(bsx, bsz, 2.9f) &&
                                    isObbClear(bsx, bsz, 2.5f, 1.2f, c, sn, marginM = 0.1f)
                                ) {
                                    val bsy = KeralaGroundHeightSampler.sampleBuildingBaseY(bsx, bsz, 2.5f, 1.2f, faceRoadYaw)
                                    instances.add(SceneryInstance(KeralaPropsMeshGenerator.MODEL_BUS_STOP_SHELTER, bsx, bsy, bsz, faceRoadYaw, 1.0f, halfX = 2.6f, halfZ = 1.35f))
                                    val busBoardLayer = when (profile.id) {
                                        KeralaTownId.GURUVAYUR, KeralaTownId.CHAVAKKAD, KeralaTownId.TRIPRAYAR -> SignAtlasLayers.BUS_BOARD_PRIVATE_GVR
                                        KeralaTownId.SAKTHAN_VADAKKE, KeralaTownId.SHORANUR -> SignAtlasLayers.SIGN_BUS_PARCEL_CARGO
                                        else -> SignAtlasLayers.BUS_BOARD_KSRTC_THRISSUR
                                    }
                                    instances.add(SceneryInstance(KeralaScenerySignBaker.busStopBoardModelId(busBoardLayer), bsx + 1.15f * sn, bsy + 2.86f, bsz - 1.15f * c, faceRoadYaw, 1.0f, halfX = 2.05f, halfZ = 0.15f))
                                    registerOcc(bsx, bsz, 2.8f, isBuilding = true)
                                    val bsObb = ObbObstacleInput(bsx, bsz, c, sn, 2.5f, 1.2f, ImpactMaterial.CONCRETE_BUILDING, "Bus Stop Shelter")
                                    buildingObbs.add(bsObb)
                                    registerObb(bsObb)
                                    lastBusStopArc = curArc
                                }
                            }

                            // 6) Town-Distinct Street Props (varied by SubAreaZone: MARKET_LANE denser, EDGE lighter)
                            val propInterval = when (effectiveSubArea) {
                                SubAreaZone.MARKET_LANE -> 13.0f
                                SubAreaZone.EDGE -> 26.0f
                                else -> 18.0f
                            }
                            if (curArc - lastPropArc >= propInterval) {
                                val propModel = KeralaTownProfiles.pickWeighted(profile.propWeights, localRng)
                                val propOff = outerEdgeM + localRng.range(0.55f, 1.85f)
                                val vx = rx + nx * propOff
                                val vz = rz + nz * propOff
                                val checkR = if (propModel == KeralaPropsMeshGenerator.MODEL_PARKED_LORRY || propModel == KeralaPropsMeshGenerator.MODEL_HARBOUR_BOAT) 3.6f else 1.8f
                                if (isPointSafeFromRoadAndJunction(vx, vz, 1.25f, 4.5f) && isOccClear(vx, vz, checkR)) {
                                    val vy = KeralaGroundHeightSampler.samplePropBaseY(vx, vz)
                                    val propYaw = when (propModel) {
                                        KeralaPropsMeshGenerator.MODEL_PARKED_AUTO_RICKSHAW,
                                        KeralaPropsMeshGenerator.MODEL_PARKED_DELIVERY_VAN,
                                        KeralaPropsMeshGenerator.MODEL_PARKED_LORRY -> alongRoadYaw + localRng.range(-0.10f, 0.10f)
                                        else -> faceRoadYaw + localRng.range(-0.22f, 0.22f)
                                    }
                                    instances.add(SceneryInstance(propModel, vx, vy, vz, propYaw, 1.0f, halfX = 1.4f, halfZ = 1.6f))
                                    registerOcc(vx, vz, checkR * 0.85f, isBuilding = false)
                                    lastPropArc = curArc
                                }
                            }

                            // 7) Planned Town Avenue Trees (spaced footpath/pocket Gulmohar, Kanikkonna, or Junction Banyan/Peepal — ZERO random roadside clutter)
                            val treeInterval = when {
                                effectiveSubArea == SubAreaZone.JUNCTION -> 42.0f
                                else -> 32.0f
                            }
                            if (curArc - lastTreeBeltArc >= treeInterval) {
                                val tOff = outerEdgeM + 2.35f
                                val avenueSpec = if (effectiveSubArea == SubAreaZone.JUNCTION) {
                                    KeralaTreeSpeciesCatalog.byId["banyan"] ?: pickSpeciesForBiome(KeralaTreeBiome.TEMPLE_SACRED_GROVE, localRng)
                                } else {
                                    pickSpeciesForBiome(KeralaTreeBiome.TOWN_AVENUE, localRng)
                                }
                                if (placeTreeInstance(avenueSpec, rx + nx * tOff, rz + nz * tOff, localRng.range(0.86f, 1.04f), registerCollider = true, roadClearMargin = 2.0f, allowCanopyOverlap = false, localRng = localRng)) {
                                    lastTreeBeltArc = curArc
                                }
                            }
                        }

                        // -------------------------------------------------------------
                        // B. VILLAGE RIBBON (`TOWN_TRANSITION`: 2-8 m setbacks, dense trees between homes)
                        // -------------------------------------------------------------
                        else if (zone == RoadsideZoneKind.TOWN_TRANSITION) {
                            val villageRng = localRng
                            if (curArc - lastBuildingArc >= 18.0f) {
                                val setback = villageRng.range(2.2f, 7.8f) // Strict 2-8m setback!
                                val roll = villageRng.nextFloat()
                                val bModel = when {
                                    roll < 0.44f -> when (villageRng.nextInt(4)) {
                                        0 -> KeralaBuildingMeshGenerator.MODEL_HOMESTEAD_V0
                                        1 -> KeralaBuildingMeshGenerator.MODEL_HOMESTEAD_V1
                                        2 -> KeralaBuildingMeshGenerator.MODEL_HOMESTEAD_V2
                                        else -> KeralaBuildingMeshGenerator.MODEL_HOMESTEAD_V3
                                    }
                                    roll < 0.58f -> if (villageRng.chance(0.5f)) KeralaBuildingMeshGenerator.MODEL_GULF_HOUSE_V0 else KeralaBuildingMeshGenerator.MODEL_GULF_HOUSE_V1
                                    roll < 0.72f -> if (villageRng.chance(0.5f)) KeralaBuildingMeshGenerator.MODEL_RURAL_TEA_SHED else KeralaBuildingMeshGenerator.MODEL_MILMA_BOOTH
                                    else -> {
                                        val cand = if (profile != null) KeralaTownProfiles.pickWeighted(profile.buildingWeights, villageRng) else "bldg_shop_old_grocery_1f"
                                        val st = COMMERCIAL_BY_ID[cand]?.storeys ?: 2
                                        if (st <= 2) cand else "bldg_shop_old_tea_1f"
                                    }
                                }
                                val rawD = COMMERCIAL_BY_ID[bModel]?.depthM ?: (SPECIAL_BUILDINGS[bModel]?.halfZ?.times(2f) ?: 8.5f)
                                val bOff = outerEdgeM + setback + rawD * 0.5f
                                val hx = rx + nx * bOff
                                val hz = rz + nz * bOff
                                val (ok, _) = emitBuildingByModelId(
                                    modelId = bModel,
                                    cx = hx, cz = hz,
                                    yawRad = faceRoadYaw + villageRng.range(-0.10f, 0.10f),
                                    profile = profile,
                                    townRng = villageRng,
                                    allowTightSetback = false
                                )
                                if (ok) {
                                    // Compound wall & gate along village frontage
                                    val wallOff = outerEdgeM + 1.45f
                                    val wx = rx + nx * wallOff; val wz = rz + nz * wallOff
                                    if (isPointSafeFromRoadAndJunction(wx, wz, 1.3f, 3.5f) && isOccClear(wx, wz, 2.3f)) {
                                        val wy = KeralaGroundHeightSampler.samplePropBaseY(wx, wz)
                                        instances.add(SceneryInstance(KeralaPropsMeshGenerator.MODEL_COMPOUND_WALL_GATE, wx, wy, wz, faceRoadYaw, 1.0f, halfX = 3.25f, halfZ = 0.4f))
                                        registerOcc(wx, wz, 2.2f, isBuilding = false)
                                    }
                                    lastBuildingArc = curArc
                                }
                            }

                            // Village KSEB poles + overhead wires
                            if (curArc - lastPoleArc >= 34.0f) {
                                val px = rx + nx * (outerEdgeM + 0.85f)
                                val pz = rz + nz * (outerEdgeM + 0.85f)
                                if (isPointSafeFromRoadAndJunction(px, pz, 1.35f, 4.5f) && isOccClear(px, pz, 1.4f)) {
                                    val py = KeralaGroundHeightSampler.samplePropBaseY(px, pz)
                                    instances.add(SceneryInstance(KeralaPropsMeshGenerator.MODEL_KSEB_ELECTRIC_POLE, px, py, pz, faceRoadYaw, 1.0f, halfX = 0.95f, halfZ = 1.45f))
                                    registerOcc(px, pz, 1.1f, isBuilding = false)
                                    if (!prevPoleX.isNaN()) {
                                        val wdx = px - prevPoleX; val wdz = pz - prevPoleZ
                                        val sd = hypot(wdx, wdz)
                                        if (sd in 22f..40f) {
                                            instances.add(SceneryInstance(KeralaPropsMeshGenerator.MODEL_OVERHEAD_WIRE_SPAN, (prevPoleX + px) * 0.5f, (prevPoleY + py) * 0.5f, (prevPoleZ + pz) * 0.5f, atan2(-wdx / sd, wdz / sd), (sd / 30f).coerceIn(0.75f, 1.3f), halfX = 1.0f, halfZ = sd * 0.5f))
                                        }
                                    }
                                    prevPoleX = px; prevPoleY = py; prevPoleZ = pz
                                    lastPoleArc = curArc
                                }
                            }

                            // Dense village trees between homes & along rear groves
                            if (curArc - lastTreeBeltArc >= 4.8f) {
                                val dists = floatArrayOf(outerEdgeM + villageRng.range(1.6f, 4.4f), outerEdgeM + villageRng.range(7.2f, 16.0f), outerEdgeM + villageRng.range(18f, 34f))
                                for ((bandIdx, dOff) in dists.withIndex()) {
                                    val txp = rx + nx * dOff + tx * villageRng.range(-1.5f, 1.5f)
                                    val tzp = rz + nz * dOff + tz * villageRng.range(-1.5f, 1.5f)
                                    placeTreeInstance(pickSpeciesForBiome(biome, villageRng), txp, tzp, villageRng.range(0.88f, 1.16f), registerCollider = (bandIdx == 0), roadClearMargin = 1.45f, localRng = villageRng)
                                }
                                lastTreeBeltArc = curArc
                            }

                            if (curArc - lastUnderstoryArc >= 4.0f) {
                                for (u in 0 until 2) {
                                    val uOff = outerEdgeM + villageRng.range(1.3f, 4.2f)
                                    val ux = rx + nx * uOff + tx * villageRng.range(-1.4f, 1.4f)
                                    val uz = rz + nz * uOff + tz * villageRng.range(-1.4f, 1.4f)
                                    if (isPointSafeFromRoadAndJunction(ux, uz, 1.05f, 3.0f) && isPointClearOfBuildingObbGrid(ux, uz, 1.55f)) {
                                        val uy = KeralaGroundHeightSampler.sampleGroundY(ux, uz)
                                        val uModel = when (villageRng.nextInt(5)) {
                                            0 -> KeralaTreeMeshGenerator.MODEL_BANANA_CLUMP
                                            1 -> KeralaTreeMeshGenerator.MODEL_ROADSIDE_SHRUB
                                            2 -> KeralaTreeMeshGenerator.MODEL_FERN_CLUSTER
                                            3 -> KeralaTreeMeshGenerator.MODEL_TALL_GRASS
                                            else -> KeralaTreeMeshGenerator.MODEL_FALLEN_LEAVES
                                        }
                                        instances.add(SceneryInstance(uModel, ux, uy, uz, villageRng.range(0f, 6.28f), villageRng.range(0.88f, 1.18f), halfX = 1.6f, halfZ = 1.6f))
                                    }
                                }
                                lastUnderstoryArc = curArc
                            }
                        }

                        // -------------------------------------------------------------
                        // C. RURAL HIGHWAY / FOREST / PADDY BELT (`RURAL_TREE_BELT`)
                        // Zero buildings within 60 m of any road! Trees, ponds, paddy bunds & shrines only.
                        // -------------------------------------------------------------
                        else {
                            if (curArc - lastBuildingArc >= 115.0f && rng.chance(0.42f)) {
                                val featureRoll = rng.nextFloat()
                                when {
                                    biome == KeralaTreeBiome.RIVER_PADDY && featureRoll < 0.44f -> {
                                        val px = rx + nx * (outerEdgeM + 12.5f)
                                        val pz = rz + nz * (outerEdgeM + 12.5f)
                                        if (isBoxClearOfRoadsAndWorld(px, pz, 8.0f, 10.5f, faceRoadYaw, 2.2f, allowPaddyZone = true) && isOccClear(px, pz, 9.5f)) {
                                            val py = KeralaGroundHeightSampler.samplePropBaseY(px, pz)
                                            instances.add(SceneryInstance(KeralaPropsMeshGenerator.MODEL_PADDY_BUND_EDGE, px, py, pz, faceRoadYaw, 1.0f, halfX = 7.6f, halfZ = 10.5f))
                                            registerOcc(px, pz, 9.5f, isBuilding = true)
                                            lastBuildingArc = curArc
                                        }
                                    }
                                    featureRoll < 0.68f -> {
                                        val px = rx + nx * (outerEdgeM + 11.0f)
                                        val pz = rz + nz * (outerEdgeM + 11.0f)
                                        if (isBoxClearOfRoadsAndWorld(px, pz, 5.8f, 4.8f, faceRoadYaw, 2.2f) && isOccClear(px, pz, 6.2f)) {
                                            val py = KeralaGroundHeightSampler.samplePropBaseY(px, pz)
                                            instances.add(SceneryInstance(KeralaPropsMeshGenerator.MODEL_RURAL_POND_KULAM, px, py, pz, faceRoadYaw, 1.0f, halfX = 5.5f, halfZ = 4.5f))
                                            registerOcc(px, pz, 6.0f, isBuilding = true)
                                            lastBuildingArc = curArc
                                        }
                                    }
                                    else -> {
                                        val sx = rx + nx * (outerEdgeM + 3.2f)
                                        val sz = rz + nz * (outerEdgeM + 3.2f)
                                        if (isBoxClearOfRoadsAndWorld(sx, sz, 1.4f, 1.4f, faceRoadYaw, 1.5f) && isOccClear(sx, sz, 2.2f)) {
                                            val sy = KeralaGroundHeightSampler.samplePropBaseY(sx, sz)
                                            instances.add(SceneryInstance(KeralaPropsMeshGenerator.MODEL_WAYSIDE_SHRINE_KURISHADI, sx, sy, sz, faceRoadYaw, 1.0f, halfX = 1.2f, halfZ = 1.2f))
                                            registerOcc(sx, sz, 2.0f, isBuilding = false)
                                            lastBuildingArc = curArc
                                        }
                                    }
                                }
                            }

                            if (curArc - lastMilestoneArc >= 135.0f) {
                                val mx = rx + nx * (outerEdgeM + 0.65f)
                                val mz = rz + nz * (outerEdgeM + 0.65f)
                                if (isPointSafeFromRoadAndJunction(mx, mz, 1.15f, 4.0f)) {
                                    val my = KeralaGroundHeightSampler.samplePropBaseY(mx, mz)
                                    instances.add(SceneryInstance(KeralaPropsMeshGenerator.MODEL_MILESTONE_STONE, mx, my, mz, faceRoadYaw, 1.0f, halfX = 0.3f, halfZ = 0.2f))
                                    lastMilestoneArc = curArc
                                }
                            }

                            if (curArc - lastPoleArc >= 44.0f && side == 1) {
                                val px = rx + nx * (outerEdgeM + 1.05f)
                                val pz = rz + nz * (outerEdgeM + 1.05f)
                                if (isPointSafeFromRoadAndJunction(px, pz, 1.35f, 4.5f) && isOccClear(px, pz, 1.25f)) {
                                    val py = KeralaGroundHeightSampler.samplePropBaseY(px, pz)
                                    instances.add(SceneryInstance(KeralaPropsMeshGenerator.MODEL_KSEB_ELECTRIC_POLE, px, py, pz, faceRoadYaw, 1.0f, halfX = 0.95f, halfZ = 1.45f))
                                    registerOcc(px, pz, 1.0f, isBuilding = false)
                                    lastPoleArc = curArc
                                }
                            }

                            if (includeRuralForest) {
                                val bx = rx + nx * (outerEdgeM + 0.95f)
                                val bz = rz + nz * (outerEdgeM + 0.95f)
                                if (isPointSafeFromRoadAndJunction(bx, bz, 1.25f, 8.5f)) {
                                    if (!lastBarrierX.isNaN()) {
                                        val bDist = hypot(bx - lastBarrierX, bz - lastBarrierZ)
                                        if (bDist in 2.0f..14.0f && isPointClearOfAllRoads((lastBarrierX + bx) * 0.5f, (lastBarrierZ + bz) * 0.5f, roads, 1.1f)) {
                                            barrierSegments.add(BarrierSegmentInput(lastBarrierX, lastBarrierZ, bx, bz, halfThick = 0.65f))
                                        }
                                    }
                                    lastBarrierX = bx; lastBarrierZ = bz
                                } else {
                                    lastBarrierX = Float.NaN
                                }

                                if (curArc - lastUnderstoryArc >= 2.6f) {
                                    for (u in 0 until 3) {
                                        val uOff = outerEdgeM + rng.range(0.55f, 4.8f)
                                        val ux = rx + nx * uOff + tx * rng.range(-1.4f, 1.4f)
                                        val uz = rz + nz * uOff + tz * rng.range(-1.4f, 1.4f)
                                        if (isPointSafeFromRoadAndJunction(ux, uz, 0.95f, 3.0f) && isPointClearOfBuildingObbGrid(ux, uz, 1.55f)) {
                                            val uy = KeralaGroundHeightSampler.sampleGroundY(ux, uz)
                                            val roll = rng.nextFloat()
                                            val uModel = when {
                                                roll < 0.22f -> KeralaTreeMeshGenerator.MODEL_BANANA_CLUMP
                                                roll < 0.44f -> KeralaTreeMeshGenerator.MODEL_ROADSIDE_SHRUB
                                                roll < 0.64f -> KeralaTreeMeshGenerator.MODEL_FERN_CLUSTER
                                                roll < 0.82f -> KeralaTreeMeshGenerator.MODEL_TALL_GRASS
                                                roll < 0.91f -> KeralaTreeMeshGenerator.MODEL_FALLEN_LEAVES
                                                roll < 0.96f -> KeralaTreeMeshGenerator.MODEL_LATERITE_ROCK
                                                else -> KeralaTreeMeshGenerator.MODEL_FALLEN_LOG
                                            }
                                            val tint = rng.range(0.86f, 1.12f)
                                            instances.add(SceneryInstance(uModel, ux, uy, uz, rng.range(0f, 6.28f), rng.range(0.85f, 1.22f), tint, tint * rng.range(0.95f, 1.05f), tint * 0.93f, halfX = 1.7f, halfZ = 1.7f))
                                        }
                                    }
                                    lastUnderstoryArc = curArc
                                }

                                if (curArc - lastTreeBeltArc >= 3.3f) {
                                    placeTreeInstance(pickSpeciesForBiome(biome), rx + nx * (outerEdgeM + rng.range(0.9f, 2.2f)) + tx * rng.range(-1.1f, 1.1f), rz + nz * (outerEdgeM + rng.range(0.9f, 2.2f)) + tz * rng.range(-1.1f, 1.1f), rng.range(0.90f, 1.15f), registerCollider = true, roadClearMargin = 1.15f)
                                    placeTreeInstance(pickSpeciesForBiome(biome), rx + nx * (outerEdgeM + rng.range(4.2f, 9.8f)) + tx * rng.range(-1.8f, 1.8f), rz + nz * (outerEdgeM + rng.range(4.2f, 9.8f)) + tz * rng.range(-1.8f, 1.8f), rng.range(0.92f, 1.18f), registerCollider = false, roadClearMargin = 2.0f)
                                    if (rng.chance(0.75f)) {
                                        placeTreeInstance(pickSpeciesForBiome(biome), rx + nx * (outerEdgeM + rng.range(12.0f, 24.0f)) + tx * rng.range(-3.0f, 3.0f), rz + nz * (outerEdgeM + rng.range(12.0f, 24.0f)) + tz * rng.range(-3.0f, 3.0f), rng.range(0.95f, 1.18f), registerCollider = false, roadClearMargin = 2.8f)
                                    }
                                    if (rng.chance(0.48f)) {
                                        placeTreeInstance(pickSpeciesForBiome(biome), rx + nx * (outerEdgeM + rng.range(26.0f, 45.0f)) + tx * rng.range(-4.5f, 4.5f), rz + nz * (outerEdgeM + rng.range(26.0f, 45.0f)) + tz * rng.range(-4.5f, 4.5f), rng.range(0.96f, 1.20f), registerCollider = false, roadClearMargin = 3.5f)
                                    }
                                    lastTreeBeltArc = curArc
                                }

                                if (curArc - lastFarWallArc >= 34.0f) {
                                    val wx = rx + nx * (outerEdgeM + rng.range(54.0f, 68.0f))
                                    val wz = rz + nz * (outerEdgeM + rng.range(54.0f, 68.0f))
                                    if (isPointClearOfAllRoads(wx, wz, roads, 14.0f) && !ShoranurRailwaySystem.isNearRailwayTrack(wx, wz, 14.0f)) {
                                        val farModel = if (biome == KeralaTreeBiome.COASTAL_BACKWATER || biome == KeralaTreeBiome.RIVER_PADDY) {
                                            KeralaTreeMeshGenerator.MODEL_FAR_COCONUT_WALL
                                        } else {
                                            KeralaTreeMeshGenerator.MODEL_FAR_FOREST_WALL
                                        }
                                        val wy = KeralaGroundHeightSampler.sampleGroundY(wx, wz)
                                        instances.add(SceneryInstance(farModel, wx, wy, wz, faceRoadYaw, rng.range(0.95f, 1.18f), rng.range(0.90f, 1.06f), rng.range(0.94f, 1.06f), rng.range(0.90f, 1.04f), halfX = 24f, halfZ = 2f))
                                    }
                                    lastFarWallArc = curArc
                                }
                            }
                        }

                        s += stepM
                    }
                    totalArc += segLen
                }
            }
        }

        return SceneryWorldPlacement(
            instances = instances,
            buildingObbs = buildingObbs,
            treeCircles = treeCircles,
            barrierSegments = barrierSegments
        )
    }
}
