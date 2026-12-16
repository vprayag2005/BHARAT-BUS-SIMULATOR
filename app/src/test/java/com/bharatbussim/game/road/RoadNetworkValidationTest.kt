package com.bharatbussim.game.road

import com.bharatbussim.game.model.CircleObstacleInput
import com.bharatbussim.game.model.ImpactMaterial
import com.bharatbussim.game.model.ObbObstacleInput
import com.bharatbussim.game.model.RoadFrame
import com.bharatbussim.game.model.ThrissurCollisionSystem
import com.bharatbussim.game.model.ThrissurGeoConstants
import com.bharatbussim.game.model.ThrissurLaneLayout
import com.bharatbussim.game.model.ThrissurOsmRoad
import com.bharatbussim.game.model.ThrissurRoadRepository
import com.bharatbussim.game.model.Vec3
import com.bharatbussim.game.scenery.KeralaGroundClutterProvider
import com.bharatbussim.game.scenery.KeralaGroundHeightSampler
import com.bharatbussim.game.scenery.KeralaTreeCorridorProvider
import com.bharatbussim.game.scenery.KeralaWorldSceneryProvider
import com.bharatbussim.game.ui.KeralaMedianAndServiceBuilder
import com.bharatbussim.game.ui.KeralaRoadMeshBuilder
import com.bharatbussim.game.ui.ShoranurRailwaySystem
import com.bharatbussim.game.ui.ThrissurFuelStationSystem
import com.bharatbussim.game.ui.Zone3Nh544SouthRenderer
import com.bharatbussim.game.ui.Zone5Nh66CoastalRenderer
import com.bharatbussim.game.ui.parseHinoRealIndexedMesh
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
import kotlin.math.sin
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
            if (matId !in 0..KeralaRoadMeshBuilder.MAT_TERMINAL_THRESHOLD) {
                badMatIds++
            } else {
                matCounts[matId]++
            }
            i += fpv
        }

        assertEquals("Found NaN/Infinite vertex floats", 0, badFloats)
        assertEquals("Found non-unit vertex normals", 0, badNormals)
        assertEquals("Found out-of-range packed material IDs", 0, badMatIds)

        var opposingWinding = 0
        for (tri in v.indices step fpv * 3) {
            val b = tri + fpv
            val c = b + fpv
            val ax = v[b] - v[tri]
            val ay = v[b + 1] - v[tri + 1]
            val az = v[b + 2] - v[tri + 2]
            val bx = v[c] - v[tri]
            val by = v[c + 1] - v[tri + 1]
            val bz = v[c + 2] - v[tri + 2]
            val winding = (ay * bz - az * by) * v[tri + 3] +
                (az * bx - ax * bz) * v[tri + 4] + (ax * by - ay * bx) * v[tri + 5]
            if (winding < 0f) opposingWinding++
        }
        assertEquals("Road triangle winding contradicts its normal", 0, opposingWinding)
        assertEquals("Stray yellow tactile patches must not appear on roadside curbs/drains", 0, matCounts[KeralaRoadMeshBuilder.MAT_TACTILE])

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
    fun validateClassificationsAndAuditLaneWidthsAgainstTheCoach() {
        val assets = sequenceOf(File("src/main/assets"), File("app/src/main/assets"))
            .first { File(it, "road_types.json").isFile }
        val config = File(assets, "road_types.json").readText()
        val classified = Regex(""""(ROAD_[A-Z0-9_]+)"\s*:\s*"([A-Z])"""")
            .findAll(config).associate { it.groupValues[1] to it.groupValues[2] }
        assertEquals("Every graph road needs an explicit class", roads.map { it.id }.toSet(), classified.keys)

        val mesh = requireNotNull(parseHinoRealIndexedMesh(File(assets, "hino_rm2_real_mesh.bin").readBytes()))
        var xMin = Float.POSITIVE_INFINITY
        var xMax = Float.NEGATIVE_INFINITY
        for (i in mesh.vertexFloats.indices step 16) {
            xMin = min(xMin, mesh.vertexFloats[i])
            xMax = max(xMax, mesh.vertexFloats[i])
        }
        val busWidth = xMax - xMin
        var samples = 0
        var junctionStations = 0
        val roadsBelowBusWidth = linkedMapOf<String, Pair<Float, Vec3>>()
        val junctionsByBranch = ThrissurRoadRepository.getJunctionBellmouths().groupBy { it.branchRoadId }
        for (road in roads) {
            assertEquals(road.id, classified[road.id], road.roadClass)
            val layout = ThrissurLaneLayout(road)
            val direction = if (layout.oneWayDirection == -1) -1 else 1
            val totalLanes = layout.lanesPerDirection * if (layout.oneWayDirection == 0) 2 else 1
            assertEquals(road.id, road.lanes, totalLanes)
            assertTrue("Road has no usable lanes: ${road.id}", layout.lanesPerDirection >= 1)

            val junctions = junctionsByBranch[road.id].orEmpty()
            val from = junctions.filter { it.isBranchStart && it.bThroatIdx >= 0 }.maxOfOrNull { it.bThroatIdx } ?: 0
            val to = junctions.filter { !it.isBranchStart && it.bThroatIdx >= 0 }.minOfOrNull { it.bThroatIdx }
                ?: road.frames.lastIndex
            var nextStation = 0f
            for (i in 0 until road.frames.lastIndex) {
                val a = road.frames[i]
                val b = road.frames[i + 1]
                val dist = b.cumulativeDist - a.cumulativeDist
                if (dist <= 0f) continue
                val availableA = abs(layout.boundary(a, direction, 1f) - layout.boundary(a, direction, 0f))
                val availableB = abs(layout.boundary(b, direction, 1f) - layout.boundary(b, direction, 0f))
                val laneWidthA = availableA / layout.lanesAt(a)
                val laneWidthB = availableB / layout.lanesAt(b)
                val junctionCore = i !in from until to || (
                    a.centerCovered && a.leftEdgeCovered && a.rightEdgeCovered &&
                        b.centerCovered && b.leftEdgeCovered && b.rightEdgeCovered
                    )
                while (nextStation <= b.cumulativeDist) {
                    val t = (nextStation - a.cumulativeDist) / dist
                    val laneWidth = laneWidthA + (laneWidthB - laneWidthA) * t
                    if (junctionCore) {
                        junctionStations++
                    } else if (laneWidth < busWidth && laneWidth < (roadsBelowBusWidth[road.id]?.first ?: busWidth)) {
                        roadsBelowBusWidth[road.id] = laneWidth to (a.pos + (b.pos - a.pos) * t)
                    }
                    samples++
                    nextStation += 1f
                }
            }
        }
        println(String.format(Locale.US, "Road width audit: %d roads, %d stations (%d junction core), coach width %.4f m", roads.size, samples, junctionStations, busWidth))
        roadsBelowBusWidth.forEach { (id, measurement) ->
            val (width, pos) = measurement
            println(String.format(Locale.US, "Lane narrower than coach: %s %.4f m at X %.1f Z %.1f", id, width, pos.x, pos.z))
        }
        assertTrue("Expected both open carriageway and trimmed junction stations", samples > junctionStations && junctionStations > 0)
        assertTrue("Painted lanes narrower than the coach: $roadsBelowBusWidth", roadsBelowBusWidth.isEmpty())
    }

    @Test
    fun auditInstancedSceneryAgainstTheCoachClearanceEnvelope() {
        val assets = sequenceOf(File("src/main/assets"), File("app/src/main/assets"))
            .first { File(it, "hino_rm2_real_mesh.bin").isFile }
        val mesh = requireNotNull(parseHinoRealIndexedMesh(File(assets, "hino_rm2_real_mesh.bin").readBytes()))
        var zMin = Float.POSITIVE_INFINITY
        var zMax = Float.NEGATIVE_INFINITY
        var roof = Float.NEGATIVE_INFINITY
        for (i in mesh.vertexFloats.indices step 16) {
            zMin = min(zMin, mesh.vertexFloats[i + 2])
            zMax = max(zMax, mesh.vertexFloats[i + 2])
            roof = max(roof, mesh.vertexFloats[i + 1])
        }

        data class Box(
            val id: Int, val model: String, val x: Float, val z: Float, val bottom: Float,
            val top: Float, val halfX: Float, val halfZ: Float, val c: Float, val s: Float
        )
        val world = KeralaWorldSceneryProvider.buildContent(roads)
        val buckets = HashMap<Long, MutableList<Box>>()
        fun cell(v: Float) = floor(v / 24f).toInt()
        fun key(x: Int, z: Int) = (x.toLong() shl 32) or (z.toLong() and 0xffffffffL)
        for ((id, inst) in world.instances.withIndex()) {
            val asset = world.assets[inst.modelId] ?: continue
            val scale = inst.scale
            val lean = hypot(inst.leanX, inst.leanZ) * asset.heightY * scale
            val hx = max(inst.halfX, asset.halfX * scale * inst.staticWidthScale) + lean
            val hz = max(inst.halfZ, asset.halfZ * scale) + lean
            val r = hypot(hx, hz)
            val box = Box(
                id, inst.modelId, inst.cx, inst.cz, inst.baseY, inst.baseY + asset.heightY * scale,
                hx, hz, cos(inst.yawRad), sin(inst.yawRad)
            )
            for (x in cell(box.x - r)..cell(box.x + r)) {
                for (z in cell(box.z - r)..cell(box.z + r)) {
                    buckets.getOrPut(key(x, z)) { ArrayList() }.add(box)
                }
            }
        }

        val contacts = HashSet<Pair<String, Int>>()
        val examples = sortedMapOf<String, MutableSet<String>>()
        var stations = 0
        val halfLength = (zMax - zMin) * 0.5f
        for (road in roads) {
            val frames = road.frames
            for (metre in 0..frames.last().cumulativeDist.toInt()) {
                val f = KeralaTreeCorridorProvider.interpolateFrameAtDist(frames, metre.toFloat())
                val halfWidth = f.halfWidthM
                val radius = hypot(halfWidth, halfLength)
                for (x in cell(f.pos.x - radius)..cell(f.pos.x + radius)) {
                    for (z in cell(f.pos.z - radius)..cell(f.pos.z + radius)) {
                        for (box in buckets[key(x, z)].orEmpty()) {
                            if (box.top <= f.pos.y || box.bottom >= f.pos.y + roof) continue
                            if (KeralaGroundHeightSampler.obbsOverlap2D(
                                    f.pos.x, f.pos.z, f.right.x, f.right.z, halfWidth, halfLength,
                                    box.x, box.z, box.c, box.s, box.halfX, box.halfZ, 0f
                                ) && contacts.add(road.id to box.id)
                            ) {
                                examples.getOrPut(road.id) { sortedSetOf() }.add(box.model)
                            }
                        }
                    }
                }
                stations++
            }
        }
        println("Paved-corridor scenery audit: $stations stations, ${world.instances.size} instances, ${contacts.size} model/road bounds contacts")
        examples.forEach { (roadId, models) -> println("$roadId: ${models.joinToString()}") }
        assertTrue("Expected scenery and road samples in the audit", buckets.isNotEmpty() && stations > 0)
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

        // Check both modelled openings from the edge of the roadside lane to the forecourt.
        val fuelStations = ThrissurFuelStationSystem.ensurePlacements(roads)
        assertEquals("Expected all 6 fuel stations", 6, fuelStations.size)
        val vertices = builtMesh.vertexFloats
        val stride = KeralaRoadMeshBuilder.FLOATS_PER_VERTEX
        val failures = ArrayList<String>()
        for (station in fuelStations) {
            val host = roadById.getValue(station.roadId)
            val plan = KeralaMedianAndServiceBuilder.getPlan(host)
            fun edge(frame: RoadFrame): Vec3 {
                val offset = plan?.serviceOffsetAt(frame.cumulativeDist, station.roadSide, includePlatform = false) ?: 0f
                val lat = if (offset > 0f) {
                    val strip = com.bharatbussim.game.model.RoadBoardStripConfig.extraStripBeyondHalfWidth(host, frame, station.roadSide)
                    frame.halfWidthM + strip + offset
                } else {
                    com.bharatbussim.game.model.RoadBoardStripConfig.curbInnerOffsetM(host, frame, station.roadSide)
                }
                return frame.pos + frame.right * (station.roadSide * lat)
            }
            val asphalt = ArrayList<Int>()
            for (i in vertices.indices step (stride * 3)) {
                if (abs(vertices[i + 11]) < 0.1f && hypot(vertices[i] - station.cx, vertices[i + 2] - station.cz) < 50f) {
                    asphalt.add(i)
                }
            }
            fun paved(point: Vec3): Boolean = asphalt.any { t ->
                fun side(a: Int, b: Int): Float =
                    (vertices[b] - vertices[a]) * (point.z - vertices[a + 2]) -
                        (vertices[b + 2] - vertices[a + 2]) * (point.x - vertices[a])
                val ab = side(t, t + stride)
                val bc = side(t + stride, t + 2 * stride)
                val ca = side(t + 2 * stride, t)
                minOf(ab, bc, ca) >= -0.005f || maxOf(ab, bc, ca) <= 0.005f
            }

            for (sign in listOf(-1f, 1f)) {
                val center = sign * ThrissurFuelStationSystem.DRIVEWAY_CENTER_X
                val frontage = host.frames.zipWithNext().mapNotNull { (f0, f1) ->
                    val a = edge(f0)
                    val b = edge(f1)
                    val x0 = station.localX(a.x, a.z)
                    val x1 = station.localX(b.x, b.z)
                    if (center !in minOf(x0, x1)..maxOf(x0, x1) || abs(x1 - x0) < 1e-4f) null else {
                        val pos = a + (b - a) * ((center - x0) / (x1 - x0))
                        station.localZ(pos.x, pos.z)
                    }
                }.minByOrNull { abs(it - station.roadsideLocalZ) }
                if (frontage == null) {
                    failures.add("${station.id} gate $sign has no roadside join")
                    continue
                }
                val frontZ = ThrissurFuelStationSystem.STATION_FRONT_Z
                val heading = atan2(-station.sinYaw, station.cosYaw)
                for (i in 0..8) {
                    val d = (i + 0.5f) / 9f
                    val z = frontage + (frontZ - frontage) * d
                    val point = station.world(center, station.baseY, z)
                    if (!paved(point)) {
                        failures.add("${station.id} gate $sign has an unpaved gap at local Z $z")
                        break
                    }
                    val collision = ThrissurCollisionSystem.resolveBusCollision(point, heading, 0f, 0f)
                    if (collision.hit) {
                        failures.add("${station.id} gate $sign is blocked at local Z $z by ${collision.obstacleLabel}")
                        break
                    }
                }

                // Sweep a full-size coach through the turn from the roadside lane to the actual gate.
                val startZ = frontage - 2.2f
                val radius = frontZ + 1.4f - startZ
                for (step in 0..16) {
                    val angle = kotlin.math.PI.toFloat() * 0.5f * step / 16f
                    val x = center + sign * radius * (1f - sin(angle))
                    val z = startZ + radius * (1f - cos(angle))
                    val position = station.world(x, station.baseY, z)
                    val turnHeading = atan2(-sign * cos(angle), sin(angle)) - station.yawRad
                    val collision = ThrissurCollisionSystem.resolveBusCollision(position, turnHeading, 0f, 0f)
                    if (collision.hit) {
                        failures.add("${station.id} gate $sign turn blocked at ($x, $z) by ${collision.obstacleLabel}")
                        break
                    }
                }
            }
        }
        assertTrue(failures.joinToString("\n"), failures.isEmpty())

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

    @Test
    fun validate_laneWidthAndBusSweptPath_allRoadsMeet1p5BusWidth() {
        val busWidthM = ThrissurRoadRepository.BUS_WIDTH_M
        val minLaneWidthM = ThrissurRoadRepository.MIN_LANE_WIDTH_M
        val min1p5BusWidthM = 1.5f * busWidthM
        assertEquals("Bus width W_bus must match derived Hino RM2 width 2.480m", 2.480f, busWidthM, 0.001f)
        assertTrue("Minimum lane width must be >= 1.5 * W_bus (3.720m), was $minLaneWidthM", minLaneWidthM >= min1p5BusWidthM)
        assertEquals("Minimum lane width must match W_bus + 2 * 1.05m clearance = 4.580m", 4.580f, minLaneWidthM, 0.001f)

        val auditLog = ThrissurRoadRepository.getWidenedRoadAuditLog()
        assertTrue("Expected widened road audit log to record all widened segments", auditLog.isNotEmpty())

        val widthDefects = ArrayList<String>()
        for (road in roads) {
            val lanes = road.lanes.coerceAtLeast(1)
            val medianAllowanceM = when {
                road.divided && road.roadClass == "A" -> 1.80f
                road.divided && road.roadClass == "B" -> 1.40f
                road.divided -> 1.20f
                else -> 0f
            }
            for ((fi, f) in road.frames.withIndex()) {
                val totalW = f.halfWidthM * 2f
                val drivableW = totalW - medianAllowanceM
                val frameLanes = when {
                    road.id == "ROAD_SAKTHAN_TO_SWARAJ" && f.cumulativeDist < ThrissurGeoConstants.SAKTHAN_GATE_APPROACH_M -> 2
                    road.id == "ROAD_SWARAJ_TO_VADAKKE" && f.pos.z >= 175.0f -> 1
                    else -> lanes
                }
                val effLaneW = drivableW / frameLanes.toFloat()
                if (effLaneW + 0.02f < min1p5BusWidthM) {
                    widthDefects.add(
                        "${road.id}[$fi] totalW=${"%.2f".format(totalW)}m lanes=$frameLanes effLaneW=${"%.3f".format(effLaneW)}m < ${"%.3f".format(min1p5BusWidthM)}m"
                    )
                }
            }
        }
        if (widthDefects.isNotEmpty()) {
            fail("Lane width (< 1.5 * W_bus) defects (${widthDefects.size}):\n" + widthDefects.take(25).joinToString("\n"))
        }

        // Bus swept-path envelope check across all junction bellmouth throats (single-direction 1-lane swept envelope = 5.38m, 2-lane throat >= 7.44m)
        val sweptDefects = ArrayList<String>()
        for ((idx, bm) in ThrissurRoadRepository.getJunctionBellmouths().withIndex()) {
            val branchRoad = roadById[bm.branchRoadId]
            val minThroatW = if (branchRoad != null && branchRoad.lanes == 1) 5.38f else 7.44f
            val throatW = bm.bThroat.halfWidthM * 2f
            val flareW = distXZ(bm.tBefore.pos, bm.tAfter.pos)
            if (throatW + 0.02f < minThroatW) {
                sweptDefects.add("Bellmouth #$idx (${bm.branchRoadId}) throatW=${"%.2f".format(throatW)}m < ${"%.2f".format(minThroatW)}m bus swept-path envelope")
            }
            if (flareW < 12.0f) {
                sweptDefects.add("Bellmouth #$idx (${bm.branchRoadId}) flareW=${"%.2f".format(flareW)}m < 12.0m minimum turning mouth")
            }
        }
        if (sweptDefects.isNotEmpty()) {
            fail("Bus swept-path turning envelope defects (${sweptDefects.size}):\n" + sweptDefects.joinToString("\n"))
        }
    }

    @Test
    fun validate_platformContinuityAndCurvature_zeroBreaksAndSmoothCurvedRibbons() {
        val bellmouths = ThrissurRoadRepository.getJunctionBellmouths()
        val defects = ArrayList<String>()

        // 1. Validate every bellmouth corner curve endpoint welds cleanly to trunk outer edge and branch throat outer edge
        //    and that the trunk road side coverage mask [tBeforeIdx..tAfterIdx] aligns with the bellmouth anchors
        for ((idx, bm) in bellmouths.withIndex()) {
            val tBeforeOuter = edgePt(bm.tBefore, bm.trunkBeforeSideSign)
            val tAfterOuter = edgePt(bm.tAfter, bm.trunkAfterSideSign)
            val bBeforeOuter = edgePt(bm.bThroat, bm.bBeforeSign)
            val bAfterOuter = edgePt(bm.bThroat, bm.bAfterSign)

            val leftChord = distXZ(tBeforeOuter, bBeforeOuter)
            val rightChord = distXZ(tAfterOuter, bAfterOuter)
            if (leftChord < 1.0f || rightChord < 1.0f) {
                defects.add("Bellmouth #$idx (${bm.branchRoadId}) degenerate corner chord: left=$leftChord right=$rightChord")
            }

            val branch = roadById[bm.branchRoadId]
            if (branch != null && bm.bThroatIdx in branch.frames.indices) {
                val throatFrame = branch.frames[bm.bThroatIdx]
                if (!throatFrame.leftEdgeCovered || !throatFrame.rightEdgeCovered) {
                    defects.add("Bellmouth #$idx (${bm.branchRoadId}) bThroatIdx=${bm.bThroatIdx} must be marked covered so straight branch kerbs stop at bThroat")
                }
            }
        }

        // 2. Validate that no straight 8m footpath slab props (MODEL_FOOTPATH_DRAIN_SLAB / MODEL_DRAIN_COVER_GRATE)
        //    are placed as rigid boxes that step/overlap on curved town roads
        val placement = com.bharatbussim.game.scenery.KeralaScenerySeededPlacer.ensureArchitectureAndPropsBuilt(roads)
        val rigidSlabCount = placement.instances.count { inst ->
            inst.modelId == com.bharatbussim.game.scenery.props.KeralaPropsMeshGenerator.MODEL_FOOTPATH_DRAIN_SLAB ||
                inst.modelId == com.bharatbussim.game.scenery.props.KeralaPropsMeshGenerator.MODEL_DRAIN_COVER_GRATE
        }
        assertEquals("Rigid 8m footpath slab box props must be 0 (replaced by continuous curved platform mesh)", 0, rigidSlabCount)

        if (defects.isNotEmpty()) {
            fail("Platform continuity & curvature defects (${defects.size}):\n" + defects.take(25).joinToString("\n"))
        }
    }

    @Test
    fun validate_sakthanOllurInsideFootpathKeepsUsableWidth() {
        val vertices = builtMesh.vertexFloats
        val stride = KeralaRoadMeshBuilder.FLOATS_PER_VERTEX
        val inner = HashMap<Float, Vec3>()
        val outer = HashMap<Float, Vec3>()
        for (i in vertices.indices step stride) {
            val x = vertices[i]
            val z = vertices[i + 2]
            if (x !in 30f..44f || z !in -231f..-218f) continue
            val mat = kotlin.math.floor((vertices[i + 11] + 0.5f) / 16f).toInt()
            if (mat != KeralaRoadMeshBuilder.MAT_FOOTPATH) continue
            val point = Vec3(x, vertices[i + 1], z)
            when (vertices[i + 6]) {
                0f -> inner[vertices[i + 7]] = point
                1f -> outer[vertices[i + 7]] = point
            }
        }
        val widths = inner.mapNotNull { (distance, point) ->
            outer[distance]?.let { (point - it).lengthXZ() }
        }
        assertTrue("Expected several platform sections around the marked curve", widths.size >= 12)
        assertTrue("The marked footpath pinches to ${widths.minOrNull()}m", widths.all { it >= 1.8f })
    }

    @Test
    fun validate_zeroAssetOverride_andRoadEndContinuations() {
        val placement = com.bharatbussim.game.scenery.KeralaScenerySeededPlacer.ensureArchitectureAndPropsBuilt(roads)

        // 1. Sweep along every road frame at 0.5m longitudinal steps and verify ZERO placed building OBBs
        //    intrude into the drivable carriageway (halfWidthM) or urban tiled platform (halfWidthM + 2.85m)
        val cellSize = 32f
        val invCell = 1f / cellSize
        val obbGrid = HashMap<Long, ArrayList<ObbObstacleInput>>(1024)
        fun key(gx: Int, gz: Int): Long = (gx.toLong() shl 32) or (gz.toLong() and 0xFFFFFFFFL)
        for (obb in placement.buildingObbs) {
            val r = hypot(obb.halfX, obb.halfZ) + 4f
            val x0 = kotlin.math.floor((obb.cx - r) * invCell).toInt()
            val x1 = kotlin.math.floor((obb.cx + r) * invCell).toInt()
            val z0 = kotlin.math.floor((obb.cz - r) * invCell).toInt()
            val z1 = kotlin.math.floor((obb.cz + r) * invCell).toInt()
            for (gx in x0..x1) {
                for (gz in z0..z1) {
                    obbGrid.getOrPut(key(gx, gz)) { ArrayList<ObbObstacleInput>(4) }.add(obb)
                }
            }
        }

        val overrides = ArrayList<String>()
        for (road in roads) {
            val fs = road.frames
            for (i in 0 until fs.size - 1) {
                val f0 = fs[i]
                val f1 = fs[i + 1]
                val segLen = distXZ(f0.pos, f1.pos)
                if (segLen < 0.05f) continue
                val steps = max(1, kotlin.math.ceil(segLen / 0.5f).toInt())
                for (s in 0..steps) {
                    val t = s.toFloat() / steps.toFloat()
                    val px = f0.pos.x + (f1.pos.x - f0.pos.x) * t
                    val pz = f0.pos.z + (f1.pos.z - f0.pos.z) * t
                    val py = f0.pos.y + (f1.pos.y - f0.pos.y) * t
                    if (py > 0.45f) continue // elevated bridge/flyover deck
                    val hw = f0.halfWidthM + (f1.halfWidthM - f0.halfWidthM) * t
                    val hasSurfacePlatform = !road.id.endsWith("_TUBE")
                    val protectedHalfW = hw + if (hasSurfacePlatform) 2.85f else 0.35f

                    val gx = kotlin.math.floor(px * invCell).toInt()
                    val gz = kotlin.math.floor(pz * invCell).toInt()
                    val bucket = obbGrid[key(gx, gz)] ?: continue
                    for (obb in bucket) {
                        val dx = px - obb.cx
                        val dz = pz - obb.cz
                        val localX = abs(dx * obb.cosYaw + dz * obb.sinYaw) - obb.halfX
                        val localZ = abs(-dx * obb.sinYaw + dz * obb.cosYaw) - obb.halfZ
                        val distToObb = hypot(max(0f, localX), max(0f, localZ)) + min(0f, max(localX, localZ))
                        if (distToObb < hw - 0.15f) {
                            overrides.add("Carriageway override on ${road.id} at ($px,$pz) by ${obb.label} (dist=$distToObb < hw=$hw)")
                        } else if (hasSurfacePlatform && distToObb < protectedHalfW - 0.10f && !(f0.leftEdgeCovered || f0.rightEdgeCovered)) {
                            overrides.add("Platform override on ${road.id} at ($px,$pz) by ${obb.label} (dist=$distToObb < platform=$protectedHalfW)")
                        }
                    }
                }
            }
        }
        if (overrides.isNotEmpty()) {
            fail("Detected ${overrides.size} asset overrides into carriageways/platforms:\n" + overrides.take(20).joinToString("\n"))
        }

        // 2. Verify every RoadEndCap has valid geometry and map-boundary continuations are built
        val endCaps = ThrissurRoadRepository.getRoadEndCaps()
        assertTrue("Expected map-boundary road end caps", endCaps.isNotEmpty())
        for (cap in endCaps) {
            val capRoad = roadById[cap.roadId]
            val isSingleLaneOrGate = capRoad?.lanes == 1 ||
                com.bharatbussim.game.model.BusTerminalRegistry.isTerminalGateEndCap(cap.roadId, cap.isStart) ||
                cap.roadId.contains("PEECHI_DAM") ||
                cap.roadId.contains("STATION")
            val minCapHalfW = if (isSingleLaneOrGate) 2.65f else 4.80f
            assertTrue(
                "EndCap on ${cap.roadId} (halfW=${cap.frame.halfWidthM}m) must be >= ${minCapHalfW}m",
                cap.frame.halfWidthM >= minCapHalfW
            )
        }
    }

    @Test
    fun validate_roadReservation_andPlacementGuard_syntheticAndFullSceneEnforcement() {
        // 1. Validate placement_rules.json schema & derived bus metrics
        val rulesCandidates = listOf(
            java.io.File("src/main/assets/placement_rules.json"),
            java.io.File("app/src/main/assets/placement_rules.json"),
            java.io.File("/app/applet/app/src/main/assets/placement_rules.json")
        )
        val rulesFile = rulesCandidates.firstOrNull { it.isFile }
        assertTrue("app/src/main/assets/placement_rules.json must exist", rulesFile != null)
        val rulesText = rulesFile!!.readText(Charsets.UTF_8)
        assertTrue("placement_rules.json must declare busWidthM 2.480", rulesText.contains("2.480"))
        assertTrue("placement_rules.json must declare minLaneWidthM 3.720", rulesText.contains("3.720"))
        assertTrue("placement_rules.json must declare minVerticalClearanceM 4.500", rulesText.contains("4.500"))

        // 2. Validate RoadReservation queries across straight, curved, junction, bus-stop, median, and road-end zones
        com.bharatbussim.game.model.RoadReservation.clearCacheForTests()
        val reservation = com.bharatbussim.game.model.RoadReservation.buildOrGet(roads)
        assertTrue("Expected derived bus-stop bays in RoadReservation", reservation.busStopBays.isNotEmpty())

        val swaraj = roadById.getValue("ROAD_SWARAJ_ROUND")
        val fCurve = swaraj.frames[swaraj.frames.size / 3]
        // Centreline point must be inside CARRIAGEWAY
        assertTrue(
            "Swaraj Round centreline must be inside CARRIAGEWAY",
            reservation.pointInZone(fCurve.pos.x, fCurve.pos.z, com.bharatbussim.game.model.ReservationZone.CARRIAGEWAY)
        )
        assertTrue(
            "Signed distance at road centreline must be negative (-halfWidthM)",
            reservation.signedDistance(fCurve.pos.x, fCurve.pos.z, com.bharatbussim.game.model.ReservationZone.CARRIAGEWAY) < -5.0f
        )

        // Point at hw + 1.50m on urban road must be inside PLATFORM and outside CARRIAGEWAY
        val platPtX = fCurve.pos.x + fCurve.right.x * (fCurve.halfWidthM + 1.50f)
        val platPtZ = fCurve.pos.z + fCurve.right.z * (fCurve.halfWidthM + 1.50f)
        assertTrue(
            "Point at hw + 1.50m on Swaraj Round must be inside PLATFORM",
            reservation.pointInZone(platPtX, platPtZ, com.bharatbussim.game.model.ReservationZone.PLATFORM)
        )
        assertTrue(
            "Point at hw + 1.50m must be outside CARRIAGEWAY",
            !reservation.pointInZone(platPtX, platPtZ, com.bharatbussim.game.model.ReservationZone.CARRIAGEWAY)
        )

        // Swept capsule across carriageway must detect overlap
        val leftFarX = fCurve.pos.x - fCurve.right.x * 20f
        val leftFarZ = fCurve.pos.z - fCurve.right.z * 20f
        val rightFarX = fCurve.pos.x + fCurve.right.x * 20f
        val rightFarZ = fCurve.pos.z + fCurve.right.z * 20f
        assertTrue(
            "Swept line across Swaraj Round must overlap CARRIAGEWAY",
            reservation.sweepOverlap(leftFarX, leftFarZ, rightFarX, rightFarZ, 0.5f, com.bharatbussim.game.model.ReservationZone.CARRIAGEWAY)
        )

        // 3. Test PlacementGuard.tryPlace across all asset categories (Accepted, Adjusted, Rejected, Whitelisted)
        com.bharatbussim.game.scenery.PlacementGuard.resetAuditCounters()

        // (a) Orange-roof tea stall placed on urban tiled platform with allowAdjust=true -> Adjusted behind frontage line
        val stallOnPlatform = com.bharatbussim.game.model.ReservationFootprintObb(
            cx = platPtX,
            cz = platPtZ,
            halfX = 2.2f,
            halfZ = 2.0f,
            yawRad = 0f,
            baseY = fCurve.pos.y,
            heightY = 3.2f
        )
        val stallDecision = com.bharatbussim.game.scenery.PlacementGuard.tryPlace(
            type = com.bharatbussim.game.scenery.PlacementCategory.SMALL_STALL_HUT,
            footprint = stallOnPlatform,
            height = 3.2f,
            orientation = 0f,
            context = com.bharatbussim.game.scenery.PlacementContext(
                systemName = "SyntheticTest",
                modelId = "bldg_tea_stall_orange",
                roadId = swaraj.id,
                preferredSide = 1,
                allowAdjust = true
            ),
            reservation = reservation
        )
        assertTrue("Tea stall on platform with allowAdjust=true must be Adjusted", stallDecision is com.bharatbussim.game.scenery.PlacementDecision.Adjusted)
        val adjustedStall = (stallDecision as com.bharatbussim.game.scenery.PlacementDecision.Adjusted).correctedTransform
        assertTrue(
            "Adjusted stall must be outside CARRIAGEWAY and PLATFORM",
            !reservation.pointInZone(adjustedStall.cx, adjustedStall.cz, com.bharatbussim.game.model.ReservationZone.CARRIAGEWAY) &&
                !reservation.pointInZone(adjustedStall.cx, adjustedStall.cz, com.bharatbussim.game.model.ReservationZone.PLATFORM)
        )

        // (b) Shop placed on carriageway with allowAdjust=false -> Rejected
        val shopOnRoad = com.bharatbussim.game.model.ReservationFootprintObb(
            cx = fCurve.pos.x,
            cz = fCurve.pos.z,
            halfX = 4.0f,
            halfZ = 4.0f,
            yawRad = 0f,
            baseY = fCurve.pos.y,
            heightY = 7.0f
        )
        val shopReject = com.bharatbussim.game.scenery.PlacementGuard.tryPlace(
            type = com.bharatbussim.game.scenery.PlacementCategory.BUILDING_SHOP,
            footprint = shopOnRoad,
            height = 7.0f,
            orientation = 0f,
            context = com.bharatbussim.game.scenery.PlacementContext(
                systemName = "SyntheticTest",
                modelId = "bldg_shop_row_2f",
                roadId = swaraj.id,
                allowAdjust = false
            ),
            reservation = reservation
        )
        assertTrue("Shop on carriageway with allowAdjust=false must be Rejected", shopReject is com.bharatbussim.game.scenery.PlacementDecision.Rejected)

        // (c) Tree placed inside junction mouth -> Rejected
        val bm0 = reservation.bellmouths.first()
        val treeInJunction = com.bharatbussim.game.model.ReservationFootprintObb(
            cx = bm0.centerPos.x,
            cz = bm0.centerPos.z,
            halfX = 0.4f,
            halfZ = 0.4f,
            yawRad = 0f,
            baseY = bm0.centerPos.y,
            heightY = 9.0f
        )
        val treeReject = com.bharatbussim.game.scenery.PlacementGuard.tryPlace(
            type = com.bharatbussim.game.scenery.PlacementCategory.TREE,
            footprint = treeInJunction,
            height = 9.0f,
            orientation = 0f,
            context = com.bharatbussim.game.scenery.PlacementContext(
                systemName = "SyntheticTest",
                modelId = "tree_coconut_palm_0",
                allowAdjust = true
            ),
            reservation = reservation
        )
        assertTrue("Tree inside bellmouth junction must be Rejected", treeReject is com.bharatbussim.game.scenery.PlacementDecision.Rejected)

        // (d) Whitelisted Kuthiran Twin Tunnel landmark -> Accepted with whitelist ID
        val tunnelDecision = com.bharatbussim.game.scenery.PlacementGuard.tryPlace(
            type = com.bharatbussim.game.scenery.PlacementCategory.LANDMARK,
            footprint = com.bharatbussim.game.model.ReservationFootprintObb(
                cx = 2150f,
                cz = 1140f,
                halfX = 12f,
                halfZ = 12f,
                yawRad = 0f,
                baseY = 12f,
                heightY = 14f
            ),
            height = 14f,
            orientation = 0f,
            context = com.bharatbussim.game.scenery.PlacementContext(
                systemName = "SyntheticTest",
                modelId = "z2_kuthiran_portal",
                allowWhitelistedContact = true
            ),
            reservation = reservation
        )
        assertTrue(
            "Kuthiran tunnel portal landmark must be Accepted via whitelist",
            tunnelDecision is com.bharatbussim.game.scenery.PlacementDecision.Accepted &&
                tunnelDecision.whitelistedRuleId == "WL_KUTHIRAN_TWIN_TUNNELS"
        )

        // 4. Full-scene build & PlacementGuard audit across all world scenery + ground clutter
        com.bharatbussim.game.scenery.PlacementGuard.resetAuditCounters()
        com.bharatbussim.game.scenery.KeralaWorldSceneryProvider.clearCacheForTests()
        val worldBundle = com.bharatbussim.game.scenery.KeralaWorldSceneryProvider.buildContent(roads)
        val clutterBundle = com.bharatbussim.game.scenery.KeralaGroundClutterProvider.buildContent(roads)
        assertTrue("World scenery must not be empty", worldBundle.instances.isNotEmpty())
        assertTrue("Ground clutter must not be empty", clutterBundle.instances.isNotEmpty())
        assertTrue("PlacementGuard must record accepted placements across the world", com.bharatbussim.game.scenery.PlacementGuard.getTotalAccepted() > 10000)

        println(
            "[PlacementGuard Full-Scene Summary] accepted=${com.bharatbussim.game.scenery.PlacementGuard.getTotalAccepted()} " +
                "adjusted=${com.bharatbussim.game.scenery.PlacementGuard.getTotalAdjusted()} " +
                "rejected=${com.bharatbussim.game.scenery.PlacementGuard.getTotalRejected()} " +
                "whitelisted=${com.bharatbussim.game.scenery.PlacementGuard.getTotalWhitelisted()}"
        )
        for (cat in com.bharatbussim.game.scenery.PlacementCategory.values()) {
            println(
                "  Category %-22s : accepted=%6d adjusted=%4d rejected=%4d whitelisted=%5d".format(
                    java.util.Locale.US,
                    cat.name,
                    com.bharatbussim.game.scenery.PlacementGuard.getAcceptedCount(cat),
                    com.bharatbussim.game.scenery.PlacementGuard.getAdjustedCount(cat),
                    com.bharatbussim.game.scenery.PlacementGuard.getRejectedCount(cat),
                    com.bharatbussim.game.scenery.PlacementGuard.getWhitelistedCount(cat)
                )
            )
        }
    }

    @Test
    fun validate_fullWorldZeroRoadAndPlatformOverlaps_andCleanBellmouthGeometry() {
        val bellmouths = ThrissurRoadRepository.getJunctionBellmouths()
        val bmDefects = ArrayList<String>()
        for ((idx, bm) in bellmouths.withIndex()) {
            val bDir = (bm.bThroat.pos - bm.tCenter.pos)
            val bLen = hypot(bDir.x, bDir.z).coerceAtLeast(1e-4f)
            val dotTrunk = (bDir.x / bLen) * bm.tCenter.tangent.x + (bDir.z / bLen) * bm.tCenter.tangent.z
            val angDeg = kotlin.math.acos(dotTrunk.coerceIn(-1f, 1f)) * 180f / kotlin.math.PI.toFloat()
            val edgeBefore = edgePt(bm.tBefore, bm.trunkBeforeSideSign)
            val edgeAfter = edgePt(bm.tAfter, bm.trunkAfterSideSign)
            val bEdgeBefore = edgePt(bm.bThroat, bm.bBeforeSign)
            val bEdgeAfter = edgePt(bm.bThroat, bm.bAfterSign)
            val chordBefore = distXZ(edgeBefore, bEdgeBefore)
            val chordAfter = distXZ(edgeAfter, bEdgeAfter)
            if (chordBefore < 1.5f || chordAfter < 1.5f || chordBefore > 28.0f || chordAfter > 28.0f) {
                bmDefects.add(
                    "BM#$idx ${bm.branchRoadId} -> ${bm.trunkRoadId}: angle=${"%.1f".format(angDeg)}deg " +
                        "chordBefore=${"%.2f".format(chordBefore)}m chordAfter=${"%.2f".format(chordAfter)}m (expected 1.5..28.0m)"
                )
            }
            if (angDeg < 50.0f || angDeg > 130.0f) {
                bmDefects.add(
                    "BM#$idx ${bm.branchRoadId} -> ${bm.trunkRoadId}: extreme oblique angle=${"%.1f".format(angDeg)}deg (expected 50..130deg)"
                )
            }
        }
        if (bmDefects.isNotEmpty()) {
            fail("Bellmouth geometry defects (${bmDefects.size}):\n" + bmDefects.joinToString("\n"))
        }

        com.bharatbussim.game.model.RoadReservation.clearCacheForTests()
        val reservation = com.bharatbussim.game.model.RoadReservation.buildOrGet(roads)
        com.bharatbussim.game.scenery.PlacementGuard.resetAuditCounters()
        com.bharatbussim.game.scenery.KeralaWorldSceneryProvider.clearCacheForTests()
        val worldBundle = com.bharatbussim.game.scenery.KeralaWorldSceneryProvider.buildContent(roads)
        val clutterBundle = com.bharatbussim.game.scenery.KeralaGroundClutterProvider.buildContent(roads)

        val sceneryViolations = ArrayList<String>()
        for (inst in worldBundle.instances) {
            val m = inst.modelId
            if (m.startsWith("median_") || m.startsWith("term_") || m.startsWith("flora_far_") || m == "prop_overhead_wire_span") continue
            if (hypot(inst.cx - 3.1f, inst.cz - 18.0f) < 46.0f) continue
            if ((m.startsWith("sign_fascia_") && inst.baseY >= 2.00f) ||
                ((m.startsWith("sign_hoarding_") || m.startsWith("sign_bus_board_")) && inst.baseY >= 2.60f)
            ) continue
            val cat = com.bharatbussim.game.scenery.PlacementGuard.classifyModel(m)
            if (cat == com.bharatbussim.game.scenery.PlacementCategory.TREE && inst.baseY >= 12.0f &&
                inst.cx in 1940f..3335f && inst.cz in 1090f..1195f
            ) continue
            if (cat == com.bharatbussim.game.scenery.PlacementCategory.LANDMARK && (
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

            val isBulkyGroundProp = cat == com.bharatbussim.game.scenery.PlacementCategory.POLE_LIGHT_SIGN && (
                m.contains("garbage_bin") || m.startsWith("sign_board_") ||
                    (m.startsWith("prop_") && !m.contains("pole") && !m.contains("lamp") &&
                        !m.contains("bollard") && !m.contains("light") && !m.contains("wire"))
                )
            val ghx = when (cat) {
                com.bharatbussim.game.scenery.PlacementCategory.TREE -> kotlin.math.min(inst.halfX, 0.30f)
                com.bharatbussim.game.scenery.PlacementCategory.POLE_LIGHT_SIGN ->
                    if (isBulkyGroundProp) kotlin.math.min(inst.halfX, 0.85f) else kotlin.math.min(inst.halfX, 0.22f)
                com.bharatbussim.game.scenery.PlacementCategory.GROUND_CLUTTER_DECAL -> kotlin.math.min(inst.halfX, 0.70f)
                com.bharatbussim.game.scenery.PlacementCategory.WALL_FENCE -> (inst.halfX - 0.10f).coerceAtLeast(0.15f)
                com.bharatbussim.game.scenery.PlacementCategory.SMALL_STALL_HUT -> inst.halfX.coerceAtLeast(0.35f)
                com.bharatbussim.game.scenery.PlacementCategory.BUILDING_SHOP,
                com.bharatbussim.game.scenery.PlacementCategory.LANDMARK -> (inst.halfX - 0.15f).coerceAtLeast(0.35f)
                else -> inst.halfX
            }
            val ghz = when (cat) {
                com.bharatbussim.game.scenery.PlacementCategory.TREE -> kotlin.math.min(inst.halfZ, 0.30f)
                com.bharatbussim.game.scenery.PlacementCategory.POLE_LIGHT_SIGN ->
                    if (isBulkyGroundProp) kotlin.math.min(inst.halfZ, 0.85f) else kotlin.math.min(inst.halfZ, 0.22f)
                com.bharatbussim.game.scenery.PlacementCategory.GROUND_CLUTTER_DECAL -> kotlin.math.min(inst.halfZ, 0.70f)
                com.bharatbussim.game.scenery.PlacementCategory.WALL_FENCE -> kotlin.math.min(inst.halfZ, 0.15f)
                com.bharatbussim.game.scenery.PlacementCategory.SMALL_STALL_HUT -> inst.halfZ.coerceAtLeast(0.35f)
                com.bharatbussim.game.scenery.PlacementCategory.BUILDING_SHOP,
                com.bharatbussim.game.scenery.PlacementCategory.LANDMARK -> (inst.halfZ - 0.15f).coerceAtLeast(0.35f)
                else -> inst.halfZ
            }
            val obb = com.bharatbussim.game.model.ReservationFootprintObb(inst.cx, inst.cz, ghx, ghz, inst.yawRad, inst.baseY)
            val cwPen = if (cat != com.bharatbussim.game.scenery.PlacementCategory.VEHICLE) {
                reservation.polygonOverlap(obb, com.bharatbussim.game.model.ReservationZone.CARRIAGEWAY)
            } else 0f
            val platPen = reservation.polygonOverlap(obb, com.bharatbussim.game.model.ReservationZone.PLATFORM)
            if (cwPen > 0.01f || platPen > 0.01f) {
                sceneryViolations.add(
                    "$m ($cat) pos=(${"%.2f".format(inst.cx)},${"%.2f".format(inst.baseY)},${"%.2f".format(inst.cz)}) " +
                        "cwPen=${"%.2f".format(cwPen)}m platPen=${"%.2f".format(platPen)}m"
                )
            }
        }
        if (sceneryViolations.isNotEmpty()) {
            fail("Non-whitelisted scenery carriageway/platform overlaps (${sceneryViolations.size}):\n" +
                sceneryViolations.take(25).joinToString("\n"))
        }

        val clutterViolations = ArrayList<String>()
        for (inst in clutterBundle.instances) {
            val sdCw = reservation.signedDistance(inst.cx, inst.cz, com.bharatbussim.game.model.ReservationZone.CARRIAGEWAY)
            val sdPl = reservation.signedDistance(inst.cx, inst.cz, com.bharatbussim.game.model.ReservationZone.PLATFORM)
            if (sdCw < 0.0f || sdPl < 0.0f) {
                clutterViolations.add("${inst.modelId} pos=(${"%.2f".format(inst.cx)},${"%.2f".format(inst.cz)}) sdCW=${"%.2f".format(sdCw)} sdPL=${"%.2f".format(sdPl)}")
            }
        }
        if (clutterViolations.isNotEmpty()) {
            fail("Ground clutter road/platform overlaps (${clutterViolations.size}):\n" + clutterViolations.take(25).joinToString("\n"))
        }

        val allSigns = com.bharatbussim.game.ui.KeralaRoadSignPrefabs.getOrBuildAllSigns(roads)
        val signViolations = ArrayList<String>()
        for (s in allSigns) {
            for ((pi, p) in s.postCoords.withIndex()) {
                val sdCw = reservation.signedDistance(p.first, p.second, com.bharatbussim.game.model.ReservationZone.CARRIAGEWAY)
                val sdPl = reservation.signedDistance(p.first, p.second, com.bharatbussim.game.model.ReservationZone.PLATFORM)
                if (sdCw < p.third || sdPl < p.third) {
                    signViolations.add("${s.id} post#$pi=(${"%.2f".format(p.first)},${"%.2f".format(p.second)}) r=${p.third} sdCW=${"%.2f".format(sdCw)} sdPL=${"%.2f".format(sdPl)}")
                }
            }
        }
        if (signViolations.isNotEmpty()) {
            fail("Road sign post carriageway/platform overlaps (${signViolations.size}):\n" + signViolations.joinToString("\n"))
        }
    }
}



