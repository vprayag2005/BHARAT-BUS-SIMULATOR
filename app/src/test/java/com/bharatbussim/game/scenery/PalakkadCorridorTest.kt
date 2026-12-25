package com.bharatbussim.game.scenery

import com.bharatbussim.game.model.*
import com.bharatbussim.game.ui.DirectionBoardSystem
import org.junit.Assert.*
import org.junit.Test
import kotlin.math.hypot

class PalakkadCorridorTest {

    @Test
    fun palakkadThreeRoutesAreConnectedBidirectionalAndGrounded() {
        val netData = requireNotNull(StartupBinaryCache.loadValidatedPayload(
            null, WorldBakeSerializer.FILE_ROAD_NETWORK, WorldBakeSerializer.VERSION_ROAD_NETWORK,
            WorldBakeSerializer.computeRoadNetworkInputHash(null)))
        val network = WorldBakeSerializer.deserializeRoadNetwork(netData)
        val roads = network.roads
        val byId = roads.associateBy { it.id }

        val palakkadRoads = roads.filter { GhatSurface.palakkad(it.id) }
        assertEquals("Expected 6 Palakkad corridors + 6 terminal spurs", 12, palakkadRoads.size)

        val coreIds = listOf(
            "ROAD_PALAKKAD_SHORANUR_OTTAPALAM",
            "ROAD_PALAKKAD_OTTAPALAM_PIRAYIRI",
            "ROAD_PALAKKAD_PALAKKAD_TOWN",
            "ROAD_PALAKKAD_WADAKKANCHERY_THIRUVILWAMALA",
            "ROAD_PALAKKAD_THIRUVILWAMALA_OTTAPALAM",
            "ROAD_PALAKKAD_KUTHIRAN_PALAKKAD"
        )
        for (id in coreIds) {
            val r = requireNotNull(byId[id]) { "Missing road $id" }
            assertTrue("$id must have frames", r.frames.size >= 10)
            assertFalse("$id must be bidirectional", r.oneWayClockwise)
        }

        fun distXZ(a: Vec3, b: Vec3) = hypot(a.x - b.x, a.z - b.z)
        assertTrue("Shoranur -> Ottapalam seam", distXZ(byId.getValue("ROAD_THRISSUR_TO_SHORANUR").frames.last().pos, byId.getValue("ROAD_PALAKKAD_SHORANUR_OTTAPALAM").frames.first().pos) < 0.5f)
        assertTrue("Ottapalam -> Pirayiri seam", distXZ(byId.getValue("ROAD_PALAKKAD_SHORANUR_OTTAPALAM").frames.last().pos, byId.getValue("ROAD_PALAKKAD_OTTAPALAM_PIRAYIRI").frames.first().pos) < 0.5f)
        assertTrue("Pirayiri -> Palakkad Town seam", distXZ(byId.getValue("ROAD_PALAKKAD_OTTAPALAM_PIRAYIRI").frames.last().pos, byId.getValue("ROAD_PALAKKAD_PALAKKAD_TOWN").frames.first().pos) < 0.5f)

        assertTrue("TVM -> Ottapalam starts at Wadakkanchery->TVM end", distXZ(byId.getValue("ROAD_PALAKKAD_WADAKKANCHERY_THIRUVILWAMALA").frames.last().pos, byId.getValue("ROAD_PALAKKAD_THIRUVILWAMALA_OTTAPALAM").frames.first().pos) < 2.0f)
        assertTrue("TVM -> Ottapalam ends at Ottapalam East Jn", distXZ(byId.getValue("ROAD_PALAKKAD_THIRUVILWAMALA_OTTAPALAM").frames.last().pos, byId.getValue("ROAD_PALAKKAD_OTTAPALAM_PIRAYIRI").frames.first().pos) < 2.0f)
        assertTrue("Kuthiran East -> NH 544 seam", distXZ(byId.getValue("ROAD_NH544_KUTHIRAN_EAST_PALAKKAD").frames.last().pos, byId.getValue("ROAD_PALAKKAD_KUTHIRAN_PALAKKAD").frames.first().pos) < 1.0f)
        assertTrue("NH 544 -> Palakkad West Jn", distXZ(byId.getValue("ROAD_PALAKKAD_KUTHIRAN_PALAKKAD").frames.last().pos, byId.getValue("ROAD_PALAKKAD_PALAKKAD_TOWN").frames.first().pos) < 2.0f)

        val sh22 = byId.getValue("ROAD_THRISSUR_TO_SHORANUR")
        val wad = byId.getValue(coreIds[3]).frames.first().pos
        assertTrue("Branch must sit on SH 22", sh22.frames.minOf { distXZ(it.pos, wad) } < .2f)
        assertTrue("Mayannur crossing northbound", byId.getValue(coreIds[4]).frames.last().tangent.z > .9f)
        assertTrue("Ottapalam east of Shoranur", byId.getValue(coreIds[0]).frames.last().pos.x > 2400f)
        assertTrue("Alathur on NH 544", byId.getValue(coreIds[5]).frames.any {
            distXZ(it.pos, Vec3(6126.7f, 0f, 877.0f)) < 24f
        })
        val caps = network.endCaps.filter { GhatSurface.palakkad(it.roadId) || it.roadId == sh22.id || it.roadId == "ROAD_NH544_KUTHIRAN_EAST_PALAKKAD" }
        assertEquals(listOf(coreIds[2]), caps.map { it.roadId })
        assertFalse(caps.single().isStart)
        val openings = network.bellmouths.filter { GhatSurface.palakkad(it.branchRoadId) }
        assertTrue("Expected >= 8 Palakkad bellmouths, got ${openings.size}", openings.size >= 8)
        for (join in openings) {
            assertTrue("Unaligned junction ${join.branchRoadId}", distXZ(join.tCenter.pos, join.bTip.pos) < .25f)
            assertEquals(join.tCenter.pos.y, join.bTip.pos.y, .05f)
        }
        for (id in coreIds) {
            val road = byId.getValue(id)
            val open = road.frames.filter { !it.leftEdgeCovered && !it.rightEdgeCovered }
            assertTrue(open.isNotEmpty())
            for (f in open) {
                for (side in listOf(-1f, 1f)) {
                    val strip = RoadBoardStripConfig.pavedOuterOffsetM(road, f, side) -
                        RoadBoardStripConfig.curbInnerOffsetM(road, f, side)
                    assertEquals("Raised island missing on $id", RoadBoardStripConfig.CANONICAL_KERB_AND_ISLAND_M, strip, .001f)
                }
                assertTrue("Terrain intrusion on $id", KeralaGroundHeightSampler.sampleTerrainY(f.pos.x,f.pos.z) < f.pos.y)
            }
        }

        // Verify all 12 terminals (9 existing + 3 new Palakkad stands)
        val terminals = network.terminals
        assertEquals(12, terminals.size)
        val byTermId = terminals.associateBy { it.id }
        val newStands = listOf(
            byTermId.getValue(BusTerminalRegistry.ID_OTTAPALAM),
            byTermId.getValue(BusTerminalRegistry.ID_THIRUVILWAMALA),
            byTermId.getValue(BusTerminalRegistry.ID_PALAKKAD)
        )
        assertEquals(3, newStands.map { it.roofType }.toSet().size)
        assertEquals(3, newStands.map { it.paletteId }.toSet().size)

        // Ensure repository & surface are loaded for pathfinding and height tests
        ThrissurRoadRepository.installBakedNetwork(network.bellmouths, network.mergeGores, network.endCaps)
        BusTerminalRegistry.installBakedTerminals(null, network.terminals)
        GhatSurface.install(roads)

        for (st in newStands) {
            assertEquals(10, st.bays.size)
            assertTrue("${st.id} must have Malayalam name", st.malayalamName.any { it.code in 0x0D00..0x0D7F })
            val h = GhatSurface.height(st.entryPoint.x, st.entryPoint.z, st.entryPoint.y)
            assertNotNull("${st.id} must have GhatSurface contact height", h)
            assertEquals(st.entryPoint.y, h!!, 0.25f)
        }

        val shoranur = byTermId.getValue(BusTerminalRegistry.ID_SHORANUR)
        val ottapalam = byTermId.getValue(BusTerminalRegistry.ID_OTTAPALAM)
        val tvm = byTermId.getValue(BusTerminalRegistry.ID_THIRUVILWAMALA)
        val palakkad = byTermId.getValue(BusTerminalRegistry.ID_PALAKKAD)

        // Force each service and verify the actual path crosses its interior
        // in order in both directions, without a straight-line fallback.
        for ((choice, ids) in listOf(
            TerminalRoutePathfinder.Approach.SHORANUR to listOf(0,1,2),
            TerminalRoutePathfinder.Approach.CHELAKKARA to listOf(3,4,1,2),
            TerminalRoutePathfinder.Approach.KUTHIRAN_NH544 to listOf(5,2)
        )) {
            val start = when (choice) {
                TerminalRoutePathfinder.Approach.SHORANUR -> shoranur
                TerminalRoutePathfinder.Approach.CHELAKKARA -> byTermId.getValue(BusTerminalRegistry.ID_VADAKKE)
                TerminalRoutePathfinder.Approach.KUTHIRAN_NH544 -> byTermId.getValue(BusTerminalRegistry.ID_SAKTHAN)
            }
            for ((source, dest) in listOf(start to palakkad, palakkad to start)) {
                val path = TerminalRoutePathfinder.computeRoute(roads, source.exitPoint, dest, choice).points
                var last = -1
                for (i in if (dest == palakkad) ids else ids.reversed()) {
                    val frames = byId.getValue(coreIds[i]).frames
                    val index = path.indexOf(frames[frames.size / 2].pos)
                    assertTrue("$choice ${source.id} to ${dest.id} missed ${coreIds[i]}", index > last)
                    last = index
                }
            }
        }

        for ((from, to) in listOf(
            shoranur to ottapalam,
            ottapalam to palakkad,
            palakkad to shoranur,
            shoranur to tvm,
            tvm to ottapalam,
            ottapalam to tvm,
            tvm to palakkad,
            palakkad to tvm
        )) {
            val nav = TerminalRoutePathfinder.computeRoute(roads, from.exitPoint, to)
            assertTrue("Nav ${from.id} -> ${to.id} must succeed (got ${nav.points.size} pts, ${nav.totalDistanceM}m)", nav.points.size >= 4 && nav.totalDistanceM > 100f)
        }

        // Verify packaged scenery contains all 3 compiled Palakkad stands, buildings, and trees
        val scenData = requireNotNull(StartupBinaryCache.loadValidatedPayload(
            null, WorldBakeSerializer.FILE_WORLD_SCENERY, WorldBakeSerializer.VERSION_WORLD_SCENERY,
            WorldBakeSerializer.computeWorldSceneryInputHash(null)))
        val world = WorldBakeSerializer.deserializeWorldScenery(scenData)
        for (town in listOf("ottapalam", "thiruvilwamala", "palakkad")) {
            for (part in listOf("apron", "platform", "signs", "building", "canopy")) {
                val id = "term_${town}_${part}_v2"
                assertTrue("Missing asset $id", world.assets.containsKey(id))
                assertEquals("Expected single placed $id", 1, world.instances.count { it.modelId == id })
            }
        }
        val pkdBuildings = world.instances.count { it.modelId.startsWith("bldg_") && it.cx > 400f && it.cz > 1500f }
        assertTrue("Expected >= 150 Palakkad town/village buildings, found $pkdBuildings", pkdBuildings >= 150)
        val pkdTrees = world.instances.count { it.modelId.startsWith("tree_") && it.cx > 400f && it.cz > 1500f }
        assertTrue("Expected >= 2500 Palakkad corridor trees, found $pkdTrees", pkdTrees >= 2500)

        // Verify bilingual direction boards exist on Palakkad corridors
        val boards = DirectionBoardSystem.buildAllBoards(roads)
        val pkdBoards = boards.filter { GhatSurface.palakkad(it.roadId) }
        assertTrue("Expected >= 25 Palakkad bilingual direction boards, found ${pkdBoards.size}", pkdBoards.size >= 25)
        assertTrue("Direction boards must include Malayalam script", pkdBoards.any { b ->
            b.rows.any { it.place.malayalam.any { ch -> ch.code in 0x0D00..0x0D7F } }
        })
    }
}
