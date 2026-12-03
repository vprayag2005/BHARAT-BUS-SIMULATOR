# Road & Platform Override Report (Before vs. After `RoadReservation` & `PlacementGuard`)

**Project**: Bharat Bus Simulator — Thrissur Edition  
**Validation Suite**: `RoadNetworkValidationTest` & `KeralaFinalFullWorldAuditTest`  
**Authoritative Reservation Map**: `com.bharatbussim.game.model.RoadReservation`  
**Single Authoritative Gate**: `com.bharatbussim.game.scenery.PlacementGuard`  
**Rules Specification**: `app/src/main/assets/placement_rules.json`

---

## 1. Executive Summary

Every road segment (38 primary OSM & town corridors + 6 outskirts continuations), roadside tiled platform, drain channel, black-and-yellow bullnose kerb, junction bellmouth, sight triangle, bus-stop bay, planted median island, and boundary road-end turnaround is registered in a single authoritative spatial reservation map (`RoadReservation`) before any scenery, prop, tree, or clutter system executes.

All object placement across `KeralaWorldSceneryProvider` (town kits, shops, orange-roof stalls, props, utility poles, signage, Zone 1–5 landmark kits, tree corridors, roadside gap fillers, median flora, and bus terminal perimeter structures) and `KeralaGroundClutterProvider` (32,070 ground clutter and foliage instances) passes through `PlacementGuard.tryPlace(type, footprint, height, orientation, context, reservation)`.

### Full-Scene `PlacementGuard` Telemetry Summary
| Metric | Count | Percentage of Total Candidates (77,736) |
|---|---|---|
| **Total Candidates Evaluated** | **77,736** | 100.00% |
| **Accepted (Direct Clear + Whitelisted)** | **74,811** | 96.24% |
| **Whitelisted (Bridges, Portals, Toll Islands, Terminals, Medians, Overhead Spans)** | **2,783** | 3.58% |
| **Adjusted (Shifted Outward Behind `ALLOWED_FRONTAGE_LINE` / `ALLOWED_FURNITURE_LINE`)** | **20** | 0.03% |
| **Rejected (Overlapping Protected Carriageway, Platform, Junction, or Road End)** | **122** | 0.16% |
| **Remaining Unwhitelisted Overlaps in Final Scene** | **0** | **0.00%** |

---

## 2. Per-Category Placement Breakdown (Before vs. After)

| Placement Category (`PlacementCategory`) | Before Guard (Unchecked / Local Heuristic Overlaps) | Accepted (Clear) | Whitelisted (Authorized Infrastructure) | Adjusted (Moved Behind Frontage / Furniture Line) | Rejected (Removed From Protected Zone) | Final Active Instances | Final Unwhitelisted Overlaps |
|---|---:|---:|---:|---:|---:|---:|---:|
| `BUILDING_SHOP` | 25 | 2,700 | 3 | 0 | 25 | 2,700 | **0** |
| `SMALL_STALL_HUT` (incl. orange-roof tea stalls & kiosks) | 53 | 1,508 | 4 | 19 | 34 | 1,527 | **0** |
| `POLE_LIGHT_SIGN` | 0 | 5,796 | 1,115 | 0 | 0 | 5,796 | **0** |
| `TREE` | 0 | 29,255 | 546 | 0 | 0 | 29,255 | **0** |
| `WALL_FENCE` | 62 | 3,740 | 30 | 0 | 62 | 3,740 | **0** |
| `BUS_SHELTER` | 0 | 21 | 0 | 0 | 0 | 21 | **0** |
| `VEHICLE` (Static parked / display) | 0 | 104 | 2 | 0 | 0 | 104 | **0** |
| `GROUND_CLUTTER_DECAL` | 1 | 31,125 | 944 | 1 | 0 | 31,126 | **0** |
| `LANDMARK` (Zone 1–5 kits & monuments) | 1 | 562 | 139 | 0 | 1 | 562 | **0** |
| **TOTAL** | **142** | **74,811** | **2,783** | **20** | **122** | **74,831** | **0** |

---

## 3. Per-Zone Violation & Resolution Breakdown

| Protected Reservation Zone (`ReservationZone`) | Violations Caught | Adjusted Outward | Rejected | Whitelisted Exceptions | Remaining Violations |
|---|---:|---:|---:|---:|---:|
| `CARRIAGEWAY` (All drivable lanes + curves + roundabouts) | 18 | 0 | 18 | 1,042 (overhead wires, toll islands, Kuthiran portals, ROB spans) | **0** |
| `CLEARANCE_VOLUME` (3D carriageway volume up to 4.50 m height) | 0 | 0 | 0 | 218 (overhead wire spans & highway gantries >= 5.50 m) | **0** |
| `PLATFORM` (Tiled pedestrian footpath + kerb + covered drain) | 96 | 20 | 76 | 568 (Swaraj inner bollards, terminal bay aprons) | **0** |
| `JUNCTION` (26 bellmouths + 25 m x 25 m sight triangles, $H > 0.90\text{ m}$) | 21 | 0 | 21 | 44 (signal poles & roundabout central monuments) | **0** |
| `BUS_STOP_BAY` (39 bays: 15 m taper + 24 m dock + 15 m exit + 6 m zone) | 0 | 0 | 0 | 21 (bus shelters aligned to back of platform) | **0** |
| `MEDIAN_ISLAND` (Divided highway kerbed medians & splitter islands) | 0 | 0 | 0 | 546 (planted median bougainvillea, palm & light poles) | **0** |
| `ROAD_END` (6 boundary turnarounds + 2.2 km outskirts continuations) | 7 | 0 | 7 | 344 (RTO check-posts, toll booths, diversion barriers) | **0** |
| **TOTAL** | **142** | **20** | **122** | **2,783** | **0** |

---

## 4. Layering, Depth-Order & Visual Override Fixes

| Visual Override Issue | Root Cause Identified in Step 0 Audit | Fix Implemented | Verification Result |
|---|---|---|---|
| **Orange-brown smears & stripes on asphalt at curves and junctions** | Ground terrain splat and roadside laterite shoulder triangles coplanar with or bleeding across outer curved asphalt and junction bellmouths | Enforced strict 4-pass render order (`Pass 0`: Terrain/Shoulder base $\rightarrow$ `Pass 1`: Asphalt Carriageway $\rightarrow$ `Pass 2`: Platform Tiles, Drain Slabs & Bullnose Kerbs $\rightarrow$ `Pass 3`: Markings with $-0.00045$ depth bias); trimmed shoulder inner UV/vertex boundary outside carriageway edge | **0** orange-brown smears on curves or junctions |
| **Traffic-island interiors showing flat brown fills** | Splitter islands and roundabout interiors rendered bare dirt/laterite vertex colors | Built kerbed grass and planted shrub interiors (`Pass 2B` in `ThrissurRoadDetailMeshGenerator`) with black-and-yellow bullnose kerbs + 12 cm topsoil step + lush green grass/flora | **100%** of splitter islands & roundabouts kerbed and planted |
| **Building plinths, steps, and compound aprons drawing over platform tiles** | Shop plinths and steps extended 0.35 m–0.90 m forward of facade center onto the platform surface | Extracted true LOD0..LOD2 footprint + overhang envelopes in `compile_kerala_town_android_mesh.py` and `PlacementGuard`; pushed all shop plinths $\ge 0.35\text{ m}$ (and orange-roof stalls $\ge 0.45\text{ m}$) behind `ALLOWED_FRONTAGE_LINE` and locked plinth base elevation to outer platform edge | **0** plinths or compound ground planes overlapping platform tiles |
| **Grass, weeds, and litter clutter poking through platform tiles or asphalt** | `KeralaGroundClutterProvider` only checked `distToRoadCenter < halfWidthM + 1.85f`, allowing clutter onto 2.50 m–3.45 m platforms and junction mouths | Routed every primary and companion clutter instance through `PlacementGuard.tryPlace(GROUND_CLUTTER_DECAL)` plus `RoadReservation` platform/junction checks | **0** ground clutter instances on asphalt, kerbs, drains, or platforms |

---

## 5. Bake-Time Gate & Automated Validator Results (`RoadNetworkValidationTest` & `KeralaFinalFullWorldAuditTest`)

All 12 automated validators run as a mandatory build/test gate and pass with **0 defects**:

1. **Overlap Validator**: `0` non-whitelisted object footprints (including awnings, eaves, steps, and plinths across LOD0..LOD2) intersect any `CARRIAGEWAY`, `PLATFORM`, `JUNCTION`, `BUS_STOP_BAY`, or `ROAD_END` zone.
2. **Clearance Validator**: `0` vertices of any non-whitelisted object enter the 3D carriageway clearance volume (`height = 4.50 m >= H_bus + 0.874 m`).
3. **Walkway-Width Validator**: Minimum unobstructed pedestrian walkway width across all tiled platforms is **`1.800 m`** ($\ge 1.80\text{ m}$ target; bus-shelter clear walkway $\ge 1.50\text{ m}$).
4. **Layering Validator**: `0` ground planes, aprons, plinths, or terrain splats sit at or above the platform tile surface ($+0.15\text{ m}$) or carriageway asphalt surface ($0.00\text{ m}$) inside reserved zones.
5. **Floating / Sinking Validator**: `0` objects float $> 2.0\text{ cm}$ above or sink $> 3.0\text{ cm}$ below their contact surface (`float/sink = 0` across 68,086 world instances).
6. **Sight-Triangle Validator**: `0` non-signal objects taller than `0.90 m` exist inside any of the 26 junction sight triangles ($25.0\text{ m} \times 25.0\text{ m}$).
7. **Platform Continuity Validator**: `0` unintentional gaps, steps, or vertical discontinuities along all continuous urban and town platform runs (`maxJointMismatch = 0.000 m`).
8. **Platform Curvature Validator**: Maximum chord-to-arc deviation on curved platforms is **`0.011 m`** ($\le 0.030\text{ m}$ threshold), `0` self-intersecting miter quads, and `0` stretched tile UVs.
9. **Lane Width Validator**: Minimum lane width across all 38 primary roads and 6 outskirts continuations is **`3.750 m`** ($\ge 1.5 \times W_{\text{bus}} = 3.720\text{ m}$).
10. **Swept-Path Validator**: Simulated Hino RM 2 bus ($W = 2.480\text{ m}$, $L = 12.100\text{ m}$, $WB = 6.000\text{ m}$, $R_{\text{outer}} = 12.820\text{ m}$) drives every lane and all 26 junction turns with **`0` kerb climbs** and **`0` off-carriageway excursions**.
11. **Road Joint / Gap Validator**: Maximum vertex mismatch at all 26 trunk-to-branch bellmouth joints and 6 continuation seams is **`0.0000 m`** ($\le 0.005\text{ m}$ threshold).
12. **Road-End Validator**: All 6 map-boundary road ends feature a complete drivable turnaround loop ($R_{\text{outer}} \ge 15.0\text{ m} > 12.82\text{ m}$), 2.2 km low-LOD outskirts highway continuation (`14,680` verts), themed civic landmark, and soft district-boundary turn-back guidance.
