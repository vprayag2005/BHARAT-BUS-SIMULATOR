package com.bharatbussim.game.scenery.buildings

import com.bharatbussim.game.model.BusTerminalRegistry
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
import com.bharatbussim.game.scenery.trees.KeralaTreeSpeciesCatalog
import com.bharatbussim.game.ui.Zone5Nh66CoastalRenderer
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.sin

/**
 * Zone 5 Curated Photorealistic Static-Merged Coastal & Temple-Town Kit (NH 66, GLES 3.0):
 *  - Guruvayur: Sree Krishna Temple East Nada multi-tier Gopuram + brass chuttuvilakku walls +
 *    Dwajasthambham + Rudratheertham stepped ghat, Guruvayur pilgrimage bus stand shed, tall
 *    pilgrim tourist lodges, prasadam/flower/coconut vendor stalls, and silk & gold showrooms.
 *  - Chavakkad: Coastal fish market hall with blue ice boxes, Chavakkad Juma Masjid landmark,
 *    ornate Gulf-style NRI villas, coastal market frontage, granite boulder seawall (kallidum)
 *    with beached colorful wooden fishing boats (vallams) and drying nets.
 *  - Chettuva & Nattika: Traditional cantilevered teak Chinese fishing nets (cheena vala),
 *    Chettuva fishing harbour boathouses & moored boats, mangrove & coconut-fringed estuary banks,
 *    and Nattika Toll Plaza perimeter admin/rest canopies cleanly outside the preserved 10+2 lane
 *    Nattika Toll Plaza & Chettuva Bridge.
 *  - Triprayar: Calm riverside Sree Rama temple pavilion & stepped Meenootu water ghat on Canoli
 *    Canal, riverside timber jetty & fish stalls, and palm-fringed canal banks.
 *  - Kottapuram / Kodungallur NW-3: Palm-fringed Periyar lagoon granite revetments, harbour quay
 *    and Moothakunnam coastal frontage cleanly outside the preserved Kottapuram Bridge & NH 66 fuel stations.
 */
internal object KeralaZone5KitBuilder {

    const val MODEL_GVR_EAST_NADA_TEMPLE = "z5_gvr_east_nada_temple"
    const val MODEL_GVR_BUS_STAND_SHED = "z5_gvr_bus_stand_shed"
    const val MODEL_GVR_PILGRIM_LODGE = "z5_gvr_pilgrim_lodge"
    const val MODEL_GVR_PRASADAM_FLOWER_STALL = "z5_gvr_prasadam_flower_stall"
    const val MODEL_GVR_SILK_GOLD_SHOWROOM = "z5_gvr_silk_gold_showroom"

    const val MODEL_CVK_FISH_MARKET_HALL = "z5_cvk_fish_market_hall"
    const val MODEL_CVK_JUMA_MASJID = "z5_cvk_juma_masjid"
    const val MODEL_CVK_GULF_VILLA = "z5_cvk_gulf_villa"
    const val MODEL_CVK_SEAWALL_BOATS_NETS = "z5_cvk_seawall_boats_nets"

    const val MODEL_CHT_CHINESE_NET = "z5_cht_chinese_net_harbour"
    const val MODEL_CHT_HARBOUR_BOATHOUSE = "z5_cht_harbour_boathouse_boats"
    const val MODEL_NTK_TOLL_ADMIN_BAY = "z5_ntk_toll_admin_rest_bay"

    const val MODEL_TPR_SRIRAMA_TEMPLE_GHAT = "z5_tpr_srirama_temple_ghat"
    const val MODEL_TPR_RIVERSIDE_JETTY_STALLS = "z5_tpr_riverside_jetty_stalls"
    const val MODEL_KTP_LAGOON_REVETMENT_QUAY = "z5_ktp_lagoon_revetment_quay"

    // Preserved NH 66 Coastal Fuel Stations (ThrissurFuelStationSystem.kt)
    private const val VADANAPPALLY_FUEL_X = -3225.0f
    private const val VADANAPPALLY_FUEL_Z = -665.0f
    private const val MATHILAKAM_FUEL_X = -1815.0f
    private const val MATHILAKAM_FUEL_Z = -3335.0f

    fun buildAllZone5Models(): Map<String, SceneryModelAsset> {
        val out = LinkedHashMap<String, SceneryModelAsset>(18)
        out[MODEL_GVR_EAST_NADA_TEMPLE] = buildGvrEastNadaTemple()
        out[MODEL_GVR_BUS_STAND_SHED] = buildGvrBusStandShed()
        out[MODEL_GVR_PILGRIM_LODGE] = buildGvrPilgrimLodge()
        out[MODEL_GVR_PRASADAM_FLOWER_STALL] = buildGvrPrasadamFlowerStall()
        out[MODEL_GVR_SILK_GOLD_SHOWROOM] = buildGvrSilkGoldShowroom()

        out[MODEL_CVK_FISH_MARKET_HALL] = buildCvkFishMarketHall()
        out[MODEL_CVK_JUMA_MASJID] = buildCvkJumaMasjid()
        out[MODEL_CVK_GULF_VILLA] = buildCvkGulfVilla()
        out[MODEL_CVK_SEAWALL_BOATS_NETS] = buildCvkSeawallBoatsNets()

        out[MODEL_CHT_CHINESE_NET] = buildChtChineseNetHarbour()
        out[MODEL_CHT_HARBOUR_BOATHOUSE] = buildChtHarbourBoathouse()
        out[MODEL_NTK_TOLL_ADMIN_BAY] = buildNtkTollAdminRestBay()

        out[MODEL_TPR_SRIRAMA_TEMPLE_GHAT] = buildTprSriramaTempleGhat()
        out[MODEL_TPR_RIVERSIDE_JETTY_STALLS] = buildTprRiversideJettyStalls()
        out[MODEL_KTP_LAGOON_REVETMENT_QUAY] = buildKtpLagoonRevetmentQuay()
        return out
    }

    fun appendZone5Placements(
        roads: List<ThrissurOsmRoad>,
        outInstances: MutableList<SceneryInstance>,
        outObbs: MutableList<ObbObstacleInput>,
        outCircles: MutableList<CircleObstacleInput>,
        isRoadClear: (Float, Float, Float) -> Boolean,
        registerOcc: (Float, Float, Float, Boolean) -> Unit
    ) {
        val rng = DeterministicRng(50260660L)
        val gvrRd = roads.find { it.id == "ROAD_KANJANI_TO_GURUVAYUR_CHAVAKKAD" }
        val nhNorth = roads.find { it.id == "ROAD_NH66_CHAVAKKAD_TO_TRIPRAYAR" }
        val nhSouth = roads.find { it.id == "ROAD_NH66_TRIPRAYAR_TO_KOTTAPURAM" }

        fun isNh66ServiceRoadStretch(z: Float, y: Float): Boolean {
            if (y > 0.25f) return false
            if (z > 900f) return false
            if (z in (Zone5Nh66CoastalRenderer.CHETTUVA_RAMP_SOUTH_Z - 35f)..(Zone5Nh66CoastalRenderer.CHETTUVA_RAMP_NORTH_Z + 35f)) return false
            if (z in -1265f..-1175f) return false
            if (z in (Zone5Nh66CoastalRenderer.NATTIKA_FLARE_SOUTH_END_Z - 25f)..(Zone5Nh66CoastalRenderer.NATTIKA_FLARE_NORTH_START_Z + 25f)) return false
            if (z in -2505f..-2325f) return false
            if (z in (Zone5Nh66CoastalRenderer.CANOLI_RAMP_SOUTH_Z - 35f)..(Zone5Nh66CoastalRenderer.CANOLI_RAMP_NORTH_Z + 35f)) return false
            if (z in (Zone5Nh66CoastalRenderer.KOTTAPURAM_RAMP_SOUTH_Z - 35f)..(Zone5Nh66CoastalRenderer.KOTTAPURAM_RAMP_NORTH_Z + 35f)) return false
            if (z < -4360f) return false
            return true
        }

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
        }

        fun isClearOfZone5Preserved(x: Float, z: Float, r: Float): Boolean {
            if (hypot(x - VADANAPPALLY_FUEL_X, z - VADANAPPALLY_FUEL_Z) < 48f + r) return false
            if (hypot(x - MATHILAKAM_FUEL_X, z - MATHILAKAM_FUEL_Z) < 48f + r) return false
            // Preserved Nattika 10+2 lane Toll Plaza & flare (Z = -1985..-1715)
            if (z in (Zone5Nh66CoastalRenderer.NATTIKA_FLARE_SOUTH_END_Z - 16f - r)..(Zone5Nh66CoastalRenderer.NATTIKA_FLARE_NORTH_START_Z + 16f + r)) {
                val flareHW = Zone5Nh66CoastalRenderer.nattikaFlareHalfWidthAtZ(z)
                if (abs(x - Zone5Nh66CoastalRenderer.NATTIKA_CENTER_X) < flareHW + r + 3.5f) return false
            }
            // Preserved Chettuva Bridge deck & ramps
            if (z in (Zone5Nh66CoastalRenderer.CHETTUVA_RAMP_SOUTH_Z - 10f - r)..(Zone5Nh66CoastalRenderer.CHETTUVA_RAMP_NORTH_Z + 10f + r) &&
                abs(x - Zone5Nh66CoastalRenderer.CHETTUVA_CENTER_X) < 16.5f + r
            ) return false
            // Preserved Canoli Canal Bridge deck & ramps
            if (z in (Zone5Nh66CoastalRenderer.CANOLI_RAMP_SOUTH_Z - 10f - r)..(Zone5Nh66CoastalRenderer.CANOLI_RAMP_NORTH_Z + 10f + r) &&
                abs(x - Zone5Nh66CoastalRenderer.CANOLI_CENTER_X) < 16.5f + r
            ) return false
            // Preserved Kottapuram NW-3 Bridge deck & ramps
            if (z in (Zone5Nh66CoastalRenderer.KOTTAPURAM_RAMP_SOUTH_Z - 10f - r)..(Zone5Nh66CoastalRenderer.KOTTAPURAM_RAMP_NORTH_Z + 10f + r) &&
                abs(x - Zone5Nh66CoastalRenderer.KOTTAPURAM_CENTER_X) < 16.5f + r
            ) return false
            // Guruvayur Rudratheertham animated pond basin
            if (x in (-2629f - r)..(-2577f + r) && z in (1289f - r)..(1329f + r)) return false
            // All 7 reserved bus terminal plots (Triprayar, Chavakkad, Guruvayur, etc.)
            if (BusTerminalRegistry.isInsideAnyTerminalPlot(x, z, r)) return false
            return true
        }

        fun placeAlongCoastalRoad(
            road: ThrissurOsmRoad?,
            targetX: Float,
            targetZ: Float,
            side: Float,
            extraOffset: Float,
            modelId: String,
            halfX: Float,
            halfZ: Float,
            scale: Float,
            label: String,
            signLayer: Int = -1,
            signY: Float = 4.1f,
            isNh66: Boolean = true
        ): Boolean {
            val r = road ?: return false
            val f = if (isNh66) {
                r.frames.minByOrNull { abs(it.pos.z - targetZ) }
            } else {
                r.frames.minByOrNull { abs(it.pos.x - targetX) }
            } ?: return false
            val axisErr = if (isNh66) abs(f.pos.z - targetZ) else abs(f.pos.x - targetX)
            if (axisErr > 40f || f.pos.y > 0.35f) return false
            val svcExt = com.bharatbussim.game.ui.KeralaMedianAndServiceBuilder.serviceRoadSideExtentM(r, f, side)
            val servicePad = kotlin.math.max(if (isNh66 && isNh66ServiceRoadStretch(f.pos.z, f.pos.y)) 9.6f else 0f, svcExt + 0.6f)
            val frontExt = when (modelId) {
                MODEL_GVR_PILGRIM_LODGE -> 5.45f
                MODEL_GVR_PRASADAM_FLOWER_STALL -> 3.40f
                MODEL_GVR_SILK_GOLD_SHOWROOM -> 5.25f
                MODEL_CVK_FISH_MARKET_HALL -> 5.05f
                else -> halfZ
            } * scale
            val off = f.halfWidthM + servicePad + frontExt + maxOf(extraOffset, 3.45f)
            val px = f.pos.x + f.right.x * side * off
            val pz = f.pos.z + f.right.z * side * off
            val depthClear = (halfZ * scale + 1.4f).coerceAtLeast(2.8f)
            val endSpan = halfX * scale * 0.85f
            val leftClear = isRoadClear(px - f.tangent.x * endSpan, pz - f.tangent.z * endSpan, depthClear)
            val rightClear = isRoadClear(px + f.tangent.x * endSpan, pz + f.tangent.z * endSpan, depthClear)
            val clearR = (maxOf(halfX, halfZ) * scale).coerceAtLeast(3.2f)
            if (!isRoadClear(px, pz, depthClear) || !leftClear || !rightClear || !isClearOfZone5Preserved(px, pz, depthClear)) return false
            val faceX = -f.right.x * side
            val faceZ = -f.right.z * side
            val signYaw = atan2(faceX, -faceZ)
            val yaw = atan2(-faceX, faceZ)
            val cosY = cos(yaw); val sinY = sin(yaw)
            val hx = halfX * scale; val hz = halfZ * scale
            for (k in outObbs.indices) {
                val o = outObbs[k]
                if (KeralaGroundHeightSampler.obbsOverlap2D(px, pz, cosY, sinY, hx, hz, o.cx, o.cz, o.cosYaw, o.sinYaw, o.halfX, o.halfZ, 0.05f)) {
                    return false
                }
            }
            val baseY = KeralaGroundHeightSampler.sampleBuildingBaseY(px, pz, hx, hz, yaw)
            outInstances.add(SceneryInstance(modelId, px, baseY, pz, yaw, scale, halfX = hx, halfZ = hz))
            addSolidObb(px, pz, hx, hz, yaw, label)
            registerOcc(px, pz, clearR, true)
            if (signLayer >= 0) {
                val (frontExtent, clearSignY) = when (modelId) {
                    MODEL_GVR_PILGRIM_LODGE -> 5.45f to 3.25f
                    MODEL_GVR_PRASADAM_FLOWER_STALL -> 3.40f to 2.28f
                    MODEL_GVR_SILK_GOLD_SHOWROOM -> 5.25f to 3.25f
                    MODEL_CVK_FISH_MARKET_HALL -> 5.05f to 3.20f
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
        // 1. GURUVAYUR TEMPLE TOWN:
        //    East Nada Sree Krishna Temple Gopuram + Bus Stand + Pilgrim Lodges +
        //    Prasadam / Flower / Coconut Stalls + Silk & Gold Showrooms
        // =====================================================================
        // Iconic East Nada Temple Gopuram & Chuttumathil (X = -2598, Z = 1258, cleanly East of Guruvayur East Nada Ave!)
        val gvrTempleX = -2598f
        val gvrTempleZ = 1258f
        if (isRoadClear(gvrTempleX, gvrTempleZ, 16.0f) && isClearOfZone5Preserved(gvrTempleX, gvrTempleZ, 12.0f)) {
            val ty = KeralaGroundHeightSampler.sampleBuildingBaseY(gvrTempleX, gvrTempleZ, 14.5f, 18.0f, -PI.toFloat() * 0.5f)
            outInstances.add(SceneryInstance(MODEL_GVR_EAST_NADA_TEMPLE, gvrTempleX, ty, gvrTempleZ, -PI.toFloat() * 0.5f, 1.0f))
            addSolidObb(gvrTempleX, gvrTempleZ, 14.5f, 18.0f, -PI.toFloat() * 0.5f, "Guruvayur East Nada Temple")
            registerOcc(gvrTempleX, gvrTempleZ, 19.0f, true)
        }
        // Guruvayur 10-bay pilgrim terminal is now built inside its reserved SPECIAL_TERMINAL plot by BusTerminalsWorldProvider.

        // Dense Guruvayur temple-town frontage along ROAD_KANJANI_TO_GURUVAYUR_CHAVAKKAD around (-2420..-3100, 1040..1260)
        placeAlongCoastalRoad(gvrRd, -2520f, 1020f, -1f, 3.2f, MODEL_GVR_PILGRIM_LODGE, 8.2f, 5.2f, 1.0f, "Guruvayur Pilgrim Residency East", SignAtlasLayers.Z5_SIGN_GVR_PILGRIM_LODGE, 4.4f, isNh66 = false)
        placeAlongCoastalRoad(gvrRd, -2565f, 1060f, 1f, 3.2f, MODEL_GVR_PRASADAM_FLOWER_STALL, 5.8f, 3.2f, 1.0f, "Guruvayur Prasadam & Flower Arcade", SignAtlasLayers.Z5_SIGN_GVR_PRASADAM_FLOWERS, 3.3f, isNh66 = false)
        placeAlongCoastalRoad(gvrRd, -2612f, 1104f, -1f, 3.2f, MODEL_GVR_SILK_GOLD_SHOWROOM, 8.4f, 5.2f, 1.0f, "Guruvayur Kasavu Silks & Gold", SignAtlasLayers.Z5_SIGN_GVR_SILK_GOLD, 4.4f, isNh66 = false)
        placeAlongCoastalRoad(gvrRd, -2648f, 1148f, 1f, 3.2f, MODEL_GVR_PRASADAM_FLOWER_STALL, 5.8f, 3.2f, 1.0f, "East Nada Coconut & Garland Stall", SignAtlasLayers.Z5_SIGN_GVR_PRASADAM_FLOWERS, 3.3f, isNh66 = false)
        placeAlongCoastalRoad(gvrRd, -2688f, 1188f, -1f, 3.4f, MODEL_GVR_PILGRIM_LODGE, 8.2f, 5.2f, 1.0f, "Nandanam Pilgrim Lodge", SignAtlasLayers.Z5_SIGN_GVR_PILGRIM_LODGE, 4.4f, isNh66 = false)
        placeAlongCoastalRoad(gvrRd, -2740f, 1168f, 1f, 3.2f, MODEL_GVR_PRASADAM_FLOWER_STALL, 5.8f, 3.2f, 1.0f, "Guruvayur West Nada Prasadam Stall", SignAtlasLayers.SHOP_GURUVAYUR_PRASADAM, 3.3f, isNh66 = false)
        placeAlongCoastalRoad(gvrRd, -2805f, 1145f, -1f, 3.2f, MODEL_GVR_SILK_GOLD_SHOWROOM, 8.4f, 5.2f, 0.98f, "Guruvayur Wedding Gold Emporium", SignAtlasLayers.Z5_SIGN_GVR_SILK_GOLD, 4.3f, isNh66 = false)
        placeAlongCoastalRoad(gvrRd, -2870f, 1122f, 1f, 3.2f, MODEL_GVR_PILGRIM_LODGE, 8.2f, 5.2f, 0.96f, "Guruvayur Tourist Residency", SignAtlasLayers.Z5_SIGN_GVR_PILGRIM_LODGE, 4.3f, isNh66 = false)
        placeAlongCoastalRoad(gvrRd, -2945f, 1098f, -1f, 3.2f, MODEL_GVR_PRASADAM_FLOWER_STALL, 5.8f, 3.2f, 1.0f, "Guruvayur Outer Ring Flower Vendors", SignAtlasLayers.SHOP_FLOWER_COCONUT, 3.3f, isNh66 = false)

        // Guruvayur East Nada bilingual welcome board
        gvrRd?.frames?.minByOrNull { hypot(it.pos.x - (-2660f), it.pos.z - 1170f) }?.let { f ->
            val bx = f.pos.x + f.right.x * (f.halfWidthM + 3.8f)
            val bz = f.pos.z + f.right.z * (f.halfWidthM + 3.8f)
            if (isRoadClear(bx, bz, 2.6f) && isClearOfZone5Preserved(bx, bz, 2.6f)) {
                val yaw = atan2(-f.right.x, -f.right.z)
                outInstances.add(SceneryInstance(KeralaScenerySignBaker.freestandingBoardModelId(SignAtlasLayers.Z5_SIGN_GVR_EAST_NADA_TEMPLE), bx, KeralaGroundHeightSampler.samplePropBaseY(bx, bz), bz, yaw, 1.05f))
                outCircles.add(CircleObstacleInput(bx, bz, 0.45f, ImpactMaterial.METAL_SIGN_POLE, "Guruvayur Temple Board"))
            }
        }

        // Sacred Banyan, Peepal & Coconut palms framing Guruvayur Rudratheertham pond & temple precinct
        val gvrSacredTrees = listOf(
            Triple(-2638f, 1310f, "peepal"), Triple(-2570f, 1310f, "peepal"),
            Triple(-2602f, 1336f, "coconut_palm"), Triple(-2586f, 1338f, "coconut_palm"),
            Triple(-2640f, 1244f, "peepal"), Triple(-2568f, 1244f, "coconut_palm")
        )
        for ((idx, t) in gvrSacredTrees.withIndex()) {
            val (tx, tz, sp) = t
            if (isRoadClear(tx, tz, 5.0f) && isClearOfZone5Preserved(tx, tz, 4.0f)) {
                outInstances.add(SceneryInstance(KeralaTreeSpeciesCatalog.modelId(sp, idx % 4), tx, KeralaGroundHeightSampler.sampleTreeBaseY(tx, tz), tz, rng.range(0f, 6.283f), rng.range(1.0f, 1.24f)))
            }
        }

        // =====================================================================
        // 2. CHAVAKKAD COASTAL TOWN:
        //    Fish market hall, Juma Masjid, ornate Gulf villas, coastal bazaar,
        //    granite boulder seawall (kallidum), beached fishing boats & drying nets
        // =====================================================================
        placeAlongCoastalRoad(gvrRd, -4240f, 1028f, -1f, 3.4f, MODEL_CVK_GULF_VILLA, 7.6f, 5.4f, 1.0f, "Chavakkad Gulf NRI Villa East", isNh66 = false)
        placeAlongCoastalRoad(gvrRd, -4310f, 1025f, 1f, 3.4f, MODEL_CVK_JUMA_MASJID, 9.6f, 7.2f, 1.0f, "Chavakkad Juma Masjid", isNh66 = false)
        placeAlongCoastalRoad(gvrRd, -4385f, 1022f, -1f, 3.4f, MODEL_CVK_FISH_MARKET_HALL, 8.6f, 4.8f, 1.0f, "Chavakkad Coastal Fish Market", SignAtlasLayers.Z5_SIGN_CVK_FISH_MARKET, 4.0f, isNh66 = false)
        placeAlongCoastalRoad(gvrRd, -4445f, 1020f, 1f, 3.4f, MODEL_GVR_SILK_GOLD_SHOWROOM, 8.4f, 5.2f, 0.94f, "Chavakkad Coastal Bazaar", SignAtlasLayers.Z5_SIGN_CVK_COASTAL_BAZAAR, 4.2f, isNh66 = false)

        // Chavakkad NH 66 coastal corridor heading South toward Chettuva (Z = 960..620)
        placeAlongCoastalRoad(nhNorth, -4480f, 945f, 1f, 3.4f, MODEL_CVK_FISH_MARKET_HALL, 8.6f, 4.8f, 0.96f, "Chavakkad Beach Fish Auction Hall", SignAtlasLayers.Z5_SIGN_CVK_FISH_MARKET, 4.0f)
        placeAlongCoastalRoad(nhNorth, -4410f, 860f, -1f, 3.6f, MODEL_CVK_GULF_VILLA, 7.6f, 5.4f, 1.0f, "Chavakkad Coastal Gulf Villa")
        placeAlongCoastalRoad(nhNorth, -4290f, 740f, 1f, 3.6f, MODEL_CVK_GULF_VILLA, 7.6f, 5.4f, 0.96f, "Blangad Coastal Villa")
        placeAlongCoastalRoad(nhNorth, -4120f, 620f, -1f, 3.6f, MODEL_CVK_JUMA_MASJID, 9.6f, 7.2f, 0.92f, "Orumanayur Coastal Masjid")

        // Chavakkad Beach Granite Seawall (Kallidum) + Colorful Beached Fishing Boats & Drying Nets (West of X = -4516)
        for (sz in floatArrayOf(1012f, 1048f, 1108f, 1144f)) {
            val sx = -4530f
            if (isRoadClear(sx, sz, 9.5f) && isClearOfZone5Preserved(sx, sz, 6.0f)) {
                outInstances.add(SceneryInstance(MODEL_CVK_SEAWALL_BOATS_NETS, sx, KeralaGroundHeightSampler.sampleGroundY(sx, sz), sz, 0f, 1.0f))
                registerOcc(sx, sz, 11.0f, false)
            }
        }

        // =====================================================================
        // 3. CHETTUVA BACKWATERS BRIDGE & HARBOUR + NATTIKA TOLL PLAZA SURROUNDINGS
        //    Chinese fishing nets, harbour boathouses, palm-fringed estuary banks,
        //    and Nattika Toll Plaza perimeter rest/admin canopies (100% outside 10+2 lanes!)
        // =====================================================================
        // Chettuva Chinese Fishing Nets (Cheena Vala) & Fishing Harbour Boathouses flanking estuary (X = -3664, Z = 100..330)
        val chettuvaNets = listOf(
            Triple(-3724f, 128f, 0.35f),
            Triple(-3752f, 206f, 0.15f),
            Triple(-3718f, 298f, -0.30f),
            Triple(-3604f, 146f, PI.toFloat() - 0.30f),
            Triple(-3592f, 268f, PI.toFloat() + 0.25f)
        )
        for ((nx, nz, nYaw) in chettuvaNets) {
            if (isRoadClear(nx, nz, 8.5f) && isClearOfZone5Preserved(nx, nz, 6.0f)) {
                outInstances.add(SceneryInstance(MODEL_CHT_CHINESE_NET, nx, KeralaGroundHeightSampler.sampleGroundY(nx, nz), nz, nYaw, 1.0f))
                registerOcc(nx, nz, 8.0f, false)
            }
        }
        val chettuvaHarbourSites = listOf(
            Triple(-3718f, 368f, PI.toFloat() * 0.5f),
            Triple(-3608f, 368f, -PI.toFloat() * 0.5f),
            Triple(-3722f, 66f, PI.toFloat() * 0.5f),
            Triple(-3606f, 68f, -PI.toFloat() * 0.5f)
        )
        for ((hx, hz, hYaw) in chettuvaHarbourSites) {
            if (isRoadClear(hx, hz, 9.0f) && isClearOfZone5Preserved(hx, hz, 7.0f)) {
                val hy = KeralaGroundHeightSampler.sampleBuildingBaseY(hx, hz, 7.2f, 4.4f, hYaw)
                outInstances.add(SceneryInstance(MODEL_CHT_HARBOUR_BOATHOUSE, hx, hy, hz, hYaw, 1.0f))
                addSolidObb(hx, hz, 7.2f, 4.4f, hYaw, "Chettuva Harbour Boathouse")
                registerOcc(hx, hz, 8.5f, true)
            }
        }

        // Chettuva Fishing Harbour & Backwaters bilingual sign board North of Chettuva Bridge
        nhNorth?.frames?.minByOrNull { abs(it.pos.z - 445f) }?.let { f ->
            val bx = f.pos.x + f.right.x * (f.halfWidthM + 4.4f)
            val bz = f.pos.z + f.right.z * (f.halfWidthM + 4.4f)
            if (isRoadClear(bx, bz, 2.8f) && isClearOfZone5Preserved(bx, bz, 2.8f)) {
                val yaw = atan2(-f.right.x, -f.right.z)
                outInstances.add(SceneryInstance(KeralaScenerySignBaker.freestandingBoardModelId(SignAtlasLayers.Z5_SIGN_CHT_HARBOUR_BACKWATERS), bx, KeralaGroundHeightSampler.samplePropBaseY(bx, bz), bz, yaw, 1.05f))
                outCircles.add(CircleObstacleInput(bx, bz, 0.45f, ImpactMaterial.METAL_SIGN_POLE, "Chettuva Harbour Board"))
            }
        }

        // Nattika Toll Plaza Perimeter Admin & Highway Rest Canopies (strictly outside 34.8m toll flare at X = tx ± 46.5m!)
        val ntkX = Zone5Nh66CoastalRenderer.NATTIKA_CENTER_X
        val ntkZ = Zone5Nh66CoastalRenderer.NATTIKA_CENTER_Z
        for (side in floatArrayOf(-1f, 1f)) {
            val ax = ntkX + side * 47.5f
            val az = ntkZ + side * 12.0f
            if (isRoadClear(ax, az, 9.0f) && isClearOfZone5Preserved(ax, az, 6.0f)) {
                val yaw = if (side > 0f) -PI.toFloat() * 0.5f else PI.toFloat() * 0.5f
                val ay = KeralaGroundHeightSampler.sampleBuildingBaseY(ax, az, 7.4f, 4.4f, yaw)
                outInstances.add(SceneryInstance(MODEL_NTK_TOLL_ADMIN_BAY, ax, ay, az, yaw, 1.0f))
                addSolidObb(ax, az, 7.4f, 4.4f, yaw, "Nattika Toll Rest Canopy")
                registerOcc(ax, az, 8.5f, true)
            }
        }
        // Vadanappally / Nattika highway coastal frontage cleanly away from Vadanappally Fuel Station (-3225, -665) & Nattika toll flare
        placeAlongCoastalRoad(nhNorth, -3420f, -260f, -1f, 3.6f, MODEL_CVK_GULF_VILLA, 7.6f, 5.4f, 0.96f, "Engandiyur Coastal Villa")
        placeAlongCoastalRoad(nhNorth, -3010f, -1040f, 1f, 3.6f, MODEL_CVK_FISH_MARKET_HALL, 8.6f, 4.8f, 0.94f, "Vadanappally Coastal Market", SignAtlasLayers.SHOP_FISH_MEAT, 4.0f)
        placeAlongCoastalRoad(nhNorth, -2760f, -1420f, -1f, 3.6f, MODEL_CVK_GULF_VILLA, 7.6f, 5.4f, 1.0f, "Nattika Coastal Villa")

        // =====================================================================
        // 4. TRIPRAYAR RIVERSIDE TEMPLE TOWN & CANOLI CANAL:
        //    Calm riverside Sree Rama Temple Pavilion & Meenootu Water Ghat,
        //    riverside timber jetty, fish stalls, and palm-fringed Canoli Canal banks
        // =====================================================================
        // Triprayar Sree Rama Temple Pavilion & Meenootu Water Ghat on East bank of Canoli Canal (X = -2166, Z = -2656)
        val tprGhatX = -2166f
        val tprGhatZ = -2656f
        if (isRoadClear(tprGhatX, tprGhatZ, 12.0f) && isClearOfZone5Preserved(tprGhatX, tprGhatZ, 9.0f)) {
            val gy = KeralaGroundHeightSampler.sampleBuildingBaseY(tprGhatX, tprGhatZ, 10.5f, 7.8f, -PI.toFloat() * 0.5f)
            outInstances.add(SceneryInstance(MODEL_TPR_SRIRAMA_TEMPLE_GHAT, tprGhatX, gy, tprGhatZ, -PI.toFloat() * 0.5f, 1.0f))
            addSolidObb(tprGhatX, tprGhatZ, 10.5f, 7.8f, -PI.toFloat() * 0.5f, "Triprayar Sree Rama Temple Ghat")
            registerOcc(tprGhatX, tprGhatZ, 12.5f, true)
        }
        // Riverside timber jetties & fresh coastal fish stalls flanking Triprayar & Canoli Canal approaches
        val tprJettySites = listOf(
            Triple(-2276f, -2648f, PI.toFloat() * 0.5f),
            Triple(-2274f, -2718f, PI.toFloat() * 0.5f),
            Triple(-2168f, -2722f, -PI.toFloat() * 0.5f)
        )
        for ((jx, jz, jYaw) in tprJettySites) {
            if (isRoadClear(jx, jz, 8.5f) && isClearOfZone5Preserved(jx, jz, 6.5f)) {
                outInstances.add(SceneryInstance(MODEL_TPR_RIVERSIDE_JETTY_STALLS, jx, KeralaGroundHeightSampler.sampleGroundY(jx, jz), jz, jYaw, 1.0f))
                registerOcc(jx, jz, 8.5f, true)
            }
        }
        // Triprayar calm temple-town commercial frontage North of Canoli Bridge (Z = -2240..-2480)
        placeAlongCoastalRoad(nhNorth, -2310f, -2255f, 1f, 3.6f, MODEL_GVR_PRASADAM_FLOWER_STALL, 5.8f, 3.2f, 0.96f, "Triprayar Flower & Temple Stall", SignAtlasLayers.SHOP_FLOWER_COCONUT, 3.3f)
        placeAlongCoastalRoad(nhNorth, -2248f, -2350f, -1f, 3.6f, MODEL_CVK_FISH_MARKET_HALL, 8.6f, 4.8f, 0.92f, "Triprayar Riverside Fish Stalls", SignAtlasLayers.SHOP_TRIPRAYAR_HANDLOOM, 4.0f)
        placeAlongCoastalRoad(nhNorth, -2220f, -2445f, 1f, 3.6f, MODEL_GVR_PILGRIM_LODGE, 8.2f, 5.2f, 0.92f, "Triprayar Riverside Residency", SignAtlasLayers.SHOP_TOURIST_LODGE, 4.2f)

        // Triprayar Sree Rama Temple & Canoli Canal Jetty bilingual sign board
        nhSouth?.frames?.minByOrNull { abs(it.pos.z - (-2518f)) }?.let { f ->
            val bx = f.pos.x + f.right.x * (f.halfWidthM + 4.4f)
            val bz = f.pos.z + f.right.z * (f.halfWidthM + 4.4f)
            if (isRoadClear(bx, bz, 2.8f) && isClearOfZone5Preserved(bx, bz, 2.8f)) {
                val yaw = atan2(-f.right.x, -f.right.z)
                outInstances.add(SceneryInstance(KeralaScenerySignBaker.freestandingBoardModelId(SignAtlasLayers.Z5_SIGN_TPR_SRIRAMA_GHAT_FISH), bx, KeralaGroundHeightSampler.samplePropBaseY(bx, bz), bz, yaw, 1.05f))
                outCircles.add(CircleObstacleInput(bx, bz, 0.45f, ImpactMaterial.METAL_SIGN_POLE, "Triprayar Temple Ghat Board"))
            }
        }

        // =====================================================================
        // 5. KOTTAPURAM / KODUNGALLUR NW-3 LAGOON BANKS & MOOTHAKUNNAM FRONTAGE
        //    Cleanly outside Kottapuram Bridge (-1520, -4320..-3780) & Mathilakam Fuel (-1815, -3335)
        // =====================================================================
        placeAlongCoastalRoad(nhSouth, -2120f, -2980f, -1f, 3.6f, MODEL_CVK_GULF_VILLA, 7.6f, 5.4f, 0.98f, "Mathilakam Coastal Villa")
        placeAlongCoastalRoad(nhSouth, -1620f, -3540f, 1f, 3.6f, MODEL_CVK_FISH_MARKET_HALL, 8.6f, 4.8f, 0.94f, "Kodungallur Harbour Fish Market", SignAtlasLayers.SHOP_CHETTUVA_BOAT_TACKLE, 4.0f)

        // Kottapuram NW-3 Lagoon stone revetments & boat quays flanking North & South lagoon banks
        val ktpBankSites = listOf(
            Triple(-1576f, -3845f, PI.toFloat() * 0.5f),
            Triple(-1464f, -3845f, -PI.toFloat() * 0.5f),
            Triple(-1578f, -4248f, PI.toFloat() * 0.5f),
            Triple(-1462f, -4248f, -PI.toFloat() * 0.5f),
            Triple(-1556f, -4412f, PI.toFloat() * 0.5f), // Moothakunnam west coastal waiting pavilion & quay
            Triple(-1482f, -4412f, -PI.toFloat() * 0.5f) // Moothakunnam east coastal quay
        )
        for ((kx, kz, kYaw) in ktpBankSites) {
            if (isRoadClear(kx, kz, 9.5f) && isClearOfZone5Preserved(kx, kz, 7.0f)) {
                outInstances.add(SceneryInstance(MODEL_KTP_LAGOON_REVETMENT_QUAY, kx, KeralaGroundHeightSampler.sampleGroundY(kx, kz), kz, kYaw, 1.0f))
                registerOcc(kx, kz, 9.5f, true)
            }
        }
        // Kottapuram NW-3 Bridge & Moothakunnam bilingual welcome board
        nhSouth?.frames?.minByOrNull { abs(it.pos.z - (-3728f)) }?.let { f ->
            val bx = f.pos.x + f.right.x * (f.halfWidthM + 4.4f)
            val bz = f.pos.z + f.right.z * (f.halfWidthM + 4.4f)
            if (isRoadClear(bx, bz, 2.8f) && isClearOfZone5Preserved(bx, bz, 2.8f)) {
                val yaw = atan2(-f.right.x, -f.right.z)
                outInstances.add(SceneryInstance(KeralaScenerySignBaker.freestandingBoardModelId(SignAtlasLayers.Z5_SIGN_KTP_NW3_MOOTHAKUNNAM), bx, KeralaGroundHeightSampler.samplePropBaseY(bx, bz), bz, yaw, 1.05f))
                outCircles.add(CircleObstacleInput(bx, bz, 0.45f, ImpactMaterial.METAL_SIGN_POLE, "Kottapuram NW-3 Board"))
            }
        }

        // =====================================================================
        // 6. PALM-FRINGED BACKWATER VIEWS ALONG CHETTUVA, CANOLI CANAL, KOTTAPURAM & NH 66 COAST
        // =====================================================================
        val backwaterPalms = ArrayList<Triple<Float, Float, String>>(120)
        // Chettuva estuary north/south banks (Z = 55..90 & 342..385, wide X = -3840..-3490)
        var bx = -3830f
        var bIdx = 0
        while (bx <= -3500f) {
            if (abs(bx - Zone5Nh66CoastalRenderer.CHETTUVA_CENTER_X) > 28f) {
                backwaterPalms.add(Triple(bx, 72f + (bIdx % 3) * 6f, if (bIdx % 4 == 0) "bamboo" else "coconut_palm"))
                backwaterPalms.add(Triple(bx + 10f, 356f + (bIdx % 3) * 6f, "coconut_palm"))
            }
            bx += 22f
            bIdx++
        }
        // Triprayar Canoli Canal palm-fringed banks (Z = -2605..-2585 & -2725..-2745, X = -2430..-2010)
        var cx = -2420f
        var cIdx = 0
        while (cx <= -2020f) {
            if (abs(cx - Zone5Nh66CoastalRenderer.CANOLI_CENTER_X) > 26f) {
                backwaterPalms.add(Triple(cx, -2594f + (cIdx % 3) * 5f, "coconut_palm"))
                backwaterPalms.add(Triple(cx + 8f, -2734f - (cIdx % 3) * 5f, if (cIdx % 4 == 0) "banana_tree" else "coconut_palm"))
            }
            cx += 24f
            cIdx++
        }
        // Kottapuram Periyar Lagoon north/south palm-fringed shorebanks (Z = -3840..-3810 & -4255..-4285, X = -1820..-1220)
        var kx = -1810f
        var kIdx = 0
        while (kx <= -1230f) {
            if (abs(kx - Zone5Nh66CoastalRenderer.KOTTAPURAM_CENTER_X) > 30f) {
                backwaterPalms.add(Triple(kx, -3822f + (kIdx % 3) * 6f, "coconut_palm"))
                backwaterPalms.add(Triple(kx + 12f, -4266f - (kIdx % 3) * 6f, if (kIdx % 5 == 0) "rain_tree" else "coconut_palm"))
            }
            kx += 26f
            kIdx++
        }
        // Chavakkad Beach coconut fringe immediately inland of the granite boulder seawall (X = -4514..-4498, Z = 985..1165)
        var cz = 995f
        while (cz <= 1155f) {
            backwaterPalms.add(Triple(-4514f, cz, "coconut_palm"))
            cz += 18f
        }
        for ((idx, t) in backwaterPalms.withIndex()) {
            val (tx, tz, sp) = t
            if (!isRoadClear(tx, tz, 5.0f) || !isClearOfZone5Preserved(tx, tz, 4.5f)) continue
            if (KeralaGroundHeightSampler.isOverBridgeEmbankmentOrWater(tx, tz, 1.5f)) continue
            outInstances.add(
                SceneryInstance(
                    KeralaTreeSpeciesCatalog.modelId(sp, idx % 4),
                    tx, KeralaGroundHeightSampler.sampleTreeBaseY(tx, tz), tz, rng.range(0f, 6.283f), rng.range(0.98f, 1.28f),
                    leanX = rng.range(-0.10f, 0.10f),
                    leanZ = rng.range(-0.10f, 0.10f)
                )
            )
        }
    }

    // =========================================================================
    // 15 CURATED STATIC-MERGED ZONE 5 PBR MODELS
    // =========================================================================

    private fun buildGvrEastNadaTemple(): SceneryModelAsset {
        val mb = SceneryMeshBuilder(420, 360)
        val lampWallMat = SceneryMatFlags.packMat(BuildingAtlasLayers.GURUVAYUR_TEMPLE_LAMP_WALL, SceneryMatFlags.EMISSIVE_SIGN)
        val templeWhiteMat = SceneryMatFlags.packMat(BuildingAtlasLayers.TEMPLE_WHITE_LATERITE_GOLD, SceneryMatFlags.ROUGH_RELIEF)
        val copperRoofMat = SceneryMatFlags.packMat(BuildingAtlasLayers.TEMPLE_COPPER_ROOF_SHIKHARA, SceneryMatFlags.GLOSSY_METAL)
        val goldMat = SceneryMatFlags.packMat(BuildingAtlasLayers.TEMPLE_GOLDEN_COPPER_KALASAM, SceneryMatFlags.GLOSSY_METAL)
        val lateriteMat = SceneryMatFlags.packMat(BuildingAtlasLayers.LATERITE_CHUTTUMATHIL_WALL, SceneryMatFlags.ROUGH_RELIEF)
        val teakMat = SceneryMatFlags.packMat(BuildingAtlasLayers.TIMBER_LOG_STACK, SceneryMatFlags.ROUGH_RELIEF)

        // Grand Guruvayur East Nada Temple Chuttumathil courtyard wall + Chuttuvilakku brass oil lamps
        mb.addTexturedBox(-16.5f, -0.25f, -12.5f, 16.5f, 0.55f, 12.5f, lateriteMat, uScaleTop = 6f, vScaleTop = 5f)
        mb.addTexturedBox(-15.8f, 0.55f, 8.8f, -5.2f, 4.15f, 10.2f, lampWallMat, uScaleFront = 3f)
        mb.addTexturedBox(5.2f, 0.55f, 8.8f, 15.8f, 4.15f, 10.2f, lampWallMat, uScaleFront = 3f)
        mb.addTexturedBox(-15.8f, 0.55f, -11.5f, 15.8f, 4.15f, -10.1f, templeWhiteMat, uScaleFront = 6f)
        // Multi-tier Kerala East Nada Gopuram gateway (+Z = 5.5..11.2)
        mb.addTexturedBox(-5.6f, 0.55f, 5.4f, -2.4f, 5.55f, 10.8f, templeWhiteMat, uScaleFront = 2f)
        mb.addTexturedBox(2.4f, 0.55f, 5.4f, 5.6f, 5.55f, 10.8f, templeWhiteMat, uScaleFront = 2f)
        mb.addTexturedBox(-5.6f, 4.35f, 5.4f, 5.6f, 5.65f, 10.8f, teakMat, uScaleFront = 3f)
        addFlaredRoof(mb, 0f, 5.55f, 8.1f, 7.6f, 4.2f, 4.8f, 2.6f, 3.6f, copperRoofMat)
        // Upper carved wooden tier + steep copper-clad roof + 3 golden stupika kalasams
        mb.addTexturedBox(-4.4f, 9.15f, 5.8f, 4.4f, 11.85f, 10.4f, teakMat, uScaleFront = 3f)
        addFlaredRoof(mb, 0f, 11.75f, 8.1f, 6.2f, 3.4f, 1.2f, 0.8f, 4.8f, copperRoofMat)
        mb.addTexturedBox(-2.8f, 16.45f, 7.85f, 2.8f, 16.95f, 8.35f, goldMat)
        for (kx in floatArrayOf(-2.0f, 0f, 2.0f)) {
            mb.addTexturedBox(kx - 0.24f, 16.95f, 7.86f, kx + 0.24f, 18.65f, 8.34f, goldMat)
        }
        // Inner golden Sreekovil sanctum roof visible inside courtyard
        mb.addTexturedBox(-5.2f, 0.55f, -5.8f, 5.2f, 5.2f, 2.4f, lampWallMat, uScaleFront = 2.5f)
        addFlaredRoof(mb, 0f, 5.15f, -1.7f, 6.6f, 5.0f, 1.1f, 0.9f, 4.4f, goldMat)
        // Tall gleaming golden Dwajasthambham flagstaff in front of East Nada (+Z = 12.1)
        mb.addTexturedBox(-1.15f, 0.55f, 11.1f, 1.15f, 1.85f, 13.1f, templeWhiteMat)
        mb.addTexturedBox(-0.28f, 1.85f, 11.82f, 0.28f, 15.8f, 12.38f, goldMat, vScaleFront = 5f)
        mb.addTexturedBox(-0.78f, 15.6f, 11.52f, 0.78f, 16.35f, 12.68f, goldMat)

        val lod0 = mb.build()
        return SceneryModelAsset(MODEL_GVR_EAST_NADA_TEMPLE, SceneryAtlasGroup.BUILDINGS_AND_PROPS, 16.8f, 13.4f, 19.2f, lod0, lod0, lod0, lod0MaxDist = 175f, lod1MaxDist = 400f, maxDrawDist = 720f)
    }

    private fun buildGvrBusStandShed(): SceneryModelAsset {
        val mb = SceneryMeshBuilder(220, 180)
        val platMat = SceneryMatFlags.packMat(BuildingAtlasLayers.RAILWAY_PLATFORM_GRANITE_TACTILE, SceneryMatFlags.ROUGH_RELIEF)
        val trussMat = SceneryMatFlags.packMat(BuildingAtlasLayers.TRUSS_SPACEFRAME_STEEL, SceneryMatFlags.GLOSSY_METAL)
        val roofMat = SceneryMatFlags.packMat(BuildingAtlasLayers.BUSSTAND_BLUE_CORRUGATED_SHED, SceneryMatFlags.ROUGH_RELIEF)
        val wallMat = SceneryMatFlags.packMat(BuildingAtlasLayers.WALL_CREAM_WEATHERED, SceneryMatFlags.ROUGH_RELIEF)

        // Wide Guruvayur pilgrimage bus terminal concourse platform + blue sawtooth roof + ticket kiosk
        mb.addTexturedBox(-11.8f, -0.2f, -5.8f, 11.8f, 0.38f, 5.8f, platMat, uScaleTop = 8f, vScaleTop = 3f)
        mb.addTexturedBox(-9.5f, 0.38f, -5.2f, -3.5f, 3.35f, -1.8f, wallMat, uScaleFront = 2f)
        for (px in floatArrayOf(-10.8f, -5.4f, 0f, 5.4f, 10.8f)) {
            mb.addTexturedBox(px - 0.16f, 0.38f, -4.8f, px + 0.16f, 4.95f, -4.48f, trussMat)
            mb.addTexturedBox(px - 0.16f, 0.38f, 4.48f, px + 0.16f, 4.95f, 4.8f, trussMat)
        }
        mb.addTexturedBox(-12.2f, 4.85f, -6.1f, 12.2f, 5.45f, 6.1f, trussMat, uScaleFront = 8f)
        addGableRoof(mb, 0f, 5.40f, 0f, 12.4f, 6.2f, 1.85f, roofMat)

        val lod0 = mb.build()
        return SceneryModelAsset(MODEL_GVR_BUS_STAND_SHED, SceneryAtlasGroup.BUILDINGS_AND_PROPS, 12.5f, 6.3f, 7.4f, lod0, lod0, lod0, lod0MaxDist = 155f, lod1MaxDist = 340f, maxDrawDist = 560f)
    }

    private fun buildGvrPilgrimLodge(): SceneryModelAsset {
        val mb = SceneryMeshBuilder(300, 250)
        val wallMat = SceneryMatFlags.packMat(BuildingAtlasLayers.WALL_OCHRE_WEATHERED, SceneryMatFlags.ROUGH_RELIEF)
        val shopMat = SceneryMatFlags.packMat(BuildingAtlasLayers.SHOPFRONT_TILED_ENTRANCE, SceneryMatFlags.GLOSSY_METAL)
        val winMat = SceneryMatFlags.packMat(BuildingAtlasLayers.WIN_CREAM_GRILLE, SceneryMatFlags.OPAQUE_MATTE)
        val roofMat = SceneryMatFlags.packMat(BuildingAtlasLayers.ROOF_MANGALORE_CLAY_TILE, SceneryMatFlags.ROUGH_RELIEF)
        val tankMat = SceneryMatFlags.packMat(BuildingAtlasLayers.TANK_SINTEX_WHITE_SOLAR, SceneryMatFlags.GLOSSY_METAL)

        // 4-storey Guruvayur pilgrim tourist residency with pillared portico, balcony grilles & tiled cornice
        mb.addTexturedBox(-8.1f, -0.25f, -5.1f, 8.1f, 0.38f, 5.1f, wallMat)
        mb.addTexturedBox(-7.9f, 0.38f, -4.9f, 7.9f, 4.05f, 4.8f, matFront = shopMat, matBack = shopMat, matLeft = wallMat, matRight = wallMat, matTop = wallMat, uScaleFront = 3.5f)
        mb.addTexturedBox(-7.9f, 4.05f, -4.9f, 7.9f, 13.85f, 4.8f, matFront = winMat, matBack = winMat, matLeft = wallMat, matRight = wallMat, matTop = wallMat, uScaleFront = 3.5f, vScaleFront = 3f)
        // Projecting balcony slabs per floor + traditional pitched clay-tile roof crown + solar water heaters
        for (fy in floatArrayOf(7.15f, 10.45f)) {
            mb.addTexturedBox(-8.15f, fy, 4.75f, 8.15f, fy + 0.32f, 5.45f, wallMat)
        }
        addGableRoof(mb, 0f, 13.80f, -0.05f, 8.5f, 5.4f, 2.35f, roofMat)
        mb.addTexturedBox(-5.0f, 13.85f, -3.5f, -3.2f, 15.25f, -1.8f, tankMat)

        val lod0 = mb.build()
        return SceneryModelAsset(MODEL_GVR_PILGRIM_LODGE, SceneryAtlasGroup.BUILDINGS_AND_PROPS, 8.6f, 5.6f, 16.4f, lod0, lod0, lod0, lod0MaxDist = 160f, lod1MaxDist = 360f, maxDrawDist = 600f)
    }

    private fun buildGvrPrasadamFlowerStall(): SceneryModelAsset {
        val mb = SceneryMeshBuilder(200, 160)
        val flowerMat = SceneryMatFlags.packMat(BuildingAtlasLayers.GOODS_FLOWER_GARLANDS_UMBRELLA, SceneryMatFlags.OPAQUE_MATTE)
        val coconutMat = SceneryMatFlags.packMat(BuildingAtlasLayers.GOODS_COCONUT_BANANA_VEG, SceneryMatFlags.OPAQUE_MATTE)
        val stallMat = SceneryMatFlags.packMat(BuildingAtlasLayers.MARKET_STALL_COUNTER, SceneryMatFlags.OPAQUE_MATTE)
        val tileMat = SceneryMatFlags.packMat(BuildingAtlasLayers.ROOF_MANGALORE_CLAY_TILE, SceneryMatFlags.ROUGH_RELIEF)
        val woodMat = SceneryMatFlags.packMat(BuildingAtlasLayers.TIMBER_LOG_STACK, SceneryMatFlags.ROUGH_RELIEF)

        // Vibrant temple-town prasadam, jasmine/tulsi flower garland & tender coconut vendor row
        mb.addTexturedBox(-5.7f, -0.15f, -3.1f, 5.7f, 0.22f, 3.1f, woodMat)
        mb.addTexturedBox(-5.4f, 0.22f, -2.8f, 5.4f, 3.05f, -0.8f, flowerMat, uScaleFront = 3.5f)
        // Front counters: left side flower garlands & brass lamps, right side stacked green tender coconuts & prasadam
        mb.addTexturedBox(-5.1f, 0.22f, 0.2f, -0.3f, 1.32f, 1.65f, flowerMat, uScaleFront = 2f)
        mb.addTexturedBox(0.3f, 0.22f, 0.2f, 5.1f, 1.32f, 1.65f, coconutMat, uScaleFront = 2f)
        mb.addTexturedBox(-5.2f, 0.22f, 1.65f, 5.2f, 0.88f, 2.45f, stallMat, uScaleFront = 3f)
        for (px in floatArrayOf(-5.3f, -1.8f, 1.8f, 5.3f)) {
            mb.addTexturedBox(px - 0.08f, 0.22f, 2.45f, px + 0.08f, 3.15f, 2.61f, woodMat)
        }
        addGableRoof(mb, 0f, 3.08f, 0f, 6.1f, 3.4f, 1.25f, tileMat)

        val lod0 = mb.build()
        return SceneryModelAsset(MODEL_GVR_PRASADAM_FLOWER_STALL, SceneryAtlasGroup.BUILDINGS_AND_PROPS, 6.2f, 3.5f, 4.5f, lod0, lod0, lod0, lod0MaxDist = 135f, lod1MaxDist = 270f, maxDrawDist = 420f)
    }

    private fun buildGvrSilkGoldShowroom(): SceneryModelAsset {
        val mb = SceneryMeshBuilder(260, 210)
        val facadeMat = SceneryMatFlags.packMat(BuildingAtlasLayers.NH544_SHOWROOM_GLASS_FACADE, SceneryMatFlags.GLOSSY_METAL)
        val ornateMat = SceneryMatFlags.packMat(BuildingAtlasLayers.WALL_GULF_STONE_ORNATE, SceneryMatFlags.ROUGH_RELIEF)
        val goldMat = SceneryMatFlags.packMat(BuildingAtlasLayers.TEMPLE_GOLDEN_COPPER_KALASAM, SceneryMatFlags.GLOSSY_METAL)
        val roofMat = SceneryMatFlags.packMat(BuildingAtlasLayers.ROOF_FLAT_TARRED_CONCRETE, SceneryMatFlags.ROUGH_RELIEF)

        // 3-storey Guruvayur/Chavakkad bridal silk & gold showroom with colonnaded display bays & gold cornice
        mb.addTexturedBox(-8.3f, -0.25f, -5.1f, 8.3f, 0.35f, 5.1f, ornateMat)
        mb.addTexturedBox(-8.1f, 0.35f, -4.9f, 8.1f, 11.45f, 4.8f, matFront = facadeMat, matBack = facadeMat, matLeft = ornateMat, matRight = ornateMat, matTop = ornateMat, uScaleFront = 3f, vScaleFront = 2.5f)
        // Decorative gilded fascia trim & projecting cornice
        mb.addTexturedBox(-8.35f, 4.05f, 4.78f, 8.35f, 4.45f, 5.25f, goldMat, uScaleFront = 4f)
        mb.addTexturedBox(-8.35f, 11.25f, -5.1f, 8.35f, 12.15f, 5.15f, ornateMat, matTop = roofMat)

        val lod0 = mb.build()
        return SceneryModelAsset(MODEL_GVR_SILK_GOLD_SHOWROOM, SceneryAtlasGroup.BUILDINGS_AND_PROPS, 8.5f, 5.3f, 12.4f, lod0, lod0, lod0, lod0MaxDist = 155f, lod1MaxDist = 340f, maxDrawDist = 560f)
    }

    private fun buildCvkFishMarketHall(): SceneryModelAsset {
        val mb = SceneryMeshBuilder(220, 180)
        val fishWallMat = SceneryMatFlags.packMat(BuildingAtlasLayers.COASTAL_FISH_MARKET_TILES, SceneryMatFlags.GLOSSY_METAL)
        val roofMat = SceneryMatFlags.packMat(BuildingAtlasLayers.BUSSTAND_BLUE_CORRUGATED_SHED, SceneryMatFlags.ROUGH_RELIEF)
        val plinthMat = SceneryMatFlags.packMat(BuildingAtlasLayers.FOOTPATH_TILE_DRAIN_SLAB, SceneryMatFlags.ROUGH_RELIEF)
        val poleMat = SceneryMatFlags.packMat(BuildingAtlasLayers.TRUSS_SPACEFRAME_STEEL, SceneryMatFlags.GLOSSY_METAL)

        // Open coastal fish auction market hall with tiled slabs, cobalt insulated ice boxes & ventilated roof
        mb.addTexturedBox(-8.5f, -0.2f, -4.7f, 8.5f, 0.32f, 4.7f, plinthMat, uScaleTop = 6f)
        mb.addTexturedBox(-8.2f, 0.32f, -4.4f, 8.2f, 3.65f, -2.6f, fishWallMat, uScaleFront = 4f)
        // Parallel ceramic-tiled fish auction tables + stacked blue coastal ice crates
        mb.addTexturedBox(-7.4f, 0.32f, -0.9f, 7.4f, 1.25f, 0.85f, fishWallMat, uScaleFront = 4f)
        mb.addTexturedBox(-7.4f, 0.32f, 1.95f, 7.4f, 1.25f, 3.35f, fishWallMat, uScaleFront = 4f)
        for (px in floatArrayOf(-8.0f, -2.7f, 2.7f, 8.0f)) {
            mb.addTexturedBox(px - 0.14f, 0.32f, 3.95f, px + 0.14f, 4.25f, 4.23f, poleMat)
        }
        addGableRoof(mb, 0f, 4.15f, -0.1f, 8.9f, 5.1f, 1.75f, roofMat)

        val lod0 = mb.build()
        return SceneryModelAsset(MODEL_CVK_FISH_MARKET_HALL, SceneryAtlasGroup.BUILDINGS_AND_PROPS, 9.0f, 5.2f, 6.2f, lod0, lod0, lod0, lod0MaxDist = 145f, lod1MaxDist = 310f, maxDrawDist = 520f)
    }

    private fun buildCvkJumaMasjid(): SceneryModelAsset {
        val mb = SceneryMeshBuilder(320, 260)
        val masjidMat = SceneryMatFlags.packMat(BuildingAtlasLayers.MOSQUE_GREEN_WHITE_ARCH, SceneryMatFlags.ROUGH_RELIEF)
        val creamMat = SceneryMatFlags.packMat(BuildingAtlasLayers.WALL_CREAM_WEATHERED, SceneryMatFlags.ROUGH_RELIEF)
        val goldMat = SceneryMatFlags.packMat(BuildingAtlasLayers.TEMPLE_GOLDEN_COPPER_KALASAM, SceneryMatFlags.GLOSSY_METAL)
        val roofMat = SceneryMatFlags.packMat(BuildingAtlasLayers.ROOF_FLAT_TARRED_CONCRETE, SceneryMatFlags.ROUGH_RELIEF)

        // Chavakkad heritage coastal Juma Masjid: emerald-white arched hall, central dome & twin minarets
        mb.addTexturedBox(-9.4f, -0.25f, -7.0f, 9.4f, 0.65f, 7.0f, creamMat)
        mb.addTexturedBox(-8.6f, 0.65f, -6.2f, 8.6f, 8.45f, 6.2f, masjidMat, uScaleFront = 4f, vScaleFront = 2f, uScaleSide = 3f, vScaleSide = 2f)
        mb.addTexturedBox(-8.9f, 8.45f, -6.5f, 8.9f, 9.35f, 6.5f, creamMat, matTop = roofMat)
        // Central stepped drum & emerald-green ribbed mosque dome + golden crescent finial
        mb.addTexturedBox(-3.6f, 9.35f, -3.6f, 3.6f, 11.45f, 3.6f, masjidMat, uScaleFront = 2f)
        addFlaredRoof(mb, 0f, 11.45f, 0f, 3.8f, 3.8f, 1.4f, 1.4f, 3.4f, masjidMat)
        addFlaredRoof(mb, 0f, 14.85f, 0f, 1.4f, 1.4f, 0.12f, 0.12f, 1.5f, goldMat)
        mb.addTexturedBox(-0.14f, 16.2f, -0.14f, 0.14f, 18.2f, 0.14f, goldMat)
        // Twin front corner minarets (+Z = 5.4, X = ±8.2)
        for (mx in floatArrayOf(-8.2f, 8.2f)) {
            mb.addTexturedBox(mx - 1.15f, 0.65f, 4.25f, mx + 1.15f, 15.8f, 6.55f, masjidMat, vScaleFront = 4f)
            mb.addTexturedBox(mx - 1.45f, 12.2f, 3.95f, mx + 1.45f, 12.85f, 6.85f, creamMat)
            addFlaredRoof(mb, mx, 15.8f, 5.4f, 1.25f, 1.25f, 0.12f, 0.12f, 3.0f, goldMat)
        }

        val lod0 = mb.build()
        return SceneryModelAsset(MODEL_CVK_JUMA_MASJID, SceneryAtlasGroup.BUILDINGS_AND_PROPS, 9.8f, 7.2f, 19.2f, lod0, lod0, lod0, lod0MaxDist = 170f, lod1MaxDist = 380f, maxDrawDist = 660f)
    }

    private fun buildCvkGulfVilla(): SceneryModelAsset {
        val mb = SceneryMeshBuilder(260, 210)
        val gulfMat = SceneryMatFlags.packMat(BuildingAtlasLayers.WALL_GULF_STONE_ORNATE, SceneryMatFlags.ROUGH_RELIEF)
        val winMat = SceneryMatFlags.packMat(BuildingAtlasLayers.WIN_MODERN_TINTED_GLASS, SceneryMatFlags.GLOSSY_METAL)
        val tileMat = SceneryMatFlags.packMat(BuildingAtlasLayers.ROOF_MANGALORE_CLAY_TILE, SceneryMatFlags.ROUGH_RELIEF)
        val gateMat = SceneryMatFlags.packMat(BuildingAtlasLayers.COMPOUND_WALL_LATERITE_GATE, SceneryMatFlags.ROUGH_RELIEF)

        // Ornate Chavakkad/Nattika NRI Gulf-style 2-storey residential villa with grand compound wall & porch
        mb.addTexturedBox(-7.4f, -0.25f, -5.2f, 7.4f, 0.45f, 5.2f, gulfMat)
        mb.addTexturedBox(-6.6f, 0.45f, -4.6f, 6.6f, 7.85f, 2.8f, matFront = winMat, matBack = winMat, matLeft = gulfMat, matRight = gulfMat, matTop = gulfMat, uScaleFront = 3f, vScaleFront = 2f)
        // Double-height pillared car-porch & ornate front balcony (+Z = 2.8..5.0)
        mb.addTexturedBox(-3.6f, 3.95f, 2.8f, 3.6f, 4.45f, 5.05f, gulfMat)
        for (px in floatArrayOf(-3.3f, 3.3f)) {
            mb.addTexturedBox(px - 0.24f, 0.45f, 4.55f, px + 0.24f, 4.10f, 5.03f, gulfMat)
        }
        // Ornate low compound wall flanking entrance drive
        mb.addTexturedBox(-7.4f, 0.45f, 4.85f, -3.6f, 2.05f, 5.25f, gateMat)
        mb.addTexturedBox(3.6f, 0.45f, 4.85f, 7.4f, 2.05f, 5.25f, gateMat)
        addGableRoof(mb, 0f, 7.80f, -0.8f, 7.2f, 4.3f, 2.35f, tileMat)

        val lod0 = mb.build()
        return SceneryModelAsset(MODEL_CVK_GULF_VILLA, SceneryAtlasGroup.BUILDINGS_AND_PROPS, 7.7f, 5.5f, 10.4f, lod0, lod0, lod0, lod0MaxDist = 150f, lod1MaxDist = 320f, maxDrawDist = 540f)
    }

    private fun buildCvkSeawallBoatsNets(): SceneryModelAsset {
        val mb = SceneryMeshBuilder(220, 180)
        val rockMat = SceneryMatFlags.packMat(BuildingAtlasLayers.RIVER_STONE_REVETMENT, SceneryMatFlags.ROUGH_RELIEF)
        val boatMat = SceneryMatFlags.packMat(BuildingAtlasLayers.BOAT_HULL_FISHING_NET, SceneryMatFlags.GLOSSY_METAL)
        val woodMat = SceneryMatFlags.packMat(BuildingAtlasLayers.TIMBER_LOG_STACK, SceneryMatFlags.ROUGH_RELIEF)

        // Granite boulder seawall (kallidum) running North-South along X = +4.5..+9.5, Z = -15..+15
        mb.addTexturedBox(4.2f, -0.2f, -15.5f, 9.6f, 1.55f, 15.5f, rockMat, uScaleTop = 2f, vScaleTop = 7f, uScaleSide = 7f)
        mb.addTexturedBox(1.8f, -0.2f, -15.0f, 4.8f, 0.92f, 15.0f, rockMat, uScaleTop = 1.5f, vScaleTop = 6f)
        // Two colorful wooden Kerala beach fishing boats (vallam) pulled onto sand West of seawall
        for (bz in floatArrayOf(-6.8f, 6.8f)) {
            mb.addTexturedBox(-8.5f, 0.05f, bz - 1.25f, 0.6f, 1.15f, bz + 1.25f, boatMat, uScaleSide = 3f)
            mb.addTexturedBox(-10.2f, 0.35f, bz - 0.65f, -8.4f, 1.45f, bz + 0.65f, boatMat)
            mb.addTexturedBox(0.5f, 0.35f, bz - 0.65f, 1.9f, 1.45f, bz + 0.65f, boatMat)
        }
        // Bamboo drying rack draped with bright fishing nets between boats
        mb.addTexturedBox(-6.5f, -0.18f, -0.10f, -6.34f, 1.85f, 0.10f, woodMat)
        mb.addTexturedBox(-0.5f, -0.18f, -0.10f, -0.34f, 1.85f, 0.10f, woodMat)
        mb.addTexturedBox(-6.4f, 0.25f, -0.06f, -0.4f, 1.72f, 0.06f, boatMat, uScaleFront = 2.5f)

        val lod0 = mb.build()
        return SceneryModelAsset(MODEL_CVK_SEAWALL_BOATS_NETS, SceneryAtlasGroup.BUILDINGS_AND_PROPS, 10.5f, 16.0f, 2.0f, lod0, lod0, lod0, lod0MaxDist = 155f, lod1MaxDist = 330f, maxDrawDist = 540f)
    }

    private fun buildChtChineseNetHarbour(): SceneryModelAsset {
        val mb = SceneryMeshBuilder(220, 180)
        val jettyMat = SceneryMatFlags.packMat(BuildingAtlasLayers.JETTY_GRANITE_TIMBER, SceneryMatFlags.ROUGH_RELIEF)
        val woodMat = SceneryMatFlags.packMat(BuildingAtlasLayers.TIMBER_LOG_STACK, SceneryMatFlags.ROUGH_RELIEF)
        val netMat = SceneryMatFlags.packMat(BuildingAtlasLayers.BOAT_HULL_FISHING_NET, SceneryMatFlags.OPAQUE_MATTE)
        val stoneMat = SceneryMatFlags.packMat(BuildingAtlasLayers.RIVER_STONE_REVETMENT, SceneryMatFlags.ROUGH_RELIEF)

        // Traditional Chettuva/Kochi cantilevered teak Chinese Fishing Net (Cheena Vala) on timber pier
        mb.addTexturedBox(-4.2f, -0.2f, -3.5f, 2.4f, 1.15f, 3.5f, jettyMat, uScaleTop = 2.5f)
        // Twin angled teak fulcrum A-frame legs + long cantilevered balance beams extending out over water (+X)
        mb.addTexturedBox(-0.6f, 1.10f, -2.2f, 0.1f, 6.20f, -1.65f, woodMat)
        mb.addTexturedBox(-0.6f, 1.10f, 1.65f, 0.1f, 6.20f, 2.2f, woodMat)
        mb.addTexturedBox(-0.55f, 5.75f, -2.4f, 0.15f, 6.25f, 2.4f, woodMat)
        // Long horizontal/tilted balance poles + stone counterweight boulders on landward end (-X)
        mb.addTexturedBox(-4.8f, 4.85f, -1.4f, 7.6f, 5.35f, -1.0f, woodMat, uScaleSide = 4f)
        mb.addTexturedBox(-4.8f, 4.85f, 1.0f, 7.6f, 5.35f, 1.4f, woodMat, uScaleSide = 4f)
        mb.addTexturedBox(-4.9f, 1.25f, -1.5f, -3.6f, 2.35f, 1.5f, stoneMat)
        // Wide hanging fishing net cradle suspended over water (+X = 2.2..8.6)
        mb.addTexturedBox(2.2f, 1.85f, -4.4f, 8.6f, 2.15f, 4.4f, netMat, uScaleTop = 3f, vScaleTop = 3f)
        mb.addTexturedBox(5.1f, 2.10f, -0.14f, 5.5f, 5.35f, 0.14f, woodMat)

        val lod0 = mb.build()
        return SceneryModelAsset(MODEL_CHT_CHINESE_NET, SceneryAtlasGroup.BUILDINGS_AND_PROPS, 8.8f, 4.6f, 6.6f, lod0, lod0, lod0, lod0MaxDist = 165f, lod1MaxDist = 350f, maxDrawDist = 580f)
    }

    private fun buildChtHarbourBoathouse(): SceneryModelAsset {
        val mb = SceneryMeshBuilder(240, 200)
        val quayMat = SceneryMatFlags.packMat(BuildingAtlasLayers.RIVER_STONE_REVETMENT, SceneryMatFlags.ROUGH_RELIEF)
        val wallMat = SceneryMatFlags.packMat(BuildingAtlasLayers.COASTAL_FISH_MARKET_TILES, SceneryMatFlags.ROUGH_RELIEF)
        val roofMat = SceneryMatFlags.packMat(BuildingAtlasLayers.ROOF_MANGALORE_CLAY_TILE, SceneryMatFlags.ROUGH_RELIEF)
        val boatMat = SceneryMatFlags.packMat(BuildingAtlasLayers.BOAT_HULL_FISHING_NET, SceneryMatFlags.GLOSSY_METAL)

        // Stone harbour quay + tiled boathouse net-store shed + moored wooden fishing trawler
        mb.addTexturedBox(-7.2f, -0.25f, -4.4f, 7.2f, 0.95f, 4.4f, quayMat, uScaleTop = 5f)
        mb.addTexturedBox(-6.4f, 0.95f, -3.8f, 2.4f, 4.25f, 1.2f, wallMat, uScaleFront = 3f)
        addGableRoof(mb, -2.0f, 4.20f, -1.3f, 4.8f, 2.9f, 1.75f, roofMat)
        // Moored painted wooden trawler boat tied along harbour quay (+Z = 3.0..5.4)
        mb.addTexturedBox(-5.6f, 0.10f, 4.45f, 4.6f, 1.35f, 6.65f, boatMat, uScaleSide = 3f)
        mb.addTexturedBox(-2.2f, 1.35f, 4.85f, 0.8f, 2.85f, 6.25f, wallMat)

        val lod0 = mb.build()
        return SceneryModelAsset(MODEL_CHT_HARBOUR_BOATHOUSE, SceneryAtlasGroup.BUILDINGS_AND_PROPS, 7.5f, 6.8f, 6.2f, lod0, lod0, lod0, lod0MaxDist = 155f, lod1MaxDist = 330f, maxDrawDist = 540f)
    }

    private fun buildNtkTollAdminRestBay(): SceneryModelAsset {
        val mb = SceneryMeshBuilder(220, 180)
        val acpMat = SceneryMatFlags.packMat(BuildingAtlasLayers.NH544_TOLL_ADMIN_BLUE_ACP, SceneryMatFlags.GLOSSY_METAL)
        val roofMat = SceneryMatFlags.packMat(BuildingAtlasLayers.BUSSTAND_BLUE_CORRUGATED_SHED, SceneryMatFlags.ROUGH_RELIEF)
        val plinthMat = SceneryMatFlags.packMat(BuildingAtlasLayers.FOOTPATH_TILE_DRAIN_SLAB, SceneryMatFlags.ROUGH_RELIEF)
        val trussMat = SceneryMatFlags.packMat(BuildingAtlasLayers.TRUSS_SPACEFRAME_STEEL, SceneryMatFlags.GLOSSY_METAL)

        // NH 66 Nattika Toll Plaza perimeter admin & commuter rest canopy (placed strictly outside toll flare!)
        mb.addTexturedBox(-7.4f, -0.2f, -4.3f, 7.4f, 0.35f, 4.3f, plinthMat, uScaleFront = 5f)
        mb.addTexturedBox(-7.0f, 0.35f, -3.9f, 2.2f, 4.15f, 2.6f, acpMat, uScaleFront = 3f)
        // Shaded driver/commuter tea & rest pergola extension (+X = 2.2..7.0)
        for (px in floatArrayOf(2.4f, 6.8f)) {
            mb.addTexturedBox(px - 0.14f, 0.35f, -3.6f, px + 0.14f, 3.85f, -3.32f, trussMat)
            mb.addTexturedBox(px - 0.14f, 0.35f, 3.32f, px + 0.14f, 3.85f, 3.6f, trussMat)
        }
        mb.addTexturedBox(-7.4f, 3.85f, -4.3f, 7.4f, 4.35f, 4.3f, roofMat, uScaleTop = 5f)

        val lod0 = mb.build()
        return SceneryModelAsset(MODEL_NTK_TOLL_ADMIN_BAY, SceneryAtlasGroup.BUILDINGS_AND_PROPS, 7.6f, 4.5f, 4.6f, lod0, lod0, lod0, lod0MaxDist = 150f, lod1MaxDist = 320f, maxDrawDist = 520f)
    }

    private fun buildTprSriramaTempleGhat(): SceneryModelAsset {
        val mb = SceneryMeshBuilder(280, 230)
        val templeMat = SceneryMatFlags.packMat(BuildingAtlasLayers.TEMPLE_WHITE_LATERITE_GOLD, SceneryMatFlags.ROUGH_RELIEF)
        val lampMat = SceneryMatFlags.packMat(BuildingAtlasLayers.GURUVAYUR_TEMPLE_LAMP_WALL, SceneryMatFlags.EMISSIVE_SIGN)
        val copperMat = SceneryMatFlags.packMat(BuildingAtlasLayers.TEMPLE_COPPER_ROOF_SHIKHARA, SceneryMatFlags.GLOSSY_METAL)
        val goldMat = SceneryMatFlags.packMat(BuildingAtlasLayers.TEMPLE_GOLDEN_COPPER_KALASAM, SceneryMatFlags.GLOSSY_METAL)
        val stoneMat = SceneryMatFlags.packMat(BuildingAtlasLayers.JETTY_GRANITE_TIMBER, SceneryMatFlags.ROUGH_RELIEF)

        // Triprayar Sree Rama riverside temple pavilion & stepped granite Meenootu fish-feeding ghat
        mb.addTexturedBox(-10.2f, -0.25f, -7.2f, 10.2f, 0.95f, 4.2f, stoneMat, uScaleTop = 6f)
        // 3 broad stepped granite river ghat terraces descending into Canoli Canal (+Z = 4.2..7.8)
        mb.addTexturedBox(-9.5f, 0.10f, 4.2f, 9.5f, 0.72f, 5.4f, stoneMat, uScaleTop = 5f)
        mb.addTexturedBox(-9.5f, 0.02f, 5.4f, 9.5f, 0.45f, 6.6f, stoneMat, uScaleTop = 5f)
        mb.addTexturedBox(-9.5f, -0.08f, 6.6f, 9.5f, 0.22f, 7.8f, stoneMat, uScaleTop = 5f)
        // Riverside Mandapam sanctum pavilion with brass lamp walls & flared Kerala copper roof
        mb.addTexturedBox(-6.6f, 0.95f, -5.8f, 6.6f, 5.15f, 2.2f, matFront = lampMat, matBack = lampMat, matLeft = templeMat, matRight = templeMat, matTop = templeMat, uScaleFront = 3f)
        addFlaredRoof(mb, 0f, 5.10f, -1.8f, 8.2f, 5.4f, 1.4f, 1.0f, 4.3f, copperMat)
        mb.addTexturedBox(-0.28f, 9.35f, -2.08f, 0.28f, 11.45f, -1.52f, goldMat)

        val lod0 = mb.build()
        return SceneryModelAsset(MODEL_TPR_SRIRAMA_TEMPLE_GHAT, SceneryAtlasGroup.BUILDINGS_AND_PROPS, 10.5f, 8.0f, 11.8f, lod0, lod0, lod0, lod0MaxDist = 165f, lod1MaxDist = 370f, maxDrawDist = 640f)
    }

    private fun buildTprRiversideJettyStalls(): SceneryModelAsset {
        val mb = SceneryMeshBuilder(220, 180)
        val jettyMat = SceneryMatFlags.packMat(BuildingAtlasLayers.JETTY_GRANITE_TIMBER, SceneryMatFlags.ROUGH_RELIEF)
        val fishMat = SceneryMatFlags.packMat(BuildingAtlasLayers.COASTAL_FISH_MARKET_TILES, SceneryMatFlags.GLOSSY_METAL)
        val boatMat = SceneryMatFlags.packMat(BuildingAtlasLayers.BOAT_HULL_FISHING_NET, SceneryMatFlags.GLOSSY_METAL)
        val tileMat = SceneryMatFlags.packMat(BuildingAtlasLayers.ROOF_MANGALORE_CLAY_TILE, SceneryMatFlags.ROUGH_RELIEF)
        val woodMat = SceneryMatFlags.packMat(BuildingAtlasLayers.TIMBER_LOG_STACK, SceneryMatFlags.ROUGH_RELIEF)

        // Triprayar calm riverside timber landing jetty, moored country vallam & shaded fresh fish stall
        mb.addTexturedBox(-6.5f, -0.2f, -3.5f, 6.5f, 0.85f, 3.5f, jettyMat, uScaleTop = 5f)
        mb.addTexturedBox(-5.6f, 0.85f, -3.0f, 1.4f, 3.25f, 0.4f, fishMat, uScaleFront = 2.5f)
        addGableRoof(mb, -2.1f, 3.20f, -1.3f, 4.0f, 2.2f, 1.25f, tileMat)
        // Timber pier finger extending into river (+Z = 3.5..6.8) + moored wooden boat
        mb.addTexturedBox(-1.6f, 0.55f, 3.5f, 1.6f, 0.85f, 6.8f, woodMat, uScaleTop = 2f)
        mb.addTexturedBox(2.2f, 0.08f, 3.9f, 7.4f, 1.05f, 5.7f, boatMat, uScaleSide = 2.5f)

        val lod0 = mb.build()
        return SceneryModelAsset(MODEL_TPR_RIVERSIDE_JETTY_STALLS, SceneryAtlasGroup.BUILDINGS_AND_PROPS, 7.6f, 7.0f, 4.8f, lod0, lod0, lod0, lod0MaxDist = 145f, lod1MaxDist = 300f, maxDrawDist = 480f)
    }

    private fun buildKtpLagoonRevetmentQuay(): SceneryModelAsset {
        val mb = SceneryMeshBuilder(220, 180)
        val stoneMat = SceneryMatFlags.packMat(BuildingAtlasLayers.RIVER_STONE_REVETMENT, SceneryMatFlags.ROUGH_RELIEF)
        val jettyMat = SceneryMatFlags.packMat(BuildingAtlasLayers.JETTY_GRANITE_TIMBER, SceneryMatFlags.ROUGH_RELIEF)
        val roofMat = SceneryMatFlags.packMat(BuildingAtlasLayers.ROOF_MANGALORE_CLAY_TILE, SceneryMatFlags.ROUGH_RELIEF)
        val boatMat = SceneryMatFlags.packMat(BuildingAtlasLayers.BOAT_HULL_FISHING_NET, SceneryMatFlags.GLOSSY_METAL)
        val wallMat = SceneryMatFlags.packMat(BuildingAtlasLayers.WALL_CREAM_WEATHERED, SceneryMatFlags.ROUGH_RELIEF)

        // Kottapuram NW-3 / Periyar Lagoon granite stone revetment bank, boat landing pier & coastal waiting shelter
        mb.addTexturedBox(-9.2f, -0.25f, -4.6f, 9.2f, 1.05f, 4.6f, stoneMat, uScaleTop = 6f, vScaleTop = 3f)
        mb.addTexturedBox(-5.2f, 1.05f, -3.4f, 3.2f, 3.85f, 0.8f, wallMat, uScaleFront = 3f)
        addGableRoof(mb, -1.0f, 3.80f, -1.3f, 4.7f, 2.5f, 1.45f, roofMat)
        // Stepped boat quay & moored backwater country boat
        mb.addTexturedBox(-3.0f, 0.45f, 4.6f, 3.0f, 0.85f, 7.4f, jettyMat, uScaleTop = 3f)
        mb.addTexturedBox(3.6f, 0.08f, 4.9f, 9.4f, 1.15f, 6.8f, boatMat, uScaleSide = 2.5f)

        val lod0 = mb.build()
        return SceneryModelAsset(MODEL_KTP_LAGOON_REVETMENT_QUAY, SceneryAtlasGroup.BUILDINGS_AND_PROPS, 9.5f, 7.6f, 5.5f, lod0, lod0, lod0, lod0MaxDist = 155f, lod1MaxDist = 340f, maxDrawDist = 560f)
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

        mb.addQuad(
            x0, baseY, z1, 0f, 2f, 0.85f, 0f,
            x1, baseY, z1, 3f, 2f, 0.85f, 0f,
            x1, topY, cz, 3f, 0f, 1.0f, 0f,
            x0, topY, cz, 0f, 0f, 1.0f, 0f,
            0f, ny, nz, mat
        )
        mb.addQuad(
            x1, baseY, z0, 0f, 2f, 0.85f, 0f,
            x0, baseY, z0, 3f, 2f, 0.85f, 0f,
            x0, topY, cz, 3f, 0f, 1.0f, 0f,
            x1, topY, cz, 0f, 0f, 1.0f, 0f,
            0f, ny, -nz, mat
        )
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

    private fun addFlaredRoof(
        mb: SceneryMeshBuilder,
        cx: Float,
        baseY: Float,
        cz: Float,
        botHW: Float,
        botHD: Float,
        topHW: Float,
        topHD: Float,
        height: Float,
        mat: Float
    ) {
        val topY = baseY + height
        // Front (+Z)
        mb.addQuad(
            cx - botHW, baseY, cz + botHD, 0f, 2f, 0.86f, 0f,
            cx + botHW, baseY, cz + botHD, 3f, 2f, 0.86f, 0f,
            cx + topHW, topY, cz + topHD, 2.2f, 0f, 1.0f, 0f,
            cx - topHW, topY, cz + topHD, 0.8f, 0f, 1.0f, 0f,
            0f, 0.65f, 0.76f, mat
        )
        // Back (-Z)
        mb.addQuad(
            cx + botHW, baseY, cz - botHD, 0f, 2f, 0.86f, 0f,
            cx - botHW, baseY, cz - botHD, 3f, 2f, 0.86f, 0f,
            cx - topHW, topY, cz - topHD, 2.2f, 0f, 1.0f, 0f,
            cx + topHW, topY, cz - topHD, 0.8f, 0f, 1.0f, 0f,
            0f, 0.65f, -0.76f, mat
        )
        // West (-X)
        mb.addQuad(
            cx - botHW, baseY, cz - botHD, 0f, 2f, 0.86f, 0f,
            cx - botHW, baseY, cz + botHD, 3f, 2f, 0.86f, 0f,
            cx - topHW, topY, cz + topHD, 2.2f, 0f, 1.0f, 0f,
            cx - topHW, topY, cz - topHD, 0.8f, 0f, 1.0f, 0f,
            -0.76f, 0.65f, 0f, mat
        )
        // East (+X)
        mb.addQuad(
            cx + botHW, baseY, cz + botHD, 0f, 2f, 0.86f, 0f,
            cx + botHW, baseY, cz - botHD, 3f, 2f, 0.86f, 0f,
            cx + topHW, topY, cz - topHD, 2.2f, 0f, 1.0f, 0f,
            cx + topHW, topY, cz + topHD, 0.8f, 0f, 1.0f, 0f,
            0.76f, 0.65f, 0f, mat
        )
        // Top ridge cap
        mb.addQuad(
            cx - topHW, topY, cz - topHD, 0f, 0f, 1.0f, 0f,
            cx - topHW, topY, cz + topHD, 0f, 1f, 1.0f, 0f,
            cx + topHW, topY, cz + topHD, 1f, 1f, 1.0f, 0f,
            cx + topHW, topY, cz - topHD, 1f, 0f, 1.0f, 0f,
            0f, 1f, 0f, mat
        )
    }
}
