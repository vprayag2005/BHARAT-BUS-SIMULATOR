package com.bharatbussim.game.scenery.terminals

import com.bharatbussim.game.model.BusTerminalSpec
import com.bharatbussim.game.scenery.signs.TerminalSignLayers
import kotlin.math.PI

internal object TerminalBuildersWestCoast {

    // =========================================================================
    // 1. TRIPRAYAR BUS STAND — Terracotta Mono-Slope Shed, 10 Echelon Bays, 4 Shops
    // =========================================================================
    fun buildTriprayar(spec: BusTerminalSpec, ctx: TerminalBuildContext) {
        TerminalCommonElementsBuilder.buildStandardTerminal(
            spec,
            ctx,
            StandardTerminalConfig(
                prefix = "term_triprayar",
                centerX = -2144.0f,
                centerZ = -2461.0f,
                plotMinX = -2194.0f,
                plotMaxX = -2094.0f,
                plotMinZ = -2514.0f,
                plotMaxZ = -2408.0f,
                standYaw = (PI * 0.5).toFloat(),
                platWorldX = -2131.5f,
                platWorldZ = -2461.0f,
                shopsWorldX = -2125.8f,
                shopsWorldZ = -2461.0f,
                shopLayers = intArrayOf(
                    TerminalSignLayers.TERM_SHOP_TEA,
                    TerminalSignLayers.TERM_SHOP_BAKERY,
                    TerminalSignLayers.TERM_SHOP_FRUITS,
                    TerminalSignLayers.TERM_SHOP_TICKET
                ),
                gateSignLayer = TerminalSignLayers.TERM_GATE_TRIPRAYAR,
                gates = listOf(
                    TerminalGateDef('W', -2424.0f, isEntry = true),
                    TerminalGateDef('W', -2498.0f, isEntry = false)
                ),
                islands = listOf(
                    TerminalIslandDef(-2191.0f, -2172.0f, -2462.0f, -2460.0f),
                    TerminalIslandDef(-2191.0f, -2176.0f, -2431.0f, -2429.0f)
                ),
                lights = arrayOf(
                    floatArrayOf(-2190.0f, -2412.0f, 0f),
                    floatArrayOf(-2098.0f, -2412.0f, 0f),
                    floatArrayOf(-2098.0f, -2461.0f, (-PI * 0.5).toFloat()),
                    floatArrayOf(-2098.0f, -2510.0f, PI.toFloat()),
                    floatArrayOf(-2190.0f, -2510.0f, PI.toFloat()),
                    floatArrayOf(-2190.0f, -2461.0f, (PI * 0.5).toFloat())
                ),
                entryBoardX = -2194.8f,
                entryBoardZ = -2419.6f,
                entryBoardYaw = (-PI * 0.5).toFloat(),
                exitBoardX = -2192.2f,
                exitBoardZ = -2502.4f,
                exitBoardYaw = (PI * 0.5).toFloat()
            )
        )
    }

    // =========================================================================
    // 2. CHAVAKKAD BUS STAND — Arched Barrel Vault Roof, 10 Empty Bays, 4 Shops
    // =========================================================================
    fun buildChavakkad(spec: BusTerminalSpec, ctx: TerminalBuildContext) {
        TerminalCommonElementsBuilder.buildStandardTerminal(
            spec,
            ctx,
            StandardTerminalConfig(
                prefix = "term_chavakkad",
                centerX = -4301.0f,
                centerZ = 940.0f,
                plotMinX = -4362.0f,
                plotMaxX = -4240.0f,
                plotMinZ = 898.0f,
                plotMaxZ = 982.0f,
                standYaw = PI.toFloat(),
                platWorldX = -4301.0f,
                platWorldZ = 954.5f,
                shopsWorldX = -4301.0f,
                shopsWorldZ = 960.2f,
                shopLayers = intArrayOf(
                    TerminalSignLayers.TERM_SHOP_TEA,
                    TerminalSignLayers.TERM_SHOP_BAKERY,
                    TerminalSignLayers.TERM_SHOP_NEWS,
                    TerminalSignLayers.TERM_SHOP_TICKET
                ),
                gateSignLayer = TerminalSignLayers.TERM_GATE_CHAVAKKAD,
                gates = listOf(
                    TerminalGateDef('S', -4340.0f, isEntry = true),
                    TerminalGateDef('S', -4262.9f, isEntry = false)
                ),
                islands = listOf(
                    TerminalIslandDef(-4302.5f, -4300.5f, 900.0f, 916.0f),
                    TerminalIslandDef(-4333.5f, -4331.5f, 900.0f, 915.0f)
                ),
                lights = arrayOf(
                    floatArrayOf(-4358.0f, 902.0f, 0f),
                    floatArrayOf(-4301.0f, 902.0f, 0f),
                    floatArrayOf(-4244.0f, 902.0f, 0f),
                    floatArrayOf(-4244.0f, 978.0f, PI.toFloat()),
                    floatArrayOf(-4301.0f, 978.0f, PI.toFloat()),
                    floatArrayOf(-4358.0f, 978.0f, PI.toFloat())
                ),
                entryBoardX = -4344.4f,
                entryBoardZ = 897.2f,
                entryBoardYaw = PI.toFloat(),
                exitBoardX = -4258.5f,
                exitBoardZ = 899.8f,
                exitBoardYaw = 0f
            )
        )
    }

    // =========================================================================
    // 4. GURUVAYUR BUS STAND — Pitched Kerala Gable Roof, 10 Empty Bays, 6 Shops
    // =========================================================================
    fun buildGuruvayur(spec: BusTerminalSpec, ctx: TerminalBuildContext) {
        TerminalCommonElementsBuilder.buildStandardTerminal(
            spec,
            ctx,
            StandardTerminalConfig(
                prefix = "term_guruvayur",
                centerX = -2731.0f,
                centerZ = 1324.0f,
                plotMinX = -2796.0f,
                plotMaxX = -2666.0f,
                plotMinZ = 1278.0f,
                plotMaxZ = 1370.0f,
                standYaw = PI.toFloat(),
                platWorldX = -2731.0f,
                platWorldZ = 1338.5f,
                shopsWorldX = -2731.0f,
                shopsWorldZ = 1344.2f,
                shopLayers = intArrayOf(
                    TerminalSignLayers.TERM_SHOP_TEA,
                    TerminalSignLayers.TERM_SHOP_BAKERY,
                    TerminalSignLayers.TERM_SHOP_NEWS,
                    TerminalSignLayers.TERM_SHOP_FRUITS,
                    TerminalSignLayers.TERM_SHOP_TICKET,
                    TerminalSignLayers.TERM_SHOP_COOLBAR
                ),
                gateSignLayer = TerminalSignLayers.TERM_GATE_GURUVAYUR,
                gates = listOf(
                    TerminalGateDef('S', -2688.0f, isEntry = true),
                    TerminalGateDef('S', -2776.0f, isEntry = false)
                ),
                islands = listOf(
                    TerminalIslandDef(-2733.0f, -2731.0f, 1280.0f, 1296.0f),
                    TerminalIslandDef(-2695.0f, -2693.0f, 1280.0f, 1296.0f)
                ),
                lights = arrayOf(
                    floatArrayOf(-2792.0f, 1281.5f, 0f),
                    floatArrayOf(-2725.0f, 1281.5f, 0f),
                    floatArrayOf(-2670.0f, 1281.5f, 0f),
                    floatArrayOf(-2670.0f, 1366.5f, PI.toFloat()),
                    floatArrayOf(-2731.0f, 1366.5f, PI.toFloat()),
                    floatArrayOf(-2792.0f, 1366.5f, PI.toFloat())
                ),
                entryBoardX = -2683.6f,
                entryBoardZ = 1277.2f,
                entryBoardYaw = PI.toFloat(),
                exitBoardX = -2780.4f,
                exitBoardZ = 1279.8f,
                exitBoardYaw = 0f
            )
        )
    }
}
