# Kerala Roadside Coverage Audit — BEFORE vs AFTER

## BEFORE vs AFTER Executive Summary
| Metric | BEFORE Fix | AFTER Fix | Delta |
| --- | ---: | ---: | ---: |
| Roads Audited | 30 | 38 | 0 |
| Road Sides Audited | 60 | 76 | 0 |
| Audited Roadside Edge Length | 72993.3 m | 73380.1 m | 0.0 m |
| Total Blank Segments | 2170 | 0 | -2170 (-100.0%) |
| Total Blank Length | 15058.3 m (20.63%) | 0.0 m (0.00%) | -15058.3 m |
| Worst Edge Gap (> 0.5 m) | 91.95 m | 0.00 m | -91.95 m |
| 80 m Rays Leaking to Bare Ground / Sky | 3290 | 0 | -3290 |
| Total World Scenery Instances | 59907 | 68643 | +8736 |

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
| NH66 Triprayar-Kottapuram (2150m) | Driver | 21 / 24 | 53 / 175 | 48.7K / 155K | 67 | 0.38 ms | 7.2 ms | 60.0 |
| NH66 Triprayar-Kottapuram (2150m) | Chase | 21 / 24 | 48 / 175 | 46.8K / 155K | 58 | 0.36 ms | 6.9 ms | 60.0 |
| NH544 Paliyekkara-Chalakudy (1000m) | Driver | 24 / 24 | 146 / 175 | 116.5K / 155K | 607 | 2.11 ms | 13.3 ms | 60.0 |
| NH544 Paliyekkara-Chalakudy (1000m) | Chase | 24 / 24 | 138 / 175 | 104.6K / 155K | 569 | 1.59 ms | 12.6 ms | 60.0 |
| SH69 Muthuvara-Guruvayur (1910m) | Driver | 24 / 24 | 113 / 175 | 87.9K / 155K | 268 | 0.43 ms | 11.0 ms | 60.0 |
| SH69 Muthuvara-Guruvayur (1910m) | Chase | 24 / 24 | 109 / 175 | 78.7K / 155K | 261 | 0.41 ms | 10.4 ms | 60.0 |

# AFTER FIX — Full Detailed Audit

## Executive Summary
| Metric | Value |
| --- | ---: |
| Roads Audited | 38 |
| Road Sides Audited | 76 |
| Total Audited Edge Length | 73380.1 m |
| Total Blank Segments | 0 |
| Total Blank Length | 0.0 m |
| Blank Percentage | 0.00% |
| Worst Edge Gap (> 0.5 m) | 0.00 m |
| Total 80 m Rays Cast | 61155 |
| Rays Leaking to Bare Ground / Sky | 0 |

## Summary by Land-Use Type
| Land-Use Type | Blank Segments | Total Blank Length (m) |
| --- | ---: | ---: |
| TOWN_CORE | 0 | 0.0 |
| TOWN_EDGE | 0 | 0.0 |
| VILLAGE | 0 | 0.0 |
| RURAL_TREE_BELT | 0 | 0.0 |
| SPECIAL | 0 | 0.0 |
| SPECIAL_TERMINAL | 0 | 0.0 |

## Summary by Zone / Town
| Zone / Town | Blank Segments | Total Blank Length (m) |
| --- | ---: | ---: |

## Worst Blank Segments (Top 25)
| # | Road ID | Side | Start (m) | End (m) | Length (m) | Gap Width (m) | Zone / Town | Neighbour Land-Use | Reason |
| ---: | --- | --- | ---: | ---: | ---: | ---: | --- | --- | --- |

## All Blank Segments (0)
_None — 100% of audited roadsides are completely covered with zero gaps > 0.5 m and zero 80 m ray leaks._
