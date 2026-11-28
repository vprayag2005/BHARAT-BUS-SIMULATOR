package com.bharatbussim.game.scenery.buildings

import com.bharatbussim.game.model.CircleObstacleInput
import com.bharatbussim.game.model.ImpactMaterial
import com.bharatbussim.game.model.ObbObstacleInput
import com.bharatbussim.game.model.ThrissurOsmRoad
import com.bharatbussim.game.scenery.DeterministicRng
import com.bharatbussim.game.scenery.KeralaGroundHeightSampler
import com.bharatbussim.game.scenery.KeralaRoadLandUseMap
import com.bharatbussim.game.scenery.SceneryAtlasGroup
import com.bharatbussim.game.scenery.SceneryInstance
import com.bharatbussim.game.scenery.SceneryMatFlags
import com.bharatbussim.game.scenery.SceneryMeshBuilder
import com.bharatbussim.game.scenery.SceneryModelAsset
import com.bharatbussim.game.scenery.signs.KeralaScenerySignBaker
import com.bharatbussim.game.scenery.signs.SignAtlasLayers
import com.bharatbussim.game.scenery.trees.KeralaTreeMeshGenerator
import com.bharatbussim.game.scenery.trees.KeralaTreeSpeciesCatalog
import com.bharatbussim.game.ui.Zone3Nh544SouthRenderer
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.sin

/**
 * Zone 3 Curated Photorealistic Static-Merged Architectural & Highway Kit (NH 544 South, GLES 3.0):
 *  - Ollur: town edge, St. Anthony's-inspired Kerala Baroque Church landmark, Ollur bakeries,
 *    and Ollur Railway Overbridge (ROB) approach granite wingwalls & commercial edge.
 *  - Paliyekkara Toll Plaza Surroundings: GIPL/NHAI 2-storey Toll Admin Complex, service canopies,
 *    highway family restaurants, toll-side tea/snack shops, paved lorry parking bay with parked
 *    national-permit wooden-body lorries, tall highway flex hoardings, and lush avenue trees
 *    cleanly outside the preserved 12-lane Paliyekkara Toll Plaza & S-curve flare.
 *  - Kodakara: compact junction commercial arcades, junction signage, and highway frontage.
 *  - Chalakudy: PBR Chalakudy South Bus Bay (raised granite platform, tactile yellow strip,
 *    pitched Mangalore clay-tile canopy, passenger benches, KSRTC/Private bus board), Chalakudy
 *    commercial strip (furniture/tiles showrooms, lodges), and covered Chalakudy Timber Yards.
 *  - Kurumali & Chalakudy River Bridges Surroundings: sloping stone bank revetments, dense
 *    coconut palm & giant bamboo groves on all 4 riverbanks, moored wooden Vallam boats, and
 *    river name boards cleanly outside the preserved bridges & flowing water channels.
 *  - NH 544 Highway Scenery: service-road frontage showrooms, highway hotels, tall double-sided
 *    flex hoardings, mahogany & rain-tree avenues, and unobstructed Perambra Fuel Station (2315, -4040).
 */
internal object KeralaZone3KitBuilder {

    const val MODEL_OLLUR_CHURCH = "z3_ollur_church_landmark"
    const val MODEL_OLLUR_ROB_WINGWALL = "z3_ollur_rob_wingwall"
    const val MODEL_OLLUR_BAKERY_ARCADE = "z3_ollur_bakery_arcade"
    const val MODEL_PALIYEKKARA_TOLL_OFFICE = "z3_paliyekkara_toll_office"
    const val MODEL_PALIYEKKARA_SERVICE_CANOPY = "z3_paliyekkara_service_canopy"
    const val MODEL_PALIYEKKARA_HIGHWAY_HOTEL = "z3_paliyekkara_highway_hotel"
    const val MODEL_PALIYEKKARA_PARKED_LORRY = "z3_paliyekkara_parked_lorry"
    const val MODEL_NH544_FLEX_HOARDING = "z3_nh544_flex_hoarding"
    const val MODEL_NH544_SHOWROOM = "z3_nh544_showroom_block"
    const val MODEL_CHALAKUDY_BUS_BAY = "z3_chalakudy_south_bus_bay"
    const val MODEL_CHALAKUDY_TIMBER_YARD = "z3_chalakudy_timber_yard"
    const val MODEL_RIVER_REVETMENT = "z3_river_revetment_bank"
    const val MODEL_RIVER_VALLAM_BOAT = "z3_river_moored_vallam"

    // Preserved Perambra Fuel Station center (ThrissurFuelStationSystem.kt)
    private const val PERAMBRA_FUEL_X = 2315.0f
    private const val PERAMBRA_FUEL_Z = -4040.0f

    fun buildAllZone3Models(): Map<String, SceneryModelAsset> {
        val out = LinkedHashMap<String, SceneryModelAsset>(16)
        out[MODEL_OLLUR_CHURCH] = buildOllurChurch()
        out[MODEL_OLLUR_ROB_WINGWALL] = buildOllurRobWingwall()
        out[MODEL_OLLUR_BAKERY_ARCADE] = buildOllurBakeryArcade()
        out[MODEL_PALIYEKKARA_TOLL_OFFICE] = buildPaliyekkaraTollOffice()
        out[MODEL_PALIYEKKARA_SERVICE_CANOPY] = buildPaliyekkaraServiceCanopy()
        out[MODEL_PALIYEKKARA_HIGHWAY_HOTEL] = buildPaliyekkaraHighwayHotel()
        out[MODEL_PALIYEKKARA_PARKED_LORRY] = buildPaliyekkaraParkedLorry()
        out[MODEL_NH544_FLEX_HOARDING] = buildNh544FlexHoarding()
        out[MODEL_NH544_SHOWROOM] = buildNh544Showroom()
        out[MODEL_CHALAKUDY_BUS_BAY] = buildChalakudySouthBusBay()
        out[MODEL_CHALAKUDY_TIMBER_YARD] = buildChalakudyTimberYard()
        out[MODEL_RIVER_REVETMENT] = buildRiverRevetment()
        out[MODEL_RIVER_VALLAM_BOAT] = buildRiverMooredVallam()
        return out
    }

    fun appendZone3Placements(
        roads: List<ThrissurOsmRoad>,
        outInstances: MutableList<SceneryInstance>,
        outObbs: MutableList<ObbObstacleInput>,
        outCircles: MutableList<CircleObstacleInput>,
        isRoadClear: (Float, Float, Float) -> Boolean,
        registerOcc: (Float, Float, Float, Boolean) -> Unit
    ) {
        val rng = DeterministicRng(30260544L)
        val nhNorth = roads.find { it.id == "ROAD_NH544_MANNUTHY_TO_PALIYEKKARA" }
        val nhSouth = roads.find { it.id == "ROAD_NH544_PALIYEKKARA_TO_CHALAKUDY" }
        val ollurRd = roads.find { it.id == "ROAD_SAKTHAN_TO_OLLUR" }

        fun isClearOfFuel(x: Float, z: Float, extraR: Float = 46f): Boolean =
            hypot(x - PERAMBRA_FUEL_X, z - PERAMBRA_FUEL_Z) > extraR

        fun isInNh544ServiceRoadBand(z: Float): Boolean =
            (z in -1280f..-660f && abs(z - (-927f)) > 36f) ||
                (z in -2095f..-1945f) ||
                (z in -2880f..-2405f) ||
                (z in -3820f..-3120f) ||
                (z in -4805f..-4260f)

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

        fun placeAlongNh544AtZ(
            road: ThrissurOsmRoad?,
            targetZ: Float,
            sideSign: Float,
            extraClearance: Float,
            modelId: String,
            halfX: Float,
            halfZ: Float,
            scale: Float,
            label: String,
            signLayer: Int = -1,
            signHeightY: Float = 4.2f
        ) {
            val r = road ?: return
            val f = r.frames.minByOrNull { abs(it.pos.z - targetZ) } ?: return
            if (abs(f.pos.z - targetZ) > 35f) return
            // Step cleanly OUTSIDE the 5.5m service roads where service roads exist!
            val serviceRoadClear = if (isInNh544ServiceRoadBand(f.pos.z)) 11.2f else 3.8f
            val off = f.halfWidthM + serviceRoadClear + extraClearance + halfZ * scale
            val px = f.pos.x + f.right.x * sideSign * off
            val pz = f.pos.z + f.right.z * sideSign * off
            if (!isRoadClear(px, pz, maxOf(halfX, halfZ) * 0.65f + 2.0f)) return
            if (!isClearOfFuel(px, pz, 48f)) return
            val faceX = -f.right.x * sideSign
            val faceZ = -f.right.z * sideSign
            val signYaw = atan2(faceX, -faceZ)
            val isPlusZFront = modelId == MODEL_OLLUR_BAKERY_ARCADE ||
                modelId == MODEL_PALIYEKKARA_HIGHWAY_HOTEL ||
                modelId == MODEL_CHALAKUDY_TIMBER_YARD
            val yaw = if (isPlusZFront) atan2(-faceX, faceZ) else signYaw
            val cosY = cos(yaw); val sinY = sin(yaw)
            val hx = halfX * scale; val hz = halfZ * scale
            for (k in outObbs.indices) {
                val o = outObbs[k]
                if (KeralaGroundHeightSampler.obbsOverlap2D(px, pz, cosY, sinY, hx, hz, o.cx, o.cz, o.cosYaw, o.sinYaw, o.halfX, o.halfZ, 0.05f)) {
                    return
                }
            }
            val baseY = KeralaGroundHeightSampler.sampleBuildingBaseY(px, pz, hx, hz, yaw)
            outInstances.add(SceneryInstance(modelId, px, baseY, pz, yaw, scale))
            addSolidObb(px, pz, hx, hz, yaw, label)
            if (signLayer >= 0) {
                val (frontExtent, clearSignY) = when (modelId) {
                    MODEL_OLLUR_BAKERY_ARCADE -> 4.715f to 3.21f
                    MODEL_PALIYEKKARA_HIGHWAY_HOTEL -> 5.715f to 3.54f
                    MODEL_CHALAKUDY_TIMBER_YARD -> 3.165f to 3.64f
                    MODEL_NH544_SHOWROOM -> 5.215f to 3.72f
                    else -> (halfZ + 0.35f) to signHeightY
                }
                val sx = px + faceX * (frontExtent * scale)
                val sz = pz + faceZ * (frontExtent * scale)
                val signModel = when (signLayer) {
                    SignAtlasLayers.Z3_SIGN_OLLUR_CHURCH_TOWN,
                    SignAtlasLayers.Z3_SIGN_PALIYEKKARA_TOLL_ADMIN,
                    SignAtlasLayers.Z3_SIGN_PALIYEKKARA_LORRY_BAY,
                    SignAtlasLayers.Z3_SIGN_KODAKARA_JUNCTION,
                    SignAtlasLayers.Z3_SIGN_KURUMALI_CHALAKUDY_RIVER ->
                        KeralaScenerySignBaker.freestandingBoardModelId(signLayer)
                    SignAtlasLayers.Z3_SIGN_CHALAKUDY_BUS_BAY ->
                        KeralaScenerySignBaker.busStopBoardModelId(signLayer)
                    else -> KeralaScenerySignBaker.streetFasciaModelId(signLayer)
                }
                val isFreestanding = signModel.startsWith("sign_board_")
                val sy = if (isFreestanding) KeralaGroundHeightSampler.samplePropBaseY(sx, sz) else baseY + clearSignY * scale
                val wScale = if (signModel.startsWith(KeralaScenerySignBaker.STREET_FASCIA_PREFIX)) {
                    ((halfX * 2f * 0.88f) / 6.2f).coerceAtMost(1.35f)
                } else 1.0f
                val panelScale = if (isFreestanding) 1.0f else scale
                val panelHalfWidth = if (signModel.startsWith(KeralaScenerySignBaker.STREET_FASCIA_PREFIX)) 3.1f * wScale * panelScale else 1f
                outInstances.add(SceneryInstance(
                    signModel, sx, sy, sz, signYaw, panelScale,
                    halfX = panelHalfWidth, staticWidthScale = wScale
                ))
            }
        }

        // =====================================================================
        // 1. OLLUR: CHURCH LANDMARK, BAKERIES, TOWN EDGE & OLLUR ROB APPROACHES
        // =====================================================================
        // Prominent Ollur St. Anthony's-inspired Church landmark visible from Sakthan->Ollur & NH 544 Ollur curve!
        val ollurChurchPos = Pair(512.0f, -972.0f)
        if (isRoadClear(ollurChurchPos.first, ollurChurchPos.second, 12.5f)) {
            val cy = KeralaGroundHeightSampler.sampleBuildingBaseY(ollurChurchPos.first, ollurChurchPos.second, 9.6f, 13.8f, 0.15f)
            outInstances.add(SceneryInstance(MODEL_OLLUR_CHURCH, ollurChurchPos.first, cy, ollurChurchPos.second, 0.15f, 1.0f))
            addSolidObb(ollurChurchPos.first, ollurChurchPos.second, 9.6f, 13.8f, 0.15f, "Ollur Forane Church")
            outInstances.add(
                SceneryInstance(
                    KeralaScenerySignBaker.freestandingBoardModelId(SignAtlasLayers.Z3_SIGN_OLLUR_CHURCH_TOWN),
                    524.0f, KeralaGroundHeightSampler.samplePropBaseY(524.0f, -952.0f), -952.0f, 0.15f, 1.05f
                )
            )
        }
        // Ollur Royal Bakeries & commercial arcades along Sakthan->Ollur town end & NH 544 Ollur edge
        if (ollurRd != null && ollurRd.frames.size > 16) {
            val endDist = ollurRd.frames.last().cumulativeDist
            for ((dBack, side) in listOf(45f to 1f, 88f to -1f, 138f to 1f)) {
                val f = ollurRd.frames.minByOrNull { abs(it.cumulativeDist - (endDist - dBack)) } ?: continue
                val px = f.pos.x + f.right.x * side * (f.halfWidthM + 7.2f)
                val pz = f.pos.z + f.right.z * side * (f.halfWidthM + 7.2f)
                if (!isRoadClear(px, pz, 5.2f)) continue
                val signYaw = atan2(-f.right.x * side, f.right.z * side)
                val yaw = atan2(f.right.x * side, -f.right.z * side)
                val py = KeralaGroundHeightSampler.sampleBuildingBaseY(px, pz, 6.0f, 4.4f, yaw)
                outInstances.add(SceneryInstance(MODEL_OLLUR_BAKERY_ARCADE, px, py, pz, yaw, 1.0f))
                addSolidObb(px, pz, 6.0f, 4.4f, yaw, "Ollur Bakery Arcade")
                val sx = px - f.right.x * side * 4.715f
                val sz = pz - f.right.z * side * 4.715f
                outInstances.add(SceneryInstance(
                    KeralaScenerySignBaker.streetFasciaModelId(SignAtlasLayers.Z3_SIGN_OLLUR_BAKERY),
                    sx, py + 3.21f, sz, signYaw, 1.0f, halfX = 4.185f, staticWidthScale = 1.35f
                ))
            }
        }
        // Ollur NH 544 town edge bakeries & showrooms approaching Ollur ROB
        placeAlongNh544AtZ(nhNorth, -1140f, 1f, 2.2f, MODEL_OLLUR_BAKERY_ARCADE, 6.0f, 4.4f, 1.0f, "Ollur NH Bakery", SignAtlasLayers.Z3_SIGN_OLLUR_BAKERY, 3.85f)
        placeAlongNh544AtZ(nhNorth, -1220f, -1f, 2.5f, MODEL_NH544_SHOWROOM, 8.4f, 5.4f, 1.0f, "Ollur Highway Showroom", SignAtlasLayers.SHOP_OLLUR_TIMBER_SAW, 4.3f)

        // Ollur ROB Approach Embankment Retaining Wingwalls (North ramp Z=-1368..-1342, South ramp Z=-1492..-1518)
        for (rz in floatArrayOf(-1358f, -1374f, -1486f, -1502f)) {
            val robX = Zone3Nh544SouthRenderer.ollurRobCenterXAt(rz)
            for (side in floatArrayOf(-1f, 1f)) {
                val wx = robX + side * 18.2f
                if (isRoadClear(wx, rz, 3.2f)) {
                    val yaw = if (side > 0f) -PI.toFloat() * 0.5f else PI.toFloat() * 0.5f
                    outInstances.add(SceneryInstance(MODEL_OLLUR_ROB_WINGWALL, wx, KeralaGroundHeightSampler.sampleGroundY(wx, rz), rz, yaw, 1.0f))
                }
            }
        }

        // =====================================================================
        // 2. PALIYEKKARA TOLL PLAZA SURROUNDINGS (X = 999.5, Z = -1806.0)
        //    Toll Admin Offices, Service Canopies, Highway Hotels, Shops, Lorry Parking Bay,
        //    Flex Hoardings & Avenue Trees (100% OUTSIDE the 80.4m toll plaza & flare!)
        // =====================================================================
        val tollX = Zone3Nh544SouthRenderer.TOLL_CENTER_X
        val tollZ = Zone3Nh544SouthRenderer.TOLL_CENTER_Z

        // GIPL / NHAI 2-Storey Toll Admin Office on West plaza terrace (X = 944, Z = -1806 -> 55.5m from center, 15.3m outside toll apron!)
        if (isRoadClear(tollX - 55.5f, tollZ, 9.0f)) {
            val ox = tollX - 55.5f
            val oy = KeralaGroundHeightSampler.sampleBuildingBaseY(ox, tollZ, 6.2f, 9.8f, PI.toFloat() * 0.5f)
            outInstances.add(SceneryInstance(MODEL_PALIYEKKARA_TOLL_OFFICE, ox, oy, tollZ, PI.toFloat() * 0.5f, 1.05f))
            addSolidObb(ox, tollZ, 6.2f, 9.8f, PI.toFloat() * 0.5f, "Paliyekkara Toll Admin Office")
            outInstances.add(
                SceneryInstance(
                    KeralaScenerySignBaker.freestandingBoardModelId(SignAtlasLayers.Z3_SIGN_PALIYEKKARA_TOLL_ADMIN),
                    ox + 8.5f, KeralaGroundHeightSampler.samplePropBaseY(ox + 8.5f, tollZ + 14.0f), tollZ + 14.0f, PI.toFloat() * 0.5f, 1.15f
                )
            )
        }
        // East Side Toll Support / Patrol & Ambulance Service Canopy + Snack Shops (X = 1056, Z = -1806)
        if (isRoadClear(tollX + 56.5f, tollZ, 7.5f)) {
            val ex = tollX + 56.5f
            val ey1 = KeralaGroundHeightSampler.sampleBuildingBaseY(ex, tollZ, 5.2f, 8.2f, -PI.toFloat() * 0.5f)
            outInstances.add(SceneryInstance(MODEL_PALIYEKKARA_SERVICE_CANOPY, ex, ey1, tollZ, -PI.toFloat() * 0.5f, 1.05f))
            addSolidObb(ex, tollZ, 5.2f, 8.2f, -PI.toFloat() * 0.5f, "Paliyekkara Service Canopy")
            val ey2 = KeralaGroundHeightSampler.sampleBuildingBaseY(ex, tollZ - 26.0f, 4.8f, 7.4f, -PI.toFloat() * 0.5f)
            outInstances.add(SceneryInstance(MODEL_PALIYEKKARA_SERVICE_CANOPY, ex, ey2, tollZ - 26.0f, -PI.toFloat() * 0.5f, 0.92f))
            addSolidObb(ex, tollZ - 26.0f, 4.8f, 7.4f, -PI.toFloat() * 0.5f, "Paliyekkara Toll Shops")
        }

        // Highway Family Restaurants / Hotels on both North & South Paliyekkara approaches
        placeAlongNh544AtZ(nhNorth, -1625f, 1f, 3.5f, MODEL_PALIYEKKARA_HIGHWAY_HOTEL, 8.8f, 5.8f, 1.02f, "Paliyekkara Highway Hotel North", SignAtlasLayers.Z3_SIGN_PALIYEKKARA_HIGHWAY_HOTEL, 4.3f)
        placeAlongNh544AtZ(nhNorth, -1660f, -1f, 3.5f, MODEL_PALIYEKKARA_HIGHWAY_HOTEL, 8.8f, 5.8f, 0.98f, "Paliyekkara Family Restaurant", SignAtlasLayers.SHOP_HOTEL_MEALS, 4.2f)
        placeAlongNh544AtZ(nhSouth, -1968f, -1f, 3.5f, MODEL_PALIYEKKARA_HIGHWAY_HOTEL, 8.8f, 5.8f, 1.0f, "Paliyekkara Highway Hotel South", SignAtlasLayers.Z3_SIGN_PALIYEKKARA_HIGHWAY_HOTEL, 4.3f)

        // Paliyekkara Highway Lorry Parking & Driver Rest Bay (West of South Toll Approach: X ~ 942..954, Z ~ -1910..-1852)
        val lorrySpots = listOf(
            Triple(tollX - 53.0f, tollZ - 54.0f, 0.12f),
            Triple(tollX - 53.0f, tollZ - 70.0f, 0.08f),
            Triple(tollX - 53.0f, tollZ - 86.0f, -0.05f),
            Triple(tollX - 42.0f, tollZ - 98.0f, 0.18f),
            Triple(tollX + 54.0f, tollZ + 52.0f, PI.toFloat() - 0.12f),
            Triple(tollX + 54.0f, tollZ + 68.0f, PI.toFloat() + 0.08f)
        )
        for ((lx, lz, lyaw) in lorrySpots) {
            if (isRoadClear(lx, lz, 4.8f)) {
                outInstances.add(SceneryInstance(MODEL_PALIYEKKARA_PARKED_LORRY, lx, KeralaGroundHeightSampler.samplePropBaseY(lx, lz), lz, lyaw, 1.0f))
                addSolidObb(lx, lz, 1.55f, 4.6f, lyaw, "Paliyekkara Parked Lorry")
            }
        }
        if (isRoadClear(tollX - 44.0f, tollZ - 44.0f, 2.5f)) {
            outInstances.add(
                SceneryInstance(
                    KeralaScenerySignBaker.freestandingBoardModelId(SignAtlasLayers.Z3_SIGN_PALIYEKKARA_LORRY_BAY),
                    tollX - 44.0f, KeralaGroundHeightSampler.samplePropBaseY(tollX - 44.0f, tollZ - 44.0f), tollZ - 44.0f, 0.35f, 1.15f
                )
            )
        }

        // Lush shade trees framing Paliyekkara Toll Plaza outer perimeter (rain trees, mahogany, coconut)
        val tollPerimeterTrees = listOf(
            Triple(tollX - 66f, tollZ + 32f, "rain_tree"),
            Triple(tollX - 68f, tollZ + 8f, "mahogany"),
            Triple(tollX - 68f, tollZ - 28f, "rain_tree"),
            Triple(tollX - 66f, tollZ - 64f, "coconut_palm"),
            Triple(tollX + 68f, tollZ + 28f, "rain_tree"),
            Triple(tollX + 70f, tollZ - 4f, "mahogany"),
            Triple(tollX + 68f, tollZ - 42f, "coconut_palm"),
            Triple(tollX + 66f, tollZ - 76f, "rain_tree")
        )
        for ((idx, t) in tollPerimeterTrees.withIndex()) {
            if (isRoadClear(t.first, t.second, 6.0f)) {
                outInstances.add(
                    SceneryInstance(
                        KeralaTreeSpeciesCatalog.modelId(t.third, idx % 4),
                        t.first, KeralaGroundHeightSampler.sampleTreeBaseY(t.first, t.second), t.second, rng.range(0f, 6.283f), rng.range(1.05f, 1.28f)
                    )
                )
            }
        }

        // =====================================================================
        // 3. KODAKARA COMPACT JUNCTION (2016, -3437)
        // =====================================================================
        placeAlongNh544AtZ(nhSouth, -3370f, 1f, 2.2f, MODEL_NH544_SHOWROOM, 8.4f, 5.4f, 0.96f, "Kodakara Commercial Arcade", SignAtlasLayers.SHOP_KODAKARA_FARM_FERT, 4.3f)
        placeAlongNh544AtZ(nhSouth, -3425f, -1f, 2.2f, MODEL_OLLUR_BAKERY_ARCADE, 6.0f, 4.4f, 1.0f, "Kodakara Junction Corner", SignAtlasLayers.SHOP_COOP_BANK_ATM, 3.85f)
        placeAlongNh544AtZ(nhSouth, -3495f, 1f, 2.5f, MODEL_PALIYEKKARA_HIGHWAY_HOTEL, 8.8f, 5.8f, 0.94f, "Kodakara Highway Hotel", SignAtlasLayers.SHOP_HOTEL_MEALS, 4.2f)
        if (nhSouth != null) {
            val kf = nhSouth.frames.minByOrNull { abs(it.pos.z - (-3402f)) }
            if (kf != null) {
                val sx = kf.pos.x + kf.right.x * (kf.halfWidthM + 13.0f)
                val sz = kf.pos.z + kf.right.z * (kf.halfWidthM + 13.0f)
                if (isRoadClear(sx, sz, 2.4f)) {
                    outInstances.add(
                        SceneryInstance(
                            KeralaScenerySignBaker.freestandingBoardModelId(SignAtlasLayers.Z3_SIGN_KODAKARA_JUNCTION),
                            sx, KeralaGroundHeightSampler.samplePropBaseY(sx, sz), sz, atan2(-kf.tangent.x, -kf.tangent.z), 1.15f
                        )
                    )
                }
            }
        }

        // =====================================================================
        // 4. CHALAKUDY: SOUTH BUS BAY, COMMERCIAL STRIP & TIMBER YARDS
        // =====================================================================
        // Curated PBR Chalakudy South Bus Bay on East side of NH 544 South (X = 2628.0, Z = -5365.0 — 32m East of highway centerline, 100% clear!)
        val bayX = Zone3Nh544SouthRenderer.CHALAKUDY_TERM_X + 28.5f
        val bayZ = Zone3Nh544SouthRenderer.CHALAKUDY_TERM_Z
        if (isRoadClear(bayX, bayZ, 9.0f)) {
            val bayY = KeralaGroundHeightSampler.sampleBuildingBaseY(bayX, bayZ, 4.5f, 22.0f, PI.toFloat() * 0.5f)
            outInstances.add(SceneryInstance(MODEL_CHALAKUDY_BUS_BAY, bayX, bayY, bayZ, PI.toFloat() * 0.5f, 1.0f))
            addSolidObb(bayX, bayZ, 4.5f, 22.0f, 0.0f, "Chalakudy South Bus Bay")
            outInstances.add(
                SceneryInstance(
                    KeralaScenerySignBaker.cinemaHoardingModelId(SignAtlasLayers.Z3_SIGN_CHALAKUDY_BUS_BAY),
                    bayX - 4.95f, bayY + 4.35f, bayZ, -PI.toFloat() * 0.5f, 1.35f
                )
            )
            // Bus bay side KSRTC/Private route boards
            outInstances.add(
                SceneryInstance(
                    KeralaScenerySignBaker.busStopBoardModelId(SignAtlasLayers.Z3_SIGN_CHALAKUDY_BUS_BAY),
                    bayX - 4.95f, bayY + 3.25f, bayZ + 14.0f, -PI.toFloat() * 0.5f, 1.05f
                )
            )
            outInstances.add(
                SceneryInstance(
                    KeralaScenerySignBaker.busStopBoardModelId(SignAtlasLayers.Z3_SIGN_CHALAKUDY_BUS_BAY),
                    bayX - 4.95f, bayY + 3.25f, bayZ - 14.0f, -PI.toFloat() * 0.5f, 1.05f
                )
            )
        }
        // Chalakudy Commercial Strip opposite Bus Bay (West side, sideSign = +1f) & North approach to Chalakudy River Bridge
        placeAlongNh544AtZ(nhSouth, -5345f, 1f, 3.2f, MODEL_NH544_SHOWROOM, 8.4f, 5.4f, 1.02f, "Chalakudy Furniture Showroom", SignAtlasLayers.SHOP_CHALAKUDY_FURNITURE, 4.3f)
        placeAlongNh544AtZ(nhSouth, -5382f, 1f, 3.2f, MODEL_PALIYEKKARA_HIGHWAY_HOTEL, 8.8f, 5.8f, 0.98f, "Chalakudy Tourist Lodge & Meals", SignAtlasLayers.SHOP_TOURIST_LODGE, 4.2f)
        placeAlongNh544AtZ(nhSouth, -4640f, 1f, 2.8f, MODEL_NH544_SHOWROOM, 8.4f, 5.4f, 1.0f, "Chalakudy North Showroom", SignAtlasLayers.SHOP_CHALAKUDY_FURNITURE, 4.3f)
        placeAlongNh544AtZ(nhSouth, -4725f, -1f, 2.8f, MODEL_CHALAKUDY_TIMBER_YARD, 8.6f, 5.8f, 1.0f, "Chalakudy River Timber Depot", SignAtlasLayers.Z3_SIGN_CHALAKUDY_TIMBER_YARD, 3.7f)
        placeAlongNh544AtZ(nhSouth, -5295f, 1f, 3.4f, MODEL_CHALAKUDY_TIMBER_YARD, 8.6f, 5.8f, 1.0f, "Chalakudy South Timber Yard", SignAtlasLayers.Z3_SIGN_CHALAKUDY_TIMBER_YARD, 3.7f)

        // =====================================================================
        // 5. KURUMALI & CHALAKUDY RIVER BRIDGES SURROUNDINGS:
        //    RIVERBANK STONE REVETMENTS, MOORED VALLAM BOATS, COCONUT & BAMBOO GROVES!
        // =====================================================================
        fun furnishRiverBanks(
            centerX: Float,
            northBankZ: Float,
            southBankZ: Float,
            halfSpanX: Float,
            labelPrefix: String
        ) {
            // North & South bank revetments cleanly outside bridge piers (|x - centerX| >= 22m)
            var rx = centerX - halfSpanX
            var rIdx = 0
            while (rx <= centerX + halfSpanX) {
                rIdx++
                if (abs(rx - centerX) > 22.0f) {
                    // North bank facing South (-Z -> yaw = PI)
                    if (isRoadClear(rx, northBankZ + 2.5f, 6.0f)) {
                        outInstances.add(SceneryInstance(MODEL_RIVER_REVETMENT, rx, KeralaGroundHeightSampler.sampleGroundY(rx, northBankZ + 2.5f), northBankZ + 2.5f, PI.toFloat(), 1.15f))
                    }
                    // South bank facing North (+Z -> yaw = 0)
                    if (isRoadClear(rx, southBankZ - 2.5f, 6.0f)) {
                        outInstances.add(SceneryInstance(MODEL_RIVER_REVETMENT, rx, KeralaGroundHeightSampler.sampleGroundY(rx, southBankZ - 2.5f), southBankZ - 2.5f, 0.0f, 1.15f))
                    }

                    // Dense riverside Coconut Palm + Giant Bamboo + Banana groves along BOTH riverbanks!
                    for (bankPair in arrayOf(Pair(northBankZ + 7.5f, 1f), Pair(southBankZ - 7.5f, -1f))) {
                        val bz0 = bankPair.first
                        val dir = bankPair.second
                        for (row in 0 until 2) {
                            val tx = rx + rng.range(-7.0f, 7.0f)
                            val tz = bz0 + dir * (row * 11.5f + rng.range(0f, 4.5f))
                            if (!isRoadClear(tx, tz, 6.2f) || KeralaGroundHeightSampler.isOverBridgeEmbankmentOrWater(tx, tz, 1.5f)) continue
                            val sp = when ((rIdx + row) % 5) {
                                0, 1 -> "coconut_palm"
                                2, 3 -> "bamboo"
                                else -> "banana_tree"
                            }
                            outInstances.add(
                                SceneryInstance(
                                    KeralaTreeSpeciesCatalog.modelId(sp, (rIdx + row) % 4),
                                    tx, KeralaGroundHeightSampler.sampleTreeBaseY(tx, tz), tz, rng.range(0f, 6.283f), rng.range(0.98f, 1.32f),
                                    leanX = rng.range(-0.08f, 0.08f),
                                    leanZ = -dir * rng.range(0.03f, 0.12f)
                                )
                            )
                        }
                        val fnx = rx + 4f
                        val fnz = bz0 - dir * 1.0f
                        if (rIdx % 2 == 0 && isRoadClear(fnx, fnz, 3.5f) && !KeralaGroundHeightSampler.isOverBridgeEmbankmentOrWater(fnx, fnz, 1.0f)) {
                            outInstances.add(
                                SceneryInstance(
                                    KeralaTreeMeshGenerator.MODEL_FERN_CLUSTER,
                                    fnx, KeralaGroundHeightSampler.samplePropBaseY(fnx, fnz), fnz, rng.range(0f, 6.28f), 1.45f
                                )
                            )
                        }
                    }

                    // Moored Kerala wooden Vallam boats resting along the sandy water edge!
                    if (rIdx % 4 == 1 && abs(rx - centerX) in 34f..145f) {
                        outInstances.add(
                            SceneryInstance(
                                MODEL_RIVER_VALLAM_BOAT,
                                rx, 0.10f, northBankZ - 3.2f,
                                0.35f + rng.range(-0.25f, 0.25f), 1.0f
                            )
                        )
                        outInstances.add(
                            SceneryInstance(
                                MODEL_RIVER_VALLAM_BOAT,
                                rx + 12f, 0.10f, southBankZ + 3.2f,
                                PI.toFloat() - 0.30f + rng.range(-0.25f, 0.25f), 1.0f
                            )
                        )
                    }
                }
                rx += 22.0f
            }
            // River bridge welcome/environmental board cleanly on North-East approach
            val signX = centerX + 19.5f
            val signZ = northBankZ + 28.0f
            if (isRoadClear(signX, signZ, 2.5f)) {
                outInstances.add(
                    SceneryInstance(
                        KeralaScenerySignBaker.freestandingBoardModelId(SignAtlasLayers.Z3_SIGN_KURUMALI_CHALAKUDY_RIVER),
                        signX, KeralaGroundHeightSampler.samplePropBaseY(signX, signZ), signZ, 0f, 1.15f
                    )
                )
            }
        }

        // Kurumali River (Puthukkad): water Z = -2315..-2185
        furnishRiverBanks(
            centerX = Zone3Nh544SouthRenderer.KURUMALI_CENTER_X,
            northBankZ = -2183f,
            southBankZ = -2317f,
            halfSpanX = 185f,
            labelPrefix = "Kurumali"
        )
        // Chalakudy River (280m Major Bridge): water Z = -5175..-4905
        furnishRiverBanks(
            centerX = Zone3Nh544SouthRenderer.CHALAKUDY_CENTER_X,
            northBankZ = -4903f,
            southBankZ = -5177f,
            halfSpanX = 210f,
            labelPrefix = "Chalakudy"
        )

        // =====================================================================
        // 6. NH 544 HIGHWAY SCENERY: SHOWROOMS, HOTELS, FLEX HOARDINGS,
        //    AND MAHOGANY + RAIN-TREE AVENUES ALONG OPEN STRETCHES
        // =====================================================================
        // Highway Commercial Showrooms & Hotels along NH 544 South service-road stretches
        placeAlongNh544AtZ(nhNorth, -760f, -1f, 2.5f, MODEL_NH544_SHOWROOM, 8.4f, 5.4f, 1.0f, "NH544 Showroom Marathakkara", SignAtlasLayers.Z3_HOARDING_NH544_FURNITURE_TILES, 4.3f)
        placeAlongNh544AtZ(nhSouth, -2560f, 1f, 2.5f, MODEL_NH544_SHOWROOM, 8.4f, 5.4f, 1.0f, "Puthukkad Highway Showroom", SignAtlasLayers.Z3_HOARDING_NH544_FURNITURE_TILES, 4.3f)
        placeAlongNh544AtZ(nhSouth, -2780f, -1f, 2.8f, MODEL_PALIYEKKARA_HIGHWAY_HOTEL, 8.8f, 5.8f, 0.96f, "Nellayi Highway Restaurant", SignAtlasLayers.SHOP_HOTEL_MEALS, 4.2f)
        placeAlongNh544AtZ(nhSouth, -3890f, 1f, 2.5f, MODEL_NH544_SHOWROOM, 8.4f, 5.4f, 1.0f, "Perambra Granite & Tiles", SignAtlasLayers.Z3_HOARDING_NH544_FURNITURE_TILES, 4.3f)
        placeAlongNh544AtZ(nhSouth, -4380f, -1f, 2.5f, MODEL_PALIYEKKARA_HIGHWAY_HOTEL, 8.8f, 5.8f, 0.96f, "Potta Highway Dhaba", SignAtlasLayers.Z3_SIGN_PALIYEKKARA_HIGHWAY_HOTEL, 4.3f)

        // Tall NH 544 Highway Flex Hoardings (with real bilingual hoarding panels mounted at Y = 5.45m!)
        val hoardingSites = listOf(
            Triple(nhNorth, -520f, SignAtlasLayers.Z3_HOARDING_NH544_FURNITURE_TILES),
            Triple(nhNorth, -1040f, SignAtlasLayers.Z1_HOARDING_SWARAJ_SILKS),
            Triple(nhNorth, -1585f, SignAtlasLayers.Z3_SIGN_PALIYEKKARA_HIGHWAY_HOTEL),
            Triple(nhSouth, -1955f, SignAtlasLayers.Z3_HOARDING_NH544_FURNITURE_TILES),
            Triple(nhSouth, -2640f, SignAtlasLayers.Z1_HOARDING_SWARAJ_GOLD),
            Triple(nhSouth, -3260f, SignAtlasLayers.Z3_HOARDING_NH544_FURNITURE_TILES),
            Triple(nhSouth, -3740f, SignAtlasLayers.Z3_SIGN_PALIYEKKARA_HIGHWAY_HOTEL),
            Triple(nhSouth, -4160f, SignAtlasLayers.Z3_HOARDING_NH544_FURNITURE_TILES),
            Triple(nhSouth, -4560f, SignAtlasLayers.Z3_SIGN_CHALAKUDY_BUS_BAY)
        )
        for ((idx, site) in hoardingSites.withIndex()) {
            val (road, hz, signLayer) = site
            val r = road ?: continue
            val f = r.frames.minByOrNull { abs(it.pos.z - hz) } ?: continue
            val side = if (idx % 2 == 0) 1f else -1f
            val servicePad = if (isInNh544ServiceRoadBand(f.pos.z)) 12.2f else 5.2f
            val hx = f.pos.x + f.right.x * side * (f.halfWidthM + servicePad)
            val hzPos = f.pos.z + f.right.z * side * (f.halfWidthM + servicePad)
            if (!isRoadClear(hx, hzPos, 4.0f) || !isClearOfFuel(hx, hzPos, 52f)) continue
            // Angle slightly toward oncoming highway drivers for authentic visibility
            val yaw = atan2(-f.tangent.x - f.right.x * side * 0.45f, -f.tangent.z - f.right.z * side * 0.45f)
            val hy = KeralaGroundHeightSampler.samplePropBaseY(hx, hzPos)
            outInstances.add(SceneryInstance(MODEL_NH544_FLEX_HOARDING, hx, hy, hzPos, yaw, 1.0f))
            val panelOffset = 0.34f
            outInstances.add(SceneryInstance(
                KeralaScenerySignBaker.cinemaHoardingModelId(signLayer),
                hx + sin(yaw) * panelOffset, hy + 5.25f, hzPos - cos(yaw) * panelOffset, yaw, 1.25f
            ))
            outCircles.add(CircleObstacleInput(hx, hzPos, 1.1f, ImpactMaterial.METAL_SIGN_POLE, "NH 544 Hoarding Pylon"))
            registerOcc(hx, hzPos, 3.0f, true)
        }

        // Signature NH 544 Mahogany & Rain-Tree Avenues along open highway stretches (cleanly clear of bridges, toll, fuel & TOWN_CORE)
        val landUseMap = KeralaRoadLandUseMap.buildOrGet(roads)
        for (road in listOfNotNull(nhNorth, nhSouth)) {
            var nextAveDist = 180f
            var aveIdx = 0
            for (f in road.frames) {
                if (f.cumulativeDist < nextAveDist) continue
                nextAveDist = f.cumulativeDist + 34.0f
                aveIdx++
                val z = f.pos.z
                if (f.pos.y > 0.35f) continue // Skip elevated bridge decks/ramps
                if (z in -1940f..-1675f) continue // Skip Paliyekkara toll flare
                if (z in -2390f..-2110f || z in -5250f..-4830f || z in -1535f..-1325f) continue // Skip bridges/ROB
                if (isInNh544ServiceRoadBand(z)) continue // Open stretches only (towns/service roads have commercial frontage)

                for (side in floatArrayOf(-1f, 1f)) {
                    val tx = f.pos.x + f.right.x * side * (f.halfWidthM + 7.2f + rng.range(0f, 2.2f))
                    val tz = f.pos.z + f.right.z * side * (f.halfWidthM + 7.2f + rng.range(0f, 2.2f))
                    if (!isRoadClear(tx, tz, 5.2f) || !isClearOfFuel(tx, tz, 48f)) continue
                    if (KeralaGroundHeightSampler.isOverBridgeEmbankmentOrWater(tx, tz, 2.0f)) continue
                    if (landUseMap.isTownCoreAt(tx, tz)) continue
                    val sp = if ((aveIdx + (if (side > 0f) 1 else 0)) % 2 == 0) "mahogany" else "rain_tree"
                    outInstances.add(
                        SceneryInstance(
                            KeralaTreeSpeciesCatalog.modelId(sp, aveIdx % 4),
                            tx, KeralaGroundHeightSampler.sampleTreeBaseY(tx, tz), tz, rng.range(0f, 6.283f), rng.range(1.02f, 1.28f),
                            leanX = rng.range(-0.05f, 0.05f),
                            leanZ = rng.range(-0.05f, 0.05f)
                        )
                    )
                }
            }
        }
    }

    // =========================================================================
    // 13 CURATED STATIC-MERGED ZONE 3 PBR MODELS
    // =========================================================================
    private fun buildOllurChurch(): SceneryModelAsset {
        val mb = SceneryMeshBuilder(320, 270)
        val whiteMat = SceneryMatFlags.packMat(BuildingAtlasLayers.CHURCH_WHITE_ARCH_GLASS, SceneryMatFlags.ROUGH_RELIEF)
        val creamMat = SceneryMatFlags.packMat(BuildingAtlasLayers.WALL_CREAM_WEATHERED, SceneryMatFlags.ROUGH_RELIEF)
        val roseMat = SceneryMatFlags.packMat(BuildingAtlasLayers.GOTHIC_STAINED_GLASS_ROSE, SceneryMatFlags.EMISSIVE_SIGN)
        val tileMat = SceneryMatFlags.packMat(BuildingAtlasLayers.ROOF_MANGALORE_CLAY_TILE, SceneryMatFlags.ROUGH_RELIEF)
        val goldMat = SceneryMatFlags.packMat(BuildingAtlasLayers.TEMPLE_GOLDEN_COPPER_KALASAM, SceneryMatFlags.GLOSSY_METAL)
        val woodMat = SceneryMatFlags.packMat(BuildingAtlasLayers.TIMBER_LOG_STACK, SceneryMatFlags.ROUGH_RELIEF)
        // Raised granite plinth + Baroque-Kerala nave + pitched Mangalore clay-tile roof + 3-tier central belfry tower
        mb.addTexturedBox(-9.5f, -0.3f, -13.5f, 9.5f, 0.85f, 13.5f, creamMat, uScaleFront = 5f)
        mb.addTexturedBox(-8.4f, 0.85f, -12.0f, 8.4f, 11.4f, 10.5f, whiteMat, uScaleFront = 4f, vScaleFront = 2.5f, uScaleSide = 6f, vScaleSide = 2.5f)
        // Tall arched teak entrance doors & rose window
        mb.addTexturedBox(-2.0f, 0.85f, 10.45f, 2.0f, 5.2f, 10.7f, woodMat)
        mb.addTexturedBox(-1.6f, 7.2f, 10.45f, 1.6f, 10.2f, 10.7f, roseMat)
        addGableRoof(mb, 0f, 11.2f, -0.75f, 9.1f, 11.8f, 4.4f, tileMat)
        // Iconic Ollur Baroque stepped bell tower above facade (+Z = 8.0)
        mb.addTexturedBox(-3.4f, 11.2f, 5.2f, 3.4f, 20.5f, 11.2f, whiteMat, uScaleFront = 2f, vScaleFront = 3f)
        mb.addTexturedBox(-2.4f, 20.5f, 6.2f, 2.4f, 26.8f, 10.2f, whiteMat, uScaleFront = 1.5f, vScaleFront = 2f)
        mb.addTexturedBox(-1.1f, 21.6f, 10.15f, 1.1f, 25.4f, 10.35f, roseMat)
        addPyramidalRoof(mb, 0f, 26.6f, 8.2f, 2.65f, 2.25f, 5.8f, tileMat)
        // Golden pinnacle cross
        mb.addTexturedBox(-0.18f, 32.2f, 8.05f, 0.18f, 35.6f, 8.35f, goldMat)
        mb.addTexturedBox(-1.15f, 34.0f, 8.05f, 1.15f, 34.35f, 8.35f, goldMat)
        val lod0 = mb.build()
        return SceneryModelAsset(MODEL_OLLUR_CHURCH, SceneryAtlasGroup.BUILDINGS_AND_PROPS, 9.8f, 13.8f, 36.0f, lod0, lod0, lod0, lod0MaxDist = 160f, lod1MaxDist = 380f, maxDrawDist = 680f)
    }

    private fun buildOllurRobWingwall(): SceneryModelAsset {
        val mb = SceneryMeshBuilder(120, 96)
        val wallMat = SceneryMatFlags.packMat(BuildingAtlasLayers.KUTHIRAN_STONE_RETAINING_WALL, SceneryMatFlags.ROUGH_RELIEF)
        val copeMat = SceneryMatFlags.packMat(BuildingAtlasLayers.RAILWAY_PLATFORM_GRANITE_TACTILE, SceneryMatFlags.ROUGH_RELIEF)
        mb.addTexturedBox(-8.0f, -0.3f, -1.2f, 8.0f, 4.4f, 1.2f, wallMat, uScaleFront = 5f, vScaleFront = 2f)
        mb.addTexturedBox(-8.2f, 4.35f, -1.35f, 8.2f, 4.80f, 1.35f, copeMat, uScaleFront = 5f)
        val lod0 = mb.build()
        return SceneryModelAsset(MODEL_OLLUR_ROB_WINGWALL, SceneryAtlasGroup.BUILDINGS_AND_PROPS, 8.2f, 1.4f, 4.9f, lod0, lod0, lod0, lod0MaxDist = 140f, lod1MaxDist = 320f, maxDrawDist = 540f)
    }

    private fun buildOllurBakeryArcade(): SceneryModelAsset {
        val mb = SceneryMeshBuilder(200, 170)
        val wallMat = SceneryMatFlags.packMat(BuildingAtlasLayers.WALL_OCHRE_WEATHERED, SceneryMatFlags.ROUGH_RELIEF)
        val winMat = SceneryMatFlags.packMat(BuildingAtlasLayers.WIN_OCHRE_SHUTTER_WOOD, SceneryMatFlags.ROUGH_RELIEF)
        val shopMat = SceneryMatFlags.packMat(BuildingAtlasLayers.SHOPFRONT_GLASS_SHOWROOM, SceneryMatFlags.GLOSSY_METAL)
        val tileMat = SceneryMatFlags.packMat(BuildingAtlasLayers.ROOF_MANGALORE_CLAY_TILE, SceneryMatFlags.ROUGH_RELIEF)
        mb.addTexturedBox(-5.8f, -0.2f, -4.2f, 5.8f, 0.35f, 4.2f, wallMat, uScaleFront = 4f)
        mb.addTexturedBox(-5.6f, 0.35f, -4.0f, 5.6f, 3.65f, 3.8f, shopMat, uScaleFront = 3f, uScaleSide = 2f)
        mb.addTexturedBox(-5.6f, 3.65f, -4.0f, 5.6f, 7.05f, 3.8f, winMat, uScaleFront = 3f, uScaleSide = 2f)
        mb.addTexturedBox(-6.0f, 3.45f, 3.75f, 6.0f, 3.88f, 4.65f, tileMat, uScaleFront = 4f)
        addGableRoof(mb, 0f, 7.00f, -0.1f, 6.25f, 4.45f, 2.25f, tileMat)
        val lod0 = mb.build()
        return SceneryModelAsset(MODEL_OLLUR_BAKERY_ARCADE, SceneryAtlasGroup.BUILDINGS_AND_PROPS, 6.3f, 4.7f, 9.4f, lod0, lod0, lod0, lod0MaxDist = 130f, lod1MaxDist = 290f, maxDrawDist = 480f)
    }

    private fun buildPaliyekkaraTollOffice(): SceneryModelAsset {
        val mb = SceneryMeshBuilder(240, 200)
        val acpMat = SceneryMatFlags.packMat(BuildingAtlasLayers.NH544_TOLL_ADMIN_BLUE_ACP, SceneryMatFlags.GLOSSY_METAL)
        val concreteMat = SceneryMatFlags.packMat(BuildingAtlasLayers.WALL_EXPOSED_CONCRETE_GREY, SceneryMatFlags.ROUGH_RELIEF)
        val roofMat = SceneryMatFlags.packMat(BuildingAtlasLayers.ROOF_FLAT_TARRED_CONCRETE, SceneryMatFlags.ROUGH_RELIEF)
        val steelMat = SceneryMatFlags.packMat(BuildingAtlasLayers.RAILWAY_OHE_GALVANISED_STEEL, SceneryMatFlags.GLOSSY_METAL)
        val tankMat = SceneryMatFlags.packMat(BuildingAtlasLayers.TANK_SINTEX_BLACK_RIBBED, SceneryMatFlags.GLOSSY_METAL)
        // 2-storey GIPL/NHAI Toll Control & Operations Complex + shaded portico + comms antenna mast
        mb.addTexturedBox(-9.2f, -0.25f, -5.8f, 9.2f, 0.55f, 5.8f, concreteMat, uScaleFront = 6f)
        mb.addTexturedBox(-8.9f, 0.55f, -5.4f, 8.9f, 7.85f, 4.6f, acpMat, uScaleFront = 4f, vScaleFront = 2f, uScaleSide = 2.5f, vScaleSide = 2f)
        mb.addTexturedBox(-9.1f, 7.85f, -5.6f, 9.1f, 8.75f, 4.8f, concreteMat, uScaleFront = 5f)
        // Front shaded drop-off porch (+Z)
        mb.addTexturedBox(-4.2f, 3.45f, 4.6f, 4.2f, 3.95f, 7.0f, acpMat, uScaleFront = 2f)
        for (px in floatArrayOf(-3.8f, 3.8f)) {
            mb.addTexturedBox(px - 0.18f, 0.55f, 6.45f, px + 0.18f, 3.50f, 6.80f, steelMat)
        }
        // Rooftop stairwell headhouse, telecom mast & Sintex tank
        mb.addTexturedBox(4.2f, 8.75f, -3.6f, 8.0f, 11.2f, 0.2f, concreteMat)
        mb.addCurvedTube(floatArrayOf(6.1f, 6.1f), floatArrayOf(11.2f, 16.4f), floatArrayOf(-1.7f, -1.7f), floatArrayOf(0.14f, 0.06f), 6, steelMat, capTop = true)
        mb.addCurvedTube(floatArrayOf(-5.5f, -5.5f), floatArrayOf(8.75f, 10.3f), floatArrayOf(-2.0f, -2.0f), floatArrayOf(0.85f, 0.85f), 10, tankMat, capTop = true)
        mb.addTexturedBox(-8.7f, 8.76f, -5.2f, 8.7f, 8.84f, 4.4f, roofMat, uScaleTop = 5f, vScaleTop = 3f)
        val lod0 = mb.build()
        return SceneryModelAsset(MODEL_PALIYEKKARA_TOLL_OFFICE, SceneryAtlasGroup.BUILDINGS_AND_PROPS, 9.4f, 7.2f, 16.6f, lod0, lod0, lod0, lod0MaxDist = 160f, lod1MaxDist = 360f, maxDrawDist = 620f)
    }

    private fun buildPaliyekkaraServiceCanopy(): SceneryModelAsset {
        val mb = SceneryMeshBuilder(170, 140)
        val shedMat = SceneryMatFlags.packMat(BuildingAtlasLayers.BUSSTAND_BLUE_CORRUGATED_SHED, SceneryMatFlags.ROUGH_RELIEF)
        val steelMat = SceneryMatFlags.packMat(BuildingAtlasLayers.RAILWAY_OHE_GALVANISED_STEEL, SceneryMatFlags.GLOSSY_METAL)
        val wallMat = SceneryMatFlags.packMat(BuildingAtlasLayers.WALL_CREAM_WEATHERED, SceneryMatFlags.ROUGH_RELIEF)
        val shopMat = SceneryMatFlags.packMat(BuildingAtlasLayers.GOODS_TEA_CABINET_SACKS, SceneryMatFlags.ROUGH_RELIEF)
        // Highway patrol / ambulance canopy + twin toll-side refreshment kiosks
        mb.addTexturedBox(-7.8f, -0.2f, -4.6f, 7.8f, 0.28f, 4.6f, wallMat, uScaleFront = 5f)
        mb.addTexturedBox(-7.4f, 0.28f, -4.2f, -1.2f, 3.25f, -0.4f, wallMat, uScaleFront = 2f)
        mb.addTexturedBox(-7.0f, 0.28f, -0.45f, -1.6f, 2.35f, -0.25f, shopMat, uScaleFront = 2f)
        for (px in floatArrayOf(-7.2f, 0f, 7.2f)) {
            mb.addTexturedBox(px - 0.14f, 0.28f, 3.65f, px + 0.14f, 4.65f, 3.92f, steelMat)
            mb.addTexturedBox(px - 0.14f, 0.28f, -3.92f, px + 0.14f, 4.65f, -3.65f, steelMat)
        }
        addGableRoof(mb, 0f, 4.60f, 0f, 8.2f, 4.75f, 1.35f, shedMat)
        val lod0 = mb.build()
        return SceneryModelAsset(MODEL_PALIYEKKARA_SERVICE_CANOPY, SceneryAtlasGroup.BUILDINGS_AND_PROPS, 8.4f, 4.9f, 6.2f, lod0, lod0, lod0, lod0MaxDist = 140f, lod1MaxDist = 310f, maxDrawDist = 520f)
    }

    private fun buildPaliyekkaraHighwayHotel(): SceneryModelAsset {
        val mb = SceneryMeshBuilder(230, 190)
        val hotelMat = SceneryMatFlags.packMat(BuildingAtlasLayers.NH544_HIGHWAY_HOTEL_STUCCO, SceneryMatFlags.ROUGH_RELIEF)
        val tileMat = SceneryMatFlags.packMat(BuildingAtlasLayers.ROOF_MANGALORE_CLAY_TILE, SceneryMatFlags.ROUGH_RELIEF)
        val shopMat = SceneryMatFlags.packMat(BuildingAtlasLayers.SHOPFRONT_TILED_ENTRANCE, SceneryMatFlags.GLOSSY_METAL)
        val creamMat = SceneryMatFlags.packMat(BuildingAtlasLayers.WALL_CREAM_WEATHERED, SceneryMatFlags.ROUGH_RELIEF)
        val tankMat = SceneryMatFlags.packMat(BuildingAtlasLayers.TANK_SINTEX_WHITE_SOLAR, SceneryMatFlags.GLOSSY_METAL)
        // 2-storey NH 544 Highway Family Restaurant & Lodge with tiled entry porch & deep dining veranda
        mb.addTexturedBox(-8.6f, -0.25f, -5.2f, 8.6f, 0.45f, 5.4f, creamMat, uScaleFront = 6f)
        mb.addTexturedBox(-8.3f, 0.45f, -4.8f, 8.3f, 3.85f, 3.4f, shopMat, uScaleFront = 4f, uScaleSide = 2.5f)
        mb.addTexturedBox(-8.3f, 3.85f, -4.8f, 8.3f, 7.65f, 3.4f, hotelMat, uScaleFront = 4f, vScaleFront = 1.2f, uScaleSide = 2.5f)
        // Deep front Mangalore tiled entry veranda porch
        for (px in floatArrayOf(-7.8f, -2.6f, 2.6f, 7.8f)) {
            mb.addTexturedBox(px - 0.18f, 0.45f, 4.85f, px + 0.18f, 3.75f, 5.20f, creamMat)
        }
        mb.addTexturedBox(-8.6f, 3.65f, 3.35f, 8.6f, 4.20f, 5.65f, tileMat, uScaleFront = 5f)
        addGableRoof(mb, 0f, 7.60f, -0.7f, 8.9f, 4.65f, 2.55f, tileMat)
        mb.addCurvedTube(floatArrayOf(5.8f, 5.8f), floatArrayOf(7.6f, 9.1f), floatArrayOf(-3.2f, -3.2f), floatArrayOf(0.75f, 0.75f), 8, tankMat, capTop = true)
        val lod0 = mb.build()
        return SceneryModelAsset(MODEL_PALIYEKKARA_HIGHWAY_HOTEL, SceneryAtlasGroup.BUILDINGS_AND_PROPS, 9.0f, 5.8f, 10.3f, lod0, lod0, lod0, lod0MaxDist = 145f, lod1MaxDist = 330f, maxDrawDist = 560f)
    }

    private fun buildPaliyekkaraParkedLorry(): SceneryModelAsset {
        val mb = SceneryMeshBuilder(160, 130)
        val bodyMat = SceneryMatFlags.packMat(BuildingAtlasLayers.LORRY_TRUCK_CARGO_BODY, SceneryMatFlags.ROUGH_RELIEF)
        val cabMat = SceneryMatFlags.packMat(BuildingAtlasLayers.NH544_HIGHWAY_HOTEL_STUCCO, SceneryMatFlags.GLOSSY_METAL)
        val tarpMat = SceneryMatFlags.packMat(BuildingAtlasLayers.BUSSTAND_BLUE_CORRUGATED_SHED, SceneryMatFlags.ROUGH_RELIEF)
        val tyreMat = SceneryMatFlags.packMat(BuildingAtlasLayers.TYRE_STACK_RUBBER, SceneryMatFlags.ROUGH_RELIEF)
        // Classic 9.0m South Indian National Permit Wooden-Body Highway Cargo Lorry
        // Chassis rail + 6 heavy tyres
        mb.addTexturedBox(-1.12f, 0.55f, -4.25f, 1.12f, 1.05f, 4.25f, tyreMat)
        for (wz in floatArrayOf(-3.0f, -1.65f, 2.75f)) {
            for (wx in floatArrayOf(-1.18f, 1.18f)) {
                mb.addTexturedBox(wx - 0.22f, -0.06f, wz - 0.52f, wx + 0.22f, 1.04f, wz + 0.52f, tyreMat)
            }
        }
        // Wooden-plank painted cargo box + arched blue monsoon tarpaulin roof
        mb.addTexturedBox(-1.26f, 1.05f, -4.35f, 1.26f, 3.15f, 1.55f, bodyMat, uScaleFront = 1f, uScaleSide = 3f)
        addGableRoof(mb, 0f, 3.10f, -1.40f, 1.28f, 2.98f, 0.65f, tarpMat)
        // Forward painted Kerala truck cabin + luggage carrier brow
        mb.addTexturedBox(-1.22f, 1.05f, 1.65f, 1.22f, 3.12f, 4.20f, cabMat, uScaleFront = 1f, uScaleSide = 1.2f)
        mb.addTexturedBox(-1.24f, 3.12f, 1.75f, 1.24f, 3.62f, 3.95f, bodyMat)
        val lod0 = mb.build()
        return SceneryModelAsset(MODEL_PALIYEKKARA_PARKED_LORRY, SceneryAtlasGroup.BUILDINGS_AND_PROPS, 1.45f, 4.45f, 3.85f, lod0, lod0, lod0, lod0MaxDist = 120f, lod1MaxDist = 260f, maxDrawDist = 420f)
    }

    private fun buildNh544FlexHoarding(): SceneryModelAsset {
        val mb = SceneryMeshBuilder(120, 96)
        val steelMat = SceneryMatFlags.packMat(BuildingAtlasLayers.RAILWAY_OHE_GALVANISED_STEEL, SceneryMatFlags.GLOSSY_METAL)
        val trussMat = SceneryMatFlags.packMat(BuildingAtlasLayers.TRUSS_SPACEFRAME_STEEL, SceneryMatFlags.GLOSSY_METAL)
        val concMat = SceneryMatFlags.packMat(BuildingAtlasLayers.WALL_EXPOSED_CONCRETE_GREY, SceneryMatFlags.ROUGH_RELIEF)
        // Concrete pedestal + tall steel monopole pylon + steel backing truss frame (pairs with 5.6m sign board at Y=5.25m)
        mb.addTexturedBox(-0.95f, -0.2f, -0.95f, 0.95f, 0.75f, 0.95f, concMat)
        mb.addCurvedTube(floatArrayOf(0f, 0f), floatArrayOf(0.75f, 5.45f), floatArrayOf(0f, 0f), floatArrayOf(0.32f, 0.26f), 8, steelMat, capTop = true)
        mb.addTexturedBox(-3.65f, 5.15f, -0.22f, 3.65f, 8.65f, 0.02f, trussMat, uScaleFront = 4f, vScaleFront = 2f)
        val lod0 = mb.build()
        return SceneryModelAsset(MODEL_NH544_FLEX_HOARDING, SceneryAtlasGroup.BUILDINGS_AND_PROPS, 3.8f, 1.0f, 8.8f, lod0, lod0, lod0, lod0MaxDist = 160f, lod1MaxDist = 340f, maxDrawDist = 560f)
    }

    private fun buildNh544Showroom(): SceneryModelAsset {
        val mb = SceneryMeshBuilder(220, 180)
        val glassMat = SceneryMatFlags.packMat(BuildingAtlasLayers.NH544_SHOWROOM_GLASS_FACADE, SceneryMatFlags.GLOSSY_METAL)
        val wallMat = SceneryMatFlags.packMat(BuildingAtlasLayers.WALL_CREAM_WEATHERED, SceneryMatFlags.ROUGH_RELIEF)
        val cladMat = SceneryMatFlags.packMat(BuildingAtlasLayers.MODERN_SHOWROOM_CLADDING, SceneryMatFlags.GLOSSY_METAL)
        val roofMat = SceneryMatFlags.packMat(BuildingAtlasLayers.ROOF_FLAT_TARRED_CONCRETE, SceneryMatFlags.ROUGH_RELIEF)
        // 3-storey 4-sided NH 544 showroom (glazed front bays framed by heavy concrete piers & weathered side walls — never a hollow glass box!)
        mb.addTexturedBox(-8.4f, -0.25f, -5.2f, 8.4f, 0.45f, 5.2f, roofMat, uScaleFront = 6f)
        mb.addTexturedBox(
            -8.2f, 0.45f, -5.0f, 8.2f, 10.8f, 4.8f,
            matFront = glassMat, matBack = wallMat, matLeft = wallMat, matRight = wallMat, matTop = roofMat, matBottom = roofMat,
            uScaleFront = 3f, vScaleFront = 2.5f, uScaleSide = 3f, vScaleSide = 3f
        )
        // Deep overhanging Kerala monsoon sun-shades & side cladding fins
        for (fy in floatArrayOf(3.85f, 7.25f, 10.65f)) {
            mb.addTexturedBox(-8.55f, fy, -5.15f, 8.55f, fy + 0.35f, 5.35f, cladMat, uScaleFront = 5f)
        }
        mb.addTexturedBox(-8.4f, 10.85f, -5.1f, 8.4f, 11.95f, 5.0f, cladMat, uScaleFront = 5f)
        val lod0 = mb.build()
        return SceneryModelAsset(MODEL_NH544_SHOWROOM, SceneryAtlasGroup.BUILDINGS_AND_PROPS, 8.6f, 5.4f, 12.1f, lod0, lod0, lod0, lod0MaxDist = 150f, lod1MaxDist = 340f, maxDrawDist = 580f)
    }

    private fun buildChalakudySouthBusBay(): SceneryModelAsset {
        val mb = SceneryMeshBuilder(320, 260)
        val platMat = SceneryMatFlags.packMat(BuildingAtlasLayers.RAILWAY_PLATFORM_GRANITE_TACTILE, SceneryMatFlags.ROUGH_RELIEF)
        val tileMat = SceneryMatFlags.packMat(BuildingAtlasLayers.ROOF_MANGALORE_CLAY_TILE, SceneryMatFlags.ROUGH_RELIEF)
        val creamMat = SceneryMatFlags.packMat(BuildingAtlasLayers.WALL_CREAM_WEATHERED, SceneryMatFlags.ROUGH_RELIEF)
        val steelMat = SceneryMatFlags.packMat(BuildingAtlasLayers.RAILWAY_OHE_GALVANISED_STEEL, SceneryMatFlags.GLOSSY_METAL)
        val shopMat = SceneryMatFlags.packMat(BuildingAtlasLayers.SHUTTER_SHOP_OPEN_INTERIOR, SceneryMatFlags.GLOSSY_METAL)
        val woodMat = SceneryMatFlags.packMat(BuildingAtlasLayers.TIMBER_LOG_STACK, SceneryMatFlags.ROUGH_RELIEF)
        // 48m long Chalakudy South Bus Bay (local X = length along highway when yaw = -PI/2, local +Z = facing NH 544 West)
        // Raised granite platform with yellow tactile boarding strip
        mb.addTexturedBox(-23.0f, -0.2f, -4.4f, 23.0f, 0.38f, 4.4f, platMat, uScaleFront = 14f, uScaleTop = 14f, vScaleTop = 3f)
        // Rear passenger shelter & ticket/tea kiosk block
        mb.addTexturedBox(-18.0f, 0.38f, -4.1f, 18.0f, 3.65f, -1.2f, creamMat, uScaleFront = 8f)
        mb.addTexturedBox(-14.0f, 0.38f, -1.25f, 14.0f, 2.95f, -1.05f, shopMat, uScaleFront = 6f)
        // 8 pairs of steel columns supporting pitched Mangalore terracotta clay-tile canopy roof
        for (cx in -20..20 step 5) {
            mb.addTexturedBox(cx - 0.14f, 0.38f, 2.85f, cx + 0.14f, 4.25f, 3.12f, steelMat)
            mb.addTexturedBox(cx - 0.14f, 0.38f, -3.55f, cx + 0.14f, 4.25f, -3.28f, steelMat)
        }
        // Passenger waiting benches along platform
        for (bx in floatArrayOf(-15.5f, -7.5f, 0f, 7.5f, 15.5f)) {
            mb.addTexturedBox(bx - 1.4f, 0.38f, 0.65f, bx + 1.4f, 0.92f, 1.25f, woodMat, uScaleFront = 2f)
        }
        // Iconic Kerala pitched Mangalore clay-tile bus bay canopy roof
        addGableRoof(mb, 0f, 4.18f, -0.2f, 23.8f, 4.65f, 2.25f, tileMat)
        val lod0 = mb.build()
        return SceneryModelAsset(MODEL_CHALAKUDY_BUS_BAY, SceneryAtlasGroup.BUILDINGS_AND_PROPS, 24.0f, 4.9f, 6.6f, lod0, lod0, lod0, lod0MaxDist = 160f, lod1MaxDist = 360f, maxDrawDist = 640f)
    }

    private fun buildChalakudyTimberYard(): SceneryModelAsset {
        val mb = SceneryMeshBuilder(220, 180)
        val logMat = SceneryMatFlags.packMat(BuildingAtlasLayers.TIMBER_LOG_STACK, SceneryMatFlags.ROUGH_RELIEF)
        val latMat = SceneryMatFlags.packMat(BuildingAtlasLayers.WALL_LATERITE_TERRACOTTA, SceneryMatFlags.ROUGH_RELIEF)
        val tinMat = SceneryMatFlags.packMat(BuildingAtlasLayers.ROOF_CORRUGATED_TIN, SceneryMatFlags.ROUGH_RELIEF)
        val poleMat = SceneryMatFlags.packMat(BuildingAtlasLayers.METAL_RUSTED_IRON_POLE, SceneryMatFlags.GLOSSY_METAL)
        // Laterite compound plinth + open sawmill shed + towering stacked Nilambur teak & rosewood log piles!
        mb.addTexturedBox(-8.4f, -0.2f, -5.6f, 8.4f, 0.35f, 5.6f, latMat, uScaleFront = 6f)
        mb.addTexturedBox(-8.2f, 0.35f, -5.4f, 8.2f, 2.15f, -4.85f, latMat, uScaleFront = 6f)
        for (px in floatArrayOf(-7.8f, -2.6f, 2.6f, 7.8f)) {
            mb.addTexturedBox(px - 0.14f, 0.35f, -4.6f, px + 0.14f, 4.45f, -4.3f, poleMat)
            mb.addTexturedBox(px - 0.14f, 0.35f, 2.8f, px + 0.14f, 4.45f, 3.1f, poleMat)
        }
        mb.addTexturedBox(-4.25f, 3.64f, 2.82f, 4.25f, 4.42f, 3.1f, poleMat)
        addGableRoof(mb, 0f, 4.40f, -0.75f, 8.6f, 4.45f, 1.65f, tinMat)
        // Massive stacked timber log bays
        mb.addTexturedBox(-7.4f, 0.35f, -3.8f, -1.2f, 2.45f, 1.8f, logMat, uScaleFront = 3f, uScaleSide = 3f, uScaleTop = 3f)
        mb.addTexturedBox(0.8f, 0.35f, -3.6f, 7.4f, 2.15f, 2.2f, logMat, uScaleFront = 3f, uScaleSide = 3f, uScaleTop = 3f)
        mb.addTexturedBox(-5.8f, 0.35f, 3.3f, 5.8f, 1.55f, 5.2f, logMat, uScaleFront = 4f, uScaleTop = 4f)
        val lod0 = mb.build()
        return SceneryModelAsset(MODEL_CHALAKUDY_TIMBER_YARD, SceneryAtlasGroup.BUILDINGS_AND_PROPS, 8.8f, 5.8f, 6.2f, lod0, lod0, lod0, lod0MaxDist = 140f, lod1MaxDist = 310f, maxDrawDist = 520f)
    }

    private fun buildRiverRevetment(): SceneryModelAsset {
        val mb = SceneryMeshBuilder(96, 72)
        val revMat = SceneryMatFlags.packMat(BuildingAtlasLayers.RIVER_STONE_REVETMENT, SceneryMatFlags.ROUGH_RELIEF)
        // Sloped stone riprap river embankment facing river water (+Z)
        val x0 = -11.2f; val x1 = 11.2f
        val y0 = -0.2f; val y1 = 2.45f
        mb.addQuad(x0, y0, 3.4f, 0f, 1.5f, 0.72f, 0f, x1, y0, 3.4f, 5f, 1.5f, 0.72f, 0f, x1, y1, 0.2f, 5f, 0f, 1f, 0f, x0, y1, 0.2f, 0f, 0f, 1f, 0f, 0f, 0.62f, 0.78f, revMat)
        mb.addQuad(x0, y1, 0.2f, 0f, 1.5f, 0.92f, 0f, x1, y1, 0.2f, 5f, 1.5f, 0.92f, 0f, x1, y1, -2.6f, 5f, 0f, 0.92f, 0f, x0, y1, -2.6f, 0f, 0f, 0.92f, 0f, 0f, 1f, 0f, revMat)
        mb.addQuad(x1, y0, -2.6f, 0f, 1.5f, 0.76f, 0f, x0, y0, -2.6f, 5f, 1.5f, 0.76f, 0f, x0, y1, -2.6f, 5f, 0f, 0.95f, 0f, x1, y1, -2.6f, 0f, 0f, 0.95f, 0f, 0f, 0f, -1f, revMat)
        val lod0 = mb.build()
        return SceneryModelAsset(MODEL_RIVER_REVETMENT, SceneryAtlasGroup.BUILDINGS_AND_PROPS, 11.4f, 3.6f, 2.6f, lod0, lod0, lod0, lod0MaxDist = 140f, lod1MaxDist = 320f, maxDrawDist = 560f)
    }

    private fun buildRiverMooredVallam(): SceneryModelAsset {
        val mb = SceneryMeshBuilder(96, 72)
        val hullMat = SceneryMatFlags.packMat(BuildingAtlasLayers.BOAT_HULL_FISHING_NET, SceneryMatFlags.ROUGH_RELIEF)
        val woodMat = SceneryMatFlags.packMat(BuildingAtlasLayers.TIMBER_LOG_STACK, SceneryMatFlags.ROUGH_RELIEF)
        // Traditional Kerala dark-timber curved country Vallam boat (5.6m long) + wooden rowing benches + bamboo pole
        mb.addCurvedTube(
            floatArrayOf(-2.8f, -1.6f, 0f, 1.6f, 2.8f),
            floatArrayOf(0.55f, 0.22f, 0.16f, 0.22f, 0.62f),
            floatArrayOf(0f, 0f, 0f, 0f, 0f),
            floatArrayOf(0.08f, 0.44f, 0.58f, 0.44f, 0.08f),
            sides = 8, packedMat = hullMat, uTile = 2f, capTop = true
        )
        mb.addTexturedBox(-0.6f, 0.42f, -0.42f, -0.35f, 0.52f, 0.42f, woodMat)
        mb.addTexturedBox(0.45f, 0.42f, -0.42f, 0.70f, 0.52f, 0.42f, woodMat)
        val lod0 = mb.build()
        return SceneryModelAsset(MODEL_RIVER_VALLAM_BOAT, SceneryAtlasGroup.BUILDINGS_AND_PROPS, 2.9f, 0.75f, 0.85f, lod0, lod0, lod0, lod0MaxDist = 110f, lod1MaxDist = 250f, maxDrawDist = 420f)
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

    private fun addPyramidalRoof(
        mb: SceneryMeshBuilder,
        cx: Float, baseY: Float, cz: Float,
        halfW: Float, halfD: Float, ridgeH: Float,
        mat: Float
    ) {
        val x0 = cx - halfW; val x1 = cx + halfW
        val z0 = cz - halfD; val z1 = cz + halfD
        val topY = baseY + ridgeH
        val a0 = mb.addVertex(x0, baseY, z0, 0f, 0.68f, -0.73f, 0f, 2f, mat, 0.84f, 0f)
        val a1 = mb.addVertex(x1, baseY, z0, 0f, 0.68f, -0.73f, 2f, 2f, mat, 0.84f, 0f)
        val ap1 = mb.addVertex(cx, topY, cz, 0f, 0.68f, -0.73f, 1f, 0f, mat, 1f, 0f)
        mb.addTriangle(a0, a1, ap1)

        val b0 = mb.addVertex(x1, baseY, z0, 0.73f, 0.68f, 0f, 0f, 2f, mat, 0.84f, 0f)
        val b1 = mb.addVertex(x1, baseY, z1, 0.73f, 0.68f, 0f, 2f, 2f, mat, 0.84f, 0f)
        val ap2 = mb.addVertex(cx, topY, cz, 0.73f, 0.68f, 0f, 1f, 0f, mat, 1f, 0f)
        mb.addTriangle(b0, b1, ap2)

        val c0 = mb.addVertex(x1, baseY, z1, 0f, 0.68f, 0.73f, 0f, 2f, mat, 0.84f, 0f)
        val c1 = mb.addVertex(x0, baseY, z1, 0f, 0.68f, 0.73f, 2f, 2f, mat, 0.84f, 0f)
        val ap3 = mb.addVertex(cx, topY, cz, 0f, 0.68f, 0.73f, 1f, 0f, mat, 1f, 0f)
        mb.addTriangle(c0, c1, ap3)

        val d0 = mb.addVertex(x0, baseY, z1, -0.73f, 0.68f, 0f, 0f, 2f, mat, 0.84f, 0f)
        val d1 = mb.addVertex(x0, baseY, z0, -0.73f, 0.68f, 0f, 2f, 2f, mat, 0.84f, 0f)
        val ap4 = mb.addVertex(cx, topY, cz, -0.73f, 0.68f, 0f, 1f, 0f, mat, 1f, 0f)
        mb.addTriangle(d0, d1, ap4)
    }
}
