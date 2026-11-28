package com.bharatbussim.game.ui

import android.graphics.Paint
import android.graphics.Typeface
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectTransformGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.DirectionsBus
import androidx.compose.material.icons.filled.MyLocation
import androidx.compose.material.icons.filled.Navigation
import androidx.compose.material.icons.filled.Videocam
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.bharatbussim.game.model.BusTerminalSpec
import com.bharatbussim.game.model.TerminalRoutePathfinder
import com.bharatbussim.game.ui.theme.HudAmber
import com.bharatbussim.game.ui.theme.HudCyan
import com.bharatbussim.game.ui.theme.HudEmerald
import com.bharatbussim.game.ui.theme.HudTextMuted
import com.bharatbussim.game.ui.theme.HudTextPrimary
import com.bharatbussim.game.ui.theme.JetBrainsMonoFamily
import com.bharatbussim.game.ui.theme.OutfitDisplayFamily
import com.bharatbussim.game.viewmodel.SimUiState
import java.util.Locale
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.sin

/**
 * Interactive District Map + "Bus Stands" List Panel for all 7 Thrissur District Bus Terminals.
 * Supports pan/zoom, tapping any terminal marker or list card, and direct
 * "Navigate", "Go here", and "Free camera" inspection actions.
 */
@Composable
internal fun BusTerminalsMapModal(
    state: SimUiState,
    onNavigate: (String) -> Unit,
    onGoHere: (String) -> Unit,
    onFreeCamera: (String) -> Unit,
    onClearNavigation: () -> Unit,
    onClose: () -> Unit
) {
    val terminals = state.terminals
    var selectedId by remember(state.activeNavTerminalId) {
        mutableStateOf(state.activeNavTerminalId ?: terminals.firstOrNull()?.id)
    }
    var mapCenterX by remember { mutableFloatStateOf(state.busPos.x) }
    var mapCenterZ by remember { mutableFloatStateOf(state.busPos.z) }
    var mapZoom by remember { mutableFloatStateOf(0.065f) } // px per meter base multiplier

    val selectedTerminal = remember(selectedId, terminals) {
        terminals.firstOrNull { it.id == selectedId } ?: terminals.firstOrNull()
    }

    val labelPaint = remember {
        Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = android.graphics.Color.WHITE
            textSize = 26f
            typeface = Typeface.DEFAULT_BOLD
            textAlign = Paint.Align.LEFT
        }
    }
    val subLabelPaint = remember {
        Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = android.graphics.Color.argb(235, 255, 232, 130)
            textSize = 22f
            typeface = Typeface.DEFAULT
            textAlign = Paint.Align.LEFT
        }
    }
    val pillPaint = remember {
        Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = android.graphics.Color.argb(215, 13, 21, 34)
            style = Paint.Style.FILL
        }
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(Color(0xEB090E17))
            .padding(10.dp)
            .testTag("bus_stands_map_modal")
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .clip(RoundedCornerShape(16.dp))
                .background(Color(0xF5111826))
                .border(1.2.dp, Color(0x5538BDF8), RoundedCornerShape(16.dp))
                .padding(10.dp)
        ) {
            // Top Header
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Icon(
                        imageVector = Icons.Filled.DirectionsBus,
                        contentDescription = "Bus Stands",
                        tint = HudAmber,
                        modifier = Modifier.size(22.dp)
                    )
                    Column {
                        Text(
                            text = "THRISSUR DISTRICT MAP • BUS STANDS (${terminals.size})",
                            color = HudTextPrimary,
                            fontFamily = OutfitDisplayFamily,
                            fontSize = 14.sp,
                            fontWeight = FontWeight.ExtraBold,
                            letterSpacing = 0.6.sp
                        )
                        Text(
                            text = "തൃശ്ശൂർ ജില്ലാ ബസ് സ്റ്റാൻഡുകൾ • Tap any terminal to Navigate, Go here, or Inspect",
                            color = HudTextMuted,
                            fontSize = 10.sp,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }

                Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                    if (state.activeNavTerminalId != null) {
                        Box(
                            modifier = Modifier
                                .clip(RoundedCornerShape(8.dp))
                                .background(Color(0x33EF4444))
                                .border(1.dp, Color(0x88EF4444), RoundedCornerShape(8.dp))
                                .clickable { onClearNavigation() }
                                .padding(horizontal = 10.dp, vertical = 6.dp)
                                .testTag("clear_nav_button")
                        ) {
                            Text("STOP NAV", color = Color(0xFFFCA5A5), fontSize = 10.sp, fontWeight = FontWeight.Bold)
                        }
                    }
                    Box(
                        modifier = Modifier
                            .size(36.dp)
                            .clip(CircleShape)
                            .background(Color(0x33FFFFFF))
                            .clickable(onClick = onClose)
                            .testTag("close_bus_stands_modal_button"),
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(Icons.Filled.Close, contentDescription = "Close Map", tint = Color.White, modifier = Modifier.size(18.dp))
                    }
                }
            }

            Spacer(Modifier.height(8.dp))

            // Main Split Body: Left Interactive District Map + Detail Card | Right "Bus Stands" List Panel
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .weight(1f),
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                // LEFT: Interactive Map Canvas + Selected Terminal Detail Card
                Column(
                    modifier = Modifier
                        .weight(1.35f)
                        .fillMaxHeight(),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .weight(1f)
                            .clip(RoundedCornerShape(12.dp))
                            .background(Color(0xFF0A1220))
                            .border(1.dp, Color(0x4438BDF8), RoundedCornerShape(12.dp))
                            .pointerInput(Unit) {
                                detectTransformGestures { _, pan, zoom, _ ->
                                    val newZoom = (mapZoom * zoom).coerceIn(0.025f, 0.85f)
                                    val invScale = 1f / (newZoom * density)
                                    mapCenterX -= pan.x * invScale
                                    mapCenterZ += pan.y * invScale
                                    mapZoom = newZoom
                                }
                            }
                            .pointerInput(terminals, mapCenterX, mapCenterZ, mapZoom) {
                                detectTapGestures { tapOffset ->
                                    val w = size.width.toFloat()
                                    val h = size.height.toFloat()
                                    val cx = w * 0.5f
                                    val cy = h * 0.5f
                                    val pxPerM = mapZoom * density
                                    var bestId: String? = null
                                    var bestDist = 42f * density
                                    for (t in terminals) {
                                        val sx = cx + (t.mapPosition.x - mapCenterX) * pxPerM
                                        val sy = cy - (t.mapPosition.z - mapCenterZ) * pxPerM
                                        val d = hypot(tapOffset.x - sx, tapOffset.y - sy)
                                        if (d < bestDist) {
                                            bestDist = d
                                            bestId = t.id
                                        }
                                    }
                                    if (bestId != null) {
                                        selectedId = bestId
                                    }
                                }
                            }
                            .testTag("district_interactive_map_canvas")
                    ) {
                        Canvas(modifier = Modifier.fillMaxSize()) {
                            val w = size.width
                            val h = size.height
                            val cx = w * 0.5f
                            val cy = h * 0.5f
                            val pxPerM = mapZoom * density

                            fun toScreen(wx: Float, wz: Float): Offset =
                                Offset(cx + (wx - mapCenterX) * pxPerM, cy - (wz - mapCenterZ) * pxPerM)

                            // 1. All Thrissur OSM roads
                            val roadPath = Path()
                            for (road in state.roads) {
                                val pts = road.points
                                if (pts.size < 2) continue
                                val step = if (pts.size > 40 && mapZoom < 0.14f) 3 else 1
                                val p0 = toScreen(pts[0].x, pts[0].z)
                                roadPath.moveTo(p0.x, p0.y)
                                var i = step
                                while (i < pts.size) {
                                    val ps = toScreen(pts[i].x, pts[i].z)
                                    roadPath.lineTo(ps.x, ps.y)
                                    i = if (i != pts.lastIndex && i + step >= pts.size) pts.lastIndex else i + step
                                }
                            }
                            drawPath(
                                path = roadPath,
                                color = Color(0xFF2B5B94),
                                style = Stroke(width = (2.6f * density).coerceIn(2f, 6f), cap = StrokeCap.Round, join = StrokeJoin.Round)
                            )

                            // 2. Active Navigation Route Line
                            if (state.activeNavRoutePts.size >= 2) {
                                val navPath = Path()
                                val first = toScreen(state.activeNavRoutePts[0].x, state.activeNavRoutePts[0].z)
                                navPath.moveTo(first.x, first.y)
                                for (i in 1 until state.activeNavRoutePts.size) {
                                    val pt = toScreen(state.activeNavRoutePts[i].x, state.activeNavRoutePts[i].z)
                                    navPath.lineTo(pt.x, pt.y)
                                }
                                drawPath(
                                    path = navPath,
                                    color = Color(0xFF00E5FF),
                                    style = Stroke(width = 4.2f * density, cap = StrokeCap.Round, join = StrokeJoin.Round)
                                )
                            }

                            // 3. All 7 Bus Terminal Markers (badges + bilingual labels when zoomed in)
                            val showLabels = mapZoom >= 0.055f
                            for (t in terminals) {
                                val pos = toScreen(t.mapPosition.x, t.mapPosition.z)
                                if (pos.x < -60f || pos.x > w + 60f || pos.y < -60f || pos.y > h + 60f) continue
                                val isSelected = t.id == selectedTerminal?.id
                                val isNavTarget = t.id == state.activeNavTerminalId
                                val r = if (isSelected) 11f * density else 8.5f * density
                                drawCircle(
                                    color = when {
                                        isNavTarget -> Color(0xFF00E5FF)
                                        isSelected -> HudAmber
                                        else -> Color(0xFFF59E0B)
                                    },
                                    radius = r + 2.5f * density,
                                    center = pos,
                                    alpha = if (isSelected || isNavTarget) 0.45f else 0.25f
                                )
                                drawCircle(
                                    color = if (isNavTarget) Color(0xFF0891B2) else Color(0xFF1D4ED8),
                                    radius = r,
                                    center = pos
                                )
                                drawCircle(
                                    color = if (isSelected) HudAmber else Color.White,
                                    radius = r,
                                    center = pos,
                                    style = Stroke(width = 2f * density)
                                )
                                // Crisp bus icon dot inside marker
                                drawRect(
                                    color = Color.White,
                                    topLeft = Offset(pos.x - r * 0.42f, pos.y - r * 0.35f),
                                    size = androidx.compose.ui.geometry.Size(r * 0.84f, r * 0.62f)
                                )

                                if (showLabels || isSelected) {
                                    labelPaint.textSize = 11.5f * density
                                    subLabelPaint.textSize = 9.5f * density
                                    val eng = t.englishName.removeSuffix(" Bus Stand")
                                    val mal = t.malayalamName
                                    val tw = kotlin.math.max(labelPaint.measureText(eng), subLabelPaint.measureText(mal))
                                    val lx = pos.x + r + 5f * density
                                    val ly = pos.y - 2f * density
                                    drawContext.canvas.nativeCanvas.drawRoundRect(
                                        lx - 4f * density,
                                        ly - 13f * density,
                                        lx + tw + 6f * density,
                                        ly + 13f * density,
                                        5f * density,
                                        5f * density,
                                        pillPaint
                                    )
                                    drawContext.canvas.nativeCanvas.drawText(eng, lx, ly - 1f * density, labelPaint)
                                    drawContext.canvas.nativeCanvas.drawText(mal, lx, ly + 10f * density, subLabelPaint)
                                }
                            }

                            // 4. Live Player Bus Marker (pointing along busHeadingRad)
                            val busScreen = toScreen(state.busPos.x, state.busPos.z)
                            val sinH = sin(state.busHeadingRad)
                            val cosH = cos(state.busHeadingRad)
                            val arrowLen = 11f * density
                            val tip = Offset(busScreen.x + sinH * arrowLen, busScreen.y - cosH * arrowLen)
                            val backLeft = Offset(
                                busScreen.x - sinH * arrowLen * 0.65f - cosH * arrowLen * 0.55f,
                                busScreen.y + cosH * arrowLen * 0.65f - sinH * arrowLen * 0.55f
                            )
                            val backRight = Offset(
                                busScreen.x - sinH * arrowLen * 0.65f + cosH * arrowLen * 0.55f,
                                busScreen.y + cosH * arrowLen * 0.65f + sinH * arrowLen * 0.55f
                            )
                            val busPath = Path().apply {
                                moveTo(tip.x, tip.y)
                                lineTo(backLeft.x, backLeft.y)
                                lineTo(backRight.x, backRight.y)
                                close()
                            }
                            drawPath(busPath, color = Color(0xFFFF3B30))
                        }

                        // Map Zoom & Recenter Controls
                        Column(
                            modifier = Modifier
                                .align(Alignment.TopEnd)
                                .padding(8.dp),
                            verticalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            MapControlButton("+", "map_zoom_in_button") {
                                mapZoom = (mapZoom * 1.45f).coerceIn(0.025f, 0.85f)
                            }
                            MapControlButton("−", "map_zoom_out_button") {
                                mapZoom = (mapZoom / 1.45f).coerceIn(0.025f, 0.85f)
                            }
                            MapControlButton("ALL", "map_fit_all_button") {
                                mapCenterX = -1100f
                                mapCenterZ = -1000f
                                mapZoom = 0.036f
                            }
                            MapControlButton("BUS", "map_center_bus_button") {
                                mapCenterX = state.busPos.x
                                mapCenterZ = state.busPos.z
                                mapZoom = 0.14f
                            }
                        }
                    }

                    // Selected Terminal Detail Card with "Navigate", "Go here", "Free camera"
                    if (selectedTerminal != null) {
                        val distKm = TerminalRoutePathfinder.directDistanceMeters(state.busPos, selectedTerminal) / 1000f
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(12.dp))
                                .background(Color(0xFF172235))
                                .border(1.dp, Color(0x66F59E0B), RoundedCornerShape(12.dp))
                                .padding(horizontal = 12.dp, vertical = 9.dp)
                                .testTag("selected_terminal_detail_card"),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = "${selectedTerminal.englishName}  •  ${selectedTerminal.malayalamName}",
                                    color = HudTextPrimary,
                                    fontFamily = OutfitDisplayFamily,
                                    fontSize = 13.sp,
                                    fontWeight = FontWeight.Bold,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                                Text(
                                    text = "${selectedTerminal.bays.size} Bays • ${String.format(Locale.US, "%.1f km", distKm)} • Entry: ${selectedTerminal.entryDirectionLabel}",
                                    color = HudAmber,
                                    fontSize = 10.sp,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                                Text(
                                    text = "Exit: ${selectedTerminal.exitDirectionLabel}",
                                    color = HudTextMuted,
                                    fontSize = 10.sp,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }

                            Spacer(Modifier.width(8.dp))

                            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                TerminalActionChip(
                                    label = "Navigate",
                                    bg = Color(0xFF0E7490),
                                    tag = "terminal_navigate_button"
                                ) { onNavigate(selectedTerminal.id) }
                                TerminalActionChip(
                                    label = "Go here",
                                    bg = Color(0xFF15803D),
                                    tag = "terminal_go_here_button"
                                ) { onGoHere(selectedTerminal.id) }
                                TerminalActionChip(
                                    label = "Free camera",
                                    bg = Color(0xFFB45309),
                                    tag = "terminal_free_camera_button"
                                ) { onFreeCamera(selectedTerminal.id) }
                            }
                        }
                    }
                }

                // RIGHT: Scrollable "Bus Stands" List Panel (all 7 terminals)
                Column(
                    modifier = Modifier
                        .weight(0.85f)
                        .fillMaxHeight()
                        .clip(RoundedCornerShape(12.dp))
                        .background(Color(0xFF0E1624))
                        .border(1.dp, Color(0x33FFFFFF), RoundedCornerShape(12.dp))
                        .padding(8.dp)
                        .testTag("bus_stands_list_panel")
                ) {
                    Text(
                        text = "BUS STANDS",
                        color = HudCyan,
                        fontFamily = OutfitDisplayFamily,
                        fontSize = 12.sp,
                        fontWeight = FontWeight.ExtraBold,
                        letterSpacing = 1.0.sp
                    )
                    Spacer(Modifier.height(6.dp))

                    LazyColumn(
                        verticalArrangement = Arrangement.spacedBy(6.dp),
                        modifier = Modifier.fillMaxSize()
                    ) {
                        items(terminals, key = { it.id }) { terminal ->
                            val isSel = terminal.id == selectedTerminal?.id
                            val distKm = TerminalRoutePathfinder.directDistanceMeters(state.busPos, terminal) / 1000f
                            Column(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clip(RoundedCornerShape(10.dp))
                                    .background(if (isSel) Color(0xFF1E2D45) else Color(0xFF141E2F))
                                    .border(
                                        width = if (isSel) 1.3.dp else 0.8.dp,
                                        color = if (isSel) HudAmber else Color(0x28FFFFFF),
                                        shape = RoundedCornerShape(10.dp)
                                    )
                                    .clickable {
                                        selectedId = terminal.id
                                        mapCenterX = terminal.mapPosition.x
                                        mapCenterZ = terminal.mapPosition.z
                                        mapZoom = 0.22f
                                    }
                                    .padding(8.dp)
                                    .testTag("bus_stand_item_${terminal.id}")
                            ) {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Text(
                                        text = terminal.englishName,
                                        color = HudTextPrimary,
                                        fontFamily = OutfitDisplayFamily,
                                        fontSize = 12.sp,
                                        fontWeight = FontWeight.Bold,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                        modifier = Modifier.weight(1f)
                                    )
                                    Text(
                                        text = String.format(Locale.US, "%.1f km", distKm),
                                        color = HudEmerald,
                                        fontFamily = JetBrainsMonoFamily,
                                        fontSize = 10.sp,
                                        fontWeight = FontWeight.Bold
                                    )
                                }
                                Text(
                                    text = "${terminal.malayalamName} • ${terminal.bays.size} Bays",
                                    color = HudAmber,
                                    fontSize = 10.sp,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                                Spacer(Modifier.height(5.dp))
                                Row(horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                                    MiniActionChip("Navigate", Color(0xFF0E7490), "list_nav_${terminal.id}") {
                                        onNavigate(terminal.id)
                                    }
                                    MiniActionChip("Go here", Color(0xFF15803D), "list_go_${terminal.id}") {
                                        onGoHere(terminal.id)
                                    }
                                    MiniActionChip("Free cam", Color(0xFFB45309), "list_cam_${terminal.id}") {
                                        onFreeCamera(terminal.id)
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

/**
 * Full-screen interactive 360° Free Camera Inspection HUD when inspecting a Bus Terminal.
 */
@Composable
internal fun TerminalFreeCameraOverlay(
    terminal: BusTerminalSpec?,
    onOrbitDelta: (yawDeg: Float, pitchDeg: Float, distDeltaM: Float) -> Unit,
    onGoHere: (String) -> Unit,
    onExitFreeCam: () -> Unit
) {
    Box(
        modifier = Modifier
            .fillMaxSize()
            .pointerInput(Unit) {
                detectTransformGestures { _, pan, zoom, _ ->
                    val yawDelta = pan.x * 0.28f
                    val pitchDelta = pan.y * 0.20f
                    val distDelta = (1f - zoom) * 40f
                    onOrbitDelta(yawDelta, pitchDelta, distDelta)
                }
            }
            .testTag("terminal_free_camera_overlay")
    ) {
        // Top inspection banner
        Row(
            modifier = Modifier
                .align(Alignment.TopCenter)
                .padding(top = 8.dp)
                .clip(RoundedCornerShape(14.dp))
                .background(Color(0xDE101826))
                .border(1.2.dp, HudAmber, RoundedCornerShape(14.dp))
                .padding(horizontal = 14.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Icon(Icons.Filled.Videocam, contentDescription = "Free Camera", tint = HudAmber, modifier = Modifier.size(20.dp))
            Column {
                Text(
                    text = terminal?.let { "${it.englishName}  •  ${it.malayalamName}" } ?: "FREE CAMERA INSPECTION",
                    color = HudTextPrimary,
                    fontFamily = OutfitDisplayFamily,
                    fontSize = 13.sp,
                    fontWeight = FontWeight.ExtraBold
                )
                Text(
                    text = "Drag to Orbit 360° • Pinch or +/- to Zoom",
                    color = HudTextMuted,
                    fontSize = 10.sp
                )
            }
            if (terminal != null) {
                TerminalActionChip("Go here", Color(0xFF15803D), "freecam_go_here_button") {
                    onGoHere(terminal.id)
                }
            }
            TerminalActionChip("Exit Free Cam", Color(0xFFB91C1C), "exit_free_camera_button") {
                onExitFreeCam()
            }
        }

        // Bottom-right Zoom +/- controls for single-finger / mouse inspection
        Row(
            modifier = Modifier
                .align(Alignment.BottomEnd)
                .padding(14.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            MapControlButton("+", "freecam_zoom_in") { onOrbitDelta(0f, 0f, -12f) }
            MapControlButton("−", "freecam_zoom_out") { onOrbitDelta(0f, 0f, 12f) }
            MapControlButton("↻", "freecam_rotate_step") { onOrbitDelta(45f, 0f, 0f) }
        }
    }
}

@Composable
private fun MapControlButton(label: String, tag: String, onClick: () -> Unit) {
    Box(
        modifier = Modifier
            .size(width = 36.dp, height = 32.dp)
            .clip(RoundedCornerShape(8.dp))
            .background(Color(0xDD1A2436))
            .border(1.dp, Color(0x66FFFFFF), RoundedCornerShape(8.dp))
            .clickable(onClick = onClick)
            .testTag(tag),
        contentAlignment = Alignment.Center
    ) {
        Text(label, color = Color.White, fontSize = 11.sp, fontWeight = FontWeight.ExtraBold)
    }
}

@Composable
private fun TerminalActionChip(label: String, bg: Color, tag: String, onClick: () -> Unit) {
    Box(
        modifier = Modifier
            .clip(RoundedCornerShape(8.dp))
            .background(bg)
            .clickable(onClick = onClick)
            .padding(horizontal = 10.dp, vertical = 7.dp)
            .testTag(tag),
        contentAlignment = Alignment.Center
    ) {
        Text(label, color = Color.White, fontFamily = OutfitDisplayFamily, fontSize = 11.sp, fontWeight = FontWeight.Bold)
    }
}

@Composable
private fun MiniActionChip(label: String, bg: Color, tag: String, onClick: () -> Unit) {
    Box(
        modifier = Modifier
            .clip(RoundedCornerShape(6.dp))
            .background(bg)
            .clickable(onClick = onClick)
            .padding(horizontal = 7.dp, vertical = 4.dp)
            .testTag(tag),
        contentAlignment = Alignment.Center
    ) {
        Text(label, color = Color.White, fontSize = 9.5.sp, fontWeight = FontWeight.Bold)
    }
}
