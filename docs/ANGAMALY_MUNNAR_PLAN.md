# Angamaly–Munnar implementation plan

G0–G5 approved by the user under README rule 1. The selected sites are Angamaly on NH 544 and Munnar Town Bus Stand. See [implementation and verification results](reports/munnar/README.md) for remaining checks. This is a cross-district corridor through Ernakulam and Idukki attached to the existing Thrissur world. No district acceptance is implied. Traffic, AI, vehicle spawning, passenger simulation, existing tolls and unrelated artwork stay unchanged.

## Findings from the checkout

* MainActivity opens Thrissur3DRoadViewport and ThrissurGlWorldRenderer. Keep that entry point, shared Kotlin world and offline assets.
* In ThrissurRoadModels.kt the engineered NH 544 south road ends at (2596, 0.05, −5398). Decoding frame 366 of ROAD_NH544_PALIYEKKARA_TO_CHALAKUDY in the shipped road file gives (2596, 0.06, −5398), tangent (0, 0, −1), half-width 16.54 m and median half-width 1.04 m. **Recheck against current generated frames before welding.** The shipped BBSK road, static and scenery headers are 14/13/12 while WorldBakeSerializer requires 20/26/26. These files cannot establish current runtime geometry. The class A configuration also differs from the older road audit.
* Use the repository's continuationPairs weld and cap exclusion only when the extension exists. Check the ViewModel turn-back exception, boundary signs, rail ends, lane links and collision. Preserve the bridge and stand plot X 2618–2748, Z −5406 to −5266, including gate connections at −5294 and −5368.
* The local data directory has Thrissur inputs but no reviewed expansion alignment or DEM. The declared Swaraj origin (10.5244 N, 76.2144 E) projects to (632883.2001, 1163650.1801) m in UTM 43N, within 1 mm of the constants. The existing engineered road cannot be recovered simply by applying the declared 0.20 scale.
* Android Studio JBR 21 and the wrapper JAR exist. The checkout has a POSIX gradlew and no gradlew.bat. Wrapper properties request Gradle 9.3.1, while 9.4.1 is cached. No LFS pointer stubs found in tracked Android assets. SDK adb listed no device. Preserve existing terminal atlas edits, road Blender/FBX edits and untracked user files.

## G0 — Resolve the corridor and sites

The following is a reference sequence, not surveyed routing. Compare the dark line in each independently oriented frame with connected source ways. Keep the light alternative separate.

| PDF image | Proposed role | Decision still needed |
| --- | --- | --- |
| 99043.jpg | Puthukkad and Kodakara upstream, Chalakudy join, NH 544 to Angamaly Bus Stand, Malayattoor vicinity | Identify passenger stand and legal gates, resolve connector and river crossings. Kalady and Perumbavoor labels alone do not select turns. |
| 99041.jpg | Nellikuzhi and Kothamangalam approach toward Neriamangalam | Verify state road and NH 85 transitions, town bypasses and access in each direction. Thattekad and nearby labels are context. |
| 99039.jpg | Periyar bridge traversal, Cheeyappara, Valara, Chillithodu, onward to Adimali | Verify deck and banks, cascade order and sightlines, lay-bys and each bend. No on-deck stop. |
| 99037.jpg | Upper climb, Pallivasal and Chithirapuram estate landscape, Munnar Bus Stand | Resolve close legs and final public entrance independently of the pin. No inferred Pettimudi or Anachal detour. |
| 99045.jpg | Regional ridge and valley context | Verify skyline from DEM. No extra regional roads or unsupported summit labels. |

Acquire dated OSM ways, nodes and restrictions plus licensed Copernicus GLO-30 coverage offline. Record hashes, bounds, CRS, vertical datum, resolution, licenses, attribution and corrections in manifests and DATA_PROVENANCE.md. Review road tags, access, names, bridge and gate evidence against official sources and permitted field references. Publish ordered way IDs, turns, roles, forward/reverse links and distances. Bring materially different alignments or stand identities back for selection.

Propose scenic views at both waterfalls, one verified tea-country viewpoint and a short Nallathanni Tea Museum visit with return. Enable stops only with evidence for safe coach entry, standing and departure. Seek approval for any adapted pull-off or alternative visit. Evaluate Attukad, Mattupetty and Eravikulam separately after core service. No private or protected shortcuts.

## G1 — Validate geometry before final art

1. Project in double precision from EPSG:4326 to EPSG:32643. Tie the route to the regenerated seam with east +X, north +Z and elevation +Y, checking headings and inverse anchors. Record source and playable chainage. Compress repetitive straights first and keep cross-sections 1:1. Protect bridge lengths, junctions, bend radii, leg spacing, terminal throats and scenic reveals. Solve grades over playable lengths. Publish centerline overlays and profile statistics.
2. Generate shared road samples for mesh, lanes, barriers and contact. Extend road_types.json and width normalization for evidenced two-lane sections. Preserve apexes with adaptive sampling. Measure handedness, sight distance, crossfall, widening, grade, stopping distance and clearances. Sweep the actual Hino axles, corners, overhangs and underside in both directions. Produce a sheet per critical bend and reject clipping, folded offsets or forced reversing.
3. Draw separate site plans before modeling. Document confidence, plot, approach, entry/exit, drainage, apron grades, bays, waiting space, roof and column clearance. Test gate and bay sweeps. Distinguish the lowland frontage from the hillside stand. Treat unsupported architectural details as adaptations.

## G2 — Drive the connected Android prototype

Route KeralaRoadMeshBuilder, vehicle contacts, collision correction, cameras, lights, terminal pads and placement through a shared surface query keyed by road, edge and level. Preserve legacy ShoranurRailwaySystem behavior elsewhere. Separate deck, terrain and water. Filter X/Z collision candidates by applicable layer and test close switchback legs. Validate left-side travel and directed junctions in TerminalRoutePathfinder, including its currently bidirectional branch links. Drive both services and the seam in both directions, testing crest clearance, steering, braking, grade restart and recovery before detail art.

## G3 and G4 — Finish scenery, stands and interaction

* Stream matched terrain LODs, ridges, riverbanks and abutments. Build slope cuts, weep holes, damp retaining walls, drains, culverts, collidable parapets, guardrails and directional chevrons. Use KeralaRoadSignCatalog, DirectionBoardSystem, existing W-beam geometry and PlacementGuard. Reserve pavement and bay clearance.
* Progress from lowland shops and compounds to forest canopy and understory, distinct waterfall channels, mixed cultivation, contour-following tea hedges and hill-town streets. Reuse existing materials, lighting and licensed audio. Avoid repeated identical scenes, baked map imagery and invented bends. Capture driver and overhead views, including both stands, protected turns, stops and LOD boundaries.
* Extend terminals.json, BusTerminalRegistry, tools/compile_kerala_bus_stands.py, TerminalMeshLayout and the explicit BusTerminalsWorldProvider fallback dispatch. Extend seven-stand checks without losing legacy coverage. Verify shaped Malayalam and English signs, map extent, assigned bays, wrong-bay rejection, existing dwell interactions, return routing, cancellation and free roam. Keep scenic visits optional and level-aware.

## G5 and G6 — Bake, verify and hand off

Baseline a physical device when available before changes. Track frame percentiles, thermal state, startup, RAM, uploads, draw calls, stalls and package size against the same drive and camera. Use the repository's 30/60 FPS targets and 1.2 GB RAM ceiling. Check RoadGraphChunkStreamer lookahead across bends, bounded GPU residency, context recreation and offline first load.

Include all regional inputs in the relevant serializer hashes and startup cache validation. Rebuild terminal assets without overwriting unrelated source art. From PowerShell use the wrapper entry point below. Run the baker again without the flag to verify packaged files. Compare independent bake hashes, stale-cache rejection, fallback geometry and actual Android loader logs.

```powershell
$env:JAVA_HOME = 'C:\Program Files\Android\Android Studio\jbr'
$java = Join-Path $env:JAVA_HOME 'bin\java.exe'
$wrapper = @('-classpath','gradle/wrapper/gradle-wrapper.jar','org.gradle.wrapper.GradleWrapperMain')
& $java @wrapper '-Dbbs.bakeAssets=true' :app:testDebugUnitTest --tests '*OfflineStartupAssetBakerTest' --rerun-tasks
& $java @wrapper :app:testDebugUnitTest --tests '*OfflineStartupAssetBakerTest' --rerun-tasks
& $java @wrapper :app:assembleDebug
```

Run focused RoadNetworkValidationTest, RoadContinuityValidationTest, BusTerminalsValidationTest, StartupEquivalenceAndCacheTest, scenery coverage, performance and new expansion suites. Exclude traffic work. Inspect APK contents and test cold/warm launch, pause/resume and sustained drives on hardware. Report actual commands, failures, visual evidence, distances, elevation, drive times, changes and unresolved details. Leave hardware verification pending without a device and G6 pending user acceptance.
