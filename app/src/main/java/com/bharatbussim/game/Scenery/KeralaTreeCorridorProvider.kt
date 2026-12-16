package com.bharatbussim.game.scenery

import com.bharatbussim.game.model.BusTerminalRegistry
import com.bharatbussim.game.model.CircleObstacleInput
import com.bharatbussim.game.model.ImpactMaterial
import com.bharatbussim.game.model.RoadFrame
import com.bharatbussim.game.model.ThrissurOsmRoad
import com.bharatbussim.game.model.ThrissurRoadRepository
import com.bharatbussim.game.model.Vec3
import com.bharatbussim.game.scenery.trees.KeralaTreeBiome
import com.bharatbussim.game.scenery.trees.KeralaTreeMeshGenerator
import com.bharatbussim.game.scenery.trees.KeralaTreeSpeciesCatalog
import com.bharatbussim.game.ui.PuthanpallyBasilicaRenderer
import com.bharatbussim.game.ui.ShoranurRailwaySystem
import com.bharatbussim.game.ui.ThrissurFuelStationSystem
import com.bharatbussim.game.ui.Zone2Nh544KuthiranRenderer
import com.bharatbussim.game.ui.Zone3Nh544SouthRenderer
import com.bharatbussim.game.ui.Zone4KoleRailHeritageRenderer
import com.bharatbussim.game.ui.Zone5Nh66CoastalRenderer
import com.bharatbussim.game.ui.getRoadSignPostColliders
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.floor
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * Clean-Slate Kerala Roadside Tree Corridor, Deep Grove & Ground Cover Content Provider.
 *
 * Uses exact road edge polylines (`road.frames`) to generate:
 *  1. Continuous double and triple roadside tree rows (Row 0: 0.55–2.0 m from outer shoulder,
 *     trunk spacing 2.4–3.8 m; Row 1: 4.2–7.8 m; Row 2: 9.5–16.0 m) with overlapping canopies
 *     and zero gaps on every non-town road.
 *  2. Dense understory ground cover along every tree base (ferns, shrubs, tall grass, banana
 *     plants, climbing/draping creepers, mossy fallen logs, Kerala red laterite rocks, fallen leaves).
 *  3. Deep forest & homestead grove fill to >= 80 m minimum depth (rows at 20–88 m), Kole/river
 *     paddy fields with earthen tree bunds, and overlapping far-tree horizon cards (92–135 m) so
 *     no open bare land is ever visible.
 *  4. Authentic Thrissur District regional species mix across all 27 species (25 PDF species +
 *     Rain Tree + Banana):
 *       - Coast / Chettuva / Chavakkad / Guruvayur / Triprayar -> Coconut dominant
 *       - Kuthiran & Vadakkanchery / Peechi hills -> Rubber & Teak dominant
 *       - Midland homesteads -> Mango, Jackfruit, Tamarind dominant
 *       - Near towns (avenues) -> Gulmohar & Golden Shower (Kanikkonna) dominant
 *       - Temples & key junctions -> Banyan & Peepal dominant
 *       - Open highways (NH 544 / NH 66 / SH 22) -> Mahogany & Rain Tree dominant
 *       - Rivers & paddy edges -> Bamboo dominant + paddy tree bunds
 *  5. Zero road/landmark intrusion guarantee: strictly clears all carriageways, kerbs, drains,
 *     laterite shoulders, NH 544/NH 66 service roads, W-beam guardrails, junction bellmouths,
 *     merge gores, PWD signposts, traffic signals, Paliyekkara & Nattika toll plazas, Kuthiran
 *     twin tunnels, Ollur/Wadakkanchery ROBs, river & coastal bridges, fuel stations, and
 *     Shoranur railway corridor.
 */
internal object KeralaTreeCorridorProvider : SceneryContentProvider {

    override val providerName: String = "KeralaTreeCorridor"

    private const val SEG_CELL_SIZE = 26.0f
    private const val INV_SEG_CELL = 1.0f / SEG_CELL_SIZE
    private const val TREE_CELL_SIZE = 10.0f
    private const val INV_TREE_CELL = 1.0f / TREE_CELL_SIZE

    // Key temple & major highway junction coordinates for Banyan & Peepal placement
    private val TEMPLE_AND_JUNCTION_ANCHORS = arrayOf(
        floatArrayOf(3.1f, 18.0f, 155f),       // Vadakkunnathan Temple / Swaraj Round perimeter
        floatArrayOf(-2665f, 1280f, 175f),     // Guruvayur Sree Krishna Temple East Nada
        floatArrayOf(-2355f, -2420f, 150f),    // Triprayar Sree Rama Temple
        floatArrayOf(1055f, 205f, 165f),       // Mannuthy 4-way Junction
        floatArrayOf(-1965f, -155f, 130f),     // Kanjani Junction
        floatArrayOf(1585f, -3520f, 145f),     // Kodakara Junction
        floatArrayOf(960f, -927f, 130f),       // Ollur NH 544 Junction
        floatArrayOf(115f, 1750f, 145f),       // Wadakkanchery Junction
        floatArrayOf(2605f, -5365f, 145f)      // Chalakudy Junction
    )

    // Urban / town core centers (avenue Gulmohar & Golden Shower along roads; no dense jungle inside tight downtown blocks)
    private val TOWN_CORE_CENTERS = arrayOf(
        floatArrayOf(3.1f, 18.0f, 290f),       // Thrissur Swaraj Round / Sakthan / Vadakke / West Fort
        floatArrayOf(1055f, 205f, 190f),       // Mannuthy town center
        floatArrayOf(105f, 1730f, 210f),       // Wadakkanchery town
        floatArrayOf(140f, 3140f, 185f),       // Shoranur town
        floatArrayOf(-2665f, 1280f, 215f),     // Guruvayur town
        floatArrayOf(-2355f, -2420f, 165f),    // Triprayar town
        floatArrayOf(2605f, -5365f, 195f)      // Chalakudy town
    )

    private val TOWN_ONLY_ROAD_IDS = setOf(
        "ROAD_SWARAJ_ROUND",
        "ROAD_SAKTHAN_TO_SWARAJ",
        "ROAD_SAKTHAN_STAND_ENTRY",
        "ROAD_SWARAJ_TO_VADAKKE",
        "ROAD_VADAKKE_STAND_EXIT",
        "ROAD_RAILWAY_STATION_ACCESS",
        "ROAD_RAILWAY_STATION_EXIT",
        "ROAD_PUTHANPALLI_LINK",
        "ROAD_SWARAJ_TO_WEST_FORT",
        "ROAD_STATION_ROAD",
        "ROAD_SHORANUR_TERMINAL_ENTRY",
        "ROAD_SHORANUR_TERMINAL_EXIT",
        "ROAD_SHORANUR_STATION_ENTRY",
        "ROAD_SHORANUR_STATION_EXIT",
        "ROAD_TRIPRAYAR_TERMINAL_ENTRY",
        "ROAD_TRIPRAYAR_TERMINAL_EXIT",
        "ROAD_CHAVAKKAD_TERMINAL_ENTRY",
        "ROAD_CHAVAKKAD_TERMINAL_EXIT",
        "ROAD_CHALAKUDY_TERMINAL_ENTRY",
        "ROAD_CHALAKUDY_TERMINAL_EXIT",
        "ROAD_GURUVAYUR_TERMINAL_ENTRY",
        "ROAD_GURUVAYUR_TERMINAL_EXIT"
    )

    // Weighted regional species palettes (speciesId, weight)
    private val PALETTE_COASTAL = arrayOf(
        "coconut_palm" to 52, "cashew" to 9, "breadfruit" to 8, "mango" to 8,
        "rain_tree" to 7, "jackfruit" to 6, "banana_tree" to 6, "tamarind" to 4
    )
    private val PALETTE_GHATS_KUTHIRAN = arrayOf(
        "rubber" to 26, "teak" to 23, "bamboo" to 14, "mahogany" to 9, "indian_rosewood" to 7,
        "mesua" to 6, "alstonia" to 5, "jackfruit" to 4, "sandalwood" to 3, "rain_tree" to 3
    )
    private val PALETTE_HOMESTEAD = arrayOf(
        "mango" to 22, "jackfruit" to 18, "tamarind" to 14, "coconut_palm" to 14,
        "banana_tree" to 8, "breadfruit" to 6, "neem" to 5, "amla" to 5,
        "cashew" to 4, "jamun" to 2, "flame_of_forest" to 2
    )
    private val PALETTE_TOWN_AVENUE = arrayOf(
        "gulmohar" to 30, "golden_shower" to 28, "rain_tree" to 14, "champak" to 9,
        "mahogany" to 7, "ashoka" to 6, "neem" to 6
    )
    private val PALETTE_TEMPLE_JUNCTION = arrayOf(
        "rain_tree" to 26, "peepal" to 24, "ashoka" to 14, "red_sandalwood" to 12,
        "champak" to 10, "alstonia" to 7, "golden_shower" to 7
    )
    private val PALETTE_HIGHWAY = arrayOf(
        "mahogany" to 32, "rain_tree" to 26, "teak" to 11, "tamarind" to 9,
        "gulmohar" to 8, "golden_shower" to 6, "mango" to 4, "indian_rosewood" to 4
    )
    private val PALETTE_RIVER_PADDY = arrayOf(
        "bamboo" to 42, "coconut_palm" to 22, "jamun" to 12, "banana_tree" to 10,
        "rain_tree" to 7, "peepal" to 7
    )

    internal class RoadClearSeg(
        val x0: Float, val z0: Float,
        val dx: Float, val dz: Float,
        val lenSq: Float,
        val outerShoulderR: Float
    )

    internal class SignClearCircle(val x: Float, val z: Float, val rSq: Float)

    private class TreePoint(val x: Float, val z: Float, val r: Float)

    data class CorridorBuildSummary(
        val totalInstances: Int,
        val treeInstances: Int,
        val understoryInstances: Int,
        val paddyBundInstances: Int,
        val farWallInstances: Int,
        val row0FrontTrees: Int,
        val deepFillTreesBeyond60m: Int,
        val uniqueSpeciesPlaced: Set<String>,
        val zoneCounts: Map<KeralaTreeBiome, Int>,
        val trunkColliders: List<CircleObstacleInput>
    )

    @Volatile
    private var cachedRoadsIdentity: Int = -1

    @Volatile
    private var cachedBundle: SceneryContentBundle? = null

    @Volatile
    private var cachedSummary: CorridorBuildSummary? = null

    fun getLastSummary(): CorridorBuildSummary? = cachedSummary

    fun getTreeTrunkColliders(roads: List<ThrissurOsmRoad>): List<CircleObstacleInput> {
        if (roads.isEmpty()) return emptyList()
        if (cachedBundle == null || cachedRoadsIdentity != System.identityHashCode(roads)) {
            buildContent(roads)
        }
        return cachedSummary?.trunkColliders ?: emptyList()
    }

    /**
     * Computes exact outer shoulder distance from road centerline for a frame on `road`,
     * accounting for rural laterite shoulders (`+3.44m`), town footpaths (`+2.91m`),
     * NH 66 service roads (`+7.25m`), and NH 544 South service roads (`+9.50m`).
     */
    internal fun computeOuterShoulderOffsetM(
        road: ThrissurOsmRoad,
        f: RoadFrame,
        sideSign: Float = 0f
    ): Float {
        val stripExtra = when {
            sideSign > 0f -> com.bharatbussim.game.model.RoadBoardStripConfig.extraStripBeyondHalfWidth(road, f, 1f, ignoreEdgeCover = true)
            sideSign < 0f -> com.bharatbussim.game.model.RoadBoardStripConfig.extraStripBeyondHalfWidth(road, f, -1f, ignoreEdgeCover = true)
            else -> com.bharatbussim.game.model.RoadBoardStripConfig.maxExtraStripM(road, f)
        }
        val hw = f.halfWidthM + stripExtra
        val svc = when {
            sideSign > 0f -> com.bharatbussim.game.ui.KeralaMedianAndServiceBuilder.serviceRoadSideExtentM(road, f, 1f)
            sideSign < 0f -> com.bharatbussim.game.ui.KeralaMedianAndServiceBuilder.serviceRoadSideExtentM(road, f, -1f)
            else -> max(
                com.bharatbussim.game.ui.KeralaMedianAndServiceBuilder.serviceRoadSideExtentM(road, f, -1f),
                com.bharatbussim.game.ui.KeralaMedianAndServiceBuilder.serviceRoadSideExtentM(road, f, 1f)
            )
        }
        if (svc > 0.25f) return hw + svc + 0.34f
        return hw + com.bharatbussim.game.ui.RoadPlatformConfig.TOTAL_WIDTH_M + 0.34f
    }

    override fun buildContent(roads: List<ThrissurOsmRoad>): SceneryContentBundle {
        val identity = System.identityHashCode(roads)
        val existing = cachedBundle
        if (existing != null && cachedRoadsIdentity == identity) return existing

        val assets = KeralaTreeMeshGenerator.buildAllFloraModels()
        if (roads.isEmpty()) {
            return SceneryContentBundle(assets, emptyList())
        }

        // Ensure fuel station placements are computed before checking fuel clearances
        ThrissurFuelStationSystem.ensurePlacements(roads)
        val landUseMap = KeralaRoadLandUseMap.buildOrGet(roads)

        // 1. Build fast spatial index of ALL road segments with exact outer shoulder clearances
        val segGrid = buildRoadSegmentGrid(roads)

        // 2. Build fast spatial list of all PWD/NHAI sign posts + Manikandanal signal clearance
        val signCircles = buildSignClearanceCircles(roads)
        val bellmouths = ThrissurRoadRepository.getJunctionBellmouths()
        val mergeGores = ThrissurRoadRepository.getMergeGores()
        val endCaps = ThrissurRoadRepository.getRoadEndCaps()

        // 3. Spatial occupancy hash for placed trees so trunks never intersect each other
        val treeGrid = HashMap<Long, ArrayList<TreePoint>>(4096)
        val instances = ArrayList<SceneryInstance>(24_000)
        val trunkColliders = ArrayList<CircleObstacleInput>(4096)
        val uniqueSpecies = HashSet<String>(32)
        val zoneCounts = HashMap<KeralaTreeBiome, Int>(8)

        var treeCount = 0
        var understoryCount = 0
        var paddyCount = 0
        var farWallCount = 0
        var row0Count = 0
        var deepFillCount = 0

        fun isClearOfRoadsAndStructures(x: Float, z: Float, extraMarginM: Float, allowPaddyZone: Boolean = false): Boolean {
            if (KeralaGroundHeightSampler.isOverBridgeEmbankmentOrWater(x, z, 2.5f)) return false
            if (!isClearOfRoadGrid(x, z, extraMarginM, segGrid)) return false
            if (!isClearOfJunctions(x, z, extraMarginM, bellmouths, mergeGores, endCaps)) return false
            if (!isClearOfSigns(x, z, signCircles)) return false
            if (!isClearOfPreservedLandmarks(x, z, allowPaddyZone)) return false
            return true
        }

        fun tryAddTree(
            x: Float,
            z: Float,
            speciesId: String,
            biome: KeralaTreeBiome,
            rowIdx: Int,
            outX: Float,
            outZ: Float,
            rng: DeterministicRng,
            scaleOverride: Float = -1f,
            allowInTownFeatureAnchor: Boolean = false
        ): Boolean {
            val lu = landUseMap.queryWorldPoint(x, z)
            if (lu.type == LandUseSegmentType.SPECIAL || lu.type == LandUseSegmentType.SPECIAL_TERMINAL) return false
            if (!allowInTownFeatureAnchor && lu.type == LandUseSegmentType.TOWN_CORE) return false
            if (lu.type == LandUseSegmentType.VILLAGE && lu.distToRoadM < 22f) return false

            val spec = KeralaTreeSpeciesCatalog.byId[speciesId] ?: return false
            // Row 0 strictly 0.5–2.0 m outside shoulder; enforce trunk radius + 0.25 m buffer from shoulder
            val roadExtraMargin = (spec.trunkRadiusM + 0.22f).coerceAtLeast(0.45f)
            if (!isClearOfRoadsAndStructures(x, z, roadExtraMargin)) return false

            // Dense continuous roadside corridor: never leave gaps wider than one crown diameter
            val minTrunkSep = when (rowIdx) {
                0 -> max(1.44f, spec.trunkRadiusM * 1.80f)
                1 -> max(3.60f, spec.trunkRadiusM * 3.4f)
                2 -> max(4.80f, spec.trunkRadiusM * 4.0f)
                else -> max(6.60f, spec.trunkRadiusM * 4.6f)
            }
            if (!isClearOfExistingTrees(x, z, minTrunkSep, treeGrid)) return false

            // Macro-sector (500 m) variant selection keeps 2 variants on Row 0 and 1 on deeper rows per sector,
            // preventing 4-variant draw-call multiplication across frustum chunks while using all 4 variants across Thrissur.
            val sectorHash = (floor(x * 0.002f).toInt() * 73856093) xor (floor(z * 0.002f).toInt() * 19349663)
            val baseVar = abs(sectorHash + speciesId.hashCode()) % KeralaTreeSpeciesCatalog.VARIANTS_PER_SPECIES
            val variant = if (rowIdx == 0 && rng.nextFloat() < 0.5f) {
                (baseVar + 1) % KeralaTreeSpeciesCatalog.VARIANTS_PER_SPECIES
            } else {
                baseVar
            }
            val modelId = KeralaTreeSpeciesCatalog.modelId(speciesId, variant)

            // Natural mature height/size diversity + muted non-neon Kerala botanical tones
            val scale = if (scaleOverride > 0f) {
                scaleOverride
            } else {
                when (rowIdx) {
                    0 -> rng.range(0.76f, 1.24f)
                    1 -> rng.range(0.84f, 1.34f)
                    2 -> rng.range(0.92f, 1.40f)
                    else -> rng.range(1.00f, 1.44f)
                }
            }
            val yaw = rng.range(0f, (PI * 2.0).toFloat())
            // Natural mature height/size diversity + deep species-distinct Kerala botanical tones
            val tintJitter = rng.range(0.88f, 1.06f)
            val warmShift = rng.range(-0.04f, 0.04f)
            val tr = (spec.leafTintR * tintJitter + warmShift).coerceIn(0.46f, 1.08f)
            val tg = (spec.leafTintG * tintJitter).coerceIn(0.56f, 1.08f)
            val tb = (spec.leafTintB * tintJitter - warmShift * 0.45f).coerceIn(0.42f, 1.04f)

            // Natural per-instance trunk lean (biased subtly outward on Row 0 so trunks never tilt toward driving lanes!)
            val leanMag = if (speciesId == "coconut_palm") rng.range(0.03f, 0.09f) else rng.range(0.01f, 0.055f)
            val leanX: Float
            val leanZ: Float
            if (rowIdx == 0) {
                val sideAng = atan2(outZ, outX) + rng.range(-0.75f, 0.75f)
                leanX = cos(sideAng) * leanMag
                leanZ = sin(sideAng) * leanMag
            } else {
                val randAng = rng.range(0f, (PI * 2.0).toFloat())
                leanX = cos(randAng) * leanMag
                leanZ = sin(randAng) * leanMag
            }
            val baseY = KeralaGroundHeightSampler.sampleTreeBaseY(x, z)

            instances.add(
                SceneryInstance(
                    modelId = modelId,
                    cx = x,
                    baseY = baseY,
                    cz = z,
                    yawRad = yaw,
                    scale = scale,
                    tintR = tr,
                    tintG = tg,
                    tintB = tb,
                    halfX = spec.crownRadiusM * scale,
                    halfZ = spec.crownRadiusM * scale,
                    leanX = leanX,
                    leanZ = leanZ
                )
            )
            registerTreePoint(x, z, minTrunkSep, treeGrid)
            uniqueSpecies.add(speciesId)
            zoneCounts[biome] = (zoneCounts[biome] ?: 0) + 1
            treeCount++
            if (rowIdx == 0) row0Count++
            if (rowIdx >= 5) deepFillCount++

            // Register solid tree trunk colliders for front two roadside rows (non-banana)
            if (rowIdx <= 1 && speciesId != "banana_tree") {
                trunkColliders.add(
                    CircleObstacleInput(
                        cx = x,
                        cz = z,
                        radius = (spec.trunkRadiusM * scale * 0.92f).coerceIn(0.24f, 1.15f),
                        material = ImpactMaterial.TREE_WOOD,
                        label = spec.commonName
                    )
                )
            }
            return true
        }

        // 4. Sweep EVERY road polyline to populate continuous roadside rows, understory, deep groves (>=80m), paddy bunds, and far walls
        for (rIdx in 0 until roads.size) {
            val road = roads[rIdx]
            val frames = road.frames
            if (frames.size < 4) continue
            // Skip enclosed tunnel tubes (Kuthiran left/right tubes are underground)
            if (road.id == "ROAD_NH544_KUTHIRAN_LEFT_TUBE" || road.id == "ROAD_NH544_KUTHIRAN_RIGHT_TUBE") continue

            val isTownRoad = road.id in TOWN_ONLY_ROAD_IDS
            val rng = DeterministicRng(road.id.hashCode().toLong() * 1315423911L + 97L)
            val totalLen = frames.last().cumulativeDist

            for (side in floatArrayOf(-1f, 1f)) {
                val sideInt = if (side < 0f) -1 else 1
                // ---- ROW 0: Dense organic Kerala woodland clumps with brief sunlit understory glades ----
                // Strictly SKIPPED in TOWN_CORE, TOWN_EDGE (reserved for spaced buildings & SeededPlacer trees), and SPECIAL.
                var sDist = rng.range(1.2f, 2.8f)
                var prevRow0Species = ""
                val wavePhase = rng.range(0f, 6.28f)
                var clumpRemaining = 3 + rng.nextInt(4)
                val isKuthiranGhatRoad = road.id == "ROAD_NH544_MANNUTHY_TO_KUTHIRAN" ||
                    road.id == "ROAD_NH544_KUTHIRAN_EAST_PALAKKAD"
                val isZone2DenseFrustumRoad = isKuthiranGhatRoad ||
                    road.id == "ROAD_MANNUTHY_TO_PEECHI_DAM" ||
                    road.id == "ROAD_NH544_MANNUTHY_TO_PALIYEKKARA" ||
                    road.id == "ROAD_SWARAJ_TO_MANNUTHY"
                while (sDist < totalLen - 2.0f) {
                    val f = sampleFrameAtDist(frames, sDist)
                    val isElevated = f.pos.y > 0.25f
                    val segLu = landUseMap.queryRoadEdge(road.id, sDist, sideInt)?.type ?: LandUseSegmentType.RURAL_TREE_BELT
                    val skipFrontCorridor = isTownRoad ||
                        segLu == LandUseSegmentType.TOWN_CORE ||
                        segLu == LandUseSegmentType.VILLAGE ||
                        segLu == LandUseSegmentType.SPECIAL
                    val step = when {
                        skipFrontCorridor -> rng.range(10.0f, 14.0f)
                        isKuthiranGhatRoad -> rng.range(2.2f, 3.2f)
                        isZone2DenseFrustumRoad -> rng.range(1.75f, 2.55f)
                        else -> rng.range(1.40f, 1.85f)
                    }
                    if (!isElevated && !skipFrontCorridor) {
                        val outX = f.right.x * side
                        val outZ = f.right.z * side
                        val shoulderOuter = computeOuterShoulderOffsetM(road, f)
                        val organicWave = (sin(sDist * 0.048f + wavePhase) * 0.5f + 0.5f) * 1.45f
                        val offFromShoulder = (0.60f + organicWave + rng.range(0.0f, 1.35f)).coerceIn(0.60f, 3.35f)
                        val distFromCenter = shoulderOuter + offFromShoulder
                        val tx = f.pos.x + outX * distFromCenter
                        val tz = f.pos.z + outZ * distFromCenter
                        val biome = classifyBiome(road, tx, tz, inTownCore = false)
                        var species = pickSpeciesForBiome(biome, rowIdx = 0, rng = rng)
                        if (species == prevRow0Species) {
                            species = pickSpeciesForBiome(biome, rowIdx = 0, rng = rng)
                        }
                        if (tryAddTree(tx, tz, species, biome, rowIdx = 0, outX = outX, outZ = outZ, rng = rng)) {
                            prevRow0Species = species
                            emitUnderstoryCluster(
                                tx = tx, tz = tz, outX = outX, outZ = outZ,
                                biome = biome, rng = rng,
                                isClear = { ux, uz ->
                                    val uLu = landUseMap.queryWorldPoint(ux, uz).type
                                    uLu != LandUseSegmentType.TOWN_CORE && uLu != LandUseSegmentType.SPECIAL &&
                                        isClearOfRoadsAndStructures(ux, uz, 0.28f)
                                },
                                out = instances
                            ).also { understoryCount += it }
                        }
                    }
                    clumpRemaining--
                    if (!skipFrontCorridor && clumpRemaining <= 0) {
                        // Brief sunlit clearing understory (banana, fern, shrub, tall grass, laterite boulder/log)
                        val clearDist = sDist + rng.range(1.6f, 2.8f)
                        if (clearDist < totalLen - 2.0f) {
                            val cf = sampleFrameAtDist(frames, clearDist)
                            val cLu = landUseMap.queryRoadEdge(road.id, clearDist, sideInt)?.type
                            if (cf.pos.y <= 0.25f &&
                                cLu != LandUseSegmentType.TOWN_CORE && cLu != LandUseSegmentType.VILLAGE && cLu != LandUseSegmentType.SPECIAL &&
                                !(cLu == null && isInsideTownCore(cf.pos.x, cf.pos.z))
                            ) {
                                val outX = cf.right.x * side
                                val outZ = cf.right.z * side
                                val shoulderOuter = computeOuterShoulderOffsetM(road, cf)
                                val cx = cf.pos.x + outX * (shoulderOuter + rng.range(1.05f, 2.95f))
                                val cz = cf.pos.z + outZ * (shoulderOuter + rng.range(1.05f, 2.95f))
                                val biome = classifyBiome(road, cx, cz, inTownCore = false)
                                emitUnderstoryCluster(
                                    tx = cx, tz = cz, outX = outX, outZ = outZ,
                                    biome = biome, rng = rng,
                                    isClear = { ux, uz ->
                                        val uLu = landUseMap.queryWorldPoint(ux, uz).type
                                        uLu != LandUseSegmentType.TOWN_CORE && uLu != LandUseSegmentType.SPECIAL &&
                                            isClearOfRoadsAndStructures(ux, uz, 0.30f)
                                    },
                                    out = instances
                                ).also { understoryCount += it }
                            }
                        }
                        sDist += if (isKuthiranGhatRoad) rng.range(3.8f, 5.4f) else rng.range(2.8f, 4.2f)
                        clumpRemaining = 3 + rng.nextInt(4)
                    } else {
                        sDist += step
                    }
                }

                // Town roads only get planned avenue/temple trees; skip corridor rows inside downtown
                if (isTownRoad) continue

                // ---- WILD ROADSIDE GRASS TUFTS: natural grassy tufts breaking up the shoulder-to-forest verge ----
                val grassRng = DeterministicRng(road.id.hashCode().toLong() * 2654435761L + (if (side < 0f) 17L else 53L))
                var gDist = grassRng.range(2.0f, 6.5f)
                while (gDist < totalLen - 2.0f) {
                    val gf = sampleFrameAtDist(frames, gDist)
                    val gLu = landUseMap.queryRoadEdge(road.id, gDist, sideInt)?.type
                    if (gf.pos.y <= 0.25f &&
                        gLu != LandUseSegmentType.TOWN_CORE && gLu != LandUseSegmentType.VILLAGE && gLu != LandUseSegmentType.SPECIAL &&
                        !(gLu == null && isInsideTownCore(gf.pos.x, gf.pos.z))
                    ) {
                        val outX = gf.right.x * side
                        val outZ = gf.right.z * side
                        val shoulderOuter = computeOuterShoulderOffsetM(road, gf)
                        val gx = gf.pos.x + outX * (shoulderOuter + grassRng.range(0.70f, 2.75f))
                        val gz = gf.pos.z + outZ * (shoulderOuter + grassRng.range(0.70f, 2.75f))
                        if (isClearOfRoadsAndStructures(gx, gz, 0.35f)) {
                            val dryMix = if (grassRng.chance(0.28f)) grassRng.range(0.06f, 0.14f) else 0f
                            val gy = KeralaGroundHeightSampler.sampleGroundY(gx, gz)
                            instances.add(
                                SceneryInstance(
                                    modelId = KeralaTreeMeshGenerator.MODEL_TALL_GRASS,
                                    cx = gx, baseY = gy, cz = gz,
                                    yawRad = grassRng.range(0f, (PI * 2.0).toFloat()),
                                    scale = grassRng.range(0.72f, 1.18f),
                                    tintR = (grassRng.range(0.68f, 0.96f) + dryMix).coerceIn(0.62f, 1.08f),
                                    tintG = grassRng.range(0.78f, 1.02f),
                                    tintB = (grassRng.range(0.54f, 0.78f) - dryMix * 0.5f).coerceIn(0.46f, 0.85f)
                                )
                            )
                            understoryCount++
                        }
                    }
                    gDist += grassRng.range(7.2f, 11.4f)
                }

                // ---- ROW 1: Second organic staggered canopy row (4.2..8.6 m from shoulder, varied natural spacing) ----
                sDist = rng.range(2.2f, 4.6f)
                var prevRow1Species = ""
                while (sDist < totalLen - 2.0f) {
                    val f = sampleFrameAtDist(frames, sDist)
                    val segLu = landUseMap.queryRoadEdge(road.id, sDist, sideInt)?.type
                    val skipRow1 = segLu == LandUseSegmentType.TOWN_CORE ||
                        segLu == LandUseSegmentType.VILLAGE ||
                        segLu == LandUseSegmentType.SPECIAL ||
                        (segLu == null && isInsideTownCore(f.pos.x, f.pos.z))
                    val step = when {
                        skipRow1 -> rng.range(12.0f, 16.5f)
                        isKuthiranGhatRoad -> rng.range(4.0f, 5.6f)
                        else -> rng.range(3.5f, 5.0f)
                    }
                    if (f.pos.y <= 0.35f && !skipRow1) {
                        val outX = f.right.x * side
                        val outZ = f.right.z * side
                        val shoulderOuter = computeOuterShoulderOffsetM(road, f)
                        val distFromCenter = shoulderOuter + rng.range(4.2f, 8.6f)
                        val tx = f.pos.x + outX * distFromCenter
                        val tz = f.pos.z + outZ * distFromCenter
                        val biome = classifyBiome(road, tx, tz, inTownCore = false)
                        var species = pickSpeciesForBiome(biome, rowIdx = 1, rng = rng)
                        if (species == prevRow1Species) {
                            species = pickSpeciesForBiome(biome, rowIdx = 1, rng = rng)
                        }
                        if (tryAddTree(tx, tz, species, biome, rowIdx = 1, outX = outX, outZ = outZ, rng = rng)) {
                            prevRow1Species = species
                        }
                        // Visible banana / fern / shrub / creeper / fallen log / laterite rock between Row 0 and Row 1
                        if (rng.chance(0.62f)) {
                            val ux = f.pos.x + outX * (shoulderOuter + rng.range(1.6f, 6.8f))
                            val uz = f.pos.z + outZ * (shoulderOuter + rng.range(1.6f, 6.8f))
                            val uLu = landUseMap.queryWorldPoint(ux, uz).type
                            if (uLu != LandUseSegmentType.TOWN_CORE && uLu != LandUseSegmentType.SPECIAL &&
                                isClearOfRoadsAndStructures(ux, uz, 0.30f)
                            ) {
                                val uModel = when (rng.nextInt(6)) {
                                    0 -> KeralaTreeMeshGenerator.MODEL_BANANA_CLUMP
                                    1 -> KeralaTreeMeshGenerator.MODEL_FERN_CLUSTER
                                    2 -> KeralaTreeMeshGenerator.MODEL_ROADSIDE_SHRUB
                                    3 -> KeralaTreeMeshGenerator.MODEL_TALL_GRASS
                                    4 -> KeralaTreeMeshGenerator.MODEL_FALLEN_LOG
                                    else -> KeralaTreeMeshGenerator.MODEL_LATERITE_ROCK
                                }
                                val uy = KeralaGroundHeightSampler.sampleGroundY(ux, uz)
                                instances.add(
                                    SceneryInstance(
                                        modelId = uModel,
                                        cx = ux, baseY = uy, cz = uz,
                                        yawRad = rng.range(0f, (PI * 2.0).toFloat()),
                                        scale = rng.range(0.88f, 1.36f),
                                        tintR = rng.range(0.84f, 1.04f),
                                        tintG = rng.range(0.84f, 1.02f),
                                        tintB = rng.range(0.78f, 0.96f)
                                    )
                                )
                                understoryCount++
                            }
                        }
                    }
                    sDist += step
                }

                // ---- ROW 2: Third continuous forest-wall row (9.2..16.2 m from shoulder, spacing 5.2..7.2 m) ----
                sDist = rng.range(2.6f, 5.8f)
                while (sDist < totalLen - 2.0f) {
                    val f = sampleFrameAtDist(frames, sDist)
                    val segLu = landUseMap.queryRoadEdge(road.id, sDist, sideInt)?.type
                    val skipRow2 = segLu == LandUseSegmentType.TOWN_CORE ||
                        segLu == LandUseSegmentType.VILLAGE ||
                        segLu == LandUseSegmentType.SPECIAL ||
                        (segLu == null && isInsideTownCore(f.pos.x, f.pos.z))
                    val step = if (isKuthiranGhatRoad) rng.range(5.4f, 7.4f) else rng.range(4.3f, 6.0f)
                    if (!skipRow2) {
                        val outX = f.right.x * side
                        val outZ = f.right.z * side
                        val shoulderOuter = computeOuterShoulderOffsetM(road, f)
                        val distFromCenter = shoulderOuter + rng.range(9.2f, 16.2f)
                        val tx = f.pos.x + outX * distFromCenter
                        val tz = f.pos.z + outZ * distFromCenter
                        val biome = classifyBiome(road, tx, tz, inTownCore = false)
                        val species = pickSpeciesForBiome(biome, rowIdx = 2, rng = rng)
                        tryAddTree(tx, tz, species, biome, rowIdx = 2, outX = outX, outZ = outZ, rng = rng)
                    }
                    sDist += step
                }

                // ---- DEEP GROVE FILL ROWS 3..6: 20 m -> 88 m depth (>= 80 m minimum fill depth!) ----
                val deepBands = arrayOf(
                    floatArrayOf(20f, 30f, 9.5f, 13.5f),   // Row 3: Mid grove
                    floatArrayOf(34f, 47f, 13.0f, 18.0f),  // Row 4: Outer grove
                    floatArrayOf(52f, 67f, 16.0f, 22.0f),  // Row 5: Deep grove / paddy bunds
                    floatArrayOf(72f, 88f, 19.0f, 26.0f)   // Row 6: >= 80 m full fill depth
                )
                for (bandIdx in deepBands.indices) {
                    val b = deepBands[bandIdx]
                    val rowIdx = 3 + bandIdx
                    sDist = rng.range(4f, b[3])
                    while (sDist < totalLen - 4f) {
                        val f = sampleFrameAtDist(frames, sDist)
                        val segLu = landUseMap.queryRoadEdge(road.id, sDist, sideInt)?.type
                        val skipDeep = segLu == LandUseSegmentType.TOWN_CORE ||
                            segLu == LandUseSegmentType.SPECIAL ||
                            (segLu == null && isInsideTownCore(f.pos.x, f.pos.z))
                        val step = rng.range(b[2], b[3]) * when {
                            isKuthiranGhatRoad -> 1.12f
                            isZone2DenseFrustumRoad -> 1.0f
                            bandIdx <= 1 -> 0.78f
                            else -> 0.88f
                        }
                        if (!skipDeep) {
                            val outX = f.right.x * side
                            val outZ = f.right.z * side
                            val shoulderOuter = computeOuterShoulderOffsetM(road, f)
                            val distFromCenter = shoulderOuter + rng.range(b[0], b[1])
                            val tx = f.pos.x + outX * distFromCenter
                            val tz = f.pos.z + outZ * distFromCenter
                            val biome = classifyBiome(road, tx, tz, inTownCore = false)

                            // In Kole / river paddy zones (rows 4..6), interleave lush paddy fields with tree bunds!
                            if (biome == KeralaTreeBiome.RIVER_PADDY && rowIdx >= 4 && rng.chance(0.48f)) {
                                if (isClearOfRoadsAndStructures(tx, tz, 14.5f, allowPaddyZone = true)) {
                                    val roadYaw = atan2(f.tangent.x, f.tangent.z)
                                    val py = KeralaGroundHeightSampler.sampleGroundY(tx, tz)
                                    instances.add(
                                        SceneryInstance(
                                            modelId = KeralaTreeMeshGenerator.MODEL_PADDY_BUND,
                                            cx = tx, baseY = py, cz = tz,
                                            yawRad = roadYaw,
                                            scale = rng.range(1.0f, 1.35f),
                                            tintR = rng.range(0.92f, 1.06f),
                                            tintG = rng.range(0.95f, 1.08f),
                                            tintB = rng.range(0.88f, 1.02f),
                                            halfX = 16f, halfZ = 16f
                                        )
                                    )
                                    paddyCount++
                                    // Coconut / bamboo trees planted directly on the paddy bund edge
                                    val bundSpecies = if (rng.chance(0.55f)) "coconut_palm" else "bamboo"
                                    tryAddTree(tx + f.tangent.x * 7.5f, tz + f.tangent.z * 7.5f, bundSpecies, biome, rowIdx, outX, outZ, rng)
                                }
                            } else {
                                val species = if (rowIdx >= 6 && rng.chance(0.08f)) {
                                    "banyan"
                                } else {
                                    pickSpeciesForBiome(biome, rowIdx = rowIdx, rng = rng)
                                }
                                tryAddTree(tx, tz, species, biome, rowIdx = rowIdx, outX = outX, outZ = outZ, rng = rng)
                                if (rowIdx >= 6 && rng.chance(0.04f) && isClearOfRoadsAndStructures(tx, tz, 0.5f)) {
                                    val cy = KeralaGroundHeightSampler.sampleGroundY(tx, tz)
                                    instances.add(SceneryInstance(KeralaTreeMeshGenerator.MODEL_CREEPER_VINE, tx, cy, tz, rng.range(0f, 6.28f), 1.0f))
                                    understoryCount++
                                }
                            }
                        }
                        sDist += step
                    }
                }

                // ---- FAR-TREE HORIZON WALL CARDS (>=152 m from every road): seals horizon with ZERO close slabs ----
                sDist = rng.range(12f, 36f)
                while (sDist < totalLen - 10f) {
                    val f = sampleFrameAtDist(frames, sDist)
                    val segLu = landUseMap.queryRoadEdge(road.id, sDist, sideInt)?.type
                    val skipFar = segLu == LandUseSegmentType.TOWN_CORE ||
                        segLu == LandUseSegmentType.SPECIAL ||
                        isInsideTownCore(f.pos.x, f.pos.z)
                    if (!skipFar) {
                        val outX = f.right.x * side
                        val outZ = f.right.z * side
                        val shoulderOuter = computeOuterShoulderOffsetM(road, f)
                        val wallDist = shoulderOuter + rng.range(158f, 198f)
                        val wx = f.pos.x + outX * wallDist
                        val wz = f.pos.z + outZ * wallDist
                        if (isClearOfRoadsAndStructures(wx, wz, 152.0f, allowPaddyZone = true)) {
                            val faceYaw = atan2(outX, outZ)
                            val wallModel = when (rng.nextInt(3)) {
                                0 -> KeralaTreeMeshGenerator.MODEL_FAR_TREE_WALL_0
                                1 -> KeralaTreeMeshGenerator.MODEL_FAR_TREE_WALL_1
                                else -> KeralaTreeMeshGenerator.MODEL_FAR_TREE_WALL_2
                            }
                            val wy = KeralaGroundHeightSampler.sampleGroundY(wx, wz)
                            instances.add(
                                SceneryInstance(
                                    modelId = wallModel,
                                    cx = wx, baseY = wy, cz = wz,
                                    yawRad = faceYaw,
                                    scale = rng.range(1.05f, 1.38f),
                                    tintR = rng.range(0.86f, 1.02f),
                                    tintG = rng.range(0.90f, 1.06f),
                                    tintB = rng.range(0.86f, 1.02f),
                                    halfX = 36f, halfZ = 16f
                                )
                            )
                            farWallCount++
                        }
                    }
                    sDist += rng.range(46f, 64f)
                }
            }
        }

        // 5. Place Signature Landmark Banyan & Peepal Sacred Trees around major temples & junctions (strictly clear of roads!)
        val anchorRng = DeterministicRng(777123L)
        for (a in TEMPLE_AND_JUNCTION_ANCHORS) {
            val ax = a[0]; val az = a[1]; val rad = a[2]
            val isSwarajAnchor = (ax == 3.1f && az == 18.0f)
            val count = if (isSwarajAnchor) 88 else 8
            for (k in 0 until count) {
                val ang = (k / count.toFloat()) * (PI * 2.0).toFloat() + anchorRng.range(-0.14f, 0.14f)
                val dist = if (isSwarajAnchor) {
                    anchorRng.range(64.5f, 155.0f)
                } else {
                    anchorRng.range(rad * 0.34f, rad * 0.88f)
                }
                val tx = ax + cos(ang) * dist
                val tz = az + sin(ang) * dist
                val sp = when (k % 6) {
                    0 -> "rain_tree"
                    1 -> "peepal"
                    2 -> "ashoka"
                    3 -> "golden_shower"
                    4 -> "gulmohar"
                    else -> "mango"
                }
                tryAddTree(
                    tx, tz, sp, KeralaTreeBiome.TEMPLE_SACRED_GROVE,
                    rowIdx = if (isSwarajAnchor) 0 else 1,
                    outX = cos(ang), outZ = sin(ang), rng = anchorRng,
                    scaleOverride = anchorRng.range(1.02f, 1.20f),
                    allowInTownFeatureAnchor = true
                )
            }
        }

        // 6. Bharathappuzha (Nila) riverbank bamboo & coconut groves (strictly clear of bridge, water, rail, & roads)
        val riverRng = DeterministicRng(912837465L)
        val riverBankXs = floatArrayOf(-58f, -42f, -26f, -10f, 6f, 22f, 36f, 348f, 366f, 384f)
        var rz = 2468f
        while (rz <= 2952f) {
            for (bx in riverBankXs) {
                val tx = bx + riverRng.range(-4.2f, 4.2f)
                val tz = rz + riverRng.range(-4.2f, 4.2f)
                val sp = when (riverRng.nextInt(10)) {
                    0, 1, 2, 3 -> "bamboo"
                    4, 5, 6, 7 -> "coconut_palm"
                    8 -> "jamun"
                    else -> "rain_tree"
                }
                tryAddTree(
                    tx, tz, sp, KeralaTreeBiome.RIVER_PADDY,
                    rowIdx = 2,
                    outX = if (bx < 100f) -1f else 1f, outZ = 0f,
                    rng = riverRng,
                    allowInTownFeatureAnchor = false
                )
            }
            rz += 13.5f
        }

        val summary = CorridorBuildSummary(
            totalInstances = instances.size,
            treeInstances = treeCount,
            understoryInstances = understoryCount,
            paddyBundInstances = paddyCount,
            farWallInstances = farWallCount,
            row0FrontTrees = row0Count,
            deepFillTreesBeyond60m = deepFillCount,
            uniqueSpeciesPlaced = uniqueSpecies,
            zoneCounts = zoneCounts,
            trunkColliders = trunkColliders
        )
        val bundle = SceneryContentBundle(assets, instances)
        cachedBundle = bundle
        cachedSummary = summary
        cachedRoadsIdentity = identity
        return bundle
    }

    private fun emitUnderstoryCluster(
        tx: Float,
        tz: Float,
        outX: Float,
        outZ: Float,
        biome: KeralaTreeBiome,
        rng: DeterministicRng,
        isClear: (Float, Float) -> Boolean,
        out: MutableList<SceneryInstance>
    ): Int {
        var added = 0
        // 1. Primary base foliage right beside the trunk (ferns, shrubs, tall grass, creepers, banana)
        val count = if (rng.chance(0.55f)) 2 else 1
        for (i in 0 until count) {
            val ang = rng.range(0f, (PI * 2.0).toFloat())
            val dist = rng.range(0.55f, 1.85f)
            // Bias slightly away from the road edge so lush bushes never poke into the shoulder
            val ux = tx + cos(ang) * dist + outX * 0.45f
            val uz = tz + sin(ang) * dist + outZ * 0.45f
            if (!isClear(ux, uz)) continue

            val roll = rng.nextFloat()
            val modelId = when {
                roll < 0.24f -> KeralaTreeMeshGenerator.MODEL_FERN_CLUSTER
                roll < 0.48f -> KeralaTreeMeshGenerator.MODEL_ROADSIDE_SHRUB
                roll < 0.68f -> KeralaTreeMeshGenerator.MODEL_TALL_GRASS
                roll < 0.80f -> KeralaTreeMeshGenerator.MODEL_FERN_CLUSTER
                roll < 0.89f -> if (biome == KeralaTreeBiome.MIDLAND_HOMESTEAD || biome == KeralaTreeBiome.RIVER_PADDY || biome == KeralaTreeBiome.COASTAL_BACKWATER) {
                    KeralaTreeMeshGenerator.MODEL_BANANA_CLUMP
                } else {
                    KeralaTreeMeshGenerator.MODEL_FERN_CLUSTER
                }
                roll < 0.94f -> KeralaTreeMeshGenerator.MODEL_FALLEN_LEAVES
                roll < 0.97f -> KeralaTreeMeshGenerator.MODEL_LATERITE_ROCK
                else -> KeralaTreeMeshGenerator.MODEL_FALLEN_LOG
            }
            val isGrass = modelId == KeralaTreeMeshGenerator.MODEL_TALL_GRASS
            val uy = KeralaGroundHeightSampler.sampleGroundY(ux, uz)
            out.add(
                SceneryInstance(
                    modelId = modelId,
                    cx = ux, baseY = uy, cz = uz,
                    yawRad = rng.range(0f, (PI * 2.0).toFloat()),
                    scale = rng.range(0.78f, 1.24f),
                    tintR = if (isGrass) rng.range(0.68f, 1.02f) else rng.range(0.74f, 0.96f),
                    tintG = if (isGrass) rng.range(0.78f, 1.02f) else rng.range(0.80f, 0.98f),
                    tintB = if (isGrass) rng.range(0.52f, 0.78f) else rng.range(0.64f, 0.86f)
                )
            )
            added++
        }
        return added
    }

    // =========================================================================
    // REGIONAL THRISSUR BIOME CLASSIFIER & WEIGHTED SPECIES PICKER
    // =========================================================================

    internal fun classifyBiome(
        road: ThrissurOsmRoad,
        x: Float,
        z: Float,
        inTownCore: Boolean
    ): KeralaTreeBiome {
        // 1. Temple & Major Junction Sanctuaries -> Banyan & Peepal
        for (a in TEMPLE_AND_JUNCTION_ANCHORS) {
            if (hypot(x - a[0], z - a[1]) <= a[2]) {
                return KeralaTreeBiome.TEMPLE_SACRED_GROVE
            }
        }
        // 2. Rivers & Paddy Edges -> Bamboo dominant + Coconut + Paddy tree bunds
        val nearRiverOrPaddy =
            (z in 2460f..3120f && x in -220f..580f) ||                         // Bharathappuzha riverbanks
                (z in -2520f..-2000f && x in 980f..1760f) ||                   // Kurumali River
                (z in -5350f..-4700f && x in 2150f..2980f) ||                  // Chalakudy River
                (x in -2120f..-920f && z in -320f..460f) ||                    // SH 75 Kole Wetlands & Enamavu
                (z in -2920f..-2420f && x in -2650f..-1820f) ||                // Triprayar Canoli Canal
                (z in -140f..540f && x in -4150f..-3180f)                      // Chettuva backwater banks
        if (nearRiverOrPaddy) return KeralaTreeBiome.RIVER_PADDY

        // 3. Town Avenues -> Gulmohar & Golden Shower (Kanikkonna)
        if (inTownCore) return KeralaTreeBiome.TOWN_AVENUE

        // 4. Coastal Corridor: Chettuva, Chavakkad, Guruvayur, Triprayar, NH 66 -> Coconut dominant
        val isCoastal = road.id.startsWith("ROAD_NH66_") ||
            road.id == "ROAD_KANJANI_TO_GURUVAYUR_CHAVAKKAD" ||
            x < -2050f
        if (isCoastal) return KeralaTreeBiome.COASTAL_BACKWATER

        // 5. Kuthiran Hills, Peechi Wildlife Corridor & Wadakkanchery Rubber/Teak Belt
        val isGhatsRubberTeak =
            road.id == "ROAD_NH544_MANNUTHY_TO_KUTHIRAN" ||
                road.id == "ROAD_NH544_KUTHIRAN_EAST_PALAKKAD" ||
                road.id == "ROAD_MANNUTHY_TO_PEECHI_DAM" ||
                road.id == "ROAD_PEECHI_DAM_ENTRY" ||
                road.id == "ROAD_PEECHI_DAM_EXIT" ||
                (road.id == "ROAD_THRISSUR_TO_SHORANUR" && z in 980f..2520f) ||
                (x > 1350f && z > -260f)
        if (isGhatsRubberTeak) return KeralaTreeBiome.FOREST_GHATS

        // 6. Open Highways (NH 544 South, SH 22/SH 69 open stretches) -> Mahogany & Rain Tree dominant
        if (road.roadType == "national_highway" || road.id == "ROAD_SWARAJ_TO_MANNUTHY" || road.id == "ROAD_SH69_THRISSUR_MUTHUVARA_GURUVAYUR") {
            return KeralaTreeBiome.HIGHWAY_CORRIDOR
        }

        // 7. Midland Homesteads (SH 61 Anthikad-Kanjani, Ollur link, SH 75 East, Shoranur midlands) -> Mango, Jackfruit, Tamarind
        return KeralaTreeBiome.MIDLAND_HOMESTEAD
    }

    private fun pickSpeciesForBiome(
        biome: KeralaTreeBiome,
        rowIdx: Int,
        rng: DeterministicRng
    ): String {
        val palette = when (biome) {
            KeralaTreeBiome.COASTAL_BACKWATER -> PALETTE_COASTAL
            KeralaTreeBiome.FOREST_GHATS -> PALETTE_GHATS_KUTHIRAN
            KeralaTreeBiome.MIDLAND_HOMESTEAD -> PALETTE_HOMESTEAD
            KeralaTreeBiome.TOWN_AVENUE -> PALETTE_TOWN_AVENUE
            KeralaTreeBiome.TEMPLE_SACRED_GROVE -> PALETTE_TEMPLE_JUNCTION
            KeralaTreeBiome.HIGHWAY_CORRIDOR -> PALETTE_HIGHWAY
            KeralaTreeBiome.RIVER_PADDY -> PALETTE_RIVER_PADDY
        }
        // Never place aerial-root Banyan close to roads in rows 0..5
        val chosen = pickWeighted(palette, rng)
        if (chosen == "banyan") {
            return if (biome == KeralaTreeBiome.TEMPLE_SACRED_GROVE) "peepal" else "rain_tree"
        }
        if (rowIdx == 0 && chosen == "peepal" && rng.chance(0.55f)) {
            return if (biome == KeralaTreeBiome.TEMPLE_SACRED_GROVE) "ashoka" else "mahogany"
        }
        return chosen
    }

    private fun pickWeighted(palette: Array<Pair<String, Int>>, rng: DeterministicRng): String {
        var total = 0
        for (i in palette.indices) total += palette[i].second
        var pick = rng.nextInt(total.coerceAtLeast(1))
        for (i in palette.indices) {
            pick -= palette[i].second
            if (pick < 0) return palette[i].first
        }
        return palette[0].first
    }

    private fun isInsideTownCore(x: Float, z: Float): Boolean {
        for (t in TOWN_CORE_CENTERS) {
            if (hypot(x - t[0], z - t[1]) <= t[2]) return true
        }
        return false
    }

    // =========================================================================
    // SPATIAL CLEARANCE & OCCUPANCY HELPERS (STRICT ZERO ROAD INTRUSION)
    // =========================================================================

    internal fun buildRoadSegmentGrid(
        roads: List<ThrissurOsmRoad>,
        pavedOnly: Boolean = false
    ): HashMap<Long, ArrayList<RoadClearSeg>> {
        val grid = HashMap<Long, ArrayList<RoadClearSeg>>(2048)
        for (rIdx in 0 until roads.size) {
            val road = roads[rIdx]
            val frames = road.frames
            for (i in 0 until frames.size - 1) {
                val f0 = frames[i]
                val f1 = frames[i + 1]
                val dx = f1.pos.x - f0.pos.x
                val dz = f1.pos.z - f0.pos.z
                val lenSq = dx * dx + dz * dz
                if (lenSq < 0.01f) continue
                val outerR = if (pavedOnly) max(
                    f0.halfWidthM + com.bharatbussim.game.model.RoadBoardStripConfig.maxExtraStripM(road, f0),
                    f1.halfWidthM + com.bharatbussim.game.model.RoadBoardStripConfig.maxExtraStripM(road, f1)
                )
                    else max(computeOuterShoulderOffsetM(road, f0), computeOuterShoulderOffsetM(road, f1))
                val seg = RoadClearSeg(f0.pos.x, f0.pos.z, dx, dz, lenSq, outerR)
                val pad = outerR + 3.0f
                val gx0 = floor((min(f0.pos.x, f1.pos.x) - pad) * INV_SEG_CELL).toInt()
                val gx1 = floor((max(f0.pos.x, f1.pos.x) + pad) * INV_SEG_CELL).toInt()
                val gz0 = floor((min(f0.pos.z, f1.pos.z) - pad) * INV_SEG_CELL).toInt()
                val gz1 = floor((max(f0.pos.z, f1.pos.z) + pad) * INV_SEG_CELL).toInt()
                for (gx in gx0..gx1) {
                    for (gz in gz0..gz1) {
                        val key = packCell(gx, gz)
                        grid.getOrPut(key) { ArrayList(6) }.add(seg)
                    }
                }
            }
        }
        return grid
    }

    internal fun isClearOfRoadGrid(
        x: Float,
        z: Float,
        extraMarginM: Float,
        grid: HashMap<Long, ArrayList<RoadClearSeg>>
    ): Boolean {
        val cx = floor(x * INV_SEG_CELL).toInt()
        val cz = floor(z * INV_SEG_CELL).toInt()
        val cellSpan = max(1, kotlin.math.ceil((extraMarginM + 20.0f) * INV_SEG_CELL).toInt())
        for (gx in (cx - cellSpan)..(cx + cellSpan)) {
            for (gz in (cz - cellSpan)..(cz + cellSpan)) {
                val list = grid[packCell(gx, gz)] ?: continue
                for (i in 0 until list.size) {
                    val seg = list[i]
                    val t = (((x - seg.x0) * seg.dx + (z - seg.z0) * seg.dz) / seg.lenSq).coerceIn(0f, 1f)
                    val px = seg.x0 + seg.dx * t
                    val pz = seg.z0 + seg.dz * t
                    val ddx = x - px
                    val ddz = z - pz
                    val minR = seg.outerShoulderR + extraMarginM
                    if (ddx * ddx + ddz * ddz < minR * minR) return false
                }
            }
        }
        return true
    }

    /** Move a roadside crown away from the shoulder that penetrates it most. */
    internal fun relocateCrownOutsideRoad(
        x: Float,
        z: Float,
        crownRadiusM: Float,
        grid: HashMap<Long, ArrayList<RoadClearSeg>>
    ): Pair<Float, Float>? {
        var px = x
        var pz = z
        repeat(4) {
            val cellX = floor(px * INV_SEG_CELL).toInt()
            val cellZ = floor(pz * INV_SEG_CELL).toInt()
            val reach = max(1, ceil(crownRadiusM * INV_SEG_CELL).toInt())
            var pushX = 0f
            var pushZ = 0f
            var penetration = 0f
            for (gx in cellX - reach..cellX + reach) for (gz in cellZ - reach..cellZ + reach) {
                for (seg in grid[packCell(gx, gz)].orEmpty()) {
                    val t = (((px - seg.x0) * seg.dx + (pz - seg.z0) * seg.dz) / seg.lenSq).coerceIn(0f, 1f)
                    val dx = px - (seg.x0 + seg.dx * t)
                    val dz = pz - (seg.z0 + seg.dz * t)
                    val distance = hypot(dx, dz)
                    val deficit = seg.outerShoulderR + crownRadiusM - distance
                    if (deficit > penetration && distance > 1e-4f) {
                        penetration = deficit
                        val step = (deficit + 0.05f) / distance
                        pushX = dx * step
                        pushZ = dz * step
                    }
                }
            }
            if (penetration == 0f) {
                return if (isClearOfRoadGrid(px, pz, crownRadiusM, grid)) px to pz else null
            }
            px += pushX
            pz += pushZ
            if (hypot(px - x, pz - z) > crownRadiusM) return null
        }
        return if (isClearOfRoadGrid(px, pz, crownRadiusM, grid)) px to pz else null
    }

    /** Tests the full rectangle against road and service-lane shoulders. */
    internal fun isFootprintClearOfRoadGrid(
        x: Float, z: Float, halfX: Float, halfZ: Float,
        cosYaw: Float, sinYaw: Float, marginM: Float,
        grid: HashMap<Long, ArrayList<RoadClearSeg>>
    ): Boolean {
        val reachX = halfX * abs(cosYaw) + halfZ * abs(sinYaw)
        val reachZ = halfX * abs(sinYaw) + halfZ * abs(cosYaw)
        val gx0 = floor((x - reachX) * INV_SEG_CELL).toInt()
        val gx1 = floor((x + reachX) * INV_SEG_CELL).toInt()
        val gz0 = floor((z - reachZ) * INV_SEG_CELL).toInt()
        val gz1 = floor((z + reachZ) * INV_SEG_CELL).toInt()
        for (gx in gx0..gx1) {
            for (gz in gz0..gz1) {
                val segments = grid[packCell(gx, gz)] ?: continue
                for (seg in segments) {
                    val sx = seg.x0 - x
                    val sz = seg.z0 - z
                    val ax = sx * cosYaw + sz * sinYaw
                    val az = -sx * sinYaw + sz * cosYaw
                    val dx = seg.dx * cosYaw + seg.dz * sinYaw
                    val dz = -seg.dx * sinYaw + seg.dz * cosYaw
                    val bx = ax + dx
                    val bz = az + dz
                    val radius = seg.outerShoulderR + marginM
                    if (min(ax, bx) >= halfX + radius || max(ax, bx) <= -halfX - radius ||
                        min(az, bz) >= halfZ + radius || max(az, bz) <= -halfZ - radius) continue
                    val lineOffset = abs(ax * dz - az * dx)
                    val rectProjection = halfX * abs(dz) + halfZ * abs(dx)
                    if (lineOffset >= rectProjection + radius * kotlin.math.sqrt(seg.lenSq)) continue
                    if (min(ax, bx) <= halfX && max(ax, bx) >= -halfX &&
                        min(az, bz) <= halfZ && max(az, bz) >= -halfZ && lineOffset <= rectProjection) return false
                    val r2 = radius * radius
                    val axGap = (abs(ax) - halfX).coerceAtLeast(0f)
                    val azGap = (abs(az) - halfZ).coerceAtLeast(0f)
                    val bxGap = (abs(bx) - halfX).coerceAtLeast(0f)
                    val bzGap = (abs(bz) - halfZ).coerceAtLeast(0f)
                    if (axGap * axGap + azGap * azGap < r2 || bxGap * bxGap + bzGap * bzGap < r2) return false
                    for (sideX in -1..1 step 2) {
                        for (sideZ in -1..1 step 2) {
                            val cx = sideX * halfX - ax
                            val cz = sideZ * halfZ - az
                            val t = ((cx * dx + cz * dz) / seg.lenSq).coerceIn(0f, 1f)
                            val ex = cx - t * dx
                            val ez = cz - t * dz
                            if (ex * ex + ez * ez < r2) return false
                        }
                    }
                }
            }
        }
        return true
    }

    internal fun isClearOfJunctions(
        x: Float,
        z: Float,
        extraMarginM: Float,
        bellmouths: List<com.bharatbussim.game.model.RoadJunctionBellmouth>,
        mergeGores: List<com.bharatbussim.game.model.RoadMergeGore>,
        endCaps: List<com.bharatbussim.game.model.RoadEndCap>
    ): Boolean {
        for (i in 0 until bellmouths.size) {
            val bm = bellmouths[i]
            val r = bm.tCenter.halfWidthM + 5.8f + extraMarginM
            val dcx = x - bm.centerPos.x; val dcz = z - bm.centerPos.z
            if (dcx * dcx + dcz * dcz < r * r) return false
            val sr = r * 0.85f
            val dbx = x - bm.tBefore.pos.x; val dbz = z - bm.tBefore.pos.z
            if (dbx * dbx + dbz * dbz < sr * sr) return false
            val dax = x - bm.tAfter.pos.x; val daz = z - bm.tAfter.pos.z
            if (dax * dax + daz * daz < sr * sr) return false
        }
        for (i in 0 until mergeGores.size) {
            val g = mergeGores[i]
            val r = g.trunkFrame.halfWidthM + 8.5f + extraMarginM
            val dx = x - g.trunkFrame.pos.x; val dz = z - g.trunkFrame.pos.z
            if (dx * dx + dz * dz < r * r) return false
        }
        for (i in 0 until endCaps.size) {
            val e = endCaps[i]
            val r = e.frame.halfWidthM + 6.5f + extraMarginM
            val dx = x - e.frame.pos.x; val dz = z - e.frame.pos.z
            if (dx * dx + dz * dz < r * r) return false
        }
        return true
    }

    internal fun buildSignClearanceCircles(roads: List<ThrissurOsmRoad>): ArrayList<SignClearCircle> {
        val raw = getRoadSignPostColliders(roads)
        val out = ArrayList<SignClearCircle>(raw.size + 4)
        for (i in 0 until raw.size) {
            val p = raw[i]
            val r = max(4.2f, p.third + 3.6f)
            out.add(SignClearCircle(p.first, p.second, r * r))
        }
        // Manikandanal Traffic Signal mast (Round South)
        out.add(SignClearCircle(9.6f, -66.0f, 6.5f * 6.5f))
        return out
    }

    internal fun isClearOfSigns(x: Float, z: Float, signs: ArrayList<SignClearCircle>): Boolean {
        for (i in 0 until signs.size) {
            val s = signs[i]
            val dx = x - s.x; val dz = z - s.z
            if (dx * dx + dz * dz < s.rSq) return false
        }
        return true
    }

    internal fun isClearOfPreservedLandmarks(x: Float, z: Float, allowPaddyZone: Boolean): Boolean {
        // All 7 reserved Thrissur district bus terminal plots (SPECIAL_TERMINAL)
        if (BusTerminalRegistry.isInsideAnyTerminalPlot(x, z, marginM = 1.5f)) return false
        // Swaraj Round inner Thekkinkadu Maidan & city bus stand / rail aprons
        if (hypot(x - 3.1f, z - 18.0f) < 64.0f) return false
        if (x in -34.0f..44.0f && z in -212.0f..-136.0f) return false      // Sakthan bus stand
        if (x in -130.0f..-58.0f && z in -230.0f..-52.0f) return false     // Thrissur Railway apron
        if (x in -68.0f..-4.0f && z in 196.0f..252.0f) return false        // Vadakke bus stand
        if (x in 78f..106f && z in 1510f..1855f) return false      // Wadakkanchery ROB
        if (x in 114.0f..234.0f && z in 3000.0f..3150.0f) return false     // Shoranur bus terminal
        if (x in -6.0f..82.0f && z in 3154.0f..3322.0f) return false       // Shoranur Junction Railway Station

        // 2-track Shoranur railway corridor
        if (ShoranurRailwaySystem.isNearRailwayTrack(x, z, 15.0f)) return false

        // All 6 Thrissur fuel stations & aprons
        if (!ThrissurFuelStationSystem.isPointClearOfFuelStations(x, z, extraMargin = 6.5f)) return false

        // Preserved Zone 2 (Kuthiran Twin Tunnels, Mannuthy Interchange, Peechi Check-Post & Dam)
        if (!Zone2Nh544KuthiranRenderer.isPointClearOfZone2Structures(x, z)) return false

        // Preserved Zone 3 (Paliyekkara Toll Plaza, Ollur ROB, Kurumali & Chalakudy River Bridges)
        if (!Zone3Nh544SouthRenderer.isPointClearOfZone3Structures(x, z)) return false

        // Preserved Zone 4 (Enamavu Sluice Bridge, Kole Canal, Muthuvara LC, Guruvayur Plaza, Bharathappuzha Dual Bridges)
        if (!allowPaddyZone) {
            if (!Zone4KoleRailHeritageRenderer.isPointClearOfZone4Structures(x, z)) return false
        } else {
            // Even for paddy bunds, never overlap Enamavu channel, Muthuvara rail, Guruvayur plaza, or Bharathappuzha river
            if (x in -1755f..-1535f && z in -210f..360f) return false
            if (x in -970f..-150f && z in 590f..630f) return false
            if (x in -590f..-530f && z in 565f..655f) return false
            if (x in -2795f..-2535f && z in 1222f..1342f) return false
            if (x in 44f..340f && z in 2620f..2960f) return false
        }

        // Preserved Zone 5 (Nattika Toll Plaza, Chettuva Estuary, Canoli Canal, Kottapuram Bridge, Chavakkad Seawall)
        if (!Zone5Nh66CoastalRenderer.isPointClearOfZone5Structures(x, z)) return false

        // Puthanpally Basilica footprint
        if (!PuthanpallyBasilicaRenderer.isPointClearOfPuthanpally(x, z)) return false

        return true
    }

    private fun isClearOfExistingTrees(
        x: Float,
        z: Float,
        minSep: Float,
        treeGrid: HashMap<Long, ArrayList<TreePoint>>
    ): Boolean {
        val cx = floor(x * INV_TREE_CELL).toInt()
        val cz = floor(z * INV_TREE_CELL).toInt()
        for (gx in (cx - 1)..(cx + 1)) {
            for (gz in (cz - 1)..(cz + 1)) {
                val list = treeGrid[packCell(gx, gz)] ?: continue
                for (i in 0 until list.size) {
                    val p = list[i]
                    val dx = x - p.x; val dz = z - p.z
                    val need = max(minSep, p.r) * 0.88f
                    if (dx * dx + dz * dz < need * need) return false
                }
            }
        }
        return true
    }

    private fun registerTreePoint(
        x: Float,
        z: Float,
        r: Float,
        treeGrid: HashMap<Long, ArrayList<TreePoint>>
    ) {
        val key = packCell(floor(x * INV_TREE_CELL).toInt(), floor(z * INV_TREE_CELL).toInt())
        treeGrid.getOrPut(key) { ArrayList(6) }.add(TreePoint(x, z, r))
    }

    private fun frameIndexAtDist(frames: List<RoadFrame>, targetDist: Float): Int {
        var lo = 0
        var hi = frames.size - 1
        while (lo < hi) {
            val mid = (lo + hi) ushr 1
            if (frames[mid].cumulativeDist < targetDist) lo = mid + 1 else hi = mid
        }
        return lo
    }

    private fun sampleFrameAtDist(frames: List<RoadFrame>, targetDist: Float): RoadFrame =
        frames[frameIndexAtDist(frames, targetDist)]

    internal fun interpolateFrameAtDist(frames: List<RoadFrame>, targetDist: Float): RoadFrame {
        val index = frameIndexAtDist(frames, targetDist)
        val end = frames[index]
        if (index == 0 || targetDist >= end.cumulativeDist) return end
        val start = frames[index - 1]
        val fraction = (targetDist - start.cumulativeDist) / (end.cumulativeDist - start.cumulativeDist)
        val tangent = (start.tangent + (end.tangent - start.tangent) * fraction).normalizedXZ()
        return end.copy(
            pos = start.pos + (end.pos - start.pos) * fraction,
            tangent = tangent,
            right = Vec3(tangent.z, 0f, -tangent.x),
            cumulativeDist = targetDist,
            halfWidthM = start.halfWidthM + (end.halfWidthM - start.halfWidthM) * fraction
        )
    }

    private fun packCell(gx: Int, gz: Int): Long =
        (gx.toLong() shl 32) or (gz.toLong() and 0xFFFFFFFFL)
}
