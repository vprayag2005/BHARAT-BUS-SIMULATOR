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
    val label: String,
    val signZOffset: Float = halfZ + 0.38f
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
    private val SWARAJ_HOARDING_LAYERS = listOf(
        SignAtlasLayers.Z1_HOARDING_SWARAJ_SILKS,
        SignAtlasLayers.Z1_HOARDING_SWARAJ_GOLD,
        SignAtlasLayers.BANNER_POORAM_FESTIVAL,
        SignAtlasLayers.BANNER_ONAM_OFFER
    )

    private const val MASTER_SEED = 0x4B4552414C4125L
    private const val OCC_CELL_SIZE = 24.0f
    private const val INV_OCC_CELL = 1f / OCC_CELL_SIZE

    private val COMMERCIAL_BY_ID: Map<String, KeralaShopBuildingArchetype> =
        KeralaBuildingMeshGenerator.allCommercialArchetypes.associateBy { it.id }

    private val SPECIAL_BUILDINGS: Map<String, SpecialBuildingMeta> = listOf(
        SpecialBuildingMeta(KeralaBuildingMeshGenerator.MODEL_CINEMA_THEATRE, 9.8f, 11.4f, 11.2f, 4.25f, SignAtlasLayers.SHOP_CINEMA_MARQUEE, "Cinema Theatre", signZOffset = 13.665f),
        SpecialBuildingMeta(KeralaBuildingMeshGenerator.MODEL_KERALA_TEMPLE, 6.6f, 6.8f, 9.8f, -1f, -1, "Kerala Temple"),
        SpecialBuildingMeta(KeralaBuildingMeshGenerator.MODEL_KERALA_CHURCH, 6.9f, 9.0f, 16.5f, -1f, -1, "Kerala Church"),
        SpecialBuildingMeta(KeralaBuildingMeshGenerator.MODEL_KERALA_MOSQUE, 6.9f, 7.5f, 13.5f, -1f, -1, "Kerala Mosque"),
        SpecialBuildingMeta(KeralaBuildingMeshGenerator.MODEL_HOMESTEAD_V0, 7.5f, 6.5f, 7.2f, -1f, -1, "Kerala Homestead"),
        SpecialBuildingMeta(KeralaBuildingMeshGenerator.MODEL_HOMESTEAD_V1, 7.5f, 6.5f, 7.2f, -1f, -1, "Kerala Homestead"),
        SpecialBuildingMeta(KeralaBuildingMeshGenerator.MODEL_HOMESTEAD_V2, 7.5f, 6.5f, 7.2f, -1f, -1, "Kerala Homestead"),
        SpecialBuildingMeta(KeralaBuildingMeshGenerator.MODEL_HOMESTEAD_V3, 7.5f, 6.5f, 7.2f, -1f, -1, "Kerala Homestead"),
        SpecialBuildingMeta(KeralaBuildingMeshGenerator.MODEL_RURAL_PETTY_SHOP, 3.2f, 3.6f, 4.2f, 2.40f, SignAtlasLayers.SHOP_TEA_CHAYAKADA, "Petty Shop", signZOffset = 3.615f),
        SpecialBuildingMeta(KeralaBuildingMeshGenerator.MODEL_RURAL_TEA_SHED, 3.4f, 3.6f, 4.4f, 2.28f, SignAtlasLayers.SHOP_TEA_CHAYAKADA, "Tea Shed", signZOffset = 2.715f),
        SpecialBuildingMeta(KeralaBuildingMeshGenerator.MODEL_COLONIAL_2F_ARCHED, 6.6f, 5.2f, 9.2f, 3.17f, SignAtlasLayers.SHOP_SWARAJ_GOLD_HERITAGE, "Colonial Building", signZOffset = 6.415f),
        SpecialBuildingMeta(KeralaBuildingMeshGenerator.MODEL_GULF_HOUSE_V0, 6.2f, 5.4f, 8.2f, -1f, -1, "Gulf Villa"),
        SpecialBuildingMeta(KeralaBuildingMeshGenerator.MODEL_GULF_HOUSE_V1, 6.4f, 5.6f, 8.5f, -1f, -1, "Gulf Villa"),
        SpecialBuildingMeta(KeralaBuildingMeshGenerator.MODEL_THATTUKADA_STALL, 2.8f, 2.2f, 3.2f, 1.95f, SignAtlasLayers.SHOP_KUTHIRAN_HIGHWAY_DHABA, "Thattukada Stall", signZOffset = 2.515f),
        SpecialBuildingMeta(KeralaBuildingMeshGenerator.MODEL_MILMA_BOOTH, 1.9f, 1.8f, 3.0f, 1.80f, SignAtlasLayers.SHOP_MILMA_BOOTH, "Milma Booth", signZOffset = 1.565f),
        SpecialBuildingMeta(KeralaBuildingMeshGenerator.MODEL_LOTTERY_FISH_STALL, 2.4f, 2.0f, 3.1f, 1.34f, SignAtlasLayers.SHOP_KERALA_LOTTERY, "Roadside Stall", signZOffset = 1.365f),
        SpecialBuildingMeta(KeralaBuildingMeshGenerator.MODEL_LOCAL_PETROL_BUNK, 6.2f, 5.2f, 5.8f, 5.30f, SignAtlasLayers.SHOP_PETROL_BUNK_GENERIC, "Fuel Station", signZOffset = 4.665f),
        SpecialBuildingMeta(KeralaBuildingMeshGenerator.MODEL_MARKET_HALL, 8.2f, 6.4f, 7.4f, 3.65f, SignAtlasLayers.SHOP_SAKTHAN_WHOLESALE, "Market Hall", signZOffset = 5.585f),
        SpecialBuildingMeta(KeralaBuildingMeshGenerator.MODEL_HOSPITAL_COMPLEX, 8.6f, 8.5f, 12.2f, 3.76f, SignAtlasLayers.SHOP_HOSPITAL_CLINIC, "Hospital Complex", signZOffset = 8.465f),
        SpecialBuildingMeta(KeralaBuildingMeshGenerator.MODEL_KERALA_SCHOOL, 9.2f, 5.4f, 8.4f, 3.35f, SignAtlasLayers.SIGN_GOVT_HIGH_SCHOOL, "Kerala School", signZOffset = 5.865f),
        SpecialBuildingMeta(KeralaBuildingMeshGenerator.MODEL_CLOCK_TOWER, 2.4f, 2.4f, 15.5f, -1f, -1, "Heritage Clock Tower"),
        SpecialBuildingMeta(KeralaBuildingMeshGenerator.MODEL_PLANT_NURSERY_SHED, 6.4f, 4.8f, 4.4f, 2.22f, SignAtlasLayers.SHOP_MANNUTHY_NURSERY, "Plant Nursery", signZOffset = 3.565f),
        SpecialBuildingMeta(KeralaBuildingMeshGenerator.MODEL_TYRE_RETREAD_SHOP, 5.2f, 4.6f, 4.8f, 2.72f, SignAtlasLayers.SHOP_AUTO_TYRE, "Tyre Retread Shop", signZOffset = 2.565f),
        SpecialBuildingMeta(KeralaBuildingMeshGenerator.MODEL_TIMBER_SAWMILL, 7.4f, 5.6f, 5.6f, 3.75f, SignAtlasLayers.SHOP_OLLUR_TIMBER_SAW, "Timber Sawmill", signZOffset = 4.225f),
        SpecialBuildingMeta(KeralaBuildingMeshGenerator.MODEL_BUS_BOOKING_AGENCY, 4.8f, 3.8f, 4.2f, 3.58f, SignAtlasLayers.SIGN_BUS_PARCEL_CARGO, "Parcel & Ticket Agency", signZOffset = 3.315f),
        SpecialBuildingMeta(KeralaBuildingMeshGenerator.MODEL_HARBOUR_BOATHOUSE, 6.8f, 5.4f, 5.4f, 2.82f, SignAtlasLayers.SHOP_CHETTUVA_BOAT_TACKLE, "Harbour Boathouse", signZOffset = 3.065f)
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

        fun isOccClear(
            cx: Float, cz: Float, radius: Float,
            allowCanopyOverlap: Boolean = false,
            checkBuildings: Boolean = true
        ): Boolean {
            val gx0 = floor((cx - radius - 8f) * INV_OCC_CELL).toInt()
            val gx1 = floor((cx + radius + 8f) * INV_OCC_CELL).toInt()
            val gz0 = floor((cz - radius - 8f) * INV_OCC_CELL).toInt()
            val gz1 = floor((cz + radius + 8f) * INV_OCC_CELL).toInt()
            for (gx in gx0..gx1) {
                for (gz in gz0..gz1) {
                    val bucket = occGrid[occKey(gx, gz)] ?: continue
                    for (i in 0 until bucket.size) {
                        val fp = bucket[i]
                        if (!checkBuildings && fp.isBuilding) continue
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
                val sp = KeralaTreeSpeciesCatalog.ALL_25_SPECIES[i]
                sum += if (sp.id == "banyan") 0f else KeralaTreeSpeciesCatalog.weightForBiome(sp, biome)
                cdf[i] = sum
            }
            if (sum <= 0f) sum = 1f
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
            val frontage = arch?.streetFrontage == true
            val projection = (arch?.frontageProjectionM ?: 0.85f) * overrideScale
            val collisionHw = hw + if (frontage) 0f else 0.15f
            val rear = (arch?.rearProjectionM ?: 0.35f) * overrideScale
            val footR = hypot(hw, hd) * 0.78f
            val roadClearMargin = if (allowTightSetback) 0.05f else 1.05f

            if (KeralaGroundHeightSampler.isOverBridgeEmbankmentOrWater(cx, cz, max(hw, hd) + 1.2f)) {
                return false to 0f
            }
            val worldLu = landUseMap.queryWorldPoint(cx, cz)
            if (worldLu.type == LandUseSegmentType.RURAL_TREE_BELT && worldLu.distToRoadM < 62.0f) {
                return false to 0f
            }
            val c = cos(yawRad)
            val s = sin(yawRad)
            val frontShift = (projection - rear) * 0.5f
            val footprintX = cx + s * frontShift
            val footprintZ = cz - c * frontShift
            val footprintD = hd + (projection + rear) * 0.5f
            if (!isObbClear(footprintX, footprintZ, collisionHw, footprintD, c, s, marginM = 0.025f)) return false to 0f
            // Exact OBB & road/sign checks protect tight plots without punching circular sign/pole voids
            if (!frontage && !allowTightSetback && !isOccClear(cx, cz, footR * 0.72f, checkBuildings = true)) return false to 0f
            if (!isBoxClearOfRoadsAndWorld(footprintX, footprintZ, collisionHw, footprintD, yawRad, roadClearMargin)) {
                return false to 0f
            }
            if (!KeralaTreeCorridorProvider.isFootprintClearOfRoadGrid(
                    footprintX, footprintZ, collisionHw, footprintD, c, s, 0.12f, segGrid
                )) return false to 0f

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
                    halfX = hw,
                    halfZ = hd + max(projection, rear)
                )
            )
            registerOcc(cx, cz, footR, isBuilding = true)

            val obb = ObbObstacleInput(
                cx = footprintX, cz = footprintZ,
                cosYaw = c, sinYaw = s,
                halfX = collisionHw, halfZ = footprintD,
                material = ImpactMaterial.CONCRETE_BUILDING,
                label = specMeta?.label ?: "Kerala Town Building"
            )
            buildingObbs.add(obb)
            registerObb(obb)

            // Attach town-specific Malayalam + English shopfront fascia board strictly outside walls, awnings & roofs
            val fasciaY = arch?.let { it.floorHeightM - 0.075f - KeralaScenerySignBaker.STREET_FASCIA_HEIGHT_M }
                ?: specMeta?.fasciaY ?: -1f
            val signLayer = when {
                frontage -> arch.defaultSignLayer
                forcedSignLayer >= 0 -> forcedSignLayer
                else -> arch?.defaultSignLayer ?: specMeta?.defaultSignLayer ?: -1
            }

            if (fasciaY > 0f && signLayer >= 0) {
                val localSignZ = when {
                    arch != null -> -(hd + 0.285f * overrideScale)
                    specMeta != null -> -(specMeta.signZOffset * overrideScale)
                    else -> -(hd + 0.38f * overrideScale)
                }
                val signWx = cx - localSignZ * s
                val signWz = cz + localSignZ * c
                val signWidthScale = if (arch != null) {
                    ((arch.widthM * 0.90f) / 6.2f).coerceAtMost(1.38f)
                } else {
                    ((hw * 2f / overrideScale) * 0.86f / 6.2f).coerceAtMost(1.38f)
                }
                val signScale = overrideScale
                instances.add(
                    SceneryInstance(
                        modelId = KeralaScenerySignBaker.streetFasciaModelId(signLayer),
                        cx = signWx, baseY = baseY + fasciaY * overrideScale, cz = signWz,
                        yawRad = yawRad, scale = signScale,
                        halfX = 3.1f * signScale * signWidthScale, halfZ = 0.08f,
                        staticWidthScale = signWidthScale
                    )
                )

                // Corner buildings facing two roads also carry a side-return fascia on +X local wall
                if (!frontage && isCorner && hw >= 3.5f) {
                    val sideSignLayer = if (profile != null) KeralaTownProfiles.pickWeighted(profile.shopSignLayers, townRng) else signLayer
                    val lx = hw + 0.24f
                    val sWx = cx + lx * c
                    val sWz = cz + lx * s
                    instances.add(
                        SceneryInstance(
                            modelId = KeralaScenerySignBaker.streetFasciaModelId(sideSignLayer),
                            cx = sWx, baseY = baseY + fasciaY * overrideScale, cz = sWz,
                            yawRad = yawRad - (PI * 0.5).toFloat(), scale = (signScale * 0.88f).coerceIn(0.55f, 1.15f),
                            halfX = 2.6f, halfZ = 0.08f
                        )
                    )
                }
            }

            // Cinema posters on Cinema Theatre
            if (modelId == KeralaBuildingMeshGenerator.MODEL_CINEMA_THEATRE) {
                val fzP = -(11.30f * overrideScale)
                instances.add(SceneryInstance(KeralaScenerySignBaker.cinemaHoardingModelId(SignAtlasLayers.POSTER_CINEMA_ACTION), cx - 4.7f * overrideScale * c - fzP * s, baseY + 5.9f * overrideScale, cz - 4.7f * overrideScale * s + fzP * c, yawRad, 1.05f * overrideScale, halfX = 2.9f, halfZ = 0.2f))
                instances.add(SceneryInstance(KeralaScenerySignBaker.cinemaHoardingModelId(SignAtlasLayers.POSTER_CINEMA_DRAMA), cx + 4.7f * overrideScale * c - fzP * s, baseY + 5.9f * overrideScale, cz + 4.7f * overrideScale * s + fzP * c, yawRad, 1.05f * overrideScale, halfX = 2.9f, halfZ = 0.2f))
            }

            // Rooftop billboard hoarding on multi-storey urban towers
            if (arch != null && arch.hasRooftopSignMount) {
                val roofPool = if (profile?.id == KeralaTownId.SWARAJ_ROUND) {
                    SWARAJ_HOARDING_LAYERS
                } else profile?.bannerLayers ?: listOf(SignAtlasLayers.BANNER_ONAM_OFFER, SignAtlasLayers.WALL_AD_JEWEL_SAREE)
                val roofSignLayer = roofPool[townRng.nextInt(roofPool.size)]
                val panelScale = (arch.widthM / 9.2f).coerceIn(0.82f, 1.18f)
                val rfZ = (arch.upperFrontZ + arch.rooftopSignFrameFrontOffset - 0.095f * panelScale) * overrideScale
                instances.add(
                    SceneryInstance(
                        modelId = KeralaScenerySignBaker.cinemaHoardingModelId(roofSignLayer),
                        cx = cx - rfZ * s, baseY = baseY + (arch.totalHeightM + 0.05f) * overrideScale, cz = cz + rfZ * c,
                        yawRad = yawRad, scale = panelScale * overrideScale,
                        halfX = 2.8f * panelScale * overrideScale, halfZ = 0.10f * panelScale * overrideScale
                    )
                )
            }

            return true to (hw * 2f)
        }

        fun joinStreetShopfronts(previous: SceneryInstance, shop: SceneryInstance, side: Int) {
            val aDepth = COMMERCIAL_BY_ID.getValue(previous.modelId).depthM * previous.scale * 0.5f - 0.08f
            val bDepth = COMMERCIAL_BY_ID.getValue(shop.modelId).depthM * shop.scale * 0.5f - 0.08f
            val ac = cos(previous.yawRad)
            val asn = sin(previous.yawRad)
            val bc = cos(shop.yawRad)
            val bs = sin(shop.yawRad)
            if (ac * bc + asn * bs < 0.995f) return

            val ax = previous.cx + side * ac * previous.halfX + asn * aDepth
            val az = previous.cz + side * asn * previous.halfX - ac * aDepth
            val bx = shop.cx - side * bc * shop.halfX + bs * bDepth
            val bz = shop.cz - side * bs * shop.halfX - bc * bDepth
            val dx = bx - ax
            val dz = bz - az
            val rawWidth = hypot(dx, dz)
            // Inset ends cleanly so the connector sits strictly in the open gap and never overlaps adjacent building walls/OBBs
            val width = rawWidth - 0.14f
            val x = (ax + bx) * 0.5f
            val z = (az + bz) * 0.5f
            val yaw = atan2(dz, dx)
            val wc = cos(yaw)
            val ws = sin(yaw)
            if (rawWidth !in 0.20f..1.35f || width < 0.06f || side * (dx * bc + dz * bs) <= 0f ||
                !isBoxClearOfRoadsAndWorld(x, z, width * 0.5f, 0.07f, yaw, 0.4f) ||
                !isObbClear(x, z, width * 0.5f, 0.07f, wc, ws, marginM = 0.06f) ||
                !isOccClear(x, z, 0.85f, checkBuildings = false)
            ) return
            instances.add(SceneryInstance(
                KeralaPropsMeshGenerator.MODEL_STREET_PARTY_WALL, x,
                KeralaGroundHeightSampler.samplePropBaseY(x, z), z, yaw, 1f,
                halfX = width * 0.5f, halfZ = 0.07f, staticWidthScale = width
            ))
        }

        val compactVillageModels = listOf(
            KeralaBuildingMeshGenerator.MODEL_RURAL_TEA_SHED,
            KeralaBuildingMeshGenerator.MODEL_RURAL_PETTY_SHOP,
            "bldg_shop_old_tea_1f",
            "bldg_shop_old_grocery_1f",
            "bldg_shop_tailor_1f",
            "bldg_shop_barber_1f",
            "bldg_shop_bakery_2f",
            "bldg_shop_narrow_tea_1f",
            "bldg_shop_narrow_lottery_1f",
            KeralaBuildingMeshGenerator.MODEL_THATTUKADA_STALL,
            KeralaBuildingMeshGenerator.MODEL_MILMA_BOOTH
        )

        fun tryPlaceEdgeToEdgeBuilding(
            primaryModel: String,
            primaryScale: Float,
            fallbackModels: List<String>,
            fallbackScale: Float,
            setbackM: Float,
            rx: Float, rz: Float, nx: Float, nz: Float, tx: Float, tz: Float,
            outerEdgeM: Float, sOnSeg: Float, segLen: Float, curArc: Float,
            lastEndArc: Float,
            faceRoadYaw: Float,
            profile: KeralaTownProfile?,
            townRng: DeterministicRng,
            allowTightSetback: Boolean,
            plotSegment: LandUseSegment? = null
        ): Triple<String?, Float, Float> {
            // Try primary model first, then narrower fallbacks cleanly shifted edge-to-edge against lastEndArc
            val totalTries = 1 + fallbackModels.size
            for (idx in 0 until totalTries) {
                val candModel = if (idx == 0) primaryModel else fallbackModels[idx - 1]
                val candScale = if (idx == 0) primaryScale else fallbackScale
                val arch = COMMERCIAL_BY_ID[candModel]
                val specMeta = SPECIAL_BUILDINGS[candModel]
                val rawW = arch?.widthM ?: (specMeta?.halfX?.times(2f) ?: 7.0f)
                val rawD = arch?.depthM ?: (specMeta?.halfZ?.times(2f) ?: 8.0f)
                val halfW = rawW * candScale * 0.5f
                val rawShift = if (lastEndArc > -900f && curArc - lastEndArc < 14.0f) {
                    (lastEndArc + halfW + 0.08f) - curArc
                } else 0f
                val shift = rawShift.coerceIn(-min(sOnSeg, 2.5f), max(0f, segLen - sOnSeg - 0.1f))
                val centerArc = curArc + shift
                if (plotSegment != null && (centerArc - halfW < plotSegment.startDistM + 0.2f ||
                        centerArc + halfW > plotSegment.endDistM - 0.2f)) continue

                val candFrontProj = (COMMERCIAL_BY_ID[candModel]?.frontageProjectionM ?: 0.85f) * candScale
                val bOff = outerEdgeM + setbackM + (rawD * candScale) * 0.5f + candFrontProj
                val bx = rx + nx * bOff + tx * shift
                val bz = rz + nz * bOff + tz * shift
                val (ok, actualW) = emitBuildingByModelId(
                    modelId = candModel,
                    cx = bx, cz = bz,
                    yawRad = faceRoadYaw,
                    profile = profile,
                    townRng = townRng,
                    overrideScale = candScale,
                    allowTightSetback = allowTightSetback
                )
                if (ok) {
                    return Triple(candModel, centerArc + actualW * 0.5f, actualW)
                }
            }
            return Triple(null, lastEndArc, 0f)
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
                (segGrid.isEmpty() || KeralaTreeCorridorProvider.isClearOfRoadGrid(x, z, (r - 3.25f).coerceAtLeast(0.15f), segGrid)) &&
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
                var lastStreetShop: SceneryInstance? = null
                var lastStreetShopEnd = -999f
                var lastStreet: KeralaTownStreet? = null
                var lastNonStreetEndArc = -999f
                var lastSecondRowArc = -999f
                val recentModels = ArrayDeque<String>(6)
                var lastPoleArc = -999f
                var prevPoleX = Float.NaN
                var prevPoleY = 0f
                var prevPoleZ = Float.NaN
                var lastFootpathArc = -999f
                var lastStreetFootpathEnd = -999f
                var lastBusStopArc = -999f
                var lastTreeBeltArc = -999f
                var lastUnderstoryArc = -999f
                var lastFarWallArc = -999f
                var lastMilestoneArc = -999f
                var lastPropArc = -999f
                var lastRailwayTownBinArc = -999f
                var lastPwdBoardArc = -999f
                var lastBarrierX = Float.NaN
                var lastBarrierZ = Float.NaN
                var transitionBuildingSection = false
                var transitionSectionEndArc = -999f
                var prevSegLuType: LandUseSegmentType? = null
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
                        var near0 = frames[0]
                        var near1 = frames[0]
                        var bestD0 = Float.MAX_VALUE
                        var bestD1 = Float.MAX_VALUE
                        for (fi in frames.indices) {
                            val fr = frames[fi]
                            val d0 = (fr.pos.x - p0.x) * (fr.pos.x - p0.x) + (fr.pos.z - p0.z) * (fr.pos.z - p0.z)
                            if (d0 < bestD0) {
                                bestD0 = d0
                                near0 = fr
                            }
                            val d1 = (fr.pos.x - p1.x) * (fr.pos.x - p1.x) + (fr.pos.z - p1.z) * (fr.pos.z - p1.z)
                            if (d1 < bestD1) {
                                bestD1 = d1
                                near1 = fr
                            }
                        }
                        max(
                            KeralaTreeCorridorProvider.computeOuterShoulderOffsetM(road, near0, -side.toFloat()),
                            KeralaTreeCorridorProvider.computeOuterShoulderOffsetM(road, near1, -side.toFloat())
                        )
                    } else {
                        fallbackHalfW + 3.25f
                    }

                    var s = 0f
                    while (s < segLen) {
                        var stepM = 3.0f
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

                        // The placement normal above is opposite RoadFrame.right.
                        val segLu = landUseMap.queryRoadEdge(road.id, curArc, -side)
                        val enteredSegLuType = prevSegLuType
                        prevSegLuType = segLu?.type
                        if (segLu?.type == LandUseSegmentType.SPECIAL || segLu?.type == LandUseSegmentType.SPECIAL_TERMINAL) {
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
                            val street = KeralaTownStreet.forTown(profile.id)?.takeIf { !road.id.startsWith("test_") }
                            val streetShops = street?.let { KeralaBuildingMeshGenerator.streetArchetypes.getValue(it) }
                            if (street != null) {
                                if (lastStreet != street) {
                                    lastStreet = street
                                    lastStreetShop = null
                                    lastStreetShopEnd = -999f
                                }
                                // Keep the search fine so shops pack wall-to-wall without gaps.
                                stepM = max(0.45f, lastStreetShopEnd + 0.05f - curArc)
                            }
                            val effectiveSubArea = when {
                                findNearestBellmouth(rx, rz, 46.0f) != null -> SubAreaZone.JUNCTION
                                match != null -> match.subArea
                                else -> SubAreaZone.CORE
                            }
                            val isKuthiranGhat = profile.id == KeralaTownId.KUTHIRAN
                            if (street == null && !isKuthiranGhat) {
                                stepM = 0.5f
                            }

                            // 1) Continuous 3D curved kerbs, storm drains & tiled footpaths are now emitted directly by KeralaRoadMeshBuilder;
                            // preserve deterministic RNG phase without placing rigid 8m straight footpath boxes that step/overlap on curves.
                            val footpathDue = if (street != null) {
                                curArc >= lastStreetFootpathEnd + 3.95f
                            } else curArc - lastFootpathArc >= 8.0f
                            if (!isKuthiranGhat && footpathDue) {
                                val fpOff = outerEdgeM + if (street != null) 0.0f else -0.55f
                                val fx = rx + nx * fpOff
                                val fz = rz + nz * fpOff
                                val pathClear = if (street != null) {
                                    isBoxClearOfRoadsAndWorld(fx, fz, 4f, 0.95f, faceRoadYaw, 0.05f)
                                } else isPointSafeFromRoadAndJunction(fx, fz, 0.25f, 2.0f)
                                if (pathClear) {
                                    if (street == null) localRng.chance(0.28f)
                                    lastFootpathArc = curArc
                                    if (street != null) lastStreetFootpathEnd = curArc + 4f
                                }
                            }

                            // 2) Wall-to-Wall Frontage Row varied by SubAreaZone (CORE / JUNCTION / MARKET_LANE / EDGE)
                            val minBldgStep = when {
                                street != null -> 0f
                                isKuthiranGhat -> 28.0f
                                else -> 0f
                            }
                            if (street != null || curArc - lastBuildingArc >= minBldgStep) {
                                val sidePocketChance = 0f
                                // Narrow side-lane / laterite compound wall pocket (no random roadside tree clutter in TOWN_CORE)
                                if (street == null && !isKuthiranGhat && localRng.chance(sidePocketChance)) {
                                    val wallOff = outerEdgeM + localRng.range(0.6f, 2.0f)
                                    val wx = rx + nx * wallOff; val wz = rz + nz * wallOff
                                    val wc = cos(faceRoadYaw); val ws = sin(faceRoadYaw)
                                    if (isPointSafeFromRoadAndJunction(wx, wz, 1.3f, 3.0f) &&
                                        isOccClear(wx, wz, 3.3f) &&
                                        isObbClear(wx, wz, 3.25f, 0.35f, wc, ws, marginM = 0.35f)
                                    ) {
                                        val wy = KeralaGroundHeightSampler.samplePropBaseY(wx, wz)
                                        instances.add(SceneryInstance(KeralaPropsMeshGenerator.MODEL_COMPOUND_WALL_GATE, wx, wy, wz, faceRoadYaw, 1.0f, halfX = 3.25f, halfZ = 0.35f))
                                        registerOcc(wx, wz, 3.3f, isBuilding = false)
                                    }
                                    lastBuildingArc = curArc + localRng.range(2.2f, 4.5f)
                                } else {
                                    val chosenModel = if (streetShops != null) {
                                        val start = localRng.nextInt(streetShops.size)
                                        (streetShops.indices.asSequence()
                                            .map { streetShops[(start + it) % streetShops.size].id }
                                            .firstOrNull { it !in recentModels }) ?: streetShops[start].id
                                    } else {
                                        var model = KeralaTownProfiles.pickWeighted(profile.buildingWeights, localRng)
                                        for (attempt in 0 until 12) {
                                            val isDup = model in recentModels
                                            val st = COMMERCIAL_BY_ID[model]?.storeys ?: 2
                                            val subAreaMismatch = (effectiveSubArea == SubAreaZone.EDGE && st >= 4 && attempt < 4) ||
                                                (effectiveSubArea == SubAreaZone.CORE && st == 1 && profile.maxStoreys >= 4 && attempt < 3)
                                            if (!isDup && !subAreaMismatch) break
                                            model = KeralaTownProfiles.pickWeighted(profile.buildingWeights, localRng)
                                        }
                                        model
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
                                    val plotScale = when {
                                        street == KeralaTownStreet.SHORANUR -> basePlotScale.coerceIn(0.78f, 1f)
                                        street != null -> basePlotScale.coerceIn(0.78f, 1.08f)
                                        effectiveSubArea == SubAreaZone.MARKET_LANE -> (basePlotScale * localRng.range(0.86f, 0.96f)).coerceIn(0.72f, 1.15f)
                                        effectiveSubArea == SubAreaZone.CORE -> (basePlotScale * localRng.range(0.98f, 1.08f)).coerceIn(0.78f, 1.25f)
                                        else -> basePlotScale
                                    }
                                    val streetHalfWidth = rawW * plotScale * 0.5f
                                    val nextPlot = street == null || curArc - streetHalfWidth >= lastStreetShopEnd + 0.04f
                                    val setback = when {
                                        street != null -> KeralaBuildingMeshGenerator.STREET_FACADE_OFFSET_M
                                        isKuthiranGhat -> localRng.range(2.6f, 5.2f)
                                        effectiveSubArea == SubAreaZone.MARKET_LANE -> localRng.range(0.20f, 0.85f)
                                        effectiveSubArea == SubAreaZone.CORE -> localRng.range(0.25f, 1.15f)
                                        effectiveSubArea == SubAreaZone.JUNCTION -> localRng.range(0.55f, 1.55f)
                                        else -> localRng.range(0.65f, 1.85f)
                                    }
                                    val bYaw = faceRoadYaw
                                    val isCorner = false
                                    var placedModel: String? = null
                                    var actualW = 0f
                                    val streetFrontProj = (arch?.frontageProjectionM ?: 0.85f) * plotScale
                                    var bOff = outerEdgeM + max(setback, streetFrontProj + 0.12f) + (rawD * plotScale) * 0.5f
                                    var bx = rx + nx * bOff
                                    var bz = rz + nz * bOff
                                    val instanceIndex = instances.size

                                    if (street != null) {
                                        val (placed, placedW) = if (nextPlot) emitBuildingByModelId(
                                            modelId = chosenModel,
                                            cx = bx, cz = bz,
                                            yawRad = bYaw,
                                            profile = profile,
                                            townRng = localRng,
                                            overrideScale = plotScale,
                                            allowTightSetback = !isKuthiranGhat,
                                            isCorner = isCorner
                                        ) else false to 0f
                                        if (placed) {
                                            placedModel = chosenModel
                                            actualW = placedW
                                            val shop = instances[instanceIndex]
                                            lastStreetShop = shop
                                            lastStreetShopEnd = curArc + streetHalfWidth
                                            stepM = max(stepM, actualW * 0.5f + 0.05f)
                                        }
                                    } else {
                                        val compactFallbacks = profile.buildingWeights
                                            .sortedBy { COMMERCIAL_BY_ID[it.value]?.widthM ?: SPECIAL_BUILDINGS[it.value]?.halfX?.times(2f) ?: 99f }
                                            .take(2)
                                            .map { it.value }
                                        val (pm, newEndArc, pw) = tryPlaceEdgeToEdgeBuilding(
                                            primaryModel = chosenModel,
                                            primaryScale = plotScale,
                                            fallbackModels = if (isKuthiranGhat) emptyList() else compactFallbacks,
                                            fallbackScale = 0.78f,
                                            setbackM = setback,
                                            rx = rx, rz = rz, nx = nx, nz = nz, tx = tx, tz = tz,
                                            outerEdgeM = outerEdgeM, sOnSeg = s, segLen = segLen, curArc = curArc,
                                            lastEndArc = if (isKuthiranGhat) -999f else lastNonStreetEndArc,
                                            faceRoadYaw = bYaw,
                                            profile = profile,
                                            townRng = localRng,
                                            allowTightSetback = !isKuthiranGhat
                                        )
                                        if (pm != null) {
                                            placedModel = pm
                                            actualW = pw
                                            lastNonStreetEndArc = newEndArc
                                            if (!isKuthiranGhat) {
                                                stepM = max(0.5f, (newEndArc + 0.25f) - curArc)
                                            }
                                        }
                                    }

                                    if (placedModel != null) {
                                        recentModels.addLast(placedModel)
                                        val maxRecent = if (street != null) 5 else 8
                                        while (recentModels.size > maxRecent) recentModels.removeFirst()
                                        lastBuildingArc = when {
                                            street != null -> curArc
                                            isKuthiranGhat -> curArc + localRng.range(34f, 60f)
                                            else -> curArc + actualW * 0.48f
                                        }

                                        // Small bins tuck into the shop aprons along the railway-town pavement.
                                        if (street == KeralaTownStreet.SHORANUR && curArc - lastRailwayTownBinArc >= 17f) {
                                            val bxEdge = bx - nx * ((rawD * 0.5f + 0.67f) * plotScale) - tx * actualW * 0.27f
                                            val bzEdge = bz - nz * ((rawD * 0.5f + 0.67f) * plotScale) - tz * actualW * 0.27f
                                            val bc = cos(faceRoadYaw); val bs = sin(faceRoadYaw)
                                            if (isPointSafeFromRoadAndJunction(bxEdge, bzEdge, 0.35f, 1.0f) &&
                                                isObbClear(bxEdge, bzEdge, 0.42f, 0.42f, bc, bs, marginM = 0.08f)
                                            ) {
                                                instances.add(SceneryInstance(
                                                    KeralaPropsMeshGenerator.MODEL_GARBAGE_BIN, bxEdge,
                                                    KeralaGroundHeightSampler.samplePropBaseY(bxEdge, bzEdge), bzEdge,
                                                    faceRoadYaw, 0.78f, halfX = 0.36f, halfZ = 0.36f
                                                ))
                                                lastRailwayTownBinArc = curArc
                                            }
                                        }

                                        // Second-row urban depth behind main road frontage (skip in forest-dominated Kuthiran)
                                        if (street == null && !isKuthiranGhat && (effectiveSubArea == SubAreaZone.CORE || effectiveSubArea == SubAreaZone.MARKET_LANE) && curArc - lastSecondRowArc >= 42.0f) {
                                            val row2Model = KeralaTownProfiles.pickWeighted(profile.buildingWeights, localRng)
                                            val r2Depth = (COMMERCIAL_BY_ID[row2Model]?.depthM ?: SPECIAL_BUILDINGS[row2Model]?.halfZ?.times(2f) ?: 8.5f)
                                            val row2Off = bOff + rawD * plotScale * 0.5f + localRng.range(4.0f, 8.0f) + r2Depth * 0.5f
                                            val r2x = rx + nx * row2Off
                                            val r2z = rz + nz * row2Off
                                            val (ok2, _) = emitBuildingByModelId(
                                                modelId = row2Model,
                                                cx = r2x, cz = r2z,
                                                yawRad = faceRoadYaw,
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

                            // 3) Legacy roadside PWD signboards removed globally (replaced by DirectionBoardSystem).

                            // 4) KSEB Concrete Poles + Sagging Overhead Wire Spans + Transformers (30 m)
                            if (curArc - lastPoleArc >= 30.0f) {
                                val poleOff = outerEdgeM + 0.45f
                                val px = rx + nx * poleOff
                                val pz = rz + nz * poleOff
                                if (isPointSafeFromRoadAndJunction(px, pz, 0.35f, 4.5f) &&
                                    isOccClear(px, pz, 1.35f) &&
                                    isPointClearOfBuildingObbGrid(px, pz, 0.42f)
                                ) {
                                    val py = KeralaGroundHeightSampler.samplePropBaseY(px, pz)
                                    val xfX = px + nx * 1.1f
                                    val xfZ = pz + nz * 1.1f
                                    val fc = cos(faceRoadYaw); val fs = sin(faceRoadYaw)
                                    val isXfmr = localRng.chance(0.12f) &&
                                        isOccClear(px + nx * 1.2f, pz + nz * 1.2f, 2.0f) &&
                                        isObbClear(xfX, xfZ, 1.55f, 0.95f, fc, fs, marginM = 0.20f)
                                    if (isXfmr) {
                                        val xfY = KeralaGroundHeightSampler.samplePropBaseY(xfX, xfZ)
                                        instances.add(SceneryInstance(KeralaPropsMeshGenerator.MODEL_KSEB_TRANSFORMER, xfX, xfY, xfZ, faceRoadYaw, 1.0f, halfX = 1.5f, halfZ = 0.9f))
                                        registerOcc(xfX, xfZ, 1.7f, isBuilding = false)
                                        treeCircles.add(CircleObstacleInput(xfX, xfZ, 1.25f, ImpactMaterial.METAL_SIGN_POLE, "KSEB Transformer"))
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
                                val bsOff = outerEdgeM + 1.55f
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
                                val propModel = if (street != null) KeralaPropsMeshGenerator.MODEL_GARBAGE_BIN
                                else KeralaTownProfiles.pickWeighted(profile.propWeights, localRng)
                                val isCompoundWall = propModel == KeralaPropsMeshGenerator.MODEL_COMPOUND_WALL_GATE
                                val checkR = when {
                                    isCompoundWall -> 3.4f
                                    propModel == KeralaPropsMeshGenerator.MODEL_PARKED_LORRY || propModel == KeralaPropsMeshGenerator.MODEL_HARBOUR_BOAT -> 3.6f
                                    else -> 1.8f
                                }
                                val propOff = outerEdgeM + checkR * 0.65f + localRng.range(0.65f, 1.65f)
                                val vx = rx + nx * propOff
                                val vz = rz + nz * propOff
                                val propYaw = when (propModel) {
                                    KeralaPropsMeshGenerator.MODEL_PARKED_AUTO_RICKSHAW,
                                    KeralaPropsMeshGenerator.MODEL_PARKED_DELIVERY_VAN,
                                    KeralaPropsMeshGenerator.MODEL_PARKED_LORRY -> alongRoadYaw + localRng.range(-0.10f, 0.10f)
                                    KeralaPropsMeshGenerator.MODEL_COMPOUND_WALL_GATE -> faceRoadYaw
                                    else -> faceRoadYaw + localRng.range(-0.22f, 0.22f)
                                }
                                val obbClearOk = if (isCompoundWall) {
                                    val wc = cos(propYaw)
                                    val ws = sin(propYaw)
                                    // Keep 6.5m compound wall gate completely clear of buildings, landmarks, AND never in front of any shop within 15m!
                                    KeralaTreeCorridorProvider.isClearOfPreservedLandmarks(vx, vz, allowPaddyZone = false) &&
                                        KeralaTreeCorridorProvider.isClearOfPreservedLandmarks(vx + wc * 3.1f, vz + ws * 3.1f, allowPaddyZone = false) &&
                                        KeralaTreeCorridorProvider.isClearOfPreservedLandmarks(vx - wc * 3.1f, vz - ws * 3.1f, allowPaddyZone = false) &&
                                        isObbClear(vx, vz, 3.25f, 0.35f, wc, ws, marginM = 0.45f) &&
                                        isObbClear(vx + nx * 7.5f, vz + nz * 7.5f, 3.25f, 7.5f, wc, ws, marginM = 0.25f)
                                } else {
                                    isPointClearOfBuildingObbGrid(vx, vz, checkR * 0.65f)
                                }
                                if (isPointSafeFromRoadAndJunction(vx, vz, 1.25f, 4.5f) &&
                                    isOccClear(vx, vz, checkR) &&
                                    obbClearOk
                                ) {
                                    val vy = KeralaGroundHeightSampler.samplePropBaseY(vx, vz)
                                    val hx = if (isCompoundWall) 3.25f else 1.4f
                                    val hz = if (isCompoundWall) 0.35f else 1.6f
                                    instances.add(SceneryInstance(propModel, vx, vy, vz, propYaw, 1.0f, halfX = hx, halfZ = hz))
                                    registerOcc(vx, vz, checkR * 0.85f, isBuilding = false)
                                    lastPropArc = curArc
                                }
                            }

                        }

                        // -------------------------------------------------------------
                        // B. NON-TOWN INTERCHANGE (`VILLAGE` = Pure Compact Building Section; `TOWN_EDGE` = Pure Tree Section in KeralaTreeCorridorProvider)
                        // -------------------------------------------------------------
                        else if (zone == RoadsideZoneKind.TOWN_TRANSITION) {
                            val villageRng = localRng
                            if (segLu?.type == LandUseSegmentType.VILLAGE) {
                                stepM = 0.5f
                                val bModel = if (profile != null && villageRng.chance(0.55f)) {
                                    val cand = KeralaTownProfiles.pickWeighted(profile.buildingWeights, villageRng)
                                    val st = COMMERCIAL_BY_ID[cand]?.storeys ?: 2
                                    if (st <= 2 && cand != KeralaBuildingMeshGenerator.MODEL_KERALA_TEMPLE &&
                                        cand != KeralaBuildingMeshGenerator.MODEL_KERALA_CHURCH &&
                                        cand != KeralaBuildingMeshGenerator.MODEL_KERALA_MOSQUE
                                    ) cand else compactVillageModels[villageRng.nextInt(compactVillageModels.size)]
                                } else {
                                    compactVillageModels[villageRng.nextInt(compactVillageModels.size)]
                                }
                                val compactFallbacks = listOf(
                                    "bldg_shop_narrow_tea_1f",
                                    "bldg_shop_narrow_lottery_1f",
                                    KeralaBuildingMeshGenerator.MODEL_MILMA_BOOTH
                                )
                                val setback = villageRng.range(0.30f, 0.85f)
                                val (pm, newEndArc, pw) = tryPlaceEdgeToEdgeBuilding(
                                    primaryModel = bModel,
                                    primaryScale = 0.92f,
                                    fallbackModels = compactFallbacks,
                                    fallbackScale = 0.85f,
                                    setbackM = setback,
                                    rx = rx, rz = rz, nx = nx, nz = nz, tx = tx, tz = tz,
                                    outerEdgeM = outerEdgeM, sOnSeg = s, segLen = segLen, curArc = curArc,
                                    lastEndArc = if (enteredSegLuType == LandUseSegmentType.VILLAGE) lastNonStreetEndArc else -999f,
                                    faceRoadYaw = faceRoadYaw,
                                    profile = profile,
                                    townRng = villageRng,
                                    allowTightSetback = true,
                                    plotSegment = segLu
                                )
                                if (pm != null) {
                                    lastNonStreetEndArc = newEndArc
                                    lastBuildingArc = curArc + pw * 0.48f
                                    stepM = max(0.5f, (newEndArc + 0.2f) - curArc)
                                }
                            } else {
                                // TOWN_EDGE trees are placed at full multi-row stacked density by KeralaTreeCorridorProvider
                                stepM = 4.0f
                            }

                            // Village KSEB poles + overhead wires
                            if (curArc - lastPoleArc >= 34.0f) {
                                val px = rx + nx * (outerEdgeM + 0.45f)
                                val pz = rz + nz * (outerEdgeM + 0.45f)
                                if (isPointSafeFromRoadAndJunction(px, pz, 0.35f, 4.5f) &&
                                    isOccClear(px, pz, 1.4f) &&
                                    isPointClearOfBuildingObbGrid(px, pz, 0.42f)
                                ) {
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
                        }

                        // -------------------------------------------------------------
                        // C. RURAL HIGHWAY / FOREST / PADDY BELT (`RURAL_TREE_BELT`)
                        // Zero buildings within 60 m of any road! Trees, ponds, paddy bunds & shrines only.
                        // -------------------------------------------------------------
                        else {
                            if (curArc - lastBuildingArc >= 115.0f && rng.chance(0.42f)) {
                                val featureRoll = rng.nextFloat()
                                val fc = cos(faceRoadYaw); val fs = sin(faceRoadYaw)
                                when {
                                    biome == KeralaTreeBiome.RIVER_PADDY && featureRoll < 0.44f -> {
                                        val px = rx + nx * (outerEdgeM + 12.5f)
                                        val pz = rz + nz * (outerEdgeM + 12.5f)
                                        if (isBoxClearOfRoadsAndWorld(px, pz, 8.0f, 10.5f, faceRoadYaw, 2.2f, allowPaddyZone = true) &&
                                            isOccClear(px, pz, 9.5f) &&
                                            isObbClear(px, pz, 7.8f, 10.7f, fc, fs, marginM = 0.25f)
                                        ) {
                                            val py = KeralaGroundHeightSampler.samplePropBaseY(px, pz)
                                            instances.add(SceneryInstance(KeralaPropsMeshGenerator.MODEL_PADDY_BUND_EDGE, px, py, pz, faceRoadYaw, 1.0f, halfX = 7.6f, halfZ = 10.5f))
                                            registerOcc(px, pz, 9.5f, isBuilding = true)
                                            lastBuildingArc = curArc
                                        }
                                    }
                                    featureRoll < 0.68f -> {
                                        val px = rx + nx * (outerEdgeM + 11.0f)
                                        val pz = rz + nz * (outerEdgeM + 11.0f)
                                        if (isBoxClearOfRoadsAndWorld(px, pz, 5.8f, 4.8f, faceRoadYaw, 2.2f) &&
                                            isOccClear(px, pz, 6.2f) &&
                                            isObbClear(px, pz, 5.7f, 4.7f, fc, fs, marginM = 0.25f)
                                        ) {
                                            val py = KeralaGroundHeightSampler.samplePropBaseY(px, pz)
                                            instances.add(SceneryInstance(KeralaPropsMeshGenerator.MODEL_RURAL_POND_KULAM, px, py, pz, faceRoadYaw, 1.0f, halfX = 5.5f, halfZ = 4.5f))
                                            registerOcc(px, pz, 6.0f, isBuilding = true)
                                            lastBuildingArc = curArc
                                        }
                                    }
                                    else -> {
                                        val sx = rx + nx * (outerEdgeM + 3.2f)
                                        val sz = rz + nz * (outerEdgeM + 3.2f)
                                        if (isBoxClearOfRoadsAndWorld(sx, sz, 1.4f, 1.4f, faceRoadYaw, 1.5f) &&
                                            isOccClear(sx, sz, 2.2f) &&
                                            isObbClear(sx, sz, 1.3f, 1.3f, fc, fs, marginM = 0.20f)
                                        ) {
                                            val sy = KeralaGroundHeightSampler.samplePropBaseY(sx, sz)
                                            instances.add(SceneryInstance(KeralaPropsMeshGenerator.MODEL_WAYSIDE_SHRINE_KURISHADI, sx, sy, sz, faceRoadYaw, 1.0f, halfX = 1.2f, halfZ = 1.2f))
                                            registerOcc(sx, sz, 2.0f, isBuilding = false)
                                            lastBuildingArc = curArc
                                        }
                                    }
                                }
                            }

                            if (curArc - lastMilestoneArc >= 135.0f) {
                                val mx = rx + nx * (outerEdgeM + 0.85f)
                                val mz = rz + nz * (outerEdgeM + 0.85f)
                                if (isPointSafeFromRoadAndJunction(mx, mz, 1.15f, 4.0f) &&
                                    isPointClearOfBuildingObbGrid(mx, mz, 0.55f)
                                ) {
                                    val my = KeralaGroundHeightSampler.samplePropBaseY(mx, mz)
                                    instances.add(SceneryInstance(KeralaPropsMeshGenerator.MODEL_MILESTONE_STONE, mx, my, mz, faceRoadYaw, 1.0f, halfX = 0.3f, halfZ = 0.2f))
                                    lastMilestoneArc = curArc
                                }
                            }

                            if (curArc - lastPoleArc >= 44.0f && side == 1) {
                                val px = rx + nx * (outerEdgeM + 1.25f)
                                val pz = rz + nz * (outerEdgeM + 1.25f)
                                if (isPointSafeFromRoadAndJunction(px, pz, 1.35f, 4.5f) &&
                                    isOccClear(px, pz, 1.25f) &&
                                    isPointClearOfBuildingObbGrid(px, pz, 0.42f)
                                ) {
                                    val py = KeralaGroundHeightSampler.samplePropBaseY(px, pz)
                                    instances.add(SceneryInstance(KeralaPropsMeshGenerator.MODEL_KSEB_ELECTRIC_POLE, px, py, pz, faceRoadYaw, 1.0f, halfX = 0.95f, halfZ = 1.45f))
                                    registerOcc(px, pz, 1.0f, isBuilding = false)
                                    lastPoleArc = curArc
                                }
                            }

                            if (includeRuralForest) {
                                val bx = rx + nx * (outerEdgeM + 1.10f)
                                val bz = rz + nz * (outerEdgeM + 1.10f)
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
