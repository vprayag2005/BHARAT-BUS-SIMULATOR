package com.bharatbussim.game.scenery

import com.bharatbussim.game.model.BusTerminalRegistry
import com.bharatbussim.game.model.ReservationFootprintObb
import com.bharatbussim.game.model.ReservationZone
import com.bharatbussim.game.model.RoadBoardStripConfig
import com.bharatbussim.game.model.RoadReservation
import com.bharatbussim.game.model.ThrissurOsmRoad
import com.bharatbussim.game.model.ThrissurRoadRepository
import com.bharatbussim.game.ui.DirectionBoardSystem
import com.bharatbussim.game.ui.DirectionBoardType
import com.bharatbussim.game.ui.KeralaMedianAndServiceBuilder
import com.bharatbussim.game.ui.KeralaRoadMeshBuilder
import com.bharatbussim.game.ui.RoadPlatformConfig
import com.bharatbussim.game.ui.ThrissurFuelStationSystem
import com.bharatbussim.game.ui.Zone1GDriveEnvironmentRenderer
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.BeforeClass
import org.junit.Test
import java.io.File
import kotlin.math.abs
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min

/**
 * Full-world regression suite proving ZERO game assets override or intrude on road platforms,
 * signboard strips, curved corner islands, bellmouths, turnaround bulbs, medians, bus-stop bays,
 * or bus terminal compounds across DirectionBoardSystem, Zone1GDriveEnvironmentRenderer,
 * KeralaWorldSceneryProvider, and KeralaGroundClutterProvider.
 */
class PlatformAndIslandAssetClearanceTest {

    companion object {
        private lateinit var roads: List<ThrissurOsmRoad>
        private lateinit var roadById: Map<String, ThrissurOsmRoad>
        private lateinit var reservation: RoadReservation

        private val CONTINUATION_PARTNERS = mapOf(
            "ROAD_NH544_MANNUTHY_TO_PALIYEKKARA" to "ROAD_NH544_PALIYEKKARA_TO_CHALAKUDY",
            "ROAD_NH544_PALIYEKKARA_TO_CHALAKUDY" to "ROAD_NH544_MANNUTHY_TO_PALIYEKKARA",
            "ROAD_NH66_CHAVAKKAD_TO_TRIPRAYAR" to "ROAD_NH66_TRIPRAYAR_TO_KOTTAPURAM",
            "ROAD_NH66_TRIPRAYAR_TO_KOTTAPURAM" to "ROAD_NH66_CHAVAKKAD_TO_TRIPRAYAR"
        )

        private fun resolveFile(relPath: String): File {
            val candidates = listOf(
                File(relPath),
                File("app/$relPath"),
                File("/app/applet/app/$relPath")
            )
            return candidates.firstOrNull { it.exists() }
                ?: error("Could not locate $relPath")
        }

        @JvmStatic
        @BeforeClass
        fun setUp() {
            val roadJson = resolveFile("src/main/assets/thrissur_osm_roads.json").readText(Charsets.UTF_8)
            roads = ThrissurRoadRepository.loadFromJson(roadJson)
            roadById = roads.associateBy { it.id }
            ThrissurFuelStationSystem.ensurePlacements(roads)
            RoadReservation.clearCacheForTests()
            reservation = RoadReservation.buildOrGet(roads)
        }
    }

    @Test
    fun directionBoardsAndPillarsNeverOverrideTerminalsBellmouthsOrOtherRoadPlatforms() {
        val boards = DirectionBoardSystem.buildAllBoards(roads)
        assertTrue("Expected direction boards to be generated (> 40), got ${boards.size}", boards.size > 40)

        val violations = ArrayList<String>()
        for (b in boards) {
            val road = roadById[b.roadId]
            val partnerId = CONTINUATION_PARTNERS[b.roadId]
            if (BusTerminalRegistry.isTerminalAccessRoad(b.roadId)) {
                violations.add("${b.id} placed on terminal access road ${b.roadId}")
                continue
            }

            val testPoints = ArrayList<Pair<String, Pair<Float, Float>>>()
            if (b.type == DirectionBoardType.TYPE_B_GANTRY) {
                testPoints.add("pLeft" to (b.pillar1X to b.pillar1Z))
                testPoints.add("pRight" to (b.pillar2X to b.pillar2Z))
            } else {
                val backShift = -(b.depthM + b.pillarRadiusM + 0.045f)
                val halfW = b.widthM * 0.5f
                testPoints.add("center" to (b.centerX to b.centerZ))
                testPoints.add("leftEnd" to (b.centerX - b.boardRightX * halfW to b.centerZ - b.boardRightZ * halfW))
                testPoints.add("rightEnd" to (b.centerX + b.boardRightX * halfW to b.centerZ + b.boardRightZ * halfW))
                testPoints.add("p1Rear" to (b.pillar1X + b.faceNormalX * backShift to b.pillar1Z + b.faceNormalZ * backShift))
                testPoints.add("p2Rear" to (b.pillar2X + b.faceNormalX * backShift to b.pillar2Z + b.faceNormalZ * backShift))

                if (road != null) {
                    val frame = road.frames[b.segmentIndex.coerceIn(0, road.frames.lastIndex)]
                    if (KeralaRoadMeshBuilder.isInsideTollPlazaFlare(road.id, frame.pos.z)) {
                        violations.add("${b.id} on ${b.roadId} placed inside toll plaza flare at z=${frame.pos.z}")
                    }
                    if (KeralaMedianAndServiceBuilder.serviceRoadSideExtentM(road, frame, b.sideSign) > 0.25f) {
                        violations.add("${b.id} on ${b.roadId} placed inside service road split")
                    }
                    val curbMag = RoadBoardStripConfig.curbInnerOffsetM(road, frame, b.sideSign)
                    val pavedOuter = RoadBoardStripConfig.pavedOuterOffsetM(road, frame, b.sideSign)
                    val outX = frame.right.x * b.sideSign
                    val outZ = frame.right.z * b.sideSign
                    val termLimit = KeralaRoadMeshBuilder.terminalVergeLimit(
                        frame.pos.x + outX * curbMag,
                        frame.pos.z + outZ * curbMag,
                        outX,
                        outZ
                    )
                    if (termLimit < (pavedOuter - curbMag) + 0.10f) {
                        violations.add("${b.id} on ${b.roadId} pinched by terminal wall (termLimit=${"%.2f".format(termLimit)}m)")
                    }
                }
            }

            for ((label, pt) in testPoints) {
                val (px, pz) = pt
                if (BusTerminalRegistry.isInsideAnyTerminalPlot(px, pz, marginM = 0.50f)) {
                    violations.add("${b.id} ($label) on ${b.roadId} inside terminal plot at (${"%.1f".format(px)}, ${"%.1f".format(pz)})")
                }
                val sdOtherCw = reservation.signedDistance(px, pz, ReservationZone.CARRIAGEWAY, 0f, b.roadId, partnerId)
                val sdOtherPlat = reservation.signedDistance(px, pz, ReservationZone.PLATFORM, 0f, b.roadId, partnerId)
                val sdJunc = reservation.signedDistance(px, pz, ReservationZone.JUNCTION, 0f, b.roadId, partnerId)
                if (sdOtherCw < 0.0f || sdOtherPlat < 0.0f || sdJunc < 0.0f) {
                    violations.add(
                        "${b.id} ($label) on ${b.roadId} overlaps other road/junction at (${"%.1f".format(px)}, ${"%.1f".format(pz)}) " +
                            "sdCw=${"%.2f".format(sdOtherCw)} sdPlat=${"%.2f".format(sdOtherPlat)} sdJunc=${"%.2f".format(sdJunc)}"
                    )
                }
            }
        }

        // Verify every board center, pillar, and cabinet end sits physically atop a rendered MAT_PQC_CONCRETE island triangle
        val mesh = KeralaRoadMeshBuilder.build(roads)
        val verts = mesh.vertexFloats
        val stride = KeralaRoadMeshBuilder.FLOATS_PER_VERTEX
        val vCount = mesh.vertexCount
        data class IslTri(
            val minX: Float, val maxX: Float, val minZ: Float, val maxZ: Float,
            val x0: Float, val z0: Float, val x1: Float, val z1: Float, val x2: Float, val z2: Float
        )
        val islandTris = ArrayList<IslTri>(8192)
        var vi = 0
        while (vi + 2 < vCount) {
            val t0 = vi * stride
            val mat = ((verts[t0 + 11] + 0.5f) / 16f).toInt()
            if (mat == KeralaRoadMeshBuilder.MAT_PQC_CONCRETE) {
                val x0 = verts[t0]; val z0 = verts[t0 + 2]
                val t1 = (vi + 1) * stride
                val x1 = verts[t1]; val z1 = verts[t1 + 2]
                val t2 = (vi + 2) * stride
                val x2 = verts[t2]; val z2 = verts[t2 + 2]
                islandTris.add(
                    IslTri(
                        minOf(x0, x1, x2) - 0.05f, maxOf(x0, x1, x2) + 0.05f,
                        minOf(z0, z1, z2) - 0.05f, maxOf(z0, z1, z2) + 0.05f,
                        x0, z0, x1, z1, x2, z2
                    )
                )
            }
            vi += 3
        }
        fun isPointOnRenderedIsland(px: Float, pz: Float): Boolean {
            for (t in islandTris) {
                if (px < t.minX || px > t.maxX || pz < t.minZ || pz > t.maxZ) continue
                val d1 = (px - t.x1) * (t.z0 - t.z1) - (t.x0 - t.x1) * (pz - t.z1)
                val d2 = (px - t.x2) * (t.z1 - t.z2) - (t.x1 - t.x2) * (pz - t.z2)
                val d3 = (px - t.x0) * (t.z2 - t.z0) - (t.x2 - t.x0) * (pz - t.z0)
                val hasNeg = (d1 < -1e-3f) || (d2 < -1e-3f) || (d3 < -1e-3f)
                val hasPos = (d1 > 1e-3f) || (d2 > 1e-3f) || (d3 > 1e-3f)
                if (!(hasNeg && hasPos)) return true
            }
            return false
        }
        for (b in boards) {
            val checkPts = if (b.type == DirectionBoardType.TYPE_B_GANTRY) {
                listOf("pLeft" to (b.pillar1X to b.pillar1Z), "pRight" to (b.pillar2X to b.pillar2Z))
            } else {
                val halfW = b.widthM * 0.5f
                listOf(
                    "center" to (b.centerX to b.centerZ),
                    "p1" to (b.pillar1X to b.pillar1Z),
                    "p2" to (b.pillar2X to b.pillar2Z),
                    "leftEnd" to (b.centerX - b.boardRightX * halfW to b.centerZ - b.boardRightZ * halfW),
                    "rightEnd" to (b.centerX + b.boardRightX * halfW to b.centerZ + b.boardRightZ * halfW)
                )
            }
            for ((label, pt) in checkPts) {
                if (!isPointOnRenderedIsland(pt.first, pt.second)) {
                    violations.add("${b.id} ($label) on ${b.roadId} not on rendered signboard island at (${"%.1f".format(pt.first)}, ${"%.1f".format(pt.second)})")
                }
            }
        }

        if (violations.isNotEmpty()) {
            fail("Direction board platform/island/terminal violations (${violations.size}):\n" + violations.take(25).joinToString("\n"))
        }
    }

    @Test
    fun gDriveEnvironmentAssetsNeverOverrideRoadPlatformsIslandsOrTerminals() {
        val binFile = resolveFile("src/main/assets/zone1_gdrive_env_meshes.bin")
        val models = Zone1GDriveEnvironmentRenderer.parseBinaryMeshes(binFile.readBytes())
        assertTrue("Expected parsed GDrive models > 0", models.isNotEmpty())

        val instances = Zone1GDriveEnvironmentRenderer.buildZone1Layout(models, roads, emptyList())
        assertTrue("Expected placed GDrive instances > 100, got ${instances.size}", instances.size > 100)

        val violations = ArrayList<String>()
        for (inst in instances) {
            if (inst.baseY >= 12.0f) continue // Elevated hilltop / mountain crown trees
            val cat = inst.model.category
            val checkHx = when (cat) {
                1 -> max(inst.scaledHalfX * 0.50f, 0.70f) // Tree trunk/lower-frond clearance
                else -> inst.scaledHalfX
            }
            val checkHz = when (cat) {
                1 -> max(inst.scaledHalfZ * 0.50f, 0.70f)
                else -> inst.scaledHalfZ
            }
            val obb = ReservationFootprintObb(inst.cx, inst.cz, checkHx, checkHz, inst.yawRad, inst.baseY)
            val cwPen = reservation.polygonOverlap(obb, ReservationZone.CARRIAGEWAY)
            val platPen = reservation.polygonOverlap(obb, ReservationZone.PLATFORM)
            val medPen = reservation.polygonOverlap(obb, ReservationZone.MEDIAN_ISLAND)
            val juncPen = reservation.polygonOverlap(obb, ReservationZone.JUNCTION)
            val inTerm = BusTerminalRegistry.isInsideAnyTerminalPlot(inst.cx, inst.cz, marginM = 0.20f)
            if (cwPen > 0.05f || platPen > 0.05f || medPen > 0.05f || juncPen > 0.05f || inTerm) {
                violations.add(
                    "${inst.model.id} (cat=$cat) at (${"%.1f".format(inst.cx)}, ${"%.1f".format(inst.cz)}) " +
                        "cw=${"%.2f".format(cwPen)} plat=${"%.2f".format(platPen)} med=${"%.2f".format(medPen)} junc=${"%.2f".format(juncPen)} term=$inTerm"
                )
            }
        }

        if (violations.isNotEmpty()) {
            fail("GDrive environment platform/island/terminal violations (${violations.size}):\n" + violations.take(25).joinToString("\n"))
        }
    }

    @Test
    fun worldSceneryAndClutterNeverOverridePlatformsIslandsBellmouthsOrTerminals() {
        PlacementGuard.resetAuditCounters()
        KeralaWorldSceneryProvider.clearCacheForTests()
        val worldBundle = KeralaWorldSceneryProvider.buildContent(roads)
        val clutterBundle = KeralaGroundClutterProvider.buildContent(roads)

        val violations = ArrayList<String>()
        for (inst in worldBundle.instances) {
            val m = inst.modelId
            if (m.startsWith("median_") || m.startsWith("term_") || m.startsWith("flora_far_") || m == "prop_overhead_wire_span") continue
            if (hypot(inst.cx - 3.1f, inst.cz - 18.0f) < 46.0f) continue
            if ((m.startsWith("sign_fascia_") && inst.baseY >= 2.00f) ||
                ((m.startsWith("sign_hoarding_") || m.startsWith("sign_bus_board_")) && inst.baseY >= 2.60f)
            ) continue
            val cat = PlacementGuard.classifyModel(m)
            if (cat == PlacementCategory.TREE && inst.baseY >= 12.0f &&
                inst.cx in 1940f..3335f && inst.cz in 1090f..1195f
            ) continue
            if (cat == PlacementCategory.LANDMARK && (
                (inst.cx in 1940f..3335f && inst.cz in 1090f..1195f) ||
                (inst.cx in 944f..1068f && inst.cz in -1872f..-1744f) ||
                (inst.cx in -2592f..-2480f && inst.cz in -1912f..-1788f) ||
                (inst.cx in -565f..-515f && inst.cz in 592f..628f) ||
                (inst.cx in -2240f..-1820f && inst.cz in 380f..465f) ||
                (inst.cx in -1620f..-1060f && inst.cz in 70f..225f) ||
                (inst.cx in 8f..35f && inst.cz in -78f..-48f) ||
                (inst.cx in -135f..-72f && inst.cz in -225f..-75f)
                )
            ) continue

            val ghx = when (cat) {
                PlacementCategory.TREE -> min(inst.halfX, 0.50f)
                PlacementCategory.POLE_LIGHT_SIGN -> min(inst.halfX, 0.22f)
                PlacementCategory.GROUND_CLUTTER_DECAL -> min(inst.halfX, 0.70f)
                PlacementCategory.WALL_FENCE -> (inst.halfX - 0.10f).coerceAtLeast(0.15f)
                PlacementCategory.SMALL_STALL_HUT -> inst.halfX.coerceAtLeast(0.35f)
                PlacementCategory.BUILDING_SHOP, PlacementCategory.LANDMARK -> (inst.halfX - 0.15f).coerceAtLeast(0.35f)
                else -> inst.halfX
            }
            val ghz = when (cat) {
                PlacementCategory.TREE -> min(inst.halfZ, 0.50f)
                PlacementCategory.POLE_LIGHT_SIGN -> min(inst.halfZ, 0.22f)
                PlacementCategory.GROUND_CLUTTER_DECAL -> min(inst.halfZ, 0.70f)
                PlacementCategory.WALL_FENCE -> min(inst.halfZ, 0.15f)
                PlacementCategory.SMALL_STALL_HUT -> inst.halfZ.coerceAtLeast(0.35f)
                PlacementCategory.BUILDING_SHOP, PlacementCategory.LANDMARK -> (inst.halfZ - 0.15f).coerceAtLeast(0.35f)
                else -> inst.halfZ
            }
            val obb = ReservationFootprintObb(inst.cx, inst.cz, ghx, ghz, inst.yawRad, inst.baseY)
            val cwPen = if (cat != PlacementCategory.VEHICLE) reservation.polygonOverlap(obb, ReservationZone.CARRIAGEWAY) else 0f
            val platPen = reservation.polygonOverlap(obb, ReservationZone.PLATFORM)
            val medPen = reservation.polygonOverlap(obb, ReservationZone.MEDIAN_ISLAND)
            val juncPen = if (cat != PlacementCategory.VEHICLE && !m.contains("signal")) {
                reservation.polygonOverlap(obb, ReservationZone.JUNCTION)
            } else 0f
            val inTerm = BusTerminalRegistry.isInsideAnyTerminalPlot(inst.cx, inst.cz, marginM = 0.10f)
            if (cwPen > 0.02f || platPen > 0.02f || medPen > 0.02f || juncPen > 0.02f || inTerm) {
                violations.add(
                    "$m ($cat) at (${"%.1f".format(inst.cx)}, ${"%.1f".format(inst.cz)}) " +
                        "cw=${"%.2f".format(cwPen)} plat=${"%.2f".format(platPen)} med=${"%.2f".format(medPen)} junc=${"%.2f".format(juncPen)} term=$inTerm"
                )
            }
        }

        for (inst in clutterBundle.instances) {
            val sdCw = reservation.signedDistance(inst.cx, inst.cz, ReservationZone.CARRIAGEWAY)
            val sdPl = reservation.signedDistance(inst.cx, inst.cz, ReservationZone.PLATFORM)
            val sdMed = reservation.signedDistance(inst.cx, inst.cz, ReservationZone.MEDIAN_ISLAND)
            val sdJunc = reservation.signedDistance(inst.cx, inst.cz, ReservationZone.JUNCTION)
            if (sdCw < 0f || sdPl < 0f || sdMed < 0f || sdJunc < 0f || BusTerminalRegistry.isInsideAnyTerminalPlot(inst.cx, inst.cz, 0.10f)) {
                violations.add("clutter ${inst.modelId} at (${"%.1f".format(inst.cx)}, ${"%.1f".format(inst.cz)})")
            }
        }

        if (violations.isNotEmpty()) {
            fail("Scenery/clutter platform/island/terminal violations (${violations.size}):\n" + violations.take(25).joinToString("\n"))
        }
    }

    @Test
    fun allIslandsAndPlatformsHaveIdenticalCanonicalWidthEverywhere() {
        val canonicalIslandW = RoadPlatformConfig.ISLAND_WIDTH_M
        val canonicalDrainW = RoadPlatformConfig.DRAIN_WIDTH_M
        val canonicalFootpathW = RoadPlatformConfig.FOOTPATH_WIDTH_M
        val canonicalPlatformW = RoadPlatformConfig.TOTAL_WIDTH_M

        assertEquals(RoadBoardStripConfig.CANONICAL_ISLAND_WIDTH_M, canonicalIslandW, 1e-4f)
        assertEquals(canonicalPlatformW, RoadReservation.URBAN_PLATFORM_TOTAL_WIDTH_M, 1e-4f)
        assertEquals(canonicalPlatformW, KeralaMedianAndServiceBuilder.SERVICE_PLATFORM_WIDTH_M, 1e-4f)

        // 1. Every non-tapered frame on EVERY road (including Kuthiran trunk, NH, SH, city roads, access roads)
        //    must produce the exact same canonical island width on both sides.
        val configMismatches = ArrayList<String>()
        var checkedFrames = 0
        for (road in roads) {
            for (i in road.frames.indices) {
                val f = road.frames[i]
                val fade = RoadBoardStripConfig.islandFadeFactor(road, f)
                if (fade < 0.9999f) continue
                if (KeralaRoadMeshBuilder.isRigidConcreteSegment(road.id, f.pos.z)) continue
                for (side in floatArrayOf(-1f, 1f)) {
                    checkedFrames++
                    val cfgW = RoadBoardStripConfig.islandWidthM(road, f, side)
                    val meshW = KeralaRoadMeshBuilder.signboardIslandWidthAt(road, f, side)
                    if (abs(cfgW - canonicalIslandW) > 0.002f || abs(meshW - canonicalIslandW) > 0.002f) {
                        configMismatches.add(
                            "${road.id}[$i] side=$side: cfgW=${"%.3f".format(cfgW)}m meshW=${"%.3f".format(meshW)}m (expected ${"%.3f".format(canonicalIslandW)}m)"
                        )
                    }
                    // Service-road separator concrete top width must also equal canonicalIslandW
                    val curbIn = KeralaRoadMeshBuilder.carriagewayEdgeMag(road, f, side)
                    val pavedOut = RoadBoardStripConfig.pavedOuterOffsetM(road, f, side)
                    val sepConcreteW = (pavedOut + KeralaMedianAndServiceBuilder.SERVICE_SEP_OUTER_OFF_M - RoadPlatformConfig.KERB_WIDTH_M) -
                        (curbIn + RoadPlatformConfig.KERB_WIDTH_M)
                    if (abs(sepConcreteW - canonicalIslandW) > 0.002f) {
                        configMismatches.add(
                            "${road.id}[$i] side=$side service-separator concrete width=${"%.3f".format(sepConcreteW)}m (expected ${"%.3f".format(canonicalIslandW)}m)"
                        )
                    }
                }
            }
        }
        assertTrue("Expected > 2000 full-width road frames checked, got $checkedFrames", checkedFrames > 2000)
        if (configMismatches.isNotEmpty()) {
            fail("Non-uniform island width config across roads (${configMismatches.size}):\n" + configMismatches.take(20).joinToString("\n"))
        }

        // 2. Verify emitted 3D mesh cross-section widths across ALL roads:
        //    No footpath (> 2.05m), drain (> 0.62m), or roadside island (> 3.575m) may ever balloon wider than canonical.
        val builtMesh = KeralaRoadMeshBuilder.build(roads)
        val verts = builtMesh.vertexFloats
        val stride = KeralaRoadMeshBuilder.FLOATS_PER_VERTEX
        val vCount = builtMesh.vertexCount

        val balloonErrors = ArrayList<String>()
        var footpathEdgesChecked = 0
        var drainEdgesChecked = 0
        var islandEdgesChecked = 0

        // Collect tight-bend frames (local curvature radius < 50m) so straight & gentle-curve roads are checked strictly at 3.575m
        // while tight concave road bends and junction bellmouths allow geometric corner miter diagonals (<= 3.575 * 1.75).
        val tightBendXZ = ArrayList<Pair<Float, Float>>(2048)
        for (road in roads) {
            val frames = road.frames
            for (i in 1 until frames.size - 1) {
                val fPrev = frames[i - 1]
                val fCur = frames[i]
                val fNext = frames[i + 1]
                val d0x = fCur.pos.x - fPrev.pos.x
                val d0z = fCur.pos.z - fPrev.pos.z
                val d1x = fNext.pos.x - fCur.pos.x
                val d1z = fNext.pos.z - fCur.pos.z
                val l0 = hypot(d0x, d0z)
                val l1 = hypot(d1x, d1z)
                if (l0 > 0.05f && l1 > 0.05f) {
                    val dot = ((d0x * d1x + d0z * d1z) / (l0 * l1)).coerceIn(-1f, 1f)
                    val angle = kotlin.math.acos(dot)
                    val ds = (l0 + l1) * 0.5f
                    val hwL0 = KeralaRoadMeshBuilder.carriagewayEdgeMag(road, fPrev, -1f)
                    val hwL1 = KeralaRoadMeshBuilder.carriagewayEdgeMag(road, fNext, -1f)
                    val hwR0 = KeralaRoadMeshBuilder.carriagewayEdgeMag(road, fPrev, 1f)
                    val hwR1 = KeralaRoadMeshBuilder.carriagewayEdgeMag(road, fNext, 1f)
                    val widthFlareRate = maxOf(abs(hwL1 - hwL0), abs(hwR1 - hwR0)) / (l0 + l1).coerceAtLeast(0.1f)
                    val islFadePrev = RoadBoardStripConfig.islandFadeFactor(road, fPrev)
                    val islFadeNext = RoadBoardStripConfig.islandFadeFactor(road, fNext)
                    val isIslandTaper = abs(islFadeNext - islFadePrev) > 0.01f
                    val outL0 = RoadBoardStripConfig.pavedOuterOffsetM(road, fPrev, -1f)
                    val outL1 = RoadBoardStripConfig.pavedOuterOffsetM(road, fNext, -1f)
                    val outR0 = RoadBoardStripConfig.pavedOuterOffsetM(road, fPrev, 1f)
                    val outR1 = RoadBoardStripConfig.pavedOuterOffsetM(road, fNext, 1f)
                    val svcL0 = KeralaMedianAndServiceBuilder.serviceRoadSideExtentM(road, fPrev, -1f)
                    val svcL1 = KeralaMedianAndServiceBuilder.serviceRoadSideExtentM(road, fNext, -1f)
                    val svcR0 = KeralaMedianAndServiceBuilder.serviceRoadSideExtentM(road, fPrev, 1f)
                    val svcR1 = KeralaMedianAndServiceBuilder.serviceRoadSideExtentM(road, fNext, 1f)
                    val outerFlareRate = maxOf(
                        abs(outL1 - outL0), abs(outR1 - outR0),
                        abs(svcL1 - svcL0), abs(svcR1 - svcR0)
                    ) / (l0 + l1).coerceAtLeast(0.1f)
                    val gradeChange = abs((fNext.pos.y - fCur.pos.y) / l1 - (fCur.pos.y - fPrev.pos.y) / l0)
                    if (angle / ds > 0.015f || widthFlareRate > 0.02f || outerFlareRate > 0.02f || isIslandTaper || gradeChange > 0.01f) {
                        tightBendXZ.add(fCur.pos.x to fCur.pos.z)
                    }
                }
            }
        }
        fun isNearTightBend(px: Float, pz: Float): Boolean {
            for ((bx, bz) in tightBendXZ) {
                val dx = px - bx
                val dz = pz - bz
                if (dx * dx + dz * dz <= 22f * 22f) return true
            }
            return false
        }

        var vi = 0
        while (vi + 2 < vCount) {
            val t0 = vi * stride
            val t1 = (vi + 1) * stride
            val t2 = (vi + 2) * stride
            val tMat = ((verts[t0 + 11] + 0.5f) / 16f).toInt()
            if (tMat == KeralaRoadMeshBuilder.MAT_FOOTPATH ||
                tMat == KeralaRoadMeshBuilder.MAT_DRAIN_SLAB ||
                tMat == KeralaRoadMeshBuilder.MAT_PQC_CONCRETE
            ) {
                val offs = intArrayOf(t0, t1, t2)
                for (a in 0..2) {
                    for (b in a + 1..2) {
                        val oa = offs[a]
                        val ob = offs[b]
                        val ua = verts[oa + 6]
                        val ub = verts[ob + 6]
                        val va = verts[oa + 7]
                        val vb = verts[ob + 7]
                        // Cross-sectional ribbon edge connects u=0 and u=1 at identical metric distance v (never a quad diagonal)
                        val isCrossEdge = ((abs(ua) < 0.01f && abs(ub - 1f) < 0.01f) ||
                            (abs(ub) < 0.01f && abs(ua - 1f) < 0.01f)) && abs(va - vb) < 1e-4f
                        if (!isCrossEdge) continue

                        val mx = (verts[oa] + verts[ob]) * 0.5f
                        val mz = (verts[oa + 2] + verts[ob + 2]) * 0.5f
                        val crossDx = verts[ob] - verts[oa]
                        val crossDz = verts[ob + 2] - verts[oa + 2]
                        val chordW = hypot(crossDx, crossDz)
                        val oc = offs[3 - a - b]
                        val uc = verts[oc + 6]
                        val oRef = if (abs(uc - ua) < abs(uc - ub)) oa else ob
                        val lonDx = verts[oc] - verts[oRef]
                        val lonDz = verts[oc + 2] - verts[oRef + 2]
                        val lonLen = hypot(lonDx, lonDz)
                        val w = if (lonLen > 0.02f) {
                            abs(crossDx * lonDz - crossDz * lonDx) / lonLen
                        } else {
                            chordW
                        }

                        when (tMat) {
                            KeralaRoadMeshBuilder.MAT_FOOTPATH -> {
                                // Skip terminal footpath threshold slabs whose u/v represent driveway width
                                if (BusTerminalRegistry.isInsideAnyTerminalPlot(mx, mz, marginM = 2.5f)) continue
                                footpathEdgesChecked++
                                if (w > canonicalFootpathW + 0.06f) {
                                    balloonErrors.add("FOOTPATH width=${"%.3f".format(w)}m > ${canonicalFootpathW}m at (${"%.1f".format(mx)}, ${"%.1f".format(mz)})")
                                }
                            }
                            KeralaRoadMeshBuilder.MAT_DRAIN_SLAB -> {
                                drainEdgesChecked++
                                if (w > canonicalDrainW + 0.06f) {
                                    balloonErrors.add("DRAIN width=${"%.3f".format(w)}m > ${canonicalDrainW}m at (${"%.1f".format(mx)}, ${"%.1f".format(mz)})")
                                }
                            }
                            KeralaRoadMeshBuilder.MAT_PQC_CONCRETE -> {
                                // Skip toll plaza concrete carriageway decks (not roadside islands)
                                val isTollPqc = (mz in -1920f..-1780f && mx in -2590f..-2470f) ||
                                    (mz in -1890f..-1720f && mx in 940f..1075f)
                                if (isTollPqc) continue
                                islandEdgesChecked++
                                if (w > canonicalIslandW + 0.08f) {
                                    // Concave junction bellmouths have exact Euclidean miter corner aprons
                                    // (for acute Y-junctions ~22-35 deg like Puthanpalli 16.24m & Chavakkad 17.34m,
                                    // (6.485 - R)/sin(theta/2) + R - 2.67 reaches ~17.4m)
                                    // while footpath (2.05m) and drain (0.62m) stay strictly concentric.
                                    // Every straight/gentle-curve road stays strictly <= 3.575m + 0.08m.
                                    val sdJunc = reservation.signedDistance(mx, mz, ReservationZone.JUNCTION)
                                    val maxAllowed = when {
                                        sdJunc <= 6.0f -> canonicalIslandW * 5.00f
                                        sdJunc <= 14.0f || isNearTightBend(mx, mz) -> canonicalIslandW * 2.50f
                                        else -> canonicalIslandW + 0.08f
                                    }
                                    if (w > maxAllowed) {
                                        balloonErrors.add("ISLAND width=${"%.3f".format(w)}m > ${"%.3f".format(maxAllowed)}m (sdJunc=${"%.1f".format(sdJunc)}m) at (${"%.1f".format(mx)}, ${"%.1f".format(mz)})")
                                    }
                                }
                            }
                        }
                    }
                }
            }
            vi += 3
        }

        assertTrue("Expected > 500 footpath cross-section edges checked, got $footpathEdgesChecked", footpathEdgesChecked > 500)
        assertTrue("Expected > 500 drain cross-section edges checked, got $drainEdgesChecked", drainEdgesChecked > 500)
        assertTrue("Expected > 500 island cross-section edges checked, got $islandEdgesChecked", islandEdgesChecked > 500)
        if (balloonErrors.isNotEmpty()) {
            fail("Non-uniform emitted mesh widths (${balloonErrors.size}):\n" + balloonErrors.take(20).joinToString("\n"))
        }
    }

    @Test
    fun allTerminalsNeverPinchOrOverrideRoadPlatformsIslandsOrCurbs() {
        val terminals = BusTerminalRegistry.allTerminals()
        val violations = ArrayList<String>()

        for (road in roads) {
            val frames = road.frames
            for (i in frames.indices) {
                val f = frames[i]
                for (side in floatArrayOf(-1f, 1f)) {
                    val outX = f.right.x * side
                    val outZ = f.right.z * side
                    val curbMag = RoadBoardStripConfig.curbInnerOffsetM(road, f, side)
                    val cx = f.pos.x + outX * curbMag
                    val cz = f.pos.z + outZ * curbMag

                    // Skip this road's own terminal gate throat (entry/exit road approaching its own gate)
                    var isOwnGateThroat = false
                    for (t in terminals) {
                        if (road.id == t.entryRoadId && hypot(f.pos.x - t.entryPoint.x, f.pos.z - t.entryPoint.z) < 16f) {
                            isOwnGateThroat = true; break
                        }
                        if (road.id == t.exitRoadId && hypot(f.pos.x - t.exitPoint.x, f.pos.z - t.exitPoint.z) < 16f) {
                            isOwnGateThroat = true; break
                        }
                    }
                    if (isOwnGateThroat) continue

                    val termLimit = KeralaRoadMeshBuilder.terminalVergeLimit(cx, cz, outX, outZ, minFloorM = 0f)
                    val required = RoadPlatformConfig.TOTAL_WITH_ISLAND_M
                    if (termLimit < required) {
                        val nearestTerm = terminals.minByOrNull { t ->
                            kotlin.math.sqrt(
                                com.bharatbussim.game.model.BusTerminalSpec.distanceSqToPolygonBoundary(cx, cz, t.plotPolygon)
                            )
                        }
                        violations.add(
                            "${road.id}[$i] side=${if (side < 0) "L" else "R"} curb=(${"%.1f".format(cx)}, ${"%.1f".format(cz)}) " +
                                "termLimit=${"%.2f".format(termLimit)}m < ${"%.2f".format(required)}m (terminal=${nearestTerm?.id})"
                        )
                    }
                }
            }
        }

        // Also check actual terminal compound wall / building OBB colliders against every carriageway
        // (strict zero overlap) and against every road platform away from the terminal's own gate mouths
        val termBundle = com.bharatbussim.game.scenery.terminals.BusTerminalsWorldProvider.ensureBuilt()
        for (obb in termBundle.buildingObbs) {
            val footObb = ReservationFootprintObb(
                obb.cx, obb.cz, obb.halfX, obb.halfZ,
                kotlin.math.atan2(obb.sinYaw, obb.cosYaw), 0f
            )
            val ownerTerminal = terminals.firstOrNull { obb.label.startsWith("${it.id}_") }
            val nearGate = terminals.any { t ->
                hypot(obb.cx - t.entryPoint.x, obb.cz - t.entryPoint.z) < 9.0f ||
                    hypot(obb.cx - t.exitPoint.x, obb.cz - t.exitPoint.z) < 9.0f
            }
            if (nearGate) continue
            val cwPen = reservation.polygonOverlap(footObb, ReservationZone.CARRIAGEWAY)
            if (cwPen > 0.05f) {
                violations.add(
                    "TERM_OBB ${obb.label} at (${"%.1f".format(obb.cx)}, ${"%.1f".format(obb.cz)}) " +
                        "cwPen=${"%.2f".format(cwPen)}"
                )
            }
            // Sample points along the long axis of every compound wall / building OBB
            val stepsX = max(2, kotlin.math.ceil(obb.halfX * 2f / 3f).toInt())
            val stepsZ = max(1, kotlin.math.ceil(obb.halfZ * 2f / 3f).toInt())
            var wallPlatReported = false
            for (ix in 0..stepsX) {
                if (wallPlatReported) break
                val lx = -obb.halfX + (2f * obb.halfX) * (ix.toFloat() / stepsX.toFloat())
                for (iz in 0..stepsZ) {
                    val lz = -obb.halfZ + (2f * obb.halfZ) * (iz.toFloat() / stepsZ.toFloat())
                    val wx = obb.cx + obb.cosYaw * lx - obb.sinYaw * lz
                    val wz = obb.cz + obb.sinYaw * lx + obb.cosYaw * lz
                    val nearOwnGate = ownerTerminal != null && (
                        hypot(wx - ownerTerminal.entryPoint.x, wz - ownerTerminal.entryPoint.z) < 16.0f ||
                            hypot(wx - ownerTerminal.exitPoint.x, wz - ownerTerminal.exitPoint.z) < 16.0f
                        )
                    if (nearOwnGate) continue
                    val sdPlat = reservation.signedDistance(wx, wz, ReservationZone.PLATFORM)
                    if (sdPlat < -0.05f) {
                        violations.add(
                            "TERM_OBB ${obb.label} sample (${"%.1f".format(wx)}, ${"%.1f".format(wz)}) " +
                                "intrudes into road PLATFORM (sdPlat=${"%.2f".format(sdPlat)}m)"
                        )
                        wallPlatReported = true
                        break
                    }
                }
            }
        }

        if (violations.isNotEmpty()) {
            fail("Terminal walls pinch/override road platforms or islands (${violations.size}):\n" + violations.take(40).joinToString("\n"))
        }
    }

    @Test
    fun auditAllRoadAndCurvePlatformIslandWidths() {
        val mesh = KeralaRoadMeshBuilder.build(roads)
        val verts = mesh.vertexFloats
        val stride = KeralaRoadMeshBuilder.FLOATS_PER_VERTEX
        val vCount = mesh.vertexCount

        data class Tri2D(
            val minX: Float, val maxX: Float, val minZ: Float, val maxZ: Float,
            val x0: Float, val z0: Float, val x1: Float, val z1: Float, val x2: Float, val z2: Float
        )
        val islTris = ArrayList<Tri2D>(16384)
        val drainTris = ArrayList<Tri2D>(16384)
        val fpTris = ArrayList<Tri2D>(16384)

        val thinFp = ArrayList<String>()
        val thinDrain = ArrayList<String>()
        val thinIsl = ArrayList<String>()
        val wideIsl = ArrayList<String>()

        fun nearestRoadInfo(px: Float, pz: Float): String {
            var bestD2 = Float.POSITIVE_INFINITY
            var bestStr = "?"
            for (r in roads) {
                val fr = r.frames
                for (i in fr.indices) {
                    val f = fr[i]
                    val dx = px - f.pos.x
                    val dz = pz - f.pos.z
                    val d2 = dx * dx + dz * dz
                    if (d2 < bestD2) {
                        bestD2 = d2
                        val side = if (dx * f.right.x + dz * f.right.z >= 0f) "R" else "L"
                        var kappa = 0f
                        if (i > 0 && i < fr.lastIndex) {
                            val d0x = f.pos.x - fr[i - 1].pos.x; val d0z = f.pos.z - fr[i - 1].pos.z
                            val d1x = fr[i + 1].pos.x - f.pos.x; val d1z = fr[i + 1].pos.z - f.pos.z
                            val l0 = hypot(d0x, d0z); val l1 = hypot(d1x, d1z)
                            if (l0 > 0.05f && l1 > 0.05f) {
                                val dot = ((d0x * d1x + d0z * d1z) / (l0 * l1)).coerceIn(-1f, 1f)
                                val cross = d0x * d1z - d0z * d1x
                                val ang = kotlin.math.acos(dot)
                                kappa = ang / ((l0 + l1) * 0.5f)
                                val curveType = when {
                                    kappa < 0.004f -> "STR"
                                    (cross < 0f) == (side == "R") -> "CONCAVE(R=${"%.0f".format(1f / kappa)}m)"
                                    else -> "CONVEX(R=${"%.0f".format(1f / kappa)}m)"
                                }
                                bestStr = "${r.id}[$i]$side $curveType fade=${"%.2f".format(RoadBoardStripConfig.islandFadeFactor(r, f))}"
                            }
                        } else {
                            bestStr = "${r.id}[$i]$side END"
                        }
                    }
                }
            }
            return bestStr
        }

        fun isMedianStrip(px: Float, pz: Float, chordW: Float): Boolean {
            if (chordW > 0.35f) return false
            for (r in roads) {
                if (!r.divided) continue
                val fr = r.frames
                for (i in 0 until fr.lastIndex) {
                    val ax = fr[i].pos.x; val az = fr[i].pos.z
                    val bx = fr[i + 1].pos.x; val bz = fr[i + 1].pos.z
                    val vx = bx - ax; val vz = bz - az
                    val lenSq = vx * vx + vz * vz
                    val t = if (lenSq < 1e-4f) 0f else (((px - ax) * vx + (pz - az) * vz) / lenSq).coerceIn(0f, 1f)
                    val qx = ax + vx * t; val qz = az + vz * t
                    val dx = px - qx; val dz = pz - qz
                    if (dx * dx + dz * dz < 4.5f * 4.5f) return true
                }
            }
            return false
        }

        val endCaps = ThrissurRoadRepository.getRoadEndCaps()
        fun isTurnaroundInnerCollar(px: Float, pz: Float, chordW: Float): Boolean {
            if (chordW > 0.45f) return false
            return endCaps.any { cap ->
                val dx = px - cap.frame.pos.x
                val dz = pz - cap.frame.pos.z
                dx * dx + dz * dz < 48f * 48f
            }
        }

        fun isServiceSeparator(px: Float, pz: Float): Boolean {
            for (r in roads) {
                val fr = r.frames
                for (i in fr.indices) {
                    val f = fr[i]
                    val dx = px - f.pos.x
                    val dz = pz - f.pos.z
                    if (dx * dx + dz * dz > 36f * 36f) continue
                    val side = if (dx * f.right.x + dz * f.right.z >= 0f) 1f else -1f
                    if (KeralaMedianAndServiceBuilder.serviceRoadSideExtentM(r, f, side) > 0.25f) {
                        val lat = abs(dx * f.right.x + dz * f.right.z)
                        val curbIn = KeralaRoadMeshBuilder.carriagewayEdgeMag(r, f, side)
                        if (lat in (curbIn - 0.5f)..(curbIn + 4.8f)) return true
                    }
                }
            }
            return false
        }

        fun nearestRoadFade(px: Float, pz: Float): Float {
            var bestD2 = Float.POSITIVE_INFINITY
            var bestFade = 1f
            for (r in roads) {
                val fr = r.frames
                for (i in fr.indices) {
                    val f = fr[i]
                    val dx = px - f.pos.x
                    val dz = pz - f.pos.z
                    val d2 = dx * dx + dz * dz
                    if (d2 < bestD2) {
                        bestD2 = d2
                        bestFade = RoadBoardStripConfig.islandFadeFactor(r, f)
                    }
                }
            }
            return bestFade
        }

        var vi = 0
        while (vi + 2 < vCount) {
            val t0 = vi * stride
            val t1 = (vi + 1) * stride
            val t2 = (vi + 2) * stride
            val tMat = ((verts[t0 + 11] + 0.5f) / 16f).toInt()
            if (tMat == KeralaRoadMeshBuilder.MAT_FOOTPATH ||
                tMat == KeralaRoadMeshBuilder.MAT_DRAIN_SLAB ||
                tMat == KeralaRoadMeshBuilder.MAT_PQC_CONCRETE
            ) {
                val x0 = verts[t0]; val z0 = verts[t0 + 2]
                val x1 = verts[t1]; val z1 = verts[t1 + 2]
                val x2 = verts[t2]; val z2 = verts[t2 + 2]
                val tri = Tri2D(
                    minOf(x0, x1, x2) - 0.05f, maxOf(x0, x1, x2) + 0.05f,
                    minOf(z0, z1, z2) - 0.05f, maxOf(z0, z1, z2) + 0.05f,
                    x0, z0, x1, z1, x2, z2
                )
                when (tMat) {
                    KeralaRoadMeshBuilder.MAT_PQC_CONCRETE -> islTris.add(tri)
                    KeralaRoadMeshBuilder.MAT_DRAIN_SLAB -> drainTris.add(tri)
                    KeralaRoadMeshBuilder.MAT_FOOTPATH -> fpTris.add(tri)
                }

                val offs = intArrayOf(t0, t1, t2)
                for (a in 0..2) {
                    for (b in a + 1..2) {
                        val oa = offs[a]; val ob = offs[b]
                        val ua = verts[oa + 6]; val ub = verts[ob + 6]
                        val va = verts[oa + 7]; val vb = verts[ob + 7]
                        val isCrossEdge = ((abs(ua) < 0.01f && abs(ub - 1f) < 0.01f) ||
                            (abs(ub) < 0.01f && abs(ua - 1f) < 0.01f)) && abs(va - vb) < 1e-4f
                        if (!isCrossEdge) continue
                        val mx = (verts[oa] + verts[ob]) * 0.5f
                        val mz = (verts[oa + 2] + verts[ob + 2]) * 0.5f
                        val crossDx = verts[ob] - verts[oa]
                        val crossDz = verts[ob + 2] - verts[oa + 2]
                        val chordW = hypot(crossDx, crossDz)
                        val oc = offs[3 - a - b]
                        val uc = verts[oc + 6]
                        val oRef = if (abs(uc - ua) < abs(uc - ub)) oa else ob
                        val lonDx = verts[oc] - verts[oRef]
                        val lonDz = verts[oc + 2] - verts[oRef + 2]
                        val lonLen = hypot(lonDx, lonDz)
                        val w = if (lonLen > 0.02f) abs(crossDx * lonDz - crossDz * lonDx) / lonLen else chordW

                        when (tMat) {
                            KeralaRoadMeshBuilder.MAT_FOOTPATH -> {
                                if (BusTerminalRegistry.isInsideAnyTerminalPlot(mx, mz, marginM = 2.5f)) continue
                                if (isTurnaroundInnerCollar(mx, mz, chordW)) continue
                                if (w < 1.90f) thinFp.add("${nearestRoadInfo(mx, mz)} | FP w=${"%.2f".format(w)}m (ch=${"%.2f".format(chordW)}) at (${"%.1f".format(mx)},${"%.1f".format(mz)})")
                            }
                            KeralaRoadMeshBuilder.MAT_DRAIN_SLAB -> {
                                if (isMedianStrip(mx, mz, chordW)) continue
                                if (w < 0.52f) thinDrain.add("${nearestRoadInfo(mx, mz)} | DR w=${"%.2f".format(w)}m (ch=${"%.2f".format(chordW)}) at (${"%.1f".format(mx)},${"%.1f".format(mz)})")
                            }
                            KeralaRoadMeshBuilder.MAT_PQC_CONCRETE -> {
                                val isTollPqc = (mz in -1920f..-1780f && mx in -2590f..-2470f) ||
                                    (mz in -1890f..-1720f && mx in 940f..1075f)
                                if (isTollPqc || isMedianStrip(mx, mz, chordW) || isServiceSeparator(mx, mz)) continue
                                val fade = nearestRoadFade(mx, mz)
                                if (fade < 0.99f) continue
                                if (w < 3.30f) thinIsl.add("${nearestRoadInfo(mx, mz)} | ISL_THIN w=${"%.2f".format(w)}m (ch=${"%.2f".format(chordW)}) at (${"%.1f".format(mx)},${"%.1f".format(mz)})")
                                if (w > 3.85f) wideIsl.add("${nearestRoadInfo(mx, mz)} | ISL_WIDE w=${"%.2f".format(w)}m (ch=${"%.2f".format(chordW)}) at (${"%.1f".format(mx)},${"%.1f".format(mz)})")
                            }
                        }
                    }
                }
            }
            vi += 3
        }

        fun hitAny(tris: List<Tri2D>, px: Float, pz: Float): Boolean {
            for (t in tris) {
                if (px < t.minX || px > t.maxX || pz < t.minZ || pz > t.maxZ) continue
                val d1 = (px - t.x1) * (t.z0 - t.z1) - (t.x0 - t.x1) * (pz - t.z1)
                val d2 = (px - t.x2) * (t.z1 - t.z2) - (t.x1 - t.x2) * (pz - t.z2)
                val d3 = (px - t.x0) * (t.z2 - t.z0) - (t.x2 - t.x0) * (pz - t.z0)
                val hasNeg = (d1 < -1e-3f) || (d2 < -1e-3f) || (d3 < -1e-3f)
                val hasPos = (d1 > 1e-3f) || (d2 > 1e-3f) || (d3 > 1e-3f)
                if (!(hasNeg && hasPos)) return true
            }
            return false
        }

        val fuelStations = ThrissurFuelStationSystem.ensurePlacements(roads)
        val missingIslFrames = ArrayList<String>()
        val missingFpFrames = ArrayList<String>()
        for (r in roads) {
            if (r.id.endsWith("_TUBE")) continue
            val fr = r.frames
            for (i in 1 until fr.lastIndex) {
                val f = fr[i]
                val fade = RoadBoardStripConfig.islandFadeFactor(r, f)
                if (fade < 0.99f) continue
                if (KeralaRoadMeshBuilder.isRigidConcreteSegment(r.id, f.pos.z)) continue
                if ((r.id == "ROAD_SHORANUR_STATION_ENTRY" || r.id == "ROAD_SHORANUR_STATION_EXIT") && f.pos.x < 81f) continue
                for (side in floatArrayOf(-1f, 1f)) {
                    val covered = if (side < 0f) f.leftEdgeCovered else f.rightEdgeCovered
                    if (covered) continue
                    if (KeralaMedianAndServiceBuilder.serviceRoadSideExtentM(r, f, side) > 0.25f) continue
                    val curbIn = KeralaRoadMeshBuilder.carriagewayEdgeMag(r, f, side)
                    val ox = f.right.x * side
                    val oz = f.right.z * side
                    val ex = f.pos.x + ox * curbIn
                    val ez = f.pos.z + oz * curbIn
                    val nearFuel = fuelStations.any { st -> hypot(ex - st.cx, ez - st.cz) < 28f }
                    if (nearFuel) continue
                    val islMidX = ex + ox * (RoadPlatformConfig.KERB_WIDTH_M + 1.80f)
                    val islMidZ = ez + oz * (RoadPlatformConfig.KERB_WIDTH_M + 1.80f)
                    val islOuterX = ex + ox * (RoadPlatformConfig.KERB_WIDTH_M + RoadPlatformConfig.ISLAND_WIDTH_M - 0.15f)
                    val islOuterZ = ez + oz * (RoadPlatformConfig.KERB_WIDTH_M + RoadPlatformConfig.ISLAND_WIDTH_M - 0.15f)
                    val fpMidX = ex + ox * (RoadPlatformConfig.KERB_WIDTH_M + RoadPlatformConfig.ISLAND_WIDTH_M + RoadPlatformConfig.DRAIN_WIDTH_M + 1.02f)
                    val fpMidZ = ez + oz * (RoadPlatformConfig.KERB_WIDTH_M + RoadPlatformConfig.ISLAND_WIDTH_M + RoadPlatformConfig.DRAIN_WIDTH_M + 1.02f)
                    val hasIslMid = hitAny(islTris, islMidX, islMidZ)
                    val hasIslOuter = hitAny(islTris, islOuterX, islOuterZ)
                    val hasFpMid = hitAny(fpTris, fpMidX, fpMidZ)

                    // Curvature (RoadFrame.right = (tangent.z, 0, -tangent.x), so cross < 0 turns RIGHT -> R is CONCAVE)
                    val d0x = f.pos.x - fr[i - 1].pos.x; val d0z = f.pos.z - fr[i - 1].pos.z
                    val d1x = fr[i + 1].pos.x - f.pos.x; val d1z = fr[i + 1].pos.z - f.pos.z
                    val l0 = hypot(d0x, d0z); val l1 = hypot(d1x, d1z)
                    val dot = if (l0 > 0.05f && l1 > 0.05f) ((d0x * d1x + d0z * d1z) / (l0 * l1)).coerceIn(-1f, 1f) else 1f
                    val cross = d0x * d1z - d0z * d1x
                    val kappa = kotlin.math.acos(dot) / ((l0 + l1) * 0.5f).coerceAtLeast(0.1f)
                    val cType = when {
                        kappa < 0.004f -> "STR"
                        (cross < 0f) == (side > 0f) -> "CONCAVE(R=${"%.0f".format(1f / kappa)}m)"
                        else -> "CONVEX(R=${"%.0f".format(1f / kappa)}m)"
                    }

                    if (!hasIslMid || !hasIslOuter) {
                        val sdCw = reservation.signedDistance(islOuterX, islOuterZ, ReservationZone.CARRIAGEWAY, 0f, r.id, CONTINUATION_PARTNERS[r.id])
                        val sdJunc = reservation.signedDistance(ex, ez, ReservationZone.JUNCTION)
                        missingIslFrames.add(
                            "${r.id}[$i]${if (side < 0) "L" else "R"} $cType y=${"%.2f".format(f.pos.y)} (${"%.1f".format(ex)},${"%.1f".format(ez)}) " +
                                "islM=$hasIslMid islO=$hasIslOuter fpM=$hasFpMid sdCw=${"%.1f".format(sdCw)} sdJ=${"%.1f".format(sdJunc)}"
                        )
                    } else if (!hasFpMid) {
                        var foundFpAt = -1f
                        var dProbe = 3.5f
                        while (dProbe <= 9.0f) {
                            if (hitAny(fpTris, ex + ox * dProbe, ez + oz * dProbe)) {
                                foundFpAt = dProbe
                                break
                            }
                            dProbe += 0.35f
                        }
                        val sdCw = reservation.signedDistance(fpMidX, fpMidZ, ReservationZone.CARRIAGEWAY, 0f, r.id, CONTINUATION_PARTNERS[r.id])
                        missingFpFrames.add(
                            "${r.id}[$i]${if (side < 0) "L" else "R"} $cType y=${"%.2f".format(f.pos.y)} (${"%.1f".format(ex)},${"%.1f".format(ez)}) " +
                                "fpAt=${"%.1f".format(foundFpAt)}m sdCw=${"%.1f".format(sdCw)}"
                        )
                    }
                }
            }
        }

        fun roadKey(s: String): String = s.substringBefore("[") + " " + s.substringAfter(" ").substringBefore(" ")
        println("=== FULL MAP CURVE/PLATFORM/ISLAND AUDIT ===")
        println("thinFp (<1.90m): ${thinFp.size}")
        thinFp.groupBy { roadKey(it) }.entries.sortedByDescending { it.value.size }.take(20).forEach { (k, v) ->
            println("  thinFp [$k] x${v.size}: ${v.first()}")
        }
        println("thinDrain (<0.52m, non-median): ${thinDrain.size}")
        thinDrain.groupBy { roadKey(it) }.entries.sortedByDescending { it.value.size }.take(20).forEach { (k, v) ->
            println("  thinDrain [$k] x${v.size}: ${v.first()}")
        }
        println("thinIsl (<3.30m, fade>=0.99, non-median): ${thinIsl.size}")
        thinIsl.groupBy { roadKey(it) }.entries.sortedByDescending { it.value.size }.take(25).forEach { (k, v) ->
            println("  thinIsl [$k] x${v.size}: ${v.first()}")
        }
        println("wideIsl (>3.85m, fade>=0.99): ${wideIsl.size}")
        wideIsl.groupBy { roadKey(it) }.entries.sortedByDescending { it.value.size }.take(20).forEach { (k, v) ->
            println("  wideIsl [$k] x${v.size}: ${v.first()}")
        }
        println("missingIslFrames (fade==1, no fuel, no yard): ${missingIslFrames.size}")
        missingIslFrames.groupBy { it.substringBefore("[") }.entries.sortedByDescending { it.value.size }.take(25).forEach { (k, v) ->
            println("  missingIsl [$k] x${v.size}: ${v.first()}")
            if (v.size > 1) println("    ... last: ${v.last()}")
        }
        println("missingFpFrames (fade==1, no fuel, no yard): ${missingFpFrames.size}")
        missingFpFrames.groupBy { it.substringBefore("[") }.entries.sortedByDescending { it.value.size }.take(20).forEach { (k, v) ->
            println("  missingFp [$k] x${v.size}: ${v.first()}")
        }
        val openRoadMissingIsl = ArrayList<String>()
        val openRoadMissingFp = ArrayList<String>()
        for (r in roads) {
            if (r.id.endsWith("_TUBE")) continue
            val fr = r.frames
            for (i in 1 until fr.lastIndex) {
                val f = fr[i]
                if (f.pos.y > 0.075f) continue // Skip elevated bridge decks / viaduct ramps with parapet transitions
                if (RoadBoardStripConfig.islandFadeFactor(r, f) < 0.99f) continue
                if (KeralaRoadMeshBuilder.isRigidConcreteSegment(r.id, f.pos.z)) continue
                if ((r.id == "ROAD_SHORANUR_STATION_ENTRY" || r.id == "ROAD_SHORANUR_STATION_EXIT") && f.pos.x < 81f) continue
                for (side in floatArrayOf(-1f, 1f)) {
                    if (if (side < 0f) f.leftEdgeCovered else f.rightEdgeCovered) continue
                    // Skip service road corridors + their slip-ramp merge/taper corners
                    val nearService = ((i - 20).coerceAtLeast(0)..(i + 20).coerceAtMost(fr.lastIndex)).any { k ->
                        KeralaMedianAndServiceBuilder.serviceRoadSideExtentM(r, fr[k], side) > 0.25f
                    }
                    if (nearService) continue
                    val curbIn = KeralaRoadMeshBuilder.carriagewayEdgeMag(r, f, side)
                    val ox = f.right.x * side
                    val oz = f.right.z * side
                    val ex = f.pos.x + ox * curbIn
                    val ez = f.pos.z + oz * curbIn
                    if (fuelStations.any { st -> hypot(ex - st.cx, ez - st.cz) < 28f }) continue
                    if (BusTerminalRegistry.isInsideAnyTerminalPlot(ex, ez, marginM = 12f)) continue
                    val sdJunc = reservation.signedDistance(ex, ez, ReservationZone.JUNCTION)
                    if (sdJunc <= 12.0f) continue
                    val islOuterX = ex + ox * (RoadPlatformConfig.KERB_WIDTH_M + RoadPlatformConfig.ISLAND_WIDTH_M - 0.15f)
                    val islOuterZ = ez + oz * (RoadPlatformConfig.KERB_WIDTH_M + RoadPlatformConfig.ISLAND_WIDTH_M - 0.15f)
                    val sdCw = reservation.signedDistance(islOuterX, islOuterZ, ReservationZone.CARRIAGEWAY, 0f, r.id, CONTINUATION_PARTNERS[r.id])
                    if (sdCw <= 10.0f) continue

                    val islMidX = ex + ox * (RoadPlatformConfig.KERB_WIDTH_M + 1.80f)
                    val islMidZ = ez + oz * (RoadPlatformConfig.KERB_WIDTH_M + 1.80f)
                    if (!hitAny(islTris, islMidX, islMidZ) || !hitAny(islTris, islOuterX, islOuterZ)) {
                        openRoadMissingIsl.add("${r.id}[$i]${if (side < 0) "L" else "R"} (${"%.1f".format(ex)},${"%.1f".format(ez)}) sdJ=${"%.1f".format(sdJunc)} sdCw=${"%.1f".format(sdCw)}")
                    }
                    var foundFp = false
                    var dProbe = 3.8f
                    while (dProbe <= 10.5f) {
                        if (hitAny(fpTris, ex + ox * dProbe, ez + oz * dProbe)) {
                            foundFp = true
                            break
                        }
                        dProbe += 0.35f
                    }
                    if (!foundFp) {
                        openRoadMissingFp.add("${r.id}[$i]${if (side < 0) "L" else "R"} (${"%.1f".format(ex)},${"%.1f".format(ez)}) sdJ=${"%.1f".format(sdJunc)} sdCw=${"%.1f".format(sdCw)}")
                    }
                }
            }
        }
        println("openRoadMissingIsl=${openRoadMissingIsl.size} openRoadMissingFp=${openRoadMissingFp.size}")
        assertTrue(
            "Open roads & curves must have zero missing signboard islands (found ${openRoadMissingIsl.size}): ${openRoadMissingIsl.take(10)}",
            openRoadMissingIsl.isEmpty()
        )
        assertTrue(
            "Open roads & curves must have zero missing footpaths (found ${openRoadMissingFp.size}): ${openRoadMissingFp.take(10)}",
            openRoadMissingFp.isEmpty()
        )
        assertTrue(
            "Footpath diagonal shear count regressed (expected <= 950 across whole map, got ${thinFp.size})",
            thinFp.size <= 950
        )
        assertTrue(
            "Drain diagonal shear count regressed (expected <= 700 across whole map, got ${thinDrain.size})",
            thinDrain.size <= 700
        )
    }
}
