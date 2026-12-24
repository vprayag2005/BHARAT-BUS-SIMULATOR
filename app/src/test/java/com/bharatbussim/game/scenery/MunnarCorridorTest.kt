package com.bharatbussim.game.scenery

import com.bharatbussim.game.model.*
import com.bharatbussim.game.ui.DirectionBoardSystem
import org.junit.Assert.*
import org.junit.Test
import kotlin.math.abs

class MunnarCorridorTest {
    @Test fun legacyTerrainStaysBelowTheExtensionAndAngamalyApron() {
        val data = requireNotNull(StartupBinaryCache.loadValidatedPayload(
            null, WorldBakeSerializer.FILE_ROAD_NETWORK, WorldBakeSerializer.VERSION_ROAD_NETWORK,
            WorldBakeSerializer.computeRoadNetworkInputHash(null)))
        val network = WorldBakeSerializer.deserializeRoadNetwork(data)
        val roads = network.roads.filter { GhatSurface.regional(it.id) }
        assertEquals(7, roads.size)
        for (road in roads) for (frame in road.frames) {
            for (side in -1..1) {
                val p = frame.pos + frame.right * (side * frame.halfWidthM)
                assertTrue(road.id, KeralaGroundHeightSampler.sampleTerrainY(p.x, p.z) < p.y)
            }
        }
        val entrance = network.terminals.single { it.id == "angamaly_bus_stand" }.entryPoint
        assertTrue(KeralaGroundHeightSampler.sampleTerrainY(entrance.x, entrance.z) < entrance.y)
    }

    @Test fun packagedSceneryContainsBothCompiledStandsAndHighlandTrees() {
        val data = requireNotNull(StartupBinaryCache.loadValidatedPayload(
            null, WorldBakeSerializer.FILE_WORLD_SCENERY, WorldBakeSerializer.VERSION_WORLD_SCENERY,
            WorldBakeSerializer.computeWorldSceneryInputHash(null)))
        val world = WorldBakeSerializer.deserializeWorldScenery(data)
        for (town in listOf("angamaly", "munnar")) {
            for (part in listOf("apron","platform","signs","building","canopy")) {
                val id = "term_${town}_${part}_v2"
                assertTrue(id, world.assets.containsKey(id))
                val placed = world.instances.single { it.modelId == id }
                if (town == "munnar") assertTrue(placed.baseY > 400f)
            }
            val apron = world.instances.single { it.modelId == "term_${town}_apron_v2" }
            for (model in listOf("bldg_mall", "bldg_cinema_theatre", "bldg_food_court")) {
                assertTrue("Missing $model near $town", world.instances.any {
                    it.modelId == model && kotlin.math.hypot(it.cx - apron.cx, it.cz - apron.cz) < 200f
                })
            }
        }
        assertEquals(2, world.instances.count { it.modelId == "bldg_lookout" })
        assertEquals(1, world.instances.count { it.modelId == "bldg_tea_house" })
        assertTrue(world.instances.any { it.modelId.startsWith("bldg_homestead") && it.baseY > 100f })
        assertTrue(world.instances.count { it.modelId.startsWith("tree_") && it.baseY > 100f } > 300)
        val entrance = world.instances.single { it.modelId == "term_munnar_apron_v2" }
        val trees = world.instances.count {
            it.modelId.startsWith("tree_") && it.baseY > 400f &&
                kotlin.math.hypot(it.cx - entrance.cx, it.cz - entrance.cz) < 150f
        }
        assertTrue("Munnar approach lost its woodland ($trees trees)", trees >= 30)
    }

    @Test fun hillPowerAndRetarderAreProgressive() {
        fun run(grade: Float): Float {
            val load = GhatSurface.Load(1f, grade)
            var speed = 105f / 3.6f
            repeat(3600) {
                val previous = speed
                speed = load.driveStep(speed, 1f, .14f + .00045f * speed * speed, 1f/60f)
                assertTrue(abs(previous - speed) < .12f)
            }
            return speed * 3.6f
        }
        val up = run(.08f)
        val flat = run(0f)
        val down = run(-.08f)
        println("Mountain speed at 8% up, level and 8% down = $up, $flat, $down km/h")
        assertTrue(up in 26f..42f && flat in 50f..60f && down in flat..62f)
    }

    @Test fun checkRoadBakeAndBothServiceDirections() {
        val raw = requireNotNull(FastAssetReader.readAssetBytes(null,"thrissur_osm_roads.json"))
        val roads = ThrissurRoadRepository.loadFromJson(raw.toString(Charsets.UTF_8))
        val bytes = requireNotNull(FastAssetReader.readAssetBuffer(null,"baked/"+WorldBakeSerializer.FILE_ROAD_NETWORK,
            java.nio.ByteOrder.LITTLE_ENDIAN))
        val hash = WorldBakeSerializer.computeRoadNetworkInputHash(null)
        val version = WorldBakeSerializer.VERSION_ROAD_NETWORK
        assertNull(StartupBinaryCache.validateAndSlice(bytes,version-1,hash,"old schema"))
        assertNull(StartupBinaryCache.validateAndSlice(bytes,version,ByteArray(32),"old inputs"))
        val payload = requireNotNull(StartupBinaryCache.validateAndSlice(bytes,version,hash,"packaged"))
        val bundle = WorldBakeSerializer.deserializeRoadNetwork(payload)
        val byId = bundle.roads.associateBy { it.id }
        for (id in listOf("ROAD_GHAT_CONNECTOR", "ROAD_GHAT_NH85")) {
            val road = byId.getValue(id)
            assertTrue(id, road.lanes == 2 && !road.divided && !road.oneWayClockwise)
            assertTrue(id, road.frames.filter { it.cumulativeDist > 180f }.all { it.medianHalfWidthM == 0f })
        }
        val hill = byId.getValue("ROAD_GHAT_NH85").frames.zipWithNext().first { (a,b) ->
            a.cumulativeDist > 5000f && b.pos.y - a.pos.y > .04f
        }.let { (a,b) -> a.copy(pos=(a.pos + b.pos)*.5f) }
        val heading = kotlin.math.atan2(hill.tangent.x, hill.tangent.z)
        val up = requireNotNull(GhatSurface.load(hill.pos, heading))
        val down = requireNotNull(GhatSurface.load(hill.pos, heading + Math.PI.toFloat()))
        assertTrue(up.grade > 0f)
        assertEquals(up.grade, -down.grade, .001f)
        assertNull(GhatSurface.load(byId.getValue("ROAD_GHAT_NH544").frames.first().pos, 0f))

        val boards = DirectionBoardSystem.buildAllBoards(roads, bundle.bellmouths)
        println("Board counts by road = " + boards.groupingBy { it.roadId }.eachCount())
        val welcome = boards.single { b -> b.rows.any { it.place.english == "Welcome to Munnar" } }
        assertEquals("ROAD_GHAT_NH85", welcome.roadId)
        assertEquals("NH 85", welcome.headerText)
        assertTrue(welcome.emitPillars && welcome.travelDir == 1 && welcome.distAlongM in 3760f..4050f)
        val f = byId.getValue(welcome.roadId).frames[welcome.segmentIndex]
        fun offset(x: Float,z: Float) = (x - f.pos.x)*f.right.x + (z - f.pos.z)*f.right.z
        assertTrue(offset(welcome.pillar1X,welcome.pillar1Z) < -f.halfWidthM)
        assertTrue(offset(welcome.pillar2X,welcome.pillar2Z) > f.halfWidthM)
        for (board in boards) {
            if (board.headerText.isNotEmpty()) {
                assertTrue(board.headerText, board.headerText in setOf("NH 544","NH 66","NH 85"))
                assertTrue(board.roadId.contains(board.headerText.replace(" ","")))
            }
            if (GhatSurface.regional(board.roadId))
                assertFalse(board.rows.any { it.place.english in setOf("Palakkad","Swaraj Round","Mannuthy","Kochi") })
        }
        for (r in roads.filter { GhatSurface.regional(it.id) }) {
            assertEquals(r.frames,byId.getValue(r.id).frames)
            for ((a,b) in r.frames.zipWithNext()) {
                assertTrue(r.id,abs(b.pos.y-a.pos.y) <= .09f*(b.pos-a.pos).lengthXZ()+.003f)
                assertEquals(a.pos.y,requireNotNull(GhatSurface.height(a.pos.x,a.pos.z,a.pos.y)),.04f)
            }
        }
        for ((a,b) in ThrissurRoadRepository.getContinuationPairs().filter { GhatSurface.regional(it.second) }) {
            val left = byId.getValue(a).frames.last()
            val right = byId.getValue(b).frames.first()
            assertEquals(left.pos,right.pos)
            assertEquals(left.tangent,right.tangent)
            assertEquals(left.halfWidthM,right.halfWidthM,0.001f)
            assertFalse(bundle.endCaps.any { it.roadId == a && !it.isStart })
        }
        val stands = bundle.terminals.filter { GhatSurface.regional(it.entryRoadId) }
        assertEquals(2,stands.size)
        for (stand in stands) {
            assertTrue(bundle.bellmouths.any { it.branchRoadId == stand.entryRoadId && it.isBranchStart })
            assertTrue(bundle.bellmouths.any { it.branchRoadId == stand.exitRoadId && !it.isBranchStart })
            assertFalse(bundle.endCaps.any { it.roadId == stand.entryRoadId || it.roadId == stand.exitRoadId })
            val other = stands.single { it != stand }
            val path = TerminalRoutePathfinder.computeRoute(bundle.roads,stand.exitPoint,other)
            assertTrue(path.totalDistanceM in 35000f..39000f)
            assertTrue(path.points.size > 6000)
            assertTrue((path.points.last()-other.entryPoint).lengthXZ() < 3f)
            assertTrue(path.points.zipWithNext().all { (a,b) -> (b-a).lengthXZ() < 20f })
        }
    }
}
