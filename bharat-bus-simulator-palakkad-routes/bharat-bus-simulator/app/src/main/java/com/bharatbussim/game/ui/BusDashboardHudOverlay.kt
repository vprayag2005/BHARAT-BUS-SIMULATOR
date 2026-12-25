package com.bharatbussim.game.ui

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.DirectionsBus
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.bharatbussim.game.model.CameraViewMode
import com.bharatbussim.game.model.HeadlightBeamMode
import com.bharatbussim.game.model.TransmissionGear
import com.bharatbussim.game.model.WiperSpeedMode
import com.bharatbussim.game.ui.theme.HudAmber
import com.bharatbussim.game.ui.theme.HudCyan
import com.bharatbussim.game.ui.theme.HudEmerald
import com.bharatbussim.game.ui.theme.HudRed
import com.bharatbussim.game.ui.theme.HudTextMuted
import com.bharatbussim.game.ui.theme.HudTextPrimary
import com.bharatbussim.game.model.ThrissurOsmRoad
import com.bharatbussim.game.scenery.GraphicsQualityPreset
import com.bharatbussim.game.scenery.KeralaTownStreet
import com.bharatbussim.game.scenery.RenderDebugFlags
import com.bharatbussim.game.scenery.RenderDebugSnapshot
import com.bharatbussim.game.scenery.RenderPerformanceTelemetry
import com.bharatbussim.game.ui.theme.JetBrainsMonoFamily
import com.bharatbussim.game.ui.theme.OutfitDisplayFamily
import com.bharatbussim.game.viewmodel.SimUiState
import com.bharatbussim.game.viewmodel.ThrissurSimViewModel
import kotlinx.coroutines.delay
import java.util.Locale
import kotlin.math.abs
import kotlin.math.roundToInt

@Composable
fun BusDashboardHudOverlay(
    stateProvider: () -> SimUiState,
    viewModel: ThrissurSimViewModel,
    modifier: Modifier = Modifier
) {
    val hudComposeStartNs = System.nanoTime()
    SideEffect {
        RenderPerformanceTelemetry.recordComposeHudMs((System.nanoTime() - hudComposeStartNs) * 1e-6f)
    }
    val showRouteModal by remember { derivedStateOf { stateProvider().showRouteModal } }
    val showBusStandsModal by remember { derivedStateOf { stateProvider().showBusStandsModal } }
    val isFreeCameraActive by remember { derivedStateOf { stateProvider().isFreeCameraActive } }
    val activeNavTerminalId by remember { derivedStateOf { stateProvider().activeNavTerminalId } }
    val isPaused by remember { derivedStateOf { stateProvider().isPaused } }
    val hudHidden by remember { derivedStateOf { stateProvider().hudHidden } }
    val cameraMode by remember { derivedStateOf { stateProvider().cameraMode } }
    val hornActive by remember { derivedStateOf { stateProvider().hornActive } }
    val wiperMode by remember { derivedStateOf { stateProvider().wiperMode } }
    val headlightMode by remember { derivedStateOf { stateProvider().headlightMode } }
    val doorsOpen by remember { derivedStateOf { stateProvider().doorsOpen } }
    val isEngineCranking by remember { derivedStateOf { stateProvider().isEngineCranking } }
    val engineRunning by remember { derivedStateOf { stateProvider().engineRunning } }
    val isParkBrakeActive by remember { derivedStateOf { stateProvider().isParkBrakeActive } }
    val gear by remember { derivedStateOf { stateProvider().gear } }
    val brakeActive by remember { derivedStateOf { stateProvider().brakeInput > 0.05f } }
    val throttleActive by remember { derivedStateOf { stateProvider().throttleInput > 0.05f } }
    val engineStartPromptVisible by remember { derivedStateOf { stateProvider().engineStartPromptVisible } }
    val showDebugOverlay by remember { derivedStateOf { stateProvider().showDebugOverlay } }
    val nearPeechiDam by remember {
        derivedStateOf {
            val s = stateProvider()
            PeechiDamEnvironmentSystem.isNearPeechiDam(s.busPos.x, s.busPos.z)
        }
    }
    val peechiSpillwayOpen by remember { derivedStateOf { stateProvider().peechiSpillwayOpen } }

    if (showBusStandsModal) {
        BackHandler {
            viewModel.setBusStandsModalVisible(false)
        }
    } else if (isFreeCameraActive) {
        BackHandler {
            viewModel.exitFreeCamera()
        }
    } else if (showRouteModal) {
        BackHandler {
            viewModel.setRouteModalVisible(false)
        }
    } else if (isPaused) {
        BackHandler {
            viewModel.setPaused(false)
        }
    }

    BoxWithConstraints(
        modifier = modifier
            .fillMaxSize()
            .windowInsetsPadding(WindowInsets.safeDrawing)
            .padding(horizontal = 10.dp, vertical = 8.dp)
    ) {
        // Adaptive vertical scale so everything fits crisply from 340dp phones to large tablets
        val availW = maxWidth
        val availH = maxHeight
        val scale = (availH / 410.dp).coerceIn(0.80f, 1.15f)
        val isCockpit = cameraMode == CameraViewMode.Cockpit

        val topBtnSize = (42.dp * scale)
        val gridBtnW = (46.dp * scale)
        val gridBtnH = (36.dp * scale)
        val gridGap = (4.5.dp * scale)
        val wheelSize = (196.dp * scale)

        val mapW = (176.dp * scale)
        val mapH = (98.dp * scale)

        val parkBtnW = (54.dp * scale)
        val parkBtnH = (46.dp * scale)
        val shifterW = (54.dp * scale)
        val shifterH = (92.dp * scale)

        val brakeW = (76.dp * scale)
        val brakeH = (86.dp * scale)
        val gasW = (62.dp * scale)
        val gasH = (122.dp * scale)

        if (isFreeCameraActive) {
            val s = stateProvider()
            val inspectTerminal = s.terminals.firstOrNull { it.id == s.freeCamTerminalId }
            TerminalFreeCameraOverlay(
                terminal = inspectTerminal,
                onOrbitDelta = { dy, dp, dd -> viewModel.adjustFreeCamera(dy, dp, dd) },
                onGoHere = { viewModel.teleportToTerminalEntry(it) },
                onExitFreeCam = { viewModel.exitFreeCamera() }
            )
        } else if (hudHidden) {
            // Minimal restore button in top-right when HUD is hidden
            Box(
                modifier = Modifier
                    .align(Alignment.TopEnd)
                    .alpha(0.55f)
            ) {
                HudGlassSquareButton(
                    width = topBtnSize,
                    height = topBtnSize,
                    cornerRadius = 11.dp,
                    active = false,
                    contentDesc = "Show Controls",
                    testTag = "toggle_hud_button",
                    onClick = { viewModel.toggleHudHidden() }
                ) { tint -> drawEyeSlashIcon(tint) }
            }
        } else {
            // ==========================================
            // LEFT SIDE: NARROW EDGE STRIP (PAUSE, HORN, CAMERA, HAZARD + INDICATORS)
            // Leaves the Left Exterior Mirror (0.088w .. 0.168w) 100% Clear!
            // ==========================================
            Column(
                modifier = Modifier.align(Alignment.TopStart),
                verticalArrangement = Arrangement.spacedBy(gridGap),
                horizontalAlignment = Alignment.Start
            ) {
                // Single narrow vertical column on far-left edge: Pause, Horn, Camera, Hazard
                HudGlassSquareButton(
                    width = gridBtnW,
                    height = gridBtnH,
                    cornerRadius = 10.dp,
                    active = isPaused,
                    contentDesc = "Pause Menu",
                    testTag = "pause_button",
                    onClick = { viewModel.togglePause() }
                ) { tint -> drawPauseIcon(tint) }

                HudGlassSquareButton(
                    width = gridBtnW,
                    height = gridBtnH,
                    cornerRadius = 10.dp,
                    active = hornActive,
                    activeTint = ActiveOrangeStart,
                    contentDesc = "Air Horn",
                    testTag = "horn_button",
                    onClick = { viewModel.triggerAirHorn() },
                    onPressChanged = viewModel::setAirHornPressed
                ) { tint -> drawBugleHornIcon(tint) }

                HudGlassSquareButton(
                    width = gridBtnW,
                    height = gridBtnH,
                    cornerRadius = 10.dp,
                    active = false,
                    contentDesc = "Switch Camera",
                    testTag = "camera_cycle_button",
                    onClick = { viewModel.cycleCameraMode() }
                ) { tint -> drawCameraIcon(tint) }

                IndicatorAndHazardButtons(
                    stateProvider = stateProvider,
                    gridBtnW = gridBtnW,
                    gridBtnH = gridBtnH,
                    gridGap = gridGap,
                    viewModel = viewModel
                )
            }

            // Bottom-Left: Large Full-Proportion Realistic Bus Steering Wheel
            Box(
                modifier = Modifier
                    .align(Alignment.BottomStart)
                    .padding(start = 2.dp)
            ) {
                SteeringWheelHost(
                    stateProvider = stateProvider,
                    sizeDp = wheelSize,
                    viewModel = viewModel
                )
            }

            // ==========================================
            // BOTTOM-CENTER: SPEEDOMETER, RPM, GEAR & FUEL PILL (ONLY IN EXTERIOR VIEWS)
            // In Cockpit view, Speed & Fuel are integrated directly inside the 3D Instrument Cluster!
            // ==========================================
            if (!isCockpit) {
                BottomSpeedFuelBarHost(
                    stateProvider = stateProvider,
                    gear = gear,
                    isParkBrakeActive = isParkBrakeActive,
                    modifier = Modifier
                        .align(Alignment.BottomCenter)
                        .padding(bottom = 2.dp)
                )
            } else {
                // Clickable hotspot over the Cockpit Dashboard's built-in GPS Navigation screen (0.284w..0.402w, 0.708h..0.854h)
                Box(
                    modifier = Modifier
                        .padding(start = availW * 0.280f, top = availH * 0.704f)
                        .size(width = availW * 0.124f, height = availH * 0.152f)
                        .clickable { viewModel.setBusStandsModalVisible(true) }
                        .testTag("radar_minimap_box")
                )
            }

            // ==========================================
            // RIGHT COLUMN: MAP-SIDE AUXILIARY BUTTONS + MINIMAP (EXTERIOR ONLY) | ((P)) + D/R | PEDALS
            // ==========================================
            Column(
                modifier = Modifier
                    .align(Alignment.TopEnd)
                    .fillMaxHeight(),
                verticalArrangement = Arrangement.SpaceBetween,
                horizontalAlignment = Alignment.End
            ) {
                // Top-Right: Remaining Auxiliary Buttons (Wiper, Headlights, Door, Hide HUD) + Minimap (when not in Cockpit)
                Row(
                    horizontalArrangement = Arrangement.spacedBy(6.dp * scale),
                    verticalAlignment = Alignment.Top
                ) {
                    // 2x2 Compact Cluster of Remaining Controls moved to the Map's side
                    Column(
                        verticalArrangement = Arrangement.spacedBy(gridGap),
                        horizontalAlignment = Alignment.End
                    ) {
                        Row(horizontalArrangement = Arrangement.spacedBy(gridGap)) {
                            val wiperTint = when (wiperMode) {
                                WiperSpeedMode.Low -> Color(0xFFFBBF24)
                                WiperSpeedMode.Mid -> ActiveOrangeStart
                                WiperSpeedMode.High -> Color(0xFFFB7185)
                                WiperSpeedMode.Off -> ActiveOrangeStart
                            }
                            HudGlassSquareButton(
                                width = gridBtnW,
                                height = gridBtnH,
                                cornerRadius = 10.dp,
                                active = wiperMode != WiperSpeedMode.Off,
                                activeTint = wiperTint,
                                badgeText = if (wiperMode != WiperSpeedMode.Off) wiperMode.label else null,
                                contentDesc = "Windshield Wipers (${wiperMode.label})",
                                testTag = "wiper_toggle_button",
                                onClick = { viewModel.toggleWipers() }
                            ) { tint -> drawWiperIcon(tint) }

                            val beamTint = when (headlightMode) {
                                HeadlightBeamMode.Low -> Color(0xFF22C55E)
                                HeadlightBeamMode.High -> Color(0xFF38BDF8)
                                HeadlightBeamMode.Off -> ActiveOrangeStart
                            }
                            HudGlassSquareButton(
                                width = gridBtnW,
                                height = gridBtnH,
                                cornerRadius = 10.dp,
                                active = headlightMode != HeadlightBeamMode.Off,
                                activeTint = beamTint,
                                badgeText = if (headlightMode != HeadlightBeamMode.Off) headlightMode.label else null,
                                contentDesc = "Headlights (${headlightMode.label})",
                                testTag = "beam_toggle_button",
                                onClick = { viewModel.toggleHeadlights() }
                            ) { tint ->
                                if (headlightMode == HeadlightBeamMode.High) {
                                    drawHighBeamIcon(tint)
                                } else {
                                    drawLowBeamIcon(tint)
                                }
                            }
                        }

                        Row(horizontalArrangement = Arrangement.spacedBy(gridGap)) {
                            HudGlassSquareButton(
                                width = gridBtnW,
                                height = gridBtnH,
                                cornerRadius = 10.dp,
                                active = doorsOpen,
                                activeTint = ActiveOrangeStart,
                                contentDesc = "Passenger Door",
                                testTag = "door_toggle_button",
                                onClick = { viewModel.toggleDoors() }
                            ) { tint -> drawSingleDoorIcon(tint) }

                            HudGlassSquareButton(
                                width = gridBtnW,
                                height = gridBtnH,
                                cornerRadius = 10.dp,
                                active = false,
                                contentDesc = "Hide Controls",
                                testTag = "toggle_hud_button",
                                onClick = { viewModel.toggleHudHidden() }
                            ) { tint -> drawEyeSlashIcon(tint) }
                        }
                    }

                    // Floating GPS Minimap + quick "BUS STANDS" map pill
                    Column(
                        horizontalAlignment = Alignment.End,
                        verticalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        if (!isCockpit) {
                            KeralaGpsMinimap(
                                stateProvider = stateProvider,
                                width = mapW,
                                height = mapH,
                                onZoomIn = { viewModel.adjustMinimapZoom(0.35f) },
                                onZoomOut = { viewModel.adjustMinimapZoom(-0.35f) },
                                onTapMap = { viewModel.setBusStandsModalVisible(true) }
                            )
                        }
                        Row(
                            horizontalArrangement = Arrangement.spacedBy(5.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            if (activeNavTerminalId != null) {
                                val navState = stateProvider()
                                val target = navState.terminals.firstOrNull { it.id == activeNavTerminalId }
                                if (target != null) {
                                    val km = if (com.bharatbussim.game.model.GhatSurface.regionalOrPalakkad(target.entryRoadId) ||
                                        (navState.activeNavRoutePts.firstOrNull()?.z ?: 0f) < -5398f ||
                                        ((navState.activeNavRoutePts.firstOrNull()?.x ?: 0f) > 102f && (navState.activeNavRoutePts.firstOrNull()?.z ?: 0f) > 1400f)
                                    ) navState.activeNavDistanceM / 1000f else com.bharatbussim.game.model.TerminalRoutePathfinder
                                        .directDistanceMeters(navState.busPos, target) / 1000f
                                    Row(
                                        modifier = Modifier
                                            .clip(RoundedCornerShape(8.dp))
                                            .background(Color(0xDD0B2538))
                                            .border(1.dp, HudCyan, RoundedCornerShape(8.dp))
                                            .clickable { viewModel.setBusStandsModalVisible(true) }
                                            .padding(horizontal = 8.dp, vertical = 4.dp)
                                            .testTag("active_terminal_nav_pill"),
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(5.dp)
                                    ) {
                                        Text(
                                            text = "${target.englishName.removeSuffix(" Bus Stand")} • ${String.format(Locale.US, "%.1f km", km)}",
                                            color = HudCyan,
                                            fontFamily = JetBrainsMonoFamily,
                                            fontSize = 10.sp,
                                            fontWeight = FontWeight.Bold
                                        )
                                    }
                                }
                            }
                            Row(
                                modifier = Modifier
                                    .clip(RoundedCornerShape(8.dp))
                                    .background(Color(0xE0182438))
                                    .border(1.dp, HudAmber, RoundedCornerShape(8.dp))
                                    .clickable { viewModel.setBusStandsModalVisible(true) }
                                    .padding(horizontal = 9.dp, vertical = 5.dp)
                                    .testTag("open_bus_stands_button"),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(4.dp)
                            ) {
                                Icon(
                                    imageVector = Icons.Filled.DirectionsBus,
                                    contentDescription = "Bus Stands Map",
                                    tint = HudAmber,
                                    modifier = Modifier.size(13.dp)
                                )
                                Text(
                                    text = "BUS STANDS (${stateProvider().terminals.size})",
                                    color = Color.White,
                                    fontFamily = OutfitDisplayFamily,
                                    fontSize = 10.sp,
                                    fontWeight = FontWeight.ExtraBold,
                                    letterSpacing = 0.4.sp
                                )
                            }
                        }
                    }
                }

                // Mid-Right: Engine Start/Stop + Parking Brake ((P)) + D/R Gear Shifter
                Column(
                    horizontalAlignment = Alignment.End,
                    verticalArrangement = Arrangement.spacedBy(8.dp * scale)
                ) {
                    Row(
                        horizontalArrangement = Arrangement.spacedBy(gridGap),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        val engineTint = when {
                            isEngineCranking -> ActiveOrangeStart
                            engineRunning -> Color(0xFF22C55E)
                            else -> ActiveOrangeStart
                        }
                        val engineBadge = when {
                            isEngineCranking -> "CRANK"
                            engineRunning -> "ON"
                            else -> "START"
                        }
                        HudGlassSquareButton(
                            width = parkBtnW,
                            height = parkBtnH,
                            cornerRadius = 11.dp,
                            active = engineRunning || isEngineCranking,
                            activeTint = engineTint,
                            badgeText = engineBadge,
                            contentDesc = if (engineRunning) "Stop Engine" else "Start Engine",
                            testTag = "engine_start_button",
                            onClick = { viewModel.toggleEngineStart() }
                        ) { tint -> drawEngineStartIcon(tint) }

                        HudGlassSquareButton(
                            width = parkBtnW,
                            height = parkBtnH,
                            cornerRadius = 11.dp,
                            active = isParkBrakeActive,
                            activeTint = ActiveRedGlow,
                            contentDesc = "Parking Brake",
                            testTag = "park_brake_button",
                            onClick = { viewModel.toggleParkBrake() }
                        ) { tint -> drawParkBrakeSymbol(tint) }
                    }

                    RightGearShifterPill(
                        selectedGear = gear,
                        width = shifterW,
                        height = shifterH,
                        onSelectGear = { viewModel.selectGear(it) }
                    )
                }

                // Bottom-Right: Realistic Metallic Brake & Gas Pedals
                Row(
                    horizontalArrangement = Arrangement.spacedBy(12.dp * scale),
                    verticalAlignment = Alignment.Bottom
                ) {
                    RealisticMetalPedal(
                        isGasPedal = false,
                        active = brakeActive,
                        width = brakeW,
                        height = brakeH,
                        testTag = "brake_pedal_button",
                        onPressChanged = { viewModel.setBrake(it) }
                    )

                    RealisticMetalPedal(
                        isGasPedal = true,
                        active = throttleActive,
                        width = gasW,
                        height = gasH,
                        testTag = "gas_pedal_button",
                        onPressChanged = { viewModel.setThrottle(it) }
                    )
                }
            }

            if (engineStartPromptVisible) {
                Box(
                    modifier = Modifier
                        .align(Alignment.TopCenter)
                        .padding(top = if (showDebugOverlay) 40.dp else 6.dp)
                        .clip(RoundedCornerShape(999.dp))
                        .background(Color(0xDF181E29))
                        .border(1.2.dp, ActiveOrangeStart, RoundedCornerShape(999.dp))
                        .clickable { viewModel.toggleEngineStart() }
                        .padding(horizontal = 14.dp, vertical = 6.dp)
                        .testTag("engine_start_prompt_pill")
                ) {
                    Text(
                        text = "ENGINE OFF • TAP START BUTTON",
                        color = ActiveOrangeStart,
                        fontFamily = OutfitDisplayFamily,
                        fontSize = 11.sp,
                        fontWeight = FontWeight.ExtraBold,
                        letterSpacing = 0.8.sp
                    )
                }
            }

            if (nearPeechiDam && !showRouteModal && !showBusStandsModal && !isPaused) {
                val accent = if (peechiSpillwayOpen) HudCyan else HudAmber
                Box(
                    modifier = Modifier
                        .align(Alignment.TopCenter)
                        .padding(
                            top = when {
                                showDebugOverlay && engineStartPromptVisible -> 78.dp
                                showDebugOverlay || engineStartPromptVisible -> 42.dp
                                else -> 8.dp
                            }
                        )
                        .height(48.dp)
                        .clickable { viewModel.togglePeechiSpillway() }
                        .testTag("peechi_spillway_toggle"),
                    contentAlignment = Alignment.Center
                ) {
                    Row(
                        modifier = Modifier
                            .clip(RoundedCornerShape(999.dp))
                            .background(Color(0xDF101C26))
                            .border(1.2.dp, accent, RoundedCornerShape(999.dp))
                            .padding(horizontal = 14.dp, vertical = 7.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Box(
                            modifier = Modifier
                                .size(8.dp)
                                .clip(RoundedCornerShape(999.dp))
                                .background(accent)
                        )
                        Text(
                            text = if (peechiSpillwayOpen) "SPILLWAY: OPEN" else "SPILLWAY: CLOSED",
                            color = HudTextPrimary,
                            fontFamily = OutfitDisplayFamily,
                            fontSize = 11.sp,
                            fontWeight = FontWeight.Bold,
                            letterSpacing = 0.7.sp
                        )
                    }
                }
            }
        }

        // Compact 4 Hz Performance Debug Overlay (FPS, ms, draw calls, tris, chunks, quality tier, legacy=0)
        if (showDebugOverlay) {
            PerfDebugOverlay(
                modifier = Modifier
                    .align(Alignment.TopCenter)
                    .padding(top = 2.dp)
            )
        }

        // ==========================================
        // MODAL: PAUSE & QUICK ACTIONS MENU
        // ==========================================
        if (isPaused && !showRouteModal) {
            PauseMenuModal(
                state = stateProvider(),
                onResume = { viewModel.setPaused(false) },
                onOpenRoutes = {
                    viewModel.setPaused(false)
                    viewModel.setRouteModalVisible(true)
                },
                onToggleCruise = { viewModel.toggleAutoPilot() },
                onToggleShowcase = { viewModel.toggleFrontShowcaseView() },
                onSelectGraphicsQuality = { viewModel.setGraphicsQuality(it) },
                onToggleDebugOverlay = { viewModel.toggleDebugOverlay() },
                onResetStand = {
                    viewModel.resetBusToActiveCorridorStart()
                    viewModel.setPaused(false)
                }
            )
        }

        // ==========================================
        // MODAL: THRISSUR REALISTIC OSM & BLENDER ROUTES INSPECTOR
        // ==========================================
        if (showRouteModal) {
            ThrissurRoutesInspectorModal(
                state = stateProvider(),
                onSelectRoute = { viewModel.teleportToRoad(it) },
                onSelectLandmark = { viewModel.teleportToLandmark(it) },
                onClose = { viewModel.setRouteModalVisible(false) }
            )
        }

        // ==========================================
        // MODAL: INTERACTIVE THRISSUR DISTRICT MAP & 7 BUS STANDS
        // ==========================================
        if (showBusStandsModal) {
            BusTerminalsMapModal(
                state = stateProvider(),
                onNavigate = { viewModel.navigateToTerminal(it) },
                onGoHere = { viewModel.teleportToTerminalEntry(it) },
                onFreeCamera = { viewModel.enterTerminalFreeCamera(it) },
                onClearNavigation = { viewModel.clearTerminalNavigation() },
                onSelectLandmark = { landmarkId ->
                    viewModel.setBusStandsModalVisible(false)
                    viewModel.teleportToLandmark(landmarkId)
                },
                onClose = { viewModel.setBusStandsModalVisible(false) }
            )
        }
    }
}

@Composable
private fun SteeringWheelHost(
    stateProvider: () -> SimUiState,
    sizeDp: androidx.compose.ui.unit.Dp,
    viewModel: ThrissurSimViewModel
) {
    val quantizedWheelDeg by remember {
        derivedStateOf { (stateProvider().steeringWheelAngleDeg * 2f).roundToInt() * 0.5f }
    }
    RealisticSteeringWheel(
        wheelAngleProvider = { quantizedWheelDeg },
        sizeDp = sizeDp,
        onSteerGrab = { viewModel.grabSteeringWheel() },
        onSteerDeltaDeg = { viewModel.steerByDeltaDeg(it) },
        onSteerRelease = { viewModel.releaseSteeringWheel() },
        onHornPressChanged = viewModel::setSteeringHornPressed
    )
}

@Composable
private fun BottomSpeedFuelBarHost(
    stateProvider: () -> SimUiState,
    gear: TransmissionGear,
    isParkBrakeActive: Boolean,
    modifier: Modifier = Modifier
) {
    val speedInt by remember { derivedStateOf { stateProvider().speedKmh.roundToInt().coerceIn(0, 180) } }
    val rpmBucket by remember { derivedStateOf { (stateProvider().engineRpm / 25) * 25 } }
    val displayGearNumber by remember { derivedStateOf { stateProvider().displayGearNumber } }
    val fuelInt by remember { derivedStateOf { stateProvider().fuelLiters.roundToInt() } }

    BottomSpeedFuelBar(
        speedKmh = speedInt.toFloat(),
        rpm = rpmBucket,
        gear = gear,
        isParkBrakeActive = isParkBrakeActive,
        displayGearNumber = displayGearNumber,
        fuelLiters = fuelInt.toFloat(),
        modifier = modifier
    )
}

@Composable
private fun IndicatorAndHazardButtons(
    stateProvider: () -> SimUiState,
    gridBtnW: androidx.compose.ui.unit.Dp,
    gridBtnH: androidx.compose.ui.unit.Dp,
    gridGap: androidx.compose.ui.unit.Dp,
    viewModel: ThrissurSimViewModel
) {
    val hazardsOn by remember { derivedStateOf { stateProvider().hazardsOn } }
    val turnLeftOn by remember { derivedStateOf { stateProvider().turnLeftOn } }
    val turnRightOn by remember { derivedStateOf { stateProvider().turnRightOn } }
    val blinkerPhase by remember { derivedStateOf { stateProvider().blinkerPhase } }

    val hazardLit = hazardsOn && blinkerPhase
    HudGlassSquareButton(
        width = gridBtnW,
        height = gridBtnH,
        cornerRadius = 10.dp,
        active = hazardsOn,
        activeTint = if (hazardLit) ActiveRedGlow else ActiveOrangeStart,
        contentDesc = "Hazard Lights",
        testTag = "hazard_toggle_button",
        onClick = { viewModel.toggleHazards() }
    ) { tint -> drawHazardTriangleIcon(tint) }

    Row(horizontalArrangement = Arrangement.spacedBy(gridGap)) {
        val leftLit = (turnLeftOn || hazardsOn) && blinkerPhase
        HudGlassSquareButton(
            width = gridBtnW,
            height = gridBtnH,
            cornerRadius = 10.dp,
            active = leftLit,
            activeTint = ActiveOrangeStart,
            contentDesc = "Left Indicator",
            testTag = "turn_left_button",
            onClick = { viewModel.toggleTurnLeft() }
        ) { tint -> drawIndicatorArrowIcon(tint, isLeft = true) }

        val rightLit = (turnRightOn || hazardsOn) && blinkerPhase
        HudGlassSquareButton(
            width = gridBtnW,
            height = gridBtnH,
            cornerRadius = 10.dp,
            active = rightLit,
            activeTint = ActiveOrangeStart,
            contentDesc = "Right Indicator",
            testTag = "turn_right_button",
            onClick = { viewModel.toggleTurnRight() }
        ) { tint -> drawIndicatorArrowIcon(tint, isLeft = false) }
    }
}

private fun StringBuilder.appendTenths(value: Float): StringBuilder {
    val v = value.coerceIn(0f, 999.9f)
    val tenths = (v * 10f + 0.5f).toInt()
    append(tenths / 10).append('.').append(tenths % 10)
    return this
}

@Composable
private fun PerfDebugOverlay(modifier: Modifier = Modifier) {
    var snap by remember { mutableStateOf(RenderDebugSnapshot()) }
    val sb = remember { StringBuilder(220) }
    LaunchedEffect(Unit) {
        while (true) {
            val latest = RenderPerformanceTelemetry.snapshot
            if (latest != snap) {
                snap = latest
            }
            delay(250L)
        }
    }
    val fpsColor = when {
        snap.fps >= 55f -> HudEmerald
        snap.fps >= 45f -> HudAmber
        else -> HudRed
    }
    val resPct = (snap.renderScale * 100f).roundToInt()

    val fpsText = remember(snap.fps, snap.frameMs) {
        sb.setLength(0)
        sb.append(snap.fps.roundToInt()).append(" FPS (").appendTenths(snap.frameMs).append("ms)").toString()
    }
    val cpuGpuText = remember(snap.glCpuTotalMs, snap.gpuTotalMs, snap.swapVsyncWaitMs, snap.gpuQuerySupported) {
        sb.setLength(0)
        sb.append("CPU:").appendTenths(snap.glCpuTotalMs)
        if (snap.gpuQuerySupported) sb.append(" GPU:").appendTenths(snap.gpuTotalMs)
        else sb.append(" SWP:").appendTenths(snap.swapVsyncWaitMs)
        sb.toString()
    }
    val dcText = remember(snap.drawCalls) {
        sb.setLength(0); sb.append("DC:").append(snap.drawCalls).toString()
    }
    val triText = remember(snap.triangles) {
        sb.setLength(0); sb.append("TRI:").append((snap.triangles / 1000L)).append('K').toString()
    }
    val chkText = remember(snap.loadedChunks, snap.roadChunksInRange) {
        sb.setLength(0); sb.append("CHK:").append(snap.loadedChunks).append('/').append(snap.roadChunksInRange).toString()
    }
    val tierText = remember(snap.qualityLabel, snap.showScaleDebug, snap.autoQualityStep, resPct, snap.totalOldSceneryDraws) {
        sb.setLength(0)
        sb.append(snap.qualityLabel.uppercase(Locale.ROOT)).append(' ')
        when {
            snap.showScaleDebug -> sb.append("R:100%(LCK)")
            snap.autoQualityStep > 0 -> sb.append("R:").append(resPct).append("%(A").append(snap.autoQualityStep).append(')')
            else -> sb.append("R:").append(resPct).append('%')
        }
        sb.append(" • OLD:").append(snap.totalOldSceneryDraws).toString()
    }
    val gpuPassLine = remember(
        snap.gpuQuerySupported, snap.gpuShadowMs, snap.gpuTerrainMs, snap.gpuRoadMs,
        snap.gpuOpaqueSceneryMs, snap.gpuBusTrafficMs, snap.gpuSkyMs,
        snap.gpuFoliageNearMs, snap.gpuFoliageBillboardMs, snap.gpuBloomSsaoMs, snap.gpuTonemapCompositeMs
    ) {
        sb.setLength(0)
        if (snap.gpuQuerySupported) {
            sb.append("GPU ms SHD:").appendTenths(snap.gpuShadowMs)
                .append(" TER:").appendTenths(snap.gpuTerrainMs)
                .append(" RD:").appendTenths(snap.gpuRoadMs)
                .append(" OPQ:").appendTenths(snap.gpuOpaqueSceneryMs)
                .append(" BTR:").appendTenths(snap.gpuBusTrafficMs)
                .append(" SKY:").appendTenths(snap.gpuSkyMs)
                .append(" FOL:").appendTenths(snap.gpuFoliageNearMs)
                .append(" BB:").appendTenths(snap.gpuFoliageBillboardMs)
                .append(" BFX:").appendTenths(snap.gpuBloomSsaoMs)
                .append(" TON:").appendTenths(snap.gpuTonemapCompositeMs)
        } else {
            sb.append("GL ms CHK:").appendTenths(snap.stageChunkUpdateMs)
                .append(" CUL:").appendTenths(snap.stageCullMs)
                .append(" UPL:").appendTenths(snap.stageUploadMs)
                .append(" SHD:").appendTenths(snap.stageShadowMs)
                .append(" MN:").appendTenths(snap.stageMainPassMs)
                .append(" FOL:").appendTenths(snap.stageFoliageMs)
                .append(" BUS:").appendTenths(snap.stageBusMs)
                .append(" TRF:").appendTenths(snap.stageTrafficMs)
                .append(" PFX:").appendTenths(snap.stagePostFxMs)
                .append(" SWP:").appendTenths(snap.swapVsyncWaitMs)
        }
        sb.toString()
    }
    val sysLine = remember(
        snap.cpuPhysicsMs, snap.cpuComposeHudMs, snap.hudRecomposeHz, snap.cpuMinimapMs,
        snap.gpuClockMhz, snap.gpuGovernor, snap.cpuClockMhz, snap.thermalTempC,
        snap.gcPauseCount, snap.etc2CompressedArrays, snap.etc2TotalTextureArrays
    ) {
        sb.setLength(0)
        sb.append("UI PHY:").appendTenths(snap.cpuPhysicsMs)
            .append(" HUD:").appendTenths(snap.cpuComposeHudMs)
            .append('(').append(snap.hudRecomposeHz.roundToInt()).append("Hz) MAP:").appendTenths(snap.cpuMinimapMs)
            .append(" | GCLK:").append(snap.gpuClockMhz).append("MHz(").append(snap.gpuGovernor).append(')')
            .append(" TMP:").append(snap.thermalTempC.roundToInt()).append("C GC:").append(snap.gcPauseCount)
            .append(" ETC2:").append(snap.etc2CompressedArrays).append('/').append(snap.etc2TotalTextureArrays)
            .toString()
    }

    val treeDiagLine = remember(
        snap.treeDraws, snap.treeVertsSubmitted, snap.loadedTreesInChunks, snap.postCullTrees,
        snap.lod0TreesDrawn, snap.lod1TreesDrawn, snap.lod2TreesDrawn, snap.lod3ImpostorsDrawn,
        snap.lastTreeGlError, snap.treeAtlasSummary, snap.treeSelfTestSummary
    ) {
        sb.setLength(0)
        sb.append("TR DC:").append(snap.treeDraws)
            .append(" V:").append(snap.treeVertsSubmitted / 1000L).append('K')
            .append(" CHKx:").append(snap.loadedTreesInChunks).append("->").append(snap.postCullTrees)
            .append(" L:").append(snap.lod0TreesDrawn).append('/').append(snap.lod1TreesDrawn)
            .append('/').append(snap.lod2TreesDrawn).append('/').append(snap.lod3ImpostorsDrawn)
        if (snap.lastTreeGlError != 0) {
            sb.append(" GLERR:0x").append(Integer.toHexString(snap.lastTreeGlError))
        }
        if (snap.treeAtlasSummary.isNotEmpty()) {
            sb.append(" | ").append(snap.treeAtlasSummary)
        }
        if (snap.treeSelfTestSummary.isNotEmpty()) {
            sb.append(" | ST:").append(snap.treeSelfTestSummary)
        }
        sb.toString()
    }

    Column(
        modifier = modifier
            .clip(RoundedCornerShape(10.dp))
            .background(Color(0xCC0B1018))
            .border(1.dp, Color(0x38FFFFFF), RoundedCornerShape(10.dp))
            .padding(horizontal = 9.dp, vertical = 4.dp)
            .testTag("perf_debug_overlay"),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(2.dp)
    ) {
        if (snap.zeroTreesAnomaly) {
            Box(
                modifier = Modifier
                    .clip(RoundedCornerShape(5.dp))
                    .background(HudRed.copy(alpha = 0.85f))
                    .padding(horizontal = 8.dp, vertical = 2.dp)
                    .testTag("zero_trees_warning")
            ) {
                Text(
                    text = "WARN: 0 TREES DRAWN (CHKx=${snap.loadedTreesInChunks}, GLERR=0x${Integer.toHexString(snap.lastTreeGlError)})",
                    color = Color.White,
                    fontFamily = JetBrainsMonoFamily,
                    fontSize = 8.5.sp,
                    fontWeight = FontWeight.ExtraBold
                )
            }
        }
        Row(
            horizontalArrangement = Arrangement.spacedBy(7.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = fpsText,
                color = fpsColor,
                fontFamily = JetBrainsMonoFamily,
                fontSize = 9.5.sp,
                fontWeight = FontWeight.ExtraBold
            )
            Text(
                text = cpuGpuText,
                color = Color(0xFF93C5FD),
                fontFamily = JetBrainsMonoFamily,
                fontSize = 9.5.sp,
                fontWeight = FontWeight.Bold
            )
            Text(
                text = dcText,
                color = HudCyan,
                fontFamily = JetBrainsMonoFamily,
                fontSize = 9.5.sp,
                fontWeight = FontWeight.Bold
            )
            Text(
                text = triText,
                color = HudTextPrimary,
                fontFamily = JetBrainsMonoFamily,
                fontSize = 9.5.sp,
                fontWeight = FontWeight.Bold
            )
            Text(
                text = chkText,
                color = HudAmber,
                fontFamily = JetBrainsMonoFamily,
                fontSize = 9.5.sp,
                fontWeight = FontWeight.Bold
            )
            Text(
                text = tierText,
                color = if (snap.totalOldSceneryDraws == 0) HudEmerald else HudRed,
                fontFamily = JetBrainsMonoFamily,
                fontSize = 9.5.sp,
                fontWeight = FontWeight.Bold
            )
            Box(
                modifier = Modifier
                    .clip(RoundedCornerShape(6.dp))
                    .background(if (snap.showScaleDebug) HudCyan.copy(alpha = 0.30f) else Color(0x28FFFFFF))
                    .border(
                        1.dp,
                        if (snap.showScaleDebug) HudCyan else Color(0x45FFFFFF),
                        RoundedCornerShape(6.dp)
                    )
                    .clickable { RenderDebugFlags.toggleRenderScaleDebug() }
                    .padding(horizontal = 5.dp, vertical = 2.dp)
                    .testTag("render_scale_debug_toggle")
            ) {
                Text(
                    text = if (snap.showScaleDebug) "RES:100%" else "RES:AUTO",
                    color = if (snap.showScaleDebug) HudCyan else HudTextPrimary,
                    fontFamily = JetBrainsMonoFamily,
                    fontSize = 8.5.sp,
                    fontWeight = FontWeight.ExtraBold
                )
            }
            Box(
                modifier = Modifier
                    .clip(RoundedCornerShape(6.dp))
                    .background(if (snap.overdrawDebug) HudRed.copy(alpha = 0.35f) else Color(0x28FFFFFF))
                    .border(
                        1.dp,
                        if (snap.overdrawDebug) HudRed else Color(0x45FFFFFF),
                        RoundedCornerShape(6.dp)
                    )
                    .clickable { RenderDebugFlags.toggleOverdrawDebug() }
                    .padding(horizontal = 5.dp, vertical = 2.dp)
                    .testTag("overdraw_debug_toggle")
            ) {
                Text(
                    text = if (snap.overdrawDebug) "OVD:ON" else "OVD",
                    color = if (snap.overdrawDebug) HudAmber else HudTextPrimary,
                    fontFamily = JetBrainsMonoFamily,
                    fontSize = 8.5.sp,
                    fontWeight = FontWeight.ExtraBold
                )
            }
            Box(
                modifier = Modifier
                    .clip(RoundedCornerShape(6.dp))
                    .background(if (snap.lodDebugEnabled) HudEmerald.copy(alpha = 0.35f) else Color(0x28FFFFFF))
                    .border(
                        1.dp,
                        if (snap.lodDebugEnabled) HudEmerald else Color(0x45FFFFFF),
                        RoundedCornerShape(6.dp)
                    )
                    .clickable { RenderDebugFlags.toggleLodDebug() }
                    .padding(horizontal = 5.dp, vertical = 2.dp)
                    .testTag("lod_debug_toggle")
            ) {
                Text(
                    text = if (snap.lodDebugEnabled) "LOD:ON" else "LOD",
                    color = if (snap.lodDebugEnabled) HudEmerald else HudTextPrimary,
                    fontFamily = JetBrainsMonoFamily,
                    fontSize = 8.5.sp,
                    fontWeight = FontWeight.ExtraBold
                )
            }
            Box(
                modifier = Modifier
                    .clip(RoundedCornerShape(6.dp))
                    .background(if (snap.opaqueSolidTreeDebug) ActiveOrangeStart.copy(alpha = 0.42f) else Color(0x28FFFFFF))
                    .border(
                        1.dp,
                        if (snap.opaqueSolidTreeDebug) ActiveOrangeStart else Color(0x45FFFFFF),
                        RoundedCornerShape(6.dp)
                    )
                    .clickable { RenderDebugFlags.toggleOpaqueSolidTreeDebug() }
                    .padding(horizontal = 5.dp, vertical = 2.dp)
                    .testTag("solid_tree_debug_toggle")
            ) {
                Text(
                    text = if (snap.opaqueSolidTreeDebug) "SOLID:ON" else "SOLID",
                    color = if (snap.opaqueSolidTreeDebug) HudAmber else HudTextPrimary,
                    fontFamily = JetBrainsMonoFamily,
                    fontSize = 8.5.sp,
                    fontWeight = FontWeight.ExtraBold
                )
            }
            Box(
                modifier = Modifier
                    .clip(RoundedCornerShape(6.dp))
                    .background(if (snap.blankRoadsideDebug) HudRed.copy(alpha = 0.42f) else Color(0x28FFFFFF))
                    .border(
                        1.dp,
                        if (snap.blankRoadsideDebug) HudRed else Color(0x45FFFFFF),
                        RoundedCornerShape(6.dp)
                    )
                    .clickable { RenderDebugFlags.toggleBlankRoadsideDebug() }
                    .padding(horizontal = 5.dp, vertical = 2.dp)
                    .testTag("blank_roadside_debug_toggle")
            ) {
                Text(
                    text = if (snap.blankRoadsideDebug) "BLNK:${snap.blankSegmentCount}" else "BLNK",
                    color = if (snap.blankRoadsideDebug) HudRed else HudTextPrimary,
                    fontFamily = JetBrainsMonoFamily,
                    fontSize = 8.5.sp,
                    fontWeight = FontWeight.ExtraBold
                )
            }
        }
        Text(
            text = gpuPassLine,
            color = HudTextMuted,
            fontFamily = JetBrainsMonoFamily,
            fontSize = 8.0.sp,
            fontWeight = FontWeight.Medium
        )
        Text(
            text = sysLine,
            color = Color(0xFF94A3B8),
            fontFamily = JetBrainsMonoFamily,
            fontSize = 8.0.sp,
            fontWeight = FontWeight.Medium
        )
        Text(
            text = treeDiagLine,
            color = if (snap.zeroTreesAnomaly) HudRed else Color(0xFF86EFAC),
            fontFamily = JetBrainsMonoFamily,
            fontSize = 7.8.sp,
            fontWeight = FontWeight.Medium,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
    }
}

@Composable
private fun PauseMenuModal(
    state: SimUiState,
    onResume: () -> Unit,
    onOpenRoutes: () -> Unit,
    onToggleCruise: () -> Unit,
    onToggleShowcase: () -> Unit,
    onSelectGraphicsQuality: (GraphicsQualityPreset) -> Unit,
    onToggleDebugOverlay: () -> Unit,
    onResetStand: () -> Unit
) {
    val isFrontShowcase = abs(state.cameraOrbitYawDeg) > 95f

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(Color(0xB806090F))
            .clickable { onResume() }
            .testTag("pause_menu_modal"),
        contentAlignment = Alignment.Center
    ) {
        Column(
            modifier = Modifier
                .width(340.dp)
                .clip(RoundedCornerShape(18.dp))
                .background(Brush.verticalGradient(listOf(Color(0xF0252E3C), Color(0xF5151B24))))
                .border(1.2.dp, GlassBorderColor, RoundedCornerShape(18.dp))
                .clickable(enabled = false) {}
                .padding(18.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Text(
                text = "PAUSED",
                color = Color.White,
                fontFamily = OutfitDisplayFamily,
                fontSize = 19.sp,
                fontWeight = FontWeight.ExtraBold,
                letterSpacing = 2.0.sp
            )
            Text(
                text = state.currentRoadStreetName,
                color = HudTextMuted,
                fontSize = 11.sp,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )

            Spacer(modifier = Modifier.height(2.dp))

            PauseMenuButton(
                label = "RESUME DRIVING",
                accent = ActiveOrangeStart,
                filled = true,
                testTag = "pause_resume_button",
                onClick = onResume
            )
            PauseMenuButton(
                label = "THRISSUR ROUTES & LANDMARKS",
                accent = HudCyan,
                filled = false,
                testTag = "open_routes_button",
                onClick = onOpenRoutes
            )
            PauseMenuButton(
                label = if (state.autoSteerAssist) "CRUISE ASSIST: ON" else "CRUISE ASSIST: OFF",
                accent = if (state.autoSteerAssist) HudEmerald else Color.White,
                filled = false,
                testTag = "cruise_assist_button",
                onClick = onToggleCruise
            )
            PauseMenuButton(
                label = if (isFrontShowcase) "CAMERA: 3/4 FRONT VIEW" else "CAMERA: FOLLOW VIEW",
                accent = Color.White,
                filled = false,
                testTag = "front_showcase_button",
                onClick = onToggleShowcase
            )
            // Graphics Quality Setting (Low / High / Ultra — default Ultra)
            Column(
                modifier = Modifier.fillMaxWidth(),
                verticalArrangement = Arrangement.spacedBy(5.dp)
            ) {
                Text(
                    text = "GRAPHICS QUALITY",
                    color = HudTextMuted,
                    fontSize = 10.sp,
                    fontWeight = FontWeight.Bold,
                    letterSpacing = 1.2.sp
                )
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    for (preset in GraphicsQualityPreset.values()) {
                        val selected = state.graphicsQuality == preset
                        Box(
                            modifier = Modifier
                                .weight(1f)
                                .height(48.dp)
                                .clip(RoundedCornerShape(10.dp))
                                .background(
                                    if (selected) {
                                        Brush.verticalGradient(listOf(HudEmerald, Color(0xFF0E7C5A)))
                                    } else {
                                        Brush.verticalGradient(listOf(Color(0xFF242D3B), Color(0xFF1A202B)))
                                    }
                                )
                                .border(
                                    1.dp,
                                    if (selected) Color(0xFFA7F3D0) else Color(0x44FFFFFF),
                                    RoundedCornerShape(10.dp)
                                )
                                .clickable { onSelectGraphicsQuality(preset) }
                                .testTag("graphics_quality_${preset.name.lowercase(Locale.ROOT)}"),
                            contentAlignment = Alignment.Center
                        ) {
                            Text(
                                text = preset.label.uppercase(Locale.ROOT),
                                color = if (selected) Color(0xFF081410) else Color.White,
                                fontSize = 11.sp,
                                fontWeight = FontWeight.ExtraBold
                            )
                        }
                    }
                }
            }
            PauseMenuButton(
                label = if (state.showDebugOverlay) "DEBUG TELEMETRY HUD: ON" else "DEBUG TELEMETRY HUD: OFF",
                accent = if (state.showDebugOverlay) HudEmerald else HudTextMuted,
                filled = false,
                testTag = "toggle_debug_overlay_button",
                onClick = onToggleDebugOverlay
            )
            PauseMenuButton(
                label = "RESET TO CORRIDOR START",
                accent = HudRed,
                filled = false,
                testTag = "reset_bus_button",
                onClick = onResetStand
            )
        }
    }
}

@Composable
private fun PauseMenuButton(
    label: String,
    accent: Color,
    filled: Boolean,
    testTag: String,
    onClick: () -> Unit
) {
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .height(48.dp)
            .clip(RoundedCornerShape(10.dp))
            .background(
                if (filled) {
                    Brush.verticalGradient(listOf(ActiveOrangeStart, ActiveOrangeEnd))
                } else {
                    Brush.verticalGradient(listOf(Color(0xFF242D3B), Color(0xFF1A202B)))
                }
            )
            .border(
                1.dp,
                if (filled) Color(0xFFFDE68A) else accent.copy(alpha = 0.45f),
                RoundedCornerShape(10.dp)
            )
            .clickable(onClick = onClick)
            .testTag(testTag),
        contentAlignment = Alignment.Center
    ) {
        Text(
            text = label,
            color = if (filled) Color(0xFF11161F) else accent,
            fontSize = 12.sp,
            fontWeight = FontWeight.Bold
        )
    }
}

@Composable
private fun ThrissurRoutesInspectorModal(
    state: SimUiState,
    onSelectRoute: (Int) -> Unit,
    onSelectLandmark: (String) -> Unit,
    onClose: () -> Unit
) {
    val totalVerts = state.roads.sumOf { it.blenderVertCount }
    val totalQuads = state.roads.sumOf { it.blenderQuadCount }
    val totalKm = state.roads.sumOf { it.realDistanceM.toDouble() } / 1000.0

    val townPresets = KeralaTownStreet.entries
        .filter { town -> state.roads.any { it.id == town.roadId } }
        .map { Triple(it.mapId, it.mapName, it.mapDescription) }
    val landmarkPresets = listOf(
        Triple("SAKTHAN_STAND", "Sakthan Stand", "Bay 1 • Clock Tower"),
        Triple("THRISSUR_RAILWAY_TCR", "TCR Railway", "Station Rd • Bus Bays & Rail"),
        Triple("SWARAJ_ROUND", "Swaraj Round", "15m 1-Way • Temple"),
        Triple("PUTHANPALLY_BASILICA", "Puthanpally", "Basilica • Twin Towers & Cross"),
        Triple("VADAKKE_STAND", "Vadakke Stand", "8 Bays • Entry/Exit"),
        Triple("MANNUTHY_FLYOVER", "Mannuthy NH 544", "4-Way Junction • 25m Mast"),
        Triple("KUTHIRAN_TUNNEL", "Kuthiran Tunnel", "6-Lane Twin • Mountain"),
        Triple("PEECHI_DAM", "Peechi Dam", "Entry/Exit Stand • Spillway"),
        Triple("WADAKKANCHERY_ROB", "Wadakkanchery ROB", "SH 22 ROB • 2 Trains"),
        Triple("SHORANUR_TERMINAL", "Shoranur Stand", "8 Bays • Sawtooth"),
        Triple("SHORANUR_STATION", "Shoranur Jn", "SRR • 2-Track Trains"),
        Triple("OLLUR_ROB", "Ollur ROB", "NH 544 • 25kV Train Below"),
        Triple("PALIYEKKARA_TOLL", "Paliakkara Toll", "12-Lane FASTag • Live Boom"),
        Triple("KURUMALI_BRIDGE", "Kurumali Bridge", "Puthukkad • Flowing River"),
        Triple("CHALAKUDY_BRIDGE", "Chalakudy Bridge", "280m Span • River & Boats"),
        Triple("KOLE_WETLANDS", "Kole Wetlands", "SH 75 • 1.5m Bunds & Paddy"),
        Triple("ENAMAVU_BRIDGE", "Enamavu Bridge", "18-Gate Sluice • Lake & Sea"),
        Triple("MUTHUVARA_LC", "Muthuvara LC", "SH 69 • Live 8-Coach Train"),
        Triple("GURUVAYUR_TEMPLE", "Guruvayur Temple", "East Nada • 33m Flagstaff"),
        Triple("GURUVAYUR_STAND", "Guruvayur Stand", "8 Sawtooth Bays • Terminal"),
        Triple("BHARATHAPPUZHA_BRIDGES", "Nila Bridges", "SH 22 + 1902 Cochin Truss"),
        Triple("CHAVAKKAD_BEACH", "Chavakkad Beach", "Seawall (Kallidum) & Boats"),
        Triple("CHETTUVA_BRIDGE", "Chettuva Bridge", "NH 66 • Chinese Nets & Boats"),
        Triple("NATTIKA_TOLL", "Nattika Toll", "10-Lane NH 66 • Live FASTag"),
        Triple("TRIPRAYAR_CANAL", "Triprayar Canal", "Sree Rama Ghat & Meenootu"),
        Triple("KOTTAPURAM_BRIDGE", "Kottapuram NW-3", "540m High Bridge & Barge"),
        Triple("MANIKANDANAL_SIGNAL", "Manikandanal", "30s/25s/4s Signal")
    )

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(Color(0xCC06090F))
            .clickable { onClose() }
            .padding(16.dp)
            .testTag("thrissur_routes_modal"),
        contentAlignment = Alignment.Center
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth(0.90f)
                .fillMaxHeight(0.92f)
                .clip(RoundedCornerShape(20.dp))
                .background(Color(0xFF111823))
                .border(1.dp, Color(0x33FFFFFF), RoundedCornerShape(20.dp))
                .clickable(enabled = false) {}
                .padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column {
                    Text(
                        text = "THRISSUR DISTRICT — ZONES 1–5 (NH 544 • NH 66 • SH 22 • SH 69 • SH 75)",
                        color = HudAmber,
                        fontFamily = OutfitDisplayFamily,
                        fontSize = 14.sp,
                        fontWeight = FontWeight.Black,
                        letterSpacing = 0.6.sp
                    )
                    Text(
                        text = String.format(
                            Locale.US,
                            "UTM 43N (632883.20E, 1163650.18N) • %d Corridors • %.1f km • %,d Verts / %,d Quads",
                            state.roads.size,
                            totalKm,
                            totalVerts,
                            totalQuads
                        ),
                        color = HudEmerald,
                        fontSize = 10.sp,
                        fontFamily = JetBrainsMonoFamily
                    )
                }

                Box(
                    modifier = Modifier
                        .clip(RoundedCornerShape(10.dp))
                        .background(HudRed.copy(alpha = 0.2f))
                        .border(1.dp, HudRed, RoundedCornerShape(10.dp))
                        .clickable { onClose() }
                        .padding(horizontal = 14.dp, vertical = 8.dp)
                        .testTag("close_routes_modal_button")
                ) {
                    Text("CLOSE", color = HudRed, fontSize = 11.sp, fontWeight = FontWeight.Bold)
                }
            }

            LazyColumn(
                modifier = Modifier.weight(1f).fillMaxWidth(),
                verticalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                item { Text("TOWNS", color = HudCyan, fontSize = 11.sp, fontWeight = FontWeight.Bold) }
                itemsIndexed(townPresets.chunked(4)) { _, rowChunk ->
                    QuickTravelRow(rowChunk, 4, onSelectLandmark)
                }
                item { Text("LANDMARKS", color = HudCyan, fontSize = 11.sp, fontWeight = FontWeight.Bold) }
                itemsIndexed(landmarkPresets.chunked(4)) { _, rowChunk ->
                    QuickTravelRow(rowChunk, 4, onSelectLandmark)
                }
                item { VehicleAttribution(state) }
                item {
                    Text("ROADS", color = HudCyan, fontSize = 11.sp, fontWeight = FontWeight.Bold)
                }
                itemsIndexed(state.roads) { idx, road ->
                    RoadInspectorRow(road, idx == state.activeRoadIndex) { onSelectRoute(idx) }
                }
            }
        }
    }
}

@Composable
private fun QuickTravelRow(
    destinations: List<Triple<String, String, String>>,
    columns: Int,
    onSelectLandmark: (String) -> Unit
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(6.dp)
    ) {
        for ((lmId, lmTitle, lmSub) in destinations) {
            Column(
                modifier = Modifier
                    .weight(1f)
                    .clip(RoundedCornerShape(10.dp))
                    .background(Color(0xFF1A2639))
                    .border(1.dp, HudAmber.copy(alpha = 0.65f), RoundedCornerShape(10.dp))
                    .clickable { onSelectLandmark(lmId) }
                    .padding(horizontal = 6.dp, vertical = 5.dp)
                    .testTag("landmark_btn_${lmId.lowercase(Locale.ROOT)}"),
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                Text(
                    text = lmTitle,
                    color = HudAmber,
                    fontSize = 10.sp,
                    fontWeight = FontWeight.ExtraBold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Text(
                    text = lmSub,
                    color = HudTextPrimary,
                    fontSize = 8.sp,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }
        repeat(columns - destinations.size) { Spacer(Modifier.weight(1f)) }
    }
}

@Composable
private fun VehicleAttribution(state: SimUiState) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(12.dp))
            .background(Color(0xFF172336))
            .border(1.dp, HudCyan.copy(alpha = 0.5f), RoundedCornerShape(12.dp))
            .padding(horizontal = 12.dp, vertical = 6.dp)
            .testTag("hino_rm2_license_attribution_card"),
        verticalArrangement = Arrangement.spacedBy(2.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = "ACTIVE COACH: ${state.vehicleModelName.uppercase(Locale.ROOT)}",
                color = HudCyan,
                fontFamily = OutfitDisplayFamily,
                fontSize = 10.sp,
                fontWeight = FontWeight.ExtraBold,
                letterSpacing = 0.5.sp
            )
            Text(
                text = state.vehicleLicense,
                color = HudAmber,
                fontSize = 9.sp,
                fontFamily = JetBrainsMonoFamily,
                fontWeight = FontWeight.Bold
            )
        }
        Text(
            text = "3D Model Creator: ${state.vehicleCreator} • Source: ${state.vehicleSourceUrl}",
            color = HudTextPrimary,
            fontSize = 9.sp,
            fontFamily = JetBrainsMonoFamily,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
    }
}

@Composable
private fun RoadInspectorRow(road: ThrissurOsmRoad, isCurrent: Boolean, onClick: () -> Unit) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(14.dp))
            .background(if (isCurrent) HudAmber.copy(alpha = 0.16f) else Color(0xFF182232))
            .border(
                1.dp,
                if (isCurrent) HudAmber else Color(0x22FFFFFF),
                RoundedCornerShape(14.dp)
            )
            .clickable(onClick = onClick)
            .padding(horizontal = 14.dp, vertical = 10.dp)
            .testTag("route_item_${road.id.lowercase(Locale.ROOT)}"),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Icon(
                    imageVector = Icons.Default.DirectionsBus,
                    contentDescription = road.name,
                    tint = if (isCurrent) HudAmber else HudCyan,
                    modifier = Modifier.size(16.dp)
                )
                Text(
                    text = road.name,
                    color = HudTextPrimary,
                    fontSize = 13.sp,
                    fontWeight = FontWeight.Bold
                )
            }
            Spacer(modifier = Modifier.height(2.dp))
            Text(
                text = "OSM Streets: ${road.stepNames.take(5).joinToString(" → ").ifEmpty { road.id }}",
                color = HudTextMuted,
                fontSize = 10.sp,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }

        Column(horizontalAlignment = Alignment.End) {
            Text(
                text = String.format(
                    Locale.US,
                    "%.2f km • %dL • %.1fm",
                    road.realDistanceM / 1000f,
                    road.lanes,
                    road.widthM
                ),
                color = HudAmber,
                fontSize = 11.sp,
                fontFamily = JetBrainsMonoFamily,
                fontWeight = FontWeight.Bold
            )
            Text(
                text = if (isCurrent) "ACTIVE CORRIDOR" else "TAP TO DRIVE",
                color = if (isCurrent) HudEmerald else HudCyan,
                fontSize = 9.sp,
                fontWeight = FontWeight.Bold
            )
        }
    }
}
