package com.noxa.ata.ui.screens

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import android.webkit.WebView
import android.view.ViewGroup
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.BatteryAlert
import androidx.compose.material.icons.filled.BatteryStd
import androidx.compose.material.icons.filled.CellTower
import androidx.compose.material.icons.filled.Explore
import androidx.compose.material.icons.filled.GpsFixed
import androidx.compose.material.icons.filled.GpsNotFixed
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.LockOpen
import androidx.compose.material.icons.filled.MyLocation
import androidx.compose.material.icons.filled.PowerSettingsNew
import androidx.compose.material.icons.filled.PushPin
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import com.noxa.ata.core.audit.ThermalFlag
import com.noxa.ata.core.math.GeoCore
import com.noxa.ata.core.model.ModuleId
import com.noxa.ata.core.model.ScenarioProfile
import com.noxa.ata.engine.BaroTrendStatus
import com.noxa.ata.ui.NoxaUiState
import com.noxa.ata.ui.NoxaViewModel
import com.noxa.ata.ui.theme.NoxaThemeTokens
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.TimeZone
import kotlin.math.cos
import kotlin.math.sin

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun HudDashboardScreen(
    state: NoxaUiState,
    viewModel: NoxaViewModel,
    modifier: Modifier = Modifier
) {
    val colors = NoxaThemeTokens.colors
    var showAllProfiles by remember { mutableStateOf(false) }

    LazyColumn(
        modifier = modifier
            .fillMaxSize()
            .background(colors.background),
        contentPadding = PaddingValues(12.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        // 1) Üst Taktik Durum Şeridi + Master Kill Switch
        item {
            TopCommandBar(
                state = state,
                onToggleEngine = { viewModel.setBackgroundEngineEnabled(it) },
                onQuickPin = { viewModel.dropQuickPin("HUD Hızlı Pin") },
                onKillSwitch = { viewModel.executeMasterKillSwitch() }
            )
        }

        // 2) Kritik Uyarı Şeritleri (Termal / Parazit / SIM Değişimi / EĞİTİM)
        if (state.config.isTrainingMode() ||
            state.config.isGhostMode() ||
            state.battery.statusFlag != ThermalFlag.NORMAL ||
            state.gnss.jammingSuspected ||
            !state.cell.simSwapAlert.isNullOrBlank()
        ) {
            item {
                CriticalBannersBlock(state = state)
            }
        }

        // 3) Senaryo Profilleri (4 Ana Kart + Genişletilebilir 4 Özel Profil)
        item {
            TacticalCard(title = "SENARYO PROFİLİ [${state.config.activeProfile.shortCode}]") {
                val visibleProfiles = if (showAllProfiles) {
                    ScenarioProfile.entries
                } else {
                    ScenarioProfile.entries.filter { it.isPrimaryCard || it == state.config.activeProfile }
                }

                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    visibleProfiles.forEach { profile ->
                        val selected = profile == state.config.activeProfile
                        Surface(
                            color = if (selected) colors.accent.copy(alpha = 0.18f) else colors.surfaceElevated,
                            shape = RoundedCornerShape(6.dp),
                            border = BorderStroke(
                                width = if (selected) 1.5.dp else 1.dp,
                                color = if (selected) colors.accent else colors.border
                            ),
                            modifier = Modifier.clickable { viewModel.selectScenarioProfile(profile) }
                        ) {
                            Column(modifier = Modifier.padding(horizontal = 10.dp, vertical = 7.dp)) {
                                Text(
                                    text = "${profile.shortCode} • ${profile.displayName}",
                                    style = MaterialTheme.typography.labelLarge,
                                    color = if (selected) colors.accent else colors.textPrimary
                                )
                            }
                        }
                    }
                }

                Spacer(modifier = Modifier.height(6.dp))
                Text(
                    text = state.config.activeProfile.description,
                    style = MaterialTheme.typography.bodySmall,
                    color = colors.textSecondary
                )
                Spacer(modifier = Modifier.height(6.dp))
                Text(
                    text = if (showAllProfiles) "Özel profilleri gizle ▲" else "Tüm profilleri göster (HAYALET / SON %20 / EĞİTİM / UZMAN) ▼",
                    style = MaterialTheme.typography.labelSmall,
                    color = colors.statusInfo,
                    modifier = Modifier.clickable { showAllProfiles = !showAllProfiles }
                )
            }
        }

        // 4) GNSS / GEOINT Konum & Uydu Durumu
        item {
            GnssTelemetryCard(
                state = state,
                onSingleFix = { viewModel.requestSingleGpsFix() },
                onQuickPin = { viewModel.dropQuickPin("GNSS Nokta Pini") }
            )
        }

        // 5) WMM Pusula, Eğim & Barometre Özeti
        item {
            CompassAndBaroCard(
                state = state,
                onToggleLock = { viewModel.toggleCompassLock() }
            )
        }

        // 6) Çift SIM Hücresel SIGINT & Anomali Özeti
        item {
            CellTelemetryCard(
                state = state,
                onPollNow = { viewModel.pollCellNow() },
                onClearAnomalies = { viewModel.clearSigintAnomalies() }
            )
        }

        // 7) Çift Termal Pil Zarfı & Motor Sağlığı
        item {
            ThermalPowerCard(state = state)
        }

        // 8) Son Hızlı Pinler
        if (state.allQuickPins.isNotEmpty()) {
            item {
                RecentPinsCard(state = state)
            }
        }
    }
}

@Composable
private fun TopCommandBar(
    state: NoxaUiState,
    onToggleEngine: (Boolean) -> Unit,
    onQuickPin: () -> Unit,
    onKillSwitch: () -> Unit
) {
    val colors = NoxaThemeTokens.colors
    val engineRunning = state.service.isRunning
    val bat = state.battery

    Surface(
        color = colors.surface,
        shape = RoundedCornerShape(8.dp),
        border = BorderStroke(1.dp, if (engineRunning) colors.accent else colors.border),
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(modifier = Modifier.padding(12.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = "NOXA_ATA • ${state.config.activeProfile.displayName}",
                        style = MaterialTheme.typography.titleMedium,
                        color = colors.accent
                    )
                    Text(
                        text = buildString {
                            append(if (engineRunning) "MOTOR AKTİF" else "ÖN PLAN MODU")
                            append(" | SENSÖR: ${state.liveFlow.activeSensorCount}")
                            append(" | İZ: ${state.service.trackPointsLogged}")
                            if (bat.levelPercent >= 0) {
                                append(" | %${bat.levelPercent} (${"%.1f".format(Locale.US, bat.tempCelsius)}°C)")
                            }
                        },
                        style = MaterialTheme.typography.bodySmall,
                        color = colors.textSecondary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }

                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        text = "ARKA PLAN",
                        style = MaterialTheme.typography.labelSmall,
                        color = colors.textSecondary
                    )
                    Spacer(modifier = Modifier.width(6.dp))
                    Switch(
                        checked = engineRunning,
                        onCheckedChange = onToggleEngine,
                        colors = SwitchDefaults.colors(
                            checkedThumbColor = colors.background,
                            checkedTrackColor = colors.accent
                        )
                    )
                }
            }

            Spacer(modifier = Modifier.height(10.dp))

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                OutlinedButton(
                    onClick = onQuickPin,
                    border = BorderStroke(1.dp, colors.accent),
                    shape = RoundedCornerShape(6.dp),
                    modifier = Modifier.weight(1f)
                ) {
                    Icon(
                        imageVector = Icons.Default.PushPin,
                        contentDescription = null,
                        tint = colors.accent,
                        modifier = Modifier.size(16.dp)
                    )
                    Spacer(modifier = Modifier.width(6.dp))
                    Text("HIZLI PİN", color = colors.accent, style = MaterialTheme.typography.labelLarge)
                }

                Button(
                    onClick = onKillSwitch,
                    colors = ButtonDefaults.buttonColors(
                        containerColor = colors.statusDanger,
                        contentColor = Color.White
                    ),
                    shape = RoundedCornerShape(6.dp),
                    modifier = Modifier.weight(1f)
                ) {
                    Icon(
                        imageVector = Icons.Default.PowerSettingsNew,
                        contentDescription = null,
                        modifier = Modifier.size(16.dp)
                    )
                    Spacer(modifier = Modifier.width(6.dp))
                    Text("KILL SWITCH", style = MaterialTheme.typography.labelLarge)
                }
            }
        }
    }
}

@Composable
private fun CriticalBannersBlock(state: NoxaUiState) {
    val colors = NoxaThemeTokens.colors
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        if (state.config.isTrainingMode()) {
            BannerStrip(
                borderColor = colors.statusInfo,
                text = "EĞİTİM MODU AKTİF — Tüm disk/SAF yazımları ve gerçek SMS gönderimi kilitlidir."
            )
        }
        if (state.config.isGhostMode()) {
            BannerStrip(
                borderColor = colors.statusWarn,
                text = "HAYALET PROFİLİ — Uygulama içi tüm aktif tarama ve radyo yoklamaları durduruldu."
            )
        }
        if (state.battery.statusFlag != ThermalFlag.NORMAL) {
            BannerStrip(
                borderColor = colors.statusDanger,
                text = "TERMAL ZARF (${state.battery.statusFlag.label}): Pil ${"%.1f".format(Locale.US, state.battery.tempCelsius)}°C"
            )
        }
        if (state.gnss.jammingSuspected) {
            BannerStrip(
                borderColor = colors.statusDanger,
                text = "GNSS PARAZİT ŞÜPHESİ: ${state.gnss.jammingReason ?: "Anormal C/N0 düşüşü"}"
            )
        }
        if (!state.cell.simSwapAlert.isNullOrBlank()) {
            BannerStrip(
                borderColor = colors.statusDanger,
                text = "OPSEC SIM UYARISI: ${state.cell.simSwapAlert}"
            )
        }
    }
}

@Composable
private fun BannerStrip(borderColor: Color, text: String) {
    val colors = NoxaThemeTokens.colors
    Surface(
        color = borderColor.copy(alpha = 0.14f),
        shape = RoundedCornerShape(6.dp),
        border = BorderStroke(1.dp, borderColor),
        modifier = Modifier.fillMaxWidth()
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Icon(
                imageVector = Icons.Default.Warning,
                contentDescription = null,
                tint = borderColor,
                modifier = Modifier.size(16.dp)
            )
            Spacer(modifier = Modifier.width(8.dp))
            Text(
                text = text,
                style = MaterialTheme.typography.bodySmall,
                color = colors.textPrimary
            )
        }
    }
}

@Composable
private fun GnssTelemetryCard(
    state: NoxaUiState,
    onSingleFix: () -> Unit,
    onQuickPin: () -> Unit
) {
    val colors = NoxaThemeTokens.colors
    val gnss = state.gnss
    val cfg = state.config
    val enabled = cfg.isModuleEnabled(ModuleId.GEOINT)

    TacticalCard(
        title = "GEOINT / GNSS KONUM",
        trailingBadge = if (gnss.hasFix) {
            if (gnss.isMockLocation) "MOCK FIX" else "FIX OK"
        } else if (gnss.isRunning) {
            "ARANIYOR"
        } else {
            "PASİF"
        },
        badgeColor = when {
            gnss.hasFix && !gnss.hdopWarning -> colors.statusOk
            gnss.hasFix && gnss.hdopWarning -> colors.statusWarn
            gnss.isRunning -> colors.statusInfo
            else -> colors.disabledText
        }
    ) {
        if (!enabled) {
            Text(
                text = "GEOINT modülü Modüller sekmesinden kapatıldı.",
                style = MaterialTheme.typography.bodySmall,
                color = colors.disabledText
            )
            return@TacticalCard
        }

        val primaryCoord = if (gnss.latitude != null && gnss.longitude != null) {
            GeoCore.formatCoordinate(gnss.latitude, gnss.longitude, cfg.coordFormat)
        } else {
            "KONUM BEKLENİYOR..."
        }

        val secondaryMgrs = if (gnss.latitude != null && gnss.longitude != null) {
            GeoCore.toMgrs(gnss.latitude, gnss.longitude, 4)
        } else {
            "--"
        }

        Row(verticalAlignment = Alignment.CenterVertically) {
            Icon(
                imageVector = if (gnss.hasFix) Icons.Default.GpsFixed else Icons.Default.GpsNotFixed,
                contentDescription = null,
                tint = if (gnss.hasFix) colors.accent else colors.textSecondary,
                modifier = Modifier.size(20.dp)
            )
            Spacer(modifier = Modifier.width(8.dp))
            Column {
                Text(
                    text = primaryCoord,
                    style = MaterialTheme.typography.headlineSmall,
                    color = colors.textPrimary
                )
                Text(
                    text = "Format: ${cfg.coordFormat.label}  |  MGRS: $secondaryMgrs",
                    style = MaterialTheme.typography.bodySmall,
                    color = colors.textSecondary
                )
            }
        }

        Spacer(modifier = Modifier.height(8.dp))
        if (gnss.latitude != null && gnss.longitude != null) {
            OpenStreetMapView(
                latitude = gnss.latitude,
                longitude = gnss.longitude,
                accuracyMeters = gnss.accuracyMeters
            )
        } else {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(180.dp)
                    .background(colors.surfaceElevated, RoundedCornerShape(8.dp))
                    .border(1.dp, colors.border, RoundedCornerShape(8.dp)),
                contentAlignment = Alignment.Center
            ) {
                Text(
                    text = "CANLI HARİTA KONUM FIX BEKLIYOR",
                    style = MaterialTheme.typography.labelLarge,
                    color = colors.textSecondary
                )
            }
        }

        Spacer(modifier = Modifier.height(10.dp))
        HorizontalDivider(color = colors.border)
        Spacer(modifier = Modifier.height(8.dp))

        val altText = gnss.altitudeMeters?.let { GeoCore.formatAltitude(it, cfg.unitSystem) } ?: "--"
        val accText = gnss.accuracyMeters?.let { "±${"%.1f".format(Locale.US, it)} m" } ?: "--"
        val spdText = gnss.speedMps?.let { GeoCore.formatSpeed(it.toDouble(), cfg.unitSystem) } ?: "--"
        val hdopText = gnss.hdop?.let {
            val tag = if (gnss.hdopEstimated) " (tah.)" else ""
            "${"%.2f".format(Locale.US, it)}$tag"
        } ?: "--"
        val cn0Text = gnss.averageCn0DbHz?.let { "${"%.1f".format(Locale.US, it)} dB-Hz" } ?: "--"
        val driftText = gnss.clockDriftMs?.let { "${it} ms (${gnss.clockDriftSource})" } ?: "--"

        TelemetryGridRow("İrtifa", altText, "Doğruluk", accText)
        TelemetryGridRow("Hız", spdText, "Uydu", "${gnss.satellitesUsed} / ${gnss.satellitesVisible}")
        TelemetryGridRow(
            "HDOP",
            hdopText,
            "Ort. C/N0",
            cn0Text,
            leftColor = if (gnss.hdopWarning) colors.statusWarn else colors.textPrimary
        )
        TelemetryGridRow("Saat Sapması", driftText, "Ön Plan C/N0", if (gnss.foregroundMeasurementsActive) "AKTİF" else "BEKLEME")

        if (gnss.constellationCounts.isNotEmpty()) {
            Spacer(modifier = Modifier.height(4.dp))
            Text(
                text = "Takımyıldızlar: " + gnss.constellationCounts.entries.joinToString(" • ") { "${it.key}:${it.value}" },
                style = MaterialTheme.typography.labelSmall,
                color = colors.textSecondary
            )
        }

        if (!gnss.lastError.isNullOrBlank()) {
            Spacer(modifier = Modifier.height(4.dp))
            Text(
                text = "Durum: ${gnss.lastError}",
                style = MaterialTheme.typography.bodySmall,
                color = colors.statusWarn
            )
        }

        Spacer(modifier = Modifier.height(8.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            OutlinedButton(
                onClick = onSingleFix,
                border = BorderStroke(1.dp, colors.border),
                shape = RoundedCornerShape(6.dp),
                modifier = Modifier.weight(1f)
            ) {
                Icon(Icons.Default.MyLocation, contentDescription = null, modifier = Modifier.size(15.dp))
                Spacer(modifier = Modifier.width(6.dp))
                Text("NOKTA FIX", style = MaterialTheme.typography.labelLarge)
            }
            OutlinedButton(
                onClick = onQuickPin,
                border = BorderStroke(1.dp, colors.accent),
                shape = RoundedCornerShape(6.dp),
                modifier = Modifier.weight(1f)
            ) {
                Icon(Icons.Default.PushPin, contentDescription = null, tint = colors.accent, modifier = Modifier.size(15.dp))
                Spacer(modifier = Modifier.width(6.dp))
                Text("PİN KAYDET", color = colors.accent, style = MaterialTheme.typography.labelLarge)
            }
        }
    }
}

@Composable
private fun OpenStreetMapView(
    latitude: Double,
    longitude: Double,
    accuracyMeters: Float?
) {
    val radiusDegrees = ((accuracyMeters ?: 50f).toDouble() / 111_000f).coerceIn(0.002, 0.02)
    val bboxWest = longitude - radiusDegrees
    val bboxEast = longitude + radiusDegrees
    val bboxSouth = latitude - radiusDegrees
    val bboxNorth = latitude + radiusDegrees
    val url = "https://www.openstreetmap.org/export/embed.html" +
        "?bbox=$bboxWest,$bboxSouth,$bboxEast,$bboxNorth" +
        "&layer=mapnik&marker=$latitude,$longitude"

    AndroidView(
        modifier = Modifier
            .fillMaxWidth()
            .height(220.dp)
            .border(1.dp, NoxaThemeTokens.colors.border, RoundedCornerShape(8.dp)),
        factory = { context ->
            WebView(context).apply {
                layoutParams = ViewGroup.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.MATCH_PARENT
                )
                settings.javaScriptEnabled = false
                settings.domStorageEnabled = false
                isNestedScrollingEnabled = true
                loadUrl(url)
            }
        },
        update = { webView ->
            webView.loadUrl(url)
        }
    )
}

@Composable
private fun CompassAndBaroCard(
    state: NoxaUiState,
    onToggleLock: () -> Unit
) {
    val colors = NoxaThemeTokens.colors
    val s = state.sensors
    val cfg = state.config
    val lockedDeg = state.compassLockOverrideDeg ?: s.lockedHeadingDeg
    val isLocked = lockedDeg != null
    val activeHeading = s.trueHeadingDeg ?: s.magneticHeadingDeg

    TacticalCard(
        title = "NAV WMM PUSULA & BAROMETRE",
        trailingBadge = if (isLocked) "KİLİTLİ" else if (s.hasCompass) "CANLI" else "YOK",
        badgeColor = when {
            isLocked -> colors.statusWarn
            s.hasCompass -> colors.statusOk
            else -> colors.disabledText
        }
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically
        ) {
            CompassDialMini(
                headingDeg = activeHeading,
                lockedDeg = lockedDeg,
                ringColor = colors.border,
                northColor = colors.statusDanger,
                needleColor = colors.accent,
                lockColor = colors.statusWarn,
                modifier = Modifier.size(76.dp)
            )

            Spacer(modifier = Modifier.width(12.dp))

            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = activeHeading?.let { GeoCore.formatAngle(it.toDouble(), cfg.angleUnit) } ?: "---",
                    style = MaterialTheme.typography.headlineSmall,
                    color = colors.textPrimary
                )
                Text(
                    text = buildString {
                        append(if (s.wmmLocationApplied) "Gerçek Kuzey (WMM ${"%+.1f".format(Locale.US, s.declinationDeg)}°)" else "Manyetik Kuzey (GNSS bekleniyor)")
                        if (lockedDeg != null) {
                            append("\nKilitli Hedef: ${GeoCore.formatAngle(lockedDeg.toDouble(), cfg.angleUnit)}")
                        }
                    },
                    style = MaterialTheme.typography.bodySmall,
                    color = if (isLocked) colors.statusWarn else colors.textSecondary
                )
                if (s.needsCalibration) {
                    Text(
                        text = "Pusula kalibrasyonu düşük (8 hareketi yapın)",
                        style = MaterialTheme.typography.labelSmall,
                        color = colors.statusWarn
                    )
                }
            }

            OutlinedButton(
                onClick = onToggleLock,
                border = BorderStroke(1.dp, if (isLocked) colors.statusWarn else colors.border),
                contentPadding = PaddingValues(horizontal = 10.dp, vertical = 6.dp),
                shape = RoundedCornerShape(6.dp)
            ) {
                Icon(
                    imageVector = if (isLocked) Icons.Default.Lock else Icons.Default.LockOpen,
                    contentDescription = null,
                    tint = if (isLocked) colors.statusWarn else colors.textPrimary,
                    modifier = Modifier.size(16.dp)
                )
            }
        }

        Spacer(modifier = Modifier.height(8.dp))
        HorizontalDivider(color = colors.border)
        Spacer(modifier = Modifier.height(8.dp))

        val pitchText = s.pitchDeg?.let { "${"%.1f".format(Locale.US, it)}°" } ?: "--"
        val rollText = s.rollDeg?.let { "${"%.1f".format(Locale.US, it)}°" } ?: "--"
        val baroText = if (s.hasBarometer) {
            s.pressureHpa?.let { "${"%.1f".format(Locale.US, it)} hPa" } ?: "Okunuyor..."
        } else {
            "Donanım Yok (Gri)"
        }
        val baroTrendText = if (s.hasBarometer) {
            val d3 = s.pressureDelta3hHpa?.let { " (${"%+.1f".format(Locale.US, it)} hPa)" } ?: ""
            "${s.baroTrend.label}$d3"
        } else {
            "Manuel / GRIB"
        }

        TelemetryGridRow("Eğim (Pitch/Roll)", "$pitchText / $rollText", "Adım / Mesafe", if (s.hasStepCounter) "${s.sessionSteps} (${s.estimatedWalkedMeters.toInt()}m)" else "Sensör Yok")
        TelemetryGridRow(
            "Barometre",
            baroText,
            "Basınç Eğilimi",
            baroTrendText,
            leftColor = if (s.hasBarometer) colors.textPrimary else colors.disabledText,
            rightColor = when (s.baroTrend) {
                BaroTrendStatus.STORM_ALERT -> colors.statusDanger
                BaroTrendStatus.DETERIORATING -> colors.statusWarn
                BaroTrendStatus.UNAVAILABLE -> colors.disabledText
                else -> colors.textPrimary
            }
        )
    }
}

@Composable
private fun CompassDialMini(
    headingDeg: Float?,
    lockedDeg: Float?,
    ringColor: Color,
    northColor: Color,
    needleColor: Color,
    lockColor: Color,
    modifier: Modifier = Modifier
) {
    Canvas(modifier = modifier) {
        val center = Offset(size.width / 2f, size.height / 2f)
        val radius = (size.minDimension / 2f) - 4f

        drawCircle(color = ringColor, radius = radius, center = center, style = Stroke(width = 2.5f))
        drawCircle(color = ringColor.copy(alpha = 0.4f), radius = radius * 0.55f, center = center, style = Stroke(width = 1f))

        // Kuzey referans noktası
        drawCircle(color = northColor, radius = 3.5f, center = Offset(center.x, center.y - radius))

        // Kilitli hedef çizgisi
        if (lockedDeg != null) {
            val rad = Math.toRadians((lockedDeg - 90f).toDouble())
            val end = Offset(
                center.x + (radius * 0.9f * cos(rad)).toFloat(),
                center.y + (radius * 0.9f * sin(rad)).toFloat()
            )
            drawLine(color = lockColor, start = center, end = end, strokeWidth = 3f)
        }

        // Canlı baş açısı ibresi
        if (headingDeg != null) {
            val rad = Math.toRadians((headingDeg - 90f).toDouble())
            val end = Offset(
                center.x + (radius * 0.82f * cos(rad)).toFloat(),
                center.y + (radius * 0.82f * sin(rad)).toFloat()
            )
            drawLine(color = needleColor, start = center, end = end, strokeWidth = 4f)
        }
        drawCircle(color = needleColor, radius = 4f, center = center)
    }
}

@Composable
private fun CellTelemetryCard(
    state: NoxaUiState,
    onPollNow: () -> Unit,
    onClearAnomalies: () -> Unit
) {
    val colors = NoxaThemeTokens.colors
    val cell = state.cell

    TacticalCard(
        title = "SIGINT / ÇİFT SIM HÜCRE",
        trailingBadge = if (cell.servingCells.isNotEmpty()) "${cell.servingCells.size} SIM" else if (cell.permissionMissing) "İZİN YOK" else "BEKLEME",
        badgeColor = when {
            cell.anomalies.isNotEmpty() -> colors.statusWarn
            cell.servingCells.isNotEmpty() -> colors.statusOk
            else -> colors.disabledText
        }
    ) {
        if (cell.servingCells.isEmpty()) {
            Text(
                text = cell.lastError ?: "Hücre kaydı bekleniyor. Yoklamak için aşağıdaki butona dokunun.",
                style = MaterialTheme.typography.bodySmall,
                color = colors.textSecondary
            )
        } else {
            cell.servingCells.forEach { obs ->
                Surface(
                    color = colors.surfaceElevated,
                    shape = RoundedCornerShape(6.dp),
                    border = BorderStroke(1.dp, if (obs.weakSignal) colors.statusWarn else colors.border),
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(bottom = 6.dp)
                ) {
                    Column(modifier = Modifier.padding(8.dp)) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Icon(
                                    imageVector = Icons.Default.CellTower,
                                    contentDescription = null,
                                    tint = if (obs.weakSignal) colors.statusWarn else colors.accent,
                                    modifier = Modifier.size(15.dp)
                                )
                                Spacer(modifier = Modifier.width(6.dp))
                                Text(
                                    text = "SIM ${obs.simSlotIndex + 1} • ${obs.carrierName} (${obs.rat.label})",
                                    style = MaterialTheme.typography.labelLarge,
                                    color = colors.textPrimary
                                )
                            }
                            Text(
                                text = obs.signalDbm?.let { "$it dBm" } ?: "--",
                                style = MaterialTheme.typography.labelLarge,
                                color = if (obs.weakSignal) colors.statusWarn else colors.statusOk
                            )
                        }
                        Spacer(modifier = Modifier.height(3.dp))
                        Text(
                            text = "PLMN:${obs.mcc}-${obs.mnc} | TAC/LAC:${obs.tacOrLac ?: "--"} | CID:${obs.cellId ?: "--"} | PCI:${obs.pciOrPsc ?: "--"} | ARFCN:${obs.arfcn ?: "--"}",
                            style = MaterialTheme.typography.labelSmall,
                            color = colors.textSecondary
                        )
                    }
                }
            }
        }

        Text(
            text = "Komşu Hücre: ${cell.neighborCount}  |  Görülen Kule: ${cell.knownTowerCount}  |  Anomali: ${cell.anomalies.size}",
            style = MaterialTheme.typography.labelSmall,
            color = colors.textSecondary
        )

        if (cell.anomalies.isNotEmpty()) {
            Spacer(modifier = Modifier.height(6.dp))
            val latest = cell.anomalies.first()
            Text(
                text = "Son Sezgisel Uyarı [${latest.confidenceLabel}]: ${latest.title}",
                style = MaterialTheme.typography.bodySmall,
                color = colors.statusWarn
            )
        }

        Spacer(modifier = Modifier.height(8.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            OutlinedButton(
                onClick = onPollNow,
                border = BorderStroke(1.dp, colors.border),
                shape = RoundedCornerShape(6.dp),
                modifier = Modifier.weight(1f)
            ) {
                Icon(Icons.Default.Refresh, contentDescription = null, modifier = Modifier.size(15.dp))
                Spacer(modifier = Modifier.width(6.dp))
                Text("ŞİMDİ YOKLA", style = MaterialTheme.typography.labelLarge)
            }
            if (cell.anomalies.isNotEmpty()) {
                OutlinedButton(
                    onClick = onClearAnomalies,
                    border = BorderStroke(1.dp, colors.statusWarn),
                    shape = RoundedCornerShape(6.dp),
                    modifier = Modifier.weight(1f)
                ) {
                    Text("UYARILARI TEMİZLE", color = colors.statusWarn, style = MaterialTheme.typography.labelLarge)
                }
            }
        }
    }
}

@Composable
private fun ThermalPowerCard(state: NoxaUiState) {
    val colors = NoxaThemeTokens.colors
    val bat = state.battery
    val cfg = state.config
    val batColor = when (bat.statusFlag) {
        ThermalFlag.NORMAL -> if (bat.levelPercent in 0..cfg.tuning.autoLast20Percent) colors.statusWarn else colors.statusOk
        ThermalFlag.COLD_RISK, ThermalFlag.HEAT_RISK -> colors.statusDanger
    }

    TacticalCard(
        title = "POWER / ÇİFT TERMAL PİL ZARFI",
        trailingBadge = bat.statusFlag.label,
        badgeColor = batColor
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Icon(
                imageVector = if (bat.statusFlag == ThermalFlag.NORMAL) Icons.Default.BatteryStd else Icons.Default.BatteryAlert,
                contentDescription = null,
                tint = batColor,
                modifier = Modifier.size(20.dp)
            )
            Spacer(modifier = Modifier.width(8.dp))
            Text(
                text = if (bat.levelPercent >= 0) {
                    "%${bat.levelPercent} • ${GeoCore.formatTemperature(bat.tempCelsius.toDouble(), cfg.unitSystem)} • ${bat.voltageMv} mV"
                } else {
                    "Pil telemetrisi okunuyor..."
                },
                style = MaterialTheme.typography.titleSmall,
                color = colors.textPrimary
            )
        }
        Spacer(modifier = Modifier.height(6.dp))
        val currentText = if (bat.currentNowSupported && bat.currentMilliAmps != null) {
            "${"%.0f".format(Locale.US, bat.currentMilliAmps)} mA"
        } else {
            "Donanım desteklemiyor"
        }
        TelemetryGridRow(
            "Zarf Sınırları",
            "${cfg.tuning.coldBatteryAlertC}°C .. ${cfg.tuning.hotBatteryAlertC}°C",
            "Anlık Akım",
            currentText
        )
        TelemetryGridRow(
            "Sağlık / Şarj",
            "${bat.healthLabel} / ${if (bat.isCharging) "Şarjda" else "Pilde"}",
            "Son % Eşiği",
            "%${cfg.tuning.autoLast20Percent}"
        )
    }
}

@Composable
private fun RecentPinsCard(state: NoxaUiState) {
    val colors = NoxaThemeTokens.colors
    val fmt = remember(state.config.useUtcTime) {
        SimpleDateFormat("HH:mm:ss", Locale.US).apply {
            if (state.config.useUtcTime) timeZone = TimeZone.getTimeZone("UTC")
        }
    }

    TacticalCard(title = "SON HIZLI PİNLER (${state.allQuickPins.size})") {
        state.allQuickPins.take(4).forEach { pin ->
            val timeStr = fmt.format(Date(pin.timestampMs))
            val tzTag = if (state.config.useUtcTime) "Z" else ""
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(vertical = 3.dp),
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = "$timeStr$tzTag • ${pin.label} [${pin.profile}]",
                        style = MaterialTheme.typography.labelLarge,
                        color = colors.textPrimary
                    )
                    Text(
                        text = "${pin.mgrs} | %${pin.batteryPercent} | ${pin.cellSummary}",
                        style = MaterialTheme.typography.labelSmall,
                        color = colors.textSecondary
                    )
                }
                Text(
                    text = if (pin.persistedToSaf) "SAF" else "RAM",
                    style = MaterialTheme.typography.labelSmall,
                    color = if (pin.persistedToSaf) colors.statusOk else colors.statusWarn
                )
            }
        }
    }
}

@Composable
internal fun TacticalCard(
    title: String,
    trailingBadge: String? = null,
    badgeColor: Color? = null,
    content: @Composable () -> Unit
) {
    val colors = NoxaThemeTokens.colors
    Surface(
        color = colors.surface,
        shape = RoundedCornerShape(8.dp),
        border = BorderStroke(1.dp, colors.border),
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(modifier = Modifier.padding(12.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = title,
                    style = MaterialTheme.typography.titleSmall,
                    color = colors.accent
                )
                if (!trailingBadge.isNullOrBlank()) {
                    val c = badgeColor ?: colors.textSecondary
                    Box(
                        modifier = Modifier
                            .background(c.copy(alpha = 0.16f), RoundedCornerShape(4.dp))
                            .border(1.dp, c, RoundedCornerShape(4.dp))
                            .padding(horizontal = 6.dp, vertical = 2.dp)
                    ) {
                        Text(
                            text = trailingBadge,
                            style = MaterialTheme.typography.labelSmall,
                            color = c,
                            fontWeight = FontWeight.Bold
                        )
                    }
                }
            }
            Spacer(modifier = Modifier.height(8.dp))
            content()
        }
    }
}

@Composable
internal fun TelemetryGridRow(
    leftLabel: String,
    leftValue: String,
    rightLabel: String,
    rightValue: String,
    leftColor: Color? = null,
    rightColor: Color? = null
) {
    val colors = NoxaThemeTokens.colors
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 3.dp),
        horizontalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Text(text = leftLabel, style = MaterialTheme.typography.labelSmall, color = colors.textSecondary)
            Text(
                text = leftValue,
                style = MaterialTheme.typography.bodySmall,
                color = leftColor ?: colors.textPrimary,
                fontWeight = FontWeight.SemiBold
            )
        }
        Column(modifier = Modifier.weight(1f)) {
            Text(text = rightLabel, style = MaterialTheme.typography.labelSmall, color = colors.textSecondary)
            Text(
                text = rightValue,
                style = MaterialTheme.typography.bodySmall,
                color = rightColor ?: colors.textPrimary,
                fontWeight = FontWeight.SemiBold
            )
        }
    }
}
