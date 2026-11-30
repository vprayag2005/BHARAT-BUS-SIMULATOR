package com.bharatbussim.game.scenery.buildings

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Shader
import android.opengl.GLES30
import com.bharatbussim.game.scenery.DeterministicRng
import com.bharatbussim.game.scenery.FastAssetReader
import com.bharatbussim.game.scenery.SceneryCompressedTexHelper
import com.bharatbussim.game.scenery.StartupBinaryCache
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin

/**
 * Texture array layer indices inside `KeralaBuildingAtlasBaker` (BUILDINGS_AND_PROPS atlas group).
 * Covers weathered Kerala RCC facades, shutters, windows, Mangalore clay roofs, laterite compound walls,
 * street furniture, shopfront goods, and parked Kerala vehicles.
 */
internal object BuildingAtlasLayers {
    // 7 Faded Weathered Kerala Plaster Walls with monsoon mould streaks & peeling plaster (0..6)
    const val WALL_CREAM_WEATHERED = 0
    const val WALL_OCHRE_WEATHERED = 1
    const val WALL_PALE_GREEN_WEATHERED = 2
    const val WALL_FADED_BLUE_WEATHERED = 3
    const val WALL_DUSTY_PINK_WEATHERED = 4
    const val WALL_EXPOSED_CONCRETE_GREY = 5
    const val WALL_LATERITE_TERRACOTTA = 6

    // Upper-Storey Window + Chajja + Iron Balcony Grille Bays (7..10)
    const val WIN_CREAM_GRILLE = 7
    const val WIN_BLUE_GRILLE = 8
    const val WIN_OCHRE_SHUTTER_WOOD = 9
    const val WIN_MODERN_TINTED_GLASS = 10

    // Shopfronts & Ground Floors (11..15)
    const val SHUTTER_CORRUGATED_CLOSED = 11
    const val SHUTTER_SHOP_OPEN_INTERIOR = 12
    const val SHOPFRONT_GLASS_SHOWROOM = 13
    const val SHOPFRONT_TILED_ENTRANCE = 14
    const val AWNING_CORRUGATED_BLUE_RUST = 15

    // Roofs, Tanks, Religious & Traditional Materials (16..23)
    const val ROOF_MANGALORE_CLAY_TILE = 16
    const val ROOF_FLAT_TARRED_CONCRETE = 17
    const val TANK_SINTEX_BLACK_RIBBED = 18
    const val TANK_SINTEX_WHITE_SOLAR = 19
    const val METAL_RUSTED_IRON_POLE = 20
    const val TEMPLE_WHITE_LATERITE_GOLD = 21
    const val CHURCH_WHITE_ARCH_GLASS = 22
    const val MOSQUE_GREEN_WHITE_ARCH = 23

    // Street Furniture, Footpaths, Goods & Parked Vehicles (24..31)
    const val FOOTPATH_TILE_DRAIN_SLAB = 24
    const val COMPOUND_WALL_LATERITE_GATE = 25
    const val GOODS_COCONUT_BANANA_VEG = 26
    const val GOODS_TEA_CABINET_SACKS = 27
    const val GOODS_FLOWER_GARLANDS_UMBRELLA = 28
    const val VEHICLE_AUTO_YELLOW_BLACK = 29
    const val VEHICLE_SCOOTER_BIKE_VAN = 30
    // Rural & Civic Ground Layers (31)
    const val RURAL_POND_WATER_PADDY = 31

    // Expanded Town-Distinct Architecture, Petrol Bunk, Industrial & Coastal Prop Layers (32..47)
    const val WALL_GULF_STONE_ORNATE = 32
    const val WALL_TERRACOTTA_PLASTER = 33
    const val WALL_COLONIAL_ARCH_BRICK = 34
    const val WIN_HOSPITAL_CLINICAL = 35
    const val WALL_SCHOOL_GOVT_VERANDA = 36
    const val CANOPY_PETROL_BUNK = 37
    const val ROOF_CORRUGATED_TIN = 38
    const val JETTY_GRANITE_TIMBER = 39
    const val BOAT_HULL_FISHING_NET = 40
    const val TYRE_STACK_RUBBER = 41
    const val TIMBER_LOG_STACK = 42
    const val NURSERY_PLANTS_POTS = 43
    const val DRAIN_GRATE_CONCRETE = 44
    const val MARKET_STALL_COUNTER = 45
    const val TEMPLE_COPPER_ROOF_SHIKHARA = 46
    const val MODERN_SHOWROOM_CLADDING = 47

    // Zone 1 Heritage, Basilica, Bus Terminal, Railway & Swaraj Streetscape Layers (48..59)
    const val LATERITE_CHUTTUMATHIL_WALL = 48
    const val GOTHIC_STAINED_GLASS_ROSE = 49
    const val SAKTHAN_REDBRICK_CLOCKTOWER = 50
    const val TRUSS_SPACEFRAME_STEEL = 51
    const val BUSSTAND_BLUE_CORRUGATED_SHED = 52
    const val COLONIAL_CREAM_STUCCO_PORTICO = 53
    const val RAILWAY_PLATFORM_GRANITE_TACTILE = 54
    const val RAILWAY_OHE_GALVANISED_STEEL = 55
    const val RAILWAY_TRAIN_WAP7_ICF = 56
    const val TEMPLE_GRANITE_VILAKKUMADAM = 57
    const val TEMPLE_GOLDEN_COPPER_KALASAM = 58
    const val BOLLARD_SS_YELLOW_REFLECTIVE = 59
    const val RAILWAY_TRAIN_ICF_COACH = 60

    // Zones 2 & 3 Hill Corridor, Retaining Walls, NH 544 Highway Commercial & Riverbank Layers (61..68)
    const val KUTHIRAN_GRANITE_ROCK_CUT = 61
    const val KUTHIRAN_LATERITE_SLOPE = 62
    const val KUTHIRAN_STONE_RETAINING_WALL = 63
    const val NH544_TOLL_ADMIN_BLUE_ACP = 64
    const val NH544_HIGHWAY_HOTEL_STUCCO = 65
    const val NH544_SHOWROOM_GLASS_FACADE = 66
    const val RIVER_STONE_REVETMENT = 67
    const val LORRY_TRUCK_CARGO_BODY = 68

    // Zones 4 & 5 Wadakkanchery, Shoranur Rail Yard, Kole Wetlands Paddy Stages & NH 66 Coastal Layers (69..78)
    const val KOLE_PADDY_FLOODED = 69
    const val KOLE_PADDY_SPROUT_GREEN = 70
    const val KOLE_PADDY_LUSH_EMERALD = 71
    const val KOLE_PADDY_GOLDEN_HARVEST = 72
    const val KOLE_MUD_BUND_REEDS = 73
    const val MILMA_BOOTH_BLUE_WHITE = 74
    const val RAILWAY_YARD_BALLAST_TRACK = 75
    const val RAILWAY_QUARTERS_OCHRE_VERANDA = 76
    const val COASTAL_FISH_MARKET_TILES = 77
    const val GURUVAYUR_TEMPLE_LAMP_WALL = 78

    // 1K Photo-Realistic Bus Stand PBR Layers (79..92, loaded from assets/terminal_pbr/*.png)
    const val TERM_APRON_CONCRETE_1K = 79
    const val TERM_BAY_CONCRETE_1K = 80
    const val TERM_WALL_CREAM_1K = 81
    const val TERM_WALL_OCHRE_1K = 82
    const val TERM_WALL_GREEN_1K = 83
    const val TERM_WALL_BLUEGREY_1K = 84
    const val TERM_CORRUGATED_ROOF_1K = 85
    const val TERM_PAINTED_STEEL_1K = 86
    const val TERM_PLATFORM_PAVER_1K = 87
    const val TERM_SHOP_OPEN_1K = 88
    const val TERM_SHOP_CLOSED_1K = 89
    const val TERM_DRAIN_SLAB_1K = 90
    const val TERM_ROAD_PAINT_1K = 91
    const val TERM_BAY_NUMBERS_1K = 92

    const val TERM_ARCHITECTURE_ATLAS = 93
    const val TERM_GROUND_ATLAS = 94
    const val TOTAL_LAYERS = 95
}

/**
 * Procedurally bakes & loads 1024x1024 architectural & bus-stand PBR textures into a GL_TEXTURE_2D_ARRAY.
 * Every surface carries authentic Kerala monsoon weathering, water streaks, mortar lines, and micro-detail.
 */
internal object KeralaBuildingAtlasBaker {

    private const val TEX_SIZE = 256
    private const val OUTPUT_TEX_SIZE = 1024

    private val TERMINAL_PNG_ASSETS: Map<Int, String> = mapOf(
        BuildingAtlasLayers.TERM_APRON_CONCRETE_1K to "terminal_pbr/term_apron_concrete_1k.png",
        BuildingAtlasLayers.TERM_BAY_CONCRETE_1K to "terminal_pbr/term_bay_concrete_1k.png",
        BuildingAtlasLayers.TERM_WALL_CREAM_1K to "terminal_pbr/term_wall_cream_1k.png",
        BuildingAtlasLayers.TERM_WALL_OCHRE_1K to "terminal_pbr/term_wall_ochre_1k.png",
        BuildingAtlasLayers.TERM_WALL_GREEN_1K to "terminal_pbr/term_wall_green_1k.png",
        BuildingAtlasLayers.TERM_WALL_BLUEGREY_1K to "terminal_pbr/term_wall_bluegrey_1k.png",
        BuildingAtlasLayers.TERM_CORRUGATED_ROOF_1K to "terminal_pbr/term_corrugated_roof_1k.png",
        BuildingAtlasLayers.TERM_PAINTED_STEEL_1K to "terminal_pbr/term_painted_steel_1k.png",
        BuildingAtlasLayers.TERM_PLATFORM_PAVER_1K to "terminal_pbr/term_platform_paver_1k.png",
        BuildingAtlasLayers.TERM_SHOP_OPEN_1K to "terminal_pbr/term_shop_shutter_open_1k.png",
        BuildingAtlasLayers.TERM_SHOP_CLOSED_1K to "terminal_pbr/term_shop_shutter_closed_1k.png",
        BuildingAtlasLayers.TERM_DRAIN_SLAB_1K to "terminal_pbr/term_drain_slab_1k.png",
        BuildingAtlasLayers.TERM_ROAD_PAINT_1K to "terminal_pbr/term_road_paint_1k.png",
        BuildingAtlasLayers.TERM_BAY_NUMBERS_1K to "terminal_pbr/term_bay_ground_numbers_1k.png",
        BuildingAtlasLayers.TERM_ARCHITECTURE_ATLAS to "terminal_pbr/term_architecture_atlas.png",
        BuildingAtlasLayers.TERM_GROUND_ATLAS to "terminal_pbr/term_ground_atlas.png"
    )

    fun isPaletteTintableWallLayer(layer: Int): Boolean =
        (layer in BuildingAtlasLayers.WALL_CREAM_WEATHERED..BuildingAtlasLayers.WALL_LATERITE_TERRACOTTA) ||
            layer == BuildingAtlasLayers.WALL_GULF_STONE_ORNATE ||
            layer == BuildingAtlasLayers.WALL_TERRACOTTA_PLASTER ||
            layer == BuildingAtlasLayers.WALL_COLONIAL_ARCH_BRICK ||
            layer == BuildingAtlasLayers.WALL_SCHOOL_GOVT_VERANDA ||
            layer == BuildingAtlasLayers.MODERN_SHOWROOM_CLADDING ||
            layer == BuildingAtlasLayers.COLONIAL_CREAM_STUCCO_PORTICO ||
            layer == BuildingAtlasLayers.TERM_CORRUGATED_ROOF_1K ||
            layer == BuildingAtlasLayers.TERM_PAINTED_STEEL_1K

    private const val GL_TEXTURE_MAX_ANISOTROPY_EXT = 0x84FE

    private fun tryDecodeTerminalPngInto(context: Context?, layer: Int, outArgb: IntArray): Boolean {
        val assetPath = TERMINAL_PNG_ASSETS[layer] ?: return false
        if (context == null) return false
        return try {
            context.assets.open(assetPath).use { stream ->
                val opts = BitmapFactory.Options().apply { inPreferredConfig = Bitmap.Config.ARGB_8888 }
                val decoded = BitmapFactory.decodeStream(stream, null, opts) ?: return false
                val sized = if (decoded.width == OUTPUT_TEX_SIZE && decoded.height == OUTPUT_TEX_SIZE) {
                    decoded
                } else {
                    Bitmap.createScaledBitmap(decoded, OUTPUT_TEX_SIZE, OUTPUT_TEX_SIZE, true)
                }
                val atlas = if (layer == BuildingAtlasLayers.TERM_ARCHITECTURE_ATLAS) {
                    sized.copy(Bitmap.Config.ARGB_8888, true).also { titled ->
                        val canvas = Canvas(titled)
                        val paint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.SUBPIXEL_TEXT_FLAG).apply {
                            typeface = context.resources.getFont(com.bharatbussim.game.R.font.noto_sans_malayalam)
                            textAlign = Paint.Align.CENTER
                        }
                        com.bharatbussim.game.model.BusTerminalRegistry.ensureLoaded(context).forEachIndexed { index, stand ->
                            val top = index * 58
                            val background = titled.getPixel(4, top + 36)
                            paint.color = if (stand.id == com.bharatbussim.game.model.BusTerminalRegistry.ID_GURUVAYUR) {
                                0xFF60492B.toInt()
                            } else if (Color.red(background) + Color.green(background) + Color.blue(background) > 360) {
                                0xFF23313D.toInt()
                            } else {
                                0xFFFFF0D8.toInt()
                            }
                            paint.textSize = 19f
                            val width = paint.measureText(stand.malayalamName)
                            if (width > 414f) paint.textSize *= 414f / width
                            canvas.drawText(stand.malayalamName, 224f, top + 47f, paint)
                        }
                    }
                } else sized
                atlas.getPixels(outArgb, 0, OUTPUT_TEX_SIZE, 0, 0, OUTPUT_TEX_SIZE, OUTPUT_TEX_SIZE)
                if (atlas !== sized) atlas.recycle()
                if (sized !== decoded) sized.recycle()
                decoded.recycle()
                true
            }
        } catch (_: Throwable) {
            false
        }
    }

    const val FILE_BUILDINGS_ETC2 = "baked_buildings_etc2.bbstex"

    fun buildingsAtlasInputHash(context: Context?): ByteArray =
        FastAssetReader.computeAssetInputsHash(
            context = context,
            assetPaths = TERMINAL_PNG_ASSETS.values.sorted() + "terminals.json",
            extraSalts = listOf("BBS_BLDG_1024_L${BuildingAtlasLayers.TOTAL_LAYERS}_V2")
        )

    fun prebakeBuildingTextureArray(context: Context? = null): SceneryCompressedTexHelper.PrebakedCompressedTexArray {
        val inputHash = buildingsAtlasInputHash(context)
        if (StartupBinaryCache.isEnabled) {
            val cached = SceneryCompressedTexHelper.loadCachedTexArray(context, FILE_BUILDINGS_ETC2, inputHash)
            if (cached != null) return cached
        }
        val threadLocalBmp = ThreadLocal<Pair<Bitmap, Canvas>>()
        val createdBitmaps = java.util.Collections.synchronizedList(ArrayList<Bitmap>())
        return try {
            val prebaked = SceneryCompressedTexHelper.prebakeCompressedTex2DArray(
                baseSize = OUTPUT_TEX_SIZE,
                layerCount = BuildingAtlasLayers.TOTAL_LAYERS,
                withAlpha = false,
                preserveAlphaCoverage = false
            ) { layer, outArgb ->
                if (!tryDecodeTerminalPngInto(context, layer, outArgb)) {
                    var pair = threadLocalBmp.get()
                    if (pair == null) {
                        val b = Bitmap.createBitmap(OUTPUT_TEX_SIZE, OUTPUT_TEX_SIZE, Bitmap.Config.ARGB_8888)
                        createdBitmaps.add(b)
                        pair = b to Canvas(b)
                        threadLocalBmp.set(pair)
                    }
                    drawLayer(pair.second, layer)
                    pair.first.getPixels(outArgb, 0, OUTPUT_TEX_SIZE, 0, 0, OUTPUT_TEX_SIZE, OUTPUT_TEX_SIZE)
                }
            }
            if (StartupBinaryCache.isEnabled && context != null) {
                SceneryCompressedTexHelper.saveCachedTexArray(context, FILE_BUILDINGS_ETC2, inputHash, prebaked)
            }
            prebaked
        } finally {
            for (b in createdBitmaps) {
                try { b.recycle() } catch (_: Throwable) {}
            }
        }
    }

    fun uploadBuildingTextureArray(
        maxAnisotropy: Float = 1.0f,
        prebaked: SceneryCompressedTexHelper.PrebakedCompressedTexArray? = null,
        context: Context? = null
    ): Int {
        val effAniso = maxAnisotropy.coerceAtMost(1.0f)
        val compressedId = if (prebaked != null) {
            SceneryCompressedTexHelper.uploadPrebakedCompressedTex2DArray(prebaked, effAniso)
        } else {
            SceneryCompressedTexHelper.uploadCompressedTex2DArray(
                baseSize = OUTPUT_TEX_SIZE,
                layerCount = BuildingAtlasLayers.TOTAL_LAYERS,
                withAlpha = false,
                preserveAlphaCoverage = false,
                maxAnisotropy = effAniso
            ) { layer, outArgb ->
                if (!tryDecodeTerminalPngInto(context, layer, outArgb)) {
                    val bmp = Bitmap.createBitmap(OUTPUT_TEX_SIZE, OUTPUT_TEX_SIZE, Bitmap.Config.ARGB_8888)
                    val canvas = Canvas(bmp)
                    drawLayer(canvas, layer)
                    bmp.getPixels(outArgb, 0, OUTPUT_TEX_SIZE, 0, 0, OUTPUT_TEX_SIZE, OUTPUT_TEX_SIZE)
                    bmp.recycle()
                }
            }
        }
        if (compressedId != 0) {
            return compressedId
        }
        val bmp = Bitmap.createBitmap(OUTPUT_TEX_SIZE, OUTPUT_TEX_SIZE, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bmp)

        val texIds = IntArray(1)
        GLES30.glGenTextures(1, texIds, 0)
        val texId = texIds[0]
        GLES30.glBindTexture(GLES30.GL_TEXTURE_2D_ARRAY, texId)
        GLES30.glTexStorage3D(
            GLES30.GL_TEXTURE_2D_ARRAY,
            8,
            GLES30.GL_RGBA8,
            OUTPUT_TEX_SIZE,
            OUTPUT_TEX_SIZE,
            BuildingAtlasLayers.TOTAL_LAYERS
        )

        val buf = ByteBuffer.allocateDirect(OUTPUT_TEX_SIZE * OUTPUT_TEX_SIZE * 4).order(ByteOrder.nativeOrder())
        val pixels = IntArray(OUTPUT_TEX_SIZE * OUTPUT_TEX_SIZE)

        for (layer in 0 until BuildingAtlasLayers.TOTAL_LAYERS) {
            if (!tryDecodeTerminalPngInto(context, layer, pixels)) {
                drawLayer(canvas, layer)
                bmp.getPixels(pixels, 0, OUTPUT_TEX_SIZE, 0, 0, OUTPUT_TEX_SIZE, OUTPUT_TEX_SIZE)
            }
            buf.clear()
            for (i in pixels.indices) {
                val p = pixels[i]
                buf.put(((p shr 16) and 0xFF).toByte())
                buf.put(((p shr 8) and 0xFF).toByte())
                buf.put((p and 0xFF).toByte())
                buf.put(((p ushr 24) and 0xFF).toByte())
            }
            buf.flip()
            GLES30.glTexSubImage3D(
                GLES30.GL_TEXTURE_2D_ARRAY,
                0, 0, 0, layer,
                OUTPUT_TEX_SIZE, OUTPUT_TEX_SIZE, 1,
                GLES30.GL_RGBA,
                GLES30.GL_UNSIGNED_BYTE,
                buf
            )
        }

        bmp.recycle()
        GLES30.glTexParameteri(GLES30.GL_TEXTURE_2D_ARRAY, GLES30.GL_TEXTURE_MIN_FILTER, GLES30.GL_LINEAR_MIPMAP_LINEAR)
        GLES30.glTexParameteri(GLES30.GL_TEXTURE_2D_ARRAY, GLES30.GL_TEXTURE_MAG_FILTER, GLES30.GL_LINEAR)
        GLES30.glTexParameteri(GLES30.GL_TEXTURE_2D_ARRAY, GLES30.GL_TEXTURE_WRAP_S, GLES30.GL_REPEAT)
        GLES30.glTexParameteri(GLES30.GL_TEXTURE_2D_ARRAY, GLES30.GL_TEXTURE_WRAP_T, GLES30.GL_REPEAT)
        GLES30.glGenerateMipmap(GLES30.GL_TEXTURE_2D_ARRAY)
        GLES30.glBindTexture(GLES30.GL_TEXTURE_2D_ARRAY, 0)
        return texId
    }

    private fun drawLayer(canvas: Canvas, layer: Int) {
        val rng = DeterministicRng((layer + 1).toLong() * 88211L)
        canvas.save()
        val sc = OUTPUT_TEX_SIZE.toFloat() / TEX_SIZE.toFloat()
        canvas.scale(sc, sc)
        when (layer) {
            BuildingAtlasLayers.WALL_CREAM_WEATHERED -> drawWeatheredPlaster(canvas, rng, 0xFFD2CBB8.toInt(), 0xFFA69E8A.toInt(), true)
            BuildingAtlasLayers.WALL_OCHRE_WEATHERED -> drawWeatheredPlaster(canvas, rng, 0xFFC0AA86.toInt(), 0xFF94805F.toInt(), true)
            BuildingAtlasLayers.WALL_PALE_GREEN_WEATHERED -> drawWeatheredPlaster(canvas, rng, 0xFFA5AEA0.toInt(), 0xFF7B8576.toInt(), true)
            BuildingAtlasLayers.WALL_FADED_BLUE_WEATHERED -> drawWeatheredPlaster(canvas, rng, 0xFFA2ABB0.toInt(), 0xFF778187.toInt(), true)
            BuildingAtlasLayers.WALL_DUSTY_PINK_WEATHERED -> drawWeatheredPlaster(canvas, rng, 0xFFBDA296.toInt(), 0xFF90766B.toInt(), true)
            BuildingAtlasLayers.WALL_EXPOSED_CONCRETE_GREY -> drawWeatheredPlaster(canvas, rng, 0xFF93928C.toInt(), 0xFF666560.toInt(), false)
            BuildingAtlasLayers.WALL_LATERITE_TERRACOTTA -> drawLateriteMasonry(canvas, rng)

            BuildingAtlasLayers.WIN_CREAM_GRILLE -> drawWindowBay(canvas, rng, 0xFFD2CBB8.toInt(), 0xFF3E3A34.toInt(), hasGrille = true, isWood = false)
            BuildingAtlasLayers.WIN_BLUE_GRILLE -> drawWindowBay(canvas, rng, 0xFFA2ABB0.toInt(), 0xFF32393E.toInt(), hasGrille = true, isWood = false)
            BuildingAtlasLayers.WIN_OCHRE_SHUTTER_WOOD -> drawWindowBay(canvas, rng, 0xFFC0AA86.toInt(), 0xFF4D2E18.toInt(), hasGrille = false, isWood = true)
            BuildingAtlasLayers.WIN_MODERN_TINTED_GLASS -> drawCommercialConcreteWindowBay(canvas, rng)

            BuildingAtlasLayers.SHUTTER_CORRUGATED_CLOSED -> drawRollingShutter(canvas, rng, open = false)
            BuildingAtlasLayers.SHUTTER_SHOP_OPEN_INTERIOR -> drawRollingShutter(canvas, rng, open = true)
            BuildingAtlasLayers.SHOPFRONT_GLASS_SHOWROOM -> drawGlassShowroom(canvas, rng)
            BuildingAtlasLayers.SHOPFRONT_TILED_ENTRANCE -> drawTiledEntrance(canvas, rng)
            BuildingAtlasLayers.AWNING_CORRUGATED_BLUE_RUST -> drawCorrugatedAwning(canvas, rng)

            BuildingAtlasLayers.ROOF_MANGALORE_CLAY_TILE -> drawMangaloreRoofTiles(canvas, rng)
            BuildingAtlasLayers.ROOF_FLAT_TARRED_CONCRETE -> drawFlatConcreteRoof(canvas, rng)
            BuildingAtlasLayers.TANK_SINTEX_BLACK_RIBBED -> drawSintexTank(canvas, isBlack = true)
            BuildingAtlasLayers.TANK_SINTEX_WHITE_SOLAR -> drawSintexTank(canvas, isBlack = false)
            BuildingAtlasLayers.METAL_RUSTED_IRON_POLE -> drawConcreteOrMetalPole(canvas, rng)
            BuildingAtlasLayers.TEMPLE_WHITE_LATERITE_GOLD -> drawTempleFacade(canvas, rng)
            BuildingAtlasLayers.CHURCH_WHITE_ARCH_GLASS -> drawChurchFacade(canvas, rng)
            BuildingAtlasLayers.MOSQUE_GREEN_WHITE_ARCH -> drawMosqueFacade(canvas, rng)

            BuildingAtlasLayers.FOOTPATH_TILE_DRAIN_SLAB -> drawFootpathTile(canvas, rng)
            BuildingAtlasLayers.COMPOUND_WALL_LATERITE_GATE -> drawCompoundWallGate(canvas, rng)
            BuildingAtlasLayers.GOODS_COCONUT_BANANA_VEG -> drawShopGoodsProduce(canvas, rng)
            BuildingAtlasLayers.GOODS_TEA_CABINET_SACKS -> drawTeaCabinetAndSacks(canvas, rng)
            BuildingAtlasLayers.GOODS_FLOWER_GARLANDS_UMBRELLA -> drawFlowerVendorTexture(canvas, rng)
            BuildingAtlasLayers.VEHICLE_AUTO_YELLOW_BLACK -> drawAutoRickshawTexture(canvas)
            BuildingAtlasLayers.VEHICLE_SCOOTER_BIKE_VAN -> drawParkedVehicleTexture(canvas)
            BuildingAtlasLayers.RURAL_POND_WATER_PADDY -> drawRuralPondAndPaddy(canvas, rng)

            BuildingAtlasLayers.WALL_GULF_STONE_ORNATE -> drawGulfStoneOrnateWall(canvas, rng)
            BuildingAtlasLayers.WALL_TERRACOTTA_PLASTER -> drawWeatheredPlaster(canvas, rng, 0xFFBC6A4A.toInt(), 0xFF8C462D.toInt(), true)
            BuildingAtlasLayers.WALL_COLONIAL_ARCH_BRICK -> drawColonialArchBrick(canvas, rng)
            BuildingAtlasLayers.WIN_HOSPITAL_CLINICAL -> drawHospitalClinicalBay(canvas, rng)
            BuildingAtlasLayers.WALL_SCHOOL_GOVT_VERANDA -> drawGovtSchoolVeranda(canvas, rng)
            BuildingAtlasLayers.CANOPY_PETROL_BUNK -> drawPetrolBunkCanopy(canvas, rng)
            BuildingAtlasLayers.ROOF_CORRUGATED_TIN -> drawCorrugatedTinRoof(canvas, rng)
            BuildingAtlasLayers.JETTY_GRANITE_TIMBER -> drawJettyGraniteTimber(canvas, rng)
            BuildingAtlasLayers.BOAT_HULL_FISHING_NET -> drawBoatHullAndNets(canvas, rng)
            BuildingAtlasLayers.TYRE_STACK_RUBBER -> drawTyreStackRubber(canvas, rng)
            BuildingAtlasLayers.TIMBER_LOG_STACK -> drawTimberLogStack(canvas, rng)
            BuildingAtlasLayers.NURSERY_PLANTS_POTS -> drawNurseryPotsAndPlants(canvas, rng)
            BuildingAtlasLayers.DRAIN_GRATE_CONCRETE -> drawDrainGrateConcrete(canvas, rng)
            BuildingAtlasLayers.MARKET_STALL_COUNTER -> drawMarketStallCounter(canvas, rng)
            BuildingAtlasLayers.TEMPLE_COPPER_ROOF_SHIKHARA -> drawTempleCopperRoof(canvas, rng)
            BuildingAtlasLayers.MODERN_SHOWROOM_CLADDING -> drawModernShowroomCladding(canvas, rng)

            BuildingAtlasLayers.LATERITE_CHUTTUMATHIL_WALL -> drawLateriteChuttumathilWall(canvas, rng)
            BuildingAtlasLayers.GOTHIC_STAINED_GLASS_ROSE -> drawGothicStainedGlassRose(canvas, rng)
            BuildingAtlasLayers.SAKTHAN_REDBRICK_CLOCKTOWER -> drawSakthanRedBrickClocktower(canvas, rng)
            BuildingAtlasLayers.TRUSS_SPACEFRAME_STEEL -> drawTrussSpaceframeSteel(canvas, rng)
            BuildingAtlasLayers.BUSSTAND_BLUE_CORRUGATED_SHED -> drawBusStandBlueCorrugated(canvas, rng)
            BuildingAtlasLayers.COLONIAL_CREAM_STUCCO_PORTICO -> drawColonialCreamStuccoPortico(canvas, rng)
            BuildingAtlasLayers.RAILWAY_PLATFORM_GRANITE_TACTILE -> drawRailwayPlatformGraniteTactile(canvas, rng)
            BuildingAtlasLayers.RAILWAY_OHE_GALVANISED_STEEL -> drawRailwayOheGalvanisedSteel(canvas, rng)
            BuildingAtlasLayers.RAILWAY_TRAIN_WAP7_ICF -> drawRailwayTrainWap7(canvas, rng)
            BuildingAtlasLayers.RAILWAY_TRAIN_ICF_COACH -> drawRailwayTrainIcfCoach(canvas, rng)
            BuildingAtlasLayers.TEMPLE_GRANITE_VILAKKUMADAM -> drawTempleGraniteVilakkumadam(canvas, rng)
            BuildingAtlasLayers.TEMPLE_GOLDEN_COPPER_KALASAM -> drawTempleGoldenCopperKalasam(canvas, rng)
            BuildingAtlasLayers.BOLLARD_SS_YELLOW_REFLECTIVE -> drawBollardStainlessYellow(canvas, rng)

            BuildingAtlasLayers.KUTHIRAN_GRANITE_ROCK_CUT -> drawKuthiranGraniteRockCut(canvas, rng)
            BuildingAtlasLayers.KUTHIRAN_LATERITE_SLOPE -> drawKuthiranLateriteSlope(canvas, rng)
            BuildingAtlasLayers.KUTHIRAN_STONE_RETAINING_WALL -> drawKuthiranStoneRetainingWall(canvas, rng)
            BuildingAtlasLayers.NH544_TOLL_ADMIN_BLUE_ACP -> drawNh544TollAdminBlueAcp(canvas, rng)
            BuildingAtlasLayers.NH544_HIGHWAY_HOTEL_STUCCO -> drawNh544HighwayHotelStucco(canvas, rng)
            BuildingAtlasLayers.NH544_SHOWROOM_GLASS_FACADE -> drawNh544ShowroomGlassFacade(canvas, rng)
            BuildingAtlasLayers.RIVER_STONE_REVETMENT -> drawRiverStoneRevetment(canvas, rng)
            BuildingAtlasLayers.LORRY_TRUCK_CARGO_BODY -> drawLorryTruckCargoBody(canvas, rng)

            BuildingAtlasLayers.KOLE_PADDY_FLOODED -> drawKolePaddyFlooded(canvas, rng)
            BuildingAtlasLayers.KOLE_PADDY_SPROUT_GREEN -> drawKolePaddySproutGreen(canvas, rng)
            BuildingAtlasLayers.KOLE_PADDY_LUSH_EMERALD -> drawKolePaddyLushEmerald(canvas, rng)
            BuildingAtlasLayers.KOLE_PADDY_GOLDEN_HARVEST -> drawKolePaddyGoldenHarvest(canvas, rng)
            BuildingAtlasLayers.KOLE_MUD_BUND_REEDS -> drawKoleMudBundReeds(canvas, rng)
            BuildingAtlasLayers.MILMA_BOOTH_BLUE_WHITE -> drawMilmaBoothBlueWhite(canvas, rng)
            BuildingAtlasLayers.RAILWAY_YARD_BALLAST_TRACK -> drawRailwayYardBallastTrack(canvas, rng)
            BuildingAtlasLayers.RAILWAY_QUARTERS_OCHRE_VERANDA -> drawRailwayQuartersOchreVeranda(canvas, rng)
            BuildingAtlasLayers.COASTAL_FISH_MARKET_TILES -> drawCoastalFishMarketTiles(canvas, rng)
            BuildingAtlasLayers.GURUVAYUR_TEMPLE_LAMP_WALL -> drawGuruvayurTempleLampWall(canvas, rng)
            BuildingAtlasLayers.TERM_APRON_CONCRETE_1K -> drawTerminalApronConcrete(canvas, rng, isBaySurface = false)
            BuildingAtlasLayers.TERM_BAY_CONCRETE_1K -> drawTerminalApronConcrete(canvas, rng, isBaySurface = true)
            BuildingAtlasLayers.TERM_DRAIN_SLAB_1K -> drawTerminalDrainSlab(canvas, rng)
            BuildingAtlasLayers.TERM_BAY_NUMBERS_1K -> drawTerminalBayNumbersAndArrow(canvas, rng)
            BuildingAtlasLayers.TERM_WALL_CREAM_1K -> drawWeatheredPlaster(canvas, rng, 0xFFD2CBB8.toInt(), 0xFFA69E8A.toInt(), true)
            BuildingAtlasLayers.TERM_WALL_OCHRE_1K -> drawWeatheredPlaster(canvas, rng, 0xFFC0AA86.toInt(), 0xFF94805F.toInt(), true)
            BuildingAtlasLayers.TERM_WALL_GREEN_1K -> drawWeatheredPlaster(canvas, rng, 0xFFA5AEA0.toInt(), 0xFF7B8576.toInt(), true)
            BuildingAtlasLayers.TERM_WALL_BLUEGREY_1K -> drawWeatheredPlaster(canvas, rng, 0xFF959FA6.toInt(), 0xFF707A82.toInt(), true)
            BuildingAtlasLayers.TERM_CORRUGATED_ROOF_1K -> drawCorrugatedTinRoof(canvas, rng)
            BuildingAtlasLayers.TERM_PAINTED_STEEL_1K -> drawConcreteOrMetalPole(canvas, rng)
            BuildingAtlasLayers.TERM_PLATFORM_PAVER_1K -> drawFootpathTile(canvas, rng)
            BuildingAtlasLayers.TERM_SHOP_OPEN_1K -> drawRollingShutter(canvas, rng, open = true)
            BuildingAtlasLayers.TERM_SHOP_CLOSED_1K -> drawRollingShutter(canvas, rng, open = false)
            BuildingAtlasLayers.TERM_ROAD_PAINT_1K -> drawTerminalRoadPaint(canvas, rng)
        }
        canvas.restore()
    }

    private fun drawWeatheredPlaster(canvas: Canvas, rng: DeterministicRng, baseCol: Int, darkCol: Int, addPeeling: Boolean) {
        val p = Paint(Paint.ANTI_ALIAS_FLAG)
        p.shader = LinearGradient(0f, 0f, 0f, TEX_SIZE.toFloat(), darkCol, baseCol, Shader.TileMode.CLAMP)
        canvas.drawRect(0f, 0f, TEX_SIZE.toFloat(), TEX_SIZE.toFloat(), p)
        p.shader = null

        // Heavy Kerala monsoon dampness, cement grain & soot blotches
        for (i in 0 until 210) {
            val x = rng.range(0f, TEX_SIZE.toFloat())
            val y = rng.range(0f, TEX_SIZE.toFloat())
            val r = rng.range(5f, 30f)
            p.color = if (rng.chance(0.62f)) Color.argb(34, 42, 46, 36) else Color.argb(24, 224, 218, 202)
            canvas.drawCircle(x, y, r, p)
        }

        // Exposed RCC floor slab band along top & dark monsoon splash grime at bottom
        p.color = Color.argb(165, 84, 82, 76)
        canvas.drawRect(0f, 0f, TEX_SIZE.toFloat(), 15f, p)
        p.shader = LinearGradient(0f, TEX_SIZE - 44f, 0f, TEX_SIZE.toFloat(), Color.argb(0, 34, 38, 28), Color.argb(135, 38, 40, 30), Shader.TileMode.CLAMP)
        canvas.drawRect(0f, TEX_SIZE - 44f, TEX_SIZE.toFloat(), TEX_SIZE.toFloat(), p)
        p.shader = null

        // Prominent Kerala monsoon vertical black-green mould & rainwater streaks
        for (i in 0 until 68) {
            val sx = rng.range(0f, TEX_SIZE.toFloat())
            val len = rng.range(52f, 228f)
            p.color = Color.argb(rng.nextInt(72) + 28, 30, 38, 24)
            p.strokeWidth = rng.range(2f, 10f)
            canvas.drawLine(sx, 0f, sx + rng.range(-6f, 6f), len, p)
        }

        // Subtle plaster hairline cracks & peeling cement patches
        p.color = Color.argb(85, 58, 56, 50)
        p.strokeWidth = 1.4f
        for (i in 0 until 12) {
            val cx = rng.range(12f, TEX_SIZE - 12f)
            val cy = rng.range(16f, TEX_SIZE - 24f)
            canvas.drawLine(cx, cy, cx + rng.range(-18f, 18f), cy + rng.range(12f, 38f), p)
        }
        if (addPeeling) {
            for (i in 0 until 14) {
                val px = rng.range(14f, TEX_SIZE - 46f)
                val py = rng.range(22f, TEX_SIZE - 44f)
                val pw = rng.range(14f, 46f)
                val ph = rng.range(10f, 34f)
                p.color = Color.argb(155, 114, 110, 100)
                canvas.drawOval(RectF(px, py, px + pw, py + ph), p)
                p.color = Color.argb(120, 72, 68, 60)
                canvas.drawOval(RectF(px + 3f, py + 3f, px + pw * 0.72f, py + ph * 0.72f), p)
            }
        }
    }

    private fun drawLateriteMasonry(canvas: Canvas, rng: DeterministicRng) {
        val p = Paint(Paint.ANTI_ALIAS_FLAG)
        p.color = 0xFF6B4C3B.toInt()
        canvas.drawRect(0f, 0f, TEX_SIZE.toFloat(), TEX_SIZE.toFloat(), p)

        val rows = 8
        val cols = 4
        val rh = TEX_SIZE.toFloat() / rows
        val cw = TEX_SIZE.toFloat() / cols
        for (r in 0 until rows) {
            val offset = if (r % 2 == 0) 0f else cw * 0.5f
            for (c in -1..cols) {
                val x0 = c * cw + offset
                val y0 = r * rh
                val red = (138 + rng.nextInt(38)).coerceIn(90, 195)
                val grn = (62 + rng.nextInt(26)).coerceIn(45, 110)
                val blu = (40 + rng.nextInt(20)).coerceIn(28, 80)
                p.color = Color.rgb(red, grn, blu)
                canvas.drawRect(x0 + 2f, y0 + 2f, x0 + cw - 2f, y0 + rh - 2f, p)
                // Porous laterite cavities & monsoon moss spots
                for (k in 0 until 5) {
                    p.color = if (rng.chance(0.32f)) Color.argb(110, 44, 72, 34) else Color.argb(95, 52, 24, 16)
                    canvas.drawCircle(x0 + rng.range(6f, cw - 6f), y0 + rng.range(5f, rh - 5f), rng.range(1.8f, 4.5f), p)
                }
            }
        }
    }

    private fun drawWindowBay(canvas: Canvas, rng: DeterministicRng, wallCol: Int, frameCol: Int, hasGrille: Boolean, isWood: Boolean) {
        drawWeatheredPlaster(canvas, rng, wallCol, Color.rgb((Color.red(wallCol) * 0.82f).toInt(), (Color.green(wallCol) * 0.82f).toInt(), (Color.blue(wallCol) * 0.82f).toInt()), true)
        val p = Paint(Paint.ANTI_ALIAS_FLAG)

        // Concrete sunshade / chajja overhang casting shadow above window
        p.color = 0xFF8A887E.toInt()
        canvas.drawRect(24f, 42f, TEX_SIZE - 24f, 58f, p)
        p.color = Color.argb(115, 18, 20, 18)
        canvas.drawRect(28f, 58f, TEX_SIZE - 28f, 76f, p)

        // Window frame & dark interior glass or wooden louvered shutters
        p.color = frameCol
        canvas.drawRect(38f, 64f, TEX_SIZE - 38f, 196f, p)

        if (isWood) {
            p.color = 0xFF7B4A28.toInt()
            canvas.drawRect(46f, 72f, 124f, 188f, p)
            canvas.drawRect(132f, 72f, TEX_SIZE - 46f, 188f, p)
            p.color = 0xFF472814.toInt()
            p.strokeWidth = 3f
            var ly = 80f
            while (ly < 184f) {
                canvas.drawLine(50f, ly, 120f, ly, p)
                canvas.drawLine(136f, ly, TEX_SIZE - 50f, ly, p)
                ly += 10f
            }
        } else {
            p.shader = LinearGradient(0f, 70f, 0f, 190f, 0xFF282E30.toInt(), 0xFF14181A.toInt(), Shader.TileMode.CLAMP)
            canvas.drawRect(46f, 72f, TEX_SIZE - 46f, 188f, p)
            p.shader = null
            // Subtle dusty glass reflection + interior curtain shadow
            p.color = Color.argb(38, 175, 178, 172)
            p.strokeWidth = 10f
            canvas.drawLine(64f, 178f, 118f, 84f, p)
            canvas.drawLine(152f, 178f, 194f, 96f, p)
        }

        // Security iron grille bars
        if (hasGrille) {
            p.color = 0xFF2B2F32.toInt()
            p.strokeWidth = 3.2f
            var gx = 60f
            while (gx < TEX_SIZE - 48f) {
                canvas.drawLine(gx, 72f, gx, 188f, p)
                gx += 22f
            }
            var gy = 96f
            while (gy < 184f) {
                canvas.drawLine(46f, gy, TEX_SIZE - 46f, gy, p)
                gy += 28f
            }
        }

        // Sill & monsoon rust/mould drips underneath window corners
        p.color = 0xFF8F8B80.toInt()
        canvas.drawRect(32f, 194f, TEX_SIZE - 32f, 206f, p)
        p.color = Color.argb(110, 48, 44, 30)
        canvas.drawLine(46f, 206f, 44f, 250f, p.apply { strokeWidth = 6f })
        canvas.drawLine(TEX_SIZE - 46f, 206f, TEX_SIZE - 44f, 248f, p)
    }

    /**
     * Authentic weathered Kerala commercial RCC upper-storey bay:
     * Exposed concrete pillars, recessed dark bronze/charcoal aluminium sliding windows,
     * concrete lintel + deep monsoon shadow under chajja, and dark shaded office interior.
     * Replaces the rejected blue glass-box curtain wall style completely.
     */
    private fun drawCommercialConcreteWindowBay(canvas: Canvas, rng: DeterministicRng) {
        drawWeatheredPlaster(canvas, rng, 0xFFBEB7A6.toInt(), 0xFF8E8878.toInt(), addPeeling = true)
        val p = Paint(Paint.ANTI_ALIAS_FLAG)

        // Heavy concrete pilasters & spandrel beam
        p.color = 0xFF888479.toInt()
        canvas.drawRect(0f, 0f, 20f, TEX_SIZE.toFloat(), p)
        canvas.drawRect(TEX_SIZE - 20f, 0f, TEX_SIZE.toFloat(), TEX_SIZE.toFloat(), p)
        canvas.drawRect(0f, 0f, TEX_SIZE.toFloat(), 44f, p)
        canvas.drawRect(0f, 202f, TEX_SIZE.toFloat(), TEX_SIZE.toFloat(), p)

        // Deep lintel/chajja cast shadow
        p.color = Color.argb(140, 22, 24, 20)
        canvas.drawRect(20f, 44f, TEX_SIZE - 20f, 64f, p)

        // Recessed bronze/charcoal aluminium window bay (neutral warm-dark interior, zero blue glare)
        p.color = 0xFF3A3530.toInt()
        canvas.drawRect(24f, 56f, TEX_SIZE - 24f, 196f, p)
        p.shader = LinearGradient(0f, 62f, 0f, 190f, 0xFF2C2A27.toInt(), 0xFF171614.toInt(), Shader.TileMode.CLAMP)
        canvas.drawRect(30f, 62f, 124f, 190f, p)
        canvas.drawRect(132f, 62f, TEX_SIZE - 30f, 190f, p)
        p.shader = null

        // Subtle warm office fluorescent glow inside top of window + venetian blind slats
        p.color = Color.argb(35, 228, 212, 178)
        canvas.drawRect(36f, 66f, 118f, 94f, p)
        p.color = Color.argb(42, 70, 66, 60)
        p.strokeWidth = 2f
        var by = 72f
        while (by < 142f) {
            canvas.drawLine(136f, by, TEX_SIZE - 34f, by, p)
            by += 7f
        }

        // Aluminium mullions & concrete sill with rain stain
        p.color = 0xFF6B6760.toInt()
        p.strokeWidth = 4f
        canvas.drawLine(78f, 62f, 78f, 190f, p)
        canvas.drawLine(178f, 62f, 178f, 190f, p)
        canvas.drawLine(30f, 126f, TEX_SIZE - 30f, 126f, p)
        p.color = 0xFF9C978B.toInt()
        canvas.drawRect(18f, 194f, TEX_SIZE - 18f, 206f, p)
        p.color = Color.argb(105, 42, 44, 32)
        p.strokeWidth = 6f
        canvas.drawLine(34f, 206f, 32f, 250f, p)
        canvas.drawLine(TEX_SIZE - 34f, 206f, TEX_SIZE - 36f, 248f, p)
    }

    private fun drawRollingShutter(canvas: Canvas, rng: DeterministicRng, open: Boolean) {
        val p = Paint(Paint.ANTI_ALIAS_FLAG)
        // Concrete shop pillars left/right
        p.color = 0xFFB8B09E.toInt()
        canvas.drawRect(0f, 0f, TEX_SIZE.toFloat(), TEX_SIZE.toFloat(), p)

        // Shutter box housing at top
        p.color = 0xFF4A5A6B.toInt()
        canvas.drawRect(12f, 6f, TEX_SIZE - 12f, 34f, p)

        if (!open) {
            // Closed corrugated painted steel shutter (Kerala blue-grey or sage green with rust at bottom)
            p.color = 0xFF567488.toInt()
            canvas.drawRect(16f, 34f, TEX_SIZE - 16f, TEX_SIZE - 10f, p)
            var y = 40f
            while (y < TEX_SIZE - 12f) {
                p.color = Color.argb(95, 24, 34, 42)
                p.strokeWidth = 3f
                canvas.drawLine(16f, y, TEX_SIZE - 16f, y, p)
                p.color = Color.argb(70, 190, 212, 224)
                p.strokeWidth = 1.5f
                canvas.drawLine(16f, y + 3f, TEX_SIZE - 16f, y + 3f, p)
                y += 11f
            }
            // Bottom lock bar & monsoon rust
            p.color = Color.argb(120, 110, 56, 28)
            canvas.drawRect(16f, TEX_SIZE - 36f, TEX_SIZE - 16f, TEX_SIZE - 10f, p)
            p.color = 0xFF282D32.toInt()
            canvas.drawRect(108f, TEX_SIZE - 28f, 148f, TEX_SIZE - 12f, p)
        } else {
            // Open shop interior with warm fluorescent tube light, colorful shelves & counter!
            p.shader = LinearGradient(0f, 34f, 0f, TEX_SIZE.toFloat(), 0xFFFFF4D2.toInt(), 0xFF6B543C.toInt(), Shader.TileMode.CLAMP)
            canvas.drawRect(18f, 34f, TEX_SIZE - 18f, TEX_SIZE - 12f, p)
            p.shader = null

            // Rolled-up shutter slats tucked near top
            p.color = 0xFF586E7D.toInt()
            canvas.drawRect(18f, 34f, TEX_SIZE - 18f, 64f, p)
            p.color = 0xFF2B3842.toInt()
            p.strokeWidth = 2.5f
            canvas.drawLine(18f, 44f, TEX_SIZE - 18f, 44f, p)
            canvas.drawLine(18f, 54f, TEX_SIZE - 18f, 54f, p)

            // Glowing white ceiling tube light
            p.color = 0xFFFFFFFF.toInt()
            canvas.drawRect(54f, 70f, TEX_SIZE - 54f, 78f, p)

            // Interior stocked shelves with colorful Kerala merchandise boxes/jars/fabrics
            val itemCols = intArrayOf(0xFFC83428.toInt(), 0xFFE8B422.toInt(), 0xFF2E7D4A.toInt(), 0xFF2A5E9E.toInt(), 0xFFD96B1E.toInt(), 0xFFF2ECE0.toInt())
            for (row in 0 until 3) {
                val sy = 96f + row * 34f
                p.color = 0xFF5E432C.toInt()
                canvas.drawRect(24f, sy + 20f, TEX_SIZE - 24f, sy + 25f, p)
                var ix = 28f
                while (ix < TEX_SIZE - 36f) {
                    val iw = rng.range(12f, 24f)
                    val ih = rng.range(12f, 20f)
                    p.color = itemCols[rng.nextInt(itemCols.size)]
                    canvas.drawRect(ix, sy + 20f - ih, ix + iw, sy + 20f, p)
                    ix += iw + 4f
                }
            }
            // Front display counter
            p.color = 0xFF8C6239.toInt()
            canvas.drawRect(22f, 202f, TEX_SIZE - 22f, TEX_SIZE - 12f, p)
            p.color = 0xFFD4C4A8.toInt()
            canvas.drawRect(22f, 200f, TEX_SIZE - 22f, 208f, p)
        }
    }

    private fun drawGlassShowroom(canvas: Canvas, rng: DeterministicRng) {
        val p = Paint(Paint.ANTI_ALIAS_FLAG)
        p.color = 0xFF2B2E36.toInt()
        canvas.drawRect(0f, 0f, TEX_SIZE.toFloat(), TEX_SIZE.toFloat(), p)

        // Warm lit showroom interior visible behind glass (jewellery/textiles/mobile displays)
        p.shader = LinearGradient(0f, 16f, 0f, TEX_SIZE - 16f, 0xFFFFEAB5.toInt(), 0xFF6B4C38.toInt(), Shader.TileMode.CLAMP)
        canvas.drawRect(14f, 16f, TEX_SIZE - 14f, TEX_SIZE - 16f, p)
        p.shader = null

        // Silk saree mannequins / jewellery showcase columns
        p.color = 0xFF9E1C2E.toInt()
        canvas.drawRoundRect(RectF(36f, 92f, 76f, 224f), 10f, 10f, p)
        p.color = 0xFFE6C24C.toInt()
        canvas.drawRect(44f, 114f, 68f, 126f, p)

        p.color = 0xFF1D6E52.toInt()
        canvas.drawRoundRect(RectF(176f, 92f, 216f, 224f), 10f, 10f, p)
        p.color = 0xFFFFD86B.toInt()
        canvas.drawRect(184f, 114f, 208f, 126f, p)

        // Central glass double door
        p.color = Color.argb(80, 145, 210, 240)
        canvas.drawRect(92f, 36f, 164f, TEX_SIZE - 16f, p)
        p.color = 0xFFD0D8DE.toInt()
        p.strokeWidth = 4f
        canvas.drawLine(128f, 36f, 128f, TEX_SIZE - 16f, p)
        canvas.drawLine(118f, 126f, 118f, 166f, p)
        canvas.drawLine(138f, 126f, 138f, 166f, p)

        // Glass specular sheen
        p.color = Color.argb(62, 235, 248, 255)
        p.strokeWidth = 22f
        canvas.drawLine(28f, 220f, 134f, 26f, p)
    }

    private fun drawTiledEntrance(canvas: Canvas, rng: DeterministicRng) {
        val p = Paint(Paint.ANTI_ALIAS_FLAG)
        p.color = 0xFFD4C4AA.toInt()
        canvas.drawRect(0f, 0f, TEX_SIZE.toFloat(), TEX_SIZE.toFloat(), p)
        val step = 32f
        for (r in 0 until 8) {
            for (c in 0 until 8) {
                p.color = if ((r + c) % 2 == 0) 0xFFDED2BE.toInt() else 0xFFC2B29A.toInt()
                canvas.drawRect(c * step + 1.5f, r * step + 1.5f, (c + 1) * step - 1.5f, (r + 1) * step - 1.5f, p)
            }
        }
        // Subtle dusty tire/foot scuffs
        for (i in 0 until 35) {
            p.color = Color.argb(35, 78, 66, 52)
            canvas.drawCircle(rng.range(0f, 256f), rng.range(0f, 256f), rng.range(4f, 14f), p)
        }
    }

    private fun drawCorrugatedAwning(canvas: Canvas, rng: DeterministicRng) {
        val p = Paint(Paint.ANTI_ALIAS_FLAG)
        p.color = 0xFF285880.toInt()
        canvas.drawRect(0f, 0f, TEX_SIZE.toFloat(), TEX_SIZE.toFloat(), p)
        var x = 0f
        while (x < TEX_SIZE) {
            p.color = Color.argb(46, 16, 36, 56)
            canvas.drawRect(x, 0f, x + 8f, TEX_SIZE.toFloat(), p)
            p.color = Color.argb(38, 120, 178, 220)
            canvas.drawRect(x + 8f, 0f, x + 16f, TEX_SIZE.toFloat(), p)
            x += 16f
        }
        // Monsoon rust patches along awning edge
        for (i in 0 until 24) {
            p.color = Color.argb(rng.nextInt(70) + 35, 128, 58, 24)
            canvas.drawCircle(rng.range(0f, 256f), rng.range(0f, 256f), rng.range(5f, 18f), p)
        }
    }

    private fun drawMangaloreRoofTiles(canvas: Canvas, rng: DeterministicRng) {
        val p = Paint(Paint.ANTI_ALIAS_FLAG)
        p.color = 0xFF8C361E.toInt()
        canvas.drawRect(0f, 0f, TEX_SIZE.toFloat(), TEX_SIZE.toFloat(), p)
        val rows = 8
        val cols = 10
        val rh = TEX_SIZE.toFloat() / rows
        val cw = TEX_SIZE.toFloat() / cols
        for (r in 0 until rows) {
            for (c in 0 until cols) {
                val x0 = c * cw
                val y0 = r * rh
                val red = (146 + rng.nextInt(34)).coerceIn(115, 192)
                val grn = (54 + rng.nextInt(22)).coerceIn(40, 88)
                val blu = (30 + rng.nextInt(14)).coerceIn(22, 54)
                p.color = Color.rgb(red, grn, blu)
                canvas.drawRect(x0 + 1f, y0 + 2f, x0 + cw - 1f, y0 + rh - 1f, p)
                // Curved Mangalore tile channel shadow
                p.color = Color.argb(95, 42, 16, 10)
                canvas.drawRect(x0 + cw * 0.42f, y0 + 2f, x0 + cw * 0.62f, y0 + rh, p)
                canvas.drawRect(x0, y0 + rh - 3f, x0 + cw, y0 + rh, p)
                // Tropical dark roof lichen/moss streaks
                if (rng.chance(0.24f)) {
                    p.color = Color.argb(85, 36, 46, 26)
                    canvas.drawCircle(x0 + cw * 0.5f, y0 + rh * 0.5f, rng.range(4f, 10f), p)
                }
            }
        }
    }

    private fun drawFlatConcreteRoof(canvas: Canvas, rng: DeterministicRng) {
        val p = Paint(Paint.ANTI_ALIAS_FLAG)
        p.color = 0xFF6B6A66.toInt()
        canvas.drawRect(0f, 0f, TEX_SIZE.toFloat(), TEX_SIZE.toFloat(), p)
        for (i in 0 until 120) {
            p.color = if (rng.chance(0.55f)) Color.argb(40, 38, 42, 34) else Color.argb(30, 156, 152, 144)
            canvas.drawCircle(rng.range(0f, 256f), rng.range(0f, 256f), rng.range(6f, 26f), p)
        }
        // Waterproof tar seam lines
        p.color = Color.argb(90, 32, 32, 30)
        p.strokeWidth = 3f
        canvas.drawLine(0f, 128f, 256f, 128f, p)
        canvas.drawLine(128f, 0f, 128f, 256f, p)
    }

    private fun drawSintexTank(canvas: Canvas, isBlack: Boolean) {
        val p = Paint(Paint.ANTI_ALIAS_FLAG)
        p.color = if (isBlack) 0xFF1F2326.toInt() else 0xFFE6E8E4.toInt()
        canvas.drawRect(0f, 0f, TEX_SIZE.toFloat(), TEX_SIZE.toFloat(), p)
        // Horizontal moulded ribs
        var y = 18f
        while (y < TEX_SIZE - 12f) {
            p.color = if (isBlack) 0xFF383E44.toInt() else 0xFFC2C6C0.toInt()
            canvas.drawRect(0f, y, TEX_SIZE.toFloat(), y + 8f, p)
            p.color = if (isBlack) 0xFF101316.toInt() else 0xFFA4A8A2.toInt()
            canvas.drawRect(0f, y + 8f, TEX_SIZE.toFloat(), y + 13f, p)
            y += 28f
        }
        // Solar blue collector band on white tank layer for solar heater panels
        if (!isBlack) {
            p.color = 0xFF1A3A6E.toInt()
            canvas.drawRect(0f, 172f, TEX_SIZE.toFloat(), TEX_SIZE.toFloat(), p)
            p.color = 0xFF7CA4D8.toInt()
            p.strokeWidth = 2f
            var sx = 12f
            while (sx < TEX_SIZE) {
                canvas.drawLine(sx, 172f, sx, TEX_SIZE.toFloat(), p)
                sx += 16f
            }
        }
    }

    private fun drawConcreteOrMetalPole(canvas: Canvas, rng: DeterministicRng) {
        val p = Paint(Paint.ANTI_ALIAS_FLAG)
        p.color = 0xFF8C8D88.toInt()
        canvas.drawRect(0f, 0f, TEX_SIZE.toFloat(), TEX_SIZE.toFloat(), p)
        for (i in 0 until 90) {
            p.color = if (rng.chance(0.5f)) Color.argb(42, 46, 48, 40) else Color.argb(40, 128, 70, 38)
            canvas.drawCircle(rng.range(0f, 256f), rng.range(0f, 256f), rng.range(4f, 16f), p)
        }
        // KSEB yellow/black hazard stripe band near base
        p.color = 0xFFD9A81E.toInt()
        canvas.drawRect(0f, 210f, TEX_SIZE.toFloat(), 234f, p)
        p.color = 0xFF1F1F1F.toInt()
        canvas.drawRect(0f, 234f, TEX_SIZE.toFloat(), 256f, p)
    }

    private fun drawTempleFacade(canvas: Canvas, rng: DeterministicRng) {
        val p = Paint(Paint.ANTI_ALIAS_FLAG)
        // Kerala temple white limewash wall with red & saffron vertical stripes (Chuttambalam motif)
        p.color = 0xFFF2ECE0.toInt()
        canvas.drawRect(0f, 0f, TEX_SIZE.toFloat(), TEX_SIZE.toFloat(), p)
        var x = 0f
        while (x < TEX_SIZE) {
            p.color = 0xFFA62418.toInt()
            canvas.drawRect(x, 120f, x + 16f, TEX_SIZE.toFloat(), p)
            p.color = 0xFFE8A61E.toInt()
            canvas.drawRect(x + 16f, 120f, x + 22f, TEX_SIZE.toFloat(), p)
            x += 44f
        }
        // Dark teakwood vilakkumadam band with golden brass lamp dots
        p.color = 0xFF422414.toInt()
        canvas.drawRect(0f, 24f, TEX_SIZE.toFloat(), 116f, p)
        p.color = 0xFFF2C84B.toInt()
        for (r in 0 until 3) {
            for (c in 0 until 9) {
                canvas.drawCircle(16f + c * 28f, 44f + r * 28f, 4.5f, p)
            }
        }
    }

    private fun drawChurchFacade(canvas: Canvas, rng: DeterministicRng) {
        val p = Paint(Paint.ANTI_ALIAS_FLAG)
        p.color = 0xFFF2F0EA.toInt()
        canvas.drawRect(0f, 0f, TEX_SIZE.toFloat(), TEX_SIZE.toFloat(), p)
        // Soft pastel blue/cream trim & gothic arched stained glass windows
        p.color = 0xFFD0DCE6.toInt()
        canvas.drawRect(0f, 0f, TEX_SIZE.toFloat(), 20f, p)
        canvas.drawRect(0f, TEX_SIZE - 22f, TEX_SIZE.toFloat(), TEX_SIZE.toFloat(), p)
        for (cx in listOf(64f, 192f)) {
            p.color = 0xFF244C7A.toInt()
            canvas.drawArc(RectF(cx - 32f, 52f, cx + 32f, 118f), 180f, 180f, true, p)
            canvas.drawRect(cx - 32f, 84f, cx + 32f, 206f, p)
            p.color = 0xFFE6B84C.toInt()
            canvas.drawCircle(cx, 84f, 12f, p)
            p.color = 0xFFF2F0EA.toInt()
            p.strokeWidth = 4f
            canvas.drawLine(cx, 54f, cx, 206f, p)
            canvas.drawLine(cx - 32f, 134f, cx + 32f, 134f, p)
        }
    }

    private fun drawMosqueFacade(canvas: Canvas, rng: DeterministicRng) {
        val p = Paint(Paint.ANTI_ALIAS_FLAG)
        p.color = 0xFFEAF2EA.toInt()
        canvas.drawRect(0f, 0f, TEX_SIZE.toFloat(), TEX_SIZE.toFloat(), p)
        p.color = 0xFF1A6E3E.toInt()
        canvas.drawRect(0f, 0f, TEX_SIZE.toFloat(), 26f, p)
        canvas.drawRect(0f, TEX_SIZE - 18f, TEX_SIZE.toFloat(), TEX_SIZE.toFloat(), p)
        // Pointed green-trimmed Islamic arches
        for (cx in listOf(64f, 192f)) {
            p.color = 0xFF145230.toInt()
            canvas.drawArc(RectF(cx - 34f, 56f, cx + 34f, 126f), 180f, 180f, true, p)
            canvas.drawRect(cx - 34f, 90f, cx + 34f, 224f, p)
            p.color = 0xFF0E2B20.toInt()
            canvas.drawArc(RectF(cx - 26f, 66f, cx + 26f, 122f), 180f, 180f, true, p)
            canvas.drawRect(cx - 26f, 94f, cx + 26f, 224f, p)
        }
    }

    private fun drawFootpathTile(canvas: Canvas, rng: DeterministicRng) {
        val p = Paint(Paint.ANTI_ALIAS_FLAG)
        // Weathered Kerala grey concrete footpath base (NO red/white checkerboard!)
        p.color = 0xFF7D7B74.toInt()
        canvas.drawRect(0f, 0f, TEX_SIZE.toFloat(), TEX_SIZE.toFloat(), p)

        // Precast concrete footpath slabs (2 rows x 4 large slabs with realistic expansion joints & mottled weathering)
        val slabW = 64f
        val slabH = 108f
        for (row in 0 until 2) {
            val y0 = 34f + row * slabH
            val xOff = if (row == 1) 28f else 0f
            for (col in -1 until 5) {
                val x0 = col * slabW + xOff
                val shade = 0x7A + rng.range(-12f, 14f).toInt()
                val r = (shade + rng.range(-3f, 5f).toInt()).coerceIn(85, 162)
                val g = (shade + rng.range(-3f, 3f).toInt()).coerceIn(84, 158)
                val b = (shade + rng.range(-6f, 1f).toInt()).coerceIn(78, 150)
                p.color = Color.rgb(r, g, b)
                canvas.drawRect(x0 + 2f, y0 + 2f, x0 + slabW - 2f, y0 + slabH - 2f, p)

                // Dark mortar / dirt seam between precast concrete slabs
                p.color = 0xFF423E38.toInt()
                p.style = Paint.Style.STROKE
                p.strokeWidth = 2.6f
                canvas.drawRect(x0 + 1f, y0 + 1f, x0 + slabW - 1f, y0 + slabH - 1f, p)
                p.style = Paint.Style.FILL

                // Subtle concrete aggregate & monsoon damp mottling
                for (s in 0 until 18) {
                    val sx = x0 + rng.range(4f, slabW - 4f)
                    val sy = y0 + rng.range(4f, slabH - 4f)
                    val sr = rng.range(1.2f, 5.2f)
                    p.color = if (s % 3 == 0) 0x33383530 else 0x269E9A90
                    canvas.drawCircle(sx, sy, sr, p)
                }
            }
        }

        // Chamfered weathered granite/concrete kerb blocks along road edge (top 32px, natural grey stone)
        for (k in 0 until 4) {
            val kx = k * 64f
            val tone = 0x8E + rng.range(-10f, 10f).toInt()
            p.color = Color.rgb(tone, tone - 2, tone - 6)
            canvas.drawRect(kx + 1.5f, 0f, kx + 62.5f, 28f, p)
            // Chamfered top bevel highlight & dark kerb joint shadow
            p.color = 0x44FFFFFF
            canvas.drawRect(kx + 2f, 2f, kx + 62f, 7f, p)
            p.color = 0xFF3A3732.toInt()
            canvas.drawRect(kx, 28f, kx + 64f, 34f, p)
            canvas.drawRect(kx + 62.5f, 0f, kx + 64f, 32f, p)
        }

        // Slotted precast stormwater drain cover slab embedded along footpath gutter
        p.color = 0xFF565550.toInt()
        canvas.drawRect(72f, 40f, 184f, 76f, p)
        p.color = 0xFF1F1E1C.toInt()
        for (slot in 0 until 6) {
            val sx = 82f + slot * 16f
            canvas.drawRect(sx, 47f, sx + 7.5f, 69f, p)
        }

        // Reddish Kerala laterite dust settled along gutter & joints + scattered dried fallen leaves
        p.color = 0x487A472C
        canvas.drawRect(0f, 26f, TEX_SIZE.toFloat(), 44f, p)
        for (l in 0 until 14) {
            val lx = rng.range(10f, TEX_SIZE - 10f)
            val ly = rng.range(34f, TEX_SIZE - 12f)
            p.color = if (l % 2 == 0) 0xCC7B5B32.toInt() else 0xBB5D4322.toInt()
            canvas.save()
            canvas.rotate(rng.range(0f, 360f), lx, ly)
            canvas.drawOval(lx - 4.8f, ly - 2.2f, lx + 4.8f, ly + 2.2f, p)
            canvas.restore()
        }
    }

    private fun drawCompoundWallGate(canvas: Canvas, rng: DeterministicRng) {
        drawLateriteMasonry(canvas, rng)
        val p = Paint(Paint.ANTI_ALIAS_FLAG)
        // Plastered coping cap along top
        p.color = 0xFFD6CCB8.toInt()
        canvas.drawRect(0f, 0f, TEX_SIZE.toFloat(), 26f, p)
        // Iron gate bars in right half for compound gates
        p.color = 0xFF2A3A44.toInt()
        canvas.drawRect(140f, 26f, 244f, 246f, p)
        p.color = 0xFF7A8C96.toInt()
        p.strokeWidth = 4f
        var x = 152f
        while (x < 240f) {
            canvas.drawLine(x, 30f, x, 242f, p)
            x += 14f
        }
    }

    private fun drawShopGoodsProduce(canvas: Canvas, rng: DeterministicRng) {
        val p = Paint(Paint.ANTI_ALIAS_FLAG)
        // Jute sack base + green coconuts + yellow Nendran banana bunches + red tomatoes/plastic crates
        p.color = 0xFF9E8458.toInt()
        canvas.drawRect(0f, 0f, TEX_SIZE.toFloat(), TEX_SIZE.toFloat(), p)
        // Coconuts cluster (top-left)
        for (i in 0 until 26) {
            p.color = if (rng.chance(0.55f)) 0xFF4D7A22.toInt() else 0xFF6B421E.toInt()
            canvas.drawCircle(rng.range(14f, 120f), rng.range(14f, 120f), rng.range(10f, 17f), p)
        }
        // Yellow Kerala Nendran banana bunches (top-right)
        for (i in 0 until 24) {
            p.color = if (rng.chance(0.75f)) 0xFFE5B81E.toInt() else 0xFF8AA824.toInt()
            canvas.drawOval(RectF(rng.range(132f, 224f), rng.range(12f, 108f), rng.range(160f, 248f), rng.range(36f, 124f)), p)
        }
        // Colorful vegetables & plastic buckets (bottom)
        val crateCols = intArrayOf(0xFFD6321E.toInt(), 0xFF1E74B8.toInt(), 0xFF2C9C4A.toInt(), 0xFFE68A1E.toInt())
        for (c in 0 until 4) {
            p.color = crateCols[c]
            canvas.drawRect(8f + c * 62f, 138f, 62f + c * 62f, 246f, p)
            p.color = Color.argb(90, 255, 255, 255)
            canvas.drawRect(14f + c * 62f, 146f, 56f + c * 62f, 166f, p)
        }
    }

    private fun drawTeaCabinetAndSacks(canvas: Canvas, rng: DeterministicRng) {
        val p = Paint(Paint.ANTI_ALIAS_FLAG)
        // Glass snack cabinet (upper half) with golden Pazham Pori / Parippu Vada / Bonda
        p.color = 0xFF28485A.toInt()
        canvas.drawRect(0f, 0f, TEX_SIZE.toFloat(), 138f, p)
        p.color = 0xFFE8D8B0.toInt()
        canvas.drawRect(12f, 12f, TEX_SIZE - 12f, 126f, p)
        p.color = 0xFF8A6B48.toInt()
        canvas.drawRect(12f, 68f, TEX_SIZE - 12f, 74f, p)
        // Golden fried Kerala snacks inside glass case
        for (i in 0 until 22) {
            p.color = if (rng.chance(0.5f)) 0xFFD98A18.toInt() else 0xFFB05814.toInt()
            canvas.drawOval(RectF(20f + (i % 7) * 30f, 34f + (i / 11) * 56f, 44f + (i % 7) * 30f, 58f + (i / 11) * 56f), p)
        }
        // Wooden tea bench & rice sacks (bottom half)
        p.color = 0xFFA68B5B.toInt()
        canvas.drawRect(0f, 138f, TEX_SIZE.toFloat(), TEX_SIZE.toFloat(), p)
        p.color = 0xFF7A623C.toInt()
        p.strokeWidth = 2f
        var y = 148f
        while (y < 252f) {
            canvas.drawLine(0f, y, 256f, y, p)
            y += 12f
        }
    }

    private fun drawFlowerVendorTexture(canvas: Canvas, rng: DeterministicRng) {
        val p = Paint(Paint.ANTI_ALIAS_FLAG)
        // Bright colorful striped Kerala vendor umbrella (top half)
        val stripes = intArrayOf(0xFFD62828.toInt(), 0xFFF2C81E.toInt(), 0xFF1E78B8.toInt(), 0xFF289642.toInt())
        for (i in 0 until 8) {
            p.color = stripes[i % stripes.size]
            canvas.drawRect(i * 32f, 0f, (i + 1) * 32f, 128f, p)
        }
        // Hanging jasmine, marigold, tulasi garlands & coconut offerings (bottom half)
        p.color = 0xFF2E5C22.toInt()
        canvas.drawRect(0f, 128f, TEX_SIZE.toFloat(), TEX_SIZE.toFloat(), p)
        for (i in 0 until 12) {
            val gx = 12f + i * 20f
            p.color = when (i % 3) {
                0 -> 0xFFFFF8E8.toInt() // Jasmine
                1 -> 0xFFFF9A14.toInt() // Marigold
                else -> 0xFFD92E3A.toInt() // Rose/Ixora
            }
            for (b in 0 until 7) {
                canvas.drawCircle(gx, 142f + b * 16f, 7f, p)
            }
        }
    }

    private fun drawAutoRickshawTexture(canvas: Canvas) {
        val p = Paint(Paint.ANTI_ALIAS_FLAG)
        // Classic Kerala Yellow-Top & Black-Body Auto Rickshaw
        p.color = 0xFFF2B816.toInt()
        canvas.drawRect(0f, 0f, TEX_SIZE.toFloat(), 116f, p)
        p.color = 0xFF1A1D22.toInt()
        canvas.drawRect(0f, 116f, TEX_SIZE.toFloat(), TEX_SIZE.toFloat(), p)
        // Windshield
        p.color = 0xFF3E6C88.toInt()
        canvas.drawRoundRect(RectF(28f, 24f, 228f, 102f), 12f, 12f, p)
        // Bright yellow Kerala stripe & headlamp
        p.color = 0xFFFFD842.toInt()
        canvas.drawRect(0f, 166f, TEX_SIZE.toFloat(), 180f, p)
        p.color = 0xFFFFF8D8.toInt()
        canvas.drawCircle(128f, 144f, 18f, p)
    }

    private fun drawParkedVehicleTexture(canvas: Canvas) {
        val p = Paint(Paint.ANTI_ALIAS_FLAG)
        // White delivery van + metallic scooter body
        p.color = 0xFFEAECE8.toInt()
        canvas.drawRect(0f, 0f, TEX_SIZE.toFloat(), TEX_SIZE.toFloat(), p)
        // Windshield & side windows
        p.color = 0xFF284256.toInt()
        canvas.drawRect(18f, 24f, 238f, 112f, p)
        // Red/Blue commercial goods stripe
        p.color = 0xFF1E5A9E.toInt()
        canvas.drawRect(0f, 134f, TEX_SIZE.toFloat(), 154f, p)
        // Dark bumper & tyres band
        p.color = 0xFF22262A.toInt()
        canvas.drawRect(0f, 206f, TEX_SIZE.toFloat(), TEX_SIZE.toFloat(), p)
    }

    private fun drawRuralPondAndPaddy(canvas: Canvas, rng: DeterministicRng) {
        val p = Paint(Paint.ANTI_ALIAS_FLAG)
        // Rich green Kerala Kulam (pond) water + emerald paddy seedlings
        p.shader = LinearGradient(0f, 0f, 0f, TEX_SIZE.toFloat(), 0xFF1F5438.toInt(), 0xFF2E7A32.toInt(), Shader.TileMode.CLAMP)
        canvas.drawRect(0f, 0f, TEX_SIZE.toFloat(), TEX_SIZE.toFloat(), p)
        p.shader = null
        // Water ripples & lotus pads
        for (i in 0 until 40) {
            p.color = if (rng.chance(0.45f)) Color.argb(120, 72, 136, 56) else Color.argb(65, 160, 210, 195)
            canvas.drawOval(RectF(rng.range(8f, 224f), rng.range(8f, 224f), rng.range(28f, 248f), rng.range(20f, 240f)), p)
        }
    }

    private fun drawGulfStoneOrnateWall(canvas: Canvas, rng: DeterministicRng) {
        val p = Paint(Paint.ANTI_ALIAS_FLAG)
        p.shader = LinearGradient(0f, 0f, 0f, TEX_SIZE.toFloat(), 0xFFD9C7A6.toInt(), 0xFFE8DCC6.toInt(), Shader.TileMode.CLAMP)
        canvas.drawRect(0f, 0f, TEX_SIZE.toFloat(), TEX_SIZE.toFloat(), p)
        p.shader = null
        // Ashlar stone cladding courses & ornate cornice band
        p.color = Color.argb(95, 138, 118, 88)
        p.strokeWidth = 2f
        var y = 32f
        while (y < TEX_SIZE) {
            canvas.drawLine(0f, y, TEX_SIZE.toFloat(), y, p)
            val off = if (((y / 32f).toInt() and 1) == 0) 0f else 32f
            var x = off
            while (x < TEX_SIZE) {
                canvas.drawLine(x, y, x, (y + 32f).coerceAtMost(TEX_SIZE.toFloat()), p)
                x += 64f
            }
            y += 32f
        }
        p.color = 0xFFF2EAD8.toInt()
        canvas.drawRect(0f, 0f, TEX_SIZE.toFloat(), 20f, p)
        for (i in 0 until 24) {
            p.color = Color.argb(28, 52, 46, 36)
            canvas.drawCircle(rng.range(8f, 248f), rng.range(24f, 250f), rng.range(8f, 24f), p)
        }
    }

    private fun drawColonialArchBrick(canvas: Canvas, rng: DeterministicRng) {
        val p = Paint(Paint.ANTI_ALIAS_FLAG)
        p.color = 0xFFC7B294.toInt()
        canvas.drawRect(0f, 0f, TEX_SIZE.toFloat(), TEX_SIZE.toFloat(), p)
        // Exposed heritage lime-plaster & brick pilaster bay with classic white arch mould
        p.color = 0xFFEAE2CE.toInt()
        canvas.drawRect(0f, 0f, 34f, TEX_SIZE.toFloat(), p)
        canvas.drawRect(222f, 0f, TEX_SIZE.toFloat(), TEX_SIZE.toFloat(), p)
        p.color = 0xFF9E4B32.toInt()
        canvas.drawArc(RectF(42f, 22f, 214f, 164f), 180f, 180f, true, p)
        p.color = 0xFF282420.toInt()
        canvas.drawArc(RectF(56f, 34f, 200f, 152f), 180f, 180f, true, p)
        canvas.drawRect(56f, 92f, 200f, 234f, p)
        // Louvered wooden colonial shutters
        p.color = 0xFF2C5E3E.toInt()
        canvas.drawRect(58f, 96f, 102f, 230f, p)
        canvas.drawRect(154f, 96f, 198f, 230f, p)
        for (i in 0 until 44) {
            p.color = Color.argb(30, 38, 42, 32)
            canvas.drawLine(rng.range(0f, 256f), 0f, rng.range(0f, 256f), rng.range(45f, 190f), p)
        }
    }

    private fun drawHospitalClinicalBay(canvas: Canvas, rng: DeterministicRng) {
        val p = Paint(Paint.ANTI_ALIAS_FLAG)
        p.color = 0xFFE8EEF2.toInt()
        canvas.drawRect(0f, 0f, TEX_SIZE.toFloat(), TEX_SIZE.toFloat(), p)
        // Steel-blue clinical hospital accent band & wide aluminium-framed windows
        p.color = 0xFF1B7898.toInt()
        canvas.drawRect(0f, 0f, TEX_SIZE.toFloat(), 32f, p)
        p.color = 0xFFB8C4CC.toInt()
        canvas.drawRect(26f, 52f, 230f, 188f, p)
        p.color = 0xFF3E6C84.toInt()
        canvas.drawRect(36f, 62f, 124f, 178f, p)
        canvas.drawRect(132f, 62f, 220f, 178f, p)
        p.color = Color.argb(75, 220, 245, 255)
        canvas.drawLine(46f, 70f, 112f, 166f, p)
        for (i in 0 until 20) {
            p.color = Color.argb(22, 40, 50, 44)
            canvas.drawLine(rng.range(0f, 256f), 0f, rng.range(0f, 256f), rng.range(40f, 180f), p)
        }
    }

    private fun drawGovtSchoolVeranda(canvas: Canvas, rng: DeterministicRng) {
        val p = Paint(Paint.ANTI_ALIAS_FLAG)
        // Classic Kerala mustard-yellow & maroon lower dado school wall with wood-slat classroom windows
        p.color = 0xFFE5C468.toInt()
        canvas.drawRect(0f, 0f, TEX_SIZE.toFloat(), 176f, p)
        p.color = 0xFF7D2E24.toInt()
        canvas.drawRect(0f, 176f, TEX_SIZE.toFloat(), TEX_SIZE.toFloat(), p)
        // Classroom window opening with wooden vertical bars
        p.color = 0xFF261E18.toInt()
        canvas.drawRect(44f, 38f, 212f, 152f, p)
        p.color = 0xFF6B4226.toInt()
        p.strokeWidth = 5f
        var x = 62f
        while (x < 206f) {
            canvas.drawLine(x, 42f, x, 148f, p)
            x += 22f
        }
        for (i in 0 until 32) {
            p.color = Color.argb(28, 38, 44, 30)
            canvas.drawLine(rng.range(0f, 256f), 0f, rng.range(0f, 256f), rng.range(40f, 210f), p)
        }
    }

    private fun drawPetrolBunkCanopy(canvas: Canvas, rng: DeterministicRng) {
        val p = Paint(Paint.ANTI_ALIAS_FLAG)
        // Generic unbranded Kerala petrol bunk orange-navy fascia (no real brand logos)
        p.color = 0xFFF2F4F6.toInt()
        canvas.drawRect(0f, 0f, TEX_SIZE.toFloat(), TEX_SIZE.toFloat(), p)
        p.color = 0xFFD9531E.toInt()
        canvas.drawRect(0f, 18f, TEX_SIZE.toFloat(), 112f, p)
        p.color = 0xFF14386E.toInt()
        canvas.drawRect(0f, 112f, TEX_SIZE.toFloat(), 168f, p)
        p.color = 0xFFEAC238.toInt()
        canvas.drawRect(0f, 168f, TEX_SIZE.toFloat(), 184f, p)
        for (i in 0 until 18) {
            p.color = Color.argb(18, 40, 44, 48)
            canvas.drawCircle(rng.range(0f, 256f), rng.range(0f, 256f), rng.range(6f, 22f), p)
        }
    }

    private fun drawCorrugatedTinRoof(canvas: Canvas, rng: DeterministicRng) {
        val p = Paint(Paint.ANTI_ALIAS_FLAG)
        p.color = 0xFF6C767D.toInt()
        canvas.drawRect(0f, 0f, TEX_SIZE.toFloat(), TEX_SIZE.toFloat(), p)
        var x = 0f
        while (x < TEX_SIZE) {
            p.color = Color.argb(70, 220, 228, 234)
            canvas.drawRect(x, 0f, x + 6f, TEX_SIZE.toFloat(), p)
            p.color = Color.argb(90, 36, 40, 44)
            canvas.drawRect(x + 8f, 0f, x + 13f, TEX_SIZE.toFloat(), p)
            x += 16f
        }
        // Coastal/monsoon rust patches
        for (i in 0 until 32) {
            p.color = Color.argb(rng.nextInt(90) + 45, 118, 56, 28)
            canvas.drawOval(RectF(rng.range(0f, 210f), rng.range(0f, 210f), rng.range(24f, 256f), rng.range(24f, 256f)), p)
        }
    }

    private fun drawJettyGraniteTimber(canvas: Canvas, rng: DeterministicRng) {
        val p = Paint(Paint.ANTI_ALIAS_FLAG)
        p.color = 0xFF6B5842.toInt()
        canvas.drawRect(0f, 0f, TEX_SIZE.toFloat(), TEX_SIZE.toFloat(), p)
        // Weathered timber jetty planks (upper) + wet algae-stained granite block seawall (lower)
        for (i in 0 until 8) {
            val y0 = i * 16f
            p.color = if (i % 2 == 0) 0xFF7D6548.toInt() else 0xFF665038.toInt()
            canvas.drawRect(0f, y0, TEX_SIZE.toFloat(), y0 + 14f, p)
        }
        p.color = 0xFF484E48.toInt()
        canvas.drawRect(0f, 128f, TEX_SIZE.toFloat(), TEX_SIZE.toFloat(), p)
        p.color = Color.argb(110, 32, 62, 30)
        canvas.drawRect(0f, 188f, TEX_SIZE.toFloat(), TEX_SIZE.toFloat(), p)
        for (i in 0 until 24) {
            p.color = Color.argb(55, 28, 32, 26)
            canvas.drawRect(rng.range(0f, 210f), rng.range(130f, 236f), rng.range(40f, 256f), rng.range(160f, 256f), p)
        }
    }

    private fun drawBoatHullAndNets(canvas: Canvas, rng: DeterministicRng) {
        val p = Paint(Paint.ANTI_ALIAS_FLAG)
        // Bright painted Kerala fishing vallam hull (cobalt blue + saffron bow stripe) & green nylon nets
        p.color = 0xFF144E82.toInt()
        canvas.drawRect(0f, 0f, TEX_SIZE.toFloat(), 150f, p)
        p.color = 0xFFE68A1E.toInt()
        canvas.drawRect(0f, 24f, TEX_SIZE.toFloat(), 52f, p)
        p.color = 0xFF28745E.toInt()
        canvas.drawRect(0f, 150f, TEX_SIZE.toFloat(), TEX_SIZE.toFloat(), p)
        p.color = Color.argb(145, 160, 230, 195)
        p.strokeWidth = 2f
        var x = 0f
        while (x < TEX_SIZE) {
            canvas.drawLine(x, 152f, x + 64f, 256f, p)
            canvas.drawLine(x + 64f, 152f, x, 256f, p)
            x += 18f
        }
        for (i in 0 until 20) {
            p.color = Color.argb(45, 24, 28, 22)
            canvas.drawCircle(rng.range(0f, 256f), rng.range(0f, 150f), rng.range(6f, 18f), p)
        }
    }

    private fun drawTyreStackRubber(canvas: Canvas, rng: DeterministicRng) {
        val p = Paint(Paint.ANTI_ALIAS_FLAG)
        p.color = 0xFF232528.toInt()
        canvas.drawRect(0f, 0f, TEX_SIZE.toFloat(), TEX_SIZE.toFloat(), p)
        p.color = 0xFF34383E.toInt()
        p.strokeWidth = 5f
        var y = 14f
        while (y < TEX_SIZE) {
            canvas.drawLine(0f, y, TEX_SIZE.toFloat(), y, p)
            y += 22f
        }
        p.color = Color.argb(65, 92, 82, 70)
        for (i in 0 until 26) {
            canvas.drawCircle(rng.range(0f, 256f), rng.range(0f, 256f), rng.range(4f, 16f), p)
        }
    }

    private fun drawTimberLogStack(canvas: Canvas, rng: DeterministicRng) {
        val p = Paint(Paint.ANTI_ALIAS_FLAG)
        // Teak/jackwood sawn timber bark & concentric wood rings
        p.color = 0xFF5E432A.toInt()
        canvas.drawRect(0f, 0f, TEX_SIZE.toFloat(), 148f, p)
        p.color = 0xFF422C18.toInt()
        p.strokeWidth = 4f
        var x = 10f
        while (x < TEX_SIZE) {
            canvas.drawLine(x, 0f, x, 148f, p)
            x += 18f
        }
        p.color = 0xFFB88852.toInt()
        canvas.drawRect(0f, 148f, TEX_SIZE.toFloat(), TEX_SIZE.toFloat(), p)
        p.color = 0xFF7D542C.toInt()
        p.style = Paint.Style.STROKE
        for (cx in intArrayOf(52, 128, 204)) {
            for (r in intArrayOf(12, 22, 32)) {
                canvas.drawCircle(cx.toFloat(), 202f, r.toFloat(), p)
            }
        }
        for (i in 0 until 12) {
            p.color = Color.argb(40, 30, 22, 14)
            canvas.drawCircle(rng.range(0f, 256f), rng.range(0f, 148f), rng.range(4f, 14f), p)
        }
    }

    private fun drawNurseryPotsAndPlants(canvas: Canvas, rng: DeterministicRng) {
        val p = Paint(Paint.ANTI_ALIAS_FLAG)
        // Terracotta pots (bottom) + lush ornamental crotons/bougainvillea (top)
        p.color = 0xFF286628.toInt()
        canvas.drawRect(0f, 0f, TEX_SIZE.toFloat(), 144f, p)
        for (i in 0 until 45) {
            p.color = when (i % 4) {
                0 -> 0xFF449438.toInt()
                1 -> 0xFFD9386A.toInt()
                2 -> 0xFFE6A822.toInt()
                else -> 0xFF1E521C.toInt()
            }
            canvas.drawCircle(rng.range(8f, 248f), rng.range(8f, 136f), rng.range(7f, 16f), p)
        }
        p.color = 0xFFB4522E.toInt()
        canvas.drawRect(0f, 144f, TEX_SIZE.toFloat(), TEX_SIZE.toFloat(), p)
        p.color = 0xFF8C3C1E.toInt()
        canvas.drawRect(0f, 144f, TEX_SIZE.toFloat(), 168f, p)
    }

    private fun drawDrainGrateConcrete(canvas: Canvas, rng: DeterministicRng) {
        val p = Paint(Paint.ANTI_ALIAS_FLAG)
        p.color = 0xFF7D7E78.toInt()
        canvas.drawRect(0f, 0f, TEX_SIZE.toFloat(), TEX_SIZE.toFloat(), p)
        // Heavy cast-iron & precast Kerala stormwater drain slots
        p.color = 0xFF262A2C.toInt()
        var x = 22f
        while (x < TEX_SIZE - 22f) {
            canvas.drawRoundRect(RectF(x, 34f, x + 16f, TEX_SIZE - 34f), 4f, 4f, p)
            x += 34f
        }
        for (i in 0 until 32) {
            p.color = Color.argb(35, 36, 40, 32)
            canvas.drawCircle(rng.range(0f, 256f), rng.range(0f, 256f), rng.range(4f, 14f), p)
        }
    }

    private fun drawMarketStallCounter(canvas: Canvas, rng: DeterministicRng) {
        val p = Paint(Paint.ANTI_ALIAS_FLAG)
        // Striped tarpaulin + wooden stall counter with fruit/spice baskets
        val stripes = intArrayOf(0xFF1E669E.toInt(), 0xFFE8EEF2.toInt(), 0xFFD94A22.toInt(), 0xFFE8EEF2.toInt())
        for (i in 0 until 8) {
            p.color = stripes[i % stripes.size]
            canvas.drawRect(i * 32f, 0f, (i + 1) * 32f, 108f, p)
        }
        p.color = 0xFF785230.toInt()
        canvas.drawRect(0f, 108f, TEX_SIZE.toFloat(), TEX_SIZE.toFloat(), p)
        for (i in 0 until 18) {
            p.color = if (i % 3 == 0) 0xFFE8B424.toInt() else if (i % 3 == 1) 0xFF3A8C32.toInt() else 0xFFC83C28.toInt()
            canvas.drawCircle(16f + (i % 6) * 40f, 142f + (i / 6) * 36f, 13f, p)
        }
        for (i in 0 until 12) {
            p.color = Color.argb(26, 30, 26, 20)
            canvas.drawCircle(rng.range(0f, 256f), rng.range(0f, 108f), rng.range(6f, 18f), p)
        }
    }

    private fun drawTempleCopperRoof(canvas: Canvas, rng: DeterministicRng) {
        val p = Paint(Paint.ANTI_ALIAS_FLAG)
        // Traditional Kerala temple ribbed copper-clad pagoda roof with aged verdigris patina
        p.shader = LinearGradient(0f, 0f, 0f, TEX_SIZE.toFloat(), 0xFF8C4E2B.toInt(), 0xFF66341A.toInt(), Shader.TileMode.CLAMP)
        canvas.drawRect(0f, 0f, TEX_SIZE.toFloat(), TEX_SIZE.toFloat(), p)
        p.shader = null
        var x = 0f
        while (x < TEX_SIZE) {
            p.color = Color.argb(95, 224, 154, 96)
            canvas.drawRect(x, 0f, x + 5f, TEX_SIZE.toFloat(), p)
            p.color = Color.argb(85, 58, 118, 94) // Subtle copper verdigris
            canvas.drawRect(x + 9f, 0f, x + 13f, TEX_SIZE.toFloat(), p)
            x += 18f
        }
        for (i in 0 until 16) {
            p.color = Color.argb(40, 48, 110, 86)
            canvas.drawCircle(rng.range(0f, 256f), rng.range(0f, 256f), rng.range(8f, 24f), p)
        }
    }

    private fun drawModernShowroomCladding(canvas: Canvas, rng: DeterministicRng) {
        val p = Paint(Paint.ANTI_ALIAS_FLAG)
        // ACP composite matte charcoal + warm champagne architectural panels
        p.color = 0xFF2B343E.toInt()
        canvas.drawRect(0f, 0f, TEX_SIZE.toFloat(), TEX_SIZE.toFloat(), p)
        p.color = 0xFF3A4652.toInt()
        for (r in 0 until 4) {
            for (c in 0 until 4) {
                canvas.drawRect(c * 64f + 2f, r * 64f + 2f, (c + 1) * 64f - 2f, (r + 1) * 64f - 2f, p)
            }
        }
        p.color = 0xFFBDA472.toInt()
        canvas.drawRect(0f, 120f, TEX_SIZE.toFloat(), 138f, p)
        for (i in 0 until 18) {
            p.color = Color.argb(24, 24, 28, 32)
            canvas.drawLine(rng.range(0f, 256f), 0f, rng.range(0f, 256f), rng.range(40f, 160f), p)
        }
    }

    private fun drawLateriteChuttumathilWall(canvas: Canvas, rng: DeterministicRng) {
        val p = Paint(Paint.ANTI_ALIAS_FLAG)
        // Exposed coursed red Kerala laterite compound wall + lime-plaster upper coping + moss streaks
        p.color = 0xFF7D3422.toInt()
        canvas.drawRect(0f, 0f, TEX_SIZE.toFloat(), TEX_SIZE.toFloat(), p)
        // Top traditional lime-washed coping band
        p.color = 0xFFD9C9AC.toInt()
        canvas.drawRect(0f, 0f, TEX_SIZE.toFloat(), 38f, p)
        p.color = 0xFFB85432.toInt()
        canvas.drawRect(0f, 34f, TEX_SIZE.toFloat(), 44f, p)
        // Laterite block courses
        val rows = 6
        val rowH = (TEX_SIZE - 44f) / rows
        for (r in 0 until rows) {
            val y0 = 44f + r * rowH
            val off = if (r % 2 == 0) 0f else 32f
            var x = -off
            while (x < TEX_SIZE) {
                val shade = rng.range(-18f, 18f).toInt()
                p.color = Color.rgb(
                    (138 + shade).coerceIn(60, 185),
                    (58 + shade / 2).coerceIn(30, 95),
                    (38 + shade / 3).coerceIn(20, 70)
                )
                canvas.drawRect(x + 2f, y0 + 2f, x + 62f, y0 + rowH - 2f, p)
                // Porous laterite pits
                for (k in 0 until 6) {
                    p.color = Color.argb(85, 58, 22, 14)
                    canvas.drawCircle(x + rng.range(8f, 56f), y0 + rng.range(6f, rowH - 6f), rng.range(1.5f, 4.2f), p)
                }
                x += 64f
            }
        }
        // Monsoon moss streaks from coping
        for (i in 0 until 42) {
            p.color = Color.argb(rng.nextInt(55) + 25, 34, 48, 22)
            p.strokeWidth = rng.range(2f, 7f)
            val sx = rng.range(0f, 256f)
            canvas.drawLine(sx, 36f, sx + rng.range(-4f, 4f), rng.range(100f, 250f), p)
        }
    }

    private fun drawGothicStainedGlassRose(canvas: Canvas, rng: DeterministicRng) {
        val p = Paint(Paint.ANTI_ALIAS_FLAG)
        // Cream limestone Gothic nave masonry with twin arched lancets & top rose window
        p.color = 0xFFD9CFB9.toInt()
        canvas.drawRect(0f, 0f, TEX_SIZE.toFloat(), TEX_SIZE.toFloat(), p)
        p.color = Color.argb(40, 140, 128, 108)
        for (y in 0 until 256 step 24) canvas.drawLine(0f, y.toFloat(), 256f, y.toFloat(), p)

        // Rose window at top center
        p.style = Paint.Style.FILL
        p.color = 0xFF1A2848.toInt()
        canvas.drawCircle(128f, 66f, 46f, p)
        val petalCols = intArrayOf(0xFFD93838.toInt(), 0xFFE6B428.toInt(), 0xFF2878C8.toInt(), 0xFF28965A.toInt())
        for (k in 0 until 8) {
            val a = k * (PI.toFloat() / 4f)
            p.color = petalCols[k % petalCols.size]
            canvas.drawCircle(128f + cos(a) * 24f, 66f + sin(a) * 24f, 11f, p)
        }
        p.color = 0xFFF2D266.toInt()
        canvas.drawCircle(128f, 66f, 10f, p)
        p.style = Paint.Style.STROKE
        p.strokeWidth = 5f
        p.color = 0xFFAFA28B.toInt()
        canvas.drawCircle(128f, 66f, 46f, p)

        // Twin pointed Gothic stained glass lancets below
        p.style = Paint.Style.FILL
        for (lx in floatArrayOf(58f, 148f)) {
            p.color = 0xFF182A4A.toInt()
            canvas.drawRoundRect(RectF(lx, 134f, lx + 50f, 238f), 25f, 25f, p)
            p.color = 0xFF326EC8.toInt()
            canvas.drawRect(lx + 6f, 162f, lx + 44f, 232f, p)
            p.color = 0xFFD94A28.toInt()
            canvas.drawCircle(lx + 25f, 156f, 14f, p)
            p.color = 0xFF1F2226.toInt()
            canvas.drawLine(lx + 25f, 138f, lx + 25f, 236f, p.apply { strokeWidth = 3f })
        }
        for (i in 0 until 20) {
            p.color = Color.argb(24, 52, 56, 44)
            canvas.drawLine(rng.range(0f, 256f), 0f, rng.range(0f, 256f), rng.range(60f, 200f), p)
        }
    }

    private fun drawSakthanRedBrickClocktower(canvas: Canvas, rng: DeterministicRng) {
        val p = Paint(Paint.ANTI_ALIAS_FLAG)
        // Heritage red-brick masonry (bottom 65%) + octagonal ivory clock dial bezel (top 35%)
        p.color = 0xFF8C3626.toInt()
        canvas.drawRect(0f, 0f, TEX_SIZE.toFloat(), TEX_SIZE.toFloat(), p)
        for (r in 0 until 16) {
            val y = r * 16f
            val off = if (r % 2 == 0) 0f else 18f
            var x = -off
            while (x < TEX_SIZE) {
                val d = rng.nextInt(26) - 13
                p.color = Color.rgb((148 + d).coerceIn(90, 185), (56 + d / 2).coerceIn(30, 80), (40 + d / 2).coerceIn(22, 68))
                canvas.drawRect(x + 1.5f, y + 1.5f, x + 34f, y + 14.5f, p)
                x += 36f
            }
        }
        // White stucco cornice & clock dial at top-center
        p.color = 0xFFE6DEC8.toInt()
        canvas.drawRect(0f, 108f, TEX_SIZE.toFloat(), 122f, p)
        p.color = 0xFFF5F2E8.toInt()
        canvas.drawCircle(128f, 56f, 44f, p)
        p.style = Paint.Style.STROKE
        p.strokeWidth = 6f
        p.color = 0xFF282420.toInt()
        canvas.drawCircle(128f, 56f, 44f, p)
        p.strokeWidth = 3f
        for (h in 0 until 12) {
            val a = h * (PI.toFloat() / 6f)
            canvas.drawLine(128f + cos(a) * 32f, 56f + sin(a) * 32f, 128f + cos(a) * 39f, 56f + sin(a) * 39f, p)
        }
        p.strokeWidth = 4f
        canvas.drawLine(128f, 56f, 128f, 28f, p)
        canvas.drawLine(128f, 56f, 148f, 64f, p)
    }

    private fun drawTrussSpaceframeSteel(canvas: Canvas, rng: DeterministicRng) {
        val p = Paint(Paint.ANTI_ALIAS_FLAG)
        p.color = 0xFF56626E.toInt()
        canvas.drawRect(0f, 0f, TEX_SIZE.toFloat(), TEX_SIZE.toFloat(), p)
        // Crisp steel lattice X-bracing & riveted plate nodes
        p.color = 0xFF8C9AA6.toInt()
        p.strokeWidth = 10f
        for (k in 0 until 4) {
            val x0 = k * 64f
            canvas.drawLine(x0, 0f, x0 + 64f, 256f, p)
            canvas.drawLine(x0 + 64f, 0f, x0, 256f, p)
            canvas.drawLine(x0, 0f, x0, 256f, p)
        }
        canvas.drawLine(0f, 12f, 256f, 12f, p)
        canvas.drawLine(0f, 244f, 256f, 244f, p)
        p.color = Color.argb(65, 110, 56, 30)
        for (i in 0 until 16) {
            canvas.drawCircle(rng.range(0f, 256f), rng.range(0f, 256f), rng.range(5f, 16f), p)
        }
    }

    private fun drawBusStandBlueCorrugated(canvas: Canvas, rng: DeterministicRng) {
        val p = Paint(Paint.ANTI_ALIAS_FLAG)
        // Classic Sakthan Bus Stand weathered Kerala deep cobalt/cerulean corrugated GI roof sheet
        p.color = 0xFF1F4E88.toInt()
        canvas.drawRect(0f, 0f, TEX_SIZE.toFloat(), TEX_SIZE.toFloat(), p)
        var x = 0f
        while (x < TEX_SIZE) {
            p.color = Color.argb(38, 120, 178, 242)
            canvas.drawRect(x, 0f, x + 8f, TEX_SIZE.toFloat(), p)
            p.color = Color.argb(46, 14, 34, 62)
            canvas.drawRect(x + 8f, 0f, x + 16f, TEX_SIZE.toFloat(), p)
            x += 16f
        }
        // Subtle sun fade + monsoon rust spots along overlaps
        for (i in 0 until 26) {
            p.color = Color.argb(rng.nextInt(45) + 20, 126, 62, 32)
            canvas.drawCircle(rng.range(0f, 256f), rng.range(0f, 256f), rng.range(6f, 20f), p)
        }
    }

    private fun drawColonialCreamStuccoPortico(canvas: Canvas, rng: DeterministicRng) {
        val p = Paint(Paint.ANTI_ALIAS_FLAG)
        // Thrissur Central Railway Station heritage cream-buff colonial lime stucco with arched bays & terracotta sill
        p.shader = LinearGradient(0f, 0f, 0f, TEX_SIZE.toFloat(), 0xFFEDE2C4.toInt(), 0xFFD9C99E.toInt(), Shader.TileMode.CLAMP)
        canvas.drawRect(0f, 0f, TEX_SIZE.toFloat(), TEX_SIZE.toFloat(), p)
        p.shader = null
        // Moulded cornice & terracotta lower dado
        p.color = 0xFFF7F1E0.toInt()
        canvas.drawRect(0f, 0f, TEX_SIZE.toFloat(), 24f, p)
        p.color = 0xFFA64A32.toInt()
        canvas.drawRect(0f, 212f, TEX_SIZE.toFloat(), TEX_SIZE.toFloat(), p)
        // Twin colonial arched windows with teak wood louvers
        for (cx in floatArrayOf(68f, 188f)) {
            p.color = 0xFFF5EFE0.toInt()
            canvas.drawRoundRect(RectF(cx - 38f, 44f, cx + 38f, 188f), 36f, 36f, p)
            p.color = 0xFF422816.toInt()
            canvas.drawRoundRect(RectF(cx - 28f, 54f, cx + 28f, 182f), 28f, 28f, p)
            p.color = 0xFF6B4226.toInt()
            p.strokeWidth = 3f
            var ly = 72f
            while (ly < 178f) {
                canvas.drawLine(cx - 24f, ly, cx + 24f, ly, p)
                ly += 10f
            }
        }
        for (i in 0 until 24) {
            p.color = Color.argb(26, 48, 44, 34)
            canvas.drawLine(rng.range(0f, 256f), 0f, rng.range(0f, 256f), rng.range(60f, 200f), p)
        }
    }

    private fun drawRailwayPlatformGraniteTactile(canvas: Canvas, rng: DeterministicRng) {
        val p = Paint(Paint.ANTI_ALIAS_FLAG)
        // Dressed concrete/granite station platform slabs with crisp yellow safety tactile edge band
        p.color = 0xFF8C8A84.toInt()
        canvas.drawRect(0f, 0f, TEX_SIZE.toFloat(), TEX_SIZE.toFloat(), p)
        p.color = 0xFFD9AD26.toInt()
        canvas.drawRect(0f, 0f, TEX_SIZE.toFloat(), 36f, p)
        p.color = 0xFFAA8418.toInt()
        for (x in 0 until 256 step 16) {
            for (y in 4 until 32 step 10) {
                canvas.drawCircle(x + 8f, y.toFloat(), 2.6f, p)
            }
        }
        p.color = Color.argb(65, 42, 42, 40)
        p.strokeWidth = 2f
        for (x in 0 until 256 step 64) canvas.drawLine(x.toFloat(), 36f, x.toFloat(), 256f, p)
        for (y in 36 until 256 step 56) canvas.drawLine(0f, y.toFloat(), 256f, y.toFloat(), p)
        for (i in 0 until 40) {
            p.color = Color.argb(22, 40, 38, 34)
            canvas.drawCircle(rng.range(0f, 256f), rng.range(36f, 256f), rng.range(6f, 18f), p)
        }
    }

    private fun drawRailwayOheGalvanisedSteel(canvas: Canvas, rng: DeterministicRng) {
        val p = Paint(Paint.ANTI_ALIAS_FLAG)
        p.color = 0xFF7C8894.toInt()
        canvas.drawRect(0f, 0f, TEX_SIZE.toFloat(), TEX_SIZE.toFloat(), p)
        // Galvanized lattice I-beam & porcelain OHE insulator ribbing
        p.color = 0xFFA2AEBA.toInt()
        p.strokeWidth = 8f
        for (y in 0 until 256 step 42) {
            canvas.drawLine(18f, y.toFloat(), 238f, y + 42f, p)
            canvas.drawLine(238f, y.toFloat(), 18f, y + 42f, p)
        }
        p.color = 0xFF56606A.toInt()
        canvas.drawRect(0f, 0f, 22f, 256f, p)
        canvas.drawRect(234f, 0f, 256f, 256f, p)
        for (i in 0 until 14) {
            p.color = Color.argb(35, 92, 54, 30)
            canvas.drawCircle(rng.range(0f, 256f), rng.range(0f, 256f), rng.range(4f, 12f), p)
        }
    }

    private fun drawRailwayTrainWap7(canvas: Canvas, rng: DeterministicRng) {
        val p = Paint(Paint.ANTI_ALIAS_FLAG)
        // Indian Railways WAP-7 electric locomotive off-white + crimson belt + twin windscreens + louvers
        p.color = 0xFFEAECE8.toInt()
        canvas.drawRect(0f, 0f, TEX_SIZE.toFloat(), TEX_SIZE.toFloat(), p)
        p.color = 0xFFB81E1E.toInt()
        canvas.drawRect(0f, 134f, TEX_SIZE.toFloat(), 184f, p)
        p.color = 0xFF3A4048.toInt()
        canvas.drawRect(0f, 220f, TEX_SIZE.toFloat(), 256f, p)
        p.color = 0xFF282E36.toInt()
        canvas.drawRect(22f, 34f, 112f, 114f, p)
        canvas.drawRect(144f, 34f, 234f, 114f, p)
        p.color = 0xFF8C9AA6.toInt()
        p.strokeWidth = 3f
        for (ly in 46..106 step 12) {
            canvas.drawLine(30f, ly.toFloat(), 104f, ly.toFloat(), p)
            canvas.drawLine(152f, ly.toFloat(), 226f, ly.toFloat(), p)
        }
        p.color = Color.argb(28, 32, 34, 30)
        for (i in 0 until 20) canvas.drawLine(rng.range(0f, 256f), 0f, rng.range(0f, 256f), 256f, p)
    }

    private fun drawRailwayTrainIcfCoach(canvas: Canvas, rng: DeterministicRng) {
        val p = Paint(Paint.ANTI_ALIAS_FLAG)
        // Classic Indian Railways ICF royal blue passenger coach with cream window band & barred windows
        p.color = 0xFF184C8C.toInt()
        canvas.drawRect(0f, 0f, TEX_SIZE.toFloat(), TEX_SIZE.toFloat(), p)
        p.color = 0xFFD9E6F2.toInt()
        canvas.drawRect(0f, 52f, TEX_SIZE.toFloat(), 164f, p)
        p.color = 0xFF0E2F5A.toInt()
        canvas.drawRect(0f, 212f, TEX_SIZE.toFloat(), 256f, p)
        for (wx in floatArrayOf(18f, 78f, 138f, 198f)) {
            p.color = 0xFF182430.toInt()
            canvas.drawRoundRect(RectF(wx, 68f, wx + 42f, 148f), 5f, 5f, p)
            p.color = 0xFFA2B6C8.toInt()
            p.strokeWidth = 2.5f
            canvas.drawLine(wx + 2f, 94f, wx + 40f, 94f, p)
            canvas.drawLine(wx + 2f, 114f, wx + 40f, 114f, p)
            canvas.drawLine(wx + 2f, 132f, wx + 40f, 132f, p)
        }
        p.color = Color.argb(30, 32, 34, 30)
        for (i in 0 until 20) canvas.drawLine(rng.range(0f, 256f), 0f, rng.range(0f, 256f), 256f, p)
    }

    private fun drawTempleGraniteVilakkumadam(canvas: Canvas, rng: DeterministicRng) {
        val p = Paint(Paint.ANTI_ALIAS_FLAG)
        // Carved Kerala dark granite sanctuary wall with rows of golden brass oil lamp niches
        p.color = 0xFF3E3B36.toInt()
        canvas.drawRect(0f, 0f, TEX_SIZE.toFloat(), TEX_SIZE.toFloat(), p)
        p.color = 0xFF56514A.toInt()
        for (y in 0 until 256 step 32) canvas.drawRect(0f, y.toFloat(), 256f, y + 4f, p)
        // Grid of glowing brass Vilakkumadam oil lamps
        for (row in 0 until 4) {
            val ly = 36f + row * 56f
            for (col in 0 until 6) {
                val lx = 24f + col * 42f
                p.color = 0xFF8C621E.toInt()
                canvas.drawCircle(lx, ly, 7f, p)
                p.color = 0xFFFFC842.toInt()
                canvas.drawCircle(lx, ly - 2f, 3.6f, p)
            }
        }
        for (i in 0 until 20) {
            p.color = Color.argb(35, 22, 24, 18)
            canvas.drawCircle(rng.range(0f, 256f), rng.range(0f, 256f), rng.range(4f, 14f), p)
        }
    }

    private fun drawTempleGoldenCopperKalasam(canvas: Canvas, rng: DeterministicRng) {
        val p = Paint(Paint.ANTI_ALIAS_FLAG)
        // Rich burnished temple gold/brass leaf & ribbed copper bands for Vatta Sreekovil, Kodimaram & Gopuram finials
        p.shader = LinearGradient(0f, 0f, TEX_SIZE.toFloat(), 0f, 0xFFC28E28.toInt(), 0xFFF5CA4E.toInt(), Shader.TileMode.MIRROR)
        canvas.drawRect(0f, 0f, TEX_SIZE.toFloat(), TEX_SIZE.toFloat(), p)
        p.shader = null
        p.color = Color.argb(95, 118, 72, 14)
        for (y in 0 until 256 step 28) {
            canvas.drawRect(0f, y.toFloat(), 256f, y + 5f, p)
        }
        for (i in 0 until 14) {
            p.color = Color.argb(35, 255, 245, 180)
            canvas.drawCircle(rng.range(0f, 256f), rng.range(0f, 256f), rng.range(4f, 12f), p)
        }
    }

    private fun drawBollardStainlessYellow(canvas: Canvas, rng: DeterministicRng) {
        val p = Paint(Paint.ANTI_ALIAS_FLAG)
        // Brushed steel pedestrian bollard with vivid safety yellow + black reflective collar bands
        p.shader = LinearGradient(0f, 0f, TEX_SIZE.toFloat(), 0f, 0xFF909AA2.toInt(), 0xFFD8E0E8.toInt(), Shader.TileMode.MIRROR)
        canvas.drawRect(0f, 0f, TEX_SIZE.toFloat(), TEX_SIZE.toFloat(), p)
        p.shader = null
        p.color = 0xFFF2C21A.toInt()
        canvas.drawRect(0f, 36f, TEX_SIZE.toFloat(), 88f, p)
        p.color = 0xFF1E2226.toInt()
        canvas.drawRect(0f, 88f, TEX_SIZE.toFloat(), 110f, p)
        p.color = Color.argb(24, 48, 52, 56)
        for (i in 0 until 16) canvas.drawCircle(rng.range(0f, 256f), rng.range(120f, 256f), rng.range(4f, 12f), p)
    }

    private fun drawKuthiranGraniteRockCut(canvas: Canvas, rng: DeterministicRng) {
        val p = Paint(Paint.ANTI_ALIAS_FLAG)
        // Fractured Western Ghats charnockite granite rock cutting with drill-blast striations & moss ledges
        p.shader = LinearGradient(0f, 0f, 0f, TEX_SIZE.toFloat(), 0xFF3E464F.toInt(), 0xFF282E34.toInt(), Shader.TileMode.CLAMP)
        canvas.drawRect(0f, 0f, TEX_SIZE.toFloat(), TEX_SIZE.toFloat(), p)
        p.shader = null

        // Angular fractured granite strata blocks
        for (i in 0 until 54) {
            val rx = rng.range(-10f, 240f)
            val ry = rng.range(-10f, 240f)
            val rw = rng.range(24f, 68f)
            val rh = rng.range(16f, 46f)
            val shade = rng.range(46f, 92f).toInt()
            p.color = Color.argb(145, shade, shade + 4, shade + 8)
            canvas.drawRect(rx, ry, rx + rw, ry + rh, p)
            p.color = Color.argb(115, 18, 22, 26)
            p.strokeWidth = 2.2f
            canvas.drawLine(rx, ry + rh, rx + rw, ry + rh - rng.range(-4f, 4f), p)
        }
        // Vertical blast drill scars & dark monsoon water seepage streaks
        for (i in 0 until 26) {
            val sx = rng.range(6f, 250f)
            p.color = Color.argb(72, 16, 20, 22)
            p.strokeWidth = rng.range(1.5f, 4.5f)
            canvas.drawLine(sx, rng.range(0f, 90f), sx + rng.range(-4f, 4f), rng.range(160f, 256f), p)
        }
        // Clinging Western Ghats moss & fern patches on rock ledges
        for (i in 0 until 32) {
            val mx = rng.range(0f, 256f)
            val my = rng.range(0f, 220f)
            p.color = Color.argb(118, 56 + rng.nextInt(26), 102 + rng.nextInt(38), 34 + rng.nextInt(18))
            canvas.drawOval(RectF(mx - 18f, my - 5f, mx + 18f, my + 7f), p)
        }
    }

    private fun drawKuthiranLateriteSlope(canvas: Canvas, rng: DeterministicRng) {
        val p = Paint(Paint.ANTI_ALIAS_FLAG)
        // Rich Kerala red-ochre laterite earth cut bank with ironstone pockets & tropical root seams
        p.shader = LinearGradient(0f, 0f, 0f, TEX_SIZE.toFloat(), 0xFFB86335.toInt(), 0xFF7D3B1A.toInt(), Shader.TileMode.CLAMP)
        canvas.drawRect(0f, 0f, TEX_SIZE.toFloat(), TEX_SIZE.toFloat(), p)
        p.shader = null

        for (i in 0 until 64) {
            val lx = rng.range(0f, 256f)
            val ly = rng.range(0f, 256f)
            val rw = rng.range(14f, 46f)
            val rh = rng.range(6f, 20f)
            p.color = if (i % 3 == 0) {
                Color.argb(125, 198, 114, 62)
            } else {
                Color.argb(120, 108, 48, 22)
            }
            canvas.drawOval(RectF(lx - rw * 0.5f, ly - rh * 0.5f, lx + rw * 0.5f, ly + rh * 0.5f), p)
        }
        // Rain-wash vertical erosion rills
        for (i in 0 until 24) {
            val ex = rng.range(4f, 252f)
            p.color = Color.argb(75, 68, 28, 12)
            p.strokeWidth = rng.range(1.4f, 3.6f)
            canvas.drawLine(ex, 0f, ex + rng.range(-6f, 6f), 256f, p)
        }
        // Top grass & mossy overhang along upper bank edge
        p.color = 0xFF3A6E26.toInt()
        canvas.drawRect(0f, 0f, TEX_SIZE.toFloat(), 28f, p)
        for (i in 0 until 28) {
            val gx = rng.range(0f, 256f)
            p.color = Color.argb(150, 48 + rng.nextInt(28), 96 + rng.nextInt(38), 30)
            canvas.drawCircle(gx, rng.range(18f, 44f), rng.range(6f, 16f), p)
        }
    }

    private fun drawKuthiranStoneRetainingWall(canvas: Canvas, rng: DeterministicRng) {
        val p = Paint(Paint.ANTI_ALIAS_FLAG)
        // Coursed dressed granite masonry retaining wall with weep-holes & monsoon algae streaks
        p.color = 0xFF5A5D5E.toInt()
        canvas.drawRect(0f, 0f, TEX_SIZE.toFloat(), TEX_SIZE.toFloat(), p)

        val rowH = 32
        for (row in 0 until 8) {
            val y0 = row * rowH
            val offset = if (row % 2 == 0) 0 else 28
            var x = -offset
            while (x < 256) {
                val w = 44 + rng.nextInt(24)
                val v = 92 + rng.nextInt(44)
                p.color = Color.rgb(v, v + 2, v - 2)
                canvas.drawRect(x + 2f, y0 + 2f, (x + w - 2).toFloat(), (y0 + rowH - 2).toFloat(), p)
                p.color = Color.argb(70, 32, 34, 32)
                canvas.drawLine(x + 2f, (y0 + rowH - 3).toFloat(), (x + w - 2).toFloat(), (y0 + rowH - 3).toFloat(), p)
                x += w
            }
        }
        // Concrete coping band at top
        p.color = 0xFF9EA4A8.toInt()
        canvas.drawRect(0f, 0f, 256f, 18f, p)
        // Circular PVC drainage weep-holes with dark vertical damp drip beneath each
        for (wx in floatArrayOf(56f, 128f, 200f)) {
            for (wy in floatArrayOf(112f, 196f)) {
                p.color = Color.argb(95, 24, 34, 22)
                canvas.drawRect(wx - 7f, wy, wx + 7f, 256f, p)
                p.color = 0xFF1A1E20.toInt()
                canvas.drawCircle(wx, wy, 6.5f, p)
            }
        }
    }

    private fun drawNh544TollAdminBlueAcp(canvas: Canvas, rng: DeterministicRng) {
        val p = Paint(Paint.ANTI_ALIAS_FLAG)
        // GIPL / NHAI Paliyekkara Toll Admin complex: silver-white stucco + royal blue ACP fascia & recessed tinted glass
        p.color = 0xFFD9DEE4.toInt()
        canvas.drawRect(0f, 0f, 256f, 256f, p)
        // Royal blue ACP parapet & floor spandrel bands
        p.color = 0xFF0B4E9A.toInt()
        canvas.drawRect(0f, 0f, 256f, 44f, p)
        canvas.drawRect(0f, 124f, 256f, 150f, p)
        // Crisp orange NHAI highway accent stripe
        p.color = 0xFFE06418.toInt()
        canvas.drawRect(0f, 44f, 256f, 52f, p)
        // Recessed tinted strip windows with aluminium mullions
        for (bandY in floatArrayOf(60f, 162f)) {
            p.color = 0xFF1B344E.toInt()
            canvas.drawRect(14f, bandY, 242f, bandY + 54f, p)
            p.color = 0xFF3E658C.toInt()
            canvas.drawRect(18f, bandY + 4f, 238f, bandY + 20f, p)
            p.color = 0xFFB8C4D0.toInt()
            p.strokeWidth = 3.5f
            for (mx in 14..242 step 38) {
                canvas.drawLine(mx.toFloat(), bandY, mx.toFloat(), bandY + 54f, p)
            }
        }
        // Subtle tropical rain weathering
        for (i in 0 until 18) {
            p.color = Color.argb(28, 36, 42, 48)
            canvas.drawLine(rng.range(0f, 256f), 0f, rng.range(0f, 256f), 256f, p)
        }
    }

    private fun drawNh544HighwayHotelStucco(canvas: Canvas, rng: DeterministicRng) {
        val p = Paint(Paint.ANTI_ALIAS_FLAG)
        // Warm Kerala highway family restaurant facade: faded sandstone-cream plaster, terracotta arch trim & tiled eave
        p.shader = LinearGradient(0f, 0f, 0f, 256f, 0xFFD4C19E.toInt(), 0xFFB49D78.toInt(), Shader.TileMode.CLAMP)
        canvas.drawRect(0f, 0f, 256f, 256f, p)
        p.shader = null
        // Terracotta fascia band
        p.color = 0xFF9C3E24.toInt()
        canvas.drawRect(0f, 0f, 256f, 34f, p)
        p.color = 0xFF7A2D18.toInt()
        canvas.drawRect(0f, 212f, 256f, 256f, p)
        // Arched dining hall windows with warm backlit interior glow
        for (wx in floatArrayOf(22f, 102f, 182f)) {
            p.color = 0xFF6B3E22.toInt()
            canvas.drawRoundRect(RectF(wx - 4f, 56f, wx + 56f, 190f), 26f, 26f, p)
            p.color = 0xFF3E3426.toInt()
            canvas.drawRoundRect(RectF(wx + 2f, 64f, wx + 50f, 184f), 22f, 22f, p)
            p.color = Color.argb(120, 238, 198, 122)
            canvas.drawRect(wx + 8f, 92f, wx + 44f, 174f, p)
        }
        // Monsoon streaks
        for (i in 0 until 24) {
            p.color = Color.argb(34, 48, 38, 28)
            canvas.drawLine(rng.range(0f, 256f), 30f, rng.range(0f, 256f), 256f, p)
        }
    }

    private fun drawNh544ShowroomGlassFacade(canvas: Canvas, rng: DeterministicRng) {
        val p = Paint(Paint.ANTI_ALIAS_FLAG)
        // NH 544 commercial showroom: concrete piers + recessed dark display windows + warm showroom interior hints
        p.color = 0xFFC8C5BC.toInt()
        canvas.drawRect(0f, 0f, 256f, 256f, p)
        // Deep metallic spandrel & lintel bands
        p.color = 0xFF323C48.toInt()
        canvas.drawRect(0f, 0f, 256f, 36f, p)
        canvas.drawRect(0f, 128f, 256f, 152f, p)
        // Showroom glazed display bays separated by structural concrete columns
        for (bandY in floatArrayOf(42f, 158f)) {
            val h = if (bandY < 100f) 78f else 88f
            for (bx in floatArrayOf(12f, 96f, 180f)) {
                p.color = 0xFF1F3242.toInt()
                canvas.drawRect(bx, bandY, bx + 66f, bandY + h, p)
                // Warm interior display ceiling glow + subtle sky reflection diagonal
                p.color = Color.argb(75, 225, 200, 150)
                canvas.drawRect(bx + 6f, bandY + 8f, bx + 60f, bandY + 34f, p)
                p.color = Color.argb(55, 165, 205, 235)
                canvas.drawLine(bx + 4f, bandY + h, bx + 58f, bandY + 6f, p.apply { strokeWidth = 10f })
            }
        }
        // Concrete column weathering
        for (i in 0 until 20) {
            p.color = Color.argb(32, 34, 36, 32)
            canvas.drawLine(rng.range(0f, 256f), 0f, rng.range(0f, 256f), 256f, p.apply { strokeWidth = 2f })
        }
    }

    private fun drawRiverStoneRevetment(canvas: Canvas, rng: DeterministicRng) {
        val p = Paint(Paint.ANTI_ALIAS_FLAG)
        // Riverbank riprap & hand-packed granite boulder revetment with dark HFL waterline moss band
        p.color = 0xFF4B4F4B.toInt()
        canvas.drawRect(0f, 0f, 256f, 256f, p)
        for (i in 0 until 78) {
            val bx = rng.range(0f, 256f)
            val by = rng.range(0f, 256f)
            val rx = rng.range(12f, 28f)
            val ry = rng.range(9f, 20f)
            val lum = if (by > 155f) 56 + rng.nextInt(32) else 96 + rng.nextInt(46)
            p.color = Color.rgb(lum, lum + (if (by > 155f) 8 else 2), lum - 4)
            canvas.drawOval(RectF(bx - rx, by - ry, bx + rx, by + ry), p)
            p.style = Paint.Style.STROKE
            p.strokeWidth = 2f
            p.color = Color.argb(120, 24, 28, 24)
            canvas.drawOval(RectF(bx - rx, by - ry, bx + rx, by + ry), p)
            p.style = Paint.Style.FILL
        }
        // Wet HFL monsoon algae tint across lower bank
        p.shader = LinearGradient(0f, 140f, 0f, 256f, Color.argb(0, 28, 56, 26), Color.argb(165, 24, 48, 22), Shader.TileMode.CLAMP)
        canvas.drawRect(0f, 140f, 256f, 256f, p)
        p.shader = null
    }

    private fun drawLorryTruckCargoBody(canvas: Canvas, rng: DeterministicRng) {
        val p = Paint(Paint.ANTI_ALIAS_FLAG)
        // Classic South Indian / Kerala wooden-body national-permit highway lorry cargo deck
        p.color = 0xFFB85C1C.toInt()
        canvas.drawRect(0f, 0f, 256f, 256f, p)
        // Green & yellow decorative side striping & timber plank joints
        p.color = 0xFF166238.toInt()
        canvas.drawRect(0f, 12f, 256f, 52f, p)
        p.color = 0xFFE6B628.toInt()
        canvas.drawRect(0f, 52f, 256f, 68f, p)
        p.color = 0xFF8C1C16.toInt()
        canvas.drawRect(0f, 178f, 256f, 222f, p)
        p.color = 0xFF282C30.toInt()
        canvas.drawRect(0f, 222f, 256f, 256f, p)
        // Vertical wooden stake ribs & rope lashing hooks
        p.color = 0xFF5A2A10.toInt()
        for (sx in 0..256 step 32) {
            canvas.drawRect(sx.toFloat(), 68f, sx + 5f, 178f, p)
        }
        // Road dust along lower mudguard edge
        p.shader = LinearGradient(0f, 180f, 0f, 256f, Color.argb(0, 128, 92, 62), Color.argb(120, 128, 92, 62), Shader.TileMode.CLAMP)
        canvas.drawRect(0f, 180f, 256f, 256f, p)
        p.shader = null
        for (i in 0 until 16) {
            p.color = Color.argb(35, 32, 24, 18)
            canvas.drawCircle(rng.range(0f, 256f), rng.range(70f, 240f), rng.range(3f, 9f), p)
        }
    }

    private fun drawKolePaddyFlooded(canvas: Canvas, rng: DeterministicRng) {
        val p = Paint(Paint.ANTI_ALIAS_FLAG)
        // Flooded Stage-1 Kole paddy water mirroring Kerala sky over dark submerged silt
        p.shader = LinearGradient(0f, 0f, 256f, 256f, 0xFF476D78.toInt(), 0xFF33524C.toInt(), Shader.TileMode.CLAMP)
        canvas.drawRect(0f, 0f, 256f, 256f, p)
        p.shader = null
        // Subtle water ripple shimmer streaks
        for (i in 0 until 44) {
            val y = rng.range(4f, 252f)
            val x = rng.range(0f, 210f)
            p.color = if (i % 2 == 0) Color.argb(56, 178, 212, 224) else Color.argb(52, 42, 62, 54)
            p.strokeWidth = rng.range(1.2f, 3.0f)
            canvas.drawLine(x, y, x + rng.range(18f, 62f), y + rng.range(-2f, 2f), p)
        }
        // Sparse newly transplanted green paddy seedling tufts in neat agricultural rows
        for (row in 14..244 step 26) {
            for (col in 12..244 step 24) {
                val jx = col + rng.range(-3f, 3f)
                val jy = row + rng.range(-3f, 3f)
                p.color = Color.argb(175, 86 + rng.nextInt(32), 146 + rng.nextInt(36), 44)
                canvas.drawCircle(jx, jy, rng.range(2.2f, 4.4f), p)
            }
        }
    }

    private fun drawKolePaddySproutGreen(canvas: Canvas, rng: DeterministicRng) {
        val p = Paint(Paint.ANTI_ALIAS_FLAG)
        // Stage-2 vivid sprouting lime-green Kole paddy with wet dark soil furrows visible beneath
        p.color = 0xFF3F6822.toInt()
        canvas.drawRect(0f, 0f, 256f, 256f, p)
        for (row in 0..256 step 10) {
            p.color = Color.argb(95, 58, 48, 32)
            canvas.drawRect(0f, row.toFloat(), 256f, row + 2.5f, p)
        }
        for (i in 0 until 320) {
            val x = rng.range(0f, 256f)
            val y = rng.range(0f, 256f)
            p.color = Color.argb(190, 108 + rng.nextInt(44), 162 + rng.nextInt(42), 38 + rng.nextInt(22))
            p.strokeWidth = rng.range(1.4f, 2.8f)
            canvas.drawLine(x, y, x + rng.range(-5f, 5f), y - rng.range(6f, 14f), p)
        }
    }

    private fun drawKolePaddyLushEmerald(canvas: Canvas, rng: DeterministicRng) {
        val p = Paint(Paint.ANTI_ALIAS_FLAG)
        // Stage-3 dense emerald-green mid-growth Kole paddy canopy with organic wind-swept patches
        p.shader = LinearGradient(0f, 0f, 256f, 256f, 0xFF285F24.toInt(), 0xFF3E7E2A.toInt(), Shader.TileMode.CLAMP)
        canvas.drawRect(0f, 0f, 256f, 256f, p)
        p.shader = null
        for (i in 0 until 65) {
            p.color = if (i % 2 == 0) Color.argb(72, 24, 68, 22) else Color.argb(66, 98, 152, 46)
            canvas.drawOval(
                RectF(
                    rng.range(-10f, 230f), rng.range(-10f, 230f),
                    rng.range(30f, 266f), rng.range(30f, 266f)
                ),
                p
            )
        }
        for (i in 0 until 260) {
            val x = rng.range(0f, 256f)
            val y = rng.range(0f, 256f)
            p.color = Color.argb(150, 52 + rng.nextInt(48), 118 + rng.nextInt(54), 32 + rng.nextInt(20))
            p.strokeWidth = rng.range(1.2f, 2.4f)
            canvas.drawLine(x, y, x + rng.range(4f, 10f), y - rng.range(5f, 11f), p)
        }
    }

    private fun drawKolePaddyGoldenHarvest(canvas: Canvas, rng: DeterministicRng) {
        val p = Paint(Paint.ANTI_ALIAS_FLAG)
        // Stage-4 harvest-ready golden-amber Kole paddy with warm straw stalks & olive base
        p.shader = LinearGradient(0f, 0f, 256f, 256f, 0xFFA6862C.toInt(), 0xFFC8A63C.toInt(), Shader.TileMode.CLAMP)
        canvas.drawRect(0f, 0f, 256f, 256f, p)
        p.shader = null
        for (i in 0 until 64) {
            p.color = if (i % 3 == 0) Color.argb(70, 128, 104, 34) else Color.argb(75, 218, 186, 76)
            canvas.drawCircle(rng.range(0f, 256f), rng.range(0f, 256f), rng.range(10f, 28f), p)
        }
        for (i in 0 until 290) {
            val x = rng.range(0f, 256f)
            val y = rng.range(0f, 256f)
            p.color = Color.argb(165, 198 + rng.nextInt(42), 162 + rng.nextInt(44), 52 + rng.nextInt(26))
            p.strokeWidth = rng.range(1.2f, 2.4f)
            canvas.drawLine(x, y, x + rng.range(-6f, 7f), y - rng.range(6f, 13f), p)
        }
    }

    private fun drawKoleMudBundReeds(canvas: Canvas, rng: DeterministicRng) {
        val p = Paint(Paint.ANTI_ALIAS_FLAG)
        // Compacted dark laterite-clay Kole earthen bund (varambu) topped with wild sedge & grass tufts
        p.shader = LinearGradient(0f, 0f, 0f, 256f, 0xFF5D4A34.toInt(), 0xFF3E3022.toInt(), Shader.TileMode.CLAMP)
        canvas.drawRect(0f, 0f, 256f, 256f, p)
        p.shader = null
        for (i in 0 until 85) {
            val bx = rng.range(0f, 256f)
            val by = rng.range(0f, 256f)
            p.color = if (i % 2 == 0) Color.argb(95, 108, 82, 54) else Color.argb(105, 58, 92, 34)
            canvas.drawOval(RectF(bx - 16f, by - 7f, bx + 16f, by + 7f), p)
        }
        // Footpath crest strip down center of bund
        p.color = Color.argb(110, 128, 102, 72)
        canvas.drawRect(0f, 96f, 256f, 160f, p)
    }

    private fun drawMilmaBoothBlueWhite(canvas: Canvas, rng: DeterministicRng) {
        val p = Paint(Paint.ANTI_ALIAS_FLAG)
        // Classic Kerala Milma dairy booth: bright white tiled walls, cobalt-blue fascia & refrigerated service window
        p.color = 0xFFEAEFF4.toInt()
        canvas.drawRect(0f, 0f, 256f, 256f, p)
        // Iconic royal blue top fascia & base skirting
        p.color = 0xFF0A5CA8.toInt()
        canvas.drawRect(0f, 0f, 256f, 52f, p)
        canvas.drawRect(0f, 198f, 256f, 256f, p)
        // Bright yellow dairy accent band
        p.color = 0xFFF2C92E.toInt()
        canvas.drawRect(0f, 52f, 256f, 64f, p)
        // Open serving counter window with blue-red milk crates visible inside
        p.color = 0xFF1F384C.toInt()
        canvas.drawRect(36f, 76f, 220f, 178f, p)
        p.color = 0xFFDCE6EE.toInt()
        canvas.drawRect(44f, 146f, 212f, 174f, p)
        // Stacked milk crates & glass ice-cream freezer top
        p.color = 0xFF1478C8.toInt()
        canvas.drawRect(54f, 118f, 106f, 148f, p)
        p.color = 0xFFD6322A.toInt()
        canvas.drawRect(114f, 122f, 162f, 148f, p)
        p.color = 0xFFF4F6F8.toInt()
        canvas.drawRect(168f, 116f, 206f, 148f, p)
        // Subtle street weathering
        for (i in 0 until 18) {
            p.color = Color.argb(26, 42, 48, 52)
            canvas.drawLine(rng.range(0f, 256f), 170f, rng.range(0f, 256f), 256f, p)
        }
    }

    private fun drawRailwayYardBallastTrack(canvas: Canvas, rng: DeterministicRng) {
        val p = Paint(Paint.ANTI_ALIAS_FLAG)
        // Crushed granite ballast gravel bed with PSC concrete sleepers & twin weathered steel rails
        p.color = 0xFF6B6964.toInt()
        canvas.drawRect(0f, 0f, 256f, 256f, p)
        for (i in 0 until 420) {
            val v = 76 + rng.nextInt(64)
            p.color = Color.rgb(v, v - 2, v - 5)
            val rx = rng.range(0f, 256f)
            val ry = rng.range(0f, 256f)
            canvas.drawRect(rx, ry, rx + rng.range(3f, 8f), ry + rng.range(3f, 7f), p)
        }
        // Prestressed concrete sleepers across track width
        for (sy in 8..248 step 26) {
            p.color = 0xFFA6A39B.toInt()
            canvas.drawRect(22f, sy.toFloat(), 234f, sy + 11f, p)
            p.color = 0xFF5A5650.toInt()
            canvas.drawRect(22f, sy + 9f, 234f, sy + 12f, p)
        }
        // Twin broad-gauge steel rails with rust shoulders & shiny running head
        for (rx in floatArrayOf(68f, 188f)) {
            p.color = 0xFF5C3A24.toInt()
            canvas.drawRect(rx - 8f, 0f, rx + 8f, 256f, p)
            p.color = 0xFFC2C6CA.toInt()
            canvas.drawRect(rx - 3.5f, 0f, rx + 3.5f, 256f, p)
        }
    }

    private fun drawRailwayQuartersOchreVeranda(canvas: Canvas, rng: DeterministicRng) {
        val p = Paint(Paint.ANTI_ALIAS_FLAG)
        // Southern Railway colonial staff quarters: warm yellow-ochre plaster, red-brick dado plinth & louvered windows
        p.shader = LinearGradient(0f, 0f, 0f, 256f, 0xFFD9B262.toInt(), 0xFFC49A48.toInt(), Shader.TileMode.CLAMP)
        canvas.drawRect(0f, 0f, 256f, 256f, p)
        p.shader = null
        // Classic Indian Railways maroon-red lower dado plinth band
        p.color = 0xFF7D2E22.toInt()
        canvas.drawRect(0f, 184f, 256f, 256f, p)
        p.color = 0xFFECE6D6.toInt()
        canvas.drawRect(0f, 176f, 256f, 184f, p)
        canvas.drawRect(0f, 0f, 256f, 22f, p)
        // Twin dark-green colonial wooden louvered shutters with white trim
        for (wx in floatArrayOf(28f, 146f)) {
            p.color = 0xFFEDE8DA.toInt()
            canvas.drawRect(wx - 6f, 44f, wx + 88f, 152f, p)
            p.color = 0xFF234D34.toInt()
            canvas.drawRect(wx, 50f, wx + 82f, 146f, p)
            p.color = 0xFF163322.toInt()
            for (ly in 58..142 step 10) {
                canvas.drawRect(wx + 4f, ly.toFloat(), wx + 78f, ly + 3f, p)
            }
        }
        // Monsoon streaks
        for (i in 0 until 24) {
            p.color = Color.argb(34, 44, 36, 26)
            canvas.drawLine(rng.range(0f, 256f), 20f, rng.range(0f, 256f), 256f, p)
        }
    }

    private fun drawCoastalFishMarketTiles(canvas: Canvas, rng: DeterministicRng) {
        val p = Paint(Paint.ANTI_ALIAS_FLAG)
        // Coastal Chavakkad/Triprayar fish market wall: turquoise-white washed concrete, glazed ceramic splashback & blue ice boxes
        p.color = 0xFFD4E0E2.toInt()
        canvas.drawRect(0f, 0f, 256f, 256f, p)
        // Ventilated concrete jali upper band
        p.color = 0xFF1C6B7C.toInt()
        canvas.drawRect(0f, 0f, 256f, 48f, p)
        p.color = 0xFF0E3944.toInt()
        for (jx in 14..236 step 28) {
            canvas.drawRect(jx.toFloat(), 12f, jx + 16f, 36f, p)
        }
        // Ceramic tiled lower counter & blue insulated coastal fish ice-boxes
        p.color = 0xFF9AC6CE.toInt()
        canvas.drawRect(0f, 136f, 256f, 256f, p)
        p.color = 0xFF5D8A94.toInt()
        for (gy in 136..256 step 24) canvas.drawLine(0f, gy.toFloat(), 256f, gy.toFloat(), p)
        for (gx in 0..256 step 24) canvas.drawLine(gx.toFloat(), 136f, gx.toFloat(), 256f, p)
        // Bright cobalt insulated fish crates lined along stall front
        for (bx in floatArrayOf(18f, 96f, 174f)) {
            p.color = 0xFF1268B8.toInt()
            canvas.drawRect(bx, 162f, bx + 64f, 232f, p)
            p.color = 0xFFEAF2F8.toInt()
            canvas.drawRect(bx - 2f, 156f, bx + 66f, 168f, p)
        }
        // Coastal salt-air grime
        for (i in 0 until 26) {
            p.color = Color.argb(30, 38, 46, 48)
            canvas.drawLine(rng.range(0f, 256f), 44f, rng.range(0f, 256f), 256f, p)
        }
    }

    private fun drawGuruvayurTempleLampWall(canvas: Canvas, rng: DeterministicRng) {
        val p = Paint(Paint.ANTI_ALIAS_FLAG)
        // Guruvayur East Nada whitewashed chuttumathil wall with gleaming brass chuttuvilakku oil-lamp lattice & red laterite base
        p.color = 0xFFEDE6D4.toInt()
        canvas.drawRect(0f, 0f, 256f, 256f, p)
        // Red-terracotta Kerala temple cornice & plinth bands
        p.color = 0xFF8C2A18.toInt()
        canvas.drawRect(0f, 0f, 256f, 32f, p)
        canvas.drawRect(0f, 206f, 256f, 256f, p)
        // Dark carved teakwood chuttuvilakku frame with glowing golden brass lamps in 5 tiers!
        p.color = 0xFF3A2010.toInt()
        canvas.drawRect(14f, 44f, 242f, 194f, p)
        for (row in 0 until 5) {
            val ly = 58f + row * 28f
            p.color = 0xFFC29024.toInt()
            canvas.drawRect(20f, ly, 236f, ly + 5f, p)
            for (col in 0 until 10) {
                val lx = 28f + col * 21f
                p.color = 0xFFF2C642.toInt()
                canvas.drawCircle(lx, ly - 3f, 4.2f, p)
                p.color = 0xFFFFF0A8.toInt()
                canvas.drawCircle(lx, ly - 7f, 2.2f, p)
            }
        }
        for (i in 0 until 18) {
            p.color = Color.argb(26, 62, 44, 28)
            canvas.drawCircle(rng.range(0f, 256f), rng.range(0f, 256f), rng.range(4f, 14f), p)
        }
    }

    private fun drawTerminalApronConcrete(canvas: Canvas, rng: DeterministicRng, isBaySurface: Boolean) {
        val p = Paint(Paint.ANTI_ALIAS_FLAG)
        val base = if (isBaySurface) 0xFF56595C.toInt() else 0xFF7B7A74.toInt()
        p.color = base
        canvas.drawRect(0f, 0f, 256f, 256f, p)

        // Concrete aggregate & tyre wear variation
        for (i in 0 until 320) {
            val v = (if (isBaySurface) 70 else 104) + rng.nextInt(38)
            p.color = Color.argb(46, v, v, v - 3)
            canvas.drawCircle(rng.range(0f, 256f), rng.range(0f, 256f), rng.range(2f, 11f), p)
        }

        // Expansion joints (2x2 concrete slabs)
        p.color = 0xFF3E3E3B.toInt()
        p.strokeWidth = 2.6f
        canvas.drawLine(0f, 128f, 256f, 128f, p)
        canvas.drawLine(128f, 0f, 128f, 256f, p)
        p.strokeWidth = 1.4f
        canvas.drawRect(1f, 1f, 255f, 255f, p)

        if (isBaySurface) {
            // Subtle twin bus wheel track darkening and center diesel/oil drip patch
            p.color = Color.argb(58, 22, 22, 20)
            canvas.drawRect(36f, 0f, 76f, 256f, p)
            canvas.drawRect(180f, 0f, 220f, 256f, p)
            for (k in 0 until 14) {
                p.color = Color.argb(42, 18, 17, 15)
                canvas.drawOval(
                    RectF(rng.range(92f, 148f), rng.range(44f, 210f), rng.range(120f, 172f), rng.range(64f, 232f)),
                    p
                )
            }
        }
    }

    private fun drawTerminalDrainSlab(canvas: Canvas, rng: DeterministicRng) {
        val p = Paint(Paint.ANTI_ALIAS_FLAG)
        p.color = 0xFF6B6A64.toInt()
        canvas.drawRect(0f, 0f, 256f, 256f, p)
        for (i in 0 until 90) {
            val v = 86 + rng.nextInt(30)
            p.color = Color.argb(40, v, v, v - 2)
            canvas.drawCircle(rng.range(0f, 256f), rng.range(0f, 256f), rng.range(3f, 8f), p)
        }
        // Kerb border lips + precast stormwater grate slots
        p.color = 0xFF474642.toInt()
        canvas.drawRect(0f, 0f, 256f, 16f, p)
        canvas.drawRect(0f, 240f, 256f, 256f, p)
        p.color = 0xFF1A1B1C.toInt()
        for (col in 0 until 4) {
            val x0 = 16f + col * 60f
            for (row in 0 until 3) {
                val y0 = 36f + row * 68f
                canvas.drawRoundRect(RectF(x0, y0, x0 + 44f, y0 + 42f), 4f, 4f, p)
            }
        }
    }

    private fun drawTerminalRoadPaint(canvas: Canvas, rng: DeterministicRng) {
        val p = Paint(Paint.ANTI_ALIAS_FLAG)
        p.color = 0xFFF2EDE0.toInt()
        canvas.drawRect(0f, 0f, 256f, 256f, p)
        for (i in 0 until 120) {
            p.color = if (rng.chance(0.55f)) Color.argb(28, 120, 118, 112) else Color.argb(30, 255, 253, 245)
            canvas.drawCircle(rng.range(0f, 256f), rng.range(0f, 256f), rng.range(3f, 14f), p)
        }
    }

    private fun drawTerminalBayNumbersAndArrow(canvas: Canvas, rng: DeterministicRng) {
        drawTerminalApronConcrete(canvas, rng, isBaySurface = true)
        val p = Paint(Paint.ANTI_ALIAS_FLAG)
        val cellW = 64f
        val cellH = 64f
        // Stencil 4x4 grid cells for Bays 1..10 matching TerminalProceduralFallbackBuilder UVs
        for (b in 0 until 10) {
            val col = b % 4
            val row = b / 4
            val cx = (col + 0.5f) * cellW
            val cy = (row + 0.5f) * cellH
            p.style = Paint.Style.STROKE
            p.strokeWidth = 2.6f
            p.color = 0xFFE8B422.toInt()
            canvas.drawRoundRect(RectF(col * cellW + 5f, row * cellH + 5f, (col + 1) * cellW - 5f, (row + 1) * cellH - 5f), 6f, 6f, p)

            p.style = Paint.Style.FILL
            p.color = 0xFFF5F3EA.toInt()
            p.textAlign = Paint.Align.CENTER
            p.isFakeBoldText = true
            p.textSize = if (b >= 9) 34f else 40f
            val fm = p.fontMetrics
            val textY = cy - (fm.ascent + fm.descent) * 0.5f
            canvas.drawText("${b + 1}", cx, textY, p)
        }

        // One-way lane arrow at U=[0.515..0.735], V=[0.620..0.985] (pixels x=[132..188], y=[159..252])
        val acx = 160f
        p.style = Paint.Style.FILL
        p.color = 0xFFF2EFE5.toInt()
        val arrowPath = android.graphics.Path().apply {
            moveTo(acx, 166f)
            lineTo(acx + 22f, 200f)
            lineTo(acx + 9f, 200f)
            lineTo(acx + 9f, 246f)
            lineTo(acx - 9f, 246f)
            lineTo(acx - 9f, 200f)
            lineTo(acx - 22f, 200f)
            close()
        }
        canvas.drawPath(arrowPath, p)
    }
}
