package com.bharatbussim.game.model

import kotlin.math.floor

/** Immutable after publication. Each cell contains edges, including those crossing cell boundaries. */
internal object GhatSurface {
    private data class Edge(val a: Vec3, val b: Vec3, val radius: Float, val climb: Float)
    @Volatile private var cells: Map<Long, List<Edge>> = emptyMap()

    private fun cell(v: Float) = floor(v / 32f).toInt()
    private fun key(x: Int, z: Int) = (x.toLong() shl 32) xor (z.toLong() and 0xffffffffL)
    fun regional(id: String) = id.startsWith("ROAD_GHAT_")
    fun palakkad(id: String) = id.startsWith("ROAD_PALAKKAD_")
    fun regionalOrPalakkad(id: String) = regional(id) || palakkad(id)

    fun regionalTrip(target: BusTerminalSpec, start: Vec3?): Boolean =
        regionalOrPalakkad(target.entryRoadId) || start?.let { height(it.x, it.z) != null } == true

    fun install(roads: List<ThrissurOsmRoad>) {
        val index = HashMap<Long, MutableList<Edge>>()
        for (road in roads) {
            if (!regionalOrPalakkad(road.id)) continue
            for (i in 1 until road.frames.size) {
                val a = road.frames[i - 1]
                val b = road.frames[i]
                val r = maxOf(a.halfWidthM, b.halfWidthM) + 9f
                val climb = if (road.id == "ROAD_GHAT_NH85")
                    ((a.cumulativeDist - 3830f) / 480f).coerceIn(0f, 1f) else 0f
                val edge = Edge(a.pos, b.pos, r, climb)
                for (x in cell(minOf(a.pos.x, b.pos.x) - r)..cell(maxOf(a.pos.x, b.pos.x) + r))
                    for (z in cell(minOf(a.pos.z, b.pos.z) - r)..cell(maxOf(a.pos.z, b.pos.z) + r))
                        index.getOrPut(key(x, z)) { ArrayList() }.add(edge)
            }
        }
        cells = index
    }

    // Signed gradient in the player's heading. Use the same stacked-road
    // disambiguation as wheel contact, so opposite hairpin legs stay independent.
    data class Load(val climb: Float, val grade: Float) {
        fun driveStep(speed: Float, throttle: Float, drag: Float, dt: Float): Float {
            val limit = (105f - climb * (49f + grade.coerceAtLeast(0f)*215f)) / 3.6f
            val force = minOf(1.9f, 10.6f / maxOf(speed, 1f))
            val drive = throttle * (5.25f + climb * (force - 5.25f))
            val retarder = ((speed - limit + .45f) * 1.8f).coerceIn(0f, 3.0f)
            val accel = drive - drag - 9.81f * grade * climb - retarder * climb
            return (speed + accel * dt).coerceIn(0f, 105f / 3.6f)
        }
    }
    fun load(pos: Vec3, heading: Float): Load? {
        if (pos.x < 11000f || pos.z > -5398f) return null
        var sample: Load? = null
        nearest(pos.x, pos.z, pos.y) { e ->
            if (e.climb > 0f) {
                val d = e.b - e.a
                val along = d.x * kotlin.math.sin(heading) + d.z * kotlin.math.cos(heading)
                sample = Load(e.climb, d.y * along / d.dotXZ(d).coerceAtLeast(.001f))
            }
        }
        return sample
    }

    fun height(x: Float, z: Float, previousY: Float = Float.NaN): Float? {
        if (z > -5398f && (x < 88f || (z < 1450f && (x < 3655f || z < 500f)))) return null
        BusTerminalRegistry.findTerminalContainingPlot(x, z)?.let { return it.entryPoint.y }
        return nearest(x, z, previousY) {}
    }

    private inline fun nearest(x: Float, z: Float, previousY: Float, visit: (Edge) -> Unit): Float? {
        val edges = cells[key(cell(x), cell(z))] ?: return null
        var best = Float.POSITIVE_INFINITY
        var result: Float? = null
        var selected: Edge? = null
        for (e in edges) {
            val dx = e.b.x - e.a.x
            val dz = e.b.z - e.a.z
            val u = x - e.a.x
            val v = z - e.a.z
            val t = ((u*dx + v*dz) / (dx*dx + dz*dz).coerceAtLeast(1e-6f)).coerceIn(0f, 1f)
            val sx = u - t*dx
            val sz = v - t*dz
            val distance = sx*sx + sz*sz
            if (distance > e.radius*e.radius) continue
            val y = e.a.y + t*(e.b.y - e.a.y)
            val dy = if (previousY.isFinite()) y - previousY else 0f
            val score = distance + dy*dy
            if (score < best) {
                best = score
                selected = e
                result = y
            }
        }
        selected?.let(visit)
        return result
    }
}
