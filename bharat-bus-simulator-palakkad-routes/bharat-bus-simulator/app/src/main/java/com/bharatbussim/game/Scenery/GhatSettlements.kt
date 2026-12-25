package com.bharatbussim.game.scenery

import com.bharatbussim.game.model.*
import com.bharatbussim.game.scenery.buildings.KeralaBuildingMeshGenerator
import com.bharatbussim.game.scenery.signs.KeralaScenerySignBaker
import com.bharatbussim.game.scenery.signs.SignAtlasLayers
import kotlin.math.cos
import kotlin.math.sin

/** Feed the graded plots through the standard building masks and placement audit. */
internal object GhatSettlements {
    const val FILE = "ghat_sites.csv"
    const val PALAKKAD_FILE = "palakkad_sites.csv"

    fun populate(assets: Map<String,SceneryModelAsset>, instances: MutableList<SceneryInstance>,
                 obbs: MutableList<ObbObstacleInput>, file: String = FILE) {
        val bytes = requireNotNull(FastAssetReader.readAssetBytes(BusTerminalRegistry.getAppContext(), file))
        val shops = KeralaBuildingMeshGenerator.allCommercialArchetypes.associateBy { it.id }
        val rng = DeterministicRng(27193L)
        for (line in bytes.toString(Charsets.UTF_8).lineSequence()) {
            if (line.isBlank()) continue
            val row = line.split(',')
            val id = row[1]
            val asset = assets.getValue(id)
            val x = row[2].toFloat()
            val z = row[3].toFloat()
            val y = row[4].toFloat()
            val yaw = row[5].toFloat()
            val c = cos(yaw)
            val s = sin(yaw)
            val shade = rng.range(.86f,1.03f)
            instances.add(SceneryInstance(id,x,y,z,yaw,1f,shade,shade*rng.range(.93f,1.02f),
                shade*rng.range(.88f,1.01f),asset.halfX,asset.halfZ))
            obbs.add(ObbObstacleInput(cx=x,cz=z,cosYaw=c,sinYaw=s,halfX=asset.halfX,
                halfZ=asset.halfZ,material=ImpactMaterial.CONCRETE_BUILDING,label="Kerala town building"))
            fun panel(layer: Int, height: Float, depth: Float, width: Float, lateral: Float=0f,
                      poster: Boolean=false) {
                val sign = if (poster) KeralaScenerySignBaker.cinemaHoardingModelId(layer)
                    else KeralaScenerySignBaker.streetFasciaModelId(layer)
                val board = assets.getValue(sign)
                instances.add(SceneryInstance(sign,x+depth*s+lateral*c,y+height,z-depth*c+lateral*s,
                    yaw,1f,halfX=width/2,halfZ=board.halfZ,staticWidthScale=width/(2*board.halfX)))
            }
            when (id) {
                "bldg_mall" -> panel(SignAtlasLayers.GHAT_MALL,4.64f,8.39f,9.6f)
                "bldg_food_court" -> panel(SignAtlasLayers.GHAT_COURT,3.72f,7.65f,8.8f)
                "bldg_lookout" -> panel(SignAtlasLayers.GHAT_VIEW,3.12f,5.65f,5.7f)
                "bldg_tea_house" -> panel(SignAtlasLayers.GHAT_TEA,3.72f,6.65f,7.4f)
                "bldg_cinema_theatre" -> {
                    panel(SignAtlasLayers.GHAT_CINEMA,4.24f,13.7f,11.6f)
                    panel(SignAtlasLayers.POSTER_CINEMA_ACTION,5.9f,11.42f,5.8f,-4.7f,true)
                    panel(SignAtlasLayers.POSTER_CINEMA_DRAMA,5.9f,11.42f,5.8f,4.7f,true)
                }
                else -> shops[id]?.let { shop ->
                    panel(shop.defaultSignLayer,shop.floorHeightM-.84f,shop.depthM*.5f+.31f,
                        minOf(8.5f,shop.widthM*.9f))
                }
            }
        }
    }
}
