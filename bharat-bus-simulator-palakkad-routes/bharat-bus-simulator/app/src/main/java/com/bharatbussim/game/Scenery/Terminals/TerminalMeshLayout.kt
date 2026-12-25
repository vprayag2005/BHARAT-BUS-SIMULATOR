package com.bharatbussim.game.scenery.terminals

import com.bharatbussim.game.model.BusTerminalRegistry
import com.bharatbussim.game.model.BusTerminalSpec
import com.bharatbussim.game.model.ImpactMaterial
import com.bharatbussim.game.model.ObbObstacleInput
import kotlin.math.cos
import kotlin.math.sin

internal data class TerminalMeshCollider(
    val name: String,
    val x: Float,
    val z: Float,
    val halfX: Float,
    val halfZ: Float,
    val yaw: Float,
    val material: Int
)

internal class TerminalMeshLayout(
    private val prefix: String,
    private val colliders: List<TerminalMeshCollider>,
    private val roofs: List<FloatArray>,
    private val decks: List<FloatArray>
) {
    val modelIds: List<String> = listOf(
        "apron", "platform", "shops", "compound_wall", "canopy", "signs", "trees", "props", "building"
    ).map { "term_${prefix}_${it}_v2" }

    fun place(spec: BusTerminalSpec, ctx: TerminalBuildContext, appContext: android.content.Context? = null) {
        val yaw = spec.orientationYawRad
        val c = cos(yaw)
        val s = sin(yaw)
        for (id in modelIds) {
            ctx.registerModel(TerminalMeshLoader.getModel(id, appContext))
            ctx.place(id, spec.entryPoint.x, spec.entryPoint.z, yawRad = yaw, baseY = spec.entryPoint.y)
        }
        for ((index, part) in colliders.withIndex()) {
            val material = when (part.material) {
                1 -> ImpactMaterial.STONE_WALL
                2 -> ImpactMaterial.METAL_SIGN_POLE
                3 -> ImpactMaterial.TREE_WOOD
                else -> ImpactMaterial.CONCRETE_BUILDING
            }
            val rotation = yaw + part.yaw
            ctx.buildingObbs.add(ObbObstacleInput(
                cx = spec.entryPoint.x + c * part.x - s * part.z,
                cz = spec.entryPoint.z + s * part.x + c * part.z,
                cosYaw = cos(rotation), sinYaw = sin(rotation),
                halfX = part.halfX, halfZ = part.halfZ, material = material,
                label = "${spec.id}_${part.name}_$index"
            ))
        }
        ctx.signatures[spec.id] = TerminalVisualSignature(
            spec.id, spec.roofType, spec.paletteId, spec.bays.size, modelIds.toSet(), emptySet()
        )
    }

    private fun contains(polygons: List<FloatArray>, x: Float, z: Float): Boolean =
        polygons.any { quad ->
            var inside = false
            var previous = 6
            for (i in 0..6 step 2) {
                val a = quad[i + 1]
                val b = quad[previous + 1]
                if ((a > z) != (b > z) && x < quad[i] + (quad[previous] - quad[i]) * ((z - a) / (b - a))) {
                    inside = !inside
                }
                previous = i
            }
            inside
        }

    companion object {
        fun surfaceHeight(x: Float, z: Float): Float? {
            val spec = BusTerminalRegistry.findTerminalContainingPlot(x, z) ?: return null
            val layout = TerminalMeshLoader.getLayout(spec.id) ?: return null
            val (lx, lz) = local(spec, x, z)
            return spec.entryPoint.y + if (layout.contains(layout.decks, lx, lz)) 0.16f else 0f
        }

        fun ceilingHeight(x: Float, z: Float): Float? {
            val spec = BusTerminalRegistry.findTerminalContainingPlot(x, z) ?: return null
            val layout = TerminalMeshLoader.getLayout(spec.id) ?: return null
            val (lx, lz) = local(spec, x, z)
            return if (layout.contains(layout.roofs, lx, lz)) spec.entryPoint.y + 5.55f else null
        }

        private fun local(spec: BusTerminalSpec, x: Float, z: Float): Pair<Float, Float> {
            val dx = x - spec.entryPoint.x
            val dz = z - spec.entryPoint.z
            val c = cos(spec.orientationYawRad)
            val s = sin(spec.orientationYawRad)
            return (c * dx + s * dz) to (-s * dx + c * dz)
        }
    }
}
