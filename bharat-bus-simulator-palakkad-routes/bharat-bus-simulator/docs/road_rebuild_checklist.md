# Thrissur road rebuild checklist

- [x] Inventory the Android inputs, authored junction data, collision geometry and Hino enclosure. Assemble a baseline APK and run the original JVM suite.
- [x] Classify all 40 roads loaded by Android. Use the same lane boundaries for paint and ambient traffic. Limit the Sakthan gate narrowing to the gate and retain the four-lane cross section on the approach to Swaraj Round.
- [x] Update the district road mesh, paint and edge profiles. Align clipped dashes to the road frames, correct triangle winding, and run the existing geometry checks on continuations, junctions, the ring and approaches.
- [x] Add dropped kerbs and textured tactile strips at eligible junction crossings. Use the PBR road strip for the Paliyekkara concrete running surface and retain the toll markings and joints.
- [x] Use the authored joins for terminal navigation. Reposition trees affected by the widened Sakthan approach where shoulder, building, land-use and landmark checks allow it. Move the associated trunk colliders with them.
- [x] Regenerate the road, static-world and scenery caches from the updated content.
- [x] Check active lane width against the measured coach body at one-metre intervals.
- [ ] Establish zero swept-path and model-clearance defects throughout the district, including independent access meshes and all junction manoeuvres.
- [ ] Exercise each road class and requested approach in the game. Validate the 45 FPS floor, steady 60 FPS, GPU under 14 ms and comparable startup times on an Android device.

## Evidence so far

The original APK assembled. Its JVM suite ran 88 tests with two failures, both caused by the invalid shipped road cache. The initial rebuilt APK assembled and its JVM suite passed 90 tests. The road suite passes its geometry, mesh winding, terminal corridor, and lane width checks after the gate-width and tree-placement changes.

The pavement audit traces 39,455 one-metre stations over the 40 graph roads. It records 753 stations inside sections handled by junction geometry. The exposed active lanes have zero widths below the measured 2.6942 m coach body. The scenery audit uses asset bounding boxes and the measured coach height and length to identify candidate conflicts. Whole terminal meshes, road furniture in medians, and trees can register as contacts even when individual triangles clear the coach. The current audit records 5,798 bounding-box contacts across 68,359 instances. Exact model clearances and a speed-dependent three-dimensional swept path remain open.

Native review uses an Android 11 x86_64 emulator running OpenGL ES 3.0 on the Windows host. Geometry review captures use the repository JVM rasterizer. The proxy vehicles, scenery blocks and flat material colours in those captures serve geometry inspection. Road texture and lighting assessment belongs to the native screenshots.

## Visual review

On Kodakara’s service-road approach, white inner edge lines and the existing yellow kerb paint have visibly distinct roles. The Sakthan geometry views show the four-lane double yellow centreline, kerbed town footpaths and several connected approaches. The offline captures establish neither the tactile texture fidelity nor the absence of small depth artefacts. The coarse proxy crowns also obscure sight lines in the overhead terminal view.

The native driver frame shows visible paver joints, defined kerb faces and dash alignment on the nearby approach. It also shows coarse asphalt contrast, busy distant paint and a pale silhouette that intermittently obscures the view above the road. The same silhouette is visible in the baseline driver and chase frames. The native visuals fail the requested polish threshold. The interim emulator run reached the road screen and accepted a driver camera switch and throttle input.

