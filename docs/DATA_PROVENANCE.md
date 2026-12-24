# Data Provenance and Licensing Register

This register records all external data sources, digital elevation models, 3D models, textures, audio, and code libraries used in Bharat Bus Simulator.

## 1. Geographic & Elevation Data Sources

| ID | Dataset / Source | Coverage / Region | License | Terms & Attribution Requirements | Verification Status | Usage Phase |
| :--- | :--- | :--- | :--- | :--- | :--- | :--- |
| **GEO-01** | OpenStreetMap (OSM) | Kerala (Thrissur pilot district) | Open Database License (ODbL 1.0) | Requires clear in-game and documentation attribution: *"© OpenStreetMap contributors"*. Database share-alike rules apply to derived spatial databases. | Verified source | Master Build |
| **DEM-01** | Copernicus DEM GLO-30 | South India (Kerala, TN, KA) | Open / Copernicus License | 30m resolution digital surface model. Free for commercial/non-commercial use with citation. | Documented | Master Build |
| **REF-01** | Survey of India / Official Road Gazettes | Kerala State / District boundaries | Public reference / Government of India | Authoritative classification reference for National Highways (NH 544, NH 66) and State Highways (SH 69, SH 61, SH 51). | Verified | Master Build |
| **REF-02** | Kerala State Road Transport Corporation (KSRTC) & Local Municipality Records | Thrissur District Terminals | Public reference | Spatial positions for Sakthan Thampuran Private Bus Stand and Vadakke (Priyadarshini) Bus Stand. | Verified | Master Build |

---

## 2. Verified Landmark Register (Thrissur Master Build)

| Landmark Identifier | Real-World Name | Malayalam Name | Coordinates | Elevation | Verification Notes |
| :--- | :--- | :--- | :--- | :--- | :--- |
| `DEST_SAKTHAN_STAND` | Sakthan Thampuran Bus Stand | ശക്തൻ തമ്പുരാൻ ബസ് സ്റ്റാൻഡ് | 10.5165° N, 76.2150° E | 11.5 m | Primary departure hub for south-bound transit; terminal departure bay spawn location. |
| `DEST_VADAKKE_STAND` | Vadakke Stand | വടക്കേ ബസ് സ്റ്റാൻഡ് | 10.5285° N, 76.2135° E | 13.0 m | Northern regional bus terminal connecting north Thrissur routes. |
| `DEST_SWARAJ_ROUND` | Swaraj Round (Thrissur Round) | സ്വരാജ് റൗണ്ട് | 10.5244° N, 76.2144° E | 12.0 m | Central circular municipal artery enclosing Thekkinkadu Maidan & Vadakkumnathan Temple. Anchor origin. |
| `DEST_PUTHANPALLI` | Basilica of Our Lady of Dolours | പുത്തൻപള്ളി | 10.5209° N, 76.2183° E | 12.0 m | Major Catholic basilica in Indo-Gothic style with iconic 260-foot (79.2 m) Bible Tower. |
| `DEST_PALIYEKKARA_TOLL` | Paliyekkara Toll Plaza (NH 544) | പാലിയേക്കര ടോൾ പ്ലാസ | 10.4428° N, 76.2600° E | 14.0 m | 4-lane national highway toll plaza with automated barrier and FASTag lanes. |
| `DEST_PEECHI_DAM` | Peechi Dam & Reservoir | പീച്ചി ഡാം | 10.5300° N, 76.3698° E | 75.0 m | Concrete gravity dam, scenic reservoir lake and Western Ghats wildlife sanctuary foothill. |
| `DEST_GURUVAYUR_TEMPLE` | Guruvayur Sri Krishna Temple | ഗുരുവായൂർ ശ്രീകൃഷ്ണ ക്ഷേത്രം | 10.5945° N, 76.0394° E | 8.0 m | Famous Hindu pilgrimage temple town with East Nada pedestrian approach street. |
| `DEST_CHAVAKKAD_BEACH` | Chavakkad Beach | ചാവക്കാട് ബീച്ച് | 10.5720° N, 76.0080° E | 2.0 m | Coastal beach destination on the Arabian Sea with golden sands and coconut palms. |
| `DEST_TRIPRAYAR_TEMPLE` | Triprayar Sree Rama Temple & Beach | തൃപ്രയാർ ശ്രീരാമസ്വാമി ക്ഷേത്രം | 10.4141° N, 76.1155° E | 4.0 m | Ancient Sree Rama temple on the banks of Theevra river and nearby Triprayar coastal beach. |

---

## 3. 3D Vehicle Asset Register & CGTrader Royalty Free License Compliance

| Asset ID | Model Title | Creator / Author | Source URL | License | Permitted Rights & Restrictions | Integration Status |
| :--- | :--- | :--- | :--- | :--- | :--- | :--- |
| **VEH-HINO-RM2** | **Hino RM 2 Bus** (11.37m–12.0m Rear-Engine Intercity AC Luxury Coach) | **asrafullislamsiam** (CGTrader) | `https://www.cgtrader.com/free-3d-models/vehicle/bus/hino-rm-2-bus` | **CGTrader Royalty Free License (No AI)** | **Permitted:** Free integration into personal and commercial games, interactive 3D simulators, and visualizations (`HINO_RM2.blend`, `HINO_RM2.fbx`, and Android/Unity runtime 3D renderer).<br>**Prohibited:** Standalone redistribution, resale, or repackaging of the raw 3D model/textures on stock marketplaces; using the 3D geometry or textures for training generative AI models (**No AI** restriction).<br>**Technical Restoration:** Reconstructed missing panoramic front glass (`FRONT GLASS.png` / `front glass` mesh) and missing upload textures noted by the creator on CGTrader. | Active Primary Player Vehicle (`HinoBusFactory.cs` & `Thrissur3DRoadViewport.kt`) |

---

## 4. Strict Compliance & Software Attribution Guidelines
1. **CGTrader Hino RM 2 Bus Attribution & License Compliance:** The primary player vehicle (**Hino RM 2 Bus** by **asrafullislamsiam**, `https://www.cgtrader.com/free-3d-models/vehicle/bus/hino-rm-2-bus`) is used under the **CGTrader Royalty Free License (No AI)**. Creator attribution and license terms are displayed in the in-game Vehicle & Route Inspector modal and documented in source headers.
2. **No Proprietary BUSSID Assets:** Never extract, adapt, or copy 3D meshes, textures, sounds, or UI from *Bus Simulator Indonesia (BUSSID)* or any third-party simulator.
3. **Attribution Display:** In-game credits and HUD diagnostics acknowledge: *"Map data © OpenStreetMap contributors"* and *"Hino RM 2 Bus 3D Model: asrafullislamsiam (CGTrader Royalty Free License - No AI)"*.
4. **Traceability:** Every road segment retains its topological identifier and road classification for verification and automated scene validation.

## 5. Chalakudy–Angamaly–Munnar corridor

Acquired 2026-12-23. See [raw file URLs and SHA-256](../data/manifests/kerala/munnar_sources.json), [directional way register](reports/munnar/ways.json) and [source-to-playable profile](reports/munnar/profile.csv).

* Map data © OpenStreetMap contributors, [Open Database License 1.0](https://www.openstreetmap.org/copyright). The derived route database is provided under ODbL 1.0. Input is the Geofabrik India Southern Zone 261222 extract. The build reads ways, tagged points and restriction relations in the review window 76.34–77.10 E, 9.98–10.31 N. The review window is based on first way node. Absence of a restriction in the clip does not establish legal bus access.
* Terrain is produced using Copernicus WorldDEM-30 © DLR e.V. 2010-2014 and © Airbus Defence and Space GmbH 2014-2018 provided under COPERNICUS by the European Union and ESA; all rights reserved. [Product and licence](https://dataspace.copernicus.eu/explore-data/data-collections/copernicus-contributing-missions/collections-description/COP-DEM). Four GLO-30 COG tiles from [AWS Open Data](https://registry.opendata.aws/copernicus-dem/), 1 arcsecond, WGS84 longitude/latitude, EGM2008 orthometric metres. Terrain is a surface model including canopy. Elevations are sampled and smoothed, with a separate playable datum and relief scale. No field elevation survey.
* The [direction board reference list](reports/munnar/direction-references.csv) uses the same OpenStreetMap extract and license. Nodes identify places, not sign locations. English transliterations can vary between local signs, the game and the extract.
* The five supplied screenshots informed corridor selection and landscape intent only. No screenshot pixels or third-party basemap tiles are packaged. [Kerala Tourism](https://www.keralatourism.org/destination/cheeyappara-valara-waterfalls/118/) informed the distinction between the two waterfall settings. Cheeyappara node 2905873493 and Valara node 3870703093 control placement. Cascade geometry, inferred tea belts, canopy mix, supports, wall heights and water levels are visual proxies.
* Selected sites are the Angamaly NH 544 stand (way 264434969, node 7227156494) and Munnar Town Bus Stand (node 353409857). The town sites were confirmed by the requester. Entrances, bay assignments, plot boundaries, signage, building details, street offsets and circulation are gameplay adaptations. No private coach access or field-verified gate claim is made.
