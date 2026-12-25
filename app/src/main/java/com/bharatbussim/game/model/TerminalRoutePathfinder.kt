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
 * connecting any player bus position to the selected terminal entry gate.
 */
object TerminalRoutePathfinder {

    // Keep the existing directed graph and terminal gates. Exclude the two
    // competing through links for a service selected on the stand map.
    enum class Approach(val label: String, vararg val avoid: String) {
        SHORANUR("Shoranur – Ottapalam", "THIRUVILWAMALA_OTTAPALAM", "KUTHIRAN_PALAKKAD"),
        CHELAKKARA("Chelakkara – Thiruvilwamala – Mayannur – Ottapalam", "SHORANUR_OTTAPALAM", "KUTHIRAN_PALAKKAD"),
        KUTHIRAN_NH544("Kuthiran Tunnel (NH 544)", "SHORANUR_OTTAPALAM", "THIRUVILWAMALA_OTTAPALAM")
    }

    private data class Edge(val to: Int, val cost: Float)

    private data class RoadGraph(
        val roadsRef: List<ThrissurOsmRoad>,
        val nodePos: List<Vec3>,
        val nodesByRoad: Map<String, IntRange>,
        val adj: Array<ArrayList<Edge>>
    )

    @Volatile
    private var cachedGraph: RoadGraph? = null

    fun computeRoute(
        roads: List<ThrissurOsmRoad>,
        fromPos: Vec3,
        target: BusTerminalSpec,
        approach: Approach? = null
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

        val origin = BusTerminalRegistry.findTerminalContainingPlot(fromPos.x, fromPos.z)
        val departure = origin?.takeIf { it.id != target.id }?.let { graph.nodesByRoad[it.exitRoadId] }
        val startNode = findNearestNode(graph.nodePos, fromPos, departure ?: graph.nodePos.indices)
        val goalNode = findNearestNode(
            graph.nodePos, target.entryPoint, graph.nodesByRoad[target.entryRoadId] ?: graph.nodePos.indices
        )

        val avoid = approach?.avoid?.mapNotNull { graph.nodesByRoad["ROAD_PALAKKAD_$it"] }.orEmpty()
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
                if (avoid.any { u in it && e.to in it }) continue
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
        } else if (approach != null || GhatSurface.regionalTrip(target, fromPos)) {
            return TerminalNavRoute(target.id, emptyList(), 0f)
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

    private fun findNearestNode(nodes: List<Vec3>, point: Vec3, candidates: IntRange): Int =
        candidates.minBy { i ->
            val p = nodes[i]
            val dx = p.x - point.x
            val dy = p.y - point.y
            val dz = p.z - point.z
            dx * dx + dy * dy + dz * dz
        }

    private fun getOrBuildGraph(roads: List<ThrissurOsmRoad>): RoadGraph {
        cachedGraph?.let { if (it.roadsRef === roads) return it }
        synchronized(this) {
            cachedGraph?.let { if (it.roadsRef === roads) return it }

            val nodes = ArrayList<Vec3>()
            val nodesByRoad = HashMap<String, IntRange>()
            val adjList = ArrayList<ArrayList<Edge>>()

            fun connect(a: Int, b: Int) {
                val delta = nodes[b] - nodes[a]
                adjList[a].add(Edge(b, delta.lengthXZ().coerceAtLeast(0.01f)))
            }

            for (road in roads) {
                if (road.frames.size < 2) continue
                val first = nodes.size
                for (frame in road.frames) {
                    nodes.add(frame.pos)
                    adjList.add(ArrayList(3))
                }
                val range = first until nodes.size
                nodesByRoad[road.id] = range
                val direction = road.oneWayDirection
                for (node in first until range.last) {
                    if (direction >= 0) connect(node, node + 1)
                    if (direction <= 0) connect(node + 1, node)
                }
                if (road.closedLoop) {
                    if (direction >= 0) connect(range.last, first)
                    if (direction <= 0) connect(first, range.last)
                }
            }

            for (junction in ThrissurRoadRepository.getJunctionBellmouths()) {
                val branch = nodesByRoad[junction.branchRoadId] ?: continue
                val trunk = nodesByRoad[junction.trunkRoadId] ?: continue
                val branchTip = branch.elementAtOrNull(junction.bTipIdx) ?: continue
                val trunkCenter = trunk.elementAtOrNull(junction.tCenterIdx) ?: continue
                val gate = GhatSurface.regionalOrPalakkad(junction.branchRoadId) && junction.branchRoadId.contains("_TERMINAL_")
                if (!gate || !junction.isBranchStart) connect(branchTip, trunkCenter)
                if (!gate || junction.isBranchStart) connect(trunkCenter, branchTip)
            }
            for ((fromId, toId) in ThrissurRoadRepository.getContinuationPairs()) {
                val from = nodesByRoad[fromId] ?: continue
                val to = nodesByRoad[toId] ?: continue
                connect(from.last, to.first)
                connect(to.first, from.last)
            }
            for (junction in ThrissurRoadRepository.getMergeGores()) {
                val trunk = nodesByRoad[junction.trunkRoadId] ?: continue
                val left = nodesByRoad[junction.leftBranchId] ?: continue
                val right = nodesByRoad[junction.rightBranchId] ?: continue
                if (junction.trunkAtEnd) {
                    connect(trunk.last, left.first)
                    connect(right.first, trunk.last)
                } else {
                    connect(left.last, trunk.first)
                    connect(trunk.first, right.last)
                }
            }

            return RoadGraph(roads, nodes, nodesByRoad, adjList.toTypedArray()).also { cachedGraph = it }
        }
    }
}
