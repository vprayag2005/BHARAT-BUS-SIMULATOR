package com.bharatbussim.game.scenery.terminals

import com.bharatbussim.game.model.BusTerminalSpec
import com.bharatbussim.game.scenery.signs.TerminalSignLayers
import kotlin.math.PI

internal object TerminalBuildersNorthRail {

    // =========================================================================
    // 6. VADAKKE BUS STAND — Curved Cantilever Sweep, 10 Echelon Bays, 5 Shops
    // =========================================================================
    fun buildVadakke(spec: BusTerminalSpec, ctx: TerminalBuildContext) {
        TerminalCommonElementsBuilder.buildStandardTerminal(
            spec,
            ctx,
            StandardTerminalConfig(
                prefix = "term_vadakke",
                centerX = -36.0f,
                centerZ = 244.0f,
                plotMinX = -84.0f,
                plotMaxX = 12.0f,
                plotMinZ = 200.0f,
                plotMaxZ = 288.0f,
                standYaw = PI.toFloat(),
                platWorldX = -38.0f,
                platWorldZ = 246.5f,
                shopsWorldX = -38.0f,
                shopsWorldZ = 253.5f,
                shopLayers = intArrayOf(
                    TerminalSignLayers.TERM_SHOP_TEA,
                    TerminalSignLayers.TERM_SHOP_BAKERY,
                    TerminalSignLayers.TERM_SHOP_NEWS,
                    TerminalSignLayers.TERM_SHOP_TICKET,
                    TerminalSignLayers.TERM_SHOP_COOLBAR
                ),
                gateSignLayer = TerminalSignLayers.TERM_GATE_VADAKKE,
                gates = listOf(
                    TerminalGateDef('S', -21.5f, isEntry = true),
                    TerminalGateDef('S', -47.5f, isEntry = false)
                ),
                islands = listOf(
                    TerminalIslandDef(-35.5f, -33.5f, 202.0f, 217.5f),
                    TerminalIslandDef(-15.5f, -13.5f, 202.0f, 215.0f)
                ),
                lights = arrayOf(
                    floatArrayOf(-80.0f, 203.5f, 0f),
                    floatArrayOf(-58.0f, 203.5f, 0f),
                    floatArrayOf(6.0f, 203.5f, 0f),
                    floatArrayOf(8.5f, 244.0f, (-PI * 0.5).toFloat()),
                    floatArrayOf(6.0f, 284.5f, PI.toFloat()),
                    floatArrayOf(-80.0f, 284.5f, PI.toFloat())
                ),
                entryBoardX = -17.1f,
                entryBoardZ = 199.2f,
                entryBoardYaw = PI.toFloat(),
                exitBoardX = -51.8f,
                exitBoardZ = 201.8f,
                exitBoardYaw = 0f
            )
        )
    }

    // =========================================================================
    // 7. SHORANUR BUS STAND — Butterfly-V Canopy, 10 Empty Bays, 5 Shops
    // =========================================================================
    fun buildShoranur(spec: BusTerminalSpec, ctx: TerminalBuildContext) {
        TerminalCommonElementsBuilder.buildStandardTerminal(
            spec,
            ctx,
            StandardTerminalConfig(
                prefix = "term_shoranur",
                centerX = 173.0f,
                centerZ = 3075.0f,
                plotMinX = 120.0f,
                plotMaxX = 226.0f,
                plotMinZ = 3018.0f,
                plotMaxZ = 3132.0f,
                standYaw = (PI * 0.5).toFloat(),
                platWorldX = 182.5f,
                platWorldZ = 3075.0f,
                shopsWorldX = 188.2f,
                shopsWorldZ = 3075.0f,
                shopLayers = intArrayOf(
                    TerminalSignLayers.TERM_SHOP_TEA,
                    TerminalSignLayers.TERM_SHOP_BAKERY,
                    TerminalSignLayers.TERM_SHOP_NEWS,
                    TerminalSignLayers.TERM_SHOP_TICKET,
                    TerminalSignLayers.TERM_SHOP_COOLBAR
                ),
                gateSignLayer = TerminalSignLayers.TERM_GATE_SHORANUR,
                gates = listOf(
                    TerminalGateDef('W', 3044.0f, isEntry = true),
                    TerminalGateDef('W', 3106.0f, isEntry = false)
                ),
                islands = listOf(
                    TerminalIslandDef(123.0f, 144.0f, 3074.0f, 3076.0f),
                    TerminalIslandDef(123.0f, 139.0f, 3050.5f, 3052.5f)
                ),
                lights = arrayOf(
                    floatArrayOf(124.0f, 3128.0f, 0f),
                    floatArrayOf(222.0f, 3128.0f, 0f),
                    floatArrayOf(222.0f, 3075.0f, (-PI * 0.5).toFloat()),
                    floatArrayOf(222.0f, 3022.0f, PI.toFloat()),
                    floatArrayOf(124.0f, 3022.0f, PI.toFloat()),
                    floatArrayOf(124.0f, 3075.0f, (PI * 0.5).toFloat())
                ),
                entryBoardX = 119.2f,
                entryBoardZ = 3039.6f,
                entryBoardYaw = (-PI * 0.5).toFloat(),
                exitBoardX = 121.8f,
                exitBoardZ = 3110.4f,
                exitBoardYaw = (PI * 0.5).toFloat()
            )
        )
    }
}
