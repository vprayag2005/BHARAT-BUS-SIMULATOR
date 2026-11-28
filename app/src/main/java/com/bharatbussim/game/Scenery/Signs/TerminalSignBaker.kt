package com.bharatbussim.game.scenery.signs

import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Shader
import android.graphics.Typeface
import com.bharatbussim.game.scenery.SceneryAtlasGroup
import com.bharatbussim.game.scenery.SceneryMatFlags
import com.bharatbussim.game.scenery.SceneryMeshBuilder
import com.bharatbussim.game.scenery.SceneryModelAsset

/**
 * Unique bilingual (Malayalam + English) signage layers (110..139) dedicated to the
 * 7 Thrissur district bus terminals. Nothing is shared between terminal gateway,
 * route directory, or LED/info boards; every text string is real, legible, and verified.
 */
internal object TerminalSignLayers {
    // 7 Unique Gateway Name Boards (110..116)
    const val TERM_GATE_TRIPRAYAR = 110
    const val TERM_GATE_CHAVAKKAD = 111
    const val TERM_GATE_CHALAKUDY = 112
    const val TERM_GATE_GURUVAYUR = 113
    const val TERM_GATE_SAKTHAN = 114
    const val TERM_GATE_VADAKKE = 115
    const val TERM_GATE_SHORANUR = 116

    // 7 Unique Route & Bay Directory Boards (117..123)
    const val TERM_ROUTES_TRIPRAYAR = 117
    const val TERM_ROUTES_CHAVAKKAD = 118
    const val TERM_ROUTES_CHALAKUDY = 119
    const val TERM_ROUTES_GURUVAYUR = 120
    const val TERM_ROUTES_SAKTHAN = 121
    const val TERM_ROUTES_VADAKKE = 122
    const val TERM_ROUTES_SHORANUR = 123

    // 7 Unique Digital LED Departure / Enquiry / Local Specialty Boards (124..130)
    const val TERM_INFO_TRIPRAYAR = 124
    const val TERM_INFO_CHAVAKKAD = 125
    const val TERM_INFO_CHALAKUDY = 126
    const val TERM_INFO_GURUVAYUR = 127
    const val TERM_INFO_SAKTHAN = 128
    const val TERM_INFO_VADAKKE = 129
    const val TERM_INFO_SHORANUR = 130

    // 9 Bilingual Operational, Gate & Facility Boards (131..139)
    const val TERM_ENTRY_BOARD = 131
    const val TERM_EXIT_BOARD = 132
    const val TERM_ENQUIRY_TIMEKEEPER = 133
    const val TERM_WAITING_HALL_TICKET = 134
    const val TERM_TOILETS_WATER = 135
    const val TERM_RULES_BOARD = 136
    const val TERM_AUTO_TAXI_STAND = 137
    const val TERM_TWO_WHEELER_PARKING = 138
    const val TERM_FOB_RAIL_LINK = 139

    const val FIRST_LAYER = 110
    const val TOTAL_LAYERS_WITH_TERMINALS = 140
}

private data class GatewayBoardSpec(
    val layer: Int,
    val bgTop: Int,
    val bgBottom: Int,
    val accentBar: Int,
    val borderCol: Int,
    val malTitle: String,
    val engTitle: String,
    val subLine: String,
    val motifStyle: Int, // 0=temple gold, 1=coastal wave, 2=river steel, 3=gopuram brass, 4=municipal royal, 5=brick heritage, 6=rail yellow
    val textCol: Int = Color.WHITE
)

private data class RouteBoardSpec(
    val layer: Int,
    val headerBg: Int,
    val bodyBg: Int,
    val headerText: Int,
    val headerMal: String,
    val headerEng: String,
    val row1: String,
    val row2: String,
    val row3: String
)

private data class LedInfoSpec(
    val layer: Int,
    val frameCol: Int,
    val ledTint: Int,
    val headerMal: String,
    val headerEng: String,
    val line1: String,
    val line2: String,
    val line3: String
)

internal object TerminalSignBaker {

    private const val TEX_W = 512
    private const val TEX_H = 256
    private const val PAINT_FLAGS =
        Paint.ANTI_ALIAS_FLAG or Paint.SUBPIXEL_TEXT_FLAG or Paint.LINEAR_TEXT_FLAG

    fun gatewayBoardModelId(layer: Int): String = "sign_fascia_term_gate_L$layer"
    fun routeBoardModelId(layer: Int): String = "sign_busboard_term_route_L$layer"
    fun ledBoardModelId(layer: Int): String = "sign_fascia_term_led_L$layer"
    fun freestandingFacilityModelId(layer: Int): String = "sign_board_term_fac_L$layer"

    private val GATEWAY_SPECS = listOf(
        GatewayBoardSpec(
            layer = TerminalSignLayers.TERM_GATE_TRIPRAYAR,
            bgTop = 0xFF7A2612.toInt(), bgBottom = 0xFF471308.toInt(),
            accentBar = 0xFFF4C542.toInt(), borderCol = 0xFFFFDF7E.toInt(),
            malTitle = "തൃപ്രയാർ ബസ് സ്റ്റാൻഡ്",
            engTitle = "TRIPRAYAR BUS STAND",
            subLine = "RIVERSIDE TERMINAL • BAYS 1-4 • NH 66 CANOLI CANAL",
            motifStyle = 0
        ),
        GatewayBoardSpec(
            layer = TerminalSignLayers.TERM_GATE_CHAVAKKAD,
            bgTop = 0xFF0B5C8E.toInt(), bgBottom = 0xFF063252.toInt(),
            accentBar = 0xFF7BE4FF.toInt(), borderCol = 0xFFEAF9FF.toInt(),
            malTitle = "ചാവക്കാട് ബസ് സ്റ്റാൻഡ്",
            engTitle = "CHAVAKKAD BUS STAND",
            subLine = "COASTAL MUNICIPAL TERMINAL • BAYS 1-6 • NH 66",
            motifStyle = 1
        ),
        GatewayBoardSpec(
            layer = TerminalSignLayers.TERM_GATE_CHALAKUDY,
            bgTop = 0xFF125A3C.toInt(), bgBottom = 0xFF0A3322.toInt(),
            accentBar = 0xFFE8B938.toInt(), borderCol = 0xFFF2E6B8.toInt(),
            malTitle = "ചാലക്കുടി ബസ് സ്റ്റാൻഡ്",
            engTitle = "CHALAKUDY BUS STAND",
            subLine = "KSRTC BAYS 1-4 • PRIVATE BAYS 5-8 • ATHIRAPPILLY GATEWAY",
            motifStyle = 2
        ),
        GatewayBoardSpec(
            layer = TerminalSignLayers.TERM_GATE_GURUVAYUR,
            bgTop = 0xFF8C1C14.toInt(), bgBottom = 0xFF4D0D08.toInt(),
            accentBar = 0xFFFFCF3E.toInt(), borderCol = 0xFFFFE585.toInt(),
            malTitle = "ഗുരുവായൂർ ബസ് സ്റ്റാൻഡ്",
            engTitle = "GURUVAYUR BUS STAND",
            subLine = "PILGRIM CENTRAL TERMINAL • BAYS 1-10 • EAST NADA",
            motifStyle = 3
        ),
        GatewayBoardSpec(
            layer = TerminalSignLayers.TERM_GATE_SAKTHAN,
            bgTop = 0xFF143C7C.toInt(), bgBottom = 0xFF0B224B.toInt(),
            accentBar = 0xFFF2C230.toInt(), borderCol = 0xFFFFFFFF.toInt(),
            malTitle = "ശക്തൻ തമ്പുരാൻ ബസ് സ്റ്റാൻഡ്",
            engTitle = "SAKTHAN THAMPURAN BUS STAND",
            subLine = "THRISSUR MUNICIPAL HUB • BLOCKS A-C • BAYS 1-8",
            motifStyle = 4
        ),
        GatewayBoardSpec(
            layer = TerminalSignLayers.TERM_GATE_VADAKKE,
            bgTop = 0xFF7D2A1C.toInt(), bgBottom = 0xFF4A180F.toInt(),
            accentBar = 0xFFE5CFA0.toInt(), borderCol = 0xFFF7EAD0.toInt(),
            malTitle = "വടക്കേ ബസ് സ്റ്റാൻഡ്",
            engTitle = "VADAKKE BUS STAND",
            subLine = "THRISSUR NORTH HUB • SWARAJ ROUND • BAYS 1-8",
            motifStyle = 5
        ),
        GatewayBoardSpec(
            layer = TerminalSignLayers.TERM_GATE_SHORANUR,
            bgTop = 0xFF283440.toInt(), bgBottom = 0xFF151C24.toInt(),
            accentBar = 0xFFF4C424.toInt(), borderCol = 0xFFF4C424.toInt(),
            malTitle = "ഷൊർണ്ണൂർ ബസ് സ്റ്റാൻഡ്",
            engTitle = "SHORANUR BUS STAND",
            subLine = "RAILWAY INTERCHANGE TERMINAL • BAYS 1-6 • SRR FOB LINK",
            motifStyle = 6
        )
    )

    private val ROUTE_SPECS = listOf(
        RouteBoardSpec(
            TerminalSignLayers.TERM_ROUTES_TRIPRAYAR,
            headerBg = 0xFFF4C542.toInt(), bodyBg = 0xFF5A1A0E.toInt(), headerText = 0xFF3A0E06.toInt(),
            headerMal = "തൃപ്രയാർ ബേ & റൂട്ട് വിവരങ്ങൾ",
            headerEng = "TRIPRAYAR BAYS 1-4 • ROUTE DIRECTORY",
            row1 = "BAY 1: THRISSUR • KANJANI   |   BAY 2: GURUVAYUR • CHAVAKKAD",
            row2 = "BAY 3: KODUNGALLUR • KOCHI  |   BAY 4: VALAPPAD • NATTIKA",
            row3 = "FIRST BUS 5:15 AM • LAST BUS 10:30 PM • ONE-WAY ENTRY/EXIT"
        ),
        RouteBoardSpec(
            TerminalSignLayers.TERM_ROUTES_CHAVAKKAD,
            headerBg = 0xFF7BE4FF.toInt(), bodyBg = 0xFF093A5C.toInt(), headerText = 0xFF052238.toInt(),
            headerMal = "ചാവക്കാട് ബേ & റൂട്ട് വിവരങ്ങൾ",
            headerEng = "CHAVAKKAD BAYS 1-6 • COASTAL ROUTES",
            row1 = "BAY 1-2: THRISSUR • GURUVAYUR  |  BAY 3-4: KOZHIKODE • PONNANI",
            row2 = "BAY 5: KODUNGALLUR • ERNAKULAM |  BAY 6: CHETTUVA • KUNNAMKULAM",
            row3 = "ENQUIRY DESK AT NORTH BLOCK • NH 66 COASTAL EXPRESS"
        ),
        RouteBoardSpec(
            TerminalSignLayers.TERM_ROUTES_CHALAKUDY,
            headerBg = 0xFFE8B938.toInt(), bodyBg = 0xFF0F402A.toInt(), headerText = 0xFF0A2618.toInt(),
            headerMal = "ചാലക്കുടി KSRTC (1-4) & പ്രൈവറ്റ് (5-8)",
            headerEng = "CHALAKUDY BAYS 1-8 • KSRTC & PRIVATE",
            row1 = "KSRTC 1-2: THRISSUR • PALAKKAD | KSRTC 3-4: ERNAKULAM • TVM",
            row2 = "PVT 5-6: ATHIRAPPILLY • MALA   | PVT 7-8: KODAKARA • IRINJALAKUDA",
            row3 = "ATHIRAPPILLY FALLS SHUTTLE EVERY 30 MIN FROM BAY 5"
        ),
        RouteBoardSpec(
            TerminalSignLayers.TERM_ROUTES_GURUVAYUR,
            headerBg = 0xFFFFD54F.toInt(), bodyBg = 0xFF6B140E.toInt(), headerText = 0xFF3E0A06.toInt(),
            headerMal = "ഗുരുവായൂർ ബേ 1 - 10 • തീർത്ഥാടക റൂട്ടുകൾ",
            headerEng = "GURUVAYUR BAYS 1-10 • PILGRIM SERVICES",
            row1 = "BAYS 1-3: THRISSUR • KOCHI • TVM | BAYS 4-6: PALAKKAD • COIMBATORE",
            row2 = "BAYS 7-8: KOZHIKODE • KANNUR     | BAYS 9-10: CHAVAKKAD • TRIPRAYAR",
            row3 = "EAST NADA TEMPLE WALKWAY 120M EAST • 24x7 PILGRIM HELP DESK"
        ),
        RouteBoardSpec(
            TerminalSignLayers.TERM_ROUTES_SAKTHAN,
            headerBg = 0xFFF2C230.toInt(), bodyBg = 0xFF102E61.toInt(), headerText = 0xFF0A1D40.toInt(),
            headerMal = "ശക്തൻ തമ്പുരാൻ ബ്ലോക്ക് A-C • ബേ 1 - 8",
            headerEng = "SAKTHAN TERMINAL BAYS 1-8 • THRISSUR",
            row1 = "BAY 1-2: ERNAKULAM • CHALAKUDY  | BAY 3-4: PALAKKAD • COIMBATORE",
            row2 = "BAY 5-6: KODUNGALLUR • TRIPRAYAR| BAY 7-8: IRINJALAKUDA • MALA",
            row3 = "CLOCK TOWER NORTH EXIT • MUNICIPAL TIMEKEEPER AT BLOCK B"
        ),
        RouteBoardSpec(
            TerminalSignLayers.TERM_ROUTES_VADAKKE,
            headerBg = 0xFFEAD4A8.toInt(), bodyBg = 0xFF5B1D12.toInt(), headerText = 0xFF36100A.toInt(),
            headerMal = "വടക്കേ സ്റ്റാൻഡ് ബേ 1 - 8 • വടക്കൻ റൂട്ടുകൾ",
            headerEng = "VADAKKE STAND BAYS 1-8 • NORTH ROUTES",
            row1 = "BAY 1-2: GURUVAYUR • CHAVAKKAD  | BAY 3-4: KUNNAMKULAM • KOZHIKODE",
            row2 = "BAY 5-6: WADAKKANCHERY • SHORANUR | BAY 7-8: CHELAKKARA • PATTAMBI",
            row3 = "SWARAJ ROUND NORTH HUB • PARCEL & ENQUIRY ON GROUND FLOOR"
        ),
        RouteBoardSpec(
            TerminalSignLayers.TERM_ROUTES_SHORANUR,
            headerBg = 0xFFF4C424.toInt(), bodyBg = 0xFF1F2A36.toInt(), headerText = 0xFF121820.toInt(),
            headerMal = "ഷൊർണ്ണൂർ റെയിൽ-ബസ് ബേ 1 - 6",
            headerEng = "SHORANUR INTERCHANGE BAYS 1-6 • SRR LINK",
            row1 = "BAY 1-2: THRISSUR • WADAKKANCHERY | BAY 3-4: OTTAPALAM • PALAKKAD",
            row2 = "BAY 5: PATTAMBI • PERINTHALMANNA  | BAY 6: CHERUTHURUTHY • CHELAKKARA",
            row3 = "DIRECT COVERED FOOT OVERBRIDGE TO SHORANUR JN PLATFORMS 1-7"
        )
    )

    private val LED_INFO_SPECS = listOf(
        LedInfoSpec(
            TerminalSignLayers.TERM_INFO_TRIPRAYAR, 0xFF6B2814.toInt(), 0xFFFFC845.toInt(),
            "തൃപ്രയാർ അടുത്ത ബസുകൾ • കടവ് & ചായക്കട",
            "NEXT DEPARTURES • RIVER GHAT & STALLS",
            "BAY 1  THRISSUR EXPRESS    08:15  ON TIME",
            "BAY 2  GURUVAYUR FAST      08:25  BOARDING",
            "BAY 3  KODUNGALLUR NH66    08:40  PLATFORM 3"
        ),
        LedInfoSpec(
            TerminalSignLayers.TERM_INFO_CHAVAKKAD, 0xFF0E4B73.toInt(), 0xFF5CE8FF.toInt(),
            "ചാവക്കാട് ഡിജിറ്റൽ ഡിപ്പാർച്ചർ • ഗൾഫ് പ്ലാസ",
            "CHAVAKKAD DIGITAL DEPARTURES • ENQUIRY",
            "BAY 1  THRISSUR LIMITED    08:10  BOARDING",
            "BAY 3  KOZHIKODE SUPER     08:20  ON TIME",
            "BAY 5  ERNAKULAM COASTAL   08:35  ON TIME"
        ),
        LedInfoSpec(
            TerminalSignLayers.TERM_INFO_CHALAKUDY, 0xFF154E34.toInt(), 0xFF7EFF7A.toInt(),
            "ചാലക്കുടി ഡിജിറ്റൽ ബോർഡ് • അതിരപ്പിള്ളി ടൂറിസം",
            "CHALAKUDY LED DISPLAY • ATHIRAPPILLY INFO",
            "BAY 1  KSRTC ERNAKULAM SF  08:12  BOARDING",
            "BAY 5  ATHIRAPPILLY FALLS  08:30  DIRECT",
            "BAY 6  THRISSUR EXPRESS    08:35  ON TIME"
        ),
        LedInfoSpec(
            TerminalSignLayers.TERM_INFO_GURUVAYUR, 0xFF7A1912.toInt(), 0xFFFFD84A.toInt(),
            "ഗുരുവായൂർ തീർത്ഥാടക ബസ് • ലോഡ്ജ് & പൂജ",
            "PILGRIM DEPARTURE LED • LODGE & DARSHAN",
            "BAY 1  KSRTC TVM SUPER DLX 08:15  BOARDING",
            "BAY 4  PALAKKAD EXPRESS    08:25  ON TIME",
            "BAY 7  KOZHIKODE FAST      08:30  EAST QUEUE"
        ),
        LedInfoSpec(
            TerminalSignLayers.TERM_INFO_SAKTHAN, 0xFF12326B.toInt(), 0xFFFFCC33.toInt(),
            "ശക്തൻ തമ്പുരാൻ ലൈവ് ഡിപ്പാർച്ചർ • ടൈംകീപ്പർ",
            "SAKTHAN LIVE DEPARTURES • MUNICIPAL LED",
            "BAY 1  HINO RM2 ERNAKULAM  08:05  BOARDING",
            "BAY 3  PALAKKAD NH-544     08:15  BLOCK B",
            "BAY 5  KODUNGALLUR FAST    08:25  BLOCK C"
        ),
        LedInfoSpec(
            TerminalSignLayers.TERM_INFO_VADAKKE, 0xFF6B2216.toInt(), 0xFFFFB84D.toInt(),
            "വടക്കേ സ്റ്റാൻഡ് ലൈവ് • പാർസൽ & അന്വേഷണം",
            "VADAKKE NORTH HUB LED • PARCEL & ENQUIRY",
            "BAY 1  GURUVAYUR NON-STOP  08:08  BOARDING",
            "BAY 3  KUNNAMKULAM FAST    08:18  ON TIME",
            "BAY 5  SHORANUR SH-22      08:28  BAY 5"
        ),
        LedInfoSpec(
            TerminalSignLayers.TERM_INFO_SHORANUR, 0xFF222D38.toInt(), 0xFFFFE042.toInt(),
            "ഷൊർണ്ണൂർ ട്രെയിൻ & ബസ് സമയവിവരപ്പട്ടിക",
            "SHORANUR JN (SRR) TRAIN-BUS INTERCHANGE",
            "16302 VENAD EXP    PF-2 08:20  | BAY 1 THRISSUR",
            "12625 KERALA EXP   PF-4 08:35  | BAY 3 PALAKKAD",
            "16604 MAVELI EXP   PF-1 08:50  | BAY 5 PATTAMBI"
        )
    )

    fun populateCatalog(m: MutableMap<Int, SignMeta>) {
        m[TerminalSignLayers.TERM_GATE_TRIPRAYAR] = SignMeta(TerminalSignLayers.TERM_GATE_TRIPRAYAR, "BUS_BOARD", "TRIPRAYAR", "തൃപ്രയാർ ബസ് സ്റ്റാൻഡ് | TRIPRAYAR BUS STAND", true)
        m[TerminalSignLayers.TERM_GATE_CHAVAKKAD] = SignMeta(TerminalSignLayers.TERM_GATE_CHAVAKKAD, "BUS_BOARD", "CHAVAKKAD", "ചാവക്കാട് ബസ് സ്റ്റാൻഡ് | CHAVAKKAD BUS STAND", true)
        m[TerminalSignLayers.TERM_GATE_CHALAKUDY] = SignMeta(TerminalSignLayers.TERM_GATE_CHALAKUDY, "BUS_BOARD", "CHALAKUDY", "ചാലക്കുടി ബസ് സ്റ്റാൻഡ് | CHALAKUDY BUS STAND", true)
        m[TerminalSignLayers.TERM_GATE_GURUVAYUR] = SignMeta(TerminalSignLayers.TERM_GATE_GURUVAYUR, "BUS_BOARD", "GURUVAYUR", "ഗുരുവായൂർ ബസ് സ്റ്റാൻഡ് | GURUVAYUR BUS STAND", true)
        m[TerminalSignLayers.TERM_GATE_SAKTHAN] = SignMeta(TerminalSignLayers.TERM_GATE_SAKTHAN, "BUS_BOARD", "SAKTHAN", "ശക്തൻ തമ്പുരാൻ ബസ് സ്റ്റാൻഡ് | SAKTHAN THAMPURAN BUS STAND", true)
        m[TerminalSignLayers.TERM_GATE_VADAKKE] = SignMeta(TerminalSignLayers.TERM_GATE_VADAKKE, "BUS_BOARD", "SWARAJ", "വടക്കേ ബസ് സ്റ്റാൻഡ് | VADAKKE BUS STAND", true)
        m[TerminalSignLayers.TERM_GATE_SHORANUR] = SignMeta(TerminalSignLayers.TERM_GATE_SHORANUR, "BUS_BOARD", "SHORANUR", "ഷൊർണ്ണൂർ ബസ് സ്റ്റാൻഡ് | SHORANUR BUS STAND", true)

        m[TerminalSignLayers.TERM_ROUTES_TRIPRAYAR] = SignMeta(TerminalSignLayers.TERM_ROUTES_TRIPRAYAR, "BUS_BOARD", "TRIPRAYAR", "തൃപ്രയാർ ബേ 1-4 | TRIPRAYAR ROUTES", true)
        m[TerminalSignLayers.TERM_ROUTES_CHAVAKKAD] = SignMeta(TerminalSignLayers.TERM_ROUTES_CHAVAKKAD, "BUS_BOARD", "CHAVAKKAD", "ചാവക്കാട് ബേ 1-6 | CHAVAKKAD ROUTES", true)
        m[TerminalSignLayers.TERM_ROUTES_CHALAKUDY] = SignMeta(TerminalSignLayers.TERM_ROUTES_CHALAKUDY, "BUS_BOARD", "CHALAKUDY", "ചാലക്കുടി ബേ 1-8 | CHALAKUDY KSRTC & PRIVATE ROUTES", true)
        m[TerminalSignLayers.TERM_ROUTES_GURUVAYUR] = SignMeta(TerminalSignLayers.TERM_ROUTES_GURUVAYUR, "BUS_BOARD", "GURUVAYUR", "ഗുരുവായൂർ ബേ 1-10 | GURUVAYUR PILGRIM ROUTES", true)
        m[TerminalSignLayers.TERM_ROUTES_SAKTHAN] = SignMeta(TerminalSignLayers.TERM_ROUTES_SAKTHAN, "BUS_BOARD", "SAKTHAN", "ശക്തൻ ബേ 1-8 | SAKTHAN TERMINAL ROUTES", true)
        m[TerminalSignLayers.TERM_ROUTES_VADAKKE] = SignMeta(TerminalSignLayers.TERM_ROUTES_VADAKKE, "BUS_BOARD", "SWARAJ", "വടക്കേ സ്റ്റാൻഡ് ബേ 1-8 | VADAKKE NORTH ROUTES", true)
        m[TerminalSignLayers.TERM_ROUTES_SHORANUR] = SignMeta(TerminalSignLayers.TERM_ROUTES_SHORANUR, "BUS_BOARD", "SHORANUR", "ഷൊർണ്ണൂർ ബേ 1-6 | SHORANUR INTERCHANGE ROUTES", true)

        m[TerminalSignLayers.TERM_INFO_TRIPRAYAR] = SignMeta(TerminalSignLayers.TERM_INFO_TRIPRAYAR, "BUS_BOARD", "TRIPRAYAR", "തൃപ്രയാർ ഡിപ്പാർച്ചർ | TRIPRAYAR DEPARTURES", false)
        m[TerminalSignLayers.TERM_INFO_CHAVAKKAD] = SignMeta(TerminalSignLayers.TERM_INFO_CHAVAKKAD, "BUS_BOARD", "CHAVAKKAD", "ചാവക്കാട് ഡിപ്പാർച്ചർ | CHAVAKKAD DEPARTURES", false)
        m[TerminalSignLayers.TERM_INFO_CHALAKUDY] = SignMeta(TerminalSignLayers.TERM_INFO_CHALAKUDY, "BUS_BOARD", "CHALAKUDY", "ചാലക്കുടി ഡിപ്പാർച്ചർ | CHALAKUDY ATHIRAPPILLY LED", false)
        m[TerminalSignLayers.TERM_INFO_GURUVAYUR] = SignMeta(TerminalSignLayers.TERM_INFO_GURUVAYUR, "BUS_BOARD", "GURUVAYUR", "ഗുരുവായൂർ ഡിപ്പാർച്ചർ | GURUVAYUR PILGRIM LED", false)
        m[TerminalSignLayers.TERM_INFO_SAKTHAN] = SignMeta(TerminalSignLayers.TERM_INFO_SAKTHAN, "BUS_BOARD", "SAKTHAN", "ശക്തൻ ലൈവ് ഡിപ്പാർച്ചർ | SAKTHAN MUNICIPAL LED", false)
        m[TerminalSignLayers.TERM_INFO_VADAKKE] = SignMeta(TerminalSignLayers.TERM_INFO_VADAKKE, "BUS_BOARD", "SWARAJ", "വടക്കേ സ്റ്റാൻഡ് ലൈവ് | VADAKKE ENQUIRY LED", false)
        m[TerminalSignLayers.TERM_INFO_SHORANUR] = SignMeta(TerminalSignLayers.TERM_INFO_SHORANUR, "RAIL_BOARD", "SHORANUR", "ഷൊർണ്ണൂർ ട്രെയിൻ-ബസ് | SHORANUR SRR TRAIN TIMINGS", false)

        m[TerminalSignLayers.TERM_ENTRY_BOARD] = SignMeta(TerminalSignLayers.TERM_ENTRY_BOARD, "CIVIC", "ALL", "ബസ് പ്രവേശനം | BUS ENTRY ONLY • ONE WAY", true)
        m[TerminalSignLayers.TERM_EXIT_BOARD] = SignMeta(TerminalSignLayers.TERM_EXIT_BOARD, "CIVIC", "ALL", "ബസ് പുറത്തേക്ക് | BUS EXIT ONLY • NO ENTRY", true)
        m[TerminalSignLayers.TERM_ENQUIRY_TIMEKEEPER] = SignMeta(TerminalSignLayers.TERM_ENQUIRY_TIMEKEEPER, "CIVIC", "ALL", "അന്വേഷണം & ടൈംകീപ്പർ | ENQUIRY & TIMEKEEPER", true)
        m[TerminalSignLayers.TERM_WAITING_HALL_TICKET] = SignMeta(TerminalSignLayers.TERM_WAITING_HALL_TICKET, "CIVIC", "ALL", "വിശ്രമമുറി & ടിക്കറ്റ് | WAITING HALL & TICKET COUNTER", true)
        m[TerminalSignLayers.TERM_TOILETS_WATER] = SignMeta(TerminalSignLayers.TERM_TOILETS_WATER, "CIVIC", "ALL", "ശൗചാലയം & കുടിവെള്ളം | TOILETS & DRINKING WATER", true)
        m[TerminalSignLayers.TERM_RULES_BOARD] = SignMeta(TerminalSignLayers.TERM_RULES_BOARD, "CIVIC", "ALL", "ബസ് സ്റ്റാൻഡ് നിയമങ്ങൾ | TERMINAL RULES • 15 KM/H", true)
        m[TerminalSignLayers.TERM_AUTO_TAXI_STAND] = SignMeta(TerminalSignLayers.TERM_AUTO_TAXI_STAND, "CIVIC", "ALL", "ഓട്ടോ & ടാക്സി സ്റ്റാൻഡ് | AUTO & TAXI STAND", true)
        m[TerminalSignLayers.TERM_TWO_WHEELER_PARKING] = SignMeta(TerminalSignLayers.TERM_TWO_WHEELER_PARKING, "CIVIC", "ALL", "ഇരുചക്ര പാർക്കിംഗ് | TWO-WHEELER PARKING", true)
        m[TerminalSignLayers.TERM_FOB_RAIL_LINK] = SignMeta(TerminalSignLayers.TERM_FOB_RAIL_LINK, "RAIL_BOARD", "SHORANUR", "റെയിൽവേ നടപ്പാലം | FOOT OVERBRIDGE TO SHORANUR JN", true)
    }

    fun uploadAllTerminalLayers(
        canvas: Canvas,
        malFont: Typeface,
        boldEngFont: Typeface,
        cleanEngFont: Typeface,
        drawScaled: (() -> Unit) -> Unit,
        uploadLayer: (Int) -> Unit
    ) {
        for (spec in GATEWAY_SPECS) {
            drawScaled { drawGatewayBoard(canvas, spec, malFont, boldEngFont, cleanEngFont) }
            uploadLayer(spec.layer)
        }
        for (spec in ROUTE_SPECS) {
            drawScaled { drawRouteBoard(canvas, spec, malFont, boldEngFont) }
            uploadLayer(spec.layer)
        }
        for (spec in LED_INFO_SPECS) {
            drawScaled { drawLedInfoBoard(canvas, spec, malFont, boldEngFont) }
            uploadLayer(spec.layer)
        }

        // 9 Operational & Facility Boards (131..139)
        drawScaled {
            drawFacilityBoard(
                canvas, malFont, boldEngFont,
                bgTop = 0xFF0E6B34.toInt(), bgBot = 0xFF08421F.toInt(),
                badgeCol = 0xFFFFE14D.toInt(), badgeText = "ONE WAY  →",
                malTitle = "ബസ് പ്രവേശനം",
                engTitle = "BUS ENTRY",
                subLine = "BUSES ONLY • MAX SPEED 15 KM/H • FOLLOW BAY ARROWS"
            )
        }
        uploadLayer(TerminalSignLayers.TERM_ENTRY_BOARD)

        drawScaled {
            drawFacilityBoard(
                canvas, malFont, boldEngFont,
                bgTop = 0xFFB52B14.toInt(), bgBot = 0xFF701809.toInt(),
                badgeCol = 0xFFFFD84A.toInt(), badgeText = "EXIT ONLY  ↗",
                malTitle = "ബസ് പുറത്തേക്ക്",
                engTitle = "BUS EXIT",
                subLine = "NO ENTRY FROM THIS GATE • STOP AT MAIN ROAD JUNCTION"
            )
        }
        uploadLayer(TerminalSignLayers.TERM_EXIT_BOARD)

        drawScaled {
            drawFacilityBoard(
                canvas, malFont, boldEngFont,
                bgTop = 0xFF15477A.toInt(), bgBot = 0xFF0B294A.toInt(),
                badgeCol = 0xFFF2C641.toInt(), badgeText = "24x7 DESK",
                malTitle = "അന്വേഷണം & ടൈംകീപ്പർ",
                engTitle = "ENQUIRY & TIMEKEEPER",
                subLine = "BUS TIMINGS • BAY ALLOTMENT • LOST & FOUND • HELP DESK"
            )
        }
        uploadLayer(TerminalSignLayers.TERM_ENQUIRY_TIMEKEEPER)

        drawScaled {
            drawFacilityBoard(
                canvas, malFont, boldEngFont,
                bgTop = 0xFF1F5448.toInt(), bgBot = 0xFF10332B.toInt(),
                badgeCol = 0xFFFFDF7A.toInt(), badgeText = "PASSENGERS",
                malTitle = "വിശ്രമമുറി & ടിക്കറ്റ് കൗണ്ടർ",
                engTitle = "WAITING HALL & TICKETS",
                subLine = "RESERVATION COUNTER • SEATING • SENIOR CITIZEN LOUNGE"
            )
        }
        uploadLayer(TerminalSignLayers.TERM_WAITING_HALL_TICKET)

        drawScaled {
            drawFacilityBoard(
                canvas, malFont, boldEngFont,
                bgTop = 0xFF0E6878.toInt(), bgBot = 0xFF083F4A.toInt(),
                badgeCol = 0xFFE6FAFF.toInt(), badgeText = "AMENITIES",
                malTitle = "ശൗചാലയം & ശുദ്ധജലം",
                engTitle = "TOILETS & DRINKING WATER",
                subLine = "GENTS • LADIES • DIFFERENTLY ABLED • RO COLD WATER"
            )
        }
        uploadLayer(TerminalSignLayers.TERM_TOILETS_WATER)

        drawScaled {
            drawFacilityBoard(
                canvas, malFont, boldEngFont,
                bgTop = 0xFF8C1E1E.toInt(), bgBot = 0xFF520F0F.toInt(),
                badgeCol = 0xFFFFE15A.toInt(), badgeText = "TERMINAL RULES",
                malTitle = "ബസ് സ്റ്റാൻഡ് നിയമങ്ങൾ",
                engTitle = "NO PARKING • SPEED 15 KM/H",
                subLine = "NO SMOKING • USE ZEBRA CROSSING • KEEP TERMINAL CLEAN"
            )
        }
        uploadLayer(TerminalSignLayers.TERM_RULES_BOARD)

        drawScaled {
            drawFacilityBoard(
                canvas, malFont, boldEngFont,
                bgTop = 0xFF282828.toInt(), bgBot = 0xFF141414.toInt(),
                badgeCol = 0xFFF4C526.toInt(), badgeText = "PREPAID",
                malTitle = "ഓട്ടോ & ടാക്സി സ്റ്റാൻഡ്",
                engTitle = "AUTO & TAXI STAND",
                subLine = "METERED KERALA AUTO RICKSHAW • TOURIST TAXI BAY"
            )
        }
        uploadLayer(TerminalSignLayers.TERM_AUTO_TAXI_STAND)

        drawScaled {
            drawFacilityBoard(
                canvas, malFont, boldEngFont,
                bgTop = 0xFF1E4C7A.toInt(), bgBot = 0xFF102A45.toInt(),
                badgeCol = 0xFFB8E6FF.toInt(), badgeText = "P • 2W",
                malTitle = "ഇരുചക്ര വാഹന പാർക്കിംഗ്",
                engTitle = "TWO-WHEELER PARKING",
                subLine = "SCOOTER & MOTORCYCLE PAID STAND • OUTSIDE BUS APRON"
            )
        }
        uploadLayer(TerminalSignLayers.TERM_TWO_WHEELER_PARKING)

        drawScaled {
            drawFacilityBoard(
                canvas, malFont, boldEngFont,
                bgTop = 0xFFF0BE24.toInt(), bgBot = 0xFFD9A314.toInt(),
                badgeCol = 0xFF1B1B1B.toInt(), badgeText = "FOB → SRR",
                malTitle = "റെയിൽവേ സ്റ്റേഷൻ നടപ്പാലം",
                engTitle = "FOB TO SHORANUR JN (SRR)",
                subLine = "COVERED WALKWAY TO PLATFORMS 1-7 • TICKET OFFICE",
                darkText = true
            )
        }
        uploadLayer(TerminalSignLayers.TERM_FOB_RAIL_LINK)
    }

    fun buildAllTerminalSignModels(): Map<String, SceneryModelAsset> {
        val out = LinkedHashMap<String, SceneryModelAsset>(64)

        // 1. Large illuminated gateway name boards (8.2m x 1.85m)
        for (layer in TerminalSignLayers.TERM_GATE_TRIPRAYAR..TerminalSignLayers.TERM_GATE_SHORANUR) {
            val mat = SceneryMatFlags.packMat(layer, SceneryMatFlags.EMISSIVE_SIGN)
            val mb = SceneryMeshBuilder(48, 36)
            mb.addTexturedBox(-4.10f, 0f, -0.14f, 4.10f, 1.85f, 0.14f, mat, aoBottom = 1f, aoTop = 1f)
            val lod = mb.build()
            out[gatewayBoardModelId(layer)] = SceneryModelAsset(
                id = gatewayBoardModelId(layer),
                atlasGroup = SceneryAtlasGroup.SIGNS_AND_POSTERS,
                halfX = 4.15f, halfZ = 0.20f, heightY = 1.90f,
                lod0 = lod, lod1 = lod,
                lod0MaxDist = 180f, lod1MaxDist = 310f, maxDrawDist = 360f
            )
        }

        // 2. Wide overhead Route & Bay Directory boards (4.6m x 1.15m)
        for (layer in TerminalSignLayers.TERM_ROUTES_TRIPRAYAR..TerminalSignLayers.TERM_ROUTES_SHORANUR) {
            val mat = SceneryMatFlags.packMat(layer, SceneryMatFlags.EMISSIVE_SIGN)
            val mb = SceneryMeshBuilder(32, 24)
            mb.addTexturedBox(-2.30f, 0f, -0.08f, 2.30f, 1.15f, 0.08f, mat, aoBottom = 1f, aoTop = 1f)
            val lod = mb.build()
            out[routeBoardModelId(layer)] = SceneryModelAsset(
                id = routeBoardModelId(layer),
                atlasGroup = SceneryAtlasGroup.SIGNS_AND_POSTERS,
                halfX = 2.35f, halfZ = 0.14f, heightY = 1.20f,
                lod0 = lod, lod1 = lod,
                lod0MaxDist = 150f, lod1MaxDist = 260f, maxDrawDist = 300f
            )
        }

        // 3. Digital LED Departure & Info boards (3.4m x 1.40m)
        for (layer in TerminalSignLayers.TERM_INFO_TRIPRAYAR..TerminalSignLayers.TERM_INFO_SHORANUR) {
            val mat = SceneryMatFlags.packMat(layer, SceneryMatFlags.EMISSIVE_SIGN)
            val mb = SceneryMeshBuilder(32, 24)
            mb.addTexturedBox(-1.70f, 0f, -0.10f, 1.70f, 1.40f, 0.10f, mat, aoBottom = 1f, aoTop = 1f)
            val lod = mb.build()
            out[ledBoardModelId(layer)] = SceneryModelAsset(
                id = ledBoardModelId(layer),
                atlasGroup = SceneryAtlasGroup.SIGNS_AND_POSTERS,
                halfX = 1.75f, halfZ = 0.16f, heightY = 1.45f,
                lod0 = lod, lod1 = lod,
                lod0MaxDist = 140f, lod1MaxDist = 240f, maxDrawDist = 280f
            )
        }

        // 4. Freestanding twin-post Entry/Exit/Facility/Rules boards + wall-mounted fascia variants (131..139)
        for (layer in TerminalSignLayers.TERM_ENTRY_BOARD..TerminalSignLayers.TERM_FOB_RAIL_LINK) {
            val mat = SceneryMatFlags.packMat(layer, SceneryMatFlags.EMISSIVE_SIGN)
            val mbPost = SceneryMeshBuilder(64, 48)
            mbPost.addTexturedBox(-1.30f, 2.05f, -0.07f, 1.30f, 3.35f, 0.07f, mat, aoBottom = 1f, aoTop = 1f)
            mbPost.addTexturedBox(-1.02f, -0.25f, -0.05f, -0.92f, 2.10f, 0.05f, mat, uScaleFront = 0.04f, vScaleFront = 0.04f)
            mbPost.addTexturedBox(0.92f, -0.25f, -0.05f, 1.02f, 2.10f, 0.05f, mat, uScaleFront = 0.04f, vScaleFront = 0.04f)
            val postLod = mbPost.build()
            out[freestandingFacilityModelId(layer)] = SceneryModelAsset(
                id = freestandingFacilityModelId(layer),
                atlasGroup = SceneryAtlasGroup.SIGNS_AND_POSTERS,
                halfX = 1.35f, halfZ = 0.18f, heightY = 3.40f,
                lod0 = postLod, lod1 = postLod,
                lod0MaxDist = 140f, lod1MaxDist = 240f, maxDrawDist = 280f
            )

            // Wall/canopy mounted fascia plate for facility signs
            val mbWall = SceneryMeshBuilder(32, 24)
            mbWall.addTexturedBox(-1.55f, 0f, -0.06f, 1.55f, 0.78f, 0.06f, mat, aoBottom = 1f, aoTop = 1f)
            val wallLod = mbWall.build()
            out[routeBoardModelId(layer)] = SceneryModelAsset(
                id = routeBoardModelId(layer),
                atlasGroup = SceneryAtlasGroup.SIGNS_AND_POSTERS,
                halfX = 1.60f, halfZ = 0.10f, heightY = 0.82f,
                lod0 = wallLod, lod1 = wallLod,
                lod0MaxDist = 135f, lod1MaxDist = 230f, maxDrawDist = 270f
            )
        }

        return out
    }

    private fun drawGatewayBoard(
        canvas: Canvas,
        spec: GatewayBoardSpec,
        malFont: Typeface,
        boldEngFont: Typeface,
        cleanEngFont: Typeface
    ) {
        val p = Paint(PAINT_FLAGS)
        p.shader = LinearGradient(0f, 0f, 0f, TEX_H.toFloat(), spec.bgTop, spec.bgBottom, Shader.TileMode.CLAMP)
        canvas.drawRect(0f, 0f, TEX_W.toFloat(), TEX_H.toFloat(), p)
        p.shader = null

        // Distinct architectural top & bottom accent ribbons per terminal style
        p.color = spec.accentBar
        canvas.drawRect(0f, 0f, TEX_W.toFloat(), 16f, p)
        canvas.drawRect(0f, TEX_H - 18f, TEX_W.toFloat(), TEX_H.toFloat(), p)

        // Outer ornamental frame
        p.style = Paint.Style.STROKE
        p.strokeWidth = 5f
        p.color = spec.borderCol
        canvas.drawRoundRect(RectF(12f, 22f, TEX_W - 12f, TEX_H - 24f), 10f, 10f, p)

        // Unique corner motif accents
        p.style = Paint.Style.FILL
        p.color = spec.accentBar
        when (spec.motifStyle) {
            0, 3 -> { // Temple / Gopuram stepped lotus corners
                for (sx in floatArrayOf(26f, TEX_W - 44f)) {
                    canvas.drawRect(sx, 32f, sx + 18f, 50f, p)
                    canvas.drawRect(sx + 4f, 36f, sx + 14f, 46f, Paint(PAINT_FLAGS).apply { color = spec.bgTop })
                }
            }
            1 -> { // Coastal wave stripe
                p.color = Color.argb(90, 255, 255, 255)
                canvas.drawRect(18f, 190f, TEX_W - 18f, 196f, p)
            }
            6 -> { // Railway yellow-black chevron stripes
                p.color = 0xFF14181E.toInt()
                for (i in 0 until 6) {
                    val x = 22f + i * 26f
                    canvas.drawRect(x, 0f, x + 12f, 16f, p)
                }
            }
            else -> {
                canvas.drawCircle(32f, 44f, 7f, p)
                canvas.drawCircle(TEX_W - 32f, 44f, 7f, p)
            }
        }

        // Large Malayalam title
        p.textAlign = Paint.Align.CENTER
        p.typeface = malFont
        p.isFakeBoldText = true
        p.color = spec.accentBar
        p.textSize = 44f
        drawFittedCentered(canvas, spec.malTitle, TEX_W * 0.5f, 94f, TEX_W - 60f, p)
        p.isFakeBoldText = false

        // Bold English title
        p.typeface = boldEngFont
        p.color = spec.textCol
        p.textSize = 48f
        drawFittedCentered(canvas, spec.engTitle, TEX_W * 0.5f, 162f, TEX_W - 56f, p)

        // Subtitle strip
        p.typeface = cleanEngFont
        p.color = 0xFFFFF2C2.toInt()
        p.textSize = 20f
        drawFittedCentered(canvas, spec.subLine, TEX_W * 0.5f, 214f, TEX_W - 52f, p)
    }

    private fun drawRouteBoard(
        canvas: Canvas,
        spec: RouteBoardSpec,
        malFont: Typeface,
        boldEngFont: Typeface
    ) {
        val p = Paint(PAINT_FLAGS)
        p.color = spec.bodyBg
        canvas.drawRect(0f, 0f, TEX_W.toFloat(), TEX_H.toFloat(), p)

        p.color = spec.headerBg
        canvas.drawRect(0f, 0f, TEX_W.toFloat(), 86f, p)

        p.style = Paint.Style.STROKE
        p.strokeWidth = 5f
        p.color = spec.headerBg
        canvas.drawRect(5f, 5f, TEX_W - 5f, TEX_H - 5f, p)

        p.style = Paint.Style.FILL
        p.textAlign = Paint.Align.CENTER
        p.typeface = malFont
        p.isFakeBoldText = true
        p.color = spec.headerText
        p.textSize = 27f
        drawFittedCentered(canvas, spec.headerMal, TEX_W * 0.5f, 36f, TEX_W - 30f, p, shadow = false)
        p.isFakeBoldText = false

        p.typeface = boldEngFont
        p.textSize = 30f
        drawFittedCentered(canvas, spec.headerEng, TEX_W * 0.5f, 74f, TEX_W - 30f, p, shadow = false)

        // Divider hairlines
        p.color = Color.argb(95, 255, 255, 255)
        canvas.drawRect(18f, 140f, TEX_W - 18f, 142f, p)
        canvas.drawRect(18f, 196f, TEX_W - 18f, 198f, p)

        p.typeface = boldEngFont
        p.color = Color.WHITE
        p.textSize = 23f
        drawFittedCentered(canvas, spec.row1, TEX_W * 0.5f, 126f, TEX_W - 32f, p)
        drawFittedCentered(canvas, spec.row2, TEX_W * 0.5f, 182f, TEX_W - 32f, p)

        p.color = 0xFFFFEE99.toInt()
        p.textSize = 20f
        drawFittedCentered(canvas, spec.row3, TEX_W * 0.5f, 232f, TEX_W - 32f, p)
    }

    private fun drawLedInfoBoard(
        canvas: Canvas,
        spec: LedInfoSpec,
        malFont: Typeface,
        boldEngFont: Typeface
    ) {
        val p = Paint(PAINT_FLAGS)
        p.color = spec.frameCol
        canvas.drawRect(0f, 0f, TEX_W.toFloat(), TEX_H.toFloat(), p)

        // Dark digital LED matrix screen inset
        p.color = 0xFF0A0E12.toInt()
        canvas.drawRoundRect(RectF(12f, 12f, TEX_W - 12f, TEX_H - 12f), 8f, 8f, p)

        // Top header bar inside LED panel
        p.color = 0xFF14202C.toInt()
        canvas.drawRect(18f, 18f, TEX_W - 18f, 82f, p)

        p.textAlign = Paint.Align.CENTER
        p.typeface = malFont
        p.isFakeBoldText = true
        p.color = spec.ledTint
        p.textSize = 24f
        drawFittedCentered(canvas, spec.headerMal, TEX_W * 0.5f, 46f, TEX_W - 44f, p, shadow = false)
        p.isFakeBoldText = false

        p.typeface = boldEngFont
        p.color = Color.WHITE
        p.textSize = 22f
        drawFittedCentered(canvas, spec.headerEng, TEX_W * 0.5f, 74f, TEX_W - 44f, p, shadow = false)

        // Glowing LED departure rows
        p.textAlign = Paint.Align.LEFT
        p.typeface = Typeface.MONOSPACE
        p.isFakeBoldText = true
        p.color = spec.ledTint
        p.textSize = 22f
        drawFittedLeft(canvas, spec.line1, 26f, 128f, TEX_W - 52f, p)
        drawFittedLeft(canvas, spec.line2, 26f, 174f, TEX_W - 52f, p)
        p.color = 0xFF9CFFD0.toInt()
        drawFittedLeft(canvas, spec.line3, 26f, 220f, TEX_W - 52f, p)
    }

    private fun drawFacilityBoard(
        canvas: Canvas,
        malFont: Typeface,
        boldEngFont: Typeface,
        bgTop: Int,
        bgBot: Int,
        badgeCol: Int,
        badgeText: String,
        malTitle: String,
        engTitle: String,
        subLine: String,
        darkText: Boolean = false
    ) {
        val p = Paint(PAINT_FLAGS)
        p.shader = LinearGradient(0f, 0f, 0f, TEX_H.toFloat(), bgTop, bgBot, Shader.TileMode.CLAMP)
        canvas.drawRect(0f, 0f, TEX_W.toFloat(), TEX_H.toFloat(), p)
        p.shader = null

        val primaryText = if (darkText) 0xFF141414.toInt() else Color.WHITE
        val secondaryText = if (darkText) 0xFF282210.toInt() else 0xFFFFEEAA.toInt()

        p.style = Paint.Style.STROKE
        p.strokeWidth = 6f
        p.color = primaryText
        canvas.drawRoundRect(RectF(10f, 10f, TEX_W - 10f, TEX_H - 10f), 12f, 12f, p)

        // Top badge pill
        p.style = Paint.Style.FILL
        p.color = badgeCol
        canvas.drawRoundRect(RectF(146f, 20f, TEX_W - 146f, 56f), 16f, 16f, p)
        p.textAlign = Paint.Align.CENTER
        p.typeface = boldEngFont
        p.color = if (darkText) Color.WHITE else 0xFF14181E.toInt()
        p.textSize = 23f
        drawFittedCentered(canvas, badgeText, TEX_W * 0.5f, 46f, 200f, p, shadow = false)

        p.typeface = malFont
        p.isFakeBoldText = true
        p.color = secondaryText
        p.textSize = 36f
        drawFittedCentered(canvas, malTitle, TEX_W * 0.5f, 114f, TEX_W - 44f, p, shadow = !darkText)
        p.isFakeBoldText = false

        p.typeface = boldEngFont
        p.color = primaryText
        p.textSize = 44f
        drawFittedCentered(canvas, engTitle, TEX_W * 0.5f, 174f, TEX_W - 44f, p, shadow = !darkText)

        p.color = secondaryText
        p.textSize = 19f
        drawFittedCentered(canvas, subLine, TEX_W * 0.5f, 222f, TEX_W - 44f, p, shadow = !darkText)
    }

    private fun fitPaint(text: String, maxW: Float, paint: Paint) {
        paint.textScaleX = 1.0f
        var scaleX = 1.0f
        while (scaleX > 0.80f && paint.measureText(text) > maxW) {
            scaleX -= 0.04f
            paint.textScaleX = scaleX
        }
        var sz = paint.textSize
        while (sz > 13f && paint.measureText(text) > maxW) {
            sz -= 1.5f
            paint.textSize = sz
        }
    }

    private fun drawFittedCentered(
        canvas: Canvas,
        text: String,
        cx: Float,
        y: Float,
        maxW: Float,
        paint: Paint,
        shadow: Boolean = true
    ) {
        fitPaint(text, maxW, paint)
        if (shadow) {
            val c = paint.color
            paint.color = Color.argb(175, 4, 8, 14)
            canvas.drawText(text, cx + 1.5f, y + 2.0f, paint)
            paint.color = c
        }
        canvas.drawText(text, cx, y, paint)
        paint.textScaleX = 1.0f
    }

    private fun drawFittedLeft(
        canvas: Canvas,
        text: String,
        x: Float,
        y: Float,
        maxW: Float,
        paint: Paint
    ) {
        fitPaint(text, maxW, paint)
        canvas.drawText(text, x, y, paint)
        paint.textScaleX = 1.0f
    }
}
