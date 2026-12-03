# Kerala Roadside Coverage Audit — BEFORE vs AFTER

## BEFORE vs AFTER Executive Summary
| Metric | BEFORE Fix | AFTER Fix | Delta |
| --- | ---: | ---: | ---: |
| Roads Audited | 30 | 38 | 0 |
| Road Sides Audited | 60 | 76 | 0 |
| Audited Roadside Edge Length | 72993.3 m | 73353.9 m | 0.0 m |
| Total Blank Segments | 2170 | 27 | -2143 (-100.0%) |
| Total Blank Length | 15058.3 m (20.63%) | 221.0 m (0.30%) | -14837.3 m |
| Worst Edge Gap (> 0.5 m) | 91.95 m | 10.13 m | -81.82 m |
| 80 m Rays Leaking to Bare Ground / Sky | 3290 | 40 | -3250 |
| Total World Scenery Instances | 59907 | 68472 | +8565 |

## Worst 5 Blank Segments — BEFORE vs AFTER
| Rank | Road ID | Side | Range (m) | BEFORE Length / Gap | Zone / Town | AFTER Status |
| ---: | --- | --- | --- | --- | --- | --- |
| 1 | ROAD_NH66_TRIPRAYAR_TO_KOTTAPURAM | L | 2108..2222 | 114.4 m (gap 91.95 m) | Zone 4 Kole / West (COASTAL_BACKWATER) | CLOSED (0.0 m blank) |
| 2 | ROAD_NH66_TRIPRAYAR_TO_KOTTAPURAM | R | 2108..2222 | 114.4 m (gap 36.47 m) | Zone 4 Kole / West (COASTAL_BACKWATER) | CLOSED (0.0 m blank) |
| 3 | ROAD_NH544_PALIYEKKARA_TO_CHALAKUDY | L | 953..1043 | 90.0 m (gap 1.57 m) | Zone 3 NH 544 South (HIGHWAY_CORRIDOR) | CLOSED (0.0 m blank) |
| 4 | ROAD_NH66_TRIPRAYAR_TO_KOTTAPURAM | L | 1328..1413 | 85.0 m (gap 85.00 m) | Zone 4 Kole / West (COASTAL_BACKWATER) | CLOSED (0.0 m blank) |
| 5 | ROAD_SH69_THRISSUR_MUTHUVARA_GURUVAYUR | L | 1873..1948 | 75.0 m (gap 6.05 m) | Zone 4 Kole / West (HIGHWAY_CORRIDOR) | CLOSED (0.0 m blank) |

## Ultra Performance in 3 Densest Newly-Filled Areas (Render Scale >= 85%)
| Area | Camera | Active Chunks | Draw Calls | Triangles | Visible Inst | CPU Cull | Est GPU | Est FPS |
| --- | --- | ---: | ---: | ---: | ---: | ---: | ---: | ---: |
| NH66 Triprayar-Kottapuram (2150m) | Driver | 21 / 24 | 54 / 175 | 48.7K / 155K | 68 | 0.33 ms | 7.2 ms | 60.0 |
| NH66 Triprayar-Kottapuram (2150m) | Chase | 21 / 24 | 49 / 175 | 47.1K / 155K | 58 | 0.92 ms | 6.9 ms | 60.0 |
| NH544 Paliyekkara-Chalakudy (1000m) | Driver | 24 / 24 | 144 / 175 | 109.3K / 155K | 520 | 2.34 ms | 13.0 ms | 60.0 |
| NH544 Paliyekkara-Chalakudy (1000m) | Chase | 24 / 24 | 131 / 175 | 100.4K / 155K | 497 | 0.60 ms | 12.1 ms | 60.0 |
| SH69 Muthuvara-Guruvayur (1910m) | Driver | 24 / 24 | 115 / 175 | 83.9K / 155K | 217 | 0.40 ms | 10.9 ms | 60.0 |
| SH69 Muthuvara-Guruvayur (1910m) | Chase | 24 / 24 | 113 / 175 | 79.1K / 155K | 220 | 0.30 ms | 10.6 ms | 60.0 |

# AFTER FIX — Full Detailed Audit

## Executive Summary
| Metric | Value |
| --- | ---: |
| Roads Audited | 38 |
| Road Sides Audited | 76 |
| Total Audited Edge Length | 73353.9 m |
| Total Blank Segments | 27 |
| Total Blank Length | 221.0 m |
| Blank Percentage | 0.30% |
| Worst Edge Gap (> 0.5 m) | 10.13 m |
| Total 80 m Rays Cast | 61795 |
| Rays Leaking to Bare Ground / Sky | 40 |

## Summary by Land-Use Type
| Land-Use Type | Blank Segments | Total Blank Length (m) |
| --- | ---: | ---: |
| TOWN_CORE | 27 | 221.0 |
| TOWN_EDGE | 0 | 0.0 |
| VILLAGE | 0 | 0.0 |
| RURAL_TREE_BELT | 0 | 0.0 |
| SPECIAL | 0 | 0.0 |
| SPECIAL_TERMINAL | 0 | 0.0 |

## Summary by Zone / Town
| Zone / Town | Blank Segments | Total Blank Length (m) |
| --- | ---: | ---: |
| Swaraj Round | 10 | 98.0 |
| Sakthan & Vadakke Stand | 12 | 56.0 |
| Chavakkad | 3 | 34.0 |
| Chalakudy | 2 | 33.0 |

## Worst Blank Segments (Top 25)
| # | Road ID | Side | Start (m) | End (m) | Length (m) | Gap Width (m) | Zone / Town | Neighbour Land-Use | Reason |
| ---: | --- | --- | ---: | ---: | ---: | ---: | --- | --- | --- |
| 1 | ROAD_RAILWAY_STATION_ACCESS | R | 56.0 | 92.0 | 36.0 | 36.00 | Swaraj Round | TOWN_CORE | COMBINED |
| 2 | ROAD_SAKTHAN_TO_OLLUR | R | 283.0 | 305.0 | 22.0 | 22.00 | Sakthan & Vadakke Stand | TOWN_CORE | COMBINED |
| 3 | ROAD_NH544_PALIYEKKARA_TO_CHALAKUDY | R | 4038.0 | 4057.0 | 19.0 | 19.00 | Chalakudy | TOWN_CORE | RAY_LEAK_TO_TERRAIN_OR_SKY |
| 4 | ROAD_KANJANI_TO_GURUVAYUR_CHAVAKKAD | L | 4383.0 | 4400.0 | 17.0 | 10.13 | Chavakkad | TOWN_CORE | COMBINED |
| 5 | ROAD_NH544_PALIYEKKARA_TO_CHALAKUDY | L | 4043.0 | 4057.0 | 14.0 | 14.00 | Chalakudy | TOWN_CORE | RAY_LEAK_TO_TERRAIN_OR_SKY |
| 6 | ROAD_KANJANI_TO_GURUVAYUR_CHAVAKKAD | L | 4418.0 | 4430.0 | 12.0 | 6.77 | Chavakkad | TOWN_CORE | COMBINED |
| 7 | ROAD_SWARAJ_ROUND | R | 148.0 | 158.0 | 10.0 | 10.00 | Swaraj Round | TOWN_CORE | RAY_LEAK_TO_TERRAIN_OR_SKY |
| 8 | ROAD_SWARAJ_TO_VADAKKE | R | 13.0 | 23.0 | 10.0 | 10.00 | Swaraj Round | TOWN_CORE | COMBINED |
| 9 | ROAD_RAILWAY_STATION_ACCESS | L | 28.0 | 38.0 | 10.0 | 10.00 | Swaraj Round | TOWN_CORE | RAY_LEAK_TO_TERRAIN_OR_SKY |
| 10 | ROAD_SWARAJ_ROUND | L | 221.0 | 230.0 | 9.0 | 9.00 | Swaraj Round | TOWN_CORE | COMBINED |
| 11 | ROAD_RAILWAY_STATION_ACCESS | L | 108.0 | 116.0 | 8.0 | 8.00 | Swaraj Round | TOWN_CORE | RAY_LEAK_TO_TERRAIN_OR_SKY |
| 12 | ROAD_SAKTHAN_TO_OLLUR | R | 273.0 | 280.0 | 7.0 | 7.00 | Sakthan & Vadakke Stand | TOWN_CORE | COMBINED |
| 13 | ROAD_SWARAJ_ROUND | L | 178.0 | 183.0 | 5.0 | 5.00 | Swaraj Round | TOWN_CORE | RAY_LEAK_TO_TERRAIN_OR_SKY |
| 14 | ROAD_SWARAJ_ROUND | R | 178.0 | 183.0 | 5.0 | 5.00 | Swaraj Round | TOWN_CORE | RAY_LEAK_TO_TERRAIN_OR_SKY |
| 15 | ROAD_SAKTHAN_TO_OLLUR | R | 253.0 | 258.0 | 5.0 | 5.00 | Sakthan & Vadakke Stand | TOWN_CORE | RAY_LEAK_TO_TERRAIN_OR_SKY |
| 16 | ROAD_SAKTHAN_TO_OLLUR | R | 308.0 | 313.0 | 5.0 | 5.00 | Sakthan & Vadakke Stand | TOWN_CORE | COMBINED |
| 17 | ROAD_KANJANI_TO_GURUVAYUR_CHAVAKKAD | R | 4413.0 | 4418.0 | 5.0 | 5.00 | Chavakkad | TOWN_CORE | RAY_LEAK_TO_TERRAIN_OR_SKY |
| 18 | ROAD_RAILWAY_STATION_ACCESS | R | 112.0 | 116.0 | 4.0 | 4.00 | Swaraj Round | TOWN_CORE | COMBINED |
| 19 | ROAD_THRISSUR_TO_SHORANUR | L | 279.0 | 283.0 | 4.0 | 1.52 | Sakthan & Vadakke Stand | TOWN_CORE / TOWN_EDGE | COMBINED |
| 20 | ROAD_THRISSUR_TO_SHORANUR | L | 265.0 | 268.0 | 3.0 | 0.50 | Sakthan & Vadakke Stand | TOWN_CORE | COMBINED |
| 21 | ROAD_THRISSUR_TO_SHORANUR | L | 272.0 | 275.0 | 3.0 | 0.58 | Sakthan & Vadakke Stand | TOWN_CORE | COMBINED |
| 22 | ROAD_THRISSUR_TO_SHORANUR | L | 269.0 | 271.0 | 2.0 | 0.57 | Sakthan & Vadakke Stand | TOWN_CORE | EDGE_GAP_GT_HALF_M |
| 23 | ROAD_THRISSUR_TO_SHORANUR | L | 276.0 | 278.0 | 2.0 | 0.57 | Sakthan & Vadakke Stand | TOWN_CORE / TOWN_EDGE | EDGE_GAP_GT_HALF_M |
| 24 | ROAD_RAILWAY_STATION_ACCESS | R | 29.0 | 30.0 | 1.0 | 1.00 | Swaraj Round | TOWN_CORE | NO_FRONT_15M_COVERAGE |
| 25 | ROAD_SAKTHAN_TO_OLLUR | R | 50.0 | 51.0 | 1.0 | 1.00 | Sakthan & Vadakke Stand | TOWN_CORE | NO_FRONT_15M_COVERAGE |

## All Blank Segments (27)
| Road ID | Side | Start (m) | End (m) | Length (m) | Gap Width (m) | Zone / Town | Neighbour Land-Use | Reason | Front15mFails | EdgeGapFails | RayLeaks |
| --- | --- | ---: | ---: | ---: | ---: | --- | --- | --- | ---: | ---: | ---: |
| ROAD_SWARAJ_ROUND | L | 178.0 | 183.0 | 5.0 | 5.00 | Swaraj Round | TOWN_CORE | RAY_LEAK_TO_TERRAIN_OR_SKY | 0 | 0 | 1 |
| ROAD_SWARAJ_ROUND | L | 221.0 | 230.0 | 9.0 | 9.00 | Swaraj Round | TOWN_CORE | COMBINED | 9 | 0 | 1 |
| ROAD_SWARAJ_ROUND | R | 148.0 | 158.0 | 10.0 | 10.00 | Swaraj Round | TOWN_CORE | RAY_LEAK_TO_TERRAIN_OR_SKY | 0 | 0 | 2 |
| ROAD_SWARAJ_ROUND | R | 178.0 | 183.0 | 5.0 | 5.00 | Swaraj Round | TOWN_CORE | RAY_LEAK_TO_TERRAIN_OR_SKY | 0 | 0 | 1 |
| ROAD_SWARAJ_TO_VADAKKE | R | 13.0 | 23.0 | 10.0 | 10.00 | Swaraj Round | TOWN_CORE | COMBINED | 8 | 0 | 2 |
| ROAD_RAILWAY_STATION_ACCESS | L | 28.0 | 38.0 | 10.0 | 10.00 | Swaraj Round | TOWN_CORE | RAY_LEAK_TO_TERRAIN_OR_SKY | 0 | 0 | 2 |
| ROAD_RAILWAY_STATION_ACCESS | L | 108.0 | 116.0 | 8.0 | 8.00 | Swaraj Round | TOWN_CORE | RAY_LEAK_TO_TERRAIN_OR_SKY | 0 | 0 | 3 |
| ROAD_RAILWAY_STATION_ACCESS | R | 29.0 | 30.0 | 1.0 | 1.00 | Swaraj Round | TOWN_CORE | NO_FRONT_15M_COVERAGE | 1 | 0 | 0 |
| ROAD_RAILWAY_STATION_ACCESS | R | 56.0 | 92.0 | 36.0 | 36.00 | Swaraj Round | TOWN_CORE | COMBINED | 36 | 0 | 6 |
| ROAD_RAILWAY_STATION_ACCESS | R | 112.0 | 116.0 | 4.0 | 4.00 | Swaraj Round | TOWN_CORE | COMBINED | 4 | 0 | 1 |
| ROAD_SAKTHAN_TO_OLLUR | R | 50.0 | 51.0 | 1.0 | 1.00 | Sakthan & Vadakke Stand | TOWN_CORE | NO_FRONT_15M_COVERAGE | 1 | 0 | 0 |
| ROAD_SAKTHAN_TO_OLLUR | R | 253.0 | 258.0 | 5.0 | 5.00 | Sakthan & Vadakke Stand | TOWN_CORE | RAY_LEAK_TO_TERRAIN_OR_SKY | 0 | 0 | 1 |
| ROAD_SAKTHAN_TO_OLLUR | R | 273.0 | 280.0 | 7.0 | 7.00 | Sakthan & Vadakke Stand | TOWN_CORE | COMBINED | 5 | 0 | 1 |
| ROAD_SAKTHAN_TO_OLLUR | R | 283.0 | 305.0 | 22.0 | 22.00 | Sakthan & Vadakke Stand | TOWN_CORE | COMBINED | 11 | 0 | 4 |
| ROAD_SAKTHAN_TO_OLLUR | R | 308.0 | 313.0 | 5.0 | 5.00 | Sakthan & Vadakke Stand | TOWN_CORE | COMBINED | 2 | 0 | 1 |
| ROAD_SAKTHAN_TO_OLLUR | R | 320.0 | 321.0 | 1.0 | 1.00 | Sakthan & Vadakke Stand | TOWN_CORE | NO_FRONT_15M_COVERAGE | 1 | 0 | 0 |
| ROAD_KANJANI_TO_GURUVAYUR_CHAVAKKAD | L | 4383.0 | 4400.0 | 17.0 | 10.13 | Chavakkad | TOWN_CORE | COMBINED | 11 | 12 | 4 |
| ROAD_KANJANI_TO_GURUVAYUR_CHAVAKKAD | L | 4418.0 | 4430.0 | 12.0 | 6.77 | Chavakkad | TOWN_CORE | COMBINED | 7 | 9 | 2 |
| ROAD_KANJANI_TO_GURUVAYUR_CHAVAKKAD | R | 4413.0 | 4418.0 | 5.0 | 5.00 | Chavakkad | TOWN_CORE | RAY_LEAK_TO_TERRAIN_OR_SKY | 0 | 0 | 1 |
| ROAD_THRISSUR_TO_SHORANUR | L | 259.0 | 260.0 | 1.0 | 1.00 | Sakthan & Vadakke Stand | TOWN_CORE | NO_FRONT_15M_COVERAGE | 1 | 0 | 0 |
| ROAD_THRISSUR_TO_SHORANUR | L | 265.0 | 268.0 | 3.0 | 0.50 | Sakthan & Vadakke Stand | TOWN_CORE | COMBINED | 1 | 3 | 0 |
| ROAD_THRISSUR_TO_SHORANUR | L | 269.0 | 271.0 | 2.0 | 0.57 | Sakthan & Vadakke Stand | TOWN_CORE | EDGE_GAP_GT_HALF_M | 0 | 2 | 0 |
| ROAD_THRISSUR_TO_SHORANUR | L | 272.0 | 275.0 | 3.0 | 0.58 | Sakthan & Vadakke Stand | TOWN_CORE | COMBINED | 1 | 3 | 0 |
| ROAD_THRISSUR_TO_SHORANUR | L | 276.0 | 278.0 | 2.0 | 0.57 | Sakthan & Vadakke Stand | TOWN_CORE / TOWN_EDGE | EDGE_GAP_GT_HALF_M | 0 | 2 | 0 |
| ROAD_THRISSUR_TO_SHORANUR | L | 279.0 | 283.0 | 4.0 | 1.52 | Sakthan & Vadakke Stand | TOWN_CORE / TOWN_EDGE | COMBINED | 2 | 4 | 0 |
| ROAD_NH544_PALIYEKKARA_TO_CHALAKUDY | L | 4043.0 | 4057.0 | 14.0 | 14.00 | Chalakudy | TOWN_CORE | RAY_LEAK_TO_TERRAIN_OR_SKY | 0 | 0 | 3 |
| ROAD_NH544_PALIYEKKARA_TO_CHALAKUDY | R | 4038.0 | 4057.0 | 19.0 | 19.00 | Chalakudy | TOWN_CORE | RAY_LEAK_TO_TERRAIN_OR_SKY | 0 | 0 | 4 |
