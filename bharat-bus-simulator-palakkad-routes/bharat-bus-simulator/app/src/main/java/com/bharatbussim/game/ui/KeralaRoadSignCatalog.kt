package com.bharatbussim.game.ui

/**
 * Verified master catalog of all Type 1 (Junction), Type 2 (NH 544 / NH 66 Overhead Gantry),
 * and Type 3 (Landmark / Bridge / Place Name) road signs across the Thrissur road network.
 *
 * Content guarantees:
 *  - Every distance across consecutive and shared signs obeys a single consistent chainage table.
 *  - Type 1 distances are plain km numbers (e.g. "7.5", "62"); Type 2 distances include "KM" (e.g. "61 KM").
 *  - Type 2 overhead gantries exist strictly on NH 544 and NH 66 ONLY, with separate directional gantries.
 *  - Authentic Kerala PWD / NHAI Malayalam spellings (e.g. "ഷൊർണൂർ", "വടക്കാഞ്ചേരി", "വടക്കഞ്ചേരി").
 */
internal object KeralaRoadSignCatalog {

    // =========================================================================
    // TYPE 1 — JUNCTION BOARDS (Placed on left verge before turns at all 2-, 3-, 4-way junctions)
    // =========================================================================
    val type1JunctionSigns: List<Type1JunctionSignConfig> = listOf(
        // ---------------------------------------------------------------------
        // JUNCTION A: SAKTHAN STAND / M.O. ROAD / RAILWAY STATION / OLLUR LINK
        // ---------------------------------------------------------------------
        Type1JunctionSignConfig(
            id = "J_A0_SAKTHAN_EXIT_NB",
            anchor = RoadSignAnchor.ByFraction("ROAD_SAKTHAN_TO_SWARAJ", 0.22f),
            travelDir = 1,
            rows = listOf(
                Type1Row("സ്വരാജ് റൗണ്ട്", "Swaraj Round", SignArrowDir.STRAIGHT, "1.5"),
                Type1Row("റെയിൽവേ സ്റ്റേഷൻ", "Railway Station", SignArrowDir.LEFT, "0.6"),
                Type1Row("ഒല്ലൂർ", "Ollur", SignArrowDir.RIGHT, "6.5")
            )
        ),
        Type1JunctionSignConfig(
            id = "J_A1_MO_ROAD_NB_STATION",
            anchor = RoadSignAnchor.ByFraction("ROAD_SAKTHAN_TO_SWARAJ", 0.77f),
            travelDir = 1,
            rows = listOf(
                Type1Row("സ്വരാജ് റൗണ്ട്", "Swaraj Round", SignArrowDir.STRAIGHT, "0.6"),
                Type1Row("റെയിൽവേ സ്റ്റേഷൻ", "Railway Station", SignArrowDir.LEFT, "0.4"),
                Type1Row("പുത്തൻപള്ളി", "Puthanpalli", SignArrowDir.RIGHT, "0.8")
            )
        ),
        Type1JunctionSignConfig(
            id = "J_A2_MO_ROAD_SB_PUTHANPALLI",
            anchor = RoadSignAnchor.ByFraction("ROAD_SAKTHAN_TO_SWARAJ", 0.86f),
            travelDir = -1,
            rows = listOf(
                Type1Row("ശക്തൻ സ്റ്റാൻഡ്", "Sakthan Stand", SignArrowDir.STRAIGHT, "1.0"),
                Type1Row("പുത്തൻപള്ളി", "Puthanpalli", SignArrowDir.LEFT, "0.8"),
                Type1Row("റെയിൽവേ സ്റ്റേഷൻ", "Railway Station", SignArrowDir.RIGHT, "0.4")
            )
        ),
        Type1JunctionSignConfig(
            id = "J_A3_MO_ROAD_SB_SAKTHAN",
            anchor = RoadSignAnchor.ByFraction("ROAD_SAKTHAN_TO_SWARAJ", 0.71f),
            travelDir = -1,
            rows = listOf(
                Type1Row("ഒല്ലൂർ", "Ollur", SignArrowDir.STRAIGHT, "7.0"),
                Type1Row("ശക്തൻ സ്റ്റാൻഡ്", "Sakthan Stand", SignArrowDir.RIGHT, "0.5"),
                Type1Row("റെയിൽവേ സ്റ്റേഷൻ", "Railway Station", SignArrowDir.RIGHT, "0.4")
            )
        ),
        Type1JunctionSignConfig(
            id = "J_A4_OLLUR_RD_NB_SAKTHAN",
            anchor = RoadSignAnchor.ByFraction("ROAD_SAKTHAN_TO_OLLUR", 0.032f),
            travelDir = -1,
            rows = listOf(
                Type1Row("സ്വരാജ് റൗണ്ട്", "Swaraj Round", SignArrowDir.RIGHT, "1.5"),
                Type1Row("ശക്തൻ സ്റ്റാൻഡ്", "Sakthan Stand", SignArrowDir.LEFT, "0.3"),
                Type1Row("റെയിൽവേ സ്റ്റേഷൻ", "Railway Station", SignArrowDir.RIGHT, "0.6")
            )
        ),
        Type1JunctionSignConfig(
            id = "J_A5_SAKTHAN_ENTRY_LINK",
            anchor = RoadSignAnchor.ByFraction("ROAD_SAKTHAN_STAND_ENTRY", 0.26f),
            travelDir = 1,
            rows = listOf(
                Type1Row("ശക്തൻ സ്റ്റാൻഡ്", "Sakthan Stand", SignArrowDir.STRAIGHT, "0.2"),
                Type1Row("റെയിൽവേ സ്റ്റേഷൻ", "Railway Station", SignArrowDir.RIGHT, "0.4"),
                Type1Row("സ്വരാജ് റൗണ്ട്", "Swaraj Round", SignArrowDir.LEFT, "1.3")
            )
        ),
        Type1JunctionSignConfig(
            id = "J_A6_STATION_RD_NB_TCR",
            anchor = RoadSignAnchor.ByFraction("ROAD_STATION_ROAD", 0.22f),
            travelDir = 1,
            rows = listOf(
                Type1Row("സ്വരാജ് റൗണ്ട്", "Swaraj Round", SignArrowDir.STRAIGHT, "1.0"),
                Type1Row("റെയിൽവേ സ്റ്റേഷൻ", "Railway Station", SignArrowDir.LEFT, "0.2"),
                Type1Row("ശക്തൻ സ്റ്റാൻഡ്", "Sakthan Stand", SignArrowDir.RIGHT, "0.6")
            )
        ),
        Type1JunctionSignConfig(
            id = "J_A7_STATION_RD_NB_SWARAJ",
            anchor = RoadSignAnchor.ByFraction("ROAD_STATION_ROAD", 0.84f),
            travelDir = 1,
            rows = listOf(
                Type1Row("സ്വരാജ് റൗണ്ട്", "Swaraj Round", SignArrowDir.STRAIGHT, "0.2"),
                Type1Row("വെസ്റ്റ് ഫോർട്ട്", "West Fort", SignArrowDir.LEFT, "1.6"),
                Type1Row("വടക്കേ സ്റ്റാൻഡ്", "Vadakke Stand", SignArrowDir.RIGHT, "1.5")
            )
        ),
        Type1JunctionSignConfig(
            id = "J_A8_STATION_RD_SB_TCR",
            anchor = RoadSignAnchor.ByFraction("ROAD_STATION_ROAD", 0.72f),
            travelDir = -1,
            rows = listOf(
                Type1Row("ശക്തൻ സ്റ്റാൻഡ്", "Sakthan Stand", SignArrowDir.STRAIGHT, "1.2"),
                Type1Row("റെയിൽവേ സ്റ്റേഷൻ", "Railway Station", SignArrowDir.RIGHT, "0.4"),
                Type1Row("ഒല്ലൂർ", "Ollur", SignArrowDir.LEFT, "7.5")
            )
        ),

        // ---------------------------------------------------------------------
        // JUNCTION B: M.O. ROAD / HIGH ROAD (PUTHANPALLI LINK)
        // ---------------------------------------------------------------------
        Type1JunctionSignConfig(
            id = "J_B1_MO_ROAD_NB_HIGHRD",
            anchor = RoadSignAnchor.ByFraction("ROAD_SAKTHAN_TO_SWARAJ", 0.83f),
            travelDir = 1,
            rows = listOf(
                Type1Row("സ്വരാജ് റൗണ്ട്", "Swaraj Round", SignArrowDir.STRAIGHT, "0.4"),
                Type1Row("പുത്തൻപള്ളി", "Puthanpalli", SignArrowDir.RIGHT, "0.5"),
                Type1Row("ഈസ്റ്റ് ഫോർട്ട്", "East Fort", SignArrowDir.RIGHT, "1.2")
            )
        ),
        Type1JunctionSignConfig(
            id = "J_B2_PUTHANPALLI_WB_MORD",
            anchor = RoadSignAnchor.ByFraction("ROAD_PUTHANPALLI_LINK", 0.12f),
            travelDir = -1,
            rows = listOf(
                Type1Row("സ്വരാജ് റൗണ്ട്", "Swaraj Round", SignArrowDir.RIGHT, "0.8"),
                Type1Row("റെയിൽവേ സ്റ്റേഷൻ", "Railway Station", SignArrowDir.STRAIGHT, "0.5"),
                Type1Row("ശക്തൻ സ്റ്റാൻഡ്", "Sakthan Stand", SignArrowDir.LEFT, "1.1")
            )
        ),

        // ---------------------------------------------------------------------
        // JUNCTION C: SWARAJ ROUND (ALL 4 RADIAL APPROACHES & ALL 5 RING EXITS)
        // ---------------------------------------------------------------------
        Type1JunctionSignConfig(
            id = "J_C0_SWARAJ_RING_SW_EXIT",
            anchor = RoadSignAnchor.ByFraction("ROAD_SWARAJ_ROUND", 0.025f),
            travelDir = 1,
            rows = listOf(
                Type1Row("വെസ്റ്റ് ഫോർട്ട്", "West Fort", SignArrowDir.STRAIGHT, "1.6"),
                Type1Row("റെയിൽവേ സ്റ്റേഷൻ", "Railway Station", SignArrowDir.LEFT, "0.8"),
                Type1Row("ശക്തൻ സ്റ്റാൻഡ്", "Sakthan Stand", SignArrowDir.LEFT, "1.5")
            )
        ),
        Type1JunctionSignConfig(
            id = "J_C1_SWARAJ_SOUTH_APPROACH",
            anchor = RoadSignAnchor.ByFraction("ROAD_SAKTHAN_TO_SWARAJ", 0.93f),
            travelDir = 1,
            rows = listOf(
                Type1Row("വടക്കേ സ്റ്റാൻഡ്", "Vadakke Stand", SignArrowDir.STRAIGHT, "1.5"),
                Type1Row("വെസ്റ്റ് ഫോർട്ട്", "West Fort", SignArrowDir.LEFT, "1.6"),
                Type1Row("മണ്ണുത്തി", "Mannuthy", SignArrowDir.RIGHT, "7.5")
            )
        ),
        Type1JunctionSignConfig(
            id = "J_C2_SWARAJ_WEST_APPROACH",
            anchor = RoadSignAnchor.ByFraction("ROAD_SWARAJ_TO_WEST_FORT", 0.14f),
            travelDir = -1,
            rows = listOf(
                Type1Row("മണ്ണുത്തി", "Mannuthy", SignArrowDir.STRAIGHT, "7.5"),
                Type1Row("വടക്കേ സ്റ്റാൻഡ്", "Vadakke Stand", SignArrowDir.LEFT, "1.5"),
                Type1Row("ശക്തൻ സ്റ്റാൻഡ്", "Sakthan Stand", SignArrowDir.RIGHT, "1.5")
            )
        ),
        Type1JunctionSignConfig(
            id = "J_C3_SWARAJ_NORTH_APPROACH",
            anchor = RoadSignAnchor.ByFraction("ROAD_SWARAJ_TO_VADAKKE", 0.14f),
            travelDir = -1,
            rows = listOf(
                Type1Row("ശക്തൻ സ്റ്റാൻഡ്", "Sakthan Stand", SignArrowDir.STRAIGHT, "1.5"),
                Type1Row("മണ്ണുത്തി", "Mannuthy", SignArrowDir.LEFT, "7.5"),
                Type1Row("വെസ്റ്റ് ഫോർട്ട്", "West Fort", SignArrowDir.RIGHT, "1.6")
            )
        ),
        Type1JunctionSignConfig(
            id = "J_C4_SWARAJ_EAST_APPROACH",
            anchor = RoadSignAnchor.ByFraction("ROAD_SWARAJ_TO_MANNUTHY", 0.025f),
            travelDir = -1,
            rows = listOf(
                Type1Row("വെസ്റ്റ് ഫോർട്ട്", "West Fort", SignArrowDir.STRAIGHT, "1.6"),
                Type1Row("ശക്തൻ സ്റ്റാൻഡ്", "Sakthan Stand", SignArrowDir.LEFT, "1.5"),
                Type1Row("വടക്കേ സ്റ്റാൻഡ്", "Vadakke Stand", SignArrowDir.RIGHT, "1.5")
            )
        ),
        Type1JunctionSignConfig(
            id = "J_C5_SWARAJ_RING_WEST_EXIT",
            anchor = RoadSignAnchor.ByFraction("ROAD_SWARAJ_ROUND", 0.115f),
            travelDir = 1,
            rows = listOf(
                Type1Row("വടക്കേ സ്റ്റാൻഡ്", "Vadakke Stand", SignArrowDir.STRAIGHT, "1.5"),
                Type1Row("വെസ്റ്റ് ഫോർട്ട്", "West Fort", SignArrowDir.LEFT, "1.6"),
                Type1Row("ഗുരുവായൂർ", "Guruvayur", SignArrowDir.LEFT, "26")
            )
        ),
        Type1JunctionSignConfig(
            id = "J_C6_SWARAJ_RING_NORTH_EXIT",
            anchor = RoadSignAnchor.ByFraction("ROAD_SWARAJ_ROUND", 0.390f),
            travelDir = 1,
            rows = listOf(
                Type1Row("ഈസ്റ്റ് ഫോർട്ട്", "East Fort", SignArrowDir.STRAIGHT, "1.2"),
                Type1Row("വടക്കേ സ്റ്റാൻഡ്", "Vadakke Stand", SignArrowDir.LEFT, "1.5"),
                Type1Row("ഷൊർണൂർ", "Shoranur", SignArrowDir.LEFT, "33")
            )
        ),
        Type1JunctionSignConfig(
            id = "J_C7_SWARAJ_RING_EAST_EXIT",
            anchor = RoadSignAnchor.ByFraction("ROAD_SWARAJ_ROUND", 0.675f),
            travelDir = 1,
            rows = listOf(
                Type1Row("ശക്തൻ സ്റ്റാൻഡ്", "Sakthan Stand", SignArrowDir.STRAIGHT, "1.5"),
                Type1Row("മണ്ണുത്തി", "Mannuthy", SignArrowDir.LEFT, "7.5"),
                Type1Row("പീച്ചി ഡാം", "Peechi Dam", SignArrowDir.LEFT, "22.5")
            )
        ),
        Type1JunctionSignConfig(
            id = "J_C8_SWARAJ_RING_SOUTH_EXIT",
            anchor = RoadSignAnchor.ByFraction("ROAD_SWARAJ_ROUND", 0.845f),
            travelDir = 1,
            rows = listOf(
                Type1Row("റെയിൽവേ സ്റ്റേഷൻ", "Railway Station", SignArrowDir.STRAIGHT, "0.8"),
                Type1Row("ശക്തൻ സ്റ്റാൻഡ്", "Sakthan Stand", SignArrowDir.LEFT, "1.5"),
                Type1Row("ഒല്ലൂർ", "Ollur", SignArrowDir.LEFT, "8")
            )
        ),

        // ---------------------------------------------------------------------
        // JUNCTION D: VADAKKE STAND (SH 22) & WEST FORT 3-WAY (M.G. RD / SH 75 / SH 69)
        // ---------------------------------------------------------------------
        Type1JunctionSignConfig(
            id = "J_D1_VADAKKE_NB",
            anchor = RoadSignAnchor.ByFraction("ROAD_SWARAJ_TO_VADAKKE", 0.72f),
            travelDir = 1,
            rows = listOf(
                Type1Row("വടക്കാഞ്ചേരി", "Wadakkanchery", SignArrowDir.RIGHT, "16.5"),
                Type1Row("ഷൊർണൂർ", "Shoranur", SignArrowDir.RIGHT, "31.5"),
                Type1Row("വടക്കേ സ്റ്റാൻഡ്", "Vadakke Stand", SignArrowDir.STRAIGHT, "0.2")
            )
        ),
        Type1JunctionSignConfig(
            id = "J_D2_WEST_FORT_WB_SH69_SH75",
            anchor = RoadSignAnchor.ByFraction("ROAD_SWARAJ_TO_WEST_FORT", 0.84f),
            travelDir = 1,
            rows = listOf(
                Type1Row("കാഞ്ഞാണി", "Kanjani", SignArrowDir.STRAIGHT, "12.4"),
                Type1Row("ഏനാമാവ്", "Enamavu", SignArrowDir.STRAIGHT, "11"),
                Type1Row("ഗുരുവായൂർ", "Guruvayur", SignArrowDir.RIGHT, "24.4")
            )
        ),
        Type1JunctionSignConfig(
            id = "J_D3_SH75_EB_WEST_FORT",
            anchor = RoadSignAnchor.ByFraction("ROAD_WEST_FORT_TO_KANJANI", 0.035f),
            travelDir = -1,
            rows = listOf(
                Type1Row("സ്വരാജ് റൗണ്ട്", "Swaraj Round", SignArrowDir.STRAIGHT, "1.6"),
                Type1Row("ഗുരുവായൂർ", "Guruvayur", SignArrowDir.LEFT, "24.4"),
                Type1Row("ശക്തൻ സ്റ്റാൻഡ്", "Sakthan Stand", SignArrowDir.RIGHT, "3.1")
            )
        ),
        Type1JunctionSignConfig(
            id = "J_D4_SH69_SB_WEST_FORT",
            anchor = RoadSignAnchor.ByFraction("ROAD_SH69_THRISSUR_MUTHUVARA_GURUVAYUR", 0.045f),
            travelDir = -1,
            rows = listOf(
                Type1Row("തൃശ്ശൂർ", "Thrissur", SignArrowDir.LEFT, "1.6"),
                Type1Row("സ്വരാജ് റൗണ്ട്", "Swaraj Round", SignArrowDir.LEFT, "1.6"),
                Type1Row("കാഞ്ഞാണി", "Kanjani", SignArrowDir.RIGHT, "12.4")
            )
        ),

        // ---------------------------------------------------------------------
        // JUNCTION E: EAST FORT 3-WAY JUNCTION (PALACE RD / MANNUTHY RD / PUTHANPALLI)
        // ---------------------------------------------------------------------
        Type1JunctionSignConfig(
            id = "J_E1_EAST_FORT_EB",
            anchor = RoadSignAnchor.ByFraction("ROAD_SWARAJ_TO_MANNUTHY", 0.055f),
            travelDir = 1,
            rows = listOf(
                Type1Row("മണ്ണുത്തി", "Mannuthy", SignArrowDir.STRAIGHT, "6.3"),
                Type1Row("പീച്ചി ഡാം", "Peechi Dam", SignArrowDir.STRAIGHT, "21.3"),
                Type1Row("പുത്തൻപള്ളി", "Puthanpalli", SignArrowDir.RIGHT, "0.6")
            )
        ),
        Type1JunctionSignConfig(
            id = "J_E2_EAST_FORT_WB",
            anchor = RoadSignAnchor.ByFraction("ROAD_SWARAJ_TO_MANNUTHY", 0.115f),
            travelDir = -1,
            rows = listOf(
                Type1Row("സ്വരാജ് റൗണ്ട്", "Swaraj Round", SignArrowDir.STRAIGHT, "1.2"),
                Type1Row("പുത്തൻപള്ളി", "Puthanpalli", SignArrowDir.LEFT, "0.6"),
                Type1Row("ശക്തൻ സ്റ്റാൻഡ്", "Sakthan Stand", SignArrowDir.LEFT, "1.8")
            )
        ),
        Type1JunctionSignConfig(
            id = "J_E3_PUTHANPALLI_EB_EASTFORT",
            anchor = RoadSignAnchor.ByFraction("ROAD_PUTHANPALLI_LINK", 0.82f),
            travelDir = 1,
            rows = listOf(
                Type1Row("സ്വരാജ് റൗണ്ട്", "Swaraj Round", SignArrowDir.LEFT, "1.2"),
                Type1Row("മണ്ണുത്തി", "Mannuthy", SignArrowDir.RIGHT, "6.3"),
                Type1Row("പീച്ചി ഡാം", "Peechi Dam", SignArrowDir.RIGHT, "21.3")
            )
        ),

        // ---------------------------------------------------------------------
        // JUNCTION F: MANNUTHY 4-WAY INTERCHANGE (SH 51 / NH 544 N / NH 544 S)
        // ---------------------------------------------------------------------
        Type1JunctionSignConfig(
            id = "J_F1_MANNUTHY_EB_FROM_THRISSUR",
            anchor = RoadSignAnchor.ByFraction("ROAD_SWARAJ_TO_MANNUTHY", 0.905f),
            travelDir = 1,
            rows = listOf(
                Type1Row("പീച്ചി ഡാം", "Peechi Dam", SignArrowDir.STRAIGHT, "15"),
                Type1Row("പാലക്കാട്", "Palakkad", SignArrowDir.LEFT, "62"),
                Type1Row("കൊച്ചി", "Kochi", SignArrowDir.RIGHT, "68")
            )
        ),
        Type1JunctionSignConfig(
            id = "J_F2_MANNUTHY_WB_FROM_PEECHI",
            anchor = RoadSignAnchor.ByFraction("ROAD_MANNUTHY_TO_PEECHI_DAM", 0.055f),
            travelDir = -1,
            rows = listOf(
                Type1Row("തൃശ്ശൂർ", "Thrissur", SignArrowDir.STRAIGHT, "7.5"),
                Type1Row("പാലിയേക്കര", "Paliyekkara", SignArrowDir.LEFT, "11"),
                Type1Row("പാലക്കാട്", "Palakkad", SignArrowDir.RIGHT, "62")
            )
        ),
        Type1JunctionSignConfig(
            id = "J_F3_MANNUTHY_NB_FROM_NH544S",
            anchor = RoadSignAnchor.ByFraction("ROAD_NH544_MANNUTHY_TO_PALIYEKKARA", 0.050f),
            travelDir = -1,
            rows = listOf(
                Type1Row("പാലക്കാട്", "Palakkad", SignArrowDir.STRAIGHT, "62"),
                Type1Row("തൃശ്ശൂർ", "Thrissur", SignArrowDir.LEFT, "7.5"),
                Type1Row("പീച്ചി ഡാം", "Peechi Dam", SignArrowDir.RIGHT, "15")
            )
        ),
        Type1JunctionSignConfig(
            id = "J_F4_MANNUTHY_SB_FROM_KUTHIRAN",
            anchor = RoadSignAnchor.ByFraction("ROAD_NH544_MANNUTHY_TO_KUTHIRAN", 0.040f),
            travelDir = -1,
            rows = listOf(
                Type1Row("കൊച്ചി", "Kochi", SignArrowDir.STRAIGHT, "68"),
                Type1Row("പീച്ചി ഡാം", "Peechi Dam", SignArrowDir.LEFT, "15"),
                Type1Row("തൃശ്ശൂർ", "Thrissur", SignArrowDir.RIGHT, "7.5")
            )
        ),

        // ---------------------------------------------------------------------
        // JUNCTION G: OLLUR NH 544 JUNCTION & KODAKARA JUNCTION
        // ---------------------------------------------------------------------
        Type1JunctionSignConfig(
            id = "J_G1_OLLUR_NH544_SB",
            anchor = RoadSignAnchor.ByFraction("ROAD_NH544_MANNUTHY_TO_PALIYEKKARA", 0.495f),
            travelDir = 1,
            rows = listOf(
                Type1Row("പാലിയേക്കര", "Paliyekkara", SignArrowDir.STRAIGHT, "6"),
                Type1Row("ഒല്ലൂർ", "Ollur", SignArrowDir.RIGHT, "1"),
                Type1Row("തൃശ്ശൂർ", "Thrissur", SignArrowDir.RIGHT, "8")
            )
        ),
        Type1JunctionSignConfig(
            id = "J_G2_OLLUR_NH544_NB",
            anchor = RoadSignAnchor.ByFraction("ROAD_NH544_MANNUTHY_TO_PALIYEKKARA", 0.570f),
            travelDir = -1,
            rows = listOf(
                Type1Row("മണ്ണുത്തി", "Mannuthy", SignArrowDir.STRAIGHT, "5"),
                Type1Row("പാലക്കാട്", "Palakkad", SignArrowDir.STRAIGHT, "67"),
                Type1Row("ഒല്ലൂർ", "Ollur", SignArrowDir.LEFT, "1")
            )
        ),
        Type1JunctionSignConfig(
            id = "J_G3_OLLUR_RD_EB_NH544",
            anchor = RoadSignAnchor.ByFraction("ROAD_SAKTHAN_TO_OLLUR", 0.955f),
            travelDir = 1,
            rows = listOf(
                Type1Row("മണ്ണുത്തി", "Mannuthy", SignArrowDir.LEFT, "5"),
                Type1Row("പീച്ചി ഡാം", "Peechi Dam", SignArrowDir.LEFT, "20"),
                Type1Row("പാലിയേക്കര", "Paliyekkara", SignArrowDir.RIGHT, "6")
            )
        ),
        Type1JunctionSignConfig(
            id = "J_G4_KODAKARA_SB",
            anchor = RoadSignAnchor.NearestTo("ROAD_NH544_PALIYEKKARA_TO_CHALAKUDY", 1985f, -3390f),
            travelDir = 1,
            rows = listOf(
                Type1Row("ചാലക്കുടി", "Chalakudy", SignArrowDir.STRAIGHT, "9"),
                Type1Row("കൊച്ചി", "Kochi", SignArrowDir.STRAIGHT, "47"),
                Type1Row("ഇരിങ്ങാലക്കുട", "Irinjalakuda", SignArrowDir.RIGHT, "12")
            ),
            bypassZoneTreeExclusion = true
        ),
        Type1JunctionSignConfig(
            id = "J_G5_KODAKARA_NB",
            anchor = RoadSignAnchor.NearestTo("ROAD_NH544_PALIYEKKARA_TO_CHALAKUDY", 2050f, -3495f),
            travelDir = -1,
            rows = listOf(
                Type1Row("പുതുക്കാട്", "Puthukkad", SignArrowDir.STRAIGHT, "7"),
                Type1Row("മണ്ണുത്തി", "Mannuthy", SignArrowDir.STRAIGHT, "21"),
                Type1Row("ഇരിങ്ങാലക്കുട", "Irinjalakuda", SignArrowDir.LEFT, "12")
            ),
            bypassZoneTreeExclusion = true
        ),

        // ---------------------------------------------------------------------
        // JUNCTION H: KANJANI / GURUVAYUR / SH 69 / SH 61 / NH 66 THALIKULAM
        // ---------------------------------------------------------------------
        Type1JunctionSignConfig(
            id = "J_H1_KANJANI_WB_SH75",
            anchor = RoadSignAnchor.ByFraction("ROAD_WEST_FORT_TO_KANJANI", 0.955f),
            travelDir = 1,
            rows = listOf(
                Type1Row("ഗുരുവായൂർ", "Guruvayur", SignArrowDir.STRAIGHT, "16"),
                Type1Row("ചാവക്കാട്", "Chavakkad", SignArrowDir.STRAIGHT, "18"),
                Type1Row("തൃപ്രയാർ", "Triprayar", SignArrowDir.LEFT, "9")
            )
        ),
        Type1JunctionSignConfig(
            id = "J_H2_KANJANI_SB_FROM_GVR",
            anchor = RoadSignAnchor.ByFraction("ROAD_KANJANI_TO_GURUVAYUR_CHAVAKKAD", 0.060f),
            travelDir = -1,
            rows = listOf(
                Type1Row("തൃശ്ശൂർ", "Thrissur", SignArrowDir.STRAIGHT, "14"),
                Type1Row("ഏനാമാവ്", "Enamavu", SignArrowDir.STRAIGHT, "2"),
                Type1Row("തൃപ്രയാർ", "Triprayar", SignArrowDir.RIGHT, "9")
            )
        ),
        Type1JunctionSignConfig(
            id = "J_H3_SH61_NB_KANJANI",
            anchor = RoadSignAnchor.ByFraction("ROAD_SH61_TRIPRAYAR_TO_KANJANI", 0.960f),
            travelDir = 1,
            rows = listOf(
                Type1Row("ഗുരുവായൂർ", "Guruvayur", SignArrowDir.LEFT, "16"),
                Type1Row("ചാവക്കാട്", "Chavakkad", SignArrowDir.LEFT, "18"),
                Type1Row("തൃശ്ശൂർ", "Thrissur", SignArrowDir.RIGHT, "14")
            )
        ),
        Type1JunctionSignConfig(
            id = "J_H4_GURUVAYUR_NB_FROM_KANJANI",
            anchor = RoadSignAnchor.ByFraction("ROAD_KANJANI_TO_GURUVAYUR_CHAVAKKAD", 0.390f),
            travelDir = 1,
            rows = listOf(
                Type1Row("ചാവക്കാട്", "Chavakkad", SignArrowDir.STRAIGHT, "2"),
                Type1Row("ഗുരുവായൂർ ക്ഷേത്രം", "Guruvayur Temple", SignArrowDir.LEFT, "0.3"),
                Type1Row("തൃശ്ശൂർ", "Thrissur", SignArrowDir.RIGHT, "26")
            )
        ),
        Type1JunctionSignConfig(
            id = "J_H5_GURUVAYUR_WB_FROM_SH69",
            anchor = RoadSignAnchor.ByFraction("ROAD_SH69_THRISSUR_MUTHUVARA_GURUVAYUR", 0.945f),
            travelDir = 1,
            rows = listOf(
                Type1Row("ഗുരുവായൂർ ക്ഷേത്രം", "Guruvayur Temple", SignArrowDir.RIGHT, "0.3"),
                Type1Row("ചാവക്കാട്", "Chavakkad", SignArrowDir.RIGHT, "2"),
                Type1Row("കാഞ്ഞാണി", "Kanjani", SignArrowDir.LEFT, "16")
            )
        ),
        Type1JunctionSignConfig(
            id = "J_H6_SH61_NH66_SB_THALIKULAM",
            anchor = RoadSignAnchor.ByFraction("ROAD_NH66_CHAVAKKAD_TO_TRIPRAYAR", 0.660f),
            travelDir = 1,
            rows = listOf(
                Type1Row("തൃപ്രയാർ", "Triprayar", SignArrowDir.STRAIGHT, "8"),
                Type1Row("കാഞ്ഞാണി", "Kanjani", SignArrowDir.LEFT, "10"),
                Type1Row("തൃശ്ശൂർ", "Thrissur", SignArrowDir.LEFT, "24")
            )
        ),
        Type1JunctionSignConfig(
            id = "J_H7_SH61_NH66_NB_THALIKULAM",
            anchor = RoadSignAnchor.ByFraction("ROAD_NH66_CHAVAKKAD_TO_TRIPRAYAR", 0.720f),
            travelDir = -1,
            rows = listOf(
                Type1Row("ചാവക്കാട്", "Chavakkad", SignArrowDir.STRAIGHT, "13"),
                Type1Row("ഗുരുവായൂർ", "Guruvayur", SignArrowDir.STRAIGHT, "15"),
                Type1Row("കാഞ്ഞാണി", "Kanjani", SignArrowDir.RIGHT, "10")
            )
        ),
        Type1JunctionSignConfig(
            id = "J_H8_SH61_SB_NH66_JUNCTION",
            anchor = RoadSignAnchor.ByFraction("ROAD_SH61_TRIPRAYAR_TO_KANJANI", 0.055f),
            travelDir = -1,
            rows = listOf(
                Type1Row("തൃപ്രയാർ", "Triprayar", SignArrowDir.LEFT, "8"),
                Type1Row("കൊടുങ്ങല്ലൂർ", "Kodungallur", SignArrowDir.LEFT, "31"),
                Type1Row("ചാവക്കാട്", "Chavakkad", SignArrowDir.RIGHT, "13")
            )
        ),
        Type1JunctionSignConfig(
            id = "J_H9_CHAVAKKAD_NH66_JUNCTION",
            anchor = RoadSignAnchor.ByFraction("ROAD_KANJANI_TO_GURUVAYUR_CHAVAKKAD", 0.945f),
            travelDir = 1,
            rows = listOf(
                Type1Row("ചാവക്കാട് ബീച്ച്", "Chavakkad Beach", SignArrowDir.STRAIGHT, "2"),
                Type1Row("തൃപ്രയാർ", "Triprayar", SignArrowDir.LEFT, "21"),
                Type1Row("പൊന്നാനി", "Ponnani", SignArrowDir.RIGHT, "23")
            )
        ),

        // ---------------------------------------------------------------------
        // JUNCTION I: SH 22 (THRISSUR – WADAKKANCHERY – SHORANUR)
        // ---------------------------------------------------------------------
        Type1JunctionSignConfig(
            id = "J_I1_SH22_VIYYUR_NB",
            anchor = RoadSignAnchor.ByFraction("ROAD_THRISSUR_TO_SHORANUR", 0.085f),
            travelDir = 1,
            rows = listOf(
                Type1Row("വടക്കാഞ്ചേരി", "Wadakkanchery", SignArrowDir.STRAIGHT, "14"),
                Type1Row("ചെറുതുരുത്തി", "Cheruthuruthy", SignArrowDir.STRAIGHT, "27"),
                Type1Row("ഷൊർണൂർ", "Shoranur", SignArrowDir.STRAIGHT, "29")
            )
        ),
        Type1JunctionSignConfig(
            id = "J_I2_SH22_ATHANI_NB",
            anchor = RoadSignAnchor.ByFraction("ROAD_THRISSUR_TO_SHORANUR", 0.360f),
            travelDir = 1,
            rows = listOf(
                Type1Row("വടക്കാഞ്ചേരി", "Wadakkanchery", SignArrowDir.STRAIGHT, "8"),
                Type1Row("ചെറുതുരുത്തി", "Cheruthuruthy", SignArrowDir.STRAIGHT, "21"),
                Type1Row("ഷൊർണൂർ", "Shoranur", SignArrowDir.STRAIGHT, "23")
            )
        ),
        Type1JunctionSignConfig(
            id = "J_I3_SH22_ATHANI_SB",
            anchor = RoadSignAnchor.ByFraction("ROAD_THRISSUR_TO_SHORANUR", 0.390f),
            travelDir = -1,
            rows = listOf(
                Type1Row("തൃശ്ശൂർ", "Thrissur", SignArrowDir.STRAIGHT, "10"),
                Type1Row("വടക്കേ സ്റ്റാൻഡ്", "Vadakke Stand", SignArrowDir.STRAIGHT, "8.5"),
                Type1Row("സ്വരാജ് റൗണ്ട്", "Swaraj Round", SignArrowDir.STRAIGHT, "10")
            )
        ),
        Type1JunctionSignConfig(
            id = "J_I4_SHORANUR_TERMINAL_NB",
            anchor = RoadSignAnchor.ByFraction("ROAD_THRISSUR_TO_SHORANUR", 0.855f),
            travelDir = 1,
            rows = listOf(
                Type1Row("ഷൊർണൂർ ജംഗ്ഷൻ", "Shoranur Junction", SignArrowDir.LEFT, "0.6"),
                Type1Row("ഷൊർണൂർ ബസ് സ്റ്റാൻഡ്", "Shoranur Bus Stand", SignArrowDir.RIGHT, "0.2")
            )
        ),
        Type1JunctionSignConfig(
            id = "J_I5_SHORANUR_STATION_NB",
            anchor = RoadSignAnchor.ByFraction("ROAD_THRISSUR_TO_SHORANUR", 0.915f),
            travelDir = 1,
            rows = listOf(
                Type1Row("ഷൊർണൂർ ജംഗ്ഷൻ", "Shoranur Junction", SignArrowDir.LEFT, "0.2"),
                Type1Row("ഷൊർണൂർ ബസ് സ്റ്റാൻഡ്", "Shoranur Bus Stand", SignArrowDir.RIGHT, "0.3")
            )
        ),
        Type1JunctionSignConfig(
            id = "J_I6_SHORANUR_SB_THRISSUR",
            anchor = RoadSignAnchor.ByFraction("ROAD_THRISSUR_TO_SHORANUR", 0.895f),
            travelDir = -1,
            rows = listOf(
                Type1Row("ചെറുതുരുത്തി", "Cheruthuruthy", SignArrowDir.STRAIGHT, "2"),
                Type1Row("വടക്കാഞ്ചേരി", "Wadakkanchery", SignArrowDir.STRAIGHT, "15"),
                Type1Row("തൃശ്ശൂർ", "Thrissur", SignArrowDir.STRAIGHT, "33")
            )
        ),

        // ---------------------------------------------------------------------
        // JUNCTION J: SH 51 PEECHI DAM ENTRY / EXIT
        // ---------------------------------------------------------------------
        Type1JunctionSignConfig(
            id = "J_J1_PEECHI_DAM_EB",
            anchor = RoadSignAnchor.NearestTo("ROAD_MANNUTHY_TO_PEECHI_DAM", 3340f, 92f),
            travelDir = 1,
            rows = listOf(
                Type1Row("പീച്ചി ഡാം", "Peechi Dam", SignArrowDir.RIGHT, "0.2"),
                Type1Row("പീച്ചി ബസ് സ്റ്റാൻഡ്", "Peechi Bus Stand", SignArrowDir.RIGHT, "0.2")
            ),
            bypassZoneTreeExclusion = true
        )
    )

    // =========================================================================
    // TYPE 2 — HIGHWAY OVERHEAD GANTRIES (STRICTLY NH 544 & NH 66 ONLY)
    //          Separate single-sided gantries for each direction of travel!
    // =========================================================================
    val type2HighwayGantries: List<Type2HighwayGantryConfig> = listOf(
        // ---------------------------------------------------------------------
        // NH 544 (Anchor: Mannuthy = 0; NE Kuthiran +13, Vadakkencherry +29, Palakkad +62, Coimbatore +112)
        // ---------------------------------------------------------------------
        Type2HighwayGantryConfig(
            id = "G_544_1E_MANNUTHY_NE_EB",
            anchor = RoadSignAnchor.NearestTo("ROAD_NH544_MANNUTHY_TO_KUTHIRAN", 1041.2f, 365.0f),
            travelDir = 1,
            highwayHeader = "NATIONAL HIGHWAY - 544",
            panels = listOf(
                Type2Panel("കുതിരാൻ", "Kuthiran", "12 KM"),
                Type2Panel("വടക്കഞ്ചേരി", "Vadakkencherry", "28 KM"),
                Type2Panel("പാലക്കാട്", "Palakkad", "61 KM"),
                Type2Panel("കോയമ്പത്തൂർ", "Coimbatore", "111 KM")
            ),
            bypassZoneTreeExclusion = true
        ),
        Type2HighwayGantryConfig(
            id = "G_544_1W_MANNUTHY_NE_WB",
            anchor = RoadSignAnchor.NearestTo("ROAD_NH544_MANNUTHY_TO_KUTHIRAN", 1054.0f, 465.0f),
            travelDir = -1,
            highwayHeader = "NATIONAL HIGHWAY - 544",
            panels = listOf(
                Type2Panel("മണ്ണുത്തി", "Mannuthy", "1 KM"),
                Type2Panel("തൃശ്ശൂർ", "Thrissur", "8.5 KM"),
                Type2Panel("പാലിയേക്കര", "Paliyekkara", "12 KM"),
                Type2Panel("കൊച്ചി", "Kochi", "69 KM")
            ),
            bypassZoneTreeExclusion = true
        ),
        Type2HighwayGantryConfig(
            id = "G_544_2E_KUTHIRAN_WEST_EB",
            anchor = RoadSignAnchor.NearestTo("ROAD_NH544_MANNUTHY_TO_KUTHIRAN", 1840.0f, 1126.0f),
            travelDir = 1,
            highwayHeader = "NATIONAL HIGHWAY - 544",
            panels = listOf(
                Type2Panel("കുതിരാൻ തുരങ്കം", "Kuthiran Tunnel", "1 KM"),
                Type2Panel("വടക്കഞ്ചേരി", "Vadakkencherry", "17 KM"),
                Type2Panel("പാലക്കാട്", "Palakkad", "50 KM"),
                Type2Panel("കോയമ്പത്തൂർ", "Coimbatore", "100 KM")
            ),
            bypassZoneTreeExclusion = true
        ),
        Type2HighwayGantryConfig(
            id = "G_544_2W_KUTHIRAN_EAST_WB",
            anchor = RoadSignAnchor.NearestTo("ROAD_NH544_KUTHIRAN_EAST_PALAKKAD", 3420.0f, 1140.0f),
            travelDir = -1,
            highwayHeader = "NATIONAL HIGHWAY - 544",
            panels = listOf(
                Type2Panel("കുതിരാൻ തുരങ്കം", "Kuthiran Tunnel", "1 KM"),
                Type2Panel("മണ്ണുത്തി", "Mannuthy", "15 KM"),
                Type2Panel("തൃശ്ശൂർ", "Thrissur", "22.5 KM"),
                Type2Panel("കൊച്ചി", "Kochi", "83 KM")
            ),
            bypassZoneTreeExclusion = true
        ),

        // NH 544 South (Mannuthy = 0; Ollur -5, Paliyekkara -11, Puthukkad -14, Kodakara -21, Chalakudy -30, Angamaly -44, Kochi -68)
        Type2HighwayGantryConfig(
            id = "G_544_3S_MANNUTHY_SOUTH_SB",
            anchor = RoadSignAnchor.ByFraction("ROAD_NH544_MANNUTHY_TO_PALIYEKKARA", 0.145f),
            travelDir = 1,
            highwayHeader = "NATIONAL HIGHWAY - 544",
            panels = listOf(
                Type2Panel("പാലിയേക്കര", "Paliyekkara", "10 KM"),
                Type2Panel("കൊടകര", "Kodakara", "20 KM"),
                Type2Panel("ചാലക്കുടി", "Chalakudy", "29 KM"),
                Type2Panel("കൊച്ചി", "Kochi", "67 KM")
            ),
            bypassZoneTreeExclusion = true
        ),
        Type2HighwayGantryConfig(
            id = "G_544_3N_MANNUTHY_SOUTH_NB",
            anchor = RoadSignAnchor.ByFraction("ROAD_NH544_MANNUTHY_TO_PALIYEKKARA", 0.105f),
            travelDir = -1,
            highwayHeader = "NATIONAL HIGHWAY - 544",
            panels = listOf(
                Type2Panel("കുതിരാൻ", "Kuthiran", "14 KM"),
                Type2Panel("വടക്കഞ്ചേരി", "Vadakkencherry", "30 KM"),
                Type2Panel("പാലക്കാട്", "Palakkad", "63 KM"),
                Type2Panel("കോയമ്പത്തൂർ", "Coimbatore", "113 KM")
            ),
            bypassZoneTreeExclusion = true
        ),
        Type2HighwayGantryConfig(
            id = "G_544_4S_PALIYEKKARA_SB",
            anchor = RoadSignAnchor.NearestTo("ROAD_NH544_MANNUTHY_TO_PALIYEKKARA", 999.5f, -1625.0f),
            travelDir = 1,
            highwayHeader = "NATIONAL HIGHWAY - 544",
            panels = listOf(
                Type2Panel("പാലിയേക്കര ടോൾ", "Paliyekkara Toll", "1 KM"),
                Type2Panel("പുതുക്കാട്", "Puthukkad", "4 KM"),
                Type2Panel("ചാലക്കുടി", "Chalakudy", "20 KM"),
                Type2Panel("കൊച്ചി", "Kochi", "58 KM")
            ),
            bypassZoneTreeExclusion = true
        ),
        Type2HighwayGantryConfig(
            id = "G_544_4N_PALIYEKKARA_NB",
            anchor = RoadSignAnchor.NearestTo("ROAD_NH544_PALIYEKKARA_TO_CHALAKUDY", 1155.0f, -2030.0f),
            travelDir = -1,
            highwayHeader = "NATIONAL HIGHWAY - 544",
            panels = listOf(
                Type2Panel("പാലിയേക്കര ടോൾ", "Paliyekkara Toll", "1 KM"),
                Type2Panel("മണ്ണുത്തി", "Mannuthy", "12 KM"),
                Type2Panel("തൃശ്ശൂർ", "Thrissur", "15 KM"),
                Type2Panel("പാലക്കാട്", "Palakkad", "74 KM")
            ),
            bypassZoneTreeExclusion = true
        ),
        Type2HighwayGantryConfig(
            id = "G_544_5S_KODAKARA_SB",
            anchor = RoadSignAnchor.NearestTo("ROAD_NH544_PALIYEKKARA_TO_CHALAKUDY", 1880.0f, -3230.0f),
            travelDir = 1,
            highwayHeader = "NATIONAL HIGHWAY - 544",
            panels = listOf(
                Type2Panel("ചാലക്കുടി", "Chalakudy", "9 KM"),
                Type2Panel("അങ്കമാലി", "Angamaly", "23 KM"),
                Type2Panel("കൊച്ചി", "Kochi", "47 KM")
            ),
            bypassZoneTreeExclusion = true
        ),
        Type2HighwayGantryConfig(
            id = "G_544_5N_KODAKARA_NB",
            anchor = RoadSignAnchor.NearestTo("ROAD_NH544_PALIYEKKARA_TO_CHALAKUDY", 2140.0f, -3670.0f),
            travelDir = -1,
            highwayHeader = "NATIONAL HIGHWAY - 544",
            panels = listOf(
                Type2Panel("പുതുക്കാട്", "Puthukkad", "7 KM"),
                Type2Panel("പാലിയേക്കര", "Paliyekkara", "10 KM"),
                Type2Panel("മണ്ണുത്തി", "Mannuthy", "21 KM"),
                Type2Panel("പാലക്കാട്", "Palakkad", "83 KM")
            ),
            bypassZoneTreeExclusion = true
        ),

        // ---------------------------------------------------------------------
        // NH 66 (Anchor: Chavakkad = 0; Ponnani -23, Kozhikode -98;
        //        Chettuva +6, Vadanappally +11, Nattika +17, Triprayar +21,
        //        Mathilakam +28, Kodungallur +44, Kottapuram +47, Moothakunnam +48,
        //        North Paravur +52, Varapuzha +62, Edappally +69, Kochi +74)
        // ---------------------------------------------------------------------
        Type2HighwayGantryConfig(
            id = "G_66_1S_CHETTUVA_SB",
            anchor = RoadSignAnchor.NearestTo("ROAD_NH66_CHAVAKKAD_TO_TRIPRAYAR", -3664.0f, 520.0f),
            travelDir = 1,
            highwayHeader = "NATIONAL HIGHWAY - 66",
            panels = listOf(
                Type2Panel("ചേറ്റുവ", "Chettuva", "2 KM"),
                Type2Panel("നാട്ടിക", "Nattika", "13 KM"),
                Type2Panel("തൃപ്രയാർ", "Triprayar", "17 KM"),
                Type2Panel("കൊടുങ്ങല്ലൂർ", "Kodungallur", "40 KM")
            ),
            bypassZoneTreeExclusion = true
        ),
        Type2HighwayGantryConfig(
            id = "G_66_1N_CHETTUVA_NB",
            anchor = RoadSignAnchor.NearestTo("ROAD_NH66_CHAVAKKAD_TO_TRIPRAYAR", -3664.0f, -110.0f),
            travelDir = -1,
            highwayHeader = "NATIONAL HIGHWAY - 66",
            panels = listOf(
                Type2Panel("ചാവക്കാട്", "Chavakkad", "6 KM"),
                Type2Panel("ഗുരുവായൂർ", "Guruvayur", "8 KM"),
                Type2Panel("പൊന്നാനി", "Ponnani", "29 KM"),
                Type2Panel("കോഴിക്കോട്", "Kozhikode", "104 KM")
            ),
            bypassZoneTreeExclusion = true
        ),
        Type2HighwayGantryConfig(
            id = "G_66_2S_VADANAPPALLY_SB",
            anchor = RoadSignAnchor.ByFraction("ROAD_NH66_CHAVAKKAD_TO_TRIPRAYAR", 0.520f),
            travelDir = 1,
            highwayHeader = "NATIONAL HIGHWAY - 66",
            panels = listOf(
                Type2Panel("നാട്ടിക ടോൾ", "Nattika Toll", "6 KM"),
                Type2Panel("തൃപ്രയാർ", "Triprayar", "10 KM"),
                Type2Panel("കൊടുങ്ങല്ലൂർ", "Kodungallur", "33 KM"),
                Type2Panel("കൊച്ചി", "Kochi", "63 KM")
            ),
            bypassZoneTreeExclusion = true
        ),
        Type2HighwayGantryConfig(
            id = "G_66_2N_THALIKULAM_NB",
            anchor = RoadSignAnchor.ByFraction("ROAD_NH66_CHAVAKKAD_TO_TRIPRAYAR", 0.600f),
            travelDir = -1,
            highwayHeader = "NATIONAL HIGHWAY - 66",
            panels = listOf(
                Type2Panel("വാടാനപ്പള്ളി", "Vadanappally", "2 KM"),
                Type2Panel("ചേറ്റുവ", "Chettuva", "7 KM"),
                Type2Panel("ചാവക്കാട്", "Chavakkad", "13 KM"),
                Type2Panel("പൊന്നാനി", "Ponnani", "36 KM")
            ),
            bypassZoneTreeExclusion = true
        ),
        Type2HighwayGantryConfig(
            id = "G_66_3S_MATHILAKAM_SB",
            anchor = RoadSignAnchor.NearestTo("ROAD_NH66_TRIPRAYAR_TO_KOTTAPURAM", -1935.0f, -3210.0f),
            travelDir = 1,
            highwayHeader = "NATIONAL HIGHWAY - 66",
            panels = listOf(
                Type2Panel("കൊടുങ്ങല്ലൂർ", "Kodungallur", "16 KM"),
                Type2Panel("കോട്ടപ്പുറം", "Kottapuram", "19 KM"),
                Type2Panel("നോർത്ത് പറവൂർ", "North Paravur", "24 KM"),
                Type2Panel("കൊച്ചി", "Kochi", "46 KM")
            ),
            bypassZoneTreeExclusion = true
        ),
        Type2HighwayGantryConfig(
            id = "G_66_3N_MATHILAKAM_NB",
            anchor = RoadSignAnchor.NearestTo("ROAD_NH66_TRIPRAYAR_TO_KOTTAPURAM", -1700.0f, -3455.0f),
            travelDir = -1,
            highwayHeader = "NATIONAL HIGHWAY - 66",
            panels = listOf(
                Type2Panel("തൃപ്രയാർ", "Triprayar", "7 KM"),
                Type2Panel("നാട്ടിക", "Nattika", "11 KM"),
                Type2Panel("ചാവക്കാട്", "Chavakkad", "28 KM"),
                Type2Panel("കോഴിക്കോട്", "Kozhikode", "126 KM")
            ),
            bypassZoneTreeExclusion = true
        ),
        Type2HighwayGantryConfig(
            id = "G_66_4S_MOOTHAKUNNAM_SB",
            anchor = RoadSignAnchor.NearestTo("ROAD_NH66_TRIPRAYAR_TO_KOTTAPURAM", -1520.0f, -4365.0f),
            travelDir = 1,
            highwayHeader = "NATIONAL HIGHWAY - 66",
            panels = listOf(
                Type2Panel("നോർത്ത് പറവൂർ", "North Paravur", "4 KM"),
                Type2Panel("വരാപ്പുഴ", "Varapuzha", "14 KM"),
                Type2Panel("ഇടപ്പള്ളി", "Edappally", "21 KM"),
                Type2Panel("കൊച്ചി", "Kochi", "26 KM")
            ),
            bypassZoneTreeExclusion = true
        ),
        Type2HighwayGantryConfig(
            id = "G_66_4N_KOTTAPURAM_NB",
            anchor = RoadSignAnchor.NearestTo("ROAD_NH66_TRIPRAYAR_TO_KOTTAPURAM", -1520.0f, -3680.0f),
            travelDir = -1,
            highwayHeader = "NATIONAL HIGHWAY - 66",
            panels = listOf(
                Type2Panel("കോട്ടപ്പുറം", "Kottapuram", "1 KM"),
                Type2Panel("കൊടുങ്ങല്ലൂർ", "Kodungallur", "4 KM"),
                Type2Panel("തൃപ്രയാർ", "Triprayar", "27 KM"),
                Type2Panel("ചാവക്കാട്", "Chavakkad", "48 KM")
            ),
            bypassZoneTreeExclusion = true
        )
    )

    // =========================================================================
    // TYPE 3 — LANDMARK / BRIDGE / PLACE NAME BOARDS (Black-and-white striped pole)
    //          Single-sided facing approaching traffic on left verge; two separate
    //          boards for bidirectional bridges, towns, and plazas.
    // =========================================================================
    val type3LandmarkSigns: List<Type3LandmarkSignConfig> = listOf(
        // 1. Thrissur Railway Station (Station Road NB & SB approaches)
        Type3LandmarkSignConfig(
            id = "L_TCR_RAILWAY_NB",
            anchor = RoadSignAnchor.ByFraction("ROAD_STATION_ROAD", 0.34f),
            travelDir = 1,
            malName = "തൃശ്ശൂർ റെയിൽവേ സ്റ്റേഷൻ",
            engName = "Thrissur Railway Station",
            bypassZoneTreeExclusion = true
        ),
        Type3LandmarkSignConfig(
            id = "L_TCR_RAILWAY_SB",
            anchor = RoadSignAnchor.ByFraction("ROAD_STATION_ROAD", 0.54f),
            travelDir = -1,
            malName = "തൃശ്ശൂർ റെയിൽവേ സ്റ്റേഷൻ",
            engName = "Thrissur Railway Station",
            bypassZoneTreeExclusion = true
        ),

        // 2. Sakthan Thampuran Bus Stand
        Type3LandmarkSignConfig(
            id = "L_SAKTHAN_STAND_SB",
            anchor = RoadSignAnchor.ByFraction("ROAD_SAKTHAN_TO_SWARAJ", 0.55f),
            travelDir = -1,
            malName = "ശക്തൻ തമ്പുരാൻ ബസ് സ്റ്റാൻഡ്",
            engName = "Sakthan Thampuran Bus Stand",
            bypassZoneTreeExclusion = true
        ),

        // 3. Vadakke Bus Stand
        Type3LandmarkSignConfig(
            id = "L_VADAKKE_STAND_NB",
            anchor = RoadSignAnchor.ByFraction("ROAD_SWARAJ_TO_VADAKKE", 0.86f),
            travelDir = 1,
            malName = "വടക്കേ ബസ് സ്റ്റാൻഡ്",
            engName = "Vadakke Bus Stand",
            bypassZoneTreeExclusion = true
        ),

        // 4. Puthanpalli (Our Lady of Dolours Basilica)
        Type3LandmarkSignConfig(
            id = "L_PUTHANPALLI_EB",
            anchor = RoadSignAnchor.ByFraction("ROAD_PUTHANPALLI_LINK", 0.45f),
            travelDir = 1,
            malName = "പുത്തൻപള്ളി",
            engName = "Puthanpalli",
            bypassZoneTreeExclusion = true
        ),
        Type3LandmarkSignConfig(
            id = "L_PUTHANPALLI_WB",
            anchor = RoadSignAnchor.ByFraction("ROAD_PUTHANPALLI_LINK", 0.62f),
            travelDir = -1,
            malName = "പുത്തൻപള്ളി",
            engName = "Puthanpalli",
            bypassZoneTreeExclusion = true
        ),

        // 5. Mannuthy
        Type3LandmarkSignConfig(
            id = "L_MANNUTHY_EB",
            anchor = RoadSignAnchor.ByFraction("ROAD_SWARAJ_TO_MANNUTHY", 0.80f),
            travelDir = 1,
            malName = "മണ്ണുത്തി",
            engName = "Mannuthy",
            bypassZoneTreeExclusion = true
        ),
        Type3LandmarkSignConfig(
            id = "L_MANNUTHY_WB",
            anchor = RoadSignAnchor.ByFraction("ROAD_MANNUTHY_TO_PEECHI_DAM", 0.14f),
            travelDir = -1,
            malName = "മണ്ണുത്തി",
            engName = "Mannuthy",
            bypassZoneTreeExclusion = true
        ),

        // 6. Kuthiran Tunnel (West & East approaches)
        Type3LandmarkSignConfig(
            id = "L_KUTHIRAN_WEST_EB",
            anchor = RoadSignAnchor.NearestTo("ROAD_NH544_MANNUTHY_TO_KUTHIRAN", 1950f, 1138f),
            travelDir = 1,
            malName = "കുതിരാൻ തുരങ്കം",
            engName = "Kuthiran Tunnel",
            bypassZoneTreeExclusion = true
        ),
        Type3LandmarkSignConfig(
            id = "L_KUTHIRAN_EAST_WB",
            anchor = RoadSignAnchor.NearestTo("ROAD_NH544_KUTHIRAN_EAST_PALAKKAD", 3320f, 1140f),
            travelDir = -1,
            malName = "കുതിരാൻ തുരങ്കം",
            engName = "Kuthiran Tunnel",
            bypassZoneTreeExclusion = true
        ),

        // 7. Peechi Check Post & Peechi Dam
        Type3LandmarkSignConfig(
            id = "L_PEECHI_CHECKPOST_EB",
            anchor = RoadSignAnchor.NearestTo("ROAD_MANNUTHY_TO_PEECHI_DAM", 3080f, 18f),
            travelDir = 1,
            malName = "പീച്ചി ചെക്ക് പോസ്റ്റ്",
            engName = "Peechi Check Post",
            bypassZoneTreeExclusion = true
        ),
        Type3LandmarkSignConfig(
            id = "L_PEECHI_DAM_EB",
            anchor = RoadSignAnchor.NearestTo("ROAD_MANNUTHY_TO_PEECHI_DAM", 3375f, 112f),
            travelDir = 1,
            malName = "പീച്ചി ഡാം",
            engName = "Peechi Dam",
            bypassZoneTreeExclusion = true
        ),

        // 8. Ollur Railway Overbridge (North & South approaches on NH 544)
        Type3LandmarkSignConfig(
            id = "L_OLLUR_ROB_SB",
            anchor = RoadSignAnchor.NearestTo("ROAD_NH544_MANNUTHY_TO_PALIYEKKARA", 999.5f, -1312f),
            travelDir = 1,
            malName = "ഒല്ലൂർ റെയിൽവേ മേൽപ്പാലം",
            engName = "Ollur Railway Overbridge",
            bypassZoneTreeExclusion = true
        ),
        Type3LandmarkSignConfig(
            id = "L_OLLUR_ROB_NB",
            anchor = RoadSignAnchor.NearestTo("ROAD_NH544_MANNUTHY_TO_PALIYEKKARA", 999.5f, -1550f),
            travelDir = -1,
            malName = "ഒല്ലൂർ റെയിൽവേ മേൽപ്പാലം",
            engName = "Ollur Railway Overbridge",
            bypassZoneTreeExclusion = true
        ),

        // 9. Paliyekkara Toll Plaza (North & South approaches)
        Type3LandmarkSignConfig(
            id = "L_PALIYEKKARA_TOLL_SB",
            anchor = RoadSignAnchor.NearestTo("ROAD_NH544_MANNUTHY_TO_PALIYEKKARA", 999.5f, -1665f),
            travelDir = 1,
            malName = "പാലിയേക്കര ടോൾ പ്ലാസ",
            engName = "Paliyekkara Toll Plaza",
            bypassZoneTreeExclusion = true
        ),
        Type3LandmarkSignConfig(
            id = "L_PALIYEKKARA_TOLL_NB",
            anchor = RoadSignAnchor.NearestTo("ROAD_NH544_PALIYEKKARA_TO_CHALAKUDY", 1040f, -1980f),
            travelDir = -1,
            malName = "പാലിയേക്കര ടോൾ പ്ലാസ",
            engName = "Paliyekkara Toll Plaza",
            bypassZoneTreeExclusion = true
        ),

        // 10. Kurumali River Bridge (North & South approaches on NH 544)
        Type3LandmarkSignConfig(
            id = "L_KURUMALI_BRIDGE_SB",
            anchor = RoadSignAnchor.NearestTo("ROAD_NH544_PALIYEKKARA_TO_CHALAKUDY", 1366f, -2102f),
            travelDir = 1,
            malName = "കുറുമാലിപ്പുഴ പാലം",
            engName = "Kurumali River Bridge",
            bypassZoneTreeExclusion = true
        ),
        Type3LandmarkSignConfig(
            id = "L_KURUMALI_BRIDGE_NB",
            anchor = RoadSignAnchor.NearestTo("ROAD_NH544_PALIYEKKARA_TO_CHALAKUDY", 1366f, -2402f),
            travelDir = -1,
            malName = "കുറുമാലിപ്പുഴ പാലം",
            engName = "Kurumali River Bridge",
            bypassZoneTreeExclusion = true
        ),

        // 11. Kodakara (SB & NB)
        Type3LandmarkSignConfig(
            id = "L_KODAKARA_SB",
            anchor = RoadSignAnchor.NearestTo("ROAD_NH544_PALIYEKKARA_TO_CHALAKUDY", 1955f, -3340f),
            travelDir = 1,
            malName = "കൊടകര",
            engName = "Kodakara",
            bypassZoneTreeExclusion = true
        ),
        Type3LandmarkSignConfig(
            id = "L_KODAKARA_NB",
            anchor = RoadSignAnchor.NearestTo("ROAD_NH544_PALIYEKKARA_TO_CHALAKUDY", 2085f, -3560f),
            travelDir = -1,
            malName = "കൊടകര",
            engName = "Kodakara",
            bypassZoneTreeExclusion = true
        ),

        // 12. Chalakudy River Bridge & Chalakudy Town
        Type3LandmarkSignConfig(
            id = "L_CHALAKUDY_BRIDGE_SB",
            anchor = RoadSignAnchor.NearestTo("ROAD_NH544_PALIYEKKARA_TO_CHALAKUDY", 2596f, -4822f),
            travelDir = 1,
            malName = "ചാലക്കുടിപ്പുഴ പാലം",
            engName = "Chalakudy River Bridge",
            bypassZoneTreeExclusion = true
        ),
        Type3LandmarkSignConfig(
            id = "L_CHALAKUDY_BRIDGE_NB",
            anchor = RoadSignAnchor.NearestTo("ROAD_NH544_PALIYEKKARA_TO_CHALAKUDY", 2596f, -5262f),
            travelDir = -1,
            malName = "ചാലക്കുടിപ്പുഴ പാലം",
            engName = "Chalakudy River Bridge",
            bypassZoneTreeExclusion = true
        ),
        Type3LandmarkSignConfig(
            id = "L_CHALAKUDY_TOWN_SB",
            anchor = RoadSignAnchor.NearestTo("ROAD_NH544_PALIYEKKARA_TO_CHALAKUDY", 2596f, -5305f),
            travelDir = 1,
            malName = "ചാലക്കുടി",
            engName = "Chalakudy",
            bypassZoneTreeExclusion = true
        ),

        // 13. Wadakkanchery Overbridge & Wadakkanchery Town (SH 22)
        Type3LandmarkSignConfig(
            id = "L_WADAKKANCHERY_ROB_NB",
            anchor = RoadSignAnchor.NearestTo("ROAD_THRISSUR_TO_SHORANUR", 92f, 1502f),
            travelDir = 1,
            malName = "വടക്കാഞ്ചേരി മേൽപ്പാലം",
            engName = "Wadakkanchery Overbridge",
            bypassZoneTreeExclusion = true
        ),
        Type3LandmarkSignConfig(
            id = "L_WADAKKANCHERY_ROB_SB",
            anchor = RoadSignAnchor.NearestTo("ROAD_THRISSUR_TO_SHORANUR", 92f, 1858f),
            travelDir = -1,
            malName = "വടക്കാഞ്ചേരി മേൽപ്പാലം",
            engName = "Wadakkanchery Overbridge",
            bypassZoneTreeExclusion = true
        ),
        Type3LandmarkSignConfig(
            id = "L_WADAKKANCHERY_TOWN_NB",
            anchor = RoadSignAnchor.NearestTo("ROAD_THRISSUR_TO_SHORANUR", 92f, 1872f),
            travelDir = 1,
            malName = "വടക്കാഞ്ചേരി",
            engName = "Wadakkanchery",
            bypassZoneTreeExclusion = true
        ),
        Type3LandmarkSignConfig(
            id = "L_WADAKKANCHERY_TOWN_SB",
            anchor = RoadSignAnchor.NearestTo("ROAD_THRISSUR_TO_SHORANUR", 92f, 1968f),
            travelDir = -1,
            malName = "വടക്കാഞ്ചേരി",
            engName = "Wadakkanchery",
            bypassZoneTreeExclusion = true
        ),

        // 14. Cheruthuruthy & Bharathappuzha Bridge (SH 22)
        Type3LandmarkSignConfig(
            id = "L_CHERUTHURUTHY_NB",
            anchor = RoadSignAnchor.NearestTo("ROAD_THRISSUR_TO_SHORANUR", 100f, 2555f),
            travelDir = 1,
            malName = "ചെറുതുരുത്തി",
            engName = "Cheruthuruthy",
            bypassZoneTreeExclusion = true
        ),
        Type3LandmarkSignConfig(
            id = "L_BHARATHAPPUZHA_BRIDGE_NB",
            anchor = RoadSignAnchor.NearestTo("ROAD_THRISSUR_TO_SHORANUR", 100f, 2612f),
            travelDir = 1,
            malName = "ഭാരതപ്പുഴ പാലം",
            engName = "Bharathappuzha Bridge",
            bypassZoneTreeExclusion = true
        ),
        Type3LandmarkSignConfig(
            id = "L_BHARATHAPPUZHA_BRIDGE_SB",
            anchor = RoadSignAnchor.NearestTo("ROAD_THRISSUR_TO_SHORANUR", 100f, 2968f),
            travelDir = -1,
            malName = "ഭാരതപ്പുഴ പാലം",
            engName = "Bharathappuzha Bridge",
            bypassZoneTreeExclusion = true
        ),

        // 15. Shoranur Town, Shoranur Bus Stand & Shoranur Junction Railway Station (ഷൊർണൂർ)
        Type3LandmarkSignConfig(
            id = "L_SHORANUR_TOWN_NB",
            anchor = RoadSignAnchor.NearestTo("ROAD_THRISSUR_TO_SHORANUR", 100f, 2992f),
            travelDir = 1,
            malName = "ഷൊർണൂർ",
            engName = "Shoranur",
            bypassZoneTreeExclusion = true
        ),
        Type3LandmarkSignConfig(
            id = "L_SHORANUR_BUS_STAND_NB",
            anchor = RoadSignAnchor.NearestTo("ROAD_THRISSUR_TO_SHORANUR", 100f, 3030f),
            travelDir = 1,
            malName = "ഷൊർണൂർ ബസ് സ്റ്റാൻഡ്",
            engName = "Shoranur Bus Stand",
            bypassZoneTreeExclusion = true
        ),
        Type3LandmarkSignConfig(
            id = "L_SHORANUR_RAILWAY_NB",
            anchor = RoadSignAnchor.NearestTo("ROAD_THRISSUR_TO_SHORANUR", 100f, 3180f),
            travelDir = 1,
            malName = "ഷൊർണൂർ ജംഗ്ഷൻ റെയിൽവേ സ്റ്റേഷൻ",
            engName = "Shoranur Junction Railway Station",
            bypassZoneTreeExclusion = true
        ),

        // 16. Enamavu Regulator Bridge (SH 75 East & West approaches)
        Type3LandmarkSignConfig(
            id = "L_ENAMAVU_BRIDGE_WB",
            anchor = RoadSignAnchor.NearestTo("ROAD_WEST_FORT_TO_KANJANI", -1536f, 113f),
            travelDir = 1,
            malName = "ഏനാമാവ് റെഗുലേറ്റർ പാലം",
            engName = "Enamavu Regulator Bridge",
            bypassZoneTreeExclusion = true
        ),
        Type3LandmarkSignConfig(
            id = "L_ENAMAVU_BRIDGE_EB",
            anchor = RoadSignAnchor.NearestTo("ROAD_WEST_FORT_TO_KANJANI", -1754f, 113f),
            travelDir = -1,
            malName = "ഏനാമാവ് റെഗുലേറ്റർ പാലം",
            engName = "Enamavu Regulator Bridge",
            bypassZoneTreeExclusion = true
        ),

        // 17. Muthuvara Level Crossing (SH 69 South & North approaches)
        Type3LandmarkSignConfig(
            id = "L_MUTHUVARA_LC_NB",
            anchor = RoadSignAnchor.NearestTo("ROAD_SH69_THRISSUR_MUTHUVARA_GURUVAYUR", -560f, 558f),
            travelDir = 1,
            malName = "മുതുവറ ലെവൽ ക്രോസ്",
            engName = "Muthuvara Level Crossing",
            bypassZoneTreeExclusion = true
        ),
        Type3LandmarkSignConfig(
            id = "L_MUTHUVARA_LC_SB",
            anchor = RoadSignAnchor.NearestTo("ROAD_SH69_THRISSUR_MUTHUVARA_GURUVAYUR", -560f, 662f),
            travelDir = -1,
            malName = "മുതുവറ ലെവൽ ക്രോസ്",
            engName = "Muthuvara Level Crossing",
            bypassZoneTreeExclusion = true
        ),

        // 18. Guruvayur Temple & Guruvayur Bus Stand
        Type3LandmarkSignConfig(
            id = "L_GURUVAYUR_TEMPLE_NB",
            anchor = RoadSignAnchor.NearestTo("ROAD_KANJANI_TO_GURUVAYUR_CHAVAKKAD", -2655f, 1215f),
            travelDir = 1,
            malName = "ഗുരുവായൂർ ക്ഷേത്രം",
            engName = "Guruvayur Temple",
            bypassZoneTreeExclusion = true
        ),
        Type3LandmarkSignConfig(
            id = "L_GURUVAYUR_STAND_NB",
            anchor = RoadSignAnchor.NearestTo("ROAD_KANJANI_TO_GURUVAYUR_CHAVAKKAD", -2745f, 1265f),
            travelDir = 1,
            malName = "ഗുരുവായൂർ ബസ് സ്റ്റാൻഡ്",
            engName = "Guruvayur Bus Stand",
            bypassZoneTreeExclusion = true
        ),

        // 19. Chavakkad Beach
        Type3LandmarkSignConfig(
            id = "L_CHAVAKKAD_BEACH_SB",
            anchor = RoadSignAnchor.ByFraction("ROAD_NH66_CHAVAKKAD_TO_TRIPRAYAR", 0.045f),
            travelDir = 1,
            malName = "ചാവക്കാട് ബീച്ച്",
            engName = "Chavakkad Beach",
            bypassZoneTreeExclusion = true
        ),

        // 20. Chettuva Bridge (NH 66 North & South approaches)
        Type3LandmarkSignConfig(
            id = "L_CHETTUVA_BRIDGE_SB",
            anchor = RoadSignAnchor.NearestTo("ROAD_NH66_CHAVAKKAD_TO_TRIPRAYAR", -3664f, 412f),
            travelDir = 1,
            malName = "ചേറ്റുവ പാലം",
            engName = "Chettuva Bridge",
            bypassZoneTreeExclusion = true
        ),
        Type3LandmarkSignConfig(
            id = "L_CHETTUVA_BRIDGE_NB",
            anchor = RoadSignAnchor.NearestTo("ROAD_NH66_CHAVAKKAD_TO_TRIPRAYAR", -3664f, 18f),
            travelDir = -1,
            malName = "ചേറ്റുവ പാലം",
            engName = "Chettuva Bridge",
            bypassZoneTreeExclusion = true
        ),

        // 21. Nattika Toll Plaza (NH 66 North & South approaches)
        Type3LandmarkSignConfig(
            id = "L_NATTIKA_TOLL_SB",
            anchor = RoadSignAnchor.NearestTo("ROAD_NH66_CHAVAKKAD_TO_TRIPRAYAR", -2536f, -1705f),
            travelDir = 1,
            malName = "നാട്ടിക ടോൾ പ്ലാസ",
            engName = "Nattika Toll Plaza",
            bypassZoneTreeExclusion = true
        ),
        Type3LandmarkSignConfig(
            id = "L_NATTIKA_TOLL_NB",
            anchor = RoadSignAnchor.NearestTo("ROAD_NH66_CHAVAKKAD_TO_TRIPRAYAR", -2536f, -1995f),
            travelDir = -1,
            malName = "നാട്ടിക ടോൾ പ്ലാസ",
            engName = "Nattika Toll Plaza",
            bypassZoneTreeExclusion = true
        ),

        // 22. Triprayar Canoli Bridge (NH 66 North & South approaches)
        Type3LandmarkSignConfig(
            id = "L_TRIPRAYAR_CANOLI_SB",
            anchor = RoadSignAnchor.NearestTo("ROAD_NH66_TRIPRAYAR_TO_KOTTAPURAM", -2220f, -2535f),
            travelDir = 1,
            malName = "തൃപ്രയാർ കനോലി പാലം",
            engName = "Triprayar Canoli Bridge",
            bypassZoneTreeExclusion = true
        ),
        Type3LandmarkSignConfig(
            id = "L_TRIPRAYAR_CANOLI_NB",
            anchor = RoadSignAnchor.NearestTo("ROAD_NH66_TRIPRAYAR_TO_KOTTAPURAM", -2220f, -2785f),
            travelDir = -1,
            malName = "തൃപ്രയാർ കനോലി പാലം",
            engName = "Triprayar Canoli Bridge",
            bypassZoneTreeExclusion = true
        ),

        // 23. Kottapuram Bridge & Moothakunnam (NH 66 North & South approaches)
        Type3LandmarkSignConfig(
            id = "L_KOTTAPURAM_BRIDGE_SB",
            anchor = RoadSignAnchor.NearestTo("ROAD_NH66_TRIPRAYAR_TO_KOTTAPURAM", -1520f, -3755f),
            travelDir = 1,
            malName = "കോട്ടപ്പുറം പാലം",
            engName = "Kottapuram Bridge",
            bypassZoneTreeExclusion = true
        ),
        Type3LandmarkSignConfig(
            id = "L_KOTTAPURAM_BRIDGE_NB",
            anchor = RoadSignAnchor.NearestTo("ROAD_NH66_TRIPRAYAR_TO_KOTTAPURAM", -1520f, -4340f),
            travelDir = -1,
            malName = "കോട്ടപ്പുറം പാലം",
            engName = "Kottapuram Bridge",
            bypassZoneTreeExclusion = true
        ),
        Type3LandmarkSignConfig(
            id = "L_MOOTHAKUNNAM_SB",
            anchor = RoadSignAnchor.NearestTo("ROAD_NH66_TRIPRAYAR_TO_KOTTAPURAM", -1520f, -4395f),
            travelDir = 1,
            malName = "മൂത്തകുന്നം",
            engName = "Moothakunnam",
            bypassZoneTreeExclusion = true
        )
    )
}
