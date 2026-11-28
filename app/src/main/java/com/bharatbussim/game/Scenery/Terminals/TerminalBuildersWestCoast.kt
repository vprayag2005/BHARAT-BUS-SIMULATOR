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

internal object TerminalBuildersWestCoast {

    // =========================================================================
    // 1. TRIPRAYAR BUS STAND — Calm Riverside Terminal (4 bays, tile & timber)
    // =========================================================================
    fun buildTriprayar(spec: BusTerminalSpec, ctx: TerminalBuildContext) {
        val uniqueIds = LinkedHashSet<String>()
        val tileMat = SceneryMatFlags.packMat(BuildingAtlasLayers.ROOF_MANGALORE_CLAY_TILE, SceneryMatFlags.ROUGH_RELIEF)
        val timberMat = SceneryMatFlags.packMat(BuildingAtlasLayers.TIMBER_LOG_STACK, SceneryMatFlags.ROUGH_RELIEF)
        val creamMat = SceneryMatFlags.packMat(BuildingAtlasLayers.WALL_CREAM_WEATHERED, SceneryMatFlags.OPAQUE_MATTE)
        val lateriteMat = SceneryMatFlags.packMat(BuildingAtlasLayers.LATERITE_CHUTTUMATHIL_WALL, SceneryMatFlags.ROUGH_RELIEF)
        val templeGoldMat = SceneryMatFlags.packMat(BuildingAtlasLayers.TEMPLE_WHITE_LATERITE_GOLD, SceneryMatFlags.OPAQUE_MATTE)
        val kalasamMat = SceneryMatFlags.packMat(BuildingAtlasLayers.TEMPLE_GOLDEN_COPPER_KALASAM, SceneryMatFlags.GLOSSY_METAL)
        val concreteMat = SceneryMatFlags.packMat(BuildingAtlasLayers.WALL_EXPOSED_CONCRETE_GREY, SceneryMatFlags.ROUGH_RELIEF)
        val shopMat = SceneryMatFlags.packMat(BuildingAtlasLayers.SHUTTER_SHOP_OPEN_INTERIOR, SceneryMatFlags.OPAQUE_MATTE)

        // 1. Apron slab (110m x 90m)
        val apronId = "term_triprayar_apron"
        uniqueIds.add(apronId)
        ctx.registerModel(
            TerminalCommonElementsBuilder.buildApronModel(
                apronId, halfX = 55f, halfZ = 45f,
                surfaceLayer = BuildingAtlasLayers.FOOTPATH_TILE_DRAIN_SLAB,
                borderLayer = BuildingAtlasLayers.LATERITE_CHUTTUMATHIL_WALL,
                tileScale = 6.5f
            )
        )
        ctx.place(apronId, -2137f, -2462f)

        // 2. Sree Rama Temple-Inspired Carved Timber & Mangalore-Tile Gateway Arch (clear span 13.0m, height 6.4m)
        val gateId = "term_triprayar_rama_gateway"
        uniqueIds.add(gateId)
        run {
            val mb = SceneryMeshBuilder(240, 180)
            for (sx in floatArrayOf(-6.8f, 6.8f)) {
                mb.addTexturedBox(sx - 0.95f, -0.25f, -1.05f, sx + 0.95f, 1.4f, 1.05f, lateriteMat)
                mb.addTexturedBox(sx - 0.72f, 1.4f, -0.82f, sx + 0.72f, 6.4f, 0.82f, templeGoldMat)
                mb.addTexturedBox(sx - 0.86f, 6.1f, -0.96f, sx + 0.86f, 6.6f, 0.96f, timberMat)
            }
            // Carved horizontal lintel beam + sloped Mangalore tile temple gable canopy
            mb.addTexturedBox(-7.9f, 6.35f, -1.15f, 7.9f, 7.35f, 1.15f, timberMat)
            TerminalCommonElementsBuilder.addPitchedRoof(mb, -8.4f, 8.4f, -1.85f, 1.85f, 7.35f, 9.65f, tileMat, templeGoldMat, ridgeAlongX = true)
            for (kx in floatArrayOf(-4.2f, 0f, 4.2f)) {
                mb.addEllipsoid(kx, 10.05f, 0f, 0.34f, 0.52f, 0.34f, kalasamMat, stacks = 4, slices = 6)
            }
            val lod = mb.build()
            ctx.registerModel(SceneryModelAsset(gateId, SceneryAtlasGroup.BUILDINGS_AND_PROPS, 8.6f, 2.0f, 10.6f, lod, lod, maxDrawDist = 340f))
        }
        // Span across Entry lane at X=-2184, Z=-2424 (entry runs +X, so yaw = PI/2 spans along Z!)
        ctx.place(gateId, -2184f, -2424f, yawRad = (PI * 0.5).toFloat())
        ctx.addObb(-2184f, -2430.8f, 1.0f, 1.0f, label = "triprayar_entry_arch_s")
        ctx.addObb(-2184f, -2417.2f, 1.0f, 1.0f, label = "triprayar_entry_arch_n")
        // Gateway name board mounted on west face of arch facing NH 66
        ctx.place(TerminalSignBaker.gatewayBoardModelId(TerminalSignLayers.TERM_GATE_TRIPRAYAR), -2185.3f, -2424f, yawRad = (PI * 0.5).toFloat(), baseY = TERMINAL_GROUND_Y + 6.45f)

        // 3. Mangalore-Tile Timber-Post Passenger Boarding Shelter (4 bays along Z = -2436..-2481)
        val shelterId = "term_triprayar_tile_shelter"
        uniqueIds.add(shelterId)
        run {
            val mb = SceneryMeshBuilder(320, 240)
            // Raised tiled platform (58m long x 7.5m deep)
            mb.addTexturedBox(-3.75f, -0.25f, -29.0f, 3.75f, 0.34f, 29.0f, lateriteMat, matTop = SceneryMatFlags.packMat(BuildingAtlasLayers.FOOTPATH_TILE_DRAIN_SLAB, SceneryMatFlags.OPAQUE_MATTE), uScaleTop = 3f, vScaleTop = 18f)
            // Carved teak timber posts in twin rows
            for (i in 0..8) {
                val pz = -26.5f + i * 6.625f
                mb.addTexturedBox(-2.85f, 0.34f, pz - 0.18f, -2.50f, 4.35f, pz + 0.18f, timberMat)
                mb.addTexturedBox(2.50f, 0.34f, pz - 0.18f, 2.85f, 4.35f, pz + 0.18f, timberMat)
            }
            // Low rear dwarf parapet wall
            mb.addTexturedBox(2.35f, 0.34f, -28.5f, 2.95f, 1.45f, 28.5f, creamMat, uScaleSide = 12f)
            // Timber truss eaves & authentic pitched Mangalore clay tile roof
            mb.addTexturedBox(-3.55f, 4.15f, -29.2f, 3.55f, 4.48f, 29.2f, timberMat)
            TerminalCommonElementsBuilder.addPitchedRoof(mb, -4.35f, 4.35f, -29.6f, 29.6f, 4.42f, 6.85f, tileMat, templeGoldMat, ridgeAlongX = false)
            val lod = mb.build()
            ctx.registerModel(SceneryModelAsset(shelterId, SceneryAtlasGroup.BUILDINGS_AND_PROPS, 4.4f, 29.8f, 7.0f, lod, lod, maxDrawDist = 340f))
        }
        ctx.place(shelterId, -2127.5f, -2458.5f)
        ctx.addObb(-2127.5f, -2458.5f, 3.7f, 29.0f, label = "triprayar_boarding_platform")
        // Route directory + LED boards mounted on shelter eaves facing bays
        ctx.place(TerminalSignBaker.routeBoardModelId(TerminalSignLayers.TERM_ROUTES_TRIPRAYAR), -2131.6f, -2446f, yawRad = (PI * 0.5).toFloat(), baseY = TERMINAL_GROUND_Y + 4.25f)
        ctx.place(TerminalSignBaker.ledBoardModelId(TerminalSignLayers.TERM_INFO_TRIPRAYAR), -2131.6f, -2470f, yawRad = (PI * 0.5).toFloat(), baseY = TERMINAL_GROUND_Y + 4.15f)
        ctx.placePlatformAmenities(-2128.5f, -2458.5f, 0f, 1f, -1f, 0f, 54f, (PI * 0.5).toFloat(), commuterCount = 12, seed = 11)

        // 4. Waiting Hall & Enquiry/Timekeeper Timber-Veranda Office (behind platform)
        val officeId = "term_triprayar_waiting_office"
        uniqueIds.add(officeId)
        run {
            val mb = SceneryMeshBuilder(220, 160)
            mb.addTexturedBox(-5.2f, -0.25f, -10.0f, 5.2f, 0.32f, 10.0f, lateriteMat)
            mb.addTexturedBox(-4.6f, 0.32f, -9.4f, 4.6f, 4.15f, 9.4f, creamMat, matLeft = SceneryMatFlags.packMat(BuildingAtlasLayers.WIN_OCHRE_SHUTTER_WOOD, SceneryMatFlags.OPAQUE_MATTE), uScaleSide = 4f)
            TerminalCommonElementsBuilder.addPitchedRoof(mb, -5.6f, 5.6f, -10.5f, 10.5f, 4.10f, 6.65f, tileMat, templeGoldMat, ridgeAlongX = false)
            val lod = mb.build()
            ctx.registerModel(SceneryModelAsset(officeId, SceneryAtlasGroup.BUILDINGS_AND_PROPS, 5.7f, 10.6f, 6.8f, lod, lod, maxDrawDist = 300f))
        }
        ctx.place(officeId, -2105f, -2446f)
        ctx.addObb(-2105f, -2446f, 5.2f, 10.0f, label = "triprayar_waiting_office")
        ctx.place(TerminalSignBaker.routeBoardModelId(TerminalSignLayers.TERM_ENQUIRY_TIMEKEEPER), -2109.9f, -2441f, yawRad = (PI * 0.5).toFloat(), baseY = TERMINAL_GROUND_Y + 3.15f)
        ctx.place(TerminalSignBaker.routeBoardModelId(TerminalSignLayers.TERM_WAITING_HALL_TICKET), -2109.9f, -2451f, yawRad = (PI * 0.5).toFloat(), baseY = TERMINAL_GROUND_Y + 3.15f)

        // 5. Toilet Block & Drinking Water Kiosk
        ctx.place(TerminalCommonElementsBuilder.MODEL_TOILET_BLOCK, -2105f, -2476f, yawRad = (-PI * 0.5).toFloat())
        ctx.addObb(-2105f, -2476f, 2.4f, 4.0f, label = "triprayar_toilet_block")
        ctx.place(TerminalSignBaker.freestandingFacilityModelId(TerminalSignLayers.TERM_TOILETS_WATER), -2112f, -2476f, yawRad = (PI * 0.5).toFloat())
        ctx.place(TerminalCommonElementsBuilder.MODEL_WATER_KIOSK, -2115f, -2464f, yawRad = (-PI * 0.5).toFloat())
        ctx.addObb(-2115f, -2464f, 1.1f, 1.8f, label = "triprayar_water_kiosk")

        // 6. Riverside Fish & Tea Stalls along North Frontage outside Entry Gate
        val stallId = "term_triprayar_fish_tea_stall"
        uniqueIds.add(stallId)
        run {
            val mb = SceneryMeshBuilder(140, 100)
            mb.addTexturedBox(-5.0f, -0.25f, -2.6f, 5.0f, 3.25f, 2.6f, matFront = shopMat, matBack = creamMat, matLeft = creamMat, matRight = creamMat, matTop = creamMat, uScaleFront = 2f)
            TerminalCommonElementsBuilder.addPitchedRoof(mb, -5.5f, 5.5f, -3.2f, 3.2f, 3.20f, 4.65f, tileMat, timberMat, ridgeAlongX = true)
            val lod = mb.build()
            ctx.registerModel(SceneryModelAsset(stallId, SceneryAtlasGroup.BUILDINGS_AND_PROPS, 5.6f, 3.3f, 4.8f, lod, lod, maxDrawDist = 260f))
        }
        ctx.place(stallId, -2166f, -2414.5f)
        ctx.addObb(-2166f, -2414.5f, 5.0f, 2.6f, label = "triprayar_tea_stall")
        ctx.place(KeralaScenerySignBaker.shopFasciaModelId(SignAtlasLayers.SHOP_TEA_CHAYAKADA), -2166f, -2417.3f, baseY = TERMINAL_GROUND_Y + 3.0f)

        ctx.place(stallId, -2148f, -2414.5f)
        ctx.addObb(-2148f, -2414.5f, 5.0f, 2.6f, label = "triprayar_fish_stall")
        ctx.place(KeralaScenerySignBaker.shopFasciaModelId(SignAtlasLayers.SHOP_FISH_MEAT), -2148f, -2417.3f, baseY = TERMINAL_GROUND_Y + 3.0f)

        // 7. Riverside Laterite Boundary Wall + Coconut & Banyan Trees along East Riverfront
        val wallId = "term_triprayar_river_wall"
        uniqueIds.add(wallId)
        ctx.registerModel(TerminalCommonElementsBuilder.buildWallModel(wallId, 86f, 1.55f, BuildingAtlasLayers.LATERITE_CHUTTUMATHIL_WALL, BuildingAtlasLayers.ROOF_MANGALORE_CLAY_TILE))
        ctx.place(wallId, -2078f, -2462f, yawRad = (PI * 0.5).toFloat())
        ctx.addObb(-2078f, -2462f, 0.5f, 43.0f, label = "triprayar_river_wall")

        // Riverside coconut & banyan trees (strictly > 6m clear of all buildings and > 80m from NH 66)
        ctx.place("tree_coconut_palm_v0", -2087f, -2422f, yawRad = 0.4f, scale = 0.95f)
        ctx.place("tree_coconut_palm_v1", -2087f, -2439f, yawRad = 1.9f, scale = 1.02f)
        ctx.place("tree_banyan_v0", -2087f, -2462f, yawRad = 0.8f, scale = 0.78f)
        ctx.place("tree_coconut_palm_v2", -2087f, -2486f, yawRad = 2.7f, scale = 0.96f)
        ctx.place("tree_coconut_palm_v0", -2087f, -2502f, yawRad = 4.1f, scale = 0.92f)
        for (tz in floatArrayOf(-2422f, -2439f, -2462f, -2486f, -2502f)) {
            ctx.addCircle(-2087f, tz, 0.45f, ImpactMaterial.TREE_WOOD, "triprayar_river_tree")
        }

        // 8. Kerbed Divider Island + Entry/Exit Signs + Rules + High-Mast Lights + Auto/2W Parking + Layover Bus
        ctx.place(TerminalCommonElementsBuilder.MODEL_GATE_DIVIDER_ISLAND, -2184f, -2461f, yawRad = (PI * 0.5).toFloat())
        ctx.addObb(-2184f, -2461f, 1.1f, 7.0f, label = "triprayar_gate_divider")
        ctx.placeEntryExitSigns(spec, -2184f, -2433.5f, (PI * 0.5).toFloat(), -2184f, -2488.5f, (PI * 0.5).toFloat())
        ctx.place(TerminalSignBaker.freestandingFacilityModelId(TerminalSignLayers.TERM_RULES_BOARD), -2184f, -2454f, yawRad = (PI * 0.5).toFloat())

        // Auto stand & 2W parking along South Perimeter (clear of exit road Z=-2498)
        ctx.place(TerminalSignBaker.freestandingFacilityModelId(TerminalSignLayers.TERM_AUTO_TAXI_STAND), -2156f, -2508f)
        for (i in 0..3) ctx.place(TerminalCommonElementsBuilder.MODEL_AUTO_RICKSHAW, -2166f + i * 3.4f, -2506f, yawRad = 0.1f)
        ctx.place(TerminalSignBaker.freestandingFacilityModelId(TerminalSignLayers.TERM_TWO_WHEELER_PARKING), -2132f, -2508f)
        for (i in 0..5) ctx.place(TerminalCommonElementsBuilder.MODEL_SCOOTER, -2140f + i * 2.1f, -2506.5f)

        // Parked bus in SE layover corner + lighting & CCTV
        ctx.place(TerminalCommonElementsBuilder.MODEL_PARKED_PRIVATE_BUS, -2102f, -2498f, yawRad = (PI * 0.5).toFloat())
        ctx.addObb(-2102f, -2498f, 5.7f, 1.4f, label = "triprayar_layover_bus")
        ctx.place(TerminalCommonElementsBuilder.MODEL_HIGH_MAST, -2116f, -2420f)
        ctx.place(TerminalCommonElementsBuilder.MODEL_HIGH_MAST, -2116f, -2504f)
        ctx.place(TerminalCommonElementsBuilder.MODEL_CCTV_POLE, -2168f, -2435f)
        ctx.addCircle(-2116f, -2420f, 0.5f, label = "triprayar_mast_n")
        ctx.addCircle(-2116f, -2504f, 0.5f, label = "triprayar_mast_s")

        ctx.signatures[spec.id] = TerminalVisualSignature(
            terminalId = spec.id, roofType = spec.roofType, paletteId = spec.paletteId,
            bayCount = spec.bays.size, uniqueArchModelIds = uniqueIds,
            uniqueSignLayers = setOf(TerminalSignLayers.TERM_GATE_TRIPRAYAR, TerminalSignLayers.TERM_ROUTES_TRIPRAYAR, TerminalSignLayers.TERM_INFO_TRIPRAYAR)
        )
    }

    // =========================================================================
    // 2. CHAVAKKAD BUS STAND — Coastal Terminal (6 bays, white & sea-blue arch)
    // =========================================================================
    fun buildChavakkad(spec: BusTerminalSpec, ctx: TerminalBuildContext) {
        val uniqueIds = LinkedHashSet<String>()
        val seaBlueMat = SceneryMatFlags.packMat(BuildingAtlasLayers.NH544_TOLL_ADMIN_BLUE_ACP, SceneryMatFlags.GLOSSY_METAL)
        val whiteStuccoMat = SceneryMatFlags.packMat(BuildingAtlasLayers.COLONIAL_CREAM_STUCCO_PORTICO, SceneryMatFlags.OPAQUE_MATTE)
        val gulfStoneMat = SceneryMatFlags.packMat(BuildingAtlasLayers.WALL_GULF_STONE_ORNATE, SceneryMatFlags.OPAQUE_MATTE)
        val glassMat = SceneryMatFlags.packMat(BuildingAtlasLayers.WIN_MODERN_TINTED_GLASS, SceneryMatFlags.GLOSSY_METAL)
        val steelMat = SceneryMatFlags.packMat(BuildingAtlasLayers.TRUSS_SPACEFRAME_STEEL, SceneryMatFlags.GLOSSY_METAL)
        val fishTileMat = SceneryMatFlags.packMat(BuildingAtlasLayers.COASTAL_FISH_MARKET_TILES, SceneryMatFlags.OPAQUE_MATTE)
        val mosqueMat = SceneryMatFlags.packMat(BuildingAtlasLayers.MOSQUE_GREEN_WHITE_ARCH, SceneryMatFlags.OPAQUE_MATTE)
        val churchMat = SceneryMatFlags.packMat(BuildingAtlasLayers.CHURCH_WHITE_ARCH_GLASS, SceneryMatFlags.OPAQUE_MATTE)

        // 1. Coastal weathered concrete apron (132m x 88m)
        val apronId = "term_chavakkad_apron"
        uniqueIds.add(apronId)
        ctx.registerModel(
            TerminalCommonElementsBuilder.buildApronModel(
                apronId, halfX = 66f, halfZ = 44f,
                surfaceLayer = BuildingAtlasLayers.WALL_EXPOSED_CONCRETE_GREY,
                borderLayer = BuildingAtlasLayers.COASTAL_FISH_MARKET_TILES,
                tileScale = 8.0f
            )
        )
        ctx.place(apronId, -4300f, 943f)

        // 2. White & Sea-Blue Arched Steel-Truss Gateway over West Entry (X=-4340, Z=910)
        val gateId = "term_chavakkad_coastal_arch"
        uniqueIds.add(gateId)
        run {
            val mb = SceneryMeshBuilder(220, 160)
            for (sx in floatArrayOf(-6.8f, 6.8f)) {
                mb.addTexturedBox(sx - 0.85f, -0.25f, -0.95f, sx + 0.85f, 6.3f, 0.95f, whiteStuccoMat)
                mb.addTexturedBox(sx - 0.96f, 2.6f, -1.04f, sx + 0.96f, 3.2f, 1.04f, seaBlueMat)
            }
            mb.addTexturedBox(-7.7f, 6.2f, -1.1f, 7.7f, 7.3f, 1.1f, seaBlueMat)
            TerminalCommonElementsBuilder.addArchedCanopyShell(mb, halfX = 8.0f, halfZ = 1.6f, eaveY = 7.3f, crownY = 9.4f, segments = 6, roofMat = whiteStuccoMat, trimMat = seaBlueMat, archAlongX = true)
            val lod = mb.build()
            ctx.registerModel(SceneryModelAsset(gateId, SceneryAtlasGroup.BUILDINGS_AND_PROPS, 8.2f, 1.8f, 9.6f, lod, lod, maxDrawDist = 340f))
        }
        ctx.place(gateId, -4340f, 910f)
        ctx.addObb(-4346.8f, 910f, 0.9f, 1.0f, label = "chavakkad_entry_arch_w")
        ctx.addObb(-4333.2f, 910f, 0.9f, 1.0f, label = "chavakkad_entry_arch_e")
        ctx.place(TerminalSignBaker.gatewayBoardModelId(TerminalSignLayers.TERM_GATE_CHAVAKKAD), -4340f, 908.7f, baseY = TERMINAL_GROUND_Y + 6.3f)

        // 3. Gulf-Style 2-Storey Commercial & Enquiry Block along South Entrance Frontage (between Entry & Exit!)
        val gulfId = "term_chavakkad_gulf_commercial"
        uniqueIds.add(gulfId)
        run {
            val mb = SceneryMeshBuilder(260, 200)
            mb.addTexturedBox(-21.0f, -0.25f, -5.8f, 21.0f, 0.30f, 5.8f, whiteStuccoMat)
            mb.addTexturedBox(-20.4f, 0.30f, -5.4f, 20.4f, 4.4f, 5.4f, matFront = SceneryMatFlags.packMat(BuildingAtlasLayers.SHOPFRONT_GLASS_SHOWROOM, SceneryMatFlags.GLOSSY_METAL), matBack = gulfStoneMat, matLeft = gulfStoneMat, matRight = gulfStoneMat, matTop = gulfStoneMat, uScaleFront = 6f)
            mb.addTexturedBox(-20.8f, 4.4f, -5.8f, 20.8f, 4.85f, 5.8f, seaBlueMat)
            mb.addTexturedBox(-20.4f, 4.85f, -5.4f, 20.4f, 8.9f, 5.4f, matFront = glassMat, matBack = glassMat, matLeft = whiteStuccoMat, matRight = whiteStuccoMat, matTop = whiteStuccoMat, uScaleFront = 6f)
            mb.addTexturedBox(-21.2f, 8.9f, -6.0f, 21.2f, 9.65f, 6.0f, seaBlueMat)
            // Ornamental Gulf parapet arches
            for (ax in floatArrayOf(-14f, -7f, 0f, 7f, 14f)) {
                mb.addEllipsoid(ax, 10.15f, 0f, 2.2f, 1.15f, 2.2f, gulfStoneMat, stacks = 4, slices = 7)
            }
            val lod = mb.build()
            ctx.registerModel(SceneryModelAsset(gulfId, SceneryAtlasGroup.BUILDINGS_AND_PROPS, 21.4f, 6.1f, 11.4f, lod, lod, maxDrawDist = 360f))
        }
        ctx.place(gulfId, -4302f, 910f)
        ctx.addObb(-4302f, 910f, 21.0f, 5.8f, label = "chavakkad_gulf_commercial")
        ctx.place(TerminalSignBaker.gatewayBoardModelId(TerminalSignLayers.TERM_GATE_CHAVAKKAD), -4302f, 903.9f, baseY = TERMINAL_GROUND_Y + 4.9f)
        ctx.place(TerminalSignBaker.routeBoardModelId(TerminalSignLayers.TERM_ENQUIRY_TIMEKEEPER), -4302f, 916.2f, baseY = TERMINAL_GROUND_Y + 3.4f)
        ctx.place(TerminalSignBaker.ledBoardModelId(TerminalSignLayers.TERM_INFO_CHAVAKKAD), -4312f, 916.2f, baseY = TERMINAL_GROUND_Y + 3.3f)

        // 4. 6-Bay White & Sea-Blue Arched Steel-Truss Boarding Canopy (Z = 972, facing bays at Z = 952)
        val canopyId = "term_chavakkad_arched_canopy"
        uniqueIds.add(canopyId)
        run {
            val mb = SceneryMeshBuilder(360, 260)
            // Raised platform 76m x 8.4m
            mb.addTexturedBox(-38.0f, -0.25f, -4.2f, 38.0f, 0.36f, 4.2f, whiteStuccoMat, matTop = fishTileMat, uScaleTop = 18f, vScaleTop = 3f)
            // Steel V-truss columns along 6 bay modules
            for (i in 0..6) {
                val px = -35.0f + i * 11.66f
                mb.addTexturedBox(px - 0.24f, 0.36f, -3.1f, px + 0.24f, 5.1f, -2.6f, steelMat)
                mb.addTexturedBox(px - 0.24f, 0.36f, 2.6f, px + 0.24f, 5.1f, 3.1f, steelMat)
                mb.addTexturedBox(px - 0.16f, 4.75f, -3.4f, px + 0.16f, 5.15f, 3.4f, seaBlueMat)
            }
            // Flowing arched sea-blue & white steel truss vault
            TerminalCommonElementsBuilder.addArchedCanopyShell(mb, halfX = 39.2f, halfZ = 5.4f, eaveY = 5.05f, crownY = 7.45f, segments = 8, roofMat = whiteStuccoMat, trimMat = seaBlueMat, archAlongX = false)
            val lod = mb.build()
            ctx.registerModel(SceneryModelAsset(canopyId, SceneryAtlasGroup.BUILDINGS_AND_PROPS, 39.4f, 5.6f, 7.6f, lod, lod, maxDrawDist = 360f))
        }
        ctx.place(canopyId, -4303f, 972f)
        ctx.addObb(-4303f, 972f, 38.0f, 4.2f, label = "chavakkad_boarding_platform")
        ctx.place(TerminalSignBaker.routeBoardModelId(TerminalSignLayers.TERM_ROUTES_CHAVAKKAD), -4303f, 966.5f, baseY = TERMINAL_GROUND_Y + 4.9f)
        ctx.place(TerminalSignBaker.routeBoardModelId(TerminalSignLayers.TERM_WAITING_HALL_TICKET), -4322f, 966.5f, baseY = TERMINAL_GROUND_Y + 4.7f)
        ctx.placePlatformAmenities(-4303f, 971f, 1f, 0f, 0f, -1f, 72f, PI.toFloat(), commuterCount = 16, seed = 23)

        // 5. Fish-Market Side Lane Stalls along West Perimeter
        val fishLaneId = "term_chavakkad_fish_lane_stalls"
        uniqueIds.add(fishLaneId)
        run {
            val mb = SceneryMeshBuilder(160, 120)
            mb.addTexturedBox(-3.2f, -0.25f, -18.0f, 3.2f, 3.6f, 18.0f, fishTileMat, matRight = SceneryMatFlags.packMat(BuildingAtlasLayers.MARKET_STALL_COUNTER, SceneryMatFlags.OPAQUE_MATTE), uScaleSide = 6f)
            mb.addTexturedBox(-3.6f, 3.6f, -18.4f, 3.8f, 4.1f, 18.4f, seaBlueMat)
            val lod = mb.build()
            ctx.registerModel(SceneryModelAsset(fishLaneId, SceneryAtlasGroup.BUILDINGS_AND_PROPS, 3.8f, 18.5f, 4.2f, lod, lod, maxDrawDist = 280f))
        }
        ctx.place(fishLaneId, -4363f, 946f)
        ctx.addObb(-4363f, 946f, 3.2f, 18.0f, label = "chavakkad_fish_lane")
        ctx.place(KeralaScenerySignBaker.shopFasciaModelId(SignAtlasLayers.Z5_SIGN_CVK_FISH_MARKET), -4359.5f, 946f, yawRad = (PI * 0.5).toFloat(), baseY = TERMINAL_GROUND_Y + 3.4f)

        // 6. Mosque-Dome & Church-Spire Skyline Accent Structures along East Perimeter (inside plot)
        val skylineId = "term_chavakkad_coastal_skyline"
        uniqueIds.add(skylineId)
        run {
            val mb = SceneryMeshBuilder(220, 160)
            // South-east coastal mosque minaret & dome facade
            mb.addTexturedBox(-4.5f, -0.25f, -12.0f, 4.5f, 7.2f, -1.5f, mosqueMat)
            mb.addEllipsoid(0f, 8.8f, -6.7f, 3.1f, 2.3f, 3.1f, mosqueMat, stacks = 5, slices = 8)
            mb.addTexturedBox(-1.0f, 7.2f, -11.5f, 1.0f, 13.4f, -9.5f, whiteStuccoMat)
            // North-east white coastal church gable & bell tower
            mb.addTexturedBox(-4.5f, -0.25f, 1.5f, 4.5f, 7.8f, 12.0f, churchMat)
            mb.addTexturedBox(-1.4f, 7.8f, 5.2f, 1.4f, 14.5f, 8.2f, churchMat)
            val lod = mb.build()
            ctx.registerModel(SceneryModelAsset(skylineId, SceneryAtlasGroup.BUILDINGS_AND_PROPS, 4.8f, 12.2f, 14.8f, lod, lod, maxDrawDist = 360f))
        }
        ctx.place(skylineId, -4237f, 946f)
        ctx.addObb(-4237f, 946f, 4.5f, 12.0f, label = "chavakkad_skyline_block")

        // 7. Toilets, Water Kiosk, Entry/Exit Signs, Auto Stand, 2W Parking, Parked Bus, Lighting
        ctx.place(TerminalCommonElementsBuilder.MODEL_TOILET_BLOCK, -4241f, 922f, yawRad = (PI * 0.5).toFloat())
        ctx.addObb(-4241f, 922f, 2.4f, 4.0f, label = "chavakkad_toilet_block")
        ctx.place(TerminalCommonElementsBuilder.MODEL_WATER_KIOSK, -4242f, 931f, yawRad = (PI * 0.5).toFloat())
        ctx.place(TerminalSignBaker.freestandingFacilityModelId(TerminalSignLayers.TERM_TOILETS_WATER), -4248f, 922f, yawRad = (PI * 0.5).toFloat())

        ctx.placeEntryExitSigns(spec, -4331f, 907f, 0f, -4272f, 907f, 0f)
        ctx.place(TerminalSignBaker.freestandingFacilityModelId(TerminalSignLayers.TERM_RULES_BOARD), -4302f, 924f)
        ctx.place(TerminalSignBaker.freestandingFacilityModelId(TerminalSignLayers.TERM_AUTO_TAXI_STAND), -4358f, 904f)
        for (i in 0..3) ctx.place(TerminalCommonElementsBuilder.MODEL_AUTO_RICKSHAW, -4364f + i * 3.2f, 908f)
        ctx.place(TerminalSignBaker.freestandingFacilityModelId(TerminalSignLayers.TERM_TWO_WHEELER_PARKING), -4243f, 904f)
        for (i in 0..5) ctx.place(TerminalCommonElementsBuilder.MODEL_SCOOTER, -4249f + i * 2.0f, 908f)

        ctx.place(TerminalCommonElementsBuilder.MODEL_PARKED_PRIVATE_BUS, -4354f, 976f)
        ctx.addObb(-4354f, 976f, 1.4f, 5.7f, label = "chavakkad_layover_bus")
        ctx.place(TerminalCommonElementsBuilder.MODEL_HIGH_MAST, -4352f, 922f)
        ctx.place(TerminalCommonElementsBuilder.MODEL_HIGH_MAST, -4250f, 976f)
        ctx.addCircle(-4352f, 922f, 0.5f, label = "chavakkad_mast_sw")
        ctx.addCircle(-4250f, 976f, 0.5f, label = "chavakkad_mast_ne")

        ctx.signatures[spec.id] = TerminalVisualSignature(
            terminalId = spec.id, roofType = spec.roofType, paletteId = spec.paletteId,
            bayCount = spec.bays.size, uniqueArchModelIds = uniqueIds,
            uniqueSignLayers = setOf(TerminalSignLayers.TERM_GATE_CHAVAKKAD, TerminalSignLayers.TERM_ROUTES_CHAVAKKAD, TerminalSignLayers.TERM_INFO_CHAVAKKAD)
        )
    }

    // =========================================================================
    // 4. GURUVAYUR BUS STAND — Grand Pilgrim Hub (10 bays, gopuram & granite)
    // =========================================================================
    fun buildGuruvayur(spec: BusTerminalSpec, ctx: TerminalBuildContext) {
        val uniqueIds = LinkedHashSet<String>()
        val graniteMat = SceneryMatFlags.packMat(BuildingAtlasLayers.RAILWAY_PLATFORM_GRANITE_TACTILE, SceneryMatFlags.GLOSSY_METAL)
        val templeWhiteMat = SceneryMatFlags.packMat(BuildingAtlasLayers.TEMPLE_WHITE_LATERITE_GOLD, SceneryMatFlags.OPAQUE_MATTE)
        val copperRoofMat = SceneryMatFlags.packMat(BuildingAtlasLayers.TEMPLE_COPPER_ROOF_SHIKHARA, SceneryMatFlags.GLOSSY_METAL)
        val kalasamMat = SceneryMatFlags.packMat(BuildingAtlasLayers.TEMPLE_GOLDEN_COPPER_KALASAM, SceneryMatFlags.GLOSSY_METAL)
        val lampWallMat = SceneryMatFlags.packMat(BuildingAtlasLayers.GURUVAYUR_TEMPLE_LAMP_WALL, SceneryMatFlags.EMISSIVE_SIGN)
        val flowerMat = SceneryMatFlags.packMat(BuildingAtlasLayers.GOODS_FLOWER_GARLANDS_UMBRELLA, SceneryMatFlags.OPAQUE_MATTE)
        val tileMat = SceneryMatFlags.packMat(BuildingAtlasLayers.ROOF_MANGALORE_CLAY_TILE, SceneryMatFlags.ROUGH_RELIEF)

        // 1. Polished granite pilgrim apron (146m x 94m)
        val apronId = "term_guruvayur_granite_apron"
        uniqueIds.add(apronId)
        ctx.registerModel(
            TerminalCommonElementsBuilder.buildApronModel(
                apronId, halfX = 73f, halfZ = 47f,
                surfaceLayer = BuildingAtlasLayers.RAILWAY_PLATFORM_GRANITE_TACTILE,
                borderLayer = BuildingAtlasLayers.TEMPLE_WHITE_LATERITE_GOLD,
                tileScale = 6.0f
            )
        )
        ctx.place(apronId, -2732.5f, 1326f)

        // 2. Multi-Tier Kerala Temple-Style Gopuram Entrance Gateway (spans Entry X=-2688, Z=1294; 13.6m wide, 6.5m tall clear!)
        val gopuramId = "term_guruvayur_gopuram_gate"
        uniqueIds.add(gopuramId)
        run {
            val mb = SceneryMeshBuilder(340, 260)
            for (sx in floatArrayOf(-7.1f, 7.1f)) {
                mb.addTexturedBox(sx - 1.05f, -0.25f, -1.25f, sx + 1.05f, 6.5f, 1.25f, matFront = lampWallMat, matBack = lampWallMat, matLeft = templeWhiteMat, matRight = templeWhiteMat, matTop = templeWhiteMat)
            }
            // Tier 1 beam & sloped copper roof
            mb.addTexturedBox(-8.6f, 6.45f, -1.55f, 8.6f, 7.65f, 1.55f, templeWhiteMat)
            TerminalCommonElementsBuilder.addPitchedRoof(mb, -9.2f, 9.2f, -2.35f, 2.35f, 7.60f, 9.8f, copperRoofMat, templeWhiteMat, ridgeAlongX = true)
            // Tier 2 smaller gopuram crown
            mb.addTexturedBox(-5.6f, 9.5f, -1.35f, 5.6f, 11.4f, 1.35f, matFront = lampWallMat, matBack = templeWhiteMat, matLeft = templeWhiteMat, matRight = templeWhiteMat, matTop = templeWhiteMat)
            TerminalCommonElementsBuilder.addPitchedRoof(mb, -6.2f, 6.2f, -1.95f, 1.95f, 11.35f, 13.4f, copperRoofMat, kalasamMat, ridgeAlongX = true)
            // 5 Golden Kalasam finials
            for (kx in floatArrayOf(-3.6f, -1.8f, 0f, 1.8f, 3.6f)) {
                mb.addEllipsoid(kx, 13.85f, 0f, 0.30f, 0.56f, 0.30f, kalasamMat, stacks = 4, slices = 6)
            }
            val lod = mb.build()
            ctx.registerModel(SceneryModelAsset(gopuramId, SceneryAtlasGroup.BUILDINGS_AND_PROPS, 9.4f, 2.5f, 14.5f, lod, lod, maxDrawDist = 380f))
        }
        ctx.place(gopuramId, -2688f, 1294f)
        ctx.addObb(-2695.1f, 1294f, 1.1f, 1.3f, label = "guruvayur_gopuram_w")
        ctx.addObb(-2680.9f, 1294f, 1.1f, 1.3f, label = "guruvayur_gopuram_e")
        ctx.place(TerminalSignBaker.gatewayBoardModelId(TerminalSignLayers.TERM_GATE_GURUVAYUR), -2688f, 1292.3f, baseY = TERMINAL_GROUND_Y + 6.5f)

        // 3. Long 10-Bay Pilgrim Queue Shelter & Granite Concourse (Z = 1353, facing bays at Z = 1332)
        val queueShelterId = "term_guruvayur_pilgrim_shelter"
        uniqueIds.add(queueShelterId)
        run {
            val mb = SceneryMeshBuilder(420, 320)
            // Wide polished granite boarding concourse (114m x 9.6m)
            mb.addTexturedBox(-57.0f, -0.25f, -4.8f, 57.0f, 0.38f, 4.8f, templeWhiteMat, matTop = graniteMat, uScaleTop = 26f, vScaleTop = 3f)
            // Warm cream-gold carved columns for 10 bays
            for (i in 0..10) {
                val px = -54.0f + i * 10.8f
                mb.addTexturedBox(px - 0.28f, 0.38f, -3.7f, px + 0.28f, 4.9f, -3.1f, templeWhiteMat)
                mb.addTexturedBox(px - 0.28f, 0.38f, 3.1f, px + 0.28f, 4.9f, 3.7f, templeWhiteMat)
            }
            // Traditional stepped Kerala pitched temple-style canopy roof with glowing vilakku fascia
            mb.addTexturedBox(-57.5f, 4.65f, -4.3f, 57.5f, 5.15f, 4.3f, lampWallMat)
            TerminalCommonElementsBuilder.addPitchedRoof(mb, -58.4f, 58.4f, -5.6f, 5.6f, 5.10f, 8.25f, copperRoofMat, templeWhiteMat, ridgeAlongX = true)
            for (kx in floatArrayOf(-44f, -22f, 0f, 22f, 44f)) {
                mb.addEllipsoid(kx, 8.65f, 0f, 0.35f, 0.55f, 0.35f, kalasamMat, stacks = 3, slices = 6)
            }
            val lod = mb.build()
            ctx.registerModel(SceneryModelAsset(queueShelterId, SceneryAtlasGroup.BUILDINGS_AND_PROPS, 58.6f, 5.8f, 9.2f, lod, lod, maxDrawDist = 380f))
        }
        ctx.place(queueShelterId, -2733f, 1353f)
        ctx.addObb(-2733f, 1353f, 57.0f, 4.8f, label = "guruvayur_pilgrim_concourse")
        ctx.place(TerminalSignBaker.routeBoardModelId(TerminalSignLayers.TERM_ROUTES_GURUVAYUR), -2715f, 1347.8f, baseY = TERMINAL_GROUND_Y + 4.7f)
        ctx.place(TerminalSignBaker.ledBoardModelId(TerminalSignLayers.TERM_INFO_GURUVAYUR), -2751f, 1347.8f, baseY = TERMINAL_GROUND_Y + 4.6f)
        // Stainless pilgrim queue railings & dense pilgrim crowds (26 commuters!)
        for (i in 0..11) {
            ctx.place(TerminalCommonElementsBuilder.MODEL_RAILING_4M, -2782f + i * 8.8f, 1349.6f)
        }
        ctx.placePlatformAmenities(-2733f, 1352.5f, 1f, 0f, 0f, -1f, 108f, PI.toFloat(), commuterCount = 26, seed = 41)

        // 4. Pooja, Flower, Coconut & Ghee Stalls Colonnade along East Edge (toward East Nada temple)
        val poojaId = "term_guruvayur_pooja_colonnade"
        uniqueIds.add(poojaId)
        run {
            val mb = SceneryMeshBuilder(220, 160)
            mb.addTexturedBox(-3.6f, -0.25f, -26.0f, 3.6f, 3.9f, 26.0f, templeWhiteMat, matLeft = flowerMat, uScaleSide = 10f)
            TerminalCommonElementsBuilder.addPitchedRoof(mb, -4.4f, 4.4f, -26.6f, 26.6f, 3.85f, 5.65f, tileMat, templeWhiteMat, ridgeAlongX = false)
            val lod = mb.build()
            ctx.registerModel(SceneryModelAsset(poojaId, SceneryAtlasGroup.BUILDINGS_AND_PROPS, 4.5f, 26.8f, 5.8f, lod, lod, maxDrawDist = 300f))
        }
        ctx.place(poojaId, -2662f, 1334f)
        ctx.addObb(-2662f, 1334f, 3.6f, 26.0f, label = "guruvayur_pooja_stalls")
        ctx.place(KeralaScenerySignBaker.shopFasciaModelId(SignAtlasLayers.Z5_SIGN_GVR_PRASADAM_FLOWERS), -2665.8f, 1322f, yawRad = (PI * 0.5).toFloat(), baseY = TERMINAL_GROUND_Y + 3.4f)
        ctx.place(KeralaScenerySignBaker.shopFasciaModelId(SignAtlasLayers.SHOP_FLOWER_COCONUT), -2665.8f, 1346f, yawRad = (PI * 0.5).toFloat(), baseY = TERMINAL_GROUND_Y + 3.4f)

        // 5. Pilgrim Lodge, Enquiry & Waiting Complex along South Perimeter between Entry & Exit
        val lodgeId = "term_guruvayur_pilgrim_enquiry"
        uniqueIds.add(lodgeId)
        run {
            val mb = SceneryMeshBuilder(220, 160)
            mb.addTexturedBox(-22.0f, -0.25f, -4.8f, 22.0f, 4.3f, 4.8f, matFront = lampWallMat, matBack = lampWallMat, matLeft = templeWhiteMat, matRight = templeWhiteMat, matTop = templeWhiteMat, uScaleFront = 6f)
            mb.addTexturedBox(-21.6f, 4.3f, -4.5f, 21.6f, 7.9f, 4.5f, SceneryMatFlags.packMat(BuildingAtlasLayers.WALL_OCHRE_WEATHERED, SceneryMatFlags.OPAQUE_MATTE))
            TerminalCommonElementsBuilder.addPitchedRoof(mb, -22.8f, 22.8f, -5.4f, 5.4f, 7.85f, 10.4f, tileMat, templeWhiteMat, ridgeAlongX = true)
            val lod = mb.build()
            ctx.registerModel(SceneryModelAsset(lodgeId, SceneryAtlasGroup.BUILDINGS_AND_PROPS, 23.0f, 5.6f, 10.6f, lod, lod, maxDrawDist = 340f))
        }
        ctx.place(lodgeId, -2732f, 1284f)
        ctx.addObb(-2732f, 1284f, 22.0f, 4.8f, label = "guruvayur_pilgrim_enquiry")
        ctx.place(KeralaScenerySignBaker.shopFasciaModelId(SignAtlasLayers.Z5_SIGN_GVR_PILGRIM_LODGE), -2732f, 1279.0f, baseY = TERMINAL_GROUND_Y + 4.4f)
        ctx.place(TerminalSignBaker.routeBoardModelId(TerminalSignLayers.TERM_ENQUIRY_TIMEKEEPER), -2732f, 1289.1f, baseY = TERMINAL_GROUND_Y + 3.4f)
        ctx.place(TerminalSignBaker.routeBoardModelId(TerminalSignLayers.TERM_WAITING_HALL_TICKET), -2746f, 1289.1f, baseY = TERMINAL_GROUND_Y + 3.4f)

        // 6. Expanded Pilgrim Toilets & Water Kiosks at NW Corner + Entry/Exit Signs + Auto/2W + Layover Buses
        ctx.place(TerminalCommonElementsBuilder.MODEL_TOILET_BLOCK, -2799f, 1361f)
        ctx.addObb(-2799f, 1361f, 4.0f, 2.4f, label = "guruvayur_toilet_1")
        ctx.place(TerminalCommonElementsBuilder.MODEL_WATER_KIOSK, -2798f, 1351f, yawRad = (PI * 0.5).toFloat())
        ctx.place(TerminalSignBaker.freestandingFacilityModelId(TerminalSignLayers.TERM_TOILETS_WATER), -2792f, 1356f, yawRad = (PI * 0.5).toFloat())

        ctx.placeEntryExitSigns(spec, -2697f, 1286f, 0f, -2766f, 1286f, 0f)
        ctx.place(TerminalSignBaker.freestandingFacilityModelId(TerminalSignLayers.TERM_RULES_BOARD), -2732f, 1295f)
        ctx.place(TerminalSignBaker.freestandingFacilityModelId(TerminalSignLayers.TERM_AUTO_TAXI_STAND), -2668f, 1282f)
        for (i in 0..3) ctx.place(TerminalCommonElementsBuilder.MODEL_AUTO_RICKSHAW, -2673f + i * 3.1f, 1286f)
        ctx.place(TerminalSignBaker.freestandingFacilityModelId(TerminalSignLayers.TERM_TWO_WHEELER_PARKING), -2798f, 1283f)
        for (i in 0..5) ctx.place(TerminalCommonElementsBuilder.MODEL_SCOOTER, -2803f + i * 2.0f, 1287f)

        ctx.place(TerminalCommonElementsBuilder.MODEL_PARKED_KSRTC_BUS, -2800f, 1322f)
        ctx.addObb(-2800f, 1322f, 1.4f, 5.7f, label = "guruvayur_layover_bus_1")
        ctx.place(TerminalCommonElementsBuilder.MODEL_PARKED_PRIVATE_BUS, -2800f, 1304f)
        ctx.addObb(-2800f, 1304f, 1.4f, 5.7f, label = "guruvayur_layover_bus_2")

        ctx.place(TerminalCommonElementsBuilder.MODEL_HIGH_MAST, -2674f, 1364f)
        ctx.place(TerminalCommonElementsBuilder.MODEL_HIGH_MAST, -2792f, 1364f)
        ctx.addCircle(-2674f, 1364f, 0.5f, label = "guruvayur_mast_ne")
        ctx.addCircle(-2792f, 1364f, 0.5f, label = "guruvayur_mast_nw")

        ctx.signatures[spec.id] = TerminalVisualSignature(
            terminalId = spec.id, roofType = spec.roofType, paletteId = spec.paletteId,
            bayCount = spec.bays.size, uniqueArchModelIds = uniqueIds,
            uniqueSignLayers = setOf(TerminalSignLayers.TERM_GATE_GURUVAYUR, TerminalSignLayers.TERM_ROUTES_GURUVAYUR, TerminalSignLayers.TERM_INFO_GURUVAYUR)
        )
    }
}
