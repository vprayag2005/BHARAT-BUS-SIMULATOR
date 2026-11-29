package com.bharatbussim.game.scenery

import com.bharatbussim.game.model.CircleObstacleInput
import com.bharatbussim.game.model.ImpactMaterial
import com.bharatbussim.game.model.RoadFrame
import com.bharatbussim.game.model.ThrissurOsmRoad
import com.bharatbussim.game.scenery.buildings.BuildingAtlasLayers
import com.bharatbussim.game.scenery.signs.KeralaScenerySignBaker
import com.bharatbussim.game.scenery.signs.SignAtlasLayers
import com.bharatbussim.game.scenery.trees.TreeAtlasLayers
import com.bharatbussim.game.ui.KeralaMedianAndServiceBuilder
import com.bharatbussim.game.ui.Zone3Nh544SouthRenderer
import com.bharatbussim.game.ui.Zone5Nh66CoastalRenderer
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
 * Generates instanced multi-LOD median flora (7 species, < 1.2m shrub sightline except sparse small palms),
 * double-arm galvanized highway streetlamp poles (with working night emissives & junction box variant),
 * and bilingual IRC median signage + hazard chevron boards for all NH 544, NH 66 & 4-lane divided roads.
 */
internal object KeralaMedianPropsAndFloraBuilder {

    const val MODEL_OLEANDER = "median_flora_oleander"
    const val MODEL_BOUGAINVILLEA = "median_flora_bougainvillea"
    const val MODEL_IXORA = "median_flora_ixora"
    const val MODEL_HIBISCUS = "median_flora_hibiscus"
    const val MODEL_CROTON = "median_flora_croton"
    const val MODEL_TRIMMED_HEDGE = "median_flora_trimmed_hedge"
    const val MODEL_SMALL_PALM = "median_flora_small_palm"

    const val MODEL_STREETLAMP_DOUBLE_STD = "median_streetlamp_double_std"
    const val MODEL_STREETLAMP_DOUBLE_JBOX = "median_streetlamp_double_jbox"

    const val MODEL_MEDIAN_SIGN_KEEP_LEFT = "median_sign_keep_left"
    const val MODEL_MEDIAN_SIGN_SPEED_80 = "median_sign_speed_80"
    const val MODEL_MEDIAN_SIGN_UTURN = "median_sign_uturn"
    const val MODEL_MEDIAN_CHEVRON = "median_chevron_board"

    private val SHRUB_SPECIES = listOf(
        MODEL_BOUGAINVILLEA,
        MODEL_OLEANDER,
        MODEL_IXORA,
        MODEL_HIBISCUS,
        MODEL_CROTON,
        MODEL_TRIMMED_HEDGE
    )

    fun buildAllMedianModels(): Map<String, SceneryModelAsset> {
        val out = LinkedHashMap<String, SceneryModelAsset>(16)

        out[MODEL_OLEANDER] = buildMedianShrubAsset(
            id = MODEL_OLEANDER,
            leafLayer = TreeAtlasLayers.LAYER_FEATHERY_PINNATE,
            bloomLayer = TreeAtlasLayers.LAYER_RAIN_TREE_CANOPY,
            radius = 0.42f,
            height = 0.98f,
            bloomTopRatio = 0.52f
        )
        out[MODEL_BOUGAINVILLEA] = buildMedianShrubAsset(
            id = MODEL_BOUGAINVILLEA,
            leafLayer = TreeAtlasLayers.LAYER_FERN_SHRUB_GRASS,
            bloomLayer = TreeAtlasLayers.LAYER_MESUA_CRIMSON_FLUSH,
            radius = 0.56f,
            height = 0.86f,
            bloomTopRatio = 0.36f
        )
        out[MODEL_IXORA] = buildMedianShrubAsset(
            id = MODEL_IXORA,
            leafLayer = TreeAtlasLayers.LAYER_BROAD_GLOSSY_LEAF,
            bloomLayer = TreeAtlasLayers.LAYER_GULMOHAR_BLOOMS,
            radius = 0.44f,
            height = 0.70f,
            bloomTopRatio = 0.42f
        )
        out[MODEL_HIBISCUS] = buildMedianShrubAsset(
            id = MODEL_HIBISCUS,
            leafLayer = TreeAtlasLayers.LAYER_BROAD_GLOSSY_LEAF,
            bloomLayer = TreeAtlasLayers.LAYER_MESUA_CRIMSON_FLUSH,
            radius = 0.48f,
            height = 0.94f,
            bloomTopRatio = 0.48f
        )
        out[MODEL_CROTON] = buildMedianShrubAsset(
            id = MODEL_CROTON,
            leafLayer = TreeAtlasLayers.LAYER_GOLDEN_SHOWER_BLOOMS,
            bloomLayer = TreeAtlasLayers.LAYER_FLAME_ORANGE_BLOOMS,
            radius = 0.40f,
            height = 0.76f,
            bloomTopRatio = 0.30f
        )
        out[MODEL_TRIMMED_HEDGE] = buildTrimmedHedgeAsset()
        out[MODEL_SMALL_PALM] = buildSmallMedianPalmAsset()

        out[MODEL_STREETLAMP_DOUBLE_STD] = buildDoubleArmStreetlamp(withJunctionBox = false, id = MODEL_STREETLAMP_DOUBLE_STD)
        out[MODEL_STREETLAMP_DOUBLE_JBOX] = buildDoubleArmStreetlamp(withJunctionBox = true, id = MODEL_STREETLAMP_DOUBLE_JBOX)

        out[MODEL_MEDIAN_SIGN_KEEP_LEFT] = buildMedianSignBoard(MODEL_MEDIAN_SIGN_KEEP_LEFT, SignAtlasLayers.MEDIAN_SIGN_KEEP_LEFT, halfW = 0.42f, h = 1.95f)
        out[MODEL_MEDIAN_SIGN_SPEED_80] = buildMedianSignBoard(MODEL_MEDIAN_SIGN_SPEED_80, SignAtlasLayers.MEDIAN_SIGN_SPEED_80, halfW = 0.46f, h = 2.05f)
        out[MODEL_MEDIAN_SIGN_UTURN] = buildMedianSignBoard(MODEL_MEDIAN_SIGN_UTURN, SignAtlasLayers.MEDIAN_SIGN_UTURN_AHEAD, halfW = 0.46f, h = 2.05f)
        out[MODEL_MEDIAN_CHEVRON] = buildMedianSignBoard(MODEL_MEDIAN_CHEVRON, SignAtlasLayers.MEDIAN_SIGN_CHEVRON, halfW = 0.36f, h = 1.40f)

        return out
    }

    /**
     * Builds compact multi-LOD crossed floral & foliage card shrub (`<= 32` tris LOD0 -> `4` tris billboard).
     */
    private fun buildMedianShrubAsset(
        id: String,
        leafLayer: Int,
        bloomLayer: Int,
        radius: Float,
        height: Float,
        bloomTopRatio: Float
    ): SceneryModelAsset {
        val leafMat = SceneryMatFlags.packMat(leafLayer, SceneryMatFlags.ALPHA_CUTOUT)
        val bloomMat = SceneryMatFlags.packMat(bloomLayer, SceneryMatFlags.ALPHA_CUTOUT)
        val stemMat = SceneryMatFlags.packMat(TreeAtlasLayers.LAYER_BARK_MOSSY, SceneryMatFlags.ROUGH_RELIEF)

        fun emitFlowerCards(mb: SceneryMeshBuilder, planes: Int, addStem: Boolean) {
            if (addStem) {
                mb.addTexturedBox(-0.04f, -0.06f, -0.04f, 0.04f, height * 0.45f, 0.04f, stemMat)
            }
            for (k in 0 until planes) {
                val ang = (k.toFloat() / planes.toFloat()) * PI.toFloat()
                val c = cos(ang) * radius
                val s = sin(ang) * radius
                val nx = -sin(ang); val nz = cos(ang)
                // Double-sided lower/mid foliage card
                emitCrossedDoubleQuad(mb, -c, -0.04f, -s, c, height * 0.92f, s, nx, nz, leafMat, windTop = 0.32f)
                // Upper floral crown card tilted slightly outward for bloom fullness
                val rB = radius * 0.88f
                val cb = cos(ang + 0.35f) * rB
                val sb = sin(ang + 0.35f) * rB
                emitCrossedDoubleQuad(
                    mb,
                    -cb, height * bloomTopRatio, -sb,
                    cb, height, sb,
                    -sin(ang + 0.35f), cos(ang + 0.35f),
                    bloomMat, windTop = 0.45f
                )
            }
        }

        val mb0 = SceneryMeshBuilder(80, 64)
        emitFlowerCards(mb0, planes = 3, addStem = true)
        val lod0 = mb0.build()

        val mb1 = SceneryMeshBuilder(48, 36)
        emitFlowerCards(mb1, planes = 2, addStem = false)
        val lod1 = mb1.build()

        val mb2 = SceneryMeshBuilder(24, 16)
        emitCrossedDoubleQuad(mb2, -radius, -0.04f, 0f, radius, height, 0f, 0f, 1f, bloomMat, windTop = 0.25f)
        emitCrossedDoubleQuad(mb2, 0f, -0.04f, -radius, 0f, height, radius, 1f, 0f, leafMat, windTop = 0.25f)
        val lod2 = mb2.build()

        val mbB = SceneryMeshBuilder(16, 12)
        emitCrossedDoubleQuad(mbB, -radius, 0f, 0f, radius, height, 0f, 0f, 1f, bloomMat, windTop = 0f)
        val bb = mbB.build()

        return SceneryModelAsset(
            id = id,
            atlasGroup = SceneryAtlasGroup.TREES_AND_FLORA,
            halfX = radius,
            halfZ = radius,
            heightY = height,
            lod0 = lod0,
            lod1 = lod1,
            lod2 = lod2,
            billboard = bb,
            lod0MaxDist = 28f,
            lod1MaxDist = 72f,
            lod2MaxDist = 145f,
            maxDrawDist = 210f
        )
    }

    private fun buildTrimmedHedgeAsset(): SceneryModelAsset {
        val hedgeMat = SceneryMatFlags.packMat(TreeAtlasLayers.LAYER_BROAD_GLOSSY_LEAF, SceneryMatFlags.ROUGH_RELIEF)
        val mb0 = SceneryMeshBuilder(32, 24)
        mb0.addTexturedBox(-0.36f, -0.06f, -0.62f, 0.36f, 0.68f, 0.62f, hedgeMat, uScaleFront = 1.4f, vScaleFront = 0.8f, uScaleTop = 1.0f, vScaleTop = 1.4f)
        val lod0 = mb0.build()
        return SceneryModelAsset(
            id = MODEL_TRIMMED_HEDGE,
            atlasGroup = SceneryAtlasGroup.TREES_AND_FLORA,
            halfX = 0.38f,
            halfZ = 0.64f,
            heightY = 0.70f,
            lod0 = lod0,
            lod1 = lod0,
            lod2 = lod0,
            billboard = lod0,
            lod0MaxDist = 45f,
            lod1MaxDist = 110f,
            lod2MaxDist = 190f,
            maxDrawDist = 240f
        )
    }

    private fun buildSmallMedianPalmAsset(): SceneryModelAsset {
        val trunkMat = SceneryMatFlags.packMat(TreeAtlasLayers.LAYER_BARK_COCONUT_RINGED, SceneryMatFlags.ROUGH_RELIEF)
        val frondMat = SceneryMatFlags.packMat(TreeAtlasLayers.LAYER_COCONUT_FROND, SceneryMatFlags.ALPHA_CUTOUT)
        val mb0 = SceneryMeshBuilder(120, 96)
        mb0.addCurvedTube(
            floatArrayOf(0f, 0.04f, 0.02f),
            floatArrayOf(-0.08f, 0.85f, 1.72f),
            floatArrayOf(0f, 0.02f, 0.04f),
            floatArrayOf(0.11f, 0.08f, 0.06f),
            sides = 5, packedMat = trunkMat
        )
        // 5 arching feathery foxtail fronds radiating from Y=1.72m
        for (f in 0 until 5) {
            val a = (f.toFloat() / 5f) * 2f * PI.toFloat()
            val ex = cos(a) * 0.92f
            val ez = sin(a) * 0.92f
            emitCrossedDoubleQuad(
                mb0,
                0.02f, 1.56f, 0.04f,
                ex, 2.15f, ez,
                -sin(a), cos(a),
                frondMat, windTop = 0.40f
            )
        }
        val lod0 = mb0.build()

        val mb1 = SceneryMeshBuilder(48, 36)
        mb1.addTexturedBox(-0.08f, -0.06f, -0.08f, 0.08f, 1.70f, 0.08f, trunkMat)
        emitCrossedDoubleQuad(mb1, -0.88f, 1.50f, 0f, 0.88f, 2.15f, 0f, 0f, 1f, frondMat, windTop = 0.25f)
        emitCrossedDoubleQuad(mb1, 0f, 1.50f, -0.88f, 0f, 2.15f, 0.88f, 1f, 0f, frondMat, windTop = 0.25f)
        val lod1 = mb1.build()

        val mb2 = SceneryMeshBuilder(16, 12)
        val impMat = SceneryMatFlags.packMat(TreeAtlasLayers.LAYER_IMPOSTOR_PALM, SceneryMatFlags.ALPHA_CUTOUT)
        emitCrossedDoubleQuad(mb2, -0.85f, 0f, 0f, 0.85f, 2.18f, 0f, 0f, 1f, impMat, windTop = 0f)
        val lod2 = mb2.build()

        return SceneryModelAsset(
            id = MODEL_SMALL_PALM,
            atlasGroup = SceneryAtlasGroup.TREES_AND_FLORA,
            halfX = 0.92f,
            halfZ = 0.92f,
            heightY = 2.20f,
            lod0 = lod0,
            lod1 = lod1,
            lod2 = lod2,
            billboard = lod2,
            lod0MaxDist = 42f,
            lod1MaxDist = 110f,
            lod2MaxDist = 210f,
            maxDrawDist = 290f
        )
    }

    private fun buildDoubleArmStreetlamp(withJunctionBox: Boolean, id: String): SceneryModelAsset {
        val poleMat = SceneryMatFlags.packMat(BuildingAtlasLayers.METAL_RUSTED_IRON_POLE, SceneryMatFlags.GLOSSY_METAL)
        val baseMat = SceneryMatFlags.packMat(BuildingAtlasLayers.WALL_EXPOSED_CONCRETE_GREY, SceneryMatFlags.ROUGH_RELIEF)
        val lampMat = SceneryMatFlags.packMat(BuildingAtlasLayers.GOODS_FLOWER_GARLANDS_UMBRELLA, SceneryMatFlags.EMISSIVE_SIGN)

        val mb0 = SceneryMeshBuilder(128, 104)
        // Concrete flange base sunk 12cm cleanly into median soil/concrete
        mb0.addTexturedBox(-0.18f, -0.12f, -0.18f, 0.18f, 0.34f, 0.18f, baseMat)
        // Central galvanized octagonal tapered mast (0.34m .. 7.35m)
        mb0.addCurvedTube(
            floatArrayOf(0f, 0f, 0f),
            floatArrayOf(0.32f, 4.2f, 7.35f),
            floatArrayOf(0f, 0f, 0f),
            floatArrayOf(0.105f, 0.075f, 0.055f),
            sides = 5, packedMat = poleMat
        )
        // Optional feeder/junction cabinet mounted on lower mast
        if (withJunctionBox) {
            mb0.addTexturedBox(-0.17f, 0.65f, -0.15f, 0.17f, 1.24f, 0.15f, baseMat)
        }
        // Double arched outreach arms reaching Left (-X) and Right (+X) carriageways!
        for (dir in floatArrayOf(-1f, 1f)) {
            mb0.addCurvedTube(
                floatArrayOf(0f, dir * 0.72f, dir * 1.48f, dir * 1.92f),
                floatArrayOf(6.65f, 7.22f, 7.48f, 7.42f),
                floatArrayOf(0f, 0f, 0f, 0f),
                floatArrayOf(0.045f, 0.040f, 0.036f, 0.032f),
                sides = 4, packedMat = poleMat
            )
            // Cobra-head LED luminaire shell + warm downward night-emissive diffuser
            val hx0 = if (dir < 0f) dir * 2.15f else dir * 1.68f
            val hx1 = if (dir < 0f) dir * 1.68f else dir * 2.15f
            mb0.addTexturedBox(hx0, 7.34f, -0.16f, hx1, 7.48f, 0.16f, poleMat)
            mb0.addTexturedBox(hx0 + 0.04f, 7.29f, -0.12f, hx1 - 0.04f, 7.35f, 0.12f, lampMat)
        }
        val lod0 = mb0.build()

        // Lean LOD1 (>85m): single vertical shaft + twin crossbar + emissive LED pads
        val mb1 = SceneryMeshBuilder(48, 36)
        mb1.addTexturedBox(-0.07f, -0.10f, -0.07f, 0.07f, 7.42f, 0.07f, poleMat)
        mb1.addTexturedBox(-2.05f, 7.36f, -0.10f, 2.05f, 7.48f, 0.10f, poleMat)
        mb1.addTexturedBox(-2.02f, 7.30f, -0.09f, -1.66f, 7.36f, 0.09f, lampMat)
        mb1.addTexturedBox(1.66f, 7.30f, -0.09f, 2.02f, 7.36f, 0.09f, lampMat)
        val lod1 = mb1.build()

        return SceneryModelAsset(
            id = id,
            atlasGroup = SceneryAtlasGroup.BUILDINGS_AND_PROPS,
            halfX = 2.16f,
            halfZ = 0.22f,
            heightY = 7.52f,
            lod0 = lod0,
            lod1 = lod1,
            lod2 = lod1,
            lod0MaxDist = 85f,
            lod1MaxDist = 195f,
            lod2MaxDist = 260f,
            maxDrawDist = 285f
        )
    }

    private fun buildMedianSignBoard(id: String, signLayer: Int, halfW: Float, h: Float): SceneryModelAsset {
        val boardMat = SceneryMatFlags.packMat(signLayer, SceneryMatFlags.EMISSIVE_SIGN)
        val mb = SceneryMeshBuilder(32, 24)
        // Dark lower post + reflective/illuminated signboard at top (double-sided)
        mb.addTexturedBox(-0.04f, -0.08f, -0.04f, 0.04f, h - 0.55f, 0.04f, boardMat, uScaleFront = 0.05f, vScaleFront = 0.05f)
        mb.addTexturedBox(-halfW, h - 0.58f, -0.045f, halfW, h, 0.045f, boardMat)
        val lod0 = mb.build()
        return SceneryModelAsset(
            id = id,
            atlasGroup = SceneryAtlasGroup.SIGNS_AND_POSTERS,
            halfX = halfW + 0.05f,
            halfZ = 0.08f,
            heightY = h,
            lod0 = lod0,
            lod1 = lod0,
            lod0MaxDist = 110f,
            lod1MaxDist = 210f,
            maxDrawDist = 235f
        )
    }

    private fun emitCrossedDoubleQuad(
        mb: SceneryMeshBuilder,
        x0: Float, y0: Float, z0: Float,
        x1: Float, y1: Float, z1: Float,
        nx: Float, nz: Float,
        mat: Float,
        windTop: Float
    ) {
        val aoB = SceneryMatFlags.packAoWind(0.70f, 0f)
        val aoT = SceneryMatFlags.packAoWind(1.00f, windTop)
        val v0 = mb.addVertex(x0, y0, z0, nx, 0.1f, nz, 0f, 1f, mat, aoB)
        val v1 = mb.addVertex(x1, y0, z1, nx, 0.1f, nz, 1f, 1f, mat, aoB)
        val v2 = mb.addVertex(x1, y1, z1, nx, 0.1f, nz, 1f, 0f, mat, aoT)
        val v3 = mb.addVertex(x0, y1, z0, nx, 0.1f, nz, 0f, 0f, mat, aoT)
        mb.addTriangle(v0, v1, v2)
        mb.addTriangle(v0, v2, v3)
        val b0 = mb.addVertex(x1, y0, z1, -nx, 0.1f, -nz, 1f, 1f, mat, aoB)
        val b1 = mb.addVertex(x0, y0, z0, -nx, 0.1f, -nz, 0f, 1f, mat, aoB)
        val b2 = mb.addVertex(x0, y1, z0, -nx, 0.1f, -nz, 0f, 0f, mat, aoT)
        val b3 = mb.addVertex(x1, y1, z1, -nx, 0.1f, -nz, 1f, 0f, mat, aoT)
        mb.addTriangle(b0, b1, b2)
        mb.addTriangle(b0, b2, b3)
    }

    /**
     * Deterministically generates median shrubs, sparse small palms, double-arm streetlamps,
     * U-turn/Keep-Left/Speed-80 signs, and opening chevron boards along all divided highways!
     */
    fun buildMedianInstancesAndColliders(
        roads: List<ThrissurOsmRoad>,
        assets: Map<String, SceneryModelAsset>
    ): Pair<List<SceneryInstance>, List<CircleObstacleInput>> {
        val instances = ArrayList<SceneryInstance>(4096)
        val colliders = ArrayList<CircleObstacleInput>(1024)
        val plans = KeralaMedianAndServiceBuilder.ensurePlans(roads)

        for (road in roads) {
            if (!road.divided || road.frames.size < 8) continue
            val plan = plans[road.id] ?: continue
            val frames = road.frames
            val totalLen = frames.last().cumulativeDist
            if (totalLen < 50f) continue

            // Seeded RNG per road so shrubs/lamps are deterministic and varied per stretch
            var seed = road.id.hashCode().toLong() * 6364136223846793005L + 17L
            fun nextRand(): Float {
                seed = seed * 6364136223846793005L + 1442695040888963407L
                return ((seed ushr 40).toInt() and 0xFFFFFF) / 16777216f
            }

            // 1. Place double-arm galvanized highway streetlamps first so we record exact pole positions
            val placedPoleDists = ArrayList<Float>(128)
            if (road.roadClass == "A") {
                var lampDist = 48f
                var poleCounter = 0
                while (lampDist < totalLen - 40f) {
                    val fIdx = sampleFrameIdxAtDist(frames, lampDist)
                    val f = frames[fIdx]
                    val nextF = frames[(fIdx + 1).coerceAtMost(frames.size - 1)]
                    val turnDot = f.tangent.dotXZ(nextF.tangent).coerceIn(-1f, 1f)
                    val inToll = isInTollArea(road.id, f.pos.z)
                    val style = plan.styleAt(road, f, turnDot, inToll)

                    val eligibleForPole = style == KeralaMedianAndServiceBuilder.MedianStyle.PLANTED_RAISED ||
                        style == KeralaMedianAndServiceBuilder.MedianStyle.NEW_JERSEY ||
                        style == KeralaMedianAndServiceBuilder.MedianStyle.W_BEAM
                    if (eligibleForPole && f.pos.y <= 0.45f && !f.centerCovered) {
                        val poleBaseY = when (style) {
                            KeralaMedianAndServiceBuilder.MedianStyle.NEW_JERSEY -> f.pos.y + 0.80f
                            KeralaMedianAndServiceBuilder.MedianStyle.PLANTED_RAISED -> f.pos.y + 0.18f
                            else -> f.pos.y + 0.02f
                        }
                        val hasJBox = (poleCounter % 3) == 1
                        val modelId = if (hasJBox) MODEL_STREETLAMP_DOUBLE_JBOX else MODEL_STREETLAMP_DOUBLE_STD
                        if (modelId in assets) {
                            val yaw = atan2(f.tangent.x, f.tangent.z)
                            instances.add(
                                SceneryInstance(
                                    modelId = modelId,
                                    cx = f.pos.x,
                                    baseY = poleBaseY,
                                    cz = f.pos.z,
                                    yawRad = yaw,
                                    scale = 1.0f,
                                    tintR = 0.96f,
                                    tintG = 0.97f,
                                    tintB = 1.00f
                                )
                            )
                            colliders.add(
                                CircleObstacleInput(
                                    cx = f.pos.x,
                                    cz = f.pos.z,
                                    radius = 0.16f,
                                    material = ImpactMaterial.METAL_SIGN_POLE,
                                    label = "Median Streetlamp Pole"
                                )
                            )
                            placedPoleDists.add(f.cumulativeDist)
                            poleCounter++
                        }
                    }
                    lampDist += 38.0f
                }
            }

            // 2. Irregular clumps of median flora on PLANTED_RAISED stretches (strictly >= 2.6m clear of poles!)
            var dist = 28f
            var shrubIdx = 0
            while (dist < totalLen - 28f) {
                val fIdx = sampleFrameIdxAtDist(frames, dist)
                val f = frames[fIdx]
                val nextF = frames[(fIdx + 1).coerceAtMost(frames.size - 1)]
                val turnDot = f.tangent.dotXZ(nextF.tangent).coerceIn(-1f, 1f)
                val inToll = isInTollArea(road.id, f.pos.z)
                val style = plan.styleAt(road, f, turnDot, inToll)

                if (style == KeralaMedianAndServiceBuilder.MedianStyle.PLANTED_RAISED &&
                    f.pos.y <= 0.40f &&
                    f.medianHalfWidthM >= 0.78f &&
                    !f.centerCovered
                ) {
                    val nearLampPole = placedPoleDists.any { abs(f.cumulativeDist - it) < 2.6f }
                    val nearMedianSign = ((road.roadClass == "A" && abs(((f.cumulativeDist - 160f) % 820f + 820f) % 820f) < 2.4f)) ||
                        plan.openings.any { abs(f.cumulativeDist - (it.startDistM - 55f)) < 2.4f || abs(f.cumulativeDist - (it.endDistM + 55f)) < 2.4f }

                    // ~22% organic bare soil / dry grass gap between irregular shrub clumps
                    val sectorKind = (floor(dist / 95f).toInt() + abs(road.id.hashCode())) % SHRUB_SPECIES.size
                    val clumpSkip = nearLampPole || nearMedianSign || (shrubIdx % 5 == 0) || nextRand() < 0.18f
                    if (!clumpSkip) {
                        val baseTopY = f.pos.y + 0.20f
                        val isPalmHere = (shrubIdx % 9 == 4) && f.medianHalfWidthM >= 1.15f && road.roadClass == "A"
                        val modelId = if (isPalmHere) {
                            MODEL_SMALL_PALM
                        } else if (nextRand() < 0.72f) {
                            SHRUB_SPECIES[sectorKind]
                        } else {
                            SHRUB_SPECIES[(sectorKind + 1 + (shrubIdx % 3)) % SHRUB_SPECIES.size]
                        }

                        if (modelId in assets) {
                            val asset = assets.getValue(modelId)
                            val maxLatJitter = max(0.05f, f.medianHalfWidthM - asset.halfX - 0.22f)
                            val latOff = (nextRand() * 2f - 1f) * maxLatJitter * 0.65f
                            val scale = if (isPalmHere) {
                                0.85f + nextRand() * 0.28f
                            } else {
                                val rawScale = 0.82f + nextRand() * 0.34f
                                min(rawScale, 1.10f / asset.heightY.coerceAtLeast(0.4f))
                            }
                            val yaw = if (modelId == MODEL_TRIMMED_HEDGE) {
                                atan2(f.tangent.x, f.tangent.z)
                            } else {
                                nextRand() * (2f * PI.toFloat())
                            }
                            val tint = 0.86f + nextRand() * 0.24f
                            instances.add(
                                SceneryInstance(
                                    modelId = modelId,
                                    cx = f.pos.x + f.right.x * latOff,
                                    baseY = baseTopY,
                                    cz = f.pos.z + f.right.z * latOff,
                                    yawRad = yaw,
                                    scale = scale,
                                    tintR = tint,
                                    tintG = tint * (0.94f + nextRand() * 0.12f),
                                    tintB = tint * 0.92f
                                )
                            )
                        }
                    }
                    shrubIdx++
                    dist += 5.5f + nextRand() * 4.5f
                } else {
                    dist += 8.0f
                }
            }

            // 3. Median signage: Chevron hazard boards at bullnose ends, "U-Turn Ahead" upstream, "Keep Left" & Speed 80
            for (op in plan.openings) {
                for (edgeDist in floatArrayOf(op.startDistM - 0.6f, op.endDistM + 0.6f)) {
                    val fIdx = sampleFrameIdxAtDist(frames, edgeDist.coerceIn(5f, totalLen - 5f))
                    val f = frames[fIdx]
                    if (f.pos.y > 0.35f || f.centerCovered) continue
                    val yaw = atan2(f.tangent.x, f.tangent.z) + if (edgeDist > op.centerDistM) PI.toFloat() else 0f
                    if (MODEL_MEDIAN_CHEVRON in assets) {
                        instances.add(
                            SceneryInstance(
                                modelId = MODEL_MEDIAN_CHEVRON,
                                cx = f.pos.x,
                                baseY = f.pos.y + 0.18f,
                                cz = f.pos.z,
                                yawRad = yaw,
                                scale = 1.0f
                            )
                        )
                    }
                }
                if (!op.isPedestrianRefuge) {
                    for (signDist in floatArrayOf(op.startDistM - 55f, op.endDistM + 55f)) {
                        if (signDist !in 30f..(totalLen - 30f)) continue
                        val f = frames[sampleFrameIdxAtDist(frames, signDist)]
                        if (f.pos.y > 0.35f || f.centerCovered) continue
                        val yaw = atan2(f.tangent.x, f.tangent.z) + if (signDist < op.centerDistM) PI.toFloat() else 0f
                        if (MODEL_MEDIAN_SIGN_UTURN in assets) {
                            instances.add(
                                SceneryInstance(
                                    modelId = MODEL_MEDIAN_SIGN_UTURN,
                                    cx = f.pos.x,
                                    baseY = f.pos.y + 0.18f,
                                    cz = f.pos.z,
                                    yawRad = yaw,
                                    scale = 1.0f
                                )
                            )
                        }
                    }
                }
            }

            if (road.roadClass == "A") {
                var signDist = 160f
                var toggle = 0
                while (signDist < totalLen - 160f) {
                    val f = frames[sampleFrameIdxAtDist(frames, signDist)]
                    if (f.pos.y <= 0.35f && !f.centerCovered && !isInTollArea(road.id, f.pos.z) && plan.findOpeningAt(signDist) == null) {
                        val modelId = if ((toggle and 1) == 0) MODEL_MEDIAN_SIGN_SPEED_80 else MODEL_MEDIAN_SIGN_KEEP_LEFT
                        if (modelId in assets) {
                            instances.add(
                                SceneryInstance(
                                    modelId = modelId,
                                    cx = f.pos.x,
                                    baseY = f.pos.y + 0.18f,
                                    cz = f.pos.z,
                                    yawRad = atan2(f.tangent.x, f.tangent.z),
                                    scale = 1.0f
                                )
                            )
                        }
                        toggle++
                    }
                    signDist += 820f
                }
            }
        }

        return instances to colliders
    }

    private fun sampleFrameIdxAtDist(frames: List<RoadFrame>, targetDist: Float): Int {
        var lo = 0
        var hi = frames.size - 1
        while (lo < hi) {
            val mid = (lo + hi) ushr 1
            if (frames[mid].cumulativeDist < targetDist) lo = mid + 1 else hi = mid
        }
        return lo
    }

    private fun isInTollArea(roadId: String, pz: Float): Boolean {
        if ((roadId == "ROAD_NH544_MANNUTHY_TO_PALIYEKKARA" || roadId == "ROAD_NH544_PALIYEKKARA_TO_CHALAKUDY") &&
            pz in (Zone3Nh544SouthRenderer.TOLL_FLARE_SOUTH_END_Z - 15f)..(Zone3Nh544SouthRenderer.TOLL_FLARE_NORTH_START_Z + 15f)
        ) return true
        if (roadId == "ROAD_NH66_CHAVAKKAD_TO_TRIPRAYAR" &&
            pz in (Zone5Nh66CoastalRenderer.NATTIKA_FLARE_SOUTH_END_Z - 15f)..(Zone5Nh66CoastalRenderer.NATTIKA_FLARE_NORTH_START_Z + 15f)
        ) return true
        return false
    }
}
