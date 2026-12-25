package com.bharatbussim.game.scenery

import com.bharatbussim.game.model.AllowedPlacementTransform
import com.bharatbussim.game.model.BusTerminalRegistry
import com.bharatbussim.game.model.ReservationFootprintObb
import com.bharatbussim.game.model.ReservationZone
import com.bharatbussim.game.model.RoadReservation
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicInteger
import kotlin.math.hypot
import kotlin.math.min

/**
 * Authoritative Single Placement Gate (Steps 6 & 7).
 *
 * Every placement system (town buildings, shops, orange-roof huts/stalls, Zone 1–5 kits,
 * gap fillers, trees, understory flora, props, poles, signs, shelters, and ground clutter)
 * routes candidate placements through [PlacementGuard.tryPlace].
 *
 * Returns [PlacementDecision.Accepted], [PlacementDecision.Adjusted], or [PlacementDecision.Rejected]
 * and records per-category and per-zone telemetry for audit reports and bake-time validation gates.
 */
enum class PlacementCategory {
    BUILDING_SHOP,
    SMALL_STALL_HUT,
    POLE_LIGHT_SIGN,
    TREE,
    WALL_FENCE,
    BUS_SHELTER,
    VEHICLE,
    GROUND_CLUTTER_DECAL,
    LANDMARK
}

data class PlacementContext(
    val systemName: String,
    val modelId: String,
    val roadId: String = "",
    val preferredSide: Int = 0,
    val allowAdjust: Boolean = true,
    val isPlantedMedian: Boolean = false,
    val allowWhitelistedContact: Boolean = true
)

sealed class PlacementDecision {
    data class Accepted(
        val whitelistedRuleId: String? = null
    ) : PlacementDecision()

    data class Adjusted(
        val correctedTransform: AllowedPlacementTransform,
        val reason: String,
        val originalZone: ReservationZone
    ) : PlacementDecision()

    data class Rejected(
        val reason: String,
        val violatedZone: ReservationZone
    ) : PlacementDecision()
}

data class PlacementAuditSample(
    val systemName: String,
    val modelId: String,
    val category: PlacementCategory,
    val zone: ReservationZone,
    val x: Float,
    val z: Float,
    val action: String,
    val detail: String
)

object PlacementGuard {

    data class FootprintEnvelopeSpec(
        val groundPadM: Float,
        val frontOverhangM: Float,
        val sideOverhangM: Float,
        val minOverhangClearHeightM: Float
    )

    data class WhitelistRegion(
        val id: String,
        val minX: Float,
        val maxX: Float,
        val minZ: Float,
        val maxZ: Float,
        val minClearanceHeightM: Float
    )

    private val WHITELIST_REGIONS = listOf(
        WhitelistRegion("WL_KUTHIRAN_TWIN_TUNNELS", 1940f, 3335f, 1090f, 1195f, 5.50f),
        WhitelistRegion("WL_PALIYEKKARA_TOLL_PLAZA", 944f, 1068f, -1872f, -1744f, 5.20f),
        WhitelistRegion("WL_NATTIKA_TOLL_PLAZA", -2592f, -2480f, -1912f, -1788f, 5.20f),
        WhitelistRegion("WL_MUTHUVARA_LEVEL_CROSSING_LC14", -565f, -515f, 592f, 628f, 4.80f),
        WhitelistRegion("WL_ENAMAVU_BRIDGE_SUPERSTRUCTURE", -2240f, -1820f, 380f, 465f, 5.00f),
        WhitelistRegion("WL_KOLE_CAUSEWAY_PARAPETS", -1620f, -1060f, 70f, 225f, 5.00f),
        WhitelistRegion("WL_MANIKANDANAL_SIGNAL_GANTRY", 8f, 35f, -78f, -48f, 5.20f),
        WhitelistRegion("WL_THRISSUR_RAILWAY_STATION", -135f, -72f, -225f, -75f, 5.20f)
    )

    private val acceptedByCategory = ConcurrentHashMap<PlacementCategory, AtomicInteger>()
    private val adjustedByCategory = ConcurrentHashMap<PlacementCategory, AtomicInteger>()
    private val rejectedByCategory = ConcurrentHashMap<PlacementCategory, AtomicInteger>()
    private val whitelistedByCategory = ConcurrentHashMap<PlacementCategory, AtomicInteger>()
    private val violationsByZone = ConcurrentHashMap<ReservationZone, AtomicInteger>()
    private val auditSamples = ArrayList<PlacementAuditSample>(128)

    fun resetAuditCounters() {
        acceptedByCategory.clear()
        adjustedByCategory.clear()
        rejectedByCategory.clear()
        whitelistedByCategory.clear()
        violationsByZone.clear()
        synchronized(auditSamples) {
            auditSamples.clear()
        }
    }

    fun getAcceptedCount(category: PlacementCategory): Int = acceptedByCategory[category]?.get() ?: 0
    fun getAdjustedCount(category: PlacementCategory): Int = adjustedByCategory[category]?.get() ?: 0
    fun getRejectedCount(category: PlacementCategory): Int = rejectedByCategory[category]?.get() ?: 0
    fun getWhitelistedCount(category: PlacementCategory): Int = whitelistedByCategory[category]?.get() ?: 0
    fun getZoneViolationCount(zone: ReservationZone): Int = violationsByZone[zone]?.get() ?: 0

    fun getTotalAccepted(): Int = acceptedByCategory.values.sumOf { it.get() }
    fun getTotalAdjusted(): Int = adjustedByCategory.values.sumOf { it.get() }
    fun getTotalRejected(): Int = rejectedByCategory.values.sumOf { it.get() }
    fun getTotalWhitelisted(): Int = whitelistedByCategory.values.sumOf { it.get() }

    fun getAuditSamples(): List<PlacementAuditSample> = synchronized(auditSamples) { auditSamples.toList() }

    fun classifyModel(modelId: String): PlacementCategory = when {
        modelId.startsWith("tree_") -> PlacementCategory.TREE
        modelId.startsWith("clutter_") || modelId.startsWith("flora_") -> PlacementCategory.GROUND_CLUTTER_DECAL
        modelId.contains("bus_shelter") || modelId.contains("bus_stop_shelter") ||
            modelId.contains("waiting_shed") -> PlacementCategory.BUS_SHELTER
        modelId.contains("tea_stall") || modelId.contains("tea_shed") ||
            modelId.contains("thattukada") || modelId.contains("vendor") ||
            modelId.contains("kiosk") || modelId.contains("hut") ||
            modelId.contains("stall") || modelId.contains("toddy") ||
            modelId.contains("lottery") || modelId.contains("milma") ||
            modelId.contains("petty_shop") -> PlacementCategory.SMALL_STALL_HUT
        modelId.contains("wall") || modelId.contains("chuttumathil") ||
            modelId.contains("fence") || modelId.contains("gate") -> PlacementCategory.WALL_FENCE
        modelId.startsWith("sign_") || modelId.contains("pole") ||
            modelId.contains("kseb") || modelId.contains("lamp") ||
            modelId.contains("light") || modelId.contains("bollard") ||
            modelId.contains("milestone") || modelId.contains("hoarding") ||
            modelId.contains("fascia") || modelId.contains("wire_span") -> PlacementCategory.POLE_LIGHT_SIGN
        modelId.contains("auto") || modelId.contains("lorry") ||
            modelId.contains("van") || modelId.contains("car") ||
            modelId.contains("vehicle") -> PlacementCategory.VEHICLE
        modelId.startsWith("z1_") || modelId.startsWith("z2_") ||
            modelId.startsWith("z3_") || modelId.startsWith("z4_") ||
            modelId.startsWith("z5_") || modelId.startsWith("term_") -> PlacementCategory.LANDMARK
        modelId.startsWith("bldg_") -> PlacementCategory.BUILDING_SHOP
        else -> PlacementCategory.POLE_LIGHT_SIGN
    }

    fun envelopeForModel(modelId: String, category: PlacementCategory): FootprintEnvelopeSpec = when (category) {
        PlacementCategory.BUILDING_SHOP -> FootprintEnvelopeSpec(
            groundPadM = 0.35f,
            frontOverhangM = 0.45f,
            sideOverhangM = 0.25f,
            minOverhangClearHeightM = 2.65f
        )
        PlacementCategory.SMALL_STALL_HUT -> FootprintEnvelopeSpec(
            groundPadM = 0.45f,
            frontOverhangM = 0.55f,
            sideOverhangM = 0.35f,
            minOverhangClearHeightM = 2.40f
        )
        PlacementCategory.BUS_SHELTER -> FootprintEnvelopeSpec(
            groundPadM = 0.15f,
            frontOverhangM = 0.25f,
            sideOverhangM = 0.15f,
            minOverhangClearHeightM = 2.45f
        )
        PlacementCategory.POLE_LIGHT_SIGN -> FootprintEnvelopeSpec(
            groundPadM = 0.10f,
            frontOverhangM = if (modelId.contains("fascia") || modelId.contains("gantry")) 0.30f else 0.15f,
            sideOverhangM = 0.12f,
            minOverhangClearHeightM = 4.50f
        )
        PlacementCategory.TREE -> FootprintEnvelopeSpec(
            groundPadM = 0.25f,
            frontOverhangM = 0.0f,
            sideOverhangM = 0.0f,
            minOverhangClearHeightM = 4.50f
        )
        PlacementCategory.WALL_FENCE -> FootprintEnvelopeSpec(
            groundPadM = 0.15f,
            frontOverhangM = 0.05f,
            sideOverhangM = 0.05f,
            minOverhangClearHeightM = 0.0f
        )
        PlacementCategory.VEHICLE -> FootprintEnvelopeSpec(
            groundPadM = 0.20f,
            frontOverhangM = 0.10f,
            sideOverhangM = 0.10f,
            minOverhangClearHeightM = 0.25f
        )
        PlacementCategory.GROUND_CLUTTER_DECAL -> FootprintEnvelopeSpec(
            groundPadM = 0.25f,
            frontOverhangM = 0.0f,
            sideOverhangM = 0.0f,
            minOverhangClearHeightM = 0.0f
        )
        PlacementCategory.LANDMARK -> FootprintEnvelopeSpec(
            groundPadM = 0.25f,
            frontOverhangM = 0.30f,
            sideOverhangM = 0.20f,
            minOverhangClearHeightM = 3.00f
        )
    }

    /**
     * Authoritative placement check against [RoadReservation].
     *
     * @param type Category of the candidate object
     * @param footprint Full 2D ground footprint OBB (plus overhang parameters)
     * @param height Total height in meters
     * @param orientation Heading/yaw angle in radians
     * @param context Metadata about the calling placement system and model ID
     * @param reservation The active [RoadReservation] map
     */
    fun tryPlace(
        type: PlacementCategory,
        footprint: ReservationFootprintObb,
        height: Float,
        orientation: Float,
        context: PlacementContext,
        reservation: RoadReservation = RoadReservation.buildOrGet()
    ): PlacementDecision {
        // 1. Check explicit whitelist for curated highway/railway/terminal infrastructure
        if (context.allowWhitelistedContact) {
            val wlId = checkWhitelist(type, footprint, context)
            if (wlId != null) {
                whitelistedByCategory.computeIfAbsent(type) { AtomicInteger(0) }.incrementAndGet()
                acceptedByCategory.computeIfAbsent(type) { AtomicInteger(0) }.incrementAndGet()
                return PlacementDecision.Accepted(whitelistedRuleId = wlId)
            }
        }

        val env = envelopeForModel(context.modelId, type)
        // Extract true ground contact footprint from culling envelope:
        // - For trees, halfX/halfZ on SceneryInstance is the high overhead crown radius; ground check uses trunk collar (<= 0.30m)
        // - For poles/signs, ground check uses the pole base collar (<= 0.20m)
        // - For buildings/stalls, SceneryInstance.halfZ includes upper-floor awning/eave overhang (~0.85m..1.15m); ground plinth is inset by overhang
        val isBulkyGroundProp = type == PlacementCategory.POLE_LIGHT_SIGN && (
            context.modelId.contains("garbage_bin") ||
                context.modelId.startsWith("sign_board_") ||
                (context.modelId.startsWith("prop_") &&
                    !context.modelId.contains("pole") &&
                    !context.modelId.contains("lamp") &&
                    !context.modelId.contains("bollard") &&
                    !context.modelId.contains("light") &&
                    !context.modelId.contains("wire"))
            )
        val groundHalfX = when (type) {
            PlacementCategory.TREE -> min(footprint.halfX, 0.55f)
            PlacementCategory.POLE_LIGHT_SIGN -> if (isBulkyGroundProp) min(footprint.halfX, 0.85f) else min(footprint.halfX, 0.22f)
            PlacementCategory.GROUND_CLUTTER_DECAL -> min(footprint.halfX, 0.70f)
            PlacementCategory.WALL_FENCE -> (footprint.halfX - 0.10f).coerceAtLeast(0.15f)
            PlacementCategory.SMALL_STALL_HUT -> footprint.halfX.coerceAtLeast(0.35f)
            PlacementCategory.BUILDING_SHOP, PlacementCategory.LANDMARK ->
                (footprint.halfX - 0.15f).coerceAtLeast(0.35f)
            else -> footprint.halfX
        }
        val groundHalfZ = when (type) {
            PlacementCategory.TREE -> min(footprint.halfZ, 0.55f)
            PlacementCategory.POLE_LIGHT_SIGN -> if (isBulkyGroundProp) min(footprint.halfZ, 0.85f) else min(footprint.halfZ, 0.22f)
            PlacementCategory.GROUND_CLUTTER_DECAL -> min(footprint.halfZ, 0.70f)
            PlacementCategory.WALL_FENCE -> min(footprint.halfZ, 0.15f)
            PlacementCategory.SMALL_STALL_HUT -> footprint.halfZ.coerceAtLeast(0.35f)
            PlacementCategory.BUILDING_SHOP, PlacementCategory.LANDMARK ->
                (footprint.halfZ - 0.15f).coerceAtLeast(0.35f)
            else -> footprint.halfZ
        }

        val enrichedFootprint = footprint.copy(
            halfX = groundHalfX,
            halfZ = groundHalfZ,
            yawRad = orientation,
            heightY = height,
            overhangFrontM = 0f,
            overhangSideM = 0f,
            overhangMinHeightM = env.minOverhangClearHeightM
        )

        // 2. Check Carriageway (forbidden for all non-vehicle roadside objects)
        if (type != PlacementCategory.VEHICLE) {
            val cwPen = reservation.polygonOverlap(enrichedFootprint, ReservationZone.CARRIAGEWAY)
            if (cwPen > 0.0f) {
                return handleViolation(
                    type = type,
                    footprint = enrichedFootprint,
                    zone = ReservationZone.CARRIAGEWAY,
                    penetrationM = cwPen,
                    context = context,
                    reservation = reservation
                )
            }
        }

        // 3. Check Tiled Platform + Drain + Kerb + Signboard Island + Bellmouth Corner Platforms + Turnaround Wrap Platforms
        val platPen = reservation.polygonOverlap(enrichedFootprint, ReservationZone.PLATFORM)
        if (platPen > 0.0f) {
            return handleViolation(
                type = type,
                footprint = enrichedFootprint,
                zone = ReservationZone.PLATFORM,
                penetrationM = platPen,
                context = context,
                reservation = reservation
            )
        }

        // 3B. Check Median & Turnaround Central Islands (only whitelisted median_ props are permitted here)
        val medPen = reservation.polygonOverlap(enrichedFootprint, ReservationZone.MEDIAN_ISLAND)
        if (medPen > 0.0f) {
            return handleViolation(
                type = type,
                footprint = enrichedFootprint,
                zone = ReservationZone.MEDIAN_ISLAND,
                penetrationM = medPen,
                context = context,
                reservation = reservation
            )
        }

        // 3C. Check Bus-Stop Bays (forbidden for non-shelter, non-vehicle objects)
        if (type != PlacementCategory.BUS_SHELTER && type != PlacementCategory.VEHICLE) {
            val bayPen = reservation.polygonOverlap(enrichedFootprint, ReservationZone.BUS_STOP_BAY)
            if (bayPen > 0.0f) {
                return handleViolation(
                    type = type,
                    footprint = enrichedFootprint,
                    zone = ReservationZone.BUS_STOP_BAY,
                    penetrationM = bayPen,
                    context = context,
                    reservation = reservation
                )
            }
        }

        // 3D. Check Bus Terminal Compounds (only whitelisted term_ infrastructure is permitted inside terminal plots)
        val termMarginM = if (type == PlacementCategory.TREE || isBulkyGroundProp ||
            type == PlacementCategory.BUILDING_SHOP || type == PlacementCategory.SMALL_STALL_HUT
        ) 1.25f else 0.75f
        if (isObbInsideAnyTerminalPlot(enrichedFootprint, marginM = termMarginM)) {
            return handleViolation(
                type = type,
                footprint = enrichedFootprint,
                zone = ReservationZone.PLATFORM,
                penetrationM = 0.50f,
                context = context.copy(allowAdjust = false),
                reservation = reservation
            )
        }

        // 4. Check Junction Bellmouths, Corner Islands & Sight Triangles (all non-vehicle, non-signal assets)
        if (type != PlacementCategory.VEHICLE && !context.modelId.contains("signal")) {
            val juncPen = reservation.polygonOverlap(enrichedFootprint, ReservationZone.JUNCTION)
            if (juncPen > 0.0f) {
                return handleViolation(
                    type = type,
                    footprint = enrichedFootprint,
                    zone = ReservationZone.JUNCTION,
                    penetrationM = juncPen,
                    context = context,
                    reservation = reservation
                )
            }
        }

        // 4B. Keep trees and bulky ground furniture (garbage bins, signs) clear of outer road border skirts & cramped corner aprons
        if (type == PlacementCategory.TREE || isBulkyGroundProp) {
            val sdPlat = reservation.signedDistance(enrichedFootprint.cx, enrichedFootprint.cz, ReservationZone.PLATFORM)
            if (sdPlat < 0.55f) {
                return handleViolation(
                    type = type,
                    footprint = enrichedFootprint,
                    zone = ReservationZone.PLATFORM,
                    penetrationM = (0.55f - sdPlat).coerceAtLeast(0.05f),
                    context = context,
                    reservation = reservation
                )
            }
            val sdJunc = reservation.signedDistance(enrichedFootprint.cx, enrichedFootprint.cz, ReservationZone.JUNCTION)
            if (sdJunc < 0.75f) {
                return handleViolation(
                    type = type,
                    footprint = enrichedFootprint,
                    zone = ReservationZone.JUNCTION,
                    penetrationM = (0.75f - sdJunc).coerceAtLeast(0.05f),
                    context = context,
                    reservation = reservation
                )
            }
        }

        // 5. Check Road Ends (turnaround islands & continuation carriageways)
        if (type == PlacementCategory.BUILDING_SHOP ||
            type == PlacementCategory.SMALL_STALL_HUT ||
            type == PlacementCategory.WALL_FENCE
        ) {
            val endPen = reservation.polygonOverlap(enrichedFootprint, ReservationZone.ROAD_END)
            if (endPen > 0.0f) {
                return handleViolation(
                    type = type,
                    footprint = enrichedFootprint,
                    zone = ReservationZone.ROAD_END,
                    penetrationM = endPen,
                    context = context,
                    reservation = reservation
                )
            }
        }

        acceptedByCategory.computeIfAbsent(type) { AtomicInteger(0) }.incrementAndGet()
        return PlacementDecision.Accepted()
    }

    private fun isObbInsideAnyTerminalPlot(obb: ReservationFootprintObb, marginM: Float): Boolean {
        val hx = obb.totalHalfX
        val hz = obb.totalHalfZ
        val c = obb.cosYaw
        val s = obb.sinYaw
        if (BusTerminalRegistry.isInsideAnyTerminalPlot(obb.cx, obb.cz, marginM)) return true
        for (sx in floatArrayOf(-hx, hx)) {
            for (sz in floatArrayOf(-hz, hz)) {
                val wx = obb.cx + sx * c - sz * s
                val wz = obb.cz + sx * s + sz * c
                if (BusTerminalRegistry.isInsideAnyTerminalPlot(wx, wz, marginM)) return true
            }
        }
        return false
    }

    private fun checkWhitelist(
        type: PlacementCategory,
        footprint: ReservationFootprintObb,
        context: PlacementContext
    ): String? {
        val m = context.modelId
        if (context.isPlantedMedian || m.startsWith("median_")) return "WL_MEDIAN_CENTRELINE_PROPS"
        if (m == "prop_overhead_wire_span" || m.startsWith("flora_far_")) return "WL_OVERHEAD_OR_FAR_HORIZON"
        if (m.startsWith("term_")) {
            return "WL_TERMINAL_COMPOUND_AND_BAYS"
        }
        // Attached upper-floor shopfront fascia signs & rooftop cinema hoardings mounted on accepted buildings
        if ((m.startsWith("sign_fascia_") && footprint.baseY >= 2.00f) ||
            ((m.startsWith("sign_hoarding_") || m.startsWith("sign_bus_board_")) && footprint.baseY >= 2.60f)
        ) {
            return "WL_UPPER_FLOOR_ATTACHED_SIGNAGE"
        }
        // Restrict region whitelists strictly to true engineered landmarks (or hillside trees sitting >= 12m above Kuthiran Tunnel roof)
        for (i in 0 until WHITELIST_REGIONS.size) {
            val r = WHITELIST_REGIONS[i]
            if (footprint.cx in r.minX..r.maxX && footprint.cz in r.minZ..r.maxZ) {
                if (type == PlacementCategory.LANDMARK) {
                    return r.id
                }
                if (r.id == "WL_KUTHIRAN_TWIN_TUNNELS" && type == PlacementCategory.TREE && footprint.baseY >= 12.0f) {
                    return r.id
                }
            }
        }
        // Inner Vadakkumnathan Maidan sacred grove & temple monuments (strictly inside R < 46.0m of Swaraj Round, well clear of inner footpath)
        if (hypot(footprint.cx - 3.1f, footprint.cz - 18.0f) < 46.0f) {
            return "WL_VADAKKUMNATHAN_INNER_MAIDAN"
        }
        return null
    }

    private fun handleViolation(
        type: PlacementCategory,
        footprint: ReservationFootprintObb,
        zone: ReservationZone,
        penetrationM: Float,
        context: PlacementContext,
        reservation: RoadReservation
    ): PlacementDecision {
        violationsByZone.computeIfAbsent(zone) { AtomicInteger(0) }.incrementAndGet()

        val canAdjustViolation = context.allowAdjust &&
            zone != ReservationZone.JUNCTION &&
            zone != ReservationZone.ROAD_END &&
            zone != ReservationZone.MEDIAN_ISLAND &&
            !reservation.pointInZone(footprint.cx, footprint.cz, ReservationZone.JUNCTION)
        if (canAdjustViolation) {
            val useFurniture = type == PlacementCategory.POLE_LIGHT_SIGN || type == PlacementCategory.BUS_SHELTER
            val extraSetback = when (type) {
                PlacementCategory.SMALL_STALL_HUT -> 0.45f
                PlacementCategory.BUILDING_SHOP -> 0.35f
                PlacementCategory.TREE -> 0.80f
                else -> 0.25f
            }
            val corrected = reservation.nearestAllowedPosition(
                footprint = footprint,
                preferredSide = context.preferredSide,
                useFurnitureLine = useFurniture,
                extraSetbackM = extraSetback
            )
            val testObb = footprint.copy(cx = corrected.cx, cz = corrected.cz, yawRad = corrected.yawRad)
            val stillInCw = reservation.polygonOverlap(testObb, ReservationZone.CARRIAGEWAY) > 0.0f
            val stillInPlat = reservation.polygonOverlap(testObb, ReservationZone.PLATFORM) > 0.0f
            val stillInJunc = reservation.polygonOverlap(testObb, ReservationZone.JUNCTION) > 0.0f
            val stillInMedian = reservation.polygonOverlap(testObb, ReservationZone.MEDIAN_ISLAND) > 0.0f
            val stillInBay = type != PlacementCategory.BUS_SHELTER &&
                reservation.polygonOverlap(testObb, ReservationZone.BUS_STOP_BAY) > 0.0f
            val stillInTerm = isObbInsideAnyTerminalPlot(
                testObb,
                marginM = if (type == PlacementCategory.TREE || type == PlacementCategory.BUILDING_SHOP ||
                    type == PlacementCategory.SMALL_STALL_HUT || context.modelId.contains("garbage_bin")
                ) 1.25f else 0.75f
            )
            val stillInSkirt = (type == PlacementCategory.TREE || context.modelId.contains("garbage_bin")) &&
                (reservation.signedDistance(testObb.cx, testObb.cz, ReservationZone.PLATFORM) < 0.55f ||
                    reservation.signedDistance(testObb.cx, testObb.cz, ReservationZone.JUNCTION) < 0.75f)
            val stillInRoadEnd = (type == PlacementCategory.BUILDING_SHOP ||
                type == PlacementCategory.SMALL_STALL_HUT ||
                type == PlacementCategory.WALL_FENCE) &&
                reservation.polygonOverlap(testObb, ReservationZone.ROAD_END) > 0.0f

            if (!stillInCw && !stillInPlat && !stillInJunc && !stillInMedian && !stillInBay && !stillInTerm && !stillInSkirt && !stillInRoadEnd) {
                adjustedByCategory.computeIfAbsent(type) { AtomicInteger(0) }.incrementAndGet()
                recordSample(
                    systemName = context.systemName,
                    modelId = context.modelId,
                    category = type,
                    zone = zone,
                    x = footprint.cx,
                    z = footprint.cz,
                    action = "ADJUSTED",
                    detail = "Moved from (${fmt(footprint.cx)}, ${fmt(footprint.cz)}) to (${fmt(corrected.cx)}, ${fmt(corrected.cz)}) clear of $zone (pen=${fmt(penetrationM)}m)"
                )
                return PlacementDecision.Adjusted(
                    correctedTransform = corrected,
                    reason = "Shifted behind allowed line clear of $zone",
                    originalZone = zone
                )
            }
        }

        rejectedByCategory.computeIfAbsent(type) { AtomicInteger(0) }.incrementAndGet()
        recordSample(
            systemName = context.systemName,
            modelId = context.modelId,
            category = type,
            zone = zone,
            x = footprint.cx,
            z = footprint.cz,
            action = "REJECTED",
            detail = "Rejected overlap with $zone (pen=${fmt(penetrationM)}m)"
        )
        return PlacementDecision.Rejected(
            reason = "Overlaps protected $zone by ${fmt(penetrationM)}m",
            violatedZone = zone
        )
    }

    private fun recordSample(
        systemName: String,
        modelId: String,
        category: PlacementCategory,
        zone: ReservationZone,
        x: Float,
        z: Float,
        action: String,
        detail: String
    ) {
        synchronized(auditSamples) {
            if (auditSamples.size < 160) {
                auditSamples.add(
                    PlacementAuditSample(
                        systemName = systemName,
                        modelId = modelId,
                        category = category,
                        zone = zone,
                        x = x,
                        z = z,
                        action = action,
                        detail = detail
                    )
                )
            }
        }
    }

    private fun fmt(v: Float): String = String.format(java.util.Locale.US, "%.2f", v)
}
