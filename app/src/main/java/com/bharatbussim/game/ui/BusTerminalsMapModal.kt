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
import androidx.compose.material.icons.filled.LocationCity
import androidx.compose.material.icons.filled.Place
import androidx.compose.material.icons.filled.Videocam
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import com.bharatbussim.game.model.BusTerminalRegistry
import com.bharatbussim.game.model.TerminalRoutePathfinder.Approach
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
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
import com.bharatbussim.game.scenery.KeralaTownStreet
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

internal enum class MapPlaceCategory { ALL, STANDS, TOWNS, PLACES }

private data class MapPlacePin(
    val id: String,
    val title: String,
    val subtitle: String,
    val wx: Float,
    val wz: Float,
    val isTown: Boolean,
    val viewOnly: Boolean = false
)

private fun buildMapPlacePins(includeGhats: Boolean, includePalakkad: Boolean = false): List<MapPlacePin> {
    val towns = KeralaTownStreet.entries.map {
        MapPlacePin(
            id = it.mapId,
            title = it.mapName,
            subtitle = "Town • ${it.mapDescription}",
            wx = it.targetX,
            wz = it.targetZ,
            isTown = true
        )
    }
    val landmarks = listOf(
        MapPlacePin("PALIYEKKARA_TOLL", "Paliyekkara Toll Plaza", "Toll • 12-Lane NH 544 FASTag", 996.8f, -1768.0f, false),
        MapPlacePin("NATTIKA_TOLL", "Nattika Toll Plaza", "Toll • 10-Lane NH 66 FASTag", Zone5Nh66CoastalRenderer.NATTIKA_CENTER_X, Zone5Nh66CoastalRenderer.NATTIKA_CENTER_Z, false),
        MapPlacePin("KURUMALI_BRIDGE", "Kurumali River Bridge", "Bridge • NH 544 Puthukkad (140m)", Zone3Nh544SouthRenderer.KURUMALI_CENTER_X, -2148.0f, false),
        MapPlacePin("CHALAKUDY_BRIDGE", "Chalakudy River Bridge", "Bridge • NH 544 (280m Span)", Zone3Nh544SouthRenderer.CHALAKUDY_CENTER_X, -4870.0f, false),
        MapPlacePin("ENAMAVU_BRIDGE", "Enamavu Sluice Bridge", "Bridge • SH 75 18-Gate Barrage", -1548.0f, Zone4KoleRailHeritageRenderer.ENAMAVU_CENTER_Z, false),
        MapPlacePin("BHARATHAPPUZHA_BRIDGES", "Bharathappuzha Nila Bridges", "Bridge • SH 22 & 1902 Steel Truss", Zone4KoleRailHeritageRenderer.BHARATHAPPUZHA_CENTER_X, 2622.0f, false),
        MapPlacePin("CHETTUVA_BRIDGE", "Chettuva Backwaters Bridge", "Bridge • NH 66 (360m Span)", Zone5Nh66CoastalRenderer.CHETTUVA_CENTER_X, 378.0f, false),
        MapPlacePin("TRIPRAYAR_CANAL", "Triprayar Canoli Canal Bridge", "Bridge • NH 66 & Sree Rama Ghat", Zone5Nh66CoastalRenderer.CANOLI_CENTER_X, -2572.0f, false),
        MapPlacePin("KOTTAPURAM_BRIDGE", "Kottapuram NW-3 Bridge", "Bridge • NH 66 High-Clearance (540m)", Zone5Nh66CoastalRenderer.KOTTAPURAM_CENTER_X, -3805.0f, false),
        MapPlacePin("OLLUR_ROB", "Ollur Railway Overbridge", "ROB • NH 544 25kV Rail Crossing", Zone3Nh544SouthRenderer.ollurRobCenterXAt(-1362.0f), -1362.0f, false),
        MapPlacePin("WADAKKANCHERY_ROB", "Wadakkanchery ROB", "ROB • SH 22 2-Track Railway Bridge", 92.0f, 1605.0f, false),
        MapPlacePin("KUTHIRAN_TUNNEL", "Kuthiran Twin Tunnel", "Tunnel • NH 544 6-Lane Western Ghats", 2062.0f, 1163.5f, false),
        MapPlacePin("MANNUTHY_FLYOVER", "Mannuthy 4-Way Flyover", "Interchange • NH 544 Junction", 1053.5f, 142.0f, false),
        MapPlacePin("THRISSUR_RAILWAY_TCR", "Thrissur Railway Station", "Station • TCR Heritage Courtyard", -86.5f, -125.0f, false),
        MapPlacePin("SHORANUR_STATION", "Shoranur Junction (SRR)", "Station • 2-Track Rail Interchange", 70.0f, 3235.0f, false),
        MapPlacePin("SWARAJ_ROUND", "Swaraj Round & Vadakkumnathan", "Landmark • 15m Ring & Maidan", 3.1f, -48.0f, false),
        MapPlacePin("PUTHANPALLY_BASILICA", "Puthanpally Basilica", "Landmark • Twin Indo-Gothic Towers", 98.0f, -74.5f, false),
        MapPlacePin("GURUVAYUR_TEMPLE", "Guruvayur Sree Krishna Temple", "Landmark • East Nada Gopuram", -2660.0f, 1260.0f, false),
        MapPlacePin("PEECHI_DAM", "Peechi Dam & Spillway", "Landmark • Botanical Gardens & Dam", 3385.5f, 119.8f, false),
        MapPlacePin("KOLE_WETLANDS", "Thrissur Kole Wetlands", "Place • SH 75 Paddy Embankment", -1340.0f, 134.0f, false),
        MapPlacePin("MUTHUVARA_LC", "Muthuvara Level Crossing", "Rail LC-14 • SH 69 Live Crossing", Zone4KoleRailHeritageRenderer.MUTHUVARA_LC_X, Zone4KoleRailHeritageRenderer.MUTHUVARA_LC_Z, false),
        MapPlacePin("CHAVAKKAD_BEACH", "Chavakkad Beach & Seawall", "Place • Coastal Drive & Lighthouse", -4500.0f, 1132.0f, false),
        MapPlacePin("MANIKANDANAL_SIGNAL", "Manikandanal Junction", "Signal • Swaraj Round South", 21.5f, -72.0f, false)
    )
    val result = ArrayList<MapPlacePin>(towns.size + landmarks.size + 20)
    result.addAll(towns)
    result.addAll(landmarks)
    if (includeGhats) {
        result.addAll(listOf(
            MapPlacePin("GHAT_ANGAMALY_TOWN", "Angamaly Town", "NH 544 • Cinema and retail street", 3551f, -7412f, true, false),
            MapPlacePin("GHAT_MUNNAR_TOWN", "Munnar Town", "Town centre • Shops and food court", 26389f, -8671f, true, false),
            MapPlacePin("GHAT_LOWER_VIEW", "Lower valley pavilion", "Scenic overlook • Public road", 22740.1f, -11555.6f, false, false),
            MapPlacePin("GHAT_TEA_HOUSE", "Hill Tea House", "Tea garden terrace • Public road", 25941.1f, -10453.9f, false, false),
            MapPlacePin("GHAT_UPPER_VIEW", "Upper valley pavilion", "Munnar approach • Public road", 26380.4f, -9306.3f, false, false),
            MapPlacePin("GHAT_PERIYAR", "Neriamangalam Bridge", "Periyar crossing • Drive through", 12344f, -10314f, false, false),
            MapPlacePin("GHAT_CHEEYAPPARA", "Cheeyappara Waterfalls", "Roadside cascade • Public road", 14920.5f, -10407.2f, false, false),
            MapPlacePin("GHAT_VALARA", "Valara Waterfalls", "Valley cascade • Public road", 15440.1f, -10775.7f, false, false),
            MapPlacePin("GHAT_PALLIVASAL", "Pallivasal tea country", "Estate views • Public road", 25922f, -10384.9f, false, false)
        ))
    }
    if (includePalakkad) {
        result.addAll(listOf(
            MapPlacePin("PKD_OTTAPALAM_TOWN", "Ottapalam Town", "Bharathapuzha • Municipal stand", 2445f, 3568f, true, false),
            MapPlacePin("PKD_THIRUVILWAMALA_TOWN", "Thiruvilwamala Town", "SH 77 • Temple town & crossroads", 3510f, 2508f, true, false),
            MapPlacePin("PKD_CHELAKKARA_TOWN", "Chelakkara Town", "SH 74 • Wadakkanchery – Pazhayannur corridor", 1628f, 1829f, true, false),
            MapPlacePin("PKD_PALAKKAD_TOWN", "Palakkad Town", "District HQ • Shoranur Rd & TB Rd", 8390f, 3482f, true, false),
            MapPlacePin("PKD_MAYANNUR_BRIDGE", "Mayannur Bridge", "Bharathapuzha • Mayannur – Ottapalam – Palakkad", 2577.5f, 3482.1f, false, false),
            MapPlacePin("PKD_VADAKKENCHERY", "Vadakkenchery", "NH 544 • Kuthiran – Palakkad corridor", 5243.5f, 743.4f, true, false),
            MapPlacePin("PKD_ALATHUR", "Alathur", "NH 544 • Palakkad highway", 6126.7f, 877.0f, true, false),
            MapPlacePin("PKD_KUZHALMANNAM", "Kuzhalmannam", "NH 544 • Palakkad highway", 7284.3f, 2341.0f, true, false),
            MapPlacePin("PKD_KANNADI", "Kannadi", "NH 544 • Palakkad approach", 8056.0f, 2820.6f, true, false)
        ))
    }
    return result
}

/**
 * Interactive District Map + Clickable Categorized Fast-Travel Directory:
 *  - Bus Stands (Navigate, Go here, Free camera)
 *  - Towns (All playable district towns -> click or Go here to fast-forward)
 *  - Places (Bridges, Tolls, Tunnels, ROBs, Railway Stations, Temples -> click or Go here to fast-forward)
 */
@Composable
internal fun BusTerminalsMapModal(
    state: SimUiState,
    onNavigate: (String, Approach?) -> Unit,
    onGoHere: (String) -> Unit,
    onFreeCamera: (String) -> Unit,
    onClearNavigation: () -> Unit,
    onSelectLandmark: (String) -> Unit = {},
    onClose: () -> Unit
) {
    val terminals = state.terminals
    val placePins = remember(state.roads) {
        buildMapPlacePins(
            state.roads.any { it.id == "ROAD_GHAT_NH85" },
            state.roads.any { it.id.startsWith("ROAD_PALAKKAD_") }
        )
    }
    val origin = BusTerminalRegistry.findTerminalContainingPlot(state.busPos.x, state.busPos.z)?.id
    val legacyStart = state.busPos.x < 200f || state.busPos.z < 1450f
    fun choices(target: BusTerminalSpec): List<Approach> {
        val other = when {
            target.id == BusTerminalRegistry.ID_PALAKKAD -> origin
            origin == BusTerminalRegistry.ID_PALAKKAD -> target.id
            else -> return emptyList()
        }
        return when {
            other == BusTerminalRegistry.ID_THIRUVILWAMALA || other == BusTerminalRegistry.ID_OTTAPALAM || other == BusTerminalRegistry.ID_PALAKKAD -> emptyList()
            legacyStart || origin == BusTerminalRegistry.ID_PALAKKAD -> Approach.entries
            else -> emptyList()
        }
    }
    @Composable
    fun NavigationAction(target: BusTerminalSpec, mini: Boolean) {
        var open by remember(target.id) { mutableStateOf(false) }
        val routes = choices(target)
        val select = { if (routes.isEmpty()) onNavigate(target.id, null) else open = true }
        Box {
            if (mini) MiniActionChip("Navigate", Color(0xFF0E7490), "list_nav_${target.id}", select)
            else TerminalActionChip("Navigate", Color(0xFF0E7490), "terminal_navigate_button", select)
            DropdownMenu(expanded = open, onDismissRequest = { open = false }) {
                DropdownMenuItem(text = { Text("Shortest route") }, onClick = {
                    open = false
                    onNavigate(target.id, null)
                })
                for (route in routes) {
                    val label = if (route == Approach.CHELAKKARA && routes.size == 2) "Mayannur Bridge" else route.label
                    DropdownMenuItem(text = { Text("Via $label") }, onClick = {
                        open = false
                        onNavigate(target.id, route)
                    })
                }
            }
        }
    }
    val densityScale = LocalDensity.current.density
    var fitScale by remember { mutableFloatStateOf(.01f) }
    val bounds = remember(state.roads) {
        val points = state.roads.flatMap { it.points }
        if (points.isEmpty()) floatArrayOf(-5000f, 4000f, -5400f, 3300f)
        else floatArrayOf(points.minOf { it.x }, points.maxOf { it.x }, points.minOf { it.z }, points.maxOf { it.z })
    }
    val townPins = remember(placePins) { placePins.filter { it.isTown } }
    val landmarkPins = remember(placePins) { placePins.filter { !it.isTown } }

    var activeCategory by remember { mutableStateOf(MapPlaceCategory.ALL) }
    var selectedTerminalId by remember(state.activeNavTerminalId) {
        mutableStateOf(state.activeNavTerminalId ?: terminals.firstOrNull()?.id)
    }
    var selectedPlaceId by remember { mutableStateOf<String?>(null) }

    var mapCenterX by remember { mutableFloatStateOf(state.busPos.x) }
    var mapCenterZ by remember { mutableFloatStateOf(state.busPos.z) }
    var mapZoom by remember { mutableFloatStateOf(0.065f) }

    val selectedTerminal = remember(selectedTerminalId, terminals) {
        if (selectedTerminalId == null) null else terminals.firstOrNull { it.id == selectedTerminalId }
    }
    val selectedPlace = remember(selectedPlaceId, placePins) {
        if (selectedPlaceId == null) null else placePins.firstOrNull { it.id == selectedPlaceId }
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
                        contentDescription = "Thrissur Map",
                        tint = HudAmber,
                        modifier = Modifier.size(22.dp)
                    )
                    Column {
                        Text(
                            text = "KERALA MAP • ${terminals.size} STANDS • ${townPins.size} TOWNS • ${landmarkPins.size} PLACES",
                            color = HudTextPrimary,
                            fontFamily = OutfitDisplayFamily,
                            fontSize = 13.5.sp,
                            fontWeight = FontWeight.ExtraBold,
                            letterSpacing = 0.5.sp
                        )
                        Text(
                            text = "Map data © OpenStreetMap contributors • ODbL 1.0 • Terrain from Copernicus DEM GLO-30",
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

            // Main Split Body: Left Interactive District Map + Detail Card | Right Clickable Sections Panel
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .weight(1f),
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                // LEFT: Interactive Map Canvas + Selected Place/Terminal Detail Card
                Column(
                    modifier = Modifier
                        .weight(1.32f)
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
                            .onSizeChanged {
                                fitScale = .88f * minOf(it.width / (bounds[1]-bounds[0]).coerceAtLeast(1f),
                                    it.height / (bounds[3]-bounds[2]).coerceAtLeast(1f)) / densityScale
                            }
                            .pointerInput(Unit) {
                                detectTransformGestures { _, pan, zoom, _ ->
                                    val newZoom = (mapZoom * zoom).coerceIn(0.002f, 0.85f)
                                    val invScale = 1f / (newZoom * density)
                                    mapCenterX -= pan.x * invScale
                                    mapCenterZ += pan.y * invScale
                                    mapZoom = newZoom
                                }
                            }
                            .pointerInput(terminals, placePins, mapCenterX, mapCenterZ, mapZoom) {
                                detectTapGestures { tapOffset ->
                                    val w = size.width.toFloat()
                                    val h = size.height.toFloat()
                                    val cx = w * 0.5f
                                    val cy = h * 0.5f
                                    val pxPerM = mapZoom * density
                                    var bestDist = 38f * density
                                    var hitTermId: String? = null
                                    var hitPlaceId: String? = null
                                    for (t in terminals) {
                                        val sx = cx + (t.mapPosition.x - mapCenterX) * pxPerM
                                        val sy = cy - (t.mapPosition.z - mapCenterZ) * pxPerM
                                        val d = hypot(tapOffset.x - sx, tapOffset.y - sy)
                                        if (d < bestDist) {
                                            bestDist = d
                                            hitTermId = t.id
                                            hitPlaceId = null
                                        }
                                    }
                                    for (p in placePins) {
                                        val sx = cx + (p.wx - mapCenterX) * pxPerM
                                        val sy = cy - (p.wz - mapCenterZ) * pxPerM
                                        val d = hypot(tapOffset.x - sx, tapOffset.y - sy)
                                        if (d < bestDist) {
                                            bestDist = d
                                            hitPlaceId = p.id
                                            hitTermId = null
                                        }
                                    }
                                    if (hitTermId != null) {
                                        selectedTerminalId = hitTermId
                                        selectedPlaceId = null
                                    } else if (hitPlaceId != null) {
                                        selectedPlaceId = hitPlaceId
                                        selectedTerminalId = null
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

                            val showPlaceLabels = mapZoom >= 0.085f
                            // 3A. Towns & Landmarks markers (emerald diamonds for towns, cyan squares for bridges/tolls/places)
                            for (pin in placePins) {
                                if (activeCategory == MapPlaceCategory.STANDS) continue
                                if (activeCategory == MapPlaceCategory.TOWNS && !pin.isTown) continue
                                if (activeCategory == MapPlaceCategory.PLACES && pin.isTown) continue
                                val pos = toScreen(pin.wx, pin.wz)
                                if (pos.x < -50f || pos.x > w + 50f || pos.y < -50f || pos.y > h + 50f) continue
                                val isSel = pin.id == selectedPlaceId
                                val sz = if (isSel) 9.5f * density else if (pin.isTown) 6.5f * density else 5.2f * density
                                if (pin.isTown) {
                                    val dPath = Path().apply {
                                        moveTo(pos.x, pos.y - sz)
                                        lineTo(pos.x + sz, pos.y)
                                        lineTo(pos.x, pos.y + sz)
                                        lineTo(pos.x - sz, pos.y)
                                        close()
                                    }
                                    drawPath(dPath, color = if (isSel) HudAmber else Color(0xFF10B981))
                                    drawPath(dPath, color = Color.White, style = Stroke(width = 1.4f * density))
                                } else {
                                    drawRect(
                                        color = if (isSel) HudAmber else Color(0xFF06B6D4),
                                        topLeft = Offset(pos.x - sz, pos.y - sz),
                                        size = androidx.compose.ui.geometry.Size(sz * 2f, sz * 2f)
                                    )
                                    drawRect(
                                        color = Color.White,
                                        topLeft = Offset(pos.x - sz, pos.y - sz),
                                        size = androidx.compose.ui.geometry.Size(sz * 2f, sz * 2f),
                                        style = Stroke(width = 1.2f * density)
                                    )
                                }
                                if ((pin.isTown && mapZoom >= 0.038f) || showPlaceLabels || isSel) {
                                    labelPaint.textSize = 10f * density
                                    val tw = labelPaint.measureText(pin.title)
                                    val lx = pos.x + sz + 4f * density
                                    val ly = pos.y + 3f * density
                                    drawContext.canvas.nativeCanvas.drawRoundRect(
                                        lx - 3f * density,
                                        ly - 10f * density,
                                        lx + tw + 5f * density,
                                        ly + 4f * density,
                                        4f * density,
                                        4f * density,
                                        pillPaint
                                    )
                                    drawContext.canvas.nativeCanvas.drawText(pin.title, lx, ly, labelPaint)
                                }
                            }

                            // 3B. All 7 Bus Terminal Markers
                            val showLabels = mapZoom >= 0.055f
                            for (t in terminals) {
                                val pos = toScreen(t.mapPosition.x, t.mapPosition.z)
                                if (pos.x < -60f || pos.x > w + 60f || pos.y < -60f || pos.y > h + 60f) continue
                                val isSelected = t.id == selectedTerminalId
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

                            // 4. Live Player Bus Marker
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
                                mapZoom = (mapZoom * 1.45f).coerceIn(0.002f, 0.85f)
                            }
                            MapControlButton("−", "map_zoom_out_button") {
                                mapZoom = (mapZoom / 1.45f).coerceIn(0.002f, 0.85f)
                            }
                            MapControlButton("ALL", "map_fit_all_button") {
                                mapCenterX = (bounds[0]+bounds[1])*.5f
                                mapCenterZ = (bounds[2]+bounds[3])*.5f
                                mapZoom = fitScale.coerceIn(.002f,.85f)
                            }
                            MapControlButton("BUS", "map_center_bus_button") {
                                mapCenterX = state.busPos.x
                                mapCenterZ = state.busPos.z
                                mapZoom = 0.14f
                            }
                        }
                    }

                    // Selected Terminal OR Place Detail Card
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
                                NavigationAction(selectedTerminal, false)
                                TerminalActionChip("Go here", Color(0xFF15803D), "terminal_go_here_button") {
                                    onGoHere(selectedTerminal.id)
                                }
                                TerminalActionChip("Free camera", Color(0xFFB45309), "terminal_free_camera_button") {
                                    onFreeCamera(selectedTerminal.id)
                                }
                            }
                        }
                    } else if (selectedPlace != null) {
                        val distKm = hypot(selectedPlace.wx - state.busPos.x, selectedPlace.wz - state.busPos.z) / 1000f
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(12.dp))
                                .background(Color(0xFF172235))
                                .border(1.dp, Color(0x6606B6D4), RoundedCornerShape(12.dp))
                                .padding(horizontal = 12.dp, vertical = 9.dp)
                                .testTag("selected_place_detail_card"),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = selectedPlace.title,
                                    color = HudTextPrimary,
                                    fontFamily = OutfitDisplayFamily,
                                    fontSize = 13.sp,
                                    fontWeight = FontWeight.Bold,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                                Text(
                                    text = "${selectedPlace.subtitle} • ${String.format(Locale.US, "%.1f km", distKm)} away",
                                    color = if (selectedPlace.isTown) HudEmerald else HudCyan,
                                    fontSize = 10.5.sp,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                            Spacer(Modifier.width(8.dp))
                            if (!selectedPlace.viewOnly) TerminalActionChip("Go here (Fast Forward)", Color(0xFF15803D), "place_go_here_button") {
                                onSelectLandmark(selectedPlace.id)
                            }
                        }
                    }
                }

                // RIGHT: Categorized Clickable Directory (Bus Stands, Towns, Bridges & Tolls)
                Column(
                    modifier = Modifier
                        .weight(0.92f)
                        .fillMaxHeight()
                        .clip(RoundedCornerShape(12.dp))
                        .background(Color(0xFF0E1624))
                        .border(1.dp, Color(0x33FFFFFF), RoundedCornerShape(12.dp))
                        .padding(8.dp)
                        .testTag("bus_stands_list_panel")
                ) {
                    // Section Filter Bar
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        CategoryFilterTab("All", activeCategory == MapPlaceCategory.ALL) { activeCategory = MapPlaceCategory.ALL }
                        CategoryFilterTab("Stands", activeCategory == MapPlaceCategory.STANDS) { activeCategory = MapPlaceCategory.STANDS }
                        CategoryFilterTab("Towns", activeCategory == MapPlaceCategory.TOWNS) { activeCategory = MapPlaceCategory.TOWNS }
                        CategoryFilterTab("Places", activeCategory == MapPlaceCategory.PLACES) { activeCategory = MapPlaceCategory.PLACES }
                    }

                    Spacer(Modifier.height(6.dp))

                    LazyColumn(
                        verticalArrangement = Arrangement.spacedBy(6.dp),
                        modifier = Modifier.fillMaxSize()
                    ) {
                        if (activeCategory == MapPlaceCategory.ALL || activeCategory == MapPlaceCategory.STANDS) {
                            item(key = "hdr_stands") {
                                SectionHeaderRow(
                                    icon = Icons.Filled.DirectionsBus,
                                    title = "BUS STANDS (${terminals.size})",
                                    accent = HudAmber
                                )
                            }
                            items(terminals, key = { "stand_${it.id}" }) { terminal ->
                                val isSel = terminal.id == selectedTerminalId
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
                                            selectedTerminalId = terminal.id
                                            selectedPlaceId = null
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
                                        NavigationAction(terminal, true)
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

                        if (activeCategory == MapPlaceCategory.ALL || activeCategory == MapPlaceCategory.TOWNS) {
                            item(key = "hdr_towns") {
                                SectionHeaderRow(
                                    icon = Icons.Filled.LocationCity,
                                    title = "TOWNS (${townPins.size})",
                                    accent = HudEmerald
                                )
                            }
                            items(townPins, key = { "town_${it.id}" }) { town ->
                                PlaceDirectoryCard(
                                    pin = town,
                                    isSelected = town.id == selectedPlaceId,
                                    busX = state.busPos.x,
                                    busZ = state.busPos.z,
                                    accent = HudEmerald,
                                    onFocus = {
                                        selectedPlaceId = town.id
                                        selectedTerminalId = null
                                        mapCenterX = town.wx
                                        mapCenterZ = town.wz
                                        mapZoom = 0.16f
                                    },
                                    onFastForward = { onSelectLandmark(town.id) }
                                )
                            }
                        }

                        if (activeCategory == MapPlaceCategory.ALL || activeCategory == MapPlaceCategory.PLACES) {
                            item(key = "hdr_places") {
                                SectionHeaderRow(
                                    icon = Icons.Filled.Place,
                                    title = "BRIDGES, TOLLS & PLACES (${landmarkPins.size})",
                                    accent = HudCyan
                                )
                            }
                            items(landmarkPins, key = { "place_${it.id}" }) { place ->
                                PlaceDirectoryCard(
                                    pin = place,
                                    isSelected = place.id == selectedPlaceId,
                                    busX = state.busPos.x,
                                    busZ = state.busPos.z,
                                    accent = HudCyan,
                                    onFocus = {
                                        selectedPlaceId = place.id
                                        selectedTerminalId = null
                                        mapCenterX = place.wx
                                        mapCenterZ = place.wz
                                        mapZoom = 0.18f
                                    },
                                    onFastForward = { onSelectLandmark(place.id) }
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun CategoryFilterTab(label: String, selected: Boolean, onClick: () -> Unit) {
    Box(
        modifier = Modifier
            .clip(RoundedCornerShape(7.dp))
            .background(if (selected) Color(0xFF1D4ED8) else Color(0xFF141E2F))
            .border(1.dp, if (selected) Color(0xFF60A5FA) else Color(0x28FFFFFF), RoundedCornerShape(7.dp))
            .clickable(onClick = onClick)
            .padding(horizontal = 8.dp, vertical = 5.dp),
        contentAlignment = Alignment.Center
    ) {
        Text(
            text = label,
            color = if (selected) Color.White else HudTextMuted,
            fontFamily = OutfitDisplayFamily,
            fontSize = 10.5.sp,
            fontWeight = FontWeight.Bold
        )
    }
}

@Composable
private fun SectionHeaderRow(
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    title: String,
    accent: Color
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(top = 4.dp, bottom = 2.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(5.dp)
    ) {
        Icon(icon, contentDescription = title, tint = accent, modifier = Modifier.size(14.dp))
        Text(
            text = title,
            color = accent,
            fontFamily = OutfitDisplayFamily,
            fontSize = 11.sp,
            fontWeight = FontWeight.ExtraBold,
            letterSpacing = 0.8.sp
        )
    }
}

@Composable
private fun PlaceDirectoryCard(
    pin: MapPlacePin,
    isSelected: Boolean,
    busX: Float,
    busZ: Float,
    accent: Color,
    onFocus: () -> Unit,
    onFastForward: () -> Unit
) {
    val distKm = hypot(pin.wx - busX, pin.wz - busZ) / 1000f
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(9.dp))
            .background(if (isSelected) Color(0xFF1E2D45) else Color(0xFF141E2F))
            .border(
                width = if (isSelected) 1.3.dp else 0.8.dp,
                color = if (isSelected) HudAmber else Color(0x26FFFFFF),
                shape = RoundedCornerShape(9.dp)
            )
            .clickable(onClick = onFocus)
            .padding(horizontal = 8.dp, vertical = 7.dp)
            .testTag("map_place_${pin.id}"),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = pin.title,
                color = HudTextPrimary,
                fontFamily = OutfitDisplayFamily,
                fontSize = 11.5.sp,
                fontWeight = FontWeight.Bold,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            Text(
                text = "${pin.subtitle} • ${String.format(Locale.US, "%.1f km", distKm)}",
                color = accent,
                fontSize = 9.5.sp,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
        Spacer(Modifier.width(6.dp))
        if (!pin.viewOnly) MiniActionChip("Go here", Color(0xFF15803D), "place_go_${pin.id}", onClick = onFastForward)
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
