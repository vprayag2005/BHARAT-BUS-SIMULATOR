package com.bharatbussim.game.scenery

import android.content.Context
import com.bharatbussim.game.model.BusTerminalRegistry
import com.bharatbussim.game.model.BusTerminalSpec
import com.bharatbussim.game.model.ThrissurCollisionSystem
import com.bharatbussim.game.model.ThrissurOsmRoad
import com.bharatbussim.game.model.ThrissurRoadRepository
import com.bharatbussim.game.scenery.buildings.KeralaBuildingAtlasBaker
import com.bharatbussim.game.scenery.signs.KeralaScenerySignBaker
import com.bharatbussim.game.scenery.trees.KeralaTreeAtlasBaker
import com.bharatbussim.game.ui.FuelStationWorkerAnimator
import com.bharatbussim.game.ui.HinoRealMeshCache
import com.bharatbussim.game.ui.KuthiranTunnelEnvironmentSystem
import com.bharatbussim.game.ui.PrebuiltStaticWorldData
import com.bharatbussim.game.ui.ShoranurRailwaySystem
import com.bharatbussim.game.ui.ThrissurFuelStationSystem
import com.bharatbussim.game.ui.ThrissurPrebuiltWorldCache
import kotlinx.coroutines.asCoroutineDispatcher
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicReference
import kotlin.math.floor

/**
 * Parallel 2-stage startup pipeline for Bharat Bus Simulator (Thrissur Edition).
 *
 * Stage 1 (critical path to first playable frame):
 * - Runs road network + Hino bus mesh + traffic meshes + ALL ETC2 texture cache loads / prebakes
 *   simultaneously on a dedicated CPU-aware worker pool starting in `MainActivity.onCreate`.
 * - As soon as roads arrive (typically < 40 ms from baked binary), builds/loads static road VBOs,
 *   world scenery (`WorldCpuIndex` with pre-bucketed 100m chunks), and AI traffic lanes in parallel.
 * - Hands off prebaked terrain splat and `WorldCpuIndex` lock-free to `ThrissurGlWorldRenderer` so
 *   the GL thread never stalls on CPU baking or 161-sign Canvas rasterization.
 *
 * Stage 2 (background, after first playable frame renders):
 * - Promotes near-spawn collision grid to full district spatial grid.
 * - Preloads far-zone `.bin` meshes (fuel stations, attendants, Shoranur railway, Kuthiran tunnel)
 *   and voice/audio assets with zero frame drops.
 */
internal object StartupOrchestrator {

    data class StartupProgress(
        val fraction: Float = 0.02f,
        val stageLabel: String = "Preparing Thrissur District...",
        val isBuildingFirstTimeCache: Boolean = false
    )

    data class Stage1Result(
        val roads: List<ThrissurOsmRoad>,
        val terminals: List<BusTerminalSpec>,
        val worldPlacement: KeralaWorldSceneryProvider.WorldPlacement,
        val prebuiltStatic: PrebuiltStaticWorldData
    )

    private val workerId = AtomicInteger(1)
    private val workerCount = (Runtime.getRuntime().availableProcessors() - 1).coerceIn(2, 6)
    private val startupExecutor = Executors.newFixedThreadPool(workerCount) { r ->
        Thread(r, "BBS-Startup-${workerId.getAndIncrement()}").apply {
            isDaemon = true
            priority = Thread.NORM_PRIORITY
        }
    }
    private val startupDispatcher = startupExecutor.asCoroutineDispatcher()

    private val _progress = MutableStateFlow(StartupProgress())
    val progress: StateFlow<StartupProgress> = _progress.asStateFlow()

    private val prebakedTerrainSplatRef =
        AtomicReference<SceneryCompressedTexHelper.PrebakedCompressedTexArray?>(null)
    private val prebuiltWorldIndexRef =
        AtomicReference<KeralaSceneryGlSystem.WorldCpuIndex?>(null)

    private val stage2Started = AtomicBoolean(false)

    @Volatile
    private var lastIsFirstTimeBuild = false

    fun consumePrebakedTerrainSplat(): SceneryCompressedTexHelper.PrebakedCompressedTexArray? =
        prebakedTerrainSplatRef.getAndSet(null)

    fun consumePrebuiltWorldIndex(): KeralaSceneryGlSystem.WorldCpuIndex? =
        prebuiltWorldIndexRef.getAndSet(null)

    fun peekPrebakedTerrainSplat(): SceneryCompressedTexHelper.PrebakedCompressedTexArray? =
        prebakedTerrainSplatRef.get()

    fun updateProgress(fraction: Float, stageLabel: String) {
        val clamped = fraction.coerceIn(0f, 1f)
        _progress.value = StartupProgress(
            fraction = clamped,
            stageLabel = stageLabel,
            isBuildingFirstTimeCache = lastIsFirstTimeBuild
        )
    }

    private fun hasAnyCacheOrAsset(context: Context, fileName: String): Boolean {
        val disk = StartupBinaryCache.cacheFile(context, fileName)
        if (disk != null && disk.isFile && disk.length() > 48L) return true
        return runCatching {
            context.assets.open("baked/$fileName").use { true }
        }.getOrDefault(false)
    }

    suspend fun runStage1Startup(appContext: Context): Stage1Result = coroutineScope {
        stage2Started.set(false)
        BusTerminalRegistry.setAppContext(appContext)
        val firstTimeCache = StartupBinaryCache.isEnabled && (
            !hasAnyCacheOrAsset(appContext, WorldBakeSerializer.FILE_WORLD_SCENERY) ||
                !hasAnyCacheOrAsset(appContext, KeralaTreeAtlasBaker.FILE_TREES_ETC2) ||
                !hasAnyCacheOrAsset(appContext, KeralaBuildingAtlasBaker.FILE_BUILDINGS_ETC2) ||
                !hasAnyCacheOrAsset(appContext, KeralaScenerySignBaker.FILE_SIGNS_ETC2)
            )
        lastIsFirstTimeBuild = firstTimeCache
        updateProgress(
            0.05f,
            if (firstTimeCache) "First-time setup: preparing Thrissur world cache..." else "Loading Thrissur road network..."
        )

        // Track A: Fast shipped/mmap binary loads (always lightweight & parallel)
        val terminalMeshesDeferred = async(startupDispatcher) {
            runCatching {
                StartupProfiler.measure("orchestrator_terminal_meshes", StartupProfiler.Category.IO) {
                    com.bharatbussim.game.scenery.terminals.TerminalMeshLoader.loadAll(appContext)
                }
            }
        }
        val roadsDeferred = async(startupDispatcher) {
            StartupProfiler.measure("orchestrator_roads", StartupProfiler.Category.IO) {
                ThrissurRoadRepository.loadFromAssetsOrBaked(appContext)
            }
        }
        val hinoDeferred = async(startupDispatcher) {
            runCatching {
                StartupProfiler.measure("orchestrator_hino_mesh", StartupProfiler.Category.IO) {
                    HinoRealMeshCache.getOrLoad(appContext)
                }
            }
        }
        val terrainSplatDeferred = async(startupDispatcher) {
            if (StartupBinaryCache.isEnabled) {
                runCatching {
                    StartupProfiler.measure("orchestrator_terrain_splat_etc2", StartupProfiler.Category.IO) {
                        val hash = KeralaEnvironmentGlSystem.terrainSplatInputHash(appContext)
                        SceneryCompressedTexHelper.loadCachedTexArray(
                            context = appContext,
                            fileName = KeralaEnvironmentGlSystem.FILE_TERRAIN_SPLAT_ETC2,
                            expectedInputHash = hash
                        )
                    }.also { if (it != null) prebakedTerrainSplatRef.set(it) }
                }.getOrNull()
            } else {
                null
            }
        }
        // Shipped lightweight ETC2 textures (Bark, Trees Detail, Town Detail) always load via fast mmap
        val barkDeferred = async(startupDispatcher) {
            runCatching {
                StartupProfiler.measure("orchestrator_bark_etc2", StartupProfiler.Category.IO) {
                    KeralaTreeAtlasBaker.prebakeBarkPbrTextureArrays(appContext)
                }
            }.getOrNull()
        }
        val treesDetailDeferred = async(startupDispatcher) {
            if (StartupBinaryCache.isEnabled) {
                runCatching {
                    val hash = KeralaSceneryGlSystem.treesDetailInputHash(appContext)
                    SceneryCompressedTexHelper.loadCachedTexArray(
                        context = appContext,
                        fileName = KeralaSceneryGlSystem.FILE_TREES_DETAIL_ETC2,
                        expectedInputHash = hash
                    )
                }.getOrNull()
            } else null
        }
        val townDetailDeferred = async(startupDispatcher) {
            if (StartupBinaryCache.isEnabled) {
                runCatching {
                    val hash = KeralaSceneryGlSystem.townDetailInputHash(appContext)
                    SceneryCompressedTexHelper.loadCachedTexArray(
                        context = appContext,
                        fileName = KeralaSceneryGlSystem.FILE_TOWN_DETAIL_ETC2,
                        expectedInputHash = hash
                    )
                }.getOrNull()
            } else null
        }

        // On WARM start (caches present), mmap-load all remaining texture atlases in parallel immediately.
        // On FIRST-TIME setup, stage heavy multi-threaded bakers one-by-one AFTER scenery build so peak
        // mobile ART heap stays <= ~220 MB (each baker already saturates 4 cores internally!).
        val warmTreesDeferred = if (!firstTimeCache) {
            async(startupDispatcher) {
                runCatching {
                    StartupProfiler.measure("orchestrator_trees_etc2", StartupProfiler.Category.IO) {
                        KeralaTreeAtlasBaker.prebakeTreeTextureArray(appContext)
                    }
                }.getOrNull()
            }
        } else null
        val warmBuildingsDeferred = if (!firstTimeCache) {
            async(startupDispatcher) {
                runCatching {
                    StartupProfiler.measure("orchestrator_buildings_etc2", StartupProfiler.Category.IO) {
                        KeralaBuildingAtlasBaker.prebakeBuildingTextureArray(appContext)
                    }
                }.getOrNull()
            }
        } else null
        val warmSignsDeferred = if (!firstTimeCache) {
            async(startupDispatcher) {
                runCatching {
                    StartupProfiler.measure("orchestrator_signs_etc2", StartupProfiler.Category.IO) {
                        KeralaScenerySignBaker.prebakeSignTextureArray(appContext)
                    }
                }.getOrNull()
            }
        } else null

        val loadedRoads = roadsDeferred.await()
        val loadedTerminals = BusTerminalRegistry.ensureLoaded(appContext)
        updateProgress(
            0.22f,
            if (firstTimeCache) "First-time setup: building roads & Thrissur scenery..." else "Loading roads & Thrissur scenery..."
        )

        // Lightweight fuel station math (no .bin I/O yet) so road guardrails/scenery stay unobstructed
        ThrissurFuelStationSystem.ensurePlacements(loadedRoads)

        // Load shipped static road VBO alongside scenery
        val staticWorldDeferred = async(startupDispatcher) {
            StartupProfiler.measure("orchestrator_static_world", StartupProfiler.Category.IO) {
                ThrissurPrebuiltWorldCache.buildOrLoadFromCache(appContext, loadedRoads)
            }
        }

        var prebuiltStatic = staticWorldDeferred.await()
        hinoDeferred.await()
        terminalMeshesDeferred.await()
        terrainSplatDeferred.await()

        // During first-time cache generation, the static road mesh (~120 MB in chunks) has just been
        // streamed to `baked_static_world.bbsk` on disk. Release its RAM buffers BEFORE building the
        // 80k+ scenery instances and baking textures so peak mobile ART heap never combines both!
        // `ThrissurGlWorldRenderer.ensureRoadAndLandmarkVbos` will fast-reload it from disk cache on GPU upload.
        if (firstTimeCache && StartupBinaryCache.isEnabled) {
            val cachedStaticFile = StartupBinaryCache.cacheFile(appContext, WorldBakeSerializer.FILE_STATIC_WORLD)
            if (cachedStaticFile != null && cachedStaticFile.isFile && cachedStaticFile.length() > 48L) {
                val keptBarriers = prebuiltStatic.corridorBarriers
                val keptRoadCount = prebuiltStatic.roadCount
                ThrissurPrebuiltWorldCache.releaseCachedBuffersKeepBarriers()
                prebuiltStatic = PrebuiltStaticWorldData(
                    roadCount = keptRoadCount,
                    roadFloatChunks = emptyList(),
                    roadFloatCount = 0,
                    corridorBarriers = keptBarriers,
                    landmarkFloats = FloatArray(0),
                    landmarkFloatCount = 0,
                    signboardFaces = emptyList()
                )
            }
        }

        updateProgress(
            0.34f,
            if (firstTimeCache) "First-time setup: caching 80k+ Thrissur scenery items..." else "Loading 3D scenery chunks..."
        )

        val worldPlacement = async(startupDispatcher) {
            StartupProfiler.measure("orchestrator_world_scenery", StartupProfiler.Category.CPU) {
                KeralaWorldSceneryProvider.loadOrBuildWithCache(appContext, loadedRoads)
            }
        }.await()

        val prebakedBark = barkDeferred.await()
        val prebakedTreesDetail = treesDetailDeferred.await()
        val prebakedTownDetail = townDetailDeferred.await()

        val prebakedBuildings: SceneryCompressedTexHelper.PrebakedCompressedTexArray?
        val prebakedTrees: KeralaTreeAtlasBaker.PrebakedTreeAtlas?
        val prebakedSigns: SceneryCompressedTexHelper.PrebakedCompressedTexArray?

        if (!firstTimeCache) {
            updateProgress(0.74f, "Streaming spawn zone textures...")
            prebakedBuildings = warmBuildingsDeferred?.await()
            prebakedTrees = warmTreesDeferred?.await()
            prebakedSigns = warmSignsDeferred?.await()
        } else {
            // Staged memory-safe first-time baking: each baker saturates 4 cores internally,
            // streams its .bbstex cache straight to disk with 0 MB heap spike, and releases Bitmaps before next stage.
            updateProgress(0.50f, "First-time setup: caching 93 Kerala building textures...")
            prebakedBuildings = async(startupDispatcher) {
                runCatching {
                    StartupProfiler.measure("orchestrator_buildings_etc2", StartupProfiler.Category.CPU) {
                        KeralaBuildingAtlasBaker.prebakeBuildingTextureArray(appContext)
                    }
                }.getOrNull()
            }.await()

            updateProgress(0.66f, "First-time setup: caching 27 Kerala tree species...")
            prebakedTrees = async(startupDispatcher) {
                runCatching {
                    StartupProfiler.measure("orchestrator_trees_etc2", StartupProfiler.Category.CPU) {
                        KeralaTreeAtlasBaker.prebakeTreeTextureArray(appContext)
                    }
                }.getOrNull()
            }.await()

            updateProgress(0.78f, "First-time setup: caching 161 Malayalam & English signs...")
            prebakedSigns = async(startupDispatcher) {
                runCatching {
                    StartupProfiler.measure("orchestrator_signs_etc2", StartupProfiler.Category.CPU) {
                        KeralaScenerySignBaker.prebakeSignTextureArray(appContext)
                    }
                }.getOrNull()
            }.await()
        }

        // Reuse pre-bucketed 100m chunks from baked scenery cache when available; otherwise bucket once.
        val chunkBuckets = worldPlacement.prebucketedChunks ?: bucketInstancesByChunk(worldPlacement.bundle.instances)
        prebuiltWorldIndexRef.set(
            KeralaSceneryGlSystem.WorldCpuIndex(
                allAssets = worldPlacement.bundle.assets,
                chunkInstances = chunkBuckets,
                prebakedTrees = prebakedTrees,
                prebakedBark = prebakedBark,
                prebakedBuildings = prebakedBuildings,
                prebakedSigns = prebakedSigns,
                prebakedTreesDetail = prebakedTreesDetail,
                prebakedTownDetail = prebakedTownDetail
            )
        )

        updateProgress(0.88f, "Uploading 3D Scene to GPU...")

        Stage1Result(
            roads = loadedRoads,
            terminals = loadedTerminals,
            worldPlacement = worldPlacement,
            prebuiltStatic = prebuiltStatic
        )
    }

    /**
     * Stage 2 background loader: runs strictly AFTER the first playable frame has rendered.
     * Promotes the collision spatial grid to the full district and streams secondary far-zone
     * `.bin` models without affecting startup time or frame pacing.
     */
    fun startStage2BackgroundTasks(
        appContext: Context,
        roads: List<ThrissurOsmRoad>,
        onWarmSecondarySystems: () -> Unit = {}
    ) {
        if (!stage2Started.compareAndSet(false, true)) return
        startupExecutor.execute {
            runCatching {
                StartupProfiler.measure("stage2_full_collision_grid", StartupProfiler.Category.CPU) {
                    ThrissurCollisionSystem.buildFullAsyncIfPending()
                }
            }
            runCatching {
                StartupProfiler.measure("stage2_secondary_bins", StartupProfiler.Category.IO) {
                    ThrissurFuelStationSystem.ensureLoaded(appContext, roads)
                    FuelStationWorkerAnimator.ensureLoaded(appContext)
                    ShoranurRailwaySystem.ensureLoaded(appContext)
                    ShoranurRailwaySystem.getStaticTrackInstances()
                    KuthiranTunnelEnvironmentSystem.ensureLoaded(appContext)
                }
            }
            runCatching { onWarmSecondarySystems() }
        }
    }

    /**
     * Synchronous barrier invoked on user teleport so far-zone collision and models are ready immediately.
     */
    fun ensureAllZonesReadyForTeleport(appContext: Context, roads: List<ThrissurOsmRoad>) {
        ThrissurCollisionSystem.ensureFullBuiltNow()
        if (roads.isNotEmpty()) {
            startupExecutor.execute {
                runCatching {
                    ThrissurFuelStationSystem.ensureLoaded(appContext, roads)
                    FuelStationWorkerAnimator.ensureLoaded(appContext)
                    ShoranurRailwaySystem.ensureLoaded(appContext)
                    ShoranurRailwaySystem.getStaticTrackInstances()
                    KuthiranTunnelEnvironmentSystem.ensureLoaded(appContext)
                }
            }
        }
    }

    private fun bucketInstancesByChunk(
        instances: List<SceneryInstance>
    ): HashMap<Long, ArrayList<SceneryInstance>> {
        val map = HashMap<Long, ArrayList<SceneryInstance>>(1400)
        val invChunk = 1.0f / 100.0f
        for (i in 0 until instances.size) {
            val inst = instances[i]
            val cx = floor(inst.cx * invChunk).toInt()
            val cz = floor(inst.cz * invChunk).toInt()
            val key = (cx.toLong() shl 32) or (cz.toLong() and 0xFFFFFFFFL)
            var bucket = map[key]
            if (bucket == null) {
                bucket = ArrayList(32)
                map[key] = bucket
            }
            bucket.add(inst)
        }
        return map
    }
}
