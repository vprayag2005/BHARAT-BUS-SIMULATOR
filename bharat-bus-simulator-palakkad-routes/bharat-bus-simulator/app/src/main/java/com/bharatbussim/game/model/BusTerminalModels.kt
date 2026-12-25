package com.bharatbussim.game.model

import android.content.Context
import androidx.compose.runtime.Immutable
import java.io.File
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.sin

@Immutable
data class TerminalPoint2D(val x: Float, val z: Float)

@Immutable
data class TerminalBounds2D(
    val minX: Float,
    val maxX: Float,
    val minZ: Float,
    val maxZ: Float
) {
    fun contains(x: Float, z: Float, marginM: Float = 0f): Boolean =
        x >= minX - marginM && x <= maxX + marginM && z >= minZ - marginM && z <= maxZ + marginM
}

@Immutable
data class TerminalBaySpec(
    val bayNumber: Int,
    val zone: String,
    val cx: Float,
    val cz: Float,
    val headingRad: Float,
    val destinations: List<String>
) {
    fun contains(x: Float, z: Float): Boolean {
        val dx = x - cx
        val dz = z - cz
        val c = cos(headingRad)
        val s = sin(headingRad)
        return abs(dx * c - dz * s) <= 2.1f && abs(dx * s + dz * c) <= 7f
    }
}

@Immutable
data class BusTerminalSpec(
    val id: String,
    val englishName: String,
    val malayalamName: String,
    val town: String,
    val styleId: String,
    val roofType: String,
    val paletteId: String,
    val widthM: Float,
    val depthM: Float,
    val orientationYawRad: Float,
    val center: Vec3,
    val mapPosition: TerminalPoint2D,
    val plotPolygon: List<TerminalPoint2D>,
    val apronBounds: TerminalBounds2D,
    val entryRoadId: String,
    val exitRoadId: String,
    val entryPoint: Vec3,
    val entryHeadingRad: Float,
    val entryDirectionLabel: String,
    val exitPoint: Vec3,
    val exitHeadingRad: Float,
    val exitDirectionLabel: String,
    val bays: List<TerminalBaySpec>
) {
    val plotMinX: Float = plotPolygon.minOf { it.x }
    val plotMaxX: Float = plotPolygon.maxOf { it.x }
    val plotMinZ: Float = plotPolygon.minOf { it.z }
    val plotMaxZ: Float = plotPolygon.maxOf { it.z }

    fun containsPlotPoint(x: Float, z: Float, marginM: Float = 0f): Boolean {
        if (x < plotMinX - marginM || x > plotMaxX + marginM || z < plotMinZ - marginM || z > plotMaxZ + marginM) {
            return false
        }
        if (pointInPolygon(x, z, plotPolygon)) return true
        if (marginM <= 0f) return false
        return distanceSqToPolygonBoundary(x, z, plotPolygon) <= marginM * marginM
    }

    fun containsApronPoint(x: Float, z: Float, marginM: Float = 0f): Boolean =
        containsPlotPoint(x, z, marginM) && apronBounds.contains(x, z, marginM)

    companion object {
        fun pointInPolygon(px: Float, pz: Float, poly: List<TerminalPoint2D>): Boolean {
            if (poly.size < 3) return false
            var inside = false
            var j = poly.lastIndex
            for (i in poly.indices) {
                val xi = poly[i].x
                val zi = poly[i].z
                val xj = poly[j].x
                val zj = poly[j].z
                val intersect = ((zi > pz) != (zj > pz)) &&
                    (px < (xj - xi) * (pz - zi) / ((zj - zi).takeIf { abs(it) > 1e-6f } ?: 1e-6f) + xi)
                if (intersect) inside = !inside
                j = i
            }
            return inside
        }

        fun distanceSqToPolygonBoundary(px: Float, pz: Float, poly: List<TerminalPoint2D>): Float {
            var bestSq = Float.POSITIVE_INFINITY
            for (i in poly.indices) {
                val a = poly[i]
                val b = poly[(i + 1) % poly.size]
                val dx = b.x - a.x
                val dz = b.z - a.z
                val lenSq = dx * dx + dz * dz
                val t = if (lenSq < 1e-6f) 0f else (((px - a.x) * dx + (pz - a.z) * dz) / lenSq).coerceIn(0f, 1f)
                val qx = a.x + dx * t
                val qz = a.z + dz * t
                val dSq = (px - qx) * (px - qx) + (pz - qz) * (pz - qz)
                if (dSq < bestSq) bestSq = dSq
            }
            return bestSq
        }
    }
}

/**
 * Authoritative registry for all 7 Thrissur district bus terminals backed by `assets/terminals.json`.
 * Works transparently both on Android (via AssetManager) and in JVM unit tests (via direct asset file resolution).
 */
object BusTerminalRegistry {
    internal const val GATE_APRON_OVERLAP_M = 1.2f
    internal const val GATE_STRAIGHT_APPROACH_M = 5f
    internal const val GATE_ROAD_HALF_WIDTH_M = 5.10f
    internal const val GATE_TRANSITION_DEPTH_M = 6f
    internal const val GATE_TRANSITION_HALF_WIDTH_M = 6.80f

    const val ID_TRIPRAYAR = "triprayar_bus_stand"
    const val ID_CHAVAKKAD = "chavakkad_bus_stand"
    const val ID_CHALAKUDY = "chalakudy_bus_stand"
    const val ID_ANGAMALY = "angamaly_bus_stand"
    const val ID_MUNNAR = "munnar_bus_stand"
    const val ID_GURUVAYUR = "guruvayur_bus_stand"
    const val ID_SAKTHAN = "sakthan_thampuran_bus_stand"
    const val ID_VADAKKE = "vadakke_bus_stand"
    const val ID_SHORANUR = "shoranur_bus_stand"
    const val ID_OTTAPALAM = "ottapalam_bus_stand"
    const val ID_THIRUVILWAMALA = "thiruvilwamala_bus_stand"
    const val ID_PALAKKAD = "palakkad_bus_stand"

    @Volatile
    private var cachedTerminals: List<BusTerminalSpec>? = null

    @Volatile
    private var cachedById: Map<String, BusTerminalSpec> = emptyMap()

    @Volatile
    private var cachedEntryRoads: Set<String> = emptySet()

    @Volatile
    private var cachedExitRoads: Set<String> = emptySet()

    @Volatile
    private var appContext: Context? = null

    fun getAppContext(): Context? = appContext

    fun setAppContext(context: Context) {
        appContext = context.applicationContext
    }

    fun installBakedTerminals(context: Context?, parsed: List<BusTerminalSpec>) {
        if (context != null) appContext = context.applicationContext
        if (parsed.isEmpty()) return
        synchronized(this) {
            cachedTerminals = parsed
            cachedById = parsed.associateBy { it.id }
            cachedEntryRoads = parsed.map { it.entryRoadId }.toSet()
            cachedExitRoads = parsed.map { it.exitRoadId }.toSet()
        }
    }

    fun ensureLoaded(context: Context? = null): List<BusTerminalSpec> {
        if (context != null) appContext = context.applicationContext
        cachedTerminals?.let { return it }
        synchronized(this) {
            cachedTerminals?.let { return it }
            val jsonText = loadJsonText(context)
            val parsed = parseJson(jsonText)
            cachedTerminals = parsed
            cachedById = parsed.associateBy { it.id }
            cachedEntryRoads = parsed.map { it.entryRoadId }.toSet()
            cachedExitRoads = parsed.map { it.exitRoadId }.toSet()
            return parsed
        }
    }

    fun allTerminals(): List<BusTerminalSpec> = ensureLoaded(null)

    fun findById(id: String): BusTerminalSpec? {
        ensureLoaded(null)
        return cachedById[id]
    }

    fun isInsideAnyTerminalPlot(x: Float, z: Float, marginM: Float = 0f): Boolean {
        val list = ensureLoaded(null)
        for (i in list.indices) {
            if (list[i].containsPlotPoint(x, z, marginM)) return true
        }
        return false
    }

    fun findTerminalContainingPlot(x: Float, z: Float, marginM: Float = 0f): BusTerminalSpec? {
        val list = ensureLoaded(null)
        for (i in list.indices) {
            if (list[i].containsPlotPoint(x, z, marginM)) return list[i]
        }
        return null
    }

    fun isInsideAnyTerminalApron(x: Float, z: Float, marginM: Float = 0f): Boolean {
        val list = ensureLoaded(null)
        for (i in list.indices) {
            if (list[i].containsApronPoint(x, z, marginM)) return true
        }
        return false
    }

    fun isTerminalEntryRoad(roadId: String): Boolean {
        ensureLoaded(null)
        return roadId in cachedEntryRoads
    }

    fun isTerminalExitRoad(roadId: String): Boolean {
        ensureLoaded(null)
        return roadId in cachedExitRoads
    }

    fun isTerminalAccessRoad(roadId: String): Boolean {
        ensureLoaded(null)
        return roadId in cachedEntryRoads || roadId in cachedExitRoads
    }

    /**
     * Returns true when a RoadEndCap corresponds to the interior terminal apron gate mouth
     * (so asphalt connects seamlessly into the open concrete apron without a blocking end-cap barricade).
     */
    fun isTerminalGateEndCap(roadId: String, isStart: Boolean): Boolean {
        ensureLoaded(null)
        if (!isStart && roadId in cachedEntryRoads) return true
        if (isStart && roadId in cachedExitRoads) return true
        return false
    }

    private fun loadJsonText(context: Context?): String {
        if (context != null) {
            runCatching {
                return context.assets.open("terminals.json").bufferedReader(Charsets.UTF_8).use { it.readText() }
            }
        }
        val candidates = listOf(
            File("src/main/assets/terminals.json"),
            File("app/src/main/assets/terminals.json"),
            File("/app/applet/app/src/main/assets/terminals.json")
        )
        for (f in candidates) {
            if (f.exists()) return f.readText(Charsets.UTF_8)
        }
        val stream = BusTerminalRegistry::class.java.classLoader?.getResourceAsStream("assets/terminals.json")
            ?: BusTerminalRegistry::class.java.classLoader?.getResourceAsStream("terminals.json")
        if (stream != null) {
            return stream.bufferedReader(Charsets.UTF_8).use { it.readText() }
        }
        error("Could not locate assets/terminals.json")
    }

    @Suppress("UNCHECKED_CAST")
    fun parseJson(rawJson: String): List<BusTerminalSpec> {
        val root = ThrissurRoadRepository.PureJsonParser(rawJson).parseValue() as Map<String, Any?>
        val arr = root["terminals"] as List<Map<String, Any?>>
        val out = ArrayList<BusTerminalSpec>(arr.size)
        fun num(m: Map<String, Any?>, key: String): Float = (m[key] as Number).toFloat()
        for (i in 0 until arr.size) {
            val obj = arr[i]
            val centerObj = obj["center"] as Map<String, Any?>
            val mapObj = obj["mapPosition"] as Map<String, Any?>
            val apronObj = obj["apronBounds"] as Map<String, Any?>
            val entryObj = obj["entryPoint"] as Map<String, Any?>
            val exitObj = obj["exitPoint"] as Map<String, Any?>

            val polyArr = obj["plotPolygon"] as List<Map<String, Any?>>
            val poly = ArrayList<TerminalPoint2D>(polyArr.size)
            for (p in 0 until polyArr.size) {
                val pt = polyArr[p]
                poly.add(TerminalPoint2D(num(pt, "x"), num(pt, "z")))
            }

            val baysArr = obj["bays"] as List<Map<String, Any?>>
            val bays = ArrayList<TerminalBaySpec>(baysArr.size)
            for (b in 0 until baysArr.size) {
                val bo = baysArr[b]
                val destArr = bo["destinations"] as List<Any?>
                val dests = ArrayList<String>(destArr.size)
                for (d in 0 until destArr.size) dests.add(destArr[d] as String)
                bays.add(
                    TerminalBaySpec(
                        bayNumber = (bo["bayNumber"] as Number).toInt(),
                        zone = bo["zone"] as String,
                        cx = num(bo, "cx"),
                        cz = num(bo, "cz"),
                        headingRad = num(bo, "headingRad"),
                        destinations = dests
                    )
                )
            }

            out.add(
                BusTerminalSpec(
                    id = obj["id"] as String,
                    englishName = obj["englishName"] as String,
                    malayalamName = obj["malayalamName"] as String,
                    town = obj["town"] as String,
                    styleId = obj["styleId"] as String,
                    roofType = obj["roofType"] as String,
                    paletteId = obj["paletteId"] as String,
                    widthM = num(obj, "widthM"),
                    depthM = num(obj, "depthM"),
                    orientationYawRad = num(obj, "orientationYawRad"),
                    center = Vec3(num(centerObj, "x"), num(centerObj, "y"), num(centerObj, "z")),
                    mapPosition = TerminalPoint2D(num(mapObj, "x"), num(mapObj, "z")),
                    plotPolygon = poly,
                    apronBounds = TerminalBounds2D(
                        minX = num(apronObj, "minX"),
                        maxX = num(apronObj, "maxX"),
                        minZ = num(apronObj, "minZ"),
                        maxZ = num(apronObj, "maxZ")
                    ),
                    entryRoadId = obj["entryRoadId"] as String,
                    exitRoadId = obj["exitRoadId"] as String,
                    entryPoint = Vec3(num(entryObj, "x"), num(entryObj, "y"), num(entryObj, "z")),
                    entryHeadingRad = num(obj, "entryHeadingRad"),
                    entryDirectionLabel = obj["entryDirectionLabel"] as String,
                    exitPoint = Vec3(num(exitObj, "x"), num(exitObj, "y"), num(exitObj, "z")),
                    exitHeadingRad = num(obj, "exitHeadingRad"),
                    exitDirectionLabel = obj["exitDirectionLabel"] as String,
                    bays = bays
                )
            )
        }
        return out
    }
}
