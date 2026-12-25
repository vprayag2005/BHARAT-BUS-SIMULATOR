# Bus Terminal Plot Reservation & Conflict Audit (`docs/terminal_conflicts.md`)

All 7 terminal plots are defined in `app/src/main/assets/terminals.json` and marked `LandUseSegmentType.SPECIAL_TERMINAL` in `KeralaRoadLandUseMap`. Generic town/tree/clutter/gap-filler generators strictly exclude every `SPECIAL_TERMINAL` polygon while preserving 100% of the world outside these plots (except the two watertight bellmouth junctions joining each terminal's separate ENTRY and EXIT lanes to the existing highway).

---

## 1. Triprayar Bus Stand (`triprayar_bus_stand` • തൃപ്രയാർ ബസ് സ്റ്റാൻഡ്)
- **Reserved Plot**: `X = -2196.0 .. -2076.0`, `Z = -2512.0 .. -2412.0` (`120 m x 100 m`, east side of NH 66 straight corridor north of Canoli Canal).
- **Entry / Exit Junctions**: North Entry `ROAD_TRIPRAYAR_TERMINAL_ENTRY` off `ROAD_NH66_CHAVAKKAD_TO_TRIPRAYAR` (`Z = -2424`), South Exit `ROAD_TRIPRAYAR_TERMINAL_EXIT` onto `ROAD_NH66_TRIPRAYAR_TO_KOTTAPURAM` (`Z = -2498`).
- **Existing Objects Inside or Within 2 m of Plot**:
  1. `Triprayar Weavers Handloom Hall` (`-2160, -2385`, 27 m north of plot): **PRESERVE UNTOUCHED** — plot north edge stops at `Z = -2412` (27 m clear).
  2. `Triprayar Sree Rama Temple Ghat` (`-2166, -2656`, across Canoli Canal): **PRESERVE UNTOUCHED** — 144 m south of plot; gateway motif harmonizes visually with temple heritage.
  3. `Canoli Canal & Bridge Ramp` (`Z <= -2555`): **PRESERVE UNTOUCHED** — plot south edge stops at `Z = -2512` (43 m clear north of ramp).
  4. Generic seeded `tree_*`, `flora_*`, `prop_*`, and `KeralaRoadsideGapFiller` filler along NH 66 east verge (`Z = -2512..-2412`): **REMOVE INSIDE PLOT** via `SPECIAL_TERMINAL` land-use exclusion; replaced by riverside compound wall, coconut/banyan shade planters, fish & tea stalls outside gate, and Mangalore-tile timber shelters.

## 2. Chavakkad Bus Stand (`chavakkad_bus_stand` • ചാവക്കാട് ബസ് സ്റ്റാൻഡ്)
- **Reserved Plot**: `X = -4370.0 .. -4230.0`, `Z = 896.0 .. 990.0` (`140 m x 94 m`, north side of NH 66 coastal corridor).
- **Entry / Exit Junctions**: West Entry `ROAD_CHAVAKKAD_TERMINAL_ENTRY` off `ROAD_NH66_CHAVAKKAD_TO_TRIPRAYAR` (`X = -4340`), East Exit `ROAD_CHAVAKKAD_TERMINAL_EXIT` onto `ROAD_NH66_CHAVAKKAD_TO_TRIPRAYAR` (`X = -4262.9`).
- **Existing Objects Inside or Within 2 m of Plot**:
  1. `Chavakkad Juma Masjid & Fish Market` (`X = -4445..-4240, Z = 1020..1028`, north of plot): **PRESERVE UNTOUCHED** — > 30 m north of plot (`Z = 990`); visible in coastal skyline.
  2. `Chavakkad Seafood Market Hall` (`-4415, 1150`): **PRESERVE UNTOUCHED** — > 160 m north.
  3. `Arabian Sea Coastline & Chavakkad Beach` (`X <= -4505`): **PRESERVE UNTOUCHED** — 135 m west.
  4. Generic seeded coastal buildings, `tree_*`, `flora_*`, and gap-filler strips inside `X = -4370..-4230, Z = 896..990`: **REMOVE INSIDE PLOT** via `SPECIAL_TERMINAL`; replaced by Gulf-style commercial entrance block, white & sea-blue steel-truss canopies, fish-market side lane, and boundary shops.

## 3. Chalakudy Bus Stand (`chalakudy_bus_stand` • ചാലക്കുടി ബസ് സ്റ്റാൻഡ്)
- **Reserved Plot**: `X = 2618.0 .. 2748.0`, `Z = -5406.0 .. -5266.0` (`130 m x 140 m`, east side of NH 544 South below Chalakudy River Bridge).
- **Entry / Exit Junctions**: North Entry `ROAD_CHALAKUDY_TERMINAL_ENTRY` off `ROAD_NH544_PALIYEKKARA_TO_CHALAKUDY` (`Z = -5294`), South Exit `ROAD_CHALAKUDY_TERMINAL_EXIT` onto `ROAD_NH544_PALIYEKKARA_TO_CHALAKUDY` (`Z = -5368`).
- **Existing Objects Inside or Within 2 m of Plot**:
  1. Legacy `z3_chalakudy_south_bus_bay` simple roadside shed (`2624.5, -5365` in `KeralaZone3KitBuilder.kt`): **UPGRADE / REPLACE IN PLACE** — superseded by the full 8-bay KSRTC + Private Chalakudy Bus Stand with portal-frame skylight roof, waiting hall, timber-yard & hardware boundary shops, and separate entry/exit gates.
  2. `Chalakudy River Bridge & South Bank` (`Z >= -5240`): **PRESERVE UNTOUCHED** — 26 m clear north of plot.
  3. `Chalakudy Royal Wood Furniture` (`2530, -4640`, west side north of river): **PRESERVE UNTOUCHED**.
  4. Generic seeded town buildings, `tree_*`, `flora_*`, and gap-filler props inside plot: **REMOVE INSIDE PLOT** via `SPECIAL_TERMINAL`.

## 4. Guruvayur Bus Stand (`guruvayur_bus_stand` • ഗുരുവായൂർ ബസ് സ്റ്റാൻഡ്)
- **Reserved Plot**: `X = -2810.0 .. -2655.0`, `Z = 1276.0 .. 1376.0` (`155 m x 100 m`, north side of East Nada–Chavakkad road).
- **Entry / Exit Junctions**: East Entry `ROAD_GURUVAYUR_TERMINAL_ENTRY` off `ROAD_KANJANI_TO_GURUVAYUR_CHAVAKKAD` (`X = -2688`), West Exit `ROAD_GURUVAYUR_TERMINAL_EXIT` onto `ROAD_KANJANI_TO_GURUVAYUR_CHAVAKKAD` (`X = -2776`).
- **Existing Objects Inside or Within 2 m of Plot**:
  1. Legacy `z5_gvr_bus_stand_shed` (`-2734, 1296` in `KeralaZone5KitBuilder.kt`): **UPGRADE / REPLACE IN PLACE** — superseded by the 10-bay pilgrim terminal with multi-tier temple gopuram gateway, granite concourse, queue shelters, pooja/flower/coconut/ghee stalls, and lodge boards.
  2. `Rudratheertham Pond` (`X = -2629..-2577, Z = 1289..1329`): **PRESERVE UNTOUCHED** — 26 m clear east of plot (`X = -2655`).
  3. `Guruvayur Sree Krishna Temple East Nada` (`-2598, 1258`): **PRESERVE UNTOUCHED** — 57 m clear east of plot.
  4. `Guruvayur Prasadam & Kasavu Bazaar` (`-2615, 1015`): **PRESERVE UNTOUCHED**.
  5. Generic seeded filler trees/buildings/props inside `X = -2810..-2655, Z = 1276..1376`: **REMOVE INSIDE PLOT** via `SPECIAL_TERMINAL`.

## 5. Sakthan Thampuran Bus Stand (`sakthan_thampuran_bus_stand` • ശക്തൻ തമ്പുരാൻ ബസ് സ്റ്റാൻഡ്)
- **Reserved Plot**: Polygonal urban hub plot (`X = -41..+44, Z = -212..-136` core + `X = -66..+18, Z = -260..-180` south/west depot annex; `110 m x 124 m` overall, 180 m internal one-way circulation loop).
- **Entry / Exit Junctions**: Existing `ROAD_SAKTHAN_STAND_ENTRY` (North Gate `X = 7.0, Z = -142`) and `ROAD_SAKTHAN_TO_SWARAJ` (South-East Exit `X = 26.5, Z = -198`).
- **Existing Objects Inside or Within 2 m of Plot**:
  1. `Sakthan Red-Brick Clock Tower` (`-27.2, -146.5`): **KEEP & INTEGRATE** — rebuilt in place to higher architectural detail at exact coordinate `(-27.2, -146.5)` anchoring the north exit plaza.
  2. `Sakthan Bays 1..8 & Hino RM2 Spawn` (`-19.75, 0.06, -181.5`, heading `0f`): **KEEP & INTEGRATE** — all 8 main bays preserved at exact coordinates with zero obstructions; expanded with 3 parallel boarding blocks (Blocks A, B, C), steel space-truss skylight sheds, enquiry/timekeeper booths, waiting hall, toilets, shops, and high-mast floodlights.
  3. Legacy simple `z1_sakthan_*` shell meshes in `KeralaZone1KitBuilder.kt`: **UPGRADE / REPLACE IN PLACE** via `SakthanTerminalBuilder`.
  4. `Thrissur Central Railway Station` (`X = -138..-72, Z = -228..-90`), `ROAD_RAILWAY_STATION_ACCESS` (`X = -50, Z = -168..-99`), `Puthanpally Basilica` (`X = 94..130, Z = -164..-102`), `Manikandanal Junction` (`X = 4..36, Z = -74..-57`), `Sakthan Wholesale Market Hall` (`88, -248`): **PRESERVE UNTOUCHED** — polygon cleanly routes around every surrounding arterial road and landmark.
  5. Generic seeded filler inside plot polygon: **REMOVE INSIDE PLOT** via `SPECIAL_TERMINAL`.

## 6. Vadakke Bus Stand (`vadakke_bus_stand` • വടക്കേ ബസ് സ്റ്റാൻഡ്)
- **Reserved Plot**: `X = -96.0 .. +10.0`, `Z = 198.0 .. 288.0` (`106 m x 90 m`, north of Swaraj Round).
- **Entry / Exit Junctions**: Existing `ROAD_SWARAJ_TO_VADAKKE` (East Entry `X = -21.5, Z = 200.5`) and `ROAD_VADAKKE_STAND_EXIT` (West Exit `X = -47.5, Z = 202.0`).
- **Existing Objects Inside or Within 2 m of Plot**:
  1. `Vadakke Angled Echelon Bays 1..8` (`cx = -53.0 + i*4.95, cz = 229.2, heading = PI + 0.24`): **KEEP & INTEGRATE** — exact bay coordinates & clearance preserved; upgraded with 2-storey red-brick & concrete commercial complex above waiting hall, cantilever steel canopies, parcel & tea shops, and full passenger amenities.
  2. Legacy `z1_vadakke_*` shell meshes in `KeralaZone1KitBuilder.kt`: **UPGRADE / REPLACE IN PLACE** via `VadakkeTerminalBuilder`.
  3. `SH 22 Thrissur–Shoranur Highway` (`X = 24.8..26.0`, west kerb at `X = 20.4`): **PRESERVE UNTOUCHED** — 10.4 m east of plot boundary (`X = 10.0`).
  4. Generic seeded town buildings/trees inside `X = -96..+10, Z = 198..288`: **REMOVE INSIDE PLOT** via `SPECIAL_TERMINAL`.

## 7. Shoranur Bus Stand (`shoranur_bus_stand` • ഷൊർണ്ണൂർ ബസ് സ്റ്റാൻഡ്)
- **Reserved Plot**: `X = 114.0 .. 234.0`, `Z = 3000.0 .. 3150.0` (`120 m x 150 m`, east side of SH 22 matching existing terminal exclusion zone extended 24 m east for layover & cargo stalls).
- **Entry / Exit Junctions**: Existing `ROAD_SHORANUR_TERMINAL_ENTRY` (`Z = 3044`) and `ROAD_SHORANUR_TERMINAL_EXIT` (`Z = 3106`) off `ROAD_THRISSUR_TO_SHORANUR` (`X = 100`).
- **Existing Objects Inside or Within 2 m of Plot**:
  1. `Shoranur Junction Railway Station (SRR)` (`X = 14..78, Z = 3160..3316`), railway yard sidings, signal gantries, and `ROAD_SHORANUR_STATION_ENTRY/EXIT`: **PRESERVE UNTOUCHED** — located west of SH 22; visually linked via covered pedestrian walkway & elevated Foot-Over-Bridge (FOB) interchange tower on the NW corner of the bus stand.
  2. `KeralaZone4KitBuilder` existing exclusion box (`X = 114..210, Z = 3000..3150`): **PRESERVE & EXTEND** to `X = 114..234`.
  3. Generic seeded filler trees/buildings/props inside `X = 114..234, Z = 3000..3150`: **REMOVE INSIDE PLOT** via `SPECIAL_TERMINAL`.
