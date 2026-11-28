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

internal object TerminalBuildersCentralSouth {

    // =========================================================================
    // 3. CHALAKUDY BUS STAND — River-Town Hub (8 bays: 1-4 KSRTC, 5-8 Private)
    // =========================================================================
    fun buildChalakudy(spec: BusTerminalSpec, ctx: TerminalBuildContext) {
        val uniqueIds = LinkedHashSet<String>()
        val portalSteelMat = SceneryMatFlags.packMat(BuildingAtlasLayers.RAILWAY_OHE_GALVANISED_STEEL, SceneryMatFlags.GLOSSY_METAL)
        val skylightMat = SceneryMatFlags.packMat(BuildingAtlasLayers.WIN_MODERN_TINTED_GLASS, SceneryMatFlags.EMISSIVE_SIGN)
        val roofSheetMat = SceneryMatFlags.packMat(BuildingAtlasLayers.ROOF_CORRUGATED_TIN, SceneryMatFlags.GLOSSY_METAL)
        val greenWallMat = SceneryMatFlags.packMat(BuildingAtlasLayers.WALL_PALE_GREEN_WEATHERED, SceneryMatFlags.OPAQUE_MATTE)
        val ochreWallMat = SceneryMatFlags.packMat(BuildingAtlasLayers.WALL_OCHRE_WEATHERED, SceneryMatFlags.OPAQUE_MATTE)
        val timberMat = SceneryMatFlags.packMat(BuildingAtlasLayers.TIMBER_LOG_STACK, SceneryMatFlags.ROUGH_RELIEF)
        val concreteMat = SceneryMatFlags.packMat(BuildingAtlasLayers.WALL_EXPOSED_CONCRETE_GREY, SceneryMatFlags.ROUGH_RELIEF)
        val tileFloorMat = SceneryMatFlags.packMat(BuildingAtlasLayers.FOOTPATH_TILE_DRAIN_SLAB, SceneryMatFlags.OPAQUE_MATTE)
        val shopFrontMat = SceneryMatFlags.packMat(BuildingAtlasLayers.SHUTTER_SHOP_OPEN_INTERIOR, SceneryMatFlags.OPAQUE_MATTE)

        // 1. Concrete apron (122m x 130m)
        val apronId = "term_chalakudy_apron"
        uniqueIds.add(apronId)
        ctx.registerModel(
            TerminalCommonElementsBuilder.buildApronModel(
                apronId, halfX = 61f, halfZ = 65f,
                surfaceLayer = BuildingAtlasLayers.WALL_EXPOSED_CONCRETE_GREY,
                borderLayer = BuildingAtlasLayers.RIVER_STONE_REVETMENT,
                tileScale = 8.5f
            )
        )
        ctx.place(apronId, 2682f, -5336f)

        // 2. River-Town Steel Portal Gateway spanning Entry (X=2634, Z=-5294, yaw = PI/2)
        val gateId = "term_chalakudy_portal_gate"
        uniqueIds.add(gateId)
        run {
            val mb = SceneryMeshBuilder(220, 160)
            for (sx in floatArrayOf(-7.1f, 7.1f)) {
                mb.addTexturedBox(sx - 0.85f, -0.25f, -0.95f, sx + 0.85f, 6.4f, 0.95f, greenWallMat)
                mb.addTexturedBox(sx - 0.95f, 4.5f, -1.05f, sx + 0.95f, 5.2f, 1.05f, portalSteelMat)
            }
            // Cantilevered industrial portal-frame steel girder + translucent skylight crown
            mb.addTexturedBox(-8.2f, 6.3f, -1.15f, 8.2f, 7.5f, 1.15f, portalSteelMat)
            mb.addTexturedBox(-8.6f, 7.5f, -1.75f, 8.6f, 8.05f, 1.75f, roofSheetMat)
            mb.addTexturedBox(-6.0f, 8.05f, -0.75f, 6.0f, 8.35f, 0.75f, skylightMat)
            val lod = mb.build()
            ctx.registerModel(SceneryModelAsset(gateId, SceneryAtlasGroup.BUILDINGS_AND_PROPS, 8.8f, 2.0f, 8.6f, lod, lod, maxDrawDist = 340f))
        }
        ctx.place(gateId, 2634f, -5294f, yawRad = (PI * 0.5).toFloat())
        ctx.addObb(2634f, -5301.1f, 1.0f, 0.9f, label = "chalakudy_entry_gate_s")
        ctx.addObb(2634f, -5286.9f, 1.0f, 0.9f, label = "chalakudy_entry_gate_n")
        ctx.place(TerminalSignBaker.gatewayBoardModelId(TerminalSignLayers.TERM_GATE_CHALAKUDY), 2632.7f, -5294f, yawRad = (PI * 0.5).toFloat(), baseY = TERMINAL_GROUND_Y + 6.35f)

        // 3. Long-Span Portal-Frame Steel Roof with Translucent Skylight Strips (88m covering KSRTC 1-4 & Private 5-8)
        val portalHallId = "term_chalakudy_portal_shed"
        uniqueIds.add(portalHallId)
        run {
            val mb = SceneryMeshBuilder(460, 340)
            // Raised twin-zone boarding platform (88m x 9.6m)
            mb.addTexturedBox(-4.8f, -0.25f, -44.0f, 4.8f, 0.36f, 44.0f, concreteMat, matTop = tileFloorMat, uScaleTop = 4f, vScaleTop = 26f)
            // 9 Portal-frame galvanized steel I-beam ribs
            for (i in 0..8) {
                val pz = -42.0f + i * 10.5f
                mb.addTexturedBox(-3.9f, 0.36f, pz - 0.24f, -3.35f, 5.4f, pz + 0.24f, portalSteelMat)
                mb.addTexturedBox(3.35f, 0.36f, pz - 0.24f, 3.9f, 5.4f, pz + 0.24f, portalSteelMat)
                mb.addTexturedBox(-5.2f, 5.2f, pz - 0.18f, 5.2f, 5.65f, pz + 0.18f, portalSteelMat)
            }
            // Sloped twin portal roof wings + central translucent skylight ridge strip!
            mb.addTexturedBox(-6.4f, 5.65f, -44.8f, -1.2f, 6.05f, 44.8f, roofSheetMat, uScaleTop = 3f, vScaleTop = 20f)
            mb.addTexturedBox(1.2f, 5.65f, -44.8f, 6.4f, 6.05f, 44.8f, roofSheetMat, uScaleTop = 3f, vScaleTop = 20f)
            mb.addTexturedBox(-1.35f, 6.05f, -44.6f, 1.35f, 6.75f, 44.6f, skylightMat, uScaleTop = 1f, vScaleTop = 16f)
            val lod = mb.build()
            ctx.registerModel(SceneryModelAsset(portalHallId, SceneryAtlasGroup.BUILDINGS_AND_PROPS, 6.6f, 45.0f, 7.0f, lod, lod, maxDrawDist = 380f))
        }
        ctx.place(portalHallId, 2697.5f, -5334f)
        ctx.addObb(2697.5f, -5334f, 4.8f, 44.0f, label = "chalakudy_portal_platform")
        ctx.place(TerminalSignBaker.routeBoardModelId(TerminalSignLayers.TERM_ROUTES_CHALAKUDY), 2692.4f, -5314f, yawRad = (PI * 0.5).toFloat(), baseY = TERMINAL_GROUND_Y + 5.2f)
        ctx.place(TerminalSignBaker.ledBoardModelId(TerminalSignLayers.TERM_INFO_CHALAKUDY), 2692.4f, -5354f, yawRad = (PI * 0.5).toFloat(), baseY = TERMINAL_GROUND_Y + 5.0f)
        ctx.placePlatformAmenities(2696.5f, -5334f, 0f, 1f, -1f, 0f, 82f, (PI * 0.5).toFloat(), commuterCount = 20, seed = 31)

        // 4. Waiting Hall & KSRTC/Private Enquiry Block behind Portal Shed
        val hallId = "term_chalakudy_waiting_hall"
        uniqueIds.add(hallId)
        run {
            val mb = SceneryMeshBuilder(220, 160)
            mb.addTexturedBox(-6.0f, -0.25f, -22.0f, 6.0f, 4.4f, 22.0f, greenWallMat, matLeft = SceneryMatFlags.packMat(BuildingAtlasLayers.SHOPFRONT_GLASS_SHOWROOM, SceneryMatFlags.GLOSSY_METAL), uScaleSide = 6f)
            mb.addTexturedBox(-6.4f, 4.4f, -22.4f, 6.4f, 5.1f, 22.4f, ochreWallMat)
            mb.addTexturedBox(-6.6f, 5.1f, -22.6f, 6.6f, 5.55f, 22.6f, roofSheetMat)
            val lod = mb.build()
            ctx.registerModel(SceneryModelAsset(hallId, SceneryAtlasGroup.BUILDINGS_AND_PROPS, 6.8f, 22.8f, 5.8f, lod, lod, maxDrawDist = 340f))
        }
        ctx.place(hallId, 2722f, -5334f)
        ctx.addObb(2722f, -5334f, 6.0f, 22.0f, label = "chalakudy_waiting_hall")
        ctx.place(TerminalSignBaker.routeBoardModelId(TerminalSignLayers.TERM_WAITING_HALL_TICKET), 2715.8f, -5324f, yawRad = (PI * 0.5).toFloat(), baseY = TERMINAL_GROUND_Y + 3.6f)
        ctx.place(TerminalSignBaker.routeBoardModelId(TerminalSignLayers.TERM_ENQUIRY_TIMEKEEPER), 2715.8f, -5344f, yawRad = (PI * 0.5).toFloat(), baseY = TERMINAL_GROUND_Y + 3.6f)

        // 5. Timber-Yard & Hardware Boundary Shops + Tourism & Lodge Boards along North & South Edges
        val timberShopId = "term_chalakudy_timber_hardware_row"
        uniqueIds.add(timberShopId)
        run {
            val mb = SceneryMeshBuilder(200, 150)
            mb.addTexturedBox(-18.0f, -0.25f, -3.4f, 18.0f, 3.8f, 3.4f, matFront = shopFrontMat, matBack = ochreWallMat, matLeft = ochreWallMat, matRight = ochreWallMat, matTop = ochreWallMat, uScaleFront = 6f)
            mb.addTexturedBox(-18.5f, 3.8f, -3.8f, 18.5f, 4.35f, 3.8f, roofSheetMat)
            // Stacked Kerala timber logs beside depot bay
            mb.addTexturedBox(-16.5f, -0.20f, 3.4f, -9.5f, 1.45f, 4.9f, timberMat)
            val lod = mb.build()
            ctx.registerModel(SceneryModelAsset(timberShopId, SceneryAtlasGroup.BUILDINGS_AND_PROPS, 18.8f, 5.0f, 4.5f, lod, lod, maxDrawDist = 300f))
        }
        ctx.place(timberShopId, 2678f, -5272f)
        ctx.addObb(2678f, -5272f, 18.0f, 3.6f, label = "chalakudy_timber_hardware_n")
        ctx.place(KeralaScenerySignBaker.shopFasciaModelId(SignAtlasLayers.Z3_SIGN_CHALAKUDY_TIMBER_YARD), 2668f, -5275.8f, baseY = TERMINAL_GROUND_Y + 3.4f)
        ctx.place(KeralaScenerySignBaker.shopFasciaModelId(SignAtlasLayers.SHOP_HARDWARE_PAINTS), 2688f, -5275.8f, baseY = TERMINAL_GROUND_Y + 3.4f)

        // South perimeter lodge & tourism block
        ctx.place(timberShopId, 2688f, -5398f, yawRad = PI.toFloat())
        ctx.addObb(2688f, -5398f, 18.0f, 3.6f, label = "chalakudy_lodge_shops_s")
        ctx.place(KeralaScenerySignBaker.shopFasciaModelId(SignAtlasLayers.SHOP_TOURIST_LODGE), 2678f, -5394.2f, baseY = TERMINAL_GROUND_Y + 3.4f)
        ctx.place(KeralaScenerySignBaker.shopFasciaModelId(SignAtlasLayers.SHOP_CHALAKUDY_FURNITURE), 2698f, -5394.2f, baseY = TERMINAL_GROUND_Y + 3.4f)

        // 6. Toilets, Water Kiosk, Shaded Green Planters, Divider Island, Auto/2W, Layover Buses, Lighting
        ctx.place(TerminalCommonElementsBuilder.MODEL_TOILET_BLOCK, 2724f, -5368f, yawRad = (-PI * 0.5).toFloat())
        ctx.addObb(2724f, -5368f, 2.4f, 4.0f, label = "chalakudy_toilet")
        ctx.place(TerminalCommonElementsBuilder.MODEL_WATER_KIOSK, 2722f, -5300f, yawRad = (-PI * 0.5).toFloat())
        ctx.place(TerminalSignBaker.freestandingFacilityModelId(TerminalSignLayers.TERM_TOILETS_WATER), 2716f, -5368f, yawRad = (PI * 0.5).toFloat())

        // Shaded planters + divider island between entry & exit
        ctx.place(TerminalCommonElementsBuilder.MODEL_GATE_DIVIDER_ISLAND, 2634f, -5331f, yawRad = (PI * 0.5).toFloat())
        ctx.addObb(2634f, -5331f, 1.1f, 7.0f, label = "chalakudy_divider")
        for (pz in floatArrayOf(-5316f, -5346f)) {
            ctx.place(TerminalCommonElementsBuilder.MODEL_PLANTER_BOX, 2634f, pz)
            ctx.addObb(2634f, pz, 1.65f, 1.65f, label = "chalakudy_planter")
        }
        ctx.placeEntryExitSigns(spec, 2634f, -5304f, (PI * 0.5).toFloat(), 2634f, -5358f, (PI * 0.5).toFloat())
        ctx.place(TerminalSignBaker.freestandingFacilityModelId(TerminalSignLayers.TERM_RULES_BOARD), 2634f, -5326f, yawRad = (PI * 0.5).toFloat())

        // Auto stand & 2W parking
        ctx.place(TerminalSignBaker.freestandingFacilityModelId(TerminalSignLayers.TERM_AUTO_TAXI_STAND), 2652f, -5397f)
        for (i in 0..3) ctx.place(TerminalCommonElementsBuilder.MODEL_AUTO_RICKSHAW, 2642f + i * 3.4f, -5394f)
        ctx.place(TerminalSignBaker.freestandingFacilityModelId(TerminalSignLayers.TERM_TWO_WHEELER_PARKING), 2718f, -5274f)
        for (i in 0..5) ctx.place(TerminalCommonElementsBuilder.MODEL_SCOOTER, 2710f + i * 2.1f, -5277f)

        // Parked KSRTC & Private layover buses in SE corner + high-mast lights
        ctx.place(TerminalCommonElementsBuilder.MODEL_PARKED_KSRTC_BUS, 2736f, -5382f)
        ctx.addObb(2736f, -5382f, 1.4f, 5.7f, label = "chalakudy_layover_ksrtc")
        ctx.place(TerminalCommonElementsBuilder.MODEL_PARKED_PRIVATE_BUS, 2736f, -5294f)
        ctx.addObb(2736f, -5294f, 1.4f, 5.7f, label = "chalakudy_layover_pvt")

        ctx.place(TerminalCommonElementsBuilder.MODEL_HIGH_MAST, 2652f, -5282f)
        ctx.place(TerminalCommonElementsBuilder.MODEL_HIGH_MAST, 2652f, -5384f)
        ctx.addCircle(2652f, -5282f, 0.5f, label = "chalakudy_mast_n")
        ctx.addCircle(2652f, -5384f, 0.5f, label = "chalakudy_mast_s")

        ctx.signatures[spec.id] = TerminalVisualSignature(
            terminalId = spec.id, roofType = spec.roofType, paletteId = spec.paletteId,
            bayCount = spec.bays.size, uniqueArchModelIds = uniqueIds,
            uniqueSignLayers = setOf(TerminalSignLayers.TERM_GATE_CHALAKUDY, TerminalSignLayers.TERM_ROUTES_CHALAKUDY, TerminalSignLayers.TERM_INFO_CHALAKUDY)
        )
    }

    // =========================================================================
    // 5. SAKTHAN THAMPURAN BUS STAND (Thrissur) — Rebuilt in Place to Premium!
    //    Preserves Clock Tower (-27.2, -146.5) & Hino RM2 Bay 1 (-19.75, -181.5)
    // =========================================================================
    fun buildSakthan(spec: BusTerminalSpec, ctx: TerminalBuildContext) {
        val uniqueIds = LinkedHashSet<String>()
        val royalBlueMat = SceneryMatFlags.packMat(BuildingAtlasLayers.BUSSTAND_BLUE_CORRUGATED_SHED, SceneryMatFlags.GLOSSY_METAL)
        val spaceTrussMat = SceneryMatFlags.packMat(BuildingAtlasLayers.TRUSS_SPACEFRAME_STEEL, SceneryMatFlags.GLOSSY_METAL)
        val skylightMat = SceneryMatFlags.packMat(BuildingAtlasLayers.WIN_MODERN_TINTED_GLASS, SceneryMatFlags.EMISSIVE_SIGN)
        val clockBrickMat = SceneryMatFlags.packMat(BuildingAtlasLayers.SAKTHAN_REDBRICK_CLOCKTOWER, SceneryMatFlags.ROUGH_RELIEF)
        val concreteMat = SceneryMatFlags.packMat(BuildingAtlasLayers.WALL_EXPOSED_CONCRETE_GREY, SceneryMatFlags.ROUGH_RELIEF)
        val creamMat = SceneryMatFlags.packMat(BuildingAtlasLayers.WALL_CREAM_WEATHERED, SceneryMatFlags.OPAQUE_MATTE)
        val glassMat = SceneryMatFlags.packMat(BuildingAtlasLayers.SHOPFRONT_GLASS_SHOWROOM, SceneryMatFlags.GLOSSY_METAL)
        val tileMat = SceneryMatFlags.packMat(BuildingAtlasLayers.ROOF_MANGALORE_CLAY_TILE, SceneryMatFlags.ROUGH_RELIEF)
        val lampGoldMat = SceneryMatFlags.packMat(BuildingAtlasLayers.TEMPLE_GOLDEN_COPPER_KALASAM, SceneryMatFlags.EMISSIVE_SIGN)
        val platformMat = SceneryMatFlags.packMat(BuildingAtlasLayers.FOOTPATH_TILE_DRAIN_SLAB, SceneryMatFlags.OPAQUE_MATTE)

        // 1. Large weathered concrete terminal apron (Main North + South Annex polygons covered cleanly)
        val apronMainId = "term_sakthan_apron_main"
        val apronSouthId = "term_sakthan_apron_south"
        uniqueIds.add(apronMainId)
        uniqueIds.add(apronSouthId)
        ctx.registerModel(
            TerminalCommonElementsBuilder.buildApronModel(
                apronMainId, halfX = 41.5f, halfZ = 36.5f,
                surfaceLayer = BuildingAtlasLayers.WALL_EXPOSED_CONCRETE_GREY,
                borderLayer = BuildingAtlasLayers.BOLLARD_SS_YELLOW_REFLECTIVE,
                tileScale = 8.0f
            )
        )
        ctx.registerModel(
            TerminalCommonElementsBuilder.buildApronModel(
                apronSouthId, halfX = 40.5f, halfZ = 24.0f,
                surfaceLayer = BuildingAtlasLayers.WALL_EXPOSED_CONCRETE_GREY,
                borderLayer = BuildingAtlasLayers.WALL_EXPOSED_CONCRETE_GREY,
                tileScale = 8.0f
            )
        )
        ctx.place(apronMainId, 1.5f, -174.5f)
        ctx.place(apronSouthId, -24.0f, -234.0f)

        // 2. PRESERVED ICONIC RED-BRICK CLOCK TOWER at exact (-27.2, -146.5)!
        val clockTowerId = "term_sakthan_redbrick_clocktower"
        uniqueIds.add(clockTowerId)
        run {
            val mb = SceneryMeshBuilder(320, 240)
            // Granite plinth base
            mb.addTexturedBox(-2.8f, -0.25f, -2.8f, 2.8f, 1.35f, 2.8f, concreteMat)
            // Lower red-brick shaft with recessed arch moldings
            mb.addTexturedBox(-2.25f, 1.35f, -2.25f, 2.25f, 9.8f, 2.25f, clockBrickMat, uScaleFront = 1.5f, vScaleFront = 3f)
            // Mid cornice belt
            mb.addTexturedBox(-2.55f, 9.8f, -2.55f, 2.55f, 10.45f, 2.55f, creamMat)
            // Clock chamber with 4 illuminated golden-rimmed clock faces
            mb.addTexturedBox(-2.10f, 10.45f, -2.10f, 2.10f, 13.8f, 2.10f, clockBrickMat)
            mb.addTexturedBox(-1.15f, 11.15f, -2.20f, 1.15f, 13.15f, 2.20f, lampGoldMat)
            mb.addTexturedBox(-2.20f, 11.15f, -1.15f, 2.20f, 13.15f, 1.15f, lampGoldMat)
            // Steep pyramidal Mangalore tile belfry roof + finial
            mb.addTexturedBox(-2.45f, 13.8f, -2.45f, 2.45f, 14.3f, 2.45f, creamMat)
            TerminalCommonElementsBuilder.addPitchedRoof(mb, -2.4f, 2.4f, -2.4f, 2.4f, 14.3f, 17.4f, tileMat, clockBrickMat, ridgeAlongX = true)
            mb.addEllipsoid(0f, 17.85f, 0f, 0.28f, 0.55f, 0.28f, lampGoldMat, stacks = 4, slices = 6)
            val lod = mb.build()
            ctx.registerModel(SceneryModelAsset(clockTowerId, SceneryAtlasGroup.BUILDINGS_AND_PROPS, 2.9f, 2.9f, 18.5f, lod, lod, maxDrawDist = 420f))
        }
        ctx.place(clockTowerId, -27.2f, -146.5f)
        ctx.addObb(-27.2f, -146.5f, 2.8f, 2.8f, label = "sakthan_redbrick_clock_tower")

        // 3. Sakthan Municipal Space-Truss Gateway Arch spanning North Entry (X=7.0, Z=-142.0; 14m clear span!)
        val gateId = "term_sakthan_space_truss_gate"
        uniqueIds.add(gateId)
        run {
            val mb = SceneryMeshBuilder(240, 180)
            for (sx in floatArrayOf(-7.1f, 7.1f)) {
                mb.addTexturedBox(sx - 0.85f, -0.25f, -0.95f, sx + 0.85f, 6.45f, 0.95f, clockBrickMat)
                mb.addTexturedBox(sx - 0.95f, 5.8f, -1.05f, sx + 0.95f, 6.55f, 1.05f, royalBlueMat)
            }
            mb.addTexturedBox(-8.2f, 6.45f, -1.25f, 8.2f, 7.75f, 1.25f, spaceTrussMat)
            mb.addTexturedBox(-8.6f, 7.75f, -1.65f, 8.6f, 8.45f, 1.65f, royalBlueMat)
            val lod = mb.build()
            ctx.registerModel(SceneryModelAsset(gateId, SceneryAtlasGroup.BUILDINGS_AND_PROPS, 8.8f, 1.8f, 8.6f, lod, lod, maxDrawDist = 360f))
        }
        ctx.place(gateId, 7.0f, -142.0f)
        ctx.addObb(-0.1f, -142.0f, 0.9f, 1.0f, label = "sakthan_entry_arch_w")
        ctx.addObb(14.1f, -142.0f, 0.9f, 1.0f, label = "sakthan_entry_arch_e")
        ctx.place(TerminalSignBaker.gatewayBoardModelId(TerminalSignLayers.TERM_GATE_SAKTHAN), 7.0f, -140.6f, baseY = TERMINAL_GROUND_Y + 6.55f)

        // 4. BLOCK A — Main Boarding Concourse behind Bays 1..8 (X=-2.25, Z=-196.2; north curb -192.2 -> 10.7m clear of Bay 1..8 center -181.5!)
        val blockAId = "term_sakthan_block_a_spacetruss"
        uniqueIds.add(blockAId)
        run {
            val mb = SceneryMeshBuilder(460, 340)
            // Raised tiled platform (40m x 7.8m)
            mb.addTexturedBox(-20.0f, -0.25f, -3.9f, 20.0f, 0.38f, 3.9f, concreteMat, matTop = platformMat, uScaleTop = 14f, vScaleTop = 3f)
            // Twin rows of tubular space-truss steel columns
            for (i in 0..8) {
                val px = -18.4f + i * 4.6f
                mb.addTexturedBox(px - 0.22f, 0.38f, -2.8f, px + 0.22f, 5.2f, -2.35f, spaceTrussMat)
                mb.addTexturedBox(px - 0.22f, 0.38f, 2.35f, px + 0.22f, 5.2f, 2.8f, spaceTrussMat)
            }
            // Overhead steel space-truss lattice girder + royal-blue corrugated shed + translucent skylight strip
            mb.addTexturedBox(-20.8f, 5.05f, -3.6f, 20.8f, 5.75f, 3.6f, spaceTrussMat, uScaleFront = 12f)
            mb.addTexturedBox(-21.6f, 5.75f, -4.8f, 21.6f, 6.25f, -1.1f, royalBlueMat, uScaleTop = 14f, vScaleTop = 2f)
            mb.addTexturedBox(-21.6f, 5.75f, 1.1f, 21.6f, 6.25f, 4.8f, royalBlueMat, uScaleTop = 14f, vScaleTop = 2f)
            mb.addTexturedBox(-21.2f, 6.20f, -1.25f, 21.2f, 6.85f, 1.25f, skylightMat, uScaleTop = 12f)
            val lod = mb.build()
            ctx.registerModel(SceneryModelAsset(blockAId, SceneryAtlasGroup.BUILDINGS_AND_PROPS, 21.8f, 5.0f, 7.1f, lod, lod, maxDrawDist = 380f))
        }
        ctx.place(blockAId, -2.25f, -196.2f)
        ctx.addObb(-2.25f, -196.2f, 20.0f, 3.9f, label = "sakthan_block_a_platform")
        ctx.place(TerminalSignBaker.routeBoardModelId(TerminalSignLayers.TERM_ROUTES_SAKTHAN), -2.25f, -191.2f, baseY = TERMINAL_GROUND_Y + 5.15f)
        ctx.place(TerminalSignBaker.ledBoardModelId(TerminalSignLayers.TERM_INFO_SAKTHAN), -13.0f, -191.2f, baseY = TERMINAL_GROUND_Y + 5.05f)
        ctx.placePlatformAmenities(-2.25f, -195.8f, 1f, 0f, 0f, 1f, 36f, 0f, commuterCount = 18, seed = 51)

        // 5. BLOCK B (West Rural Bays 9-10) & BLOCK C (South KSRTC Bays 11-12) — 3 parallel royal-blue boarding blocks!
        val blockBCId = "term_sakthan_block_bc_shed"
        uniqueIds.add(blockBCId)
        run {
            val mb = SceneryMeshBuilder(260, 190)
            mb.addTexturedBox(-13.5f, -0.25f, -3.4f, 13.5f, 0.36f, 3.4f, concreteMat, matTop = platformMat, uScaleTop = 10f, vScaleTop = 2f)
            for (i in 0..4) {
                val px = -12.0f + i * 6.0f
                mb.addTexturedBox(px - 0.22f, 0.36f, -2.3f, px + 0.22f, 4.95f, -1.9f, spaceTrussMat)
                mb.addTexturedBox(px - 0.22f, 0.36f, 1.9f, px + 0.22f, 4.95f, 2.3f, spaceTrussMat)
            }
            mb.addTexturedBox(-14.2f, 4.90f, -3.8f, 14.2f, 5.45f, 3.8f, royalBlueMat, uScaleTop = 10f)
            mb.addTexturedBox(-13.4f, 5.45f, -0.95f, 13.4f, 5.90f, 0.95f, skylightMat, uScaleTop = 8f)
            val lod = mb.build()
            ctx.registerModel(SceneryModelAsset(blockBCId, SceneryAtlasGroup.BUILDINGS_AND_PROPS, 14.4f, 4.0f, 6.1f, lod, lod, maxDrawDist = 360f))
        }
        // Block B south of Bays 9-10 (-52/-44, -212) -> Z = -227.5
        ctx.place(blockBCId, -48.0f, -227.5f)
        ctx.addObb(-48.0f, -227.5f, 13.5f, 3.4f, label = "sakthan_block_b_platform")
        ctx.placePlatformAmenities(-48.0f, -227.0f, 1f, 0f, 0f, 1f, 24f, 0f, commuterCount = 8, seed = 52)
        // Block C south of Bays 11-12 (-16/-4, -228) -> Z = -244.0
        ctx.place(blockBCId, -8.0f, -244.0f)
        ctx.addObb(-8.0f, -244.0f, 13.5f, 3.4f, label = "sakthan_block_c_platform")
        ctx.placePlatformAmenities(-8.0f, -243.5f, 1f, 0f, 0f, 1f, 24f, 0f, commuterCount = 8, seed = 53)

        // 6. Municipal Enquiry, Timekeeper & Waiting Complex (West perimeter, clear of Clock Tower & Bay 1)
        val enquiryId = "term_sakthan_municipal_office"
        uniqueIds.add(enquiryId)
        run {
            val mb = SceneryMeshBuilder(220, 160)
            mb.addTexturedBox(-3.6f, -0.25f, -10.5f, 3.6f, 4.4f, 10.5f, creamMat, matRight = glassMat, uScaleSide = 4f)
            mb.addTexturedBox(-3.9f, 4.4f, -10.8f, 3.9f, 5.2f, 10.8f, royalBlueMat)
            mb.addTexturedBox(-3.5f, 5.2f, -10.4f, 3.5f, 7.6f, 10.4f, clockBrickMat)
            val lod = mb.build()
            ctx.registerModel(SceneryModelAsset(enquiryId, SceneryAtlasGroup.BUILDINGS_AND_PROPS, 4.0f, 11.0f, 7.8f, lod, lod, maxDrawDist = 340f))
        }
        ctx.place(enquiryId, -36.0f, -166.0f)
        ctx.addObb(-36.0f, -166.0f, 3.6f, 10.5f, label = "sakthan_municipal_enquiry")
        ctx.place(TerminalSignBaker.routeBoardModelId(TerminalSignLayers.TERM_ENQUIRY_TIMEKEEPER), -32.2f, -161.0f, yawRad = (PI * 0.5).toFloat(), baseY = TERMINAL_GROUND_Y + 3.5f)
        ctx.place(TerminalSignBaker.routeBoardModelId(TerminalSignLayers.TERM_WAITING_HALL_TICKET), -32.2f, -171.0f, yawRad = (PI * 0.5).toFloat(), baseY = TERMINAL_GROUND_Y + 3.5f)

        // 7. Outer East Commercial Shops Row (X=38.5, Z=-160.0; clear of Exit at X=26.5, Z=-198)
        val shopsId = "term_sakthan_outer_shops"
        uniqueIds.add(shopsId)
        run {
            val mb = SceneryMeshBuilder(220, 160)
            mb.addTexturedBox(-3.8f, -0.25f, -16.5f, 3.8f, 4.2f, 16.5f, creamMat, matLeft = SceneryMatFlags.packMat(BuildingAtlasLayers.SHUTTER_SHOP_OPEN_INTERIOR, SceneryMatFlags.OPAQUE_MATTE), uScaleSide = 6f)
            mb.addTexturedBox(-4.2f, 4.2f, -16.9f, 4.2f, 4.85f, 16.9f, royalBlueMat)
            val lod = mb.build()
            ctx.registerModel(SceneryModelAsset(shopsId, SceneryAtlasGroup.BUILDINGS_AND_PROPS, 4.4f, 17.0f, 5.0f, lod, lod, maxDrawDist = 320f))
        }
        ctx.place(shopsId, 38.5f, -160.0f)
        ctx.addObb(38.5f, -160.0f, 3.8f, 16.5f, label = "sakthan_east_shops")
        ctx.place(KeralaScenerySignBaker.shopFasciaModelId(SignAtlasLayers.SHOP_BAKERY), 34.4f, -151.0f, yawRad = (PI * 0.5).toFloat(), baseY = TERMINAL_GROUND_Y + 3.5f)
        ctx.place(KeralaScenerySignBaker.shopFasciaModelId(SignAtlasLayers.SHOP_HOTEL_MEALS), 34.4f, -169.0f, yawRad = (PI * 0.5).toFloat(), baseY = TERMINAL_GROUND_Y + 3.5f)

        // 8. Toilets, Water Kiosk, Entry/Exit Boards, Auto Stand, 2W Parking, High-Mast Floodlights & Layover Buses
        ctx.place(TerminalCommonElementsBuilder.MODEL_TOILET_BLOCK, -34.0f, -248.0f)
        ctx.addObb(-34.0f, -248.0f, 4.0f, 2.4f, label = "sakthan_toilet_block")
        ctx.place(TerminalCommonElementsBuilder.MODEL_WATER_KIOSK, -24.0f, -248.0f)
        ctx.place(TerminalSignBaker.freestandingFacilityModelId(TerminalSignLayers.TERM_TOILETS_WATER), -29.0f, -242.5f)

        ctx.placeEntryExitSigns(spec, 16.5f, -142.0f, 0f, 34.0f, -196.0f, (PI * 0.5).toFloat())
        ctx.place(TerminalSignBaker.freestandingFacilityModelId(TerminalSignLayers.TERM_RULES_BOARD), -14.0f, -142.0f)
        ctx.place(TerminalSignBaker.freestandingFacilityModelId(TerminalSignLayers.TERM_AUTO_TAXI_STAND), -58.0f, -186.0f, yawRad = (PI * 0.5).toFloat())
        for (i in 0..3) ctx.place(TerminalCommonElementsBuilder.MODEL_AUTO_RICKSHAW, -61.5f, -192.0f + i * 3.6f, yawRad = (PI * 0.5).toFloat())
        ctx.place(TerminalSignBaker.freestandingFacilityModelId(TerminalSignLayers.TERM_TWO_WHEELER_PARKING), 35.0f, -139.0f)
        for (i in 0..5) ctx.place(TerminalCommonElementsBuilder.MODEL_SCOOTER, 25.0f + i * 2.1f, -138.5f)

        // Parked layover buses in far SW annex corner (completely clear of all bays!)
        ctx.place(TerminalCommonElementsBuilder.MODEL_PARKED_KSRTC_BUS, -58.0f, -246.0f)
        ctx.addObb(-58.0f, -246.0f, 1.4f, 5.7f, label = "sakthan_layover_ksrtc")
        ctx.place(TerminalCommonElementsBuilder.MODEL_PARKED_PRIVATE_BUS, -50.0f, -246.0f)
        ctx.addObb(-50.0f, -246.0f, 1.4f, 5.7f, label = "sakthan_layover_pvt")

        // High-mast floodlight towers around perimeter
        ctx.place(TerminalCommonElementsBuilder.MODEL_HIGH_MAST, 24.0f, -144.0f)
        ctx.place(TerminalCommonElementsBuilder.MODEL_HIGH_MAST, -36.0f, -196.0f)
        ctx.place(TerminalCommonElementsBuilder.MODEL_HIGH_MAST, 12.0f, -252.0f)
        ctx.addCircle(24.0f, -144.0f, 0.5f, label = "sakthan_mast_ne")
        ctx.addCircle(-36.0f, -196.0f, 0.5f, label = "sakthan_mast_w")
        ctx.addCircle(12.0f, -252.0f, 0.5f, label = "sakthan_mast_s")

        ctx.signatures[spec.id] = TerminalVisualSignature(
            terminalId = spec.id, roofType = spec.roofType, paletteId = spec.paletteId,
            bayCount = spec.bays.size, uniqueArchModelIds = uniqueIds,
            uniqueSignLayers = setOf(TerminalSignLayers.TERM_GATE_SAKTHAN, TerminalSignLayers.TERM_ROUTES_SAKTHAN, TerminalSignLayers.TERM_INFO_SAKTHAN)
        )
    }
}
