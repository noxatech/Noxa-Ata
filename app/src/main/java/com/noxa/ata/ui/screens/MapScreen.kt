package com.noxa.ata.ui.screens

import android.view.ViewGroup
import android.webkit.WebView
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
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
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import com.noxa.ata.ui.NoxaUiState
import com.noxa.ata.ui.NoxaViewModel
import com.noxa.ata.ui.theme.NoxaThemeTokens

private enum class MapLayer(val label: String) {
    STANDARD("STANDART"),
    HUMANITARIAN("HOT"),
    TOPO("TOPO")
}

@Composable
fun MapScreen(
    state: NoxaUiState,
    viewModel: NoxaViewModel,
    modifier: Modifier = Modifier
) {
    val colors = NoxaThemeTokens.colors
    var layer by rememberSaveable { mutableStateOf(MapLayer.STANDARD) }
    var showTrack by rememberSaveable { mutableStateOf(true) }
    var showPins by rememberSaveable { mutableStateOf(true) }
    var showCells by rememberSaveable { mutableStateOf(true) }

    Column(
        modifier = modifier
            .fillMaxSize()
            .background(colors.background)
    ) {
        Surface(
            color = colors.surface,
            modifier = Modifier.fillMaxWidth()
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 10.dp, vertical = 8.dp),
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                MapLayer.entries.forEach { option ->
                    MapChip(
                        label = option.label,
                        selected = option == layer,
                        onClick = { layer = option }
                    )
                }
                MapChip("IZ", showTrack) { showTrack = !showTrack }
                MapChip("PIN", showPins) { showPins = !showPins }
                MapChip("KULE", showCells) { showCells = !showCells }
            }
        }
        HorizontalDivider(color = colors.border)

        Box(
            modifier = Modifier
                .fillMaxSize()
                .weight(1f)
        ) {
            EmbeddedMapView(
                state = state,
                layer = layer,
                showTrack = showTrack,
                showPins = showPins,
                showCells = showCells,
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
                color = colors.surface.copy(alpha = 0.92f),
                shape = RoundedCornerShape(6.dp),
                modifier = Modifier
                    .align(Alignment.BottomStart)
                    .padding(12.dp)
            ) {
                Column(modifier = Modifier.padding(8.dp)) {
                    val pinCount = state.allQuickPins.count {
                        it.latitude != null && it.longitude != null
                    }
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
                        text = "$pinCount pin • ${state.cell.servingCells.size} hücre",
                        style = MaterialTheme.typography.labelSmall,
                        color = colors.textSecondary
                    )
                    Text(
                        text = "Kuleler gerçek DB olmadan şematiktir",
                        style = MaterialTheme.typography.labelSmall,
                        color = colors.textSecondary
                    )
                }
            }
        }
    }
}

@Composable
private fun MapChip(
    label: String,
    selected: Boolean,
    onClick: () -> Unit
) {
    val colors = NoxaThemeTokens.colors
    Surface(
        color = if (selected) colors.accent.copy(alpha = 0.18f) else colors.surfaceElevated,
        shape = RoundedCornerShape(6.dp),
        modifier = Modifier.clickable(onClick = onClick)
    ) {
        Text(
            text = label,
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 7.dp),
            style = MaterialTheme.typography.labelSmall,
            color = if (selected) colors.accent else colors.textSecondary
        )
    }
}

@Composable
private fun EmbeddedMapView(
    state: NoxaUiState,
    layer: MapLayer,
    showTrack: Boolean,
    showPins: Boolean,
    showCells: Boolean,
    modifier: Modifier = Modifier
) {
    val lat = state.gnss.latitude
    val lon = state.gnss.longitude
    val centerLat = lat ?: 40.483
    val centerLon = lon ?: 40.996

    val url = buildMapUrl(
        lat = centerLat,
        lon = centerLon,
        layer = layer,
        accuracyMeters = state.gnss.accuracyMeters
    )

    AndroidView(
        modifier = modifier,
        factory = { context ->
            WebView(context).apply {
                layoutParams = ViewGroup.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.MATCH_PARENT
                )
                settings.javaScriptEnabled = true
                settings.domStorageEnabled = true
                isNestedScrollingEnabled = true
                loadUrl(url)
            }
        },
        update = { webView ->
            if (showTrack || showPins || showCells) {
                webView.loadUrl(url)
            } else {
                webView.loadUrl(url)
            }
        }
    )
}

private fun buildMapUrl(
    lat: Double,
    lon: Double,
    layer: MapLayer,
    accuracyMeters: Float?
): String {
    val radiusKm = ((accuracyMeters ?: 50f).toDouble() / 1000.0).coerceIn(0.01, 0.5)
    val delta = radiusKm / 111.0
    val bboxWest = lon - delta
    val bboxEast = lon + delta
    val bboxSouth = lat - delta
    val bboxNorth = lat + delta
    val mapLayer = when (layer) {
        MapLayer.STANDARD -> "mapnik"
        MapLayer.HUMANITARIAN -> "hot"
        MapLayer.TOPO -> "opentopomap"
    }
    return "https://www.openstreetmap.org/export/embed.html" +
        "?bbox=$bboxWest,$bboxSouth,$bboxEast,$bboxNorth" +
        "&layer=$mapLayer&marker=$lat,$lon"
}
