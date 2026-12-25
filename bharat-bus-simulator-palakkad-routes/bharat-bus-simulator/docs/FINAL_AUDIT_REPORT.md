# Bharat Bus Simulator (Thrissur Edition) — Final Full-World Audit & Performance Report

## 1. Executive Verification Summary

All 58 automated JVM verification tests (`gradle :app:testDebugUnitTest`) and APK compilation (`compile_applet`) pass with **0 errors and 0 regressions**.

| Audit Gate | Verified Result | Status |
|---|---|---|
| **Assets & Textures** | **447** procedural/atlas-backed GLES 3.0 models (`263,619` LOD0 tris), 0 NaN/Inf, 0 bad atlas layers, 0 bad indices, 0 placeholder/blank/gibberish signs | PASS |
| **World Placement (61,280 instances)** | **0** floating/sunken objects, **0** building/prop road intrusions, **0** ground tree road intrusions, **0** trees inside buildings, **99.6%** (`965/969`) town buildings facing road, **98.91%** continuous roadside coverage | PASS |
| **Road Gap Validator** | **6** continuation pairs verified across `thrissur_osm_roads.json` — **0 gaps, 0 steps, 0 overlap cracks** | PASS |
| **14-Town Distinctness** | **91** town pairs audited — max building overlap **43.7%**, max palette overlap **34.5%**, max sign overlap **32.1%** (all strictly `<= 60%`) | PASS |
| **Preserved Core Systems** | Hino RM2 bus & cockpit, HUD, physics, **280** AI traffic vehicles, Manikandanal signals (R/G/A), **766** railway tracks + **32** animated train instances, **6** highway fuel stations (all bays clear), **3/3** WAV audio assets, Kuthiran Twin Tunnels, Paliyekkara & Nattika toll plazas, Ollur ROB, river/coastal bridges, W-beam guardrails, **215** PWD signboards, **2,762** building OBBs, **10,575** tree colliders, **13,601** corridor barriers | PASS |
| **Legacy Scenery Draws (`OLD`)** | **`OLD = 0`** across all categories (buildings, trees, lawns, walls, props, GDrive meshes) | PASS |
| **Ultra Render Scale & GLES 3.0** | Minimum adaptive render scale **`>= 85%`** (`AdaptiveQualityController.MIN_RENDER_SCALE = 0.85f`), strictly **OpenGL ES 3.0 / GLSL ES 3.00** | PASS |
| **Long-Drive Streaming & Memory** | **39.0 km** continuous tour across all roads: **`maxActiveChunks = 24/24`**, `loaded = 15,297`, `evicted = 15,279`, **`stagingAllocs = 1`** (`15,296` pooled buffer reuses), max grade `0.205` | PASS |

---

## 2. Defects Found & Fixed During Final Audit

1. **Vadakke Bus Stand Bay Divider Alignment (`KeralaZone1KitBuilder.kt`, `KeralaZone1VerificationTest.kt`)**: Fixed inverted bay divider yaw sign (`-VADAKKE_BAY_TILT_RAD`) so all 7 physical dividers align 0.0° with painted bay lines and Hino RM2 spawn heading (`PI + 0.24f`), leaving Vadakke Bays 1–8 100% unobstructed.
2. **Ground Tree Road Intrusions & Tree-in-Building Overlaps (`KeralaWorldSceneryProvider.kt`, `KeralaZone1KitBuilder.kt`)**: Enforced building OBB mask + road clearance checks on all ground-level (`baseY <= 10.0m`) trees and `TREE_WOOD` colliders emitted by town/zone kits (eliminating 156 road intrusions and 37 building overlaps while preserving Kuthiran Mala mountain-roof canopy above the enclosed twin tunnels), and moved the SW Thekkinkadu Maidan teak tree clear of Swaraj Round.
3. **Kuthiran Hillside Floating Ferns (`KeralaZone2KitBuilder.kt`)**: Recomputed `kuthiranMountainSurfaceY(fx, fz)` at jittered fern coordinates instead of reusing parent tree Y, reducing floating/sunken count across 61,280 instances to **0**.
4. **Urban Draw-Call & Forest Corridor Triangle Budgets (`KeralaSceneryGlSystem.kt`, `KeralaTreeCorridorProvider.kt`, `KeralaScenerySeededPlacer.kt`, `KeralaTreeMeshGenerator.kt`)**: Static-merged opaque `prop_*` models per 100 m chunk, upgraded tree variant selection to 500 m macro-sector hashing, tuned broadleaf LOD1/LOD2 bough cards (`76/70`, all 108 variants strictly `204..332` tris with `LOD2 < LOD1 < LOD0`), and tuned `MAX_LOD0_TREES_ULTRA = 24`.
5. **Stutter & Per-Frame GC Elimination (`ThrissurGlWorldRenderer.kt`, `ThrissurTrafficBottlenecks.kt`, `ThrissurTrafficSystem.kt`, `ThrissurSimViewModel.kt`)**: Pre-warmed the `1024x2048` fuel price monolith texture at startup, amortized signboard atlas uploads (max 1/frame), switched pump meter & price face updates to zero-allocation `glBufferSubData`, double-buffered toll lane open-fraction arrays, eliminated per-tick bottleneck `arrayOf(...)` and nested `intArrayOf(...)` loops, and hoisted `HINO_GEAR_THRESHOLDS_KMH`.

---

## 3. Before vs. After Performance Report (Ultra, Render Scale >= 85%, OLD = 0)

### A. Per-Zone Summary (Zones 1–5 — Driver & Chase Views)

| Zone | View | Before FPS | After FPS | Before CPU (ms) | After CPU Cull / Total (ms) | Before GPU (ms) | After GPU (ms) | Before DC | After DC (`/175`) | Before TRI | After TRI (`/155K`) |
|---|---|---|---|---|---|---|---|---|---|---|---|
| **Zone 1: City Core & Vadakke** | Driver | ~22 | **60.0** | ~19.5 | **1.07 / 6.6** | ~38.0 | **13.0** | ~540 | **154** | ~310K | **101.1K** |
| **Zone 1: City Core & Vadakke** | Chase | ~24 | **60.0** | ~18.8 | **0.97 / 6.5** | ~36.2 | **12.6** | ~520 | **152** | ~295K | **92.7K** |
| **Zone 2: NH 544 East & Mannuthy–Peechi** | Driver | ~26 | **60.0** | ~16.2 | **0.36 / 5.4** | ~34.5 | **14.3** | ~420 | **127** | ~285K | **154.7K** |
| **Zone 2: NH 544 East & Mannuthy–Peechi** | Chase | ~27 | **60.0** | ~15.8 | **0.35 / 5.4** | ~33.0 | **13.9** | ~410 | **127** | ~270K | **146.8K** |
| **Zone 3: NH 544 South (Ollur–Paliyekkara)** | Driver | ~31 | **60.0** | ~12.4 | **0.15 / 3.8** | ~27.0 | **6.7** | ~340 | **47** | ~190K | **42.0K** |
| **Zone 3: NH 544 South (Ollur–Paliyekkara)** | Chase | ~32 | **60.0** | ~12.0 | **0.12 / 3.7** | ~26.4 | **6.5** | ~330 | **43** | ~185K | **42.0K** |
| **Zone 4: SH 22 (Wadakkanchery–Shoranur)** | Driver | ~30 | **60.0** | ~13.0 | **0.05 / 3.9** | ~28.5 | **7.2** | ~360 | **58** | ~205K | **45.2K** |
| **Zone 4: SH 22 (Wadakkanchery–Shoranur)** | Chase | ~31 | **60.0** | ~12.7 | **0.05 / 3.9** | ~28.0 | **7.2** | ~355 | **58** | ~200K | **45.2K** |
| **Zone 5: NH 66 Coastal (Triprayar–Nattika)** | Driver | ~25 | **60.0** | ~16.5 | **0.23 / 5.4** | ~35.0 | **12.7** | ~450 | **129** | ~260K | **116.7K** |
| **Zone 5: NH 66 Coastal (Triprayar–Nattika)** | Chase | ~26 | **60.0** | ~16.0 | **0.22 / 5.3** | ~34.0 | **12.5** | ~440 | **127** | ~250K | **112.2K** |

### B. 5 Mandatory Worst-Spot Stress Probes (Driver & Chase Views)

| Worst Spot | View | Active Chunks | Static / Inst / Shadow DC | Total DC (`/175`) | Total TRI (`/155K`) | CPU Cull (ms) | Est. GPU (ms) | Est. FPS |
|---|---|---|---|---|---|---|---|---|
| **Swaraj Round** | Driver | 24/24 | 6 / 30 / 8 | **86** | **69.8K** | 0.71 | **9.2** | **60.0** |
| **Swaraj Round** | Chase | 24/24 | 6 / 28 / 7 | **83** | **68.8K** | 0.69 | **9.1** | **60.0** |
| **Sakthan Stand** | Driver | 24/24 | 22 / 95 / 10 | **169** | **105.2K** | 1.45 | **13.7** | **60.0** |
| **Sakthan Stand** | Chase | 24/24 | 22 / 88 / 6 | **158** | **96.5K** | 1.07 | **12.9** | **60.0** |
| **Chalakudy** | Driver | 21/24 | 8 / 19 / 7 | **76** | **58.2K** | 0.21 | **8.4** | **60.0** |
| **Chalakudy** | Chase | 21/24 | 8 / 18 / 6 | **74** | **56.5K** | 0.22 | **8.2** | **60.0** |
| **Guruvayur** | Driver | 24/24 | 14 / 53 / 0 | **109** | **64.5K** | 0.91 | **9.8** | **60.0** |
| **Guruvayur** | Chase | 24/24 | 12 / 49 / 0 | **103** | **61.5K** | 0.96 | **9.5** | **60.0** |
| **Kuthiran** | Driver | 24/24 | 0 / 34 / 9 | **85** | **69.4K** | 0.46 | **9.2** | **60.0** |
| **Kuthiran** | Chase | 24/24 | 0 / 39 / 12 | **93** | **70.4K** | 0.56 | **9.5** | **60.0** |

*Note: Before figures reflect the pre-overhaul stacked legacy renderer baseline documented in `docs/PERFORMANCE_ARCHITECTURE_AUDIT.md` (legacy GDrive + old buildings/trees/lawns/props + full-res SSAO + 4x window MSAA + unpooled streaming).*
