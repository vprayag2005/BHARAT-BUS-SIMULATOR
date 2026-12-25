package com.bharatbussim.game.scenery.props

import com.bharatbussim.game.scenery.SceneryAtlasGroup
import com.bharatbussim.game.scenery.SceneryMatFlags
import com.bharatbussim.game.scenery.SceneryMeshBuilder
import com.bharatbussim.game.scenery.SceneryModelAsset
import com.bharatbussim.game.scenery.buildings.BuildingAtlasLayers
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin

/**
 * Generates authentic Kerala town & rural roadside street furniture, infrastructure, shopfront clutter,
 * vendor stalls, parked vehicles, and rural water/paddy edge props (all rendered with BUILDINGS_AND_PROPS atlas).
 * Strictly zero traffic signals and zero dummy/untextured primitives.
 */
internal object KeralaPropsMeshGenerator {

    // Infrastructure & Street Furniture
    const val MODEL_KSEB_ELECTRIC_POLE = "prop_kseb_electric_pole"
    const val MODEL_KSEB_TRANSFORMER = "prop_kseb_transformer"
    const val MODEL_OVERHEAD_WIRE_SPAN = "prop_overhead_wire_span"
    const val MODEL_BUS_STOP_SHELTER = "prop_bus_stop_shelter"
    const val MODEL_STREET_PARTY_WALL = "prop_street_party_wall"
    const val MODEL_FOOTPATH_DRAIN_SLAB = "prop_footpath_drain_slab"
    const val MODEL_COMPOUND_WALL_GATE = "prop_compound_wall_gate"
    const val MODEL_MILESTONE_STONE = "prop_milestone_stone"
    const val MODEL_TELEPHONE_BOX = "prop_telephone_box"
    const val MODEL_GARBAGE_BIN = "prop_garbage_bin"
    const val MODEL_STREETLIGHT_SINGLE = "prop_streetlight_single"
    const val MODEL_DRAIN_COVER_GRATE = "prop_drain_cover_grate"
    const val MODEL_CORNER_BOLLARD_POST = "prop_corner_bollard_post"
    const val MODEL_WAYSIDE_SHRINE_KURISHADI = "prop_wayside_shrine_kurishadi"

    // Shopfront Goods & Roadside Vendors
    const val MODEL_SHOP_GOODS_PRODUCE = "prop_shop_goods_produce"
    const val MODEL_TEA_SHOP_CABINET = "prop_tea_shop_cabinet"
    const val MODEL_FLOWER_VENDOR_UMBRELLA = "prop_flower_vendor_umbrella"
    const val MODEL_WOODEN_HANDCART = "prop_wooden_handcart"
    const val MODEL_MARKET_CRATE_STALL = "prop_market_crate_stall"
    const val MODEL_NURSERY_PLANT_POTS = "prop_nursery_plant_pots"
    const val MODEL_TIMBER_LOG_STACK = "prop_timber_log_stack"
    const val MODEL_STACKED_TYRES = "prop_stacked_tyres"

    // Parked Roadside Vehicles (strictly placed on shopfront verges outside road boundaries)
    const val MODEL_PARKED_AUTO_RICKSHAW = "prop_parked_auto"
    const val MODEL_PARKED_SCOOTER_BIKE = "prop_parked_scooter"
    const val MODEL_PARKED_DELIVERY_VAN = "prop_parked_van"
    const val MODEL_PARKED_LORRY = "prop_parked_lorry"

    // Rural & Coastal Landscape Features
    const val MODEL_RURAL_POND_KULAM = "prop_rural_pond"
    const val MODEL_PADDY_BUND_EDGE = "prop_paddy_bund"
    const val MODEL_HARBOUR_BOAT = "prop_harbour_boat"
    const val MODEL_FISHING_NETS_RACK = "prop_fishing_nets_rack"

    fun buildAllPropModels(): Map<String, SceneryModelAsset> {
        val out = LinkedHashMap<String, SceneryModelAsset>(32)
        out[MODEL_KSEB_ELECTRIC_POLE] = buildKsebElectricPole()
        out[MODEL_KSEB_TRANSFORMER] = buildKsebTransformer()
        out[MODEL_OVERHEAD_WIRE_SPAN] = buildOverheadWireSpan()
        out[MODEL_BUS_STOP_SHELTER] = buildBusStopShelter()
        out[MODEL_STREET_PARTY_WALL] = buildStreetPartyWall()
        out[MODEL_FOOTPATH_DRAIN_SLAB] = buildFootpathDrainSlab()
        out[MODEL_COMPOUND_WALL_GATE] = buildCompoundWallGate()
        out[MODEL_MILESTONE_STONE] = buildMilestoneStone()
        out[MODEL_TELEPHONE_BOX] = buildTelephoneBox()
        out[MODEL_GARBAGE_BIN] = buildGarbageBin()
        out[MODEL_STREETLIGHT_SINGLE] = buildStreetlightSingle()
        out[MODEL_DRAIN_COVER_GRATE] = buildDrainCoverGrate()
        out[MODEL_CORNER_BOLLARD_POST] = buildCornerBollardPost()
        out[MODEL_WAYSIDE_SHRINE_KURISHADI] = buildWaysideShrineKurishadi()
        out[MODEL_SHOP_GOODS_PRODUCE] = buildShopGoodsProduce()
        out[MODEL_TEA_SHOP_CABINET] = buildTeaShopCabinet()
        out[MODEL_FLOWER_VENDOR_UMBRELLA] = buildFlowerVendorUmbrella()
        out[MODEL_WOODEN_HANDCART] = buildWoodenHandcart()
        out[MODEL_MARKET_CRATE_STALL] = buildMarketCrateStall()
        out[MODEL_NURSERY_PLANT_POTS] = buildNurseryPlantPots()
        out[MODEL_TIMBER_LOG_STACK] = buildTimberLogStack()
        out[MODEL_STACKED_TYRES] = buildStackedTyres()
        out[MODEL_PARKED_AUTO_RICKSHAW] = buildParkedAutoRickshaw()
        out[MODEL_PARKED_SCOOTER_BIKE] = buildParkedScooterBike()
        out[MODEL_PARKED_DELIVERY_VAN] = buildParkedDeliveryVan()
        out[MODEL_PARKED_LORRY] = buildParkedLorry()
        out[MODEL_RURAL_POND_KULAM] = buildRuralPondKulam()
        out[MODEL_PADDY_BUND_EDGE] = buildPaddyBundEdge()
        out[MODEL_HARBOUR_BOAT] = buildHarbourBoat()
        out[MODEL_FISHING_NETS_RACK] = buildFishingNetsRack()
        return out
    }

    /**
     * Concrete KSEB electric post (8.4m tall) with twin galvanized steel crossarms, ceramic insulators,
     * streetlamp arm projecting slightly toward the verge, and yellow/black hazard base stripe.
     */
    private fun buildKsebElectricPole(): SceneryModelAsset {
        val mb = SceneryMeshBuilder(160, 140)
        val poleMat = SceneryMatFlags.packMat(BuildingAtlasLayers.METAL_RUSTED_IRON_POLE, SceneryMatFlags.ROUGH_RELIEF)
        val insMat = SceneryMatFlags.packMat(BuildingAtlasLayers.TANK_SINTEX_WHITE_SOLAR, SceneryMatFlags.GLOSSY_METAL)
        val lampGlow = SceneryMatFlags.packMat(BuildingAtlasLayers.GOODS_FLOWER_GARLANDS_UMBRELLA, SceneryMatFlags.EMISSIVE_SIGN)

        // Tapered rectangular concrete KSEB post
        mb.addTexturedBox(-0.14f, -0.35f, -0.14f, 0.14f, 8.40f, 0.14f, poleMat, uScaleFront = 0.5f, vScaleFront = 1.0f)
        // Upper crossarm (3-phase HT line) at y = 7.85m
        mb.addTexturedBox(-0.92f, 7.82f, -0.06f, 0.92f, 7.94f, 0.06f, poleMat)
        // Lower crossarm (LT line) at y = 6.95m
        mb.addTexturedBox(-0.74f, 6.92f, -0.06f, 0.74f, 7.02f, 0.06f, poleMat)
        // Porcelain pin insulators
        for (ix in listOf(-0.82f, 0f, 0.82f)) {
            mb.addEllipsoid(ix, 8.05f, 0f, 0.07f, 0.12f, 0.07f, insMat, stacks = 3, slices = 5)
        }
        for (ix in listOf(-0.62f, 0.62f)) {
            mb.addEllipsoid(ix, 7.12f, 0f, 0.06f, 0.10f, 0.06f, insMat, stacks = 3, slices = 5)
        }
        // Streetlight bracket arm facing -Z (roadside) at y = 6.35m
        mb.addTexturedBox(-0.04f, 6.30f, -1.25f, 0.04f, 6.38f, 0f, poleMat)
        mb.addTexturedBox(-0.16f, 6.22f, -1.42f, 0.16f, 6.34f, -1.04f, lampGlow)

        val lod0 = mb.build()
        return SceneryModelAsset(
            id = MODEL_KSEB_ELECTRIC_POLE,
            atlasGroup = SceneryAtlasGroup.BUILDINGS_AND_PROPS,
            halfX = 0.95f, halfZ = 1.45f, heightY = 8.5f,
            lod0 = lod0, lod1 = lod0,
            lod0MaxDist = 90f, lod1MaxDist = 185f, maxDrawDist = 220f
        )
    }

    /**
     * Twin-pole mounted KSEB distribution transformer with cooling fins & fenced laterite plinth.
     */
    private fun buildKsebTransformer(): SceneryModelAsset {
        val mb = SceneryMeshBuilder(160, 140)
        val poleMat = SceneryMatFlags.packMat(BuildingAtlasLayers.METAL_RUSTED_IRON_POLE, SceneryMatFlags.ROUGH_RELIEF)
        val bodyMat = SceneryMatFlags.packMat(BuildingAtlasLayers.AWNING_CORRUGATED_BLUE_RUST, SceneryMatFlags.ROUGH_RELIEF)
        val concreteMat = SceneryMatFlags.packMat(BuildingAtlasLayers.WALL_EXPOSED_CONCRETE_GREY, SceneryMatFlags.ROUGH_RELIEF)
        val insMat = SceneryMatFlags.packMat(BuildingAtlasLayers.TANK_SINTEX_WHITE_SOLAR, SceneryMatFlags.GLOSSY_METAL)

        // Concrete plinth
        mb.addTexturedBox(-1.45f, -0.35f, -0.85f, 1.45f, 0.35f, 0.85f, concreteMat)
        // Twin KSEB concrete poles
        mb.addTexturedBox(-1.12f, 0.35f, -0.14f, -0.84f, 7.6f, 0.14f, poleMat)
        mb.addTexturedBox(0.84f, 0.35f, -0.14f, 1.12f, 7.6f, 0.14f, poleMat)
        // Steel mounting platform at y = 3.2m
        mb.addTexturedBox(-1.25f, 3.15f, -0.55f, 1.25f, 3.32f, 0.55f, poleMat)
        // Ribbed metallic transformer tank + top oil conservator drum + HV ceramic bushings
        mb.addTexturedBox(-0.78f, 3.32f, -0.52f, 0.78f, 4.72f, 0.52f, bodyMat, uScaleFront = 2f, vScaleFront = 1f)
        mb.addCurvedTube(floatArrayOf(-0.62f, 0.62f), floatArrayOf(5.05f, 5.05f), floatArrayOf(0f, 0f), floatArrayOf(0.24f, 0.24f), 7, bodyMat, windMax = 0f)
        for (bx in listOf(-0.48f, 0f, 0.48f)) {
            mb.addCurvedTube(floatArrayOf(bx, bx), floatArrayOf(4.72f, 5.38f), floatArrayOf(-0.28f, -0.28f), floatArrayOf(0.06f, 0.04f), 5, insMat, windMax = 0f)
        }
        // Top crossarm
        mb.addTexturedBox(-1.35f, 7.1f, -0.08f, 1.35f, 7.24f, 0.08f, poleMat)

        val lod0 = mb.build()
        return SceneryModelAsset(
            id = MODEL_KSEB_TRANSFORMER,
            atlasGroup = SceneryAtlasGroup.BUILDINGS_AND_PROPS,
            halfX = 1.5f, halfZ = 0.9f, heightY = 7.7f,
            lod0 = lod0, lod1 = lod0,
            lod0MaxDist = 90f, lod1MaxDist = 180f, maxDrawDist = 215f
        )
    }

    /**
     * Normalized 1.0m-span sagging catenary overhead wire bundle (3 HV wires + 2 lower cable lines).
     * Scaled uniformly along pole-to-pole span (placed centered between consecutive KSEB poles).
     * Note: Since instance scale is uniform, we model a standard 30.0m wire span with 1.15m natural catenary sag
     * so when scaled slightly (0.85..1.15) between poles spaced 26–34m apart, wires connect naturally!
     */
    private fun buildOverheadWireSpan(): SceneryModelAsset {
        val mb = SceneryMeshBuilder(220, 200)
        val wireMat = SceneryMatFlags.packMat(BuildingAtlasLayers.TANK_SINTEX_BLACK_RIBBED, SceneryMatFlags.OPAQUE_MATTE)
        val spanHalf = 15.0f
        val segs = 8

        data class WireDef(val lateralX: Float, val attachY: Float, val sagM: Float, val radius: Float)
        val wires = listOf(
            WireDef(-0.78f, 8.04f, 1.05f, 0.032f),
            WireDef(0.00f, 8.04f, 1.12f, 0.032f),
            WireDef(0.78f, 8.04f, 1.05f, 0.032f),
            WireDef(-0.60f, 7.08f, 1.38f, 0.028f),
            WireDef(0.60f, 7.08f, 1.46f, 0.028f)
        )

        for (w in wires) {
            val sx = FloatArray(segs + 1)
            val sy = FloatArray(segs + 1)
            val sz = FloatArray(segs + 1)
            val sr = FloatArray(segs + 1)
            for (i in 0..segs) {
                val u = (i.toFloat() / segs.toFloat()) * 2f - 1f // -1..+1 along Z
                sx[i] = w.lateralX
                sz[i] = u * spanHalf
                sy[i] = w.attachY - w.sagM * (1f - u * u) // parabolic catenary sag
                sr[i] = w.radius
            }
            mb.addCurvedTube(sx, sy, sz, sr, sides = 4, packedMat = wireMat, windMax = 0f, capTop = false)
        }

        val lod0 = mb.build()
        return SceneryModelAsset(
            id = MODEL_OVERHEAD_WIRE_SPAN,
            atlasGroup = SceneryAtlasGroup.BUILDINGS_AND_PROPS,
            halfX = 1.0f, halfZ = 15.2f, heightY = 8.2f,
            lod0 = lod0, lod1 = lod0,
            lod0MaxDist = 85f, lod1MaxDist = 165f, maxDrawDist = 185f
        )
    }

    /**
     * Kerala concrete & steel waiting bus stop shelter (4.6m wide) with bench & sloped awning roof.
     */
    private fun buildBusStopShelter(): SceneryModelAsset {
        val mb = SceneryMeshBuilder(140, 120)
        val wallMat = SceneryMatFlags.packMat(BuildingAtlasLayers.WALL_CREAM_WEATHERED, SceneryMatFlags.ROUGH_RELIEF)
        val roofMat = SceneryMatFlags.packMat(BuildingAtlasLayers.AWNING_CORRUGATED_BLUE_RUST, SceneryMatFlags.ROUGH_RELIEF)
        val ironMat = SceneryMatFlags.packMat(BuildingAtlasLayers.METAL_RUSTED_IRON_POLE, SceneryMatFlags.GLOSSY_METAL)
        val tileMat = SceneryMatFlags.packMat(BuildingAtlasLayers.FOOTPATH_TILE_DRAIN_SLAB, SceneryMatFlags.OPAQUE_MATTE)

        // Concrete waiting platform
        mb.addTexturedBox(-2.45f, -0.35f, -1.15f, 2.45f, 0.22f, 1.15f, tileMat)
        // Rear weathered wall + side wing panels
        mb.addTexturedBox(-2.25f, 0.22f, 0.72f, 2.25f, 2.65f, 0.94f, wallMat)
        mb.addTexturedBox(-2.25f, 0.22f, -0.25f, -2.05f, 2.65f, 0.72f, wallMat)
        mb.addTexturedBox(2.05f, 0.22f, -0.25f, 2.25f, 2.65f, 0.72f, wallMat)
        // Concrete passenger bench
        mb.addTexturedBox(-1.95f, 0.22f, 0.20f, 1.95f, 0.72f, 0.72f, tileMat)
        // Front steel columns
        mb.addTexturedBox(-2.18f, 0.22f, -0.95f, -2.06f, 2.75f, -0.83f, ironMat)
        mb.addTexturedBox(2.06f, 0.22f, -0.95f, 2.18f, 2.75f, -0.83f, ironMat)
        // Sloped corrugated roof canopy
        mb.addTexturedBox(-2.55f, 2.65f, -1.30f, 2.55f, 2.86f, 1.15f, roofMat)

        val lod0 = mb.build()
        return SceneryModelAsset(
            id = MODEL_BUS_STOP_SHELTER,
            atlasGroup = SceneryAtlasGroup.BUILDINGS_AND_PROPS,
            halfX = 2.6f, halfZ = 1.35f, heightY = 3.2f,
            lod0 = lod0, lod1 = lod0,
            lod0MaxDist = 95f, lod1MaxDist = 200f, maxDrawDist = 235f
        )
    }

    /**
     * Modular 8.0m town footpath paved slab + covered roadside drainage channel & kerbstones.
     */
    private fun buildStreetPartyWall(): SceneryModelAsset {
        val wall = SceneryMeshBuilder(20, 10)
        val plaster = SceneryMatFlags.packMat(BuildingAtlasLayers.WALL_EXPOSED_CONCRETE_GREY, SceneryMatFlags.ROUGH_RELIEF)
        wall.addTexturedBox(-0.5f, -0.30f, -0.07f, 0.5f, 3.25f, 0.07f, plaster)
        val sharedWall = wall.build()
        return SceneryModelAsset(
            MODEL_STREET_PARTY_WALL, SceneryAtlasGroup.BUILDINGS_AND_PROPS, 0.5f, 0.07f, 3.25f,
            sharedWall, sharedWall, lod0MaxDist = 55f, lod1MaxDist = 160f, maxDrawDist = 360f
        )
    }

    private fun buildFootpathDrainSlab(): SceneryModelAsset {
        val mb = SceneryMeshBuilder(48, 36)
        val fpMat = SceneryMatFlags.packMat(BuildingAtlasLayers.FOOTPATH_TILE_DRAIN_SLAB, SceneryMatFlags.ROUGH_RELIEF)
        val concreteMat = SceneryMatFlags.packMat(BuildingAtlasLayers.WALL_EXPOSED_CONCRETE_GREY, SceneryMatFlags.ROUGH_RELIEF)
        mb.addTexturedBox(
            -4.0f, -0.35f, -0.95f,
            4.0f, 0.16f, 0.95f,
            matFront = fpMat, matBack = concreteMat, matLeft = concreteMat, matRight = concreteMat, matTop = fpMat,
            uScaleFront = 4.0f, vScaleFront = 0.25f, uScaleTop = 4.0f, vScaleTop = 1.0f
        )
        val lod0 = mb.build()
        return SceneryModelAsset(
            id = MODEL_FOOTPATH_DRAIN_SLAB,
            atlasGroup = SceneryAtlasGroup.BUILDINGS_AND_PROPS,
            halfX = 4.0f, halfZ = 1.0f, heightY = 0.2f,
            lod0 = lod0, lod1 = lod0,
            lod0MaxDist = 90f, lod1MaxDist = 180f, maxDrawDist = 210f
        )
    }

    /**
     * 6.4m Laterite & Plastered Kerala Compound Wall with pillars and wrought-iron gate bay.
     */
    private fun buildCompoundWallGate(): SceneryModelAsset {
        val mb = SceneryMeshBuilder(96, 80)
        val wallMat = SceneryMatFlags.packMat(BuildingAtlasLayers.COMPOUND_WALL_LATERITE_GATE, SceneryMatFlags.ROUGH_RELIEF)
        val capMat = SceneryMatFlags.packMat(BuildingAtlasLayers.WALL_CREAM_WEATHERED, SceneryMatFlags.ROUGH_RELIEF)
        // Left & right laterite walls + corner pillars
        mb.addTexturedBox(-3.2f, -0.35f, -0.18f, -1.1f, 1.48f, 0.18f, wallMat, uScaleFront = 1.0f, vScaleFront = 1.0f)
        mb.addTexturedBox(1.1f, -0.35f, -0.18f, 3.2f, 1.48f, 0.18f, wallMat, uScaleFront = 1.0f, vScaleFront = 1.0f)
        // Gate pillars
        mb.addTexturedBox(-1.24f, -0.35f, -0.26f, -0.94f, 1.82f, 0.26f, capMat)
        mb.addTexturedBox(0.94f, -0.35f, -0.26f, 1.24f, 1.82f, 0.26f, capMat)
        // Iron gate leaf
        mb.addTexturedBox(-0.94f, 0.12f, -0.05f, 0.94f, 1.52f, 0.05f, wallMat, uScaleFront = 0.45f, vScaleFront = 1.0f)

        val lod0 = mb.build()
        return SceneryModelAsset(
            id = MODEL_COMPOUND_WALL_GATE,
            atlasGroup = SceneryAtlasGroup.BUILDINGS_AND_PROPS,
            halfX = 3.25f, halfZ = 0.35f, heightY = 1.85f,
            lod0 = lod0, lod1 = lod0,
            lod0MaxDist = 95f, lod1MaxDist = 210f, maxDrawDist = 240f
        )
    }

    /**
     * Classic Indian NH / Kerala SH curved-top yellow/white kilometer milestone stone.
     */
    private fun buildMilestoneStone(): SceneryModelAsset {
        val mb = SceneryMeshBuilder(48, 36)
        val baseMat = SceneryMatFlags.packMat(BuildingAtlasLayers.WALL_CREAM_WEATHERED, SceneryMatFlags.ROUGH_RELIEF)
        val topMat = SceneryMatFlags.packMat(BuildingAtlasLayers.VEHICLE_AUTO_YELLOW_BLACK, SceneryMatFlags.OPAQUE_MATTE)
        mb.addTexturedBox(-0.24f, -0.25f, -0.14f, 0.24f, 0.62f, 0.14f, baseMat)
        mb.addTexturedBox(-0.22f, 0.62f, -0.13f, 0.22f, 0.92f, 0.13f, topMat, uScaleFront = 0.3f, vScaleFront = 0.3f)
        val lod0 = mb.build()
        return SceneryModelAsset(
            id = MODEL_MILESTONE_STONE,
            atlasGroup = SceneryAtlasGroup.BUILDINGS_AND_PROPS,
            halfX = 0.28f, halfZ = 0.18f, heightY = 0.95f,
            lod0 = lod0, lod1 = lod0,
            lod0MaxDist = 60f, lod1MaxDist = 105f, maxDrawDist = 115f
        )
    }

    private fun buildTelephoneBox(): SceneryModelAsset {
        val mb = SceneryMeshBuilder(48, 36)
        val boxMat = SceneryMatFlags.packMat(BuildingAtlasLayers.WALL_FADED_BLUE_WEATHERED, SceneryMatFlags.GLOSSY_METAL)
        val concreteMat = SceneryMatFlags.packMat(BuildingAtlasLayers.WALL_EXPOSED_CONCRETE_GREY, SceneryMatFlags.ROUGH_RELIEF)
        mb.addTexturedBox(-0.42f, -0.25f, -0.34f, 0.42f, 0.28f, 0.34f, concreteMat)
        mb.addTexturedBox(-0.36f, 0.28f, -0.28f, 0.36f, 1.42f, 0.28f, boxMat)
        val lod0 = mb.build()
        return SceneryModelAsset(
            id = MODEL_TELEPHONE_BOX,
            atlasGroup = SceneryAtlasGroup.BUILDINGS_AND_PROPS,
            halfX = 0.45f, halfZ = 0.36f, heightY = 1.45f,
            lod0 = lod0, lod1 = lod0,
            lod0MaxDist = 65f, lod1MaxDist = 115f, maxDrawDist = 128f
        )
    }

    private fun buildGarbageBin(): SceneryModelAsset {
        val mb = SceneryMeshBuilder(64, 48)
        val binMat = SceneryMatFlags.packMat(BuildingAtlasLayers.WALL_PALE_GREEN_WEATHERED, SceneryMatFlags.GLOSSY_METAL)
        val darkMat = SceneryMatFlags.packMat(BuildingAtlasLayers.TANK_SINTEX_BLACK_RIBBED, SceneryMatFlags.OPAQUE_MATTE)
        mb.addCurvedTube(floatArrayOf(0f, 0f), floatArrayOf(-0.15f, 1.02f), floatArrayOf(0f, 0f), floatArrayOf(0.38f, 0.44f), 8, binMat, capTop = false)
        mb.addCurvedTube(floatArrayOf(0f, 0f), floatArrayOf(0.95f, 1.05f), floatArrayOf(0f, 0f), floatArrayOf(0.45f, 0.45f), 8, darkMat, capTop = true)
        val lod0 = mb.build()
        return SceneryModelAsset(
            id = MODEL_GARBAGE_BIN,
            atlasGroup = SceneryAtlasGroup.BUILDINGS_AND_PROPS,
            halfX = 0.46f, halfZ = 0.46f, heightY = 1.08f,
            lod0 = lod0, lod1 = lod0,
            lod0MaxDist = 55f, lod1MaxDist = 100f, maxDrawDist = 112f
        )
    }

    /**
     * Shopfront outdoor merchandise cluster: stacked jute rice sacks, plastic buckets, vegetable crates,
     * heap of green coconuts, hanging yellow Nendran banana bunches & tabletop weighing scale.
     */
    private fun buildShopGoodsProduce(): SceneryModelAsset {
        val mb = SceneryMeshBuilder(140, 120)
        val prodMat = SceneryMatFlags.packMat(BuildingAtlasLayers.GOODS_COCONUT_BANANA_VEG, SceneryMatFlags.OPAQUE_MATTE)
        val sackMat = SceneryMatFlags.packMat(BuildingAtlasLayers.GOODS_TEA_CABINET_SACKS, SceneryMatFlags.ROUGH_RELIEF)
        val ironMat = SceneryMatFlags.packMat(BuildingAtlasLayers.METAL_RUSTED_IRON_POLE, SceneryMatFlags.GLOSSY_METAL)

        // Vegetable & plastic bucket crates
        mb.addTexturedBox(-1.15f, -0.14f, -0.45f, -0.35f, 0.68f, 0.35f, prodMat)
        mb.addTexturedBox(-0.28f, -0.14f, -0.45f, 0.48f, 0.56f, 0.35f, prodMat)
        // Stacked jute rice/onion sacks
        mb.addEllipsoid(0.88f, 0.30f, 0.05f, 0.36f, 0.34f, 0.32f, sackMat, stacks = 4, slices = 6)
        mb.addEllipsoid(0.88f, 0.72f, 0.08f, 0.30f, 0.28f, 0.28f, sackMat, stacks = 4, slices = 6)
        // Heap of Kerala coconuts
        mb.addEllipsoid(-0.78f, 0.80f, -0.05f, 0.32f, 0.22f, 0.28f, prodMat, stacks = 3, slices = 6)
        // Weighing scale on crate
        mb.addTexturedBox(0.02f, 0.56f, -0.18f, 0.26f, 0.92f, 0.08f, ironMat)

        val lod0 = mb.build()
        return SceneryModelAsset(
            id = MODEL_SHOP_GOODS_PRODUCE,
            atlasGroup = SceneryAtlasGroup.BUILDINGS_AND_PROPS,
            halfX = 1.25f, halfZ = 0.50f, heightY = 1.15f,
            lod0 = lod0, lod1 = lod0,
            lod0MaxDist = 60f, lod1MaxDist = 115f, maxDrawDist = 130f
        )
    }

    /**
     * Iconic Kerala Chayakada (Tea Shop) counter with glass snack showcase cabinet, brass tea kettle & wooden bench.
     */
    private fun buildTeaShopCabinet(): SceneryModelAsset {
        val mb = SceneryMeshBuilder(120, 100)
        val cabMat = SceneryMatFlags.packMat(BuildingAtlasLayers.GOODS_TEA_CABINET_SACKS, SceneryMatFlags.GLOSSY_METAL)
        val brassMat = SceneryMatFlags.packMat(BuildingAtlasLayers.GOODS_FLOWER_GARLANDS_UMBRELLA, SceneryMatFlags.GLOSSY_METAL)
        val woodMat = SceneryMatFlags.packMat(BuildingAtlasLayers.WIN_OCHRE_SHUTTER_WOOD, SceneryMatFlags.ROUGH_RELIEF)

        // Wooden tea counter base
        mb.addTexturedBox(-0.95f, -0.14f, -0.38f, 0.95f, 0.86f, 0.38f, woodMat)
        // Glass snack cabinet on top (Pazham Pori, Vada, Bonda)
        mb.addTexturedBox(-0.82f, 0.86f, -0.32f, 0.22f, 1.56f, 0.30f, cabMat)
        // Boiling brass samovar / tea kettle beside glass cabinet
        mb.addCurvedTube(floatArrayOf(0.58f, 0.58f), floatArrayOf(0.86f, 1.38f), floatArrayOf(0f, 0f), floatArrayOf(0.18f, 0.15f), 7, brassMat)
        // Wooden tea-drinker bench in front
        mb.addTexturedBox(-0.85f, 0.44f, -1.05f, 0.85f, 0.52f, -0.68f, woodMat)
        mb.addTexturedBox(-0.76f, -0.14f, -0.98f, -0.66f, 0.44f, -0.74f, woodMat)
        mb.addTexturedBox(0.66f, -0.14f, -0.98f, 0.76f, 0.44f, -0.74f, woodMat)

        val lod0 = mb.build()
        return SceneryModelAsset(
            id = MODEL_TEA_SHOP_CABINET,
            atlasGroup = SceneryAtlasGroup.BUILDINGS_AND_PROPS,
            halfX = 1.0f, halfZ = 1.1f, heightY = 1.6f,
            lod0 = lod0, lod1 = lod0,
            lod0MaxDist = 60f, lod1MaxDist = 115f, maxDrawDist = 130f
        )
    }

    /**
     * Roadside Kerala Flower Garland & Coconut Vendor Stall (especially dense near Guruvayur & Triprayar temples)
     * with colorful striped vendor umbrella, hanging jasmine/marigold garlands & coconut basket.
     */
    private fun buildFlowerVendorUmbrella(): SceneryModelAsset {
        val mb = SceneryMeshBuilder(160, 140)
        val flowMat = SceneryMatFlags.packMat(BuildingAtlasLayers.GOODS_FLOWER_GARLANDS_UMBRELLA, SceneryMatFlags.OPAQUE_MATTE)
        val prodMat = SceneryMatFlags.packMat(BuildingAtlasLayers.GOODS_COCONUT_BANANA_VEG, SceneryMatFlags.OPAQUE_MATTE)
        val poleMat = SceneryMatFlags.packMat(BuildingAtlasLayers.METAL_RUSTED_IRON_POLE, SceneryMatFlags.GLOSSY_METAL)

        // Vendor table covered with flowers & offering coconuts
        mb.addTexturedBox(-1.10f, -0.14f, -0.58f, 1.10f, 0.86f, 0.58f, flowMat)
        // Basket of temple coconuts beside stall
        mb.addEllipsoid(-0.68f, 1.05f, 0.05f, 0.34f, 0.24f, 0.32f, prodMat, stacks = 3, slices = 6)
        mb.addEllipsoid(0.55f, 1.08f, -0.04f, 0.36f, 0.26f, 0.30f, flowMat, stacks = 3, slices = 6)
        // Central umbrella shaft
        mb.addCurvedTube(floatArrayOf(0f, 0f), floatArrayOf(-0.18f, 2.58f), floatArrayOf(0f, 0f), floatArrayOf(0.04f, 0.035f), 5, poleMat)
        // Colorful 8-sided conical roadside vendor umbrella
        val uRadius = 1.52f
        val uRimY = 2.18f
        val uTipY = 2.66f
        val sides = 8
        val tipV = mb.addVertex(0f, uTipY, 0f, 0f, 1f, 0f, 0.5f, 0.05f, flowMat, 1.0f, 0.15f)
        val rimVerts = IntArray(sides + 1)
        for (i in 0..sides) {
            val a = (i.toFloat() / sides.toFloat()) * (2f * PI.toFloat())
            val ca = cos(a); val sa = sin(a)
            rimVerts[i] = mb.addVertex(ca * uRadius, uRimY, sa * uRadius, ca * 0.45f, 0.88f, sa * 0.45f, i.toFloat() / sides.toFloat(), 0.48f, flowMat, 0.82f, 0.28f)
        }
        for (i in 0 until sides) {
            mb.addTriangle(rimVerts[i], rimVerts[i + 1], tipV)
            mb.addTriangle(rimVerts[i + 1], rimVerts[i], tipV)
        }

        val lod0 = mb.build()
        return SceneryModelAsset(
            id = MODEL_FLOWER_VENDOR_UMBRELLA,
            atlasGroup = SceneryAtlasGroup.BUILDINGS_AND_PROPS,
            halfX = 1.55f, halfZ = 1.55f, heightY = 2.7f,
            lod0 = lod0, lod1 = lod0,
            lod0MaxDist = 70f, lod1MaxDist = 135f, maxDrawDist = 155f
        )
    }

    /**
     * Traditional Kerala 2-wheeled wooden roadside fruit/vegetable handcart (Uppu/Pazham Vandi).
     */
    private fun buildWoodenHandcart(): SceneryModelAsset {
        val mb = SceneryMeshBuilder(120, 100)
        val woodMat = SceneryMatFlags.packMat(BuildingAtlasLayers.WIN_OCHRE_SHUTTER_WOOD, SceneryMatFlags.ROUGH_RELIEF)
        val prodMat = SceneryMatFlags.packMat(BuildingAtlasLayers.GOODS_COCONUT_BANANA_VEG, SceneryMatFlags.OPAQUE_MATTE)
        val wheelMat = SceneryMatFlags.packMat(BuildingAtlasLayers.TANK_SINTEX_BLACK_RIBBED, SceneryMatFlags.OPAQUE_MATTE)

        // Cart wooden tray
        mb.addTexturedBox(-0.98f, 0.68f, -0.58f, 0.98f, 0.92f, 0.58f, woodMat)
        // Mounds of bananas, watermelons & coconuts heaped on cart
        mb.addEllipsoid(-0.42f, 1.08f, 0f, 0.44f, 0.26f, 0.42f, prodMat, stacks = 3, slices = 6)
        mb.addEllipsoid(0.42f, 1.06f, 0f, 0.44f, 0.24f, 0.42f, prodMat, stacks = 3, slices = 6)
        // Side wheels + support stand
        mb.addEllipsoid(0f, 0.36f, -0.64f, 0.42f, 0.42f, 0.08f, wheelMat, stacks = 3, slices = 8)
        mb.addEllipsoid(0f, 0.36f, 0.64f, 0.42f, 0.42f, 0.08f, wheelMat, stacks = 3, slices = 8)
        mb.addTexturedBox(0.95f, 0.72f, -0.46f, 1.55f, 0.80f, -0.38f, woodMat)
        mb.addTexturedBox(0.95f, 0.72f, 0.38f, 1.55f, 0.80f, 0.46f, woodMat)

        val lod0 = mb.build()
        return SceneryModelAsset(
            id = MODEL_WOODEN_HANDCART,
            atlasGroup = SceneryAtlasGroup.BUILDINGS_AND_PROPS,
            halfX = 1.55f, halfZ = 0.72f, heightY = 1.4f,
            lod0 = lod0, lod1 = lod0,
            lod0MaxDist = 65f, lod1MaxDist = 125f, maxDrawDist = 145f
        )
    }

    /**
     * Classic Kerala Yellow-Top & Black-Body 3-Wheeler Auto-Rickshaw parked on shopfront verges.
     */
    private fun buildParkedAutoRickshaw(): SceneryModelAsset {
        val mb = SceneryMeshBuilder(140, 120)
        val autoMat = SceneryMatFlags.packMat(BuildingAtlasLayers.VEHICLE_AUTO_YELLOW_BLACK, SceneryMatFlags.GLOSSY_METAL)
        val tyreMat = SceneryMatFlags.packMat(BuildingAtlasLayers.TANK_SINTEX_BLACK_RIBBED, SceneryMatFlags.OPAQUE_MATTE)

        // Lower black body & front nose cowl
        mb.addTexturedBox(-0.68f, 0.28f, -1.28f, 0.68f, 1.02f, 1.18f, autoMat)
        // Upper yellow canvas cabin canopy
        mb.addTexturedBox(-0.64f, 1.02f, -0.92f, 0.64f, 1.72f, 1.12f, autoMat, uScaleFront = 1f, vScaleFront = 0.45f)
        // 3 tyres (1 front, 2 rear)
        mb.addEllipsoid(0f, 0.19f, -1.06f, 0.10f, 0.24f, 0.24f, tyreMat, stacks = 3, slices = 7)
        mb.addEllipsoid(-0.66f, 0.19f, 0.84f, 0.10f, 0.24f, 0.24f, tyreMat, stacks = 3, slices = 7)
        mb.addEllipsoid(0.66f, 0.19f, 0.84f, 0.10f, 0.24f, 0.24f, tyreMat, stacks = 3, slices = 7)

        val lod0 = mb.build()
        return SceneryModelAsset(
            id = MODEL_PARKED_AUTO_RICKSHAW,
            atlasGroup = SceneryAtlasGroup.BUILDINGS_AND_PROPS,
            halfX = 0.75f, halfZ = 1.35f, heightY = 1.75f,
            lod0 = lod0, lod1 = lod0,
            lod0MaxDist = 75f, lod1MaxDist = 145f, maxDrawDist = 168f
        )
    }

    /**
     * Parked Kerala Scooter / Commuter Motorbike on town shopfront verges.
     */
    private fun buildParkedScooterBike(): SceneryModelAsset {
        val mb = SceneryMeshBuilder(100, 88)
        val bodyMat = SceneryMatFlags.packMat(BuildingAtlasLayers.VEHICLE_SCOOTER_BIKE_VAN, SceneryMatFlags.GLOSSY_METAL)
        val tyreMat = SceneryMatFlags.packMat(BuildingAtlasLayers.TANK_SINTEX_BLACK_RIBBED, SceneryMatFlags.OPAQUE_MATTE)

        mb.addEllipsoid(0f, 0.20f, -0.62f, 0.08f, 0.26f, 0.26f, tyreMat, stacks = 3, slices = 6)
        mb.addEllipsoid(0f, 0.20f, 0.62f, 0.08f, 0.26f, 0.26f, tyreMat, stacks = 3, slices = 6)
        // Chassis & seat
        mb.addTexturedBox(-0.22f, 0.36f, -0.52f, 0.22f, 0.78f, 0.68f, bodyMat)
        mb.addTexturedBox(-0.18f, 0.78f, -0.05f, 0.18f, 0.90f, 0.66f, tyreMat)
        // Front fairing & handlebar
        mb.addTexturedBox(-0.20f, 0.56f, -0.68f, 0.20f, 1.08f, -0.42f, bodyMat)
        mb.addTexturedBox(-0.38f, 1.02f, -0.56f, 0.38f, 1.08f, -0.48f, tyreMat)

        val lod0 = mb.build()
        return SceneryModelAsset(
            id = MODEL_PARKED_SCOOTER_BIKE,
            atlasGroup = SceneryAtlasGroup.BUILDINGS_AND_PROPS,
            halfX = 0.42f, halfZ = 0.92f, heightY = 1.15f,
            lod0 = lod0, lod1 = lod0,
            lod0MaxDist = 60f, lod1MaxDist = 120f, maxDrawDist = 138f
        )
    }

    /**
     * Parked White Commercial Delivery Van / Goods Carrier beside town supermarkets & hardware shops.
     */
    private fun buildParkedDeliveryVan(): SceneryModelAsset {
        val mb = SceneryMeshBuilder(140, 120)
        val vanMat = SceneryMatFlags.packMat(BuildingAtlasLayers.VEHICLE_SCOOTER_BIKE_VAN, SceneryMatFlags.GLOSSY_METAL)
        val tyreMat = SceneryMatFlags.packMat(BuildingAtlasLayers.TANK_SINTEX_BLACK_RIBBED, SceneryMatFlags.OPAQUE_MATTE)

        mb.addTexturedBox(-0.88f, 0.36f, -2.05f, 0.88f, 1.88f, 2.05f, vanMat)
        mb.addTexturedBox(-0.86f, 0.36f, -2.35f, 0.86f, 1.12f, -2.05f, vanMat)
        for ((wx, wz) in listOf(-0.86f to -1.35f, 0.86f to -1.35f, -0.86f to 1.32f, 0.86f to 1.32f)) {
            mb.addEllipsoid(wx, 0.28f, wz, 0.12f, 0.34f, 0.34f, tyreMat, stacks = 3, slices = 7)
        }

        val lod0 = mb.build()
        return SceneryModelAsset(
            id = MODEL_PARKED_DELIVERY_VAN,
            atlasGroup = SceneryAtlasGroup.BUILDINGS_AND_PROPS,
            halfX = 0.95f, halfZ = 2.40f, heightY = 1.95f,
            lod0 = lod0, lod1 = lod0,
            lod0MaxDist = 85f, lod1MaxDist = 165f, maxDrawDist = 195f
        )
    }

    /**
     * Traditional Kerala rural laterite-walled Kulam (temple/homestead pond) with green water & mossy stone steps.
     */
    private fun buildRuralPondKulam(): SceneryModelAsset {
        val mb = SceneryMeshBuilder(80, 64)
        val waterMat = SceneryMatFlags.packMat(BuildingAtlasLayers.RURAL_POND_WATER_PADDY, SceneryMatFlags.GLOSSY_METAL)
        val latMat = SceneryMatFlags.packMat(BuildingAtlasLayers.WALL_LATERITE_TERRACOTTA, SceneryMatFlags.ROUGH_RELIEF)
        val hw = 5.5f
        val hd = 4.5f
        // Laterite coping rim all around
        mb.addTexturedBox(-hw, -0.20f, -hd, hw, 0.42f, -hd + 0.55f, latMat, uScaleFront = 4f, vScaleFront = 0.4f)
        mb.addTexturedBox(-hw, -0.20f, hd - 0.55f, hw, 0.42f, hd, latMat, uScaleFront = 4f, vScaleFront = 0.4f)
        mb.addTexturedBox(-hw, -0.20f, -hd, -hw + 0.55f, 0.42f, hd, latMat, uScaleSide = 3f, vScaleSide = 0.4f)
        mb.addTexturedBox(hw - 0.55f, -0.20f, -hd, hw, 0.42f, hd, latMat, uScaleSide = 3f, vScaleSide = 0.4f)
        // Green Kerala Kulam water surface
        mb.addQuad(
            -hw + 0.5f, 0.14f, -hd + 0.5f, 0f, 0f, 0.95f, 0f,
            hw - 0.5f, 0.14f, -hd + 0.5f, 3f, 0f, 0.95f, 0f,
            hw - 0.5f, 0.14f, hd - 0.5f, 3f, 3f, 0.95f, 0f,
            -hw + 0.5f, 0.14f, hd - 0.5f, 0f, 3f, 0.95f, 0f,
            0f, 1f, 0f, waterMat
        )
        val lod0 = mb.build()
        return SceneryModelAsset(
            id = MODEL_RURAL_POND_KULAM,
            atlasGroup = SceneryAtlasGroup.BUILDINGS_AND_PROPS,
            halfX = hw, halfZ = hd, heightY = 0.5f,
            lod0 = lod0, lod1 = lod0,
            lod0MaxDist = 120f, lod1MaxDist = 260f, maxDrawDist = 310f
        )
    }

    /**
     * Emerald Kerala paddy field edge & mud bund bordering Kole wetlands & Bharathappuzha floodplains.
     */
    private fun buildPaddyBundEdge(): SceneryModelAsset {
        val mb = SceneryMeshBuilder(48, 36)
        val paddyMat = SceneryMatFlags.packMat(BuildingAtlasLayers.RURAL_POND_WATER_PADDY, SceneryMatFlags.OPAQUE_MATTE)
        val bundMat = SceneryMatFlags.packMat(BuildingAtlasLayers.WALL_LATERITE_TERRACOTTA, SceneryMatFlags.ROUGH_RELIEF)
        // Low earthen bund
        mb.addTexturedBox(-7.5f, -0.25f, -0.55f, 7.5f, 0.22f, 0.55f, bundMat, uScaleFront = 5f, vScaleFront = 0.3f)
        // Lush green flooded paddy terrace sheet extending outward
        mb.addQuad(
            -7.5f, 0.08f, 0.55f, 0f, 0f, 0.95f, 0f,
            7.5f, 0.08f, 0.55f, 4f, 0f, 0.95f, 0f,
            7.5f, 0.08f, 10.5f, 4f, 3f, 0.95f, 0f,
            -7.5f, 0.08f, 10.5f, 0f, 3f, 0.95f, 0f,
            0f, 1f, 0f, paddyMat
        )
        val lod0 = mb.build()
        return SceneryModelAsset(
            id = MODEL_PADDY_BUND_EDGE,
            atlasGroup = SceneryAtlasGroup.BUILDINGS_AND_PROPS,
            halfX = 7.6f, halfZ = 10.5f, heightY = 0.3f,
            lod0 = lod0, lod1 = lod0,
            lod0MaxDist = 140f, lod1MaxDist = 300f, maxDrawDist = 360f
        )
    }

    private fun buildStreetlightSingle(): SceneryModelAsset {
        val mb = SceneryMeshBuilder(120, 96)
        val poleMat = SceneryMatFlags.packMat(BuildingAtlasLayers.METAL_RUSTED_IRON_POLE, SceneryMatFlags.GLOSSY_METAL)
        val baseMat = SceneryMatFlags.packMat(BuildingAtlasLayers.WALL_EXPOSED_CONCRETE_GREY, SceneryMatFlags.ROUGH_RELIEF)
        val lampMat = SceneryMatFlags.packMat(BuildingAtlasLayers.GOODS_FLOWER_GARLANDS_UMBRELLA, SceneryMatFlags.EMISSIVE_SIGN)

        // Concrete pedestal base
        mb.addTexturedBox(-0.22f, -0.25f, -0.22f, 0.22f, 0.45f, 0.22f, baseMat)
        // Strictly vertical tapered galvanized mast (zero lean, zero wind sway)
        mb.addCurvedTube(
            floatArrayOf(0f, 0f, 0f),
            floatArrayOf(0.45f, 4.20f, 7.22f),
            floatArrayOf(0f, 0f, 0f),
            floatArrayOf(0.105f, 0.075f, 0.055f),
            sides = 6, packedMat = poleMat, windMax = 0f
        )
        // Clean horizontal luminaire outreach arm facing roadside (-Z)
        mb.addCurvedTube(
            floatArrayOf(0f, 0f),
            floatArrayOf(7.16f, 7.18f),
            floatArrayOf(0f, -1.58f),
            floatArrayOf(0.046f, 0.040f),
            sides = 6, packedMat = poleMat, windMax = 0f
        )
        // Twin LED luminaire head facing roadside (-Z)
        mb.addTexturedBox(-0.22f, 7.08f, -1.86f, 0.22f, 7.25f, -1.32f, poleMat)
        mb.addTexturedBox(-0.18f, 7.04f, -1.82f, 0.18f, 7.10f, -1.36f, lampMat)

        val lod0 = mb.build()
        return SceneryModelAsset(
            id = MODEL_STREETLIGHT_SINGLE,
            atlasGroup = SceneryAtlasGroup.BUILDINGS_AND_PROPS,
            halfX = 0.28f, halfZ = 1.90f, heightY = 7.4f,
            lod0 = lod0, lod1 = lod0,
            lod0MaxDist = 85f, lod1MaxDist = 175f, maxDrawDist = 210f
        )
    }

    private fun buildDrainCoverGrate(): SceneryModelAsset {
        val mb = SceneryMeshBuilder(48, 36)
        val grateMat = SceneryMatFlags.packMat(BuildingAtlasLayers.DRAIN_GRATE_CONCRETE, SceneryMatFlags.ROUGH_RELIEF)
        val concreteMat = SceneryMatFlags.packMat(BuildingAtlasLayers.WALL_EXPOSED_CONCRETE_GREY, SceneryMatFlags.ROUGH_RELIEF)
        mb.addTexturedBox(
            -3.0f, -0.28f, -0.82f,
            3.0f, 0.14f, 0.82f,
            matFront = concreteMat, matBack = concreteMat, matLeft = concreteMat, matRight = concreteMat, matTop = grateMat,
            uScaleFront = 3.0f, vScaleFront = 0.2f, uScaleTop = 3.0f, vScaleTop = 1.0f
        )
        val lod0 = mb.build()
        return SceneryModelAsset(
            id = MODEL_DRAIN_COVER_GRATE,
            atlasGroup = SceneryAtlasGroup.BUILDINGS_AND_PROPS,
            halfX = 3.0f, halfZ = 0.85f, heightY = 0.18f,
            lod0 = lod0, lod1 = lod0,
            lod0MaxDist = 75f, lod1MaxDist = 150f, maxDrawDist = 180f
        )
    }

    private fun buildCornerBollardPost(): SceneryModelAsset {
        val mb = SceneryMeshBuilder(64, 48)
        val hazardMat = SceneryMatFlags.packMat(BuildingAtlasLayers.VEHICLE_AUTO_YELLOW_BLACK, SceneryMatFlags.OPAQUE_MATTE)
        val metalMat = SceneryMatFlags.packMat(BuildingAtlasLayers.METAL_RUSTED_IRON_POLE, SceneryMatFlags.GLOSSY_METAL)
        mb.addCurvedTube(
            floatArrayOf(0f, 0f), floatArrayOf(-0.20f, 0.86f), floatArrayOf(0f, 0f),
            floatArrayOf(0.14f, 0.12f), sides = 8, packedMat = hazardMat, windMax = 0f
        )
        mb.addEllipsoid(0f, 0.88f, 0f, 0.13f, 0.08f, 0.13f, metalMat, stacks = 3, slices = 6)
        val lod0 = mb.build()
        return SceneryModelAsset(
            id = MODEL_CORNER_BOLLARD_POST,
            atlasGroup = SceneryAtlasGroup.BUILDINGS_AND_PROPS,
            halfX = 0.16f, halfZ = 0.16f, heightY = 0.98f,
            lod0 = lod0, lod1 = lod0,
            lod0MaxDist = 55f, lod1MaxDist = 110f, maxDrawDist = 135f
        )
    }

    private fun buildWaysideShrineKurishadi(): SceneryModelAsset {
        val mb = SceneryMeshBuilder(160, 140)
        val plinthMat = SceneryMatFlags.packMat(BuildingAtlasLayers.WALL_LATERITE_TERRACOTTA, SceneryMatFlags.ROUGH_RELIEF)
        val wallMat = SceneryMatFlags.packMat(BuildingAtlasLayers.WALL_CREAM_WEATHERED, SceneryMatFlags.ROUGH_RELIEF)
        val roofMat = SceneryMatFlags.packMat(BuildingAtlasLayers.ROOF_MANGALORE_CLAY_TILE, SceneryMatFlags.ROUGH_RELIEF)
        val lampMat = SceneryMatFlags.packMat(BuildingAtlasLayers.GOODS_FLOWER_GARLANDS_UMBRELLA, SceneryMatFlags.EMISSIVE_SIGN)
        val metalMat = SceneryMatFlags.packMat(BuildingAtlasLayers.METAL_RUSTED_IRON_POLE, SceneryMatFlags.GLOSSY_METAL)

        // Stepped laterite plinth
        mb.addTexturedBox(-1.15f, -0.30f, -1.15f, 1.15f, 0.48f, 1.15f, plinthMat)
        // Plastered shrine body with arched recess look
        mb.addTexturedBox(-0.78f, 0.48f, -0.78f, 0.78f, 2.55f, 0.78f, wallMat)
        // Warm oil lamp niche glow on front (-Z)
        mb.addTexturedBox(-0.34f, 0.95f, -0.82f, 0.34f, 1.95f, -0.74f, lampMat)
        // Pyramidal Mangalore-tiled roof & finial
        mb.addTexturedBox(-1.05f, 2.55f, -1.05f, 1.05f, 2.78f, 1.05f, roofMat)
        mb.addTexturedBox(-0.62f, 2.78f, -0.62f, 0.62f, 3.12f, 0.62f, roofMat)
        mb.addTexturedBox(-0.08f, 3.12f, -0.08f, 0.08f, 3.68f, 0.08f, metalMat)

        val lod0 = mb.build()
        return SceneryModelAsset(
            id = MODEL_WAYSIDE_SHRINE_KURISHADI,
            atlasGroup = SceneryAtlasGroup.BUILDINGS_AND_PROPS,
            halfX = 1.2f, halfZ = 1.2f, heightY = 3.7f,
            lod0 = lod0, lod1 = lod0,
            lod0MaxDist = 85f, lod1MaxDist = 175f, maxDrawDist = 215f
        )
    }

    private fun buildMarketCrateStall(): SceneryModelAsset {
        val mb = SceneryMeshBuilder(160, 130)
        val stallMat = SceneryMatFlags.packMat(BuildingAtlasLayers.MARKET_STALL_COUNTER, SceneryMatFlags.ROUGH_RELIEF)
        val prodMat = SceneryMatFlags.packMat(BuildingAtlasLayers.GOODS_COCONUT_BANANA_VEG, SceneryMatFlags.OPAQUE_MATTE)
        val tarpMat = SceneryMatFlags.packMat(BuildingAtlasLayers.AWNING_CORRUGATED_BLUE_RUST, SceneryMatFlags.OPAQUE_MATTE)
        val woodMat = SceneryMatFlags.packMat(BuildingAtlasLayers.WIN_OCHRE_SHUTTER_WOOD, SceneryMatFlags.ROUGH_RELIEF)

        // Market counter bench & crates
        mb.addTexturedBox(-1.45f, -0.14f, -0.58f, 1.45f, 0.88f, 0.58f, stallMat)
        mb.addTexturedBox(-1.25f, 0.88f, -0.45f, -0.35f, 1.32f, 0.40f, prodMat)
        mb.addTexturedBox(0.25f, 0.88f, -0.45f, 1.15f, 1.36f, 0.40f, prodMat)
        // Corner bamboo/wood canopy posts
        mb.addTexturedBox(-1.42f, 0.88f, -0.52f, -1.32f, 2.38f, -0.42f, woodMat)
        mb.addTexturedBox(1.32f, 0.88f, -0.52f, 1.42f, 2.38f, -0.42f, woodMat)
        mb.addTexturedBox(-1.42f, 0.88f, 0.42f, -1.32f, 2.25f, 0.52f, woodMat)
        mb.addTexturedBox(1.32f, 0.88f, 0.42f, 1.42f, 2.25f, 0.52f, woodMat)
        // Blue plastic tarpaulin canopy
        mb.addTexturedBox(-1.62f, 2.25f, -0.78f, 1.62f, 2.42f, 0.72f, tarpMat)

        val lod0 = mb.build()
        return SceneryModelAsset(
            id = MODEL_MARKET_CRATE_STALL,
            atlasGroup = SceneryAtlasGroup.BUILDINGS_AND_PROPS,
            halfX = 1.65f, halfZ = 0.85f, heightY = 2.45f,
            lod0 = lod0, lod1 = lod0,
            lod0MaxDist = 75f, lod1MaxDist = 145f, maxDrawDist = 175f
        )
    }

    private fun buildNurseryPlantPots(): SceneryModelAsset {
        val mb = SceneryMeshBuilder(160, 140)
        val nurseryMat = SceneryMatFlags.packMat(BuildingAtlasLayers.NURSERY_PLANTS_POTS, SceneryMatFlags.OPAQUE_MATTE)
        val potMat = SceneryMatFlags.packMat(BuildingAtlasLayers.WALL_TERRACOTTA_PLASTER, SceneryMatFlags.ROUGH_RELIEF)
        val woodMat = SceneryMatFlags.packMat(BuildingAtlasLayers.WIN_OCHRE_SHUTTER_WOOD, SceneryMatFlags.ROUGH_RELIEF)

        // Two-tier bamboo & brick seedling bench
        mb.addTexturedBox(-1.35f, -0.14f, -0.55f, 1.35f, 0.42f, 0.55f, woodMat)
        // Terracotta pots + lush green nursery saplings
        for (px in floatArrayOf(-0.95f, -0.32f, 0.32f, 0.95f)) {
            mb.addCurvedTube(floatArrayOf(px, px), floatArrayOf(0.42f, 0.82f), floatArrayOf(0f, 0f), floatArrayOf(0.16f, 0.21f), 6, potMat)
            mb.addEllipsoid(px, 1.15f, 0f, 0.30f, 0.36f, 0.30f, nurseryMat, stacks = 4, slices = 6)
        }

        val lod0 = mb.build()
        return SceneryModelAsset(
            id = MODEL_NURSERY_PLANT_POTS,
            atlasGroup = SceneryAtlasGroup.BUILDINGS_AND_PROPS,
            halfX = 1.40f, halfZ = 0.62f, heightY = 1.55f,
            lod0 = lod0, lod1 = lod0,
            lod0MaxDist = 75f, lod1MaxDist = 150f, maxDrawDist = 180f
        )
    }

    private fun buildTimberLogStack(): SceneryModelAsset {
        val mb = SceneryMeshBuilder(140, 120)
        val logMat = SceneryMatFlags.packMat(BuildingAtlasLayers.TIMBER_LOG_STACK, SceneryMatFlags.ROUGH_RELIEF)
        // Bottom row of 4 felled teak logs
        for (lx in floatArrayOf(-0.96f, -0.32f, 0.32f, 0.96f)) {
            mb.addCurvedTube(
                floatArrayOf(lx, lx), floatArrayOf(0.24f, 0.24f), floatArrayOf(-1.65f, 1.65f),
                floatArrayOf(0.31f, 0.29f), sides = 7, packedMat = logMat
            )
        }
        // Upper pyramid row of 3 logs
        for (lx in floatArrayOf(-0.64f, 0f, 0.64f)) {
            mb.addCurvedTube(
                floatArrayOf(lx, lx), floatArrayOf(0.84f, 0.84f), floatArrayOf(-1.55f, 1.55f),
                floatArrayOf(0.29f, 0.27f), sides = 7, packedMat = logMat
            )
        }
        // Top ridge log
        mb.addCurvedTube(
            floatArrayOf(0f, 0f), floatArrayOf(1.34f, 1.34f), floatArrayOf(-1.45f, 1.45f),
            floatArrayOf(0.28f, 0.26f), sides = 7, packedMat = logMat
        )

        val lod0 = mb.build()
        return SceneryModelAsset(
            id = MODEL_TIMBER_LOG_STACK,
            atlasGroup = SceneryAtlasGroup.BUILDINGS_AND_PROPS,
            halfX = 1.35f, halfZ = 1.75f, heightY = 1.65f,
            lod0 = lod0, lod1 = lod0,
            lod0MaxDist = 85f, lod1MaxDist = 165f, maxDrawDist = 200f
        )
    }

    private fun buildStackedTyres(): SceneryModelAsset {
        val mb = SceneryMeshBuilder(140, 120)
        val tyreStackMat = SceneryMatFlags.packMat(BuildingAtlasLayers.TYRE_STACK_RUBBER, SceneryMatFlags.ROUGH_RELIEF)
        val rubberMat = SceneryMatFlags.packMat(BuildingAtlasLayers.TANK_SINTEX_BLACK_RIBBED, SceneryMatFlags.OPAQUE_MATTE)

        // Two stacks of heavy bus/truck tyres + upright display tyre
        mb.addCurvedTube(floatArrayOf(-0.48f, -0.48f), floatArrayOf(-0.12f, 1.15f), floatArrayOf(0f, 0f), floatArrayOf(0.46f, 0.44f), 8, tyreStackMat)
        mb.addCurvedTube(floatArrayOf(0.52f, 0.52f), floatArrayOf(-0.12f, 0.85f), floatArrayOf(0.12f, 0.12f), floatArrayOf(0.44f, 0.42f), 8, tyreStackMat)
        mb.addEllipsoid(0.05f, 0.46f, -0.42f, 0.46f, 0.46f, 0.18f, rubberMat, stacks = 4, slices = 8)

        val lod0 = mb.build()
        return SceneryModelAsset(
            id = MODEL_STACKED_TYRES,
            atlasGroup = SceneryAtlasGroup.BUILDINGS_AND_PROPS,
            halfX = 1.05f, halfZ = 0.68f, heightY = 1.25f,
            lod0 = lod0, lod1 = lod0,
            lod0MaxDist = 70f, lod1MaxDist = 140f, maxDrawDist = 170f
        )
    }

    private fun buildParkedLorry(): SceneryModelAsset {
        val mb = SceneryMeshBuilder(180, 150)
        val cabMat = SceneryMatFlags.packMat(BuildingAtlasLayers.VEHICLE_AUTO_YELLOW_BLACK, SceneryMatFlags.GLOSSY_METAL)
        val cargoMat = SceneryMatFlags.packMat(BuildingAtlasLayers.WALL_TERRACOTTA_PLASTER, SceneryMatFlags.ROUGH_RELIEF)
        val tarpMat = SceneryMatFlags.packMat(BuildingAtlasLayers.AWNING_CORRUGATED_BLUE_RUST, SceneryMatFlags.OPAQUE_MATTE)
        val tyreMat = SceneryMatFlags.packMat(BuildingAtlasLayers.TANK_SINTEX_BLACK_RIBBED, SceneryMatFlags.OPAQUE_MATTE)

        // Front yellow-orange Kerala lorry cab + nose
        mb.addTexturedBox(-1.12f, 0.55f, -3.10f, 1.12f, 2.38f, -1.35f, cabMat)
        mb.addTexturedBox(-1.08f, 0.55f, -3.55f, 1.08f, 1.52f, -3.10f, cabMat)
        // High wooden/painted goods cargo body + blue tarpaulin crown
        mb.addTexturedBox(-1.16f, 0.78f, -1.25f, 1.16f, 2.68f, 3.35f, cargoMat, uScaleSide = 2f, vScaleSide = 1f)
        mb.addTexturedBox(-1.12f, 2.68f, -1.20f, 1.12f, 2.95f, 3.30f, tarpMat)
        // 6 heavy wheels
        for ((wx, wz) in listOf(-1.12f to -2.35f, 1.12f to -2.35f, -1.14f to 1.45f, 1.14f to 1.45f, -1.14f to 2.55f, 1.14f to 2.55f)) {
            mb.addEllipsoid(wx, 0.42f, wz, 0.16f, 0.48f, 0.48f, tyreMat, stacks = 3, slices = 8)
        }

        val lod0 = mb.build()
        return SceneryModelAsset(
            id = MODEL_PARKED_LORRY,
            atlasGroup = SceneryAtlasGroup.BUILDINGS_AND_PROPS,
            halfX = 1.25f, halfZ = 3.60f, heightY = 3.0f,
            lod0 = lod0, lod1 = lod0,
            lod0MaxDist = 100f, lod1MaxDist = 195f, maxDrawDist = 240f
        )
    }

    private fun buildHarbourBoat(): SceneryModelAsset {
        val mb = SceneryMeshBuilder(140, 120)
        val boatMat = SceneryMatFlags.packMat(BuildingAtlasLayers.BOAT_HULL_FISHING_NET, SceneryMatFlags.GLOSSY_METAL)
        val woodMat = SceneryMatFlags.packMat(BuildingAtlasLayers.WIN_OCHRE_SHUTTER_WOOD, SceneryMatFlags.ROUGH_RELIEF)
        // Traditional Kerala fishing boat / vallam hull (pointed bow & stern)
        mb.addEllipsoid(0f, 0.48f, 0f, 1.05f, 0.54f, 3.65f, boatMat, stacks = 4, slices = 8)
        // Wooden wheelhouse cabin
        mb.addTexturedBox(-0.62f, 0.85f, -0.45f, 0.62f, 2.05f, 0.95f, woodMat)
        // Bow mast & lantern
        mb.addTexturedBox(-0.05f, 0.95f, -1.65f, 0.05f, 3.15f, -1.55f, woodMat)

        val lod0 = mb.build()
        return SceneryModelAsset(
            id = MODEL_HARBOUR_BOAT,
            atlasGroup = SceneryAtlasGroup.BUILDINGS_AND_PROPS,
            halfX = 1.15f, halfZ = 3.70f, heightY = 3.2f,
            lod0 = lod0, lod1 = lod0,
            lod0MaxDist = 110f, lod1MaxDist = 220f, maxDrawDist = 270f
        )
    }

    private fun buildFishingNetsRack(): SceneryModelAsset {
        val mb = SceneryMeshBuilder(100, 80)
        val netMat = SceneryMatFlags.packMat(BuildingAtlasLayers.BOAT_HULL_FISHING_NET, SceneryMatFlags.OPAQUE_MATTE)
        val poleMat = SceneryMatFlags.packMat(BuildingAtlasLayers.WIN_OCHRE_SHUTTER_WOOD, SceneryMatFlags.ROUGH_RELIEF)
        // Bamboo drying frame
        mb.addTexturedBox(-1.65f, -0.15f, -0.06f, -1.55f, 2.25f, 0.06f, poleMat)
        mb.addTexturedBox(1.55f, -0.15f, -0.06f, 1.65f, 2.25f, 0.06f, poleMat)
        mb.addTexturedBox(-1.72f, 2.15f, -0.06f, 1.72f, 2.28f, 0.06f, poleMat)
        // Draped coastal nets
        mb.addTexturedBox(-1.45f, 0.45f, -0.12f, 1.45f, 2.15f, 0.12f, netMat)
        // Coiled net baskets on ground
        mb.addEllipsoid(-0.85f, 0.25f, 0.45f, 0.42f, 0.28f, 0.42f, netMat, stacks = 3, slices = 6)

        val lod0 = mb.build()
        return SceneryModelAsset(
            id = MODEL_FISHING_NETS_RACK,
            atlasGroup = SceneryAtlasGroup.BUILDINGS_AND_PROPS,
            halfX = 1.75f, halfZ = 0.65f, heightY = 2.3f,
            lod0 = lod0, lod1 = lod0,
            lod0MaxDist = 80f, lod1MaxDist = 155f, maxDrawDist = 190f
        )
    }
}
