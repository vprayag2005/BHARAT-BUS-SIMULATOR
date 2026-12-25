# Angamaly–Munnar corridor review

## Scope

This build joins the existing Thrissur world on NH 544 and opens two destinations in the existing stand map. The user selected the Angamaly stand on NH 544 and Munnar Town Bus Stand near the reference pin. Select a stand on the map, use the existing entry action or drive to it, and select Navigate for the other destination. Bay 1 is the game arrival bay. Park aligned with the bay and open the doors. Scenic pins are observation references. No changes to traffic, passenger logic, vehicle creation or toll rates are intended.

## Geographic review

Distances below start at a **proxy south-of-Chalakudy NH 544 tie point** (OSM node 2453277229). Its world anchor is the final welded Thrissur frame (2596, 0.06, −5398), tangent south. This does not establish the exact real-world chainage of the earlier engineered section. Kilometer values describe this selected path only. [Full ordered node profile](profile.csv) · [Both way sequences and tags](ways.json) · [Source attribution](../../DATA_PROVENANCE.md)

| Place | Source km | Game km | Role and movement toward Munnar |
| --- | ---: | ---: | --- |
| Chalakudy | 0 | 0 | Continuous six-lane connection south, existing bridge and stand upstream |
| Angamaly | 11.82 | 2.36 | Served stand off NH 544. Continue via MC Road SH 1, Mattoor and Mekkalady |
| Malayattoor–Kodanad | 26.92 | 5.56 | Cross on way 549017315. Continue via Akanad and Kuruppampady roads toward SH 16 |
| Nellikuzhi | 45.04 | 9.11 | Through waypoint on the Aluva–Munnar road |
| Kothamangalam | — | 9.83 | Transition onto NH 85. Mixed town junctions simplified |
| Neriamangalam | 68.08 | 13.99 | Approach to Periyar |
| Periyar bridge | 68.71–68.96 | 14.25–14.49 | Traverse way 276953642, no stop |
| Cheeyappara | 79.46 | 19.36 | Roadside cascade reference |
| Valara | 81.13 | 20.05 | Valley cascade reference, then Chillithodu area |
| Adimali | 97.44 | 27.12 | Through waypoint, continue NH 85 |
| Pallivasal | — | 36.88 | Tea scenery and map viewpoint |
| Munnar town | 126.81 | 39.48 | Approach via town road and SH 17. Served stand with separate game gate links |

The service spine from Angamaly to the Munnar anchor is approximately 115.0 source km or 37.12 playable km. Actual navigation distance varies by gate. The forward path supplies the common two-way game centerline. The return source search uses the opposing NH 544 carriageway and includes local one-way movements. The game simplifies divided roads to the shared divided-road builder and does not reproduce every one-way turn. Access tags are filtered during path selection. Restriction relations are recorded when present, not enforced by a complete turn-restriction solver.

* **99043.jpg** establishes the highway and Malayattoor area. The Mattoor–Mekkalady connector is a candidate. The screenshot does not conclusively resolve it against other approaches. Kalady and Perumbavoor are context.
* **99041.jpg** supports the Nellikuzhi and NH 85 sequence. Thattekad, Inchathotty and Muvattupuzha are context.
* **99039.jpg** supports the Neriamangalam and waterfall corridor. No light alternative was joined to it.
* **99037.jpg** supports the upper NH 85 approach. The SH 44 shortcut is excluded. Pettimudi Hill Top is unverified. No Anachal or private estate branch was added.
* **99045.jpg** informs distant relief only. There is no named summit identification or northern extension.

## Towns, climbs and signs

The SH 1 approach follows [way 284944302](https://www.openstreetmap.org/way/284944302) through a short one-way junction and [way 1010545515](https://www.openstreetmap.org/way/1010545515) into the two-way section at source km 12.21. The game joins the divided approach to one shared two-lane alignment at game km 2.43. The width tapers around the weld. The divided junction is simplified. Some smaller connector roads lack lane tags. The [MoRTH NH 85 project](https://morth.gov.in/sites/default/files/2-Inv-pub-284-2025-Signed.pdf) describes a two-lane upgrade with optional paved shoulders. Actual construction and shoulder widths vary.

Direction boards use a bilingual table of destinations for the playable corridors. Only junctions supply turn arrows. The sequence on the Munnar climb uses stations from the profile. Elsewhere town positions on the compressed roads are estimates. [Place names and locations](direction-references.csv) were cross-checked with the OSM extract, including Angamaly 245586161, Mattoor 2173763631, Malayattoor 594981675, Kodanad 10594530792, Nellikuzhi 1195407748, Kothamangalam 3713178191, Neriamangalam 1195120425, Adimali 560839888, Pallivasal 560838006 and Munnar 3870703092. The [MoRTH highway list](https://morth.gov.in/sites/default/files/Swachhta/MoRTH%20SHS.pdf#page=52) also identifies the NH 66 coastal corridor. The welcome gantry before the Periyar crossing and commercial signs are authored for the game. There is no field inventory of every sign or exact lane assignment.

The enlarged return near source km 117.43 spans 298.6 game metres and turns 183.7 degrees. Two local curvature peaks in bends.csv refer to that one turn. Hill driving uses signed grade, power-limited acceleration and a progressive retarder. A full-throttle calculation starting at 105 km/h after 60 seconds on a constant 8% climb, level mountain road and 8% descent gave about 37, 55 and 57 km/h. This is a gameplay calibration, not a legal limit or measured coach performance.

The 301 generated sites include six house variants, shops, a mall, cinema and food court for each terminus, two observation pavilions and a tea house. These are fictional scenic sites. Former rectangular tea strips now have varied crowns and tapering ends. River and waterfall materials use moving ripples, foam, reflected light and sky illumination. Cloud cover builds near Neriamangalam and the visibility varies with altitude and location.

## Engineering review

[Alignment and vertical profile](alignment.png) · [Terminal layouts](stands.png) · [Bend screen](bends.csv)

The route uses EPSG:32643 projected deltas with positive east X and north Z. Road lengths scale from 0.20 in the lowlands to 0.43 on the climb. Eleven constrained approach windows and two bridge groups expand toward 1.0. Retained bus dimensions and standard ten-bay aprons are in metres. The regional vertical fit uses 31% of the smoothed relative surface, a grade limiter and flattened stand approaches. The sampled DSM spans 2.7–1461.9 m. Game elevations span 0.06–447.43 m. Peak absolute grade is 8.40%. These are engineering measurements, not a surveyed road profile.

The tight western return near source km 70.09 needed a widened 19 m arc blended into the existing legs. The smallest sampled radius elsewhere is 16.88 m. The CSV records curvature peaks, including ordinary curves. Overlapping rows can describe the same turn. The static screen checks a 12 × 2.48 m body and the three collision circles along nominal lane centers, with a 5.15 m effective wheelbase for steering estimates. It excludes the last few metres beyond the terminal approach where continuing straight crosses the end cap. It does not simulate transient steering, sight distance, brake fade, suspension, rear-axle off-tracking or roof clearance while moving. Minimum geometric margins along the NH 85 sample path are 0.20 m outbound and 0.27 m inbound. The service remains subject to drive validation.

## Reproduction

Use the repository root, Java 21, an installed Malayalam font (Nirmala UI Bold was used on Windows) and Python with osmium, networkx, numpy, scipy, rasterio, pyproj and matplotlib. The original snapshot URLs and hashes are in data/manifests/kerala/munnar_sources.json. Keep the matching raw files under data/raw/munnar if the dated download expires.

```powershell
python tools/munnar/extract.py
python tools/munnar/route.py
python tools/munnar/build.py
python tools/munnar/terrain.py
python tools/munnar/audit.py
$env:JAVA_HOME = 'C:\Program Files\Android\Android Studio\jbr'
$java = Join-Path $env:JAVA_HOME 'bin\java.exe'
$wrapper = @('-classpath','gradle/wrapper/gradle-wrapper.jar','org.gradle.wrapper.GradleWrapperMain','--max-workers=2')
& $java @wrapper '-Dbbs.bakeAssets=true' :app:testDebugUnitTest --tests '*OfflineStartupAssetBakerTest'
& $java @wrapper :app:assembleDebug :app:testDebugUnitTest --tests '*MunnarCorridorTest' --tests '*OfflineStartupAssetBakerTest' --tests '*RoadNetworkValidationTest.validate_allContinuationWelds*' --tests '*BusTerminalsValidationTest.validate_gateRoads*' --tests '*BusTerminalsValidationTest.validate_allSeven*' --tests '*BusTerminalsValidationTest.validate_hino*' --tests '*BusTerminalsValidationTest.validate_osm*' --tests '*BusTerminalsValidationTest.validate_pairwise*' --continue
```

The stand compiler preserves the two edited texture inputs and adds a derived ground atlas. The terrain tool writes the GHT1 offline mesh and forest seed input consumed by the existing static and scenery bakes. The offline scenery builder also reads ghat_sites.csv. The APK uses the normal BBSK path with versions 23, 31 and 32. The static world alone is about 222 MiB before APK compression. The GL renderer uses the existing spatial draw chunks and global road vertex buffer. Device memory and first upload cost are unresolved.

## Terrain and graphics correction

The old procedural ground rose through the extension. Both the terrain vertex shader and the CPU sampler now fade out the old hills before the southbound weld. The GHT1 relief baker also limits the interpolated surface at seven lateral offsets and smooths the surrounding DEM. The bridge profiles now rise above the lowland ground plane. Tree roots use barycentric interpolation on the same mesh. The final planting pass includes the Munnar town approach and excludes the gate lanes and apron.

Run `python tools/munnar/check_clearance.py` after baking. This compares the actual road frames and midpoints at eleven lateral positions against the terrain triangles and the lowland base plane. All 177,221 samples cleared the pavement. The smallest gap was 0.123 m on NH 85. The check excludes rocks, hedges and structures and does not establish continuous clearance between samples.

The road shader uses wheel track wear, laterite and aggregate at the margins, stone courses on parapets, smooth slope normals and detail that fades with distance. The sign baker checks for Malayalam glyph coverage before writing the atlas. The stand count comes from the active terminal list.

### Flow, hill fog and headlight verification

The 342,777,308 byte debug APK passed v2 verification and installed in place via ADB on the V2336. Host and device SHA-256 matched at 83151cd6362568edb07742f1827124e1d3eccda1cb3dfbe77aa4f559444a6526. All seven tests across CoachLightsTest, MunnarCorridorTest and OfflineStartupAssetBakerTest passed. All three packaged BBSK files matched the existing bake. These changes run in the renderer and need no new geometry. Nine GLES shader pairs passed glslang linking.

[Parked at Munnar](light-parked.png) · [Exterior lamps](light-front-low.png) · [Cab off](light-off.png) · [Cab low](light-low.png) · [Cab high](light-high.png)

The phone captures use the parked player bus at Munnar. On the same 2400 × 1080 cab view, mean grayscale in a nearby pavement sample (x 1090–1249, y 588–621) measured 96, 169 and 162 with lights off, low and high. A farther sample (x 1110–1199, y 496–523) measured 176, 178 and 197. These values compare rendered pixels, not light output in lux. Short stationary high-beam samples showed 23.6–23.9 fps at 85% resolution, below 30 fps. The app log showed no fatal exception, invalid GL operation or shader failure during this check.

[Cheeyappara and Valara flow preview](cascade-preview.mp4) · [Bend off](beam0.png) · [Bend low](beam1.png) · [Bend high](beam2.png)

The six-second clip and bend views use the packaged static mesh and road shader in desktop SwiftShader GLES 3.0. They omit the phone sky, instanced scenery, shadows and final grading. The shader advects water texture layers down the existing cascade faces, accelerating with drop and mixing in foam at rock impacts and the base. The beam follows the bus heading and sampled road grade. It is an analytic light on surfaces without a separate headlight shadow map. No phone drive to either cascade or end-to-end performance run was completed.

### Phone and render verification after the town and weather changes (superseded)

The 342,760,924 byte debug APK passed Android v2 signature verification and installed as an in-place update on the V2336. Device and host SHA-256 both read 24fadd8f1692c6f61b0569f5dd661625644fdbce17bb2a5e7bf71e858014e764. The three packaged BBSK files, terrain mesh, site list, roads, terminal data and terminal ground atlas matched the build inputs. The entrance captures show the final gate build. The views facing the streets were taken immediately before the gate refinement at Chavakkad and Vadakke. The app reached gameplay. Both terminal transfers worked. The bus remained parked. Short stationary samples at Angamaly showed 26.4 to 26.5 fps at 85% render resolution. The final Munnar entrance sampled 22.2 fps at 85% resolution, below the 30 fps target. No full-drive frame rate is established.

[Angamaly entrance](peak-angamaly-entry.png) · [Angamaly street](peak-angamaly-road.png) · [Munnar entrance](peak-munnar-entry.png) · [Munnar street](peak-munnar-road.png)

The final Android debug assembly and all ten selected tests passed. Coverage included both service directions, the hill response, town assets, gantry anchoring, pavement joins, terminal gates, the old ground check and packaged cache validation. The earlier separate Hino test was outside this final selection.

The final gate bake protects both the threshold and its approach during curvature refinement. An independent check of the BBSK vertex positions found a flush two-metre crossing on both sides at each of 18 gates. The apron test distinguishes ground at least 10 cm below the new plots from public road surfaces.

A spatial check of the baked scenery compared 70,296 tree and distant vegetation instances with 5,472 building obstacles. It found no conflicts within the expanded footprint including the front and back clearance. There are 757 assets and 115,401 instances.

Eight GLES shader pairs passed compile and link checks. Local SwiftShader views below isolate the actual baked static mesh and road shader. They omit the phone sky, scenery instances, real-time shadows and final color grading. The water, rock faces, tea rows and bridges are stylized meshes. These checks establish geometry and shading, not on-device motion quality.

[Cheeyappara](cheeyappara0.png) · [Valara](valara0.png) · [Periyar](bridge0.png) · [Tea slope](garden0.png)

### Earlier terrain correction on the V2336 (superseded)

[Angamaly facing the highway](angamaly-road.png) · [Angamaly entrance](angamaly-entry.png) · [Munnar facing the road](munnar-road.png) · [Munnar entrance](munnar-entry.png)

The earlier 308,551,801 byte debug APK passed v2 verification. Android installed it in place via ADB. The device and host APK hashes both read d3c1a5cd0f89de4684ea1435501cb34f1f965394b75ab5173d3a14f2daabcb4a. The three corridor tests and the offline asset validation passed. All three BBSK files, the relief file and the sign atlas matched the APK contents. Both shader pairs compiled and linked. Local GLES 3 checks rendered the baked road and relief in isolation at one highway and three NH 85 locations.

The game reached the driving view after a cold launch. The stand directory showed nine destinations. Both Go here actions and both gate views were checked on the phone. The previous overhead ground was absent and the signs displayed Malayalam. The Munnar approach showed trees around the gate and an open lane. A sustained mountain drive, frame rates along the full route and the exact locations of every supplied screenshot remain unverified.

## Open items

No coach-safe parking, private land access, Tea Museum turnaround, Attukad, Mattupetty or Eravikulam service is established. Tea planting, terminal architecture, watercourse widths, supports, retaining walls and cascade sheets are approximations. Terrain density changes with distance from the road. No source-verified hydrology, estate parcel survey, separate tourist service, spatial waterfall recordings or new wet weather simulation was added. The route still needs visual checks for road cuts, close legs, bridge abutments, crest contact, canopy density, wall gaps, day and night signs, docking and recovery. Gate checks on a phone cover only part of G5. G6 awaits acceptance.

## Initial build verification (superseded)

* The offline bake completed for 47 roads and nine stands. The scenery bundle contains 743 models and 94,170 instances. A second generation in a separate directory matched the five corridor inputs byte for byte.
* The Android debug assembly succeeded. Eight of nine focused tests passed, including both corridor tests, connection welds and baked data validation. The two directions were checked as graph paths and geometric samples. No timed end-to-end drive was completed.
* The combined Hino clearance test reported one collision at Vadakke, on ROAD_VADAKKE_STAND_EXIT at (−19.792397, 177.951). Repeating that JUnit method with the current code and HEAD versions of thrissur_osm_roads.json, terminals.json and kerala_bus_stands.bin in an isolated working directory produced the same single kerb collision. Neither new stand was flagged. The original executable was not rebuilt for this comparison. No clearance tolerance or Vadakke geometry was changed.
* Initial debug APK at app/build/outputs/apk/debug/app-debug.apk is 303,270,601 bytes. SHA-256 is 5c742fad2dd62a12db86ea5493b46cfe33f5dd4ca85db70f1956d42811f822ac. The v2 signature verified. The three BBSK files, road types, roads, terminal JSON and binary, relief and ground atlas matched the inputs byte for byte. BBSK entries are stored uncompressed to enable FastAssetReader memory mapping. This adds about 191 MB to the APK and avoids a full direct-buffer copy when mapping succeeds.
* The initial APK installed on the read-only Android 11 API 30 emulator with SwiftShader GLES 3.0. Android reported a cold activity launch in 3.516 seconds. That measures the activity only. The host emulator exited about 33 seconds after GLES initialization with zero world chunks visible in the last performance sample. The captured log contains no app fatal exception or out-of-memory report. The earlier compressed package also lost the emulator during loading. The cause is unresolved. No other virtual or physical device was available. Startup completion, in-game map actions, driving, visual fidelity, performance and warm resume remain unverified. No gameplay screenshots are claimed.
