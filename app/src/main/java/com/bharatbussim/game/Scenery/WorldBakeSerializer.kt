package com.bharatbussim.game.scenery

import android.content.Context
import com.bharatbussim.game.model.BusTerminalSpec
import com.bharatbussim.game.model.CircleObstacleInput
import com.bharatbussim.game.model.ImpactMaterial
import com.bharatbussim.game.model.ObbObstacleInput
import com.bharatbussim.game.model.RoadEndCap
import com.bharatbussim.game.model.RoadFrame
import com.bharatbussim.game.model.RoadJunctionBellmouth
import com.bharatbussim.game.model.RoadMergeGore
import com.bharatbussim.game.model.RoadsideBarrierInput
import com.bharatbussim.game.model.TerminalBaySpec
import com.bharatbussim.game.model.TerminalBounds2D
import com.bharatbussim.game.model.TerminalPoint2D
import com.bharatbussim.game.model.ThrissurOsmRoad
import com.bharatbussim.game.model.Vec3
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.floor
import kotlin.math.max

/**
 * Compact sequential binary serializers/deserializers for deterministic Thrissur world data.
 *
 * Eliminates JSON parsing, road resampling, road/water mesh generation, procedural 3D scenery
 * model synthesis, seeded town/tree placement, 15.7s roadside gap-filler coverage walks, and
 * 100m chunk bucketing on startup by storing pre-baked, versioned, SHA-256 input-hashed,
 * CRC32-verified binary archives (`*.bbsk`).
 */
internal object WorldBakeSerializer {

    const val FILE_ROAD_NETWORK = "baked_road_network.bbsk"
    const val FILE_STATIC_WORLD = "baked_static_world.bbsk"
    const val FILE_WORLD_SCENERY = "baked_world_scenery.bbsk"

    const val VERSION_ROAD_NETWORK = 24
    const val VERSION_STATIC_WORLD = 32
    const val VERSION_WORLD_SCENERY = 33

    data class BakedRoadNetworkBundle(
        val roads: List<ThrissurOsmRoad>,
        val bellmouths: List<RoadJunctionBellmouth>,
        val mergeGores: List<RoadMergeGore>,
        val endCaps: List<RoadEndCap>,
        val terminals: List<BusTerminalSpec>
    )

    data class BakedStaticWorldBundle(
        val roadCount: Int,
        val roadFloats: FloatArray,
        val corridorBarriers: List<RoadsideBarrierInput>,
        val landmarkFloats: FloatArray,
        val landmarkFloatCount: Int,
        val waterSurfaceFloats: FloatArray,
        val waterSurfaceVertexCount: Int,
        val waterMistFloats: FloatArray,
        val waterMistVertexCount: Int
    )

    data class BakedStaticWorldChunkedBundle(
        val roadCount: Int,
        val roadChunks: List<FloatArray>,
        val roadFloatCount: Int,
        val corridorBarriers: List<RoadsideBarrierInput>,
        val landmarkFloats: FloatArray,
        val landmarkFloatCount: Int,
        val waterSurfaceFloats: FloatArray,
        val waterSurfaceVertexCount: Int,
        val waterMistFloats: FloatArray,
        val waterMistVertexCount: Int
    )

    /** Zero-heap-copy view into a direct ByteBuffer backing `baked_static_world.bbsk`. */
    data class BakedStaticWorldDirectView(
        val roadCount: Int,
        val roadFloatBuf: java.nio.FloatBuffer?,
        val roadFloatCount: Int,
        val corridorBarriers: List<RoadsideBarrierInput>,
        val landmarkFloats: FloatArray,
        val landmarkFloatCount: Int,
        val waterSurfaceFloats: FloatArray,
        val waterSurfaceVertexCount: Int,
        val waterMistFloats: FloatArray,
        val waterMistVertexCount: Int
    )

    data class BakedWorldSceneryBundle(
        val assets: Map<String, SceneryModelAsset>,
        val instances: List<SceneryInstance>,
        val chunkBuckets: HashMap<Long, ArrayList<SceneryInstance>>,
        val buildingObbs: List<ObbObstacleInput>,
        val propAndTreeColliders: List<CircleObstacleInput>
    )

    fun computeRoadNetworkInputHash(context: Context?): ByteArray =
        FastAssetReader.computeAssetInputsHash(
            context = context,
            assetPaths = listOf("thrissur_osm_roads.json", "road_types.json", "terminals.json"),
            extraSalts = listOf("BBS_ROAD_NET_V$VERSION_ROAD_NETWORK")
        )

    fun computeStaticWorldInputHash(context: Context?): ByteArray =
        FastAssetReader.computeAssetInputsHash(
            context = context,
            assetPaths = listOf("thrissur_osm_roads.json", "road_types.json", "terminals.json", GhatRelief.FILE, GhatRelief.PALAKKAD_FILE),
            extraSalts = listOf("BBS_STATIC_WORLD_V$VERSION_STATIC_WORLD")
        )

    fun computeWorldSceneryInputHash(context: Context?, includeTerminalBin: Boolean = true): ByteArray {
        val paths = if (includeTerminalBin) {
            listOf("thrissur_osm_roads.json", "road_types.json", "terminals.json", "kerala_bus_stands.bin")
        } else {
            listOf("thrissur_osm_roads.json", "road_types.json", "terminals.json")
        }
        return FastAssetReader.computeAssetInputsHash(
            context = context,
            assetPaths = paths + GhatRelief.FILE + GhatSettlements.FILE + GhatRelief.PALAKKAD_FILE + GhatSettlements.PALAKKAD_FILE,
            extraSalts = listOf("BBS_WORLD_SCENERY_V$VERSION_WORLD_SCENERY")
        )
    }

    // =========================================================================
    // 1. ROAD NETWORK + TERMINALS SERIALIZATION (Zero JSON parsing at startup)
    // =========================================================================

    fun serializeRoadNetwork(bundle: BakedRoadNetworkBundle): ByteArray {
        val w = FastBinWriter(2 * 1024 * 1024)
        // Roads
        w.writeInt(bundle.roads.size)
        for (r in bundle.roads) {
            w.writeString(r.id)
            w.writeString(r.name)
            w.writeString(r.roadType)
            w.writeFloat(r.widthM)
            w.writeInt(r.lanes)
            var flags = 0
            if (r.divided) flags = flags or 1
            if (r.closedLoop) flags = flags or 2
            if (r.oneWayClockwise) flags = flags or 4
            w.writeByte(flags)
            w.writeFloat(r.realDistanceM)
            w.writeInt(r.blenderVertCount)
            w.writeInt(r.blenderQuadCount)
            w.writeString(r.roadClass)

            w.writeInt(r.stepNames.size)
            for (s in r.stepNames) w.writeString(s)

            w.writeInt(r.points.size)
            for (p in r.points) {
                w.writeFloat(p.x); w.writeFloat(p.y); w.writeFloat(p.z)
            }

            w.writeInt(r.frames.size)
            for (f in r.frames) writeRoadFrame(w, f)
        }

        // Bellmouths
        w.writeInt(bundle.bellmouths.size)
        for (bm in bundle.bellmouths) {
            w.writeString(bm.branchRoadId)
            w.writeByte(if (bm.isBranchStart) 1 else 0)
            w.writeVec3(bm.centerPos)
            writeRoadFrame(w, bm.tBefore)
            writeRoadFrame(w, bm.tCenter)
            writeRoadFrame(w, bm.tAfter)
            w.writeFloat(bm.trunkBeforeSideSign)
            w.writeFloat(bm.trunkCenterSideSign)
            w.writeFloat(bm.trunkAfterSideSign)
            writeRoadFrame(w, bm.bTip)
            writeRoadFrame(w, bm.bThroat)
            w.writeFloat(bm.bBeforeSign)
            w.writeFloat(bm.bAfterSign)
            w.writeString(bm.trunkRoadId)
            w.writeString(bm.trunkRoadIdAfter)
            w.writeInt(bm.tBeforeIdx)
            w.writeInt(bm.tCenterIdx)
            w.writeInt(bm.tAfterIdx)
            w.writeInt(bm.bTipIdx)
            w.writeInt(bm.bThroatIdx)
        }

        // Merge Gores
        w.writeInt(bundle.mergeGores.size)
        for (mg in bundle.mergeGores) {
            w.writeString(mg.id)
            w.writeString(mg.trunkRoadId)
            w.writeByte((if (mg.trunkAtEnd) 1 else 0) or (if (mg.branchAtStart) 2 else 0))
            w.writeString(mg.leftBranchId)
            w.writeString(mg.rightBranchId)
            writeRoadFrame(w, mg.trunkFrame)
            writeRoadFrame(w, mg.leftBranchFrame)
            writeRoadFrame(w, mg.rightBranchFrame)
        }

        // End Caps
        w.writeInt(bundle.endCaps.size)
        for (ec in bundle.endCaps) {
            w.writeString(ec.roadId)
            w.writeByte((if (ec.isStart) 1 else 0) or (if (ec.divided) 2 else 0))
            writeRoadFrame(w, ec.frame)
            w.writeVec3(ec.outwardDir)
            w.writeString(ec.roadType)
        }

        // Bus Terminals
        w.writeInt(bundle.terminals.size)
        for (t in bundle.terminals) {
            w.writeString(t.id)
            w.writeString(t.englishName)
            w.writeString(t.malayalamName)
            w.writeString(t.town)
            w.writeString(t.styleId)
            w.writeString(t.roofType)
            w.writeString(t.paletteId)
            w.writeFloat(t.widthM)
            w.writeFloat(t.depthM)
            w.writeFloat(t.orientationYawRad)
            w.writeVec3(t.center)
            w.writeFloat(t.mapPosition.x)
            w.writeFloat(t.mapPosition.z)
            w.writeInt(t.plotPolygon.size)
            for (pt in t.plotPolygon) {
                w.writeFloat(pt.x); w.writeFloat(pt.z)
            }
            w.writeFloat(t.apronBounds.minX)
            w.writeFloat(t.apronBounds.maxX)
            w.writeFloat(t.apronBounds.minZ)
            w.writeFloat(t.apronBounds.maxZ)
            w.writeString(t.entryRoadId)
            w.writeString(t.exitRoadId)
            w.writeVec3(t.entryPoint)
            w.writeFloat(t.entryHeadingRad)
            w.writeString(t.entryDirectionLabel)
            w.writeVec3(t.exitPoint)
            w.writeFloat(t.exitHeadingRad)
            w.writeString(t.exitDirectionLabel)
            w.writeInt(t.bays.size)
            for (bay in t.bays) {
                w.writeInt(bay.bayNumber)
                w.writeString(bay.zone)
                w.writeFloat(bay.cx)
                w.writeFloat(bay.cz)
                w.writeFloat(bay.headingRad)
                w.writeInt(bay.destinations.size)
                for (d in bay.destinations) w.writeString(d)
            }
        }
        return w.toByteArray()
    }

    fun deserializeRoadNetwork(bb: ByteBuffer): BakedRoadNetworkBundle {
        bb.order(ByteOrder.LITTLE_ENDIAN)
        val roadCount = bb.int
        val roads = ArrayList<ThrissurOsmRoad>(roadCount)
        for (i in 0 until roadCount) {
            val id = readString(bb)
            val name = readString(bb)
            val roadType = readString(bb)
            val widthM = bb.float
            val lanes = bb.int
            val flags = bb.get().toInt() and 0xFF
            val realDistanceM = bb.float
            val blenderVertCount = bb.int
            val blenderQuadCount = bb.int
            val roadClass = readString(bb)

            val stepCount = bb.int
            val stepNames = ArrayList<String>(stepCount)
            for (s in 0 until stepCount) stepNames.add(readString(bb))

            val ptCount = bb.int
            val points = ArrayList<Vec3>(ptCount)
            for (p in 0 until ptCount) {
                points.add(Vec3(bb.float, bb.float, bb.float))
            }

            val frameCount = bb.int
            val frames = ArrayList<RoadFrame>(frameCount)
            for (f in 0 until frameCount) frames.add(readRoadFrame(bb))

            roads.add(
                ThrissurOsmRoad(
                    id = id,
                    name = name,
                    roadType = roadType,
                    widthM = widthM,
                    lanes = lanes,
                    divided = (flags and 1) != 0,
                    closedLoop = (flags and 2) != 0,
                    oneWayClockwise = (flags and 4) != 0,
                    realDistanceM = realDistanceM,
                    stepNames = stepNames,
                    points = points,
                    frames = frames,
                    blenderVertCount = blenderVertCount,
                    blenderQuadCount = blenderQuadCount,
                    roadClass = roadClass
                )
            )
        }

        val bmCount = bb.int
        val bellmouths = ArrayList<RoadJunctionBellmouth>(bmCount)
        for (i in 0 until bmCount) {
            bellmouths.add(
                RoadJunctionBellmouth(
                    branchRoadId = readString(bb),
                    isBranchStart = bb.get().toInt() != 0,
                    centerPos = readVec3(bb),
                    tBefore = readRoadFrame(bb),
                    tCenter = readRoadFrame(bb),
                    tAfter = readRoadFrame(bb),
                    trunkBeforeSideSign = bb.float,
                    trunkCenterSideSign = bb.float,
                    trunkAfterSideSign = bb.float,
                    bTip = readRoadFrame(bb),
                    bThroat = readRoadFrame(bb),
                    bBeforeSign = bb.float,
                    bAfterSign = bb.float,
                    trunkRoadId = readString(bb),
                    trunkRoadIdAfter = readString(bb),
                    tBeforeIdx = bb.int,
                    tCenterIdx = bb.int,
                    tAfterIdx = bb.int,
                    bTipIdx = bb.int,
                    bThroatIdx = bb.int
                )
            )
        }

        val mgCount = bb.int
        val mergeGores = ArrayList<RoadMergeGore>(mgCount)
        for (i in 0 until mgCount) {
            val id = readString(bb)
            val trunkRoadId = readString(bb)
            val flags = bb.get().toInt() and 0xFF
            mergeGores.add(
                RoadMergeGore(
                    id = id,
                    trunkRoadId = trunkRoadId,
                    trunkAtEnd = (flags and 1) != 0,
                    leftBranchId = readString(bb),
                    rightBranchId = readString(bb),
                    branchAtStart = (flags and 2) != 0,
                    trunkFrame = readRoadFrame(bb),
                    leftBranchFrame = readRoadFrame(bb),
                    rightBranchFrame = readRoadFrame(bb)
                )
            )
        }

        val ecCount = bb.int
        val endCaps = ArrayList<RoadEndCap>(ecCount)
        for (i in 0 until ecCount) {
            val roadId = readString(bb)
            val flags = bb.get().toInt() and 0xFF
            endCaps.add(
                RoadEndCap(
                    roadId = roadId,
                    isStart = (flags and 1) != 0,
                    frame = readRoadFrame(bb),
                    outwardDir = readVec3(bb),
                    roadType = readString(bb),
                    divided = (flags and 2) != 0
                )
            )
        }

        val termCount = bb.int
        val terminals = ArrayList<BusTerminalSpec>(termCount)
        for (i in 0 until termCount) {
            val id = readString(bb)
            val englishName = readString(bb)
            val malayalamName = readString(bb)
            val town = readString(bb)
            val styleId = readString(bb)
            val roofType = readString(bb)
            val paletteId = readString(bb)
            val widthM = bb.float
            val depthM = bb.float
            val orientationYawRad = bb.float
            val center = readVec3(bb)
            val mapPos = TerminalPoint2D(bb.float, bb.float)
            val polyCount = bb.int
            val poly = ArrayList<TerminalPoint2D>(polyCount)
            for (p in 0 until polyCount) poly.add(TerminalPoint2D(bb.float, bb.float))
            val apron = TerminalBounds2D(bb.float, bb.float, bb.float, bb.float)
            val entryRoadId = readString(bb)
            val exitRoadId = readString(bb)
            val entryPoint = readVec3(bb)
            val entryHeadingRad = bb.float
            val entryDirectionLabel = readString(bb)
            val exitPoint = readVec3(bb)
            val exitHeadingRad = bb.float
            val exitDirectionLabel = readString(bb)
            val bayCount = bb.int
            val bays = ArrayList<TerminalBaySpec>(bayCount)
            for (b in 0 until bayCount) {
                val bayNum = bb.int
                val zone = readString(bb)
                val cx = bb.float
                val cz = bb.float
                val hRad = bb.float
                val destCount = bb.int
                val dests = ArrayList<String>(destCount)
                for (d in 0 until destCount) dests.add(readString(bb))
                bays.add(TerminalBaySpec(bayNum, zone, cx, cz, hRad, dests))
            }
            terminals.add(
                BusTerminalSpec(
                    id = id,
                    englishName = englishName,
                    malayalamName = malayalamName,
                    town = town,
                    styleId = styleId,
                    roofType = roofType,
                    paletteId = paletteId,
                    widthM = widthM,
                    depthM = depthM,
                    orientationYawRad = orientationYawRad,
                    center = center,
                    mapPosition = mapPos,
                    plotPolygon = poly,
                    apronBounds = apron,
                    entryRoadId = entryRoadId,
                    exitRoadId = exitRoadId,
                    entryPoint = entryPoint,
                    entryHeadingRad = entryHeadingRad,
                    entryDirectionLabel = entryDirectionLabel,
                    exitPoint = exitPoint,
                    exitHeadingRad = exitHeadingRad,
                    exitDirectionLabel = exitDirectionLabel,
                    bays = bays
                )
            )
        }

        if (bb.remaining() >= 4) {
            val stopBayCount = bb.int.coerceIn(0, 4096)
            for (i in 0 until stopBayCount) {
                if (bb.remaining() < 24) break
                readString(bb)
                bb.float
                bb.int
                bb.float
                bb.float
                bb.float
                bb.float
            }
        }
        com.bharatbussim.game.model.RoadReservation.buildOrGet(roads, bellmouths, mergeGores, endCaps)

        return BakedRoadNetworkBundle(roads, bellmouths, mergeGores, endCaps, terminals)
    }

    // =========================================================================
    // 2. STATIC ROAD VBO + CORRIDOR BARRIERS + LANDMARKS + WATER SERIALIZATION
    // =========================================================================

    fun serializeStaticWorld(bundle: BakedStaticWorldBundle): ByteArray {
        val estBytes = 256 +
            bundle.roadFloats.size * 4 +
            bundle.landmarkFloatCount * 4 +
            bundle.waterSurfaceFloats.size * 4 +
            bundle.waterMistFloats.size * 4 +
            bundle.corridorBarriers.size * 44
        val w = FastBinWriter(estBytes)
        writeStaticWorldToSink(w, bundle)
        return w.toByteArray()
    }

    /**
     * Zero-heap-spike streaming serializer for `baked_static_world.bbsk`: writes directly to
     * `StartupBinaryCache.writeToCacheStream` using a 64 KB buffer (avoids multi-hundred-MB ByteArray OOM!).
     */
    fun writeStaticWorldToCache(
        context: Context?,
        fileName: String,
        version: Int,
        inputHash: ByteArray,
        bundle: BakedStaticWorldBundle
    ): Boolean {
        val estBytes = 256L +
            bundle.roadFloats.size.toLong() * 4L +
            bundle.landmarkFloatCount.toLong() * 4L +
            bundle.waterSurfaceFloats.size.toLong() * 4L +
            bundle.waterMistFloats.size.toLong() * 4L +
            bundle.corridorBarriers.size.toLong() * 44L
        return StartupBinaryCache.writeToCacheStream(
            context = context,
            fileName = fileName,
            version = version,
            inputHash = inputHash,
            estimatedPayloadBytes = estBytes
        ) { out ->
            val sink = StreamingBinWriter(out)
            writeStaticWorldToSink(sink, bundle)
            sink.flush()
        }
    }

    fun writeStaticWorldChunksToCache(
        context: Context?,
        fileName: String,
        version: Int,
        inputHash: ByteArray,
        bundle: BakedStaticWorldChunkedBundle
    ): Boolean {
        val estBytes = 256L +
            bundle.roadFloatCount.toLong() * 4L +
            bundle.landmarkFloatCount.toLong() * 4L +
            bundle.waterSurfaceFloats.size.toLong() * 4L +
            bundle.waterMistFloats.size.toLong() * 4L +
            bundle.corridorBarriers.size.toLong() * 44L
        return StartupBinaryCache.writeToCacheStream(
            context = context,
            fileName = fileName,
            version = version,
            inputHash = inputHash,
            estimatedPayloadBytes = estBytes
        ) { out ->
            val sink = StreamingBinWriter(out)
            writeStaticWorldChunksToSink(sink, bundle)
            sink.flush()
        }
    }

    private fun writeStaticWorldToSink(w: BinSink, bundle: BakedStaticWorldBundle) {
        writeStaticWorldChunksToSink(
            w,
            BakedStaticWorldChunkedBundle(
                roadCount = bundle.roadCount,
                roadChunks = if (bundle.roadFloats.isEmpty()) emptyList() else listOf(bundle.roadFloats),
                roadFloatCount = bundle.roadFloats.size,
                corridorBarriers = bundle.corridorBarriers,
                landmarkFloats = bundle.landmarkFloats,
                landmarkFloatCount = bundle.landmarkFloatCount,
                waterSurfaceFloats = bundle.waterSurfaceFloats,
                waterSurfaceVertexCount = bundle.waterSurfaceVertexCount,
                waterMistFloats = bundle.waterMistFloats,
                waterMistVertexCount = bundle.waterMistVertexCount
            )
        )
    }

    private fun writeStaticWorldChunksToSink(w: BinSink, bundle: BakedStaticWorldChunkedBundle) {
        w.writeInt(bundle.roadCount)

        // Road floats (bulk aligned, streamed chunk-by-chunk)
        w.writeInt(bundle.roadFloatCount)
        w.align4()
        var remaining = bundle.roadFloatCount
        for (i in 0 until bundle.roadChunks.size) {
            if (remaining <= 0) break
            val chunk = bundle.roadChunks[i]
            val n = minOf(chunk.size, remaining)
            if (n > 0) {
                w.writeFloatArrayBulk(chunk, n)
                remaining -= n
            }
        }

        // Landmark floats (bulk aligned; count may be 0 if landmarks not baked on headless JVM)
        w.writeInt(bundle.landmarkFloatCount)
        w.align4()
        w.writeFloatArrayBulk(bundle.landmarkFloats, bundle.landmarkFloatCount)

        // Water surface floats
        w.writeInt(bundle.waterSurfaceVertexCount)
        w.writeInt(bundle.waterSurfaceFloats.size)
        w.align4()
        w.writeFloatArrayBulk(bundle.waterSurfaceFloats, bundle.waterSurfaceFloats.size)

        // Water mist floats
        w.writeInt(bundle.waterMistVertexCount)
        w.writeInt(bundle.waterMistFloats.size)
        w.align4()
        w.writeFloatArrayBulk(bundle.waterMistFloats, bundle.waterMistFloats.size)

        // Corridor barriers (interned label table)
        val labelTable = StringInterner()
        val barrierLabels = IntArray(bundle.corridorBarriers.size)
        for (i in bundle.corridorBarriers.indices) {
            barrierLabels[i] = labelTable.intern(bundle.corridorBarriers[i].label)
        }
        labelTable.writeTo(w)
        w.writeInt(bundle.corridorBarriers.size)
        for (i in bundle.corridorBarriers.indices) {
            val b = bundle.corridorBarriers[i]
            w.writeFloat(b.x0)
            w.writeFloat(b.z0)
            w.writeFloat(b.x1)
            w.writeFloat(b.z1)
            w.writeFloat(b.halfThick)
            w.writeShort(barrierLabels[i])
            w.writeByte(b.material.ordinal)
        }
    }

    fun deserializeStaticWorldChunked(bb: ByteBuffer): BakedStaticWorldChunkedBundle {
        bb.order(ByteOrder.LITTLE_ENDIAN)
        val roadCount = bb.int

        val roadFloatCount = bb.int
        align4(bb)
        // Read road mesh into ~1 MB triangle-aligned chunks (exact multiple of 36 floats) to avoid >100 MB contiguous heap allocations
        val chunkFloats = 7_282 * 36
        val roadChunks = ArrayList<FloatArray>((roadFloatCount / chunkFloats) + 1)
        var rem = roadFloatCount
        while (rem > 0) {
            val n = minOf(rem, chunkFloats)
            roadChunks.add(FastAssetReader.readFloatArrayBulk(bb, n))
            rem -= n
        }

        val landmarkFloatCount = bb.int
        align4(bb)
        val landmarkFloats = FastAssetReader.readFloatArrayBulk(bb, landmarkFloatCount)

        val waterSurfVertCount = bb.int
        val waterSurfFloatCount = bb.int
        align4(bb)
        val waterSurfFloats = FastAssetReader.readFloatArrayBulk(bb, waterSurfFloatCount)

        val waterMistVertCount = bb.int
        val waterMistFloatCount = bb.int
        align4(bb)
        val waterMistFloats = FastAssetReader.readFloatArrayBulk(bb, waterMistFloatCount)

        val labels = readStringTable(bb)
        val materials = ImpactMaterial.values()
        val barrierCount = bb.int
        val barriers = ArrayList<RoadsideBarrierInput>(barrierCount)
        for (i in 0 until barrierCount) {
            val x0 = bb.float
            val z0 = bb.float
            val x1 = bb.float
            val z1 = bb.float
            val ht = bb.float
            val labelIdx = bb.short.toInt() and 0xFFFF
            val matOrd = bb.get().toInt() and 0xFF
            barriers.add(
                RoadsideBarrierInput(
                    x0 = x0,
                    z0 = z0,
                    x1 = x1,
                    z1 = z1,
                    halfThick = ht,
                    label = labels[labelIdx],
                    material = materials[matOrd.coerceIn(0, materials.lastIndex)]
                )
            )
        }
        return BakedStaticWorldChunkedBundle(
            roadCount = roadCount,
            roadChunks = roadChunks,
            roadFloatCount = roadFloatCount,
            corridorBarriers = barriers,
            landmarkFloats = landmarkFloats,
            landmarkFloatCount = landmarkFloatCount,
            waterSurfaceFloats = waterSurfFloats,
            waterSurfaceVertexCount = waterSurfVertCount,
            waterMistFloats = waterMistFloats,
            waterMistVertexCount = waterMistVertCount
        )
    }

    /**
     * Parses `baked_static_world.bbsk` WITHOUT copying the ~300 MB road vertex array onto the Java heap.
     * When [includeRoadBuffer] is true, returns a native `FloatBuffer` slice ready for direct GL VBO upload.
     */
    fun deserializeStaticWorldDirect(
        bb: ByteBuffer,
        includeRoadBuffer: Boolean
    ): BakedStaticWorldDirectView {
        bb.order(ByteOrder.LITTLE_ENDIAN)
        val roadCount = bb.int
        val roadFloatCount = bb.int
        align4(bb)
        val roadByteCount = roadFloatCount * 4
        val roadStart = bb.position()
        val roadFloatBuf = if (includeRoadBuffer && roadFloatCount > 0) {
            val savedLimit = bb.limit()
            bb.limit(roadStart + roadByteCount)
            val slice = bb.slice().order(ByteOrder.LITTLE_ENDIAN).asFloatBuffer()
            bb.limit(savedLimit)
            slice
        } else {
            null
        }
        bb.position(roadStart + roadByteCount)

        val landmarkFloatCount = bb.int
        align4(bb)
        val landmarkFloats = FastAssetReader.readFloatArrayBulk(bb, landmarkFloatCount)

        val waterSurfVertCount = bb.int
        val waterSurfFloatCount = bb.int
        align4(bb)
        val waterSurfFloats = FastAssetReader.readFloatArrayBulk(bb, waterSurfFloatCount)

        val waterMistVertCount = bb.int
        val waterMistFloatCount = bb.int
        align4(bb)
        val waterMistFloats = FastAssetReader.readFloatArrayBulk(bb, waterMistFloatCount)

        val labels = readStringTable(bb)
        val materials = ImpactMaterial.values()
        val barrierCount = bb.int
        val barriers = ArrayList<RoadsideBarrierInput>(barrierCount)
        for (i in 0 until barrierCount) {
            val x0 = bb.float
            val z0 = bb.float
            val x1 = bb.float
            val z1 = bb.float
            val ht = bb.float
            val labelIdx = bb.short.toInt() and 0xFFFF
            val matOrd = bb.get().toInt() and 0xFF
            barriers.add(
                RoadsideBarrierInput(
                    x0 = x0, z0 = z0, x1 = x1, z1 = z1,
                    halfThick = ht,
                    label = labels[labelIdx],
                    material = materials[matOrd.coerceIn(0, materials.lastIndex)]
                )
            )
        }
        return BakedStaticWorldDirectView(
            roadCount = roadCount,
            roadFloatBuf = roadFloatBuf,
            roadFloatCount = roadFloatCount,
            corridorBarriers = barriers,
            landmarkFloats = landmarkFloats,
            landmarkFloatCount = landmarkFloatCount,
            waterSurfaceFloats = waterSurfFloats,
            waterSurfaceVertexCount = waterSurfVertCount,
            waterMistFloats = waterMistFloats,
            waterMistVertexCount = waterMistVertCount
        )
    }

    fun deserializeStaticWorld(bb: ByteBuffer): BakedStaticWorldBundle {
        bb.order(ByteOrder.LITTLE_ENDIAN)
        val roadCount = bb.int

        val roadFloatCount = bb.int
        align4(bb)
        val roadFloats = FastAssetReader.readFloatArrayBulk(bb, roadFloatCount)

        val landmarkFloatCount = bb.int
        align4(bb)
        val landmarkFloats = FastAssetReader.readFloatArrayBulk(bb, landmarkFloatCount)

        val waterSurfVertCount = bb.int
        val waterSurfFloatCount = bb.int
        align4(bb)
        val waterSurfFloats = FastAssetReader.readFloatArrayBulk(bb, waterSurfFloatCount)

        val waterMistVertCount = bb.int
        val waterMistFloatCount = bb.int
        align4(bb)
        val waterMistFloats = FastAssetReader.readFloatArrayBulk(bb, waterMistFloatCount)

        val labels = readStringTable(bb)
        val materials = ImpactMaterial.values()
        val barrierCount = bb.int
        val barriers = ArrayList<RoadsideBarrierInput>(barrierCount)
        for (i in 0 until barrierCount) {
            val x0 = bb.float
            val z0 = bb.float
            val x1 = bb.float
            val z1 = bb.float
            val ht = bb.float
            val labelIdx = bb.short.toInt() and 0xFFFF
            val matOrd = bb.get().toInt() and 0xFF
            barriers.add(
                RoadsideBarrierInput(
                    x0 = x0,
                    z0 = z0,
                    x1 = x1,
                    z1 = z1,
                    halfThick = ht,
                    label = labels[labelIdx],
                    material = materials[matOrd.coerceIn(0, materials.lastIndex)]
                )
            )
        }
        return BakedStaticWorldBundle(
            roadCount = roadCount,
            roadFloats = roadFloats,
            corridorBarriers = barriers,
            landmarkFloats = landmarkFloats,
            landmarkFloatCount = landmarkFloatCount,
            waterSurfaceFloats = waterSurfFloats,
            waterSurfaceVertexCount = waterSurfVertCount,
            waterMistFloats = waterMistFloats,
            waterMistVertexCount = waterMistVertCount
        )
    }

    // =========================================================================
    // 3. WORLD SCENERY (ALL MODELS + INSTANCES + PRE-BUCKETED 100M CHUNKS + COLLIDERS)
    // =========================================================================

    fun serializeWorldScenery(
        assets: Map<String, SceneryModelAsset>,
        instances: List<SceneryInstance>,
        buildingObbs: List<ObbObstacleInput>,
        propAndTreeColliders: List<CircleObstacleInput>
    ): ByteArray {
        val w = FastBinWriter(16 * 1024 * 1024)
        writeWorldSceneryToSink(w, assets, instances, buildingObbs, propAndTreeColliders)
        return w.toByteArray()
    }

    /**
     * Zero-heap-spike streaming serializer for `baked_world_scenery.bbsk`: writes directly to
     * `StartupBinaryCache.writeToCacheStream` using a 64 KB buffer (avoids 64 MB + 32 MB ByteArray OOM!).
     */
    fun writeWorldSceneryToCache(
        context: Context?,
        fileName: String,
        version: Int,
        inputHash: ByteArray,
        assets: Map<String, SceneryModelAsset>,
        instances: List<SceneryInstance>,
        buildingObbs: List<ObbObstacleInput>,
        propAndTreeColliders: List<CircleObstacleInput>
    ): Boolean {
        val estBytes = 34L * 1024L * 1024L
        return StartupBinaryCache.writeToCacheStream(
            context = context,
            fileName = fileName,
            version = version,
            inputHash = inputHash,
            estimatedPayloadBytes = estBytes
        ) { out ->
            val sink = StreamingBinWriter(out)
            writeWorldSceneryToSink(sink, assets, instances, buildingObbs, propAndTreeColliders)
            sink.flush()
        }
    }

    private fun writeWorldSceneryToSink(
        w: BinSink,
        assets: Map<String, SceneryModelAsset>,
        instances: List<SceneryInstance>,
        buildingObbs: List<ObbObstacleInput>,
        propAndTreeColliders: List<CircleObstacleInput>
    ) {
        // String intern table for model IDs and collider labels
        val strTable = StringInterner()
        val assetList = assets.values.toList()
        val assetIdIdx = IntArray(assetList.size) { strTable.intern(assetList[it].id) }
        val instModelIdx = IntArray(instances.size) { strTable.intern(instances[it].modelId) }
        val obbLabelIdx = IntArray(buildingObbs.size) { strTable.intern(buildingObbs[it].label) }
        val circleLabelIdx = IntArray(propAndTreeColliders.size) { strTable.intern(propAndTreeColliders[it].label) }

        strTable.writeTo(w)

        // 3A. Models (bulk vertex/index arrays)
        w.writeInt(assetList.size)
        for (i in assetList.indices) {
            val a = assetList[i]
            w.writeInt(assetIdIdx[i])
            w.writeByte(a.atlasGroup.ordinal)
            w.writeFloat(a.halfX)
            w.writeFloat(a.halfZ)
            w.writeFloat(a.heightY)
            w.writeFloat(a.lod0MaxDist)
            w.writeFloat(a.lod1MaxDist)
            w.writeFloat(a.lod2MaxDist)
            w.writeFloat(a.maxDrawDist)
            writeLod(w, a.lod0)
            writeOptionalLod(w, a.lod1)
            writeOptionalLod(w, a.lod2)
            writeOptionalLod(w, a.billboard)
            writeOptionalLod(w, a.shadowProxy)
        }

        // 3B. Instances (tightly packed contiguous 54-byte records)
        w.writeInt(instances.size)
        for (i in instances.indices) {
            val inst = instances[i]
            w.writeShort(instModelIdx[i])
            w.writeFloat(inst.cx)
            w.writeFloat(inst.baseY)
            w.writeFloat(inst.cz)
            w.writeFloat(inst.yawRad)
            w.writeFloat(inst.scale)
            w.writeFloat(inst.tintR)
            w.writeFloat(inst.tintG)
            w.writeFloat(inst.tintB)
            w.writeFloat(inst.halfX)
            w.writeFloat(inst.halfZ)
            w.writeFloat(inst.leanX)
            w.writeFloat(inst.leanZ)
            w.writeFloat(inst.staticWidthScale)
        }

        // 3C. Pre-bucketed 100m chunk table (chunkKey -> instance indices)
        val chunkBuckets = HashMap<Long, ArrayList<Int>>(max(64, instances.size / 16))
        for (i in instances.indices) {
            val inst = instances[i]
            if (!assets.containsKey(inst.modelId)) continue
            val cx = floor(inst.cx * 0.01f).toInt()
            val cz = floor(inst.cz * 0.01f).toInt()
            val key = (cx.toLong() shl 32) or (cz.toLong() and 0xFFFFFFFFL)
            chunkBuckets.getOrPut(key) { ArrayList(24) }.add(i)
        }
        w.writeInt(chunkBuckets.size)
        for ((key, idxList) in chunkBuckets) {
            w.writeLong(key)
            w.writeInt(idxList.size)
            for (k in 0 until idxList.size) {
                w.writeInt(idxList[k])
            }
        }

        // 3D. Building OBB Colliders
        w.writeInt(buildingObbs.size)
        for (i in buildingObbs.indices) {
            val o = buildingObbs[i]
            w.writeFloat(o.cx)
            w.writeFloat(o.cz)
            w.writeFloat(o.cosYaw)
            w.writeFloat(o.sinYaw)
            w.writeFloat(o.halfX)
            w.writeFloat(o.halfZ)
            w.writeByte(o.material.ordinal)
            w.writeShort(obbLabelIdx[i])
        }

        // 3E. Prop & Tree Circle Colliders
        w.writeInt(propAndTreeColliders.size)
        for (i in propAndTreeColliders.indices) {
            val c = propAndTreeColliders[i]
            w.writeFloat(c.cx)
            w.writeFloat(c.cz)
            w.writeFloat(c.radius)
            w.writeByte(c.material.ordinal)
            w.writeShort(circleLabelIdx[i])
        }
    }

    fun deserializeWorldScenery(bb: ByteBuffer): BakedWorldSceneryBundle {
        bb.order(ByteOrder.LITTLE_ENDIAN)
        val strings = readStringTable(bb)
        val atlasGroups = SceneryAtlasGroup.values()
        val materials = ImpactMaterial.values()

        val assetCount = bb.int
        val assets = LinkedHashMap<String, SceneryModelAsset>(assetCount * 2)
        for (i in 0 until assetCount) {
            val id = strings[bb.int]
            val atlasGroup = atlasGroups[(bb.get().toInt() and 0xFF).coerceIn(0, atlasGroups.lastIndex)]
            val halfX = bb.float
            val halfZ = bb.float
            val heightY = bb.float
            val lod0MaxDist = bb.float
            val lod1MaxDist = bb.float
            val lod2MaxDist = bb.float
            val maxDrawDist = bb.float
            val lod0 = readLod(bb)
            val lod1 = readOptionalLod(bb)
            val lod2 = readOptionalLod(bb)
            val billboard = readOptionalLod(bb)
            val shadowProxy = readOptionalLod(bb)
            assets[id] = SceneryModelAsset(
                id = id,
                atlasGroup = atlasGroup,
                halfX = halfX,
                halfZ = halfZ,
                heightY = heightY,
                lod0 = lod0,
                lod1 = lod1,
                lod2 = lod2,
                billboard = billboard,
                shadowProxy = shadowProxy,
                lod0MaxDist = lod0MaxDist,
                lod1MaxDist = lod1MaxDist,
                lod2MaxDist = lod2MaxDist,
                maxDrawDist = maxDrawDist
            )
        }

        val instCount = bb.int
        val instances = ArrayList<SceneryInstance>(instCount)
        for (i in 0 until instCount) {
            val modelId = strings[bb.short.toInt() and 0xFFFF]
            instances.add(
                SceneryInstance(
                    modelId = modelId,
                    cx = bb.float,
                    baseY = bb.float,
                    cz = bb.float,
                    yawRad = bb.float,
                    scale = bb.float,
                    tintR = bb.float,
                    tintG = bb.float,
                    tintB = bb.float,
                    halfX = bb.float,
                    halfZ = bb.float,
                    leanX = bb.float,
                    leanZ = bb.float,
                    staticWidthScale = bb.float
                )
            )
        }

        val chunkCount = bb.int
        val chunkBuckets = HashMap<Long, ArrayList<SceneryInstance>>(chunkCount * 2)
        for (c in 0 until chunkCount) {
            val key = bb.long
            val cnt = bb.int
            val list = ArrayList<SceneryInstance>(cnt)
            for (k in 0 until cnt) {
                list.add(instances[bb.int])
            }
            chunkBuckets[key] = list
        }

        val obbCount = bb.int
        val buildingObbs = ArrayList<ObbObstacleInput>(obbCount)
        for (i in 0 until obbCount) {
            val cx = bb.float
            val cz = bb.float
            val cosYaw = bb.float
            val sinYaw = bb.float
            val halfX = bb.float
            val halfZ = bb.float
            val mat = materials[(bb.get().toInt() and 0xFF).coerceIn(0, materials.lastIndex)]
            val label = strings[bb.short.toInt() and 0xFFFF]
            buildingObbs.add(ObbObstacleInput(cx, cz, cosYaw, sinYaw, halfX, halfZ, mat, label))
        }

        val circleCount = bb.int
        val circles = ArrayList<CircleObstacleInput>(circleCount)
        for (i in 0 until circleCount) {
            val cx = bb.float
            val cz = bb.float
            val radius = bb.float
            val mat = materials[(bb.get().toInt() and 0xFF).coerceIn(0, materials.lastIndex)]
            val label = strings[bb.short.toInt() and 0xFFFF]
            circles.add(CircleObstacleInput(cx, cz, radius, mat, label))
        }

        return BakedWorldSceneryBundle(
            assets = assets,
            instances = instances,
            chunkBuckets = chunkBuckets,
            buildingObbs = buildingObbs,
            propAndTreeColliders = circles
        )
    }

    // =========================================================================
    // INTERNAL PRIMITIVE HELPERS
    // =========================================================================

    private fun writeRoadFrame(w: FastBinWriter, f: RoadFrame) {
        w.writeVec3(f.pos)
        w.writeVec3(f.tangent)
        w.writeVec3(f.right)
        w.writeFloat(f.cumulativeDist)
        w.writeFloat(f.halfWidthM)
        w.writeFloat(f.junctionClearanceM)
        var flags = 0
        if (f.leftEdgeCovered) flags = flags or 1
        if (f.rightEdgeCovered) flags = flags or 2
        if (f.centerCovered) flags = flags or 4
        w.writeByte(flags)
        w.writeFloat(f.medianHalfWidthM)
    }

    private fun readRoadFrame(bb: ByteBuffer): RoadFrame {
        val pos = readVec3(bb)
        val tan = readVec3(bb)
        val right = readVec3(bb)
        val cumDist = bb.float
        val halfW = bb.float
        val jClear = bb.float
        val flags = bb.get().toInt() and 0xFF
        val medHw = bb.float
        return RoadFrame(
            pos = pos,
            tangent = tan,
            right = right,
            cumulativeDist = cumDist,
            halfWidthM = halfW,
            junctionClearanceM = jClear,
            leftEdgeCovered = (flags and 1) != 0,
            rightEdgeCovered = (flags and 2) != 0,
            centerCovered = (flags and 4) != 0,
            medianHalfWidthM = medHw
        )
    }

    private fun writeLod(w: BinSink, lod: SceneryMeshLod) {
        w.writeInt(lod.vertexCount)
        w.writeInt(lod.indexCount)
        w.writeInt(lod.opaqueIndexCount)
        w.writeInt(lod.vertices.size)
        w.align4()
        w.writeFloatArrayBulk(lod.vertices, lod.vertices.size)
        w.writeShortArrayBulk(lod.indices, lod.indices.size)
    }

    private fun writeOptionalLod(w: BinSink, lod: SceneryMeshLod?) {
        if (lod == null) {
            w.writeByte(0)
        } else {
            w.writeByte(1)
            writeLod(w, lod)
        }
    }

    private fun readLod(bb: ByteBuffer): SceneryMeshLod {
        val vCount = bb.int
        val iCount = bb.int
        val opqCount = bb.int
        val floatCount = bb.int
        align4(bb)
        val verts = FastAssetReader.readFloatArrayBulk(bb, floatCount)
        val indices = FastAssetReader.readShortArrayBulk(bb, iCount)
        return SceneryMeshLod(
            vertices = verts,
            indices = indices,
            vertexCount = vCount,
            indexCount = iCount,
            opaqueIndexCount = opqCount
        )
    }

    private fun readOptionalLod(bb: ByteBuffer): SceneryMeshLod? {
        return if (bb.get().toInt() == 0) null else readLod(bb)
    }

    private fun readVec3(bb: ByteBuffer): Vec3 = Vec3(bb.float, bb.float, bb.float)

    private fun readString(bb: ByteBuffer): String {
        val len = bb.short.toInt() and 0xFFFF
        if (len == 0) return ""
        val bytes = ByteArray(len)
        bb.get(bytes)
        return String(bytes, Charsets.UTF_8)
    }

    private fun readStringTable(bb: ByteBuffer): Array<String> {
        val count = bb.int
        return Array(count) { readString(bb) }
    }

    private fun align4(bb: ByteBuffer) {
        val rem = bb.position() and 3
        if (rem != 0) bb.position(bb.position() + (4 - rem))
    }

    private class StringInterner {
        private val map = HashMap<String, Int>(512)
        private val list = ArrayList<String>(512)

        fun intern(s: String): Int {
            map[s]?.let { return it }
            val idx = list.size
            list.add(s)
            map[s] = idx
            return idx
        }

        fun writeTo(w: BinSink) {
            w.writeInt(list.size)
            for (s in list) w.writeString(s)
        }
    }

    internal interface BinSink {
        fun align4()
        fun writeByte(v: Int)
        fun writeShort(v: Int)
        fun writeInt(v: Int)
        fun writeLong(v: Long)
        fun writeFloat(v: Float)
        fun writeVec3(v: Vec3)
        fun writeString(s: String)
        fun writeFloatArrayBulk(src: FloatArray, count: Int)
        fun writeShortArrayBulk(src: ShortArray, count: Int)
    }

    /**
     * Fixed-64 KB streaming little-endian binary writer that flushes directly to an [java.io.OutputStream]
     * with ZERO giant heap ByteArray growth/reallocation.
     */
    private class StreamingBinWriter(private val out: java.io.OutputStream) : BinSink {
        private val buf = ByteArray(65536)
        private var pos = 0
        private var totalWritten = 0L

        private fun ensure(extra: Int) {
            if (pos + extra > buf.size) flush()
        }

        fun flush() {
            if (pos > 0) {
                out.write(buf, 0, pos)
                pos = 0
            }
        }

        override fun align4() {
            val rem = (totalWritten and 3L).toInt()
            if (rem != 0) {
                val pad = 4 - rem
                ensure(pad)
                for (i in 0 until pad) buf[pos++] = 0
                totalWritten += pad
            }
        }

        override fun writeByte(v: Int) {
            ensure(1)
            buf[pos++] = v.toByte()
            totalWritten += 1
        }

        override fun writeShort(v: Int) {
            ensure(2)
            buf[pos++] = (v and 0xFF).toByte()
            buf[pos++] = ((v ushr 8) and 0xFF).toByte()
            totalWritten += 2
        }

        override fun writeInt(v: Int) {
            ensure(4)
            buf[pos++] = (v and 0xFF).toByte()
            buf[pos++] = ((v ushr 8) and 0xFF).toByte()
            buf[pos++] = ((v ushr 16) and 0xFF).toByte()
            buf[pos++] = ((v ushr 24) and 0xFF).toByte()
            totalWritten += 4
        }

        override fun writeLong(v: Long) {
            ensure(8)
            buf[pos++] = (v and 0xFFL).toByte()
            buf[pos++] = ((v ushr 8) and 0xFFL).toByte()
            buf[pos++] = ((v ushr 16) and 0xFFL).toByte()
            buf[pos++] = ((v ushr 24) and 0xFFL).toByte()
            buf[pos++] = ((v ushr 32) and 0xFFL).toByte()
            buf[pos++] = ((v ushr 40) and 0xFFL).toByte()
            buf[pos++] = ((v ushr 48) and 0xFFL).toByte()
            buf[pos++] = ((v ushr 56) and 0xFFL).toByte()
            totalWritten += 8
        }

        override fun writeFloat(v: Float) = writeInt(java.lang.Float.floatToRawIntBits(v))

        override fun writeVec3(v: Vec3) {
            writeFloat(v.x); writeFloat(v.y); writeFloat(v.z)
        }

        override fun writeString(s: String) {
            val bytes = s.toByteArray(Charsets.UTF_8)
            require(bytes.size <= 65535) { "String too long: ${bytes.size}" }
            writeShort(bytes.size)
            var off = 0
            var rem = bytes.size
            while (rem > 0) {
                if (pos == buf.size) flush()
                val n = minOf(rem, buf.size - pos)
                System.arraycopy(bytes, off, buf, pos, n)
                pos += n
                off += n
                rem -= n
                totalWritten += n
            }
        }

        override fun writeFloatArrayBulk(src: FloatArray, count: Int) {
            if (count <= 0) return
            var idx = 0
            while (idx < count) {
                val maxFloats = (buf.size - pos) ushr 2
                if (maxFloats <= 0) {
                    flush()
                    continue
                }
                val n = minOf(count - idx, maxFloats)
                val byteLen = n shl 2
                ByteBuffer.wrap(buf, pos, byteLen).order(ByteOrder.LITTLE_ENDIAN).asFloatBuffer().put(src, idx, n)
                pos += byteLen
                totalWritten += byteLen
                idx += n
            }
        }

        override fun writeShortArrayBulk(src: ShortArray, count: Int) {
            if (count <= 0) return
            var idx = 0
            while (idx < count) {
                val maxShorts = (buf.size - pos) ushr 1
                if (maxShorts <= 0) {
                    flush()
                    continue
                }
                val n = minOf(count - idx, maxShorts)
                val byteLen = n shl 1
                ByteBuffer.wrap(buf, pos, byteLen).order(ByteOrder.LITTLE_ENDIAN).asShortBuffer().put(src, idx, n)
                pos += byteLen
                totalWritten += byteLen
                idx += n
            }
        }
    }

    /**
     * Growable little-endian binary writer with bulk FloatArray/ShortArray transfers.
     */
    internal class FastBinWriter(initialCap: Int) : BinSink {
        private var buf = ByteArray(max(1024, initialCap))
        var size: Int = 0
            private set

        private fun ensure(extra: Int) {
            val need = size + extra
            if (need <= buf.size) return
            var nextCap = buf.size
            while (nextCap < need) {
                nextCap = if (nextCap > Int.MAX_VALUE / 2) need else nextCap * 2
            }
            buf = buf.copyOf(nextCap)
        }

        override fun align4() {
            val rem = size and 3
            if (rem != 0) {
                val pad = 4 - rem
                ensure(pad)
                for (i in 0 until pad) buf[size++] = 0
            }
        }

        override fun writeByte(v: Int) {
            ensure(1)
            buf[size++] = v.toByte()
        }

        override fun writeShort(v: Int) {
            ensure(2)
            buf[size++] = (v and 0xFF).toByte()
            buf[size++] = ((v ushr 8) and 0xFF).toByte()
        }

        override fun writeInt(v: Int) {
            ensure(4)
            buf[size++] = (v and 0xFF).toByte()
            buf[size++] = ((v ushr 8) and 0xFF).toByte()
            buf[size++] = ((v ushr 16) and 0xFF).toByte()
            buf[size++] = ((v ushr 24) and 0xFF).toByte()
        }

        override fun writeLong(v: Long) {
            ensure(8)
            buf[size++] = (v and 0xFFL).toByte()
            buf[size++] = ((v ushr 8) and 0xFFL).toByte()
            buf[size++] = ((v ushr 16) and 0xFFL).toByte()
            buf[size++] = ((v ushr 24) and 0xFFL).toByte()
            buf[size++] = ((v ushr 32) and 0xFFL).toByte()
            buf[size++] = ((v ushr 40) and 0xFFL).toByte()
            buf[size++] = ((v ushr 48) and 0xFFL).toByte()
            buf[size++] = ((v ushr 56) and 0xFFL).toByte()
        }

        override fun writeFloat(v: Float) = writeInt(java.lang.Float.floatToRawIntBits(v))

        override fun writeVec3(v: Vec3) {
            writeFloat(v.x); writeFloat(v.y); writeFloat(v.z)
        }

        override fun writeString(s: String) {
            val bytes = s.toByteArray(Charsets.UTF_8)
            require(bytes.size <= 65535) { "String too long: ${bytes.size}" }
            writeShort(bytes.size)
            ensure(bytes.size)
            System.arraycopy(bytes, 0, buf, size, bytes.size)
            size += bytes.size
        }

        override fun writeFloatArrayBulk(src: FloatArray, count: Int) {
            if (count <= 0) return
            val byteLen = count * 4
            ensure(byteLen)
            ByteBuffer.wrap(buf, size, byteLen).order(ByteOrder.LITTLE_ENDIAN).asFloatBuffer().put(src, 0, count)
            size += byteLen
        }

        override fun writeShortArrayBulk(src: ShortArray, count: Int) {
            if (count <= 0) return
            val byteLen = count * 2
            ensure(byteLen)
            ByteBuffer.wrap(buf, size, byteLen).order(ByteOrder.LITTLE_ENDIAN).asShortBuffer().put(src, 0, count)
            size += byteLen
        }

        fun toByteArray(): ByteArray = buf.copyOf(size)
    }
}
