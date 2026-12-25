package com.bharatbussim.game.scenery

import com.bharatbussim.game.model.BusTerminalRegistry
import com.bharatbussim.game.model.BusTerminalSpec
import com.bharatbussim.game.model.CircleObstacleInput
import com.bharatbussim.game.model.ImpactMaterial
import com.bharatbussim.game.model.ObbObstacleInput
import com.bharatbussim.game.model.TerminalRoutePathfinder
import com.bharatbussim.game.model.ThrissurCollisionSystem
import com.bharatbussim.game.model.ThrissurOsmRoad
import com.bharatbussim.game.model.ThrissurRoadRepository
import com.bharatbussim.game.model.Vec3
import com.bharatbussim.game.scenery.signs.KeralaScenerySignBaker
import com.bharatbussim.game.scenery.signs.SignAtlasLayers
import com.bharatbussim.game.scenery.terminals.BusTerminalsWorldProvider
import com.bharatbussim.game.ui.KeralaRoadMeshBuilder
import com.bharatbussim.game.ui.KeralaRoadSignPrefabs
import com.bharatbussim.game.ui.ThrissurFuelStationSystem
import com.bharatbussim.game.ui.getRoadSignPostColliders
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.BeforeClass
import org.junit.Test
import java.io.File
import java.util.Locale
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.floor
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin

/**
 * Comprehensive verification & Ultra performance profiling suite for all 7 Thrissur District Bus Terminals:
 * 1. Triprayar Bus Stand
 * 2. Chavakkad Bus Stand
 * 3. Chalakudy Bus Stand
 * 4. Guruvayur Bus Stand
 * 5. Sakthan Thampuran Bus Stand (Thrissur)
 * 6. Vadakke Bus Stand (Thrissur)
 * 7. Shoranur Bus Stand
 */
class BusTerminalsValidationTest {

    companion object {
        private lateinit var roads: List<ThrissurOsmRoad>
        private lateinit var roadById: Map<String, ThrissurOsmRoad>
        private lateinit var builtRoads: KeralaRoadMeshBuilder.BuiltRoadNetwork
        private lateinit var bundle: SceneryContentBundle
        private lateinit var landUseMap: KeralaRoadLandUseMap
        private lateinit var terminals: List<BusTerminalSpec>
        private lateinit var chunkMap: HashMap<Long, ArrayList<SceneryInstance>>
        private lateinit var roadGrid: RoadGraphChunkGrid

        private fun resolveFile(relPath: String): File {
            val candidates = listOf(
                File(relPath),
                File("app/$relPath"),
                File("/app/applet/app/$relPath")
            )
            return candidates.firstOrNull { it.exists() }
                ?: error("Could not locate $relPath")
        }

        private fun packChunk(gx: Int, gz: Int): Long =
            (gx.toLong() shl 32) or (gz.toLong() and 0xFFFFFFFFL)

        @JvmStatic
        @BeforeClass
        fun setUp() {
            val roadJson = resolveFile("src/main/assets/thrissur_osm_roads.json").readText(Charsets.UTF_8)
            roads = ThrissurRoadRepository.loadFromJson(roadJson)
            roadById = roads.associateBy { it.id }
            ThrissurFuelStationSystem.ensurePlacements(roads)
            builtRoads = KeralaRoadMeshBuilder.build(roads)
            bundle = KeralaWorldSceneryProvider.buildContent(roads)
            landUseMap = KeralaRoadLandUseMap.buildOrGet(roads)
            terminals = BusTerminalRegistry.allTerminals()

            val buildingObbs = ArrayList<ObbObstacleInput>(3000)
            buildingObbs.addAll(KeralaWorldSceneryProvider.getBuildingColliders(roads))
            val treeCircles = KeralaWorldSceneryProvider.getPropAndTreeColliders(roads)
            val rawSignPosts = getRoadSignPostColliders(roads)
            val signPostCircles = ArrayList<CircleObstacleInput>(rawSignPosts.size + 32)
            for (p in rawSignPosts) {
                signPostCircles.add(CircleObstacleInput(p.first, p.second, p.third, ImpactMaterial.METAL_SIGN_POLE, "Direction Signboard"))
            }
            ThrissurFuelStationSystem.appendFuelStationColliders(buildingObbs, signPostCircles)
            ThrissurCollisionSystem.rebuild(
                buildingObbs = buildingObbs,
                treeCircles = treeCircles,
                signPostCircles = signPostCircles,
                barrierSegments = builtRoads.corridorBarriers
            )

            chunkMap = HashMap(2048)
            for (inst in bundle.instances) {
                val gx = floor(inst.cx / 100f).toInt()
                val gz = floor(inst.cz / 100f).toInt()
                chunkMap.getOrPut(packChunk(gx, gz)) { ArrayList(32) }.add(inst)
            }
            roadGrid = RoadGraphChunkGrid(chunkSizeM = 100f)
            roadGrid.rebuildFromRoads(roads, corridorPaddingCells = KeralaSceneryGlSystem.CORRIDOR_PADDING_CELLS)
        }
    }

    @Test
    fun validate_allSevenTerminalsMetadataBilingualNamesAndPlots() {
        assertEquals("Expected exactly 12 bus terminals", 12, terminals.size)
        val expectedIds = setOf(
            BusTerminalRegistry.ID_TRIPRAYAR,
            BusTerminalRegistry.ID_CHAVAKKAD,
            BusTerminalRegistry.ID_CHALAKUDY,
            BusTerminalRegistry.ID_GURUVAYUR,
            BusTerminalRegistry.ID_SAKTHAN,
            BusTerminalRegistry.ID_VADAKKE,
            BusTerminalRegistry.ID_SHORANUR,
            BusTerminalRegistry.ID_ANGAMALY,
            BusTerminalRegistry.ID_MUNNAR,
            BusTerminalRegistry.ID_OTTAPALAM,
            BusTerminalRegistry.ID_THIRUVILWAMALA,
            BusTerminalRegistry.ID_PALAKKAD
        )
        assertEquals(expectedIds, terminals.map { it.id }.toSet())

        for (t in terminals) {
            assertTrue("${t.id}: English name missing", t.englishName.isNotBlank())
            assertTrue("${t.id}: Malayalam script missing (${t.malayalamName})", t.malayalamName.any { it.code in 0x0D00..0x0D7F })
            assertTrue("${t.id}: Plot polygon must have >= 4 vertices", t.plotPolygon.size >= 4)
            assertEquals("${t.id}: Exactly ten numbered bays", (1..10).toList(), t.bays.map { it.bayNumber })
            assertTrue("${t.id}: Each bay center belongs to exactly one bay", t.bays.all { bay ->
                t.bays.count { it.contains(bay.cx, bay.cz) } == 1
            })
            assertTrue("${t.id}: Center must be inside plot polygon", t.containsPlotPoint(t.center.x, t.center.z))
            assertTrue("${t.id}: Entry point must be inside or adjacent to plot", t.containsPlotPoint(t.entryPoint.x, t.entryPoint.z, marginM = 8f))
            assertTrue("${t.id}: Exit point must be inside or adjacent to plot", t.containsPlotPoint(t.exitPoint.x, t.exitPoint.z, marginM = 8f))

            // Entry and Exit must be physically separated
            val gateSep = hypot(t.entryPoint.x - t.exitPoint.x, t.entryPoint.z - t.exitPoint.z)
            assertTrue("${t.id}: Entry and Exit must be physically separated >= 20m (got ${gateSep}m)", gateSep >= 20f)
            assertFalse("${t.id}: Entry and Exit roads must be distinct", t.entryRoadId == t.exitRoadId)
            assertNotNull("${t.id}: Entry road ${t.entryRoadId} missing", roadById[t.entryRoadId])
            assertNotNull("${t.id}: Exit road ${t.exitRoadId} missing", roadById[t.exitRoadId])

            // Land-use map must mark terminal site as SPECIAL_TERMINAL
            val lu = landUseMap.queryWorldPoint(t.center.x, t.center.z).type
            assertEquals("${t.id}: Land-use must be SPECIAL_TERMINAL", LandUseSegmentType.SPECIAL_TERMINAL, lu)
        }
    }

    @Test
    fun validate_pairwiseVisualDistinctnessAcrossAllSevenTerminals() {
        val sigs = BusTerminalsWorldProvider.getVisualSignatures()
        assertEquals("Expected visual signatures for all 12 terminals", 12, sigs.size)
        val list = sigs.values.toList()

        // All 7 roof types and palettes must be unique
        assertEquals("All 12 terminals must have distinct roof types", 12, list.map { it.roofType }.toSet().size)
        assertEquals("All 12 terminals must have distinct palettes", 12, list.map { it.paletteId }.toSet().size)

        // All 21 pairs must share zero unique architecture models and zero unique sign layers
        for (i in list.indices) {
            for (j in i + 1 until list.size) {
                val a = list[i]
                val b = list[j]
                val sharedModels = a.uniqueArchModelIds.intersect(b.uniqueArchModelIds)
                assertTrue(
                    "Terminals ${a.terminalId} and ${b.terminalId} must not share arch models: $sharedModels",
                    sharedModels.isEmpty()
                )
                val sharedSigns = a.uniqueSignLayers.intersect(b.uniqueSignLayers)
                assertTrue(
                    "Terminals ${a.terminalId} and ${b.terminalId} must not share unique sign layers: $sharedSigns",
                    sharedSigns.isEmpty()
                )
                val setA = a.uniqueArchModelIds + a.roofType + a.paletteId + a.uniqueSignLayers.map { "sign_$it" }
                val setB = b.uniqueArchModelIds + b.roofType + b.paletteId + b.uniqueSignLayers.map { "sign_$it" }
                val sim = setA.intersect(setB).size.toFloat() / max(1, setA.union(setB).size).toFloat()
                assertTrue("Pair (${a.terminalId}, ${b.terminalId}) similarity $sim > 0.60", sim <= 0.60f)
            }
        }

        // Verify every single sign layer 0..TOTAL_LAYERS-1 has legible non-blank metadata
        assertEquals(SignAtlasLayers.TOTAL_LAYERS, KeralaScenerySignBaker.SIGN_CATALOG.size)
        for (layer in 0 until SignAtlasLayers.TOTAL_LAYERS) {
            val meta = KeralaScenerySignBaker.SIGN_CATALOG[layer]
            assertNotNull("Missing SIGN_CATALOG metadata for layer $layer", meta)
            assertTrue("Sign layer $layer has blank displayText", meta!!.displayText.isNotBlank())
        }
    }

    @Test
    fun validate_hinoRm2DriveThroughCollisionFreeAcrossAllSevenTerminals() {
        val defects = ArrayList<String>()

        for (t in terminals) {
            // 1. Entry gate spawn pose must be 100% collision-free for 12m Hino RM2
            val entryRes = ThrissurCollisionSystem.resolveBusCollision(
                t.entryPoint, t.entryHeadingRad, sin(t.entryHeadingRad) * 4f, cos(t.entryHeadingRad) * 4f
            )
            if (entryRes.hit) {
                defects.add("${t.id} ENTRY hit ${entryRes.obstacleLabel} at (${t.entryPoint.x}, ${t.entryPoint.z})")
            }

            // 2. Exit gate pose must be 100% collision-free
            val exitRes = ThrissurCollisionSystem.resolveBusCollision(
                t.exitPoint, t.exitHeadingRad, sin(t.exitHeadingRad) * 4f, cos(t.exitHeadingRad) * 4f
            )
            if (exitRes.hit) {
                defects.add("${t.id} EXIT hit ${exitRes.obstacleLabel} at (${t.exitPoint.x}, ${t.exitPoint.z})")
            }

            // 3. Every single boarding bay must accept a full 12m Hino RM2 with zero hits
            for (bay in t.bays) {
                val bayPos = Vec3(bay.cx, 0.06f, bay.cz)
                val bayRes = ThrissurCollisionSystem.resolveBusCollision(
                    bayPos, bay.headingRad, sin(bay.headingRad) * 2f, cos(bay.headingRad) * 2f
                )
                if (bayRes.hit) {
                    defects.add("${t.id} BAY ${bay.bayNumber} hit ${bayRes.obstacleLabel} at (${bay.cx}, ${bay.cz})")
                }
            }

            // 4. Entry road centerline & exit road centerline must be completely unobstructed
            for (roadId in listOf(t.entryRoadId, t.exitRoadId)) {
                val road = roadById[roadId] ?: continue
                for (f in road.frames) {
                    val h = atan2(f.tangent.x, f.tangent.z)
                    val res = ThrissurCollisionSystem.resolveBusCollision(f.pos, h, f.tangent.x * 5f, f.tangent.z * 5f)
                    if (res.hit) {
                        defects.add("${t.id} ROAD $roadId hit ${res.obstacleLabel} at (${f.pos.x}, ${f.pos.z})")
                        break
                    }
                }
            }
        }

        // 5. Verify Sakthan Hino RM2 Bay 1 spawn is unobstructed
        val sakthanBay1 = BusTerminalRegistry.findById(BusTerminalRegistry.ID_SAKTHAN)?.bays?.firstOrNull { it.bayNumber == 1 }
        val sakthanSpawn = if (sakthanBay1 != null) Vec3(sakthanBay1.cx, 0.06f, sakthanBay1.cz) else Vec3(-19.75f, 0.06f, -181.5f)
        val spawnRes = ThrissurCollisionSystem.resolveBusCollision(sakthanSpawn, sakthanBay1?.headingRad ?: 0f, 0f, 1f)
        if (spawnRes.hit) {
            defects.add("Sakthan Bay 1 default spawn hit ${spawnRes.obstacleLabel}")
        }

        // 6. Verify Sakthan compound wall is solid when hit
        val wallHit = ThrissurCollisionSystem.resolveBusCollision(
            Vec3(18.0f, 0.06f, -136.0f), 0f, 0f, 5f
        )
        assertTrue("Sakthan compound boundary wall must remain solid", wallHit.hit)

        if (defects.isNotEmpty()) {
            fail("Terminal collision defects (${defects.size}):\n" + defects.joinToString("\n"))
        }
    }

    @Test
    fun palakkadGateAndBayClearanceInBothDirections() {
        for (stand in terminals.filter { it.entryRoadId.startsWith("ROAD_PALAKKAD_") }) {
            fun checkPose(p: Vec3, heading: Float) {
                for (angle in listOf(heading, heading + kotlin.math.PI.toFloat())) {
                    val hit = ThrissurCollisionSystem.resolveBusCollision(p, angle, sin(angle)*3f, cos(angle)*3f)
                    assertFalse("${stand.id} at $p hit ${hit.obstacleLabel}", hit.hit)
                }
            }
            for (gate in listOf(stand.entryRoadId, stand.exitRoadId)) {
                for (f in roadById.getValue(gate).frames)
                    checkPose(f.pos, atan2(f.tangent.x, f.tangent.z))
            }
            for (bay in stand.bays) {
                val point = Vec3(bay.cx, stand.entryPoint.y, bay.cz)
                checkPose(point, bay.headingRad)
            }
        }
    }

    @Test
    fun validate_zeroGenericFillerInsideTerminalPlotsAndValidModels() {
        val modelIds = bundle.assets.keys
        val missingModels = ArrayList<String>()
        val fillerIntrusions = ArrayList<String>()

        for (inst in bundle.instances) {
            if (inst.modelId !in modelIds) {
                missingModels.add("${inst.modelId} at (${inst.cx}, ${inst.cz})")
            }
            val isGenericFiller = inst.modelId.startsWith("bldg_") || inst.modelId.startsWith("flora_")
            if (isGenericFiller) {
                for (t in terminals) {
                    if (t.containsPlotPoint(inst.cx, inst.cz, marginM = -1.0f)) {
                        fillerIntrusions.add("${inst.modelId} inside ${t.id} at (${inst.cx}, ${inst.cz})")
                    }
                }
            }
        }

        assertTrue("Missing terminal/scenery model IDs: ${missingModels.take(10)}", missingModels.isEmpty())
        assertTrue("Generic filler inside terminal plots: ${fillerIntrusions.take(10)}", fillerIntrusions.isEmpty())
    }

    @Test
    fun validate_osmNavigationPathfinderReachesAllSevenTerminals() {
        val sakthanBay1 = BusTerminalRegistry.findById(BusTerminalRegistry.ID_SAKTHAN)?.bays?.firstOrNull { it.bayNumber == 1 }
        val origin = if (sakthanBay1 != null) Vec3(sakthanBay1.cx, 0.06f, sakthanBay1.cz) else Vec3(-19.75f, 0.06f, -181.5f) // Sakthan Bay 1
        for (t in terminals) {
            val route = TerminalRoutePathfinder.computeRoute(roads, origin, t)
            assertEquals(t.id, route.terminalId)
            assertTrue("${t.id}: Route must have >= 2 waypoints", route.points.size >= 2)
            assertTrue("${t.id}: Route distance must be finite", route.totalDistanceM.isFinite())
            val endPt = route.points.last()
            val endErr = hypot(endPt.x - t.entryPoint.x, endPt.z - t.entryPoint.z)
            assertTrue("${t.id}: Route must terminate at entry gate (err=${endErr}m)", endErr <= 5.0f)
        }
    }

    @Test
    fun validate_gateRoadsJoinTheNetworkAndOverlapTheApron() {
        val junctions = ThrissurRoadRepository.getJunctionBellmouths()
        val signs = KeralaRoadSignPrefabs.getOrBuildAllSigns(roads).map { it.id }.toSet()
        for (terminal in terminals) {
            for ((roadId, isEntry) in listOf(terminal.entryRoadId to true, terminal.exitRoadId to false)) {
                val road = roadById.getValue(roadId)
                val gate = if (isEntry) terminal.entryPoint else terminal.exitPoint
                val end = if (isEntry) road.frames.last().pos else road.frames.first().pos
                assertTrue("$roadId must overlap its apron", terminal.containsApronPoint(end.x, end.z))
                assertTrue("$roadId must meet its gate at grade", abs(end.y - gate.y) < 0.001f)
                assertTrue("$roadId must have a public junction", junctions.any {
                    it.branchRoadId == roadId && it.isBranchStart == isEntry
                })
            }
            assertTrue("${terminal.id} needs an approach sign", "terminal_entry_${terminal.id}" in signs)
        }
    }

    @Test
    fun validate_terminalEntryNeverTriggersDistrictBoundaryTurnBack() {
        val endCaps = ThrissurRoadRepository.getRoadEndCaps()
        for (terminal in terminals) {
            val fwdX = sin(terminal.entryHeadingRad)
            val fwdZ = cos(terminal.entryHeadingRad)
            // Sample driving path from 15m before entry gate through 35m inside the apron and across every bay
            val samplePoints = ArrayList<Vec3>()
            var d = -15f
            while (d <= 35f) {
                samplePoints.add(Vec3(terminal.entryPoint.x + fwdX * d, 0.06f, terminal.entryPoint.z + fwdZ * d))
                d += 2.0f
            }
            for (bay in terminal.bays) {
                samplePoints.add(Vec3(bay.cx, 0.06f, bay.cz))
            }
            samplePoints.add(terminal.exitPoint)

            for (pt in samplePoints) {
                if (BusTerminalRegistry.isInsideAnyTerminalPlot(pt.x, pt.z, marginM = 14.0f)) continue
                for (ec in endCaps) {
                    val isTrueDistrictBoundaryEnd =
                        !BusTerminalRegistry.isTerminalGateEndCap(ec.roadId, ec.isStart) &&
                            ((ec.roadId == "ROAD_NH544_KUTHIRAN_EAST_PALAKKAD" && !ec.isStart) ||
                                (ec.roadId == "ROAD_NH544_PALIYEKKARA_TO_CHALAKUDY" && !ec.isStart) ||
                                (ec.roadId == "ROAD_NH66_CHAVAKKAD_TO_TRIPRAYAR" && ec.isStart) ||
                                (ec.roadId == "ROAD_NH66_TRIPRAYAR_TO_KOTTAPURAM" && !ec.isStart) ||
                                (ec.roadId == "ROAD_THRISSUR_TO_SHORANUR" && !ec.isStart) ||
                                (ec.roadId == "ROAD_SAKTHAN_TO_OLLUR" && !ec.isStart))
                    if (!isTrueDistrictBoundaryEnd) continue
                    val dxEc = pt.x - ec.frame.pos.x
                    val dzEc = pt.z - ec.frame.pos.z
                    if (dxEc * dxEc + dzEc * dzEc > 36f * 36f) continue
                    val alongOut = dxEc * ec.outwardDir.x + dzEc * ec.outwardDir.z
                    val latEc = abs(dxEc * ec.frame.right.x + dzEc * ec.frame.right.z)
                    assertFalse(
                        "${terminal.id} point (${pt.x}, ${pt.z}) falsely triggered district boundary turn-back on ${ec.roadId}",
                        latEc <= ec.frame.halfWidthM + 6.5f && alongOut > 11.2f
                    )
                }
            }
        }
    }

    @Test
    fun validate_terminalGateThresholdsAndApronsStayClear() {
        val junctions = ThrissurRoadRepository.getJunctionBellmouths()
        val vertices = builtRoads.vertexFloats
        val stride = KeralaRoadMeshBuilder.FLOATS_PER_VERTEX
        val defects = ArrayList<String>()
        for (terminal in terminals) {
            for (isEntry in listOf(true, false)) {
                val road = roadById.getValue(if (isEntry) terminal.entryRoadId else terminal.exitRoadId)
                val gate = if (isEntry) terminal.entryPoint else terminal.exitPoint
                val heading = if (isEntry) terminal.entryHeadingRad else terminal.exitHeadingRad
                val gateIndex = if (isEntry) road.frames.lastIndex - 1 else 1
                val threshold = road.frames[gateIndex]
                assertTrue("${road.id}: threshold must match the gate", (threshold.pos - gate).lengthXZ() < 0.01f)
                assertTrue("${road.id}: threshold must be level", abs(threshold.pos.y - gate.y) < 0.001f)
                assertTrue("${road.id}: road must be square to the gate",
                    threshold.tangent.dotXZ(Vec3(sin(heading), 0f, cos(heading))) > 0.999f)
                assertTrue("${road.id}: expected >=10m of pavement between the widened gate pillars",
                    threshold.halfWidthM in 5.05f..5.15f)
                val outside = if (isEntry) gateIndex - 1 else gateIndex + 1
                val gateApproach = road.frames[outside]
                assertTrue("${road.id}: the approach surface must meet the apron at grade",
                    abs(gateApproach.pos.y - gate.y) < 0.001f)
                val approachDirection = (threshold.pos - gateApproach.pos).normalizedXZ()
                val nextOutside = road.frames[outside + if (isEntry) -1 else 1]
                val beforeApproach = (gateApproach.pos - nextOutside.pos).normalizedXZ()
                assertTrue("${road.id}: the gate approach must have a gradual change in direction",
                    approachDirection.dotXZ(beforeApproach) > 0.94f)
                val crossingStarts = BooleanArray(2)
                val crossingEnds = BooleanArray(2)
                val inward = approachDirection
                for (i in vertices.indices step stride) {
                    val dx = vertices[i] - gate.x
                    val dz = vertices[i + 2] - gate.z
                    if (dx * dx + dz * dz > 36f) continue
                    val mat = kotlin.math.floor((vertices[i + 11] + 0.5f) / 16f).toInt()
                    if (mat != KeralaRoadMeshBuilder.MAT_FOOTPATH || abs(vertices[i + 1] - gate.y) > 0.02f) continue
                    val longitudinal = -(dx * inward.x + dz * inward.z)
                    val lateral = dx * threshold.right.x + dz * threshold.right.z
                    if (abs(lateral) < threshold.halfWidthM - 0.025f) continue
                    val side = if (lateral < 0f) 0 else 1
                    if (abs(longitudinal) < 0.025f && abs(lateral) <= threshold.halfWidthM + 0.025f) crossingStarts[side] = true
                    if (abs(longitudinal - KeralaRoadMeshBuilder.TERMINAL_FOOTPATH_CROSSING_M) < 0.06f) crossingEnds[side] = true
                }
                assertTrue("${road.id}: the platforms must join a flush crossing at the terminal gate",
                    crossingStarts.all { it } && crossingEnds.all { it })
                val mouth = junctions.first { it.branchRoadId == road.id && it.isBranchStart == isEntry }
                assertTrue("${road.id}: public junction needs a separate gate approach",
                    abs(threshold.cumulativeDist - mouth.bThroat.cumulativeDist) >= 2.99f)
            }

            // Ignore millimetre-scale boundary error from the rotated terminal meshes.
            val plot = terminal.plotPolygon
            fun wellInside(x: Float, z: Float): Boolean =
                terminal.containsPlotPoint(x, z) &&
                    BusTerminalSpec.distanceSqToPolygonBoundary(x, z, plot) > 0.1f * 0.1f

            val apronDepths = FloatArray(2)
            for (i in vertices.indices step stride) {
                val x = vertices[i]
                val z = vertices[i + 2]
                if (!wellInside(x, z)) continue
                val mat = kotlin.math.floor((vertices[i + 11] + 0.5f) / 16f).toInt()
                // The ghat terrain shares the road VBO. Check the substrate in 3D
                // while retaining the exclusion for pavement and every other surface.
                if ((mat == GhatRelief.MAT_GROUND || mat == 14) && (terminal.entryRoadId.startsWith("ROAD_GHAT_") || terminal.entryRoadId.startsWith("ROAD_PALAKKAD_"))) {
                    val clearance = minOf(terminal.entryPoint.y, terminal.exitPoint.y) - vertices[i + 1]
                    assertTrue("${terminal.id}: terrain must stay below the entire apron", clearance >= .1f)
                    continue
                }
                if (mat == KeralaRoadMeshBuilder.MAT_TERMINAL_THRESHOLD) {
                    var inGateTransition = false
                    val point = Vec3(x, vertices[i + 1], z)
                    for (gateIndex in 0..1) {
                        val entering = gateIndex == 0
                        val gate = if (entering) terminal.entryPoint else terminal.exitPoint
                        val heading = if (entering) terminal.entryHeadingRad else terminal.exitHeadingRad
                        val inward = Vec3(sin(heading), 0f, cos(heading)) * if (entering) 1f else -1f
                        val delta = point - gate
                        val depth = delta.dotXZ(inward)
                        val lateral = abs(delta.dotXZ(Vec3(inward.z, 0f, -inward.x)))
                        if (depth in 0f..(BusTerminalRegistry.GATE_TRANSITION_DEPTH_M + 0.01f) &&
                            lateral <= BusTerminalRegistry.GATE_TRANSITION_HALF_WIDTH_M + 0.01f &&
                            abs(point.y - gate.y) < 0.01f
                        ) {
                            apronDepths[gateIndex] = max(apronDepths[gateIndex], depth)
                            inGateTransition = true
                            break
                        }
                    }
                    if (inGateTransition) continue
                }
                defects.add("${terminal.id}: public road mesh enters the apron at ($x, $z)")
                break
            }
            for (gateIndex in 0..1) {
                if (apronDepths[gateIndex] < BusTerminalRegistry.GATE_TRANSITION_DEPTH_M - 0.01f) {
                    defects.add("${terminal.id}: expected a flush run-in at gate ${gateIndex + 1}")
                }
            }
            for (barrier in builtRoads.corridorBarriers) {
                if (wellInside(barrier.x0, barrier.z0) || wellInside(barrier.x1, barrier.z1) ||
                    wellInside((barrier.x0 + barrier.x1) * 0.5f, (barrier.z0 + barrier.z1) * 0.5f)
                ) {
                    defects.add("${terminal.id}: ${barrier.label} overlaps the apron at (${barrier.x0}, ${barrier.z0})")
                    break
                }
            }
        }
        assertTrue(defects.joinToString("\n"), defects.isEmpty())
    }

    @Test
    fun profile_ultraDrawCallsTrianglesAndGpuBudgetAtAllSevenTerminals() {
        val quality = GraphicsQualityPreset.ULTRA
        val assets = bundle.assets
        val chunksOut = ArrayList<RoadGraphChunkCell>(128)
        val report = StringBuilder("Terminal Ultra Performance Profile (Driver & Chase View):\n")
        val failures = ArrayList<String>()

        for (t in terminals) {
            val fwdX = sin(t.entryHeadingRad)
            val fwdZ = cos(t.entryHeadingRad)
            val rightX = cos(t.entryHeadingRad)
            val rightZ = -sin(t.entryHeadingRad)
            // Profile both Driver view at entry gate & Chase view 12m behind entry gate
            val views = listOf(
                "Driver" to (t.entryPoint.x to t.entryPoint.z),
                "Chase" to (t.entryPoint.x - fwdX * 12f to t.entryPoint.z - fwdZ * 12f)
            )
            for ((viewName, cam) in views) {
                val (camX, camZ) = cam
                roadGrid.queryChunksInRadius(camX, camZ, quality.streamRadiusM, chunksOut)
                val activeCount = min(chunksOut.size, quality.maxActiveChunks)
                val staticMergedChunks = HashSet<String>(32)
                val instancedBuckets = HashSet<String>(64)
                val shadowBuckets = HashSet<String>(64)
                var lod0Trees = 0
                var sceneryTris = 0L
                var shadowTris = 0L

                for (ci in 0 until activeCount) {
                    val c = chunksOut[ci]
                    val key = packChunk(c.cellX, c.cellZ)
                    val list = chunkMap[key] ?: continue
                    for (inst in list) {
                        val asset = assets[inst.modelId] ?: continue
                        val dx = inst.cx - camX
                        val dz = inst.cz - camZ
                        val dist = hypot(dx, dz)
                        if (dist > asset.maxDrawDist * quality.sceneryDrawDistScale) continue
                        val czFwd = dx * fwdX + dz * fwdZ
                        val rad = (asset.halfX * inst.scale).coerceAtLeast(1.5f)
                        if (czFwd < -rad) continue
                        val cxRight = dx * rightX + dz * rightZ
                        if (abs(cxRight) > czFwd * 0.90f + rad + 2.0f) continue

                        if (KeralaSceneryGlSystem.isMergedStaticModel(inst.modelId, asset.atlasGroup)) {
                            staticMergedChunks.add("$key#${asset.atlasGroup.ordinal}")
                            val mesh = if (dist > asset.lod0MaxDist && asset.lod1 != null) asset.lod1!! else asset.lod0
                            sceneryTris += (mesh.indexCount / 3).toLong()
                        } else {
                            var lodTier = when {
                                dist <= asset.lod0MaxDist -> 0
                                dist <= asset.lod1MaxDist -> 1
                                dist <= asset.lod2MaxDist -> 2
                                else -> 3
                            }
                            if (lodTier == 0 && inst.modelId.startsWith("tree_")) {
                                if (lod0Trees >= KeralaSceneryGlSystem.MAX_LOD0_TREES_ULTRA) lodTier = 1 else lod0Trees++
                            }
                            val mesh = when (lodTier) {
                                0 -> asset.lod0
                                1 -> asset.lod1 ?: asset.lod0
                                2 -> asset.lod2 ?: asset.lod1 ?: asset.lod0
                                else -> asset.billboard ?: asset.lod2 ?: asset.lod0
                            }
                            instancedBuckets.add("${asset.id}#$lodTier")
                            sceneryTris += (mesh.indexCount / 3).toLong()
                        }

                        if (dist <= 78f && asset.shadowProxy != null) {
                            shadowBuckets.add(asset.id)
                            shadowTris += (asset.shadowProxy.indexCount / 3).toLong()
                        }
                    }
                }

                val totalDc = 42 + staticMergedChunks.size + instancedBuckets.size + shadowBuckets.size
                val totalTris = 42_000L + sceneryTris + shadowTris
                val estGpuMs = 3.2f + totalDc * 0.036f + (totalTris / 1000f) * 0.042f
                val estFps = (1000f / estGpuMs).coerceAtMost(60.0f)
                report.append(
                    String.format(
                        Locale.US,
                        "  %-28s [%-6s] | chunks=%2d | DC=%3d | TRI=%6d | estGPU=%.2fms | estFPS=%.1f\n",
                        t.id, viewName, activeCount, totalDc, totalTris, estGpuMs, estFps
                    )
                )
                if (activeCount > 24) failures.add("${t.id}[$viewName]: chunks $activeCount > 24")
                if (totalDc > 175) failures.add("${t.id}[$viewName]: DC $totalDc > 175")
                if (totalTris > 155_000L) failures.add("${t.id}[$viewName]: TRI $totalTris > 155000")
                if (estGpuMs > 14.0f) failures.add("${t.id}[$viewName]: estGPU ${estGpuMs}ms > 14ms")
            }
        }
        println(report.toString())
        assertTrue("Ultra performance budget exceeded:\n${failures.joinToString("\n")}", failures.isEmpty())
    }
}
