package com.bharatbussim.game.scenery

import com.bharatbussim.game.model.BusTerminalRegistry
import com.bharatbussim.game.model.ThrissurOsmRoad
import com.bharatbussim.game.scenery.trees.TreeAtlasLayers
import com.bharatbussim.game.ui.ShoranurRailwaySystem
import com.bharatbussim.game.ui.ThrissurFuelStationSystem
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.floor
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * High-performance GPU-Instanced Roadside Ground Clutter Provider for Kerala terrain:
 * - Wild tropical grass tufts (2 multi-blade alpha-cutout variants with soft wind sway)
 * - Roadside ferns & broadleaf Kerala weeds
 * - Mossy red-laterite stones & pebble clusters
 * - Ground-hugging fallen leaf & dry palm litter patches
 *
 * Streams exclusively in 100 m road-graph chunks via [KeralaSceneryGlSystem], casts zero shadows,
 * uses strict LODs + Bayer dither fade (`<= 78 m`), and guarantees zero placement on any road
 * carriageway, bellmouth, kerb, footpath, fuel station apron, toll plaza, bridge, or tunnel.
 */
internal object KeralaGroundClutterProvider : SceneryContentProvider {

    override val providerName: String = "KeralaGroundClutter"

    const val MODEL_GRASS_TUFT_A = "clutter_grass_tuft_a"
    const val MODEL_GRASS_TUFT_B = "clutter_grass_tuft_b"
    const val MODEL_ROADSIDE_WEED = "clutter_roadside_weed"
    const val MODEL_LATERITE_STONES = "clutter_laterite_stones"
    const val MODEL_FALLEN_LEAVES = "clutter_fallen_leaves"

    private const val SEG_CELL_SIZE = 28.0f
    private const val INV_SEG_CELL = 1.0f / SEG_CELL_SIZE

    private class RoadClearanceSeg(
        val x0: Float, val z0: Float,
        val dx: Float, val dz: Float,
        val lenSq: Float,
        val clearRadiusM: Float
    )

    override fun buildContent(roads: List<ThrissurOsmRoad>): SceneryContentBundle {
        val assets = buildClutterAssets()
        if (roads.isEmpty()) return SceneryContentBundle(assets, emptyList())

        // 1. Build fast spatial index of all road corridors so zero clutter ever overlaps asphalt/footpaths/bellmouths
        val segGrid = HashMap<Long, ArrayList<RoadClearanceSeg>>(1024)
        for (rIdx in 0 until roads.size) {
            val road = roads[rIdx]
            val frames = road.frames
            val extraMargin = 4.6f
            for (i in 0 until frames.size - 1) {
                val f0 = frames[i]
                val f1 = frames[i + 1]
                val dx = f1.pos.x - f0.pos.x
                val dz = f1.pos.z - f0.pos.z
                val lenSq = dx * dx + dz * dz
                if (lenSq < 0.01f) continue
                val maxSvc = if (road.id.endsWith("_TUBE")) 0f else max(
                    max(
                        com.bharatbussim.game.ui.KeralaMedianAndServiceBuilder.serviceRoadSideExtentM(road, f0, -1f),
                        com.bharatbussim.game.ui.KeralaMedianAndServiceBuilder.serviceRoadSideExtentM(road, f0, 1f)
                    ),
                    max(
                        com.bharatbussim.game.ui.KeralaMedianAndServiceBuilder.serviceRoadSideExtentM(road, f1, -1f),
                        com.bharatbussim.game.ui.KeralaMedianAndServiceBuilder.serviceRoadSideExtentM(road, f1, 1f)
                    )
                )
                val maxStrip = max(
                    com.bharatbussim.game.model.RoadBoardStripConfig.maxExtraStripM(road, f0),
                    com.bharatbussim.game.model.RoadBoardStripConfig.maxExtraStripM(road, f1)
                )
                val clearR = max(f0.halfWidthM, f1.halfWidthM) + maxStrip + max(extraMargin, maxSvc + 1.2f)
                val seg = RoadClearanceSeg(f0.pos.x, f0.pos.z, dx, dz, lenSq, clearR)
                val gx0 = floor((min(f0.pos.x, f1.pos.x) - clearR) * INV_SEG_CELL).toInt()
                val gx1 = floor((max(f0.pos.x, f1.pos.x) + clearR) * INV_SEG_CELL).toInt()
                val gz0 = floor((min(f0.pos.z, f1.pos.z) - clearR) * INV_SEG_CELL).toInt()
                val gz1 = floor((max(f0.pos.z, f1.pos.z) + clearR) * INV_SEG_CELL).toInt()
                for (gx in gx0..gx1) {
                    for (gz in gz0..gz1) {
                        val k = (gx.toLong() shl 32) or (gz.toLong() and 0xFFFFFFFFL)
                        segGrid.getOrPut(k) { ArrayList(6) }.add(seg)
                    }
                }
            }
        }

        val fuelStations = ThrissurFuelStationSystem.ensurePlacements(roads)
        val landUseMap = KeralaRoadLandUseMap.buildOrGet(roads)

        fun isClearOfAllRoadsAndLandmarks(x: Float, z: Float): Boolean {
            // Skip elevated bridges, ROBs, river channels, and hills where terrain is below structure
            if (ShoranurRailwaySystem.computeRoadSurfaceY(x, z) > 0.35f) return false
            if (KeralaGroundHeightSampler.isOverBridgeEmbankmentOrWater(x, z, 2.5f)) return false

            // Respect per-road-edge land-use map: no wild grass/stone clutter inside TOWN_CORE, SPECIAL, or SPECIAL_TERMINAL
            if (BusTerminalRegistry.isInsideAnyTerminalPlot(x, z, marginM = 1.5f)) return false
            val lu = landUseMap.queryWorldPoint(x, z)
            if (lu.type == LandUseSegmentType.TOWN_CORE ||
                lu.type == LandUseSegmentType.SPECIAL ||
                lu.type == LandUseSegmentType.SPECIAL_TERMINAL
            ) return false

            // Skip Paliyekkara 12-Lane Toll Plaza footprint
            if (x in 944f..1068f && z in -1872f..-1744f) return false
            // Skip Nattika 10-Lane Toll Plaza footprint
            if (x in -2592f..-2480f && z in -1912f..-1788f) return false
            // Skip Shoranur Junction Railway Station yard
            if (x in 8f..86f && z in 3158f..3318f) return false
            // Skip Kuthiran Twin Tunnels rock & portal deck
            if (x in 1940f..3335f && z in 1090f..1195f) return false
            // Skip Swaraj Round inner Vadakkumnathan Maidan core plaza edge
            if (x * x + z * z < 118f * 118f) return false
            // Skip all 6 preserved Thrissur Fuel Station aprons & buildings
            for (stIdx in 0 until fuelStations.size) {
                val st = fuelStations[stIdx]
                if (hypot(x - st.cx, z - st.cz) < 34.0f) return false
            }

            // Spatial grid check against every road segment in Thrissur
            val gx = floor(x * INV_SEG_CELL).toInt()
            val gz = floor(z * INV_SEG_CELL).toInt()
            for (ox in -1..1) {
                for (oz in -1..1) {
                    val bucket = segGrid[((gx + ox).toLong() shl 32) or ((gz + oz).toLong() and 0xFFFFFFFFL)]
                        ?: continue
                    for (j in 0 until bucket.size) {
                        val seg = bucket[j]
                        val t = (((x - seg.x0) * seg.dx + (z - seg.z0) * seg.dz) / seg.lenSq).coerceIn(0f, 1f)
                        val px = seg.x0 + seg.dx * t
                        val pz = seg.z0 + seg.dz * t
                        val ddx = x - px
                        val ddz = z - pz
                        if (ddx * ddx + ddz * ddz < seg.clearRadiusM * seg.clearRadiusM) {
                            return false
                        }
                    }
                }
            }
            return true
        }

        // 2. Deterministically scatter organic roadside ground clutter clusters along every road verge
        val instances = ArrayList<SceneryInstance>(28000)
        val rng = DeterministicRng(0x4B4552414C4143L)
        val occupiedCell = HashSet<Long>(32768)

        for (rIdx in 0 until roads.size) {
            val road = roads[rIdx]
            val frames = road.frames
            if (frames.size < 2) continue

            val isUrban = road.roadType == "city" || road.roadType == "ring" || road.roadType == "urban_arterial"
            val stepM = if (isUrban) 11.5f else 6.8f
            var nextDist = rng.range(1.5f, stepM)

            for (i in 0 until frames.size - 1) {
                val f0 = frames[i]
                val f1 = frames[i + 1]
                val segStart = f0.cumulativeDist
                val segEnd = f1.cumulativeDist
                val segLen = segEnd - segStart
                if (segLen < 0.05f) continue

                while (nextDist <= segEnd) {
                    val t = ((nextDist - segStart) / segLen).coerceIn(0f, 1f)
                    val cx = f0.pos.x + (f1.pos.x - f0.pos.x) * t
                    val cz = f0.pos.z + (f1.pos.z - f0.pos.z) * t
                    val rx = f0.right.x + (f1.right.x - f0.right.x) * t
                    val rz = f0.right.z + (f1.right.z - f0.right.z) * t
                    val rLen = hypot(rx, rz).coerceAtLeast(1e-4f)
                    val urx = rx / rLen
                    val urz = rz / rLen
                    val hw = f0.halfWidthM + (f1.halfWidthM - f0.halfWidthM) * t

                    // Spawn organic clusters on left & right verges (strictly respecting LandUseMap)
                    for (side in -1..1 step 2) {
                        val segLu = landUseMap.queryRoadEdge(road.id, nextDist, side)?.type
                        if (segLu == LandUseSegmentType.TOWN_CORE ||
                            segLu == LandUseSegmentType.SPECIAL ||
                            segLu == LandUseSegmentType.SPECIAL_TERMINAL
                        ) continue

                        val isEdge = segLu == LandUseSegmentType.TOWN_EDGE
                        val isKole = cx in -2050f..-920f && cz in -560f..860f
                        val clusterRoll = rng.nextFloat()
                        val stripM = com.bharatbussim.game.model.RoadBoardStripConfig.extraStripBeyondHalfWidth(road, f0, side.toFloat(), ignoreEdgeCover = true)
                        val minOff = hw + stripM + (if (isEdge || isUrban) 11.5f else 5.2f)
                        val maxOff = hw + stripM + (if (isEdge || isUrban) 21.0f else 22.0f)
                        val off = rng.range(minOff, maxOff)
                        val px = cx + urx * side * off + rng.range(-1.8f, 1.8f)
                        val pz = cz + urz * side * off + rng.range(-1.8f, 1.8f)

                        // Coarse 2.4m dedup so nearby roads never double-stack clutter
                        val occKey = (floor(px * 0.42f).toLong() shl 32) or (floor(pz * 0.42f).toLong() and 0xFFFFFFFFL)
                        if (!occupiedCell.add(occKey)) continue
                        if (!isClearOfAllRoadsAndLandmarks(px, pz)) continue

                        val modelId = when {
                            isKole && clusterRoll < 0.58f -> MODEL_GRASS_TUFT_A
                            isKole && clusterRoll < 0.84f -> MODEL_ROADSIDE_WEED
                            clusterRoll < 0.34f -> MODEL_GRASS_TUFT_A
                            clusterRoll < 0.58f -> MODEL_GRASS_TUFT_B
                            clusterRoll < 0.76f -> MODEL_ROADSIDE_WEED
                            clusterRoll < 0.89f -> MODEL_LATERITE_STONES
                            else -> MODEL_FALLEN_LEAVES
                        }

                        val scale = when (modelId) {
                            MODEL_GRASS_TUFT_A -> rng.range(0.75f, 1.38f)
                            MODEL_GRASS_TUFT_B -> rng.range(0.72f, 1.28f)
                            MODEL_ROADSIDE_WEED -> rng.range(0.70f, 1.32f)
                            MODEL_LATERITE_STONES -> rng.range(0.65f, 1.35f)
                            else -> rng.range(0.85f, 1.55f)
                        }
                        val yaw1 = rng.range(0f, (2.0 * PI).toFloat())
                        val py = KeralaGroundHeightSampler.sampleGroundY(px, pz)
                        val guardDecision = PlacementGuard.tryPlace(
                            type = PlacementCategory.GROUND_CLUTTER_DECAL,
                            footprint = com.bharatbussim.game.model.ReservationFootprintObb(
                                cx = px,
                                cz = pz,
                                halfX = 0.55f * scale,
                                halfZ = 0.55f * scale,
                                yawRad = yaw1,
                                baseY = py,
                                heightY = 0.55f * scale
                            ),
                            height = 0.55f * scale,
                            orientation = yaw1,
                            context = PlacementContext(
                                systemName = "KeralaGroundClutterProvider",
                                modelId = modelId,
                                roadId = road.id,
                                preferredSide = side,
                                allowAdjust = false
                            )
                        )
                        if (guardDecision is PlacementDecision.Rejected) continue

                        val tintVar = rng.range(0.84f, 1.12f)
                        val warmShift = rng.range(-0.06f, 0.06f)
                        val tintR = (tintVar + warmShift).coerceIn(0.72f, 1.15f)
                        val tintG = (tintVar + (if (isKole) 0.06f else 0f)).coerceIn(0.75f, 1.18f)
                        val tintB = (tintVar - warmShift * 0.6f).coerceIn(0.70f, 1.10f)

                        instances.add(
                            SceneryInstance(
                                modelId = modelId,
                                cx = px,
                                baseY = py,
                                cz = pz,
                                yawRad = yaw1,
                                scale = scale,
                                tintR = tintR,
                                tintG = tintG,
                                tintB = tintB,
                                halfX = 0.75f * scale,
                                halfZ = 0.75f * scale
                            )
                        )

                        // Add 1 companion micro-tuft / pebble nearby for natural clumping (never uniform rows!)
                        if (!isUrban && !isEdge && rng.chance(0.45f)) {
                            val cx2 = px + rng.range(-1.9f, 1.9f)
                            val cz2 = pz + rng.range(-1.9f, 1.9f)
                            if (isClearOfAllRoadsAndLandmarks(cx2, cz2)) {
                                val compId = when {
                                    modelId == MODEL_LATERITE_STONES -> MODEL_GRASS_TUFT_B
                                    rng.chance(0.55f) -> MODEL_FALLEN_LEAVES
                                    else -> MODEL_GRASS_TUFT_B
                                }
                                val cScale = rng.range(0.62f, 1.05f)
                                val yaw2 = rng.range(0f, (2.0 * PI).toFloat())
                                val cy2 = KeralaGroundHeightSampler.sampleGroundY(cx2, cz2)
                                val compGuard = PlacementGuard.tryPlace(
                                    type = PlacementCategory.GROUND_CLUTTER_DECAL,
                                    footprint = com.bharatbussim.game.model.ReservationFootprintObb(
                                        cx = cx2,
                                        cz = cz2,
                                        halfX = 0.45f * cScale,
                                        halfZ = 0.45f * cScale,
                                        yawRad = yaw2,
                                        baseY = cy2,
                                        heightY = 0.45f * cScale
                                    ),
                                    height = 0.45f * cScale,
                                    orientation = yaw2,
                                    context = PlacementContext(
                                        systemName = "KeralaGroundClutterProvider",
                                        modelId = compId,
                                        roadId = road.id,
                                        preferredSide = side,
                                        allowAdjust = false
                                    )
                                )
                                if (compGuard !is PlacementDecision.Rejected) {
                                    instances.add(
                                        SceneryInstance(
                                            modelId = compId,
                                            cx = cx2,
                                            baseY = cy2,
                                            cz = cz2,
                                            yawRad = yaw2,
                                            scale = cScale,
                                            tintR = (tintR * 0.96f).coerceIn(0.70f, 1.15f),
                                            tintG = (tintG * 0.98f).coerceIn(0.72f, 1.15f),
                                            tintB = (tintB * 0.95f).coerceIn(0.68f, 1.10f),
                                            halfX = 0.55f * cScale,
                                            halfZ = 0.55f * cScale
                                        )
                                    )
                                }
                            }
                        }
                    }
                    nextDist += stepM * rng.range(0.72f, 1.32f)
                }
            }
        }

        return SceneryContentBundle(assets = assets, instances = instances)
    }

    fun buildClutterAssets(): Map<String, SceneryModelAsset> {
        val map = LinkedHashMap<String, SceneryModelAsset>(6)
        map[MODEL_GRASS_TUFT_A] = buildGrassTuftAsset(MODEL_GRASS_TUFT_A, halfW = 0.52f, heightH = 0.62f, tilt = 0.22f)
        map[MODEL_GRASS_TUFT_B] = buildGrassTuftAsset(MODEL_GRASS_TUFT_B, halfW = 0.44f, heightH = 0.42f, tilt = 0.34f)
        map[MODEL_ROADSIDE_WEED] = buildRoadsideWeedAsset()
        map[MODEL_LATERITE_STONES] = buildLateriteStonesAsset()
        map[MODEL_FALLEN_LEAVES] = buildFallenLeavesAsset()
        return map
    }

    private fun buildGrassTuftAsset(id: String, halfW: Float, heightH: Float, tilt: Float): SceneryModelAsset {
        val mat = SceneryMatFlags.packMat(TreeAtlasLayers.LEAF_SHRUB_TALL_GRASS, SceneryMatFlags.ALPHA_CUTOUT)

        val lod0 = SceneryMeshBuilder(24, 12).apply {
            // 3 crossed curved planes + 1 low outer splay for volumetric silhouette from every angle
            for (p in 0 until 3) {
                val yaw = p * (PI.toFloat() / 3f) + 0.17f
                addFoliageCard(
                    cx = cos(yaw) * 0.08f,
                    cy = heightH * 0.48f,
                    cz = sin(yaw) * 0.08f,
                    halfW = halfW,
                    halfH = heightH * 0.52f,
                    yawRad = yaw,
                    pitchRad = if (p == 1) -tilt else tilt,
                    packedMat = mat,
                    aoBottom = 0.58f,
                    aoTop = 1.0f,
                    windWeight = 0.42f,
                    normalOutX = cos(yaw) * 0.25f,
                    normalOutY = 0.92f,
                    normalOutZ = sin(yaw) * 0.25f
                )
            }
        }.build()

        val lod1 = SceneryMeshBuilder(12, 6).apply {
            for (p in 0 until 2) {
                val yaw = p * (PI.toFloat() * 0.5f)
                addFoliageCard(
                    cx = 0f, cy = heightH * 0.48f, cz = 0f,
                    halfW = halfW * 1.05f, halfH = heightH * 0.50f,
                    yawRad = yaw, pitchRad = 0.12f,
                    packedMat = mat, aoBottom = 0.62f, aoTop = 0.98f,
                    windWeight = 0.32f, normalOutY = 0.95f
                )
            }
        }.build()

        return SceneryModelAsset(
            id = id,
            atlasGroup = SceneryAtlasGroup.TREES_AND_FLORA,
            halfX = halfW,
            halfZ = halfW,
            heightY = heightH,
            lod0 = lod0,
            lod1 = lod1,
            lod0MaxDist = 34f,
            lod1MaxDist = 66f,
            lod2MaxDist = 78f,
            maxDrawDist = 78f
        )
    }

    private fun buildRoadsideWeedAsset(): SceneryModelAsset {
        val mat = SceneryMatFlags.packMat(TreeAtlasLayers.LEAF_FERN_UNDERSTORY, SceneryMatFlags.ALPHA_CUTOUT)
        val lod0 = SceneryMeshBuilder(24, 12).apply {
            // 4 radiating arched fern/weed fronds around a shady rosette base
            for (p in 0 until 4) {
                val yaw = p * (PI.toFloat() * 0.5f) + 0.28f
                val rOff = 0.22f
                addFoliageCard(
                    cx = cos(yaw) * rOff,
                    cy = 0.28f,
                    cz = sin(yaw) * rOff,
                    halfW = 0.48f,
                    halfH = 0.34f,
                    yawRad = yaw,
                    pitchRad = 0.46f,
                    packedMat = mat,
                    aoBottom = 0.55f,
                    aoTop = 1.0f,
                    windWeight = 0.38f,
                    normalOutX = cos(yaw) * 0.32f,
                    normalOutY = 0.88f,
                    normalOutZ = sin(yaw) * 0.32f
                )
            }
        }.build()

        val lod1 = SceneryMeshBuilder(12, 6).apply {
            for (p in 0 until 2) {
                addFoliageCard(
                    cx = 0f, cy = 0.28f, cz = 0f,
                    halfW = 0.62f, halfH = 0.34f,
                    yawRad = p * (PI.toFloat() * 0.5f), pitchRad = 0.28f,
                    packedMat = mat, aoBottom = 0.60f, aoTop = 0.96f,
                    windWeight = 0.28f, normalOutY = 0.92f
                )
            }
        }.build()

        return SceneryModelAsset(
            id = MODEL_ROADSIDE_WEED,
            atlasGroup = SceneryAtlasGroup.TREES_AND_FLORA,
            halfX = 0.65f,
            halfZ = 0.65f,
            heightY = 0.56f,
            lod0 = lod0,
            lod1 = lod1,
            lod0MaxDist = 34f,
            lod1MaxDist = 64f,
            lod2MaxDist = 76f,
            maxDrawDist = 76f
        )
    }

    private fun buildLateriteStonesAsset(): SceneryModelAsset {
        val mat = SceneryMatFlags.packMat(TreeAtlasLayers.TEX_LATERITE_ROCK_MOSS, SceneryMatFlags.ROUGH_RELIEF)
        val lod0 = SceneryMeshBuilder(64, 96).apply {
            // 3 clustered weathered red-laterite boulders & cobbles embedded into the verge soil
            addEllipsoid(cx = 0.0f, cy = 0.10f, cz = 0.0f, rx = 0.34f, ry = 0.22f, rz = 0.27f, packedMat = mat, stacks = 3, slices = 5, aoBase = 0.62f)
            addEllipsoid(cx = 0.36f, cy = 0.06f, cz = 0.18f, rx = 0.21f, ry = 0.14f, rz = 0.18f, packedMat = mat, stacks = 3, slices = 5, aoBase = 0.64f)
            addEllipsoid(cx = -0.28f, cy = 0.05f, cz = -0.22f, rx = 0.18f, ry = 0.12f, rz = 0.16f, packedMat = mat, stacks = 2, slices = 4, aoBase = 0.66f)
        }.build()

        val lod1 = SceneryMeshBuilder(24, 32).apply {
            addEllipsoid(cx = 0.04f, cy = 0.09f, cz = 0.02f, rx = 0.42f, ry = 0.20f, rz = 0.32f, packedMat = mat, stacks = 2, slices = 4, aoBase = 0.65f)
        }.build()

        return SceneryModelAsset(
            id = MODEL_LATERITE_STONES,
            atlasGroup = SceneryAtlasGroup.TREES_AND_FLORA,
            halfX = 0.55f,
            halfZ = 0.48f,
            heightY = 0.32f,
            lod0 = lod0,
            lod1 = lod1,
            lod0MaxDist = 30f,
            lod1MaxDist = 58f,
            lod2MaxDist = 68f,
            maxDrawDist = 68f
        )
    }

    private fun buildFallenLeavesAsset(): SceneryModelAsset {
        val mat = SceneryMatFlags.packMat(TreeAtlasLayers.TEX_FALLEN_LITTER_FLOWERS, SceneryMatFlags.ALPHA_CUTOUT)
        val lod0 = SceneryMeshBuilder(12, 6).apply {
            // Two slightly tilted ground-hugging alpha-cutout litter mats (avoids z-fighting with terrain)
            val s = 0.72f
            addQuad(
                -s, 0.035f, -s, 0f, 0f, 0.82f, 0f,
                 s, 0.042f, -s, 1f, 0f, 0.86f, 0f,
                 s, 0.032f,  s, 1f, 1f, 0.84f, 0f,
                -s, 0.048f,  s, 0f, 1f, 0.88f, 0f,
                0f, 1f, 0f, mat
            )
            val s2 = 0.48f
            addQuad(
                -s2 + 0.35f, 0.055f, -s2 - 0.18f, 0f, 0f, 0.88f, 0f,
                 s2 + 0.35f, 0.048f, -s2 - 0.18f, 1f, 0f, 0.85f, 0f,
                 s2 + 0.35f, 0.060f,  s2 - 0.18f, 1f, 1f, 0.90f, 0f,
                -s2 + 0.35f, 0.052f,  s2 - 0.18f, 0f, 1f, 0.86f, 0f,
                0f, 1f, 0f, mat
            )
        }.build()

        val lod1 = SceneryMeshBuilder(6, 3).apply {
            val s = 0.78f
            addQuad(
                -s, 0.04f, -s, 0f, 0f, 0.84f, 0f,
                 s, 0.04f, -s, 1f, 0f, 0.84f, 0f,
                 s, 0.04f,  s, 1f, 1f, 0.84f, 0f,
                -s, 0.04f,  s, 0f, 1f, 0.84f, 0f,
                0f, 1f, 0f, mat
            )
        }.build()

        return SceneryModelAsset(
            id = MODEL_FALLEN_LEAVES,
            atlasGroup = SceneryAtlasGroup.TREES_AND_FLORA,
            halfX = 0.85f,
            halfZ = 0.85f,
            heightY = 0.07f,
            lod0 = lod0,
            lod1 = lod1,
            lod0MaxDist = 28f,
            lod1MaxDist = 56f,
            lod2MaxDist = 66f,
            maxDrawDist = 66f
        )
    }
}
