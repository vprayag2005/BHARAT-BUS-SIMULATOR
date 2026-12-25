package com.bharatbussim.game

import android.os.Build
import android.os.Bundle
import android.os.PowerManager
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.viewModels
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Modifier
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.repeatOnLifecycle
import com.bharatbussim.game.scenery.StartupProfiler
import com.bharatbussim.game.ui.BusDashboardHudOverlay
import com.bharatbussim.game.ui.FuelStationRefuelOverlay
import com.bharatbussim.game.ui.LaunchHomeScreen
import com.bharatbussim.game.ui.LaunchLoadingScreen
import com.bharatbussim.game.ui.LaunchSplashScreen
import com.bharatbussim.game.ui.Thrissur3DRoadViewport
import com.bharatbussim.game.ui.theme.BharatBusSimTheme
import com.bharatbussim.game.ui.theme.PremiumFonts
import com.bharatbussim.game.viewmodel.SimUiState
import com.bharatbussim.game.viewmodel.ThrissurSimViewModel
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

class MainActivity : ComponentActivity() {

    private val simViewModel: ThrissurSimViewModel by viewModels()

    override fun onCreate(savedInstanceState: Bundle?) {
        StartupProfiler.markAppStart()
        val actSpan = StartupProfiler.begin("activity_onCreate", StartupProfiler.Category.UI)
        super.onCreate(savedInstanceState)
        com.bharatbussim.game.model.BusTerminalRegistry.setAppContext(applicationContext)
        enableEdgeToEdge()
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.N) {
            val pm = getSystemService(PowerManager::class.java)
            if (pm != null && pm.isSustainedPerformanceModeSupported) {
                try {
                    window.setSustainedPerformanceMode(true)
                } catch (_: Throwable) {
                }
            }
        }
        setContent {
            BharatBusSimTheme {
                var splashComplete by rememberSaveable { mutableStateOf(false) }
                var playRequested by rememberSaveable { mutableStateOf(false) }

                if (!splashComplete) {
                    LaunchSplashScreen()
                    LaunchedEffect(Unit) {
                        withFrameNanos { }
                        delay(3_000)
                        splashComplete = true
                    }
                    return@BharatBusSimTheme
                }

                LaunchedEffect(simViewModel) {
                    PremiumFonts.init(applicationContext)
                    simViewModel.loadRoadsIfNeeded(applicationContext)
                }

                // Part 3C: Keep GL renderer reading full 60 Hz live state, while throttling
                // continuous Compose HUD telemetry to <= 15 Hz (discrete inputs pass immediately!).
                val hudUiState = remember(simViewModel) { mutableStateOf(simViewModel.uiState.value) }
                LaunchedEffect(simViewModel) {
                    var lastEmitNs = 0L
                    var prev = hudUiState.value
                    simViewModel.uiState.collect { next ->
                        val nowNs = System.nanoTime()
                        val discreteChanged =
                            next.isPaused != prev.isPaused ||
                            next.showRouteModal != prev.showRouteModal ||
                            next.cameraMode != prev.cameraMode ||
                            next.gear != prev.gear ||
                            next.isParkBrakeActive != prev.isParkBrakeActive ||
                            next.doorsOpen != prev.doorsOpen ||
                            next.engineRunning != prev.engineRunning ||
                            next.isEngineCranking != prev.isEngineCranking ||
                            next.engineStartPromptVisible != prev.engineStartPromptVisible ||
                            next.hudHidden != prev.hudHidden ||
                            next.showDebugOverlay != prev.showDebugOverlay ||
                            next.refuel != prev.refuel ||
                            (next.throttleInput > 0.05f) != (prev.throttleInput > 0.05f) ||
                            (next.brakeInput > 0.05f) != (prev.brakeInput > 0.05f) ||
                            next.hornActive != prev.hornActive ||
                            next.headlightMode != prev.headlightMode ||
                            next.wiperMode != prev.wiperMode ||
                            next.hazardsOn != prev.hazardsOn ||
                            next.turnLeftOn != prev.turnLeftOn ||
                            next.turnRightOn != prev.turnRightOn ||
                            next.blinkerPhase != prev.blinkerPhase ||
                            next.isWorldReady != prev.isWorldReady ||
                            next.graphicsQuality != prev.graphicsQuality ||
                            next.roads.size != prev.roads.size ||
                            next.activeRoadIndex != prev.activeRoadIndex ||
                            next.minimapZoom != prev.minimapZoom ||
                            next.statusBanner != prev.statusBanner ||
                            next.loadingStageLabel != prev.loadingStageLabel ||
                            next.loadingProgress != prev.loadingProgress ||
                            next.isBuildingFirstTimeCache != prev.isBuildingFirstTimeCache ||
                            next.autoSteerAssist != prev.autoSteerAssist ||
                            next.rearViewActive != prev.rearViewActive
                        if (discreteChanged || (nowNs - lastEmitNs) >= 66_000_000L) {
                            hudUiState.value = next
                            prev = next
                            lastEmitNs = nowNs
                        }
                    }
                }
                val stateProvider: () -> SimUiState = remember(hudUiState) {
                    { hudUiState.value }
                }
                val glStateProvider: () -> SimUiState = remember(simViewModel) {
                    { simViewModel.uiState.value }
                }

                val isWorldReady by remember { derivedStateOf { stateProvider().isWorldReady } }
                val isPlaying = isWorldReady && playRequested

                if (isPlaying) {
                    LaunchedEffect(simViewModel) {
                        lifecycle.repeatOnLifecycle(Lifecycle.State.STARTED) {
                            launch { simViewModel.monitorEngineAudio() }
                            try {
                                simViewModel.monitorReverseAlarm()
                            } finally {
                                simViewModel.stopHorns()
                            }
                        }
                    }
                }

                LaunchedEffect(isPlaying) {
                    if (!isPlaying) return@LaunchedEffect
                    var lastNanos = withFrameNanos { it }
                    while (true) {
                        val now = withFrameNanos { it }
                        val dt = ((now - lastNanos) / 1_000_000_000f).coerceIn(0.001f, 0.06f)
                        lastNanos = now
                        if (dt > 0.036f) {
                            val halfDt = dt * 0.5f
                            simViewModel.stepPhysics(halfDt)
                            simViewModel.stepPhysics(halfDt)
                        } else {
                            simViewModel.stepPhysics(dt)
                        }
                    }
                }

                Box(modifier = Modifier.fillMaxSize()) {
                    Thrissur3DRoadViewport(
                        stateProvider = stateProvider,
                        glStateProvider = glStateProvider,
                        onOrbitDrag = { dYaw, dPitch ->
                            if (isPlaying) simViewModel.orbitCamera(dYaw, dPitch)
                        },
                        onWorldReady = { simViewModel.markWorldGpuReady() },
                        renderContinuously = !isWorldReady || isPlaying
                    )
                    when {
                        !isWorldReady -> LaunchLoadingScreen(stateProvider)
                        !isPlaying -> {
                            DisposableEffect(Unit) {
                                val controller = WindowCompat.getInsetsController(window, window.decorView)
                                val previousBehavior = controller.systemBarsBehavior
                                val systemBars = WindowInsetsCompat.Type.systemBars()
                                controller.systemBarsBehavior =
                                    WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
                                controller.hide(systemBars)
                                onDispose {
                                    controller.systemBarsBehavior = previousBehavior
                                    controller.show(systemBars)
                                }
                            }
                            LaunchHomeScreen(onPlay = { playRequested = true })
                        }
                        else -> {
                            val isRefuelCutscene by remember {
                                derivedStateOf { stateProvider().refuel.isCutsceneActive }
                            }
                            AnimatedVisibility(
                                visible = !isRefuelCutscene,
                                exit = fadeOut(animationSpec = tween(durationMillis = 220))
                            ) {
                                BusDashboardHudOverlay(
                                    stateProvider = stateProvider,
                                    viewModel = simViewModel
                                )
                            }
                            FuelStationRefuelOverlay(
                                stateProvider = stateProvider,
                                viewModel = simViewModel
                            )
                        }
                    }
                }
            }
        }
        StartupProfiler.end(actSpan)
    }
}
