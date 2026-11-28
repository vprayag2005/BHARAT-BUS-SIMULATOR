package com.bharatbussim.game.scenery.trees

import com.bharatbussim.game.scenery.SceneryAtlasGroup
import com.bharatbussim.game.scenery.SceneryMatFlags
import com.bharatbussim.game.scenery.SceneryMeshBuilder
import com.bharatbussim.game.scenery.SceneryMeshLod
import com.bharatbussim.game.scenery.SceneryModelAsset
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.pow
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * Photorealistic Multi-LOD 3D Procedural Mesh Generator for:
 *  - All 27 Kerala Tree Species (25 from Kerala_Top_25_Trees.pdf + Rain Tree + Banana) × 4 structural variants = 108 models
 *    - LOD0 (<40m): Tapering curved trunk, root flare/buttresses, moss-shaded damp lower trunk,
 *      primary + secondary + tertiary branches, 300 to 860 alpha-tested leaf cards per crown,
 *      flowers & fruits, species-specific traits (coconut ringed curved trunk & dead lower fronds;
 *      rubber diagonal tapping cut & black latex cup; jackfruit cauliflory trunk fruits;
 *      banyan aerial prop roots & buttresses; bamboo arched multi-culms with nodal rings;
 *      rain tree arching umbrella & pink powderpuff blooms; banana pseudostems & hanging bunch),
 *      plus fallen leaf/petal carpet at the trunk base.
 *    - LOD1 (40-145m): 3D curved trunk & primary limbs + merged 3D multi-lobe crown clusters (300-500 tris).
 *    - LOD2 (145-300m): 3D curved trunk + merged 3D crown volume clusters (200-240 tris).
 *    - Impostor (>300m): 3-plane crossed 3D silhouette impostor (6 tris, 12 verts).
 *  - Complete Kerala Roadside Ground Cover & Horizon Backdrop Set (12 models):
 *    - Ferns, Roadside Shrubs, Tall Grass, Banana Plants, Creepers (climbing/draping vines),
 *      Fallen Mossy Logs, Kerala Laterite Rocks, Fallen Leaf Carpets, Paddy Bunds,
 *      and 3 Far-Tree Horizon Forest Walls.
 */
internal object KeralaTreeMeshGenerator {

    const val VARIANTS_PER_SPECIES = KeralaTreeSpeciesCatalog.VARIANTS_PER_SPECIES

    fun treeModelId(speciesId: String, variant: Int): String =
        KeralaTreeSpeciesCatalog.modelId(speciesId, variant)

    const val MODEL_BANANA_CLUMP = "flora_banana_clump"
    const val MODEL_FERN_CLUSTER = "flora_fern_cluster"
    const val MODEL_ROADSIDE_SHRUB = "flora_roadside_shrub"
    const val MODEL_TALL_GRASS = "flora_tall_grass"
    const val MODEL_CREEPER_VINE = "flora_creeper_vine"
    const val MODEL_LATERITE_ROCK = "flora_laterite_rock"
    const val MODEL_FALLEN_LOG = "flora_fallen_log"
    const val MODEL_FALLEN_LEAVES = "flora_fallen_leaves"
    const val MODEL_PADDY_BUND = "flora_paddy_bund"
    const val MODEL_FAR_TREE_WALL_0 = "flora_far_tree_wall_0"
    const val MODEL_FAR_TREE_WALL_1 = "flora_far_tree_wall_1"
    const val MODEL_FAR_TREE_WALL_2 = "flora_far_tree_wall_2"

    // Compatibility aliases
    const val MODEL_FAR_FOREST_WALL = MODEL_FAR_TREE_WALL_0
    const val MODEL_FAR_COCONUT_WALL = MODEL_FAR_TREE_WALL_1
    const val MODEL_FAR_GREEN_HILLS = MODEL_FAR_TREE_WALL_2

    /**
     * Exact count of emitted LOD0 leaf cards per tree model ID, recorded during build for telemetry/verification.
     */
    val lod0LeafCardCounts: MutableMap<String, Int> = LinkedHashMap(128)

    private class SeededRng(seed: Long) {
        private var state = seed xor 0x5DEECE66DL
        fun nextFloat(): Float {
            state = (state * 6364136223846793005L + 1442695040888963407L)
            return ((state ushr 40).toInt() and 0xFFFFFF) / 16777216f
        }
        fun range(minV: Float, maxV: Float): Float = minV + (maxV - minV) * nextFloat()
    }

    fun buildAllFloraModels(): Map<String, SceneryModelAsset> {
        val out = LinkedHashMap<String, SceneryModelAsset>(136)
        lod0LeafCardCounts.clear()

        // 1. All 27 Kerala Tree Species × 4 structural variants = 108 tree models
        for (spec in KeralaTreeSpeciesCatalog.ALL_27_SPECIES) {
            for (variant in 0 until KeralaTreeSpeciesCatalog.VARIANTS_PER_SPECIES) {
                val id = KeralaTreeSpeciesCatalog.modelId(spec.id, variant)
                out[id] = buildTreeSpeciesVariant(spec, variant, id)
            }
        }

        // 2. Complete Kerala Ground Cover & Horizon Forest Backdrop Set (12 models)
        out[MODEL_BANANA_CLUMP] = buildBananaClumpAsset()
        out[MODEL_FERN_CLUSTER] = buildFernClusterAsset()
        out[MODEL_ROADSIDE_SHRUB] = buildRoadsideShrubAsset()
        out[MODEL_TALL_GRASS] = buildTallGrassAsset()
        out[MODEL_CREEPER_VINE] = buildCreeperVineAsset()
        out[MODEL_LATERITE_ROCK] = buildLateriteRockAsset()
        out[MODEL_FALLEN_LOG] = buildFallenLogAsset()
        out[MODEL_FALLEN_LEAVES] = buildFallenLeavesAsset()
        out[MODEL_PADDY_BUND] = buildPaddyBundAsset()
        out[MODEL_FAR_TREE_WALL_0] = buildFarTreeWallAsset(0)
        out[MODEL_FAR_TREE_WALL_1] = buildFarTreeWallAsset(1)
        out[MODEL_FAR_TREE_WALL_2] = buildFarTreeWallAsset(2)

        return out
    }

    // =========================================================================
    // TREE SPECIES MULTI-LOD BUILDER (LOD0 / LOD1 / LOD2 / BILLBOARD)
    // =========================================================================

    private fun buildTreeSpeciesVariant(
        spec: KeralaTreeSpeciesSpec,
        variant: Int,
        modelId: String
    ): SceneryModelAsset {
        val seedBase = spec.id.hashCode().toLong() * 31337L + variant * 7919L
        val cardCounter = IntArray(1)
        val lod0 = buildSingleTreeLod(spec, variant, lod = 0, rng = SeededRng(seedBase), outLeafCards = cardCounter)
        lod0LeafCardCounts[modelId] = cardCounter[0]
        val lod1 = buildSingleTreeLod(spec, variant, lod = 1, rng = SeededRng(seedBase + 101L), outLeafCards = null)
        val lod2 = buildSingleTreeLod(spec, variant, lod = 2, rng = SeededRng(seedBase + 202L), outLeafCards = null)
        val billboard = buildTreeBillboard(spec, variant)
        val shadowProxy = buildTreeShadowProxy(spec, variant)
        return SceneryModelAsset(
            id = modelId,
            atlasGroup = SceneryAtlasGroup.TREES_AND_FLORA,
            halfX = spec.crownRadiusM * 1.05f,
            halfZ = spec.crownRadiusM * 1.05f,
            heightY = spec.typicalHeightM * (0.95f + variant * 0.05f),
            lod0 = lod0,
            lod1 = lod1,
            lod2 = lod2,
            billboard = billboard,
            shadowProxy = shadowProxy,
            lod0MaxDist = 40f,
            lod1MaxDist = 145f,
            lod2MaxDist = 300f,
            maxDrawDist = 540f
        )
    }

    private fun buildSingleTreeLod(
        spec: KeralaTreeSpeciesSpec,
        variant: Int,
        lod: Int,
        rng: SeededRng,
        outLeafCards: IntArray?
    ): SceneryMeshLod {
        val mb = SceneryMeshBuilder(
            initialVerts = if (lod == 0) 2400 else if (lod == 1) 420 else 120,
            initialTris = if (lod == 0) 1400 else if (lod == 1) 240 else 72
        )
        val hScale = 0.89f + variant * 0.07f + rng.range(-0.04f, 0.04f)
        val rScale = 0.90f + variant * 0.06f + rng.range(-0.04f, 0.04f)
        val height = spec.typicalHeightM * hScale
        val crownR = spec.crownRadiusM * rScale
        // Part 3G Tree Look Target: fuller, stronger grounded tapering trunks
        val trunkR = spec.trunkRadiusM * 1.24f * (0.94f + variant * 0.05f)

        val barkMat = SceneryMatFlags.packMat(spec.barkLayer, SceneryMatFlags.ROUGH_RELIEF)
        val mossBarkMat = SceneryMatFlags.packMat(TreeAtlasLayers.LAYER_BARK_MOSSY, SceneryMatFlags.ROUGH_RELIEF)
        val leafMat = SceneryMatFlags.packMat(spec.foliageLayer, SceneryMatFlags.ALPHA_CUTOUT)
        val flowerMat = if (spec.flowerLayer >= 0) {
            SceneryMatFlags.packMat(spec.flowerLayer, SceneryMatFlags.ALPHA_CUTOUT)
        } else leafMat
        val fruitMat = if (spec.fruitLayer >= 0) {
            SceneryMatFlags.packMat(spec.fruitLayer, SceneryMatFlags.ALPHA_CUTOUT or SceneryMatFlags.GLOSSY_METAL)
        } else leafMat

        when (spec.archetype) {
            TreeArchetype.PALM -> buildCoconutPalm(mb, spec, lod, height, crownR, trunkR, barkMat, leafMat, fruitMat, rng, outLeafCards)
            TreeArchetype.BAMBOO_CLUMP -> buildBambooClump(mb, spec, lod, height, crownR, trunkR, barkMat, leafMat, rng, outLeafCards)
            TreeArchetype.BANANA_CLUMP -> buildBananaSpeciesTree(mb, spec, lod, height, crownR, trunkR, barkMat, leafMat, fruitMat, rng, outLeafCards)
            else -> buildBroadleafOrTimberTree(mb, spec, lod, height, crownR, trunkR, barkMat, mossBarkMat, leafMat, flowerMat, fruitMat, rng, outLeafCards)
        }

        // Fallen leaves / petals carpet & organic root collar litter at trunk base (LOD0 only to cut distant overdraw)
        if (lod == 0) {
            addFallenLeafBaseCarpet(mb, spec, trunkR, crownR, lod, rng)
        }

        return mb.build()
    }

    // -------------------------------------------------------------------------
    // 1. COCONUT PALM (Ringed curved trunk, dead lower fronds, arched green fronds, coconut bunches)
    // -------------------------------------------------------------------------
    private fun buildCoconutPalm(
        mb: SceneryMeshBuilder,
        spec: KeralaTreeSpeciesSpec,
        lod: Int,
        height: Float,
        crownR: Float,
        trunkR: Float,
        barkMat: Float,
        frondMat: Float,
        fruitMat: Float,
        rng: SeededRng,
        outLeafCards: IntArray?
    ) {
        val segs = when (lod) { 0 -> 14; 1 -> 8; else -> 5 }
        val sides = when (lod) { 0 -> 8; else -> 5 }
        val leanAngle = rng.range(0f, (PI * 2.0).toFloat())
        val leanDist = height * rng.range(0.11f, 0.24f)
        val sCurve = rng.range(-0.35f, 0.45f)

        val sx = FloatArray(segs + 1)
        val sy = FloatArray(segs + 1)
        val sz = FloatArray(segs + 1)
        val rad = FloatArray(segs + 1)
        for (i in 0..segs) {
            val t = i.toFloat() / segs.toFloat()
            val bend = t.pow(1.65f) * leanDist + sin(t * PI).toFloat() * sCurve
            sx[i] = cos(leanAngle) * bend
            sz[i] = sin(leanAngle) * bend
            // Sink palm root bulb 24 cm into ground so roots never float even at minimum scale or on slopes
            sy[i] = if (i == 0) -0.24f else t * height * 0.90f
            val ringPulse = if (lod == 0) (if (i % 2 == 0) 1.07f else 0.95f) else 1.0f
            val flare = 1.0f + 0.72f * (1f - t).pow(3.4f)
            rad[i] = trunkR * (1.0f - 0.42f * t) * flare * ringPulse
        }
        mb.addCurvedTube(
            sx, sy, sz, rad, sides, barkMat,
            uTile = 2.2f, vTilePerMeter = 1.42f,
            aoBase = 0.50f, aoTop = 0.96f, windMax = 0.26f, capTop = true
        )

        val crownX = sx[segs]
        val crownY = sy[segs]
        val crownZ = sz[segs]

        // Hanging green & golden-orange coconut bunches under crown heart (LOD0 only)
        if (lod == 0) {
            val nutBunches = 6
            for (b in 0 until nutBunches) {
                val a = b * (PI * 2.0 / nutBunches).toFloat() + rng.range(-0.22f, 0.22f)
                val bx = crownX + cos(a) * (trunkR * 1.45f)
                val bz = crownZ + sin(a) * (trunkR * 1.45f)
                val by = crownY - rng.range(0.32f, 0.72f)
                emitBentCard(
                    mb, bx, by, bz,
                    nx = cos(a), ny = -0.15f, nz = sin(a),
                    width = 0.62f, height = 0.68f,
                    u0 = 0.52f, v0 = 0.04f, u1 = 0.96f, v1 = 0.48f,
                    mat = fruitMat, ao = 0.86f, wind = 0.24f
                )
            }
        }

        // Dead dry tawny lower coconut fronds hanging beneath the green crown
        val deadMat = SceneryMatFlags.packMat(TreeAtlasLayers.LAYER_DEAD_COCONUT_FROND, SceneryMatFlags.ALPHA_CUTOUT)
        val deadFronds = when (lod) { 0 -> 5; 1 -> 3; else -> 0 }
        val deadSegs = if (lod == 0) 5 else 2
        for (df in 0 until deadFronds) {
            val az = (df.toFloat() / deadFronds) * (PI * 2.0).toFloat() + rng.range(-0.25f, 0.25f)
            val dx = cos(az); val dz = sin(az)
            val rx = -dz; val rz = dx
            val flen = crownR * rng.range(0.68f, 0.88f)
            val fw = 0.64f
            for (seg in 0 until deadSegs) {
                val t0 = seg.toFloat() / deadSegs
                val t1 = (seg + 1f) / deadSegs
                val p0x = crownX + dx * (t0 * flen * 0.62f)
                val p0z = crownZ + dz * (t0 * flen * 0.62f)
                val p0y = crownY - 0.18f - t0 * flen * 0.78f - t0 * t0 * 0.9f
                val p1x = crownX + dx * (t1 * flen * 0.62f)
                val p1z = crownZ + dz * (t1 * flen * 0.62f)
                val p1y = crownY - 0.18f - t1 * flen * 0.78f - t1 * t1 * 0.9f
                val w0 = fw * (0.55f + 0.45f * sin(t0 * PI).toFloat())
                val w1 = fw * (0.55f + 0.45f * sin(t1 * PI).toFloat())
                mb.addQuad(
                    p0x - rx * w0, p0y, p0z - rz * w0, 0f, 1f - t0, 0.66f, 0.25f + t0 * 0.3f,
                    p0x + rx * w0, p0y, p0z + rz * w0, 1f, 1f - t0, 0.66f, 0.25f + t0 * 0.3f,
                    p1x + rx * w1, p1y, p1z + rz * w1, 1f, 1f - t1, 0.74f, 0.25f + t1 * 0.3f,
                    p1x - rx * w1, p1y, p1z - rz * w1, 0f, 1f - t1, 0.74f, 0.25f + t1 * 0.3f,
                    dx * 0.4f, 0.65f, dz * 0.4f, deadMat
                )
                if (outLeafCards != null) outLeafCards[0]++
            }
        }

        // Lush arched 3D V-folded coconut palm fronds across ALL LODs (26 at LOD0, 14 at LOD1, 13 at LOD2 — ZERO ellipsoid balls!)
        val frondCount = when (lod) { 0 -> 26; 1 -> 14; else -> 13 }
        val frondSegs = when (lod) { 0 -> 7; 1 -> 3; else -> 3 }
        for (f in 0 until frondCount) {
            val tier = f % 3
            val az = (f.toFloat() / frondCount) * (PI * 2.0).toFloat() + rng.range(-0.14f, 0.14f)
            val dx = cos(az); val dz = sin(az)
            val rx = -dz; val rz = dx
            val fLen = crownR * when (tier) {
                0 -> rng.range(0.95f, 1.16f)
                1 -> rng.range(0.92f, 1.12f)
                else -> rng.range(0.70f, 0.90f)
            }
            val startPitch = when (tier) { 0 -> 0.14f; 1 -> 0.46f; else -> 0.88f }
            val droopAmp = when (tier) { 0 -> 2.15f; 1 -> 1.50f; else -> 0.82f }
            val maxHalfW = crownR * (if (lod == 0) 0.23f else 0.28f)

            for (seg in 0 until frondSegs) {
                val t0 = seg.toFloat() / frondSegs
                val t1 = (seg + 1f) / frondSegs
                val p0x = crownX + dx * (t0 * fLen)
                val p0z = crownZ + dz * (t0 * fLen)
                val p0y = crownY + sin(startPitch) * (t0 * fLen) - t0 * t0 * droopAmp
                val p1x = crownX + dx * (t1 * fLen)
                val p1z = crownZ + dz * (t1 * fLen)
                val p1y = crownY + sin(startPitch) * (t1 * fLen) - t1 * t1 * droopAmp

                val w0 = maxHalfW * (0.36f + 0.64f * sin(t0 * PI).toFloat())
                val w1 = maxHalfW * (0.36f + 0.64f * sin(t1 * PI).toFloat())
                val vDrop0 = w0 * 0.44f
                val vDrop1 = w1 * 0.44f
                val ao0 = 0.78f + 0.22f * t0
                val ao1 = 0.78f + 0.22f * t1
                val wind0 = 0.28f + 0.62f * t0
                val wind1 = 0.28f + 0.62f * t1

                // Always emit genuine 3D V-folded twin-leaflet planes at LOD0, LOD1, and LOD2
                mb.addQuad(
                    p0x, p0y, p0z, 0.5f, 1f - t0, ao0, wind0,
                    p0x - rx * w0, p0y - vDrop0, p0z - rz * w0, 0f, 1f - t0, ao0, wind0,
                    p1x - rx * w1, p1y - vDrop1, p1z - rz * w1, 0f, 1f - t1, ao1, wind1,
                    p1x, p1y, p1z, 0.5f, 1f - t1, ao1, wind1,
                    -rx * 0.35f, 0.88f, -rz * 0.35f, frondMat
                )
                mb.addQuad(
                    p0x, p0y, p0z, 0.5f, 1f - t0, ao0, wind0,
                    p1x, p1y, p1z, 0.5f, 1f - t1, ao1, wind1,
                    p1x + rx * w1, p1y - vDrop1, p1z + rz * w1, 1f, 1f - t1, ao1, wind1,
                    p0x + rx * w0, p0y - vDrop0, p0z + rz * w0, 1f, 1f - t0, ao0, wind0,
                    rx * 0.35f, 0.88f, rz * 0.35f, frondMat
                )
                if (outLeafCards != null) outLeafCards[0] += 2
            }
        }
    }

    // -------------------------------------------------------------------------
    // 2. BAMBOO CLUMP (14 arching segmented nodal culms + 480 feathery sprays at LOD0)
    // -------------------------------------------------------------------------
    private fun buildBambooClump(
        mb: SceneryMeshBuilder,
        spec: KeralaTreeSpeciesSpec,
        lod: Int,
        height: Float,
        crownR: Float,
        trunkR: Float,
        culmMat: Float,
        leafMat: Float,
        rng: SeededRng,
        outLeafCards: IntArray?
    ) {
        val culms = when (lod) { 0 -> 14; 1 -> 5; else -> 4 }
        val segs = when (lod) { 0 -> 8; 1 -> 4; else -> 3 }
        val sides = when (lod) { 0 -> 6; else -> 4 }
        val totalCards = if (lod == 0) spec.lod0LeafCards else 0
        val cardsPerCulm = if (lod == 0) max(2, (totalCards + culms - 1) / culms) else 0

        for (c in 0 until culms) {
            val az = (c.toFloat() / culms) * (PI * 2.0).toFloat() + rng.range(-0.22f, 0.22f)
            val baseOff = rng.range(0.16f, 0.66f)
            val ch = height * rng.range(0.74f, 1.08f)
            val archOut = crownR * rng.range(0.68f, 1.18f)
            val sx = FloatArray(segs + 1)
            val sy = FloatArray(segs + 1)
            val sz = FloatArray(segs + 1)
            val rad = FloatArray(segs + 1)
            for (i in 0..segs) {
                val t = i.toFloat() / segs
                val outD = baseOff + t.pow(1.9f) * archOut
                sx[i] = cos(az) * outD
                sz[i] = sin(az) * outD
                sy[i] = if (i == 0) -0.22f else t * ch - t.pow(3.1f) * 1.45f
                rad[i] = trunkR * (1.05f - 0.56f * t)
            }
            mb.addCurvedTube(
                sx, sy, sz, rad, sides, culmMat,
                uTile = 1.6f, vTilePerMeter = 1.25f,
                aoBase = 0.54f, aoTop = 0.96f, windMax = 0.62f, capTop = false
            )

            if (lod == 0) {
                for (lc in 0 until cardsPerCulm) {
                    val frac = 0.30f + (lc.toFloat() / cardsPerCulm) * 0.68f
                    val nodeIdx = (frac * segs).toInt().coerceIn(2, segs)
                    val ox = sx[nodeIdx] + rng.range(-0.92f, 0.92f)
                    val oy = sy[nodeIdx] + rng.range(-0.55f, 0.62f)
                    val oz = sz[nodeIdx] + rng.range(-0.92f, 0.92f)
                    val cardW = rng.range(1.15f, 1.75f)
                    val ca = az + rng.range(-1.4f, 1.4f)
                    emitBentCard(
                        mb, ox, oy, oz,
                        nx = cos(ca), ny = rng.range(0.12f, 0.55f), nz = sin(ca),
                        width = cardW, height = cardW * 0.78f,
                        u0 = 0f, v0 = 0f, u1 = 1f, v1 = 1f,
                        mat = leafMat, ao = 0.76f + frac * 0.22f, wind = 0.45f + frac * 0.48f
                    )
                    if (outLeafCards != null) outLeafCards[0]++
                }
            } else {
                // LOD1 & LOD2: feathery multi-angled 3D bamboo leaf-spray clusters along upper arching culms (ZERO ellipsoid blobs!)
                val lodCards = if (lod == 1) 10 else 15
                for (lc in 0 until lodCards) {
                    val frac = 0.34f + (lc.toFloat() / lodCards) * 0.64f
                    val nodeIdx = (frac * segs).toInt().coerceIn(1, segs)
                    val spread = if (lod == 1) 1.15f else 1.45f
                    val ox = sx[nodeIdx] + rng.range(-spread, spread)
                    val oy = sy[nodeIdx] + rng.range(-0.65f, 0.75f)
                    val oz = sz[nodeIdx] + rng.range(-spread, spread)
                    val cardW = if (lod == 1) rng.range(1.90f, 2.75f) else rng.range(2.50f, 3.45f)
                    val ca = az + lc * 1.18f + rng.range(-0.6f, 0.6f)
                    emitBentCard(
                        mb, ox, oy, oz,
                        nx = cos(ca), ny = rng.range(0.18f, 0.62f), nz = sin(ca),
                        width = cardW, height = cardW * 0.82f,
                        u0 = 0f, v0 = 0f, u1 = 1f, v1 = 1f,
                        mat = leafMat, ao = (0.56f + frac * 0.44f).coerceIn(0.56f, 1.0f), wind = 0.42f + frac * 0.46f
                    )
                }
            }
        }
    }

    // -------------------------------------------------------------------------
    // 3. KERALA BANANA SPECIES (Multi-pseudostem clump + 350 torn blade cards at LOD0 + 3D clusters at LOD1/LOD2)
    // -------------------------------------------------------------------------
    private fun buildBananaSpeciesTree(
        mb: SceneryMeshBuilder,
        spec: KeralaTreeSpeciesSpec,
        lod: Int,
        height: Float,
        crownR: Float,
        trunkR: Float,
        stemMat: Float,
        bladeMat: Float,
        fruitMat: Float,
        rng: SeededRng,
        outLeafCards: IntArray?
    ) {
        val stems = when (lod) { 0 -> 5; 1 -> 3; else -> 2 }
        val bladesPerStem = when (lod) { 0 -> 14; 1 -> 3; else -> 0 }
        val segsPerBlade = when (lod) { 0 -> 5; 1 -> 2; else -> 0 } // 5 * 14 * 5 = 350 cards at LOD0

        for (st in 0 until stems) {
            val az = (st.toFloat() / stems) * (PI * 2.0).toFloat() + rng.range(-0.25f, 0.25f)
            val off = if (st == 0) 0f else rng.range(0.38f, 0.78f)
            val bx = cos(az) * off
            val bz = sin(az) * off
            val stemH = height * (if (st == 0) 0.70f else rng.range(0.46f, 0.64f))
            val r = trunkR * (if (st == 0) 1.12f else rng.range(0.76f, 0.96f))

            val spineX = if (lod == 0) {
                floatArrayOf(bx, bx + cos(az) * 0.14f, bx + cos(az) * 0.28f)
            } else {
                floatArrayOf(bx, bx + cos(az) * 0.10f, bx + cos(az) * 0.20f, bx + cos(az) * 0.28f)
            }
            val spineY = if (lod == 0) {
                floatArrayOf(-0.20f, stemH * 0.52f, stemH)
            } else {
                floatArrayOf(-0.20f, stemH * 0.34f, stemH * 0.68f, stemH)
            }
            val spineZ = if (lod == 0) {
                floatArrayOf(bz, bz + sin(az) * 0.14f, bz + sin(az) * 0.28f)
            } else {
                floatArrayOf(bz, bz + sin(az) * 0.10f, bz + sin(az) * 0.20f, bz + sin(az) * 0.28f)
            }
            val radii = if (lod == 0) {
                floatArrayOf(r * 1.24f, r * 0.94f, r * 0.74f)
            } else {
                floatArrayOf(r * 1.24f, r * 1.04f, r * 0.86f, r * 0.72f)
            }
            mb.addCurvedTube(
                spineX, spineY, spineZ, radii,
                sides = if (lod == 0) 7 else 4,
                packedMat = stemMat, uTile = 1f, vTilePerMeter = 0.9f,
                aoBase = 0.56f, aoTop = 0.94f, windMax = 0.14f
            )

            val topX = bx + cos(az) * 0.28f
            val topZ = bz + sin(az) * 0.28f

            if (lod == 0 && st <= 1) {
                val fa = az + 0.6f
                emitBentCard(
                    mb,
                    topX + cos(fa) * 0.52f, stemH - 0.52f, topZ + sin(fa) * 0.52f,
                    nx = cos(fa), ny = -0.1f, nz = sin(fa),
                    width = 0.68f, height = 1.15f,
                    u0 = 0.52f, v0 = 0.52f, u1 = 0.96f, v1 = 0.98f,
                    mat = fruitMat, ao = 0.88f, wind = 0.18f
                )
            }

            if (lod == 0) {
                for (b in 0 until bladesPerStem) {
                    val ba = (b.toFloat() / bladesPerStem) * (PI * 2.0).toFloat() + rng.range(-0.22f, 0.22f)
                    val dx = cos(ba); val dz = sin(ba)
                    val rx = -dz; val rz = dx
                    val bLen = crownR * rng.range(0.75f, 1.08f)
                    val rise = rng.range(0.55f, 1.25f)
                    val droop = rng.range(0.95f, 1.55f)
                    val halfW = rng.range(0.32f, 0.46f)
                    for (seg in 0 until segsPerBlade) {
                        val t0 = seg.toFloat() / segsPerBlade
                        val t1 = (seg + 1f) / segsPerBlade
                        val p0x = topX + dx * (t0 * bLen)
                        val p0z = topZ + dz * (t0 * bLen)
                        val p0y = stemH + rise * t0 - droop * t0 * t0
                        val p1x = topX + dx * (t1 * bLen)
                        val p1z = topZ + dz * (t1 * bLen)
                        val p1y = stemH + rise * t1 - droop * t1 * t1
                        val w0 = halfW * (0.35f + 0.65f * sin(t0 * PI).toFloat())
                        val w1 = halfW * (0.35f + 0.65f * sin(t1 * PI).toFloat())
                        mb.addQuad(
                            p0x - rx * w0, p0y, p0z - rz * w0, 0f, 1f - t0, 0.72f + t0 * 0.24f, 0.20f + t0 * 0.50f,
                            p0x + rx * w0, p0y, p0z + rz * w0, 1f, 1f - t0, 0.72f + t0 * 0.24f, 0.20f + t0 * 0.50f,
                            p1x + rx * w1, p1y, p1z + rz * w1, 1f, 1f - t1, 0.76f + t1 * 0.24f, 0.20f + t1 * 0.50f,
                            p1x - rx * w1, p1y, p1z - rz * w1, 0f, 1f - t1, 0.76f + t1 * 0.24f, 0.20f + t1 * 0.50f,
                            dx * 0.25f, 0.90f, dz * 0.25f, bladeMat
                        )
                        if (outLeafCards != null) outLeafCards[0]++
                    }
                }
            } else {
                // LOD1 & LOD2: genuine 3D V-folded arched banana blades radiating naturally (ZERO ellipsoid blobs!)
                val blades = if (lod == 1) 9 else 10
                for (b in 0 until blades) {
                    val ba = az + (b.toFloat() / blades) * (PI * 2.0).toFloat() + rng.range(-0.14f, 0.14f)
                    val dx = cos(ba); val dz = sin(ba)
                    val rx = -dz; val rz = dx
                    val bLen = crownR * rng.range(0.84f, 1.08f)
                    val rise = rng.range(0.65f, 1.15f)
                    val droop = rng.range(0.95f, 1.45f)
                    val maxW = if (lod == 1) 0.44f else 0.52f
                    for (seg in 0 until 2) {
                        val t0 = seg * 0.5f; val t1 = (seg + 1) * 0.5f
                        val p0x = topX + dx * (t0 * bLen); val p0z = topZ + dz * (t0 * bLen)
                        val p0y = stemH + rise * t0 - droop * t0 * t0
                        val p1x = topX + dx * (t1 * bLen); val p1z = topZ + dz * (t1 * bLen)
                        val p1y = stemH + rise * t1 - droop * t1 * t1
                        val w0 = maxW * (0.42f + 0.58f * sin(t0 * PI).toFloat())
                        val w1 = maxW * (0.42f + 0.58f * sin(t1 * PI).toFloat())
                        mb.addQuad(
                            p0x, p0y, p0z, 0.5f, 1f - t0, 0.62f + t0 * 0.25f, 0.30f,
                            p0x - rx * w0, p0y - 0.18f, p0z - rz * w0, 0f, 1f - t0, 0.62f + t0 * 0.25f, 0.30f,
                            p1x - rx * w1, p1y - 0.18f, p1z - rz * w1, 0f, 1f - t1, 0.80f + t1 * 0.18f, 0.52f,
                            p1x, p1y, p1z, 0.5f, 1f - t1, 0.80f + t1 * 0.18f, 0.52f,
                            -rx * 0.32f, 0.88f, -rz * 0.32f, bladeMat
                        )
                        mb.addQuad(
                            p0x, p0y, p0z, 0.5f, 1f - t0, 0.62f + t0 * 0.25f, 0.30f,
                            p1x, p1y, p1z, 0.5f, 1f - t1, 0.80f + t1 * 0.18f, 0.52f,
                            p1x + rx * w1, p1y - 0.18f, p1z + rz * w1, 1f, 1f - t1, 0.80f + t1 * 0.18f, 0.52f,
                            p0x + rx * w0, p0y - 0.18f, p0z + rz * w0, 1f, 1f - t0, 0.62f + t0 * 0.25f, 0.30f,
                            rx * 0.32f, 0.88f, rz * 0.32f, bladeMat
                        )
                    }
                }
            }
        }
    }

    // -------------------------------------------------------------------------
    // 4. BROADLEAF / TIMBER / FIG / RAIN TREE / FLOWERING TREES (360-860 leaf cards at LOD0!)
    // -------------------------------------------------------------------------
    private fun buildBroadleafOrTimberTree(
        mb: SceneryMeshBuilder,
        spec: KeralaTreeSpeciesSpec,
        lod: Int,
        height: Float,
        crownR: Float,
        trunkR: Float,
        barkMat: Float,
        mossBarkMat: Float,
        leafMat: Float,
        flowerMat: Float,
        fruitMat: Float,
        rng: SeededRng,
        outLeafCards: IntArray?
    ) {
        val trunkFrac = when (spec.archetype) {
            TreeArchetype.TALL_TIMBER -> 0.55f
            TreeArchetype.COLOSSAL_FIG -> 0.27f
            TreeArchetype.COLOSSAL_UMBRELLA -> 0.30f
            TreeArchetype.GNARLED_SPRAWL -> 0.28f
            TreeArchetype.TIERED_CONICAL -> 0.34f
            TreeArchetype.FLOWERING_UMBRELLA -> 0.34f
            else -> 0.37f
        }
        val trunkH = height * trunkFrac
        val trunkSides = when (lod) { 0 -> 9; 1 -> 5; else -> 4 }
        val bendScale = when (spec.archetype) {
            TreeArchetype.GNARLED_SPRAWL -> 2.35f
            TreeArchetype.COLOSSAL_FIG, TreeArchetype.COLOSSAL_UMBRELLA -> 1.30f
            TreeArchetype.TALL_TIMBER -> 0.72f
            else -> 1.15f
        }
        // Part 3C: Organic non-straight S-curve trunk spine on EVERY tree (zero straight cylinder poles!)
        val leanAng = rng.range(0f, (PI * 2.0).toFloat())
        val leanMag = rng.range(0.24f, 0.58f) * bendScale
        val leanX = cos(leanAng) * leanMag
        val leanZ = sin(leanAng) * leanMag
        val sBowX = -sin(leanAng) * rng.range(0.14f, 0.34f) * bendScale * (if (rng.nextFloat() < 0.5f) -1f else 1f)
        val sBowZ = cos(leanAng) * rng.range(0.14f, 0.34f) * bendScale * (if (rng.nextFloat() < 0.5f) -1f else 1f)

        // Damp monsoon mossy root collar with prominent organic root flare sunk 24 cm into ground
        if (lod == 0 && spec.hasMossyBase && !spec.hasRubberTapCup) {
            val lowH = trunkH * 0.38f
            mb.addCurvedTube(
                floatArrayOf(0f, leanX * 0.08f + sBowX * 0.45f, leanX * 0.24f + sBowX * 0.75f),
                floatArrayOf(-0.24f, lowH * 0.48f, lowH),
                floatArrayOf(0f, leanZ * 0.08f + sBowZ * 0.45f, leanZ * 0.24f + sBowZ * 0.75f),
                floatArrayOf(trunkR * 1.98f, trunkR * 1.30f, trunkR * 1.02f),
                sides = trunkSides, packedMat = mossBarkMat,
                uTile = 2.4f, vTilePerMeter = 1.38f, aoBase = 0.40f, aoTop = 0.78f, windMax = 0.02f, capTop = false
            )
            mb.addCurvedTube(
                floatArrayOf(
                    leanX * 0.22f + sBowX * 0.72f,
                    leanX * 0.54f + sBowX * 0.32f,
                    leanX * 0.82f - sBowX * 0.28f,
                    leanX
                ),
                floatArrayOf(lowH - 0.10f, trunkH * 0.58f, trunkH * 0.82f, trunkH),
                floatArrayOf(
                    leanZ * 0.22f + sBowZ * 0.72f,
                    leanZ * 0.54f + sBowZ * 0.32f,
                    leanZ * 0.82f - sBowZ * 0.28f,
                    leanZ
                ),
                floatArrayOf(trunkR * 1.04f, trunkR * 0.86f, trunkR * 0.72f, trunkR * 0.56f),
                sides = trunkSides, packedMat = barkMat,
                uTile = 2.4f, vTilePerMeter = 1.34f, aoBase = 0.70f, aoTop = 0.92f, windMax = 0.05f, capTop = true
            )
        } else {
            mb.addCurvedTube(
                floatArrayOf(0f, leanX * 0.22f + sBowX * 0.65f, leanX * 0.60f - sBowX * 0.25f, leanX),
                floatArrayOf(-0.24f, trunkH * 0.34f, trunkH * 0.70f, trunkH),
                floatArrayOf(0f, leanZ * 0.22f + sBowZ * 0.65f, leanZ * 0.60f - sBowZ * 0.25f, leanZ),
                floatArrayOf(trunkR * 1.92f, trunkR * 1.14f, trunkR * 0.84f, trunkR * 0.58f),
                sides = trunkSides, packedMat = barkMat,
                uTile = 2.4f, vTilePerMeter = 1.34f, aoBase = 0.44f, aoTop = 0.92f, windMax = 0.05f, capTop = true
            )
        }

        // Flanged root buttresses & exposed surface roots at LOD0
        val isLargeButtress = spec.archetype == TreeArchetype.COLOSSAL_FIG ||
            spec.archetype == TreeArchetype.COLOSSAL_UMBRELLA ||
            spec.id == "mahogany" || spec.id == "teak" || spec.id == "tamarind" || spec.id == "gulmohar"
        if (lod == 0) {
            val buttresses = if (isLargeButtress) 5 else 3
            val bMat = if (spec.hasMossyBase) mossBarkMat else barkMat
            for (b in 0 until buttresses) {
                val a = (b.toFloat() / buttresses) * (PI * 2.0).toFloat() + rng.range(-0.28f, 0.28f)
                val outR = trunkR * if (isLargeButtress) rng.range(1.85f, 2.55f) else rng.range(1.50f, 2.05f)
                val upH = trunkH * if (isLargeButtress) rng.range(0.42f, 0.68f) else rng.range(0.18f, 0.32f)
                mb.addCurvedTube(
                    floatArrayOf(cos(a) * outR, cos(a) * outR * 0.54f, leanX * 0.22f),
                    floatArrayOf(-0.12f, upH * 0.35f, upH),
                    floatArrayOf(sin(a) * outR, sin(a) * outR * 0.54f, leanZ * 0.22f),
                    floatArrayOf(trunkR * 0.38f, trunkR * 0.28f, trunkR * 0.14f),
                    sides = 4, packedMat = bMat, uTile = 1.8f, vTilePerMeter = 1.35f,
                    aoBase = 0.42f, aoTop = 0.78f, windMax = 0.01f
                )
            }
        }

        // Draping Kerala creeper/pothos vines climbing select mossy trunks (LOD0 only)
        if (lod == 0 && spec.hasMossyBase && !spec.hasRubberTapCup && rng.nextFloat() < 0.42f) {
            val vineMat = SceneryMatFlags.packMat(TreeAtlasLayers.LAYER_CREEPER_VINE, SceneryMatFlags.ALPHA_CUTOUT)
            val vineAngle = rng.range(0f, (PI * 2.0).toFloat())
            val vineSegs = 3
            for (vs in 0 until vineSegs) {
                val t = 0.22f + vs * 0.26f
                val a = vineAngle + vs * 0.68f
                val vr = trunkR * (1.16f - 0.34f * t) + 0.09f
                val vx = leanX * t + cos(a) * vr
                val vz = leanZ * t + sin(a) * vr
                val vy = trunkH * t
                emitBentCard(
                    mb, vx, vy, vz,
                    nx = cos(a), ny = 0.15f, nz = sin(a),
                    width = (trunkR * 1.45f).coerceIn(0.48f, 1.05f),
                    height = (trunkH * 0.34f).coerceIn(0.85f, 1.85f),
                    u0 = 0f, v0 = 0f, u1 = 1f, v1 = 1f,
                    mat = vineMat, ao = 0.72f + t * 0.20f, wind = 0.14f
                )
            }
        }

        // Rubber diagonal tapping cut & 3D black coconut-shell latex collection cup + white latex pool
        if (spec.hasRubberTapCup && lod == 0) {
            val cupAngle = rng.range(0f, (PI * 2.0).toFloat())
            val cupR = trunkR * 1.18f
            val cupX = cos(cupAngle) * cupR
            val cupZ = sin(cupAngle) * cupR
            val cupY = 1.24f
            val cupDarkMat = SceneryMatFlags.packMat(TreeAtlasLayers.LAYER_BARK_ROUGH_DARK, SceneryMatFlags.OPAQUE_MATTE)
            val latexWhiteMat = SceneryMatFlags.packMat(TreeAtlasLayers.LAYER_BARK_RUBBER_TAPPED, SceneryMatFlags.GLOSSY_METAL)
            mb.addTexturedBox(
                cupX - 0.11f, cupY - 0.12f, cupZ - 0.11f,
                cupX + 0.11f, cupY + 0.07f, cupZ + 0.11f,
                matFront = cupDarkMat, aoBottom = 0.24f, aoTop = 0.38f
            )
            mb.addQuad(
                cupX - 0.08f, cupY + 0.072f, cupZ - 0.08f, 0.84f, 0.66f, 1.0f, 0f,
                cupX + 0.08f, cupY + 0.072f, cupZ - 0.08f, 0.92f, 0.66f, 1.0f, 0f,
                cupX + 0.08f, cupY + 0.072f, cupZ + 0.08f, 0.92f, 0.74f, 1.0f, 0f,
                cupX - 0.08f, cupY + 0.072f, cupZ + 0.08f, 0.84f, 0.74f, 1.0f, 0f,
                0f, 1f, 0f, latexWhiteMat
            )
        }

        // Jackfruit cauliflory knobby fruits hanging directly off main trunk & lower limbs (LOD0)
        if (spec.hasCaulifloryTrunkFruit && lod == 0) {
            val fruits = 9
            for (fi in 0 until fruits) {
                val a = (fi.toFloat() / fruits) * (PI * 2.0).toFloat() + rng.range(-0.28f, 0.28f)
                val fy = rng.range(trunkH * 0.38f, trunkH * 0.98f)
                val tFrac = (fy / trunkH).coerceIn(0f, 1f)
                val dist = trunkR * (1.28f - 0.25f * tFrac)
                val fx = leanX * tFrac + cos(a) * dist
                val fz = leanZ * tFrac + sin(a) * dist
                emitBentCard(
                    mb, fx, fy, fz,
                    nx = cos(a), ny = 0f, nz = sin(a),
                    width = 0.44f, height = 0.64f,
                    u0 = 0.04f, v0 = 0.04f, u1 = 0.46f, v1 = 0.46f,
                    mat = fruitMat, ao = 0.82f, wind = 0.03f
                )
                emitBentCard(
                    mb, fx, fy, fz,
                    nx = -sin(a), ny = 0f, nz = cos(a),
                    width = 0.44f, height = 0.64f,
                    u0 = 0.04f, v0 = 0.04f, u1 = 0.46f, v1 = 0.46f,
                    mat = fruitMat, ao = 0.82f, wind = 0.03f
                )
            }
        }

        // Primary & Secondary Branch Hierarchy
        val primaryCount = when (spec.archetype) {
            TreeArchetype.COLOSSAL_FIG, TreeArchetype.COLOSSAL_UMBRELLA -> when (lod) { 0 -> 8; 1 -> 5; else -> 3 }
            TreeArchetype.TIERED_CONICAL -> when (lod) { 0 -> 9; 1 -> 5; else -> 3 }
            TreeArchetype.FLOWERING_UMBRELLA -> when (lod) { 0 -> 6; 1 -> 4; else -> 3 }
            else -> when (lod) { 0 -> 6; 1 -> 4; else -> 3 }
        }
        val branchSides = when (lod) { 0 -> 5; else -> 4 }

        val anchorX = ArrayList<Float>(64)
        val anchorY = ArrayList<Float>(64)
        val anchorZ = ArrayList<Float>(64)
        val anchorR = ArrayList<Float>(64)

        anchorX.add(leanX); anchorY.add(height * 0.84f); anchorZ.add(leanZ); anchorR.add(crownR * 0.46f)

        for (b in 0 until primaryCount) {
            val az = (b.toFloat() / primaryCount) * (PI * 2.0).toFloat() + rng.range(-0.24f, 0.24f)
            val isTiered = spec.archetype == TreeArchetype.TIERED_CONICAL
            val tierFrac = if (isTiered) (b.toFloat() / primaryCount) else rng.range(0.12f, 0.35f)
            val startY = if (isTiered) trunkH + tierFrac * (height - trunkH) * 0.72f else trunkH * rng.range(0.86f, 1.0f)
            val reach = crownR * when (spec.archetype) {
                TreeArchetype.COLOSSAL_FIG, TreeArchetype.COLOSSAL_UMBRELLA -> rng.range(0.76f, 1.02f)
                TreeArchetype.TIERED_CONICAL -> (1.0f - tierFrac * 0.56f) * rng.range(0.72f, 0.96f)
                TreeArchetype.FLOWERING_UMBRELLA -> rng.range(0.76f, 1.00f)
                else -> rng.range(0.62f, 0.90f)
            }
            val endY = when (spec.archetype) {
                TreeArchetype.COLOSSAL_UMBRELLA -> height * rng.range(0.74f, 0.88f)
                TreeArchetype.COLOSSAL_FIG -> height * rng.range(0.66f, 0.85f)
                TreeArchetype.TIERED_CONICAL -> startY + rng.range(0.8f, 2.3f)
                TreeArchetype.FLOWERING_UMBRELLA -> height * rng.range(0.76f, 0.92f)
                else -> height * rng.range(0.68f, 0.92f)
            }
            val midX = leanX + cos(az) * reach * 0.52f
            val midZ = leanZ + sin(az) * reach * 0.52f
            val midY = startY + (endY - startY) * 0.60f
            val endX = leanX + cos(az) * reach
            val endZ = leanZ + sin(az) * reach

            if (lod == 0) {
                mb.addCurvedTube(
                    floatArrayOf(leanX, midX, endX),
                    floatArrayOf(startY, midY, endY),
                    floatArrayOf(leanZ, midZ, endZ),
                    floatArrayOf(trunkR * 0.44f, trunkR * 0.24f, trunkR * 0.08f),
                    sides = branchSides, packedMat = barkMat,
                    uTile = 2.0f, vTilePerMeter = 1.32f, aoBase = 0.60f, aoTop = 0.90f, windMax = 0.14f
                )
                for (sub in -1..1 step 2) {
                    val subAz = az + sub * rng.range(0.40f, 0.78f)
                    val subLen = reach * rng.range(0.36f, 0.56f)
                    val sx2 = midX + cos(subAz) * subLen
                    val sz2 = midZ + sin(subAz) * subLen
                    val sy2 = midY + rng.range(0.35f, 1.85f)
                    mb.addCurvedTube(
                        floatArrayOf(midX, (midX + sx2) * 0.5f, sx2),
                        floatArrayOf(midY, (midY + sy2) * 0.5f + 0.22f, sy2),
                        floatArrayOf(midZ, (midZ + sz2) * 0.5f, sz2),
                        floatArrayOf(trunkR * 0.19f, trunkR * 0.10f, trunkR * 0.04f),
                        sides = 4, packedMat = barkMat,
                        uTile = 1.8f, vTilePerMeter = 1.40f, aoBase = 0.68f, aoTop = 0.92f, windMax = 0.20f
                    )
                    // Lush full foliage coverage on every secondary branch tip (zero bare dead twigs!)
                    anchorX.add(sx2); anchorY.add(sy2); anchorZ.add(sz2); anchorR.add(crownR * 0.31f)
                }
            } else if (lod == 1) {
                mb.addCurvedTube(
                    floatArrayOf(leanX, midX, endX),
                    floatArrayOf(startY, midY, endY),
                    floatArrayOf(leanZ, midZ, endZ),
                    floatArrayOf(trunkR * 0.44f, trunkR * 0.23f, trunkR * 0.08f),
                    sides = branchSides, packedMat = barkMat,
                    uTile = 2.0f, vTilePerMeter = 1.32f, aoBase = 0.60f, aoTop = 0.90f, windMax = 0.14f
                )
            } else {
                mb.addCurvedTube(
                    floatArrayOf(leanX, midX),
                    floatArrayOf(startY, midY),
                    floatArrayOf(leanZ, midZ),
                    floatArrayOf(trunkR * 0.42f, trunkR * 0.15f),
                    sides = 4, packedMat = barkMat,
                    uTile = 1.8f, vTilePerMeter = 1.2f, aoBase = 0.60f, aoTop = 0.88f, windMax = 0.10f
                )
            }

            // Distinct sub-crown anchors around branch tips
            anchorX.add(midX); anchorY.add(midY + 0.42f); anchorZ.add(midZ); anchorR.add(crownR * 0.32f)
            anchorX.add(endX); anchorY.add(endY); anchorZ.add(endZ); anchorR.add(crownR * 0.36f)

            // Banyan aerial prop roots descending to the ground
            if (spec.hasAerialRoots && lod <= 1 && (lod == 0 || b < 3)) {
                val rootsPerBranch = if (lod == 0) 2 else 1
                for (ar in 0 until rootsPerBranch) {
                    val frac = if (ar == 0) 0.48f else 0.76f
                    val rx = leanX + cos(az) * reach * frac + rng.range(-0.35f, 0.35f)
                    val rz = leanZ + sin(az) * reach * frac + rng.range(-0.35f, 0.35f)
                    val ryTop = startY + (endY - startY) * frac
                    val rThick = rng.range(0.08f, 0.17f)
                    mb.addCurvedTube(
                        floatArrayOf(rx, rx + rng.range(-0.18f, 0.18f), rx + rng.range(-0.22f, 0.22f)),
                        floatArrayOf(ryTop, ryTop * 0.50f, -0.10f),
                        floatArrayOf(rz, rz + rng.range(-0.18f, 0.18f), rz + rng.range(-0.22f, 0.22f)),
                        floatArrayOf(rThick * 0.78f, rThick, rThick * 1.48f),
                        sides = if (lod == 0) 4 else 3, packedMat = mossBarkMat,
                        uTile = 1.6f, vTilePerMeter = 1.35f, aoBase = 0.54f, aoTop = 0.84f, windMax = 0.04f
                    )
                }
            }
        }

        val crownCenterY = trunkH + (height - trunkH) * 0.48f
        val isUmbrella = spec.archetype == TreeArchetype.COLOSSAL_UMBRELLA || spec.archetype == TreeArchetype.FLOWERING_UMBRELLA
        val isTiered = spec.archetype == TreeArchetype.TIERED_CONICAL
        val nAnchors = anchorX.size
        // Keep overhanging highway shade crowns safely clear above bus height (>= 4.35 m)
        val minCanopyBottomY = max(trunkH * 0.68f, if (height >= 12.0f) 4.35f else trunkH * 0.68f)

        if (lod == 0) {
            val targetCards = spec.lod0LeafCards
            val baseCardSize = (crownR * 0.29f).coerceIn(1.20f, 2.40f)

            for (ci in 0 until targetCards) {
                val ai = ci % nAnchors
                val ax = anchorX[ai]
                val ay = anchorY[ai]
                val az = anchorZ[ai]
                val ar = anchorR[ai]

                val phi = ci * 2.3999632f + rng.range(-0.38f, 0.38f)
                val lobeMod = 0.70f + 0.42f * sin(phi * 2.5f + ai * 1.41f)
                val uElev = rng.range(if (isUmbrella || isTiered) -0.18f else -0.46f, 0.94f)
                val cosEl = sqrt((1f - uElev * uElev).coerceAtLeast(0.05f))
                val shellR = ar * lobeMod * (0.20f + 0.82f * sqrt(rng.nextFloat()))

                val px = ax + cos(phi) * cosEl * shellR
                val pz = az + sin(phi) * cosEl * shellR
                val vertFlatten = when {
                    isUmbrella -> 0.40f
                    isTiered -> 0.45f
                    else -> 0.70f
                }
                val py = (ay + uElev * shellR * vertFlatten + rng.range(-0.24f, 0.40f))
                    .coerceIn(minCanopyBottomY, height * 1.08f)

                // Sphere-blended outward crown normal + organic per-bough tilt (photorealistic 3D volume from all angles)
                var nx = (px - leanX) * 0.62f + (px - ax) * 0.52f + rng.range(-0.26f, 0.26f)
                var ny = (py - crownCenterY) * 1.08f + 0.36f + rng.range(-0.18f, 0.22f)
                var nz = (pz - leanZ) * 0.62f + (pz - az) * 0.52f + rng.range(-0.26f, 0.26f)
                val nLen = sqrt(nx * nx + ny * ny + nz * nz).coerceAtLeast(0.01f)
                nx /= nLen; ny /= nLen; nz /= nLen

                val useFlower = spec.flowerLayer >= 0 && rng.nextFloat() < spec.flowerWeight
                val cardMat = if (useFlower) flowerMat else leafMat
                val cW = baseCardSize * rng.range(0.68f, 1.24f)
                val cH = cW * (if (useFlower && spec.id == "golden_shower") 1.44f else rng.range(0.80f, 1.16f))

                // Natural sunlit interior-to-tip canopy AO (0.50..1.00) gives rich 3D foliage depth without black shadows
                val heightNorm = ((py - trunkH * 0.55f) / (height * 0.56f)).coerceIn(0f, 1f)
                val radialNorm = (sqrt((px - leanX) * (px - leanX) + (pz - leanZ) * (pz - leanZ)) / crownR.coerceAtLeast(1f)).coerceIn(0f, 1f)
                val ao = (0.50f + 0.26f * heightNorm + 0.24f * radialNorm).coerceIn(0.50f, 1.0f)
                val wind = (0.18f + 0.42f * heightNorm + 0.34f * radialNorm).coerceIn(0.14f, 0.96f)

                if ((ci and 3) == 0) {
                    emitTrimmedHexCard(
                        mb, px, py, pz,
                        nx = nx, ny = ny, nz = nz,
                        width = cW, height = cH,
                        mat = cardMat, ao = ao, wind = wind
                    )
                } else {
                    emitBentCard(
                        mb, px, py, pz,
                        nx = nx, ny = ny, nz = nz,
                        width = cW, height = cH,
                        u0 = 0f, v0 = 0f, u1 = 1f, v1 = 1f,
                        mat = cardMat, ao = ao, wind = wind
                    )
                }
                if (outLeafCards != null) outLeafCards[0]++
            }

            // Lush overlapping upper-crown cap (34 trimmed 6-vertex hex cards) eliminates bald tops
            emitUpperCrownCap(
                mb = mb,
                spec = spec,
                lod = lod,
                height = height,
                crownR = crownR,
                leanX = leanX,
                leanZ = leanZ,
                leafMat = leafMat,
                flowerMat = flowerMat,
                rng = rng,
                outLeafCards = outLeafCards
            )
        } else {
            // LOD1 (40-145 m) & LOD2 (145-300 m): AAA 3D-cupped organic botanical bough-cluster cards
            // (ZERO smooth clay-egg ellipsoids! Matches LOD0 leaf silhouettes seamlessly from 40 m to 300 m!)
            val boughCards = if (lod == 1) 76 else 70
            val cardSizeBase = if (lod == 1) {
                (crownR * 0.58f).coerceIn(2.20f, 4.40f)
            } else {
                (crownR * 0.64f).coerceIn(2.45f, 5.15f)
            }
            val vertFlatten = when {
                isUmbrella -> 0.42f
                isTiered -> 0.48f
                else -> 0.72f
            }

            for (ci in 0 until boughCards) {
                val ai = ci % nAnchors
                val ax = anchorX[ai]
                val ay = anchorY[ai]
                val az = anchorZ[ai]
                val ar = anchorR[ai] * (if (lod == 1) 1.08f else 1.15f)

                val phi = ci * 2.3999632f + rng.range(-0.34f, 0.34f)
                val lobeMod = 0.74f + 0.38f * sin(phi * 2.5f + ai * 1.41f)
                val uElev = rng.range(if (isUmbrella || isTiered) -0.14f else -0.40f, 0.96f)
                val cosEl = sqrt((1f - uElev * uElev).coerceAtLeast(0.05f))
                val shellR = ar * lobeMod * (0.22f + 0.80f * sqrt(rng.nextFloat()))

                val px = ax + cos(phi) * cosEl * shellR
                val pz = az + sin(phi) * cosEl * shellR
                val py = (ay + uElev * shellR * vertFlatten + rng.range(-0.22f, 0.45f))
                    .coerceIn(minCanopyBottomY, height * 1.06f)

                // Sphere-blended crown normal + tilted bough plane orientation for lush volumetric depth from every angle
                var nx = (px - leanX) * 0.68f + (px - ax) * 0.48f + rng.range(-0.32f, 0.32f)
                var ny = (py - crownCenterY) * 1.04f + 0.38f + rng.range(-0.22f, 0.24f)
                var nz = (pz - leanZ) * 0.68f + (pz - az) * 0.48f + rng.range(-0.32f, 0.32f)
                val nLen = sqrt(nx * nx + ny * ny + nz * nz).coerceAtLeast(0.01f)
                nx /= nLen; ny /= nLen; nz /= nLen

                val useFlower = spec.flowerLayer >= 0 && rng.nextFloat() < spec.flowerWeight
                val cardMat = if (useFlower) flowerMat else leafMat
                val cW = cardSizeBase * rng.range(0.76f, 1.24f)
                val cH = cW * (if (useFlower && spec.id == "golden_shower") 1.38f else rng.range(0.84f, 1.14f))

                val heightNorm = ((py - trunkH * 0.55f) / (height * 0.56f)).coerceIn(0f, 1f)
                val radialNorm = (sqrt((px - leanX) * (px - leanX) + (pz - leanZ) * (pz - leanZ)) / crownR.coerceAtLeast(1f)).coerceIn(0f, 1f)
                val ao = (0.52f + 0.25f * heightNorm + 0.23f * radialNorm).coerceIn(0.52f, 1.0f)
                val wind = (0.16f + 0.38f * heightNorm + 0.32f * radialNorm).coerceIn(0.14f, 0.88f)

                emitBentCard(
                    mb, px, py, pz,
                    nx = nx, ny = ny, nz = nz,
                    width = cW, height = cH,
                    u0 = 0f, v0 = 0f, u1 = 1f, v1 = 1f,
                    mat = cardMat, ao = ao, wind = wind
                )
            }
        }

        // Hanging seed pods & crown fruits (LOD0)
        if (lod == 0 && (spec.hasHangingPods || (spec.fruitLayer >= 0 && !spec.hasCaulifloryTrunkFruit))) {
            val extraCount = 12
            for (ei in 0 until extraCount) {
                val ai = (ei * 3) % nAnchors
                val px = anchorX[ai] + rng.range(-1.4f, 1.4f)
                val py = (anchorY[ai] - rng.range(0.55f, 1.25f)).coerceAtLeast(minCanopyBottomY)
                val pz = anchorZ[ai] + rng.range(-1.4f, 1.4f)
                val a = rng.range(0f, (PI * 2.0).toFloat())
                if (spec.hasHangingPods) {
                    mb.addCurvedTube(
                        floatArrayOf(px, px + cos(a) * 0.04f),
                        floatArrayOf(py + 0.55f, py - 0.12f),
                        floatArrayOf(pz, pz + sin(a) * 0.04f),
                        floatArrayOf(0.030f, 0.022f),
                        sides = 3, packedMat = barkMat, uTile = 1f, vTilePerMeter = 1f,
                        aoBase = 0.62f, aoTop = 0.80f, windMax = 0.45f, capTop = false
                    )
                } else {
                    emitBentCard(
                        mb, px, py, pz,
                        nx = cos(a), ny = -0.1f, nz = sin(a),
                        width = 0.54f, height = 0.58f,
                        u0 = 0.06f, v0 = 0.54f, u1 = 0.46f, v1 = 0.94f,
                        mat = fruitMat, ao = 0.90f, wind = 0.35f
                    )
                }
            }
        }
    }

    private fun addFallenLeafBaseCarpet(
        mb: SceneryMeshBuilder,
        spec: KeralaTreeSpeciesSpec,
        trunkR: Float,
        crownR: Float,
        lod: Int,
        rng: SeededRng
    ) {
        val patches = if (lod == 0) 6 else 2
        val litterMat = if (spec.flowerLayer >= 0 && spec.flowerWeight >= 0.35f) {
            SceneryMatFlags.packMat(spec.flowerLayer, SceneryMatFlags.ALPHA_CUTOUT)
        } else {
            SceneryMatFlags.packMat(TreeAtlasLayers.LAYER_ROCK_LOG_LITTER, SceneryMatFlags.ALPHA_CUTOUT)
        }
        val spreadR = (crownR * 0.58f).coerceIn(1.5f, 4.8f)
        for (i in 0 until patches) {
            val a = (i.toFloat() / patches) * (PI * 2.0).toFloat() + rng.range(-0.35f, 0.35f)
            val dist = trunkR * 1.25f + rng.range(0.25f, spreadR)
            val cx = cos(a) * dist
            val cz = sin(a) * dist
            val hw = rng.range(0.65f, 1.35f)
            val y = 0.035f + (i % 3) * 0.008f
            val ca = cos(a); val sa = sin(a)
            mb.addQuad(
                cx - ca * hw - sa * hw, y, cz - sa * hw + ca * hw, 0f, 0f, 0.62f, 0f,
                cx + ca * hw - sa * hw, y, cz + sa * hw + ca * hw, 1f, 0f, 0.62f, 0f,
                cx + ca * hw + sa * hw, y, cz + sa * hw - ca * hw, 1f, 1f, 0.62f, 0f,
                cx - ca * hw + sa * hw, y, cz - sa * hw - ca * hw, 0f, 1f, 0.62f, 0f,
                0f, 1f, 0f, litterMat
            )
        }
    }

    /**
     * Emits an overlapping dome/umbrella crown cap on top of the canopy so looking up or across
     * tree tops never exposes sparse inner branch gaps.
     */
    private fun emitUpperCrownCap(
        mb: SceneryMeshBuilder,
        spec: KeralaTreeSpeciesSpec,
        lod: Int,
        height: Float,
        crownR: Float,
        leanX: Float,
        leanZ: Float,
        leafMat: Float,
        flowerMat: Float,
        rng: SeededRng,
        outLeafCards: IntArray?
    ) {
        val capCount = when (lod) { 0 -> 34; 1 -> 10; else -> 4 }
        val isUmbrella = spec.archetype == TreeArchetype.COLOSSAL_UMBRELLA || spec.archetype == TreeArchetype.FLOWERING_UMBRELLA
        val capScale = when (lod) {
            0 -> (crownR * 0.42f).coerceIn(1.55f, 3.25f)
            1 -> (crownR * 0.58f).coerceIn(2.25f, 4.30f)
            else -> (crownR * 0.80f).coerceIn(3.20f, 5.50f)
        }
        val capSpread = if (isUmbrella) crownR * 0.74f else crownR * 0.62f
        for (i in 0 until capCount) {
            val ringFrac = sqrt((i + 0.35f) / capCount.toFloat())
            val az = i * 2.3999632f + rng.range(-0.25f, 0.25f)
            val rad = ringFrac * capSpread
            val px = leanX + cos(az) * rad
            val pz = leanZ + sin(az) * rad
            val domeDrop = ringFrac * ringFrac * (if (isUmbrella) 0.10f else 0.18f) * height
            val py = height * rng.range(0.90f, 1.03f) - domeDrop
            val tiltOut = ringFrac * 0.55f
            val nx = cos(az) * tiltOut
            val nz = sin(az) * tiltOut
            val ny = 0.86f - ringFrac * 0.22f
            val useFlower = spec.flowerLayer >= 0 && rng.nextFloat() < (spec.flowerWeight * 0.85f)
            val mat = if (useFlower) flowerMat else leafMat
            val w = capScale * rng.range(0.84f, 1.18f)
            val h = w * rng.range(0.86f, 1.12f)
            emitTrimmedHexCard(
                mb, px, py, pz,
                nx = nx, ny = ny, nz = nz,
                width = w, height = h,
                mat = mat,
                ao = (0.76f + (1f - ringFrac) * 0.22f).coerceIn(0.72f, 1.0f),
                wind = 0.58f + ringFrac * 0.28f
            )
            if (outLeafCards != null) outLeafCards[0]++
        }
    }

    /**
     * Trimmed 6-vertex hexagonal leaf card (clips ~34% empty transparent corner pixels vs a square quad)
     * to cut foliage alpha overdraw and fragment fill-rate cleanly.
     */
    private fun emitTrimmedHexCard(
        mb: SceneryMeshBuilder,
        cx: Float,
        cy: Float,
        cz: Float,
        nx: Float,
        ny: Float,
        nz: Float,
        width: Float,
        height: Float,
        mat: Float,
        ao: Float,
        wind: Float
    ) {
        val len = sqrt(nx * nx + ny * ny + nz * nz).coerceAtLeast(1e-4f)
        val nnx = nx / len; val nny = ny / len; val nnz = nz / len
        var rx = -nnz; var ry = 0f; var rz = nnx
        val rLen = sqrt(rx * rx + rz * rz)
        if (rLen < 0.05f) {
            rx = 1f; ry = 0f; rz = 0f
        } else {
            rx /= rLen; rz /= rLen
        }
        val ux = nny * rz - nnz * ry
        val uy = nnz * rx - nnx * rz
        val uz = nnx * ry - nny * rx

        val hw = width * 0.5f
        val hh = height * 0.5f
        // 3D cupped botanical leaf dome (outer wings bow back along -N so foliage never reads as a flat card)
        val cupBack = hw * 0.22f
        val tipBow = hh * 0.08f
        val v0 = mb.addVertex(cx - ux * hh + nnx * tipBow, cy - uy * hh + nny * tipBow, cz - uz * hh + nnz * tipBow, nnx, nny, nnz, 0.50f, 1.00f, mat, ao * 0.88f, wind * 0.82f)
        val v1 = mb.addVertex(cx + rx * hw * 0.88f - ux * hh * 0.48f - nnx * cupBack, cy + ry * hw * 0.88f - uy * hh * 0.48f - nny * cupBack, cz + rz * hw * 0.88f - uz * hh * 0.48f - nnz * cupBack, nnx, nny, nnz, 0.94f, 0.74f, mat, ao * 0.92f, wind * 0.88f)
        val v2 = mb.addVertex(cx + rx * hw * 0.88f + ux * hh * 0.48f - nnx * cupBack, cy + ry * hw * 0.88f + uy * hh * 0.48f - nny * cupBack, cz + rz * hw * 0.88f + uz * hh * 0.48f - nnz * cupBack, nnx, nny, nnz, 0.94f, 0.26f, mat, ao, wind * 0.96f)
        val v3 = mb.addVertex(cx + ux * hh + nnx * tipBow, cy + uy * hh + nny * tipBow, cz + uz * hh + nnz * tipBow, nnx, nny, nnz, 0.50f, 0.00f, mat, ao, wind)
        val v4 = mb.addVertex(cx - rx * hw * 0.88f + ux * hh * 0.48f - nnx * cupBack, cy - ry * hw * 0.88f + uy * hh * 0.48f - nny * cupBack, cz - rz * hw * 0.88f + uz * hh * 0.48f - nnz * cupBack, nnx, nny, nnz, 0.06f, 0.26f, mat, ao, wind * 0.96f)
        val v5 = mb.addVertex(cx - rx * hw * 0.88f - ux * hh * 0.48f - nnx * cupBack, cy - ry * hw * 0.88f - uy * hh * 0.48f - nny * cupBack, cz - rz * hw * 0.88f - uz * hh * 0.48f - nnz * cupBack, nnx, nny, nnz, 0.06f, 0.74f, mat, ao * 0.92f, wind * 0.88f)
        mb.addTriangle(v0, v1, v2)
        mb.addTriangle(v0, v2, v3)
        mb.addTriangle(v0, v3, v4)
        mb.addTriangle(v0, v4, v5)
    }

    private fun buildTreeBillboard(spec: KeralaTreeSpeciesSpec, variant: Int): SceneryMeshLod {
        val mb = SceneryMeshBuilder(12, 6)
        val h = spec.typicalHeightM * (0.90f + variant * 0.06f)
        val w = spec.crownRadiusM * 1.14f
        val impostorLayer = TreeAtlasLayers.impostorLayerFor(spec.archetype)
        val impostorMat = SceneryMatFlags.packMat(impostorLayer, SceneryMatFlags.ALPHA_CUTOUT)
        // 3 crossed angled 3D silhouette planes (0, 60, 120 deg) beyond 300 m — zero single flat slab cards!
        for (p in 0 until 3) {
            val ang = p * (PI.toFloat() / 3.0f)
            val ca = cos(ang)
            val sa = sin(ang)
            val dx = ca * w
            val dz = sa * w
            val nx = -sa
            val nz = ca
            mb.addQuad(
                -dx, -0.22f, -dz, 0f, 1f, 0.78f, 0.04f,
                dx, -0.22f, dz, 1f, 1f, 0.78f, 0.04f,
                dx, h, dz, 1f, 0f, 1.00f, 0.56f,
                -dx, h, -dz, 0f, 0f, 1.00f, 0.56f,
                nx * 0.92f, 0.32f, nz * 0.92f, impostorMat
            )
        }
        return mb.build()
    }

    /**
     * Compact 100% Opaque Shadow Proxy (trunk tube + simplified solid crown volume, ~36–46 tris).
     * Rendered into 2-cascade CSM shadow maps with ZERO alpha-test, ZERO texture fetches, and ZERO leaf cards!
     */
    private fun buildTreeShadowProxy(spec: KeralaTreeSpeciesSpec, variant: Int): SceneryMeshLod {
        val mb = SceneryMeshBuilder(48, 56)
        val opaqueMat = SceneryMatFlags.packMat(spec.barkLayer, SceneryMatFlags.OPAQUE_MATTE)
        val h = spec.typicalHeightM * (0.90f + variant * 0.06f)
        val crownR = spec.crownRadiusM * 0.78f
        val trunkR = (spec.trunkRadiusM * 1.18f).coerceAtLeast(0.18f)
        val trunkTop = h * when (spec.archetype) {
            TreeArchetype.PALM -> 0.84f
            TreeArchetype.TALL_TIMBER -> 0.54f
            else -> 0.42f
        }
        // 5-sided opaque trunk tube
        mb.addCurvedTube(
            floatArrayOf(0f, 0f),
            floatArrayOf(-0.22f, trunkTop),
            floatArrayOf(0f, 0f),
            floatArrayOf(trunkR * 1.35f, trunkR * 0.65f),
            sides = 5, packedMat = opaqueMat, uTile = 1f, vTilePerMeter = 0.5f,
            aoBase = 0.8f, aoTop = 1.0f, windMax = 0f, capTop = true
        )
        // Compact 3×6 opaque crown ellipsoid casting soft realistic canopy shade
        val crownCy = if (spec.archetype == TreeArchetype.PALM) h * 0.88f else trunkTop + (h - trunkTop) * 0.48f
        val crownRy = if (spec.archetype == TreeArchetype.PALM) crownR * 0.34f else (h - trunkTop) * 0.46f
        mb.addEllipsoid(
            cx = 0f, cy = crownCy, cz = 0f,
            rx = crownR, ry = crownRy.coerceAtLeast(0.9f), rz = crownR,
            packedMat = opaqueMat, stacks = 3, slices = 6, aoBase = 0.85f
        )
        return mb.build()
    }

    private fun emitBentCard(
        mb: SceneryMeshBuilder,
        cx: Float,
        cy: Float,
        cz: Float,
        nx: Float,
        ny: Float,
        nz: Float,
        width: Float,
        height: Float,
        u0: Float,
        v0: Float,
        u1: Float,
        v1: Float,
        mat: Float,
        ao: Float,
        wind: Float
    ) {
        val len = sqrt(nx * nx + ny * ny + nz * nz).coerceAtLeast(1e-4f)
        val nnx = nx / len; val nny = ny / len; val nnz = nz / len
        var rx = -nnz; var ry = 0f; var rz = nnx
        val rLen = sqrt(rx * rx + rz * rz)
        if (rLen < 0.05f) {
            rx = 1f; ry = 0f; rz = 0f
        } else {
            rx /= rLen; rz /= rLen
        }
        val ux = nny * rz - nnz * ry
        val uy = nnz * rx - nnx * rz
        val uz = nnx * ry - nny * rx

        val hw = width * 0.5f
        val hh = height * 0.5f
        // Subtle 3D saddle warp breaks planar flatness when looking up or sideways through foliage clusters
        val warp = hw * 0.16f
        mb.addQuad(
            cx - rx * hw - ux * hh + nnx * warp, cy - ry * hw - uy * hh + nny * warp, cz - rz * hw - uz * hh + nnz * warp, u0, v1, ao * 0.90f, wind * 0.85f,
            cx + rx * hw - ux * hh - nnx * warp, cy + ry * hw - uy * hh - nny * warp, cz + rz * hw - uz * hh - nnz * warp, u1, v1, ao * 0.90f, wind * 0.85f,
            cx + rx * hw + ux * hh + nnx * warp, cy + ry * hw + uy * hh + nny * warp, cz + rz * hw + uz * hh + nnz * warp, u1, v0, ao, wind,
            cx - rx * hw + ux * hh - nnx * warp, cy - ry * hw + uy * hh - nny * warp, cz - rz * hw + uz * hh - nnz * warp, u0, v0, ao, wind,
            nnx, nny, nnz, mat
        )
    }

    // =========================================================================
    // COMPLETE KERALA ROADSIDE GROUND COVER & HORIZON BACKDROP ASSETS
    // =========================================================================

    private fun buildBananaClumpAsset(): SceneryModelAsset {
        fun build(lod: Int): SceneryMeshLod {
            val mb = SceneryMeshBuilder(if (lod == 0) 260 else 72, if (lod == 0) 180 else 48)
            val stemMat = SceneryMatFlags.packMat(TreeAtlasLayers.LAYER_BARK_BAMBOO_CULM, SceneryMatFlags.ROUGH_RELIEF)
            val bladeMat = SceneryMatFlags.packMat(TreeAtlasLayers.LAYER_BANANA_LEAF, SceneryMatFlags.ALPHA_CUTOUT)
            val fruitMat = SceneryMatFlags.packMat(TreeAtlasLayers.LAYER_FRUIT_CLUSTERS, SceneryMatFlags.ALPHA_CUTOUT)
            val rng = SeededRng(9001L + lod)
            val stems = if (lod == 0) 3 else 2
            for (s in 0 until stems) {
                val a = s * 2.1f + rng.range(-0.3f, 0.3f)
                val bx = if (s == 0) 0f else cos(a) * 0.52f
                val bz = if (s == 0) 0f else sin(a) * 0.52f
                val sh = rng.range(2.2f, 3.2f)
                mb.addCurvedTube(
                    floatArrayOf(bx, bx + cos(a) * 0.12f, bx + cos(a) * 0.22f),
                    floatArrayOf(-0.18f, sh * 0.55f, sh),
                    floatArrayOf(bz, bz + sin(a) * 0.12f, bz + sin(a) * 0.22f),
                    floatArrayOf(0.18f, 0.14f, 0.11f),
                    sides = if (lod == 0) 6 else 4, packedMat = stemMat,
                    uTile = 1f, vTilePerMeter = 0.8f, aoBase = 0.58f, aoTop = 0.92f, windMax = 0.12f
                )
                val topX = bx + cos(a) * 0.22f
                val topZ = bz + sin(a) * 0.22f
                if (lod == 0 && s == 0) {
                    emitBentCard(
                        mb, topX + 0.38f, sh - 0.45f, topZ + 0.18f,
                        nx = 0.9f, ny = -0.1f, nz = 0.4f,
                        width = 0.52f, height = 0.92f,
                        u0 = 0.52f, v0 = 0.52f, u1 = 0.96f, v1 = 0.98f,
                        mat = fruitMat, ao = 0.86f, wind = 0.14f
                    )
                }
                val blades = if (lod == 0) 7 else 4
                for (b in 0 until blades) {
                    val ba = (b.toFloat() / blades) * (PI * 2.0).toFloat() + rng.range(-0.2f, 0.2f)
                    val dx = cos(ba); val dz = sin(ba)
                    val rx = -dz; val rz = dx
                    val len = rng.range(1.55f, 2.25f)
                    val segs = if (lod == 0) 3 else 2
                    for (seg in 0 until segs) {
                        val t0 = seg.toFloat() / segs
                        val t1 = (seg + 1f) / segs
                        val p0x = topX + dx * (t0 * len); val p0z = topZ + dz * (t0 * len)
                        val p0y = sh + 0.72f * t0 - 1.10f * t0 * t0
                        val p1x = topX + dx * (t1 * len); val p1z = topZ + dz * (t1 * len)
                        val p1y = sh + 0.72f * t1 - 1.10f * t1 * t1
                        val w0 = 0.38f * (0.4f + 0.6f * sin(t0 * PI).toFloat())
                        val w1 = 0.38f * (0.4f + 0.6f * sin(t1 * PI).toFloat())
                        mb.addQuad(
                            p0x - rx * w0, p0y, p0z - rz * w0, 0f, 1f - t0, 0.76f, 0.2f + t0 * 0.48f,
                            p0x + rx * w0, p0y, p0z + rz * w0, 1f, 1f - t0, 0.76f, 0.2f + t0 * 0.48f,
                            p1x + rx * w1, p1y, p1z + rz * w1, 1f, 1f - t1, 0.90f, 0.2f + t1 * 0.48f,
                            p1x - rx * w1, p1y, p1z - rz * w1, 0f, 1f - t1, 0.90f, 0.2f + t1 * 0.48f,
                            0f, 0.92f, 0f, bladeMat
                        )
                    }
                }
            }
            return mb.build()
        }
        val l0 = build(0); val l1 = build(1)
        return SceneryModelAsset(
            id = MODEL_BANANA_CLUMP, atlasGroup = SceneryAtlasGroup.TREES_AND_FLORA,
            halfX = 2.6f, halfZ = 2.6f, heightY = 4.2f,
            lod0 = l0, lod1 = l1, lod2 = l1, billboard = l1,
            lod0MaxDist = 35f, lod1MaxDist = 80f, lod2MaxDist = 80f, maxDrawDist = 80f
        )
    }

    private fun buildFernClusterAsset(): SceneryModelAsset {
        fun build(lod: Int): SceneryMeshLod {
            val mb = SceneryMeshBuilder(96, 64)
            val mat = SceneryMatFlags.packMat(TreeAtlasLayers.LAYER_FERN_SHRUB_GRASS, SceneryMatFlags.ALPHA_CUTOUT)
            val cards = if (lod == 0) 8 else 4
            for (i in 0 until cards) {
                val a = (i.toFloat() / cards) * (PI * 2.0).toFloat()
                val dx = cos(a); val dz = sin(a)
                val rx = -dz; val rz = dx
                val len = 0.95f + (i % 3) * 0.22f
                val w = 0.56f
                mb.addQuad(
                    -rx * w * 0.3f, -0.06f, -rz * w * 0.3f, 0f, 1f, 0.58f, 0.04f,
                    rx * w * 0.3f, -0.06f, rz * w * 0.3f, 1f, 1f, 0.58f, 0.04f,
                    dx * len + rx * w, 0.56f + (i % 2) * 0.24f, dz * len + rz * w, 1f, 0f, 0.94f, 0.52f,
                    dx * len - rx * w, 0.56f + (i % 2) * 0.24f, dz * len - rz * w, 0f, 0f, 0.94f, 0.52f,
                    dx * 0.2f, 0.92f, dz * 0.2f, mat
                )
            }
            return mb.build()
        }
        val l0 = build(0); val l1 = build(1)
        return SceneryModelAsset(
            id = MODEL_FERN_CLUSTER, atlasGroup = SceneryAtlasGroup.TREES_AND_FLORA,
            halfX = 1.4f, halfZ = 1.4f, heightY = 1.1f,
            lod0 = l0, lod1 = l1, lod2 = l1, billboard = l1,
            lod0MaxDist = 20f, lod1MaxDist = 40f, lod2MaxDist = 40f, maxDrawDist = 40f
        )
    }

    private fun buildRoadsideShrubAsset(): SceneryModelAsset {
        fun build(lod: Int): SceneryMeshLod {
            val mb = SceneryMeshBuilder(160, 110)
            val mat = SceneryMatFlags.packMat(TreeAtlasLayers.LAYER_FERN_SHRUB_GRASS, SceneryMatFlags.ALPHA_CUTOUT)
            val rng = SeededRng(7331L + lod)
            val cards = if (lod == 0) 11 else 5
            for (i in 0 until cards) {
                val a = (i.toFloat() / cards) * (PI * 2.0).toFloat() + rng.range(-0.2f, 0.2f)
                val r = rng.range(0.28f, 1.05f)
                val w = rng.range(0.95f, 1.48f)
                val h = rng.range(0.95f, 1.65f)
                emitBentCard(
                    mb, cos(a) * r, h * 0.42f, sin(a) * r,
                    nx = cos(a), ny = 0.34f, nz = sin(a),
                    width = w, height = h,
                    u0 = 0f, v0 = 0f, u1 = 1f, v1 = 1f,
                    mat = mat, ao = 0.66f + (i % 3) * 0.12f, wind = 0.44f
                )
            }
            return mb.build()
        }
        val l0 = build(0); val l1 = build(1)
        return SceneryModelAsset(
            id = MODEL_ROADSIDE_SHRUB, atlasGroup = SceneryAtlasGroup.TREES_AND_FLORA,
            halfX = 1.9f, halfZ = 1.9f, heightY = 1.8f,
            lod0 = l0, lod1 = l1, lod2 = l1, billboard = l1,
            lod0MaxDist = 35f, lod1MaxDist = 80f, lod2MaxDist = 80f, maxDrawDist = 80f
        )
    }

    private fun buildTallGrassAsset(): SceneryModelAsset {
        fun build(lod: Int): SceneryMeshLod {
            val mb = SceneryMeshBuilder(64, 48)
            val mat = SceneryMatFlags.packMat(TreeAtlasLayers.LAYER_FERN_SHRUB_GRASS, SceneryMatFlags.ALPHA_CUTOUT)
            val blades = if (lod == 0) 7 else 3
            for (i in 0 until blades) {
                val a = (i.toFloat() / blades) * (PI * 2.0).toFloat() + (i % 2) * 0.24f
                val dx = cos(a)
                val dz = sin(a)
                val tx = -dz
                val tz = dx
                val halfBase = 0.42f + (i % 3) * 0.10f
                val halfTop = halfBase * 1.32f
                val h = 0.42f + (i % 3) * 0.16f + (if (lod == 0 && i == 0) 0.14f else 0f)
                val leanOut = 0.28f + (i % 2) * 0.14f
                val cx0 = dx * 0.16f
                val cz0 = dz * 0.16f
                val cx1 = dx * (0.16f + leanOut)
                val cz1 = dz * (0.16f + leanOut)
                mb.addQuad(
                    cx0 - tx * halfBase, -0.06f, cz0 - tz * halfBase, 0f, 1f, 0.34f, 0.02f,
                    cx0 + tx * halfBase, -0.06f, cz0 + tz * halfBase, 1f, 1f, 0.34f, 0.02f,
                    cx1 + tx * halfTop, h, cz1 + tz * halfTop, 1f, 0.12f, 0.96f, 0.68f,
                    cx1 - tx * halfTop, h, cz1 - tz * halfTop, 0f, 0.12f, 0.96f, 0.68f,
                    dx * 0.65f, 0.76f, dz * 0.65f, mat
                )
            }
            return mb.build()
        }
        val l0 = build(0); val l1 = build(1)
        return SceneryModelAsset(
            id = MODEL_TALL_GRASS, atlasGroup = SceneryAtlasGroup.TREES_AND_FLORA,
            halfX = 1.45f, halfZ = 1.45f, heightY = 0.95f,
            lod0 = l0, lod1 = l1, lod2 = l1, billboard = l1,
            lod0MaxDist = 20f, lod1MaxDist = 40f, lod2MaxDist = 40f, maxDrawDist = 40f
        )
    }

    private fun buildCreeperVineAsset(): SceneryModelAsset {
        fun build(lod: Int): SceneryMeshLod {
            val mb = SceneryMeshBuilder(if (lod == 0) 140 else 48, if (lod == 0) 96 else 32)
            val vineMat = SceneryMatFlags.packMat(TreeAtlasLayers.LAYER_CREEPER_VINE, SceneryMatFlags.ALPHA_CUTOUT)
            val stemMat = SceneryMatFlags.packMat(TreeAtlasLayers.LAYER_BARK_MOSSY, SceneryMatFlags.ROUGH_RELIEF)
            val rng = SeededRng(8421L + lod)

            val stems = if (lod == 0) 3 else 1
            for (s in 0 until stems) {
                val a = s * 2.09f
                val sx = floatArrayOf(cos(a) * 0.1f, cos(a + 0.5f) * 0.75f, cos(a + 1.1f) * 1.35f)
                val sy = floatArrayOf(-0.08f, 0.55f + s * 0.35f, 0.18f + s * 0.55f)
                val sz = floatArrayOf(sin(a) * 0.1f, sin(a + 0.5f) * 0.75f, sin(a + 1.1f) * 1.35f)
                mb.addCurvedTube(
                    sx, sy, sz, floatArrayOf(0.055f, 0.042f, 0.028f),
                    sides = 4, packedMat = stemMat, uTile = 1f, vTilePerMeter = 1f,
                    aoBase = 0.55f, aoTop = 0.85f, windMax = 0.12f, capTop = false
                )
            }

            val cards = if (lod == 0) 10 else 4
            for (c in 0 until cards) {
                val a = (c.toFloat() / cards) * (PI * 2.0).toFloat() + rng.range(-0.22f, 0.22f)
                val r = rng.range(0.20f, 1.15f)
                val h = rng.range(1.15f, 2.35f)
                val w = rng.range(0.85f, 1.45f)
                emitBentCard(
                    mb, cos(a) * r, h * 0.45f, sin(a) * r,
                    nx = cos(a), ny = 0.25f, nz = sin(a),
                    width = w, height = h,
                    u0 = 0f, v0 = 0f, u1 = 1f, v1 = 1f,
                    mat = vineMat, ao = 0.68f + (c % 3) * 0.10f, wind = 0.38f
                )
            }
            return mb.build()
        }
        val l0 = build(0); val l1 = build(1)
        return SceneryModelAsset(
            id = MODEL_CREEPER_VINE, atlasGroup = SceneryAtlasGroup.TREES_AND_FLORA,
            halfX = 1.6f, halfZ = 1.6f, heightY = 2.4f,
            lod0 = l0, lod1 = l1, lod2 = l1, billboard = l1,
            lod0MaxDist = 35f, lod1MaxDist = 80f, lod2MaxDist = 80f, maxDrawDist = 80f
        )
    }

    private fun buildLateriteRockAsset(): SceneryModelAsset {
        fun build(lod: Int): SceneryMeshLod {
            val mb = SceneryMeshBuilder(84, 60)
            val mat = SceneryMatFlags.packMat(TreeAtlasLayers.LAYER_ROCK_LOG_LITTER, SceneryMatFlags.ROUGH_RELIEF)
            val pieces = if (lod == 0) 3 else 2
            for (p in 0 until pieces) {
                val ox = (p - 1) * 0.58f
                val oz = if (p == 1) 0.36f else -0.18f
                val rw = 0.64f - p * 0.11f
                val rh = 0.48f - p * 0.08f
                val rd = 0.54f - p * 0.09f
                mb.addEllipsoid(
                    cx = ox, cy = rh * 0.34f, cz = oz,
                    rx = rw, ry = rh * 0.68f, rz = rd,
                    packedMat = mat,
                    stacks = if (lod == 0) 4 else 2,
                    slices = if (lod == 0) 6 else 4,
                    aoBase = 0.56f
                )
            }
            return mb.build()
        }
        val l0 = build(0); val l1 = build(1)
        return SceneryModelAsset(
            id = MODEL_LATERITE_ROCK, atlasGroup = SceneryAtlasGroup.TREES_AND_FLORA,
            halfX = 1.4f, halfZ = 1.2f, heightY = 0.65f,
            lod0 = l0, lod1 = l1, lod2 = l1, billboard = l1,
            lod0MaxDist = 35f, lod1MaxDist = 80f, lod2MaxDist = 80f, maxDrawDist = 80f
        )
    }

    private fun buildFallenLogAsset(): SceneryModelAsset {
        fun build(lod: Int): SceneryMeshLod {
            val mb = SceneryMeshBuilder(80, 60)
            val logMat = SceneryMatFlags.packMat(TreeAtlasLayers.LAYER_BARK_MOSSY, SceneryMatFlags.ROUGH_RELIEF)
            val fernMat = SceneryMatFlags.packMat(TreeAtlasLayers.LAYER_FERN_SHRUB_GRASS, SceneryMatFlags.ALPHA_CUTOUT)
            mb.addCurvedTube(
                floatArrayOf(-1.75f, -0.60f, 0.60f, 1.75f),
                floatArrayOf(0.24f, 0.28f, 0.24f, 0.20f),
                floatArrayOf(0.08f, -0.06f, 0.05f, -0.10f),
                floatArrayOf(0.30f, 0.27f, 0.24f, 0.20f),
                sides = if (lod == 0) 7 else 5, packedMat = logMat,
                uTile = 1f, vTilePerMeter = 0.6f, aoBase = 0.54f, aoTop = 0.86f, windMax = 0f
            )
            if (lod == 0) {
                for (f in -1..1 step 2) {
                    emitBentCard(
                        mb, f * 0.72f, 0.52f, 0.08f,
                        nx = 0f, ny = 0.45f, nz = 0.9f,
                        width = 0.78f, height = 0.64f,
                        u0 = 0f, v0 = 0f, u1 = 1f, v1 = 1f,
                        mat = fernMat, ao = 0.80f, wind = 0.34f
                    )
                }
            }
            return mb.build()
        }
        val l0 = build(0); val l1 = build(1)
        return SceneryModelAsset(
            id = MODEL_FALLEN_LOG, atlasGroup = SceneryAtlasGroup.TREES_AND_FLORA,
            halfX = 1.9f, halfZ = 0.7f, heightY = 0.75f,
            lod0 = l0, lod1 = l1, lod2 = l1, billboard = l1,
            lod0MaxDist = 35f, lod1MaxDist = 80f, lod2MaxDist = 80f, maxDrawDist = 80f
        )
    }

    private fun buildFallenLeavesAsset(): SceneryModelAsset {
        val mb = SceneryMeshBuilder(32, 24)
        val mat = SceneryMatFlags.packMat(TreeAtlasLayers.LAYER_ROCK_LOG_LITTER, SceneryMatFlags.ALPHA_CUTOUT)
        for (i in 0 until 3) {
            val a = i * 1.05f
            val ca = cos(a); val sa = sin(a)
            val hw = 1.15f + i * 0.28f
            val y = 0.03f + i * 0.008f
            mb.addQuad(
                -ca * hw - sa * hw, y, -sa * hw + ca * hw, 0f, 0f, 0.66f, 0f,
                ca * hw - sa * hw, y, sa * hw + ca * hw, 1f, 0f, 0.66f, 0f,
                ca * hw + sa * hw, y, sa * hw - ca * hw, 1f, 1f, 0.66f, 0f,
                -ca * hw + sa * hw, y, -sa * hw - ca * hw, 0f, 1f, 0.66f, 0f,
                0f, 1f, 0f, mat
            )
        }
        val m = mb.build()
        return SceneryModelAsset(
            id = MODEL_FALLEN_LEAVES, atlasGroup = SceneryAtlasGroup.TREES_AND_FLORA,
            halfX = 1.8f, halfZ = 1.8f, heightY = 0.15f,
            lod0 = m, lod1 = m, lod2 = m, billboard = m,
            lod0MaxDist = 20f, lod1MaxDist = 40f, lod2MaxDist = 40f, maxDrawDist = 40f
        )
    }

    private fun buildPaddyBundAsset(): SceneryModelAsset {
        val mb = SceneryMeshBuilder(48, 36)
        val paddyMat = SceneryMatFlags.packMat(TreeAtlasLayers.LAYER_PADDY_BUND, SceneryMatFlags.ROUGH_RELIEF)
        val grassMat = SceneryMatFlags.packMat(TreeAtlasLayers.LAYER_FERN_SHRUB_GRASS, SceneryMatFlags.ALPHA_CUTOUT)
        mb.addQuad(
            -14f, 0.04f, -14f, 0f, 0f, 0.86f, 0f,
            14f, 0.04f, -14f, 2f, 0f, 0.86f, 0f,
            14f, 0.04f, 14f, 2f, 2f, 0.86f, 0f,
            -14f, 0.04f, 14f, 0f, 2f, 0.86f, 0f,
            0f, 1f, 0f, paddyMat
        )
        mb.addTexturedBox(
            -14f, -0.22f, -0.75f,
            14f, 0.42f, 0.75f,
            matFront = paddyMat, uScaleFront = 4f, vScaleFront = 0.5f, aoBottom = 0.65f, aoTop = 0.92f
        )
        for (i in -2..2) {
            val x = i * 4.8f
            mb.addQuad(
                x - 2.4f, 0.32f, 0f, 0f, 1f, 0.72f, 0.04f,
                x + 2.4f, 0.32f, 0f, 1f, 1f, 0.72f, 0.04f,
                x + 2.4f, 1.38f, 0f, 1f, 0f, 0.96f, 0.52f,
                x - 2.4f, 1.38f, 0f, 0f, 0f, 0.96f, 0.52f,
                0f, 0.45f, 0.9f, grassMat
            )
        }
        val m = mb.build()
        return SceneryModelAsset(
            id = MODEL_PADDY_BUND, atlasGroup = SceneryAtlasGroup.TREES_AND_FLORA,
            halfX = 14f, halfZ = 14f, heightY = 1.4f,
            lod0 = m, lod1 = m, lod2 = m, billboard = m,
            lod0MaxDist = 88f, lod1MaxDist = 180f, lod2MaxDist = 280f, maxDrawDist = 340f
        )
    }

    private fun buildFarTreeWallAsset(variant: Int): SceneryModelAsset {
        // Staggered 3D cluster of 6 individual crossed distant dummy tree silhouettes (12 quads = 48 verts)
        // Eliminates any continuous flat "green screen" wall while preserving depth parallax (spanZ >= 12 m).
        val mb = SceneryMeshBuilder(56, 72)
        val wallMat = SceneryMatFlags.packMat(TreeAtlasLayers.LAYER_FAR_FOREST_WALL, SceneryMatFlags.ALPHA_CUTOUT)
        val halfW = 26f + variant * 5f
        val hBase = 19.5f + variant * 3.5f
        val treeCount = 6
        val stepX = (halfW * 1.72f) / (treeCount - 1).coerceAtLeast(1)

        for (i in 0 until treeCount) {
            val jitterX = ((i * 7 + variant * 3) % 5 - 2) * 1.45f
            val cx = -halfW * 0.86f + i * stepX + jitterX
            val cz = when ((i + variant) % 3) {
                0 -> -4.2f
                1 -> 3.6f
                else -> 11.4f
            }
            val treeW = 11.5f + ((i + variant) % 3) * 2.4f
            val hw = treeW * 0.5f
            val treeH = hBase + ((i * 3 + variant) % 4 - 1) * 2.3f
            // Map each individual distant dummy tree to one of the 4 distinct tree columns in LAYER_FAR_FOREST_WALL
            val colIdx = (i + variant) and 3
            val u0 = colIdx * 0.25f + 0.015f
            val u1 = (colIdx + 1) * 0.25f - 0.015f
            val yawA = ((i * 37 + variant * 53) % 100) * 0.012f - 0.6f
            val yawB = yawA + (PI * 0.46).toFloat()

            for (plane in 0 until 2) {
                val ang = if (plane == 0) yawA else yawB
                val dx = cos(ang) * hw
                val dz = sin(ang) * hw
                val nx = -sin(ang)
                val nz = cos(ang)
                val aoTop = if (plane == 0) 0.98f else 0.92f
                mb.addQuad(
                    cx - dx, -0.4f, cz - dz, u0, 1f, 0.78f, 0.02f,
                    cx + dx, -0.4f, cz + dz, u1, 1f, 0.78f, 0.02f,
                    cx + dx, treeH, cz + dz, u1, 0f, aoTop, 0.18f,
                    cx - dx, treeH, cz - dz, u0, 0f, aoTop, 0.18f,
                    nx, 0.28f, nz, wallMat
                )
            }
        }
        val m = mb.build()
        val id = when (variant) {
            0 -> MODEL_FAR_TREE_WALL_0
            1 -> MODEL_FAR_TREE_WALL_1
            else -> MODEL_FAR_TREE_WALL_2
        }
        return SceneryModelAsset(
            id = id, atlasGroup = SceneryAtlasGroup.TREES_AND_FLORA,
            halfX = halfW, halfZ = 15f, heightY = hBase + 6.5f,
            lod0 = m, lod1 = m, lod2 = m, billboard = m,
            lod0MaxDist = 180f, lod1MaxDist = 260f, lod2MaxDist = 360f, maxDrawDist = 480f
        )
    }
}
