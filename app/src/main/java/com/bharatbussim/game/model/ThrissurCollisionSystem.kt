package com.bharatbussim.game.model

import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.floor
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin
import kotlin.math.sqrt

enum class ImpactMaterial(val displayLabel: String) {
    CONCRETE_BUILDING("Building"),
    TREE_WOOD("Tree"),
    METAL_SIGN_POLE("Signboard Post"),
    STONE_WALL("Compound Wall"),
    ROAD_KERB("Roadside Kerb"),
    TRAFFIC_VEHICLE("Traffic Vehicle")
}

data class CollisionResult(
    val resolvedPos: Vec3,
    val hit: Boolean,
    val material: ImpactMaterial = ImpactMaterial.CONCRETE_BUILDING,
    val normalX: Float = 0f,
    val normalZ: Float = 0f,
    val impactSpeedMps: Float = 0f,
    val obstacleLabel: String = ""
)

data class ObbObstacleInput(
    val cx: Float,
    val cz: Float,
    val cosYaw: Float,
    val sinYaw: Float,
    val halfX: Float,
    val halfZ: Float,
    val material: ImpactMaterial,
    val label: String
)

data class CircleObstacleInput(
    val cx: Float,
    val cz: Float,
    val radius: Float,
    val material: ImpactMaterial,
    val label: String
)

data class RoadsideBarrierInput(
    val x0: Float,
    val z0: Float,
    val x1: Float,
    val z1: Float,
    val halfThick: Float = 0.65f,
    val label: String = "Roadside Kerb",
    val material: ImpactMaterial = ImpactMaterial.ROAD_KERB
)

/**
 * High-performance spatial-hashed 2D/2.5D solid collision engine for Thrissur District.
 *
 * Represents the 12m Hino RM 2 bus as 3 overlapping spine circles (rear, center, front)
 * for smooth sliding along walls, zero corner snagging, and exact minimum-translation-vector
 * push-out against buildings, terminal walls, gate pillars, trees, signboard poles, and
 * Swaraj Round's inner laterite wall — while preserving every drivable road, bay, and gate portal.
 */
object ThrissurCollisionSystem {

    private sealed class Collider(
        val material: ImpactMaterial,
        val label: String
    ) {
        class Aabb(
            val minX: Float,
            val minZ: Float,
            val maxX: Float,
            val maxZ: Float,
            material: ImpactMaterial,
            label: String
        ) : Collider(material, label)

        class Obb(
            val cx: Float,
            val cz: Float,
            val cosYaw: Float,
            val sinYaw: Float,
            val halfX: Float,
            val halfZ: Float,
            val boundR: Float,
            material: ImpactMaterial,
            label: String
        ) : Collider(material, label)

        class Circle(
            val cx: Float,
            val cz: Float,
            val radius: Float,
            material: ImpactMaterial,
            label: String
        ) : Collider(material, label)

        class Segment(
            val x0: Float,
            val z0: Float,
            val x1: Float,
            val z1: Float,
            val dx: Float,
            val dz: Float,
            val lenSq: Float,
            val halfThick: Float,
            material: ImpactMaterial,
            label: String
        ) : Collider(material, label)
    }

    private const val CELL_SIZE = 24.0f
    private const val INV_CELL_SIZE = 1f / CELL_SIZE

    // 12m Hino RM 2 coach spine circle configuration (width ~2.48m, effective collision length ~10.88m)
    private const val BUS_CIRCLE_RADIUS = 1.24f
    private val BUS_SPINE_OFFSETS_Z = floatArrayOf(-4.20f, 0.0f, 4.20f)

    private class FullCollisionInput(
        val buildingObbs: List<ObbObstacleInput>,
        val treeCircles: List<CircleObstacleInput>,
        val signPostCircles: List<CircleObstacleInput>,
        val barrierSegments: List<RoadsideBarrierInput>
    )

    @Volatile
    private var spatialGrid: HashMap<Long, ArrayList<Collider>> = HashMap()

    @Volatile
    private var isBuilt = false

    @Volatile
    private var isFullBuilt = false

    @Volatile
    private var pendingFullData: FullCollisionInput? = null

    private val buildLock = Any()

    private fun cellKey(cx: Int, cz: Int): Long =
        (cx.toLong() shl 32) or (cz.toLong() and 0xFFFFFFFFL)

    fun rebuildStagedNearSpawn(
        spawnX: Float,
        spawnZ: Float,
        radiusM: Float = 1050f,
        buildingObbs: List<ObbObstacleInput>,
        treeCircles: List<CircleObstacleInput>,
        signPostCircles: List<CircleObstacleInput>,
        barrierSegments: List<RoadsideBarrierInput> = emptyList()
    ) {
        val rSq = radiusM * radiusM
        val nearObbs = ArrayList<ObbObstacleInput>(256)
        for (i in 0 until buildingObbs.size) {
            val b = buildingObbs[i]
            val dx = b.cx - spawnX
            val dz = b.cz - spawnZ
            if (dx * dx + dz * dz <= rSq) nearObbs.add(b)
        }
        val nearTrees = ArrayList<CircleObstacleInput>(512)
        for (i in 0 until treeCircles.size) {
            val t = treeCircles[i]
            val dx = t.cx - spawnX
            val dz = t.cz - spawnZ
            if (dx * dx + dz * dz <= rSq) nearTrees.add(t)
        }
        val nearSigns = ArrayList<CircleObstacleInput>(64)
        for (i in 0 until signPostCircles.size) {
            val s = signPostCircles[i]
            val dx = s.cx - spawnX
            val dz = s.cz - spawnZ
            if (dx * dx + dz * dz <= rSq) nearSigns.add(s)
        }
        val nearBarriers = ArrayList<RoadsideBarrierInput>(256)
        for (i in 0 until barrierSegments.size) {
            val b = barrierSegments[i]
            val mx = (b.x0 + b.x1) * 0.5f - spawnX
            val mz = (b.z0 + b.z1) * 0.5f - spawnZ
            if (mx * mx + mz * mz <= rSq) nearBarriers.add(b)
        }
        synchronized(buildLock) {
            pendingFullData = FullCollisionInput(buildingObbs, treeCircles, signPostCircles, barrierSegments)
            isFullBuilt = false
            spatialGrid = buildGridInternal(nearObbs, nearTrees, nearSigns, nearBarriers)
            isBuilt = true
        }
    }

    fun buildFullAsyncIfPending(): Boolean {
        val input = pendingFullData ?: return false
        if (isFullBuilt) return false
        val fullGrid = buildGridInternal(
            input.buildingObbs,
            input.treeCircles,
            input.signPostCircles,
            input.barrierSegments
        )
        synchronized(buildLock) {
            if (pendingFullData === input) {
                spatialGrid = fullGrid
                isBuilt = true
                isFullBuilt = true
                pendingFullData = null
                return true
            }
        }
        return false
    }

    fun ensureFullBuiltNow() {
        if (isFullBuilt) return
        buildFullAsyncIfPending()
    }

    fun getGridStatsForTests(): Pair<Int, Long> {
        val grid = spatialGrid
        var totalRefs = 0L
        for (bucket in grid.values) {
            totalRefs += bucket.size
        }
        return grid.size to totalRefs
    }

    fun rebuild(
        buildingObbs: List<ObbObstacleInput>,
        treeCircles: List<CircleObstacleInput>,
        signPostCircles: List<CircleObstacleInput>,
        barrierSegments: List<RoadsideBarrierInput> = emptyList()
    ) {
        val grid = buildGridInternal(buildingObbs, treeCircles, signPostCircles, barrierSegments)
        synchronized(buildLock) {
            spatialGrid = grid
            isBuilt = true
            isFullBuilt = true
            pendingFullData = null
        }
    }

    private fun buildGridInternal(
        buildingObbs: List<ObbObstacleInput>,
        treeCircles: List<CircleObstacleInput>,
        signPostCircles: List<CircleObstacleInput>,
        barrierSegments: List<RoadsideBarrierInput> = emptyList()
    ): HashMap<Long, ArrayList<Collider>> {
        val grid = HashMap<Long, ArrayList<Collider>>(1024)

        fun register(c: Collider, minX: Float, minZ: Float, maxX: Float, maxZ: Float) {
            val gx0 = floor(minX * INV_CELL_SIZE).toInt()
            val gx1 = floor(maxX * INV_CELL_SIZE).toInt()
            val gz0 = floor(minZ * INV_CELL_SIZE).toInt()
            val gz1 = floor(maxZ * INV_CELL_SIZE).toInt()
            for (gx in gx0..gx1) {
                for (gz in gz0..gz1) {
                    grid.getOrPut(cellKey(gx, gz)) { ArrayList(8) }.add(c)
                }
            }
        }

        fun addAabb(minX: Float, minZ: Float, maxX: Float, maxZ: Float, mat: ImpactMaterial, label: String) {
            val c = Collider.Aabb(minX, minZ, maxX, maxZ, mat, label)
            register(c, minX, minZ, maxX, maxZ)
        }

        fun addCircle(cx: Float, cz: Float, r: Float, mat: ImpactMaterial, label: String) {
            val c = Collider.Circle(cx, cz, r, mat, label)
            register(c, cx - r, cz - r, cx + r, cz + r)
        }

        fun addWallPolyline(pts: List<Pair<Float, Float>>, halfThick: Float, mat: ImpactMaterial, label: String) {
            for (i in 0 until pts.size - 1) {
                val (x0, z0) = pts[i]
                val (x1, z1) = pts[i + 1]
                val dx = x1 - x0
                val dz = z1 - z0
                val lenSq = dx * dx + dz * dz
                if (lenSq < 0.002f) continue
                val seg = Collider.Segment(x0, z0, x1, z1, dx, dz, lenSq, halfThick, mat, label)
                register(
                    seg,
                    min(x0, x1) - halfThick,
                    min(z0, z1) - halfThick,
                    max(x0, x1) + halfThick,
                    max(z0, z1) + halfThick
                )
            }
        }

        // =====================================================================
        // 1. PRESERVED RAIL VIADUCT PIERS & TRAFFIC SIGNAL MAST
        //    (Legacy Sakthan Terminal, Vadakke Stand, Thrissur Railway Station & Swaraj Wall colliders removed)
        // =====================================================================
        // Poothole Southern Railway Viaduct concrete piers (strictly outside flat M.G. Road at Z=-25.5..-8.1!)
        for (pz in floatArrayOf(-31.5f, -2.5f)) {
            addAabb(-115.6f, pz - 0.85f, -113.9f, pz + 0.85f, ImpactMaterial.CONCRETE_BUILDING, "Poothole Rail Viaduct Pier")
            addAabb(-110.1f, pz - 0.85f, -108.4f, pz + 0.85f, ImpactMaterial.CONCRETE_BUILDING, "Poothole Rail Viaduct Pier")
        }

        // Manikandanal Traffic Signal Mast on M.O. Road South approach
        addCircle(9.6f, -63.0f, 0.45f, ImpactMaterial.METAL_SIGN_POLE, "Manikandanal Signal Post")

        // =====================================================================
        // 5. ZONE 3: PALIYEKKARA 12-LANE FASTag TOLL PLAZA, OLLUR ROB, KURUMALI & CHALAKUDY BRIDGES + GURUVAYUR
        //    Every active toll lane (4.04m clear), outer bypass lane, and bridge carriageway stays 100% unobstructed!
        // =====================================================================
        val tollX = 999.5f
        val tollZ = -1806.0f
        // 13 Concrete Barrier Islands (iIdx = 0..12, physical half-width 0.54m leaving 4.32m clear in every 5.40m lane pitch!)
        for (iIdx in 0..12) {
            val ix = tollX + (iIdx - 6) * 5.40f
            addAabb(ix - 0.54f, tollZ - 10.6f, ix + 0.54f, tollZ + 10.6f, ImpactMaterial.CONCRETE_BUILDING, "Paliakkara Toll Island")
        }
        // Twin 25m High-Mast Floodlight Towers strictly outside the 2 Free Outer Bypass Lanes (X = 953.0 & 1046.0)
        addCircle(953.0f, tollZ + 14.0f, 0.55f, ImpactMaterial.METAL_SIGN_POLE, "Toll High-Mast Light")
        addCircle(1046.0f, tollZ + 14.0f, 0.55f, ImpactMaterial.METAL_SIGN_POLE, "Toll High-Mast Light")
        // 2-Storey Paliakkara Toll Admin & Control Building (East of East Bypass Lane)
        addAabb(1047.5f, tollZ - 18.0f, 1061.5f, tollZ + 14.0f, ImpactMaterial.CONCRETE_BUILDING, "Paliakkara Toll Admin Building")

        // Ollur Railway Overbridge (ROB) Side Parapets & Median (outside 27.6m 6-lane ROB deck)
        val ollurLeftParapet = listOf(
            Pair(955.65f - 14.20f, -1330.0f),
            Pair(958.85f - 14.20f, -1430.0f),
            Pair(962.05f - 14.20f, -1530.0f)
        )
        val ollurRightParapet = listOf(
            Pair(955.65f + 14.20f, -1330.0f),
            Pair(958.85f + 14.20f, -1430.0f),
            Pair(962.05f + 14.20f, -1530.0f)
        )
        addWallPolyline(ollurLeftParapet, 0.38f, ImpactMaterial.STONE_WALL, "Ollur ROB Parapet")
        addWallPolyline(ollurRightParapet, 0.38f, ImpactMaterial.STONE_WALL, "Ollur ROB Parapet")

        // Kurumali River Bridge (Puthukkad, X = 1366.0, Z = -2120..-2380) Side Parapets & Central Median Barrier
        addWallPolyline(listOf(Pair(1366.0f - 14.25f, -2120.0f), Pair(1366.0f - 14.25f, -2380.0f)), 0.38f, ImpactMaterial.STONE_WALL, "Kurumali Bridge Parapet")
        addWallPolyline(listOf(Pair(1366.0f + 14.25f, -2120.0f), Pair(1366.0f + 14.25f, -2380.0f)), 0.38f, ImpactMaterial.STONE_WALL, "Kurumali Bridge Parapet")
        addWallPolyline(listOf(Pair(1366.0f, -2125.0f), Pair(1366.0f, -2375.0f)), 0.42f, ImpactMaterial.STONE_WALL, "Kurumali Bridge Median")

        // 280m Chalakudy River Bridge (X = 2596.0, Z = -4840..-5240) Side Parapets & Central Median Barrier
        addWallPolyline(listOf(Pair(2596.0f - 14.25f, -4840.0f), Pair(2596.0f - 14.25f, -5240.0f)), 0.38f, ImpactMaterial.STONE_WALL, "Chalakudy Bridge Parapet")
        addWallPolyline(listOf(Pair(2596.0f + 14.25f, -4840.0f), Pair(2596.0f + 14.25f, -5240.0f)), 0.38f, ImpactMaterial.STONE_WALL, "Chalakudy Bridge Parapet")
        addWallPolyline(listOf(Pair(2596.0f, -4845.0f), Pair(2596.0f, -5235.0f)), 0.42f, ImpactMaterial.STONE_WALL, "Chalakudy Bridge Median")

        // =====================================================================
        // 5B. ZONE 4: ENAMAVU REGULATOR BRIDGE & BHARATHAPPUZHA BRIDGES (preserved)
        //     (Legacy Chalakudy Shelter, Muthuvara LC, Guruvayur Temple & Bus Terminal colliders removed)
        // =====================================================================
        // Enamavu Sluice Regulator Bridge Side Parapets (strictly outside Z = 113.0 ± 5.25m road deck!)
        addWallPolyline(listOf(Pair(-1555.0f, 113.0f - 5.55f), Pair(-1735.0f, 113.0f - 5.55f)), 0.30f, ImpactMaterial.STONE_WALL, "Enamavu Bridge Parapet")
        addWallPolyline(listOf(Pair(-1555.0f, 113.0f + 5.55f), Pair(-1735.0f, 113.0f + 5.55f)), 0.30f, ImpactMaterial.STONE_WALL, "Enamavu Bridge Parapet")

        // Bharathappuzha Modern Roadway Bridge Side Parapets on SH 22 (X = 100.0 ± 5.95m, Z = 2630..2950)
        addWallPolyline(listOf(Pair(100.0f - 5.95f, 2630.0f), Pair(100.0f - 5.95f, 2950.0f)), 0.34f, ImpactMaterial.STONE_WALL, "Bharathappuzha Bridge Parapet")
        addWallPolyline(listOf(Pair(100.0f + 5.95f, 2630.0f), Pair(100.0f + 5.95f, 2950.0f)), 0.34f, ImpactMaterial.STONE_WALL, "Bharathappuzha Bridge Parapet")

        // =====================================================================
        // 5C. ZONE 5: NH 66 COASTAL CORRIDOR, NATTIKA 10-LANE TOLL PLAZA, CHETTUVA BRIDGE,
        //     TRIPRAYAR CANOLI CANAL BRIDGE & KOTTAPURAM NW-3 HIGH-CLEARANCE BRIDGE
        //     Every active toll lane (4.36m physical clear), outer bypass lane, and bridge lane stays 100% clear!
        // =====================================================================
        val natX = -2536.0f
        val natZ = -1850.0f
        // 11 Nattika Toll Concrete Islands (iIdx = 0..10, half-width 0.52m leaving 4.36m clear per 5.40m lane!)
        for (iIdx in 0..10) {
            val ix = natX + (iIdx - 5) * 5.40f
            addAabb(ix - 0.52f, natZ - 10.2f, ix + 0.52f, natZ + 10.2f, ImpactMaterial.CONCRETE_BUILDING, "Nattika Toll Island")
        }
        // Twin Nattika High-Mast Floodlight Towers strictly outside West & East Outer Bypass Lanes
        addCircle(natX - 39.2f, natZ + 15.0f, 0.55f, ImpactMaterial.METAL_SIGN_POLE, "Nattika Toll High-Mast")
        addCircle(natX + 39.2f, natZ + 15.0f, 0.55f, ImpactMaterial.METAL_SIGN_POLE, "Nattika Toll High-Mast")

        // Chettuva Backwaters Bridge Side Parapets & Central Median Divider (X = -3664.0 ± 14.25m, Z = 35..395)
        addWallPolyline(listOf(Pair(-3664.0f - 14.25f, 35.0f), Pair(-3664.0f - 14.25f, 395.0f)), 0.38f, ImpactMaterial.STONE_WALL, "Chettuva Bridge Parapet")
        addWallPolyline(listOf(Pair(-3664.0f + 14.25f, 35.0f), Pair(-3664.0f + 14.25f, 395.0f)), 0.38f, ImpactMaterial.STONE_WALL, "Chettuva Bridge Parapet")
        addWallPolyline(listOf(Pair(-3664.0f, 40.0f), Pair(-3664.0f, 390.0f)), 0.34f, ImpactMaterial.STONE_WALL, "Chettuva Bridge Median")

        // Triprayar Canoli Canal Bridge Side Parapets & Central Median (X = -2220.0 ± 14.25m)
        addWallPolyline(listOf(Pair(-2220.0f - 14.25f, -2555.0f), Pair(-2220.0f - 14.25f, -2765.0f)), 0.38f, ImpactMaterial.STONE_WALL, "Triprayar Canal Bridge Parapet")
        addWallPolyline(listOf(Pair(-2220.0f + 14.25f, -2555.0f), Pair(-2220.0f + 14.25f, -2765.0f)), 0.38f, ImpactMaterial.STONE_WALL, "Triprayar Canal Bridge Parapet")
        addWallPolyline(listOf(Pair(-2220.0f, -2560.0f), Pair(-2220.0f, -2760.0f)), 0.34f, ImpactMaterial.STONE_WALL, "Triprayar Canal Bridge Median")

        // Kottapuram / Kodungallur NW-3 Bridge Side Parapets & Central Median (X = -1520.0 ± 14.25m)
        addWallPolyline(listOf(Pair(-1520.0f - 14.25f, -3780.0f), Pair(-1520.0f - 14.25f, -4320.0f)), 0.38f, ImpactMaterial.STONE_WALL, "Kottapuram Bridge Parapet")
        addWallPolyline(listOf(Pair(-1520.0f + 14.25f, -3780.0f), Pair(-1520.0f + 14.25f, -4320.0f)), 0.38f, ImpactMaterial.STONE_WALL, "Kottapuram Bridge Parapet")
        addWallPolyline(listOf(Pair(-1520.0f, -3785.0f), Pair(-1520.0f, -4315.0f)), 0.36f, ImpactMaterial.STONE_WALL, "Kottapuram Bridge Median")

        // =====================================================================
        // 6. WADAKKANCHERY ROB & SHORANUR JUNCTION RAILWAY STATION (preserved)
        //    (Legacy Puthanpally Basilica, Wadakkanchery Town shops & Shoranur Bus Terminal removed)
        // =====================================================================
        // Wadakkanchery ROB West & East Crash Parapets (X = 85.85 & 98.15, Z = 1520..1840)
        addWallPolyline(listOf(Pair(85.80f, 1520.0f), Pair(85.80f, 1840.0f)), 0.34f, ImpactMaterial.STONE_WALL, "Wadakkanchery ROB Parapet")
        addWallPolyline(listOf(Pair(98.20f, 1520.0f), Pair(98.20f, 1840.0f)), 0.34f, ImpactMaterial.STONE_WALL, "Wadakkanchery ROB Parapet")

        // Shoranur Junction Railway Station (SRR) (X = 16..74, Z = 3165..3310)
        // East Wall Portals OPEN: South ENTRY (Z = 3192..3204), North EXIT (Z = 3266..3278)
        addAabb(14.2f, 3168.0f, 44.6f, 3306.0f, ImpactMaterial.CONCRETE_BUILDING, "Shoranur Junction Station")
        addWallPolyline(listOf(Pair(16.0f, 3165.0f), Pair(74.0f, 3165.0f)), 0.25f, ImpactMaterial.STONE_WALL, "Shoranur Station Wall")
        addWallPolyline(listOf(Pair(16.0f, 3310.0f), Pair(74.0f, 3310.0f)), 0.25f, ImpactMaterial.STONE_WALL, "Shoranur Station Wall")
        addWallPolyline(listOf(Pair(74.0f, 3165.0f), Pair(74.0f, 3191.4f)), 0.25f, ImpactMaterial.STONE_WALL, "Shoranur Station Wall")
        addWallPolyline(listOf(Pair(74.0f, 3204.6f), Pair(74.0f, 3265.4f)), 0.25f, ImpactMaterial.STONE_WALL, "Shoranur Station Wall")
        addWallPolyline(listOf(Pair(74.0f, 3278.6f), Pair(74.0f, 3310.0f)), 0.25f, ImpactMaterial.STONE_WALL, "Shoranur Station Wall")
        // Shoranur Station Gate Pillars, Guard Booth & Portico Columns
        addAabb(73.45f, 3191.05f, 74.55f, 3191.95f, ImpactMaterial.CONCRETE_BUILDING, "Shoranur Station Entry Pillar")
        addAabb(73.45f, 3204.05f, 74.55f, 3204.95f, ImpactMaterial.CONCRETE_BUILDING, "Shoranur Station Entry Pillar")
        addAabb(73.45f, 3265.05f, 74.55f, 3265.95f, ImpactMaterial.CONCRETE_BUILDING, "Shoranur Station Exit Pillar")
        addAabb(73.45f, 3278.05f, 74.55f, 3278.95f, ImpactMaterial.CONCRETE_BUILDING, "Shoranur Station Exit Pillar")
        addAabb(74.2f, 3232.0f, 77.4f, 3238.0f, ImpactMaterial.CONCRETE_BUILDING, "Shoranur Station Guard Booth")
        var pfColZ = 3202.0f
        while (pfColZ <= 3274.0f) {
            addCircle(49.44f, pfColZ, 0.24f, ImpactMaterial.METAL_SIGN_POLE, "Station Portico Column")
            pfColZ += 12.0f
        }

        // =====================================================================
        // 6B. ZONE 2: KUTHIRAN TWIN TUNNEL (preserved)
        //     (Legacy Mannuthy High-Mast, NH 544 generic median walls & Peechi Dam colliders removed)
        // =====================================================================

        // Kuthiran Twin-Tube Tunnel Portal Piers, Raised Walkways, Vault Walls, Central Rock Mass & Control Building
        // Leaves full 12.0m 3-lane carriageway open inside BOTH Left Tube (Z=1156.0..1168.0) & Right Tube (Z=1112.0..1124.0)!
        // Raised 0.8m walkways & concrete walls start at ±6.0m from each tube centerline. Zero collision on trees!
        addAabb(2159.0f, 1168.0f, 3116.0f, 1182.0f, ImpactMaterial.CONCRETE_BUILDING, "Kuthiran Tunnel Walkway & Wall")
        addAabb(2159.0f, 1124.0f, 3116.0f, 1156.0f, ImpactMaterial.CONCRETE_BUILDING, "Kuthiran Central Rock & Walkway")
        addAabb(2159.0f, 1098.0f, 3116.0f, 1112.0f, ImpactMaterial.CONCRETE_BUILDING, "Kuthiran Tunnel Walkway & Wall")
        // West & East Blue-Roofed Tunnel Control Buildings & Attached White Canopies (>10m clear of both 3-lane roads!)
        addAabb(2147.0f, 1133.4f, 2152.8f, 1143.8f, ImpactMaterial.CONCRETE_BUILDING, "Kuthiran Tunnel Control Building")
        addAabb(3122.2f, 1136.2f, 3128.0f, 1146.6f, ImpactMaterial.CONCRETE_BUILDING, "Kuthiran Tunnel Control Building")

        // Legacy Peechi Check-Post & Peechi Dam compound colliders removed for clean-slate rebuild.

        // =====================================================================
        // 6. ZONE 1 GOOGLE DRIVE 3D BUILDINGS (OBBs)
        // =====================================================================
        for (i in 0 until buildingObbs.size) {
            val b = buildingObbs[i]
            val hx = (b.halfX * 0.94f).coerceAtLeast(0.6f)
            val hz = (b.halfZ * 0.94f).coerceAtLeast(0.6f)
            val boundR = sqrt(hx * hx + hz * hz)
            val obb = Collider.Obb(
                cx = b.cx,
                cz = b.cz,
                cosYaw = b.cosYaw,
                sinYaw = b.sinYaw,
                halfX = hx,
                halfZ = hz,
                boundR = boundR,
                material = b.material,
                label = b.label
            )
            register(obb, b.cx - boundR, b.cz - boundR, b.cx + boundR, b.cz + boundR)
        }

        // =====================================================================
        // 7. TREES (Zone 1 GDrive Trunks + Roadside Trees across Thrissur)
        // =====================================================================
        for (i in 0 until treeCircles.size) {
            val t = treeCircles[i]
            addCircle(t.cx, t.cz, t.radius, t.material, t.label)
        }

        // =====================================================================
        // 8. DIRECTION SIGNBOARD SUPPORT POSTS & OVERHEAD GANTRY COLUMNS
        // =====================================================================
        for (i in 0 until signPostCircles.size) {
            val s = signPostCircles[i]
            addCircle(s.cx, s.cz, s.radius, s.material, s.label)
        }

        // =====================================================================
        // 9. RURAL ROADSIDE TREE-BELT EDGE BARRIERS (keeps vehicles smoothly on road)
        // =====================================================================
        val terminals = runCatching { BusTerminalRegistry.allTerminals() }.getOrElse { emptyList() }
        for (i in 0 until barrierSegments.size) {
            val b = barrierSegments[i]
            val dx = b.x1 - b.x0
            val dz = b.z1 - b.z0
            val lenSq = dx * dx + dz * dz
            if (lenSq < 0.01f) continue
            val mx = (b.x0 + b.x1) * 0.5f
            val mz = (b.z0 + b.z1) * 0.5f
            var skipNearTerminalGate = false
            for (tIdx in 0 until terminals.size) {
                val t = terminals[tIdx]
                if (t.containsApronPoint(mx, mz, marginM = 2.0f) ||
                    t.containsApronPoint(b.x0, b.z0, marginM = 1.6f) ||
                    t.containsApronPoint(b.x1, b.z1, marginM = 1.6f)
                ) {
                    skipNearTerminalGate = true
                    break
                }
                val dex = mx - t.entryPoint.x
                val dez = mz - t.entryPoint.z
                val dxx = mx - t.exitPoint.x
                val dxz = mz - t.exitPoint.z
                if (dex * dex + dez * dez <= 8.5f * 8.5f || dxx * dxx + dxz * dxz <= 8.5f * 8.5f) {
                    skipNearTerminalGate = true
                    break
                }
            }
            if (skipNearTerminalGate) continue
            val seg = Collider.Segment(
                b.x0, b.z0, b.x1, b.z1, dx, dz, lenSq,
                b.halfThick, b.material, b.label
            )
            register(
                seg,
                min(b.x0, b.x1) - b.halfThick,
                min(b.z0, b.z1) - b.halfThick,
                max(b.x0, b.x1) + b.halfThick,
                max(b.z0, b.z1) + b.halfThick
            )
        }

        return grid
    }

    /**
     * Resolves bus collisions against all nearby solid obstacles using 3 spine circles
     * and up to 3 solver passes for clean corner sliding with zero tunneling.
     */
    fun resolveBusCollision(
        candidatePos: Vec3,
        busHeadingRad: Float,
        velX: Float,
        velZ: Float
    ): CollisionResult {
        if (!isBuilt) {
            return CollisionResult(candidatePos, hit = false)
        }
        val grid = spatialGrid
        val sinH = sin(busHeadingRad)
        val cosH = cos(busHeadingRad)

        var posX = candidatePos.x
        var posZ = candidatePos.z

        var anyHit = false
        var bestMaterial = ImpactMaterial.CONCRETE_BUILDING
        var bestLabel = ""
        var strongestPushSq = 0f
        var hitNormX = 0f
        var hitNormZ = 0f

        val checked = HashSet<Collider>(32)

        for (iter in 0 until 4) {
            var iterPushed = false
            for (sIdx in 0 until BUS_SPINE_OFFSETS_Z.size) {
                val offZ = BUS_SPINE_OFFSETS_Z[sIdx]
                val cx = posX + sinH * offZ
                val cz = posZ + cosH * offZ

                val gx0 = floor((cx - BUS_CIRCLE_RADIUS - 1.0f) * INV_CELL_SIZE).toInt()
                val gx1 = floor((cx + BUS_CIRCLE_RADIUS + 1.0f) * INV_CELL_SIZE).toInt()
                val gz0 = floor((cz - BUS_CIRCLE_RADIUS - 1.0f) * INV_CELL_SIZE).toInt()
                val gz1 = floor((cz + BUS_CIRCLE_RADIUS + 1.0f) * INV_CELL_SIZE).toInt()

                checked.clear()
                for (gx in gx0..gx1) {
                    for (gz in gz0..gz1) {
                        val bucket = grid[cellKey(gx, gz)] ?: continue
                        for (bIdx in 0 until bucket.size) {
                            val col = bucket[bIdx]
                            if (!checked.add(col)) continue

                            var pushX = 0f
                            var pushZ = 0f

                            when (col) {
                                is Collider.Aabb -> {
                                    val closestX = cx.coerceIn(col.minX, col.maxX)
                                    val closestZ = cz.coerceIn(col.minZ, col.maxZ)
                                    val dx = cx - closestX
                                    val dz = cz - closestZ
                                    val distSq = dx * dx + dz * dz
                                    if (distSq < BUS_CIRCLE_RADIUS * BUS_CIRCLE_RADIUS) {
                                        if (distSq > 1e-6f) {
                                            val dist = sqrt(distSq)
                                            val pen = BUS_CIRCLE_RADIUS - dist
                                            pushX = (dx / dist) * pen
                                            pushZ = (dz / dist) * pen
                                        } else {
                                            // Circle center strictly inside AABB -> push out along shallowest edge
                                            val dLeft = cx - col.minX
                                            val dRight = col.maxX - cx
                                            val dBot = cz - col.minZ
                                            val dTop = col.maxZ - cz
                                            val m = min(min(dLeft, dRight), min(dBot, dTop))
                                            when (m) {
                                                dLeft -> pushX = -(dLeft + BUS_CIRCLE_RADIUS)
                                                dRight -> pushX = dRight + BUS_CIRCLE_RADIUS
                                                dBot -> pushZ = -(dBot + BUS_CIRCLE_RADIUS)
                                                else -> pushZ = dTop + BUS_CIRCLE_RADIUS
                                            }
                                        }
                                    }
                                }

                                is Collider.Obb -> {
                                    val relX = cx - col.cx
                                    val relZ = cz - col.cz
                                    val maxR = col.boundR + BUS_CIRCLE_RADIUS
                                    if (relX * relX + relZ * relZ < maxR * maxR) {
                                        // Transform circle center into OBB local frame
                                        // World: wx = cx + lx*cos - lz*sin, wz = cz + lx*sin + lz*cos
                                        // Inverse: lx = relX*cos + relZ*sin, lz = -relX*sin + relZ*cos
                                        val lx = relX * col.cosYaw + relZ * col.sinYaw
                                        val lz = -relX * col.sinYaw + relZ * col.cosYaw
                                        val clampedX = lx.coerceIn(-col.halfX, col.halfX)
                                        val clampedZ = lz.coerceIn(-col.halfZ, col.halfZ)
                                        val dlx = lx - clampedX
                                        val dlz = lz - clampedZ
                                        val distSq = dlx * dlx + dlz * dlz
                                        if (distSq < BUS_CIRCLE_RADIUS * BUS_CIRCLE_RADIUS) {
                                            var localPushX = 0f
                                            var localPushZ = 0f
                                            if (distSq > 1e-6f) {
                                                val dist = sqrt(distSq)
                                                val pen = BUS_CIRCLE_RADIUS - dist
                                                localPushX = (dlx / dist) * pen
                                                localPushZ = (dlz / dist) * pen
                                            } else {
                                                val penX = col.halfX - abs(lx)
                                                val penZ = col.halfZ - abs(lz)
                                                if (penX < penZ) {
                                                    localPushX = if (lx >= 0f) penX + BUS_CIRCLE_RADIUS else -(penX + BUS_CIRCLE_RADIUS)
                                                } else {
                                                    localPushZ = if (lz >= 0f) penZ + BUS_CIRCLE_RADIUS else -(penZ + BUS_CIRCLE_RADIUS)
                                                }
                                            }
                                            pushX = localPushX * col.cosYaw - localPushZ * col.sinYaw
                                            pushZ = localPushX * col.sinYaw + localPushZ * col.cosYaw
                                        }
                                    }
                                }

                                is Collider.Circle -> {
                                    val dx = cx - col.cx
                                    val dz = cz - col.cz
                                    val minDist = BUS_CIRCLE_RADIUS + col.radius
                                    val distSq = dx * dx + dz * dz
                                    if (distSq < minDist * minDist) {
                                        if (distSq > 1e-6f) {
                                            val dist = sqrt(distSq)
                                            val pen = minDist - dist
                                            pushX = (dx / dist) * pen
                                            pushZ = (dz / dist) * pen
                                        } else {
                                            pushX = minDist
                                        }
                                    }
                                }

                                is Collider.Segment -> {
                                    val t = (((cx - col.x0) * col.dx + (cz - col.z0) * col.dz) / col.lenSq).coerceIn(0f, 1f)
                                    val px = col.x0 + col.dx * t
                                    val pz = col.z0 + col.dz * t
                                    val dx = cx - px
                                    val dz = cz - pz
                                    val minDist = BUS_CIRCLE_RADIUS + col.halfThick
                                    val distSq = dx * dx + dz * dz
                                    if (distSq < minDist * minDist) {
                                        if (distSq > 1e-6f) {
                                            val dist = sqrt(distSq)
                                            val pen = minDist - dist
                                            pushX = (dx / dist) * pen
                                            pushZ = (dz / dist) * pen
                                        } else {
                                            val len = sqrt(col.lenSq).coerceAtLeast(1e-4f)
                                            pushX = (-col.dz / len) * minDist
                                            pushZ = (col.dx / len) * minDist
                                        }
                                    }
                                }
                            }

                            val pSq = pushX * pushX + pushZ * pushZ
                            if (pSq > 1e-7f) {
                                posX += pushX
                                posZ += pushZ
                                iterPushed = true
                                anyHit = true
                                if (pSq > strongestPushSq) {
                                    strongestPushSq = pSq
                                    val pLen = sqrt(pSq)
                                    hitNormX = pushX / pLen
                                    hitNormZ = pushZ / pLen
                                    bestMaterial = col.material
                                    bestLabel = col.label
                                }
                            }
                        }
                    }
                }
            }
            // Dynamic AI Traffic Vehicle OBB Collision (keeps queued vehicles at toll plazas & railway gates 100% solid!)
            val (trafficBuf, trafficCount) = ThrissurTrafficSystem.getReadSnapshot()
            if (trafficCount > 0) {
                for (tIdx in 0 until trafficCount) {
                    val tv = trafficBuf[tIdx]
                    val dxCenter = posX - tv.cx
                    val dzCenter = posZ - tv.cz
                    if (dxCenter * dxCenter + dzCenter * dzCenter > 17.5f * 17.5f) continue

                    val cosV = cos(tv.headingRad)
                    val sinV = sin(tv.headingRad)
                    val vHalfX = (tv.halfX * 0.94f).coerceAtLeast(0.62f)
                    val vHalfZ = (tv.halfZ * 0.95f).coerceAtLeast(1.15f)
                    val vBoundR = sqrt(vHalfX * vHalfX + vHalfZ * vHalfZ) + BUS_CIRCLE_RADIUS

                    for (sIdx in 0 until BUS_SPINE_OFFSETS_Z.size) {
                        val offZ = BUS_SPINE_OFFSETS_Z[sIdx]
                        val cx = posX + sinH * offZ
                        val cz = posZ + cosH * offZ
                        val relX = cx - tv.cx
                        val relZ = cz - tv.cz
                        if (relX * relX + relZ * relZ >= vBoundR * vBoundR) continue

                        // Local frame matching headingRad = atan2(dirX, dirZ):
                        // local +Z -> (+sinV, +cosV), local +X -> (+cosV, -sinV)
                        val lx = relX * cosV - relZ * sinV
                        val lz = relX * sinV + relZ * cosV
                        val clampedX = lx.coerceIn(-vHalfX, vHalfX)
                        val clampedZ = lz.coerceIn(-vHalfZ, vHalfZ)
                        val dlx = lx - clampedX
                        val dlz = lz - clampedZ
                        val distSq = dlx * dlx + dlz * dlz
                        if (distSq < BUS_CIRCLE_RADIUS * BUS_CIRCLE_RADIUS) {
                            var localPushX = 0f
                            var localPushZ = 0f
                            if (distSq > 1e-6f) {
                                val dist = sqrt(distSq)
                                val pen = BUS_CIRCLE_RADIUS - dist
                                localPushX = (dlx / dist) * pen
                                localPushZ = (dlz / dist) * pen
                            } else {
                                val penX = vHalfX - abs(lx)
                                val penZ = vHalfZ - abs(lz)
                                if (penX < penZ) {
                                    localPushX = if (lx >= 0f) penX + BUS_CIRCLE_RADIUS else -(penX + BUS_CIRCLE_RADIUS)
                                } else {
                                    localPushZ = if (lz >= 0f) penZ + BUS_CIRCLE_RADIUS else -(penZ + BUS_CIRCLE_RADIUS)
                                }
                            }
                            val pushX = localPushX * cosV + localPushZ * sinV
                            val pushZ = -localPushX * sinV + localPushZ * cosV
                            val pSq = pushX * pushX + pushZ * pushZ
                            if (pSq > 1e-7f) {
                                posX += pushX
                                posZ += pushZ
                                iterPushed = true
                                anyHit = true
                                if (pSq > strongestPushSq) {
                                    strongestPushSq = pSq
                                    val pLen = sqrt(pSq)
                                    hitNormX = pushX / pLen
                                    hitNormZ = pushZ / pLen
                                    bestMaterial = ImpactMaterial.TRAFFIC_VEHICLE
                                    bestLabel = tv.label
                                }
                            }
                        }
                    }
                }
            }
            if (!iterPushed) break
        }

        if (!anyHit) {
            return CollisionResult(candidatePos, hit = false)
        }

        // Compute inward impact speed along the collision normal (positive when moving into the obstacle)
        val inwardSpeed = max(0f, -(velX * hitNormX + velZ * hitNormZ))
        return CollisionResult(
            resolvedPos = candidatePos.copy(x = posX, z = posZ),
            hit = true,
            material = bestMaterial,
            normalX = hitNormX,
            normalZ = hitNormZ,
            impactSpeedMps = inwardSpeed,
            obstacleLabel = bestLabel
        )
    }
}
