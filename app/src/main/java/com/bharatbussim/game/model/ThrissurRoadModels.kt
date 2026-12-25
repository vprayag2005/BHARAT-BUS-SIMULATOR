package com.bharatbussim.game.model

import android.content.Context
import androidx.compose.runtime.Immutable
import com.bharatbussim.game.ui.KuthiranTunnelEnvironmentSystem
import com.bharatbussim.game.ui.ShoranurRailwaySystem
import com.bharatbussim.game.ui.Zone3Nh544SouthRenderer
import com.bharatbussim.game.ui.Zone4KoleRailHeritageRenderer
import com.bharatbussim.game.ui.Zone5Nh66CoastalRenderer
import org.json.JSONObject
import kotlin.math.abs
import kotlin.math.acos
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin

/**
 * Section 1: Geographic Foundation & Simulation Coordinates (Thrissur District)
 * - Geographic CRS: WGS84 (EPSG:4326)
 * - Metric Projected CRS: UTM Zone 43N (EPSG:32643)
 * - District World Datum Anchor: Thrissur Swaraj Round (Thekkinkadu Maidan Center)
 *   - Coordinate: 10.5244° N, 76.2144° E
 *   - UTM 43N: X = 632883.20 m, Y = 1163650.18 m, Elevation = 12.00 m
 * - Mini-Scale Factor (CORRIDOR_SCALE = 0.20):
 *   - Inter-town highway corridors: 1:5 scale (20% distance compression)
 *   - Road cross-sections, vehicle physics, toll plazas, bridges, tunnels, and bus stands: Strictly 1:1 metric scale
 */
object ThrissurGeoConstants {
    const val GEOGRAPHIC_CRS = "EPSG:4326"
    const val PROJECTED_CRS = "EPSG:32643"
    const val ORIGIN_NAME = "Thrissur Swaraj Round (Thekkinkadu Maidan Center)"
    const val ORIGIN_LAT_DEG = 10.5244
    const val ORIGIN_LON_DEG = 76.2144
    const val ORIGIN_UTM_X_M = 632883.20
    const val ORIGIN_UTM_Y_M = 1163650.18
    const val ORIGIN_ELEVATION_M = 12.00f
    const val TEMPLE_BASE_ELEVATION_M = 16.50f
    const val CORRIDOR_SCALE = 0.20f
    const val SAKTHAN_GATE_APPROACH_M = 67f
    const val VADAKKE_GATE_APPROACH_Z = 175f
    const val CROSS_SECTION_SCALE = 1.00f
}

/**
 * Zone 1 Manikandanal Traffic Signal (Round South) 3-aspect LED cycle:
 * Cycle: Red (30s) -> Green (25s) -> Amber (4s) (Total 59.0s period)
 */
enum class TrafficSignalAspect(val label: String, val durationSec: Float) {
    Red("RED", 30f),
    Green("GREEN", 25f),
    Amber("AMBER", 4f);

    companion object {
        const val TOTAL_CYCLE_SEC = 59.0f

        fun fromCycleTime(cycleSec: Float): Pair<TrafficSignalAspect, Int> {
            val t = ((cycleSec % TOTAL_CYCLE_SEC) + TOTAL_CYCLE_SEC) % TOTAL_CYCLE_SEC
            return when {
                t < 30f -> Pair(Red, (30f - t).toInt().coerceAtLeast(1))
                t < 55f -> Pair(Green, (55f - t).toInt().coerceAtLeast(1))
                else -> Pair(Amber, (59f - t).toInt().coerceAtLeast(1))
            }
        }
    }
}

@Immutable
data class Vec3(val x: Float, val y: Float, val z: Float) {
    operator fun plus(o: Vec3) = Vec3(x + o.x, y + o.y, z + o.z)
    operator fun minus(o: Vec3) = Vec3(x - o.x, y - o.y, z - o.z)
    operator fun times(s: Float) = Vec3(x * s, y * s, z * s)

    fun dotXZ(o: Vec3): Float = x * o.x + z * o.z
    fun lengthXZ(): Float = hypot(x, z)
    fun normalizedXZ(): Vec3 {
        val len = lengthXZ()
        return if (len < 1e-4f) Vec3(0f, 0f, 1f) else Vec3(x / len, 0f, z / len)
    }
}

@Immutable
data class RoadFrame(
    val pos: Vec3,
    val tangent: Vec3,
    val right: Vec3,
    val cumulativeDist: Float,
    val halfWidthM: Float = 8.0f,
    val junctionClearanceM: Float,
    val leftEdgeCovered: Boolean = false,
    val rightEdgeCovered: Boolean = false,
    val centerCovered: Boolean = false,
    val medianHalfWidthM: Float = 0f
)

@Immutable
data class ThrissurOsmRoad(
    val id: String,
    val name: String,
    val roadType: String,
    val widthM: Float,
    val lanes: Int,
    val divided: Boolean,
    val closedLoop: Boolean,
    val oneWayClockwise: Boolean = false,
    val realDistanceM: Float,
    val stepNames: List<String>,
    val points: List<Vec3>,
    val frames: List<RoadFrame>,
    val blenderVertCount: Int,
    val blenderQuadCount: Int,
    val roadClass: String = if (divided && lanes >= 6) "A" else if (divided) "B" else if (oneWayClockwise) "R" else if (lanes >= 4) "E" else "C"
)

/**
 * Exact topological and geometric specification of a T-junction or Roundabout branch joint,
 * ensuring the trunk road and branch road share exact vertex anchor frames (tBefore, tAfter, bThroat)
 * for Pass 1 (Shoulders), Pass 2 (Asphalt Bellmouth), and Pass 3 (Curved White Edge Fillets)
 * with 0.000m gaps.
 */
@Immutable
data class RoadJunctionBellmouth(
    val branchRoadId: String,
    val isBranchStart: Boolean,
    val centerPos: Vec3,
    val tBefore: RoadFrame,
    val tCenter: RoadFrame,
    val tAfter: RoadFrame,
    val trunkBeforeSideSign: Float,
    val trunkCenterSideSign: Float,
    val trunkAfterSideSign: Float,
    val bTip: RoadFrame,
    val bThroat: RoadFrame,
    val bBeforeSign: Float,
    val bAfterSign: Float,
    val trunkRoadId: String = "",
    val trunkRoadIdAfter: String = "",
    val tBeforeIdx: Int = -1,
    val tCenterIdx: Int = -1,
    val tAfterIdx: Int = -1,
    val bTipIdx: Int = -1,
    val bThroatIdx: Int = -1
)

/**
 * Exact Y-bifurcation / merge specification (Kuthiran West 6-lane->Twin-Tube split and East merge),
 * guaranteeing shared exact edge vertices and a watertight paved gore apron with zero cracks/overlaps.
 */
@Immutable
data class RoadMergeGore(
    val id: String,
    val trunkRoadId: String,
    val trunkAtEnd: Boolean,
    val leftBranchId: String,
    val rightBranchId: String,
    val branchAtStart: Boolean,
    val trunkFrame: RoadFrame,
    val leftBranchFrame: RoadFrame,
    val rightBranchFrame: RoadFrame
)

/**
 * Sealed road terminus descriptor for dead-end road extremities so every open end receives
 * a curved turnaround apron, continuous kerb wrap, chevron end-barricade, and collision wall.
 */
@Immutable
data class RoadEndCap(
    val roadId: String,
    val isStart: Boolean,
    val frame: RoadFrame,
    val outwardDir: Vec3,
    val roadType: String,
    val divided: Boolean
)

enum class TransmissionGear(val code: String) {
    Park("P"),
    Reverse("R"),
    Neutral("N"),
    Drive("D")
}

enum class CameraViewMode(val label: String) {
    Chase("CAM 1/3 • CHASE"),
    Cockpit("CAM 2/3 • COCKPIT"),
    Orbit("CAM 3/3 • 360 ORBIT")
}

enum class WiperSpeedMode(val label: String, val speedRadPerSec: Float) {
    Off("OFF", 0f),
    Low("LO", 2.0f),
    Mid("MID", 3.5f),
    High("HI", 5.4f)
}

enum class HeadlightBeamMode(val label: String) {
    Off("OFF"),
    Low("LO"),
    High("HI")
}

object ThrissurRoadRepository {

    // End-to-end highway continuation pairs (Road A end welds directly into Road B start)
    private val continuationPairs = listOf(
        Pair("ROAD_SWARAJ_TO_WEST_FORT", "ROAD_WEST_FORT_TO_KANJANI"),
        Pair("ROAD_WEST_FORT_TO_KANJANI", "ROAD_KANJANI_TO_GURUVAYUR_CHAVAKKAD"),
        Pair("ROAD_KANJANI_TO_GURUVAYUR_CHAVAKKAD", "ROAD_NH66_CHAVAKKAD_TO_TRIPRAYAR"),
        Pair("ROAD_NH66_CHAVAKKAD_TO_TRIPRAYAR", "ROAD_NH66_TRIPRAYAR_TO_KOTTAPURAM"),
        Pair("ROAD_SWARAJ_TO_MANNUTHY", "ROAD_MANNUTHY_TO_PEECHI_DAM"),
        Pair("ROAD_NH544_MANNUTHY_TO_PALIYEKKARA", "ROAD_NH544_PALIYEKKARA_TO_CHALAKUDY"),
        Pair("ROAD_NH544_PALIYEKKARA_TO_CHALAKUDY", "ROAD_GHAT_NH544"),
        Pair("ROAD_GHAT_NH544", "ROAD_GHAT_CONNECTOR"),
        Pair("ROAD_GHAT_CONNECTOR", "ROAD_GHAT_NH85"),
        Pair("ROAD_THRISSUR_TO_SHORANUR", "ROAD_PALAKKAD_SHORANUR_OTTAPALAM"),
        Pair("ROAD_PALAKKAD_SHORANUR_OTTAPALAM", "ROAD_PALAKKAD_OTTAPALAM_PIRAYIRI"),
        Pair("ROAD_PALAKKAD_OTTAPALAM_PIRAYIRI", "ROAD_PALAKKAD_PALAKKAD_TOWN"),
        Pair("ROAD_PALAKKAD_WADAKKANCHERY_THIRUVILWAMALA", "ROAD_PALAKKAD_THIRUVILWAMALA_OTTAPALAM"),
        Pair("ROAD_NH544_KUTHIRAN_EAST_PALAKKAD", "ROAD_PALAKKAD_KUTHIRAN_PALAKKAD")
    )

    internal fun isContinuationPair(idA: String, idB: String): Boolean =
        continuationPairs.any { (a, b) -> (a == idA && b == idB) || (a == idB && b == idA) }

    private fun roadPriority(id: String): Int = when (id) {
        "ROAD_GHAT_NH544", "ROAD_GHAT_CONNECTOR", "ROAD_GHAT_NH85" -> 2
        "ROAD_SWARAJ_ROUND" -> 0
        "ROAD_SAKTHAN_TO_SWARAJ" -> 1
        "ROAD_SWARAJ_TO_MANNUTHY" -> 1
        "ROAD_MANNUTHY_TO_PEECHI_DAM" -> 1
        "ROAD_NH544_MANNUTHY_TO_PALIYEKKARA" -> 2
        "ROAD_NH544_PALIYEKKARA_TO_CHALAKUDY" -> 2
        "ROAD_NH544_MANNUTHY_TO_KUTHIRAN" -> 2
        "ROAD_NH544_KUTHIRAN_EAST_PALAKKAD" -> 2
        "ROAD_NH544_KUTHIRAN_LEFT_TUBE", "ROAD_NH544_KUTHIRAN_RIGHT_TUBE" -> 3
        "ROAD_SWARAJ_TO_VADAKKE" -> 2
        "ROAD_SWARAJ_TO_WEST_FORT" -> 2
        "ROAD_WEST_FORT_TO_KANJANI" -> 2
        "ROAD_KANJANI_TO_GURUVAYUR_CHAVAKKAD" -> 2
        "ROAD_NH66_CHAVAKKAD_TO_TRIPRAYAR" -> 2
        "ROAD_NH66_TRIPRAYAR_TO_KOTTAPURAM" -> 2
        "ROAD_SAKTHAN_STAND_ENTRY" -> 3
        "ROAD_VADAKKE_STAND_EXIT" -> 3
        "ROAD_SAKTHAN_TO_OLLUR" -> 3
        "ROAD_PUTHANPALLI_LINK" -> 3
        "ROAD_SH61_TRIPRAYAR_TO_KANJANI" -> 3
        "ROAD_SH69_THRISSUR_MUTHUVARA_GURUVAYUR" -> 3
        "ROAD_STATION_ROAD" -> 4
        "ROAD_THRISSUR_TO_SHORANUR" -> 3
        "ROAD_PALAKKAD_SHORANUR_OTTAPALAM", "ROAD_PALAKKAD_OTTAPALAM_PIRAYIRI", "ROAD_PALAKKAD_PALAKKAD_TOWN" -> 3
        "ROAD_PALAKKAD_WADAKKANCHERY_THIRUVILWAMALA", "ROAD_PALAKKAD_KUTHIRAN_PALAKKAD" -> 4
        "ROAD_PALAKKAD_THIRUVILWAMALA_OTTAPALAM" -> 5
        "ROAD_SHORANUR_TERMINAL_ENTRY", "ROAD_SHORANUR_TERMINAL_EXIT",
        "ROAD_SHORANUR_STATION_ENTRY", "ROAD_SHORANUR_STATION_EXIT",
        "ROAD_TRIPRAYAR_TERMINAL_ENTRY", "ROAD_TRIPRAYAR_TERMINAL_EXIT",
        "ROAD_CHAVAKKAD_TERMINAL_ENTRY", "ROAD_CHAVAKKAD_TERMINAL_EXIT",
        "ROAD_CHALAKUDY_TERMINAL_ENTRY", "ROAD_CHALAKUDY_TERMINAL_EXIT",
        "ROAD_GURUVAYUR_TERMINAL_ENTRY", "ROAD_GURUVAYUR_TERMINAL_EXIT",
        "ROAD_PEECHI_DAM_ENTRY", "ROAD_PEECHI_DAM_EXIT" -> 4
        "ROAD_RAILWAY_STATION_ACCESS" -> 5
        "ROAD_RAILWAY_STATION_EXIT" -> 6
        else -> 6
    }

    @Volatile
    private var cachedBellmouths: List<RoadJunctionBellmouth> = emptyList()

    @Volatile
    private var cachedMergeGores: List<RoadMergeGore> = emptyList()

    @Volatile
    private var cachedEndCaps: List<RoadEndCap> = emptyList()

    fun getJunctionBellmouths(): List<RoadJunctionBellmouth> = cachedBellmouths

    fun getMergeGores(): List<RoadMergeGore> = cachedMergeGores

    fun getRoadEndCaps(): List<RoadEndCap> = cachedEndCaps

    fun getContinuationPairs(): List<Pair<String, String>> = continuationPairs

    internal fun installBakedNetwork(
        bellmouths: List<RoadJunctionBellmouth>,
        mergeGores: List<RoadMergeGore>,
        endCaps: List<RoadEndCap>
    ) {
        cachedBellmouths = bellmouths
        cachedMergeGores = mergeGores
        cachedEndCaps = endCaps
    }

    data class RoadTypeConfig(
        val code: String,
        val lanes: Int,
        val divided: Boolean,
        val laneWidthM: Float,
        val outerShoulderM: Float,
        val innerShoulderM: Float,
        val medianMinM: Float,
        val medianDefaultM: Float,
        val medianOpenM: Float,
        val baseWidthM: Float,
        val bridgeHalfWidthM: Float
    )

    data class WidenedRoadLogEntry(
        val roadId: String,
        val roadClass: String,
        val lanes: Int,
        val divided: Boolean,
        val originalWidthM: Float,
        val widenedWidthM: Float,
        val minRequiredLaneWidthM: Float,
        val resultingLaneWidthM: Float
    )

    const val BUS_WIDTH_M = 2.480f
    /** Configurable lateral safety clearance on EACH side of the bus inside every lane (>= 1.0 m). */
    const val LANE_SIDE_CLEARANCE_M = 1.05f
    /** Minimum compliant lane width = bus width + 1.05 m clearance on both sides (4.58 m). */
    const val MIN_LANE_WIDTH_M = BUS_WIDTH_M + 2.0f * LANE_SIDE_CLEARANCE_M

    @Volatile
    private var widenedRoadAuditLog: List<WidenedRoadLogEntry> = emptyList()

    fun getWidenedRoadAuditLog(): List<WidenedRoadLogEntry> = widenedRoadAuditLog

    @Volatile
    private var cachedRoadTypesJson: String? = null

    private fun readRoadTypesJsonText(context: Context?): String? {
        cachedRoadTypesJson?.let { return it }
        val loaded = runCatching {
            if (context != null) {
                context.assets.open("road_types.json").bufferedReader().use { it.readText() }
            } else {
                listOf(
                    "app/src/main/assets/road_types.json",
                    "src/main/assets/road_types.json"
                ).map { java.io.File(it) }.firstOrNull { it.isFile }?.readText()
            }
        }.getOrNull()
        if (!loaded.isNullOrBlank()) {
            cachedRoadTypesJson = loaded
        }
        return loaded
    }

    @Suppress("UNCHECKED_CAST")
    private fun loadRoadTypeSpecMap(context: Context?): Pair<Map<String, RoadTypeConfig>, Map<String, String>> {
        val defaults = mapOf(
            "A" to RoadTypeConfig("A", 6, true, 4.55f, 1.35f, 0.50f, 1.80f, 2.50f, 3.60f, 33.50f, 16.40f),
            "B" to RoadTypeConfig("B", 4, true, 4.55f, 0.90f, 0.30f, 1.60f, 1.60f, 2.00f, 22.20f, 11.10f),
            "C" to RoadTypeConfig("C", 2, false, 4.60f, 1.40f, 0.0f, 0.0f, 0.0f, 0.0f, 12.00f, 6.00f),
            "D" to RoadTypeConfig("D", 3, false, 3.85f, 0.225f, 0.225f, 0.0f, 0.0f, 0.0f, 12.00f, 6.00f)
        )
        val defaultOverrides = mapOf(
            "ROAD_NH544_MANNUTHY_TO_KUTHIRAN" to "A",
            "ROAD_NH544_KUTHIRAN_EAST_PALAKKAD" to "A",
            "ROAD_NH544_MANNUTHY_TO_PALIYEKKARA" to "A",
            "ROAD_NH544_PALIYEKKARA_TO_CHALAKUDY" to "A",
            "ROAD_NH66_CHAVAKKAD_TO_TRIPRAYAR" to "A",
            "ROAD_NH66_TRIPRAYAR_TO_KOTTAPURAM" to "A",
            "ROAD_NH544_KUTHIRAN_LEFT_TUBE" to "D",
            "ROAD_NH544_KUTHIRAN_RIGHT_TUBE" to "D",
            "ROAD_SWARAJ_TO_MANNUTHY" to "B",
            "ROAD_SWARAJ_ROUND" to "D"
        )
        val json = readRoadTypesJsonText(context) ?: return Pair(defaults, defaultOverrides)
        return runCatching {
            val root = PureJsonParser(json).parseValue() as Map<String, Any?>
            val typesRaw = root["types"] as? Map<String, Any?> ?: emptyMap()
            val parsedTypes = HashMap<String, RoadTypeConfig>(defaults)
            for ((code, raw) in typesRaw) {
                val m = raw as? Map<String, Any?> ?: continue
                parsedTypes[code] = RoadTypeConfig(
                    code = code,
                    lanes = (m["lanes"] as? Number)?.toInt() ?: defaults[code]?.lanes ?: 2,
                    divided = (m["divided"] as? Boolean) ?: defaults[code]?.divided ?: false,
                    laneWidthM = ((m["lane_width_m"] as? Number)?.toDouble() ?: 3.55).toFloat(),
                    outerShoulderM = ((m["outer_shoulder_m"] as? Number)?.toDouble() ?: 1.65).toFloat(),
                    innerShoulderM = ((m["inner_shoulder_m"] as? Number)?.toDouble() ?: 0.65).toFloat(),
                    medianMinM = ((m["median_min_m"] as? Number)?.toDouble() ?: 0.0).toFloat(),
                    medianDefaultM = ((m["median_default_m"] as? Number)?.toDouble() ?: 0.0).toFloat(),
                    medianOpenM = ((m["median_open_m"] as? Number)?.toDouble() ?: 0.0).toFloat(),
                    baseWidthM = ((m["base_width_m"] as? Number)?.toDouble() ?: 12.0).toFloat(),
                    bridgeHalfWidthM = ((m["bridge_half_width_m"] as? Number)?.toDouble() ?: 6.0).toFloat()
                )
            }
            val overridesRaw = root["road_overrides"] as? Map<String, Any?> ?: emptyMap()
            val parsedOverrides = HashMap<String, String>(defaultOverrides)
            for ((k, v) in overridesRaw) {
                if (v is String) parsedOverrides[k] = v
            }
            Pair(parsedTypes, parsedOverrides)
        }.getOrDefault(Pair(defaults, defaultOverrides))
    }

    fun loadFromAssets(context: Context): List<ThrissurOsmRoad> {
        BusTerminalRegistry.ensureLoaded(context)
        readRoadTypesJsonText(context)
        val jsonText = context.assets.open("thrissur_osm_roads.json").bufferedReader().use { it.readText() }
        return loadFromJson(jsonText)
    }

    /**
     * Fast startup loader: reads pre-baked `baked_road_network.bbsk` (shipped in assets or cached
     * in `filesDir/bbs_cache/`) with zero JSON parsing, populating both road geometry/junctions and
     * [BusTerminalRegistry]. Falls back to [loadFromAssets] and writes the cache on miss/mismatch.
     */
    fun loadFromAssetsOrBaked(context: Context): List<ThrissurOsmRoad> {
        BusTerminalRegistry.setAppContext(context)
        if (com.bharatbussim.game.scenery.StartupBinaryCache.isEnabled) {
            val hash = com.bharatbussim.game.scenery.WorldBakeSerializer.computeRoadNetworkInputHash(context)
            val baked = com.bharatbussim.game.scenery.StartupBinaryCache.loadValidatedPayload(
                context = context,
                fileName = com.bharatbussim.game.scenery.WorldBakeSerializer.FILE_ROAD_NETWORK,
                expectedVersion = com.bharatbussim.game.scenery.WorldBakeSerializer.VERSION_ROAD_NETWORK,
                expectedInputHash = hash
            )
            if (baked != null) {
                val bundle = runCatching {
                    com.bharatbussim.game.scenery.WorldBakeSerializer.deserializeRoadNetwork(baked)
                }.getOrNull()
                if (bundle != null && bundle.roads.isNotEmpty()) {
                    installBakedNetwork(bundle.bellmouths, bundle.mergeGores, bundle.endCaps)
                    BusTerminalRegistry.installBakedTerminals(context, bundle.terminals)
                    GhatSurface.install(bundle.roads)
                    return bundle.roads
                }
            }
            val terminals = BusTerminalRegistry.ensureLoaded(context)
            val roads = loadFromAssets(context)
            runCatching {
                val payload = com.bharatbussim.game.scenery.WorldBakeSerializer.serializeRoadNetwork(
                    com.bharatbussim.game.scenery.WorldBakeSerializer.BakedRoadNetworkBundle(
                        roads = roads,
                        bellmouths = cachedBellmouths,
                        mergeGores = cachedMergeGores,
                        endCaps = cachedEndCaps,
                        terminals = terminals
                    )
                )
                com.bharatbussim.game.scenery.StartupBinaryCache.writeToCache(
                    context = context,
                    fileName = com.bharatbussim.game.scenery.WorldBakeSerializer.FILE_ROAD_NETWORK,
                    version = com.bharatbussim.game.scenery.WorldBakeSerializer.VERSION_ROAD_NETWORK,
                    inputHash = hash,
                    payloadBytes = payload
                )
            }
            return roads
        }
        BusTerminalRegistry.ensureLoaded(context)
        return loadFromAssets(context)
    }

    internal class PureJsonParser(private val s: String) {
        private var pos = 0
        private val len = s.length

        private fun skipWs() {
            while (pos < len) {
                val c = s[pos]
                if (c == ' ' || c == '\n' || c == '\r' || c == '\t') pos++ else break
            }
        }

        fun parseValue(): Any? {
            skipWs()
            if (pos >= len) return null
            return when (s[pos]) {
                '{' -> parseObject()
                '[' -> parseArray()
                '"' -> parseString()
                't' -> { pos += 4; true }
                'f' -> { pos += 5; false }
                'n' -> { pos += 4; null }
                else -> parseNumber()
            }
        }

        fun parseObject(): Map<String, Any?> {
            val map = LinkedHashMap<String, Any?>()
            pos++ // '{'
            skipWs()
            if (pos < len && s[pos] == '}') { pos++; return map }
            while (pos < len) {
                skipWs()
                val key = parseString()
                skipWs()
                if (pos < len && s[pos] == ':') pos++
                val value = parseValue()
                map[key] = value
                skipWs()
                if (pos < len && s[pos] == ',') { pos++; continue }
                if (pos < len && s[pos] == '}') { pos++; break }
            }
            return map
        }

        fun parseArray(): List<Any?> {
            val list = ArrayList<Any?>()
            pos++ // '['
            skipWs()
            if (pos < len && s[pos] == ']') { pos++; return list }
            while (pos < len) {
                list.add(parseValue())
                skipWs()
                if (pos < len && s[pos] == ',') { pos++; continue }
                if (pos < len && s[pos] == ']') { pos++; break }
            }
            return list
        }

        private fun parseString(): String {
            pos++ // '"'
            val sb = StringBuilder()
            while (pos < len) {
                val c = s[pos++]
                if (c == '"') break
                if (c == '\\' && pos < len) {
                    when (val esc = s[pos++]) {
                        '"', '\\', '/' -> sb.append(esc)
                        'b' -> sb.append('\b')
                        'f' -> sb.append('\u000C')
                        'n' -> sb.append('\n')
                        'r' -> sb.append('\r')
                        't' -> sb.append('\t')
                        'u' -> {
                            val hex = s.substring(pos, (pos + 4).coerceAtMost(len))
                            sb.append(hex.toInt(16).toChar())
                            pos += 4
                        }
                        else -> sb.append(esc)
                    }
                } else {
                    sb.append(c)
                }
            }
            return sb.toString()
        }

        private fun parseNumber(): Double {
            val start = pos
            if (pos < len && (s[pos] == '-' || s[pos] == '+')) pos++
            while (pos < len) {
                val c = s[pos]
                if ((c in '0'..'9') || c == '.' || c == 'e' || c == 'E' || c == '+' || c == '-') pos++ else break
            }
            return s.substring(start, pos).toDouble()
        }
    }

    @Suppress("UNCHECKED_CAST")
    fun loadFromJson(jsonText: String): List<ThrissurOsmRoad> {
        val root = PureJsonParser(jsonText).parseValue() as Map<String, Any?>
        val roadsArray = root["roads"] as List<Map<String, Any?>>

        val (typeSpecs, roadClassOverrides) = loadRoadTypeSpecMap(null)
        val typeA = typeSpecs["A"]!!
        val typeB = typeSpecs["B"]!!

        fun resolveRoadClass(id: String, roadType: String, divided: Boolean, lanes: Int): String {
            roadClassOverrides[id]?.let { return it }
            return when {
                roadType == "national_highway" -> "A"
                divided && lanes >= 6 -> "A"
                divided -> "B"
                roadType == "roundabout" -> "R"
                roadType == "service" || roadType.endsWith("_link") && roadType != "city_highway_link" -> "S"
                roadType == "narrow" -> "F"
                lanes >= 4 -> "E"
                else -> "C"
            }
        }

        data class MutableRoadSpec(
            val idx: Int,
            val id: String,
            val name: String,
            val roadType: String,
            val widthM: Float,
            val lanes: Int,
            val divided: Boolean,
            val closedLoop: Boolean,
            val oneWayClockwise: Boolean,
            val realDist: Float,
            val steps: List<String>,
            var smoothedPts: MutableList<Vec3>,
            var baseFrames: MutableList<RoadFrame>,
            val priority: Int,
            val roadClass: String = resolveRoadClass(id, roadType, divided, lanes)
        )

        val specs = ArrayList<MutableRoadSpec>(roadsArray.size)

        for (i in 0 until roadsArray.size) {
            val obj = roadsArray[i]
            val id = obj["id"] as String
            val name = obj["name"] as String
            val roadType = (obj["road_type"] as? String) ?: "city_arterial"
            val defaultWidth = when (id) {
                "ROAD_SWARAJ_ROUND" -> 19.4
                "ROAD_SAKTHAN_TO_SWARAJ" -> 19.4
                "ROAD_SWARAJ_TO_VADAKKE", "ROAD_SWARAJ_TO_WEST_FORT" -> 12.0
                else -> 12.0
            }
            val rawWidthM = ((obj["width_m"] as? Number)?.toDouble() ?: defaultWidth).toFloat()
            val rawLanes = (obj["lanes"] as? Number)?.toInt() ?: 2
            val rawDivided = (obj["divided"] as? Boolean) ?: false
            val roadClass = resolveRoadClass(id, roadType, rawDivided, rawLanes)
            val isOneLaneAccessOnTwoWayTrunk = id == "ROAD_VADAKKE_STAND_EXIT" ||
                id == "ROAD_RAILWAY_STATION_ACCESS" ||
                id == "ROAD_RAILWAY_STATION_EXIT"
            val isTwoLaneAccessOnMultiLaneTrunk = id == "ROAD_SAKTHAN_STAND_ENTRY"
            val lanes = when {
                roadClass == "A" -> typeA.lanes
                roadClass == "B" -> typeB.lanes
                isOneLaneAccessOnTwoWayTrunk -> 1
                isTwoLaneAccessOnMultiLaneTrunk -> 2
                else -> rawLanes
            }
            val divided = when (roadClass) {
                "A" -> true
                "B" -> true
                else -> false
            }
            val widthM = when {
                id == "ROAD_VADAKKE_STAND_EXIT" -> 9.20f
                isOneLaneAccessOnTwoWayTrunk -> 6.20f // 1 * 4.60m lane + 2 * 0.80m outer margins
                isTwoLaneAccessOnMultiLaneTrunk -> 10.60f // widened bus stand access road matching gate arch
                else -> {
                    val minCompliantWidthM = when {
                        roadClass == "A" -> typeA.baseWidthM
                        roadClass == "B" -> typeB.baseWidthM
                        roadClass == "D" -> 12.00f // Kuthiran tunnel bore 3 * 3.85m lanes + 0.45m curbs
                        lanes >= 4 && !divided -> lanes * MIN_LANE_WIDTH_M + 1.08f // >= 19.40m (4 * 4.58m + margins)
                        lanes == 3 && !divided -> lanes * MIN_LANE_WIDTH_M + 0.90f
                        else -> max(12.00f, lanes * MIN_LANE_WIDTH_M + 2.40f) // 2 * 4.60m lanes + generous shoulders
                    }
                    max(rawWidthM, minCompliantWidthM)
                }
            }
            val closedLoop = (obj["closed_loop"] as? Boolean) ?: false
            val oneWayClockwise = (obj["one_way_clockwise"] as? Boolean) ?: (id == "ROAD_SWARAJ_ROUND")
            val realDist = ((obj["real_distance_m"] as? Number)?.toDouble() ?: 1500.0).toFloat()

            val stepsArr = obj["step_names"] as? List<Any?>
            val steps = ArrayList<String>()
            if (stepsArr != null) {
                for (s in 0 until stepsArr.size) {
                    (stepsArr[s] as? String)?.let { steps.add(it) }
                }
            }

            val ptsArr = obj["points_unity"] as List<List<Number>>
            val rawPts = ArrayList<Vec3>(ptsArr.size)
            for (p in 0 until ptsArr.size) {
                val coord = ptsArr[p]
                rawPts.add(
                    Vec3(
                        coord[0].toFloat(),
                        coord[1].toFloat(),
                        coord[2].toFloat()
                    )
                )
            }

            val engineered = engineerHighwaySpline(rawPts, closedLoop).let { pts ->
                if (id == "ROAD_NH544_MANNUTHY_TO_PALIYEKKARA") {
                    // Densify elevated Ollur ROB & Paliyekkara 92m S-curve flare, and smoothly align the North
                    // approach dead-straight onto X = 999.5f by Z = -1678.0f (before the flare starts at -1686)
                    // so the 24m highway seamlessly widens into the 12-lane toll plaza with 0.000m offset!
                    val dense = ArrayList<Vec3>(pts.size + 96)
                    for (k in 0 until pts.size) {
                        val a = pts[k]
                        dense.add(a)
                        if (k < pts.size - 1) {
                            val b = pts[k + 1]
                            val midZ = (a.z + b.z) * 0.5f
                            val inTollFlare = midZ <= -1660f
                            val inRobSpan = midZ in -1545f..-1315f
                            val maxStep = if (inTollFlare) 6.0f else if (inRobSpan) 8.0f else 999f
                            val segLen = hypot(b.x - a.x, b.z - a.z)
                            if (segLen > maxStep + 0.4f) {
                                val sub = kotlin.math.ceil(segLen / maxStep).toInt().coerceIn(2, 24)
                                for (s in 1 until sub) {
                                    dense.add(lerp(a, b, s.toFloat() / sub.toFloat()))
                                }
                            }
                        }
                    }
                    dense.map { pt ->
                        val alignedX = when {
                            pt.z <= -1678.0f -> 999.5f
                            pt.z < -1555.0f -> {
                                val u = ((-1555.0f - pt.z) / 123.0f).coerceIn(0f, 1f)
                                val w = u * u * (3f - 2f * u)
                                pt.x + (999.5f - pt.x) * w
                            }
                            else -> pt.x
                        }
                        Vec3(alignedX, ShoranurRailwaySystem.computeRoadSurfaceY(alignedX, pt.z) - 0.01f, pt.z)
                    }
                } else if (id == "ROAD_WEST_FORT_TO_KANJANI") {
                    // Zone 4 SH 75: Densify across Thrissur Kole Wetlands (1.5m raised embankment) &
                    // lock dead-straight onto Z = ENAMAVU_CENTER_Z (113.0f) across Enamavu Sluice Regulator Bridge!
                    val dense = ArrayList<Vec3>(pts.size + 96)
                    for (k in 0 until pts.size) {
                        val a = pts[k]
                        dense.add(a)
                        if (k < pts.size - 1) {
                            val b = pts[k + 1]
                            val midX = (a.x + b.x) * 0.5f
                            val inKole = midX in -1855f..-1090f
                            val maxStep = if (inKole) 6.5f else 999f
                            val segLen = hypot(b.x - a.x, b.z - a.z)
                            if (segLen > maxStep + 0.4f) {
                                val sub = kotlin.math.ceil(segLen / maxStep).toInt().coerceIn(2, 24)
                                for (s in 1 until sub) {
                                    dense.add(lerp(a, b, s.toFloat() / sub.toFloat()))
                                }
                            }
                        }
                    }
                    dense.map { pt ->
                        val ez = Zone4KoleRailHeritageRenderer.ENAMAVU_CENTER_Z
                        val alignedZ = when {
                            pt.x in -1735.0f..-1555.0f -> ez
                            pt.x in -1555.0f..-1520.0f -> {
                                val u = ((-1520.0f - pt.x) / 35.0f).coerceIn(0f, 1f)
                                val w = u * u * (3f - 2f * u)
                                pt.z + (ez - pt.z) * w
                            }
                            pt.x in -1770.0f..-1735.0f -> {
                                val u = ((pt.x - (-1770.0f)) / 35.0f).coerceIn(0f, 1f)
                                val w = u * u * (3f - 2f * u)
                                pt.z + (ez - pt.z) * w
                            }
                            else -> pt.z
                        }
                        Vec3(pt.x, ShoranurRailwaySystem.computeRoadSurfaceY(pt.x, alignedZ) - 0.01f, alignedZ)
                    }
                } else if (id == "ROAD_NH66_CHAVAKKAD_TO_TRIPRAYAR") {
                    // Zone 5 NH 66 Coastal 6-Lane Divided National Highway (22.0m = 3+3 lanes + shoulders):
                    // Smooth engineered expressway alignment replacing raw crooked old-road zig-zags:
                    //  1. Clean South-East sweep from Chavakkad Beach (-4500, 1020) -> Orumanayur
                    //  2. Dead-straight North-South across Chettuva Backwaters Bridge (X = -3664.0, Z = 420..-10)
                    //  3. Smooth coastal sweep through Vadanappally -> exact SH 61 Junction (-2802.2, -1220.5)
                    //  4. Dead-straight 400m approach & exit on X = -2536.0 through Nattika 10-Lane Toll Plaza
                    //     (Z = -1630..-2035, ZERO S-kinks before/after the 92m Cosine S-curve bellmouth flares!)
                    //  5. Gentle sweep into dead-straight Triprayar (X = -2220.0, Z = -2320..-2470)
                    val cxChet = Zone5Nh66CoastalRenderer.CHETTUVA_CENTER_X
                    val cxNat = Zone5Nh66CoastalRenderer.NATTIKA_CENTER_X
                    val nh66EngineeredControlPts = listOf(
                        Vec3(-4500.0f, 0.05f, 1020.0f),
                        Vec3(-4486.0f, 0.05f, 975.0f),
                        Vec3(-4440.0f, 0.05f, 920.0f),
                        Vec3(-4350.0f, 0.05f, 855.0f),
                        Vec3(-4220.0f, 0.05f, 780.0f),
                        Vec3(-4070.0f, 0.05f, 695.0f),
                        Vec3(-3920.0f, 0.05f, 605.0f),
                        Vec3(-3785.0f, 0.05f, 515.0f),
                        Vec3(-3695.0f, 0.05f, 448.0f),
                        // Dead-straight Chettuva Backwaters Bridge (X = -3664.0, Z = 415..-5)
                        Vec3(cxChet, 0.05f, 415.0f),
                        Vec3(cxChet, 0.05f, 380.0f),
                        Vec3(cxChet, 0.05f, 335.0f),
                        Vec3(cxChet, 0.05f, 275.0f),
                        Vec3(cxChet, 0.05f, 215.0f),
                        Vec3(cxChet, 0.05f, 155.0f),
                        Vec3(cxChet, 0.05f, 95.0f),
                        Vec3(cxChet, 0.05f, 50.0f),
                        Vec3(cxChet, 0.05f, 15.0f),
                        Vec3(cxChet, 0.05f, -20.0f),
                        // Sweeping 6-Lane NH 66 through Vadanappally -> Engandiyur -> SH 61 Triprayar/Kanjani Junction
                        Vec3(-3632.0f, 0.05f, -95.0f),
                        Vec3(-3555.0f, 0.05f, -210.0f),
                        Vec3(-3455.0f, 0.05f, -350.0f),
                        Vec3(-3345.0f, 0.05f, -505.0f),
                        Vec3(-3225.0f, 0.05f, -665.0f),
                        Vec3(-3105.0f, 0.05f, -825.0f),
                        Vec3(-2990.0f, 0.05f, -975.0f),
                        Vec3(-2885.0f, 0.05f, -1110.0f),
                        // Dense straight approach around SH 61 Kanjani-Triprayar Junction (-2802.2, -1220.5)
                        Vec3(-2831.0f, 0.05f, -1180.0f),
                        Vec3(-2816.6f, 0.05f, -1200.2f),
                        Vec3(-2802.2f, 0.05f, -1220.5f),
                        Vec3(-2787.8f, 0.05f, -1240.8f),
                        Vec3(-2773.4f, 0.05f, -1261.1f),
                        // Long, gentle 410m curve into dead-straight Nattika Toll Plaza North alignment (X = -2536.0)
                        Vec3(-2730.0f, 0.05f, -1325.0f),
                        Vec3(-2660.0f, 0.05f, -1430.0f),
                        Vec3(-2596.0f, 0.05f, -1530.0f),
                        Vec3(-2552.0f, 0.05f, -1605.0f),
                        Vec3(-2538.0f, 0.05f, -1645.0f),
                        // Dead-straight Nattika 10-Lane Toll Plaza + 92m North & South Cosine Flares (X = -2536.0, Z = -1680..-2010)
                        Vec3(cxNat, 0.05f, -1680.0f),
                        Vec3(cxNat, 0.05f, -1715.0f),
                        Vec3(cxNat, 0.05f, -1745.0f),
                        Vec3(cxNat, 0.05f, -1780.0f),
                        Vec3(cxNat, 0.05f, -1822.0f),
                        Vec3(cxNat, 0.05f, -1850.0f),
                        Vec3(cxNat, 0.05f, -1878.0f),
                        Vec3(cxNat, 0.05f, -1920.0f),
                        Vec3(cxNat, 0.05f, -1960.0f),
                        Vec3(cxNat, 0.05f, -1990.0f),
                        Vec3(cxNat, 0.05f, -2020.0f),
                        Vec3(-2533.0f, 0.05f, -2050.0f),
                        Vec3(-2514.0f, 0.05f, -2085.0f),
                        // Smooth 295m curve into dead-straight Triprayar NH 66 Terminus & Canoli Bridge alignment (X = -2220.0)
                        Vec3(-2478.0f, 0.05f, -2125.0f),
                        Vec3(-2415.0f, 0.05f, -2185.0f),
                        Vec3(-2335.0f, 0.05f, -2250.0f),
                        Vec3(-2270.0f, 0.05f, -2296.0f),
                        Vec3(-2234.0f, 0.05f, -2330.0f),
                        Vec3(-2221.0f, 0.05f, -2362.0f),
                        Vec3(-2220.0f, 0.05f, -2390.0f),
                        Vec3(-2220.0f, 0.05f, -2420.0f),
                        Vec3(-2220.0f, 0.05f, -2445.0f),
                        Vec3(-2220.0f, 0.05f, -2470.0f)
                    )
                    val nh66Smoothed = engineerHighwaySpline(nh66EngineeredControlPts, closed = false)
                    val dense = ArrayList<Vec3>(nh66Smoothed.size + 180)
                    for (k in 0 until nh66Smoothed.size) {
                        val a = nh66Smoothed[k]
                        dense.add(a)
                        if (k < nh66Smoothed.size - 1) {
                            val b = nh66Smoothed[k + 1]
                            val midZ = (a.z + b.z) * 0.5f
                            val midX = (a.x + b.x) * 0.5f
                            val inChettuva = midZ in 0f..425f
                            val inNattikaFlare = midZ in -2060f..-1640f
                            val inTriprayar = midZ <= -2230f
                            val inChavakkadStand = midX in -4420f..-4200f
                            val maxStep = when {
                                inChavakkadStand -> 5.0f
                                inTriprayar -> 5.5f
                                inNattikaFlare -> 6.0f
                                inChettuva -> 7.5f
                                else -> 999f
                            }
                            val segLen = hypot(b.x - a.x, b.z - a.z)
                            if (segLen > maxStep + 0.4f) {
                                val sub = kotlin.math.ceil(segLen / maxStep).toInt().coerceIn(2, 24)
                                for (s in 1 until sub) {
                                    dense.add(lerp(a, b, s.toFloat() / sub.toFloat()))
                                }
                            }
                        }
                    }
                    dense.map { pt ->
                        val z = pt.z
                        val alignedX = when {
                            z in 30.0f..395.0f -> cxChet
                            z > 395.0f && z <= 425.0f -> {
                                val u = ((425.0f - z) / 30.0f).coerceIn(0f, 1f)
                                val w = u * u * (3f - 2f * u)
                                pt.x + (cxChet - pt.x) * w
                            }
                            z >= 0.0f && z < 30.0f -> {
                                val u = (z / 30.0f).coerceIn(0f, 1f)
                                val w = u * u * (3f - 2f * u)
                                pt.x + (cxChet - pt.x) * w
                            }
                            z in -1985.0f..-1715.0f -> cxNat
                            z > -1715.0f && z <= -1680.0f -> {
                                val u = ((-1680.0f - z) / 35.0f).coerceIn(0f, 1f)
                                val w = u * u * (3f - 2f * u)
                                pt.x + (cxNat - pt.x) * w
                            }
                            z >= -2020.0f && z < -1985.0f -> {
                                val u = ((z - (-2020.0f)) / 35.0f).coerceIn(0f, 1f)
                                val w = u * u * (3f - 2f * u)
                                pt.x + (cxNat - pt.x) * w
                            }
                            z <= -2400.0f -> -2220.0f
                            z < -2365.0f -> {
                                val u = ((-2365.0f - z) / 35.0f).coerceIn(0f, 1f)
                                val w = u * u * (3f - 2f * u)
                                pt.x + (-2220.0f - pt.x) * w
                            }
                            else -> pt.x
                        }
                        Vec3(alignedX, ShoranurRailwaySystem.computeRoadSurfaceY(alignedX, z) - 0.01f, z)
                    }
                } else if (id == "ROAD_SAKTHAN_TO_SWARAJ") {
                    // Keep the South Exit gate throat (z >= -191.0m) aligned at X = 26.5m and smoothly blend into the curve over [-197.5, -191.0]
                    var inExitThroat = true
                    pts.map { pt ->
                        if (inExitThroat) {
                            if (pt.z >= -191.0f && pt.x < 29.0f) {
                                Vec3(26.5f, pt.y, pt.z)
                            } else if (pt.z >= -197.5f && pt.x < 29.0f) {
                                val u = ((-191.0f - pt.z) / 6.5f).coerceIn(0f, 1f)
                                val s = 0.5f - 0.5f * kotlin.math.cos(u * kotlin.math.PI.toFloat())
                                Vec3(26.5f * (1f - s) + pt.x * s, pt.y, pt.z)
                            } else {
                                inExitThroat = false
                                pt
                            }
                        } else {
                            pt
                        }
                    }
                } else {
                    pts
                }
            }.toMutableList()
            specs.add(
                MutableRoadSpec(
                    idx = i,
                    id = id,
                    name = name,
                    roadType = roadType,
                    widthM = widthM,
                    lanes = lanes,
                    divided = divided,
                    closedLoop = closedLoop,
                    oneWayClockwise = oneWayClockwise,
                    realDist = realDist,
                    steps = steps,
                    smoothedPts = engineered,
                    baseFrames = mutableListOf(),
                    priority = roadPriority(id),
                    roadClass = roadClass
                )
            )
        }

        // Ensure Thrissur Railway Station (TCR) has a connected drivable arterial road (ROAD_STATION_ROAD)
        // linking M.O. Road / Sakthan Entry Slip Road (X = 7.0m, Z = -121.0m) directly past the
        // Thrissur Central Railway Station Forecourt (X = -18.65m, Z = -115m..-60m) to Swaraj Round South-West (-18.653m, -30.398m)
        if (specs.none { it.id == "ROAD_STATION_ROAD" }) {
            val stationRawPts = listOf(
                Vec3(7.0f, 0.05f, -121.0f),
                Vec3(1.0f, 0.05f, -121.0f),
                Vec3(-5.5f, 0.05f, -121.0f),
                Vec3(-12.0f, 0.05f, -120.2f),
                Vec3(-16.8f, 0.05f, -117.0f),
                Vec3(-18.65f, 0.05f, -111.5f),
                Vec3(-18.65f, 0.05f, -105.0f),
                Vec3(-18.65f, 0.05f, -97.0f),
                Vec3(-18.65f, 0.05f, -88.0f),
                Vec3(-18.65f, 0.05f, -78.0f),
                Vec3(-18.65f, 0.05f, -68.0f),
                Vec3(-18.65f, 0.05f, -58.0f),
                Vec3(-18.65f, 0.05f, -51.0f),
                Vec3(-18.65f, 0.05f, -44.313f)
            )
            val stationEngineered = engineerHighwaySpline(stationRawPts, closed = false).toMutableList()
            specs.add(
                MutableRoadSpec(
                    idx = specs.size,
                    id = "ROAD_STATION_ROAD",
                    name = "M.O. Road Link - Thrissur Railway Station (TCR) - Swaraj Round West",
                    roadType = "city_arterial",
                    widthM = 10.5f,
                    lanes = 2,
                    divided = false,
                    closedLoop = false,
                    oneWayClockwise = false,
                    realDist = 640.0f,
                    steps = listOf(
                        "Railway Station Link Road",
                        "Thrissur Central Railway Station (TCR)",
                        "Diwanji Corner",
                        "Kuruppam Road (Swaraj Round South-West)"
                    ),
                    smoothedPts = stationEngineered,
                    baseFrames = mutableListOf(),
                    priority = roadPriority("ROAD_STATION_ROAD")
                )
            )
        }

        // Thrissur - Wadakkanchery - Shoranur Highway (SH 22) with elevated Wadakkanchery Railway Overbridge (ROB)
        // Branches East off ROAD_SWARAJ_TO_VADAKKE south of Vadakke Stand, clears Vadakke Stand by 18m+,
        // crosses directly OVER the 2-track Southern Railway corridor at Wadakkanchery ROB (X=92, Z=1520..1840, Y=7.40m),
        // and continues into Shoranur Town (X=100, Z=2960..3370) serving Shoranur Bus Terminal & Shoranur Junction Station.
        if (specs.none { it.id == "ROAD_THRISSUR_TO_SHORANUR" }) {
            val sh22RawPts = listOf(
                Vec3(-12.0f, 0.05f, 162.0f),
                Vec3(4.0f, 0.05f, 167.5f),
                Vec3(17.5f, 0.05f, 177.5f),
                Vec3(24.8f, 0.05f, 195.0f),
                Vec3(26.0f, 0.05f, 232.0f),
                Vec3(26.0f, 0.05f, 272.0f),
                Vec3(29.0f, 0.05f, 355.0f),
                Vec3(35.0f, 0.05f, 445.0f),
                Vec3(43.0f, 0.05f, 545.0f),
                Vec3(52.0f, 0.05f, 680.0f),
                Vec3(62.0f, 0.05f, 840.0f),
                Vec3(72.0f, 0.05f, 1000.0f),
                Vec3(80.0f, 0.05f, 1180.0f),
                Vec3(87.0f, 0.05f, 1340.0f),
                Vec3(91.0f, 0.05f, 1455.0f),
                Vec3(92.0f, 0.05f, 1500.0f),
                // Dense straight points across Wadakkanchery ROB (Z = 1520 .. 1840, X = 92.0)
                Vec3(92.0f, 0.05f, 1520.0f),
                Vec3(92.0f, 0.05f, 1542.0f),
                Vec3(92.0f, 0.05f, 1564.0f),
                Vec3(92.0f, 0.05f, 1586.0f),
                Vec3(92.0f, 0.05f, 1608.0f),
                Vec3(92.0f, 0.05f, 1630.0f),
                Vec3(92.0f, 0.05f, 1655.0f),
                Vec3(92.0f, 0.05f, 1680.0f),
                Vec3(92.0f, 0.05f, 1705.0f),
                Vec3(92.0f, 0.05f, 1730.0f),
                Vec3(92.0f, 0.05f, 1752.0f),
                Vec3(92.0f, 0.05f, 1774.0f),
                Vec3(92.0f, 0.05f, 1796.0f),
                Vec3(92.0f, 0.05f, 1818.0f),
                Vec3(92.0f, 0.05f, 1840.0f),
                // Wadakkanchery Town, Mullurkara, Cheruthuruthy -> Bharathappuzha Dual Bridges (X = 100.0, Z = 2630..2950) -> Shoranur
                Vec3(92.0f, 0.05f, 1875.0f),
                Vec3(92.0f, 0.05f, 1930.0f),
                Vec3(92.5f, 0.05f, 2000.0f),
                Vec3(94.0f, 0.05f, 2140.0f),
                Vec3(95.5f, 0.05f, 2320.0f),
                Vec3(97.5f, 0.05f, 2480.0f),
                Vec3(99.4f, 0.05f, 2575.0f),
                Vec3(100.0f, 0.05f, 2610.0f),
                // Dense dead-straight vertices across Bharathappuzha Modern Roadway Bridge (Z = 2630..2950, X = 100.0)
                Vec3(100.0f, 0.05f, 2630.0f),
                Vec3(100.0f, 0.05f, 2650.0f),
                Vec3(100.0f, 0.05f, 2670.0f),
                Vec3(100.0f, 0.05f, 2690.0f),
                Vec3(100.0f, 0.05f, 2720.0f),
                Vec3(100.0f, 0.05f, 2755.0f),
                Vec3(100.0f, 0.05f, 2790.0f),
                Vec3(100.0f, 0.05f, 2825.0f),
                Vec3(100.0f, 0.05f, 2860.0f),
                Vec3(100.0f, 0.05f, 2890.0f),
                Vec3(100.0f, 0.05f, 2910.0f),
                Vec3(100.0f, 0.05f, 2930.0f),
                Vec3(100.0f, 0.05f, 2950.0f),
                Vec3(100.0f, 0.05f, 2975.0f),
                Vec3(100.0f, 0.05f, 3010.0f),
                Vec3(100.0f, 0.05f, 3044.0f),
                Vec3(100.0f, 0.05f, 3075.0f),
                Vec3(100.0f, 0.05f, 3106.0f),
                Vec3(100.0f, 0.05f, 3152.0f),
                Vec3(100.0f, 0.05f, 3198.0f),
                Vec3(100.0f, 0.05f, 3235.0f),
                Vec3(100.0f, 0.05f, 3272.0f),
                Vec3(100.0f, 0.05f, 3325.0f),
                Vec3(100.0f, 0.05f, 3375.0f)
            )
            val sh22Engineered = engineerHighwaySpline(sh22RawPts, closed = false).let { pts ->
                // Densify Bharathappuzha bridge ramps to <= 7.5m step & lock straight on X = 100.0f
                val dense = ArrayList<Vec3>(pts.size + 48)
                for (k in 0 until pts.size) {
                    val a = pts[k]
                    dense.add(a)
                    if (k < pts.size - 1) {
                        val b = pts[k + 1]
                        val midZ = (a.z + b.z) * 0.5f
                        if (midZ in 2615f..3380f) {
                            val stepLimit = if (midZ >= 2965f) 5.0f else 7.5f
                            val segLen = hypot(b.x - a.x, b.z - a.z)
                            if (segLen > stepLimit + 0.3f) {
                                val sub = kotlin.math.ceil(segLen / stepLimit).toInt().coerceIn(2, 16)
                                for (s in 1 until sub) {
                                    dense.add(lerp(a, b, s.toFloat() / sub.toFloat()))
                                }
                            }
                        }
                    }
                }
                dense.map { pt ->
                    val ax = if (pt.z >= 2615f) Zone4KoleRailHeritageRenderer.BHARATHAPPUZHA_CENTER_X else pt.x
                    Vec3(ax, ShoranurRailwaySystem.computeRoadSurfaceY(ax, pt.z) - 0.01f, pt.z)
                }
            }.toMutableList()
            specs.add(
                MutableRoadSpec(
                    idx = specs.size,
                    id = "ROAD_THRISSUR_TO_SHORANUR",
                    name = "SH 22 • Thrissur - Wadakkanchery ROB - Shoranur Highway",
                    roadType = "state_highway",
                    widthM = 11.2f,
                    lanes = 2,
                    divided = false,
                    closedLoop = false,
                    oneWayClockwise = false,
                    realDist = 33500.0f,
                    steps = listOf(
                        "Shoranur Road (SH 22) - Viyyur",
                        "Athani & Mulagunnathukavu",
                        "Wadakkanchery Railway Overbridge (ROB)",
                        "Wadakkanchery Town & Mullurkara",
                        "Cheruthuruthy - Shoranur Bus Terminal & Junction"
                    ),
                    smoothedPts = sh22Engineered,
                    baseFrames = mutableListOf(),
                    priority = roadPriority("ROAD_THRISSUR_TO_SHORANUR")
                )
            )
        }

        // Shoranur Bus Terminal South ENTRY & North EXIT Gate Access Roads (East of SH 22)
        if (specs.none { it.id == "ROAD_SHORANUR_TERMINAL_ENTRY" }) {
            val pts = engineerHighwaySpline(
                listOf(
                    Vec3(100.0f, 0.05f, 3044.0f),
                    Vec3(109.0f, 0.05f, 3044.0f),
                    Vec3(117.0f, 0.05f, 3044.0f),
                    Vec3(121.0f, 0.05f, 3044.0f),
                    Vec3(126.0f, 0.05f, 3044.0f)
                ),
                closed = false
            ).toMutableList()
            specs.add(
                MutableRoadSpec(
                    idx = specs.size,
                    id = "ROAD_SHORANUR_TERMINAL_ENTRY",
                    name = "Shoranur Bus Terminal • South Entry Gate",
                    roadType = "city_arterial",
                    widthM = 8.00f,
                    lanes = 1,
                    divided = false,
                    closedLoop = false,
                    oneWayClockwise = false,
                    realDist = 180.0f,
                    steps = listOf("SH 22 Shoranur", "Shoranur Bus Terminal Entry Gate"),
                    smoothedPts = pts,
                    baseFrames = mutableListOf(),
                    priority = roadPriority("ROAD_SHORANUR_TERMINAL_ENTRY")
                )
            )
        }

        if (specs.none { it.id == "ROAD_SHORANUR_TERMINAL_EXIT" }) {
            val pts = engineerHighwaySpline(
                listOf(
                    Vec3(126.0f, 0.05f, 3106.0f),
                    Vec3(121.0f, 0.05f, 3106.0f),
                    Vec3(117.0f, 0.05f, 3106.0f),
                    Vec3(109.0f, 0.05f, 3106.0f),
                    Vec3(100.0f, 0.05f, 3106.0f)
                ),
                closed = false
            ).toMutableList()
            specs.add(
                MutableRoadSpec(
                    idx = specs.size,
                    id = "ROAD_SHORANUR_TERMINAL_EXIT",
                    name = "Shoranur Bus Terminal • North Exit Gate",
                    roadType = "city_arterial",
                    widthM = 8.00f,
                    lanes = 1,
                    divided = false,
                    closedLoop = false,
                    oneWayClockwise = false,
                    realDist = 180.0f,
                    steps = listOf("Shoranur Bus Terminal Exit Gate", "SH 22 Shoranur"),
                    smoothedPts = pts,
                    baseFrames = mutableListOf(),
                    priority = roadPriority("ROAD_SHORANUR_TERMINAL_EXIT")
                )
            )
        }

        // Shoranur Junction Railway Station (SRR) South ENTRY & North EXIT Gate Access Roads (West of SH 22)
        if (specs.none { it.id == "ROAD_SHORANUR_STATION_ENTRY" }) {
            val pts = engineerHighwaySpline(
                listOf(
                    Vec3(100.0f, 0.05f, 3198.0f),
                    Vec3(91.0f, 0.05f, 3198.0f),
                    Vec3(82.0f, 0.05f, 3198.0f),
                    Vec3(74.0f, 0.05f, 3198.0f),
                    Vec3(64.0f, 0.05f, 3198.0f)
                ),
                closed = false
            ).toMutableList()
            specs.add(
                MutableRoadSpec(
                    idx = specs.size,
                    id = "ROAD_SHORANUR_STATION_ENTRY",
                    name = "Shoranur Junction Station (SRR) • Entry Gate",
                    roadType = "city_arterial",
                    widthM = 5.50f,
                    lanes = 1,
                    divided = false,
                    closedLoop = false,
                    oneWayClockwise = false,
                    realDist = 180.0f,
                    steps = listOf("SH 22 Shoranur", "Shoranur Junction Railway Station Entry"),
                    smoothedPts = pts,
                    baseFrames = mutableListOf(),
                    priority = roadPriority("ROAD_SHORANUR_STATION_ENTRY")
                )
            )
        }

        if (specs.none { it.id == "ROAD_SHORANUR_STATION_EXIT" }) {
            val pts = engineerHighwaySpline(
                listOf(
                    Vec3(64.0f, 0.05f, 3272.0f),
                    Vec3(74.0f, 0.05f, 3272.0f),
                    Vec3(82.0f, 0.05f, 3272.0f),
                    Vec3(91.0f, 0.05f, 3272.0f),
                    Vec3(100.0f, 0.05f, 3272.0f)
                ),
                closed = false
            ).toMutableList()
            specs.add(
                MutableRoadSpec(
                    idx = specs.size,
                    id = "ROAD_SHORANUR_STATION_EXIT",
                    name = "Shoranur Junction Station (SRR) • Exit Gate",
                    roadType = "city_arterial",
                    widthM = 5.50f,
                    lanes = 1,
                    divided = false,
                    closedLoop = false,
                    oneWayClockwise = false,
                    realDist = 180.0f,
                    steps = listOf("Shoranur Junction Railway Station Exit", "SH 22 Shoranur"),
                    smoothedPts = pts,
                    baseFrames = mutableListOf(),
                    priority = roadPriority("ROAD_SHORANUR_STATION_EXIT")
                )
            )
        }

        // Dedicated physically separated ENTRY & EXIT one-way gate access roads for the 4 new District Bus Stands
        // Rule: 2 lanes (8.40m) when joining a 4-lane/6-lane highway; 1 lane (5.50m) when joining a 2-way 2-lane road!
        fun addTerminalAccessRoad(id: String, name: String, lanes: Int, widthM: Float, rawPts: List<Vec3>, steps: List<String>) {
            if (specs.any { it.id == id }) return
            val pts = engineerHighwaySpline(rawPts, closed = false).toMutableList()
            specs.add(
                MutableRoadSpec(
                    idx = specs.size,
                    id = id,
                    name = name,
                    roadType = "city_arterial",
                    widthM = widthM,
                    lanes = lanes,
                    divided = false,
                    closedLoop = false,
                    oneWayClockwise = false,
                    realDist = 160.0f,
                    steps = steps,
                    smoothedPts = pts,
                    baseFrames = mutableListOf(),
                    priority = roadPriority(id)
                )
            )
        }

        // 1. Triprayar Bus Stand (East of 6-lane NH 66 straight corridor -> 10.20m widened Entry & Exit)
        addTerminalAccessRoad(
            id = "ROAD_TRIPRAYAR_TERMINAL_ENTRY",
            name = "Triprayar Bus Stand • North Entry Gate",
            lanes = 2,
            widthM = 10.20f,
            rawPts = listOf(
                Vec3(-2220.0f, 0.05f, -2424.0f),
                Vec3(-2212.0f, 0.05f, -2424.0f),
                Vec3(-2202.0f, 0.05f, -2424.0f),
                Vec3(-2194.0f, 0.05f, -2424.0f),
                Vec3(-2188.0f, 0.05f, -2424.0f)
            ),
            steps = listOf("NH 66 Triprayar", "Triprayar Bus Stand Entry Gate")
        )
        addTerminalAccessRoad(
            id = "ROAD_TRIPRAYAR_TERMINAL_EXIT",
            name = "Triprayar Bus Stand • South Exit Gate",
            lanes = 2,
            widthM = 10.20f,
            rawPts = listOf(
                Vec3(-2188.0f, 0.05f, -2493.0f),
                Vec3(-2194.0f, 0.05f, -2493.0f),
                Vec3(-2202.0f, 0.05f, -2493.0f),
                Vec3(-2212.0f, 0.05f, -2493.0f),
                Vec3(-2220.0f, 0.05f, -2493.0f)
            ),
            steps = listOf("Triprayar Bus Stand Exit Gate", "NH 66 Triprayar Canoli Bridge")
        )

        // 2. Chavakkad Bus Stand (North-East of 6-lane NH 66 Coastal Road -> 10.20m widened Entry & Exit, R >= 21.8m)
        addTerminalAccessRoad(
            id = "ROAD_CHAVAKKAD_TERMINAL_ENTRY",
            name = "Chavakkad Bus Stand • West Entry Gate",
            lanes = 2,
            widthM = 10.20f,
            rawPts = listOf(
                Vec3(-4337.7f, 0.05f, 856.7f),
                Vec3(-4332.8f, 0.05f, 864.5f),
                Vec3(-4329.2f, 0.05f, 873.0f),
                Vec3(-4329.5f, 0.05f, 882.5f),
                Vec3(-4334.5f, 0.05f, 892.5f),
                Vec3(-4340.0f, 0.05f, 904.0f)
            ),
            steps = listOf("NH 66 Chavakkad", "Chavakkad Bus Stand Entry Gate")
        )
        addTerminalAccessRoad(
            id = "ROAD_CHAVAKKAD_TERMINAL_EXIT",
            name = "Chavakkad Bus Stand • East Exit Gate",
            lanes = 2,
            widthM = 10.20f,
            rawPts = listOf(
                Vec3(-4314.0f, 0.05f, 904.0f),
                Vec3(-4308.5f, 0.05f, 892.0f),
                Vec3(-4300.5f, 0.05f, 878.0f),
                Vec3(-4296.8f, 0.05f, 865.5f),
                Vec3(-4298.4f, 0.05f, 854.0f),
                Vec3(-4304.0f, 0.05f, 845.8f),
                Vec3(-4309.7f, 0.05f, 837.5f)
            ),
            steps = listOf("Chavakkad Bus Stand Exit Gate", "NH 66 Chavakkad")
        )

        // 3. Chalakudy Bus Stand (East of 6-lane NH 544 South -> 10.20m widened Entry & Exit)
        addTerminalAccessRoad(
            id = "ROAD_CHALAKUDY_TERMINAL_ENTRY",
            name = "Chalakudy Bus Stand • North Entry Gate",
            lanes = 2,
            widthM = 10.20f,
            rawPts = listOf(
                Vec3(2596.0f, 0.05f, -5294.0f),
                Vec3(2605.0f, 0.05f, -5294.0f),
                Vec3(2614.0f, 0.05f, -5294.0f),
                Vec3(2620.0f, 0.05f, -5294.0f),
                Vec3(2626.0f, 0.05f, -5294.0f)
            ),
            steps = listOf("NH 544 Chalakudy South", "Chalakudy Bus Stand Entry Gate")
        )
        addTerminalAccessRoad(
            id = "ROAD_CHALAKUDY_TERMINAL_EXIT",
            name = "Chalakudy Bus Stand • South Exit Gate",
            lanes = 2,
            widthM = 10.20f,
            rawPts = listOf(
                Vec3(2626.0f, 0.05f, -5363.0f),
                Vec3(2620.0f, 0.05f, -5363.0f),
                Vec3(2614.0f, 0.05f, -5363.0f),
                Vec3(2605.0f, 0.05f, -5363.0f),
                Vec3(2596.0f, 0.05f, -5363.0f)
            ),
            steps = listOf("Chalakudy Bus Stand Exit Gate", "NH 544 Chalakudy")
        )

        // 4. Guruvayur Bus Stand (North of East Nada–Chavakkad Rd -> >=8.0m turning lane flaring to 10.20m at gate)
        addTerminalAccessRoad(
            id = "ROAD_GURUVAYUR_TERMINAL_ENTRY",
            name = "Guruvayur Bus Stand • East Gopuram Entry Gate",
            lanes = 1,
            widthM = 8.00f,
            rawPts = listOf(
                Vec3(-2688.0f, 0.05f, 1260.0f),
                Vec3(-2688.0f, 0.05f, 1268.0f),
                Vec3(-2688.0f, 0.05f, 1275.0f),
                Vec3(-2688.0f, 0.05f, 1280.0f),
                Vec3(-2688.0f, 0.05f, 1284.0f)
            ),
            steps = listOf("Guruvayur East Nada Road", "Guruvayur Bus Stand Entry Gate")
        )
        addTerminalAccessRoad(
            id = "ROAD_GURUVAYUR_TERMINAL_EXIT",
            name = "Guruvayur Bus Stand • West Pilgrim Exit Gate",
            lanes = 1,
            widthM = 8.00f,
            rawPts = listOf(
                Vec3(-2757.0f, 0.05f, 1284.0f),
                Vec3(-2757.0f, 0.05f, 1279.0f),
                Vec3(-2757.0f, 0.05f, 1274.0f),
                Vec3(-2757.0f, 0.05f, 1268.0f),
                Vec3(-2757.0f, 0.05f, 1260.0f)
            ),
            steps = listOf("Guruvayur Bus Stand Exit Gate", "Guruvayur–Chavakkad Road")
        )

        // ZONE 2: NH 544 East 6-Lane Divided Expressway (Mannuthy 4-Way Interchange -> Kuthiran West Approach)
        // Leaves Mannuthy (1050.30, 198.33) North-East into wide-open corridor (+37.8m..+440m clear of all existing roads)
        if (specs.none { it.id == "ROAD_NH544_MANNUTHY_TO_KUTHIRAN" }) {
            val nh544KuthiranPts = engineerHighwaySpline(
                listOf(
                    Vec3(1050.30f, 0.05f, 198.33f),
                    Vec3(1048.5f, 0.05f, 225.0f),
                    Vec3(1046.0f, 0.05f, 260.0f),
                    Vec3(1043.0f, 0.05f, 305.0f),
                    Vec3(1041.0f, 0.05f, 355.0f),
                    Vec3(1042.0f, 0.05f, 415.0f),
                    Vec3(1052.0f, 0.05f, 485.0f),
                    Vec3(1078.0f, 0.05f, 565.0f),
                    Vec3(1122.0f, 0.05f, 650.0f),
                    Vec3(1185.0f, 0.05f, 740.0f),
                    Vec3(1265.0f, 0.05f, 830.0f),
                    Vec3(1365.0f, 0.05f, 915.0f),
                    Vec3(1480.0f, 0.05f, 990.0f),
                    Vec3(1610.0f, 0.05f, 1055.0f),
                    Vec3(1745.0f, 0.05f, 1105.0f),
                    Vec3(1875.0f, 0.05f, 1134.0f),
                    Vec3(1918.0f, 0.05f, 1140.0f),
                    Vec3(1936.0f, 0.05f, 1140.0f),
                    Vec3(1950.0f, 0.05f, 1140.0f)
                ),
                closed = false
            ).toMutableList()
            specs.add(
                MutableRoadSpec(
                    idx = specs.size,
                    id = "ROAD_NH544_MANNUTHY_TO_KUTHIRAN",
                    name = "NH 544 • Mannuthy 4-Way Flyover to Kuthiran Tunnel (6-Lane)",
                    roadType = "national_highway",
                    widthM = typeA.baseWidthM,
                    lanes = 6,
                    divided = true,
                    closedLoop = false,
                    oneWayClockwise = false,
                    realDist = 14200.0f,
                    steps = listOf(
                        "Mannuthy 4-Way Elevated Flyover • NH 544",
                        "NH 544 6-Lane Expressway • Pattikkad",
                        "Western Ghats Approach • Kuthiran Mala",
                        "Kuthiran Twin-Tube Tunnel West Portal"
                    ),
                    smoothedPts = nh544KuthiranPts,
                    baseFrames = mutableListOf(),
                    priority = roadPriority("ROAD_NH544_MANNUTHY_TO_KUTHIRAN")
                )
            )
        }

        // ZONE 2: Kuthiran Twin-Tube Tunnel — Left Tube (44m separation, curves in from valley then straightens into 12m arch!)
        if (specs.none { it.id == "ROAD_NH544_KUTHIRAN_LEFT_TUBE" }) {
            val leftTubePts = buildKuthiranTubeCenterline(1f)
            specs.add(
                MutableRoadSpec(
                    idx = specs.size,
                    id = "ROAD_NH544_KUTHIRAN_LEFT_TUBE",
                    name = "Kuthiran Tunnel • Left Tube (955m • 3-Lane Eastbound)",
                    roadType = "national_highway",
                    widthM = 12.0f,
                    lanes = 3,
                    divided = false,
                    closedLoop = false,
                    oneWayClockwise = false,
                    realDist = 1300.0f,
                    steps = listOf(
                        "Kuthiran West Portal Approach",
                        "Kuthiran Twin Tunnel • Left Tube (955m)",
                        "Kuthiran East Portal • Palakkad Side"
                    ),
                    smoothedPts = leftTubePts,
                    baseFrames = mutableListOf(),
                    priority = roadPriority("ROAD_NH544_KUTHIRAN_LEFT_TUBE")
                )
            )
        }

        // ZONE 2: Kuthiran Twin-Tube Tunnel — Right Tube (44m separation, curves in from valley then straightens into 12m arch!)
        if (specs.none { it.id == "ROAD_NH544_KUTHIRAN_RIGHT_TUBE" }) {
            val rightTubePts = buildKuthiranTubeCenterline(-1f)
            specs.add(
                MutableRoadSpec(
                    idx = specs.size,
                    id = "ROAD_NH544_KUTHIRAN_RIGHT_TUBE",
                    name = "Kuthiran Tunnel • Right Tube (944m • 3-Lane Westbound)",
                    roadType = "national_highway",
                    widthM = 12.0f,
                    lanes = 3,
                    divided = false,
                    closedLoop = false,
                    oneWayClockwise = false,
                    realDist = 1300.0f,
                    steps = listOf(
                        "Kuthiran West Portal Exit",
                        "Kuthiran Twin Tunnel • Right Tube (944m)",
                        "Kuthiran East Portal Approach"
                    ),
                    smoothedPts = rightTubePts,
                    baseFrames = mutableListOf(),
                    priority = roadPriority("ROAD_NH544_KUTHIRAN_RIGHT_TUBE")
                )
            )
        }

        // ZONE 2: NH 544 East Continuation past Kuthiran East Portal toward Wadakkenchery / Palakkad
        if (specs.none { it.id == "ROAD_NH544_KUTHIRAN_EAST_PALAKKAD" }) {
            val eastPalakkadPts = engineerHighwaySpline(
                listOf(
                    Vec3(3325.0f, 0.05f, 1140.0f),
                    Vec3(3345.0f, 0.05f, 1140.0f),
                    Vec3(3385.0f, 0.05f, 1140.0f),
                    Vec3(3460.0f, 0.05f, 1140.0f),
                    Vec3(3560.0f, 0.05f, 1140.0f),
                    Vec3(3660.0f, 0.05f, 1140.0f)
                ),
                closed = false
            ).toMutableList()
            specs.add(
                MutableRoadSpec(
                    idx = specs.size,
                    id = "ROAD_NH544_KUTHIRAN_EAST_PALAKKAD",
                    name = "NH 544 • Kuthiran East to Palakkad 6-Lane Expressway",
                    roadType = "national_highway",
                    widthM = typeA.baseWidthM,
                    lanes = 6,
                    divided = true,
                    closedLoop = false,
                    oneWayClockwise = false,
                    realDist = 3800.0f,
                    steps = listOf(
                        "Kuthiran East Portal • NH 544",
                        "NH 544 6-Lane Expressway • Toward Palakkad"
                    ),
                    smoothedPts = eastPalakkadPts,
                    baseFrames = mutableListOf(),
                    priority = roadPriority("ROAD_NH544_KUTHIRAN_EAST_PALAKKAD")
                )
            )
        }

        // ZONE 2: Peechi Dam Bus Stand & Viewpoint Walled Compound — South ENTRY & North EXIT Gate Access Roads
        // Branch smoothly off ROAD_MANNUTHY_TO_PEECHI_DAM near (3386.45, 120.18) into West Compound Wall (X = 3412.0)
        if (specs.none { it.id == "ROAD_PEECHI_DAM_ENTRY" }) {
            val pts = engineerHighwaySpline(
                listOf(
                    Vec3(3386.45f, 0.05f, 120.18f),
                    Vec3(3393.5f, 0.05f, 111.5f),
                    Vec3(3400.5f, 0.05f, 102.5f),
                    Vec3(3406.5f, 0.05f, 98.5f),
                    Vec3(3412.0f, 0.05f, 98.0f),
                    Vec3(3420.0f, 0.05f, 98.0f),
                    Vec3(3428.0f, 0.05f, 98.0f)
                ),
                closed = false
            ).toMutableList()
            specs.add(
                MutableRoadSpec(
                    idx = specs.size,
                    id = "ROAD_PEECHI_DAM_ENTRY",
                    name = "Peechi Dam Bus Stand • South Entry Gate",
                    roadType = "city_arterial",
                    widthM = 5.50f,
                    lanes = 1,
                    divided = false,
                    closedLoop = false,
                    oneWayClockwise = false,
                    realDist = 140.0f,
                    steps = listOf("SH 51 Peechi Road", "Peechi Dam Entry Gate & Bus Bays"),
                    smoothedPts = pts,
                    baseFrames = mutableListOf(),
                    priority = roadPriority("ROAD_PEECHI_DAM_ENTRY")
                )
            )
        }

        if (specs.none { it.id == "ROAD_PEECHI_DAM_EXIT" }) {
            val pts = engineerHighwaySpline(
                listOf(
                    Vec3(3428.0f, 0.05f, 152.0f),
                    Vec3(3420.0f, 0.05f, 152.0f),
                    Vec3(3412.0f, 0.05f, 152.0f),
                    Vec3(3403.5f, 0.05f, 151.0f),
                    Vec3(3394.5f, 0.05f, 146.5f),
                    Vec3(3388.5f, 0.05f, 137.5f),
                    Vec3(3386.2f, 0.05f, 128.5f),
                    Vec3(3386.45f, 0.05f, 120.18f)
                ),
                closed = false
            ).toMutableList()
            specs.add(
                MutableRoadSpec(
                    idx = specs.size,
                    id = "ROAD_PEECHI_DAM_EXIT",
                    name = "Peechi Dam Bus Stand • North Exit Gate",
                    roadType = "city_arterial",
                    widthM = 5.50f,
                    lanes = 1,
                    divided = false,
                    closedLoop = false,
                    oneWayClockwise = false,
                    realDist = 140.0f,
                    steps = listOf("Peechi Dam Exit Gate", "SH 51 Peechi Road -> Mannuthy"),
                    smoothedPts = pts,
                    baseFrames = mutableListOf(),
                    priority = roadPriority("ROAD_PEECHI_DAM_EXIT")
                )
            )
        }

        // ZONE 3: NH 544 South 4-Lane Divided Highway Continuation
        // Paliakkara Toll Plaza South (999.5, -1890.0) -> Puthukkad & Kurumali River Bridge (1366.0, -2180..-2320)
        // -> Kodakara Junction (2016.0, -3437.0) -> 280m Chalakudy River Bridge (2596.0, -4900..-5180) -> Chalakudy South Terminus
        if (specs.none { it.id == "ROAD_NH544_PALIYEKKARA_TO_CHALAKUDY" }) {
            val z3RawPts = listOf(
                // Dead-straight continuation across Paliyekkara South S-curve flare (999.5, -1890..-1935)
                Vec3(999.5f, 0.05f, -1890.0f),
                Vec3(999.5f, 0.05f, -1912.0f),
                Vec3(999.5f, 0.05f, -1935.0f),
                Vec3(1022.0f, 0.05f, -1968.0f),
                Vec3(1075.0f, 0.05f, -2002.0f),
                Vec3(1155.0f, 0.05f, -2030.0f),
                Vec3(1245.0f, 0.05f, -2054.0f),
                Vec3(1320.0f, 0.05f, -2074.0f),
                Vec3(1356.0f, 0.05f, -2088.0f),
                // Straight North-South alignment across Kurumali River Bridge (X = 1366.0, Z = -2100..-2400)
                Vec3(1366.0f, 0.05f, -2100.0f),
                Vec3(1366.0f, 0.05f, -2120.0f),
                Vec3(1366.0f, 0.05f, -2140.0f),
                Vec3(1366.0f, 0.05f, -2160.0f),
                Vec3(1366.0f, 0.05f, -2180.0f),
                Vec3(1366.0f, 0.05f, -2215.0f),
                Vec3(1366.0f, 0.05f, -2250.0f),
                Vec3(1366.0f, 0.05f, -2285.0f),
                Vec3(1366.0f, 0.05f, -2320.0f),
                Vec3(1366.0f, 0.05f, -2340.0f),
                Vec3(1366.0f, 0.05f, -2360.0f),
                Vec3(1366.0f, 0.05f, -2380.0f),
                Vec3(1366.0f, 0.05f, -2400.0f),
                // Puthukkad -> Nellayi -> Kodakara Junction (2016.0, -3437.0)
                Vec3(1395.0f, 0.05f, -2465.0f),
                Vec3(1475.0f, 0.05f, -2585.0f),
                Vec3(1575.0f, 0.05f, -2745.0f),
                Vec3(1685.0f, 0.05f, -2920.0f),
                Vec3(1805.0f, 0.05f, -3110.0f),
                Vec3(1920.0f, 0.05f, -3290.0f),
                Vec3(2016.0f, 0.05f, -3437.0f),
                // Kodakara -> Perambra -> Potta -> Chalakudy North Approach
                Vec3(2125.0f, 0.05f, -3640.0f),
                Vec3(2240.0f, 0.05f, -3870.0f),
                Vec3(2355.0f, 0.05f, -4120.0f),
                Vec3(2460.0f, 0.05f, -4380.0f),
                Vec3(2540.0f, 0.05f, -4610.0f),
                Vec3(2588.0f, 0.05f, -4765.0f),
                // Straight North-South alignment across 280m Chalakudy River Bridge (X = 2596.0, Z = -4815..-5265)
                Vec3(2596.0f, 0.05f, -4815.0f),
                Vec3(2596.0f, 0.05f, -4840.0f),
                Vec3(2596.0f, 0.05f, -4860.0f),
                Vec3(2596.0f, 0.05f, -4880.0f),
                Vec3(2596.0f, 0.05f, -4900.0f),
                Vec3(2596.0f, 0.05f, -4945.0f),
                Vec3(2596.0f, 0.05f, -4990.0f),
                Vec3(2596.0f, 0.05f, -5040.0f),
                Vec3(2596.0f, 0.05f, -5090.0f),
                Vec3(2596.0f, 0.05f, -5135.0f),
                Vec3(2596.0f, 0.05f, -5180.0f),
                Vec3(2596.0f, 0.05f, -5200.0f),
                Vec3(2596.0f, 0.05f, -5220.0f),
                Vec3(2596.0f, 0.05f, -5240.0f),
                Vec3(2596.0f, 0.05f, -5265.0f),
                // Chalakudy South Bus Bay & Highway Terminus
                Vec3(2596.0f, 0.05f, -5300.0f),
                Vec3(2596.0f, 0.05f, -5350.0f),
                Vec3(2596.0f, 0.05f, -5398.0f)
            )
            val z3Smoothed = engineerHighwaySpline(z3RawPts, closed = false)
            // Densify bridge ramps & straight-lock X onto Paliyekkara South (999.5), Kurumali Bridge (1366.0),
            // and Chalakudy Bridge (2596.0) so spline smoothing NEVER pulls the road deck sideways off a bridge
            // and cosine ramp elevations match 3D bridge walkways & central New Jersey dividers to < 5mm!
            val z3Dense = ArrayList<Vec3>(z3Smoothed.size + 160)
            for (k in 0 until z3Smoothed.size) {
                val a = z3Smoothed[k]
                z3Dense.add(a)
                if (k < z3Smoothed.size - 1) {
                    val b = z3Smoothed[k + 1]
                    val midZ = (a.z + b.z) * 0.5f
                    val inTollSouthFlare = midZ >= -1965f
                    val inBridgeZone = midZ in -2460f..-2045f || midZ <= -4750f
                    val maxStep = if (inTollSouthFlare) 6.0f else if (inBridgeZone) 8.0f else 999f
                    val segLen = hypot(b.x - a.x, b.z - a.z)
                    if (segLen > maxStep + 0.4f) {
                        val sub = kotlin.math.ceil(segLen / maxStep).toInt().coerceIn(2, 24)
                        for (s in 1 until sub) {
                            z3Dense.add(lerp(a, b, s.toFloat() / sub.toFloat()))
                        }
                    }
                }
            }
            val z3Engineered = z3Dense.map { pt ->
                val z = pt.z
                val alignedX = when {
                    // Dead-straight Paliyekkara South Flare (X = 999.5f across -1890..-1932, smooth blend to -1982)
                    z >= -1932.0f -> 999.5f
                    z > -1982.0f -> {
                        val u = ((z - (-1982.0f)) / 50.0f).coerceIn(0f, 1f)
                        val w = u * u * (3f - 2f * u)
                        pt.x + (999.5f - pt.x) * w
                    }
                    // Dead-straight Kurumali River Bridge (X = 1366.0f across -2102..-2398, smooth lead-in/out)
                    z in -2398.0f..-2102.0f -> 1366.0f
                    z in -2102.0f..-2046.0f -> {
                        val u = ((-2046.0f - z) / 56.0f).coerceIn(0f, 1f)
                        val w = u * u * (3f - 2f * u)
                        pt.x + (1366.0f - pt.x) * w
                    }
                    z in -2458.0f..-2398.0f -> {
                        val u = ((z - (-2458.0f)) / 60.0f).coerceIn(0f, 1f)
                        val w = u * u * (3f - 2f * u)
                        pt.x + (1366.0f - pt.x) * w
                    }
                    // Dead-straight Chalakudy River Bridge + South Bus Bay (X = 2596.0f for Z <= -4822)
                    z <= -4822.0f -> 2596.0f
                    z < -4750.0f -> {
                        val u = ((-4750.0f - z) / 72.0f).coerceIn(0f, 1f)
                        val w = u * u * (3f - 2f * u)
                        pt.x + (2596.0f - pt.x) * w
                    }
                    else -> pt.x
                }
                Vec3(alignedX, ShoranurRailwaySystem.computeRoadSurfaceY(alignedX, z) - 0.01f, z)
            }.toMutableList()
            specs.add(
                MutableRoadSpec(
                    idx = specs.size,
                    id = "ROAD_NH544_PALIYEKKARA_TO_CHALAKUDY",
                    name = "NH 544 South • Paliakkara - Kurumali Bridge - Kodakara - Chalakudy Bridge",
                    roadType = "national_highway",
                    widthM = typeA.baseWidthM,
                    lanes = 6,
                    divided = true,
                    closedLoop = false,
                    oneWayClockwise = false,
                    realDist = 18500.0f,
                    steps = listOf(
                        "NH 544 South • Paliakkara Toll Plaza Exit",
                        "Puthukkad • Kurumali River Bridge",
                        "NH 544 4-Lane Highway • Nellayi & Kodakara Junction",
                        "NH 544 South • Perambra & Potta",
                        "Chalakudy River Bridge (280m) & Chalakudy South Terminus"
                    ),
                    smoothedPts = z3Engineered,
                    baseFrames = mutableListOf(),
                    priority = roadPriority("ROAD_NH544_PALIYEKKARA_TO_CHALAKUDY")
                )
            )
        }

        // Zone 4: SH 69 Thrissur (West Fort) - Punkunnam - Puzhakkal - Muthuvara Animated Railway Level Crossing -
        //         Amala Nagar - Mundur - Choondal - Guruvayur East Nada Junction!
        //         Connects seamlessly onto West Fort Junction (-266.09, -58.905) and Guruvayur South (-2666.0, 1196.0).
        if (specs.none { it.id == "ROAD_SH69_THRISSUR_MUTHUVARA_GURUVAYUR" }) {
            val sh69RawPts = listOf(
                Vec3(-266.09f, 0.05f, -58.905f),  // Exact West Fort 3-Way Junction node
                Vec3(-267.8f, 0.05f, -52.5f),
                Vec3(-269.6f, 0.05f, -45.5f),
                Vec3(-271.8f, 0.05f, -37.5f),
                Vec3(-274.5f, 0.05f, -28.0f),
                Vec3(-278.0f, 0.05f, -18.0f),
                Vec3(-296.0f, 0.05f, 45.0f),
                Vec3(-322.0f, 0.05f, 125.0f),     // Punkunnam West Avenue
                Vec3(-365.0f, 0.05f, 220.0f),
                Vec3(-428.0f, 0.05f, 315.0f),     // Puzhakkal Sobha City / Lulu stretch
                Vec3(-498.0f, 0.05f, 395.0f),
                Vec3(-544.0f, 0.05f, 445.0f),
                // Dead-straight North-South corridor across Muthuvara Animated Railway LC-14 (X = -560.0, Z = 610.0)
                Vec3(-560.0f, 0.05f, 480.0f),
                Vec3(-560.0f, 0.05f, 520.0f),
                Vec3(-560.0f, 0.05f, 560.0f),
                Vec3(-560.0f, 0.05f, 588.0f),
                Vec3(-560.0f, 0.05f, 610.0f),     // Exact Muthuvara LC-14 Rail Centerline
                Vec3(-560.0f, 0.05f, 632.0f),
                Vec3(-560.0f, 0.05f, 660.0f),
                Vec3(-560.0f, 0.05f, 700.0f),
                Vec3(-560.0f, 0.05f, 740.0f),
                // Smooth North-West sweep through Amala Nagar -> Peramangalam -> Mundur -> Choondal -> Guruvayur
                Vec3(-610.0f, 0.05f, 795.0f),
                Vec3(-730.0f, 0.05f, 845.0f),     // Amala Nagar
                Vec3(-920.0f, 0.05f, 895.0f),
                Vec3(-1160.0f, 0.05f, 940.0f),    // Peramangalam
                Vec3(-1440.0f, 0.05f, 985.0f),
                Vec3(-1740.0f, 0.05f, 1025.0f),   // Mundur
                Vec3(-2040.0f, 0.05f, 1068.0f),
                Vec3(-2310.0f, 0.05f, 1112.0f),   // Choondal
                Vec3(-2510.0f, 0.05f, 1154.0f),
                Vec3(-2612.0f, 0.05f, 1180.0f),
                Vec3(-2630.0f, 0.05f, 1185.0f),
                Vec3(-2642.0f, 0.05f, 1188.5f),
                Vec3(-2652.0f, 0.05f, 1191.5f),
                Vec3(-2660.0f, 0.05f, 1194.0f),
                Vec3(-2666.0f, 0.05f, 1196.0f)    // Clean T-Junction into Guruvayur East Nada Avenue (56m South of Temple!)
            )
            val lcX = Zone4KoleRailHeritageRenderer.MUTHUVARA_LC_X
            val sh69Engineered = engineerHighwaySpline(sh69RawPts, closed = false).map { pt ->
                val ax = when {
                    pt.x !in -585f..-540f -> pt.x
                    pt.z in 515f..675f -> lcX
                    pt.z in 475f..515f -> {
                        val u = ((pt.z - 475f) / 40f).coerceIn(0f, 1f)
                        val w = u * u * (3f - 2f * u)
                        pt.x + (lcX - pt.x) * w
                    }
                    pt.z in 675f..745f -> {
                        val u = ((745f - pt.z) / 70f).coerceIn(0f, 1f)
                        val w = u * u * (3f - 2f * u)
                        pt.x + (lcX - pt.x) * w
                    }
                    else -> pt.x
                }
                Vec3(ax, 0.05f, pt.z)
            }.toMutableList()
            specs.add(
                MutableRoadSpec(
                    idx = specs.size,
                    id = "ROAD_SH69_THRISSUR_MUTHUVARA_GURUVAYUR",
                    name = "SH 69 • Thrissur - Punkunnam - Muthuvara LC - Amala Nagar - Guruvayur",
                    roadType = "state_highway",
                    widthM = 12.0f,
                    lanes = 2,
                    divided = false,
                    closedLoop = false,
                    oneWayClockwise = false,
                    realDist = 27800.0f,
                    steps = listOf(
                        "West Fort Junction (SH 69 Start)",
                        "Punkunnam & Puzhakkal Highway",
                        "Muthuvara Animated Railway Level Crossing (LC-14)",
                        "Amala Nagar, Mundur & Choondal",
                        "Guruvayur East Nada & Bus Terminal Junction"
                    ),
                    smoothedPts = sh69Engineered,
                    baseFrames = mutableListOf(),
                    priority = roadPriority("ROAD_SH69_THRISSUR_MUTHUVARA_GURUVAYUR")
                )
            )
        }

        // Zone 5: NH 66 South Coastal Continuation (Triprayar -> Canoli Canal Bridge & Sree Rama Temple Ghat
        //         -> Mathilakam -> Kodungallur -> Monumental Kottapuram NW-3 Bridge -> Moothakunnam / Ernakulam Border)
        //         Welded seamlessly via continuationPairs onto ROAD_NH66_CHAVAKKAD_TO_TRIPRAYAR at (-2220.0, -2470.0)!
        if (specs.none { it.id == "ROAD_NH66_TRIPRAYAR_TO_KOTTAPURAM" }) {
            val z5RawPts = listOf(
                // Dead-straight continuation South from Triprayar Terminus across Canoli Canal Bridge (X = -2220.0, Z = -2470..-2775)
                Vec3(-2220.0f, 0.05f, -2470.0f),
                Vec3(-2220.0f, 0.05f, -2505.0f),
                Vec3(-2220.0f, 0.05f, -2540.0f),
                Vec3(-2220.0f, 0.05f, -2565.0f),
                Vec3(-2220.0f, 0.05f, -2590.0f),
                Vec3(-2220.0f, 0.05f, -2615.0f),
                Vec3(-2220.0f, 0.05f, -2640.0f),
                Vec3(-2220.0f, 0.05f, -2660.0f),
                Vec3(-2220.0f, 0.05f, -2685.0f),
                Vec3(-2220.0f, 0.05f, -2710.0f),
                Vec3(-2220.0f, 0.05f, -2735.0f),
                Vec3(-2220.0f, 0.05f, -2765.0f),
                Vec3(-2220.0f, 0.05f, -2795.0f),
                // Sweeping NH 66 Coastal Highway through Mathilakam -> S.N. Puram -> Kodungallur Approach
                Vec3(-2198.0f, 0.05f, -2865.0f),
                Vec3(-2140.0f, 0.05f, -2965.0f),
                Vec3(-2045.0f, 0.05f, -3085.0f),
                Vec3(-1935.0f, 0.05f, -3210.0f),
                Vec3(-1815.0f, 0.05f, -3335.0f),
                Vec3(-1700.0f, 0.05f, -3455.0f),
                Vec3(-1605.0f, 0.05f, -3565.0f),
                Vec3(-1545.0f, 0.05f, -3655.0f),
                Vec3(-1522.0f, 0.05f, -3725.0f),
                // Dead-straight North-South alignment across Monumental Kottapuram NW-3 Bridge (X = -1520.0, Z = -3765..-4465)
                Vec3(-1520.0f, 0.05f, -3765.0f),
                Vec3(-1520.0f, 0.05f, -3800.0f),
                Vec3(-1520.0f, 0.05f, -3840.0f),
                Vec3(-1520.0f, 0.05f, -3880.0f),
                Vec3(-1520.0f, 0.05f, -3935.0f),
                Vec3(-1520.0f, 0.05f, -3990.0f),
                Vec3(-1520.0f, 0.05f, -4050.0f),
                Vec3(-1520.0f, 0.05f, -4110.0f),
                Vec3(-1520.0f, 0.05f, -4165.0f),
                Vec3(-1520.0f, 0.05f, -4220.0f),
                Vec3(-1520.0f, 0.05f, -4260.0f),
                Vec3(-1520.0f, 0.05f, -4300.0f),
                Vec3(-1520.0f, 0.05f, -4340.0f),
                Vec3(-1520.0f, 0.05f, -4390.0f),
                Vec3(-1520.0f, 0.05f, -4455.0f)
            )
            val z5Smoothed = engineerHighwaySpline(z5RawPts, closed = false)
            val z5Dense = ArrayList<Vec3>(z5Smoothed.size + 120)
            for (k in 0 until z5Smoothed.size) {
                val a = z5Smoothed[k]
                z5Dense.add(a)
                if (k < z5Smoothed.size - 1) {
                    val b = z5Smoothed[k + 1]
                    val midZ = (a.z + b.z) * 0.5f
                    val inBridge = midZ in -2780f..-2540f || midZ <= -3760f
                    val maxStep = if (inBridge) 7.5f else 999f
                    val segLen = hypot(b.x - a.x, b.z - a.z)
                    if (segLen > maxStep + 0.4f) {
                        val sub = kotlin.math.ceil(segLen / maxStep).toInt().coerceIn(2, 24)
                        for (s in 1 until sub) {
                            z5Dense.add(lerp(a, b, s.toFloat() / sub.toFloat()))
                        }
                    }
                }
            }
            val cxCan = Zone5Nh66CoastalRenderer.CANOLI_CENTER_X
            val cxKot = Zone5Nh66CoastalRenderer.KOTTAPURAM_CENTER_X
            val z5Engineered = z5Dense.map { pt ->
                val z = pt.z
                val alignedX = when {
                    z >= -2780.0f -> cxCan
                    z > -2850.0f -> {
                        val u = ((z - (-2850.0f)) / 70.0f).coerceIn(0f, 1f)
                        val w = u * u * (3f - 2f * u)
                        pt.x + (cxCan - pt.x) * w
                    }
                    z <= -3755.0f -> cxKot
                    z < -3685.0f -> {
                        val u = ((-3685.0f - z) / 70.0f).coerceIn(0f, 1f)
                        val w = u * u * (3f - 2f * u)
                        pt.x + (cxKot - pt.x) * w
                    }
                    else -> pt.x
                }
                Vec3(alignedX, ShoranurRailwaySystem.computeRoadSurfaceY(alignedX, z) - 0.01f, z)
            }.toMutableList()
            specs.add(
                MutableRoadSpec(
                    idx = specs.size,
                    id = "ROAD_NH66_TRIPRAYAR_TO_KOTTAPURAM",
                    name = "NH 66 Coastal 6-Lane • Triprayar Canoli Bridge - Kodungallur - Kottapuram NW-3",
                    roadType = "national_highway",
                    widthM = typeA.baseWidthM,
                    lanes = 6,
                    divided = true,
                    closedLoop = false,
                    oneWayClockwise = false,
                    realDist = 22400.0f,
                    steps = listOf(
                        "Triprayar Canoli Canal Bridge & Sree Rama Temple Water Ghat",
                        "NH 66 Coastal Highway • Mathilakam & S.N. Puram",
                        "Kodungallur Bypass Approach",
                        "Kottapuram / Kodungallur NW-3 High-Clearance Bridge (Periyar Lagoon)",
                        "Moothakunnam • Ernakulam District Border"
                    ),
                    smoothedPts = z5Engineered,
                    baseFrames = mutableListOf(),
                    priority = roadPriority("ROAD_NH66_TRIPRAYAR_TO_KOTTAPURAM")
                )
            )
        }

        // Offline samples have protected bridge, grade and bend anchors. Avoid re-fitting the
        // lowland spline over them. Terminal branches still use the common gate treatment.
        for (obj in (root["ghatRoads"] as? List<Map<String, Any?>>).orEmpty()) {
            val id = obj["id"] as String
            require(GhatSurface.regional(id))
            val highway = id == "ROAD_GHAT_NH544"
            val gate = id.contains("_TERMINAL_")
            val points = (obj["xyz"] as List<List<Number>>).mapTo(ArrayList()) {
                Vec3(it[0].toFloat(), it[1].toFloat(), it[2].toFloat())
            }
            require(points.size >= 4)
            specs.add(MutableRoadSpec(
                specs.size, id, obj["name"] as String,
                if (highway) "national_highway" else if (gate) "terminal_access" else "ghat",
                if (highway) typeA.baseWidthM else if (gate) 10.6f else 9.6f,
                if (highway) 6 else 2, highway, false, false,
                (obj["distance"] as Number).toFloat(), listOf(obj["name"] as String),
                points, mutableListOf(), roadPriority(id), if (highway) "A" else if (gate) "D" else "C"
            ))
        }
        for (obj in (root["palakkadRoads"] as? List<Map<String, Any?>>).orEmpty()) {
            val id = obj["id"] as String
            require(GhatSurface.palakkad(id))
            val gate = id.contains("_TERMINAL_")
            val points = (obj["xyz"] as List<List<Number>>).mapTo(ArrayList()) {
                Vec3(it[0].toFloat(), it[1].toFloat(), it[2].toFloat())
            }
            require(points.size >= 4)
            val nh544 = id == "ROAD_PALAKKAD_KUTHIRAN_PALAKKAD"
            specs.add(MutableRoadSpec(
                specs.size, id, obj["name"] as String,
                when {
                    gate -> "terminal_access"
                    nh544 -> "national_highway"
                    id.contains("THIRUVILWAMALA_") -> "district_road"
                    else -> "state_highway"
                },
                when {
                    gate -> 10.6f
                    nh544 -> typeA.baseWidthM
                    id.contains("THIRUVILWAMALA_") -> 9.6f
                    else -> 11.2f
                },
                if (nh544) 6 else 2, nh544, false, false,
                (obj["distance"] as Number).toFloat(), listOf(obj["name"] as String),
                points, mutableListOf(), roadPriority(id), if (gate) "D" else if (nh544) "A" else "C"
            ))
        }
        val specById = specs.associateBy { it.id }
        val continuationPairs = getContinuationPairs().filter { it.first in specById && it.second in specById }

        // STEP 1: Smooth & lock all 4 end-to-end continuation joints so their splines have C1 continuity across the joint
        for ((idA, idB) in continuationPairs) {
            val rA = specById[idA] ?: continue
            val rB = specById[idB] ?: continue
            val ptsA = rA.smoothedPts
            val ptsB = rB.smoothedPts
            if (ptsA.size >= 4 && ptsB.size >= 4) {
                val pPrev = ptsA[ptsA.size - 2]
                val pNext = ptsB[1]
                val midJoint = if (GhatSurface.regionalOrPalakkad(idB)) {
                    ptsA.last()
                } else if (idA == "ROAD_NH544_MANNUTHY_TO_PALIYEKKARA" && idB == "ROAD_NH544_PALIYEKKARA_TO_CHALAKUDY") {
                    Vec3(999.5f, ptsA.last().y, -1890.0f)
                } else if (idA == "ROAD_NH66_CHAVAKKAD_TO_TRIPRAYAR" && idB == "ROAD_NH66_TRIPRAYAR_TO_KOTTAPURAM") {
                    Vec3(-2220.0f, ptsA.last().y, -2470.0f)
                } else {
                    Vec3(
                        (ptsA.last().x + ptsB.first().x) * 0.35f + (pPrev.x + pNext.x) * 0.15f,
                        ptsA.last().y,
                        (ptsA.last().z + ptsB.first().z) * 0.35f + (pPrev.z + pNext.z) * 0.15f
                    )
                }
                val dA = midJoint - ptsA.last()
                val dB = midJoint - ptsB[0]
                val jointFalloff = floatArrayOf(1.0f, 0.65f, 0.35f, 0.12f)
                for (k in 0 until min(jointFalloff.size, ptsA.size - 1)) {
                    val idx = ptsA.size - 1 - k
                    ptsA[idx] = ptsA[idx] + dA * jointFalloff[k]
                }
                for (k in 0 until min(jointFalloff.size, ptsB.size - 1)) {
                    ptsB[k] = ptsB[k] + dB * jointFalloff[k]
                }
                // Also snap NH544 South & North legs if they share the Mannuthy 4-Way joint
                if (idA == "ROAD_SWARAJ_TO_MANNUTHY") {
                    for (nhId in arrayOf("ROAD_NH544_MANNUTHY_TO_PALIYEKKARA", "ROAD_NH544_MANNUTHY_TO_KUTHIRAN")) {
                        specById[nhId]?.let { nh ->
                            if (nh.smoothedPts.isNotEmpty()) {
                                val d = midJoint - nh.smoothedPts[0]
                                for (k in 0 until min(5, nh.smoothedPts.size)) {
                                    val w = (1f - k * 0.22f).coerceAtLeast(0f)
                                    nh.smoothedPts[k] = nh.smoothedPts[k] + d * w
                                }
                            }
                        }
                    }
                }
                // Also snap SH 69 start onto exact West Fort 3-Way Junction node!
                if (idA == "ROAD_SWARAJ_TO_WEST_FORT") {
                    specById["ROAD_SH69_THRISSUR_MUTHUVARA_GURUVAYUR"]?.let { sh69 ->
                        if (sh69.smoothedPts.isNotEmpty()) {
                            val d = midJoint - sh69.smoothedPts[0]
                            for (k in 0 until min(5, sh69.smoothedPts.size)) {
                                val w = (1f - k * 0.22f).coerceAtLeast(0f)
                                sh69.smoothedPts[k] = sh69.smoothedPts[k] + d * w
                            }
                        }
                    }
                }
            }
        }

        // STEP 2: Snap every T-junction / Roundabout branch road endpoint directly onto the post-smoothed trunk road spline (0.000m gap)
        for (spec in specs.sortedBy { it.priority }) {
            if (spec.closedLoop) continue
            val pts = spec.smoothedPts
            if (pts.size < 5) continue

            // Snap START endpoint if it joins a higher-priority trunk road
            val skipStartSnap = spec.id == "ROAD_SAKTHAN_TO_SWARAJ" ||
                spec.id == "ROAD_VADAKKE_STAND_EXIT" ||
                spec.id == "ROAD_RAILWAY_STATION_EXIT" ||
                spec.id == "ROAD_SHORANUR_TERMINAL_EXIT" ||
                spec.id == "ROAD_SHORANUR_STATION_EXIT" ||
                spec.id == "ROAD_TRIPRAYAR_TERMINAL_EXIT" ||
                spec.id == "ROAD_CHAVAKKAD_TERMINAL_EXIT" ||
                spec.id == "ROAD_CHALAKUDY_TERMINAL_EXIT" ||
                spec.id == "ROAD_GURUVAYUR_TERMINAL_EXIT" ||
                spec.id == "ROAD_PEECHI_DAM_EXIT" ||
                spec.id == "ROAD_NH544_KUTHIRAN_LEFT_TUBE" ||
                spec.id == "ROAD_NH544_KUTHIRAN_RIGHT_TUBE" ||
                spec.id == "ROAD_NH544_KUTHIRAN_EAST_PALAKKAD" ||
                continuationPairs.any { it.second == spec.id }
            if (!skipStartSnap) {
                val p0 = pts.first()
                var bestDist = Float.MAX_VALUE
                var bestProj = p0
                for (other in specs) {
                    if (other.id == spec.id || other.priority > spec.priority) continue
                    val (d, q) = closestPointOnPolylineXZ(p0, other.smoothedPts)
                    if (d < bestDist) {
                        bestDist = d
                        bestProj = q
                    }
                }
                if (bestDist < 18.0f) {
                    val delta = Vec3(bestProj.x - p0.x, 0f, bestProj.z - p0.z)
                    val falloff = floatArrayOf(1.0f, 0.76f, 0.50f, 0.26f, 0.10f)
                    for (k in 0 until min(falloff.size, pts.size - 1)) {
                        pts[k] = pts[k] + delta * falloff[k]
                    }
                }
            }

            // Snap END endpoint if it joins a higher-priority trunk road
            val skipEndSnap = spec.id == "ROAD_SAKTHAN_STAND_ENTRY" ||
                spec.id == "ROAD_SWARAJ_TO_VADAKKE" ||
                spec.id == "ROAD_RAILWAY_STATION_ACCESS" ||
                spec.id == "ROAD_THRISSUR_TO_SHORANUR" ||
                spec.id == "ROAD_SHORANUR_TERMINAL_ENTRY" ||
                spec.id == "ROAD_SHORANUR_STATION_ENTRY" ||
                spec.id == "ROAD_TRIPRAYAR_TERMINAL_ENTRY" ||
                spec.id == "ROAD_CHAVAKKAD_TERMINAL_ENTRY" ||
                spec.id == "ROAD_CHALAKUDY_TERMINAL_ENTRY" ||
                spec.id == "ROAD_GURUVAYUR_TERMINAL_ENTRY" ||
                spec.id == "ROAD_PEECHI_DAM_ENTRY" ||
                spec.id == "ROAD_NH544_MANNUTHY_TO_KUTHIRAN" ||
                spec.id == "ROAD_NH544_KUTHIRAN_LEFT_TUBE" ||
                spec.id == "ROAD_NH544_KUTHIRAN_RIGHT_TUBE" ||
                spec.id == "ROAD_NH544_KUTHIRAN_EAST_PALAKKAD" ||
                spec.id == "ROAD_NH544_PALIYEKKARA_TO_CHALAKUDY" ||
                spec.id == "ROAD_NH66_TRIPRAYAR_TO_KOTTAPURAM" ||
                continuationPairs.any { it.first == spec.id }
            if (!skipEndSnap) {
                val pLast = pts.last()
                var bestDist = Float.MAX_VALUE
                var bestProj = pLast
                for (other in specs) {
                    if (other.id == spec.id || other.priority > spec.priority) continue
                    val (d, q) = closestPointOnPolylineXZ(pLast, other.smoothedPts)
                    if (d < bestDist) {
                        bestDist = d
                        bestProj = q
                    }
                }
                if (bestDist < 28.0f) {
                    val delta = Vec3(bestProj.x - pLast.x, 0f, bestProj.z - pLast.z)
                    val falloff = floatArrayOf(1.0f, 0.76f, 0.50f, 0.26f, 0.10f)
                    val n = pts.size
                    for (k in 0 until min(falloff.size, n - 1)) {
                        pts[n - 1 - k] = pts[n - 1 - k] + delta * falloff[k]
                    }
                }
            }
        }

        // Keep the driveable overlap, with a straight threshold aligned to the actual gate.
        val terminals = BusTerminalRegistry.allTerminals()
        val terminalsByEntry = terminals.associateBy { it.entryRoadId }
        val terminalsByExit = terminals.associateBy { it.exitRoadId }
        for (access in specs) {
            val entry = terminalsByEntry[access.id]
            val exit = terminalsByExit[access.id]
            val terminal = entry ?: exit ?: continue
            val entering = entry != null
            val gate = if (entering) terminal.entryPoint else terminal.exitPoint
            val heading = if (entering) terminal.entryHeadingRad else terminal.exitHeadingRad
            val inward = Vec3(sin(heading), 0f, cos(heading)) * if (entering) 1f else -1f
            val points = access.smoothedPts
            val ordered = if (entering) points else points.asReversed()
            val approachLength = BusTerminalRegistry.GATE_STRAIGHT_APPROACH_M
            val stem = gate - inward * approachLength
            // Blend out the lateral offset before the straight gate throat. The old chord
            // from the last OSM point to the stem could put a 90-degree kink in this join.
            val cross = Vec3(inward.z, 0f, -inward.x)
            val blendStart = (ordered.lastIndex downTo 2).firstOrNull { index ->
                val delta = gate - ordered[index]
                delta.dotXZ(inward) >= 16f && abs(delta.dotXZ(cross)) > 0.65f
            }
            if (blendStart != null && (gate - ordered[blendStart]).dotXZ(inward) <= 25f &&
                ordered.drop(blendStart + 1).any {
                    val depth = (gate - it).dotXZ(inward)
                    depth in approachLength..15f && abs((it - gate).dotXZ(cross)) > 0.65f
                }
            ) {
                val anchor = ordered[blendStart]
                val span = (stem - anchor).dotXZ(inward)
                val lateral = (anchor - stem).dotXZ(cross)
                val advance = anchor - ordered[blendStart - 1]
                val secant = -lateral / span
                val originalSlope = advance.dotXZ(cross) / advance.dotXZ(inward).coerceAtLeast(0.5f)
                val slope = originalSlope.coerceIn(min(0f, 2f * secant), max(0f, 2f * secant))
                ordered.subList(blendStart + 1, ordered.size).clear()
                val steps = kotlin.math.ceil(span / 1.45f).toInt().coerceAtLeast(2)
                for (step in 1 until steps) {
                    val t = step.toFloat() / steps
                    val left = 1f - t
                    val offset = left * left * ((1f + 2f * t) * lateral + t * span * slope)
                    ordered.add(stem - inward * (span * left) + cross * offset)
                }
            } else {
                while (ordered.size > 2 && (ordered.last() - gate).dotXZ(inward) > -approachLength - 0.5f) {
                    ordered.removeAt(ordered.lastIndex)
                }
            }
            ordered.add(stem)
            ordered.add(gate)
            ordered.add(gate + inward * BusTerminalRegistry.GATE_APRON_OVERLAP_M)
        }

        // STEP 2A-2: Enforce >= 24 segments per 90 degrees (max turn <= 3.75 deg) AFTER gate approaches
        for (spec in specs) {
            val isTerminalAccess = spec.id in terminalsByEntry || spec.id in terminalsByExit
            var refined = refineCurvatureToQuarterTurn24(
                pts = spec.smoothedPts,
                closed = spec.closedLoop,
                protectStartCount = if (spec.id in terminalsByExit) 2 else 0,
                protectEndCount = if (spec.id in terminalsByEntry) 2 else 0
            )
            if (isTerminalAccess && refined.size >= 2) {
                val densified = ArrayList<Vec3>(refined.size * 2)
                for (k in 0 until refined.lastIndex) {
                    val a = refined[k]
                    val b = refined[k + 1]
                    densified.add(a)
                    val isProtectedGateSeg = (spec.id in terminalsByExit && k == 0) ||
                        (spec.id in terminalsByEntry && k == refined.lastIndex - 1)
                    val segLen = (b - a).lengthXZ()
                    if (!isProtectedGateSeg && segLen > 2.2f) {
                        // Preserve a full flush crossing at the sill before raising the footpaths.
                        val atSill = (spec.id in terminalsByExit && k == 1) ||
                            (spec.id in terminalsByEntry && k == refined.lastIndex - 2)
                        val sub = if (atSill) 2 else kotlin.math.ceil(segLen / 1.8f).toInt().coerceIn(2, 16)
                        for (s in 1 until sub) {
                            densified.add(lerp(a, b, s.toFloat() / sub.toFloat()))
                        }
                    }
                }
                densified.add(refined.last())
                refined = densified
            }
            // Sample both sides of the new turn and gate mouths. A single 39 m
            // SH 22 segment used to span the entire Wadakkanchery junction.
            if (!isTerminalAccess && (GhatSurface.palakkad(spec.id) ||
                    spec.id == "ROAD_THRISSUR_TO_SHORANUR" && specs.any { GhatSurface.palakkad(it.id) })) {
                val mouths = specs.filter { GhatSurface.palakkad(it.id) }.flatMap {
                    listOf(it.smoothedPts.first(), it.smoothedPts.last())
                }
                val dense = ArrayList<Vec3>()
                for (k in 0 until refined.lastIndex) {
                    val a = refined[k]
                    val b = refined[k+1]
                    dense.add(a)
                    if (mouths.none { (it - a).lengthXZ() < 58f || (it - b).lengthXZ() < 58f }) continue
                    val delta = b - a
                    val steps = kotlin.math.ceil(delta.lengthXZ() / 4f).toInt()
                    val cuts = (1 until steps).map { it.toFloat() / steps }.toMutableList()
                    for (mouth in mouths) {
                        val u = (mouth - a).dotXZ(delta) / delta.dotXZ(delta).coerceAtLeast(.001f)
                        if (u !in .01f.. .99f || (mouth - lerp(a, b, u)).lengthXZ() > .35f) continue
                        cuts.removeAll { abs(it-u)*delta.lengthXZ() < 1.5f }
                        cuts.add(u)
                    }
                    for (u in cuts.sorted()) dense.add(lerp(a, b, u))
                }
                dense.add(refined.last())
                refined = dense
            }
            spec.smoothedPts.clear()
            spec.smoothedPts.addAll(refined)
        }

        // STEP 2B: Synchronize exact surface elevation Y = ShoranurRailwaySystem.computeRoadSurfaceY(x, z)
        //          across ALL road polyline vertices so road meshes, junctions, bridges, ROBs, and bus physics match to 0.000m!
        for (spec in specs) {
            val pts = spec.smoothedPts
            for (k in pts.indices) {
                val p = pts[k]
                val exactY = if (GhatSurface.regionalOrPalakkad(spec.id)) p.y else ShoranurRailwaySystem.computeRoadSurfaceY(p.x, p.z)
                pts[k] = Vec3(p.x, exactY, p.z)
            }
        }

        // STEP 3: Compute base frames (with curve extra widening, median width profile & gate/toll exact width fit)
        for (spec in specs) {
            spec.baseFrames = computeBaseFrames(
                roadId = spec.id,
                roadClass = spec.roadClass,
                pts = spec.smoothedPts,
                closed = spec.closedLoop,
                baseWidthM = spec.widthM,
                typeSpec = typeSpecs[spec.roadClass],
                gateAtStart = spec.id in terminalsByExit,
                gateAtEnd = spec.id in terminalsByEntry
            ).toMutableList()
            // Guarantee exact closed-loop weld for Swaraj Round (first & last frames share identical pos, tangent, right, halfWidthM)
            if (spec.closedLoop && spec.baseFrames.size >= 4) {
                val f0 = spec.baseFrames.first()
                val fLast = spec.baseFrames.last()
                val sharedT = (f0.tangent + fLast.tangent).normalizedXZ()
                val sharedR = Vec3(sharedT.z, 0f, -sharedT.x)
                val sharedHw = (f0.halfWidthM + fLast.halfWidthM) * 0.5f
                spec.baseFrames[0] = f0.copy(tangent = sharedT, right = sharedR, halfWidthM = sharedHw)
                spec.baseFrames[spec.baseFrames.size - 1] = fLast.copy(
                    pos = f0.pos,
                    tangent = sharedT,
                    right = sharedR,
                    halfWidthM = sharedHw
                )
            }
        }

        // STEP 4: Weld all continuation joints at the frame level so pos (including Y), tangent, right, and halfWidthM are 100% identical across the joint
        for ((idA, idB) in continuationPairs) {
            val rA = specById[idA] ?: continue
            val rB = specById[idB] ?: continue
            val fA = rA.baseFrames
            val fB = rB.baseFrames
            if (fA.size < 6 || fB.size < 6) continue

            val sharedY = if (GhatSurface.regionalOrPalakkad(idA)) fA.last().pos.y else ShoranurRailwaySystem.computeRoadSurfaceY(fA.last().pos.x, fA.last().pos.z)
            val sharedPos = Vec3(fA.last().pos.x, sharedY, fA.last().pos.z)
            val sharedTangent = (fA.last().tangent + fB.first().tangent).normalizedXZ()
            val sharedRight = Vec3(sharedTangent.z, 0f, -sharedTangent.x)
            val keepBWidthAtJoint = (idA == "ROAD_KANJANI_TO_GURUVAYUR_CHAVAKKAD" && idB == "ROAD_NH66_CHAVAKKAD_TO_TRIPRAYAR")
            val sharedHalfW = if (keepBWidthAtJoint) {
                fB.first().halfWidthM
            } else {
                (fA.last().halfWidthM + fB.first().halfWidthM) * 0.5f
            }

            if (keepBWidthAtJoint) {
                // Flare the final 75m of Chavakkad town link smoothly by metric distance up to full 6-lane NH 66 width
                val flareDistM = 75.0f
                val endDist = fA.last().cumulativeDist
                for (idxA in fA.indices.reversed()) {
                    val distFromEnd = endDist - fA[idxA].cumulativeDist
                    if (distFromEnd >= flareDistM) break
                    val u = (distFromEnd / flareDistM).coerceIn(0f, 1f)
                    val s = 0.5f - 0.5f * kotlin.math.cos((1f - u) * kotlin.math.PI.toFloat())
                    val oldA = fA[idxA]
                    fA[idxA] = oldA.copy(halfWidthM = oldA.halfWidthM * (1f - s) + sharedHalfW * s)
                }
            }

            val isPaliyekkaraJoint = idA == "ROAD_NH544_MANNUTHY_TO_PALIYEKKARA" &&
                idB == "ROAD_NH544_PALIYEKKARA_TO_CHALAKUDY"
            val stepA = if (fA.size >= 2) (fA.last().cumulativeDist - fA[fA.lastIndex - 1].cumulativeDist).coerceAtLeast(0.5f) else 2.0f
            val stepB = if (fB.size >= 2) (fB[1].cumulativeDist - fB.first().cumulativeDist).coerceAtLeast(0.5f) else 2.0f
            val blendDistA = max(46.0f, stepA * 4.0f)
            val blendDistB = max(46.0f, stepB * 4.0f)
            val jointMed = (fA.last().medianHalfWidthM + fB.first().medianHalfWidthM) * 0.5f

            val endDistA = fA.last().cumulativeDist
            for (idxA in fA.indices.reversed()) {
                val distFromEnd = endDistA - fA[idxA].cumulativeDist
                if (distFromEnd >= blendDistA) break
                val uDist = (distFromEnd / blendDistA).coerceIn(0f, 1f)
                val t = 1f - uDist
                val oldA = fA[idxA]
                val atJoint = idxA == fA.lastIndex
                val tangA = if (atJoint) sharedTangent else (oldA.tangent * (1f - t) + sharedTangent * t).normalizedXZ()
                val rightA = if (atJoint) sharedRight else Vec3(tangA.z, 0f, -tangA.x)
                val hwA = when {
                    atJoint -> sharedHalfW
                    keepBWidthAtJoint -> oldA.halfWidthM
                    isPaliyekkaraJoint -> oldA.halfWidthM
                    else -> oldA.halfWidthM * (1f - t) + sharedHalfW * t
                }
                val medA = if (keepBWidthAtJoint) 0f else if (atJoint) jointMed else oldA.medianHalfWidthM
                fA[idxA] = oldA.copy(
                    pos = if (atJoint) sharedPos else oldA.pos,
                    tangent = tangA,
                    right = rightA,
                    halfWidthM = hwA,
                    medianHalfWidthM = medA
                )
            }

            val startDistB = fB.first().cumulativeDist
            for (idxB in fB.indices) {
                val distFromStart = fB[idxB].cumulativeDist - startDistB
                if (distFromStart >= blendDistB) break
                val uDist = (distFromStart / blendDistB).coerceIn(0f, 1f)
                val t = 1f - uDist
                val oldB = fB[idxB]
                val atJoint = idxB == 0
                val tangB = if (atJoint) sharedTangent else (oldB.tangent * (1f - t) + sharedTangent * t).normalizedXZ()
                val rightB = if (atJoint) sharedRight else Vec3(tangB.z, 0f, -tangB.x)
                val hwB = when {
                    atJoint -> sharedHalfW
                    keepBWidthAtJoint -> oldB.halfWidthM
                    isPaliyekkaraJoint -> oldB.halfWidthM
                    else -> oldB.halfWidthM * (1f - t) + sharedHalfW * t
                }
                val medB = if (keepBWidthAtJoint) {
                    oldB.medianHalfWidthM * (1f - t)
                } else if (atJoint) {
                    jointMed
                } else {
                    oldB.medianHalfWidthM
                }
                fB[idxB] = oldB.copy(
                    pos = if (atJoint) sharedPos else oldB.pos,
                    tangent = tangB,
                    right = rightB,
                    halfWidthM = hwB,
                    medianHalfWidthM = medB
                )
            }
        }

        // STEP 4B: Weld Kuthiran Twin-Tube West (X=1950.0) & East (X=3325.0) Y-Merges with exact shared edge vertices!
        // Trunk is 24.0m (halfW = 12.0m, Z = 1128..1152), Left Tube is 12.0m (halfW = 6.0m, Z = 1140..1152),
        // Right Tube is 12.0m (halfW = 6.0m, Z = 1128..1140). Tangent = (+1, 0, 0), Right = (0, 0, -1).
        val mergeGores = ArrayList<RoadMergeGore>(2)
        run {
            val eastT = Vec3(1f, 0f, 0f)
            val eastR = Vec3(0f, 0f, -1f)
            val westTrunk = specById["ROAD_NH544_MANNUTHY_TO_KUTHIRAN"]
            val leftTube = specById["ROAD_NH544_KUTHIRAN_LEFT_TUBE"]
            val rightTube = specById["ROAD_NH544_KUTHIRAN_RIGHT_TUBE"]
            val eastTrunk = specById["ROAD_NH544_KUTHIRAN_EAST_PALAKKAD"]

            if (westTrunk != null && leftTube != null && rightTube != null &&
                westTrunk.baseFrames.size >= 4 && leftTube.baseFrames.size >= 4 && rightTube.baseFrames.size >= 4
            ) {
                val wy = ShoranurRailwaySystem.computeRoadSurfaceY(1950.0f, 1140.0f)
                val wLastIdx = westTrunk.baseFrames.size - 1
                westTrunk.baseFrames[wLastIdx] = westTrunk.baseFrames[wLastIdx].copy(
                    pos = Vec3(1950.0f, wy, 1140.0f),
                    tangent = eastT,
                    right = eastR,
                    halfWidthM = 12.0f
                )
                leftTube.baseFrames[0] = leftTube.baseFrames[0].copy(
                    pos = Vec3(1950.0f, wy, 1146.0f),
                    tangent = eastT,
                    right = eastR,
                    halfWidthM = 6.0f
                )
                rightTube.baseFrames[0] = rightTube.baseFrames[0].copy(
                    pos = Vec3(1950.0f, wy, 1134.0f),
                    tangent = eastT,
                    right = eastR,
                    halfWidthM = 6.0f
                )
                // Smoothly blend the 2 adjacent frames so tangents curve cleanly with zero kink
                for (k in 1..2) {
                    val bW = 1f - k * 0.35f
                    val wt = westTrunk.baseFrames[wLastIdx - k]
                    val ntW = (wt.tangent * (1f - bW) + eastT * bW).normalizedXZ()
                    westTrunk.baseFrames[wLastIdx - k] = wt.copy(tangent = ntW, right = Vec3(ntW.z, 0f, -ntW.x), halfWidthM = 12.0f)
                    val lt = leftTube.baseFrames[k]
                    val ntL = (lt.tangent * (1f - bW) + eastT * bW).normalizedXZ()
                    leftTube.baseFrames[k] = lt.copy(tangent = ntL, right = Vec3(ntL.z, 0f, -ntL.x), halfWidthM = 6.0f)
                    val rt = rightTube.baseFrames[k]
                    val ntR = (rt.tangent * (1f - bW) + eastT * bW).normalizedXZ()
                    rightTube.baseFrames[k] = rt.copy(tangent = ntR, right = Vec3(ntR.z, 0f, -ntR.x), halfWidthM = 6.0f)
                }
                mergeGores.add(
                    RoadMergeGore(
                        id = "KUTHIRAN_WEST_Y_SPLIT",
                        trunkRoadId = westTrunk.id,
                        trunkAtEnd = true,
                        leftBranchId = leftTube.id,
                        rightBranchId = rightTube.id,
                        branchAtStart = true,
                        trunkFrame = westTrunk.baseFrames[wLastIdx],
                        leftBranchFrame = leftTube.baseFrames[0],
                        rightBranchFrame = rightTube.baseFrames[0]
                    )
                )
            }

            if (eastTrunk != null && leftTube != null && rightTube != null &&
                eastTrunk.baseFrames.size >= 4 && leftTube.baseFrames.size >= 4 && rightTube.baseFrames.size >= 4
            ) {
                val ey = ShoranurRailwaySystem.computeRoadSurfaceY(3325.0f, 1140.0f)
                val lLast = leftTube.baseFrames.size - 1
                val rLast = rightTube.baseFrames.size - 1
                leftTube.baseFrames[lLast] = leftTube.baseFrames[lLast].copy(
                    pos = Vec3(3325.0f, ey, 1146.0f),
                    tangent = eastT,
                    right = eastR,
                    halfWidthM = 6.0f
                )
                rightTube.baseFrames[rLast] = rightTube.baseFrames[rLast].copy(
                    pos = Vec3(3325.0f, ey, 1134.0f),
                    tangent = eastT,
                    right = eastR,
                    halfWidthM = 6.0f
                )
                eastTrunk.baseFrames[0] = eastTrunk.baseFrames[0].copy(
                    pos = Vec3(3325.0f, ey, 1140.0f),
                    tangent = eastT,
                    right = eastR,
                    halfWidthM = 12.0f
                )
                for (k in 1..2) {
                    val bW = 1f - k * 0.35f
                    val et = eastTrunk.baseFrames[k]
                    val ntE = (et.tangent * (1f - bW) + eastT * bW).normalizedXZ()
                    eastTrunk.baseFrames[k] = et.copy(tangent = ntE, right = Vec3(ntE.z, 0f, -ntE.x), halfWidthM = 12.0f)
                    val lt = leftTube.baseFrames[lLast - k]
                    val ntL = (lt.tangent * (1f - bW) + eastT * bW).normalizedXZ()
                    leftTube.baseFrames[lLast - k] = lt.copy(tangent = ntL, right = Vec3(ntL.z, 0f, -ntL.x), halfWidthM = 6.0f)
                    val rt = rightTube.baseFrames[rLast - k]
                    val ntR = (rt.tangent * (1f - bW) + eastT * bW).normalizedXZ()
                    rightTube.baseFrames[rLast - k] = rt.copy(tangent = ntR, right = Vec3(ntR.z, 0f, -ntR.x), halfWidthM = 6.0f)
                }
                mergeGores.add(
                    RoadMergeGore(
                        id = "KUTHIRAN_EAST_Y_MERGE",
                        trunkRoadId = eastTrunk.id,
                        trunkAtEnd = false,
                        leftBranchId = leftTube.id,
                        rightBranchId = rightTube.id,
                        branchAtStart = false,
                        trunkFrame = eastTrunk.baseFrames[0],
                        leftBranchFrame = leftTube.baseFrames[lLast],
                        rightBranchFrame = rightTube.baseFrames[rLast]
                    )
                )
            }
        }
        cachedMergeGores = mergeGores

        // STEP 5: Build exact T-Junction & Roundabout Bellmouths and lock exact frame-index coverage masks
        val leftCoveredMask = HashMap<String, BooleanArray>()
        val rightCoveredMask = HashMap<String, BooleanArray>()
        val centerCoveredMask = HashMap<String, BooleanArray>()
        for (spec in specs) {
            val n = spec.baseFrames.size
            leftCoveredMask[spec.id] = BooleanArray(n)
            rightCoveredMask[spec.id] = BooleanArray(n)
            centerCoveredMask[spec.id] = BooleanArray(n)
        }

        val bellmouths = ArrayList<RoadJunctionBellmouth>(16)

        fun markRoadSideRange(roadId: String, idx0: Int, idx1: Int, sideSign: Float, closedLoop: Boolean) {
            val mask = if (sideSign < 0f) leftCoveredMask[roadId] else rightCoveredMask[roadId]
            if (mask == null || mask.isEmpty()) return
            val n = mask.size
            if (!closedLoop || idx0 <= idx1) {
                for (i in max(0, idx0)..min(n - 1, idx1)) {
                    mask[i] = true
                }
            } else {
                for (i in idx0 until n) mask[i] = true
                for (i in 0..idx1) mask[i] = true
            }
        }

        fun stepAlongFrames(frames: List<RoadFrame>, startIdx: Int, dir: Int, targetDistM: Float, closedLoop: Boolean): Int {
            val n = frames.size
            var curr = startIdx
            var traveled = 0f
            var steps = 0
            while (steps < n - 1 && traveled < targetDistM) {
                val next = if (closedLoop) {
                    (curr + dir + n) % n
                } else {
                    (curr + dir).coerceIn(0, n - 1)
                }
                if (next == curr) break
                traveled += (frames[next].pos - frames[curr].pos).lengthXZ()
                curr = next
                steps++
            }
            return curr
        }

        for (branch in specs) {
            if (branch.closedLoop) continue
            val bFrames = branch.baseFrames
            val terminalAccess = branch.id in terminalsByEntry || branch.id in terminalsByExit
            if (bFrames.size < if (terminalAccess) 3 else 8) continue

            for (isStart in booleanArrayOf(true, false)) {
                if (isStart && (branch.id == "ROAD_SAKTHAN_TO_SWARAJ" || branch.id == "ROAD_VADAKKE_STAND_EXIT" || branch.id == "ROAD_RAILWAY_STATION_EXIT" || branch.id == "ROAD_SHORANUR_TERMINAL_EXIT" || branch.id == "ROAD_SHORANUR_STATION_EXIT" || branch.id == "ROAD_TRIPRAYAR_TERMINAL_EXIT" || branch.id == "ROAD_CHAVAKKAD_TERMINAL_EXIT" || branch.id == "ROAD_CHALAKUDY_TERMINAL_EXIT" || branch.id == "ROAD_GURUVAYUR_TERMINAL_EXIT" || branch.id == "ROAD_PEECHI_DAM_EXIT" || branch.id == "ROAD_NH544_KUTHIRAN_LEFT_TUBE" || branch.id == "ROAD_NH544_KUTHIRAN_RIGHT_TUBE" || branch.id == "ROAD_NH544_KUTHIRAN_EAST_PALAKKAD" || continuationPairs.any { it.second == branch.id })) continue
                if (!isStart && (branch.id == "ROAD_SAKTHAN_STAND_ENTRY" || branch.id == "ROAD_SWARAJ_TO_VADAKKE" || branch.id == "ROAD_RAILWAY_STATION_ACCESS" || branch.id == "ROAD_THRISSUR_TO_SHORANUR" || branch.id == "ROAD_SHORANUR_TERMINAL_ENTRY" || branch.id == "ROAD_SHORANUR_STATION_ENTRY" || branch.id == "ROAD_TRIPRAYAR_TERMINAL_ENTRY" || branch.id == "ROAD_CHAVAKKAD_TERMINAL_ENTRY" || branch.id == "ROAD_CHALAKUDY_TERMINAL_ENTRY" || branch.id == "ROAD_GURUVAYUR_TERMINAL_ENTRY" || branch.id == "ROAD_PEECHI_DAM_ENTRY" || branch.id == "ROAD_NH544_MANNUTHY_TO_KUTHIRAN" || branch.id == "ROAD_NH544_KUTHIRAN_LEFT_TUBE" || branch.id == "ROAD_NH544_KUTHIRAN_RIGHT_TUBE" || branch.id == "ROAD_NH544_KUTHIRAN_EAST_PALAKKAD" || branch.id == "ROAD_NH544_PALIYEKKARA_TO_CHALAKUDY" || branch.id == "ROAD_NH66_TRIPRAYAR_TO_KOTTAPURAM" || continuationPairs.any { it.first == branch.id })) continue

                val bTipIdx = if (isStart) 0 else bFrames.size - 1
                val bTip = bFrames[bTipIdx]

                // Find closest higher-priority trunk road using polyline segment projection
                var bestTrunk: MutableRoadSpec? = null
                var bestTCenterIdx = 0
                var bestDist = Float.MAX_VALUE
                for (candidate in specs) {
                    if (candidate.id == branch.id || candidate.priority >= branch.priority) continue
                    val cFrames = candidate.baseFrames
                    for (ti in 0 until cFrames.size - 1) {
                        val a = cFrames[ti].pos
                        val b = cFrames[ti + 1].pos
                        val vx = b.x - a.x
                        val vz = b.z - a.z
                        val lenSq = vx * vx + vz * vz
                        val t = if (lenSq < 1e-5f) 0f else (((bTip.pos.x - a.x) * vx + (bTip.pos.z - a.z) * vz) / lenSq).coerceIn(0f, 1f)
                        val qx = a.x + t * vx
                        val qz = a.z + t * vz
                        val d = hypot(bTip.pos.x - qx, bTip.pos.z - qz)
                        if (d < bestDist) {
                            bestDist = d
                            bestTrunk = candidate
                            bestTCenterIdx = if (t <= 0.5f) ti else ti + 1
                        }
                    }
                }

                val trunk = bestTrunk
                if (trunk == null || bestDist > 6.0f) continue

                val tFrames = trunk.baseFrames
                val tCenter = tFrames[bestTCenterIdx]

                // Walk inward along branch road until both branch edges are cleanly outside the trunk road's carriageway
                val stepDir = if (isStart) 1 else -1
                val minThroatDistFromTrunkCenter = tCenter.halfWidthM + 2.8f
                val maxThroatSteps = min(36, (bFrames.size - 2).coerceAtLeast(2))
                var bThroatIdx = bTipIdx
                var stepsTaken = 0
                while (stepsTaken < maxThroatSteps) {
                    val candIdx = (bThroatIdx + stepDir).coerceIn(0, bFrames.size - 1)
                    if (candIdx == bThroatIdx) break
                    if (terminalAccess) {
                        val distance = bFrames[candIdx].cumulativeDist
                        val fromGateEnd = if (isStart) bFrames.last().cumulativeDist - distance else distance
                        if (fromGateEnd < BusTerminalRegistry.GATE_APRON_OVERLAP_M +
                            BusTerminalRegistry.GATE_STRAIGHT_APPROACH_M - 0.01f
                        ) break
                    }
                    bThroatIdx = candIdx
                    stepsTaken++
                    val bf = bFrames[bThroatIdx]
                    val dToTrunk = closestPointOnFramesXZ(bf.pos, tFrames)
                    val leftEdge = Vec3(bf.pos.x - bf.right.x * bf.halfWidthM, bf.pos.y, bf.pos.z - bf.right.z * bf.halfWidthM)
                    val rightEdge = Vec3(bf.pos.x + bf.right.x * bf.halfWidthM, bf.pos.y, bf.pos.z + bf.right.z * bf.halfWidthM)
                    val dEdgeClear = min(
                        minClearanceOutsideTrunkFramesXZ(leftEdge, tFrames),
                        minClearanceOutsideTrunkFramesXZ(rightEdge, tFrames)
                    )
                    val distFromTip = (bf.pos - bTip.pos).lengthXZ()
                    if (dToTrunk >= minThroatDistFromTrunkCenter && dEdgeClear >= 0.45f && (stepsTaken >= 2 || distFromTip >= minThroatDistFromTrunkCenter + 2.0f)) break
                }
                val bThroat = bFrames[bThroatIdx]

                // Taper the branch road's internal frames (strictly inside the trunk road) so they never poke out the non-branching back side of the trunk road
                val iMin = min(bTipIdx, bThroatIdx)
                val iMax = max(bTipIdx, bThroatIdx)
                val centerMaskB = centerCoveredMask[branch.id]!!
                val leftMaskB = leftCoveredMask[branch.id]!!
                val rightMaskB = rightCoveredMask[branch.id]!!
                for (bi in iMin..iMax) {
                    leftMaskB[bi] = true
                    rightMaskB[bi] = true
                    val dToTrunk = closestPointOnFramesXZ(bFrames[bi].pos, tFrames)
                    if (dToTrunk < tCenter.halfWidthM - 0.15f) {
                        centerMaskB[bi] = true
                    }
                    if (dToTrunk < tCenter.halfWidthM * 0.85f) {
                        val medianHalfM = when {
                            branch.divided && branch.lanes >= 6 -> 0.90f
                            branch.divided -> 0.70f
                            else -> 0f
                        }
                        val minSafeHalfW = (branch.lanes * MIN_LANE_WIDTH_M) * 0.5f + medianHalfM + 0.30f
                        val safeHw = max(minSafeHalfW, min(bFrames[bi].halfWidthM, tCenter.halfWidthM * 0.72f))
                        bFrames[bi] = bFrames[bi].copy(halfWidthM = safeHw)
                    }
                }

                // Determine which side of the trunk road the branch road exits toward
                val branchDir = (bThroat.pos - tCenter.pos).normalizedXZ()
                val trunkCenterSideSign = if (trunk.id == "ROAD_SWARAJ_ROUND") {
                    -1f // Outer circle of clockwise Swaraj Round is always -right
                } else {
                    if (branchDir.dotXZ(tCenter.right) >= 0f) 1f else -1f
                }

                val flareDistAlongTrunk = when {
                    terminalAccess && branch.id != "ROAD_VADAKKE_STAND_EXIT" ->
                        (bThroat.halfWidthM + 11.5f).coerceIn(15.5f, 20.0f)
                    terminalAccess ->
                        (bThroat.halfWidthM + 8.5f).coerceIn(12.5f, 16.5f)
                    else ->
                        (bThroat.halfWidthM + 7.2f).coerceIn(11.0f, 18.0f)
                }

                val tBeforeFrame: RoadFrame
                val tAfterFrame: RoadFrame
                val beforeSideSign: Float
                val afterSideSign: Float
                val bmTrunkRoadId: String
                val bmTrunkRoadIdAfter: String
                val bmTBeforeIdx: Int
                val bmTAfterIdx: Int

                // A side road can join exactly at a continuation weld. Use both halves
                // for the fillets and mask both platform runs through the opening.
                val continuation = if (GhatSurface.palakkad(branch.id) && bestTCenterIdx == tFrames.lastIndex)
                    continuationPairs.firstOrNull { it.first == trunk.id }?.let { specById[it.second] } else null
                if (continuation != null) {
                    val next = continuation.baseFrames
                    bmTrunkRoadId = trunk.id
                    bmTrunkRoadIdAfter = continuation.id
                    bmTBeforeIdx = stepAlongFrames(tFrames, bestTCenterIdx, -1, flareDistAlongTrunk, false)
                    bmTAfterIdx = stepAlongFrames(next, 0, 1, flareDistAlongTrunk, false)
                    tBeforeFrame = tFrames[bmTBeforeIdx]
                    tAfterFrame = next[bmTAfterIdx]
                    beforeSideSign = trunkCenterSideSign
                    afterSideSign = trunkCenterSideSign
                    markRoadSideRange(trunk.id, bmTBeforeIdx, bestTCenterIdx, beforeSideSign, false)
                    markRoadSideRange(continuation.id, 0, bmTAfterIdx, afterSideSign, false)
                } else if ((branch.id == "ROAD_NH544_MANNUTHY_TO_PALIYEKKARA" || branch.id == "ROAD_NH544_MANNUTHY_TO_KUTHIRAN") && isStart) {
                    val westTrunk = specById["ROAD_SWARAJ_TO_MANNUTHY"]!!
                    val eastTrunk = specById["ROAD_MANNUTHY_TO_PEECHI_DAM"]!!
                    val wFrames = westTrunk.baseFrames
                    val eFrames = eastTrunk.baseFrames
                    val wBeforeIdx = stepAlongFrames(wFrames, wFrames.size - 1, -1, flareDistAlongTrunk, false)
                    val eAfterIdx = stepAlongFrames(eFrames, 0, +1, flareDistAlongTrunk, false)
                    tBeforeFrame = wFrames[wBeforeIdx]
                    tAfterFrame = eFrames[eAfterIdx]
                    val sideSgn = if (branch.id == "ROAD_NH544_MANNUTHY_TO_PALIYEKKARA") 1f else -1f
                    beforeSideSign = sideSgn
                    afterSideSign = sideSgn
                    bmTrunkRoadId = westTrunk.id
                    bmTrunkRoadIdAfter = eastTrunk.id
                    bmTBeforeIdx = wBeforeIdx
                    bmTAfterIdx = eAfterIdx
                    markRoadSideRange(westTrunk.id, wBeforeIdx, wFrames.size - 1, beforeSideSign, false)
                    markRoadSideRange(eastTrunk.id, 0, eAfterIdx, afterSideSign, false)
                } else if (branch.id == "ROAD_SH69_THRISSUR_MUTHUVARA_GURUVAYUR" && isStart) {
                    val eastTrunk = specById["ROAD_SWARAJ_TO_WEST_FORT"]!!
                    val westTrunk = specById["ROAD_WEST_FORT_TO_KANJANI"]!!
                    val eFrames = eastTrunk.baseFrames
                    val wFrames = westTrunk.baseFrames
                    val eBeforeIdx = stepAlongFrames(eFrames, eFrames.size - 1, -1, flareDistAlongTrunk, false)
                    val wAfterIdx = stepAlongFrames(wFrames, 0, +1, flareDistAlongTrunk, false)
                    tBeforeFrame = eFrames[eBeforeIdx]
                    tAfterFrame = wFrames[wAfterIdx]
                    beforeSideSign = if (branchDir.dotXZ(tBeforeFrame.right) >= 0f) 1f else -1f
                    afterSideSign = if (branchDir.dotXZ(tAfterFrame.right) >= 0f) 1f else -1f
                    bmTrunkRoadId = eastTrunk.id
                    bmTrunkRoadIdAfter = westTrunk.id
                    bmTBeforeIdx = eBeforeIdx
                    bmTAfterIdx = wAfterIdx
                    markRoadSideRange(eastTrunk.id, eBeforeIdx, eFrames.size - 1, beforeSideSign, false)
                    markRoadSideRange(westTrunk.id, 0, wAfterIdx, afterSideSign, false)
                } else {
                    // On oblique junctions, anchor [tBeforeIdx..tAfterIdx] across the trunk edge crossing without letting
                    // extreme oblique spans stretch more than 12m past bestTCenterIdx along the trunk.
                    val edgeCrossPt = lerp(bTip.pos, bThroat.pos, 0.50f)
                    var tEdgeCrossIdx = bestTCenterIdx
                    var bestCrossDist = Float.MAX_VALUE
                    val searchSpan = min(6, tFrames.size - 1)
                    for (deltaIdx in -searchSpan..searchSpan) {
                        val candTIdx = if (trunk.closedLoop) {
                            (bestTCenterIdx + deltaIdx + tFrames.size) % tFrames.size
                        } else {
                            (bestTCenterIdx + deltaIdx).coerceIn(0, tFrames.size - 1)
                        }
                        val alongDist = abs(tFrames[candTIdx].cumulativeDist - tCenter.cumulativeDist)
                        if (!trunk.closedLoop && alongDist > 9.5f) continue
                        val d = (tFrames[candTIdx].pos - edgeCrossPt).lengthXZ()
                        if (d < bestCrossDist) {
                            bestCrossDist = d
                            tEdgeCrossIdx = candTIdx
                        }
                    }
                    val startBeforeRef = if (trunk.closedLoop) bestTCenterIdx else min(bestTCenterIdx, tEdgeCrossIdx)
                    val startAfterRef = if (trunk.closedLoop) bestTCenterIdx else max(bestTCenterIdx, tEdgeCrossIdx)
                    var tBeforeIdx = stepAlongFrames(tFrames, startBeforeRef, -1, flareDistAlongTrunk, trunk.closedLoop)
                    var tAfterIdx = stepAlongFrames(tFrames, startAfterRef, +1, flareDistAlongTrunk, trunk.closedLoop)

                    if (!trunk.closedLoop) {
                        val bLeftTmp = bThroat.pos - bThroat.right * bThroat.halfWidthM
                        val bRightTmp = bThroat.pos + bThroat.right * bThroat.halfWidthM
                        fun trunkEdge(idx: Int) = tFrames[idx].pos + tFrames[idx].right * (trunkCenterSideSign * tFrames[idx].halfWidthM)
                        fun minBranchChord(tIdx: Int): Float {
                            val te = trunkEdge(tIdx)
                            return min((te - bLeftTmp).lengthXZ(), (te - bRightTmp).lengthXZ())
                        }
                        while (tAfterIdx > bestTCenterIdx &&
                            minBranchChord(tAfterIdx) > 26.5f &&
                            (tFrames[tAfterIdx - 1].pos - tFrames[tBeforeIdx].pos).lengthXZ() >= 13.0f
                        ) {
                            tAfterIdx--
                        }
                        while (tBeforeIdx < bestTCenterIdx &&
                            minBranchChord(tBeforeIdx) > 26.5f &&
                            (tFrames[tAfterIdx].pos - tFrames[tBeforeIdx + 1].pos).lengthXZ() >= 13.0f
                        ) {
                            tBeforeIdx++
                        }
                        if (BusTerminalRegistry.isTerminalExitRoad(trunk.id) && tFrames.size >= 5) {
                            tBeforeIdx = max(tBeforeIdx, 2)
                            tAfterIdx = max(tAfterIdx, tBeforeIdx + 1)
                        }
                        if (BusTerminalRegistry.isTerminalEntryRoad(trunk.id) && tFrames.size >= 5) {
                            tAfterIdx = min(tAfterIdx, tFrames.size - 3)
                            tBeforeIdx = min(tBeforeIdx, tAfterIdx - 1)
                        }
                    }

                    tBeforeFrame = tFrames[tBeforeIdx]
                    tAfterFrame = tFrames[tAfterIdx]
                    beforeSideSign = trunkCenterSideSign
                    afterSideSign = trunkCenterSideSign
                    bmTrunkRoadId = trunk.id
                    bmTrunkRoadIdAfter = trunk.id
                    bmTBeforeIdx = tBeforeIdx
                    bmTAfterIdx = tAfterIdx

                    markRoadSideRange(trunk.id, tBeforeIdx, tAfterIdx, trunkCenterSideSign, trunk.closedLoop)
                }

                // Pair (tBeforeEdge <-> bBeforePt) and (tAfterEdge <-> bAfterPt) by minimum non-crossing chord length sum
                // so curveBefore and curveAfter can NEVER cross each other in an X across the branch throat!
                val tBeforeEdgePt = Vec3(
                    tBeforeFrame.pos.x + tBeforeFrame.right.x * beforeSideSign * tBeforeFrame.halfWidthM,
                    tBeforeFrame.pos.y,
                    tBeforeFrame.pos.z + tBeforeFrame.right.z * beforeSideSign * tBeforeFrame.halfWidthM
                )
                val tAfterEdgePt = Vec3(
                    tAfterFrame.pos.x + tAfterFrame.right.x * afterSideSign * tAfterFrame.halfWidthM,
                    tAfterFrame.pos.y,
                    tAfterFrame.pos.z + tAfterFrame.right.z * afterSideSign * tAfterFrame.halfWidthM
                )
                val bLeftPt = Vec3(
                    bThroat.pos.x - bThroat.right.x * bThroat.halfWidthM,
                    bThroat.pos.y,
                    bThroat.pos.z - bThroat.right.z * bThroat.halfWidthM
                )
                val bRightPt = Vec3(
                    bThroat.pos.x + bThroat.right.x * bThroat.halfWidthM,
                    bThroat.pos.y,
                    bThroat.pos.z + bThroat.right.z * bThroat.halfWidthM
                )
                val costLeftBefore = (tBeforeEdgePt - bLeftPt).lengthXZ() + (tAfterEdgePt - bRightPt).lengthXZ()
                val costRightBefore = (tBeforeEdgePt - bRightPt).lengthXZ() + (tAfterEdgePt - bLeftPt).lengthXZ()
                val bBeforeSign = if (costLeftBefore <= costRightBefore) -1f else 1f
                val bAfterSign = -bBeforeSign

                bellmouths.add(
                    RoadJunctionBellmouth(
                        branchRoadId = branch.id,
                        isBranchStart = isStart,
                        centerPos = tCenter.pos,
                        tBefore = tBeforeFrame,
                        tCenter = tCenter,
                        tAfter = tAfterFrame,
                        trunkBeforeSideSign = beforeSideSign,
                        trunkCenterSideSign = trunkCenterSideSign,
                        trunkAfterSideSign = afterSideSign,
                        bTip = bFrames[bTipIdx],
                        bThroat = bThroat,
                        bBeforeSign = bBeforeSign,
                        bAfterSign = bAfterSign,
                        trunkRoadId = bmTrunkRoadId,
                        trunkRoadIdAfter = bmTrunkRoadIdAfter,
                        tBeforeIdx = bmTBeforeIdx,
                        tCenterIdx = bestTCenterIdx,
                        tAfterIdx = bmTAfterIdx,
                        bTipIdx = bTipIdx,
                        bThroatIdx = bThroatIdx
                    )
                )
            }
        }

        cachedBellmouths = bellmouths

        // STEP 5B: Identify every true open road terminus (dead-end) for turnaround end-cap geometry & collision walls
        // Exclude continuation joints, bellmouth junctions, Kuthiran Y-merges, closed loops, and Shoranur Station yard gates
        val endCaps = ArrayList<RoadEndCap>(24)
        for (spec in specs) {
            if (spec.closedLoop || spec.baseFrames.size < 2) continue
            for (isStart in booleanArrayOf(true, false)) {
                val isContinuationEnd = if (isStart) {
                    continuationPairs.any { it.second == spec.id }
                } else {
                    continuationPairs.any { it.first == spec.id }
                }
                if (isContinuationEnd) continue
                val isBellmouthEnd = bellmouths.any { it.branchRoadId == spec.id && it.isBranchStart == isStart }
                if (isBellmouthEnd) continue
                val isMergeEnd = mergeGores.any { g ->
                    (g.trunkRoadId == spec.id && g.trunkAtEnd == !isStart) ||
                        ((g.leftBranchId == spec.id || g.rightBranchId == spec.id) && g.branchAtStart == isStart)
                }
                if (isMergeEnd) continue
                if (GhatSurface.regionalOrPalakkad(spec.id) &&
                    (isStart && spec.id in terminalsByExit || !isStart && spec.id in terminalsByEntry)) continue
                // Preserved Shoranur Junction Railway Station yard portals connect directly into the station forecourt!
                if ((spec.id == "ROAD_SHORANUR_STATION_ENTRY" && !isStart) ||
                    (spec.id == "ROAD_SHORANUR_STATION_EXIT" && isStart)
                ) continue

                val frame = if (isStart) spec.baseFrames.first() else spec.baseFrames.last()
                val outDir = if (isStart) frame.tangent * -1f else frame.tangent
                endCaps.add(
                    RoadEndCap(
                        roadId = spec.id,
                        isStart = isStart,
                        frame = frame,
                        outwardDir = outDir.normalizedXZ(),
                        roadType = spec.roadType,
                        divided = spec.divided
                    )
                )
            }
        }
        cachedEndCaps = endCaps

        // STEP 6: Assemble final ThrissurOsmRoad objects with exact coverage flags
        // Fast 2D spatial hash grid sweep (O(N) instead of O(N^2)) so any outer edge of Swaraj Round or a trunk road that crosses a branch road is 100% covered
        val cellSize = 24.0f
        val invCellSize = 1f / cellSize
        data class IndexedFrame(val x: Float, val z: Float, val halfW: Float, val roadId: String, val priority: Int)
        val grid = HashMap<Long, ArrayList<IndexedFrame>>(4096)
        fun cellKey(cx: Int, cz: Int): Long = (cx.toLong() shl 32) or (cz.toLong() and 0xFFFFFFFFL)

        for (other in specs) {
            val oId = other.id
            val oPri = other.priority
            for (fi in other.baseFrames.indices) {
                val of = other.baseFrames[fi]
                val cx = kotlin.math.floor(of.pos.x * invCellSize).toInt()
                val cz = kotlin.math.floor(of.pos.z * invCellSize).toInt()
                val key = cellKey(cx, cz)
                val bucket = grid.getOrPut(key) { ArrayList(8) }
                bucket.add(IndexedFrame(of.pos.x, of.pos.z, of.halfWidthM, oId, oPri))
            }
        }

        for (spec in specs) {
            val lMask = leftCoveredMask[spec.id]!!
            val rMask = rightCoveredMask[spec.id]!!
            val sId = spec.id
            val sPri = spec.priority
            val isSwaraj = sId == "ROAD_SWARAJ_ROUND"
            for (i in spec.baseFrames.indices) {
                val f = spec.baseFrames[i]
                val off = f.halfWidthM + 0.35f
                val lx = f.pos.x - f.right.x * off
                val lz = f.pos.z - f.right.z * off
                val rx = f.pos.x + f.right.x * off
                val rz = f.pos.z + f.right.z * off

                val cxCenter = kotlin.math.floor(f.pos.x * invCellSize).toInt()
                val czCenter = kotlin.math.floor(f.pos.z * invCellSize).toInt()

                var lHit = lMask[i]
                var rHit = isSwaraj || rMask[i]
                for (dxCell in -1..1) {
                    if (lHit && rHit) break
                    for (dzCell in -1..1) {
                        if (lHit && rHit) break
                        val bucket = grid[cellKey(cxCenter + dxCell, czCenter + dzCell)] ?: continue
                        for (bIdx in 0 until bucket.size) {
                            val of = bucket[bIdx]
                            if (of.priority == sPri || of.roadId == sId) continue
                            if (of.priority < sPri) {
                                // `of` is a higher-priority trunk road: suppress any branch road kerb/platform
                                // that intrudes within of.halfW + 0.65m of the trunk carriageway.
                                // Exception: Kuthiran twin tunnel outer edges weld directly to the east/west trunk at x=1950/3325.
                                val isKuthiranTubeOuter =
                                    (sId == "ROAD_NH544_KUTHIRAN_LEFT_TUBE" || sId == "ROAD_NH544_KUTHIRAN_RIGHT_TUBE") &&
                                        (of.roadId == "ROAD_NH544_MANNUTHY_TO_KUTHIRAN" || of.roadId == "ROAD_NH544_KUTHIRAN_EAST_PALAKKAD")
                                val clearR = of.halfW + 0.65f
                                val clearRSq = clearR * clearR
                                if (!lHit && !(isKuthiranTubeOuter && sId == "ROAD_NH544_KUTHIRAN_LEFT_TUBE")) {
                                    val dlx = lx - of.x
                                    val dlz = lz - of.z
                                    if (dlx * dlx + dlz * dlz < clearRSq) {
                                        lMask[i] = true
                                        lHit = true
                                    }
                                }
                                if (!rHit && !(isKuthiranTubeOuter && sId == "ROAD_NH544_KUTHIRAN_RIGHT_TUBE")) {
                                    val drx = rx - of.x
                                    val drz = rz - of.z
                                    if (drx * drx + drz * drz < clearRSq) {
                                        rMask[i] = true
                                        rHit = true
                                    }
                                }
                            }
                            if (lHit && rHit) break
                        }
                    }
                }
            }
        }

        val result = ArrayList<ThrissurOsmRoad>(specs.size)
        for (spec in specs) {
            val lMask = leftCoveredMask[spec.id]!!
            val rMask = rightCoveredMask[spec.id]!!
            val cMask = centerCoveredMask[spec.id]!!
            val finalFrames = ArrayList<RoadFrame>(spec.baseFrames.size)
            for (i in spec.baseFrames.indices) {
                val f = spec.baseFrames[i]
                finalFrames.add(
                    f.copy(
                        leftEdgeCovered = lMask[i],
                        rightEdgeCovered = if (spec.id == "ROAD_SWARAJ_ROUND") false else rMask[i],
                        centerCovered = if (spec.id == "ROAD_SWARAJ_ROUND") false else cMask[i]
                    )
                )
            }

            val nFrames = finalFrames.size
            val stripCount = if (spec.divided) 11 else 10
            val estQuads = (nFrames - 1).coerceAtLeast(1) * stripCount
            val estVerts = estQuads * 2

            result.add(
                ThrissurOsmRoad(
                    id = spec.id,
                    name = spec.name,
                    roadType = spec.roadType,
                    widthM = spec.widthM,
                    lanes = if (spec.roadClass == "G") typeSpecs["G"]?.lanes ?: 1 else spec.lanes,
                    divided = spec.divided,
                    closedLoop = spec.closedLoop,
                    oneWayClockwise = spec.oneWayClockwise,
                    realDistanceM = spec.realDist,
                    stepNames = spec.steps,
                    points = spec.smoothedPts,
                    frames = finalFrames,
                    blenderVertCount = estVerts,
                    blenderQuadCount = estQuads,
                    roadClass = spec.roadClass
                )
            )
        }

        // Record widening audit log for all roads
        val auditEntries = ArrayList<WidenedRoadLogEntry>(result.size)
        for (r in result) {
            val tCfg = typeSpecs[r.roadClass]
            val effectiveLaneW = when {
                r.roadClass == "A" -> typeA.laneWidthM
                r.roadClass == "B" -> typeB.laneWidthM
                r.roadClass == "D" && r.lanes == 3 -> tCfg?.laneWidthM ?: 3.75f
                r.lanes >= 4 && !r.divided -> (r.widthM - 0.60f) / r.lanes.toFloat()
                else -> ((r.widthM - 2.40f) / r.lanes.toFloat()).coerceAtLeast(3.75f)
            }
            val origW = when (r.id) {
                "ROAD_SWARAJ_ROUND", "ROAD_SAKTHAN_TO_SWARAJ" -> 15.0f
                "ROAD_SWARAJ_TO_MANNUTHY", "ROAD_PUNKUNNAM_TO_PATTURAIKKAL" -> 18.0f
                "ROAD_TRIPRAYAR_TERMINAL_ENTRY", "ROAD_TRIPRAYAR_TERMINAL_EXIT",
                "ROAD_CHAVAKKAD_TERMINAL_ENTRY", "ROAD_CHAVAKKAD_TERMINAL_EXIT" -> 9.6f
                "ROAD_VADAKKE_STAND_EXIT" -> 9.8f
                "ROAD_RAILWAY_STATION_ACCESS", "ROAD_RAILWAY_STATION_EXIT",
                "ROAD_SHORANUR_TERMINAL_ENTRY", "ROAD_SHORANUR_TERMINAL_EXIT",
                "ROAD_SHORANUR_STATION_ENTRY", "ROAD_SHORANUR_STATION_EXIT",
                "ROAD_CHALAKUDY_TERMINAL_ENTRY", "ROAD_CHALAKUDY_TERMINAL_EXIT",
                "ROAD_GURUVAYUR_TERMINAL_ENTRY", "ROAD_GURUVAYUR_TERMINAL_EXIT",
                "ROAD_PEECHI_DAM_ENTRY", "ROAD_PEECHI_DAM_EXIT" -> 10.0f
                else -> r.widthM
            }
            auditEntries.add(
                WidenedRoadLogEntry(
                    roadId = r.id,
                    roadClass = r.roadClass,
                    lanes = r.lanes,
                    divided = r.divided,
                    originalWidthM = origW,
                    widenedWidthM = r.widthM,
                    minRequiredLaneWidthM = MIN_LANE_WIDTH_M,
                    resultingLaneWidthM = effectiveLaneW
                )
            )
        }
        widenedRoadAuditLog = auditEntries

        GhatSurface.install(result)
        return result
    }

    private fun closestPointOnPolylineXZ(p: Vec3, poly: List<Vec3>): Pair<Float, Vec3> {
        var bestDistSq = Float.MAX_VALUE
        var bestQx = p.x
        var bestQy = p.y
        var bestQz = p.z
        for (i in 0 until poly.size - 1) {
            val a = poly[i]
            val b = poly[i + 1]
            val vx = b.x - a.x
            val vz = b.z - a.z
            val wx = p.x - a.x
            val wz = p.z - a.z
            val lenSq = vx * vx + vz * vz
            val t = if (lenSq < 1e-5f) 0f else ((wx * vx + wz * vz) / lenSq).coerceIn(0f, 1f)
            val qx = a.x + t * vx
            val qz = a.z + t * vz
            val dx = p.x - qx
            val dz = p.z - qz
            val dSq = dx * dx + dz * dz
            if (dSq < bestDistSq) {
                bestDistSq = dSq
                bestQx = qx
                bestQy = a.y
                bestQz = qz
            }
        }
        return Pair(kotlin.math.sqrt(bestDistSq), Vec3(bestQx, bestQy, bestQz))
    }

    private fun closestPointOnFramesXZ(p: Vec3, frames: List<RoadFrame>): Float {
        var bestDistSq = Float.MAX_VALUE
        for (i in 0 until frames.size - 1) {
            val a = frames[i].pos
            val b = frames[i + 1].pos
            val vx = b.x - a.x
            val vz = b.z - a.z
            val wx = p.x - a.x
            val wz = p.z - a.z
            val lenSq = vx * vx + vz * vz
            val t = if (lenSq < 1e-5f) 0f else ((wx * vx + wz * vz) / lenSq).coerceIn(0f, 1f)
            val qx = a.x + t * vx
            val qz = a.z + t * vz
            val dx = p.x - qx
            val dz = p.z - qz
            val dSq = dx * dx + dz * dz
            if (dSq < bestDistSq) bestDistSq = dSq
        }
        return kotlin.math.sqrt(bestDistSq)
    }

    private fun minClearanceOutsideTrunkFramesXZ(p: Vec3, frames: List<RoadFrame>): Float {
        var minClearance = Float.MAX_VALUE
        for (i in 0 until frames.size - 1) {
            val f0 = frames[i]
            val f1 = frames[i + 1]
            val a = f0.pos
            val b = f1.pos
            val vx = b.x - a.x
            val vz = b.z - a.z
            val wx = p.x - a.x
            val wz = p.z - a.z
            val lenSq = vx * vx + vz * vz
            val t = if (lenSq < 1e-5f) 0f else ((wx * vx + wz * vz) / lenSq).coerceIn(0f, 1f)
            val qx = a.x + t * vx
            val qz = a.z + t * vz
            val hw = f0.halfWidthM + (f1.halfWidthM - f0.halfWidthM) * t
            val clearance = hypot(p.x - qx, p.z - qz) - hw
            if (clearance < minClearance) minClearance = clearance
        }
        return minClearance
    }

    /**
     * Ensures C1-smooth highway curvature with dense frame subdivision near road endpoints and junctions.
     */
    private fun buildKuthiranTubeCenterline(worldSide: Float): MutableList<Vec3> = buildList {
        val split = KuthiranTunnelEnvironmentSystem.APPROACH_SPLIT_DISTANCE.toInt()
        for (portal in KuthiranTunnelEnvironmentSystem.ENTRANCE_PLACEMENTS) {
            val direction = portal.dirZtoX
            val distances = if (direction < 0f) split downTo 0 step 2 else 0..split step 2
            for (distance in distances) {
                val localZ = distance.toFloat()
                val center = KuthiranTunnelEnvironmentSystem.localCarriagewayCenterX(worldSide * portal.dirXtoZ, localZ)
                val x = portal.pivotX + direction * localZ
                val z = portal.pivotZ + portal.dirXtoZ * center
                add(Vec3(x, KuthiranTunnelEnvironmentSystem.computeKuthiranRoadDeckY(x, z), z))
            }
        }
    }.toMutableList()

    private fun engineerHighwaySpline(pts: List<Vec3>, closed: Boolean): List<Vec3> {
        if (pts.size < 3) return pts

        val filtered = ArrayList<Vec3>(pts.size)
        filtered.add(pts.first())
        for (i in 1 until pts.size - 1) {
            val p = pts[i]
            val prev = filtered.last()
            if ((p - prev).lengthXZ() < 4.0f) continue
            if (!closed && (p - pts.last()).lengthXZ() < 4.0f) continue
            filtered.add(p)
        }
        filtered.add(pts.last())

        var current = filtered.toList()
        repeat(4) {
            if (current.size <= 3) return@repeat
            val next = ArrayList<Vec3>(current.size)
            if (closed) {
                val base = if ((current.first() - current.last()).lengthXZ() < 1.0f) {
                    current.dropLast(1)
                } else current
                val m = base.size
                for (i in 0 until m) {
                    val pPrev = base[(i - 1 + m) % m]
                    val pCurr = base[i]
                    val pNext = base[(i + 1) % m]
                    next.add(
                        Vec3(
                            pCurr.x * 0.55f + (pPrev.x + pNext.x) * 0.225f,
                            pCurr.y,
                            pCurr.z * 0.55f + (pPrev.z + pNext.z) * 0.225f
                        )
                    )
                }
                if (next.isNotEmpty()) next.add(next.first())
            } else {
                next.add(current.first())
                for (i in 1 until current.size - 1) {
                    val pPrev = current[i - 1]
                    val pCurr = current[i]
                    val pNext = current[i + 1]
                    val v1 = (pCurr - pPrev).normalizedXZ()
                    val v2 = (pNext - pCurr).normalizedXZ()
                    val dot = v1.dotXZ(v2).coerceIn(-1f, 1f)
                    val angle = acos(dot)
                    val blend = if (angle > 0.18f) 0.45f else 0.25f
                    next.add(
                        Vec3(
                            pCurr.x * (1f - blend) + (pPrev.x + pNext.x) * (0.5f * blend),
                            pCurr.y,
                            pCurr.z * (1f - blend) + (pPrev.z + pNext.z) * (0.5f * blend)
                        )
                    )
                }
                next.add(current.last())
            }
            current = next
        }

        // Two Chaikin corner-cutting passes for C1-smooth curves with >= 16 subdivisions per quarter turn on bends
        var smoothed = current
        repeat(2) { pass ->
            val chaikin = ArrayList<Vec3>(smoothed.size * 2 + 4)
            if (!closed) {
                chaikin.add(smoothed.first())
                for (i in 0 until smoothed.size - 1) {
                    val p0 = smoothed[i]
                    val p1 = smoothed[i + 1]
                    val nearEnd = pass == 0 && (i < 4 || i >= smoothed.size - 5)
                    if (nearEnd) {
                        if (i > 0) chaikin.add(lerp(p0, p1, 0.20f))
                        chaikin.add(lerp(p0, p1, 0.50f))
                        if (i < smoothed.size - 2) chaikin.add(lerp(p0, p1, 0.80f))
                    } else {
                        if (i > 0) chaikin.add(lerp(p0, p1, 0.25f))
                        if (i < smoothed.size - 2) chaikin.add(lerp(p0, p1, 0.75f))
                    }
                }
                chaikin.add(smoothed.last())
            } else {
                val trimmed = if ((smoothed.first() - smoothed.last()).lengthXZ() < 1.0f) {
                    smoothed.dropLast(1)
                } else smoothed
                val m = trimmed.size
                for (i in 0 until m) {
                    val p0 = trimmed[i]
                    val p1 = trimmed[(i + 1) % m]
                    chaikin.add(lerp(p0, p1, 0.25f))
                    chaikin.add(lerp(p0, p1, 0.75f))
                }
                if (chaikin.isNotEmpty()) chaikin.add(chaikin.first())
            }
            smoothed = chaikin
        }

        return refineCurvatureToQuarterTurn24(smoothed, closed)
    }

    private fun refineCurvatureToQuarterTurn24(
        pts: List<Vec3>,
        closed: Boolean,
        protectStartCount: Int = 0,
        protectEndCount: Int = 0
    ): List<Vec3> {
        // Enforce >= 24 segments per 90 degrees (target 26 for tangent-smoothing margin -> <= 3.75 deg)
        val maxTurnRad = (Math.PI.toFloat() * 0.5f) / 26.0f
        var refined = pts
        repeat(5) {
            val m = refined.size
            if (m < 4) return refined
            val out = ArrayList<Vec3>(m + 64)
            var didSplit = false
            val segCount = m - 1
            for (i in 0 until segCount) {
                val p1 = refined[i]
                val p2 = refined[i + 1]
                val p0 = when {
                    i > 0 -> refined[i - 1]
                    closed -> refined[(segCount - 1).coerceAtLeast(0)]
                    else -> Vec3(p1.x * 2f - p2.x, p1.y, p1.z * 2f - p2.z)
                }
                val p3 = when {
                    i + 2 <= segCount -> refined[i + 2]
                    closed -> refined[1 % segCount]
                    else -> Vec3(p2.x * 2f - p1.x, p2.y, p2.z * 2f - p1.z)
                }
                out.add(p1)
                val segLen = (p2 - p1).lengthXZ()
                val inProtectedGate = (!closed && i < protectStartCount) || (!closed && i >= segCount - protectEndCount)
                if (!inProtectedGate && segLen > 0.12f) {
                    val vPrev = (p1 - p0).normalizedXZ()
                    val vCurr = (p2 - p1).normalizedXZ()
                    val vNext = (p3 - p2).normalizedXZ()
                    val turnStart = acos(vPrev.dotXZ(vCurr).coerceIn(-1f, 1f))
                    val turnEnd = acos(vCurr.dotXZ(vNext).coerceIn(-1f, 1f))
                    val turnTotal = max(turnStart, turnEnd)
                    if (turnTotal > maxTurnRad) {
                        val sub = kotlin.math.ceil(turnTotal / maxTurnRad).toInt().coerceIn(2, 12)
                        didSplit = true
                        val m1 = (p2 - p0).normalizedXZ() * segLen
                        val m2 = (p3 - p1).normalizedXZ() * segLen
                        for (k in 1 until sub) {
                            val t = k.toFloat() / sub
                            val t2 = t * t
                            val t3 = t2 * t
                            val h00 = 2f * t3 - 3f * t2 + 1f
                            val h10 = t3 - 2f * t2 + t
                            val h01 = -2f * t3 + 3f * t2
                            val h11 = t3 - t2
                            val cx = h00 * p1.x + h10 * m1.x + h01 * p2.x + h11 * m2.x
                            val cz = h00 * p1.z + h10 * m1.z + h01 * p2.z + h11 * m2.z
                            val cy = p1.y + (p2.y - p1.y) * t
                            out.add(Vec3(cx, cy, cz))
                        }
                    }
                }
            }
            out.add(refined[segCount])
            refined = out
            if (!didSplit) return refined
        }
        return refined
    }

    private fun lerp(a: Vec3, b: Vec3, t: Float): Vec3 =
        Vec3(a.x + (b.x - a.x) * t, a.y + (b.y - a.y) * t, a.z + (b.z - a.z) * t)

    private fun isBuiltUpDividedStretch(roadId: String, px: Float, pz: Float): Boolean {
        return when (roadId) {
            "ROAD_NH544_MANNUTHY_TO_KUTHIRAN" -> px < 1040f || px in 1350f..1620f
            "ROAD_NH544_KUTHIRAN_EAST_PALAKKAD" -> px > 3500f
            "ROAD_NH544_MANNUTHY_TO_PALIYEKKARA" -> pz > -260f || pz in -1950f..-950f
            "ROAD_NH544_PALIYEKKARA_TO_CHALAKUDY" -> pz in -2060f..-1860f || pz in -3650f..-3200f || pz <= -4700f
            "ROAD_NH66_CHAVAKKAD_TO_TRIPRAYAR" -> pz >= -220f || pz in -2470f..-1650f
            "ROAD_NH66_TRIPRAYAR_TO_KOTTAPURAM" -> pz >= -2600f || pz in -3780f..-3350f || pz <= -4300f
            "ROAD_SWARAJ_TO_MANNUTHY" -> true
            else -> false
        }
    }

    private fun isCustomBridgeApproachOrDeck(roadId: String, pz: Float): Boolean {
        return (roadId == "ROAD_NH544_MANNUTHY_TO_PALIYEKKARA" &&
            pz in Zone3Nh544SouthRenderer.OLLUR_ROB_RAMP_SOUTH_Z..Zone3Nh544SouthRenderer.OLLUR_ROB_RAMP_NORTH_Z) ||
            (roadId == "ROAD_NH544_PALIYEKKARA_TO_CHALAKUDY" &&
                (pz in Zone3Nh544SouthRenderer.KURUMALI_RAMP_SOUTH_Z..Zone3Nh544SouthRenderer.KURUMALI_RAMP_NORTH_Z ||
                    pz in Zone3Nh544SouthRenderer.CHALAKUDY_RAMP_SOUTH_Z..Zone3Nh544SouthRenderer.CHALAKUDY_RAMP_NORTH_Z)) ||
            (roadId == "ROAD_NH66_CHAVAKKAD_TO_TRIPRAYAR" &&
                pz in Zone5Nh66CoastalRenderer.CHETTUVA_RAMP_SOUTH_Z..Zone5Nh66CoastalRenderer.CHETTUVA_RAMP_NORTH_Z) ||
            (roadId == "ROAD_NH66_TRIPRAYAR_TO_KOTTAPURAM" &&
                (pz in Zone5Nh66CoastalRenderer.CANOLI_RAMP_SOUTH_Z..Zone5Nh66CoastalRenderer.CANOLI_RAMP_NORTH_Z ||
                    pz in Zone5Nh66CoastalRenderer.KOTTAPURAM_RAMP_SOUTH_Z..Zone5Nh66CoastalRenderer.KOTTAPURAM_RAMP_NORTH_Z))
    }

    private fun computeBaseFrames(
        roadId: String,
        roadClass: String,
        pts: List<Vec3>,
        closed: Boolean,
        baseWidthM: Float,
        typeSpec: RoadTypeConfig?,
        gateAtStart: Boolean,
        gateAtEnd: Boolean
    ): List<RoadFrame> {
        val n = pts.size
        val baseHalfW = baseWidthM * 0.5f
        val rawTangents = ArrayList<Vec3>(n)
        for (i in 0 until n) {
            val tRaw = when {
                closed && i == n - 1 && n > 2 -> pts[1] - pts[i - 1]
                closed && i == 0 && n > 2 -> pts[1] - pts[n - 2]
                i == 0 && n > 1 -> pts[1] - pts[0]
                i == n - 1 && n > 1 -> pts[i] - pts[i - 1]
                n > 2 -> pts[i + 1] - pts[i - 1]
                else -> Vec3(0f, 0f, 1f)
            }
            rawTangents.add(tRaw.normalizedXZ())
        }

        val smoothTangents = ArrayList<Vec3>(n)
        for (i in 0 until n) {
            val tPrev = rawTangents[(i - 1 + n) % n]
            val tCurr = rawTangents[i]
            val tNext = rawTangents[(i + 1) % n]
            val blended = when {
                gateAtStart && i <= 2 -> rawTangents.first()
                gateAtEnd && i >= n - 3 -> rawTangents.last()
                !closed && (i == 0 || i == n - 1) -> tCurr
                else -> (tPrev * 0.25f + tCurr * 0.50f + tNext * 0.25f).normalizedXZ()
            }
            smoothTangents.add(blended)
        }

        // Compute IRC Horizontal Curve Extra Widening (for 12m Hino RM 2 bus rear-wheel off-tracking)
        val rawCurveExtra = FloatArray(n)
        if (!closed && n >= 6) {
            for (i in 0 until n) {
                if ((pts[i].z in -210f..-125f && pts[i].x in -5f..36f) ||
                    (roadId == "ROAD_STATION_ROAD" && pts[i].x > -14f && pts[i].z < -110f) ||
                    (pts[i].z >= ThrissurGeoConstants.VADAKKE_GATE_APPROACH_Z && pts[i].x in -58f..-10f &&
                        (roadId == "ROAD_SWARAJ_TO_VADAKKE" || roadId == "ROAD_VADAKKE_STAND_EXIT")) ||
                    (pts[i].x <= -54f &&
                        (roadId == "ROAD_RAILWAY_STATION_ACCESS" || roadId == "ROAD_RAILWAY_STATION_EXIT")) ||
                    roadId == "ROAD_SHORANUR_TERMINAL_ENTRY" || roadId == "ROAD_SHORANUR_TERMINAL_EXIT" ||
                    roadId == "ROAD_SHORANUR_STATION_ENTRY" || roadId == "ROAD_SHORANUR_STATION_EXIT" ||
                    roadId == "ROAD_TRIPRAYAR_TERMINAL_ENTRY" || roadId == "ROAD_TRIPRAYAR_TERMINAL_EXIT" ||
                    roadId == "ROAD_CHAVAKKAD_TERMINAL_ENTRY" || roadId == "ROAD_CHAVAKKAD_TERMINAL_EXIT" ||
                    roadId == "ROAD_CHALAKUDY_TERMINAL_ENTRY" || roadId == "ROAD_CHALAKUDY_TERMINAL_EXIT" ||
                    roadId == "ROAD_GURUVAYUR_TERMINAL_ENTRY" || roadId == "ROAD_GURUVAYUR_TERMINAL_EXIT" ||
                    roadId == "ROAD_PEECHI_DAM_ENTRY" || roadId == "ROAD_PEECHI_DAM_EXIT" ||
                    (roadId == "ROAD_NH544_MANNUTHY_TO_KUTHIRAN" && pts[i].x >= 1825f) ||
                    (roadId == "ROAD_NH544_KUTHIRAN_EAST_PALAKKAD" && pts[i].x <= 3450f) ||
                    (roadId == "ROAD_THRISSUR_TO_SHORANUR" && (pts[i].z in 1500f..1860f || pts[i].z in 2610f..2970f)) ||
                    (roadId == "ROAD_WEST_FORT_TO_KANJANI" && pts[i].x in -1765f..-1525f) ||
                    (roadId == "ROAD_SH69_THRISSUR_MUTHUVARA_GURUVAYUR" && pts[i].z in 520f..700f) ||
                    ((roadId == "ROAD_NH544_MANNUTHY_TO_PALIYEKKARA" || roadId == "ROAD_NH544_PALIYEKKARA_TO_CHALAKUDY") &&
                        (pts[i].z in -1940f..-1670f || pts[i].z in -2405f..-2095f || pts[i].z <= -4815f)) ||
                    (roadId == "ROAD_NH66_CHAVAKKAD_TO_TRIPRAYAR" &&
                        (pts[i].z in 15f..415f || pts[i].z in -2015f..-1665f || pts[i].z <= -2335f)) ||
                    (roadId == "ROAD_NH66_TRIPRAYAR_TO_KOTTAPURAM" &&
                        (pts[i].z >= -2780f || pts[i].z <= -3755f))
                ) {
                    rawCurveExtra[i] = 0f
                    continue
                }
                val iBack = (i - 3).coerceAtLeast(0)
                val iFwd = (i + 3).coerceAtMost(n - 1)
                val dot = smoothTangents[iBack].dotXZ(smoothTangents[iFwd]).coerceIn(-1f, 1f)
                val turnAngleRad = acos(dot)
                val maxExtra = when {
                    roadClass == "A" -> 0.90f
                    roadId == "ROAD_SAKTHAN_TO_SWARAJ" && pts[i].z < -118f -> 1.6f
                    else -> 3.4f
                }
                rawCurveExtra[i] = (turnAngleRad * (if (roadClass == "A") 3.2f else 6.2f)).coerceIn(0f, maxExtra)
            }
        }

        // Use the available inside radius before widening an already tight bend.
        // Apply a smooth slope-limited envelope so frameHalfW never steps in sawtooth notches on curves.
        val curveRoom = FloatArray(n) { index ->
            val a = (index - 1).coerceAtLeast(0)
            val b = (index + 1).coerceAtMost(n - 1)
            val turn = acos(smoothTangents[a].dotXZ(smoothTangents[b]).coerceIn(-1f, 1f))
            if (turn < 0.04f) 999f else {
                val length = (pts[index] - pts[a]).lengthXZ() + (pts[b] - pts[index]).lengthXZ()
                (length / turn - baseHalfW - 4f).coerceAtLeast(0f)
            }
        }
        val cappedExtra = FloatArray(n) { i -> min(rawCurveExtra[i], curveRoom[i]) }
        for (i in 1 until n) {
            val ds = (pts[i] - pts[i - 1]).lengthXZ()
            cappedExtra[i] = min(cappedExtra[i], cappedExtra[i - 1] + 0.14f * ds)
        }
        for (i in n - 2 downTo 0) {
            val ds = (pts[i + 1] - pts[i]).lengthXZ()
            cappedExtra[i] = min(cappedExtra[i], cappedExtra[i + 1] + 0.14f * ds)
        }
        val smoothCurveExtra = cappedExtra.copyOf()
        repeat(3) {
            val prev = smoothCurveExtra.copyOf()
            for (i in 0 until n) {
                val iL = (i - 1).coerceAtLeast(0)
                val iR = (i + 1).coerceAtMost(n - 1)
                smoothCurveExtra[i] = 0.25f * prev[iL] + 0.50f * prev[i] + 0.25f * prev[iR]
            }
        }

        val totalEstLen = run {
            var s = 0f
            for (i in 1 until n) s += (pts[i] - pts[i - 1]).lengthXZ()
            s.coerceAtLeast(1f)
        }
        val spec = typeSpec
        val carriagewayHalfSideA = if (spec != null && roadClass == "A") {
            spec.lanes / 2 * spec.laneWidthM + spec.outerShoulderM + spec.innerShoulderM
        } else 12.95f

        val out = ArrayList<RoadFrame>(n)
        var dist = 0f
        for (i in 0 until n) {
            if (i > 0) {
                dist += (pts[i] - pts[i - 1]).lengthXZ()
            }
            val t = smoothTangents[i]
            val r = Vec3(t.z, 0f, -t.x)
            val px = pts[i].x
            val pz = pts[i].z

            var frameHalfW = if (roadId == "ROAD_NH544_KUTHIRAN_LEFT_TUBE" ||
                roadId == "ROAD_NH544_KUTHIRAN_RIGHT_TUBE"
            ) baseHalfW else baseHalfW + smoothCurveExtra[i]
            var medHw = 0f

            if (roadClass == "A") {
                val onBridge = isCustomBridgeApproachOrDeck(roadId, pz)
                val inTollFlare = ((roadId == "ROAD_NH544_MANNUTHY_TO_PALIYEKKARA" || roadId == "ROAD_NH544_PALIYEKKARA_TO_CHALAKUDY") &&
                    pz in Zone3Nh544SouthRenderer.TOLL_FLARE_SOUTH_END_Z..Zone3Nh544SouthRenderer.TOLL_FLARE_NORTH_START_Z) ||
                    (roadId == "ROAD_NH66_CHAVAKKAD_TO_TRIPRAYAR" &&
                        pz in Zone5Nh66CoastalRenderer.NATTIKA_FLARE_SOUTH_END_Z..Zone5Nh66CoastalRenderer.NATTIKA_FLARE_NORTH_START_Z)
                val inBuiltUp = isBuiltUpDividedStretch(roadId, px, pz)
                val openWave = 0.5f + 0.5f * kotlin.math.cos(dist * 0.009f + (roadId.hashCode() and 15) * 0.3f)
                val minMedHw = ((spec?.medianMinM ?: 1.56f) * 0.5f).coerceAtLeast(0.78f)
                val defaultMedHw = ((spec?.medianDefaultM ?: 2.30f) * 0.5f).coerceAtLeast(0.95f)
                val openMedHw = ((spec?.medianOpenM ?: 3.40f) * 0.5f).coerceAtLeast(1.45f)
                val targetMedHw = when {
                    onBridge -> minMedHw
                    inBuiltUp -> (minMedHw + 0.14f)
                    else -> defaultMedHw + (openMedHw - defaultMedHw) * openWave
                }
                medHw = targetMedHw
                frameHalfW = if (onBridge) {
                    spec?.bridgeHalfWidthM ?: 13.80f
                } else {
                    carriagewayHalfSideA + medHw + smoothCurveExtra[i]
                }

                // Smoothly taper NH 544 into & out of Kuthiran twin 12m bores (6m + 6m = 12.0m halfWidth)
                if (roadId == "ROAD_NH544_MANNUTHY_TO_KUTHIRAN" && px >= 1835.0f) {
                    val u = ((px - 1835.0f) / 115.0f).coerceIn(0f, 1f)
                    val s = 0.5f - 0.5f * kotlin.math.cos(u * kotlin.math.PI.toFloat())
                    frameHalfW = frameHalfW * (1f - s) + 12.0f * s
                    medHw *= (1f - s)
                } else if (roadId == "ROAD_NH544_KUTHIRAN_EAST_PALAKKAD" && px <= 3440.0f) {
                    val u = ((3440.0f - px) / 115.0f).coerceIn(0f, 1f)
                    val s = 0.5f - 0.5f * kotlin.math.cos(u * kotlin.math.PI.toFloat())
                    frameHalfW = frameHalfW * (1f - s) + 12.0f * s
                    medHw *= (1f - s)
                } else if (roadId == "ROAD_NH544_MANNUTHY_TO_PALIYEKKARA" && pz > -30f) {
                    val u = ((pz + 30f) / 80f).coerceIn(0f, 1f)
                    medHw *= (1f - u * 0.7f)
                } else if (inTollFlare) {
                    medHw = 0.85f
                }
            } else if (roadClass == "B") {
                val endFade = min(dist / 45.0f, (totalEstLen - dist) / 45.0f).coerceIn(0f, 1f)
                medHw = ((spec?.medianDefaultM ?: 1.50f) * 0.5f) * endFade
            }

            // Exact gate-width & lane-count alignment at all 7 Bus Stand ENTRY / EXIT Portals & Railway Stations:
            //  - Highway stands (Sakthan, Triprayar, Chavakkad, Chalakudy): 10.20m (halfWidthM = 5.10m) at Entry and Exit!
            //  - Town road stands (Vadakke, Shoranur, Guruvayur): >=8.00m turning lane flaring smoothly to 10.20m at gate!
            if (roadId == "ROAD_SAKTHAN_TO_SWARAJ") {
                // Hold widened two-lane width (>=10.20m) through the softened loop. Add the next pair of lanes
                // on the way out of the turn so the inside kerb follows the bend cleanly.
                if (dist < ThrissurGeoConstants.SAKTHAN_GATE_APPROACH_M) {
                    val widenStart = 48f
                    val u = ((dist - widenStart) / (ThrissurGeoConstants.SAKTHAN_GATE_APPROACH_M - widenStart))
                        .coerceIn(0f, 1f)
                    val widen = u * u * (3f - 2f * u)
                    val turn = ((dist - 6.2f) / 15f).coerceIn(0f, 1f)
                    val exitHalfWidth = BusTerminalRegistry.GATE_ROAD_HALF_WIDTH_M + 0.50f * turn * turn * (3f - 2f * turn)
                    frameHalfW = exitHalfWidth + (baseHalfW - exitHalfWidth) * widen
                } else if (px > 42f) {
                    // Limit curve widening beside the stand wall while retaining the four-lane corridor.
                    val alongWall = min((pz + 205f) / 8f, (-119f - pz) / 9f).coerceIn(0f, 1f)
                    frameHalfW -= (frameHalfW - baseHalfW).coerceAtLeast(0f) * alongWall
                }
            } else if (roadId == "ROAD_SAKTHAN_STAND_ENTRY" ||
                roadId == "ROAD_TRIPRAYAR_TERMINAL_ENTRY" || roadId == "ROAD_TRIPRAYAR_TERMINAL_EXIT" ||
                roadId == "ROAD_CHAVAKKAD_TERMINAL_ENTRY" || roadId == "ROAD_CHAVAKKAD_TERMINAL_EXIT" ||
                roadId == "ROAD_CHALAKUDY_TERMINAL_ENTRY" || roadId == "ROAD_CHALAKUDY_TERMINAL_EXIT"
            ) {
                frameHalfW = BusTerminalRegistry.GATE_ROAD_HALF_WIDTH_M
            } else if (roadId == "ROAD_SWARAJ_TO_VADAKKE" && pz >= 172.0f) {
                // North of the ROAD_VADAKKE_STAND_EXIT merge, taper smoothly to 9.2m turning lane well ahead of the 22m gate zone.
                val u = ((pz - 172.0f) / 9.0f).coerceIn(0f, 1f)
                val s = 0.5f - 0.5f * kotlin.math.cos(u * kotlin.math.PI.toFloat())
                frameHalfW = frameHalfW * (1f - s) + 4.60f * s
            } else if (roadId == "ROAD_VADAKKE_STAND_EXIT" ||
                roadId == "ROAD_SHORANUR_TERMINAL_ENTRY" || roadId == "ROAD_SHORANUR_TERMINAL_EXIT" ||
                roadId == "ROAD_GURUVAYUR_TERMINAL_ENTRY" || roadId == "ROAD_GURUVAYUR_TERMINAL_EXIT"
            ) {
                frameHalfW = 4.60f
            } else if (roadId == "ROAD_PEECHI_DAM_ENTRY" || roadId == "ROAD_PEECHI_DAM_EXIT" ||
                roadId == "ROAD_RAILWAY_STATION_ACCESS" || roadId == "ROAD_RAILWAY_STATION_EXIT" ||
                roadId == "ROAD_SHORANUR_STATION_ENTRY" || roadId == "ROAD_SHORANUR_STATION_EXIT"
            ) {
                frameHalfW = 3.10f
            } else if ((roadId == "ROAD_NH544_MANNUTHY_TO_PALIYEKKARA" || roadId == "ROAD_NH544_PALIYEKKARA_TO_CHALAKUDY") &&
                pz in Zone3Nh544SouthRenderer.TOLL_FLARE_SOUTH_END_Z..Zone3Nh544SouthRenderer.TOLL_FLARE_NORTH_START_Z
            ) {
                // Smooth 92m Cosine S-curve Paliyekkara Toll Plaza bellmouth flare (13.8m -> 40.2m -> 13.8m)
                frameHalfW = Zone3Nh544SouthRenderer.paliyekkaraFlareHalfWidthAtZ(pz)
                medHw = if (pz in Zone3Nh544SouthRenderer.TOLL_PQC_SOUTH_Z..Zone3Nh544SouthRenderer.TOLL_PQC_NORTH_Z) 0f else medHw
            } else if (roadId == "ROAD_NH66_CHAVAKKAD_TO_TRIPRAYAR" &&
                pz in Zone5Nh66CoastalRenderer.NATTIKA_FLARE_SOUTH_END_Z..Zone5Nh66CoastalRenderer.NATTIKA_FLARE_NORTH_START_Z
            ) {
                // Smooth 92m Cosine S-curve Nattika 10-Lane Toll Plaza bellmouth flare (13.8m -> 34.8m -> 13.8m)
                frameHalfW = Zone5Nh66CoastalRenderer.nattikaFlareHalfWidthAtZ(pz)
                medHw = if (pz in Zone5Nh66CoastalRenderer.NATTIKA_PQC_SOUTH_Z..Zone5Nh66CoastalRenderer.NATTIKA_PQC_NORTH_Z) 0f else medHw
            }

            if (gateAtStart || gateAtEnd) {
                val distance = if (gateAtStart) dist else totalEstLen - dist
                val fromGate = distance - BusTerminalRegistry.GATE_APRON_OVERLAP_M
                val fade = ((23f - fromGate) / 13f).coerceIn(0f, 1f)
                val opening = BusTerminalRegistry.GATE_ROAD_HALF_WIDTH_M
                // Widen narrower town gate approaches monotonically to the opening width without bulging wider than 5.10m.
                frameHalfW = if (fromGate <= 0.025f) opening else
                    frameHalfW + (opening - frameHalfW).coerceAtLeast(0f) * fade * fade * (3f - 2f * fade)
            }

            out.add(RoadFrame(pts[i], t, r, dist, frameHalfW, Float.MAX_VALUE, medianHalfWidthM = medHw))
        }
        return out
    }
}
