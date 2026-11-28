package com.bharatbussim.game.model

import java.util.PriorityQueue
import kotlin.math.hypot

data class TerminalNavRoute(
    val terminalId: String,
    val points: List<Vec3>,
    val totalDistanceM: Float
)

/**
 * Shortest-path router over the real Thrissur OSM road network (`thrissur_osm_roads.json`)
 * connecting any player bus position to any of the 7 bus terminals' dedicated entry gates.
 */
object TerminalRoutePathfinder {

    private data class Edge(val to: Int, val cost: Float)

    private data class RoadGraph(
        val roadsRef: List<ThrissurOsmRoad>,
        val nodePos: List<Vec3>,
        val adj: Array<ArrayList<Edge>>
    )

    @Volatile
    private var cachedGraph: RoadGraph? = null

    fun computeRoute(
        roads: List<ThrissurOsmRoad>,
        fromPos: Vec3,
        target: BusTerminalSpec
    ): TerminalNavRoute {
        if (roads.isEmpty()) {
            val d = hypot(target.entryPoint.x - fromPos.x, target.entryPoint.z - fromPos.z)
            return TerminalNavRoute(target.id, listOf(fromPos, target.entryPoint), d)
        }
        val graph = getOrBuildGraph(roads)
        val n = graph.nodePos.size
        if (n == 0) {
            val d = hypot(target.entryPoint.x - fromPos.x, target.entryPoint.z - fromPos.z)
            return TerminalNavRoute(target.id, listOf(fromPos, target.entryPoint), d)
        }

        val startNode = findNearestNode(graph.nodePos, fromPos.x, fromPos.z)
        val goalNode = findNearestNode(graph.nodePos, target.entryPoint.x, target.entryPoint.z)

        val dist = FloatArray(n) { Float.POSITIVE_INFINITY }
        val prev = IntArray(n) { -1 }
        dist[startNode] = 0f

        val pq = PriorityQueue<Pair<Int, Float>>(compareBy { it.second })
        pq.add(startNode to 0f)

        while (pq.isNotEmpty()) {
            val (u, d) = pq.poll() ?: break
            if (d > dist[u]) continue
            if (u == goalNode) break
            val edges = graph.adj[u]
            for (i in edges.indices) {
                val e = edges[i]
                val nd = d + e.cost
                if (nd < dist[e.to]) {
                    dist[e.to] = nd
                    prev[e.to] = u
                    pq.add(e.to to nd)
                }
            }
        }

        val path = ArrayList<Vec3>()
        if (dist[goalNode].isFinite()) {
            var cur = goalNode
            while (cur != -1) {
                path.add(graph.nodePos[cur])
                cur = prev[cur]
            }
            path.reverse()
            if (path.firstOrNull()?.let { hypot(it.x - fromPos.x, it.z - fromPos.z) > 4f } == true) {
                path.add(0, fromPos)
            }
            if (path.lastOrNull()?.let { hypot(it.x - target.entryPoint.x, it.z - target.entryPoint.z) > 3f } == true) {
                path.add(target.entryPoint)
            }
        } else {
            path.add(fromPos)
            path.add(target.entryPoint)
        }

        var totalM = 0f
        for (i in 1 until path.size) {
            totalM += hypot(path[i].x - path[i - 1].x, path[i].z - path[i - 1].z)
        }
        return TerminalNavRoute(target.id, path, totalM)
    }

    fun directDistanceMeters(from: Vec3, terminal: BusTerminalSpec): Float =
        hypot(terminal.entryPoint.x - from.x, terminal.entryPoint.z - from.z)

    private fun findNearestNode(nodes: List<Vec3>, x: Float, z: Float): Int {
        var best = 0
        var bestD2 = Float.POSITIVE_INFINITY
        for (i in nodes.indices) {
            val dx = nodes[i].x - x
            val dz = nodes[i].z - z
            val d2 = dx * dx + dz * dz
            if (d2 < bestD2) {
                bestD2 = d2
                best = i
            }
        }
        return best
    }

    private fun getOrBuildGraph(roads: List<ThrissurOsmRoad>): RoadGraph {
        cachedGraph?.let { if (it.roadsRef === roads) return it }
        synchronized(this) {
            cachedGraph?.let { if (it.roadsRef === roads) return it }

            val nodes = ArrayList<Vec3>(2048)
            val roadOfNode = ArrayList<Int>(2048)
            val adjList = ArrayList<ArrayList<Edge>>(2048)

            fun addNode(p: Vec3, roadIdx: Int): Int {
                val id = nodes.size
                nodes.add(p)
                roadOfNode.add(roadIdx)
                adjList.add(ArrayList(4))
                return id
            }

            fun connect(a: Int, b: Int, cost: Float) {
                adjList[a].add(Edge(b, cost))
                adjList[b].add(Edge(a, cost))
            }

            // Sample every road at ~40m intervals (preserving start & end points exactly)
            for (rIdx in roads.indices) {
                val road = roads[rIdx]
                val pts = road.points
                if (pts.size < 2) continue
                var prevId = addNode(pts[0], rIdx)
                var accum = 0f
                for (i in 1 until pts.size) {
                    val segLen = hypot(pts[i].x - pts[i - 1].x, pts[i].z - pts[i - 1].z)
                    accum += segLen
                    val isLast = (i == pts.lastIndex)
                    if (isLast || accum >= 42f) {
                        val curId = addNode(pts[i], rIdx)
                        connect(prevId, curId, accum.coerceAtLeast(1f))
                        prevId = curId
                        accum = 0f
                    }
                }
            }

            // Spatial-hash cross-road junction links within 34m
            val cellSize = 36f
            val invCell = 1f / cellSize
            val buckets = HashMap<Long, ArrayList<Int>>(nodes.size)
            for (i in nodes.indices) {
                val gx = kotlin.math.floor(nodes[i].x * invCell).toInt()
                val gz = kotlin.math.floor(nodes[i].z * invCell).toInt()
                val key = (gx.toLong() shl 32) or (gz.toLong() and 0xFFFFFFFFL)
                buckets.getOrPut(key) { ArrayList(4) }.add(i)
            }
            val linkRadius = 34f
            val linkRadiusSq = linkRadius * linkRadius
            for (i in nodes.indices) {
                val p = nodes[i]
                val rI = roadOfNode[i]
                val gx = kotlin.math.floor(p.x * invCell).toInt()
                val gz = kotlin.math.floor(p.z * invCell).toInt()
                for (dxCell in -1..1) {
                    for (dzCell in -1..1) {
                        val key = ((gx + dxCell).toLong() shl 32) or ((gz + dzCell).toLong() and 0xFFFFFFFFL)
                        val list = buckets[key] ?: continue
                        for (k in list.indices) {
                            val j = list[k]
                            if (j <= i || roadOfNode[j] == rI) continue
                            val q = nodes[j]
                            val dx = q.x - p.x
                            val dz = q.z - p.z
                            val d2 = dx * dx + dz * dz
                            if (d2 <= linkRadiusSq) {
                                connect(i, j, hypot(dx, dz).coerceAtLeast(1f))
                            }
                        }
                    }
                }
            }

            return RoadGraph(roads, nodes, adjList.toTypedArray()).also { cachedGraph = it }
        }
    }
}
