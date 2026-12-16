package com.bharatbussim.game.scenery.buildings

import com.bharatbussim.game.model.BusTerminalRegistry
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
import com.bharatbussim.game.scenery.trees.KeralaTreeSpeciesCatalog
import com.bharatbussim.game.ui.ShoranurRailwaySystem
import com.bharatbussim.game.ui.Zone4KoleRailHeritageRenderer
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.sin

/**
 * Zone 4 Curated Photorealistic Static-Merged Architectural, Railway & Wetland Kit (GLES 3.0):
 *  - Wadakkanchery Market Corridor (SH 22): dense 2-storey market shop arcades, corner Kerala
 *    bakeries & coolbars, roadside thattukadas, Milma dairy booths, covered auto-rickshaw stand,
 *    and Wadakkanchery town bus stop shelter cleanly outside SH 22, Wadakkanchery ROB, and the
 *    preserved Wadakkanchery Fuel Station (94.5, 2110).
 *  - Shoranur Junction Surroundings: parallel railway yard siding tracks on granite ballast,
 *    Southern Railway steel lattice overhead signal gantries, colonial ochre/brick railway staff
 *    quarters with tiled roofs, road-facing junction lodges & commercial shops, and ROB/viaduct
 *    approach stonework cleanly preserving ShoranurRailwaySystem & ShoranurRailwayStation3DModel.
 *  - Kole Wetlands & Rail Corridor (SH 75, SH 69, Mullurkara & Bharathappuzha): multi-stage paddy
 *    fields (flooded, sprouting lime, lush emerald, golden harvest) framed by earthen mud bunds
 *    (varambu), rustic timber/laterite canal footbridges, white wetland egrets on wooden stakes,
 *    traditional raised Kerala tiled homesteads, dense coconut groves along embankments & roads,
 *    and tree-lined rail viaduct embankments with zero bare flat land.
 */
internal object KeralaZone4KitBuilder {

    const val MODEL_WKY_MARKET_ARCADE = "z4_wky_market_arcade"
    const val MODEL_WKY_BAKERY_COOLBAR = "z4_wky_bakery_coolbar"
    const val MODEL_WKY_THATTUKADA = "z4_wky_thattukada_stall"
    const val MODEL_WKY_MILMA_BOOTH = "z4_wky_milma_booth"
    const val MODEL_WKY_AUTO_STAND = "z4_wky_auto_stand_bay"
    const val MODEL_WKY_BUS_STOP = "z4_wky_bus_stop_shelter"

    const val MODEL_SRR_RAIL_YARD_TRACKS = "z4_srr_rail_yard_tracks"
    const val MODEL_SRR_SIGNAL_GANTRY = "z4_srr_signal_gantry"
    const val MODEL_SRR_RAILWAY_QUARTERS = "z4_srr_railway_quarters"
    const val MODEL_SRR_JUNCTION_LODGE = "z4_srr_junction_lodge_shops"

    const val MODEL_KOLE_PADDY_FLOODED = "z4_kole_paddy_flooded_bund"
    const val MODEL_KOLE_PADDY_SPROUT_LUSH = "z4_kole_paddy_sprout_lush"
    const val MODEL_KOLE_PADDY_GOLDEN = "z4_kole_paddy_golden_harvest"
    const val MODEL_KOLE_RUSTIC_BRIDGE = "z4_kole_canal_rustic_bridge"
    const val MODEL_KOLE_EGRET_HOMESTEAD = "z4_kole_egret_homestead_cluster"

    // Preserved Zone 4 Fuel Stations (ThrissurFuelStationSystem.kt)
    private const val WKY_FUEL_X = 94.5f
    private const val WKY_FUEL_Z = 2110.0f
    private const val MUNDUR_FUEL_X = -1740.0f
    private const val MUNDUR_FUEL_Z = 1025.0f

    fun buildAllZone4Models(): Map<String, SceneryModelAsset> {
        val out = LinkedHashMap<String, SceneryModelAsset>(18)
        out[MODEL_WKY_MARKET_ARCADE] = buildWkyMarketArcade()
        out[MODEL_WKY_BAKERY_COOLBAR] = buildWkyBakeryCoolbar()
        out[MODEL_WKY_THATTUKADA] = buildWkyThattukadaStall()
        out[MODEL_WKY_MILMA_BOOTH] = buildWkyMilmaBooth()
        out[MODEL_WKY_AUTO_STAND] = buildWkyAutoStandBay()
        out[MODEL_WKY_BUS_STOP] = buildWkyBusStopShelter()

        out[MODEL_SRR_RAIL_YARD_TRACKS] = buildSrrRailYardTracks()
        out[MODEL_SRR_SIGNAL_GANTRY] = buildSrrSignalGantry()
        out[MODEL_SRR_RAILWAY_QUARTERS] = buildSrrRailwayQuarters()
        out[MODEL_SRR_JUNCTION_LODGE] = buildSrrJunctionLodge()

        out[MODEL_KOLE_PADDY_FLOODED] = buildKolePaddyPlot(
            id = MODEL_KOLE_PADDY_FLOODED,
            paddyLayerA = BuildingAtlasLayers.KOLE_PADDY_FLOODED,
            paddyLayerB = BuildingAtlasLayers.KOLE_PADDY_SPROUT_GREEN,
            glossyWater = true
        )
        out[MODEL_KOLE_PADDY_SPROUT_LUSH] = buildKolePaddyPlot(
            id = MODEL_KOLE_PADDY_SPROUT_LUSH,
            paddyLayerA = BuildingAtlasLayers.KOLE_PADDY_SPROUT_GREEN,
            paddyLayerB = BuildingAtlasLayers.KOLE_PADDY_LUSH_EMERALD,
            glossyWater = false
        )
        out[MODEL_KOLE_PADDY_GOLDEN] = buildKolePaddyPlot(
            id = MODEL_KOLE_PADDY_GOLDEN,
            paddyLayerA = BuildingAtlasLayers.KOLE_PADDY_LUSH_EMERALD,
            paddyLayerB = BuildingAtlasLayers.KOLE_PADDY_GOLDEN_HARVEST,
            glossyWater = false
        )
        out[MODEL_KOLE_RUSTIC_BRIDGE] = buildKoleRusticCanalBridge()
        out[MODEL_KOLE_EGRET_HOMESTEAD] = buildKoleEgretHomesteadCluster()
        return out
    }

    fun appendZone4Placements(
        roads: List<ThrissurOsmRoad>,
        outInstances: MutableList<SceneryInstance>,
        outObbs: MutableList<ObbObstacleInput>,
        outCircles: MutableList<CircleObstacleInput>,
        isRoadClear: (Float, Float, Float) -> Boolean,
        registerOcc: (Float, Float, Float, Boolean) -> Unit
    ) {
        val rng = DeterministicRng(40260755L)
        val landUseMap = KeralaRoadLandUseMap.buildOrGet(roads)
        val sh22 = roads.find { it.id == "ROAD_THRISSUR_TO_SHORANUR" }
        val sh75 = roads.find { it.id == "ROAD_WEST_FORT_TO_KANJANI" }
        val sh69 = roads.find { it.id == "ROAD_SH69_THRISSUR_MUTHUVARA_GURUVAYUR" }
        val sh61 = roads.find { it.id == "ROAD_SH61_TRIPRAYAR_TO_KANJANI" }

        fun isClearOfZone4Preserved(x: Float, z: Float, r: Float): Boolean {
            if (hypot(x - WKY_FUEL_X, z - WKY_FUEL_Z) < 48f + r) return false
            if (hypot(x - MUNDUR_FUEL_X, z - MUNDUR_FUEL_Z) < 48f + r) return false
            // Preserved Wadakkanchery ROB deck & ramps
            if (z in (1512f - r)..(1848f + r) && abs(x - 92f) < 16.5f + r) return false
            // Preserved Shoranur Railway Station building & double main tracks
            if (x in (14f - r)..(78f + r) && z in (3160f - r)..(3316f + r)) return false
            if (x in (-2f - r)..(19f + r) && z in (3120f - r)..(3445f + r)) return false
            // Preserved Shoranur Bus Terminal yard & all 7 reserved terminal plots
            if (BusTerminalRegistry.isInsideAnyTerminalPlot(x, z, r)) return false
            if (x in (114f - r)..(234f + r) && z in (3000f - r)..(3150f + r)) return false
            // Preserved Muthuvara LC-14 rail line & gatekeeper cabin
            if (x in -960f..-160f && abs(z - Zone4KoleRailHeritageRenderer.MUTHUVARA_LC_Z) < 11.5f + r) return false
            // Preserved Enamavu Sluice Regulator Bridge & canal mouth
            if (x in (-1742f - r)..(-1548f + r) && abs(z - Zone4KoleRailHeritageRenderer.ENAMAVU_CENTER_Z) < 18.0f + r) return false
            // Preserved Bharathappuzha Dual Bridges span
            if (z in (2625f - r)..(2955f + r) && x in (82f - r)..(142f + r)) return false
            return true
        }

        fun placeAlongRoadAtZ(
            road: ThrissurOsmRoad?,
            targetZ: Float,
            side: Float,
            extraOffset: Float,
            modelId: String,
            halfX: Float,
            halfZ: Float,
            scale: Float,
            label: String,
            signLayer: Int = -1,
            signY: Float = 3.8f,
            registerBox: Boolean = true
        ): Boolean {
            val r = road ?: return false
            val f = r.frames.minByOrNull { abs(it.pos.z - targetZ) } ?: return false
            if (abs(f.pos.z - targetZ) > 36f || f.pos.y > 0.40f) return false
            val frontExt = when (modelId) {
                MODEL_WKY_MARKET_ARCADE -> 5.15f
                MODEL_WKY_BAKERY_COOLBAR -> 5.05f
                MODEL_WKY_THATTUKADA -> 2.95f
                MODEL_WKY_MILMA_BOOTH -> 2.40f
                MODEL_SRR_JUNCTION_LODGE -> 4.95f
                else -> halfZ
            } * scale
            val off = f.halfWidthM + frontExt + maxOf(extraOffset, 3.45f)
            val px = f.pos.x + f.right.x * side * off
            val pz = f.pos.z + f.right.z * side * off
            val depthClear = (halfZ * scale + 1.4f).coerceAtLeast(2.6f)
            val endSpan = halfX * scale * 0.85f
            val leftClear = isRoadClear(px - f.tangent.x * endSpan, pz - f.tangent.z * endSpan, depthClear)
            val rightClear = isRoadClear(px + f.tangent.x * endSpan, pz + f.tangent.z * endSpan, depthClear)
            val clearR = (maxOf(halfX, halfZ) * scale).coerceAtLeast(3.0f)
            if (!isRoadClear(px, pz, depthClear) || !leftClear || !rightClear || !isClearOfZone4Preserved(px, pz, depthClear)) return false
            val faceX = -f.right.x * side
            val faceZ = -f.right.z * side
            val signYaw = atan2(faceX, -faceZ)
            val yaw = atan2(-faceX, faceZ)
            val cosY = cos(yaw); val sinY = sin(yaw)
            val hx = halfX * scale; val hz = halfZ * scale
            if (registerBox) {
                for (k in outObbs.indices) {
                    val o = outObbs[k]
                    if (KeralaGroundHeightSampler.obbsOverlap2D(px, pz, cosY, sinY, hx, hz, o.cx, o.cz, o.cosYaw, o.sinYaw, o.halfX, o.halfZ, 0.05f)) {
                        return false
                    }
                }
            }
            val baseY = KeralaGroundHeightSampler.sampleBuildingBaseY(px, pz, hx, hz, yaw)
            outInstances.add(SceneryInstance(modelId, px, baseY, pz, yaw, scale, halfX = hx, halfZ = hz))
            if (registerBox) {
                outObbs.add(
                    ObbObstacleInput(
                        cx = px, cz = pz,
                        cosYaw = cos(yaw), sinYaw = sin(yaw),
                        halfX = halfX * scale, halfZ = halfZ * scale,
                        material = ImpactMaterial.CONCRETE_BUILDING,
                        label = label
                    )
                )
            }
            registerOcc(px, pz, clearR, true)
            if (signLayer >= 0) {
                val (frontExtent, clearSignY) = when (modelId) {
                    MODEL_WKY_MARKET_ARCADE -> 5.15f to 2.60f
                    MODEL_WKY_BAKERY_COOLBAR -> 5.05f to 2.50f
                    MODEL_WKY_THATTUKADA -> 2.95f to 2.10f
                    MODEL_WKY_MILMA_BOOTH -> 2.40f to 1.90f
                    MODEL_SRR_JUNCTION_LODGE -> 4.95f to 3.05f
                    else -> halfZ to signY
                }
                val sx = px + faceX * (frontExtent * scale + 0.25f)
                val sz = pz + faceZ * (frontExtent * scale + 0.25f)
                val wScale = ((halfX * 2f * scale * 0.88f) / 6.2f).coerceIn(0.45f, 1.35f)
                outInstances.add(SceneryInstance(KeralaScenerySignBaker.streetFasciaModelId(signLayer), sx, baseY + clearSignY * scale, sz, signYaw, scale, staticWidthScale = wScale))
            }
            return true
        }

        // =====================================================================
        // 1. WADAKKANCHERY MARKET CORRIDOR (SH 22 South of ROB Z=1380..1500 & Main Market Z=1860..2050 & North Z=2175..2230)
        //    Dense shops, bakeries, thattukadas, Milma booths, auto stands, and bus stop
        // =====================================================================
        // South Wadakkanchery ROB approach market edge (Z = 1315..1485)
        placeAlongRoadAtZ(sh22, 1326f, -1f, 3.2f, MODEL_WKY_MARKET_ARCADE, 7.6f, 4.4f, 1.0f, "Wadakkanchery Athani Market Arcade", SignAtlasLayers.SHOP_WKY_HILL_SPICES, 4.1f)
        placeAlongRoadAtZ(sh22, 1358f, 1f, 3.2f, MODEL_WKY_MARKET_ARCADE, 7.6f, 4.4f, 1.0f, "Wadakkanchery South Hardware Arcade", SignAtlasLayers.SHOP_HARDWARE_PAINTS, 4.1f)
        placeAlongRoadAtZ(sh22, 1392f, 1f, 3.2f, MODEL_WKY_BUS_STOP, 4.8f, 2.3f, 1.0f, "Wadakkanchery South Bus Stop")
        placeAlongRoadAtZ(sh22, 1416f, -1f, 3.2f, MODEL_WKY_MARKET_ARCADE, 7.6f, 4.4f, 1.0f, "Wadakkanchery South Market Arcade", SignAtlasLayers.SHOP_WKY_HILL_SPICES, 4.1f)
        placeAlongRoadAtZ(sh22, 1448f, 1f, 3.2f, MODEL_WKY_BAKERY_COOLBAR, 5.2f, 4.2f, 1.0f, "Wadakkanchery South Bakery", SignAtlasLayers.Z4_SIGN_WKY_BAKERY_COOLBAR, 3.9f)
        placeAlongRoadAtZ(sh22, 1478f, -1f, 3.2f, MODEL_WKY_THATTUKADA, 4.2f, 2.8f, 1.0f, "Wadakkanchery ROB Thattukada", SignAtlasLayers.Z4_SIGN_WKY_THATTUKADA, 3.1f)

        // Core Wadakkanchery Town Market Corridor (Z = 1862 .. 2046, strictly clear of ROB & Fuel Station @ 2110)
        placeAlongRoadAtZ(sh22, 1874f, -1f, 3.1f, MODEL_WKY_MARKET_ARCADE, 7.6f, 4.4f, 1.0f, "Wadakkanchery Spice Market Arcade", SignAtlasLayers.SHOP_WKY_HILL_SPICES, 4.1f)
        placeAlongRoadAtZ(sh22, 1882f, 1f, 3.1f, MODEL_WKY_BAKERY_COOLBAR, 5.2f, 4.2f, 1.0f, "Wadakkanchery Royal Bakery", SignAtlasLayers.Z4_SIGN_WKY_BAKERY_COOLBAR, 3.9f)
        placeAlongRoadAtZ(sh22, 1906f, -1f, 3.0f, MODEL_WKY_MILMA_BOOTH, 2.4f, 2.0f, 1.0f, "Wadakkanchery Milma Dairy Booth", SignAtlasLayers.Z4_SIGN_WKY_MILMA_BOOTH, 2.85f)
        placeAlongRoadAtZ(sh22, 1916f, 1f, 3.2f, MODEL_WKY_BUS_STOP, 4.8f, 2.3f, 1.0f, "Wadakkanchery Town Bus Stop")
        placeAlongRoadAtZ(sh22, 1938f, -1f, 3.2f, MODEL_WKY_AUTO_STAND, 5.4f, 2.8f, 1.0f, "Wadakkanchery Auto Stand")
        placeAlongRoadAtZ(sh22, 1952f, 1f, 3.1f, MODEL_WKY_MARKET_ARCADE, 7.6f, 4.4f, 1.0f, "Wadakkanchery Bazaar Arcade", SignAtlasLayers.SHOP_BAKERY, 4.1f)
        placeAlongRoadAtZ(sh22, 1974f, -1f, 3.1f, MODEL_WKY_THATTUKADA, 4.2f, 2.8f, 1.0f, "Wadakkanchery Evening Thattukada", SignAtlasLayers.Z4_SIGN_WKY_THATTUKADA, 3.1f)
        placeAlongRoadAtZ(sh22, 1986f, 1f, 3.1f, MODEL_WKY_MARKET_ARCADE, 7.6f, 4.4f, 1.0f, "Wadakkanchery Textile & Hardware", SignAtlasLayers.SHOP_HARDWARE_PAINTS, 4.1f)
        placeAlongRoadAtZ(sh22, 2012f, -1f, 3.1f, MODEL_WKY_BAKERY_COOLBAR, 5.2f, 4.2f, 1.0f, "Wadakkanchery Town Coolbar", SignAtlasLayers.Z4_SIGN_WKY_BAKERY_COOLBAR, 3.9f)
        placeAlongRoadAtZ(sh22, 2046f, -1f, 3.1f, MODEL_WKY_MARKET_ARCADE, 7.6f, 4.4f, 0.96f, "Wadakkanchery Provision Stores", SignAtlasLayers.SHOP_SUPERMARKET, 4.0f)

        // North of Wadakkanchery Fuel Station (Z = 2178 .. 2275)
        placeAlongRoadAtZ(sh22, 2182f, -1f, 3.2f, MODEL_WKY_THATTUKADA, 4.2f, 2.8f, 1.0f, "Mullurkara Highway Thattukada", SignAtlasLayers.Z4_SIGN_WKY_THATTUKADA, 3.1f)
        placeAlongRoadAtZ(sh22, 2204f, 1f, 3.2f, MODEL_WKY_AUTO_STAND, 5.4f, 2.8f, 1.0f, "Mullurkara Auto Stand")
        placeAlongRoadAtZ(sh22, 2265f, -1f, 3.0f, MODEL_WKY_MILMA_BOOTH, 2.4f, 2.0f, 1.0f, "Mullurkara Milma Dairy Booth", SignAtlasLayers.Z4_SIGN_WKY_MILMA_BOOTH, 2.85f)

        // Wadakkanchery town bus stop & auto stand bilingual route board
        sh22?.frames?.minByOrNull { abs(it.pos.z - 1924f) }?.let { f ->
            val bx = f.pos.x + f.right.x * (f.halfWidthM + 3.6f)
            val bz = f.pos.z + f.right.z * (f.halfWidthM + 3.6f)
            if (isRoadClear(bx, bz, 2.4f) && isClearOfZone4Preserved(bx, bz, 2.4f)) {
                val yaw = atan2(-f.right.x, -f.right.z)
                outInstances.add(SceneryInstance(KeralaScenerySignBaker.freestandingBoardModelId(SignAtlasLayers.Z4_SIGN_WKY_AUTO_BUS_STOP), bx, KeralaGroundHeightSampler.samplePropBaseY(bx, bz), bz, yaw, 1.0f))
                outCircles.add(CircleObstacleInput(bx, bz, 0.45f, ImpactMaterial.METAL_SIGN_POLE, "Wadakkanchery Bus Stop Board"))
            }
        }

        // =====================================================================
        // 2. SHORANUR JUNCTION TOWN, YARD LINES, SIGNAL GANTRIES, RAILWAY QUARTERS & ROAD-FACING SHOPS
        //    Strictly preserves ShoranurRailwaySystem tracks/trains & ShoranurRailwayStation3DModel!
        // =====================================================================
        // Parallel railway yard siding lines West of Shoranur main line (X = -16, -24, -32, Z = 3130..3405)
        for (yardX in floatArrayOf(-15.5f, -24.5f, -33.5f)) {
            var yz = 3150f
            while (yz <= 3380f) {
                if (isRoadClear(yardX, yz, 5.5f) && isClearOfZone4Preserved(yardX, yz, 3.5f)) {
                    outInstances.add(SceneryInstance(MODEL_SRR_RAIL_YARD_TRACKS, yardX, KeralaGroundHeightSampler.sampleGroundY(yardX, yz), yz, 0f, 1.0f))
                    registerOcc(yardX, yz, 4.5f, false)
                }
                yz += 44.0f
            }
        }

        // Overhead Southern Railway steel lattice signal gantries spanning the yard sidings (strictly clear of main station & roads)
        for (gz in floatArrayOf(3168f, 3254f, 3348f)) {
            val gx = -24.5f
            if (isRoadClear(gx, gz, 6.0f) && isClearOfZone4Preserved(gx, gz, 4.0f)) {
                outInstances.add(SceneryInstance(MODEL_SRR_SIGNAL_GANTRY, gx, KeralaGroundHeightSampler.sampleGroundY(gx, gz), gz, 0f, 1.0f))
                outCircles.add(CircleObstacleInput(gx - 8.6f, gz, 0.65f, ImpactMaterial.METAL_SIGN_POLE, "Shoranur Signal Gantry West Leg"))
                outCircles.add(CircleObstacleInput(gx + 8.6f, gz, 0.65f, ImpactMaterial.METAL_SIGN_POLE, "Shoranur Signal Gantry East Leg"))
                registerOcc(gx, gz, 8.0f, true)
            }
        }

        // Southern Railway Staff Quarters Colony (West of yard X = -54..-62 & South approach near station Z = 3010..3115)
        val quartersCoords = listOf(
            Triple(-56f, 3172f, PI.toFloat() * 0.5f),
            Triple(-56f, 3214f, PI.toFloat() * 0.5f),
            Triple(-56f, 3256f, PI.toFloat() * 0.5f),
            Triple(-56f, 3298f, PI.toFloat() * 0.5f),
            Triple(56f, 3042f, PI.toFloat() * 0.5f),
            Triple(56f, 3086f, PI.toFloat() * 0.5f),
            Triple(56f, 3128f, PI.toFloat() * 0.5f)
        )
        for ((qx, qz, qYaw) in quartersCoords) {
            if (isRoadClear(qx, qz, 9.0f) && isClearOfZone4Preserved(qx, qz, 6.5f)) {
                outInstances.add(SceneryInstance(MODEL_SRR_RAILWAY_QUARTERS, qx, KeralaGroundHeightSampler.sampleBuildingBaseY(qx, qz, 7.4f, 4.6f, qYaw), qz, qYaw, 1.0f, halfX = 7.4f, halfZ = 4.6f))
                outObbs.add(
                    ObbObstacleInput(
                        cx = qx, cz = qz,
                        cosYaw = cos(qYaw), sinYaw = sin(qYaw),
                        halfX = 7.4f, halfZ = 4.6f,
                        material = ImpactMaterial.CONCRETE_BUILDING,
                        label = "Shoranur Railway Quarters"
                    )
                )
                registerOcc(qx, qz, 8.2f, true)
            }
        }

        // Shoranur Junction road-facing transit lodges, parcel agencies & commercial shops along SH 22 (Z = 2985..3360)
        placeAlongRoadAtZ(sh22, 2992f, -1f, 3.4f, MODEL_SRR_JUNCTION_LODGE, 7.8f, 4.8f, 1.0f, "Shoranur Bridgehead Lodge", SignAtlasLayers.Z4_SIGN_SRR_JUNCTION_LODGE, 4.3f)
        placeAlongRoadAtZ(sh22, 3034f, -1f, 3.4f, MODEL_WKY_MARKET_ARCADE, 7.6f, 4.4f, 1.0f, "Shoranur Station Road Shops", SignAtlasLayers.SHOP_SHORANUR_RAIL_PARCEL, 4.1f)
        placeAlongRoadAtZ(sh22, 3076f, -1f, 3.4f, MODEL_WKY_BAKERY_COOLBAR, 5.2f, 4.2f, 1.0f, "Shoranur Junction Bakery", SignAtlasLayers.SHOP_BAKERY, 3.9f)
        placeAlongRoadAtZ(sh22, 3146f, -1f, 3.4f, MODEL_SRR_JUNCTION_LODGE, 7.8f, 4.8f, 1.0f, "Nila Junction Lodge", SignAtlasLayers.Z4_SIGN_SRR_JUNCTION_LODGE, 4.3f)
        placeAlongRoadAtZ(sh22, 3172f, 1f, 3.6f, MODEL_SRR_JUNCTION_LODGE, 7.8f, 4.8f, 1.0f, "Shoranur East Junction Lodge", SignAtlasLayers.Z4_SIGN_SRR_JUNCTION_LODGE, 4.3f)
        placeAlongRoadAtZ(sh22, 3212f, 1f, 3.6f, MODEL_WKY_MARKET_ARCADE, 7.6f, 4.4f, 1.0f, "Shoranur Commercial Arcade", SignAtlasLayers.SHOP_SHORANUR_RAIL_PARCEL, 4.1f)
        placeAlongRoadAtZ(sh22, 3254f, 1f, 3.6f, MODEL_WKY_THATTUKADA, 4.2f, 2.8f, 1.0f, "Shoranur Railway Tea Stall", SignAtlasLayers.SHOP_TEA_CHAYAKADA, 3.1f)
        placeAlongRoadAtZ(sh22, 3294f, 1f, 3.6f, MODEL_WKY_AUTO_STAND, 5.4f, 2.8f, 1.0f, "Shoranur Station Auto Stand")
        placeAlongRoadAtZ(sh22, 3312f, -1f, 3.4f, MODEL_SRR_JUNCTION_LODGE, 7.8f, 4.8f, 0.96f, "Shoranur Railway View Lodge", SignAtlasLayers.Z4_SIGN_SRR_JUNCTION_LODGE, 4.2f)
        placeAlongRoadAtZ(sh22, 3334f, 1f, 3.6f, MODEL_SRR_JUNCTION_LODGE, 7.8f, 4.8f, 0.96f, "Shoranur North Transit Hotel", SignAtlasLayers.SHOP_TOURIST_LODGE, 4.2f)

        // Bilingual Shoranur Junction Station & Railway Quarters direction boards
        sh22?.frames?.minByOrNull { abs(it.pos.z - 3190f) }?.let { f ->
            val bx = f.pos.x - f.right.x * (f.halfWidthM + 3.8f)
            val bz = f.pos.z - f.right.z * (f.halfWidthM + 3.8f)
            if (isRoadClear(bx, bz, 2.5f) && isClearOfZone4Preserved(bx, bz, 2.5f)) {
                val yaw = atan2(f.right.x, f.right.z)
                outInstances.add(SceneryInstance(KeralaScenerySignBaker.freestandingBoardModelId(SignAtlasLayers.Z4_SIGN_SRR_JUNCTION_STATION), bx, KeralaGroundHeightSampler.samplePropBaseY(bx, bz), bz, yaw, 1.0f))
                outCircles.add(CircleObstacleInput(bx, bz, 0.45f, ImpactMaterial.METAL_SIGN_POLE, "Shoranur Station Board"))
            }
        }
        sh22?.frames?.minByOrNull { abs(it.pos.z - 3060f) }?.let { f ->
            val bx = f.pos.x - f.right.x * (f.halfWidthM + 3.8f)
            val bz = f.pos.z - f.right.z * (f.halfWidthM + 3.8f)
            if (isRoadClear(bx, bz, 2.5f) && isClearOfZone4Preserved(bx, bz, 2.5f)) {
                val yaw = atan2(f.right.x, f.right.z)
                outInstances.add(SceneryInstance(KeralaScenerySignBaker.freestandingBoardModelId(SignAtlasLayers.Z4_SIGN_SRR_RAIL_QUARTERS_YARD), bx, KeralaGroundHeightSampler.samplePropBaseY(bx, bz), bz, yaw, 1.0f))
                outCircles.add(CircleObstacleInput(bx, bz, 0.45f, ImpactMaterial.METAL_SIGN_POLE, "Shoranur Quarters Board"))
            }
        }

        // =====================================================================
        // 3. KOLE WETLANDS & RAIL CORRIDOR:
        //    Multi-stage paddy plots with earthen bunds, rustic canal bridges, egrets,
        //    homesteads, coconut groves along SH 75/SH 69/SH 61, and tree-lined rail viaducts
        // =====================================================================
        if (sh75 != null) {
            var nextPaddyDist = 180f
            var plotIdx = 0
            for (f in sh75.frames) {
                if (f.cumulativeDist < nextPaddyDist) continue
                // Focus rich Kole wetland patchwork from West Fort outskirts (-620) to Kanjani (-1900)
                if (f.pos.x > -580f) continue
                nextPaddyDist = f.cumulativeDist + 48.0f
                plotIdx++

                val yaw = atan2(f.tangent.x, f.tangent.z)
                for (side in floatArrayOf(-1f, 1f)) {
                    // Inner paddy field mosaic (flooded / sprouting / lush emerald / golden harvest)
                    // Step behind village shop frontage when road edge is developed so paddy bunds never slice through shops
                    val edgeProbeX = f.pos.x + f.right.x * side * (f.halfWidthM + 10.0f)
                    val edgeProbeZ = f.pos.z + f.right.z * side * (f.halfWidthM + 10.0f)
                    val pOff = if (landUseMap.isDevelopedStreetAt(edgeProbeX, edgeProbeZ)) {
                        f.halfWidthM + 42.5f
                    } else {
                        f.halfWidthM + 25.5f
                    }
                    val px = f.pos.x + f.right.x * side * pOff
                    val pz = f.pos.z + f.right.z * side * pOff
                    if (isRoadClear(px, pz, 18.0f) && isClearOfZone4Preserved(px, pz, 14.0f)) {
                        val stageModel = when ((plotIdx + if (side > 0f) 1 else 0) % 3) {
                            0 -> MODEL_KOLE_PADDY_FLOODED
                            1 -> MODEL_KOLE_PADDY_SPROUT_LUSH
                            else -> MODEL_KOLE_PADDY_GOLDEN
                        }
                        outInstances.add(SceneryInstance(stageModel, px, KeralaGroundHeightSampler.sampleGroundY(px, pz) + 0.02f, pz, yaw, 1.0f, halfX = 16.4f, halfZ = 21.4f))
                    }

                    // Second deeper tier of Kole paddy plots stretching into horizon so zero bare flat land is visible
                    val pOffFar = f.halfWidthM + 64.0f
                    val fx = f.pos.x + f.right.x * side * pOffFar
                    val fz = f.pos.z + f.right.z * side * pOffFar
                    if (isRoadClear(fx, fz, 16.0f) && isClearOfZone4Preserved(fx, fz, 12.0f)) {
                        val farStage = when ((plotIdx + if (side > 0f) 2 else 0) % 3) {
                            0 -> MODEL_KOLE_PADDY_GOLDEN
                            1 -> MODEL_KOLE_PADDY_FLOODED
                            else -> MODEL_KOLE_PADDY_SPROUT_LUSH
                        }
                        outInstances.add(SceneryInstance(farStage, fx, KeralaGroundHeightSampler.sampleGroundY(fx, fz) + 0.02f, fz, yaw, 1.15f, halfX = 16.4f * 1.15f, halfZ = 21.4f * 1.15f))
                    }

                    // Rustic timber-and-laterite canal footbridge across the irrigation canal beside SH 75
                    if (plotIdx % 3 == 1 && f.pos.x in -1530f..-1120f) {
                        val brOff = f.halfWidthM + 12.2f
                        val brx = f.pos.x + f.right.x * side * brOff
                        val brz = f.pos.z + f.right.z * side * brOff
                        if (isRoadClear(brx, brz, 5.2f) && isClearOfZone4Preserved(brx, brz, 4.0f)) {
                            val brYaw = atan2(f.right.x * side, f.right.z * side)
                            outInstances.add(SceneryInstance(MODEL_KOLE_RUSTIC_BRIDGE, brx, KeralaGroundHeightSampler.samplePropBaseY(brx, brz), brz, brYaw, 1.0f))
                            registerOcc(brx, brz, 4.5f, false)
                        }
                    }

                    // Traditional Kerala tiled homestead + perched white wetland egrets on raised bund
                    if (plotIdx % 2 == (if (side > 0f) 0 else 1) && f.pos.x !in -1730f..-1555f) {
                        val hx = f.pos.x + f.right.x * side * (f.halfWidthM + 36.0f + rng.range(0f, 8f))
                        val hz = f.pos.z + f.right.z * side * (f.halfWidthM + 36.0f + rng.range(0f, 8f))
                        if (isRoadClear(hx, hz, 10.5f) && isClearOfZone4Preserved(hx, hz, 8.0f)) {
                            val hYaw = atan2(-f.right.x * side, -f.right.z * side) + rng.range(-0.25f, 0.25f)
                            val hScale = rng.range(0.92f, 1.08f)
                            val hHx = 8.45f * hScale
                            val hHz = 6.55f * hScale
                            outInstances.add(SceneryInstance(MODEL_KOLE_EGRET_HOMESTEAD, hx, KeralaGroundHeightSampler.sampleBuildingBaseY(hx, hz, hHx, hHz, hYaw), hz, hYaw, hScale, halfX = hHx, halfZ = hHz))
                            outObbs.add(ObbObstacleInput(hx, hz, cos(hYaw), sin(hYaw), hHx, hHz, ImpactMaterial.CONCRETE_BUILDING, "Kole Homestead Cluster"))
                            registerOcc(hx, hz, 9.5f, true)
                        }
                    }

                    // Coconut palm groves lining SH 75 Kole embankment shoulders & bund crests
                    for (g in 0 until 2) {
                        val palmOff = f.halfWidthM + 7.2f + g * 5.8f + rng.range(0f, 2.4f)
                        val alongJit = rng.range(-14f, 14f)
                        val tx = f.pos.x + f.right.x * side * palmOff + f.tangent.x * alongJit
                        val tz = f.pos.z + f.right.z * side * palmOff + f.tangent.z * alongJit
                        if (f.pos.y < 1.85f && isRoadClear(tx, tz, 4.6f) && isClearOfZone4Preserved(tx, tz, 4.0f) &&
                            !KeralaGroundHeightSampler.isOverBridgeEmbankmentOrWater(tx, tz, 1.5f)
                        ) {
                            val sp = if (g == 0) "coconut_palm" else if ((plotIdx + g) % 3 == 0) "banana_tree" else "coconut_palm"
                            outInstances.add(
                                SceneryInstance(
                                    KeralaTreeSpeciesCatalog.modelId(sp, (plotIdx + g) % 4),
                                    tx, KeralaGroundHeightSampler.sampleTreeBaseY(tx, tz), tz, rng.range(0f, 6.283f), rng.range(0.96f, 1.24f),
                                    leanX = rng.range(-0.08f, 0.08f),
                                    leanZ = rng.range(-0.08f, 0.08f)
                                )
                            )
                        }
                    }
                }
            }

            // Enamavu Sluice & Kole Wetlands Ramsar bilingual sign board
            sh75.frames.minByOrNull { abs(it.pos.x - (-1505f)) }?.let { f ->
                val bx = f.pos.x + f.right.x * (f.halfWidthM + 4.4f)
                val bz = f.pos.z + f.right.z * (f.halfWidthM + 4.4f)
                if (isRoadClear(bx, bz, 2.5f) && isClearOfZone4Preserved(bx, bz, 2.5f)) {
                    val yaw = atan2(-f.right.x, -f.right.z)
                    outInstances.add(SceneryInstance(KeralaScenerySignBaker.freestandingBoardModelId(SignAtlasLayers.Z4_SIGN_KOLE_WETLANDS_ENAMAVU), bx, KeralaGroundHeightSampler.samplePropBaseY(bx, bz), bz, yaw, 1.0f))
                    outCircles.add(CircleObstacleInput(bx, bz, 0.45f, ImpactMaterial.METAL_SIGN_POLE, "Kole Wetlands Board"))
                }
            }
        }

        // Additional Kole paddy & homestead clusters flanking SH 61 (Kanjani-Triprayar wetland edge) & SH 69 (Puzhakkal-Mundur)
        for (road in listOfNotNull(sh61, sh69)) {
            var nextDist = 240f
            var idx = 0
            for (f in road.frames) {
                if (f.cumulativeDist < nextDist) continue
                nextDist = f.cumulativeDist + 92.0f
                idx++
                // Keep clear of Muthuvara LC and Guruvayur/Triprayar dense urban cores
                if (road.id == "ROAD_SH69_THRISSUR_MUTHUVARA_GURUVAYUR" && (f.pos.x < -2150f || f.pos.x > -420f)) continue
                val side = if (idx % 2 == 0) 1f else -1f
                val px = f.pos.x + f.right.x * side * (f.halfWidthM + 28.0f)
                val pz = f.pos.z + f.right.z * side * (f.halfWidthM + 28.0f)
                if (!isRoadClear(px, pz, 18.0f) || !isClearOfZone4Preserved(px, pz, 14.0f)) continue
                val yaw = atan2(f.tangent.x, f.tangent.z)
                val stage = when (idx % 3) {
                    0 -> MODEL_KOLE_PADDY_SPROUT_LUSH
                    1 -> MODEL_KOLE_PADDY_GOLDEN
                    else -> MODEL_KOLE_PADDY_FLOODED
                }
                outInstances.add(SceneryInstance(stage, px, KeralaGroundHeightSampler.sampleGroundY(px, pz) + 0.02f, pz, yaw, 1.0f, halfX = 16.4f, halfZ = 21.4f))
                if (idx % 2 == 0) {
                    val hx = f.pos.x - f.right.x * side * (f.halfWidthM + 26.0f)
                    val hz = f.pos.z - f.right.z * side * (f.halfWidthM + 26.0f)
                    if (isRoadClear(hx, hz, 10.0f) && isClearOfZone4Preserved(hx, hz, 8.0f) && !landUseMap.isDevelopedStreetAt(hx, hz)) {
                        val hYaw = yaw + PI.toFloat() * 0.5f
                        val hHx = 8.45f * 0.96f
                        val hHz = 6.55f * 0.96f
                        outInstances.add(SceneryInstance(MODEL_KOLE_EGRET_HOMESTEAD, hx, KeralaGroundHeightSampler.sampleBuildingBaseY(hx, hz, hHx, hHz, hYaw), hz, hYaw, 0.96f, halfX = hHx, halfZ = hHz))
                        outObbs.add(ObbObstacleInput(hx, hz, cos(hYaw), sin(hYaw), hHx, hHz, ImpactMaterial.CONCRETE_BUILDING, "Kole Homestead Cluster"))
                        registerOcc(hx, hz, 9.5f, true)
                    }
                }
            }
        }

        // Tree-lined embankments flanking Mullurkara Rail Viaduct (Z = 2245..2585), Bharathappuzha riverbanks (Z = 2645..2940), & Poothole Rail Viaduct
        val railEmbankmentTrees = ArrayList<Triple<Float, Float, String>>(96)
        // Mullurkara Rail Viaduct flanks (SH 22 passes around X = 95..99)
        var mz = 2260f
        var mIdx = 0
        while (mz <= 2570f) {
            railEmbankmentTrees.add(Triple(74f - (mIdx % 3) * 4f, mz, if (mIdx % 2 == 0) "coconut_palm" else "bamboo"))
            railEmbankmentTrees.add(Triple(120f + (mIdx % 3) * 5f, mz + 8f, if (mIdx % 3 == 0) "rain_tree" else "coconut_palm"))
            mz += 24f
            mIdx++
        }
        // Bharathappuzha Dual Bridges riverbanks & golden sandbar edges (strictly clear of bridge decks X = 86..138!)
        val riverBankCoords = listOf(
            Triple(66f, 2678f, "bamboo"), Triple(72f, 2722f, "coconut_palm"), Triple(64f, 2776f, "bamboo"),
            Triple(70f, 2834f, "coconut_palm"), Triple(66f, 2892f, "bamboo"), Triple(74f, 2934f, "rain_tree"),
            Triple(150f, 2678f, "coconut_palm"), Triple(158f, 2728f, "bamboo"), Triple(154f, 2784f, "coconut_palm"),
            Triple(164f, 2840f, "bamboo"), Triple(152f, 2896f, "coconut_palm"), Triple(162f, 2936f, "rain_tree"),
            Triple(186f, 2710f, "coconut_palm"), Triple(194f, 2790f, "bamboo"), Triple(188f, 2866f, "coconut_palm")
        )
        railEmbankmentTrees.addAll(riverBankCoords)
        // Poothole Rail Viaduct embankment trees (X ~ -112, Z = -90..70)
        var pzV = -84f
        var pIdx = 0
        while (pzV <= 64f) {
            railEmbankmentTrees.add(Triple(-132f - (pIdx % 2) * 5f, pzV, if (pIdx % 2 == 0) "coconut_palm" else "mango"))
            railEmbankmentTrees.add(Triple(-92f + (pIdx % 2) * 4f, pzV + 6f, if (pIdx % 2 == 0) "bamboo" else "coconut_palm"))
            pzV += 22f
            pIdx++
        }
        for ((idx, spec) in railEmbankmentTrees.withIndex()) {
            val (tx, tz, sp) = spec
            if (!isRoadClear(tx, tz, 4.8f) || !isClearOfZone4Preserved(tx, tz, 4.2f)) continue
            if (KeralaGroundHeightSampler.isOverBridgeEmbankmentOrWater(tx, tz, 1.5f)) continue
            outInstances.add(
                SceneryInstance(
                    KeralaTreeSpeciesCatalog.modelId(sp, idx % 4),
                    tx, KeralaGroundHeightSampler.sampleTreeBaseY(tx, tz), tz, rng.range(0f, 6.283f), rng.range(0.96f, 1.26f),
                    leanX = rng.range(-0.07f, 0.07f),
                    leanZ = rng.range(-0.07f, 0.07f)
                )
            )
        }

        // Mullurkara Rail Viaduct & Bharathappuzha Heritage Bridge bilingual board along SH 22
        sh22?.frames?.minByOrNull { abs(it.pos.z - 2560f) }?.let { f ->
            val bx = f.pos.x + f.right.x * (f.halfWidthM + 3.8f)
            val bz = f.pos.z + f.right.z * (f.halfWidthM + 3.8f)
            if (isRoadClear(bx, bz, 2.5f) && isClearOfZone4Preserved(bx, bz, 2.5f)) {
                val yaw = atan2(-f.right.x, -f.right.z)
                outInstances.add(SceneryInstance(KeralaScenerySignBaker.freestandingBoardModelId(SignAtlasLayers.Z4_SIGN_KOLE_SH75_RAIL_VIADUCT), bx, KeralaGroundHeightSampler.samplePropBaseY(bx, bz), bz, yaw, 1.0f))
                outCircles.add(CircleObstacleInput(bx, bz, 0.45f, ImpactMaterial.METAL_SIGN_POLE, "Mullurkara Viaduct Board"))
            }
        }
    }

    // =========================================================================
    // 15 CURATED STATIC-MERGED ZONE 4 PBR MODELS
    // =========================================================================

    private fun buildWkyMarketArcade(): SceneryModelAsset {
        val mb = SceneryMeshBuilder(260, 220)
        val wallMat = SceneryMatFlags.packMat(BuildingAtlasLayers.WALL_OCHRE_WEATHERED, SceneryMatFlags.ROUGH_RELIEF)
        val shopMat = SceneryMatFlags.packMat(BuildingAtlasLayers.SHUTTER_SHOP_OPEN_INTERIOR, SceneryMatFlags.OPAQUE_MATTE)
        val winMat = SceneryMatFlags.packMat(BuildingAtlasLayers.WIN_OCHRE_SHUTTER_WOOD, SceneryMatFlags.OPAQUE_MATTE)
        val tileMat = SceneryMatFlags.packMat(BuildingAtlasLayers.ROOF_MANGALORE_CLAY_TILE, SceneryMatFlags.ROUGH_RELIEF)
        val awningMat = SceneryMatFlags.packMat(BuildingAtlasLayers.AWNING_CORRUGATED_BLUE_RUST, SceneryMatFlags.ROUGH_RELIEF)
        val plinthMat = SceneryMatFlags.packMat(BuildingAtlasLayers.FOOTPATH_TILE_DRAIN_SLAB, SceneryMatFlags.ROUGH_RELIEF)
        val produceMat = SceneryMatFlags.packMat(BuildingAtlasLayers.GOODS_COCONUT_BANANA_VEG, SceneryMatFlags.OPAQUE_MATTE)

        // Raised granite footpath plinth + ground-floor 3-bay shopfront + recessed open shutters
        mb.addTexturedBox(-7.4f, -0.25f, -4.3f, 7.4f, 0.35f, 4.3f, plinthMat, uScaleFront = 5f)
        mb.addTexturedBox(-7.2f, 0.35f, -4.1f, 7.2f, 3.85f, 3.9f, matFront = shopMat, matBack = shopMat, matLeft = wallMat, matRight = wallMat, matTop = wallMat, uScaleFront = 3f, vScaleFront = 1f)
        // Projecting blue corrugated monsoon shop awning + display crates
        mb.addTexturedBox(-7.3f, 3.45f, 3.85f, 7.3f, 3.72f, 5.15f, awningMat, uScaleFront = 4f)
        mb.addTexturedBox(-5.6f, 0.35f, 3.92f, -2.4f, 1.25f, 4.55f, produceMat, uScaleFront = 2f)
        mb.addTexturedBox(2.2f, 0.35f, 3.92f, 5.5f, 1.25f, 4.55f, produceMat, uScaleFront = 2f)
        // Upper storey with weathered timber louvered windows & concrete chajja sunshade
        mb.addTexturedBox(-7.2f, 3.85f, -4.1f, 7.2f, 7.25f, 3.9f, matFront = winMat, matBack = winMat, matLeft = wallMat, matRight = wallMat, matTop = wallMat, uScaleFront = 3f, vScaleFront = 1f)
        mb.addTexturedBox(-7.45f, 6.75f, 3.85f, 7.45f, 7.05f, 4.45f, wallMat, uScaleFront = 4f)
        addGableRoof(mb, 0f, 7.20f, -0.1f, 7.8f, 4.6f, 2.35f, tileMat)

        val lod0 = mb.build()
        return SceneryModelAsset(MODEL_WKY_MARKET_ARCADE, SceneryAtlasGroup.BUILDINGS_AND_PROPS, 7.8f, 5.2f, 9.8f, lod0, lod0, lod0, lod0MaxDist = 140f, lod1MaxDist = 290f, maxDrawDist = 480f)
    }

    private fun buildWkyBakeryCoolbar(): SceneryModelAsset {
        val mb = SceneryMeshBuilder(220, 180)
        val wallMat = SceneryMatFlags.packMat(BuildingAtlasLayers.WALL_CREAM_WEATHERED, SceneryMatFlags.ROUGH_RELIEF)
        val glassMat = SceneryMatFlags.packMat(BuildingAtlasLayers.SHOPFRONT_GLASS_SHOWROOM, SceneryMatFlags.GLOSSY_METAL)
        val winMat = SceneryMatFlags.packMat(BuildingAtlasLayers.WIN_CREAM_GRILLE, SceneryMatFlags.OPAQUE_MATTE)
        val stallMat = SceneryMatFlags.packMat(BuildingAtlasLayers.MARKET_STALL_COUNTER, SceneryMatFlags.OPAQUE_MATTE)
        val tileMat = SceneryMatFlags.packMat(BuildingAtlasLayers.ROOF_MANGALORE_CLAY_TILE, SceneryMatFlags.ROUGH_RELIEF)
        val awningMat = SceneryMatFlags.packMat(BuildingAtlasLayers.AWNING_CORRUGATED_BLUE_RUST, SceneryMatFlags.ROUGH_RELIEF)

        mb.addTexturedBox(-5.1f, -0.2f, -4.1f, 5.1f, 0.32f, 4.2f, wallMat)
        mb.addTexturedBox(-5.0f, 0.32f, -4.0f, 5.0f, 3.70f, 3.8f, matFront = glassMat, matBack = glassMat, matLeft = wallMat, matRight = wallMat, matTop = wallMat, uScaleFront = 2f)
        // Front bakery snack & coolbar counter with banana-chip jars
        mb.addTexturedBox(-3.6f, 0.32f, 3.82f, 3.6f, 1.38f, 4.42f, stallMat, uScaleFront = 2.5f)
        mb.addTexturedBox(-5.25f, 3.35f, 3.75f, 5.25f, 3.62f, 5.05f, awningMat, uScaleFront = 3f)
        // Upper floor residential/tea-room bay + tiled hip/gable roof
        mb.addTexturedBox(-5.0f, 3.70f, -4.0f, 5.0f, 6.85f, 3.8f, matFront = winMat, matBack = winMat, matLeft = wallMat, matRight = wallMat, matTop = wallMat, uScaleFront = 2f)
        addGableRoof(mb, 0f, 6.80f, -0.1f, 5.5f, 4.4f, 2.0f, tileMat)

        val lod0 = mb.build()
        return SceneryModelAsset(MODEL_WKY_BAKERY_COOLBAR, SceneryAtlasGroup.BUILDINGS_AND_PROPS, 5.6f, 5.1f, 9.0f, lod0, lod0, lod0, lod0MaxDist = 135f, lod1MaxDist = 280f, maxDrawDist = 450f)
    }

    private fun buildWkyThattukadaStall(): SceneryModelAsset {
        val mb = SceneryMeshBuilder(160, 128)
        val teaMat = SceneryMatFlags.packMat(BuildingAtlasLayers.GOODS_TEA_CABINET_SACKS, SceneryMatFlags.OPAQUE_MATTE)
        val counterMat = SceneryMatFlags.packMat(BuildingAtlasLayers.MARKET_STALL_COUNTER, SceneryMatFlags.OPAQUE_MATTE)
        val roofMat = SceneryMatFlags.packMat(BuildingAtlasLayers.ROOF_CORRUGATED_TIN, SceneryMatFlags.ROUGH_RELIEF)
        val poleMat = SceneryMatFlags.packMat(BuildingAtlasLayers.METAL_RUSTED_IRON_POLE, SceneryMatFlags.GLOSSY_METAL)
        val woodMat = SceneryMatFlags.packMat(BuildingAtlasLayers.TIMBER_LOG_STACK, SceneryMatFlags.ROUGH_RELIEF)

        // Concrete slab + open-sided Kerala thattukada dosa counter + tea samovar cabinet + benches
        mb.addTexturedBox(-4.1f, -0.15f, -2.6f, 4.1f, 0.18f, 2.6f, poleMat)
        mb.addTexturedBox(-3.6f, 0.18f, -2.2f, 3.6f, 2.65f, -0.6f, teaMat, uScaleFront = 2.5f)
        mb.addTexturedBox(-3.3f, 0.18f, 0.35f, 3.3f, 1.22f, 1.35f, counterMat, uScaleFront = 2.5f)
        // Customer wooden dining benches
        mb.addTexturedBox(-3.2f, 0.18f, 1.85f, -0.4f, 0.62f, 2.35f, woodMat)
        mb.addTexturedBox(0.4f, 0.18f, 1.85f, 3.2f, 0.62f, 2.35f, woodMat)
        // 4 corner steel canopy posts + sloped tin awning roof
        for (px in floatArrayOf(-3.8f, 3.8f)) {
            for (pz in floatArrayOf(-2.3f, 2.3f)) {
                mb.addTexturedBox(px - 0.08f, 0.18f, pz - 0.08f, px + 0.08f, 3.05f, pz + 0.08f, poleMat)
            }
        }
        addGableRoof(mb, 0f, 2.95f, 0f, 4.4f, 2.95f, 0.85f, roofMat)

        val lod0 = mb.build()
        return SceneryModelAsset(MODEL_WKY_THATTUKADA, SceneryAtlasGroup.BUILDINGS_AND_PROPS, 4.4f, 3.0f, 3.9f, lod0, lod0, lod0, lod0MaxDist = 115f, lod1MaxDist = 230f, maxDrawDist = 340f)
    }

    private fun buildWkyMilmaBooth(): SceneryModelAsset {
        val mb = SceneryMeshBuilder(120, 96)
        val milmaMat = SceneryMatFlags.packMat(BuildingAtlasLayers.MILMA_BOOTH_BLUE_WHITE, SceneryMatFlags.GLOSSY_METAL)
        val roofMat = SceneryMatFlags.packMat(BuildingAtlasLayers.BUSSTAND_BLUE_CORRUGATED_SHED, SceneryMatFlags.ROUGH_RELIEF)
        val plinthMat = SceneryMatFlags.packMat(BuildingAtlasLayers.FOOTPATH_TILE_DRAIN_SLAB, SceneryMatFlags.ROUGH_RELIEF)

        // Compact iconic Kerala Milma blue-and-white roadside dairy booth
        mb.addTexturedBox(-2.35f, -0.15f, -1.95f, 2.35f, 0.22f, 2.05f, plinthMat)
        mb.addTexturedBox(-2.05f, 0.22f, -1.65f, 2.05f, 2.75f, 1.65f, milmaMat)
        // Projecting front serving shelf & sloped cobalt-blue canopy overhang
        mb.addTexturedBox(-1.65f, 1.05f, 1.65f, 1.65f, 1.18f, 2.12f, milmaMat)
        addGableRoof(mb, 0f, 2.70f, 0.15f, 2.55f, 2.25f, 0.65f, roofMat)

        val lod0 = mb.build()
        return SceneryModelAsset(MODEL_WKY_MILMA_BOOTH, SceneryAtlasGroup.BUILDINGS_AND_PROPS, 2.6f, 2.3f, 3.5f, lod0, lod0, lod0, lod0MaxDist = 110f, lod1MaxDist = 220f, maxDrawDist = 330f)
    }

    private fun buildWkyAutoStandBay(): SceneryModelAsset {
        val mb = SceneryMeshBuilder(220, 180)
        val autoMat = SceneryMatFlags.packMat(BuildingAtlasLayers.VEHICLE_AUTO_YELLOW_BLACK, SceneryMatFlags.GLOSSY_METAL)
        val roofMat = SceneryMatFlags.packMat(BuildingAtlasLayers.BUSSTAND_BLUE_CORRUGATED_SHED, SceneryMatFlags.ROUGH_RELIEF)
        val poleMat = SceneryMatFlags.packMat(BuildingAtlasLayers.METAL_RUSTED_IRON_POLE, SceneryMatFlags.GLOSSY_METAL)
        val kerbMat = SceneryMatFlags.packMat(BuildingAtlasLayers.FOOTPATH_TILE_DRAIN_SLAB, SceneryMatFlags.ROUGH_RELIEF)

        // Concrete paved auto-rickshaw stand bay + 3 parked Kerala black-and-yellow autos + canopy
        mb.addTexturedBox(-5.3f, -0.15f, -2.7f, 5.3f, 0.16f, 2.7f, kerbMat, uScaleFront = 4f)
        for (ax in floatArrayOf(-3.2f, 0f, 3.2f)) {
            // Auto body + sloped hood + windshield cabin
            mb.addTexturedBox(ax - 0.72f, 0.20f, -1.15f, ax + 0.72f, 1.05f, 1.15f, autoMat)
            mb.addTexturedBox(ax - 0.66f, 1.05f, -0.95f, ax + 0.66f, 1.72f, 0.72f, autoMat)
        }
        // Shade shelter over drivers' waiting bench at rear of bay
        for (px in floatArrayOf(-4.8f, 0f, 4.8f)) {
            mb.addTexturedBox(px - 0.08f, 0.16f, -2.35f, px + 0.08f, 2.85f, -2.19f, poleMat)
            mb.addTexturedBox(px - 0.08f, 0.16f, -0.95f, px + 0.08f, 2.65f, -0.79f, poleMat)
        }
        mb.addTexturedBox(-5.1f, 2.68f, -2.55f, 5.1f, 2.88f, -0.55f, roofMat, uScaleFront = 3f)

        val lod0 = mb.build()
        return SceneryModelAsset(MODEL_WKY_AUTO_STAND, SceneryAtlasGroup.BUILDINGS_AND_PROPS, 5.4f, 2.8f, 3.1f, lod0, lod0, lod0, lod0MaxDist = 125f, lod1MaxDist = 250f, maxDrawDist = 380f)
    }

    private fun buildWkyBusStopShelter(): SceneryModelAsset {
        val mb = SceneryMeshBuilder(160, 128)
        val kerbMat = SceneryMatFlags.packMat(BuildingAtlasLayers.RAILWAY_PLATFORM_GRANITE_TACTILE, SceneryMatFlags.ROUGH_RELIEF)
        val roofMat = SceneryMatFlags.packMat(BuildingAtlasLayers.BUSSTAND_BLUE_CORRUGATED_SHED, SceneryMatFlags.ROUGH_RELIEF)
        val poleMat = SceneryMatFlags.packMat(BuildingAtlasLayers.TRUSS_SPACEFRAME_STEEL, SceneryMatFlags.GLOSSY_METAL)
        val backMat = SceneryMatFlags.packMat(BuildingAtlasLayers.WALL_CREAM_WEATHERED, SceneryMatFlags.ROUGH_RELIEF)

        // Raised granite passenger boarding platform + rear windscreen + tubular steel waiting shelter
        mb.addTexturedBox(-4.7f, -0.15f, -2.2f, 4.7f, 0.28f, 2.2f, kerbMat, uScaleFront = 4f)
        mb.addTexturedBox(-4.4f, 0.28f, -1.95f, 4.4f, 2.35f, -1.72f, backMat, uScaleFront = 3f)
        // Stainless bench seating
        mb.addTexturedBox(-3.6f, 0.28f, -1.55f, 3.6f, 0.76f, -0.95f, poleMat, uScaleFront = 3f)
        for (px in floatArrayOf(-4.35f, -1.45f, 1.45f, 4.35f)) {
            mb.addTexturedBox(px - 0.08f, 0.28f, -1.85f, px + 0.08f, 3.10f, -1.69f, poleMat)
            mb.addTexturedBox(px - 0.08f, 0.28f, 1.25f, px + 0.08f, 2.95f, 1.41f, poleMat)
        }
        addGableRoof(mb, 0f, 2.96f, -0.15f, 4.85f, 2.05f, 0.65f, roofMat)

        val lod0 = mb.build()
        return SceneryModelAsset(MODEL_WKY_BUS_STOP, SceneryAtlasGroup.BUILDINGS_AND_PROPS, 4.9f, 2.3f, 3.8f, lod0, lod0, lod0, lod0MaxDist = 130f, lod1MaxDist = 260f, maxDrawDist = 420f)
    }

    private fun buildSrrRailYardTracks(): SceneryModelAsset {
        val mb = SceneryMeshBuilder(96, 72)
        val ballastMat = SceneryMatFlags.packMat(BuildingAtlasLayers.RAILWAY_YARD_BALLAST_TRACK, SceneryMatFlags.ROUGH_RELIEF)
        val steelMat = SceneryMatFlags.packMat(BuildingAtlasLayers.RAILWAY_OHE_GALVANISED_STEEL, SceneryMatFlags.GLOSSY_METAL)

        // 42m long broad-gauge railway yard siding bed with crushed granite ballast, sleepers & steel rails
        mb.addTexturedBox(-2.6f, -0.08f, -21.5f, 2.6f, 0.24f, 21.5f, ballastMat, uScaleTop = 1f, vScaleTop = 9f)
        // Twin raised steel rail crowns for realistic specular glint
        mb.addTexturedBox(-0.88f, 0.24f, -21.5f, -0.78f, 0.36f, 21.5f, steelMat)
        mb.addTexturedBox(0.78f, 0.24f, -21.5f, 0.88f, 0.36f, 21.5f, steelMat)
        // Side galvanized OHE traction mast every 42m
        mb.addTexturedBox(-2.45f, 0.15f, -0.15f, -2.15f, 7.20f, 0.15f, steelMat)
        mb.addTexturedBox(-2.25f, 5.85f, -0.08f, 0.95f, 6.02f, 0.08f, steelMat)

        val lod0 = mb.build()
        return SceneryModelAsset(MODEL_SRR_RAIL_YARD_TRACKS, SceneryAtlasGroup.BUILDINGS_AND_PROPS, 2.8f, 22.0f, 7.4f, lod0, lod0, lod0, lod0MaxDist = 150f, lod1MaxDist = 320f, maxDrawDist = 520f)
    }

    private fun buildSrrSignalGantry(): SceneryModelAsset {
        val mb = SceneryMeshBuilder(220, 180)
        val steelMat = SceneryMatFlags.packMat(BuildingAtlasLayers.RAILWAY_OHE_GALVANISED_STEEL, SceneryMatFlags.GLOSSY_METAL)
        val trussMat = SceneryMatFlags.packMat(BuildingAtlasLayers.TRUSS_SPACEFRAME_STEEL, SceneryMatFlags.GLOSSY_METAL)
        val signalMat = SceneryMatFlags.packMat(BuildingAtlasLayers.BOLLARD_SS_YELLOW_REFLECTIVE, SceneryMatFlags.EMISSIVE_SIGN)
        val darkMat = SceneryMatFlags.packMat(BuildingAtlasLayers.METAL_RUSTED_IRON_POLE, SceneryMatFlags.GLOSSY_METAL)

        // Wide Southern Railway portal steel lattice signal gantry spanning 3 parallel yard tracks (±9.2m)
        for (lx in floatArrayOf(-8.8f, 8.8f)) {
            mb.addTexturedBox(lx - 0.45f, -0.2f, -0.55f, lx + 0.45f, 0.65f, 0.55f, darkMat)
            mb.addTexturedBox(lx - 0.32f, 0.65f, -0.32f, lx + 0.32f, 8.60f, 0.32f, steelMat, vScaleFront = 4f)
        }
        // Overhead steel lattice box bridge girder at Y = 6.90..8.35m (100% clear above locomotives!)
        mb.addTexturedBox(-9.15f, 6.95f, -0.45f, 9.15f, 8.25f, 0.45f, trussMat, uScaleFront = 8f)
        // 3 suspended 3-aspect Indian Railways color-light signal heads with hoods
        for (sx in floatArrayOf(-5.6f, 0f, 5.6f)) {
            mb.addTexturedBox(sx - 0.18f, 5.85f, -0.22f, sx + 0.18f, 7.05f, 0.22f, darkMat)
            mb.addTexturedBox(sx - 0.28f, 5.92f, -0.34f, sx + 0.28f, 6.82f, 0.34f, signalMat)
        }

        val lod0 = mb.build()
        return SceneryModelAsset(MODEL_SRR_SIGNAL_GANTRY, SceneryAtlasGroup.BUILDINGS_AND_PROPS, 9.2f, 0.8f, 8.8f, lod0, lod0, lod0, lod0MaxDist = 160f, lod1MaxDist = 340f, maxDrawDist = 560f)
    }

    private fun buildSrrRailwayQuarters(): SceneryModelAsset {
        val mb = SceneryMeshBuilder(220, 180)
        val qWallMat = SceneryMatFlags.packMat(BuildingAtlasLayers.RAILWAY_QUARTERS_OCHRE_VERANDA, SceneryMatFlags.ROUGH_RELIEF)
        val brickMat = SceneryMatFlags.packMat(BuildingAtlasLayers.WALL_COLONIAL_ARCH_BRICK, SceneryMatFlags.ROUGH_RELIEF)
        val tileMat = SceneryMatFlags.packMat(BuildingAtlasLayers.ROOF_MANGALORE_CLAY_TILE, SceneryMatFlags.ROUGH_RELIEF)
        val creamMat = SceneryMatFlags.packMat(BuildingAtlasLayers.WALL_CREAM_WEATHERED, SceneryMatFlags.ROUGH_RELIEF)

        // Authentic Southern Railway colonial bungalow staff quarters with red-oxide front veranda & Mangalore hip roof
        mb.addTexturedBox(-7.4f, -0.25f, -4.5f, 7.4f, 0.55f, 4.6f, brickMat, uScaleFront = 4f)
        mb.addTexturedBox(-7.1f, 0.55f, -4.2f, 7.1f, 4.10f, 2.75f, qWallMat, uScaleFront = 3.5f, uScaleSide = 2.5f)
        // Pillared front veranda colonnade (+Z = 2.75..4.45)
        for (px in floatArrayOf(-6.8f, -3.4f, 0f, 3.4f, 6.8f)) {
            mb.addTexturedBox(px - 0.18f, 0.55f, 4.05f, px + 0.18f, 3.35f, 4.41f, creamMat)
        }
        mb.addTexturedBox(-7.3f, 3.25f, 2.75f, 7.3f, 3.65f, 4.65f, tileMat, uScaleFront = 4f)
        addGableRoof(mb, 0f, 4.05f, -0.7f, 7.65f, 3.85f, 2.25f, tileMat)

        val lod0 = mb.build()
        return SceneryModelAsset(MODEL_SRR_RAILWAY_QUARTERS, SceneryAtlasGroup.BUILDINGS_AND_PROPS, 7.7f, 4.8f, 6.5f, lod0, lod0, lod0, lod0MaxDist = 145f, lod1MaxDist = 310f, maxDrawDist = 520f)
    }

    private fun buildSrrJunctionLodge(): SceneryModelAsset {
        val mb = SceneryMeshBuilder(280, 230)
        val wallMat = SceneryMatFlags.packMat(BuildingAtlasLayers.WALL_FADED_BLUE_WEATHERED, SceneryMatFlags.ROUGH_RELIEF)
        val shopMat = SceneryMatFlags.packMat(BuildingAtlasLayers.SHUTTER_SHOP_OPEN_INTERIOR, SceneryMatFlags.OPAQUE_MATTE)
        val winMat = SceneryMatFlags.packMat(BuildingAtlasLayers.WIN_BLUE_GRILLE, SceneryMatFlags.OPAQUE_MATTE)
        val roofMat = SceneryMatFlags.packMat(BuildingAtlasLayers.ROOF_FLAT_TARRED_CONCRETE, SceneryMatFlags.ROUGH_RELIEF)
        val tankMat = SceneryMatFlags.packMat(BuildingAtlasLayers.TANK_SINTEX_BLACK_RIBBED, SceneryMatFlags.GLOSSY_METAL)
        val plinthMat = SceneryMatFlags.packMat(BuildingAtlasLayers.FOOTPATH_TILE_DRAIN_SLAB, SceneryMatFlags.ROUGH_RELIEF)

        // 3-storey Shoranur Junction transit lodge & ground-floor shops (facing SH 22)
        mb.addTexturedBox(-7.7f, -0.25f, -4.7f, 7.7f, 0.35f, 4.7f, plinthMat, uScaleFront = 5f)
        mb.addTexturedBox(-7.5f, 0.35f, -4.5f, 7.5f, 3.85f, 4.4f, matFront = shopMat, matBack = shopMat, matLeft = wallMat, matRight = wallMat, matTop = wallMat, uScaleFront = 3.5f)
        mb.addTexturedBox(-7.5f, 3.85f, -4.5f, 7.5f, 10.65f, 4.4f, matFront = winMat, matBack = winMat, matLeft = wallMat, matRight = wallMat, matTop = wallMat, uScaleFront = 3.5f, vScaleFront = 2f)
        // Projecting concrete chajjas + terrace parapet + Sintex tanks
        mb.addTexturedBox(-7.75f, 7.05f, 4.35f, 7.75f, 7.32f, 4.95f, wallMat)
        mb.addTexturedBox(-7.75f, 10.45f, -4.7f, 7.75f, 11.45f, 4.7f, wallMat, matTop = roofMat)
        mb.addTexturedBox(-4.8f, 11.45f, -1.8f, -3.2f, 13.05f, -0.2f, tankMat)
        mb.addTexturedBox(3.0f, 11.45f, -1.8f, 4.6f, 13.05f, -0.2f, tankMat)

        val lod0 = mb.build()
        return SceneryModelAsset(MODEL_SRR_JUNCTION_LODGE, SceneryAtlasGroup.BUILDINGS_AND_PROPS, 7.9f, 5.0f, 13.2f, lod0, lod0, lod0, lod0MaxDist = 155f, lod1MaxDist = 340f, maxDrawDist = 560f)
    }

    private fun buildKolePaddyPlot(
        id: String,
        paddyLayerA: Int,
        paddyLayerB: Int,
        glossyWater: Boolean
    ): SceneryModelAsset {
        val mb = SceneryMeshBuilder(140, 112)
        val matA = SceneryMatFlags.packMat(paddyLayerA, if (glossyWater) SceneryMatFlags.GLOSSY_METAL else SceneryMatFlags.OPAQUE_MATTE)
        val matB = SceneryMatFlags.packMat(paddyLayerB, SceneryMatFlags.OPAQUE_MATTE)
        val bundMat = SceneryMatFlags.packMat(BuildingAtlasLayers.KOLE_MUD_BUND_REEDS, SceneryMatFlags.ROUGH_RELIEF)

        // 32m x 42m terraced Kole wetland paddy field divided into 2 growth-stage subplots by raised mud bunds (varambu)
        mb.addTexturedBox(-15.5f, -0.05f, -20.5f, 15.5f, 0.14f, -0.45f, matA, uScaleTop = 5f, vScaleTop = 3.5f)
        mb.addTexturedBox(-15.5f, -0.05f, 0.45f, 15.5f, 0.16f, 20.5f, matB, uScaleTop = 5f, vScaleTop = 3.5f)
        // Perimeter & central raised compacted-earth Kole bunds (varambu walkways)
        mb.addTexturedBox(-16.2f, -0.05f, -21.2f, 16.2f, 0.56f, -19.9f, bundMat, uScaleTop = 6f)
        mb.addTexturedBox(-16.2f, -0.05f, 19.9f, 16.2f, 0.56f, 21.2f, bundMat, uScaleTop = 6f)
        mb.addTexturedBox(-16.2f, -0.05f, -0.65f, 16.2f, 0.52f, 0.65f, bundMat, uScaleTop = 6f)
        mb.addTexturedBox(-16.2f, -0.05f, -21.0f, -14.9f, 0.56f, 21.0f, bundMat, vScaleTop = 7f)
        mb.addTexturedBox(14.9f, -0.05f, -21.0f, 16.2f, 0.56f, 21.0f, bundMat, vScaleTop = 7f)

        val lod0 = mb.build()
        return SceneryModelAsset(id, SceneryAtlasGroup.BUILDINGS_AND_PROPS, 16.4f, 21.4f, 0.7f, lod0, lod0, lod0, lod0MaxDist = 170f, lod1MaxDist = 380f, maxDrawDist = 640f)
    }

    private fun buildKoleRusticCanalBridge(): SceneryModelAsset {
        val mb = SceneryMeshBuilder(160, 128)
        val stoneMat = SceneryMatFlags.packMat(BuildingAtlasLayers.KUTHIRAN_STONE_RETAINING_WALL, SceneryMatFlags.ROUGH_RELIEF)
        val timberMat = SceneryMatFlags.packMat(BuildingAtlasLayers.JETTY_GRANITE_TIMBER, SceneryMatFlags.ROUGH_RELIEF)
        val woodMat = SceneryMatFlags.packMat(BuildingAtlasLayers.TIMBER_LOG_STACK, SceneryMatFlags.ROUGH_RELIEF)
        val bundMat = SceneryMatFlags.packMat(BuildingAtlasLayers.KOLE_MUD_BUND_REEDS, SceneryMatFlags.ROUGH_RELIEF)

        // Rustic Kole irrigation canal footbridge with laterite/granite piers, timber deck & bamboo handrails
        for (px in floatArrayOf(-5.2f, -1.6f, 1.6f, 5.2f)) {
            mb.addTexturedBox(px - 0.55f, -0.2f, -1.45f, px + 0.55f, 1.25f, 1.45f, stoneMat)
        }
        // Approach earth steps on both canal banks
        mb.addTexturedBox(-7.4f, -0.15f, -1.55f, -5.0f, 1.10f, 1.55f, bundMat)
        mb.addTexturedBox(5.0f, -0.15f, -1.55f, 7.4f, 1.10f, 1.55f, bundMat)
        // Timber plank footbridge deck spanning 11.4m across canal
        mb.addTexturedBox(-5.6f, 1.20f, -1.35f, 5.6f, 1.44f, 1.35f, timberMat, uScaleTop = 4f)
        // Rustic bamboo/timber side handrails & posts
        for (side in floatArrayOf(-1.26f, 1.26f)) {
            mb.addTexturedBox(-5.5f, 2.28f, side - 0.06f, 5.5f, 2.38f, side + 0.06f, woodMat)
            mb.addTexturedBox(-5.5f, 1.82f, side - 0.05f, 5.5f, 1.90f, side + 0.05f, woodMat)
            for (rx in floatArrayOf(-5.2f, -2.6f, 0f, 2.6f, 5.2f)) {
                mb.addTexturedBox(rx - 0.06f, 1.40f, side - 0.06f, rx + 0.06f, 2.42f, side + 0.06f, woodMat)
            }
        }

        val lod0 = mb.build()
        return SceneryModelAsset(MODEL_KOLE_RUSTIC_BRIDGE, SceneryAtlasGroup.BUILDINGS_AND_PROPS, 7.5f, 1.7f, 2.5f, lod0, lod0, lod0, lod0MaxDist = 135f, lod1MaxDist = 280f, maxDrawDist = 450f)
    }

    private fun buildKoleEgretHomesteadCluster(): SceneryModelAsset {
        val mb = SceneryMeshBuilder(260, 210)
        val lateriteMat = SceneryMatFlags.packMat(BuildingAtlasLayers.WALL_LATERITE_TERRACOTTA, SceneryMatFlags.ROUGH_RELIEF)
        val wallMat = SceneryMatFlags.packMat(BuildingAtlasLayers.WALL_CREAM_WEATHERED, SceneryMatFlags.ROUGH_RELIEF)
        val winMat = SceneryMatFlags.packMat(BuildingAtlasLayers.WIN_OCHRE_SHUTTER_WOOD, SceneryMatFlags.OPAQUE_MATTE)
        val tileMat = SceneryMatFlags.packMat(BuildingAtlasLayers.ROOF_MANGALORE_CLAY_TILE, SceneryMatFlags.ROUGH_RELIEF)
        val whiteMat = SceneryMatFlags.packMat(BuildingAtlasLayers.CHURCH_WHITE_ARCH_GLASS, SceneryMatFlags.OPAQUE_MATTE)
        val woodMat = SceneryMatFlags.packMat(BuildingAtlasLayers.TIMBER_LOG_STACK, SceneryMatFlags.ROUGH_RELIEF)
        val bundMat = SceneryMatFlags.packMat(BuildingAtlasLayers.KOLE_MUD_BUND_REEDS, SceneryMatFlags.ROUGH_RELIEF)

        // Raised earthen & laterite homestead island pad above Kole water level
        mb.addTexturedBox(-8.5f, -0.15f, -6.5f, 8.5f, 0.72f, 6.5f, bundMat, uScaleTop = 4f, vScaleTop = 3f)
        // Traditional Kerala tiled cottage (nalukettu-inspired pitched roof & front sit-out veranda)
        mb.addTexturedBox(-5.4f, 0.72f, -3.6f, 5.4f, 1.35f, 3.8f, lateriteMat, uScaleFront = 3f)
        mb.addTexturedBox(-5.1f, 1.35f, -3.3f, 5.1f, 4.30f, 2.4f, matFront = winMat, matBack = winMat, matLeft = wallMat, matRight = wallMat, matTop = wallMat, uScaleFront = 2.5f)
        for (px in floatArrayOf(-4.8f, -1.6f, 1.6f, 4.8f)) {
            mb.addTexturedBox(px - 0.14f, 1.35f, 3.35f, px + 0.14f, 3.65f, 3.63f, woodMat)
        }
        addGableRoof(mb, 0f, 4.25f, 0.1f, 6.1f, 4.2f, 2.35f, tileMat)

        // Flock of 4 sculpted white wetland egrets perched along wooden stakes & mud bund edge!
        val egretPos = arrayOf(
            Pair(-7.2f, 4.8f),
            Pair(-5.4f, 5.3f),
            Pair(6.2f, 4.5f),
            Pair(7.4f, -3.8f)
        )
        for ((ex, ez) in egretPos) {
            mb.addTexturedBox(ex - 0.06f, 0.55f, ez - 0.06f, ex + 0.06f, 1.65f, ez + 0.06f, woodMat)
            // Slender legs + graceful white egret body + S-neck + pointed bill
            mb.addTexturedBox(ex - 0.16f, 1.75f, ez - 0.24f, ex + 0.16f, 2.06f, ez + 0.24f, whiteMat)
            mb.addTexturedBox(ex - 0.05f, 2.04f, ez + 0.10f, ex + 0.05f, 2.46f, ez + 0.22f, whiteMat)
            mb.addTexturedBox(ex - 0.04f, 2.36f, ez + 0.22f, ex + 0.04f, 2.42f, ez + 0.44f, lateriteMat)
        }

        val lod0 = mb.build()
        return SceneryModelAsset(MODEL_KOLE_EGRET_HOMESTEAD, SceneryAtlasGroup.BUILDINGS_AND_PROPS, 8.8f, 6.8f, 6.8f, lod0, lod0, lod0, lod0MaxDist = 145f, lod1MaxDist = 310f, maxDrawDist = 520f)
    }

    private fun addGableRoof(
        mb: SceneryMeshBuilder,
        cx: Float,
        baseY: Float,
        cz: Float,
        halfW: Float,
        halfD: Float,
        ridgeH: Float,
        mat: Float
    ) {
        val x0 = cx - halfW
        val x1 = cx + halfW
        val z0 = cz - halfD
        val z1 = cz + halfD
        val topY = baseY + ridgeH
        val slopeLen = hypot(halfD, ridgeH).coerceAtLeast(0.1f)
        val ny = halfD / slopeLen
        val nz = ridgeH / slopeLen

        // Front roof slope (+Z)
        mb.addQuad(
            x0, baseY, z1, 0f, 2f, 0.85f, 0f,
            x1, baseY, z1, 3f, 2f, 0.85f, 0f,
            x1, topY, cz, 3f, 0f, 1.0f, 0f,
            x0, topY, cz, 0f, 0f, 1.0f, 0f,
            0f, ny, nz, mat
        )
        // Rear roof slope (-Z)
        mb.addQuad(
            x1, baseY, z0, 0f, 2f, 0.85f, 0f,
            x0, baseY, z0, 3f, 2f, 0.85f, 0f,
            x0, topY, cz, 3f, 0f, 1.0f, 0f,
            x1, topY, cz, 0f, 0f, 1.0f, 0f,
            0f, ny, -nz, mat
        )
        // West & East gable triangles (as degenerate quads)
        mb.addQuad(
            x0, baseY, z0, 0f, 1f, 0.82f, 0f,
            x0, baseY, z1, 2f, 1f, 0.82f, 0f,
            x0, topY, cz, 1f, 0f, 0.96f, 0f,
            x0, topY, cz, 1f, 0f, 0.96f, 0f,
            -1f, 0f, 0f, mat
        )
        mb.addQuad(
            x1, baseY, z1, 0f, 1f, 0.82f, 0f,
            x1, baseY, z0, 2f, 1f, 0.82f, 0f,
            x1, topY, cz, 1f, 0f, 0.96f, 0f,
            x1, topY, cz, 1f, 0f, 0.96f, 0f,
            1f, 0f, 0f, mat
        )
    }
}
