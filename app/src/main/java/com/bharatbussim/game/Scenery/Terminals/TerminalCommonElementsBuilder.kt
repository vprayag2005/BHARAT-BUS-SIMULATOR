package com.bharatbussim.game.scenery.terminals

import com.bharatbussim.game.model.BusTerminalSpec
import com.bharatbussim.game.model.CircleObstacleInput
import com.bharatbussim.game.model.ImpactMaterial
import com.bharatbussim.game.model.ObbObstacleInput
import com.bharatbussim.game.scenery.SceneryAtlasGroup
import com.bharatbussim.game.scenery.SceneryInstance
import com.bharatbussim.game.scenery.SceneryMatFlags
import com.bharatbussim.game.scenery.SceneryMeshBuilder
import com.bharatbussim.game.scenery.SceneryModelAsset
import com.bharatbussim.game.scenery.buildings.BuildingAtlasLayers
import com.bharatbussim.game.scenery.signs.TerminalSignBaker
import com.bharatbussim.game.scenery.signs.TerminalSignLayers
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.sin

internal const val TERMINAL_GROUND_Y = 0.06f

internal data class TerminalVisualSignature(
    val terminalId: String,
    val roofType: String,
    val paletteId: String,
    val bayCount: Int,
    val uniqueArchModelIds: Set<String>,
    val uniqueSignLayers: Set<Int>
)

internal class TerminalBuildContext(
    val models: MutableMap<String, SceneryModelAsset>,
    val instances: MutableList<SceneryInstance>,
    val buildingObbs: MutableList<ObbObstacleInput>,
    val circleObstacles: MutableList<CircleObstacleInput>,
    val signatures: MutableMap<String, TerminalVisualSignature>
) {
    fun registerModel(asset: SceneryModelAsset) {
        models[asset.id] = asset
    }

    fun place(
        modelId: String,
        cx: Float,
        cz: Float,
        yawRad: Float = 0f,
        baseY: Float = TERMINAL_GROUND_Y,
        scale: Float = 1f,
        tintR: Float = 1f,
        tintG: Float = 1f,
        tintB: Float = 1f
    ) {
        val asset = models[modelId]
        val hx = (asset?.halfX ?: 1.5f) * scale
        val hz = (asset?.halfZ ?: 1.5f) * scale
        instances.add(
            SceneryInstance(
                modelId = modelId,
                cx = cx,
                baseY = baseY,
                cz = cz,
                yawRad = yawRad,
                scale = scale,
                tintR = tintR,
                tintG = tintG,
                tintB = tintB,
                halfX = hx,
                halfZ = hz
            )
        )
    }

    fun addObb(
        cx: Float,
        cz: Float,
        halfX: Float,
        halfZ: Float,
        yawRad: Float = 0f,
        material: ImpactMaterial = ImpactMaterial.CONCRETE_BUILDING,
        label: String
    ) {
        if (halfX < 0.15f || halfZ < 0.15f) return
        val cosY = cos(yawRad)
        val sinY = sin(yawRad)
        // Guard against accidental overlap with any already-placed terminal OBB
        for (o in buildingObbs) {
            val dx = cx - o.cx
            val dz = cz - o.cz
            val maxR = halfX + halfZ + o.halfX + o.halfZ
            if (dx * dx + dz * dz > maxR * maxR) continue
            if (obbsOverlap(cx, cz, cosY, sinY, halfX, halfZ, o.cx, o.cz, o.cosYaw, o.sinYaw, o.halfX, o.halfZ, 0.25f)) {
                return
            }
        }
        buildingObbs.add(
            ObbObstacleInput(
                cx = cx,
                cz = cz,
                cosYaw = cosY,
                sinYaw = sinY,
                halfX = halfX,
                halfZ = halfZ,
                material = material,
                label = label
            )
        )
    }

    fun addCircle(
        cx: Float,
        cz: Float,
        radius: Float,
        material: ImpactMaterial = ImpactMaterial.METAL_SIGN_POLE,
        label: String
    ) {
        circleObstacles.add(CircleObstacleInput(cx, cz, radius, material, label))
    }

    /**
     * Places a complete set of terminal operational furniture & amenities along a platform/concourse:
     * benches, stainless bollards, trash bins, CCTV pole, drain grates, water kiosk, and commuters.
     */
    fun placePlatformAmenities(
        originX: Float,
        originZ: Float,
        dirX: Float,
        dirZ: Float,
        normalX: Float,
        normalZ: Float,
        lengthM: Float,
        yawRad: Float,
        commuterCount: Int,
        seed: Int
    ) {
        val benchSpacing = 9.5f
        val benchCount = ((lengthM - 4f) / benchSpacing).toInt().coerceIn(2, 10)
        val startOffset = -lengthM * 0.5f + 3.5f
        for (i in 0 until benchCount) {
            val along = startOffset + i * benchSpacing
            val bx = originX + dirX * along + normalX * 0.4f
            val bz = originZ + dirZ * along + normalZ * 0.4f
            place(TerminalCommonElementsBuilder.MODEL_BENCH, bx, bz, yawRad)
            if (i % 2 == 0) {
                place(
                    TerminalCommonElementsBuilder.MODEL_TRASH_BIN,
                    bx + dirX * 2.1f + normalX * 0.2f,
                    bz + dirZ * 2.1f + normalZ * 0.2f,
                    yawRad
                )
            }
            if (i % 3 == 1) {
                place(
                    TerminalCommonElementsBuilder.MODEL_BOLLARD,
                    originX + dirX * (along - 1.2f) + normalX * 1.95f,
                    originZ + dirZ * (along - 1.2f) + normalZ * 1.95f,
                    yawRad
                )
            }
        }

        // Drain grates along bay apron gutter
        val grateCount = (lengthM / 12f).toInt().coerceIn(2, 8)
        for (g in 0 until grateCount) {
            val along = -lengthM * 0.44f + (g.toFloat() / max(1, grateCount - 1)) * (lengthM * 0.88f)
            place(
                TerminalCommonElementsBuilder.MODEL_DRAIN_GRATE,
                originX + dirX * along + normalX * 2.55f,
                originZ + dirZ * along + normalZ * 2.55f,
                yawRad
            )
        }

        // Waiting passengers & commuters distributed naturally on the boarding platform
        val paxModels = arrayOf(
            TerminalCommonElementsBuilder.MODEL_PASSENGER_M,
            TerminalCommonElementsBuilder.MODEL_PASSENGER_F,
            TerminalCommonElementsBuilder.MODEL_PASSENGER_M2,
            TerminalCommonElementsBuilder.MODEL_VENDOR
        )
        for (p in 0 until commuterCount) {
            val frac = (p + 0.5f) / commuterCount.toFloat()
            val along = (frac - 0.5f) * (lengthM - 3.0f)
            val lat = -0.7f + ((p * 37 + seed * 13) % 10) * 0.22f
            val px = originX + dirX * along + normalX * lat
            val pz = originZ + dirZ * along + normalZ * lat
            val pYaw = yawRad + (((p * 53 + seed) % 7) - 3) * 0.18f
            val tint = 0.88f + ((p * 19 + seed) % 5) * 0.05f
            place(paxModels[(p + seed) % paxModels.size], px, pz, pYaw, tintR = tint, tintG = 0.96f, tintB = 1.04f - (p % 3) * 0.06f)
        }
    }

    /**
     * Places standard ENTRY & EXIT bilingual boards + divider island + gate speed-breaker signs
     * cleanly clear of both carriageways.
     */
    fun placeEntryExitSigns(
        spec: BusTerminalSpec,
        entryBoardX: Float,
        entryBoardZ: Float,
        entryBoardYaw: Float,
        exitBoardX: Float,
        exitBoardZ: Float,
        exitBoardYaw: Float
    ) {
        place(
            TerminalSignBaker.freestandingFacilityModelId(TerminalSignLayers.TERM_ENTRY_BOARD),
            entryBoardX, entryBoardZ, entryBoardYaw
        )
        place(
            TerminalSignBaker.freestandingFacilityModelId(TerminalSignLayers.TERM_EXIT_BOARD),
            exitBoardX, exitBoardZ, exitBoardYaw
        )
        addCircle(entryBoardX, entryBoardZ, 0.35f, ImpactMaterial.METAL_SIGN_POLE, "${spec.id}_entry_sign")
        addCircle(exitBoardX, exitBoardZ, 0.35f, ImpactMaterial.METAL_SIGN_POLE, "${spec.id}_exit_sign")
    }

    private fun obbsOverlap(
        ax: Float, az: Float, aCos: Float, aSin: Float, aHx: Float, aHz: Float,
        bx: Float, bz: Float, bCos: Float, bSin: Float, bHx: Float, bHz: Float,
        pad: Float
    ): Boolean {
        val ehxA = aHx + pad; val ehzA = aHz + pad
        val ehxB = bHx + pad; val ehzB = bHz + pad
        val dx = bx - ax; val dz = bz - az
        val axes = arrayOf(
            aCos to aSin,
            -aSin to aCos,
            bCos to bSin,
            -bSin to bCos
        )
        for ((ux, uz) in axes) {
            val dist = abs(dx * ux + dz * uz)
            val rA = ehxA * abs(aCos * ux + aSin * uz) + ehzA * abs(-aSin * ux + aCos * uz)
            val rB = ehxB * abs(bCos * ux + bSin * uz) + ehzB * abs(-bSin * ux + bCos * uz)
            if (dist >= rA + rB) return false
        }
        return true
    }
}

internal data class TerminalGateDef(
    val side: Char,
    val pos: Float,
    val isEntry: Boolean
)

internal data class TerminalIslandDef(
    val minX: Float,
    val maxX: Float,
    val minZ: Float,
    val maxZ: Float
)

internal data class StandardTerminalConfig(
    val prefix: String,
    val centerX: Float,
    val centerZ: Float,
    val plotMinX: Float,
    val plotMaxX: Float,
    val plotMinZ: Float,
    val plotMaxZ: Float,
    val standYaw: Float,
    val platWorldX: Float,
    val platWorldZ: Float,
    val shopsWorldX: Float,
    val shopsWorldZ: Float,
    val shopLayers: IntArray,
    val gateSignLayer: Int,
    val gates: List<TerminalGateDef>,
    val islands: List<TerminalIslandDef>,
    val lights: Array<FloatArray>,
    val entryBoardX: Float,
    val entryBoardZ: Float,
    val entryBoardYaw: Float,
    val exitBoardX: Float,
    val exitBoardZ: Float,
    val exitBoardYaw: Float
)

internal object TerminalCommonElementsBuilder {
    private fun rotX(lx: Float, lz: Float, yaw: Float): Float =
        lx * cos(yaw) - lz * sin(yaw)

    private fun rotZ(lx: Float, lz: Float, yaw: Float): Float =
        lx * sin(yaw) + lz * cos(yaw)

    /**
     * Populates one clean 6-element Kerala bus stand from its compiled KBS1 meshes:
     * 10 empty bays on apron, covered boarding platform, 4-6 shops in one row,
     * 4-sided compound wall with gate pillars & boards, divider islands, and perimeter lights.
     */
    fun buildStandardTerminal(
        spec: BusTerminalSpec,
        ctx: TerminalBuildContext,
        cfg: StandardTerminalConfig
    ) {
        val apronId = "${cfg.prefix}_apron_v2"
        val platId = "${cfg.prefix}_platform_v2"
        val shopsId = "${cfg.prefix}_shops_v2"
        val wallId = "${cfg.prefix}_compound_wall_v2"
        val lightId = "term_stand_street_light_v2"

        val uniqueIds = LinkedHashSet<String>()
        for (id in listOf(apronId, platId, shopsId, wallId)) {
            uniqueIds.add(id)
            ctx.registerModel(TerminalMeshLoader.getModel(id))
        }
        ctx.registerModel(TerminalMeshLoader.getModel(lightId))

        // 1. Concrete apron, 10 bays, bay lines, ground numbers, kerbs, arrows, drain slabs
        ctx.place(apronId, cfg.centerX, cfg.centerZ)

        // 2. Covered boarding platform & structural roof
        ctx.place(platId, cfg.platWorldX, cfg.platWorldZ)
        ctx.addObb(
            cfg.platWorldX,
            cfg.platWorldZ,
            21.75f,
            2.95f,
            yawRad = cfg.standYaw,
            label = "${spec.id}_platform_deck"
        )

        // 3. Single row of 4-6 small shops behind platform
        ctx.place(shopsId, cfg.shopsWorldX, cfg.shopsWorldZ)
        ctx.addObb(
            cfg.shopsWorldX,
            cfg.shopsWorldZ,
            cfg.shopLayers.size * 3.6f + 0.25f,
            2.55f,
            yawRad = cfg.standYaw,
            label = "${spec.id}_shops_row"
        )

        // 4. 4-sided plastered compound wall & gate pillar colliders
        ctx.place(wallId, cfg.centerX, cfg.centerZ)
        val wallClearance = 3.55f
        val sides = charArrayOf('N', 'S', 'W', 'E')
        for (side in sides) {
            val isNS = side == 'N' || side == 'S'
            val p0 = if (isNS) cfg.plotMinX else cfg.plotMinZ + 0.85f
            val p1 = if (isNS) cfg.plotMaxX else cfg.plotMaxZ - 0.85f
            val edgeGates = cfg.gates.filter { it.side == side }.sortedBy { it.pos }
            var cur = p0
            var segIdx = 0
            for (g in edgeGates) {
                val gs = g.pos - wallClearance
                val ge = g.pos + wallClearance
                if (gs - cur > 0.6f) {
                    val mid = (cur + gs) * 0.5f
                    val half = (gs - cur) * 0.5f
                    if (isNS) {
                        val wz = if (side == 'N') cfg.plotMaxZ else cfg.plotMinZ
                        ctx.addObb(mid, wz, half, 0.25f, material = ImpactMaterial.STONE_WALL, label = "${spec.id}_wall_${side}_${segIdx++}")
                    } else {
                        val wx = if (side == 'E') cfg.plotMaxX else cfg.plotMinX
                        ctx.addObb(wx, mid, 0.25f, half, material = ImpactMaterial.STONE_WALL, label = "${spec.id}_wall_${side}_${segIdx++}")
                    }
                }
                // Gate pillars (inner clearance 2.08m each side = 4.16m clear)
                for (sign in floatArrayOf(-1f, 1f)) {
                    val pCoord = g.pos + sign * 2.53f
                    val tag = if (sign < 0f) "a" else "b"
                    if (isNS) {
                        val wz = if (side == 'N') cfg.plotMaxZ else cfg.plotMinZ
                        ctx.addObb(pCoord, wz, 0.45f, 0.45f, material = ImpactMaterial.STONE_WALL, label = "${spec.id}_pillar_${side}_${g.pos.toInt()}_$tag")
                    } else {
                        val wx = if (side == 'E') cfg.plotMaxX else cfg.plotMinX
                        ctx.addObb(wx, pCoord, 0.45f, 0.45f, material = ImpactMaterial.STONE_WALL, label = "${spec.id}_pillar_${side}_${g.pos.toInt()}_$tag")
                    }
                }
                cur = max(cur, ge)
            }
            if (p1 - cur > 0.6f) {
                val mid = (cur + p1) * 0.5f
                val half = (p1 - cur) * 0.5f
                if (isNS) {
                    val wz = if (side == 'N') cfg.plotMaxZ else cfg.plotMinZ
                    ctx.addObb(mid, wz, half, 0.25f, material = ImpactMaterial.STONE_WALL, label = "${spec.id}_wall_${side}_${segIdx}")
                } else {
                    val wx = if (side == 'E') cfg.plotMaxX else cfg.plotMinX
                    ctx.addObb(wx, mid, 0.25f, half, material = ImpactMaterial.STONE_WALL, label = "${spec.id}_wall_${side}_${segIdx}")
                }
            }
        }

        // Interior kerbed divider islands
        for ((idx, isl) in cfg.islands.withIndex()) {
            ctx.addObb(
                (isl.minX + isl.maxX) * 0.5f,
                (isl.minZ + isl.maxZ) * 0.5f,
                (isl.maxX - isl.minX) * 0.5f,
                (isl.maxZ - isl.minZ) * 0.5f,
                label = "${spec.id}_island_$idx"
            )
        }

        // 5. Perimeter street lights
        for ((idx, ls) in cfg.lights.withIndex()) {
            ctx.place(lightId, ls[0], ls[1], yawRad = ls[2])
            ctx.addCircle(ls[0], ls[1], 0.28f, ImpactMaterial.METAL_SIGN_POLE, "${spec.id}_light_$idx")
        }

        // 6. Bilingual Stand Name Boards (Gate Gantry + Platform Fascia + Compound Wall)
        val wallNameModel = TerminalSignBaker.wallNameBoardModelId(cfg.gateSignLayer)
        val entryGate = cfg.gates.first { it.isEntry }
        val isEntryNS = entryGate.side == 'N' || entryGate.side == 'S'
        val entryGateYaw = when (entryGate.side) {
            'N' -> 0f
            'S' -> PI.toFloat()
            'W' -> (-PI * 0.5).toFloat()
            else -> (PI * 0.5).toFloat()
        }
        val entryGateX = if (isEntryNS) entryGate.pos else (if (entryGate.side == 'E') cfg.plotMaxX else cfg.plotMinX)
        val entryGateZ = if (isEntryNS) (if (entryGate.side == 'N') cfg.plotMaxZ else cfg.plotMinZ) else entryGate.pos

        // Overhead main Entry Gate gantry name board
        ctx.place(wallNameModel, entryGateX, entryGateZ, yawRad = entryGateYaw, baseY = TERMINAL_GROUND_Y + 4.42f, scale = 0.88f)

        // Platform canopy front fascia name board
        val platSignX = cfg.platWorldX + rotX(0f, 5.65f, cfg.standYaw)
        val platSignZ = cfg.platWorldZ + rotZ(0f, 5.65f, cfg.standYaw)
        ctx.place(wallNameModel, platSignX, platSignZ, yawRad = cfg.standYaw, baseY = TERMINAL_GROUND_Y + 4.46f, scale = 1.0f)

        // Exterior compound wall name board on longest solid segment along Entry side
        val edgeMin = if (isEntryNS) cfg.plotMinX else cfg.plotMinZ
        val edgeMax = if (isEntryNS) cfg.plotMaxX else cfg.plotMaxZ
        val sortedEdgeGates = cfg.gates.filter { it.side == entryGate.side }.map { it.pos }.sorted()
        var bestMid = (edgeMin + edgeMax) * 0.5f
        var bestSpan = -1f
        var segStart = edgeMin
        for (gp in sortedEdgeGates + listOf(edgeMax + wallClearance)) {
            val segEnd = (gp - wallClearance).coerceAtMost(edgeMax)
            val span = segEnd - segStart
            if (span > bestSpan) {
                bestSpan = span
                bestMid = (segStart + segEnd) * 0.5f
            }
            segStart = (gp + wallClearance).coerceAtLeast(edgeMin)
        }
        val wallPlaqueX = if (isEntryNS) bestMid else (if (entryGate.side == 'E') cfg.plotMaxX + 0.28f else cfg.plotMinX - 0.28f)
        val wallPlaqueZ = if (isEntryNS) (if (entryGate.side == 'N') cfg.plotMaxZ + 0.28f else cfg.plotMinZ - 0.28f) else bestMid
        ctx.place(wallNameModel, wallPlaqueX, wallPlaqueZ, yawRad = entryGateYaw, baseY = TERMINAL_GROUND_Y + 0.55f, scale = 0.80f)

        // Freestanding Entry & Exit boards
        ctx.placeEntryExitSigns(
            spec,
            cfg.entryBoardX, cfg.entryBoardZ, cfg.entryBoardYaw,
            cfg.exitBoardX, cfg.exitBoardZ, cfg.exitBoardYaw
        )

        // 10 Bay Pole Sign Plates (BAY 1 .. BAY 10)
        for (bay in 1..10) {
            val lx = (-4.5f + (bay - 1)) * 4.0f - 1.72f
            val lz = 2.95f
            val bx = cfg.platWorldX + rotX(lx, lz, cfg.standYaw)
            val bz = cfg.platWorldZ + rotZ(lx, lz, cfg.standYaw)
            ctx.place(
                TerminalSignBaker.bayPolePlateModelId(bay),
                bx,
                bz,
                yawRad = cfg.standYaw,
                baseY = TERMINAL_GROUND_Y + 2.58f
            )
        }

        // Shop Fascia Boards (1 per shop)
        val shopCount = cfg.shopLayers.size
        val startShopX = -0.5f * (shopCount - 1) * 7.2f
        for ((sIdx, layer) in cfg.shopLayers.withIndex()) {
            val lx = startShopX + sIdx * 7.2f
            val lz = 2.55f
            val sx = cfg.shopsWorldX + rotX(lx, lz, cfg.standYaw)
            val sz = cfg.shopsWorldZ + rotZ(lx, lz, cfg.standYaw)
            ctx.place(
                TerminalSignBaker.shopFasciaBoardModelId(layer),
                sx,
                sz,
                yawRad = cfg.standYaw,
                baseY = TERMINAL_GROUND_Y + 3.26f
            )
        }

        ctx.signatures[spec.id] = TerminalVisualSignature(
            terminalId = spec.id,
            roofType = spec.roofType,
            paletteId = spec.paletteId,
            bayCount = spec.bays.size,
            uniqueArchModelIds = uniqueIds,
            uniqueSignLayers = setOf(cfg.gateSignLayer)
        )
    }

    const val MODEL_BENCH = "term_prop_bench"
    const val MODEL_BOLLARD = "term_prop_bollard"
    const val MODEL_RAILING_4M = "term_prop_railing_4m"
    const val MODEL_TRASH_BIN = "term_prop_trash_bin"
    const val MODEL_CCTV_POLE = "term_prop_cctv_pole"
    const val MODEL_HIGH_MAST = "term_prop_high_mast"
    const val MODEL_STREET_LIGHT = "term_prop_street_light"
    const val MODEL_DRAIN_GRATE = "term_prop_drain_grate"
    const val MODEL_WATER_KIOSK = "term_prop_water_kiosk"
    const val MODEL_TOILET_BLOCK = "term_prop_toilet_block"
    const val MODEL_AUTO_RICKSHAW = "term_prop_auto_rickshaw"
    const val MODEL_SCOOTER = "term_prop_scooter"
    const val MODEL_PARKED_KSRTC_BUS = "term_prop_parked_ksrtc_bus"
    const val MODEL_PARKED_PRIVATE_BUS = "term_prop_parked_private_bus"
    const val MODEL_PASSENGER_M = "term_prop_passenger_m"
    const val MODEL_PASSENGER_F = "term_prop_passenger_f"
    const val MODEL_PASSENGER_M2 = "term_prop_passenger_m2"
    const val MODEL_VENDOR = "term_prop_vendor"
    const val MODEL_PLANTER_BOX = "term_prop_planter_box"
    const val MODEL_GATE_DIVIDER_ISLAND = "term_prop_gate_divider_island"

    fun buildCommonPropModels(): Map<String, SceneryModelAsset> {
        val out = LinkedHashMap<String, SceneryModelAsset>(24)
        val steelMat = SceneryMatFlags.packMat(BuildingAtlasLayers.RAILWAY_OHE_GALVANISED_STEEL, SceneryMatFlags.GLOSSY_METAL)
        val ironMat = SceneryMatFlags.packMat(BuildingAtlasLayers.METAL_RUSTED_IRON_POLE, SceneryMatFlags.GLOSSY_METAL)
        val bollardMat = SceneryMatFlags.packMat(BuildingAtlasLayers.BOLLARD_SS_YELLOW_REFLECTIVE, SceneryMatFlags.GLOSSY_METAL)
        val concreteMat = SceneryMatFlags.packMat(BuildingAtlasLayers.WALL_EXPOSED_CONCRETE_GREY, SceneryMatFlags.ROUGH_RELIEF)
        val creamMat = SceneryMatFlags.packMat(BuildingAtlasLayers.WALL_CREAM_WEATHERED, SceneryMatFlags.OPAQUE_MATTE)
        val blueMat = SceneryMatFlags.packMat(BuildingAtlasLayers.BUSSTAND_BLUE_CORRUGATED_SHED, SceneryMatFlags.GLOSSY_METAL)
        val woodMat = SceneryMatFlags.packMat(BuildingAtlasLayers.TIMBER_LOG_STACK, SceneryMatFlags.ROUGH_RELIEF)
        val lampMat = SceneryMatFlags.packMat(BuildingAtlasLayers.TEMPLE_GOLDEN_COPPER_KALASAM, SceneryMatFlags.EMISSIVE_SIGN)
        val drainMat = SceneryMatFlags.packMat(BuildingAtlasLayers.DRAIN_GRATE_CONCRETE, SceneryMatFlags.ROUGH_RELIEF)
        val glassMat = SceneryMatFlags.packMat(BuildingAtlasLayers.WIN_MODERN_TINTED_GLASS, SceneryMatFlags.GLOSSY_METAL)
        val tileMat = SceneryMatFlags.packMat(BuildingAtlasLayers.SHOPFRONT_TILED_ENTRANCE, SceneryMatFlags.OPAQUE_MATTE)

        // 1. Stainless-steel 3-seater terminal waiting bench
        run {
            val mb = SceneryMeshBuilder(64, 48)
            mb.addTexturedBox(-1.10f, 0.42f, -0.26f, 1.10f, 0.48f, 0.26f, steelMat)
            mb.addTexturedBox(-1.10f, 0.48f, -0.26f, 1.10f, 0.94f, -0.18f, steelMat)
            mb.addTexturedBox(-0.98f, -0.20f, -0.22f, -0.88f, 0.42f, 0.22f, ironMat)
            mb.addTexturedBox(0.88f, -0.20f, -0.22f, 0.98f, 0.42f, 0.22f, ironMat)
            val lod = mb.build()
            out[MODEL_BENCH] = SceneryModelAsset(MODEL_BENCH, SceneryAtlasGroup.BUILDINGS_AND_PROPS, 1.15f, 0.35f, 1.0f, lod, lod, maxDrawDist = 160f)
        }

        // 2. Reflective stainless safety bollard
        run {
            val mb = SceneryMeshBuilder(32, 24)
            mb.addTexturedBox(-0.10f, -0.22f, -0.10f, 0.10f, 0.92f, 0.10f, bollardMat)
            val lod = mb.build()
            out[MODEL_BOLLARD] = SceneryModelAsset(MODEL_BOLLARD, SceneryAtlasGroup.BUILDINGS_AND_PROPS, 0.14f, 0.14f, 0.95f, lod, lod, maxDrawDist = 130f)
        }

        // 3. 4m Stainless pedestrian queue railing
        run {
            val mb = SceneryMeshBuilder(64, 48)
            for (px in floatArrayOf(-1.95f, 0f, 1.95f)) {
                mb.addTexturedBox(px - 0.04f, -0.22f, -0.04f, px + 0.04f, 1.05f, 0.04f, steelMat)
            }
            mb.addTexturedBox(-1.98f, 0.96f, -0.04f, 1.98f, 1.04f, 0.04f, steelMat)
            mb.addTexturedBox(-1.98f, 0.54f, -0.03f, 1.98f, 0.60f, 0.03f, bollardMat)
            val lod = mb.build()
            out[MODEL_RAILING_4M] = SceneryModelAsset(MODEL_RAILING_4M, SceneryAtlasGroup.BUILDINGS_AND_PROPS, 2.0f, 0.10f, 1.1f, lod, lod, maxDrawDist = 160f)
        }

        // 4. Dual-stream municipal trash bin
        run {
            val mb = SceneryMeshBuilder(48, 36)
            mb.addTexturedBox(-0.42f, -0.20f, -0.24f, -0.04f, 0.86f, 0.24f, blueMat)
            mb.addTexturedBox(0.04f, -0.20f, -0.24f, 0.42f, 0.86f, 0.24f, SceneryMatFlags.packMat(BuildingAtlasLayers.WALL_PALE_GREEN_WEATHERED, SceneryMatFlags.OPAQUE_MATTE))
            mb.addTexturedBox(-0.46f, 0.86f, -0.26f, 0.46f, 0.94f, 0.26f, steelMat)
            val lod = mb.build()
            out[MODEL_TRASH_BIN] = SceneryModelAsset(MODEL_TRASH_BIN, SceneryAtlasGroup.BUILDINGS_AND_PROPS, 0.5f, 0.3f, 0.98f, lod, lod, maxDrawDist = 120f)
        }

        // 5. CCTV & PA announcement pole
        run {
            val mb = SceneryMeshBuilder(64, 48)
            mb.addTexturedBox(-0.10f, -0.25f, -0.10f, 0.10f, 5.4f, 0.10f, steelMat)
            mb.addTexturedBox(-0.14f, 5.15f, -0.35f, 0.14f, 5.40f, 0.35f, ironMat)
            mb.addTexturedBox(-0.08f, 5.05f, 0.32f, 0.08f, 5.20f, 0.56f, lampMat)
            val lod = mb.build()
            out[MODEL_CCTV_POLE] = SceneryModelAsset(MODEL_CCTV_POLE, SceneryAtlasGroup.BUILDINGS_AND_PROPS, 0.4f, 0.6f, 5.5f, lod, lod, maxDrawDist = 180f)
        }

        // 6. High-mast stadium floodlight tower (15m tall, warm LED luminaire ring)
        run {
            val mb = SceneryMeshBuilder(96, 72)
            mb.addTexturedBox(-0.45f, -0.25f, -0.45f, 0.45f, 1.2f, 0.45f, concreteMat)
            mb.addCurvedTube(
                floatArrayOf(0f, 0f, 0f),
                floatArrayOf(1.1f, 8.5f, 14.8f),
                floatArrayOf(0f, 0f, 0f),
                floatArrayOf(0.24f, 0.18f, 0.12f),
                sides = 8, packedMat = steelMat, capTop = true
            )
            mb.addTexturedBox(-1.15f, 14.5f, -1.15f, 1.15f, 15.1f, 1.15f, ironMat)
            mb.addTexturedBox(-1.05f, 14.38f, -1.05f, 1.05f, 14.52f, 1.05f, lampMat)
            val lod = mb.build()
            out[MODEL_HIGH_MAST] = SceneryModelAsset(MODEL_HIGH_MAST, SceneryAtlasGroup.BUILDINGS_AND_PROPS, 1.2f, 1.2f, 15.2f, lod, lod, maxDrawDist = 340f)
        }

        // 7. Perimeter LED streetlamp (7.2m)
        run {
            val mb = SceneryMeshBuilder(48, 36)
            mb.addTexturedBox(-0.09f, -0.25f, -0.09f, 0.09f, 7.1f, 0.09f, steelMat)
            mb.addTexturedBox(-0.08f, 6.9f, -0.10f, 0.08f, 7.12f, 1.35f, steelMat)
            mb.addTexturedBox(-0.18f, 6.80f, 0.95f, 0.18f, 6.94f, 1.48f, lampMat)
            val lod = mb.build()
            out[MODEL_STREET_LIGHT] = SceneryModelAsset(MODEL_STREET_LIGHT, SceneryAtlasGroup.BUILDINGS_AND_PROPS, 0.3f, 1.5f, 7.2f, lod, lod, maxDrawDist = 240f)
        }

        // 8. Recessed concrete stormwater drain grate
        run {
            val mb = SceneryMeshBuilder(24, 12)
            mb.addTexturedBox(-1.2f, -0.18f, -0.35f, 1.2f, 0.015f, 0.35f, drainMat)
            val lod = mb.build()
            out[MODEL_DRAIN_GRATE] = SceneryModelAsset(MODEL_DRAIN_GRATE, SceneryAtlasGroup.BUILDINGS_AND_PROPS, 1.2f, 0.35f, 0.04f, lod, lod, maxDrawDist = 110f)
        }

        // 9. RO Drinking Water Kiosk (stainless taps + blue overhead tank + tiled basin)
        run {
            val mb = SceneryMeshBuilder(96, 72)
            mb.addTexturedBox(-1.6f, -0.25f, -0.9f, 1.6f, 0.85f, 0.9f, tileMat)
            mb.addTexturedBox(-1.55f, 0.85f, -0.85f, 1.55f, 2.75f, 0.10f, creamMat)
            mb.addTexturedBox(-1.75f, 2.75f, -1.05f, 1.75f, 3.05f, 1.05f, blueMat)
            mb.addEllipsoid(0f, 3.65f, -0.1f, 0.65f, 0.65f, 0.65f, SceneryMatFlags.packMat(BuildingAtlasLayers.TANK_SINTEX_WHITE_SOLAR, SceneryMatFlags.GLOSSY_METAL))
            mb.addTexturedBox(-1.3f, 0.95f, 0.10f, 1.3f, 1.20f, 0.45f, steelMat)
            val lod = mb.build()
            out[MODEL_WATER_KIOSK] = SceneryModelAsset(MODEL_WATER_KIOSK, SceneryAtlasGroup.BUILDINGS_AND_PROPS, 1.8f, 1.1f, 4.3f, lod, lod, maxDrawDist = 200f)
        }

        // 10. Public Comfort Station / Toilet Block (7.6m x 4.4m)
        run {
            val mb = SceneryMeshBuilder(128, 96)
            mb.addTexturedBox(-3.8f, -0.25f, -2.2f, 3.8f, 0.22f, 2.2f, concreteMat)
            mb.addTexturedBox(-3.65f, 0.22f, -2.05f, 3.65f, 3.35f, 2.05f, matFront = tileMat, matBack = creamMat, matLeft = creamMat, matRight = creamMat, matTop = creamMat, uScaleFront = 2f, vScaleFront = 1f)
            mb.addTexturedBox(-3.95f, 3.35f, -2.35f, 3.95f, 3.65f, 2.35f, concreteMat)
            mb.addTexturedBox(-3.85f, 3.65f, -2.25f, 3.85f, 4.15f, 2.25f, SceneryMatFlags.packMat(BuildingAtlasLayers.WALL_FADED_BLUE_WEATHERED, SceneryMatFlags.OPAQUE_MATTE))
            mb.addEllipsoid(-1.5f, 4.75f, 0f, 0.72f, 0.65f, 0.72f, SceneryMatFlags.packMat(BuildingAtlasLayers.TANK_SINTEX_BLACK_RIBBED, SceneryMatFlags.GLOSSY_METAL))
            mb.addEllipsoid(1.5f, 4.75f, 0f, 0.72f, 0.65f, 0.72f, SceneryMatFlags.packMat(BuildingAtlasLayers.TANK_SINTEX_BLACK_RIBBED, SceneryMatFlags.GLOSSY_METAL))
            val lod = mb.build()
            out[MODEL_TOILET_BLOCK] = SceneryModelAsset(MODEL_TOILET_BLOCK, SceneryAtlasGroup.BUILDINGS_AND_PROPS, 4.0f, 2.4f, 5.4f, lod, lod, maxDrawDist = 240f)
        }

        // 11. Parked Kerala Yellow-Black Auto Rickshaw
        run {
            val autoMat = SceneryMatFlags.packMat(BuildingAtlasLayers.VEHICLE_AUTO_YELLOW_BLACK, SceneryMatFlags.GLOSSY_METAL)
            val tyreMat = SceneryMatFlags.packMat(BuildingAtlasLayers.TYRE_STACK_RUBBER, SceneryMatFlags.ROUGH_RELIEF)
            val mb = SceneryMeshBuilder(96, 72)
            mb.addTexturedBox(-0.68f, 0.26f, -1.25f, 0.68f, 1.15f, 1.25f, autoMat)
            mb.addTexturedBox(-0.64f, 1.15f, -1.10f, 0.64f, 1.76f, 0.95f, matFront = glassMat, matBack = autoMat, matLeft = autoMat, matRight = autoMat, matTop = autoMat)
            mb.addTexturedBox(-0.72f, -0.15f, 0.70f, -0.54f, 0.42f, 1.05f, tyreMat)
            mb.addTexturedBox(0.54f, -0.15f, 0.70f, 0.72f, 0.42f, 1.05f, tyreMat)
            mb.addTexturedBox(-0.12f, -0.15f, -1.15f, 0.12f, 0.42f, -0.78f, tyreMat)
            val lod = mb.build()
            out[MODEL_AUTO_RICKSHAW] = SceneryModelAsset(MODEL_AUTO_RICKSHAW, SceneryAtlasGroup.BUILDINGS_AND_PROPS, 0.76f, 1.32f, 1.80f, lod, lod, maxDrawDist = 210f)
        }

        // 12. Parked Two-Wheeler Scooter
        run {
            val scootMat = SceneryMatFlags.packMat(BuildingAtlasLayers.VEHICLE_SCOOTER_BIKE_VAN, SceneryMatFlags.GLOSSY_METAL)
            val tyreMat = SceneryMatFlags.packMat(BuildingAtlasLayers.TYRE_STACK_RUBBER, SceneryMatFlags.ROUGH_RELIEF)
            val mb = SceneryMeshBuilder(64, 48)
            mb.addTexturedBox(-0.30f, 0.24f, -0.82f, 0.30f, 0.86f, 0.78f, scootMat)
            mb.addTexturedBox(-0.34f, 0.86f, -0.68f, 0.34f, 1.18f, -0.42f, scootMat)
            mb.addTexturedBox(-0.10f, -0.15f, -0.78f, 0.10f, 0.38f, -0.40f, tyreMat)
            mb.addTexturedBox(-0.10f, -0.15f, 0.40f, 0.10f, 0.38f, 0.78f, tyreMat)
            val lod = mb.build()
            out[MODEL_SCOOTER] = SceneryModelAsset(MODEL_SCOOTER, SceneryAtlasGroup.BUILDINGS_AND_PROPS, 0.42f, 0.90f, 1.22f, lod, lod, maxDrawDist = 170f)
        }

        // 13 & 14. Parked KSRTC Red-Yellow & Private Kerala Blue-White Buses (for layover bays ONLY, never blocking active player bays!)
        out[MODEL_PARKED_KSRTC_BUS] = buildParkedBusModel(
            MODEL_PARKED_KSRTC_BUS,
            bodyMat = SceneryMatFlags.packMat(BuildingAtlasLayers.WALL_TERRACOTTA_PLASTER, SceneryMatFlags.GLOSSY_METAL),
            stripeMat = SceneryMatFlags.packMat(BuildingAtlasLayers.BOLLARD_SS_YELLOW_REFLECTIVE, SceneryMatFlags.GLOSSY_METAL),
            roofMat = SceneryMatFlags.packMat(BuildingAtlasLayers.WALL_CREAM_WEATHERED, SceneryMatFlags.OPAQUE_MATTE),
            glassMat = glassMat
        )
        out[MODEL_PARKED_PRIVATE_BUS] = buildParkedBusModel(
            MODEL_PARKED_PRIVATE_BUS,
            bodyMat = SceneryMatFlags.packMat(BuildingAtlasLayers.NH544_TOLL_ADMIN_BLUE_ACP, SceneryMatFlags.GLOSSY_METAL),
            stripeMat = SceneryMatFlags.packMat(BuildingAtlasLayers.WALL_CREAM_WEATHERED, SceneryMatFlags.GLOSSY_METAL),
            roofMat = SceneryMatFlags.packMat(BuildingAtlasLayers.WALL_CREAM_WEATHERED, SceneryMatFlags.OPAQUE_MATTE),
            glassMat = glassMat
        )

        // 15..18. Stylized grounded Kerala passengers, commuters & stall vendors (low-poly instanced/merged silhouettes)
        out[MODEL_PASSENGER_M] = buildPersonModel(MODEL_PASSENGER_M, 1.72f, BuildingAtlasLayers.WALL_CREAM_WEATHERED, BuildingAtlasLayers.WALL_FADED_BLUE_WEATHERED)
        out[MODEL_PASSENGER_F] = buildPersonModel(MODEL_PASSENGER_F, 1.60f, BuildingAtlasLayers.WALL_DUSTY_PINK_WEATHERED, BuildingAtlasLayers.WALL_OCHRE_WEATHERED)
        out[MODEL_PASSENGER_M2] = buildPersonModel(MODEL_PASSENGER_M2, 1.70f, BuildingAtlasLayers.WALL_PALE_GREEN_WEATHERED, BuildingAtlasLayers.WALL_EXPOSED_CONCRETE_GREY)
        out[MODEL_VENDOR] = buildPersonModel(MODEL_VENDOR, 1.68f, BuildingAtlasLayers.WALL_OCHRE_WEATHERED, BuildingAtlasLayers.WALL_LATERITE_TERRACOTTA)

        // 19. Shaded masonry planter box with ornamental greenery
        run {
            val plantMat = SceneryMatFlags.packMat(BuildingAtlasLayers.NURSERY_PLANTS_POTS, SceneryMatFlags.OPAQUE_MATTE)
            val mb = SceneryMeshBuilder(80, 60)
            mb.addTexturedBox(-1.6f, -0.22f, -1.6f, 1.6f, 0.58f, 1.6f, SceneryMatFlags.packMat(BuildingAtlasLayers.COMPOUND_WALL_LATERITE_GATE, SceneryMatFlags.ROUGH_RELIEF))
            mb.addTexturedBox(-1.45f, 0.58f, -1.45f, 1.45f, 0.72f, 1.45f, woodMat)
            mb.addEllipsoid(0f, 1.25f, 0f, 1.25f, 0.65f, 1.25f, plantMat, stacks = 4, slices = 7)
            val lod = mb.build()
            out[MODEL_PLANTER_BOX] = SceneryModelAsset(MODEL_PLANTER_BOX, SceneryAtlasGroup.BUILDINGS_AND_PROPS, 1.65f, 1.65f, 1.95f, lod, lod, maxDrawDist = 200f)
        }

        // 20. Kerbed Entry/Exit physical divider island (14m x 2.2m) with reflective kerbs & shrubs
        run {
            val plantMat = SceneryMatFlags.packMat(BuildingAtlasLayers.NURSERY_PLANTS_POTS, SceneryMatFlags.OPAQUE_MATTE)
            val mb = SceneryMeshBuilder(96, 72)
            mb.addTexturedBox(-7.0f, -0.22f, -1.1f, 7.0f, 0.24f, 1.1f, bollardMat, matTop = concreteMat)
            mb.addTexturedBox(-6.4f, 0.24f, -0.82f, 6.4f, 0.50f, 0.82f, concreteMat)
            for (sx in floatArrayOf(-4.5f, -1.5f, 1.5f, 4.5f)) {
                mb.addEllipsoid(sx, 0.92f, 0f, 1.10f, 0.52f, 0.68f, plantMat, stacks = 3, slices = 6)
            }
            val lod = mb.build()
            out[MODEL_GATE_DIVIDER_ISLAND] = SceneryModelAsset(MODEL_GATE_DIVIDER_ISLAND, SceneryAtlasGroup.BUILDINGS_AND_PROPS, 7.1f, 1.15f, 1.5f, lod, lod, maxDrawDist = 240f)
        }

        return out
    }

    private fun buildParkedBusModel(
        id: String,
        bodyMat: Float,
        stripeMat: Float,
        roofMat: Float,
        glassMat: Float
    ): SceneryModelAsset {
        val tyreMat = SceneryMatFlags.packMat(BuildingAtlasLayers.TYRE_STACK_RUBBER, SceneryMatFlags.ROUGH_RELIEF)
        val mb = SceneryMeshBuilder(160, 120)
        // Lower chassis body (11.2m long x 2.5m wide x 3.25m high)
        mb.addTexturedBox(-1.26f, 0.42f, -5.6f, 1.26f, 1.65f, 5.6f, bodyMat)
        // Accent livery stripe
        mb.addTexturedBox(-1.28f, 1.48f, -5.58f, 1.28f, 1.74f, 5.58f, stripeMat)
        // Window belt
        mb.addTexturedBox(-1.24f, 1.74f, -5.50f, 1.24f, 2.75f, 5.50f, glassMat)
        // Roof crown & AC pod
        mb.addTexturedBox(-1.22f, 2.75f, -5.45f, 1.22f, 3.16f, 5.45f, roofMat)
        mb.addTexturedBox(-0.85f, 3.16f, -1.8f, 0.85f, 3.45f, 1.8f, roofMat)
        // 4 wheel blocks sunk slightly below 0 for grounded look
        for (wz in floatArrayOf(-3.4f, 3.2f)) {
            mb.addTexturedBox(-1.30f, -0.18f, wz - 0.52f, -0.96f, 0.82f, wz + 0.52f, tyreMat)
            mb.addTexturedBox(0.96f, -0.18f, wz - 0.52f, 1.30f, 0.82f, wz + 0.52f, tyreMat)
        }
        val lod = mb.build()
        return SceneryModelAsset(id, SceneryAtlasGroup.BUILDINGS_AND_PROPS, 1.35f, 5.7f, 3.5f, lod, lod, maxDrawDist = 280f)
    }

    private fun buildPersonModel(id: String, heightM: Float, topLayer: Int, bottomLayer: Int): SceneryModelAsset {
        val skinMat = SceneryMatFlags.packMat(BuildingAtlasLayers.WALL_TERRACOTTA_PLASTER, SceneryMatFlags.OPAQUE_MATTE)
        val topMat = SceneryMatFlags.packMat(topLayer, SceneryMatFlags.OPAQUE_MATTE)
        val botMat = SceneryMatFlags.packMat(bottomLayer, SceneryMatFlags.OPAQUE_MATTE)
        val mb = SceneryMeshBuilder(72, 54)
        mb.addTexturedBox(-0.18f, -0.16f, -0.11f, 0.18f, heightM * 0.48f, 0.11f, botMat)
        mb.addTexturedBox(-0.22f, heightM * 0.48f, -0.13f, 0.22f, heightM * 0.83f, 0.13f, topMat)
        mb.addEllipsoid(0f, heightM * 0.92f, 0f, 0.12f, 0.14f, 0.12f, skinMat, stacks = 3, slices = 5)
        val lod = mb.build()
        return SceneryModelAsset(id, SceneryAtlasGroup.BUILDINGS_AND_PROPS, 0.28f, 0.20f, heightM + 0.05f, lod, lod, maxDrawDist = 140f)
    }

    // ---- Reusable architectural geometry builders for unique per-terminal models ----

    fun addPitchedRoof(
        mb: SceneryMeshBuilder,
        x0: Float, x1: Float,
        z0: Float, z1: Float,
        eaveY: Float, ridgeY: Float,
        roofMat: Float,
        gableMat: Float,
        ridgeAlongX: Boolean = true
    ) {
        val uLen = max(1f, (x1 - x0) / 3.5f)
        val vLen = max(1f, (z1 - z0) / 3.5f)
        if (ridgeAlongX) {
            val zm = (z0 + z1) * 0.5f
            mb.addQuad(x0, eaveY, z0, 0f, vLen, 0.85f, 0f, x1, eaveY, z0, uLen, vLen, 0.85f, 0f, x1, ridgeY, zm, uLen, 0f, 1f, 0f, x0, ridgeY, zm, 0f, 0f, 1f, 0f, 0f, 0.82f, -0.57f, roofMat)
            mb.addQuad(x1, eaveY, z1, 0f, vLen, 0.85f, 0f, x0, eaveY, z1, uLen, vLen, 0.85f, 0f, x0, ridgeY, zm, uLen, 0f, 1f, 0f, x1, ridgeY, zm, 0f, 0f, 1f, 0f, 0f, 0.82f, 0.57f, roofMat)
            // Gable end triangles
            val a = mb.addVertex(x0, eaveY, z0, -1f, 0f, 0f, 0f, 1f, gableMat)
            val b = mb.addVertex(x0, eaveY, z1, -1f, 0f, 0f, 1f, 1f, gableMat)
            val c = mb.addVertex(x0, ridgeY, zm, -1f, 0f, 0f, 0.5f, 0f, gableMat)
            mb.addTriangle(a, b, c)
            val d = mb.addVertex(x1, eaveY, z1, 1f, 0f, 0f, 0f, 1f, gableMat)
            val e = mb.addVertex(x1, eaveY, z0, 1f, 0f, 0f, 1f, 1f, gableMat)
            val f = mb.addVertex(x1, ridgeY, zm, 1f, 0f, 0f, 0.5f, 0f, gableMat)
            mb.addTriangle(d, e, f)
        } else {
            val xm = (x0 + x1) * 0.5f
            mb.addQuad(x0, eaveY, z1, 0f, uLen, 0.85f, 0f, x0, eaveY, z0, vLen, uLen, 0.85f, 0f, xm, ridgeY, z0, vLen, 0f, 1f, 0f, xm, ridgeY, z1, 0f, 0f, 1f, 0f, -0.57f, 0.82f, 0f, roofMat)
            mb.addQuad(x1, eaveY, z0, 0f, uLen, 0.85f, 0f, x1, eaveY, z1, vLen, uLen, 0.85f, 0f, xm, ridgeY, z1, vLen, 0f, 1f, 0f, xm, ridgeY, z0, 0f, 0f, 1f, 0f, 0.57f, 0.82f, 0f, roofMat)
            val a = mb.addVertex(x0, eaveY, z0, 0f, 0f, -1f, 0f, 1f, gableMat)
            val b = mb.addVertex(x1, eaveY, z0, 0f, 0f, -1f, 1f, 1f, gableMat)
            val c = mb.addVertex(xm, ridgeY, z0, 0f, 0f, -1f, 0.5f, 0f, gableMat)
            mb.addTriangle(a, b, c)
            val d = mb.addVertex(x1, eaveY, z1, 0f, 0f, 1f, 0f, 1f, gableMat)
            val e = mb.addVertex(x0, eaveY, z1, 0f, 0f, 1f, 1f, 1f, gableMat)
            val f = mb.addVertex(xm, ridgeY, z1, 0f, 0f, 1f, 0.5f, 0f, gableMat)
            mb.addTriangle(d, e, f)
        }
    }

    fun addArchedCanopyShell(
        mb: SceneryMeshBuilder,
        halfX: Float,
        halfZ: Float,
        eaveY: Float,
        crownY: Float,
        segments: Int,
        roofMat: Float,
        trimMat: Float,
        archAlongX: Boolean = false
    ) {
        val sCount = segments.coerceAtLeast(4)
        for (i in 0 until sCount) {
            val t0 = i.toFloat() / sCount
            val t1 = (i + 1).toFloat() / sCount
            val a0 = t0 * PI.toFloat()
            val a1 = t1 * PI.toFloat()
            val y0 = eaveY + sin(a0) * (crownY - eaveY)
            val y1 = eaveY + sin(a1) * (crownY - eaveY)
            val mat = if (i == 0 || i == sCount - 1) trimMat else roofMat
            if (!archAlongX) {
                val z0 = -halfZ + t0 * (2f * halfZ)
                val z1 = -halfZ + t1 * (2f * halfZ)
                mb.addQuad(
                    -halfX, y0, z0, 0f, 0f, 0.9f, 0f,
                    halfX, y0, z0, halfX * 0.4f, 0f, 0.9f, 0f,
                    halfX, y1, z1, halfX * 0.4f, 1f, 1f, 0f,
                    -halfX, y1, z1, 0f, 1f, 1f, 0f,
                    0f, 1f, 0f, mat
                )
                mb.addQuad(
                    halfX, y0 - 0.14f, z0, 0f, 0f, 0.72f, 0f,
                    -halfX, y0 - 0.14f, z0, halfX * 0.4f, 0f, 0.72f, 0f,
                    -halfX, y1 - 0.14f, z1, halfX * 0.4f, 1f, 0.78f, 0f,
                    halfX, y1 - 0.14f, z1, 0f, 1f, 0.78f, 0f,
                    0f, -1f, 0f, trimMat
                )
            } else {
                val x0 = -halfX + t0 * (2f * halfX)
                val x1 = -halfX + t1 * (2f * halfX)
                mb.addQuad(
                    x0, y0, -halfZ, 0f, 0f, 0.9f, 0f,
                    x0, y0, halfZ, halfZ * 0.4f, 0f, 0.9f, 0f,
                    x1, y1, halfZ, halfZ * 0.4f, 1f, 1f, 0f,
                    x1, y1, -halfZ, 0f, 1f, 1f, 0f,
                    0f, 1f, 0f, mat
                )
            }
        }
    }

    /**
     * Builds a weathered terminal apron slab flush at `y = -0.25 .. -0.005` so bus tires ride cleanly
     * at `ROAD_SURFACE_BASE_Y = +0.06f` without z-fighting over road end-cap aprons.
     */
    fun buildApronModel(
        id: String,
        halfX: Float,
        halfZ: Float,
        surfaceLayer: Int,
        borderLayer: Int,
        tileScale: Float = 8.0f
    ): SceneryModelAsset {
        val surfMat = SceneryMatFlags.packMat(surfaceLayer, SceneryMatFlags.ROUGH_RELIEF)
        val kerbMat = SceneryMatFlags.packMat(borderLayer, SceneryMatFlags.OPAQUE_MATTE)
        val mb = SceneryMeshBuilder(96, 64)
        mb.addTexturedBox(
            -halfX, -0.24f, -halfZ,
            halfX, -0.006f, halfZ,
            matFront = kerbMat, matBack = kerbMat, matLeft = kerbMat, matRight = kerbMat,
            matTop = surfMat,
            uScaleTop = (halfX * 2f) / tileScale,
            vScaleTop = (halfZ * 2f) / tileScale,
            aoBottom = 0.80f, aoTop = 0.96f
        )
        val lod = mb.build()
        return SceneryModelAsset(
            id = id,
            atlasGroup = SceneryAtlasGroup.BUILDINGS_AND_PROPS,
            halfX = halfX, halfZ = halfZ, heightY = 0.1f,
            lod0 = lod, lod1 = lod,
            lod0MaxDist = 240f, lod1MaxDist = 360f, maxDrawDist = 420f
        )
    }

    /**
     * Builds a perimeter boundary wall / fence segment grounded to `-0.25f`.
     */
    fun buildWallModel(
        id: String,
        lengthM: Float,
        heightM: Float,
        wallLayer: Int,
        capLayer: Int
    ): SceneryModelAsset {
        val wMat = SceneryMatFlags.packMat(wallLayer, SceneryMatFlags.ROUGH_RELIEF)
        val cMat = SceneryMatFlags.packMat(capLayer, SceneryMatFlags.OPAQUE_MATTE)
        val hx = lengthM * 0.5f
        val mb = SceneryMeshBuilder(80, 60)
        mb.addTexturedBox(-hx, -0.25f, -0.22f, hx, heightM, 0.22f, wMat, uScaleFront = max(1f, lengthM / 4f), vScaleFront = 1f)
        mb.addTexturedBox(-hx - 0.08f, heightM, -0.30f, hx + 0.08f, heightM + 0.18f, 0.30f, cMat, uScaleFront = max(1f, lengthM / 4f))
        // Rhythmic pilasters every ~6m
        val pillarCount = (lengthM / 6f).toInt().coerceAtLeast(2)
        for (i in 0..pillarCount) {
            val px = -hx + (i.toFloat() / pillarCount) * lengthM
            mb.addTexturedBox(px - 0.26f, -0.25f, -0.32f, px + 0.26f, heightM + 0.34f, 0.32f, cMat)
        }
        val lod = mb.build()
        return SceneryModelAsset(id, SceneryAtlasGroup.BUILDINGS_AND_PROPS, hx + 0.2f, 0.35f, heightM + 0.4f, lod, lod, maxDrawDist = 280f)
    }
}
