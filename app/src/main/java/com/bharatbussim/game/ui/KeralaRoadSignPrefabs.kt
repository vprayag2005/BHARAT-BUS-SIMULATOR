package com.bharatbussim.game.ui

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Path as AndroidPath
import android.graphics.RectF
import android.graphics.Typeface
import androidx.compose.ui.graphics.Color
import com.bharatbussim.game.model.BusTerminalRegistry
import com.bharatbussim.game.model.RoadFrame
import com.bharatbussim.game.model.ThrissurOsmRoad
import com.bharatbussim.game.model.ThrissurRoadRepository
import com.bharatbussim.game.model.Vec3
import com.bharatbussim.game.ui.theme.PremiumFonts
import kotlin.math.abs
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min

/**
 * Reusable 3-type Kerala PWD / NHAI road sign prefab system.
 *
 * Every sign matches one of the three reference sign designs:
 *  - Type 1: Stacked green junction direction board with white frame, white horizontal dividers,
 *    white Malayalam (top), white Title-Case English (bottom), white arrow, and plain km number.
 *  - Type 2: Overhead NH 544 / NH 66 highway gantry spanning the carriageway on two steel pillars
 *    with corner gusset brackets, "NATIONAL HIGHWAY - 544/66" top header, vertical white panel
 *    dividers, white up-arrow, white Malayalam & English text, and distance with "KM".
 *  - Type 3: Single green landmark/place name board with crisp white outer border, centered white
 *    Malayalam (top) & English (bottom) with automatic 2-line wrapping on long names, mounted on
 *    a single central cylindrical pole with alternating black-and-white horizontal stripes.
 *
 * All signs are strictly single-sided (`isDoubleSided = false`), facing approaching traffic only,
 * backed by a plain grey galvanized steel metal plate, and placed cleanly outside all driving lanes.
 */

internal enum class SignArrowDir {
    LEFT,
    RIGHT,
    STRAIGHT
}

internal sealed class RoadSignAnchor {
    /** Place along `roadId` at normalized frame fraction `0f..1f`. */
    data class ByFraction(val roadId: String, val fraction: Float) : RoadSignAnchor()

    /** Snap to the nearest frame on `roadId` to world point `(targetX, targetZ)`. */
    data class NearestTo(val roadId: String, val targetX: Float, val targetZ: Float) : RoadSignAnchor()
}

internal data class Type1Row(
    val malName: String,
    val engName: String,
    val arrow: SignArrowDir,
    val distKm: String // Plain km number, e.g. "14", "5.6", "7.5" (no "KM" suffix)
)

internal data class Type1JunctionSignConfig(
    val id: String,
    val anchor: RoadSignAnchor,
    val travelDir: Int, // +1 = faces start->end traffic; -1 = faces end->start traffic
    val rows: List<Type1Row>,
    val bypassZoneTreeExclusion: Boolean = false
)

internal data class Type2Panel(
    val malName: String,
    val engName: String,
    val distKmLabel: String // Includes "KM", e.g. "27 KM", "1 KM"
)

internal data class Type2HighwayGantryConfig(
    val id: String,
    val anchor: RoadSignAnchor,
    val travelDir: Int, // Separate single-sided gantry per travel direction (+1 or -1)
    val highwayHeader: String, // "NATIONAL HIGHWAY - 544" or "NATIONAL HIGHWAY - 66"
    val panels: List<Type2Panel>,
    val bypassZoneTreeExclusion: Boolean = false
)

internal data class Type3LandmarkSignConfig(
    val id: String,
    val anchor: RoadSignAnchor,
    val travelDir: Int, // +1 or -1 (single-sided facing approaching traffic on left verge)
    val malName: String,
    val engName: String,
    val bypassZoneTreeExclusion: Boolean = false
)

internal class CachedKeralaSignItem(
    val id: String,
    val midX: Float,
    val midZ: Float,
    val postCoords: List<Triple<Float, Float, Float>>, // (x, z, colliderRadius)
    val faces: List<QuadFace3D>
)

internal object KeralaRoadSignPrefabs {

    // Authentic Kerala PWD / NHAI sign green (#007B55) and plain grey galvanized metal backplate
    private const val SIGN_GREEN_INT = 0xFF007B55.toInt()
    private val SignGreenColor = Color(0xFF007B55)
    private val MetalBackFace = Color(0xFF919AA5)
    private val MetalBackEdge = Color(0xFF64707E)
    private val MetalPoleLight = Color(0xFFA2ABB5)
    private val MetalPoleDark = Color(0xFF6B7480)
    private val ConcretePlinthColor = Color(0xFFB2B9C2)
    private val StripeBlack = Color(0xFF171B21)
    private val StripeWhite = Color(0xFFF6F8FA)

    @Volatile
    private var cachedRoadsRef: List<ThrissurOsmRoad>? = null

    @Volatile
    private var cachedItems: List<CachedKeralaSignItem>? = null

    fun getOrBuildAllSigns(roads: List<ThrissurOsmRoad>): List<CachedKeralaSignItem> {
        val existing = cachedItems
        if (existing != null && cachedRoadsRef === roads) return existing

        val roadMap = HashMap<String, ThrissurOsmRoad>(roads.size * 2)
        for (r in roads) roadMap[r.id] = r
        val reservation = com.bharatbussim.game.model.RoadReservation.buildOrGet(roads)

        val built = ArrayList<CachedKeralaSignItem>(140)

        // 1. Build Type 2 Highway Gantries first (NH 544 & NH 66 only) so roadside signs keep clear of pillars
        for (cfg in KeralaRoadSignCatalog.type2HighwayGantries) {
            buildType2HighwayGantryPrefab(cfg, roadMap, roads, reservation, built)?.let { built.add(it) }
        }
        for (cfg in terminalDirectionSigns(roadMap)) {
            buildType1JunctionSignPrefab(cfg, roadMap, roads, reservation, built)?.let { built.add(it) }
        }
        // 2. Build Type 1 Junction Boards (all 2-way, 3-way, 4-way, and roundabout junctions)
        for (cfg in KeralaRoadSignCatalog.type1JunctionSigns) {
            buildType1JunctionSignPrefab(cfg, roadMap, roads, reservation, built)?.let { built.add(it) }
        }
        // 3. Build Type 3 Landmark / Bridge / Place Name Boards (black-and-white striped pole)
        for (cfg in KeralaRoadSignCatalog.type3LandmarkSigns) {
            buildType3LandmarkSignPrefab(cfg, roadMap, roads, reservation, built)?.let { built.add(it) }
        }

        cachedRoadsRef = roads
        cachedItems = built
        return built
    }

    private fun terminalDirectionSigns(roads: Map<String, ThrissurOsmRoad>): List<Type1JunctionSignConfig> {
        val junctions = ThrissurRoadRepository.getJunctionBellmouths().filter { it.isBranchStart }
            .associateBy { it.branchRoadId }
        return BusTerminalRegistry.allTerminals().mapNotNull { stand ->
            val entry = roads[stand.entryRoadId] ?: return@mapNotNull null
            val gateFrame = entry.frames.minByOrNull { (it.pos - stand.entryPoint).lengthXZ() }
                ?: return@mapNotNull null
            val mouth = junctions[entry.id]?.takeIf {
                gateFrame.cumulativeDist - it.bTip.cumulativeDist <= 67f
            }
            val main = mouth?.let { roads[it.trunkRoadId] }
            val road = main ?: entry
            if (road.frames.size < 5) return@mapNotNull null
            val center = mouth?.tCenter?.takeIf { main != null } ?: gateFrame
            val direction = if (main == null || (stand.entryPoint - center.pos).dotXZ(center.right) < 0f) 1 else -1
            val target = center.cumulativeDist - direction * 40f
            val frame = road.frames.minByOrNull { abs(it.cumulativeDist - target) } ?: return@mapNotNull null
            Type1JunctionSignConfig(
                id = "terminal_entry_${stand.id}",
                anchor = RoadSignAnchor.NearestTo(road.id, frame.pos.x, frame.pos.z),
                travelDir = direction,
                rows = listOf(Type1Row(
                    "", stand.englishName,
                    if (main == null) SignArrowDir.STRAIGHT else SignArrowDir.LEFT, "0.04"
                )),
                bypassZoneTreeExclusion = true
            )
        }
    }

    fun collectNearCamera(
        camEye: Vec3,
        roads: List<ThrissurOsmRoad>,
        outFaces: MutableList<QuadFace3D>
    ) {
        if (roads.isEmpty()) return
        val items = getOrBuildAllSigns(roads)
        val maxDistSq = 210f * 210f
        val eyeX = camEye.x
        val eyeZ = camEye.z
        for (i in 0 until items.size) {
            val item = items[i]
            val dx = eyeX - item.midX
            val dz = eyeZ - item.midZ
            if (dx * dx + dz * dz <= maxDistSq) {
                outFaces.addAll(item.faces)
            }
        }
    }

    // =========================================================================
    // SHARED ANCHOR, DIRECTION & ROAD-CLEARANCE RESOLUTION
    // =========================================================================

    private fun resolveAnchorIndex(anchor: RoadSignAnchor, road: ThrissurOsmRoad): Int {
        val frames = road.frames
        if (frames.size < 4) return -1
        return when (anchor) {
            is RoadSignAnchor.ByFraction -> {
                (anchor.fraction * (frames.size - 1)).toInt().coerceIn(2, frames.size - 3)
            }
            is RoadSignAnchor.NearestTo -> {
                var bestIdx = 2
                var bestD2 = Float.MAX_VALUE
                for (i in 2 until frames.size - 2) {
                    val f = frames[i]
                    val dx = f.pos.x - anchor.targetX
                    val dz = f.pos.z - anchor.targetZ
                    val d2 = dx * dx + dz * dz
                    if (d2 < bestD2) {
                        bestD2 = d2
                        bestIdx = i
                    }
                }
                bestIdx
            }
        }
    }

    /**
     * Returns `(dirFwd, dirRight)` for approaching traffic traveling in `travelDir` (+1 or -1).
     * In Thrissur left-handed coordinates (+X East, +Y Up, +Z North):
     *   - Driver's RIGHT is `dirRight = Vec3(dirFwd.z, 0f, -dirFwd.x)`
     *   - Driver's LEFT verge (India left-hand driving) is `-dirRight`.
     */
    private fun trafficBasis(frame: RoadFrame, travelDir: Int): Pair<Vec3, Vec3> {
        val dirFwd = if (travelDir >= 0) frame.tangent else Vec3(-frame.tangent.x, 0f, -frame.tangent.z)
        val dirRight = if (travelDir >= 0) frame.right else Vec3(-frame.right.x, 0f, -frame.right.z)
        return Pair(dirFwd, dirRight)
    }

    private fun isPointClearForSign(
        px: Float,
        pz: Float,
        roads: List<ThrissurOsmRoad>,
        reservation: com.bharatbussim.game.model.RoadReservation,
        roadMarginM: Float,
        bypassZoneTreeExclusion: Boolean,
        platformMarginM: Float = 0.45f,
        checkJunction: Boolean = true
    ): Boolean {
        // Priority #1 (Road Design Rules): NEVER allow any pole, pillar, or board over any driving lane or tiled platform!
        if (!isPointClearOfAllRoads(px, pz, roads, roadMarginM)) return false
        if (reservation.signedDistance(px, pz, com.bharatbussim.game.model.ReservationZone.CARRIAGEWAY) < kotlin.math.max(roadMarginM, 0.55f)) return false
        if (reservation.signedDistance(px, pz, com.bharatbussim.game.model.ReservationZone.PLATFORM) < platformMarginM) return false
        if (checkJunction && reservation.signedDistance(px, pz, com.bharatbussim.game.model.ReservationZone.JUNCTION) < 0.0f) return false
        if (!ThrissurFuelStationSystem.isPointClearOfFuelStations(px, pz, extraMargin = 4.2f)) return false
        if (!bypassZoneTreeExclusion) {
            if (!isPointClearOfLandmarkBuildings(px, pz)) return false
        }
        return true
    }

    /**
     * Emits a solid plain grey galvanized metal backing plate behind the sign (`0 .. backDepth`
     * along `+dirFwd`) and a strictly single-sided textured front quad slightly in front (`-0.018f`
     * along `+dirFwd`) facing approaching traffic (`v0 = bottom-left`, `v1 = bottom-right`,
     * `v2 = top-right`, `v3 = top-left`, so normal `= (v1 - v0) × (v3 - v0) = +dirFwd`).
     */
    private fun addSingleSidedSignBoard(
        out: MutableList<QuadFace3D>,
        leftX: Float,
        leftZ: Float,
        rightX: Float,
        rightZ: Float,
        yBot: Float,
        yTop: Float,
        dirFwd: Vec3,
        backDepth: Float,
        signSpec: SignboardQuadSpec
    ) {
        val fx = dirFwd.x
        val fz = dirFwd.z

        // Solid plain grey galvanized metal cabinet behind the front graphic face
        val p0x = leftX + fx * 0.005f; val p0z = leftZ + fz * 0.005f
        val p1x = rightX + fx * 0.005f; val p1z = rightZ + fz * 0.005f
        val b0x = leftX + fx * backDepth; val b0z = leftZ + fz * backDepth
        val b1x = rightX + fx * backDepth; val b1z = rightZ + fz * backDepth

        // Back plate (plain grey galvanized metal visible when viewed from behind)
        out.add(QuadFace3D(Vec3(b1x, yBot, b1z), Vec3(b0x, yBot, b0z), Vec3(b0x, yTop, b0z), Vec3(b1x, yTop, b1z), MetalBackFace, null, 0f))
        // Front backing seal (prevents light leak around edges)
        out.add(QuadFace3D(Vec3(p0x, yBot, p0z), Vec3(p1x, yBot, p1z), Vec3(p1x, yTop, p1z), Vec3(p0x, yTop, p0z), MetalBackEdge, null, 0f))
        // Top, bottom, left, right thin galvanized metal edges
        out.add(QuadFace3D(Vec3(p0x, yTop, p0z), Vec3(p1x, yTop, p1z), Vec3(b1x, yTop, b1z), Vec3(b0x, yTop, b0z), MetalBackEdge, null, 0f))
        out.add(QuadFace3D(Vec3(b0x, yBot, b0z), Vec3(b1x, yBot, b1z), Vec3(p1x, yBot, p1z), Vec3(p0x, yBot, p0z), MetalBackEdge, null, 0f))
        out.add(QuadFace3D(Vec3(b0x, yBot, b0z), Vec3(p0x, yBot, p0z), Vec3(p0x, yTop, p0z), Vec3(b0x, yTop, b0z), MetalBackEdge, null, 0f))
        out.add(QuadFace3D(Vec3(p1x, yBot, p1z), Vec3(b1x, yBot, b1z), Vec3(b1x, yTop, b1z), Vec3(p1x, yTop, p1z), MetalBackEdge, null, 0f))

        // Single-sided textured front face offset cleanly in front of cabinet toward approaching traffic
        val qx = -fx * 0.018f
        val qz = -fz * 0.018f
        out.add(
            QuadFace3D(
                v0 = Vec3(leftX + qx, yBot, leftZ + qz),
                v1 = Vec3(rightX + qx, yBot, rightZ + qz),
                v2 = Vec3(rightX + qx, yTop, rightZ + qz),
                v3 = Vec3(leftX + qx, yTop, leftZ + qz),
                baseColor = SignGreenColor,
                biasDist = -2.20f,
                signboard = signSpec
            )
        )
    }

    // =========================================================================
    // PREFAB 1: TYPE 1 — JUNCTION DIRECTION BOARD (Reference Image 1)
    // =========================================================================

    private fun buildType1JunctionSignPrefab(
        cfg: Type1JunctionSignConfig,
        roadMap: Map<String, ThrissurOsmRoad>,
        roads: List<ThrissurOsmRoad>,
        reservation: com.bharatbussim.game.model.RoadReservation,
        existing: List<CachedKeralaSignItem>
    ): CachedKeralaSignItem? {
        val road = roadMap[
            when (val a = cfg.anchor) {
                is RoadSignAnchor.ByFraction -> a.roadId
                is RoadSignAnchor.NearestTo -> a.roadId
            }
        ] ?: return null
        val frames = road.frames
        val baseIdx = resolveAnchorIndex(cfg.anchor, road)
        if (baseIdx < 0) return null

        val boardW = 3.85f
        val rowCount = cfg.rows.size.coerceIn(1, 4)
        val boardH = when (rowCount) {
            1 -> 1.25f
            2 -> 2.15f
            3 -> 3.05f
            else -> 3.92f
        }

        // Search small longitudinal & lateral adjustments to guarantee road-clear & platform-clear left-verge placement
        var chosenFrame: RoadFrame? = null
        var leftVec = Vec3(0f, 0f, 0f)
        var rightVec = Vec3(0f, 0f, 0f)
        var dirFwd = Vec3(0f, 0f, 1f)

        outer@ for (extraShift in floatArrayOf(0f, 0.9f, 1.9f, 3.0f, 4.4f, 6.0f)) {
            for (delta in intArrayOf(0, -1, 1, -2, 2, -3, 3, -5, 5, -7, 7)) {
                val idx = (baseIdx + delta).coerceIn(2, frames.size - 3)
                val f = frames[idx]
                val (fwd, right) = trafficBasis(f, cfg.travelDir)
                // Left side of approaching traffic = -right
                val leftSideSign = if (cfg.travelDir > 0) -1f else +1f
                val svcLeft = KeralaMedianAndServiceBuilder.serviceRoadSideExtentM(road, f, leftSideSign)
                val isUrbanHere = KeralaRoadMeshBuilder.isUrbanTownRoad(road.id, road.roadType, f.pos.x, f.pos.z)
                val baseVerge = if (isUrbanHere) {
                    com.bharatbussim.game.model.RoadReservation.URBAN_PLATFORM_TOTAL_WIDTH_M + 0.65f
                } else {
                    2.65f
                }
                val innerDist = f.halfWidthM + (if (svcLeft > 0.25f) svcLeft + 1.55f else baseVerge) + extraShift
                val outerDist = innerDist + boardW
                val lv = Vec3(f.pos.x - right.x * outerDist, f.pos.y, f.pos.z - right.z * outerDist)
                val rv = Vec3(f.pos.x - right.x * innerDist, f.pos.y, f.pos.z - right.z * innerDist)
                val mx = (lv.x + rv.x) * 0.5f
                val mz = (lv.z + rv.z) * 0.5f

                // Pole footprint check (poles at 0.22 and 0.78 along width, slightly behind cabinet)
                val p1x = lv.x + (rv.x - lv.x) * 0.22f + fwd.x * 0.135f
                val p1z = lv.z + (rv.z - lv.z) * 0.22f + fwd.z * 0.135f
                val p2x = lv.x + (rv.x - lv.x) * 0.78f + fwd.x * 0.135f
                val p2z = lv.z + (rv.z - lv.z) * 0.78f + fwd.z * 0.135f

                if (isPointClearForSign(rv.x, rv.z, roads, reservation, 2.05f, cfg.bypassZoneTreeExclusion, platformMarginM = 0.40f) &&
                    isPointClearForSign(lv.x, lv.z, roads, reservation, 2.05f, cfg.bypassZoneTreeExclusion, platformMarginM = 0.40f) &&
                    isPointClearForSign(p1x, p1z, roads, reservation, 2.25f, cfg.bypassZoneTreeExclusion, platformMarginM = 0.55f) &&
                    isPointClearForSign(p2x, p2z, roads, reservation, 2.25f, cfg.bypassZoneTreeExclusion, platformMarginM = 0.55f) &&
                    existing.none { hypot(mx - it.midX, mz - it.midZ) < 12.0f }
                ) {
                    chosenFrame = f
                    leftVec = lv
                    rightVec = rv
                    dirFwd = fwd
                    break@outer
                }
            }
        }
        val frame = chosenFrame ?: return null

        val roadY = frame.pos.y.coerceAtLeast(0.05f)
        val groundY = min(0.02f, roadY - 0.12f)
        val yBot = roadY + 2.35f
        val yTop = yBot + boardH

        val faces = ArrayList<QuadFace3D>(56)
        val posts = ArrayList<Triple<Float, Float, Float>>(2)

        // Twin cylindrical galvanized steel poles grounded cleanly behind the board
        val dx = rightVec.x - leftVec.x
        val dz = rightVec.z - leftVec.z
        val poleBackOff = 0.135f
        for (t in floatArrayOf(0.22f, 0.78f)) {
            val px = leftVec.x + dx * t + dirFwd.x * poleBackOff
            val pz = leftVec.z + dz * t + dirFwd.z * poleBackOff
            // Grounded concrete footing plinth
            addCylinderFrustumFaces(faces, px, pz, groundY, roadY + 0.26f, 0.16f, 0.14f, ConcretePlinthColor, sides = 8)
            // Galvanized steel cylindrical pole extending behind cabinet up near top
            addCylinderFrustumFaces(faces, px, pz, roadY + 0.26f, yTop - 0.15f, 0.082f, 0.078f, MetalPoleLight, sides = 8)
            posts.add(Triple(px, pz, 0.24f))
        }

        // Rear horizontal galvanized steel mounting rails joining both poles behind the cabinet
        for (railY in floatArrayOf(yBot + 0.32f, yTop - 0.34f)) {
            addOrientedBeamFaces(
                faces,
                leftVec.x + dx * 0.12f + dirFwd.x * 0.105f,
                leftVec.z + dz * 0.12f + dirFwd.z * 0.105f,
                leftVec.x + dx * 0.88f + dirFwd.x * 0.105f,
                leftVec.z + dz * 0.88f + dirFwd.z * 0.105f,
                railY - 0.045f,
                railY + 0.045f,
                0.032f,
                MetalPoleDark,
                MetalPoleDark
            )
        }

        val signSpec = createType1SignSpec(cfg)
        addSingleSidedSignBoard(
            out = faces,
            leftX = leftVec.x,
            leftZ = leftVec.z,
            rightX = rightVec.x,
            rightZ = rightVec.z,
            yBot = yBot,
            yTop = yTop,
            dirFwd = dirFwd,
            backDepth = 0.075f,
            signSpec = signSpec
        )

        val midX = (leftVec.x + rightVec.x) * 0.5f
        val midZ = (leftVec.z + rightVec.z) * 0.5f
        return CachedKeralaSignItem(cfg.id, midX, midZ, posts, faces)
    }

    private fun createType1SignSpec(cfg: Type1JunctionSignConfig): SignboardQuadSpec {
        val rows = cfg.rows
        val bmpW = 640
        val borderPad = 14
        val rowH = 166
        val dividerGap = 12
        val bmpH = borderPad * 2 + rows.size * rowH + (rows.size - 1).coerceAtLeast(0) * dividerGap
        return SignboardQuadSpec(
            cacheKey = "KERALA_T1_${cfg.id}_V1",
            bmpWidth = bmpW,
            bmpHeight = bmpH,
            isDoubleSided = false,
            backplateColor = MetalBackFace,
            backplateBorderColor = MetalBackEdge
        ) {
            bakeType1JunctionBitmap(bmpW, bmpH, borderPad, rowH, dividerGap, rows)
        }
    }

    private fun bakeType1JunctionBitmap(
        bmpW: Int,
        bmpH: Int,
        borderPad: Int,
        rowH: Int,
        dividerGap: Int,
        rows: List<Type1Row>
    ): Bitmap {
        val bmp = Bitmap.createBitmap(bmpW, bmpH, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bmp)
        val w = bmpW.toFloat()
        val h = bmpH.toFloat()

        // Crisp white outer board plate with subtle aluminum outer rim (Reference Image 1)
        canvas.drawColor(0xFFFFFFFF.toInt())
        val outerRim = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = 0xFFCBD5E1.toInt()
            style = Paint.Style.STROKE
            strokeWidth = 4f
        }
        canvas.drawRoundRect(RectF(2f, 2f, w - 2f, h - 2f), 16f, 16f, outerRim)

        val cellFill = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = SIGN_GREEN_INT
            style = Paint.Style.FILL
        }
        val arrowPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = android.graphics.Color.WHITE
            style = Paint.Style.FILL
        }

        val leftX = borderPad.toFloat()
        val rightX = w - borderPad.toFloat()
        val textLeftX = leftX + 26f
        val textMaxW = 356f
        val arrowCenterX = 446f
        val distRightX = rightX - 24f

        for (i in rows.indices) {
            val row = rows[i]
            val topY = borderPad + i * (rowH + dividerGap).toFloat()
            val botY = topY + rowH
            val midY = (topY + botY) * 0.5f

            // Individual rounded green panel separated by crisp white horizontal bars (exact Ref Image 1)
            canvas.drawRoundRect(RectF(leftX, topY, rightX, botY), 12f, 12f, cellFill)

            if (row.malName.isNotBlank()) {
                // Malayalam name (top, white, bold)
                val malPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                    color = android.graphics.Color.WHITE
                    typeface = PremiumFonts.displayTypefaceFor(row.malName, bold = true)
                    textAlign = Paint.Align.LEFT
                    textSize = 44f
                }
                fitTextSize(malPaint, row.malName, textMaxW, minSize = 24f)
                canvas.drawText(row.malName, textLeftX, topY + rowH * 0.40f, malPaint)

                // English name (bottom, white, bold Title-Case)
                val engPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                    color = android.graphics.Color.WHITE
                    typeface = PremiumFonts.displayTypefaceFor(row.engName, bold = true)
                    textAlign = Paint.Align.LEFT
                    textSize = 48f
                }
                fitTextSize(engPaint, row.engName, textMaxW, minSize = 26f)
                canvas.drawText(row.engName, textLeftX, topY + rowH * 0.80f, engPaint)
            } else {
                // English-only centered label
                val engPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                    color = android.graphics.Color.WHITE
                    typeface = PremiumFonts.displayTypefaceFor(row.engName, bold = true)
                    textAlign = Paint.Align.LEFT
                    textSize = 52f
                }
                fitTextSize(engPaint, row.engName, textMaxW, minSize = 28f)
                val engFm = engPaint.fontMetrics
                val engBaseline = midY - (engFm.ascent + engFm.descent) * 0.5f
                canvas.drawText(row.engName, textLeftX, engBaseline, engPaint)
            }

            // Crisp bold white vector arrow (LEFT / RIGHT / STRAIGHT)
            drawType1Arrow(canvas, arrowCenterX, midY, row.arrow, arrowPaint)

            // Bold white plain km number on far right (no "KM" suffix)
            val distPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = android.graphics.Color.WHITE
                typeface = PremiumFonts.displayTypefaceFor(row.distKm, bold = true)
                textAlign = Paint.Align.RIGHT
                textSize = 54f
            }
            fitTextSize(distPaint, row.distKm, 108f, minSize = 32f)
            val fm = distPaint.fontMetrics
            val distBaseline = midY - (fm.ascent + fm.descent) * 0.5f
            canvas.drawText(row.distKm, distRightX, distBaseline, distPaint)
        }
        return bmp
    }

    private fun drawType1Arrow(
        canvas: Canvas,
        cx: Float,
        cy: Float,
        dir: SignArrowDir,
        paint: Paint
    ) {
        val path = AndroidPath()
        when (dir) {
            SignArrowDir.LEFT -> {
                // Bold left-pointing arrow matching Reference Image 1
                path.moveTo(cx - 44f, cy)
                path.lineTo(cx - 4f, cy - 30f)
                path.lineTo(cx - 4f, cy - 13f)
                path.lineTo(cx + 42f, cy - 13f)
                path.lineTo(cx + 42f, cy + 13f)
                path.lineTo(cx - 4f, cy + 13f)
                path.lineTo(cx - 4f, cy + 30f)
                path.close()
            }
            SignArrowDir.RIGHT -> {
                path.moveTo(cx + 44f, cy)
                path.lineTo(cx + 4f, cy - 30f)
                path.lineTo(cx + 4f, cy - 13f)
                path.lineTo(cx - 42f, cy - 13f)
                path.lineTo(cx - 42f, cy + 13f)
                path.lineTo(cx + 4f, cy + 13f)
                path.lineTo(cx + 4f, cy + 30f)
                path.close()
            }
            SignArrowDir.STRAIGHT -> {
                path.moveTo(cx, cy - 42f)
                path.lineTo(cx + 28f, cy - 4f)
                path.lineTo(cx + 12f, cy - 4f)
                path.lineTo(cx + 12f, cy + 40f)
                path.lineTo(cx - 12f, cy + 40f)
                path.lineTo(cx - 12f, cy - 4f)
                path.lineTo(cx - 28f, cy - 4f)
                path.close()
            }
        }
        canvas.drawPath(path, paint)
    }

    // =========================================================================
    // PREFAB 2: TYPE 2 — HIGHWAY OVERHEAD GANTRY (NH 544 & NH 66 ONLY)
    //           (Reference Image 2: two pillars + gussets + up-arrow panels)
    // =========================================================================

    private fun buildType2HighwayGantryPrefab(
        cfg: Type2HighwayGantryConfig,
        roadMap: Map<String, ThrissurOsmRoad>,
        roads: List<ThrissurOsmRoad>,
        reservation: com.bharatbussim.game.model.RoadReservation,
        existing: List<CachedKeralaSignItem>
    ): CachedKeralaSignItem? {
        val roadId = when (val a = cfg.anchor) {
            is RoadSignAnchor.ByFraction -> a.roadId
            is RoadSignAnchor.NearestTo -> a.roadId
        }
        val road = roadMap[roadId] ?: return null
        val frames = road.frames
        val baseIdx = resolveAnchorIndex(cfg.anchor, road)
        if (baseIdx < 0) return null

        var chosenFrame: RoadFrame? = null
        var leftCol = Vec3(0f, 0f, 0f)
        var rightCol = Vec3(0f, 0f, 0f)
        var dirFwd = Vec3(0f, 0f, 1f)
        var dirRight = Vec3(1f, 0f, 0f)
        var colHalfSpan = 14f

        outer@ for (extraSpan in floatArrayOf(0f, 1.0f, 2.2f, 3.6f, 5.2f)) {
            for (delta in intArrayOf(0, -1, 1, -2, 2, -3, 3, -5, 5, -8, 8)) {
                val idx = (baseIdx + delta).coerceIn(3, frames.size - 4)
                val f = frames[idx]
                // Never place overhead gantry mid-ramp on an elevated bridge span
                if (f.pos.y > 0.35f) continue
                val (fwd, right) = trafficBasis(f, cfg.travelDir)
                val maxSvc = kotlin.math.max(
                    KeralaMedianAndServiceBuilder.serviceRoadSideExtentM(road, f, -1f),
                    KeralaMedianAndServiceBuilder.serviceRoadSideExtentM(road, f, +1f)
                )
                val baseSpan = if (maxSvc > 0.25f) {
                    maxSvc + 1.65f
                } else {
                    com.bharatbussim.game.model.RoadReservation.URBAN_PLATFORM_TOTAL_WIDTH_M + 0.95f
                }
                val span = f.halfWidthM + baseSpan + extraSpan
                val lc = Vec3(f.pos.x - right.x * span, f.pos.y, f.pos.z - right.z * span)
                val rc = Vec3(f.pos.x + right.x * span, f.pos.y, f.pos.z + right.z * span)
                val lpX = lc.x + fwd.x * 0.24f
                val lpZ = lc.z + fwd.z * 0.24f
                val rpX = rc.x + fwd.x * 0.24f
                val rpZ = rc.z + fwd.z * 0.24f

                if (isPointClearForSign(lpX, lpZ, roads, reservation, 2.35f, cfg.bypassZoneTreeExclusion, platformMarginM = 0.65f, checkJunction = false) &&
                    isPointClearForSign(rpX, rpZ, roads, reservation, 2.35f, cfg.bypassZoneTreeExclusion, platformMarginM = 0.65f, checkJunction = false) &&
                    existing.none { hypot(f.pos.x - it.midX, f.pos.z - it.midZ) < 18.0f }
                ) {
                    chosenFrame = f
                    leftCol = lc
                    rightCol = rc
                    dirFwd = fwd
                    dirRight = right
                    colHalfSpan = span
                    break@outer
                }
            }
        }
        val frame = chosenFrame ?: return null

        val roadY = frame.pos.y.coerceAtLeast(0.05f)
        val groundY = min(0.02f, roadY - 0.18f)
        val clearY = roadY + 6.00f // 6.00m unobstructed vertical highway clearance!
        val boardH = 2.38f
        val topY = clearY + boardH // 8.38m

        val faces = ArrayList<QuadFace3D>(92)
        val posts = ArrayList<Triple<Float, Float, Float>>(2)

        // Two heavy cylindrical galvanized steel pillars positioned strictly outside road shoulders
        // (Slightly behind board plane along +dirFwd * 0.24f, matching Reference Image 2!)
        val pillarOff = 0.24f
        val lpX = leftCol.x + dirFwd.x * pillarOff
        val lpZ = leftCol.z + dirFwd.z * pillarOff
        val rpX = rightCol.x + dirFwd.x * pillarOff
        val rpZ = rightCol.z + dirFwd.z * pillarOff

        for ((px, pz) in arrayOf(Pair(lpX, lpZ), Pair(rpX, rpZ))) {
            // Grounded concrete foundation pedestal
            addCylinderFrustumFaces(faces, px, pz, groundY, roadY + 0.55f, 0.42f, 0.36f, ConcretePlinthColor, sides = 8)
            // Galvanized steel circular pillar rising cleanly to board top
            addCylinderFrustumFaces(faces, px, pz, roadY + 0.55f, topY - 0.10f, 0.25f, 0.22f, MetalPoleLight, sides = 8)
            posts.add(Triple(px, pz, 0.44f))
        }

        // Angled steel corner gusset brackets connecting each pillar to underside of board (Ref Image 2)
        addCornerGussetBracket(faces, lpX, lpZ, dirRight.x, dirRight.z, clearY - 0.85f, clearY + 0.04f, reach = 1.35f)
        addCornerGussetBracket(faces, rpX, rpZ, -dirRight.x, -dirRight.z, clearY - 0.85f, clearY + 0.04f, reach = 1.35f)

        // Rear horizontal steel support chords behind the plain grey metal backplate
        addOrientedBeamFaces(
            faces, lpX, lpZ, rpX, rpZ,
            clearY + 0.18f, clearY + 0.42f, 0.14f,
            MetalPoleDark, MetalPoleDark
        )
        addOrientedBeamFaces(
            faces, lpX, lpZ, rpX, rpZ,
            topY - 0.44f, topY - 0.20f, 0.14f,
            MetalPoleDark, MetalPoleDark
        )

        // Overhead green signboard spanning pillar-to-pillar (exact Ref Image 2 proportions)
        val boardHalfW = (colHalfSpan + 0.40f).coerceAtMost(16.5f)
        val blX = frame.pos.x - dirRight.x * boardHalfW
        val blZ = frame.pos.z - dirRight.z * boardHalfW
        val brX = frame.pos.x + dirRight.x * boardHalfW
        val brZ = frame.pos.z + dirRight.z * boardHalfW

        val signSpec = createType2GantrySpec(cfg)
        addSingleSidedSignBoard(
            out = faces,
            leftX = blX,
            leftZ = blZ,
            rightX = brX,
            rightZ = brZ,
            yBot = clearY,
            yTop = topY,
            dirFwd = dirFwd,
            backDepth = 0.13f,
            signSpec = signSpec
        )

        return CachedKeralaSignItem(cfg.id, frame.pos.x, frame.pos.z, posts, faces)
    }

    private fun addCornerGussetBracket(
        out: MutableList<QuadFace3D>,
        pillarX: Float,
        pillarZ: Float,
        inwardX: Float,
        inwardZ: Float,
        yLow: Float,
        yHigh: Float,
        reach: Float
    ) {
        // Stepped 3-tier trapezoidal steel gusset brace under gantry corners
        val steps = 3
        for (s in 0 until steps) {
            val t0 = s.toFloat() / steps
            val t1 = (s + 1).toFloat() / steps
            val ya = yLow + (yHigh - yLow) * t0
            val yb = yLow + (yHigh - yLow) * t1
            val r = reach * t1
            addOrientedBeamFaces(
                out,
                pillarX, pillarZ,
                pillarX + inwardX * r, pillarZ + inwardZ * r,
                ya, yb, 0.12f,
                MetalPoleDark, MetalPoleDark
            )
        }
    }

    private fun createType2GantrySpec(cfg: Type2HighwayGantryConfig): SignboardQuadSpec {
        return SignboardQuadSpec(
            cacheKey = "KERALA_T2_${cfg.id}_V1",
            bmpWidth = 1440,
            bmpHeight = 310,
            isDoubleSided = false,
            backplateColor = MetalBackFace,
            backplateBorderColor = MetalBackEdge
        ) {
            bakeType2HighwayGantryBitmap(cfg.highwayHeader, cfg.panels)
        }
    }

    private fun bakeType2HighwayGantryBitmap(
        highwayHeader: String,
        panels: List<Type2Panel>
    ): Bitmap {
        val bmpW = 1440
        val bmpH = 310
        val bmp = Bitmap.createBitmap(bmpW, bmpH, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bmp)
        val w = bmpW.toFloat()
        val h = bmpH.toFloat()

        // Full highway green background (exact Reference Image 2)
        canvas.drawColor(SIGN_GREEN_INT)

        // Crisp white inset rectangular border
        val borderPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = android.graphics.Color.WHITE
            style = Paint.Style.STROKE
            strokeWidth = 5.5f
        }
        canvas.drawRect(10f, 10f, w - 10f, h - 10f, borderPaint)

        // Centered white "NATIONAL HIGHWAY - 544" / "NATIONAL HIGHWAY - 66" directly on green
        val hdrPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = android.graphics.Color.WHITE
            typeface = PremiumFonts.displayTypefaceFor(highwayHeader, bold = true)
            textAlign = Paint.Align.CENTER
            textSize = 31f
            letterSpacing = 0.12f
        }
        canvas.drawText(highwayHeader, w * 0.5f, 47f, hdrPaint)

        val count = panels.size.coerceIn(1, 4)
        val contentLeft = 16f
        val contentRight = w - 16f
        val colW = (contentRight - contentLeft) / count.toFloat()

        // Crisp thin white vertical panel dividers starting cleanly below the header (Ref Image 2)
        val divPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = android.graphics.Color.WHITE
            style = Paint.Style.STROKE
            strokeWidth = 4.5f
        }
        for (i in 1 until count) {
            val dx = contentLeft + colW * i
            canvas.drawLine(dx, 66f, dx, h - 14f, divPaint)
        }

        val arrowPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = android.graphics.Color.WHITE
            style = Paint.Style.FILL
        }

        for (i in 0 until count) {
            val panel = panels[i]
            val colLeft = contentLeft + colW * i
            val colRight = colLeft + colW

            // Bold vertical UP-ARROW on left side of each panel (exact Reference Image 2)
            val arrowCx = colLeft + 44f
            val arrowCy = 180f
            drawType2UpArrow(canvas, arrowCx, arrowCy, arrowPaint)

            val textX = colLeft + 84f
            val maxTextW = (colRight - textX - 18f).coerceAtLeast(120f)

            // Line 1: WHITE Malayalam name on top
            val malPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = android.graphics.Color.WHITE
                typeface = PremiumFonts.displayTypefaceFor(panel.malName, bold = true)
                textAlign = Paint.Align.LEFT
                textSize = 38f
            }
            fitTextSize(malPaint, panel.malName, maxTextW, minSize = 22f)
            canvas.drawText(panel.malName, textX, 128f, malPaint)

            // Line 2: WHITE uppercase English name below
            val engUpper = panel.engName.uppercase()
            val engPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = android.graphics.Color.WHITE
                typeface = PremiumFonts.displayTypefaceFor(engUpper, bold = true)
                textAlign = Paint.Align.LEFT
                textSize = 34f
            }
            fitTextSize(engPaint, engUpper, maxTextW, minSize = 20f)
            canvas.drawText(engUpper, textX, 188f, engPaint)

            // Line 3: WHITE distance with "KM" (e.g. "27 KM", "1 KM")
            val distPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = android.graphics.Color.WHITE
                typeface = PremiumFonts.displayTypefaceFor(panel.distKmLabel, bold = true)
                textAlign = Paint.Align.LEFT
                textSize = 38f
            }
            fitTextSize(distPaint, panel.distKmLabel, maxTextW, minSize = 24f)
            canvas.drawText(panel.distKmLabel, textX, 250f, distPaint)
        }
        return bmp
    }

    private fun drawType2UpArrow(canvas: Canvas, cx: Float, cy: Float, paint: Paint) {
        val path = AndroidPath()
        // Tall bold white up-arrow matching Reference Image 2
        path.moveTo(cx, cy - 64f)
        path.lineTo(cx + 28f, cy - 22f)
        path.lineTo(cx + 12f, cy - 22f)
        path.lineTo(cx + 12f, cy + 62f)
        path.lineTo(cx - 12f, cy + 62f)
        path.lineTo(cx - 12f, cy - 22f)
        path.lineTo(cx - 28f, cy - 22f)
        path.close()
        canvas.drawPath(path, paint)
    }

    // =========================================================================
    // PREFAB 3: TYPE 3 — LANDMARK / PLACE NAME BOARD (Reference Image 3)
    //           Single board + white border + 2-line wrap + black/white striped pole
    // =========================================================================

    private fun buildType3LandmarkSignPrefab(
        cfg: Type3LandmarkSignConfig,
        roadMap: Map<String, ThrissurOsmRoad>,
        roads: List<ThrissurOsmRoad>,
        reservation: com.bharatbussim.game.model.RoadReservation,
        existing: List<CachedKeralaSignItem>
    ): CachedKeralaSignItem? {
        val roadId = when (val a = cfg.anchor) {
            is RoadSignAnchor.ByFraction -> a.roadId
            is RoadSignAnchor.NearestTo -> a.roadId
        }
        val road = roadMap[roadId] ?: return null
        val frames = road.frames
        val baseIdx = resolveAnchorIndex(cfg.anchor, road)
        if (baseIdx < 0) return null

        val boardW = 2.55f
        val boardH = 1.70f // Exact 3:2 proportion matching Reference Image 3 ("Kovilkkadav Bridge")

        var chosenFrame: RoadFrame? = null
        var leftVec = Vec3(0f, 0f, 0f)
        var rightVec = Vec3(0f, 0f, 0f)
        var dirFwd = Vec3(0f, 0f, 1f)

        outer@ for (extraShift in floatArrayOf(0f, 0.8f, 1.8f, 3.0f, 4.4f, 6.0f)) {
            for (delta in intArrayOf(0, -1, 1, -2, 2, -3, 3, -5, 5, -7, 7)) {
                val idx = (baseIdx + delta).coerceIn(2, frames.size - 3)
                val f = frames[idx]
                val (fwd, right) = trafficBasis(f, cfg.travelDir)
                val leftSideSign = if (cfg.travelDir > 0) -1f else +1f
                val svcLeft = KeralaMedianAndServiceBuilder.serviceRoadSideExtentM(road, f, leftSideSign)
                val isUrbanHere = KeralaRoadMeshBuilder.isUrbanTownRoad(road.id, road.roadType, f.pos.x, f.pos.z)
                val baseVerge = if (isUrbanHere) {
                    com.bharatbussim.game.model.RoadReservation.URBAN_PLATFORM_TOTAL_WIDTH_M + 0.60f
                } else {
                    2.35f
                }
                val innerDist = f.halfWidthM + (if (svcLeft > 0.25f) svcLeft + 1.55f else baseVerge) + extraShift
                val outerDist = innerDist + boardW
                val lv = Vec3(f.pos.x - right.x * outerDist, f.pos.y, f.pos.z - right.z * outerDist)
                val rv = Vec3(f.pos.x - right.x * innerDist, f.pos.y, f.pos.z - right.z * innerDist)
                val mx = (lv.x + rv.x) * 0.5f
                val mz = (lv.z + rv.z) * 0.5f
                val poleX = mx + fwd.x * 0.11f
                val poleZ = mz + fwd.z * 0.11f

                if (isPointClearForSign(rv.x, rv.z, roads, reservation, 1.85f, cfg.bypassZoneTreeExclusion, platformMarginM = 0.40f) &&
                    isPointClearForSign(lv.x, lv.z, roads, reservation, 1.85f, cfg.bypassZoneTreeExclusion, platformMarginM = 0.40f) &&
                    isPointClearForSign(poleX, poleZ, roads, reservation, 2.05f, cfg.bypassZoneTreeExclusion, platformMarginM = 0.50f) &&
                    existing.none { hypot(mx - it.midX, mz - it.midZ) < 8.5f }
                ) {
                    chosenFrame = f
                    leftVec = lv
                    rightVec = rv
                    dirFwd = fwd
                    break@outer
                }
            }
        }
        val frame = chosenFrame ?: return null

        val roadY = frame.pos.y.coerceAtLeast(0.05f)
        val groundY = min(0.02f, roadY - 0.15f)
        val yBot = roadY + 2.35f
        val yTop = yBot + boardH

        val faces = ArrayList<QuadFace3D>(52)
        val midX = (leftVec.x + rightVec.x) * 0.5f
        val midZ = (leftVec.z + rightVec.z) * 0.5f
        val poleX = midX + dirFwd.x * 0.11f
        val poleZ = midZ + dirFwd.z * 0.11f

        // Single central cylindrical pole with alternating BLACK and WHITE horizontal stripes (Ref Image 3!)
        val stripeH = 0.52f
        val poleTopY = yBot + boardH * 0.55f // Runs smoothly into rear mounting clamp behind board
        var sy = groundY
        var bandIdx = 0
        while (sy < poleTopY - 0.01f) {
            val nextY = min(sy + stripeH, poleTopY)
            // Alternating Black / White bands matching Ref Image 3 (white collar immediately below green board, black below it)
            val isBlack = (bandIdx % 2 == 0)
            val col = if (isBlack) StripeBlack else StripeWhite
            addCylinderFrustumFaces(faces, poleX, poleZ, sy, nextY, 0.075f, 0.075f, col, sides = 8)
            sy = nextY
            bandIdx++
        }
        val posts = listOf(Triple(poleX, poleZ, 0.22f))

        val signSpec = createType3LandmarkSpec(cfg)
        addSingleSidedSignBoard(
            out = faces,
            leftX = leftVec.x,
            leftZ = leftVec.z,
            rightX = rightVec.x,
            rightZ = rightVec.z,
            yBot = yBot,
            yTop = yTop,
            dirFwd = dirFwd,
            backDepth = 0.062f,
            signSpec = signSpec
        )

        return CachedKeralaSignItem(cfg.id, midX, midZ, posts, faces)
    }

    private fun createType3LandmarkSpec(cfg: Type3LandmarkSignConfig): SignboardQuadSpec {
        return SignboardQuadSpec(
            cacheKey = "KERALA_T3_${cfg.id}_V1",
            bmpWidth = 600,
            bmpHeight = 400,
            isDoubleSided = false,
            backplateColor = MetalBackFace,
            backplateBorderColor = MetalBackEdge
        ) {
            bakeType3LandmarkBitmap(cfg.malName, cfg.engName)
        }
    }

    private fun bakeType3LandmarkBitmap(
        malName: String,
        engName: String
    ): Bitmap {
        val bmpW = 600
        val bmpH = 400
        val bmp = Bitmap.createBitmap(bmpW, bmpH, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bmp)
        val w = bmpW.toFloat()
        val h = bmpH.toFloat()

        // Crisp solid white outer rectangular border frame (exact match to Reference Image 3)
        canvas.drawColor(0xFFFFFFFF.toInt())
        val innerFill = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = SIGN_GREEN_INT
            style = Paint.Style.FILL
        }
        val borderW = 18f
        canvas.drawRoundRect(RectF(borderW, borderW, w - borderW, h - borderW), 6f, 6f, innerFill)

        val maxLineW = w - borderW * 2f - 44f // 520f usable text width
        val cx = w * 0.5f

        val malPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = android.graphics.Color.WHITE
            typeface = PremiumFonts.displayTypefaceFor(malName, bold = true)
            textAlign = Paint.Align.CENTER
            textSize = 48f
        }
        val engPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = android.graphics.Color.WHITE
            typeface = PremiumFonts.displayTypefaceFor(engName, bold = true)
            textAlign = Paint.Align.CENTER
            textSize = 54f
        }

        // Wrap into 2 balanced lines automatically for long names (matching "Kovilkkadav / Bridge" in Ref Image 3)
        val malLines = wrapBalancedUpToTwoLines(malName, malPaint, maxLineW, wrapTriggerWidth = maxLineW * 0.90f)
        val engLines = wrapBalancedUpToTwoLines(engName, engPaint, maxLineW, wrapTriggerWidth = maxLineW * 0.78f)

        // Fit font sizes so every line sits cleanly inside the green field with generous margins
        val malBaseSize = if (malLines.size == 2) 41f else 48f
        malPaint.textSize = malBaseSize
        for (line in malLines) fitTextSize(malPaint, line, maxLineW, minSize = 24f)

        val engBaseSize = if (engLines.size == 2) 50f else 54f
        engPaint.textSize = engBaseSize
        for (line in engLines) fitTextSize(engPaint, line, maxLineW, minSize = 26f)

        // Compute clean vertical centering for 1+1, 1+2, 2+1, or 2+2 line combinations
        val malLineStep = malPaint.textSize * 1.24f
        val engLineStep = engPaint.textSize * 1.22f
        val blockGap = 32f
        val totalH = (malLines.size * malLineStep) + blockGap + (engLines.size * engLineStep)
        var cursorY = (h - totalH) * 0.5f + malPaint.textSize * 0.85f

        for (line in malLines) {
            canvas.drawText(line, cx, cursorY, malPaint)
            cursorY += malLineStep
        }
        cursorY += blockGap - (malLineStep - malPaint.textSize) + (engPaint.textSize - malPaint.textSize) * 0.35f
        for (line in engLines) {
            canvas.drawText(line, cx, cursorY, engPaint)
            cursorY += engLineStep
        }

        return bmp
    }

    /**
     * Splits a multi-word place name into 2 visually balanced lines whenever it exceeds
     * `wrapTriggerWidth` (e.g., "Kovilkkadav Bridge" -> ["Kovilkkadav", "Bridge"],
     * "Enamavu Regulator Bridge" -> ["Enamavu Regulator", "Bridge"]).
     */
    private fun wrapBalancedUpToTwoLines(
        text: String,
        paint: Paint,
        maxWidth: Float,
        wrapTriggerWidth: Float
    ): List<String> {
        val trimmed = text.trim()
        val words = trimmed.split(Regex("\\s+")).filter { it.isNotEmpty() }
        if (words.size <= 1) return listOf(trimmed)
        val fullW = paint.measureText(trimmed)
        if (fullW <= wrapTriggerWidth && words.size <= 2 && fullW <= maxWidth * 0.72f) {
            return listOf(trimmed)
        }
        // Only keep 1 line if genuinely short (e.g. "Peechi Dam" or "Kodakara")
        if (fullW <= wrapTriggerWidth) return listOf(trimmed)

        var bestSplit = 1
        var bestScore = Float.MAX_VALUE
        for (splitIdx in 1 until words.size) {
            val l1 = words.subList(0, splitIdx).joinToString(" ")
            val l2 = words.subList(splitIdx, words.size).joinToString(" ")
            val w1 = paint.measureText(l1)
            val w2 = paint.measureText(l2)
            val score = max(w1, w2) + abs(w1 - w2) * 0.35f
            if (score < bestScore) {
                bestScore = score
                bestSplit = splitIdx
            }
        }
        val line1 = words.subList(0, bestSplit).joinToString(" ")
        val line2 = words.subList(bestSplit, words.size).joinToString(" ")
        return listOf(line1, line2)
    }

    private fun fitTextSize(paint: Paint, text: String, maxWidth: Float, minSize: Float) {
        val measured = paint.measureText(text)
        if (measured > maxWidth && measured > 1f) {
            paint.textSize = (paint.textSize * (maxWidth / measured)).coerceAtLeast(minSize)
        }
    }
}
