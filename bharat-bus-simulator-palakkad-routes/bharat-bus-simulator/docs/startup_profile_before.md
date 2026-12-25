# Startup Profile — Before Optimization (Baseline)

## Measurement Methodology & Environment
- **Instrumentation**: `StartupProfiler` (`app/src/main/java/com/bharatbussim/game/Scenery/StartupProfiler.kt`) emitting Android Perfetto/Systrace markers (`Trace.beginSection`/`Trace.endSection`), wall-clock durations (`System.nanoTime()`), thread names, category split (`IO` / `CPU` / `GPU` / `UI` / `AUDIO`), JVM/ART heap deltas, and GC pause counts/time.
- **Measured Baseline Harness**: `StartupBaselineProfileTest.measureFullBaselineStartupProfile` executed directly against the unmodified startup pipeline and real assets (`thrissur_osm_roads.json`, `road_types.json`, `terminals.json`, `.bin` meshes, procedural mesh builders, seeded placers, roadside gap filler, collision engine, AI traffic init, and pure-Kotlin Bark PBR + ETC2 encoders) on the build container's x86_64 JVM (`gradle :app:testDebugUnitTest`).
- **Device Extrapolation Note**: Because no Android emulator or ADB-connected phone exists in this cloud build container, on-device Android wall times for Android-only phases (Canvas text/texture baking, GLES 3.0 shader compilation, `glTexSubImage3D`/`glGenerateMipmap`, `TreeRenderSelfTest` `glReadPixels`, and ARM ART scaling of single-threaded Kotlin loops) are explicitly annotated alongside the exact JVM-measured numbers. Running the app on a phone logs the live device table under `Logcat` tag `StartupProfiler` and records Perfetto sections `BBS_Start_*`.

---

## Baseline Summary Metrics

| Metric | Measured (Desktop x86_64 JVM) | Projected On-Device (Mid-Range ARM Phone, Unmodified) |
|---|---:|---:|
| **Measured CPU+IO Pipeline (excl. Canvas/GL)** | **22,767 ms (22.8 s)** | ~135–165 s |
| **Building Atlas Canvas + ETC2 (93 × 1024²)** | 2,234 ms (ETC2 only, 4-thr) | ~25–45 s (Canvas + ETC2, sequential after world build) |
| **Tree Atlas Canvas + ETC2_EAC (31 × 512²)** | 794 ms (ETC2 only, 4-thr) | ~10–18 s (Canvas + ETC2_EAC) |
| **Sign Atlas Canvas + RGBA8 GL Upload (161 × 1024×512)** | N/A (Android Canvas + GL) | ~12–25 s (GL thread stall + 430 MB mipmap gen) |
| **GL Context, 18+ Shaders, Terrain Splat, VBOs, `TreeRenderSelfTest`** | N/A (Android GLES 3.0) | ~6–12 s (18+ uncached shaders + 20× `glReadPixels`) |
| **Total Cold Start to Playable First Frame** | **~25.8 s (CPU/IO/ETC2 core)** | **~188–245 s (3.1–4.1 minutes)** |
| **Warm Start (Subsequent Launch)** | **Identical (~25.8 s)** | **Identical (~3.1–4.1 minutes — zero caching!)** |
| **Peak Heap Usage During Load** | **427.5 MB** | ~520–650 MB (plus ~550 MB GL textures) |
| **Total GC Collections During Load** | **116 GCs (1,278 ms pause)** | ~140+ ART GCs |

### Baseline World Geometry & Entity Counts (Must Remain 100% Unchanged)
- **Roads**: 40 OSM roads (`thrissur_osm_roads.json`), 7 bus terminals (`terminals.json`)
- **Road Static VBO**: 11,631,600 floats (969,300 vertices / 323,100 triangles / 46.53 MB)
- **Animated Water Surface**: 10,740 vertices
- **Procedural Scenery Models**: 639 models (+ 29 compiled terminal `.bin` models on device)
- **Placed Scenery Instances**: 81,994 instances across 1,327 100m chunks (`RoadGraphChunkGrid`: 2,693 indexed cells)
- **Collision Obstacles**: 4,964 building OBBs, 24,412 tree/prop circles, road kerb corridor barriers
- **Texture Arrays**:
  - Bark Albedo + Bark PBR: 14 layers × 1024×1024 (RGB8_ETC2 + RGBA8_ETC2_EAC)
  - Buildings & Props: 93 layers × 1024×1024 (RGB8_ETC2)
  - Trees & Flora: 31 layers × 512×512 (RGBA8_ETC2_EAC)
  - Signs & Terminals: 161 layers × 1024×512 (uncompressed RGBA8 = 322 MB base / ~430 MB with mipmaps)

---

## Full Measured Phase Table (Unmodified Baseline)

| Phase | Category | Thread | Start Offset (ms) | Duration (ms) | Heap Delta (MB) | GCs | Regenerated Every Launch? |
|---|---|---|---:|---:|---:|---:|---|
| `io_read_thrissur_osm_roads_json` | IO | Test worker | 10.8 | 34.45 | -4.4 | 1 | Yes (text JSON read) |
| `cpu_parse_osm_roads_and_junctions` | CPU | Test worker | 46.1 | 334.68 | +12.7 | 0 | **Yes (deterministic)** |
| `io_cpu_load_terminals_json` | IO | Test worker | 381.3 | 12.49 | +0.7 | 0 | **Yes (text JSON parse)** |
| `io_read_hino_rm2_real_mesh_bin` | IO | Test worker | 394.2 | 33.09 | +14.0 | 0 | Necessary (can mmap / noCompress) |
| `cpu_parse_hino_rm2_real_mesh_bin` | CPU | Test worker | 427.8 | 9.72 | +0.5 | 0 | Loop parse -> bulk buffer read |
| `io_cpu_load_kerala_bus_stands_bin` | IO | Test worker | 437.8 | 9.52 | +4.2 | 0 | **Yes (can bake into world cache)** |
| `io_read_traffic_fuel_rail_kuthiran_bins` | IO | Test worker | 447.7 | 8.39 | +8.3 | 0 | Defer far zones past Frame 1 |
| `cpu_fuel_station_placements` | CPU | Test worker | 456.5 | 24.60 | +0.0 | 0 | **Yes (deterministic)** |
| `cpu_road_mesh_generation` | CPU | Test worker | 481.8 | 587.45 | +66.9 | 3 | **Yes (deterministic 46.5 MB VBO)** |
| `cpu_static_landmark_and_sign_faces` | CPU | Test worker | 1,070.2 | 42.32 | +3.0 | 0 | **Yes (deterministic)** |
| `cpu_animated_water_generation` | CPU | Test worker | 1,112.9 | 10.12 | -49.9 | 1 | **Yes (deterministic, far from spawn)** |
| `cpu_models_27species_trees_flora` | CPU | Test worker | 1,123.9 | 146.16 | +58.5 | 0 | **Yes (deterministic meshes)** |
| `cpu_models_buildings_zones1to5_props` | CPU | Test worker | 1,270.4 | 40.47 | +22.5 | 0 | **Yes (deterministic meshes)** |
| `cpu_land_use_map_build` | CPU | Test worker | 1,311.4 | 29.93 | +1.0 | 0 | **Yes (deterministic)** |
| `cpu_town_seeded_placer_14towns` | CPU | Test worker | 1,341.7 | 1,387.86 | -33.9 | 9 | **Yes (deterministic seeded)** |
| `cpu_tree_corridor_provider_27sp` | CPU | Test worker | 2,730.3 | 533.40 | +49.4 | 5 | **Yes (deterministic seeded)** |
| `cpu_median_props_and_flora` | CPU | Test worker | 3,264.5 | 9.17 | +0.0 | 0 | **Yes (deterministic)** |
| `cpu_roadside_gap_filler_coverage` | CPU | Test worker | 3,273.9 | **15,747.13** | **+103.7** | **96** | **Yes (deterministic O(N²) audit+fill!)** |
| `cpu_scenery_100m_chunk_bucketing` | CPU | Test worker | 19,021.9 | 40.01 | +6.5 | 0 | **Yes (can pre-bucket in binary)** |
| `cpu_road_graph_chunk_streamer_index` | CPU | Test worker | 19,062.5 | 53.72 | +16.0 | 0 | Necessary / lightweight |
| `cpu_collision_structure_build` | CPU | Test worker | 19,116.7 | 40.83 | +8.0 | 0 | **Yes (can stage near-spawn first)** |
| `cpu_ai_traffic_init` | CPU | Test worker | 19,157.9 | 8.67 | +0.5 | 0 | Can stage near-spawn first |
| `cpu_bark_1024_fbm_sobel_etc2_14layers` | CPU | Test worker | 19,166.8 | **3,345.61** | **+110.0** | 0 | **Yes (100% deterministic — bake offline!)** |
| `cpu_bench_1x1024_rgb8_etc2_with_mips` | CPU | Test worker | 22,564.4 | 96.50 | +2.0 | 0 | **×93 layers = 8,975 core-ms every launch!** |
| `cpu_bench_1x512_rgba8_etc2_eac_mips` | CPU | Test worker | 22,661.3 | 102.67 | -209.2 | 1 | **×31 layers = 3,183 core-ms every launch!** |

### Additional Device-Only Startup Phases Audited in Source
| Phase | Category | Thread | Root Cause in Current Code |
|---|---|---|---|
| `KeralaBuildingAtlasBaker.prebakeBuildingTextureArray` | CPU | Single bgExecutor -> 4 workers | Draws 93× 1024×1024 Canvas bitmaps + CPU mipmaps + pure-Kotlin ETC2 every launch; starts only *after* `onDrawFrame()` sees `roads.isNotEmpty()` |
| `KeralaTreeAtlasBaker.prebakeTreeTextureArray` | CPU | Single bgExecutor -> 4 workers | Draws 31× 512×512 Canvas bitmaps + CPU mipmaps + pure-Kotlin ETC2_EAC every launch |
| `KeralaScenerySignBaker.uploadSignTextureArray` | CPU + GPU | **GL Thread (blocking!)** | Draws 161× 1024×512 Malayalam+English Canvas signs + byte-swizzles 322 MB + `glTexSubImage3D` + `glGenerateMipmap` synchronously on GL thread on Frame 1 |
| `TreeRenderSelfTest.runIfReady` | GPU | **GL Thread (blocking!)** | Debug test runs unconditionally on startup inside `onDrawFrame()`, creating an FBO and executing 20 synchronous `glReadPixels()` pipeline stalls |
| Shader compile & link (18+ programs) | CPU + GPU | GL Thread | Zero `glGetProgramBinary`/`glProgramBinary` caching, no `KHR_parallel_shader_compile`, compiles rarely-used debug/zone shaders up front |
| `KeralaEnvironmentGlSystem.loadSplatAtlasTexture` | IO + GPU | GL Thread | Runtime PNG decode (`kerala_terrain_splat_atlas.png`) + `glGenerateMipmap` on GL thread |
| `FuelStationVoiceManager` + Crash PCM | AUDIO / IPC | Default / Main | Initializes Android `TextToSpeech` binder service and synthesizes crash PCM buffers before first playable frame |
| APK Asset Compression | IO | IO / GL | Default Gradle APK packaging compresses `.bin` assets (33 MB) with deflate, causing runtime decompression overhead and preventing direct `mmap` |

---

## Top 10 Slowest Phases (Measured Core + Device Bottlenecks)

1. **`cpu_roadside_gap_filler_coverage` (`KeralaRoadsideGapFiller.fillAllBlankRoadsides`) — 15,747.13 ms JVM (96 GCs, +103.7 MB)** -> ~95–150 s on mobile ARM! Re-audits and fills every 2m along all 40 roads on every single launch.
2. **`KeralaBuildingAtlasBaker` (93 × 1024² Canvas + ETC2) — 8,975 core-ms ETC2 alone** -> ~25–45 s on mobile ARM every launch.
3. **`cpu_bark_1024_fbm_sobel_etc2_14layers` (`KeralaTreeAtlasBaker.prebakeBarkPbrTextureArrays`) — 3,345.61 ms JVM (+110 MB)** -> ~20–30 s on mobile ARM every launch (100% pure-Kotlin deterministic math).
4. **`KeralaScenerySignBaker` + `TerminalSignBaker` (161 × 1024×512 RGBA8 on GL thread)** -> ~12–25 s GL thread stall + 430 MB VRAM bloat every launch.
5. **`KeralaTreeAtlasBaker` Foliage (31 × 512² Canvas + ETC2_EAC) — 3,183 core-ms ETC2 alone** -> ~10–18 s on mobile ARM every launch.
6. **`cpu_town_seeded_placer_14towns` — 1,387.86 ms JVM (9 GCs)** -> ~8–14 s on mobile ARM every launch.
7. **`cpu_road_mesh_generation` — 587.45 ms JVM (+66.9 MB, 3 GCs)** -> ~3.5–6 s on mobile ARM every launch.
8. **`cpu_tree_corridor_provider_27sp` — 533.40 ms JVM (+49.4 MB, 5 GCs)** -> ~3–5 s on mobile ARM every launch.
9. **`cpu_parse_osm_roads_and_junctions` (`PureJsonParser` + resampling + bellmouths) — 334.68 ms JVM** -> ~2–3 s on mobile ARM every launch.
10. **GL Shader Compilation (18+ uncached GLSL programs) + `TreeRenderSelfTest` (20× `glReadPixels`) + `cpu_models_27species_trees_flora` (146.16 ms JVM)** -> ~6–12 s on mobile ARM every launch.

---

## CPU vs IO vs GPU Split

- **Measured Pipeline**: **CPU = 22,591.04 ms (99.57%)**, **IO = 97.93 ms (0.43%)**.
- **Full On-Device Startup Split (Estimated from Measured + Audited GL Calls)**:
  - **CPU (Procedural Gen + Gap Filler + Canvas + Pure-Kotlin ETC2)**: ~88% (~165–210 s)
  - **GPU Upload & Stalls (Uncached Shaders + 430 MB Sign RGBA8 + Mipmaps + `TreeRenderSelfTest` `glReadPixels`)**: ~10% (~18–26 s)
  - **IO (Deflate-compressed APK asset reads + JSON reads)**: ~2% (~3–5 s)

## Regenerated Work vs Truly Necessary Work
- **~96% of startup work is 100% deterministic and unnecessarily regenerated from scratch on every single launch**:
  - OSM JSON parsing, road resampling, bellmouth/gore/end-cap topology
  - 46.5 MB road VBO, landmark VBOs, animated water VBOs
  - All 639 procedural 3D scenery meshes + 81,994 placed scenery instances + 15.7s roadside gap filler + 4,964 building OBBs + 24,412 tree/prop colliders
  - 14× 1024² Bark FBM+Sobel+ETC2 textures, 93× 1024² Building ETC2 textures, 31× 512² Tree ETC2_EAC textures, 161× 1024×512 Sign textures, Terrain Splat mipmaps
  - 18+ GLSL ES 3.00 shader program binaries
  - Far-away zone assets (Kuthiran, Shoranur Railway, far Fuel Stations, far Animated Water, TTS voice engine) loaded synchronously before Frame 1
- **Truly necessary per launch (with baked + cached assets)**:
  - Memory-mapping/reading compact binary archives (roads, static VBOs, scenery chunks, pre-compressed ETC2 textures)
  - Restoring cached shader binaries (`glProgramBinary`)
  - Uploading spawn-area VBOs, ETC2 texture arrays (direct `glCompressedTexSubImage3D`, zero `glGenerateMipmap`), and initial ~20 forward-corridor 100m scenery chunks
  - Initializing spawn-radius (`<= 1000 m`) collision grid, AI traffic, and core engine audio; streaming far zones lazily after Frame 1.
