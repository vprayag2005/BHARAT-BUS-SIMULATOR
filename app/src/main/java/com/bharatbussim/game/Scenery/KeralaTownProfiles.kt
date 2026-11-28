package com.bharatbussim.game.scenery

import com.bharatbussim.game.scenery.buildings.KeralaBuildingMeshGenerator
import com.bharatbussim.game.scenery.props.KeralaPropsMeshGenerator
import com.bharatbussim.game.scenery.signs.KeralaScenerySignBaker
import com.bharatbussim.game.scenery.signs.SignAtlasLayers
import com.bharatbussim.game.scenery.trees.KeralaTreeBiome
import kotlin.math.hypot
import kotlin.math.min
import kotlin.math.roundToInt

/**
 * Mandatory 14 distinct Thrissur District towns & transit corridors.
 * Every town carries an independent architectural mix, skyline storey distribution,
 * plot widths, roof weights, 5 faded architectural tint colours, weathering scale,
 * bilingual shop signage mix, prop distribution, tree biome mix, and >= 3 landmarks.
 */
internal enum class KeralaTownId(val displayName: String) {
    SWARAJ_ROUND("Swaraj Round"),
    SAKTHAN_VADAKKE("Sakthan & Vadakke Stand"),
    MANNUTHY("Mannuthy"),
    KUTHIRAN("Kuthiran"),
    OLLUR("Ollur"),
    PALIYEKKARA("Paliyekkara"),
    KODAKARA("Kodakara"),
    CHALAKUDY("Chalakudy"),
    WADAKKANCHERY("Wadakkanchery"),
    SHORANUR("Shoranur"),
    GURUVAYUR("Guruvayur"),
    TRIPRAYAR("Triprayar"),
    CHAVAKKAD("Chavakkad"),
    CHETTUVA_NATTIKA("Chettuva & Nattika")
}

internal enum class SubAreaZone {
    CORE,
    EDGE,
    JUNCTION,
    MARKET_LANE
}

internal enum class RoofWeightKind {
    FLAT_RCC,
    CLAY_TILE,
    TIN_SHED,
    GULF_ORNATE
}

internal data class TownAnchor(
    val cx: Float,
    val cz: Float,
    val coreRadiusM: Float,
    val transitionRadiusM: Float
)

internal data class TownPaletteColor(
    val name: String,
    val r: Float,
    val g: Float,
    val b: Float
)

internal data class WeightedChoice<T>(
    val value: T,
    val weight: Float
)

internal data class TownLandmarkSpec(
    val name: String,
    val modelId: String,
    val preferredX: Float,
    val preferredZ: Float,
    val yawRad: Float,
    val scale: Float = 1.0f,
    val signLayer: Int = -1
)

internal data class KeralaTownProfile(
    val id: KeralaTownId,
    val seed: Long,
    val anchors: List<TownAnchor>,
    val buildingWeights: List<WeightedChoice<String>>,
    val minStoreys: Int,
    val maxStoreys: Int,
    val minPlotWidthM: Float,
    val maxPlotWidthM: Float,
    val roofWeights: Map<RoofWeightKind, Float>,
    val palette: List<TownPaletteColor>,
    val weatheringMin: Float,
    val weatheringMax: Float,
    val shopSignLayers: List<WeightedChoice<Int>>,
    val pwdBoardLayers: List<Int>,
    val bannerLayers: List<Int>,
    val malayalamBias: Float,
    val propWeights: List<WeightedChoice<String>>,
    val primaryBiome: KeralaTreeBiome,
    val secondaryBiome: KeralaTreeBiome,
    val landmarks: List<TownLandmarkSpec>,
    val atlasVariantBias: Int
)

internal data class TownMatchResult(
    val profile: KeralaTownProfile,
    val zone: RoadsideZoneKind,
    val subArea: SubAreaZone,
    val distToAnchor: Float,
    val normalizedCoreDist: Float
)

internal data class PairwiseOverlapReport(
    val townA: KeralaTownId,
    val townB: KeralaTownId,
    val buildingOverlap: Float,
    val paletteOverlap: Float,
    val signOverlap: Float
) {
    val maxOverlap: Float get() = maxOf(buildingOverlap, paletteOverlap, signOverlap)
}

internal object KeralaTownProfiles {

    val ALL_PROFILES: List<KeralaTownProfile> = listOf(
        // 1. SWARAJ ROUND — Thrissur heritage commercial core (colonial arches, gold/silk 4-6F showrooms, clock tower)
        KeralaTownProfile(
            id = KeralaTownId.SWARAJ_ROUND,
            seed = 0x57A901L,
            anchors = listOf(TownAnchor(3.1f, 18.0f, coreRadiusM = 175f, transitionRadiusM = 255f)),
            buildingWeights = listOf(
                WeightedChoice("bldg_tcr_colonial_arcade_3f", 5.2f),
                WeightedChoice("bldg_tcr_heritage_silk_5f", 5.0f),
                WeightedChoice("bldg_tcr_swaraj_sweets_3f", 4.6f),
                WeightedChoice("bldg_tcr_coop_tower_6f", 4.8f),
                WeightedChoice("bldg_tcr_office_complex_4f", 4.8f),
                WeightedChoice(KeralaBuildingMeshGenerator.MODEL_COLONIAL_2F_ARCHED, 2.2f),
                WeightedChoice("bldg_shop_showroom_acp_4f", 1.5f),
                WeightedChoice("bldg_shop_tower_6f", 1.5f),
                WeightedChoice("bldg_shop_textiles_4f", 1.4f),
                WeightedChoice("bldg_shop_jewellery_4f", 1.4f),
                WeightedChoice("bldg_shop_centre_5f", 1.3f),
                WeightedChoice("bldg_shop_gold_corner_3f", 1.3f),
                WeightedChoice("bldg_shop_bank_4f", 1.2f),
                WeightedChoice("bldg_shop_silk_house_4f", 1.2f),
                WeightedChoice("bldg_shop_books_3f", 1.0f),
                WeightedChoice("bldg_shop_commercial_5f", 1.0f),
                WeightedChoice("bldg_shop_plaza_4f", 0.9f),
                WeightedChoice("bldg_shop_arcade_3f", 0.9f),
                WeightedChoice("bldg_shop_hotel_3f", 0.9f),
                WeightedChoice("bldg_shop_supermarket_3f", 0.8f),
                WeightedChoice("bldg_shop_mobile_3f", 0.8f),
                WeightedChoice("bldg_shop_clinic_3f", 0.8f),
                WeightedChoice("bldg_shop_pharmacy_2f", 0.7f),
                WeightedChoice("bldg_shop_bakery_2f", 0.7f),
                WeightedChoice(KeralaBuildingMeshGenerator.MODEL_CLOCK_TOWER, 0.9f),
                WeightedChoice(KeralaBuildingMeshGenerator.MODEL_CINEMA_THEATRE, 0.8f),
                WeightedChoice(KeralaBuildingMeshGenerator.MODEL_KERALA_TEMPLE, 0.7f)
            ),
            minStoreys = 2,
            maxStoreys = 6,
            minPlotWidthM = 8.4f,
            maxPlotWidthM = 14.8f,
            roofWeights = mapOf(
                RoofWeightKind.FLAT_RCC to 0.56f,
                RoofWeightKind.CLAY_TILE to 0.28f,
                RoofWeightKind.GULF_ORNATE to 0.12f,
                RoofWeightKind.TIN_SHED to 0.04f
            ),
            palette = listOf(
                TownPaletteColor("heritage_ivory", 1.12f, 1.08f, 0.96f),
                TownPaletteColor("colonial_saffron", 1.14f, 0.98f, 0.74f),
                TownPaletteColor("granite_slate", 0.86f, 0.88f, 0.92f),
                TownPaletteColor("royal_maroon_stone", 1.04f, 0.80f, 0.78f),
                TownPaletteColor("gilded_sand", 1.10f, 1.00f, 0.82f)
            ),
            weatheringMin = 0.78f,
            weatheringMax = 0.96f,
            shopSignLayers = listOf(
                WeightedChoice(SignAtlasLayers.SHOP_SWARAJ_GOLD_HERITAGE, 3.2f),
                WeightedChoice(SignAtlasLayers.SHOP_TEXTILES, 2.5f),
                WeightedChoice(SignAtlasLayers.SHOP_JEWELLERY, 2.2f),
                WeightedChoice(SignAtlasLayers.SHOP_COOP_BANK_ATM, 1.8f),
                WeightedChoice(SignAtlasLayers.SHOP_BOOKSTALL_STATIONERY, 1.5f),
                WeightedChoice(SignAtlasLayers.SHOP_CINEMA_MARQUEE, 1.1f)
            ),
            pwdBoardLayers = listOf(SignAtlasLayers.DIR_SWARAJ_ROUND, SignAtlasLayers.DIR_BOARD_THRISSUR_ROUND),
            bannerLayers = listOf(SignAtlasLayers.BANNER_POORAM_FESTIVAL, SignAtlasLayers.BANNER_ONAM_OFFER),
            malayalamBias = 0.35f,
            propWeights = listOf(
                WeightedChoice(KeralaPropsMeshGenerator.MODEL_STREETLIGHT_SINGLE, 3.0f),
                WeightedChoice(KeralaPropsMeshGenerator.MODEL_CORNER_BOLLARD_POST, 2.4f),
                WeightedChoice(KeralaPropsMeshGenerator.MODEL_PARKED_SCOOTER_BIKE, 2.0f),
                WeightedChoice(KeralaPropsMeshGenerator.MODEL_PARKED_AUTO_RICKSHAW, 1.4f),
                WeightedChoice(KeralaPropsMeshGenerator.MODEL_GARBAGE_BIN, 1.3f),
                WeightedChoice(KeralaPropsMeshGenerator.MODEL_FLOWER_VENDOR_UMBRELLA, 1.2f)
            ),
            primaryBiome = KeralaTreeBiome.TEMPLE_SACRED_GROVE,
            secondaryBiome = KeralaTreeBiome.TOWN_AVENUE,
            landmarks = listOf(
                TownLandmarkSpec("Swaraj Heritage Clock Tower", KeralaBuildingMeshGenerator.MODEL_CLOCK_TOWER, 96f, 46f, -1.35f, 1.05f),
                TownLandmarkSpec("Swaraj Colonial Arch Chambers", KeralaBuildingMeshGenerator.MODEL_COLONIAL_2F_ARCHED, -72f, -44f, 1.05f, 1.0f),
                TownLandmarkSpec("Thrissur Heritage Cinema", KeralaBuildingMeshGenerator.MODEL_CINEMA_THEATRE, 64f, -68f, -0.55f, 1.0f, SignAtlasLayers.SHOP_CINEMA_MARQUEE)
            ),
            atlasVariantBias = 0
        ),

        // 2. SAKTHAN & VADAKKE STAND — Wholesale produce market, parcel cargo & narrow shop bazaar
        KeralaTownProfile(
            id = KeralaTownId.SAKTHAN_VADAKKE,
            seed = 0x5A4702L,
            anchors = listOf(
                TownAnchor(38f, -290f, coreRadiusM = 290f, transitionRadiusM = 410f),
                TownAnchor(-12f, 195f, coreRadiusM = 235f, transitionRadiusM = 355f)
            ),
            buildingWeights = listOf(
                WeightedChoice(KeralaBuildingMeshGenerator.MODEL_MARKET_HALL, 5.4f),
                WeightedChoice(KeralaBuildingMeshGenerator.MODEL_BUS_BOOKING_AGENCY, 5.0f),
                WeightedChoice("bldg_shop_narrow_lottery_1f", 4.0f),
                WeightedChoice("bldg_shop_narrow_tea_1f", 3.8f),
                WeightedChoice(KeralaBuildingMeshGenerator.MODEL_THATTUKADA_STALL, 3.4f),
                WeightedChoice("bldg_tcr_coop_tower_6f", 2.0f),
                WeightedChoice("bldg_tcr_swaraj_sweets_3f", 2.0f),
                WeightedChoice("bldg_shop_supermarket_3f", 1.3f),
                WeightedChoice("bldg_shop_arcade_3f", 1.3f),
                WeightedChoice("bldg_shop_lodge_5f", 1.2f),
                WeightedChoice("bldg_shop_teashop_2f", 1.2f),
                WeightedChoice("bldg_shop_lottery_2f", 1.2f),
                WeightedChoice("bldg_shop_old_tea_1f", 1.0f),
                WeightedChoice("bldg_shop_old_grocery_1f", 1.0f),
                WeightedChoice("bldg_shop_tailor_1f", 0.9f),
                WeightedChoice("bldg_shop_barber_1f", 0.9f),
                WeightedChoice("bldg_shop_bakery_2f", 0.9f),
                WeightedChoice("bldg_shop_pharmacy_2f", 0.9f),
                WeightedChoice("bldg_shop_hardware_2f", 0.9f),
                WeightedChoice("bldg_shop_fishmeat_2f", 0.9f),
                WeightedChoice("bldg_shop_mobile_3f", 0.9f),
                WeightedChoice("bldg_shop_hotel_3f", 0.9f),
                WeightedChoice("bldg_shop_textiles_4f", 0.8f),
                WeightedChoice("bldg_shop_bank_4f", 0.8f),
                WeightedChoice("bldg_shop_commercial_5f", 0.8f),
                WeightedChoice(KeralaBuildingMeshGenerator.MODEL_MILMA_BOOTH, 1.0f)
            ),
            minStoreys = 1,
            maxStoreys = 5,
            minPlotWidthM = 3.6f,
            maxPlotWidthM = 12.6f,
            roofWeights = mapOf(
                RoofWeightKind.FLAT_RCC to 0.45f,
                RoofWeightKind.TIN_SHED to 0.36f,
                RoofWeightKind.CLAY_TILE to 0.16f,
                RoofWeightKind.GULF_ORNATE to 0.03f
            ),
            palette = listOf(
                TownPaletteColor("market_lime_wash", 0.92f, 1.04f, 0.90f),
                TownPaletteColor("sakthan_teal", 0.76f, 0.96f, 1.02f),
                TownPaletteColor("crate_ochre", 1.06f, 0.92f, 0.72f),
                TownPaletteColor("soot_concrete", 0.78f, 0.78f, 0.76f),
                TownPaletteColor("parcel_blue", 0.78f, 0.88f, 1.08f)
            ),
            weatheringMin = 0.85f,
            weatheringMax = 1.00f,
            shopSignLayers = listOf(
                WeightedChoice(SignAtlasLayers.SHOP_SAKTHAN_WHOLESALE, 3.2f),
                WeightedChoice(SignAtlasLayers.SIGN_BUS_PARCEL_CARGO, 2.6f),
                WeightedChoice(SignAtlasLayers.SHOP_TOURIST_LODGE, 1.8f),
                WeightedChoice(SignAtlasLayers.SHOP_HOTEL_MEALS, 1.8f),
                WeightedChoice(SignAtlasLayers.SHOP_KERALA_LOTTERY, 1.6f),
                WeightedChoice(SignAtlasLayers.SHOP_MOBILE_RECHARGE, 1.4f)
            ),
            pwdBoardLayers = listOf(SignAtlasLayers.DIR_SAKTHAN_STAND, SignAtlasLayers.BUS_BOARD_KSRTC_THRISSUR),
            bannerLayers = listOf(SignAtlasLayers.BANNER_CIVIC_RALLY, SignAtlasLayers.BANNER_ONAM_OFFER),
            malayalamBias = 0.55f,
            propWeights = listOf(
                WeightedChoice(KeralaPropsMeshGenerator.MODEL_MARKET_CRATE_STALL, 3.0f),
                WeightedChoice(KeralaPropsMeshGenerator.MODEL_WOODEN_HANDCART, 2.6f),
                WeightedChoice(KeralaPropsMeshGenerator.MODEL_PARKED_AUTO_RICKSHAW, 2.4f),
                WeightedChoice(KeralaPropsMeshGenerator.MODEL_PARKED_DELIVERY_VAN, 2.0f),
                WeightedChoice(KeralaPropsMeshGenerator.MODEL_SHOP_GOODS_PRODUCE, 2.0f),
                WeightedChoice(KeralaPropsMeshGenerator.MODEL_TEA_SHOP_CABINET, 1.6f)
            ),
            primaryBiome = KeralaTreeBiome.TOWN_AVENUE,
            secondaryBiome = KeralaTreeBiome.MIDLAND_HOMESTEAD,
            landmarks = listOf(
                TownLandmarkSpec("Sakthan Wholesale Market Hall", KeralaBuildingMeshGenerator.MODEL_MARKET_HALL, 88f, -248f, -1.57f, 1.0f, SignAtlasLayers.SHOP_SAKTHAN_WHOLESALE),
                TownLandmarkSpec("Sakthan Parcel & Ticket Hub", KeralaBuildingMeshGenerator.MODEL_BUS_BOOKING_AGENCY, -12f, -335f, 1.57f, 1.0f, SignAtlasLayers.SIGN_BUS_PARCEL_CARGO),
                TownLandmarkSpec("Vadakke Bustop Commercial Arcade", KeralaBuildingMeshGenerator.MODEL_HOSPITAL_COMPLEX, 28f, 232f, -1.57f, 0.92f, SignAtlasLayers.SHOP_HOSPITAL_CLINIC)
            ),
            atlasVariantBias = 1
        ),

        // 3. MANNUTHY — Kerala Agri University gateway, dense roadside plant nurseries, hospital & highway tyre shops
        KeralaTownProfile(
            id = KeralaTownId.MANNUTHY,
            seed = 0x4A4E03L,
            anchors = listOf(TownAnchor(1050.3f, 198.3f, coreRadiusM = 460f, transitionRadiusM = 680f)),
            buildingWeights = listOf(
                WeightedChoice("bldg_mnt_agri_seedmart_2f", 6.0f),
                WeightedChoice("bldg_mnt_vet_clinic_3f", 5.5f),
                WeightedChoice(KeralaBuildingMeshGenerator.MODEL_PLANT_NURSERY_SHED, 6.2f),
                WeightedChoice(KeralaBuildingMeshGenerator.MODEL_MILMA_BOOTH, 3.2f),
                WeightedChoice(KeralaBuildingMeshGenerator.MODEL_KERALA_SCHOOL, 2.8f),
                WeightedChoice(KeralaBuildingMeshGenerator.MODEL_HOSPITAL_COMPLEX, 2.2f),
                WeightedChoice("bldg_shop_hotel_3f", 1.3f),
                WeightedChoice("bldg_shop_pharmacy_2f", 1.2f),
                WeightedChoice("bldg_shop_supermarket_3f", 1.2f),
                WeightedChoice("bldg_shop_spices_2f", 1.1f),
                WeightedChoice("bldg_shop_old_grocery_1f", 1.0f),
                WeightedChoice("bldg_shop_tyre_bay_1f", 1.0f),
                WeightedChoice("bldg_shop_autotyre_2f", 0.9f),
                WeightedChoice("bldg_shop_hardware_2f", 0.9f),
                WeightedChoice("bldg_shop_electrical_2f", 0.9f),
                WeightedChoice("bldg_shop_bakery_2f", 0.8f),
                WeightedChoice("bldg_shop_teashop_2f", 0.8f),
                WeightedChoice("bldg_shop_ayurveda_3f", 0.8f),
                WeightedChoice("bldg_shop_clinic_3f", 0.8f),
                WeightedChoice("bldg_shop_plaza_4f", 0.8f),
                WeightedChoice("bldg_shop_bank_4f", 0.7f),
                WeightedChoice("bldg_shop_laterite_mill_1f", 0.7f),
                WeightedChoice("bldg_shop_old_tea_1f", 0.7f),
                WeightedChoice(KeralaBuildingMeshGenerator.MODEL_TYRE_RETREAD_SHOP, 0.9f),
                WeightedChoice(KeralaBuildingMeshGenerator.MODEL_HOMESTEAD_V0, 0.8f),
                WeightedChoice(KeralaBuildingMeshGenerator.MODEL_HOMESTEAD_V2, 0.8f)
            ),
            minStoreys = 1,
            maxStoreys = 4,
            minPlotWidthM = 6.5f,
            maxPlotWidthM = 13.4f,
            roofWeights = mapOf(
                RoofWeightKind.CLAY_TILE to 0.48f,
                RoofWeightKind.FLAT_RCC to 0.30f,
                RoofWeightKind.TIN_SHED to 0.18f,
                RoofWeightKind.GULF_ORNATE to 0.04f
            ),
            palette = listOf(
                TownPaletteColor("leaf_pastel_green", 0.80f, 1.08f, 0.84f),
                TownPaletteColor("nursery_moss", 0.74f, 0.96f, 0.76f),
                TownPaletteColor("warm_laterite", 1.06f, 0.84f, 0.74f),
                TownPaletteColor("cream_veranda", 1.08f, 1.04f, 0.90f),
                TownPaletteColor("agri_olive", 0.88f, 0.98f, 0.74f)
            ),
            weatheringMin = 0.72f,
            weatheringMax = 0.92f,
            shopSignLayers = listOf(
                WeightedChoice(SignAtlasLayers.SHOP_MANNUTHY_NURSERY, 3.6f),
                WeightedChoice(SignAtlasLayers.Z2_SIGN_MANNUTHY_HOSPITAL, 2.2f),
                WeightedChoice(SignAtlasLayers.Z2_SIGN_MANNUTHY_TYRES, 2.0f),
                WeightedChoice(SignAtlasLayers.SHOP_MILMA_BOOTH, 1.9f),
                WeightedChoice(SignAtlasLayers.SHOP_AYURVEDA, 1.6f),
                WeightedChoice(SignAtlasLayers.SIGN_GOVT_HIGH_SCHOOL, 1.4f),
                WeightedChoice(SignAtlasLayers.SHOP_PHARMACY, 1.2f)
            ),
            pwdBoardLayers = listOf(
                SignAtlasLayers.DIR_MANNUTHY_JN,
                SignAtlasLayers.Z2_SIGN_MANNUTHY_AGRI_UNIV,
                SignAtlasLayers.DIR_BOARD_NH544_PALAKKAD
            ),
            bannerLayers = listOf(SignAtlasLayers.BANNER_ONAM_OFFER, SignAtlasLayers.BANNER_CIVIC_RALLY),
            malayalamBias = 0.60f,
            propWeights = listOf(
                WeightedChoice(KeralaPropsMeshGenerator.MODEL_NURSERY_PLANT_POTS, 3.8f),
                WeightedChoice(KeralaPropsMeshGenerator.MODEL_COMPOUND_WALL_GATE, 2.0f),
                WeightedChoice(KeralaPropsMeshGenerator.MODEL_SHOP_GOODS_PRODUCE, 1.8f),
                WeightedChoice(KeralaPropsMeshGenerator.MODEL_STACKED_TYRES, 1.5f),
                WeightedChoice(KeralaPropsMeshGenerator.MODEL_PARKED_DELIVERY_VAN, 1.4f),
                WeightedChoice(KeralaPropsMeshGenerator.MODEL_STREETLIGHT_SINGLE, 1.4f)
            ),
            primaryBiome = KeralaTreeBiome.MIDLAND_HOMESTEAD,
            secondaryBiome = KeralaTreeBiome.FOREST_GHATS,
            landmarks = listOf(
                TownLandmarkSpec("Mannuthy Royal Agri Nursery", KeralaBuildingMeshGenerator.MODEL_PLANT_NURSERY_SHED, 945f, 145f, 0f, 1.05f, SignAtlasLayers.SHOP_MANNUTHY_NURSERY),
                TownLandmarkSpec("Mannuthy Agri Campus Hall", KeralaBuildingMeshGenerator.MODEL_KERALA_SCHOOL, 1185f, 255f, 3.14f, 0.95f, SignAtlasLayers.SIGN_GOVT_HIGH_SCHOOL),
                TownLandmarkSpec("Mannuthy Milma Dairy Hub", KeralaBuildingMeshGenerator.MODEL_MILMA_BOOTH, 1150f, 148f, 0f, 1.15f, SignAtlasLayers.SHOP_MILMA_BOOTH),
                TownLandmarkSpec("Mannuthy Speciality Hospital", KeralaBuildingMeshGenerator.MODEL_HOSPITAL_COMPLEX, 920f, 245f, 3.14f, 0.96f, SignAtlasLayers.Z2_SIGN_MANNUTHY_HOSPITAL)
            ),
            atlasVariantBias = 2
        ),

        // 4. KUTHIRAN — Dense Western Ghats forest corridor with sparse hill tea stalls & forest homesteads
        KeralaTownProfile(
            id = KeralaTownId.KUTHIRAN,
            seed = 0x607804L,
            anchors = listOf(
                TownAnchor(1720f, 1095f, coreRadiusM = 280f, transitionRadiusM = 480f),
                TownAnchor(3480f, 1140f, coreRadiusM = 280f, transitionRadiusM = 480f)
            ),
            buildingWeights = listOf(
                WeightedChoice(KeralaBuildingMeshGenerator.MODEL_RURAL_TEA_SHED, 3.8f),
                WeightedChoice(KeralaBuildingMeshGenerator.MODEL_THATTUKADA_STALL, 3.2f),
                WeightedChoice("bldg_shop_old_tea_1f", 2.6f),
                WeightedChoice(KeralaBuildingMeshGenerator.MODEL_RURAL_PETTY_SHOP, 2.2f),
                WeightedChoice(KeralaBuildingMeshGenerator.MODEL_HOMESTEAD_V0, 1.8f),
                WeightedChoice(KeralaBuildingMeshGenerator.MODEL_HOMESTEAD_V1, 1.5f),
                WeightedChoice(KeralaBuildingMeshGenerator.MODEL_HOMESTEAD_V3, 1.3f)
            ),
            minStoreys = 1,
            maxStoreys = 2,
            minPlotWidthM = 4.0f,
            maxPlotWidthM = 9.2f,
            roofWeights = mapOf(
                RoofWeightKind.TIN_SHED to 0.56f,
                RoofWeightKind.CLAY_TILE to 0.36f,
                RoofWeightKind.FLAT_RCC to 0.08f,
                RoofWeightKind.GULF_ORNATE to 0.00f
            ),
            palette = listOf(
                TownPaletteColor("ghat_red_earth", 1.12f, 0.78f, 0.68f),
                TownPaletteColor("monsoon_charcoal", 0.74f, 0.76f, 0.74f),
                TownPaletteColor("forest_moss_wall", 0.76f, 0.92f, 0.72f),
                TownPaletteColor("dhaba_ochre", 1.04f, 0.88f, 0.68f),
                TownPaletteColor("laterite_umber", 0.98f, 0.76f, 0.64f)
            ),
            weatheringMin = 0.88f,
            weatheringMax = 1.00f,
            shopSignLayers = listOf(
                WeightedChoice(SignAtlasLayers.Z2_SIGN_KUTHIRAN_TEA_STALL, 4.2f),
                WeightedChoice(SignAtlasLayers.SHOP_KUTHIRAN_HIGHWAY_DHABA, 3.6f),
                WeightedChoice(SignAtlasLayers.SHOP_TEA_CHAYAKADA, 2.6f),
                WeightedChoice(SignAtlasLayers.Z2_SIGN_KUTHIRAN_FOREST_GHAT, 1.8f)
            ),
            pwdBoardLayers = listOf(
                SignAtlasLayers.DIR_KUTHIRAN_GHAT,
                SignAtlasLayers.Z2_SIGN_KUTHIRAN_TUNNEL_CAUTION,
                SignAtlasLayers.Z2_SIGN_KUTHIRAN_FOREST_GHAT
            ),
            bannerLayers = listOf(SignAtlasLayers.BANNER_CIVIC_RALLY),
            malayalamBias = 0.76f,
            propWeights = listOf(
                WeightedChoice(KeralaPropsMeshGenerator.MODEL_WAYSIDE_SHRINE_KURISHADI, 3.2f),
                WeightedChoice(KeralaPropsMeshGenerator.MODEL_TEA_SHOP_CABINET, 3.0f),
                WeightedChoice(KeralaPropsMeshGenerator.MODEL_MILESTONE_STONE, 2.6f),
                WeightedChoice(KeralaPropsMeshGenerator.MODEL_PARKED_LORRY, 1.8f),
                WeightedChoice(KeralaPropsMeshGenerator.MODEL_COMPOUND_WALL_GATE, 1.6f)
            ),
            primaryBiome = KeralaTreeBiome.FOREST_GHATS,
            secondaryBiome = KeralaTreeBiome.FOREST_GHATS,
            landmarks = listOf(
                TownLandmarkSpec("Kuthiran Forest Highway Dhaba", KeralaBuildingMeshGenerator.MODEL_THATTUKADA_STALL, 1665f, 975f, 0f, 1.1f, SignAtlasLayers.SHOP_KUTHIRAN_HIGHWAY_DHABA),
                TownLandmarkSpec("Kuthiran Ghat Forest Tea Shed", KeralaBuildingMeshGenerator.MODEL_RURAL_TEA_SHED, 1795f, 1205f, 3.14f, 1.05f, SignAtlasLayers.Z2_SIGN_KUTHIRAN_TEA_STALL),
                TownLandmarkSpec("Kuthiran East Ghat Wayside Stall", KeralaBuildingMeshGenerator.MODEL_RURAL_PETTY_SHOP, 3440f, 1052f, 0f, 1.0f, SignAtlasLayers.Z2_SIGN_KUTHIRAN_TEA_STALL)
            ),
            atlasVariantBias = 3
        ),

        // 5. OLLUR — Church-dominated heritage town, bakeries, timber sawmills & ROB commercial approaches
        KeralaTownProfile(
            id = KeralaTownId.OLLUR,
            seed = 0x077005L,
            anchors = listOf(
                TownAnchor(560f, -940f, coreRadiusM = 340f, transitionRadiusM = 460f),
                TownAnchor(955f, -1210f, coreRadiusM = 280f, transitionRadiusM = 410f)
            ),
            buildingWeights = listOf(
                WeightedChoice("bldg_olr_church_gold_2f", 6.2f),
                WeightedChoice("bldg_olr_plumcake_bakery_3f", 5.8f),
                WeightedChoice(KeralaBuildingMeshGenerator.MODEL_TIMBER_SAWMILL, 5.2f),
                WeightedChoice(KeralaBuildingMeshGenerator.MODEL_KERALA_CHURCH, 4.0f),
                WeightedChoice("bldg_shop_laterite_mill_1f", 3.4f),
                WeightedChoice("bldg_shop_bakery_2f", 1.4f),
                WeightedChoice("bldg_shop_hardware_2f", 1.3f),
                WeightedChoice("bldg_shop_electrical_2f", 1.2f),
                WeightedChoice("bldg_shop_furniture_3f", 1.2f),
                WeightedChoice("bldg_shop_ayurveda_3f", 1.1f),
                WeightedChoice("bldg_shop_pharmacy_2f", 1.0f),
                WeightedChoice("bldg_shop_supermarket_3f", 0.9f),
                WeightedChoice("bldg_shop_clinic_3f", 0.9f),
                WeightedChoice("bldg_shop_arcade_3f", 0.9f),
                WeightedChoice("bldg_shop_bank_4f", 0.8f),
                WeightedChoice("bldg_shop_hospital_4f", 0.8f),
                WeightedChoice("bldg_shop_old_grocery_1f", 0.8f),
                WeightedChoice("bldg_shop_old_tea_1f", 0.8f),
                WeightedChoice("bldg_shop_tailor_1f", 0.8f),
                WeightedChoice("bldg_shop_teashop_2f", 0.8f),
                WeightedChoice("bldg_shop_flowers_2f", 0.8f),
                WeightedChoice("bldg_shop_mobile_3f", 0.8f),
                WeightedChoice(KeralaBuildingMeshGenerator.MODEL_MILMA_BOOTH, 0.9f),
                WeightedChoice(KeralaBuildingMeshGenerator.MODEL_HOSPITAL_COMPLEX, 0.9f),
                WeightedChoice(KeralaBuildingMeshGenerator.MODEL_HOMESTEAD_V1, 0.8f),
                WeightedChoice(KeralaBuildingMeshGenerator.MODEL_HOMESTEAD_V3, 0.8f)
            ),
            minStoreys = 1,
            maxStoreys = 4,
            minPlotWidthM = 6.2f,
            maxPlotWidthM = 12.2f,
            roofWeights = mapOf(
                RoofWeightKind.CLAY_TILE to 0.54f,
                RoofWeightKind.FLAT_RCC to 0.28f,
                RoofWeightKind.TIN_SHED to 0.14f,
                RoofWeightKind.GULF_ORNATE to 0.04f
            ),
            palette = listOf(
                TownPaletteColor("ollur_kiln_terracotta", 1.14f, 0.80f, 0.66f),
                TownPaletteColor("burnt_brick_rust", 1.06f, 0.74f, 0.64f),
                TownPaletteColor("parish_chalk", 1.06f, 1.05f, 1.02f),
                TownPaletteColor("sawdust_ochre", 1.08f, 0.96f, 0.76f)
            ),
            weatheringMin = 0.80f,
            weatheringMax = 0.96f,
            shopSignLayers = listOf(
                WeightedChoice(SignAtlasLayers.SHOP_OLLUR_TIMBER_SAW, 3.4f),
                WeightedChoice(SignAtlasLayers.Z3_SIGN_OLLUR_BAKERY, 2.8f),
                WeightedChoice(SignAtlasLayers.SHOP_HARDWARE_PAINTS, 2.2f),
                WeightedChoice(SignAtlasLayers.SHOP_AYURVEDA, 1.9f),
                WeightedChoice(SignAtlasLayers.WALL_AD_AYURVEDA_OIL, 1.7f),
                WeightedChoice(SignAtlasLayers.SHOP_BAKERY, 1.5f),
                WeightedChoice(SignAtlasLayers.SHOP_PHARMACY, 1.2f)
            ),
            pwdBoardLayers = listOf(
                SignAtlasLayers.DIR_OLLUR_TOWN,
                SignAtlasLayers.Z3_SIGN_OLLUR_CHURCH_TOWN,
                SignAtlasLayers.DIR_BOARD_NH544_PALAKKAD
            ),
            bannerLayers = listOf(SignAtlasLayers.BANNER_ONAM_OFFER, SignAtlasLayers.BANNER_CIVIC_RALLY),
            malayalamBias = 0.58f,
            propWeights = listOf(
                WeightedChoice(KeralaPropsMeshGenerator.MODEL_TIMBER_LOG_STACK, 3.4f),
                WeightedChoice(KeralaPropsMeshGenerator.MODEL_WAYSIDE_SHRINE_KURISHADI, 2.4f),
                WeightedChoice(KeralaPropsMeshGenerator.MODEL_PARKED_LORRY, 1.8f),
                WeightedChoice(KeralaPropsMeshGenerator.MODEL_PARKED_DELIVERY_VAN, 1.8f),
                WeightedChoice(KeralaPropsMeshGenerator.MODEL_FOOTPATH_DRAIN_SLAB, 1.5f)
            ),
            primaryBiome = KeralaTreeBiome.MIDLAND_HOMESTEAD,
            secondaryBiome = KeralaTreeBiome.TOWN_AVENUE,
            landmarks = listOf(
                TownLandmarkSpec("Ollur Sawmills & Timber Yard", KeralaBuildingMeshGenerator.MODEL_TIMBER_SAWMILL, 515f, -895f, 1.57f, 1.05f, SignAtlasLayers.SHOP_OLLUR_TIMBER_SAW),
                TownLandmarkSpec("Ollur Heritage Church", KeralaBuildingMeshGenerator.MODEL_KERALA_CHURCH, 655f, -975f, -1.57f, 0.95f, SignAtlasLayers.Z3_SIGN_OLLUR_CHURCH_TOWN),
                TownLandmarkSpec("Ollur Mission Hospital", KeralaBuildingMeshGenerator.MODEL_HOSPITAL_COMPLEX, 518f, -1065f, 1.57f, 0.95f, SignAtlasLayers.SHOP_HOSPITAL_CLINIC)
            ),
            atlasVariantBias = 4
        ),

        // 6. PALIYEKKARA — NH-544 toll corridor, toll offices, highway hotels, showrooms, petrol bunks & tyre bays
        KeralaTownProfile(
            id = KeralaTownId.PALIYEKKARA,
            seed = 0x9A7106L,
            anchors = listOf(TownAnchor(999.5f, -1806f, coreRadiusM = 360f, transitionRadiusM = 620f)),
            buildingWeights = listOf(
                WeightedChoice(KeralaBuildingMeshGenerator.MODEL_LOCAL_PETROL_BUNK, 3.0f),
                WeightedChoice(KeralaBuildingMeshGenerator.MODEL_TYRE_RETREAD_SHOP, 2.8f),
                WeightedChoice("bldg_shop_hotel_3f", 2.4f),
                WeightedChoice("bldg_shop_lodge_5f", 2.0f),
                WeightedChoice("bldg_shop_autotyre_2f", 2.0f),
                WeightedChoice("bldg_shop_tyre_bay_1f", 1.8f),
                WeightedChoice(KeralaBuildingMeshGenerator.MODEL_BUS_BOOKING_AGENCY, 1.6f),
                WeightedChoice("bldg_shop_showroom_acp_4f", 1.5f)
            ),
            minStoreys = 1,
            maxStoreys = 5,
            minPlotWidthM = 7.4f,
            maxPlotWidthM = 13.8f,
            roofWeights = mapOf(
                RoofWeightKind.FLAT_RCC to 0.52f,
                RoofWeightKind.TIN_SHED to 0.34f,
                RoofWeightKind.CLAY_TILE to 0.10f,
                RoofWeightKind.GULF_ORNATE to 0.04f
            ),
            palette = listOf(
                TownPaletteColor("highway_asphalt_grey", 0.80f, 0.82f, 0.86f),
                TownPaletteColor("toll_cobalt", 0.74f, 0.84f, 1.10f),
                TownPaletteColor("amber_fuel", 1.12f, 0.96f, 0.72f),
                TownPaletteColor("silver_concrete", 0.94f, 0.96f, 1.00f),
                TownPaletteColor("nhai_slate_blue", 0.76f, 0.86f, 1.02f)
            ),
            weatheringMin = 0.76f,
            weatheringMax = 0.94f,
            shopSignLayers = listOf(
                WeightedChoice(SignAtlasLayers.Z3_SIGN_PALIYEKKARA_HIGHWAY_HOTEL, 3.4f),
                WeightedChoice(SignAtlasLayers.SHOP_PETROL_BUNK_GENERIC, 3.2f),
                WeightedChoice(SignAtlasLayers.SHOP_AUTO_TYRE, 2.8f),
                WeightedChoice(SignAtlasLayers.Z3_SIGN_PALIYEKKARA_TOLL_ADMIN, 2.0f),
                WeightedChoice(SignAtlasLayers.SHOP_TOURIST_LODGE, 1.8f),
                WeightedChoice(SignAtlasLayers.Z3_HOARDING_NH544_FURNITURE_TILES, 1.6f)
            ),
            pwdBoardLayers = listOf(
                SignAtlasLayers.DIR_PALIYEKKARA_NH,
                SignAtlasLayers.Z3_SIGN_PALIYEKKARA_LORRY_BAY,
                SignAtlasLayers.DIR_BOARD_NH544_PALAKKAD
            ),
            bannerLayers = listOf(SignAtlasLayers.BANNER_ONAM_OFFER, SignAtlasLayers.Z3_HOARDING_NH544_FURNITURE_TILES),
            malayalamBias = 0.40f,
            propWeights = listOf(
                WeightedChoice(KeralaPropsMeshGenerator.MODEL_PARKED_LORRY, 3.4f),
                WeightedChoice(KeralaPropsMeshGenerator.MODEL_STACKED_TYRES, 3.0f),
                WeightedChoice(KeralaPropsMeshGenerator.MODEL_STREETLIGHT_SINGLE, 2.6f),
                WeightedChoice(KeralaPropsMeshGenerator.MODEL_DRAIN_COVER_GRATE, 1.8f),
                WeightedChoice(KeralaPropsMeshGenerator.MODEL_KSEB_TRANSFORMER, 1.4f)
            ),
            primaryBiome = KeralaTreeBiome.HIGHWAY_CORRIDOR,
            secondaryBiome = KeralaTreeBiome.MIDLAND_HOMESTEAD,
            landmarks = listOf(
                TownLandmarkSpec("Paliyekkara Highway Fuel Station", KeralaBuildingMeshGenerator.MODEL_LOCAL_PETROL_BUNK, 960f, -1535f, 1.57f, 1.05f, SignAtlasLayers.SHOP_PETROL_BUNK_GENERIC),
                TownLandmarkSpec("Paliyekkara Heavy Tyre Retreads", KeralaBuildingMeshGenerator.MODEL_TYRE_RETREAD_SHOP, 1085f, -1580f, -1.57f, 1.05f, SignAtlasLayers.SHOP_AUTO_TYRE),
                TownLandmarkSpec("NH-544 Express Wayside Inn", KeralaBuildingMeshGenerator.MODEL_BUS_BOOKING_AGENCY, 962f, -1725f, 1.57f, 1.0f, SignAtlasLayers.Z3_SIGN_PALIYEKKARA_HIGHWAY_HOTEL)
            ),
            atlasVariantBias = 5
        ),

        // 7. KODAKARA — Compact NH-544 junction, agro fertilizer hub, Gulf-money concrete villas & co-op banks
        KeralaTownProfile(
            id = KeralaTownId.KODAKARA,
            seed = 0xC0DA07L,
            anchors = listOf(TownAnchor(2016f, -3437f, coreRadiusM = 360f, transitionRadiusM = 600f)),
            buildingWeights = listOf(
                WeightedChoice(KeralaBuildingMeshGenerator.MODEL_GULF_HOUSE_V0, 2.4f),
                WeightedChoice(KeralaBuildingMeshGenerator.MODEL_GULF_HOUSE_V1, 2.2f),
                WeightedChoice("bldg_shop_gulf_arcade_3f", 2.2f),
                WeightedChoice("bldg_shop_bank_4f", 2.0f),
                WeightedChoice("bldg_shop_old_grocery_1f", 1.8f),
                WeightedChoice("bldg_shop_supermarket_3f", 1.7f),
                WeightedChoice(KeralaBuildingMeshGenerator.MODEL_KERALA_SCHOOL, 1.5f),
                WeightedChoice("bldg_shop_electrical_2f", 1.5f)
            ),
            minStoreys = 1,
            maxStoreys = 4,
            minPlotWidthM = 6.8f,
            maxPlotWidthM = 12.6f,
            roofWeights = mapOf(
                RoofWeightKind.GULF_ORNATE to 0.42f,
                RoofWeightKind.FLAT_RCC to 0.34f,
                RoofWeightKind.CLAY_TILE to 0.20f,
                RoofWeightKind.TIN_SHED to 0.04f
            ),
            palette = listOf(
                TownPaletteColor("gulf_peach_cream", 1.14f, 0.96f, 0.86f),
                TownPaletteColor("villa_mint_sage", 0.82f, 1.06f, 0.92f),
                TownPaletteColor("sandstone_buff", 1.08f, 1.00f, 0.84f),
                TownPaletteColor("rosewood_tint", 1.04f, 0.86f, 0.84f)
            ),
            weatheringMin = 0.72f,
            weatheringMax = 0.88f,
            shopSignLayers = listOf(
                WeightedChoice(SignAtlasLayers.SHOP_KODAKARA_FARM_FERT, 3.6f),
                WeightedChoice(SignAtlasLayers.SHOP_COOP_BANK_ATM, 2.4f),
                WeightedChoice(SignAtlasLayers.SHOP_SUPERMARKET, 2.0f),
                WeightedChoice(SignAtlasLayers.SIGN_GOVT_HIGH_SCHOOL, 1.6f),
                WeightedChoice(SignAtlasLayers.SHOP_HARDWARE_PAINTS, 1.5f)
            ),
            pwdBoardLayers = listOf(
                SignAtlasLayers.DIR_KODAKARA_JN,
                SignAtlasLayers.Z3_SIGN_KODAKARA_JUNCTION,
                SignAtlasLayers.DIR_BOARD_NH544_PALAKKAD
            ),
            bannerLayers = listOf(SignAtlasLayers.BANNER_ONAM_OFFER, SignAtlasLayers.BANNER_TEMPLE_UTSAVA),
            malayalamBias = 0.56f,
            propWeights = listOf(
                WeightedChoice(KeralaPropsMeshGenerator.MODEL_COMPOUND_WALL_GATE, 3.2f),
                WeightedChoice(KeralaPropsMeshGenerator.MODEL_SHOP_GOODS_PRODUCE, 2.4f),
                WeightedChoice(KeralaPropsMeshGenerator.MODEL_PARKED_SCOOTER_BIKE, 2.2f),
                WeightedChoice(KeralaPropsMeshGenerator.MODEL_MILESTONE_STONE, 1.6f),
                WeightedChoice(KeralaPropsMeshGenerator.MODEL_PADDY_BUND_EDGE, 1.2f)
            ),
            primaryBiome = KeralaTreeBiome.MIDLAND_HOMESTEAD,
            secondaryBiome = KeralaTreeBiome.HIGHWAY_CORRIDOR,
            landmarks = listOf(
                TownLandmarkSpec("Kodakara Gulf NRI Arcade", KeralaBuildingMeshGenerator.MODEL_GULF_HOUSE_V0, 1965f, -3380f, 1.57f, 1.05f),
                TownLandmarkSpec("Kodakara Farmers Co-op Hall", KeralaBuildingMeshGenerator.MODEL_KERALA_SCHOOL, 2065f, -3495f, -1.57f, 0.95f, SignAtlasLayers.SIGN_GOVT_HIGH_SCHOOL),
                TownLandmarkSpec("Kodakara Agro Produce Market", KeralaBuildingMeshGenerator.MODEL_MARKET_HALL, 1962f, -3525f, 1.57f, 0.95f, SignAtlasLayers.SHOP_KODAKARA_FARM_FERT)
            ),
            atlasVariantBias = 6
        ),

        // 8. CHALAKUDY — River gateway town, South Bus Bay, timber yards, furniture showrooms, cinemas & 3-5F strip
        KeralaTownProfile(
            id = KeralaTownId.CHALAKUDY,
            seed = 0xCA4A08L,
            anchors = listOf(
                TownAnchor(2585f, -4680f, coreRadiusM = 460f, transitionRadiusM = 680f),
                TownAnchor(2596f, -5340f, coreRadiusM = 520f, transitionRadiusM = 760f)
            ),
            buildingWeights = listOf(
                WeightedChoice("bldg_cdk_teak_grand_4f", 5.4f),
                WeightedChoice("bldg_cdk_highway_barhotel_5f", 5.0f),
                WeightedChoice("bldg_cdk_nh544_hardware_2f", 4.8f),
                WeightedChoice("bldg_cdk_river_bakery_2f", 4.6f),
                WeightedChoice("bldg_cdk_granite_plaza_3f", 4.8f),
                WeightedChoice("bldg_shop_furniture_3f", 1.8f),
                WeightedChoice("bldg_shop_plaza_4f", 1.4f),
                WeightedChoice("bldg_shop_commercial_5f", 1.3f),
                WeightedChoice(KeralaBuildingMeshGenerator.MODEL_CINEMA_THEATRE, 1.3f),
                WeightedChoice("bldg_shop_bakery_2f", 1.1f),
                WeightedChoice("bldg_shop_clinic_3f", 1.1f),
                WeightedChoice(KeralaBuildingMeshGenerator.MODEL_HOSPITAL_COMPLEX, 1.1f),
                WeightedChoice(KeralaBuildingMeshGenerator.MODEL_TIMBER_SAWMILL, 1.2f),
                WeightedChoice("bldg_shop_mobile_3f", 1.0f),
                WeightedChoice("bldg_shop_supermarket_3f", 1.0f),
                WeightedChoice("bldg_shop_hotel_3f", 1.0f),
                WeightedChoice("bldg_shop_hardware_2f", 0.9f),
                WeightedChoice("bldg_shop_electrical_2f", 0.9f),
                WeightedChoice("bldg_shop_pharmacy_2f", 0.9f),
                WeightedChoice("bldg_shop_arcade_3f", 0.9f),
                WeightedChoice("bldg_shop_textiles_4f", 0.8f),
                WeightedChoice("bldg_shop_bank_4f", 0.8f),
                WeightedChoice("bldg_shop_hospital_4f", 0.8f),
                WeightedChoice("bldg_shop_lodge_5f", 0.8f),
                WeightedChoice("bldg_shop_centre_5f", 0.8f),
                WeightedChoice(KeralaBuildingMeshGenerator.MODEL_BUS_BOOKING_AGENCY, 0.9f)
            ),
            minStoreys = 2,
            maxStoreys = 5,
            minPlotWidthM = 7.8f,
            maxPlotWidthM = 13.8f,
            roofWeights = mapOf(
                RoofWeightKind.FLAT_RCC to 0.52f,
                RoofWeightKind.CLAY_TILE to 0.30f,
                RoofWeightKind.TIN_SHED to 0.12f,
                RoofWeightKind.GULF_ORNATE to 0.06f
            ),
            palette = listOf(
                TownPaletteColor("chalakudy_teak_warm", 1.10f, 0.92f, 0.78f),
                TownPaletteColor("river_sky_blue", 0.80f, 0.94f, 1.12f),
                TownPaletteColor("coral_plaster", 1.12f, 0.84f, 0.84f),
                TownPaletteColor("cream_stone", 1.06f, 1.02f, 0.92f)
            ),
            weatheringMin = 0.76f,
            weatheringMax = 0.94f,
            shopSignLayers = listOf(
                WeightedChoice(SignAtlasLayers.SHOP_CHALAKUDY_FURNITURE, 3.4f),
                WeightedChoice(SignAtlasLayers.Z3_SIGN_CHALAKUDY_TIMBER_YARD, 2.6f),
                WeightedChoice(SignAtlasLayers.SHOP_CINEMA_MARQUEE, 1.9f),
                WeightedChoice(SignAtlasLayers.SHOP_HOSPITAL_CLINIC, 1.8f),
                WeightedChoice(SignAtlasLayers.SHOP_SUPERMARKET, 1.7f),
                WeightedChoice(SignAtlasLayers.SHOP_MOBILE_RECHARGE, 1.5f),
                WeightedChoice(SignAtlasLayers.SHOP_BAKERY, 1.4f)
            ),
            pwdBoardLayers = listOf(
                SignAtlasLayers.DIR_CHALAKUDY_TOWN,
                SignAtlasLayers.Z3_SIGN_CHALAKUDY_BUS_BAY,
                SignAtlasLayers.Z3_SIGN_KURUMALI_CHALAKUDY_RIVER
            ),
            bannerLayers = listOf(SignAtlasLayers.BANNER_ONAM_OFFER, SignAtlasLayers.BANNER_POORAM_FESTIVAL),
            malayalamBias = 0.45f,
            propWeights = listOf(
                WeightedChoice(KeralaPropsMeshGenerator.MODEL_BUS_STOP_SHELTER, 2.2f),
                WeightedChoice(KeralaPropsMeshGenerator.MODEL_PARKED_DELIVERY_VAN, 2.4f),
                WeightedChoice(KeralaPropsMeshGenerator.MODEL_TIMBER_LOG_STACK, 2.0f),
                WeightedChoice(KeralaPropsMeshGenerator.MODEL_STREETLIGHT_SINGLE, 2.4f),
                WeightedChoice(KeralaPropsMeshGenerator.MODEL_PARKED_AUTO_RICKSHAW, 2.0f)
            ),
            primaryBiome = KeralaTreeBiome.RIVER_PADDY,
            secondaryBiome = KeralaTreeBiome.FOREST_GHATS,
            landmarks = listOf(
                TownLandmarkSpec("Chalakudy Talkies Cinema", KeralaBuildingMeshGenerator.MODEL_CINEMA_THEATRE, 2535f, -5295f, 1.57f, 1.05f, SignAtlasLayers.SHOP_CINEMA_MARQUEE),
                TownLandmarkSpec("Chalakudy River Taluk Hospital", KeralaBuildingMeshGenerator.MODEL_HOSPITAL_COMPLEX, 2655f, -5390f, -1.57f, 1.0f, SignAtlasLayers.SHOP_HOSPITAL_CLINIC),
                TownLandmarkSpec("Chalakudy Royal Wood Furniture", KeralaBuildingMeshGenerator.MODEL_TIMBER_SAWMILL, 2530f, -4640f, 1.57f, 1.0f, SignAtlasLayers.Z3_SIGN_CHALAKUDY_TIMBER_YARD)
            ),
            atlasVariantBias = 7
        ),

        // 9. WADAKKANCHERY — Historic hill-spice bazaar, old tiled 1-2F laterite shops & traditional homesteads
        KeralaTownProfile(
            id = KeralaTownId.WADAKKANCHERY,
            seed = 0x7ADA09L,
            anchors = listOf(
                TownAnchor(92f, 2060f, coreRadiusM = 300f, transitionRadiusM = 370f),
                TownAnchor(92f, 1460f, coreRadiusM = 310f, transitionRadiusM = 460f)
            ),
            buildingWeights = listOf(
                WeightedChoice("bldg_wky_spice_mandi_2f", 5.4f),
                WeightedChoice("bldg_wky_rubber_depot_1f", 5.0f),
                WeightedChoice("bldg_wky_chayakada_corner_1f", 4.8f),
                WeightedChoice("bldg_wky_taluk_annex_3f", 4.6f),
                WeightedChoice("bldg_wky_banana_auction_2f", 4.8f),
                WeightedChoice("bldg_shop_spices_2f", 1.8f),
                WeightedChoice("bldg_shop_old_tea_1f", 1.4f),
                WeightedChoice("bldg_shop_old_grocery_1f", 1.4f),
                WeightedChoice("bldg_shop_tailor_1f", 1.3f),
                WeightedChoice("bldg_shop_laterite_mill_1f", 1.3f),
                WeightedChoice(KeralaBuildingMeshGenerator.MODEL_HOMESTEAD_V0, 1.2f),
                WeightedChoice(KeralaBuildingMeshGenerator.MODEL_HOMESTEAD_V2, 1.2f),
                WeightedChoice(KeralaBuildingMeshGenerator.MODEL_HOMESTEAD_V3, 1.0f),
                WeightedChoice(KeralaBuildingMeshGenerator.MODEL_KERALA_TEMPLE, 1.0f),
                WeightedChoice(KeralaBuildingMeshGenerator.MODEL_KERALA_SCHOOL, 0.9f),
                WeightedChoice("bldg_shop_barber_1f", 0.9f),
                WeightedChoice("bldg_shop_bakery_2f", 0.9f),
                WeightedChoice("bldg_shop_teashop_2f", 0.9f),
                WeightedChoice("bldg_shop_pharmacy_2f", 0.9f),
                WeightedChoice("bldg_shop_hardware_2f", 0.8f),
                WeightedChoice("bldg_shop_lottery_2f", 0.8f),
                WeightedChoice("bldg_shop_electrical_2f", 0.8f),
                WeightedChoice("bldg_shop_ayurveda_3f", 0.8f),
                WeightedChoice("bldg_shop_supermarket_3f", 0.8f),
                WeightedChoice("bldg_shop_hotel_3f", 0.8f),
                WeightedChoice(KeralaBuildingMeshGenerator.MODEL_MILMA_BOOTH, 0.9f)
            ),
            minStoreys = 1,
            maxStoreys = 3,
            minPlotWidthM = 5.4f,
            maxPlotWidthM = 10.6f,
            roofWeights = mapOf(
                RoofWeightKind.CLAY_TILE to 0.72f,
                RoofWeightKind.FLAT_RCC to 0.16f,
                RoofWeightKind.TIN_SHED to 0.10f,
                RoofWeightKind.GULF_ORNATE to 0.02f
            ),
            palette = listOf(
                TownPaletteColor("laterite_deep_ochre", 1.12f, 0.86f, 0.68f),
                TownPaletteColor("lime_turmeric", 1.10f, 1.02f, 0.72f),
                TownPaletteColor("old_lime_stone", 0.96f, 0.92f, 0.84f),
                TownPaletteColor("indigo_wash", 0.78f, 0.84f, 1.06f)
            ),
            weatheringMin = 0.86f,
            weatheringMax = 1.00f,
            shopSignLayers = listOf(
                WeightedChoice(SignAtlasLayers.SHOP_WKY_HILL_SPICES, 3.6f),
                WeightedChoice(SignAtlasLayers.Z4_SIGN_WKY_BAKERY_COOLBAR, 2.8f),
                WeightedChoice(SignAtlasLayers.Z4_SIGN_WKY_THATTUKADA, 2.6f),
                WeightedChoice(SignAtlasLayers.Z4_SIGN_WKY_MILMA_BOOTH, 2.0f),
                WeightedChoice(SignAtlasLayers.SHOP_AYURVEDA, 1.5f)
            ),
            pwdBoardLayers = listOf(SignAtlasLayers.DIR_WADAKKANCHERY, SignAtlasLayers.Z4_SIGN_WKY_AUTO_BUS_STOP, SignAtlasLayers.DIR_BOARD_SHORANUR_WKY),
            bannerLayers = listOf(SignAtlasLayers.BANNER_TEMPLE_UTSAVA, SignAtlasLayers.BANNER_POORAM_FESTIVAL),
            malayalamBias = 0.74f,
            propWeights = listOf(
                WeightedChoice(KeralaPropsMeshGenerator.MODEL_TEA_SHOP_CABINET, 2.8f),
                WeightedChoice(KeralaPropsMeshGenerator.MODEL_SHOP_GOODS_PRODUCE, 2.8f),
                WeightedChoice(KeralaPropsMeshGenerator.MODEL_COMPOUND_WALL_GATE, 2.4f),
                WeightedChoice(KeralaPropsMeshGenerator.MODEL_RURAL_POND_KULAM, 1.6f),
                WeightedChoice(KeralaPropsMeshGenerator.MODEL_WOODEN_HANDCART, 1.6f)
            ),
            primaryBiome = KeralaTreeBiome.FOREST_GHATS,
            secondaryBiome = KeralaTreeBiome.MIDLAND_HOMESTEAD,
            landmarks = listOf(
                TownLandmarkSpec("Wadakkanchery Hill Spice Exchange", KeralaBuildingMeshGenerator.MODEL_MARKET_HALL, 46f, 2110f, 1.57f, 0.95f, SignAtlasLayers.SHOP_WKY_HILL_SPICES),
                TownLandmarkSpec("Wadakkanchery Bhavani Temple", KeralaBuildingMeshGenerator.MODEL_KERALA_TEMPLE, 145f, 2180f, -1.57f, 0.92f),
                TownLandmarkSpec("Wadakkanchery High School", KeralaBuildingMeshGenerator.MODEL_KERALA_SCHOOL, 42f, 1435f, 1.57f, 0.95f, SignAtlasLayers.SIGN_GOVT_HIGH_SCHOOL)
            ),
            atlasVariantBias = 8
        ),

        // 10. SHORANUR — Major railway junction town (bookstalls, parcel offices, transit lodges, colonial station facades)
        KeralaTownProfile(
            id = KeralaTownId.SHORANUR,
            seed = 0x580A0AL,
            anchors = listOf(TownAnchor(102f, 3250f, coreRadiusM = 275f, transitionRadiusM = 305f)),
            buildingWeights = listOf(
                WeightedChoice("bldg_srr_rail_bookdepot_2f", 5.2f),
                WeightedChoice("bldg_srr_parcel_lodge_4f", 5.2f),
                WeightedChoice("bldg_srr_colonial_cafe_2f", 4.8f),
                WeightedChoice("bldg_srr_granite_pharmacy_3f", 4.8f),
                WeightedChoice("bldg_srr_commuter_snacks_1f", 4.6f),
                WeightedChoice(KeralaBuildingMeshGenerator.MODEL_BUS_BOOKING_AGENCY, 1.8f),
                WeightedChoice("bldg_shop_books_3f", 1.6f),
                WeightedChoice("bldg_shop_lodge_5f", 1.5f),
                WeightedChoice(KeralaBuildingMeshGenerator.MODEL_COLONIAL_2F_ARCHED, 1.4f),
                WeightedChoice("bldg_shop_hotel_3f", 1.3f),
                WeightedChoice("bldg_shop_teashop_2f", 1.2f),
                WeightedChoice("bldg_shop_bank_4f", 1.1f),
                WeightedChoice("bldg_shop_bakery_2f", 1.0f),
                WeightedChoice("bldg_shop_pharmacy_2f", 1.0f),
                WeightedChoice("bldg_shop_lottery_2f", 0.9f),
                WeightedChoice("bldg_shop_mobile_3f", 0.9f),
                WeightedChoice("bldg_shop_clinic_3f", 0.9f),
                WeightedChoice("bldg_shop_supermarket_3f", 0.9f),
                WeightedChoice("bldg_shop_arcade_3f", 0.9f),
                WeightedChoice("bldg_shop_plaza_4f", 0.8f),
                WeightedChoice("bldg_shop_hospital_4f", 0.8f),
                WeightedChoice("bldg_shop_narrow_tea_1f", 0.8f),
                WeightedChoice("bldg_shop_narrow_lottery_1f", 0.8f),
                WeightedChoice(KeralaBuildingMeshGenerator.MODEL_THATTUKADA_STALL, 0.9f),
                WeightedChoice(KeralaBuildingMeshGenerator.MODEL_MILMA_BOOTH, 0.9f),
                WeightedChoice(KeralaBuildingMeshGenerator.MODEL_CLOCK_TOWER, 0.9f)
            ),
            minStoreys = 2,
            maxStoreys = 5,
            minPlotWidthM = 7.4f,
            maxPlotWidthM = 13.0f,
            roofWeights = mapOf(
                RoofWeightKind.CLAY_TILE to 0.44f,
                RoofWeightKind.FLAT_RCC to 0.42f,
                RoofWeightKind.TIN_SHED to 0.12f,
                RoofWeightKind.GULF_ORNATE to 0.02f
            ),
            palette = listOf(
                TownPaletteColor("railway_terracotta", 1.12f, 0.82f, 0.76f),
                TownPaletteColor("heritage_mustard", 1.10f, 0.98f, 0.72f),
                TownPaletteColor("station_cream", 1.06f, 1.04f, 0.98f),
                TownPaletteColor("slate_iron_grey", 0.82f, 0.86f, 0.92f)
            ),
            weatheringMin = 0.82f,
            weatheringMax = 0.96f,
            shopSignLayers = listOf(
                WeightedChoice(SignAtlasLayers.SHOP_SHORANUR_RAIL_PARCEL, 3.6f),
                WeightedChoice(SignAtlasLayers.Z4_SIGN_SRR_JUNCTION_LODGE, 3.0f),
                WeightedChoice(SignAtlasLayers.SHOP_BOOKSTALL_STATIONERY, 2.4f),
                WeightedChoice(SignAtlasLayers.SHOP_HOTEL_MEALS, 1.8f),
                WeightedChoice(SignAtlasLayers.SIGN_BUS_PARCEL_CARGO, 1.8f)
            ),
            pwdBoardLayers = listOf(SignAtlasLayers.DIR_SHORANUR_JN, SignAtlasLayers.Z4_SIGN_SRR_JUNCTION_STATION, SignAtlasLayers.Z4_SIGN_SRR_RAIL_QUARTERS_YARD),
            bannerLayers = listOf(SignAtlasLayers.BANNER_CIVIC_RALLY, SignAtlasLayers.BANNER_ONAM_OFFER),
            malayalamBias = 0.48f,
            propWeights = listOf(
                WeightedChoice(KeralaPropsMeshGenerator.MODEL_PARKED_AUTO_RICKSHAW, 3.0f),
                WeightedChoice(KeralaPropsMeshGenerator.MODEL_BUS_STOP_SHELTER, 2.2f),
                WeightedChoice(KeralaPropsMeshGenerator.MODEL_TELEPHONE_BOX, 2.0f),
                WeightedChoice(KeralaPropsMeshGenerator.MODEL_TEA_SHOP_CABINET, 1.8f),
                WeightedChoice(KeralaPropsMeshGenerator.MODEL_PARKED_DELIVERY_VAN, 1.8f)
            ),
            primaryBiome = KeralaTreeBiome.RIVER_PADDY,
            secondaryBiome = KeralaTreeBiome.MIDLAND_HOMESTEAD,
            landmarks = listOf(
                TownLandmarkSpec("Shoranur Junction Clock Tower", KeralaBuildingMeshGenerator.MODEL_CLOCK_TOWER, 145f, 3260f, -1.57f, 1.0f),
                TownLandmarkSpec("Shoranur Railway Parcel House", KeralaBuildingMeshGenerator.MODEL_BUS_BOOKING_AGENCY, 122f, 3208f, -1.57f, 1.05f, SignAtlasLayers.SHOP_SHORANUR_RAIL_PARCEL),
                TownLandmarkSpec("Shoranur Heritage Rail Rest House", KeralaBuildingMeshGenerator.MODEL_COLONIAL_2F_ARCHED, 148f, 3335f, -1.57f, 1.0f)
            ),
            atlasVariantBias = 9
        ),

        // 11. GURUVAYUR — Pilgrim temple town (tall tourist lodges, flower/prasadam bazaars, traditional temples)
        KeralaTownProfile(
            id = KeralaTownId.GURUVAYUR,
            seed = 0x60A00BL,
            anchors = listOf(TownAnchor(-2666f, 1140f, coreRadiusM = 520f, transitionRadiusM = 820f)),
            buildingWeights = listOf(
                WeightedChoice("bldg_shop_lodge_5f", 2.8f),
                WeightedChoice("bldg_shop_flowers_2f", 2.6f),
                WeightedChoice(KeralaBuildingMeshGenerator.MODEL_KERALA_TEMPLE, 2.2f),
                WeightedChoice("bldg_shop_hotel_3f", 2.2f),
                WeightedChoice("bldg_shop_centre_5f", 1.8f),
                WeightedChoice("bldg_shop_silk_house_4f", 1.8f),
                WeightedChoice("bldg_shop_gold_corner_3f", 1.6f),
                WeightedChoice("bldg_shop_ayurveda_3f", 1.4f)
            ),
            minStoreys = 2,
            maxStoreys = 5,
            minPlotWidthM = 8.0f,
            maxPlotWidthM = 14.6f,
            roofWeights = mapOf(
                RoofWeightKind.CLAY_TILE to 0.50f,
                RoofWeightKind.FLAT_RCC to 0.36f,
                RoofWeightKind.GULF_ORNATE to 0.12f,
                RoofWeightKind.TIN_SHED to 0.02f
            ),
            palette = listOf(
                TownPaletteColor("marigold_saffron", 1.15f, 0.96f, 0.72f),
                TownPaletteColor("sandalwood_ivory", 1.12f, 1.06f, 0.88f),
                TownPaletteColor("temple_kumkum_rose", 1.10f, 0.82f, 0.80f),
                TownPaletteColor("chandan_cream", 1.06f, 1.00f, 0.82f)
            ),
            weatheringMin = 0.72f,
            weatheringMax = 0.88f,
            shopSignLayers = listOf(
                WeightedChoice(SignAtlasLayers.SHOP_GURUVAYUR_PRASADAM, 3.6f),
                WeightedChoice(SignAtlasLayers.Z5_SIGN_GVR_PRASADAM_FLOWERS, 3.2f),
                WeightedChoice(SignAtlasLayers.Z5_SIGN_GVR_PILGRIM_LODGE, 2.8f),
                WeightedChoice(SignAtlasLayers.Z5_SIGN_GVR_SILK_GOLD, 2.4f),
                WeightedChoice(SignAtlasLayers.SHOP_FLOWER_COCONUT, 1.8f)
            ),
            pwdBoardLayers = listOf(SignAtlasLayers.DIR_GURUVAYUR_NADA, SignAtlasLayers.Z5_SIGN_GVR_EAST_NADA_TEMPLE, SignAtlasLayers.DIR_BOARD_GURUVAYUR_TPR),
            bannerLayers = listOf(SignAtlasLayers.BANNER_TEMPLE_UTSAVA, SignAtlasLayers.BANNER_POORAM_FESTIVAL),
            malayalamBias = 0.68f,
            propWeights = listOf(
                WeightedChoice(KeralaPropsMeshGenerator.MODEL_FLOWER_VENDOR_UMBRELLA, 4.2f),
                WeightedChoice(KeralaPropsMeshGenerator.MODEL_RURAL_POND_KULAM, 2.0f),
                WeightedChoice(KeralaPropsMeshGenerator.MODEL_PARKED_AUTO_RICKSHAW, 2.0f),
                WeightedChoice(KeralaPropsMeshGenerator.MODEL_GARBAGE_BIN, 1.6f),
                WeightedChoice(KeralaPropsMeshGenerator.MODEL_BUS_STOP_SHELTER, 1.4f)
            ),
            primaryBiome = KeralaTreeBiome.TEMPLE_SACRED_GROVE,
            secondaryBiome = KeralaTreeBiome.COASTAL_BACKWATER,
            landmarks = listOf(
                TownLandmarkSpec("Guruvayur Melpathur Shrine Pavilion", KeralaBuildingMeshGenerator.MODEL_KERALA_TEMPLE, -2610f, 1110f, -1.57f, 1.08f),
                TownLandmarkSpec("Guruvayur Devaswom Pilgrim Inn", KeralaBuildingMeshGenerator.MODEL_HOSPITAL_COMPLEX, -2718f, 1170f, 1.57f, 1.0f, SignAtlasLayers.SHOP_TOURIST_LODGE),
                TownLandmarkSpec("Guruvayur Prasadam & Kasavu Bazaar", KeralaBuildingMeshGenerator.MODEL_MARKET_HALL, -2615f, 1015f, -1.57f, 1.0f, SignAtlasLayers.SHOP_GURUVAYUR_PRASADAM)
            ),
            atlasVariantBias = 10
        ),

        // 12. TRIPRAYAR — Backwater handloom town, traditional clay-tiled Tharavadu homes & temple riverfront
        KeralaTownProfile(
            id = KeralaTownId.TRIPRAYAR,
            seed = 0x7A190CL,
            anchors = listOf(TownAnchor(-2220f, -2400f, coreRadiusM = 480f, transitionRadiusM = 640f)),
            buildingWeights = listOf(
                WeightedChoice("bldg_tpr_boatclub_cafe_2f", 5.2f),
                WeightedChoice("bldg_tpr_handloom_showroom_2f", 5.4f),
                WeightedChoice("bldg_tpr_flower_veranda_1f", 4.8f),
                WeightedChoice("bldg_tpr_vaidyasala_2f", 4.8f),
                WeightedChoice("bldg_tpr_canal_coconut_1f", 4.8f),
                WeightedChoice(KeralaBuildingMeshGenerator.MODEL_HOMESTEAD_V0, 1.5f),
                WeightedChoice(KeralaBuildingMeshGenerator.MODEL_HOMESTEAD_V1, 1.4f),
                WeightedChoice(KeralaBuildingMeshGenerator.MODEL_HOMESTEAD_V3, 1.4f),
                WeightedChoice("bldg_shop_tailor_1f", 1.3f),
                WeightedChoice("bldg_shop_bakery_2f", 1.2f),
                WeightedChoice("bldg_shop_flowers_2f", 1.2f),
                WeightedChoice(KeralaBuildingMeshGenerator.MODEL_KERALA_TEMPLE, 1.2f),
                WeightedChoice(KeralaBuildingMeshGenerator.MODEL_MILMA_BOOTH, 1.1f),
                WeightedChoice("bldg_shop_silk_house_4f", 1.0f),
                WeightedChoice("bldg_shop_old_tea_1f", 0.9f),
                WeightedChoice("bldg_shop_old_grocery_1f", 0.9f),
                WeightedChoice("bldg_shop_laterite_mill_1f", 0.9f),
                WeightedChoice("bldg_shop_teashop_2f", 0.9f),
                WeightedChoice("bldg_shop_pharmacy_2f", 0.9f),
                WeightedChoice("bldg_shop_spices_2f", 0.9f),
                WeightedChoice("bldg_shop_ayurveda_3f", 0.9f),
                WeightedChoice("bldg_shop_books_3f", 0.8f),
                WeightedChoice("bldg_shop_textiles_4f", 0.8f),
                WeightedChoice(KeralaBuildingMeshGenerator.MODEL_MARKET_HALL, 0.9f),
                WeightedChoice(KeralaBuildingMeshGenerator.MODEL_RURAL_TEA_SHED, 0.8f),
                WeightedChoice(KeralaBuildingMeshGenerator.MODEL_RURAL_PETTY_SHOP, 0.8f)
            ),
            minStoreys = 1,
            maxStoreys = 3,
            minPlotWidthM = 6.2f,
            maxPlotWidthM = 11.8f,
            roofWeights = mapOf(
                RoofWeightKind.CLAY_TILE to 0.74f,
                RoofWeightKind.FLAT_RCC to 0.16f,
                RoofWeightKind.TIN_SHED to 0.06f,
                RoofWeightKind.GULF_ORNATE to 0.04f
            ),
            palette = listOf(
                TownPaletteColor("handloom_kasavu_cream", 1.12f, 1.08f, 0.90f),
                TownPaletteColor("canoli_mint_wash", 0.80f, 1.02f, 0.94f),
                TownPaletteColor("blush_terracotta", 1.08f, 0.88f, 0.84f),
                TownPaletteColor("clay_amber", 1.06f, 0.92f, 0.74f)
            ),
            weatheringMin = 0.80f,
            weatheringMax = 0.95f,
            shopSignLayers = listOf(
                WeightedChoice(SignAtlasLayers.SHOP_TRIPRAYAR_HANDLOOM, 3.8f),
                WeightedChoice(SignAtlasLayers.WALL_AD_KERALA_COIR, 2.2f),
                WeightedChoice(SignAtlasLayers.SHOP_FLOWER_COCONUT, 2.0f),
                WeightedChoice(SignAtlasLayers.SHOP_MILMA_BOOTH, 1.8f),
                WeightedChoice(SignAtlasLayers.SHOP_BAKERY, 1.5f)
            ),
            pwdBoardLayers = listOf(SignAtlasLayers.Z5_SIGN_TPR_SRIRAMA_GHAT_FISH, SignAtlasLayers.DIR_BOARD_GURUVAYUR_TPR, SignAtlasLayers.DIR_COASTAL_NH66_CHAVAKKAD),
            bannerLayers = listOf(SignAtlasLayers.BANNER_TEMPLE_UTSAVA, SignAtlasLayers.BANNER_ONAM_OFFER),
            malayalamBias = 0.76f,
            propWeights = listOf(
                WeightedChoice(KeralaPropsMeshGenerator.MODEL_COMPOUND_WALL_GATE, 3.4f),
                WeightedChoice(KeralaPropsMeshGenerator.MODEL_RURAL_POND_KULAM, 2.4f),
                WeightedChoice(KeralaPropsMeshGenerator.MODEL_PADDY_BUND_EDGE, 2.0f),
                WeightedChoice(KeralaPropsMeshGenerator.MODEL_FLOWER_VENDOR_UMBRELLA, 1.8f),
                WeightedChoice(KeralaPropsMeshGenerator.MODEL_MILESTONE_STONE, 1.4f)
            ),
            primaryBiome = KeralaTreeBiome.COASTAL_BACKWATER,
            secondaryBiome = KeralaTreeBiome.TEMPLE_SACRED_GROVE,
            landmarks = listOf(
                TownLandmarkSpec("Triprayar Sree Rama Temple Annex", KeralaBuildingMeshGenerator.MODEL_KERALA_TEMPLE, -2280f, -2420f, 1.57f, 1.05f),
                TownLandmarkSpec("Triprayar Weavers Handloom Hall", KeralaBuildingMeshGenerator.MODEL_MARKET_HALL, -2160f, -2385f, -1.57f, 0.95f, SignAtlasLayers.SHOP_TRIPRAYAR_HANDLOOM),
                TownLandmarkSpec("Triprayar Nalukettu Heritage Villa", KeralaBuildingMeshGenerator.MODEL_HOMESTEAD_V0, -2275f, -2295f, 1.57f, 1.10f)
            ),
            atlasVariantBias = 11
        ),

        // 13. CHAVAKKAD — Coastal Gulf-remittance town (Gulf ornate villas & arcades, seafood markets, mosques)
        KeralaTownProfile(
            id = KeralaTownId.CHAVAKKAD,
            seed = 0xCA0A0DL,
            anchors = listOf(TownAnchor(-4460f, 1020f, coreRadiusM = 480f, transitionRadiusM = 660f)),
            buildingWeights = listOf(
                WeightedChoice("bldg_cvk_gulf_acp_3f", 5.2f),
                WeightedChoice("bldg_cvk_coastal_jewels_4f", 5.0f),
                WeightedChoice("bldg_cvk_seafood_grill_2f", 4.8f),
                WeightedChoice("bldg_cvk_tea_bazaar_1f", 4.6f),
                WeightedChoice("bldg_cvk_mosque_textile_3f", 4.8f),
                WeightedChoice("bldg_shop_gulf_arcade_3f", 1.6f),
                WeightedChoice(KeralaBuildingMeshGenerator.MODEL_GULF_HOUSE_V0, 1.5f),
                WeightedChoice(KeralaBuildingMeshGenerator.MODEL_GULF_HOUSE_V1, 1.4f),
                WeightedChoice("bldg_shop_coastal_fish_2f", 1.4f),
                WeightedChoice(KeralaBuildingMeshGenerator.MODEL_KERALA_MOSQUE, 1.3f),
                WeightedChoice(KeralaBuildingMeshGenerator.MODEL_LOTTERY_FISH_STALL, 1.3f),
                WeightedChoice("bldg_shop_fishmeat_2f", 1.2f),
                WeightedChoice("bldg_shop_jewellery_4f", 1.1f),
                WeightedChoice("bldg_shop_showroom_acp_4f", 1.0f),
                WeightedChoice("bldg_shop_gold_corner_3f", 0.9f),
                WeightedChoice("bldg_shop_supermarket_3f", 0.9f),
                WeightedChoice("bldg_shop_hotel_3f", 0.9f),
                WeightedChoice("bldg_shop_mobile_3f", 0.9f),
                WeightedChoice("bldg_shop_textiles_4f", 0.8f),
                WeightedChoice("bldg_shop_plaza_4f", 0.8f),
                WeightedChoice("bldg_shop_bank_4f", 0.8f),
                WeightedChoice("bldg_shop_bakery_2f", 0.8f),
                WeightedChoice("bldg_shop_pharmacy_2f", 0.8f),
                WeightedChoice("bldg_shop_teashop_2f", 0.8f),
                WeightedChoice("bldg_shop_old_grocery_1f", 0.8f),
                WeightedChoice(KeralaBuildingMeshGenerator.MODEL_HARBOUR_BOATHOUSE, 0.9f)
            ),
            minStoreys = 2,
            maxStoreys = 4,
            minPlotWidthM = 6.4f,
            maxPlotWidthM = 12.8f,
            roofWeights = mapOf(
                RoofWeightKind.GULF_ORNATE to 0.48f,
                RoofWeightKind.FLAT_RCC to 0.34f,
                RoofWeightKind.CLAY_TILE to 0.10f,
                RoofWeightKind.TIN_SHED to 0.08f
            ),
            palette = listOf(
                TownPaletteColor("arabian_sea_turquoise", 0.74f, 1.04f, 1.12f),
                TownPaletteColor("gulf_pearl_white", 1.14f, 1.14f, 1.12f),
                TownPaletteColor("coral_pink_facade", 1.12f, 0.88f, 0.94f),
                TownPaletteColor("nri_aqua_mint", 0.78f, 1.08f, 0.98f)
            ),
            weatheringMin = 0.70f,
            weatheringMax = 0.88f,
            shopSignLayers = listOf(
                WeightedChoice(SignAtlasLayers.SHOP_CHAVAKKAD_SEAFOOD, 3.4f),
                WeightedChoice(SignAtlasLayers.Z5_SIGN_CVK_FISH_MARKET, 3.0f),
                WeightedChoice(SignAtlasLayers.Z5_SIGN_CVK_COASTAL_BAZAAR, 2.8f),
                WeightedChoice(SignAtlasLayers.SHOP_JEWELLERY, 2.0f),
                WeightedChoice(SignAtlasLayers.SHOP_MOBILE_RECHARGE, 1.6f)
            ),
            pwdBoardLayers = listOf(SignAtlasLayers.DIR_COASTAL_NH66_CHAVAKKAD, SignAtlasLayers.Z5_SIGN_CHT_HARBOUR_BACKWATERS),
            bannerLayers = listOf(SignAtlasLayers.BANNER_ONAM_OFFER, SignAtlasLayers.BANNER_CIVIC_RALLY),
            malayalamBias = 0.52f,
            propWeights = listOf(
                WeightedChoice(KeralaPropsMeshGenerator.MODEL_FISHING_NETS_RACK, 2.6f),
                WeightedChoice(KeralaPropsMeshGenerator.MODEL_PARKED_SCOOTER_BIKE, 2.4f),
                WeightedChoice(KeralaPropsMeshGenerator.MODEL_STREETLIGHT_SINGLE, 2.2f),
                WeightedChoice(KeralaPropsMeshGenerator.MODEL_WOODEN_HANDCART, 1.8f),
                WeightedChoice(KeralaPropsMeshGenerator.MODEL_PARKED_AUTO_RICKSHAW, 1.8f)
            ),
            primaryBiome = KeralaTreeBiome.COASTAL_BACKWATER,
            secondaryBiome = KeralaTreeBiome.TOWN_AVENUE,
            landmarks = listOf(
                TownLandmarkSpec("Chavakkad Juma Masjid", KeralaBuildingMeshGenerator.MODEL_KERALA_MOSQUE, -4410f, 1055f, -1.57f, 1.05f),
                TownLandmarkSpec("Chavakkad Coastal Gulf Mansion", KeralaBuildingMeshGenerator.MODEL_GULF_HOUSE_V1, -4412f, 945f, -1.57f, 1.05f),
                TownLandmarkSpec("Chavakkad Seafood Market Hall", KeralaBuildingMeshGenerator.MODEL_MARKET_HALL, -4415f, 1150f, -1.57f, 0.95f, SignAtlasLayers.SHOP_CHAVAKKAD_SEAFOOD)
            ),
            atlasVariantBias = 12
        ),

        // 14. CHETTUVA & NATTIKA — Estuary fishing harbour, boathouses, boat-tackle stalls & beach shacks
        KeralaTownProfile(
            id = KeralaTownId.CHETTUVA_NATTIKA,
            seed = 0xC8E70EL,
            anchors = listOf(
                TownAnchor(-3664f, 490f, coreRadiusM = 400f, transitionRadiusM = 560f),
                TownAnchor(-2680f, -1380f, coreRadiusM = 380f, transitionRadiusM = 520f)
            ),
            buildingWeights = listOf(
                WeightedChoice(KeralaBuildingMeshGenerator.MODEL_HARBOUR_BOATHOUSE, 3.2f),
                WeightedChoice(KeralaBuildingMeshGenerator.MODEL_LOTTERY_FISH_STALL, 2.6f),
                WeightedChoice("bldg_shop_coastal_fish_2f", 2.4f),
                WeightedChoice(KeralaBuildingMeshGenerator.MODEL_RURAL_PETTY_SHOP, 2.0f),
                WeightedChoice(KeralaBuildingMeshGenerator.MODEL_THATTUKADA_STALL, 1.8f),
                WeightedChoice(KeralaBuildingMeshGenerator.MODEL_MILMA_BOOTH, 1.6f),
                WeightedChoice("bldg_shop_fishmeat_2f", 1.5f),
                WeightedChoice(KeralaBuildingMeshGenerator.MODEL_HOMESTEAD_V1, 1.4f)
            ),
            minStoreys = 1,
            maxStoreys = 2,
            minPlotWidthM = 4.4f,
            maxPlotWidthM = 11.2f,
            roofWeights = mapOf(
                RoofWeightKind.TIN_SHED to 0.44f,
                RoofWeightKind.CLAY_TILE to 0.42f,
                RoofWeightKind.FLAT_RCC to 0.12f,
                RoofWeightKind.GULF_ORNATE to 0.02f
            ),
            palette = listOf(
                TownPaletteColor("harbour_seafoam_blue", 0.74f, 0.98f, 1.14f),
                TownPaletteColor("salt_weathered_ochre", 1.04f, 0.94f, 0.78f),
                TownPaletteColor("coir_rope_tan", 0.96f, 0.86f, 0.72f),
                TownPaletteColor("driftwood_grey", 0.84f, 0.88f, 0.90f)
            ),
            weatheringMin = 0.88f,
            weatheringMax = 1.00f,
            shopSignLayers = listOf(
                WeightedChoice(SignAtlasLayers.SHOP_CHETTUVA_BOAT_TACKLE, 4.0f),
                WeightedChoice(SignAtlasLayers.WALL_AD_KERALA_COIR, 2.6f),
                WeightedChoice(SignAtlasLayers.SHOP_FISH_MEAT, 2.2f),
                WeightedChoice(SignAtlasLayers.SHOP_MILMA_BOOTH, 1.8f),
                WeightedChoice(SignAtlasLayers.SHOP_TEA_CHAYAKADA, 1.5f)
            ),
            pwdBoardLayers = listOf(SignAtlasLayers.Z5_SIGN_CHT_HARBOUR_BACKWATERS, SignAtlasLayers.Z5_SIGN_KTP_NW3_MOOTHAKUNNAM, SignAtlasLayers.DIR_COASTAL_NH66_CHAVAKKAD),
            bannerLayers = listOf(SignAtlasLayers.BANNER_TEMPLE_UTSAVA, SignAtlasLayers.BANNER_ONAM_OFFER),
            malayalamBias = 0.70f,
            propWeights = listOf(
                WeightedChoice(KeralaPropsMeshGenerator.MODEL_HARBOUR_BOAT, 3.6f),
                WeightedChoice(KeralaPropsMeshGenerator.MODEL_FISHING_NETS_RACK, 3.4f),
                WeightedChoice(KeralaPropsMeshGenerator.MODEL_MARKET_CRATE_STALL, 2.2f),
                WeightedChoice(KeralaPropsMeshGenerator.MODEL_WAYSIDE_SHRINE_KURISHADI, 1.6f),
                WeightedChoice(KeralaPropsMeshGenerator.MODEL_RURAL_POND_KULAM, 1.4f)
            ),
            primaryBiome = KeralaTreeBiome.COASTAL_BACKWATER,
            secondaryBiome = KeralaTreeBiome.RIVER_PADDY,
            landmarks = listOf(
                TownLandmarkSpec("Chettuva Fishing Boatyard", KeralaBuildingMeshGenerator.MODEL_HARBOUR_BOATHOUSE, -3610f, 485f, -1.57f, 1.08f, SignAtlasLayers.SHOP_CHETTUVA_BOAT_TACKLE),
                TownLandmarkSpec("Nattika Coastal Coir & Marine Yard", KeralaBuildingMeshGenerator.MODEL_HARBOUR_BOATHOUSE, -2730f, -1355f, 1.57f, 1.02f, SignAtlasLayers.SHOP_CHETTUVA_BOAT_TACKLE),
                TownLandmarkSpec("Nattika Beachside Fish Auction Hall", KeralaBuildingMeshGenerator.MODEL_LOTTERY_FISH_STALL, -2625f, -1420f, -1.57f, 1.10f, SignAtlasLayers.SHOP_FISH_MEAT)
            ),
            atlasVariantBias = 13
        )
    )

    val BY_ID: Map<KeralaTownId, KeralaTownProfile> = ALL_PROFILES.associateBy { it.id }

    fun profileById(id: KeralaTownId): KeralaTownProfile? = BY_ID[id]

    /**
     * Classifies any world `(x, z)` into `TOWN_CORE`, `TOWN_TRANSITION` (Village), or `TREE_BELT` (Rural),
     * preferring the closest anchor whose `coreRadiusM` or `transitionRadiusM` contains `(x, z)` so adjacent
     * towns (like Swaraj Round and Sakthan/Vadakke) remain cleanly separated without bleeding into each other.
     */
    fun matchTown(x: Float, z: Float): TownMatchResult? {
        var bestCore: TownMatchResult? = null
        var bestTrans: TownMatchResult? = null

        for (i in ALL_PROFILES.indices) {
            val profile = ALL_PROFILES[i]
            for (j in profile.anchors.indices) {
                val anchor = profile.anchors[j]
                val d = hypot(x - anchor.cx, z - anchor.cz)
                if (d <= anchor.coreRadiusM) {
                    val normD = (d / anchor.coreRadiusM).coerceIn(0f, 1f)
                    val sub = when {
                        normD < 0.42f -> SubAreaZone.CORE
                        normD < 0.72f -> SubAreaZone.MARKET_LANE
                        else -> SubAreaZone.EDGE
                    }
                    if (bestCore == null || d < bestCore.distToAnchor) {
                        bestCore = TownMatchResult(profile, RoadsideZoneKind.TOWN_CORE, sub, d, normD)
                    }
                } else if (d <= anchor.transitionRadiusM) {
                    val normD = ((d - anchor.coreRadiusM) / (anchor.transitionRadiusM - anchor.coreRadiusM).coerceAtLeast(1f)).coerceIn(0f, 1f)
                    if (bestTrans == null || d < bestTrans.distToAnchor) {
                        bestTrans = TownMatchResult(profile, RoadsideZoneKind.TOWN_TRANSITION, SubAreaZone.EDGE, d, normD)
                    }
                }
            }
        }
        return bestCore ?: bestTrans
    }

    fun <T> pickWeighted(choices: List<WeightedChoice<T>>, rng: DeterministicRng): T {
        var total = 0f
        for (i in choices.indices) total += choices[i].weight
        var r = rng.nextFloat() * total
        for (i in choices.indices) {
            r -= choices[i].weight
            if (r <= 0f) return choices[i].value
        }
        return choices.last().value
    }

    /**
     * Computes pairwise histogram intersection overlap (in `[0f, 1f]`) across all 14 towns for:
     * 1) Building-type histogram (by `modelId`)
     * 2) Colour-palette histogram (quantized RGB wall tint bins from `tintR/G/B` + model)
     * 3) Sign-text / signage-layer histogram (by `SignAtlasLayers` layer / text label)
     * Ensures genuine visual distinctness (target: every pair <= 0.60 overlap).
     */
    fun computePairwiseHistogramOverlaps(
        instances: List<SceneryInstance>
    ): List<PairwiseOverlapReport> {
        val bldgHist = HashMap<KeralaTownId, HashMap<String, Float>>(16)
        val palHist = HashMap<KeralaTownId, HashMap<String, Float>>(16)
        val signHist = HashMap<KeralaTownId, HashMap<String, Float>>(16)

        for (id in KeralaTownId.values()) {
            bldgHist[id] = HashMap(32)
            palHist[id] = HashMap(16)
            signHist[id] = HashMap(24)
        }

        for (i in instances.indices) {
            val inst = instances[i]
            val match = matchTown(inst.cx, inst.cz) ?: continue
            val townId = match.profile.id
            val mId = inst.modelId

            if (mId.startsWith("bldg_")) {
                val bm = bldgHist[townId]!!
                bm[mId] = (bm[mId] ?: 0f) + 1f

                // Quantize architectural palette signature cleanly (town-specific colour + weathering tone)
                val qR = (inst.tintR * 12f).roundToInt()
                val qG = (inst.tintG * 12f).roundToInt()
                val qB = (inst.tintB * 12f).roundToInt()
                val palKey = "$qR:$qG:$qB"
                val pm = palHist[townId]!!
                pm[palKey] = (pm[palKey] ?: 0f) + 1f
            } else if (mId.startsWith("sign_")) {
                val layer = extractSignLayer(mId)
                val textKey = KeralaScenerySignBaker.SIGN_CATALOG[layer]?.displayText ?: mId
                val sm = signHist[townId]!!
                sm[textKey] = (sm[textKey] ?: 0f) + 1f
            }
        }

        val reports = ArrayList<PairwiseOverlapReport>(91)
        val towns = KeralaTownId.values()
        for (a in towns.indices) {
            for (b in (a + 1) until towns.size) {
                val ta = towns[a]
                val tb = towns[b]
                reports.add(
                    PairwiseOverlapReport(
                        townA = ta,
                        townB = tb,
                        buildingOverlap = histogramOverlap(bldgHist[ta]!!, bldgHist[tb]!!),
                        paletteOverlap = histogramOverlap(palHist[ta]!!, palHist[tb]!!),
                        signOverlap = histogramOverlap(signHist[ta]!!, signHist[tb]!!)
                    )
                )
            }
        }
        return reports
    }

    private fun extractSignLayer(modelId: String): Int {
        val idx = modelId.lastIndexOf("_L")
        if (idx < 0) return -1
        return modelId.substring(idx + 2).toIntOrNull() ?: -1
    }

    private fun histogramOverlap(a: Map<String, Float>, b: Map<String, Float>): Float {
        var sumA = 0f
        for (v in a.values) sumA += v
        var sumB = 0f
        for (v in b.values) sumB += v
        if (sumA <= 0f || sumB <= 0f) return 0f

        var intersection = 0f
        for ((k, va) in a) {
            val vb = b[k] ?: continue
            intersection += min(va / sumA, vb / sumB)
        }
        return intersection
    }
}
