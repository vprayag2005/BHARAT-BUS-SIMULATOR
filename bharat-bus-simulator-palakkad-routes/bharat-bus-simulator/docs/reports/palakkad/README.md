# Palakkad Three-Route Expansion — Geographic Adaptation & Verification Report

## 1. Real-World Data Sources
- **OpenStreetMap Road & Waterway Network**: Geofabrik India Southern Zone extract (`https://download.geofabrik.de/asia/india/southern-zone-latest.osm.pbf`), clipped to `76.21°E–76.72°E, 10.63°N–10.85°N` (`data/raw/palakkad/clip.jsonl`).
- **Elevation Model**: Copernicus 30m DEM (`https://copernicus-dem-30m.s3.amazonaws.com/Copernicus_DSM_COG_10_N10_00_E076_00_DEM/Copernicus_DSM_COG_10_N10_00_E076_00_DEM.tif`, SHA-256 `ce4fd32bbc9a7e6be9048ffe45aab042de9a857d4c15fbb2bd2fe3741fc7d683`).
- **Source Manifest**: `data/manifests/kerala/palakkad_sources.json`.

## 2. Unified Three-Route Network (Zero Duplication, Bidirectional)
All three routes are projected in one consistent **UTM Zone 43N (`+X` East, `+Z` North, `0.20x` corridor scale)** frame anchored at the existing Shoranur north terminus `(100.0, 0.05, 3375.0)`, preserving true relative geography with zero mirroring:

| Corridor ID | Role | Real OSM Length | Game Length | Max Grade |
|---|---|---:|---:|---:|
| `ROAD_PALAKKAD_SHORANUR_OTTAPALAM` | Route 1 West (SH 23: Shoranur – Kulappully – Ottapalam) | 15.07 km | 2,943.3 m | 6.20% |
| `ROAD_PALAKKAD_OTTAPALAM_PIRAYIRI` | Shared Route 1 + Route 2 (Ottapalam – Lakkidi – Pathirippala – Mankara – Pirayiri) | 29.71 km | 5,859.0 m | 6.20% |
| `ROAD_PALAKKAD_PALAKKAD_TOWN` | Shared Route 1 + Route 2 + Route 3 (Shoranur Rd – TB Rd – Palakkad Stand) | 2.35 km | 442.9 m | 1.76% |
| `ROAD_PALAKKAD_WADAKKANCHERY_THIRUVILWAMALA` | Route 2 South-West (SH 74/77: Wadakkanchery – Chelakkara – Pazhayannur – Thiruvilwamala) | 27.08 km | 4,999.8 m | 6.20% |
| `ROAD_PALAKKAD_THIRUVILWAMALA_OTTAPALAM` | Route 2 Connector (Thiruvilwamala – Kuthampully – Mayannur Bridge – Ottapalam) | 19.87 km | 3,727.3 m | 5.01% |
| `ROAD_PALAKKAD_THIRUVILWAMALA_PALAKKAD` | Route 3 South-Bank (Thiruvilwamala – Peringottukurissi – Kottayi – Kuthanur – Kuzhalmannam – Thirunellai – Palakkad) | 30.80 km | 5,919.9 m | 5.07% |

- **Total Real-World Route Lengths**: Route 1 = **47.14 km** (`waypoints_route1.csv`), Route 2 = **79.02 km** (`waypoints_route2.csv`), Route 3 = **33.15 km** (`waypoints_route3.csv`).
- **Kuthampully vs. Kuthanur Resolution**: Verified from OpenStreetMap place nodes and road names: **Kuthampully (`കുത്താമ്പുള്ളി`, `10.7438°N, 76.3988°E`)** lies WNW of Thiruvilwamala on Route 2 approaching Mayannur Bridge; **Kuthanur (`കുത്തന്നൂർ`, `10.7401°N, 76.5737°E`)** lies on `Kuzhalmannam-Peringottukurussi Road` between Kottayi and Kuzhalmannam on Route 3. Both are placed and signed accurately.

## 3. Geographic Adaptations
- **Wadakkanchery SH 74 Tie-In**: Existing `ROAD_THRISSUR_TO_SHORANUR` places Wadakkanchery town at `Z ≈ 2240` (clear of Wadakkanchery ROB `1520..1840`, Fuel Station `2110`, and Bharathapuzha Dual Bridges `2630..2950`). The first 950 m of `ROAD_PALAKKAD_WADAKKANCHERY_THIRUVILWAMALA` smoothly blends from `(94.833, 2240.0)` into the true UTM-43N Chelakkara–Pazhayannur–Thiruvilwamala alignment.
- **River Crossings**: Bharathapuzha, Gayathripuzha, and Kalpathipuzha river channels are sculpted below bank level with sandbars (`palakkad_relief.bin`), and major bridge decks (Mayannur Bridge, Cheerakuzhi Bridge, Mankara Bharathapuzha Bridge, Pudur Palam, Thirunellai Bridge) are elevated with concrete girders, soffits, and piers.
- **Bus Stand Pads**: Short straight, level town pads host the three new compiled `KBS1` bus stands (`ottapalam_bus_stand`, `thiruvilwamala_bus_stand`, `palakkad_bus_stand`) with 10 bays, perpendicular entry/exit gates, distinct roof profiles (`FLAT_TERRACOTTA`, `TEMPLE_GABLE`, `BARREL_CIVIC`), distinct color palettes, and shaped bilingual Malayalam/English fascia boards (`term_ground_with_ghat_boards.png`).

## 4. Verification Results
- **Offline World Baking**: `OfflineStartupAssetBakerTest` (`-Dbbs.bakeAssets=true`) — **PASSED** (`baked_road_network.bbsk`, `baked_static_world.bbsk`, `baked_world_scenery.bbsk` updated).
- **Automated Unit Tests**:
  - `PalakkadCorridorTest` — **PASSED** (12 Palakkad roads, junction continuity, bidirectional `TerminalRoutePathfinder` routing across all 3 routes, 3 new compiled stands, >= 25 bilingual Malayalam/English direction boards, >= 150 buildings, >= 2,500 trees).
  - `MunnarCorridorTest` — **PASSED** (existing Munnar corridor and 2 stands untouched).
  - `BusTerminalsValidationTest` (metadata, bilingual names, 10 bays, visual distinctness, gate thresholds & clear aprons across all 12 stands) — **PASSED**.
  - `RoadContinuityValidationTest` — **PASSED**.
  - `RoadNetworkValidationTest` — **PASSED**.
  - `StartupEquivalenceAndCacheTest` — **PASSED**.
- **Android Build**: `./gradlew :app:assembleDebug` — **PASSED** (`app-debug.apk` built cleanly).
- **Visual Verification**: `alignment_map.png` and `verification_views_contact_sheet.png`.
