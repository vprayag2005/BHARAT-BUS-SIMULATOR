# Bharat Bus Simulator — Palakkad three-route implementation

Implement the Palakkad road expansion in the current Bharat Bus Simulator Android project. Use the four embedded map screenshots to identify the requested corridors. Follow the existing game's road, town, building, vegetation, bus stand and asset baking standards. Deliver the connected, playable roads with realistic Kerala surroundings through the normal game.

## 1. Routes to implement

### Route 1 — Shoranur to Palakkad via Ottapalam

Connect the existing Shoranur road to Ottapalam, then continue through the verified Lakkidi and Pathirippala corridor toward Pirayiri and Palakkad. Include Ottapalam town and its bus stand, the rural stretches between towns, junctions, shops, bridges and the Palakkad town approach. Follow the selected dark-purple line in the first map image as the geographic reference. Check actual road geometry for every turn and junction.

### Route 2 — Wadakkanchery to Palakkad via Chelakkara and Thiruvilwamala

Connect the existing Wadakkanchery road to the Chelakkara corridor, through the appropriate Pazhayannur and Thiruvilwamala connections, then via the verified road to Ottapalam. Continue on the shared Ottapalam–Palakkad road. Use the third and fourth images for surrounding towns and the existing corridor. Verify the order of junctions and use the real road crossings over the Bharathapuzha where applicable.

### Route 3 — Thiruvilwamala to Palakkad

Build the separate Thiruvilwamala approach through the user-indicated Kuthian area toward Palakkad. Verify the locality spelling and geographic position using actual map data. Kuthampully and Kuthanur are distinct places and the third image contains a Kuthampully label. Match the intended corridor to the map and available route evidence. Include the correct connections through the surrounding villages and the verified Palakkad approach. Share common road sections with the other routes wherever they coincide.

Make each route drivable in both directions. Preserve the existing Shoranur and Wadakkanchery roads. Connect the three routes into one world using the existing junction and navigation systems. Produce an ordered waypoint list and a source-versus-game map for each approach.

## 2. Geographic data and road layout

Inspect the current road repository, coordinate constants, lane layout, road mesh builder, collision system, scenery provider, terminal registry and baking tools. Use the existing project conventions for road classes and full-size bus dimensions. Read the current source and asset formats before generating the new data.

Use OpenStreetMap road geometry and tags, available elevation data and reliable geographic references. Record source dates and attribution. Check road classification, width, lane count, access, junctions, bridges and railway crossings. Build the actual road alignment from geographic coordinates. Use the screenshots for visual context and route selection.

Map north, east, south and west into the game coordinate system consistently. Verify the transform using several known points and the existing Shoranur and Wadakkanchery connection coordinates. Compare source and game alignments with north arrows. Verify that bends, river crossings and towns appear on the correct sides of the road. Keep the bus and road cross-sections at the project's established metric scale.

Use the existing corridor compression convention where suitable. Preserve curve shape, junction spacing, town entrances and bridge geometry. Match the new road endpoints to existing positions, tangents, elevations and widths. Build junction bellmouths, lane markings and road edges using the current shared builders. Check for duplicate sections, visible seams, abrupt caps, overlapping surfaces and gaps in collision.

## 3. Road surfaces and surrounding land

Match the existing game's asphalt materials, road markings, kerbs, shoulders, drains and junction detailing. Use the appropriate road class for each actual stretch. Narrower village roads should transition naturally into wider town roads. Place reflective markers, barriers, retaining edges and road signs where the real setting supports them.

Use elevation data to shape the surrounding ground. Reconstruct the Bharathapuzha banks, sandbars, water channels and bridge approaches where relevant. Add believable fields, low hills, drainage channels and changes in ground level. Maintain continuous ground contact beneath roads, buildings, trees and stands. Keep rendered surfaces and the existing bus collision surfaces aligned.

## 4. Towns and building frontages

Create distinct, believable town stretches for Ottapalam, Thiruvilwamala, Chelakkara and Palakkad. Preserve the existing Wadakkanchery and Shoranur identity. Study real street references for the approximate building heights, street widths, roof types, shopfront rhythm, setbacks and local landmarks.

Reuse the current Kerala building meshes and material atlases. Mix plastered concrete shops, older tiled-roof buildings, houses, workshops, pharmacies, bakeries and commercial blocks according to the location. Give shops depth through shutters, glazing, verandas, awnings, steps and visible side walls. Place signs on the correct facade plane with readable lettering.

Vary building height, width, color and spacing. Place frontage along the actual road direction, with entrances facing the street. Include compound walls, paved forecourts, footpaths, drains, utility poles and small roadside structures where space permits. Use existing placement guards and oriented collision bounds to keep buildings clear of the carriageway, junctions and bus stand gates.

Palakkad should have the scale and density of a district headquarters. Ottapalam should have a compact town street with its own frontage character. Thiruvilwamala should retain its hill-village character and local relief. Between towns, gradually transition into fields, planted compounds and scattered buildings.

## 5. Trees and vegetation

Use the existing Kerala tree library with realistic species, trunk dimensions and canopy proportions. Mix coconut palms, mango, jackfruit, rain trees, neem and locally appropriate vegetation. Match vegetation density to fields, settlements, riverbanks and roadside compounds.

Vary tree age, scale, rotation and restrained natural color. Place trunks on the sampled ground with correct contact and shadows. Keep branches clear of buildings, signs and the bus envelope. Preserve road sightlines at curves and junctions. Use the current vegetation LOD and placement systems for mobile performance.

## 6. Direction boards and place names

Use the current direction-board system and sign atlas conventions. Verify every place name, road reference and destination against the actual junction. Include Shoranur, Wadakkanchery, Chelakkara, Thiruvilwamala, Ottapalam, Lakkidi, Pathirippala, Pirayiri and Palakkad where appropriate.

Use correct English and Malayalam spellings. Shape Malayalam text with the project's supported font pipeline. Place advance signs before meaningful turns and confirmation boards after junctions. Align boards to the approach direction, with readable size, correct arrow direction, sensible mounting height and clear visibility. Keep boards out of the carriageway and prevent trees or buildings from covering them.

## 7. Bus stands

Implement Ottapalam Bus Stand, Thiruvilwamala Bus Stand and Palakkad Bus Stand. Preserve the existing Shoranur Bus Stand. Verify the intended site and access roads using geographic references. Follow the existing game's generic bus stand design and baking standards.

Use the terminal registry, mesh compiler, PBR atlases, collision layouts and map selection. Provide appropriately sized bus bays, platforms, roof structures, apron paving, kerbs, drainage, benches and bilingual nameboards. Match the established bus clearance and gate dimensions. Give each stand a distinct frontage suited to its town.

Connect entry and exit roads to the correct local streets. Define valid gate positions, headings, plot polygons, apron bounds, bay coordinates and spawn poses. Test the existing Hino bus through each gate and bay in both directions. Keep walls, columns and props outside its swept footprint. Verify stand geometry and collision are loaded from the baked assets.

## 8. Bake and integrate

Bake the complete road network, junction geometry, terrain, building frontages, vegetation, signs and bus stands using the existing offline pipeline. Maintain deterministic generation and source manifests. Update the existing cache inputs and verify both fresh and cached startup paths.

Use the existing Android renderer, scenery batching, LOD and chunk streaming. Keep the new content usable offline. Preserve existing world geometry and interactions. Check the road graph and navigation for all three routes and their reverse directions.

## 9. Verification

Run the existing road continuity, road network, terminal clearance, scenery placement and startup equivalence tests. Add focused checks for the new connections and orientation. Verify the Android debug build.

Capture driver-height and overhead views of the Shoranur connection, Ottapalam town, the Thiruvilwamala approach, the rural connector and the Palakkad stand. Compare the road alignment with the supplied maps. Check ground contact, sign readability, building frontage, vegetation scale, bridge levels and terminal access. Report any geographic adaptations and verification results accurately.

## 10. Negative prompt

Avoid mirrored or inverted coordinates, incorrect northing, wrong turns, disconnected roads, duplicated shared sections, misplaced town centers and guessed junctions. Avoid floating roads, buried pavement, abrupt grade changes, bridge deck gaps, overlapping meshes, barriers across stand gates and turns too tight for the existing bus.

Avoid cartoon trees, repeated identical vegetation, floating trunks, oversized canopies, trees inside roads, cloned buildings, flat facade cards, stretched textures, excessive saturation and unreadable Malayalam. Avoid generic city blocks in rural areas and landmarks placed away from their real locations.

Avoid incorrect place names, reversed direction arrows, random road numbers, signs facing away from the approach and foliage hiding signboards. Avoid unlicensed map tiles or extracted game assets. Avoid changing unrelated systems or adding content outside the three requested routes. Use original assets and the existing project standards throughout.

## Geographic reference leads

Kerala Tourism Ottapalam https://www.keralatourism.org/destination/ottappalam-palakkad/148/

Kerala Tourism Thiruvilwamala https://www.keralatourism.org/malabar/thiruvilwamala/32

Kerala Tourism Shoranur https://www.keralatourism.org/malabar/shoranur/47

OpenStreetMap https://www.openstreetmap.org/copyright
