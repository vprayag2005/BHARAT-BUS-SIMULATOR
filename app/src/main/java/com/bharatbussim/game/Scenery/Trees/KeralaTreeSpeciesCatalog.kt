package com.bharatbussim.game.scenery.trees

/**
 * Definitive botanical catalog of Kerala's 25 iconic trees (from Kerala_Top_25_Trees.pdf)
 * PLUS Rain Tree (Samanea saman / Mazhamaram) and Kerala Banana (Musa / Vazha) = 27 species total.
 *
 * Each species defines its exact botanical traits, silhouette archetype, LOD0 leaf card budget
 * (300 to 860 cards per crown), bark & foliage atlas layers, flower/fruit accents, and
 * regional Thrissur District biome weights.
 */
internal enum class TreeArchetype {
    PALM,               // Coconut palm: curved ringed trunk, dead lower fronds, arched pinnate crown, coconuts
    BROAD_DOME,         // Mango, Jackfruit, Tamarind, Jamun, Breadfruit, Neem, Amla
    COLOSSAL_FIG,       // Banyan (aerial prop roots + buttresses), Peepal (flanged buttress + cordate crown)
    COLOSSAL_UMBRELLA,  // Rain Tree (Mazhamaram): massive arching highway umbrella + pink powderpuff blooms
    FLOWERING_UMBRELLA, // Gulmohar, Golden Shower, Ashoka (Saraca asoca)
    TALL_TIMBER,        // Teak, Mahogany, Rubber (tapping cut + cup), Rosewood, Red Sandalwood
    TIERED_CONICAL,     // Alstonia (whorled tiers), Mesua (crimson flush), Champak, Sandalwood
    GNARLED_SPRAWL,     // Cashew, Flame of the Forest
    BAMBOO_CLUMP,       // Multi-culm arching fountain bamboo with nodal rings
    BANANA_CLUMP        // Multi-pseudostem Kerala Vazha clump with torn blades & hanging banana bunch
}

internal enum class KeralaTreeBiome {
    COASTAL_BACKWATER,   // Chavakkad, Chettuva, Guruvayur, Triprayar, NH 66, Nattika, Kottapuram
    FOREST_GHATS,        // Kuthiran, Peechi, Wadakkanchery hills (Rubber + Teak dominant)
    MIDLAND_HOMESTEAD,   // Rural homesteads, Anthikad, Kanjani, Ollur, Kodakara (Mango, Jackfruit, Tamarind)
    TOWN_AVENUE,         // Near Thrissur, Sakthan, Mannuthy, Chalakudy, Shoranur (Gulmohar, Golden Shower)
    HIGHWAY_CORRIDOR,    // NH 544, NH 66, SH 22/SH 69 open highway edges (Mahogany, Rain Tree, Teak)
    TEMPLE_SACRED_GROVE, // Temple compounds & key junctions (Banyan, Peepal, Ashoka, Manjadikkuru)
    RIVER_PADDY          // Bharathappuzha, Kurumali, Chalakudy, Kole wetlands, Canoli canal (Bamboo + Coconut)
}

internal data class KeralaTreeSpeciesSpec(
    val id: String,
    val commonName: String,
    val malayalamName: String,
    val botanicalName: String,
    val archetype: TreeArchetype,
    val typicalHeightM: Float,
    val crownRadiusM: Float,
    val trunkRadiusM: Float,
    val lod0LeafCards: Int,
    val barkLayer: Int,
    val foliageLayer: Int,
    val flowerLayer: Int = -1,
    val fruitLayer: Int = -1,
    val hasAerialRoots: Boolean = false,
    val hasRubberTapCup: Boolean = false,
    val hasCaulifloryTrunkFruit: Boolean = false,
    val hasHangingPods: Boolean = false,
    val hasDeadLowerFronds: Boolean = false,
    val hasMossyBase: Boolean = true,
    val fallenPetalR: Float = 0.44f,
    val fallenPetalG: Float = 0.34f,
    val fallenPetalB: Float = 0.18f,
    val leafTintR: Float = 1.0f,
    val leafTintG: Float = 1.0f,
    val leafTintB: Float = 1.0f,
    val barkTintR: Float = 1.0f,
    val barkTintG: Float = 1.0f,
    val barkTintB: Float = 1.0f,
    val flowerWeight: Float = 0.0f,
    val biomes: Set<KeralaTreeBiome>
) {
    val minHeightM: Float get() = typicalHeightM * 0.88f
    val maxHeightM: Float get() = typicalHeightM * 1.24f
    val trunkRadiusBaseM: Float get() = trunkRadiusM
    val crownWidthRatio: Float get() = (crownRadiusM / typicalHeightM.coerceAtLeast(1f))
    val englishName: String get() = commonName
}

internal object TreeAtlasLayers {
    // Bark & trunk materials (layers 0..6)
    const val LAYER_BARK_ROUGH_DARK = 0     // Mango, Jackfruit, Tamarind, Mahogany, Rain Tree
    const val LAYER_BARK_SMOOTH_PALE = 1    // Rubber, Jamun, Peepal, Amla, Alstonia
    const val LAYER_BARK_COCONUT_RINGED = 2 // Annular horizontal leaf-scar rings
    const val LAYER_BARK_TEAK_FLUTED = 3    // Vertical pale grey-brown timber fissures
    const val LAYER_BARK_BAMBOO_CULM = 4    // Green-gold glossy segmented nodal bamboo culms
    const val LAYER_BARK_RUBBER_TAPPED = 5  // Pale bark with diagonal tapping cut & milky latex drip
    const val LAYER_BARK_MOSSY = 6          // Damp dark monsoon trunk with green moss & lichen patches

    // Foliage alpha-cutout layers (layers 7..27)
    const val LAYER_COCONUT_FROND = 7       // Pinnate feathery palm frond leaflets
    const val LAYER_BROAD_GLOSSY_LEAF = 8   // Mango, Jackfruit, Jamun, Champak, Mahogany, Mesua
    const val LAYER_FEATHERY_PINNATE = 9    // Tamarind, Neem, Amla, Gulmohar, Red Sandalwood
    const val LAYER_HEART_FIG_LEAF = 10     // Banyan, Peepal cordate glossy leaves
    const val LAYER_TEAK_GIANT_LEAF = 11    // Huge rough ovate Teak & lobed Breadfruit leaves
    const val LAYER_BAMBOO_FOLIAGE = 12     // Fine arching lanceolate bamboo sprays
    const val LAYER_GULMOHAR_BLOOMS = 13    // Fiery crimson/scarlet/orange blooms + feathery leaves
    const val LAYER_GOLDEN_SHOWER_BLOOMS = 14 // Hanging bright canary-yellow Kanikkonna racemes
    const val LAYER_FLAME_ORANGE_BLOOMS = 15  // Vermilion-orange Palash & Ashoka flower clusters
    const val LAYER_MESUA_CRIMSON_FLUSH = 16  // Deep green + glowing pinkish-crimson young leaf flush
    const val LAYER_BANANA_LEAF = 17          // Broad glossy split Kerala Vazha banana blades
    const val LAYER_FERN_SHRUB_GRASS = 18     // Understory sword ferns, wild shrubs & elephant grass
    const val LAYER_FRUIT_CLUSTERS = 19       // Jackfruit, coconuts, mangoes, cashew apples, berries, banana bunch
    const val LAYER_ROCK_LOG_LITTER = 20      // Kerala red laterite rocks, mossy fallen logs, leaf/petal litter
    const val LAYER_FAR_FOREST_WALL = 21      // Dense distant layered Kerala palm + tropical canopy horizon card
    const val LAYER_PADDY_BUND = 22           // Lush Kole paddy stalks & earthen varambu bund
    const val LAYER_RAIN_TREE_CANOPY = 23     // Bipinnate deep-green Rain Tree spray + pink-white powderpuff blooms
    const val LAYER_CREEPER_VINE = 24         // Draping Kerala pothos / climbing vine curtain leaves
    const val LAYER_DEAD_COCONUT_FROND = 25   // Dry weathered tawny-brown drooping lower palm fronds

    // 8-View Azimuthal Camera-Facing Cylindrical Impostor Sheets (layers 26..30, 4 cols x 2 rows = 8 views)
    const val LAYER_IMPOSTOR_BROADLEAF = 26   // Mango, Jackfruit, Tamarind, Banyan, Peepal, Cashew, etc.
    const val LAYER_IMPOSTOR_UMBRELLA = 27    // Rain Tree, Gulmohar, Golden Shower, Ashoka spreading canopy
    const val LAYER_IMPOSTOR_PALM = 28        // Coconut Palm curved ringed trunk & feathery crown
    const val LAYER_IMPOSTOR_CONICAL = 29     // Teak, Mahogany, Rubber, Alstonia, Mesua tall tiered timber
    const val LAYER_IMPOSTOR_BAMBOO = 30      // Bamboo arching culms & feathery spray clumps

    const val TOTAL_LAYERS = 31

    fun impostorLayerFor(archetype: TreeArchetype): Int = when (archetype) {
        TreeArchetype.PALM -> LAYER_IMPOSTOR_PALM
        TreeArchetype.BAMBOO_CLUMP -> LAYER_IMPOSTOR_BAMBOO
        TreeArchetype.COLOSSAL_UMBRELLA, TreeArchetype.FLOWERING_UMBRELLA -> LAYER_IMPOSTOR_UMBRELLA
        TreeArchetype.TALL_TIMBER, TreeArchetype.TIERED_CONICAL -> LAYER_IMPOSTOR_CONICAL
        else -> LAYER_IMPOSTOR_BROADLEAF
    }

    // Compatibility aliases for legacy ground clutter helper
    const val LEAF_SHRUB_TALL_GRASS = LAYER_FERN_SHRUB_GRASS
    const val LEAF_FERN_UNDERSTORY = LAYER_FERN_SHRUB_GRASS
    const val TEX_LATERITE_ROCK_MOSS = LAYER_ROCK_LOG_LITTER
    const val TEX_FALLEN_LITTER_FLOWERS = LAYER_ROCK_LOG_LITTER
}

internal object KeralaTreeSpeciesCatalog {

    const val VARIANTS_PER_SPECIES = 4

    /**
     * Exact 25 iconic trees from Kerala_Top_25_Trees.pdf.
     */
    val ALL_25_SPECIES: List<KeralaTreeSpeciesSpec> = listOf(
        // 1. Coconut Palm — Cocos nucifera (Thengu)
        KeralaTreeSpeciesSpec(
            id = "coconut_palm",
            commonName = "Coconut Palm",
            malayalamName = "Thengu",
            botanicalName = "Cocos nucifera",
            archetype = TreeArchetype.PALM,
            typicalHeightM = 25.0f,
            crownRadiusM = 5.0f,
            trunkRadiusM = 0.25f,
            lod0LeafCards = 340,
            barkLayer = TreeAtlasLayers.LAYER_BARK_COCONUT_RINGED,
            foliageLayer = TreeAtlasLayers.LAYER_COCONUT_FROND,
            fruitLayer = TreeAtlasLayers.LAYER_FRUIT_CLUSTERS,
            hasDeadLowerFronds = true,
            fallenPetalR = 0.42f, fallenPetalG = 0.31f, fallenPetalB = 0.16f,
            leafTintR = 0.68f, leafTintG = 0.82f, leafTintB = 0.56f,
            biomes = setOf(
                KeralaTreeBiome.COASTAL_BACKWATER,
                KeralaTreeBiome.MIDLAND_HOMESTEAD,
                KeralaTreeBiome.RIVER_PADDY,
                KeralaTreeBiome.TOWN_AVENUE
            )
        ),
        // 2. Jackfruit — Artocarpus heterophyllus (Plavu)
        KeralaTreeSpeciesSpec(
            id = "jackfruit",
            commonName = "Jackfruit",
            malayalamName = "Plavu",
            botanicalName = "Artocarpus heterophyllus",
            archetype = TreeArchetype.BROAD_DOME,
            typicalHeightM = 14.5f,
            crownRadiusM = 7.2f,
            trunkRadiusM = 0.46f,
            lod0LeafCards = 520,
            barkLayer = TreeAtlasLayers.LAYER_BARK_ROUGH_DARK,
            foliageLayer = TreeAtlasLayers.LAYER_BROAD_GLOSSY_LEAF,
            fruitLayer = TreeAtlasLayers.LAYER_FRUIT_CLUSTERS,
            hasCaulifloryTrunkFruit = true,
            leafTintR = 0.54f, leafTintG = 0.72f, leafTintB = 0.48f,
            barkTintR = 0.82f, barkTintG = 0.76f, barkTintB = 0.68f,
            biomes = setOf(
                KeralaTreeBiome.MIDLAND_HOMESTEAD,
                KeralaTreeBiome.FOREST_GHATS,
                KeralaTreeBiome.COASTAL_BACKWATER
            )
        ),
        // 3. Mango — Mangifera indica (Mavu)
        KeralaTreeSpeciesSpec(
            id = "mango",
            commonName = "Mango",
            malayalamName = "Mavu",
            botanicalName = "Mangifera indica",
            archetype = TreeArchetype.BROAD_DOME,
            typicalHeightM = 16.0f,
            crownRadiusM = 7.8f,
            trunkRadiusM = 0.52f,
            lod0LeafCards = 620,
            barkLayer = TreeAtlasLayers.LAYER_BARK_ROUGH_DARK,
            foliageLayer = TreeAtlasLayers.LAYER_BROAD_GLOSSY_LEAF,
            flowerLayer = TreeAtlasLayers.LAYER_GOLDEN_SHOWER_BLOOMS,
            fruitLayer = TreeAtlasLayers.LAYER_FRUIT_CLUSTERS,
            leafTintR = 0.66f, leafTintG = 0.80f, leafTintB = 0.52f,
            flowerWeight = 0.14f,
            biomes = setOf(
                KeralaTreeBiome.MIDLAND_HOMESTEAD,
                KeralaTreeBiome.TOWN_AVENUE,
                KeralaTreeBiome.COASTAL_BACKWATER
            )
        ),
        // 4. Golden Shower — Cassia fistula (Kanikkonna)
        KeralaTreeSpeciesSpec(
            id = "golden_shower",
            commonName = "Golden Shower",
            malayalamName = "Kanikkonna",
            botanicalName = "Cassia fistula",
            archetype = TreeArchetype.FLOWERING_UMBRELLA,
            typicalHeightM = 11.8f,
            crownRadiusM = 4.9f,
            trunkRadiusM = 0.30f,
            lod0LeafCards = 460,
            barkLayer = TreeAtlasLayers.LAYER_BARK_SMOOTH_PALE,
            foliageLayer = TreeAtlasLayers.LAYER_FEATHERY_PINNATE,
            flowerLayer = TreeAtlasLayers.LAYER_GOLDEN_SHOWER_BLOOMS,
            hasHangingPods = true,
            fallenPetalR = 0.95f, fallenPetalG = 0.78f, fallenPetalB = 0.14f,
            leafTintR = 0.84f, leafTintG = 0.90f, leafTintB = 0.72f,
            flowerWeight = 0.62f,
            biomes = setOf(
                KeralaTreeBiome.TOWN_AVENUE,
                KeralaTreeBiome.MIDLAND_HOMESTEAD,
                KeralaTreeBiome.TEMPLE_SACRED_GROVE
            )
        ),
        // 5. Teak — Tectona grandis (Thekku)
        KeralaTreeSpeciesSpec(
            id = "teak",
            commonName = "Teak",
            malayalamName = "Thekku",
            botanicalName = "Tectona grandis",
            archetype = TreeArchetype.TALL_TIMBER,
            typicalHeightM = 22.0f,
            crownRadiusM = 5.4f,
            trunkRadiusM = 0.48f,
            lod0LeafCards = 480,
            barkLayer = TreeAtlasLayers.LAYER_BARK_TEAK_FLUTED,
            foliageLayer = TreeAtlasLayers.LAYER_TEAK_GIANT_LEAF,
            fallenPetalR = 0.48f, fallenPetalG = 0.34f, fallenPetalB = 0.18f,
            leafTintR = 0.76f, leafTintG = 0.78f, leafTintB = 0.48f,
            barkTintR = 0.96f, barkTintG = 0.92f, barkTintB = 0.84f,
            biomes = setOf(
                KeralaTreeBiome.FOREST_GHATS,
                KeralaTreeBiome.HIGHWAY_CORRIDOR,
                KeralaTreeBiome.MIDLAND_HOMESTEAD
            )
        ),
        // 6. Banyan — Ficus benghalensis (Peraal)
        KeralaTreeSpeciesSpec(
            id = "banyan",
            commonName = "Banyan",
            malayalamName = "Peraal",
            botanicalName = "Ficus benghalensis",
            archetype = TreeArchetype.COLOSSAL_FIG,
            typicalHeightM = 20.5f,
            crownRadiusM = 12.2f,
            trunkRadiusM = 1.08f,
            lod0LeafCards = 860,
            barkLayer = TreeAtlasLayers.LAYER_BARK_MOSSY,
            foliageLayer = TreeAtlasLayers.LAYER_HEART_FIG_LEAF,
            fruitLayer = TreeAtlasLayers.LAYER_FRUIT_CLUSTERS,
            hasAerialRoots = true,
            leafTintR = 0.60f, leafTintG = 0.75f, leafTintB = 0.50f,
            barkTintR = 0.88f, barkTintG = 0.85f, barkTintB = 0.79f,
            biomes = setOf(
                KeralaTreeBiome.TEMPLE_SACRED_GROVE,
                KeralaTreeBiome.TOWN_AVENUE,
                KeralaTreeBiome.MIDLAND_HOMESTEAD
            )
        ),
        // 7. Sacred Fig / Peepal — Ficus religiosa (Arayal)
        KeralaTreeSpeciesSpec(
            id = "peepal",
            commonName = "Sacred Fig / Peepal",
            malayalamName = "Arayal",
            botanicalName = "Ficus religiosa",
            archetype = TreeArchetype.COLOSSAL_FIG,
            typicalHeightM = 19.8f,
            crownRadiusM = 10.2f,
            trunkRadiusM = 0.88f,
            lod0LeafCards = 760,
            barkLayer = TreeAtlasLayers.LAYER_BARK_SMOOTH_PALE,
            foliageLayer = TreeAtlasLayers.LAYER_HEART_FIG_LEAF,
            leafTintR = 0.78f, leafTintG = 0.92f, leafTintB = 0.58f,
            barkTintR = 0.96f, barkTintG = 0.94f, barkTintB = 0.89f,
            biomes = setOf(
                KeralaTreeBiome.TEMPLE_SACRED_GROVE,
                KeralaTreeBiome.TOWN_AVENUE,
                KeralaTreeBiome.RIVER_PADDY
            )
        ),
        // 8. Tamarind — Tamarindus indica (Valanpuli)
        KeralaTreeSpeciesSpec(
            id = "tamarind",
            commonName = "Tamarind",
            malayalamName = "Valanpuli",
            botanicalName = "Tamarindus indica",
            archetype = TreeArchetype.BROAD_DOME,
            typicalHeightM = 17.2f,
            crownRadiusM = 8.2f,
            trunkRadiusM = 0.58f,
            lod0LeafCards = 600,
            barkLayer = TreeAtlasLayers.LAYER_BARK_ROUGH_DARK,
            foliageLayer = TreeAtlasLayers.LAYER_FEATHERY_PINNATE,
            hasHangingPods = true,
            leafTintR = 0.64f, leafTintG = 0.82f, leafTintB = 0.66f,
            barkTintR = 0.76f, barkTintG = 0.72f, barkTintB = 0.68f,
            biomes = setOf(
                KeralaTreeBiome.MIDLAND_HOMESTEAD,
                KeralaTreeBiome.HIGHWAY_CORRIDOR,
                KeralaTreeBiome.TOWN_AVENUE
            )
        ),
        // 9. Gulmohar — Delonix regia
        KeralaTreeSpeciesSpec(
            id = "gulmohar",
            commonName = "Gulmohar",
            malayalamName = "Gulmohar",
            botanicalName = "Delonix regia",
            archetype = TreeArchetype.FLOWERING_UMBRELLA,
            typicalHeightM = 14.2f,
            crownRadiusM = 8.4f,
            trunkRadiusM = 0.46f,
            lod0LeafCards = 620,
            barkLayer = TreeAtlasLayers.LAYER_BARK_SMOOTH_PALE,
            foliageLayer = TreeAtlasLayers.LAYER_FEATHERY_PINNATE,
            flowerLayer = TreeAtlasLayers.LAYER_GULMOHAR_BLOOMS,
            hasHangingPods = true,
            fallenPetalR = 0.88f, fallenPetalG = 0.22f, fallenPetalB = 0.12f,
            leafTintR = 0.82f, leafTintG = 0.88f, leafTintB = 0.72f,
            flowerWeight = 0.66f,
            biomes = setOf(
                KeralaTreeBiome.TOWN_AVENUE,
                KeralaTreeBiome.HIGHWAY_CORRIDOR,
                KeralaTreeBiome.MIDLAND_HOMESTEAD
            )
        ),
        // 10. Neem — Azadirachta indica (Aryaveppu)
        KeralaTreeSpeciesSpec(
            id = "neem",
            commonName = "Neem",
            malayalamName = "Aryaveppu",
            botanicalName = "Azadirachta indica",
            archetype = TreeArchetype.BROAD_DOME,
            typicalHeightM = 14.0f,
            crownRadiusM = 5.4f,
            trunkRadiusM = 0.40f,
            lod0LeafCards = 460,
            barkLayer = TreeAtlasLayers.LAYER_BARK_ROUGH_DARK,
            foliageLayer = TreeAtlasLayers.LAYER_FEATHERY_PINNATE,
            leafTintR = 0.58f, leafTintG = 0.80f, leafTintB = 0.66f,
            biomes = setOf(
                KeralaTreeBiome.MIDLAND_HOMESTEAD,
                KeralaTreeBiome.TOWN_AVENUE
            )
        ),
        // 11. Breadfruit — Artocarpus altilis (Kadaplavu)
        KeralaTreeSpeciesSpec(
            id = "breadfruit",
            commonName = "Breadfruit",
            malayalamName = "Kadaplavu",
            botanicalName = "Artocarpus altilis",
            archetype = TreeArchetype.BROAD_DOME,
            typicalHeightM = 14.5f,
            crownRadiusM = 5.6f,
            trunkRadiusM = 0.42f,
            lod0LeafCards = 460,
            barkLayer = TreeAtlasLayers.LAYER_BARK_SMOOTH_PALE,
            foliageLayer = TreeAtlasLayers.LAYER_TEAK_GIANT_LEAF,
            fruitLayer = TreeAtlasLayers.LAYER_FRUIT_CLUSTERS,
            leafTintR = 0.70f, leafTintG = 0.88f, leafTintB = 0.54f,
            biomes = setOf(
                KeralaTreeBiome.COASTAL_BACKWATER,
                KeralaTreeBiome.MIDLAND_HOMESTEAD
            )
        ),
        // 12. Rubber — Hevea brasiliensis
        KeralaTreeSpeciesSpec(
            id = "rubber",
            commonName = "Rubber",
            malayalamName = "Rubber",
            botanicalName = "Hevea brasiliensis",
            archetype = TreeArchetype.TALL_TIMBER,
            typicalHeightM = 18.5f,
            crownRadiusM = 4.6f,
            trunkRadiusM = 0.34f,
            lod0LeafCards = 420,
            barkLayer = TreeAtlasLayers.LAYER_BARK_RUBBER_TAPPED,
            foliageLayer = TreeAtlasLayers.LAYER_BROAD_GLOSSY_LEAF,
            hasRubberTapCup = true,
            fallenPetalR = 0.56f, fallenPetalG = 0.33f, fallenPetalB = 0.16f,
            leafTintR = 0.68f, leafTintG = 0.84f, leafTintB = 0.54f,
            barkTintR = 0.94f, barkTintG = 0.91f, barkTintB = 0.86f,
            biomes = setOf(
                KeralaTreeBiome.FOREST_GHATS,
                KeralaTreeBiome.MIDLAND_HOMESTEAD
            )
        ),
        // 13. Mahogany — Swietenia macrophylla
        KeralaTreeSpeciesSpec(
            id = "mahogany",
            commonName = "Mahogany",
            malayalamName = "Mahogany",
            botanicalName = "Swietenia macrophylla",
            archetype = TreeArchetype.TALL_TIMBER,
            typicalHeightM = 23.0f,
            crownRadiusM = 6.4f,
            trunkRadiusM = 0.54f,
            lod0LeafCards = 560,
            barkLayer = TreeAtlasLayers.LAYER_BARK_ROUGH_DARK,
            foliageLayer = TreeAtlasLayers.LAYER_BROAD_GLOSSY_LEAF,
            leafTintR = 0.56f, leafTintG = 0.72f, leafTintB = 0.50f,
            barkTintR = 0.86f, barkTintG = 0.74f, barkTintB = 0.64f,
            biomes = setOf(
                KeralaTreeBiome.HIGHWAY_CORRIDOR,
                KeralaTreeBiome.TOWN_AVENUE,
                KeralaTreeBiome.FOREST_GHATS
            )
        ),
        // 14. Indian Rosewood — Dalbergia latifolia (Eeti)
        KeralaTreeSpeciesSpec(
            id = "indian_rosewood",
            commonName = "Indian Rosewood",
            malayalamName = "Eeti",
            botanicalName = "Dalbergia latifolia",
            archetype = TreeArchetype.TALL_TIMBER,
            typicalHeightM = 18.5f,
            crownRadiusM = 5.8f,
            trunkRadiusM = 0.46f,
            lod0LeafCards = 500,
            barkLayer = TreeAtlasLayers.LAYER_BARK_MOSSY,
            foliageLayer = TreeAtlasLayers.LAYER_FEATHERY_PINNATE,
            leafTintR = 0.60f, leafTintG = 0.78f, leafTintB = 0.62f,
            biomes = setOf(
                KeralaTreeBiome.FOREST_GHATS,
                KeralaTreeBiome.HIGHWAY_CORRIDOR
            )
        ),
        // 15. Indian Gooseberry / Amla — Phyllanthus emblica (Nelli)
        KeralaTreeSpeciesSpec(
            id = "amla",
            commonName = "Indian Gooseberry",
            malayalamName = "Nelli",
            botanicalName = "Phyllanthus emblica",
            archetype = TreeArchetype.BROAD_DOME,
            typicalHeightM = 11.5f,
            crownRadiusM = 4.4f,
            trunkRadiusM = 0.30f,
            lod0LeafCards = 400,
            barkLayer = TreeAtlasLayers.LAYER_BARK_SMOOTH_PALE,
            foliageLayer = TreeAtlasLayers.LAYER_FEATHERY_PINNATE,
            fruitLayer = TreeAtlasLayers.LAYER_FRUIT_CLUSTERS,
            leafTintR = 0.76f, leafTintG = 0.90f, leafTintB = 0.62f,
            biomes = setOf(
                KeralaTreeBiome.MIDLAND_HOMESTEAD,
                KeralaTreeBiome.FOREST_GHATS
            )
        ),
        // 16. Jamun / Java Plum — Syzygium cumini (Njaval)
        KeralaTreeSpeciesSpec(
            id = "jamun",
            commonName = "Jamun / Java Plum",
            malayalamName = "Njaval",
            botanicalName = "Syzygium cumini",
            archetype = TreeArchetype.BROAD_DOME,
            typicalHeightM = 15.5f,
            crownRadiusM = 5.6f,
            trunkRadiusM = 0.44f,
            lod0LeafCards = 520,
            barkLayer = TreeAtlasLayers.LAYER_BARK_SMOOTH_PALE,
            foliageLayer = TreeAtlasLayers.LAYER_BROAD_GLOSSY_LEAF,
            fruitLayer = TreeAtlasLayers.LAYER_FRUIT_CLUSTERS,
            leafTintR = 0.52f, leafTintG = 0.70f, leafTintB = 0.56f,
            biomes = setOf(
                KeralaTreeBiome.RIVER_PADDY,
                KeralaTreeBiome.MIDLAND_HOMESTEAD,
                KeralaTreeBiome.FOREST_GHATS
            )
        ),
        // 17. Cashew — Anacardium occidentale (Kasumavu)
        KeralaTreeSpeciesSpec(
            id = "cashew",
            commonName = "Cashew",
            malayalamName = "Kasumavu",
            botanicalName = "Anacardium occidentale",
            archetype = TreeArchetype.GNARLED_SPRAWL,
            typicalHeightM = 9.5f,
            crownRadiusM = 5.8f,
            trunkRadiusM = 0.36f,
            lod0LeafCards = 420,
            barkLayer = TreeAtlasLayers.LAYER_BARK_ROUGH_DARK,
            foliageLayer = TreeAtlasLayers.LAYER_BROAD_GLOSSY_LEAF,
            fruitLayer = TreeAtlasLayers.LAYER_FRUIT_CLUSTERS,
            leafTintR = 0.74f, leafTintG = 0.82f, leafTintB = 0.52f,
            biomes = setOf(
                KeralaTreeBiome.COASTAL_BACKWATER,
                KeralaTreeBiome.MIDLAND_HOMESTEAD
            )
        ),
        // 18. Sandalwood — Santalum album (Chandanam)
        KeralaTreeSpeciesSpec(
            id = "sandalwood",
            commonName = "Sandalwood",
            malayalamName = "Chandanam",
            botanicalName = "Santalum album",
            archetype = TreeArchetype.TIERED_CONICAL,
            typicalHeightM = 10.5f,
            crownRadiusM = 3.8f,
            trunkRadiusM = 0.26f,
            lod0LeafCards = 360,
            barkLayer = TreeAtlasLayers.LAYER_BARK_ROUGH_DARK,
            foliageLayer = TreeAtlasLayers.LAYER_BROAD_GLOSSY_LEAF,
            leafTintR = 0.64f, leafTintG = 0.84f, leafTintB = 0.68f,
            biomes = setOf(
                KeralaTreeBiome.FOREST_GHATS,
                KeralaTreeBiome.TEMPLE_SACRED_GROVE
            )
        ),
        // 19. Red Sandalwood / Coral Wood — Adenanthera pavonina (Manjadikkuru, per Kerala_Top_25_Trees.pdf #19)
        KeralaTreeSpeciesSpec(
            id = "red_sandalwood",
            commonName = "Red Sandalwood / Manjadikkuru",
            malayalamName = "Manjadikkuru",
            botanicalName = "Adenanthera pavonina",
            archetype = TreeArchetype.TALL_TIMBER,
            typicalHeightM = 16.5f,
            crownRadiusM = 5.4f,
            trunkRadiusM = 0.42f,
            lod0LeafCards = 480,
            barkLayer = TreeAtlasLayers.LAYER_BARK_ROUGH_DARK,
            foliageLayer = TreeAtlasLayers.LAYER_FEATHERY_PINNATE,
            fruitLayer = TreeAtlasLayers.LAYER_FRUIT_CLUSTERS,
            hasHangingPods = true,
            leafTintR = 0.68f, leafTintG = 0.80f, leafTintB = 0.54f,
            biomes = setOf(
                KeralaTreeBiome.TEMPLE_SACRED_GROVE,
                KeralaTreeBiome.FOREST_GHATS,
                KeralaTreeBiome.MIDLAND_HOMESTEAD
            )
        ),
        // 20. Blackboard Tree / Devil's Tree — Alstonia scholaris (Ezhilam Pala)
        KeralaTreeSpeciesSpec(
            id = "alstonia",
            commonName = "Blackboard Tree / Pala",
            malayalamName = "Ezhilam Pala",
            botanicalName = "Alstonia scholaris",
            archetype = TreeArchetype.TIERED_CONICAL,
            typicalHeightM = 18.5f,
            crownRadiusM = 5.0f,
            trunkRadiusM = 0.42f,
            lod0LeafCards = 500,
            barkLayer = TreeAtlasLayers.LAYER_BARK_SMOOTH_PALE,
            foliageLayer = TreeAtlasLayers.LAYER_BROAD_GLOSSY_LEAF,
            leafTintR = 0.56f, leafTintG = 0.74f, leafTintB = 0.52f,
            biomes = setOf(
                KeralaTreeBiome.TEMPLE_SACRED_GROVE,
                KeralaTreeBiome.MIDLAND_HOMESTEAD,
                KeralaTreeBiome.FOREST_GHATS
            )
        ),
        // 21. Ashoka — Saraca asoca (Asokam, per Kerala_Top_25_Trees.pdf #21)
        KeralaTreeSpeciesSpec(
            id = "ashoka",
            commonName = "Ashoka",
            malayalamName = "Asokam",
            botanicalName = "Saraca asoca",
            archetype = TreeArchetype.FLOWERING_UMBRELLA,
            typicalHeightM = 11.5f,
            crownRadiusM = 4.6f,
            trunkRadiusM = 0.30f,
            lod0LeafCards = 420,
            barkLayer = TreeAtlasLayers.LAYER_BARK_MOSSY,
            foliageLayer = TreeAtlasLayers.LAYER_BROAD_GLOSSY_LEAF,
            flowerLayer = TreeAtlasLayers.LAYER_FLAME_ORANGE_BLOOMS,
            fallenPetalR = 0.92f, fallenPetalG = 0.36f, fallenPetalB = 0.14f,
            leafTintR = 0.55f, leafTintG = 0.72f, leafTintB = 0.50f,
            flowerWeight = 0.38f,
            biomes = setOf(
                KeralaTreeBiome.TEMPLE_SACRED_GROVE,
                KeralaTreeBiome.TOWN_AVENUE,
                KeralaTreeBiome.MIDLAND_HOMESTEAD
            )
        ),
        // 22. Indian Ironwood / Nagakeshar — Mesua ferrea (Naga Maram)
        KeralaTreeSpeciesSpec(
            id = "mesua",
            commonName = "Nagakeshar / Ironwood",
            malayalamName = "Naga Maram",
            botanicalName = "Mesua ferrea",
            archetype = TreeArchetype.TIERED_CONICAL,
            typicalHeightM = 16.0f,
            crownRadiusM = 4.8f,
            trunkRadiusM = 0.38f,
            lod0LeafCards = 480,
            barkLayer = TreeAtlasLayers.LAYER_BARK_MOSSY,
            foliageLayer = TreeAtlasLayers.LAYER_MESUA_CRIMSON_FLUSH,
            leafTintR = 0.84f, leafTintG = 0.82f, leafTintB = 0.76f,
            biomes = setOf(
                KeralaTreeBiome.FOREST_GHATS,
                KeralaTreeBiome.TEMPLE_SACRED_GROVE
            )
        ),
        // 23. Flame of the Forest / Palash — Butea monosperma (Plasu)
        KeralaTreeSpeciesSpec(
            id = "flame_of_forest",
            commonName = "Flame of the Forest",
            malayalamName = "Plasu",
            botanicalName = "Butea monosperma",
            archetype = TreeArchetype.GNARLED_SPRAWL,
            typicalHeightM = 12.2f,
            crownRadiusM = 5.2f,
            trunkRadiusM = 0.38f,
            lod0LeafCards = 440,
            barkLayer = TreeAtlasLayers.LAYER_BARK_ROUGH_DARK,
            foliageLayer = TreeAtlasLayers.LAYER_BROAD_GLOSSY_LEAF,
            flowerLayer = TreeAtlasLayers.LAYER_FLAME_ORANGE_BLOOMS,
            fallenPetalR = 0.96f, fallenPetalG = 0.32f, fallenPetalB = 0.10f,
            leafTintR = 0.84f, leafTintG = 0.80f, leafTintB = 0.72f,
            flowerWeight = 0.62f,
            biomes = setOf(
                KeralaTreeBiome.FOREST_GHATS,
                KeralaTreeBiome.MIDLAND_HOMESTEAD,
                KeralaTreeBiome.TOWN_AVENUE
            )
        ),
        // 24. Champak — Magnolia champaca (Chembakam)
        KeralaTreeSpeciesSpec(
            id = "champak",
            commonName = "Champak",
            malayalamName = "Chembakam",
            botanicalName = "Magnolia champaca",
            archetype = TreeArchetype.TIERED_CONICAL,
            typicalHeightM = 16.5f,
            crownRadiusM = 4.6f,
            trunkRadiusM = 0.36f,
            lod0LeafCards = 460,
            barkLayer = TreeAtlasLayers.LAYER_BARK_SMOOTH_PALE,
            foliageLayer = TreeAtlasLayers.LAYER_BROAD_GLOSSY_LEAF,
            flowerLayer = TreeAtlasLayers.LAYER_GOLDEN_SHOWER_BLOOMS,
            fallenPetalR = 0.96f, fallenPetalG = 0.84f, fallenPetalB = 0.28f,
            leafTintR = 0.68f, leafTintG = 0.82f, leafTintB = 0.56f,
            flowerWeight = 0.22f,
            biomes = setOf(
                KeralaTreeBiome.TEMPLE_SACRED_GROVE,
                KeralaTreeBiome.TOWN_AVENUE,
                KeralaTreeBiome.MIDLAND_HOMESTEAD
            )
        ),
        // 25. Bamboo — Bambusa vulgaris (Mula / Illi)
        KeralaTreeSpeciesSpec(
            id = "bamboo",
            commonName = "Bamboo",
            malayalamName = "Mula / Illi",
            botanicalName = "Bambusa vulgaris",
            archetype = TreeArchetype.BAMBOO_CLUMP,
            typicalHeightM = 14.5f,
            crownRadiusM = 4.5f,
            trunkRadiusM = 0.10f,
            lod0LeafCards = 480,
            barkLayer = TreeAtlasLayers.LAYER_BARK_BAMBOO_CULM,
            foliageLayer = TreeAtlasLayers.LAYER_BAMBOO_FOLIAGE,
            fallenPetalR = 0.54f, fallenPetalG = 0.44f, fallenPetalB = 0.22f,
            leafTintR = 0.74f, leafTintG = 0.90f, leafTintB = 0.52f,
            biomes = setOf(
                KeralaTreeBiome.RIVER_PADDY,
                KeralaTreeBiome.FOREST_GHATS,
                KeralaTreeBiome.MIDLAND_HOMESTEAD
            )
        )
    )

    /**
     * 2 additional iconic Kerala roadside species required alongside the 25 PDF species:
     * #26 Rain Tree (Samanea saman / Mazhamaram) and #27 Kerala Banana (Musa / Vazha).
     */
    val EXTRA_SPECIES: List<KeralaTreeSpeciesSpec> = listOf(
        // 26. Rain Tree — Samanea saman (Mazhamaram)
        KeralaTreeSpeciesSpec(
            id = "rain_tree",
            commonName = "Rain Tree",
            malayalamName = "Mazhamaram",
            botanicalName = "Samanea saman",
            archetype = TreeArchetype.COLOSSAL_UMBRELLA,
            typicalHeightM = 20.2f,
            crownRadiusM = 11.8f,
            trunkRadiusM = 0.82f,
            lod0LeafCards = 820,
            barkLayer = TreeAtlasLayers.LAYER_BARK_MOSSY,
            foliageLayer = TreeAtlasLayers.LAYER_RAIN_TREE_CANOPY,
            fallenPetalR = 0.88f, fallenPetalG = 0.56f, fallenPetalB = 0.68f,
            leafTintR = 0.62f, leafTintG = 0.78f, leafTintB = 0.54f,
            barkTintR = 0.82f, barkTintG = 0.78f, barkTintB = 0.72f,
            biomes = setOf(
                KeralaTreeBiome.HIGHWAY_CORRIDOR,
                KeralaTreeBiome.TOWN_AVENUE,
                KeralaTreeBiome.COASTAL_BACKWATER,
                KeralaTreeBiome.MIDLAND_HOMESTEAD
            )
        ),
        // 27. Kerala Banana — Musa acuminata (Vazha)
        KeralaTreeSpeciesSpec(
            id = "banana_tree",
            commonName = "Kerala Banana",
            malayalamName = "Vazha",
            botanicalName = "Musa acuminata",
            archetype = TreeArchetype.BANANA_CLUMP,
            typicalHeightM = 4.6f,
            crownRadiusM = 2.7f,
            trunkRadiusM = 0.18f,
            lod0LeafCards = 300,
            barkLayer = TreeAtlasLayers.LAYER_BARK_BAMBOO_CULM,
            foliageLayer = TreeAtlasLayers.LAYER_BANANA_LEAF,
            fruitLayer = TreeAtlasLayers.LAYER_FRUIT_CLUSTERS,
            fallenPetalR = 0.44f, fallenPetalG = 0.36f, fallenPetalB = 0.16f,
            leafTintR = 0.74f, leafTintG = 0.92f, leafTintB = 0.54f,
            barkTintR = 0.78f, barkTintG = 0.88f, barkTintB = 0.62f,
            biomes = setOf(
                KeralaTreeBiome.MIDLAND_HOMESTEAD,
                KeralaTreeBiome.RIVER_PADDY,
                KeralaTreeBiome.COASTAL_BACKWATER
            )
        )
    )

    val ALL_27_SPECIES: List<KeralaTreeSpeciesSpec> = ALL_25_SPECIES + EXTRA_SPECIES

    val byId: Map<String, KeralaTreeSpeciesSpec> = ALL_27_SPECIES.associateBy { it.id }

    fun modelId(speciesId: String, variant: Int): String =
        "tree_${speciesId}_v${variant.coerceIn(0, VARIANTS_PER_SPECIES - 1)}"

    fun speciesForBiome(biome: KeralaTreeBiome): List<KeralaTreeSpeciesSpec> =
        ALL_27_SPECIES.filter { biome in it.biomes }

    fun weightForBiome(spec: KeralaTreeSpeciesSpec, biome: KeralaTreeBiome): Float {
        if (biome !in spec.biomes) return 0.05f
        return when (biome) {
            KeralaTreeBiome.COASTAL_BACKWATER -> when (spec.id) {
                "coconut_palm" -> 8.0f
                "cashew", "banana_tree", "breadfruit" -> 2.4f
                else -> 1.0f
            }
            KeralaTreeBiome.FOREST_GHATS -> when (spec.id) {
                "rubber", "teak" -> 6.5f
                "indian_rosewood", "mahogany", "mesua", "bamboo" -> 2.4f
                else -> 1.0f
            }
            KeralaTreeBiome.MIDLAND_HOMESTEAD -> when (spec.id) {
                "mango", "jackfruit", "tamarind" -> 4.5f
                "coconut_palm", "banana_tree", "cashew", "breadfruit", "amla", "jamun", "neem" -> 2.2f
                else -> 1.0f
            }
            KeralaTreeBiome.TOWN_AVENUE -> when (spec.id) {
                "gulmohar", "golden_shower", "rain_tree" -> 5.0f
                "mahogany", "alstonia", "champak", "ashoka" -> 2.0f
                else -> 0.8f
            }
            KeralaTreeBiome.HIGHWAY_CORRIDOR -> when (spec.id) {
                "mahogany", "rain_tree" -> 5.5f
                "teak", "gulmohar", "golden_shower", "tamarind" -> 2.2f
                else -> 1.0f
            }
            KeralaTreeBiome.TEMPLE_SACRED_GROVE -> when (spec.id) {
                "banyan", "peepal" -> 6.0f
                "ashoka", "red_sandalwood", "champak", "mesua", "golden_shower" -> 2.4f
                else -> 0.8f
            }
            KeralaTreeBiome.RIVER_PADDY -> when (spec.id) {
                "bamboo", "coconut_palm" -> 6.5f
                "banana_tree", "jamun", "jackfruit", "rain_tree" -> 2.2f
                else -> 0.8f
            }
        }
    }
}
