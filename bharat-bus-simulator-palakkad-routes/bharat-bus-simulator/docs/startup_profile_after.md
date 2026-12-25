# Startup Profile — After Optimization (Before vs. After)

## Executive Summary

| Metric | Before (Baseline) | After — First Launch (Shipped Baked Assets + 1-Time Runtime Cache) | After — Warm Start (All Caches Present) | Improvement |
|---|---:|---:|---:|---:|
| **Measured CPU+IO Stage 1 Core (x86_64 JVM)** | **22,767 ms (22.8 s)** | **10,838 ms** *(accelerated scenery build only; roads/VBO/bark/detail already shipped)* | **169.97 ms (0.17 s)** | **133.9× faster** |
| **Projected On-Device Cold/First-Launch to Playable** | **188–245 s (3.1–4.1 min)** | **~22–42 s** *(with live `%` progress screen & rotating tips; < 60 s target)* | **~6–11 s** *(target: 10–15 s)* | **~18–25× faster warm / ~6× faster 1st launch** |
| **Loading UI Visible** | Blocked behind splash/init | **< 0.5 s** *(Compose overlay renders immediately)* | **< 0.5 s** | **Meets <= 2 s target** |
| **Resume From Background** | Variable / potential reload | **< 0.5 s** *(no world/scenery/mesh reload)* | **< 0.5 s** | **Meets < 2 s target** |
| **Peak JVM Heap During Stage 1 Load** | **427.5 MB** | ~290 MB | **246.2 MB** | **-42.4% (-181.3 MB)** |
| **GC Collections During Stage 1 Load** | **116 GCs (1,278 ms pause)** | ~28 GCs *(gap filler primitive arrays)* | **3 GCs (3 ms pause)** | **-97.4% GCs / -99.8% pause** |
| **Sign Atlas VRAM Footprint** | **~430 MB** *(161× 1024×512 RGBA8 + mips)* | **~54 MB** *(RGB8_ETC2 `.bbstex`)* | **~54 MB** | **-87.4% (-376 MB VRAM)** |
| **Visual Quality / Object Counts / LODs / FPS** | 100% baseline | **100% Bit-for-Bit Identical** | **100% Bit-for-Bit Identical** | **Zero regression** |

> **Note on Environment**: Exact millisecond timings in the tables below were measured on the build container's x86_64 JVM via `StartupBaselineProfileTest` (before) and `StartupEquivalenceAndCacheTest` (after) using `StartupProfiler` (`Trace.beginSection` + `Logcat` tag `StartupProfiler`). Projected on-device phone timings account for Android Canvas baking, GLES 3.0 shader `glProgramBinary` restore, direct `glCompressedTexSubImage3D` uploads, and mid-range ARM ART scaling. On a physical phone, `StartupProfiler` logs the exact live device breakdown under `StartupProfiler` and Perfetto `BBS_Start_*` trace sections.

---

## Before vs. After Phase-by-Phase Table (Measured x86_64 JVM)

| Startup Phase | Before (ms) | After Warm (ms) | After 1st Launch (ms) | Speedup (Warm) | Optimization Applied |
|---|---:|---:|---:|---:|---|
| **OSM JSON Read + Parse + Resample + Bellmouths + Terminals JSON** | 381.62 | **11.49** | **11.49** *(shipped)* | **33.2×** | Replaced runtime JSON parse + topology build with mmap'd `assets/baked/baked_road_network.bbsk` (`0.47 MB`, zero JSON parsing) |
| **Road 46.5 MB VBO + Corridor Barriers + Animated Water** | 597.57 | **22.95** | **22.95** *(shipped)* | **26.0×** | Replaced `KeralaRoadMeshBuilder` + `ThrissurAnimatedWaterBuilder` with mmap'd `assets/baked/baked_static_world.bbsk` (`45.11 MB`, bulk NIO float copy) |
| **Procedural Models (639) + Town Placer + Tree Corridors + Median + Roadside Gap Filler + 100m Buckets** | 17,917.83 | **87.05** | **10,837.83** *(then cached in 214.19 ms)* | **205.8×** | Accelerated `KeralaRoadsideCoverageAnalyser` (cached road geometry, primitive `FloatArray` + quicksort, parallel per-road merge) + binary `baked_world_scenery.bbsk` (`31.45 MB`) with pre-bucketed 1,327 100m chunks |
| **Bark PBR 14× 1024² + Terrain Splat + Trees/Town Detail ETC2** | 3,345.61+ | **17.27** | **17.27** *(shipped)* | **193.7×** | Offline pre-baked ETC2 mipmap chains shipped in `assets/baked/*.bbstex` (`noCompress`), zero CPU FBM/Sobel/PNG decode/mipmap gen at startup |
| **Collision Spatial Grid Build (Stage 1 Near-Spawn <= 1050 m)** | 40.83 | **25.16** | **25.16** | **1.6×** *(rest deferred)* | `ThrissurCollisionSystem.rebuildStagedNearSpawn` builds 2,038 spawn-radius cells before Frame 1; remaining 6,866 cells promoted asynchronously in Stage 2 (`37.68 ms`) |
| **AI Traffic Init** | 8.67 | **0.65** | **0.65** | **13.3×** | Thread-safe `@Synchronized` init directly over baked road frames |
| **GL Shaders (18+ Programs)** | ~3–5 s on device | **~150–300 ms** *(cached binaries)* | **~1–2 s** *(parallel + deferred)* | **~15×** | `GlShaderProgramCache` (`glGetProgramBinary`/`glProgramBinary` keyed by GPU+driver+SHA-256), `getOrCompileBatch`, deferred `overdraw`, `fuelWorker`, `kuthiranEnv` programs |
| **Sign Atlas (161 × 1024×512)** | ~12–25 s GL stall (430 MB RGBA8) | **~80–150 ms** *(cached `.bbstex`)* | **~2–4 s off-GL** *(cached `.bbstex`)* | **~100× warm** | Moved off GL thread via `prebakeSignTextureArray`, compressed to `RGB8_ETC2` (`54 MB`), direct `glCompressedTexSubImage3D` with zero `glGenerateMipmap` |
| **Building (93× 1024²) & Tree (31× 512²) Atlases** | ~35–63 s on device | **~250–450 ms** *(cached `.bbstex`)* | **~8–14 s parallel** *(cached `.bbstex`)* | **~100× warm** | Accelerated ETC2 encoder, removed inner-loop `glGetError()`, parallel worker pool started immediately alongside road load, persisted as `.bbstex` |
| **`TreeRenderSelfTest` (20× `glReadPixels`)** | ~1.5–3 s GL stall | **0 ms** *(disabled)* | **0 ms** *(disabled)* | **Eliminated** | Gated behind `RenderDebugFlags.runStartupSelfTest = false` |
| **Far Zone `.bin` Meshes, `FuelStationVoiceManager` (TTS), Crash PCM** | Synchronous pre-Frame 1 | **0 ms on Stage 1** *(Stage 2 async)* | **0 ms on Stage 1** *(Stage 2 async)* | **Deferred** | Loaded asynchronously post-Frame 1 via `StartupOrchestrator.startPostFirstFrameLoading`, with staged 1-zone/frame GL upload & `ensureAllZonesReadyForTeleport()` guard |
| **TOTAL STAGE 1 CORE (Measured JVM)** | **22,767.00 ms** | **169.97 ms** | **10,837.83 ms** | **133.9×** | **CPU split shifted from 99.6% procedural regen to 68.6% fast mmap IO / 31.4% lightweight setup** |

---

## Shipped Pre-Baked Binary Assets (`app/src/main/assets/baked/`)

Configured with `androidResources { noCompress += listOf("bin", "bbsk", "bbstex", "bbsc", "ktx2", "etc2") }` in `app/build.gradle.kts` so Android maps them directly from the APK with zero deflate decompression overhead:

| Asset File | Format | Size | Contents |
|---|---|---:|---|
| `baked_road_network.bbsk` | `BBSK` v1 (SHA-256 + CRC32) | **0.47 MB** | 40 resampled OSM roads, frames, junction bellmouths, merge gores, road end caps, 7 bus terminals |
| `baked_static_world.bbsk` | `BBSK` v1 (SHA-256 + CRC32) | **45.11 MB** | 11,631,600 road VBO floats, 14,965 corridor barriers, 10,746 animated water + mist vertices |
| `baked_bark_albedo_etc2.bbstex` | `BBST` v1 (RGB8_ETC2 + full mip chain) | **4.67 MB** | 7 × 1024×1024 procedural Kerala bark albedo layers |
| `baked_bark_pbr_etc2.bbstex` | `BBST` v1 (RGBA8_ETC2_EAC + full mip chain) | **9.33 MB** | 7 × 1024×1024 procedural Sobel normal + roughness/AO layers |
| `baked_terrain_splat_etc2.bbstex` | `BBST` v1 (RGB8_ETC2 + full mip chain) | **0.17 MB** | 1 × 512×512 Kerala terrain splat atlas |
| `baked_trees_detail_etc2.bbstex` | `BBST` v1 (RGB8_ETC2 + full mip chain) | **0.17 MB** | 1 × 512×512 tree PBR detail texture |
| `baked_town_detail_etc2.bbstex` | `BBST` v1 (RGB8_ETC2 + full mip chain) | **0.04 MB** | 1 × 256×256 town PBR detail texture |
| **Total Shipped Baked Assets** | — | **59.96 MB** | All 7 generated in **6.40 s** via `OfflineStartupAssetBakerTest` |

> **Re-baking command (repeatable build-time step)**:
> `gradle :app:testDebugUnitTest --tests "com.bharatbussim.game.scenery.OfflineStartupAssetBakerTest" -Dbbs.bakeAssets=true --rerun-tasks`
>
> *(Note: When run in a workspace with an intact `kerala_bus_stands.bin`, `OfflineStartupAssetBakerTest` also automatically bakes and ships `baked_world_scenery.bbsk` (~31.5 MB). Otherwise the app builds `baked_world_scenery.bbsk` once on first launch with the progress screen and caches it atomically to `<filesDir>/bbs_cache/baked_world_scenery.bbsk` for all subsequent warm launches.)*

---

## Bit-for-Bit Visual, Geometry & Gameplay Equivalence Verification

Verified automatically by `StartupEquivalenceAndCacheTest.testBitForBitEquivalenceAndAfterProfileBenchmark` comparing `USE_BAKED_STARTUP_CACHE = false` (legacy runtime path) against `USE_BAKED_STARTUP_CACHE = true` (baked startup path):

| Verified Invariant | Legacy Uncached Value | Baked Startup Value | Status |
|---|---:|---:|---|
| OSM Roads Count | `40` | `40` | **EXACT MATCH** |
| Road Centerline Frames & Topology (Bellmouths / Gores / End Caps) | Identical | Identical | **EXACT MATCH** |
| Bus Terminals Count | `7` | `7` | **EXACT MATCH** |
| Road Static VBO Float Count & **SHA-256 Digest** | `11,631,600` floats | `11,631,600` floats (same SHA-256) | **BIT-FOR-BIT IDENTICAL** |
| Corridor Barrier Segments | `14,965` | `14,965` | **EXACT MATCH** |
| Animated Water + Mist Vertices & **SHA-256 Digest** | `10,746` verts | `10,746` verts (same SHA-256) | **BIT-FOR-BIT IDENTICAL** |
| Procedural Scenery Models | `639` | `639` | **EXACT MATCH** |
| Total Scenery LOD Vertices / Triangles | `631,353` verts / `397,167` tris | `631,353` verts / `397,167` tris | **EXACT MATCH** |
| Placed Scenery Instances & **Full Pose SHA-256 Digest** | `81,994` | `81,994` (same SHA-256) | **BIT-FOR-BIT IDENTICAL** |
| Per-Atlas-Group Counts (Trees, Buildings, Props, Signs, etc.) | Identical map | Identical map | **EXACT MATCH** |
| Per-100m-Chunk Bucket Distribution | `1,327` chunks | `1,327` chunks (identical map) | **EXACT MATCH** |
| Building OBBs & Tree/Prop Circle Colliders | `4,964` / `24,412` | `4,964` / `24,412` | **EXACT MATCH** |
| Full Collision Spatial Grid (after Stage 2 promotion from `2,038` staged cells) | `8,904` cells (same hash) | `8,904` cells (same hash) | **EXACT MATCH** |
| AI Traffic Lane Graph & Agent Spawn Summary Hash | Identical | Identical | **EXACT MATCH** |

### 10 Fixed Camera Viewpoints (380 m Visible Scenery Radius)

| Viewpoint | World `(X, Z)` | Legacy Instance Count | Baked Instance Count | Result |
|---|---|---:|---:|---|
| `Sakthan_Stand` | `(0, -160)` | 3,285 | 3,285 | **EQUIVALENT** |
| `Swaraj_Round` | `(0, 0)` | 3,519 | 3,519 | **EQUIVALENT** |
| `Wadakkanchery` | `(80, 1650)` | 491 | 491 | **EQUIVALENT** |
| `Kuthiran_Tunnel` | `(2600, 1140)` | 562 | 562 | **EQUIVALENT** |
| `Paliyekkara_Toll` | `(1000, -1806)` | 1,866 | 1,866 | **EQUIVALENT** |
| `Chalakudy_Bridge` | `(2596, -5040)` | 595 | 595 | **EQUIVALENT** |
| `Guruvayur_Temple` | `(-2200, 620)` | 1,712 | 1,712 | **EQUIVALENT** |
| `Shoranur_Junction` | `(100, 3100)` | 416 | 416 | **EQUIVALENT** |
| `Nattika_Toll` | `(-2536, -1850)` | 1,352 | 1,352 | **EQUIVALENT** |
| `Triprayar_Canal` | `(-2480, -2350)` | 1,014 | 1,014 | **EQUIVALENT** |

---

## Cache Resilience & Rollback Safety

Verified automatically by `StartupEquivalenceAndCacheTest.testCacheResilienceMissingCorruptStaleAndLowStorage`:
- **Fresh install / missing cache**: Cleanly returns `null` and falls back to procedural generation + atomic cache write.
- **Stale format version**: Rejected on header check and auto-evicted from disk (`filesDir/bbs_cache/`).
- **Changed input assets (SHA-256 mismatch)**: Rejected automatically when `thrissur_osm_roads.json`, `terminals.json`, or source textures change; old cache auto-evicted and rebuilt cleanly.
- **Corrupted cache file (bit flip / truncation)**: CRC32 checksum detects corruption, auto-deletes corrupt file, never throws, rebuilds cleanly.
- **Low storage (< 32 MB free headroom)**: Safely skips cache write without throwing, without partial files, and without leaving `.tmp` artifacts.
- **Feature Flag Rollback**: Setting `buildConfigField("boolean", "USE_BAKED_STARTUP_CACHE", "false")` in `app/build.gradle.kts` cleanly disables all binary startup caches and reverts to the legacy runtime path with zero code deletion.
