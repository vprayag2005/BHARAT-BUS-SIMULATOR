package com.bharatbussim.game.scenery.signs

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Shader
import android.graphics.Typeface
import android.opengl.GLES30
import androidx.core.content.res.ResourcesCompat
import com.bharatbussim.game.R
import com.bharatbussim.game.scenery.DeterministicRng
import com.bharatbussim.game.scenery.FastAssetReader
import com.bharatbussim.game.scenery.SceneryAtlasGroup
import com.bharatbussim.game.scenery.SceneryCompressedTexHelper
import com.bharatbussim.game.scenery.SceneryMatFlags
import com.bharatbussim.game.scenery.SceneryMeshBuilder
import com.bharatbussim.game.scenery.SceneryModelAsset
import com.bharatbussim.game.scenery.StartupBinaryCache
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executors
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin

/**
 * Layer indices inside the dedicated 1024x512 Malayalam + English Signage Texture Array.
 * Every sign is authentic Kerala commercial/civic signage with zero blank boards, zero gibberish, and zero real brand logos.
 */
internal object SignAtlasLayers {
    // 18 Core Kerala Shopfront Fascia Boards (0..17)
    const val SHOP_TEXTILES = 0
    const val SHOP_JEWELLERY = 1
    const val SHOP_SUPERMARKET = 2
    const val SHOP_BAKERY = 3
    const val SHOP_TEA_CHAYAKADA = 4
    const val SHOP_HOTEL_MEALS = 5
    const val SHOP_TOURIST_LODGE = 6
    const val SHOP_PHARMACY = 7
    const val SHOP_MOBILE_RECHARGE = 8
    const val SHOP_COOP_BANK_ATM = 9
    const val SHOP_HARDWARE_PAINTS = 10
    const val SHOP_BOOKSTALL_STATIONERY = 11
    const val SHOP_FISH_MEAT = 12
    const val SHOP_KERALA_LOTTERY = 13
    const val SHOP_CINEMA_MARQUEE = 14
    const val SHOP_FLOWER_COCONUT = 15
    const val SHOP_AYURVEDA = 16
    const val SHOP_AUTO_TYRE = 17

    // 4 Malayalam Cinema Poster Hoardings & Wall Paint Ads (18..21)
    const val POSTER_CINEMA_ACTION = 18
    const val POSTER_CINEMA_DRAMA = 19
    const val WALL_AD_CEMENT_TILES = 20
    const val WALL_AD_JEWEL_SAREE = 21

    // 4 Hanging Flex / Cloth Festival & Civic Banners (22..25)
    const val BANNER_POORAM_FESTIVAL = 22
    const val BANNER_ONAM_OFFER = 23
    const val BANNER_CIVIC_RALLY = 24
    const val BANNER_TEMPLE_UTSAVA = 25

    // 6 KSRTC / Private Bus Boards & Kerala PWD Direction / Place Boards (26..31)
    const val BUS_BOARD_KSRTC_THRISSUR = 26
    const val BUS_BOARD_PRIVATE_GVR = 27
    const val DIR_BOARD_THRISSUR_ROUND = 28
    const val DIR_BOARD_SHORANUR_WKY = 29
    const val DIR_BOARD_GURUVAYUR_TPR = 30
    const val DIR_BOARD_NH544_PALAKKAD = 31

    // 16 Town-Distinct Commercial, Rural & Specialty Shop Fascias (32..47)
    const val SHOP_SWARAJ_GOLD_HERITAGE = 32
    const val SHOP_SAKTHAN_WHOLESALE = 33
    const val SHOP_MANNUTHY_NURSERY = 34
    const val SHOP_KUTHIRAN_HIGHWAY_DHABA = 35
    const val SHOP_OLLUR_TIMBER_SAW = 36
    const val SHOP_KODAKARA_FARM_FERT = 37
    const val SHOP_CHALAKUDY_FURNITURE = 38
    const val SHOP_WKY_HILL_SPICES = 39
    const val SHOP_SHORANUR_RAIL_PARCEL = 40
    const val SHOP_GURUVAYUR_PRASADAM = 41
    const val SHOP_TRIPRAYAR_HANDLOOM = 42
    const val SHOP_CHAVAKKAD_SEAFOOD = 43
    const val SHOP_CHETTUVA_BOAT_TACKLE = 44
    const val SHOP_MILMA_BOOTH = 45
    const val SHOP_HOSPITAL_CLINIC = 46
    const val SHOP_PETROL_BUNK_GENERIC = 47

    // 4 Additional Wall Paint Ads, School & Parcel Agencies (48..51)
    const val WALL_AD_KERALA_COIR = 48
    const val WALL_AD_AYURVEDA_OIL = 49
    const val SIGN_GOVT_HIGH_SCHOOL = 50
    const val SIGN_BUS_PARCEL_CARGO = 51

    // 12 Town Welcome & Local PWD Direction Boards (52..63)
    const val DIR_SWARAJ_ROUND = 52
    const val DIR_SAKTHAN_STAND = 53
    const val DIR_MANNUTHY_JN = 54
    const val DIR_KUTHIRAN_GHAT = 55
    const val DIR_OLLUR_TOWN = 56
    const val DIR_PALIYEKKARA_NH = 57
    const val DIR_KODAKARA_JN = 58
    const val DIR_CHALAKUDY_TOWN = 59
    const val DIR_WADAKKANCHERY = 60
    const val DIR_SHORANUR_JN = 61
    const val DIR_GURUVAYUR_NADA = 62
    const val DIR_COASTAL_NH66_CHAVAKKAD = 63

    // 12 Zone 1 Heritage, Bus Terminal, Railway, Manikandanal & Swaraj Hoarding Boards (64..75)
    const val Z1_SIGN_VADAKKUNNATHAN = 64
    const val Z1_SIGN_NEHRU_PARK = 65
    const val Z1_SIGN_PUTHANPALLY = 66
    const val Z1_SIGN_SAKTHAN_MAIN = 67
    const val Z1_SIGN_SAKTHAN_BAYS = 68
    const val Z1_SIGN_VADAKKE_STAND = 69
    const val Z1_SIGN_THRISSUR_CENTRAL = 70
    const val Z1_SIGN_RAIL_PLATFORM = 71
    const val Z1_SIGN_MANIKANDANAL_THATTUKADA = 72
    const val Z1_SIGN_MANIKANDANAL_AUTO = 73
    const val Z1_HOARDING_SWARAJ_SILKS = 74
    const val Z1_HOARDING_SWARAJ_GOLD = 75

    // 16 Zone 2 & Zone 3 Bilingual Landmarks, Tunnel Caution, Toll Plaza, Bus Bay & NH 544 Hoardings (76..91)
    const val Z2_SIGN_MANNUTHY_AGRI_UNIV = 76
    const val Z2_SIGN_MANNUTHY_HOSPITAL = 77
    const val Z2_SIGN_MANNUTHY_TYRES = 78
    const val Z2_SIGN_KUTHIRAN_TUNNEL_CAUTION = 79
    const val Z2_SIGN_KUTHIRAN_FOREST_GHAT = 80
    const val Z2_SIGN_KUTHIRAN_TEA_STALL = 81
    const val Z3_SIGN_OLLUR_CHURCH_TOWN = 82
    const val Z3_SIGN_OLLUR_BAKERY = 83
    const val Z3_SIGN_PALIYEKKARA_TOLL_ADMIN = 84
    const val Z3_SIGN_PALIYEKKARA_LORRY_BAY = 85
    const val Z3_SIGN_PALIYEKKARA_HIGHWAY_HOTEL = 86
    const val Z3_SIGN_KODAKARA_JUNCTION = 87
    const val Z3_SIGN_CHALAKUDY_BUS_BAY = 88
    const val Z3_SIGN_CHALAKUDY_TIMBER_YARD = 89
    const val Z3_SIGN_KURUMALI_CHALAKUDY_RIVER = 90
    const val Z3_HOARDING_NH544_FURNITURE_TILES = 91

    // 18 Zone 4 & Zone 5 Bilingual Signs: Wadakkanchery, Shoranur, Kole Wetlands & NH 66 Coastal (92..109)
    const val Z4_SIGN_WKY_BAKERY_COOLBAR = 92
    const val Z4_SIGN_WKY_THATTUKADA = 93
    const val Z4_SIGN_WKY_MILMA_BOOTH = 94
    const val Z4_SIGN_WKY_AUTO_BUS_STOP = 95
    const val Z4_SIGN_SRR_JUNCTION_STATION = 96
    const val Z4_SIGN_SRR_RAIL_QUARTERS_YARD = 97
    const val Z4_SIGN_SRR_JUNCTION_LODGE = 98
    const val Z4_SIGN_KOLE_WETLANDS_ENAMAVU = 99
    const val Z4_SIGN_KOLE_SH75_RAIL_VIADUCT = 100
    const val Z5_SIGN_GVR_EAST_NADA_TEMPLE = 101
    const val Z5_SIGN_GVR_PILGRIM_LODGE = 102
    const val Z5_SIGN_GVR_PRASADAM_FLOWERS = 103
    const val Z5_SIGN_GVR_SILK_GOLD = 104
    const val Z5_SIGN_CVK_FISH_MARKET = 105
    const val Z5_SIGN_CVK_COASTAL_BAZAAR = 106
    const val Z5_SIGN_CHT_HARBOUR_BACKWATERS = 107
    const val Z5_SIGN_TPR_SRIRAMA_GHAT_FISH = 108
    const val Z5_SIGN_KTP_NW3_MOOTHAKUNNAM = 109

    const val MEDIAN_SIGN_KEEP_LEFT = TerminalSignLayers.TOTAL_LAYERS_WITH_TERMINALS
    const val MEDIAN_SIGN_SPEED_80 = TerminalSignLayers.TOTAL_LAYERS_WITH_TERMINALS + 1
    const val MEDIAN_SIGN_UTURN_AHEAD = TerminalSignLayers.TOTAL_LAYERS_WITH_TERMINALS + 2
    const val MEDIAN_SIGN_CHEVRON = TerminalSignLayers.TOTAL_LAYERS_WITH_TERMINALS + 3

    const val GHAT_MALL = MEDIAN_SIGN_CHEVRON + 1
    const val GHAT_COURT = GHAT_MALL + 1
    const val GHAT_TEA = GHAT_COURT + 1
    const val GHAT_VIEW = GHAT_TEA + 1
    const val GHAT_CINEMA = GHAT_VIEW + 1
    const val TOTAL_LAYERS = GHAT_CINEMA + 1
}

internal data class SignMeta(
    val layer: Int,
    val category: String,
    val townHint: String,
    val displayText: String,
    val malayalamDominant: Boolean
)

private data class ShopSignSpec(
    val layer: Int,
    val bgTop: Int,
    val bgBottom: Int,
    val borderCol: Int,
    val accentCol: Int,
    val malayalamLine: String,
    val englishTitle: String,
    val subtitle: String,
    val phone: String,
    val townBadge: String = "THRISSUR • KERALA",
    val malayalamDominant: Boolean = false,
    val textCol: Int = Color.WHITE
)

/**
 * Bakes crisp, weathered bilingual Malayalam + English signage into a 1024x512 GL_TEXTURE_2D_ARRAY
 * using the app's bundled Noto Sans Malayalam & Oswald/Outfit fonts, and builds 3D sign/hoarding/flag models.
 */
internal object KeralaScenerySignBaker {

    private const val TEX_W = 512
    private const val TEX_H = 256
    private const val OUTPUT_W = 1024
    private const val OUTPUT_H = 512
    const val FILE_SIGNS_ETC2 = "baked_signs_etc2.bbstex"
    private const val GL_TEXTURE_MAX_ANISOTROPY_EXT = 0x84FE
    private const val GL_MAX_TEXTURE_MAX_ANISOTROPY_EXT = 0x84FF
    private const val SIGN_PAINT_FLAGS =
        Paint.ANTI_ALIAS_FLAG or Paint.SUBPIXEL_TEXT_FLAG or Paint.LINEAR_TEXT_FLAG

    fun signsAtlasInputHash(): ByteArray =
        FastAssetReader.sha256("BBS_SIGNS_${OUTPUT_W}x${OUTPUT_H}_L${SignAtlasLayers.TOTAL_LAYERS}_V1".toByteArray(Charsets.UTF_8))

    // Signboard 3D Model IDs (rendered with SIGNS_AND_POSTERS texture array)
    fun shopFasciaModelId(layer: Int): String = "sign_fascia_L$layer"
    const val STREET_FASCIA_PREFIX = "sign_fascia_street_L"
    fun streetFasciaModelId(layer: Int): String = "$STREET_FASCIA_PREFIX$layer"
    const val STREET_FASCIA_HEIGHT_M = 0.76f
    fun hangingBannerModelId(layer: Int): String = "sign_banner_L$layer"
    fun freestandingBoardModelId(layer: Int): String = "sign_board_L$layer"
    fun cinemaHoardingModelId(layer: Int): String = "sign_hoarding_L$layer"
    fun wallAdPlateModelId(layer: Int): String = "sign_wallad_L$layer"
    fun busStopBoardModelId(layer: Int): String = "sign_busboard_L$layer"
    const val MODEL_FESTIVE_FLAG_POLE_RED = "sign_flag_pole_red"
    const val MODEL_FESTIVE_FLAG_POLE_BLUE = "sign_flag_pole_blue"
    const val MODEL_FESTIVE_FLAG_POLE_SAFFRON = "sign_flag_pole_saffron"

    private val SHOP_SPECS = listOf(
        ShopSignSpec(SignAtlasLayers.GHAT_MALL, 0xff183344.toInt(), 0xff0b1724.toInt(), 0xffc8a869.toInt(), 0xffffdc9c.toInt(),
            "ഹൈറേഞ്ച് മാൾ", "HIGH RANGE MALL", "FASHION    •    LIFESTYLE    •    DINING", "", "KERALA"),
        ShopSignSpec(SignAtlasLayers.GHAT_COURT, 0xff903826.toInt(), 0xff4b201a.toInt(), 0xffe2b26c.toInt(), 0xffffdc98.toInt(),
            "നാട്ടുരുചി", "NAATTURUCHI  FOOD COURT", "MEALS    •    BAKERY    •    FRESH JUICE", "", "KERALA"),
        ShopSignSpec(SignAtlasLayers.GHAT_TEA, 0xff235344.toInt(), 0xff102d24.toInt(), 0xffceb386.toInt(), 0xfff9dfad.toInt(),
            "മലഞ്ചായ", "HILL TEA HOUSE", "TEA TASTING    •    SPICES", "", "MUNNAR"),
        ShopSignSpec(SignAtlasLayers.GHAT_VIEW, 0xff18554b.toInt(), 0xff17393b.toInt(), 0xff91d9bf.toInt(), 0xffffecbd.toInt(),
            "കാഴ്ചമാടം", "VALLEY VIEW", "VIEWING PAVILION", "", "MUNNAR"),
        ShopSignSpec(SignAtlasLayers.GHAT_CINEMA, 0xff67203c.toInt(), 0xff291734.toInt(), 0xffedc791.toInt(), 0xffffdaa2.toInt(),
            "വർണ്ണം സിനിമാസ്", "VARNAM CINEMAS", "SCREEN  1    •    SCREEN  2", "", "KERALA"),
        ShopSignSpec(
            SignAtlasLayers.SHOP_TEXTILES, 0xFF7B1628.toInt(), 0xFF4D0C18.toInt(), 0xFFE8BE5A.toInt(), 0xFFF5D57C.toInt(),
            "ശ്രീ ലക്ഷ്മി സിൽക്സ് & ടെക്സ്റ്റൈൽസ്", "SREE LAKSHMI SILKS & TEXTILES",
            "KASAVU SAREES • MUNDUS • WEDDING COLLECTION", "Ph: 0487-2421840"
        ),
        ShopSignSpec(
            SignAtlasLayers.SHOP_JEWELLERY, 0xFF21163A.toInt(), 0xFF120A24.toInt(), 0xFFF2C84B.toInt(), 0xFFFFDF73.toInt(),
            "കൈരളി ഗോൾഡ് & ഡയമണ്ട്സ്", "KAIRALI GOLD & DIAMONDS",
            "916 HALLMARK GOLD • TRADITIONAL KERALA ORNAMENTS", "Ph: 0487-2445120"
        ),
        ShopSignSpec(
            SignAtlasLayers.SHOP_SUPERMARKET, 0xFF13693C.toInt(), 0xFF0A4324.toInt(), 0xFFF2C53D.toInt(), 0xFFFFE57F.toInt(),
            "ഹരിത ഫാമിലി സൂപ്പർമാർക്കറ്റ്", "HARITHA SUPERMARKET",
            "GROCERIES • FRESH FRUITS • SPICES • HOME NEEDS", "Mob: 98470-44192"
        ),
        ShopSignSpec(
            SignAtlasLayers.SHOP_BAKERY, 0xFFB83A18.toInt(), 0xFF7D220A.toInt(), 0xFFFFE096.toInt(), 0xFFFFEB99.toInt(),
            "മലബാർ ബേക്കറി & കൂൾബാർ", "MALABAR BAKERY & COOLBAR",
            "BANANA CHIPS • HALWA • PUFFS • FRESH JUICE • CAKES", "Mob: 94471-62038"
        ),
        ShopSignSpec(
            SignAtlasLayers.SHOP_TEA_CHAYAKADA, 0xFF0E5A5E.toInt(), 0xFF08393D.toInt(), 0xFFFFD86E.toInt(), 0xFFFFE58F.toInt(),
            "കൃഷ്ണൻകുട്ടി ചായക്കട", "KRISHNANKUTTY TEA SHOP",
            "HOT CHAYA • PAZHAM PORI • PARIPPU VADA • BONDA", "OPEN 5:30 AM"
        ),
        ShopSignSpec(
            SignAtlasLayers.SHOP_HOTEL_MEALS, 0xFF962A14.toInt(), 0xFF5E1608.toInt(), 0xFFF7D560.toInt(), 0xFFFFE87C.toInt(),
            "ഭാരത് ഹോട്ടൽ & മെസ്സ് • ഊണ് തയ്യാർ", "BHARAT HOTEL • MEALS READY",
            "KERALA SADYA • POROTTA • BIRIYANI • FISH CURRY", "Ph: 0487-2339014"
        ),
        ShopSignSpec(
            SignAtlasLayers.SHOP_TOURIST_LODGE, 0xFF1A436B.toInt(), 0xFF0E2942.toInt(), 0xFF8CC5F2.toInt(), 0xFFF2D272.toInt(),
            "സൂര്യ ടൂറിസ്റ്റ് ഹോം & ലോഡ്ജ്", "SURYA TOURIST HOME & LODGE",
            "A/C & NON A/C ROOMS • 24 HRS CHECK-IN • PARKING", "Ph: 0487-2427711"
        ),
        ShopSignSpec(
            SignAtlasLayers.SHOP_PHARMACY, 0xFF0D7A56.toInt(), 0xFF074F37.toInt(), 0xFFFFFFFF.toInt(), 0xFFFF4D4D.toInt(),
            "ജനത മെഡിക്കൽസ് & ഫാർമസി", "JANATHA MEDICALS & PHARMACY",
            "ALLOPATHY • AYURVEDIC • SURGICALS • 24 HR SERVICE", "Ph: 0487-2428805"
        ),
        ShopSignSpec(
            SignAtlasLayers.SHOP_MOBILE_RECHARGE, 0xFF1E3278.toInt(), 0xFF101C4A.toInt(), 0xFF5EE0FF.toInt(), 0xFFFFD447.toInt(),
            "തൃശ്ശൂർ മൊബൈൽ പോയിന്റ്", "THRISSUR MOBILE & RECHARGE",
            "SMARTPHONES • SERVICE • SIM • DTH • ACCESSORIES", "Mob: 98952-71045"
        ),
        ShopSignSpec(
            SignAtlasLayers.SHOP_COOP_BANK_ATM, 0xFF163D6E.toInt(), 0xFF0B2240.toInt(), 0xFFE8A528.toInt(), 0xFFFFCA54.toInt(),
            "സഹകരണ ബാങ്ക് & എ.ടി.എം", "THRISSUR CO-OP BANK • 24x7 ATM",
            "GOLD LOAN • SAVINGS • DEPOSIT • MONEY TRANSFER", "IFS: KSCB00487"
        ),
        ShopSignSpec(
            SignAtlasLayers.SHOP_HARDWARE_PAINTS, 0xFF424A54.toInt(), 0xFF23282E.toInt(), 0xFFF29C22.toInt(), 0xFFFFBE4D.toInt(),
            "കേരള ഹാർഡ്‌വെയർ & പെയിന്റ്സ്", "KERALA HARDWARE & PAINTS",
            "CEMENT • TMT STEEL • PLUMBING • ELECTRICALS", "Mob: 94470-81290"
        ),
        ShopSignSpec(
            SignAtlasLayers.SHOP_BOOKSTALL_STATIONERY, 0xFF1C6B78.toInt(), 0xFF0E404A.toInt(), 0xFFF5D87B.toInt(), 0xFFFFEA99.toInt(),
            "സാഹിത്യ ബുക്ക് സ്റ്റാൾ & സ്റ്റേഷനറി", "SAHITHYA BOOKSTALL & STATIONERY",
            "TEXTBOOKS • MALAYALAM NOVELS • PHOTOCOPY • DTP", "Ph: 0487-2441622"
        ),
        ShopSignSpec(
            SignAtlasLayers.SHOP_FISH_MEAT, 0xFF135B7A.toInt(), 0xFF0A364A.toInt(), 0xFF8DE0F2.toInt(), 0xFFFFE066.toInt(),
            "ഫ്രഷ് ഫിഷ് & മീറ്റ് സ്റ്റാൾ", "CHAVAKKAD FRESH FISH & MEAT",
            "AYALA • MATHI • KARIMEEN • PRAWN • CHICKEN", "FRESH DAILY 6 AM"
        ),
        ShopSignSpec(
            SignAtlasLayers.SHOP_KERALA_LOTTERY, 0xFFD4920A.toInt(), 0xFF9C5B04.toInt(), 0xFF8C1414.toInt(), 0xFF1C1C1C.toInt(),
            "ഭാഗ്യലക്ഷ്മി ലോട്ടറി ഏജൻസി", "BHAGYALAKSHMI LOTTERY AGENCY",
            "KERALA STATE LOTTERIES • DAILY DRAW • BUMPER", "AGENT NO: R-4872",
            textCol = 0xFF1A1008.toInt()
        ),
        ShopSignSpec(
            SignAtlasLayers.SHOP_CINEMA_MARQUEE, 0xFF8C1420.toInt(), 0xFF450710.toInt(), 0xFFFFD84D.toInt(), 0xFFFFF099.toInt(),
            "രാഗം സിനിമാസ് • എ/സി ഡോൾബി", "RAGAM TALKIES • A/C 4K",
            "MATINEE 2:30 PM • FIRST SHOW 6:15 PM • SECOND 9:30 PM", "BOOKING OPEN"
        ),
        ShopSignSpec(
            SignAtlasLayers.SHOP_FLOWER_COCONUT, 0xFFC25810.toInt(), 0xFF7D3205.toInt(), 0xFFFFE066.toInt(), 0xFFFFF2A6.toInt(),
            "ഗുരുവായൂർ പൂക്കട & തേങ്ങാ സ്റ്റാൾ", "FLOWER GARLANDS & COCONUT STALL",
            "TULASI • JASMINE MALA • NEYYU • POOJA ITEMS", "OPEN 4:00 AM"
        ),
        ShopSignSpec(
            SignAtlasLayers.SHOP_AYURVEDA, 0xFF285C24.toInt(), 0xFF153813.toInt(), 0xFFE5C468.toInt(), 0xFFF7E18C.toInt(),
            "ധന്വന്തരി ആയുർവേദ വൈദ്യശാല", "DHANWANTHARI AYURVEDA",
            "TRADITIONAL KERALA CHIKITSA • ARISHTAM • THAILAM", "Ph: 0487-2381920"
        ),
        ShopSignSpec(
            SignAtlasLayers.SHOP_AUTO_TYRE, 0xFF2E3845.toInt(), 0xFF171D26.toInt(), 0xFFE84C22.toInt(), 0xFFFFC13B.toInt(),
            "സെൻട്രൽ ടയർ & ഓട്ടോ വർക്സ്", "CENTRAL TYRE & AUTO WORKS",
            "PUNCTURE • WHEEL ALIGNMENT • SPARE PARTS • OIL", "Mob: 98461-33094"
        ),
        // 16 Town-Distinct Commercial, Rural & Specialty Shop Fascias (32..47)
        ShopSignSpec(
            SignAtlasLayers.SHOP_SWARAJ_GOLD_HERITAGE, 0xFF3E0F1D.toInt(), 0xFF21060D.toInt(), 0xFFF2C85B.toInt(), 0xFFFFE58F.toInt(),
            "വടക്കുന്നാഥൻ ഗോൾഡ് പാലസ്", "VADAKKUNNATHAN JEWELLERY",
            "916 HALLMARK • SWARAJ ROUND HERITAGE SHOWROOM", "Ph: 0487-2420916",
            townBadge = "SWARAJ ROUND • THRISSUR", malayalamDominant = false
        ),
        ShopSignSpec(
            SignAtlasLayers.SHOP_SAKTHAN_WHOLESALE, 0xFF1A5A28.toInt(), 0xFF0C3616.toInt(), 0xFFFFD147.toInt(), 0xFFFFEB8A.toInt(),
            "ശക്തൻ പച്ചക്കറി & സ്പൈസസ് മാർക്കറ്റ്", "SAKTHAN SPICE & PROVISION",
            "WHOLESALE RICE • CARDAMOM • PEPPER • NENDRAN", "Ph: 0487-2429140",
            townBadge = "SAKTHAN NAGAR • THRISSUR", malayalamDominant = true
        ),
        ShopSignSpec(
            SignAtlasLayers.SHOP_MANNUTHY_NURSERY, 0xFF1B6E3A.toInt(), 0xFF0E4020.toInt(), 0xFF9BE870.toInt(), 0xFFFFEA7F.toInt(),
            "മണ്ണുത്തി അഗ്രി പ്ലാന്റ് നഴ്സറി", "MANNUTHY HORTICULTURE NURSERY",
            "BUDDED MANGO • JACKFRUIT • COCONUT SAPLINGS • POTS", "Mob: 94472-81405",
            townBadge = "MANNUTHY • NH-544", malayalamDominant = true
        ),
        ShopSignSpec(
            SignAtlasLayers.SHOP_KUTHIRAN_HIGHWAY_DHABA, 0xFF7D2E14.toInt(), 0xFF471808.toInt(), 0xFFFFC857.toInt(), 0xFFFFE680.toInt(),
            "കുതിരാൻ ചുരം തട്ടുകട & ചായക്കട", "KUTHIRAN GHAT TEA & THATTUKADA",
            "HOT CHAYA • PAZHAM PORI • POROTTA • HIGHWAY STOP", "OPEN 24 HRS",
            townBadge = "KUTHIRAN GHAT • NH-544", malayalamDominant = true
        ),
        ShopSignSpec(
            SignAtlasLayers.SHOP_OLLUR_TIMBER_SAW, 0xFF54341A.toInt(), 0xFF321E0C.toInt(), 0xFFE8B064.toInt(), 0xFFFFD88E.toInt(),
            "ഒല്ലൂർ തേക്ക് & ടിമ്പർ ഇൻഡസ്ട്രീസ്", "OLLUR TEAK & TIMBER TRADERS",
            "SEASONED TEAK • JACKWOOD • ROOF TILES • PLYWOOD", "Ph: 0487-2354410",
            townBadge = "OLLUR • THRISSUR", malayalamDominant = true
        ),
        ShopSignSpec(
            SignAtlasLayers.SHOP_KODAKARA_FARM_FERT, 0xFF285824.toInt(), 0xFF153412.toInt(), 0xFFF2C838.toInt(), 0xFFFFE985.toInt(),
            "കൊടകര കർഷക സ്റ്റോഴ്സ് & വളം", "KODAKARA AGRO & RUBBER TRADERS",
            "RUBBER SHEETS • FERTILIZERS • FARM TOOLS • SEEDS", "Ph: 0480-2722190",
            townBadge = "KODAKARA • NH-544", malayalamDominant = true
        ),
        ShopSignSpec(
            SignAtlasLayers.SHOP_CHALAKUDY_FURNITURE, 0xFF482438.toInt(), 0xFF28121E.toInt(), 0xFFF2B85E.toInt(), 0xFFFFDF96.toInt(),
            "ചാലക്കുടി തേക്ക് ഫർണിച്ചർ & സിൽക്സ്", "CHALAKUDY WOOD & TEXTILE ARCADE",
            "HANDCRAFTED ROSEWOOD • BRIDAL SAREES • SHOWROOM", "Ph: 0480-2704422",
            townBadge = "CHALAKUDY TOWN • NH-544", malayalamDominant = false
        ),
        ShopSignSpec(
            SignAtlasLayers.SHOP_WKY_HILL_SPICES, 0xFF6B3E16.toInt(), 0xFF3E2209.toInt(), 0xFFE8CA66.toInt(), 0xFFFFEC99.toInt(),
            "വടക്കാഞ്ചേരി മലഞ്ചരക്ക് മാർക്കറ്റ്", "WADAKKANCHERY HILL PRODUCE",
            "PEPPER • GINGER • NUTMEG • ARECANUT TRADERS", "Ph: 04884-232815",
            townBadge = "WADAKKANCHERY • SH-22", malayalamDominant = true
        ),
        ShopSignSpec(
            SignAtlasLayers.SHOP_SHORANUR_RAIL_PARCEL, 0xFF183D64.toInt(), 0xFF0C223B.toInt(), 0xFFFFC842.toInt(), 0xFFFFE585.toInt(),
            "ഷൊർണ്ണൂർ റെയിൽവേ ബുക്കിംഗ് & ടീ", "SHORANUR JN PARCEL & TEA",
            "LUGGAGE CLOAK • TICKET COUNTER • REFRESHMENTS", "Ph: 0466-2221590",
            townBadge = "SHORANUR JN • PALAKKAD", malayalamDominant = false
        ),
        ShopSignSpec(
            SignAtlasLayers.SHOP_GURUVAYUR_PRASADAM, 0xFFB84C0E.toInt(), 0xFF702804.toInt(), 0xFFFFDF66.toInt(), 0xFFFFF2A6.toInt(),
            "ശ്രീകൃഷ്ണ ഭജൻ & കസവ് എംപോറിയം", "GURUVAYUR DEVOTIONAL & KASAVU",
            "TULASI MALA • NILAVILAKKU • SET MUNDU • PRASADAM", "Ph: 0487-2556312",
            townBadge = "EAST NADA • GURUVAYUR", malayalamDominant = true
        ),
        ShopSignSpec(
            SignAtlasLayers.SHOP_TRIPRAYAR_HANDLOOM, 0xFF1E5466.toInt(), 0xFF0E323E.toInt(), 0xFFF2D272.toInt(), 0xFFFFEB99.toInt(),
            "തൃപ്രയാർ നെയ്ത്ത് കൈത്തറി & വസ്ത്രാലയം", "TRIPRAYAR HANDLOOM & SILKS",
            "WEAVERS CO-OP • COTTON DHOTI • KUTHAMPULLY SAREES", "Ph: 0487-2391108",
            townBadge = "TRIPRAYAR • NH-66", malayalamDominant = true
        ),
        ShopSignSpec(
            SignAtlasLayers.SHOP_CHAVAKKAD_SEAFOOD, 0xFF0E4A6E.toInt(), 0xFF072A40.toInt(), 0xFF7CE8FF.toInt(), 0xFFFFE066.toInt(),
            "ചാവക്കാട് കടൽ മീൻ & ഐസ് പ്ലാന്റ്", "CHAVAKKAD COASTAL FISH MARKET",
            "KING FISH • PRAWN • KARIMEEN • MUSSELS • DAILY CATCH", "Ph: 0487-2501480",
            townBadge = "CHAVAKKAD • COASTAL NH-66", malayalamDominant = true
        ),
        ShopSignSpec(
            SignAtlasLayers.SHOP_CHETTUVA_BOAT_TACKLE, 0xFF164C5E.toInt(), 0xFF0B2B36.toInt(), 0xFFF29C22.toInt(), 0xFFFFD86E.toInt(),
            "ചേറ്റുവ കായൽ ബോട്ട് & ഫിഷിംഗ് സ്റ്റോർ", "CHETTUVA HARBOUR MARINE STORES",
            "OUTBOARD SERVICE • NYLON NETS • ROPES • ICE", "Mob: 98462-11904",
            townBadge = "CHETTUVA HARBOUR • NATTIKA", malayalamDominant = false
        ),
        ShopSignSpec(
            SignAtlasLayers.SHOP_MILMA_BOOTH, 0xFF1858A8.toInt(), 0xFF0D356B.toInt(), 0xFFFFFFFF.toInt(), 0xFFFFD842.toInt(),
            "മിൽമ ബൂത്ത് • പാൽ, തൈര് & ഐസ്ക്രീം", "MILMA CO-OP DAIRY BOOTH",
            "FRESH MILK • CURD • PANEER • GHEE • COLD DRINKS", "6 AM - 9 PM",
            townBadge = "KERALA DAIRY CO-OP", malayalamDominant = true
        ),
        ShopSignSpec(
            SignAtlasLayers.SHOP_HOSPITAL_CLINIC, 0xFF106A78.toInt(), 0xFF08424D.toInt(), 0xFFFFFFFF.toInt(), 0xFFFF5959.toInt(),
            "കരുണ മൾട്ടി സ്പെഷ്യാലിറ്റി ക്ലിനിക്", "KARUNA MEDICAL CLINIC & LAB",
            "CASUALTY • X-RAY • BLOOD LAB • 24 HR PHARMACY", "Ph: 0487-2429900",
            townBadge = "24x7 MEDICAL CARE", malayalamDominant = false
        ),
        ShopSignSpec(
            SignAtlasLayers.SHOP_PETROL_BUNK_GENERIC, 0xFF143C70.toInt(), 0xFF0B2344.toInt(), 0xFFE85622.toInt(), 0xFFFFD247.toInt(),
            "കേരള ഫ്യുവൽ സ്റ്റേഷൻ • ഡീസൽ & പെട്രോൾ", "HIGHWAY FUEL & SERVICE STATION",
            "DIESEL • PETROL • FREE AIR • COOL DRINKING WATER", "OPEN 24 HRS",
            townBadge = "HIGHWAY FUEL BAY", malayalamDominant = false
        )
    )

    val SIGN_CATALOG: Map<Int, SignMeta> by lazy {
        val m = LinkedHashMap<Int, SignMeta>(SignAtlasLayers.TOTAL_LAYERS)
        for (s in SHOP_SPECS) {
            m[s.layer] = SignMeta(
                layer = s.layer,
                category = "SHOP",
                townHint = s.townBadge,
                displayText = "${s.malayalamLine} | ${s.englishTitle}",
                malayalamDominant = s.malayalamDominant
            )
        }
        m[SignAtlasLayers.POSTER_CINEMA_ACTION] = SignMeta(SignAtlasLayers.POSTER_CINEMA_ACTION, "POSTER", "THRISSUR", "തൃശ്ശൂർ പൂരം സിംഹം | POORAM SIMHAM", true)
        m[SignAtlasLayers.POSTER_CINEMA_DRAMA] = SignMeta(SignAtlasLayers.POSTER_CINEMA_DRAMA, "POSTER", "COASTAL", "കായൽക്കരയിലെ മഴ | KAYAL MAZHA", true)
        m[SignAtlasLayers.WALL_AD_CEMENT_TILES] = SignMeta(SignAtlasLayers.WALL_AD_CEMENT_TILES, "WALL_AD", "GENERAL", "കേരള സ്ട്രോങ്ങ് സിമന്റ് & ഓട് | MALABAR ROOF TILES", true)
        m[SignAtlasLayers.WALL_AD_JEWEL_SAREE] = SignMeta(SignAtlasLayers.WALL_AD_JEWEL_SAREE, "WALL_AD", "SWARAJ", "തൃശ്ശൂർ കൈത്തറി & കസവ് മേള | HANDLOOM KASAVU", true)
        m[SignAtlasLayers.BANNER_POORAM_FESTIVAL] = SignMeta(SignAtlasLayers.BANNER_POORAM_FESTIVAL, "BANNER", "SWARAJ", "തൃശ്ശൂർ പൂരം മഹോത്സവം | THRISSUR POORAM", true)
        m[SignAtlasLayers.BANNER_ONAM_OFFER] = SignMeta(SignAtlasLayers.BANNER_ONAM_OFFER, "BANNER", "GENERAL", "ഓണം ബമ്പർ വിൽപ്പന | ONAM MEGA SALE", false)
        m[SignAtlasLayers.BANNER_CIVIC_RALLY] = SignMeta(SignAtlasLayers.BANNER_CIVIC_RALLY, "BANNER", "SAKTHAN", "പൊതുജന സമ്മേളനം | CULTURAL CONVENTION", true)
        m[SignAtlasLayers.BANNER_TEMPLE_UTSAVA] = SignMeta(SignAtlasLayers.BANNER_TEMPLE_UTSAVA, "BANNER", "GURUVAYUR", "ശ്രീ ഗുരുവായൂരപ്പൻ ഉത്സവം | TEMPLE UTSAVAM", true)
        m[SignAtlasLayers.BUS_BOARD_KSRTC_THRISSUR] = SignMeta(SignAtlasLayers.BUS_BOARD_KSRTC_THRISSUR, "BUS_BOARD", "THRISSUR", "കെ.എസ്.ആർ.ടി.സി | KSRTC FAST PASSENGER", true)
        m[SignAtlasLayers.BUS_BOARD_PRIVATE_GVR] = SignMeta(SignAtlasLayers.BUS_BOARD_PRIVATE_GVR, "BUS_BOARD", "GURUVAYUR", "പ്രൈവറ്റ് ബസ് സ്റ്റോപ്പ് | PRIVATE LIMITED STOP", false)
        m[SignAtlasLayers.DIR_BOARD_THRISSUR_ROUND] = SignMeta(SignAtlasLayers.DIR_BOARD_THRISSUR_ROUND, "PWD_DIR", "SWARAJ", "സ്വരാജ് റൗണ്ട് | SWARAJ ROUND 2 KM", false)
        m[SignAtlasLayers.DIR_BOARD_SHORANUR_WKY] = SignMeta(SignAtlasLayers.DIR_BOARD_SHORANUR_WKY, "PWD_DIR", "SHORANUR", "വടക്കാഞ്ചേരി ഷൊർണ്ണൂർ | SHORANUR JN", false)
        m[SignAtlasLayers.DIR_BOARD_GURUVAYUR_TPR] = SignMeta(SignAtlasLayers.DIR_BOARD_GURUVAYUR_TPR, "PWD_DIR", "GURUVAYUR", "ഗുരുവായൂർ തൃപ്രയാർ | GURUVAYUR TEMPLE", false)
        m[SignAtlasLayers.DIR_BOARD_NH544_PALAKKAD] = SignMeta(SignAtlasLayers.DIR_BOARD_NH544_PALAKKAD, "PWD_DIR", "MANNUTHY", "മണ്ണുത്തി കുതിരാൻ | MANNUTHY PALAKKAD", false)
        m[SignAtlasLayers.WALL_AD_KERALA_COIR] = SignMeta(SignAtlasLayers.WALL_AD_KERALA_COIR, "WALL_AD", "COASTAL", "കേരശ്രീ കയർ & തെങ്ങുൽപ്പന്നങ്ങൾ | KERALA COIR MATS", true)
        m[SignAtlasLayers.WALL_AD_AYURVEDA_OIL] = SignMeta(SignAtlasLayers.WALL_AD_AYURVEDA_OIL, "WALL_AD", "OLLUR", "കേരള ആയുർവേദ തൈലം | TRADITIONAL HERBAL OIL", true)
        m[SignAtlasLayers.SIGN_GOVT_HIGH_SCHOOL] = SignMeta(SignAtlasLayers.SIGN_GOVT_HIGH_SCHOOL, "CIVIC", "VILLAGE", "ഗവ. ഹയർ സെക്കന്ററി സ്കൂൾ | GOVT HIGH SCHOOL", true)
        m[SignAtlasLayers.SIGN_BUS_PARCEL_CARGO] = SignMeta(SignAtlasLayers.SIGN_BUS_PARCEL_CARGO, "SHOP", "SAKTHAN", "തൃശ്ശൂർ പാർസൽ & കാർഗോ | PARCEL SERVICE", false)
        m[SignAtlasLayers.DIR_SWARAJ_ROUND] = SignMeta(SignAtlasLayers.DIR_SWARAJ_ROUND, "PWD_DIR", "SWARAJ", "സ്വരാജ് റൗണ്ട് തൃശ്ശൂർ | SWARAJ ROUND CORE", false)
        m[SignAtlasLayers.DIR_SAKTHAN_STAND] = SignMeta(SignAtlasLayers.DIR_SAKTHAN_STAND, "PWD_DIR", "SAKTHAN", "ശക്തൻ തമ്പുരാൻ ബസ് ടെർമിനൽ | SAKTHAN STAND", false)
        m[SignAtlasLayers.DIR_MANNUTHY_JN] = SignMeta(SignAtlasLayers.DIR_MANNUTHY_JN, "PWD_DIR", "MANNUTHY", "മണ്ണുത്തി ജംഗ്ഷൻ | MANNUTHY BYPASS", false)
        m[SignAtlasLayers.DIR_KUTHIRAN_GHAT] = SignMeta(SignAtlasLayers.DIR_KUTHIRAN_GHAT, "PWD_DIR", "KUTHIRAN", "കുതിരാൻ ചുരം | KUTHIRAN TWIN TUNNELS", true)
        m[SignAtlasLayers.DIR_OLLUR_TOWN] = SignMeta(SignAtlasLayers.DIR_OLLUR_TOWN, "PWD_DIR", "OLLUR", "ഒല്ലൂർ ടൗൺ | OLLUR MAR THOMA", true)
        m[SignAtlasLayers.DIR_PALIYEKKARA_NH] = SignMeta(SignAtlasLayers.DIR_PALIYEKKARA_NH, "PWD_DIR", "PALIYEKKARA", "പാലിയേക്കര ടോൾ | PALIYEKKARA NH-544", false)
        m[SignAtlasLayers.DIR_KODAKARA_JN] = SignMeta(SignAtlasLayers.DIR_KODAKARA_JN, "PWD_DIR", "KODAKARA", "കൊടകര ജംഗ്ഷൻ | KODAKARA TOWN", false)
        m[SignAtlasLayers.DIR_CHALAKUDY_TOWN] = SignMeta(SignAtlasLayers.DIR_CHALAKUDY_TOWN, "PWD_DIR", "CHALAKUDY", "ചാലക്കുടി ടൗൺ | CHALAKUDY ATHIRAPPILLY", false)
        m[SignAtlasLayers.DIR_WADAKKANCHERY] = SignMeta(SignAtlasLayers.DIR_WADAKKANCHERY, "PWD_DIR", "WADAKKANCHERY", "വടക്കാഞ്ചേരി | WADAKKANCHERY TOWN", true)
        m[SignAtlasLayers.DIR_SHORANUR_JN] = SignMeta(SignAtlasLayers.DIR_SHORANUR_JN, "PWD_DIR", "SHORANUR", "ഷൊർണ്ണൂർ റെയിൽവേ ജംഗ്ഷൻ | SHORANUR JN", false)
        m[SignAtlasLayers.DIR_GURUVAYUR_NADA] = SignMeta(SignAtlasLayers.DIR_GURUVAYUR_NADA, "PWD_DIR", "GURUVAYUR", "ഗുരുവായൂർ കിഴക്കേ നട | GURUVAYUR EAST NADA", true)
        m[SignAtlasLayers.DIR_COASTAL_NH66_CHAVAKKAD] = SignMeta(SignAtlasLayers.DIR_COASTAL_NH66_CHAVAKKAD, "PWD_DIR", "CHAVAKKAD", "ചാവക്കാട് ചേറ്റുവ | CHAVAKKAD NH-66", false)
        m[SignAtlasLayers.Z1_SIGN_VADAKKUNNATHAN] = SignMeta(SignAtlasLayers.Z1_SIGN_VADAKKUNNATHAN, "LANDMARK", "SWARAJ", "ശ്രീ വടക്കുന്നാഥൻ ക്ഷേത്രം | SREE VADAKKUNNATHAN TEMPLE", true)
        m[SignAtlasLayers.Z1_SIGN_NEHRU_PARK] = SignMeta(SignAtlasLayers.Z1_SIGN_NEHRU_PARK, "CIVIC", "SWARAJ", "നെഹ്റു പാർക്ക് തേക്കിൻകാട് | NEHRU PARK THRISSUR", true)
        m[SignAtlasLayers.Z1_SIGN_PUTHANPALLY] = SignMeta(SignAtlasLayers.Z1_SIGN_PUTHANPALLY, "LANDMARK", "SWARAJ", "പുത്തൻപള്ളി ബസിലിക്ക | OUR LADY OF DOLOURS BASILICA", false)
        m[SignAtlasLayers.Z1_SIGN_SAKTHAN_MAIN] = SignMeta(SignAtlasLayers.Z1_SIGN_SAKTHAN_MAIN, "BUS_BOARD", "SAKTHAN", "ശക്തൻ തമ്പുരാൻ ബസ് സ്റ്റാൻഡ് | SAKTHAN THAMPURAN TERMINAL", true)
        m[SignAtlasLayers.Z1_SIGN_SAKTHAN_BAYS] = SignMeta(SignAtlasLayers.Z1_SIGN_SAKTHAN_BAYS, "BUS_BOARD", "SAKTHAN", "ബേ 1-8 അന്വേഷണം | KOCHI • ERNAKULAM • PALAKKAD BAYS", false)
        m[SignAtlasLayers.Z1_SIGN_VADAKKE_STAND] = SignMeta(SignAtlasLayers.Z1_SIGN_VADAKKE_STAND, "BUS_BOARD", "SWARAJ", "വടക്കേ ബസ് സ്റ്റാൻഡ് | VADAKKE STAND • GURUVAYUR SHORANUR", true)
        m[SignAtlasLayers.Z1_SIGN_THRISSUR_CENTRAL] = SignMeta(SignAtlasLayers.Z1_SIGN_THRISSUR_CENTRAL, "RAIL_BOARD", "SAKTHAN", "തൃശ്ശൂർ സെൻട്രൽ | THRISSUR CENTRAL (TCR)", false)
        m[SignAtlasLayers.Z1_SIGN_RAIL_PLATFORM] = SignMeta(SignAtlasLayers.Z1_SIGN_RAIL_PLATFORM, "RAIL_BOARD", "SAKTHAN", "പ്ലാറ്റ്ഫോം 1 & 2 • എഫ്.ഒ.ബി | PLATFORM 1 & 2 • FOOT OVERBRIDGE", false)
        m[SignAtlasLayers.Z1_SIGN_MANIKANDANAL_THATTUKADA] = SignMeta(SignAtlasLayers.Z1_SIGN_MANIKANDANAL_THATTUKADA, "SHOP", "SWARAJ", "മണികണ്ഠനാൽ തട്ടുകട | MANIKANDANAL NIGHT THATTUKADA", true)
        m[SignAtlasLayers.Z1_SIGN_MANIKANDANAL_AUTO] = SignMeta(SignAtlasLayers.Z1_SIGN_MANIKANDANAL_AUTO, "CIVIC", "SWARAJ", "മണികണ്ഠനാൽ ഓട്ടോ സ്റ്റാൻഡ് | AUTO RICKSHAW STAND", true)
        m[SignAtlasLayers.Z1_HOARDING_SWARAJ_SILKS] = SignMeta(SignAtlasLayers.Z1_HOARDING_SWARAJ_SILKS, "POSTER", "SWARAJ", "തൃശ്ശൂർ കസവ് മേള | SWARAJ ROUND WEDDING SILKS", false)
        m[SignAtlasLayers.Z1_HOARDING_SWARAJ_GOLD] = SignMeta(SignAtlasLayers.Z1_HOARDING_SWARAJ_GOLD, "POSTER", "SWARAJ", "തൃശ്ശൂർ പൈതൃക സ്വർണ്ണാഭരണ മേള | HERITAGE GOLD EMPORIUM", false)
        m[SignAtlasLayers.Z2_SIGN_MANNUTHY_AGRI_UNIV] = SignMeta(SignAtlasLayers.Z2_SIGN_MANNUTHY_AGRI_UNIV, "LANDMARK", "MANNUTHY", "കേരള കാർഷിക സർവകലാശാല | KERALA AGRICULTURAL UNIVERSITY", true)
        m[SignAtlasLayers.Z2_SIGN_MANNUTHY_HOSPITAL] = SignMeta(SignAtlasLayers.Z2_SIGN_MANNUTHY_HOSPITAL, "LANDMARK", "MANNUTHY", "മണ്ണുത്തി മൾട്ടി സ്പെഷ്യാലിറ്റി ഹോസ്പിറ്റൽ | MANNUTHY HOSPITAL", false)
        m[SignAtlasLayers.Z2_SIGN_MANNUTHY_TYRES] = SignMeta(SignAtlasLayers.Z2_SIGN_MANNUTHY_TYRES, "SHOP", "MANNUTHY", "മണ്ണുത്തി ഹൈവേ ടയർ & അലൈൻമെന്റ് | HIGHWAY TYRES", false)
        m[SignAtlasLayers.Z2_SIGN_KUTHIRAN_TUNNEL_CAUTION] = SignMeta(SignAtlasLayers.Z2_SIGN_KUTHIRAN_TUNNEL_CAUTION, "PWD_DIR", "KUTHIRAN", "കുതിരാൻ ഇരട്ട തുരങ്കം | KUTHIRAN TWIN TUNNEL 60 KM/H", true)
        m[SignAtlasLayers.Z2_SIGN_KUTHIRAN_FOREST_GHAT] = SignMeta(SignAtlasLayers.Z2_SIGN_KUTHIRAN_FOREST_GHAT, "PWD_DIR", "KUTHIRAN", "കുതിരാൻ വനമേഖല | KUTHIRAN WILDLIFE FOREST CORRIDOR", true)
        m[SignAtlasLayers.Z2_SIGN_KUTHIRAN_TEA_STALL] = SignMeta(SignAtlasLayers.Z2_SIGN_KUTHIRAN_TEA_STALL, "SHOP", "KUTHIRAN", "കുതിരാൻ മലയോര ചായക്കട | KUTHIRAN HILL TEA STALL", true)
        m[SignAtlasLayers.Z3_SIGN_OLLUR_CHURCH_TOWN] = SignMeta(SignAtlasLayers.Z3_SIGN_OLLUR_CHURCH_TOWN, "LANDMARK", "OLLUR", "ഒല്ലൂർ ടൗൺ & ഫൊറോന പള്ളി | OLLUR CHURCH & ROB", true)
        m[SignAtlasLayers.Z3_SIGN_OLLUR_BAKERY] = SignMeta(SignAtlasLayers.Z3_SIGN_OLLUR_BAKERY, "SHOP", "OLLUR", "ഒല്ലൂർ റോയൽ ബേക്കറി & സ്വീറ്റ്സ് | OLLUR ROYAL BAKERY", true)
        m[SignAtlasLayers.Z3_SIGN_PALIYEKKARA_TOLL_ADMIN] = SignMeta(SignAtlasLayers.Z3_SIGN_PALIYEKKARA_TOLL_ADMIN, "LANDMARK", "PALIYEKKARA", "പാലിയേക്കര ടോൾ പ്ലാസ ഓഫീസ് | PALIYEKKARA TOLL CONTROL", false)
        m[SignAtlasLayers.Z3_SIGN_PALIYEKKARA_LORRY_BAY] = SignMeta(SignAtlasLayers.Z3_SIGN_PALIYEKKARA_LORRY_BAY, "CIVIC", "PALIYEKKARA", "ഹൈവേ ലോറി പാർക്കിംഗ് ബേ | NH 544 LORRY REST BAY", false)
        m[SignAtlasLayers.Z3_SIGN_PALIYEKKARA_HIGHWAY_HOTEL] = SignMeta(SignAtlasLayers.Z3_SIGN_PALIYEKKARA_HIGHWAY_HOTEL, "SHOP", "PALIYEKKARA", "പാലിയേക്കര ഹൈവേ ഫാമിലി റെസ്റ്റോറന്റ് | HIGHWAY RESTAURANT", false)
        m[SignAtlasLayers.Z3_SIGN_KODAKARA_JUNCTION] = SignMeta(SignAtlasLayers.Z3_SIGN_KODAKARA_JUNCTION, "PWD_DIR", "KODAKARA", "കൊടകര ജംഗ്ഷൻ എൻ.എച്ച് 544 | KODAKARA TOWN JUNCTION", true)
        m[SignAtlasLayers.Z3_SIGN_CHALAKUDY_BUS_BAY] = SignMeta(SignAtlasLayers.Z3_SIGN_CHALAKUDY_BUS_BAY, "BUS_BOARD", "CHALAKUDY", "ചാലക്കുടി സൗത്ത് ബസ് ബേ | CHALAKUDY SOUTH BUS BAY", true)
        m[SignAtlasLayers.Z3_SIGN_CHALAKUDY_TIMBER_YARD] = SignMeta(SignAtlasLayers.Z3_SIGN_CHALAKUDY_TIMBER_YARD, "SHOP", "CHALAKUDY", "ചാലക്കുടി തടി ഡിപ്പോ & സോമിൽ | CHALAKUDY TIMBER DEPOT", true)
        m[SignAtlasLayers.Z3_SIGN_KURUMALI_CHALAKUDY_RIVER] = SignMeta(SignAtlasLayers.Z3_SIGN_KURUMALI_CHALAKUDY_RIVER, "PWD_DIR", "CHALAKUDY", "ചാലക്കുടി & കുറുമാലി പുഴ പാലം | RIVER BRIDGE NH 544", true)
        m[SignAtlasLayers.Z3_HOARDING_NH544_FURNITURE_TILES] = SignMeta(SignAtlasLayers.Z3_HOARDING_NH544_FURNITURE_TILES, "POSTER", "CHALAKUDY", "മലബാർ തേക്ക് ഫർണിച്ചർ & ഗ്രാനൈറ്റ് | NH 544 SHOWROOM", false)
        m[SignAtlasLayers.Z4_SIGN_WKY_BAKERY_COOLBAR] = SignMeta(SignAtlasLayers.Z4_SIGN_WKY_BAKERY_COOLBAR, "SHOP", "WADAKKANCHERY", "വടക്കാഞ്ചേരി റോയൽ ബേക്കറി & കൂൾബാർ | WADAKKANCHERY BAKERY", true)
        m[SignAtlasLayers.Z4_SIGN_WKY_THATTUKADA] = SignMeta(SignAtlasLayers.Z4_SIGN_WKY_THATTUKADA, "SHOP", "WADAKKANCHERY", "വടക്കാഞ്ചേരി നാടൻ തട്ടുകട • ദോശ • ചായ | WKY THATTUKADA", true)
        m[SignAtlasLayers.Z4_SIGN_WKY_MILMA_BOOTH] = SignMeta(SignAtlasLayers.Z4_SIGN_WKY_MILMA_BOOTH, "SHOP", "WADAKKANCHERY", "മിൽമ ബൂത്ത് • ശുദ്ധമായ പാൽ & തൈര് | MILMA DAIRY BOOTH", true)
        m[SignAtlasLayers.Z4_SIGN_WKY_AUTO_BUS_STOP] = SignMeta(SignAtlasLayers.Z4_SIGN_WKY_AUTO_BUS_STOP, "BUS_BOARD", "WADAKKANCHERY", "വടക്കാഞ്ചേരി ടൗൺ ബസ് സ്റ്റോപ്പ് & ഓട്ടോ സ്റ്റാൻഡ് | SH 22", true)
        m[SignAtlasLayers.Z4_SIGN_SRR_JUNCTION_STATION] = SignMeta(SignAtlasLayers.Z4_SIGN_SRR_JUNCTION_STATION, "RAIL_BOARD", "SHORANUR", "ഷൊർണ്ണൂർ ജംഗ്ഷൻ റെയിൽവേ സ്റ്റേഷൻ | SHORANUR JN (SRR)", false)
        m[SignAtlasLayers.Z4_SIGN_SRR_RAIL_QUARTERS_YARD] = SignMeta(SignAtlasLayers.Z4_SIGN_SRR_RAIL_QUARTERS_YARD, "LANDMARK", "SHORANUR", "ദക്ഷിണ റെയിൽവേ ക്വാർട്ടേഴ്സ് & യാർഡ് | SOUTHERN RAILWAY YARD", false)
        m[SignAtlasLayers.Z4_SIGN_SRR_JUNCTION_LODGE] = SignMeta(SignAtlasLayers.Z4_SIGN_SRR_JUNCTION_LODGE, "SHOP", "SHORANUR", "നിള ടൂറിസ്റ്റ് ഹോം & ലോഡ്ജ് | NILA JUNCTION LODGE", false)
        m[SignAtlasLayers.Z4_SIGN_KOLE_WETLANDS_ENAMAVU] = SignMeta(SignAtlasLayers.Z4_SIGN_KOLE_WETLANDS_ENAMAVU, "PWD_DIR", "KOLE", "തൃശ്ശൂർ കോൾ നിലങ്ങൾ & ഏനാമാവ് റെഗുലേറ്റർ | KOLE WETLANDS", true)
        m[SignAtlasLayers.Z4_SIGN_KOLE_SH75_RAIL_VIADUCT] = SignMeta(SignAtlasLayers.Z4_SIGN_KOLE_SH75_RAIL_VIADUCT, "PWD_DIR", "SHORANUR", "മുള്ളൂർക്കര • ഭാരതപ്പുഴ റെയിൽവേ മേൽപ്പാലം | RAIL VIADUCT", true)
        m[SignAtlasLayers.Z5_SIGN_GVR_EAST_NADA_TEMPLE] = SignMeta(SignAtlasLayers.Z5_SIGN_GVR_EAST_NADA_TEMPLE, "LANDMARK", "GURUVAYUR", "ശ്രീ ഗുരുവായൂരപ്പൻ ക്ഷേത്രം • കിഴക്കേ നട | GURUVAYUR EAST NADA", true)
        m[SignAtlasLayers.Z5_SIGN_GVR_PILGRIM_LODGE] = SignMeta(SignAtlasLayers.Z5_SIGN_GVR_PILGRIM_LODGE, "SHOP", "GURUVAYUR", "നന്ദനം പിൽഗ്രിം റെസിഡൻസി & ലോഡ്ജ് | GURUVAYUR LODGE", false)
        m[SignAtlasLayers.Z5_SIGN_GVR_PRASADAM_FLOWERS] = SignMeta(SignAtlasLayers.Z5_SIGN_GVR_PRASADAM_FLOWERS, "SHOP", "GURUVAYUR", "പ്രസാദം • പൂമാല • ഇളനീർ സ്റ്റാൾ | PRASADAM & FLOWERS", true)
        m[SignAtlasLayers.Z5_SIGN_GVR_SILK_GOLD] = SignMeta(SignAtlasLayers.Z5_SIGN_GVR_SILK_GOLD, "SHOP", "GURUVAYUR", "കൃഷ്ണ കസവ് സിൽക്സ് & ഗോൾഡ് | GURUVAYUR SILKS & GOLD", false)
        m[SignAtlasLayers.Z5_SIGN_CVK_FISH_MARKET] = SignMeta(SignAtlasLayers.Z5_SIGN_CVK_FISH_MARKET, "SHOP", "CHAVAKKAD", "ചാവക്കാട് കടപ്പുറം മത്സ്യ മാർക്കറ്റ് | CHAVAKKAD FISH MARKET", true)
        m[SignAtlasLayers.Z5_SIGN_CVK_COASTAL_BAZAAR] = SignMeta(SignAtlasLayers.Z5_SIGN_CVK_COASTAL_BAZAAR, "SHOP", "CHAVAKKAD", "ചാവക്കാട് മസ്ജിദ് റോഡ് ബസാർ | CHAVAKKAD COASTAL BAZAAR", true)
        m[SignAtlasLayers.Z5_SIGN_CHT_HARBOUR_BACKWATERS] = SignMeta(SignAtlasLayers.Z5_SIGN_CHT_HARBOUR_BACKWATERS, "PWD_DIR", "CHETTUVA", "ചേറ്റുവ ഫിഷിംഗ് ഹാർബർ & കായൽ പാലം | CHETTUVA HARBOUR NH 66", true)
        m[SignAtlasLayers.Z5_SIGN_TPR_SRIRAMA_GHAT_FISH] = SignMeta(SignAtlasLayers.Z5_SIGN_TPR_SRIRAMA_GHAT_FISH, "LANDMARK", "TRIPRAYAR", "തൃപ്രയാർ ശ്രീരാമ ക്ഷേത്രം & കനോലി ജെട്ടി | TRIPRAYAR GHAT", true)
        m[SignAtlasLayers.Z5_SIGN_KTP_NW3_MOOTHAKUNNAM] = SignMeta(SignAtlasLayers.Z5_SIGN_KTP_NW3_MOOTHAKUNNAM, "PWD_DIR", "KOTTAPURAM", "കോട്ടപ്പുറം NW-3 പാലം & മൂത്തകുന്നം | KOTTAPURAM LAGOON NH 66", true)
        TerminalSignBaker.populateCatalog(m)
        m[SignAtlasLayers.MEDIAN_SIGN_KEEP_LEFT] = SignMeta(SignAtlasLayers.MEDIAN_SIGN_KEEP_LEFT, "PWD_DIR", "HIGHWAY", "ഇടതുവശം ചേർന്ന് പോവുക | KEEP LEFT", false)
        m[SignAtlasLayers.MEDIAN_SIGN_SPEED_80] = SignMeta(SignAtlasLayers.MEDIAN_SIGN_SPEED_80, "PWD_DIR", "HIGHWAY", "വേഗത പരിധി 80 km/h | SPEED LIMIT 80", false)
        m[SignAtlasLayers.MEDIAN_SIGN_UTURN_AHEAD] = SignMeta(SignAtlasLayers.MEDIAN_SIGN_UTURN_AHEAD, "PWD_DIR", "HIGHWAY", "യു-ടേൺ മുന്നിൽ | U-TURN AHEAD", true)
        m[SignAtlasLayers.MEDIAN_SIGN_CHEVRON] = SignMeta(SignAtlasLayers.MEDIAN_SIGN_CHEVRON, "PWD_DIR", "HIGHWAY", "മീഡിയൻ ഹസാർഡ് ഷെവ്റോൺ | MEDIAN HAZARD CHEVRON", false)
        m
    }

    /**
     * Off-GL-thread prebake of all 161 bilingual 1024x512 sign layers into RGB8_ETC2 with full mipmap chain,
     * persisted in `<filesDir>/bbs_cache/baked_signs_etc2.bbstex`. Eliminates 15-25 s GL thread stall and
     * shrinks sign atlas VRAM 8x (430 MB RGBA8 -> 54 MB RGB8_ETC2) at identical 1024x512 crispness.
     */
    fun prebakeSignTextureArray(context: Context): SceneryCompressedTexHelper.PrebakedCompressedTexArray {
        val inputHash = signsAtlasInputHash()
        if (StartupBinaryCache.isEnabled) {
            val cached = SceneryCompressedTexHelper.loadCachedTexArray(context, FILE_SIGNS_ETC2, inputHash)
            if (cached != null) return cached
        }

        val totalLayers = SignAtlasLayers.TOTAL_LAYERS
        val mips = SceneryCompressedTexHelper.mipLevelCount(OUTPUT_W, OUTPUT_H)
        val levelWidths = IntArray(mips)
        val levelHeights = IntArray(mips)
        val levelBytes = IntArray(mips)
        var tw = OUTPUT_W
        var th = OUTPUT_H
        for (lvl in 0 until mips) {
            levelWidths[lvl] = tw
            levelHeights[lvl] = th
            levelBytes[lvl] = SceneryCompressedTexHelper.compressedSizeBytes(tw, th, withAlpha = false)
            tw = (tw ushr 1).coerceAtLeast(1)
            th = (th ushr 1).coerceAtLeast(1)
        }
        val layerMipBuffers = Array(totalLayers) {
            Array(mips) { lvl ->
                ByteBuffer.allocateDirect(levelBytes[lvl]).order(ByteOrder.BIG_ENDIAN)
            }
        }

        val workers = (Runtime.getRuntime().availableProcessors() - 1).coerceIn(2, 4)
        val pool = Executors.newFixedThreadPool(workers) { r ->
            Thread(r, "SignEtc2Worker").apply { isDaemon = true }
        }
        // Bounded reusable scratch buffer pool (max 4 in flight = ~10 MB instead of 161 x 2 MB = 322 MB OOM!)
        val bufferPool = java.util.concurrent.ArrayBlockingQueue<Pair<IntArray, IntArray>>(workers)
        repeat(workers) {
            bufferPool.put(IntArray(OUTPUT_W * OUTPUT_H) to IntArray((OUTPUT_W / 2) * (OUTPUT_H / 2)))
        }
        val pendingCount = java.util.concurrent.atomic.AtomicInteger(0)
        val doneLatch = CountDownLatch(1)
        val workerError = java.util.concurrent.atomic.AtomicReference<Throwable?>(null)
        var renderDone = false
        val syncLock = Any()

        val bmp = Bitmap.createBitmap(OUTPUT_W, OUTPUT_H, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bmp)
        try {
            renderAllSignLayers(context, canvas) { layer ->
                if (layer !in 0 until totalLayers) return@renderAllSignLayers
                val scratchPair = bufferPool.take()
                val layerPixels = scratchPair.first
                bmp.getPixels(layerPixels, 0, OUTPUT_W, 0, 0, OUTPUT_W, OUTPUT_H)
                pendingCount.incrementAndGet()
                pool.execute {
                    try {
                        SceneryCompressedTexHelper.encodeLayerMipChainFromBaseArgb(
                            baseArgb = layerPixels,
                            scratchQuarterArgb = scratchPair.second,
                            baseWidth = OUTPUT_W,
                            baseHeight = OUTPUT_H,
                            mips = mips,
                            withAlpha = false,
                            preserveAlphaCoverage = false,
                            outMipBuffers = layerMipBuffers[layer]
                        )
                    } catch (t: Throwable) {
                        workerError.compareAndSet(null, t)
                    } finally {
                        bufferPool.put(scratchPair)
                        val rem = pendingCount.decrementAndGet()
                        if (rem == 0) {
                            synchronized(syncLock) {
                                if (renderDone) doneLatch.countDown()
                            }
                        }
                    }
                }
            }
            synchronized(syncLock) {
                renderDone = true
                if (pendingCount.get() == 0) doneLatch.countDown()
            }
            doneLatch.await()
            workerError.get()?.let { throw it }
        } finally {
            pool.shutdown()
            try { bmp.recycle() } catch (_: Throwable) {}
        }

        val prebaked = SceneryCompressedTexHelper.PrebakedCompressedTexArray(
            baseSize = OUTPUT_W,
            layerCount = totalLayers,
            withAlpha = false,
            mips = mips,
            levelWidths = levelWidths,
            levelHeights = levelHeights,
            levelBytes = levelBytes,
            layerMipBuffers = layerMipBuffers,
            baseHeight = OUTPUT_H
        )
        if (StartupBinaryCache.isEnabled) {
            SceneryCompressedTexHelper.saveCachedTexArray(context, FILE_SIGNS_ETC2, inputHash, prebaked)
        }
        return prebaked
    }

    fun uploadSignTextureArray(
        context: Context,
        prebaked: SceneryCompressedTexHelper.PrebakedCompressedTexArray? = null,
        maxAnisotropy: Float = 8.0f
    ): Int {
        val ready = prebaked ?: if (StartupBinaryCache.isEnabled) {
            runCatching { prebakeSignTextureArray(context) }.getOrNull()
        } else null

        if (ready != null) {
            val anisoBuf = FloatArray(1)
            GLES30.glGetFloatv(GL_MAX_TEXTURE_MAX_ANISOTROPY_EXT, anisoBuf, 0)
            val effAniso = if (GLES30.glGetError() == GLES30.GL_NO_ERROR && anisoBuf[0] > 1.0f) {
                anisoBuf[0].coerceAtMost(maxAnisotropy.coerceAtMost(8.0f))
            } else 1.0f
            val etcId = SceneryCompressedTexHelper.uploadPrebakedCompressedTex2DArray(
                prebaked = ready,
                maxAnisotropy = effAniso,
                wrapMode = GLES30.GL_CLAMP_TO_EDGE
            )
            if (etcId != 0) return etcId
        }

        // Legacy RGBA8 fallback (used only when baked cache disabled or ETC2 unsupported)
        val texIds = IntArray(1)
        GLES30.glGenTextures(1, texIds, 0)
        val texId = texIds[0]
        GLES30.glBindTexture(GLES30.GL_TEXTURE_2D_ARRAY, texId)
        GLES30.glTexStorage3D(
            GLES30.GL_TEXTURE_2D_ARRAY,
            7,
            GLES30.GL_RGBA8,
            OUTPUT_W,
            OUTPUT_H,
            SignAtlasLayers.TOTAL_LAYERS
        )

        val bmp = Bitmap.createBitmap(OUTPUT_W, OUTPUT_H, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bmp)
        val pixelBuf = ByteBuffer.allocateDirect(OUTPUT_W * OUTPUT_H * 4).order(ByteOrder.nativeOrder())
        val intPixels = IntArray(OUTPUT_W * OUTPUT_H)

        renderAllSignLayers(context, canvas) { layer ->
            bmp.getPixels(intPixels, 0, OUTPUT_W, 0, 0, OUTPUT_W, OUTPUT_H)
            pixelBuf.clear()
            for (i in intPixels.indices) {
                val p = intPixels[i]
                pixelBuf.put(((p shr 16) and 0xFF).toByte())
                pixelBuf.put(((p shr 8) and 0xFF).toByte())
                pixelBuf.put((p and 0xFF).toByte())
                pixelBuf.put(((p ushr 24) and 0xFF).toByte())
            }
            pixelBuf.flip()
            GLES30.glTexSubImage3D(
                GLES30.GL_TEXTURE_2D_ARRAY,
                0, 0, 0, layer,
                OUTPUT_W, OUTPUT_H, 1,
                GLES30.GL_RGBA,
                GLES30.GL_UNSIGNED_BYTE,
                pixelBuf
            )
        }

        bmp.recycle()

        GLES30.glTexParameteri(GLES30.GL_TEXTURE_2D_ARRAY, GLES30.GL_TEXTURE_MIN_FILTER, GLES30.GL_LINEAR_MIPMAP_LINEAR)
        GLES30.glTexParameteri(GLES30.GL_TEXTURE_2D_ARRAY, GLES30.GL_TEXTURE_MAG_FILTER, GLES30.GL_LINEAR)
        GLES30.glTexParameteri(GLES30.GL_TEXTURE_2D_ARRAY, GLES30.GL_TEXTURE_WRAP_S, GLES30.GL_CLAMP_TO_EDGE)
        GLES30.glTexParameteri(GLES30.GL_TEXTURE_2D_ARRAY, GLES30.GL_TEXTURE_WRAP_T, GLES30.GL_CLAMP_TO_EDGE)
        GLES30.glGenerateMipmap(GLES30.GL_TEXTURE_2D_ARRAY)
        val anisoBuf = FloatArray(1)
        GLES30.glGetFloatv(GL_MAX_TEXTURE_MAX_ANISOTROPY_EXT, anisoBuf, 0)
        if (GLES30.glGetError() == GLES30.GL_NO_ERROR && anisoBuf[0] > 1.0f) {
            GLES30.glTexParameterf(
                GLES30.GL_TEXTURE_2D_ARRAY,
                GL_TEXTURE_MAX_ANISOTROPY_EXT,
                anisoBuf[0].coerceAtMost(8.0f)
            )
        }
        GLES30.glBindTexture(GLES30.GL_TEXTURE_2D_ARRAY, 0)
        return texId
    }

    private fun renderAllSignLayers(
        context: Context,
        canvas: Canvas,
        uploadLayer: (Int) -> Unit
    ) {
        val malFont = try {
            ResourcesCompat.getFont(context, R.font.noto_sans_malayalam) ?: Typeface.DEFAULT_BOLD
        } catch (_: Throwable) {
            Typeface.DEFAULT_BOLD
        }
        val boldEngFont = try {
            ResourcesCompat.getFont(context, R.font.oswald) ?: Typeface.DEFAULT_BOLD
        } catch (_: Throwable) {
            Typeface.DEFAULT_BOLD
        }
        val cleanEngFont = try {
            ResourcesCompat.getFont(context, R.font.outfit) ?: Typeface.SANS_SERIF
        } catch (_: Throwable) {
            Typeface.SANS_SERIF
        }

        val scaleX = OUTPUT_W.toFloat() / TEX_W.toFloat()
        val scaleY = OUTPUT_H.toFloat() / TEX_H.toFloat()

        fun drawScaled(block: () -> Unit) {
            canvas.save()
            canvas.scale(scaleX, scaleY)
            block()
            canvas.restore()
        }

        // 1. 34 Shopfront Fascia Boards (0..17 & 32..47)
        for (spec in SHOP_SPECS) {
            drawScaled { drawShopFascia(canvas, spec, malFont, boldEngFont, cleanEngFont) }
            uploadLayer(spec.layer)
        }

        // 2. Cinema Posters & Wall Paint Ads
        drawScaled {
            drawCinemaPoster(
                canvas, malFont, boldEngFont,
                bgTop = 0xFF8C1111.toInt(), bgBot = 0xFF1D0A1A.toInt(),
                malTitle = "തൃശ്ശൂർ പൂരം സിംഹം", engTitle = "POORAM SIMHAM",
                tagline = "SUPERHIT MALAYALAM ACTION • RUNNING TO PACKED HOUSES",
                accentCol = 0xFFFFC82E.toInt(), heroTint = 0xFFD94A1E.toInt()
            )
        }
        uploadLayer(SignAtlasLayers.POSTER_CINEMA_ACTION)

        drawScaled {
            drawCinemaPoster(
                canvas, malFont, boldEngFont,
                bgTop = 0xFF0E3E5E.toInt(), bgBot = 0xFF0A1626.toInt(),
                malTitle = "കായൽക്കരയിലെ മഴ", engTitle = "KAYAL MAZHA",
                tagline = "FAMILY MUSICAL DRAMA • 100TH DAY CELEBRATION",
                accentCol = 0xFF7BE8FF.toInt(), heroTint = 0xFF288FA6.toInt()
            )
        }
        uploadLayer(SignAtlasLayers.POSTER_CINEMA_DRAMA)

        drawScaled {
            drawWallPaintAd(
                canvas, malFont, boldEngFont,
                bgCol = 0xFFD9C78C.toInt(), stripeCol = 0xFFB0341A.toInt(),
                malLine = "കേരള സ്ട്രോങ്ങ് സിമന്റ് & ഓട്",
                engLine = "MALABAR ROOF TILES & CEMENT",
                subLine = "WEATHERPROOF FOR KERALA MONSOON • Ph: 0487-2449100"
            )
        }
        uploadLayer(SignAtlasLayers.WALL_AD_CEMENT_TILES)

        drawScaled {
            drawWallPaintAd(
                canvas, malFont, boldEngFont,
                bgCol = 0xFFDEE2C8.toInt(), stripeCol = 0xFF1E5C3A.toInt(),
                malLine = "തൃശ്ശൂർ കൈത്തറി & കസവ് മേള",
                engLine = "HANDLOOM KASAVU FESTIVAL",
                subLine = "DIRECT WEAVERS SOCIETY • SWARAJ ROUND EAST"
            )
        }
        uploadLayer(SignAtlasLayers.WALL_AD_JEWEL_SAREE)

        // 3. Hanging Banners (Festivals / Offers / Civic)
        drawScaled {
            drawFlexBanner(
                canvas, malFont, boldEngFont,
                bgA = 0xFFB81414.toInt(), bgB = 0xFFD96B0E.toInt(),
                malLine = "തൃശ്ശൂർ പൂരം മഹോത്സവം • സ്വാഗതം",
                engLine = "THRISSUR POORAM FESTIVAL WELCOME",
                subLine = "ELEPHANT PAGEANT • PANCHAVADYAM • MELAM"
            )
        }
        uploadLayer(SignAtlasLayers.BANNER_POORAM_FESTIVAL)

        drawScaled {
            drawFlexBanner(
                canvas, malFont, boldEngFont,
                bgA = 0xFF14612E.toInt(), bgB = 0xFF2B8C3E.toInt(),
                malLine = "ഓണം ബമ്പർ വിൽപ്പന • 30% കിഴിവ്",
                engLine = "GRAND ONAM MEGA SALE • UP TO 30% OFF",
                subLine = "TEXTILES • HOME APPLIANCES • FESTIVAL GIFT PACKS"
            )
        }
        uploadLayer(SignAtlasLayers.BANNER_ONAM_OFFER)

        drawScaled {
            drawFlexBanner(
                canvas, malFont, boldEngFont,
                bgA = 0xFF1B3A75.toInt(), bgB = 0xFF2D5CA8.toInt(),
                malLine = "പൊതുജന സമ്മേളനം & സാംസ്കാരിക ഘോഷയാത്ര",
                engLine = "THRISSUR CULTURAL & PUBLIC CONVENTION",
                subLine = "THEKKINKADU MAIDAN • ALL ARE CORDIALLY INVITED"
            )
        }
        uploadLayer(SignAtlasLayers.BANNER_CIVIC_RALLY)

        drawScaled {
            drawFlexBanner(
                canvas, malFont, boldEngFont,
                bgA = 0xFF9C320E.toInt(), bgB = 0xFFD68C14.toInt(),
                malLine = "ശ്രീ ഗുരുവായൂരപ്പൻ ഉത്സവ മഹോത്സവം",
                engLine = "TEMPLE UTSAVAM • KATHAKALI & SOPANA SANGEETHAM",
                subLine = "DEVOTEES WELCOME • SPECIAL DARSHAN TIMINGS"
            )
        }
        uploadLayer(SignAtlasLayers.BANNER_TEMPLE_UTSAVA)

        // 4. KSRTC / Private Bus Boards & PWD Direction/Place Boards (26..31)
        drawScaled {
            drawBusRouteBoard(
                canvas, malFont, boldEngFont,
                isKsrtc = true,
                malRoute = "കെ.എസ്.ആർ.ടി.സി • തൃശ്ശൂർ - ഗുരുവായൂർ - ഷൊർണ്ണൂർ",
                engRoute = "KSRTC BUS STOP • FAST PASSENGER",
                stops = "SWARAJ ROUND • SAKTHAN • WADAKKANCHERY • SHORANUR"
            )
        }
        uploadLayer(SignAtlasLayers.BUS_BOARD_KSRTC_THRISSUR)

        drawScaled {
            drawBusRouteBoard(
                canvas, malFont, boldEngFont,
                isKsrtc = false,
                malRoute = "പ്രൈവറ്റ് ബസ് സ്റ്റോപ്പ് • തൃപ്രയാർ - ചാവക്കാട്",
                engRoute = "PRIVATE BUS STOP • LIMITED STOP",
                stops = "KANJANI • TRIPRAYAR • GURUVAYUR • CHAVAKKAD"
            )
        }
        uploadLayer(SignAtlasLayers.BUS_BOARD_PRIVATE_GVR)

        drawScaled {
            drawPwdDirectionBoard(
                canvas, malFont, boldEngFont,
                bgCol = 0xFF126337.toInt(),
                row1Mal = "സ്വരാജ് റൗണ്ട് • തൃശ്ശൂർ", row1Eng = "SWARAJ ROUND  2 KM  ↑",
                row2Mal = "ശക്തൻ ബസ് സ്റ്റാൻഡ്", row2Eng = "SAKTHAN STAND  1.5 KM  →",
                row3Mal = "വടക്കുന്നാഥൻ ക്ഷേത്രം", row3Eng = "VADAKKUNNATHAN TEMPLE  ↑"
            )
        }
        uploadLayer(SignAtlasLayers.DIR_BOARD_THRISSUR_ROUND)

        drawScaled {
            drawPwdDirectionBoard(
                canvas, malFont, boldEngFont,
                bgCol = 0xFF154E85.toInt(),
                row1Mal = "വടക്കാഞ്ചേരി", row1Eng = "WADAKKANCHERY  8 KM  ↑",
                row2Mal = "ഷൊർണ്ണൂർ ജംഗ്ഷൻ", row2Eng = "SHORANUR JN  24 KM  ↑",
                row3Mal = "ഭാരതപ്പുഴ പാലം", row3Eng = "BHARATHAPPUZHA BRIDGE  21 KM"
            )
        }
        uploadLayer(SignAtlasLayers.DIR_BOARD_SHORANUR_WKY)

        drawScaled {
            drawPwdDirectionBoard(
                canvas, malFont, boldEngFont,
                bgCol = 0xFF126337.toInt(),
                row1Mal = "ഗുരുവായൂർ ക്ഷേത്രം", row1Eng = "GURUVAYUR TEMPLE  12 KM  ←",
                row2Mal = "തൃപ്രയാർ", row2Eng = "TRIPRAYAR  16 KM  ↓",
                row3Mal = "ചാവക്കാട് NH-66", row3Eng = "CHAVAKKAD COAST  18 KM  ←"
            )
        }
        uploadLayer(SignAtlasLayers.DIR_BOARD_GURUVAYUR_TPR)

        drawScaled {
            drawPwdDirectionBoard(
                canvas, malFont, boldEngFont,
                bgCol = 0xFF145E32.toInt(),
                row1Mal = "മണ്ണുത്തി • കുതിരാൻ തുരങ്കം", row1Eng = "MANNUTHY • KUTHIRAN  10 KM  →",
                row2Mal = "പാലക്കാട് NH-544", row2Eng = "PALAKKAD  58 KM  →",
                row3Mal = "ചാലക്കുടി • കൊച്ചി", row3Eng = "CHALAKUDY • KOCHI  30 KM  ↓"
            )
        }
        uploadLayer(SignAtlasLayers.DIR_BOARD_NH544_PALAKKAD)

        // 5. Additional Wall Paint Ads, School & Parcel Agencies (48..51)
        drawScaled {
            drawWallPaintAd(
                canvas, malFont, boldEngFont,
                bgCol = 0xFFEADBC0.toInt(), stripeCol = 0xFF165B4A.toInt(),
                malLine = "കേരശ്രീ കയർ & തെങ്ങുൽപ്പന്നങ്ങൾ",
                engLine = "KERALA COIR MATS & FIBRE",
                subLine = "COASTAL CO-OPERATIVE SOCIETY • NH-66"
            )
        }
        uploadLayer(SignAtlasLayers.WALL_AD_KERALA_COIR)

        drawScaled {
            drawWallPaintAd(
                canvas, malFont, boldEngFont,
                bgCol = 0xFFE6DEC4.toInt(), stripeCol = 0xFF4F3214.toInt(),
                malLine = "കേരള പാരമ്പര്യ ആയുർവേദ തൈലം",
                engLine = "TRADITIONAL KERALA AYURVEDA OIL",
                subLine = "DHANWANTHARI HERBAL PHARMACY • OLLUR"
            )
        }
        uploadLayer(SignAtlasLayers.WALL_AD_AYURVEDA_OIL)

        drawScaled {
            drawWallPaintAd(
                canvas, malFont, boldEngFont,
                bgCol = 0xFFF2E2A2.toInt(), stripeCol = 0xFF7D241C.toInt(),
                malLine = "ഗവ. ഹയർ സെക്കന്ററി സ്കൂൾ",
                engLine = "GOVT HIGHER SECONDARY SCHOOL",
                subLine = "VIDYA DHANAM SARVA DHANAM PRADHANAM • ESTD 1958"
            )
        }
        uploadLayer(SignAtlasLayers.SIGN_GOVT_HIGH_SCHOOL)

        drawScaled {
            drawBusRouteBoard(
                canvas, malFont, boldEngFont,
                isKsrtc = false,
                malRoute = "തൃശ്ശൂർ ബസ് പാർസൽ & കാർഗോ ഏജൻസി",
                engRoute = "EXPRESS PARCEL & TICKET AGENCY",
                stops = "KOCHI • CALICUT • PALAKKAD • COIMBATORE • CHENNAI"
            )
        }
        uploadLayer(SignAtlasLayers.SIGN_BUS_PARCEL_CARGO)

        // 6. 12 Town Welcome & Local Junction PWD Direction Boards (52..63)
        val townBoards = listOf(
            Triple(SignAtlasLayers.DIR_SWARAJ_ROUND, 0xFF126337.toInt(), arrayOf("സ്വരാജ് റൗണ്ട് • തൃശ്ശൂർ നഗരം", "SWARAJ ROUND CORE  0 KM", "വടക്കുന്നാഥൻ മൈതാനം", "THEKKINKADU MAIDAN", "പുത്തൻപള്ളി • ഹൈ റോഡ്", "HIGH ROAD • ROUND SOUTH")),
            Triple(SignAtlasLayers.DIR_SAKTHAN_STAND, 0xFF154E85.toInt(), arrayOf("ശക്തൻ തമ്പുരാൻ ബസ് സ്റ്റാൻഡ്", "SAKTHAN TERMINAL  0.5 KM", "തൃശ്ശൂർ റെയിൽവേ സ്റ്റേഷൻ", "RAILWAY STATION  1.2 KM →", "പൂത്തോൾ • വെളിയന്നൂർ", "POOTHOLE • VELIYANNUR")),
            Triple(SignAtlasLayers.DIR_MANNUTHY_JN, 0xFF126337.toInt(), arrayOf("മണ്ണുത്തി ജംഗ്ഷൻ NH-544", "MANNUTHY BYPASS JN", "കാർഷിക സർവ്വകലാശാല", "KERALA AGRI UNIV  1.5 KM", "കുതിരാൻ • പാലക്കാട്", "KUTHIRAN TUNNELS  11 KM →")),
            Triple(SignAtlasLayers.DIR_KUTHIRAN_GHAT, 0xFF185838.toInt(), arrayOf("കുതിരാൻ ചുരം • പീച്ചി", "KUTHIRAN GHAT ROAD", "ഇരട്ട തുരങ്കങ്ങൾ NH-544", "TWIN TUNNELS  1.2 KM →", "വാണിയമ്പാറ • വടക്കഞ്ചേരി", "VADAKKANCHERY PKD  22 KM")),
            Triple(SignAtlasLayers.DIR_OLLUR_TOWN, 0xFF145E32.toInt(), arrayOf("ഒല്ലൂർ ടൗൺ • മാർത്തോമ്മ പള്ളി", "OLLUR TOWN CENTRE", "ഒല്ലൂർ റെയിൽവേ ഗേറ്റ് ആർ.ഒ.ബി", "OLLUR ROB  2.1 KM ↓", "തൃശ്ശൂർ • കുട്ടനെല്ലൂർ", "KUTTANELLUR  3.5 KM ↑")),
            Triple(SignAtlasLayers.DIR_PALIYEKKARA_NH, 0xFF154E85.toInt(), arrayOf("പാലിയേക്കര ടോൾ പ്ലാസ NH-544", "PALIYEKKARA TOLL PLAZA", "ആമ്പല്ലൂർ • പുതുക്കാട്", "AMBALLUR • PUDUKKAD  4 KM", "കൊച്ചി • അങ്കമാലി", "KOCHI AIRPORT  42 KM ↓")),
            Triple(SignAtlasLayers.DIR_KODAKARA_JN, 0xFF126337.toInt(), arrayOf("കൊടകര ടൗൺ ജംഗ്ഷൻ", "KODAKARA TOWN JN", "വെള്ളിക്കുളങ്ങര • മാള", "MALA • VELLIKULANGARA →", "ചാലക്കുടി NH-544", "CHALAKUDY  9 KM ↓")),
            Triple(SignAtlasLayers.DIR_CHALAKUDY_TOWN, 0xFF145E32.toInt(), arrayOf("ചാലക്കുടി ടൗൺ • നഗരസഭ", "CHALAKUDY MUNICIPAL TOWN", "അതിരപ്പിള്ളി വെള്ളച്ചാട്ടം", "ATHIRAPPILLY FALLS  32 KM →", "ചാലക്കുടി പുഴ പാലം", "CHALAKUDY RIVER BRIDGE  2 KM")),
            Triple(SignAtlasLayers.DIR_WADAKKANCHERY, 0xFF126337.toInt(), arrayOf("വടക്കാഞ്ചേരി ടൗൺ SH-22", "WADAKKANCHERY TOWN", "ഓട്ടുപാറ • മുളങ്കുന്നത്തുകാവ്", "OTTUPARA • MULANKUNNATHUKAVU", "കുന്നംകുളം • ചേലക്കര", "KUNNAMKULAM  16 KM ←")),
            Triple(SignAtlasLayers.DIR_SHORANUR_JN, 0xFF154E85.toInt(), arrayOf("ഷൊർണ്ണൂർ റെയിൽവേ ജംഗ്ഷൻ", "SHORANUR RAIL JUNCTION", "കേരള കലാമണ്ഡലം • ചെറുതുരുത്തി", "KALAMANDALAM  3 KM ↓", "ഒറ്റപ്പാലം • പട്ടാമ്പി", "OTTAPALAM • PATTAMBI →")),
            Triple(SignAtlasLayers.DIR_GURUVAYUR_NADA, 0xFF145E32.toInt(), arrayOf("ഗുരുവായൂർ ക്ഷേത്രം കിഴക്കേ നട", "GURUVAYUR EAST NADA", "മമ്മിയൂർ • ആനക്കോട്ട", "PUNNATHUR KOTTA  3 KM →", "കുന്നംകുളം • ചാവക്കാട്", "CHAVAKKAD BEACH  4 KM ←")),
            Triple(SignAtlasLayers.DIR_COASTAL_NH66_CHAVAKKAD, 0xFF154E85.toInt(), arrayOf("ചാവക്കാട് • ചേറ്റുവ ഹാർബർ", "CHAVAKKAD • CHETTUVA NH-66", "നാട്ടിക ബീച്ച് • തൃപ്രയാർ", "NATTIKA TOLL • TRIPRAYAR ↓", "പൊന്നാനി • കോഴിക്കോട്", "PONNANI • KOZHIKODE ↑"))
        )
        for ((layer, bgCol, rows) in townBoards) {
            drawScaled {
                drawPwdDirectionBoard(
                    canvas, malFont, boldEngFont,
                    bgCol = bgCol,
                    row1Mal = rows[0], row1Eng = rows[1],
                    row2Mal = rows[2], row2Eng = rows[3],
                    row3Mal = rows[4], row3Eng = rows[5]
                )
            }
            uploadLayer(layer)
        }

        // 7. Zone 1 Specific Landmark, Bus Terminal, Railway & Hoarding Boards (64..75)
        drawScaled {
            drawFlexBanner(
                canvas, malFont, boldEngFont,
                bgA = 0xFF7D2410.toInt(), bgB = 0xFFB85418.toInt(),
                malLine = "ശ്രീ വടക്കുന്നാഥൻ മഹാക്ഷേത്രം",
                engLine = "SREE VADAKKUNNATHAN TEMPLE",
                subLine = "THEKKINKADU MAIDAN • UNESCO HERITAGE MONUMENT"
            )
        }
        uploadLayer(SignAtlasLayers.Z1_SIGN_VADAKKUNNATHAN)

        drawScaled {
            drawPwdDirectionBoard(
                canvas, malFont, boldEngFont,
                bgCol = 0xFF175C34.toInt(),
                row1Mal = "നെഹ്റു പാർക്ക് • തേക്കിൻകാട്", row1Eng = "NEHRU PARK • CHILDREN'S GARDEN",
                row2Mal = "സ്വരാജ് റൗണ്ട് തെക്കുകിഴക്ക്", row2Eng = "SWARAJ ROUND SOUTH-EAST",
                row3Mal = "പ്രവേശനം സൗജന്യം • 5 AM - 9 PM", row3Eng = "SHADE TREES • SEATING • WALKWAY"
            )
        }
        uploadLayer(SignAtlasLayers.Z1_SIGN_NEHRU_PARK)

        drawScaled {
            drawFlexBanner(
                canvas, malFont, boldEngFont,
                bgA = 0xFF163668.toInt(), bgB = 0xFF28589E.toInt(),
                malLine = "വ്യാകുലമാതാവിൻ പുത്തൻപള്ളി ബസിലിക്ക",
                engLine = "PUTHANPALLY BASILICA",
                subLine = "OUR LADY OF DOLOURS • INDO-GOTHIC SHRINE • THRISSUR"
            )
        }
        uploadLayer(SignAtlasLayers.Z1_SIGN_PUTHANPALLY)

        drawScaled {
            drawBusRouteBoard(
                canvas, malFont, boldEngFont,
                isKsrtc = false,
                malRoute = "ശക്തൻ തമ്പുരാൻ മുനിസിപ്പൽ ബസ് ടെർമിനൽ",
                engRoute = "SAKTHAN BUS STAND • THRISSUR",
                stops = "BAY 1-8 • ERNAKULAM • PALAKKAD • CHALAKUDY • KODUNGALLUR"
            )
        }
        uploadLayer(SignAtlasLayers.Z1_SIGN_SAKTHAN_MAIN)

        drawScaled {
            drawBusRouteBoard(
                canvas, malFont, boldEngFont,
                isKsrtc = true,
                malRoute = "അന്വേഷണ കൗണ്ടർ • ബസ് ബേ 1 - 8",
                engRoute = "SAKTHAN TERMINAL • ENQUIRY",
                stops = "BAY 1: ERNAKULAM EXPRESS • BAY 2-4: SOUTH NH-544 • BAY 5-8: RURAL"
            )
        }
        uploadLayer(SignAtlasLayers.Z1_SIGN_SAKTHAN_BAYS)

        drawScaled {
            drawBusRouteBoard(
                canvas, malFont, boldEngFont,
                isKsrtc = false,
                malRoute = "വടക്കേ ബസ് സ്റ്റാൻഡ് • സ്വരാജ് റൗണ്ട്",
                engRoute = "VADAKKE BUS STAND • THRISSUR",
                stops = "GURUVAYUR • KUNNAMKULAM • WADAKKANCHERY • SHORANUR"
            )
        }
        uploadLayer(SignAtlasLayers.Z1_SIGN_VADAKKE_STAND)

        // Authentic Indian Railways Yellow-Black Platform Station Nameboard (TCR)
        drawScaled {
            val p = Paint(SIGN_PAINT_FLAGS)
            p.color = 0xFFF2BE22.toInt()
            canvas.drawRect(0f, 0f, TEX_W.toFloat(), TEX_H.toFloat(), p)
            p.style = Paint.Style.STROKE
            p.strokeWidth = 8f
            p.color = 0xFF1A1A1A.toInt()
            canvas.drawRect(10f, 10f, TEX_W - 10f, TEX_H - 10f, p)
            p.style = Paint.Style.FILL
            p.textAlign = Paint.Align.CENTER
            p.typeface = malFont
            p.isFakeBoldText = true
            p.textSize = 46f
            drawAutoFitText(canvas, "തൃശ്ശൂർ  •  तृश्शूर", TEX_W * 0.5f, 82f, TEX_W - 44f, p, withShadow = false)
            p.isFakeBoldText = false
            p.typeface = boldEngFont
            p.textSize = 64f
            drawAutoFitText(canvas, "THRISSUR (TCR)", TEX_W * 0.5f, 162f, TEX_W - 44f, p, withShadow = false)
            p.textSize = 23f
            drawAutoFitText(canvas, "SOUTHERN RAILWAY • ELEVATION 24 M ABOVE MSL", TEX_W * 0.5f, 218f, TEX_W - 44f, p, withShadow = false)
            addSignWeathering(canvas, 7070L)
        }
        uploadLayer(SignAtlasLayers.Z1_SIGN_THRISSUR_CENTRAL)

        drawScaled {
            drawBusRouteBoard(
                canvas, malFont, boldEngFont,
                isKsrtc = false,
                malRoute = "പ്ലാറ്റ്ഫോം 1 & 2 • കാൽനട മേൽപ്പാലം",
                engRoute = "PLATFORM 1 & 2 • FOOT OVERBRIDGE",
                stops = "COCHIN HARBOUR • SHORANUR JN • PALAKKAD • COIMBATORE"
            )
        }
        uploadLayer(SignAtlasLayers.Z1_SIGN_RAIL_PLATFORM)

        drawScaled {
            drawShopFascia(
                canvas,
                ShopSignSpec(
                    SignAtlasLayers.Z1_SIGN_MANIKANDANAL_THATTUKADA, 0xFF8C2812.toInt(), 0xFF521408.toInt(),
                    0xFFFFD84D.toInt(), 0xFFFFEE99.toInt(),
                    "മണികണ്ഠനാൽ തട്ടുകട • ചൂട് ദോശ & ചായ", "MANIKANDANAL THATTUKADA",
                    "OMLETTE • THATTU DOSA • CHAYA • PARIPPU VADA", "OPEN TILL 1 AM",
                    townBadge = "MANIKANDANAL JN • ROUND SOUTH", malayalamDominant = true
                ),
                malFont, boldEngFont, cleanEngFont
            )
        }
        uploadLayer(SignAtlasLayers.Z1_SIGN_MANIKANDANAL_THATTUKADA)

        drawScaled {
            drawPwdDirectionBoard(
                canvas, malFont, boldEngFont,
                bgCol = 0xFF184A7C.toInt(),
                row1Mal = "മണികണ്ഠനാൽ ഓട്ടോ സ്റ്റാൻഡ്", row1Eng = "MANIKANDANAL AUTO STAND",
                row2Mal = "പ്രീപെയ്ഡ് മിനിമം ചാർജ് • മീറ്റർ", row2Eng = "METERED KERALA AUTO RICKSHAW",
                row3Mal = "റെയിൽവേ സ്റ്റേഷൻ • ശക്തൻ • റൗണ്ട്", row3Eng = "RAILWAY STN • SAKTHAN • ROUND"
            )
        }
        uploadLayer(SignAtlasLayers.Z1_SIGN_MANIKANDANAL_AUTO)

        drawScaled {
            drawShopFascia(
                canvas,
                ShopSignSpec(
                    SignAtlasLayers.Z1_HOARDING_SWARAJ_SILKS, 0xFF641028.toInt(), 0xFF320614.toInt(),
                    0xFFF5CA52.toInt(), 0xFFFFE58A.toInt(),
                    "തൃശ്ശൂർ പൂരം കസവ് സിൽക്സ് മേള", "SWARAJ ROUND WEDDING SILKS",
                    "PURE KANCHIPURAM • KASAVU SET MUNDU • BRIDAL WEAR", "ROUND EAST & SOUTH",
                    townBadge = "SWARAJ ROUND • THRISSUR", malayalamDominant = false
                ),
                malFont, boldEngFont, cleanEngFont
            )
        }
        uploadLayer(SignAtlasLayers.Z1_HOARDING_SWARAJ_SILKS)

        drawScaled {
            drawShopFascia(
                canvas,
                ShopSignSpec(
                    SignAtlasLayers.Z1_HOARDING_SWARAJ_GOLD, 0xFF1C1638.toInt(), 0xFF0C081E.toInt(),
                    0xFFF7CE46.toInt(), 0xFFFFEA8A.toInt(),
                    "തൃശ്ശൂർ പൈതൃക 916 സ്വർണ്ണാഭരണ ഷോറൂം", "HERITAGE GOLD & JEWEL PALACE",
                    "ANTIQUE KERALA NECKLACES • DIAMOND BRIDAL STUDIO", "ROUND NORTH & WEST",
                    townBadge = "GOLD CAPITAL • THRISSUR", malayalamDominant = false
                ),
                malFont, boldEngFont, cleanEngFont
            )
        }
        uploadLayer(SignAtlasLayers.Z1_HOARDING_SWARAJ_GOLD)

        // 8. Zone 2 & Zone 3 Bilingual Landmark, Corridor, Toll, Bus Bay & Highway Hoarding Boards (76..91)
        drawScaled {
            drawPwdDirectionBoard(
                canvas, malFont, boldEngFont,
                bgCol = 0xFF155E34.toInt(),
                row1Mal = "കേരള കാർഷിക സർവകലാശാല • മണ്ണുത്തി", row1Eng = "KERALA AGRICULTURAL UNIVERSITY",
                row2Mal = "വെറ്ററിനറി & കാർഷിക നഴ്സറി ക്യാമ്പസ്", row2Eng = "AGRI & VETERINARY CAMPUS • NH 544",
                row3Mal = "മണ്ണുത്തി ജംഗ്ഷൻ • തൃശ്ശൂർ", row3Eng = "MANNUTHY • ESTD 1971"
            )
        }
        uploadLayer(SignAtlasLayers.Z2_SIGN_MANNUTHY_AGRI_UNIV)

        drawScaled {
            drawShopFascia(
                canvas,
                ShopSignSpec(
                    SignAtlasLayers.Z2_SIGN_MANNUTHY_HOSPITAL, 0xFF0E6478.toInt(), 0xFF073B48.toInt(),
                    0xFFFFFFFF.toInt(), 0xFFFF5959.toInt(),
                    "മണ്ണുത്തി മൾട്ടി സ്പെഷ്യാലിറ്റി ഹോസ്പിറ്റൽ", "MANNUTHY SPECIALITY HOSPITAL",
                    "24x7 CASUALTY • ICU • ORTHO • AMBULANCE • LAB", "Ph: 0487-2371400",
                    townBadge = "MANNUTHY BYPASS • NH 544", malayalamDominant = false
                ),
                malFont, boldEngFont, cleanEngFont
            )
        }
        uploadLayer(SignAtlasLayers.Z2_SIGN_MANNUTHY_HOSPITAL)

        drawScaled {
            drawShopFascia(
                canvas,
                ShopSignSpec(
                    SignAtlasLayers.Z2_SIGN_MANNUTHY_TYRES, 0xFF28323E.toInt(), 0xFF141A22.toInt(),
                    0xFFF06020.toInt(), 0xFFFFCF48.toInt(),
                    "മണ്ണുത്തി ഹൈവേ ടയർ & വീൽ അലൈൻമെന്റ്", "MANNUTHY HIGHWAY TYRE HUB",
                    "HEAVY BUS & TRUCK RADIALS • 3D ALIGNMENT • NITROGEN", "Mob: 94471-88320",
                    townBadge = "MANNUTHY 4-WAY • NH 544", malayalamDominant = false
                ),
                malFont, boldEngFont, cleanEngFont
            )
        }
        uploadLayer(SignAtlasLayers.Z2_SIGN_MANNUTHY_TYRES)

        drawScaled {
            drawPwdDirectionBoard(
                canvas, malFont, boldEngFont,
                bgCol = 0xFF0E5E38.toInt(),
                row1Mal = "കുതിരാൻ ഇരട്ട തുരങ്കം • എൻ.എച്ച് 544", row1Eng = "KUTHIRAN TWIN TUNNEL • 955 M",
                row2Mal = "ഹെഡ്‌ലൈറ്റ് ഓൺ ചെയ്യുക • വേഗപരിധി 60", row2Eng = "SWITCH ON HEADLIGHTS • SPEED 60 KM/H",
                row3Mal = "ലെയ്ൻ മാറരുത് • ഓവർടേക്കിംഗ് നിരോധിച്ചിരിക്കുന്നു", row3Eng = "KEEP LANE • NO OVERTAKING"
            )
        }
        uploadLayer(SignAtlasLayers.Z2_SIGN_KUTHIRAN_TUNNEL_CAUTION)

        drawScaled {
            drawPwdDirectionBoard(
                canvas, malFont, boldEngFont,
                bgCol = 0xFF1A4F26.toInt(),
                row1Mal = "പീച്ചി - വാഴാനി വനമേഖല • കുതിരാൻ", row1Eng = "KUTHIRAN FOREST GHAT CORRIDOR",
                row2Mal = "വന്യജീവി സഞ്ചാര മേഖല • ഹോൺ ഒഴിവാക്കുക", row2Eng = "WILDLIFE CROSSING • NO HONKING",
                row3Mal = "മണ്ണുത്തി 12 KM ←  •  പാലക്കാട് 48 KM →", row3Eng = "PLASTIC FREE WESTERN GHATS"
            )
        }
        uploadLayer(SignAtlasLayers.Z2_SIGN_KUTHIRAN_FOREST_GHAT)

        drawScaled {
            drawShopFascia(
                canvas,
                ShopSignSpec(
                    SignAtlasLayers.Z2_SIGN_KUTHIRAN_TEA_STALL, 0xFF12524E.toInt(), 0xFF093230.toInt(),
                    0xFFF5D46A.toInt(), 0xFFFFE98F.toInt(),
                    "കുതിരാൻ മലയോര ചായക്കട & തട്ടുകട", "KUTHIRAN HILL TEA STALL",
                    "HOT CHAYA • PAZHAM PORI • COFFEE • TENDER COCONUT", "OPEN 5:00 AM - 11 PM",
                    townBadge = "KUTHIRAN GHAT • NH 544", malayalamDominant = true
                ),
                malFont, boldEngFont, cleanEngFont
            )
        }
        uploadLayer(SignAtlasLayers.Z2_SIGN_KUTHIRAN_TEA_STALL)

        drawScaled {
            drawPwdDirectionBoard(
                canvas, malFont, boldEngFont,
                bgCol = 0xFF174A7A.toInt(),
                row1Mal = "ഒല്ലൂർ ടൗൺ • സെന്റ് ആന്റണീസ് ഫൊറോന പള്ളി", row1Eng = "OLLUR TOWN • FORANE CHURCH",
                row2Mal = "ഒല്ലൂർ റെയിൽവേ മേൽപ്പാലം • എൻ.എച്ച് 544", row2Eng = "OLLUR RAILWAY OVERBRIDGE • NH 544",
                row3Mal = "ശക്തൻ സ്റ്റാൻഡ് 6.5 KM ↑  •  പാലിയേക്കര 4 KM ↓", row3Eng = "SAKTHAN 6.5 KM • PALIYEKKARA 4 KM"
            )
        }
        uploadLayer(SignAtlasLayers.Z3_SIGN_OLLUR_CHURCH_TOWN)

        drawScaled {
            drawShopFascia(
                canvas,
                ShopSignSpec(
                    SignAtlasLayers.Z3_SIGN_OLLUR_BAKERY, 0xFFA83416.toInt(), 0xFF6B1E0A.toInt(),
                    0xFFFFDE8A.toInt(), 0xFFFFF0A8.toInt(),
                    "ഒല്ലൂർ റോയൽ ബേക്കറി & കേക്ക് ഹൗസ്", "OLLUR ROYAL BAKERY & SWEETS",
                    "PLUM CAKE • BANANA CHIPS • HALWA • PUFFS • COOLBAR", "Ph: 0487-2352410",
                    townBadge = "OLLUR MAIN RD • ESTD 1978", malayalamDominant = true
                ),
                malFont, boldEngFont, cleanEngFont
            )
        }
        uploadLayer(SignAtlasLayers.Z3_SIGN_OLLUR_BAKERY)

        drawScaled {
            drawPwdDirectionBoard(
                canvas, malFont, boldEngFont,
                bgCol = 0xFF0A4A8C.toInt(),
                row1Mal = "പാലിയേക്കര ടോൾ പ്ലാസ • എൻ.എച്ച് 544", row1Eng = "PALIYEKKARA TOLL PLAZA • KM 278",
                row2Mal = "ഫാസ്ടാഗ് കൺട്രോൾ & എമർജൻസി ഓഫീസ്", row2Eng = "FASTAG ADMIN • AMBULANCE • PATROL",
                row3Mal = "NHAI HELPLINE 1033 • 24x7 SERVICE", row3Eng = "SLOW DOWN • KEEP FASTAG LANE"
            )
        }
        uploadLayer(SignAtlasLayers.Z3_SIGN_PALIYEKKARA_TOLL_ADMIN)

        drawScaled {
            drawPwdDirectionBoard(
                canvas, malFont, boldEngFont,
                bgCol = 0xFF1F4B6E.toInt(),
                row1Mal = "ഹൈവേ ലോറി പാർക്കിംഗ് & റെസ്റ്റ് ബേ", row1Eng = "NH 544 LORRY PARKING & REST BAY",
                row2Mal = "ഡ്രൈവർ വിശ്രമ കേന്ദ്രം • ശുചിമുറി • ചായക്കട", row2Eng = "TRUCK BAY • DRIVER LOUNGE • WATER",
                row3Mal = "പാലിയേക്കര ടോൾ സമീപം • 24 മണിക്കൂർ", row3Eng = "PALIYEKKARA HIGHWAY LAY-BY"
            )
        }
        uploadLayer(SignAtlasLayers.Z3_SIGN_PALIYEKKARA_LORRY_BAY)

        drawScaled {
            drawShopFascia(
                canvas,
                ShopSignSpec(
                    SignAtlasLayers.Z3_SIGN_PALIYEKKARA_HIGHWAY_HOTEL, 0xFF8C2C14.toInt(), 0xFF561808.toInt(),
                    0xFFF8D868.toInt(), 0xFFFFEE9C.toInt(),
                    "പാലിയേക്കര ഹൈവേ ഫാമിലി റെസ്റ്റോറന്റ്", "PALIYEKKARA HIGHWAY HOTEL",
                    "A/C DINING • KERALA MEALS • BIRIYANI • AMPLE PARKING", "OPEN 24 HOURS",
                    townBadge = "PALIYEKKARA • NH 544", malayalamDominant = false
                ),
                malFont, boldEngFont, cleanEngFont
            )
        }
        uploadLayer(SignAtlasLayers.Z3_SIGN_PALIYEKKARA_HIGHWAY_HOTEL)

        drawScaled {
            drawPwdDirectionBoard(
                canvas, malFont, boldEngFont,
                bgCol = 0xFF126337.toInt(),
                row1Mal = "കൊടകര ജംഗ്ഷൻ • എൻ.എച്ച് 544", row1Eng = "KODAKARA JUNCTION • NH 544",
                row2Mal = "ഇരിങ്ങാലക്കുട 10 KM →  •  വെള്ളിക്കുളങ്ങര ←", row2Eng = "IRINJALAKUDA 10 KM • VELLIKULANGARA",
                row3Mal = "ചാലക്കുടി 11 KM ↓  •  തൃശ്ശൂർ 20 KM ↑", row3Eng = "CHALAKUDY 11 KM • THRISSUR 20 KM"
            )
        }
        uploadLayer(SignAtlasLayers.Z3_SIGN_KODAKARA_JUNCTION)

        drawScaled {
            drawBusRouteBoard(
                canvas, malFont, boldEngFont,
                isKsrtc = true,
                malRoute = "ചാലക്കുടി സൗത്ത് ബസ് ബേ • എൻ.എച്ച് 544",
                engRoute = "CHALAKUDY SOUTH BUS BAY • KSRTC & PRIVATE",
                stops = "ATHIRAPPILLY • ANGAMALY • ERNAKULAM • THRISSUR"
            )
        }
        uploadLayer(SignAtlasLayers.Z3_SIGN_CHALAKUDY_BUS_BAY)

        drawScaled {
            drawShopFascia(
                canvas,
                ShopSignSpec(
                    SignAtlasLayers.Z3_SIGN_CHALAKUDY_TIMBER_YARD, 0xFF5C3416.toInt(), 0xFF381D0A.toInt(),
                    0xFFEBC45E.toInt(), 0xFFFFE588.toInt(),
                    "ചാലക്കുടി തടി ഡിപ്പോ & സോമിൽ", "CHALAKUDY TIMBER DEPOT & SAWMILL",
                    "NILAMBUR TEAK • ROSEWOOD • ANJILI • DOOR FRAMES", "Ph: 0480-2703190",
                    townBadge = "CHALAKUDY RIVER SIDE • NH 544", malayalamDominant = true
                ),
                malFont, boldEngFont, cleanEngFont
            )
        }
        uploadLayer(SignAtlasLayers.Z3_SIGN_CHALAKUDY_TIMBER_YARD)

        drawScaled {
            drawPwdDirectionBoard(
                canvas, malFont, boldEngFont,
                bgCol = 0xFF125A78.toInt(),
                row1Mal = "ചാലക്കുടി പുഴ • കുറുമാലി പുഴ പാലം", row1Eng = "CHALAKUDY & KURUMALI RIVER BRIDGE",
                row2Mal = "അതിരപ്പിള്ളി വെള്ളച്ചാട്ടം 32 KM ←", row2Eng = "ATHIRAPPILLY WATERFALLS 32 KM ←",
                row3Mal = "നദീതീരം വൃത്തിയായി സൂക്ഷിക്കുക • NH 544", row3Eng = "KEEP KERALA RIVERS CLEAN"
            )
        }
        uploadLayer(SignAtlasLayers.Z3_SIGN_KURUMALI_CHALAKUDY_RIVER)

        drawScaled {
            drawShopFascia(
                canvas,
                ShopSignSpec(
                    SignAtlasLayers.Z3_HOARDING_NH544_FURNITURE_TILES, 0xFF282042.toInt(), 0xFF141028.toInt(),
                    0xFFF0BE42.toInt(), 0xFFFFE282.toInt(),
                    "മലബാർ തേക്ക് ഫർണിച്ചർ & ഗ്രാനൈറ്റ് ഗാലറി", "NH 544 TEAK FURNITURE & TILES",
                    "SOLID TEAK SOFAS • ITALIAN MARBLE • MODULAR KITCHEN", "100M AHEAD ON SERVICE ROAD",
                    townBadge = "NH 544 HIGHWAY SHOWROOM", malayalamDominant = false
                ),
                malFont, boldEngFont, cleanEngFont
            )
        }
        uploadLayer(SignAtlasLayers.Z3_HOARDING_NH544_FURNITURE_TILES)

        // 8. Zone 4 & Zone 5 Curated Regional Signs: Wadakkanchery, Shoranur, Kole Wetlands & NH 66 Coastal (92..109)
        drawScaled {
            drawShopFascia(
                canvas,
                ShopSignSpec(
                    SignAtlasLayers.Z4_SIGN_WKY_BAKERY_COOLBAR, 0xFF9E2B14.toInt(), 0xFF611608.toInt(),
                    0xFFF8D668.toInt(), 0xFFFFEE96.toInt(),
                    "വടക്കാഞ്ചേരി റോയൽ ബേക്കറി & കൂൾബാർ", "WADAKKANCHERY ROYAL BAKERY",
                    "BANANA CHIPS • HALWA • PUFFS • FRESH LIME & SHAKE", "Ph: 04884-232410",
                    townBadge = "WADAKKANCHERY MARKET • SH 22", malayalamDominant = true
                ),
                malFont, boldEngFont, cleanEngFont
            )
        }
        uploadLayer(SignAtlasLayers.Z4_SIGN_WKY_BAKERY_COOLBAR)

        drawScaled {
            drawShopFascia(
                canvas,
                ShopSignSpec(
                    SignAtlasLayers.Z4_SIGN_WKY_THATTUKADA, 0xFF0E5C5E.toInt(), 0xFF073638.toInt(),
                    0xFFFFD85A.toInt(), 0xFFFFEB88.toInt(),
                    "വടക്കാഞ്ചേരി നാടൻ തട്ടുകട • ദോശ • ചായ", "WADAKKANCHERY NAADAN THATTUKADA",
                    "THATTU DOSA • OMLETTE • PAZHAM PORI • HOT CHAYA", "OPEN 5 PM - 12 AM",
                    townBadge = "WADAKKANCHERY BAZAAR", malayalamDominant = true
                ),
                malFont, boldEngFont, cleanEngFont
            )
        }
        uploadLayer(SignAtlasLayers.Z4_SIGN_WKY_THATTUKADA)

        drawScaled {
            drawShopFascia(
                canvas,
                ShopSignSpec(
                    SignAtlasLayers.Z4_SIGN_WKY_MILMA_BOOTH, 0xFF0A5BA6.toInt(), 0xFF06386B.toInt(),
                    0xFFF5D038.toInt(), 0xFFFFFFFF.toInt(),
                    "മിൽമ ബൂത്ത് • ശുദ്ധമായ പാൽ & തൈര്", "MILMA DAIRY BOOTH • SH 22",
                    "FRESH MILK • CURD • SAMBHARAM • GHEE • ICE CREAM", "OPEN 5:30 AM",
                    townBadge = "WADAKKANCHERY • THRISSUR", malayalamDominant = true
                ),
                malFont, boldEngFont, cleanEngFont
            )
        }
        uploadLayer(SignAtlasLayers.Z4_SIGN_WKY_MILMA_BOOTH)

        drawScaled {
            drawBusRouteBoard(
                canvas, malFont, boldEngFont,
                isKsrtc = false,
                malRoute = "വടക്കാഞ്ചേരി ടൗൺ ബസ് സ്റ്റോപ്പ് & ഓട്ടോ സ്റ്റാൻഡ്",
                engRoute = "WADAKKANCHERY BUS STOP & AUTO STAND",
                stops = "THRISSUR • OTTAPALAM • SHORANUR • CHELAKKARA"
            )
        }
        uploadLayer(SignAtlasLayers.Z4_SIGN_WKY_AUTO_BUS_STOP)

        drawScaled {
            drawPwdDirectionBoard(
                canvas, malFont, boldEngFont,
                bgCol = 0xFF144B82.toInt(),
                row1Mal = "ഷൊർണ്ണൂർ ജംഗ്ഷൻ റെയിൽവേ സ്റ്റേഷൻ", row1Eng = "SHORANUR JUNCTION (SRR) • SOUTHERN RAILWAY",
                row2Mal = "പ്ലാറ്റ്ഫോം 1 - 7 • ടിക്കറ്റ് കൗണ്ടർ • പാർക്കിംഗ്", row2Eng = "PLATFORMS 1-7 • KOZHIKODE • PALAKKAD • NILAMBUR",
                row3Mal = "യാർഡ് ലൈനുകൾ • സിഗ്നൽ ഗാൻട്രി", row3Eng = "JUNCTION YARD & COACH DEPOT"
            )
        }
        uploadLayer(SignAtlasLayers.Z4_SIGN_SRR_JUNCTION_STATION)

        drawScaled {
            drawPwdDirectionBoard(
                canvas, malFont, boldEngFont,
                bgCol = 0xFF6B281B.toInt(),
                row1Mal = "ദക്ഷിണ റെയിൽവേ ക്വാർട്ടേഴ്സ് & യാർഡ്", row1Eng = "SOUTHERN RAILWAY STAFF QUARTERS",
                row2Mal = "ഷൊർണ്ണൂർ ലോക്കോ ഷെഡ് • സിഗ്നൽ സെക്ഷൻ", row2Eng = "SHORANUR RAIL COLONY & SIGNAL YARD",
                row3Mal = "ഭാരതപ്പുഴ പാലം സമീപം • ഷൊർണ്ണൂർ", row3Eng = "SHORANUR JUNCTION • PALAKKAD DIV"
            )
        }
        uploadLayer(SignAtlasLayers.Z4_SIGN_SRR_RAIL_QUARTERS_YARD)

        drawScaled {
            drawShopFascia(
                canvas,
                ShopSignSpec(
                    SignAtlasLayers.Z4_SIGN_SRR_JUNCTION_LODGE, 0xFF1A436B.toInt(), 0xFF0E2740.toInt(),
                    0xFFF0C652.toInt(), 0xFFFFE58A.toInt(),
                    "നിള ടൂറിസ്റ്റ് ഹോം & റെയിൽവേ ലോഡ്ജ്", "NILA JUNCTION LODGE & TRAVELS",
                    "A/C ROOMS • RAILWAY PASSENGER REST • PARCEL DESK", "Ph: 0466-2222418",
                    townBadge = "SHORANUR JN • STATION ROAD", malayalamDominant = false
                ),
                malFont, boldEngFont, cleanEngFont
            )
        }
        uploadLayer(SignAtlasLayers.Z4_SIGN_SRR_JUNCTION_LODGE)

        drawScaled {
            drawPwdDirectionBoard(
                canvas, malFont, boldEngFont,
                bgCol = 0xFF166334.toInt(),
                row1Mal = "തൃശ്ശൂർ കോൾ നിലങ്ങൾ • കാഞ്ഞാണി", row1Eng = "THRISSUR KOLE WETLANDS • RAMSAR SITE",
                row2Mal = "ഏനാമാവ് റെഗുലേറ്റർ പാലം • കനാലുകൾ", row2Eng = "ENAMAVU SLUICE REGULATOR • SH 75",
                row3Mal = "നീർത്തട സംരക്ഷണം • പക്ഷി സങ്കേതം", row3Eng = "PADDY BUNDS & MIGRATORY BIRD HABITAT"
            )
        }
        uploadLayer(SignAtlasLayers.Z4_SIGN_KOLE_WETLANDS_ENAMAVU)

        drawScaled {
            drawPwdDirectionBoard(
                canvas, malFont, boldEngFont,
                bgCol = 0xFF1B527A.toInt(),
                row1Mal = "മുള്ളൂർക്കര • ഭാരതപ്പുഴ റെയിൽവേ മേൽപ്പാലം", row1Eng = "MULLURKARA RAIL VIADUCT & BHARATHAPPUZHA",
                row2Mal = "ചെറുതുരുത്തി 2 KM ↑  •  ഷൊർണ്ണൂർ 4 KM ↑", row2Eng = "CHERUTHURUTHY 2 KM • SHORANUR 4 KM",
                row3Mal = "പൈതൃക കൊച്ചിൻ പാലം 1902", row3Eng = "1902 HERITAGE COCHIN BRIDGE"
            )
        }
        uploadLayer(SignAtlasLayers.Z4_SIGN_KOLE_SH75_RAIL_VIADUCT)

        drawScaled {
            drawPwdDirectionBoard(
                canvas, malFont, boldEngFont,
                bgCol = 0xFF7D1B18.toInt(),
                row1Mal = "ശ്രീ ഗുരുവായൂരപ്പൻ ക്ഷേത്രം • കിഴക്കേ നട", row1Eng = "GURUVAYUR SREE KRISHNA TEMPLE • EAST NADA",
                row2Mal = "രുദ്രതീർത്ഥം കുളം • പ്രസാദം കൗണ്ടർ", row2Eng = "RUDRATHEERTHAM POND • DEVASWOM OFFICE",
                row3Mal = "ഭക്തജനങ്ങൾക്ക് സ്വാഗതം • ഗുരുവായൂർ", row3Eng = "PILGRIM DARSHAN & BUS TERMINAL"
            )
        }
        uploadLayer(SignAtlasLayers.Z5_SIGN_GVR_EAST_NADA_TEMPLE)

        drawScaled {
            drawShopFascia(
                canvas,
                ShopSignSpec(
                    SignAtlasLayers.Z5_SIGN_GVR_PILGRIM_LODGE, 0xFF7E3212.toInt(), 0xFF4C1C08.toInt(),
                    0xFFF8D662.toInt(), 0xFFFFEE96.toInt(),
                    "നന്ദനം പിൽഗ്രിം റെസിഡൻസി & ലോഡ്ജ്", "NANDANAM PILGRIM LODGE & RESIDENCY",
                    "FAMILY SUITES • VEGETARIAN SADYA • 50M TO EAST NADA", "Ph: 0487-2556210",
                    townBadge = "GURUVAYUR • EAST NADA", malayalamDominant = false
                ),
                malFont, boldEngFont, cleanEngFont
            )
        }
        uploadLayer(SignAtlasLayers.Z5_SIGN_GVR_PILGRIM_LODGE)

        drawScaled {
            drawShopFascia(
                canvas,
                ShopSignSpec(
                    SignAtlasLayers.Z5_SIGN_GVR_PRASADAM_FLOWERS, 0xFFB8540E.toInt(), 0xFF753006.toInt(),
                    0xFFFFE266.toInt(), 0xFFFFF4A8.toInt(),
                    "പ്രസാദം • തുളസിമാല • ഇളനീർ സ്റ്റാൾ", "PRASADAM, FLOWER & COCONUT STALL",
                    "TULASI • JASMINE MALA • NEYYU • TENDER COCONUT", "OPEN 3:30 AM",
                    townBadge = "GURUVAYUR TEMPLE FRONTAGE", malayalamDominant = true
                ),
                malFont, boldEngFont, cleanEngFont
            )
        }
        uploadLayer(SignAtlasLayers.Z5_SIGN_GVR_PRASADAM_FLOWERS)

        drawScaled {
            drawShopFascia(
                canvas,
                ShopSignSpec(
                    SignAtlasLayers.Z5_SIGN_GVR_SILK_GOLD, 0xFF521226.toInt(), 0xFF2D0814.toInt(),
                    0xFFF6CE54.toInt(), 0xFFFFEA92.toInt(),
                    "കൃഷ്ണ കസവ് സിൽക്സ് & ഗോൾഡ്", "KRISHNA KASAVU SILKS & GOLD",
                    "WEDDING PATTTU SAREES • SET MUNDU • 916 TEMPLE GOLD", "Ph: 0487-2554890",
                    townBadge = "GURUVAYUR • OUTER RING", malayalamDominant = false
                ),
                malFont, boldEngFont, cleanEngFont
            )
        }
        uploadLayer(SignAtlasLayers.Z5_SIGN_GVR_SILK_GOLD)

        drawScaled {
            drawShopFascia(
                canvas,
                ShopSignSpec(
                    SignAtlasLayers.Z5_SIGN_CVK_FISH_MARKET, 0xFF0E5E7C.toInt(), 0xFF08394C.toInt(),
                    0xFF8CE4F8.toInt(), 0xFFFFE268.toInt(),
                    "ചാവക്കാട് കടപ്പുറം മത്സ്യ മാർക്കറ്റ്", "CHAVAKKAD COASTAL FISH MARKET",
                    "FRESH AYALA • MATHI • SEER FISH • PRAWNS • CRABS", "HARBOUR AUCTION 5:30 AM",
                    townBadge = "CHAVAKKAD BEACH • NH 66", malayalamDominant = true
                ),
                malFont, boldEngFont, cleanEngFont
            )
        }
        uploadLayer(SignAtlasLayers.Z5_SIGN_CVK_FISH_MARKET)

        drawScaled {
            drawShopFascia(
                canvas,
                ShopSignSpec(
                    SignAtlasLayers.Z5_SIGN_CVK_COASTAL_BAZAAR, 0xFF145C3E.toInt(), 0xFF0A3624.toInt(),
                    0xFFE8C662.toInt(), 0xFFFFEC99.toInt(),
                    "ചാവക്കാട് മസ്ജിദ് റോഡ് ബസാർ & ടെക്സ്റ്റൈൽസ്", "CHAVAKKAD COASTAL BAZAAR",
                    "PERFUMES • DATES • GULF IMPORTS • TEXTILES & SPICES", "Ph: 0487-2507312",
                    townBadge = "CHAVAKKAD TOWN • NH 66", malayalamDominant = true
                ),
                malFont, boldEngFont, cleanEngFont
            )
        }
        uploadLayer(SignAtlasLayers.Z5_SIGN_CVK_COASTAL_BAZAAR)

        drawScaled {
            drawPwdDirectionBoard(
                canvas, malFont, boldEngFont,
                bgCol = 0xFF125A6C.toInt(),
                row1Mal = "ചേറ്റുവ ഫിഷിംഗ് ഹാർബർ & കായൽ പാലം", row1Eng = "CHETTUVA HARBOUR & BACKWATERS BRIDGE",
                row2Mal = "നാട്ടിക ടോൾ പ്ലാസ 12 KM ↓  •  ചാവക്കാട് 4 KM ↑", row2Eng = "NATTIKA TOLL PLAZA • NH 66 COASTAL",
                row3Mal = "ചീനവല • കണ്ടൽക്കാടുകൾ • ബോട്ട് ജെട്ടി", row3Eng = "CHINESE FISHING NETS & MANGROVE ESTUARY"
            )
        }
        uploadLayer(SignAtlasLayers.Z5_SIGN_CHT_HARBOUR_BACKWATERS)

        drawScaled {
            drawPwdDirectionBoard(
                canvas, malFont, boldEngFont,
                bgCol = 0xFF165C48.toInt(),
                row1Mal = "തൃപ്രയാർ ശ്രീരാമ ക്ഷേത്രം & കടവ്", row1Eng = "TRIPRAYAR SREE RAMA TEMPLE & RIVER GHAT",
                row2Mal = "കനോലി കനാൽ പാലം • മീനൂട്ട് ജെട്ടി", row2Eng = "CANOLI CANAL BRIDGE • BOAT JETTY",
                row3Mal = "തൃപ്രയാർ മത്സ്യ സ്റ്റാളുകൾ • NH 66", row3Eng = "RIVERSIDE FISH STALLS & HANDLOOM"
            )
        }
        uploadLayer(SignAtlasLayers.Z5_SIGN_TPR_SRIRAMA_GHAT_FISH)

        drawScaled {
            drawPwdDirectionBoard(
                canvas, malFont, boldEngFont,
                bgCol = 0xFF126337.toInt(),
                row1Mal = "കോട്ടപ്പുറം NW-3 പാലം • കൊടുങ്ങല്ലൂർ", row1Eng = "KOTTAPURAM NW-3 LAGOON BRIDGE • NH 66",
                row2Mal = "മൂത്തകുന്നം • എറണാകുളം ജില്ലാ അതിർത്തി", row2Eng = "MOOTHAKUNNAM • ERNAKULAM BORDER",
                row3Mal = "ദേശീയ ജലപാത 3 • പെരിയാർ കായൽ", row3Eng = "NATIONAL WATERWAY 3 • KOCHI 34 KM ↓"
            )
        }
        uploadLayer(SignAtlasLayers.Z5_SIGN_KTP_NW3_MOOTHAKUNNAM)

        TerminalSignBaker.uploadAllTerminalLayers(
            canvas = canvas,
            malFont = malFont,
            boldEngFont = boldEngFont,
            cleanEngFont = cleanEngFont,
            drawScaled = ::drawScaled,
            uploadLayer = uploadLayer
        )

        drawScaled {
            drawPwdDirectionBoard(
                canvas, malFont, boldEngFont,
                bgCol = 0xFF0E4B8A.toInt(),
                row1Mal = "ഇടതുവശം ചേർന്ന് പോവുക", row1Eng = "↙  KEEP LEFT  •  DIVIDED CARRIAGEWAY",
                row2Mal = "വലതുവശം കയറരുത്", row2Eng = "NH 544 / NH 66  •  DO NOT CROSS MEDIAN",
                row3Mal = "KERALA NHAI", row3Eng = "MINISTRY OF ROAD TRANSPORT"
            )
        }
        uploadLayer(SignAtlasLayers.MEDIAN_SIGN_KEEP_LEFT)

        drawScaled {
            drawPwdDirectionBoard(
                canvas, malFont, boldEngFont,
                bgCol = 0xFF145E32.toInt(),
                row1Mal = "വേഗത പരിധി  •  80 KM/H", row1Eng = "MAXIMUM SPEED LIMIT  80  KM/H",
                row2Mal = "ബസ് / ഹെവി വാഹനങ്ങൾ  65 KM/H", row2Eng = "BUS / HEAVY VEHICLES  65 KM/H • LANE 1-2",
                row3Mal = "6-വരി ദേശീയപാത", row3Eng = "6-LANE NATIONAL HIGHWAY"
            )
        }
        uploadLayer(SignAtlasLayers.MEDIAN_SIGN_SPEED_80)

        drawScaled {
            drawPwdDirectionBoard(
                canvas, malFont, boldEngFont,
                bgCol = 0xFF145E32.toInt(),
                row1Mal = "യു-ടേൺ മുന്നിൽ  100 M", row1Eng = "↶  U-TURN OPENING AHEAD  100 M",
                row2Mal = "വേഗത കുറച്ച് വലതുവരിയിലേക്ക്", row2Eng = "SLOW DOWN & MERGE RIGHT CAREFULLY",
                row3Mal = "മീഡിയൻ ഓപ്പണിംഗ്", row3Eng = "MEDIAN OPENING • CHECK ONCOMING TRAFFIC"
            )
        }
        uploadLayer(SignAtlasLayers.MEDIAN_SIGN_UTURN_AHEAD)

        drawScaled {
            val bg = Paint().apply { color = 0xFFF2C21A.toInt(); style = Paint.Style.FILL }
            canvas.drawRect(0f, 0f, TEX_W.toFloat(), TEX_H.toFloat(), bg)
            val dark = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0xFF181A1F.toInt(); style = Paint.Style.FILL }
            for (k in -1..4) {
                val x = k * 110f
                val path = android.graphics.Path().apply {
                    moveTo(x, 0f)
                    lineTo(x + 54f, 0f)
                    lineTo(x + 125f, TEX_H * 0.5f)
                    lineTo(x + 54f, TEX_H.toFloat())
                    lineTo(x, TEX_H.toFloat())
                    lineTo(x + 71f, TEX_H * 0.5f)
                    close()
                }
                canvas.drawPath(path, dark)
            }
            addSignWeathering(canvas, 9912L)
        }
        uploadLayer(SignAtlasLayers.MEDIAN_SIGN_CHEVRON)
    }

    private fun drawShopFascia(
        canvas: Canvas,
        spec: ShopSignSpec,
        malFont: Typeface,
        boldEngFont: Typeface,
        cleanEngFont: Typeface
    ) {
        val p = Paint(SIGN_PAINT_FLAGS)
        val isLightText = Color.luminance(spec.textCol) > 0.45f
        val shadowCol = if (isLightText) Color.argb(185, 4, 8, 14) else Color.argb(110, 255, 248, 225)

        // Rich gradient background
        p.shader = LinearGradient(0f, 0f, 0f, TEX_H.toFloat(), spec.bgTop, spec.bgBottom, Shader.TileMode.CLAMP)
        canvas.drawRect(0f, 0f, TEX_W.toFloat(), TEX_H.toFloat(), p)
        p.shader = null

        // Premium outer metallic/accent frame and subtle top LED light strip
        p.style = Paint.Style.STROKE
        p.strokeWidth = 3.5f
        p.color = spec.borderCol
        canvas.drawRoundRect(5f, 5f, TEX_W - 5f, 203f, 6f, 6f, p)
        p.strokeWidth = 1.2f
        p.color = Color.argb(120, 255, 255, 255)
        canvas.drawRoundRect(9f, 9f, TEX_W - 9f, 199f, 4f, 4f, p)

        p.style = Paint.Style.FILL
        p.color = 0xFFFFF0C8.toInt()
        canvas.drawRoundRect(22f, 11f, TEX_W - 22f, 15.5f, 2f, 2f, p)
        p.textAlign = Paint.Align.CENTER

        if (spec.malayalamDominant) {
            // Malayalam-dominant regional signage layout with crisp dark header backing
            p.color = Color.argb(105, 4, 8, 16)
            canvas.drawRoundRect(16f, 19f, TEX_W - 16f, 116f, 4f, 4f, p)
            p.color = Color.argb(160, Color.red(spec.borderCol), Color.green(spec.borderCol), Color.blue(spec.borderCol))
            canvas.drawRect(24f, 115f, TEX_W - 24f, 117f, p)

            p.typeface = malFont
            p.isFakeBoldText = true
            p.color = if (isLightText) 0xFFFFF0C2.toInt() else spec.textCol
            p.textSize = 62f
            drawAutoFitText(canvas, spec.malayalamLine, TEX_W * 0.5f, 91f, TEX_W - 34f, p, withShadow = true, shadowCol = shadowCol)
            p.isFakeBoldText = false

            p.typeface = boldEngFont
            p.color = spec.textCol
            p.textSize = 64f
            drawAutoFitText(canvas, spec.englishTitle, TEX_W * 0.5f, 174f, TEX_W - 34f, p, withShadow = true, shadowCol = shadowCol)
        } else {
            // Top Malayalam banner band + bold English commercial header
            p.color = Color.argb(98, 4, 8, 16)
            canvas.drawRoundRect(16f, 19f, TEX_W - 16f, 102f, 4f, 4f, p)
            p.color = Color.argb(160, Color.red(spec.borderCol), Color.green(spec.borderCol), Color.blue(spec.borderCol))
            canvas.drawRect(24f, 101f, TEX_W - 24f, 103f, p)

            p.typeface = malFont
            p.isFakeBoldText = true
            p.color = if (isLightText) 0xFFFFF0C2.toInt() else spec.textCol
            p.textSize = 54f
            drawAutoFitText(canvas, spec.malayalamLine, TEX_W * 0.5f, 78f, TEX_W - 34f, p, withShadow = true, shadowCol = shadowCol)
            p.isFakeBoldText = false

            p.typeface = boldEngFont
            p.color = spec.textCol
            p.textSize = 74f
            drawAutoFitText(canvas, spec.englishTitle, TEX_W * 0.5f, 174f, TEX_W - 34f, p, withShadow = true, shadowCol = shadowCol)
        }

        // Subtitle strip
        p.typeface = cleanEngFont
        p.isFakeBoldText = true
        p.color = if (isLightText) spec.accentCol else spec.textCol
        p.textSize = 19f
        drawAutoFitText(canvas, spec.subtitle, TEX_W * 0.5f, 196f, TEX_W - 44f, p, withShadow = true, shadowCol = shadowCol)
        p.isFakeBoldText = false

        // Bottom phone & local town badge bar
        p.color = Color.argb(145, 4, 8, 14)
        canvas.drawRect(16f, 206f, TEX_W - 16f, TEX_H - 16f, p)
        p.typeface = cleanEngFont
        p.isFakeBoldText = true
        p.color = Color.WHITE
        p.textSize = 20f
        p.textAlign = Paint.Align.LEFT
        drawAutoFitTextLeft(canvas, spec.townBadge, 28f, 233f, (TEX_W - 56f) * 0.58f, p, withShadow = false)
        p.textAlign = Paint.Align.RIGHT
        p.color = if (isLightText) spec.accentCol else 0xFFFFE066.toInt()
        canvas.drawText(spec.phone, TEX_W - 28f, 233f, p)
        p.isFakeBoldText = false
    }

    private fun drawCinemaPoster(
        canvas: Canvas,
        malFont: Typeface,
        boldEngFont: Typeface,
        bgTop: Int,
        bgBot: Int,
        malTitle: String,
        engTitle: String,
        tagline: String,
        accentCol: Int,
        heroTint: Int
    ) {
        val p = Paint(Paint.ANTI_ALIAS_FLAG)
        p.shader = LinearGradient(0f, 0f, TEX_W.toFloat(), TEX_H.toFloat(), bgTop, bgBot, Shader.TileMode.CLAMP)
        canvas.drawRect(0f, 0f, TEX_W.toFloat(), TEX_H.toFloat(), p)
        p.shader = null

        // Dramatic radial burst & stylized painted cinema silhouette artwork (no photo needed)
        p.color = Color.argb(110, Color.red(heroTint), Color.green(heroTint), Color.blue(heroTint))
        for (i in 0 until 14) {
            val a = i * (PI.toFloat() / 7f)
            canvas.drawLine(110f, 128f, 110f + cos(a) * 200f, 128f + sin(a) * 180f, p.apply { strokeWidth = 14f })
        }
        // Stylized dramatic figure & golden palm/temple silhouette on left
        p.style = Paint.Style.FILL
        p.color = Color.argb(220, 22, 16, 18)
        canvas.drawCircle(115f, 92f, 44f, p)
        canvas.drawRoundRect(RectF(56f, 134f, 174f, 248f), 26f, 26f, p)
        p.color = accentCol
        p.style = Paint.Style.STROKE
        p.strokeWidth = 6f
        canvas.drawRect(8f, 8f, TEX_W - 8f, TEX_H - 8f, p)

        // Malayalam cinema title
        p.style = Paint.Style.FILL
        p.textAlign = Paint.Align.CENTER
        p.typeface = malFont
        p.color = accentCol
        p.textSize = 40f
        drawAutoFitText(canvas, malTitle, 335f, 84f, 305f, p)

        // English title
        p.typeface = boldEngFont
        p.color = Color.WHITE
        p.textSize = 54f
        drawAutoFitText(canvas, engTitle, 335f, 154f, 305f, p)

        // Red ribbon
        p.color = 0xFFD61F1F.toInt()
        canvas.drawRect(190f, 174f, TEX_W - 22f, 212f, p)
        p.color = Color.WHITE
        p.textSize = 18f
        drawAutoFitText(canvas, tagline, 340f, 200f, 290f, p)

        p.color = accentCol
        p.textSize = 20f
        canvas.drawText("NOW SHOWING • DOLBY ATMOS", 338f, 238f, p)
        addSignWeathering(canvas, bgTop.toLong())
    }

    private fun drawWallPaintAd(
        canvas: Canvas,
        malFont: Typeface,
        boldEngFont: Typeface,
        bgCol: Int,
        stripeCol: Int,
        malLine: String,
        engLine: String,
        subLine: String
    ) {
        val p = Paint(SIGN_PAINT_FLAGS)
        p.color = bgCol
        canvas.drawRect(0f, 0f, TEX_W.toFloat(), TEX_H.toFloat(), p)
        p.color = stripeCol
        canvas.drawRect(0f, 0f, TEX_W.toFloat(), 44f, p)
        canvas.drawRect(0f, TEX_H - 36f, TEX_W.toFloat(), TEX_H.toFloat(), p)

        p.textAlign = Paint.Align.CENTER
        p.typeface = malFont
        p.isFakeBoldText = true
        p.color = stripeCol
        p.textSize = 36f
        drawAutoFitText(canvas, malLine, TEX_W * 0.5f, 102f, TEX_W - 40f, p, withShadow = false)
        p.isFakeBoldText = false

        p.typeface = boldEngFont
        p.color = 0xFF14110E.toInt()
        p.textSize = 46f
        drawAutoFitText(canvas, engLine, TEX_W * 0.5f, 166f, TEX_W - 40f, p, withShadow = false)

        p.color = Color.WHITE
        p.isFakeBoldText = true
        p.textSize = 20f
        drawAutoFitText(canvas, subLine, TEX_W * 0.5f, TEX_H - 11f, TEX_W - 36f, p, withShadow = false)
        addSignWeathering(canvas, stripeCol.toLong() * 31L)
    }

    private fun drawFlexBanner(
        canvas: Canvas,
        malFont: Typeface,
        boldEngFont: Typeface,
        bgA: Int,
        bgB: Int,
        malLine: String,
        engLine: String,
        subLine: String
    ) {
        val p = Paint(SIGN_PAINT_FLAGS)
        p.shader = LinearGradient(0f, 0f, TEX_W.toFloat(), TEX_H.toFloat(), bgA, bgB, Shader.TileMode.CLAMP)
        canvas.drawRect(0f, 0f, TEX_W.toFloat(), TEX_H.toFloat(), p)
        p.shader = null

        p.style = Paint.Style.STROKE
        p.strokeWidth = 7f
        p.color = 0xFFFFE169.toInt()
        canvas.drawRect(10f, 10f, TEX_W - 10f, TEX_H - 10f, p)

        p.style = Paint.Style.FILL
        p.textAlign = Paint.Align.CENTER
        p.typeface = malFont
        p.isFakeBoldText = true
        p.color = 0xFFFFF49C.toInt()
        p.textSize = 38f
        drawAutoFitText(canvas, malLine, TEX_W * 0.5f, 82f, TEX_W - 44f, p)
        p.isFakeBoldText = false

        p.typeface = boldEngFont
        p.color = Color.WHITE
        p.textSize = 44f
        drawAutoFitText(canvas, engLine, TEX_W * 0.5f, 152f, TEX_W - 44f, p)

        p.color = 0xFFFFEBAA.toInt()
        p.textSize = 22f
        drawAutoFitText(canvas, subLine, TEX_W * 0.5f, 212f, TEX_W - 44f, p)
        addSignWeathering(canvas, bgA.toLong() xor bgB.toLong())
    }

    private fun drawBusRouteBoard(
        canvas: Canvas,
        malFont: Typeface,
        boldEngFont: Typeface,
        isKsrtc: Boolean,
        malRoute: String,
        engRoute: String,
        stops: String
    ) {
        val p = Paint(SIGN_PAINT_FLAGS)
        p.color = if (isKsrtc) 0xFFB81E1E.toInt() else 0xFF16528A.toInt()
        canvas.drawRect(0f, 0f, TEX_W.toFloat(), TEX_H.toFloat(), p)
        p.color = if (isKsrtc) 0xFFF2C830.toInt() else 0xFFFFFFFF.toInt()
        canvas.drawRect(0f, 0f, TEX_W.toFloat(), 66f, p)

        p.textAlign = Paint.Align.CENTER
        p.typeface = boldEngFont
        p.color = if (isKsrtc) 0xFF6B0909.toInt() else 0xFF0A2E54.toInt()
        p.textSize = 39f
        drawAutoFitText(canvas, engRoute, TEX_W * 0.5f, 47f, TEX_W - 34f, p, withShadow = false)

        p.typeface = malFont
        p.isFakeBoldText = true
        p.color = Color.WHITE
        p.textSize = 32f
        drawAutoFitText(canvas, malRoute, TEX_W * 0.5f, 134f, TEX_W - 34f, p)
        p.isFakeBoldText = false

        p.typeface = boldEngFont
        p.color = 0xFFFFEEAA.toInt()
        p.textSize = 25f
        drawAutoFitText(canvas, stops, TEX_W * 0.5f, 206f, TEX_W - 34f, p)

        addSignWeathering(canvas, if (isKsrtc) 101L else 202L)
    }

    private fun drawPwdDirectionBoard(
        canvas: Canvas,
        malFont: Typeface,
        boldEngFont: Typeface,
        bgCol: Int,
        row1Mal: String, row1Eng: String,
        row2Mal: String, row2Eng: String,
        row3Mal: String, row3Eng: String
    ) {
        val p = Paint(SIGN_PAINT_FLAGS)
        p.color = bgCol
        canvas.drawRect(0f, 0f, TEX_W.toFloat(), TEX_H.toFloat(), p)

        p.style = Paint.Style.STROKE
        p.strokeWidth = 7f
        p.color = Color.WHITE
        canvas.drawRoundRect(RectF(9f, 9f, TEX_W - 9f, TEX_H - 9f), 12f, 12f, p)

        p.style = Paint.Style.FILL
        p.color = Color.argb(120, 255, 255, 255)
        canvas.drawRect(22f, 90f, TEX_W - 22f, 92.5f, p)
        canvas.drawRect(22f, 168f, TEX_W - 22f, 170.5f, p)

        val rows = listOf(
            Triple(row1Mal, row1Eng, 50f),
            Triple(row2Mal, row2Eng, 128f),
            Triple(row3Mal, row3Eng, 206f)
        )
        p.textAlign = Paint.Align.LEFT
        for ((mal, eng, yMid) in rows) {
            p.typeface = malFont
            p.isFakeBoldText = true
            p.color = 0xFFFFF4B8.toInt()
            p.textSize = 25f
            drawAutoFitTextLeft(canvas, mal, 28f, yMid - 4f, TEX_W - 56f, p)
            p.isFakeBoldText = false
            p.typeface = boldEngFont
            p.color = Color.WHITE
            p.textSize = 29f
            drawAutoFitTextLeft(canvas, eng, 28f, yMid + 29f, TEX_W - 56f, p)
        }
        addSignWeathering(canvas, bgCol.toLong() + 909L)
    }

    private fun fitTextToWidth(text: String, maxW: Float, paint: Paint) {
        paint.textScaleX = 1.0f
        var scaleX = 1.0f
        while (scaleX > 0.82f && paint.measureText(text) > maxW) {
            scaleX -= 0.04f
            paint.textScaleX = scaleX
        }
        var sz = paint.textSize
        while (sz > 14f && paint.measureText(text) > maxW) {
            sz -= 1.5f
            paint.textSize = sz
        }
    }

    private fun drawTextWithCrispShadow(
        canvas: Canvas,
        text: String,
        x: Float,
        y: Float,
        paint: Paint,
        withShadow: Boolean,
        shadowCol: Int
    ) {
        if (withShadow) {
            val origCol = paint.color
            paint.color = shadowCol
            canvas.drawText(text, x + 1.5f, y + 2.0f, paint)
            paint.color = origCol
        }
        canvas.drawText(text, x, y, paint)
    }

    private fun drawAutoFitText(
        canvas: Canvas,
        text: String,
        cx: Float,
        y: Float,
        maxW: Float,
        paint: Paint,
        withShadow: Boolean = true,
        shadowCol: Int = Color.argb(175, 4, 8, 14)
    ) {
        fitTextToWidth(text, maxW, paint)
        drawTextWithCrispShadow(canvas, text, cx, y, paint, withShadow, shadowCol)
        paint.textScaleX = 1.0f
    }

    private fun drawAutoFitTextLeft(
        canvas: Canvas,
        text: String,
        x: Float,
        y: Float,
        maxW: Float,
        paint: Paint,
        withShadow: Boolean = true,
        shadowCol: Int = Color.argb(175, 4, 8, 14)
    ) {
        fitTextToWidth(text, maxW, paint)
        drawTextWithCrispShadow(canvas, text, x, y, paint, withShadow, shadowCol)
        paint.textScaleX = 1.0f
    }

    private fun addSignWeathering(canvas: Canvas, seed: Long) {
        val p = Paint(Paint.ANTI_ALIAS_FLAG)
        // Clean corner mounting bolts only (avoid streaking across sign text)
        p.style = Paint.Style.FILL
        p.color = Color.argb(145, 58, 38, 24)
        for ((bx, by) in listOf(15f to 15f, TEX_W - 15f to 15f, 15f to TEX_H - 15f, TEX_W - 15f to TEX_H - 15f)) {
            canvas.drawCircle(bx, by, 4.5f, p)
        }
    }

    /**
     * Builds all 3D signboard, cinema hoarding, hanging flex banner, wall paint ad, bus route board,
     * and festive street flag models rendered with the SIGNS_AND_POSTERS texture array.
     */
    fun buildAllSignModels(): Map<String, SceneryModelAsset> {
        val out = LinkedHashMap<String, SceneryModelAsset>(96)

        // 1. Shopfront illuminated/fluorescent fascia boxes (0..17, 32..51, Zone 1 & Zone 2/3 shops)
        val fasciaLayers = (0..17).toList() + (32..51).toList() + listOf(
            SignAtlasLayers.GHAT_MALL, SignAtlasLayers.GHAT_COURT, SignAtlasLayers.GHAT_TEA,
            SignAtlasLayers.GHAT_VIEW, SignAtlasLayers.GHAT_CINEMA,
            SignAtlasLayers.Z1_SIGN_MANIKANDANAL_THATTUKADA,
            SignAtlasLayers.Z1_SIGN_MANIKANDANAL_AUTO,
            SignAtlasLayers.Z1_HOARDING_SWARAJ_SILKS,
            SignAtlasLayers.Z1_HOARDING_SWARAJ_GOLD,
            SignAtlasLayers.Z2_SIGN_MANNUTHY_HOSPITAL,
            SignAtlasLayers.Z2_SIGN_MANNUTHY_TYRES,
            SignAtlasLayers.Z2_SIGN_KUTHIRAN_TEA_STALL,
            SignAtlasLayers.Z2_SIGN_KUTHIRAN_FOREST_GHAT,
            SignAtlasLayers.Z3_SIGN_OLLUR_CHURCH_TOWN,
            SignAtlasLayers.Z3_SIGN_OLLUR_BAKERY,
            SignAtlasLayers.Z3_SIGN_PALIYEKKARA_TOLL_ADMIN,
            SignAtlasLayers.Z3_SIGN_PALIYEKKARA_HIGHWAY_HOTEL,
            SignAtlasLayers.Z3_SIGN_CHALAKUDY_TIMBER_YARD,
            SignAtlasLayers.Z3_HOARDING_NH544_FURNITURE_TILES,
            SignAtlasLayers.Z4_SIGN_WKY_BAKERY_COOLBAR,
            SignAtlasLayers.Z4_SIGN_WKY_THATTUKADA,
            SignAtlasLayers.Z4_SIGN_WKY_MILMA_BOOTH,
            SignAtlasLayers.Z4_SIGN_SRR_JUNCTION_LODGE,
            SignAtlasLayers.Z5_SIGN_GVR_PILGRIM_LODGE,
            SignAtlasLayers.Z5_SIGN_GVR_PRASADAM_FLOWERS,
            SignAtlasLayers.Z5_SIGN_GVR_SILK_GOLD,
            SignAtlasLayers.Z5_SIGN_CVK_FISH_MARKET,
            SignAtlasLayers.Z5_SIGN_CVK_COASTAL_BAZAAR,
            SignAtlasLayers.Z5_SIGN_CHT_HARBOUR_BACKWATERS,
            SignAtlasLayers.Z5_SIGN_TPR_SRIRAMA_GHAT_FISH,
            SignAtlasLayers.Z5_SIGN_KTP_NW3_MOOTHAKUNNAM
        )
        for (layer in fasciaLayers) {
            val isLit = (layer % 3 != 2)
            val flags = if (isLit) SceneryMatFlags.EMISSIVE_SIGN else SceneryMatFlags.GLOSSY_METAL
            val mat = SceneryMatFlags.packMat(layer, flags)
            val mb = SceneryMeshBuilder(48, 36)
            mb.addTexturedBox(
                -3.1f, 0f, -0.12f,
                3.1f, 1.35f, 0.12f,
                matFront = mat, matBack = mat, matLeft = mat, matRight = mat, matTop = mat, matBottom = mat
            )
            val lod0 = mb.build()
            out[shopFasciaModelId(layer)] = SceneryModelAsset(
                id = shopFasciaModelId(layer),
                atlasGroup = SceneryAtlasGroup.SIGNS_AND_POSTERS,
                halfX = 3.2f, halfZ = 0.25f, heightY = 1.4f,
                lod0 = lod0, lod1 = lod0,
                lod0MaxDist = 140f, lod1MaxDist = 260f, maxDrawDist = 300f
            )

            val streetMat = SceneryMatFlags.packMat(layer, SceneryMatFlags.EMISSIVE_SIGN)
            val fascia = SceneryMeshBuilder(24, 12)
            fascia.addTexturedBox(
                -3.1f, 0f, -0.07f, 3.1f, STREET_FASCIA_HEIGHT_M, 0.07f,
                streetMat, aoBottom = 1f
            )
            val streetMesh = fascia.build()
            val streetId = streetFasciaModelId(layer)
            out[streetId] = SceneryModelAsset(
                id = streetId,
                atlasGroup = SceneryAtlasGroup.SIGNS_AND_POSTERS,
                halfX = 3.1f, halfZ = 0.07f, heightY = STREET_FASCIA_HEIGHT_M,
                lod0 = streetMesh, lod1 = streetMesh,
                lod0MaxDist = 145f, lod1MaxDist = 245f, maxDrawDist = 280f
            )
        }

        // 2. Freestanding Kerala PWD Direction Boards & Flex Sign Hoardings on twin metal posts
        val boardLayers = listOf(
            SignAtlasLayers.BUS_BOARD_KSRTC_THRISSUR,
            SignAtlasLayers.BUS_BOARD_PRIVATE_GVR,
            SignAtlasLayers.DIR_BOARD_THRISSUR_ROUND,
            SignAtlasLayers.DIR_BOARD_SHORANUR_WKY,
            SignAtlasLayers.DIR_BOARD_GURUVAYUR_TPR,
            SignAtlasLayers.DIR_BOARD_NH544_PALAKKAD,
            SignAtlasLayers.SIGN_GOVT_HIGH_SCHOOL,
            SignAtlasLayers.SIGN_BUS_PARCEL_CARGO,
            SignAtlasLayers.BANNER_POORAM_FESTIVAL,
            SignAtlasLayers.BANNER_ONAM_OFFER,
            SignAtlasLayers.BANNER_CIVIC_RALLY,
            SignAtlasLayers.BANNER_TEMPLE_UTSAVA,
            SignAtlasLayers.Z2_SIGN_MANNUTHY_AGRI_UNIV,
            SignAtlasLayers.Z2_SIGN_KUTHIRAN_TUNNEL_CAUTION,
            SignAtlasLayers.Z2_SIGN_KUTHIRAN_FOREST_GHAT,
            SignAtlasLayers.Z3_SIGN_OLLUR_CHURCH_TOWN,
            SignAtlasLayers.Z3_SIGN_PALIYEKKARA_TOLL_ADMIN,
            SignAtlasLayers.Z3_SIGN_PALIYEKKARA_LORRY_BAY,
            SignAtlasLayers.Z3_SIGN_KODAKARA_JUNCTION,
            SignAtlasLayers.Z3_SIGN_CHALAKUDY_BUS_BAY,
            SignAtlasLayers.Z3_SIGN_KURUMALI_CHALAKUDY_RIVER,
            SignAtlasLayers.Z4_SIGN_WKY_AUTO_BUS_STOP,
            SignAtlasLayers.Z4_SIGN_SRR_JUNCTION_STATION,
            SignAtlasLayers.Z4_SIGN_SRR_RAIL_QUARTERS_YARD,
            SignAtlasLayers.Z4_SIGN_KOLE_WETLANDS_ENAMAVU,
            SignAtlasLayers.Z4_SIGN_KOLE_SH75_RAIL_VIADUCT,
            SignAtlasLayers.Z5_SIGN_GVR_EAST_NADA_TEMPLE,
            SignAtlasLayers.Z5_SIGN_CHT_HARBOUR_BACKWATERS,
            SignAtlasLayers.Z5_SIGN_TPR_SRIRAMA_GHAT_FISH,
            SignAtlasLayers.Z5_SIGN_KTP_NW3_MOOTHAKUNNAM
        ) + (52..63).toList() + (64..73).toList()
        for (layer in boardLayers) {
            val mat = SceneryMatFlags.packMat(layer, SceneryMatFlags.GLOSSY_METAL)
            val mb = SceneryMeshBuilder(64, 48)
            mb.addTexturedBox(
                -1.60f, 2.10f, -0.08f,
                1.60f, 3.65f, 0.08f,
                matFront = mat, matBack = mat, matLeft = mat, matRight = mat, matTop = mat, matBottom = mat
            )
            mb.addTexturedBox(-1.28f, -0.25f, -0.06f, -1.16f, 2.15f, 0.06f, mat, uScaleFront = 0.05f, vScaleFront = 0.05f)
            mb.addTexturedBox(1.16f, -0.25f, -0.06f, 1.28f, 2.15f, 0.06f, mat, uScaleFront = 0.05f, vScaleFront = 0.05f)
            val lod0 = mb.build()
            out[freestandingBoardModelId(layer)] = SceneryModelAsset(
                id = freestandingBoardModelId(layer),
                atlasGroup = SceneryAtlasGroup.SIGNS_AND_POSTERS,
                halfX = 1.65f, halfZ = 0.25f, heightY = 3.7f,
                lod0 = lod0, lod1 = lod0,
                lod0MaxDist = 140f, lod1MaxDist = 250f, maxDrawDist = 280f
            )
        }

        // 2b. Wide Twin-Post Town Hanging Flex Banners (festival / temple utsava / civic)
        for (layer in listOf(
            SignAtlasLayers.BANNER_POORAM_FESTIVAL,
            SignAtlasLayers.BANNER_ONAM_OFFER,
            SignAtlasLayers.BANNER_CIVIC_RALLY,
            SignAtlasLayers.BANNER_TEMPLE_UTSAVA,
            SignAtlasLayers.Z3_HOARDING_NH544_FURNITURE_TILES
        )) {
            val mat = SceneryMatFlags.packMat(layer, SceneryMatFlags.OPAQUE_MATTE)
            val mb = SceneryMeshBuilder(64, 48)
            mb.addTexturedBox(-2.25f, 2.35f, -0.06f, 2.25f, 3.75f, 0.06f, mat)
            mb.addTexturedBox(-2.12f, -0.25f, -0.05f, -2.02f, 3.85f, 0.05f, mat, uScaleFront = 0.05f, vScaleFront = 0.05f)
            mb.addTexturedBox(2.02f, -0.25f, -0.05f, 2.12f, 3.85f, 0.05f, mat, uScaleFront = 0.05f, vScaleFront = 0.05f)
            val lod0 = mb.build()
            out[hangingBannerModelId(layer)] = SceneryModelAsset(
                id = hangingBannerModelId(layer),
                atlasGroup = SceneryAtlasGroup.SIGNS_AND_POSTERS,
                halfX = 2.30f, halfZ = 0.20f, heightY = 3.9f,
                lod0 = lod0, lod1 = lod0,
                lod0MaxDist = 145f, lod1MaxDist = 260f, maxDrawDist = 295f
            )
        }

        // 3. Large Cinema Poster Hoardings (5.6m x 2.65m), Side Wall Paint Ad Plates & Highway Flex Hoardings
        for (layer in listOf(
            SignAtlasLayers.POSTER_CINEMA_ACTION,
            SignAtlasLayers.POSTER_CINEMA_DRAMA,
            SignAtlasLayers.BANNER_POORAM_FESTIVAL,
            SignAtlasLayers.BANNER_ONAM_OFFER,
            SignAtlasLayers.BANNER_CIVIC_RALLY,
            SignAtlasLayers.BANNER_TEMPLE_UTSAVA,
            SignAtlasLayers.WALL_AD_CEMENT_TILES,
            SignAtlasLayers.WALL_AD_JEWEL_SAREE,
            SignAtlasLayers.WALL_AD_KERALA_COIR,
            SignAtlasLayers.WALL_AD_AYURVEDA_OIL,
            SignAtlasLayers.Z1_SIGN_SAKTHAN_MAIN,
            SignAtlasLayers.Z1_SIGN_SAKTHAN_BAYS,
            SignAtlasLayers.Z1_SIGN_VADAKKE_STAND,
            SignAtlasLayers.Z1_SIGN_THRISSUR_CENTRAL,
            SignAtlasLayers.Z1_HOARDING_SWARAJ_SILKS,
            SignAtlasLayers.Z1_HOARDING_SWARAJ_GOLD,
            SignAtlasLayers.Z2_SIGN_MANNUTHY_HOSPITAL,
            SignAtlasLayers.Z2_SIGN_MANNUTHY_TYRES,
            SignAtlasLayers.Z3_SIGN_PALIYEKKARA_HIGHWAY_HOTEL,
            SignAtlasLayers.Z3_SIGN_CHALAKUDY_BUS_BAY,
            SignAtlasLayers.Z3_HOARDING_NH544_FURNITURE_TILES
        )) {
            val mat = SceneryMatFlags.packMat(layer, SceneryMatFlags.EMISSIVE_SIGN)
            val mb = SceneryMeshBuilder(48, 36)
            mb.addTexturedBox(
                -2.80f, 0f, -0.10f,
                2.80f, 2.65f, 0.10f,
                matFront = mat, matBack = mat, matLeft = mat, matRight = mat, matTop = mat, matBottom = mat
            )
            val lod0 = mb.build()
            out[cinemaHoardingModelId(layer)] = SceneryModelAsset(
                id = cinemaHoardingModelId(layer),
                atlasGroup = SceneryAtlasGroup.SIGNS_AND_POSTERS,
                halfX = 2.85f, halfZ = 0.15f, heightY = 2.7f,
                lod0 = lod0, lod1 = lod0,
                lod0MaxDist = 160f, lod1MaxDist = 280f, maxDrawDist = 330f
            )
        }

        // 4. Bus Stop Route & Terminal/Railway Boards
        for (layer in listOf(
            SignAtlasLayers.BUS_BOARD_KSRTC_THRISSUR,
            SignAtlasLayers.BUS_BOARD_PRIVATE_GVR,
            SignAtlasLayers.SIGN_BUS_PARCEL_CARGO,
            SignAtlasLayers.Z1_SIGN_SAKTHAN_MAIN,
            SignAtlasLayers.Z1_SIGN_SAKTHAN_BAYS,
            SignAtlasLayers.Z1_SIGN_VADAKKE_STAND,
            SignAtlasLayers.Z1_SIGN_THRISSUR_CENTRAL,
            SignAtlasLayers.Z1_SIGN_RAIL_PLATFORM,
            SignAtlasLayers.Z3_SIGN_CHALAKUDY_BUS_BAY
        )) {
            val mat = SceneryMatFlags.packMat(layer, SceneryMatFlags.EMISSIVE_SIGN)
            val mb = SceneryMeshBuilder(32, 24)
            mb.addTexturedBox(-2.0f, 0f, -0.07f, 2.0f, 0.92f, 0.07f, mat)
            val lod0 = mb.build()
            out[busStopBoardModelId(layer)] = SceneryModelAsset(
                id = busStopBoardModelId(layer),
                atlasGroup = SceneryAtlasGroup.SIGNS_AND_POSTERS,
                halfX = 2.05f, halfZ = 0.12f, heightY = 0.95f,
                lod0 = lod0, lod1 = lod0,
                lod0MaxDist = 130f, lod1MaxDist = 240f, maxDrawDist = 260f
            )
        }

        // 5. Festive Kerala Street Flag Poles (Red, Blue, Saffron generic community flags — no real party logos)
        val flagSpecs = listOf(
            MODEL_FESTIVE_FLAG_POLE_RED to SignAtlasLayers.BANNER_POORAM_FESTIVAL,
            MODEL_FESTIVE_FLAG_POLE_BLUE to SignAtlasLayers.BANNER_CIVIC_RALLY,
            MODEL_FESTIVE_FLAG_POLE_SAFFRON to SignAtlasLayers.BANNER_TEMPLE_UTSAVA
        )
        for ((id, layer) in flagSpecs) {
            val mat = SceneryMatFlags.packMat(layer, SceneryMatFlags.OPAQUE_MATTE)
            val mb = SceneryMeshBuilder(48, 36)
            // Slender bamboo/steel pole 3.6m tall sunk 25cm into ground
            mb.addTexturedBox(-0.03f, -0.25f, -0.03f, 0.03f, 3.65f, 0.03f, mat, uScaleFront = 0.06f, vScaleFront = 0.06f)
            // Fluttering flag cloth with vertex wind sway
            mb.addQuad(
                0.03f, 2.90f, 0f, 0.1f, 0.9f, 0.88f, 0.05f,
                0.98f, 2.86f, 0.06f, 0.9f, 0.9f, 0.95f, 0.85f,
                0.96f, 3.58f, 0.04f, 0.9f, 0.1f, 1.0f, 0.85f,
                0.03f, 3.60f, 0f, 0.1f, 0.1f, 0.92f, 0.05f,
                0f, 0f, 1f, mat
            )
            mb.addQuad(
                0.98f, 2.86f, 0.06f, 0.9f, 0.9f, 0.95f, 0.85f,
                0.03f, 2.90f, 0f, 0.1f, 0.9f, 0.88f, 0.05f,
                0.03f, 3.60f, 0f, 0.1f, 0.1f, 0.92f, 0.05f,
                0.96f, 3.58f, 0.04f, 0.9f, 0.1f, 1.0f, 0.85f,
                0f, 0f, -1f, mat
            )
            val lod0 = mb.build()
            out[id] = SceneryModelAsset(
                id = id,
                atlasGroup = SceneryAtlasGroup.SIGNS_AND_POSTERS,
                halfX = 0.6f, halfZ = 0.25f, heightY = 3.7f,
                lod0 = lod0, lod1 = lod0,
                lod0MaxDist = 110f, lod1MaxDist = 190f, maxDrawDist = 210f
            )
        }

        out.putAll(TerminalSignBaker.buildAllTerminalSignModels())
        return out
    }
}
