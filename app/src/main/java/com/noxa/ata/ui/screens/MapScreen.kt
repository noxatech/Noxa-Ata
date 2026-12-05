package com.noxa.ata.ui.screens

import android.content.Context
import android.graphics.drawable.GradientDrawable
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AddLocationAlt
import androidx.compose.material.icons.filled.MyLocation
import androidx.compose.material3.FloatingActionButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import com.noxa.ata.ui.NoxaUiState
import com.noxa.ata.ui.NoxaViewModel
import com.noxa.ata.ui.theme.NoxaThemeTokens
import org.osmdroid.config.Configuration
import org.osmdroid.tileprovider.tilesource.TileSourceFactory
import org.osmdroid.tileprovider.tilesource.XYTileSource
import org.osmdroid.util.GeoPoint
import org.osmdroid.views.CustomZoomButtonsController
import org.osmdroid.views.MapView
import org.osmdroid.views.overlay.Marker
import org.osmdroid.views.overlay.Polygon
import org.osmdroid.views.overlay.Polyline
import java.io.File

private enum class BasemapOption(val label: String) {
    STANDARD("OSM Standart"),
    TOPO("OpenTopoMap"),
    HUMANITARIAN("OSM HOT")
}

private val topoTileSource = XYTileSource(
    "OpenTopoMap",
    1,
    17,
    256,
    ".png",
    arrayOf("https://a.tile.opentopomap.org/", "https://b.tile.opentopomap.org/"),
    "© OpenTopoMap (CC-BY-SA)"
)

private val hotTileSource = XYTileSource(
    "OSM-HOT",
    0,
    19,
    256,
    ".png",
    arrayOf("https://a.tile.openstreetmap.fr/hot/", "https://b.tile.openstreetmap.fr/hot/"),
    "© OpenStreetMap contributors, HOT"
)

private var osmdroidConfigured = false

private fun configureOsmdroid(context: Context) {
    if (osmdroidConfigured) return
    osmdroidConfigured = true
    val config = Configuration.getInstance()
    config.userAgentValue = context.packageName
    config.osmdroidBasePath = File(context.filesDir, "osmdroid").apply { mkdirs() }
    config.osmdroidTileCache = File(context.cacheDir, "osmdroid/tiles").apply { mkdirs() }
    config.load(context, context.getSharedPreferences("osmdroid", Context.MODE_PRIVATE))
}

@Composable
fun MapScreen(
    state: NoxaUiState,
    viewModel: NoxaViewModel,
    modifier: Modifier = Modifier
) {
    val colors = NoxaThemeTokens.colors
    val context = LocalContext.current

    var basemap by rememberSaveable { mutableStateOf(BasemapOption.STANDARD) }
    var showPins by rememberSaveable { mutableStateOf(true) }
    var showCells by rememberSaveable { mutableStateOf(true) }
    var showTrack by rememberSaveable { mutableStateOf(true) }
    var followGps by rememberSaveable { mutableStateOf(true) }

    LaunchedEffect(Unit) {
        configureOsmdroid(context)
    }

    Column(
        modifier = modifier
            .fillMaxSize()
            .background(colors.background)
    ) {
        Surface(
            color = colors.surface,
            modifier = Modifier.fillMaxWidth()
        ) {
            Column(
                modifier = Modifier.padding(horizontal = 10.dp, vertical = 8.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                Row(
                    modifier = Modifier.horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    BasemapOption.entries.forEach { option ->
                        MapToggleChip(
                            label = option.label,
                            selected = option == basemap,
                            onClick = { basemap = option }
                        )
                    }
                }
                Row(
                    modifier = Modifier.horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    MapToggleChip("PINLER", showPins) { showPins = !showPins }
                    MapToggleChip("KULELER", showCells) { showCells = !showCells }
                    MapToggleChip("İZ", showTrack) { showTrack = !showTrack }
                    MapToggleChip("GPS TAKIP", followGps) { followGps = !followGps }
                }
            }
        }
        HorizontalDivider(color = colors.border)

        Box(
            modifier = Modifier
                .fillMaxSize()
                .weight(1f)
        ) {
            OsmdroidMapView(
                state = state,
                basemap = basemap,
                showPins = showPins,
                showCells = showCells,
                showTrack = showTrack,
                followGps = followGps,
                modifier = Modifier.fillMaxSize()
            )

            Column(
                modifier = Modifier
                    .align(Alignment.BottomEnd)
                    .padding(12.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                FloatingActionButton(
                    onClick = { viewModel.dropQuickPin("Harita Pini") },
                    containerColor = colors.accent,
                    contentColor = colors.background
                ) {
                    Icon(Icons.Default.AddLocationAlt, contentDescription = "Pin dusur")
                }
                FloatingActionButton(
                    onClick = { viewModel.requestSingleGpsFix() },
                    containerColor = colors.surface,
                    contentColor = colors.accent
                ) {
                    Icon(Icons.Default.MyLocation, contentDescription = "Konum iste")
                }
            }

            Surface(
                color = colors.surface.copy(alpha = 0.90f),
                shape = RoundedCornerShape(6.dp),
                modifier = Modifier
                    .align(Alignment.BottomStart)
                    .padding(12.dp)
            ) {
                Column(modifier = Modifier.padding(8.dp)) {
                    Text(
                        text = "OSM: © OpenStreetMap katkicilari",
                        style = MaterialTheme.typography.labelSmall,
                        color = colors.textSecondary
                    )
                    Text(
                        text = if (state.gnss.hasFix) {
                            "GPS: ${state.gnss.satellitesUsed}/${state.gnss.satellitesVisible} uydu"
                        } else {
                            "GPS bekleniyor"
                        },
                        style = MaterialTheme.typography.labelSmall,
                        color = if (state.gnss.hasFix) colors.statusOk else colors.statusWarn
                    )
                    Text(
                        text = "Kuleler DB yokken sematik konumdur",
                        style = MaterialTheme.typography.labelSmall,
                        color = colors.textSecondary
                    )
                }
            }
        }
    }
}

@Composable
private fun MapToggleChip(
    label: String,
    selected: Boolean,
    onClick: () -> Unit
) {
    val colors = NoxaThemeTokens.colors
    Surface(
        color = if (selected) colors.accent.copy(alpha = 0.18f) else colors.surfaceElevated,
        shape = RoundedCornerShape(6.dp),
        border = BorderStroke(1.dp, if (selected) colors.accent else colors.border),
        modifier = Modifier.clickable(onClick = onClick)
    ) {
        Text(
            text = label,
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
            style = MaterialTheme.typography.labelSmall,
            color = if (selected) colors.accent else colors.textSecondary
        )
    }
}

@Composable
private fun OsmdroidMapView(
    state: NoxaUiState,
    basemap: BasemapOption,
    showPins: Boolean,
    showCells: Boolean,
    showTrack: Boolean,
    followGps: Boolean,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val colors = NoxaThemeTokens.colors

    AndroidView(
        modifier = modifier,
        factory = { ctx ->
            MapView(ctx).apply {
                setMultiTouchControls(true)
                zoomController.setVisibility(CustomZoomButtonsController.Visibility.NEVER)
                setTileSource(TileSourceFactory.MAPNIK)
                controller.setZoom(14.0)
                controller.setCenter(GeoPoint(40.483, 40.996))
            }
        },
        update = { map ->
            val desiredSource = when (basemap) {
                BasemapOption.STANDARD -> TileSourceFactory.MAPNIK
                BasemapOption.TOPO -> topoTileSource
                BasemapOption.HUMANITARIAN -> hotTileSource
            }
            if (map.tileProvider.tileSource.name != desiredSource.name) {
                map.setTileSource(desiredSource)
            }

            val lat = state.gnss.latitude
            val lon = state.gnss.longitude
            if (followGps && lat != null && lon != null) {
                map.controller.animateTo(GeoPoint(lat, lon))
            }

            map.overlays.clear()

            if (showTrack && state.allQuickPins.size >= 2) {
                val trackPoints = state.allQuickPins
                    .filter { it.latitude != null && it.longitude != null }
                    .sortedBy { it.timestampMs }
                    .map { GeoPoint(it.latitude!!, it.longitude!!) }
                if (trackPoints.size >= 2) {
                    map.overlays.add(
                        Polyline().apply {
                            setPoints(trackPoints)
                            outlinePaint.color = android.graphics.Color.argb(200, 45, 200, 120)
                            outlinePaint.strokeWidth = 6f
                        }
                    )
                }
            }

            if (showPins) {
                state.allQuickPins.forEach { pin ->
                    val pinLat = pin.latitude ?: return@forEach
                    val pinLon = pin.longitude ?: return@forEach
                    map.overlays.add(
                        Marker(map).apply {
                            position = GeoPoint(pinLat, pinLon)
                            setAnchor(Marker.ANCHOR_CENTER, Marker.ANCHOR_BOTTOM)
                            title = pin.label
                            snippet = "${pin.mgrs} | %${pin.batteryPercent}"
                            icon = circleDrawable(context, colors.accent.toArgb(), 22)
                        }
                    )
                }
            }

            if (showCells && lat != null && lon != null) {
                state.cell.servingCells.forEachIndexed { index, cell ->
                    val cellId = cell.cellId ?: 0L
                    val offsetLat = (((cellId shr 8) and 0xFF) - 128L) / 160_000.0
                    val offsetLon = ((cellId and 0xFF) - 128L) / 160_000.0
                    val slot = index + 1
                    map.overlays.add(
                        Marker(map).apply {
                            position = GeoPoint(lat + offsetLat, lon + offsetLon)
                            setAnchor(Marker.ANCHOR_CENTER, Marker.ANCHOR_CENTER)
                            title = "ŞEMATİK KULE • SIM$slot ${cell.carrierName}"
                            snippet = "${cell.rat.label} • ${cell.signalDbm ?: "--"} dBm • TAC:${cell.tacOrLac ?: "-"}"
                            icon = circleDrawable(context, colors.statusWarn.toArgb(), 18)
                        }
                    )
                }
            }

            if (lat != null && lon != null) {
                state.gnss.accuracyMeters?.let { accuracy ->
                    map.overlays.add(
                        Polygon().apply {
                            points = Polygon.pointsAsCircle(GeoPoint(lat, lon), accuracy.toDouble())
                            fillPaint.color = android.graphics.Color.argb(40, 60, 180, 255)
                            outlinePaint.color = android.graphics.Color.argb(180, 60, 180, 255)
                            outlinePaint.strokeWidth = 3f
                        }
                    )
                }

                map.overlays.add(
                    Marker(map).apply {
                        position = GeoPoint(lat, lon)
                        setAnchor(Marker.ANCHOR_CENTER, Marker.ANCHOR_CENTER)
                        title = "MEVCUT KONUM"
                        icon = circleDrawable(context, colors.statusOk.toArgb(), 26)
                    }
                )
            }

            map.invalidate()
        },
        onRelease = { map ->
            map.onDetach()
        }
    )
}

private fun circleDrawable(context: Context, colorArgb: Int, sizeDp: Int): GradientDrawable {
    val sizePx = (sizeDp * context.resources.displayMetrics.density).toInt()
    return GradientDrawable().apply {
        shape = GradientDrawable.OVAL
        setColor(colorArgb)
        setBounds(0, 0, sizePx, sizePx)
    }
}
