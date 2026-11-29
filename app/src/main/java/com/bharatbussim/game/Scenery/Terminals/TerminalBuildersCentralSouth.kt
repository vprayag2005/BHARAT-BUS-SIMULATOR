package com.bharatbussim.game.scenery.terminals

import com.bharatbussim.game.model.BusTerminalSpec
import com.bharatbussim.game.scenery.signs.TerminalSignLayers
import kotlin.math.PI

internal object TerminalBuildersCentralSouth {

    // =========================================================================
    // 3. CHALAKUDY BUS STAND — Clerestory Portal Roof, 10 Empty Bays, 5 Shops
    // =========================================================================
    fun buildChalakudy(spec: BusTerminalSpec, ctx: TerminalBuildContext) {
        TerminalCommonElementsBuilder.buildStandardTerminal(
            spec,
            ctx,
            StandardTerminalConfig(
                prefix = "term_chalakudy",
                centerX = 2675.0f,
                centerZ = -5331.0f,
                plotMinX = 2620.0f,
                plotMaxX = 2730.0f,
                plotMinZ = -5390.0f,
                plotMaxZ = -5272.0f,
                standYaw = (PI * 0.5).toFloat(),
                platWorldX = 2686.5f,
                platWorldZ = -5331.0f,
                shopsWorldX = 2692.2f,
                shopsWorldZ = -5331.0f,
                shopLayers = intArrayOf(
                    TerminalSignLayers.TERM_SHOP_TEA,
                    TerminalSignLayers.TERM_SHOP_BAKERY,
                    TerminalSignLayers.TERM_SHOP_NEWS,
                    TerminalSignLayers.TERM_SHOP_FRUITS,
                    TerminalSignLayers.TERM_SHOP_TICKET
                ),
                gateSignLayer = TerminalSignLayers.TERM_GATE_CHALAKUDY,
                gates = listOf(
                    TerminalGateDef('W', -5294.0f, isEntry = true),
                    TerminalGateDef('W', -5368.0f, isEntry = false)
                ),
                islands = listOf(
                    TerminalIslandDef(2623.0f, 2644.0f, -5332.0f, -5330.0f),
                    TerminalIslandDef(2623.0f, 2639.0f, -5301.0f, -5299.0f)
                ),
                lights = arrayOf(
                    floatArrayOf(2624.0f, -5276.0f, 0f),
                    floatArrayOf(2726.0f, -5276.0f, 0f),
                    floatArrayOf(2726.0f, -5331.0f, (-PI * 0.5).toFloat()),
                    floatArrayOf(2726.0f, -5386.0f, PI.toFloat()),
                    floatArrayOf(2624.0f, -5386.0f, PI.toFloat()),
                    floatArrayOf(2624.0f, -5331.0f, (PI * 0.5).toFloat())
                ),
                entryBoardX = 2619.2f,
                entryBoardZ = -5289.6f,
                entryBoardYaw = (-PI * 0.5).toFloat(),
                exitBoardX = 2621.8f,
                exitBoardZ = -5372.4f,
                exitBoardYaw = (PI * 0.5).toFloat()
            )
        )
    }

    // =========================================================================
    // 5. SAKTHAN THAMPURAN BUS STAND — Cantilever Steel Truss, 10 Empty Bays, 5 Shops
    // =========================================================================
    fun buildSakthan(spec: BusTerminalSpec, ctx: TerminalBuildContext) {
        TerminalCommonElementsBuilder.buildStandardTerminal(
            spec,
            ctx,
            StandardTerminalConfig(
                prefix = "term_sakthan",
                centerX = 1.0f,
                centerZ = -175.0f,
                plotMinX = -42.0f,
                plotMaxX = 44.0f,
                plotMinZ = -214.0f,
                plotMaxZ = -136.0f,
                standYaw = 0f,
                platWorldX = -1.75f,
                platWorldZ = -191.2f,
                shopsWorldX = -1.5f,
                shopsWorldZ = -196.7f,
                shopLayers = intArrayOf(
                    TerminalSignLayers.TERM_SHOP_TEA,
                    TerminalSignLayers.TERM_SHOP_BAKERY,
                    TerminalSignLayers.TERM_SHOP_NEWS,
                    TerminalSignLayers.TERM_SHOP_FRUITS,
                    TerminalSignLayers.TERM_SHOP_TICKET
                ),
                gateSignLayer = TerminalSignLayers.TERM_GATE_SAKTHAN,
                gates = listOf(
                    TerminalGateDef('N', 7.0f, isEntry = true),
                    TerminalGateDef('S', 26.5f, isEntry = false)
                ),
                islands = listOf(
                    TerminalIslandDef(20.6f, 22.4f, -211.0f, -174.0f),
                    TerminalIslandDef(12.6f, 14.6f, -154.0f, -138.0f)
                ),
                lights = arrayOf(
                    floatArrayOf(-38.0f, -138.0f, 0f),
                    floatArrayOf(-4.0f, -138.0f, 0f),
                    floatArrayOf(36.0f, -138.0f, 0f),
                    floatArrayOf(40.5f, -176.0f, (-PI * 0.5).toFloat()),
                    floatArrayOf(38.0f, -211.5f, PI.toFloat()),
                    floatArrayOf(-38.0f, -211.5f, PI.toFloat())
                ),
                entryBoardX = 11.4f,
                entryBoardZ = -135.2f,
                entryBoardYaw = 0f,
                exitBoardX = 30.8f,
                exitBoardZ = -212.5f,
                exitBoardYaw = PI.toFloat()
            )
        )
    }
}
