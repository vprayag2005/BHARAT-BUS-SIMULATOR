package com.bharatbussim.game.ui

import com.bharatbussim.game.model.BusTerminalRegistry
import com.bharatbussim.game.model.GhatSurface
import com.bharatbussim.game.model.RoadBoardStripConfig
import com.bharatbussim.game.model.RoadFrame
import com.bharatbussim.game.model.RoadJunctionBellmouth
import com.bharatbussim.game.model.ThrissurOsmRoad
import com.bharatbussim.game.model.ThrissurRoadRepository
import com.bharatbussim.game.model.Vec3
import kotlin.math.abs
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min

/** Bilingual junction, reassurance and location boards for the playable network. */
internal enum class DirectionBoardType {
    /** Type A: Roadside green direction board with white border, bilingual rows + arrows, 2 pillars. */
    TYPE_A_ROADSIDE,

    /** Type B: Highway overhead gantry spanning full road width on 2 roadside pillars at bus clearance height. */
    TYPE_B_GANTRY,

    /** Type C: Roadside bilingual place-name board (Malayalam + English), 2 pillars. */
    TYPE_C_NAME
}

internal enum class DirectionArrow {
    LEFT,
    STRAIGHT,
    RIGHT
}

internal data class BilingualPlace(
    val malayalam: String,
    val english: String
)

internal data class DirectionBoardRow(
    val place: BilingualPlace,
    val arrow: DirectionArrow
)

/**
 * Pure data-driven descriptor for a single direction board instance in world space.
 */
internal data class DirectionBoardSpec(
    val id: String,
    val roadId: String,
    val segmentIndex: Int,
    val distAlongM: Float,
    val type: DirectionBoardType,
    /** -1f = left strip relative to road tangent, +1f = right strip, 0f = full-span gantry */
    val sideSign: Float,
    /** +1 = facing oncoming traffic travelling along +tangent; -1 = facing traffic along -tangent */
    val travelDir: Int,
    /** World center of the board panel (X, Y, Z) */
    val centerX: Float,
    val centerY: Float,
    val centerZ: Float,
    /** Unit horizontal vector pointing left-to-right across the front face as seen by oncoming traffic */
    val boardRightX: Float,
    val boardRightZ: Float,
    /** Unit horizontal normal pointing out of the front face toward oncoming traffic */
    val faceNormalX: Float,
    val faceNormalZ: Float,
    /** Panel dimensions in meters */
    val widthM: Float,
    val heightM: Float,
    val depthM: Float,
    /** World positions of the 2 supporting pillars (base on road clear strip, extending to top of board) */
    val pillar1X: Float,
    val pillar1Z: Float,
    val pillar2X: Float,
    val pillar2Z: Float,
    val groundY: Float,
    val pillarRadiusM: Float,
    val pillarBaseHalfWidthM: Float,
    /** Optional header (used on Type B gantry: "NATIONAL HIGHWAY") */
    val headerText: String,
    /** Rows for Type A (direction rows) or Type B (overhead sections with UP arrow) */
    val rows: List<DirectionBoardRow>,
    /** Place name for Type C boards */
    val placeName: BilingualPlace?,
    /** Deduplication key so identical boards share one GPU texture */
    val textureKey: String,
    /** False for the second cabinet in a paired back-to-back gantry that shares the primary pillars */
    val emitPillars: Boolean = true
)

internal object DirectionBoardSystem {

    // ---- Configurable Global Placement Constants ----
    const val JUNCTION_ADVANCE_M = 40f
    const val INTERVAL_TYPE_A_M = 280f
    const val INTERVAL_TYPE_B_M = 460f
    const val START_END_MARGIN_M = 34f
    const val MIN_SAME_SIDE_SPACING_M = 58f
    const val MIN_GANTRY_SPACING_M = 180f

    // ---- Board Clearance & Geometry Constants (strictly uniform across all roadside boards) ----
    const val TYPE_A_BOTTOM_Y_M = 2.25f
    const val TYPE_C_BOTTOM_Y_M = 2.25f
    const val GANTRY_CLEARANCE_Y_M = 5.95f
    const val GANTRY_PILLAR_OFFSET_FROM_WHITE_LINE_M = 1.15f
    const val GANTRY_HEADER_TEXT = "NATIONAL HIGHWAY"

    // ---- Authentic Bilingual Kerala Places (Zero km/distance numbers anywhere) ----
    private val PLACE_THRISSUR = BilingualPlace("തൃശ്ശൂർ", "Thrissur")
    private val PLACE_SWARAJ_ROUND = BilingualPlace("സ്വരാജ് റൗണ്ട്", "Swaraj Round")
    private val PLACE_SAKTHAN = BilingualPlace("ശക്തൻ സ്റ്റാൻഡ്", "Sakthan Stand")
    private val PLACE_VADAKKE = BilingualPlace("വടക്കേ സ്റ്റാൻഡ്", "Vadakke Stand")
    private val PLACE_RAILWAY = BilingualPlace("റെയിൽവേ സ്റ്റേഷൻ", "Railway Station")
    private val PLACE_MANNUTHY = BilingualPlace("മണ്ണുത്തി", "Mannuthy")
    private val PLACE_PEECHI_DAM = BilingualPlace("പീച്ചി ഡാം", "Peechi Dam")
    private val PLACE_KUTHIRAN = BilingualPlace("കുതിരാൻ", "Kuthiran")
    private val PLACE_PALAKKAD = BilingualPlace("പാലക്കാട്", "Palakkad")
    private val PLACE_PALIYEKKARA = BilingualPlace("പാലിയേക്കര", "Paliyekkara")
    private val PLACE_OLLUR = BilingualPlace("ഒല്ലൂർ", "Ollur")
    private val PLACE_AMBALLUR = BilingualPlace("ആമ്പല്ലൂർ", "Amballur")
    private val PLACE_PUDUKKAD = BilingualPlace("പുതുക്കാട്", "Pudukkad")
    private val PLACE_KODAKARA = BilingualPlace("കൊടകര", "Kodakara")
    private val PLACE_CHALAKUDY = BilingualPlace("ചാലക്കുടി", "Chalakudy")
    private val PLACE_ANGAMALY = BilingualPlace("അങ്കമാലി", "Angamaly")
    private val PLACE_SHORANUR = BilingualPlace("ഷൊർണൂർ", "Shoranur")
    private val PLACE_WADAKKANCHERY = BilingualPlace("വടക്കാഞ്ചേരി", "Wadakkanchery")
    private val PLACE_MULAMKUNNATHUKAVU = BilingualPlace("മുളങ്കുന്നത്തുകാവ്", "Mulamkunnathukavu")
    private val PLACE_CHERUTHURUTHY = BilingualPlace("ചെറുതുരുത്തി", "Cheruthuruthy")
    private val PLACE_WEST_FORT = BilingualPlace("വെസ്റ്റ് ഫോർട്ട്", "West Fort")
    private val PLACE_KANJANI = BilingualPlace("കാഞ്ഞാണി", "Kanjani")
    private val PLACE_ENAMAVU = BilingualPlace("ഏനാമാവ്", "Enamavu")
    private val PLACE_GURUVAYUR = BilingualPlace("ഗുരുവായൂർ", "Guruvayur")
    private val PLACE_CHAVAKKAD = BilingualPlace("ചാവക്കാട്", "Chavakkad")
    private val PLACE_MUTHUVARA = BilingualPlace("മുതുവറ", "Muthuvara")
    private val PLACE_AMALA_NAGAR = BilingualPlace("അമല നഗർ", "Amala Nagar")
    private val PLACE_TRIPRAYAR = BilingualPlace("തൃപ്രയാർ", "Triprayar")
    private val PLACE_NATTIKA = BilingualPlace("നാട്ടിക", "Nattika")
    private val PLACE_VATANAPPALLY = BilingualPlace("വാടാനപ്പള്ളി", "Vatanappally")
    private val PLACE_KODUNGALLUR = BilingualPlace("കൊടുങ്ങല്ലൂർ", "Kodungallur")
    private val PLACE_KOTTAPURAM = BilingualPlace("കോട്ടപ്പുറം", "Kottapuram")
    private val PLACE_PUNKUNNAM = BilingualPlace("പൂങ്കുന്നം", "Punkunnam")
    private val PLACE_PATTURAIKKAL = BilingualPlace("പാട്ടുരായ്ക്കൽ", "Patturaikkal")
    private val PLACE_EAST_FORT = BilingualPlace("ഈസ്റ്റ് ഫോർട്ട്", "East Fort")
    private val PLACE_PUTHANPALLI = BilingualPlace("പുത്തൻപള്ളി", "Puthanpalli")
    private val PLACE_PATTIKKAD = BilingualPlace("പട്ടിക്കാട്", "Pattikkad")
    private val PLACE_OLLUKKARA = BilingualPlace("ഒല്ലൂക്കര", "Ollukkara")

    private val munnar = BilingualPlace("മൂന്നാർ", "Munnar")
    private val kothamangalam = BilingualPlace("കോതമംഗലം", "Kothamangalam")
    private val adimali = BilingualPlace("അടിമാലി", "Adimali")
    private val neriamangalam = BilingualPlace("നേരിയമംഗലം", "Neriamangalam")

    // Fractions refer to the compressed playable alignment, never to real kilometres.
    private class Corridor(
        val start: BilingualPlace, val end: BilingualPlace,
        vararg val stops: Pair<Float, BilingualPlace>
    ) {
        fun ahead(fraction: Float, dir: Int): List<DirectionBoardRow> {
            val sequence = if (dir > 0) stops.asList() else stops.reversed()
            val names = sequence.filter { (it.first - fraction)*dir > .006f }.map { it.second }
            return (names + if (dir > 0) end else start).distinct().take(3)
                .map { DirectionBoardRow(it, DirectionArrow.STRAIGHT) }
        }
    }

    private val corridors = mapOf(
        "ROAD_SWARAJ_ROUND" to Corridor(PLACE_SWARAJ_ROUND, PLACE_SWARAJ_ROUND),
        "ROAD_SAKTHAN_TO_SWARAJ" to Corridor(PLACE_SAKTHAN, PLACE_SWARAJ_ROUND),
        "ROAD_SWARAJ_TO_VADAKKE" to Corridor(PLACE_SWARAJ_ROUND, PLACE_VADAKKE),
        "ROAD_RAILWAY_STATION_ACCESS" to Corridor(PLACE_SWARAJ_ROUND, PLACE_RAILWAY),
        "ROAD_RAILWAY_STATION_EXIT" to Corridor(PLACE_RAILWAY, PLACE_SWARAJ_ROUND),
        "ROAD_STATION_ROAD" to Corridor(PLACE_RAILWAY, PLACE_SWARAJ_ROUND),
        "ROAD_PUTHANPALLI_LINK" to Corridor(PLACE_PUTHANPALLI, PLACE_EAST_FORT),
        "ROAD_PUNKUNNAM_TO_PATTURAIKKAL" to Corridor(PLACE_PUNKUNNAM, PLACE_PATTURAIKKAL),
        "ROAD_SWARAJ_TO_MANNUTHY" to Corridor(PLACE_SWARAJ_ROUND, PLACE_MANNUTHY,
            .14f to PLACE_EAST_FORT, .73f to PLACE_OLLUKKARA),
        "ROAD_MANNUTHY_TO_PEECHI_DAM" to Corridor(PLACE_MANNUTHY, PLACE_PEECHI_DAM),
        "ROAD_PEECHI_DAM_ENTRY" to Corridor(PLACE_MANNUTHY, PLACE_PEECHI_DAM),
        "ROAD_PEECHI_DAM_EXIT" to Corridor(PLACE_PEECHI_DAM, PLACE_MANNUTHY),
        "ROAD_NH544_MANNUTHY_TO_KUTHIRAN" to Corridor(PLACE_MANNUTHY, PLACE_KUTHIRAN,
            .57f to PLACE_PATTIKKAD),
        "ROAD_NH544_KUTHIRAN_EAST_PALAKKAD" to Corridor(PLACE_KUTHIRAN, PLACE_PALAKKAD),
        "ROAD_NH544_MANNUTHY_TO_PALIYEKKARA" to Corridor(PLACE_MANNUTHY, PLACE_PALIYEKKARA),
        "ROAD_NH544_PALIYEKKARA_TO_CHALAKUDY" to Corridor(PLACE_PALIYEKKARA, PLACE_CHALAKUDY,
            .14f to PLACE_AMBALLUR, .31f to PLACE_PUDUKKAD, .62f to PLACE_KODAKARA),
        "ROAD_SAKTHAN_TO_OLLUR" to Corridor(PLACE_SAKTHAN, PLACE_OLLUR),
        "ROAD_THRISSUR_TO_SHORANUR" to Corridor(PLACE_THRISSUR, PLACE_SHORANUR,
            .30f to PLACE_MULAMKUNNATHUKAVU, .55f to PLACE_WADAKKANCHERY, .91f to PLACE_CHERUTHURUTHY),
        "ROAD_SHORANUR_STATION_ENTRY" to Corridor(PLACE_SHORANUR, PLACE_RAILWAY),
        "ROAD_SHORANUR_STATION_EXIT" to Corridor(PLACE_RAILWAY, PLACE_SHORANUR),
        "ROAD_SWARAJ_TO_WEST_FORT" to Corridor(PLACE_SWARAJ_ROUND, PLACE_WEST_FORT),
        "ROAD_WEST_FORT_TO_KANJANI" to Corridor(PLACE_WEST_FORT, PLACE_KANJANI),
        "ROAD_KANJANI_TO_GURUVAYUR_CHAVAKKAD" to Corridor(PLACE_KANJANI, PLACE_CHAVAKKAD,
            .10f to PLACE_ENAMAVU, .82f to PLACE_GURUVAYUR),
        "ROAD_SH69_THRISSUR_MUTHUVARA_GURUVAYUR" to Corridor(PLACE_THRISSUR, PLACE_GURUVAYUR,
            .21f to PLACE_MUTHUVARA, .32f to PLACE_AMALA_NAGAR),
        "ROAD_NH66_CHAVAKKAD_TO_TRIPRAYAR" to Corridor(PLACE_CHAVAKKAD, PLACE_TRIPRAYAR,
            .59f to PLACE_VATANAPPALLY, .87f to PLACE_NATTIKA),
        "ROAD_NH66_TRIPRAYAR_TO_KOTTAPURAM" to Corridor(PLACE_TRIPRAYAR, PLACE_KOTTAPURAM,
            .90f to PLACE_KODUNGALLUR),
        "ROAD_SH61_TRIPRAYAR_TO_KANJANI" to Corridor(PLACE_TRIPRAYAR, PLACE_KANJANI),
        "ROAD_GHAT_NH544" to Corridor(PLACE_CHALAKUDY, PLACE_ANGAMALY),
        "ROAD_GHAT_CONNECTOR" to Corridor(PLACE_ANGAMALY, kothamangalam,
            .12f to BilingualPlace("മറ്റൂർ", "Mattoor"), .424f to BilingualPlace("മലയാറ്റൂർ", "Malayattoor"),
            .51f to BilingualPlace("കോടനാട്", "Kodanad"), .903f to BilingualPlace("നെല്ലിക്കുഴി", "Nellikuzhi")),
        "ROAD_GHAT_NH85" to Corridor(kothamangalam, munnar,
            .140f to neriamangalam, .321f to BilingualPlace("ചീയപ്പാറ", "Cheeyappara"),
            .345f to BilingualPlace("വാളറ", "Valara"), .583f to adimali,
            .912f to BilingualPlace("പള്ളിവാസൽ", "Pallivasal")),
        "ROAD_PALAKKAD_SHORANUR_OTTAPALAM" to Corridor(PLACE_SHORANUR, BilingualPlace("ഒറ്റപ്പാലം", "Ottapalam"),
            .17f to BilingualPlace("കുളപ്പുള്ളി", "Kulappully"),
            .94f to BilingualPlace("ഒറ്റപ്പാലം", "Ottapalam")),
        "ROAD_PALAKKAD_OTTAPALAM_PIRAYIRI" to Corridor(BilingualPlace("ഒറ്റപ്പാലം", "Ottapalam"), PLACE_PALAKKAD,
            .18f to BilingualPlace("ലക്കിടി", "Lakkidi"),
            .36f to BilingualPlace("പത്തിരിപ്പാല", "Pathirippala"),
            .45f to BilingualPlace("മങ്കര", "Mankara"),
            .87f to BilingualPlace("പിരായിരി", "Pirayiri")),
        "ROAD_PALAKKAD_PALAKKAD_TOWN" to Corridor(BilingualPlace("പിരായിരി", "Pirayiri"), PLACE_PALAKKAD,
            .55f to PLACE_PALAKKAD),
        "ROAD_PALAKKAD_WADAKKANCHERY_THIRUVILWAMALA" to Corridor(PLACE_WADAKKANCHERY, BilingualPlace("തിരുവില്വാമല", "Thiruvilwamala"),
            .36f to BilingualPlace("ചേലക്കര", "Chelakkara"),
            .77f to BilingualPlace("പഴയന്നൂർ", "Pazhayannur"),
            .92f to BilingualPlace("തിരുവില്വാമല", "Thiruvilwamala")),
        "ROAD_PALAKKAD_THIRUVILWAMALA_OTTAPALAM" to Corridor(BilingualPlace("തിരുവില്വാമല", "Thiruvilwamala"), BilingualPlace("ഒറ്റപ്പാലം", "Ottapalam"),
            .28f to BilingualPlace("കൊണ്ടാഴി", "Kondazhy"),
            .79f to BilingualPlace("മായന്നൂർ", "Mayannur")),
        "ROAD_PALAKKAD_KUTHIRAN_PALAKKAD" to Corridor(PLACE_KUTHIRAN, PLACE_PALAKKAD,
            .26f to BilingualPlace("വടക്കഞ്ചേരി", "Vadakkenchery"),
            .40f to BilingualPlace("ആലത്തൂർ", "Alathur"),
            .72f to BilingualPlace("കുഴൽമന്ദം", "Kuzhalmannam"),
            .86f to BilingualPlace("കണ്ണാടി", "Kannadi"))
    )

    // The downstream town belongs on a through route even when it is beyond
    // this particular mesh segment. Never fill spare panels with unrelated cities.
    private fun throughRows(id: String, dir: Int, fraction: Float): List<DirectionBoardRow> {
        val road = corridors.getValue(id)
        val next = when (id) {
            "ROAD_NH544_MANNUTHY_TO_KUTHIRAN" -> if (dir > 0) PLACE_PALAKKAD else null
            "ROAD_NH544_KUTHIRAN_EAST_PALAKKAD" -> if (dir < 0) PLACE_MANNUTHY else null
            "ROAD_NH544_MANNUTHY_TO_PALIYEKKARA" -> if (dir > 0) PLACE_CHALAKUDY else null
            "ROAD_NH544_PALIYEKKARA_TO_CHALAKUDY" -> if (dir > 0) PLACE_ANGAMALY else PLACE_MANNUTHY
            "ROAD_GHAT_NH544" -> if (dir < 0) PLACE_PALIYEKKARA else null
            "ROAD_NH66_CHAVAKKAD_TO_TRIPRAYAR" -> if (dir > 0) PLACE_KODUNGALLUR else null
            "ROAD_NH66_TRIPRAYAR_TO_KOTTAPURAM" -> if (dir < 0) PLACE_CHAVAKKAD else null
            "ROAD_THRISSUR_TO_SHORANUR" -> if (dir > 0) BilingualPlace("ഒറ്റപ്പാലം", "Ottapalam") else null
            "ROAD_PALAKKAD_SHORANUR_OTTAPALAM" -> if (dir > 0) PLACE_PALAKKAD else PLACE_SHORANUR
            "ROAD_PALAKKAD_OTTAPALAM_PIRAYIRI" -> if (dir > 0) PLACE_PALAKKAD else PLACE_SHORANUR
            "ROAD_PALAKKAD_PALAKKAD_TOWN" -> if (dir < 0) BilingualPlace("ഒറ്റപ്പാലം", "Ottapalam") else null
            "ROAD_PALAKKAD_WADAKKANCHERY_THIRUVILWAMALA" -> if (dir > 0) PLACE_PALAKKAD else PLACE_WADAKKANCHERY
            "ROAD_PALAKKAD_THIRUVILWAMALA_OTTAPALAM" -> if (dir > 0) PLACE_PALAKKAD else BilingualPlace("ചേലക്കര", "Chelakkara")
            "ROAD_PALAKKAD_KUTHIRAN_PALAKKAD" -> if (dir > 0) PLACE_PALAKKAD else PLACE_MANNUTHY
            else -> null
        }
        val rows = road.ahead(fraction, dir)
        return if (next == null || rows.size >= 3) rows else rows + DirectionBoardRow(next, DirectionArrow.STRAIGHT)
    }

    private fun highway(id: String) = when {
        id.startsWith("ROAD_NH544_") || id == "ROAD_GHAT_NH544" || id == "ROAD_PALAKKAD_KUTHIRAN_PALAKKAD" -> "NH 544"
        id.startsWith("ROAD_NH66_") -> "NH 66"
        id == "ROAD_GHAT_NH85" -> "NH 85"
        else -> null
    }

    private data class PlacedAnchor(
        val roadId: String,
        val distM: Float,
        val sideSign: Float,
        val type: DirectionBoardType,
        val x: Float,
        val z: Float
    )

    /**
     * Deterministically generates all Type A, Type B, and Type C direction boards across every
     * road and every junction in the supplied road network.
     */
    fun buildAllBoards(
        roads: List<ThrissurOsmRoad>,
        bellmouths: List<RoadJunctionBellmouth> = ThrissurRoadRepository.getJunctionBellmouths()
    ): List<DirectionBoardSpec> {
        if (roads.isEmpty()) return emptyList()
        val roadsById = roads.associateBy { it.id }
        val results = ArrayList<DirectionBoardSpec>(256)
        val placed = ArrayList<PlacedAnchor>(256)
        var seqId = 0

        fun isTooCloseToExisting(roadId: String, distM: Float, sideSign: Float, type: DirectionBoardType, x: Float, z: Float): Boolean {
            for (i in 0 until placed.size) {
                val p = placed[i]
                if (type == DirectionBoardType.TYPE_B_GANTRY && p.type == DirectionBoardType.TYPE_B_GANTRY && p.roadId == roadId) {
                    if (abs(p.distM - distM) < MIN_GANTRY_SPACING_M) return true
                }
                if (p.roadId == roadId) {
                    val sameSide = (sideSign == 0f || p.sideSign == 0f || p.sideSign == sideSign)
                    val minGap = if (type == DirectionBoardType.TYPE_B_GANTRY || p.type == DirectionBoardType.TYPE_B_GANTRY) 52f else MIN_SAME_SIDE_SPACING_M
                    if (sameSide && abs(p.distM - distM) < minGap) return true
                }
                val d = hypot(p.x - x, p.z - z)
                if (d < 16f) return true
            }
            return false
        }

        val reservation = com.bharatbussim.game.model.RoadReservation.buildOrGet(roads)
        ThrissurFuelStationSystem.ensurePlacements(roads)
        val endCaps = ThrissurRoadRepository.getRoadEndCaps()
        val continuationPartners = mapOf(
            "ROAD_NH544_MANNUTHY_TO_PALIYEKKARA" to "ROAD_NH544_PALIYEKKARA_TO_CHALAKUDY",
            "ROAD_NH544_PALIYEKKARA_TO_CHALAKUDY" to "ROAD_NH544_MANNUTHY_TO_PALIYEKKARA",
            "ROAD_NH66_CHAVAKKAD_TO_TRIPRAYAR" to "ROAD_NH66_TRIPRAYAR_TO_KOTTAPURAM",
            "ROAD_NH66_TRIPRAYAR_TO_KOTTAPURAM" to "ROAD_NH66_CHAVAKKAD_TO_TRIPRAYAR"
        )

        fun isPointClearOfOtherRoadsAndProtectedZones(
            px: Float,
            pz: Float,
            selfRoadId: String,
            partnerRoadId: String?,
            extraMarginM: Float
        ): Boolean {
            if (com.bharatbussim.game.model.BusTerminalRegistry.isInsideAnyTerminalPlot(px, pz, marginM = 1.20f + extraMarginM)) {
                return false
            }
            if (!ThrissurFuelStationSystem.isPointClearOfFuelStations(px, pz, extraMargin = 2.4f + extraMarginM)) {
                return false
            }
            if (reservation.signedDistance(px, pz, com.bharatbussim.game.model.ReservationZone.CARRIAGEWAY, 0f, selfRoadId, partnerRoadId) < 0.65f + extraMarginM) {
                return false
            }
            if (reservation.signedDistance(px, pz, com.bharatbussim.game.model.ReservationZone.PLATFORM, 0f, selfRoadId, partnerRoadId) < 0.45f + extraMarginM) {
                return false
            }
            if (reservation.signedDistance(px, pz, com.bharatbussim.game.model.ReservationZone.MEDIAN_ISLAND, 0f, selfRoadId, partnerRoadId) < 0.35f + extraMarginM) {
                return false
            }
            if (reservation.signedDistance(px, pz, com.bharatbussim.game.model.ReservationZone.JUNCTION, 0f, selfRoadId, partnerRoadId) < 0.55f + extraMarginM) {
                return false
            }
            if (reservation.signedDistance(px, pz, com.bharatbussim.game.model.ReservationZone.BUS_STOP_BAY) < 0.35f + extraMarginM) {
                return false
            }
            for (ei in 0 until endCaps.size) {
                val ec = endCaps[ei]
                if (com.bharatbussim.game.model.BusTerminalRegistry.isTerminalGateEndCap(ec.roadId, ec.isStart)) continue
                val d = hypot(px - ec.frame.pos.x, pz - ec.frame.pos.z)
                if (d < ec.frame.halfWidthM + 7.5f + extraMarginM) return false
            }
            return true
        }

        fun isPointClearOfSelfRoad(
            px: Float,
            pz: Float,
            selfRoad: ThrissurOsmRoad,
            minCurbClearM: Float
        ): Boolean {
            val frames = selfRoad.frames
            if (frames.size < 2) return true
            for (i in 0 until frames.lastIndex) {
                val a = frames[i]
                val b = frames[i + 1]
                val dx = b.pos.x - a.pos.x
                val dz = b.pos.z - a.pos.z
                val lenSq = dx * dx + dz * dz
                if (lenSq < 1e-6f) continue
                val t = (((px - a.pos.x) * dx + (pz - a.pos.z) * dz) / lenSq).coerceIn(0f, 1f)
                val qx = a.pos.x + dx * t
                val qz = a.pos.z + dz * t
                val distSq = (px - qx) * (px - qx) + (pz - qz) * (pz - qz)
                if (distSq > 26f * 26f) continue
                val rX = a.right.x + (b.right.x - a.right.x) * t
                val rZ = a.right.z + (b.right.z - a.right.z) * t
                val sSide = if ((px - qx) * rX + (pz - qz) * rZ >= 0f) 1f else -1f
                val interpFrame = if (t < 0.5f) a else b
                val curbOuter = RoadBoardStripConfig.curbInnerOffsetM(selfRoad, interpFrame, sSide) +
                    RoadPlatformConfig.KERB_WIDTH_M
                if (distSq < (curbOuter + minCurbClearM) * (curbOuter + minCurbClearM)) {
                    return false
                }
            }
            return true
        }

        fun isConcaveSharpBend(road: ThrissurOsmRoad, segIdx: Int, distM: Float, sideSign: Float): Boolean {
            val frames = road.frames
            if (frames.size < 4) return false
            var i0 = segIdx.coerceIn(0, frames.lastIndex)
            while (i0 > 0 && distM - frames[i0].cumulativeDist < 14f) i0--
            var i1 = segIdx.coerceIn(0, frames.lastIndex)
            while (i1 < frames.lastIndex && frames[i1].cumulativeDist - distM < 14f) i1++
            if (i1 <= i0) return false
            val t0 = frames[i0].tangent
            val t1 = frames[i1].tangent
            val dot = t0.x * t1.x + t0.z * t1.z
            // Reject on strong road bends (> ~22 deg over +/-14m)
            if (dot < 0.927f) return true
            if (dot < 0.978f) {
                // Reject whenever sideSign sits on the inner (concave) side of a > ~12 deg curve
                val mid = frames[segIdx.coerceIn(0, frames.lastIndex)]
                val turnX = t1.x - t0.x
                val turnZ = t1.z - t0.z
                val sideDotTurn = (mid.right.x * sideSign) * turnX + (mid.right.z * sideSign) * turnZ
                if (sideDotTurn > 0.015f) return true
            }
            return false
        }

        fun tryAddRoadsideBoard(
            road: ThrissurOsmRoad,
            targetDistM: Float,
            travelDir: Int,
            type: DirectionBoardType,
            rows: List<DirectionBoardRow>,
            placeName: BilingualPlace?,
            bypassSpacingForJunction: Boolean = false
        ): Boolean {
            if (road.id.endsWith("_TUBE") || road.frames.size < 2) return false
            if (com.bharatbussim.game.model.BusTerminalRegistry.isTerminalAccessRoad(road.id)) return false
            val totalLen = road.frames.last().cumulativeDist
            if (totalLen < 24f) return false

            // Indian LHT: traffic moving +tangent keeps left (-right); traffic moving -tangent keeps right (+right)
            val sideSign = if (travelDir > 0) -1f else 1f
            val clampedDist = targetDistM.coerceIn(6f, totalLen - 6f)
            val sampled = sampleFrameAtDist(road, clampedDist) ?: return false
            val frame = sampled.first
            val segIdx = sampled.second

            if (!isClearStripAvailable(road, frame, sideSign)) return false
            if (!isClearStripAvailable(road, road.frames[segIdx], sideSign)) return false
            if (!isClearStripAvailable(road, road.frames[(segIdx + 1).coerceAtMost(road.frames.lastIndex)], sideSign)) return false
            val sPrev = sampleFrameAtDist(road, (clampedDist - 5.5f).coerceIn(1f, totalLen - 1f))
            val sNext = sampleFrameAtDist(road, (clampedDist + 5.5f).coerceIn(1f, totalLen - 1f))
            if (sPrev == null || !isClearStripAvailable(road, sPrev.first, sideSign)) return false
            if (sNext == null || !isClearStripAvailable(road, sNext.first, sideSign)) return false
            if (isConcaveSharpBend(road, segIdx, clampedDist, sideSign)) return false

            val boardW = if (type == DirectionBoardType.TYPE_A_ROADSIDE) {
                RoadBoardStripConfig.TYPE_A_BOARD_WIDTH_M
            } else {
                RoadBoardStripConfig.TYPE_C_BOARD_WIDTH_M
            }
            val boardH = if (type == DirectionBoardType.TYPE_A_ROADSIDE) {
                RoadBoardStripConfig.TYPE_A_BOARD_HEIGHT_M
            } else {
                RoadBoardStripConfig.TYPE_C_BOARD_HEIGHT_M
            }
            val bottomY = if (type == DirectionBoardType.TYPE_A_ROADSIDE) TYPE_A_BOTTOM_Y_M else TYPE_C_BOTTOM_Y_M

            val curbMag = RoadBoardStripConfig.curbInnerOffsetM(road, frame, sideSign)
            val islandInnerMag = curbMag + RoadPlatformConfig.KERB_WIDTH_M
            val pavedOuter = RoadBoardStripConfig.pavedOuterOffsetM(road, frame, sideSign)
            // Center the entire board & both pillar bases squarely inside the canonical grey island
            // with symmetric margin from BOTH the inner yellow/black kerb and the outer drain/platform edge.
            val centerLatMag = (islandInnerMag + pavedOuter) * 0.5f

            val minGap = 0.25f
            if (centerLatMag - boardW * 0.5f < islandInnerMag + minGap) return false
            if (centerLatMag + boardW * 0.5f + minGap > pavedOuter) return false

            val cx = frame.pos.x + frame.right.x * (sideSign * centerLatMag)
            val cz = frame.pos.z + frame.right.z * (sideSign * centerLatMag)
            val cy = frame.pos.y + bottomY + boardH * 0.5f

            // Verify adjacent road/junction/terminal clearance at the full platform outer boundary
            // (curb + island + drain + footpath = 6.485m) along +/-5.5m so RoadPlatformConfig never pinches
            // or suppresses the island beneath this board into a narrow 2.91m footpath.
            val partnerId = continuationPartners[road.id]
            val fullPlatOuter = curbMag + RoadPlatformConfig.TOTAL_WITH_ISLAND_M
            val spanFrames = arrayOf(sPrev.first, frame, sNext.first)
            for (sf in spanFrames) {
                val sCurb = RoadBoardStripConfig.curbInnerOffsetM(road, sf, sideSign)
                val probeMid = sCurb + RoadPlatformConfig.KERB_WIDTH_M + RoadPlatformConfig.ISLAND_WIDTH_M * 0.5f
                val probeOuter = sCurb + RoadPlatformConfig.TOTAL_WITH_ISLAND_M
                val mx = sf.pos.x + sf.right.x * (sideSign * probeMid)
                val mz = sf.pos.z + sf.right.z * (sideSign * probeMid)
                val oxp = sf.pos.x + sf.right.x * (sideSign * probeOuter)
                val ozp = sf.pos.z + sf.right.z * (sideSign * probeOuter)
                if (!isPointClearOfOtherRoadsAndProtectedZones(mx, mz, road.id, partnerId, 0.25f) ||
                    !isPointClearOfOtherRoadsAndProtectedZones(oxp, ozp, road.id, partnerId, 0.10f)
                ) {
                    return false
                }
            }
            if (reservation.signedDistance(cx, cz, com.bharatbussim.game.model.ReservationZone.CARRIAGEWAY, 0f, road.id, partnerId) < 1.25f) {
                return false
            }

            if (!bypassSpacingForJunction && isTooCloseToExisting(road.id, clampedDist, sideSign, type, cx, cz)) {
                return false
            }
            // Even for junction boards, avoid literal 3D physical overlap with an already-placed board
            if (bypassSpacingForJunction) {
                for (i in 0 until placed.size) {
                    val p = placed[i]
                    if (hypot(p.x - cx, p.z - cz) < 10f) return false
                }
            }

            // Strictly orthonormal horizontal basis facing oncoming traffic with zero tilt or random rotation:
            // travelDir = +1 -> driver moves +tangent, driver's screen right = +right, faceNormal = -tangent
            // travelDir = -1 -> driver moves -tangent, driver's screen right = -right, faceNormal = +tangent
            val tLen = hypot(frame.tangent.x, frame.tangent.z).coerceAtLeast(1e-4f)
            val tx = frame.tangent.x / tLen
            val tz = frame.tangent.z / tLen
            var rx = tz
            var rz = -tx
            if (rx * frame.right.x + rz * frame.right.z < 0f) {
                rx = -rx; rz = -rz
            }
            val boardRightX = rx * travelDir
            val boardRightZ = rz * travelDir
            val faceNormalX = -tx * travelDir
            val faceNormalZ = -tz * travelDir

            // Uniform slim grey metal pillars behind the board (same style & proportional spacing on all boards)
            val pillarHalfSpan = (boardW * 0.28f).coerceIn(0.48f, 0.78f)
            val p1x = cx - boardRightX * pillarHalfSpan
            val p1z = cz - boardRightZ * pillarHalfSpan
            val p2x = cx + boardRightX * pillarHalfSpan
            val p2z = cz + boardRightZ * pillarHalfSpan

            // Validate full board envelope (center, both cabinet ends, AND both rear-shifted pillar bases)
            // against self-road curves, all intersecting road platforms/carriageways, bellmouths, end caps, fuel stations, & terminals
            val backShift = -(0.08f + 0.055f + 0.045f) // matches DirectionBoardGlRenderer rear pillar offset
            val halfSpanCheck = boardW * 0.5f + 0.15f
            val end1X = cx - boardRightX * halfSpanCheck
            val end1Z = cz - boardRightZ * halfSpanCheck
            val end2X = cx + boardRightX * halfSpanCheck
            val end2Z = cz + boardRightZ * halfSpanCheck
            val p1RearX = p1x + faceNormalX * backShift
            val p1RearZ = p1z + faceNormalZ * backShift
            val p2RearX = p2x + faceNormalX * backShift
            val p2RearZ = p2z + faceNormalZ * backShift
            if (!isPointClearOfSelfRoad(cx, cz, road, 0.50f) ||
                !isPointClearOfSelfRoad(end1X, end1Z, road, 0.30f) ||
                !isPointClearOfSelfRoad(end2X, end2Z, road, 0.30f) ||
                !isPointClearOfSelfRoad(p1RearX, p1RearZ, road, 0.40f) ||
                !isPointClearOfSelfRoad(p2RearX, p2RearZ, road, 0.40f) ||
                !isPointClearOfOtherRoadsAndProtectedZones(cx, cz, road.id, partnerId, 0.25f) ||
                !isPointClearOfOtherRoadsAndProtectedZones(end1X, end1Z, road.id, partnerId, 0.20f) ||
                !isPointClearOfOtherRoadsAndProtectedZones(end2X, end2Z, road.id, partnerId, 0.20f) ||
                !isPointClearOfOtherRoadsAndProtectedZones(p1RearX, p1RearZ, road.id, partnerId, 0.25f) ||
                !isPointClearOfOtherRoadsAndProtectedZones(p2RearX, p2RearZ, road.id, partnerId, 0.25f)
            ) {
                return false
            }

            val texKey = buildTextureKey(type, "", rows, placeName)
            val spec = DirectionBoardSpec(
                id = "dir_board_${seqId++}",
                roadId = road.id,
                segmentIndex = segIdx,
                distAlongM = clampedDist,
                type = type,
                sideSign = sideSign,
                travelDir = travelDir,
                centerX = cx,
                centerY = cy,
                centerZ = cz,
                boardRightX = boardRightX,
                boardRightZ = boardRightZ,
                faceNormalX = faceNormalX,
                faceNormalZ = faceNormalZ,
                widthM = boardW,
                heightM = boardH,
                depthM = 0.08f,
                pillar1X = p1x,
                pillar1Z = p1z,
                pillar2X = p2x,
                pillar2Z = p2z,
                groundY = frame.pos.y + RoadBoardStripConfig.islandSurfaceLiftM(road, frame, sideSign),
                pillarRadiusM = 0.055f,
                pillarBaseHalfWidthM = RoadBoardStripConfig.PILLAR_BASE_M * 0.5f,
                headerText = "",
                rows = rows,
                placeName = placeName,
                textureKey = texKey,
                emitPillars = true
            )
            results.add(spec)
            placed.add(PlacedAnchor(road.id, clampedDist, sideSign, type, cx, cz))
            return true
        }

        fun tryAddGantryStation(
            road: ThrissurOsmRoad,
            targetDistM: Float,
            fwdSections: List<DirectionBoardRow>,
            revSections: List<DirectionBoardRow>?,
            welcome: Boolean = false
        ): Boolean {
            if (road.id.endsWith("_TUBE") || road.frames.size < 2) return false
            val totalLen = road.frames.last().cumulativeDist
            if (totalLen < 120f) return false

            val clampedDist = targetDistM.coerceIn(45f, totalLen - 45f)
            val sampled = sampleFrameAtDist(road, clampedDist) ?: return false
            val frame = sampled.first
            val segIdx = sampled.second

            // Both left and right clear strips must be open across the full span so both gantry pillars stand strictly inside them
            val nextIdx = (segIdx + 1).coerceAtMost(road.frames.lastIndex)
            if (!isClearStripAvailable(road, frame, -1f) ||
                !isClearStripAvailable(road, road.frames[segIdx], -1f) ||
                !isClearStripAvailable(road, road.frames[nextIdx], -1f)
            ) return false
            if (!isClearStripAvailable(road, frame, 1f) ||
                !isClearStripAvailable(road, road.frames[segIdx], 1f) ||
                !isClearStripAvailable(road, road.frames[nextIdx], 1f)
            ) return false

            val leftIslandInner = RoadBoardStripConfig.curbInnerOffsetM(road, frame, -1f) + RoadPlatformConfig.KERB_WIDTH_M
            val rightIslandInner = RoadBoardStripConfig.curbInnerOffsetM(road, frame, 1f) + RoadPlatformConfig.KERB_WIDTH_M
            val leftPaved = RoadBoardStripConfig.pavedOuterOffsetM(road, frame, -1f)
            val rightPaved = RoadBoardStripConfig.pavedOuterOffsetM(road, frame, 1f)
            // Center each gantry pillar squarely in the canonical raised grey island on both sides
            val leftPillarLat = if (welcome) frame.halfWidthM + 1.33f else (leftIslandInner + leftPaved) * 0.5f
            val rightPillarLat = if (welcome) frame.halfWidthM + 1.33f else (rightIslandInner + rightPaved) * 0.5f
            if (leftPillarLat < leftIslandInner + 0.45f || leftPillarLat + 0.45f > leftPaved) return false
            if (rightPillarLat < rightIslandInner + 0.45f || rightPillarLat + 0.45f > rightPaved) return false

            val tLen = hypot(frame.tangent.x, frame.tangent.z).coerceAtLeast(1e-4f)
            val tx = frame.tangent.x / tLen
            val tz = frame.tangent.z / tLen
            var rx = tz
            var rz = -tx
            if (rx * frame.right.x + rz * frame.right.z < 0f) {
                rx = -rx; rz = -rz
            }

            val pLeftX = frame.pos.x - rx * leftPillarLat
            val pLeftZ = frame.pos.z - rz * leftPillarLat
            val pRightX = frame.pos.x + rx * rightPillarLat
            val pRightZ = frame.pos.z + rz * rightPillarLat

            val spanM = leftPillarLat + rightPillarLat
            val boardW = spanM + 0.40f
            val boardH = (boardW * 0.145f).coerceIn(2.45f, 3.25f)

            val baseCx = (pLeftX + pRightX) * 0.5f
            val baseCz = (pLeftZ + pRightZ) * 0.5f
            val gantryIslandLift = min(
                RoadBoardStripConfig.islandSurfaceLiftM(road, frame, -1f),
                RoadBoardStripConfig.islandSurfaceLiftM(road, frame, 1f)
            )
            val gantryGroundY = frame.pos.y + gantryIslandLift
            val cy = gantryGroundY + GANTRY_CLEARANCE_Y_M + boardH * 0.5f

            if (isTooCloseToExisting(road.id, clampedDist, 0f, DirectionBoardType.TYPE_B_GANTRY, baseCx, baseCz)) {
                return false
            }
            val partnerId = continuationPartners[road.id]
            if (!isPointClearOfOtherRoadsAndProtectedZones(pLeftX, pLeftZ, road.id, partnerId, 0.35f) ||
                !isPointClearOfOtherRoadsAndProtectedZones(pRightX, pRightZ, road.id, partnerId, 0.35f) ||
                !isPointClearOfOtherRoadsAndProtectedZones(baseCx, baseCz, road.id, partnerId, 0.20f)
            ) {
                return false
            }

            val pillarRadius = 0.15f
            val cabinetDepth = 0.14f
            // Offset each carriageway's front cabinet symmetrically forward of the shared central truss/pillar plane
            val halfPairOffset = pillarRadius + cabinetDepth + 0.04f

            // Forward carriageway (+1) gantry cabinet: faces -tangent
            val header = highway(road.id) ?: return false
            val fwdTexKey = buildTextureKey(DirectionBoardType.TYPE_B_GANTRY, header, fwdSections, null)
            val fwdSpec = DirectionBoardSpec(
                id = "dir_board_${seqId++}",
                roadId = road.id,
                segmentIndex = segIdx,
                distAlongM = clampedDist,
                type = DirectionBoardType.TYPE_B_GANTRY,
                sideSign = 0f,
                travelDir = 1,
                centerX = baseCx - tx * halfPairOffset,
                centerY = cy,
                centerZ = baseCz - tz * halfPairOffset,
                boardRightX = rx,
                boardRightZ = rz,
                faceNormalX = -tx,
                faceNormalZ = -tz,
                widthM = boardW,
                heightM = boardH,
                depthM = cabinetDepth,
                pillar1X = pLeftX,
                pillar1Z = pLeftZ,
                pillar2X = pRightX,
                pillar2Z = pRightZ,
                groundY = gantryGroundY,
                pillarRadiusM = pillarRadius,
                pillarBaseHalfWidthM = 0.28f,
                headerText = header,
                rows = fwdSections,
                placeName = null,
                textureKey = fwdTexKey,
                emitPillars = true
            )
            results.add(fwdSpec)

            // Opposite carriageway (-1) gantry cabinet on two-way highways: faces +tangent, shares pillars behind both cabinets
            if (revSections != null && revSections.isNotEmpty()) {
                val revTexKey = buildTextureKey(DirectionBoardType.TYPE_B_GANTRY, header, revSections, null)
                val revSpec = DirectionBoardSpec(
                    id = "dir_board_${seqId++}",
                    roadId = road.id,
                    segmentIndex = segIdx,
                    distAlongM = clampedDist,
                    type = DirectionBoardType.TYPE_B_GANTRY,
                    sideSign = 0f,
                    travelDir = -1,
                    centerX = baseCx + tx * halfPairOffset,
                    centerY = cy,
                    centerZ = baseCz + tz * halfPairOffset,
                    boardRightX = -rx,
                    boardRightZ = -rz,
                    faceNormalX = tx,
                    faceNormalZ = tz,
                    widthM = boardW,
                    heightM = boardH,
                    depthM = cabinetDepth,
                    pillar1X = pLeftX,
                    pillar1Z = pLeftZ,
                    pillar2X = pRightX,
                    pillar2Z = pRightZ,
                    groundY = gantryGroundY,
                    pillarRadiusM = pillarRadius,
                    pillarBaseHalfWidthM = 0.28f,
                    headerText = header,
                    rows = revSections,
                    placeName = null,
                    textureKey = revTexKey,
                    emitPillars = false
                )
                results.add(revSpec)
            }

            placed.add(PlacedAnchor(road.id, clampedDist, 0f, DirectionBoardType.TYPE_B_GANTRY, baseCx, baseCz))
            return true
        }

        // =====================================================================
        // PASS 1: Mandatory Type A Roadside Direction Board BEFORE EVERY JUNCTION
        // =====================================================================
        for (i in 0 until bellmouths.size) {
            val bm = bellmouths[i]
            val branchRoad = roadsById[bm.branchRoadId]
            val trunkRoad = roadsById[bm.trunkRoadId]

            // 1A. Branch road approaching the junction
            val trunk = corridors[bm.trunkRoadId] ?: continue
            val end = corridors[bm.trunkRoadIdAfter] ?: trunk
            val stand = BusTerminalRegistry.allTerminals().firstOrNull { it.entryRoadId == bm.branchRoadId }
            if (BusTerminalRegistry.isTerminalExitRoad(bm.branchRoadId)) continue
            val branch = corridors[bm.branchRoadId]
            val branchPlace = if (stand != null) BilingualPlace(stand.malayalamName, stand.englishName)
                else if (bm.isBranchStart) branch?.end ?: continue else branch?.start ?: continue
            if (branchRoad != null && !branchRoad.id.endsWith("_TUBE") && branchRoad.frames.size >= 2) {
                val branchLen = branchRoad.frames.last().cumulativeDist
                val adv = min(JUNCTION_ADVANCE_M, branchLen * 0.38f).coerceAtLeast(16f)
                val travelDir = if (bm.isBranchStart) -1 else 1
                val distM = if (bm.isBranchStart) adv else (branchLen - adv)

                // Compute geometric left vs right destination along the trunk road
                val approachDirX = if (bm.isBranchStart) -bm.bTip.tangent.x else bm.bTip.tangent.x
                val approachDirZ = if (bm.isBranchStart) -bm.bTip.tangent.z else bm.bTip.tangent.z
                val approachRightX = approachDirZ
                val approachRightZ = -approachDirX
                val trunkFwdDotRight = bm.tCenter.tangent.x * approachRightX + bm.tCenter.tangent.z * approachRightZ

                val trunkFwdPlace = end.end
                val trunkRevPlace = trunk.start
                val leftPlace = if (trunkFwdDotRight < 0f) trunkFwdPlace else trunkRevPlace
                val rightPlace = if (trunkFwdDotRight < 0f) trunkRevPlace else trunkFwdPlace

                val rows = buildUniqueRows(
                    if (trunkRoad?.oneWayClockwise == true) listOf(DirectionBoardRow(trunkFwdPlace,
                        if (trunkFwdDotRight < 0f) DirectionArrow.LEFT else DirectionArrow.RIGHT))
                    else listOf(DirectionBoardRow(leftPlace, DirectionArrow.LEFT),
                        DirectionBoardRow(rightPlace, DirectionArrow.RIGHT))
                )
                for (slideM in floatArrayOf(0f, 10f, 20f, -8f, 30f)) {
                    val candidateDist = distM - travelDir * slideM
                    if (candidateDist <= 10f || candidateDist >= branchLen - 10f) continue
                    if (tryAddRoadsideBoard(
                            road = branchRoad,
                            targetDistM = candidateDist,
                            travelDir = travelDir,
                            type = DirectionBoardType.TYPE_A_ROADSIDE,
                            rows = rows,
                            placeName = null,
                            bypassSpacingForJunction = true
                        )
                    ) {
                        break
                    }
                }
            }

            // 1B. Trunk road approaching the junction (forward +tangent, and reverse -tangent if two-way)
            if (trunkRoad != null && !trunkRoad.id.endsWith("_TUBE") && trunkRoad.frames.size >= 2) {
                val trunkLen = trunkRoad.frames.last().cumulativeDist
                // Use the throat position to handle a branch whose tip runs parallel to the trunk.
                val branchOutX = bm.bThroat.pos.x - bm.tCenter.pos.x
                val branchOutZ = bm.bThroat.pos.z - bm.tCenter.pos.z
                val fwdDist = bm.tCenter.cumulativeDist - JUNCTION_ADVANCE_M
                if (fwdDist > 12f && fwdDist < trunkLen - 12f) {
                    val branchDotRight = branchOutX * bm.tCenter.right.x + branchOutZ * bm.tCenter.right.z
                    val branchArrow = if (branchDotRight < 0f) DirectionArrow.LEFT else DirectionArrow.RIGHT
                    val rows = buildUniqueRows(
                        listOf(
                            DirectionBoardRow(end.end, DirectionArrow.STRAIGHT),
                            DirectionBoardRow(branchPlace, branchArrow)
                        )
                    )
                    for (slideM in floatArrayOf(0f, 10f, 20f, -8f, 30f)) {
                        val candidateDist = fwdDist - slideM
                        if (candidateDist <= 12f || candidateDist >= trunkLen - 12f) continue
                        if (tryAddRoadsideBoard(
                                road = trunkRoad,
                                targetDistM = candidateDist,
                                travelDir = 1,
                                type = DirectionBoardType.TYPE_A_ROADSIDE,
                                rows = rows,
                                placeName = null,
                                bypassSpacingForJunction = true
                            )
                        ) {
                            break
                        }
                    }
                }

                // Reverse approach (-tangent) for two-way roads
                if (!trunkRoad.oneWayClockwise) {
                    val reverseRoad = if (GhatSurface.palakkad(bm.branchRoadId))
                        roadsById[bm.trunkRoadIdAfter] ?: trunkRoad else trunkRoad
                    val reverseLen = reverseRoad.frames.last().cumulativeDist
                    val revDist = (if (reverseRoad === trunkRoad) bm.tCenter.cumulativeDist else 0f) + JUNCTION_ADVANCE_M
                    if (revDist > 12f && revDist < reverseLen - 12f) {
                        val revRightX = -bm.tCenter.right.x
                        val revRightZ = -bm.tCenter.right.z
                        val branchDotRevRight = branchOutX * revRightX + branchOutZ * revRightZ
                        val branchArrow = if (branchDotRevRight < 0f) DirectionArrow.LEFT else DirectionArrow.RIGHT
                        val rows = buildUniqueRows(
                            listOf(
                                DirectionBoardRow(trunk.start, DirectionArrow.STRAIGHT),
                                DirectionBoardRow(branchPlace, branchArrow)
                            )
                        )
                        for (slideM in floatArrayOf(0f, 10f, 20f, -8f, 30f)) {
                            val candidateDist = revDist + slideM
                            if (candidateDist <= 12f || candidateDist >= reverseLen - 12f) continue
                            if (tryAddRoadsideBoard(
                                    road = reverseRoad,
                                    targetDistM = candidateDist,
                                    travelDir = -1,
                                    type = DirectionBoardType.TYPE_A_ROADSIDE,
                                    rows = rows,
                                    placeName = null,
                                    bypassSpacingForJunction = true
                                )
                            ) {
                                break
                            }
                        }
                    }
                }
            }
        }

        // =====================================================================
        // PASS 2: Fixed-Interval Type B Gantries on ALL Highway Corridors
        // =====================================================================
        for (road in roads) {
            val corridor = corridors[road.id] ?: continue
            if (road.frames.size < 2) continue
            val length = road.frames.last().cumulativeDist
            if (length < 28f) continue
            val ghat = road.id == "ROAD_GHAT_NH85"
            if (ghat) {
                // Just before the Periyar crossing and the forest ascent.
                val greeting = BilingualPlace("മൂന്നാറിലേക്ക് സ്വാഗതം", "Welcome to Munnar")
                for (at in 4050 downTo 3760 step 10) {
                    if (tryAddGantryStation(road, at.toFloat(),
                            listOf(DirectionBoardRow(greeting, DirectionArrow.STRAIGHT)), null, true)) break
                }
            } else if (highway(road.id) != null && length >= 160f) {
                var d = min(140f, length * .25f)
                while (d <= length - 90f) {
                    tryAddGantryStation(road, d, throughRows(road.id, 1, d/length),
                        if (road.oneWayClockwise) null else throughRows(road.id, -1, d/length))
                    d += INTERVAL_TYPE_B_M
                }
            }
            // Only actual junctions receive turn arrows. Reassurance signs list
            // the next destinations in traversal order and never repeat passed towns.
            for (dir in if (road.oneWayClockwise) intArrayOf(1) else intArrayOf(1,-1)) {
                var d = START_END_MARGIN_M + if (dir > 0) 20f else 60f
                while (d <= length - START_END_MARGIN_M) {
                    tryAddRoadsideBoard(road, d, dir, DirectionBoardType.TYPE_A_ROADSIDE,
                        corridor.ahead(d/length, dir), null)
                    d += if (ghat) 1320f else if (GhatSurface.regionalOrPalakkad(road.id)) 640f else INTERVAL_TYPE_A_M
                }
                for ((station, place) in corridor.stops) {
                    tryAddRoadsideBoard(road, station * length, dir, DirectionBoardType.TYPE_C_NAME, emptyList(), place)
                }
            }
        }
        return results
    }

    private fun buildUniqueRows(candidates: List<DirectionBoardRow>): List<DirectionBoardRow> {
        val seen = HashSet<String>(4)
        val out = ArrayList<DirectionBoardRow>(3)
        for (i in 0 until candidates.size) {
            val r = candidates[i]
            if (seen.add(r.place.english)) {
                out.add(r)
                if (out.size >= 3) break
            }
        }
        return out
    }

    private fun isClearStripAvailable(road: ThrissurOsmRoad, frame: RoadFrame, sideSign: Float): Boolean {
        if (!GhatSurface.regionalOrPalakkad(road.id) && frame.pos.y > 0.24f) return false
        val covered = if (sideSign < 0f) frame.leftEdgeCovered else frame.rightEdgeCovered
        if (covered) return false
        if (KeralaRoadMeshBuilder.isInsideTollPlazaFlare(road.id, frame.pos.z)) return false
        if (RoadBoardStripConfig.islandFadeFactor(road, frame) < 0.92f) return false
        if (KeralaMedianAndServiceBuilder.serviceRoadSideExtentM(road, frame, sideSign) > 0.25f) return false
        val curbMag = RoadBoardStripConfig.curbInnerOffsetM(road, frame, sideSign)
        val pavedOuter = RoadBoardStripConfig.pavedOuterOffsetM(road, frame, sideSign)
        val islandW = pavedOuter - curbMag - RoadPlatformConfig.KERB_WIDTH_M
        if (islandW < RoadBoardStripConfig.CANONICAL_ISLAND_WIDTH_M - 0.15f) return false

        // Reject if a nearby bus terminal compound wall pinches the full island+drain+footpath (6.485m),
        // which causes RoadPlatformConfig to suppress the signboard island down to a 2.91m footpath.
        val outX = frame.right.x * sideSign
        val outZ = frame.right.z * sideSign
        val curbX = frame.pos.x + outX * curbMag
        val curbZ = frame.pos.z + outZ * curbMag
        val termLimit = KeralaRoadMeshBuilder.terminalVergeLimit(curbX, curbZ, outX, outZ)
        val requiredOuterFromCurb = RoadPlatformConfig.TOTAL_WITH_ISLAND_M + 0.45f
        if (termLimit < requiredOuterFromCurb) return false

        return true
    }

    private fun sampleFrameAtDist(road: ThrissurOsmRoad, distM: Float): Pair<RoadFrame, Int>? {
        val frames = road.frames
        if (frames.size < 2) return null
        if (distM <= frames.first().cumulativeDist) return frames.first() to 0
        if (distM >= frames.last().cumulativeDist) return frames.last() to (frames.size - 2)

        // Binary search for exact segment
        var lo = 0
        var hi = frames.size - 2
        while (lo <= hi) {
            val mid = (lo + hi) ushr 1
            val d0 = frames[mid].cumulativeDist
            val d1 = frames[mid + 1].cumulativeDist
            when {
                distM < d0 -> hi = mid - 1
                distM > d1 -> lo = mid + 1
                else -> {
                    val span = (d1 - d0).coerceAtLeast(1e-4f)
                    val t = ((distM - d0) / span).coerceIn(0f, 1f)
                    val a = frames[mid]
                    val b = frames[mid + 1]
                    val tx = a.tangent.x + (b.tangent.x - a.tangent.x) * t
                    val tz = a.tangent.z + (b.tangent.z - a.tangent.z) * t
                    val tLen = hypot(tx, tz).coerceAtLeast(1e-4f)
                    val ntx = tx / tLen
                    val ntz = tz / tLen
                    val interp = RoadFrame(
                        pos = Vec3(
                            a.pos.x + (b.pos.x - a.pos.x) * t,
                            a.pos.y + (b.pos.y - a.pos.y) * t,
                            a.pos.z + (b.pos.z - a.pos.z) * t
                        ),
                        tangent = Vec3(ntx, 0f, ntz),
                        right = Vec3(ntz, 0f, -ntx),
                        cumulativeDist = distM,
                        halfWidthM = a.halfWidthM + (b.halfWidthM - a.halfWidthM) * t,
                        junctionClearanceM = min(a.junctionClearanceM, b.junctionClearanceM),
                        leftEdgeCovered = a.leftEdgeCovered || b.leftEdgeCovered,
                        rightEdgeCovered = a.rightEdgeCovered || b.rightEdgeCovered,
                        centerCovered = a.centerCovered || b.centerCovered,
                        medianHalfWidthM = a.medianHalfWidthM + (b.medianHalfWidthM - a.medianHalfWidthM) * t
                    )
                    return interp to mid
                }
            }
        }
        return frames.last() to (frames.size - 2)
    }

    private fun buildTextureKey(
        type: DirectionBoardType,
        header: String,
        rows: List<DirectionBoardRow>,
        place: BilingualPlace?
    ): String {
        val sb = StringBuilder(96)
        sb.append(type.ordinal).append('|').append(header).append('|')
        if (place != null) {
            sb.append(place.malayalam).append(':').append(place.english)
        }
        for (i in 0 until rows.size) {
            val r = rows[i]
            sb.append(';').append(r.place.malayalam).append(':').append(r.place.english).append(':').append(r.arrow.ordinal)
        }
        return sb.toString()
    }
}
