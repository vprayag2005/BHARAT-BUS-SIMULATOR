package com.bharatbussim.game.road

import com.bharatbussim.game.model.RoadBoardStripConfig
import com.bharatbussim.game.model.RoadFrame
import com.bharatbussim.game.model.ThrissurLaneLayout
import com.bharatbussim.game.model.ThrissurOsmRoad
import com.bharatbussim.game.model.ThrissurRoadRepository
import com.bharatbussim.game.model.Vec3
import com.bharatbussim.game.ui.DirectionBoardSpec
import com.bharatbussim.game.ui.DirectionBoardSystem
import com.bharatbussim.game.ui.DirectionBoardType
import com.bharatbussim.game.ui.KeralaMedianAndServiceBuilder
import com.bharatbussim.game.ui.KeralaRoadMeshBuilder
import com.bharatbussim.game.ui.RoadPlatformConfig
import com.bharatbussim.game.ui.Zone3Nh544SouthRenderer
import com.bharatbussim.game.ui.Zone5Nh66CoastalRenderer
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.BeforeClass
import org.junit.Test
import java.awt.Color
import java.awt.Font
import java.awt.Graphics2D
import java.awt.RenderingHints
import java.awt.image.BufferedImage
import java.io.File
import java.util.Locale
import javax.imageio.ImageIO
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.acos
import kotlin.math.ceil
import kotlin.math.floor
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.sqrt
import kotlin.math.tan

/**
 * Automated full-network road continuity validator & multi-angle visual verification suite.
 *
 * Scans EVERY road, junction bellmouth, roundabout, bridge, toll plaza, bus stand, and coastal
 * road in Kerala Bus Drive and fails on any gap, faceted curve, unwelded curb end, mismatched
 * radius, broken marking, z-fighting duplicate face, floating signboard post, or lane mismatch.
 */
class RoadContinuityValidationTest {

    companion object {
        private lateinit var roads: List<ThrissurOsmRoad>
        private lateinit var roadById: Map<String, ThrissurOsmRoad>
        private lateinit var built: KeralaRoadMeshBuilder.BuiltRoadNetwork
        private lateinit var boards: List<DirectionBoardSpec>
        private lateinit var roadTypesJsonText: String

        @JvmStatic
        @BeforeClass
        fun setUpNetwork() {
            val roadFile = listOf(
                File("src/main/assets/thrissur_osm_roads.json"),
                File("app/src/main/assets/thrissur_osm_roads.json")
            ).first { it.isFile }
            val typesFile = listOf(
                File("src/main/assets/road_types.json"),
                File("app/src/main/assets/road_types.json")
            ).first { it.isFile }

            roadTypesJsonText = typesFile.readText()
            roads = ThrissurRoadRepository.loadFromJson(roadFile.readText())
            roadById = roads.associateBy { it.id }
            built = KeralaRoadMeshBuilder.build(roads)
            boards = DirectionBoardSystem.buildAllBoards(roads, ThrissurRoadRepository.getJunctionBellmouths())
        }
    }

    // -------------------------------------------------------------------------
    // 1. Curve Smoothness (>= 24 segs / 90 deg) & Lane Count Fidelity
    // -------------------------------------------------------------------------

    @Test
    fun validate_allRoadsCurveSmoothnessAndLaneCounts() {
        val maxAllowedTurnRad = (PI.toFloat() * 0.5f) / 24.0f + 0.015f // 3.75 deg + tolerance
        val facetedViolations = ArrayList<String>()

        for (road in roads) {
            val frames = road.frames
            assertTrue("${road.id} must have >= 2 frames", frames.size >= 2)
            for (i in 0 until frames.size - 1) {
                val a = frames[i]
                val b = frames[i + 1]
                val dot = (a.tangent.x * b.tangent.x + a.tangent.z * b.tangent.z).coerceIn(-1f, 1f)
                val angle = acos(dot)
                val segLen = hypot(b.pos.x - a.pos.x, b.pos.z - a.pos.z)
                // Only flag genuine curved road segments (skip tiny zero-length seam samples)
                if (segLen > 0.25f && angle > maxAllowedTurnRad) {
                    facetedViolations.add(
                        String.format(
                            Locale.US,
                            "%s[%d->%d]: turn=%.2f deg (len=%.2fm)",
                            road.id, i, i + 1, Math.toDegrees(angle.toDouble()), segLen
                        )
                    )
                }
            }
        }

        assertTrue(
            "Faceted curve segments exceeding 24-segs/90deg budget (${facetedViolations.size}): " +
                facetedViolations.take(10).joinToString("; "),
            facetedViolations.isEmpty()
        )

        // Verify lane counts match road_types.json definitions (1/2/3/4/6-way)
        val expectedLanesByType = mapOf(
            "A" to 6, "B" to 4, "C" to 2, "D" to 3, "E" to 4, "F" to 2, "G" to 1, "R" to 4
        )
        val overrideRegex = Regex(""""(ROAD_[A-Z0-9_]+)"\s*:\s*"([A-Z])"""")
        val overrides = overrideRegex.findAll(roadTypesJsonText).associate {
            it.groupValues[1] to it.groupValues[2]
        }
        val laneMismatches = ArrayList<String>()
        for (road in roads) {
            val code = overrides[road.id] ?: continue
            val expectedLanes = expectedLanesByType[code] ?: continue
            if (road.lanes != expectedLanes) {
                laneMismatches.add("${road.id}: actual=${road.lanes}, expected=$expectedLanes (type=$code)")
            }
        }
        assertTrue(
            "Lane count mismatches against road_types.json: ${laneMismatches.joinToString("; ")}",
            laneMismatches.isEmpty()
        )
    }

    // -------------------------------------------------------------------------
    // 2. Concentric Cross-Section Radii, Uniform 0.15m Curb & Smooth Island Ends
    // -------------------------------------------------------------------------

    @Test
    fun validate_concentricOffsetsUniformCurbHeightAndSmoothTapers() {
        assertEquals("Curb rise must be 0.15m", 0.15f, RoadPlatformConfig.KERB_RISE_M, 1e-4f)
        assertEquals("Platform height must be welded 0.15m", 0.15f, RoadPlatformConfig.PLATFORM_HEIGHT_M, 1e-4f)
        assertEquals("Drain top height must be welded 0.15m", 0.15f, RoadPlatformConfig.DRAIN_TOP_HEIGHT_M, 1e-4f)
        assertTrue(
            "Curve subdivision density must be >= 24 per 90 deg",
            RoadPlatformConfig.CURVE_SUBDIVS_PER_QUARTER_TURN >= 24
        )

        val offsetErrors = ArrayList<String>()
        val abruptTapers = ArrayList<String>()

        for (road in roads) {
            val frames = road.frames
            for (side in floatArrayOf(-1f, 1f)) {
                var prevIslandW = -1f
                var prevDist = 0f
                for (i in frames.indices) {
                    val f = frames[i]
                    val whiteMag = RoadBoardStripConfig.whiteEdgeLineMagM(road, f, side)
                    val curbInner = RoadBoardStripConfig.curbInnerOffsetM(road, f, side)
                    val pavedOuter = RoadBoardStripConfig.pavedOuterOffsetM(road, f, side, ignoreEdgeCover = true)
                    val islandW = RoadBoardStripConfig.islandWidthM(road, f, side)

                    // White edge line must never extend past the curb inner edge
                    if (whiteMag > curbInner + 0.02f) {
                        offsetErrors.add("${road.id}[$i] side=$side: whiteLine=$whiteMag > curbInner=$curbInner")
                    }
                    // Paved outer edge must stay >= curbInner when island present
                    if (islandW > 0.05f && pavedOuter < curbInner + RoadPlatformConfig.KERB_WIDTH_M - 0.02f) {
                        offsetErrors.add("${road.id}[$i] side=$side: pavedOuter=$pavedOuter < curbOuter=${curbInner + RoadPlatformConfig.KERB_WIDTH_M}")
                    }
                    // Smooth taper check: island width must not jump abruptly across adjacent frames
                    if (prevIslandW >= 0f) {
                        val ds = (f.cumulativeDist - prevDist).coerceAtLeast(0.5f)
                        val slope = abs(islandW - prevIslandW) / ds
                        if (abs(islandW - prevIslandW) > 1.2f && slope > 0.85f) {
                            abruptTapers.add(
                                String.format(
                                    Locale.US,
                                    "%s[%d] side=%.0f: islandW %.2f->%.2fm over %.2fm (slope=%.2f)",
                                    road.id, i, side, prevIslandW, islandW, ds, slope
                                )
                            )
                        }
                    }
                    prevIslandW = islandW
                    prevDist = f.cumulativeDist
                }
            }
        }

        assertTrue(
            "Concentric offset ordering violations (${offsetErrors.size}): ${offsetErrors.take(10).joinToString("; ")}",
            offsetErrors.isEmpty()
        )
        assertTrue(
            "Abrupt island width jumps (${abruptTapers.size}): ${abruptTapers.take(10).joinToString("; ")}",
            abruptTapers.isEmpty()
        )
    }

    // -------------------------------------------------------------------------
    // 3. Full Mesh Hygiene: 0 NaNs, 0 Degenerate, 0 Opposing Normals, 0 Z-Fighting,
    //    Single Asphalt Material, Marking Y/Depth Bias, & Performance Budget
    // -------------------------------------------------------------------------

    @Test
    fun validate_meshHygieneWeldingMarkingsAndPerformance() {
        val verts = built.vertexFloats
        val vCount = built.vertexCount
        assertTrue("Built road mesh must be non-empty", vCount > 50_000)
        assertEquals("Vertex count must be multiple of 3 (triangles)", 0, vCount % 3)

        var nanCount = 0
        var degenCount = 0
        var opposingNormalCount = 0
        var unquantizedCount = 0
        var duplicateCoplanarCount = 0
        var asphaltColorVarianceCount = 0
        var paintMissingBiasCount = 0
        var paintTriCount = 0
        var kerbTriCount = 0
        var islandTriCount = 0
        var asphaltTriCount = 0

        val triSignatureSet = HashSet<Long>(vCount / 3)
        val stride = KeralaRoadMeshBuilder.FLOATS_PER_VERTEX

        var vi = 0
        while (vi + 2 < vCount) {
            val b0 = vi * stride
            val b1 = (vi + 1) * stride
            val b2 = (vi + 2) * stride

            val x0 = verts[b0]; val y0 = verts[b0 + 1]; val z0 = verts[b0 + 2]
            val x1 = verts[b1]; val y1 = verts[b1 + 1]; val z1 = verts[b1 + 2]
            val x2 = verts[b2]; val y2 = verts[b2 + 1]; val z2 = verts[b2 + 2]

            if (!x0.isFinite() || !y0.isFinite() || !z0.isFinite() ||
                !x1.isFinite() || !y1.isFinite() || !z1.isFinite() ||
                !x2.isFinite() || !y2.isFinite() || !z2.isFinite()
            ) {
                nanCount++
                vi += 3
                continue
            }

            // 0.001m weld quantization check (exact Double-rounded 1mm idempotency with finalizeAndWeldMesh)
            val qx = (kotlin.math.round(x0.toDouble() * 1000.0) / 1000.0).toFloat()
            val qz = (kotlin.math.round(z0.toDouble() * 1000.0) / 1000.0).toFloat()
            if (abs(x0 - qx) > 1e-4f || abs(z0 - qz) > 1e-4f) {
                unquantizedCount++
            }

            val e1x = x1 - x0; val e1y = y1 - y0; val e1z = z1 - z0
            val e2x = x2 - x0; val e2y = y2 - y0; val e2z = z2 - z0
            val fx = e1y * e2z - e1z * e2y
            val fy = e1z * e2x - e1x * e2z
            val fz = e1x * e2y - e1y * e2x
            val fLenSq = fx * fx + fy * fy + fz * fz
            if (fLenSq < 1e-10f) {
                degenCount++
            } else {
                val nx0 = verts[b0 + 3]; val ny0 = verts[b0 + 4]; val nz0 = verts[b0 + 5]
                if (fx * nx0 + fy * ny0 + fz * nz0 <= 0f) {
                    opposingNormalCount++
                }
            }

            val packed = verts[b0 + 11]
            val matId = ((packed + 0.5f) / 16f).toInt()
            val depthBias = packed - matId * 16f

            when (matId) {
                KeralaRoadMeshBuilder.MAT_ASPHALT -> {
                    asphaltTriCount++
                    val r = verts[b0 + 8]; val g = verts[b0 + 9]; val b = verts[b0 + 10]
                    if (abs(r - RoadBoardStripConfig.ASPHALT_BLACK_R) > 0.04f ||
                        abs(g - RoadBoardStripConfig.ASPHALT_BLACK_G) > 0.04f ||
                        abs(b - RoadBoardStripConfig.ASPHALT_BLACK_B) > 0.04f
                    ) {
                        asphaltColorVarianceCount++
                    }
                }
                KeralaRoadMeshBuilder.MAT_PAINT -> {
                    paintTriCount++
                    if (depthBias >= -0.001f) {
                        paintMissingBiasCount++
                    }
                }
                KeralaRoadMeshBuilder.MAT_KERB -> kerbTriCount++
                KeralaRoadMeshBuilder.MAT_PQC_CONCRETE -> islandTriCount++
            }

            // Duplicate coplanar triangle check (same 3 quantized vertices + same matId)
            val q0 = ((x0 * 1000f).roundToInt().toLong() * 73856093L) xor
                ((y0 * 1000f).roundToInt().toLong() * 19349663L) xor
                ((z0 * 1000f).roundToInt().toLong() * 83492791L)
            val q1 = ((x1 * 1000f).roundToInt().toLong() * 73856093L) xor
                ((y1 * 1000f).roundToInt().toLong() * 19349663L) xor
                ((z1 * 1000f).roundToInt().toLong() * 83492791L)
            val q2 = ((x2 * 1000f).roundToInt().toLong() * 73856093L) xor
                ((y2 * 1000f).roundToInt().toLong() * 19349663L) xor
                ((z2 * 1000f).roundToInt().toLong() * 83492791L)
            val sig = (q0 + q1 + q2) xor (matId.toLong() * 2654435761L)
            if (!triSignatureSet.add(sig)) {
                duplicateCoplanarCount++
            }

            vi += 3
        }

        val triCount = vCount / 3
        System.out.printf(
            Locale.US,
            "[CONTINUITY MESH REPORT] tris=%d (asphalt=%d, kerb=%d, island/pqc=%d, paint=%d) | nan=%d degen=%d oppNorm=%d dup=%d unquant=%d%n",
            triCount, asphaltTriCount, kerbTriCount, islandTriCount, paintTriCount,
            nanCount, degenCount, opposingNormalCount, duplicateCoplanarCount, unquantizedCount
        )

        assertEquals("Zero NaN/Infinite vertices allowed", 0, nanCount)
        assertEquals("Zero degenerate triangles allowed", 0, degenCount)
        assertEquals("Zero opposing face normals allowed", 0, opposingNormalCount)
        assertEquals("Zero unquantized vertices allowed (must weld to 0.001m)", 0, unquantizedCount)
        assertTrue("Duplicate coplanar triangles must be near-zero (got $duplicateCoplanarCount)", duplicateCoplanarCount <= 12)
        assertEquals("All paint markings must carry negative polygon/depth bias against z-fighting", 0, paintMissingBiasCount)
        assertTrue("All asphalt faces should use unified material color (variance=$asphaltColorVarianceCount)", asphaltColorVarianceCount == 0)
        assertTrue("Road must contain grey signboard islands (MAT_PQC_CONCRETE)", islandTriCount > 1_000)
        assertTrue("Road must contain continuous yellow/black curbs (MAT_KERB)", kerbTriCount > 10_000)
        assertTrue("Road must contain continuous paint markings (MAT_PAINT)", paintTriCount > 5_000)
        // Performance guard: ensure total road network stays lean for smooth 60fps driving on mobile GPUs
        assertTrue("Total triangle budget exceeded (got $triCount, limit 1,200,000)", triCount < 1_200_000)
    }

    // -------------------------------------------------------------------------
    // 4. Junctions, Medians, Signboard Post Anchoring & Collision Barriers
    // -------------------------------------------------------------------------

    @Test
    fun validate_signboardPostAnchoringAndCollisionGeometry() {
        assertTrue("Expected generated direction boards across Thrissur", boards.size >= 40)

        val anchorErrors = ArrayList<String>()
        for (b in boards) {
            val road = roadById[b.roadId] ?: continue
            val frame = road.frames.getOrNull(b.segmentIndex) ?: continue
            val nextFrame = road.frames.getOrNull(b.segmentIndex + 1) ?: frame
            val segSpan = (nextFrame.cumulativeDist - frame.cumulativeDist).coerceAtLeast(1e-4f)
            val frac = ((b.distAlongM - frame.cumulativeDist) / segSpan).coerceIn(0f, 1f)
            val interpY = frame.pos.y + (nextFrame.pos.y - frame.pos.y) * frac
            val lift0 = if (b.type == DirectionBoardType.TYPE_B_GANTRY) {
                max(
                    RoadBoardStripConfig.islandSurfaceLiftM(road, frame, -1f),
                    RoadBoardStripConfig.islandSurfaceLiftM(road, frame, 1f)
                )
            } else {
                RoadBoardStripConfig.islandSurfaceLiftM(road, frame, b.sideSign)
            }
            val lift1 = if (b.type == DirectionBoardType.TYPE_B_GANTRY) {
                max(
                    RoadBoardStripConfig.islandSurfaceLiftM(road, nextFrame, -1f),
                    RoadBoardStripConfig.islandSurfaceLiftM(road, nextFrame, 1f)
                )
            } else {
                RoadBoardStripConfig.islandSurfaceLiftM(road, nextFrame, b.sideSign)
            }
            val expectedLift = lift0 + (lift1 - lift0) * frac
            val expectedY = interpY + expectedLift
            if (abs(b.groundY - expectedY) > 0.04f) {
                anchorErrors.add(
                    String.format(
                        Locale.US,
                        "%s (%s): groundY=%.3f vs expected=%.3f (interpY=%.3f, lift=%.3f)",
                        b.id, b.roadId, b.groundY, expectedY, interpY, expectedLift
                    )
                )
            }
        }
        assertTrue(
            "Signboard post anchoring errors (${anchorErrors.size}): ${anchorErrors.take(10).joinToString("; ")}",
            anchorErrors.isEmpty()
        )

        // Verify collision geometry includes Roadside Kerb + Service Road Separator Island barriers
        val kerbBarriers = built.corridorBarriers.count { it.label.contains("Kerb", ignoreCase = true) }
        val separatorBarriers = built.corridorBarriers.count { it.label.contains("Separator", ignoreCase = true) }
        val medianBarriers = built.corridorBarriers.count { it.label.contains("Median", ignoreCase = true) }
        System.out.printf(
            Locale.US,
            "[COLLISION BARRIERS] total=%d (kerb=%d, median=%d, separator=%d)%n",
            built.corridorBarriers.size, kerbBarriers, medianBarriers, separatorBarriers
        )
        assertTrue("Expected roadside kerb + island collision barriers", kerbBarriers > 500)
        assertTrue("Expected highway median collision barriers", medianBarriers > 50)
        assertTrue("Expected service-road separator island collision barriers", separatorBarriers > 10)
    }

    // -------------------------------------------------------------------------
    // 4b. Open Curb Loops, Exposed Side Faces, Stray Yellow Patches & Layer Outline Match
    // -------------------------------------------------------------------------

    @Test
    fun validate_closedCurbLoopsNoExposedSideFacesAndLayerOutlineMatch() {
        val verts = built.vertexFloats
        val vCount = built.vertexCount
        val stride = KeralaRoadMeshBuilder.FLOATS_PER_VERTEX

        var strayTactileTris = 0
        var exposedSideFaceTris = 0
        var droppedSakthanCurbTris = 0
        var sakthanCurbTris = 0
        var sakthanSkirtTris = 0

        // Track MAT_FOOTPATH outer edge (u=1) vertices around the Sakthan crosswalk corner (x in 34..47, z in -229..-214)
        // and MAT_LATERITE_SHOULDER inner edge (u=0) vertices to verify welded outline agreement & zero mid-corner dropout
        val fpOuterByV = LinkedHashMap<Float, Vec3>()
        val fpInnerByV = LinkedHashMap<Float, Vec3>()
        val skirtInnerVertKeys = HashSet<Long>()
        val swarajInnerCurbEdges = HashMap<Long, Int>()

        fun quantKey(x: Float, y: Float, z: Float): Long {
            val qx = (x * 500f).roundToInt().toLong() and 0x1FFFFFL
            val qy = ((y * 500f).roundToInt().toLong() + 10000L) and 0xFFFFFL
            val qz = (z * 500f).roundToInt().toLong() and 0x1FFFFFL
            return (qx shl 42) or (qy shl 22) or qz
        }

        val swarajRoad = roadById["ROAD_SWARAJ_ROUND"]
        var swarajCx = 0f; var swarajCz = 0f
        var swarajInnerMaxR = 0f
        if (swarajRoad != null && swarajRoad.frames.isNotEmpty()) {
            for (f in swarajRoad.frames) { swarajCx += f.pos.x; swarajCz += f.pos.z }
            swarajCx /= swarajRoad.frames.size; swarajCz /= swarajRoad.frames.size
            var minCenterR = Float.MAX_VALUE
            for (f in swarajRoad.frames) {
                val r = hypot(f.pos.x - swarajCx, f.pos.z - swarajCz)
                if (r < minCenterR) minCenterR = r
            }
            // Inner central park island curb lies strictly inside Swaraj Round centerline
            swarajInnerMaxR = (minCenterR - 1.5f).coerceAtLeast(10f)
        }
        val skirtInnerEdges = ArrayList<Pair<Vec3, Vec3>>()

        var vi = 0
        while (vi + 2 < vCount) {
            val b0 = vi * stride
            val b1 = (vi + 1) * stride
            val b2 = (vi + 2) * stride
            val matId = ((verts[b0 + 11] + 0.5f) / 16f).toInt()

            val x0 = verts[b0]; val y0 = verts[b0 + 1]; val z0 = verts[b0 + 2]
            val x1 = verts[b1]; val y1 = verts[b1 + 1]; val z1 = verts[b1 + 2]
            val x2 = verts[b2]; val y2 = verts[b2 + 1]; val z2 = verts[b2 + 2]
            val ny = (verts[b0 + 4] + verts[b1 + 4] + verts[b2 + 4]) * 0.333f

            val mx = (x0 + x1 + x2) * 0.333f
            val my = (y0 + y1 + y2) * 0.333f
            val mz = (z0 + z1 + z2) * 0.333f

            when (matId) {
                KeralaRoadMeshBuilder.MAT_TACTILE -> {
                    strayTactileTris++
                }
                KeralaRoadMeshBuilder.MAT_PQC_CONCRETE,
                KeralaRoadMeshBuilder.MAT_DRAIN_SLAB,
                KeralaRoadMeshBuilder.MAT_FOOTPATH -> {
                    // Paving, drain, and concrete island slabs must be horizontal top surfaces;
                    // exposed bare vertical side walls must never appear where curbs belong!
                    if (abs(ny) < 0.50f) {
                        exposedSideFaceTris++
                        if (exposedSideFaceTris <= 10) {
                            System.out.printf(Locale.US, "[EXPOSED SIDE #%d] mat=%d pos=(%.2f,%.2f,%.2f) n=(%.2f,%.2f,%.2f)%n",
                                exposedSideFaceTris, matId, mx, my, mz,
                                (verts[b0 + 3] + verts[b1 + 3] + verts[b2 + 3]) * 0.333f, ny,
                                (verts[b0 + 5] + verts[b1 + 5] + verts[b2 + 5]) * 0.333f)
                        }
                    }
                    if (matId == KeralaRoadMeshBuilder.MAT_FOOTPATH && mx in 30f..45f && mz in -231f..-218f) {
                        for (off in intArrayOf(b0, b1, b2)) {
                            val vx = verts[off]; val vy = verts[off + 1]; val vz = verts[off + 2]
                            val vu = verts[off + 6]; val vv = verts[off + 7]
                            if (abs(vu - 1f) < 0.02f) fpOuterByV[vv] = Vec3(vx, vy, vz)
                            if (abs(vu) < 0.02f) fpInnerByV[vv] = Vec3(vx, vy, vz)
                        }
                    }
                }
                KeralaRoadMeshBuilder.MAT_LATERITE_SHOULDER -> {
                    if (mx in 27f..49f && mz in -234f..-215f) {
                        sakthanSkirtTris++
                        val u0Pts = ArrayList<Vec3>(2)
                        for (off in intArrayOf(b0, b1, b2)) {
                            if (abs(verts[off + 6]) < 0.02f) {
                                val vx = verts[off]; val vy = verts[off + 1]; val vz = verts[off + 2]
                                skirtInnerVertKeys.add(quantKey(vx, vy, vz))
                                u0Pts.add(Vec3(vx, vy, vz))
                            }
                        }
                        if (u0Pts.size == 2) {
                            skirtInnerEdges.add(u0Pts[0] to u0Pts[1])
                        }
                    }
                }
                KeralaRoadMeshBuilder.MAT_KERB -> {
                    // Check Sakthan crosswalk corner curb height is uniform 0.15m (never dropped to 0m!)
                    if (mx in 32f..48f && mz in -232f..-212f) {
                        sakthanCurbTris++
                        val maxY = max(y0, max(y1, y2))
                        if (maxY < 0.13f) {
                            droppedSakthanCurbTris++
                        }
                    }
                    // Check Swaraj Round closed inner park island curb top-inner loop (u == 1.0f, strictly inner ring)
                    if (swarajRoad != null && ny > 0.85f && hypot(mx - swarajCx, mz - swarajCz) < swarajInnerMaxR) {
                        val u1Verts = ArrayList<Long>(2)
                        for (off in intArrayOf(b0, b1, b2)) {
                            if (abs(verts[off + 6] - 1.0f) < 0.02f) {
                                u1Verts.add(quantKey(verts[off], verts[off + 1], verts[off + 2]))
                            }
                        }
                        if (u1Verts.size == 2 && u1Verts[0] != u1Verts[1]) {
                            swarajInnerCurbEdges[u1Verts[0]] = (swarajInnerCurbEdges[u1Verts[0]] ?: 0) + 1
                            swarajInnerCurbEdges[u1Verts[1]] = (swarajInnerCurbEdges[u1Verts[1]] ?: 0) + 1
                        }
                    }
                }
            }
            vi += 3
        }

        fun distToSegmentXZ(p: Vec3, a: Vec3, b: Vec3): Float {
            val abx = b.x - a.x; val abz = b.z - a.z
            val ab2 = abx * abx + abz * abz
            if (ab2 < 1e-6f) return hypot(p.x - a.x, p.z - a.z)
            val t = (((p.x - a.x) * abx + (p.z - a.z) * abz) / ab2).coerceIn(0f, 1f)
            return hypot(p.x - (a.x + abx * t), p.z - (a.z + abz * t))
        }

        // Check outline smoothness & layer agreement around Sakthan crosswalk corner
        val sortedOuter = fpOuterByV.entries.sortedBy { it.key }.map { it.value }
        var sharpFpKinks = 0
        var matchedSkirtVerts = 0
        val unmatchedPts = ArrayList<String>()
        for (idx in sortedOuter.indices) {
            val p = sortedOuter[idx]
            val exactWeld = skirtInnerVertKeys.contains(quantKey(p.x, p.y, p.z))
            val edgeAligned = exactWeld || skirtInnerEdges.any { (a, b) -> distToSegmentXZ(p, a, b) < 0.02f }
            if (edgeAligned) {
                matchedSkirtVerts++
            } else {
                unmatchedPts.add(String.format(Locale.US, "(%.2f,%.2f,%.2f)", p.x, p.y, p.z))
            }
            if (idx > 0 && idx < sortedOuter.lastIndex) {
                val pPrev = sortedOuter[idx - 1]
                val pNext = sortedOuter[idx + 1]
                val d0x = p.x - pPrev.x; val d0z = p.z - pPrev.z
                val d1x = pNext.x - p.x; val d1z = pNext.z - p.z
                val l0 = hypot(d0x, d0z); val l1 = hypot(d1x, d1z)
                if (l0 > 0.08f && l1 > 0.08f) {
                    val dot = ((d0x * d1x + d0z * d1z) / (l0 * l1)).coerceIn(-1f, 1f)
                    val deg = Math.toDegrees(acos(dot.toDouble()))
                    if (deg > 28.0) sharpFpKinks++
                }
            }
        }
        val skirtMatchRatio = if (sortedOuter.isEmpty()) 0f else matchedSkirtVerts.toFloat() / sortedOuter.size
        val openSwarajCurbEnds = swarajInnerCurbEdges.values.count { it == 1 }

        assertEquals("Zero stray yellow tactile patches allowed on roadside curbs/drains", 0, strayTactileTris)
        assertEquals("Zero exposed bare concrete/drain/footpath vertical side faces allowed", 0, exposedSideFaceTris)
        assertTrue("Expected Sakthan crosswalk corner curb geometry", sakthanCurbTris >= 20)
        assertEquals("Curb must stay uniform 0.15m height around Sakthan crosswalk corner (zero dropped curb)", 0, droppedSakthanCurbTris)
        assertTrue("Expected smooth Sakthan footpath outer outline samples", sortedOuter.size >= 10)
        assertEquals("Sakthan footpath corner outline must be smoothly rounded (zero sharp V-kinks > 28 deg)", 0, sharpFpKinks)
        assertTrue("Sakthan outer grass border must weld continuously to footpath outline (got ${(skirtMatchRatio * 100f).toInt()}%)", skirtMatchRatio >= 0.85f)
        assertTrue("Expected continuous skirt border at Sakthan corner", sakthanSkirtTris >= 12)
        assertEquals("Swaraj Round closed island curb loop must have zero open ends", 0, openSwarajCurbEnds)
    }

    // -------------------------------------------------------------------------
    // 5. Multi-Angle Visual Verification Across ALL Required Map Locations
    // -------------------------------------------------------------------------

    private data class ViewShot(
        val fileName: String,
        val title: String,
        val eye: Vec3,
        val lookAt: Vec3,
        val fovDeg: Float = 62f,
        val maxDistM: Float = 180f
    )

    private class ContinuityZRenderer(val w: Int, val h: Int) {
        val colorBuf = IntArray(w * h)
        val zBuf = FloatArray(w * h)

        fun render(
            shot: ViewShot,
            verts: FloatArray,
            vCount: Int,
            boards: List<DirectionBoardSpec>
        ) {
            // Sky gradient
            for (y in 0 until h) {
                val t = (y.toFloat() / h).coerceIn(0f, 1f)
                val r = (120 * (1f - t) + 215 * t).toInt()
                val g = (165 * (1f - t) + 232 * t).toInt()
                val b = (210 * (1f - t) + 245 * t).toInt()
                val col = (0xFF shl 24) or (r shl 16) or (g shl 8) or b
                val rowOff = y * w
                for (x in 0 until w) {
                    colorBuf[rowOff + x] = col
                    zBuf[rowOff + x] = Float.POSITIVE_INFINITY
                }
            }

            val eye = shot.eye
            val target = shot.lookAt
            val isOverhead = abs(eye.y - target.y) > 28f && hypot(eye.x - target.x, eye.z - target.z) < 6f
            val dx0 = target.x - eye.x; val dy0 = target.y - eye.y; val dz0 = target.z - eye.z
            val dLen = sqrt(dx0 * dx0 + dy0 * dy0 + dz0 * dz0).coerceAtLeast(1e-4f)
            val fwdX = dx0 / dLen; val fwdY = dy0 / dLen; val fwdZ = dz0 / dLen

            val upRefX = 0f
            val upRefY = if (isOverhead) 0f else 1f
            val upRefZ = if (isOverhead) 1f else 0f
            var rx = fwdY * upRefZ - fwdZ * upRefY
            var ry = fwdZ * upRefX - fwdX * upRefZ
            var rz = fwdX * upRefY - fwdY * upRefX
            val rLen = sqrt(rx * rx + ry * ry + rz * rz).coerceAtLeast(1e-4f)
            rx /= rLen; ry /= rLen; rz /= rLen
            val ux = ry * fwdZ - rz * fwdY
            val uy = rz * fwdX - rx * fwdZ
            val uz = rx * fwdY - ry * fwdX

            val tanHalf = tan(Math.toRadians(shot.fovDeg * 0.5)).toFloat()
            val focal = (h * 0.5f) / tanHalf

            fun rasterizeClipped(
                cx0: Float, cy0: Float, cz0: Float,
                cx1: Float, cy1: Float, cz1: Float,
                cx2: Float, cy2: Float, cz2: Float,
                col: Int
            ) {
                val sx0 = w * 0.5f + (cx0 / cz0) * focal
                val sy0 = h * 0.5f - (cy0 / cz0) * focal
                val sx1 = w * 0.5f + (cx1 / cz1) * focal
                val sy1 = h * 0.5f - (cy1 / cz1) * focal
                val sx2 = w * 0.5f + (cx2 / cz2) * focal
                val sy2 = h * 0.5f - (cy2 / cz2) * focal

                val minX = max(0, floor(min(sx0, min(sx1, sx2))).toInt())
                val maxX = min(w - 1, ceil(max(sx0, max(sx1, sx2))).toInt())
                val minY = max(0, floor(min(sy0, min(sy1, sy2))).toInt())
                val maxY = min(h - 1, ceil(max(sy0, max(sy1, sy2))).toInt())
                if (minX > maxX || minY > maxY) return

                val area = (sx1 - sx0) * (sy2 - sy0) - (sy1 - sy0) * (sx2 - sx0)
                if (abs(area) < 0.04f) return
                val invArea = 1f / area

                for (py in minY..maxY) {
                    val rowOff = py * w
                    val pyf = py + 0.5f
                    for (px in minX..maxX) {
                        val pxf = px + 0.5f
                        val w0 = ((sx1 - pxf) * (sy2 - pyf) - (sy1 - pyf) * (sx2 - pxf)) * invArea
                        val w1 = ((sx2 - pxf) * (sy0 - pyf) - (sy2 - pyf) * (sx0 - pxf)) * invArea
                        val w2 = 1f - w0 - w1
                        if ((w0 >= -0.002f && w1 >= -0.002f && w2 >= -0.002f) ||
                            (w0 <= 0.002f && w1 <= 0.002f && w2 <= 0.002f)
                        ) {
                            val invZ = w0 / cz0 + w1 / cz1 + w2 / cz2
                            val z = if (invZ > 1e-6f) 1f / invZ else Float.POSITIVE_INFINITY
                            if (z > 0.30f && z < zBuf[rowOff + px]) {
                                zBuf[rowOff + px] = z
                                colorBuf[rowOff + px] = col
                            }
                        }
                    }
                }
            }

            fun drawTri(
                x0: Float, y0: Float, z0: Float,
                x1: Float, y1: Float, z1: Float,
                x2: Float, y2: Float, z2: Float,
                col: Int
            ) {
                val ax = x0 - eye.x; val ay = y0 - eye.y; val az = z0 - eye.z
                val bx = x1 - eye.x; val by = y1 - eye.y; val bz = z1 - eye.z
                val cx = x2 - eye.x; val cy = y2 - eye.y; val cz = z2 - eye.z

                val cz0 = ax * fwdX + ay * fwdY + az * fwdZ
                val cz1 = bx * fwdX + by * fwdY + bz * fwdZ
                val cz2 = cx * fwdX + cy * fwdY + cz * fwdZ
                val nearZ = 0.40f
                if (cz0 <= nearZ && cz1 <= nearZ && cz2 <= nearZ) return
                if (cz0 > shot.maxDistM && cz1 > shot.maxDistM && cz2 > shot.maxDistM) return

                val cx0 = ax * rx + ay * ry + az * rz; val cy0 = ax * ux + ay * uy + az * uz
                val cx1 = bx * rx + by * ry + bz * rz; val cy1 = bx * ux + by * uy + bz * uz
                val cx2 = cx * rx + cy * ry + cz * rz; val cy2 = cx * ux + cy * uy + cz * uz

                if (cz0 > nearZ && cz1 > nearZ && cz2 > nearZ) {
                    rasterizeClipped(cx0, cy0, cz0, cx1, cy1, cz1, cx2, cy2, cz2, col)
                    return
                }
                val inX = floatArrayOf(cx0, cx1, cx2)
                val inY = floatArrayOf(cy0, cy1, cy2)
                val inZ = floatArrayOf(cz0, cz1, cz2)
                val oX = FloatArray(4); val oY = FloatArray(4); val oZ = FloatArray(4)
                var oN = 0
                for (ei in 0..2) {
                    val ni = (ei + 1) % 3
                    val aIn = inZ[ei] > nearZ
                    val bIn = inZ[ni] > nearZ
                    if (aIn) {
                        oX[oN] = inX[ei]; oY[oN] = inY[ei]; oZ[oN] = inZ[ei]; oN++
                    }
                    if (aIn != bIn) {
                        val t = ((nearZ - inZ[ei]) / (inZ[ni] - inZ[ei])).coerceIn(0f, 1f)
                        oX[oN] = inX[ei] + (inX[ni] - inX[ei]) * t
                        oY[oN] = inY[ei] + (inY[ni] - inY[ei]) * t
                        oZ[oN] = nearZ
                        oN++
                    }
                }
                if (oN >= 3) rasterizeClipped(oX[0], oY[0], oZ[0], oX[1], oY[1], oZ[1], oX[2], oY[2], oZ[2], col)
                if (oN == 4) rasterizeClipped(oX[0], oY[0], oZ[0], oX[2], oY[2], oZ[2], oX[3], oY[3], oZ[3], col)
            }

            // Ground terrain plane at Y=0.00f
            run {
                val step = 10f
                val gxMin = floor((target.x - shot.maxDistM) / step).toInt()
                val gxMax = floor((target.x + shot.maxDistM) / step).toInt()
                val gzMin = floor((target.z - shot.maxDistM) / step).toInt()
                val gzMax = floor((target.z + shot.maxDistM) / step).toInt()
                val gCol = (0xFF shl 24) or (0x4A shl 16) or (0x6B shl 8) or 0x34
                for (gx in gxMin..gxMax) {
                    for (gz in gzMin..gzMax) {
                        val xA = gx * step; val xB = (gx + 1) * step
                        val zA = gz * step; val zB = (gz + 1) * step
                        if (hypot((xA + xB) * 0.5f - target.x, (zA + zB) * 0.5f - target.z) > shot.maxDistM + step) continue
                        drawTri(xA, 0f, zA, xB, 0f, zA, xB, 0f, zB, gCol)
                        drawTri(xA, 0f, zA, xB, 0f, zB, xA, 0f, zB, gCol)
                    }
                }
            }

            val sunX = 0.45f; val sunY = 0.78f; val sunZ = 0.42f
            val maxDistSq = (shot.maxDistM + 30f) * (shot.maxDistM + 30f)
            val stride = KeralaRoadMeshBuilder.FLOATS_PER_VERTEX
            var vi = 0
            while (vi + 2 < vCount) {
                val b0 = vi * stride
                val b1 = (vi + 1) * stride
                val b2 = (vi + 2) * stride
                val x0 = verts[b0]; val z0 = verts[b0 + 2]
                val dx = x0 - target.x; val dz = z0 - target.z
                if (dx * dx + dz * dz <= maxDistSq) {
                    val mId = ((verts[b0 + 11] + 0.5f) / 16f).toInt()
                    val nx = (verts[b0 + 3] + verts[b1 + 3] + verts[b2 + 3]) * 0.333f
                    val ny = (verts[b0 + 4] + verts[b1 + 4] + verts[b2 + 4]) * 0.333f
                    val nz = (verts[b0 + 5] + verts[b1 + 5] + verts[b2 + 5]) * 0.333f
                    val ndl = (nx * sunX + ny * sunY + nz * sunZ).coerceIn(0f, 1f)

                    // High-contrast material palette matching ROAD_PBR_FS for clear defect visibility
                    var rr = (verts[b0 + 8] + verts[b1 + 8] + verts[b2 + 8]) * 0.333f
                    var gg = (verts[b0 + 9] + verts[b1 + 9] + verts[b2 + 9]) * 0.333f
                    var bb = (verts[b0 + 10] + verts[b1 + 10] + verts[b2 + 10]) * 0.333f

                    when (mId) {
                        KeralaRoadMeshBuilder.MAT_PQC_CONCRETE -> {
                            // Medium concrete grey so signboard island boundary vs asphalt/footpath pops clearly
                            rr = 0.52f; gg = 0.54f; bb = 0.57f
                        }
                        KeralaRoadMeshBuilder.MAT_FOOTPATH -> {
                            // Warm interlocking brick tone
                            rr = 0.72f; gg = 0.62f; bb = 0.52f
                        }
                        KeralaRoadMeshBuilder.MAT_DRAIN_SLAB -> {
                            // Light drain cover grey
                            rr = 0.42f; gg = 0.44f; bb = 0.46f
                        }
                        KeralaRoadMeshBuilder.MAT_TACTILE -> {
                            // Unmistakable bright yellow so any stray yellow tactile patch stands out immediately
                            rr = 1.0f; gg = 0.90f; bb = 0.05f
                        }
                        KeralaRoadMeshBuilder.MAT_LATERITE_SHOULDER -> {
                            // Warm brown border so grass-inset continuity is crystal clear
                            rr = 0.54f; gg = 0.30f; bb = 0.16f
                        }
                        KeralaRoadMeshBuilder.MAT_ASPHALT, KeralaRoadMeshBuilder.MAT_TERMINAL_THRESHOLD -> {
                            rr = 0.11f; gg = 0.115f; bb = 0.125f
                        }
                    }

                    val shade = when (mId) {
                        KeralaRoadMeshBuilder.MAT_PAINT -> 0.96f + 0.04f * ndl
                        KeralaRoadMeshBuilder.MAT_KERB -> 0.72f + 0.32f * ndl
                        else -> 0.55f + 0.45f * ndl
                    }
                    val cR = (rr * shade * 255f).toInt().coerceIn(0, 255)
                    val cG = (gg * shade * 255f).toInt().coerceIn(0, 255)
                    val cB = (bb * shade * 255f).toInt().coerceIn(0, 255)
                    val col = (0xFF shl 24) or (cR shl 16) or (cG shl 8) or cB

                    val yLift = if (mId == KeralaRoadMeshBuilder.MAT_PAINT) 0.028f else 0f
                    drawTri(
                        x0, verts[b0 + 1] + yLift, z0,
                        verts[b1], verts[b1 + 1] + yLift, verts[b1 + 2],
                        verts[b2], verts[b2 + 1] + yLift, verts[b2 + 2],
                        col
                    )
                }
                vi += 3
            }

            // Render direction board posts + panels so we visually confirm anchoring to the grey island!
            fun drawPillarAndBox(cx: Float, baseY: Float, cz: Float, hx: Float, hY: Float, hz: Float, col: Int) {
                val topY = baseY + hY
                drawTri(cx - hx, topY, cz - hz, cx + hx, topY, cz - hz, cx + hx, topY, cz + hz, col)
                drawTri(cx - hx, topY, cz - hz, cx + hx, topY, cz + hz, cx - hx, topY, cz + hz, col)
                drawTri(cx - hx, baseY, cz - hz, cx + hx, baseY, cz - hz, cx + hx, topY, cz - hz, col)
                drawTri(cx - hx, baseY, cz - hz, cx + hx, topY, cz - hz, cx - hx, topY, cz - hz, col)
                drawTri(cx + hx, baseY, cz - hz, cx + hx, baseY, cz + hz, cx + hx, topY, cz + hz, col)
                drawTri(cx + hx, baseY, cz - hz, cx + hx, topY, cz + hz, cx + hx, topY, cz - hz, col)
                drawTri(cx + hx, baseY, cz + hz, cx - hx, baseY, cz + hz, cx - hx, topY, cz + hz, col)
                drawTri(cx + hx, baseY, cz + hz, cx - hx, topY, cz + hz, cx + hx, topY, cz + hz, col)
                drawTri(cx - hx, baseY, cz + hz, cx - hx, baseY, cz - hz, cx - hx, topY, cz - hz, col)
                drawTri(cx - hx, baseY, cz + hz, cx - hx, topY, cz - hz, cx - hx, topY, cz + hz, col)
            }

            val postCol = (0xFF shl 24) or (0xC5 shl 16) or (0xCC shl 8) or 0xD2
            val boardCol = (0xFF shl 24) or (0x12 shl 16) or (0x78 shl 8) or 0x3D
            for (b in boards) {
                val dx = b.centerX - target.x; val dz = b.centerZ - target.z
                if (dx * dx + dz * dz > maxDistSq) continue
                val postTop = b.centerY + b.heightM * 0.4f
                val postH = (postTop - b.groundY).coerceAtLeast(1.5f)
                drawPillarAndBox(b.pillar1X, b.groundY, b.pillar1Z, 0.14f, postH, 0.14f, postCol)
                drawPillarAndBox(b.pillar2X, b.groundY, b.pillar2Z, 0.14f, postH, 0.14f, postCol)
                drawPillarAndBox(b.centerX, b.centerY - b.heightM * 0.5f, b.centerZ, b.widthM * 0.45f, b.heightM, 0.18f, boardCol)
            }

            // Render bus terminal compound wall outlines so terminal wall clearance is directly visible
            val wallCol = (0xFF shl 24) or (0xE8 shl 16) or (0xE2 shl 8) or 0xD2
            for (t in com.bharatbussim.game.model.BusTerminalRegistry.allTerminals()) {
                val poly = t.plotPolygon
                for (pi in poly.indices) {
                    val a = poly[pi]
                    val b = poly[(pi + 1) % poly.size]
                    val mx = (a.x + b.x) * 0.5f; val mz = (a.z + b.z) * 0.5f
                    if (hypot(mx - target.x, mz - target.z) > shot.maxDistM + 60f) continue
                    val ex = b.x - a.x; val ez = b.z - a.z
                    val len = hypot(ex, ez).coerceAtLeast(0.1f)
                    val steps = max(1, (len / 4f).toInt())
                    for (si in 0 until steps) {
                        val u0 = si.toFloat() / steps; val u1 = (si + 1).toFloat() / steps
                        val px0 = a.x + ex * u0; val pz0 = a.z + ez * u0
                        val px1 = a.x + ex * u1; val pz1 = a.z + ez * u1
                        val sx = (px0 + px1) * 0.5f; val sz = (pz0 + pz1) * 0.5f
                        drawPillarAndBox(sx, 0f, sz, max(0.25f, abs(px1 - px0) * 0.5f), 2.1f, max(0.25f, abs(pz1 - pz0) * 0.5f), wallCol)
                    }
                }
            }
        }
    }

    @Test
    fun render_allRequiredLocationsMultiAngleVisualInspection() {
        val outDir = File("build/reports/road_continuity")
        outDir.mkdirs()

        val bellmouths = ThrissurRoadRepository.getJunctionBellmouths()
        fun findBellmouth(branchId: String): Vec3 {
            val bm = bellmouths.firstOrNull { it.branchRoadId == branchId }
            if (bm != null) return bm.centerPos
            val r = roadById[branchId]
            return r?.frames?.firstOrNull()?.pos ?: Vec3(0f, 0f, 0f)
        }
        fun chaseShot(file: String, title: String, roadId: String, frac: Float, sideOffset: Float = -3.0f, distBack: Float = 22f, height: Float = 6.2f): ViewShot {
            val road = roadById.getValue(roadId)
            val idx = ((road.frames.size - 1) * frac).toInt().coerceIn(0, road.frames.lastIndex)
            val f = road.frames[idx]
            val eye = Vec3(
                f.pos.x + f.right.x * sideOffset - f.tangent.x * distBack,
                f.pos.y + height,
                f.pos.z + f.right.z * sideOffset - f.tangent.z * distBack
            )
            val look = Vec3(
                f.pos.x + f.tangent.x * 26f,
                f.pos.y + 0.5f,
                f.pos.z + f.tangent.z * 26f
            )
            return ViewShot(file, title, eye, look, fovDeg = 64f, maxDistM = 190f)
        }

        val sakthanEntryBm = findBellmouth("ROAD_SAKTHAN_STAND_ENTRY")
        val sakthanOllurBm = findBellmouth("ROAD_SAKTHAN_TO_OLLUR")
        val vadakkeBm = findBellmouth("ROAD_VADAKKE_STAND_EXIT")
        val swarajRadialBm = findBellmouth("ROAD_SWARAJ_TO_WEST_FORT")
        val guruvayurBm = findBellmouth("ROAD_GURUVAYUR_TERMINAL_ENTRY")
        val chavakkadBm = findBellmouth("ROAD_CHAVAKKAD_TERMINAL_ENTRY")
        val triprayarBm = findBellmouth("ROAD_TRIPRAYAR_TERMINAL_ENTRY")
        val paliyekkaraCenter = Vec3(Zone3Nh544SouthRenderer.TOLL_CENTER_X, 0f, Zone3Nh544SouthRenderer.TOLL_CENTER_Z)
        val nattikaCenter = Vec3(Zone5Nh66CoastalRenderer.NATTIKA_CENTER_X, 0f, Zone5Nh66CoastalRenderer.NATTIKA_CENTER_Z)

        val sakthanCornerCenter = Vec3(40.0f, 0.15f, -221.0f)

        val shots = listOf(
            // 0. EXACT Sakthan Thampuran Crosswalk Corner from Regression Screenshot (Chase Closeup + Tight Overhead)
            ViewShot(
                "00_sakthan_crosswalk_corner_closeup.png",
                "SAKTHAN CROSSWALK CORNER — Exact Bus Chase Angle (REGRESSION CHECK)",
                Vec3(26.0f, 7.2f, -234.0f),
                Vec3(38.5f, 0.2f, -217.5f),
                fovDeg = 58f, maxDistM = 110f
            ),
            ViewShot(
                "00_sakthan_crosswalk_corner_overhead.png",
                "SAKTHAN CROSSWALK CORNER — Tight Overhead Zoom (CURB / PAVING / GRASS)",
                sakthanCornerCenter + Vec3(0f, 26f, -1.5f),
                sakthanCornerCenter,
                fovDeg = 56f, maxDistM = 80f
            ),
            ViewShot(
                "00b_sakthan_entry_corner_overhead.png",
                "SAKTHAN STAND ENTRY & STATION RD — Tight Overhead Zoom",
                Vec3(-4.0f, 34f, -118.5f),
                Vec3(-4.0f, 0.15f, -116.5f),
                fovDeg = 58f, maxDistM = 95f
            ),
            ViewShot(
                "00c_sakthan_ne_corner_chase.png",
                "SAKTHAN NE WALL CORNER — Exact Screenshot Angle",
                Vec3(61.0f, 5.2f, -162.0f),
                Vec3(38.0f, 0.5f, -124.0f),
                fovDeg = 58f, maxDistM = 110f
            ),
            ViewShot(
                "00d_sakthan_ne_corner_overhead.png",
                "SAKTHAN NE WALL CORNER — Overhead Zoom",
                Vec3(42.0f, 44.0f, -135.0f),
                Vec3(42.0f, 0.15f, -133.0f),
                fovDeg = 58f, maxDistM = 95f
            ),
            ViewShot(
                "00e_puthanpalli_acute_fork_overhead.png",
                "PUTHANPALLI / SAKTHAN ACUTE Y-FORK — Overhead Zoom",
                Vec3(42.0f, 44.0f, -97.0f),
                Vec3(42.0f, 0.15f, -95.0f),
                fovDeg = 58f, maxDistM = 95f
            ),
            ViewShot(
                "00f_sakthan_user_screenshot_angle.png",
                "SAKTHAN JUNCTION — Exact User Screenshot 3D Angle",
                Vec3(-26.0f, 7.5f, -121.0f),
                Vec3(8.0f, 0.5f, -124.0f),
                fovDeg = 64f, maxDistM = 130f
            ),
            ViewShot(
                "00g_kurumali_nh544_curve_overhead.png",
                "NH-544 KURUMALI TIGHT CURVE — Overhead Zoom",
                Vec3(1352.0f, 56f, -2098.0f),
                Vec3(1352.0f, 0.15f, -2096.0f),
                fovDeg = 60f, maxDistM = 130f
            ),
            // 1. Sakthan Thampuran (3 angles matching the user's screenshots!)
            ViewShot(
                "01_sakthan_junction_overhead.png",
                "SAKTHAN THAMPURAN — Junction & Stand Entry (OVERHEAD)",
                sakthanEntryBm + Vec3(0f, 62f, -2f),
                sakthanEntryBm,
                fovDeg = 62f, maxDistM = 140f
            ),
            ViewShot(
                "02_sakthan_ollur_overhead.png",
                "SAKTHAN THAMPURAN — Sakthan-Ollur Curve & Island (OVERHEAD)",
                sakthanOllurBm + Vec3(0f, 64f, -2f),
                sakthanOllurBm,
                fovDeg = 62f, maxDistM = 140f
            ),
            ViewShot(
                "03_sakthan_screenshot_angle.png",
                "SAKTHAN THAMPURAN — Low Chase Angle Across Junction",
                sakthanOllurBm + Vec3(-18f, 8.5f, -24f),
                sakthanOllurBm + Vec3(8f, 0.3f, 8f),
                fovDeg = 64f, maxDistM = 160f
            ),
            // 2. Vadakke Stand
            ViewShot(
                "04_vadakke_stand_overhead.png",
                "VADAKKE STAND — Exit & Arterial Junction (OVERHEAD)",
                vadakkeBm + Vec3(0f, 62f, -2f),
                vadakkeBm,
                fovDeg = 62f, maxDistM = 140f
            ),
            chaseShot("05_vadakke_stand_chase.png", "VADAKKE STAND — Approach (CHASE)", "ROAD_SWARAJ_TO_VADAKKE", 0.72f),
            // 3. Swaraj Round
            ViewShot(
                "06_swaraj_round_overhead.png",
                "SWARAJ ROUND — Roundabout & Radial Bellmouth (OVERHEAD)",
                swarajRadialBm + Vec3(0f, 70f, -2f),
                swarajRadialBm,
                fovDeg = 64f, maxDistM = 160f
            ),
            chaseShot("07_swaraj_round_chase.png", "SWARAJ ROUND — Clockwise Loop (CHASE)", "ROAD_SWARAJ_ROUND", 0.30f, sideOffset = 2.0f),
            // 4. Guruvayur
            ViewShot(
                "08_guruvayur_overhead.png",
                "GURUVAYUR — Stand Entry & SH69 Junction (OVERHEAD)",
                guruvayurBm + Vec3(0f, 66f, -2f),
                guruvayurBm,
                fovDeg = 62f, maxDistM = 150f
            ),
            chaseShot("09_guruvayur_chase.png", "GURUVAYUR — SH69 Approach (CHASE)", "ROAD_SH69_THRISSUR_MUTHUVARA_GURUVAYUR", 0.88f),
            // 5. Chavakkad (Beach / Coastal NH-66)
            ViewShot(
                "10_chavakkad_overhead.png",
                "CHAVAKKAD — Beach Road / NH-66 & Stand Junction (OVERHEAD)",
                chavakkadBm + Vec3(0f, 68f, -2f),
                chavakkadBm,
                fovDeg = 62f, maxDistM = 150f
            ),
            chaseShot("11_chavakkad_chase.png", "CHAVAKKAD — Coastal NH-66 (CHASE)", "ROAD_NH66_CHAVAKKAD_TO_TRIPRAYAR", 0.08f, sideOffset = -6.5f),
            // 6. Triprayar
            ViewShot(
                "12_triprayar_overhead.png",
                "TRIPRAYAR — NH-66 & Terminal Junction (OVERHEAD)",
                triprayarBm + Vec3(0f, 70f, -2f),
                triprayarBm,
                fovDeg = 62f, maxDistM = 155f
            ),
            chaseShot("13_triprayar_chase.png", "TRIPRAYAR — NH-66 & Service Road (CHASE)", "ROAD_NH66_CHAVAKKAD_TO_TRIPRAYAR", 0.86f, sideOffset = -6.5f),
            // 7. Paliyekkara Toll Plaza
            ViewShot(
                "14_paliyekkara_toll_overhead.png",
                "PALIYEKKARA TOLL PLAZA — North Flare & Island Taper (OVERHEAD)",
                Vec3(paliyekkaraCenter.x, 96f, Zone3Nh544SouthRenderer.TOLL_FLARE_NORTH_START_Z - 30f),
                Vec3(paliyekkaraCenter.x, 0f, Zone3Nh544SouthRenderer.TOLL_FLARE_NORTH_START_Z - 28f),
                fovDeg = 62f, maxDistM = 200f
            ),
            ViewShot(
                "15_paliyekkara_toll_chase.png",
                "PALIYEKKARA TOLL PLAZA — Approach Flare (CHASE)",
                Vec3(paliyekkaraCenter.x - 8f, 11f, Zone3Nh544SouthRenderer.TOLL_FLARE_NORTH_START_Z + 28f),
                paliyekkaraCenter + Vec3(0f, 1f, 0f),
                fovDeg = 64f, maxDistM = 220f
            ),
            // 8. Nattika Toll Plaza
            ViewShot(
                "16_nattika_toll_overhead.png",
                "NATTIKA TOLL PLAZA — North Flare & Island Taper (OVERHEAD)",
                Vec3(nattikaCenter.x, 96f, Zone5Nh66CoastalRenderer.NATTIKA_FLARE_NORTH_START_Z - 30f),
                Vec3(nattikaCenter.x, 0f, Zone5Nh66CoastalRenderer.NATTIKA_FLARE_NORTH_START_Z - 28f),
                fovDeg = 62f, maxDistM = 200f
            ),
            ViewShot(
                "17_nattika_toll_chase.png",
                "NATTIKA TOLL PLAZA — Approach Flare (CHASE)",
                Vec3(nattikaCenter.x - 8f, 11f, Zone5Nh66CoastalRenderer.NATTIKA_FLARE_NORTH_START_Z + 28f),
                nattikaCenter + Vec3(0f, 1f, 0f),
                fovDeg = 64f, maxDistM = 220f
            ),
            // 9. Ollur Junction (NH-544 & Sakthan-Ollur), Mannuthy Junction (NH-544 & Peechi), NH-66 Kottapuram Curve
            ViewShot(
                "18_ollur_junction_overhead.png",
                "OLLUR JUNCTION — Sakthan-Ollur & NH-544 (OVERHEAD)",
                Vec3(540f, 78f, -922f),
                Vec3(540f, 0.15f, -920f),
                fovDeg = 62f, maxDistM = 175f
            ),
            ViewShot(
                "19_mannuthy_junction_overhead.png",
                "MANNUTHY JUNCTION — NH-544 & Peechi Dam Rd (OVERHEAD)",
                Vec3(1058f, 78f, 206f),
                Vec3(1058f, 0.15f, 208f),
                fovDeg = 62f, maxDistM = 175f
            ),
            ViewShot(
                "20_kottapuram_curve_overhead.png",
                "NH-66 KOTTAPURAM CURVE & SERVICE ROAD (OVERHEAD)",
                Vec3(-1525f, 88f, -3727f),
                Vec3(-1525f, 0.15f, -3725f),
                fovDeg = 62f, maxDistM = 190f
            ),
            // 10. Full-map audit verification shots: Shoranur, Chalakudy, Peechi Dam, Kuthiran, Nattika, Railway, SH-69, Paliyekkara South
            ViewShot(
                "21_shoranur_terminal_overhead.png",
                "SHORANUR — Terminal & Station Junction (OVERHEAD)",
                Vec3(100f, 88f, 3072f),
                Vec3(100f, 0.15f, 3075f),
                fovDeg = 62f, maxDistM = 190f
            ),
            ViewShot(
                "22_chalakudy_terminal_overhead.png",
                "CHALAKUDY — NH-544 & Terminal Junction (OVERHEAD)",
                Vec3(2600f, 86f, -5318f),
                Vec3(2600f, 0.15f, -5315f),
                fovDeg = 62f, maxDistM = 190f
            ),
            ViewShot(
                "23_peechi_dam_terminal_overhead.png",
                "PEECHI DAM — Terminal Entry & Exit (OVERHEAD)",
                Vec3(3400f, 72f, 126f),
                Vec3(3400f, 0.15f, 128f),
                fovDeg = 62f, maxDistM = 165f
            ),
            ViewShot(
                "24_nh544_kuthiran_east_overhead.png",
                "NH-544 KUTHIRAN EAST — Highway & Tunnel Approach (OVERHEAD)",
                Vec3(3505f, 88f, 1159f),
                Vec3(3505f, 0.15f, 1162f),
                fovDeg = 62f, maxDistM = 190f
            ),
            ViewShot(
                "25_nh66_nattika_service_overhead.png",
                "NH-66 CHAVAKKAD-TRIPRAYAR — Service / Toll Transition (OVERHEAD)",
                Vec3(-2518f, 88f, -1702f),
                Vec3(-2518f, 0.15f, -1700f),
                fovDeg = 62f, maxDistM = 190f
            ),
            ViewShot(
                "26_railway_puthanpalli_overhead.png",
                "THRISSUR RAILWAY & PUTHANPALLI LINK (OVERHEAD)",
                Vec3(10f, 86f, -102f),
                Vec3(10f, 0.15f, -100f),
                fovDeg = 62f, maxDistM = 185f
            ),
            ViewShot(
                "27_sh69_guruvayur_curve_overhead.png",
                "SH-69 GURUVAYUR APPROACH CURVE (OVERHEAD)",
                Vec3(-2650f, 82f, 1200f),
                Vec3(-2650f, 0.15f, 1202f),
                fovDeg = 62f, maxDistM = 180f
            ),
            ViewShot(
                "28_nh544_paliyekkara_south_overhead.png",
                "NH-544 PALIYEKKARA SOUTH — Service / Flare Transition (OVERHEAD)",
                Vec3(1035f, 88f, -1946f),
                Vec3(1035f, 0.15f, -1944f),
                fovDeg = 62f, maxDistM = 190f
            ),
            ViewShot(
                "29_west_fort_sh69_overhead.png",
                "WEST FORT — SH-69 & West Fort Junction (OVERHEAD)",
                Vec3(-275f, 82f, -50f),
                Vec3(-275f, 0.15f, -48f),
                fovDeg = 62f, maxDistM = 180f
            ),
            ViewShot(
                "30_kanjani_junction_overhead.png",
                "KANJANI JUNCTION — SH-61 & Guruvayur Road (OVERHEAD)",
                Vec3(-2088f, 82f, -190f),
                Vec3(-2088f, 0.15f, -188f),
                fovDeg = 62f, maxDistM = 180f
            ),
            ViewShot(
                "31_sh61_triprayar_junction_overhead.png",
                "SH-61 & NH-66 JUNCTION — Triprayar North (OVERHEAD)",
                Vec3(-2780f, 82f, -1221f),
                Vec3(-2780f, 0.15f, -1219f),
                fovDeg = 62f, maxDistM = 180f
            ),
            ViewShot(
                "32_shoranur_station_overhead.png",
                "SHORANUR RAILWAY STATION — Entry & Exit Junction (OVERHEAD)",
                Vec3(90f, 82f, 3223f),
                Vec3(90f, 0.15f, 3225f),
                fovDeg = 62f, maxDistM = 180f
            ),
            // 11. Deep-audit shots: Fuel stations, Kuthiran portals, river bridges, tight curves, & boundary ends
            ViewShot(
                "33_fuel_pattikkad_nh544_overhead.png",
                "FUEL STATION — Pattikkad NH-544 East (OVERHEAD)",
                Vec3(1675f, 82f, 1078f),
                Vec3(1675f, 0.15f, 1080f),
                fovDeg = 62f, maxDistM = 180f
            ),
            ViewShot(
                "34_fuel_vadanappally_nh66_overhead.png",
                "FUEL STATION — Vadanappally NH-66 & Service Road (OVERHEAD)",
                Vec3(-3225f, 86f, -667f),
                Vec3(-3225f, 0.15f, -665f),
                fovDeg = 62f, maxDistM = 185f
            ),
            ViewShot(
                "35_fuel_mundur_sh69_overhead.png",
                "FUEL STATION — Mundur SH-69 (OVERHEAD)",
                Vec3(-1740f, 78f, 1023f),
                Vec3(-1740f, 0.15f, 1025f),
                fovDeg = 62f, maxDistM = 175f
            ),
            ViewShot(
                "36_fuel_mathilakam_nh66_overhead.png",
                "FUEL STATION — Mathilakam NH-66 South (OVERHEAD)",
                Vec3(-1815f, 86f, -3337f),
                Vec3(-1815f, 0.15f, -3335f),
                fovDeg = 62f, maxDistM = 185f
            ),
            ViewShot(
                "37_kuthiran_west_portal_overhead.png",
                "KUTHIRAN WEST PORTAL — Y-Split Approach (OVERHEAD)",
                Vec3(1950f, 92f, 1138f),
                Vec3(1950f, 0.15f, 1140f),
                fovDeg = 62f, maxDistM = 200f
            ),
            ViewShot(
                "38_kuthiran_east_portal_overhead.png",
                "KUTHIRAN EAST PORTAL — Y-Merge Exit (OVERHEAD)",
                Vec3(3325f, 92f, 1138f),
                Vec3(3325f, 0.15f, 1140f),
                fovDeg = 62f, maxDistM = 200f
            ),
            ViewShot(
                "39_kurumali_bridge_curve_overhead.png",
                "KURUMALI RIVER BRIDGE — North Approach & Tight Curve (OVERHEAD)",
                Vec3(1358f, 88f, -2107f),
                Vec3(1358f, 0.15f, -2105f),
                fovDeg = 62f, maxDistM = 195f
            ),
            ViewShot(
                "40_chettuva_bridge_approach_overhead.png",
                "CHETTUVA BACKWATERS BRIDGE — North Approach (OVERHEAD)",
                Vec3(-3664f, 88f, 403f),
                Vec3(-3664f, 0.15f, 405f),
                fovDeg = 62f, maxDistM = 195f
            ),
            ViewShot(
                "41_bharathappuzha_bridge_overhead.png",
                "BHARATHAPPUZHA BRIDGE — South Approach SH-22 (OVERHEAD)",
                Vec3(100f, 86f, 2628f),
                Vec3(100f, 0.15f, 2630f),
                fovDeg = 62f, maxDistM = 190f
            ),
            ViewShot(
                "42_chalakudy_bridge_south_overhead.png",
                "CHALAKUDY RIVER BRIDGE — South Approach NH-544 (OVERHEAD)",
                Vec3(2596f, 88f, -5212f),
                Vec3(2596f, 0.15f, -5210f),
                fovDeg = 62f, maxDistM = 195f
            ),
            ViewShot(
                "43_wadakkanchery_rob_overhead.png",
                "WADAKKANCHERY ROB — SH-22 Approach & Curve (OVERHEAD)",
                Vec3(98f, 84f, 1530f),
                Vec3(98f, 0.15f, 1532f),
                fovDeg = 62f, maxDistM = 185f
            ),
            ViewShot(
                "44_chavakkad_nh66_north_end_overhead.png",
                "CHAVAKKAD NORTH — NH-66 Boundary & Junction (OVERHEAD)",
                Vec3(-4514f, 86f, 1020f),
                Vec3(-4514f, 0.15f, 1022f),
                fovDeg = 62f, maxDistM = 190f
            ),
            ViewShot(
                "45_kurumali_bridge_south_curve_overhead.png",
                "KURUMALI RIVER BRIDGE — South Approach Curve (OVERHEAD)",
                Vec3(1380f, 88f, -2432f),
                Vec3(1380f, 0.15f, -2430f),
                fovDeg = 62f, maxDistM = 195f
            ),
            ViewShot(
                "46_chalakudy_bridge_north_curve_overhead.png",
                "CHALAKUDY RIVER BRIDGE — North Approach Curve (OVERHEAD)",
                Vec3(2580f, 88f, -4777f),
                Vec3(2580f, 0.15f, -4775f),
                fovDeg = 62f, maxDistM = 195f
            ),
            ViewShot(
                "47_chettuva_bridge_south_curve_overhead.png",
                "CHETTUVA BACKWATERS BRIDGE — South Approach Curve (OVERHEAD)",
                Vec3(-3650f, 88f, -67f),
                Vec3(-3650f, 0.15f, -65f),
                fovDeg = 62f, maxDistM = 195f
            )
        )

        val renderer = ContinuityZRenderer(960, 540)
        for (shot in shots) {
            renderer.render(shot, built.vertexFloats, built.vertexCount, boards)
            val img = BufferedImage(renderer.w, renderer.h, BufferedImage.TYPE_INT_ARGB)
            img.setRGB(0, 0, renderer.w, renderer.h, renderer.colorBuf, 0, renderer.w)
            val g: Graphics2D = img.createGraphics()
            g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON)
            g.color = Color(14, 18, 26, 215)
            g.fillRect(0, 0, renderer.w, 34)
            g.color = Color.WHITE
            g.font = Font("SansSerif", Font.BOLD, 15)
            g.drawString(shot.title, 14, 22)
            g.dispose()
            ImageIO.write(img, "png", File(outDir, shot.fileName))
        }

        val written = outDir.listFiles()?.count { it.name.endsWith(".png") } ?: 0
        assertEquals("All ${shots.size} multi-angle verification screenshots must render", shots.size, written)
    }

    @Test
    fun validate_lateriteSliversTollFlaresServiceClearsAndTerminalGates() {
        val stride = KeralaRoadMeshBuilder.FLOATS_PER_VERTEX
        val vCount = built.vertexCount
        val vf = built.vertexFloats

        // 1. Zero brown laterite needle/sliver triangles anywhere on the entire road network
        val slivers = ArrayList<String>()
        for (vi in 0 until vCount step 3) {
            val mat = ((vf[vi * stride + 11] + 0.5f) / 16f).toInt()
            if (mat != KeralaRoadMeshBuilder.MAT_LATERITE_SHOULDER) continue
            val x0 = vf[vi * stride]; val z0 = vf[vi * stride + 2]
            val x1 = vf[(vi + 1) * stride]; val z1 = vf[(vi + 1) * stride + 2]
            val x2 = vf[(vi + 2) * stride]; val z2 = vf[(vi + 2) * stride + 2]
            val d01 = hypot(x1 - x0, z1 - z0)
            val d12 = hypot(x2 - x1, z2 - z1)
            val d20 = hypot(x0 - x2, z0 - z2)
            val maxE = max(d01, max(d12, d20))
            val area2 = abs((x1 - x0) * (z2 - z0) - (z1 - z0) * (x2 - x0))
            if (maxE > 2.5f && area2 < maxE * 0.15f) {
                slivers.add(String.format(Locale.US, "maxE=%.2f area2=%.3f at (%.1f,%.1f)", maxE, area2, x0, z0))
            }
        }
        assertTrue(
            "Found ${slivers.size} brown laterite sliver triangles: ${slivers.take(8).joinToString("; ")}",
            slivers.isEmpty()
        )

        // 2. Zero half-width jumps > 0.30m across Paliyekkara & Nattika toll flare boundaries
        val tollBoundaryChecks = listOf(
            Triple("ROAD_NH544_MANNUTHY_TO_PALIYEKKARA", Zone3Nh544SouthRenderer.TOLL_FLARE_NORTH_START_Z, "Paliyekkara North"),
            Triple("ROAD_NH544_PALIYEKKARA_TO_CHALAKUDY", Zone3Nh544SouthRenderer.TOLL_FLARE_SOUTH_END_Z, "Paliyekkara South"),
            Triple("ROAD_NH66_CHAVAKKAD_TO_TRIPRAYAR", Zone5Nh66CoastalRenderer.NATTIKA_FLARE_NORTH_START_Z, "Nattika North"),
            Triple("ROAD_NH66_CHAVAKKAD_TO_TRIPRAYAR", Zone5Nh66CoastalRenderer.NATTIKA_FLARE_SOUTH_END_Z, "Nattika South")
        )
        for ((roadId, zBoundary, label) in tollBoundaryChecks) {
            val frames = roadById.getValue(roadId).frames
            for (i in 0 until frames.lastIndex) {
                val a = frames[i]; val b = frames[i + 1]
                val midZ = (a.pos.z + b.pos.z) * 0.5f
                if (abs(midZ - zBoundary) < 28f) {
                    val dh = abs(b.halfWidthM - a.halfWidthM)
                    val ds = hypot(b.pos.x - a.pos.x, b.pos.z - a.pos.z).coerceAtLeast(0.4f)
                    val slope = dh / ds
                    assertTrue(
                        "$label halfWidthM slope too steep at z=${a.pos.z}: ${a.halfWidthM} -> ${b.halfWidthM} (dh=$dh, ds=$ds, slope=$slope)",
                        slope <= 0.48f
                    )
                    if (abs(midZ - zBoundary) < 2.0f) {
                        assertTrue(
                            "$label halfWidthM boundary step at z=$midZ: ${a.halfWidthM} -> ${b.halfWidthM} (dh=$dh)",
                            dh <= 0.15f
                        )
                    }
                }
            }
        }

        // 3. Chavakkad service road stops well clear of ROAD_CHAVAKKAD_TERMINAL_EXIT bellmouth
        val chavakkadRoad = roadById.getValue("ROAD_NH66_CHAVAKKAD_TO_TRIPRAYAR")
        val chavakkadPlan = KeralaMedianAndServiceBuilder.ensurePlans(roads)[chavakkadRoad.id]
        val chavExitBm = ThrissurRoadRepository.getJunctionBellmouths()
            .first { it.branchRoadId == "ROAD_CHAVAKKAD_TERMINAL_EXIT" }
        if (chavakkadPlan != null) {
            for (f in chavakkadRoad.frames) {
                if (hypot(f.pos.x - chavExitBm.centerPos.x, f.pos.z - chavExitBm.centerPos.z) < 30f) {
                    for (side in floatArrayOf(-1f, 1f)) {
                        assertEquals(
                            "Chavakkad service road must be 0 near CHAVAKKAD_TERMINAL_EXIT (z=${f.pos.z})",
                            0f, chavakkadPlan.serviceOffsetAt(f.cumulativeDist, side), 1e-4f
                        )
                    }
                }
            }
        }

        // 4. Zero bus terminal gate apron bulges (> 5.12m within 22m of any bus stand gate)
        val gateRoadIds = com.bharatbussim.game.model.BusTerminalRegistry.allTerminals()
            .flatMap { listOf(it.entryRoadId, it.exitRoadId) }
            .filter { it != "ROAD_SAKTHAN_TO_SWARAJ" }
        for (gid in gateRoadIds) {
            val road = roadById[gid] ?: continue
            val frames = road.frames
            val totalLen = frames.last().cumulativeDist
            val atStart = com.bharatbussim.game.model.BusTerminalRegistry.isTerminalExitRoad(gid)
            for (f in frames) {
                val distFromGate = if (atStart) f.cumulativeDist else totalLen - f.cumulativeDist
                if (distFromGate < 22f) {
                    assertTrue(
                        "$gid gate approach at dist=$distFromGate bulged to hw=${f.halfWidthM}",
                        f.halfWidthM <= 5.12f
                    )
                }
            }
        }

        // 5. Verify zero kerb triangles intrude inside divided NH66 / NH544 driving lanes and bellmouth throats clear trunk edges
        for (divId in listOf("ROAD_NH66_CHAVAKKAD_TO_TRIPRAYAR", "ROAD_NH544_MANNUTHY_TO_PALIYEKKARA")) {
            val divRoad = roadById[divId] ?: continue
            val intruders = ArrayList<String>()
            val frames = divRoad.frames
            for (vi in 0 until vCount step 3) {
                val mat = ((vf[vi * stride + 11] + 0.5f) / 16f).toInt()
                if (mat != KeralaRoadMeshBuilder.MAT_KERB) continue
                val mx = (vf[vi * stride] + vf[(vi + 1) * stride] + vf[(vi + 2) * stride]) / 3f
                val mz = (vf[vi * stride + 2] + vf[(vi + 1) * stride + 2] + vf[(vi + 2) * stride + 2]) / 3f
                var bestD = Float.MAX_VALUE
                var bestSegIdx = 0
                var bestU = 0f
                for (fi in 0 until frames.lastIndex) {
                    val a = frames[fi].pos
                    val b = frames[fi + 1].pos
                    val vx = b.x - a.x
                    val vz = b.z - a.z
                    val lenSq = (vx * vx + vz * vz).coerceAtLeast(1e-6f)
                    val u = (((mx - a.x) * vx + (mz - a.z) * vz) / lenSq).coerceIn(0f, 1f)
                    val px = a.x + vx * u
                    val pz = a.z + vz * u
                    val d = hypot(mx - px, mz - pz)
                    if (d < bestD) { bestD = d; bestSegIdx = fi; bestU = u }
                }
                val fa = frames[bestSegIdx]
                val fb = frames[bestSegIdx + 1]
                val interpHw = fa.halfWidthM + (fb.halfWidthM - fa.halfWidthM) * bestU
                if (bestD > interpHw + 1.0f) continue
                val tx = fa.tangent.x + (fb.tangent.x - fa.tangent.x) * bestU
                val tz = fa.tangent.z + (fb.tangent.z - fa.tangent.z) * bestU
                val tLen = hypot(tx, tz).coerceAtLeast(1e-4f)
                val ntx = tx / tLen
                val ntz = tz / tLen
                val nrx = ntz
                val nrz = -ntx
                val interpPos = com.bharatbussim.game.model.Vec3(
                    fa.pos.x + (fb.pos.x - fa.pos.x) * bestU,
                    fa.pos.y + (fb.pos.y - fa.pos.y) * bestU,
                    fa.pos.z + (fb.pos.z - fa.pos.z) * bestU
                )
                val interpF = fa.copy(
                    pos = interpPos,
                    tangent = com.bharatbussim.game.model.Vec3(ntx, 0f, ntz),
                    right = com.bharatbussim.game.model.Vec3(nrx, 0f, nrz),
                    cumulativeDist = fa.cumulativeDist + (fb.cumulativeDist - fa.cumulativeDist) * bestU,
                    halfWidthM = interpHw,
                    medianHalfWidthM = fa.medianHalfWidthM + (fb.medianHalfWidthM - fa.medianHalfWidthM) * bestU
                )
                val along = (mx - interpPos.x) * ntx + (mz - interpPos.z) * ntz
                if ((bestSegIdx == 0 && along < -0.25f) ||
                    (bestSegIdx == frames.lastIndex - 1 && along > 0.25f)
                ) continue
                val lat = (mx - interpPos.x) * nrx + (mz - interpPos.z) * nrz
                val edge = KeralaRoadMeshBuilder.carriagewayEdgeMag(divRoad, interpF, if (lat >= 0f) 1f else -1f)
                val innerGuard = max(1.45f, interpF.medianHalfWidthM + 0.45f)
                if (abs(lat) in innerGuard..(edge - 0.55f) && abs(along) < 4f) {
                    intruders.add(String.format(Locale.US, "(%.2f,%.2f lat=%.2f edge=%.2f)", mx, mz, lat, edge))
                }
            }
            assertTrue(
                "$divId had ${intruders.size} kerb triangles intruding into driving lanes: ${intruders.take(6).joinToString("; ")}",
                intruders.isEmpty()
            )
        }
        for (bm in ThrissurRoadRepository.getJunctionBellmouths()) {
            val trunk = roadById[bm.trunkRoadId] ?: continue
            val bDistToTrunk = trunk.frames.minOf { hypot(bm.bThroat.pos.x - it.pos.x, bm.bThroat.pos.z - it.pos.z) }
            assertTrue(
                "Bellmouth ${bm.branchRoadId} throat too close to ${bm.trunkRoadId} centerline (dist=$bDistToTrunk)",
                bDistToTrunk >= bm.tCenter.halfWidthM + 1.5f
            )
        }
    }
}

