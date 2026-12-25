package com.bharatbussim.game.scenery.buildings

import com.bharatbussim.game.scenery.DeterministicRng
import com.bharatbussim.game.scenery.SceneryAtlasGroup
import com.bharatbussim.game.scenery.SceneryMatFlags
import com.bharatbussim.game.scenery.SceneryMeshBuilder
import com.bharatbussim.game.scenery.SceneryMeshLod
import com.bharatbussim.game.scenery.SceneryModelAsset
import com.bharatbussim.game.scenery.signs.SignAtlasLayers
import com.bharatbussim.game.scenery.KeralaTownStreet

internal enum class KeralaRoofStyle {
    FLAT_PARAPET,
    STEPPED_PEDIMENT,
    TILED_EAVE_OVERHANG,
    PITCHED_CLAY_CAP
}

internal data class KeralaShopBuildingArchetype(
    val id: String,
    val widthM: Float,
    val depthM: Float,
    val storeys: Int,
    val floorHeightM: Float,
    val wallLayer: Int,
    val windowLayer: Int,
    val isGlassShowroom: Boolean,
    val isShutterOpen: Boolean,
    val hasAwning: Boolean,
    val hasBalcony: Boolean,
    val hasSolarHeater: Boolean,
    val hasRooftopSignFrame: Boolean,
    val defaultSignLayer: Int,
    val roofStyle: KeralaRoofStyle = KeralaRoofStyle.FLAT_PARAPET,
    val cantileveredUpper: Boolean = false,
    val streetFrontage: Boolean = false
) {
    val totalHeightM: Float get() = storeys * floorHeightM + 1.05f
    val upperFrontZ: Float get() = -depthM * 0.5f - if (cantileveredUpper && storeys >= 2) 0.42f else 0f
    val hasRooftopSignMount: Boolean get() = hasRooftopSignFrame &&
        (roofStyle == KeralaRoofStyle.FLAT_PARAPET || roofStyle == KeralaRoofStyle.STEPPED_PEDIMENT)
    val rooftopSignFrameFrontOffset: Float get() = -0.18f
    val fasciaY: Float get() = floorHeightM - 0.12f
    val rearProjectionM: Float get() = if (roofStyle == KeralaRoofStyle.PITCHED_CLAY_CAP) 0.72f else 0.34f
    val frontageProjectionM: Float get() = maxOf(
        if (hasAwning) 1.40f else 0.92f,
        if (hasBalcony) 1.12f else 0f,
        if (roofStyle == KeralaRoofStyle.TILED_EAVE_OVERHANG) 0.95f else 0f
    ) + if (cantileveredUpper) 0.42f else 0f
}

/**
 * Generates 66 distinct, fully modeled 4-sided + roof volumetric 3D Kerala buildings
 * with genuine 3D architectural relief (recessed shopfronts, protruding pilasters, 3D concrete
 * chajja sunshades, projecting window sills, vertical PVC rainwater pipes, balconies, AC units,
 * corrugated monsoon awnings, pitched Mangalore clay-tile overhangs, and rooftop clutter):
 * - 40 distinct 1-6 storey commercial/mixed-use Kerala town buildings (3.6m to 14.8m plots)
 * - Cinema Theatre (Art-Deco Kerala Talkies with marquee overhang & poster mounts)
 * - Kerala Temple, Kerala Church, Kerala Mosque
 * - 4 Traditional Kerala Clay-Tiled Homestead Houses (Tharavadu / Veedu)
 * - 2 Rural Roadside Shops (Petty Shop + Tiled Tea Shed)
 * - 16 Town-Distinct Heritage, Coastal, Civic & Specialist Kerala Buildings
 */
internal object KeralaBuildingMeshGenerator {

    const val STREET_FACADE_OFFSET_M = 2.2f
    const val MODEL_CINEMA_THEATRE = "bldg_cinema_theatre"
    const val MODEL_KERALA_TEMPLE = "bldg_kerala_temple"
    const val MODEL_KERALA_CHURCH = "bldg_kerala_church"
    const val MODEL_KERALA_MOSQUE = "bldg_kerala_mosque"
    const val MODEL_HOMESTEAD_V0 = "bldg_homestead_v0"
    const val MODEL_HOMESTEAD_V1 = "bldg_homestead_v1"
    const val MODEL_HOMESTEAD_V2 = "bldg_homestead_v2"
    const val MODEL_HOMESTEAD_V3 = "bldg_homestead_v3"
    const val MODEL_RURAL_PETTY_SHOP = "bldg_rural_petty_shop"
    const val MODEL_RURAL_TEA_SHED = "bldg_rural_tea_shed"

    // 16 Additional Town-Distinct Heritage, Coastal, Civic & Specialist Buildings
    const val MODEL_COLONIAL_2F_ARCHED = "bldg_colonial_2f_arched"
    const val MODEL_GULF_HOUSE_V0 = "bldg_gulf_house_v0"
    const val MODEL_GULF_HOUSE_V1 = "bldg_gulf_house_v1"
    const val MODEL_THATTUKADA_STALL = "bldg_thattukada_stall"
    const val MODEL_MILMA_BOOTH = "bldg_milma_booth"
    const val MODEL_LOTTERY_FISH_STALL = "bldg_lottery_fish_stall"
    const val MODEL_LOCAL_PETROL_BUNK = "bldg_local_petrol_bunk"
    const val MODEL_MARKET_HALL = "bldg_market_hall"
    const val MODEL_HOSPITAL_COMPLEX = "bldg_hospital_complex"
    const val MODEL_KERALA_SCHOOL = "bldg_kerala_school"
    const val MODEL_CLOCK_TOWER = "bldg_clock_tower"
    const val MODEL_PLANT_NURSERY_SHED = "bldg_plant_nursery_shed"
    const val MODEL_TYRE_RETREAD_SHOP = "bldg_tyre_retread_shop"
    const val MODEL_TIMBER_SAWMILL = "bldg_timber_sawmill"
    const val MODEL_BUS_BOOKING_AGENCY = "bldg_bus_booking_agency"
    const val MODEL_HARBOUR_BOATHOUSE = "bldg_harbour_boathouse"

    val COMMERCIAL_ARCHETYPES: List<KeralaShopBuildingArchetype> = listOf(
        // 1-storey town-edge & old-market Kerala row shops (6)
        KeralaShopBuildingArchetype("bldg_shop_old_tea_1f", 6.4f, 7.8f, 1, 3.25f, BuildingAtlasLayers.WALL_CREAM_WEATHERED, BuildingAtlasLayers.WIN_OCHRE_SHUTTER_WOOD, false, true, true, false, false, false, SignAtlasLayers.SHOP_TEA_CHAYAKADA, KeralaRoofStyle.PITCHED_CLAY_CAP),
        KeralaShopBuildingArchetype("bldg_shop_old_grocery_1f", 7.2f, 8.2f, 1, 3.30f, BuildingAtlasLayers.WALL_OCHRE_WEATHERED, BuildingAtlasLayers.WIN_OCHRE_SHUTTER_WOOD, false, true, true, false, false, false, SignAtlasLayers.SHOP_SUPERMARKET, KeralaRoofStyle.PITCHED_CLAY_CAP),
        KeralaShopBuildingArchetype("bldg_shop_tailor_1f", 6.2f, 7.6f, 1, 3.20f, BuildingAtlasLayers.WALL_FADED_BLUE_WEATHERED, BuildingAtlasLayers.WIN_BLUE_GRILLE, false, false, true, false, false, false, SignAtlasLayers.SHOP_TEXTILES, KeralaRoofStyle.TILED_EAVE_OVERHANG),
        KeralaShopBuildingArchetype("bldg_shop_barber_1f", 6.8f, 7.8f, 1, 3.15f, BuildingAtlasLayers.WALL_PALE_GREEN_WEATHERED, BuildingAtlasLayers.WIN_CREAM_GRILLE, false, true, true, false, false, false, SignAtlasLayers.SHOP_KERALA_LOTTERY, KeralaRoofStyle.FLAT_PARAPET),
        KeralaShopBuildingArchetype("bldg_shop_tyre_bay_1f", 8.8f, 8.8f, 1, 3.60f, BuildingAtlasLayers.WALL_EXPOSED_CONCRETE_GREY, BuildingAtlasLayers.WIN_CREAM_GRILLE, false, true, true, false, false, false, SignAtlasLayers.SHOP_AUTO_TYRE, KeralaRoofStyle.FLAT_PARAPET),
        KeralaShopBuildingArchetype("bldg_shop_laterite_mill_1f", 8.0f, 8.6f, 1, 3.40f, BuildingAtlasLayers.WALL_LATERITE_TERRACOTTA, BuildingAtlasLayers.WIN_OCHRE_SHUTTER_WOOD, false, false, true, false, false, false, SignAtlasLayers.SHOP_HARDWARE_PAINTS, KeralaRoofStyle.PITCHED_CLAY_CAP),

        // 2-storey classic Kerala bazaar shops & mixed-use buildings (10)
        KeralaShopBuildingArchetype("bldg_shop_bakery_2f", 8.2f, 9.0f, 2, 3.30f, BuildingAtlasLayers.WALL_DUSTY_PINK_WEATHERED, BuildingAtlasLayers.WIN_OCHRE_SHUTTER_WOOD, false, true, true, true, false, false, SignAtlasLayers.SHOP_BAKERY, KeralaRoofStyle.TILED_EAVE_OVERHANG),
        KeralaShopBuildingArchetype("bldg_shop_teashop_2f", 7.4f, 8.6f, 2, 3.20f, BuildingAtlasLayers.WALL_FADED_BLUE_WEATHERED, BuildingAtlasLayers.WIN_BLUE_GRILLE, false, true, true, false, false, false, SignAtlasLayers.SHOP_TEA_CHAYAKADA, KeralaRoofStyle.STEPPED_PEDIMENT),
        KeralaShopBuildingArchetype("bldg_shop_pharmacy_2f", 8.6f, 8.8f, 2, 3.30f, BuildingAtlasLayers.WALL_PALE_GREEN_WEATHERED, BuildingAtlasLayers.WIN_CREAM_GRILLE, true, true, true, false, false, false, SignAtlasLayers.SHOP_PHARMACY, KeralaRoofStyle.FLAT_PARAPET),
        KeralaShopBuildingArchetype("bldg_shop_hardware_2f", 9.6f, 9.6f, 2, 3.45f, BuildingAtlasLayers.WALL_EXPOSED_CONCRETE_GREY, BuildingAtlasLayers.WIN_OCHRE_SHUTTER_WOOD, false, false, true, false, false, false, SignAtlasLayers.SHOP_HARDWARE_PAINTS, KeralaRoofStyle.FLAT_PARAPET),
        KeralaShopBuildingArchetype("bldg_shop_fishmeat_2f", 7.8f, 8.4f, 2, 3.20f, BuildingAtlasLayers.WALL_FADED_BLUE_WEATHERED, BuildingAtlasLayers.WIN_BLUE_GRILLE, false, true, true, false, false, false, SignAtlasLayers.SHOP_FISH_MEAT, KeralaRoofStyle.TILED_EAVE_OVERHANG),
        KeralaShopBuildingArchetype("bldg_shop_lottery_2f", 7.0f, 8.2f, 2, 3.25f, BuildingAtlasLayers.WALL_OCHRE_WEATHERED, BuildingAtlasLayers.WIN_OCHRE_SHUTTER_WOOD, false, true, true, true, false, false, SignAtlasLayers.SHOP_KERALA_LOTTERY, KeralaRoofStyle.STEPPED_PEDIMENT),
        KeralaShopBuildingArchetype("bldg_shop_autotyre_2f", 10.2f, 9.8f, 2, 3.55f, BuildingAtlasLayers.WALL_EXPOSED_CONCRETE_GREY, BuildingAtlasLayers.WIN_CREAM_GRILLE, false, false, true, false, false, false, SignAtlasLayers.SHOP_AUTO_TYRE, KeralaRoofStyle.FLAT_PARAPET),
        KeralaShopBuildingArchetype("bldg_shop_flowers_2f", 8.0f, 8.6f, 2, 3.25f, BuildingAtlasLayers.WALL_DUSTY_PINK_WEATHERED, BuildingAtlasLayers.WIN_CREAM_GRILLE, false, true, true, true, false, false, SignAtlasLayers.SHOP_FLOWER_COCONUT, KeralaRoofStyle.TILED_EAVE_OVERHANG),
        KeralaShopBuildingArchetype("bldg_shop_spices_2f", 9.2f, 9.0f, 2, 3.35f, BuildingAtlasLayers.WALL_CREAM_WEATHERED, BuildingAtlasLayers.WIN_OCHRE_SHUTTER_WOOD, false, true, true, true, false, false, SignAtlasLayers.SHOP_AYURVEDA, KeralaRoofStyle.PITCHED_CLAY_CAP, cantileveredUpper = true),
        KeralaShopBuildingArchetype("bldg_shop_electrical_2f", 8.4f, 8.8f, 2, 3.30f, BuildingAtlasLayers.WALL_LATERITE_TERRACOTTA, BuildingAtlasLayers.WIN_CREAM_GRILLE, false, true, true, false, true, false, SignAtlasLayers.SHOP_HARDWARE_PAINTS, KeralaRoofStyle.STEPPED_PEDIMENT),

        // 3-storey Kerala town centres (shops + offices + clinics + lodges) (9)
        KeralaShopBuildingArchetype("bldg_shop_supermarket_3f", 11.8f, 10.2f, 3, 3.40f, BuildingAtlasLayers.WALL_PALE_GREEN_WEATHERED, BuildingAtlasLayers.WIN_CREAM_GRILLE, true, true, true, true, false, true, SignAtlasLayers.SHOP_SUPERMARKET, KeralaRoofStyle.STEPPED_PEDIMENT),
        KeralaShopBuildingArchetype("bldg_shop_hotel_3f", 10.4f, 9.8f, 3, 3.35f, BuildingAtlasLayers.WALL_CREAM_WEATHERED, BuildingAtlasLayers.WIN_CREAM_GRILLE, false, true, true, true, true, true, SignAtlasLayers.SHOP_HOTEL_MEALS, KeralaRoofStyle.TILED_EAVE_OVERHANG, cantileveredUpper = true),
        KeralaShopBuildingArchetype("bldg_shop_mobile_3f", 9.0f, 9.2f, 3, 3.30f, BuildingAtlasLayers.WALL_EXPOSED_CONCRETE_GREY, BuildingAtlasLayers.WIN_MODERN_TINTED_GLASS, true, true, true, true, false, true, SignAtlasLayers.SHOP_MOBILE_RECHARGE, KeralaRoofStyle.FLAT_PARAPET),
        KeralaShopBuildingArchetype("bldg_shop_books_3f", 8.8f, 9.0f, 3, 3.25f, BuildingAtlasLayers.WALL_OCHRE_WEATHERED, BuildingAtlasLayers.WIN_CREAM_GRILLE, false, true, true, true, false, false, SignAtlasLayers.SHOP_BOOKSTALL_STATIONERY, KeralaRoofStyle.STEPPED_PEDIMENT),
        KeralaShopBuildingArchetype("bldg_shop_ayurveda_3f", 9.8f, 9.4f, 3, 3.30f, BuildingAtlasLayers.WALL_CREAM_WEATHERED, BuildingAtlasLayers.WIN_OCHRE_SHUTTER_WOOD, false, true, true, true, true, false, SignAtlasLayers.SHOP_AYURVEDA, KeralaRoofStyle.TILED_EAVE_OVERHANG),
        KeralaShopBuildingArchetype("bldg_shop_clinic_3f", 10.8f, 9.6f, 3, 3.35f, BuildingAtlasLayers.WALL_FADED_BLUE_WEATHERED, BuildingAtlasLayers.WIN_MODERN_TINTED_GLASS, true, true, false, true, true, false, SignAtlasLayers.SHOP_PHARMACY, KeralaRoofStyle.FLAT_PARAPET, cantileveredUpper = true),
        KeralaShopBuildingArchetype("bldg_shop_gold_corner_3f", 11.0f, 10.0f, 3, 3.45f, BuildingAtlasLayers.WALL_OCHRE_WEATHERED, BuildingAtlasLayers.WIN_MODERN_TINTED_GLASS, true, true, true, false, true, true, SignAtlasLayers.SHOP_JEWELLERY, KeralaRoofStyle.STEPPED_PEDIMENT),
        KeralaShopBuildingArchetype("bldg_shop_arcade_3f", 12.4f, 10.4f, 3, 3.35f, BuildingAtlasLayers.WALL_DUSTY_PINK_WEATHERED, BuildingAtlasLayers.WIN_CREAM_GRILLE, false, true, true, true, false, true, SignAtlasLayers.SHOP_TEXTILES, KeralaRoofStyle.FLAT_PARAPET),
        KeralaShopBuildingArchetype("bldg_shop_furniture_3f", 11.4f, 10.0f, 3, 3.40f, BuildingAtlasLayers.WALL_EXPOSED_CONCRETE_GREY, BuildingAtlasLayers.WIN_BLUE_GRILLE, false, false, true, true, false, false, SignAtlasLayers.SHOP_HARDWARE_PAINTS, KeralaRoofStyle.TILED_EAVE_OVERHANG),

        // 4-storey Thrissur / Guruvayur / Shoranur commercial complexes (6)
        KeralaShopBuildingArchetype("bldg_shop_textiles_4f", 12.6f, 10.5f, 4, 3.45f, BuildingAtlasLayers.WALL_CREAM_WEATHERED, BuildingAtlasLayers.WIN_MODERN_TINTED_GLASS, true, true, true, true, true, true, SignAtlasLayers.SHOP_TEXTILES, KeralaRoofStyle.STEPPED_PEDIMENT, cantileveredUpper = true),
        KeralaShopBuildingArchetype("bldg_shop_jewellery_4f", 11.4f, 10.0f, 4, 3.55f, BuildingAtlasLayers.WALL_OCHRE_WEATHERED, BuildingAtlasLayers.WIN_MODERN_TINTED_GLASS, true, true, false, false, true, true, SignAtlasLayers.SHOP_JEWELLERY, KeralaRoofStyle.STEPPED_PEDIMENT),
        KeralaShopBuildingArchetype("bldg_shop_bank_4f", 12.2f, 10.6f, 4, 3.45f, BuildingAtlasLayers.WALL_CREAM_WEATHERED, BuildingAtlasLayers.WIN_BLUE_GRILLE, true, true, false, true, true, true, SignAtlasLayers.SHOP_COOP_BANK_ATM, KeralaRoofStyle.FLAT_PARAPET),
        KeralaShopBuildingArchetype("bldg_shop_plaza_4f", 13.4f, 10.8f, 4, 3.35f, BuildingAtlasLayers.WALL_PALE_GREEN_WEATHERED, BuildingAtlasLayers.WIN_MODERN_TINTED_GLASS, true, true, true, true, true, true, SignAtlasLayers.SHOP_SUPERMARKET, KeralaRoofStyle.TILED_EAVE_OVERHANG),
        KeralaShopBuildingArchetype("bldg_shop_hospital_4f", 14.0f, 11.2f, 4, 3.40f, BuildingAtlasLayers.WALL_CREAM_WEATHERED, BuildingAtlasLayers.WIN_CREAM_GRILLE, true, true, false, true, true, true, SignAtlasLayers.SHOP_PHARMACY, KeralaRoofStyle.FLAT_PARAPET),
        KeralaShopBuildingArchetype("bldg_shop_silk_house_4f", 11.8f, 10.2f, 4, 3.45f, BuildingAtlasLayers.WALL_DUSTY_PINK_WEATHERED, BuildingAtlasLayers.WIN_OCHRE_SHUTTER_WOOD, true, true, true, true, false, true, SignAtlasLayers.SHOP_TEXTILES, KeralaRoofStyle.STEPPED_PEDIMENT, cantileveredUpper = true),

        // 5-storey & 6-storey core landmark commercial towers & tourist lodges + narrow/regional archetypes (9)
        KeralaShopBuildingArchetype("bldg_shop_lodge_5f", 13.0f, 11.2f, 5, 3.30f, BuildingAtlasLayers.WALL_FADED_BLUE_WEATHERED, BuildingAtlasLayers.WIN_BLUE_GRILLE, true, true, false, true, true, true, SignAtlasLayers.SHOP_TOURIST_LODGE, KeralaRoofStyle.FLAT_PARAPET),
        KeralaShopBuildingArchetype("bldg_shop_commercial_5f", 13.8f, 11.4f, 5, 3.35f, BuildingAtlasLayers.WALL_PALE_GREEN_WEATHERED, BuildingAtlasLayers.WIN_MODERN_TINTED_GLASS, true, false, true, true, true, true, SignAtlasLayers.SHOP_TEXTILES, KeralaRoofStyle.STEPPED_PEDIMENT, cantileveredUpper = true),
        KeralaShopBuildingArchetype("bldg_shop_centre_5f", 14.6f, 11.6f, 5, 3.40f, BuildingAtlasLayers.WALL_CREAM_WEATHERED, BuildingAtlasLayers.WIN_MODERN_TINTED_GLASS, true, true, true, true, true, true, SignAtlasLayers.SHOP_COOP_BANK_ATM, KeralaRoofStyle.TILED_EAVE_OVERHANG),
        KeralaShopBuildingArchetype("bldg_shop_narrow_lottery_1f", 3.6f, 6.8f, 1, 3.15f, BuildingAtlasLayers.WALL_TERRACOTTA_PLASTER, BuildingAtlasLayers.WIN_OCHRE_SHUTTER_WOOD, false, true, true, false, false, false, SignAtlasLayers.SHOP_KERALA_LOTTERY, KeralaRoofStyle.PITCHED_CLAY_CAP),
        KeralaShopBuildingArchetype("bldg_shop_narrow_tea_1f", 4.2f, 7.2f, 1, 3.20f, BuildingAtlasLayers.WALL_CREAM_WEATHERED, BuildingAtlasLayers.WIN_CREAM_GRILLE, false, true, true, false, false, false, SignAtlasLayers.SHOP_TEA_CHAYAKADA, KeralaRoofStyle.TILED_EAVE_OVERHANG),
        KeralaShopBuildingArchetype("bldg_shop_gulf_arcade_3f", 11.6f, 9.8f, 3, 3.45f, BuildingAtlasLayers.WALL_GULF_STONE_ORNATE, BuildingAtlasLayers.WIN_MODERN_TINTED_GLASS, true, true, true, true, true, true, SignAtlasLayers.SHOP_JEWELLERY, KeralaRoofStyle.STEPPED_PEDIMENT, cantileveredUpper = true),
        KeralaShopBuildingArchetype("bldg_shop_coastal_fish_2f", 7.6f, 8.2f, 2, 3.25f, BuildingAtlasLayers.WALL_TERRACOTTA_PLASTER, BuildingAtlasLayers.WIN_BLUE_GRILLE, false, true, true, false, false, false, SignAtlasLayers.SHOP_CHAVAKKAD_SEAFOOD, KeralaRoofStyle.TILED_EAVE_OVERHANG),
        KeralaShopBuildingArchetype("bldg_shop_showroom_acp_4f", 12.8f, 10.6f, 4, 3.55f, BuildingAtlasLayers.MODERN_SHOWROOM_CLADDING, BuildingAtlasLayers.WIN_MODERN_TINTED_GLASS, true, true, false, false, true, true, SignAtlasLayers.SHOP_SWARAJ_GOLD_HERITAGE, KeralaRoofStyle.FLAT_PARAPET, cantileveredUpper = true),
        KeralaShopBuildingArchetype("bldg_shop_tower_6f", 14.8f, 11.8f, 6, 3.35f, BuildingAtlasLayers.WALL_CREAM_WEATHERED, BuildingAtlasLayers.WIN_MODERN_TINTED_GLASS, true, true, true, true, true, true, SignAtlasLayers.SHOP_TEXTILES, KeralaRoofStyle.STEPPED_PEDIMENT),

        // 34 Dedicated Regional Town Archetypes across the 8 Premium Towns (total 74 commercial + 26 special = 100 buildings)
        // Thrissur Core (5)
        KeralaShopBuildingArchetype("bldg_tcr_colonial_arcade_3f", 12.2f, 10.0f, 3, 3.55f, BuildingAtlasLayers.COLONIAL_CREAM_STUCCO_PORTICO, BuildingAtlasLayers.WIN_CREAM_GRILLE, true, true, true, true, true, true, SignAtlasLayers.SHOP_SWARAJ_GOLD_HERITAGE, KeralaRoofStyle.TILED_EAVE_OVERHANG),
        KeralaShopBuildingArchetype("bldg_tcr_heritage_silk_5f", 13.6f, 11.0f, 5, 3.45f, BuildingAtlasLayers.WALL_COLONIAL_ARCH_BRICK, BuildingAtlasLayers.WIN_MODERN_TINTED_GLASS, true, true, true, true, true, true, SignAtlasLayers.Z1_HOARDING_SWARAJ_SILKS, KeralaRoofStyle.STEPPED_PEDIMENT, cantileveredUpper = true),
        KeralaShopBuildingArchetype("bldg_tcr_swaraj_sweets_3f", 9.6f, 9.2f, 3, 3.35f, BuildingAtlasLayers.WALL_OCHRE_WEATHERED, BuildingAtlasLayers.WIN_OCHRE_SHUTTER_WOOD, true, true, true, true, false, true, SignAtlasLayers.SHOP_BAKERY, KeralaRoofStyle.STEPPED_PEDIMENT),
        KeralaShopBuildingArchetype("bldg_tcr_coop_tower_6f", 14.4f, 11.4f, 6, 3.40f, BuildingAtlasLayers.SAKTHAN_REDBRICK_CLOCKTOWER, BuildingAtlasLayers.WIN_BLUE_GRILLE, true, true, false, true, true, true, SignAtlasLayers.SHOP_COOP_BANK_ATM, KeralaRoofStyle.FLAT_PARAPET),
        KeralaShopBuildingArchetype("bldg_tcr_office_complex_4f", 12.8f, 10.4f, 4, 3.40f, BuildingAtlasLayers.NH544_SHOWROOM_GLASS_FACADE, BuildingAtlasLayers.WIN_MODERN_TINTED_GLASS, true, true, true, true, true, true, SignAtlasLayers.Z1_HOARDING_SWARAJ_GOLD, KeralaRoofStyle.FLAT_PARAPET, cantileveredUpper = true),

        // Triprayar (5)
        KeralaShopBuildingArchetype("bldg_tpr_boatclub_cafe_2f", 8.6f, 8.8f, 2, 3.25f, BuildingAtlasLayers.WALL_CREAM_WEATHERED, BuildingAtlasLayers.WIN_OCHRE_SHUTTER_WOOD, false, true, true, true, false, false, SignAtlasLayers.SHOP_TEA_CHAYAKADA, KeralaRoofStyle.PITCHED_CLAY_CAP),
        KeralaShopBuildingArchetype("bldg_tpr_handloom_showroom_2f", 10.4f, 9.2f, 2, 3.35f, BuildingAtlasLayers.WALL_PALE_GREEN_WEATHERED, BuildingAtlasLayers.WIN_CREAM_GRILLE, true, true, true, true, false, false, SignAtlasLayers.SHOP_TRIPRAYAR_HANDLOOM, KeralaRoofStyle.TILED_EAVE_OVERHANG, cantileveredUpper = true),
        KeralaShopBuildingArchetype("bldg_tpr_flower_veranda_1f", 6.8f, 7.8f, 1, 3.20f, BuildingAtlasLayers.WALL_DUSTY_PINK_WEATHERED, BuildingAtlasLayers.WIN_OCHRE_SHUTTER_WOOD, false, true, true, false, false, false, SignAtlasLayers.SHOP_FLOWER_COCONUT, KeralaRoofStyle.PITCHED_CLAY_CAP),
        KeralaShopBuildingArchetype("bldg_tpr_vaidyasala_2f", 9.0f, 8.8f, 2, 3.30f, BuildingAtlasLayers.WALL_LATERITE_TERRACOTTA, BuildingAtlasLayers.WIN_OCHRE_SHUTTER_WOOD, false, true, true, true, true, false, SignAtlasLayers.SHOP_AYURVEDA, KeralaRoofStyle.TILED_EAVE_OVERHANG),
        KeralaShopBuildingArchetype("bldg_tpr_canal_coconut_1f", 7.4f, 8.0f, 1, 3.25f, BuildingAtlasLayers.WALL_OCHRE_WEATHERED, BuildingAtlasLayers.WIN_BLUE_GRILLE, false, true, true, false, false, false, SignAtlasLayers.Z5_SIGN_TPR_SRIRAMA_GHAT_FISH, KeralaRoofStyle.PITCHED_CLAY_CAP),

        // Chavakkad (5)
        KeralaShopBuildingArchetype("bldg_cvk_gulf_acp_3f", 11.4f, 9.8f, 3, 3.45f, BuildingAtlasLayers.MODERN_SHOWROOM_CLADDING, BuildingAtlasLayers.WIN_MODERN_TINTED_GLASS, true, true, false, true, true, true, SignAtlasLayers.Z5_SIGN_CVK_COASTAL_BAZAAR, KeralaRoofStyle.FLAT_PARAPET, cantileveredUpper = true),
        KeralaShopBuildingArchetype("bldg_cvk_coastal_jewels_4f", 11.8f, 10.0f, 4, 3.50f, BuildingAtlasLayers.WALL_GULF_STONE_ORNATE, BuildingAtlasLayers.WIN_MODERN_TINTED_GLASS, true, true, false, false, true, true, SignAtlasLayers.SHOP_JEWELLERY, KeralaRoofStyle.STEPPED_PEDIMENT),
        KeralaShopBuildingArchetype("bldg_cvk_seafood_grill_2f", 8.8f, 8.6f, 2, 3.30f, BuildingAtlasLayers.WALL_FADED_BLUE_WEATHERED, BuildingAtlasLayers.WIN_BLUE_GRILLE, false, true, true, true, false, false, SignAtlasLayers.Z5_SIGN_CVK_FISH_MARKET, KeralaRoofStyle.TILED_EAVE_OVERHANG),
        KeralaShopBuildingArchetype("bldg_cvk_tea_bazaar_1f", 6.6f, 7.6f, 1, 3.20f, BuildingAtlasLayers.WALL_DUSTY_PINK_WEATHERED, BuildingAtlasLayers.WIN_BLUE_GRILLE, false, true, true, false, false, false, SignAtlasLayers.SHOP_CHAVAKKAD_SEAFOOD, KeralaRoofStyle.PITCHED_CLAY_CAP),
        KeralaShopBuildingArchetype("bldg_cvk_mosque_textile_3f", 10.6f, 9.4f, 3, 3.40f, BuildingAtlasLayers.WALL_PALE_GREEN_WEATHERED, BuildingAtlasLayers.WIN_CREAM_GRILLE, true, true, true, true, true, true, SignAtlasLayers.SHOP_TEXTILES, KeralaRoofStyle.STEPPED_PEDIMENT),

        // Chalakudy (5)
        KeralaShopBuildingArchetype("bldg_cdk_teak_grand_4f", 12.6f, 10.4f, 4, 3.50f, BuildingAtlasLayers.NH544_SHOWROOM_GLASS_FACADE, BuildingAtlasLayers.WIN_MODERN_TINTED_GLASS, true, true, true, false, true, true, SignAtlasLayers.SHOP_CHALAKUDY_FURNITURE, KeralaRoofStyle.STEPPED_PEDIMENT, cantileveredUpper = true),
        KeralaShopBuildingArchetype("bldg_cdk_highway_barhotel_5f", 13.4f, 11.2f, 5, 3.40f, BuildingAtlasLayers.NH544_HIGHWAY_HOTEL_STUCCO, BuildingAtlasLayers.WIN_MODERN_TINTED_GLASS, true, true, false, true, true, true, SignAtlasLayers.SHOP_TOURIST_LODGE, KeralaRoofStyle.FLAT_PARAPET),
        KeralaShopBuildingArchetype("bldg_cdk_nh544_hardware_2f", 10.2f, 9.4f, 2, 3.45f, BuildingAtlasLayers.WALL_EXPOSED_CONCRETE_GREY, BuildingAtlasLayers.WIN_BLUE_GRILLE, false, true, true, false, true, false, SignAtlasLayers.Z3_SIGN_CHALAKUDY_TIMBER_YARD, KeralaRoofStyle.FLAT_PARAPET),
        KeralaShopBuildingArchetype("bldg_cdk_river_bakery_2f", 8.4f, 8.8f, 2, 3.30f, BuildingAtlasLayers.WALL_DUSTY_PINK_WEATHERED, BuildingAtlasLayers.WIN_CREAM_GRILLE, true, true, true, true, false, false, SignAtlasLayers.SHOP_BAKERY, KeralaRoofStyle.TILED_EAVE_OVERHANG),
        KeralaShopBuildingArchetype("bldg_cdk_granite_plaza_3f", 11.6f, 9.8f, 3, 3.40f, BuildingAtlasLayers.WALL_CREAM_WEATHERED, BuildingAtlasLayers.WIN_MODERN_TINTED_GLASS, true, true, true, true, true, true, SignAtlasLayers.Z3_HOARDING_NH544_FURNITURE_TILES, KeralaRoofStyle.STEPPED_PEDIMENT),

        // Wadakkanchery (5)
        KeralaShopBuildingArchetype("bldg_wky_spice_mandi_2f", 9.6f, 9.0f, 2, 3.35f, BuildingAtlasLayers.WALL_LATERITE_TERRACOTTA, BuildingAtlasLayers.WIN_OCHRE_SHUTTER_WOOD, false, true, true, true, false, false, SignAtlasLayers.SHOP_WKY_HILL_SPICES, KeralaRoofStyle.PITCHED_CLAY_CAP, cantileveredUpper = true),
        KeralaShopBuildingArchetype("bldg_wky_rubber_depot_1f", 8.2f, 8.4f, 1, 3.40f, BuildingAtlasLayers.WALL_EXPOSED_CONCRETE_GREY, BuildingAtlasLayers.WIN_OCHRE_SHUTTER_WOOD, false, false, true, false, false, false, SignAtlasLayers.SHOP_HARDWARE_PAINTS, KeralaRoofStyle.TILED_EAVE_OVERHANG),
        KeralaShopBuildingArchetype("bldg_wky_chayakada_corner_1f", 6.4f, 7.6f, 1, 3.20f, BuildingAtlasLayers.WALL_OCHRE_WEATHERED, BuildingAtlasLayers.WIN_OCHRE_SHUTTER_WOOD, false, true, true, false, false, false, SignAtlasLayers.Z4_SIGN_WKY_THATTUKADA, KeralaRoofStyle.PITCHED_CLAY_CAP),
        KeralaShopBuildingArchetype("bldg_wky_taluk_annex_3f", 11.2f, 9.6f, 3, 3.35f, BuildingAtlasLayers.WALL_PALE_GREEN_WEATHERED, BuildingAtlasLayers.WIN_CREAM_GRILLE, true, true, false, true, true, false, SignAtlasLayers.Z4_SIGN_WKY_BAKERY_COOLBAR, KeralaRoofStyle.FLAT_PARAPET),
        KeralaShopBuildingArchetype("bldg_wky_banana_auction_2f", 9.2f, 8.8f, 2, 3.30f, BuildingAtlasLayers.WALL_CREAM_WEATHERED, BuildingAtlasLayers.WIN_BLUE_GRILLE, false, true, true, false, false, false, SignAtlasLayers.Z4_SIGN_WKY_MILMA_BOOTH, KeralaRoofStyle.TILED_EAVE_OVERHANG),

        // Shoranur (5)
        KeralaShopBuildingArchetype("bldg_srr_rail_bookdepot_2f", 8.6f, 8.6f, 2, 3.30f, BuildingAtlasLayers.WALL_TERRACOTTA_PLASTER, BuildingAtlasLayers.WIN_CREAM_GRILLE, false, true, true, false, false, false, SignAtlasLayers.SHOP_BOOKSTALL_STATIONERY, KeralaRoofStyle.TILED_EAVE_OVERHANG),
        KeralaShopBuildingArchetype("bldg_srr_parcel_lodge_4f", 12.2f, 10.2f, 4, 3.40f, BuildingAtlasLayers.WALL_FADED_BLUE_WEATHERED, BuildingAtlasLayers.WIN_BLUE_GRILLE, true, true, false, true, true, true, SignAtlasLayers.Z4_SIGN_SRR_JUNCTION_LODGE, KeralaRoofStyle.FLAT_PARAPET, cantileveredUpper = true),
        KeralaShopBuildingArchetype("bldg_srr_colonial_cafe_2f", 9.4f, 8.8f, 2, 3.40f, BuildingAtlasLayers.COLONIAL_CREAM_STUCCO_PORTICO, BuildingAtlasLayers.WIN_OCHRE_SHUTTER_WOOD, true, true, true, true, false, false, SignAtlasLayers.SHOP_HOTEL_MEALS, KeralaRoofStyle.PITCHED_CLAY_CAP),
        KeralaShopBuildingArchetype("bldg_srr_granite_pharmacy_3f", 10.2f, 9.2f, 3, 3.35f, BuildingAtlasLayers.WALL_EXPOSED_CONCRETE_GREY, BuildingAtlasLayers.WIN_MODERN_TINTED_GLASS, true, true, true, true, true, false, SignAtlasLayers.SHOP_SHORANUR_RAIL_PARCEL, KeralaRoofStyle.STEPPED_PEDIMENT),
        KeralaShopBuildingArchetype("bldg_srr_commuter_snacks_1f", 6.8f, 7.6f, 1, 3.20f, BuildingAtlasLayers.WALL_CREAM_WEATHERED, BuildingAtlasLayers.WIN_OCHRE_SHUTTER_WOOD, false, true, true, false, false, false, SignAtlasLayers.SIGN_BUS_PARCEL_CARGO, KeralaRoofStyle.TILED_EAVE_OVERHANG),

        // Mannuthy (2) & Ollur (2)
        KeralaShopBuildingArchetype("bldg_mnt_agri_seedmart_2f", 9.2f, 9.0f, 2, 3.35f, BuildingAtlasLayers.WALL_PALE_GREEN_WEATHERED, BuildingAtlasLayers.WIN_CREAM_GRILLE, false, true, true, false, true, false, SignAtlasLayers.SHOP_MANNUTHY_NURSERY, KeralaRoofStyle.TILED_EAVE_OVERHANG),
        KeralaShopBuildingArchetype("bldg_mnt_vet_clinic_3f", 10.8f, 9.6f, 3, 3.40f, BuildingAtlasLayers.WALL_CREAM_WEATHERED, BuildingAtlasLayers.WIN_MODERN_TINTED_GLASS, true, true, false, true, true, true, SignAtlasLayers.Z2_SIGN_MANNUTHY_HOSPITAL, KeralaRoofStyle.FLAT_PARAPET, cantileveredUpper = true),
        KeralaShopBuildingArchetype("bldg_olr_church_gold_2f", 8.8f, 8.6f, 2, 3.35f, BuildingAtlasLayers.WALL_TERRACOTTA_PLASTER, BuildingAtlasLayers.WIN_CREAM_GRILLE, true, true, true, true, false, false, SignAtlasLayers.Z3_SIGN_OLLUR_CHURCH_TOWN, KeralaRoofStyle.STEPPED_PEDIMENT),
        KeralaShopBuildingArchetype("bldg_olr_plumcake_bakery_3f", 10.2f, 9.4f, 3, 3.35f, BuildingAtlasLayers.WALL_DUSTY_PINK_WEATHERED, BuildingAtlasLayers.WIN_OCHRE_SHUTTER_WOOD, true, true, true, true, true, true, SignAtlasLayers.Z3_SIGN_OLLUR_BAKERY, KeralaRoofStyle.TILED_EAVE_OVERHANG, cantileveredUpper = true)
    )

    private val newStreetShops = listOf(
        streetShop("bldg_tcr_letterpress", 6.7f, 10.2f, 2, BuildingAtlasLayers.WALL_OCHRE_WEATHERED, SignAtlasLayers.SHOP_BOOKSTALL_STATIONERY, KeralaRoofStyle.STEPPED_PEDIMENT),
        streetShop("bldg_tpr_flower_veranda", 6.2f, 8.8f, 1, BuildingAtlasLayers.WALL_LATERITE_TERRACOTTA, SignAtlasLayers.Z5_SIGN_GVR_PRASADAM_FLOWERS, KeralaRoofStyle.PITCHED_CLAY_CAP),
        streetShop("bldg_cvk_ice_depot", 12.4f, 12.0f, 1, BuildingAtlasLayers.WALL_FADED_BLUE_WEATHERED, SignAtlasLayers.Z5_SIGN_CVK_FISH_MARKET, KeralaRoofStyle.FLAT_PARAPET),
        streetShop("bldg_cdk_joinery_workshop", 12.8f, 13.5f, 1, BuildingAtlasLayers.WALL_EXPOSED_CONCRETE_GREY, SignAtlasLayers.Z3_SIGN_CHALAKUDY_TIMBER_YARD, KeralaRoofStyle.TILED_EAVE_OVERHANG),
        streetShop("bldg_wky_laterite_store", 8.2f, 13.3f, 1, BuildingAtlasLayers.WALL_LATERITE_TERRACOTTA, SignAtlasLayers.SHOP_WKY_HILL_SPICES, KeralaRoofStyle.PITCHED_CLAY_CAP),
        streetShop("bldg_srr_rail_parcels", 10.6f, 13.0f, 1, BuildingAtlasLayers.COLONIAL_CREAM_STUCCO_PORTICO, SignAtlasLayers.SHOP_SHORANUR_RAIL_PARCEL, KeralaRoofStyle.TILED_EAVE_OVERHANG),
        streetShop("bldg_mnt_nursery_veranda", 12.5f, 11.0f, 1, BuildingAtlasLayers.WALL_PALE_GREEN_WEATHERED, SignAtlasLayers.SHOP_MANNUTHY_NURSERY, KeralaRoofStyle.TILED_EAVE_OVERHANG),
        streetShop("bldg_mnt_milk_depot", 5.5f, 8.3f, 1, BuildingAtlasLayers.WALL_CREAM_WEATHERED, SignAtlasLayers.SHOP_MILMA_BOOTH, KeralaRoofStyle.PITCHED_CLAY_CAP),
        streetShop("bldg_mnt_tyre_workshop", 10.5f, 13.0f, 1, BuildingAtlasLayers.WALL_EXPOSED_CONCRETE_GREY, SignAtlasLayers.Z2_SIGN_MANNUTHY_TYRES, KeralaRoofStyle.FLAT_PARAPET),
        streetShop("bldg_mnt_herbal_store", 7.4f, 9.0f, 2, BuildingAtlasLayers.WALL_OCHRE_WEATHERED, SignAtlasLayers.SHOP_AYURVEDA, KeralaRoofStyle.STEPPED_PEDIMENT),
        streetShop("bldg_olr_tile_works", 12.6f, 12.8f, 1, BuildingAtlasLayers.WALL_TERRACOTTA_PLASTER, SignAtlasLayers.SHOP_HARDWARE_PAINTS, KeralaRoofStyle.PITCHED_CLAY_CAP),
        streetShop("bldg_olr_carpentry_shed", 11.7f, 13.9f, 1, BuildingAtlasLayers.WALL_EXPOSED_CONCRETE_GREY, SignAtlasLayers.SHOP_OLLUR_TIMBER_SAW, KeralaRoofStyle.TILED_EAVE_OVERHANG),
        streetShop("bldg_olr_corner_tea", 5.8f, 8.1f, 1, BuildingAtlasLayers.WALL_OCHRE_WEATHERED, SignAtlasLayers.SHOP_TEA_CHAYAKADA, KeralaRoofStyle.TILED_EAVE_OVERHANG),
        streetShop("bldg_olr_stucco_tailor", 7.6f, 10.4f, 2, BuildingAtlasLayers.WALL_CREAM_WEATHERED, SignAtlasLayers.SHOP_TEXTILES, KeralaRoofStyle.STEPPED_PEDIMENT)
    )

    private fun streetShop(
        id: String, width: Float, depth: Float, storeys: Int, wall: Int, sign: Int, roof: KeralaRoofStyle
    ) = KeralaShopBuildingArchetype(
        id, width, depth, storeys, if (width >= 10f) 3.85f else 3.45f, wall, BuildingAtlasLayers.WIN_OCHRE_SHUTTER_WOOD,
        isGlassShowroom = false, isShutterOpen = true, hasAwning = roof != KeralaRoofStyle.PITCHED_CLAY_CAP,
        hasBalcony = false, hasSolarHeater = false, hasRooftopSignFrame = false, defaultSignLayer = sign, roofStyle = roof
    )

    internal val streetArchetypes = KeralaTownStreet.entries.associateWith { street ->
        (COMMERCIAL_ARCHETYPES + newStreetShops).filter { it.id.startsWith(street.modelPrefix) }.map { arch ->
            arch.copy(
                widthM = if (street == KeralaTownStreet.SHORANUR) arch.widthM * 0.88f else arch.widthM,
                depthM = if (street == KeralaTownStreet.SHORANUR) arch.depthM.coerceAtMost(5.8f) else arch.depthM,
                storeys = arch.storeys.coerceAtMost(if (street == KeralaTownStreet.THRISSUR) 4 else 3),
                floorHeightM = arch.floorHeightM.coerceAtLeast(3.45f),
                hasRooftopSignFrame = street == KeralaTownStreet.THRISSUR &&
                    (arch.defaultSignLayer == SignAtlasLayers.Z1_HOARDING_SWARAJ_SILKS ||
                        arch.defaultSignLayer == SignAtlasLayers.Z1_HOARDING_SWARAJ_GOLD),
                streetFrontage = true
            )
        }
    }

    internal val allCommercialArchetypes: List<KeralaShopBuildingArchetype> =
        (COMMERCIAL_ARCHETYPES + streetArchetypes.values.flatten()).associateBy { it.id }.values.toList()

    fun buildAllBuildingModels(): Map<String, SceneryModelAsset> {
        val out = LinkedHashMap<String, SceneryModelAsset>(112)

        for ((idx, arch) in allCommercialArchetypes.withIndex()) {
            out[arch.id] = buildCommercialBuilding(arch, idx)
        }
        out[MODEL_CINEMA_THEATRE] = buildCinemaTheatre()
        out[MODEL_KERALA_TEMPLE] = buildKeralaTemple()
        out[MODEL_KERALA_CHURCH] = buildKeralaChurch()
        out[MODEL_KERALA_MOSQUE] = buildKeralaMosque()
        out[MODEL_HOMESTEAD_V0] = buildTraditionalHomestead(0)
        out[MODEL_HOMESTEAD_V1] = buildTraditionalHomestead(1)
        out[MODEL_HOMESTEAD_V2] = buildTraditionalHomestead(2)
        out[MODEL_HOMESTEAD_V3] = buildTraditionalHomestead(3)
        out[MODEL_RURAL_PETTY_SHOP] = buildRuralPettyShop()
        out[MODEL_RURAL_TEA_SHED] = buildRuralTeaShed()

        out[MODEL_COLONIAL_2F_ARCHED] = buildColonialArchedBuilding()
        out[MODEL_GULF_HOUSE_V0] = buildGulfVilla(0)
        out[MODEL_GULF_HOUSE_V1] = buildGulfVilla(1)
        out[MODEL_THATTUKADA_STALL] = buildThattukadaStall()
        out[MODEL_MILMA_BOOTH] = buildMilmaBooth()
        out[MODEL_LOTTERY_FISH_STALL] = buildLotteryFishStall()
        out[MODEL_LOCAL_PETROL_BUNK] = buildLocalPetrolBunk()
        out[MODEL_MARKET_HALL] = buildMarketHall()
        out[MODEL_HOSPITAL_COMPLEX] = buildHospitalComplex()
        out[MODEL_KERALA_SCHOOL] = buildKeralaSchool()
        out[MODEL_CLOCK_TOWER] = buildClockTower()
        out[MODEL_PLANT_NURSERY_SHED] = buildPlantNurseryShed()
        out[MODEL_TYRE_RETREAD_SHOP] = buildTyreRetreadShop()
        out[MODEL_TIMBER_SAWMILL] = buildTimberSawmill()
        out[MODEL_BUS_BOOKING_AGENCY] = buildBusBookingAgency()
        out[MODEL_HARBOUR_BOATHOUSE] = buildHarbourBoathouse()
        for (id in listOf("bldg_mall", "bldg_food_court", "bldg_lookout", "bldg_tea_house")) {
            out[id] = buildGhatFrontage(id)
        }

        return out
    }

    private fun buildCommercialBuilding(arch: KeralaShopBuildingArchetype, seedIdx: Int): SceneryModelAsset {
        val lod0 = buildCommercialLod(arch, seedIdx, detailed = true)
        val lod1 = buildCommercialLod(arch, seedIdx, detailed = false)
        return SceneryModelAsset(
            id = arch.id,
            atlasGroup = SceneryAtlasGroup.BUILDINGS_AND_PROPS,
            halfX = arch.widthM * 0.5f,
            halfZ = arch.depthM * 0.5f + if (arch.streetFrontage) arch.frontageProjectionM else 0.65f,
            heightY = arch.totalHeightM + 2.8f,
            lod0 = lod0,
            lod1 = lod1,
            lod2 = lod1,
            lod0MaxDist = if (arch.streetFrontage) 44f else 62f,
            lod1MaxDist = 152f,
            lod2MaxDist = 400f,
            maxDrawDist = 540f
        )
    }

    private fun buildCommercialLod(arch: KeralaShopBuildingArchetype, seedIdx: Int, detailed: Boolean): SceneryMeshLod {
        val rng = DeterministicRng((seedIdx + 1).toLong() * 55921L)
        val mb = SceneryMeshBuilder(initialVerts = if (detailed) 760 else 170, initialTris = if (detailed) 680 else 150)

        val hw = arch.widthM * 0.5f
        val hd = arch.depthM * 0.5f
        // Town shops share party walls, so trim and roofing stay inside the plot width.
        val trim = if (arch.streetFrontage) 0f else 1f
        val fh = arch.floorHeightM
        val wallH = arch.storeys * fh

        val wallMat = SceneryMatFlags.packMat(arch.wallLayer, SceneryMatFlags.ROUGH_RELIEF)
        val winMat = SceneryMatFlags.packMat(arch.windowLayer, SceneryMatFlags.GLOSSY_METAL)
        val concreteMat = SceneryMatFlags.packMat(BuildingAtlasLayers.WALL_EXPOSED_CONCRETE_GREY, SceneryMatFlags.ROUGH_RELIEF)
        val roofMat = SceneryMatFlags.packMat(BuildingAtlasLayers.ROOF_FLAT_TARRED_CONCRETE, SceneryMatFlags.ROUGH_RELIEF)
        val clayTileMat = SceneryMatFlags.packMat(BuildingAtlasLayers.ROOF_MANGALORE_CLAY_TILE, SceneryMatFlags.ROUGH_RELIEF)
        val tileStepMat = SceneryMatFlags.packMat(BuildingAtlasLayers.SHOPFRONT_TILED_ENTRANCE, SceneryMatFlags.OPAQUE_MATTE)
        val awningMat = if (arch.streetFrontage && arch.roofStyle == KeralaRoofStyle.TILED_EAVE_OVERHANG) {
            clayTileMat
        } else {
            SceneryMatFlags.packMat(BuildingAtlasLayers.AWNING_CORRUGATED_BLUE_RUST, SceneryMatFlags.ROUGH_RELIEF)
        }
        val ironMat = SceneryMatFlags.packMat(BuildingAtlasLayers.METAL_RUSTED_IRON_POLE, SceneryMatFlags.GLOSSY_METAL)
        val tankBlackMat = SceneryMatFlags.packMat(BuildingAtlasLayers.TANK_SINTEX_BLACK_RIBBED, SceneryMatFlags.GLOSSY_METAL)
        val tankWhiteMat = SceneryMatFlags.packMat(BuildingAtlasLayers.TANK_SINTEX_WHITE_SOLAR, SceneryMatFlags.GLOSSY_METAL)
        val shopFrontLayer = when {
            arch.isGlassShowroom -> BuildingAtlasLayers.SHOPFRONT_GLASS_SHOWROOM
            arch.isShutterOpen -> BuildingAtlasLayers.SHUTTER_SHOP_OPEN_INTERIOR
            else -> BuildingAtlasLayers.SHUTTER_CORRUGATED_CLOSED
        }
        val shopFrontMat = SceneryMatFlags.packMat(shopFrontLayer, SceneryMatFlags.GLOSSY_METAL)

        // 1. Stepped tiled plinth & concrete apron (deeply grounded to y=-0.45m so zero floating)
        mb.addTexturedBox(
            -hw - 0.18f * trim, -0.45f, -hd - 0.92f,
            hw + 0.18f * trim, 0.22f, hd + 0.12f,
            matFront = tileStepMat, matBack = concreteMat, matLeft = tileStepMat, matRight = tileStepMat, matTop = tileStepMat,
            uScaleFront = arch.widthM * 0.45f, vScaleFront = 0.5f,
            uScaleSide = arch.depthM * 0.45f, vScaleSide = 0.5f,
            uScaleTop = arch.widthM * 0.45f, vScaleTop = arch.depthM * 0.45f
        )
        mb.addTexturedBox(
            -hw - 0.08f * trim, 0.22f, -hd - 0.52f,
            hw + 0.08f * trim, 0.36f, hd + 0.06f,
            matFront = concreteMat, matBack = concreteMat, matLeft = concreteMat, matRight = concreteMat, matTop = tileStepMat,
            uScaleFront = arch.widthM * 0.4f, vScaleFront = 0.3f
        )

        // 2. Ground floor full 4-sided shell (recessed front shopfront behind projecting RCC columns)
        val shopBays = (arch.widthM / 3.25f).toInt().coerceIn(2, 4)
        val gfFrontZ = -hd + when {
            arch.streetFrontage && arch.isGlassShowroom -> 0.16f
            arch.streetFrontage -> 0.62f
            detailed -> 0.28f
            else -> 0f
        }
        mb.addTexturedBox(
            -hw, 0.36f, gfFrontZ,
            hw, fh, hd,
            matFront = shopFrontMat,
            matBack = wallMat,
            matLeft = wallMat,
            matRight = wallMat,
            matTop = roofMat,
            uScaleFront = shopBays.toFloat(), vScaleFront = 1.0f,
            uScaleSide = arch.depthM * 0.28f, vScaleSide = 1.0f,
            aoBottom = 0.64f, aoTop = 0.94f
        )

        if (detailed || arch.streetFrontage) {
            // Protruding 3D ground-floor RCC columns & fascia header beam forming a real shop veranda recess
            if (detailed) for (b in 0..shopBays) {
                val colHalf = when {
                    b == 0 || b == shopBays -> 0.24f
                    arch.isGlassShowroom -> 0.065f
                    arch.streetFrontage && arch.roofStyle == KeralaRoofStyle.PITCHED_CLAY_CAP -> 0.12f
                    else -> 0.18f
                }
                val px = (-hw + (b.toFloat() / shopBays.toFloat()) * arch.widthM)
                    .let { if (arch.streetFrontage) it.coerceIn(-hw + colHalf + 0.025f, hw - colHalf - 0.025f) else it }
                mb.addTexturedBox(
                    px - colHalf, 0.36f, -hd - 0.18f,
                    px + colHalf, fh, gfFrontZ + 0.04f,
                    matFront = wallMat, matBack = wallMat, matLeft = wallMat, matRight = wallMat, matTop = concreteMat,
                    uScaleFront = 0.30f, vScaleFront = 1.0f,
                    aoBottom = 0.68f, aoTop = 0.95f
                )
            }
        }
        // Keep the fascia backing in every LOD so the separate sign stays attached.
        mb.addTexturedBox(
            -hw - 0.14f * trim, fh - 0.84f, -hd - 0.22f,
            hw + 0.14f * trim, fh - 0.04f, gfFrontZ + 0.05f,
            matFront = wallMat, matBack = concreteMat, matLeft = wallMat, matRight = wallMat, matTop = concreteMat,
            uScaleFront = arch.widthM * 0.3f, vScaleFront = 0.3f
        )

        if (arch.streetFrontage && detailed) {
            // A rear service entrance and narrow side ventilation windows below the upper flats.
            val doorX = if (arch.widthM >= 9f) hw * 0.52f else -hw * 0.40f
            mb.addTexturedBox(doorX - 0.64f, 0.22f, hd - 0.02f, doorX + 0.64f, 2.56f, hd + 0.08f, shopFrontMat)
            mb.addTexturedBox(doorX - 0.83f, 2.52f, hd - 0.02f, doorX + 0.83f, 2.66f, hd + 0.34f, concreteMat)
            for (side in listOf(-1f, 1f)) {
                val x = side * (hw - 0.23f)
                val ventZ = hd * if (side > 0f) 0.46f else 0.20f
                mb.addTexturedBox(x - 0.06f, 1.52f, ventZ - 0.72f, x + 0.06f, 2.58f, ventZ + 0.72f, winMat)
                mb.addTexturedBox(x - 0.22f, 2.56f, ventZ - 0.86f, x + 0.22f, 2.67f, ventZ + 0.86f, concreteMat)
                val pipeZ = hd - 0.35f
                mb.addTexturedBox(x - 0.10f, 0.22f, pipeZ - 0.055f, x + 0.10f, wallH + 0.10f, pipeZ + 0.055f, ironMat)
            }
        }

        // 3. Upper storeys (2nd to 5th floor) — slight cantilever on selected archetypes for varied Kerala silhouette
        val upperH = (arch.storeys - 1) * fh
        val upperFrontZ = arch.upperFrontZ
        val winCols = (arch.widthM / 2.55f).toInt().coerceIn(2, 5)
        val sideWinCols = (arch.depthM / 3.15f).toInt().coerceIn(2, 3)

        if (upperH > 0.5f) {
            mb.addTexturedBox(
                -hw, fh, upperFrontZ,
                hw, wallH, hd,
                matFront = winMat,
                matBack = winMat,
                matLeft = winMat,
                matRight = winMat,
                matTop = roofMat,
                uScaleFront = winCols.toFloat(), vScaleFront = (arch.storeys - 1).toFloat(),
                uScaleSide = sideWinCols.toFloat(), vScaleSide = (arch.storeys - 1).toFloat(),
                uScaleTop = 2.0f, vScaleTop = 2.0f,
                aoBottom = 0.76f, aoTop = 0.98f
            )

            // 3D vertical corner pilasters & rainwater PVC drain pipes down both front/back corners
            if (detailed) {
                for (cx in listOf(-hw + 0.16f * (1f - trim), hw - 0.16f * (1f - trim))) {
                    val x0 = if (cx < 0f) cx - 0.12f else cx - 0.18f
                    val x1 = if (cx < 0f) cx + 0.18f else cx + 0.12f
                    mb.addTexturedBox(
                        x0, fh, upperFrontZ - 0.12f,
                        x1, wallH - 0.04f, upperFrontZ + 0.14f,
                        matFront = wallMat, matBack = wallMat, matLeft = wallMat, matRight = wallMat, matTop = concreteMat,
                        uScaleFront = 0.25f, vScaleFront = (arch.storeys - 1).toFloat()
                    )
                }
                // Vertical dark-grey PVC rainwater drainpipe along right corner
                mb.addCurvedTube(
                    floatArrayOf(hw + 0.08f * trim - 0.08f * (1f - trim), hw + 0.08f * trim - 0.08f * (1f - trim)),
                    floatArrayOf(0.20f, wallH + 0.12f),
                    floatArrayOf(upperFrontZ + 0.35f, upperFrontZ + 0.35f),
                    floatArrayOf(0.065f, 0.065f),
                    sides = 6, packedMat = concreteMat, windMax = 0f, capTop = true
                )
            }
        }

        // Exposed RCC floor slab bands, 3D protruding concrete chajjas (sunshades), window sills, balconies & AC units
        for (floor in 1 until arch.storeys) {
            val slabY = floor * fh
            mb.addTexturedBox(
                -hw - 0.14f * trim, slabY - 0.14f, upperFrontZ - 0.18f,
                hw + 0.14f * trim, slabY + 0.08f, hd + 0.12f,
                matFront = concreteMat, matBack = concreteMat, matLeft = concreteMat, matRight = concreteMat, matTop = concreteMat,
                uScaleFront = 3.0f, vScaleFront = 0.25f
            )

            if (detailed) {
                // Protruding 3D concrete chajjas (sunshades) & window sills over EVERY front window bay!
                val bayW = arch.widthM / winCols.toFloat()
                val chajjaY = slabY + fh * 0.72f
                val sillY = slabY + fh * 0.20f
                for (w in 0 until winCols) {
                    val wx0 = -hw + w * bayW + 0.22f
                    val wx1 = -hw + (w + 1) * bayW - 0.22f
                    // Sloped/beveled concrete chajja hood casting crisp shadow over window
                    mb.addTexturedBox(
                        wx0, chajjaY, upperFrontZ - 0.48f,
                        wx1, chajjaY + 0.13f, upperFrontZ + 0.02f,
                        matFront = concreteMat, matBack = concreteMat, matLeft = concreteMat, matRight = concreteMat, matTop = concreteMat,
                        aoBottom = 0.62f, aoTop = 0.94f
                    )
                    // Projecting lower window sill ledge
                    mb.addTexturedBox(
                        wx0 + 0.06f, sillY - 0.08f, upperFrontZ - 0.20f,
                        wx1 - 0.06f, sillY + 0.03f, upperFrontZ + 0.02f,
                        matFront = concreteMat, matBack = concreteMat, matLeft = concreteMat, matRight = concreteMat, matTop = concreteMat
                    )
                }

                // Side-wall 3D chajjas so buildings look genuinely detailed when passed at oblique angles
                val sideBayD = (hd - upperFrontZ) / sideWinCols.toFloat()
                if (!arch.streetFrontage) for (sw in 0 until sideWinCols) {
                    val wz0 = upperFrontZ + sw * sideBayD + 0.35f
                    val wz1 = upperFrontZ + (sw + 1) * sideBayD - 0.35f
                    mb.addTexturedBox(-hw - 0.40f, chajjaY, wz0, -hw + 0.02f, chajjaY + 0.12f, wz1, concreteMat)
                    mb.addTexturedBox(hw - 0.02f, chajjaY, wz0, hw + 0.40f, chajjaY + 0.12f, wz1, concreteMat)
                }
                if (arch.streetFrontage) {
                    for (bay in 0 until winCols) {
                        val wx0 = -hw + bay * bayW + 0.28f
                        val wx1 = -hw + (bay + 1) * bayW - 0.28f
                        mb.addTexturedBox(wx0, chajjaY, hd - 0.02f, wx1, chajjaY + 0.12f, hd + 0.33f, concreteMat)
                        mb.addTexturedBox(wx0, sillY - 0.07f, hd - 0.02f, wx1, sillY + 0.03f, hd + 0.17f, concreteMat)
                    }
                }

                if (arch.hasBalcony) {
                    val balW = (arch.widthM * 0.42f).coerceAtMost(5.2f)
                    val balX0 = if ((floor + seedIdx) % 2 == 1) -hw + 0.45f else hw - 0.45f - balW
                    val balX1 = balX0 + balW
                    mb.addTexturedBox(
                        balX0, slabY - 0.10f, upperFrontZ - 1.12f,
                        balX1, slabY + 0.08f, upperFrontZ,
                        matFront = concreteMat, matBack = concreteMat, matLeft = concreteMat, matRight = concreteMat, matTop = tileStepMat
                    )
                    mb.addTexturedBox(
                        balX0, slabY + 0.08f, upperFrontZ - 1.12f,
                        balX1, slabY + 0.72f, upperFrontZ - 0.98f,
                        matFront = wallMat, matBack = wallMat, matLeft = wallMat, matRight = wallMat, matTop = concreteMat,
                        uScaleFront = (balW / 2.8f).coerceAtLeast(1f), vScaleFront = 0.25f
                    )
                    mb.addTexturedBox(
                        balX0, slabY + 0.96f, upperFrontZ - 1.09f,
                        balX1, slabY + 1.03f, upperFrontZ - 1.01f,
                        matFront = ironMat
                    )
                    mb.addTexturedBox(balX0, slabY + 0.08f, upperFrontZ - 1.12f, balX0 + 0.12f, slabY + 0.72f, upperFrontZ, wallMat)
                    mb.addTexturedBox(balX1 - 0.12f, slabY + 0.08f, upperFrontZ - 1.12f, balX1, slabY + 0.72f, upperFrontZ, wallMat)

                    if (floor >= 2 && rng.chance(0.50f)) {
                        val clothMat = SceneryMatFlags.packMat(BuildingAtlasLayers.GOODS_FLOWER_GARLANDS_UMBRELLA, SceneryMatFlags.OPAQUE_MATTE)
                        mb.addTexturedBox(balX0 + 0.55f, slabY + 0.75f, upperFrontZ - 0.94f, balX0 + 1.25f, slabY + 1.40f, upperFrontZ - 0.89f, clothMat)
                        mb.addTexturedBox(balX0 + 1.48f, slabY + 0.80f, upperFrontZ - 0.94f, balX0 + 2.08f, slabY + 1.36f, upperFrontZ - 0.89f, wallMat)
                    }
                }

                // Split AC outdoor condenser box mounted beside window
                if (rng.chance(0.75f)) {
                    val acX = if ((floor + seedIdx) % 2 == 0) hw - 1.05f else -hw + 1.05f
                    mb.addTexturedBox(
                        acX - 0.42f, slabY + 0.34f, upperFrontZ - 0.40f,
                        acX + 0.42f, slabY + 0.92f, upperFrontZ,
                        matFront = tankWhiteMat, matBack = concreteMat, matLeft = tankWhiteMat, matRight = tankWhiteMat, matTop = concreteMat
                    )
                }
            }
        }

        // 4. Front corrugated shop awning / monsoon sunshade (angled downward toward road, below fascia sign)
        if (arch.hasAwning) {
            val awYTop = fh - 0.98f
            val awYBot = fh - 1.24f
            val awFrontZ = -hd - if (arch.streetFrontage) 1.38f else 1.48f
            val awX = hw + 0.1f * trim - 0.08f * (1f - trim)
            val sheetThickness = 0.045f
            mb.addQuad(
                -awX, awYBot, awFrontZ, 0f, 1f, 0.78f, 0f,
                awX, awYBot, awFrontZ, arch.widthM * 0.5f, 1f, 0.78f, 0f,
                awX, awYTop, -hd, arch.widthM * 0.5f, 0f, 0.95f, 0f,
                -awX, awYTop, -hd, 0f, 0f, 0.95f, 0f,
                0f, 0.92f, -0.38f, awningMat
            )
            mb.addQuad(
                awX, awYBot - sheetThickness, awFrontZ, arch.widthM * 0.5f, 1f, 0.55f, 0f,
                -awX, awYBot - sheetThickness, awFrontZ, 0f, 1f, 0.55f, 0f,
                -awX, awYTop - sheetThickness, -hd, 0f, 0f, 0.60f, 0f,
                awX, awYTop - sheetThickness, -hd, arch.widthM * 0.5f, 0f, 0.60f, 0f,
                0f, -0.92f, 0.38f, awningMat
            )
            if (arch.streetFrontage) {
                mb.addTexturedBox(-awX, awYBot - sheetThickness, awFrontZ - 0.012f,
                    awX, awYBot + 0.016f, awFrontZ + 0.055f, ironMat)
            }
            if (detailed) {
                for (px in listOf(-hw + 0.35f, hw - 0.35f)) {
                    mb.addTexturedBox(px - 0.045f, 0.36f, awFrontZ + 0.10f, px + 0.045f, awYBot, awFrontZ + 0.19f, ironMat)
                }
            }
        }

        // 5. Varied Roof Profiles (breaks skyline monotony completely!)
        val paraH = 1.05f
        val pt = 0.24f
        val paraBaseY = wallH + 0.02f
        when (arch.roofStyle) {
            KeralaRoofStyle.PITCHED_CLAY_CAP -> {
                addPyramidalRoof(mb, 0f, wallH - 0.12f, (upperFrontZ + hd) * 0.5f, hw + 0.72f * trim, (hd - upperFrontZ) * 0.5f + 0.72f, 2.25f, clayTileMat)
            }
            KeralaRoofStyle.TILED_EAVE_OVERHANG -> {
                val paraU = (arch.widthM / 3.2f).coerceAtLeast(1f)
                val paraSideU = (arch.depthM / 3.2f).coerceAtLeast(1f)
                // Flat terrace parapet + iconic Kerala sloped Mangalore clay-tile decorative front eave skirt
                mb.addTexturedBox(-hw - 0.08f * trim, paraBaseY, upperFrontZ - 0.08f, hw + 0.08f * trim, wallH + paraH, upperFrontZ + pt, wallMat, uScaleFront = paraU, vScaleFront = 0.35f)
                mb.addTexturedBox(-hw - 0.08f * trim, paraBaseY, hd - pt, hw + 0.08f * trim, wallH + paraH, hd + 0.08f, wallMat, uScaleFront = paraU, vScaleFront = 0.35f)
                mb.addTexturedBox(-hw - 0.08f * trim, paraBaseY, upperFrontZ + pt + 0.01f, -hw + pt, wallH + paraH, hd - pt - 0.01f, wallMat, uScaleSide = paraSideU, vScaleSide = 0.35f)
                mb.addTexturedBox(hw - pt, paraBaseY, upperFrontZ + pt + 0.01f, hw + 0.08f * trim, wallH + paraH, hd - pt - 0.01f, wallMat, uScaleSide = paraSideU, vScaleSide = 0.35f)
                mb.addQuad(
                    -hw - 0.55f * trim, wallH + 0.12f, upperFrontZ - 0.95f, 0f, 1.4f, 0.80f, 0f,
                    hw + 0.55f * trim, wallH + 0.12f, upperFrontZ - 0.95f, arch.widthM * 0.45f, 1.4f, 0.80f, 0f,
                    hw + 0.30f * trim, wallH + paraH + 0.25f, upperFrontZ + 0.15f, arch.widthM * 0.45f, 0f, 0.98f, 0f,
                    -hw - 0.30f * trim, wallH + paraH + 0.25f, upperFrontZ + 0.15f, 0f, 0f, 0.98f, 0f,
                    0f, 0.72f, -0.69f, clayTileMat
                )
            }
            KeralaRoofStyle.STEPPED_PEDIMENT -> {
                val paraU = (arch.widthM / 3.2f).coerceAtLeast(1f)
                val paraSideU = (arch.depthM / 3.2f).coerceAtLeast(1f)
                mb.addTexturedBox(-hw - 0.08f * trim, paraBaseY, upperFrontZ - 0.08f, hw + 0.08f * trim, wallH + paraH, upperFrontZ + pt, wallMat, uScaleFront = paraU, vScaleFront = 0.35f)
                mb.addTexturedBox(-hw * 0.48f, wallH + paraH + 0.02f, upperFrontZ - 0.10f, hw * 0.48f, wallH + paraH + 0.92f, upperFrontZ + pt + 0.04f, wallMat, uScaleFront = (paraU * 0.5f).coerceAtLeast(1f), vScaleFront = 0.32f)
                mb.addTexturedBox(-hw - 0.14f * trim, wallH + paraH - 0.08f, upperFrontZ - 0.16f, hw + 0.14f * trim, wallH + paraH + 0.08f, upperFrontZ + pt + 0.08f, concreteMat, uScaleFront = paraU, vScaleFront = 0.15f)
                mb.addTexturedBox(-hw - 0.08f * trim, paraBaseY, hd - pt, hw + 0.08f * trim, wallH + paraH, hd + 0.08f, wallMat, uScaleFront = paraU, vScaleFront = 0.35f)
                mb.addTexturedBox(-hw - 0.08f * trim, paraBaseY, upperFrontZ + pt + 0.01f, -hw + pt, wallH + paraH, hd - pt - 0.01f, wallMat, uScaleSide = paraSideU, vScaleSide = 0.35f)
                mb.addTexturedBox(hw - pt, paraBaseY, upperFrontZ + pt + 0.01f, hw + 0.08f * trim, wallH + paraH, hd - pt - 0.01f, wallMat, uScaleSide = paraSideU, vScaleSide = 0.35f)
            }
            KeralaRoofStyle.FLAT_PARAPET -> {
                val paraU = (arch.widthM / 3.2f).coerceAtLeast(1f)
                val paraSideU = (arch.depthM / 3.2f).coerceAtLeast(1f)
                mb.addTexturedBox(-hw - 0.08f * trim, paraBaseY, upperFrontZ - 0.08f, hw + 0.08f * trim, wallH + paraH, upperFrontZ + pt, wallMat, uScaleFront = paraU, vScaleFront = 0.35f)
                mb.addTexturedBox(-hw - 0.08f * trim, paraBaseY, hd - pt, hw + 0.08f * trim, wallH + paraH, hd + 0.08f, wallMat, uScaleFront = paraU, vScaleFront = 0.35f)
                mb.addTexturedBox(-hw - 0.08f * trim, paraBaseY, upperFrontZ + pt + 0.01f, -hw + pt, wallH + paraH, hd - pt - 0.01f, wallMat, uScaleSide = paraSideU, vScaleSide = 0.35f)
                mb.addTexturedBox(hw - pt, paraBaseY, upperFrontZ + pt + 0.01f, hw + 0.08f * trim, wallH + paraH, hd - pt - 0.01f, wallMat, uScaleSide = paraSideU, vScaleSide = 0.35f)
            }
        }

        // 6. Authentic Kerala Rooftop Clutter on flat-terrace buildings
        if (detailed && arch.roofStyle != KeralaRoofStyle.PITCHED_CLAY_CAP) {
            val hrW = 2.6f
            val hrD = 3.2f
            val hrX = if (seedIdx % 2 == 0) -hw + 1.8f else hw - 1.8f
            mb.addTexturedBox(
                hrX - hrW * 0.5f, paraBaseY, hd - hrD - 0.6f,
                hrX + hrW * 0.5f, wallH + 2.45f, hd - 0.6f,
                matFront = wallMat, matBack = wallMat, matLeft = wallMat, matRight = wallMat, matTop = roofMat
            )

            // Black ribbed Sintex 1000L water tank
            val tX = hrX
            val tZ = hd - hrD * 0.5f - 0.6f
            val tBaseY = wallH + 2.45f
            mb.addCurvedTube(
                floatArrayOf(tX, tX), floatArrayOf(tBaseY, tBaseY + 1.35f), floatArrayOf(tZ, tZ),
                floatArrayOf(0.58f, 0.56f), sides = 8, packedMat = tankBlackMat, windMax = 0f, capTop = true
            )
            if (arch.storeys >= 3) {
                val secondTankX = if (arch.streetFrontage) (tX + 1.35f).coerceAtMost(hw - 0.55f) else tX + 1.35f
                mb.addCurvedTube(
                    floatArrayOf(secondTankX, secondTankX), floatArrayOf(wallH, wallH + 1.25f), floatArrayOf(tZ - 1.6f, tZ - 1.6f),
                    floatArrayOf(0.52f, 0.50f), sides = 8, packedMat = tankWhiteMat, windMax = 0f, capTop = true
                )
            }

            if (arch.hasSolarHeater) {
                val sx = -hrX * 0.55f
                val sz = 0.4f
                mb.addTexturedBox(sx - 1.15f, wallH + 0.1f, sz - 0.8f, sx + 1.15f, wallH + 0.95f, sz + 0.7f, tankWhiteMat)
                mb.addCurvedTube(
                    floatArrayOf(sx - 1.1f, sx + 1.1f), floatArrayOf(wallH + 1.15f, wallH + 1.15f), floatArrayOf(sz + 0.55f, sz + 0.55f),
                    floatArrayOf(0.28f, 0.28f), sides = 7, packedMat = tankWhiteMat, windMax = 0f, capTop = true
                )
            }

            // DTH satellite dish
            val dx = if (hrX < 0f) hw - 0.75f else -hw + 0.75f
            val dz = upperFrontZ + 0.85f
            mb.addTexturedBox(dx - 0.04f, wallH, dz - 0.04f, dx + 0.04f, wallH + 1.35f, dz + 0.04f, ironMat)
            mb.addEllipsoid(dx, wallH + 1.48f, dz - 0.12f, 0.42f, 0.42f, 0.10f, tankWhiteMat, stacks = 3, slices = 6)

        }
        if (arch.hasRooftopSignMount) {
            val frameZ = upperFrontZ + arch.rooftopSignFrameFrontOffset
            for (x in listOf(-hw * 0.32f, hw * 0.32f)) {
                mb.addTexturedBox(x - 0.06f, wallH + 0.72f, frameZ,
                    x + 0.06f, wallH + 2.85f, frameZ + 0.16f, ironMat)
            }
            mb.addTexturedBox(-hw * 0.35f, wallH + 1.20f, frameZ,
                hw * 0.35f, wallH + 1.32f, frameZ + 0.16f, ironMat)
        }

        return mb.build()
    }

    private fun buildGhatFrontage(id: String): SceneryModelAsset {
        val mall = id == "bldg_mall"
        val open = id == "bldg_lookout"
        val tea = id == "bldg_tea_house"
        val w = when { mall -> 14f; open -> 7f; tea -> 8f; else -> 10f }
        val d = when { mall -> 8f; open -> 4f; tea -> 5f; else -> 6f }
        fun mat(layer: Int, gloss: Boolean = false) = SceneryMatFlags.packMat(layer,
            if (gloss) SceneryMatFlags.GLOSSY_METAL else SceneryMatFlags.ROUGH_RELIEF)
        val stone = mat(BuildingAtlasLayers.WALL_GULF_STONE_ORNATE)
        val glass = mat(BuildingAtlasLayers.WIN_MODERN_TINTED_GLASS, true)
        val shop = mat(BuildingAtlasLayers.SHOPFRONT_GLASS_SHOWROOM, true)
        val cream = mat(BuildingAtlasLayers.WALL_CREAM_WEATHERED)
        val metal = mat(BuildingAtlasLayers.MODERN_SHOWROOM_CLADDING, true)
        val iron = mat(BuildingAtlasLayers.METAL_RUSTED_IRON_POLE, true)
        val paving = mat(BuildingAtlasLayers.SHOPFRONT_TILED_ENTRANCE)
        val clay = mat(BuildingAtlasLayers.ROOF_MANGALORE_CLAY_TILE)
        val wood = mat(BuildingAtlasLayers.TIMBER_LOG_STACK)
        fun mesh(detail: Boolean): SceneryMeshLod {
            val b = SceneryMeshBuilder(1400, 2400)
            fun part(x: Float, y: Float, z: Float, u: Float, v: Float, t: Float, layer: Float) {
                b.addTexturedBox(x,y,z,u,v,t,layer, uScaleFront=maxOf(1f,(u-x)/3f),
                    vScaleFront=maxOf(1f,(v-y)/3f), uScaleSide=maxOf(1f,(t-z)/3f),
                    uScaleTop=maxOf(1f,(u-x)/3f), vScaleTop=maxOf(1f,(t-z)/3f))
            }
            part(-w-.55f,-.65f,-d-1.9f,w+.55f,.24f,d+.5f,paving)
            part(-w*.62f,0f,-d-2.38f,w*.62f,.12f,-d-1.9f,stone)
            if (mall) {
                // Recessed glazed entrance between two projecting retail wings.
                for (s in listOf(-1f,1f)) {
                    val x = s*9.5f
                    part(x-4.5f,.24f,-d,x+4.5f,13.2f,d,stone)
                    for (floor in 0..2) {
                        val y = .32f+floor*4.2f
                        part(x-4.22f,y,-d-.14f,x+4.22f,y+3.43f,-d,if (floor==0) shop else glass)
                        part(x-4.62f,y+3.45f,-d-.61f,x+4.62f,y+3.96f,d+.16f,metal)
                        if (detail) for (k in -2..2) {
                            val post = x+k*1.58f
                            part(post-.055f,y,-d-.24f,post+.055f,y+3.44f,-d-.14f,iron)
                        }
                    }
                    for (k in 0..5) {
                        val z = -d+.4f+k*2.75f
                        part(s*w-.17f,.25f,z,s*w+.17f,13.5f,z+.27f,metal)
                    }
                    part(x-4.65f,13.2f,-d-.35f,x+4.65f,13.62f,d+.25f,cream)
                    if (detail) for (k in 0..2) {
                        part(x-3f+2*k,13.62f,1f,x-1.6f+2*k,14.64f,2.1f,metal)
                    }
                }
                part(-5f,.24f,-d+1.1f,5f,15.4f,d,glass)
                for (k in -3..3) part(k*1.55f-.08f,.25f,-d+.86f,k*1.55f+.08f,15.6f,-d+1.1f,metal)
                for (k in 1..4) part(-5f,k*3.8f,-d+.84f,5f,k*3.8f+.14f,-d+1.1f,metal)
                part(-6f,3.8f,-d-2.5f,6f,4.16f,-d+1.1f,metal)
                part(-5.1f,4.16f,-d-.3f,5.1f,5.85f,-d+1f,stone)
                part(-5.3f,15.4f,-d+.48f,5.3f,15.88f,d+.3f,cream)
            } else {
                // Tiled pavilion with deep eaves, a shaded verandah and open seating.
                val roofY = if (open) 3.95f else 4.6f
                addPyramidalRoof(b,0f,roofY,-.44f,w+.83f,d+1.42f,2.3f,clay)
                part(-w-.56f,roofY-.22f,-d-1.55f,w+.56f,roofY,d+.42f,wood)
                for (k in -2..2) {
                    val x = k*w*.49f
                    for (z in listOf(-d-1.15f,d-.3f)) {
                        part(x-.23f,.24f,z-.23f,x+.23f,.92f,z+.23f,stone)
                        part(x-.12f,.92f,z-.12f,x+.12f,roofY,z+.12f,wood)
                    }
                }
                if (open) {
                    for (y in listOf(.68f,1.31f)) {
                        part(-w,y,d-.3f,w,y+.09f,d-.2f,iron)
                        for (s in listOf(-1f,1f)) part(s*w-.07f,y,-d-1f,s*w+.07f,y+.09f,d-.2f,iron)
                    }
                    if (detail) for (k in -8..8) part(k*.82f,.24f,d-.3f,k*.82f+.06f,1.31f,d-.22f,iron)
                } else {
                    part(-w,.24f,0f,w,roofY-.16f,d,cream)
                    for (k in -1..1) {
                        val x = k*w*.65f
                        part(x-w*.29f,.45f,-.15f,x+w*.29f,3.34f,0f,mat(BuildingAtlasLayers.SHUTTER_SHOP_OPEN_INTERIOR))
                        part(x-w*.26f,.24f,-1f,x+w*.26f,1.28f,-.17f,mat(BuildingAtlasLayers.MARKET_STALL_COUNTER))
                        if (detail) part(x-w*.18f,1.28f,-.8f,x+w*.18f,1.84f,-.24f,
                            mat(if (tea || k==0) BuildingAtlasLayers.GOODS_TEA_CABINET_SACKS else BuildingAtlasLayers.GOODS_COCONUT_BANANA_VEG))
                    }
                }
                if (detail) for (k in listOf(-1,1)) {
                    val x = k*w*.52f
                    val z = if (open) 1f else -3.35f
                    for (side in listOf(-1f,1f)) {
                        val seat = z+side*.9f
                        part(x-1.52f,.67f,seat-.23f,x+1.52f,.79f,seat+.23f,wood)
                        for (leg in listOf(-1f,1f)) part(x+leg-.09f,.24f,seat-.14f,x+leg+.09f,.67f,seat+.14f,iron)
                    }
                    part(x-.14f,.24f,z-.14f,x+.14f,1.04f,z+.14f,iron)
                    part(x-1.55f,1.04f,z-.42f,x+1.55f,1.14f,z+.42f,wood)
                }
            }
            return b.build()
        }
        val low = mesh(false)
        return SceneryModelAsset(id,SceneryAtlasGroup.BUILDINGS_AND_PROPS,w+1f,d+2.5f,
            if (mall) 16f else 7f,mesh(true),low,low,lod0MaxDist=85f,lod1MaxDist=190f,
            lod2MaxDist=380f,maxDrawDist=480f)
    }

    private fun buildCinemaTheatre(): SceneryModelAsset {
        val mb = SceneryMeshBuilder(340, 300)
        val hw = 9.5f
        val hd = 11.0f
        val h = 11.2f
        val wallMat = SceneryMatFlags.packMat(BuildingAtlasLayers.WALL_DUSTY_PINK_WEATHERED, SceneryMatFlags.ROUGH_RELIEF)
        val trimMat = SceneryMatFlags.packMat(BuildingAtlasLayers.WALL_CREAM_WEATHERED, SceneryMatFlags.ROUGH_RELIEF)
        val glassMat = SceneryMatFlags.packMat(BuildingAtlasLayers.SHOPFRONT_GLASS_SHOWROOM, SceneryMatFlags.GLOSSY_METAL)
        val roofMat = SceneryMatFlags.packMat(BuildingAtlasLayers.ROOF_FLAT_TARRED_CONCRETE, SceneryMatFlags.ROUGH_RELIEF)
        val stepMat = SceneryMatFlags.packMat(BuildingAtlasLayers.SHOPFRONT_TILED_ENTRANCE, SceneryMatFlags.OPAQUE_MATTE)
        val ironMat = SceneryMatFlags.packMat(BuildingAtlasLayers.METAL_RUSTED_IRON_POLE, SceneryMatFlags.GLOSSY_METAL)

        mb.addTexturedBox(-hw - 0.4f, -0.45f, -hd - 1.6f, hw + 0.4f, 0.45f, hd + 0.3f, stepMat, roofMat, stepMat, stepMat, stepMat, uScaleFront = 6f, vScaleFront = 0.4f, uScaleSide = 6f, vScaleSide = 0.4f, uScaleTop = 6f, vScaleTop = 6f)
        mb.addTexturedBox(-hw, 0.45f, -hd, hw, h, hd, wallMat, wallMat, wallMat, wallMat, roofMat, uScaleFront = 6f, vScaleFront = 3.2f, uScaleSide = 6.5f, vScaleSide = 3.2f)
        mb.addTexturedBox(-hw + 1.2f, 0.45f, -hd - 0.25f, hw - 1.2f, 4.1f, -hd + 0.2f, glassMat, uScaleFront = 4f, vScaleFront = 1f)
        mb.addTexturedBox(-hw - 0.3f, 4.1f, -hd - 2.6f, hw + 0.3f, 5.15f, -hd + 0.1f, trimMat, uScaleFront = 6f, vScaleFront = 0.35f, uScaleSide = 1.2f, vScaleSide = 0.35f)
        mb.addTexturedBox(-hw - 0.15f, h, -hd - 0.15f, hw + 0.15f, h + 1.4f, -hd + 0.35f, trimMat, uScaleFront = 6f, vScaleFront = 0.45f)
        mb.addTexturedBox(-4.8f, h + 1.4f, -hd - 0.15f, 4.8f, h + 2.8f, -hd + 0.35f, trimMat, uScaleFront = 3f, vScaleFront = 0.45f)
        mb.addTexturedBox(-7.8f, 5.4f, -hd - 0.2f, -1.6f, 9.6f, -hd, ironMat)
        mb.addTexturedBox(1.6f, 5.4f, -hd - 0.2f, 7.8f, 9.6f, -hd, ironMat)

        val lod0 = mb.build()
        return SceneryModelAsset(
            id = MODEL_CINEMA_THEATRE,
            atlasGroup = SceneryAtlasGroup.BUILDINGS_AND_PROPS,
            halfX = hw + 0.5f, halfZ = hd + 1.8f, heightY = h + 3.0f,
            lod0 = lod0, lod1 = lod0, lod2 = lod0,
            lod0MaxDist = 140f, lod1MaxDist = 360f, lod2MaxDist = 520f, maxDrawDist = 660f
        )
    }

    private fun buildKeralaTemple(): SceneryModelAsset {
        val mb = SceneryMeshBuilder(260, 220)
        val wallMat = SceneryMatFlags.packMat(BuildingAtlasLayers.TEMPLE_WHITE_LATERITE_GOLD, SceneryMatFlags.ROUGH_RELIEF)
        val tileMat = SceneryMatFlags.packMat(BuildingAtlasLayers.ROOF_MANGALORE_CLAY_TILE, SceneryMatFlags.ROUGH_RELIEF)
        val latMat = SceneryMatFlags.packMat(BuildingAtlasLayers.WALL_LATERITE_TERRACOTTA, SceneryMatFlags.ROUGH_RELIEF)
        val goldMat = SceneryMatFlags.packMat(BuildingAtlasLayers.GOODS_FLOWER_GARLANDS_UMBRELLA, SceneryMatFlags.GLOSSY_METAL)

        mb.addTexturedBox(-5.8f, -0.45f, -5.8f, 5.8f, 0.75f, 5.8f, latMat, uScaleFront = 3f, vScaleFront = 0.6f)
        mb.addTexturedBox(-5.2f, 0.75f, -5.2f, 5.2f, 3.85f, 5.2f, wallMat, uScaleFront = 3f, vScaleFront = 1f, uScaleSide = 3f, vScaleSide = 1f)
        addPyramidalRoof(mb, 0f, 3.70f, 0f, 6.4f, 6.4f, 2.2f, tileMat)
        mb.addTexturedBox(-2.6f, 5.2f, -2.6f, 2.6f, 7.2f, 2.6f, wallMat, uScaleFront = 2f, vScaleFront = 1f)
        addPyramidalRoof(mb, 0f, 7.1f, 0f, 3.4f, 3.4f, 2.1f, tileMat)
        mb.addCurvedTube(floatArrayOf(0f, 0f), floatArrayOf(9.1f, 10.3f), floatArrayOf(0f, 0f), floatArrayOf(0.24f, 0.05f), 6, goldMat)
        mb.addTexturedBox(-2.1f, 0.75f, -6.4f, -1.5f, 3.6f, -5.8f, wallMat)
        mb.addTexturedBox(1.5f, 0.75f, -6.4f, 2.1f, 3.6f, -5.8f, wallMat)
        addPyramidalRoof(mb, 0f, 3.55f, -6.1f, 2.7f, 1.3f, 1.35f, tileMat)

        val lod0 = mb.build()
        return SceneryModelAsset(
            id = MODEL_KERALA_TEMPLE,
            atlasGroup = SceneryAtlasGroup.BUILDINGS_AND_PROPS,
            halfX = 6.5f, halfZ = 6.8f, heightY = 10.5f,
            lod0 = lod0, lod1 = lod0, lod2 = lod0,
            lod0MaxDist = 140f, lod1MaxDist = 360f, lod2MaxDist = 520f, maxDrawDist = 660f
        )
    }

    private fun buildKeralaChurch(): SceneryModelAsset {
        val mb = SceneryMeshBuilder(260, 220)
        val wallMat = SceneryMatFlags.packMat(BuildingAtlasLayers.CHURCH_WHITE_ARCH_GLASS, SceneryMatFlags.ROUGH_RELIEF)
        val creamMat = SceneryMatFlags.packMat(BuildingAtlasLayers.WALL_CREAM_WEATHERED, SceneryMatFlags.ROUGH_RELIEF)
        val tileMat = SceneryMatFlags.packMat(BuildingAtlasLayers.ROOF_MANGALORE_CLAY_TILE, SceneryMatFlags.ROUGH_RELIEF)
        val stepMat = SceneryMatFlags.packMat(BuildingAtlasLayers.SHOPFRONT_TILED_ENTRANCE, SceneryMatFlags.OPAQUE_MATTE)
        val goldMat = SceneryMatFlags.packMat(BuildingAtlasLayers.GOODS_FLOWER_GARLANDS_UMBRELLA, SceneryMatFlags.GLOSSY_METAL)

        mb.addTexturedBox(-6.6f, -0.45f, -8.8f, 6.6f, 0.55f, 8.8f, stepMat)
        mb.addTexturedBox(-6.0f, 0.55f, -8.0f, 6.0f, 7.6f, 8.0f, wallMat, wallMat, wallMat, wallMat, tileMat, uScaleFront = 2f, vScaleFront = 2f, uScaleSide = 3f, vScaleSide = 2f)
        addGableRoof(mb, 0f, 7.55f, 0f, 6.5f, 8.4f, 2.8f, tileMat)
        mb.addTexturedBox(-2.2f, 7.5f, -8.3f, 2.2f, 13.6f, -5.2f, creamMat, creamMat, creamMat, creamMat, tileMat)
        addPyramidalRoof(mb, 0f, 13.55f, -6.75f, 2.4f, 1.8f, 2.6f, tileMat)
        mb.addTexturedBox(-0.10f, 16.0f, -6.85f, 0.10f, 18.0f, -6.65f, goldMat)
        mb.addTexturedBox(-0.62f, 17.15f, -6.85f, 0.62f, 17.35f, -6.65f, goldMat)

        val lod0 = mb.build()
        return SceneryModelAsset(
            id = MODEL_KERALA_CHURCH,
            atlasGroup = SceneryAtlasGroup.BUILDINGS_AND_PROPS,
            halfX = 6.8f, halfZ = 9.0f, heightY = 18.2f,
            lod0 = lod0, lod1 = lod0, lod2 = lod0,
            lod0MaxDist = 150f, lod1MaxDist = 380f, lod2MaxDist = 560f, maxDrawDist = 700f
        )
    }

    private fun buildKeralaMosque(): SceneryModelAsset {
        val mb = SceneryMeshBuilder(280, 240)
        val wallMat = SceneryMatFlags.packMat(BuildingAtlasLayers.MOSQUE_GREEN_WHITE_ARCH, SceneryMatFlags.ROUGH_RELIEF)
        val roofMat = SceneryMatFlags.packMat(BuildingAtlasLayers.WALL_PALE_GREEN_WEATHERED, SceneryMatFlags.ROUGH_RELIEF)
        val stepMat = SceneryMatFlags.packMat(BuildingAtlasLayers.SHOPFRONT_TILED_ENTRANCE, SceneryMatFlags.OPAQUE_MATTE)
        val goldMat = SceneryMatFlags.packMat(BuildingAtlasLayers.GOODS_FLOWER_GARLANDS_UMBRELLA, SceneryMatFlags.GLOSSY_METAL)

        mb.addTexturedBox(-6.6f, -0.45f, -7.2f, 6.6f, 0.55f, 7.2f, stepMat)
        mb.addTexturedBox(-6.0f, 0.55f, -6.6f, 6.0f, 7.2f, 6.6f, wallMat, wallMat, wallMat, wallMat, roofMat, uScaleFront = 3f, vScaleFront = 2f, uScaleSide = 3f, vScaleSide = 2f)
        mb.addTexturedBox(-6.1f, 7.2f, -6.7f, 6.1f, 8.1f, -6.4f, wallMat)
        mb.addTexturedBox(-6.1f, 7.2f, 6.4f, 6.1f, 8.1f, 6.7f, wallMat)
        mb.addEllipsoid(0f, 9.2f, 0f, 3.1f, 2.7f, 3.1f, roofMat, stacks = 5, slices = 10)
        mb.addCurvedTube(floatArrayOf(0f, 0f), floatArrayOf(11.7f, 13.0f), floatArrayOf(0f, 0f), floatArrayOf(0.14f, 0.04f), 6, goldMat)
        for (mx in listOf(-5.6f, 5.6f)) {
            mb.addCurvedTube(floatArrayOf(mx, mx), floatArrayOf(0.5f, 13.4f), floatArrayOf(-6.2f, -6.2f), floatArrayOf(0.72f, 0.56f), 8, wallMat)
            mb.addEllipsoid(mx, 14.0f, -6.2f, 0.72f, 0.95f, 0.72f, roofMat, stacks = 4, slices = 8)
            mb.addCurvedTube(floatArrayOf(mx, mx), floatArrayOf(14.9f, 15.7f), floatArrayOf(-6.2f, -6.2f), floatArrayOf(0.08f, 0.02f), 5, goldMat)
        }

        val lod0 = mb.build()
        return SceneryModelAsset(
            id = MODEL_KERALA_MOSQUE,
            atlasGroup = SceneryAtlasGroup.BUILDINGS_AND_PROPS,
            halfX = 6.8f, halfZ = 7.4f, heightY = 16.0f,
            lod0 = lod0, lod1 = lod0, lod2 = lod0,
            lod0MaxDist = 150f, lod1MaxDist = 380f, lod2MaxDist = 560f, maxDrawDist = 700f
        )
    }

    private fun buildTraditionalHomestead(variant: Int): SceneryModelAsset {
        val mb = SceneryMeshBuilder(280, 240)
        val wallLayer = when (variant) {
            0 -> BuildingAtlasLayers.WALL_CREAM_WEATHERED
            1 -> BuildingAtlasLayers.WALL_PALE_GREEN_WEATHERED
            2 -> BuildingAtlasLayers.WALL_OCHRE_WEATHERED
            else -> BuildingAtlasLayers.WALL_LATERITE_TERRACOTTA
        }
        val wallMat = SceneryMatFlags.packMat(wallLayer, SceneryMatFlags.ROUGH_RELIEF)
        val winMat = SceneryMatFlags.packMat(BuildingAtlasLayers.WIN_OCHRE_SHUTTER_WOOD, SceneryMatFlags.GLOSSY_METAL)
        val tileMat = SceneryMatFlags.packMat(BuildingAtlasLayers.ROOF_MANGALORE_CLAY_TILE, SceneryMatFlags.ROUGH_RELIEF)
        val latMat = SceneryMatFlags.packMat(BuildingAtlasLayers.WALL_LATERITE_TERRACOTTA, SceneryMatFlags.ROUGH_RELIEF)
        val stepMat = SceneryMatFlags.packMat(BuildingAtlasLayers.SHOPFRONT_TILED_ENTRANCE, SceneryMatFlags.OPAQUE_MATTE)
        val clothMat = SceneryMatFlags.packMat(BuildingAtlasLayers.GOODS_FLOWER_GARLANDS_UMBRELLA, SceneryMatFlags.OPAQUE_MATTE)

        val hw = 4.5f + (variant % 3) * 0.55f
        val hd = 4.1f + (variant % 2) * 0.35f
        val wallH = if (variant == 2) 5.85f else 3.55f

        mb.addTexturedBox(-hw - 0.2f, -0.45f, -hd - 1.9f, hw + 0.2f, 0.45f, hd + 0.2f, latMat, latMat, latMat, latMat, stepMat)
        mb.addTexturedBox(-hw, 0.45f, -hd, hw, wallH, hd, winMat, winMat, winMat, winMat, tileMat, uScaleFront = 2.5f, vScaleFront = if (variant == 2) 2f else 1f, uScaleSide = 2f, vScaleSide = if (variant == 2) 2f else 1f)
        for (px in listOf(-hw + 0.35f, -1.4f, 1.4f, hw - 0.35f)) {
            mb.addTexturedBox(px - 0.14f, 0.45f, -hd - 1.78f, px + 0.14f, 3.25f, -hd - 1.50f, wallMat)
        }
        mb.addTexturedBox(-hw + 0.35f, 0.45f, -hd - 1.75f, -1.4f, 1.12f, -hd - 1.55f, wallMat)
        mb.addTexturedBox(1.4f, 0.45f, -hd - 1.75f, hw - 0.35f, 1.12f, -hd - 1.55f, wallMat)
        mb.addQuad(
            -hw - 0.45f, 2.95f, -hd - 2.35f, 0f, 1f, 0.80f, 0f,
            hw + 0.45f, 2.95f, -hd - 2.35f, 4f, 1f, 0.80f, 0f,
            hw + 0.45f, 3.85f, -hd, 4f, 0f, 0.96f, 0f,
            -hw - 0.45f, 3.85f, -hd, 0f, 0f, 0.96f, 0f,
            0f, 0.88f, -0.48f, tileMat
        )
        if (variant == 3) {
            addGableRoof(mb, 0f, wallH - 0.1f, 0f, hw + 0.9f, hd + 0.9f, 2.55f, tileMat)
        } else {
            addPyramidalRoof(mb, 0f, wallH - 0.1f, 0f, hw + 0.95f, hd + 0.95f, 2.75f, tileMat)
        }

        // Traditional Kerala Laterite Water Well (Kinar) on side yard
        val wx = hw + 1.85f
        val wz = -1.2f
        mb.addCurvedTube(floatArrayOf(wx, wx), floatArrayOf(-0.30f, 1.05f), floatArrayOf(wz, wz), floatArrayOf(0.88f, 0.86f), 8, latMat, capTop = false)
        mb.addTexturedBox(wx - 0.78f, 1.0f, wz - 0.08f, wx - 0.66f, 2.45f, wz + 0.08f, wallMat)
        mb.addTexturedBox(wx + 0.66f, 1.0f, wz - 0.08f, wx + 0.78f, 2.45f, wz + 0.08f, wallMat)
        addPyramidalRoof(mb, wx, 2.40f, wz, 1.15f, 1.15f, 0.75f, tileMat)

        val cx0 = -hw - 1.8f
        val cx1 = -hw - 0.3f
        mb.addTexturedBox(cx0 - 0.04f, 0f, -0.6f, cx0 + 0.04f, 1.85f, -0.52f, latMat)
        mb.addTexturedBox(cx0 + 0.18f, 1.08f, -0.58f, cx0 + 0.82f, 1.76f, -0.54f, clothMat)
        mb.addTexturedBox(cx0 + 0.92f, 1.12f, -0.58f, cx1 - 0.06f, 1.76f, -0.54f, wallMat)

        val lod0 = mb.build()
        return SceneryModelAsset(
            id = when (variant) {
                0 -> MODEL_HOMESTEAD_V0
                1 -> MODEL_HOMESTEAD_V1
                2 -> MODEL_HOMESTEAD_V2
                else -> MODEL_HOMESTEAD_V3
            },
            atlasGroup = SceneryAtlasGroup.BUILDINGS_AND_PROPS,
            halfX = hw + 2.8f, halfZ = hd + 2.4f, heightY = wallH + 3.0f,
            lod0 = lod0, lod1 = lod0, lod2 = lod0,
            lod0MaxDist = 110f, lod1MaxDist = 280f, lod2MaxDist = 420f, maxDrawDist = 520f
        )
    }

    private fun buildRuralPettyShop(): SceneryModelAsset {
        val mb = SceneryMeshBuilder(160, 140)
        val wallMat = SceneryMatFlags.packMat(BuildingAtlasLayers.WALL_FADED_BLUE_WEATHERED, SceneryMatFlags.ROUGH_RELIEF)
        val openMat = SceneryMatFlags.packMat(BuildingAtlasLayers.SHUTTER_SHOP_OPEN_INTERIOR, SceneryMatFlags.GLOSSY_METAL)
        val tileMat = SceneryMatFlags.packMat(BuildingAtlasLayers.ROOF_MANGALORE_CLAY_TILE, SceneryMatFlags.ROUGH_RELIEF)
        val awningMat = SceneryMatFlags.packMat(BuildingAtlasLayers.AWNING_CORRUGATED_BLUE_RUST, SceneryMatFlags.ROUGH_RELIEF)
        val goodsMat = SceneryMatFlags.packMat(BuildingAtlasLayers.GOODS_COCONUT_BANANA_VEG, SceneryMatFlags.OPAQUE_MATTE)

        mb.addTexturedBox(-2.7f, -0.35f, -2.5f, 2.7f, 0.28f, 2.3f, wallMat, uScaleFront = 2f, vScaleFront = 0.25f, uScaleSide = 1.8f, vScaleSide = 0.25f)
        mb.addTexturedBox(-2.6f, 0.28f, -2.2f, 2.6f, 3.15f, 2.2f, openMat, wallMat, wallMat, wallMat, tileMat, uScaleFront = 2f, vScaleFront = 1f, uScaleSide = 1.6f, vScaleSide = 1f)
        addGableRoof(mb, 0f, 3.10f, 0f, 3.1f, 2.7f, 1.35f, tileMat)
        mb.addQuad(
            -2.7f, 2.45f, -3.55f, 0f, 1f, 0.80f, 0f,
            2.7f, 2.45f, -3.55f, 2.5f, 1f, 0.80f, 0f,
            2.7f, 3.05f, -2.2f, 2.5f, 0f, 0.94f, 0f,
            -2.7f, 3.05f, -2.2f, 0f, 0f, 0.94f, 0f,
            0f, 0.90f, -0.44f, awningMat
        )
        mb.addQuad(
            2.7f, 2.405f, -3.55f, 2.5f, 1f, 0.55f, 0f,
            -2.7f, 2.405f, -3.55f, 0f, 1f, 0.55f, 0f,
            -2.7f, 3.005f, -2.2f, 0f, 0f, 0.60f, 0f,
            2.7f, 3.005f, -2.2f, 2.5f, 0f, 0.60f, 0f,
            0f, -0.90f, 0.44f, awningMat
        )
        mb.addTexturedBox(-2.3f, 0.28f, -2.95f, -1.35f, 1.05f, -2.28f, goodsMat)
        mb.addEllipsoid(1.9f, 2.05f, -2.55f, 0.24f, 0.55f, 0.24f, goodsMat, stacks = 4, slices = 6)
        mb.addTexturedBox(-2.7f, 2.39f, -3.55f, 2.7f, 2.54f, -3.46f, wallMat)

        val lod0 = mb.build()
        return SceneryModelAsset(
            id = MODEL_RURAL_PETTY_SHOP,
            atlasGroup = SceneryAtlasGroup.BUILDINGS_AND_PROPS,
            halfX = 3.2f, halfZ = 3.6f, heightY = 4.6f,
            lod0 = lod0, lod1 = lod0, lod2 = lod0,
            lod0MaxDist = 110f, lod1MaxDist = 260f, lod2MaxDist = 360f, maxDrawDist = 420f
        )
    }

    private fun buildRuralTeaShed(): SceneryModelAsset {
        val mb = SceneryMeshBuilder(160, 140)
        val latMat = SceneryMatFlags.packMat(BuildingAtlasLayers.WALL_LATERITE_TERRACOTTA, SceneryMatFlags.ROUGH_RELIEF)
        val creamMat = SceneryMatFlags.packMat(BuildingAtlasLayers.WALL_CREAM_WEATHERED, SceneryMatFlags.ROUGH_RELIEF)
        val openMat = SceneryMatFlags.packMat(BuildingAtlasLayers.SHUTTER_SHOP_OPEN_INTERIOR, SceneryMatFlags.GLOSSY_METAL)
        val tileMat = SceneryMatFlags.packMat(BuildingAtlasLayers.ROOF_MANGALORE_CLAY_TILE, SceneryMatFlags.ROUGH_RELIEF)
        val teaMat = SceneryMatFlags.packMat(BuildingAtlasLayers.GOODS_TEA_CABINET_SACKS, SceneryMatFlags.OPAQUE_MATTE)
        val ironMat = SceneryMatFlags.packMat(BuildingAtlasLayers.METAL_RUSTED_IRON_POLE, SceneryMatFlags.GLOSSY_METAL)

        // Traditional Kerala roadside laterite + Mangalore tile Chayakada with wooden bench
        mb.addTexturedBox(-3.1f, -0.35f, -2.8f, 3.1f, 0.26f, 2.4f, latMat, uScaleFront = 2.2f, vScaleFront = 0.25f, uScaleSide = 1.8f, vScaleSide = 0.25f)
        mb.addTexturedBox(-2.9f, 0.26f, -2.1f, 2.9f, 3.10f, 2.2f, openMat, creamMat, latMat, latMat, tileMat, uScaleFront = 2f, vScaleFront = 1f, uScaleSide = 1.5f, vScaleSide = 1f)
        addPyramidalRoof(mb, 0f, 3.02f, -0.3f, 3.65f, 3.15f, 1.55f, tileMat)
        // Verandah wooden posts + glass tea snack showcase + customer bench
        mb.addTexturedBox(-2.85f, 0.26f, -2.65f, -2.72f, 3.05f, -2.52f, ironMat)
        mb.addTexturedBox(2.72f, 0.26f, -2.65f, 2.85f, 3.05f, -2.52f, ironMat)
        mb.addTexturedBox(-2.85f, 2.30f, -2.65f, 2.85f, 3.05f, -2.52f, ironMat)
        mb.addTexturedBox(-1.9f, 0.26f, -2.55f, -0.6f, 1.35f, -2.05f, teaMat)
        mb.addTexturedBox(0.5f, 0.26f, -2.65f, 2.3f, 0.68f, -2.20f, latMat)

        val lod0 = mb.build()
        return SceneryModelAsset(
            id = MODEL_RURAL_TEA_SHED,
            atlasGroup = SceneryAtlasGroup.BUILDINGS_AND_PROPS,
            halfX = 3.6f, halfZ = 3.5f, heightY = 4.7f,
            lod0 = lod0, lod1 = lod0, lod2 = lod0,
            lod0MaxDist = 110f, lod1MaxDist = 260f, lod2MaxDist = 360f, maxDrawDist = 420f
        )
    }

    private fun addPyramidalRoof(
        mb: SceneryMeshBuilder,
        cx: Float, baseY: Float, cz: Float,
        halfW: Float, halfD: Float, ridgeH: Float,
        mat: Float
    ) {
        val x0 = cx - halfW; val x1 = cx + halfW
        val z0 = cz - halfD; val z1 = cz + halfD
        val rHalfW = (halfW - halfD).coerceAtLeast(0.25f) * 0.65f
        val rx0 = cx - rHalfW; val rx1 = cx + rHalfW
        val topY = baseY + ridgeH

        mb.addQuad(x0, baseY, z0, 0f, 2.2f, 0.82f, 0f, x1, baseY, z0, 3.2f, 2.2f, 0.82f, 0f, rx1, topY, cz, 2.6f, 0f, 1f, 0f, rx0, topY, cz, 0.6f, 0f, 1f, 0f, 0f, 0.68f, -0.73f, mat)
        mb.addQuad(x1, baseY, z1, 0f, 2.2f, 0.82f, 0f, x0, baseY, z1, 3.2f, 2.2f, 0.82f, 0f, rx0, topY, cz, 2.6f, 0f, 1f, 0f, rx1, topY, cz, 0.6f, 0f, 1f, 0f, 0f, 0.68f, 0.73f, mat)
        val a = mb.addVertex(x0, baseY, z1, -0.73f, 0.68f, 0f, 0f, 2.2f, mat, 0.82f, 0f)
        val b = mb.addVertex(x0, baseY, z0, -0.73f, 0.68f, 0f, 2.8f, 2.2f, mat, 0.82f, 0f)
        val c = mb.addVertex(rx0, topY, cz, -0.73f, 0.68f, 0f, 1.4f, 0f, mat, 1.0f, 0f)
        mb.addTriangle(a, b, c)
        val d = mb.addVertex(x1, baseY, z0, 0.73f, 0.68f, 0f, 0f, 2.2f, mat, 0.82f, 0f)
        val e = mb.addVertex(x1, baseY, z1, 0.73f, 0.68f, 0f, 2.8f, 2.2f, mat, 0.82f, 0f)
        val f = mb.addVertex(rx1, topY, cz, 0.73f, 0.68f, 0f, 1.4f, 0f, mat, 1.0f, 0f)
        mb.addTriangle(d, e, f)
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
        mb.addQuad(x0, baseY, z1, 0f, 2.5f, 0.82f, 0f, x0, baseY, z0, 3.6f, 2.5f, 0.82f, 0f, cx, topY, z0, 3.6f, 0f, 1f, 0f, cx, topY, z1, 0f, 0f, 1f, 0f, -0.70f, 0.71f, 0f, mat)
        mb.addQuad(x1, baseY, z0, 0f, 2.5f, 0.82f, 0f, x1, baseY, z1, 3.6f, 2.5f, 0.82f, 0f, cx, topY, z1, 3.6f, 0f, 1f, 0f, cx, topY, z0, 0f, 0f, 1f, 0f, 0.70f, 0.71f, 0f, mat)
        val f0 = mb.addVertex(x0, baseY, z0, 0f, 0f, -1f, 0f, 1f, mat, 0.82f, 0f)
        val f1 = mb.addVertex(x1, baseY, z0, 0f, 0f, -1f, 2f, 1f, mat, 0.82f, 0f)
        val f2 = mb.addVertex(cx, topY, z0, 0f, 0f, -1f, 1f, 0f, mat, 1.0f, 0f)
        mb.addTriangle(f0, f1, f2)
        val b0 = mb.addVertex(x1, baseY, z1, 0f, 0f, 1f, 0f, 1f, mat, 0.82f, 0f)
        val b1 = mb.addVertex(x0, baseY, z1, 0f, 0f, 1f, 2f, 1f, mat, 0.82f, 0f)
        val b2 = mb.addVertex(cx, topY, z1, 0f, 0f, 1f, 1f, 0f, mat, 1.0f, 0f)
        mb.addTriangle(b0, b1, b2)
    }

    private fun buildColonialArchedBuilding(): SceneryModelAsset {
        val mb = SceneryMeshBuilder(320, 280)
        val archMat = SceneryMatFlags.packMat(BuildingAtlasLayers.WALL_COLONIAL_ARCH_BRICK, SceneryMatFlags.ROUGH_RELIEF)
        val wallMat = SceneryMatFlags.packMat(BuildingAtlasLayers.WALL_CREAM_WEATHERED, SceneryMatFlags.ROUGH_RELIEF)
        val tileMat = SceneryMatFlags.packMat(BuildingAtlasLayers.ROOF_MANGALORE_CLAY_TILE, SceneryMatFlags.ROUGH_RELIEF)
        val stepMat = SceneryMatFlags.packMat(BuildingAtlasLayers.SHOPFRONT_TILED_ENTRANCE, SceneryMatFlags.OPAQUE_MATTE)
        val hw = 6.2f; val hd = 4.8f; val h1 = 3.55f; val h2 = 7.0f
        mb.addTexturedBox(-hw - 0.3f, -0.45f, -hd - 1.5f, hw + 0.3f, 0.42f, hd + 0.2f, stepMat)
        mb.addTexturedBox(-hw, 0.42f, -hd, hw, h2, hd, archMat, archMat, archMat, archMat, tileMat, uScaleFront = 4f, vScaleFront = 2f, uScaleSide = 3f, vScaleSide = 2f)
        // Veranda colonnade pillars & sloped clay-tile porch roof
        for (px in listOf(-hw + 0.4f, -2.1f, 2.1f, hw - 0.4f)) {
            mb.addTexturedBox(px - 0.22f, 0.42f, -hd - 1.4f, px + 0.22f, h1, -hd - 1.0f, wallMat)
        }
        mb.addTexturedBox(-hw - 0.2f, h1 - 0.25f, -hd - 1.55f, hw + 0.2f, h1 + 0.25f, -hd, wallMat)
        mb.addQuad(-hw - 0.45f, h1 + 0.1f, -hd - 1.85f, 0f, 1.4f, 0.78f, 0f, hw + 0.45f, h1 + 0.1f, -hd - 1.85f, 4f, 1.4f, 0.78f, 0f, hw + 0.45f, h1 + 1.05f, -hd, 4f, 0f, 0.96f, 0f, -hw - 0.45f, h1 + 1.05f, -hd, 0f, 0f, 0.96f, 0f, 0f, 0.86f, -0.51f, tileMat)
        addGableRoof(mb, 0f, h2 - 0.08f, 0f, hw + 0.85f, hd + 0.85f, 2.4f, tileMat)
        val lod0 = mb.build()
        return SceneryModelAsset(MODEL_COLONIAL_2F_ARCHED, SceneryAtlasGroup.BUILDINGS_AND_PROPS, hw + 0.9f, hd + 1.8f, h2 + 2.6f, lod0, lod0, lod0, lod0MaxDist = 120f, lod1MaxDist = 300f, maxDrawDist = 560f)
    }

    private fun buildGulfVilla(variant: Int): SceneryModelAsset {
        val mb = SceneryMeshBuilder(280, 240)
        val wallMat = SceneryMatFlags.packMat(if (variant == 0) BuildingAtlasLayers.WALL_GULF_STONE_ORNATE else BuildingAtlasLayers.WALL_CREAM_WEATHERED, SceneryMatFlags.ROUGH_RELIEF)
        val accentMat = SceneryMatFlags.packMat(BuildingAtlasLayers.WALL_TERRACOTTA_PLASTER, SceneryMatFlags.ROUGH_RELIEF)
        val winMat = SceneryMatFlags.packMat(BuildingAtlasLayers.WIN_MODERN_TINTED_GLASS, SceneryMatFlags.GLOSSY_METAL)
        val roofMat = SceneryMatFlags.packMat(BuildingAtlasLayers.ROOF_FLAT_TARRED_CONCRETE, SceneryMatFlags.ROUGH_RELIEF)
        val tileMat = SceneryMatFlags.packMat(BuildingAtlasLayers.ROOF_MANGALORE_CLAY_TILE, SceneryMatFlags.ROUGH_RELIEF)
        val tankMat = SceneryMatFlags.packMat(BuildingAtlasLayers.TANK_SINTEX_WHITE_SOLAR, SceneryMatFlags.GLOSSY_METAL)
        val hw = 5.4f + variant * 0.45f; val hd = 4.6f; val h = 6.95f
        mb.addTexturedBox(-hw - 0.3f, -0.45f, -hd - 2.0f, hw + 0.3f, 0.45f, hd + 0.3f, accentMat)
        mb.addTexturedBox(-hw, 0.45f, -hd, hw, h, hd, winMat, wallMat, winMat, winMat, roofMat, uScaleFront = 3f, vScaleFront = 2f, uScaleSide = 2f, vScaleSide = 2f)
        // Curved/stepped Gulf front pergola portico + upper balcony pergola
        mb.addTexturedBox(-2.4f, 0.45f, -hd - 2.1f, -2.05f, 3.4f, -hd - 1.75f, wallMat)
        mb.addTexturedBox(2.05f, 0.45f, -hd - 2.1f, 2.4f, 3.4f, -hd - 1.75f, wallMat)
        mb.addTexturedBox(-2.65f, 3.3f, -hd - 2.25f, 2.65f, 3.7f, -hd, accentMat)
        mb.addTexturedBox(-2.55f, 3.7f, -hd - 2.15f, 2.55f, 4.45f, -hd - 1.95f, wallMat)
        mb.addTexturedBox(-hw - 0.12f, h, -hd - 0.12f, hw + 0.12f, h + 1.0f, hd + 0.12f, wallMat)
        addPyramidalRoof(mb, -hw * 0.32f, h + 0.1f, -hd * 0.15f, 2.4f, 2.2f, 1.55f, tileMat)
        mb.addCurvedTube(floatArrayOf(hw - 1.2f, hw - 1.2f), floatArrayOf(h, h + 1.25f), floatArrayOf(hd - 1.2f, hd - 1.2f), floatArrayOf(0.55f, 0.52f), 8, tankMat, capTop = true)
        val lod0 = mb.build()
        return SceneryModelAsset(if (variant == 0) MODEL_GULF_HOUSE_V0 else MODEL_GULF_HOUSE_V1, SceneryAtlasGroup.BUILDINGS_AND_PROPS, hw + 0.6f, hd + 2.3f, h + 2.0f, lod0, lod0, lod0, lod0MaxDist = 115f, lod1MaxDist = 280f, maxDrawDist = 520f)
    }

    private fun buildThattukadaStall(): SceneryModelAsset {
        val mb = SceneryMeshBuilder(160, 140)
        val tinMat = SceneryMatFlags.packMat(BuildingAtlasLayers.ROOF_CORRUGATED_TIN, SceneryMatFlags.ROUGH_RELIEF)
        val openMat = SceneryMatFlags.packMat(BuildingAtlasLayers.SHUTTER_SHOP_OPEN_INTERIOR, SceneryMatFlags.GLOSSY_METAL)
        val teaMat = SceneryMatFlags.packMat(BuildingAtlasLayers.GOODS_TEA_CABINET_SACKS, SceneryMatFlags.OPAQUE_MATTE)
        val wallMat = SceneryMatFlags.packMat(BuildingAtlasLayers.WALL_FADED_BLUE_WEATHERED, SceneryMatFlags.ROUGH_RELIEF)
        val ironMat = SceneryMatFlags.packMat(BuildingAtlasLayers.METAL_RUSTED_IRON_POLE, SceneryMatFlags.GLOSSY_METAL)
        mb.addTexturedBox(-2.8f, -0.30f, -2.2f, 2.8f, 0.18f, 1.8f, wallMat)
        mb.addTexturedBox(-2.6f, 0.18f, -1.3f, 2.6f, 2.40f, 1.7f, openMat, wallMat, wallMat, wallMat, tinMat)
        mb.addTexturedBox(-2.4f, 0.18f, -2.05f, 1.1f, 1.12f, -1.35f, teaMat)
        mb.addTexturedBox(-2.55f, 0.18f, -2.15f, -2.45f, 2.42f, -2.05f, ironMat)
        mb.addTexturedBox(2.45f, 0.18f, -2.15f, 2.55f, 2.42f, -2.05f, ironMat)
        mb.addTexturedBox(-2.55f, 1.95f, -2.45f, 2.55f, 2.46f, -2.05f, ironMat)
        mb.addQuad(-2.9f, 2.45f, -2.45f, 0f, 1f, 0.80f, 0f, 2.9f, 2.45f, -2.45f, 2f, 1f, 0.80f, 0f, 2.9f, 2.95f, 1.85f, 2f, 0f, 0.96f, 0f, -2.9f, 2.95f, 1.85f, 0f, 0f, 0.96f, 0f, 0f, 0.94f, -0.34f, tinMat)
        val lod0 = mb.build()
        return SceneryModelAsset(MODEL_THATTUKADA_STALL, SceneryAtlasGroup.BUILDINGS_AND_PROPS, 3.0f, 2.5f, 3.1f, lod0, lod0, lod0, lod0MaxDist = 90f, lod1MaxDist = 200f, maxDrawDist = 300f)
    }

    private fun buildMilmaBooth(): SceneryModelAsset {
        val mb = SceneryMeshBuilder(120, 100)
        val blueMat = SceneryMatFlags.packMat(BuildingAtlasLayers.WALL_FADED_BLUE_WEATHERED, SceneryMatFlags.ROUGH_RELIEF)
        val winMat = SceneryMatFlags.packMat(BuildingAtlasLayers.SHUTTER_SHOP_OPEN_INTERIOR, SceneryMatFlags.GLOSSY_METAL)
        val roofMat = SceneryMatFlags.packMat(BuildingAtlasLayers.ROOF_CORRUGATED_TIN, SceneryMatFlags.ROUGH_RELIEF)
        mb.addTexturedBox(-1.65f, -0.30f, -1.65f, 1.65f, 0.22f, 1.65f, blueMat)
        mb.addTexturedBox(-1.50f, 0.22f, -1.50f, 1.50f, 2.60f, 1.50f, winMat, blueMat, blueMat, blueMat, roofMat)
        mb.addTexturedBox(-1.72f, 2.62f, -1.78f, 1.72f, 2.86f, 1.65f, roofMat)
        val lod0 = mb.build()
        return SceneryModelAsset(MODEL_MILMA_BOOTH, SceneryAtlasGroup.BUILDINGS_AND_PROPS, 1.8f, 1.8f, 2.9f, lod0, lod0, lod0, lod0MaxDist = 90f, lod1MaxDist = 190f, maxDrawDist = 280f)
    }

    private fun buildLotteryFishStall(): SceneryModelAsset {
        val mb = SceneryMeshBuilder(130, 110)
        val wallMat = SceneryMatFlags.packMat(BuildingAtlasLayers.WALL_TERRACOTTA_PLASTER, SceneryMatFlags.ROUGH_RELIEF)
        val counterMat = SceneryMatFlags.packMat(BuildingAtlasLayers.MARKET_STALL_COUNTER, SceneryMatFlags.OPAQUE_MATTE)
        val tinMat = SceneryMatFlags.packMat(BuildingAtlasLayers.ROOF_CORRUGATED_TIN, SceneryMatFlags.ROUGH_RELIEF)
        mb.addTexturedBox(-1.85f, -0.30f, -1.65f, 1.85f, 0.20f, 1.45f, wallMat)
        mb.addTexturedBox(-1.70f, 0.20f, -1.30f, 1.70f, 2.12f, 1.30f, counterMat, wallMat, wallMat, wallMat, tinMat)
        mb.addQuad(-1.95f, 2.15f, -1.95f, 0f, 1f, 0.78f, 0f, 1.95f, 2.15f, -1.95f, 1.5f, 1f, 0.78f, 0f, 1.95f, 2.62f, 1.45f, 1.5f, 0f, 0.96f, 0f, -1.95f, 2.62f, 1.45f, 0f, 0f, 0.96f, 0f, 0f, 0.95f, -0.31f, tinMat)
        val lod0 = mb.build()
        return SceneryModelAsset(MODEL_LOTTERY_FISH_STALL, SceneryAtlasGroup.BUILDINGS_AND_PROPS, 2.0f, 2.0f, 2.7f, lod0, lod0, lod0, lod0MaxDist = 90f, lod1MaxDist = 190f, maxDrawDist = 280f)
    }

    private fun buildLocalPetrolBunk(): SceneryModelAsset {
        val mb = SceneryMeshBuilder(240, 200)
        val canopyMat = SceneryMatFlags.packMat(BuildingAtlasLayers.CANOPY_PETROL_BUNK, SceneryMatFlags.GLOSSY_METAL)
        val wallMat = SceneryMatFlags.packMat(BuildingAtlasLayers.WALL_CREAM_WEATHERED, SceneryMatFlags.ROUGH_RELIEF)
        val winMat = SceneryMatFlags.packMat(BuildingAtlasLayers.SHOPFRONT_GLASS_SHOWROOM, SceneryMatFlags.GLOSSY_METAL)
        val ironMat = SceneryMatFlags.packMat(BuildingAtlasLayers.METAL_RUSTED_IRON_POLE, SceneryMatFlags.GLOSSY_METAL)
        val concMat = SceneryMatFlags.packMat(BuildingAtlasLayers.WALL_EXPOSED_CONCRETE_GREY, SceneryMatFlags.ROUGH_RELIEF)
        // Concrete forecourt pad + canopy pillars + unbranded highway canopy + rear office block
        mb.addTexturedBox(-7.4f, -0.35f, -5.8f, 7.4f, 0.14f, 5.8f, concMat, uScaleFront = 4f, vScaleFront = 0.2f, uScaleSide = 3f, vScaleSide = 0.2f, uScaleTop = 4f, vScaleTop = 3f)
        for (px in listOf(-4.2f, 4.2f)) {
            for (pz in listOf(-3.2f, 0.4f)) {
                mb.addTexturedBox(px - 0.22f, 0.14f, pz - 0.22f, px + 0.22f, 5.2f, pz + 0.22f, ironMat)
            }
            // Dispenser island & pump pedestal
            mb.addTexturedBox(px - 1.1f, 0.14f, -1.7f, px + 1.1f, 0.42f, -1.1f, concMat)
            mb.addTexturedBox(px - 0.42f, 0.42f, -1.55f, px + 0.42f, 1.85f, -1.25f, canopyMat)
        }
        mb.addTexturedBox(-7.0f, 5.15f, -4.6f, 7.0f, 6.25f, 1.6f, canopyMat, uScaleFront = 4f, vScaleFront = 0.5f, uScaleSide = 2f, vScaleSide = 0.5f)
        mb.addTexturedBox(-5.2f, 0.14f, 2.1f, 5.2f, 3.65f, 5.3f, winMat, wallMat, wallMat, wallMat, concMat, uScaleFront = 3f, vScaleFront = 1f, uScaleSide = 1.2f, vScaleSide = 1f)
        val lod0 = mb.build()
        return SceneryModelAsset(MODEL_LOCAL_PETROL_BUNK, SceneryAtlasGroup.BUILDINGS_AND_PROPS, 7.6f, 6.0f, 6.4f, lod0, lod0, lod0, lod0MaxDist = 140f, lod1MaxDist = 340f, maxDrawDist = 560f)
    }

    private fun buildMarketHall(): SceneryModelAsset {
        val mb = SceneryMeshBuilder(260, 220)
        val concMat = SceneryMatFlags.packMat(BuildingAtlasLayers.WALL_EXPOSED_CONCRETE_GREY, SceneryMatFlags.ROUGH_RELIEF)
        val tinMat = SceneryMatFlags.packMat(BuildingAtlasLayers.ROOF_CORRUGATED_TIN, SceneryMatFlags.ROUGH_RELIEF)
        val counterMat = SceneryMatFlags.packMat(BuildingAtlasLayers.MARKET_STALL_COUNTER, SceneryMatFlags.OPAQUE_MATTE)
        val hw = 7.4f; val hd = 5.4f
        mb.addTexturedBox(-hw - 0.3f, -0.40f, -hd - 0.3f, hw + 0.3f, 0.35f, hd + 0.3f, concMat)
        for (px in listOf(-hw + 0.3f, -2.5f, 2.5f, hw - 0.3f)) {
            for (pz in listOf(-hd + 0.3f, hd - 0.3f)) {
                mb.addTexturedBox(px - 0.22f, 0.35f, pz - 0.22f, px + 0.22f, 4.4f, pz + 0.22f, concMat)
            }
        }
        mb.addTexturedBox(-hw + 0.6f, 0.35f, -hd + 0.8f, hw - 0.6f, 1.45f, -hd + 2.0f, counterMat, uScaleFront = 4f)
        mb.addTexturedBox(-hw + 0.6f, 0.35f, 0.8f, hw - 0.6f, 1.45f, 2.0f, counterMat, uScaleFront = 4f)
        mb.addTexturedBox(-4.4f, 3.65f, -5.52f, 4.4f, 4.42f, -5.06f, concMat)
        addGableRoof(mb, 0f, 4.35f, 0f, hw + 0.8f, hd + 0.7f, 2.35f, tinMat)
        val lod0 = mb.build()
        return SceneryModelAsset(MODEL_MARKET_HALL, SceneryAtlasGroup.BUILDINGS_AND_PROPS, hw + 0.9f, hd + 0.8f, 6.8f, lod0, lod0, lod0, lod0MaxDist = 120f, lod1MaxDist = 300f, maxDrawDist = 520f)
    }

    private fun buildHospitalComplex(): SceneryModelAsset {
        val mb = SceneryMeshBuilder(320, 260)
        val hospMat = SceneryMatFlags.packMat(BuildingAtlasLayers.WIN_HOSPITAL_CLINICAL, SceneryMatFlags.GLOSSY_METAL)
        val wallMat = SceneryMatFlags.packMat(BuildingAtlasLayers.WALL_CREAM_WEATHERED, SceneryMatFlags.ROUGH_RELIEF)
        val glassMat = SceneryMatFlags.packMat(BuildingAtlasLayers.SHOPFRONT_GLASS_SHOWROOM, SceneryMatFlags.GLOSSY_METAL)
        val roofMat = SceneryMatFlags.packMat(BuildingAtlasLayers.ROOF_FLAT_TARRED_CONCRETE, SceneryMatFlags.ROUGH_RELIEF)
        val tankMat = SceneryMatFlags.packMat(BuildingAtlasLayers.TANK_SINTEX_WHITE_SOLAR, SceneryMatFlags.GLOSSY_METAL)
        val hw = 7.4f; val hd = 5.8f; val h = 13.6f
        mb.addTexturedBox(-hw - 0.3f, -0.45f, -hd - 2.2f, hw + 0.3f, 0.40f, hd + 0.2f, wallMat)
        mb.addTexturedBox(-hw, 0.40f, -hd, hw, 3.6f, hd, glassMat, wallMat, hospMat, hospMat, roofMat, uScaleFront = 4f)
        mb.addTexturedBox(-hw, 3.6f, -hd, hw, h, hd, hospMat, hospMat, hospMat, hospMat, roofMat, uScaleFront = 5f, vScaleFront = 3f, uScaleSide = 3f, vScaleSide = 3f)
        // Ambulance portico canopy
        mb.addTexturedBox(-3.6f, 0.40f, -hd - 2.4f, -3.2f, 3.9f, -hd - 2.0f, wallMat)
        mb.addTexturedBox(3.2f, 0.40f, -hd - 2.4f, 3.6f, 3.9f, -hd - 2.0f, wallMat)
        mb.addTexturedBox(-3.8f, 3.85f, -hd - 2.6f, 3.8f, 4.45f, -hd, hospMat)
        mb.addTexturedBox(-hw - 0.1f, h, -hd - 0.1f, hw + 0.1f, h + 1.05f, hd + 0.1f, wallMat)
        mb.addCurvedTube(floatArrayOf(2.5f, 2.5f), floatArrayOf(h, h + 1.4f), floatArrayOf(2.2f, 2.2f), floatArrayOf(0.65f, 0.62f), 8, tankMat, capTop = true)
        val lod0 = mb.build()
        return SceneryModelAsset(MODEL_HOSPITAL_COMPLEX, SceneryAtlasGroup.BUILDINGS_AND_PROPS, hw + 0.5f, hd + 2.7f, h + 1.6f, lod0, lod0, lod0, lod0MaxDist = 130f, lod1MaxDist = 340f, maxDrawDist = 620f)
    }

    private fun buildKeralaSchool(): SceneryModelAsset {
        val mb = SceneryMeshBuilder(260, 220)
        val wallMat = SceneryMatFlags.packMat(BuildingAtlasLayers.WALL_SCHOOL_GOVT_VERANDA, SceneryMatFlags.ROUGH_RELIEF)
        val creamMat = SceneryMatFlags.packMat(BuildingAtlasLayers.WALL_CREAM_WEATHERED, SceneryMatFlags.ROUGH_RELIEF)
        val tileMat = SceneryMatFlags.packMat(BuildingAtlasLayers.ROOF_MANGALORE_CLAY_TILE, SceneryMatFlags.ROUGH_RELIEF)
        val stepMat = SceneryMatFlags.packMat(BuildingAtlasLayers.SHOPFRONT_TILED_ENTRANCE, SceneryMatFlags.OPAQUE_MATTE)
        val hw = 8.4f; val hd = 4.2f; val h = 4.15f
        mb.addTexturedBox(-hw - 0.3f, -0.45f, -hd - 1.8f, hw + 0.3f, 0.45f, hd + 0.3f, stepMat)
        mb.addTexturedBox(-hw, 0.45f, -hd, hw, h, hd, wallMat, wallMat, wallMat, wallMat, tileMat, uScaleFront = 5f, vScaleFront = 1f, uScaleSide = 2f, vScaleSide = 1f)
        for (px in listOf(-hw + 0.4f, -4.2f, 0f, 4.2f, hw - 0.4f)) {
            mb.addTexturedBox(px - 0.16f, 0.45f, -hd - 1.6f, px + 0.16f, h, -hd - 1.28f, creamMat)
        }
        addGableRoof(mb, 0f, h - 0.1f, -0.7f, hw + 0.9f, hd + 1.5f, 2.45f, tileMat)
        mb.addTexturedBox(-4.5f, 3.35f, -5.8f, 4.5f, 4.12f, -5.46f, creamMat)
        val lod0 = mb.build()
        return SceneryModelAsset(MODEL_KERALA_SCHOOL, SceneryAtlasGroup.BUILDINGS_AND_PROPS, hw + 1.0f, hd + 2.2f, h + 2.6f, lod0, lod0, lod0, lod0MaxDist = 120f, lod1MaxDist = 300f, maxDrawDist = 520f)
    }

    private fun buildClockTower(): SceneryModelAsset {
        val mb = SceneryMeshBuilder(220, 180)
        val baseMat = SceneryMatFlags.packMat(BuildingAtlasLayers.WALL_LATERITE_TERRACOTTA, SceneryMatFlags.ROUGH_RELIEF)
        val wallMat = SceneryMatFlags.packMat(BuildingAtlasLayers.WALL_CREAM_WEATHERED, SceneryMatFlags.ROUGH_RELIEF)
        val dialMat = SceneryMatFlags.packMat(BuildingAtlasLayers.WIN_CREAM_GRILLE, SceneryMatFlags.GLOSSY_METAL)
        val copperMat = SceneryMatFlags.packMat(BuildingAtlasLayers.TEMPLE_COPPER_ROOF_SHIKHARA, SceneryMatFlags.GLOSSY_METAL)
        mb.addTexturedBox(-2.6f, -0.45f, -2.6f, 2.6f, 2.2f, 2.6f, baseMat)
        mb.addTexturedBox(-1.95f, 2.2f, -1.95f, 1.95f, 10.6f, 1.95f, wallMat, uScaleFront = 1f, vScaleFront = 3f)
        mb.addTexturedBox(-2.25f, 10.6f, -2.25f, 2.25f, 13.4f, 2.25f, dialMat)
        addPyramidalRoof(mb, 0f, 13.35f, 0f, 2.65f, 2.65f, 2.85f, copperMat)
        mb.addCurvedTube(floatArrayOf(0f, 0f), floatArrayOf(16.1f, 17.5f), floatArrayOf(0f, 0f), floatArrayOf(0.14f, 0.03f), 6, copperMat)
        val lod0 = mb.build()
        return SceneryModelAsset(MODEL_CLOCK_TOWER, SceneryAtlasGroup.BUILDINGS_AND_PROPS, 2.8f, 2.8f, 17.8f, lod0, lod0, lod0, lod0MaxDist = 140f, lod1MaxDist = 360f, maxDrawDist = 660f)
    }

    private fun buildPlantNurseryShed(): SceneryModelAsset {
        val mb = SceneryMeshBuilder(160, 140)
        val potMat = SceneryMatFlags.packMat(BuildingAtlasLayers.NURSERY_PLANTS_POTS, SceneryMatFlags.OPAQUE_MATTE)
        val ironMat = SceneryMatFlags.packMat(BuildingAtlasLayers.METAL_RUSTED_IRON_POLE, SceneryMatFlags.GLOSSY_METAL)
        val shadeMat = SceneryMatFlags.packMat(BuildingAtlasLayers.WALL_PALE_GREEN_WEATHERED, SceneryMatFlags.OPAQUE_MATTE)
        mb.addTexturedBox(-4.6f, -0.30f, -3.6f, 4.6f, 0.25f, 3.6f, potMat)
        for (px in listOf(-4.3f, 0f, 4.3f)) {
            for (pz in listOf(-3.3f, 3.3f)) {
                mb.addTexturedBox(px - 0.08f, 0.25f, pz - 0.08f, px + 0.08f, 2.85f, pz + 0.08f, ironMat)
            }
        }
        mb.addTexturedBox(-4.5f, 2.85f, -3.5f, 4.5f, 3.05f, 3.5f, shadeMat)
        mb.addTexturedBox(-4.4f, 2.22f, -3.5f, 4.4f, 2.91f, -3.38f, ironMat)
        mb.addTexturedBox(-4.1f, 0.25f, -3.1f, 4.1f, 1.05f, -1.8f, potMat, uScaleFront = 4f)
        mb.addTexturedBox(-4.1f, 0.25f, 0.8f, 4.1f, 1.25f, 2.4f, potMat, uScaleFront = 4f)
        val lod0 = mb.build()
        return SceneryModelAsset(MODEL_PLANT_NURSERY_SHED, SceneryAtlasGroup.BUILDINGS_AND_PROPS, 4.8f, 3.8f, 3.2f, lod0, lod0, lod0, lod0MaxDist = 100f, lod1MaxDist = 240f, maxDrawDist = 380f)
    }

    private fun buildTyreRetreadShop(): SceneryModelAsset {
        val mb = SceneryMeshBuilder(160, 140)
        val wallMat = SceneryMatFlags.packMat(BuildingAtlasLayers.WALL_EXPOSED_CONCRETE_GREY, SceneryMatFlags.ROUGH_RELIEF)
        val openMat = SceneryMatFlags.packMat(BuildingAtlasLayers.SHUTTER_SHOP_OPEN_INTERIOR, SceneryMatFlags.GLOSSY_METAL)
        val tinMat = SceneryMatFlags.packMat(BuildingAtlasLayers.ROOF_CORRUGATED_TIN, SceneryMatFlags.ROUGH_RELIEF)
        val tyreMat = SceneryMatFlags.packMat(BuildingAtlasLayers.TYRE_STACK_RUBBER, SceneryMatFlags.ROUGH_RELIEF)
        mb.addTexturedBox(-4.3f, -0.35f, -3.8f, 4.3f, 0.25f, 3.4f, wallMat)
        mb.addTexturedBox(-4.1f, 0.25f, -2.5f, 4.1f, 3.55f, 3.2f, openMat, wallMat, wallMat, wallMat, tinMat)
        addGableRoof(mb, 0f, 3.50f, 0.2f, 4.6f, 3.4f, 1.25f, tinMat)
        // Tyre stack beside shopfront
        mb.addCurvedTube(floatArrayOf(-3.3f, -3.3f), floatArrayOf(0.25f, 1.55f), floatArrayOf(-3.1f, -3.1f), floatArrayOf(0.56f, 0.54f), 8, tyreMat, capTop = true)
        mb.addCurvedTube(floatArrayOf(3.2f, 3.2f), floatArrayOf(0.25f, 1.20f), floatArrayOf(-3.1f, -3.1f), floatArrayOf(0.48f, 0.46f), 8, tyreMat, capTop = true)
        val lod0 = mb.build()
        return SceneryModelAsset(MODEL_TYRE_RETREAD_SHOP, SceneryAtlasGroup.BUILDINGS_AND_PROPS, 4.7f, 4.0f, 4.8f, lod0, lod0, lod0, lod0MaxDist = 110f, lod1MaxDist = 260f, maxDrawDist = 420f)
    }

    private fun buildTimberSawmill(): SceneryModelAsset {
        val mb = SceneryMeshBuilder(180, 150)
        val wallMat = SceneryMatFlags.packMat(BuildingAtlasLayers.WALL_LATERITE_TERRACOTTA, SceneryMatFlags.ROUGH_RELIEF)
        val tinMat = SceneryMatFlags.packMat(BuildingAtlasLayers.ROOF_CORRUGATED_TIN, SceneryMatFlags.ROUGH_RELIEF)
        val logMat = SceneryMatFlags.packMat(BuildingAtlasLayers.TIMBER_LOG_STACK, SceneryMatFlags.ROUGH_RELIEF)
        val ironMat = SceneryMatFlags.packMat(BuildingAtlasLayers.METAL_RUSTED_IRON_POLE, SceneryMatFlags.GLOSSY_METAL)
        mb.addTexturedBox(-5.8f, -0.35f, -4.4f, 5.8f, 0.25f, 4.4f, wallMat)
        for (px in listOf(-5.4f, 0f, 5.4f)) {
            for (pz in listOf(-4.0f, 4.0f)) {
                mb.addTexturedBox(px - 0.16f, 0.25f, pz - 0.16f, px + 0.16f, 4.5f, pz + 0.16f, ironMat)
            }
        }
        mb.addTexturedBox(-4.8f, 0.25f, 0.2f, 4.8f, 2.2f, 3.4f, logMat, uScaleFront = 3f)
        mb.addTexturedBox(-5.45f, 3.75f, -4.16f, 5.45f, 4.51f, -3.97f, ironMat)
        addGableRoof(mb, 0f, 4.45f, 0f, 6.4f, 4.8f, 1.95f, tinMat)
        val lod0 = mb.build()
        return SceneryModelAsset(MODEL_TIMBER_SAWMILL, SceneryAtlasGroup.BUILDINGS_AND_PROPS, 6.5f, 5.0f, 6.5f, lod0, lod0, lod0, lod0MaxDist = 120f, lod1MaxDist = 300f, maxDrawDist = 500f)
    }

    private fun buildBusBookingAgency(): SceneryModelAsset {
        val mb = SceneryMeshBuilder(160, 130)
        val wallMat = SceneryMatFlags.packMat(BuildingAtlasLayers.WALL_FADED_BLUE_WEATHERED, SceneryMatFlags.ROUGH_RELIEF)
        val glassMat = SceneryMatFlags.packMat(BuildingAtlasLayers.SHOPFRONT_GLASS_SHOWROOM, SceneryMatFlags.GLOSSY_METAL)
        val openMat = SceneryMatFlags.packMat(BuildingAtlasLayers.SHUTTER_SHOP_OPEN_INTERIOR, SceneryMatFlags.GLOSSY_METAL)
        val roofMat = SceneryMatFlags.packMat(BuildingAtlasLayers.ROOF_FLAT_TARRED_CONCRETE, SceneryMatFlags.ROUGH_RELIEF)
        mb.addTexturedBox(-4.2f, -0.35f, -3.6f, 4.2f, 0.28f, 3.2f, wallMat, uScaleFront = 2.6f, vScaleFront = 0.25f, uScaleSide = 2.2f, vScaleSide = 0.25f)
        mb.addTexturedBox(-4.0f, 0.28f, -3.0f, 0f, 3.55f, 3.0f, glassMat, wallMat, wallMat, wallMat, roofMat, uScaleFront = 1.5f, vScaleFront = 1f, uScaleSide = 2f, vScaleSide = 1f)
        mb.addTexturedBox(0f, 0.28f, -3.0f, 4.0f, 3.55f, 3.0f, openMat, wallMat, wallMat, wallMat, roofMat, uScaleFront = 1.5f, vScaleFront = 1f, uScaleSide = 2f, vScaleSide = 1f)
        mb.addTexturedBox(-4.15f, 3.55f, -3.25f, 4.15f, 4.45f, 3.15f, wallMat, uScaleFront = 2.6f, vScaleFront = 0.35f, uScaleSide = 2f, vScaleSide = 0.35f)
        val lod0 = mb.build()
        return SceneryModelAsset(MODEL_BUS_BOOKING_AGENCY, SceneryAtlasGroup.BUILDINGS_AND_PROPS, 4.3f, 3.7f, 4.6f, lod0, lod0, lod0, lod0MaxDist = 110f, lod1MaxDist = 260f, maxDrawDist = 420f)
    }

    private fun buildHarbourBoathouse(): SceneryModelAsset {
        val mb = SceneryMeshBuilder(180, 150)
        val jettyMat = SceneryMatFlags.packMat(BuildingAtlasLayers.JETTY_GRANITE_TIMBER, SceneryMatFlags.ROUGH_RELIEF)
        val wallMat = SceneryMatFlags.packMat(BuildingAtlasLayers.WALL_TERRACOTTA_PLASTER, SceneryMatFlags.ROUGH_RELIEF)
        val tinMat = SceneryMatFlags.packMat(BuildingAtlasLayers.ROOF_CORRUGATED_TIN, SceneryMatFlags.ROUGH_RELIEF)
        val boatMat = SceneryMatFlags.packMat(BuildingAtlasLayers.BOAT_HULL_FISHING_NET, SceneryMatFlags.OPAQUE_MATTE)
        mb.addTexturedBox(-5.2f, -0.45f, -4.0f, 5.2f, 0.45f, 3.6f, jettyMat, uScaleFront = 3f)
        mb.addTexturedBox(-4.8f, 0.45f, -3.0f, 4.8f, 3.65f, 3.2f, wallMat, wallMat, wallMat, wallMat, tinMat, uScaleFront = 3f)
        mb.addTexturedBox(-2.8f, 0.45f, -3.75f, 2.8f, 1.35f, -3.05f, boatMat)
        addGableRoof(mb, 0f, 3.60f, 0f, 5.6f, 4.1f, 1.85f, tinMat)
        val lod0 = mb.build()
        return SceneryModelAsset(MODEL_HARBOUR_BOATHOUSE, SceneryAtlasGroup.BUILDINGS_AND_PROPS, 5.7f, 4.3f, 5.6f, lod0, lod0, lod0, lod0MaxDist = 120f, lod1MaxDist = 280f, maxDrawDist = 480f)
    }
}
