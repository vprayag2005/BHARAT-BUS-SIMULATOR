package com.bharatbussim.game.scenery.terminals

import com.bharatbussim.game.model.BusTerminalSpec
import com.bharatbussim.game.model.ImpactMaterial
import com.bharatbussim.game.scenery.SceneryAtlasGroup
import com.bharatbussim.game.scenery.SceneryMatFlags
import com.bharatbussim.game.scenery.SceneryMeshBuilder
import com.bharatbussim.game.scenery.SceneryModelAsset
import com.bharatbussim.game.scenery.buildings.BuildingAtlasLayers
import com.bharatbussim.game.scenery.signs.KeralaScenerySignBaker
import com.bharatbussim.game.scenery.signs.SignAtlasLayers
import com.bharatbussim.game.scenery.signs.TerminalSignBaker
import com.bharatbussim.game.scenery.signs.TerminalSignLayers
import kotlin.math.PI

internal object TerminalBuildersNorthRail {

    // =========================================================================
    // 6. VADAKKE BUS STAND (Thrissur North Hub) — 8 Angled Echelon Bays,
    //    Red-Brick & Concrete 2-Storey Commercial Complex + Cantilever Canopies
    // =========================================================================
    fun buildVadakke(spec: BusTerminalSpec, ctx: TerminalBuildContext) {
        val uniqueIds = LinkedHashSet<String>()
        val brickMat = SceneryMatFlags.packMat(BuildingAtlasLayers.WALL_COLONIAL_ARCH_BRICK, SceneryMatFlags.ROUGH_RELIEF)
        val concreteMat = SceneryMatFlags.packMat(BuildingAtlasLayers.WALL_EXPOSED_CONCRETE_GREY, SceneryMatFlags.ROUGH_RELIEF)
        val creamMat = SceneryMatFlags.packMat(BuildingAtlasLayers.WALL_CREAM_WEATHERED, SceneryMatFlags.OPAQUE_MATTE)
        val steelMat = SceneryMatFlags.packMat(BuildingAtlasLayers.TRUSS_SPACEFRAME_STEEL, SceneryMatFlags.GLOSSY_METAL)
        val cantileverRoofMat = SceneryMatFlags.packMat(BuildingAtlasLayers.ROOF_CORRUGATED_TIN, SceneryMatFlags.GLOSSY_METAL)
        val glassMat = SceneryMatFlags.packMat(BuildingAtlasLayers.WIN_MODERN_TINTED_GLASS, SceneryMatFlags.GLOSSY_METAL)
        val shopMat = SceneryMatFlags.packMat(BuildingAtlasLayers.SHUTTER_SHOP_OPEN_INTERIOR, SceneryMatFlags.OPAQUE_MATTE)
        val platformMat = SceneryMatFlags.packMat(BuildingAtlasLayers.FOOTPATH_TILE_DRAIN_SLAB, SceneryMatFlags.OPAQUE_MATTE)
        val amberBandMat = SceneryMatFlags.packMat(BuildingAtlasLayers.WALL_TERRACOTTA_PLASTER, SceneryMatFlags.OPAQUE_MATTE)

        // 1. Weathered concrete terminal apron (98m x 84m)
        val apronId = "term_vadakke_apron"
        uniqueIds.add(apronId)
        ctx.registerModel(
            TerminalCommonElementsBuilder.buildApronModel(
                apronId, halfX = 49f, halfZ = 42f,
                surfaceLayer = BuildingAtlasLayers.WALL_EXPOSED_CONCRETE_GREY,
                borderLayer = BuildingAtlasLayers.WALL_COLONIAL_ARCH_BRICK,
                tileScale = 7.5f
            )
        )
        ctx.place(apronId, -43.0f, 242.0f)

        // 2. Red-Brick & Concrete Gateway Arch spanning Entry (X=-21.5, Z=203.0; 14.2m clear span!)
        val gateId = "term_vadakke_brick_gateway"
        uniqueIds.add(gateId)
        run {
            val mb = SceneryMeshBuilder(220, 160)
            for (sx in floatArrayOf(-7.1f, 7.1f)) {
                mb.addTexturedBox(sx - 0.90f, -0.25f, -1.0f, sx + 0.90f, 6.4f, 1.0f, brickMat)
                mb.addTexturedBox(sx - 1.02f, 2.8f, -1.10f, sx + 1.02f, 3.35f, 1.10f, concreteMat)
            }
            mb.addTexturedBox(-8.3f, 6.35f, -1.2f, 8.3f, 7.65f, 1.2f, concreteMat)
            mb.addTexturedBox(-8.5f, 7.65f, -1.4f, 8.5f, 8.45f, 1.4f, brickMat)
            val lod = mb.build()
            ctx.registerModel(SceneryModelAsset(gateId, SceneryAtlasGroup.BUILDINGS_AND_PROPS, 8.7f, 1.6f, 8.6f, lod, lod, maxDrawDist = 360f))
        }
        ctx.place(gateId, -21.5f, 203.0f)
        ctx.addObb(-28.6f, 203.0f, 0.95f, 1.05f, label = "vadakke_entry_arch_w")
        ctx.addObb(-14.4f, 203.0f, 0.95f, 1.05f, label = "vadakke_entry_arch_e")
        ctx.place(TerminalSignBaker.gatewayBoardModelId(TerminalSignLayers.TERM_GATE_VADAKKE), -21.5f, 201.6f, baseY = TERMINAL_GROUND_Y + 6.45f)

        // 3. Red-Brick & Concrete 2-Storey Commercial Complex above Ground-Floor Waiting Hall (Z=253.0, north of Bays 1..8!)
        val complexId = "term_vadakke_brick_commercial"
        uniqueIds.add(complexId)
        run {
            val mb = SceneryMeshBuilder(340, 260)
            // Ground-floor waiting hall & arcade (56m x 12.4m)
            mb.addTexturedBox(-28.0f, -0.25f, -6.2f, 28.0f, 0.36f, 6.2f, concreteMat)
            mb.addTexturedBox(-27.4f, 0.36f, -5.8f, 27.4f, 4.45f, 5.8f, matFront = shopMat, matBack = concreteMat, matLeft = concreteMat, matRight = concreteMat, matTop = concreteMat, uScaleFront = 10f)
            // Concrete sunshade chajja slab
            mb.addTexturedBox(-28.4f, 4.45f, -6.8f, 28.4f, 4.95f, 6.4f, concreteMat)
            // Upper 2-storey red-brick & glass commercial bays
            mb.addTexturedBox(-27.6f, 4.95f, -5.9f, 27.6f, 9.2f, 5.9f, matFront = glassMat, matBack = brickMat, matLeft = brickMat, matRight = brickMat, matTop = brickMat, uScaleFront = 9f)
            mb.addTexturedBox(-28.0f, 9.2f, -6.2f, 28.0f, 9.75f, 6.2f, concreteMat)
            mb.addTexturedBox(-27.6f, 9.75f, -5.9f, 27.6f, 13.4f, 5.9f, matFront = SceneryMatFlags.packMat(BuildingAtlasLayers.WIN_OCHRE_SHUTTER_WOOD, SceneryMatFlags.OPAQUE_MATTE), matBack = brickMat, matLeft = brickMat, matRight = brickMat, matTop = brickMat, uScaleFront = 9f)
            // Concrete parapet & roof cornice
            mb.addTexturedBox(-28.4f, 13.4f, -6.4f, 28.4f, 14.35f, 6.4f, amberBandMat)
            val lod = mb.build()
            ctx.registerModel(SceneryModelAsset(complexId, SceneryAtlasGroup.BUILDINGS_AND_PROPS, 28.6f, 7.0f, 14.6f, lod, lod, maxDrawDist = 380f))
        }
        ctx.place(complexId, -36.0f, 255.0f)
        ctx.addObb(-36.0f, 255.0f, 28.0f, 6.2f, label = "vadakke_brick_commercial")
        ctx.place(TerminalSignBaker.gatewayBoardModelId(TerminalSignLayers.TERM_GATE_VADAKKE), -36.0f, 248.1f, baseY = TERMINAL_GROUND_Y + 9.3f)
        ctx.place(TerminalSignBaker.routeBoardModelId(TerminalSignLayers.TERM_WAITING_HALL_TICKET), -46.0f, 248.5f, baseY = TERMINAL_GROUND_Y + 3.6f)
        ctx.place(TerminalSignBaker.routeBoardModelId(TerminalSignLayers.TERM_ENQUIRY_TIMEKEEPER), -26.0f, 248.5f, baseY = TERMINAL_GROUND_Y + 3.6f)

        // 4. Angled Cantilever Steel Canopies aligned cleanly behind echelon Bays 1..8 (Z=243.5; 14.3m north of bay centers 229.2!)
        val cantileverId = "term_vadakke_cantilever_canopy"
        uniqueIds.add(cantileverId)
        run {
            val mb = SceneryMeshBuilder(340, 250)
            // Boarding platform curb (48m x 6.4m)
            mb.addTexturedBox(-24.0f, -0.25f, -3.2f, 24.0f, 0.36f, 3.2f, concreteMat, matTop = platformMat, uScaleTop = 16f, vScaleTop = 2f)
            // Heavy rear steel cantilever stanchions + tapered steel arms sloping upward toward bays
            for (i in 0..8) {
                val px = -22.0f + i * 5.5f
                mb.addTexturedBox(px - 0.28f, 0.36f, 1.4f, px + 0.28f, 5.45f, 2.1f, brickMat)
                mb.addTexturedBox(px - 0.16f, 4.85f, -4.6f, px + 0.16f, 5.35f, 2.2f, steelMat)
            }
            // Swept cantilever steel roof deck projecting toward echelon bays at y = 5.35..6.05m (high above buses!)
            mb.addQuad(
                -24.8f, 5.95f, -5.2f, 0f, 0f, 0.95f, 0f,
                24.8f, 5.95f, -5.2f, 16f, 0f, 0.95f, 0f,
                24.8f, 5.25f, 2.6f, 16f, 3f, 0.85f, 0f,
                -24.8f, 5.25f, 2.6f, 0f, 3f, 0.85f, 0f,
                0f, 0.99f, 0.09f, cantileverRoofMat
            )
            mb.addTexturedBox(-24.8f, 5.65f, -5.2f, 24.8f, 6.02f, -4.85f, amberBandMat)
            val lod = mb.build()
            ctx.registerModel(SceneryModelAsset(cantileverId, SceneryAtlasGroup.BUILDINGS_AND_PROPS, 25.0f, 5.4f, 6.2f, lod, lod, maxDrawDist = 360f))
        }
        ctx.place(cantileverId, -35.8f, 243.8f)
        ctx.addObb(-35.8f, 243.8f, 24.0f, 3.2f, label = "vadakke_cantilever_platform")
        ctx.place(TerminalSignBaker.routeBoardModelId(TerminalSignLayers.TERM_ROUTES_VADAKKE), -35.8f, 238.6f, baseY = TERMINAL_GROUND_Y + 5.1f)
        ctx.place(TerminalSignBaker.ledBoardModelId(TerminalSignLayers.TERM_INFO_VADAKKE), -48.0f, 238.6f, baseY = TERMINAL_GROUND_Y + 4.95f)
        ctx.placePlatformAmenities(-35.8f, 243.2f, 1f, 0f, 0f, -1f, 44f, PI.toFloat(), commuterCount = 18, seed = 61)

        // 5. Parcel & Tea Shops Row along East Perimeter (X=3.5, Z=238.0; clear of Bay 8 -18.35 & SH 22)
        val parcelRowId = "term_vadakke_parcel_tea_row"
        uniqueIds.add(parcelRowId)
        run {
            val mb = SceneryMeshBuilder(180, 130)
            mb.addTexturedBox(-3.4f, -0.25f, -20.0f, 3.4f, 3.9f, 20.0f, brickMat, matLeft = shopMat, uScaleSide = 8f)
            mb.addTexturedBox(-3.9f, 3.9f, -20.4f, 3.9f, 4.45f, 20.4f, concreteMat)
            val lod = mb.build()
            ctx.registerModel(SceneryModelAsset(parcelRowId, SceneryAtlasGroup.BUILDINGS_AND_PROPS, 4.0f, 20.6f, 4.6f, lod, lod, maxDrawDist = 300f))
        }
        ctx.place(parcelRowId, 3.5f, 238.0f)
        ctx.addObb(3.5f, 238.0f, 3.4f, 20.0f, label = "vadakke_parcel_tea_shops")
        ctx.place(KeralaScenerySignBaker.shopFasciaModelId(SignAtlasLayers.SIGN_BUS_PARCEL_CARGO), -0.1f, 228.0f, yawRad = (PI * 0.5).toFloat(), baseY = TERMINAL_GROUND_Y + 3.4f)
        ctx.place(KeralaScenerySignBaker.shopFasciaModelId(SignAtlasLayers.SHOP_TEA_CHAYAKADA), -0.1f, 248.0f, yawRad = (PI * 0.5).toFloat(), baseY = TERMINAL_GROUND_Y + 3.4f)

        // 6. West Perimeter Toilets, Water Kiosk, Divider Island, Entry/Exit Boards, Auto/2W & Layover Buses
        ctx.place(TerminalCommonElementsBuilder.MODEL_TOILET_BLOCK, -84.0f, 246.0f, yawRad = (PI * 0.5).toFloat())
        ctx.addObb(-84.0f, 246.0f, 2.4f, 4.0f, label = "vadakke_toilet_block")
        ctx.place(TerminalCommonElementsBuilder.MODEL_WATER_KIOSK, -84.0f, 234.0f, yawRad = (PI * 0.5).toFloat())
        ctx.place(TerminalSignBaker.freestandingFacilityModelId(TerminalSignLayers.TERM_TOILETS_WATER), -77.5f, 246.0f, yawRad = (PI * 0.5).toFloat())

        // Divider island between Entry (-21.5) and Exit (-47.5)
        ctx.place(TerminalCommonElementsBuilder.MODEL_GATE_DIVIDER_ISLAND, -34.5f, 204.5f)
        ctx.addObb(-34.5f, 204.5f, 7.0f, 1.1f, label = "vadakke_gate_divider")
        ctx.placeEntryExitSigns(spec, -13.0f, 204.5f, 0f, -56.0f, 204.5f, 0f)
        ctx.place(TerminalSignBaker.freestandingFacilityModelId(TerminalSignLayers.TERM_RULES_BOARD), -34.5f, 208.0f)

        ctx.place(TerminalSignBaker.freestandingFacilityModelId(TerminalSignLayers.TERM_AUTO_TAXI_STAND), -75.0f, 204.0f)
        for (i in 0..3) ctx.place(TerminalCommonElementsBuilder.MODEL_AUTO_RICKSHAW, -82.0f + i * 3.4f, 207.5f)
        ctx.place(TerminalSignBaker.freestandingFacilityModelId(TerminalSignLayers.TERM_TWO_WHEELER_PARKING), -4.0f, 204.0f)
        for (i in 0..5) ctx.place(TerminalCommonElementsBuilder.MODEL_SCOOTER, -9.0f + i * 2.0f, 207.5f)

        ctx.place(TerminalCommonElementsBuilder.MODEL_PARKED_KSRTC_BUS, -84.0f, 272.0f)
        ctx.addObb(-84.0f, 272.0f, 1.4f, 5.7f, label = "vadakke_layover_ksrtc")
        ctx.place(TerminalCommonElementsBuilder.MODEL_PARKED_PRIVATE_BUS, -74.0f, 272.0f)
        ctx.addObb(-74.0f, 272.0f, 1.4f, 5.7f, label = "vadakke_layover_pvt")

        ctx.place(TerminalCommonElementsBuilder.MODEL_HIGH_MAST, -84.0f, 220.0f)
        ctx.place(TerminalCommonElementsBuilder.MODEL_HIGH_MAST, -6.0f, 276.0f)
        ctx.addCircle(-84.0f, 220.0f, 0.5f, label = "vadakke_mast_w")
        ctx.addCircle(-6.0f, 276.0f, 0.5f, label = "vadakke_mast_ne")

        ctx.signatures[spec.id] = TerminalVisualSignature(
            terminalId = spec.id, roofType = spec.roofType, paletteId = spec.paletteId,
            bayCount = spec.bays.size, uniqueArchModelIds = uniqueIds,
            uniqueSignLayers = setOf(TerminalSignLayers.TERM_GATE_VADAKKE, TerminalSignLayers.TERM_ROUTES_VADAKKE, TerminalSignLayers.TERM_INFO_VADAKKE)
        )
    }

    // =========================================================================
    // 7. SHORANUR BUS STAND — Railway Interchange Terminal (6 bays, railway
    //    grey & signal yellow canopies, covered walkway & elevated FOB to SRR)
    // =========================================================================
    fun buildShoranur(spec: BusTerminalSpec, ctx: TerminalBuildContext) {
        val uniqueIds = LinkedHashSet<String>()
        val railSteelMat = SceneryMatFlags.packMat(BuildingAtlasLayers.RAILWAY_OHE_GALVANISED_STEEL, SceneryMatFlags.GLOSSY_METAL)
        val railYellowMat = SceneryMatFlags.packMat(BuildingAtlasLayers.BOLLARD_SS_YELLOW_REFLECTIVE, SceneryMatFlags.GLOSSY_METAL)
        val railGraniteMat = SceneryMatFlags.packMat(BuildingAtlasLayers.RAILWAY_PLATFORM_GRANITE_TACTILE, SceneryMatFlags.OPAQUE_MATTE)
        val railQuartersMat = SceneryMatFlags.packMat(BuildingAtlasLayers.RAILWAY_QUARTERS_OCHRE_VERANDA, SceneryMatFlags.OPAQUE_MATTE)
        val slateRoofMat = SceneryMatFlags.packMat(BuildingAtlasLayers.ROOF_CORRUGATED_TIN, SceneryMatFlags.GLOSSY_METAL)
        val concreteMat = SceneryMatFlags.packMat(BuildingAtlasLayers.WALL_EXPOSED_CONCRETE_GREY, SceneryMatFlags.ROUGH_RELIEF)
        val shopMat = SceneryMatFlags.packMat(BuildingAtlasLayers.SHUTTER_SHOP_OPEN_INTERIOR, SceneryMatFlags.OPAQUE_MATTE)
        val glassMat = SceneryMatFlags.packMat(BuildingAtlasLayers.WIN_MODERN_TINTED_GLASS, SceneryMatFlags.GLOSSY_METAL)

        // 1. Railway-interchange concrete & granite apron (112m x 142m)
        val apronId = "term_shoranur_rail_apron"
        uniqueIds.add(apronId)
        ctx.registerModel(
            TerminalCommonElementsBuilder.buildApronModel(
                apronId, halfX = 56f, halfZ = 71f,
                surfaceLayer = BuildingAtlasLayers.WALL_EXPOSED_CONCRETE_GREY,
                borderLayer = BuildingAtlasLayers.BOLLARD_SS_YELLOW_REFLECTIVE,
                tileScale = 8.0f
            )
        )
        ctx.place(apronId, 174.0f, 3075.0f)

        // 2. Railway Grey & Signal-Yellow Steel Gantry Gateway spanning South Entry (X=124.0, Z=3044.0; yaw = PI/2)
        val gateId = "term_shoranur_rail_gantry_gate"
        uniqueIds.add(gateId)
        run {
            val mb = SceneryMeshBuilder(240, 180)
            for (sx in floatArrayOf(-7.2f, 7.2f)) {
                mb.addTexturedBox(sx - 0.85f, -0.25f, -0.95f, sx + 0.85f, 6.5f, 0.95f, railSteelMat)
                mb.addTexturedBox(sx - 0.95f, 2.2f, -1.05f, sx + 0.95f, 3.0f, 1.05f, railYellowMat)
            }
            // Open railway lattice signal-style overhead box girder
            mb.addTexturedBox(-8.4f, 6.45f, -1.15f, 8.4f, 7.85f, 1.15f, railSteelMat)
            mb.addTexturedBox(-8.6f, 7.85f, -1.25f, 8.6f, 8.35f, 1.25f, railYellowMat)
            val lod = mb.build()
            ctx.registerModel(SceneryModelAsset(gateId, SceneryAtlasGroup.BUILDINGS_AND_PROPS, 8.8f, 1.5f, 8.6f, lod, lod, maxDrawDist = 360f))
        }
        ctx.place(gateId, 124.0f, 3044.0f, yawRad = (PI * 0.5).toFloat())
        ctx.addObb(124.0f, 3036.8f, 1.0f, 0.95f, label = "shoranur_entry_gantry_s")
        ctx.addObb(124.0f, 3051.2f, 1.0f, 0.95f, label = "shoranur_entry_gantry_n")
        ctx.place(TerminalSignBaker.gatewayBoardModelId(TerminalSignLayers.TERM_GATE_SHORANUR), 122.7f, 3044.0f, yawRad = (PI * 0.5).toFloat(), baseY = TERMINAL_GROUND_Y + 6.55f)

        // 3. 6-Bay Railway-Grey & Signal-Yellow Steel Canopy Concourse (X=186.5, Z=3071.0; west curb 181.5 -> 13.5m clear of bays!)
        val canopyId = "term_shoranur_rail_canopy"
        uniqueIds.add(canopyId)
        run {
            val mb = SceneryMeshBuilder(400, 300)
            // Tactile railway-grade granite platform (84m x 9.6m)
            mb.addTexturedBox(-4.8f, -0.25f, -42.0f, 4.8f, 0.38f, 42.0f, concreteMat, matTop = railGraniteMat, uScaleTop = 4f, vScaleTop = 26f)
            // Twin galvanized steel H-columns with yellow safety bands
            for (i in 0..7) {
                val pz = -38.5f + i * 11.0f
                mb.addTexturedBox(-3.6f, 0.38f, pz - 0.24f, -3.1f, 5.2f, pz + 0.24f, railSteelMat)
                mb.addTexturedBox(-3.66f, 1.2f, pz - 0.28f, -3.04f, 1.75f, pz + 0.28f, railYellowMat)
                mb.addTexturedBox(3.1f, 0.38f, pz - 0.24f, 3.6f, 5.2f, pz + 0.24f, railSteelMat)
            }
            // Butterfly railway platform roof (iconic Southern Railway V-profile with yellow fascia!)
            mb.addQuad(-6.0f, 5.95f, -42.6f, 0f, 0f, 0.95f, 0f, 0f, 5.15f, -42.6f, 3f, 0f, 0.85f, 0f, 0f, 5.15f, 42.6f, 3f, 22f, 0.85f, 0f, -6.0f, 5.95f, 42.6f, 0f, 22f, 0.95f, 0f, 0.13f, 0.99f, 0f, slateRoofMat)
            mb.addQuad(0f, 5.15f, -42.6f, 0f, 0f, 0.85f, 0f, 6.0f, 5.95f, -42.6f, 3f, 0f, 0.95f, 0f, 6.0f, 5.95f, 42.6f, 3f, 22f, 0.95f, 0f, 0f, 5.15f, 42.6f, 0f, 22f, 0.85f, 0f, -0.13f, 0.99f, 0f, slateRoofMat)
            mb.addTexturedBox(-6.1f, 5.55f, -42.6f, -5.82f, 6.05f, 42.6f, railYellowMat)
            mb.addTexturedBox(5.82f, 5.55f, -42.6f, 6.1f, 6.05f, 42.6f, railYellowMat)
            val lod = mb.build()
            ctx.registerModel(SceneryModelAsset(canopyId, SceneryAtlasGroup.BUILDINGS_AND_PROPS, 6.3f, 42.8f, 6.3f, lod, lod, maxDrawDist = 380f))
        }
        ctx.place(canopyId, 186.5f, 3071.0f)
        ctx.addObb(186.5f, 3071.0f, 4.8f, 42.0f, label = "shoranur_boarding_platform")
        ctx.place(TerminalSignBaker.routeBoardModelId(TerminalSignLayers.TERM_ROUTES_SHORANUR), 181.2f, 3056.0f, yawRad = (PI * 0.5).toFloat(), baseY = TERMINAL_GROUND_Y + 5.1f)
        ctx.place(TerminalSignBaker.ledBoardModelId(TerminalSignLayers.TERM_INFO_SHORANUR), 181.2f, 3086.0f, yawRad = (PI * 0.5).toFloat(), baseY = TERMINAL_GROUND_Y + 5.0f)
        ctx.placePlatformAmenities(185.5f, 3071.0f, 0f, 1f, -1f, 0f, 78f, (PI * 0.5).toFloat(), commuterCount = 18, seed = 71)

        // 4. Covered Pedestrian Walkway + Elevated Foot-Over-Bridge (FOB) Interchange Tower toward SRR Railway Station!
        //    Tower base sits completely inside NW plot corner (X=132, Z=3134) — ZERO pillars on SH 22!
        val fobTowerId = "term_shoranur_fob_rail_link"
        uniqueIds.add(fobTowerId)
        run {
            val mb = SceneryMeshBuilder(320, 240)
            // Grounded stair & lift lobby tower (10m x 8m)
            mb.addTexturedBox(-5.0f, -0.25f, -4.0f, 5.0f, 7.6f, 4.0f, matFront = glassMat, matBack = glassMat, matLeft = concreteMat, matRight = concreteMat, matTop = concreteMat)
            mb.addTexturedBox(-5.2f, 6.8f, -4.2f, 5.2f, 7.6f, 4.2f, railYellowMat)
            mb.addTexturedBox(-5.4f, 9.8f, -4.4f, 5.4f, 10.4f, 4.4f, slateRoofMat)
            // Elevated steel-truss Foot-Over-Bridge span cantilevered 18m west at y = 6.95..9.8m toward SRR Station!
            mb.addTexturedBox(-22.0f, 6.95f, -2.4f, -4.5f, 7.45f, 2.4f, railSteelMat)
            mb.addTexturedBox(-22.0f, 7.45f, -2.35f, -4.5f, 9.55f, -2.15f, railYellowMat, uScaleFront = 6f)
            mb.addTexturedBox(-22.0f, 7.45f, 2.15f, -4.5f, 9.55f, 2.35f, railYellowMat, uScaleFront = 6f)
            mb.addTexturedBox(-22.4f, 9.55f, -2.75f, -4.5f, 10.05f, 2.75f, slateRoofMat)
            // Covered ground-level pedestrian walkway running 44m east from FOB tower to boarding concourse!
            mb.addTexturedBox(5.0f, -0.20f, -2.1f, 49.0f, 0.25f, 2.1f, railGraniteMat, uScaleTop = 14f)
            for (wx in 8..48 step 8) {
                mb.addTexturedBox(wx - 0.14f, 0.25f, -1.85f, wx + 0.14f, 3.65f, -1.60f, railSteelMat)
                mb.addTexturedBox(wx - 0.14f, 0.25f, 1.60f, wx + 0.14f, 3.65f, 1.85f, railSteelMat)
            }
            mb.addTexturedBox(4.8f, 3.60f, -2.4f, 49.5f, 4.05f, 2.4f, railYellowMat)
            val lod = mb.build()
            ctx.registerModel(SceneryModelAsset(fobTowerId, SceneryAtlasGroup.BUILDINGS_AND_PROPS, 49.6f, 4.6f, 10.6f, lod, lod, maxDrawDist = 380f))
        }
        ctx.place(fobTowerId, 134.0f, 3136.0f)
        ctx.addObb(134.0f, 3136.0f, 5.0f, 4.0f, label = "shoranur_fob_tower")
        ctx.addObb(161.0f, 3136.0f, 21.0f, 2.1f, label = "shoranur_covered_walkway")
        ctx.place(TerminalSignBaker.routeBoardModelId(TerminalSignLayers.TERM_FOB_RAIL_LINK), 134.0f, 3131.6f, baseY = TERMINAL_GROUND_Y + 4.4f)
        ctx.place(TerminalSignBaker.freestandingFacilityModelId(TerminalSignLayers.TERM_FOB_RAIL_LINK), 158.0f, 3131.0f)

        // 5. Railway-Style Interchange Enquiry Hall + Signal-Gantry Skyline Accents along East Side
        val enquiryHallId = "term_shoranur_interchange_hall"
        uniqueIds.add(enquiryHallId)
        run {
            val mb = SceneryMeshBuilder(240, 180)
            mb.addTexturedBox(-5.6f, -0.25f, -22.0f, 5.6f, 4.5f, 22.0f, railQuartersMat, matLeft = glassMat, uScaleSide = 6f)
            mb.addTexturedBox(-6.0f, 4.5f, -22.4f, 6.0f, 5.2f, 22.4f, railYellowMat)
            mb.addTexturedBox(-5.6f, 5.2f, -22.0f, 5.6f, 5.8f, 22.0f, slateRoofMat)
            // Iconic railway steel signal-gantry skyline accents mounted on rear roof deck
            for (gz in floatArrayOf(-16f, 16f)) {
                mb.addTexturedBox(3.5f, 5.5f, gz - 0.35f, 4.2f, 13.8f, gz + 0.35f, railSteelMat)
                mb.addTexturedBox(1.5f, 12.2f, gz - 2.6f, 4.5f, 13.2f, gz + 2.6f, railSteelMat)
                mb.addTexturedBox(1.3f, 12.4f, gz - 0.5f, 1.7f, 13.6f, gz + 0.5f, railYellowMat)
            }
            val lod = mb.build()
            ctx.registerModel(SceneryModelAsset(enquiryHallId, SceneryAtlasGroup.BUILDINGS_AND_PROPS, 6.2f, 22.6f, 14.2f, lod, lod, maxDrawDist = 380f))
        }
        ctx.place(enquiryHallId, 212.0f, 3071.0f)
        ctx.addObb(212.0f, 3071.0f, 5.6f, 22.0f, label = "shoranur_interchange_hall")
        ctx.place(TerminalSignBaker.routeBoardModelId(TerminalSignLayers.TERM_ENQUIRY_TIMEKEEPER), 206.1f, 3062.0f, yawRad = (PI * 0.5).toFloat(), baseY = TERMINAL_GROUND_Y + 3.6f)
        ctx.place(TerminalSignBaker.routeBoardModelId(TerminalSignLayers.TERM_WAITING_HALL_TICKET), 206.1f, 3080.0f, yawRad = (PI * 0.5).toFloat(), baseY = TERMINAL_GROUND_Y + 3.6f)

        // 6. Parcel/Cargo Shops & Tea Stalls along South Perimeter (Z=3008)
        val cargoShopsId = "term_shoranur_parcel_cargo_row"
        uniqueIds.add(cargoShopsId)
        run {
            val mb = SceneryMeshBuilder(180, 130)
            mb.addTexturedBox(-20.0f, -0.25f, -3.5f, 20.0f, 3.85f, 3.5f, concreteMat, matBack = shopMat, uScaleFront = 7f)
            mb.addTexturedBox(-20.5f, 3.85f, -3.9f, 20.5f, 4.45f, 3.9f, railYellowMat)
            val lod = mb.build()
            ctx.registerModel(SceneryModelAsset(cargoShopsId, SceneryAtlasGroup.BUILDINGS_AND_PROPS, 20.6f, 4.0f, 4.6f, lod, lod, maxDrawDist = 300f))
        }
        ctx.place(cargoShopsId, 178.0f, 3008.0f)
        ctx.addObb(178.0f, 3008.0f, 20.0f, 3.5f, label = "shoranur_parcel_cargo_shops")
        ctx.place(KeralaScenerySignBaker.shopFasciaModelId(SignAtlasLayers.SHOP_SHORANUR_RAIL_PARCEL), 168.0f, 3011.9f, baseY = TERMINAL_GROUND_Y + 3.4f)
        ctx.place(KeralaScenerySignBaker.shopFasciaModelId(SignAtlasLayers.SHOP_TEA_CHAYAKADA), 188.0f, 3011.9f, baseY = TERMINAL_GROUND_Y + 3.4f)

        // 7. Toilets, Water Kiosk, Divider Island, Entry/Exit Signs, Auto/2W, Layover Buses, Lighting
        ctx.place(TerminalCommonElementsBuilder.MODEL_TOILET_BLOCK, 214.0f, 3120.0f, yawRad = (-PI * 0.5).toFloat())
        ctx.addObb(214.0f, 3120.0f, 2.4f, 4.0f, label = "shoranur_toilet_block")
        ctx.place(TerminalCommonElementsBuilder.MODEL_WATER_KIOSK, 212.0f, 3106.0f, yawRad = (-PI * 0.5).toFloat())
        ctx.place(TerminalSignBaker.freestandingFacilityModelId(TerminalSignLayers.TERM_TOILETS_WATER), 207.0f, 3120.0f, yawRad = (PI * 0.5).toFloat())

        ctx.place(TerminalCommonElementsBuilder.MODEL_GATE_DIVIDER_ISLAND, 124.0f, 3075.0f, yawRad = (PI * 0.5).toFloat())
        ctx.addObb(124.0f, 3075.0f, 1.1f, 7.0f, label = "shoranur_gate_divider")
        ctx.placeEntryExitSigns(spec, 124.0f, 3054.5f, (PI * 0.5).toFloat(), 124.0f, 3095.5f, (PI * 0.5).toFloat())
        ctx.place(TerminalSignBaker.freestandingFacilityModelId(TerminalSignLayers.TERM_RULES_BOARD), 124.0f, 3070.0f, yawRad = (PI * 0.5).toFloat())

        ctx.place(TerminalSignBaker.freestandingFacilityModelId(TerminalSignLayers.TERM_AUTO_TAXI_STAND), 130.0f, 3010.0f)
        for (i in 0..3) ctx.place(TerminalCommonElementsBuilder.MODEL_AUTO_RICKSHAW, 122.0f + i * 3.4f, 3014.0f)
        ctx.place(TerminalSignBaker.freestandingFacilityModelId(TerminalSignLayers.TERM_TWO_WHEELER_PARKING), 148.0f, 3010.0f)
        for (i in 0..5) ctx.place(TerminalCommonElementsBuilder.MODEL_SCOOTER, 142.0f + i * 2.0f, 3014.0f)

        ctx.place(TerminalCommonElementsBuilder.MODEL_PARKED_KSRTC_BUS, 218.0f, 3024.0f)
        ctx.addObb(218.0f, 3024.0f, 1.4f, 5.7f, label = "shoranur_layover_ksrtc")
        ctx.place(TerminalCommonElementsBuilder.MODEL_PARKED_PRIVATE_BUS, 224.0f, 3024.0f)
        ctx.addObb(224.0f, 3024.0f, 1.4f, 5.7f, label = "shoranur_layover_pvt")

        ctx.place(TerminalCommonElementsBuilder.MODEL_HIGH_MAST, 140.0f, 3028.0f)
        ctx.place(TerminalCommonElementsBuilder.MODEL_HIGH_MAST, 200.0f, 3136.0f)
        ctx.addCircle(140.0f, 3028.0f, 0.5f, label = "shoranur_mast_sw")
        ctx.addCircle(200.0f, 3136.0f, 0.5f, label = "shoranur_mast_ne")

        ctx.signatures[spec.id] = TerminalVisualSignature(
            terminalId = spec.id, roofType = spec.roofType, paletteId = spec.paletteId,
            bayCount = spec.bays.size, uniqueArchModelIds = uniqueIds,
            uniqueSignLayers = setOf(TerminalSignLayers.TERM_GATE_SHORANUR, TerminalSignLayers.TERM_ROUTES_SHORANUR, TerminalSignLayers.TERM_INFO_SHORANUR)
        )
    }
}
