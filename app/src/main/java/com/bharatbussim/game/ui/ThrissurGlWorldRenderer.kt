package com.bharatbussim.game.ui

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Typeface
import android.opengl.GLES30
import android.opengl.GLSurfaceView
import android.opengl.GLUtils
import androidx.compose.ui.graphics.Color
import com.bharatbussim.game.model.CameraViewMode
import com.bharatbussim.game.model.RoadsideBarrierInput
import com.bharatbussim.game.model.ThrissurOsmRoad
import com.bharatbussim.game.model.TrafficSignalAspect
import com.bharatbussim.game.model.TransmissionGear
import com.bharatbussim.game.model.Vec3
import android.util.Log
import com.bharatbussim.game.scenery.AdaptiveQualityController
import com.bharatbussim.game.scenery.GlShaderProgramCache
import com.bharatbussim.game.scenery.GpuTimerQueryProfiler
import com.bharatbussim.game.scenery.GraphicsQualityPreset
import com.bharatbussim.game.scenery.KeralaEnvironmentGlSystem
import com.bharatbussim.game.scenery.CoachLights
import com.bharatbussim.game.scenery.KeralaGroundHeightSampler
import com.bharatbussim.game.scenery.KeralaPostProcessGlPipeline
import com.bharatbussim.game.scenery.KeralaRoadsideCoverageAnalyser
import com.bharatbussim.game.scenery.KeralaSceneryGlSystem
import com.bharatbussim.game.scenery.KeralaTreeCorridorProvider
import com.bharatbussim.game.scenery.KeralaWorldSceneryProvider
import com.bharatbussim.game.scenery.RenderDebugFlags
import com.bharatbussim.game.scenery.RenderDebugSnapshot
import com.bharatbussim.game.scenery.RenderPerformanceTelemetry
import com.bharatbussim.game.scenery.SceneryCompressedTexHelper
import com.bharatbussim.game.scenery.StartupBinaryCache
import com.bharatbussim.game.scenery.StartupOrchestrator
import com.bharatbussim.game.scenery.StartupProfiler
import com.bharatbussim.game.scenery.WorldBakeSerializer
import com.bharatbussim.game.scenery.trees.KeralaTreeAtlasBaker
import com.bharatbussim.game.scenery.trees.TreeRenderSelfTest
import com.bharatbussim.game.ui.theme.PremiumFonts
import com.bharatbussim.game.viewmodel.SimUiState
import com.bharatbussim.game.viewmodel.ThrissurSimViewModel
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.FloatBuffer
import java.nio.IntBuffer
import java.nio.ShortBuffer
import java.util.Locale
import javax.microedition.khronos.egl.EGLConfig
import javax.microedition.khronos.opengles.GL10
import kotlin.math.abs
import kotlin.math.asin
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.sin
import kotlin.math.sqrt
import kotlin.math.tan

/**
 * Hardware-accelerated OpenGL ES 3.0 3D World Renderer for Bharat Bus Simulator.
 *
 * Features:
 * - 24-bit hardware Z-buffer (`GL_DEPTH_TEST`, `GL_LEQUAL`) eliminating painter's-algorithm artifacts.
 * - Camera-relative world coordinates (`worldPos - uCamEye`) preventing floating-point jitter across Kerala.
 * - Static GPU VBOs for all Thrissur roads, shoulders, bellmouths, road markings, Sakthan 20-bay terminal,
 *   and Zone 1–5 landmarks.
 * - Hardware GPU Instancing (`GLES30.glDrawElementsInstanced`) for all 24 Zone 1 Google Drive 3D Building,
 *   Tree, and Grass models with baked glTF/FBX transforms, full per-vertex UV coordinates, 27-layer RGBA
 *   `GL_TEXTURE_2D_ARRAY` atlas (`zone1_gdrive_atlas.png`), and alpha-cutout foliage (`discard`).
 * - Real-time 3D Hino RM2 bus rendering with animated wheels, steering column, pneumatic plug door,
 *   automotive clearcoat reflections, Fresnel solar glass, and active lighting.
 */
internal data class PrebuiltStaticWorldData(
    val roadCount: Int,
    val roadFloatChunks: List<FloatArray>,
    val roadFloatCount: Int,
    val corridorBarriers: List<RoadsideBarrierInput>,
    val landmarkFloats: FloatArray,
    val landmarkFloatCount: Int,
    val signboardFaces: List<QuadFace3D>
)

internal object ThrissurPrebuiltWorldCache {
    @Volatile
    var cachedData: PrebuiltStaticWorldData? = null

    @Volatile
    var latestCorridorBarriers: List<RoadsideBarrierInput> = emptyList()

    @Synchronized
    fun clearCacheForTests() {
        cachedData = null
        latestCorridorBarriers = emptyList()
    }

    @Synchronized
    fun releaseCachedBuffersKeepBarriers() {
        cachedData = null
    }

    /**
     * Loads barriers & water metadata from `baked_static_world.bbsk` WITHOUT copying the ~300 MB road
     * vertex buffer onto the Java heap. Falls back to [buildOrLoadFromCache] if no valid cache exists.
     */
    @Synchronized
    fun loadMetadataFromCacheOrBuild(context: Context?, roads: List<ThrissurOsmRoad>): PrebuiltStaticWorldData {
        if (StartupBinaryCache.isEnabled && roads.isNotEmpty()) {
            val inputHash = WorldBakeSerializer.computeStaticWorldInputHash(context)
            val payload = StartupBinaryCache.loadValidatedPayload(
                context = context,
                fileName = WorldBakeSerializer.FILE_STATIC_WORLD,
                expectedVersion = WorldBakeSerializer.VERSION_STATIC_WORLD,
                expectedInputHash = inputHash
            )
            if (payload != null) {
                val meta = runCatching { WorldBakeSerializer.deserializeStaticWorldDirect(payload, includeRoadBuffer = false) }.getOrNull()
                if (meta != null && meta.roadCount == roads.size && meta.roadFloatCount > 0) {
                    latestCorridorBarriers = meta.corridorBarriers
                    if (meta.waterSurfaceVertexCount > 0 || meta.waterMistVertexCount > 0) {
                        ThrissurAnimatedWaterBuilder.installBakedBuffers(
                            surfaceFloats = meta.waterSurfaceFloats,
                            surfaceVertexCount = meta.waterSurfaceVertexCount,
                            mistFloats = meta.waterMistFloats,
                            mistVertexCount = meta.waterMistVertexCount
                        )
                    }
                    return PrebuiltStaticWorldData(
                        roadCount = meta.roadCount,
                        roadFloatChunks = emptyList(),
                        roadFloatCount = meta.roadFloatCount,
                        corridorBarriers = meta.corridorBarriers,
                        landmarkFloats = FloatArray(0),
                        landmarkFloatCount = 0,
                        signboardFaces = emptyList()
                    )
                }
            }
        }
        return buildOrLoadFromCache(context, roads)
    }

    /** Zero-heap-copy direct view loader for GPU VBO upload. */
    @Synchronized
    fun loadDirectViewFromCache(context: Context?, roads: List<ThrissurOsmRoad>): WorldBakeSerializer.BakedStaticWorldDirectView? {
        if (!StartupBinaryCache.isEnabled || roads.isEmpty()) return null
        val inputHash = WorldBakeSerializer.computeStaticWorldInputHash(context)
        val payload = StartupBinaryCache.loadValidatedPayload(
            context = context,
            fileName = WorldBakeSerializer.FILE_STATIC_WORLD,
            expectedVersion = WorldBakeSerializer.VERSION_STATIC_WORLD,
            expectedInputHash = inputHash
        ) ?: return null
        val view = runCatching { WorldBakeSerializer.deserializeStaticWorldDirect(payload, includeRoadBuffer = true) }.getOrNull()
            ?: return null
        if (view.roadCount != roads.size || view.roadFloatCount <= 0 || view.roadFloatBuf == null) return null
        latestCorridorBarriers = view.corridorBarriers
        if (view.waterSurfaceVertexCount > 0 || view.waterMistVertexCount > 0) {
            ThrissurAnimatedWaterBuilder.installBakedBuffers(
                surfaceFloats = view.waterSurfaceFloats,
                surfaceVertexCount = view.waterSurfaceVertexCount,
                mistFloats = view.waterMistFloats,
                mistVertexCount = view.waterMistVertexCount
            )
        }
        return view
    }

    @Synchronized
    fun buildOrLoadFromCache(context: Context?, roads: List<ThrissurOsmRoad>): PrebuiltStaticWorldData {
        val existing = cachedData
        if (existing != null && existing.roadCount == roads.size && existing.roadFloatCount > 0) return existing

        if (StartupBinaryCache.isEnabled && roads.isNotEmpty()) {
            val inputHash = WorldBakeSerializer.computeStaticWorldInputHash(context)
            val payload = StartupBinaryCache.loadValidatedPayload(
                context = context,
                fileName = WorldBakeSerializer.FILE_STATIC_WORLD,
                expectedVersion = WorldBakeSerializer.VERSION_STATIC_WORLD,
                expectedInputHash = inputHash
            )
            if (payload != null) {
                val baked = runCatching { WorldBakeSerializer.deserializeStaticWorldChunked(payload) }.getOrNull()
                if (baked != null && baked.roadCount == roads.size && baked.roadFloatCount > 0) {
                    latestCorridorBarriers = baked.corridorBarriers
                    if (baked.waterSurfaceVertexCount > 0 || baked.waterMistVertexCount > 0) {
                        ThrissurAnimatedWaterBuilder.installBakedBuffers(
                            surfaceFloats = baked.waterSurfaceFloats,
                            surfaceVertexCount = baked.waterSurfaceVertexCount,
                            mistFloats = baked.waterMistFloats,
                            mistVertexCount = baked.waterMistVertexCount
                        )
                    }
                    val (landmarkFloats, landmarkFloatCount, signFaces) =
                        if (baked.landmarkFloatCount > 0) {
                            val allFaces = ArrayList<QuadFace3D>(256)
                            collectAllStaticLandmarkAndSignFaces(roads, allFaces)
                            val signs = ArrayList<QuadFace3D>(128)
                            for (i in 0 until allFaces.size) {
                                val f = allFaces[i]
                                if (f.signboard != null) signs.add(f)
                            }
                            Triple(baked.landmarkFloats, baked.landmarkFloatCount, signs)
                        } else {
                            buildLandmarkFloatsAndSigns(roads)
                        }
                    // The JVM baker has no Android Canvas for the preserved plazas.
                    // Device-built caches include this geometry and the static landmark mesh.
                    val roadChunks: List<FloatArray>
                    val roadFloatCount: Int
                    if (context != null && baked.landmarkFloatCount == 0) {
                        val legacyPlazas = KeralaRoadMeshBuilder.convertLegacyPlazas(captureLegacyRoadPlazas(roads))
                        if (legacyPlazas.isNotEmpty()) {
                            roadChunks = ArrayList<FloatArray>(baked.roadChunks.size + 1).apply {
                                add(legacyPlazas)
                                addAll(baked.roadChunks)
                            }
                            roadFloatCount = legacyPlazas.size + baked.roadFloatCount
                        } else {
                            roadChunks = baked.roadChunks
                            roadFloatCount = baked.roadFloatCount
                        }
                    } else {
                        roadChunks = baked.roadChunks
                        roadFloatCount = baked.roadFloatCount
                    }
                    val data = PrebuiltStaticWorldData(
                        roadCount = baked.roadCount,
                        roadFloatChunks = roadChunks,
                        roadFloatCount = roadFloatCount,
                        corridorBarriers = baked.corridorBarriers,
                        landmarkFloats = landmarkFloats,
                        landmarkFloatCount = landmarkFloatCount,
                        signboardFaces = signFaces
                    )
                    cachedData = data
                    return data
                }
            }
            val built = buildIfNeeded(roads)
            runCatching {
                val water = ThrissurAnimatedWaterBuilder.buildIfNeeded()
                WorldBakeSerializer.writeStaticWorldChunksToCache(
                    context = context,
                    fileName = WorldBakeSerializer.FILE_STATIC_WORLD,
                    version = WorldBakeSerializer.VERSION_STATIC_WORLD,
                    inputHash = inputHash,
                    bundle = WorldBakeSerializer.BakedStaticWorldChunkedBundle(
                        roadCount = built.roadCount,
                        roadChunks = built.roadFloatChunks,
                        roadFloatCount = built.roadFloatCount,
                        corridorBarriers = built.corridorBarriers,
                        landmarkFloats = built.landmarkFloats,
                        landmarkFloatCount = built.landmarkFloatCount,
                        waterSurfaceFloats = water.surfaceFloats,
                        waterSurfaceVertexCount = water.surfaceVertexCount,
                        waterMistFloats = water.mistFloats,
                        waterMistVertexCount = water.mistVertexCount
                    )
                )
            }
            return built
        }
        return buildIfNeeded(roads)
    }

    @Synchronized
    fun buildIfNeeded(roads: List<ThrissurOsmRoad>): PrebuiltStaticWorldData {
        val existing = cachedData
        if (existing != null && existing.roadCount == roads.size && existing.roadFloatCount > 0) return existing

        val builtRoadNet = captureBuiltRoadNetworkChunked(roads)
        latestCorridorBarriers = builtRoadNet.corridorBarriers
        val (landmarkFloats, cursor, signFaces) = buildLandmarkFloatsAndSigns(roads)
        val built = PrebuiltStaticWorldData(
            roadCount = roads.size,
            roadFloatChunks = builtRoadNet.vertexChunks,
            roadFloatCount = builtRoadNet.totalFloats,
            corridorBarriers = builtRoadNet.corridorBarriers,
            landmarkFloats = landmarkFloats,
            landmarkFloatCount = cursor,
            signboardFaces = signFaces
        )
        cachedData = built
        return built
    }

    internal fun buildLandmarkFloatsAndSignsPublic(roads: List<ThrissurOsmRoad>): Triple<FloatArray, Int, List<QuadFace3D>> =
        buildLandmarkFloatsAndSigns(roads)

    private fun buildLandmarkFloatsAndSigns(roads: List<ThrissurOsmRoad>): Triple<FloatArray, Int, List<QuadFace3D>> {
        val allFaces = ArrayList<QuadFace3D>(12000)
        // Legacy Sakthan Bus Terminal removed; collect ONLY preserved landmarks & road signs.
        collectAllStaticLandmarkAndSignFaces(roads, allFaces)

        val signFaces = ArrayList<QuadFace3D>(128)
        for (i in 0 until allFaces.size) {
            val f = allFaces[i]
            if (f.signboard != null) {
                signFaces.add(f)
            }
        }

        // Subdivide large walls, roofs, compound walls, and concourse slabs into <= 2.4m panels so
        // no triangle ever spans dozens of meters across the camera near plane on any mobile GPU/emulator!
        var landmarkFloats = FloatArray((allFaces.size - signFaces.size).coerceAtLeast(1024) * 6 * 8 * 2)
        var cursor = 0

        fun ensureCap(extra: Int) {
            if (cursor + extra > landmarkFloats.size) {
                landmarkFloats = landmarkFloats.copyOf(max(landmarkFloats.size * 2, cursor + extra + 65536))
            }
        }

        fun dist3(a: Vec3, b: Vec3): Float {
            val dx = b.x - a.x
            val dy = b.y - a.y
            val dz = b.z - a.z
            return sqrt(dx * dx + dy * dy + dz * dz)
        }

        fun emitQuadRaw(
            p0: Vec3, p1: Vec3, p2: Vec3, p3: Vec3,
            r: Float, g: Float, b: Float, a: Float, biasOffset: Float
        ) {
            ensureCap(48)
            var c = cursor
            landmarkFloats[c++] = p0.x; landmarkFloats[c++] = p0.y; landmarkFloats[c++] = p0.z; landmarkFloats[c++] = r; landmarkFloats[c++] = g; landmarkFloats[c++] = b; landmarkFloats[c++] = a; landmarkFloats[c++] = biasOffset
            landmarkFloats[c++] = p1.x; landmarkFloats[c++] = p1.y; landmarkFloats[c++] = p1.z; landmarkFloats[c++] = r; landmarkFloats[c++] = g; landmarkFloats[c++] = b; landmarkFloats[c++] = a; landmarkFloats[c++] = biasOffset
            landmarkFloats[c++] = p2.x; landmarkFloats[c++] = p2.y; landmarkFloats[c++] = p2.z; landmarkFloats[c++] = r; landmarkFloats[c++] = g; landmarkFloats[c++] = b; landmarkFloats[c++] = a; landmarkFloats[c++] = biasOffset
            landmarkFloats[c++] = p0.x; landmarkFloats[c++] = p0.y; landmarkFloats[c++] = p0.z; landmarkFloats[c++] = r; landmarkFloats[c++] = g; landmarkFloats[c++] = b; landmarkFloats[c++] = a; landmarkFloats[c++] = biasOffset
            landmarkFloats[c++] = p2.x; landmarkFloats[c++] = p2.y; landmarkFloats[c++] = p2.z; landmarkFloats[c++] = r; landmarkFloats[c++] = g; landmarkFloats[c++] = b; landmarkFloats[c++] = a; landmarkFloats[c++] = biasOffset
            landmarkFloats[c++] = p3.x; landmarkFloats[c++] = p3.y; landmarkFloats[c++] = p3.z; landmarkFloats[c++] = r; landmarkFloats[c++] = g; landmarkFloats[c++] = b; landmarkFloats[c++] = a; landmarkFloats[c++] = biasOffset
            cursor = c
        }

        val maxWallEdgeM = 16.0f
        for (i in 0 until allFaces.size) {
            val f = allFaces[i]
            if (f.signboard != null) continue
            val col = f.color
            val r = col.red; val g = col.green; val b = col.blue; val a = col.alpha
            val biasOffset = (f.biasDist * 0.008f).coerceIn(-0.06f, 0.06f)
            val v0 = f.v0; val v1 = f.v1; val v2 = f.v2; val v3 = f.v3

            val lenU = max(dist3(v0, v1), dist3(v3, v2))
            val lenV = max(dist3(v0, v3), dist3(v1, v2))
            if (lenU <= 18.0f && lenV <= 18.0f) {
                emitQuadRaw(v0, v1, v2, v3, r, g, b, a, biasOffset)
            } else {
                val stepsU = kotlin.math.ceil(lenU / maxWallEdgeM).toInt().coerceIn(1, 6)
                val stepsV = kotlin.math.ceil(lenV / maxWallEdgeM).toInt().coerceIn(1, 6)
                val invU = 1f / stepsU.toFloat()
                val invV = 1f / stepsV.toFloat()
                fun bilerp(u: Float, v: Float): Vec3 {
                    val iu = 1f - u; val iv = 1f - v
                    val w0 = iu * iv; val w1 = u * iv; val w2 = u * v; val w3 = iu * v
                    return Vec3(
                        v0.x * w0 + v1.x * w1 + v2.x * w2 + v3.x * w3,
                        v0.y * w0 + v1.y * w1 + v2.y * w2 + v3.y * w3,
                        v0.z * w0 + v1.z * w1 + v2.z * w2 + v3.z * w3
                    )
                }
                for (iv in 0 until stepsV) {
                    val tv0 = iv * invV; val tv1 = (iv + 1) * invV
                    for (iu in 0 until stepsU) {
                        val tu0 = iu * invU; val tu1 = (iu + 1) * invU
                        emitQuadRaw(
                            bilerp(tu0, tv0),
                            bilerp(tu1, tv0),
                            bilerp(tu1, tv1),
                            bilerp(tu0, tv1),
                            r, g, b, a, biasOffset
                        )
                    }
                }
            }
        }

        return Triple(landmarkFloats, cursor, signFaces)
    }
}

internal class ThrissurGlWorldRenderer(
    private val context: Context
) : GLSurfaceView.Renderer {

    init {
        PremiumFonts.init(context)
    }

    @Volatile
    var latestState: SimUiState = SimUiState()

    @Volatile
    var stateProvider: (() -> SimUiState)? = null

    @Volatile
    var hinoMesh: List<HinoRealMeshPoly> = emptyList()

    @Volatile
    var hinoIndexedMesh: HinoRealIndexedMesh? = null

    @Volatile
    var onWorldGpuReady: (() -> Unit)? = null

    @Volatile
    private var notifiedGpuReady = false

    private var viewportW: Int = 1
    private var viewportH: Int = 1

    // Shader programs
    private var skyProg = 0
    private var worldColorProg = 0
    private var instancedGDriveProg = 0
    private var fuelStationProg = 0
    private var signboardProg = 0
    private var waterProg = 0
    private var hinoBusProg = 0
    private var hinoBusShadowProg = 0
    private var fuelWorkerProg = 0
    private var kuthiranEnvProg = 0
    private var peechiDamProg = 0

    // Cached uniform locations (zero glGetUniformLocation calls inside onDrawFrame!)
    private class CamUniformLocs(
        var eye: Int = -1,
        var right: Int = -1,
        var up: Int = -1,
        var fwd: Int = -1,
        var proj: Int = -1
    )
    private val worldColorCamLocs = CamUniformLocs()
    private val instancedCamLocs = CamUniformLocs()
    private val fuelStationCamLocs = CamUniformLocs()
    private val signboardCamLocs = CamUniformLocs()
    private val waterCamLocs = CamUniformLocs()
    private val hinoBusCamLocs = CamUniformLocs()
    private val fuelWorkerCamLocs = CamUniformLocs()
    private val kuthiranEnvCamLocs = CamUniformLocs()
    private val peechiDamCamLocs = CamUniformLocs()

    private var uSkyHorizonFracLoc = -1
    private var uSkyOvercastLoc = -1
    private var uInstTexArrayLoc = -1
    private var uFuelBaseTexLoc = -1
    private var uFuelWideTexLoc = -1
    private var uFuelTallTexLoc = -1
    private var uSignTexLoc = -1
    private var uSignBiasLoc = -1
    private var uWaterTimeLoc = -1
    private var uWaterFogFarLoc = -1
    private var uWorkerTexArrayLoc = -1
    private var uWorkerWorldPosLoc = -1
    private var uWorkerYawCSLoc = -1
    private var uWorkerBoneMatsLoc = -1
    private var uKuthiranAtlasLoc = -1
    private var uKuthiranPortalXformLoc = -1
    private var uKuthiranIsInteriorLoc = -1
    private var uPeechiTexArrayLoc = -1
    private var uPeechiSignAtlasLoc = -1
    private var uPeechiYOffsetLoc = -1
    private var maxSupportedAnisotropy = 1.0f

    // Cached Hino RM2 GPU Bus Shader uniform locations
    private var uBusPosLoc = -1
    private var uBusYawCSLoc = -1
    private var uBusPitchRollLoc = -1
    private var uWheelSpinSteerLoc = -1
    private var uDoorTransformLoc = -1
    private var uDoorOpenActiveLoc = -1
    private var uSteerWheelCSLoc = -1
    private var uLightFlagsLoc = -1
    private var uLightFlags2Loc = -1
    private var uBusWiperLoc = -1
    private var uBusShWiperLoc = -1
    private var uTrafficCoachLoc = -1
    private var uBusAlbedoTexLoc = -1
    private var uBusDetailTexLoc = -1
    private var uBusEnvCubeLoc = -1
    private var uBusShadowAtlasLoc = -1
    private var uBusShadowMatsLoc = -1
    private var uBusActiveCascadesLoc = -1
    private var uBusSunDirLoc = -1
    private var uBusOvercastLoc = -1
    private var uBusShLightVpLoc = -1
    private var uBusShPosLoc = -1
    private var uBusShYawCSLoc = -1
    private var uBusShPitchRollLoc = -1
    private var uBusShWheelSpinSteerLoc = -1
    private var uBusShDoorTransformLoc = -1
    private var uBusShDoorOpenActiveLoc = -1

    // Spatial chunk descriptor for O(1) distance + camera frustum culling inside a single static VBO
    private class SpatialDrawChunk(
        val firstVertex: Int,
        val vertexCount: Int,
        val centerX: Float,
        val centerZ: Float,
        val radius: Float
    )

    // Sky quad VBO
    private var skyVbo = 0

    // Static Road + Ground Plaza VBO (8 floats/vertex: x, y, z, r, g, b, a, biasOffset)
    private var roadVbo = 0
    private var roadVertexCount = 0
    private var roadChunks: List<SpatialDrawChunk> = emptyList()
    private var builtRoadCount = -1

    // Static Landmark VBO (8 floats/vertex: x, y, z, r, g, b, a, biasOffset)
    private var landmarkVbo = 0
    private var landmarkVertexCount = 0
    private var landmarkChunks: List<SpatialDrawChunk> = emptyList()
    private var builtLandmarksForRoads = -1

    // Static GPU Animated Flowing Water VBOs (10 floats/vertex: x, y, z, nx, ny, nz, u, v, waterType, intensity)
    private var waterSurfaceVbo = 0
    private var waterSurfaceVertexCount = 0
    private var waterSurfaceChunks: List<SpatialDrawChunk> = emptyList()
    private var waterMistVbo = 0
    private var waterMistVertexCount = 0
    private var waterMistChunks: List<SpatialDrawChunk> = emptyList()

    // Static GPU Hino RM2 3D Bus VBOs (13 floats/vertex: uploaded ONCE — zero per-frame CPU shading!)
    private var busStaticOpaqueVbo = 0
    private var busStaticOpaqueVertCount = 0
    private var busStaticGlassVbo = 0
    private var busStaticGlassVertCount = 0
    private var builtBusMeshSize = -1
    // Indexed UV-mapped HRM4 Hino RM2 GPU Bus buffers & textures (16 floats/vertex = 64B stride)
    private var busIdxVbo = 0
    private var busOpaqueCullIbo = 0
    private var busOpaqueDoubleIbo = 0
    private var busGlassIbo = 0
    private var busOpaqueCullIdxCount = 0
    private var busOpaqueDoubleIdxCount = 0
    private var busGlassIdxCount = 0
    private var builtBusIndexedVertCount = -1
    private var busAlbedoTexId = 0
    private var busDetailTexId = 0

    // Cached 3D Signboards extracted from Sakthan + Landmarks
    private class GpuSignboardEntry(
        val v0: Vec3,
        val v1: Vec3,
        val v2: Vec3,
        val v3: Vec3,
        val cx: Float,
        val cy: Float,
        val cz: Float,
        val nx: Float,
        val ny: Float,
        val nz: Float,
        val biasDist: Float,
        val spec: SignboardQuadSpec
    )
    private val signboardEntries = ArrayList<GpuSignboardEntry>(128)
    private val signboardTexIds = HashMap<String, Int>(160)
    private var signboardDynamicVbo = 0
    private val signboardQuadFloats = FloatArray(12 * 5) // Up to 4 clipped triangles (6-vertex polygon fan) * (x, y, z, u, v)
    private val signboardQuadBuf: FloatBuffer = ByteBuffer
        .allocateDirect(signboardQuadFloats.size * 4)
        .order(ByteOrder.nativeOrder())
        .asFloatBuffer()
    private val signClipInX = FloatArray(8)
    private val signClipInY = FloatArray(8)
    private val signClipInZ = FloatArray(8)
    private val signClipInU = FloatArray(8)
    private val signClipInV = FloatArray(8)
    private val signClipInCz = FloatArray(8)
    private val signClipOutX = FloatArray(8)
    private val signClipOutY = FloatArray(8)
    private val signClipOutZ = FloatArray(8)
    private val signClipOutU = FloatArray(8)
    private val signClipOutV = FloatArray(8)

    // Dynamic small VBO for Manikandanal active traffic signal lenses, animated barriers & bus shadows
    private var dynamicColorVbo = 0
    private val busShadowFloats = FloatArray(192 * 3 * 8)
    private val busShadowDirectBuf: FloatBuffer = ByteBuffer
        .allocateDirect(busShadowFloats.size * 4)
        .order(ByteOrder.nativeOrder())
        .asFloatBuffer()

    // Zone 1–3 Google Drive GPU Instanced Meshes with spatial chunk culling
    private class GpuInstancedModel(
        val modelIndex: Int,
        val vboId: Int,
        val iboId: Int,
        val instanceVboId: Int,
        val indexCount: Int,
        val instanceCount: Int,
        val maxDrawDist: Float = 360f,
        val chunks: List<SpatialDrawChunk> = emptyList()
    )
    private val gpuGDriveModels = ArrayList<GpuInstancedModel>(32)
    private var gdriveAtlasTexArrayId = 0
    private var builtGDriveModels = false

    // Thrissur District Highway Fuel Stations & Roadside Price Signboards (Google Drive 3D GLB)
    // 3-tier aspect-matched texture arrays: Base materials (512x512), Wide boards (2048x256), Tall hero boards (1024x2048)
    private val gpuFuelStationModels = ArrayList<GpuInstancedModel>(2)
    private var fuelStationAtlasTexArrayId = 0
    private var fuelStationWideSignArrayId = 0
    private var fuelStationTallSignArrayId = 0
    private var builtFuelStationModels = false

    // Animated Rigged 3D Fuel Station Attendants (Google Drive FBX — Petrol Worker 1 & Diesel Worker 2)
    private class GpuSkinnedWorkerModel(
        val workerIndex: Int,
        val vboId: Int,
        val iboId: Int,
        val indexCount: Int,
        val model: FuelStationWorkerAnimator.LoadedFuelWorkerModel
    )
    private val gpuFuelWorkerModels = arrayOfNulls<GpuSkinnedWorkerModel>(2)
    private var fuelWorkerAtlasTexArrayId = 0
    private var builtFuelWorkerModels = false
    private val workerSkinMatsScratch = FloatArray(FuelStationWorkerAnimator.BONE_COUNT * 16)
    private val workerGripFrameLocal = FloatArray(9)
    private var lastWorkerAnimNanos = 0L
    private val hoseDynamicFloats = FloatArray(6144 * 8)
    private val hoseDynamicBuf: FloatBuffer = ByteBuffer
        .allocateDirect(hoseDynamicFloats.size * 4)
        .order(ByteOrder.nativeOrder())
        .asFloatBuffer()
    private var pumpMeterTexId = 0
    private var pumpMeterBitmap: Bitmap? = null
    private var pumpMeterCanvas: Canvas? = null
    private var lastPumpMeterKeyHash = Int.MIN_VALUE
    private var fuelPriceSignTexId = 0
    private val hosePtsX = FloatArray(24)
    private val hosePtsY = FloatArray(24)
    private val hosePtsZ = FloatArray(24)
    private val oneTexScratch = IntArray(1)
    private var signboardPrewarmIndex = 0
    private val idleWorkerListScratch = ArrayList<FuelWorkerWorldPose>(2)
    private val railwayDynamicModelIds = intArrayOf(
        ShoranurRailwaySystem.MODEL_WAG9,
        ShoranurRailwaySystem.MODEL_COACH_1,
        ShoranurRailwaySystem.MODEL_COACH_2
    )

    // Thrissur - Wadakkanchery - Shoranur 2-Track Railway & Animated 7-Coach Trains GPU Instancing
    private var shoranurRailwayAtlasTexArrayId = 0
    private var gpuRailwayStaticTrack: GpuInstancedModel? = null
    private val gpuRailwayDynamicModels = HashMap<Int, GpuInstancedModel>(4)
    private var builtRailwayModels = false
    private val trainInstancesScratch = ArrayList<ShoranurRailwaySystem.RailwayInstance>(24)
    private val trainInstFloatsScratch = FloatArray(48 * 6)
    private val trainInstBuf: FloatBuffer = ByteBuffer
        .allocateDirect(trainInstFloatsScratch.size * 4)
        .order(ByteOrder.nativeOrder())
        .asFloatBuffer()

    // Kuthiran Twin Tunnel Entrance & Drivable Interior (7 separate meshes + dual 1024x1024 atlases)
    private class GpuKuthiranPart(
        val name: String,
        val atlasId: Int,
        val vboId: Int,
        val iboId: Int,
        val indexCount: Int
    )
    private val gpuKuthiranParts = ArrayList<GpuKuthiranPart>(7)
    private var kuthiranExtAtlasTexId = 0
    private var kuthiranIntAtlasTexId = 0
    private var builtKuthiranEnv = false

    // Peechi Dam 1:1 Realistic Gravity Masonry Environment (16-layer PBR array + bilingual signage + animated 4-gate spillway)
    private var peechiMatArrayTexId = 0
    private var peechiSignTexId = 0
    private var peechiStaticVbo = 0
    private var peechiStaticVerts = 0
    private var peechiGatesVbo = 0
    private var peechiGatesVerts = 0
    private var peechiSignVbo = 0
    private var peechiSignVerts = 0
    private var peechiCascadeVbo = 0
    private var peechiCascadeVerts = 0
    private var peechiMistVbo = 0
    private var peechiMistVerts = 0
    private var builtPeechiDam = false

    // Kerala Town-Distinct Buildings/Props/Signs + 27-Species Photorealistic Tree Corridor GPU-Instanced PBR System (100m road-graph chunk streaming + merged static + instanced + LOD0/1/2/billboard)
    private val lamps = CoachLights()
    private val keralaSceneryGl = KeralaSceneryGlSystem(KeralaWorldSceneryProvider, lamps)
    // Photorealistic Procedural Atmospheric Sky Dome + Textured Splat Terrain + PBR Asphalt Road + Ambient Cubemap
    private val keralaEnvGl = KeralaEnvironmentGlSystem(lamps)
    // Cascaded Shadow Maps (2 cascades max) + HDR FBO + Half-Res Bloom + Half-Res Depth SSAO + ACES Filmic Tonemap
    private val keralaPostFx = KeralaPostProcessGlPipeline()
    // Global data-driven Kerala direction board system (Type A roadside, Type B gantry, Type C place name; instanced pillars + shared textures)
    private val directionBoardGl = DirectionBoardGlRenderer(lamps)
    private var renderFrameIndex = 0L

    // Zero-allocation per-frame performance telemetry counters (published at 4 Hz to HUD & 0.2 Hz to KeralaPerf logcat)
    private var frameDrawCalls = 0
    private var frameTriangles = 0
    private var frameRoadDraws = 0
    private var frameLandmarkDraws = 0
    private var frameBusAndTrafficDraws = 0
    private var frameSignboardDraws = 0
    private var dynamicColorVboCapacityBytes = 0
    private var signboardVboCapacityBytes = 0
    private var lastFrameStartNanos = 0L
    private var smoothedFrameMs = 16.67f
    private var lastFrameDtMs = 16.67f
    private val adaptiveQuality = AdaptiveQualityController()
    private val gpuProfiler = GpuTimerQueryProfiler()
    private val dynamicColorRingVbos = IntArray(4)
    private val dynamicColorRingCapacities = IntArray(4)
    private var dynamicColorRingIdx = 0
    private var lastQualityPreset: GraphicsQualityPreset? = null
    private var emaChunkUpdateMs = 0f
    private var emaCullMs = 0f
    private var emaUploadMs = 0f
    private var emaShadowMs = 0f
    private var emaMainPassMs = 0f
    private var emaFoliageMs = 0f
    private var emaBusMs = 0f
    private var emaTrafficMs = 0f
    private var emaPostFxMs = 0f
    private var emaGlCpuTotalMs = 0f
    private var emaSwapVsyncWaitMs = 0f
    private var lastTelemetryPublishNanos = 0L
    private var lastPerfLogNanos = 0L
    private var perfLogFrameCount = 0
    private var perfLogFrameMsSum = 0.0
    private var blankDebugVbo = 0
    private var blankDebugVertCount = 0
    private var blankDebugSegCount = 0
    private var blankDebugBuilt = false
    private var reservationDebugVbo = 0
    private var reservationDebugVertCount = 0
    private var reservationDebugBuilt = false

    override fun onSurfaceCreated(gl: GL10?, config: EGLConfig?) {
        blankDebugVbo = 0
        blankDebugVertCount = 0
        blankDebugSegCount = 0
        blankDebugBuilt = false
        reservationDebugVbo = 0
        reservationDebugVertCount = 0
        reservationDebugBuilt = false
        keralaSceneryGl.resetGpuHandles()
        keralaEnvGl.resetGpuHandles()
        keralaPostFx.resetGpuHandles()
        directionBoardGl.resetGpuHandles()
        gpuProfiler.reset()
        GLES30.glClearColor(0.17f, 0.36f, 0.55f, 1.0f)
        GLES30.glEnable(GLES30.GL_DEPTH_TEST)
        GLES30.glDepthFunc(GLES30.GL_LEQUAL)
        GLES30.glDisable(GLES30.GL_CULL_FACE)

        StartupProfiler.measure("gl_context_and_shaders", StartupProfiler.Category.GPU) {
            GlShaderProgramCache.initForCurrentContext(context)

            // Batch-load/compile 9 core shaders via persistent GLES 3.0 program binary cache.
            // Rare far-zone shaders (fuelWorkerProg, kuthiranEnvProg) are deferred until first draw.
            val coreProgs = GlShaderProgramCache.getOrCompileBatch(
                listOf(
                    GlShaderProgramCache.ShaderSpec("world_sky", SKY_VS, SKY_FS),
                    GlShaderProgramCache.ShaderSpec("world_color", WORLD_COLOR_VS, WORLD_COLOR_FS),
                    GlShaderProgramCache.ShaderSpec("world_gdrive", GDRIVE_INSTANCED_VS, GDRIVE_INSTANCED_FS),
                    GlShaderProgramCache.ShaderSpec("world_fuel_station", GDRIVE_INSTANCED_VS, FUEL_STATION_FS),
                    GlShaderProgramCache.ShaderSpec("world_signboard", SIGNBOARD_VS, SIGNBOARD_FS),
                    GlShaderProgramCache.ShaderSpec("world_water", WATER_VS, WATER_FS),
                    GlShaderProgramCache.ShaderSpec("world_hino_bus", HINO_BUS_VS, HINO_BUS_FS),
                    GlShaderProgramCache.ShaderSpec("world_hino_shadow", HINO_BUS_SHADOW_VS, HINO_BUS_SHADOW_FS)
                )
            )
            skyProg = coreProgs[0]
            worldColorProg = coreProgs[1]
            instancedGDriveProg = coreProgs[2]
            fuelStationProg = coreProgs[3]
            signboardProg = coreProgs[4]
            waterProg = coreProgs[5]
            hinoBusProg = coreProgs[6]
            hinoBusShadowProg = coreProgs[7]
            fuelWorkerProg = 0
            kuthiranEnvProg = 0
            peechiDamProg = 0

            maxSupportedAnisotropy = queryMaxAnisotropy()
            gpuProfiler.initGl()
            gpuProfiler.initAdpfSession(context)
            keralaEnvGl.initGl(
                context = context,
                maxAnisotropy = maxSupportedAnisotropy,
                prebakedSplat = StartupOrchestrator.consumePrebakedTerrainSplat()
            )
            keralaPostFx.initGl()
            keralaSceneryGl.initGl()
            directionBoardGl.initGl(maxSupportedAnisotropy)
            TreeRenderSelfTest.reset()

            // Cache core shader uniform locations once (zero driver lookup overhead per frame!)
            cacheCamUniformLocs(worldColorProg, worldColorCamLocs)
            cacheCamUniformLocs(instancedGDriveProg, instancedCamLocs)
            cacheCamUniformLocs(fuelStationProg, fuelStationCamLocs)
            cacheCamUniformLocs(signboardProg, signboardCamLocs)
            cacheCamUniformLocs(waterProg, waterCamLocs)
            cacheCamUniformLocs(hinoBusProg, hinoBusCamLocs)

            uSkyHorizonFracLoc = GLES30.glGetUniformLocation(skyProg, "uHorizonFrac")
            uSkyOvercastLoc = GLES30.glGetUniformLocation(skyProg, "uOvercastBlend")
            uInstTexArrayLoc = GLES30.glGetUniformLocation(instancedGDriveProg, "uTexArray")
            uFuelBaseTexLoc = GLES30.glGetUniformLocation(fuelStationProg, "uBaseTexArray")
            uFuelWideTexLoc = GLES30.glGetUniformLocation(fuelStationProg, "uWideSignArray")
            uFuelTallTexLoc = GLES30.glGetUniformLocation(fuelStationProg, "uTallSignArray")
            uSignTexLoc = GLES30.glGetUniformLocation(signboardProg, "uSignTex")
            uSignBiasLoc = GLES30.glGetUniformLocation(signboardProg, "uBiasOffset")
            uWaterTimeLoc = GLES30.glGetUniformLocation(waterProg, "uTimeSec")
            uWaterFogFarLoc = GLES30.glGetUniformLocation(waterProg, "uFogFar")
            uWorkerTexArrayLoc = -1
            uWorkerWorldPosLoc = -1
            uWorkerYawCSLoc = -1
            uWorkerBoneMatsLoc = -1
            uKuthiranAtlasLoc = -1
            uKuthiranPortalXformLoc = -1
            uKuthiranIsInteriorLoc = -1
            uPeechiTexArrayLoc = -1
            uPeechiSignAtlasLoc = -1
            uPeechiYOffsetLoc = -1
        }

        uBusPosLoc = GLES30.glGetUniformLocation(hinoBusProg, "uBusPos")
        uBusYawCSLoc = GLES30.glGetUniformLocation(hinoBusProg, "uBusYawCS")
        uBusPitchRollLoc = GLES30.glGetUniformLocation(hinoBusProg, "uBusPitchRoll")
        uWheelSpinSteerLoc = GLES30.glGetUniformLocation(hinoBusProg, "uWheelSpinSteer")
        uDoorTransformLoc = GLES30.glGetUniformLocation(hinoBusProg, "uDoorTransform")
        uDoorOpenActiveLoc = GLES30.glGetUniformLocation(hinoBusProg, "uDoorOpenActive")
        uSteerWheelCSLoc = GLES30.glGetUniformLocation(hinoBusProg, "uSteerWheelCS")
        uLightFlagsLoc = GLES30.glGetUniformLocation(hinoBusProg, "uLightFlags")
        uLightFlags2Loc = GLES30.glGetUniformLocation(hinoBusProg, "uLightFlags2")
        uBusWiperLoc = GLES30.glGetUniformLocation(hinoBusProg, "uWiperCS")
        uBusShWiperLoc = GLES30.glGetUniformLocation(hinoBusShadowProg, "uWiperCS")
        uTrafficCoachLoc = GLES30.glGetUniformLocation(hinoBusProg, "uTrafficCoach")
        uBusAlbedoTexLoc = GLES30.glGetUniformLocation(hinoBusProg, "uBusAlbedoTex")
        uBusDetailTexLoc = GLES30.glGetUniformLocation(hinoBusProg, "uBusDetailTex")
        uBusEnvCubeLoc = GLES30.glGetUniformLocation(hinoBusProg, "uBusEnvCube")
        uBusShadowAtlasLoc = GLES30.glGetUniformLocation(hinoBusProg, "uBusShadowAtlas")
        uBusShadowMatsLoc = GLES30.glGetUniformLocation(hinoBusProg, "uBusShadowMats")
        uBusActiveCascadesLoc = GLES30.glGetUniformLocation(hinoBusProg, "uBusActiveCascades")
        uBusSunDirLoc = GLES30.glGetUniformLocation(hinoBusProg, "uBusSunDir")
        uBusOvercastLoc = GLES30.glGetUniformLocation(hinoBusProg, "uBusOvercast")
        uBusShLightVpLoc = GLES30.glGetUniformLocation(hinoBusShadowProg, "uLightVP")
        uBusShPosLoc = GLES30.glGetUniformLocation(hinoBusShadowProg, "uBusPos")
        uBusShYawCSLoc = GLES30.glGetUniformLocation(hinoBusShadowProg, "uBusYawCS")
        uBusShPitchRollLoc = GLES30.glGetUniformLocation(hinoBusShadowProg, "uBusPitchRoll")
        uBusShWheelSpinSteerLoc = GLES30.glGetUniformLocation(hinoBusShadowProg, "uWheelSpinSteer")
        uBusShDoorTransformLoc = GLES30.glGetUniformLocation(hinoBusShadowProg, "uDoorTransform")
        uBusShDoorOpenActiveLoc = GLES30.glGetUniformLocation(hinoBusShadowProg, "uDoorOpenActive")

        // Fullscreen NDC triangle strip for sky & ground horizon gradient
        val skyVerts = floatArrayOf(
            -1f, -1f,
             1f, -1f,
            -1f,  1f,
             1f,  1f
        )
        val skyBuf = ByteBuffer.allocateDirect(skyVerts.size * 4)
            .order(ByteOrder.nativeOrder())
            .asFloatBuffer()
            .apply { put(skyVerts); position(0) }
        val vbos = IntArray(2)
        GLES30.glGenBuffers(2, vbos, 0)
        skyVbo = vbos[0]
        signboardDynamicVbo = vbos[1]
        GLES30.glGenBuffers(dynamicColorRingVbos.size, dynamicColorRingVbos, 0)
        dynamicColorRingIdx = 0
        dynamicColorVbo = dynamicColorRingVbos[0]

        GLES30.glBindBuffer(GLES30.GL_ARRAY_BUFFER, skyVbo)
        GLES30.glBufferData(GLES30.GL_ARRAY_BUFFER, skyVerts.size * 4, skyBuf, GLES30.GL_STATIC_DRAW)

        // Pre-allocate 4-deep dynamic VBO ring so mid-frame updates never stall the GPU pipeline
        dynamicColorVboCapacityBytes = max(dynamicBarrierFloats.size, hoseDynamicFloats.size) * 4
        for (r in 0 until dynamicColorRingVbos.size) {
            dynamicColorRingCapacities[r] = dynamicColorVboCapacityBytes
            GLES30.glBindBuffer(GLES30.GL_ARRAY_BUFFER, dynamicColorRingVbos[r])
            GLES30.glBufferData(GLES30.GL_ARRAY_BUFFER, dynamicColorVboCapacityBytes, null, GLES30.GL_STREAM_DRAW)
        }

        signboardVboCapacityBytes = signboardQuadFloats.size * 4
        GLES30.glBindBuffer(GLES30.GL_ARRAY_BUFFER, signboardDynamicVbo)
        GLES30.glBufferData(GLES30.GL_ARRAY_BUFFER, signboardVboCapacityBytes, null, GLES30.GL_STREAM_DRAW)

        GLES30.glBindBuffer(GLES30.GL_ARRAY_BUFFER, 0)

        // Reset cached GPU handles when EGL context is recreated
        roadVbo = 0
        roadVertexCount = 0
        roadChunks = emptyList()
        builtRoadCount = -1
        landmarkVbo = 0
        landmarkVertexCount = 0
        landmarkChunks = emptyList()
        builtLandmarksForRoads = -1
        waterSurfaceVbo = 0
        waterSurfaceVertexCount = 0
        waterSurfaceChunks = emptyList()
        waterMistVbo = 0
        waterMistVertexCount = 0
        waterMistChunks = emptyList()
        busStaticOpaqueVbo = 0
        busStaticOpaqueVertCount = 0
        busStaticGlassVbo = 0
        busStaticGlassVertCount = 0
        builtBusMeshSize = -1
        busIdxVbo = 0
        busOpaqueCullIbo = 0
        busOpaqueDoubleIbo = 0
        busGlassIbo = 0
        busOpaqueCullIdxCount = 0
        busOpaqueDoubleIdxCount = 0
        busGlassIdxCount = 0
        builtBusIndexedVertCount = -1
        busAlbedoTexId = 0
        busDetailTexId = 0
        signboardTexIds.clear()
        gpuGDriveModels.clear()
        gdriveAtlasTexArrayId = 0
        builtGDriveModels = false
        gpuFuelStationModels.clear()
        fuelStationAtlasTexArrayId = 0
        fuelStationWideSignArrayId = 0
        fuelStationTallSignArrayId = 0
        builtFuelStationModels = false
        gpuFuelWorkerModels.fill(null)
        fuelWorkerAtlasTexArrayId = 0
        builtFuelWorkerModels = false
        pumpMeterTexId = 0
        lastPumpMeterKeyHash = Int.MIN_VALUE
        fuelPriceSignTexId = 0
        signboardPrewarmIndex = 0
        shoranurRailwayAtlasTexArrayId = 0
        gpuRailwayStaticTrack = null
        gpuRailwayDynamicModels.clear()
        builtRailwayModels = false
        gpuKuthiranParts.clear()
        kuthiranExtAtlasTexId = 0
        kuthiranIntAtlasTexId = 0
        builtKuthiranEnv = false
        peechiMatArrayTexId = 0
        peechiSignTexId = 0
        peechiStaticVbo = 0
        peechiStaticVerts = 0
        peechiGatesVbo = 0
        peechiGatesVerts = 0
        peechiSignVbo = 0
        peechiSignVerts = 0
        peechiCascadeVbo = 0
        peechiCascadeVerts = 0
        peechiMistVbo = 0
        peechiMistVerts = 0
        builtPeechiDam = false
    }

    override fun onSurfaceChanged(gl: GL10?, width: Int, height: Int) {
        viewportW = width.coerceAtLeast(1)
        viewportH = height.coerceAtLeast(1)
        GLES30.glViewport(0, 0, viewportW, viewportH)
    }

    fun release() {
        gpuProfiler.releaseAdpf()
    }

    private fun ensureFuelWorkerProgram(): Int {
        if (fuelWorkerProg != 0) return fuelWorkerProg
        fuelWorkerProg = GlShaderProgramCache.getOrCompileProgram(
            name = "world_fuel_worker",
            vertexSrc = FUEL_WORKER_VS,
            fragmentSrc = FUEL_WORKER_FS
        )
        if (fuelWorkerProg != 0) {
            cacheCamUniformLocs(fuelWorkerProg, fuelWorkerCamLocs)
            uWorkerTexArrayLoc = GLES30.glGetUniformLocation(fuelWorkerProg, "uTexArray")
            uWorkerWorldPosLoc = GLES30.glGetUniformLocation(fuelWorkerProg, "uWorldPos")
            uWorkerYawCSLoc = GLES30.glGetUniformLocation(fuelWorkerProg, "uWorldYawCS")
            uWorkerBoneMatsLoc = GLES30.glGetUniformLocation(fuelWorkerProg, "uBoneMats")
        }
        return fuelWorkerProg
    }

    private fun ensureKuthiranEnvProgram(): Int {
        if (kuthiranEnvProg != 0) return kuthiranEnvProg
        kuthiranEnvProg = GlShaderProgramCache.getOrCompileProgram(
            name = "world_kuthiran_env",
            vertexSrc = KUTHIRAN_ENV_VS,
            fragmentSrc = KUTHIRAN_ENV_FS
        )
        if (kuthiranEnvProg != 0) {
            cacheCamUniformLocs(kuthiranEnvProg, kuthiranEnvCamLocs)
            uKuthiranAtlasLoc = GLES30.glGetUniformLocation(kuthiranEnvProg, "uKuthiranAtlas")
            uKuthiranPortalXformLoc = GLES30.glGetUniformLocation(kuthiranEnvProg, "uPortalTransform")
            uKuthiranIsInteriorLoc = GLES30.glGetUniformLocation(kuthiranEnvProg, "uIsInterior")
        }
        return kuthiranEnvProg
    }

    private fun ensurePeechiDamProgram(): Int {
        if (peechiDamProg != 0) return peechiDamProg
        peechiDamProg = GlShaderProgramCache.getOrCompileProgram(
            name = "world_peechi_dam",
            vertexSrc = PEECHI_DAM_VS,
            fragmentSrc = PEECHI_DAM_FS
        )
        if (peechiDamProg != 0) {
            cacheCamUniformLocs(peechiDamProg, peechiDamCamLocs)
            uPeechiTexArrayLoc = GLES30.glGetUniformLocation(peechiDamProg, "uPeechiTexArray")
            uPeechiSignAtlasLoc = GLES30.glGetUniformLocation(peechiDamProg, "uPeechiSignAtlas")
            uPeechiYOffsetLoc = GLES30.glGetUniformLocation(peechiDamProg, "uYOffset")
        }
        return peechiDamProg
    }

    private fun uploadOrphanedDynamicColorVbo(buf: FloatBuffer, byteLen: Int): Int {
        if (byteLen <= 0) return dynamicColorVbo
        dynamicColorRingIdx = (dynamicColorRingIdx + 1) % dynamicColorRingVbos.size
        val vbo = dynamicColorRingVbos[dynamicColorRingIdx]
        dynamicColorVbo = vbo
        val allocBytes = maxOf(byteLen, dynamicColorRingCapacities[dynamicColorRingIdx], dynamicColorVboCapacityBytes)
        dynamicColorRingCapacities[dynamicColorRingIdx] = allocBytes
        GLES30.glBindBuffer(GLES30.GL_ARRAY_BUFFER, vbo)
        GLES30.glBufferData(GLES30.GL_ARRAY_BUFFER, allocBytes, null, GLES30.GL_STREAM_DRAW)
        GLES30.glBufferSubData(GLES30.GL_ARRAY_BUFFER, 0, byteLen, buf)
        GLES30.glBindBuffer(GLES30.GL_ARRAY_BUFFER, 0)
        return vbo
    }

    override fun onDrawFrame(gl: GL10?) {
        GpuTimerQueryProfiler.traceBegin("BBS_FrameTotal")
        val frameStartNanos = System.nanoTime()
        if (lastFrameStartNanos != 0L) {
            val dtMs = ((frameStartNanos - lastFrameStartNanos) * 1e-6).toFloat().coerceIn(1.0f, 250.0f)
            lastFrameDtMs = dtMs
            smoothedFrameMs = smoothedFrameMs * 0.90f + dtMs * 0.10f
            perfLogFrameCount++
            perfLogFrameMsSum += dtMs.toDouble()
        }
        lastFrameStartNanos = frameStartNanos
        gpuProfiler.pollSystemThermalAndGcIfDue()
        gpuProfiler.beginFrameGpuTimer()
        frameDrawCalls = 0
        frameTriangles = 0
        frameRoadDraws = 0
        frameLandmarkDraws = 0
        frameBusAndTrafficDraws = 0
        frameSignboardDraws = 0

        val state = stateProvider?.invoke() ?: latestState
        val w = viewportW.toFloat()
        val h = viewportH.toFloat()

        // Stage 1 GPU uploads: roads, landmarks, and AI traffic vehicles needed immediately at spawn.
        // Secondary far-zone uploads (water, fuel stations/workers, Shoranur railway, Kuthiran tunnel)
        // stream 1 zone per frame AFTER the first playable frame (or immediately if camera teleports nearby).
        if (state.roads.isNotEmpty()) {
            ensureRoadAndLandmarkVbos(state.roads)
            directionBoardGl.ensureBuilt(context, state.roads)

            val nearKuthiran = state.busPos.x > 1200f && state.busPos.z > 400f
            val nearPeechi = state.busPos.x > 2600f && state.busPos.z in -300f..550f
            val nearRailway = state.busPos.z > 850f || (state.busPos.x < -40f && state.busPos.z in -140f..220f)
            if (nearKuthiran && !builtKuthiranEnv) ensureKuthiranTunnelMeshes()
            if (nearPeechi && !builtPeechiDam) ensurePeechiDamMeshes(state.roads)
            if (nearRailway && !builtRailwayModels) ensureShoranurRailwayMeshes()

            if (notifiedGpuReady) {
                when {
                    waterSurfaceVbo == 0 -> ensureAnimatedWaterVbos()
                    !builtFuelStationModels -> ensureFuelStationMeshes(state.roads)
                    !builtFuelWorkerModels -> ensureFuelWorkerMeshes()
                    !builtRailwayModels -> ensureShoranurRailwayMeshes()
                    !builtKuthiranEnv -> ensureKuthiranTunnelMeshes()
                    !builtPeechiDam -> ensurePeechiDamMeshes(state.roads)
                }
            }
        }

        // Compute CameraRig identical to Thrissur3DRoadViewport (bypass clip clamp during cinematic refuel cutscene or pre-load!)
        val lookTarget = state.camFocusPos
        val camEye = if (state.refuel.isCutsceneActive || state.roads.isEmpty()) {
            state.camEyePos
        } else {
            ThrissurSimViewModel.preventRoadMeshCameraClip(
                focusPos = lookTarget,
                candidateEye = state.camEyePos,
                busPos = state.busPos,
                busHeadingRad = state.busHeadingRad,
                cameraMode = state.cameraMode
            )
        }

        val rawDirX = lookTarget.x - camEye.x
        val rawDirY = lookTarget.y - camEye.y
        val rawDirZ = lookTarget.z - camEye.z
        val dirLen = sqrt(rawDirX * rawDirX + rawDirY * rawDirY + rawDirZ * rawDirZ).coerceAtLeast(0.001f)
        val fwd = Vec3(rawDirX / dirLen, rawDirY / dirLen, rawDirZ / dirLen)

        val rx = fwd.z
        val rz = -fwd.x
        val rLen = hypot(rx, rz).coerceAtLeast(0.001f)
        val right = Vec3(rx / rLen, 0f, rz / rLen)

        val ux = fwd.y * right.z - fwd.z * right.y
        val uy = fwd.z * right.x - fwd.x * right.z
        val uz = fwd.x * right.y - fwd.y * right.x
        val uLen = sqrt(ux * ux + uy * uy + uz * uz).coerceAtLeast(0.001f)
        val up = Vec3(ux / uLen, uy / uLen, uz / uLen)

        val pitchRad = asin((-fwd.y).coerceIn(-0.95f, 0.95f))
        val minFov = if (state.refuel.isCutsceneActive) 36f else 50f
        val cinematicHalfFovRad = Math.toRadians((state.cameraFovDeg.coerceIn(minFov, 70f) * 0.5f).toDouble())
        val fovScale = (h * 0.5f) / tan(cinematicHalfFovRad).toFloat()
        val horizonY = (h * 0.5f - tan(pitchRad) * fovScale).coerceIn(0f, h * 0.85f)

        val quality = state.graphicsQuality
        if (lastQualityPreset != quality) {
            lastQualityPreset = quality
            adaptiveQuality.reset()
        }
        adaptiveQuality.update(lastFrameDtMs)

        val lockNativeScale = RenderDebugFlags.showRenderScaleDebug
        val effRenderScale = if (lockNativeScale) 1.0f else adaptiveQuality.resolutionScale
        val effShadowCascades = adaptiveQuality.effectiveShadowCascades(quality)
        val effSsaoTaps = adaptiveQuality.effectiveSsaoTaps(quality)
        val effBloom = adaptiveQuality.effectiveBloomEnabled(quality)
        val overdrawDebug = RenderDebugFlags.overdrawDebugEnabled
        val lodDebugEnabled = RenderDebugFlags.lodDebugEnabled
        val solidTreeDebug = RenderDebugFlags.opaqueSolidTreeDebugEnabled
        val blankRoadsideDebug = RenderDebugFlags.blankRoadsideDebugEnabled
        val syncGpuStage = RenderDebugFlags.gpuStageSyncProfileEnabled

        val projScaleX = fovScale / (w * 0.5f)
        val projScaleY = fovScale / (h * 0.5f)
        val nearZ = 0.25f
        val farZ = quality.farClipM
        val depthA = (farZ + nearZ) / (farZ - nearZ)
        val depthB = (-2.0f * farZ * nearZ) / (farZ - nearZ)

        val inKuthiranValley = camEye.x in 1760f..3520f && camEye.z > 780f
        // Gradual cloud entry from Neriamangalam. Vary visibility over hundreds of
        // metres so hairpin legs share the same fog bank and camera cuts stay stable.
        val foothills = if (camEye.z < -6000f) ((camEye.x - 11800f)/1200f).coerceIn(0f,1f) else 0f
        val altitude = ((camEye.y - 12f)/275f).coerceIn(0f,1f)
        val mist = CoachLights.density(camEye, state.simTimeSec)
        lamps.update(state.busPos, state.busHeadingRad, state.headlightMode)
        val cloudCover = if (inKuthiranValley) 1f else foothills * (.85f + .15f*altitude)
        keralaEnvGl.hillMist = mist
        keralaEnvGl.flowTime = state.simTimeSec
        keralaSceneryGl.hillMist = mist
        directionBoardGl.hillMist = mist
        renderFrameIndex++

        // 0A. Non-blocking 100m road-graph scenery chunk streaming (<= 24 active chunks, hysteresis)
        GpuTimerQueryProfiler.traceBegin("BBS_SceneryStream")
        if (state.roads.isNotEmpty()) {
            StartupOrchestrator.consumePrebuiltWorldIndex()?.let { prebuiltIdx ->
                keralaSceneryGl.installPrebuiltWorldIndex(
                    index = prebuiltIdx,
                    spawnX = camEye.x,
                    spawnZ = camEye.z,
                    fwdX = fwd.x,
                    fwdZ = fwd.z
                )
            }
            keralaSceneryGl.updateStreaming(
                context = context,
                roads = state.roads,
                camX = camEye.x,
                camZ = camEye.z,
                fwdX = fwd.x,
                fwdZ = fwd.z,
                quality = quality,
                maxAnisotropy = maxSupportedAnisotropy
            )
            if (RenderDebugFlags.runStartupSelfTest) {
                TreeRenderSelfTest.runIfReady(keralaSceneryGl, keralaEnvGl, keralaPostFx)
            }
        }
        GpuTimerQueryProfiler.traceEnd()
        emaChunkUpdateMs = emaChunkUpdateMs * 0.88f + keralaSceneryGl.lastChunkUpdateMs * 0.12f
        emaUploadMs = emaUploadMs * 0.88f + keralaSceneryGl.lastUploadMs * 0.12f

        // 0B. Dynamic-viewport R11G11B10F HDR + 2-Cascade CSM Offscreen Targets (0 FBO reallocs on scale step!)
        keralaPostFx.ensureTargets(
            width = viewportW,
            height = viewportH,
            quality = quality,
            renderScale = effRenderScale,
            effectiveShadowCascades = effShadowCascades,
            forceHdrForOverdraw = overdrawDebug
        )
        GpuTimerQueryProfiler.traceBegin("BBS_ShadowPass")
        val shStartNs = System.nanoTime()
        if (effShadowCascades > 0 && !overdrawDebug) {
            val cascadeToUpdate = keralaPostFx.nextCascadeToUpdate(renderFrameIndex, camEye.x, camEye.z, quality)
            if (cascadeToUpdate in 0 until effShadowCascades) {
                keralaPostFx.updateSingleCascadeMatrix(cascadeToUpdate, camEye.x, camEye.z, fwd.x, fwd.z)
                if (keralaPostFx.beginShadowPassForCascade(cascadeToUpdate)) {
                    gpuProfiler.beginPassTimer(GpuTimerQueryProfiler.PASS_SHADOW)
                    keralaSceneryGl.drawShadowCasters(
                        cascadeIdx = cascadeToUpdate,
                        simTimeSec = state.simTimeSec,
                        camEyeX = camEye.x,
                        camEyeZ = camEye.z,
                        postFx = keralaPostFx
                    )
                    val busShadowTris = drawHinoBusShadowCasterGl(
                        cascadeIdx = cascadeToUpdate,
                        state = state
                    )
                    gpuProfiler.endPassTimer(GpuTimerQueryProfiler.PASS_SHADOW)
                    keralaPostFx.endShadowPass()
                    frameDrawCalls += keralaSceneryGl.lastShadowDraws + if (busShadowTris > 0) 1 else 0
                    frameTriangles += keralaSceneryGl.lastShadowTriangles.toInt() + busShadowTris
                }
            }
        }
        if (syncGpuStage) GLES30.glFinish()
        val shMs = (System.nanoTime() - shStartNs) * 1e-6f
        emaShadowMs = emaShadowMs * 0.88f + shMs * 0.12f
        GpuTimerQueryProfiler.traceEnd()

        // Bind HDR Scene Framebuffer (or default FBO 0 on Low)
        GpuTimerQueryProfiler.traceBegin("BBS_MainPass")
        val mainStartNs = System.nanoTime()
        val usingHdrFbo = keralaPostFx.beginScenePass(viewportW, viewportH)
        if (overdrawDebug) {
            GLES30.glClearColor(0f, 0f, 0f, 1f)
            GLES30.glClear(GLES30.GL_COLOR_BUFFER_BIT or GLES30.GL_DEPTH_BUFFER_BIT)
            GLES30.glColorMask(false, false, false, false)
        } else {
            GLES30.glClearColor(0.17f, 0.36f, 0.55f, 1.0f)
            GLES30.glClear(GLES30.GL_COLOR_BUFFER_BIT or GLES30.GL_DEPTH_BUFFER_BIT)
        }

        // 1. Branchless 3-Tap Splat-Map 3D Kerala Terrain (writes depth first for Early-Z!)
        gpuProfiler.beginPassTimer(GpuTimerQueryProfiler.PASS_TERRAIN)
        keralaEnvGl.drawTexturedTerrain(
            camEye = camEye,
            right = right,
            up = up,
            fwd = fwd,
            projScaleX = projScaleX,
            projScaleY = projScaleY,
            depthA = depthA,
            depthB = depthB,
            quality = quality,
            postFx = keralaPostFx,
            overcastBlend = cloudCover
        )
        gpuProfiler.endPassTimer(GpuTimerQueryProfiler.PASS_TERRAIN)
        frameDrawCalls += 1
        frameTriangles += 2048

        // Enable hardware Z-buffer for all 3D world geometry
        GLES30.glEnable(GLES30.GL_DEPTH_TEST)
        GLES30.glDepthMask(true)
        GLES30.glDepthFunc(GLES30.GL_LEQUAL)
        GLES30.glEnable(GLES30.GL_BLEND)
        GLES30.glBlendFunc(GLES30.GL_SRC_ALPHA, GLES30.GL_ONE_MINUS_SRC_ALPHA)

        // 2. Render Static Roads, Shoulders, Bellmouths & Lane Markings with PBR Asphalt Material Shader
        if (roadVbo != 0 && roadChunks.isNotEmpty()) {
            gpuProfiler.beginPassTimer(GpuTimerQueryProfiler.PASS_ROAD)
            drawRoadVboPbr(
                vbo = roadVbo,
                chunks = roadChunks,
                maxDrawDist = (quality.farClipM * 0.85f).coerceAtLeast(520f),
                camEye = camEye,
                right = right,
                up = up,
                fwd = fwd,
                projScaleX = projScaleX,
                projScaleY = projScaleY,
                depthA = depthA,
                depthB = depthB,
                quality = quality,
                overcastBlend = cloudCover
            )
            gpuProfiler.endPassTimer(GpuTimerQueryProfiler.PASS_ROAD)
        }

        // 3. Render Opaque World Geometry FIRST (Landmarks, Opaque Scenery Buildings & Bark Trunks, Kuthiran, Fuel, Railway)
        gpuProfiler.beginPassTimer(GpuTimerQueryProfiler.PASS_OPAQUE_SCENERY)
        if (landmarkVbo != 0 && landmarkChunks.isNotEmpty()) {
            drawSpatialColorVbo(
                vbo = landmarkVbo,
                chunks = landmarkChunks,
                maxDrawDist = 420f,
                camEye = camEye,
                right = right,
                up = up,
                fwd = fwd,
                projScaleX = projScaleX,
                projScaleY = projScaleY,
                depthA = depthA,
                depthB = depthB
            )
        }
        drawDynamicTrafficSignalFaces(
            phase = state.manikandanalSignal,
            camEye = camEye,
            right = right,
            up = up,
            fwd = fwd,
            projScaleX = projScaleX,
            projScaleY = projScaleY,
            depthA = depthA,
            depthB = depthB
        )
        drawDynamicShoranurStationBarrierFaces(
            entryOpenFrac = state.shoranurStationEntryBarrierOpenFrac,
            exitOpenFrac = state.shoranurStationExitBarrierOpenFrac,
            camEye = camEye,
            right = right,
            up = up,
            fwd = fwd,
            projScaleX = projScaleX,
            projScaleY = projScaleY,
            depthA = depthA,
            depthB = depthB
        )
        drawDynamicZone3Faces(
            simTimeSec = state.simTimeSec,
            activeTollLaneIdx = state.paliyekkaraTollActiveLaneIdx,
            tollBarrierOpenFrac = state.paliyekkaraTollBarrierOpenFrac,
            camEye = camEye,
            right = right,
            up = up,
            fwd = fwd,
            projScaleX = projScaleX,
            projScaleY = projScaleY,
            depthA = depthA,
            depthB = depthB
        )
        drawDynamicZone4Faces(
            simTimeSec = state.simTimeSec,
            lcPhase = state.muthuvaraLcPhase,
            lcBarrierClosedFrac = state.muthuvaraLcBarrierClosedFrac,
            camEye = camEye,
            right = right,
            up = up,
            fwd = fwd,
            projScaleX = projScaleX,
            projScaleY = projScaleY,
            depthA = depthA,
            depthB = depthB
        )
        drawDynamicZone5Faces(
            simTimeSec = state.simTimeSec,
            activeNattikaLaneIdx = state.nattikaTollActiveLaneIdx,
            nattikaBarrierOpenFrac = state.nattikaTollBarrierOpenFrac,
            camEye = camEye,
            right = right,
            up = up,
            fwd = fwd,
            projScaleX = projScaleX,
            projScaleY = projScaleY,
            depthA = depthA,
            depthB = depthB
        )

        if (overdrawDebug) {
            GLES30.glColorMask(true, true, true, true)
        }
        keralaSceneryGl.prepareFrameAndCull(
            simTimeSec = state.simTimeSec,
            camEyeX = camEye.x, camEyeY = camEye.y, camEyeZ = camEye.z,
            rightX = right.x, rightY = right.y, rightZ = right.z,
            upX = up.x, upY = up.y, upZ = up.z,
            fwdX = fwd.x, fwdY = fwd.y, fwdZ = fwd.z,
            projScaleX = projScaleX, projScaleY = projScaleY,
            depthA = depthA, depthB = depthB,
            quality = quality,
            postFx = keralaPostFx,
            overcastBlend = cloudCover,
            overdrawDebug = overdrawDebug,
            solidTreeDebug = solidTreeDebug
        )
        keralaSceneryGl.drawOpaquePass(
            simTimeSec = state.simTimeSec,
            camEyeX = camEye.x, camEyeY = camEye.y, camEyeZ = camEye.z,
            rightX = right.x, rightY = right.y, rightZ = right.z,
            upX = up.x, upY = up.y, upZ = up.z,
            fwdX = fwd.x, fwdY = fwd.y, fwdZ = fwd.z,
            projScaleX = projScaleX, projScaleY = projScaleY,
            depthA = depthA, depthB = depthB,
            quality = quality,
            envSystem = keralaEnvGl,
            postFx = keralaPostFx,
            overcastBlend = cloudCover,
            lodDebugEnabled = lodDebugEnabled
        )
        if (overdrawDebug) {
            GLES30.glColorMask(false, false, false, false)
        }
        emaCullMs = emaCullMs * 0.88f + keralaSceneryGl.lastCullMs * 0.12f

        if (builtKuthiranEnv && kuthiranExtAtlasTexId != 0 && kuthiranIntAtlasTexId != 0 && gpuKuthiranParts.isNotEmpty()) {
            drawKuthiranTunnelEntrances(
                camEye = camEye,
                right = right,
                up = up,
                fwd = fwd,
                projScaleX = projScaleX,
                projScaleY = projScaleY,
                depthA = depthA,
                depthB = depthB
            )
        }
        if (builtPeechiDam && peechiMatArrayTexId != 0 && peechiSignTexId != 0 && peechiStaticVbo != 0) {
            drawPeechiDamEnvironment(
                gateLiftFrac = state.peechiGateLiftFrac,
                camEye = camEye,
                right = right,
                up = up,
                fwd = fwd,
                projScaleX = projScaleX,
                projScaleY = projScaleY,
                depthA = depthA,
                depthB = depthB
            )
        }
        if (builtFuelStationModels &&
            fuelStationAtlasTexArrayId != 0 &&
            fuelStationWideSignArrayId != 0 &&
            fuelStationTallSignArrayId != 0 &&
            gpuFuelStationModels.isNotEmpty()
        ) {
            drawFuelStationAssets(
                camEye = camEye,
                right = right,
                up = up,
                fwd = fwd,
                projScaleX = projScaleX,
                projScaleY = projScaleY,
                depthA = depthA,
                depthB = depthB
            )
            drawFuelWorkersHoseAndPumpMeter(
                state = state,
                camEye = camEye,
                right = right,
                up = up,
                fwd = fwd,
                projScaleX = projScaleX,
                projScaleY = projScaleY,
                depthA = depthA,
                depthB = depthB
            )
        }
        if (builtRailwayModels && shoranurRailwayAtlasTexArrayId != 0) {
            drawShoranurRailwayTracksAndTrains(
                simTimeSec = state.simTimeSec,
                camEye = camEye,
                right = right,
                up = up,
                fwd = fwd,
                projScaleX = projScaleX,
                projScaleY = projScaleY,
                depthA = depthA,
                depthB = depthB
            )
        }
        gpuProfiler.endPassTimer(GpuTimerQueryProfiler.PASS_OPAQUE_SCENERY)

        // 4. Render Player Hino RM2 Bus (opaque depth written before Early-Z Sky!)
        gpuProfiler.beginPassTimer(GpuTimerQueryProfiler.PASS_BUS_TRAFFIC)
        emaTrafficMs = 0f

        if (hinoIndexedMesh == null && hinoMesh.isEmpty()) {
            HinoRealMeshCache.cachedIndexedMesh?.let { hinoIndexedMesh = it }
            val cached = HinoRealMeshCache.cachedMesh
            if (cached.isNotEmpty()) hinoMesh = cached
            if (hinoIndexedMesh == null && hinoMesh.isEmpty()) {
                HinoRealMeshCache.getOrLoad(context)
                HinoRealMeshCache.cachedIndexedMesh?.let { hinoIndexedMesh = it }
                val afterLoad = HinoRealMeshCache.cachedMesh
                if (afterLoad.isNotEmpty()) hinoMesh = afterLoad
            }
        }
        val busStartNs = System.nanoTime()
        if (state.cameraMode == CameraViewMode.Chase || state.cameraMode == CameraViewMode.Orbit) {
            GpuTimerQueryProfiler.traceBegin("BBS_BusDraw")
            drawHinoRm2BusGl(
                state = state,
                camEye = camEye,
                right = right,
                up = up,
                fwd = fwd,
                projScaleX = projScaleX,
                projScaleY = projScaleY,
                depthA = depthA,
                depthB = depthB,
                overcastBlend = cloudCover
            )
            GpuTimerQueryProfiler.traceEnd()
        }
        val busMs = (System.nanoTime() - busStartNs) * 1e-6f
        emaBusMs = emaBusMs * 0.88f + busMs * 0.12f
        gpuProfiler.endPassTimer(GpuTimerQueryProfiler.PASS_BUS_TRAFFIC)

        // 4B. Global Data-Driven Kerala Direction Boards (Type A, Type B Gantry, Type C Name — instanced pillars + crisp single-sided panels)
        if (!overdrawDebug) {
            directionBoardGl.draw(
                camEye = camEye,
                right = right,
                up = up,
                fwd = fwd,
                projScaleX = projScaleX,
                projScaleY = projScaleY,
                depthA = depthA,
                depthB = depthB,
                overcastBlend = cloudCover
            )
            frameDrawCalls += directionBoardGl.lastDrawCalls
            frameTriangles += directionBoardGl.lastTriangles
            frameSignboardDraws += directionBoardGl.lastDrawCalls
        }

        // 5. Atmospheric Sky Dome AFTER all opaque terrain/roads/buildings/trunks/bus/traffic:
        //    Hardware Early-Z rejects every occluded sky fragment before running the cloud/Rayleigh shader!
        if (!overdrawDebug) {
            gpuProfiler.beginPassTimer(GpuTimerQueryProfiler.PASS_SKY)
            keralaEnvGl.drawAtmosphericSkyDome(
                right = right,
                up = up,
                fwd = fwd,
                projScaleX = projScaleX,
                projScaleY = projScaleY,
                simTimeSec = state.simTimeSec,
                overcastBlend = cloudCover
            )
            gpuProfiler.endPassTimer(GpuTimerQueryProfiler.PASS_SKY)
            frameDrawCalls += 1
            frameTriangles += 2
        }

        // Restore Z-write & alpha blend for cutout foliage, signboards, and animated water
        GLES30.glEnable(GLES30.GL_DEPTH_TEST)
        GLES30.glDepthMask(true)
        GLES30.glDepthFunc(GLES30.GL_LEQUAL)

        // 6. Near/Mid Alpha-Cutout Foliage (LOD0/LOD1/LOD2), 3D Signboards, and Flowing Water
        gpuProfiler.beginPassTimer(GpuTimerQueryProfiler.PASS_FOLIAGE_NEAR)
        keralaSceneryGl.drawCutoutNearPass(
            simTimeSec = state.simTimeSec,
            camEyeX = camEye.x, camEyeY = camEye.y, camEyeZ = camEye.z,
            rightX = right.x, rightY = right.y, rightZ = right.z,
            upX = up.x, upY = up.y, upZ = up.z,
            fwdX = fwd.x, fwdY = fwd.y, fwdZ = fwd.z,
            projScaleX = projScaleX, projScaleY = projScaleY,
            depthA = depthA, depthB = depthB,
            quality = quality,
            envSystem = keralaEnvGl,
            postFx = keralaPostFx,
            overcastBlend = cloudCover,
            lodDebugEnabled = lodDebugEnabled
        )
        GLES30.glEnable(GLES30.GL_BLEND)
        GLES30.glBlendFunc(GLES30.GL_SRC_ALPHA, GLES30.GL_ONE_MINUS_SRC_ALPHA)
        if (signboardEntries.isNotEmpty()) {
            drawTexturedSignboards3D(
                camEye = camEye,
                right = right,
                up = up,
                fwd = fwd,
                projScaleX = projScaleX,
                projScaleY = projScaleY,
                depthA = depthA,
                depthB = depthB
            )
        }
        if (waterProg != 0 && (waterSurfaceVertexCount > 0 || waterMistVertexCount > 0)) {
            drawAnimatedFlowingWater(
                simTimeSec = state.simTimeSec,
                camEye = camEye,
                right = right,
                up = up,
                fwd = fwd,
                projScaleX = projScaleX,
                projScaleY = projScaleY,
                depthA = depthA,
                depthB = depthB,
                farClipM = farZ
            )
        }
        if (waterProg != 0 && builtPeechiDam && state.peechiGateLiftFrac > 0.05f &&
            (peechiCascadeVbo != 0 || peechiMistVbo != 0)
        ) {
            drawPeechiSpillwayWater(
                simTimeSec = state.simTimeSec,
                camEye = camEye,
                right = right,
                up = up,
                fwd = fwd,
                projScaleX = projScaleX,
                projScaleY = projScaleY,
                depthA = depthA,
                depthB = depthB
            )
        }
        gpuProfiler.endPassTimer(GpuTimerQueryProfiler.PASS_FOLIAGE_NEAR)

        // 7. Distant 8-View Camera-Facing Tree Impostors (>= 155 m) & Curved Forest Horizon Walls (>= 152 m)
        gpuProfiler.beginPassTimer(GpuTimerQueryProfiler.PASS_FOLIAGE_BILLBOARD)
        keralaSceneryGl.drawBillboardAndFarPass(
            simTimeSec = state.simTimeSec,
            camEyeX = camEye.x, camEyeY = camEye.y, camEyeZ = camEye.z,
            rightX = right.x, rightY = right.y, rightZ = right.z,
            upX = up.x, upY = up.y, upZ = up.z,
            fwdX = fwd.x, fwdY = fwd.y, fwdZ = fwd.z,
            projScaleX = projScaleX, projScaleY = projScaleY,
            depthA = depthA, depthB = depthB,
            quality = quality,
            envSystem = keralaEnvGl,
            postFx = keralaPostFx,
            overcastBlend = cloudCover,
            lodDebugEnabled = lodDebugEnabled
        )
        gpuProfiler.endPassTimer(GpuTimerQueryProfiler.PASS_FOLIAGE_BILLBOARD)

        emaFoliageMs = emaFoliageMs * 0.88f + keralaSceneryGl.lastFoliageDrawMs * 0.12f
        frameDrawCalls += keralaSceneryGl.lastStaticDraws + keralaSceneryGl.lastInstancedDraws
        frameTriangles += keralaSceneryGl.lastTriangles.toInt()

        // 7B. Optional Blank-Roadside Debug Overlay (red 3D edge markers; lazy static VBO, zero cost when OFF)
        if (blankRoadsideDebug && state.roads.isNotEmpty()) {
            ensureBlankRoadsideDebugVbo(state.roads)
            if (blankDebugVbo != 0 && blankDebugVertCount > 0) {
                GLES30.glEnable(GLES30.GL_BLEND)
                GLES30.glBlendFunc(GLES30.GL_SRC_ALPHA, GLES30.GL_ONE_MINUS_SRC_ALPHA)
                drawStaticColorVbo(
                    vbo = blankDebugVbo,
                    vertexCount = blankDebugVertCount,
                    camEye = camEye,
                    right = right,
                    up = up,
                    fwd = fwd,
                    projScaleX = projScaleX,
                    projScaleY = projScaleY,
                    depthA = depthA,
                    depthB = depthB
                )
                GLES30.glDisable(GLES30.GL_BLEND)
            }
        }

        // 7C. Dev-Only RoadReservation Zone & Violation Overlay (Step 11 — lazy static VBO, zero cost when OFF)
        if (RenderDebugFlags.roadReservationDebugEnabled && state.roads.isNotEmpty()) {
            ensureRoadReservationDebugVbo(state.roads)
            if (reservationDebugVbo != 0 && reservationDebugVertCount > 0) {
                GLES30.glEnable(GLES30.GL_BLEND)
                GLES30.glBlendFunc(GLES30.GL_SRC_ALPHA, GLES30.GL_ONE_MINUS_SRC_ALPHA)
                drawStaticColorVbo(
                    vbo = reservationDebugVbo,
                    vertexCount = reservationDebugVertCount,
                    camEye = camEye,
                    right = right,
                    up = up,
                    fwd = fwd,
                    projScaleX = projScaleX,
                    projScaleY = projScaleY,
                    depthA = depthA,
                    depthB = depthB
                )
                GLES30.glDisable(GLES30.GL_BLEND)
            }
        }

        if (overdrawDebug) {
            GLES30.glColorMask(true, true, true, true)
        }
        if (syncGpuStage) GLES30.glFinish()
        val mainTotalMs = (System.nanoTime() - mainStartNs) * 1e-6f
        val mainWithoutSubStagesMs = (mainTotalMs - keralaSceneryGl.lastCullMs - keralaSceneryGl.lastFoliageDrawMs - busMs).coerceAtLeast(0f)
        emaMainPassMs = emaMainPassMs * 0.88f + mainWithoutSubStagesMs * 0.12f
        GpuTimerQueryProfiler.traceEnd() // BBS_MainPass

        // 8 & 9. Split Quarter-Res Bloom/SSAO + Final Tonemap/FXAA Composite Passes
        GpuTimerQueryProfiler.traceBegin("BBS_PostFx")
        val pfxStartNs = System.nanoTime()
        if (usingHdrFbo) {
            gpuProfiler.beginPassTimer(GpuTimerQueryProfiler.PASS_BLOOM_SSAO)
            keralaPostFx.executeBloomAndSsao(
                nearZ = nearZ,
                farZ = farZ,
                effectiveSsaoTaps = effSsaoTaps,
                effectiveBloom = effBloom,
                overdrawDebug = overdrawDebug
            )
            gpuProfiler.endPassTimer(GpuTimerQueryProfiler.PASS_BLOOM_SSAO)

            gpuProfiler.beginPassTimer(GpuTimerQueryProfiler.PASS_TONEMAP_COMPOSITE)
            keralaPostFx.executeTonemapCompositeToScreen(
                viewportW = viewportW,
                viewportH = viewportH,
                quality = quality,
                overcastBlend = cloudCover,
                overdrawDebug = overdrawDebug
            )
            gpuProfiler.endPassTimer(GpuTimerQueryProfiler.PASS_TONEMAP_COMPOSITE)

            frameDrawCalls += keralaPostFx.lastPostFxDrawCalls
            frameTriangles += keralaPostFx.lastPostFxTriangles
        }
        if (syncGpuStage) GLES30.glFinish()
        val pfxMs = (System.nanoTime() - pfxStartNs) * 1e-6f
        emaPostFxMs = emaPostFxMs * 0.88f + pfxMs * 0.12f
        GpuTimerQueryProfiler.traceEnd() // BBS_PostFx

        gpuProfiler.endFrameGpuTimer()

        val nowNanos = System.nanoTime()
        gpuProfiler.reportAdpfFrameDuration(nowNanos - frameStartNanos)
        val glCpuTotalMs = (nowNanos - frameStartNanos) * 1e-6f
        val swapWaitMs = (lastFrameDtMs - glCpuTotalMs).coerceAtLeast(0f)
        emaGlCpuTotalMs = emaGlCpuTotalMs * 0.88f + glCpuTotalMs * 0.12f
        emaSwapVsyncWaitMs = emaSwapVsyncWaitMs * 0.88f + swapWaitMs * 0.12f

        // 10. Publish full-frame CPU + 10-pass GPU + Swap + UI + 5-min Clock/Thermal/GC telemetry at ~4 Hz
        if (lastTelemetryPublishNanos == 0L || nowNanos - lastTelemetryPublishNanos >= 250_000_000L) {
            lastTelemetryPublishNanos = nowNanos
            val fpsVal = if (smoothedFrameMs > 0.1f) (1000.0f / smoothedFrameMs).coerceIn(0f, 240f) else 60f
            val gpuMs = gpuProfiler.emaGpuFrameMs
            val gpuSupported = gpuProfiler.isSupported
            RenderPerformanceTelemetry.publish(
                RenderDebugSnapshot(
                    fps = fpsVal,
                    frameMs = smoothedFrameMs,
                    drawCalls = frameDrawCalls,
                    triangles = frameTriangles.toLong(),
                    loadedChunks = keralaSceneryGl.loadedChunkCount,
                    visibleChunks = keralaSceneryGl.visibleChunkCount,
                    roadChunksInRange = keralaSceneryGl.roadChunksInRangeCount,
                    qualityLabel = quality.label,
                    renderScale = effRenderScale,
                    autoQualityStep = adaptiveQuality.autoStep,
                    overdrawDebug = overdrawDebug,
                    showScaleDebug = lockNativeScale,
                    lodDebugEnabled = lodDebugEnabled,
                    opaqueSolidTreeDebug = solidTreeDebug,
                    blankRoadsideDebug = blankRoadsideDebug,
                    blankSegmentCount = blankDebugSegCount,
                    glCpuTotalMs = emaGlCpuTotalMs,
                    swapVsyncWaitMs = emaSwapVsyncWaitMs,
                    gpuTotalMs = gpuMs,
                    gpuQuerySupported = gpuSupported,
                    gpuShadowMs = gpuProfiler.passGpuMs(GpuTimerQueryProfiler.PASS_SHADOW),
                    gpuTerrainMs = gpuProfiler.passGpuMs(GpuTimerQueryProfiler.PASS_TERRAIN),
                    gpuRoadMs = gpuProfiler.passGpuMs(GpuTimerQueryProfiler.PASS_ROAD),
                    gpuOpaqueSceneryMs = gpuProfiler.passGpuMs(GpuTimerQueryProfiler.PASS_OPAQUE_SCENERY),
                    gpuBusTrafficMs = gpuProfiler.passGpuMs(GpuTimerQueryProfiler.PASS_BUS_TRAFFIC),
                    gpuSkyMs = gpuProfiler.passGpuMs(GpuTimerQueryProfiler.PASS_SKY),
                    gpuFoliageNearMs = gpuProfiler.passGpuMs(GpuTimerQueryProfiler.PASS_FOLIAGE_NEAR),
                    gpuFoliageBillboardMs = gpuProfiler.passGpuMs(GpuTimerQueryProfiler.PASS_FOLIAGE_BILLBOARD),
                    gpuBloomSsaoMs = gpuProfiler.passGpuMs(GpuTimerQueryProfiler.PASS_BLOOM_SSAO),
                    gpuTonemapCompositeMs = gpuProfiler.passGpuMs(GpuTimerQueryProfiler.PASS_TONEMAP_COMPOSITE),
                    stageChunkUpdateMs = emaChunkUpdateMs,
                    stageCullMs = emaCullMs,
                    stageUploadMs = emaUploadMs,
                    stageShadowMs = emaShadowMs,
                    stageMainPassMs = emaMainPassMs,
                    stageFoliageMs = emaFoliageMs,
                    stageBusMs = emaBusMs,
                    stageTrafficMs = emaTrafficMs,
                    stagePostFxMs = emaPostFxMs,
                    cpuPhysicsMs = RenderPerformanceTelemetry.emaPhysicsMs,
                    cpuTrafficAiMs = RenderPerformanceTelemetry.emaTrafficAiMs,
                    cpuComposeHudMs = RenderPerformanceTelemetry.emaComposeHudMs,
                    cpuMinimapMs = RenderPerformanceTelemetry.emaMinimapMs,
                    hudRecomposeHz = RenderPerformanceTelemetry.hudRecomposeHz,
                    cpuClockMhz = gpuProfiler.cpuClockMhz,
                    gpuClockMhz = gpuProfiler.gpuClockMhz,
                    gpuGovernor = gpuProfiler.gpuGovernor,
                    gpuClockMinMhz = gpuProfiler.gpuClockMinMhz,
                    gpuClockMaxMhz = gpuProfiler.gpuClockMaxMhz,
                    thermalTempC = gpuProfiler.thermalTempC,
                    tempMaxC = gpuProfiler.tempMaxC,
                    gcPauseCount = gpuProfiler.gcPauseCountDelta,
                    etc2CompressedArrays = SceneryCompressedTexHelper.compressedArrayCount,
                    etc2TotalTextureArrays = SceneryCompressedTexHelper.totalArrayCount,
                    roadDraws = frameRoadDraws,
                    landmarkDraws = frameLandmarkDraws,
                    sceneryStaticDraws = keralaSceneryGl.lastStaticDraws,
                    sceneryInstancedDraws = keralaSceneryGl.lastInstancedDraws,
                    treeDraws = keralaSceneryGl.lastTreeDraws,
                    understoryDraws = keralaSceneryGl.lastUnderstoryDraws,
                    farWallDraws = keralaSceneryGl.lastFarWallDraws,
                    buildingDraws = keralaSceneryGl.lastBuildingDraws,
                    propDraws = keralaSceneryGl.lastPropDraws,
                    scenerySignDraws = keralaSceneryGl.lastSignDraws,
                    visibleSceneryInstances = keralaSceneryGl.lastVisibleInstances,
                    busDraws = frameBusAndTrafficDraws,
                    signboardDraws = frameSignboardDraws,
                    postFxDraws = keralaPostFx.lastPostFxDrawCalls,
                    loadedTreesInChunks = keralaSceneryGl.loadedTreeInstancesInChunks,
                    postCullTrees = keralaSceneryGl.postCullTreeInstances,
                    lod0TreesDrawn = keralaSceneryGl.lod0TreesDrawn,
                    lod1TreesDrawn = keralaSceneryGl.lod1TreesDrawn,
                    lod2TreesDrawn = keralaSceneryGl.lod2TreesDrawn,
                    lod3ImpostorsDrawn = keralaSceneryGl.lod3ImpostorsDrawn,
                    treeVertsSubmitted = keralaSceneryGl.treeVertsSubmitted,
                    lastTreeGlError = keralaSceneryGl.lastTreeGlError,
                    zeroTreesAnomaly = keralaSceneryGl.zeroTreesAnomaly,
                    treeAtlasSummary = KeralaTreeAtlasBaker.atlasDiagnosticsSummary,
                    treeSelfTestSummary = TreeRenderSelfTest.lastSelfTestSummary,
                    oldGDriveDraws = 0,
                    oldBuildingsDraws = 0,
                    oldTreesDraws = 0,
                    oldLawnsDraws = 0,
                    oldPropsDraws = 0
                )
            )
        }
        if (lastPerfLogNanos == 0L) {
            lastPerfLogNanos = nowNanos
        } else if (nowNanos - lastPerfLogNanos >= 2_000_000_000L) {
            val avgMs = if (perfLogFrameCount > 0) perfLogFrameMsSum / perfLogFrameCount else smoothedFrameMs.toDouble()
            val avgFps = if (avgMs > 0.1) 1000.0 / avgMs else 60.0
            val baseLog = formatKeralaPerfLog(
                qualityLabel = quality.label,
                autoStep = adaptiveQuality.autoStep,
                renderScalePct = effRenderScale * 100f,
                sceneW = keralaPostFx.activeSceneW,
                sceneH = keralaPostFx.activeSceneH,
                avgFps = avgFps,
                avgMs = avgMs,
                gpuFrameMs = gpuProfiler.emaGpuFrameMs,
                gpuQueryMode = if (gpuProfiler.isSupported) "EXT" else "SWP",
                glCpuTotalMs = emaGlCpuTotalMs,
                swapVsyncWaitMs = emaSwapVsyncWaitMs,
                drawCalls = frameDrawCalls,
                triangles = frameTriangles,
                visibleChunks = keralaSceneryGl.visibleChunkCount,
                loadedChunks = keralaSceneryGl.loadedChunkCount,
                chunkUpdateMs = emaChunkUpdateMs,
                cullMs = emaCullMs,
                uploadMs = emaUploadMs,
                shadowMs = emaShadowMs,
                mainPassMs = emaMainPassMs,
                foliageMs = emaFoliageMs,
                busMs = emaBusMs,
                trafficMs = emaTrafficMs,
                postFxMs = emaPostFxMs,
                physicsMs = RenderPerformanceTelemetry.emaPhysicsMs,
                trafficAiMs = RenderPerformanceTelemetry.emaTrafficAiMs,
                composeHudMs = RenderPerformanceTelemetry.emaComposeHudMs,
                minimapMs = RenderPerformanceTelemetry.emaMinimapMs,
                hudRecomposeHz = RenderPerformanceTelemetry.hudRecomposeHz,
                cpuClockMhz = gpuProfiler.cpuClockMhz,
                thermalTempC = gpuProfiler.thermalTempC,
                gcPauseCountDelta = gpuProfiler.gcPauseCountDelta,
                ringUploadKb = keralaSceneryGl.lastRingUploadBytes / 1024.0,
                buildingDraws = keralaSceneryGl.lastBuildingDraws,
                propDraws = keralaSceneryGl.lastPropDraws,
                scenerySignDraws = keralaSceneryGl.lastSignDraws,
                treeDraws = keralaSceneryGl.lastTreeDraws
            )
            val passLog = String.format(
                Locale.US,
                " | %s | gpuPasses(ms): shd=%.2f ter=%.2f rd=%.2f opq=%.2f bt=%.2f sky=%.2f fn=%.2f bb=%.2f blm=%.2f tnm=%.2f | etc2=%d/%d(%dKB)",
                gpuProfiler.formatThermalClockLogLine(),
                gpuProfiler.passGpuMs(GpuTimerQueryProfiler.PASS_SHADOW),
                gpuProfiler.passGpuMs(GpuTimerQueryProfiler.PASS_TERRAIN),
                gpuProfiler.passGpuMs(GpuTimerQueryProfiler.PASS_ROAD),
                gpuProfiler.passGpuMs(GpuTimerQueryProfiler.PASS_OPAQUE_SCENERY),
                gpuProfiler.passGpuMs(GpuTimerQueryProfiler.PASS_BUS_TRAFFIC),
                gpuProfiler.passGpuMs(GpuTimerQueryProfiler.PASS_SKY),
                gpuProfiler.passGpuMs(GpuTimerQueryProfiler.PASS_FOLIAGE_NEAR),
                gpuProfiler.passGpuMs(GpuTimerQueryProfiler.PASS_FOLIAGE_BILLBOARD),
                gpuProfiler.passGpuMs(GpuTimerQueryProfiler.PASS_BLOOM_SSAO),
                gpuProfiler.passGpuMs(GpuTimerQueryProfiler.PASS_TONEMAP_COMPOSITE),
                SceneryCompressedTexHelper.compressedArrayCount,
                SceneryCompressedTexHelper.totalArrayCount,
                SceneryCompressedTexHelper.estimatedVramSavedKb
            )
            Log.i("KeralaPerf", baseLog + passLog)
            lastPerfLogNanos = nowNanos
            perfLogFrameCount = 0
            perfLogFrameMsSum = 0.0
        }

        if (!notifiedGpuReady && roadVertexCount > 0 && landmarkVertexCount > 0 && state.roads.isNotEmpty() && keralaSceneryGl.isInitialSceneryReady) {
            notifiedGpuReady = true
            val shHits = GlShaderProgramCache.cacheHits.get()
            val shMisses = GlShaderProgramCache.cacheMisses.get()
            StartupProfiler.markFirstPlayableFrame(
                "roads=${state.roads.size} roadVerts=$roadVertexCount chunks=${keralaSceneryGl.loadedChunkCount} shaderCacheHits=$shHits/${shHits + shMisses}"
            )
            onWorldGpuReady?.invoke()
        }
        GpuTimerQueryProfiler.traceEnd() // BBS_FrameTotal
    }

    private fun drawSkyAndGroundHorizon(horizonY: Float, screenH: Float, overcastBlend: Float = 0f) {
        GLES30.glDisable(GLES30.GL_DEPTH_TEST)
        GLES30.glDepthMask(false)
        GLES30.glDisable(GLES30.GL_BLEND)

        GLES30.glUseProgram(skyProg)
        // Convert top-down Compose horizonY (0 = top, screenH = bottom) to bottom-up OpenGL vUvY (0 = bottom, 1 = top)
        val horizonFrac = (1.0f - (horizonY / screenH.coerceAtLeast(1f))).coerceIn(0.05f, 0.98f)
        GLES30.glUniform1f(uSkyHorizonFracLoc, horizonFrac)
        if (uSkyOvercastLoc >= 0) {
            GLES30.glUniform1f(uSkyOvercastLoc, overcastBlend)
        }

        GLES30.glBindBuffer(GLES30.GL_ARRAY_BUFFER, skyVbo)
        GLES30.glEnableVertexAttribArray(0)
        GLES30.glVertexAttribPointer(0, 2, GLES30.GL_FLOAT, false, 8, 0)
        GLES30.glDrawArrays(GLES30.GL_TRIANGLE_STRIP, 0, 4)
        GLES30.glDisableVertexAttribArray(0)
        GLES30.glBindBuffer(GLES30.GL_ARRAY_BUFFER, 0)
    }

    private fun drawStaticColorVbo(
        vbo: Int,
        vertexCount: Int,
        camEye: Vec3,
        right: Vec3,
        up: Vec3,
        fwd: Vec3,
        projScaleX: Float,
        projScaleY: Float,
        depthA: Float,
        depthB: Float
    ) {
        GLES30.glUseProgram(worldColorProg)
        setCameraUniforms(worldColorCamLocs, camEye, right, up, fwd, projScaleX, projScaleY, depthA, depthB)

        val stride = 8 * 4 // 8 floats: x, y, z, r, g, b, a, bias
        GLES30.glBindBuffer(GLES30.GL_ARRAY_BUFFER, vbo)
        GLES30.glEnableVertexAttribArray(0)
        GLES30.glVertexAttribPointer(0, 3, GLES30.GL_FLOAT, false, stride, 0)
        GLES30.glEnableVertexAttribArray(1)
        GLES30.glVertexAttribPointer(1, 4, GLES30.GL_FLOAT, false, stride, 3 * 4)
        GLES30.glEnableVertexAttribArray(2)
        GLES30.glVertexAttribPointer(2, 1, GLES30.GL_FLOAT, false, stride, 7 * 4)

        GLES30.glDrawArrays(GLES30.GL_TRIANGLES, 0, vertexCount)
        frameDrawCalls++
        frameTriangles += vertexCount / 3

        GLES30.glDisableVertexAttribArray(0)
        GLES30.glDisableVertexAttribArray(1)
        GLES30.glDisableVertexAttribArray(2)
        GLES30.glBindBuffer(GLES30.GL_ARRAY_BUFFER, 0)
    }

    /**
     * Lazily analyzes roadside coverage and builds a static GLES 3.0 VBO of bright red
     * 3D edge strips and vertical marker beacons for any detected blank segments.
     */
    private fun ensureBlankRoadsideDebugVbo(roads: List<ThrissurOsmRoad>) {
        if (blankDebugBuilt) return
        blankDebugBuilt = true
        val bundle = KeralaWorldSceneryProvider.buildContent(roads)
        val report = KeralaRoadsideCoverageAnalyser.getOrAnalyzeCached(roads, bundle)
        blankDebugSegCount = report.totalBlankSegments
        if (report.segments.isEmpty()) {
            blankDebugVertCount = 0
            return
        }

        val floats = ArrayList<Float>(report.segments.size * 96)
        fun pushVert(x: Float, y: Float, z: Float, r: Float, g: Float, b: Float, a: Float) {
            floats.add(x); floats.add(y); floats.add(z)
            floats.add(r); floats.add(g); floats.add(b); floats.add(a)
            floats.add(0.002f)
        }
        fun pushQuad(
            ax: Float, ay: Float, az: Float,
            bx: Float, by: Float, bz: Float,
            cx: Float, cy: Float, cz: Float,
            dx: Float, dy: Float, dz: Float,
            r: Float, g: Float, b: Float, a: Float
        ) {
            pushVert(ax, ay, az, r, g, b, a)
            pushVert(bx, by, bz, r, g, b, a)
            pushVert(cx, cy, cz, r, g, b, a)
            pushVert(ax, ay, az, r, g, b, a)
            pushVert(cx, cy, cz, r, g, b, a)
            pushVert(dx, dy, dz, r, g, b, a)
        }

        for (seg in report.segments) {
            val pts = seg.worldPoints
            if (pts.isEmpty()) continue
            for (i in 0 until pts.size - 1) {
                val (ax, az) = pts[i]
                val (bx, bz) = pts[i + 1]
                val dx = bx - ax
                val dz = bz - az
                val len = hypot(dx, dz).coerceAtLeast(0.05f)
                val px = -dz / len * 0.45f
                val pz = dx / len * 0.45f
                val ay = KeralaGroundHeightSampler.sampleGroundY(ax, az) + 0.32f
                val by = KeralaGroundHeightSampler.sampleGroundY(bx, bz) + 0.32f
                // Bright red horizontal road-edge strip
                pushQuad(
                    ax - px, ay, az - pz,
                    ax + px, ay, az + pz,
                    bx + px, by, bz + pz,
                    bx - px, by, bz - pz,
                    1.0f, 0.08f, 0.08f, 0.92f
                )
                // Raised red vertical ribbon wall (1.4m high) so it's unmistakable from driver & chase cameras
                pushQuad(
                    ax, ay, az,
                    bx, by, bz,
                    bx, by + 1.4f, bz,
                    ax, ay + 1.4f, az,
                    1.0f, 0.14f, 0.12f, 0.72f
                )
            }
            // Start & end tall red marker posts (4.5m high)
            for (endPt in listOf(pts.first(), pts.last())) {
                val ex = endPt.first
                val ez = endPt.second
                val ey = KeralaGroundHeightSampler.sampleGroundY(ex, ez) + 0.2f
                pushQuad(
                    ex - 0.25f, ey, ez,
                    ex + 0.25f, ey, ez,
                    ex + 0.25f, ey + 4.5f, ez,
                    ex - 0.25f, ey + 4.5f, ez,
                    1.0f, 0.05f, 0.05f, 0.95f
                )
                pushQuad(
                    ex, ey, ez - 0.25f,
                    ex, ey, ez + 0.25f,
                    ex, ey + 4.5f, ez + 0.25f,
                    ex, ey + 4.5f, ez - 0.25f,
                    1.0f, 0.05f, 0.05f, 0.95f
                )
            }
        }

        if (floats.isEmpty()) {
            blankDebugVertCount = 0
            return
        }
        val arr = FloatArray(floats.size) { floats[it] }
        val buf = ByteBuffer.allocateDirect(arr.size * 4)
            .order(ByteOrder.nativeOrder())
            .asFloatBuffer()
        buf.put(arr)
        buf.position(0)

        val ids = IntArray(1)
        GLES30.glGenBuffers(1, ids, 0)
        blankDebugVbo = ids[0]
        GLES30.glBindBuffer(GLES30.GL_ARRAY_BUFFER, blankDebugVbo)
        GLES30.glBufferData(GLES30.GL_ARRAY_BUFFER, arr.size * 4, buf, GLES30.GL_STATIC_DRAW)
        GLES30.glBindBuffer(GLES30.GL_ARRAY_BUFFER, 0)
        blankDebugVertCount = arr.size / 8
    }

    /**
     * Dev-only RoadReservation 3D zone overlay (Step 11):
     * - Cyan ribbon along carriageway kerb edge (halfWidthM)
     * - Emerald ribbon along tiled platform outer boundary (halfWidthM + 2.91m)
     * - Amber ribbon along allowed frontage line (halfWidthM + 3.25m)
     * - Bright red beacons for any recorded PlacementGuard rejection/violation sample
     */
    private fun ensureRoadReservationDebugVbo(roads: List<ThrissurOsmRoad>) {
        if (reservationDebugBuilt) return
        reservationDebugBuilt = true
        val floats = ArrayList<Float>(roads.size * 512)
        fun pushVert(x: Float, y: Float, z: Float, r: Float, g: Float, b: Float, a: Float) {
            floats.add(x); floats.add(y); floats.add(z)
            floats.add(r); floats.add(g); floats.add(b); floats.add(a)
            floats.add(0.003f)
        }
        fun pushQuad(
            ax: Float, ay: Float, az: Float,
            bx: Float, by: Float, bz: Float,
            cx: Float, cy: Float, cz: Float,
            dx: Float, dy: Float, dz: Float,
            r: Float, g: Float, b: Float, a: Float
        ) {
            pushVert(ax, ay, az, r, g, b, a)
            pushVert(bx, by, bz, r, g, b, a)
            pushVert(cx, cy, cz, r, g, b, a)
            pushVert(ax, ay, az, r, g, b, a)
            pushVert(cx, cy, cz, r, g, b, a)
            pushVert(dx, dy, dz, r, g, b, a)
        }

        for (road in roads) {
            if (road.id.endsWith("_TUBE") || road.frames.size < 2) continue
            for (i in 0 until road.frames.size - 1) {
                val f0 = road.frames[i]
                val f1 = road.frames[i + 1]
                val y0 = f0.pos.y + 0.22f
                val y1 = f1.pos.y + 0.22f
                for (side in intArrayOf(-1, 1)) {
                    val nx0 = f0.right.x * side
                    val nz0 = f0.right.z * side
                    val nx1 = f1.right.x * side
                    val nz1 = f1.right.z * side
                    // 1. Platform zone ribbon (emerald green)
                    val pIn0 = f0.halfWidthM
                    val pOut0 = f0.halfWidthM + com.bharatbussim.game.model.RoadReservation.URBAN_PLATFORM_TOTAL_WIDTH_M
                    val pIn1 = f1.halfWidthM
                    val pOut1 = f1.halfWidthM + com.bharatbussim.game.model.RoadReservation.URBAN_PLATFORM_TOTAL_WIDTH_M
                    pushQuad(
                        f0.pos.x + nx0 * pIn0, y0, f0.pos.z + nz0 * pIn0,
                        f0.pos.x + nx0 * pOut0, y0, f0.pos.z + nz0 * pOut0,
                        f1.pos.x + nx1 * pOut1, y1, f1.pos.z + nz1 * pOut1,
                        f1.pos.x + nx1 * pIn1, y1, f1.pos.z + nz1 * pIn1,
                        0.08f, 0.85f, 0.42f, 0.32f
                    )
                    // 2. Allowed Frontage Line strip (amber gold)
                    val fIn0 = pOut0
                    val fOut0 = pOut0 + com.bharatbussim.game.model.RoadReservation.URBAN_BUFFER_WIDTH_M
                    val fIn1 = pOut1
                    val fOut1 = pOut1 + com.bharatbussim.game.model.RoadReservation.URBAN_BUFFER_WIDTH_M
                    pushQuad(
                        f0.pos.x + nx0 * fIn0, y0 + 0.02f, f0.pos.z + nz0 * fIn0,
                        f0.pos.x + nx0 * fOut0, y0 + 0.02f, f0.pos.z + nz0 * fOut0,
                        f1.pos.x + nx1 * fOut1, y1 + 0.02f, f1.pos.z + nz1 * fOut1,
                        f1.pos.x + nx1 * fIn1, y1 + 0.02f, f1.pos.z + nz1 * fIn1,
                        0.98f, 0.74f, 0.12f, 0.48f
                    )
                }
            }
        }

        // Highlight any rejected/violating candidate locations in bright red
        val samples = com.bharatbussim.game.scenery.PlacementGuard.getAuditSamples()
        for (s in samples) {
            if (s.action == "REJECTED") {
                val vy = KeralaGroundHeightSampler.sampleGroundY(s.x, s.z) + 0.25f
                pushQuad(
                    s.x - 0.35f, vy, s.z,
                    s.x + 0.35f, vy, s.z,
                    s.x + 0.35f, vy + 4.0f, s.z,
                    s.x - 0.35f, vy + 4.0f, s.z,
                    1.0f, 0.05f, 0.05f, 0.92f
                )
            }
        }

        if (floats.isEmpty()) {
            reservationDebugVertCount = 0
            return
        }
        val arr = FloatArray(floats.size)
        for (i in 0 until floats.size) arr[i] = floats[i]
        val buf = ByteBuffer.allocateDirect(arr.size * 4)
            .order(ByteOrder.nativeOrder())
            .asFloatBuffer()
        buf.put(arr)
        buf.position(0)
        val ids = IntArray(1)
        GLES30.glGenBuffers(1, ids, 0)
        reservationDebugVbo = ids[0]
        GLES30.glBindBuffer(GLES30.GL_ARRAY_BUFFER, reservationDebugVbo)
        GLES30.glBufferData(GLES30.GL_ARRAY_BUFFER, arr.size * 4, buf, GLES30.GL_STATIC_DRAW)
        GLES30.glBindBuffer(GLES30.GL_ARRAY_BUFFER, 0)
        reservationDebugVertCount = arr.size / 8
    }

    private fun drawSpatialColorVbo(
        vbo: Int,
        chunks: List<SpatialDrawChunk>,
        maxDrawDist: Float,
        camEye: Vec3,
        right: Vec3,
        up: Vec3,
        fwd: Vec3,
        projScaleX: Float,
        projScaleY: Float,
        depthA: Float,
        depthB: Float
    ) {
        GLES30.glUseProgram(worldColorProg)
        setCameraUniforms(worldColorCamLocs, camEye, right, up, fwd, projScaleX, projScaleY, depthA, depthB)

        val stride = 8 * 4
        GLES30.glBindBuffer(GLES30.GL_ARRAY_BUFFER, vbo)
        GLES30.glEnableVertexAttribArray(0)
        GLES30.glVertexAttribPointer(0, 3, GLES30.GL_FLOAT, false, stride, 0)
        GLES30.glEnableVertexAttribArray(1)
        GLES30.glVertexAttribPointer(1, 4, GLES30.GL_FLOAT, false, stride, 3 * 4)
        GLES30.glEnableVertexAttribArray(2)
        GLES30.glVertexAttribPointer(2, 1, GLES30.GL_FLOAT, false, stride, 7 * 4)

        val ex = camEye.x
        val ez = camEye.z
        val fx = fwd.x
        val fz = fwd.z
        val rx = right.x
        val rz = right.z

        for (i in 0 until chunks.size) {
            val c = chunks[i]
            val dx = c.centerX - ex
            val dz = c.centerZ - ez
            val limit = maxDrawDist + c.radius
            if (dx * dx + dz * dz > limit * limit) continue
            // Camera forward plane + wide horizontal frustum cone culling
            val camZ = dx * fx + dz * fz
            if (camZ < -(c.radius + 25f)) continue
            val camX = abs(dx * rx + dz * rz)
            if (camZ > 0f && camX > camZ * 1.45f + c.radius + 35f) continue
            GLES30.glDrawArrays(GLES30.GL_TRIANGLES, c.firstVertex, c.vertexCount)
            frameDrawCalls++
            frameLandmarkDraws++
            frameTriangles += c.vertexCount / 3
        }

        GLES30.glDisableVertexAttribArray(0)
        GLES30.glDisableVertexAttribArray(1)
        GLES30.glDisableVertexAttribArray(2)
        GLES30.glBindBuffer(GLES30.GL_ARRAY_BUFFER, 0)
    }

    private fun drawRoadVboPbr(
        vbo: Int,
        chunks: List<SpatialDrawChunk>,
        maxDrawDist: Float,
        camEye: Vec3,
        right: Vec3,
        up: Vec3,
        fwd: Vec3,
        projScaleX: Float,
        projScaleY: Float,
        depthA: Float,
        depthB: Float,
        quality: GraphicsQualityPreset,
        overcastBlend: Float
    ) {
        val usedPbr = keralaEnvGl.bindRoadPbrProgram(
            camEye = camEye,
            right = right,
            up = up,
            fwd = fwd,
            projScaleX = projScaleX,
            projScaleY = projScaleY,
            depthA = depthA,
            depthB = depthB,
            quality = quality,
            postFx = keralaPostFx,
            overcastBlend = overcastBlend
        )
        if (!usedPbr) {
            return
        }

        // 12-float PBR Road Vertex Layout (48 bytes):
        //  loc 0: vec3 aPos (0)
        //  loc 1: vec3 aNormal (12)
        //  loc 2: vec2 aRoadUv (24)
        //  loc 3: vec3 aColor (32)
        //  loc 4: float aMatBias (44)
        val stride = KeralaRoadMeshBuilder.FLOATS_PER_VERTEX * 4
        GLES30.glBindBuffer(GLES30.GL_ARRAY_BUFFER, vbo)
        GLES30.glEnableVertexAttribArray(0)
        GLES30.glVertexAttribPointer(0, 3, GLES30.GL_FLOAT, false, stride, 0)
        GLES30.glEnableVertexAttribArray(1)
        GLES30.glVertexAttribPointer(1, 3, GLES30.GL_FLOAT, false, stride, 3 * 4)
        GLES30.glEnableVertexAttribArray(2)
        GLES30.glVertexAttribPointer(2, 2, GLES30.GL_FLOAT, false, stride, 6 * 4)
        GLES30.glEnableVertexAttribArray(3)
        GLES30.glVertexAttribPointer(3, 3, GLES30.GL_FLOAT, false, stride, 8 * 4)
        GLES30.glEnableVertexAttribArray(4)
        GLES30.glVertexAttribPointer(4, 1, GLES30.GL_FLOAT, false, stride, 11 * 4)

        val ex = camEye.x
        val ez = camEye.z
        val fx = fwd.x
        val fz = fwd.z
        val rx = right.x
        val rz = right.z

        for (i in 0 until chunks.size) {
            val c = chunks[i]
            val dx = c.centerX - ex
            val dz = c.centerZ - ez
            val limit = maxDrawDist + c.radius
            if (dx * dx + dz * dz > limit * limit) continue
            val camZ = dx * fx + dz * fz
            if (camZ < -(c.radius + 25f)) continue
            val camX = abs(dx * rx + dz * rz)
            if (camZ > 0f && camX > camZ * 1.45f + c.radius + 35f) continue
            GLES30.glDrawArrays(GLES30.GL_TRIANGLES, c.firstVertex, c.vertexCount)
            frameDrawCalls++
            frameRoadDraws++
            frameTriangles += c.vertexCount / 3
        }

        GLES30.glDisableVertexAttribArray(0)
        GLES30.glDisableVertexAttribArray(1)
        GLES30.glDisableVertexAttribArray(2)
        GLES30.glDisableVertexAttribArray(3)
        GLES30.glDisableVertexAttribArray(4)
        GLES30.glBindBuffer(GLES30.GL_ARRAY_BUFFER, 0)
        keralaEnvGl.unbindRoadPbrTextures()
    }

    private val dynamicSignalFaces = ArrayList<QuadFace3D>(16)
    private val dynamicSignalFloats = FloatArray(16 * 6 * 8)
    private val dynamicSignalBuf: FloatBuffer = ByteBuffer
        .allocateDirect(dynamicSignalFloats.size * 4)
        .order(ByteOrder.nativeOrder())
        .asFloatBuffer()

    private fun drawDynamicTrafficSignalFaces(
        phase: TrafficSignalAspect,
        camEye: Vec3,
        right: Vec3,
        up: Vec3,
        fwd: Vec3,
        projScaleX: Float,
        projScaleY: Float,
        depthA: Float,
        depthB: Float
    ) {
        if (hypot(camEye.x - 15.0f, camEye.z - (-63.0f)) > 200f) return
        dynamicSignalFaces.clear()
        collectManikandanalDynamicSignalFaces(phase, dynamicSignalFaces)
        if (dynamicSignalFaces.isEmpty()) return

        var fIdx = 0
        for (i in 0 until dynamicSignalFaces.size) {
            val q = dynamicSignalFaces[i]
            if (fIdx + 48 > dynamicSignalFloats.size) break
            fIdx = appendQuadFaceToFloatArray(q, dynamicSignalFloats, fIdx, q.biasDist * 0.008f)
        }
        val vertCount = fIdx / 8
        if (vertCount <= 0) return

        dynamicSignalBuf.clear()
        dynamicSignalBuf.put(dynamicSignalFloats, 0, fIdx)
        dynamicSignalBuf.position(0)

        val dynVbo = uploadOrphanedDynamicColorVbo(dynamicSignalBuf, fIdx * 4)

        drawStaticColorVbo(
            vbo = dynVbo,
            vertexCount = vertCount,
            camEye = camEye,
            right = right,
            up = up,
            fwd = fwd,
            projScaleX = projScaleX,
            projScaleY = projScaleY,
            depthA = depthA,
            depthB = depthB
        )
    }

    private val dynamicBarrierFaces = ArrayList<QuadFace3D>(512)
    private val dynamicBarrierFloats = FloatArray(2048 * 6 * 8)
    private val dynamicBarrierBuf: FloatBuffer = ByteBuffer
        .allocateDirect(dynamicBarrierFloats.size * 4)
        .order(ByteOrder.nativeOrder())
        .asFloatBuffer()

    private fun drawDynamicSakthanBarrierFaces(
        entryOpenFrac: Float,
        exitOpenFrac: Float,
        camEye: Vec3,
        right: Vec3,
        up: Vec3,
        fwd: Vec3,
        projScaleX: Float,
        projScaleY: Float,
        depthA: Float,
        depthB: Float
    ) {
        if (hypot(camEye.x - 16f, camEye.z - (-174f)) > 260f) return
        dynamicBarrierFaces.clear()
        collectSakthanDynamicBarrierFaces(entryOpenFrac, exitOpenFrac, dynamicBarrierFaces)
        if (dynamicBarrierFaces.isEmpty()) return

        var fIdx = 0
        for (i in 0 until dynamicBarrierFaces.size) {
            val q = dynamicBarrierFaces[i]
            if (fIdx + 48 > dynamicBarrierFloats.size) break
            fIdx = appendQuadFaceToFloatArray(q, dynamicBarrierFloats, fIdx, q.biasDist * 0.008f)
        }
        val vertCount = fIdx / 8
        if (vertCount <= 0) return

        dynamicBarrierBuf.clear()
        dynamicBarrierBuf.put(dynamicBarrierFloats, 0, fIdx)
        dynamicBarrierBuf.position(0)

        val dynVbo = uploadOrphanedDynamicColorVbo(dynamicBarrierBuf, fIdx * 4)

        drawStaticColorVbo(
            vbo = dynVbo,
            vertexCount = vertCount,
            camEye = camEye,
            right = right,
            up = up,
            fwd = fwd,
            projScaleX = projScaleX,
            projScaleY = projScaleY,
            depthA = depthA,
            depthB = depthB
        )
    }

    private fun drawDynamicVadakkeBarrierFaces(
        entryOpenFrac: Float,
        exitOpenFrac: Float,
        camEye: Vec3,
        right: Vec3,
        up: Vec3,
        fwd: Vec3,
        projScaleX: Float,
        projScaleY: Float,
        depthA: Float,
        depthB: Float
    ) {
        if (hypot(camEye.x - (-35.5f), camEye.z - 224f) > 260f) return
        dynamicBarrierFaces.clear()
        collectVadakkeDynamicBarrierFaces(entryOpenFrac, exitOpenFrac, dynamicBarrierFaces)
        if (dynamicBarrierFaces.isEmpty()) return

        var fIdx = 0
        for (i in 0 until dynamicBarrierFaces.size) {
            val q = dynamicBarrierFaces[i]
            if (fIdx + 48 > dynamicBarrierFloats.size) break
            fIdx = appendQuadFaceToFloatArray(q, dynamicBarrierFloats, fIdx, q.biasDist * 0.008f)
        }
        val vertCount = fIdx / 8
        if (vertCount <= 0) return

        dynamicBarrierBuf.clear()
        dynamicBarrierBuf.put(dynamicBarrierFloats, 0, fIdx)
        dynamicBarrierBuf.position(0)

        val dynVbo = uploadOrphanedDynamicColorVbo(dynamicBarrierBuf, fIdx * 4)

        drawStaticColorVbo(
            vbo = dynVbo,
            vertexCount = vertCount,
            camEye = camEye,
            right = right,
            up = up,
            fwd = fwd,
            projScaleX = projScaleX,
            projScaleY = projScaleY,
            depthA = depthA,
            depthB = depthB
        )
    }

    private fun drawDynamicStationBarrierFaces(
        entryOpenFrac: Float,
        exitOpenFrac: Float,
        camEye: Vec3,
        right: Vec3,
        up: Vec3,
        fwd: Vec3,
        projScaleX: Float,
        projScaleY: Float,
        depthA: Float,
        depthB: Float
    ) {
        if (hypot(camEye.x - (-92.0f), camEye.z - (-138.0f)) > 260f) return
        dynamicBarrierFaces.clear()
        collectStationDynamicBarrierFaces(entryOpenFrac, exitOpenFrac, dynamicBarrierFaces)
        if (dynamicBarrierFaces.isEmpty()) return

        var fIdx = 0
        for (i in 0 until dynamicBarrierFaces.size) {
            val q = dynamicBarrierFaces[i]
            if (fIdx + 48 > dynamicBarrierFloats.size) break
            fIdx = appendQuadFaceToFloatArray(q, dynamicBarrierFloats, fIdx, q.biasDist * 0.008f)
        }
        val vertCount = fIdx / 8
        if (vertCount <= 0) return

        dynamicBarrierBuf.clear()
        dynamicBarrierBuf.put(dynamicBarrierFloats, 0, fIdx)
        dynamicBarrierBuf.position(0)

        val dynVbo = uploadOrphanedDynamicColorVbo(dynamicBarrierBuf, fIdx * 4)

        drawStaticColorVbo(
            vbo = dynVbo,
            vertexCount = vertCount,
            camEye = camEye,
            right = right,
            up = up,
            fwd = fwd,
            projScaleX = projScaleX,
            projScaleY = projScaleY,
            depthA = depthA,
            depthB = depthB
        )
    }

    private fun drawDynamicShoranurTerminalBarrierFaces(
        entryOpenFrac: Float,
        exitOpenFrac: Float,
        camEye: Vec3,
        right: Vec3,
        up: Vec3,
        fwd: Vec3,
        projScaleX: Float,
        projScaleY: Float,
        depthA: Float,
        depthB: Float
    ) {
        if (hypot(camEye.x - 140.0f, camEye.z - 3075.0f) > 280f) return
        dynamicBarrierFaces.clear()
        collectShoranurTerminalDynamicBarrierFaces(entryOpenFrac, exitOpenFrac, dynamicBarrierFaces)
        if (dynamicBarrierFaces.isEmpty()) return

        var fIdx = 0
        for (i in 0 until dynamicBarrierFaces.size) {
            val q = dynamicBarrierFaces[i]
            if (fIdx + 48 > dynamicBarrierFloats.size) break
            fIdx = appendQuadFaceToFloatArray(q, dynamicBarrierFloats, fIdx, q.biasDist * 0.008f)
        }
        val vertCount = fIdx / 8
        if (vertCount <= 0) return

        dynamicBarrierBuf.clear()
        dynamicBarrierBuf.put(dynamicBarrierFloats, 0, fIdx)
        dynamicBarrierBuf.position(0)

        val dynVbo = uploadOrphanedDynamicColorVbo(dynamicBarrierBuf, fIdx * 4)

        drawStaticColorVbo(
            vbo = dynVbo,
            vertexCount = vertCount,
            camEye = camEye,
            right = right,
            up = up,
            fwd = fwd,
            projScaleX = projScaleX,
            projScaleY = projScaleY,
            depthA = depthA,
            depthB = depthB
        )
    }

    private fun drawDynamicShoranurStationBarrierFaces(
        entryOpenFrac: Float,
        exitOpenFrac: Float,
        camEye: Vec3,
        right: Vec3,
        up: Vec3,
        fwd: Vec3,
        projScaleX: Float,
        projScaleY: Float,
        depthA: Float,
        depthB: Float
    ) {
        if (hypot(camEye.x - 60.0f, camEye.z - 3238.0f) > 280f) return
        dynamicBarrierFaces.clear()
        collectShoranurStationDynamicBarrierFaces(entryOpenFrac, exitOpenFrac, dynamicBarrierFaces)
        if (dynamicBarrierFaces.isEmpty()) return

        var fIdx = 0
        for (i in 0 until dynamicBarrierFaces.size) {
            val q = dynamicBarrierFaces[i]
            if (fIdx + 48 > dynamicBarrierFloats.size) break
            fIdx = appendQuadFaceToFloatArray(q, dynamicBarrierFloats, fIdx, q.biasDist * 0.008f)
        }
        val vertCount = fIdx / 8
        if (vertCount <= 0) return

        dynamicBarrierBuf.clear()
        dynamicBarrierBuf.put(dynamicBarrierFloats, 0, fIdx)
        dynamicBarrierBuf.position(0)

        val dynVbo = uploadOrphanedDynamicColorVbo(dynamicBarrierBuf, fIdx * 4)

        drawStaticColorVbo(
            vbo = dynVbo,
            vertexCount = vertCount,
            camEye = camEye,
            right = right,
            up = up,
            fwd = fwd,
            projScaleX = projScaleX,
            projScaleY = projScaleY,
            depthA = depthA,
            depthB = depthB
        )
    }

    private fun drawDynamicZone3Faces(
        simTimeSec: Float,
        activeTollLaneIdx: Int,
        tollBarrierOpenFrac: Float,
        camEye: Vec3,
        right: Vec3,
        up: Vec3,
        fwd: Vec3,
        projScaleX: Float,
        projScaleY: Float,
        depthA: Float,
        depthB: Float
    ) {
        if (camEye.z > -950f || camEye.x < 500f || camEye.x > 1600f) return
        dynamicBarrierFaces.clear()
        Zone3Nh544SouthRenderer.collectZone3DynamicFaces(
            simTimeSec = simTimeSec,
            activeTollLaneIdx = activeTollLaneIdx,
            tollBarrierOpenFrac = tollBarrierOpenFrac,
            camEye = camEye,
            outFaces = dynamicBarrierFaces,
            laneOpenFracs = null
        )
        if (dynamicBarrierFaces.isEmpty()) return

        var fIdx = 0
        for (i in 0 until dynamicBarrierFaces.size) {
            val q = dynamicBarrierFaces[i]
            if (fIdx + 48 > dynamicBarrierFloats.size) break
            fIdx = appendQuadFaceToFloatArray(q, dynamicBarrierFloats, fIdx, q.biasDist * 0.008f)
        }
        val vertCount = fIdx / 8
        if (vertCount <= 0) return

        dynamicBarrierBuf.clear()
        dynamicBarrierBuf.put(dynamicBarrierFloats, 0, fIdx)
        dynamicBarrierBuf.position(0)

        val dynVbo = uploadOrphanedDynamicColorVbo(dynamicBarrierBuf, fIdx * 4)

        drawStaticColorVbo(
            vbo = dynVbo,
            vertexCount = vertCount,
            camEye = camEye,
            right = right,
            up = up,
            fwd = fwd,
            projScaleX = projScaleX,
            projScaleY = projScaleY,
            depthA = depthA,
            depthB = depthB
        )
    }

    private fun drawDynamicZone4Faces(
        simTimeSec: Float,
        lcPhase: MuthuvaraLcPhase,
        lcBarrierClosedFrac: Float,
        camEye: Vec3,
        right: Vec3,
        up: Vec3,
        fwd: Vec3,
        projScaleX: Float,
        projScaleY: Float,
        depthA: Float,
        depthB: Float
    ) {
        if (hypot(camEye.x - Zone4KoleRailHeritageRenderer.MUTHUVARA_LC_X, camEye.z - Zone4KoleRailHeritageRenderer.MUTHUVARA_LC_Z) > 360f) return
        dynamicBarrierFaces.clear()
        Zone4KoleRailHeritageRenderer.collectZone4DynamicFaces(
            simTimeSec = simTimeSec,
            lcPhase = lcPhase,
            lcBarrierClosedFrac = lcBarrierClosedFrac,
            camEye = camEye,
            outFaces = dynamicBarrierFaces
        )
        if (dynamicBarrierFaces.isEmpty()) return

        var fIdx = 0
        for (i in 0 until dynamicBarrierFaces.size) {
            val q = dynamicBarrierFaces[i]
            if (fIdx + 48 > dynamicBarrierFloats.size) break
            fIdx = appendQuadFaceToFloatArray(q, dynamicBarrierFloats, fIdx, q.biasDist * 0.008f)
        }
        val vertCount = fIdx / 8
        if (vertCount <= 0) return

        dynamicBarrierBuf.clear()
        dynamicBarrierBuf.put(dynamicBarrierFloats, 0, fIdx)
        dynamicBarrierBuf.position(0)

        val dynVbo = uploadOrphanedDynamicColorVbo(dynamicBarrierBuf, fIdx * 4)

        drawStaticColorVbo(
            vbo = dynVbo,
            vertexCount = vertCount,
            camEye = camEye,
            right = right,
            up = up,
            fwd = fwd,
            projScaleX = projScaleX,
            projScaleY = projScaleY,
            depthA = depthA,
            depthB = depthB
        )
    }

    private fun drawDynamicZone5Faces(
        simTimeSec: Float,
        activeNattikaLaneIdx: Int,
        nattikaBarrierOpenFrac: Float,
        camEye: Vec3,
        right: Vec3,
        up: Vec3,
        fwd: Vec3,
        projScaleX: Float,
        projScaleY: Float,
        depthA: Float,
        depthB: Float
    ) {
        if (camEye.x > -900f) return
        dynamicBarrierFaces.clear()
        Zone5Nh66CoastalRenderer.collectZone5DynamicFaces(
            simTimeSec = simTimeSec,
            activeNattikaLaneIdx = activeNattikaLaneIdx,
            nattikaBarrierOpenFrac = nattikaBarrierOpenFrac,
            camEye = camEye,
            outFaces = dynamicBarrierFaces,
            laneOpenFracs = null
        )
        if (dynamicBarrierFaces.isEmpty()) return

        var fIdx = 0
        for (i in 0 until dynamicBarrierFaces.size) {
            val q = dynamicBarrierFaces[i]
            if (fIdx + 48 > dynamicBarrierFloats.size) break
            fIdx = appendQuadFaceToFloatArray(q, dynamicBarrierFloats, fIdx, q.biasDist * 0.008f)
        }
        val vertCount = fIdx / 8
        if (vertCount <= 0) return

        dynamicBarrierBuf.clear()
        dynamicBarrierBuf.put(dynamicBarrierFloats, 0, fIdx)
        dynamicBarrierBuf.position(0)

        val dynVbo = uploadOrphanedDynamicColorVbo(dynamicBarrierBuf, fIdx * 4)

        drawStaticColorVbo(
            vbo = dynVbo,
            vertexCount = vertCount,
            camEye = camEye,
            right = right,
            up = up,
            fwd = fwd,
            projScaleX = projScaleX,
            projScaleY = projScaleY,
            depthA = depthA,
            depthB = depthB
        )
    }

    private fun drawInstancedZone1GDriveAssets(
        camEye: Vec3,
        right: Vec3,
        up: Vec3,
        fwd: Vec3,
        projScaleX: Float,
        projScaleY: Float,
        depthA: Float,
        depthB: Float
    ) {
        // Zone 1: X in -280..260, Z in -280..265; Zone 2: X in 900..3960, Z in -220..1450; Zone 3: X in 800..2950, Z in -5600..-900
        val inZone1View = camEye.x in -680f..660f && camEye.z in -680f..660f
        val inZone2View = camEye.x in 600f..4400f && camEye.z in -600f..1850f
        val inZone3View = camEye.x in 450f..3250f && camEye.z in -5900f..-550f
        if (!inZone1View && !inZone2View && !inZone3View) return

        GLES30.glDisable(GLES30.GL_BLEND)
        GLES30.glUseProgram(instancedGDriveProg)
        setCameraUniforms(instancedCamLocs, camEye, right, up, fwd, projScaleX, projScaleY, depthA, depthB)

        GLES30.glActiveTexture(GLES30.GL_TEXTURE0)
        GLES30.glBindTexture(GLES30.GL_TEXTURE_2D_ARRAY, gdriveAtlasTexArrayId)
        GLES30.glUniform1i(uInstTexArrayLoc, 0)

        val vertStride = 9 * 4 // 9 floats: px, py, pz, nx, ny, nz, u, v, packedMat
        val instStride = 5 * 4 // 5 floats: cx, baseY, cz, yawRad, scale
        GLES30.glDisableVertexAttribArray(5)
        GLES30.glVertexAttrib1f(5, 0.0f)

        val ex = camEye.x
        val ez = camEye.z
        val fx = fwd.x
        val fz = fwd.z
        val rx = right.x
        val rz = right.z

        for (i in 0 until gpuGDriveModels.size) {
            val gm = gpuGDriveModels[i]
            if (gm.instanceCount <= 0 || gm.indexCount <= 0 || gm.chunks.isEmpty()) continue

            var boundMesh = false
            val chunks = gm.chunks
            val maxDist = gm.maxDrawDist
            for (cIdx in 0 until chunks.size) {
                val c = chunks[cIdx]
                val dx = c.centerX - ex
                val dz = c.centerZ - ez
                val lim = maxDist + c.radius
                if (dx * dx + dz * dz > lim * lim) continue
                val camZ = dx * fx + dz * fz
                if (camZ < -(c.radius + 20f)) continue
                val camX = abs(dx * rx + dz * rz)
                if (camZ > 0f && camX > camZ * 1.38f + c.radius + 26f) continue

                if (!boundMesh) {
                    boundMesh = true
                    GLES30.glBindBuffer(GLES30.GL_ARRAY_BUFFER, gm.vboId)
                    GLES30.glEnableVertexAttribArray(0)
                    GLES30.glVertexAttribPointer(0, 3, GLES30.GL_FLOAT, false, vertStride, 0)
                    GLES30.glVertexAttribDivisor(0, 0)

                    GLES30.glEnableVertexAttribArray(1)
                    GLES30.glVertexAttribPointer(1, 3, GLES30.GL_FLOAT, false, vertStride, 3 * 4)
                    GLES30.glVertexAttribDivisor(1, 0)

                    GLES30.glEnableVertexAttribArray(2)
                    GLES30.glVertexAttribPointer(2, 3, GLES30.GL_FLOAT, false, vertStride, 6 * 4)
                    GLES30.glVertexAttribDivisor(2, 0)

                    GLES30.glBindBuffer(GLES30.GL_ARRAY_BUFFER, gm.instanceVboId)
                    GLES30.glEnableVertexAttribArray(3)
                    GLES30.glVertexAttribDivisor(3, 1)
                    GLES30.glEnableVertexAttribArray(4)
                    GLES30.glVertexAttribDivisor(4, 1)
                    GLES30.glBindBuffer(GLES30.GL_ELEMENT_ARRAY_BUFFER, gm.iboId)
                }

                val byteOff = c.firstVertex * instStride
                GLES30.glVertexAttribPointer(3, 3, GLES30.GL_FLOAT, false, instStride, byteOff)
                GLES30.glVertexAttribPointer(4, 2, GLES30.GL_FLOAT, false, instStride, byteOff + 3 * 4)
                GLES30.glDrawElementsInstanced(
                    GLES30.GL_TRIANGLES,
                    gm.indexCount,
                    GLES30.GL_UNSIGNED_SHORT,
                    0,
                    c.vertexCount
                )
            }
        }

        GLES30.glVertexAttribDivisor(3, 0)
        GLES30.glVertexAttribDivisor(4, 0)
        GLES30.glDisableVertexAttribArray(0)
        GLES30.glDisableVertexAttribArray(1)
        GLES30.glDisableVertexAttribArray(2)
        GLES30.glDisableVertexAttribArray(3)
        GLES30.glDisableVertexAttribArray(4)
        GLES30.glBindBuffer(GLES30.GL_ELEMENT_ARRAY_BUFFER, 0)
        GLES30.glBindBuffer(GLES30.GL_ARRAY_BUFFER, 0)
        GLES30.glBindTexture(GLES30.GL_TEXTURE_2D_ARRAY, 0)
        GLES30.glEnable(GLES30.GL_BLEND)
    }

    private fun drawFuelStationAssets(
        camEye: Vec3,
        right: Vec3,
        up: Vec3,
        fwd: Vec3,
        projScaleX: Float,
        projScaleY: Float,
        depthA: Float,
        depthB: Float
    ) {
        GLES30.glDisable(GLES30.GL_BLEND)
        GLES30.glUseProgram(fuelStationProg)
        setCameraUniforms(fuelStationCamLocs, camEye, right, up, fwd, projScaleX, projScaleY, depthA, depthB)

        GLES30.glActiveTexture(GLES30.GL_TEXTURE0)
        GLES30.glBindTexture(GLES30.GL_TEXTURE_2D_ARRAY, fuelStationAtlasTexArrayId)
        GLES30.glUniform1i(uFuelBaseTexLoc, 0)

        GLES30.glActiveTexture(GLES30.GL_TEXTURE1)
        GLES30.glBindTexture(GLES30.GL_TEXTURE_2D_ARRAY, fuelStationWideSignArrayId)
        GLES30.glUniform1i(uFuelWideTexLoc, 1)

        GLES30.glActiveTexture(GLES30.GL_TEXTURE2)
        GLES30.glBindTexture(GLES30.GL_TEXTURE_2D_ARRAY, fuelStationTallSignArrayId)
        GLES30.glUniform1i(uFuelTallTexLoc, 2)
        GLES30.glActiveTexture(GLES30.GL_TEXTURE0)

        val vertStride = 9 * 4
        val instStride = 5 * 4

        GLES30.glDisableVertexAttribArray(5)
        GLES30.glVertexAttribDivisor(5, 0)
        GLES30.glVertexAttrib1f(5, 0.0f)

        val ex = camEye.x
        val ez = camEye.z
        val fx = fwd.x
        val fz = fwd.z
        val rx = right.x
        val rz = right.z

        for (i in 0 until gpuFuelStationModels.size) {
            val gm = gpuFuelStationModels[i]
            if (gm.instanceCount <= 0 || gm.indexCount <= 0 || gm.chunks.isEmpty()) continue

            var boundMesh = false
            val chunks = gm.chunks
            val maxDist = gm.maxDrawDist
            for (cIdx in 0 until chunks.size) {
                val c = chunks[cIdx]
                val dx = c.centerX - ex
                val dz = c.centerZ - ez
                val lim = maxDist + c.radius
                if (dx * dx + dz * dz > lim * lim) continue
                val camZ = dx * fx + dz * fz
                if (camZ < -(c.radius + 24f)) continue
                val camX = abs(dx * rx + dz * rz)
                if (camZ > 0f && camX > camZ * 1.42f + c.radius + 32f) continue

                if (!boundMesh) {
                    boundMesh = true
                    GLES30.glBindBuffer(GLES30.GL_ARRAY_BUFFER, gm.vboId)
                    GLES30.glEnableVertexAttribArray(0)
                    GLES30.glVertexAttribPointer(0, 3, GLES30.GL_FLOAT, false, vertStride, 0)
                    GLES30.glVertexAttribDivisor(0, 0)

                    GLES30.glEnableVertexAttribArray(1)
                    GLES30.glVertexAttribPointer(1, 3, GLES30.GL_FLOAT, false, vertStride, 3 * 4)
                    GLES30.glVertexAttribDivisor(1, 0)

                    GLES30.glEnableVertexAttribArray(2)
                    GLES30.glVertexAttribPointer(2, 3, GLES30.GL_FLOAT, false, vertStride, 6 * 4)
                    GLES30.glVertexAttribDivisor(2, 0)

                    GLES30.glBindBuffer(GLES30.GL_ARRAY_BUFFER, gm.instanceVboId)
                    GLES30.glEnableVertexAttribArray(3)
                    GLES30.glVertexAttribDivisor(3, 1)
                    GLES30.glEnableVertexAttribArray(4)
                    GLES30.glVertexAttribDivisor(4, 1)
                    GLES30.glBindBuffer(GLES30.GL_ELEMENT_ARRAY_BUFFER, gm.iboId)
                }

                val byteOff = c.firstVertex * instStride
                GLES30.glVertexAttribPointer(3, 3, GLES30.GL_FLOAT, false, instStride, byteOff)
                GLES30.glVertexAttribPointer(4, 2, GLES30.GL_FLOAT, false, instStride, byteOff + 3 * 4)
                GLES30.glDrawElementsInstanced(
                    GLES30.GL_TRIANGLES,
                    gm.indexCount,
                    GLES30.GL_UNSIGNED_SHORT,
                    0,
                    c.vertexCount
                )
                frameDrawCalls++
                frameLandmarkDraws++
                frameTriangles += (gm.indexCount / 3) * c.vertexCount
            }
        }

        GLES30.glVertexAttribDivisor(3, 0)
        GLES30.glVertexAttribDivisor(4, 0)
        GLES30.glDisableVertexAttribArray(0)
        GLES30.glDisableVertexAttribArray(1)
        GLES30.glDisableVertexAttribArray(2)
        GLES30.glDisableVertexAttribArray(3)
        GLES30.glDisableVertexAttribArray(4)
        GLES30.glBindBuffer(GLES30.GL_ELEMENT_ARRAY_BUFFER, 0)
        GLES30.glBindBuffer(GLES30.GL_ARRAY_BUFFER, 0)
        GLES30.glActiveTexture(GLES30.GL_TEXTURE2)
        GLES30.glBindTexture(GLES30.GL_TEXTURE_2D_ARRAY, 0)
        GLES30.glActiveTexture(GLES30.GL_TEXTURE1)
        GLES30.glBindTexture(GLES30.GL_TEXTURE_2D_ARRAY, 0)
        GLES30.glActiveTexture(GLES30.GL_TEXTURE0)
        GLES30.glBindTexture(GLES30.GL_TEXTURE_2D_ARRAY, 0)
        GLES30.glEnable(GLES30.GL_BLEND)

        // Overlay razor-sharp 1024x2048 upright glowing digital Fuel Price Signboard faces directly onto
        // BOTH front & back faces of every visible Entry and Exit Roadside Price Monolith!
        drawFuelPriceSignboardFaces(
            camEye = camEye,
            right = right,
            up = up,
            fwd = fwd,
            projScaleX = projScaleX,
            projScaleY = projScaleY,
            depthA = depthA,
            depthB = depthB
        )
    }

    private fun ensureFuelPriceSignboardTexture(): Int {
        if (fuelPriceSignTexId != 0) return fuelPriceSignTexId
        val bmp = Bitmap.createBitmap(
            FuelStationPremiumSignageBaker.TALL_TEX_W,
            FuelStationPremiumSignageBaker.TALL_TEX_H,
            Bitmap.Config.ARGB_8888
        )
        FuelStationPremiumSignageBaker.renderRoadsidePriceMonolith(bmp)

        val ids = IntArray(1)
        GLES30.glGenTextures(1, ids, 0)
        val tid = ids[0]
        if (tid != 0) {
            GLES30.glBindTexture(GLES30.GL_TEXTURE_2D, tid)
            GLES30.glTexParameteri(GLES30.GL_TEXTURE_2D, GLES30.GL_TEXTURE_MIN_FILTER, GLES30.GL_LINEAR_MIPMAP_LINEAR)
            GLES30.glTexParameteri(GLES30.GL_TEXTURE_2D, GLES30.GL_TEXTURE_MAG_FILTER, GLES30.GL_LINEAR)
            GLES30.glTexParameteri(GLES30.GL_TEXTURE_2D, GLES30.GL_TEXTURE_WRAP_S, GLES30.GL_CLAMP_TO_EDGE)
            GLES30.glTexParameteri(GLES30.GL_TEXTURE_2D, GLES30.GL_TEXTURE_WRAP_T, GLES30.GL_CLAMP_TO_EDGE)
            GLUtils.texImage2D(GLES30.GL_TEXTURE_2D, 0, bmp, 0)
            GLES30.glGenerateMipmap(GLES30.GL_TEXTURE_2D)
            GLES30.glBindTexture(GLES30.GL_TEXTURE_2D, 0)
            fuelPriceSignTexId = tid
        }
        bmp.recycle()
        return fuelPriceSignTexId
    }

    private fun drawFuelPriceSignboardFaces(
        camEye: Vec3,
        right: Vec3,
        up: Vec3,
        fwd: Vec3,
        projScaleX: Float,
        projScaleY: Float,
        depthA: Float,
        depthB: Float
    ) {
        if (signboardProg == 0) return
        val placements = ThrissurFuelStationSystem.getPlacements()
        if (placements.isEmpty()) return
        val texId = ensureFuelPriceSignboardTexture()
        if (texId == 0) return

        val maxDistSq = 260f * 260f
        var bound = false
        val stride = 5 * 4

        fun drawMonolithSign(cx: Float, baseY: Float, cz: Float, cosY: Float, sinY: Float) {
            val dx = cx - camEye.x
            val dz = cz - camEye.z
            if (dx * dx + dz * dz > maxDistSq) return
            val camZ = dx * fwd.x + dz * fwd.z
            if (camZ < -12f) return
            val camX = abs(dx * right.x + dz * right.z)
            if (camZ > 0f && camX > camZ * 1.5f + 16f) return

            if (!bound) {
                bound = true
                GLES30.glUseProgram(signboardProg)
                setCameraUniforms(signboardCamLocs, camEye, right, up, fwd, projScaleX, projScaleY, depthA, depthB)
                GLES30.glUniform1i(uSignTexLoc, 0)
                GLES30.glUniform1f(uSignBiasLoc, -0.004f)
                GLES30.glActiveTexture(GLES30.GL_TEXTURE0)
                GLES30.glBindTexture(GLES30.GL_TEXTURE_2D, texId)
            }

            // Exact GLB Roadside_Sign_Face bounds: X=[-1.56, +1.56], Y=[2.66, 8.98], Z=±0.265 (+5mm flush)
            // Zero per-frame heap allocations: write both front & back monolith faces directly into signboardQuadFloats.
            val halfW = 1.56f
            val yBot = baseY + 2.66f
            val yTop = baseY + 8.98f
            val zOff = 0.270f

            for (faceIdx in 0 until 2) {
                val lx0: Float
                val lx1: Float
                val lz: Float
                if (faceIdx == 0) {
                    lx0 = -halfW; lx1 = halfW; lz = -zOff
                } else {
                    lx0 = halfW; lx1 = -halfW; lz = zOff
                }
                val x0 = cx + lx0 * cosY - lz * sinY
                val z0 = cz + lx0 * sinY + lz * cosY
                val x1 = cx + lx1 * cosY - lz * sinY
                val z1 = cz + lx1 * sinY + lz * cosY

                var c = 0
                signboardQuadFloats[c++] = x0; signboardQuadFloats[c++] = yBot; signboardQuadFloats[c++] = z0; signboardQuadFloats[c++] = 0f; signboardQuadFloats[c++] = 1f
                signboardQuadFloats[c++] = x1; signboardQuadFloats[c++] = yBot; signboardQuadFloats[c++] = z1; signboardQuadFloats[c++] = 1f; signboardQuadFloats[c++] = 1f
                signboardQuadFloats[c++] = x1; signboardQuadFloats[c++] = yTop; signboardQuadFloats[c++] = z1; signboardQuadFloats[c++] = 1f; signboardQuadFloats[c++] = 0f
                signboardQuadFloats[c++] = x0; signboardQuadFloats[c++] = yBot; signboardQuadFloats[c++] = z0; signboardQuadFloats[c++] = 0f; signboardQuadFloats[c++] = 1f
                signboardQuadFloats[c++] = x1; signboardQuadFloats[c++] = yTop; signboardQuadFloats[c++] = z1; signboardQuadFloats[c++] = 1f; signboardQuadFloats[c++] = 0f
                signboardQuadFloats[c++] = x0; signboardQuadFloats[c++] = yTop; signboardQuadFloats[c++] = z0; signboardQuadFloats[c++] = 0f; signboardQuadFloats[c++] = 0f

                signboardQuadBuf.clear()
                signboardQuadBuf.put(signboardQuadFloats, 0, c)
                signboardQuadBuf.position(0)
                GLES30.glBindBuffer(GLES30.GL_ARRAY_BUFFER, signboardDynamicVbo)
                val bytes = c * 4
                if (bytes <= signboardVboCapacityBytes) {
                    GLES30.glBufferSubData(GLES30.GL_ARRAY_BUFFER, 0, bytes, signboardQuadBuf)
                } else {
                    signboardVboCapacityBytes = bytes
                    GLES30.glBufferData(GLES30.GL_ARRAY_BUFFER, bytes, signboardQuadBuf, GLES30.GL_STREAM_DRAW)
                }
                GLES30.glEnableVertexAttribArray(0)
                GLES30.glVertexAttribPointer(0, 3, GLES30.GL_FLOAT, false, stride, 0)
                GLES30.glEnableVertexAttribArray(1)
                GLES30.glVertexAttribPointer(1, 2, GLES30.GL_FLOAT, false, stride, 3 * 4)
                GLES30.glDrawArrays(GLES30.GL_TRIANGLES, 0, 6)
            }
        }

        for (i in placements.indices) {
            val st = placements[i]
            drawMonolithSign(st.signX, st.signBaseY, st.signZ, st.signCosYaw, st.signSinYaw)
            drawMonolithSign(st.exitSignX, st.exitSignBaseY, st.exitSignZ, st.exitSignCosYaw, st.exitSignSinYaw)
        }

        if (bound) {
            GLES30.glDisableVertexAttribArray(0)
            GLES30.glDisableVertexAttribArray(1)
            GLES30.glBindBuffer(GLES30.GL_ARRAY_BUFFER, 0)
            GLES30.glBindTexture(GLES30.GL_TEXTURE_2D, 0)
        }
    }

    private fun drawFuelWorkersHoseAndPumpMeter(
        state: SimUiState,
        camEye: Vec3,
        right: Vec3,
        up: Vec3,
        fwd: Vec3,
        projScaleX: Float,
        projScaleY: Float,
        depthA: Float,
        depthB: Float
    ) {
        val refuel = state.refuel
        val nowNanos = System.nanoTime()
        val frameDtSec = if (lastWorkerAnimNanos == 0L) {
            1f / 60f
        } else {
            ((nowNanos - lastWorkerAnimNanos) * 1e-9f).coerceIn(0.001f, 0.06f)
        }
        lastWorkerAnimNanos = nowNanos

        var activeNozzleHandX = 0f
        var activeNozzleHandY = 0f
        var activeNozzleHandZ = 0f
        var activeNozzleAimX = 0f
        var activeNozzleAimY = 0f
        var activeNozzleAimZ = 1f
        var activeNozzleUpX = 0f
        var activeNozzleUpY = 1f
        var activeNozzleUpZ = 0f
        var hasActiveNozzleHand = false

        // 1. Render 17-Bone GPU-Skinned 3D Fuel Station Attendants (Petrol Worker 1 & Diesel Worker 2)
        if (builtFuelWorkerModels && fuelWorkerAtlasTexArrayId != 0 && ensureFuelWorkerProgram() != 0) {
            val workersToDraw: List<FuelWorkerWorldPose> = if (refuel.activeWorkers.isNotEmpty()) {
                refuel.activeWorkers
            } else {
                // Fallback idle attendants at any visible highway fuel station within 140m
                val placements = ThrissurFuelStationSystem.getPlacements()
                var nearest: ThrissurFuelStationSystem.FuelStationPlacement? = null
                var bestD2 = 140f * 140f
                for (i in placements.indices) {
                    val st = placements[i]
                    val dx = st.cx - camEye.x
                    val dz = st.cz - camEye.z
                    val d2 = dx * dx + dz * dz
                    if (d2 < bestD2) {
                        bestD2 = d2
                        nearest = st
                    }
                }
                if (nearest != null) {
                    val cosY = nearest.cosYaw
                    val sinY = nearest.sinYaw
                    // One attendant on the right (+Z) slot-facing side of each pump island:
                    //   - Diesel Worker 2 on ROW 1 • DIESEL (Z=-3.50m) facing Diesel Slot (+Z under canopy)
                    //   - Petrol Worker 1 on ROW 2 • PETROL (Z=+3.50m) facing Petrol Slot (+Z rear lane)
                    val dLx = ThrissurFuelStationSystem.DIESEL_DISPENSER_X - 0.90f
                    val dLz = ThrissurFuelStationSystem.DIESEL_ISLAND_Z + ThrissurFuelStationSystem.DIESEL_SLOT_SIDE_DIR * 0.88f
                    val pLx = ThrissurFuelStationSystem.PETROL_DISPENSER_X + 0.90f
                    val pLz = ThrissurFuelStationSystem.PETROL_ISLAND_Z + ThrissurFuelStationSystem.PETROL_SLOT_SIDE_DIR * 0.88f
                    val dWx = nearest.cx + dLx * cosY - dLz * sinY
                    val dWz = nearest.cz + dLx * sinY + dLz * cosY
                    val pWx = nearest.cx + pLx * cosY - pLz * sinY
                    val pWz = nearest.cz + pLx * sinY + pLz * cosY
                    val faceDieselSlotYaw = kotlin.math.atan2(-sinY, cosY)
                    val facePetrolSlotYaw = kotlin.math.atan2(-sinY, cosY)
                    idleWorkerListScratch.clear()
                    idleWorkerListScratch.add(
                        FuelWorkerWorldPose(
                            workerIndex = FuelStationWorkerAnimator.WORKER_PETROL,
                            x = pWx, y = nearest.baseY + 0.02f, z = pWz,
                            yawRad = facePetrolSlotYaw,
                            animState = WorkerAnimState.IDLE,
                            animPhase = state.simTimeSec
                        )
                    )
                    idleWorkerListScratch.add(
                        FuelWorkerWorldPose(
                            workerIndex = FuelStationWorkerAnimator.WORKER_DIESEL,
                            x = dWx, y = nearest.baseY + 0.02f, z = dWz,
                            yawRad = faceDieselSlotYaw,
                            animState = WorkerAnimState.IDLE,
                            animPhase = state.simTimeSec + 1.4f
                        )
                    )
                    idleWorkerListScratch
                } else {
                    idleWorkerListScratch.clear()
                    idleWorkerListScratch
                }
            }

            if (workersToDraw.isNotEmpty()) {
                GLES30.glDisable(GLES30.GL_BLEND)
                GLES30.glUseProgram(fuelWorkerProg)
                setCameraUniforms(fuelWorkerCamLocs, camEye, right, up, fwd, projScaleX, projScaleY, depthA, depthB)

                GLES30.glActiveTexture(GLES30.GL_TEXTURE0)
                GLES30.glBindTexture(GLES30.GL_TEXTURE_2D_ARRAY, fuelWorkerAtlasTexArrayId)
                GLES30.glUniform1i(uWorkerTexArrayLoc, 0)

                val vertStride = 13 * 4
                for (i in workersToDraw.indices) {
                    val wp = workersToDraw[i]
                    val dx = wp.x - camEye.x
                    val dz = wp.z - camEye.z
                    if (dx * dx + dz * dz > 165f * 165f) continue
                    val camZ = dx * fwd.x + dz * fwd.z
                    if (camZ < -4.0f) continue

                    val gm = gpuFuelWorkerModels.getOrNull(wp.workerIndex) ?: continue
                    FuelStationWorkerAnimator.solvePose(
                        model = gm.model,
                        pose = wp,
                        dtSec = frameDtSec,
                        outSkinMats = workerSkinMatsScratch,
                        outGripFrameLocal = workerGripFrameLocal
                    )

                    val cosY = cos(wp.yawRad)
                    val sinY = sin(wp.yawRad)

                    if (wp.holdingNozzle) {
                        val lx = workerGripFrameLocal[0]
                        val ly = workerGripFrameLocal[1]
                        val lz = workerGripFrameLocal[2]
                        activeNozzleHandX = wp.x + lx * cosY + lz * sinY
                        activeNozzleHandY = wp.y + ly
                        activeNozzleHandZ = wp.z - lx * sinY + lz * cosY

                        val lax = workerGripFrameLocal[3]
                        val lay = workerGripFrameLocal[4]
                        val laz = workerGripFrameLocal[5]
                        activeNozzleAimX = lax * cosY + laz * sinY
                        activeNozzleAimY = lay
                        activeNozzleAimZ = -lax * sinY + laz * cosY

                        val lux = workerGripFrameLocal[6]
                        val luy = workerGripFrameLocal[7]
                        val luz = workerGripFrameLocal[8]
                        activeNozzleUpX = lux * cosY + luz * sinY
                        activeNozzleUpY = luy
                        activeNozzleUpZ = -lux * sinY + luz * cosY
                        hasActiveNozzleHand = true
                    }

                    GLES30.glUniform3f(uWorkerWorldPosLoc, wp.x, wp.y, wp.z)
                    GLES30.glUniform2f(uWorkerYawCSLoc, cosY, sinY)
                    GLES30.glUniformMatrix4fv(
                        uWorkerBoneMatsLoc,
                        FuelStationWorkerAnimator.BONE_COUNT,
                        false,
                        workerSkinMatsScratch,
                        0
                    )

                    GLES30.glBindBuffer(GLES30.GL_ARRAY_BUFFER, gm.vboId)
                    GLES30.glEnableVertexAttribArray(0)
                    GLES30.glVertexAttribPointer(0, 3, GLES30.GL_FLOAT, false, vertStride, 0)
                    GLES30.glEnableVertexAttribArray(1)
                    GLES30.glVertexAttribPointer(1, 3, GLES30.GL_FLOAT, false, vertStride, 3 * 4)
                    GLES30.glEnableVertexAttribArray(2)
                    GLES30.glVertexAttribPointer(2, 3, GLES30.GL_FLOAT, false, vertStride, 6 * 4)
                    GLES30.glEnableVertexAttribArray(3)
                    GLES30.glVertexAttribPointer(3, 2, GLES30.GL_FLOAT, false, vertStride, 9 * 4)
                    GLES30.glEnableVertexAttribArray(4)
                    GLES30.glVertexAttribPointer(4, 2, GLES30.GL_FLOAT, false, vertStride, 11 * 4)

                    GLES30.glBindBuffer(GLES30.GL_ELEMENT_ARRAY_BUFFER, gm.iboId)
                    GLES30.glDrawElements(GLES30.GL_TRIANGLES, gm.indexCount, GLES30.GL_UNSIGNED_SHORT, 0)
                    frameDrawCalls++
                    frameLandmarkDraws++
                    frameTriangles += gm.indexCount / 3
                }

                GLES30.glDisableVertexAttribArray(0)
                GLES30.glDisableVertexAttribArray(1)
                GLES30.glDisableVertexAttribArray(2)
                GLES30.glDisableVertexAttribArray(3)
                GLES30.glDisableVertexAttribArray(4)
                GLES30.glBindBuffer(GLES30.GL_ELEMENT_ARRAY_BUFFER, 0)
                GLES30.glBindBuffer(GLES30.GL_ARRAY_BUFFER, 0)
                GLES30.glBindTexture(GLES30.GL_TEXTURE_2D_ARRAY, 0)
                GLES30.glEnable(GLES30.GL_BLEND)
            }
        }

        // 2. Render Glowing Bay Slots + Contact Shadows + 3D Hinged Bus Fuel Door + Side Hose/Holster/Nozzle
        var cursor = 0
        fun putColorVert(x: Float, y: Float, z: Float, r: Float, g: Float, b: Float, a: Float, bias: Float) {
            if (cursor + 8 > hoseDynamicFloats.size) return
            hoseDynamicFloats[cursor++] = x
            hoseDynamicFloats[cursor++] = y
            hoseDynamicFloats[cursor++] = z
            hoseDynamicFloats[cursor++] = r
            hoseDynamicFloats[cursor++] = g
            hoseDynamicFloats[cursor++] = b
            hoseDynamicFloats[cursor++] = a
            hoseDynamicFloats[cursor++] = bias
        }

        fun emitQuad3D(
            x0: Float, y0: Float, z0: Float,
            x1: Float, y1: Float, z1: Float,
            x2: Float, y2: Float, z2: Float,
            x3: Float, y3: Float, z3: Float,
            r: Float, g: Float, b: Float,
            a: Float = 1f,
            bias: Float = 0f
        ) {
            putColorVert(x0, y0, z0, r, g, b, a, bias)
            putColorVert(x1, y1, z1, r, g, b, a, bias)
            putColorVert(x2, y2, z2, r, g, b, a, bias)
            putColorVert(x0, y0, z0, r, g, b, a, bias)
            putColorVert(x2, y2, z2, r, g, b, a, bias)
            putColorVert(x3, y3, z3, r, g, b, a, bias)
        }

        fun emitTubeSegment(
            ax: Float, ay: Float, az: Float,
            bx: Float, by: Float, bz: Float,
            radiusA: Float,
            radiusB: Float,
            r: Float, g: Float, b: Float,
            sides: Int = 8,
            capEnds: Boolean = false
        ) {
            val dx = bx - ax; val dy = by - ay; val dz = bz - az
            val len = sqrt(dx * dx + dy * dy + dz * dz).coerceAtLeast(0.0005f)
            val tx = dx / len; val ty = dy / len; val tz = dz / len
            val rx0 = if (abs(ty) < 0.85f) 0f else 1f
            val ry0 = if (abs(ty) < 0.85f) 1f else 0f
            val rz0 = 0f
            var ux = ty * rz0 - tz * ry0
            var uy = tz * rx0 - tx * rz0
            var uz = tx * ry0 - ty * rx0
            val uLen = sqrt(ux * ux + uy * uy + uz * uz).coerceAtLeast(0.0005f)
            ux /= uLen; uy /= uLen; uz /= uLen
            val vx = ty * uz - tz * uy
            val vy = tz * ux - tx * uz
            val vz = tx * uy - ty * ux

            val invSides = (2.0 * kotlin.math.PI / sides).toFloat()
            for (s in 0 until sides) {
                val a0 = s * invSides
                val a1 = (s + 1) * invSides
                val ca0 = cos(a0); val sa0 = sin(a0)
                val ca1 = cos(a1); val sa1 = sin(a1)
                val dir0x = ux * ca0 + vx * sa0
                val dir0y = uy * ca0 + vy * sa0
                val dir0z = uz * ca0 + vz * sa0
                val dir1x = ux * ca1 + vx * sa1
                val dir1y = uy * ca1 + vy * sa1
                val dir1z = uz * ca1 + vz * sa1
                val avgNy = (dir0y + dir1y) * 0.5f
                val shade = 0.68f + 0.32f * (avgNy * 0.5f + 0.5f)
                val cr = (r * shade).coerceIn(0f, 1f)
                val cg = (g * shade).coerceIn(0f, 1f)
                val cb = (b * shade).coerceIn(0f, 1f)

                val p0x = ax + dir0x * radiusA; val p0y = ay + dir0y * radiusA; val p0z = az + dir0z * radiusA
                val p1x = ax + dir1x * radiusA; val p1y = ay + dir1y * radiusA; val p1z = az + dir1z * radiusA
                val p2x = bx + dir1x * radiusB; val p2y = by + dir1y * radiusB; val p2z = bz + dir1z * radiusB
                val p3x = bx + dir0x * radiusB; val p3y = by + dir0y * radiusB; val p3z = bz + dir0z * radiusB

                putColorVert(p0x, p0y, p0z, cr, cg, cb, 1f, 0f)
                putColorVert(p1x, p1y, p1z, cr, cg, cb, 1f, 0f)
                putColorVert(p2x, p2y, p2z, cr, cg, cb, 1f, 0f)
                putColorVert(p0x, p0y, p0z, cr, cg, cb, 1f, 0f)
                putColorVert(p2x, p2y, p2z, cr, cg, cb, 1f, 0f)
                putColorVert(p3x, p3y, p3z, cr, cg, cb, 1f, 0f)

                if (capEnds) {
                    val capR = (r * 0.78f).coerceIn(0f, 1f)
                    val capG = (g * 0.78f).coerceIn(0f, 1f)
                    val capB = (b * 0.78f).coerceIn(0f, 1f)
                    putColorVert(ax, ay, az, capR, capG, capB, 1f, 0f)
                    putColorVert(p1x, p1y, p1z, capR, capG, capB, 1f, 0f)
                    putColorVert(p0x, p0y, p0z, capR, capG, capB, 1f, 0f)

                    putColorVert(bx, by, bz, capR, capG, capB, 1f, 0f)
                    putColorVert(p3x, p3y, p3z, capR, capG, capB, 1f, 0f)
                    putColorVert(p2x, p2y, p2z, capR, capG, capB, 1f, 0f)
                }
            }
        }

        // 2A. Render TWO Symmetrical 3D Glowing Ground Fuel Bay Parking Slots (Diesel Side 1 + Petrol Side 2)!
        run {
            val placements = ThrissurFuelStationSystem.getPlacements()
            for (sIdx in placements.indices) {
                val st = placements[sIdx]
                val sdx = st.cx - camEye.x
                val sdz = st.cz - camEye.z
                if (sdx * sdx + sdz * sdz > 135f * 135f) continue

                val isThisStation = (refuel.stationId == st.id)
                val pulse = 0.72f + 0.28f * sin(state.simTimeSec * 4.2f)
                val cosY = st.cosYaw
                val sinY = st.sinYaw
                val by = st.baseY + 0.036f

                fun emitLocalQuad(
                    x0: Float, z0: Float, x1: Float, z1: Float,
                    r: Float, g: Float, b: Float, a: Float
                ) {
                    val p0x = st.cx + x0 * cosY - z0 * sinY; val p0z = st.cz + x0 * sinY + z0 * cosY
                    val p1x = st.cx + x1 * cosY - z0 * sinY; val p1z = st.cz + x1 * sinY + z0 * cosY
                    val p2x = st.cx + x1 * cosY - z1 * sinY; val p2z = st.cz + x1 * sinY + z1 * cosY
                    val p3x = st.cx + x0 * cosY - z1 * sinY; val p3z = st.cz + x0 * sinY + z1 * cosY
                    putColorVert(p0x, by, p0z, r, g, b, a, -0.025f)
                    putColorVert(p1x, by, p1z, r, g, b, a, -0.025f)
                    putColorVert(p2x, by, p2z, r, g, b, a, -0.025f)
                    putColorVert(p0x, by, p0z, r, g, b, a, -0.025f)
                    putColorVert(p2x, by, p2z, r, g, b, a, -0.025f)
                    putColorVert(p3x, by, p3z, r, g, b, a, -0.025f)
                }

                fun drawSlotBox(
                    minX: Float, maxX: Float, minZ: Float, maxZ: Float,
                    isFullyParked: Boolean,
                    idleR: Float, idleG: Float, idleB: Float
                ) {
                    val boxR = if (isFullyParked) 0.14f else idleR
                    val boxG = if (isFullyParked) 0.92f else idleG
                    val boxB = if (isFullyParked) 0.48f else idleB
                    val lineA = if (isFullyParked) 0.95f else (0.64f + 0.30f * pulse)
                    val fillA = if (isFullyParked) 0.20f else (0.09f + 0.07f * pulse)
                    val bw = 0.22f

                    // Translucent glowing bay floor pad
                    emitLocalQuad(minX + bw, minZ + bw, maxX - bw, maxZ - bw, boxR, boxG, boxB, fillA)
                    // Four crisp glowing perimeter stripes
                    emitLocalQuad(minX, minZ, maxX, minZ + bw, boxR, boxG, boxB, lineA)
                    emitLocalQuad(minX, maxZ - bw, maxX, maxZ, boxR, boxG, boxB, lineA)
                    emitLocalQuad(minX, minZ + bw, minX + bw, maxZ - bw, boxR, boxG, boxB, lineA)
                    emitLocalQuad(maxX - bw, minZ + bw, maxX, maxZ - bw, boxR, boxG, boxB, lineA)

                    // Bright white-tinted L-corner accents for unmistakable full-bus 4-corner alignment
                    val cl = 1.20f
                    val cw = 0.34f
                    val cr = (boxR * 0.55f + 0.45f).coerceAtMost(1f)
                    val cg = (boxG * 0.55f + 0.45f).coerceAtMost(1f)
                    val cb = (boxB * 0.55f + 0.45f).coerceAtMost(1f)
                    emitLocalQuad(minX, minZ, minX + cl, minZ + cw, cr, cg, cb, lineA)
                    emitLocalQuad(minX, minZ, minX + cw, minZ + cl, cr, cg, cb, lineA)
                    emitLocalQuad(maxX - cl, minZ, maxX, minZ + cw, cr, cg, cb, lineA)
                    emitLocalQuad(maxX - cw, minZ, maxX, minZ + cl, cr, cg, cb, lineA)
                    emitLocalQuad(minX, maxZ - cw, minX + cl, maxZ, cr, cg, cb, lineA)
                    emitLocalQuad(minX, maxZ - cl, minX + cw, maxZ, cr, cg, cb, lineA)
                    emitLocalQuad(maxX - cl, maxZ - cw, maxX, maxZ, cr, cg, cb, lineA)
                    emitLocalQuad(maxX - cw, maxZ - cl, maxX, maxZ, cr, cg, cb, lineA)

                    // Center bus stop-alignment cross inside slot
                    val midZ = (minZ + maxZ) * 0.5f
                    emitLocalQuad(-1.8f, midZ - 0.14f, 1.8f, midZ + 0.14f, cr, cg, cb, lineA * 0.72f)
                    emitLocalQuad(-0.14f, midZ - 0.75f, 0.14f, midZ + 0.75f, cr, cg, cb, lineA * 0.72f)
                }

                // Side 1: Diesel Parking Slot (ROW 1 • DIESEL, Amber -> Green when all 4 bus corners inside!)
                drawSlotBox(
                    minX = ThrissurFuelStationSystem.DIESEL_SLOT_MIN_X,
                    maxX = ThrissurFuelStationSystem.DIESEL_SLOT_MAX_X,
                    minZ = ThrissurFuelStationSystem.DIESEL_SLOT_MIN_Z,
                    maxZ = ThrissurFuelStationSystem.DIESEL_SLOT_MAX_Z,
                    isFullyParked = isThisStation && refuel.parkedSlotSide == FuelType.DIESEL,
                    idleR = 0.98f, idleG = 0.72f, idleB = 0.12f
                )

                // Side 2: Petrol Parking Slot (ROW 2 • PETROL, Cyan-Emerald -> Green when all 4 bus corners inside!)
                drawSlotBox(
                    minX = ThrissurFuelStationSystem.PETROL_SLOT_MIN_X,
                    maxX = ThrissurFuelStationSystem.PETROL_SLOT_MAX_X,
                    minZ = ThrissurFuelStationSystem.PETROL_SLOT_MIN_Z,
                    maxZ = ThrissurFuelStationSystem.PETROL_SLOT_MAX_Z,
                    isFullyParked = isThisStation && refuel.parkedSlotSide == FuelType.PETROL,
                    idleR = 0.16f, idleG = 0.78f, idleB = 0.92f
                )
            }
        }

        // Soft contact shadow discs under active fuel attendants
        for (i in refuel.activeWorkers.indices) {
            val wp = refuel.activeWorkers[i]
            val dx = wp.x - camEye.x
            val dz = wp.z - camEye.z
            if (dx * dx + dz * dz > 95f * 95f) continue
            val sy = wp.y + 0.015f
            val r = 0.44f
            putColorVert(wp.x - r, sy, wp.z - r, 0.04f, 0.05f, 0.06f, 0.36f, -0.02f)
            putColorVert(wp.x + r, sy, wp.z - r, 0.04f, 0.05f, 0.06f, 0.36f, -0.02f)
            putColorVert(wp.x + r, sy, wp.z + r, 0.04f, 0.05f, 0.06f, 0.36f, -0.02f)
            putColorVert(wp.x - r, sy, wp.z - r, 0.04f, 0.05f, 0.06f, 0.36f, -0.02f)
            putColorVert(wp.x + r, sy, wp.z + r, 0.04f, 0.05f, 0.06f, 0.36f, -0.02f)
            putColorVert(wp.x - r, sy, wp.z + r, 0.04f, 0.05f, 0.06f, 0.36f, -0.02f)
        }

        // 2B. Realistic 3D Hinged Bus Fuel Filler Door + Recessed Dark Tank Opening + Filler Neck Collar
        if (refuel.showFuelDoorAssembly) {
            val bPos = state.busPos
            val ch = cos(state.busHeadingRad)
            val sh = sin(state.busHeadingRad)
            val busRightX = ch
            val busRightZ = -sh
            val busFwdX = sh
            val busFwdZ = ch

            val side = refuel.fuelDoorSideSign
            val longOff = refuel.fuelDoorLongOffset
            val wallX = side * ThrissurFuelStationSystem.BUS_SIDE_WALL_X
            val centerY = ThrissurFuelStationSystem.BUS_FUEL_DOOR_CENTER_Y
            val doorW = ThrissurFuelStationSystem.BUS_FUEL_DOOR_WIDTH
            val doorH = ThrissurFuelStationSystem.BUS_FUEL_DOOR_HEIGHT
            val halfW = doorW * 0.5f
            val halfH = doorH * 0.5f
            val openFrac = refuel.fuelDoorOpenFrac.coerceIn(0f, 1f)

            fun busWx(lx: Float, lz: Float) = bPos.x + busRightX * lx + busFwdX * lz
            fun busWz(lx: Float, lz: Float) = bPos.z + busRightZ * lx + busFwdZ * lz

            fun emitWallQuad(
                offsetOut: Float,
                z0: Float, y0: Float,
                z1: Float, y1: Float,
                r: Float, g: Float, b: Float,
                bias: Float
            ) {
                val lx = wallX + side * offsetOut
                val wy0 = bPos.y + y0
                val wy1 = bPos.y + y1
                emitQuad3D(
                    busWx(lx, z0), wy0, busWz(lx, z0),
                    busWx(lx, z1), wy0, busWz(lx, z1),
                    busWx(lx, z1), wy1, busWz(lx, z1),
                    busWx(lx, z0), wy1, busWz(lx, z0),
                    r, g, b, 1f, bias
                )
            }

            fun emitWallDisc(
                offsetOut: Float,
                cz: Float, cy: Float,
                radius: Float,
                r: Float, g: Float, b: Float,
                bias: Float,
                segs: Int = 14
            ) {
                val lx = wallX + side * offsetOut
                val centerWx = busWx(lx, cz)
                val centerWy = bPos.y + cy
                val centerWz = busWz(lx, cz)
                val step = (2.0 * kotlin.math.PI / segs).toFloat()
                for (s in 0 until segs) {
                    val a0 = s * step
                    val a1 = (s + 1) * step
                    val z0 = cz + cos(a0) * radius
                    val y0 = cy + sin(a0) * radius
                    val z1 = cz + cos(a1) * radius
                    val y1 = cy + sin(a1) * radius
                    putColorVert(centerWx, centerWy, centerWz, r, g, b, 1f, bias)
                    putColorVert(busWx(lx, z0), bPos.y + y0, busWz(lx, z0), r, g, b, 1f, bias)
                    putColorVert(busWx(lx, z1), bPos.y + y1, busWz(lx, z1), r, g, b, 1f, bias)
                }
            }

            // Outer flush dark gunmetal perimeter bezel on bus side wall
            emitWallQuad(
                offsetOut = 0.004f,
                z0 = longOff - halfW - 0.014f, y0 = centerY - halfH - 0.014f,
                z1 = longOff + halfW + 0.014f, y1 = centerY + halfH + 0.014f,
                r = 0.14f, g = 0.15f, b = 0.17f,
                bias = -0.004f
            )

            // Recessed dark filler housing cavity + brushed aluminum collar + deep dark fuel tank hole
            emitWallQuad(
                offsetOut = 0.006f,
                z0 = longOff - halfW + 0.006f, y0 = centerY - halfH + 0.006f,
                z1 = longOff + halfW - 0.006f, y1 = centerY + halfH - 0.006f,
                r = 0.045f, g = 0.050f, b = 0.058f,
                bias = -0.008f
            )
            // Brushed aluminum filler neck flange ring (radius 6.8 cm)
            emitWallDisc(
                offsetOut = 0.008f,
                cz = longOff, cy = centerY,
                radius = 0.068f,
                r = 0.62f, g = 0.66f, b = 0.72f,
                bias = -0.012f
            )
            // Inner threaded collar (radius 5.4 cm)
            emitWallDisc(
                offsetOut = 0.009f,
                cz = longOff, cy = centerY,
                radius = 0.054f,
                r = 0.30f, g = 0.33f, b = 0.38f,
                bias = -0.015f
            )
            // Actual dark circular fuel tank hole (radius 4.3 cm) — chrome spout penetrates visibly inside!
            emitWallDisc(
                offsetOut = 0.010f,
                cz = longOff, cy = centerY,
                radius = 0.043f,
                r = 0.015f, g = 0.018f, b = 0.022f,
                bias = -0.019f
            )

            // Tethered black fuel cap resting beneath collar while door is open
            if (openFrac > 0.15f) {
                emitWallDisc(
                    offsetOut = 0.012f,
                    cz = longOff - side * 0.065f, cy = centerY - 0.095f,
                    radius = 0.032f,
                    r = 0.12f, g = 0.13f, b = 0.15f,
                    bias = -0.022f,
                    segs = 10
                )
            }

            // Solid 3D Hinged Bus Fuel Door Leaf rotating smoothly 0 deg -> 112 deg around its vertical hinge!
            // Hinge geometry matches ThrissurSimViewModel.fuelDoorHandleWorld() millimeter-for-millimeter.
            val hingeSign = -side
            val maxRad = Math.toRadians(ThrissurFuelStationSystem.BUS_FUEL_DOOR_MAX_OPEN_DEG.toDouble()).toFloat()
            val theta = openFrac * maxRad
            val sinT = sin(theta)
            val cosT = cos(theta)
            val hingeLocalX = side * (ThrissurFuelStationSystem.BUS_SIDE_WALL_X + 0.006f)
            val hingeLocalZ = longOff + hingeSign * halfW
            val leafDirX = side * sinT
            val leafDirZ = -hingeSign * cosT
            val doorNormX = side * cosT
            val doorNormZ = hingeSign * sinT
            val thick = 0.015f

            fun doorPtX(uDist: Float, nOff: Float) = busWx(
                hingeLocalX + leafDirX * uDist + doorNormX * nOff,
                hingeLocalZ + leafDirZ * uDist + doorNormZ * nOff
            )
            fun doorPtZ(uDist: Float, nOff: Float) = busWz(
                hingeLocalX + leafDirX * uDist + doorNormX * nOff,
                hingeLocalZ + leafDirZ * uDist + doorNormZ * nOff
            )

            val yBot = bPos.y + centerY - halfH
            val yTop = bPos.y + centerY + halfH
            val doorBias = if (openFrac < 0.04f) -0.024f else 0f

            // Exterior painted Hino RM2 crimson face
            emitQuad3D(
                doorPtX(0f, thick), yBot, doorPtZ(0f, thick),
                doorPtX(doorW, thick), yBot, doorPtZ(doorW, thick),
                doorPtX(doorW, thick), yTop, doorPtZ(doorW, thick),
                doorPtX(0f, thick), yTop, doorPtZ(0f, thick),
                0.62f, 0.095f, 0.090f, 1f, doorBias
            )
            // Subtle upper coachwork highlight strip on exterior door face
            emitQuad3D(
                doorPtX(0.015f, thick + 0.002f), yTop - 0.055f, doorPtZ(0.015f, thick + 0.002f),
                doorPtX(doorW - 0.015f, thick + 0.002f), yTop - 0.055f, doorPtZ(doorW - 0.015f, thick + 0.002f),
                doorPtX(doorW - 0.015f, thick + 0.002f), yTop - 0.020f, doorPtZ(doorW - 0.015f, thick + 0.002f),
                doorPtX(0.015f, thick + 0.002f), yTop - 0.020f, doorPtZ(0.015f, thick + 0.002f),
                0.86f, 0.72f, 0.24f, 1f, doorBias - 0.002f
            )
            // Interior structural dark-steel door skin
            emitQuad3D(
                doorPtX(0f, 0f), yBot, doorPtZ(0f, 0f),
                doorPtX(0f, 0f), yTop, doorPtZ(0f, 0f),
                doorPtX(doorW, 0f), yTop, doorPtZ(doorW, 0f),
                doorPtX(doorW, 0f), yBot, doorPtZ(doorW, 0f),
                0.15f, 0.16f, 0.18f, 1f, 0f
            )
            // 4 perimeter thickness edges of solid 3D door panel
            emitQuad3D(
                doorPtX(doorW, 0f), yBot, doorPtZ(doorW, 0f),
                doorPtX(doorW, thick), yBot, doorPtZ(doorW, thick),
                doorPtX(doorW, thick), yTop, doorPtZ(doorW, thick),
                doorPtX(doorW, 0f), yTop, doorPtZ(doorW, 0f),
                0.28f, 0.10f, 0.10f, 1f, 0f
            )
            emitQuad3D(
                doorPtX(0f, 0f), yTop, doorPtZ(0f, 0f),
                doorPtX(doorW, 0f), yTop, doorPtZ(doorW, 0f),
                doorPtX(doorW, thick), yTop, doorPtZ(doorW, thick),
                doorPtX(0f, thick), yTop, doorPtZ(0f, thick),
                0.35f, 0.11f, 0.11f, 1f, 0f
            )
            emitQuad3D(
                doorPtX(0f, 0f), yBot, doorPtZ(0f, 0f),
                doorPtX(0f, thick), yBot, doorPtZ(0f, thick),
                doorPtX(doorW, thick), yBot, doorPtZ(doorW, thick),
                doorPtX(doorW, 0f), yBot, doorPtZ(doorW, 0f),
                0.22f, 0.08f, 0.08f, 1f, 0f
            )
            // Metallic hinge barrel knuckles along hinge vertical edge
            val hWx = busWx(hingeLocalX, hingeLocalZ)
            val hWz = busWz(hingeLocalX, hingeLocalZ)
            emitTubeSegment(hWx, yBot + 0.04f, hWz, hWx, yBot + 0.10f, hWz, 0.011f, 0.011f, 0.56f, 0.60f, 0.66f, sides = 6)
            emitTubeSegment(hWx, yTop - 0.10f, hWz, hWx, yTop - 0.04f, hWz, 0.011f, 0.011f, 0.56f, 0.60f, 0.66f, sides = 6)

            // Raised ergonomic door pull handle at u = 0.84 * doorW (exact hand grab target!)
            val hU0 = doorW * 0.78f
            val hU1 = doorW * 0.90f
            val hOut = thick + 0.016f
            val hyMid = bPos.y + centerY
            emitTubeSegment(
                doorPtX(hU0, hOut), hyMid - 0.036f, doorPtZ(hU0, hOut),
                doorPtX(hU0, hOut), hyMid + 0.036f, doorPtZ(hU0, hOut),
                0.009f, 0.009f, 0.18f, 0.20f, 0.23f, sides = 6, capEnds = true
            )
            emitQuad3D(
                doorPtX(hU0, thick + 0.003f), hyMid - 0.042f, doorPtZ(hU0, thick + 0.003f),
                doorPtX(hU1, thick + 0.003f), hyMid - 0.042f, doorPtZ(hU1, thick + 0.003f),
                doorPtX(hU1, thick + 0.003f), hyMid + 0.042f, doorPtZ(hU1, thick + 0.003f),
                doorPtX(hU0, thick + 0.003f), hyMid + 0.042f, doorPtZ(hU0, thick + 0.003f),
                0.10f, 0.11f, 0.13f, 1f, doorBias - 0.004f
            )
        }

        // 2C. Side Hose Swivel Manifold + Side Holster Boot + Sculpted Multi-Part 3D Nozzle + Tension-Aware Rubber Hose
        if (refuel.showFuelHose) {
            val sx = refuel.hoseStartX
            val sy = refuel.hoseStartY
            val sz = refuel.hoseStartZ
            val hx = refuel.nozzleHolsterX
            val hy = refuel.nozzleHolsterY
            val hz = refuel.nozzleHolsterZ

            // Station world basis for side hardware orientation
            val stCos = refuel.activeStationCosYaw
            val stSin = refuel.activeStationSinYaw
            val sideSign = if (refuel.selectedFuelType == FuelType.DIESEL) -1f else 1f
            // Outward side normal of dispenser in world space (local ±X -> world (±cosY, ±sinY))
            val outX = sideSign * stCos
            val outZ = sideSign * stSin

            // 1. Dispenser Side Hose Swivel Manifold Elbow (mounted cleanly on side chassis, NEVER on LCD meter!)
            emitTubeSegment(
                sx - outX * 0.055f, sy, sz - outZ * 0.055f,
                sx + outX * 0.015f, sy, sz + outZ * 0.015f,
                0.036f, 0.032f, 0.72f, 0.76f, 0.80f, sides = 8, capEnds = true
            )
            emitTubeSegment(
                sx, sy + 0.015f, sz,
                sx, sy - 0.075f, sz,
                0.030f, 0.025f, 0.78f, 0.65f, 0.30f, sides = 8, capEnds = true
            )

            // 2. Dispenser Side Nozzle Holster Pocket Cradle (angled spout boot on side chassis)
            // Cradles the docked nozzle collar & chrome spout cleanly while leaving the pistol grip
            // 100% unobstructed so the worker's hand never clips the holster during pickup or return!
            emitTubeSegment(
                hx - outX * 0.045f, hy + 0.145f, hz - outZ * 0.045f,
                hx - outX * 0.175f, hy + 0.305f, hz - outZ * 0.175f,
                0.044f, 0.036f, 0.14f, 0.15f, 0.17f, sides = 8, capEnds = true
            )
            // Mounting bracket flange tying holster pocket cleanly to dispenser side chassis
            emitTubeSegment(
                hx - outX * 0.105f, hy + 0.175f, hz - outZ * 0.105f,
                hx - outX * 0.055f, hy + 0.175f, hz - outZ * 0.055f,
                0.030f, 0.026f, 0.22f, 0.24f, 0.27f, sides = 8, capEnds = true
            )

            // 3. Determine Nozzle Grip Frame (either docked in side holster OR rigidly parented to worker's RightHand palm!)
            val gripX: Float
            val gripY: Float
            val gripZ: Float
            var aimX: Float
            var aimY: Float
            var aimZ: Float
            var nUpX: Float
            var nUpY: Float
            var nUpZ: Float

            if (refuel.nozzleDockedInHolder || !hasActiveNozzleHand) {
                gripX = hx
                gripY = hy
                gripZ = hz
                // Docked orientation: spout tucked upward-inward into holster pocket — matches ViewModel dockAim to 0.0°!
                aimX = -outX * 0.62f
                aimY = 0.78f
                aimZ = -outZ * 0.62f
                val aLen = sqrt(aimX * aimX + aimY * aimY + aimZ * aimZ).coerceAtLeast(0.001f)
                aimX /= aLen; aimY /= aLen; aimZ /= aLen
                nUpX = 0f
                nUpY = 1f
                nUpZ = 0f
            } else {
                gripX = activeNozzleHandX
                gripY = activeNozzleHandY
                gripZ = activeNozzleHandZ
                aimX = activeNozzleAimX
                aimY = activeNozzleAimY
                aimZ = activeNozzleAimZ
                val aLen = sqrt(aimX * aimX + aimY * aimY + aimZ * aimZ).coerceAtLeast(0.001f)
                aimX /= aLen; aimY /= aLen; aimZ /= aLen
                nUpX = activeNozzleUpX
                nUpY = activeNozzleUpY
                nUpZ = activeNozzleUpZ
            }
            // Orthonormalize nozzle up vector perpendicular to aim direction
            val upDotAim = nUpX * aimX + nUpY * aimY + nUpZ * aimZ
            nUpX -= aimX * upDotAim
            nUpY -= aimY * upDotAim
            nUpZ -= aimZ * upDotAim
            val nUpLen = sqrt(nUpX * nUpX + nUpY * nUpY + nUpZ * nUpZ).coerceAtLeast(0.001f)
            nUpX /= nUpLen; nUpY /= nUpLen; nUpZ /= nUpLen

            // 4. Multi-Part Sculpted 3D Fuel Nozzle sized around exact RightHand palm pocket (zero finger/thumb clipping!)
            val bootR = if (refuel.selectedFuelType == FuelType.DIESEL) 0.94f else 0.10f
            val bootG = if (refuel.selectedFuelType == FuelType.DIESEL) 0.68f else 0.78f
            val bootB = if (refuel.selectedFuelType == FuelType.DIESEL) 0.12f else 0.34f

            // Bottom brass swivel nut where rubber hose terminates continuously (below little finger)
            val swivelX = gripX - nUpX * 0.104f - aimX * 0.014f
            val swivelY = gripY - nUpY * 0.104f - aimY * 0.014f
            val swivelZ = gripZ - nUpZ * 0.104f - aimZ * 0.014f

            // Handle bottom -> handle top (passes cleanly inside cupped palm pocket; clears dorsal hand!)
            val hBotX = gripX - nUpX * 0.088f - aimX * 0.010f
            val hBotY = gripY - nUpY * 0.088f - aimY * 0.010f
            val hBotZ = gripZ - nUpZ * 0.088f - aimZ * 0.010f
            val hTopX = gripX + nUpX * 0.096f + aimX * 0.012f
            val hTopY = gripY + nUpY * 0.096f + aimY * 0.012f
            val hTopZ = gripZ + nUpZ * 0.096f + aimZ * 0.012f

            // Brass swivel coupler at base of handle
            emitTubeSegment(
                swivelX - nUpX * 0.024f, swivelY - nUpY * 0.024f, swivelZ - nUpZ * 0.024f,
                hBotX, hBotY, hBotZ,
                0.022f, 0.024f, 0.78f, 0.65f, 0.30f, sides = 8, capEnds = true
            )
            // Textured dark pistol grip handle (centered inside palm pocket, 19mm radius -> zero back-of-hand poke!)
            emitTubeSegment(
                hBotX, hBotY, hBotZ,
                hTopX, hTopY, hTopZ,
                0.018f, 0.019f, 0.12f, 0.13f, 0.15f, sides = 8, capEnds = true
            )
            // Trigger lever positioned naturally under fingers (aim +0.036..+0.048) & front guard strictly clear of fingertips (+0.108..+0.118)!
            val trigBotX = gripX - nUpX * 0.048f + aimX * 0.036f
            val trigBotY = gripY - nUpY * 0.048f + aimY * 0.036f
            val trigBotZ = gripZ - nUpZ * 0.048f + aimZ * 0.036f
            val trigTopX = gripX + nUpX * 0.068f + aimX * 0.048f
            val trigTopY = gripY + nUpY * 0.068f + aimY * 0.048f
            val trigTopZ = gripZ + nUpZ * 0.068f + aimZ * 0.048f
            emitTubeSegment(
                trigBotX, trigBotY, trigBotZ,
                trigTopX, trigTopY, trigTopZ,
                0.007f, 0.007f, 0.76f, 0.80f, 0.85f, sides = 6
            )
            val guardBotX = gripX - nUpX * 0.084f + aimX * 0.108f
            val guardBotY = gripY - nUpY * 0.084f + aimY * 0.108f
            val guardBotZ = gripZ - nUpZ * 0.084f + aimZ * 0.108f
            val guardTopX = gripX + nUpX * 0.092f + aimX * 0.118f
            val guardTopY = gripY + nUpY * 0.092f + aimY * 0.118f
            val guardTopZ = gripZ + nUpZ * 0.092f + aimZ * 0.118f
            emitTubeSegment(
                hBotX, hBotY, hBotZ,
                guardBotX, guardBotY, guardBotZ,
                0.008f, 0.008f, 0.15f, 0.16f, 0.18f, sides = 6
            )
            emitTubeSegment(
                guardBotX, guardBotY, guardBotZ,
                guardTopX, guardTopY, guardTopZ,
                0.008f, 0.008f, 0.15f, 0.16f, 0.18f, sides = 6
            )

            // Color-coded upper valve body boot raised cleanly to nUp = +0.106m (zero thumb/finger clipping!)
            val bodyRearX = gripX + nUpX * 0.106f - aimX * 0.034f
            val bodyRearY = gripY + nUpY * 0.106f - aimY * 0.034f
            val bodyRearZ = gripZ + nUpZ * 0.106f - aimZ * 0.034f
            val bodyFrontX = gripX + nUpX * 0.106f + aimX * 0.132f
            val bodyFrontY = gripY + nUpY * 0.106f + aimY * 0.132f
            val bodyFrontZ = gripZ + nUpZ * 0.106f + aimZ * 0.132f
            emitTubeSegment(
                bodyRearX, bodyRearY, bodyRearZ,
                bodyFrontX, bodyFrontY, bodyFrontZ,
                0.030f, 0.028f, bootR, bootG, bootB, sides = 8, capEnds = true
            )

            // Rubber splash-guard bellows collar at base of chrome spout
            val collarEndX = bodyFrontX + aimX * 0.036f - nUpX * 0.010f
            val collarEndY = bodyFrontY + aimY * 0.036f - nUpY * 0.010f
            val collarEndZ = bodyFrontZ + aimZ * 0.036f - nUpZ * 0.010f
            emitTubeSegment(
                bodyFrontX, bodyFrontY, bodyFrontZ,
                collarEndX, collarEndY, collarEndZ,
                0.024f, 0.018f, 0.13f, 0.14f, 0.16f, sides = 8
            )

            // Angled polished chrome fuel spout extending to exact P_tip = grip + aim * 0.355 + nUp * 0.055
            // Passes dead-center through the bus fuel tank hole rim and enters 8.0cm inside while hand stays >15cm outside!
            val spoutTipX = gripX + aimX * 0.355f + nUpX * 0.055f
            val spoutTipY = gripY + aimY * 0.355f + nUpY * 0.055f
            val spoutTipZ = gripZ + aimZ * 0.355f + nUpZ * 0.055f
            emitTubeSegment(
                collarEndX, collarEndY, collarEndZ,
                spoutTipX, spoutTipY, spoutTipZ,
                0.014f, 0.012f, 0.84f, 0.87f, 0.91f, sides = 8, capEnds = true
            )

            // 5. Collision-Free Dynamic Rubber Fuel Hose (Pump Side Swivel -> Nozzle Swivel)
            // Uses a 20-segment smooth Bezier spline + 3 iterative obstacle-clearance & Laplacian smoothing passes
            // keeping the hose strictly outside the worker's body/legs, bus side wall, dispenser body, and floor!
            val p0x = sx; val p0y = sy - 0.060f; val p0z = sz
            val p3x = swivelX; val p3y = swivelY; val p3z = swivelZ
            val span = sqrt((p3x - p0x) * (p3x - p0x) + (p3y - p0y) * (p3y - p0y) + (p3z - p0z) * (p3z - p0z))
            val slack = (3.35f - span).coerceIn(0.16f, 2.20f)

            // P1 exits cleanly outward & downward from pump side swivel manifold
            val p1x = p0x + outX * 0.12f
            val p1y = (p0y - (0.46f + slack * 0.36f)).coerceAtLeast(refuel.activeStationBaseY + 0.12f)
            val p1z = p0z + outZ * 0.12f

            // P2 approaches smoothly from underneath the nozzle handle swivel, biased slightly toward open aisle
            val toPumpDx = p0x - p3x
            val toPumpDz = p0z - p3z
            val toPumpLen = sqrt(toPumpDx * toPumpDx + toPumpDz * toPumpDz).coerceAtLeast(0.05f)
            val p2x = p3x - nUpX * (0.28f + slack * 0.12f) + (toPumpDx / toPumpLen) * 0.10f
            val p2y = (p3y - nUpY * (0.28f + slack * 0.12f) - (0.18f + slack * 0.22f)).coerceAtLeast(refuel.activeStationBaseY + 0.10f)
            val p2z = p3z - nUpZ * (0.28f + slack * 0.12f) + (toPumpDz / toPumpLen) * 0.10f

            val segments = 20
            val hxPts = hosePtsX
            val hyPts = hosePtsY
            val hzPts = hosePtsZ
            val minFloorY = refuel.activeStationBaseY + 0.060f

            for (seg in 0..segments) {
                val t = seg.toFloat() / segments
                val omt = 1f - t
                val b0 = omt * omt * omt
                val b1 = 3f * omt * omt * t
                val b2 = 3f * omt * t * t
                val b3 = t * t * t
                hxPts[seg] = b0 * p0x + b1 * p1x + b2 * p2x + b3 * p3x
                hyPts[seg] = (b0 * p0y + b1 * p1y + b2 * p2y + b3 * p3y).coerceAtLeast(minFloorY)
                hzPts[seg] = b0 * p0z + b1 * p1z + b2 * p2z + b3 * p3z
            }

            // Active worker capsule (if any worker is holding the nozzle)
            var activeWkrX = 0f
            var activeWkrY = 0f
            var activeWkrZ = 0f
            var hasActiveWkr = false
            for (wi in refuel.activeWorkers.indices) {
                val w = refuel.activeWorkers[wi]
                if (w.holdingNozzle) {
                    activeWkrX = w.x; activeWkrY = w.y; activeWkrZ = w.z
                    hasActiveWkr = true
                    break
                }
            }

            // Bus side wall plane parameters for bus-body clearance
            val bPosH = state.busPos
            val bYawRadH = state.busHeadingRad
            val bFwdXH = sin(bYawRadH)
            val bFwdZH = cos(bYawRadH)
            val bRightXH = bFwdZH
            val bRightZH = -bFwdXH
            val wallSideH = refuel.fuelDoorSideSign
            val wallOutXH = bRightXH * wallSideH
            val wallOutZH = bRightZH * wallSideH
            val minBusOutDist = ThrissurFuelStationSystem.BUS_SIDE_WALL_X + 0.075f

            val dispLxH = refuel.activeDispenserLocalX
            val dispLzH = refuel.activeDispenserLocalZ
            val stCxH = refuel.activeStationCx
            val stCzH = refuel.activeStationCz

            // 3 iterative projection + gentle smoothing passes (endpoints 0 and segments remain pinned!)
            for (pass in 0 until 3) {
                for (seg in 1 until segments) {
                    var px = hxPts[seg]
                    var py = hyPts[seg]
                    var pz = hzPts[seg]

                    // A. Push outside active worker torso / hip / legs capsule (r = 0.30m) toward pump side
                    if (hasActiveWkr && py < activeWkrY + 1.56f) {
                        val wdx = px - activeWkrX
                        val wdz = pz - activeWkrZ
                        val wDist = sqrt(wdx * wdx + wdz * wdz)
                        val minWkrR = 0.30f
                        if (wDist < minWkrR) {
                            val pushX: Float
                            val pushZ: Float
                            if (wDist > 0.02f) {
                                pushX = wdx / wDist
                                pushZ = wdz / wDist
                            } else {
                                pushX = toPumpDx / toPumpLen
                                pushZ = toPumpDz / toPumpLen
                            }
                            px = activeWkrX + pushX * minWkrR
                            pz = activeWkrZ + pushZ * minWkrR
                        }
                    }

                    // B. Push strictly outside bus exterior side wall (never clips bus body or fuel door!)
                    val bdx = px - bPosH.x
                    val bdz = pz - bPosH.z
                    val bLong = bdx * bFwdXH + bdz * bFwdZH
                    if (abs(bLong) < 6.15f && py < bPosH.y + 3.65f) {
                        val bOut = bdx * wallOutXH + bdz * wallOutZH
                        if (bOut > -1.35f && bOut < minBusOutDist) {
                            val corr = minBusOutDist - bOut
                            px += wallOutXH * corr
                            pz += wallOutZH * corr
                        }
                    }

                    // C. Push strictly outside active fuel dispenser chassis box
                    if (seg >= 2 && py < refuel.activeStationBaseY + 1.92f) {
                        val sdx = px - stCxH
                        val sdz = pz - stCzH
                        val slx = sdx * stCos + sdz * stSin
                        val slz = -sdx * stSin + sdz * stCos
                        val relDispX = slx - dispLxH
                        val relDispZ = slz - dispLzH
                        if (abs(relDispX) < 0.56f && abs(relDispZ) < 0.34f) {
                            val targetRelX = sideSign * 0.58f
                            val deltaLx = targetRelX - relDispX
                            px += deltaLx * stCos
                            pz += deltaLx * stSin
                        }
                    }

                    // D. Keep above forecourt concrete floor
                    if (py < minFloorY) py = minFloorY

                    hxPts[seg] = px
                    hyPts[seg] = py
                    hzPts[seg] = pz
                }

                // Gentle Laplacian smoothing on interior vertices so clearance curves stay natural & kink-free
                if (pass < 2) {
                    for (seg in 1 until segments) {
                        hxPts[seg] = hxPts[seg] * 0.52f + (hxPts[seg - 1] + hxPts[seg + 1]) * 0.24f
                        hyPts[seg] = (hyPts[seg] * 0.52f + (hyPts[seg - 1] + hyPts[seg + 1]) * 0.24f).coerceAtLeast(minFloorY)
                        hzPts[seg] = hzPts[seg] * 0.52f + (hzPts[seg - 1] + hzPts[seg + 1]) * 0.24f
                    }
                }
            }

            val isFlowing = (refuel.phase == RefuelPhase.FUELING_IN_PROGRESS)
            for (seg in 1..segments) {
                val t = seg.toFloat() / segments
                val flowPulse = if (isFlowing) {
                    0.0014f * sin(state.simTimeSec * 16f - t * 14f)
                } else {
                    0f
                }
                val rHose = 0.022f + flowPulse
                emitTubeSegment(
                    hxPts[seg - 1], hyPts[seg - 1], hzPts[seg - 1],
                    hxPts[seg], hyPts[seg], hzPts[seg],
                    rHose, rHose, 0.10f, 0.11f, 0.13f, sides = 8
                )
            }
        }

        if (cursor > 0) {
            hoseDynamicBuf.clear()
            hoseDynamicBuf.put(hoseDynamicFloats, 0, cursor)
            hoseDynamicBuf.position(0)
            val dynVbo = uploadOrphanedDynamicColorVbo(hoseDynamicBuf, cursor * 4)
            drawStaticColorVbo(
                vbo = dynVbo,
                vertexCount = cursor / 8,
                camEye = camEye,
                right = right,
                up = up,
                fwd = fwd,
                projScaleX = projScaleX,
                projScaleY = projScaleY,
                depthA = depthA,
                depthB = depthB
            )
        }

        // 3. Render Live Glowing Backlit 3D Digital LED Fuel Dispenser Pump Meter directly on the active 3D pump!
        if (refuel.stationId.isNotEmpty()) {
            val stDx = refuel.activeStationCx - camEye.x
            val stDz = refuel.activeStationCz - camEye.z
            if (stDx * stDx + stDz * stDz <= 90f * 90f) {
                drawLive3DPumpMeterOnDispenser(
                    refuel = refuel,
                    simTimeSec = state.simTimeSec,
                    camEye = camEye,
                    right = right,
                    up = up,
                    fwd = fwd,
                    projScaleX = projScaleX,
                    projScaleY = projScaleY,
                    depthA = depthA,
                    depthB = depthB
                )
            }
        }
    }

    private fun drawLive3DPumpMeterOnDispenser(
        refuel: RefuelLiveState,
        simTimeSec: Float,
        camEye: Vec3,
        right: Vec3,
        up: Vec3,
        fwd: Vec3,
        projScaleX: Float,
        projScaleY: Float,
        depthA: Float,
        depthB: Float
    ) {
        val litBucket = (refuel.dispensedLiters * 25f).toInt()
        val pulse = if (refuel.phase == RefuelPhase.FUELING_IN_PROGRESS) ((simTimeSec * 4f).toInt() and 1) else 0
        val meterKeyHash = (refuel.selectedFuelType.ordinal shl 24) or
            (refuel.phase.ordinal shl 18) or
            ((litBucket and 0x1FFFF) shl 1) or
            (pulse and 1)
        if (pumpMeterTexId == 0 || meterKeyHash != lastPumpMeterKeyHash) {
            updatePumpMeterTexture(refuel, pulse == 1)
            lastPumpMeterKeyHash = meterKeyHash
        }
        if (pumpMeterTexId == 0 || signboardProg == 0) return

        val cosY = refuel.activeStationCosYaw
        val sinY = refuel.activeStationSinYaw
        val stCx = refuel.activeStationCx
        val stCy = refuel.activeStationBaseY
        val stCz = refuel.activeStationCz
        val dispX = refuel.activeDispenserLocalX
        val dispZ = refuel.activeDispenserLocalZ

        // EXACT GLB Pump_Front built-in LCD cavity bounds (Indian_Fuel_Station.glb), zero heap allocations
        val yBot = stCy + 1.195f
        val yTop = stCy + 1.627f
        val halfW = 0.326f
        val zFace = 0.247f

        GLES30.glUseProgram(signboardProg)
        setCameraUniforms(signboardCamLocs, camEye, right, up, fwd, projScaleX, projScaleY, depthA, depthB)
        GLES30.glUniform1i(uSignTexLoc, 0)
        GLES30.glUniform1f(uSignBiasLoc, -0.008f)
        GLES30.glActiveTexture(GLES30.GL_TEXTURE0)
        GLES30.glBindTexture(GLES30.GL_TEXTURE_2D, pumpMeterTexId)

        val stride = 5 * 4
        for (faceIdx in 0 until 2) {
            val lx0: Float
            val lx1: Float
            val lz: Float
            if (faceIdx == 0) {
                lx0 = dispX - halfW; lx1 = dispX + halfW; lz = dispZ - zFace
            } else {
                lx0 = dispX + halfW; lx1 = dispX - halfW; lz = dispZ + zFace
            }
            val x0 = stCx + lx0 * cosY - lz * sinY
            val z0 = stCz + lx0 * sinY + lz * cosY
            val x1 = stCx + lx1 * cosY - lz * sinY
            val z1 = stCz + lx1 * sinY + lz * cosY

            var c = 0
            // Triangle 1: v0, v1, v2
            signboardQuadFloats[c++] = x0; signboardQuadFloats[c++] = yBot; signboardQuadFloats[c++] = z0; signboardQuadFloats[c++] = 0f; signboardQuadFloats[c++] = 1f
            signboardQuadFloats[c++] = x1; signboardQuadFloats[c++] = yBot; signboardQuadFloats[c++] = z1; signboardQuadFloats[c++] = 1f; signboardQuadFloats[c++] = 1f
            signboardQuadFloats[c++] = x1; signboardQuadFloats[c++] = yTop; signboardQuadFloats[c++] = z1; signboardQuadFloats[c++] = 1f; signboardQuadFloats[c++] = 0f
            // Triangle 2: v0, v2, v3
            signboardQuadFloats[c++] = x0; signboardQuadFloats[c++] = yBot; signboardQuadFloats[c++] = z0; signboardQuadFloats[c++] = 0f; signboardQuadFloats[c++] = 1f
            signboardQuadFloats[c++] = x1; signboardQuadFloats[c++] = yTop; signboardQuadFloats[c++] = z1; signboardQuadFloats[c++] = 1f; signboardQuadFloats[c++] = 0f
            signboardQuadFloats[c++] = x0; signboardQuadFloats[c++] = yTop; signboardQuadFloats[c++] = z0; signboardQuadFloats[c++] = 0f; signboardQuadFloats[c++] = 0f

            signboardQuadBuf.clear()
            signboardQuadBuf.put(signboardQuadFloats, 0, c)
            signboardQuadBuf.position(0)
            GLES30.glBindBuffer(GLES30.GL_ARRAY_BUFFER, signboardDynamicVbo)
            val bytes = c * 4
            if (bytes <= signboardVboCapacityBytes) {
                GLES30.glBufferSubData(GLES30.GL_ARRAY_BUFFER, 0, bytes, signboardQuadBuf)
            } else {
                signboardVboCapacityBytes = bytes
                GLES30.glBufferData(GLES30.GL_ARRAY_BUFFER, bytes, signboardQuadBuf, GLES30.GL_STREAM_DRAW)
            }
            GLES30.glEnableVertexAttribArray(0)
            GLES30.glVertexAttribPointer(0, 3, GLES30.GL_FLOAT, false, stride, 0)
            GLES30.glEnableVertexAttribArray(1)
            GLES30.glVertexAttribPointer(1, 2, GLES30.GL_FLOAT, false, stride, 3 * 4)
            GLES30.glDrawArrays(GLES30.GL_TRIANGLES, 0, 6)
        }

        GLES30.glDisableVertexAttribArray(0)
        GLES30.glDisableVertexAttribArray(1)
        GLES30.glBindBuffer(GLES30.GL_ARRAY_BUFFER, 0)
        GLES30.glBindTexture(GLES30.GL_TEXTURE_2D, 0)
    }

    private fun updatePumpMeterTexture(refuel: RefuelLiveState, pulseOn: Boolean) {
        val bmp = pumpMeterBitmap ?: Bitmap.createBitmap(
            FuelStationPremiumSignageBaker.PUMP_METER_W,
            FuelStationPremiumSignageBaker.PUMP_METER_H,
            Bitmap.Config.ARGB_8888
        ).also {
            pumpMeterBitmap = it
            pumpMeterCanvas = Canvas(it)
        }

        FuelStationPremiumSignageBaker.renderLivePumpMeter(bmp, refuel, pulseOn)

        if (pumpMeterTexId == 0) {
            val ids = IntArray(1)
            GLES30.glGenTextures(1, ids, 0)
            pumpMeterTexId = ids[0]
            if (pumpMeterTexId != 0) {
                GLES30.glBindTexture(GLES30.GL_TEXTURE_2D, pumpMeterTexId)
                GLES30.glTexParameteri(GLES30.GL_TEXTURE_2D, GLES30.GL_TEXTURE_MIN_FILTER, GLES30.GL_LINEAR_MIPMAP_LINEAR)
                GLES30.glTexParameteri(GLES30.GL_TEXTURE_2D, GLES30.GL_TEXTURE_MAG_FILTER, GLES30.GL_LINEAR)
                GLES30.glTexParameteri(GLES30.GL_TEXTURE_2D, GLES30.GL_TEXTURE_WRAP_S, GLES30.GL_CLAMP_TO_EDGE)
                GLES30.glTexParameteri(GLES30.GL_TEXTURE_2D, GLES30.GL_TEXTURE_WRAP_T, GLES30.GL_CLAMP_TO_EDGE)
                GLUtils.texImage2D(GLES30.GL_TEXTURE_2D, 0, bmp, 0)
                GLES30.glGenerateMipmap(GLES30.GL_TEXTURE_2D)
                GLES30.glBindTexture(GLES30.GL_TEXTURE_2D, 0)
            }
        } else {
            GLES30.glBindTexture(GLES30.GL_TEXTURE_2D, pumpMeterTexId)
            GLUtils.texSubImage2D(GLES30.GL_TEXTURE_2D, 0, 0, 0, bmp)
            GLES30.glGenerateMipmap(GLES30.GL_TEXTURE_2D)
            GLES30.glBindTexture(GLES30.GL_TEXTURE_2D, 0)
        }
    }

    private fun drawShoranurRailwayTracksAndTrains(
        simTimeSec: Float,
        camEye: Vec3,
        right: Vec3,
        up: Vec3,
        fwd: Vec3,
        projScaleX: Float,
        projScaleY: Float,
        depthA: Float,
        depthB: Float
    ) {
        val inShoranurView = camEye.x in -520f..560f && camEye.z in -580f..3750f
        val inOllurRobView = camEye.x in 520f..1450f && camEye.z in -1820f..-1020f
        val inMuthuvaraLcView = camEye.x in -1180f..40f && camEye.z in 240f..980f
        if (!inShoranurView && !inOllurRobView && !inMuthuvaraLcView) return

        GLES30.glDisable(GLES30.GL_BLEND)
        GLES30.glUseProgram(instancedGDriveProg)
        setCameraUniforms(instancedCamLocs, camEye, right, up, fwd, projScaleX, projScaleY, depthA, depthB)

        GLES30.glActiveTexture(GLES30.GL_TEXTURE0)
        GLES30.glBindTexture(GLES30.GL_TEXTURE_2D_ARRAY, shoranurRailwayAtlasTexArrayId)
        GLES30.glUniform1i(uInstTexArrayLoc, 0)

        val vertStride = 9 * 4
        val instStride = 6 * 4

        fun drawInstancedModel(gm: GpuInstancedModel, instanceCount: Int) {
            if (instanceCount <= 0 || gm.indexCount <= 0) return
            GLES30.glBindBuffer(GLES30.GL_ARRAY_BUFFER, gm.vboId)
            GLES30.glEnableVertexAttribArray(0)
            GLES30.glVertexAttribPointer(0, 3, GLES30.GL_FLOAT, false, vertStride, 0)
            GLES30.glVertexAttribDivisor(0, 0)

            GLES30.glEnableVertexAttribArray(1)
            GLES30.glVertexAttribPointer(1, 3, GLES30.GL_FLOAT, false, vertStride, 3 * 4)
            GLES30.glVertexAttribDivisor(1, 0)

            GLES30.glEnableVertexAttribArray(2)
            GLES30.glVertexAttribPointer(2, 3, GLES30.GL_FLOAT, false, vertStride, 6 * 4)
            GLES30.glVertexAttribDivisor(2, 0)

            GLES30.glBindBuffer(GLES30.GL_ARRAY_BUFFER, gm.instanceVboId)
            GLES30.glEnableVertexAttribArray(3)
            GLES30.glVertexAttribPointer(3, 3, GLES30.GL_FLOAT, false, instStride, 0)
            GLES30.glVertexAttribDivisor(3, 1)

            GLES30.glEnableVertexAttribArray(4)
            GLES30.glVertexAttribPointer(4, 2, GLES30.GL_FLOAT, false, instStride, 3 * 4)
            GLES30.glVertexAttribDivisor(4, 1)

            GLES30.glEnableVertexAttribArray(5)
            GLES30.glVertexAttribPointer(5, 1, GLES30.GL_FLOAT, false, instStride, 5 * 4)
            GLES30.glVertexAttribDivisor(5, 1)

            GLES30.glBindBuffer(GLES30.GL_ELEMENT_ARRAY_BUFFER, gm.iboId)
            GLES30.glDrawElementsInstanced(
                GLES30.GL_TRIANGLES,
                gm.indexCount,
                GLES30.GL_UNSIGNED_SHORT,
                0,
                instanceCount
            )
            frameDrawCalls++
            frameLandmarkDraws++
            frameTriangles += (gm.indexCount / 3) * instanceCount
        }

        // 1. Static broad-gauge 2-track corridor tiles (`track_indian`) — Spatial Chunk Culled!
        gpuRailwayStaticTrack?.let { trackGm ->
            if (trackGm.chunks.isNotEmpty() && trackGm.indexCount > 0) {
                var bound = false
                val ex = camEye.x; val ez = camEye.z
                val fx = fwd.x; val fz = fwd.z
                val rx = right.x; val rz = right.z
                for (cIdx in 0 until trackGm.chunks.size) {
                    val c = trackGm.chunks[cIdx]
                    val dx = c.centerX - ex; val dz = c.centerZ - ez
                    val lim = trackGm.maxDrawDist + c.radius
                    if (dx * dx + dz * dz > lim * lim) continue
                    val camZ = dx * fx + dz * fz
                    if (camZ < -(c.radius + 25f)) continue
                    val camX = abs(dx * rx + dz * rz)
                    if (camZ > 0f && camX > camZ * 1.42f + c.radius + 28f) continue
                    if (!bound) {
                        bound = true
                        GLES30.glBindBuffer(GLES30.GL_ARRAY_BUFFER, trackGm.vboId)
                        GLES30.glEnableVertexAttribArray(0); GLES30.glVertexAttribPointer(0, 3, GLES30.GL_FLOAT, false, vertStride, 0); GLES30.glVertexAttribDivisor(0, 0)
                        GLES30.glEnableVertexAttribArray(1); GLES30.glVertexAttribPointer(1, 3, GLES30.GL_FLOAT, false, vertStride, 3 * 4); GLES30.glVertexAttribDivisor(1, 0)
                        GLES30.glEnableVertexAttribArray(2); GLES30.glVertexAttribPointer(2, 3, GLES30.GL_FLOAT, false, vertStride, 6 * 4); GLES30.glVertexAttribDivisor(2, 0)
                        GLES30.glBindBuffer(GLES30.GL_ARRAY_BUFFER, trackGm.instanceVboId)
                        GLES30.glEnableVertexAttribArray(3); GLES30.glVertexAttribDivisor(3, 1)
                        GLES30.glEnableVertexAttribArray(4); GLES30.glVertexAttribDivisor(4, 1)
                        GLES30.glEnableVertexAttribArray(5); GLES30.glVertexAttribDivisor(5, 1)
                        GLES30.glBindBuffer(GLES30.GL_ELEMENT_ARRAY_BUFFER, trackGm.iboId)
                    }
                    val byteOff = c.firstVertex * instStride
                    GLES30.glVertexAttribPointer(3, 3, GLES30.GL_FLOAT, false, instStride, byteOff)
                    GLES30.glVertexAttribPointer(4, 2, GLES30.GL_FLOAT, false, instStride, byteOff + 3 * 4)
                    GLES30.glVertexAttribPointer(5, 1, GLES30.GL_FLOAT, false, instStride, byteOff + 5 * 4)
                    GLES30.glDrawElementsInstanced(GLES30.GL_TRIANGLES, trackGm.indexCount, GLES30.GL_UNSIGNED_SHORT, 0, c.vertexCount)
                    frameDrawCalls++
                    frameLandmarkDraws++
                    frameTriangles += (trackGm.indexCount / 3) * c.vertexCount
                }
            }
        }

        // 2. Animated 2-track trains:
        //    Track 1 (Northbound Thrissur -> Shoranur): WAG-9 + 7x Coach 1
        //    Track 2 (Southbound Shoranur -> Thrissur): WAG-9 + 7x Coach 2
        trainInstancesScratch.clear()
        ShoranurRailwaySystem.appendAnimatedTrainInstances(simTimeSec, trainInstancesScratch)

        for (mIdx in railwayDynamicModelIds.indices) {
            val mId = railwayDynamicModelIds[mIdx]
            val gm = gpuRailwayDynamicModels[mId] ?: continue
            var count = 0
            for (i in 0 until trainInstancesScratch.size) {
                val ins = trainInstancesScratch[i]
                if (ins.modelIndex != mId) continue
                val base = count * 6
                if (base + 6 > trainInstFloatsScratch.size) break
                trainInstFloatsScratch[base] = ins.cx
                trainInstFloatsScratch[base + 1] = ins.baseY
                trainInstFloatsScratch[base + 2] = ins.cz
                trainInstFloatsScratch[base + 3] = ins.yawRad
                trainInstFloatsScratch[base + 4] = ins.scale
                trainInstFloatsScratch[base + 5] = ins.pitchRad
                count++
            }
            if (count > 0) {
                trainInstBuf.clear()
                trainInstBuf.put(trainInstFloatsScratch, 0, count * 6)
                trainInstBuf.position(0)
                GLES30.glBindBuffer(GLES30.GL_ARRAY_BUFFER, gm.instanceVboId)
                GLES30.glBufferData(GLES30.GL_ARRAY_BUFFER, count * 6 * 4, trainInstBuf, GLES30.GL_STREAM_DRAW)
                drawInstancedModel(gm, count)
            }
        }

        GLES30.glVertexAttribDivisor(3, 0)
        GLES30.glVertexAttribDivisor(4, 0)
        GLES30.glVertexAttribDivisor(5, 0)
        GLES30.glDisableVertexAttribArray(0)
        GLES30.glDisableVertexAttribArray(1)
        GLES30.glDisableVertexAttribArray(2)
        GLES30.glDisableVertexAttribArray(3)
        GLES30.glDisableVertexAttribArray(4)
        GLES30.glDisableVertexAttribArray(5)
        GLES30.glVertexAttrib1f(5, 0.0f)
        GLES30.glBindBuffer(GLES30.GL_ELEMENT_ARRAY_BUFFER, 0)
        GLES30.glBindBuffer(GLES30.GL_ARRAY_BUFFER, 0)
        GLES30.glBindTexture(GLES30.GL_TEXTURE_2D_ARRAY, 0)
        GLES30.glEnable(GLES30.GL_BLEND)
    }

    private fun drawTexturedSignboards3D(
        camEye: Vec3,
        right: Vec3,
        up: Vec3,
        fwd: Vec3,
        projScaleX: Float,
        projScaleY: Float,
        depthA: Float,
        depthB: Float
    ) {
        GLES30.glUseProgram(signboardProg)
        setCameraUniforms(signboardCamLocs, camEye, right, up, fwd, projScaleX, projScaleY, depthA, depthB)
        GLES30.glUniform1i(uSignTexLoc, 0)
        GLES30.glActiveTexture(GLES30.GL_TEXTURE0)

        GLES30.glEnable(GLES30.GL_POLYGON_OFFSET_FILL)
        GLES30.glPolygonOffset(-1.5f, -2.0f)

        val maxDistSq = 280f * 280f
        val stride = 5 * 4
        var uploadsThisFrame = 0

        // Amortized background pre-warm of 1 signboard texture per frame until all PWD/landmark signs are resident in VRAM
        if (signboardPrewarmIndex < signboardEntries.size) {
            val pwSpec = signboardEntries[signboardPrewarmIndex++].spec
            if (signboardTexIds[pwSpec.cacheKey] == null) {
                getOrUploadSignboardTexture(pwSpec, isBack = false)
                uploadsThisFrame++
            }
        }

        for (i in 0 until signboardEntries.size) {
            val entry = signboardEntries[i]
            val dx = entry.cx - camEye.x
            val dy = entry.cy - camEye.y
            val dz = entry.cz - camEye.z
            val distSq = dx * dx + dz * dz
            if (distSq > maxDistSq) continue
            val camZ = dx * fwd.x + dy * fwd.y + dz * fwd.z
            if (camZ < -28f) continue
            val camX = abs(dx * right.x + dz * right.z)
            if (camZ > 0f && camX > camZ * 1.45f + 26f) continue

            // Determine whether camera is viewing the front or back of this signboard
            // Matches ThrissurSignboardRenderer.kt (det = c0 · (e1 × e2) < 0f is back)
            val dot = dx * entry.nx + dy * entry.ny + dz * entry.nz
            val isBack = dot < 0f
            if (isBack && !entry.spec.isDoubleSided) continue

            val texKey = if (isBack && entry.spec.renderBackBitmap != null) "${entry.spec.cacheKey}_BACK" else entry.spec.cacheKey
            val texId = signboardTexIds[texKey] ?: run {
                if (uploadsThisFrame >= 1) return@run 0
                uploadsThisFrame++
                getOrUploadSignboardTexture(entry.spec, isBack)
            }
            if (texId == 0) continue

            val v0 = if (isBack) entry.v1 else entry.v0
            val v1 = if (isBack) entry.v0 else entry.v1
            val v2 = if (isBack) entry.v3 else entry.v2
            val v3 = if (isBack) entry.v2 else entry.v3

            // Exact Sutherland-Hodgman near-plane clipping (cz >= 0.28f) with UV interpolation so
            // wide 40m rooftop signs & corrugated roofs NEVER disappear when straddling the camera plane!
            signClipInX[0] = v0.x; signClipInY[0] = v0.y; signClipInZ[0] = v0.z; signClipInU[0] = 0f; signClipInV[0] = 1f
            signClipInX[1] = v1.x; signClipInY[1] = v1.y; signClipInZ[1] = v1.z; signClipInU[1] = 1f; signClipInV[1] = 1f
            signClipInX[2] = v2.x; signClipInY[2] = v2.y; signClipInZ[2] = v2.z; signClipInU[2] = 1f; signClipInV[2] = 0f
            signClipInX[3] = v3.x; signClipInY[3] = v3.y; signClipInZ[3] = v3.z; signClipInU[3] = 0f; signClipInV[3] = 0f

            val clipNearZ = 0.28f
            var anyIn = false
            for (k in 0 until 4) {
                val czk = (signClipInX[k] - camEye.x) * fwd.x +
                    (signClipInY[k] - camEye.y) * fwd.y +
                    (signClipInZ[k] - camEye.z) * fwd.z
                signClipInCz[k] = czk
                if (czk >= clipNearZ) anyIn = true
            }
            if (!anyIn) continue

            var outCount = 0
            for (k in 0 until 4) {
                val prev = (k + 3) and 3
                val prevCz = signClipInCz[prev]
                val currCz = signClipInCz[k]
                val prevIn = prevCz >= clipNearZ
                val currIn = currCz >= clipNearZ
                if (prevIn != currIn) {
                    val t = ((clipNearZ - prevCz) / (currCz - prevCz)).coerceIn(0f, 1f)
                    signClipOutX[outCount] = signClipInX[prev] + (signClipInX[k] - signClipInX[prev]) * t
                    signClipOutY[outCount] = signClipInY[prev] + (signClipInY[k] - signClipInY[prev]) * t
                    signClipOutZ[outCount] = signClipInZ[prev] + (signClipInZ[k] - signClipInZ[prev]) * t
                    signClipOutU[outCount] = signClipInU[prev] + (signClipInU[k] - signClipInU[prev]) * t
                    signClipOutV[outCount] = signClipInV[prev] + (signClipInV[k] - signClipInV[prev]) * t
                    outCount++
                }
                if (currIn) {
                    signClipOutX[outCount] = signClipInX[k]
                    signClipOutY[outCount] = signClipInY[k]
                    signClipOutZ[outCount] = signClipInZ[k]
                    signClipOutU[outCount] = signClipInU[k]
                    signClipOutV[outCount] = signClipInV[k]
                    outCount++
                }
            }
            if (outCount < 3) continue

            val triCount = outCount - 2
            var fCursor = 0
            for (tIdx in 0 until triCount) {
                val i1 = tIdx + 1
                val i2 = tIdx + 2
                signboardQuadFloats[fCursor++] = signClipOutX[0]; signboardQuadFloats[fCursor++] = signClipOutY[0]; signboardQuadFloats[fCursor++] = signClipOutZ[0]
                signboardQuadFloats[fCursor++] = signClipOutU[0]; signboardQuadFloats[fCursor++] = signClipOutV[0]
                signboardQuadFloats[fCursor++] = signClipOutX[i1]; signboardQuadFloats[fCursor++] = signClipOutY[i1]; signboardQuadFloats[fCursor++] = signClipOutZ[i1]
                signboardQuadFloats[fCursor++] = signClipOutU[i1]; signboardQuadFloats[fCursor++] = signClipOutV[i1]
                signboardQuadFloats[fCursor++] = signClipOutX[i2]; signboardQuadFloats[fCursor++] = signClipOutY[i2]; signboardQuadFloats[fCursor++] = signClipOutZ[i2]
                signboardQuadFloats[fCursor++] = signClipOutU[i2]; signboardQuadFloats[fCursor++] = signClipOutV[i2]
            }

            signboardQuadBuf.clear()
            signboardQuadBuf.put(signboardQuadFloats, 0, fCursor)
            signboardQuadBuf.position(0)

            GLES30.glUniform1f(uSignBiasLoc, (entry.biasDist * 0.012f).coerceIn(-0.08f, 0.04f))
            GLES30.glBindTexture(GLES30.GL_TEXTURE_2D, texId)

            GLES30.glBindBuffer(GLES30.GL_ARRAY_BUFFER, signboardDynamicVbo)
            val signBytes = fCursor * 4
            if (signBytes <= signboardVboCapacityBytes) {
                GLES30.glBufferSubData(GLES30.GL_ARRAY_BUFFER, 0, signBytes, signboardQuadBuf)
            } else {
                signboardVboCapacityBytes = signBytes
                GLES30.glBufferData(GLES30.GL_ARRAY_BUFFER, signBytes, signboardQuadBuf, GLES30.GL_STREAM_DRAW)
            }
            GLES30.glEnableVertexAttribArray(0)
            GLES30.glVertexAttribPointer(0, 3, GLES30.GL_FLOAT, false, stride, 0)
            GLES30.glEnableVertexAttribArray(1)
            GLES30.glVertexAttribPointer(1, 2, GLES30.GL_FLOAT, false, stride, 3 * 4)

            GLES30.glDrawArrays(GLES30.GL_TRIANGLES, 0, triCount * 3)
            frameDrawCalls++
            frameSignboardDraws++
            frameTriangles += triCount
        }

        GLES30.glDisableVertexAttribArray(0)
        GLES30.glDisableVertexAttribArray(1)
        GLES30.glBindBuffer(GLES30.GL_ARRAY_BUFFER, 0)
        GLES30.glBindTexture(GLES30.GL_TEXTURE_2D, 0)
        GLES30.glDisable(GLES30.GL_POLYGON_OFFSET_FILL)
    }

    private fun getOrUploadSignboardTexture(spec: SignboardQuadSpec, isBack: Boolean): Int {
        val key = if (isBack && spec.renderBackBitmap != null) "${spec.cacheKey}_BACK" else spec.cacheKey
        signboardTexIds[key]?.let { return it }

        val bmp = SignboardTextureCache.getOrCreate(spec, isBack)
        GLES30.glGenTextures(1, oneTexScratch, 0)
        val tid = oneTexScratch[0]
        if (tid == 0) return 0

        GLES30.glBindTexture(GLES30.GL_TEXTURE_2D, tid)
        GLES30.glTexParameteri(GLES30.GL_TEXTURE_2D, GLES30.GL_TEXTURE_MIN_FILTER, GLES30.GL_LINEAR_MIPMAP_LINEAR)
        GLES30.glTexParameteri(GLES30.GL_TEXTURE_2D, GLES30.GL_TEXTURE_MAG_FILTER, GLES30.GL_LINEAR)
        GLES30.glTexParameteri(GLES30.GL_TEXTURE_2D, GLES30.GL_TEXTURE_WRAP_S, GLES30.GL_CLAMP_TO_EDGE)
        GLES30.glTexParameteri(GLES30.GL_TEXTURE_2D, GLES30.GL_TEXTURE_WRAP_T, GLES30.GL_CLAMP_TO_EDGE)
        GLUtils.texImage2D(GLES30.GL_TEXTURE_2D, 0, bmp, 0)
        GLES30.glGenerateMipmap(GLES30.GL_TEXTURE_2D)
        GLES30.glBindTexture(GLES30.GL_TEXTURE_2D, 0)

        signboardTexIds[key] = tid
        return tid
    }

    /**
     * Uploads the Hino RM2 3D Bus mesh ONCE into two static GPU VBOs (opaque coachwork + transparent glass),
     * completely eliminating the per-frame CPU loop over 30,000+ polygons and multi-MB glBufferData uploads!
     * Vertex layout (13 floats = 52 bytes):
     *   loc 0: aLocalPos   (vec3)
     *   loc 1: aLocalNorm  (vec3)
     *   loc 2: aBaseColor  (vec4)
     *   loc 3: aPartParams (vec3: partId, doorFlag [0=normal, 1=doorExt, 2=doorInt], gpuBias)
     */
    private fun ensureBusStaticVbos(mesh: List<HinoRealMeshPoly>) {
        if (builtBusMeshSize == mesh.size && busStaticOpaqueVbo != 0) return
        if (mesh.isEmpty()) return

        var opVerts = 0
        var glVerts = 0
        for (i in 0 until mesh.size) {
            val p = mesh[i]
            val verts = if (p.vertCount == 4) 6 else 3
            val isTrans = p.partId == 13 || p.alpha < 0.96f
            val mult = if (p.isDoorLeaf) 2 else 1
            if (isTrans) glVerts += verts * mult else opVerts += verts * mult
        }

        val ids = IntArray(2)
        if (busStaticOpaqueVbo == 0 || busStaticGlassVbo == 0) {
            GLES30.glGenBuffers(2, ids, 0)
            if (busStaticOpaqueVbo == 0) busStaticOpaqueVbo = ids[0]
            if (busStaticGlassVbo == 0) busStaticGlassVbo = ids[1]
        }

        fun uploadBusPass(vboId: Int, totalVerts: Int, wantTransparent: Boolean): Int {
            if (totalVerts <= 0) return 0
            val totalBytes = totalVerts * 13 * 4
            GLES30.glBindBuffer(GLES30.GL_ARRAY_BUFFER, vboId)
            GLES30.glBufferData(GLES30.GL_ARRAY_BUFFER, totalBytes, null, GLES30.GL_STATIC_DRAW)

            val chunkVerts = 2048
            val chunkFloats = FloatArray(chunkVerts * 13)
            val chunkBuf = ByteBuffer.allocateDirect(chunkFloats.size * 4)
                .order(ByteOrder.nativeOrder())
                .asFloatBuffer()
            var c = 0
            var byteOffset = 0

            fun flush() {
                if (c <= 0) return
                chunkBuf.clear()
                chunkBuf.put(chunkFloats, 0, c)
                chunkBuf.position(0)
                GLES30.glBufferSubData(GLES30.GL_ARRAY_BUFFER, byteOffset, c * 4, chunkBuf)
                byteOffset += c * 4
                c = 0
            }

            fun putVert(
                x: Float, y: Float, z: Float,
                nx: Float, ny: Float, nz: Float,
                r: Float, g: Float, b: Float, a: Float,
                pid: Float, doorFlag: Float, bias: Float
            ) {
                chunkFloats[c++] = x; chunkFloats[c++] = y; chunkFloats[c++] = z
                chunkFloats[c++] = nx; chunkFloats[c++] = ny; chunkFloats[c++] = nz
                chunkFloats[c++] = r; chunkFloats[c++] = g; chunkFloats[c++] = b; chunkFloats[c++] = a
                chunkFloats[c++] = pid; chunkFloats[c++] = doorFlag; chunkFloats[c++] = bias
            }

            fun emitPoly(p: HinoRealMeshPoly, doorFlag: Float, bias: Float, invertInterior: Boolean) {
                val needed = if (p.vertCount == 4) 6 * 13 else 3 * 13
                if (c + needed > chunkFloats.size) flush()
                val pidF = p.partId.toFloat()
                val nSign = if (invertInterior) -1f else 1f
                val useDarkInt = invertInterior && p.partId != 13
                val r0 = if (useDarkInt) 0.15f else p.r0; val g0 = if (useDarkInt) 0.17f else p.g0; val b0 = if (useDarkInt) 0.21f else p.b0
                val r1 = if (useDarkInt) 0.15f else p.r1; val g1 = if (useDarkInt) 0.17f else p.g1; val b1 = if (useDarkInt) 0.21f else p.b1
                val r2 = if (useDarkInt) 0.15f else p.r2; val g2 = if (useDarkInt) 0.17f else p.g2; val b2 = if (useDarkInt) 0.21f else p.b2
                val r3 = if (useDarkInt) 0.15f else p.r3; val g3 = if (useDarkInt) 0.17f else p.g3; val b3 = if (useDarkInt) 0.21f else p.b3
                val a = p.alpha

                putVert(p.x0, p.y0, p.z0, p.nx0 * nSign, p.ny0 * nSign, p.nz0 * nSign, r0, g0, b0, a, pidF, doorFlag, bias)
                putVert(p.x1, p.y1, p.z1, p.nx1 * nSign, p.ny1 * nSign, p.nz1 * nSign, r1, g1, b1, a, pidF, doorFlag, bias)
                putVert(p.x2, p.y2, p.z2, p.nx2 * nSign, p.ny2 * nSign, p.nz2 * nSign, r2, g2, b2, a, pidF, doorFlag, bias)
                if (p.vertCount == 4) {
                    putVert(p.x0, p.y0, p.z0, p.nx0 * nSign, p.ny0 * nSign, p.nz0 * nSign, r0, g0, b0, a, pidF, doorFlag, bias)
                    putVert(p.x2, p.y2, p.z2, p.nx2 * nSign, p.ny2 * nSign, p.nz2 * nSign, r2, g2, b2, a, pidF, doorFlag, bias)
                    putVert(p.x3, p.y3, p.z3, p.nx3 * nSign, p.ny3 * nSign, p.nz3 * nSign, r3, g3, b3, a, pidF, doorFlag, bias)
                }
            }

            for (i in 0 until mesh.size) {
                val p = mesh[i]
                val pid = p.partId
                val isTrans = pid == 13 || p.alpha < 0.96f
                if (isTrans != wantTransparent) continue
                val gpuBias = when {
                    pid in 1..5 -> -0.015f
                    pid == 13 -> -0.008f
                    p.cullMode == 2 -> 0.018f
                    else -> 0f
                }
                val dFlag = if (p.isDoorLeaf) 1.0f else 0.0f
                emitPoly(p, dFlag, gpuBias, invertInterior = false)
                if (p.isDoorLeaf) {
                    emitPoly(p, 2.0f, gpuBias + 0.005f, invertInterior = true)
                }
            }
            flush()
            return totalVerts
        }

        busStaticOpaqueVertCount = uploadBusPass(busStaticOpaqueVbo, opVerts, wantTransparent = false)
        busStaticGlassVertCount = uploadBusPass(busStaticGlassVbo, glVerts, wantTransparent = true)
        GLES30.glBindBuffer(GLES30.GL_ARRAY_BUFFER, 0)
        builtBusMeshSize = mesh.size
    }

    private fun uploadBusTexture2D(assetName: String): Int {
        val packed = com.bharatbussim.game.scenery.FastAssetReader.readAssetBuffer(
            context, assetName.removeSuffix(".png") + ".etc2"
        )
        if (packed != null) {
            val atlas = com.bharatbussim.game.scenery.SceneryCompressedTexHelper.deserializePrebakedTexArray(packed)
            if (atlas != null && atlas.layerCount == 1) {
                val tex = com.bharatbussim.game.scenery.SceneryCompressedTexHelper.uploadPrebakedCompressedTex2D(
                    atlas, maxSupportedAnisotropy.coerceIn(1f, 4f), GLES30.GL_CLAMP_TO_EDGE
                )
                if (tex != 0) return tex
            }
        }
        return try {
            val opts = BitmapFactory.Options().apply {
                inScaled = false
                inPremultiplied = false
            }
            val bmp = context.assets.open(assetName).use {
                BitmapFactory.decodeStream(it, null, opts)
            } ?: return 0
            uploadBitmapTexture2D(bmp)
        } catch (_: Throwable) {
            0
        }
    }

    private fun uploadBitmapTexture2D(bmp: android.graphics.Bitmap): Int {
        return try {
            val texIds = IntArray(1)
            GLES30.glGenTextures(1, texIds, 0)
            val tid = texIds[0]
            if (tid == 0) {
                bmp.recycle()
                return 0
            }

            GLES30.glBindTexture(GLES30.GL_TEXTURE_2D, tid)
            GLUtils.texImage2D(GLES30.GL_TEXTURE_2D, 0, bmp, 0)
            GLES30.glGenerateMipmap(GLES30.GL_TEXTURE_2D)
            GLES30.glTexParameteri(GLES30.GL_TEXTURE_2D, GLES30.GL_TEXTURE_MIN_FILTER, GLES30.GL_LINEAR_MIPMAP_LINEAR)
            GLES30.glTexParameteri(GLES30.GL_TEXTURE_2D, GLES30.GL_TEXTURE_MAG_FILTER, GLES30.GL_LINEAR)
            GLES30.glTexParameteri(GLES30.GL_TEXTURE_2D, GLES30.GL_TEXTURE_WRAP_S, GLES30.GL_CLAMP_TO_EDGE)
            GLES30.glTexParameteri(GLES30.GL_TEXTURE_2D, GLES30.GL_TEXTURE_WRAP_T, GLES30.GL_CLAMP_TO_EDGE)
            if (maxSupportedAnisotropy > 1.0f) {
                GLES30.glTexParameterf(
                    GLES30.GL_TEXTURE_2D,
                    GL_TEXTURE_MAX_ANISOTROPY_EXT,
                    maxSupportedAnisotropy.coerceAtMost(4.0f)
                )
            }
            GLES30.glBindTexture(GLES30.GL_TEXTURE_2D, 0)
            bmp.recycle()
            tid
        } catch (_: Throwable) {
            bmp.recycle()
            0
        }
    }

    private fun ensureBusIndexedVbos(mesh: HinoRealIndexedMesh) {
        if (builtBusIndexedVertCount == mesh.vertexCount && busIdxVbo != 0) return
        if (mesh.vertexCount <= 0) return

        if (busIdxVbo == 0 || busOpaqueCullIbo == 0 || busOpaqueDoubleIbo == 0 || busGlassIbo == 0) {
            val ids = IntArray(4)
            GLES30.glGenBuffers(4, ids, 0)
            if (busIdxVbo == 0) busIdxVbo = ids[0]
            if (busOpaqueCullIbo == 0) busOpaqueCullIbo = ids[1]
            if (busOpaqueDoubleIbo == 0) busOpaqueDoubleIbo = ids[2]
            if (busGlassIbo == 0) busGlassIbo = ids[3]
        }

        // Upload interleaved 16-float (64B stride) vertex buffer via 512 KB streaming staging buffer
        val totalFloats = mesh.vertexFloats.size
        GLES30.glBindBuffer(GLES30.GL_ARRAY_BUFFER, busIdxVbo)
        GLES30.glBufferData(GLES30.GL_ARRAY_BUFFER, totalFloats * 4, null, GLES30.GL_STATIC_DRAW)
        val stageFloats = 16384 * 8
        val fBuf = ByteBuffer.allocateDirect(stageFloats * 4)
            .order(ByteOrder.nativeOrder())
            .asFloatBuffer()
        var fOff = 0
        while (fOff < totalFloats) {
            val count = minOf(stageFloats, totalFloats - fOff)
            fBuf.clear()
            fBuf.put(mesh.vertexFloats, fOff, count)
            fBuf.position(0)
            GLES30.glBufferSubData(GLES30.GL_ARRAY_BUFFER, fOff * 4, count * 4, fBuf)
            fOff += count
        }
        GLES30.glBindBuffer(GLES30.GL_ARRAY_BUFFER, 0)

        val stageInts = 65536
        val iBuf: IntBuffer = ByteBuffer.allocateDirect(stageInts * 4)
            .order(ByteOrder.nativeOrder())
            .asIntBuffer()
        fun uploadIbo(iboId: Int, indices: IntArray): Int {
            if (iboId == 0 || indices.isEmpty()) return 0
            val totalInts = indices.size
            GLES30.glBindBuffer(GLES30.GL_ELEMENT_ARRAY_BUFFER, iboId)
            GLES30.glBufferData(GLES30.GL_ELEMENT_ARRAY_BUFFER, totalInts * 4, null, GLES30.GL_STATIC_DRAW)
            var iOff = 0
            while (iOff < totalInts) {
                val count = minOf(stageInts, totalInts - iOff)
                iBuf.clear()
                iBuf.put(indices, iOff, count)
                iBuf.position(0)
                GLES30.glBufferSubData(GLES30.GL_ELEMENT_ARRAY_BUFFER, iOff * 4, count * 4, iBuf)
                iOff += count
            }
            return totalInts
        }

        busOpaqueCullIdxCount = uploadIbo(busOpaqueCullIbo, mesh.opaqueCullIndices)
        busOpaqueDoubleIdxCount = uploadIbo(busOpaqueDoubleIbo, mesh.opaqueDoubleIndices)
        busGlassIdxCount = uploadIbo(busGlassIbo, mesh.glassIndices)
        GLES30.glBindBuffer(GLES30.GL_ELEMENT_ARRAY_BUFFER, 0)

        if (busAlbedoTexId == 0) {
            val fromAsset = if (HinoRealMeshCache.usesCoachAtlases) uploadBusTexture2D("hino_rm2_albedo_ao.png") else 0
            busAlbedoTexId = if (fromAsset != 0) fromAsset else {
                uploadBitmapTexture2D(HinoProceduralTextureBuilder.buildProceduralBusAlbedoBitmap())
            }
        }
        if (busDetailTexId == 0) {
            val fromAsset = if (HinoRealMeshCache.usesCoachAtlases) uploadBusTexture2D("hino_rm2_detail_nrm_rma.png") else 0
            busDetailTexId = if (fromAsset != 0) fromAsset else {
                uploadBitmapTexture2D(HinoProceduralTextureBuilder.buildProceduralBusDetailBitmap())
            }
        }
        builtBusIndexedVertCount = mesh.vertexCount
    }

    private fun bindCoachVertexAttributes(vbo: Int) {
        val stride = 16 * 4
        GLES30.glBindBuffer(GLES30.GL_ARRAY_BUFFER, vbo)
        GLES30.glEnableVertexAttribArray(0)
        GLES30.glVertexAttribPointer(0, 3, GLES30.GL_FLOAT, false, stride, 0)
        GLES30.glEnableVertexAttribArray(1)
        GLES30.glVertexAttribPointer(1, 3, GLES30.GL_FLOAT, false, stride, 3 * 4)
        GLES30.glEnableVertexAttribArray(2)
        GLES30.glVertexAttribPointer(2, 2, GLES30.GL_FLOAT, false, stride, 6 * 4)
        GLES30.glEnableVertexAttribArray(3)
        GLES30.glVertexAttribPointer(3, 4, GLES30.GL_FLOAT, false, stride, 8 * 4)
        GLES30.glEnableVertexAttribArray(4)
        GLES30.glVertexAttribPointer(4, 4, GLES30.GL_FLOAT, false, stride, 12 * 4)
    }

    private fun bindCoachMaterials(overcast: Float) {
        val sun = KeralaPostProcessGlPipeline.SUN_DIR
        GLES30.glUniform3f(uBusSunDirLoc, sun[0], sun[1], sun[2])
        GLES30.glUniform1f(uBusOvercastLoc, overcast)
        val cascades = keralaPostFx.activeShadowCascades
        GLES30.glUniform1i(uBusActiveCascadesLoc, cascades)
        if (cascades > 0 && uBusShadowMatsLoc >= 0) {
            GLES30.glUniformMatrix4fv(uBusShadowMatsLoc, 3, false, keralaPostFx.lightMatrices, 0)
        }
        GLES30.glActiveTexture(GLES30.GL_TEXTURE0)
        GLES30.glBindTexture(GLES30.GL_TEXTURE_2D, if (busAlbedoTexId != 0) busAlbedoTexId else keralaEnvGl.splatAtlasTexId)
        GLES30.glUniform1i(uBusAlbedoTexLoc, 0)
        GLES30.glActiveTexture(GLES30.GL_TEXTURE1)
        GLES30.glBindTexture(GLES30.GL_TEXTURE_2D, if (busDetailTexId != 0) busDetailTexId else keralaEnvGl.splatAtlasTexId)
        GLES30.glUniform1i(uBusDetailTexLoc, 1)
        GLES30.glActiveTexture(GLES30.GL_TEXTURE2)
        GLES30.glBindTexture(GLES30.GL_TEXTURE_CUBE_MAP, keralaEnvGl.envCubemapTexId)
        GLES30.glUniform1i(uBusEnvCubeLoc, 2)
        GLES30.glActiveTexture(GLES30.GL_TEXTURE3)
        val shadow = keralaPostFx.shadowAtlasTexId
        GLES30.glBindTexture(GLES30.GL_TEXTURE_2D, if (shadow != 0) shadow else keralaEnvGl.splatAtlasTexId)
        GLES30.glUniform1i(uBusShadowAtlasLoc, 3)
    }

    private fun unbindCoachMaterials() {
        GLES30.glActiveTexture(GLES30.GL_TEXTURE3)
        GLES30.glBindTexture(GLES30.GL_TEXTURE_2D, 0)
        GLES30.glActiveTexture(GLES30.GL_TEXTURE2)
        GLES30.glBindTexture(GLES30.GL_TEXTURE_CUBE_MAP, 0)
        GLES30.glActiveTexture(GLES30.GL_TEXTURE1)
        GLES30.glBindTexture(GLES30.GL_TEXTURE_2D, 0)
        GLES30.glActiveTexture(GLES30.GL_TEXTURE0)
        GLES30.glBindTexture(GLES30.GL_TEXTURE_2D, 0)
    }

    private fun bindBusKinematicUniforms(
        state: SimUiState,
        uPosLoc: Int,
        uYawLoc: Int,
        uPitchRollLoc: Int,
        uWheelLoc: Int,
        uDoorTransLoc: Int,
        uDoorActLoc: Int,
        uWiperLoc: Int
    ) {
        val pos = state.busPos
        val yaw = state.busHeadingRad
        val doorOpenT = state.doorOpenFrac.coerceIn(0f, 1f)
        val popPhase = (doorOpenT / 0.30f).coerceIn(0f, 1f)
        val popEase = popPhase * popPhase * (3f - 2f * popPhase)
        val glidePhase = ((doorOpenT - 0.12f) / 0.88f).coerceIn(0f, 1f)
        val glideEase = glidePhase * glidePhase * (3f - 2f * glidePhase)
        val doorOutX = -0.22f * popEase
        val doorFwdZ = -0.84f * glideEase
        val doorYawRad = glideEase * Math.toRadians(3.5).toFloat()

        GLES30.glUniform3f(uPosLoc, pos.x, pos.y, pos.z)
        GLES30.glUniform2f(uYawLoc, cos(yaw), sin(yaw))
        GLES30.glUniform4f(
            uPitchRollLoc,
            cos(state.bodyPitchRad),
            sin(state.bodyPitchRad),
            cos(state.bodyRollRad),
            sin(state.bodyRollRad)
        )
        GLES30.glUniform4f(
            uWheelLoc,
            cos(state.wheelSpinRad),
            sin(state.wheelSpinRad),
            cos(state.frontWheelSteerRad),
            sin(state.frontWheelSteerRad)
        )
        GLES30.glUniform4f(uDoorTransLoc, doorOutX, doorFwdZ, cos(doorYawRad), sin(doorYawRad))
        GLES30.glUniform1f(uDoorActLoc, if (doorOpenT > 0.005f) 1f else 0f)
        val sweep = (0.5f - 0.5f * cos(state.wiperPhaseRad)) * -1.36f
        GLES30.glUniform2f(uWiperLoc, cos(sweep), sin(sweep))
    }

    private fun drawHinoBusShadowCasterGl(cascadeIdx: Int, state: SimUiState): Int {
        if (hinoBusShadowProg == 0 || uBusShLightVpLoc < 0) return 0
        val idxMesh = hinoIndexedMesh
            ?: HinoRealMeshCache.cachedIndexedMesh?.also { hinoIndexedMesh = it }
            ?: return 0
        ensureBusIndexedVbos(idxMesh)
        if (busIdxVbo == 0 || busOpaqueCullIbo == 0 || busOpaqueCullIdxCount <= 0) return 0
        val shadowVbo = busIdxVbo
        val shadowIbo = busOpaqueCullIbo
        val shadowCount = busOpaqueCullIdxCount

        GLES30.glUseProgram(hinoBusShadowProg)
        GLES30.glUniformMatrix4fv(uBusShLightVpLoc, 1, false, keralaPostFx.lightMatrices, cascadeIdx * 16)
        bindBusKinematicUniforms(
            state = state,
            uPosLoc = uBusShPosLoc,
            uYawLoc = uBusShYawCSLoc,
            uPitchRollLoc = uBusShPitchRollLoc,
            uWheelLoc = uBusShWheelSpinSteerLoc,
            uDoorTransLoc = uBusShDoorTransformLoc,
            uDoorActLoc = uBusShDoorOpenActiveLoc,
            uWiperLoc = uBusShWiperLoc
        )

        val strideBytes = 16 * 4
        GLES30.glBindBuffer(GLES30.GL_ARRAY_BUFFER, shadowVbo)
        GLES30.glEnableVertexAttribArray(0)
        GLES30.glVertexAttribPointer(0, 3, GLES30.GL_FLOAT, false, strideBytes, 0)
        GLES30.glEnableVertexAttribArray(4)
        GLES30.glVertexAttribPointer(4, 4, GLES30.GL_FLOAT, false, strideBytes, 12 * 4)

        // Note: Matrix.setLookAtM mirrors view X vs ThrissurGlWorldRenderer's LH world basis -> CW front faces
        GLES30.glEnable(GLES30.GL_CULL_FACE)
        GLES30.glFrontFace(GLES30.GL_CW)
        GLES30.glCullFace(GLES30.GL_BACK)
        GLES30.glBindBuffer(GLES30.GL_ELEMENT_ARRAY_BUFFER, shadowIbo)
        GLES30.glDrawElements(GLES30.GL_TRIANGLES, shadowCount, GLES30.GL_UNSIGNED_INT, 0)

        GLES30.glFrontFace(GLES30.GL_CCW)
        GLES30.glDisable(GLES30.GL_CULL_FACE)
        GLES30.glDisableVertexAttribArray(0)
        GLES30.glDisableVertexAttribArray(4)
        GLES30.glBindBuffer(GLES30.GL_ELEMENT_ARRAY_BUFFER, 0)
        GLES30.glBindBuffer(GLES30.GL_ARRAY_BUFFER, 0)
        return shadowCount / 3
    }

    /**
     * Renders the Hino RM2 3D Bus at 60 FPS using indexed UV-mapped GPU PBR VBOs/IBOs + contact shadow.
     */
    private fun drawHinoRm2BusGl(
        state: SimUiState,
        camEye: Vec3,
        right: Vec3,
        up: Vec3,
        fwd: Vec3,
        projScaleX: Float,
        projScaleY: Float,
        depthA: Float,
        depthB: Float,
        overcastBlend: Float = 0f
    ) {
        if (hinoIndexedMesh == null && hinoMesh.isEmpty()) {
            HinoRealMeshCache.cachedIndexedMesh?.let { hinoIndexedMesh = it }
            if (hinoIndexedMesh == null && HinoRealMeshCache.cachedMesh.isEmpty()) {
                HinoRealMeshCache.getOrLoad(context)
                HinoRealMeshCache.cachedIndexedMesh?.let { hinoIndexedMesh = it }
                val cached = HinoRealMeshCache.cachedMesh
                if (cached.isNotEmpty()) hinoMesh = cached
            }
        }
        val idxMesh = hinoIndexedMesh
        val legacyMesh = hinoMesh
        if (idxMesh == null && legacyMesh.isEmpty()) return
        if (idxMesh != null) {
            ensureBusIndexedVbos(idxMesh)
        } else {
            ensureBusStaticVbos(legacyMesh)
        }

        val pos = state.busPos
        val yaw = state.busHeadingRad
        val s = sin(yaw)
        val c = cos(yaw)

        // 1. Soft Feathered Contact Ambient-Occlusion Shadow + Tire Contact Patches
        fun busWorld(localX: Float, localY: Float, localZ: Float): Vec3 = Vec3(
            pos.x + localX * c + localZ * s,
            pos.y + localY,
            pos.z - localX * s + localZ * c
        )
        var shC = 0
        fun emitShadowTri(
            v0: Vec3, a0: Float, b0: Float,
            v1: Vec3, a1: Float, b1: Float,
            v2: Vec3, a2: Float, b2: Float,
            r: Float, g: Float, b: Float
        ) {
            if (shC + 24 > busShadowFloats.size) return
            busShadowFloats[shC++] = v0.x; busShadowFloats[shC++] = v0.y; busShadowFloats[shC++] = v0.z
            busShadowFloats[shC++] = r; busShadowFloats[shC++] = g; busShadowFloats[shC++] = b; busShadowFloats[shC++] = a0; busShadowFloats[shC++] = b0
            busShadowFloats[shC++] = v1.x; busShadowFloats[shC++] = v1.y; busShadowFloats[shC++] = v1.z
            busShadowFloats[shC++] = r; busShadowFloats[shC++] = g; busShadowFloats[shC++] = b; busShadowFloats[shC++] = a1; busShadowFloats[shC++] = b1
            busShadowFloats[shC++] = v2.x; busShadowFloats[shC++] = v2.y; busShadowFloats[shC++] = v2.z
            busShadowFloats[shC++] = r; busShadowFloats[shC++] = g; busShadowFloats[shC++] = b; busShadowFloats[shC++] = a2; busShadowFloats[shC++] = b2
        }
        // Cool slate under-chassis contact AO squircle fading smoothly to 0.0 at perimeter (no black rectangle edges)
        val aoR = 0.015f; val aoG = 0.022f; val aoB = 0.036f
        val coreA = (0.50f * (1f - 0.30f * overcastBlend)).coerceIn(0.28f, 0.54f)
        val ringSegs = 16
        val squircleX = FloatArray(ringSegs)
        val squircleZ = FloatArray(ringSegs)
        for (i in 0 until ringSegs) {
            val ang = (2.0 * kotlin.math.PI * i) / ringSegs
            val ux = cos(ang).toFloat()
            val uz = sin(ang).toFloat()
            squircleX[i] = kotlin.math.sign(ux) * Math.pow(kotlin.math.abs(ux).toDouble(), 0.45).toFloat()
            squircleZ[i] = kotlin.math.sign(uz) * Math.pow(kotlin.math.abs(uz).toDouble(), 0.36).toFloat()
        }
        val zMid = -0.10f
        val vCenter = busWorld(0f, 0.063f, zMid)
        val r1X = 0.90f; val r1Z = 5.18f; val r1A = coreA * 0.88f
        val r2X = 1.16f; val r2Z = 5.66f; val r2A = coreA * 0.34f
        val r3X = 1.50f; val r3Z = 6.12f
        for (i in 0 until ringSegs) {
            val j = (i + 1) % ringSegs
            val p1i = busWorld(squircleX[i] * r1X, 0.063f, zMid + squircleZ[i] * r1Z)
            val p1j = busWorld(squircleX[j] * r1X, 0.063f, zMid + squircleZ[j] * r1Z)
            val p2i = busWorld(squircleX[i] * r2X, 0.0625f, zMid + squircleZ[i] * r2Z)
            val p2j = busWorld(squircleX[j] * r2X, 0.0625f, zMid + squircleZ[j] * r2Z)
            val p3i = busWorld(squircleX[i] * r3X, 0.062f, zMid + squircleZ[i] * r3Z)
            val p3j = busWorld(squircleX[j] * r3X, 0.062f, zMid + squircleZ[j] * r3Z)

            emitShadowTri(vCenter, coreA, -0.0056f, p1i, r1A, -0.0055f, p1j, r1A, -0.0055f, aoR, aoG, aoB)
            emitShadowTri(p1i, r1A, -0.0055f, p2i, r2A, -0.0050f, p2j, r2A, -0.0050f, aoR, aoG, aoB)
            emitShadowTri(p1i, r1A, -0.0055f, p2j, r2A, -0.0050f, p1j, r1A, -0.0055f, aoR, aoG, aoB)
            emitShadowTri(p2i, r2A, -0.0050f, p3i, 0.0f, -0.0045f, p3j, 0.0f, -0.0045f, aoR, aoG, aoB)
            emitShadowTri(p2i, r2A, -0.0050f, p3j, 0.0f, -0.0045f, p2j, r2A, -0.0050f, aoR, aoG, aoB)
        }

        // Four soft elliptical tire contact patches anchoring tires to asphalt
        val tireSegs = 8
        val tireCenters = floatArrayOf(-1.02f, 3.00f, 1.02f, 3.00f, -0.96f, -2.80f, 0.96f, -2.80f)
        val tireA = (0.58f * (1f - 0.25f * overcastBlend)).coerceIn(0.36f, 0.60f)
        for (tIdx in 0 until 4) {
            val tx = tireCenters[tIdx * 2]
            val tz = tireCenters[tIdx * 2 + 1]
            val tC = busWorld(tx, 0.064f, tz)
            for (k in 0 until tireSegs) {
                val a0 = (2.0 * kotlin.math.PI * k) / tireSegs
                val a1 = (2.0 * kotlin.math.PI * (k + 1)) / tireSegs
                val tp0 = busWorld(tx + cos(a0).toFloat() * 0.34f, 0.0638f, tz + sin(a0).toFloat() * 0.62f)
                val tp1 = busWorld(tx + cos(a1).toFloat() * 0.34f, 0.0638f, tz + sin(a1).toFloat() * 0.62f)
                emitShadowTri(tC, tireA, -0.0062f, tp0, 0.0f, -0.0058f, tp1, 0.0f, -0.0058f, aoR, aoG, aoB)
            }
        }

        if (shC > 0) {
            busShadowDirectBuf.clear()
            busShadowDirectBuf.put(busShadowFloats, 0, shC)
            busShadowDirectBuf.position(0)
            GLES30.glEnable(GLES30.GL_DEPTH_TEST)
            GLES30.glDepthFunc(GLES30.GL_LEQUAL)
            GLES30.glEnable(GLES30.GL_BLEND)
            GLES30.glBlendFunc(GLES30.GL_SRC_ALPHA, GLES30.GL_ONE_MINUS_SRC_ALPHA)
            GLES30.glDepthMask(false)
            val busShadowVbo = uploadOrphanedDynamicColorVbo(busShadowDirectBuf, shC * 4)
            drawStaticColorVbo(busShadowVbo, shC / 8, camEye, right, up, fwd, projScaleX, projScaleY, depthA, depthB)
            GLES30.glDepthMask(true)
        }

        // 2. Render GPU Bus VBOs via GPU PBR Shader
        val swRotRad = Math.toRadians((-state.steeringWheelAngleDeg).toDouble()).toFloat()
        val brakeActive = state.brakeInput > 0.05f || state.isParkBrakeActive
        val revActive = state.gear == TransmissionGear.Reverse
        val leftBlinkOn = state.blinkerPhase && (state.turnLeftOn || state.hazardsOn)
        val rightBlinkOn = state.blinkerPhase && (state.turnRightOn || state.hazardsOn)
        val sideMarkerRunning = state.headlightsOn && !state.turnLeftOn && !state.turnRightOn && !state.hazardsOn

        GLES30.glUseProgram(hinoBusProg)
        setCameraUniforms(hinoBusCamLocs, camEye, right, up, fwd, projScaleX, projScaleY, depthA, depthB)
        bindBusKinematicUniforms(
            state = state,
            uPosLoc = uBusPosLoc,
            uYawLoc = uBusYawCSLoc,
            uPitchRollLoc = uBusPitchRollLoc,
            uWheelLoc = uWheelSpinSteerLoc,
            uDoorTransLoc = uDoorTransformLoc,
            uDoorActLoc = uDoorOpenActiveLoc,
            uWiperLoc = uBusWiperLoc
        )
        GLES30.glUniform2f(uSteerWheelCSLoc, cos(swRotRad), sin(swRotRad))
        GLES30.glUniform4f(
            uLightFlagsLoc,
            lamps.setting,
            if (brakeActive) 1f else 0f,
            if (revActive) 1f else 0f,
            if (leftBlinkOn) 1f else 0f
        )
        GLES30.glUniform2f(
            uLightFlags2Loc,
            if (rightBlinkOn) 1f else 0f,
            if (sideMarkerRunning) 1f else 0f
        )

        if (idxMesh != null && busIdxVbo != 0) {
            GLES30.glUniform1i(uTrafficCoachLoc, 0)
            bindCoachMaterials(overcastBlend)
            bindCoachVertexAttributes(busIdxVbo)

            GLES30.glFrontFace(GLES30.GL_CCW)
            GLES30.glCullFace(GLES30.GL_BACK)

            if (busOpaqueCullIbo != 0 && busOpaqueCullIdxCount > 0) {
                GLES30.glDisable(GLES30.GL_BLEND)
                GLES30.glDepthMask(true)
                GLES30.glEnable(GLES30.GL_CULL_FACE)
                GLES30.glBindBuffer(GLES30.GL_ELEMENT_ARRAY_BUFFER, busOpaqueCullIbo)
                GLES30.glDrawElements(GLES30.GL_TRIANGLES, busOpaqueCullIdxCount, GLES30.GL_UNSIGNED_INT, 0)
                frameDrawCalls++
                frameBusAndTrafficDraws++
                frameTriangles += busOpaqueCullIdxCount / 3
            }

            if (busOpaqueDoubleIbo != 0 && busOpaqueDoubleIdxCount > 0) {
                GLES30.glDisable(GLES30.GL_BLEND)
                GLES30.glDepthMask(true)
                GLES30.glDisable(GLES30.GL_CULL_FACE)
                GLES30.glBindBuffer(GLES30.GL_ELEMENT_ARRAY_BUFFER, busOpaqueDoubleIbo)
                GLES30.glDrawElements(GLES30.GL_TRIANGLES, busOpaqueDoubleIdxCount, GLES30.GL_UNSIGNED_INT, 0)
                frameDrawCalls++
                frameBusAndTrafficDraws++
                frameTriangles += busOpaqueDoubleIdxCount / 3
            }

            GLES30.glEnable(GLES30.GL_BLEND)
            if (busGlassIbo != 0 && busGlassIdxCount > 0) {
                GLES30.glDepthMask(false)
                GLES30.glEnable(GLES30.GL_CULL_FACE)
                GLES30.glBindBuffer(GLES30.GL_ELEMENT_ARRAY_BUFFER, busGlassIbo)
                GLES30.glDrawElements(GLES30.GL_TRIANGLES, busGlassIdxCount, GLES30.GL_UNSIGNED_INT, 0)
                frameDrawCalls++
                frameBusAndTrafficDraws++
                frameTriangles += busGlassIdxCount / 3
            }

            GLES30.glDepthMask(true)
            GLES30.glDisable(GLES30.GL_CULL_FACE)
            GLES30.glBindBuffer(GLES30.GL_ELEMENT_ARRAY_BUFFER, 0)
            GLES30.glDisableVertexAttribArray(4)
            unbindCoachMaterials()
        } else {
            val busStride = 13 * 4
            fun drawBusStaticVbo(vboId: Int, vertCount: Int) {
                if (vboId == 0 || vertCount <= 0) return
                GLES30.glBindBuffer(GLES30.GL_ARRAY_BUFFER, vboId)
                GLES30.glEnableVertexAttribArray(0)
                GLES30.glVertexAttribPointer(0, 3, GLES30.GL_FLOAT, false, busStride, 0)
                GLES30.glEnableVertexAttribArray(1)
                GLES30.glVertexAttribPointer(1, 3, GLES30.GL_FLOAT, false, busStride, 3 * 4)
                GLES30.glEnableVertexAttribArray(2)
                GLES30.glVertexAttribPointer(2, 4, GLES30.GL_FLOAT, false, busStride, 6 * 4)
                GLES30.glEnableVertexAttribArray(3)
                GLES30.glVertexAttribPointer(3, 3, GLES30.GL_FLOAT, false, busStride, 10 * 4)
                GLES30.glDrawArrays(GLES30.GL_TRIANGLES, 0, vertCount)
                frameDrawCalls++
                frameBusAndTrafficDraws++
                frameTriangles += vertCount / 3
            }

            GLES30.glDisable(GLES30.GL_BLEND)
            GLES30.glDepthMask(true)
            drawBusStaticVbo(busStaticOpaqueVbo, busStaticOpaqueVertCount)

            GLES30.glEnable(GLES30.GL_BLEND)
            GLES30.glDepthMask(false)
            drawBusStaticVbo(busStaticGlassVbo, busStaticGlassVertCount)
            GLES30.glDepthMask(true)
        }

        GLES30.glDisableVertexAttribArray(0)
        GLES30.glDisableVertexAttribArray(1)
        GLES30.glDisableVertexAttribArray(2)
        GLES30.glDisableVertexAttribArray(3)
        GLES30.glBindBuffer(GLES30.GL_ARRAY_BUFFER, 0)
    }

    /**
     * Streams flat triangle vertices directly into a single GPU VBO grouped by spatial grid cells
     * using O(N) time and a tiny ~512KB staging buffer (ZERO duplicate giant FloatArray or ByteBuffer!),
     * eliminating OutOfMemoryError on mobile heaps while giving O(1) frustum culling every frame.
     */
    private fun uploadSpatialChunkedVbo(
        vboId: Int,
        srcFloats: FloatArray,
        floatCount: Int,
        floatsPerVert: Int,
        cellSize: Float
    ): Pair<Int, List<SpatialDrawChunk>> {
        val triFloats = 3 * floatsPerVert
        val triCount = floatCount / triFloats
        if (triCount <= 0) return Pair(0, emptyList())

        val cellToIdx = HashMap<Long, Int>(256)
        var capCells = 256
        var numCells = 0
        var cellHead = IntArray(capCells) { -1 }
        var cellCounts = IntArray(capCells)
        var minX = FloatArray(capCells) { Float.POSITIVE_INFINITY }
        var maxX = FloatArray(capCells) { Float.NEGATIVE_INFINITY }
        var minZ = FloatArray(capCells) { Float.POSITIVE_INFINITY }
        var maxZ = FloatArray(capCells) { Float.NEGATIVE_INFINITY }
        val nextTri = IntArray(triCount)
        val invCell = 1f / cellSize

        // Iterate backward so singly-linked lists preserve exact original forward draw order!
        for (t in triCount - 1 downTo 0) {
            val base = t * triFloats
            val x0 = srcFloats[base]
            val z0 = srcFloats[base + 2]
            val x1 = srcFloats[base + floatsPerVert]
            val z1 = srcFloats[base + floatsPerVert + 2]
            val x2 = srcFloats[base + 2 * floatsPerVert]
            val z2 = srcFloats[base + 2 * floatsPerVert + 2]
            val cx = (x0 + x1 + x2) * (1f / 3f)
            val cz = (z0 + z1 + z2) * (1f / 3f)
            val gx = kotlin.math.floor((cx * invCell).toDouble()).toInt()
            val gz = kotlin.math.floor((cz * invCell).toDouble()).toInt()
            val key = (gx.toLong() shl 32) or (gz.toLong() and 0xFFFFFFFFL)

            var cIdx = cellToIdx[key] ?: -1
            if (cIdx < 0) {
                cIdx = numCells++
                if (cIdx >= capCells) {
                    val newCap = capCells * 2
                    cellHead = cellHead.copyOf(newCap).also { arr ->
                        for (k in capCells until newCap) arr[k] = -1
                    }
                    cellCounts = cellCounts.copyOf(newCap)
                    minX = minX.copyOf(newCap).also { arr -> for (k in capCells until newCap) arr[k] = Float.POSITIVE_INFINITY }
                    maxX = maxX.copyOf(newCap).also { arr -> for (k in capCells until newCap) arr[k] = Float.NEGATIVE_INFINITY }
                    minZ = minZ.copyOf(newCap).also { arr -> for (k in capCells until newCap) arr[k] = Float.POSITIVE_INFINITY }
                    maxZ = maxZ.copyOf(newCap).also { arr -> for (k in capCells until newCap) arr[k] = Float.NEGATIVE_INFINITY }
                    capCells = newCap
                }
                cellToIdx[key] = cIdx
            }

            nextTri[t] = cellHead[cIdx]
            cellHead[cIdx] = t
            cellCounts[cIdx]++

            if (x0 < minX[cIdx]) minX[cIdx] = x0; if (x0 > maxX[cIdx]) maxX[cIdx] = x0
            if (x1 < minX[cIdx]) minX[cIdx] = x1; if (x1 > maxX[cIdx]) maxX[cIdx] = x1
            if (x2 < minX[cIdx]) minX[cIdx] = x2; if (x2 > maxX[cIdx]) maxX[cIdx] = x2
            if (z0 < minZ[cIdx]) minZ[cIdx] = z0; if (z0 > maxZ[cIdx]) maxZ[cIdx] = z0
            if (z1 < minZ[cIdx]) minZ[cIdx] = z1; if (z1 > maxZ[cIdx]) maxZ[cIdx] = z1
            if (z2 < minZ[cIdx]) minZ[cIdx] = z2; if (z2 > maxZ[cIdx]) maxZ[cIdx] = z2
        }

        // Reserve GPU VBO once with zero CPU-side duplicate buffer, then stream via 512KB staging buffer
        val totalBytes = triCount * triFloats * 4
        GLES30.glBindBuffer(GLES30.GL_ARRAY_BUFFER, vboId)
        GLES30.glBufferData(GLES30.GL_ARRAY_BUFFER, totalBytes, null, GLES30.GL_STATIC_DRAW)

        val stageMaxTris = 4096
        val stageFloats = FloatArray(stageMaxTris * triFloats)
        val stageBuf = ByteBuffer.allocateDirect(stageFloats.size * 4)
            .order(ByteOrder.nativeOrder())
            .asFloatBuffer()
        var stageCursor = 0
        var uploadedBytes = 0

        fun flushStage() {
            if (stageCursor <= 0) return
            stageBuf.clear()
            stageBuf.put(stageFloats, 0, stageCursor)
            stageBuf.position(0)
            GLES30.glBufferSubData(GLES30.GL_ARRAY_BUFFER, uploadedBytes, stageCursor * 4, stageBuf)
            uploadedBytes += stageCursor * 4
            stageCursor = 0
        }

        val chunks = ArrayList<SpatialDrawChunk>(numCells)
        var uploadedTris = 0
        for (c in 0 until numCells) {
            val countTris = cellCounts[c]
            if (countTris <= 0) continue
            val firstVertex = uploadedTris * 3
            var t = cellHead[c]
            while (t != -1) {
                if (stageCursor + triFloats > stageFloats.size) flushStage()
                System.arraycopy(srcFloats, t * triFloats, stageFloats, stageCursor, triFloats)
                stageCursor += triFloats
                t = nextTri[t]
            }
            uploadedTris += countTris
            val centerX = (minX[c] + maxX[c]) * 0.5f
            val centerZ = (minZ[c] + maxZ[c]) * 0.5f
            val radius = hypot((maxX[c] - minX[c]) * 0.5f, (maxZ[c] - minZ[c]) * 0.5f)
            chunks.add(
                SpatialDrawChunk(
                    firstVertex = firstVertex,
                    vertexCount = countTris * 3,
                    centerX = centerX,
                    centerZ = centerZ,
                    radius = radius
                )
            )
        }
        flushStage()
        GLES30.glBindBuffer(GLES30.GL_ARRAY_BUFFER, 0)
        return Pair(uploadedTris * 3, chunks)
    }

    private fun uploadSpatialChunkedVboChunks(
        vboId: Int,
        srcChunks: List<FloatArray>,
        floatCount: Int,
        floatsPerVert: Int,
        cellSize: Float
    ): Pair<Int, List<SpatialDrawChunk>> {
        val triFloats = 3 * floatsPerVert
        val triCount = floatCount / triFloats
        if (triCount <= 0 || srcChunks.isEmpty()) return Pair(0, emptyList())

        // Build per-chunk triangle prefix offsets (every chunk contains exact whole triangles)
        val chunkCount = srcChunks.size
        val chunkStartTri = IntArray(chunkCount)
        var accTris = 0
        for (i in 0 until chunkCount) {
            chunkStartTri[i] = accTris
            accTris += srcChunks[i].size / triFloats
        }
        val effectiveTriCount = min(triCount, accTris)
        if (effectiveTriCount <= 0) return Pair(0, emptyList())

        val cellToIdx = HashMap<Long, Int>(256)
        var capCells = 256
        var numCells = 0
        var cellHead = IntArray(capCells) { -1 }
        var cellCounts = IntArray(capCells)
        var minX = FloatArray(capCells) { Float.POSITIVE_INFINITY }
        var maxX = FloatArray(capCells) { Float.NEGATIVE_INFINITY }
        var minZ = FloatArray(capCells) { Float.POSITIVE_INFINITY }
        var maxZ = FloatArray(capCells) { Float.NEGATIVE_INFINITY }
        val nextTri = IntArray(effectiveTriCount)
        val invCell = 1f / cellSize

        // Iterate backward so singly-linked lists preserve exact original forward draw order!
        var curChunkIdx = chunkCount - 1
        while (curChunkIdx > 0 && chunkStartTri[curChunkIdx] >= effectiveTriCount) curChunkIdx--
        for (t in effectiveTriCount - 1 downTo 0) {
            while (curChunkIdx > 0 && t < chunkStartTri[curChunkIdx]) curChunkIdx--
            val src = srcChunks[curChunkIdx]
            val base = (t - chunkStartTri[curChunkIdx]) * triFloats
            val x0 = src[base]
            val z0 = src[base + 2]
            val x1 = src[base + floatsPerVert]
            val z1 = src[base + floatsPerVert + 2]
            val x2 = src[base + 2 * floatsPerVert]
            val z2 = src[base + 2 * floatsPerVert + 2]
            val cx = (x0 + x1 + x2) * (1f / 3f)
            val cz = (z0 + z1 + z2) * (1f / 3f)
            val gx = kotlin.math.floor((cx * invCell).toDouble()).toInt()
            val gz = kotlin.math.floor((cz * invCell).toDouble()).toInt()
            val key = (gx.toLong() shl 32) or (gz.toLong() and 0xFFFFFFFFL)

            var cIdx = cellToIdx[key] ?: -1
            if (cIdx < 0) {
                cIdx = numCells++
                if (cIdx >= capCells) {
                    val newCap = capCells * 2
                    cellHead = cellHead.copyOf(newCap).also { arr ->
                        for (k in capCells until newCap) arr[k] = -1
                    }
                    cellCounts = cellCounts.copyOf(newCap)
                    minX = minX.copyOf(newCap).also { arr -> for (k in capCells until newCap) arr[k] = Float.POSITIVE_INFINITY }
                    maxX = maxX.copyOf(newCap).also { arr -> for (k in capCells until newCap) arr[k] = Float.NEGATIVE_INFINITY }
                    minZ = minZ.copyOf(newCap).also { arr -> for (k in capCells until newCap) arr[k] = Float.POSITIVE_INFINITY }
                    maxZ = maxZ.copyOf(newCap).also { arr -> for (k in capCells until newCap) arr[k] = Float.NEGATIVE_INFINITY }
                    capCells = newCap
                }
                cellToIdx[key] = cIdx
            }

            nextTri[t] = cellHead[cIdx]
            cellHead[cIdx] = t
            cellCounts[cIdx]++

            if (x0 < minX[cIdx]) minX[cIdx] = x0; if (x0 > maxX[cIdx]) maxX[cIdx] = x0
            if (x1 < minX[cIdx]) minX[cIdx] = x1; if (x1 > maxX[cIdx]) maxX[cIdx] = x1
            if (x2 < minX[cIdx]) minX[cIdx] = x2; if (x2 > maxX[cIdx]) maxX[cIdx] = x2
            if (z0 < minZ[cIdx]) minZ[cIdx] = z0; if (z0 > maxZ[cIdx]) maxZ[cIdx] = z0
            if (z1 < minZ[cIdx]) minZ[cIdx] = z1; if (z1 > maxZ[cIdx]) maxZ[cIdx] = z1
            if (z2 < minZ[cIdx]) minZ[cIdx] = z2; if (z2 > maxZ[cIdx]) maxZ[cIdx] = z2
        }

        val totalBytes = effectiveTriCount * triFloats * 4
        GLES30.glBindBuffer(GLES30.GL_ARRAY_BUFFER, vboId)
        GLES30.glBufferData(GLES30.GL_ARRAY_BUFFER, totalBytes, null, GLES30.GL_STATIC_DRAW)

        val stageMaxTris = 4096
        val stageFloats = FloatArray(stageMaxTris * triFloats)
        val stageBuf = ByteBuffer.allocateDirect(stageFloats.size * 4)
            .order(ByteOrder.nativeOrder())
            .asFloatBuffer()
        var stageCursor = 0
        var uploadedBytes = 0

        fun flushStage() {
            if (stageCursor <= 0) return
            stageBuf.clear()
            stageBuf.put(stageFloats, 0, stageCursor)
            stageBuf.position(0)
            GLES30.glBufferSubData(GLES30.GL_ARRAY_BUFFER, uploadedBytes, stageCursor * 4, stageBuf)
            uploadedBytes += stageCursor * 4
            stageCursor = 0
        }

        fun findChunkForTri(triIdx: Int): Int {
            var lo = 0
            var hi = chunkCount - 1
            while (lo < hi) {
                val mid = (lo + hi + 1) ushr 1
                if (chunkStartTri[mid] <= triIdx) lo = mid else hi = mid - 1
            }
            return lo
        }

        val chunks = ArrayList<SpatialDrawChunk>(numCells)
        var uploadedTris = 0
        for (c in 0 until numCells) {
            val countTris = cellCounts[c]
            if (countTris <= 0) continue
            val firstVertex = uploadedTris * 3
            var t = cellHead[c]
            while (t != -1) {
                if (stageCursor + triFloats > stageFloats.size) flushStage()
                val ci = findChunkForTri(t)
                val localOff = (t - chunkStartTri[ci]) * triFloats
                System.arraycopy(srcChunks[ci], localOff, stageFloats, stageCursor, triFloats)
                stageCursor += triFloats
                t = nextTri[t]
            }
            uploadedTris += countTris
            val centerX = (minX[c] + maxX[c]) * 0.5f
            val centerZ = (minZ[c] + maxZ[c]) * 0.5f
            val radius = hypot((maxX[c] - minX[c]) * 0.5f, (maxZ[c] - minZ[c]) * 0.5f)
            chunks.add(
                SpatialDrawChunk(
                    firstVertex = firstVertex,
                    vertexCount = countTris * 3,
                    centerX = centerX,
                    centerZ = centerZ,
                    radius = radius
                )
            )
        }
        flushStage()
        GLES30.glBindBuffer(GLES30.GL_ARRAY_BUFFER, 0)
        return Pair(uploadedTris * 3, chunks)
    }

    private fun uploadSpatialChunkedVboDirect(
        vboId: Int,
        leadingFloats: FloatArray?,
        nativeBuf: java.nio.FloatBuffer,
        nativeFloatCount: Int,
        floatsPerVert: Int,
        cellSize: Float
    ): Pair<Int, List<SpatialDrawChunk>> {
        val triFloats = 3 * floatsPerVert
        val leadingTris = (leadingFloats?.size ?: 0) / triFloats
        val nativeTris = nativeFloatCount / triFloats
        val effectiveTriCount = leadingTris + nativeTris
        if (effectiveTriCount <= 0) return Pair(0, emptyList())

        val cellToIdx = HashMap<Long, Int>(256)
        var capCells = 256
        var numCells = 0
        var cellHead = IntArray(capCells) { -1 }
        var cellCounts = IntArray(capCells)
        var minX = FloatArray(capCells) { Float.POSITIVE_INFINITY }
        var maxX = FloatArray(capCells) { Float.NEGATIVE_INFINITY }
        var minZ = FloatArray(capCells) { Float.POSITIVE_INFINITY }
        var maxZ = FloatArray(capCells) { Float.NEGATIVE_INFINITY }
        val nextTri = IntArray(effectiveTriCount)
        val invCell = 1f / cellSize

        for (t in effectiveTriCount - 1 downTo 0) {
            val x0: Float; val z0: Float; val x1: Float; val z1: Float; val x2: Float; val z2: Float
            if (t < leadingTris) {
                val src = leadingFloats!!
                val base = t * triFloats
                x0 = src[base]; z0 = src[base + 2]
                x1 = src[base + floatsPerVert]; z1 = src[base + floatsPerVert + 2]
                x2 = src[base + 2 * floatsPerVert]; z2 = src[base + 2 * floatsPerVert + 2]
            } else {
                val base = (t - leadingTris) * triFloats
                x0 = nativeBuf.get(base); z0 = nativeBuf.get(base + 2)
                x1 = nativeBuf.get(base + floatsPerVert); z1 = nativeBuf.get(base + floatsPerVert + 2)
                x2 = nativeBuf.get(base + 2 * floatsPerVert); z2 = nativeBuf.get(base + 2 * floatsPerVert + 2)
            }
            val cx = (x0 + x1 + x2) * (1f / 3f)
            val cz = (z0 + z1 + z2) * (1f / 3f)
            val gx = kotlin.math.floor((cx * invCell).toDouble()).toInt()
            val gz = kotlin.math.floor((cz * invCell).toDouble()).toInt()
            val key = (gx.toLong() shl 32) or (gz.toLong() and 0xFFFFFFFFL)
            var cIdx = cellToIdx[key] ?: -1
            if (cIdx < 0) {
                cIdx = numCells++
                if (cIdx >= capCells) {
                    val newCap = capCells * 2
                    cellHead = cellHead.copyOf(newCap).also { arr -> for (k in capCells until newCap) arr[k] = -1 }
                    cellCounts = cellCounts.copyOf(newCap)
                    minX = minX.copyOf(newCap).also { arr -> for (k in capCells until newCap) arr[k] = Float.POSITIVE_INFINITY }
                    maxX = maxX.copyOf(newCap).also { arr -> for (k in capCells until newCap) arr[k] = Float.NEGATIVE_INFINITY }
                    minZ = minZ.copyOf(newCap).also { arr -> for (k in capCells until newCap) arr[k] = Float.POSITIVE_INFINITY }
                    maxZ = maxZ.copyOf(newCap).also { arr -> for (k in capCells until newCap) arr[k] = Float.NEGATIVE_INFINITY }
                    capCells = newCap
                }
                cellToIdx[key] = cIdx
            }
            nextTri[t] = cellHead[cIdx]
            cellHead[cIdx] = t
            cellCounts[cIdx]++
            if (x0 < minX[cIdx]) minX[cIdx] = x0; if (x0 > maxX[cIdx]) maxX[cIdx] = x0
            if (x1 < minX[cIdx]) minX[cIdx] = x1; if (x1 > maxX[cIdx]) maxX[cIdx] = x1
            if (x2 < minX[cIdx]) minX[cIdx] = x2; if (x2 > maxX[cIdx]) maxX[cIdx] = x2
            if (z0 < minZ[cIdx]) minZ[cIdx] = z0; if (z0 > maxZ[cIdx]) maxZ[cIdx] = z0
            if (z1 < minZ[cIdx]) minZ[cIdx] = z1; if (z1 > maxZ[cIdx]) maxZ[cIdx] = z1
            if (z2 < minZ[cIdx]) minZ[cIdx] = z2; if (z2 > maxZ[cIdx]) maxZ[cIdx] = z2
        }

        val totalBytes = effectiveTriCount * triFloats * 4
        GLES30.glBindBuffer(GLES30.GL_ARRAY_BUFFER, vboId)
        GLES30.glBufferData(GLES30.GL_ARRAY_BUFFER, totalBytes, null, GLES30.GL_STATIC_DRAW)

        val stageMaxTris = 4096
        val stageFloats = FloatArray(stageMaxTris * triFloats)
        val stageBuf = ByteBuffer.allocateDirect(stageFloats.size * 4)
            .order(ByteOrder.nativeOrder())
            .asFloatBuffer()
        var stageCursor = 0
        var uploadedBytes = 0

        fun flushStage() {
            if (stageCursor <= 0) return
            stageBuf.clear()
            stageBuf.put(stageFloats, 0, stageCursor)
            stageBuf.position(0)
            GLES30.glBufferSubData(GLES30.GL_ARRAY_BUFFER, uploadedBytes, stageCursor * 4, stageBuf)
            uploadedBytes += stageCursor * 4
            stageCursor = 0
        }

        val chunks = ArrayList<SpatialDrawChunk>(numCells)
        var uploadedTris = 0
        for (c in 0 until numCells) {
            val countTris = cellCounts[c]
            if (countTris <= 0) continue
            val firstVertex = uploadedTris * 3
            var t = cellHead[c]
            while (t != -1) {
                if (stageCursor + triFloats > stageFloats.size) flushStage()
                if (t < leadingTris) {
                    System.arraycopy(leadingFloats!!, t * triFloats, stageFloats, stageCursor, triFloats)
                } else {
                    nativeBuf.position((t - leadingTris) * triFloats)
                    nativeBuf.get(stageFloats, stageCursor, triFloats)
                }
                stageCursor += triFloats
                t = nextTri[t]
            }
            uploadedTris += countTris
            val centerX = (minX[c] + maxX[c]) * 0.5f
            val centerZ = (minZ[c] + maxZ[c]) * 0.5f
            val radius = hypot((maxX[c] - minX[c]) * 0.5f, (maxZ[c] - minZ[c]) * 0.5f)
            chunks.add(SpatialDrawChunk(firstVertex, countTris * 3, centerX, centerZ, radius))
        }
        flushStage()
        GLES30.glBindBuffer(GLES30.GL_ARRAY_BUFFER, 0)
        return Pair(uploadedTris * 3, chunks)
    }

    private fun ensureRoadAndLandmarkVbos(roads: List<ThrissurOsmRoad>) {
        if (builtRoadCount == roads.size && roadVbo != 0 && builtLandmarksForRoads == roads.size && landmarkVbo != 0) {
            return
        }
        val direct = ThrissurPrebuiltWorldCache.loadDirectViewFromCache(context, roads)
        if (direct != null && direct.roadFloatBuf != null) {
            if (builtRoadCount != roads.size || roadVbo == 0) {
                val legacyPlazas = if (context != null && direct.landmarkFloatCount == 0) {
                    KeralaRoadMeshBuilder.convertLegacyPlazas(captureLegacyRoadPlazas(roads))
                        .takeIf { it.isNotEmpty() }
                } else null
                if (roadVbo == 0) {
                    val ids = IntArray(1)
                    GLES30.glGenBuffers(1, ids, 0)
                    roadVbo = ids[0]
                }
                val (vCount, chunks) = uploadSpatialChunkedVboDirect(
                    roadVbo, legacyPlazas, direct.roadFloatBuf, direct.roadFloatCount,
                    KeralaRoadMeshBuilder.FLOATS_PER_VERTEX, 100f
                )
                roadVertexCount = vCount
                roadChunks = chunks
                builtRoadCount = roads.size
            }
            if (builtLandmarksForRoads != roads.size || landmarkVbo == 0) {
                signboardEntries.clear()
                val signFaces = ArrayList<QuadFace3D>(128)
                val (landmarkFloats, cursor) = if (direct.landmarkFloatCount > 0) {
                    val allFaces = ArrayList<QuadFace3D>(256)
                    collectAllStaticLandmarkAndSignFaces(roads, allFaces)
                    for (i in 0 until allFaces.size) {
                        val f = allFaces[i]
                        if (f.signboard != null) signFaces.add(f)
                    }
                    Pair(direct.landmarkFloats, direct.landmarkFloatCount)
                } else {
                    val built = ThrissurPrebuiltWorldCache.buildLandmarkFloatsAndSignsPublic(roads)
                    signFaces.addAll(built.third)
                    Pair(built.first, built.second)
                }
                for (i in 0 until signFaces.size) {
                    val f = signFaces[i]
                    val spec = f.signboard ?: continue
                    val ux = f.v1.x - f.v0.x; val uy = f.v1.y - f.v0.y; val uz = f.v1.z - f.v0.z
                    val wx = f.v3.x - f.v0.x; val wy = f.v3.y - f.v0.y; val wz = f.v3.z - f.v0.z
                    val cxN = uy * wz - uz * wy
                    val cyN = uz * wx - ux * wz
                    val czN = ux * wy - uy * wx
                    val nLen = sqrt(cxN * cxN + cyN * cyN + czN * czN).coerceAtLeast(1e-4f)
                    signboardEntries.add(
                        GpuSignboardEntry(
                            v0 = f.v0, v1 = f.v1, v2 = f.v2, v3 = f.v3,
                            cx = (f.v0.x + f.v1.x + f.v2.x + f.v3.x) * 0.25f,
                            cy = (f.v0.y + f.v1.y + f.v2.y + f.v3.y) * 0.25f,
                            cz = (f.v0.z + f.v1.z + f.v2.z + f.v3.z) * 0.25f,
                            nx = cxN / nLen, ny = cyN / nLen, nz = czN / nLen,
                            biasDist = f.biasDist, spec = spec
                        )
                    )
                }
                if (cursor > 0) {
                    if (landmarkVbo == 0) {
                        val ids = IntArray(1)
                        GLES30.glGenBuffers(1, ids, 0)
                        landmarkVbo = ids[0]
                    }
                    val (vCount, chunks) = uploadSpatialChunkedVbo(landmarkVbo, landmarkFloats, cursor, 8, 160f)
                    landmarkVertexCount = vCount
                    landmarkChunks = chunks
                    builtLandmarksForRoads = roads.size
                }
            }
            return
        }
        val prebuilt = ThrissurPrebuiltWorldCache.buildOrLoadFromCache(context, roads)

        if (builtRoadCount != roads.size || roadVbo == 0) {
            if (prebuilt.roadFloatCount > 0 && prebuilt.roadFloatChunks.isNotEmpty()) {
                if (roadVbo == 0) {
                    val ids = IntArray(1)
                    GLES30.glGenBuffers(1, ids, 0)
                    roadVbo = ids[0]
                }
                val (vCount, chunks) = uploadSpatialChunkedVboChunks(
                    roadVbo,
                    prebuilt.roadFloatChunks,
                    prebuilt.roadFloatCount,
                    KeralaRoadMeshBuilder.FLOATS_PER_VERTEX,
                    100f
                )
                roadVertexCount = vCount
                roadChunks = chunks
                builtRoadCount = roads.size
            }
        }

        if (builtLandmarksForRoads != roads.size || landmarkVbo == 0) {
            signboardEntries.clear()
            val signFaces = prebuilt.signboardFaces
            for (i in 0 until signFaces.size) {
                val f = signFaces[i]
                val spec = f.signboard ?: continue
                val ux = f.v1.x - f.v0.x; val uy = f.v1.y - f.v0.y; val uz = f.v1.z - f.v0.z
                val wx = f.v3.x - f.v0.x; val wy = f.v3.y - f.v0.y; val wz = f.v3.z - f.v0.z
                val cxN = uy * wz - uz * wy
                val cyN = uz * wx - ux * wz
                val czN = ux * wy - uy * wx
                val nLen = sqrt(cxN * cxN + cyN * cyN + czN * czN).coerceAtLeast(1e-4f)
                signboardEntries.add(
                    GpuSignboardEntry(
                        v0 = f.v0,
                        v1 = f.v1,
                        v2 = f.v2,
                        v3 = f.v3,
                        cx = (f.v0.x + f.v1.x + f.v2.x + f.v3.x) * 0.25f,
                        cy = (f.v0.y + f.v1.y + f.v2.y + f.v3.y) * 0.25f,
                        cz = (f.v0.z + f.v1.z + f.v2.z + f.v3.z) * 0.25f,
                        nx = cxN / nLen,
                        ny = cyN / nLen,
                        nz = czN / nLen,
                        biasDist = f.biasDist,
                        spec = spec
                    )
                )
            }

            val cursor = prebuilt.landmarkFloatCount
            if (cursor > 0) {
                if (landmarkVbo == 0) {
                    val ids = IntArray(1)
                    GLES30.glGenBuffers(1, ids, 0)
                    landmarkVbo = ids[0]
                }
                val (vCount, chunks) = uploadSpatialChunkedVbo(landmarkVbo, prebuilt.landmarkFloats, cursor, 8, 160f)
                landmarkVertexCount = vCount
                landmarkChunks = chunks
                builtLandmarksForRoads = roads.size
            }
        }

        // Release CPU-side raw geometry arrays now that static VBOs live in GPU VRAM (frees ~100MB+ heap!)
        if (roadVbo != 0 && landmarkVbo != 0 && builtRoadCount == roads.size && builtLandmarksForRoads == roads.size) {
            ThrissurPrebuiltWorldCache.cachedData = null
        }
    }

    private fun ensureAnimatedWaterVbos() {
        if (waterSurfaceVbo != 0 && waterSurfaceVertexCount > 0) return
        val built = ThrissurAnimatedWaterBuilder.buildIfNeeded()
        val fpv = ThrissurAnimatedWaterBuilder.FLOATS_PER_VERTEX

        if (built.surfaceVertexCount > 0) {
            if (waterSurfaceVbo == 0) {
                val ids = IntArray(1)
                GLES30.glGenBuffers(1, ids, 0)
                waterSurfaceVbo = ids[0]
            }
            val (vCount, surfChunks) = uploadSpatialChunkedVbo(
                waterSurfaceVbo, built.surfaceFloats, built.surfaceFloats.size, fpv, 180f
            )
            waterSurfaceVertexCount = vCount
            waterSurfaceChunks = surfChunks
        }

        if (built.mistVertexCount > 0) {
            if (waterMistVbo == 0) {
                val ids = IntArray(1)
                GLES30.glGenBuffers(1, ids, 0)
                waterMistVbo = ids[0]
            }
            val (vCount, mistChunks) = uploadSpatialChunkedVbo(
                waterMistVbo, built.mistFloats, built.mistFloats.size, fpv, 180f
            )
            waterMistVertexCount = vCount
            waterMistChunks = mistChunks
        }

        GLES30.glBindBuffer(GLES30.GL_ARRAY_BUFFER, 0)
    }

    private fun drawAnimatedFlowingWater(
        simTimeSec: Float,
        camEye: Vec3,
        right: Vec3,
        up: Vec3,
        fwd: Vec3,
        projScaleX: Float,
        projScaleY: Float,
        depthA: Float,
        depthB: Float,
        farClipM: Float = 860f
    ) {
        val ex = camEye.x
        val ez = camEye.z
        val fx = fwd.x
        val fz = fwd.z
        val maxWaterDist = max(420f, farClipM)

        // Fast early-out if no water chunk is within draw range of the camera!
        var anyVisible = false
        for (i in 0 until waterSurfaceChunks.size) {
            val c = waterSurfaceChunks[i]
            val dx = c.centerX - ex; val dz = c.centerZ - ez
            val lim = maxWaterDist + c.radius
            if (dx * dx + dz * dz <= lim * lim && (dx * fx + dz * fz) > -(c.radius + 25f)) {
                anyVisible = true
                break
            }
        }
        if (!anyVisible) return

        GLES30.glUseProgram(waterProg)
        setCameraUniforms(waterCamLocs, camEye, right, up, fwd, projScaleX, projScaleY, depthA, depthB)
        GLES30.glUniform1f(uWaterTimeLoc, simTimeSec % 3600.0f)
        if (uWaterFogFarLoc >= 0) GLES30.glUniform1f(uWaterFogFarLoc, farClipM)

        val stride = ThrissurAnimatedWaterBuilder.FLOATS_PER_VERTEX * 4 // 10 floats = 40 bytes

        fun drawWaterChunks(vboId: Int, chunks: List<SpatialDrawChunk>) {
            GLES30.glBindBuffer(GLES30.GL_ARRAY_BUFFER, vboId)
            GLES30.glEnableVertexAttribArray(0)
            GLES30.glVertexAttribPointer(0, 3, GLES30.GL_FLOAT, false, stride, 0)
            GLES30.glEnableVertexAttribArray(1)
            GLES30.glVertexAttribPointer(1, 3, GLES30.GL_FLOAT, false, stride, 3 * 4)
            GLES30.glEnableVertexAttribArray(2)
            GLES30.glVertexAttribPointer(2, 2, GLES30.GL_FLOAT, false, stride, 6 * 4)
            GLES30.glEnableVertexAttribArray(3)
            GLES30.glVertexAttribPointer(3, 2, GLES30.GL_FLOAT, false, stride, 8 * 4)
            for (i in 0 until chunks.size) {
                val c = chunks[i]
                val dx = c.centerX - ex; val dz = c.centerZ - ez
                val lim = maxWaterDist + c.radius
                if (dx * dx + dz * dz > lim * lim) continue
                if (dx * fx + dz * fz < -(c.radius + 25f)) continue
                GLES30.glDrawArrays(GLES30.GL_TRIANGLES, c.firstVertex, c.vertexCount)
                frameDrawCalls++
                frameLandmarkDraws++
                frameTriangles += c.vertexCount / 3
            }
            GLES30.glDisableVertexAttribArray(0)
            GLES30.glDisableVertexAttribArray(1)
            GLES30.glDisableVertexAttribArray(2)
            GLES30.glDisableVertexAttribArray(3)
        }

        GLES30.glEnable(GLES30.GL_DEPTH_TEST)
        GLES30.glEnable(GLES30.GL_BLEND)
        GLES30.glBlendFunc(GLES30.GL_SRC_ALPHA, GLES30.GL_ONE_MINUS_SRC_ALPHA)

        // Pass 1: Flowing Water Surfaces (Spatial Chunk Culled!)
        if (waterSurfaceVbo != 0 && waterSurfaceChunks.isNotEmpty()) {
            GLES30.glDepthMask(true)
            drawWaterChunks(waterSurfaceVbo, waterSurfaceChunks)
        }

        // Pass 2: Rising Billowing Waterfall & Spillway Spray Mist Plumes
        if (waterMistVbo != 0 && waterMistChunks.isNotEmpty()) {
            GLES30.glDepthMask(false)
            drawWaterChunks(waterMistVbo, waterMistChunks)
            GLES30.glDepthMask(true)
        }

        GLES30.glBindBuffer(GLES30.GL_ARRAY_BUFFER, 0)
    }

    private fun appendQuadFaceToFloatArray(
        f: QuadFace3D,
        out: FloatArray,
        startCursor: Int,
        biasOffset: Float
    ): Int {
        var c = startCursor
        val col = f.color
        val r = col.red; val g = col.green; val b = col.blue; val a = col.alpha
        val v0 = f.v0; val v1 = f.v1; val v2 = f.v2; val v3 = f.v3
        // Tri 1: v0, v1, v2
        out[c++] = v0.x; out[c++] = v0.y; out[c++] = v0.z; out[c++] = r; out[c++] = g; out[c++] = b; out[c++] = a; out[c++] = biasOffset
        out[c++] = v1.x; out[c++] = v1.y; out[c++] = v1.z; out[c++] = r; out[c++] = g; out[c++] = b; out[c++] = a; out[c++] = biasOffset
        out[c++] = v2.x; out[c++] = v2.y; out[c++] = v2.z; out[c++] = r; out[c++] = g; out[c++] = b; out[c++] = a; out[c++] = biasOffset
        // Tri 2: v0, v2, v3
        out[c++] = v0.x; out[c++] = v0.y; out[c++] = v0.z; out[c++] = r; out[c++] = g; out[c++] = b; out[c++] = a; out[c++] = biasOffset
        out[c++] = v2.x; out[c++] = v2.y; out[c++] = v2.z; out[c++] = r; out[c++] = g; out[c++] = b; out[c++] = a; out[c++] = biasOffset
        out[c++] = v3.x; out[c++] = v3.y; out[c++] = v3.z; out[c++] = r; out[c++] = g; out[c++] = b; out[c++] = a; out[c++] = biasOffset
        return c
    }

    private fun ensureGDriveInstancedMeshes(roads: List<ThrissurOsmRoad>) {
        if (builtGDriveModels) return
        Zone1GDriveEnvironmentRenderer.ensureLoaded(context, roads)
        val models = Zone1GDriveEnvironmentRenderer.getLoadedModels()
        val instances = Zone1GDriveEnvironmentRenderer.getPlacedInstances()
        if (models.isEmpty() || instances.isEmpty()) return

        if (gdriveAtlasTexArrayId == 0) {
            gdriveAtlasTexArrayId = uploadAtlasTextureArray("zone1_gdrive_atlas.png")
        }
        if (gdriveAtlasTexArrayId == 0) return

        gpuGDriveModels.clear()
        val byModel = Array(models.size) { ArrayList<Zone1GDriveEnvironmentRenderer.PlacedInstance>() }
        for (inst in instances) {
            if (inst.modelIndex in models.indices) {
                byModel[inst.modelIndex].add(inst)
            }
        }

        for (mIdx in models.indices) {
            val m = models[mIdx]
            val instList = byModel[mIdx]
            if (instList.isEmpty() || m.gpuVertexFloats.isEmpty() || m.gpuIndicesShorts.isEmpty()) continue

            val bufs = IntArray(3)
            GLES30.glGenBuffers(3, bufs, 0)
            val vboId = bufs[0]
            val iboId = bufs[1]
            val instVboId = bufs[2]

            val vBuf: FloatBuffer = ByteBuffer.allocateDirect(m.gpuVertexFloats.size * 4)
                .order(ByteOrder.nativeOrder())
                .asFloatBuffer()
                .apply { put(m.gpuVertexFloats); position(0) }
            GLES30.glBindBuffer(GLES30.GL_ARRAY_BUFFER, vboId)
            GLES30.glBufferData(GLES30.GL_ARRAY_BUFFER, m.gpuVertexFloats.size * 4, vBuf, GLES30.GL_STATIC_DRAW)

            val iBuf: ShortBuffer = ByteBuffer.allocateDirect(m.gpuIndicesShorts.size * 2)
                .order(ByteOrder.nativeOrder())
                .asShortBuffer()
                .apply { put(m.gpuIndicesShorts); position(0) }
            GLES30.glBindBuffer(GLES30.GL_ELEMENT_ARRAY_BUFFER, iboId)
            GLES30.glBufferData(GLES30.GL_ELEMENT_ARRAY_BUFFER, m.gpuIndicesShorts.size * 2, iBuf, GLES30.GL_STATIC_DRAW)

            // Group instances into 160m spatial cells so distant Zone 1/2/3 trees, grass & buildings are culled in O(1)!
            val cellSize = 160f
            val invCell = 1f / cellSize
            val cellMap = HashMap<Long, ArrayList<Zone1GDriveEnvironmentRenderer.PlacedInstance>>(32)
            for (k in instList.indices) {
                val ins = instList[k]
                val gx = kotlin.math.floor((ins.cx * invCell).toDouble()).toInt()
                val gz = kotlin.math.floor((ins.cz * invCell).toDouble()).toInt()
                val key = (gx.toLong() shl 32) or (gz.toLong() and 0xFFFFFFFFL)
                cellMap.getOrPut(key) { ArrayList(8) }.add(ins)
            }

            val instFloats = FloatArray(instList.size * 5)
            val instChunks = ArrayList<SpatialDrawChunk>(cellMap.size)
            var instCursor = 0
            for (cellInsts in cellMap.values) {
                val firstInst = instCursor
                var minX = Float.POSITIVE_INFINITY; var maxX = Float.NEGATIVE_INFINITY
                var minZ = Float.POSITIVE_INFINITY; var maxZ = Float.NEGATIVE_INFINITY
                for (k in 0 until cellInsts.size) {
                    val ins = cellInsts[k]
                    val base = instCursor * 5
                    instFloats[base] = ins.cx
                    instFloats[base + 1] = ins.baseY
                    instFloats[base + 2] = ins.cz
                    instFloats[base + 3] = ins.yawRad
                    instFloats[base + 4] = ins.scale
                    instCursor++
                    if (ins.cx < minX) minX = ins.cx; if (ins.cx > maxX) maxX = ins.cx
                    if (ins.cz < minZ) minZ = ins.cz; if (ins.cz > maxZ) maxZ = ins.cz
                }
                val cx = (minX + maxX) * 0.5f
                val cz = (minZ + maxZ) * 0.5f
                val rad = hypot((maxX - minX) * 0.5f, (maxZ - minZ) * 0.5f) + 18f
                instChunks.add(SpatialDrawChunk(firstInst, cellInsts.size, cx, cz, rad))
            }
            val instBuf: FloatBuffer = ByteBuffer.allocateDirect(instFloats.size * 4)
                .order(ByteOrder.nativeOrder())
                .asFloatBuffer()
                .apply { put(instFloats); position(0) }
            GLES30.glBindBuffer(GLES30.GL_ARRAY_BUFFER, instVboId)
            GLES30.glBufferData(GLES30.GL_ARRAY_BUFFER, instFloats.size * 4, instBuf, GLES30.GL_STATIC_DRAW)

            val maxDrawDist = when (m.category) {
                Zone1GDriveEnvironmentRenderer.CAT_GRASS -> 115f
                Zone1GDriveEnvironmentRenderer.CAT_TREE -> 250f
                else -> 360f
            }
            gpuGDriveModels.add(
                GpuInstancedModel(
                    modelIndex = mIdx,
                    vboId = vboId,
                    iboId = iboId,
                    instanceVboId = instVboId,
                    indexCount = m.gpuIndicesShorts.size,
                    instanceCount = instList.size,
                    maxDrawDist = maxDrawDist,
                    chunks = instChunks
                )
            )
        }

        GLES30.glBindBuffer(GLES30.GL_ELEMENT_ARRAY_BUFFER, 0)
        GLES30.glBindBuffer(GLES30.GL_ARRAY_BUFFER, 0)
        builtGDriveModels = gpuGDriveModels.isNotEmpty()
    }

    private fun ensureFuelStationMeshes(roads: List<ThrissurOsmRoad>) {
        if (builtFuelStationModels) return
        val models = ThrissurFuelStationSystem.ensureLoaded(context, roads)
        val placements = ThrissurFuelStationSystem.getPlacements()
        if (models.isEmpty() || placements.isEmpty()) return

        if (fuelStationAtlasTexArrayId == 0) {
            fuelStationAtlasTexArrayId = uploadFuelStationBaseArray("thrissur_fuel_station_atlas.png", tileSize = 512)
        }
        if (fuelStationWideSignArrayId == 0) {
            fuelStationWideSignArrayId = uploadBakedSignageTextureArray(
                texW = FuelStationPremiumSignageBaker.WIDE_TEX_W,
                texH = FuelStationPremiumSignageBaker.WIDE_TEX_H,
                layerCount = FuelStationPremiumSignageBaker.WIDE_LAYER_COUNT,
                wrapS = GLES30.GL_REPEAT,
                wrapT = GLES30.GL_CLAMP_TO_EDGE
            ) { layerIdx, bmp ->
                FuelStationPremiumSignageBaker.bakeWideSignageLayer(layerIdx, bmp)
            }
        }
        if (fuelStationTallSignArrayId == 0) {
            fuelStationTallSignArrayId = uploadBakedSignageTextureArray(
                texW = FuelStationPremiumSignageBaker.TALL_TEX_W,
                texH = FuelStationPremiumSignageBaker.TALL_TEX_H,
                layerCount = FuelStationPremiumSignageBaker.TALL_LAYER_COUNT,
                wrapS = GLES30.GL_CLAMP_TO_EDGE,
                wrapT = GLES30.GL_CLAMP_TO_EDGE
            ) { layerIdx, bmp ->
                FuelStationPremiumSignageBaker.bakeTallSignageLayer(layerIdx, bmp)
            }
        }
        if (fuelStationAtlasTexArrayId == 0 || fuelStationWideSignArrayId == 0 || fuelStationTallSignArrayId == 0) return

        gpuFuelStationModels.clear()

        for (mIdx in models.indices) {
            val m = models[mIdx]
            if (m.gpuVertexFloats.isEmpty() || m.gpuIndicesShorts.isEmpty()) continue

            val bufs = IntArray(3)
            GLES30.glGenBuffers(3, bufs, 0)
            val vboId = bufs[0]
            val iboId = bufs[1]
            val instVboId = bufs[2]

            val isStationModel = (mIdx == ThrissurFuelStationSystem.MODEL_STATION)
            val uploadVerts: FloatArray
            val uploadIndices: ShortArray
            if (isStationModel) {
                val verts = m.gpuVertexFloats.copyOf()
                val vertCount = verts.size / 9
                val isReflectedArrowVert = BooleanArray(vertCount)
                val isRemovedLightVert = BooleanArray(vertCount)

                // 1. Reposition & angle ENTRY (Layer 21 -> X=-11.00, Z=-8.90, +18°) and EXIT (Layer 20 -> X=+11.00, Z=-8.90, -18°)
                //    TOGETHER with their supporting metal pillars (clamped flush to Y=1.98m under board bottom edge)
                //    so both sit 100% inside the center curb [-11.80, +11.80] with zero pole poke-through or opening overhang!
                // 2. Route front (-Z highway) and back (+Z forecourt) faces of Entry & Exit boards to dedicated arrow layers
                //    so every arrow points physically toward the Entry (-X) or Exit (+X) opening on BOTH sides!
                // 3. Flip all 11 white forecourt directional ground arrows to match true LHT traffic flow
                //    (Entry +Z inward, 9 lane arrows +X across forecourt, Exit -Z outward onto highway).
                // 4. Mark and strip the two front-corner floodlight poles & overlapping glowing light boards at X=±22.5, Z=-8.20
                //    so the roadside Fuel Price Signboards on both sides of the station are 100% clear with zero overlapping light boards!
                val entryRad = Math.toRadians(18.0).toFloat()
                val cosEntry = cos(entryRad); val sinEntry = sin(entryRad)
                val exitRad = Math.toRadians(-18.0).toFloat()
                val cosExit = cos(exitRad); val sinExit = sin(exitRad)

                var vIdx = 0
                var base = 0
                while (base + 8 < verts.size) {
                    val x = verts[base]
                    val y = verts[base + 1]
                    val z = verts[base + 2]
                    val nx = verts[base + 3]
                    val nz = verts[base + 5]
                    val u = verts[base + 6]
                    val v = verts[base + 7]
                    val packed = (verts[base + 8] + 0.5f).toInt()
                    val texLayer = packed shr 1
                    val cutoutBit = packed and 1

                    if (texLayer == 21) {
                        // Entry signboard: original center (-11.60, -8.90) -> new center (-11.00, -8.90), rotated +18°
                        val isBackOrInsideFace = nz > 0.5f
                        val newLayer = if (isBackOrInsideFace) 24 else 21
                        verts[base + 8] = ((newLayer shl 1) or cutoutBit).toFloat()
                        val dx = x - (-11.60f)
                        val dz = z - (-8.90f)
                        verts[base] = -11.00f + dx * cosEntry + dz * sinEntry
                        verts[base + 2] = -8.90f - dx * sinEntry + dz * cosEntry
                        verts[base + 3] = nx * cosEntry + nz * sinEntry
                        verts[base + 5] = -nx * sinEntry + nz * cosEntry
                    } else if (texLayer == 20) {
                        // Exit signboard: original center (+11.60, -8.90) -> new center (+11.00, -8.90), rotated -18°
                        val isHighwayFrontFace = nz < -0.5f
                        val newLayer = if (isHighwayFrontFace) 25 else 20
                        verts[base + 8] = ((newLayer shl 1) or cutoutBit).toFloat()
                        val dx = x - 11.60f
                        val dz = z - (-8.90f)
                        verts[base] = 11.00f + dx * cosExit + dz * sinExit
                        verts[base + 2] = -8.90f - dx * sinExit + dz * cosExit
                        verts[base + 3] = nx * cosExit + nz * sinExit
                        verts[base + 5] = -nx * sinExit + nz * cosExit
                    } else if (texLayer == 23) {
                        // A. Supporting metal pole under Entry board (X=-11.60, Z=-8.90, Y=0.02..2.42)
                        if (abs(x - (-11.60f)) <= 0.09f && z in -8.98f..-8.82f && y in 0.0f..2.48f) {
                            val dx = x - (-11.60f)
                            val dz = z - (-8.90f)
                            verts[base] = -11.00f + dx * cosEntry + dz * sinEntry
                            verts[base + 1] = y.coerceAtMost(1.98f)
                            verts[base + 2] = -8.90f - dx * sinEntry + dz * cosEntry
                            verts[base + 3] = nx * cosEntry + nz * sinEntry
                            verts[base + 5] = -nx * sinEntry + nz * cosEntry
                        }
                        // B. Supporting metal pole under Exit board (X=+11.60, Z=-8.90, Y=0.02..2.42)
                        else if (abs(x - 11.60f) <= 0.09f && z in -8.98f..-8.82f && y in 0.0f..2.48f) {
                            val dx = x - 11.60f
                            val dz = z - (-8.90f)
                            verts[base] = 11.00f + dx * cosExit + dz * sinExit
                            verts[base + 1] = y.coerceAtMost(1.98f)
                            verts[base + 2] = -8.90f - dx * sinExit + dz * cosExit
                            verts[base + 3] = nx * cosExit + nz * sinExit
                            verts[base + 5] = -nx * sinExit + nz * cosExit
                        }
                        // C. Overlapping front-corner floodlight poles + twin glowing light boards (X=±22.5, Z=-8.20)
                        else if (abs(x) in 21.50f..23.55f && z in -8.40f..-8.00f && y > 0.01f) {
                            isRemovedLightVert[vIdx] = true
                        }
                        // D. All 11 white forecourt directional ground arrows (swatch UV=(0.031,0.031), Y=0.025, Z<=7.0)
                        else if (y in 0.021f..0.029f && z <= 7.0f &&
                            abs(u - 0.03125f) < 0.008f && abs(v - 0.03125f) < 0.008f
                        ) {
                            when {
                                // Entry opening arrow (X=-15.5): flip Z so arrow points +Z INTO forecourt
                                x in -16.2f..-14.8f -> {
                                    verts[base + 2] = -14.55f - z
                                    isReflectedArrowVert[vIdx] = true
                                }
                                // Exit opening arrow (X=+15.5): flip Z so arrow points -Z OUT onto highway
                                x in 14.8f..16.2f -> {
                                    verts[base + 2] = -14.25f - z
                                    isReflectedArrowVert[vIdx] = true
                                }
                                // Lane arrow column 1 (X in [-10.15..-8.00]): flip X so arrows point +X
                                x in -10.5f..-7.5f -> {
                                    verts[base] = -18.15f - x
                                    isReflectedArrowVert[vIdx] = true
                                }
                                // Lane arrow column 2 (X in [-1.15..+1.00]): flip X so arrows point +X
                                x in -1.5f..1.5f -> {
                                    verts[base] = -0.15f - x
                                    isReflectedArrowVert[vIdx] = true
                                }
                                // Lane arrow column 3 (X in [+7.85..+10.00]): flip X so arrows point +X
                                x in 7.5f..10.5f -> {
                                    verts[base] = 17.85f - x
                                    isReflectedArrowVert[vIdx] = true
                                }
                            }
                        }
                    }
                    base += 9
                    vIdx++
                }

                // Filter out triangles belonging to removed light boards & restore CCW winding on reflected arrows
                val srcIdx = m.gpuIndicesShorts
                val kept = ShortArray(srcIdx.size)
                var outLen = 0
                var tOff = 0
                while (tOff + 2 < srcIdx.size) {
                    val i0 = srcIdx[tOff].toInt() and 0xFFFF
                    val i1 = srcIdx[tOff + 1].toInt() and 0xFFFF
                    val i2 = srcIdx[tOff + 2].toInt() and 0xFFFF
                    if (!isRemovedLightVert[i0] && !isRemovedLightVert[i1] && !isRemovedLightVert[i2]) {
                        kept[outLen++] = srcIdx[tOff]
                        if (isReflectedArrowVert[i0] || isReflectedArrowVert[i1] || isReflectedArrowVert[i2]) {
                            kept[outLen++] = srcIdx[tOff + 2]
                            kept[outLen++] = srcIdx[tOff + 1]
                        } else {
                            kept[outLen++] = srcIdx[tOff + 1]
                            kept[outLen++] = srcIdx[tOff + 2]
                        }
                    }
                    tOff += 3
                }
                uploadVerts = verts
                uploadIndices = kept.copyOf(outLen)
            } else {
                uploadVerts = m.gpuVertexFloats
                uploadIndices = m.gpuIndicesShorts
            }

            val vBuf: FloatBuffer = ByteBuffer.allocateDirect(uploadVerts.size * 4)
                .order(ByteOrder.nativeOrder())
                .asFloatBuffer()
                .apply { put(uploadVerts); position(0) }
            GLES30.glBindBuffer(GLES30.GL_ARRAY_BUFFER, vboId)
            GLES30.glBufferData(GLES30.GL_ARRAY_BUFFER, uploadVerts.size * 4, vBuf, GLES30.GL_STATIC_DRAW)

            val iBuf: ShortBuffer = ByteBuffer.allocateDirect(uploadIndices.size * 2)
                .order(ByteOrder.nativeOrder())
                .asShortBuffer()
                .apply { put(uploadIndices); position(0) }
            GLES30.glBindBuffer(GLES30.GL_ELEMENT_ARRAY_BUFFER, iboId)
            GLES30.glBufferData(GLES30.GL_ELEMENT_ARRAY_BUFFER, uploadIndices.size * 2, iBuf, GLES30.GL_STATIC_DRAW)

            val isStation = (mIdx == ThrissurFuelStationSystem.MODEL_STATION)
            val totalInst = if (isStation) placements.size else placements.size * 2
            val instFloats = FloatArray(totalInst * 5)
            val instChunks = ArrayList<SpatialDrawChunk>(totalInst)
            val chunkRad = if (isStation) 32.0f else 8.0f

            var instIdx = 0
            for (k in placements.indices) {
                val st = placements[k]
                if (isStation) {
                    val base = instIdx * 5
                    instFloats[base] = st.cx
                    instFloats[base + 1] = st.baseY
                    instFloats[base + 2] = st.cz
                    instFloats[base + 3] = st.yawRad
                    instFloats[base + 4] = 1.0f
                    instChunks.add(SpatialDrawChunk(instIdx, 1, st.cx, st.cz, chunkRad))
                    instIdx++
                } else {
                    // 1. Entry-side roadside Fuel Price Signboard (facing real highway road!)
                    val base1 = instIdx * 5
                    instFloats[base1] = st.signX
                    instFloats[base1 + 1] = st.signBaseY
                    instFloats[base1 + 2] = st.signZ
                    instFloats[base1 + 3] = st.signYawRad
                    instFloats[base1 + 4] = 1.0f
                    instChunks.add(SpatialDrawChunk(instIdx, 1, st.signX, st.signZ, chunkRad))
                    instIdx++

                    // 2. Exit-side roadside Fuel Price Signboard (facing real highway road!)
                    val base2 = instIdx * 5
                    instFloats[base2] = st.exitSignX
                    instFloats[base2 + 1] = st.exitSignBaseY
                    instFloats[base2 + 2] = st.exitSignZ
                    instFloats[base2 + 3] = st.exitSignYawRad
                    instFloats[base2 + 4] = 1.0f
                    instChunks.add(SpatialDrawChunk(instIdx, 1, st.exitSignX, st.exitSignZ, chunkRad))
                    instIdx++
                }
            }

            val instBuf: FloatBuffer = ByteBuffer.allocateDirect(instFloats.size * 4)
                .order(ByteOrder.nativeOrder())
                .asFloatBuffer()
                .apply { put(instFloats); position(0) }
            GLES30.glBindBuffer(GLES30.GL_ARRAY_BUFFER, instVboId)
            GLES30.glBufferData(GLES30.GL_ARRAY_BUFFER, instFloats.size * 4, instBuf, GLES30.GL_STATIC_DRAW)

            gpuFuelStationModels.add(
                GpuInstancedModel(
                    modelIndex = mIdx,
                    vboId = vboId,
                    iboId = iboId,
                    instanceVboId = instVboId,
                    indexCount = uploadIndices.size,
                    instanceCount = totalInst,
                    maxDrawDist = 480f,
                    chunks = instChunks
                )
            )
        }

        GLES30.glBindBuffer(GLES30.GL_ELEMENT_ARRAY_BUFFER, 0)
        GLES30.glBindBuffer(GLES30.GL_ARRAY_BUFFER, 0)
        // Pre-warm the 1024x2048 fuel price monolith texture once at startup (zero mid-drive upload stutter!)
        ensureFuelPriceSignboardTexture()
        builtFuelStationModels = gpuFuelStationModels.isNotEmpty()
    }

    private fun ensureFuelWorkerMeshes() {
        if (builtFuelWorkerModels) return
        val models = FuelStationWorkerAnimator.ensureLoaded(context)
        if (models.isEmpty()) return

        if (fuelWorkerAtlasTexArrayId == 0) {
            fuelWorkerAtlasTexArrayId = uploadAtlasTextureArray("thrissur_fuel_workers_atlas.png")
        }
        if (fuelWorkerAtlasTexArrayId == 0) return

        gpuFuelWorkerModels.fill(null)
        for (i in models.indices) {
            val m = models[i]
            if (m.workerIndex !in 0..1 || m.vertexFloats.isEmpty() || m.indicesShorts.isEmpty()) continue

            val bufs = IntArray(2)
            GLES30.glGenBuffers(2, bufs, 0)
            val vboId = bufs[0]
            val iboId = bufs[1]

            val vBuf: FloatBuffer = ByteBuffer.allocateDirect(m.vertexFloats.size * 4)
                .order(ByteOrder.nativeOrder())
                .asFloatBuffer()
                .apply { put(m.vertexFloats); position(0) }
            GLES30.glBindBuffer(GLES30.GL_ARRAY_BUFFER, vboId)
            GLES30.glBufferData(GLES30.GL_ARRAY_BUFFER, m.vertexFloats.size * 4, vBuf, GLES30.GL_STATIC_DRAW)

            val iBuf: ShortBuffer = ByteBuffer.allocateDirect(m.indicesShorts.size * 2)
                .order(ByteOrder.nativeOrder())
                .asShortBuffer()
                .apply { put(m.indicesShorts); position(0) }
            GLES30.glBindBuffer(GLES30.GL_ELEMENT_ARRAY_BUFFER, iboId)
            GLES30.glBufferData(GLES30.GL_ELEMENT_ARRAY_BUFFER, m.indicesShorts.size * 2, iBuf, GLES30.GL_STATIC_DRAW)

            gpuFuelWorkerModels[m.workerIndex] = GpuSkinnedWorkerModel(
                workerIndex = m.workerIndex,
                vboId = vboId,
                iboId = iboId,
                indexCount = m.indicesShorts.size,
                model = m
            )
        }

        GLES30.glBindBuffer(GLES30.GL_ELEMENT_ARRAY_BUFFER, 0)
        GLES30.glBindBuffer(GLES30.GL_ARRAY_BUFFER, 0)
        builtFuelWorkerModels = gpuFuelWorkerModels[0] != null || gpuFuelWorkerModels[1] != null
    }

    private fun ensureShoranurRailwayMeshes() {
        if (builtRailwayModels) return
        val models = ShoranurRailwaySystem.ensureLoaded(context)
        if (models.isEmpty()) return

        if (shoranurRailwayAtlasTexArrayId == 0) {
            shoranurRailwayAtlasTexArrayId = uploadAtlasTextureArray("shoranur_railway_atlas.png")
        }
        if (shoranurRailwayAtlasTexArrayId == 0) return

        gpuRailwayDynamicModels.clear()
        gpuRailwayStaticTrack = null

        val trackInstances = ShoranurRailwaySystem.getStaticTrackInstances()

        for (mIdx in models.indices) {
            val m = models[mIdx]
            if (m.gpuVertexFloats.isEmpty() || m.gpuIndicesShorts.isEmpty()) continue

            val bufs = IntArray(3)
            GLES30.glGenBuffers(3, bufs, 0)
            val vboId = bufs[0]
            val iboId = bufs[1]
            val instVboId = bufs[2]

            val vBuf: FloatBuffer = ByteBuffer.allocateDirect(m.gpuVertexFloats.size * 4)
                .order(ByteOrder.nativeOrder())
                .asFloatBuffer()
                .apply { put(m.gpuVertexFloats); position(0) }
            GLES30.glBindBuffer(GLES30.GL_ARRAY_BUFFER, vboId)
            GLES30.glBufferData(GLES30.GL_ARRAY_BUFFER, m.gpuVertexFloats.size * 4, vBuf, GLES30.GL_STATIC_DRAW)

            val iBuf: ShortBuffer = ByteBuffer.allocateDirect(m.gpuIndicesShorts.size * 2)
                .order(ByteOrder.nativeOrder())
                .asShortBuffer()
                .apply { put(m.gpuIndicesShorts); position(0) }
            GLES30.glBindBuffer(GLES30.GL_ELEMENT_ARRAY_BUFFER, iboId)
            GLES30.glBufferData(GLES30.GL_ELEMENT_ARRAY_BUFFER, m.gpuIndicesShorts.size * 2, iBuf, GLES30.GL_STATIC_DRAW)

            if (mIdx == ShoranurRailwaySystem.MODEL_TRACK) {
                val cellSize = 180f
                val invCell = 1f / cellSize
                val cellMap = HashMap<Long, ArrayList<ShoranurRailwaySystem.RailwayInstance>>(32)
                for (k in trackInstances.indices) {
                    val ins = trackInstances[k]
                    val gx = kotlin.math.floor((ins.cx * invCell).toDouble()).toInt()
                    val gz = kotlin.math.floor((ins.cz * invCell).toDouble()).toInt()
                    val key = (gx.toLong() shl 32) or (gz.toLong() and 0xFFFFFFFFL)
                    cellMap.getOrPut(key) { ArrayList(12) }.add(ins)
                }
                val instFloats = FloatArray(trackInstances.size * 6)
                val trackChunks = ArrayList<SpatialDrawChunk>(cellMap.size)
                var instCursor = 0
                for (cellInsts in cellMap.values) {
                    val firstInst = instCursor
                    var minX = Float.POSITIVE_INFINITY; var maxX = Float.NEGATIVE_INFINITY
                    var minZ = Float.POSITIVE_INFINITY; var maxZ = Float.NEGATIVE_INFINITY
                    for (k in 0 until cellInsts.size) {
                        val ins = cellInsts[k]
                        val base = instCursor * 6
                        instFloats[base] = ins.cx
                        instFloats[base + 1] = ins.baseY
                        instFloats[base + 2] = ins.cz
                        instFloats[base + 3] = ins.yawRad
                        instFloats[base + 4] = ins.scale
                        instFloats[base + 5] = ins.pitchRad
                        instCursor++
                        if (ins.cx < minX) minX = ins.cx; if (ins.cx > maxX) maxX = ins.cx
                        if (ins.cz < minZ) minZ = ins.cz; if (ins.cz > maxZ) maxZ = ins.cz
                    }
                    val cx = (minX + maxX) * 0.5f
                    val cz = (minZ + maxZ) * 0.5f
                    val rad = hypot((maxX - minX) * 0.5f, (maxZ - minZ) * 0.5f) + 15f
                    trackChunks.add(SpatialDrawChunk(firstInst, cellInsts.size, cx, cz, rad))
                }
                val instBuf: FloatBuffer = ByteBuffer.allocateDirect(instFloats.size * 4)
                    .order(ByteOrder.nativeOrder())
                    .asFloatBuffer()
                    .apply { put(instFloats); position(0) }
                GLES30.glBindBuffer(GLES30.GL_ARRAY_BUFFER, instVboId)
                GLES30.glBufferData(GLES30.GL_ARRAY_BUFFER, instFloats.size * 4, instBuf, GLES30.GL_STATIC_DRAW)
                gpuRailwayStaticTrack = GpuInstancedModel(
                    modelIndex = mIdx,
                    vboId = vboId,
                    iboId = iboId,
                    instanceVboId = instVboId,
                    indexCount = m.gpuIndicesShorts.size,
                    instanceCount = trackInstances.size,
                    maxDrawDist = 340f,
                    chunks = trackChunks
                )
            } else {
                // Dynamic train unit (WAG-9, Coach 1, Coach 2) — instance VBO updated per frame
                gpuRailwayDynamicModels[mIdx] = GpuInstancedModel(
                    modelIndex = mIdx,
                    vboId = vboId,
                    iboId = iboId,
                    instanceVboId = instVboId,
                    indexCount = m.gpuIndicesShorts.size,
                    instanceCount = 0
                )
            }
        }

        GLES30.glBindBuffer(GLES30.GL_ELEMENT_ARRAY_BUFFER, 0)
        GLES30.glBindBuffer(GLES30.GL_ARRAY_BUFFER, 0)
        builtRailwayModels = gpuRailwayStaticTrack != null && gpuRailwayDynamicModels.isNotEmpty()
    }

    private fun ensureKuthiranTunnelMeshes() {
        if (builtKuthiranEnv) return
        val parts = KuthiranTunnelEnvironmentSystem.ensureLoaded(context)
        if (parts.isEmpty()) return

        if (kuthiranExtAtlasTexId == 0) {
            kuthiranExtAtlasTexId = uploadSingleAtlasTexture2D("kuthiran_exterior_atlas.png")
        }
        if (kuthiranIntAtlasTexId == 0) {
            kuthiranIntAtlasTexId = uploadSingleAtlasTexture2D("kuthiran_interior_atlas.png")
        }
        if (kuthiranExtAtlasTexId == 0 || kuthiranIntAtlasTexId == 0) return

        gpuKuthiranParts.clear()
        for (i in parts.indices) {
            val part = parts[i]
            if (part.vertexFloats.isEmpty() || part.indicesShorts.isEmpty()) continue

            val bufs = IntArray(2)
            GLES30.glGenBuffers(2, bufs, 0)
            val vboId = bufs[0]
            val iboId = bufs[1]

            val vBuf: FloatBuffer = ByteBuffer.allocateDirect(part.vertexFloats.size * 4)
                .order(ByteOrder.nativeOrder())
                .asFloatBuffer()
                .apply { put(part.vertexFloats); position(0) }
            GLES30.glBindBuffer(GLES30.GL_ARRAY_BUFFER, vboId)
            GLES30.glBufferData(GLES30.GL_ARRAY_BUFFER, part.vertexFloats.size * 4, vBuf, GLES30.GL_STATIC_DRAW)

            val iBuf: ShortBuffer = ByteBuffer.allocateDirect(part.indicesShorts.size * 2)
                .order(ByteOrder.nativeOrder())
                .asShortBuffer()
                .apply { put(part.indicesShorts); position(0) }
            GLES30.glBindBuffer(GLES30.GL_ELEMENT_ARRAY_BUFFER, iboId)
            GLES30.glBufferData(GLES30.GL_ELEMENT_ARRAY_BUFFER, part.indicesShorts.size * 2, iBuf, GLES30.GL_STATIC_DRAW)

            gpuKuthiranParts.add(
                GpuKuthiranPart(
                    name = part.name,
                    atlasId = part.atlasId,
                    vboId = vboId,
                    iboId = iboId,
                    indexCount = part.indicesShorts.size
                )
            )
        }

        GLES30.glBindBuffer(GLES30.GL_ELEMENT_ARRAY_BUFFER, 0)
        GLES30.glBindBuffer(GLES30.GL_ARRAY_BUFFER, 0)
        builtKuthiranEnv = gpuKuthiranParts.isNotEmpty()
    }

    private fun ensurePeechiDamMeshes(roads: List<ThrissurOsmRoad>) {
        if (builtPeechiDam) return
        val meshes = PeechiDamEnvironmentSystem.getOrBuildMeshes(roads)

        if (peechiMatArrayTexId == 0) {
            val tiles = PeechiDamAtlasBaker.createMaterialTileArray()
            peechiMatArrayTexId = uploadBitmapListTextureArray(tiles)
            for (b in tiles) b.recycle()
        }
        if (peechiSignTexId == 0) {
            val signBmp = PeechiDamAtlasBaker.createSignageAtlas()
            peechiSignTexId = uploadPeechiBitmapTexture2D(signBmp)
            signBmp.recycle()
        }
        if (peechiMatArrayTexId == 0 || peechiSignTexId == 0) return

        fun uploadFloatVbo(data: FloatArray): Int {
            if (data.isEmpty()) return 0
            val ids = IntArray(1)
            GLES30.glGenBuffers(1, ids, 0)
            val id = ids[0]
            if (id == 0) return 0
            val buf: FloatBuffer = ByteBuffer.allocateDirect(data.size * 4)
                .order(ByteOrder.nativeOrder())
                .asFloatBuffer()
                .apply { put(data); position(0) }
            GLES30.glBindBuffer(GLES30.GL_ARRAY_BUFFER, id)
            GLES30.glBufferData(GLES30.GL_ARRAY_BUFFER, data.size * 4, buf, GLES30.GL_STATIC_DRAW)
            return id
        }

        peechiStaticVbo = uploadFloatVbo(meshes.staticFloats)
        peechiStaticVerts = meshes.staticVertexCount
        peechiGatesVbo = uploadFloatVbo(meshes.gatesFloats)
        peechiGatesVerts = meshes.gatesVertexCount
        peechiSignVbo = uploadFloatVbo(meshes.signFloats)
        peechiSignVerts = meshes.signVertexCount
        peechiCascadeVbo = uploadFloatVbo(meshes.cascadeFloats)
        peechiCascadeVerts = meshes.cascadeVertexCount
        peechiMistVbo = uploadFloatVbo(meshes.mistFloats)
        peechiMistVerts = meshes.mistVertexCount

        GLES30.glBindBuffer(GLES30.GL_ARRAY_BUFFER, 0)
        builtPeechiDam = peechiStaticVbo != 0 && peechiStaticVerts > 0
    }

    private fun uploadBitmapListTextureArray(bitmaps: List<Bitmap>): Int {
        if (bitmaps.isEmpty()) return 0
        val tileW = bitmaps[0].width
        val tileH = bitmaps[0].height
        val totalLayers = bitmaps.size

        val texIds = IntArray(1)
        GLES30.glGenTextures(1, texIds, 0)
        val tid = texIds[0]
        if (tid == 0) return 0

        GLES30.glBindTexture(GLES30.GL_TEXTURE_2D_ARRAY, tid)
        GLES30.glTexImage3D(
            GLES30.GL_TEXTURE_2D_ARRAY,
            0,
            GLES30.GL_RGBA8,
            tileW,
            tileH,
            totalLayers,
            0,
            GLES30.GL_RGBA,
            GLES30.GL_UNSIGNED_BYTE,
            null
        )

        val pixels = IntArray(tileW * tileH)
        val rgbaBytes = ByteBuffer.allocateDirect(tileW * tileH * 4).order(ByteOrder.nativeOrder())
        val rgbaInts = rgbaBytes.asIntBuffer()
        val isLittleEndian = ByteOrder.nativeOrder() == ByteOrder.LITTLE_ENDIAN

        for (layer in 0 until totalLayers) {
            val bmp = bitmaps[layer]
            bmp.getPixels(pixels, 0, tileW, 0, 0, tileW, tileH)
            if (isLittleEndian) {
                for (i in pixels.indices) {
                    val p = pixels[i]
                    pixels[i] = (p and 0xFF00FF00.toInt()) or
                        ((p and 0x00FF0000) ushr 16) or
                        ((p and 0x000000FF) shl 16)
                }
            }
            rgbaInts.clear()
            rgbaInts.put(pixels)
            rgbaBytes.position(0)
            GLES30.glTexSubImage3D(
                GLES30.GL_TEXTURE_2D_ARRAY,
                0,
                0, 0, layer,
                tileW, tileH, 1,
                GLES30.GL_RGBA,
                GLES30.GL_UNSIGNED_BYTE,
                rgbaBytes
            )
        }
        GLES30.glGenerateMipmap(GLES30.GL_TEXTURE_2D_ARRAY)
        GLES30.glTexParameteri(GLES30.GL_TEXTURE_2D_ARRAY, GLES30.GL_TEXTURE_MIN_FILTER, GLES30.GL_LINEAR_MIPMAP_LINEAR)
        GLES30.glTexParameteri(GLES30.GL_TEXTURE_2D_ARRAY, GLES30.GL_TEXTURE_MAG_FILTER, GLES30.GL_LINEAR)
        GLES30.glTexParameteri(GLES30.GL_TEXTURE_2D_ARRAY, GLES30.GL_TEXTURE_WRAP_S, GLES30.GL_REPEAT)
        GLES30.glTexParameteri(GLES30.GL_TEXTURE_2D_ARRAY, GLES30.GL_TEXTURE_WRAP_T, GLES30.GL_REPEAT)
        if (maxSupportedAnisotropy > 1.0f) {
            GLES30.glTexParameterf(GLES30.GL_TEXTURE_2D_ARRAY, 0x84FE, maxSupportedAnisotropy.coerceAtMost(8.0f))
        }
        GLES30.glBindTexture(GLES30.GL_TEXTURE_2D_ARRAY, 0)
        return tid
    }

    private fun uploadPeechiBitmapTexture2D(bmp: Bitmap): Int {
        val texIds = IntArray(1)
        GLES30.glGenTextures(1, texIds, 0)
        val tid = texIds[0]
        if (tid == 0) return 0
        GLES30.glBindTexture(GLES30.GL_TEXTURE_2D, tid)
        GLUtils.texImage2D(GLES30.GL_TEXTURE_2D, 0, bmp, 0)
        GLES30.glGenerateMipmap(GLES30.GL_TEXTURE_2D)
        GLES30.glTexParameteri(GLES30.GL_TEXTURE_2D, GLES30.GL_TEXTURE_MIN_FILTER, GLES30.GL_LINEAR_MIPMAP_LINEAR)
        GLES30.glTexParameteri(GLES30.GL_TEXTURE_2D, GLES30.GL_TEXTURE_MAG_FILTER, GLES30.GL_LINEAR)
        GLES30.glTexParameteri(GLES30.GL_TEXTURE_2D, GLES30.GL_TEXTURE_WRAP_S, GLES30.GL_CLAMP_TO_EDGE)
        GLES30.glTexParameteri(GLES30.GL_TEXTURE_2D, GLES30.GL_TEXTURE_WRAP_T, GLES30.GL_CLAMP_TO_EDGE)
        if (maxSupportedAnisotropy > 1.0f) {
            GLES30.glTexParameterf(GLES30.GL_TEXTURE_2D, 0x84FE, maxSupportedAnisotropy.coerceAtMost(8.0f))
        }
        GLES30.glBindTexture(GLES30.GL_TEXTURE_2D, 0)
        return tid
    }

    private fun drawPeechiDamEnvironment(
        gateLiftFrac: Float,
        camEye: Vec3,
        right: Vec3,
        up: Vec3,
        fwd: Vec3,
        projScaleX: Float,
        projScaleY: Float,
        depthA: Float,
        depthB: Float
    ) {
        if (camEye.x < 2500f || camEye.z < -450f || camEye.z > 700f) return
        if (ensurePeechiDamProgram() == 0) return

        GLES30.glDisable(GLES30.GL_BLEND)
        GLES30.glEnable(GLES30.GL_DEPTH_TEST)
        GLES30.glDepthMask(true)
        GLES30.glUseProgram(peechiDamProg)
        setCameraUniforms(peechiDamCamLocs, camEye, right, up, fwd, projScaleX, projScaleY, depthA, depthB)

        GLES30.glActiveTexture(GLES30.GL_TEXTURE0)
        GLES30.glBindTexture(GLES30.GL_TEXTURE_2D_ARRAY, peechiMatArrayTexId)
        GLES30.glUniform1i(uPeechiTexArrayLoc, 0)
        GLES30.glActiveTexture(GLES30.GL_TEXTURE1)
        GLES30.glBindTexture(GLES30.GL_TEXTURE_2D, peechiSignTexId)
        GLES30.glUniform1i(uPeechiSignAtlasLoc, 1)

        val stride = PeechiDamEnvironmentSystem.FLOATS_PER_VERTEX * 4
        GLES30.glEnableVertexAttribArray(0)
        GLES30.glEnableVertexAttribArray(1)
        GLES30.glEnableVertexAttribArray(2)
        GLES30.glEnableVertexAttribArray(3)
        GLES30.glVertexAttribDivisor(0, 0)
        GLES30.glVertexAttribDivisor(1, 0)
        GLES30.glVertexAttribDivisor(2, 0)
        GLES30.glVertexAttribDivisor(3, 0)

        fun drawPeechiVbo(vboId: Int, vertCount: Int, yOffset: Float) {
            if (vboId == 0 || vertCount <= 0) return
            GLES30.glUniform1f(uPeechiYOffsetLoc, yOffset)
            GLES30.glBindBuffer(GLES30.GL_ARRAY_BUFFER, vboId)
            GLES30.glVertexAttribPointer(0, 3, GLES30.GL_FLOAT, false, stride, 0)
            GLES30.glVertexAttribPointer(1, 3, GLES30.GL_FLOAT, false, stride, 3 * 4)
            GLES30.glVertexAttribPointer(2, 2, GLES30.GL_FLOAT, false, stride, 6 * 4)
            GLES30.glVertexAttribPointer(3, 2, GLES30.GL_FLOAT, false, stride, 8 * 4)
            GLES30.glDrawArrays(GLES30.GL_TRIANGLES, 0, vertCount)
            frameDrawCalls++
            frameLandmarkDraws++
            frameTriangles += vertCount / 3
        }

        // Pass 1: Static dam, courtyard, promenade, gardens, check-post & hills (slight polygon offset prevents asphalt z-fighting)
        GLES30.glEnable(GLES30.GL_POLYGON_OFFSET_FILL)
        GLES30.glPolygonOffset(-0.5f, -1.0f)
        drawPeechiVbo(peechiStaticVbo, peechiStaticVerts, 0f)
        GLES30.glDisable(GLES30.GL_POLYGON_OFFSET_FILL)

        // Pass 2: 4 Animated Steel Spillway Gates lifted smoothly by spillway control
        val liftM = gateLiftFrac.coerceIn(0f, 1f) * PeechiDamEnvironmentSystem.SPILLWAY_OPEN_LIFT_M
        drawPeechiVbo(peechiGatesVbo, peechiGatesVerts, liftM)

        // Pass 3: Bilingual Malayalam + English Signboards
        drawPeechiVbo(peechiSignVbo, peechiSignVerts, 0f)

        GLES30.glDisableVertexAttribArray(0)
        GLES30.glDisableVertexAttribArray(1)
        GLES30.glDisableVertexAttribArray(2)
        GLES30.glDisableVertexAttribArray(3)
        GLES30.glBindBuffer(GLES30.GL_ARRAY_BUFFER, 0)
        GLES30.glActiveTexture(GLES30.GL_TEXTURE1)
        GLES30.glBindTexture(GLES30.GL_TEXTURE_2D, 0)
        GLES30.glActiveTexture(GLES30.GL_TEXTURE0)
        GLES30.glBindTexture(GLES30.GL_TEXTURE_2D_ARRAY, 0)
    }

    private fun drawPeechiSpillwayWater(
        simTimeSec: Float,
        camEye: Vec3,
        right: Vec3,
        up: Vec3,
        fwd: Vec3,
        projScaleX: Float,
        projScaleY: Float,
        depthA: Float,
        depthB: Float
    ) {
        if (camEye.x < 2850f || camEye.z < -260f || camEye.z > 520f) return
        GLES30.glUseProgram(waterProg)
        setCameraUniforms(waterCamLocs, camEye, right, up, fwd, projScaleX, projScaleY, depthA, depthB)
        GLES30.glUniform1f(uWaterTimeLoc, simTimeSec % 3600.0f)

        val stride = ThrissurAnimatedWaterBuilder.FLOATS_PER_VERTEX * 4
        GLES30.glEnable(GLES30.GL_DEPTH_TEST)
        GLES30.glEnable(GLES30.GL_BLEND)
        GLES30.glBlendFunc(GLES30.GL_SRC_ALPHA, GLES30.GL_ONE_MINUS_SRC_ALPHA)
        GLES30.glEnableVertexAttribArray(0)
        GLES30.glEnableVertexAttribArray(1)
        GLES30.glEnableVertexAttribArray(2)
        GLES30.glEnableVertexAttribArray(3)

        if (peechiCascadeVbo != 0 && peechiCascadeVerts > 0) {
            GLES30.glDepthMask(true)
            GLES30.glBindBuffer(GLES30.GL_ARRAY_BUFFER, peechiCascadeVbo)
            GLES30.glVertexAttribPointer(0, 3, GLES30.GL_FLOAT, false, stride, 0)
            GLES30.glVertexAttribPointer(1, 3, GLES30.GL_FLOAT, false, stride, 3 * 4)
            GLES30.glVertexAttribPointer(2, 2, GLES30.GL_FLOAT, false, stride, 6 * 4)
            GLES30.glVertexAttribPointer(3, 2, GLES30.GL_FLOAT, false, stride, 8 * 4)
            GLES30.glDrawArrays(GLES30.GL_TRIANGLES, 0, peechiCascadeVerts)
            frameDrawCalls++
            frameLandmarkDraws++
            frameTriangles += peechiCascadeVerts / 3
        }
        if (peechiMistVbo != 0 && peechiMistVerts > 0) {
            GLES30.glDepthMask(false)
            GLES30.glBindBuffer(GLES30.GL_ARRAY_BUFFER, peechiMistVbo)
            GLES30.glVertexAttribPointer(0, 3, GLES30.GL_FLOAT, false, stride, 0)
            GLES30.glVertexAttribPointer(1, 3, GLES30.GL_FLOAT, false, stride, 3 * 4)
            GLES30.glVertexAttribPointer(2, 2, GLES30.GL_FLOAT, false, stride, 6 * 4)
            GLES30.glVertexAttribPointer(3, 2, GLES30.GL_FLOAT, false, stride, 8 * 4)
            GLES30.glDrawArrays(GLES30.GL_TRIANGLES, 0, peechiMistVerts)
            frameDrawCalls++
            frameLandmarkDraws++
            frameTriangles += peechiMistVerts / 3
            GLES30.glDepthMask(true)
        }
        GLES30.glDisableVertexAttribArray(0)
        GLES30.glDisableVertexAttribArray(1)
        GLES30.glDisableVertexAttribArray(2)
        GLES30.glDisableVertexAttribArray(3)
        GLES30.glBindBuffer(GLES30.GL_ARRAY_BUFFER, 0)
    }

    private fun uploadSingleAtlasTexture2D(assetName: String): Int {
        return try {
            val opts = BitmapFactory.Options().apply { inScaled = false }
            val bmp = context.assets.open(assetName).use {
                BitmapFactory.decodeStream(it, null, opts)
            } ?: return 0

            val texIds = IntArray(1)
            GLES30.glGenTextures(1, texIds, 0)
            val tid = texIds[0]
            if (tid == 0) {
                bmp.recycle()
                return 0
            }

            GLES30.glBindTexture(GLES30.GL_TEXTURE_2D, tid)
            GLUtils.texImage2D(GLES30.GL_TEXTURE_2D, 0, bmp, 0)
            GLES30.glGenerateMipmap(GLES30.GL_TEXTURE_2D)
            GLES30.glTexParameteri(GLES30.GL_TEXTURE_2D, GLES30.GL_TEXTURE_MIN_FILTER, GLES30.GL_LINEAR_MIPMAP_LINEAR)
            GLES30.glTexParameteri(GLES30.GL_TEXTURE_2D, GLES30.GL_TEXTURE_MAG_FILTER, GLES30.GL_LINEAR)
            GLES30.glTexParameteri(GLES30.GL_TEXTURE_2D, GLES30.GL_TEXTURE_WRAP_S, GLES30.GL_CLAMP_TO_EDGE)
            GLES30.glTexParameteri(GLES30.GL_TEXTURE_2D, GLES30.GL_TEXTURE_WRAP_T, GLES30.GL_CLAMP_TO_EDGE)
            GLES30.glBindTexture(GLES30.GL_TEXTURE_2D, 0)
            bmp.recycle()
            tid
        } catch (_: Throwable) {
            0
        }
    }

    private fun drawKuthiranTunnelEntrances(
        camEye: Vec3,
        right: Vec3,
        up: Vec3,
        fwd: Vec3,
        projScaleX: Float,
        projScaleY: Float,
        depthA: Float,
        depthB: Float
    ) {
        // Broad-phase corridor check around Kuthiran (X=1520..3760, Z=500..1780)
        if (camEye.x < 1520f || camEye.x > 3760f || abs(camEye.z - Zone2Nh544KuthiranRenderer.KUTHIRAN_CORRIDOR_CENTER_Z) > 660f) {
            return
        }

        if (ensureKuthiranEnvProgram() == 0) return
        GLES30.glDisable(GLES30.GL_BLEND)
        GLES30.glUseProgram(kuthiranEnvProg)
        setCameraUniforms(kuthiranEnvCamLocs, camEye, right, up, fwd, projScaleX, projScaleY, depthA, depthB)

        val vertStride = 10 * 4
        GLES30.glEnableVertexAttribArray(0)
        GLES30.glEnableVertexAttribArray(1)
        GLES30.glEnableVertexAttribArray(2)
        GLES30.glEnableVertexAttribArray(3)
        GLES30.glVertexAttribDivisor(0, 0)
        GLES30.glVertexAttribDivisor(1, 0)
        GLES30.glVertexAttribDivisor(2, 0)
        GLES30.glVertexAttribDivisor(3, 0)

        GLES30.glActiveTexture(GLES30.GL_TEXTURE0)
        GLES30.glUniform1i(uKuthiranAtlasLoc, 0)

        // PASS A: Portal landscapes and the mountain ridge use the same exterior atlas.
        GLES30.glBindTexture(GLES30.GL_TEXTURE_2D, kuthiranExtAtlasTexId)
        GLES30.glUniform1f(uKuthiranIsInteriorLoc, 0.0f)

        val placements = KuthiranTunnelEnvironmentSystem.ENTRANCE_PLACEMENTS
        for (part in gpuKuthiranParts) {
            if (part.atlasId != KuthiranTunnelEnvironmentSystem.ATLAS_EXTERIOR) continue
            val isRidge = part.name == KuthiranTunnelEnvironmentSystem.RIDGE_PART
            val isTerrain = isRidge || part.name == "rock_and_hill"
            val placementCount = if (isRidge) 1 else placements.size
            GLES30.glBindBuffer(GLES30.GL_ARRAY_BUFFER, part.vboId)
            GLES30.glVertexAttribPointer(0, 3, GLES30.GL_FLOAT, false, vertStride, 0)
            GLES30.glVertexAttribPointer(1, 3, GLES30.GL_FLOAT, false, vertStride, 3 * 4)
            GLES30.glVertexAttribPointer(2, 2, GLES30.GL_FLOAT, false, vertStride, 6 * 4)
            GLES30.glVertexAttribPointer(3, 2, GLES30.GL_FLOAT, false, vertStride, 8 * 4)
            GLES30.glBindBuffer(GLES30.GL_ELEMENT_ARRAY_BUFFER, part.iboId)

            for (pIdx in 0 until placementCount) {
                val p = placements[pIdx]
                val dx = p.pivotX - camEye.x
                val dz = p.pivotZ - camEye.z
                if (!isTerrain && dx * dx + dz * dz > 640f * 640f) continue
                GLES30.glUniform4f(uKuthiranPortalXformLoc, p.pivotX, p.pivotZ, p.dirZtoX, p.dirXtoZ)
                GLES30.glDrawElements(GLES30.GL_TRIANGLES, part.indexCount, GLES30.GL_UNSIGNED_SHORT, 0)
                frameDrawCalls++
                frameLandmarkDraws++
                frameTriangles += part.indexCount / 3
            }
        }

        // PASS B: Interior 1024x1024 Atlas (seamless 955m drivable 3-lane twin tunnel tubes!)
        GLES30.glBindTexture(GLES30.GL_TEXTURE_2D, kuthiranIntAtlasTexId)
        GLES30.glUniform1f(uKuthiranIsInteriorLoc, 1.0f)
        GLES30.glEnable(GLES30.GL_POLYGON_OFFSET_FILL)
        GLES30.glPolygonOffset(-0.75f, -0.75f)

        val interiorSegs = KuthiranTunnelEnvironmentSystem.TUNNEL_INTERIOR_SEGMENTS
        for (mIdx in 0 until gpuKuthiranParts.size) {
            val part = gpuKuthiranParts[mIdx]
            if (part.atlasId != KuthiranTunnelEnvironmentSystem.ATLAS_INTERIOR) continue

            GLES30.glBindBuffer(GLES30.GL_ARRAY_BUFFER, part.vboId)
            GLES30.glVertexAttribPointer(0, 3, GLES30.GL_FLOAT, false, vertStride, 0)
            GLES30.glVertexAttribPointer(1, 3, GLES30.GL_FLOAT, false, vertStride, 3 * 4)
            GLES30.glVertexAttribPointer(2, 2, GLES30.GL_FLOAT, false, vertStride, 6 * 4)
            GLES30.glVertexAttribPointer(3, 2, GLES30.GL_FLOAT, false, vertStride, 8 * 4)
            GLES30.glBindBuffer(GLES30.GL_ELEMENT_ARRAY_BUFFER, part.iboId)

            for (sIdx in interiorSegs.indices) {
                val seg = interiorSegs[sIdx]
                val midX = seg.pivotX - seg.dirZtoX * 100f
                val dx = midX - camEye.x
                val dz = seg.pivotZ - camEye.z
                if (dx * dx + dz * dz > 560f * 560f) continue

                GLES30.glUniform4f(uKuthiranPortalXformLoc, seg.pivotX, seg.pivotZ, seg.dirZtoX, seg.dirXtoZ)
                GLES30.glDrawElements(GLES30.GL_TRIANGLES, part.indexCount, GLES30.GL_UNSIGNED_SHORT, 0)
                frameDrawCalls++
                frameLandmarkDraws++
                frameTriangles += part.indexCount / 3
            }
        }
        GLES30.glDisable(GLES30.GL_POLYGON_OFFSET_FILL)

        GLES30.glDisableVertexAttribArray(3)
        GLES30.glDisableVertexAttribArray(2)
        GLES30.glDisableVertexAttribArray(1)
        GLES30.glDisableVertexAttribArray(0)
        GLES30.glBindBuffer(GLES30.GL_ELEMENT_ARRAY_BUFFER, 0)
        GLES30.glBindBuffer(GLES30.GL_ARRAY_BUFFER, 0)
        GLES30.glBindTexture(GLES30.GL_TEXTURE_2D, 0)
        GLES30.glEnable(GLES30.GL_BLEND)
    }

    /**
     * Loads a 256x256-tiled PNG texture atlas from `assets/` into an OpenGL ES 3.0 `GL_TEXTURE_2D_ARRAY`
     * with `GL_REPEAT` wrap mode and hardware mipmaps so tiled UV coordinates (> 1.0) repeat seamlessly
     * without bleeding across adjacent atlas tiles.
     */
    private fun uploadAtlasTextureArray(assetName: String, tileSize: Int = 256): Int {
        return try {
            val opts = BitmapFactory.Options().apply { inScaled = false }
            val atlasBmp = context.assets.open(assetName).use {
                BitmapFactory.decodeStream(it, null, opts)
            } ?: return 0

            val tileW = tileSize
            val tileH = tileSize
            val cols = (atlasBmp.width / tileW).coerceAtLeast(1)
            val rows = (atlasBmp.height / tileH).coerceAtLeast(1)
            val totalLayers = cols * rows

            val texIds = IntArray(1)
            GLES30.glGenTextures(1, texIds, 0)
            val tid = texIds[0]
            if (tid == 0) {
                atlasBmp.recycle()
                return 0
            }

            GLES30.glBindTexture(GLES30.GL_TEXTURE_2D_ARRAY, tid)
            GLES30.glTexImage3D(
                GLES30.GL_TEXTURE_2D_ARRAY,
                0,
                GLES30.GL_RGBA8,
                tileW,
                tileH,
                totalLayers,
                0,
                GLES30.GL_RGBA,
                GLES30.GL_UNSIGNED_BYTE,
                null
            )

            val pixels = IntArray(tileW * tileH)
            val rgbaBytes = ByteBuffer.allocateDirect(tileW * tileH * 4).order(ByteOrder.nativeOrder())
            val rgbaInts = rgbaBytes.asIntBuffer()
            val isLittleEndian = ByteOrder.nativeOrder() == ByteOrder.LITTLE_ENDIAN

            for (layer in 0 until totalLayers) {
                val gx = (layer % cols) * tileW
                val gy = (layer / cols) * tileH
                atlasBmp.getPixels(pixels, 0, tileW, gx, gy, tileW, tileH)
                if (isLittleEndian) {
                    for (i in 0 until pixels.size) {
                        val p = pixels[i]
                        // ARGB -> ABGR little-endian int = RGBA bytes in memory
                        pixels[i] = (p and 0xFF00FF00.toInt()) or ((p and 0x00FF0000) ushr 16) or ((p and 0x000000FF) shl 16)
                    }
                    rgbaInts.clear()
                    rgbaInts.put(pixels)
                    rgbaBytes.position(0)
                } else {
                    rgbaBytes.clear()
                    for (p in pixels) {
                        rgbaBytes.put(((p ushr 16) and 0xFF).toByte())
                        rgbaBytes.put(((p ushr 8) and 0xFF).toByte())
                        rgbaBytes.put((p and 0xFF).toByte())
                        rgbaBytes.put(((p ushr 24) and 0xFF).toByte())
                    }
                    rgbaBytes.position(0)
                }
                GLES30.glTexSubImage3D(
                    GLES30.GL_TEXTURE_2D_ARRAY,
                    0,
                    0, 0, layer,
                    tileW, tileH, 1,
                    GLES30.GL_RGBA,
                    GLES30.GL_UNSIGNED_BYTE,
                    rgbaBytes
                )
            }

            GLES30.glGenerateMipmap(GLES30.GL_TEXTURE_2D_ARRAY)
            GLES30.glTexParameteri(GLES30.GL_TEXTURE_2D_ARRAY, GLES30.GL_TEXTURE_MIN_FILTER, GLES30.GL_LINEAR_MIPMAP_LINEAR)
            GLES30.glTexParameteri(GLES30.GL_TEXTURE_2D_ARRAY, GLES30.GL_TEXTURE_MAG_FILTER, GLES30.GL_LINEAR)
            GLES30.glTexParameteri(GLES30.GL_TEXTURE_2D_ARRAY, GLES30.GL_TEXTURE_WRAP_S, GLES30.GL_REPEAT)
            GLES30.glTexParameteri(GLES30.GL_TEXTURE_2D_ARRAY, GLES30.GL_TEXTURE_WRAP_T, GLES30.GL_REPEAT)
            GLES30.glBindTexture(GLES30.GL_TEXTURE_2D_ARRAY, 0)

            atlasBmp.recycle()
            tid
        } catch (_: Throwable) {
            0
        }
    }

    /**
     * Uploads ONLY the 7 structural non-text tiles from `thrissur_fuel_station_atlas.png`
     * (concrete forecourt, hazard stripes, ceiling, roof, wall tiles, shelves, PBR swatches)
     * so all 17 signage/dispenser layers can live in dedicated ultra-HD aspect-matched arrays.
     */
    private fun uploadFuelStationBaseArray(assetName: String, tileSize: Int = 512): Int {
        return try {
            val opts = BitmapFactory.Options().apply { inScaled = false }
            val atlasBmp = context.assets.open(assetName).use {
                BitmapFactory.decodeStream(it, null, opts)
            } ?: return 0

            val cols = (atlasBmp.width / tileSize).coerceAtLeast(1)
            val srcLayers = FuelStationPremiumSignageBaker.BASE_SOURCE_LAYERS
            val totalLayers = srcLayers.size

            val texIds = IntArray(1)
            GLES30.glGenTextures(1, texIds, 0)
            val tid = texIds[0]
            if (tid == 0) {
                atlasBmp.recycle()
                return 0
            }

            GLES30.glBindTexture(GLES30.GL_TEXTURE_2D_ARRAY, tid)
            GLES30.glTexImage3D(
                GLES30.GL_TEXTURE_2D_ARRAY, 0, GLES30.GL_RGBA8,
                tileSize, tileSize, totalLayers, 0,
                GLES30.GL_RGBA, GLES30.GL_UNSIGNED_BYTE, null
            )

            val pixels = IntArray(tileSize * tileSize)
            val rgbaBytes = ByteBuffer.allocateDirect(tileSize * tileSize * 4).order(ByteOrder.nativeOrder())
            val rgbaInts = rgbaBytes.asIntBuffer()
            val isLittleEndian = ByteOrder.nativeOrder() == ByteOrder.LITTLE_ENDIAN

            for (dstLayer in 0 until totalLayers) {
                val srcLayer = srcLayers[dstLayer]
                val gx = (srcLayer % cols) * tileSize
                val gy = (srcLayer / cols) * tileSize
                atlasBmp.getPixels(pixels, 0, tileSize, gx, gy, tileSize, tileSize)
                packArgbPixelsToRgbaBuffer(pixels, rgbaBytes, rgbaInts, isLittleEndian)
                GLES30.glTexSubImage3D(
                    GLES30.GL_TEXTURE_2D_ARRAY, 0,
                    0, 0, dstLayer, tileSize, tileSize, 1,
                    GLES30.GL_RGBA, GLES30.GL_UNSIGNED_BYTE, rgbaBytes
                )
            }

            GLES30.glGenerateMipmap(GLES30.GL_TEXTURE_2D_ARRAY)
            GLES30.glTexParameteri(GLES30.GL_TEXTURE_2D_ARRAY, GLES30.GL_TEXTURE_MIN_FILTER, GLES30.GL_LINEAR_MIPMAP_LINEAR)
            GLES30.glTexParameteri(GLES30.GL_TEXTURE_2D_ARRAY, GLES30.GL_TEXTURE_MAG_FILTER, GLES30.GL_LINEAR)
            GLES30.glTexParameteri(GLES30.GL_TEXTURE_2D_ARRAY, GLES30.GL_TEXTURE_WRAP_S, GLES30.GL_REPEAT)
            GLES30.glTexParameteri(GLES30.GL_TEXTURE_2D_ARRAY, GLES30.GL_TEXTURE_WRAP_T, GLES30.GL_REPEAT)
            GLES30.glBindTexture(GLES30.GL_TEXTURE_2D_ARRAY, 0)

            atlasBmp.recycle()
            tid
        } catch (_: Throwable) {
            0
        }
    }

    /**
     * Bakes and uploads a procedural ultra-HD `GL_TEXTURE_2D_ARRAY` using a single recycled scratch
     * Bitmap, hardware trilinear mipmaps, and maximum supported anisotropic filtering.
     */
    private fun uploadBakedSignageTextureArray(
        texW: Int,
        texH: Int,
        layerCount: Int,
        wrapS: Int,
        wrapT: Int,
        bakeLayer: (layerIndex: Int, outBmp: Bitmap) -> Unit
    ): Int {
        return try {
            val texIds = IntArray(1)
            GLES30.glGenTextures(1, texIds, 0)
            val tid = texIds[0]
            if (tid == 0) return 0

            GLES30.glBindTexture(GLES30.GL_TEXTURE_2D_ARRAY, tid)
            GLES30.glTexImage3D(
                GLES30.GL_TEXTURE_2D_ARRAY, 0, GLES30.GL_RGBA8,
                texW, texH, layerCount, 0,
                GLES30.GL_RGBA, GLES30.GL_UNSIGNED_BYTE, null
            )

            val scratchBmp = Bitmap.createBitmap(texW, texH, Bitmap.Config.ARGB_8888)
            val pixels = IntArray(texW * texH)
            val rgbaBytes = ByteBuffer.allocateDirect(texW * texH * 4).order(ByteOrder.nativeOrder())
            val rgbaInts = rgbaBytes.asIntBuffer()
            val isLittleEndian = ByteOrder.nativeOrder() == ByteOrder.LITTLE_ENDIAN

            for (layer in 0 until layerCount) {
                scratchBmp.eraseColor(android.graphics.Color.TRANSPARENT)
                bakeLayer(layer, scratchBmp)
                scratchBmp.getPixels(pixels, 0, texW, 0, 0, texW, texH)
                packArgbPixelsToRgbaBuffer(pixels, rgbaBytes, rgbaInts, isLittleEndian)
                GLES30.glTexSubImage3D(
                    GLES30.GL_TEXTURE_2D_ARRAY, 0,
                    0, 0, layer, texW, texH, 1,
                    GLES30.GL_RGBA, GLES30.GL_UNSIGNED_BYTE, rgbaBytes
                )
            }
            scratchBmp.recycle()

            GLES30.glGenerateMipmap(GLES30.GL_TEXTURE_2D_ARRAY)
            GLES30.glTexParameteri(GLES30.GL_TEXTURE_2D_ARRAY, GLES30.GL_TEXTURE_MIN_FILTER, GLES30.GL_LINEAR_MIPMAP_LINEAR)
            GLES30.glTexParameteri(GLES30.GL_TEXTURE_2D_ARRAY, GLES30.GL_TEXTURE_MAG_FILTER, GLES30.GL_LINEAR)
            GLES30.glTexParameteri(GLES30.GL_TEXTURE_2D_ARRAY, GLES30.GL_TEXTURE_WRAP_S, wrapS)
            GLES30.glTexParameteri(GLES30.GL_TEXTURE_2D_ARRAY, GLES30.GL_TEXTURE_WRAP_T, wrapT)
            GLES30.glBindTexture(GLES30.GL_TEXTURE_2D_ARRAY, 0)
            tid
        } catch (_: Throwable) {
            0
        }
    }

    private fun packArgbPixelsToRgbaBuffer(
        pixels: IntArray,
        rgbaBytes: ByteBuffer,
        rgbaInts: java.nio.IntBuffer,
        isLittleEndian: Boolean
    ) {
        if (isLittleEndian) {
            for (i in 0 until pixels.size) {
                val p = pixels[i]
                pixels[i] = (p and 0xFF00FF00.toInt()) or ((p and 0x00FF0000) ushr 16) or ((p and 0x000000FF) shl 16)
            }
            rgbaInts.clear()
            rgbaInts.put(pixels)
            rgbaBytes.position(0)
        } else {
            rgbaBytes.clear()
            for (p in pixels) {
                rgbaBytes.put(((p ushr 16) and 0xFF).toByte())
                rgbaBytes.put(((p ushr 8) and 0xFF).toByte())
                rgbaBytes.put((p and 0xFF).toByte())
                rgbaBytes.put(((p ushr 24) and 0xFF).toByte())
            }
            rgbaBytes.position(0)
        }
    }

    private fun queryMaxAnisotropy(): Float {
        return try {
            val exts = GLES30.glGetString(GLES30.GL_EXTENSIONS) ?: ""
            if (!exts.contains("GL_EXT_texture_filter_anisotropic")) return 1.0f
            val buf = FloatArray(1)
            GLES30.glGetFloatv(GL_MAX_TEXTURE_MAX_ANISOTROPY_EXT, buf, 0)
            buf[0].coerceIn(1.0f, 16.0f)
        } catch (_: Throwable) {
            1.0f
        }
    }

    private fun applyAnisotropicFiltering(target: Int) {
        if (maxSupportedAnisotropy > 1.0f) {
            GLES30.glTexParameterf(target, GL_TEXTURE_MAX_ANISOTROPY_EXT, maxSupportedAnisotropy)
        }
    }

    private fun cacheCamUniformLocs(prog: Int, out: CamUniformLocs) {
        out.eye = GLES30.glGetUniformLocation(prog, "uCamEye")
        out.right = GLES30.glGetUniformLocation(prog, "uCamRight")
        out.up = GLES30.glGetUniformLocation(prog, "uCamUp")
        out.fwd = GLES30.glGetUniformLocation(prog, "uCamFwd")
        out.proj = GLES30.glGetUniformLocation(prog, "uProjParams")
    }

    private fun setCameraUniforms(
        locs: CamUniformLocs,
        camEye: Vec3,
        right: Vec3,
        up: Vec3,
        fwd: Vec3,
        projScaleX: Float,
        projScaleY: Float,
        depthA: Float,
        depthB: Float
    ) {
        GLES30.glUniform3f(locs.eye, camEye.x, camEye.y, camEye.z)
        GLES30.glUniform3f(locs.right, right.x, right.y, right.z)
        GLES30.glUniform3f(locs.up, up.x, up.y, up.z)
        GLES30.glUniform3f(locs.fwd, fwd.x, fwd.y, fwd.z)
        GLES30.glUniform4f(locs.proj, projScaleX, projScaleY, depthA, depthB)
    }

    private fun createProgram(vsSource: String, fsSource: String): Int {
        val vs = compileShader(GLES30.GL_VERTEX_SHADER, vsSource)
        val fs = compileShader(GLES30.GL_FRAGMENT_SHADER, fsSource)
        val prog = GLES30.glCreateProgram()
        GLES30.glAttachShader(prog, vs)
        GLES30.glAttachShader(prog, fs)
        GLES30.glLinkProgram(prog)
        val linked = IntArray(1)
        GLES30.glGetProgramiv(prog, GLES30.GL_LINK_STATUS, linked, 0)
        if (linked[0] == 0) {
            Log.e("ThrissurGlRenderer", "Program link failed: ${GLES30.glGetProgramInfoLog(prog)}")
        }
        GLES30.glDeleteShader(vs)
        GLES30.glDeleteShader(fs)
        return prog
    }

    private fun compileShader(type: Int, source: String): Int {
        val shader = GLES30.glCreateShader(type)
        GLES30.glShaderSource(shader, source)
        GLES30.glCompileShader(shader)
        val compiled = IntArray(1)
        GLES30.glGetShaderiv(shader, GLES30.GL_COMPILE_STATUS, compiled, 0)
        if (compiled[0] == 0) {
            Log.e("ThrissurGlRenderer", "Shader compile failed ($type): ${GLES30.glGetShaderInfoLog(shader)}")
        }
        return shader
    }

    companion object {
        internal fun formatKeralaPerfLog(
            qualityLabel: String,
            autoStep: Int,
            renderScalePct: Float,
            sceneW: Int,
            sceneH: Int,
            avgFps: Double,
            avgMs: Double,
            gpuFrameMs: Float,
            gpuQueryMode: String,
            glCpuTotalMs: Float,
            swapVsyncWaitMs: Float,
            drawCalls: Int,
            triangles: Int,
            visibleChunks: Int,
            loadedChunks: Int,
            chunkUpdateMs: Float,
            cullMs: Float,
            uploadMs: Float,
            shadowMs: Float,
            mainPassMs: Float,
            foliageMs: Float,
            busMs: Float,
            trafficMs: Float,
            postFxMs: Float,
            physicsMs: Float,
            trafficAiMs: Float,
            composeHudMs: Float,
            minimapMs: Float,
            hudRecomposeHz: Float,
            cpuClockMhz: Int,
            thermalTempC: Float,
            gcPauseCountDelta: Int,
            ringUploadKb: Double,
            buildingDraws: Int = 0,
            propDraws: Int = 0,
            scenerySignDraws: Int = 0,
            treeDraws: Int = 0
        ): String = String.format(
            Locale.US,
            "tier=%s(A%d res=%.0f%% %dx%d) fps=%.1f frameMs=%.2f gpuMs=%.2f(q=%s) glCpuMs=%.2f swapMs=%.2f | dc=%d tris=%d chunks=%d/%d | GL(ms): chk=%.2f cul=%.2f upl=%.2f shd=%.2f mn=%.2f fol=%.2f bus=%.2f trf=%.2f pfx=%.2f | UI(ms): phy=%.2f ai=%.2f hud=%.2f map=%.2f(%.0fHz) | clk=%dMHz temp=%.1fC gc=%d | ringKB=%.1f | bldg=%d prop=%d sign=%d tree=%d old=0",
            qualityLabel,
            autoStep,
            renderScalePct,
            sceneW,
            sceneH,
            avgFps,
            avgMs,
            gpuFrameMs,
            gpuQueryMode,
            glCpuTotalMs,
            swapVsyncWaitMs,
            drawCalls,
            triangles,
            visibleChunks,
            loadedChunks,
            chunkUpdateMs,
            cullMs,
            uploadMs,
            shadowMs,
            mainPassMs,
            foliageMs,
            busMs,
            trafficMs,
            postFxMs,
            physicsMs,
            trafficAiMs,
            composeHudMs,
            minimapMs,
            hudRecomposeHz,
            cpuClockMhz,
            thermalTempC,
            gcPauseCountDelta,
            ringUploadKb,
            buildingDraws,
            propDraws,
            scenerySignDraws,
            treeDraws
        )

        private const val SKY_VS = """#version 300 es
            precision highp float;
            layout(location = 0) in vec2 aPos;
            out float vUvY;
            void main() {
                vUvY = aPos.y * 0.5 + 0.5;
                gl_Position = vec4(aPos, 0.9999, 1.0);
            }
        """

        private const val SKY_FS = """#version 300 es
            precision mediump float;
            in float vUvY;
            uniform float uHorizonFrac;
            uniform float uOvercastBlend;
            out vec4 fragColor;
            void main() {
                vec3 skyZenith = mix(vec3(0.169, 0.357, 0.549), vec3(0.585, 0.635, 0.670), uOvercastBlend);
                vec3 skyMid = mix(vec3(0.388, 0.580, 0.749), vec3(0.715, 0.755, 0.780), uOvercastBlend);
                vec3 skyHaze = mix(vec3(0.769, 0.843, 0.910), vec3(0.810, 0.840, 0.855), uOvercastBlend);
                vec3 gndFar = mix(vec3(0.420, 0.396, 0.349), vec3(0.285, 0.355, 0.275), uOvercastBlend);
                vec3 gndMid = mix(vec3(0.357, 0.333, 0.290), vec3(0.235, 0.295, 0.220), uOvercastBlend);
                vec3 gndNear = mix(vec3(0.310, 0.290, 0.251), vec3(0.205, 0.250, 0.195), uOvercastBlend);

                if (vUvY >= uHorizonFrac) {
                    float t = clamp((1.0 - vUvY) / max(1.0 - uHorizonFrac, 0.001), 0.0, 1.0);
                    vec3 col = (t < 0.62)
                        ? mix(skyZenith, skyMid, t / 0.62)
                        : mix(skyMid, skyHaze, (t - 0.62) / 0.38);
                    fragColor = vec4(col, 1.0);
                } else {
                    float t = clamp((uHorizonFrac - vUvY) / max(uHorizonFrac, 0.001), 0.0, 1.0);
                    vec3 col;
                    if (t < 0.04) {
                        col = mix(skyHaze, gndFar, t / 0.04);
                    } else if (t < 0.28) {
                        col = mix(gndFar, gndMid, (t - 0.04) / 0.24);
                    } else {
                        col = mix(gndMid, gndNear, (t - 0.28) / 0.72);
                    }
                    fragColor = vec4(col, 1.0);
                }
            }
        """

        private const val WORLD_COLOR_VS = """#version 300 es
            precision highp float;
            layout(location = 0) in vec3 aWorldPos;
            layout(location = 1) in vec4 aColor;
            layout(location = 2) in float aBiasOffset;

            uniform vec3 uCamEye;
            uniform vec3 uCamRight;
            uniform vec3 uCamUp;
            uniform vec3 uCamFwd;
            uniform vec4 uProjParams; // (projScaleX, projScaleY, depthA, depthB)

            out vec4 vColor;

            void main() {
                vec3 rel = aWorldPos - uCamEye;
                float cx = dot(rel, uCamRight);
                float cy = dot(rel, uCamUp);
                float cz = dot(rel, uCamFwd);
                float biasTerm = clamp(aBiasOffset, -0.06, 0.06) * 0.0012;
                float zClip = cz * (uProjParams.z + biasTerm) + uProjParams.w;
                gl_Position = vec4(cx * uProjParams.x, cy * uProjParams.y, zClip, cz);
                vColor = aColor;
            }
        """

        private const val WORLD_COLOR_FS = """#version 300 es
            precision mediump float;
            in vec4 vColor;
            out vec4 fragColor;
            void main() {
                if (vColor.a < 0.02) discard;
                fragColor = vColor;
            }
        """

        private const val GDRIVE_INSTANCED_VS = """#version 300 es
            precision highp float;
            layout(location = 0) in vec3 aLocalPos;
            layout(location = 1) in vec3 aLocalNormal;
            layout(location = 2) in vec3 aUvMat;     // (u, v, packedMat = texLayer * 2 + cutoutFlag)
            layout(location = 3) in vec3 aInstPos;   // (cx, baseY, cz)
            layout(location = 4) in vec2 aInstYawScale; // (yawRad, scale)
            layout(location = 5) in float aInstPitch;   // pitchRad along local +Z (0 for buildings/trees)

            uniform vec3 uCamEye;
            uniform vec3 uCamRight;
            uniform vec3 uCamUp;
            uniform vec3 uCamFwd;
            uniform vec4 uProjParams;

            out vec2 vUv;
            flat out int vTexLayer;
            flat out float vIsCutout;
            out float vShade;
            out float vSpec;

            void main() {
                float yaw = aInstYawScale.x;
                float sc = aInstYawScale.y;
                float c = cos(yaw);
                float s = sin(yaw);
                float cp = cos(aInstPitch);
                float sp = sin(aInstPitch);

                vec3 scaledPos = aLocalPos * sc;
                vec3 pitchedPos = vec3(
                    scaledPos.x,
                    scaledPos.y * cp + scaledPos.z * sp,
                    -scaledPos.y * sp + scaledPos.z * cp
                );
                vec3 rotPos = vec3(
                    pitchedPos.x * c - pitchedPos.z * s,
                    pitchedPos.y,
                    pitchedPos.x * s + pitchedPos.z * c
                );

                // Camera-relative world position (prevents float precision jitter)
                vec3 rel = (aInstPos - uCamEye) + rotPos;
                float cx = dot(rel, uCamRight);
                float cy = dot(rel, uCamUp);
                float cz = dot(rel, uCamFwd);
                gl_Position = vec4(
                    cx * uProjParams.x,
                    cy * uProjParams.y,
                    cz * uProjParams.z + uProjParams.w,
                    cz
                );

                vec3 pNorm = vec3(
                    aLocalNormal.x,
                    aLocalNormal.y * cp + aLocalNormal.z * sp,
                    -aLocalNormal.y * sp + aLocalNormal.z * cp
                );
                vec3 wNorm = normalize(vec3(
                    pNorm.x * c - pNorm.z * s,
                    pNorm.y,
                    pNorm.x * s + pNorm.z * c
                ));

                int packed = int(aUvMat.z + 0.5);
                vTexLayer = packed >> 1;
                vIsCutout = float(packed & 1);
                vUv = aUvMat.xy;

                vec3 sunDir = normalize(vec3(-0.398, 0.777, 0.478));
                float ndotl = dot(wNorm, sunDir);
                float diff = (vIsCutout > 0.5)
                    ? (0.76 + 0.24 * abs(ndotl))
                    : (0.68 + 0.32 * max(ndotl, -0.35));
                float hemi = 0.88 + 0.12 * clamp(wNorm.y, -1.0, 1.0);
                float ao = clamp(0.84 + 0.16 * clamp(scaledPos.y / 1.4, 0.0, 1.0), 0.84, 1.0);
                vShade = clamp(diff * hemi * ao, 0.60, 1.18);

                vec3 viewDir = normalize(-rel);
                vec3 halfVec = normalize(sunDir + viewDir);
                float ndoth = max(0.0, dot(wNorm, halfVec));
                vSpec = (vIsCutout > 0.5) ? (pow(ndoth, 16.0) * 0.06) : (pow(ndoth, 28.0) * 0.10);
            }
        """

        private const val GDRIVE_INSTANCED_FS = """#version 300 es
            precision mediump float;
            precision mediump sampler2DArray;

            in vec2 vUv;
            flat in int vTexLayer;
            flat in float vIsCutout;
            in float vShade;
            in float vSpec;

            uniform sampler2DArray uTexArray;
            out vec4 fragColor;

            void main() {
                vec4 texColor = texture(uTexArray, vec3(vUv, float(vTexLayer)));
                if (vIsCutout > 0.5) {
                    if (texColor.a < 0.42) discard;
                    texColor.rgb = mix(texColor.rgb, texColor.rgb * vec3(0.92, 1.15, 0.88), 0.58);
                }
                vec3 lit = clamp(texColor.rgb * vShade + vec3(vSpec), 0.0, 1.0);
                fragColor = vec4(lit, 1.0);
            }
        """

        // Dedicated Kuthiran Twin Tunnel Entrance & Drivable Interior Shader:
        //  - Exterior: overcast monsoon diffused daylight, soft shadows, baked AO & light distance haze
        //  - Interior: realistic portal daylight bleed (first 14m), even warm-white LED tube illumination,
        //    wet-sheen road reflection, glowing emissive strips/signs/arrows/cat-eyes & dark depth fade.
        private const val KUTHIRAN_ENV_VS = """#version 300 es
            precision highp float;
            layout(location = 0) in vec3 aLocalPos;
            layout(location = 1) in vec3 aLocalNormal;
            layout(location = 2) in vec2 aUv;
            layout(location = 3) in vec2 aAoEmissive; // (bakedAO, >0 emissiveGlow OR <0 wetSheen road)

            uniform vec3 uCamEye;
            uniform vec3 uCamRight;
            uniform vec3 uCamUp;
            uniform vec3 uCamFwd;
            uniform vec4 uProjParams;
            uniform vec4 uPortalTransform; // (pivotX, pivotZ, dirZtoX, dirXtoZ)
            uniform float uIsInterior;

            out vec2 vUv;
            out vec2 vGroundXZ;
            out vec3 vLocalPos;
            out float vAo;
            out float vEmissiveWet;
            out float vLightFactor;
            out float vFogAmt;
            out float vWetSpec;

            void main() {
                vec3 worldPos = vec3(
                    uPortalTransform.x + aLocalPos.z * uPortalTransform.z,
                    aLocalPos.y,
                    uPortalTransform.y + aLocalPos.x * uPortalTransform.w
                );
                vec3 worldNorm = normalize(vec3(
                    aLocalNormal.z * uPortalTransform.z,
                    aLocalNormal.y,
                    aLocalNormal.x * uPortalTransform.w
                ));

                vec3 rel = worldPos - uCamEye;
                float cx = dot(rel, uCamRight);
                float cy = dot(rel, uCamUp);
                float cz = dot(rel, uCamFwd);
                gl_Position = vec4(
                    cx * uProjParams.x,
                    cy * uProjParams.y,
                    cz * uProjParams.z + uProjParams.w,
                    cz
                );

                float dist = length(rel);
                vWetSpec = 0.0;

                if (uIsInterior > 0.5) {
                    // Tunnel interior lighting: soft overhead LED light + daylight bleed in first 14m of real portals
                    float dWest = abs(worldPos.x - 2160.0);
                    float dEast = abs(worldPos.x - 3115.0);
                    float portalDist = min(dWest, dEast);
                    float daylightBleed = 1.0 + 0.18 * (1.0 - smoothstep(0.0, 15.0, portalDist));
                    // Gentle directional modulation from ceiling/upper-wall LED strips (never flat bright walls)
                    float ledDir = 0.70 + 0.24 * clamp(worldNorm.y * 0.5 + 0.5, 0.0, 1.0);
                    vLightFactor = ledDir * daylightBleed;
                    // Dark tunnel distance attenuation so looking from outside never sees bright sky/daylight
                    vFogAmt = clamp((dist - 48.0) / 170.0, 0.0, 0.88);
                    // Subtle wet-sheen grazing specular on tunnel asphalt (tagged via negative aAoEmissive.y)
                    if (aAoEmissive.y < -0.1) {
                        vec3 viewDir = normalize(-rel);
                        float grazing = pow(1.0 - max(dot(viewDir, vec3(0.0, 1.0, 0.0)), 0.0), 3.0);
                        float stripAlign = 0.55 + 0.45 * sin(worldPos.x * 0.35);
                        vWetSpec = clamp(grazing * 0.22 * stripAlign, 0.0, 0.24);
                    }
                } else {
                    // Overcast monsoon sky: diffused soft light, soft shadows (avoid hard black rock faces)
                    vec3 sunDir = normalize(vec3(-0.30, 0.86, 0.40));
                    float ndotl = dot(worldNorm, sunDir);
                    float softDiff = 0.74 + 0.24 * clamp(ndotl * 0.5 + 0.5, 0.0, 1.0);
                    float hemiSky = 0.86 + 0.14 * clamp(worldNorm.y * 0.5 + 0.5, 0.0, 1.0);
                    vLightFactor = clamp(softDiff * hemiSky, 0.64, 1.08);
                    // Light overcast distance haze over the monsoon hills for aerial depth
                    vFogAmt = 0.24 * smoothstep(170.0, 720.0, dist);
                }

                vUv = aUv;
                vGroundXZ = worldPos.xz;
                vLocalPos = aLocalPos;
                vAo = aAoEmissive.x;
                vEmissiveWet = aAoEmissive.y;
            }
        """

        private const val KUTHIRAN_ENV_FS = """#version 300 es
            precision highp float;

            in vec2 vUv;
            in vec2 vGroundXZ;
            in vec3 vLocalPos;
            in float vAo;
            in float vEmissiveWet;
            in float vLightFactor;
            in float vFogAmt;
            in float vWetSpec;

            uniform sampler2D uKuthiranAtlas;
            uniform float uIsInterior;
            out vec4 fragColor;

            vec3 hillsideAlbedo(vec2 atlasUv, vec3 original) {
                float uneven = 0.47 + 0.19 * sin(vGroundXZ.x * 0.15 + vGroundXZ.y * 0.08)
                                    + 0.17 * sin(vGroundXZ.y * 0.25 - vGroundXZ.x * 0.09)
                                    + 0.12 * sin(vGroundXZ.x * 0.49 + vGroundXZ.y * 0.38);
                bool isRock = atlasUv.y < 0.25;
                float texU = mod(atlasUv.x, 0.25);
                float texV = mod(atlasUv.y, 0.25);
                vec3 grass = texture(uKuthiranAtlas, vec2(texU + 0.50, texV + 0.25)).rgb;
                vec3 soil = texture(uKuthiranAtlas, vec2(texU + 0.25, texV + 0.25)).rgb;
                if (isRock) {
                    float overgrowth = smoothstep(32.0, 46.0, abs(vLocalPos.x) + (uneven - 0.5) * 12.0);
                    return mix(original, mix(soil, grass, 0.66), overgrowth);
                }
                float soilMask = smoothstep(0.38, 0.79, uneven);
                float soilStrength = mix(0.64, 0.20, smoothstep(1.5, 15.0, vLocalPos.y));
                vec3 earth = mix(grass, soil, soilMask * soilStrength);
                float t = smoothstep(24.0, 210.0, vLocalPos.z);
                float outside = vLocalPos.x - (mix(22.0, 6.0, t) + 6.24);
                float bitOfCut = smoothstep(9.0, 25.0, vLocalPos.z)
                               * (1.0 - smoothstep(84.0, 112.0, vLocalPos.z))
                               * smoothstep(0.9, 3.6, outside)
                               * (1.0 - smoothstep(7.0, 13.0, outside + (uneven - 0.5) * 5.0));
                vec3 laterite = texture(uKuthiranAtlas, vec2(texU + 0.75, texV + 0.25)).rgb;
                return mix(earth, laterite, 0.91 * bitOfCut);
            }

            void main() {
                // Flip V for Android Bitmap -> OpenGL ES row-0 upload convention
                vec2 atlasUv = vec2(vUv.x, 1.0 - vUv.y);
                vec3 albedo = texture(uKuthiranAtlas, atlasUv).rgb;
                bool hillside = uIsInterior < 0.5 && vEmissiveWet < -0.5;
                if (hillside) {
                    float noise = fract(sin(dot(floor(vGroundXZ * 13.0), vec2(127.1, 311.7))) * 43758.5453);
                    if (noise < -vEmissiveWet - 1.0) discard;
                    albedo = hillsideAlbedo(atlasUv, albedo);
                }
                float aoShade = clamp(vAo, 0.12, 1.0);
                vec3 lit = albedo * vLightFactor * aoShade;

                if (uIsInterior > 0.5) {
                    // Subtle warm-white wet-sheen reflection on tunnel road
                    lit += vec3(0.95, 0.90, 0.78) * vWetSpec;
                    // Emissive LED strips, green exit signs, 3-lane green arrows, SOS & cat-eye reflectors
                    float em = clamp(vEmissiveWet, 0.0, 1.0);
                    vec3 emCol = albedo * (1.12 + 0.20 * em);
                    vec3 interiorRgb = mix(lit, emCol, em);
                    // Subtle dark atmospheric depth fade down the long tunnel bore (never bright sky)
                    vec3 tunnelDepth = vec3(0.055, 0.058, 0.064);
                    vec3 finalRgb = mix(interiorRgb, tunnelDepth, vFogAmt * (1.0 - 0.55 * em));
                    fragColor = vec4(clamp(finalRgb, 0.0, 1.0), 1.0);
                } else {
                    vec3 monsoonHaze = vec3(0.46, 0.50, 0.50);
                    vec3 finalRgb = mix(lit, monsoonHaze, vFogAmt);
                    fragColor = vec4(clamp(finalRgb, 0.0, 1.0), 1.0);
                }
            }
        """

        // Dedicated Ultra-HD Fuel Station Shader:
        // Routes the 13 wide signboards (2048x256), 4 tall hero panels/dispensers (1024x2048),
        // and 7 structural material tiles (512x512) with highp UVs, sharp negative LOD bias,
        // and illuminated backlit polycarbonate lightbox shading.
        private const val FUEL_STATION_FS = """#version 300 es
            precision highp float;
            precision mediump sampler2DArray;

            in vec2 vUv;
            flat in int vTexLayer;
            flat in float vIsCutout;
            in float vShade;
            in float vSpec;

            uniform sampler2DArray uBaseTexArray;
            uniform sampler2DArray uWideSignArray;
            uniform sampler2DArray uTallSignArray;
            out vec4 fragColor;

            void main() {
                vec4 texColor;
                bool isSign = false;

                if (vTexLayer == 2) {
                    texColor = texture(uTallSignArray, vec3(vUv, 0.0), -0.45);
                    isSign = true;
                } else if (vTexLayer == 3) {
                    texColor = texture(uTallSignArray, vec3(vUv, 1.0), -0.45);
                    isSign = true;
                } else if (vTexLayer == 19) {
                    texColor = texture(uTallSignArray, vec3(vUv, 2.0), -0.45);
                    isSign = true;
                } else if (vTexLayer == 22) {
                    texColor = texture(uTallSignArray, vec3(vUv, 3.0), -0.45);
                    isSign = true;
                } else if (vTexLayer == 6) {
                    texColor = texture(uWideSignArray, vec3(vUv, 0.0), -0.45);
                    isSign = true;
                } else if (vTexLayer == 7) {
                    texColor = texture(uWideSignArray, vec3(vUv, 1.0), -0.45);
                    isSign = true;
                } else if (vTexLayer == 8) {
                    texColor = texture(uWideSignArray, vec3(vUv, 2.0), -0.45);
                    isSign = true;
                } else if (vTexLayer == 11) {
                    texColor = texture(uWideSignArray, vec3(vUv, 3.0), -0.45);
                    isSign = true;
                } else if (vTexLayer == 12) {
                    texColor = texture(uWideSignArray, vec3(vUv, 4.0), -0.45);
                    isSign = true;
                } else if (vTexLayer == 13) {
                    texColor = texture(uWideSignArray, vec3(vUv, 5.0), -0.45);
                    isSign = true;
                } else if (vTexLayer == 14) {
                    texColor = texture(uWideSignArray, vec3(vUv, 6.0), -0.45);
                    isSign = true;
                } else if (vTexLayer == 15) {
                    texColor = texture(uWideSignArray, vec3(vUv, 7.0), -0.45);
                    isSign = true;
                } else if (vTexLayer == 16) {
                    texColor = texture(uWideSignArray, vec3(vUv, 8.0), -0.45);
                    isSign = true;
                } else if (vTexLayer == 17) {
                    texColor = texture(uWideSignArray, vec3(vUv, 9.0), -0.45);
                    isSign = true;
                } else if (vTexLayer == 18) {
                    texColor = texture(uWideSignArray, vec3(vUv, 10.0), -0.45);
                    isSign = true;
                } else if (vTexLayer == 21) {
                    // Entry board -Z highway face: ← ENTRY (points -X directly into Entry opening)
                    texColor = texture(uWideSignArray, vec3(vUv, 11.0), -0.45);
                    isSign = true;
                } else if (vTexLayer == 24) {
                    // Entry board +Z inside face: ENTRY → (points -X directly into Entry opening)
                    texColor = texture(uWideSignArray, vec3(vUv, 12.0), -0.45);
                    isSign = true;
                } else if (vTexLayer == 25) {
                    // Exit board -Z highway face: EXIT → (points +X directly into Exit opening)
                    texColor = texture(uWideSignArray, vec3(vUv, 13.0), -0.45);
                    isSign = true;
                } else if (vTexLayer == 20) {
                    // Exit board +Z inside face: ← EXIT (points +X directly into Exit opening)
                    texColor = texture(uWideSignArray, vec3(vUv, 14.0), -0.45);
                    isSign = true;
                } else {
                    float baseIdx = 6.0;
                    if (vTexLayer == 0) baseIdx = 0.0;
                    else if (vTexLayer == 1) baseIdx = 1.0;
                    else if (vTexLayer == 4) baseIdx = 2.0;
                    else if (vTexLayer == 5) baseIdx = 3.0;
                    else if (vTexLayer == 9) baseIdx = 4.0;
                    else if (vTexLayer == 10) baseIdx = 5.0;
                    texColor = texture(uBaseTexArray, vec3(vUv, baseIdx));
                }

                float finalShade = isSign ? mix(vShade, 1.02, 0.62) : vShade;
                float finalSpec = isSign ? (vSpec * 0.35) : vSpec;
                vec3 lit = clamp(texColor.rgb * finalShade + vec3(finalSpec), 0.0, 1.0);
                fragColor = vec4(lit, 1.0);
            }
        """

        private const val GL_TEXTURE_MAX_ANISOTROPY_EXT = 0x84FE
        private const val GL_MAX_TEXTURE_MAX_ANISOTROPY_EXT = 0x84FF

        // 17-Bone GPU Linear Blend Skinning Shader for Animated Google Drive FBX Fuel Station Attendants
        private const val FUEL_WORKER_VS = """#version 300 es
            precision highp float;
            layout(location = 0) in vec3 aPos;
            layout(location = 1) in vec3 aNorm;
            layout(location = 2) in vec3 aUvLayer;  // (u, v, texLayer)
            layout(location = 3) in vec2 aBoneIdx;  // (b0, b1)
            layout(location = 4) in vec2 aBoneW;    // (w0, w1)

            uniform vec3 uCamEye;
            uniform vec3 uCamRight;
            uniform vec3 uCamUp;
            uniform vec3 uCamFwd;
            uniform vec4 uProjParams;
            uniform vec3 uWorldPos;
            uniform vec2 uWorldYawCS; // (cos(yaw), sin(yaw)) matching yaw = atan2(dx, dz)
            uniform mat4 uBoneMats[17];

            out vec2 vUv;
            flat out int vTexLayer;
            out float vShade;
            out float vSpec;

            void main() {
                int b0 = clamp(int(aBoneIdx.x + 0.5), 0, 16);
                int b1 = clamp(int(aBoneIdx.y + 0.5), 0, 16);
                float w0 = aBoneW.x;
                float w1 = aBoneW.y;
                float wSum = max(w0 + w1, 0.0001);
                w0 /= wSum;
                w1 /= wSum;

                mat4 skinMat = uBoneMats[b0] * w0 + uBoneMats[b1] * w1;
                vec3 skPos = (skinMat * vec4(aPos, 1.0)).xyz;
                vec3 skNorm = normalize((mat3(skinMat) * aNorm));

                // Local +Z faces world (+sin(yaw), 0, +cos(yaw)), local +X maps to (+cos(yaw), 0, -sin(yaw))
                float c = uWorldYawCS.x;
                float s = uWorldYawCS.y;
                vec3 rotPos = vec3(
                    skPos.x * c + skPos.z * s,
                    skPos.y,
                    -skPos.x * s + skPos.z * c
                );
                vec3 wNorm = normalize(vec3(
                    skNorm.x * c + skNorm.z * s,
                    skNorm.y,
                    -skNorm.x * s + skNorm.z * c
                ));

                vec3 rel = (uWorldPos - uCamEye) + rotPos;
                float cx = dot(rel, uCamRight);
                float cy = dot(rel, uCamUp);
                float cz = dot(rel, uCamFwd);
                gl_Position = vec4(
                    cx * uProjParams.x,
                    cy * uProjParams.y,
                    cz * uProjParams.z + uProjParams.w,
                    cz
                );

                vUv = aUvLayer.xy;
                vTexLayer = int(aUvLayer.z + 0.5);

                vec3 sunDir = normalize(vec3(-0.398, 0.777, 0.478));
                float ndotl = dot(wNorm, sunDir);
                float diff = 0.66 + 0.34 * max(ndotl, -0.25);
                float hemi = 0.88 + 0.12 * clamp(wNorm.y, -1.0, 1.0);
                float ao = clamp(0.84 + 0.16 * clamp(skPos.y / 1.5, 0.0, 1.0), 0.84, 1.0);
                vShade = clamp(diff * hemi * ao, 0.58, 1.18);

                vec3 viewDir = normalize(-rel);
                vec3 halfVec = normalize(sunDir + viewDir);
                float ndoth = max(0.0, dot(wNorm, halfVec));
                vSpec = pow(ndoth, 24.0) * 0.08;
            }
        """

        private const val FUEL_WORKER_FS = """#version 300 es
            precision mediump float;
            precision mediump sampler2DArray;

            in vec2 vUv;
            flat in int vTexLayer;
            in float vShade;
            in float vSpec;

            uniform sampler2DArray uTexArray;
            out vec4 fragColor;

            void main() {
                vec4 texColor = texture(uTexArray, vec3(vUv, float(vTexLayer)));
                if (texColor.a < 0.35) discard;
                vec3 lit = clamp(texColor.rgb * vShade + vec3(vSpec), 0.0, 1.0);
                fragColor = vec4(lit, 1.0);
            }
        """

        private const val SIGNBOARD_VS = """#version 300 es
            precision highp float;
            layout(location = 0) in vec3 aWorldPos;
            layout(location = 1) in vec2 aUv;

            uniform vec3 uCamEye;
            uniform vec3 uCamRight;
            uniform vec3 uCamUp;
            uniform vec3 uCamFwd;
            uniform vec4 uProjParams;
            uniform float uBiasOffset;

            out vec2 vUv;

            void main() {
                vec3 rel = aWorldPos - uCamEye;
                float cx = dot(rel, uCamRight);
                float cy = dot(rel, uCamUp);
                float cz = dot(rel, uCamFwd);
                float biasTerm = clamp(uBiasOffset, -0.06, 0.06) * 0.0012;
                float zClip = cz * (uProjParams.z + biasTerm) + uProjParams.w;
                gl_Position = vec4(cx * uProjParams.x, cy * uProjParams.y, zClip, cz);
                vUv = aUv;
            }
        """

        private const val SIGNBOARD_FS = """#version 300 es
            precision highp float;
            in vec2 vUv;
            uniform sampler2D uSignTex;
            out vec4 fragColor;
            void main() {
                vec4 c = texture(uSignTex, vUv, -0.35);
                if (c.a < 0.1) discard;
                fragColor = c;
            }
        """

        private const val WATER_VS = """#version 300 es
            precision highp float;
            layout(location = 0) in vec3 aWorldPos;
            layout(location = 1) in vec3 aNormal;
            layout(location = 2) in vec2 aFlowUv;
            layout(location = 3) in vec2 aWaterParams; // x = waterType (0..4), y = flowIntensity

            uniform vec3 uCamEye;
            uniform vec3 uCamRight;
            uniform vec3 uCamUp;
            uniform vec3 uCamFwd;
            uniform vec4 uProjParams;
            uniform float uTimeSec;

            out vec3 vWorldPos;
            out vec3 vNormal;
            out vec2 vFlowUv;
            out vec2 vWaterParams;
            out float vCamDist;

            void main() {
                vec3 pos = aWorldPos;
                float wType = aWaterParams.x;
                float intensity = aWaterParams.y;
                float t = uTimeSec;

                if (wType < 0.5) {
                    // Type 0: Waterfall / Curved Ogee Spillway Cascade - rapid downward surface undulation
                    float lipFade = smoothstep(0.0, 0.14, aFlowUv.y) * smoothstep(1.0, 0.88, aFlowUv.y);
                    float w1 = sin(aFlowUv.y * 22.0 - t * (10.0 + 5.0 * intensity) + aFlowUv.x * 1.15);
                    float w2 = cos(aFlowUv.y * 37.0 - t * 15.5 - aFlowUv.x * 2.1);
                    float disp = (w1 * 0.65 + w2 * 0.35) * (0.05 + 0.11 * intensity) * lipFade;
                    pos += aNormal * disp;
                } else if (wType < 1.5) {
                    // Type 1: Boiling Plunge Pool & Downstream Tailrace River
                    float boil = sin(aFlowUv.x * 1.1 + t * 5.2) * cos(aFlowUv.y * 0.85 - t * 4.4);
                    float drift = sin(aFlowUv.y * 0.55 - t * 3.1 + aFlowUv.x * 0.35);
                    pos.y += (boil * 0.085 * intensity + drift * 0.045);
                } else if (wType < 2.5) {
                    // Type 2: Sunlit Wind-Rippled Reservoir & Sacred Temple Ponds
                    float swellA = sin(aFlowUv.x * 0.095 + aFlowUv.y * 0.065 + t * 1.35);
                    float swellB = cos(aFlowUv.x * 0.15 - aFlowUv.y * 0.12 - t * 1.75);
                    float amp = (intensity > 0.65) ? 0.065 : 0.012;
                    pos.y += (swellA * 0.6 + swellB * 0.4) * amp;
                } else if (wType < 3.5) {
                    // Type 3: Arabian Sea Coastal Swells rolling shoreward (v -> 0)
                    float shoreFade = smoothstep(0.0, 7.0, aFlowUv.y);
                    float swell = sin(aFlowUv.y * 0.34 + t * 2.25 + sin(aFlowUv.x * 0.045 + t * 0.35) * 1.6);
                    float chop = cos(aFlowUv.y * 0.72 + t * 3.1 - aFlowUv.x * 0.08) * 0.25;
                    pos.y += (swell * 0.16 + chop * 0.05) * shoreFade * intensity;
                } else {
                    // Type 4: Rising Translucent Spray Mist Curtain
                    float riseFade = smoothstep(0.0, 0.35, aFlowUv.y);
                    float sway = sin(t * 2.4 + aFlowUv.x * 8.0 + aFlowUv.y * 4.0) * 0.24 * riseFade;
                    pos += aNormal * sway;
                    pos.y += sin(t * 1.9 + aFlowUv.x * 5.5) * 0.12 * riseFade;
                }

                vec3 rel = pos - uCamEye;
                float cx = dot(rel, uCamRight);
                float cy = dot(rel, uCamUp);
                float cz = dot(rel, uCamFwd);
                // Slight forward depth bias on cascades & shallow water to prevent any z-fighting with chutes/beds
                float biasTerm = (wType < 0.5) ? (-0.00018) : ((wType > 3.5) ? (-0.00024) : (-0.00008));
                float zClip = cz * (uProjParams.z + biasTerm) + uProjParams.w;
                gl_Position = vec4(cx * uProjParams.x, cy * uProjParams.y, zClip, cz);

                vWorldPos = pos;
                vNormal = normalize(aNormal);
                vFlowUv = aFlowUv;
                vWaterParams = aWaterParams;
                vCamDist = length(rel);
            }
        """

        private const val WATER_FS = """#version 300 es
            precision mediump float;

            in highp vec3 vWorldPos;
            in vec3 vNormal;
            in highp vec2 vFlowUv;
            in vec2 vWaterParams;
            in float vCamDist;

            uniform highp vec3 uCamEye;
            uniform highp float uTimeSec;
            uniform highp float uFogFar;

            out vec4 fragColor;

            float hash21(vec2 p) {
                p = fract(p * vec2(123.34, 456.21));
                p += dot(p, p + 45.32);
                return fract(p.x * p.y);
            }

            float vnoise(vec2 p) {
                vec2 i = floor(p);
                vec2 f = fract(p);
                vec2 u = f * f * (3.0 - 2.0 * f);
                float a = hash21(i);
                float b = hash21(i + vec2(1.0, 0.0));
                float c = hash21(i + vec2(0.0, 1.0));
                float d = hash21(i + vec2(1.0, 1.0));
                return mix(mix(a, b, u.x), mix(c, d, u.x), u.y);
            }

            // Fast 2-octave fbm for mobile GPU 60 FPS fill-rate
            float fbm3(vec2 p) {
                float v = 0.62 * vnoise(p);
                v += 0.38 * vnoise(p * 2.07 + vec2(13.7, 7.1));
                return v;
            }

            void main() {
                float wType = vWaterParams.x;
                float intensity = vWaterParams.y;
                float t = uTimeSec;

                vec3 sunDir = normalize(vec3(-0.398, 0.777, 0.478));
                vec3 skyZenith = vec3(0.169, 0.357, 0.549);
                vec3 skyHaze = vec3(0.769, 0.843, 0.910);
                vec3 viewDir = normalize(uCamEye - vWorldPos);
                vec3 N = normalize(vNormal);

                // =========================================================================
                // TYPE 5: KERALA GOLDEN DRY-TO-WET COASTAL BEACH SAND
                // =========================================================================
                if (wType > 4.5) {
                    float coastZ = vFlowUv.x;
                    float inlandDist = max(0.0, vFlowUv.y); // 0m at water's edge -> increases inland
                    float grain = vnoise(vec2(coastZ * 2.1, inlandDist * 2.1));
                    float duneRip = fbm3(vec2(coastZ * 0.14, inlandDist * 0.28));
                    float wetT = smoothstep(14.5, 1.5, inlandDist + (duneRip - 0.5) * 2.8);
                    vec3 drySand = vec3(0.84, 0.75, 0.55) * (0.90 + 0.16 * grain + 0.08 * duneRip);
                    vec3 wetSand = vec3(0.50, 0.43, 0.30) * (0.92 + 0.10 * grain);
                    vec3 sandCol = mix(drySand, wetSand, wetT);
                    vec3 halfV = normalize(sunDir + viewDir);
                    float glint = pow(max(0.0, dot(N, halfV)), 28.0) * (0.04 + 0.16 * wetT);
                    float fogEnd = max(480.0, uFogFar);
                    float fogT = smoothstep(fogEnd * 0.35, fogEnd * 0.94, vCamDist);
                    vec3 finalSand = mix(sandCol + vec3(1.0, 0.96, 0.88) * glint, skyHaze, fogT);
                    fragColor = vec4(clamp(finalSand, 0.0, 1.0), 1.0);
                    return;
                }

                // =========================================================================
                // TYPE 4: RISING AERATED WATERFALL & SPILLWAY SPRAY MIST CURTAINS
                // =========================================================================
                if (wType > 3.5) {
                    float u = vFlowUv.x;
                    float v = vFlowUv.y;
                    float edgeU = smoothstep(0.0, 0.16, u) * smoothstep(1.0, 0.84, u);
                    float edgeV = smoothstep(0.0, 0.22, v) * smoothstep(1.0, 0.18, v);
                    float n1 = fbm3(vec2(u * 4.5, v * 2.4 - t * 1.15));
                    float n2 = fbm3(vec2(u * 8.5 + 3.7, v * 4.2 - t * 1.75));
                    float cloud = smoothstep(0.32, 0.82, n1 * 0.62 + n2 * 0.38);
                    float alpha = cloud * edgeU * edgeV * (0.48 * intensity);
                    if (alpha < 0.015) discard;
                    vec3 mistCol = mix(vec3(0.84, 0.93, 0.98), vec3(0.98, 0.995, 1.0), n2);
                    fragColor = vec4(mistCol, alpha);
                    return;
                }

                // =========================================================================
                // TYPE 0: FAST WATERFALL & PEECHI DAM CURVED OGEE SPILLWAY CASCADES
                // =========================================================================
                if (wType < 0.5) {
                    float u = vFlowUv.x;
                    float v = vFlowUv.y;
                    // Gravity acceleration along drop
                    float speed = 3.8 + 2.8 * intensity;
                    float vStretch = v * (6.2 + 3.4 * v);

                    float streakA = fbm3(vec2(u * 0.92, vStretch - t * speed));
                    float streakB = fbm3(vec2(u * 2.25 + streakA * 0.72, vStretch * 1.55 - t * (speed * 1.38)));
                    float fineRibbons = vnoise(vec2(u * 5.2, v * 15.0 - t * (speed * 1.9)));

                    // Crest drop aeration (top lip) + hydraulic jump plunge boiling (bottom 30%)
                    float topAeration = smoothstep(0.18, 0.0, v) * 0.55;
                    float plungeBoil = smoothstep(0.64, 0.98, v) * (0.65 + 0.35 * streakB);
                    float foamSignal = streakA * 0.48 + streakB * 0.38 + fineRibbons * 0.14;
                    float foamMask = clamp(
                        smoothstep(0.46 - 0.16 * intensity, 0.78 - 0.10 * intensity, foamSignal) * (0.55 + 0.50 * intensity)
                        + topAeration * intensity
                        + plungeBoil * (0.55 + 0.45 * intensity),
                        0.0, 1.0
                    );

                    // Perturb normal from rushing filaments for sparkling sunlit water glints
                    vec3 pertN = normalize(N + vec3((streakB - 0.5) * 0.34, (fineRibbons - 0.5) * 0.24, (streakA - 0.5) * 0.34));
                    float ndotl = max(0.28, dot(pertN, sunDir));
                    vec3 halfV = normalize(sunDir + viewDir);
                    float spec = pow(max(0.0, dot(pertN, halfV)), 52.0) * 0.78;
                    float fresnel = 0.06 + 0.94 * pow(1.0 - max(0.0, dot(pertN, viewDir)), 3.2);

                    vec3 waterDeep = vec3(0.04, 0.36, 0.48);
                    vec3 waterBright = vec3(0.14, 0.66, 0.78);
                    vec3 baseWater = mix(waterDeep, waterBright, clamp(streakA * 0.8 + 0.25, 0.0, 1.0));
                    baseWater = mix(baseWater * (0.72 + 0.36 * ndotl), skyHaze, fresnel * 0.42);

                    vec3 foamCol = vec3(0.92, 0.97, 1.0) * (0.86 + 0.18 * ndotl);
                    vec3 col = mix(baseWater, foamCol, foamMask) + vec3(1.0, 0.98, 0.92) * spec;

                    // Outer gates (intensity ~0.42) stay semi-translucent so wet concrete chute shows through;
                    // center roaring torrent gates (intensity ~1.0) are thick aerated cascading whitewater!
                    float alpha = clamp(mix(0.44, 0.88, intensity) + foamMask * 0.22, 0.42, 0.98);
                    fragColor = vec4(clamp(col, 0.0, 1.0), alpha);
                    return;
                }

                // =========================================================================
                // TYPE 1: BOILING PLUNGE POOL & DOWNSTREAM TAILRACE RIVER
                // =========================================================================
                if (wType < 1.5) {
                    float u = vFlowUv.x;
                    float v = vFlowUv.y;

                    // Domain-warped downstream river current moving along +v
                    float flowSpeed = 1.65 + 1.25 * intensity;
                    vec2 p1 = vec2(u * 0.36, v * 0.22 - t * flowSpeed);
                    float warp = fbm3(p1 + vec2(0.0, -t * 0.45));
                    vec2 p2 = vec2(u * 0.72 + warp * 1.15, v * 0.46 - t * (flowSpeed * 1.42));
                    float nA = fbm3(p1 + warp * 0.45);
                    float nB = fbm3(p2);

                    // Analytical wave slope for realistic shimmering river ripples
                    float hX = fbm3(p2 + vec2(0.14, 0.0)) - nB;
                    float hZ = fbm3(p2 + vec2(0.0, 0.14)) - nB;
                    vec3 pertN = normalize(vec3(-hX * 2.4, 1.0, -hZ * 2.4));

                    float fresnel = 0.05 + 0.95 * pow(1.0 - max(0.0, dot(pertN, viewDir)), 3.6);
                    vec3 halfV = normalize(sunDir + viewDir);
                    float spec = pow(max(0.0, dot(pertN, halfV)), 76.0) * 0.95 + pow(max(0.0, dot(pertN, halfV)), 18.0) * 0.16;

                    // Rich Kerala emerald-teal river absorption transitioning to aerated turquoise in plunge pool
                    vec3 riverDeep = vec3(0.04, 0.29, 0.36);
                    vec3 riverMid = vec3(0.08, 0.52, 0.62);
                    vec3 waterBody = mix(riverDeep, riverMid, clamp(nA * 0.75 + intensity * 0.32, 0.0, 1.0));
                    vec3 skyRefl = mix(skyZenith, skyHaze, clamp(0.35 + fresnel * 0.65, 0.0, 1.0));
                    vec3 litWater = mix(waterBody, skyRefl, fresnel * 0.68) + vec3(1.0, 0.97, 0.90) * spec;

                    // Churning whitewater eddies in plunge pool + drifting elongated foam streaks downstream
                    float boilFoam = smoothstep(0.46, 0.76, nA * 0.55 + nB * 0.45) * smoothstep(0.38, 0.95, intensity);
                    float driftFoam = smoothstep(0.64, 0.84, nB * 0.7 + warp * 0.3) * (0.28 + 0.55 * intensity);
                    float foamMask = clamp(boilFoam * 0.95 + driftFoam * 0.55, 0.0, 0.96);

                    vec3 foamCol = vec3(0.93, 0.98, 1.0);
                    vec3 col = mix(litWater, foamCol, foamMask);
                    float alpha = clamp(0.84 + foamMask * 0.14, 0.82, 0.98);
                    fragColor = vec4(clamp(col, 0.0, 1.0), alpha);
                    return;
                }

                // =========================================================================
                // TYPE 2: SUNLIT WIND-RIPPLED PEECHI RESERVOIR & SACRED TEMPLE PONDS
                // =========================================================================
                if (wType < 2.5) {
                    bool isReservoir = (intensity > 0.65);
                    float freq = isReservoir ? 0.17 : 0.48;
                    float spd = isReservoir ? 0.62 : 0.38;
                    vec2 uv = vFlowUv * freq;

                    // Dual crossed wind-driven capillary wave trains
                    vec2 wP1 = uv + vec2(t * spd * 0.85, t * spd * 0.42);
                    vec2 wP2 = uv * 1.65 + vec2(-t * spd * 0.55, t * spd * 0.78);
                    float w1 = fbm3(wP1);
                    float w2 = fbm3(wP2);

                    float eps = 0.12;
                    float gx = (fbm3(wP1 + vec2(eps, 0.0)) - w1) + (fbm3(wP2 + vec2(eps, 0.0)) - w2) * 0.7;
                    float gz = (fbm3(wP1 + vec2(0.0, eps)) - w1) + (fbm3(wP2 + vec2(0.0, eps)) - w2) * 0.7;

                    // Distance-attenuate high-frequency normals so far reservoir shimmer never aliases
                    float distAtten = 1.0 / (1.0 + vCamDist * 0.0028);
                    float bumpScale = (isReservoir ? 2.15 : 1.35) * distAtten;
                    vec3 pertN = normalize(vec3(-gx * bumpScale, 1.0, -gz * bumpScale));

                    float fresnel = 0.04 + 0.96 * pow(1.0 - max(0.0, dot(pertN, viewDir)), 4.0);
                    vec3 halfV = normalize(sunDir + viewDir);
                    float ndoth = max(0.0, dot(pertN, halfV));
                    float sparkle = pow(ndoth, 112.0) * 1.25 + pow(ndoth, 22.0) * 0.22;

                    // Deep Western Ghats mountain reservoir sapphire-emerald vs serene temple kulam jade-teal
                    vec3 deepCol = isReservoir ? vec3(0.024, 0.235, 0.365) : vec3(0.032, 0.285, 0.325);
                    vec3 shallowCol = isReservoir ? vec3(0.055, 0.435, 0.565) : vec3(0.065, 0.475, 0.505);
                    vec3 waterBody = mix(deepCol, shallowCol, clamp((w1 + w2) * 0.52, 0.0, 1.0));
                    vec3 skyRefl = mix(skyZenith, skyHaze, clamp(0.28 + fresnel * 0.72, 0.0, 1.0));

                    vec3 col = mix(waterBody, skyRefl, clamp(fresnel * 0.78 + 0.08, 0.0, 0.86));
                    col += vec3(1.0, 0.97, 0.89) * sparkle * (0.45 + 0.55 * distAtten);
                    fragColor = vec4(clamp(col, 0.0, 1.0), 0.94);
                    return;
                }

                // =========================================================================
                // TYPE 3: ARABIAN SEA COASTAL SWELLS & ROLLING BREAKING SHORELINE SURF
                // =========================================================================
                float coastZ = vFlowUv.x;
                float seaDist = max(0.0, vFlowUv.y); // 0m at beach -> increases Westward into deep sea

                float waveWarp = fbm3(vec2(coastZ * 0.045, seaDist * 0.05 + t * 0.22));
                // Rolling waves marching shoreward (decreasing seaDist as time increases -> seaDist + t * speed)
                float primaryPhase = seaDist * 0.36 + t * 2.25 + sin(coastZ * 0.04 + t * 0.32) * 1.85 + waveWarp * 2.2;
                float secondaryPhase = seaDist * 0.74 + t * 3.15 - cos(coastZ * 0.07) * 1.1;
                float waveCrest = sin(primaryPhase) * 0.68 + sin(secondaryPhase) * 0.32;

                // Fine sea surface chop normal
                vec2 seaP = vec2(coastZ * 0.22 + t * 0.25, seaDist * 0.22 + t * 0.75);
                float chop = fbm3(seaP);
                float cgX = fbm3(seaP + vec2(0.14, 0.0)) - chop;
                float cgZ = fbm3(seaP + vec2(0.0, 0.14)) - chop;
                float swellSlope = cos(primaryPhase) * 0.28 * smoothstep(0.0, 12.0, seaDist);
                float distAtten = 1.0 / (1.0 + vCamDist * 0.0025);
                vec3 pertN = normalize(vec3(swellSlope - cgZ * 1.8 * distAtten, 1.0, -cgX * 1.8 * distAtten));

                float fresnel = 0.04 + 0.96 * pow(1.0 - max(0.0, dot(pertN, viewDir)), 3.8);
                vec3 halfV = normalize(sunDir + viewDir);
                float ndoth = max(0.0, dot(pertN, halfV));
                float spec = pow(ndoth, 96.0) * 1.10 + pow(ndoth, 20.0) * 0.20;

                // Depth gradient from shallow turquoise surf to deep indigo-navy Arabian Sea horizon
                float deepT = smoothstep(10.0, 260.0, seaDist);
                vec3 seaShallow = vec3(0.06, 0.64, 0.73);
                vec3 seaMid = vec3(0.02, 0.43, 0.65);
                vec3 seaDeep = vec3(0.015, 0.21, 0.41);
                vec3 seaCol = mix(mix(seaShallow, seaMid, smoothstep(5.0, 48.0, seaDist)), seaDeep, deepT);
                vec3 skyRefl = mix(skyZenith, skyHaze, clamp(0.32 + fresnel * 0.68, 0.0, 1.0));
                vec3 litSea = mix(seaCol, skyRefl, clamp(fresnel * 0.74, 0.0, 0.88)) + vec3(1.0, 0.96, 0.88) * spec * (0.55 + 0.45 * distAtten);

                // Breaking white surf rollers near shore (seaDist = 0..42m) + surging beach swash foam!
                float surfZone = smoothstep(46.0, 4.0, seaDist);
                float foamNoise = fbm3(vec2(coastZ * 0.42, seaDist * 0.35 + t * 1.05));
                float breakerLines = smoothstep(0.32, 0.86, waveCrest + (foamNoise - 0.45) * 0.65) * surfZone;
                float swashZone = smoothstep(7.5, 0.4, seaDist + sin(t * 2.25 + coastZ * 0.05) * 2.4) * (0.65 + 0.35 * foamNoise);
                float foamMask = clamp(max(breakerLines * 0.92, swashZone), 0.0, 0.96);

                vec3 foamCol = vec3(0.94, 0.985, 1.0);
                vec3 finalCol = mix(litSea, foamCol, foamMask);

                // Seamless infinite-horizon aerial perspective blending distant Arabian Sea into skyHaze!
                float fogEnd = max(480.0, uFogFar);
                float distFog = smoothstep(fogEnd * 0.24, fogEnd * 0.88, vCamDist);
                float seaHorizon = smoothstep(140.0, 920.0, seaDist) * 0.45;
                float horizonT = clamp(max(distFog, seaHorizon), 0.0, 1.0);
                finalCol = mix(finalCol, skyHaze, horizonT);

                // Soft translucent wet edge right where swash laps onto wet sand (seaDist = 0..2.2m); solid deep sea!
                float edgeAlpha = smoothstep(0.0, 1.8, seaDist + foamMask * 1.4);
                float baseAlpha = mix(clamp(0.88 + foamMask * 0.12, 0.0, 1.0), 1.0, smoothstep(8.0, 32.0, seaDist));
                fragColor = vec4(clamp(finalCol, 0.0, 1.0), baseAlpha * edgeAlpha);
            }
        """

        // =========================================================================
        // 100% GPU HINO RM2 3D BUS SHADER (Static VBO + Full PBR Clearcoat/Glass/Lights)
        // Eliminates 100% of CPU per-frame vertex loops & multi-MB glBufferData uploads!
        // =========================================================================
        private const val HINO_WIPER_GLSL = """
            vec2 rotateWiper(vec2 value) {
                return vec2(dot(value, vec2(uWiperCS.x, -uWiperCS.y)),
                            dot(value, vec2(uWiperCS.y,  uWiperCS.x)));
            }
            vec3 sweepWiper(vec3 p, int part) {
                vec2 pivot = vec2(part == 14 ? -0.16 : 0.48, 1.46);
                vec2 position = pivot + rotateWiper(p.xy - pivot);
                // Follow the windscreen crown as the blade sweeps toward the centre.
                p.z += 0.085 * (p.x * p.x - position.x * position.x);
                return vec3(position, p.z);
            }
        """

        private const val HINO_BUS_VS = """#version 300 es
            precision highp float;
            layout(location = 0) in vec3 aLocalPos;
            layout(location = 1) in vec3 aLocalNorm;
            layout(location = 2) in vec2 aUv;
            layout(location = 3) in vec4 aBaseColor;
            layout(location = 4) in vec4 aPartParams; // x = partId, y = matType, z = doorFlag (0/1/2), w = gpuBias
            layout(location = 5) in vec4 aCoachPositionYaw; // xyz and cos(yaw)
            layout(location = 6) in vec4 aCoachPose; // sin(yaw), pitch, livery, brake

            uniform vec3 uCamEye;
            uniform vec3 uCamRight;
            uniform vec3 uCamUp;
            uniform vec3 uCamFwd;
            uniform vec4 uProjParams;

            uniform vec3 uBusPos;
            uniform vec2 uBusYawCS;       // (cosYaw, sinYaw)
            uniform vec4 uBusPitchRoll;   // (pitchCos, pitchSin, rollCos, rollSin)
            uniform vec4 uWheelSpinSteer; // (spinCos, spinSin, steerCos, steerSin)
            uniform vec4 uDoorTransform;  // (doorOutX, doorFwdZ, doorCos, doorSin)
            uniform float uDoorOpenActive;
            uniform vec2 uSteerWheelCS;   // (swCos, swSin)
            uniform vec2 uWiperCS;
            uniform bool uTrafficCoach;

            $HINO_WIPER_GLSL

            out highp vec3 vWorldPos;
            out highp vec3 vLocalPos;
            out mediump vec3 vWorldNorm;
            out highp vec2 vUv;
            out mediump vec4 vBaseColor;
            flat out mediump vec3 vPartMatDoor;
            flat out mediump vec2 vCoachVariantBrake;

            void main() {
                int pid = int(aPartParams.x + 0.5);
                int matType = int(aPartParams.y + 0.5);
                float doorFlag = aPartParams.z;
                float gpuBias = aPartParams.w;

                // Cull interior door backface when door is closed
                vec3 camOffset = uCamEye - uBusPos;
                if ((!uTrafficCoach && doorFlag > 1.5 && uDoorOpenActive < 0.5) ||
                    (pid == 16 && dot(camOffset, camOffset) > 900.0)) {
                    gl_Position = vec4(0.0, 0.0, 2.0, 1.0);
                    vWorldPos = vec3(0.0);
                    vLocalPos = vec3(0.0);
                    vWorldNorm = vec3(0.0, 1.0, 0.0);
                    vUv = vec2(0.0);
                    vBaseColor = vec4(0.0);
                    vPartMatDoor = vec3(0.0);
                    vCoachVariantBrake = vec2(0.0);
                    return;
                }

                float c = uTrafficCoach ? aCoachPositionYaw.w : uBusYawCS.x;
                float s = uTrafficCoach ? aCoachPose.x : uBusYawCS.y;
                float pitchCos = uBusPitchRoll.x;
                float pitchSin = uBusPitchRoll.y;
                float rollCos = uBusPitchRoll.z;
                float rollSin = uBusPitchRoll.w;

                vec3 lp = aLocalPos;
                vec3 ln = aLocalNorm;
                if (!uTrafficCoach && (pid == 14 || pid == 15)) {
                    lp = sweepWiper(lp, pid);
                    ln.xy = rotateWiper(ln.xy);
                }
                vec3 tp;

                if (uTrafficCoach) {
                    float cp = cos(aCoachPose.y);
                    float sp = sin(aCoachPose.y);
                    tp = vec3(lp.x, lp.y * cp - lp.z * sp, lp.y * sp + lp.z * cp);
                    ln.yz = vec2(ln.y * cp - ln.z * sp, ln.y * sp + ln.z * cp);
                } else if (pid >= 6 && pid <= 11) {
                    float isFront = (pid == 6 || pid == 7) ? 1.0 : 0.0;
                    float axleZ = mix(-2.80, 3.00, isFront);
                    float dy = lp.y - 0.52;
                    float dz = lp.z - axleZ;
                    float sy = 0.52 + dy * uWheelSpinSteer.x - dz * uWheelSpinSteer.y;
                    float sz = axleZ + dy * uWheelSpinSteer.y + dz * uWheelSpinSteer.x;
                    float nsy = ln.y * uWheelSpinSteer.x - ln.z * uWheelSpinSteer.y;
                    float nsz = ln.y * uWheelSpinSteer.y + ln.z * uWheelSpinSteer.x;
                    ln = vec3(ln.x, nsy, nsz);
                    if (pid == 6) {
                        float dx = lp.x + 1.02;
                        float dzs = sz - 3.00;
                        tp = vec3(-1.02 + dx * uWheelSpinSteer.z + dzs * uWheelSpinSteer.w, sy, 3.00 - dx * uWheelSpinSteer.w + dzs * uWheelSpinSteer.z);
                        float rnx = ln.x * uWheelSpinSteer.z + ln.z * uWheelSpinSteer.w;
                        float rnz = -ln.x * uWheelSpinSteer.w + ln.z * uWheelSpinSteer.z;
                        ln.x = rnx;
                        ln.z = rnz;
                    } else if (pid == 7) {
                        float dx = lp.x - 1.02;
                        float dzs = sz - 3.00;
                        tp = vec3(1.02 + dx * uWheelSpinSteer.z + dzs * uWheelSpinSteer.w, sy, 3.00 - dx * uWheelSpinSteer.w + dzs * uWheelSpinSteer.z);
                        float rnx = ln.x * uWheelSpinSteer.z + ln.z * uWheelSpinSteer.w;
                        float rnz = -ln.x * uWheelSpinSteer.w + ln.z * uWheelSpinSteer.z;
                        ln.x = rnx;
                        ln.z = rnz;
                    } else {
                        tp = vec3(lp.x, sy, sz);
                    }
                } else if (pid == 12) {
                    float swCt = 0.7880108; // cos(38 deg)
                    float swSt = 0.6156615; // sin(38 deg)
                    float rx = lp.x - 0.62;
                    float dyW = lp.y - 1.94;
                    float dzW = lp.z - 5.12;
                    float ryL = dyW * swCt - dzW * swSt;
                    float rzL = -dyW * swSt - dzW * swCt;
                    float rxR = rx * uSteerWheelCS.x - ryL * uSteerWheelCS.y;
                    float ryR = rx * uSteerWheelCS.y + ryL * uSteerWheelCS.x;
                    vec3 sp = vec3(0.62 + rxR, 1.94 + ryR * swCt - rzL * swSt, 5.12 - ryR * swSt - rzL * swCt);
                    float dy0 = sp.y - 0.55;
                    float dz0 = sp.z - 0.10;
                    float ry1 = dy0 * rollCos + sp.x * rollSin;
                    tp = vec3(sp.x * rollCos - dy0 * rollSin, 0.55 + ry1 * pitchCos - dz0 * pitchSin, 0.10 + ry1 * pitchSin + dz0 * pitchCos);
                    float nry = ln.y * rollCos + ln.x * rollSin;
                    float nrx = ln.x * rollCos - ln.y * rollSin;
                    ln = vec3(nrx, nry * pitchCos - ln.z * pitchSin, nry * pitchSin + ln.z * pitchCos);
                } else {
                    vec3 dp = lp;
                    if (doorFlag > 0.5 && uDoorOpenActive > 0.5) {
                        float dxD = lp.x - (-1.23);
                        float dzD = lp.z - 4.82;
                        dp.x = -1.23 + uDoorTransform.x + dxD * uDoorTransform.z + dzD * uDoorTransform.w;
                        dp.z = 4.82 + uDoorTransform.y - dxD * uDoorTransform.w + dzD * uDoorTransform.z;
                        float rnx = ln.x * uDoorTransform.z + ln.z * uDoorTransform.w;
                        float rnz = -ln.x * uDoorTransform.w + ln.z * uDoorTransform.z;
                        ln.x = rnx;
                        ln.z = rnz;
                        if (doorFlag > 1.5) {
                            float thick = (matType == 8) ? 0.008 : 0.024;
                            dp.x += uDoorTransform.z * thick;
                            dp.z -= uDoorTransform.w * thick;
                        }
                    }
                    float dy0 = dp.y - 0.55;
                    float dz0 = dp.z - 0.10;
                    float ry1 = dy0 * rollCos + dp.x * rollSin;
                    tp = vec3(dp.x * rollCos - dy0 * rollSin, 0.55 + ry1 * pitchCos - dz0 * pitchSin, 0.10 + ry1 * pitchSin + dz0 * pitchCos);
                    float nry = ln.y * rollCos + ln.x * rollSin;
                    float nrx = ln.x * rollCos - ln.y * rollSin;
                    ln = vec3(nrx, nry * pitchCos - ln.z * pitchSin, nry * pitchSin + ln.z * pitchCos);
                }

                vec3 origin = uTrafficCoach ? aCoachPositionYaw.xyz : uBusPos;
                vec3 wPos = origin + vec3(tp.x * c + tp.z * s, tp.y, -tp.x * s + tp.z * c);

                vec3 rel = wPos - uCamEye;
                float cx = dot(rel, uCamRight);
                float cy = dot(rel, uCamUp);
                float cz = dot(rel, uCamFwd);
                float biasTerm = clamp(gpuBias, -0.06, 0.06) * 0.0012;
                float zClip = cz * (uProjParams.z + biasTerm) + uProjParams.w;
                gl_Position = vec4(cx * uProjParams.x, cy * uProjParams.y, zClip, cz);

                vWorldPos = wPos;
                vLocalPos = lp;
                vWorldNorm = normalize(vec3(ln.x * c + ln.z * s, ln.y, -ln.x * s + ln.z * c));
                vUv = aUv;
                vBaseColor = aBaseColor;
                vPartMatDoor = aPartParams.xyz;
                vCoachVariantBrake = uTrafficCoach ? aCoachPose.zw : vec2(0.0);
            }
        """

        private const val HINO_BUS_FS = """#version 300 es
            precision highp float;

            in highp vec3 vWorldPos;
            in highp vec3 vLocalPos;
            in mediump vec3 vWorldNorm;
            in highp vec2 vUv;
            in mediump vec4 vBaseColor;
            flat in mediump vec3 vPartMatDoor;
            flat in mediump vec2 vCoachVariantBrake;

            uniform sampler2D uBusAlbedoTex;
            uniform sampler2D uBusDetailTex;
            uniform samplerCube uBusEnvCube;
            uniform highp sampler2D uBusShadowAtlas;
            uniform highp mat4 uBusShadowMats[3];
            uniform int uBusActiveCascades;
            uniform vec3 uBusSunDir;
            uniform float uBusOvercast;
            uniform vec3 uCamEye;
            uniform vec4 uLightFlags;  // (headlightsOn, brakeActive, revActive, leftBlinkOn)
            uniform vec2 uLightFlags2; // (rightBlinkOn, sideMarkerRunning)

            out vec4 fragColor;

            float sampleBusShadow4Tap(highp vec3 wp, vec3 N, float viewDist) {
                if (uBusActiveCascades <= 0 || viewDist > 78.0) return 1.0;
                int cIdx = (viewDist > 24.0 && uBusActiveCascades >= 2) ? 1 : 0;
                highp vec4 lp = uBusShadowMats[cIdx] * vec4(wp + N * 0.07, 1.0);
                highp vec3 proj = lp.xyz / max(lp.w, 0.0001) * 0.5 + 0.5;
                if (proj.x < 0.01 || proj.x > 0.99 || proj.y < 0.01 || proj.y > 0.99 || proj.z > 0.999) return 1.0;
                highp vec2 tileOff = (cIdx == 0) ? vec2(0.0, 0.0) : vec2(0.5, 0.0);
                highp vec2 baseUv = tileOff + proj.xy * 0.5;
                highp float bias = (cIdx == 0) ? 0.0018 : 0.0038;
                highp float t = 0.00055;
                float s0 = (proj.z - bias <= texture(uBusShadowAtlas, baseUv + vec2(-t, -t)).r) ? 1.0 : 0.0;
                float s1 = (proj.z - bias <= texture(uBusShadowAtlas, baseUv + vec2( t, -t)).r) ? 1.0 : 0.0;
                float s2 = (proj.z - bias <= texture(uBusShadowAtlas, baseUv + vec2(-t,  t)).r) ? 1.0 : 0.0;
                float s3 = (proj.z - bias <= texture(uBusShadowAtlas, baseUv + vec2( t,  t)).r) ? 1.0 : 0.0;
                return (s0 + s1 + s2 + s3) * 0.25;
            }

            float ggxNdf(float nh, float rough) {
                float a = max(rough * rough, 0.0025);
                float a2 = a * a;
                float d = nh * nh * (a2 - 1.0) + 1.0;
                return a2 / (3.14159265 * d * d);
            }

            void main() {
                int pid = int(vPartMatDoor.x + 0.5);
                int matType = int(vPartMatDoor.y + 0.5);

                vec4 texAlb = texture(uBusAlbedoTex, vUv);
                vec4 texDet = texture(uBusDetailTex, vUv);

                // Compute screen-space UV derivatives outside divergent control flow
                vec3 dp1 = dFdx(vWorldPos);
                vec3 dp2 = dFdy(vWorldPos);
                vec2 duv1 = dFdx(vUv);
                vec2 duv2 = dFdy(vUv);

                vec3 V = normalize(uCamEye - vWorldPos);
                vec3 N = normalize(vWorldNorm);
                if (!gl_FrontFacing) N = -N;

                bool isWheel = (pid >= 6 && pid <= 11);
                float bumpStrength = 0.0;
                if (matType == 0) {
                    bumpStrength = 0.55;
                } else if (matType == 1 && isWheel) {
                    bumpStrength = 0.48;
                } else if (matType >= 3 && matType <= 6) {
                    bumpStrength = 0.62;
                } else if (matType == 11) {
                    bumpStrength = 0.52;
                }

                if (bumpStrength > 0.001) {
                    vec3 dp2perp = cross(dp2, N);
                    vec3 dp1perp = cross(N, dp1);
                    vec3 T = dp2perp * duv1.x + dp1perp * duv2.x;
                    vec3 B = dp2perp * duv1.y + dp1perp * duv2.y;
                    float maxLen2 = max(dot(T, T), dot(B, B));
                    if (maxLen2 > 1e-8) {
                        float invMax = inversesqrt(maxLen2);
                        vec2 dBump = (texDet.rg - 0.5) * 2.0 * bumpStrength;
                        N = normalize(N - (T * dBump.x + B * dBump.y) * invMax);
                    }
                }

                vec3 L = normalize(uBusSunDir);
                vec3 H = normalize(L + V);
                float viewDist = length(uCamEye - vWorldPos);
                float shadowSample = sampleBusShadow4Tap(vWorldPos, N, viewDist);
                float directSun = mix(mix(0.42, 1.0, shadowSample), 0.55, uBusOvercast * 0.72);
                float specSun = shadowSample * (1.0 - uBusOvercast * 0.78);

                float ndotl = max(dot(N, L), 0.0);
                float wrappedDiff = clamp((dot(N, L) + 0.44) / 1.44, 0.0, 1.0);
                float ndotv = clamp(abs(dot(N, V)), 0.04, 1.0);
                float ndoth = max(dot(N, H), 0.0);
                float f1 = 1.0 - ndotv;
                float f2 = f1 * f1;
                float f4 = f2 * f2;
                float f5 = f4 * f1;

                vec3 R = reflect(-V, N);
                vec3 rawCube = texture(uBusEnvCube, R).rgb;
                vec3 overcastCube = vec3(0.42, 0.48, 0.54) * (0.62 + 0.38 * clamp(R.y * 0.5 + 0.5, 0.0, 1.0));
                vec3 cubeEnv = mix(rawCube, overcastCube, uBusOvercast * 0.60);

                float skyBounce = clamp(N.y * 0.5 + 0.5, 0.0, 1.0);
                vec3 skyAmb = vec3(0.56 + 0.34 * skyBounce, 0.56 + 0.38 * skyBounce, 0.55 + 0.42 * skyBounce);
                skyAmb = mix(skyAmb, vec3(0.62 + 0.22 * skyBounce, 0.65 + 0.24 * skyBounce, 0.68 + 0.26 * skyBounce), uBusOvercast * 0.55);

                float yAo = isWheel
                    ? (0.72 + 0.28 * clamp(vLocalPos.y / 0.28, 0.0, 1.0))
                    : (0.78 + 0.22 * clamp((vLocalPos.y - 0.36) / 0.36, 0.0, 1.0));

                // 8: Tinted glass with transmission and edge reflections.
                if (matType == 8) {
                    float fresnel = 0.04 + 0.81 * f5;
                    vec3 reflection = textureLod(uBusEnvCube, R, 0.0).rgb * (1.0 - uBusOvercast * 0.33);
                    float highlight = pow(ndoth, 200.0) * 0.24 * specSun;
                    if (vCoachVariantBrake.x > 0.5) {
                        fragColor = vec4(mix(vBaseColor.rgb * 0.56, reflection, 0.15 + 0.72 * f5) + highlight, 1.0);
                        return;
                    }
                    float tintOpacity = vBaseColor.a * (1.0 - fresnel);
                    float opacity = min(fresnel + tintOpacity + highlight, 1.0);
                    vec3 reflectedLight = reflection * fresnel + vec3(highlight);
                    vec3 tintedLight = vBaseColor.rgb * tintOpacity * (0.75 + 0.25 * directSun);
                    fragColor = vec4(clamp((reflectedLight + tintedLight) / opacity, 0.0, 1.35), opacity);
                    return;
                }

                // 7: Wing mirror reflective silver glass
                if (matType == 7) {
                    float mGlint = pow(ndoth, 140.0) * 0.95 * specSun;
                    vec3 mirror = textureLod(uBusEnvCube, R, 0.0).rgb * (1.0 - uBusOvercast * 0.33);
                    vec3 col = mix(vec3(0.14, 0.18, 0.22), mirror * vec3(0.94, 0.97, 1.0), 0.88) + vec3(mGlint);
                    fragColor = vec4(clamp(col, 0.0, 1.30), 1.0);
                    return;
                }

                // 3..6: Optical headlamps, LED taillights, reverse lamps, amber blinkers & side markers
                if (matType >= 3 && matType <= 6) {
                    float lensFres = clamp(0.10 + 0.48 * f5 + 0.12 * f2, 0.08, 0.65);
                    float lensGlint = (pow(ndoth, 96.0) * 0.95 + pow(ndoth, 18.0) * 0.16) * specSun;
                    float dContour = (0.48 + 0.52 * wrappedDiff * directSun) * (0.65 + 0.35 * ndotv);
                    vec3 col;
                    if (matType == 3) {
                        if (uLightFlags.x > 0.5) {
                            float core = pow(ndotv, 6.0) * mix(.72,1.18,step(1.5,uLightFlags.x));
                            col = texAlb.rgb * (.70 + .26 * ndotv) + vec3(1.0,.92,.78) * (.32 + core)
                                + vec3(lensGlint*.26);
                        } else {
                            col = mix(texAlb.rgb * vec3(0.76, 0.82, 0.88) * dContour, cubeEnv, lensFres) + vec3(lensGlint);
                        }
                    } else if (matType == 4) {
                        if (max(uLightFlags.y, vCoachVariantBrake.y) > 0.5) {
                            float hot = ndotv * ndotv;
                            col = mix(texAlb.rgb, vec3(1.0, 0.22, 0.14), 0.35) * vec3(1.75 + 0.20 * hot, 0.26 + 0.24 * hot, 0.16 + 0.12 * hot) + vec3(lensGlint * 0.3);
                        } else if (uLightFlags.x > 0.5) {
                            float hot = ndotv * ndotv;
                            col = texAlb.rgb * vec3(1.12 + 0.15 * ndotv, 0.14 + 0.10 * hot, 0.12 + 0.08 * hot) + vec3(lensGlint * 0.4);
                        } else {
                            col = mix(texAlb.rgb * vec3(0.82, 0.42, 0.46) * dContour, cubeEnv, lensFres * 0.55) + vec3(lensGlint * 0.8);
                        }
                    } else if (matType == 5) {
                        if (uLightFlags.z > 0.5) {
                            float core = clamp(0.88 + 0.38 * ndotv, 0.0, 1.35);
                            col = texAlb.rgb * vec3(1.22 * core, 1.26 * core, 1.32 * core) + vec3(lensGlint * 0.4);
                        } else {
                            col = mix(texAlb.rgb * vec3(0.70, 0.74, 0.80) * dContour, cubeEnv, lensFres * 0.6) + vec3(lensGlint * 0.8);
                        }
                    } else {
                        bool blinkOn = (pid == 4 && uLightFlags.w > 0.5) || (pid == 5 && uLightFlags2.x > 0.5);
                        bool sideRun = (uLightFlags2.y > 0.5) && (abs(vLocalPos.z) < 4.5);
                        if (blinkOn || sideRun) {
                            float boost = blinkOn ? 1.48 : 1.05;
                            float hot = ndotv * ndotv;
                            col = texAlb.rgb * vec3(1.0, 0.58 + 0.22 * hot, 0.08 + 0.10 * hot) * boost + vec3(lensGlint * 0.3);
                        } else {
                            col = mix(texAlb.rgb * vec3(0.88, 0.56, 0.18) * dContour, cubeEnv, lensFres * 0.50) + vec3(lensGlint * 0.75);
                        }
                    }
                    fragColor = vec4(clamp(col, 0.0, 1.85), 1.0);
                    return;
                }

                // 0: UV-mapped clearcoat coachwork + panel shutlines & rear louvers
                if (matType == 0) {
                    float rough = texDet.b;
                    float texAo = texDet.a;
                    float lightFac = (0.56 + 0.36 * wrappedDiff * directSun) * texAo * yAo;
                    vec3 paint = texAlb.rgb;
                    int livery = int(vCoachVariantBrake.x + 0.5);
                    if (livery >= 1 && livery <= 4 && abs(vLocalPos.z) < 5.35 && vLocalPos.y < 2.12) {
                        vec3 tone = vec3(0.68, 0.14, 0.15);
                        if (livery == 2) tone = vec3(0.17, 0.35, 0.55);
                        if (livery == 3) tone = vec3(0.72, 0.28, 0.49);
                        if (livery == 4) tone = vec3(0.12, 0.36, 0.66);
                        float band = 1.0 - smoothstep(1.06, 1.14, vLocalPos.y);
                        float texShade = 0.84 + 0.16 * texDet.a;
                        vec3 top = livery == 1 ? vec3(0.94, 0.84, 0.66) : vec3(0.93, 0.95, 0.97);
                        paint = mix(top, tone, band) * texShade;
                    }
                    vec3 lit = paint * skyAmb * lightFac;
                    float ccMask = 1.0 - smoothstep(0.18, 0.50, rough);
                    float ccFres = (0.04 + 0.48 * f5 + 0.08 * f4) * ccMask * texAo;
                    float spec = (ggxNdf(ndoth, max(rough, 0.09)) * 0.022 * ccMask + pow(ndoth, 14.0) * 0.05) * specSun * texAo;
                    vec3 col = mix(lit, cubeEnv, ccFres * 0.58) + vec3(spec, spec * 0.99, spec * 0.96);
                    fragColor = vec4(clamp(col, 0.0, 1.25), 1.0);
                    return;
                }

                // 2: Chrome emblems, headlamp reflector bowls, exhaust, brushed alloy rims
                if (matType == 2) {
                    float metalRough = isWheel ? 0.18 : 0.06;
                    float reflWeight = isWheel ? (0.48 + 0.32 * f5) : (0.76 + 0.20 * f5);
                    float lightFac = (0.52 + 0.42 * wrappedDiff * directSun) * yAo;
                    vec3 metalAlb = vBaseColor.rgb * skyAmb * lightFac;
                    float mSpec = (ggxNdf(ndoth, metalRough) * 0.036 + pow(ndoth, 12.0) * 0.10) * specSun;
                    vec3 envTint = cubeEnv * mix(vec3(1.0), vBaseColor.rgb, isWheel ? 0.25 : 0.10);
                    vec3 col = mix(metalAlb, envTint, reflWeight) + vec3(mSpec, mSpec, mSpec * 0.96);
                    fragColor = vec4(clamp(col, 0.0, 1.35), 1.0);
                    return;
                }

                // 10: Satin Pearl White rooftop AC fiberglass shell & Royal Blue luggage latch
                if (matType == 10) {
                    float lightFac = (0.56 + 0.36 * wrappedDiff * directSun) * yAo;
                    vec3 lit = vBaseColor.rgb * skyAmb * lightFac;
                    float fres = 0.04 + 0.34 * f5;
                    float spec = (ggxNdf(ndoth, 0.24) * 0.026 + pow(ndoth, 16.0) * 0.05) * specSun;
                    vec3 col = mix(lit, cubeEnv, fres * 0.42) + vec3(spec);
                    fragColor = vec4(clamp(col, 0.0, 1.15), 1.0);
                    return;
                }

                // 11: Perforated rooftop AC fan grille (Tile 5)
                if (matType == 11) {
                    float ao = texDet.a * yAo;
                    float lightFac = (0.54 + 0.38 * wrappedDiff * directSun) * ao;
                    vec3 lit = texAlb.rgb * skyAmb * lightFac;
                    float spec = pow(ndoth, 20.0) * 0.14 * specSun * ao;
                    vec3 col = mix(lit, cubeEnv, (0.04 + 0.16 * f5) * ao) + vec3(spec);
                    fragColor = vec4(clamp(col, 0.0, 1.10), 1.0);
                    return;
                }

                // 9: Matte cabin interior (seats, dash, steering wheel)
                if (matType == 9) {
                    float lightFac = (0.48 + 0.32 * wrappedDiff * directSun) * yAo;
                    vec3 lit = vBaseColor.rgb * skyAmb * lightFac;
                    float spec = pow(ndoth, 12.0) * 0.04 * specSun;
                    fragColor = vec4(clamp(lit + vec3(spec), 0.0, 1.0), 1.0);
                    return;
                }

                // 1 (default): Satin/matte rubber seals, mullions, wipers, bumpers & grooved tires
                vec3 rubAlb = isWheel ? texAlb.rgb : vBaseColor.rgb;
                float rubAo = isWheel ? (texDet.a * yAo) : yAo;
                float rubSpec = pow(ndoth, isWheel ? 10.0 : 16.0) * (isWheel ? 0.08 : 0.12) * specSun * rubAo;
                float rubLight = (0.54 + 0.38 * wrappedDiff * directSun) * rubAo;
                vec3 rubLit = rubAlb * skyAmb * rubLight;
                vec3 rubCol = mix(rubLit, cubeEnv, (0.02 + 0.08 * f5) * rubAo) + vec3(rubSpec);
                fragColor = vec4(clamp(rubCol, 0.0, 1.05), 1.0);
            }
        """

        private const val HINO_BUS_SHADOW_VS = """#version 300 es
            precision highp float;
            layout(location = 0) in vec3 aLocalPos;
            layout(location = 4) in vec4 aPartParams; // x = partId, y = matType, z = doorFlag, w = gpuBias

            uniform highp mat4 uLightVP;
            uniform vec3 uBusPos;
            uniform vec2 uBusYawCS;
            uniform vec4 uBusPitchRoll;
            uniform vec4 uWheelSpinSteer;
            uniform vec4 uDoorTransform;
            uniform float uDoorOpenActive;
            uniform vec2 uWiperCS;

            $HINO_WIPER_GLSL

            void main() {
                int pid = int(aPartParams.x + 0.5);
                int matType = int(aPartParams.y + 0.5);
                float doorFlag = aPartParams.z;
                if ((doorFlag > 1.5 && uDoorOpenActive < 0.5) || pid == 16) {
                    gl_Position = vec4(0.0, 0.0, 2.0, 1.0);
                    return;
                }

                float c = uBusYawCS.x;
                float s = uBusYawCS.y;
                float pitchCos = uBusPitchRoll.x;
                float pitchSin = uBusPitchRoll.y;
                float rollCos = uBusPitchRoll.z;
                float rollSin = uBusPitchRoll.w;

                vec3 lp = aLocalPos;
                if (pid == 14 || pid == 15) lp = sweepWiper(lp, pid);
                vec3 tp;
                if (pid >= 6 && pid <= 11) {
                    float isFront = (pid == 6 || pid == 7) ? 1.0 : 0.0;
                    float axleZ = mix(-2.80, 3.00, isFront);
                    float dy = lp.y - 0.52;
                    float dz = lp.z - axleZ;
                    float sy = 0.52 + dy * uWheelSpinSteer.x - dz * uWheelSpinSteer.y;
                    float sz = axleZ + dy * uWheelSpinSteer.y + dz * uWheelSpinSteer.x;
                    if (pid == 6) {
                        float dx = lp.x + 1.02;
                        float dzs = sz - 3.00;
                        tp = vec3(-1.02 + dx * uWheelSpinSteer.z + dzs * uWheelSpinSteer.w, sy, 3.00 - dx * uWheelSpinSteer.w + dzs * uWheelSpinSteer.z);
                    } else if (pid == 7) {
                        float dx = lp.x - 1.02;
                        float dzs = sz - 3.00;
                        tp = vec3(1.02 + dx * uWheelSpinSteer.z + dzs * uWheelSpinSteer.w, sy, 3.00 - dx * uWheelSpinSteer.w + dzs * uWheelSpinSteer.z);
                    } else {
                        tp = vec3(lp.x, sy, sz);
                    }
                } else {
                    vec3 dp = lp;
                    if (doorFlag > 0.5 && uDoorOpenActive > 0.5) {
                        float dxD = lp.x - (-1.23);
                        float dzD = lp.z - 4.82;
                        dp.x = -1.23 + uDoorTransform.x + dxD * uDoorTransform.z + dzD * uDoorTransform.w;
                        dp.z = 4.82 + uDoorTransform.y - dxD * uDoorTransform.w + dzD * uDoorTransform.z;
                        if (doorFlag > 1.5) {
                            float thick = (matType == 8) ? 0.008 : 0.024;
                            dp.x += uDoorTransform.z * thick;
                            dp.z -= uDoorTransform.w * thick;
                        }
                    }
                    float dy0 = dp.y - 0.55;
                    float dz0 = dp.z - 0.10;
                    float ry1 = dy0 * rollCos + dp.x * rollSin;
                    tp = vec3(dp.x * rollCos - dy0 * rollSin, 0.55 + ry1 * pitchCos - dz0 * pitchSin, 0.10 + ry1 * pitchSin + dz0 * pitchCos);
                }

                vec3 wPos = vec3(
                    uBusPos.x + tp.x * c + tp.z * s,
                    uBusPos.y + tp.y,
                    uBusPos.z - tp.x * s + tp.z * c
                );
                gl_Position = uLightVP * vec4(wPos, 1.0);
            }
        """

        private const val HINO_BUS_SHADOW_FS = """#version 300 es
            precision mediump float;
            void main() {
            }
        """

        private const val PEECHI_DAM_VS = """#version 300 es
            precision highp float;
            layout(location = 0) in vec3 aPos;
            layout(location = 1) in vec3 aNorm;
            layout(location = 2) in vec2 aUv;
            layout(location = 3) in vec2 aMatAo; // x = layer (0..15) or sign (100..103), y = ao or negative emissive

            uniform vec3 uCamEye;
            uniform vec3 uCamRight;
            uniform vec3 uCamUp;
            uniform vec3 uCamFwd;
            uniform vec4 uProjParams;
            uniform float uYOffset;

            out vec3 vWorldPos;
            out vec3 vNormal;
            out vec2 vUv;
            out vec2 vMatAo;
            out float vCamDist;

            void main() {
                vec3 wp = vec3(aPos.x, aPos.y + uYOffset, aPos.z);
                vec3 rel = wp - uCamEye;
                float cx = dot(rel, uCamRight);
                float cy = dot(rel, uCamUp);
                float cz = dot(rel, uCamFwd);
                gl_Position = vec4(
                    cx * uProjParams.x,
                    cy * uProjParams.y,
                    cz * uProjParams.z + uProjParams.w,
                    cz
                );
                vWorldPos = wp;
                vNormal = normalize(aNorm);
                vUv = aUv;
                vMatAo = aMatAo;
                vCamDist = length(rel);
            }
        """

        private const val PEECHI_DAM_FS = """#version 300 es
            precision highp float;

            in vec3 vWorldPos;
            in vec3 vNormal;
            in vec2 vUv;
            in vec2 vMatAo;
            in float vCamDist;

            uniform highp sampler2DArray uPeechiTexArray;
            uniform sampler2D uPeechiSignAtlas;
            uniform vec3 uCamEye;

            out vec4 fragColor;

            void main() {
                float layerId = vMatAo.x;
                float aoOrEmissive = vMatAo.y;
                vec3 albedo;
                if (layerId >= 99.5) {
                    // Android Bitmap row-0 is top, matching PeechiDamEnvironmentSystem's sign UV layout directly
                    albedo = texture(uPeechiSignAtlas, vUv).rgb;
                } else {
                    albedo = texture(uPeechiTexArray, vec3(vUv, layerId)).rgb;
                }

                // Warm colonial globe lamp emission (encoded via negative aoOrEmissive)
                if (aoOrEmissive < -0.1) {
                    vec3 glow = vec3(1.0, 0.90, 0.68) * clamp(-aoOrEmissive * 1.15, 0.85, 1.35);
                    fragColor = vec4(glow, 1.0);
                    return;
                }

                vec3 N = normalize(vNormal);
                vec3 sunDir = normalize(vec3(-0.398, 0.777, 0.478));
                vec3 V = normalize(uCamEye - vWorldPos);
                vec3 H = normalize(sunDir + V);

                float ndl = max(dot(N, sunDir), 0.0);
                float skyHemi = N.y * 0.5 + 0.5;
                vec3 ambCol = mix(vec3(0.32, 0.36, 0.34), vec3(0.56, 0.64, 0.72), skyHemi);
                vec3 sunCol = vec3(1.06, 0.99, 0.88) * ndl;
                float ao = clamp(aoOrEmissive, 0.25, 1.0);

                // Subtle waterline damp darkening near stilling basin (Y=0..3.5) and reservoir (Y=33..34.8)
                float dampToe = 1.0 - smoothstep(0.0, 3.6, vWorldPos.y);
                float dampRes = smoothstep(32.5, 33.4, vWorldPos.y) * (1.0 - smoothstep(33.9, 35.1, vWorldPos.y));
                float damp = max(dampToe * step(3455.0, vWorldPos.x), dampRes * step(3499.0, vWorldPos.x));
                albedo *= (1.0 - 0.22 * damp);

                vec3 lit = albedo * (ambCol * 0.78 + sunCol * 0.82) * ao;

                // Subtle Fresnel wet sheen on damp lower stone / steel gates
                float isSteel = (layerId > 3.5 && layerId < 4.5) || (layerId > 13.5 && layerId < 14.5) ? 1.0 : 0.0;
                float specPow = mix(18.0, 36.0, isSteel);
                float specAmp = mix(0.04 + 0.14 * damp, 0.28, isSteel);
                float spec = pow(max(dot(N, H), 0.0), specPow) * specAmp * (0.35 + 0.65 * ndl);
                lit += vec3(0.95, 0.97, 1.0) * spec;

                // Humid Western Ghats atmospheric perspective haze
                float fogAmt = smoothstep(180.0, 1450.0, vCamDist) * 0.48;
                vec3 hazeCol = vec3(0.68, 0.77, 0.84);
                fragColor = vec4(clamp(mix(lit, hazeCol, fogAmt), 0.0, 1.0), 1.0);
            }
        """
    }
}
