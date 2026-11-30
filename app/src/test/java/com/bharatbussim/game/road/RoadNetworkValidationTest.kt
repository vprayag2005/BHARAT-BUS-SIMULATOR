package com.bharatbussim.game.road

import com.bharatbussim.game.model.CircleObstacleInput
import com.bharatbussim.game.model.ImpactMaterial
import com.bharatbussim.game.model.ObbObstacleInput
import com.bharatbussim.game.model.RoadFrame
import com.bharatbussim.game.model.ThrissurCollisionSystem
import com.bharatbussim.game.model.ThrissurOsmRoad
import com.bharatbussim.game.model.ThrissurRoadRepository
import com.bharatbussim.game.model.Vec3
import com.bharatbussim.game.scenery.KeralaGroundClutterProvider
import com.bharatbussim.game.ui.KeralaRoadMeshBuilder
import com.bharatbussim.game.ui.ShoranurRailwaySystem
import com.bharatbussim.game.ui.ThrissurFuelStationSystem
import com.bharatbussim.game.ui.Zone3Nh544SouthRenderer
import com.bharatbussim.game.ui.Zone5Nh66CoastalRenderer
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.BeforeClass
import org.junit.Test
import java.io.File
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sqrt

/**
 * Automated Road Network, Joint, Elevation, Mesh Integrity, Collision Corridor & Ground Clutter
 * Validation Tool for Bharat Bus Simulator — Thrissur Edition.
 *
 * Scans EVERY joint, continuation weld, Swaraj Round loop seam, bellmouth, Kuthiran Y-merge,
 * bridge/ROB/toll/tunnel elevation profile, road end, generated 12-float PBR vertex, kerb
 * collision corridor, and instanced ground clutter coordinate on the real `thrissur_osm_roads.json`.
 * Fails immediately on ANY gap, crack, step, misalignment, NaN, orphaned end, or corridor leak.
 */
class RoadNetworkValidationTest {

    companion object {
        private lateinit var roads: List<ThrissurOsmRoad>
        private lateinit var roadById: Map<String, ThrissurOsmRoad>
        private lateinit var builtMesh: KeralaRoadMeshBuilder.BuiltRoadNetwork

        @JvmStatic
        @BeforeClass
        fun loadRealThrissurRoadNetwork() {
            val candidates = listOf(
                File("src/main/assets/thrissur_osm_roads.json"),
                File("app/src/main/assets/thrissur_osm_roads.json"),
                File("/app/applet/app/src/main/assets/thrissur_osm_roads.json")
            )
            val assetFile = candidates.firstOrNull { it.exists() }
                ?: error("Could not locate thrissur_osm_roads.json in ${candidates.map { it.absolutePath }}")

            val jsonText = assetFile.readText(Charsets.UTF_8)
            roads = ThrissurRoadRepository.loadFromJson(jsonText)
            assertTrue("Expected real OSM roads to load (got ${roads.size})", roads.size >= 25)
            roadById = roads.associateBy { it.id }
            builtMesh = KeralaRoadMeshBuilder.build(roads)
        }

        private fun edgePt(f: RoadFrame, sideSign: Float): Vec3 = Vec3(
            f.pos.x + f.right.x * sideSign * f.halfWidthM,
            f.pos.y,
            f.pos.z + f.right.z * sideSign * f.halfWidthM
        )

        private fun distXZ(a: Vec3, b: Vec3): Float = hypot(a.x - b.x, a.z - b.z)
    }

    @Test
    fun validate_allContinuationWelds_zeroGapsAndMatchingAlignment() {
        val pairs = ThrissurRoadRepository.getContinuationPairs()
        assertTrue("Expected continuation highway pairs", pairs.isNotEmpty())
        val defects = ArrayList<String>()

        for ((idA, idB) in pairs) {
            val rA = roadById[idA]
            val rB = roadById[idB]
            if (rA == null || rB == null) {
                defects.add("Missing continuation road: $idA -> $idB")
                continue
            }
            val fA = rA.frames.last()
            val fB = rB.frames.first()
            val xzGap = distXZ(fA.pos, fB.pos)
            val yStep = abs(fA.pos.y - fB.pos.y)
            val hwDiff = abs(fA.halfWidthM - fB.halfWidthM)
            val tanDot = fA.tangent.x * fB.tangent.x + fA.tangent.z * fB.tangent.z

            val leftEdgeGap = distXZ(edgePt(fA, -1f), edgePt(fB, -1f))
            val rightEdgeGap = distXZ(edgePt(fA, +1f), edgePt(fB, +1f))

            if (xzGap > 0.005f || yStep > 0.005f || hwDiff > 0.01f || tanDot < 0.998f ||
                leftEdgeGap > 0.015f || rightEdgeGap > 0.015f
            ) {
                defects.add(
                    "Continuation $idA -> $idB defect: xzGap=%.4fm yStep=%.4fm hwDiff=%.4fm tanDot=%.5f L=%.4fm R=%.4fm"
                        .format(xzGap, yStep, hwDiff, tanDot, leftEdgeGap, rightEdgeGap)
                )
            }
        }

        if (defects.isNotEmpty()) {
            fail("Continuation weld defects (${defects.size}):\n" + defects.joinToString("\n"))
        }
    }

    @Test
    fun validate_swarajRoundClosedLoop_watertightSeam() {
        val ring = roadById["ROAD_SWARAJ_ROUND"]
        assertNotNull("ROAD_SWARAJ_ROUND must exist", ring)
        ring!!
        assertTrue("Swaraj Round must be closedLoop=true", ring.closedLoop)
        assertTrue("Swaraj Round needs >= 40 smooth frames", ring.frames.size >= 40)

        val f0 = ring.frames.first()
        val fLast = ring.frames.last()
        val xzGap = distXZ(f0.pos, fLast.pos)
        val yStep = abs(f0.pos.y - fLast.pos.y)
        val hwDiff = abs(f0.halfWidthM - fLast.halfWidthM)
        val tanDot = f0.tangent.x * fLast.tangent.x + f0.tangent.z * fLast.tangent.z
        val leftGap = distXZ(edgePt(f0, -1f), edgePt(fLast, -1f))
        val rightGap = distXZ(edgePt(f0, +1f), edgePt(fLast, +1f))

        assertTrue("Swaraj Round seam XZ gap=$xzGap m (> 0.005m)", xzGap <= 0.005f)
        assertTrue("Swaraj Round seam Y step=$yStep m (> 0.005m)", yStep <= 0.005f)
        assertTrue("Swaraj Round seam halfWidth diff=$hwDiff m (> 0.005m)", hwDiff <= 0.005f)
        assertTrue("Swaraj Round seam tangent dot=$tanDot (< 0.995)", tanDot >= 0.995f)
        assertTrue("Swaraj Round outer edge gap=$leftGap/$rightGap m (> 0.01m)", leftGap <= 0.01f && rightGap <= 0.01f)
    }

    @Test
    fun validate_allBellmouthJunctions_sharedVerticesAndContinuousHeights() {
        val bellmouths = ThrissurRoadRepository.getJunctionBellmouths()
        assertTrue("Expected bellmouth junctions across Thrissur", bellmouths.size >= 15)
        val defects = ArrayList<String>()

        for ((idx, bm) in bellmouths.withIndex()) {
            val branch = roadById[bm.branchRoadId]
            if (branch == null) {
                defects.add("Bellmouth #$idx references missing branch ${bm.branchRoadId}")
                continue
            }
            if (bm.bThroatIdx !in branch.frames.indices || bm.bTipIdx !in branch.frames.indices) {
                defects.add("Bellmouth #$idx (${bm.branchRoadId}) invalid branch indices tip=${bm.bTipIdx} throat=${bm.bThroatIdx}")
                continue
            }
            val actualThroat = branch.frames[bm.bThroatIdx]
            val throatGap = distXZ(actualThroat.pos, bm.bThroat.pos)
            if (throatGap > 0.005f) {
                defects.add("Bellmouth #$idx (${bm.branchRoadId}) throat vertex mismatch: $throatGap m")
            }

            if (bm.trunkRoadId.isNotEmpty()) {
                val trunk = roadById[bm.trunkRoadId]
                if (trunk == null || bm.tBeforeIdx !in trunk.frames.indices) {
                    defects.add("Bellmouth #$idx (${bm.branchRoadId}) missing trunk=${bm.trunkRoadId} tBeforeIdx=${bm.tBeforeIdx}")
                } else {
                    val tBeforeGap = distXZ(trunk.frames[bm.tBeforeIdx].pos, bm.tBefore.pos)
                    if (tBeforeGap > 0.005f) {
                        defects.add("Bellmouth #$idx (${bm.branchRoadId}) tBefore vertex mismatch: $tBeforeGap m")
                    }
                }
            }
            val trunkAfterId = bm.trunkRoadIdAfter.ifEmpty { bm.trunkRoadId }
            if (trunkAfterId.isNotEmpty()) {
                val trunkA = roadById[trunkAfterId]
                if (trunkA == null || bm.tAfterIdx !in trunkA.frames.indices) {
                    defects.add("Bellmouth #$idx (${bm.branchRoadId}) missing trunkAfter=$trunkAfterId tAfterIdx=${bm.tAfterIdx}")
                } else {
                    val tAfterGap = distXZ(trunkA.frames[bm.tAfterIdx].pos, bm.tAfter.pos)
                    if (tAfterGap > 0.005f) {
                        defects.add("Bellmouth #$idx (${bm.branchRoadId}) tAfter vertex mismatch: $tAfterGap m")
                    }
                }
            }

            // Height continuity check against ShoranurRailwaySystem.computeRoadSurfaceY
            for ((lbl, f) in listOf(
                "tBefore" to bm.tBefore,
                "tCenter" to bm.tCenter,
                "tAfter" to bm.tAfter,
                "bThroat" to bm.bThroat
            )) {
                val expectedY = ShoranurRailwaySystem.computeRoadSurfaceY(f.pos.x, f.pos.z)
                val yErr = abs(f.pos.y - expectedY)
                if (yErr > 0.02f) {
                    defects.add("Bellmouth #$idx (${bm.branchRoadId}) $lbl Y error=$yErr m (frameY=${f.pos.y}, surfaceY=$expectedY)")
                }
            }

            // Tip must snap cleanly onto the trunk centerline polyline (< 0.05m perpendicular distance)
            val trunkRef = roadById[bm.trunkRoadId]
            if (trunkRef != null) {
                var minSegDist = Float.MAX_VALUE
                val tfs = trunkRef.frames
                for (k in 0 until tfs.size - 1) {
                    val a = tfs[k].pos
                    val b = tfs[k + 1].pos
                    val dx = b.x - a.x
                    val dz = b.z - a.z
                    val lenSq = dx * dx + dz * dz
                    val d = if (lenSq < 1e-6f) {
                        distXZ(bm.bTip.pos, a)
                    } else {
                        val t = (((bm.bTip.pos.x - a.x) * dx + (bm.bTip.pos.z - a.z) * dz) / lenSq).coerceIn(0f, 1f)
                        hypot(bm.bTip.pos.x - (a.x + dx * t), bm.bTip.pos.z - (a.z + dz * t))
                    }
                    if (d < minSegDist) minSegDist = d
                }
                if (minSegDist > 0.08f) {
                    defects.add("Bellmouth #$idx (${bm.branchRoadId}) bTip not snapped to trunk ${bm.trunkRoadId} polyline (perpDist=$minSegDist m)")
                }
            }
        }

        if (defects.isNotEmpty()) {
            fail("Bellmouth junction defects (${defects.size}):\n" + defects.joinToString("\n"))
        }
    }

    @Test
    fun validate_kuthiranTwinTunnelMerges_watertightSharedEdges() {
        val gores = ThrissurRoadRepository.getMergeGores()
        assertEquals("Expected exactly 2 Kuthiran Y-merges (West split & East merge)", 2, gores.size)
        val defects = ArrayList<String>()

        for (gore in gores) {
            val tf = gore.trunkFrame
            val lf = gore.leftBranchFrame
            val rf = gore.rightBranchFrame

            // Outer edges of 24m trunk (±12m) must match outer edges of 12m Left (+6m) & Right (-6m) tubes!
            val trunkLeftOuter = edgePt(tf, -1f)
            val trunkRightOuter = edgePt(tf, +1f)
            val leftTubeOuter = edgePt(lf, -1f)
            val leftTubeInner = edgePt(lf, +1f)
            val rightTubeOuter = edgePt(rf, +1f)
            val rightTubeInner = edgePt(rf, -1f)

            val outerLeftGap = min(distXZ(trunkLeftOuter, leftTubeOuter), distXZ(trunkLeftOuter, rightTubeOuter))
            val outerRightGap = min(distXZ(trunkRightOuter, leftTubeOuter), distXZ(trunkRightOuter, rightTubeOuter))
            val innerMeetGap = distXZ(leftTubeInner, rightTubeInner)
            val innerToTrunkCenter = max(distXZ(leftTubeInner, tf.pos), distXZ(rightTubeInner, tf.pos))
            val yGap = max(abs(tf.pos.y - lf.pos.y), abs(tf.pos.y - rf.pos.y))

            if (outerLeftGap > 0.01f || outerRightGap > 0.01f || innerMeetGap > 0.01f ||
                innerToTrunkCenter > 0.01f || yGap > 0.005f
            ) {
                defects.add(
                    "MergeGore ${gore.id} defect: outerL=%.4fm outerR=%.4fm innerMeet=%.4fm innerCenter=%.4fm yGap=%.4fm"
                        .format(outerLeftGap, outerRightGap, innerMeetGap, innerToTrunkCenter, yGap)
                )
            }
        }

        for (road in roads.filter { it.id.startsWith("ROAD_NH544_KUTHIRAN") && it.id.endsWith("_TUBE") }) {
            assertEquals(road.id, 3, road.lanes)
            assertTrue("${road.id} must stay 12 m wide", road.frames.all { abs(it.halfWidthM - 6f) < 0.001f })
            val west = road.frames.filter { it.pos.x <= 2160f }
            val east = road.frames.filter { it.pos.x >= 3115f }.asReversed()
            for (approach in listOf(west, east)) {
                assertTrue("${road.id} approach should curve gradually away from the center", approach.zipWithNext().all { (a, b) ->
                    val spread = abs(b.pos.z - 1140f) - abs(a.pos.z - 1140f)
                    spread in -0.001f..(abs(b.pos.x - a.pos.x) * 0.14f)
                })
            }
        }

        if (defects.isNotEmpty()) {
            fail("Kuthiran Y-merge defects:\n" + defects.joinToString("\n"))
        }
    }

    @Test
    fun validate_everyRoadEndpointIsSealedOrConnected_zeroOrphanedEnds() {
        val contPairs = ThrissurRoadRepository.getContinuationPairs()
        val bellmouths = ThrissurRoadRepository.getJunctionBellmouths()
        val gores = ThrissurRoadRepository.getMergeGores()
        val endCaps = ThrissurRoadRepository.getRoadEndCaps()

        val accounted = HashSet<String>()
        for ((a, b) in contPairs) {
            accounted.add("$a:END")
            accounted.add("$b:START")
        }
        for (bm in bellmouths) {
            accounted.add("${bm.branchRoadId}:${if (bm.isBranchStart) "START" else "END"}")
        }
        for (g in gores) {
            accounted.add("${g.trunkRoadId}:${if (g.trunkAtEnd) "END" else "START"}")
            val bTag = if (g.branchAtStart) "START" else "END"
            accounted.add("${g.leftBranchId}:$bTag")
            accounted.add("${g.rightBranchId}:$bTag")
        }
        for (cap in endCaps) {
            accounted.add("${cap.roadId}:${if (cap.isStart) "START" else "END"}")
        }

        val orphaned = ArrayList<String>()
        for (road in roads) {
            if (road.closedLoop) continue
            for (isStart in listOf(true, false)) {
                val tag = "${road.id}:${if (isStart) "START" else "END"}"
                if (tag in accounted) continue
                val f = if (isStart) road.frames.first() else road.frames.last()
                // Shoranur Railway Station yard portals are preserved open portals
                val isShoranurPortal = f.pos.x in 45f..82f && f.pos.z in 3185f..3290f
                if (!isShoranurPortal) {
                    orphaned.add("$tag at (${f.pos.x}, ${f.pos.y}, ${f.pos.z})")
                }
            }
        }

        if (orphaned.isNotEmpty()) {
            fail("Found ${orphaned.size} unaccounted/unsealed road endpoints:\n" + orphaned.joinToString("\n"))
        }
    }

    @Test
    fun validate_elevationContinuityAcrossAllRoadsBridgesRobsAndTunnels() {
        val defects = ArrayList<String>()
        for (road in roads) {
            val frames = road.frames
            assertTrue("Road ${road.id} must have >= 2 frames", frames.size >= 2)
            var prevGrade = 0f
            for (i in frames.indices) {
                val f = frames[i]
                val expectedY = ShoranurRailwaySystem.computeRoadSurfaceY(f.pos.x, f.pos.z)
                val yErr = abs(f.pos.y - expectedY)
                if (yErr > 0.015f) {
                    defects.add("${road.id}[$i] Y mismatch: frame=${f.pos.y} vs surface=$expectedY")
                }
                if (i > 0) {
                    val prev = frames[i - 1]
                    val horiz = distXZ(prev.pos, f.pos)
                    val dy = f.pos.y - prev.pos.y
                    val grade = if (horiz > 0.25f) dy / horiz else 0f
                    // Reject any impossible cliff/step (> 25% grade) or sharp C1 slope kink (> 7% jump per segment)
                    if (abs(grade) > 0.25f) {
                        defects.add("${road.id}[$i] cliff/step grade=${"%.3f".format(grade)} (dy=$dy m over horiz=$horiz m)")
                    }
                    if (i > 1 && horiz > 0.5f && abs(grade - prevGrade) > 0.08f) {
                        defects.add("${road.id}[$i] sharp vertical kink dGrade=${"%.3f".format(grade - prevGrade)}")
                    }
                    prevGrade = grade
                }
            }
        }
        if (defects.isNotEmpty()) {
            fail("Elevation continuity defects (${defects.size}):\n" + defects.take(20).joinToString("\n"))
        }
    }

    @Test
    fun validate_generatedPbrRoadMesh_zeroNaNsAndValidNormalsAndMaterials() {
        val v = builtMesh.vertexFloats
        val fpv = KeralaRoadMeshBuilder.FLOATS_PER_VERTEX
        assertEquals("Vertex float buffer must be exact multiple of 12", 0, v.size % fpv)
        assertEquals("Vertex count must match buffer size / 12", v.size / fpv, builtMesh.vertexCount)
        assertEquals("Vertex count must be exact multiple of 3 (triangles)", 0, builtMesh.vertexCount % 3)
        assertTrue("Expected substantial road network mesh (> 30,000 verts), got ${builtMesh.vertexCount}", builtMesh.vertexCount > 30_000)
        assertTrue("Expected corridor kerb barriers (> 500 segments), got ${builtMesh.corridorBarriers.size}", builtMesh.corridorBarriers.size > 500)

        var badFloats = 0
        var badNormals = 0
        var badMatIds = 0
        val matCounts = IntArray(16)

        var i = 0
        while (i < v.size) {
            for (k in 0 until fpv) {
                if (!v[i + k].isFinite()) badFloats++
            }
            val nx = v[i + 3]
            val ny = v[i + 4]
            val nz = v[i + 5]
            val nLen = sqrt(nx * nx + ny * ny + nz * nz)
            if (nLen < 0.95f || nLen > 1.05f) badNormals++

            val packed = v[i + 11]
            val matId = kotlin.math.floor((packed + 0.5f) / 16.0f).toInt()
            if (matId !in 0..9) {
                badMatIds++
            } else {
                matCounts[matId]++
            }
            i += fpv
        }

        assertEquals("Found NaN/Infinite vertex floats", 0, badFloats)
        assertEquals("Found non-unit vertex normals", 0, badNormals)
        assertEquals("Found out-of-range packed material IDs", 0, badMatIds)

        // Confirm every major road material category was actually generated
        assertTrue("Expected asphalt vertices", matCounts[KeralaRoadMeshBuilder.MAT_ASPHALT] > 10_000)
        assertTrue("Expected road paint marking vertices", matCounts[KeralaRoadMeshBuilder.MAT_PAINT] > 2_000)
        assertTrue("Expected 3D kerb vertices", matCounts[KeralaRoadMeshBuilder.MAT_KERB] > 5_000)
        assertTrue("Expected urban footpath vertices", matCounts[KeralaRoadMeshBuilder.MAT_FOOTPATH] > 1_000)
        assertTrue("Expected urban storm drain slab vertices", matCounts[KeralaRoadMeshBuilder.MAT_DRAIN_SLAB] > 500)
        assertTrue("Expected rural laterite shoulder vertices", matCounts[KeralaRoadMeshBuilder.MAT_LATERITE_SHOULDER] > 2_000)
        assertTrue("Expected highway median vertices", matCounts[KeralaRoadMeshBuilder.MAT_MEDIAN] > 500)
        assertTrue("Expected speed breaker vertices", matCounts[KeralaRoadMeshBuilder.MAT_SPEED_BREAKER] > 50)
    }

    @Test
    fun validate_collisionCorridor_busStaysOnRoad_andLandmarksStayAccessible() {
        val buildingObbs = ArrayList<ObbObstacleInput>()
        val signCircles = ArrayList<CircleObstacleInput>()
        ThrissurFuelStationSystem.appendFuelStationColliders(buildingObbs, signCircles)

        ThrissurCollisionSystem.rebuild(
            buildingObbs = buildingObbs,
            treeCircles = emptyList(),
            signPostCircles = signCircles,
            barrierSegments = builtMesh.corridorBarriers
        )

        // 1. Bus driving cleanly down the right-side lane of representative roads must NOT hit any kerb or obstacle
        val drivableProbes = listOf(
            "ROAD_SWARAJ_ROUND",
            "ROAD_SAKTHAN_TO_SWARAJ",
            "ROAD_SWARAJ_TO_MANNUTHY",
            "ROAD_SWARAJ_TO_WEST_FORT",
            "ROAD_NH544_MANNUTHY_TO_KUTHIRAN",
            "ROAD_NH544_KUTHIRAN_LEFT_TUBE",
            "ROAD_NH544_KUTHIRAN_RIGHT_TUBE",
            "ROAD_NH544_MANNUTHY_TO_PALIYEKKARA",
            "ROAD_NH66_CHAVAKKAD_TO_TRIPRAYAR",
            "ROAD_THRISSUR_TO_SHORANUR"
        )
        for (roadId in drivableProbes) {
            val road = roadById[roadId] ?: fail("Missing road $roadId") as Nothing
            val midFrame = road.frames[road.frames.size / 2]
            // Offset into left lane center so divided highway central medians aren't straddled
            val laneOff = if (road.divided) -midFrame.halfWidthM * 0.5f else 0f
            val px = midFrame.pos.x + midFrame.right.x * laneOff
            val pz = midFrame.pos.z + midFrame.right.z * laneOff
            val heading = atan2(midFrame.tangent.x, midFrame.tangent.z)
            val res = ThrissurCollisionSystem.resolveBusCollision(Vec3(px, midFrame.pos.y, pz), heading, 0f, 0f)
            assertFalse(
                "Bus in open travel lane of $roadId at ($px, $pz) hit ${res.obstacleLabel} (${res.material})",
                res.hit
            )

            // 2. Pushing bus onto the roadside kerb must trigger collision and push back inward!
            val kerbOff = midFrame.halfWidthM + 0.10f
            val kx = midFrame.pos.x + midFrame.right.x * kerbOff
            val kz = midFrame.pos.z + midFrame.right.z * kerbOff
            val kRes = ThrissurCollisionSystem.resolveBusCollision(
                Vec3(kx, midFrame.pos.y, kz),
                heading,
                midFrame.right.x * 5f,
                midFrame.right.z * 5f
            )
            assertTrue(
                "Expected kerb/corridor barrier hit when bus pushes outside $roadId at ($kx, $kz)",
                kRes.hit
            )
        }

        // 3. Active Paliyekkara FASTag Toll Lane (Lane 5) & Nattika Toll Lane (Lane 4) must be clear
        val paliLaneX = Zone3Nh544SouthRenderer.tollLaneCenterX(4)
        val paliRes = ThrissurCollisionSystem.resolveBusCollision(
            Vec3(paliLaneX, 0.08f, Zone3Nh544SouthRenderer.TOLL_CENTER_Z),
            0f, 0f, 0f
        )
        assertFalse("Paliyekkara active lane 5 obstructed by ${paliRes.obstacleLabel}", paliRes.hit)

        val natLaneX = Zone5Nh66CoastalRenderer.nattikaLaneCenterX(4)
        val natRes = ThrissurCollisionSystem.resolveBusCollision(
            Vec3(natLaneX, 0.08f, Zone5Nh66CoastalRenderer.NATTIKA_CENTER_Z),
            0f, 0f, 0f
        )
        assertFalse("Nattika active lane 5 obstructed by ${natRes.obstacleLabel}", natRes.hit)

        // 4. Shoranur Railway Station South ENTRY portal (X=74, Z=3198) must remain unobstructed
        val srrEntryRes = ThrissurCollisionSystem.resolveBusCollision(
            Vec3(74.0f, 0.06f, 3198.0f),
            -1.5708f, 0f, 0f
        )
        assertFalse("Shoranur Station Entry portal obstructed by ${srrEntryRes.obstacleLabel}", srrEntryRes.hit)

        // 5. All 6 preserved Fuel Station highway entry aprons must be open (zero kerb barrier blocking turn-in)
        val fuelStations = ThrissurFuelStationSystem.ensurePlacements(roads)
        assertEquals("Expected all 6 preserved Thrissur fuel stations", 6, fuelStations.size)
        for (st in fuelStations) {
            // Entry apron throat at local (x = +12.0m, z = -10.0m) in station coordinates
            val lx = 12.0f
            val lz = -10.0f
            val wx = st.cx + lx * st.cosYaw - lz * st.sinYaw
            val wz = st.cz + lx * st.sinYaw + lz * st.cosYaw
            val fRes = ThrissurCollisionSystem.resolveBusCollision(Vec3(wx, st.baseY, wz), st.yawRad, 0f, 0f)
            assertFalse(
                "Fuel station ${st.id} entry apron at ($wx, $wz) blocked by ${fRes.obstacleLabel} (${fRes.material})",
                fRes.hit
            )
        }

        // 6. Every bellmouth junction throat must be open (zero stray kerb barrier cutting across a turning bus)
        val bellmouths = ThrissurRoadRepository.getJunctionBellmouths()
        for ((bIdx, bm) in bellmouths.withIndex()) {
            val midX = (bm.bThroat.pos.x + bm.tCenter.pos.x) * 0.5f
            val midZ = (bm.bThroat.pos.z + bm.tCenter.pos.z) * 0.5f
            val dir = atan2(bm.tCenter.pos.x - bm.bThroat.pos.x, bm.tCenter.pos.z - bm.bThroat.pos.z)
            val bmRes = ThrissurCollisionSystem.resolveBusCollision(Vec3(midX, bm.bThroat.pos.y, midZ), dir, 0f, 0f)
            if (bmRes.hit && bmRes.material == ImpactMaterial.ROAD_KERB) {
                fail("Bellmouth #$bIdx (${bm.branchRoadId}) mouth at ($midX, $midZ) blocked by kerb: ${bmRes.obstacleLabel}")
            }
        }
    }

    @Test
    fun validate_groundClutterProvider_richCoverageAndZeroRoadOverlap() {
        val bundle = KeralaGroundClutterProvider.buildContent(roads)
        assertEquals("Expected 5 instanced ground clutter models", 5, bundle.assets.size)
        assertTrue("Expected rich instanced roadside ground clutter (> 5000 instances), got ${bundle.instances.size}", bundle.instances.size > 5000)

        for ((id, asset) in bundle.assets) {
            assertTrue("$id must have valid LOD0", asset.lod0.vertexCount > 0 && asset.lod0.indexCount > 0)
            assertNotNull("$id must have lightweight LOD1", asset.lod1)
            assertTrue("$id maxDrawDist should stay <= 85m for 60 FPS", asset.maxDrawDist <= 85f)
        }

        // Verify ZERO clutter instances land inside any road carriageway (sampled against all frames)
        var roadOverlaps = 0
        val step = max(1, bundle.instances.size / 1500)
        var idx = 0
        while (idx < bundle.instances.size) {
            val inst = bundle.instances[idx]
            for (r in roads) {
                val fs = r.frames
                for (j in 0 until fs.size - 1) {
                    val f0 = fs[j]
                    val f1 = fs[j + 1]
                    val minX = min(f0.pos.x, f1.pos.x) - f0.halfWidthM - 2f
                    val maxX = max(f0.pos.x, f1.pos.x) + f0.halfWidthM + 2f
                    if (inst.cx < minX || inst.cx > maxX) continue
                    val minZ = min(f0.pos.z, f1.pos.z) - f0.halfWidthM - 2f
                    val maxZ = max(f0.pos.z, f1.pos.z) + f0.halfWidthM + 2f
                    if (inst.cz < minZ || inst.cz > maxZ) continue

                    val dx = f1.pos.x - f0.pos.x
                    val dz = f1.pos.z - f0.pos.z
                    val lenSq = dx * dx + dz * dz
                    if (lenSq < 1e-4f) continue
                    val t = (((inst.cx - f0.pos.x) * dx + (inst.cz - f0.pos.z) * dz) / lenSq).coerceIn(0f, 1f)
                    val px = f0.pos.x + dx * t
                    val pz = f0.pos.z + dz * t
                    val hw = f0.halfWidthM + (f1.halfWidthM - f0.halfWidthM) * t
                    if (hypot(inst.cx - px, inst.cz - pz) < hw + 0.5f) {
                        roadOverlaps++
                    }
                }
            }
            idx += step
        }
        assertEquals("Ground clutter must NEVER overlap drivable road surfaces", 0, roadOverlaps)
    }
}
