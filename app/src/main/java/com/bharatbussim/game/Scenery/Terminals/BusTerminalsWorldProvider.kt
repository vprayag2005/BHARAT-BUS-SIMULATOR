package com.bharatbussim.game.scenery.terminals

import com.bharatbussim.game.model.BusTerminalRegistry
import com.bharatbussim.game.model.CircleObstacleInput
import com.bharatbussim.game.model.ObbObstacleInput
import com.bharatbussim.game.scenery.SceneryInstance
import com.bharatbussim.game.scenery.SceneryModelAsset

internal data class BusTerminalsWorldBundle(
    val models: Map<String, SceneryModelAsset>,
    val instances: List<SceneryInstance>,
    val buildingObbs: List<ObbObstacleInput>,
    val circleObstacles: List<CircleObstacleInput>,
    val signatures: Map<String, TerminalVisualSignature>
)

/**
 * Orchestrates all 7 premium, distinct Thrissur District Bus Terminals strictly inside
 * their reserved plots from `assets/terminals.json`.
 */
internal object BusTerminalsWorldProvider {

    @Volatile
    private var cachedBundle: BusTerminalsWorldBundle? = null

    fun ensureBuilt(context: android.content.Context? = null): BusTerminalsWorldBundle {
        cachedBundle?.let { return it }
        synchronized(this) {
            cachedBundle?.let { return it }

            val models = LinkedHashMap<String, SceneryModelAsset>(96)
            models.putAll(TerminalCommonElementsBuilder.buildCommonPropModels())

            val instances = ArrayList<SceneryInstance>(900)
            val buildingObbs = ArrayList<ObbObstacleInput>(128)
            val circleObstacles = ArrayList<CircleObstacleInput>(96)
            val signatures = LinkedHashMap<String, TerminalVisualSignature>(8)

            val ctx = TerminalBuildContext(models, instances, buildingObbs, circleObstacles, signatures)

            for (spec in BusTerminalRegistry.ensureLoaded(context)) {
                val layout = TerminalMeshLoader.getLayout(spec.id, context)
                if (layout != null) {
                    layout.place(spec, ctx, context)
                    continue
                }
                when (spec.id) {
                    BusTerminalRegistry.ID_ANGAMALY, BusTerminalRegistry.ID_MUNNAR,
                    BusTerminalRegistry.ID_OTTAPALAM, BusTerminalRegistry.ID_THIRUVILWAMALA, BusTerminalRegistry.ID_PALAKKAD ->
                        TerminalProceduralFallbackBuilder.placeHillRouteStand(spec, ctx)
                    BusTerminalRegistry.ID_TRIPRAYAR -> TerminalBuildersWestCoast.buildTriprayar(spec, ctx)
                    BusTerminalRegistry.ID_CHAVAKKAD -> TerminalBuildersWestCoast.buildChavakkad(spec, ctx)
                    BusTerminalRegistry.ID_CHALAKUDY -> TerminalBuildersCentralSouth.buildChalakudy(spec, ctx)
                    BusTerminalRegistry.ID_GURUVAYUR -> TerminalBuildersWestCoast.buildGuruvayur(spec, ctx)
                    BusTerminalRegistry.ID_SAKTHAN -> TerminalBuildersCentralSouth.buildSakthan(spec, ctx)
                    BusTerminalRegistry.ID_VADAKKE -> TerminalBuildersNorthRail.buildVadakke(spec, ctx)
                    BusTerminalRegistry.ID_SHORANUR -> TerminalBuildersNorthRail.buildShoranur(spec, ctx)
                }
            }

            return BusTerminalsWorldBundle(
                models = models,
                instances = instances,
                buildingObbs = buildingObbs,
                circleObstacles = circleObstacles,
                signatures = signatures
            ).also { cachedBundle = it }
        }
    }

    fun buildAllTerminalModels(context: android.content.Context? = null): Map<String, SceneryModelAsset> =
        ensureBuilt(context).models

    fun getVisualSignatures(): Map<String, TerminalVisualSignature> = ensureBuilt().signatures
}
