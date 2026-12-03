package com.bharatbussim.game.scenery

import com.bharatbussim.game.model.ThrissurLaneLayout
import com.bharatbussim.game.model.RoadFrame
import com.bharatbussim.game.model.ThrissurOsmRoad
import com.bharatbussim.game.model.ThrissurRoadRepository
import com.bharatbussim.game.model.ThrissurTrafficSystem
import com.bharatbussim.game.model.TrafficRenderInstance
import com.bharatbussim.game.model.TrafficSignalAspect
import com.bharatbussim.game.model.Vec3
import com.bharatbussim.game.ui.HighwayWBeamGuardrailRenderer
import com.bharatbussim.game.ui.KeralaMedianAndServiceBuilder
import com.bharatbussim.game.ui.KeralaRoadMeshBuilder
import com.bharatbussim.game.ui.MuthuvaraLcPhase
import com.bharatbussim.game.ui.Zone3Nh544SouthRenderer
import com.bharatbussim.game.ui.Zone5Nh66CoastalRenderer
import org.junit.Assert.assertTrue
import org.junit.Test
import java.awt.Color
import java.awt.Font
import java.awt.Graphics2D
import java.awt.RenderingHints
import java.awt.image.BufferedImage
import java.io.File
import javax.imageio.ImageIO
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.floor
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin
import kotlin.math.tan

/**
 * Renders 3D Z-buffered perspective (Driver & Chase views) + Overhead Plan screenshots directly
 * from the real built road, median, service road, bridge, toll, tunnel, scenery & traffic buffers
 * for honest visual inspection of NH 544 & NH 66 6-lane widening and mixed medians.
 */
class Nh544Nh66VisualVerificationRenderTest {

    private data class CamSpec(
        val fileName: String,
        val title: String,
        val eye: Vec3,
        val lookAt: Vec3,
        val fovDeg: Float = 66f,
        val maxDistM: Float = 260f,
        val overheadBeforeHalfW: Float? = null,
        val roadIdFilter: String? = null
    )

    private class ZBufferRenderer(val w: Int, val h: Int) {
        val colorBuf = IntArray(w * h)
        val zBuf = FloatArray(w * h)

        fun clear(skyTopRgb: Int, skyHorizonRgb: Int) {
            for (y in 0 until h) {
                val t = (y.toFloat() / h).coerceIn(0f, 1f)
                val r = (((skyTopRgb shr 16) and 0xFF) * (1f - t) + ((skyHorizonRgb shr 16) and 0xFF) * t).toInt()
                val g = (((skyTopRgb shr 8) and 0xFF) * (1f - t) + ((skyHorizonRgb shr 8) and 0xFF) * t).toInt()
                val b = ((skyTopRgb and 0xFF) * (1f - t) + (skyHorizonRgb and 0xFF) * t).toInt()
                val rowCol = (0xFF shl 24) or (r shl 16) or (g shl 8) or b
                val rowOff = y * w
                for (x in 0 until w) {
                    colorBuf[rowOff + x] = rowCol
                    zBuf[rowOff + x] = Float.POSITIVE_INFINITY
                }
            }
        }

        fun renderView(
            eye: Vec3,
            target: Vec3,
            fovDeg: Float,
            maxDistM: Float,
            roadVerts: FloatArray,
            roadVertCount: Int,
            sceneryInstances: List<SceneryInstance>,
            sceneryAssets: Map<String, SceneryModelAsset>,
            trafficVehicles: Pair<Array<TrafficRenderInstance>, Int>
        ) {
            clear(0x7FA8D2, 0xDCEAF4)
            val isOverhead = abs(eye.y - target.y) > 45f && hypot(eye.x - target.x, eye.z - target.z) < 5f
            val fwdX: Float; val fwdY: Float; val fwdZ: Float
            run {
                val dx = target.x - eye.x
                val dy = target.y - eye.y
                val dz = target.z - eye.z
                val len = kotlin.math.sqrt(dx * dx + dy * dy + dz * dz).coerceAtLeast(1e-4f)
                fwdX = dx / len; fwdY = dy / len; fwdZ = dz / len
            }
            val upRefX = 0f
            val upRefY = if (isOverhead) 0f else 1f
            val upRefZ = if (isOverhead) 1f else 0f
            // right = normalize(cross(fwd, upRef))
            var rx = fwdY * upRefZ - fwdZ * upRefY
            var ry = fwdZ * upRefX - fwdX * upRefZ
            var rz = fwdX * upRefY - fwdY * upRefX
            val rLen = kotlin.math.sqrt(rx * rx + ry * ry + rz * rz).coerceAtLeast(1e-4f)
            rx /= rLen; ry /= rLen; rz /= rLen
            // camUp = cross(right, fwd)
            val ux = ry * fwdZ - rz * fwdY
            val uy = rz * fwdX - rx * fwdZ
            val uz = rx * fwdY - ry * fwdX

            val aspect = w.toFloat() / h.toFloat()
            val tanHalfFov = tan(Math.toRadians(fovDeg * 0.5)).toFloat()
            val focalY = (h * 0.5f) / tanHalfFov
            val focalX = focalY

            fun rasterizeClippedTri(
                cx0: Float, cy0: Float, cz0: Float, c0: Int,
                cx1: Float, cy1: Float, cz1: Float, c1: Int,
                cx2: Float, cy2: Float, cz2: Float, c2: Int
            ) {
                val sx0 = w * 0.5f + (cx0 / cz0) * focalX
                val sy0 = h * 0.5f - (cy0 / cz0) * focalY
                val sx1 = w * 0.5f + (cx1 / cz1) * focalX
                val sy1 = h * 0.5f - (cy1 / cz1) * focalY
                val sx2 = w * 0.5f + (cx2 / cz2) * focalX
                val sy2 = h * 0.5f - (cy2 / cz2) * focalY

                val minX = max(0, floor(min(sx0, min(sx1, sx2))).toInt())
                val maxX = min(w - 1, kotlin.math.ceil(max(sx0, max(sx1, sx2))).toInt())
                val minY = max(0, floor(min(sy0, min(sy1, sy2))).toInt())
                val maxY = min(h - 1, kotlin.math.ceil(max(sy0, max(sy1, sy2))).toInt())
                if (minX > maxX || minY > maxY) return

                val area = (sx1 - sx0) * (sy2 - sy0) - (sy1 - sy0) * (sx2 - sx0)
                if (abs(area) < 0.05f) return
                val invArea = 1f / area

                // Slight depth fog into horizon for photorealistic depth perception
                val avgZ = (cz0 + cz1 + cz2) * 0.333f
                val fog = ((avgZ - 90f) / max(maxDistM - 90f, 80f)).coerceIn(0f, 0.72f)
                val rAvg = (((((c0 shr 16) and 0xFF) + ((c1 shr 16) and 0xFF) + ((c2 shr 16) and 0xFF)) / 3f) * (1f - fog) + 220f * fog).toInt().coerceIn(0, 255)
                val gAvg = (((((c0 shr 8) and 0xFF) + ((c1 shr 8) and 0xFF) + ((c2 shr 8) and 0xFF)) / 3f) * (1f - fog) + 234f * fog).toInt().coerceIn(0, 255)
                val bAvg = ((((c0 and 0xFF) + (c1 and 0xFF) + (c2 and 0xFF)) / 3f) * (1f - fog) + 244f * fog).toInt().coerceIn(0, 255)
                val col = (0xFF shl 24) or (rAvg shl 16) or (gAvg shl 8) or bAvg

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
                            if (z > 0.35f && z < zBuf[rowOff + px]) {
                                zBuf[rowOff + px] = z
                                colorBuf[rowOff + px] = col
                            }
                        }
                    }
                }
            }

            fun projectAndDrawTri(
                x0: Float, y0: Float, z0: Float, c0: Int,
                x1: Float, y1: Float, z1: Float, c1: Int,
                x2: Float, y2: Float, z2: Float, c2: Int
            ) {
                val dx0 = x0 - eye.x; val dy0 = y0 - eye.y; val dz0 = z0 - eye.z
                val dx1 = x1 - eye.x; val dy1 = y1 - eye.y; val dz1 = z1 - eye.z
                val dx2 = x2 - eye.x; val dy2 = y2 - eye.y; val dz2 = z2 - eye.z

                val cz0 = dx0 * fwdX + dy0 * fwdY + dz0 * fwdZ
                val cz1 = dx1 * fwdX + dy1 * fwdY + dz1 * fwdZ
                val cz2 = dx2 * fwdX + dy2 * fwdY + dz2 * fwdZ
                val nearZ = 0.45f
                if (cz0 <= nearZ && cz1 <= nearZ && cz2 <= nearZ) return
                if (cz0 > maxDistM && cz1 > maxDistM && cz2 > maxDistM) return

                val cx0 = dx0 * rx + dy0 * ry + dz0 * rz
                val cy0 = dx0 * ux + dy0 * uy + dz0 * uz
                val cx1 = dx1 * rx + dy1 * ry + dz1 * rz
                val cy1 = dx1 * ux + dy1 * uy + dz1 * uz
                val cx2 = dx2 * rx + dy2 * ry + dz2 * rz
                val cy2 = dx2 * ux + dy2 * uy + dz2 * uz

                if (cz0 > nearZ && cz1 > nearZ && cz2 > nearZ) {
                    rasterizeClippedTri(cx0, cy0, cz0, c0, cx1, cy1, cz1, c1, cx2, cy2, cz2, c2)
                    return
                }

                // Near-plane clipping in camera space (guarantees zero foreground road quads vanish!)
                val inVx = floatArrayOf(cx0, cx1, cx2)
                val inVy = floatArrayOf(cy0, cy1, cy2)
                val inVz = floatArrayOf(cz0, cz1, cz2)
                val inVc = intArrayOf(c0, c1, c2)
                val outX = FloatArray(4); val outY = FloatArray(4); val outZ = FloatArray(4); val outC = IntArray(4)
                var outN = 0
                for (ei in 0..2) {
                    val ni = (ei + 1) % 3
                    val aIn = inVz[ei] > nearZ
                    val bIn = inVz[ni] > nearZ
                    if (aIn) {
                        outX[outN] = inVx[ei]; outY[outN] = inVy[ei]; outZ[outN] = inVz[ei]; outC[outN] = inVc[ei]; outN++
                    }
                    if (aIn != bIn) {
                        val t = ((nearZ - inVz[ei]) / (inVz[ni] - inVz[ei])).coerceIn(0f, 1f)
                        outX[outN] = inVx[ei] + (inVx[ni] - inVx[ei]) * t
                        outY[outN] = inVy[ei] + (inVy[ni] - inVy[ei]) * t
                        outZ[outN] = nearZ
                        outC[outN] = if (aIn) inVc[ei] else inVc[ni]
                        outN++
                    }
                }
                if (outN >= 3) {
                    rasterizeClippedTri(outX[0], outY[0], outZ[0], outC[0], outX[1], outY[1], outZ[1], outC[1], outX[2], outY[2], outZ[2], outC[2])
                }
                if (outN == 4) {
                    rasterizeClippedTri(outX[0], outY[0], outZ[0], outC[0], outX[2], outY[2], outZ[2], outC[2], outX[3], outY[3], outZ[3], outC[3])
                }
            }

            // 1. Ground base terrain slab under view (exact TERRAIN_BASE_Y = 0.00f so road at +0.06m never clips!)
            run {
                val gY = 0.00f
                val step = 12f
                val gxMin = floor((eye.x - maxDistM) / step).toInt()
                val gxMax = floor((eye.x + maxDistM) / step).toInt()
                val gzMin = floor((eye.z - maxDistM) / step).toInt()
                val gzMax = floor((eye.z + maxDistM) / step).toInt()
                val groundCol = (0xFF shl 24) or (0x4D shl 16) or (0x6B shl 8) or 0x35
                for (gx in gxMin..gxMax) {
                    for (gz in gzMin..gzMax) {
                        val xA = gx * step; val xB = (gx + 1) * step
                        val zA = gz * step; val zB = (gz + 1) * step
                        if (hypot((xA + xB) * 0.5f - eye.x, (zA + zB) * 0.5f - eye.z) > maxDistM + step) continue
                        projectAndDrawTri(xA, gY, zA, groundCol, xB, gY, zA, groundCol, xB, gY, zB, groundCol)
                        projectAndDrawTri(xA, gY, zA, groundCol, xB, gY, zB, groundCol, xA, gY, zB, groundCol)
                    }
                }
            }

            // Sun light for shading
            val sunX = 0.52f; val sunY = 0.72f; val sunZ = 0.45f
            fun shadeVertex(r: Float, g: Float, b: Float, nx: Float, ny: Float, nz: Float, matId: Int): Int {
                val ndl = (nx * sunX + ny * sunY + nz * sunZ).coerceIn(0f, 1f)
                val shade = if (matId == 1) 0.90f + 0.14f * ndl else 0.45f + 0.58f * ndl
                val rr = (r * shade * 255f).toInt().coerceIn(0, 255)
                val gg = (g * shade * 255f).toInt().coerceIn(0, 255)
                val bb = (b * shade * 255f).toInt().coerceIn(0, 255)
                return (0xFF shl 24) or (rr shl 16) or (gg shl 8) or bb
            }

            // 2. Render full BuiltRoadNetwork (carriageway, markings, medians, service roads, bellmouths, gores)
            val maxDistSq = (maxDistM + 35f) * (maxDistM + 35f)
            var vi = 0
            while (vi + 2 < roadVertCount) {
                val b0 = vi * KeralaRoadMeshBuilder.FLOATS_PER_VERTEX
                val b1 = (vi + 1) * KeralaRoadMeshBuilder.FLOATS_PER_VERTEX
                val b2 = (vi + 2) * KeralaRoadMeshBuilder.FLOATS_PER_VERTEX
                val x0 = roadVerts[b0]; val z0 = roadVerts[b0 + 2]
                val dx = x0 - eye.x; val dz = z0 - eye.z
                if (dx * dx + dz * dz <= maxDistSq) {
                    val mId0 = ((roadVerts[b0 + 11] + 0.5f) / 16f).toInt()
                    val mId1 = ((roadVerts[b1 + 11] + 0.5f) / 16f).toInt()
                    val mId2 = ((roadVerts[b2 + 11] + 0.5f) / 16f).toInt()
                    // Slight lift bias in software Z-buf so road lines render crisply above asphalt without precision fighting
                    val zLift0 = if (mId0 == 1) 0.025f else 0f
                    val zLift1 = if (mId1 == 1) 0.025f else 0f
                    val zLift2 = if (mId2 == 1) 0.025f else 0f
                    val c0 = shadeVertex(roadVerts[b0 + 8], roadVerts[b0 + 9], roadVerts[b0 + 10], roadVerts[b0 + 3], roadVerts[b0 + 4], roadVerts[b0 + 5], mId0)
                    val c1 = shadeVertex(roadVerts[b1 + 8], roadVerts[b1 + 9], roadVerts[b1 + 10], roadVerts[b1 + 3], roadVerts[b1 + 4], roadVerts[b1 + 5], mId1)
                    val c2 = shadeVertex(roadVerts[b2 + 8], roadVerts[b2 + 9], roadVerts[b2 + 10], roadVerts[b2 + 3], roadVerts[b2 + 4], roadVerts[b2 + 5], mId2)
                    projectAndDrawTri(
                        x0, roadVerts[b0 + 1] + zLift0, z0, c0,
                        roadVerts[b1], roadVerts[b1 + 1] + zLift1, roadVerts[b1 + 2], c1,
                        roadVerts[b2], roadVerts[b2 + 1] + zLift2, roadVerts[b2 + 2], c2
                    )
                }
                vi += 3
            }

            // 3. Render nearby Scenery (buildings, trees, median shrubs, double-arm streetlamps, signage) as Z-buffered bounding boxes / prisms
            fun drawBox(cx: Float, baseY: Float, cz: Float, hx: Float, hY: Float, hz: Float, yaw: Float, colInt: Int) {
                val c = cos(yaw); val s = sin(yaw)
                fun wx(lx: Float, lz: Float) = cx + lx * c + lz * s
                fun wz(lx: Float, lz: Float) = cz - lx * s + lz * c
                val topY = baseY + hY
                val colTop = colInt
                val r = ((colInt shr 16) and 0xFF) * 82 / 100
                val g = ((colInt shr 8) and 0xFF) * 82 / 100
                val b = (colInt and 0xFF) * 82 / 100
                val colSide = (0xFF shl 24) or (r shl 16) or (g shl 8) or b

                val x00 = wx(-hx, -hz); val z00 = wz(-hx, -hz)
                val x10 = wx(hx, -hz); val z10 = wz(hx, -hz)
                val x11 = wx(hx, hz); val z11 = wz(hx, hz)
                val x01 = wx(-hx, hz); val z01 = wz(-hx, hz)

                // Top
                projectAndDrawTri(x00, topY, z00, colTop, x10, topY, z10, colTop, x11, topY, z11, colTop)
                projectAndDrawTri(x00, topY, z00, colTop, x11, topY, z11, colTop, x01, topY, z01, colTop)
                // 4 vertical walls
                projectAndDrawTri(x00, baseY, z00, colSide, x10, baseY, z10, colSide, x10, topY, z10, colSide)
                projectAndDrawTri(x00, baseY, z00, colSide, x10, topY, z10, colSide, x00, topY, z00, colSide)
                projectAndDrawTri(x10, baseY, z10, colSide, x11, baseY, z11, colSide, x11, topY, z11, colSide)
                projectAndDrawTri(x10, baseY, z10, colSide, x11, topY, z11, colSide, x10, topY, z10, colSide)
                projectAndDrawTri(x11, baseY, z11, colSide, x01, baseY, z01, colSide, x01, topY, z01, colSide)
                projectAndDrawTri(x11, baseY, z11, colSide, x01, topY, z01, colSide, x11, topY, z11, colSide)
                projectAndDrawTri(x01, baseY, z01, colSide, x00, baseY, z00, colSide, x00, topY, z00, colSide)
                projectAndDrawTri(x01, baseY, z01, colSide, x00, topY, z00, colSide, x01, topY, z01, colSide)
            }

            for (i in sceneryInstances.indices) {
                val inst = sceneryInstances[i]
                val dx = inst.cx - eye.x; val dz = inst.cz - eye.z
                if (dx * dx + dz * dz > maxDistSq) continue
                val id = inst.modelId
                if (id.startsWith("flora_far_")) continue
                val asset = sceneryAssets[id] ?: continue
                when {
                    id.startsWith("median_flora_") -> {
                        val c = when (id) {
                            KeralaMedianPropsAndFloraBuilder.MODEL_BOUGAINVILLEA -> 0xFFD12E78.toInt()
                            KeralaMedianPropsAndFloraBuilder.MODEL_IXORA -> 0xFFE63E26.toInt()
                            KeralaMedianPropsAndFloraBuilder.MODEL_HIBISCUS -> 0xFFD92638.toInt()
                            KeralaMedianPropsAndFloraBuilder.MODEL_CROTON -> 0xFFD9A626.toInt()
                            KeralaMedianPropsAndFloraBuilder.MODEL_OLEANDER -> 0xFFEA8EB2.toInt()
                            KeralaMedianPropsAndFloraBuilder.MODEL_SMALL_PALM -> 0xFF286E22.toInt()
                            else -> 0xFF275C23.toInt()
                        }
                        drawBox(inst.cx, inst.baseY, inst.cz, asset.halfX * inst.scale, asset.heightY * inst.scale, asset.halfZ * inst.scale, inst.yawRad, c)
                    }
                    id.startsWith("median_streetlamp_") -> {
                        drawBox(inst.cx, inst.baseY, inst.cz, 0.11f, 7.3f, 0.11f, inst.yawRad, 0xFFC5CED8.toInt())
                        drawBox(inst.cx, inst.baseY + 7.25f, inst.cz, 1.95f, 0.16f, 0.14f, inst.yawRad, 0xFFFDF2B3.toInt())
                    }
                    id.startsWith("median_chevron") -> {
                        drawBox(inst.cx, inst.baseY, inst.cz, 0.38f, 1.38f, 0.08f, inst.yawRad, 0xFFF2C21A.toInt())
                    }
                    id.startsWith("median_sign_") -> {
                        drawBox(inst.cx, inst.baseY, inst.cz, 0.44f, 1.95f, 0.08f, inst.yawRad, 0xFF156E3B.toInt())
                    }
                    id.startsWith("tree_") -> {
                        val cr = max(asset.halfX, asset.halfZ) * inst.scale * 0.72f
                        val hT = asset.heightY * inst.scale
                        drawBox(inst.cx, inst.baseY, inst.cz, 0.28f, hT * 0.55f, 0.28f, inst.yawRad, 0xFF5A3E28.toInt())
                        drawBox(inst.cx, inst.baseY + hT * 0.45f, inst.cz, cr, hT * 0.52f, cr, inst.yawRad, 0xFF2B6224.toInt())
                    }
                    id.startsWith("bldg_") || id.startsWith("z") -> {
                        val rC = (inst.tintR * 210f).toInt().coerceIn(70, 235)
                        val gC = (inst.tintG * 198f).toInt().coerceIn(70, 230)
                        val bC = (inst.tintB * 182f).toInt().coerceIn(65, 225)
                        val col = (0xFF shl 24) or (rC shl 16) or (gC shl 8) or bC
                        drawBox(inst.cx, inst.baseY, inst.cz, asset.halfX * inst.scale, asset.heightY * inst.scale, asset.halfZ * inst.scale, inst.yawRad, col)
                    }
                }
            }

            // 4. Render active AI Traffic vehicles along lanes
            val (tArr, tCount) = trafficVehicles
            for (k in 0 until tCount) {
                val tv = tArr[k]
                val dx = tv.cx - eye.x; val dz = tv.cz - eye.z
                if (dx * dx + dz * dz > maxDistSq) continue
                drawBox(tv.cx, tv.baseY + 0.05f, tv.cz, tv.halfX, 1.65f, tv.halfZ, tv.headingRad, 0xFFD94B2B.toInt())
            }
        }
    }

    @Test
    fun renderAllRequiredVerificationScreenshots() {
        val outDir = File("build/reports/road-captures")
        outDir.mkdirs()

        val jsonFile = listOf(File("src/main/assets/thrissur_osm_roads.json"), File("app/src/main/assets/thrissur_osm_roads.json"))
            .first { it.isFile }
        val roads = ThrissurRoadRepository.loadFromJson(jsonFile.readText())
        val roadById = roads.associateBy { it.id }
        val bundle = KeralaWorldSceneryProvider.buildContent(roads)
        val builtRoadNet = KeralaRoadMeshBuilder.build(roads)
        ThrissurTrafficSystem.initializeForRoads(roads)
        ThrissurTrafficSystem.step(
            dt = 0.04f,
            simTimeSec = 10f,
            roads = roads,
            playerPos = Vec3(0f, 0.06f, 0f),
            playerHeadingRad = 0f,
            manikandanalSignal = TrafficSignalAspect.Green,
            muthuvaraLcPhase = MuthuvaraLcPhase.STATE_OPEN,
            muthuvaraLcBarrierClosedFrac = 0f,
            playerPaliyekkaraLane = 5,
            playerPaliyekkaraOpenFrac = 1f,
            playerNattikaLane = 4,
            playerNattikaOpenFrac = 1f
        )
        val trafficSnap = ThrissurTrafficSystem.getReadSnapshot()

        val plans = KeralaMedianAndServiceBuilder.ensurePlans(roads)
        val nhSouth = roadById.getValue("ROAD_NH544_PALIYEKKARA_TO_CHALAKUDY")
        val nhNorth = roadById.getValue("ROAD_NH544_MANNUTHY_TO_PALIYEKKARA")
        val nhEast = roadById.getValue("ROAD_NH544_MANNUTHY_TO_KUTHIRAN")
        val nh66 = roadById.getValue("ROAD_NH66_CHAVAKKAD_TO_TRIPRAYAR")
        val nh66South = roadById.getValue("ROAD_NH66_TRIPRAYAR_TO_KOTTAPURAM")

        fun findStyleFrame(road: ThrissurOsmRoad, want: KeralaMedianAndServiceBuilder.MedianStyle, preferNotService: Boolean = false): Pair<RoadFrame, KeralaMedianAndServiceBuilder.DividedMedianPlan> {
            val plan = plans.getValue(road.id)
            val frames = road.frames
            for (i in 15 until frames.size - 15) {
                val f = frames[i]
                if (f.pos.y > 0.3f || f.centerCovered) continue
                val dot = f.tangent.dotXZ(frames[i + 1].tangent).coerceIn(-1f, 1f)
                val st = plan.styleAt(road, f, dot, false)
                if (st == want) {
                    val hasSvc = plan.serviceOffsetAt(f.cumulativeDist, 1f) > 0.2f
                    if (!preferNotService || !hasSvc) return f to plan
                }
            }
            return frames[frames.size / 2] to plan
        }

        fun makeDriverAndChaseCams(
            prefix: String,
            label: String,
            f: RoadFrame,
            laneLatOffset: Float = -7.05f,
            chaseDistBack: Float = 26f,
            chaseHeight: Float = 6.8f
        ): List<CamSpec> {
            val dir = f.tangent
            val right = f.right
            val drvEye = Vec3(
                f.pos.x + right.x * laneLatOffset,
                f.pos.y + 2.25f,
                f.pos.z + right.z * laneLatOffset
            )
            val drvTarget = Vec3(
                f.pos.x + right.x * (laneLatOffset * 0.45f) + dir.x * 48f,
                f.pos.y + 1.55f,
                f.pos.z + right.z * (laneLatOffset * 0.45f) + dir.z * 48f
            )
            val chEye = Vec3(
                f.pos.x + right.x * laneLatOffset - dir.x * chaseDistBack,
                f.pos.y + chaseHeight,
                f.pos.z + right.z * laneLatOffset - dir.z * chaseDistBack
            )
            val chTarget = Vec3(
                f.pos.x + dir.x * 36f,
                f.pos.y + 1.0f,
                f.pos.z + dir.z * 36f
            )
            return listOf(
                CamSpec("${prefix}_driver.png", "$label — DRIVER VIEW", drvEye, drvTarget, fovDeg = 68f, maxDistM = 250f),
                CamSpec("${prefix}_chase.png", "$label — CHASE VIEW", chEye, chTarget, fovDeg = 62f, maxDistM = 280f)
            )
        }

        val plantedF = findStyleFrame(nhSouth, KeralaMedianAndServiceBuilder.MedianStyle.PLANTED_RAISED, preferNotService = true).first
        val njF = findStyleFrame(nhSouth, KeralaMedianAndServiceBuilder.MedianStyle.NEW_JERSEY).first
        val wbeamF = findStyleFrame(nhSouth, KeralaMedianAndServiceBuilder.MedianStyle.W_BEAM).first
        val refugeOp = plans.getValue(nhSouth.id).openings.firstOrNull { it.isPedestrianRefuge }
            ?: plans.getValue(nh66.id).openings.firstOrNull { it.isPedestrianRefuge }
        val refugeRoad = if (refugeOp?.roadId == nh66.id) nh66 else nhSouth
        val refugeF = refugeOp?.let { op -> refugeRoad.frames.minByOrNull { abs(it.cumulativeDist - (op.centerDistM - 24f)) } } ?: nhSouth.frames[nhSouth.frames.size / 3]

        val uturnOp = plans.getValue(nhSouth.id).openings.firstOrNull { !it.isPedestrianRefuge } ?: plans.getValue(nhSouth.id).openings.first()
        val uturnF = nhSouth.frames.minByOrNull { abs(it.cumulativeDist - (uturnOp.centerDistM - 24f)) } ?: nhSouth.frames[nhSouth.frames.size / 2]

        val townSvcF = nhSouth.frames.firstOrNull { it.pos.z in -3500f..-3320f } ?: nhSouth.frames[nhSouth.frames.size / 2]
        val chalakudyF = nhSouth.frames.firstOrNull { it.pos.z in -4980f..-4920f } ?: nhSouth.frames.last()
        val paliyekkaraF = nhNorth.frames.firstOrNull { it.pos.z in -1705f..-1690f } ?: nhNorth.frames.last()
        val kuthiranApproachF = nhEast.frames.firstOrNull { it.pos.x in 1880f..1910f } ?: nhEast.frames.last()

        val cams = ArrayList<CamSpec>()
        cams.addAll(makeDriverAndChaseCams("01_planted_median", "NH 544 Planted Raised Median (6-Lane)", plantedF))
        cams.addAll(makeDriverAndChaseCams("02_nj_barrier", "NH 544 New Jersey Concrete Median + Anti-Glare", njF))
        cams.addAll(makeDriverAndChaseCams("03_wbeam_median", "NH 544 W-Beam Median Barrier (Approach)", wbeamF))
        cams.addAll(makeDriverAndChaseCams("04_pedestrian_refuge", "NH Pedestrian Refuge + Zebra Cut-Through", refugeF))
        cams.addAll(makeDriverAndChaseCams("05_uturn_opening", "NH 544 U-Turn Median Opening & Bullnose", uturnF))
        cams.addAll(makeDriverAndChaseCams("06_town_service_road", "Kodakara Town 6-Lane + Parallel Service Road", townSvcF))
        cams.add(CamSpec(
            "07_chalakudy_bridge_chase.png",
            "Chalakudy 280m 6-Lane River Bridge — CHASE VIEW",
            Vec3(chalakudyF.pos.x - 6.8f, chalakudyF.pos.y + 6.5f, chalakudyF.pos.z + 32f),
            Vec3(chalakudyF.pos.x, chalakudyF.pos.y + 0.8f, chalakudyF.pos.z - 40f),
            fovDeg = 64f, maxDistM = 280f
        ))
        cams.add(CamSpec(
            "08_paliyekkara_toll_chase.png",
            "Paliyekkara Toll Plaza 6-Lane S-Curve Flare — CHASE VIEW",
            Vec3(paliyekkaraF.pos.x - 7.5f, paliyekkaraF.pos.y + 11.5f, paliyekkaraF.pos.z + 45f),
            Vec3(Zone3Nh544SouthRenderer.TOLL_CENTER_X, 1.5f, Zone3Nh544SouthRenderer.TOLL_CENTER_Z),
            fovDeg = 64f, maxDistM = 290f
        ))
        cams.add(CamSpec(
            "09_kuthiran_portal_chase.png",
            "Kuthiran West 6-Lane -> Twin 3-Lane Bore Merge — CHASE VIEW",
            Vec3(kuthiranApproachF.pos.x - 28f, kuthiranApproachF.pos.y + 8.5f, kuthiranApproachF.pos.z - 4f),
            Vec3(1985f, 1.2f, 1140f),
            fovDeg = 64f, maxDistM = 260f
        ))
        cams.add(CamSpec(
            "10_mannuthy_junction_overhead.png",
            "OVERHEAD AFTER vs BEFORE (dashed red = old 10m half-width): Mannuthy 4-Way Interchange",
            Vec3(1050f, 128f, 196f),
            Vec3(1050f, 0f, 198f),
            fovDeg = 62f, maxDistM = 250f,
            overheadBeforeHalfW = 10.0f,
            roadIdFilter = nhNorth.id
        ))
        cams.add(CamSpec(
            "11_nh66_triprayar_overhead.png",
            "OVERHEAD AFTER vs BEFORE (dashed red = old 9m NH66): NH 66 6-Lane + Service Road + Median",
            Vec3(-2536f, 118f, -1550f),
            Vec3(-2536f, 0f, -1547f),
            fovDeg = 60f, maxDistM = 240f,
            overheadBeforeHalfW = 9.0f,
            roadIdFilter = nh66.id
        ))

        val additionalRoadViews = listOf(
            Triple("12_four_lane_divided", "Four-lane divided Mannuthy link", "ROAD_SWARAJ_TO_MANNUTHY"),
            Triple("13_four_lane_undivided", "Four-lane Sakthan arterial", "ROAD_SAKTHAN_TO_SWARAJ"),
            Triple("14_two_lane", "Two-way Shoranur road", "ROAD_THRISSUR_TO_SHORANUR"),
            Triple("15_terminal_entry", "Triprayar one-way terminal entry", "ROAD_TRIPRAYAR_TERMINAL_ENTRY"),
            Triple("16_terminal_exit", "Triprayar one-way terminal exit", "ROAD_TRIPRAYAR_TERMINAL_EXIT"),
            Triple("17_swaraj_round", "Swaraj Round clockwise", "ROAD_SWARAJ_ROUND")
        )
        for ((prefix, label, id) in additionalRoadViews) {
            val road = roadById.getValue(id)
            val frame = road.frames[road.frames.size / 2]
            val lane = ThrissurLaneLayout(road).laneCenter(frame, 1, 0)
            cams.addAll(makeDriverAndChaseCams(prefix, label, frame, laneLatOffset = lane))
        }
        val overheadRoads = listOf(
            "18_swaraj_radial" to "ROAD_SWARAJ_TO_WEST_FORT",
            "19_sakthan_access" to "ROAD_SAKTHAN_STAND_ENTRY",
            "20_triprayar_entry_junction" to "ROAD_TRIPRAYAR_TERMINAL_ENTRY"
        )
        for ((prefix, branchId) in overheadRoads) {
            val joint = ThrissurRoadRepository.getJunctionBellmouths().firstOrNull { it.branchRoadId == branchId }
                ?: continue
            val p = joint.centerPos
            cams.add(CamSpec(
                "${prefix}_overhead.png", "$branchId — OVERHEAD",
                p + Vec3(0f, 65f, -2f), p, fovDeg = 65f, maxDistM = 135f
            ))
        }

        val renderer = ZBufferRenderer(960, 540)
        for (cam in cams) {
            renderer.renderView(
                eye = cam.eye,
                target = cam.lookAt,
                fovDeg = cam.fovDeg,
                maxDistM = cam.maxDistM,
                roadVerts = builtRoadNet.vertexFloats,
                roadVertCount = builtRoadNet.vertexCount,
                sceneryInstances = bundle.instances,
                sceneryAssets = bundle.assets,
                trafficVehicles = trafficSnap
            )
            val img = BufferedImage(renderer.w, renderer.h, BufferedImage.TYPE_INT_ARGB)
            img.setRGB(0, 0, renderer.w, renderer.h, renderer.colorBuf, 0, renderer.w)
            val g: Graphics2D = img.createGraphics()
            g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON)

            // Draw BEFORE width dashed reference overlay on overhead comparisons using exact camera basis
            if (cam.overheadBeforeHalfW != null) {
                val targetRoad = if (cam.roadIdFilter != null) roadById.getValue(cam.roadIdFilter) else nhNorth
                val tanHalf = tan(Math.toRadians(cam.fovDeg * 0.5)).toFloat()
                val focal = (renderer.h * 0.5f) / tanHalf
                val dxC = cam.lookAt.x - cam.eye.x; val dyC = cam.lookAt.y - cam.eye.y; val dzC = cam.lookAt.z - cam.eye.z
                val lenC = kotlin.math.sqrt(dxC * dxC + dyC * dyC + dzC * dzC).coerceAtLeast(1e-4f)
                val fxC = dxC / lenC; val fyC = dyC / lenC; val fzC = dzC / lenC
                var rxC = fyC * 1f - fzC * 0f; var ryC = fzC * 0f - fxC * 1f; var rzC = fxC * 0f - fyC * 0f
                val rLC = kotlin.math.sqrt(rxC * rxC + ryC * ryC + rzC * rzC).coerceAtLeast(1e-4f)
                rxC /= rLC; ryC /= rLC; rzC /= rLC
                val uxC = ryC * fzC - rzC * fyC; val uyC = rzC * fxC - rxC * fzC; val uzC = rxC * fyC - ryC * fxC
                fun projPt(wx: Float, wy: Float, wz: Float): Pair<Int, Int>? {
                    val ddx = wx - cam.eye.x; val ddy = wy - cam.eye.y; val ddz = wz - cam.eye.z
                    val cz = ddx * fxC + ddy * fyC + ddz * fzC
                    if (cz <= 1f) return null
                    val cx = ddx * rxC + ddy * ryC + ddz * rzC
                    val cy = ddx * uxC + ddy * uyC + ddz * uzC
                    return (renderer.w * 0.5f + (cx / cz) * focal).toInt() to (renderer.h * 0.5f - (cy / cz) * focal).toInt()
                }
                g.color = Color(255, 65, 65, 225)
                g.stroke = java.awt.BasicStroke(2.2f, java.awt.BasicStroke.CAP_BUTT, java.awt.BasicStroke.JOIN_ROUND, 1f, floatArrayOf(8f, 6f), 0f)
                val oldHw = cam.overheadBeforeHalfW
                for (side in floatArrayOf(-1f, 1f)) {
                    for (fi in 0 until targetRoad.frames.size - 1) {
                        val f0 = targetRoad.frames[fi]
                        val f1 = targetRoad.frames[fi + 1]
                        if (hypot(f0.pos.x - cam.eye.x, f0.pos.z - cam.eye.z) > 95f) continue
                        val p0 = projPt(f0.pos.x + f0.right.x * side * oldHw, f0.pos.y + 0.1f, f0.pos.z + f0.right.z * side * oldHw) ?: continue
                        val p1 = projPt(f1.pos.x + f1.right.x * side * oldHw, f1.pos.y + 0.1f, f1.pos.z + f1.right.z * side * oldHw) ?: continue
                        g.drawLine(p0.first, p0.second, p1.first, p1.second)
                    }
                }
            }

            // Crisp title bar
            g.color = Color(14, 20, 30, 210)
            g.fillRect(0, 0, renderer.w, 34)
            g.color = Color.WHITE
            g.font = Font("SansSerif", Font.BOLD, 15)
            g.drawString(cam.title, 14, 22)
            g.dispose()

            val fOut = File(outDir, cam.fileName)
            ImageIO.write(img, "png", fOut)
        }
        assertTrue("Expected >= 15 verification screenshots", cams.size >= 15 && outDir.listFiles()?.size ?: 0 >= 15)
    }
}
