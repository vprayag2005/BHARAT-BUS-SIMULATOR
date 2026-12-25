# Palakkad Three-Route Expansion — Final Verification Report

Date: 2026-12-24  
Android Debug APK: `app/build/outputs/apk/debug/app-debug.apk` (installed & verified live on `10BE8X1A20002U7` / `V2336`)

## 1. Final Route Set (Real OSM + Copernicus 30m DEM)

Manifest: `data/manifests/kerala/palakkad_sources.json`
- **OSM:** Geofabrik `southern-zone-261222.osm.pbf` (`55557fba66809ddc7ac5de49c66eca3b13219c3caabe8c278cdd7f11212d6a20`, © OpenStreetMap contributors, ODbL)
- **DEM:** Copernicus DSM 30m COG `Copernicus_DSM_COG_10_N10_00_E076_00_DEM.tif` (`ce4fd32bbc9a7e6be9048ffe45aab042de9a857d4c15fbb2bd2fe3741fc7d683`)

Clip expanded to `10.55 < lat < 10.85`, `76.21 < lon < 76.72` to cover Kuthiran Tunnel east portal (`5579598599`, `10.5725°N, 76.3862°E`).

1. **Route 1 (`SHORANUR`):** Existing Wadakkanchery/Thrissur → Shoranur → **Ottapalam → Lakkidi → Pathirippala → Pirayiri → Palakkad** (`46.23 km` real, `260` waypoints in `waypoints_route1.csv`)
2. **Route 2 (`CHELAKKARA`):** Existing Wadakkanchery (SH 74 turn) → **Chelakkara → Pazhayannur → Thiruvilwamala → Kondazhy → Mayannur Bridge → Ottapalam → Pathirippala → Pirayiri → Palakkad** (`67.08 km` real, `384` waypoints in `waypoints_route2.csv`) — also serves **Mayannur → Ottapalam → Palakkad**.
3. **Route 3 (`KUTHIRAN_NH544`):** **Kuthiran Tunnel east portal (`ROAD_NH544_KUTHIRAN_EAST_PALAKKAD`) → Vadakkenchery → Alathur → Kuzhalmannam → Kannadi → Palakkad** (`43.56 km` real, `229` waypoints in `waypoints_route3.csv`, 6-lane divided NH 544 `33.5 m`, `roadClass="A"`).

*Removed per user request:* `ROAD_PALAKKAD_THIRUVILWAMALA_PALAKKAD` (`Thiruvilwamala → Kuthanur → Palakkad`) and its Kuthanur/Peringottukurissi/Kottayi/Kulavanmukku/Thirunellai pins & boards.

## 2. Coordinate & Junction Alignment

- Origin: Shoranur UTM Zone 43N at `1:5` scale, North up (`+Z` north, `+X` east).
- `ROAD_PALAKKAD_KUTHIRAN_PALAKKAD` pins cleanly to `ROAD_NH544_KUTHIRAN_EAST_PALAKKAD` end (`[3660.0, 0.06, 1140.0]`, tangent `+X`, via `continuationPairs`), blending the game-origin offset over ~4.8 km so Kuzhalmannam, Kannadi, and `join_pkd_west` (`[8129.0, 3540.8]`) sit at real UTM-43N 1:5 coordinates.
- `priority = 4` ensures `ROAD_PALAKKAD_KUTHIRAN_PALAKKAD` attaches to `OTTAPALAM_PIRAYIRI` / `PALAKKAD_TOWN` (`priority = 3`) as a T-junction bellmouth with zero extra end cap.
- `ROAD_PALAKKAD_WADAKKANCHERY_THIRUVILWAMALA` continues directly into `ROAD_PALAKKAD_THIRUVILWAMALA_OTTAPALAM` via `continuationPairs`.
- Updated `KeralaGroundHeightSampler.kt`, `KeralaEnvironmentGlSystem.kt`, and `GhatSurface.kt` masks so legacy east hills stay suppressed along NH 544 east of Kuthiran (`x >= 3580..3760, z >= 320..520`) without touching Thrissur/Peechi/Kuthiran.

## 3. Bus Stands, Platforms/Islands & Direction Boards

- **Bus stands (`ottapalam_bus_stand`, `thiruvilwamala_bus_stand`, `palakkad_bus_stand`):** Compiled by `tools/compile_kerala_bus_stands.py` (`82×49 m`, 10 bays, distinct roof styles & palettes, bilingual Malayalam+English fascia boards). Palakkad bay labels updated to `OTTAPALAM`, `SHORANUR`, `THIRUVILWAMALA`, `ALATHUR`, `THRISSUR`.
- **Platforms & grey islands:** Canonical raised grey island (`CANONICAL_KERB_AND_ISLAND_M`) verified on all 6 core Palakkad roads.
- **Direction boards (`DirectionBoardSystem.kt`):**
  - `ROAD_PALAKKAD_SHORANUR_OTTAPALAM`: Kulappully `0.17`, Ottapalam `0.94` (actual `0.950`)
  - `ROAD_PALAKKAD_OTTAPALAM_PIRAYIRI`: Lakkidi `0.18` (`0.191`), Pathirippala `0.36` (`0.363`), Mankara `0.45`, Pirayiri `0.87` (`0.867`)
  - `ROAD_PALAKKAD_WADAKKANCHERY_THIRUVILWAMALA`: Chelakkara `0.36` (`0.368`), Pazhayannur `0.77` (`0.775`), Thiruvilwamala `0.92` (`1.000` advance sign)
  - `ROAD_PALAKKAD_THIRUVILWAMALA_OTTAPALAM`: Kondazhy `0.28` (`0.294`), Mayannur `0.79`
  - `ROAD_PALAKKAD_KUTHIRAN_PALAKKAD` (`NH 544`): Vadakkenchery `0.26` (`0.260`), Alathur `0.40` (`0.403`), Kuzhalmannam `0.72` (`0.716`), Kannadi `0.86` (`0.862`)

## 4. Phone Launch Crash Fix (512 MB ART Heap OOM)

**Root cause (confirmed via `logcat` on Vivo `V2336`):**
1. `StartupOrchestrator` only freed the `~303 MB` `roadFloatChunks` if `baked_static_world.bbsk` lived in internal disk cache (`filesDir/bbs_cache/`), not shipped APK `assets/baked/`, causing `Etc2PrebakeWorker` to OOM at `512 MB / 512 MB`.
2. Even after skipping `Etc2PrebakeWorker`, `ThrissurGlWorldRenderer.ensureRoadAndLandmarkVbos` copied the `292.39 MB` `baked_static_world.bbsk` road mesh into Java `FloatArray` chunks alongside the `~255 MB` scenery index (`510+ MB > 512 MB`).

**Fix implemented (zero re-bake required):**
- `WorldBakeSerializer.kt`: added `deserializeStaticWorldDirect(bb, includeRoadBuffer)` returning a native `FloatBuffer` slice with `0 MB` Java heap copy.
- `StartupOrchestrator.kt` + `ThrissurGlWorldRenderer.kt`: load metadata (`barriers`, `water`) via `loadMetadataFromCacheOrBuild` during startup, and stream `roadVbo` directly from the native `FloatBuffer` into OpenGL via `uploadSpatialChunkedVboDirect`.
- `TerminalRoutePathfinder.kt`: fixed `avoid` check to block intra-road edges (`u in it && e.to in it`) rather than shared junction vertices.

**Live phone verification (`10BE8X1A20002U7`, `PID 30419`):**
- Crash buffer: **empty (0 crashes, 0 OOMs)**
- Dalvik/Java heap after full world load: **`121 MB` allocated / `145 MB` heap (`108 MB` PSS)** — down from **`512 MB` OOM crash**!
- Startup timings: `orchestrator_static_world = 1,021 ms`, `orchestrator_world_scenery = 1,497 ms`, `orchestrator_buildings_etc2 = 470 ms`, `orchestrator_trees_etc2 = 207 ms`.
- Live screenshot: `docs/reports/palakkad/phone_live_verify.png`.

## 5. Build, Bake & Test Results

- `OfflineStartupAssetBakerTest` (`-Dbbs.bakeAssets=true`): **1/1 passed** (`128.221 s`)
  - `baked_road_network.bbsk`: `1.66 MB` (`roads=59`, `terminals=12`)
  - `baked_static_world.bbsk`: `292.39 MB` (`roadFloats=76,202,856`, `barriers=54,091`)
  - `baked_world_scenery.bbsk`: `48.24 MB` (`models=784`, `instances=120,158`, `obbs=5,974`)
- `python tools/palakkad/check_clearance.py`: **12/12 passed** (`0.171 m`–`0.300 m`, including `19,371` samples on 6-lane `ROAD_PALAKKAD_KUTHIRAN_PALAKKAD`)
- `PalakkadCorridorTest`: **1/1 passed** (`38 s` build — all 3 approaches verified in both directions)
- `:app:assembleDebug`: **BUILD SUCCESSFUL**
- `adb install -r`: **Success** on `10BE8X1A20002U7`

*Note:* Previously noted pre-existing Munnar/legacy test-suite failures (`RoadContinuityValidationTest`, `RoadNetworkValidationTest`, `BusTerminalsValidationTest` legacy `vadakke` exit kerb, `PlatformAndIslandAssetClearanceTest` `ROAD_GHAT_*`) remain unchanged outside this scope.
