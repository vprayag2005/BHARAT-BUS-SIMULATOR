package com.bharatbussim.game.scenery

import com.bharatbussim.game.model.ObbObstacleInput
import com.bharatbussim.game.model.ThrissurRoadRepository
import com.bharatbussim.game.scenery.props.KeralaPropsMeshGenerator
import com.bharatbussim.game.ui.ThrissurFuelStationSystem
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import kotlin.math.cos
import kotlin.math.floor
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.sin

/**
 * Exhaustive full-world audit guaranteeing ZERO party/compound walls overlap, clip into,
 * or override any building OBB, exact 3D vertex mesh (roofs/eaves/awnings/balconies),
 * or building front facade anywhere in the game.
 */
class WallBuildingOverlapAuditTest {

    private fun resolveRepoRoot(): File {
        val cwd = File(System.getProperty("user.dir") ?: ".")
        return when {
            File(cwd, "app/src/main/assets/thrissur_osm_roads.json").exists() -> cwd
            File(cwd.parentFile, "app/src/main/assets/thrissur_osm_roads.json").exists() -> cwd.parentFile
            File("/app/applet/app/src/main/assets/thrissur_osm_roads.json").exists() -> File("/app/applet")
            else -> cwd
        }
    }

    private fun isWallInstance(modelId: String): Boolean =
        modelId == KeralaPropsMeshGenerator.MODEL_STREET_PARTY_WALL ||
            modelId == KeralaPropsMeshGenerator.MODEL_COMPOUND_WALL_GATE

    @Test
    fun zeroWallsOverlapOrOverrideBuildingsAcrossEntireWorld() {
        val root = resolveRepoRoot()
        val roadJson = File(root, "app/src/main/assets/thrissur_osm_roads.json").readText(Charsets.UTF_8)
        val roads = ThrissurRoadRepository.loadFromJson(roadJson)
        assertTrue("Expected >= 25 roads", roads.size >= 25)
        ThrissurFuelStationSystem.ensurePlacements(roads)

        KeralaWorldSceneryProvider.clearCacheForTests()
        val bundle = KeralaWorldSceneryProvider.buildContent(roads)
        val obbs = KeralaWorldSceneryProvider.getBuildingColliders(roads)
        val assets = bundle.assets
        val exactBounds = KeralaWorldSceneryProvider.computeExactMeshBoundsMap(assets)

        val walls = bundle.instances.filter { isWallInstance(it.modelId) }
        val buildings = bundle.instances.filter { KeralaWorldSceneryProvider.isBuildingOrStructureModel(it.modelId) }

        val cellM = 28.0f
        val invCell = 1f / cellM
        fun pack(gx: Int, gz: Int): Long = (gx.toLong() shl 32) or (gz.toLong() and 0xFFFFFFFFL)

        // Spatial grid of all building OBBs
        val obbGrid = HashMap<Long, ArrayList<ObbObstacleInput>>(2048)
        for (o in obbs) {
            val r = hypot(o.halfX, o.halfZ) + 2.5f
            for (gx in floor((o.cx - r) * invCell).toInt()..floor((o.cx + r) * invCell).toInt()) {
                for (gz in floor((o.cz - r) * invCell).toInt()..floor((o.cz + r) * invCell).toInt()) {
                    obbGrid.getOrPut(pack(gx, gz)) { ArrayList(6) }.add(o)
                }
            }
        }

        // Spatial grid of all building-like SceneryInstances using EXACT 3D vertex mesh bounds
        val bldgGrid = HashMap<Long, ArrayList<SceneryInstance>>(2048)
        for (b in buildings) {
            val eb = exactBounds[b.modelId]
            val sx = b.scale * b.staticWidthScale
            val sz = b.scale
            val hx = max(b.halfX, if (eb != null) (eb.maxX - eb.minX) * 0.5f * sx else 0f)
            val hz = max(b.halfZ, if (eb != null) (eb.maxZ - eb.minZ) * 0.5f * sz else 0f)
            val r = hypot(hx, hz) + 3.0f
            for (gx in floor((b.cx - r) * invCell).toInt()..floor((b.cx + r) * invCell).toInt()) {
                for (gz in floor((b.cz - r) * invCell).toInt()..floor((b.cz + r) * invCell).toInt()) {
                    bldgGrid.getOrPut(pack(gx, gz)) { ArrayList(6) }.add(b)
                }
            }
        }

        var overlapObbCount = 0
        var overlapExactMeshCount = 0
        var blockBuildingFrontCount = 0
        var widePartyWallCount = 0
        var landmarkOverlapCount = 0
        val samples = ArrayList<String>(20)

        for (w in walls) {
            val wa = assets[w.modelId]
            val whx = max(w.halfX, (wa?.halfX ?: 0.5f) * w.scale * w.staticWidthScale)
            val whz = max(w.halfZ, (wa?.halfZ ?: 0.07f) * w.scale)
            val wc = cos(w.yawRad)
            val ws = sin(w.yawRad)
            val isPartyWall = w.modelId == KeralaPropsMeshGenerator.MODEL_STREET_PARTY_WALL

            if (isPartyWall && whx * 2f > 1.35f) {
                widePartyWallCount++
                if (samples.size < 15) {
                    samples.add("WIDE PARTY WALL: width=%.2fm at (%.1f,%.1f)".format(whx * 2f, w.cx, w.cz))
                }
            }

            val lxEnd = w.cx + wc * (whx * 0.94f)
            val lzEnd = w.cz + ws * (whx * 0.94f)
            val rxEnd = w.cx - wc * (whx * 0.94f)
            val rzEnd = w.cz - ws * (whx * 0.94f)
            if (!KeralaTreeCorridorProvider.isClearOfPreservedLandmarks(w.cx, w.cz, allowPaddyZone = false) ||
                !KeralaTreeCorridorProvider.isClearOfPreservedLandmarks(lxEnd, lzEnd, allowPaddyZone = false) ||
                !KeralaTreeCorridorProvider.isClearOfPreservedLandmarks(rxEnd, rzEnd, allowPaddyZone = false)
            ) {
                landmarkOverlapCount++
                if (samples.size < 15) {
                    samples.add("LANDMARK OVERLAP: ${w.modelId} (w=%.2fm) at (%.1f,%.1f)".format(whx * 2f, w.cx, w.cz))
                }
            }

            val r = hypot(whx, whz) + 16.5f
            val gx0 = floor((w.cx - r) * invCell).toInt()
            val gx1 = floor((w.cx + r) * invCell).toInt()
            val gz0 = floor((w.cz - r) * invCell).toInt()
            val gz1 = floor((w.cz + r) * invCell).toInt()

            var hitObb = false
            val checkedObbs = HashSet<ObbObstacleInput>()
            for (gx in gx0..gx1) {
                for (gz in gz0..gz1) {
                    val list = obbGrid[pack(gx, gz)] ?: continue
                    for (o in list) {
                        if (!checkedObbs.add(o)) continue
                        if (KeralaGroundHeightSampler.obbsOverlap2D(
                                w.cx, w.cz, wc, ws, whx, whz,
                                o.cx, o.cz, o.cosYaw, o.sinYaw, o.halfX, o.halfZ,
                                marginM = 0.05f
                            )
                        ) {
                            hitObb = true
                            if (samples.size < 15) {
                                samples.add("OBB overlap: ${w.modelId} (hx=%.2f,hz=%.2f) at (%.1f,%.1f) vs %s at (%.1f,%.1f)".format(whx, whz, w.cx, w.cz, o.label, o.cx, o.cz))
                            }
                            break
                        }
                    }
                    if (hitObb) break
                }
                if (hitObb) break
            }
            if (hitObb) overlapObbCount++

            var hitMesh = false
            var blocksFront = false
            val checkedBldgs = HashSet<SceneryInstance>()
            for (gx in gx0..gx1) {
                for (gz in gz0..gz1) {
                    val list = bldgGrid[pack(gx, gz)] ?: continue
                    for (b in list) {
                        if (!checkedBldgs.add(b)) continue
                        val eb = exactBounds[b.modelId]
                        val sx = b.scale * b.staticWidthScale
                        val sz = b.scale
                        val minX = if (eb != null) minOf(eb.minX * sx, -b.halfX) else -b.halfX
                        val maxX = if (eb != null) maxOf(eb.maxX * sx, b.halfX) else b.halfX
                        val minZ = if (eb != null) minOf(eb.minZ * sz, -b.halfZ) else -b.halfZ
                        val maxZ = if (eb != null) maxOf(eb.maxZ * sz, b.halfZ) else b.halfZ
                        val lcx = (minX + maxX) * 0.5f
                        val lcz = (minZ + maxZ) * 0.5f
                        val bhx = (maxX - minX) * 0.5f
                        val bhz = (maxZ - minZ) * 0.5f
                        val bc = cos(b.yawRad)
                        val bs = sin(b.yawRad)
                        val wcx = b.cx + lcx * bc - lcz * bs
                        val wcz = b.cz + lcx * bs + lcz * bc

                        if (KeralaGroundHeightSampler.obbsOverlap2D(
                                w.cx, w.cz, wc, ws, whx, whz,
                                wcx, wcz, bc, bs, bhx, bhz,
                                marginM = 0.05f
                            )
                        ) {
                            hitMesh = true
                            if (samples.size < 15) {
                                samples.add("EXACT MESH overlap: ${w.modelId} (hx=%.2f,hz=%.2f) at (%.1f,%.1f) vs ${b.modelId} (hx=%.2f,hz=%.2f) at (%.1f,%.1f)".format(whx, whz, w.cx, w.cz, bhx, bhz, wcx, wcz))
                            }
                        }

                        val frontDepth = when {
                            b.modelId.startsWith("bldg_") &&
                                (isPartyWall || !KeralaWorldSceneryProvider.isResidentialHomesteadModel(b.modelId)) -> 14.5f
                            b.modelId.startsWith("bldg_") -> 2.6f
                            else -> 9.5f
                        }
                        val fzLocal = minZ - frontDepth * 0.5f
                        val fcx = b.cx + lcx * bc - fzLocal * bs
                        val fcz = b.cz + lcx * bs + fzLocal * bc
                        if (KeralaGroundHeightSampler.obbsOverlap2D(
                                w.cx, w.cz, wc, ws, whx, whz,
                                fcx, fcz, bc, bs, (bhx - 0.15f).coerceAtLeast(0.5f), frontDepth * 0.5f,
                                marginM = 0f
                            )
                        ) {
                            blocksFront = true
                            if (samples.size < 15) {
                                samples.add("BLOCKS FRONT (${frontDepth}m): ${w.modelId} at (%.1f,%.1f) vs ${b.modelId} at (%.1f,%.1f)".format(w.cx, w.cz, wcx, wcz))
                            }
                        }
                    }
                }
            }
            if (hitMesh) overlapExactMeshCount++
            if (blocksFront) blockBuildingFrontCount++
        }

        val partyCount = walls.count { it.modelId == KeralaPropsMeshGenerator.MODEL_STREET_PARTY_WALL }
        val gateCount = walls.count { it.modelId == KeralaPropsMeshGenerator.MODEL_COMPOUND_WALL_GATE }
        val maxPartyWidth = walls.filter { it.modelId == KeralaPropsMeshGenerator.MODEL_STREET_PARTY_WALL }
            .maxOfOrNull { max(it.halfX, (assets[it.modelId]?.halfX ?: 0.5f) * it.scale * it.staticWidthScale) * 2f } ?: 0f
        println(
            "=== EXACT 3D MESH WALL-BUILDING OVERLAP AUDIT (ALL ${roads.size} ROADS) ===\n" +
                "Total walls: ${walls.size} (party_wall=$partyCount [maxWidth=%.2fm], compound_wall_gate=$gateCount)\n".format(maxPartyWidth) +
                "Total building-like instances: ${buildings.size}, buildingObbs: ${obbs.size}\n" +
                "Wide freestanding party wall slabs (>1.35m): $widePartyWallCount\n" +
                "Walls inside preserved landmark zones: $landmarkOverlapCount\n" +
                "Walls overlapping building OBB: $overlapObbCount\n" +
                "Walls overlapping exact 3D building mesh (incl. roofs/eaves/awnings): $overlapExactMeshCount\n" +
                "Walls blocking deep building/structure front sightline (14.5m/9.5m): $blockBuildingFrontCount\n" +
                samples.joinToString("\n")
        )

        assertEquals("Expected ZERO party walls across the entire game", 0, partyCount)
        assertEquals("Expected ZERO wide freestanding party wall slabs (>1.35m)", 0, widePartyWallCount)
        assertEquals("Expected ZERO walls inside preserved landmark zones", 0, landmarkOverlapCount)
        assertEquals("Expected ZERO walls overlapping building OBBs", 0, overlapObbCount)
        assertEquals("Expected ZERO walls overlapping exact 3D building meshes", 0, overlapExactMeshCount)
        assertEquals("Expected ZERO walls blocking building/structure front sightlines", 0, blockBuildingFrontCount)
    }

    @Test
    fun deepPlaceByPlaceWorldAuditAcrossAll40Roads() {
        val root = resolveRepoRoot()
        val roadJson = File(root, "app/src/main/assets/thrissur_osm_roads.json").readText(Charsets.UTF_8)
        val roads = ThrissurRoadRepository.loadFromJson(roadJson)
        ThrissurFuelStationSystem.ensurePlacements(roads)

        KeralaWorldSceneryProvider.clearCacheForTests()
        val bundle = KeralaWorldSceneryProvider.buildContent(roads)
        val assets = bundle.assets
        val exactBounds = KeralaWorldSceneryProvider.computeExactMeshBoundsMap(assets)
        val instances = bundle.instances

        // 1. Inventory ALL wall/slab/barrier/hoarding/far-wall/chuttumathil/terminal/zone models
        val modelCounts = LinkedHashMap<String, Int>()
        for (inst in instances) {
            modelCounts[inst.modelId] = (modelCounts[inst.modelId] ?: 0) + 1
        }
        val interestingModels = modelCounts.entries.filter { (id, _) ->
            id.contains("wall") || id.contains("chuttumathil") || id.contains("slab") ||
                id.contains("hoarding") || id.contains("banner") || id.contains("wallad") ||
                id.contains("fence") || id.contains("barrier") || id.contains("far_") ||
                id.startsWith("term_")
        }.sortedByDescending { it.value }

        println("=== MODEL INVENTORY (WALLS / SLABS / HOARDINGS / FAR-WALLS / TERMINALS) ===")
        for ((id, cnt) in interestingModels) {
            val a = assets[id]
            println("  %-42s count=%5d  halfX=%.2f halfZ=%.2f h=%.2f".format(id, cnt, a?.halfX ?: 0f, a?.halfZ ?: 0f, a?.heightY ?: 0f))
        }

        // Helper: find nearest road & distance for any (x, z)
        fun nearestRoadLabel(x: Float, z: Float): String {
            var bestId = "UNKNOWN"
            var bestD = Float.POSITIVE_INFINITY
            var bestDistAlong = 0f
            for (r in roads) {
                for (f in r.frames) {
                    val d = hypot(x - f.pos.x, z - f.pos.z)
                    if (d < bestD) {
                        bestD = d
                        bestId = r.id
                        bestDistAlong = f.cumulativeDist
                    }
                }
            }
            return "$bestId@${bestDistAlong.toInt()}m(off=${bestD.toInt()}m)"
        }

        data class MeshBox(
            val idx: Int,
            val inst: SceneryInstance,
            val wcx: Float, val wcz: Float,
            val c: Float, val s: Float,
            val hx: Float, val hz: Float,
            val minY: Float, val maxY: Float
        )

        fun toMeshBox(idx: Int, inst: SceneryInstance): MeshBox {
            if (inst.modelId == KeralaPropsMeshGenerator.MODEL_KSEB_ELECTRIC_POLE) {
                val c = cos(inst.yawRad)
                val s = sin(inst.yawRad)
                return MeshBox(idx, inst, inst.cx, inst.cz, c, s, 0.16f, 0.16f, inst.baseY, inst.baseY + 8.4f * inst.scale)
            }
            val eb = exactBounds[inst.modelId]
            val a = assets[inst.modelId]
            val sx = inst.scale * inst.staticWidthScale
            val sz = inst.scale
            val minX = if (eb != null) eb.minX * sx else -inst.halfX
            val maxX = if (eb != null) eb.maxX * sx else inst.halfX
            val minZ = if (eb != null) eb.minZ * sz else -inst.halfZ
            val maxZ = if (eb != null) eb.maxZ * sz else inst.halfZ
            val lcx = (minX + maxX) * 0.5f
            val lcz = (minZ + maxZ) * 0.5f
            val hx = (maxX - minX) * 0.5f
            val hz = (maxZ - minZ) * 0.5f
            val c = cos(inst.yawRad)
            val s = sin(inst.yawRad)
            val wcx = inst.cx + lcx * c - lcz * s
            val wcz = inst.cz + lcx * s + lcz * c
            val h = (a?.heightY ?: 3.0f) * inst.scale
            return MeshBox(idx, inst, wcx, wcz, c, s, hx, hz, inst.baseY, inst.baseY + h)
        }

        val cellM = 28.0f
        val invCell = 1f / cellM
        fun pack(gx: Int, gz: Int): Long = (gx.toLong() shl 32) or (gz.toLong() and 0xFFFFFFFFL)

        // Spatial grid of ALL bldg_* instances (exact 3D mesh bounds)
        val bldgBoxes = ArrayList<MeshBox>(6000)
        val bldgGrid = HashMap<Long, ArrayList<MeshBox>>(2048)
        for (i in instances.indices) {
            val inst = instances[i]
            if (!inst.modelId.startsWith("bldg_")) continue
            val mb = toMeshBox(i, inst)
            bldgBoxes.add(mb)
            val r = hypot(mb.hx, mb.hz) + 2.0f
            for (gx in floor((mb.wcx - r) * invCell).toInt()..floor((mb.wcx + r) * invCell).toInt()) {
                for (gz in floor((mb.wcz - r) * invCell).toInt()..floor((mb.wcz + r) * invCell).toInt()) {
                    bldgGrid.getOrPut(pack(gx, gz)) { ArrayList(6) }.add(mb)
                }
            }
        }

        // Helper: for large multi-part/hollow meshes (like term_*_compound_wall_v2), verify actual 3D vertices enter building box
        fun largeMeshVerticesHitBldg(inst: SceneryInstance, b: MeshBox): Boolean {
            val a = assets[inst.modelId] ?: return true
            val verts = a.lod0.vertices
            val vCount = a.lod0.vertexCount
            if (vCount <= 0 || verts.isEmpty()) return true
            val stride = verts.size / vCount
            if (stride < 3) return true
            val ic = cos(inst.yawRad)
            val isn = sin(inst.yawRad)
            val sx = inst.scale * inst.staticWidthScale
            val sz = inst.scale
            var k = 0
            while (k + 2 < verts.size) {
                val vx = verts[k] * sx
                val vy = verts[k + 1] * inst.scale + inst.baseY
                val vz = verts[k + 2] * sz
                if (vy >= b.minY + 0.15f && vy <= b.maxY - 0.15f) {
                    val wx = inst.cx + vx * ic - vz * isn
                    val wz = inst.cz + vx * isn + vz * ic
                    val dx = wx - b.wcx
                    val dz = wz - b.wcz
                    val lx = kotlin.math.abs(dx * b.c + dz * b.s)
                    val lz = kotlin.math.abs(-dx * b.s + dz * b.c)
                    if (lx < b.hx - 0.10f && lz < b.hz - 0.10f) return true
                }
                k += stride
            }
            return false
        }

        // 2. Check EVERY non-tree/non-clutter/non-wire instance against ALL bldg_* meshes
        val bldgVsBldgOverlaps = ArrayList<String>()
        val kitWallByModel = LinkedHashMap<String, ArrayList<String>>()
        val propByModel = LinkedHashMap<String, ArrayList<String>>()
        val signOverlaps = ArrayList<String>()
        val farWallOverlaps = ArrayList<String>()

        for (i in instances.indices) {
            val inst = instances[i]
            val id = inst.modelId
            if (id.startsWith("tree_") || id.startsWith("clutter_") || id.startsWith("prop_overhead_wire")) continue
            if (id.startsWith("flora_") && !id.startsWith("flora_far_")) continue

            val mb = toMeshBox(i, inst)
            val r = hypot(mb.hx, mb.hz) + 2.0f
            val checked = HashSet<Int>()
            for (gx in floor((mb.wcx - r) * invCell).toInt()..floor((mb.wcx + r) * invCell).toInt()) {
                for (gz in floor((mb.wcz - r) * invCell).toInt()..floor((mb.wcz + r) * invCell).toInt()) {
                    val list = bldgGrid[pack(gx, gz)] ?: continue
                    for (b in list) {
                        if (b.idx == i || !checked.add(b.idx)) continue
                        if (id.startsWith("bldg_") && b.idx < i) continue

                        if (mb.maxY < b.minY + 0.15f || b.maxY < mb.minY + 0.15f) continue

                        val margin = when {
                            id.startsWith("bldg_") -> -0.65f
                            id.startsWith("sign_") -> -0.35f
                            else -> -0.15f
                        }
                        if (!KeralaGroundHeightSampler.obbsOverlap2D(
                                mb.wcx, mb.wcz, mb.c, mb.s, mb.hx, mb.hz,
                                b.wcx, b.wcz, b.c, b.s, b.hx, b.hz,
                                marginM = margin
                            )
                        ) continue

                        if (id.startsWith("term_") && (mb.hx > 18f || mb.hz > 18f)) {
                            if (!largeMeshVerticesHitBldg(inst, b)) continue
                        }

                        if (id.startsWith("sign_fascia_") || id.startsWith("sign_hoarding_")) {
                            if (kotlin.math.abs(i - b.idx) <= 4) continue
                        }

                        val loc = nearestRoadLabel(mb.wcx, mb.wcz)
                        val desc = "$loc: $id (hx=%.2f,hz=%.2f,y=%.1f..%.1f) at (%.1f,%.1f) OVERRIDES ${b.inst.modelId} (hx=%.2f,hz=%.2f) at (%.1f,%.1f)"
                            .format(mb.hx, mb.hz, mb.minY, mb.maxY, mb.wcx, mb.wcz, b.hx, b.hz, b.wcx, b.wcz)

                        when {
                            id.startsWith("bldg_") -> bldgVsBldgOverlaps.add(desc)
                            id.startsWith("flora_far_") -> farWallOverlaps.add(desc)
                            id.startsWith("sign_") -> signOverlaps.add(desc)
                            id.startsWith("term_") || id.startsWith("z1_") || id.startsWith("z2_") ||
                                id.startsWith("z3_") || id.startsWith("z4_") || id.startsWith("z5_") ||
                                id.contains("wall") -> {
                                kitWallByModel.getOrPut(id) { ArrayList() }.add(desc)
                            }
                            else -> {
                                propByModel.getOrPut(id) { ArrayList() }.add(desc)
                            }
                        }
                    }
                }
            }
        }

        val totalKitWallOverlaps = kitWallByModel.values.sumOf { it.size }
        val totalPropOverlaps = propByModel.values.sumOf { it.size }

        println("=== DEEP PLACE-BY-PLACE AUDIT BY MODEL TYPE ===")
        println("Building-vs-Building body overlaps (>0.65m): ${bldgVsBldgOverlaps.size}")
        bldgVsBldgOverlaps.forEach { println("  $it") }

        println("Terminal / ZoneKit / Wall vs Building overlaps ($totalKitWallOverlaps total across ${kitWallByModel.size} models):")
        for ((mId, list) in kitWallByModel.entries.sortedByDescending { it.value.size }) {
            println("  MODEL $mId : ${list.size} overlaps")
            list.take(3).forEach { println("    - $it") }
        }

        println("Sign / Hoarding / Fascia vs Other-Building overlaps: ${signOverlaps.size}")
        signOverlaps.forEach { println("  $it") }

        println("Prop vs Building overlaps ($totalPropOverlaps total across ${propByModel.size} models):")
        for ((mId, list) in propByModel.entries.sortedByDescending { it.value.size }) {
            println("  MODEL $mId : ${list.size} overlaps")
            list.take(2).forEach { println("    - $it") }
        }

        println("Far-Tree-Wall vs Building overlaps: ${farWallOverlaps.size}")

        assertEquals("Expected ZERO building-vs-building body overrides across all 40 roads", 0, bldgVsBldgOverlaps.size)
        assertEquals("Expected ZERO terminal/zone-kit/wall/slab/hoarding/paddy overrides across all 40 roads", 0, totalKitWallOverlaps)
        assertEquals("Expected ZERO sign/hoarding/fascia overrides across all 40 roads", 0, signOverlaps.size)
        assertEquals("Expected ZERO prop-vs-building overrides across all 40 roads", 0, totalPropOverlaps)
        assertEquals("Expected ZERO far-tree-wall overrides across all 40 roads", 0, farWallOverlaps.size)
    }
}
