package com.noxa.ata.ui.screens

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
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
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Calculate
import androidx.compose.material.icons.filled.Bolt
import androidx.compose.material.icons.filled.DeleteSweep
import androidx.compose.material.icons.filled.FlashlightOff
import androidx.compose.material.icons.filled.FlashlightOn
import androidx.compose.material.icons.filled.Shield
import androidx.compose.material.icons.filled.Send
import androidx.compose.material.icons.filled.Stop
import androidx.compose.material.icons.filled.VolumeOff
import androidx.compose.material.icons.filled.VolumeUp
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.noxa.ata.core.math.GeoCore
import com.noxa.ata.core.math.GeoPoint
import com.noxa.ata.core.math.ResectionResult
import com.noxa.ata.core.model.FieldProtocolCatalog
import com.noxa.ata.engine.SirenMode
import com.noxa.ata.ui.NoxaUiState
import com.noxa.ata.ui.NoxaViewModel
import com.noxa.ata.ui.theme.NoxaThemeTokens
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlin.math.abs

private enum class ToolCategory(val label: String) {
    RESCUE("KURTARMA"),
    GEO_NAV("GEO / NAV"),
    METEO("METEO / GÖK"),
    COMINT("COMINT"),
    SENSORS("SENSÖR")
}

@Composable
fun ToolsScreen(
    state: NoxaUiState,
    viewModel: NoxaViewModel,
    modifier: Modifier = Modifier
) {
    val colors = NoxaThemeTokens.colors
    var selectedCategory by rememberSaveable { mutableStateOf(ToolCategory.GEO_NAV) }

    Column(
        modifier = modifier
            .fillMaxSize()
            .background(colors.background)
    ) {
        // Alt kategori şeridi
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .background(colors.surface)
                .horizontalScroll(rememberScrollState())
                .padding(horizontal = 10.dp, vertical = 8.dp),
            horizontalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            ToolCategory.entries.forEach { cat ->
                val selected = cat == selectedCategory
                Surface(
                    color = if (selected) colors.accent.copy(alpha = 0.18f) else colors.surfaceElevated,
                    shape = RoundedCornerShape(6.dp),
                    border = BorderStroke(1.dp, if (selected) colors.accent else colors.border),
                    modifier = Modifier.clickable { selectedCategory = cat }
                ) {
                    Box(
                        contentAlignment = Alignment.Center,
                        modifier = Modifier.padding(vertical = 8.dp, horizontal = 14.dp)
                    ) {
                        Text(
                            text = cat.label,
                            style = MaterialTheme.typography.labelSmall,
                            color = if (selected) colors.accent else colors.textSecondary,
                            fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
                            maxLines = 1
                        )
                    }
                }
            }
        }
        HorizontalDivider(color = colors.border)

        LazyColumn(
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(12.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            when (selectedCategory) {
                ToolCategory.RESCUE -> {
                    item { AcousticSirenAndStormCard(viewModel = viewModel) }
                    item { SafetyShieldCard(viewModel = viewModel) }
                    item { IncomingCoordinateTargetCard(viewModel = viewModel) }
                    item { FieldProtocolsListCard() }
                }

                ToolCategory.GEO_NAV -> {
                    item { CoordinateConverterCard(state = state, viewModel = viewModel) }
                    item { ResectionCalculatorCard(state = state) }
                    item { ToblerHikingCard(state = state) }
                }

                ToolCategory.METEO -> {
                    item { CelestialEphemerisCard(state = state) }
                    item { ClimateRiskCalculatorCard(state = state) }
                    item { BarometerCalibrationCard(state = state, viewModel = viewModel) }
                }

                ToolCategory.COMINT -> {
                    item { MorseBeaconCard(state = state, viewModel = viewModel) }
                    item { EmergencySmsCard(state = state, viewModel = viewModel) }
                }

                ToolCategory.SENSORS -> {
                    item { MagnetometerScannerCard(state = state, viewModel = viewModel) }
                    item { ClinometerCard(state = state) }
                    item { StepDeadReckoningCard(state = state, viewModel = viewModel) }
                }
            }
        }
    }
}

// ============================================================================
// 1) GEO / NAV ARAÇLARI
// ============================================================================

@Composable
private fun CoordinateConverterCard(
    state: NoxaUiState,
    viewModel: NoxaViewModel
) {
    val colors = NoxaThemeTokens.colors
    var coordInput by rememberSaveable { mutableStateOf("36.8969, 30.7133") }
    val parsed: GeoPoint? = remember(coordInput) { GeoCore.parseCoordinatePair(coordInput) }

    TacticalCard(
        title = "KOORDİNAT DÖNÜŞTÜRÜCÜ & SRTM PAFTA",
        trailingBadge = if (parsed != null) "GEÇERLİ" else "FORMAT",
        badgeColor = if (parsed != null) colors.statusOk else colors.statusWarn
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            TacticalTextField(
                value = coordInput,
                onValueChange = { coordInput = it },
                label = "Enlem, Boylam (WGS84 DD)",
                modifier = Modifier.weight(1f)
            )
            OutlinedButton(
                onClick = {
                    val lat = state.gnss.latitude
                    val lon = state.gnss.longitude
                    if (lat != null && lon != null) {
                        coordInput = String.format(Locale.US, "%.5f, %.5f", lat, lon)
                    }
                },
                enabled = state.gnss.hasFix,
                border = BorderStroke(1.dp, colors.border),
                shape = RoundedCornerShape(6.dp),
                contentPadding = PaddingValues(horizontal = 10.dp, vertical = 14.dp)
            ) {
                Text("GPS AL", style = MaterialTheme.typography.labelSmall)
            }
        }

        Spacer(modifier = Modifier.height(8.dp))

        if (parsed == null) {
            Text(
                text = "Örnek: 39.9208, 32.8541 veya 40.4831 40.9964",
                style = MaterialTheme.typography.bodySmall,
                color = colors.statusWarn
            )
        } else {
            val mgrs = GeoCore.toMgrs(parsed.lat, parsed.lon, 4)
            val utm = GeoCore.formatUtm(parsed.lat, parsed.lon)
            val dms = GeoCore.toWgs84Dms(parsed.lat, parsed.lon)
            val maiden = GeoCore.toMaidenhead(parsed.lat, parsed.lon)
            val dec = GeoCore.magneticDeclination(parsed.lat, parsed.lon)
            val srtmCenter = viewModel.safPackManager.srtmTileName(parsed.lat, parsed.lon)
            val srtmNeighbors = viewModel.safPackManager.requiredSrtmTiles(parsed.lat, parsed.lon, includeNeighbors = true)
            val matchingPacks = viewModel.safPackManager.findPacksForLocation(
                parsed.lat,
                parsed.lon,
                state.safSummary.packs
            )

            TelemetryGridRow("MGRS (10m)", mgrs, "Maidenhead", maiden)
            TelemetryGridRow("UTM / UPS", utm, "WMM Sapma", String.format(Locale.US, "%+.2f°", dec))
            TelemetryGridRow("WGS84 DMS", dms, "Merkez .hgt", srtmCenter)

            Spacer(modifier = Modifier.height(6.dp))
            Text(
                text = "3x3 SRTM Paftaları: ${srtmNeighbors.joinToString(", ")}",
                style = MaterialTheme.typography.labelSmall,
                color = colors.textSecondary
            )
            Text(
                text = if (matchingPacks.isNotEmpty()) {
                    "Kapsayan SAF Paket: ${matchingPacks.joinToString { it.manifest.name }}"
                } else {
                    "Bu koordinatı kapsayan kurulu SAF paketi yok."
                },
                style = MaterialTheme.typography.labelSmall,
                color = if (matchingPacks.isNotEmpty()) colors.statusOk else colors.textSecondary
            )
        }
    }
}

@Composable
private fun ResectionCalculatorCard(state: NoxaUiState) {
    val colors = NoxaThemeTokens.colors
    var forwardMode by rememberSaveable { mutableStateOf(false) }
    var p1Text by rememberSaveable { mutableStateOf("40.4830, 40.9960") }
    var az1Text by rememberSaveable { mutableStateOf("315") }
    var p2Text by rememberSaveable { mutableStateOf("40.5100, 41.0400") }
    var az2Text by rememberSaveable { mutableStateOf("40") }
    var result by remember { mutableStateOf<ResectionResult?>(null) }

    TacticalCard(
        title = if (forwardMode) "İLERİ KESTİRME (HEDEF KONUMU)" else "AZİMUT KESİŞTİRME (RESECTION)",
        trailingBadge = "2 NOKTA",
        badgeColor = colors.statusInfo
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = if (forwardMode) {
                    "İki gözlem noktasından hedefe alınan gerçek azimut"
                } else {
                    "Konumundan bilinen P1 ve P2 nirengilerine alınan gerçek azimut"
                },
                style = MaterialTheme.typography.labelSmall,
                color = colors.textSecondary,
                modifier = Modifier.weight(1f)
            )
            Spacer(modifier = Modifier.width(8.dp))
            OutlinedButton(
                onClick = {
                    forwardMode = !forwardMode
                    result = null
                },
                border = BorderStroke(1.dp, colors.border),
                shape = RoundedCornerShape(6.dp),
                contentPadding = PaddingValues(horizontal = 8.dp, vertical = 4.dp)
            ) {
                Text(if (forwardMode) "RESECTION" else "INTERSECTION", style = MaterialTheme.typography.labelSmall)
            }
        }

        Spacer(modifier = Modifier.height(8.dp))

        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            TacticalTextField(
                value = p1Text,
                onValueChange = { p1Text = it },
                label = "P1 (lat, lon)",
                modifier = Modifier.weight(1.7f)
            )
            TacticalTextField(
                value = az1Text,
                onValueChange = { az1Text = it },
                label = "Azimut 1 (°)",
                keyboardType = KeyboardType.Decimal,
                modifier = Modifier.weight(1f)
            )
        }

        Spacer(modifier = Modifier.height(6.dp))

        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            TacticalTextField(
                value = p2Text,
                onValueChange = { p2Text = it },
                label = "P2 (lat, lon)",
                modifier = Modifier.weight(1.7f)
            )
            TacticalTextField(
                value = az2Text,
                onValueChange = { az2Text = it },
                label = "Azimut 2 (°)",
                keyboardType = KeyboardType.Decimal,
                modifier = Modifier.weight(1f)
            )
        }

        Spacer(modifier = Modifier.height(8.dp))

        Button(
            onClick = {
                val p1 = GeoCore.parseCoordinatePair(p1Text)
                val p2 = GeoCore.parseCoordinatePair(p2Text)
                val a1 = az1Text.replace(",", ".").toDoubleOrNull()
                val a2 = az2Text.replace(",", ".").toDoubleOrNull()
                result = if (p1 == null || p2 == null || a1 == null || a2 == null) {
                    ResectionResult(valid = false, warning = "Koordinat veya azimut girdisi geçersiz.")
                } else if (forwardMode) {
                    GeoCore.intersectionTwoPoints(p1, a1, p2, a2)
                } else {
                    GeoCore.resectionTwoPoints(p1, a1, p2, a2)
                }
            },
            colors = ButtonDefaults.buttonColors(containerColor = colors.accent, contentColor = colors.background),
            shape = RoundedCornerShape(6.dp),
            modifier = Modifier.fillMaxWidth()
        ) {
            Icon(Icons.Default.Calculate, contentDescription = null, modifier = Modifier.size(16.dp))
            Spacer(modifier = Modifier.width(6.dp))
            Text("KESİŞİMİ HESAPLA", style = MaterialTheme.typography.labelLarge)
        }

        result?.let { res ->
            Spacer(modifier = Modifier.height(8.dp))
            HorizontalDivider(color = colors.border)
            Spacer(modifier = Modifier.height(8.dp))

            if (res.valid && res.position != null) {
                val pos = res.position
                val formatted = GeoCore.formatCoordinate(pos.lat, pos.lon, state.config.coordFormat)
                Text(
                    text = formatted,
                    style = MaterialTheme.typography.titleSmall,
                    color = colors.statusOk
                )
                Text(
                    text = "DD: ${GeoCore.toWgs84Dd(pos.lat, pos.lon)}",
                    style = MaterialTheme.typography.labelSmall,
                    color = colors.textSecondary
                )
                Spacer(modifier = Modifier.height(4.dp))
                TelemetryGridRow(
                    "Kesişim Açısı",
                    String.format(Locale.US, "%.1f°", res.intersectionAngleDeg),
                    "P1 / P2 Mesafe",
                    "${GeoCore.formatDistance(res.distanceFromP1Meters, state.config.unitSystem)} / ${GeoCore.formatDistance(res.distanceFromP2Meters, state.config.unitSystem)}"
                )
            }
            if (!res.warning.isNullOrBlank()) {
                Text(
                    text = res.warning,
                    style = MaterialTheme.typography.bodySmall,
                    color = if (res.valid) colors.statusWarn else colors.statusDanger
                )
            }
        }
    }
}

@Composable
private fun ToblerHikingCard(state: NoxaUiState) {
    val colors = NoxaThemeTokens.colors
    var distanceMetersText by rememberSaveable { mutableStateOf("5000") }
    var elevDeltaText by rememberSaveable { mutableStateOf("450") }

    val distM = distanceMetersText.replace(",", ".").toDoubleOrNull()?.coerceAtLeast(0.0)
    val deltaM = elevDeltaText.replace(",", ".").toDoubleOrNull() ?: 0.0
    val minutes = if (distM != null && distM > 0.0) {
        GeoCore.toblerHikingTimeMinutes(distM, deltaM)
    } else {
        null
    }

    TacticalCard(title = "TOBLER YÜRÜYÜŞ SÜRESİ & EĞİM") {
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            TacticalTextField(
                value = distanceMetersText,
                onValueChange = { distanceMetersText = it },
                label = "Yatay Mesafe (m)",
                keyboardType = KeyboardType.Decimal,
                modifier = Modifier.weight(1f)
            )
            TacticalTextField(
                value = elevDeltaText,
                onValueChange = { elevDeltaText = it },
                label = "İrtifa Farkı (+ / - m)",
                keyboardType = KeyboardType.Decimal,
                modifier = Modifier.weight(1f)
            )
        }

        if (minutes != null && distM != null && distM > 0.0) {
            val hrs = (minutes / 60.0).toInt()
            val remMin = (minutes % 60.0).toInt()
            val slopePct = (deltaM / distM) * 100.0
            val avgSpeedKmh = (distM / 1000.0) / (minutes / 60.0).coerceAtLeast(0.001)
            Spacer(modifier = Modifier.height(8.dp))
            TelemetryGridRow(
                "Tahmini Süre",
                "${hrs}s ${remMin}dk (${minutes.toInt()} dk)",
                "Ortalama Hız",
                String.format(Locale.US, "%.2f km/s (Eğim %+.1f%%)", avgSpeedKmh, slopePct)
            )
        }
    }
}

// ============================================================================
// 2) METEO & GÖK TAKVİMİ ARAÇLARI
// ============================================================================

@Composable
private fun CelestialEphemerisCard(state: NoxaUiState) {
    val colors = NoxaThemeTokens.colors
    val lat = state.gnss.latitude ?: 36.8969
    val lon = state.gnss.longitude ?: 30.7133
    val fromGps = state.gnss.hasFix

    val sun = GeoCore.solarPosition(lat, lon)
    val moon = GeoCore.lunarPhase()
    val panelTilt = GeoCore.optimalSolarPanelTiltDeg(lat)

    TacticalCard(
        title = "GÜNEŞ PUSULASI, AY FAZI & SOLAR AÇI",
        trailingBadge = if (fromGps) "CANLI GPS" else "VARSAYILAN",
        badgeColor = if (fromGps) colors.statusOk else colors.statusWarn
    ) {
        TelemetryGridRow(
            "Güneş Azimutu",
            GeoCore.formatAngle(sun.azimuthDeg, state.config.angleUnit),
            "Güneş Yüksekliği",
            String.format(Locale.US, "%+.1f° (%s)", sun.elevationDeg, if (sun.isAboveHorizon) "Gündüz" else "Ufuk Altı")
        )
        TelemetryGridRow(
            "Ay Fazı",
            "${moon.phaseNameTr} (%${moon.illuminationPercent})",
            "Optimum Solar Eğim",
            String.format(Locale.US, "%.1f° (%s)", panelTilt, if (lat >= 0.0) "Güneye" else "Kuzeye")
        )
        Spacer(modifier = Modifier.height(4.dp))
        Text(
            text = "Konum referansı: ${GeoCore.toWgs84Dd(lat, lon)} — Çevrimdışı astronomi hesabı",
            style = MaterialTheme.typography.labelSmall,
            color = colors.textSecondary
        )
    }
}

@Composable
private fun ClimateRiskCalculatorCard(state: NoxaUiState) {
    val colors = NoxaThemeTokens.colors
    var tempText by rememberSaveable { mutableStateOf("-4.0") }
    var windText by rememberSaveable { mutableStateOf("28") }
    var humidityText by rememberSaveable { mutableStateOf("65") }

    val tempC = tempText.replace(",", ".").toDoubleOrNull()
    val windKmh = windText.replace(",", ".").toDoubleOrNull()?.coerceAtLeast(0.0)
    val humPct = humidityText.replace(",", ".").toDoubleOrNull()?.coerceIn(1.0, 100.0)

    TacticalCard(title = "İKLİM RİSKİ (RÜZGAR SOĞUĞU / ISI / ÇİĞ)") {
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            TacticalTextField(
                value = tempText,
                onValueChange = { tempText = it },
                label = "Sıcaklık (°C)",
                keyboardType = KeyboardType.Decimal,
                modifier = Modifier.weight(1f)
            )
            TacticalTextField(
                value = windText,
                onValueChange = { windText = it },
                label = "Rüzgar (km/s)",
                keyboardType = KeyboardType.Decimal,
                modifier = Modifier.weight(1f)
            )
        }
        Spacer(modifier = Modifier.height(6.dp))
        TacticalTextField(
            value = humidityText,
            onValueChange = { humidityText = it },
            label = "Nem (%)",
            keyboardType = KeyboardType.Decimal,
            modifier = Modifier.fillMaxWidth()
        )

        if (tempC != null && windKmh != null && humPct != null) {
            val wc = GeoCore.windChillCelsius(tempC, windKmh)
            val hi = GeoCore.heatIndexCelsius(tempC, humPct)
            val dp = GeoCore.dewPointCelsius(tempC, humPct)
            val wb = GeoCore.wetBulbCelsius(tempC, humPct)
            val frostRisk = GeoCore.frostbiteRiskLabel(wc)
            val unit = state.config.unitSystem

            Spacer(modifier = Modifier.height(8.dp))
            TelemetryGridRow(
                "Rüzgar Soğuğu",
                GeoCore.formatTemperature(wc, unit),
                "Isı İndeksi",
                GeoCore.formatTemperature(hi, unit),
                leftColor = if (wc <= -10.0) colors.statusDanger else colors.textPrimary,
                rightColor = if (hi >= 35.0) colors.statusDanger else colors.textPrimary
            )
            TelemetryGridRow(
                "Çiğ Noktası",
                GeoCore.formatTemperature(dp, unit),
                "Islak Termometre",
                GeoCore.formatTemperature(wb, unit),
                rightColor = if (wb >= 30.0) colors.statusDanger else colors.textPrimary
            )
            Spacer(modifier = Modifier.height(4.dp))
            Text(
                text = "Donma Değerlendirmesi: $frostRisk",
                style = MaterialTheme.typography.bodySmall,
                color = if (wc <= -10.0) colors.statusWarn else colors.textSecondary
            )
        }
    }
}

@Composable
private fun BarometerCalibrationCard(
    state: NoxaUiState,
    viewModel: NoxaViewModel
) {
    val colors = NoxaThemeTokens.colors
    val s = state.sensors
    var knownAltText by rememberSaveable { mutableStateOf("1000") }

    TacticalCard(
        title = "BAROMETRE İRTİFA KALİBRASYONU",
        trailingBadge = if (s.hasBarometer) "AKTİF" else "DONANIM YOK",
        badgeColor = if (s.hasBarometer) colors.statusOk else colors.disabledText
    ) {
        if (!s.hasBarometer) {
            Text(
                text = "Bu cihazda fiziksel basınç sensörü (TYPE_PRESSURE) bulunmuyor. Envanter koşullu (Sınıf B) olarak devre dışı.",
                style = MaterialTheme.typography.bodySmall,
                color = colors.disabledText
            )
            return@TacticalCard
        }

        TelemetryGridRow(
            "Anlık Basınç",
            s.pressureHpa?.let { String.format(Locale.US, "%.2f hPa", it) } ?: "--",
            "QNH Deniz Ref.",
            String.format(Locale.US, "%.1f hPa", s.seaLevelPressureHpa)
        )
        TelemetryGridRow(
            "Barometrik İrtifa",
            s.barometricAltitudeMeters?.let { GeoCore.formatAltitude(it.toDouble(), state.config.unitSystem) } ?: "--",
            "Eğilim Penceresi",
            "${s.baroWindowMinutes} dk (${s.baroTrend.label})"
        )

        Spacer(modifier = Modifier.height(8.dp))
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            TacticalTextField(
                value = knownAltText,
                onValueChange = { knownAltText = it },
                label = "Bilinen İrtifa (m)",
                keyboardType = KeyboardType.Decimal,
                modifier = Modifier.weight(1f)
            )
            OutlinedButton(
                onClick = {
                    val alt = knownAltText.replace(",", ".").toFloatOrNull()
                    if (alt != null) viewModel.calibrateBarometer(alt)
                },
                border = BorderStroke(1.dp, colors.accent),
                shape = RoundedCornerShape(6.dp)
            ) {
                Text("KALİBRE ET", color = colors.accent, style = MaterialTheme.typography.labelLarge)
            }
        }
    }
}

// ============================================================================
// 3) COMINT ARAÇLARI (MORS + ACİL MGRS SMS)
// ============================================================================

@Composable
private fun MorseBeaconCard(
    state: NoxaUiState,
    viewModel: NoxaViewModel
) {
    val colors = NoxaThemeTokens.colors
    val beacon = state.morseBeacon
    var messageInput by rememberSaveable { mutableStateOf("SOS") }
    var useTorch by rememberSaveable { mutableStateOf(true) }
    var loopEnabled by rememberSaveable { mutableStateOf(true) }

    TacticalCard(
        title = "COMINT / FLAŞ & EKRAN MORS KODU",
        trailingBadge = if (beacon.active) "YAYINDA" else "HAZIR",
        badgeColor = if (beacon.active) colors.statusDanger else colors.textSecondary
    ) {
        // Ekran Mors işaret kutusu (flaşsız veya gece düşük görünürlükte ekran yayını)
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(48.dp)
                .background(
                    color = if (beacon.screenLit) Color.White else colors.surfaceElevated,
                    shape = RoundedCornerShape(6.dp)
                ),
            contentAlignment = Alignment.Center
        ) {
            Text(
                text = if (beacon.active) {
                    if (beacon.screenLit) "■ IŞIK AÇIK ■ (${beacon.currentText})" else "· BEKLEME · (${beacon.currentText})"
                } else {
                    "EKRAN / FLAŞ MORS SİNYAL ALANI (${state.config.tuning.morseDotDurationMs} ms birim)"
                },
                style = MaterialTheme.typography.labelLarge,
                color = if (beacon.screenLit) Color.Black else colors.textSecondary
            )
        }

        Spacer(modifier = Modifier.height(8.dp))

        TacticalTextField(
            value = messageInput,
            onValueChange = { messageInput = it },
            label = "Mors Mesajı (A-Z, 0-9)",
            modifier = Modifier.fillMaxWidth()
        )

        Spacer(modifier = Modifier.height(6.dp))

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("Flaş (Torch)", style = MaterialTheme.typography.bodySmall, color = colors.textPrimary)
                Spacer(modifier = Modifier.width(6.dp))
                Switch(
                    checked = useTorch,
                    onCheckedChange = { useTorch = it },
                    colors = SwitchDefaults.colors(checkedTrackColor = colors.accent)
                )
            }
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("Sürekli Döngü", style = MaterialTheme.typography.bodySmall, color = colors.textPrimary)
                Spacer(modifier = Modifier.width(6.dp))
                Switch(
                    checked = loopEnabled,
                    onCheckedChange = { loopEnabled = it },
                    colors = SwitchDefaults.colors(checkedTrackColor = colors.accent)
                )
            }
        }

        if (!beacon.lastError.isNullOrBlank()) {
            Text(
                text = beacon.lastError,
                style = MaterialTheme.typography.labelSmall,
                color = colors.statusWarn
            )
        }

        Spacer(modifier = Modifier.height(8.dp))

        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            if (beacon.active) {
                Button(
                    onClick = { viewModel.stopMorseBeacon() },
                    colors = ButtonDefaults.buttonColors(containerColor = colors.statusDanger, contentColor = Color.White),
                    shape = RoundedCornerShape(6.dp),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Icon(Icons.Default.Stop, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(modifier = Modifier.width(6.dp))
                    Text("MORS YAYININI DURDUR", style = MaterialTheme.typography.labelLarge)
                }
            } else {
                Button(
                    onClick = { viewModel.startMorseBeacon(messageInput, loop = loopEnabled, useTorch = useTorch) },
                    colors = ButtonDefaults.buttonColors(containerColor = colors.accent, contentColor = colors.background),
                    shape = RoundedCornerShape(6.dp),
                    modifier = Modifier.weight(1f)
                ) {
                    Icon(
                        imageVector = if (useTorch) Icons.Default.FlashlightOn else Icons.Default.FlashlightOff,
                        contentDescription = null,
                        modifier = Modifier.size(16.dp)
                    )
                    Spacer(modifier = Modifier.width(6.dp))
                    Text("GÖNDER", style = MaterialTheme.typography.labelLarge)
                }
                OutlinedButton(
                    onClick = { viewModel.startMorseBeacon("SOS", loop = true, useTorch = useTorch) },
                    border = BorderStroke(1.dp, colors.statusDanger),
                    shape = RoundedCornerShape(6.dp),
                    modifier = Modifier.weight(1f)
                ) {
                    Text("ACİL SOS", color = colors.statusDanger, style = MaterialTheme.typography.labelLarge)
                }
            }
        }
    }
}

@Composable
private fun EmergencySmsCard(
    state: NoxaUiState,
    viewModel: NoxaViewModel
) {
    val colors = NoxaThemeTokens.colors
    var numberInput by remember(state.config.emergencySmsNumber) {
        mutableStateOf(state.config.emergencySmsNumber)
    }
    val preview = viewModel.buildFormattedEmergencySms()
    val pendingCount = state.smsQueue.count { !it.sent }
    val fmt = remember { SimpleDateFormat("HH:mm:ss", Locale.US) }

    TacticalCard(
        title = "ACİL MGRS SMS KUYRUĞU",
        trailingBadge = if (pendingCount > 0) "$pendingCount BEKLİYOR" else "BOŞ",
        badgeColor = if (pendingCount > 0) colors.statusWarn else colors.textSecondary
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            TacticalTextField(
                value = numberInput,
                onValueChange = { numberInput = it },
                label = "Alıcı Numara (+905...)",
                keyboardType = KeyboardType.Phone,
                modifier = Modifier.weight(1f)
            )
            OutlinedButton(
                onClick = { viewModel.setEmergencySmsNumber(numberInput) },
                border = BorderStroke(1.dp, colors.border),
                shape = RoundedCornerShape(6.dp)
            ) {
                Text("KAYDET", style = MaterialTheme.typography.labelSmall)
            }
        }

        Spacer(modifier = Modifier.height(8.dp))
        Text("Mesaj Önizleme:", style = MaterialTheme.typography.labelSmall, color = colors.textSecondary)
        Surface(
            color = colors.surfaceElevated,
            shape = RoundedCornerShape(6.dp),
            border = BorderStroke(1.dp, colors.border),
            modifier = Modifier
                .fillMaxWidth()
                .padding(top = 4.dp)
        ) {
            Text(
                text = preview,
                style = MaterialTheme.typography.bodySmall,
                color = colors.textPrimary,
                modifier = Modifier.padding(8.dp)
            )
        }

        Spacer(modifier = Modifier.height(8.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Button(
                onClick = { viewModel.enqueueOrSendEmergencySms(destinationOverride = numberInput, customBody = preview) },
                colors = ButtonDefaults.buttonColors(containerColor = colors.accent, contentColor = colors.background),
                shape = RoundedCornerShape(6.dp),
                modifier = Modifier.weight(1f)
            ) {
                Icon(Icons.Default.Send, contentDescription = null, modifier = Modifier.size(15.dp))
                Spacer(modifier = Modifier.width(6.dp))
                Text("MGRS SMS AT", style = MaterialTheme.typography.labelLarge)
            }
            OutlinedButton(
                onClick = { viewModel.flushSmsQueue() },
                enabled = pendingCount > 0,
                border = BorderStroke(1.dp, colors.border),
                shape = RoundedCornerShape(6.dp),
                modifier = Modifier.weight(1f)
            ) {
                Text("KUYRUĞU BOŞALT", style = MaterialTheme.typography.labelLarge)
            }
        }

        if (state.smsQueue.isNotEmpty()) {
            Spacer(modifier = Modifier.height(8.dp))
            HorizontalDivider(color = colors.border)
            Spacer(modifier = Modifier.height(6.dp))
            state.smsQueue.take(4).forEach { msg ->
                Text(
                    text = "${fmt.format(Date(msg.createdAtMs))} • ${msg.destination} — ${msg.statusText}",
                    style = MaterialTheme.typography.labelSmall,
                    color = if (msg.sent) colors.statusOk else colors.statusWarn
                )
            }
        }
    }
}

// ============================================================================
// 4) FİZİKSEL SENSÖR ARAÇLARI
// ============================================================================

@Composable
private fun MagnetometerScannerCard(
    state: NoxaUiState,
    viewModel: NoxaViewModel
) {
    val colors = NoxaThemeTokens.colors
    val s = state.sensors
    val delta = s.magneticDeltaUt ?: 0f
    val anomalyHigh = abs(delta) >= 25f

    TacticalCard(
        title = "MANYETOMETRE (YAKLAŞIK METAL / KABLO)",
        trailingBadge = if (s.hasMagnetometer) "SINIF C" else "YOK",
        badgeColor = when {
            !s.hasMagnetometer -> colors.disabledText
            anomalyHigh -> colors.statusWarn
            else -> colors.statusInfo
        }
    ) {
        if (!s.hasMagnetometer) {
            Text(
                text = "Fiziksel manyetometre yok. Araç devre dışı.",
                style = MaterialTheme.typography.bodySmall,
                color = colors.disabledText
            )
            return@TacticalCard
        }

        TelemetryGridRow(
            "Toplam Alan",
            s.magneticFieldUt?.let { String.format(Locale.US, "%.1f µT", it) } ?: "--",
            "Referans Sapma",
            s.magneticDeltaUt?.let { String.format(Locale.US, "%+.1f µT", it) } ?: "--",
            rightColor = if (anomalyHigh) colors.statusWarn else colors.statusOk
        )
        Text(
            text = "Not: Dünya manyetik alanı ~40–60 µT civarındadır. Yalnızca yakın mesafe ferromanyetik anomali göstergesidir.",
            style = MaterialTheme.typography.labelSmall,
            color = colors.textSecondary
        )
        Spacer(modifier = Modifier.height(8.dp))
        OutlinedButton(
            onClick = { viewModel.tareMagnetometer() },
            border = BorderStroke(1.dp, colors.accent),
            shape = RoundedCornerShape(6.dp),
            modifier = Modifier.fillMaxWidth()
        ) {
            Text("ORTAMI SIFIRLA (TARE)", color = colors.accent, style = MaterialTheme.typography.labelLarge)
        }
    }
}

@Composable
private fun ClinometerCard(state: NoxaUiState) {
    val colors = NoxaThemeTokens.colors
    val s = state.sensors
    val elev = s.clinometerElevationDeg
    val avalancheZone = elev != null && abs(elev) in 30f..45f

    TacticalCard(
        title = "KLİNOMETRE & EĞİM / ÇIĞ AÇISI",
        trailingBadge = if (avalancheZone) "30-45° RİSK" else "CANLI",
        badgeColor = if (avalancheZone) colors.statusDanger else colors.statusOk
    ) {
        TelemetryGridRow(
            "Bakış Eğimi",
            elev?.let { String.format(Locale.US, "%+.1f°", it) } ?: "--",
            "Jiroskop",
            if (s.hasGyroscope) "Mevcut" else "Yok (İvmeölçer)",
            leftColor = if (avalancheZone) colors.statusDanger else colors.textPrimary
        )
        TelemetryGridRow(
            "Pitch (Yunuslama)",
            s.pitchDeg?.let { String.format(Locale.US, "%+.1f°", it) } ?: "--",
            "Roll (Yatma)",
            s.rollDeg?.let { String.format(Locale.US, "%+.1f°", it) } ?: "--"
        )
        if (avalancheZone) {
            Spacer(modifier = Modifier.height(4.dp))
            Text(
                text = "Uyarı: Ölçülen eğim 30°–45° aralığında (kış koşullarında kritik çığ eğim bandı).",
                style = MaterialTheme.typography.bodySmall,
                color = colors.statusDanger
            )
        }
    }
}

@Composable
private fun StepDeadReckoningCard(
    state: NoxaUiState,
    viewModel: NoxaViewModel
) {
    val colors = NoxaThemeTokens.colors
    val s = state.sensors

    TacticalCard(
        title = "ADIM TABANLI ÖLÜ HESAP (DEAD RECKONING)",
        trailingBadge = if (s.hasStepCounter) "SINIF B" else "DONANIM YOK",
        badgeColor = if (s.hasStepCounter) colors.statusOk else colors.disabledText
    ) {
        if (!s.hasStepCounter) {
            Text(
                text = "TYPE_STEP_COUNTER donanım sensörü bu cihazda yok. Ölü hesap katmanı devre dışı.",
                style = MaterialTheme.typography.bodySmall,
                color = colors.disabledText
            )
            return@TacticalCard
        }

        TelemetryGridRow(
            "Oturum Adımı",
            "${s.sessionSteps} adım",
            "Tahmini Mesafe",
            GeoCore.formatDistance(s.estimatedWalkedMeters.toDouble(), state.config.unitSystem)
        )

        Spacer(modifier = Modifier.height(6.dp))
        Text(
            text = "Adım Boyu: ${String.format(Locale.US, "%.2f", s.strideLengthMeters)} m",
            style = MaterialTheme.typography.labelSmall,
            color = colors.textSecondary
        )
        Slider(
            value = s.strideLengthMeters,
            onValueChange = { viewModel.setStrideLength(it) },
            valueRange = 0.40f..1.20f,
            colors = SliderDefaults.colors(
                thumbColor = colors.accent,
                activeTrackColor = colors.accent
            )
        )

        OutlinedButton(
            onClick = { viewModel.resetStepCounter() },
            border = BorderStroke(1.dp, colors.border),
            shape = RoundedCornerShape(6.dp),
            modifier = Modifier.fillMaxWidth()
        ) {
            Text("OTURUM ADIMINI SIFIRLA", style = MaterialTheme.typography.labelLarge)
        }
    }
}

@Composable
internal fun TacticalTextField(
    value: String,
    onValueChange: (String) -> Unit,
    label: String,
    modifier: Modifier = Modifier,
    keyboardType: KeyboardType = KeyboardType.Text,
    singleLine: Boolean = true
) {
    val colors = NoxaThemeTokens.colors
    OutlinedTextField(
        value = value,
        onValueChange = onValueChange,
        label = { Text(label, style = MaterialTheme.typography.labelSmall) },
        singleLine = singleLine,
        textStyle = MaterialTheme.typography.bodySmall.copy(color = colors.textPrimary),
        keyboardOptions = KeyboardOptions(keyboardType = keyboardType),
        colors = OutlinedTextFieldDefaults.colors(
            focusedBorderColor = colors.accent,
            unfocusedBorderColor = colors.border,
            focusedLabelColor = colors.accent,
            unfocusedLabelColor = colors.textSecondary,
            cursorColor = colors.accent,
            focusedContainerColor = colors.surfaceElevated,
            unfocusedContainerColor = colors.surfaceElevated
        ),
        modifier = modifier
    )
}

@Composable
private fun AcousticSirenAndStormCard(viewModel: NoxaViewModel) {
    val colors = NoxaThemeTokens.colors
    val acoustic by viewModel.acousticState.collectAsState()

    TacticalCard(
        title = "AKUSTİK KURTARMA SİRENİ & FIRTINA ÖLÇER",
        trailingBadge = if (acoustic.sirenMode != SirenMode.OFF) "ÇALIYOR" else "HAZIR",
        badgeColor = if (acoustic.sirenMode != SirenMode.OFF) colors.statusDanger else colors.statusOk
    ) {
        if (acoustic.sirenMode != SirenMode.OFF) {
            Button(
                onClick = { viewModel.stopRescueSiren() },
                colors = ButtonDefaults.buttonColors(containerColor = colors.statusDanger, contentColor = Color.White),
                modifier = Modifier.fillMaxWidth()
            ) {
                Icon(Icons.Default.VolumeOff, contentDescription = null, modifier = Modifier.size(16.dp))
                Spacer(modifier = Modifier.width(6.dp))
                Text("SİRENİ DURDUR", maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
        } else {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Button(
                    onClick = { viewModel.startRescueSiren(SirenMode.SOS_WHISTLE) },
                    colors = ButtonDefaults.buttonColors(containerColor = colors.statusDanger, contentColor = Color.White),
                    modifier = Modifier.weight(1f)
                ) {
                    Icon(Icons.Default.VolumeUp, contentDescription = null, modifier = Modifier.size(15.dp))
                    Spacer(modifier = Modifier.width(4.dp))
                    Text("SOS DÜDÜK", maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
                OutlinedButton(
                    onClick = { viewModel.startRescueSiren(SirenMode.RESCUE_SWEEP) },
                    border = BorderStroke(1.dp, colors.statusWarn),
                    modifier = Modifier.weight(1f)
                ) {
                    Text("KURTARMA SİRENİ", color = colors.statusWarn, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
            }
        }

        Spacer(modifier = Modifier.height(10.dp))
        HorizontalDivider(color = colors.border)
        Spacer(modifier = Modifier.height(8.dp))
        Text("Yıldırım / fırtına mesafe ölçümü", style = MaterialTheme.typography.labelLarge, color = colors.textPrimary)
        Spacer(modifier = Modifier.height(6.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            OutlinedButton(
                onClick = { viewModel.markLightningFlash() },
                border = BorderStroke(1.dp, colors.statusWarn),
                modifier = Modifier.weight(1f)
            ) {
                Icon(Icons.Default.Bolt, contentDescription = null, tint = colors.statusWarn, modifier = Modifier.size(15.dp))
                Spacer(modifier = Modifier.width(4.dp))
                Text("ŞİMŞEK ÇAKTI", maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
            Button(
                onClick = { viewModel.markThunderHeard() },
                enabled = acoustic.lightningWaitingForThunder,
                colors = ButtonDefaults.buttonColors(containerColor = colors.accent, contentColor = colors.background),
                modifier = Modifier.weight(1f)
            ) {
                Text("GÖK GÜRLEDİ", maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
        }
        acoustic.lastStormDistanceMeters?.let { distance ->
            Spacer(modifier = Modifier.height(6.dp))
            Text(
                text = String.format(
                    Locale.US,
                    "Yaklaşık %.2f km (%.1f sn) — %s",
                    distance / 1000.0,
                    acoustic.lastStormElapsedSec ?: 0.0,
                    acoustic.stormTrendNote.orEmpty()
                ),
                style = MaterialTheme.typography.bodySmall,
                color = if (distance < 3000.0) colors.statusDanger else colors.statusInfo
            )
        }
        Text(
            "Bu ölçüm yaklaşık mesafedir; güvenli kapalı alan ve resmi uyarıları önceliklendirin.",
            style = MaterialTheme.typography.labelSmall,
            color = colors.textSecondary
        )
    }
}

@Composable
private fun SafetyShieldCard(viewModel: NoxaViewModel) {
    val colors = NoxaThemeTokens.colors
    val safety by viewModel.safetyState.collectAsState()

    TacticalCard(
        title = "GÜVENLİK KALKANI",
        trailingBadge = if (safety.deadManArmed || safety.impactDetectionArmed) "AKTİF" else "PASİF",
        badgeColor = if (safety.deadManArmed || safety.impactDetectionArmed) colors.statusOk else colors.textSecondary
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text("Darbe algılama (isteğe bağlı)", style = MaterialTheme.typography.bodySmall, color = colors.textPrimary)
                Text(
                    "Darbe ve hareketsizlik algılanırsa iptal edilebilir geri sayım başlatır.",
                    style = MaterialTheme.typography.labelSmall,
                    color = colors.textSecondary
                )
            }
            Switch(
                checked = safety.impactDetectionArmed,
                onCheckedChange = { viewModel.toggleImpactDetection(it) },
                colors = SwitchDefaults.colors(checkedTrackColor = colors.accent)
            )
        }

        Spacer(modifier = Modifier.height(8.dp))
        HorizontalDivider(color = colors.border)
        Spacer(modifier = Modifier.height(8.dp))
        if (safety.deadManArmed) {
            val minutes = safety.deadManRemainingSec / 60
            val seconds = safety.deadManRemainingSec % 60
            Text(
                text = String.format(Locale.US, "Geri bildirim süresi: %02d:%02d", minutes, seconds),
                style = MaterialTheme.typography.titleSmall,
                color = colors.statusWarn
            )
            Spacer(modifier = Modifier.height(6.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Button(
                    onClick = { viewModel.checkInDeadMan(60) },
                    colors = ButtonDefaults.buttonColors(containerColor = colors.statusOk, contentColor = colors.background),
                    modifier = Modifier.weight(1f)
                ) {
                    Text("İYİYİM (+60 DK)", maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
                OutlinedButton(
                    onClick = { viewModel.disarmDeadMan() },
                    border = BorderStroke(1.dp, colors.border),
                    modifier = Modifier.weight(1f)
                ) {
                    Text("KAPAT", maxLines = 1)
                }
            }
        } else {
            Text(
                "Ölü Adam sayacı (süre dolunca iptal geri sayımı başlar):",
                style = MaterialTheme.typography.labelSmall,
                color = colors.textSecondary
            )
            Spacer(modifier = Modifier.height(6.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                listOf(30, 60, 180).forEach { minutes ->
                    OutlinedButton(
                        onClick = { viewModel.armDeadMan(minutes) },
                        border = BorderStroke(1.dp, colors.accent),
                        contentPadding = PaddingValues(horizontal = 8.dp, vertical = 6.dp),
                        modifier = Modifier.weight(1f)
                    ) {
                        Icon(Icons.Default.Shield, contentDescription = null, tint = colors.accent, modifier = Modifier.size(14.dp))
                        Spacer(modifier = Modifier.width(4.dp))
                        Text("$minutes DK", color = colors.accent, maxLines = 1)
                    }
                }
            }
        }

        Spacer(modifier = Modifier.height(8.dp))
        OutlinedButton(
            onClick = { viewModel.clearVolatileFieldCaches() },
            border = BorderStroke(1.dp, colors.border),
            modifier = Modifier.fillMaxWidth()
        ) {
            Icon(Icons.Default.DeleteSweep, contentDescription = null, modifier = Modifier.size(15.dp))
            Spacer(modifier = Modifier.width(6.dp))
            Text("SİNYAL VE İZ ÖNBELLEĞİNİ TEMİZLE", maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
    }
}

@Composable
private fun IncomingCoordinateTargetCard(viewModel: NoxaViewModel) {
    val colors = NoxaThemeTokens.colors
    var smsInput by rememberSaveable { mutableStateOf("") }
    val extracted = remember(smsInput) { GeoCore.extractGeoPointFromMessage(smsInput) }

    TacticalCard(
        title = "KOORDİNATI PUSULAYA KİLİTLE",
        trailingBadge = if (extracted != null) "ÇÖZÜLDÜ" else "YAPIŞTIR",
        badgeColor = if (extracted != null) colors.statusOk else colors.textSecondary
    ) {
        TacticalTextField(
            value = smsInput,
            onValueChange = { smsInput = it },
            label = "Mesaj veya enlem, boylam yapıştır",
            modifier = Modifier.fillMaxWidth()
        )
        if (extracted != null) {
            Spacer(modifier = Modifier.height(6.dp))
            Text(
                text = "Koordinat: ${GeoCore.toMgrs(extracted.lat, extracted.lon, 4)} " +
                    "(${String.format(Locale.US, "%.5f, %.5f", extracted.lat, extracted.lon)})",
                style = MaterialTheme.typography.bodySmall,
                color = colors.statusOk
            )
            Spacer(modifier = Modifier.height(6.dp))
            Button(
                onClick = { viewModel.setCustomCompassTarget("Mesaj hedefi", extracted.lat, extracted.lon) },
                colors = ButtonDefaults.buttonColors(containerColor = colors.accent, contentColor = colors.background),
                modifier = Modifier.fillMaxWidth()
            ) {
                Text("PUSULAYA HEDEF OLARAK KİLİTLE", maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
        }
    }
}

@Composable
private fun FieldProtocolsListCard() {
    val colors = NoxaThemeTokens.colors
    var expandedCode by rememberSaveable { mutableStateOf("SOĞUK") }

    TacticalCard(
        title = "ÇEVRİMDIŞI SAHA BAŞVURU KARTLARI",
        trailingBadge = "${FieldProtocolCatalog.cards.size} KART",
        badgeColor = colors.statusInfo
    ) {
        FieldProtocolCatalog.cards.forEachIndexed { index, card ->
            val expanded = expandedCode == card.code
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clickable { expandedCode = if (expanded) "" else card.code }
                    .padding(vertical = 4.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = "[${card.code}] ${card.title}",
                    style = MaterialTheme.typography.labelLarge,
                    color = colors.accent,
                    modifier = Modifier.weight(1f)
                )
                Text(if (expanded) "▲" else "▼", color = colors.textSecondary)
            }
            if (expanded) {
                card.bullets.forEach { bullet ->
                    Text(
                        text = "• $bullet",
                        style = MaterialTheme.typography.bodySmall,
                        color = colors.textPrimary,
                        modifier = Modifier.padding(bottom = 3.dp)
                    )
                }
            }
            if (index < FieldProtocolCatalog.cards.lastIndex) {
                HorizontalDivider(color = colors.border, modifier = Modifier.padding(vertical = 6.dp))
            }
        }
        Text(
            "Bilgilendirme amaçlıdır; acil durumda 112 ve yetkili ekiplerin talimatlarını izleyin.",
            style = MaterialTheme.typography.labelSmall,
            color = colors.textSecondary
        )
    }
}
