package com.bharatbussim.game.scenery.buildings

import com.bharatbussim.game.model.CircleObstacleInput
import com.bharatbussim.game.model.ImpactMaterial
import com.bharatbussim.game.model.ObbObstacleInput
import com.bharatbussim.game.model.ThrissurOsmRoad
import com.bharatbussim.game.scenery.DeterministicRng
import com.bharatbussim.game.scenery.KeralaGroundHeightSampler
import com.bharatbussim.game.scenery.SceneryAtlasGroup
import com.bharatbussim.game.scenery.SceneryInstance
import com.bharatbussim.game.scenery.SceneryMatFlags
import com.bharatbussim.game.scenery.SceneryMeshBuilder
import com.bharatbussim.game.scenery.SceneryModelAsset
import com.bharatbussim.game.scenery.signs.KeralaScenerySignBaker
import com.bharatbussim.game.scenery.signs.SignAtlasLayers
import com.bharatbussim.game.scenery.trees.KeralaTreeMeshGenerator
import com.bharatbussim.game.scenery.trees.KeralaTreeSpeciesCatalog
import com.bharatbussim.game.ui.Zone2Nh544KuthiranRenderer
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.sin

/**
 * Zone 2 Curated Photorealistic Static-Merged Architectural & Hill-Corridor Kit (GLES 3.0):
 *  - Mannuthy 4-Way Interchange: landscaped granite/laterite quadrant islands, 25m high-mast
 *    floodlight pylon, directional signage, and authentic Mannuthy frontage (Kerala Agricultural
 *    University gateway, Mannuthy Multi-Speciality Hospital, plant nurseries, highway tyre bays).
 *  - Mannuthy -> Kuthiran Forested Hill Corridor: sculpted blasted-granite rock cuttings,
 *    Kerala red-ochre laterite earth slopes, hillside granite masonry retaining walls seamlessly
 *    blending both West & East Kuthiran Twin Tunnel portals into Kuthiran Mala, mountain stream
 *    culverts, dense Western Ghats rubber/teak/bamboo/wild forest Blanketing both road edges and
 *    the Kuthiran mountain slopes, bilingual tunnel caution & wildlife signs, and sparse hill tea stalls.
 *  - Preserves Kuthiran Twin Tunnels & Pattikkad Fuel Station (1675, 1080) with zero road intrusion.
 */
internal object KeralaZone2KitBuilder {

    const val MODEL_MANNUTHY_ISLAND = "z2_mannuthy_interchange_island"
    const val MODEL_MANNUTHY_HIGHMAST = "z2_mannuthy_highmast"
    const val MODEL_MANNUTHY_KAU_GATEWAY = "z2_mannuthy_kau_gateway"
    const val MODEL_MANNUTHY_HOSPITAL = "z2_mannuthy_hospital"
    const val MODEL_MANNUTHY_NURSERY = "z2_mannuthy_nursery_shed"
    const val MODEL_MANNUTHY_TYRE_BAY = "z2_mannuthy_tyre_bay"
    const val MODEL_KUTHIRAN_ROCK_CUT = "z2_kuthiran_rock_cutting"
    const val MODEL_KUTHIRAN_LATERITE_SLOPE = "z2_kuthiran_laterite_slope"
    const val MODEL_KUTHIRAN_RETAINING_WALL = "z2_kuthiran_retaining_wall"
    const val MODEL_KUTHIRAN_TEA_STALL = "z2_kuthiran_forest_tea_stall"
    const val MODEL_KUTHIRAN_STREAM_CULVERT = "z2_kuthiran_stream_culvert"
    const val MODEL_KUTHIRAN_BOULDER = "z2_kuthiran_granite_boulder"

    // Preserved Pattikkad Fuel Station center (ThrissurFuelStationSystem.kt)
    private const val PATTIKKAD_FUEL_X = 1675.0f
    private const val PATTIKKAD_FUEL_Z = 1080.0f

    fun buildAllZone2Models(): Map<String, SceneryModelAsset> {
        val out = LinkedHashMap<String, SceneryModelAsset>(16)
        out[MODEL_MANNUTHY_ISLAND] = buildMannuthyIsland()
        out[MODEL_MANNUTHY_HIGHMAST] = buildMannuthyHighmast()
        out[MODEL_MANNUTHY_KAU_GATEWAY] = buildMannuthyKauGateway()
        out[MODEL_MANNUTHY_HOSPITAL] = buildMannuthyHospital()
        out[MODEL_MANNUTHY_NURSERY] = buildMannuthyNursery()
        out[MODEL_MANNUTHY_TYRE_BAY] = buildMannuthyTyreBay()
        out[MODEL_KUTHIRAN_ROCK_CUT] = buildKuthiranRockCutting()
        out[MODEL_KUTHIRAN_LATERITE_SLOPE] = buildKuthiranLateriteSlope()
        out[MODEL_KUTHIRAN_RETAINING_WALL] = buildKuthiranRetainingWall()
        out[MODEL_KUTHIRAN_TEA_STALL] = buildKuthiranTeaStall()
        out[MODEL_KUTHIRAN_STREAM_CULVERT] = buildKuthiranStreamCulvert()
        out[MODEL_KUTHIRAN_BOULDER] = buildKuthiranGraniteBoulder()
        return out
    }

    fun appendZone2Placements(
        roads: List<ThrissurOsmRoad>,
        outInstances: MutableList<SceneryInstance>,
        outObbs: MutableList<ObbObstacleInput>,
        outCircles: MutableList<CircleObstacleInput>,
        isRoadClear: (Float, Float, Float) -> Boolean,
        registerOcc: (Float, Float, Float, Boolean) -> Unit
    ) {
        val rng = DeterministicRng(20260544L)
        fun isClearOfFuel(x: Float, z: Float, extraR: Float = 44f): Boolean =
            hypot(x - PATTIKKAD_FUEL_X, z - PATTIKKAD_FUEL_Z) > extraR

        fun addSolidObb(cx: Float, cz: Float, halfX: Float, halfZ: Float, yaw: Float, label: String) {
            outObbs.add(
                ObbObstacleInput(
                    cx = cx, cz = cz,
                    cosYaw = cos(yaw), sinYaw = sin(yaw),
                    halfX = halfX, halfZ = halfZ,
                    material = ImpactMaterial.CONCRETE_BUILDING,
                    label = label
                )
            )
            registerOcc(cx, cz, hypot(halfX, halfZ) * 0.85f + 1.5f, true)
        }

        // =====================================================================
        // 1. MANNUTHY 4-WAY INTERCHANGE: QUADRANT ISLANDS, 25m HIGH-MAST & FRONTAGE
        // =====================================================================
        // NW Quadrant High-Mast Floodlight Pylon (1012, 238) + Kerbed Island
        if (isRoadClear(1012.0f, 238.0f, 5.0f)) {
            val hmY = KeralaGroundHeightSampler.sampleGroundY(1012.0f, 238.0f)
            outInstances.add(SceneryInstance(MODEL_MANNUTHY_ISLAND, 1012.0f, hmY, 238.0f, 0.25f, 1.15f))
            outInstances.add(SceneryInstance(MODEL_MANNUTHY_HIGHMAST, 1012.0f, hmY, 238.0f, 0.0f, 1.0f))
            outCircles.add(CircleObstacleInput(1012.0f, 238.0f, 2.4f, ImpactMaterial.METAL_SIGN_POLE, "Mannuthy High-Mast"))
            registerOcc(1012.0f, 238.0f, 5.5f, true)
        }
        // NE, SW, SE Landscaped Quadrant Islands + ornamental palms/flowering trees
        val quadIslands = listOf(
            Triple(1088.0f, 258.0f, -0.35f),
            Triple(1008.0f, 146.0f, 0.45f),
            Triple(1096.0f, 150.0f, -0.25f)
        )
        for ((idx, q) in quadIslands.withIndex()) {
            val (qx, qz, qyaw) = q
            if (isRoadClear(qx, qz, 4.2f)) {
                val qy = KeralaGroundHeightSampler.sampleGroundY(qx, qz)
                outInstances.add(SceneryInstance(MODEL_MANNUTHY_ISLAND, qx, qy, qz, qyaw, 1.0f))
                val species = when (idx) {
                    0 -> "gulmohar"
                    1 -> "golden_shower"
                    else -> "coconut_palm"
                }
                // Plant root flare cleanly inside the 0.92m raised planter soil bed
                outInstances.add(
                    SceneryInstance(
                        KeralaTreeSpeciesCatalog.modelId(species, idx % 4),
                        qx, qy + 0.72f, qz, qyaw + 0.5f, 0.92f
                    )
                )
                outCircles.add(CircleObstacleInput(qx, qz, 1.2f, ImpactMaterial.TREE_WOOD, "Mannuthy Island Tree"))
                registerOcc(qx, qz, 4.8f, true)
            }
        }

        // Mannuthy 4-Way Town Frontage Landmarks (KAU Gateway, Hospital, Plant Nurseries, Highway Tyre Bays)
        val nhEast = roads.find { it.id == "ROAD_NH544_MANNUTHY_TO_KUTHIRAN" }
        val nhSouth = roads.find { it.id == "ROAD_NH544_MANNUTHY_TO_PALIYEKKARA" }
        val peechiRd = roads.find { it.id == "ROAD_MANNUTHY_TO_PEECHI_DAM" }
        val swarajMannuthy = roads.find { it.id == "ROAD_SWARAJ_TO_MANNUTHY" }

        fun placeAlongRoad(
            road: ThrissurOsmRoad?,
            targetDist: Float,
            sideSign: Float,
            lateralExtra: Float,
            modelId: String,
            halfX: Float,
            halfZ: Float,
            scale: Float,
            label: String,
            signLayer: Int = -1,
            signHeightY: Float = 4.2f
        ) {
            val r = road ?: return
            val f = r.frames.minByOrNull { abs(it.cumulativeDist - targetDist) } ?: return
            val svcPad = com.bharatbussim.game.ui.KeralaMedianAndServiceBuilder.serviceRoadSideExtentM(r, f, sideSign)
            val off = f.halfWidthM + svcPad + lateralExtra + halfZ
            val px = f.pos.x + f.right.x * sideSign * off
            val pz = f.pos.z + f.right.z * sideSign * off
            if (!isRoadClear(px, pz, maxOf(halfX, halfZ) * 0.65f + 1.8f)) return
            if (!isClearOfFuel(px, pz, 46f)) return
            val faceX = -f.right.x * sideSign
            val faceZ = -f.right.z * sideSign
            val yaw = atan2(faceX, -faceZ)
            val frontIsPlusZ = modelId == MODEL_MANNUTHY_HOSPITAL ||
                modelId == MODEL_MANNUTHY_NURSERY ||
                modelId == MODEL_MANNUTHY_TYRE_BAY ||
                modelId == MODEL_KUTHIRAN_TEA_STALL
            val bldgYaw = if (frontIsPlusZ) yaw + PI.toFloat() else yaw
            val frontExtent = when (modelId) {
                MODEL_MANNUTHY_HOSPITAL -> 7.4f
                MODEL_MANNUTHY_NURSERY -> 4.1f
                MODEL_MANNUTHY_TYRE_BAY -> 4.65f
                MODEL_KUTHIRAN_TEA_STALL -> 2.95f
                else -> halfZ
            }
            val baseY = KeralaGroundHeightSampler.sampleBuildingBaseY(px, pz, halfX * scale, frontExtent * scale, bldgYaw)
            outInstances.add(SceneryInstance(modelId, px, baseY, pz, bldgYaw, scale))
            addSolidObb(px, pz, halfX * scale, frontExtent * scale, bldgYaw, label)
            if (signLayer >= 0) {
                val signModel = when (signLayer) {
                    SignAtlasLayers.Z2_SIGN_MANNUTHY_AGRI_UNIV,
                    SignAtlasLayers.Z2_SIGN_KUTHIRAN_TUNNEL_CAUTION,
                    SignAtlasLayers.Z2_SIGN_KUTHIRAN_FOREST_GHAT ->
                        KeralaScenerySignBaker.freestandingBoardModelId(signLayer)
                    else -> KeralaScenerySignBaker.streetFasciaModelId(signLayer)
                }
                val isBoard = signModel.startsWith("sign_board_")
                val (mountDepth, mountY) = when (modelId) {
                    MODEL_MANNUTHY_HOSPITAL -> 7.265f to 3.56f
                    MODEL_MANNUTHY_NURSERY -> 3.865f to 2.83f
                    MODEL_MANNUTHY_TYRE_BAY -> 4.465f to 3.72f
                    MODEL_KUTHIRAN_TEA_STALL -> 2.385f to 1.99f
                    else -> (frontExtent + 0.34f) to signHeightY
                }
                val sx = px + faceX * mountDepth * scale
                val sz = pz + faceZ * mountDepth * scale
                val sy = if (isBoard) KeralaGroundHeightSampler.samplePropBaseY(sx, sz) else baseY + mountY * scale
                val widthScale = if (isBoard) 1f else (halfX * 0.23f).coerceAtMost(1.12f)
                val panelScale = if (isBoard) 1f else scale
                outInstances.add(SceneryInstance(
                    signModel, sx, sy, sz, yaw, panelScale,
                    halfX = 3.1f * widthScale * panelScale, staticWidthScale = widthScale
                ))
            }
        }

        // Kerala Agricultural University (KAU) Mannuthy Gateway & Agri Frontage on East / Peechi approach & NH 544 North
        placeAlongRoad(
            peechiRd, 95f, -1f, 5.5f, MODEL_MANNUTHY_KAU_GATEWAY, 6.2f, 2.8f, 1.0f,
            "KAU Mannuthy Gateway", SignAtlasLayers.Z2_SIGN_MANNUTHY_AGRI_UNIV, 0.0f
        )
        // Mannuthy Multi-Speciality Hospital on West Swaraj->Mannuthy approach
        placeAlongRoad(
            swarajMannuthy, (swarajMannuthy?.frames?.lastOrNull()?.cumulativeDist ?: 1050f) - 115f,
            1f, 6.2f, MODEL_MANNUTHY_HOSPITAL, 8.8f, 5.6f, 1.0f,
            "Mannuthy Speciality Hospital", SignAtlasLayers.Z2_SIGN_MANNUTHY_HOSPITAL, 4.6f
        )
        // Iconic Mannuthy Plant Nurseries lining both NH 544 approaches & Peechi Road
        placeAlongRoad(nhEast, 118f, 1f, 5.2f, MODEL_MANNUTHY_NURSERY, 6.0f, 4.2f, 1.0f, "Mannuthy Nursery East", SignAtlasLayers.SHOP_MANNUTHY_NURSERY, 3.3f)
        placeAlongRoad(nhEast, 152f, -1f, 5.2f, MODEL_MANNUTHY_NURSERY, 6.0f, 4.2f, 1.0f, "Mannuthy Nursery West", SignAtlasLayers.SHOP_MANNUTHY_NURSERY, 3.3f)
        placeAlongRoad(peechiRd, 148f, 1f, 4.8f, MODEL_MANNUTHY_NURSERY, 6.0f, 4.2f, 0.96f, "Mannuthy Agri Nursery", SignAtlasLayers.SHOP_MANNUTHY_NURSERY, 3.2f)
        placeAlongRoad(nhSouth, 112f, 1f, 5.4f, MODEL_MANNUTHY_NURSERY, 6.0f, 4.2f, 1.0f, "Mannuthy Bypass Nursery", SignAtlasLayers.SHOP_MANNUTHY_NURSERY, 3.3f)
        // Mannuthy Highway Tyre & Wheel Alignment Bays (heavy bus/truck corridor identity!)
        placeAlongRoad(nhSouth, 146f, -1f, 5.6f, MODEL_MANNUTHY_TYRE_BAY, 6.6f, 4.6f, 1.0f, "Mannuthy Highway Tyres", SignAtlasLayers.Z2_SIGN_MANNUTHY_TYRES, 3.8f)
        placeAlongRoad(nhEast, 186f, 1f, 5.6f, MODEL_MANNUTHY_TYRE_BAY, 6.6f, 4.6f, 1.0f, "Mannuthy Radial Tyres", SignAtlasLayers.Z2_SIGN_MANNUTHY_TYRES, 3.8f)
        placeAlongRoad(
            swarajMannuthy, (swarajMannuthy?.frames?.lastOrNull()?.cumulativeDist ?: 1050f) - 165f,
            -1f, 5.2f, MODEL_MANNUTHY_TYRE_BAY, 6.6f, 4.6f, 0.96f,
            "Mannuthy Auto Tyre Works", SignAtlasLayers.SHOP_AUTO_TYRE, 3.7f
        )

        // =====================================================================
        // 2. MANNUTHY -> KUTHIRAN FORESTED HILL CORRIDOR:
        //    BLASTED GRANITE ROCK CUTTINGS, RED LATERITE SLOPES, STREAMS & TEA STALLS
        // =====================================================================
        val nhPalakkad = roads.find { it.id == "ROAD_NH544_KUTHIRAN_EAST_PALAKKAD" }
        val ghatSpecies = arrayOf("rubber", "teak", "bamboo", "rain_tree", "indian_rosewood", "jackfruit", "alstonia", "mesua")

        if (nhEast != null && nhEast.frames.size > 20) {
            var nextCutDist = 245f
            var cutIdx = 0
            val totalLen = nhEast.frames.last().cumulativeDist

            for (f in nhEast.frames) {
                val d = f.cumulativeDist
                if (d < 235f || d > totalLen - 35f) continue
                if (d < nextCutDist) continue
                nextCutDist = d + rng.range(34f, 46f)
                cutIdx++

                val ghatIntensity = ((d - 235f) / (totalLen - 270f)).coerceIn(0f, 1f)
                for (side in floatArrayOf(-1f, 1f)) {
                    // Alternating granite rock cuttings (steeper closer to Kuthiran) & red laterite hill slopes
                    val useGranite = (ghatIntensity > 0.42f && ((cutIdx + (if (side > 0f) 1 else 0)) % 3 != 0)) ||
                        (ghatIntensity > 0.72f)
                    val cutModel = if (useGranite) MODEL_KUTHIRAN_ROCK_CUT else MODEL_KUTHIRAN_LATERITE_SLOPE
                    val latDist = f.halfWidthM + (if (useGranite) 11.2f else 10.6f) + rng.range(0f, 3.2f)
                    val cx = f.pos.x + f.right.x * side * latDist
                    val cz = f.pos.z + f.right.z * side * latDist
                    if (!isRoadClear(cx, cz, 7.2f)) continue
                    if (!isClearOfFuel(cx, cz, 52f)) continue

                    val faceX = -f.right.x * side
                    val faceZ = -f.right.z * side
                    val yaw = atan2(faceX, faceZ) + rng.range(-0.08f, 0.08f)
                    val sc = rng.range(0.95f, 1.32f) * (0.85f + 0.30f * ghatIntensity)
                    val cutGroundY = KeralaGroundHeightSampler.sampleGroundY(cx, cz)
                    outInstances.add(SceneryInstance(cutModel, cx, cutGroundY, cz, yaw, sc))

                    // Ground tall Western Ghats rubber/teak/bamboo trees cleanly behind the cutting on true terrain!
                    for (t in 0 until 2) {
                        val along = (t - 0.5f) * 9.5f + rng.range(-2.2f, 2.2f)
                        val back = rng.range(6.8f, 12.2f)
                        val tx = cx + f.tangent.x * along + f.right.x * side * back
                        val tz = cz + f.tangent.z * along + f.right.z * side * back
                        if (!isRoadClear(tx, tz, 6.5f) || !isClearOfFuel(tx, tz, 46f)) continue
                        val sp = ghatSpecies[(cutIdx * 3 + t + (if (side > 0f) 2 else 0)) % ghatSpecies.size]
                        val v = rng.nextInt(4)
                        val treeY = KeralaGroundHeightSampler.sampleTreeBaseY(tx, tz)
                        outInstances.add(
                            SceneryInstance(
                                KeralaTreeSpeciesCatalog.modelId(sp, v),
                                tx, treeY, tz,
                                rng.range(0f, 6.283f),
                                rng.range(1.16f, 1.48f),
                                leanX = rng.range(-0.06f, 0.06f),
                                leanZ = rng.range(-0.06f, 0.06f)
                            )
                        )
                    }

                    // Mossy granite boulder & fern undergrowth right at toe of rock cutting
                    val bx = f.pos.x + f.right.x * side * (f.halfWidthM + 4.4f + rng.range(0f, 1.6f))
                    val bz = f.pos.z + f.right.z * side * (f.halfWidthM + 4.4f + rng.range(0f, 1.6f))
                    if (isRoadClear(bx, bz, 2.6f) && isClearOfFuel(bx, bz, 46f)) {
                        val bY = KeralaGroundHeightSampler.samplePropBaseY(bx, bz)
                        if (cutIdx % 2 == 0) {
                            outInstances.add(SceneryInstance(MODEL_KUTHIRAN_BOULDER, bx, bY, bz, rng.range(0f, 6.28f), rng.range(0.85f, 1.35f)))
                        }
                        val fx = bx + f.tangent.x * 2.4f
                        val fz = bz + f.tangent.z * 2.4f
                        outInstances.add(SceneryInstance(KeralaTreeMeshGenerator.MODEL_FERN_CLUSTER, fx, KeralaGroundHeightSampler.samplePropBaseY(fx, fz), fz, rng.range(0f, 6.28f), rng.range(1.1f, 1.6f)))
                    }
                }
            }

            // 3 Hillside Stream Culverts beside Mannuthy -> Kuthiran (paired with animated streams in ThrissurAnimatedWaterBuilder!)
            for (streamDist in floatArrayOf(580f, 920f, 1280f)) {
                val f = nhEast.frames.minByOrNull { abs(it.cumulativeDist - streamDist) } ?: continue
                for (side in floatArrayOf(-1f, 1f)) {
                    val sx = f.pos.x + f.right.x * side * (f.halfWidthM + 5.2f)
                    val sz = f.pos.z + f.right.z * side * (f.halfWidthM + 5.2f)
                    if (!isRoadClear(sx, sz, 3.0f) || !isClearOfFuel(sx, sz, 48f)) continue
                    val yaw = atan2(-f.right.x * side, -f.right.z * side)
                    outInstances.add(SceneryInstance(MODEL_KUTHIRAN_STREAM_CULVERT, sx, KeralaGroundHeightSampler.samplePropBaseY(sx, sz), sz, yaw, 1.05f))
                    // Riverside bamboo & banana clump beside stream culvert
                    val bx = sx + f.right.x * side * 4.8f + f.tangent.x * 3.2f
                    val bz = sz + f.right.z * side * 4.8f + f.tangent.z * 3.2f
                    if (isRoadClear(bx, bz, 4.0f)) {
                        outInstances.add(SceneryInstance(KeralaTreeSpeciesCatalog.modelId("bamboo", 0), bx, KeralaGroundHeightSampler.sampleTreeBaseY(bx, bz), bz, yaw + 0.7f, 1.15f))
                        val bnx = sx + f.right.x * side * 4.2f - f.tangent.x * 3.0f
                        val bnz = sz + f.right.z * side * 4.2f - f.tangent.z * 3.0f
                        outInstances.add(SceneryInstance(KeralaTreeMeshGenerator.MODEL_BANANA_CLUMP, bnx, KeralaGroundHeightSampler.sampleTreeBaseY(bnx, bnz), bnz, yaw, 1.25f))
                    }
                }
            }

            // Sparse authentic Kuthiran Hill Tea Stalls (2 along Pattikkad / Kuthiran approach + 1 East of tunnel)
            placeAlongRoad(nhEast, 760f, 1f, 5.2f, MODEL_KUTHIRAN_TEA_STALL, 3.4f, 2.5f, 1.0f, "Kuthiran Hill Tea Stall West", SignAtlasLayers.Z2_SIGN_KUTHIRAN_TEA_STALL, 3.1f)
            placeAlongRoad(nhEast, 1185f, -1f, 5.2f, MODEL_KUTHIRAN_TEA_STALL, 3.4f, 2.5f, 1.0f, "Pattikkad Ghat Tea Stall", SignAtlasLayers.Z2_SIGN_KUTHIRAN_TEA_STALL, 3.1f)

            // Wildlife Forest Corridor & Tunnel Caution Bilingual Signboards on West Approach
            for ((sd, layer) in listOf(
                420f to SignAtlasLayers.Z2_SIGN_KUTHIRAN_FOREST_GHAT,
                1040f to SignAtlasLayers.Z2_SIGN_KUTHIRAN_FOREST_GHAT,
                totalLen - 115f to SignAtlasLayers.Z2_SIGN_KUTHIRAN_TUNNEL_CAUTION
            )) {
                val f = nhEast.frames.minByOrNull { abs(it.cumulativeDist - sd) } ?: continue
                val sx = f.pos.x + f.right.x * (f.halfWidthM + 3.4f)
                val sz = f.pos.z + f.right.z * (f.halfWidthM + 3.4f)
                if (isRoadClear(sx, sz, 2.2f) && isClearOfFuel(sx, sz, 45f)) {
                    val yaw = atan2(-f.tangent.x, -f.tangent.z)
                    outInstances.add(SceneryInstance(KeralaScenerySignBaker.freestandingBoardModelId(layer), sx, KeralaGroundHeightSampler.samplePropBaseY(sx, sz), sz, yaw, 1.15f))
                }
            }
        }

        // East Palakkad Side Continuation (X = 3325..3660): rock cuttings, laterite slopes, forest & 1 tea stall
        if (nhPalakkad != null && nhPalakkad.frames.size > 6) {
            var nextDist = 32f
            var idx = 0
            for (f in nhPalakkad.frames) {
                if (f.cumulativeDist < nextDist) continue
                nextDist = f.cumulativeDist + 42f
                idx++
                for (side in floatArrayOf(-1f, 1f)) {
                    val model = if (idx % 2 == 0) MODEL_KUTHIRAN_ROCK_CUT else MODEL_KUTHIRAN_LATERITE_SLOPE
                    val cx = f.pos.x + f.right.x * side * (f.halfWidthM + 11.4f)
                    val cz = f.pos.z + f.right.z * side * (f.halfWidthM + 11.4f)
                    if (!isRoadClear(cx, cz, 7.2f)) continue
                    val yaw = atan2(-f.right.x * side, -f.right.z * side)
                    outInstances.add(SceneryInstance(model, cx, KeralaGroundHeightSampler.sampleGroundY(cx, cz), cz, yaw, 1.12f))
                }
            }
            placeAlongRoad(nhPalakkad, 145f, 1f, 5.5f, MODEL_KUTHIRAN_TEA_STALL, 3.4f, 2.5f, 1.0f, "Kuthiran East Tea Stall", SignAtlasLayers.Z2_SIGN_KUTHIRAN_TEA_STALL, 3.1f)
            val ef = nhPalakkad.frames.minByOrNull { abs(it.cumulativeDist - 58f) }
            if (ef != null) {
                val sx = ef.pos.x - ef.right.x * (ef.halfWidthM + 3.4f)
                val sz = ef.pos.z - ef.right.z * (ef.halfWidthM + 3.4f)
                if (isRoadClear(sx, sz, 2.2f)) {
                    outInstances.add(
                        SceneryInstance(
                            KeralaScenerySignBaker.freestandingBoardModelId(SignAtlasLayers.Z2_SIGN_KUTHIRAN_TUNNEL_CAUTION),
                            sx, KeralaGroundHeightSampler.samplePropBaseY(sx, sz), sz, atan2(ef.tangent.x, ef.tangent.z), 1.15f
                        )
                    )
                }
            }
        }

        // =====================================================================
        // 3. KUTHIRAN TWIN TUNNEL PORTAL BLENDING:
        //    GRANITE RETAINING WALLS + ROCK CUTTINGS + DENSE MOUNTAIN SLOPE FOREST!
        //    (Strictly clear of Left Tube Z=1162±7 & Right Tube Z=1118±7!)
        // =====================================================================
        // Dressed granite retaining wing-walls flanking BOTH West (X~2132..2158) and East (X~3116..3144) portals
        val portalWingWalls = listOf(
            // West Portal North wing, Center divider abutment (Z=1140, safely 15m clear of both tubes), South wing
            Triple(2136.0f, 1180.5f, 0.20f),
            Triple(2148.0f, 1179.0f, 0.08f),
            Triple(2140.0f, 1140.0f, 0.0f),
            Triple(2136.0f, 1099.5f, -0.20f),
            Triple(2148.0f, 1101.0f, -0.08f),
            // East Portal North wing, Center divider abutment, South wing
            Triple(3138.0f, 1180.5f, -0.20f + PI.toFloat()),
            Triple(3126.0f, 1179.0f, -0.08f + PI.toFloat()),
            Triple(3134.0f, 1140.0f, PI.toFloat()),
            Triple(3138.0f, 1099.5f, 0.20f + PI.toFloat()),
            Triple(3126.0f, 1101.0f, 0.08f + PI.toFloat())
        )
        for ((wx, wz, wyaw) in portalWingWalls) {
            if (isRoadClear(wx, wz, 4.2f)) {
                outInstances.add(SceneryInstance(MODEL_KUTHIRAN_RETAINING_WALL, wx, KeralaGroundHeightSampler.sampleGroundY(wx, wz), wz, wyaw, 1.12f))
                addSolidObb(wx, wz, 7.5f, 1.8f, wyaw, "Kuthiran Portal Retaining Wall")
            }
        }

        // Stepped Granite Rock Cuttings hugging West (X=2018..2135) & East (X=3140..3265) tunnel approaches
        for (ax in floatArrayOf(2025f, 2055f, 2085f, 2115f, 3155f, 3185f, 3215f, 3245f)) {
            for (side in floatArrayOf(-1f, 1f)) {
                val az = Zone2Nh544KuthiranRenderer.KUTHIRAN_CORRIDOR_CENTER_Z + side * 44.5f
                if (isRoadClear(ax, az, 7.0f)) {
                    val yaw = if (side > 0f) PI.toFloat() else 0f
                    outInstances.add(SceneryInstance(MODEL_KUTHIRAN_ROCK_CUT, ax, KeralaGroundHeightSampler.sampleGroundY(ax, az), az, yaw, 1.35f))
                }
            }
        }

        // Dense Western Ghats Rainforest Canopy Blanketing Kuthiran Mala Slopes & Approach Ridges!
        // Uses exact kuthiranMountainSurfaceY(wx, wz) so trees root naturally into the 24m..66m mountain!
        var mtnX = 2015f
        var mtnStepIdx = 0
        while (mtnX <= 3260f) {
            val inPortalFace = (mtnX in 2145f..2168f) || (mtnX in 3106f..3130f)
            var mtnZ = 1034f
            while (mtnZ <= 1246f) {
                mtnStepIdx++
                val jx = mtnX + rng.range(-7.5f, 7.5f)
                val jz = mtnZ + rng.range(-7.5f, 7.5f)
                val surfY = Zone2Nh544KuthiranRenderer.kuthiranMountainSurfaceY(jx, jz)
                val nearTubeZ = abs(jz - Zone2Nh544KuthiranRenderer.KUTHIRAN_LEFT_CENTER_Z) < 13.5f ||
                    abs(jz - Zone2Nh544KuthiranRenderer.KUTHIRAN_RIGHT_CENTER_Z) < 13.5f

                // On top of mountain roof (surfY >= 14m) or cleanly on approach flanks (surfY >= 2.2m & clear of roads)
                val safeAboveTunnel = surfY >= 14.5f && !inPortalFace
                val safeFlank = surfY >= 2.2f && !nearTubeZ && isRoadClear(jx, jz, 5.5f)
                if (safeAboveTunnel || safeFlank) {
                    val sp = ghatSpecies[(mtnStepIdx + rng.nextInt(3)) % ghatSpecies.size]
                    val sectorHash = kotlin.math.floor(jx / 500f).toInt() * 73856093 xor kotlin.math.floor(jz / 500f).toInt() * 19349663
                    val variant = (sectorHash and 1)
                    val sc = rng.range(1.02f, 1.48f)
                    val minGroundY = KeralaGroundHeightSampler.sampleTreeBaseY(jx, jz)
                    outInstances.add(
                        SceneryInstance(
                            modelId = KeralaTreeSpeciesCatalog.modelId(sp, variant),
                            cx = jx,
                            baseY = (surfY - 0.65f).coerceAtLeast(minGroundY),
                            cz = jz,
                            yawRad = rng.range(0f, 6.283f),
                            scale = sc,
                            tintR = rng.range(0.86f, 1.06f),
                            tintG = rng.range(0.90f, 1.08f),
                            tintB = rng.range(0.84f, 1.02f),
                            leanX = rng.range(-0.07f, 0.07f),
                            leanZ = rng.range(-0.07f, 0.07f)
                        )
                    )
                    if (mtnStepIdx % 3 == 0 && safeFlank) {
                        val fx = jx + rng.range(-3f, 3f)
                        val fz = jz + rng.range(-3f, 3f)
                        val fernSurfY = Zone2Nh544KuthiranRenderer.kuthiranMountainSurfaceY(fx, fz)
                        if (fernSurfY >= 1.5f && isRoadClear(fx, fz, 4.5f)) {
                            outInstances.add(
                                SceneryInstance(
                                    KeralaTreeMeshGenerator.MODEL_FERN_CLUSTER,
                                    fx,
                                    (fernSurfY - 0.35f).coerceAtLeast(KeralaGroundHeightSampler.samplePropBaseY(fx, fz)),
                                    fz,
                                    rng.range(0f, 6.283f),
                                    rng.range(1.2f, 1.8f)
                                )
                            )
                        }
                    }
                }
                mtnZ += 17.5f
            }
            mtnX += 21.0f
        }
    }

    // =========================================================================
    // 12 CURATED STATIC-MERGED ZONE 2 PBR MODELS
    // =========================================================================
    private fun buildMannuthyIsland(): SceneryModelAsset {
        val mb = SceneryMeshBuilder(96, 72)
        val kerbMat = SceneryMatFlags.packMat(BuildingAtlasLayers.RAILWAY_PLATFORM_GRANITE_TACTILE, SceneryMatFlags.ROUGH_RELIEF)
        val latMat = SceneryMatFlags.packMat(BuildingAtlasLayers.WALL_LATERITE_TERRACOTTA, SceneryMatFlags.ROUGH_RELIEF)
        val plantMat = SceneryMatFlags.packMat(BuildingAtlasLayers.NURSERY_PLANTS_POTS, SceneryMatFlags.ROUGH_RELIEF)
        // Stepped octagonal-style kerbed granite + dressed laterite landscaped interchange planter
        mb.addTexturedBox(-3.6f, -0.15f, -3.6f, 3.6f, 0.32f, 3.6f, kerbMat, uScaleFront = 4f)
        mb.addTexturedBox(-3.1f, 0.32f, -3.1f, 3.1f, 0.72f, 3.1f, latMat, uScaleFront = 4f)
        mb.addTexturedBox(-2.85f, 0.68f, -2.85f, 2.85f, 0.92f, 2.85f, plantMat, uScaleTop = 3f, vScaleTop = 3f)
        val lod0 = mb.build()
        return SceneryModelAsset(MODEL_MANNUTHY_ISLAND, SceneryAtlasGroup.BUILDINGS_AND_PROPS, 3.8f, 3.8f, 1.0f, lod0, lod0, lod0, lod0MaxDist = 110f, lod1MaxDist = 240f, maxDrawDist = 380f)
    }

    private fun buildMannuthyHighmast(): SceneryModelAsset {
        val mb = SceneryMeshBuilder(160, 140)
        val granMat = SceneryMatFlags.packMat(BuildingAtlasLayers.KUTHIRAN_STONE_RETAINING_WALL, SceneryMatFlags.ROUGH_RELIEF)
        val steelMat = SceneryMatFlags.packMat(BuildingAtlasLayers.RAILWAY_OHE_GALVANISED_STEEL, SceneryMatFlags.GLOSSY_METAL)
        val ledMat = SceneryMatFlags.packMat(BuildingAtlasLayers.BOLLARD_SS_YELLOW_REFLECTIVE, SceneryMatFlags.EMISSIVE_SIGN)
        // 2-tier granite pedestal + 24.5m tapered galvanized steel octagonal mast + 12-LED crown ring
        mb.addTexturedBox(-1.9f, -0.35f, -1.9f, 1.9f, 0.85f, 1.9f, granMat, uScaleFront = 2f)
        mb.addTexturedBox(-1.25f, 0.85f, -1.25f, 1.25f, 1.75f, 1.25f, granMat)
        mb.addCurvedTube(
            floatArrayOf(0f, 0f, 0f, 0f),
            floatArrayOf(1.75f, 9.5f, 17.5f, 24.6f),
            floatArrayOf(0f, 0f, 0f, 0f),
            floatArrayOf(0.46f, 0.34f, 0.24f, 0.16f),
            sides = 8, packedMat = steelMat, capTop = true
        )
        // Crown luminaire carriage ring & 4 floodlight pods
        mb.addTexturedBox(-1.95f, 24.2f, -1.95f, 1.95f, 24.75f, 1.95f, steelMat, uScaleFront = 3f)
        for ((lx, lz) in listOf(-1.6f to 0f, 1.6f to 0f, 0f to -1.6f, 0f to 1.6f)) {
            mb.addTexturedBox(lx - 0.55f, 23.85f, lz - 0.55f, lx + 0.55f, 24.22f, lz + 0.55f, ledMat)
        }
        val lod0 = mb.build()
        return SceneryModelAsset(MODEL_MANNUTHY_HIGHMAST, SceneryAtlasGroup.BUILDINGS_AND_PROPS, 2.2f, 2.2f, 25.2f, lod0, lod0, lod0, lod0MaxDist = 160f, lod1MaxDist = 360f, maxDrawDist = 640f)
    }

    private fun buildMannuthyKauGateway(): SceneryModelAsset {
        val mb = SceneryMeshBuilder(220, 190)
        val latMat = SceneryMatFlags.packMat(BuildingAtlasLayers.WALL_LATERITE_TERRACOTTA, SceneryMatFlags.ROUGH_RELIEF)
        val creamMat = SceneryMatFlags.packMat(BuildingAtlasLayers.COLONIAL_CREAM_STUCCO_PORTICO, SceneryMatFlags.ROUGH_RELIEF)
        val tileMat = SceneryMatFlags.packMat(BuildingAtlasLayers.ROOF_MANGALORE_CLAY_TILE, SceneryMatFlags.ROUGH_RELIEF)
        val woodMat = SceneryMatFlags.packMat(BuildingAtlasLayers.TIMBER_LOG_STACK, SceneryMatFlags.ROUGH_RELIEF)
        // Twin monumental Kerala stone/stucco university gateway pillars + pitched Mangalore tiled arch canopy + guard lodge
        for (px in floatArrayOf(-4.8f, 4.8f)) {
            mb.addTexturedBox(px - 1.15f, -0.45f, -1.35f, px + 1.15f, 1.15f, 1.35f, latMat, uScaleFront = 2f)
            mb.addTexturedBox(px - 0.92f, 1.15f, -1.10f, px + 0.92f, 5.45f, 1.10f, creamMat, uScaleFront = 2f, vScaleFront = 2f)
        }
        // Overhead arched portal lintel + double-tiered Kerala Mangalore clay-tile roof
        mb.addTexturedBox(-5.8f, 5.15f, -1.45f, 5.8f, 6.25f, 1.45f, creamMat, uScaleFront = 5f)
        addGableRoof(mb, 0f, 6.20f, 0f, 6.45f, 2.25f, 2.15f, tileMat)
        // Side security cabin & compound wing wall
        mb.addTexturedBox(5.95f, -0.45f, -1.8f, 9.6f, 3.15f, 1.8f, creamMat, uScaleFront = 2f)
        mb.addTexturedBox(6.8f, 0.9f, -1.88f, 8.8f, 2.2f, -1.76f, woodMat)
        addGableRoof(mb, 7.8f, 3.10f, 0f, 2.25f, 2.25f, 1.15f, tileMat)
        val lod0 = mb.build()
        return SceneryModelAsset(MODEL_MANNUTHY_KAU_GATEWAY, SceneryAtlasGroup.BUILDINGS_AND_PROPS, 9.8f, 2.6f, 8.6f, lod0, lod0, lod0, lod0MaxDist = 140f, lod1MaxDist = 320f, maxDrawDist = 560f)
    }

    private fun buildMannuthyHospital(): SceneryModelAsset {
        val mb = SceneryMeshBuilder(260, 220)
        val wallMat = SceneryMatFlags.packMat(BuildingAtlasLayers.WALL_CREAM_WEATHERED, SceneryMatFlags.ROUGH_RELIEF)
        val winMat = SceneryMatFlags.packMat(BuildingAtlasLayers.WIN_HOSPITAL_CLINICAL, SceneryMatFlags.GLOSSY_METAL)
        val roofMat = SceneryMatFlags.packMat(BuildingAtlasLayers.ROOF_FLAT_TARRED_CONCRETE, SceneryMatFlags.ROUGH_RELIEF)
        val steelMat = SceneryMatFlags.packMat(BuildingAtlasLayers.RAILWAY_OHE_GALVANISED_STEEL, SceneryMatFlags.GLOSSY_METAL)
        val tankMat = SceneryMatFlags.packMat(BuildingAtlasLayers.TANK_SINTEX_WHITE_SOLAR, SceneryMatFlags.GLOSSY_METAL)
        // 3-storey 4-sided clinical building + ambulance drop-off portico + parapet + rooftop tanks
        mb.addTexturedBox(-8.6f, -0.45f, -4.6f, 8.6f, 0.65f, 4.6f, roofMat, uScaleFront = 6f)
        mb.addTexturedBox(-8.4f, 0.65f, -4.4f, 8.4f, 10.6f, 4.4f, winMat, uScaleFront = 5f, vScaleFront = 3f, uScaleSide = 3f, vScaleSide = 3f)
        // Corner structural piers & concrete chajja ledges
        for (px in floatArrayOf(-8.55f, -2.8f, 2.8f, 8.55f)) {
            mb.addTexturedBox(px - 0.35f, 0.65f, -4.55f, px + 0.35f, 11.4f, -4.25f, wallMat)
        }
        for (fy in floatArrayOf(3.85f, 7.15f, 10.55f)) {
            mb.addTexturedBox(-8.75f, fy, -4.85f, 8.75f, fy + 0.32f, 4.65f, wallMat, uScaleFront = 6f)
        }
        // Parapet wall & Ambulance Casualty Portico canopy extending +2.4m toward road (+Z = front)
        mb.addTexturedBox(-8.5f, 10.85f, -4.5f, 8.5f, 11.75f, 4.5f, wallMat, uScaleFront = 6f)
        mb.addTexturedBox(-3.6f, 3.65f, 4.4f, 3.6f, 4.25f, 7.2f, wallMat, uScaleFront = 3f)
        for (cx in floatArrayOf(-3.1f, 3.1f)) {
            mb.addTexturedBox(cx - 0.22f, -0.35f, 6.55f, cx + 0.22f, 3.70f, 6.95f, steelMat)
        }
        // Rooftop Sintex tanks
        mb.addCurvedTube(floatArrayOf(-5.2f, -5.2f), floatArrayOf(11.75f, 13.3f), floatArrayOf(-1.6f, -1.6f), floatArrayOf(0.85f, 0.85f), 10, tankMat, capTop = true)
        mb.addCurvedTube(floatArrayOf(-3.2f, -3.2f), floatArrayOf(11.75f, 13.3f), floatArrayOf(-1.6f, -1.6f), floatArrayOf(0.85f, 0.85f), 10, tankMat, capTop = true)
        val lod0 = mb.build()
        return SceneryModelAsset(MODEL_MANNUTHY_HOSPITAL, SceneryAtlasGroup.BUILDINGS_AND_PROPS, 9.0f, 7.4f, 13.5f, lod0, lod0, lod0, lod0MaxDist = 145f, lod1MaxDist = 330f, maxDrawDist = 560f)
    }

    private fun buildMannuthyNursery(): SceneryModelAsset {
        val mb = SceneryMeshBuilder(180, 150)
        val potsMat = SceneryMatFlags.packMat(BuildingAtlasLayers.NURSERY_PLANTS_POTS, SceneryMatFlags.ROUGH_RELIEF)
        val latMat = SceneryMatFlags.packMat(BuildingAtlasLayers.WALL_LATERITE_TERRACOTTA, SceneryMatFlags.ROUGH_RELIEF)
        val shedMat = SceneryMatFlags.packMat(BuildingAtlasLayers.AWNING_CORRUGATED_BLUE_RUST, SceneryMatFlags.ROUGH_RELIEF)
        val tileMat = SceneryMatFlags.packMat(BuildingAtlasLayers.ROOF_MANGALORE_CLAY_TILE, SceneryMatFlags.ROUGH_RELIEF)
        val poleMat = SceneryMatFlags.packMat(BuildingAtlasLayers.METAL_RUSTED_IRON_POLE, SceneryMatFlags.GLOSSY_METAL)
        // Laterite low wall + open shade-house bamboo/steel pavilion packed with terraced plant pot displays
        mb.addTexturedBox(-5.8f, -0.45f, -3.9f, 5.8f, 0.65f, 3.9f, latMat, uScaleFront = 5f)
        // Rear office/store kiosk with Mangalore tile roof
        mb.addTexturedBox(-5.5f, 0.65f, -3.6f, -1.2f, 3.15f, -0.4f, latMat, uScaleFront = 2f)
        addGableRoof(mb, -3.35f, 3.10f, -2.0f, 2.65f, 2.0f, 1.15f, tileMat)
        // Front & right terraced potted plant benches (3 tiers)
        mb.addTexturedBox(-5.4f, 0.65f, 0.4f, 5.4f, 1.55f, 3.4f, potsMat, uScaleFront = 5f, uScaleTop = 5f, vScaleTop = 2f)
        mb.addTexturedBox(-0.6f, 0.65f, -3.2f, 5.4f, 1.85f, 0.2f, potsMat, uScaleFront = 4f, uScaleTop = 4f, vScaleTop = 2f)
        // Shade-net / corrugated open canopy posts & sloped roof
        for (px in floatArrayOf(-5.4f, -0.5f, 5.4f)) {
            for (pz in floatArrayOf(-3.4f, 3.4f)) {
                mb.addTexturedBox(px - 0.09f, 0.65f, pz - 0.09f, px + 0.09f, 3.45f, pz + 0.09f, poleMat)
            }
        }
        mb.addTexturedBox(-5.8f, 3.35f, -3.7f, 5.8f, 3.58f, 3.8f, shedMat, uScaleTop = 5f, vScaleTop = 3f)
        val lod0 = mb.build()
        return SceneryModelAsset(MODEL_MANNUTHY_NURSERY, SceneryAtlasGroup.BUILDINGS_AND_PROPS, 6.2f, 4.2f, 4.5f, lod0, lod0, lod0, lod0MaxDist = 115f, lod1MaxDist = 260f, maxDrawDist = 420f)
    }

    private fun buildMannuthyTyreBay(): SceneryModelAsset {
        val mb = SceneryMeshBuilder(190, 160)
        val wallMat = SceneryMatFlags.packMat(BuildingAtlasLayers.WALL_EXPOSED_CONCRETE_GREY, SceneryMatFlags.ROUGH_RELIEF)
        val shutterMat = SceneryMatFlags.packMat(BuildingAtlasLayers.SHUTTER_SHOP_OPEN_INTERIOR, SceneryMatFlags.GLOSSY_METAL)
        val tyreMat = SceneryMatFlags.packMat(BuildingAtlasLayers.TYRE_STACK_RUBBER, SceneryMatFlags.ROUGH_RELIEF)
        val tinMat = SceneryMatFlags.packMat(BuildingAtlasLayers.ROOF_CORRUGATED_TIN, SceneryMatFlags.ROUGH_RELIEF)
        val poleMat = SceneryMatFlags.packMat(BuildingAtlasLayers.METAL_RUSTED_IRON_POLE, SceneryMatFlags.GLOSSY_METAL)
        // Open-bay RCC highway tyre workshop + deep corrugated front service awning + stacked bus/truck tyre racks
        mb.addTexturedBox(-6.4f, -0.45f, -4.4f, 6.4f, 0.35f, 4.4f, wallMat, uScaleFront = 5f)
        mb.addTexturedBox(-6.2f, 0.35f, -4.2f, 6.2f, 4.35f, 0.8f, wallMat, uScaleFront = 4f, uScaleSide = 2f)
        mb.addTexturedBox(-5.6f, 0.35f, 0.72f, 5.6f, 3.35f, 0.92f, shutterMat, uScaleFront = 3f)
        // Forecourt steel awning posts & pitched corrugated metal canopy
        for (px in floatArrayOf(-5.9f, 0f, 5.9f)) {
            mb.addTexturedBox(px - 0.11f, 0.35f, 3.85f, px + 0.11f, 3.95f, 4.08f, poleMat)
        }
        mb.addTexturedBox(-6.5f, 3.95f, -4.4f, 6.5f, 4.45f, 4.4f, tinMat, uScaleTop = 5f, vScaleTop = 3f)
        // Heavy bus/truck rubber tyre stacks flanking the bay entrance
        for (tx in floatArrayOf(-5.1f, -3.9f, 3.9f, 5.1f)) {
            mb.addCurvedTube(floatArrayOf(tx, tx), floatArrayOf(0.35f, 2.25f), floatArrayOf(2.85f, 2.85f), floatArrayOf(0.56f, 0.56f), 10, tyreMat, uTile = 2f, capTop = true)
        }
        val lod0 = mb.build()
        return SceneryModelAsset(MODEL_MANNUTHY_TYRE_BAY, SceneryAtlasGroup.BUILDINGS_AND_PROPS, 6.6f, 4.6f, 4.8f, lod0, lod0, lod0, lod0MaxDist = 120f, lod1MaxDist = 270f, maxDrawDist = 440f)
    }

    private fun buildKuthiranRockCutting(): SceneryModelAsset {
        val mb = SceneryMeshBuilder(200, 180)
        val rockMat = SceneryMatFlags.packMat(BuildingAtlasLayers.KUTHIRAN_GRANITE_ROCK_CUT, SceneryMatFlags.ROUGH_RELIEF)
        val latMat = SceneryMatFlags.packMat(BuildingAtlasLayers.KUTHIRAN_LATERITE_SLOPE, SceneryMatFlags.ROUGH_RELIEF)
        // Multi-tiered sculpted Western Ghats blasted granite rock cutting (sloped stepped cliff face, zero boxy cubes!)
        // Tier 1: Lower steep blasted granite face (Z = +4.2 sloping back to +1.8, Y = -0.50..5.2m)
        addSlopedBankBlock(mb, 0f, -0.50f, 0f, 11.2f, 4.4f, 1.8f, 5.7f, rockMat, uTile = 4f, vTile = 2f)
        // Tier 2: Offset rugged granite mid-bench (Y = 4.6..9.6m, narrower & stepped back)
        addSlopedBankBlock(mb, -1.2f, 4.6f, -3.0f, 9.6f, 3.6f, 1.4f, 5.0f, rockMat, uTile = 3.5f, vTile = 2f)
        // Tier 3: Red laterite & mossy forest soil overburden cap (Y = 9.0..12.8m)
        addSlopedBankBlock(mb, 0.8f, 9.0f, -5.6f, 8.8f, 3.2f, 1.0f, 3.8f, latMat, uTile = 3.5f, vTile = 1.5f)
        // Sculpted protruding granite rock buttresses for irregular natural profile
        addSlopedBankBlock(mb, -5.8f, -0.50f, 1.2f, 3.4f, 2.8f, 1.0f, 7.3f, rockMat, uTile = 1.5f, vTile = 2.2f)
        addSlopedBankBlock(mb, 5.4f, -0.50f, 0.9f, 3.8f, 2.6f, 1.1f, 6.1f, rockMat, uTile = 1.5f, vTile = 2.0f)
        val lod0 = mb.build()
        return SceneryModelAsset(MODEL_KUTHIRAN_ROCK_CUT, SceneryAtlasGroup.BUILDINGS_AND_PROPS, 11.5f, 8.5f, 13.0f, lod0, lod0, lod0, lod0MaxDist = 170f, lod1MaxDist = 380f, maxDrawDist = 680f)
    }

    private fun buildKuthiranLateriteSlope(): SceneryModelAsset {
        val mb = SceneryMeshBuilder(160, 140)
        val latMat = SceneryMatFlags.packMat(BuildingAtlasLayers.KUTHIRAN_LATERITE_SLOPE, SceneryMatFlags.ROUGH_RELIEF)
        val rockMat = SceneryMatFlags.packMat(BuildingAtlasLayers.KUTHIRAN_GRANITE_ROCK_CUT, SceneryMatFlags.ROUGH_RELIEF)
        // Stepped Kerala red-ochre laterite road-cut hill bank with lower stone toe & grassy upper slope
        addSlopedBankBlock(mb, 0f, -0.50f, 0.6f, 10.2f, 3.8f, 1.4f, 4.1f, latMat, uTile = 4f, vTile = 1.5f)
        addSlopedBankBlock(mb, 0.5f, 3.2f, -2.6f, 9.2f, 3.4f, 1.0f, 4.2f, latMat, uTile = 3.5f, vTile = 1.5f)
        addSlopedBankBlock(mb, -4.6f, -0.50f, 2.2f, 2.8f, 1.8f, 0.7f, 2.7f, rockMat, uTile = 1.2f, vTile = 1f)
        val lod0 = mb.build()
        return SceneryModelAsset(MODEL_KUTHIRAN_LATERITE_SLOPE, SceneryAtlasGroup.BUILDINGS_AND_PROPS, 10.5f, 6.8f, 7.6f, lod0, lod0, lod0, lod0MaxDist = 160f, lod1MaxDist = 360f, maxDrawDist = 640f)
    }

    private fun buildKuthiranRetainingWall(): SceneryModelAsset {
        val mb = SceneryMeshBuilder(150, 120)
        val wallMat = SceneryMatFlags.packMat(BuildingAtlasLayers.KUTHIRAN_STONE_RETAINING_WALL, SceneryMatFlags.ROUGH_RELIEF)
        val copeMat = SceneryMatFlags.packMat(BuildingAtlasLayers.RAILWAY_PLATFORM_GRANITE_TACTILE, SceneryMatFlags.ROUGH_RELIEF)
        val latMat = SceneryMatFlags.packMat(BuildingAtlasLayers.KUTHIRAN_LATERITE_SLOPE, SceneryMatFlags.ROUGH_RELIEF)
        // Tapered batter coursed granite masonry retaining wall with weep-holes, buttress piers & top stone coping
        addSlopedBankBlock(mb, 0f, -0.50f, 0f, 7.8f, 1.65f, 0.95f, 6.7f, wallMat, uTile = 4.5f, vTile = 2.4f)
        mb.addTexturedBox(-8.0f, 6.10f, -1.25f, 8.0f, 6.55f, 1.15f, copeMat, uScaleFront = 6f)
        for (bx in floatArrayOf(-5.6f, 0f, 5.6f)) {
            addSlopedBankBlock(mb, bx, -0.50f, 1.15f, 0.65f, 0.85f, 0.35f, 6.6f, wallMat, uTile = 0.6f, vTile = 2.2f)
        }
        // Earth berm seamlessly backing the retaining wall into the hillside
        addSlopedBankBlock(mb, 0f, 4.2f, -3.2f, 7.6f, 2.6f, 1.0f, 4.2f, latMat, uTile = 3.5f, vTile = 1.4f)
        val lod0 = mb.build()
        return SceneryModelAsset(MODEL_KUTHIRAN_RETAINING_WALL, SceneryAtlasGroup.BUILDINGS_AND_PROPS, 8.2f, 5.8f, 8.6f, lod0, lod0, lod0, lod0MaxDist = 160f, lod1MaxDist = 360f, maxDrawDist = 640f)
    }

    private fun buildKuthiranTeaStall(): SceneryModelAsset {
        val mb = SceneryMeshBuilder(150, 120)
        val wallMat = SceneryMatFlags.packMat(BuildingAtlasLayers.WALL_PALE_GREEN_WEATHERED, SceneryMatFlags.ROUGH_RELIEF)
        val goodsMat = SceneryMatFlags.packMat(BuildingAtlasLayers.GOODS_TEA_CABINET_SACKS, SceneryMatFlags.ROUGH_RELIEF)
        val tinMat = SceneryMatFlags.packMat(BuildingAtlasLayers.ROOF_CORRUGATED_TIN, SceneryMatFlags.ROUGH_RELIEF)
        val woodMat = SceneryMatFlags.packMat(BuildingAtlasLayers.TIMBER_LOG_STACK, SceneryMatFlags.ROUGH_RELIEF)
        // Classic small Kerala ghat-road Chayakada with glass snack cabinet, wooden benches & sloping corrugated tin roof
        mb.addTexturedBox(-3.2f, -0.2f, -2.2f, 3.2f, 0.25f, 2.4f, wallMat, uScaleFront = 3f)
        mb.addTexturedBox(-2.9f, 0.25f, -2.0f, 2.9f, 2.95f, 0.5f, wallMat, uScaleFront = 2f)
        mb.addTexturedBox(-2.3f, 0.25f, 0.45f, 2.3f, 2.15f, 1.35f, goodsMat, uScaleFront = 2f)
        // Veranda posts + wooden customer bench + pitched tin roof
        for (px in floatArrayOf(-2.95f, 2.95f)) {
            mb.addTexturedBox(px - 0.08f, 0.25f, 2.15f, px + 0.08f, 2.75f, 2.32f, woodMat)
        }
        mb.addTexturedBox(-2.97f, 2.02f, 2.17f, 2.97f, 2.74f, 2.32f, woodMat)
        mb.addTexturedBox(-2.2f, 0.25f, 1.75f, 2.2f, 0.72f, 2.15f, woodMat, uScaleFront = 2f)
        addGableRoof(mb, 0f, 2.72f, 0.2f, 3.55f, 2.75f, 1.05f, tinMat)
        val lod0 = mb.build()
        return SceneryModelAsset(MODEL_KUTHIRAN_TEA_STALL, SceneryAtlasGroup.BUILDINGS_AND_PROPS, 3.6f, 2.9f, 3.9f, lod0, lod0, lod0, lod0MaxDist = 110f, lod1MaxDist = 240f, maxDrawDist = 380f)
    }

    private fun buildKuthiranStreamCulvert(): SceneryModelAsset {
        val mb = SceneryMeshBuilder(120, 96)
        val wallMat = SceneryMatFlags.packMat(BuildingAtlasLayers.KUTHIRAN_STONE_RETAINING_WALL, SceneryMatFlags.ROUGH_RELIEF)
        val rockMat = SceneryMatFlags.packMat(BuildingAtlasLayers.KUTHIRAN_GRANITE_ROCK_CUT, SceneryMatFlags.ROUGH_RELIEF)
        val copeMat = SceneryMatFlags.packMat(BuildingAtlasLayers.RAILWAY_PLATFORM_GRANITE_TACTILE, SceneryMatFlags.ROUGH_RELIEF)
        // Granite parapet & twin wing walls framing a hillside monsoon stream culvert mouth + mossy boulders
        mb.addTexturedBox(-3.4f, -0.2f, -0.65f, -1.2f, 2.1f, 0.65f, wallMat, uScaleFront = 1.5f)
        mb.addTexturedBox(1.2f, -0.2f, -0.65f, 3.4f, 2.1f, 0.65f, wallMat, uScaleFront = 1.5f)
        mb.addTexturedBox(-3.6f, 1.55f, -0.75f, 3.6f, 2.35f, 0.75f, copeMat, uScaleFront = 4f)
        mb.addEllipsoid(-2.6f, 0.55f, 1.45f, 1.15f, 0.75f, 0.95f, rockMat)
        mb.addEllipsoid(2.7f, 0.45f, 1.35f, 1.05f, 0.68f, 0.85f, rockMat)
        val lod0 = mb.build()
        return SceneryModelAsset(MODEL_KUTHIRAN_STREAM_CULVERT, SceneryAtlasGroup.BUILDINGS_AND_PROPS, 3.8f, 2.4f, 2.5f, lod0, lod0, lod0, lod0MaxDist = 110f, lod1MaxDist = 240f, maxDrawDist = 380f)
    }

    private fun buildKuthiranGraniteBoulder(): SceneryModelAsset {
        val mb = SceneryMeshBuilder(96, 84)
        val rockMat = SceneryMatFlags.packMat(BuildingAtlasLayers.KUTHIRAN_GRANITE_ROCK_CUT, SceneryMatFlags.ROUGH_RELIEF)
        mb.addEllipsoid(0f, 0.72f, 0f, 1.55f, 1.05f, 1.25f, rockMat)
        mb.addEllipsoid(1.15f, 0.48f, 0.62f, 0.95f, 0.68f, 0.85f, rockMat)
        mb.addEllipsoid(-1.05f, 0.42f, -0.45f, 0.85f, 0.58f, 0.78f, rockMat)
        val lod0 = mb.build()
        return SceneryModelAsset(MODEL_KUTHIRAN_BOULDER, SceneryAtlasGroup.BUILDINGS_AND_PROPS, 2.2f, 1.8f, 1.8f, lod0, lod0, lod0, lod0MaxDist = 90f, lod1MaxDist = 200f, maxDrawDist = 320f)
    }

    // Sloped trapezoidal hillside / retaining wall frustum helper (4-sided closed solid, zero hollow backfaces!)
    private fun addSlopedBankBlock(
        mb: SceneryMeshBuilder,
        cx: Float, baseY: Float, cz: Float,
        halfW: Float, botHalfD: Float, topHalfD: Float, height: Float,
        mat: Float, uTile: Float = 3f, vTile: Float = 2f
    ) {
        val x0 = cx - halfW; val x1 = cx + halfW
        val topX0 = cx - halfW * 0.90f; val topX1 = cx + halfW * 0.90f
        val zBotF = cz + botHalfD; val zBotB = cz - botHalfD
        val zTopF = cz + topHalfD - (botHalfD - topHalfD) * 0.35f
        val zTopB = cz - topHalfD - (botHalfD - topHalfD) * 0.35f
        val y0 = baseY; val y1 = baseY + height
        // Front sloped face (+Z facing road)
        mb.addQuad(x0, y0, zBotF, 0f, vTile, 0.74f, 0f, x1, y0, zBotF, uTile, vTile, 0.74f, 0f, topX1, y1, zTopF, uTile, 0f, 1f, 0f, topX0, y1, zTopF, 0f, 0f, 1f, 0f, 0f, 0.38f, 0.92f, mat)
        // Back face (-Z)
        mb.addQuad(x1, y0, zBotB, 0f, vTile, 0.74f, 0f, x0, y0, zBotB, uTile, vTile, 0.74f, 0f, topX0, y1, zTopB, uTile, 0f, 1f, 0f, topX1, y1, zTopB, 0f, 0f, 1f, 0f, 0f, 0.30f, -0.95f, mat)
        // Left side (-X)
        mb.addQuad(x0, y0, zBotB, 0f, vTile, 0.76f, 0f, x0, y0, zBotF, 1.5f, vTile, 0.76f, 0f, topX0, y1, zTopF, 1.5f, 0f, 1f, 0f, topX0, y1, zTopB, 0f, 0f, 1f, 0f, -0.94f, 0.34f, 0f, mat)
        // Right side (+X)
        mb.addQuad(x1, y0, zBotF, 0f, vTile, 0.76f, 0f, x1, y0, zBotB, 1.5f, vTile, 0.76f, 0f, topX1, y1, zTopB, 1.5f, 0f, 1f, 0f, topX1, y1, zTopF, 0f, 0f, 1f, 0f, 0.94f, 0.34f, 0f, mat)
        // Top crest cap (+Y)
        mb.addQuad(topX0, y1, zTopF, 0f, 1.5f, 0.95f, 0f, topX1, y1, zTopF, uTile, 1.5f, 0.95f, 0f, topX1, y1, zTopB, uTile, 0f, 0.95f, 0f, topX0, y1, zTopB, 0f, 0f, 0.95f, 0f, 0f, 1f, 0f, mat)
    }

    private fun addGableRoof(
        mb: SceneryMeshBuilder,
        cx: Float, baseY: Float, cz: Float,
        halfW: Float, halfD: Float, ridgeH: Float,
        mat: Float
    ) {
        val x0 = cx - halfW; val x1 = cx + halfW
        val z0 = cz - halfD; val z1 = cz + halfD
        val topY = baseY + ridgeH
        mb.addQuad(x0, baseY, z0, 0f, 2f, 0.85f, 0f, x1, baseY, z0, 4f, 2f, 0.85f, 0f, x1, topY, cz, 4f, 0f, 1f, 0f, x0, topY, cz, 0f, 0f, 1f, 0f, 0f, 0.72f, -0.69f, mat)
        mb.addQuad(x1, baseY, z1, 0f, 2f, 0.85f, 0f, x0, baseY, z1, 4f, 2f, 0.85f, 0f, x0, topY, cz, 4f, 0f, 1f, 0f, x1, topY, cz, 0f, 0f, 1f, 0f, 0f, 0.72f, 0.69f, mat)
        val a = mb.addVertex(x0, baseY, z1, -1f, 0f, 0f, 0f, 1f, mat, 0.85f, 0f)
        val b = mb.addVertex(x0, baseY, z0, -1f, 0f, 0f, 2f, 1f, mat, 0.85f, 0f)
        val c = mb.addVertex(x0, topY, cz, -1f, 0f, 0f, 1f, 0f, mat, 1f, 0f)
        mb.addTriangle(a, b, c)
        val d = mb.addVertex(x1, baseY, z0, 1f, 0f, 0f, 0f, 1f, mat, 0.85f, 0f)
        val e = mb.addVertex(x1, baseY, z1, 1f, 0f, 0f, 2f, 1f, mat, 0.85f, 0f)
        val f = mb.addVertex(x1, topY, cz, 1f, 0f, 0f, 1f, 0f, mat, 1f, 0f)
        mb.addTriangle(d, e, f)
    }
}
