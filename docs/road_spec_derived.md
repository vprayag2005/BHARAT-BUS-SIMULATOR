# Derived Road Specification (`road_spec_derived.md`)

All dimensions and road engineering rules below are derived directly from the Hino RM 2 bus model, collision data, vehicle kinematics, OpenStreetMap road metadata, and existing road/platform builders in the codebase, with Indian Roads Congress (IRC) standards used only for gap-fills.

---

## 1. Hino RM 2 Coach Dimensions & Kinematics (Derived from Codebase)

| Parameter | Symbol | Value | Codebase Source (File & Lines) | Notes |
| :--- | :---: | :---: | :--- | :--- |
| **Body Half-Width** | $W_{\text{half}}$ | $1.240\text{ m}$ | `HinoProceduralFallbackMeshBuilder.kt` line 260 (`val sideX = 1.24f`), `ThrissurCollisionSystem.kt` line 119 (`BUS_CIRCLE_RADIUS = 1.24f`) | Side body panels at $x = \pm 1.24\text{ m}$; fuel door wall `BUS_SIDE_WALL_X = 1.242f` (`ThrissurFuelStationSystem.kt` line 79) |
| **Bus Body Width** | $W_{\text{bus}}$ | $2.480\text{ m}$ | `HinoProceduralFallbackMeshBuilder.kt` lines 363–364 (`-1.24f + 2.48f * i / segs`), `ThrissurCollisionSystem.kt` line 119 (`2 * 1.24f`) | Full coach body width excluding mirrors |
| **Wing Mirror Tip Half-Width** | $W_{\text{mirror,half}}$ | $1.500\text{ m}$ | `HinoProceduralFallbackMeshBuilder.kt` line 528 (`1.40f..1.50f * s` at $y = 2.02\text{--}2.46\text{ m}$) | Elevated wing mirrors sit at $y \ge 2.02\text{ m}$ above ground |
| **AI Traffic Avoidance Half-Width** | $W_{\text{traffic,half}}$ | $1.380\text{ m}$ | `ThrissurTrafficSystem.kt` line 34 (`PLAYER_BUS_HALF_X = 1.38f`) | Includes lateral clearance envelope for AI traffic |
| **Front Bumper Tip (+Z)** | $z_{\text{front}}$ | $+5.840\text{ m}$ | `HinoProceduralFallbackMeshBuilder.kt` lines 365, 392 (`frontProfileZ(0f, 5.64f) = 5.78f`, chrome badge $z = 5.84\text{ m}$) | Front overhang past front axle ($z = +3.00\text{ m}$) is $L_{\text{front}} = 2.84\text{ m}$ |
| **Rear Bumper / Exhaust Tip (-Z)** | $z_{\text{rear}}$ | $-6.260\text{ m}$ | `HinoProceduralFallbackMeshBuilder.kt` lines 427, 470 (`rearProfileZ(0f, -6.16f) = -6.22f`, exhaust $z = -6.26\text{ m}$) | Rear overhang behind rear axle ($z = -2.80\text{ m}$) is $L_{\text{rear}} = 3.46\text{ m}$ |
| **Bus Total Length** | $L_{\text{bus}}$ | $12.100\text{ m}$ | `HinoProceduralFallbackMeshBuilder.kt` line 203 (`(p.z + 6.25f) / 12.10f`), `ThrissurTrafficSystem.kt` line 35 (`2 * 5.95f = 11.90m`) | Collision 3-sphere spine: `BUS_SPINE_OFFSETS_Z = [-4.20f, 0.0f, +4.20f]` with radius $1.24\text{ m}$ (`ThrissurCollisionSystem.kt` lines 119–120) |
| **Roof Crown Height** | $H_{\text{roof}}$ | $3.340\text{ m}$ | `HinoProceduralFallbackMeshBuilder.kt` line 226 (`roofY(0f) = 3.10f + 0.24f = 3.34f`) | Arched roof crown centerline |
| **Total Bus Height (with Rooftop AC)** | $H_{\text{bus}}$ | $3.626\text{ m}$ | `HinoProceduralFallbackMeshBuilder.kt` lines 491, 495 (`y = 3.62f`, condenser grille `y = 3.626f`) | Required vertical clearance $= H_{\text{bus}} + 0.874\text{ m margin} = 4.50\text{ m}$ (IRC-73 / IRC-86 minimum vertical clearance $4.5\text{--}5.5\text{ m}$) |
| **Front / Rear Axle Positions** | $z_{\text{FA}}, z_{\text{RA}}$ | $+3.00\text{ m}, -2.80\text{ m}$ | `HinoProceduralFallbackMeshBuilder.kt` lines 291, 590–595 | Geometric axle span $= 5.80\text{ m}$; kinematic effective wheelbase $L_{\text{wb}} = 5.15\text{ m}$ (`ThrissurSimViewModel.kt` line 801) |
| **Max Front Wheel Steering Angle** | $\delta_{\max}$ | $42.0^\circ$ ($0.733\text{ rad}$) | `ThrissurSimViewModel.kt` line 802 (`maxFrontWheelDeg = 22.0f + 20.0f * speedTaper` at low speed) | High-speed limit $= 22.0^\circ$ |
| **Minimum Centerline Turning Radius** | $R_{\min,\text{center}}$ | $5.720\text{ m}$ | Derived from `ThrissurSimViewModel.kt` lines 801–805: $R_{\min} = \frac{L_{\text{wb}}}{\tan(\delta_{\max})} = \frac{5.15}{\tan(42^\circ)} = 5.720\text{ m}$ | Rear axle center turning radius |
| **Minimum Inner Rear Wheel Turning Radius** | $R_{\min,\text{inner}}$ | $4.480\text{ m}$ | $R_{\min,\text{center}} - W_{\text{half}} = 5.720 - 1.240 = 4.480\text{ m}$ | Inner kerb return radius must be $\ge 4.50\text{ m}$ at tight gates and $\ge 8.0\text{--}12.0\text{ m}$ at arterial junctions |
| **Maximum Outer Front Bumper Swept Radius** | $R_{\max,\text{outer}}$ | $8.860\text{ m}$ | $\sqrt{(R_{\min,\text{center}} + W_{\text{half}})^2 + (L_{\text{wb}} + L_{\text{front}})^2} = \sqrt{6.96^2 + 5.48^2} = 8.860\text{ m}$ | Swept-path outer envelope width on a $90^\circ$ turn $= R_{\max,\text{outer}} - R_{\min,\text{inner}} = 4.38\text{ m}$ |
| **Off-Tracking Curve Extra Widening** | $W_{\text{extra}}(R)$ | $\frac{L_{\text{wb}}^2}{2 R}$ | `ThrissurRoadModels.kt` lines 2781–2835 (`computeBaseFrames` IRC horizontal curve extra widening) | IRC-73 mechanical off-tracking $\frac{n \cdot L_{\text{wb}}^2}{2R}$; up to $+0.90\text{ m}$ on Class A highways and $+1.6\text{--}3.4\text{ m}$ on tight urban/ghat curves |

---

## 2. Bus-Based Minimum Lane Width Rule ($\ge 1.5 \times W_{\text{bus}}$)

From the requirement:
$$\text{Minimum Lane Width } W_{\text{lane},\min} = 1.5 \times W_{\text{bus}} = 1.5 \times 2.480\text{ m} = 3.720\text{ m}$$

To ensure comfortable driving with safety margin across all road types (including mirror clearance), we adopt:
- **Standard Minimum Lane Width**: $3.75\text{ m}$ ($\ge 1.512 \times W_{\text{bus}}$)
- **Expressway / National Highway Lane Width (Type A)**: $3.75\text{ m}$ per lane ($3 \text{ lanes/dir} \times 3.75\text{ m} = 11.25\text{ m}$ carriageway per direction)
- **4-Lane Divided Arterial Lane Width (Type B)**: $3.75\text{ m}$ per lane ($2 \text{ lanes/dir} \times 3.75\text{ m} = 7.50\text{ m}$ carriageway per direction)
- **4-Lane Undivided Ring / Busy Town Road (Swaraj Round, Sakthan–Swaraj)**: $3.80\text{ m}$ per lane ($4 \times 3.80\text{ m} = 15.20\text{ m}$ carriageway + shoulders = $16.40\text{ m}$ total width)
- **2-Lane Two-Way Arterial / State Highway / Former Narrow Roads (Type C)**: $3.85\text{ m}\text{--}4.25\text{ m}$ per lane + $1.25\text{ m}\text{--}1.75\text{ m}$ paved shoulders per side (minimum total width $11.00\text{ m}\text{--}12.00\text{ m}$, guaranteeing $\ge 3.85\text{ m}$ clear lane per direction plus shoulders)
- **3-Lane One-Way Tunnel Bore (Kuthiran Left & Right Tubes, Type D)**: $3.75\text{ m}$ per lane ($3 \times 3.75\text{ m} = 11.25\text{ m}$ lane width inside the $12.00\text{ m}$ asphalt deck between raised tunnel walkways, giving $3.75\text{ m/lane} + 2 \times 0.375\text{ m}$ shy margins)
- **1-Way / 2-Way Terminal Access & Station Ramps**: Minimum $2 \text{ lanes} \times 3.75\text{ m} + 2 \times 1.25\text{ m} = 10.00\text{ m}$ along the ramp approach, with gate mouths widened from $9.0\text{ m}$ ($4.5\text{ m}$ half-width) to $9.60\text{ m}$ ($4.80\text{ m}$ half-width, providing $2 \times 3.80\text{ m}$ lanes $+ 2 \times 1.00\text{ m}$ shy shoulders while staying strictly inside the $12.0\text{ m}$ terminal gate arch pillars)
- **Parallel Highway Service Roads**: Single-direction 1-lane + breakdown bay or 2-lane service road widened to $7.60\text{ m}$ ($2 \times 3.80\text{ m}$ lanes, up from $5.65\text{ m}$ in `KeralaMedianAndServiceBuilder.kt` line 32).

---

## 3. Standard Cross-Section Specifications by Road Class

| Road Class | Description | Lanes | Lane Width (m) | Outer Shoulder (m) | Inner Shoulder (m) | Median Width (m) | Total Base Width (m) | Source / Standard |
| :---: | :--- | :---: | :---: | :---: | :---: | :---: | :---: | :--- |
| **A** | 6-Lane Divided National Highway (NH 544, NH 66) | 6 (3+3) | $3.75$ | $1.50$ | $0.55$ | $1.60\text{--}3.40$ ($2.30$ default) | $28.90$ (halfW $14.45$) | `road_types.json` Class A upgraded from $3.55\text{ m}$ to $3.75\text{ m/lane}$; IRC:SP:87-2019 |
| **B** | 4-Lane Divided Urban Arterial (Swaraj–Mannuthy, Punkunnam–Patturaikkal) | 4 (2+2) | $3.75$ | $1.25$ | $0.35$ | $1.50$ ($1.20\text{--}2.00$) | $19.70$ (halfW $9.85$) | `road_types.json` Class B upgraded from $3.50\text{ m}$ to $3.75\text{ m/lane}$; IRC:86-2018 |
| **C-4U** | 4-Lane Undivided Ring / Arterial (Swaraj Round, Sakthan–Swaraj) | 4 | $3.80$ | $0.60$ | — | $0.00$ | $16.40$ (halfW $8.20$) | `ThrissurRoadModels.kt` upgraded from $15.0\text{ m}$ ($3.75\text{ m}$ w/ 0 shoulder) to $16.40\text{ m}$ |
| **C** | 2-Lane Two-Way State Highway / District / Town Road | 2 (1+1) | $4.25$ | $1.75$ | — | $0.00$ | $12.00$ (halfW $6.00$) | `road_types.json` Class C ($3.85\text{--}4.25\text{ m}$ lane $\ge 1.54 \times W_{\text{bus}}$) |
| **D-Tunnel** | 3-Lane One-Way Kuthiran Tunnel Bore | 3 | $3.75$ | $0.375$ | $0.375$ | $0.00$ | $12.00$ (halfW $6.00$) | `Zone2Nh544KuthiranRenderer.kt` line 54 (`KUTHIRAN_ASPHALT_HALF_W = 6.00f`) |
| **D-Access** | Terminal / Railway Station Access & Exit Roads | 2 | $3.85$ | $1.40$ | — | $0.00$ | $10.50\text{--}11.00$ (gate mouth $9.60$) | `ThrissurRoadModels.kt` upgraded from $9.6\text{--}10.0\text{ m}$ to $10.5\text{--}11.0\text{ m}$ |
| **Service** | Parallel Urban Highway Service Road | 2 | $3.80$ | $0.25$ | — | $1.75$ separator | $7.60$ | `KeralaMedianAndServiceBuilder.kt` upgraded from $5.65\text{ m}$ to $7.60\text{ m}$ |

---

## 4. Kerb, Storm Drain, Platform & Protected Clearance Envelope (Derived from Codebase + IRC:103-2012)

| Element | Dimension | Value | Codebase Source (File & Lines) |
| :--- | :---: | :---: | :--- |
| **Road Crown / Cross-Fall Camber** | $\Delta y_{\text{crown}}$ | $+0.032\text{ m}$ (undivided), $+0.025\text{ m}$ (divided) | `KeralaRoadMeshBuilder.kt` line 183 (`crownDrop = if (road.divided) 0.025f else 0.032f`, ~2.2% IRC drainage cross-fall) |
| **Base Road Surface Datum** | $y_{\text{road}}$ | $+0.060\text{ m}$ | `KeralaGroundHeightSampler.kt` line 32 (`ROAD_SURFACE_BASE_Y = 0.06f`) |
| **Base Terrain Datum** | $y_{\text{terrain}}$ | $-0.120\text{ m}$ | `KeralaGroundHeightSampler.kt` line 29 (`TERRAIN_BASE_Y = -0.12f`) |
| **Kerb Height (Standard / Dropped)** | $H_{\text{kerb}}$ | $0.160\text{ m}$ standard, $0.025\text{ m}$ dropped ramp | `KeralaRoadMeshBuilder.kt` line 676 (`curbTopY0 = y0 + 0.16f`); IRC:103-2012 max $150\text{--}160\text{ mm}$ kerb, $25\text{ mm}$ flush/dropped kerb at crossings & driveways |
| **Kerb Width & Paint Block Length** | $W_{\text{kerb}}, L_{\text{block}}$ | $0.240\text{ m}$ width, $1.00\text{ m}$ black/yellow block | `KeralaRoadMeshBuilder.kt` lines 675, 697 (`curbOut = edgeOff + 0.24f`, alternating black & yellow paint blocks) |
| **Storm Drain Channel Width** | $W_{\text{drain}}$ | $0.620\text{ m}$ ($+0.24\text{ m} \dots +0.86\text{ m}$ outside edge) | `KeralaRoadMeshBuilder.kt` line 732 (`drainOut = curbOut + 0.62f`) with covered concrete slabs & cast-iron grates |
| **Tiled Footpath / Platform Width** | $W_{\text{platform}}$ | $2.100\text{ m}$ standard, $3.300\text{ m}$ at bus stops | `KeralaRoadMeshBuilder.kt` line 733 (`walkOut = drainOut + 2.05f`, upgraded to $2.10\text{ m}$ continuous tiled platform, widening to $3.30\text{ m}$ at bus stops; IRC:103-2012 min $1.8\text{--}2.0\text{ m}$ clear footpath) |
| **Outer Grounding Skirt** | $W_{\text{skirt}}$ | $0.900\text{ m}$ | `KeralaRoadMeshBuilder.kt` line 778 (`skirtOut = walkOut + 0.90f` descending to $y_{\text{terrain}} - 0.16\text{ m}$) |
| **Protected Roadside Half-Width** | $W_{\text{prot}}$ | $\text{halfWidthM} + 3.95\text{ m}$ (urban platform), $+\text{serviceRoad} + 2.60\text{ m}$ (service road), $+3.55\text{ m}$ (rural shoulder + drain) | Enforced across `ThrissurRoadModels.kt`, `KeralaTreeCorridorProvider.kt`, `KeralaScenerySeededPlacer.kt`, and `KeralaRoadsideGapFiller.kt` so zero shops, orange-roof huts, stalls, signboards, poles, or trees ever intrude onto platforms, kerbs, or carriageways |
| **Vertical Clearance Envelope** | $H_{\text{clear}}$ | $4.500\text{ m}$ ($H_{\text{bus}} = 3.626\text{ m} + 0.874\text{ m}$) | No awning, shop roof, signboard, cantilever, or tree branch may overhang the carriageway or kerb within $y \in [0, 4.50\text{ m}]$ |
