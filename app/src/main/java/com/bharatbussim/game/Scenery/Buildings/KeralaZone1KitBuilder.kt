package com.bharatbussim.game.scenery.buildings

import com.bharatbussim.game.model.CircleObstacleInput
import com.bharatbussim.game.model.ImpactMaterial
import com.bharatbussim.game.model.ObbObstacleInput
import com.bharatbussim.game.model.RoadJunctionBellmouth
import com.bharatbussim.game.model.ThrissurOsmRoad
import com.bharatbussim.game.scenery.KeralaGroundHeightSampler
import com.bharatbussim.game.scenery.SceneryAtlasGroup
import com.bharatbussim.game.scenery.SceneryInstance
import com.bharatbussim.game.scenery.SceneryMatFlags
import com.bharatbussim.game.scenery.SceneryMeshBuilder
import com.bharatbussim.game.scenery.SceneryModelAsset
import com.bharatbussim.game.scenery.props.KeralaPropsMeshGenerator
import com.bharatbussim.game.scenery.signs.KeralaScenerySignBaker
import com.bharatbussim.game.scenery.signs.SignAtlasLayers
import com.bharatbussim.game.scenery.trees.KeralaTreeMeshGenerator
import com.bharatbussim.game.ui.ShoranurRailwaySystem
import com.bharatbussim.game.ui.VADAKKE_BAY_1_CENTER_X
import com.bharatbussim.game.ui.VADAKKE_BAY_CENTER_Z
import com.bharatbussim.game.ui.VADAKKE_BAY_PITCH_X
import com.bharatbussim.game.ui.VADAKKE_BAY_TILT_RAD
import com.bharatbussim.game.ui.isPointClearOfAllRoads
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.sin

/**
 * Zone 1 Architectural Kit & Curated Landmark Placer for Thrissur City Core.
 *
 * Uses the OpenGL ES 3.0 PBR Scenery Pipeline (static chunk merging + GPU instancing + shadows)
 * with zero legacy primitives or placeholders:
 * 1. Swaraj Round & Thekkinkadu Maidan: SS/yellow bollards along inner & outer footpaths,
 *    laterite Chuttumathil parapet segments, 6 dressed laterite Aalthara tree platforms,
 *    banyan/peepal/rain-tree/teak/mahogany sacred groves, leaf litter, Nehru Park SE pavilion &
 *    benches, and dense outer Swaraj Round commercial hoardings.
 * 2. Vadakkumnathan Temple: 4 terracotta-gabled Gopurams with golden finials, continuous laterite
 *    Chuttumathil wall, Vilakkumadam lamp colonnade, golden-roofed circular Vatta Sreekovil,
 *    Koothambalam theatre, golden Kodimaram flagstaff, 7-tier Deepastambham, and Kulam lamps.
 * 3. Puthanpally Basilica: twin 44m ribbed Gothic bell towers, rose & arched stained-glass lancets,
 *    3-bay pointed-arch portico, royal-blue cross gable, tiled roofs, and 76m rear Bible Tower.
 * 4. Sakthan Thampuran Bus Stand: 180 x 120 m apron context, L-wings, 3-zone space-truss bay canopies
 *    at 5.45m+ clear height (Hino RM2 Bay 1..8 spawn completely unobstructed), blue corrugated sheds,
 *    red-brick Clock Tower, booths, and high-mast floodlights.
 * 5. Vadakke Bus Stand: U-shaped sandstone & terracotta terminal, 7 angled echelon bay islands,
 *    sweeping steel-truss butterfly canopy, NE Clock Tower, and twin South entry/exit portals.
 * 6. Thrissur Central Railway Station: cream-stucco colonial facade, porte-cochere, red-tile roofs,
 *    clock tower, Platforms 1 & 2, covered FOB, 25kV catenary masts, and WAP-7 + 4 ICF coaches.
 * 7. Manikandanal Junction: Milma kiosk, Thattukada, and Auto Stand (with parked autos) cleanly
 *    off-lane around the preserved Manikandanal traffic signal gantry.
 */
internal object KeralaZone1KitBuilder {

    // Model IDs (z1_* prefix automatically enables static chunk merging & shadow casting in KeralaSceneryGlSystem)
    const val MODEL_SWARAJ_BOLLARD = "z1_swaraj_bollard"
    const val MODEL_MAIDAN_CHUTTUMATHIL_ARC = "z1_maidan_chuttumathil_arc"
    const val MODEL_MAIDAN_AALTHARA = "z1_maidan_aalthara"
    const val MODEL_NEHRU_PARK_PAVILION = "z1_nehru_park_pavilion"
    const val MODEL_PARK_BENCH = "z1_park_bench"

    const val MODEL_TEMPLE_GOPURAM = "z1_temple_gopuram"
    const val MODEL_TEMPLE_CHUTTUMATHIL = "z1_temple_chuttumathil"
    const val MODEL_TEMPLE_VILAKKUMADAM = "z1_temple_vilakkumadam"
    const val MODEL_TEMPLE_VATTA_SREEKOVIL = "z1_temple_vatta_sreekovil"
    const val MODEL_TEMPLE_KOOTHAMBALAM = "z1_temple_koothambalam"
    const val MODEL_TEMPLE_KODIMARAM = "z1_temple_kodimaram"
    const val MODEL_TEMPLE_DEEPASTAMBHAM = "z1_temple_deepastambham"
    const val MODEL_KULAM_CORNER_LAMP = "z1_kulam_corner_lamp"

    const val MODEL_BASILICA_PUTHANPALLY = "z1_basilica_puthanpally"

    const val MODEL_SAKTHAN_CONCOURSE_L = "z1_sakthan_concourse_l"
    const val MODEL_SAKTHAN_TRUSS_CANOPY = "z1_sakthan_truss_canopy"
    const val MODEL_SAKTHAN_BAY_ISLAND = "z1_sakthan_bay_island"
    const val MODEL_SAKTHAN_BOOTH = "z1_sakthan_booth"
    const val MODEL_SAKTHAN_CLOCK_TOWER = "z1_sakthan_clock_tower"
    const val MODEL_SAKTHAN_FLOODLIGHT = "z1_sakthan_floodlight"

    const val MODEL_VADAKKE_TERMINAL_U = "z1_vadakke_terminal_u"
    const val MODEL_VADAKKE_BUTTERFLY_CANOPY = "z1_vadakke_butterfly_canopy"
    const val MODEL_VADAKKE_BAY_ISLAND = "z1_vadakke_bay_island"

    const val MODEL_RAIL_COLONIAL_STATION = "z1_rail_colonial_station"
    const val MODEL_RAIL_PLATFORMS = "z1_rail_platforms"
    const val MODEL_RAIL_FOB = "z1_rail_fob"
    const val MODEL_RAIL_OHE_GANTRY = "z1_rail_ohe_gantry"
    const val MODEL_RAIL_WAP7_LOCO = "z1_rail_wap7_loco"
    const val MODEL_RAIL_ICF_COACH = "z1_rail_icf_coach"

    const val MODEL_MANIKANDANAL_AUTO_STAND = "z1_manikandanal_auto_stand"

    fun buildAllZone1Models(): Map<String, SceneryModelAsset> {
        val out = LinkedHashMap<String, SceneryModelAsset>(32)
        out[MODEL_SWARAJ_BOLLARD] = buildSwarajBollard()
        out[MODEL_MAIDAN_CHUTTUMATHIL_ARC] = buildMaidanChuttumathilSegment()
        out[MODEL_MAIDAN_AALTHARA] = buildMaidanAalthara()
        out[MODEL_NEHRU_PARK_PAVILION] = buildNehruParkPavilion()
        out[MODEL_PARK_BENCH] = buildParkBench()

        out[MODEL_TEMPLE_GOPURAM] = buildTempleGopuram()
        out[MODEL_TEMPLE_CHUTTUMATHIL] = buildTempleChuttumathil()
        out[MODEL_TEMPLE_VILAKKUMADAM] = buildTempleVilakkumadam()
        out[MODEL_TEMPLE_VATTA_SREEKOVIL] = buildTempleVattaSreekovil()
        out[MODEL_TEMPLE_KOOTHAMBALAM] = buildTempleKoothambalam()
        out[MODEL_TEMPLE_KODIMARAM] = buildTempleKodimaram()
        out[MODEL_TEMPLE_DEEPASTAMBHAM] = buildTempleDeepastambham()
        out[MODEL_KULAM_CORNER_LAMP] = buildKulamCornerLamp()

        out[MODEL_BASILICA_PUTHANPALLY] = buildPuthanpallyBasilica()

        out[MODEL_SAKTHAN_CONCOURSE_L] = buildSakthanConcourseL()
        out[MODEL_SAKTHAN_TRUSS_CANOPY] = buildSakthanSpaceTrussCanopy()
        out[MODEL_SAKTHAN_BAY_ISLAND] = buildSakthanBayIsland()
        out[MODEL_SAKTHAN_BOOTH] = buildSakthanBooth()
        out[MODEL_SAKTHAN_CLOCK_TOWER] = buildSakthanClockTower()
        out[MODEL_SAKTHAN_FLOODLIGHT] = buildSakthanFloodlight()

        out[MODEL_VADAKKE_TERMINAL_U] = buildVadakkeTerminalU()
        out[MODEL_VADAKKE_BUTTERFLY_CANOPY] = buildVadakkeButterflyCanopy()
        out[MODEL_VADAKKE_BAY_ISLAND] = buildVadakkeBayIsland()

        out[MODEL_RAIL_COLONIAL_STATION] = buildRailColonialStation()
        out[MODEL_RAIL_PLATFORMS] = buildRailPlatforms()
        out[MODEL_RAIL_FOB] = buildRailFob()
        out[MODEL_RAIL_OHE_GANTRY] = buildRailOheGantry()
        out[MODEL_RAIL_WAP7_LOCO] = buildRailWap7Loco()
        out[MODEL_RAIL_ICF_COACH] = buildRailIcfCoach()

        out[MODEL_MANIKANDANAL_AUTO_STAND] = buildManikandanalAutoStand()
        return out
    }

    fun appendZone1Placements(
        roads: List<ThrissurOsmRoad>,
        bellmouths: List<RoadJunctionBellmouth>,
        instances: MutableList<SceneryInstance>,
        buildingObbs: MutableList<ObbObstacleInput>,
        circleObstacles: MutableList<CircleObstacleInput>,
        registerOcc: (cx: Float, cz: Float, radius: Float, isBuilding: Boolean) -> Unit = { _, _, _, _ -> }
    ) {
        if (roads.none { it.id == "ROAD_SWARAJ_ROUND" }) return
        placeSwarajRoundBollards(roads, bellmouths, instances)
        placeThekkinkaduMaidanAndVadakkumnathan(roads, instances, buildingObbs, circleObstacles, registerOcc)
        placePuthanpallyBasilica(instances, buildingObbs, registerOcc)
        // Sakthan Thampuran & Vadakke Bus Stands are now built to premium standard in BusTerminalsWorldProvider
        placeThrissurCentralRailwayStation(instances, buildingObbs, registerOcc)
        placeManikandanalJunction(instances, buildingObbs, registerOcc)
    }

    // =========================================================================
    // 1. SWARAJ ROUND & THEKKINKADU MAIDAN + VADAKKUMNATHAN TEMPLE
    // =========================================================================

    private fun placeSwarajRoundBollards(
        roads: List<ThrissurOsmRoad>,
        bellmouths: List<RoadJunctionBellmouth>,
        instances: MutableList<SceneryInstance>
    ) {
        val swarajBms = bellmouths.filter { it.trunkRoadId == "ROAD_SWARAJ_ROUND" || it.branchRoadId == "ROAD_SWARAJ_ROUND" }

        fun isClearOfMouths(px: Float, pz: Float, minDistM: Float): Boolean {
            for (i in 0 until swarajBms.size) {
                val bm = swarajBms[i]
                if (hypot(px - bm.centerPos.x, pz - bm.centerPos.z) < minDistM) return false
            }
            for (r in roads) {
                if (r.id == "ROAD_SWARAJ_ROUND") continue
                for (f in r.frames) {
                    if (hypot(px - f.pos.x, pz - f.pos.z) < f.halfWidthM + 3.2f) return false
                }
            }
            return true
        }

        val reservation = com.bharatbussim.game.model.RoadReservation.buildOrGet(roads)
        val cx = 3.1f
        val cz = 18.0f
        // Place stainless-steel reflective bollards every 5 deg strictly behind the outer rim of Swaraj Round's
        // inner & outer tiled footpaths so ZERO bollards ever stand on kerb/drain/walkway tiles.
        for (degStep in 0 until 72) {
            val ang = Math.toRadians((degStep * 5.0).toDouble()).toFloat()
            val ca = cos(ang)
            val sa = sin(ang)
            // Inner footpath rim: step inward until completely outside CARRIAGEWAY and PLATFORM
            var innerR = 54.0f
            while (innerR >= 46.5f) {
                val ix = cx + ca * innerR
                val iz = cz + sa * innerR
                val sdCw = reservation.signedDistance(ix, iz, com.bharatbussim.game.model.ReservationZone.CARRIAGEWAY)
                val sdPl = reservation.signedDistance(ix, iz, com.bharatbussim.game.model.ReservationZone.PLATFORM)
                if (isClearOfMouths(ix, iz, 13.5f) && sdCw >= 3.15f && sdPl >= 0.25f) {
                    val iy = KeralaGroundHeightSampler.samplePropBaseY(ix, iz)
                    instances.add(
                        SceneryInstance(
                            modelId = MODEL_SWARAJ_BOLLARD,
                            cx = ix, baseY = iy, cz = iz,
                            yawRad = atan2(-ca, sa), scale = 1.0f,
                            halfX = 0.22f, halfZ = 0.22f
                        )
                    )
                    break
                }
                innerR -= 0.5f
            }
            // Outer footpath rim: step outward until completely outside CARRIAGEWAY and PLATFORM
            var outerR = 76.5f
            while (outerR <= 83.5f) {
                val ox = cx + ca * outerR
                val oz = cz + sa * outerR
                val sdCw = reservation.signedDistance(ox, oz, com.bharatbussim.game.model.ReservationZone.CARRIAGEWAY)
                val sdPl = reservation.signedDistance(ox, oz, com.bharatbussim.game.model.ReservationZone.PLATFORM)
                val sdJunc = reservation.signedDistance(ox, oz, com.bharatbussim.game.model.ReservationZone.JUNCTION)
                if (isClearOfMouths(ox, oz, 14.5f) && sdCw >= 3.15f && sdPl >= 0.25f && sdJunc >= 0.0f) {
                    val oy = KeralaGroundHeightSampler.samplePropBaseY(ox, oz)
                    instances.add(
                        SceneryInstance(
                            modelId = MODEL_SWARAJ_BOLLARD,
                            cx = ox, baseY = oy, cz = oz,
                            yawRad = atan2(ca, -sa), scale = 1.0f,
                            halfX = 0.22f, halfZ = 0.22f
                        )
                    )
                    break
                }
                outerR += 0.5f
            }
        }

    }

    private fun placeThekkinkaduMaidanAndVadakkumnathan(
        roads: List<ThrissurOsmRoad>,
        instances: MutableList<SceneryInstance>,
        buildingObbs: MutableList<ObbObstacleInput>,
        circleObstacles: MutableList<CircleObstacleInput>,
        registerOcc: (Float, Float, Float, Boolean) -> Unit
    ) {
        val tcx = 3.1f
        val tcz = 18.0f
        val templeBaseY = 1.16f

        fun maidanGroundY(wx: Float, wz: Float): Float {
            val dist = hypot(wx - tcx, wz - tcz)
            if (dist >= 57.5f) return 0.36f
            val t = ((57.5f - dist) / (57.5f - 21.0f)).coerceIn(0f, 1f)
            return 0.38f + t * (1.15f - 0.38f)
        }

        // A. Low Laterite Chuttumathil Heritage Parapet Segments encircling Inner Maidan (strictly clear of inner footpath!)
        val maidanRes = com.bharatbussim.game.model.RoadReservation.buildOrGet(roads)
        for (seg in 0 until 32) {
            val angDeg = seg * 11.25f + 5.625f
            val mod90 = ((angDeg % 90f) + 90f) % 90f
            if (mod90 < 12f || mod90 > 78f) continue // Leave N, S, E, W Nadappatha entrances open
            val ang = Math.toRadians(angDeg.toDouble()).toFloat()
            val ca = cos(ang)
            val sa = sin(ang)
            val yaw = atan2(ca, -sa)
            var arcR = 52.5f
            while (arcR >= 44.5f) {
                val wx = tcx + ca * arcR
                val wz = tcz + sa * arcR
                val obb = com.bharatbussim.game.model.ReservationFootprintObb(wx, wz, 4.55f, 0.45f, yaw)
                val cwPen = maidanRes.polygonOverlap(obb, com.bharatbussim.game.model.ReservationZone.CARRIAGEWAY)
                val plPen = maidanRes.polygonOverlap(obb, com.bharatbussim.game.model.ReservationZone.PLATFORM)
                if (cwPen <= 0f && plPen <= 0f) {
                    instances.add(
                        SceneryInstance(
                            modelId = MODEL_MAIDAN_CHUTTUMATHIL_ARC,
                            cx = wx, baseY = maidanGroundY(wx, wz) - 0.04f, cz = wz,
                            yawRad = yaw, scale = 1.0f,
                            halfX = 4.6f, halfZ = 0.45f
                        )
                    )
                    break
                }
                arcR -= 0.6f
            }
        }

        // B. Vadakkumnathan Temple Monumental Complex at (3.1, 18.0)
        //    1) Circular golden-roofed Vatta Sreekovil
        instances.add(SceneryInstance(MODEL_TEMPLE_VATTA_SREEKOVIL, tcx, templeBaseY, tcz, 0f, 1.0f, halfX = 6.2f, halfZ = 6.2f))
        //    2) Laterite Chuttumathil enclosure wall (4 sides with Gopuram openings)
        instances.add(SceneryInstance(MODEL_TEMPLE_CHUTTUMATHIL, tcx, templeBaseY, tcz, 0f, 1.0f, halfX = 18.2f, halfZ = 18.2f))
        //    3) Inner Vilakkumadam lamp colonnade gallery
        instances.add(SceneryInstance(MODEL_TEMPLE_VILAKKUMADAM, tcx, templeBaseY, tcz, 0f, 1.0f, halfX = 14.2f, halfZ = 14.2f))
        //    4) 4 Cardinal Terracotta-Gabled Gopurams with Golden Finials (N, S, E, W)
        instances.add(SceneryInstance(MODEL_TEMPLE_GOPURAM, tcx, templeBaseY, tcz + 17.5f, PI.toFloat(), 1.0f, halfX = 4.6f, halfZ = 2.6f))
        instances.add(SceneryInstance(MODEL_TEMPLE_GOPURAM, tcx, templeBaseY, tcz - 17.5f, 0f, 1.0f, halfX = 4.6f, halfZ = 2.6f))
        instances.add(SceneryInstance(MODEL_TEMPLE_GOPURAM, tcx + 17.5f, templeBaseY, tcz, (PI * 0.5).toFloat(), 1.0f, halfX = 4.6f, halfZ = 2.6f))
        instances.add(SceneryInstance(MODEL_TEMPLE_GOPURAM, tcx - 17.5f, templeBaseY, tcz, (-PI * 0.5).toFloat(), 1.0f, halfX = 4.6f, halfZ = 2.6f))
        //    5) Koothambalam (NW quadrant), Golden Kodimaram (East axis), 7-tier Deepastambham (West & East Nada)
        instances.add(SceneryInstance(MODEL_TEMPLE_KOOTHAMBALAM, tcx - 8.6f, templeBaseY, tcz + 8.4f, 0f, 1.0f, halfX = 4.2f, halfZ = 3.2f))
        instances.add(SceneryInstance(MODEL_TEMPLE_KODIMARAM, tcx + 9.2f, templeBaseY, tcz, 0f, 1.0f, halfX = 1.4f, halfZ = 1.4f))
        instances.add(SceneryInstance(MODEL_TEMPLE_DEEPASTAMBHAM, tcx - 9.2f, templeBaseY, tcz, 0f, 1.0f, halfX = 1.1f, halfZ = 1.1f))
        instances.add(SceneryInstance(MODEL_TEMPLE_DEEPASTAMBHAM, tcx + 22.8f, templeBaseY - 0.14f, tcz, 0f, 1.0f, halfX = 1.1f, halfZ = 1.1f))
        //    Temple compound collision box (strictly inside Maidan)
        buildingObbs.add(ObbObstacleInput(tcx, tcz, 1f, 0f, 18.2f, 18.2f, ImpactMaterial.CONCRETE_BUILDING, "Vadakkumnathan Temple"))
        registerOcc(tcx, tcz, 55.0f, true)

        //    Bilingual Vadakkumnathan Temple Board near South/East Nada
        instances.add(
            SceneryInstance(
                modelId = KeralaScenerySignBaker.freestandingBoardModelId(SignAtlasLayers.Z1_SIGN_VADAKKUNNATHAN),
                cx = tcx + 6.5f, baseY = maidanGroundY(tcx + 6.5f, tcz - 24.5f), cz = tcz - 24.5f,
                yawRad = 0f, scale = 0.95f, halfX = 2.1f, halfZ = 0.35f
            )
        )

        // C. 4 Corner Brass/Laterite Lamps framing the animated Vadakkumnathan Kulam Pond (-32.2..-20.8, -17.2..-5.8)
        for ((lx, lz) in listOf(-33.1f to -18.1f, -19.9f to -18.1f, -33.1f to -4.9f, -19.9f to -4.9f)) {
            instances.add(SceneryInstance(MODEL_KULAM_CORNER_LAMP, lx, 0.78f, lz, 0f, 1.0f, halfX = 0.6f, halfZ = 0.6f))
        }

        // D. 6 Circular Laterite Aalthara Platforms + Ancient Banyans (with aerial roots!) & Peepals inside Maidan
        val aaltharaTrees = listOf(
            Triple(-16.5f, 44.5f, "banyan"),
            Triple(23.5f, 44.0f, "banyan"),
            Triple(36.0f, 26.5f, "peepal"),
            Triple(-26.5f, 27.5f, "banyan"),
            Triple(21.5f, -16.5f, "peepal"),
            Triple(-11.5f, -21.0f, "banyan")
        )
        for ((idx, spec) in aaltharaTrees.withIndex()) {
            val ax = spec.first
            val az = spec.second
            val species = spec.third
            val gy = maidanGroundY(ax, az) - 0.04f
            instances.add(SceneryInstance(MODEL_MAIDAN_AALTHARA, ax, gy, az, idx * 0.55f, 1.0f, halfX = 3.2f, halfZ = 3.2f))
            // Plant iconic colossal banyan / peepal atop the Aalthara!
            instances.add(
                SceneryInstance(
                    modelId = KeralaTreeMeshGenerator.treeModelId(species, 0),
                    cx = ax, baseY = gy + 0.85f, cz = az,
                    yawRad = idx * 1.1f, scale = if (species == "banyan") 1.18f else 1.10f,
                    tintR = 0.96f, tintG = 1.02f, tintB = 0.92f,
                    halfX = 8.5f, halfZ = 8.5f
                )
            )
            circleObstacles.add(CircleObstacleInput(ax, az, 3.05f, ImpactMaterial.CONCRETE_BUILDING, "Aalthara Platform"))
        }

        // E. Additional Rain Tree, Teak, Mahogany, Banyan & Peepal Canopy Groves + Leaf Litter across Thekkinkadu Maidan
        data class MaidanTreeSpec(val x: Float, val z: Float, val species: String, val scale: Float, val variant: Int)
        val groveTrees = listOf(
            MaidanTreeSpec(-33.5f, 36.5f, "rain_tree", 1.16f, 0),
            MaidanTreeSpec(-39.5f, 10.5f, "mahogany", 1.08f, 1),
            MaidanTreeSpec(-41.0f, 26.0f, "teak", 1.06f, 2),
            MaidanTreeSpec(-8.5f, 52.0f, "rain_tree", 1.12f, 1),
            MaidanTreeSpec(15.5f, 51.5f, "mahogany", 1.10f, 0),
            MaidanTreeSpec(35.0f, 41.0f, "teak", 1.08f, 3),
            MaidanTreeSpec(45.5f, 12.0f, "rain_tree", 1.14f, 2),
            MaidanTreeSpec(44.5f, 28.5f, "peepal", 1.05f, 1),
            MaidanTreeSpec(32.5f, -21.0f, "banyan", 1.12f, 2),
            MaidanTreeSpec(11.0f, -26.5f, "rain_tree", 1.10f, 3),
            MaidanTreeSpec(-4.5f, -27.5f, "mahogany", 1.06f, 2),
            MaidanTreeSpec(-32.0f, -19.5f, "teak", 1.04f, 0),
            MaidanTreeSpec(-23.5f, 54.0f, "peepal", 1.02f, 3),
            // Nehru Park SE flowering & shade avenue trees (SE quadrant: X = 26..48, Z = -14..12)
            MaidanTreeSpec(41.0f, -5.0f, "gulmohar", 1.02f, 0),
            MaidanTreeSpec(34.5f, -12.0f, "golden_shower", 0.98f, 1),
            MaidanTreeSpec(46.5f, -14.5f, "ashoka", 1.00f, 2),
            MaidanTreeSpec(28.5f, -6.5f, "rain_tree", 1.04f, 0)
        )
        for (t in groveTrees) {
            val sdCw = maidanRes.signedDistance(t.x, t.z, com.bharatbussim.game.model.ReservationZone.CARRIAGEWAY)
            val sdPl = maidanRes.signedDistance(t.x, t.z, com.bharatbussim.game.model.ReservationZone.PLATFORM)
            if (sdCw < 3.4f || sdPl < 0.55f) continue
            val gy = KeralaGroundHeightSampler.sampleTreeBaseY(t.x, t.z)
            instances.add(
                SceneryInstance(
                    modelId = KeralaTreeMeshGenerator.treeModelId(t.species, 0),
                    cx = t.x, baseY = gy, cz = t.z,
                    yawRad = (t.x * 0.37f + t.z * 0.21f), scale = t.scale,
                    tintR = 0.95f, tintG = 1.03f, tintB = 0.92f,
                    halfX = 7.2f, halfZ = 7.2f
                )
            )
            // Scatter leaf litter & laterite root rocks right beneath each Maidan tree (strictly clear of platform!)
            val lx = t.x + 1.4f; val lz = t.z - 1.1f
            if (maidanRes.signedDistance(lx, lz, com.bharatbussim.game.model.ReservationZone.PLATFORM) >= 0.45f) {
                instances.add(
                    SceneryInstance(
                        modelId = KeralaTreeMeshGenerator.MODEL_FALLEN_LEAVES,
                        cx = lx, baseY = KeralaGroundHeightSampler.samplePropBaseY(lx, lz), cz = lz,
                        yawRad = t.x * 0.5f, scale = 1.35f, halfX = 2.0f, halfZ = 2.0f
                    )
                )
            }
            if (t.variant % 2 == 0) {
                val fx = t.x - 1.5f; val fz = t.z + 1.3f
                if (maidanRes.signedDistance(fx, fz, com.bharatbussim.game.model.ReservationZone.PLATFORM) >= 0.45f) {
                    instances.add(
                        SceneryInstance(
                            modelId = KeralaTreeMeshGenerator.MODEL_FERN_CLUSTER,
                            cx = fx, baseY = KeralaGroundHeightSampler.samplePropBaseY(fx, fz), cz = fz,
                            yawRad = t.z * 0.4f, scale = 1.15f, halfX = 1.6f, halfZ = 1.6f
                        )
                    )
                }
            }
        }

        // F. Nehru Park (Southeast quadrant of Thekkinkadu Maidan: cx = 3.1 + 37*cos(-30deg) = 35.1, cz = 18.0 + 37*sin(-30deg) = -0.5)
        val npX = 35.5f
        val npZ = -1.5f
        val npY = maidanGroundY(npX, npZ)
        instances.add(SceneryInstance(MODEL_NEHRU_PARK_PAVILION, npX, npY, npZ, -0.5f, 1.0f, halfX = 3.2f, halfZ = 3.2f))
        // Park benches arranged around Nehru Park promenade
        val benches = listOf(
            Triple(31.0f, 3.5f, 2.3f),
            Triple(39.5f, 2.5f, -2.4f),
            Triple(31.5f, -6.5f, 0.7f),
            Triple(41.5f, -9.0f, -1.0f)
        )
        for ((bx, bz, byaw) in benches) {
            instances.add(SceneryInstance(MODEL_PARK_BENCH, bx, maidanGroundY(bx, bz), bz, byaw, 1.0f, halfX = 1.1f, halfZ = 0.5f))
        }
        instances.add(
            SceneryInstance(
                modelId = KeralaScenerySignBaker.freestandingBoardModelId(SignAtlasLayers.Z1_SIGN_NEHRU_PARK),
                cx = 44.5f, baseY = maidanGroundY(44.5f, -4.5f), cz = -4.5f,
                yawRad = -1.1f, scale = 0.88f, halfX = 1.9f, halfZ = 0.35f
            )
        )
    }

    // =========================================================================
    // 2. PUTHANPALLY BASILICA (X = 94..130, Z = -164..-102, facing North +Z)
    // =========================================================================

    private fun placePuthanpallyBasilica(
        instances: MutableList<SceneryInstance>,
        buildingObbs: MutableList<ObbObstacleInput>,
        registerOcc: (Float, Float, Float, Boolean) -> Unit
    ) {
        val cx = 112.0f
        val cz = -132.0f
        val baseY = KeralaGroundHeightSampler.sampleBuildingBaseY(cx, cz, 18.5f, 31.0f, PI.toFloat())
        // Built with -Z front facing North (+Z) using yaw = PI
        instances.add(
            SceneryInstance(
                modelId = MODEL_BASILICA_PUTHANPALLY,
                cx = cx, baseY = baseY, cz = cz,
                yawRad = PI.toFloat(), scale = 1.0f,
                halfX = 18.5f, halfZ = 31.0f
            )
        )
        buildingObbs.add(
            ObbObstacleInput(cx, cz, -1f, 0f, 18.0f, 29.0f, ImpactMaterial.CONCRETE_BUILDING, "Puthanpally Basilica")
        )
        registerOcc(cx, cz, 34.0f, true)
        instances.add(
            SceneryInstance(
                modelId = KeralaScenerySignBaker.freestandingBoardModelId(SignAtlasLayers.Z1_SIGN_PUTHANPALLY),
                cx = 101.0f, baseY = KeralaGroundHeightSampler.samplePropBaseY(101.0f, -92.5f), cz = -92.5f,
                yawRad = PI.toFloat(), scale = 1.05f, halfX = 2.2f, halfZ = 0.35f
            )
        )
        registerOcc(101.0f, -92.5f, 3.0f, false)
    }

    // =========================================================================
    // 3. SAKTHAN THAMPURAN BUS STAND (180x120m apron, 3-bay space-truss, clock tower)
    // =========================================================================

    private fun placeSakthanBusStand(
        instances: MutableList<SceneryInstance>,
        buildingObbs: MutableList<ObbObstacleInput>,
        circleObstacles: MutableList<CircleObstacleInput>,
        registerOcc: (Float, Float, Float, Boolean) -> Unit
    ) {
        val baseY = 0.06f
        // L-shaped Concourse (South Boarding Wing + East Commercial Wing + Entry/Exit Portals)
        instances.add(
            SceneryInstance(
                modelId = MODEL_SAKTHAN_CONCOURSE_L,
                cx = 6.0f, baseY = baseY, cz = -174.0f,
                yawRad = 0f, scale = 1.0f, halfX = 36.0f, halfZ = 35.0f
            )
        )
        // Colliders ONLY on the South Boarding Wing & East Commercial Wing walls — Bay 1..8 driving apron stays 100% open!
        buildingObbs.add(ObbObstacleInput(-2.6f, -201.4f, 1f, 0f, 22.6f, 6.2f, ImpactMaterial.CONCRETE_BUILDING, "Sakthan Boarding Concourse"))
        buildingObbs.add(ObbObstacleInput(36.5f, -175.8f, 1f, 0f, 4.4f, 32.0f, ImpactMaterial.CONCRETE_BUILDING, "Sakthan East Wing"))

        // 3 Space-Truss Bay Canopies spanning Bays 1-3, Bays 4-6, Bays 7-8 (Y = 5.45m+ clear height)
        for (canopyCx in floatArrayOf(-14.75f, 0.25f, 12.75f)) {
            instances.add(
                SceneryInstance(
                    modelId = MODEL_SAKTHAN_TRUSS_CANOPY,
                    cx = canopyCx, baseY = baseY, cz = -181.5f,
                    yawRad = 0f, scale = 1.0f, halfX = 7.6f, halfZ = 9.2f
                )
            )
        }

        // 9 Narrow Bay Divider Islands STRICTLY between Bays 1..8 (Bay centers at -19.75 + i*5.0, Z=-181.5)
        for (i in 0..8) {
            val ix = -22.25f + i * 5.0f
            instances.add(
                SceneryInstance(
                    modelId = MODEL_SAKTHAN_BAY_ISLAND,
                    cx = ix, baseY = baseY, cz = -181.5f,
                    yawRad = 0f, scale = 1.0f, halfX = 0.36f, halfZ = 7.8f
                )
            )
            buildingObbs.add(ObbObstacleInput(ix, -181.5f, 1f, 0f, 0.34f, 7.6f, ImpactMaterial.CONCRETE_BUILDING, "Sakthan Bay Divider"))
        }

        // Ticket & Enquiry Booths on South Concourse Platform & East Wing
        for ((bx, bz, byaw) in listOf(
            Triple(-16.0f, -196.2f, PI.toFloat()),
            Triple(-2.0f, -196.2f, PI.toFloat()),
            Triple(12.0f, -196.2f, PI.toFloat()),
            Triple(33.2f, -162.0f, (-PI * 0.5).toFloat())
        )) {
            instances.add(SceneryInstance(MODEL_SAKTHAN_BOOTH, bx, baseY + 0.26f, bz, byaw, 1.0f, halfX = 1.9f, halfZ = 1.4f))
        }

        // Signature Red-Brick Sakthan Clock Tower at NW apron corner (clear of North Entry X=0.6..13.8)
        instances.add(SceneryInstance(MODEL_SAKTHAN_CLOCK_TOWER, -27.2f, baseY, -146.5f, 0f, 1.0f, halfX = 2.6f, halfZ = 2.6f))
        buildingObbs.add(ObbObstacleInput(-27.2f, -146.5f, 1f, 0f, 2.3f, 2.3f, ImpactMaterial.CONCRETE_BUILDING, "Sakthan Clock Tower"))
        registerOcc(-27.2f, -146.5f, 4.5f, true)

        // 4 High-Mast Apron Floodlights (clear of roads and Puthanpally)
        for ((fx, fz) in listOf(-35.5f to -220.0f, 70.0f to -220.0f, 70.0f to -126.0f, -35.5f to -125.0f)) {
            instances.add(SceneryInstance(MODEL_SAKTHAN_FLOODLIGHT, fx, baseY, fz, 0f, 1.0f, halfX = 1.4f, halfZ = 1.4f))
            circleObstacles.add(CircleObstacleInput(fx, fz, 0.75f, ImpactMaterial.METAL_SIGN_POLE, "Sakthan Floodlight Mast"))
            registerOcc(fx, fz, 3.0f, false)
        }

        // Bilingual Rooftop & Entry Signage
        instances.add(
            SceneryInstance(
                modelId = KeralaScenerySignBaker.cinemaHoardingModelId(SignAtlasLayers.Z1_SIGN_SAKTHAN_MAIN),
                cx = -2.5f, baseY = baseY + 8.3f, cz = -194.8f,
                yawRad = PI.toFloat(), scale = 1.55f, halfX = 4.6f, halfZ = 0.4f
            )
        )
        instances.add(
            SceneryInstance(
                modelId = KeralaScenerySignBaker.cinemaHoardingModelId(SignAtlasLayers.Z1_SIGN_SAKTHAN_BAYS),
                cx = 0.25f, baseY = baseY + 7.95f, cz = -172.3f,
                yawRad = PI.toFloat(), scale = 1.15f, halfX = 3.5f, halfZ = 0.4f
            )
        )
    }

    // =========================================================================
    // 4. VADAKKE BUS STAND (U-shaped terminal, 8 echelon bays, butterfly canopy)
    // =========================================================================

    private fun placeVadakkeBusStand(
        instances: MutableList<SceneryInstance>,
        buildingObbs: MutableList<ObbObstacleInput>,
        registerOcc: (Float, Float, Float, Boolean) -> Unit
    ) {
        val baseY = 0.06f
        instances.add(SceneryInstance(MODEL_VADAKKE_TERMINAL_U, -35.5f, baseY, 225.5f, 0f, 1.0f, halfX = 30.0f, halfZ = 26.0f))
        instances.add(SceneryInstance(MODEL_VADAKKE_BUTTERFLY_CANOPY, -35.5f, baseY, VADAKKE_BAY_CENTER_Z, 0f, 1.0f, halfX = 24.0f, halfZ = 9.0f))
        registerOcc(-35.5f, 225.5f, 32.0f, true)

        // U-wing colliders (leaving West EXIT -53.5..-41.5 and East ENTRY -27.5..-15.5 completely clear!)
        buildingObbs.add(ObbObstacleInput(-61.8f, 220.4f, 1f, 0f, 2.8f, 20.0f, ImpactMaterial.CONCRETE_BUILDING, "Vadakke West Wing"))
        buildingObbs.add(ObbObstacleInput(-9.0f, 220.4f, 1f, 0f, 2.6f, 20.0f, ImpactMaterial.CONCRETE_BUILDING, "Vadakke East Wing"))
        buildingObbs.add(ObbObstacleInput(-35.5f, 245.5f, 1f, 0f, 29.0f, 5.0f, ImpactMaterial.CONCRETE_BUILDING, "Vadakke North Concourse"))

        // 7 Angled Echelon Sawtooth Divider Islands strictly between Bays 1..8
        // OBB/Scenery local +Z rotates to (-sinYaw, +cosYaw); yaw = -VADAKKE_BAY_TILT_RAD aligns
        // with (+sin 0.24, +cos 0.24), matching VadakkeTerminal3DModel stripes & Hino RM2 spawn (PI + 0.24 rad)!
        val cTilt = cos(-VADAKKE_BAY_TILT_RAD)
        val sTilt = sin(-VADAKKE_BAY_TILT_RAD)
        for (i in 0..6) {
            val ix = VADAKKE_BAY_1_CENTER_X + (i + 0.5f) * VADAKKE_BAY_PITCH_X
            instances.add(
                SceneryInstance(
                    modelId = MODEL_VADAKKE_BAY_ISLAND,
                    cx = ix, baseY = baseY, cz = VADAKKE_BAY_CENTER_Z,
                    yawRad = -VADAKKE_BAY_TILT_RAD, scale = 1.0f, halfX = 0.5f, halfZ = 6.8f
                )
            )
            buildingObbs.add(ObbObstacleInput(ix, VADAKKE_BAY_CENTER_Z, cTilt, sTilt, 0.42f, 6.2f, ImpactMaterial.CONCRETE_BUILDING, "Vadakke Bay Divider"))
        }

        // Bilingual Rooftop Sign facing South entrance courtyard
        instances.add(
            SceneryInstance(
                modelId = KeralaScenerySignBaker.cinemaHoardingModelId(SignAtlasLayers.Z1_SIGN_VADAKKE_STAND),
                cx = -35.5f, baseY = baseY + 7.55f, cz = 220.2f,
                yawRad = 0f, scale = 1.45f, halfX = 4.4f, halfZ = 0.4f
            )
        )
    }

    // =========================================================================
    // 5. THRISSUR CENTRAL RAILWAY STATION (Colonial Stucco, FOB, OHE, WAP-7 + ICF)
    // =========================================================================

    private fun placeThrissurCentralRailwayStation(
        instances: MutableList<SceneryInstance>,
        buildingObbs: MutableList<ObbObstacleInput>,
        registerOcc: (Float, Float, Float, Boolean) -> Unit
    ) {
        val baseY = 0.06f
        // Main Colonial Building footprint ends at world X=-77.3 (clear of forecourt access road at X=-71.5);
        // East forecourt compound wall at X=-64.0 has wide open drive-through portals at Entry (Z=-168) and Exit (Z=-108).
        instances.add(SceneryInstance(MODEL_RAIL_COLONIAL_STATION, -90.8f, baseY, -142.0f, 0f, 1.0f, halfX = 9.5f, halfZ = 52.0f))
        instances.add(SceneryInstance(MODEL_RAIL_PLATFORMS, -108.0f, baseY, -156.0f, 0f, 1.0f, halfX = 17.0f, halfZ = 64.0f))
        instances.add(SceneryInstance(MODEL_RAIL_FOB, -107.0f, baseY, -146.0f, 0f, 1.0f, halfX = 16.5f, halfZ = 3.0f))
        registerOcc(-96.0f, -150.0f, 45.0f, true)

        buildingObbs.add(ObbObstacleInput(-92.3f, -141.0f, 1f, 0f, 5.6f, 52.0f, ImpactMaterial.CONCRETE_BUILDING, "Thrissur Central Railway Station"))
        buildingObbs.add(ObbObstacleInput(-100.5f, -156.0f, 1f, 0f, 6.0f, 62.0f, ImpactMaterial.CONCRETE_BUILDING, "Thrissur Railway Platform 1"))

        // 25kV OHE Catenary Masts & Portals spanning the Southern Railway tracks
        for (oz in floatArrayOf(-216f, -186f, -156f, -126f, -100f)) {
            instances.add(SceneryInstance(MODEL_RAIL_OHE_GANTRY, -112.0f, baseY, oz, 0f, 1.0f, halfX = 18.0f, halfZ = 0.8f))
        }

        // WAP-7 Electric Locomotive + 4 ICF Blue/Cream Passenger Coaches on West Platform 1 Loop (X = -128.2)
        instances.add(SceneryInstance(MODEL_RAIL_WAP7_LOCO, -128.2f, baseY + 0.24f, -124.0f, 0f, 1.0f, halfX = 1.65f, halfZ = 10.5f))
        for (cIdx in 0 until 4) {
            val cz = -146.5f - cIdx * 22.2f
            instances.add(SceneryInstance(MODEL_RAIL_ICF_COACH, -128.2f, baseY + 0.24f, cz, 0f, 1.0f, halfX = 1.65f, halfZ = 10.8f))
        }

        // Bilingual Rooftop Sign & Mustard Platform Name Boards
        instances.add(
            SceneryInstance(
                modelId = KeralaScenerySignBaker.cinemaHoardingModelId(SignAtlasLayers.Z1_SIGN_THRISSUR_CENTRAL),
                cx = -82.0f, baseY = baseY + 9.2f, cz = -134.0f,
                yawRad = (PI * 0.5).toFloat(), scale = 1.50f, halfX = 4.6f, halfZ = 0.4f
            )
        )
        for (pz in floatArrayOf(-178f, -116f)) {
            instances.add(
                SceneryInstance(
                    modelId = KeralaScenerySignBaker.freestandingBoardModelId(SignAtlasLayers.Z1_SIGN_RAIL_PLATFORM),
                    cx = -103.5f, baseY = baseY + 0.90f, cz = pz,
                    yawRad = (-PI * 0.5).toFloat(), scale = 1.15f, halfX = 2.4f, halfZ = 0.35f
                )
            )
        }
    }

    // =========================================================================
    // 6. MANIKANDANAL JUNCTION (Milma Kiosk, Thattukada, Auto Stand off-lane)
    // =========================================================================

    private fun placeManikandanalJunction(
        instances: MutableList<SceneryInstance>,
        buildingObbs: MutableList<ObbObstacleInput>,
        registerOcc: (Float, Float, Float, Boolean) -> Unit
    ) {
        val eastY = KeralaGroundHeightSampler.sampleBuildingBaseY(37.0f, -62.0f, 2.9f, 2.3f, (-PI * 0.5).toFloat())
        val westY = KeralaGroundHeightSampler.sampleBuildingBaseY(5.0f, -71.5f, 4.2f, 1.8f, (PI * 0.5).toFloat())

        // Milma Booth on East paved apron (facing West toward M.O. Road, strictly behind tiled footpath)
        instances.add(
            SceneryInstance(
                modelId = KeralaBuildingMeshGenerator.MODEL_MILMA_BOOTH,
                cx = 36.4f, baseY = eastY, cz = -57.5f,
                yawRad = (-PI * 0.5).toFloat(), scale = 1.0f, halfX = 1.9f, halfZ = 1.8f
            )
        )
        instances.add(
            SceneryInstance(
                modelId = KeralaScenerySignBaker.shopFasciaModelId(SignAtlasLayers.SHOP_MILMA_BOOTH),
                cx = 34.32f, baseY = eastY + 2.05f, cz = -57.5f,
                yawRad = (-PI * 0.5).toFloat(), scale = 0.72f, halfX = 1.8f, halfZ = 0.25f
            )
        )
        buildingObbs.add(ObbObstacleInput(36.4f, -57.5f, 0f, -1f, 1.8f, 1.9f, ImpactMaterial.CONCRETE_BUILDING, "Milma Kiosk"))
        registerOcc(36.4f, -57.5f, 4.0f, true)

        // Thattukada Night Eatery Stall on East paved apron (facing West toward M.O. Road, strictly behind tiled footpath)
        instances.add(
            SceneryInstance(
                modelId = KeralaBuildingMeshGenerator.MODEL_THATTUKADA_STALL,
                cx = 37.85f, baseY = eastY, cz = -67.5f,
                yawRad = (-PI * 0.5).toFloat(), scale = 1.05f, halfX = 2.9f, halfZ = 2.3f
            )
        )
        instances.add(
            SceneryInstance(
                modelId = KeralaScenerySignBaker.shopFasciaModelId(SignAtlasLayers.Z1_SIGN_MANIKANDANAL_THATTUKADA),
                cx = 35.03f, baseY = eastY + 2.25f, cz = -67.5f,
                yawRad = (-PI * 0.5).toFloat(), scale = 0.85f, halfX = 2.2f, halfZ = 0.25f
            )
        )
        buildingObbs.add(ObbObstacleInput(37.85f, -67.5f, 0f, -1f, 2.3f, 2.9f, ImpactMaterial.CONCRETE_BUILDING, "Manikandanal Thattukada"))
        registerOcc(37.85f, -67.5f, 4.8f, true)

        // Auto-Rickshaw Stand + 3 Parked Autos on West off-lane paved apron (facing East toward M.O. Road)
        instances.add(
            SceneryInstance(
                modelId = MODEL_MANIKANDANAL_AUTO_STAND,
                cx = 4.6f, baseY = westY, cz = -71.2f,
                yawRad = (PI * 0.5).toFloat(), scale = 1.0f, halfX = 4.2f, halfZ = 1.8f
            )
        )
        instances.add(
            SceneryInstance(
                modelId = KeralaScenerySignBaker.shopFasciaModelId(SignAtlasLayers.Z1_SIGN_MANIKANDANAL_AUTO),
                cx = 6.52f, baseY = westY + 2.55f, cz = -71.2f,
                yawRad = (PI * 0.5).toFloat(), scale = 0.92f, halfX = 2.4f, halfZ = 0.25f
            )
        )
        for (az in floatArrayOf(-73.4f, -71.2f, -69.0f)) {
            instances.add(
                SceneryInstance(
                    modelId = KeralaPropsMeshGenerator.MODEL_PARKED_AUTO_RICKSHAW,
                    cx = 7.4f, baseY = westY, cz = az,
                    yawRad = (PI * 0.5).toFloat(), scale = 1.0f, halfX = 1.1f, halfZ = 1.5f
                )
            )
        }
        buildingObbs.add(ObbObstacleInput(4.6f, -71.2f, 0f, 1f, 1.8f, 4.2f, ImpactMaterial.CONCRETE_BUILDING, "Manikandanal Auto Stand"))
        registerOcc(5.5f, -71.2f, 6.2f, true)
    }

    // =========================================================================
    // 3D MESH BUILDERS (ALL MULTI-MATERIAL TEXTURED PBR + LODS)
    // =========================================================================

    private fun buildSwarajBollard(): SceneryModelAsset {
        val mb = SceneryMeshBuilder(64, 56)
        val bolMat = SceneryMatFlags.packMat(BuildingAtlasLayers.BOLLARD_SS_YELLOW_REFLECTIVE, SceneryMatFlags.GLOSSY_METAL)
        val baseMat = SceneryMatFlags.packMat(BuildingAtlasLayers.RAILWAY_OHE_GALVANISED_STEEL, SceneryMatFlags.GLOSSY_METAL)
        mb.addTexturedBox(-0.14f, -0.22f, -0.14f, 0.14f, 0.24f, 0.14f, baseMat)
        mb.addCurvedTube(
            floatArrayOf(0f, 0f, 0f),
            floatArrayOf(0.18f, 0.96f, 1.08f),
            floatArrayOf(0f, 0f, 0f),
            floatArrayOf(0.095f, 0.095f, 0.05f),
            sides = 8, packedMat = bolMat, capTop = true
        )
        val lod0 = mb.build()
        return SceneryModelAsset(MODEL_SWARAJ_BOLLARD, SceneryAtlasGroup.BUILDINGS_AND_PROPS, 0.16f, 0.16f, 1.10f, lod0, lod0, lod0, lod0MaxDist = 55f, lod1MaxDist = 110f, maxDrawDist = 160f)
    }

    private fun buildMaidanChuttumathilSegment(): SceneryModelAsset {
        val mb = SceneryMeshBuilder(96, 80)
        val latMat = SceneryMatFlags.packMat(BuildingAtlasLayers.LATERITE_CHUTTUMATHIL_WALL, SceneryMatFlags.ROUGH_RELIEF)
        val granMat = SceneryMatFlags.packMat(BuildingAtlasLayers.RAILWAY_PLATFORM_GRANITE_TACTILE, SceneryMatFlags.ROUGH_RELIEF)
        val tileMat = SceneryMatFlags.packMat(BuildingAtlasLayers.ROOF_MANGALORE_CLAY_TILE, SceneryMatFlags.ROUGH_RELIEF)
        mb.addTexturedBox(-4.4f, -0.35f, -0.34f, 4.4f, 0.35f, 0.34f, granMat, uScaleFront = 4f)
        mb.addTexturedBox(-4.35f, 0.35f, -0.26f, 4.35f, 1.38f, 0.26f, latMat, uScaleFront = 3.5f, vScaleFront = 1f)
        mb.addTexturedBox(-4.45f, 1.38f, -0.34f, 4.45f, 1.54f, 0.34f, tileMat, uScaleFront = 4f)
        for (px in floatArrayOf(-4.2f, 0f, 4.2f)) {
            mb.addTexturedBox(px - 0.24f, 0.35f, -0.32f, px + 0.24f, 1.66f, 0.32f, latMat)
        }
        val lod0 = mb.build()
        return SceneryModelAsset(MODEL_MAIDAN_CHUTTUMATHIL_ARC, SceneryAtlasGroup.BUILDINGS_AND_PROPS, 4.5f, 0.4f, 1.7f, lod0, lod0, lod0, lod0MaxDist = 90f, lod1MaxDist = 220f, maxDrawDist = 360f)
    }

    private fun buildMaidanAalthara(): SceneryModelAsset {
        val mb = SceneryMeshBuilder(160, 140)
        val latMat = SceneryMatFlags.packMat(BuildingAtlasLayers.LATERITE_CHUTTUMATHIL_WALL, SceneryMatFlags.ROUGH_RELIEF)
        val granMat = SceneryMatFlags.packMat(BuildingAtlasLayers.RAILWAY_PLATFORM_GRANITE_TACTILE, SceneryMatFlags.ROUGH_RELIEF)
        mb.addCurvedTube(
            floatArrayOf(0f, 0f), floatArrayOf(-0.35f, 0.80f), floatArrayOf(0f, 0f),
            floatArrayOf(3.05f, 2.95f), sides = 12, packedMat = latMat, uTile = 6f, capTop = true
        )
        mb.addCurvedTube(
            floatArrayOf(0f, 0f), floatArrayOf(0.80f, 0.94f), floatArrayOf(0f, 0f),
            floatArrayOf(3.16f, 3.14f), sides = 12, packedMat = granMat, uTile = 6f, capTop = true
        )
        val lod0 = mb.build()
        return SceneryModelAsset(MODEL_MAIDAN_AALTHARA, SceneryAtlasGroup.BUILDINGS_AND_PROPS, 3.2f, 3.2f, 1.0f, lod0, lod0, lod0, lod0MaxDist = 80f, lod1MaxDist = 200f, maxDrawDist = 340f)
    }

    private fun buildNehruParkPavilion(): SceneryModelAsset {
        val mb = SceneryMeshBuilder(180, 150)
        val granMat = SceneryMatFlags.packMat(BuildingAtlasLayers.RAILWAY_PLATFORM_GRANITE_TACTILE, SceneryMatFlags.ROUGH_RELIEF)
        val creamMat = SceneryMatFlags.packMat(BuildingAtlasLayers.WALL_CREAM_WEATHERED, SceneryMatFlags.ROUGH_RELIEF)
        val tileMat = SceneryMatFlags.packMat(BuildingAtlasLayers.ROOF_MANGALORE_CLAY_TILE, SceneryMatFlags.ROUGH_RELIEF)
        val lampMat = SceneryMatFlags.packMat(BuildingAtlasLayers.TEMPLE_GOLDEN_COPPER_KALASAM, SceneryMatFlags.EMISSIVE_SIGN)
        mb.addCurvedTube(floatArrayOf(0f, 0f), floatArrayOf(-0.35f, 0.48f), floatArrayOf(0f, 0f), floatArrayOf(3.1f, 3.0f), 8, granMat, uTile = 4f, capTop = true)
        for (i in 0 until 8) {
            val a = (i * PI / 4.0).toFloat()
            val px = cos(a) * 2.55f; val pz = sin(a) * 2.55f
            mb.addTexturedBox(px - 0.14f, 0.48f, pz - 0.14f, px + 0.14f, 3.25f, pz + 0.14f, creamMat)
        }
        addPyramidalRoof(mb, 0f, 3.20f, 0f, 3.35f, 3.35f, 1.95f, tileMat)
        mb.addEllipsoid(0f, 5.25f, 0f, 0.22f, 0.32f, 0.22f, lampMat)
        val lod0 = mb.build()
        return SceneryModelAsset(MODEL_NEHRU_PARK_PAVILION, SceneryAtlasGroup.BUILDINGS_AND_PROPS, 3.4f, 3.4f, 5.6f, lod0, lod0, lod0, lod0MaxDist = 90f, lod1MaxDist = 220f, maxDrawDist = 360f)
    }

    private fun buildParkBench(): SceneryModelAsset {
        val mb = SceneryMeshBuilder(48, 40)
        val woodMat = SceneryMatFlags.packMat(BuildingAtlasLayers.TIMBER_LOG_STACK, SceneryMatFlags.ROUGH_RELIEF)
        val ironMat = SceneryMatFlags.packMat(BuildingAtlasLayers.METAL_RUSTED_IRON_POLE, SceneryMatFlags.GLOSSY_METAL)
        mb.addTexturedBox(-0.88f, -0.16f, -0.26f, -0.76f, 0.44f, 0.26f, ironMat)
        mb.addTexturedBox(0.76f, -0.16f, -0.26f, 0.88f, 0.44f, 0.26f, ironMat)
        mb.addTexturedBox(-0.95f, 0.44f, -0.28f, 0.95f, 0.52f, 0.24f, woodMat)
        mb.addTexturedBox(-0.95f, 0.52f, 0.18f, 0.95f, 0.94f, 0.26f, woodMat)
        val lod0 = mb.build()
        return SceneryModelAsset(MODEL_PARK_BENCH, SceneryAtlasGroup.BUILDINGS_AND_PROPS, 1.0f, 0.35f, 1.0f, lod0, lod0, lod0, lod0MaxDist = 50f, lod1MaxDist = 110f, maxDrawDist = 160f)
    }

    private fun buildTempleGopuram(): SceneryModelAsset {
        val mb = SceneryMeshBuilder(260, 220)
        val latMat = SceneryMatFlags.packMat(BuildingAtlasLayers.LATERITE_CHUTTUMATHIL_WALL, SceneryMatFlags.ROUGH_RELIEF)
        val whiteMat = SceneryMatFlags.packMat(BuildingAtlasLayers.TEMPLE_WHITE_LATERITE_GOLD, SceneryMatFlags.ROUGH_RELIEF)
        val tileMat = SceneryMatFlags.packMat(BuildingAtlasLayers.ROOF_MANGALORE_CLAY_TILE, SceneryMatFlags.ROUGH_RELIEF)
        val goldMat = SceneryMatFlags.packMat(BuildingAtlasLayers.TEMPLE_GOLDEN_COPPER_KALASAM, SceneryMatFlags.GLOSSY_METAL)
        val teakMat = SceneryMatFlags.packMat(BuildingAtlasLayers.TIMBER_LOG_STACK, SceneryMatFlags.ROUGH_RELIEF)

        // Two flanking dressed-laterite entrance piers (4.0m central portal open)
        mb.addTexturedBox(-4.2f, -0.3f, -1.9f, -2.0f, 4.1f, 1.9f, latMat, uScaleFront = 2f)
        mb.addTexturedBox(2.0f, -0.3f, -1.9f, 4.2f, 4.1f, 1.9f, latMat, uScaleFront = 2f)
        // Carved teak portal lintel
        mb.addTexturedBox(-4.3f, 3.85f, -2.1f, 4.3f, 4.55f, 2.1f, teakMat, uScaleFront = 3f)
        // Tier 1 Terracotta Roof Skirt
        addGableRoof(mb, 0f, 4.45f, 0f, 5.1f, 2.75f, 1.85f, tileMat)
        // Tier 2 White Stucco Superstructure
        mb.addTexturedBox(-3.3f, 5.75f, -1.45f, 3.3f, 8.15f, 1.45f, whiteMat, uScaleFront = 2f)
        // Tier 2 Terracotta Roof
        addGableRoof(mb, 0f, 8.05f, 0f, 4.1f, 2.15f, 1.65f, tileMat)
        // Tier 3 Crown Sanctuary + Steep Kerala Mukhappu Gable
        mb.addTexturedBox(-2.2f, 9.25f, -1.0f, 2.2f, 10.75f, 1.0f, whiteMat)
        addGableRoof(mb, 0f, 10.65f, 0f, 2.9f, 1.55f, 1.75f, tileMat)
        // 3 Golden Copper Kalasam Finials along the ridge
        for (kx in floatArrayOf(-1.15f, 0f, 1.15f)) {
            mb.addCurvedTube(floatArrayOf(kx, kx), floatArrayOf(12.35f, 13.35f), floatArrayOf(0f, 0f), floatArrayOf(0.14f, 0.03f), 8, goldMat, capTop = true)
            mb.addEllipsoid(kx, 12.65f, 0f, 0.18f, 0.22f, 0.18f, goldMat)
        }
        val lod0 = mb.build()
        return SceneryModelAsset(MODEL_TEMPLE_GOPURAM, SceneryAtlasGroup.BUILDINGS_AND_PROPS, 5.2f, 2.9f, 13.5f, lod0, lod0, lod0, lod0MaxDist = 140f, lod1MaxDist = 340f, maxDrawDist = 620f)
    }

    private fun buildTempleChuttumathil(): SceneryModelAsset {
        val mb = SceneryMeshBuilder(260, 220)
        val latMat = SceneryMatFlags.packMat(BuildingAtlasLayers.LATERITE_CHUTTUMATHIL_WALL, SceneryMatFlags.ROUGH_RELIEF)
        val granMat = SceneryMatFlags.packMat(BuildingAtlasLayers.RAILWAY_PLATFORM_GRANITE_TACTILE, SceneryMatFlags.ROUGH_RELIEF)
        val tileMat = SceneryMatFlags.packMat(BuildingAtlasLayers.ROOF_MANGALORE_CLAY_TILE, SceneryMatFlags.ROUGH_RELIEF)
        val r = 17.5f
        val gap = 4.1f
        val h = 3.15f
        // 8 segments leaving 4 cardinal openings at ±gap
        val segs = listOf(
            floatArrayOf(-r, -r, -gap, -r + 0.85f), floatArrayOf(gap, -r, r, -r + 0.85f),
            floatArrayOf(-r, r - 0.85f, -gap, r), floatArrayOf(gap, r - 0.85f, r, r),
            floatArrayOf(-r, -r + 0.85f, -r + 0.85f, -gap), floatArrayOf(-r, gap, -r + 0.85f, r - 0.85f),
            floatArrayOf(r - 0.85f, -r + 0.85f, r, -gap), floatArrayOf(r - 0.85f, gap, r, r - 0.85f)
        )
        for (s in segs) {
            mb.addTexturedBox(s[0], -0.25f, s[1], s[2], 0.45f, s[3], granMat, uScaleFront = 3f)
            mb.addTexturedBox(s[0] + 0.04f, 0.45f, s[1] + 0.04f, s[2] - 0.04f, h, s[3] - 0.04f, latMat, uScaleFront = 4f, vScaleFront = 1.2f)
            mb.addTexturedBox(s[0] - 0.15f, h, s[1] - 0.15f, s[2] + 0.15f, h + 0.42f, s[3] + 0.15f, tileMat, uScaleFront = 4f)
        }
        val lod0 = mb.build()
        return SceneryModelAsset(MODEL_TEMPLE_CHUTTUMATHIL, SceneryAtlasGroup.BUILDINGS_AND_PROPS, 18.0f, 18.0f, 3.8f, lod0, lod0, lod0, lod0MaxDist = 140f, lod1MaxDist = 340f, maxDrawDist = 620f)
    }

    private fun buildTempleVilakkumadam(): SceneryModelAsset {
        val mb = SceneryMeshBuilder(240, 200)
        val lampMat = SceneryMatFlags.packMat(BuildingAtlasLayers.TEMPLE_GRANITE_VILAKKUMADAM, SceneryMatFlags.EMISSIVE_SIGN)
        val tileMat = SceneryMatFlags.packMat(BuildingAtlasLayers.ROOF_MANGALORE_CLAY_TILE, SceneryMatFlags.ROUGH_RELIEF)
        val granMat = SceneryMatFlags.packMat(BuildingAtlasLayers.RAILWAY_PLATFORM_GRANITE_TACTILE, SceneryMatFlags.ROUGH_RELIEF)
        val r = 13.6f
        val gap = 2.8f
        val segs = listOf(
            floatArrayOf(-r, -r, -gap, -r + 1.1f), floatArrayOf(gap, -r, r, -r + 1.1f),
            floatArrayOf(-r, r - 1.1f, -gap, r), floatArrayOf(gap, r - 1.1f, r, r),
            floatArrayOf(-r, -r + 1.1f, -r + 1.1f, -gap), floatArrayOf(-r, gap, -r + 1.1f, r - 1.1f),
            floatArrayOf(r - 1.1f, -r + 1.1f, r, -gap), floatArrayOf(r - 1.1f, gap, r, r - 1.1f)
        )
        for (s in segs) {
            mb.addTexturedBox(s[0], -0.28f, s[1], s[2], 0.4f, s[3], granMat, uScaleFront = 3f)
            mb.addTexturedBox(s[0] + 0.08f, 0.4f, s[1] + 0.08f, s[2] - 0.08f, 2.75f, s[3] - 0.08f, lampMat, uScaleFront = 4f, vScaleFront = 1.5f)
            mb.addTexturedBox(s[0] - 0.3f, 2.75f, s[1] - 0.3f, s[2] + 0.3f, 3.25f, s[3] + 0.3f, tileMat, uScaleFront = 4f)
        }
        val lod0 = mb.build()
        return SceneryModelAsset(MODEL_TEMPLE_VILAKKUMADAM, SceneryAtlasGroup.BUILDINGS_AND_PROPS, 14.0f, 14.0f, 3.5f, lod0, lod0, lod0, lod0MaxDist = 130f, lod1MaxDist = 320f, maxDrawDist = 560f)
    }

    private fun buildTempleVattaSreekovil(): SceneryModelAsset {
        val mb = SceneryMeshBuilder(260, 240)
        val granMat = SceneryMatFlags.packMat(BuildingAtlasLayers.RAILWAY_PLATFORM_GRANITE_TACTILE, SceneryMatFlags.ROUGH_RELIEF)
        val wallMat = SceneryMatFlags.packMat(BuildingAtlasLayers.TEMPLE_WHITE_LATERITE_GOLD, SceneryMatFlags.ROUGH_RELIEF)
        val copperMat = SceneryMatFlags.packMat(BuildingAtlasLayers.TEMPLE_COPPER_ROOF_SHIKHARA, SceneryMatFlags.GLOSSY_METAL)
        val goldMat = SceneryMatFlags.packMat(BuildingAtlasLayers.TEMPLE_GOLDEN_COPPER_KALASAM, SceneryMatFlags.GLOSSY_METAL)
        val teakMat = SceneryMatFlags.packMat(BuildingAtlasLayers.TIMBER_LOG_STACK, SceneryMatFlags.ROUGH_RELIEF)

        // Stepped Granite Adhishthanam Plinth
        mb.addCurvedTube(floatArrayOf(0f, 0f), floatArrayOf(-0.2f, 1.15f), floatArrayOf(0f, 0f), floatArrayOf(5.8f, 5.5f), 16, granMat, uTile = 6f, capTop = true)
        // Circular Sanctum Drum Wall + Teak Sopanam Portal
        mb.addCurvedTube(floatArrayOf(0f, 0f), floatArrayOf(1.15f, 4.95f), floatArrayOf(0f, 0f), floatArrayOf(4.95f, 4.95f), 16, wallMat, uTile = 6f, capTop = true)
        mb.addTexturedBox(-1.3f, 1.15f, -5.35f, 1.3f, 4.25f, -4.65f, teakMat)
        // Conical Ribbed Copper & Golden Shikhara Roof (lower eave -> upper cone -> golden spire!)
        mb.addCurvedTube(
            floatArrayOf(0f, 0f, 0f, 0f),
            floatArrayOf(4.80f, 7.60f, 10.60f, 12.10f),
            floatArrayOf(0f, 0f, 0f, 0f),
            floatArrayOf(6.15f, 3.65f, 1.15f, 0.25f),
            sides = 16, packedMat = copperMat, uTile = 8f, capTop = true
        )
        // Radiant Golden Stupika / Kalasam Finial
        mb.addCurvedTube(floatArrayOf(0f, 0f), floatArrayOf(12.05f, 14.30f), floatArrayOf(0f, 0f), floatArrayOf(0.42f, 0.05f), 10, goldMat, capTop = true)
        mb.addEllipsoid(0f, 12.65f, 0f, 0.55f, 0.45f, 0.55f, goldMat)
        val lod0 = mb.build()
        return SceneryModelAsset(MODEL_TEMPLE_VATTA_SREEKOVIL, SceneryAtlasGroup.BUILDINGS_AND_PROPS, 6.2f, 6.2f, 14.5f, lod0, lod0, lod0, lod0MaxDist = 140f, lod1MaxDist = 360f, maxDrawDist = 660f)
    }

    private fun buildTempleKoothambalam(): SceneryModelAsset {
        val mb = SceneryMeshBuilder(160, 140)
        val granMat = SceneryMatFlags.packMat(BuildingAtlasLayers.RAILWAY_PLATFORM_GRANITE_TACTILE, SceneryMatFlags.ROUGH_RELIEF)
        val teakMat = SceneryMatFlags.packMat(BuildingAtlasLayers.TIMBER_LOG_STACK, SceneryMatFlags.ROUGH_RELIEF)
        val tileMat = SceneryMatFlags.packMat(BuildingAtlasLayers.ROOF_MANGALORE_CLAY_TILE, SceneryMatFlags.ROUGH_RELIEF)
        val goldMat = SceneryMatFlags.packMat(BuildingAtlasLayers.TEMPLE_GOLDEN_COPPER_KALASAM, SceneryMatFlags.GLOSSY_METAL)
        mb.addTexturedBox(-3.9f, -0.2f, -2.9f, 3.9f, 0.75f, 2.9f, granMat, uScaleFront = 3f)
        mb.addTexturedBox(-3.4f, 0.75f, -2.4f, 3.4f, 3.45f, 2.4f, teakMat, uScaleFront = 4f)
        addGableRoof(mb, 0f, 3.35f, 0f, 4.4f, 3.35f, 2.35f, tileMat)
        addGableRoof(mb, 0f, 5.25f, 0f, 2.8f, 2.15f, 1.55f, tileMat)
        for (kx in floatArrayOf(-0.95f, 0f, 0.95f)) {
            mb.addEllipsoid(kx, 6.90f, 0f, 0.14f, 0.25f, 0.14f, goldMat)
        }
        val lod0 = mb.build()
        return SceneryModelAsset(MODEL_TEMPLE_KOOTHAMBALAM, SceneryAtlasGroup.BUILDINGS_AND_PROPS, 4.5f, 3.4f, 7.2f, lod0, lod0, lod0, lod0MaxDist = 120f, lod1MaxDist = 300f, maxDrawDist = 520f)
    }

    private fun buildTempleKodimaram(): SceneryModelAsset {
        val mb = SceneryMeshBuilder(110, 96)
        val granMat = SceneryMatFlags.packMat(BuildingAtlasLayers.RAILWAY_PLATFORM_GRANITE_TACTILE, SceneryMatFlags.ROUGH_RELIEF)
        val goldMat = SceneryMatFlags.packMat(BuildingAtlasLayers.TEMPLE_GOLDEN_COPPER_KALASAM, SceneryMatFlags.GLOSSY_METAL)
        mb.addTexturedBox(-1.15f, -0.2f, -1.15f, 1.15f, 0.85f, 1.15f, granMat)
        mb.addTexturedBox(-0.75f, 0.85f, -0.75f, 0.75f, 1.65f, 0.75f, goldMat)
        mb.addCurvedTube(floatArrayOf(0f, 0f), floatArrayOf(1.65f, 11.4f), floatArrayOf(0f, 0f), floatArrayOf(0.20f, 0.11f), 10, goldMat, capTop = true)
        mb.addTexturedBox(-0.42f, 10.65f, -0.06f, 0.42f, 10.77f, 0.06f, goldMat)
        mb.addEllipsoid(0f, 11.65f, 0f, 0.22f, 0.34f, 0.22f, goldMat)
        val lod0 = mb.build()
        return SceneryModelAsset(MODEL_TEMPLE_KODIMARAM, SceneryAtlasGroup.BUILDINGS_AND_PROPS, 1.2f, 1.2f, 12.0f, lod0, lod0, lod0, lod0MaxDist = 120f, lod1MaxDist = 300f, maxDrawDist = 520f)
    }

    private fun buildTempleDeepastambham(): SceneryModelAsset {
        val mb = SceneryMeshBuilder(180, 160)
        val granMat = SceneryMatFlags.packMat(BuildingAtlasLayers.RAILWAY_PLATFORM_GRANITE_TACTILE, SceneryMatFlags.ROUGH_RELIEF)
        val brassMat = SceneryMatFlags.packMat(BuildingAtlasLayers.TEMPLE_GOLDEN_COPPER_KALASAM, SceneryMatFlags.GLOSSY_METAL)
        val glowMat = SceneryMatFlags.packMat(BuildingAtlasLayers.TEMPLE_GRANITE_VILAKKUMADAM, SceneryMatFlags.EMISSIVE_SIGN)
        mb.addTexturedBox(-0.95f, -0.2f, -0.95f, 0.95f, 0.85f, 0.95f, granMat)
        mb.addCurvedTube(floatArrayOf(0f, 0f), floatArrayOf(0.85f, 6.20f), floatArrayOf(0f, 0f), floatArrayOf(0.24f, 0.14f), 8, granMat, capTop = true)
        // 7 Graduated Brass Lamp Tiers
        for (tier in 0 until 7) {
            val ty = 1.65f + tier * 0.65f
            val tr = (0.78f - tier * 0.07f).coerceAtLeast(0.32f)
            mb.addCurvedTube(floatArrayOf(0f, 0f), floatArrayOf(ty, ty + 0.12f), floatArrayOf(0f, 0f), floatArrayOf(tr, tr * 1.08f), 10, brassMat, capTop = true)
            mb.addEllipsoid(tr * 0.85f, ty + 0.15f, 0f, 0.09f, 0.11f, 0.09f, glowMat)
            mb.addEllipsoid(-tr * 0.85f, ty + 0.15f, 0f, 0.09f, 0.11f, 0.09f, glowMat)
        }
        mb.addEllipsoid(0f, 6.45f, 0f, 0.18f, 0.28f, 0.18f, brassMat)
        val lod0 = mb.build()
        return SceneryModelAsset(MODEL_TEMPLE_DEEPASTAMBHAM, SceneryAtlasGroup.BUILDINGS_AND_PROPS, 1.0f, 1.0f, 6.8f, lod0, lod0, lod0, lod0MaxDist = 110f, lod1MaxDist = 260f, maxDrawDist = 440f)
    }

    private fun buildKulamCornerLamp(): SceneryModelAsset {
        val mb = SceneryMeshBuilder(64, 52)
        val latMat = SceneryMatFlags.packMat(BuildingAtlasLayers.LATERITE_CHUTTUMATHIL_WALL, SceneryMatFlags.ROUGH_RELIEF)
        val glowMat = SceneryMatFlags.packMat(BuildingAtlasLayers.TEMPLE_GRANITE_VILAKKUMADAM, SceneryMatFlags.EMISSIVE_SIGN)
        mb.addTexturedBox(-0.35f, -0.2f, -0.35f, 0.35f, 1.35f, 0.35f, latMat)
        mb.addTexturedBox(-0.26f, 1.35f, -0.26f, 0.26f, 1.85f, 0.26f, glowMat)
        addPyramidalRoof(mb, 0f, 1.85f, 0f, 0.42f, 0.42f, 0.32f, latMat)
        val lod0 = mb.build()
        return SceneryModelAsset(MODEL_KULAM_CORNER_LAMP, SceneryAtlasGroup.BUILDINGS_AND_PROPS, 0.45f, 0.45f, 2.2f, lod0, lod0, lod0, lod0MaxDist = 80f, lod1MaxDist = 200f, maxDrawDist = 320f)
    }

    private fun buildPuthanpallyBasilica(): SceneryModelAsset {
        val mb = SceneryMeshBuilder(560, 480)
        val whiteMat = SceneryMatFlags.packMat(BuildingAtlasLayers.CHURCH_WHITE_ARCH_GLASS, SceneryMatFlags.ROUGH_RELIEF)
        val creamMat = SceneryMatFlags.packMat(BuildingAtlasLayers.WALL_CREAM_WEATHERED, SceneryMatFlags.ROUGH_RELIEF)
        val roseMat = SceneryMatFlags.packMat(BuildingAtlasLayers.GOTHIC_STAINED_GLASS_ROSE, SceneryMatFlags.EMISSIVE_SIGN)
        val tileMat = SceneryMatFlags.packMat(BuildingAtlasLayers.ROOF_MANGALORE_CLAY_TILE, SceneryMatFlags.ROUGH_RELIEF)
        val goldMat = SceneryMatFlags.packMat(BuildingAtlasLayers.TEMPLE_GOLDEN_COPPER_KALASAM, SceneryMatFlags.GLOSSY_METAL)
        val teakMat = SceneryMatFlags.packMat(BuildingAtlasLayers.TIMBER_LOG_STACK, SceneryMatFlags.ROUGH_RELIEF)
        val blueCrossMat = SceneryMatFlags.packMat(BuildingAtlasLayers.BUSSTAND_BLUE_CORRUGATED_SHED, SceneryMatFlags.EMISSIVE_SIGN)

        // Granite step plinth (local -Z = Front North facade when rotated yaw=PI)
        mb.addTexturedBox(-17.8f, -0.4f, -30.0f, 17.8f, 0.85f, 29.0f, creamMat, uScaleFront = 6f)
        // 3-Bay Front Entrance Narthex Portico
        mb.addTexturedBox(-12.0f, 0.85f, -29.0f, 12.0f, 7.6f, -23.5f, whiteMat, uScaleFront = 4f, vScaleFront = 2f)
        mb.addTexturedBox(-2.2f, 0.85f, -29.15f, 2.2f, 5.2f, -28.9f, teakMat)
        // Central Gothic Nave + Side Aisles + Transepts
        mb.addTexturedBox(-11.0f, 0.85f, -23.5f, 11.0f, 19.5f, 14.5f, whiteMat, uScaleFront = 4f, vScaleFront = 3f, uScaleSide = 6f, vScaleSide = 3f)
        mb.addTexturedBox(-16.5f, 0.85f, -19.5f, 16.5f, 12.2f, 12.0f, whiteMat, uScaleFront = 5f, vScaleFront = 2f, uScaleSide = 6f, vScaleSide = 2f)
        // Central Rose Window + Royal-Blue Illuminated Peak Cross
        mb.addTexturedBox(-2.6f, 12.5f, -23.75f, 2.6f, 17.7f, -23.4f, roseMat)
        addGableRoof(mb, 0f, 19.3f, -4.5f, 11.8f, 19.2f, 6.2f, tileMat)
        addGableRoof(mb, 0f, 12.0f, -3.5f, 17.2f, 16.0f, 3.4f, tileMat)
        mb.addTexturedBox(-0.32f, 25.0f, -23.9f, 0.32f, 29.8f, -23.4f, blueCrossMat)
        mb.addTexturedBox(-1.45f, 27.6f, -23.9f, 1.45f, 28.2f, -23.4f, blueCrossMat)

        // Arched Stained-Glass Windows along Nave side bays
        for (wz in floatArrayOf(-15f, -7f, 1f, 9f)) {
            mb.addTexturedBox(-16.7f, 4.2f, wz - 1.2f, -16.4f, 10.0f, wz + 1.2f, roseMat)
            mb.addTexturedBox(16.4f, 4.2f, wz - 1.2f, 16.7f, 10.0f, wz + 1.2f, roseMat)
        }

        // Twin Front Gothic Bell Towers (44m high at X = ±15.2, Z = -25.0)
        for (tx in floatArrayOf(-15.2f, 15.2f)) {
            mb.addTexturedBox(tx - 3.2f, 0.85f, -28.2f, tx + 3.2f, 19.5f, -21.8f, whiteMat, uScaleFront = 1.5f, vScaleFront = 4f)
            mb.addTexturedBox(tx - 1.5f, 13.5f, -28.4f, tx + 1.5f, 16.5f, -28.0f, roseMat)
            mb.addTexturedBox(tx - 2.6f, 19.5f, -27.6f, tx + 2.6f, 31.0f, -22.4f, whiteMat, uScaleFront = 1.5f, vScaleFront = 3f)
            mb.addTexturedBox(tx - 1.1f, 22.0f, -27.8f, tx + 1.1f, 28.5f, -22.2f, roseMat)
            addPyramidalRoof(mb, tx, 30.8f, -25.0f, 2.85f, 2.85f, 12.2f, creamMat)
            mb.addCurvedTube(floatArrayOf(tx, tx), floatArrayOf(42.5f, 44.8f), floatArrayOf(-25.0f, -25.0f), floatArrayOf(0.16f, 0.04f), 6, goldMat, capTop = true)
            // 4 Gothic corner needle pinnacles
            for ((px, pz) in listOf(tx - 2.7f to -27.7f, tx + 2.7f to -27.7f, tx - 2.7f to -22.3f, tx + 2.7f to -22.3f)) {
                addPyramidalRoof(mb, px, 30.6f, pz, 0.45f, 0.45f, 3.6f, whiteMat)
            }
        }

        // Iconic 76m Rear Bible Tower (+Z = 22.0)
        val btz = 22.0f
        mb.addTexturedBox(-5.6f, 0.85f, btz - 5.6f, 5.6f, 28.0f, btz + 5.6f, whiteMat, uScaleFront = 2f, vScaleFront = 5f)
        mb.addTexturedBox(-4.4f, 28.0f, btz - 4.4f, 4.4f, 44.0f, btz + 4.4f, whiteMat, uScaleFront = 2f, vScaleFront = 4f)
        mb.addTexturedBox(-3.3f, 44.0f, btz - 3.3f, 3.3f, 56.0f, btz + 3.3f, roseMat, uScaleFront = 2f, vScaleFront = 2f)
        addPyramidalRoof(mb, 0f, 55.8f, btz, 3.55f, 3.55f, 18.5f, creamMat)
        mb.addCurvedTube(floatArrayOf(0f, 0f), floatArrayOf(73.8f, 77.2f), floatArrayOf(btz, btz), floatArrayOf(0.22f, 0.04f), 8, goldMat, capTop = true)

        val lod0 = mb.build()
        return SceneryModelAsset(MODEL_BASILICA_PUTHANPALLY, SceneryAtlasGroup.BUILDINGS_AND_PROPS, 18.5f, 30.5f, 78.0f, lod0, lod0, lod0, lod0MaxDist = 180f, lod1MaxDist = 420f, maxDrawDist = 850f)
    }

    private fun buildSakthanConcourseL(): SceneryModelAsset {
        val mb = SceneryMeshBuilder(400, 340)
        val wallMat = SceneryMatFlags.packMat(BuildingAtlasLayers.WALL_CREAM_WEATHERED, SceneryMatFlags.ROUGH_RELIEF)
        val blueShedMat = SceneryMatFlags.packMat(BuildingAtlasLayers.BUSSTAND_BLUE_CORRUGATED_SHED, SceneryMatFlags.ROUGH_RELIEF)
        val openMat = SceneryMatFlags.packMat(BuildingAtlasLayers.SHUTTER_SHOP_OPEN_INTERIOR, SceneryMatFlags.GLOSSY_METAL)
        val trussMat = SceneryMatFlags.packMat(BuildingAtlasLayers.TRUSS_SPACEFRAME_STEEL, SceneryMatFlags.GLOSSY_METAL)
        val granMat = SceneryMatFlags.packMat(BuildingAtlasLayers.RAILWAY_PLATFORM_GRANITE_TACTILE, SceneryMatFlags.ROUGH_RELIEF)

        // Centered around (6.0, -174.0) -> local coords = world - (6.0, -174.0)
        // South Boarding Wing (world X=-25..20, Z=-207..-195 -> local X=-31..14, Z=-33..-21)
        mb.addTexturedBox(-31.0f, -0.28f, -33.0f, 14.0f, 0.34f, -21.0f, granMat, uScaleFront = 8f)
        mb.addTexturedBox(-30.5f, 0.34f, -32.6f, 13.5f, 4.4f, -25.2f, openMat, wallMat, wallMat, wallMat, blueShedMat, uScaleFront = 8f)
        mb.addTexturedBox(-31.2f, 4.4f, -33.2f, 14.2f, 5.2f, -20.6f, blueShedMat, uScaleFront = 10f, uScaleTop = 10f)
        for (px in -29..12 step 5) {
            mb.addTexturedBox(px - 0.22f, 0.34f, -22.2f, px + 0.22f, 4.4f, -21.7f, wallMat)
        }

        // East Commercial Wing (world X=32..40.5, Z=-207..-144 -> local X=26..34.5, Z=-33..30)
        mb.addTexturedBox(26.0f, -0.28f, -33.0f, 34.5f, 0.34f, 30.0f, granMat, uScaleSide = 12f)
        mb.addTexturedBox(28.0f, 0.34f, -32.5f, 34.2f, 7.6f, 29.5f, wallMat, wallMat, openMat, wallMat, blueShedMat, uScaleSide = 10f, vScaleSide = 2f)
        mb.addTexturedBox(25.6f, 4.3f, -33.0f, 34.8f, 4.85f, 30.0f, blueShedMat, uScaleSide = 12f)

        // North ENTRY Portal (world X=0.2..14.2, Z=-140 -> local X=-5.8..8.2, Z=34.0)
        mb.addTexturedBox(-6.4f, -0.28f, 33.4f, -5.6f, 6.0f, 34.6f, trussMat)
        mb.addTexturedBox(7.8f, -0.28f, 33.4f, 8.6f, 6.0f, 34.6f, trussMat)
        mb.addTexturedBox(-6.6f, 5.65f, 33.2f, 8.8f, 6.85f, 34.8f, blueShedMat, uScaleFront = 4f)

        // South EXIT Portal (world X=19.8..33.2, Z=-207.5 -> local X=13.8..27.2, Z=-33.5)
        mb.addTexturedBox(13.4f, -0.28f, -34.1f, 14.2f, 6.0f, -32.9f, trussMat)
        mb.addTexturedBox(26.8f, -0.28f, -34.1f, 27.6f, 6.0f, -32.9f, trussMat)
        mb.addTexturedBox(13.2f, 5.65f, -34.3f, 27.8f, 6.85f, -32.7f, blueShedMat, uScaleFront = 4f)

        val lod0 = mb.build()
        return SceneryModelAsset(MODEL_SAKTHAN_CONCOURSE_L, SceneryAtlasGroup.BUILDINGS_AND_PROPS, 36.0f, 35.0f, 8.2f, lod0, lod0, lod0, lod0MaxDist = 160f, lod1MaxDist = 380f, maxDrawDist = 700f)
    }

    private fun buildSakthanSpaceTrussCanopy(): SceneryModelAsset {
        val mb = SceneryMeshBuilder(260, 220)
        val trussMat = SceneryMatFlags.packMat(BuildingAtlasLayers.TRUSS_SPACEFRAME_STEEL, SceneryMatFlags.GLOSSY_METAL)
        val roofMat = SceneryMatFlags.packMat(BuildingAtlasLayers.BUSSTAND_BLUE_CORRUGATED_SHED, SceneryMatFlags.ROUGH_RELIEF)

        // Spans 3 bus bays (15.0m wide x 17.5m deep) with columns ONLY at ±7.5m (landing on bay divider islands!)
        for (cx in floatArrayOf(-7.5f, 7.5f)) {
            for (cz in floatArrayOf(-6.8f, 6.8f)) {
                mb.addTexturedBox(cx - 0.16f, 0.22f, cz - 0.16f, cx + 0.16f, 5.55f, cz + 0.16f, trussMat)
            }
            mb.addTexturedBox(cx - 0.18f, 5.45f, -8.4f, cx + 0.18f, 6.35f, 8.4f, trussMat, uScaleSide = 5f)
        }
        // Space-truss depth girders & arched blue corrugated shed deck at Y = 5.6..7.6m
        for (tz in floatArrayOf(-8.2f, -4.1f, 0f, 4.1f, 8.2f)) {
            mb.addTexturedBox(-7.8f, 5.50f, tz - 0.18f, 7.8f, 6.45f, tz + 0.18f, trussMat, uScaleFront = 5f)
        }
        addGableRoof(mb, 0f, 6.45f, 0f, 8.2f, 9.0f, 1.35f, roofMat)
        val lod0 = mb.build()
        return SceneryModelAsset(MODEL_SAKTHAN_TRUSS_CANOPY, SceneryAtlasGroup.BUILDINGS_AND_PROPS, 8.3f, 9.1f, 7.9f, lod0, lod0, lod0, lod0MaxDist = 140f, lod1MaxDist = 340f, maxDrawDist = 620f)
    }

    private fun buildSakthanBayIsland(): SceneryModelAsset {
        val mb = SceneryMeshBuilder(64, 52)
        val granMat = SceneryMatFlags.packMat(BuildingAtlasLayers.RAILWAY_PLATFORM_GRANITE_TACTILE, SceneryMatFlags.ROUGH_RELIEF)
        val bolMat = SceneryMatFlags.packMat(BuildingAtlasLayers.BOLLARD_SS_YELLOW_REFLECTIVE, SceneryMatFlags.GLOSSY_METAL)
        mb.addTexturedBox(-0.34f, -0.18f, -7.6f, 0.34f, 0.22f, 7.6f, granMat, uScaleSide = 6f)
        mb.addTexturedBox(-0.18f, 0.22f, -7.2f, 0.18f, 0.95f, -6.9f, bolMat)
        mb.addTexturedBox(-0.18f, 0.22f, 6.9f, 0.18f, 0.95f, 7.2f, bolMat)
        val lod0 = mb.build()
        return SceneryModelAsset(MODEL_SAKTHAN_BAY_ISLAND, SceneryAtlasGroup.BUILDINGS_AND_PROPS, 0.4f, 7.7f, 1.0f, lod0, lod0, lod0, lod0MaxDist = 90f, lod1MaxDist = 200f, maxDrawDist = 320f)
    }

    private fun buildSakthanBooth(): SceneryModelAsset {
        val mb = SceneryMeshBuilder(80, 68)
        val glassMat = SceneryMatFlags.packMat(BuildingAtlasLayers.SHOPFRONT_GLASS_SHOWROOM, SceneryMatFlags.GLOSSY_METAL)
        val wallMat = SceneryMatFlags.packMat(BuildingAtlasLayers.WALL_CREAM_WEATHERED, SceneryMatFlags.ROUGH_RELIEF)
        val shedMat = SceneryMatFlags.packMat(BuildingAtlasLayers.BUSSTAND_BLUE_CORRUGATED_SHED, SceneryMatFlags.ROUGH_RELIEF)
        mb.addTexturedBox(-1.7f, 0f, -1.1f, 1.7f, 2.55f, 1.1f, glassMat, wallMat, wallMat, wallMat, shedMat, uScaleFront = 2f)
        mb.addTexturedBox(-1.95f, 2.55f, -1.45f, 1.95f, 2.95f, 1.35f, shedMat)
        val lod0 = mb.build()
        return SceneryModelAsset(MODEL_SAKTHAN_BOOTH, SceneryAtlasGroup.BUILDINGS_AND_PROPS, 2.0f, 1.5f, 3.0f, lod0, lod0, lod0, lod0MaxDist = 80f, lod1MaxDist = 200f, maxDrawDist = 320f)
    }

    private fun buildSakthanClockTower(): SceneryModelAsset {
        val mb = SceneryMeshBuilder(180, 150)
        val brickMat = SceneryMatFlags.packMat(BuildingAtlasLayers.SAKTHAN_REDBRICK_CLOCKTOWER, SceneryMatFlags.ROUGH_RELIEF)
        val dialMat = SceneryMatFlags.packMat(BuildingAtlasLayers.WIN_CREAM_GRILLE, SceneryMatFlags.EMISSIVE_SIGN)
        val roofMat = SceneryMatFlags.packMat(BuildingAtlasLayers.ROOF_MANGALORE_CLAY_TILE, SceneryMatFlags.ROUGH_RELIEF)
        val goldMat = SceneryMatFlags.packMat(BuildingAtlasLayers.TEMPLE_GOLDEN_COPPER_KALASAM, SceneryMatFlags.GLOSSY_METAL)
        mb.addTexturedBox(-2.25f, -0.3f, -2.25f, 2.25f, 2.4f, 2.25f, brickMat, uScaleFront = 2f)
        mb.addTexturedBox(-1.65f, 2.4f, -1.65f, 1.65f, 11.8f, 1.65f, brickMat, uScaleFront = 1.5f, vScaleFront = 4f)
        mb.addTexturedBox(-1.90f, 11.8f, -1.90f, 1.90f, 14.6f, 1.90f, dialMat)
        addPyramidalRoof(mb, 0f, 14.55f, 0f, 2.25f, 2.25f, 2.85f, roofMat)
        mb.addCurvedTube(floatArrayOf(0f, 0f), floatArrayOf(17.3f, 18.6f), floatArrayOf(0f, 0f), floatArrayOf(0.12f, 0.03f), 6, goldMat, capTop = true)
        val lod0 = mb.build()
        return SceneryModelAsset(MODEL_SAKTHAN_CLOCK_TOWER, SceneryAtlasGroup.BUILDINGS_AND_PROPS, 2.4f, 2.4f, 18.8f, lod0, lod0, lod0, lod0MaxDist = 150f, lod1MaxDist = 360f, maxDrawDist = 660f)
    }

    private fun buildSakthanFloodlight(): SceneryModelAsset {
        val mb = SceneryMeshBuilder(90, 80)
        val steelMat = SceneryMatFlags.packMat(BuildingAtlasLayers.RAILWAY_OHE_GALVANISED_STEEL, SceneryMatFlags.GLOSSY_METAL)
        val lampMat = SceneryMatFlags.packMat(BuildingAtlasLayers.TEMPLE_GRANITE_VILAKKUMADAM, SceneryMatFlags.EMISSIVE_SIGN)
        mb.addTexturedBox(-0.45f, -0.2f, -0.45f, 0.45f, 0.8f, 0.45f, steelMat)
        mb.addCurvedTube(floatArrayOf(0f, 0f), floatArrayOf(0.8f, 21.5f), floatArrayOf(0f, 0f), floatArrayOf(0.24f, 0.14f), 8, steelMat, capTop = true)
        mb.addTexturedBox(-1.35f, 21.1f, -0.55f, 1.35f, 21.9f, 0.55f, lampMat)
        val lod0 = mb.build()
        return SceneryModelAsset(MODEL_SAKTHAN_FLOODLIGHT, SceneryAtlasGroup.BUILDINGS_AND_PROPS, 1.4f, 0.7f, 22.0f, lod0, lod0, lod0, lod0MaxDist = 150f, lod1MaxDist = 360f, maxDrawDist = 660f)
    }

    private fun buildVadakkeTerminalU(): SceneryModelAsset {
        val mb = SceneryMeshBuilder(380, 320)
        val wallMat = SceneryMatFlags.packMat(BuildingAtlasLayers.WALL_CREAM_WEATHERED, SceneryMatFlags.ROUGH_RELIEF)
        val openMat = SceneryMatFlags.packMat(BuildingAtlasLayers.SHUTTER_SHOP_OPEN_INTERIOR, SceneryMatFlags.GLOSSY_METAL)
        val tileMat = SceneryMatFlags.packMat(BuildingAtlasLayers.ROOF_MANGALORE_CLAY_TILE, SceneryMatFlags.ROUGH_RELIEF)
        val dialMat = SceneryMatFlags.packMat(BuildingAtlasLayers.WIN_CREAM_GRILLE, SceneryMatFlags.EMISSIVE_SIGN)
        val steelMat = SceneryMatFlags.packMat(BuildingAtlasLayers.TRUSS_SPACEFRAME_STEEL, SceneryMatFlags.GLOSSY_METAL)

        // Centered around (-35.5, 225.5)
        // West Wing (world X=-64.5..-59.0, Z=200.5..250.5 -> local X=-29.0..-23.5, Z=-25..25)
        mb.addTexturedBox(-29.0f, -0.28f, -25.0f, -23.5f, 4.35f, 25.0f, wallMat, wallMat, wallMat, openMat, tileMat, uScaleSide = 10f)
        addGableRoof(mb, -26.25f, 4.30f, 0f, 3.1f, 25.4f, 1.85f, tileMat)
        // East Wing (world X=-11.5..-6.5, Z=200.5..250.5 -> local X=24.0..29.0, Z=-25..25)
        mb.addTexturedBox(24.0f, -0.28f, -25.0f, 29.0f, 4.35f, 25.0f, wallMat, wallMat, openMat, wallMat, tileMat, uScaleSide = 10f)
        addGableRoof(mb, 26.5f, 4.30f, 0f, 2.9f, 25.4f, 1.85f, tileMat)
        // North Wing (world X=-64.5..-6.5, Z=240.5..250.5 -> local X=-29.0..29.0, Z=15..25)
        mb.addTexturedBox(-29.0f, -0.28f, 15.0f, 29.0f, 4.55f, 25.0f, openMat, wallMat, wallMat, wallMat, tileMat, uScaleFront = 12f)
        addGableRoof(mb, 0f, 4.50f, 20.0f, 29.5f, 5.4f, 2.15f, tileMat)
        // NE Clock Tower (local X=26.5, Z=-22.5)
        mb.addTexturedBox(24.6f, 4.35f, -24.4f, 28.4f, 9.2f, -20.6f, wallMat)
        mb.addTexturedBox(24.4f, 9.2f, -24.6f, 28.6f, 11.4f, -20.4f, dialMat)
        addPyramidalRoof(mb, 26.5f, 11.35f, -22.5f, 2.4f, 2.4f, 1.95f, tileMat)
        // South Portal Beams spanning West EXIT (local X=-18..-6) & East ENTRY (local X=8..20) at Z=-25.0
        mb.addTexturedBox(-18.6f, 4.45f, -25.6f, -5.4f, 5.45f, -24.4f, steelMat, uScaleFront = 4f)
        mb.addTexturedBox(7.4f, 4.45f, -25.6f, 20.6f, 5.45f, -24.4f, steelMat, uScaleFront = 4f)

        val lod0 = mb.build()
        return SceneryModelAsset(MODEL_VADAKKE_TERMINAL_U, SceneryAtlasGroup.BUILDINGS_AND_PROPS, 29.8f, 26.0f, 13.5f, lod0, lod0, lod0, lod0MaxDist = 160f, lod1MaxDist = 380f, maxDrawDist = 700f)
    }

    private fun buildVadakkeButterflyCanopy(): SceneryModelAsset {
        val mb = SceneryMeshBuilder(220, 180)
        val trussMat = SceneryMatFlags.packMat(BuildingAtlasLayers.TRUSS_SPACEFRAME_STEEL, SceneryMatFlags.GLOSSY_METAL)
        val shedMat = SceneryMatFlags.packMat(BuildingAtlasLayers.BUSSTAND_BLUE_CORRUGATED_SHED, SceneryMatFlags.ROUGH_RELIEF)
        for (px in floatArrayOf(-15.0f, -5.0f, 5.0f, 15.0f)) {
            mb.addTexturedBox(px - 0.16f, 0.21f, -0.25f, px + 0.16f, 4.75f, 0.25f, trussMat)
        }
        mb.addTexturedBox(-22.5f, 4.65f, -7.8f, 22.5f, 5.25f, 7.8f, trussMat, uScaleFront = 12f, uScaleTop = 10f)
        addGableRoof(mb, 0f, 5.20f, 0f, 23.2f, 8.2f, 1.55f, shedMat)
        val lod0 = mb.build()
        return SceneryModelAsset(MODEL_VADAKKE_BUTTERFLY_CANOPY, SceneryAtlasGroup.BUILDINGS_AND_PROPS, 23.5f, 8.5f, 7.0f, lod0, lod0, lod0, lod0MaxDist = 140f, lod1MaxDist = 340f, maxDrawDist = 620f)
    }

    private fun buildVadakkeBayIsland(): SceneryModelAsset {
        val mb = SceneryMeshBuilder(56, 48)
        val granMat = SceneryMatFlags.packMat(BuildingAtlasLayers.RAILWAY_PLATFORM_GRANITE_TACTILE, SceneryMatFlags.ROUGH_RELIEF)
        val bolMat = SceneryMatFlags.packMat(BuildingAtlasLayers.BOLLARD_SS_YELLOW_REFLECTIVE, SceneryMatFlags.GLOSSY_METAL)
        mb.addTexturedBox(-0.42f, -0.18f, -6.2f, 0.42f, 0.21f, 6.2f, granMat, uScaleSide = 5f)
        mb.addTexturedBox(-0.20f, 0.21f, -5.8f, 0.20f, 0.90f, -5.5f, bolMat)
        mb.addTexturedBox(-0.20f, 0.21f, 5.5f, 0.20f, 0.90f, 5.8f, bolMat)
        val lod0 = mb.build()
        return SceneryModelAsset(MODEL_VADAKKE_BAY_ISLAND, SceneryAtlasGroup.BUILDINGS_AND_PROPS, 0.45f, 6.3f, 0.95f, lod0, lod0, lod0, lod0MaxDist = 90f, lod1MaxDist = 200f, maxDrawDist = 320f)
    }

    private fun buildRailColonialStation(): SceneryModelAsset {
        val mb = SceneryMeshBuilder(340, 290)
        val stuccoMat = SceneryMatFlags.packMat(BuildingAtlasLayers.COLONIAL_CREAM_STUCCO_PORTICO, SceneryMatFlags.ROUGH_RELIEF)
        val tileMat = SceneryMatFlags.packMat(BuildingAtlasLayers.ROOF_MANGALORE_CLAY_TILE, SceneryMatFlags.ROUGH_RELIEF)
        val dialMat = SceneryMatFlags.packMat(BuildingAtlasLayers.WIN_CREAM_GRILLE, SceneryMatFlags.EMISSIVE_SIGN)
        val trussMat = SceneryMatFlags.packMat(BuildingAtlasLayers.TRUSS_SPACEFRAME_STEEL, SceneryMatFlags.GLOSSY_METAL)
        val shedMat = SceneryMatFlags.packMat(BuildingAtlasLayers.BUSSTAND_BLUE_CORRUGATED_SHED, SceneryMatFlags.ROUGH_RELIEF)

        // Centered around (-86.5, -142.0): Main Colonial Building X=-93.5..-82.5 -> local -7.0..+4.0, Z=-50..+50
        mb.addTexturedBox(-7.0f, -0.28f, -50.0f, 4.0f, 8.2f, 50.0f, stuccoMat, uScaleSide = 14f, vScaleSide = 2f)
        addGableRoof(mb, -1.5f, 8.15f, 0f, 6.2f, 51.0f, 2.65f, tileMat)

        // Projecting Colonial Porte-Cochere (local X=4.0..9.2, Z=-8..+8)
        mb.addTexturedBox(4.0f, 4.6f, -8.2f, 9.2f, 5.5f, 8.2f, stuccoMat, uScaleSide = 4f)
        for (pz in floatArrayOf(-7.6f, 0f, 7.6f)) {
            mb.addTexturedBox(8.4f, -0.28f, pz - 0.32f, 9.1f, 4.65f, pz + 0.32f, stuccoMat)
        }
        addGableRoof(mb, 6.6f, 5.45f, 0f, 3.0f, 8.6f, 1.45f, tileMat)

        // Central Colonial Clock Tower rising above Porte-Cochere
        mb.addTexturedBox(-2.2f, 8.2f, -3.2f, 3.2f, 13.8f, 3.2f, stuccoMat)
        mb.addTexturedBox(-2.4f, 13.8f, -3.4f, 3.4f, 16.2f, 3.4f, dialMat)
        addPyramidalRoof(mb, 0.5f, 16.15f, 0f, 3.2f, 3.6f, 2.4f, tileMat)

        // East Forecourt Compound Wall & Wide Open South ENTRY (Z=-176..-160) + North EXIT (Z=-116..-100) Gate Portals at X=-64.0 (local +22.5)
        mb.addTexturedBox(22.1f, -0.28f, -62.0f, 22.9f, 2.3f, -34.2f, stuccoMat, uScaleSide = 8f)
        mb.addTexturedBox(22.1f, -0.28f, -17.8f, 22.9f, 2.3f, 25.8f, stuccoMat, uScaleSide = 12f)
        mb.addTexturedBox(22.1f, -0.28f, 42.2f, 22.9f, 2.3f, 80.0f, stuccoMat, uScaleSide = 10f)
        mb.addTexturedBox(21.9f, 5.45f, -34.2f, 23.1f, 6.45f, -17.8f, shedMat)
        mb.addTexturedBox(21.9f, 5.45f, 25.8f, 23.1f, 6.45f, 42.2f, shedMat)
        mb.addTexturedBox(22.1f, -0.28f, -34.3f, 22.9f, 5.5f, -33.5f, trussMat)
        mb.addTexturedBox(22.1f, -0.28f, -18.5f, 22.9f, 5.5f, -17.7f, trussMat)

        val lod0 = mb.build()
        return SceneryModelAsset(MODEL_RAIL_COLONIAL_STATION, SceneryAtlasGroup.BUILDINGS_AND_PROPS, 23.5f, 80.5f, 19.0f, lod0, lod0, lod0, lod0MaxDist = 160f, lod1MaxDist = 380f, maxDrawDist = 720f)
    }

    private fun buildRailPlatforms(): SceneryModelAsset {
        val mb = SceneryMeshBuilder(260, 220)
        val platMat = SceneryMatFlags.packMat(BuildingAtlasLayers.RAILWAY_PLATFORM_GRANITE_TACTILE, SceneryMatFlags.ROUGH_RELIEF)
        val shedMat = SceneryMatFlags.packMat(BuildingAtlasLayers.BUSSTAND_BLUE_CORRUGATED_SHED, SceneryMatFlags.ROUGH_RELIEF)
        val steelMat = SceneryMatFlags.packMat(BuildingAtlasLayers.RAILWAY_OHE_GALVANISED_STEEL, SceneryMatFlags.GLOSSY_METAL)

        // Centered at (-108.0, -156.0):
        // Platform 1 (world X=-106.5..-94.0 -> local +1.5..+14.0, Z=-62..+62)
        mb.addTexturedBox(1.5f, -0.28f, -62.0f, 14.0f, 0.92f, 62.0f, platMat, uScaleTop = 4f, vScaleTop = 24f)
        for (pz in -48..48 step 12) {
            mb.addTexturedBox(7.2f, 0.92f, pz - 0.16f, 7.6f, 4.45f, pz + 0.16f, steelMat)
        }
        addGableRoof(mb, 7.4f, 4.40f, 0f, 5.2f, 52.0f, 1.15f, shedMat)

        // Island Platform 2 (world X=-124.2..-118.0 -> local -16.2..-10.0, Z=-62..+62)
        mb.addTexturedBox(-16.2f, -0.28f, -62.0f, -10.0f, 0.92f, 62.0f, platMat, uScaleTop = 2f, vScaleTop = 24f)
        for (pz in -42..42 step 14) {
            mb.addTexturedBox(-13.3f, 0.92f, pz - 0.15f, -12.9f, 4.35f, pz + 0.15f, steelMat)
        }
        addGableRoof(mb, -13.1f, 4.30f, 0f, 3.0f, 46.0f, 0.95f, shedMat)

        val lod0 = mb.build()
        return SceneryModelAsset(MODEL_RAIL_PLATFORMS, SceneryAtlasGroup.BUILDINGS_AND_PROPS, 17.0f, 63.0f, 5.8f, lod0, lod0, lod0, lod0MaxDist = 150f, lod1MaxDist = 360f, maxDrawDist = 660f)
    }

    private fun buildRailFob(): SceneryModelAsset {
        val mb = SceneryMeshBuilder(140, 120)
        val steelMat = SceneryMatFlags.packMat(BuildingAtlasLayers.RAILWAY_OHE_GALVANISED_STEEL, SceneryMatFlags.GLOSSY_METAL)
        val shedMat = SceneryMatFlags.packMat(BuildingAtlasLayers.BUSSTAND_BLUE_CORRUGATED_SHED, SceneryMatFlags.ROUGH_RELIEF)
        // Covered steel Foot Overbridge spanning X=-16.0..+15.0 at Y=6.2..8.6m
        mb.addTexturedBox(-15.5f, 0.9f, -1.6f, -14.7f, 6.4f, 1.6f, steelMat)
        mb.addTexturedBox(9.2f, 0.9f, -1.6f, 10.0f, 6.4f, 1.6f, steelMat)
        mb.addTexturedBox(-16.2f, 6.2f, -1.8f, 15.5f, 7.6f, 1.8f, steelMat, uScaleFront = 8f)
        addGableRoof(mb, -0.35f, 7.60f, 0f, 16.0f, 2.05f, 0.95f, shedMat)
        val lod0 = mb.build()
        return SceneryModelAsset(MODEL_RAIL_FOB, SceneryAtlasGroup.BUILDINGS_AND_PROPS, 16.5f, 2.4f, 8.8f, lod0, lod0, lod0, lod0MaxDist = 140f, lod1MaxDist = 340f, maxDrawDist = 620f)
    }

    private fun buildRailOheGantry(): SceneryModelAsset {
        val mb = SceneryMeshBuilder(110, 96)
        val oheMat = SceneryMatFlags.packMat(BuildingAtlasLayers.RAILWAY_OHE_GALVANISED_STEEL, SceneryMatFlags.GLOSSY_METAL)
        // Twin galvanized H-masts spanning 2-track mainline + West loop (local X=-18.5..+5.5)
        for (mx in floatArrayOf(-18.2f, 5.2f)) {
            mb.addTexturedBox(mx - 0.16f, 0f, -0.16f, mx + 0.16f, 7.45f, 0.16f, oheMat)
        }
        mb.addTexturedBox(-18.4f, 6.65f, -0.12f, 5.4f, 7.15f, 0.12f, oheMat, uScaleFront = 8f)
        for (dx in floatArrayOf(-16.2f, -2.6f, 2.6f)) {
            mb.addTexturedBox(dx - 0.05f, 5.45f, -0.05f, dx + 0.05f, 6.65f, 0.05f, oheMat)
        }
        val lod0 = mb.build()
        return SceneryModelAsset(MODEL_RAIL_OHE_GANTRY, SceneryAtlasGroup.BUILDINGS_AND_PROPS, 18.6f, 0.5f, 7.6f, lod0, lod0, lod0, lod0MaxDist = 120f, lod1MaxDist = 280f, maxDrawDist = 520f)
    }

    private fun buildRailWap7Loco(): SceneryModelAsset {
        val mb = SceneryMeshBuilder(160, 140)
        val locoMat = SceneryMatFlags.packMat(BuildingAtlasLayers.RAILWAY_TRAIN_WAP7_ICF, SceneryMatFlags.GLOSSY_METAL)
        val steelMat = SceneryMatFlags.packMat(BuildingAtlasLayers.RAILWAY_OHE_GALVANISED_STEEL, SceneryMatFlags.GLOSSY_METAL)
        mb.addTexturedBox(-1.45f, 0.35f, -9.8f, 1.45f, 1.15f, 9.8f, steelMat)
        mb.addTexturedBox(-1.52f, 1.15f, -9.6f, 1.52f, 3.85f, 9.6f, locoMat, uScaleSide = 3f)
        // Pantograph raised diamond frame on roof
        mb.addTexturedBox(-0.65f, 3.85f, 4.5f, 0.65f, 5.15f, 6.5f, steelMat)
        mb.addTexturedBox(-0.85f, 5.10f, 5.2f, 0.85f, 5.22f, 5.8f, steelMat)
        val lod0 = mb.build()
        return SceneryModelAsset(MODEL_RAIL_WAP7_LOCO, SceneryAtlasGroup.BUILDINGS_AND_PROPS, 1.6f, 10.0f, 5.3f, lod0, lod0, lod0, lod0MaxDist = 130f, lod1MaxDist = 300f, maxDrawDist = 560f)
    }

    private fun buildRailIcfCoach(): SceneryModelAsset {
        val mb = SceneryMeshBuilder(120, 100)
        val coachMat = SceneryMatFlags.packMat(BuildingAtlasLayers.RAILWAY_TRAIN_ICF_COACH, SceneryMatFlags.GLOSSY_METAL)
        val steelMat = SceneryMatFlags.packMat(BuildingAtlasLayers.RAILWAY_OHE_GALVANISED_STEEL, SceneryMatFlags.GLOSSY_METAL)
        mb.addTexturedBox(-1.45f, 0.35f, -10.5f, 1.45f, 1.05f, 10.5f, steelMat)
        mb.addTexturedBox(-1.52f, 1.05f, -10.4f, 1.52f, 3.78f, 10.4f, coachMat, uScaleSide = 4f)
        mb.addTexturedBox(-1.42f, 3.78f, -10.3f, 1.42f, 4.05f, 10.3f, steelMat)
        val lod0 = mb.build()
        return SceneryModelAsset(MODEL_RAIL_ICF_COACH, SceneryAtlasGroup.BUILDINGS_AND_PROPS, 1.6f, 10.6f, 4.1f, lod0, lod0, lod0, lod0MaxDist = 130f, lod1MaxDist = 300f, maxDrawDist = 560f)
    }

    private fun buildManikandanalAutoStand(): SceneryModelAsset {
        val mb = SceneryMeshBuilder(120, 100)
        val steelMat = SceneryMatFlags.packMat(BuildingAtlasLayers.RAILWAY_OHE_GALVANISED_STEEL, SceneryMatFlags.GLOSSY_METAL)
        val shedMat = SceneryMatFlags.packMat(BuildingAtlasLayers.BUSSTAND_BLUE_CORRUGATED_SHED, SceneryMatFlags.ROUGH_RELIEF)
        val granMat = SceneryMatFlags.packMat(BuildingAtlasLayers.RAILWAY_PLATFORM_GRANITE_TACTILE, SceneryMatFlags.ROUGH_RELIEF)
        mb.addTexturedBox(-4.0f, -0.15f, -1.6f, 4.0f, 0.22f, 1.6f, granMat, uScaleFront = 4f)
        for (px in floatArrayOf(-3.6f, 0f, 3.6f)) {
            mb.addTexturedBox(px - 0.10f, 0.22f, 1.15f, px + 0.10f, 2.65f, 1.35f, steelMat)
        }
        mb.addTexturedBox(-4.2f, 2.55f, -1.9f, 4.2f, 2.95f, 1.6f, shedMat, uScaleFront = 4f)
        val lod0 = mb.build()
        return SceneryModelAsset(MODEL_MANIKANDANAL_AUTO_STAND, SceneryAtlasGroup.BUILDINGS_AND_PROPS, 4.3f, 2.0f, 3.1f, lod0, lod0, lod0, lod0MaxDist = 90f, lod1MaxDist = 200f, maxDrawDist = 320f)
    }

    // Shared Kerala pitched gable & pyramidal roof builders
    private fun addGableRoof(
        mb: SceneryMeshBuilder,
        cx: Float, baseY: Float, cz: Float,
        halfW: Float, halfD: Float, ridgeH: Float,
        mat: Float
    ) {
        val x0 = cx - halfW; val x1 = cx + halfW
        val z0 = cz - halfD; val z1 = cz + halfD
        val topY = baseY + ridgeH
        mb.addQuad(x0, baseY, z0, 0f, 2f, 0.85f, 0f, x1, baseY, z0, 4f, 2f, 0.85f, 0f, x1, topY, cz, 4f, 0f, 1f, 0f, x0, topY, cz, 0f, 0f, 1f, 0f, 0f, 0.72f, -0.69f, mat)
        mb.addQuad(x1, baseY, z1, 0f, 2f, 0.85f, 0f, x0, baseY, z1, 4f, 2f, 0.85f, 0f, x0, topY, cz, 4f, 0f, 1f, 0f, x1, topY, cz, 0f, 0f, 1f, 0f, 0f, 0.72f, 0.69f, mat)
        val a = mb.addVertex(x0, baseY, z1, -1f, 0f, 0f, 0f, 1f, mat, 0.85f, 0f)
        val b = mb.addVertex(x0, baseY, z0, -1f, 0f, 0f, 2f, 1f, mat, 0.85f, 0f)
        val c = mb.addVertex(x0, topY, cz, -1f, 0f, 0f, 1f, 0f, mat, 1f, 0f)
        mb.addTriangle(a, b, c)
        val d = mb.addVertex(x1, baseY, z0, 1f, 0f, 0f, 0f, 1f, mat, 0.85f, 0f)
        val e = mb.addVertex(x1, baseY, z1, 1f, 0f, 0f, 2f, 1f, mat, 0.85f, 0f)
        val f = mb.addVertex(x1, topY, cz, 1f, 0f, 0f, 1f, 0f, mat, 1f, 0f)
        mb.addTriangle(d, e, f)
    }

    private fun addPyramidalRoof(
        mb: SceneryMeshBuilder,
        cx: Float, baseY: Float, cz: Float,
        halfW: Float, halfD: Float, ridgeH: Float,
        mat: Float
    ) {
        val x0 = cx - halfW; val x1 = cx + halfW
        val z0 = cz - halfD; val z1 = cz + halfD
        val topY = baseY + ridgeH
        val a0 = mb.addVertex(x0, baseY, z0, 0f, 0.68f, -0.73f, 0f, 2f, mat, 0.84f, 0f)
        val a1 = mb.addVertex(x1, baseY, z0, 0f, 0.68f, -0.73f, 2f, 2f, mat, 0.84f, 0f)
        val ap1 = mb.addVertex(cx, topY, cz, 0f, 0.68f, -0.73f, 1f, 0f, mat, 1f, 0f)
        mb.addTriangle(a0, a1, ap1)

        val b0 = mb.addVertex(x1, baseY, z0, 0.73f, 0.68f, 0f, 0f, 2f, mat, 0.84f, 0f)
        val b1 = mb.addVertex(x1, baseY, z1, 0.73f, 0.68f, 0f, 2f, 2f, mat, 0.84f, 0f)
        val ap2 = mb.addVertex(cx, topY, cz, 0.73f, 0.68f, 0f, 1f, 0f, mat, 1f, 0f)
        mb.addTriangle(b0, b1, ap2)

        val c0 = mb.addVertex(x1, baseY, z1, 0f, 0.68f, 0.73f, 0f, 2f, mat, 0.84f, 0f)
        val c1 = mb.addVertex(x0, baseY, z1, 0f, 0.68f, 0.73f, 2f, 2f, mat, 0.84f, 0f)
        val ap3 = mb.addVertex(cx, topY, cz, 0f, 0.68f, 0.73f, 1f, 0f, mat, 1f, 0f)
        mb.addTriangle(c0, c1, ap3)

        val d0 = mb.addVertex(x0, baseY, z1, -0.73f, 0.68f, 0f, 0f, 2f, mat, 0.84f, 0f)
        val d1 = mb.addVertex(x0, baseY, z0, -0.73f, 0.68f, 0f, 2f, 2f, mat, 0.84f, 0f)
        val ap4 = mb.addVertex(cx, topY, cz, -0.73f, 0.68f, 0f, 1f, 0f, mat, 1f, 0f)
        mb.addTriangle(d0, d1, ap4)
    }
}
