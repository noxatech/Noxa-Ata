package com.noxa.ata.ui.screens

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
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
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.BatterySaver
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.DeleteForever
import androidx.compose.material.icons.filled.FolderOpen
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.PowerSettingsNew
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Stop
import androidx.compose.material.icons.filled.Verified
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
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
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.noxa.ata.core.config.AngleUnit
import com.noxa.ata.core.config.CoordFormat
import com.noxa.ata.core.config.UnitSystem
import com.noxa.ata.core.config.VisualMode
import com.noxa.ata.core.model.NoxaCatalog
import com.noxa.ata.core.packs.PackVerifyStatus
import com.noxa.ata.core.preflight.PreFlightSeverity
import com.noxa.ata.ui.NoxaUiState
import com.noxa.ata.ui.NoxaViewModel
import com.noxa.ata.ui.theme.NoxaThemeTokens
import java.util.Locale

private enum class ControlSubTab(val label: String) {
    PREFLIGHT("GÖREV ÖNCESİ"),
    MODULES("MODÜLLER"),
    SAF_PACKS("SAF / PAKET"),
    SYSTEM("GÜÇ / SİSTEM")
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun ControlCenterScreen(
    state: NoxaUiState,
    viewModel: NoxaViewModel,
    onPickSafFolder: () -> Unit,
    modifier: Modifier = Modifier
) {
    val colors = NoxaThemeTokens.colors
    var selectedTab by rememberSaveable { mutableStateOf(ControlSubTab.PREFLIGHT) }

    Column(
        modifier = modifier
            .fillMaxSize()
            .background(colors.background)
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .background(colors.surface)
                .horizontalScroll(rememberScrollState())
                .padding(horizontal = 10.dp, vertical = 8.dp),
            horizontalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            ControlSubTab.entries.forEach { tab ->
                val selected = tab == selectedTab
                Surface(
                    color = if (selected) colors.accent.copy(alpha = 0.18f) else colors.surfaceElevated,
                    shape = RoundedCornerShape(6.dp),
                    border = BorderStroke(1.dp, if (selected) colors.accent else colors.border),
                    modifier = Modifier.clickable { selectedTab = tab }
                ) {
                    Box(
                        contentAlignment = Alignment.Center,
                        modifier = Modifier.padding(vertical = 8.dp, horizontal = 14.dp)
                    ) {
                        Text(
                            text = tab.label,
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
            item { FieldSafetyControlsCard(viewModel = viewModel) }
            when (selectedTab) {
                ControlSubTab.PREFLIGHT -> {
                    item { PreFlightControlCard(state = state, viewModel = viewModel) }
                    item { SurvivalTestCard(state = state, viewModel = viewModel) }
                }

                ControlSubTab.MODULES -> {
                    item { OperationalModulesCard(state = state, viewModel = viewModel) }
                    item { ExcludedModulesCard() }
                }

                ControlSubTab.SAF_PACKS -> {
                    item { SafStorageCard(state = state, viewModel = viewModel, onPickSafFolder = onPickSafFolder) }
                    item { ConfigBackupCard(state = state, viewModel = viewModel) }
                }

                ControlSubTab.SYSTEM -> {
                    item { VisualAndUnitsCard(state = state, viewModel = viewModel) }
                    item { ExpertTuningCard(state = state, viewModel = viewModel) }
                }
            }
        }
    }
}

@Composable
private fun FieldSafetyControlsCard(viewModel: NoxaViewModel) {
    val colors = NoxaThemeTokens.colors
    val safety by viewModel.safetyState.collectAsState()
    val acoustic by viewModel.acousticState.collectAsState()

    TacticalCard(
        title = "SAHA GÜVENLİĞİ / ANA KONTROLLER",
        trailingBadge = if (safety.alarmCountdownActive) "ACİL GERİ SAYIM" else "HAZIR",
        badgeColor = if (safety.alarmCountdownActive) colors.statusDanger else colors.statusInfo
    ) {
        Text(
            "Kill switch servisleri, sensörleri, Mors/flaş yayınını, akustik sireni ve güvenlik sayaçlarını durdurur.",
            style = MaterialTheme.typography.bodySmall,
            color = colors.textSecondary
        )
        Spacer(modifier = Modifier.height(8.dp))
        Button(
            onClick = { viewModel.executeMasterKillSwitch() },
            colors = ButtonDefaults.buttonColors(containerColor = colors.statusDanger, contentColor = Color.White),
            shape = RoundedCornerShape(6.dp),
            modifier = Modifier.fillMaxWidth()
        ) {
            Icon(Icons.Default.PowerSettingsNew, contentDescription = null, modifier = Modifier.size(16.dp))
            Spacer(modifier = Modifier.width(6.dp))
            Text("MASTER KILL SWITCH", maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        if (safety.alarmCountdownActive || acoustic.sirenMode != com.noxa.ata.engine.SirenMode.OFF) {
            Spacer(modifier = Modifier.height(6.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                if (safety.alarmCountdownActive) {
                    OutlinedButton(
                        onClick = { viewModel.cancelEmergencyCountdown() },
                        border = BorderStroke(1.dp, colors.statusWarn),
                        modifier = Modifier.weight(1f)
                    ) {
                        Text("GERİ SAYIMI İPTAL ET", maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                }
                if (acoustic.sirenMode != com.noxa.ata.engine.SirenMode.OFF) {
                    OutlinedButton(
                        onClick = { viewModel.stopRescueSiren() },
                        border = BorderStroke(1.dp, colors.border),
                        modifier = Modifier.weight(1f)
                    ) {
                        Icon(Icons.Default.Stop, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(modifier = Modifier.width(4.dp))
                        Text("SİRENİ DURDUR", maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                }
            }
        }
    }
}

@Composable
private fun PreFlightControlCard(
    state: NoxaUiState,
    viewModel: NoxaViewModel
) {
    val colors = NoxaThemeTokens.colors
    val report = state.preFlightReport

    TacticalCard(
        title = "GÖREV ÖNCESİ KONTROL (PRE-FLIGHT)",
        trailingBadge = when {
            report == null -> "BEKLİYOR"
            report.readyForField -> "SAHA HAZIR"
            else -> "${report.failCount} KRİTİK"
        },
        badgeColor = when {
            report == null -> colors.textSecondary
            report.readyForField -> colors.statusOk
            else -> colors.statusDanger
        }
    ) {
        Text(
            text = "Pil/termal zarf, ColorOS pil istisnası, GNSS, aktif izinler, SAF klasörü, Keystore ve sensör envanterini tek dokunuşla denetler.",
            style = MaterialTheme.typography.bodySmall,
            color = colors.textSecondary
        )
        Spacer(modifier = Modifier.height(8.dp))
        Button(
            onClick = { viewModel.runPreFlightCheck() },
            colors = ButtonDefaults.buttonColors(containerColor = colors.accent, contentColor = colors.background),
            shape = RoundedCornerShape(6.dp),
            modifier = Modifier.fillMaxWidth()
        ) {
            Icon(Icons.Default.CheckCircle, contentDescription = null, modifier = Modifier.size(16.dp))
            Spacer(modifier = Modifier.width(6.dp))
            Text("PRE-FLIGHT ÇALIŞTIR", style = MaterialTheme.typography.labelLarge, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }

        if (report != null) {
            Spacer(modifier = Modifier.height(10.dp))
            TelemetryGridRow(
                "Özet",
                "${report.passCount} Tamam • ${report.warnCount} Uyarı • ${report.failCount} Kritik",
                "Profil",
                report.profileCode
            )
            Spacer(modifier = Modifier.height(6.dp))
            HorizontalDivider(color = colors.border)
            Spacer(modifier = Modifier.height(6.dp))

            report.items.forEachIndexed { idx, item ->
                val sevColor = when (item.severity) {
                    PreFlightSeverity.PASS -> colors.statusOk
                    PreFlightSeverity.WARN -> colors.statusWarn
                    PreFlightSeverity.FAIL -> colors.statusDanger
                }
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = "[${item.code}] ${item.title}",
                        style = MaterialTheme.typography.labelLarge,
                        color = colors.textPrimary,
                        modifier = Modifier.weight(1f)
                    )
                    Spacer(modifier = Modifier.width(8.dp))
                    Text(
                        text = item.severity.label,
                        style = MaterialTheme.typography.labelSmall,
                        color = sevColor,
                        fontWeight = FontWeight.Bold
                    )
                }
                Text(
                    text = item.detail,
                    style = MaterialTheme.typography.labelSmall,
                    color = colors.textSecondary
                )
                if (idx < report.items.lastIndex) {
                    HorizontalDivider(color = colors.border, modifier = Modifier.padding(vertical = 6.dp))
                }
            }
        }
    }
}

@Composable
private fun SurvivalTestCard(
    state: NoxaUiState,
    viewModel: NoxaViewModel
) {
    val colors = NoxaThemeTokens.colors
    val context = LocalContext.current
    val test = state.service.survivalTest

    TacticalCard(
        title = "COLOROS / DOZE HAYATTA KALMA TESTİ",
        trailingBadge = if (test.running) "ÇALIŞIYOR" else if (test.completed) (if (test.passed) "BAŞARILI" else "UYARI") else "HAZIR",
        badgeColor = when {
            test.running -> colors.statusInfo
            test.completed && test.passed -> colors.statusOk
            test.completed && !test.passed -> colors.statusWarn
            else -> colors.textSecondary
        }
    ) {
        Text(
            text = test.summary,
            style = MaterialTheme.typography.bodySmall,
            color = colors.textPrimary
        )
        Spacer(modifier = Modifier.height(8.dp))
        OutlinedButton(
            onClick = {
                runCatching {
                    context.startActivity(viewModel.permissionController.buildBatteryOptimizationIntent())
                }
            },
            border = BorderStroke(1.dp, colors.border),
            shape = RoundedCornerShape(6.dp),
            modifier = Modifier.fillMaxWidth()
        ) {
            Icon(Icons.Default.BatterySaver, contentDescription = null, modifier = Modifier.size(15.dp))
            Spacer(modifier = Modifier.width(6.dp))
            Text("PİL OPTİMİZASYONU İSTİSNASI AÇ", style = MaterialTheme.typography.labelLarge, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        Spacer(modifier = Modifier.height(8.dp))
        if (test.running) {
            Button(
                onClick = { viewModel.cancelSurvivalTest() },
                colors = ButtonDefaults.buttonColors(containerColor = colors.statusDanger, contentColor = Color.White),
                shape = RoundedCornerShape(6.dp),
                modifier = Modifier.fillMaxWidth()
            ) {
                Icon(Icons.Default.Stop, contentDescription = null, modifier = Modifier.size(15.dp))
                Spacer(modifier = Modifier.width(6.dp))
                Text("TESTİ İPTAL ET", style = MaterialTheme.typography.labelLarge)
            }
        } else {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedButton(
                    onClick = { viewModel.startSurvivalTest(180) },
                    border = BorderStroke(1.dp, colors.accent),
                    shape = RoundedCornerShape(6.dp),
                    modifier = Modifier.weight(1f)
                ) {
                    Icon(Icons.Default.PlayArrow, contentDescription = null, tint = colors.accent, modifier = Modifier.size(15.dp))
                    Spacer(modifier = Modifier.width(4.dp))
                    Text("3 DK TEST", color = colors.accent, style = MaterialTheme.typography.labelLarge, maxLines = 1)
                }
                OutlinedButton(
                    onClick = { viewModel.startSurvivalTest(600) },
                    border = BorderStroke(1.dp, colors.border),
                    shape = RoundedCornerShape(6.dp),
                    modifier = Modifier.weight(1f)
                ) {
                    Icon(Icons.Default.PlayArrow, contentDescription = null, modifier = Modifier.size(15.dp))
                    Spacer(modifier = Modifier.width(4.dp))
                    Text("10 DK TEST", style = MaterialTheme.typography.labelLarge, maxLines = 1)
                }
            }
        }
    }
}

@Composable
private fun OperationalModulesCard(
    state: NoxaUiState,
    viewModel: NoxaViewModel
) {
    val colors = NoxaThemeTokens.colors
    val modules = NoxaCatalog.operationalModules()

    TacticalCard(title = "OPERASYONEL MODÜLLER (SINIF A / B / C)") {
        modules.forEachIndexed { idx, mod ->
            val enabled = state.config.isModuleEnabled(mod.id)
            val missingHw = state.hardwareReport?.missingRequirements(mod.requiredHardware).orEmpty()
            val canToggle = missingHw.isEmpty()

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = "[${mod.primaryClass.badge}] ${mod.code} — ${mod.title}",
                        style = MaterialTheme.typography.labelLarge,
                        color = if (canToggle) colors.textPrimary else colors.disabledText
                    )
                    Text(
                        text = mod.summary,
                        style = MaterialTheme.typography.labelSmall,
                        color = colors.textSecondary
                    )
                    if (!mod.caveatLabel.isNullOrBlank()) {
                        Text(
                            text = "Not: ${mod.caveatLabel}",
                            style = MaterialTheme.typography.labelSmall,
                            color = colors.statusInfo
                        )
                    }
                }
                Spacer(modifier = Modifier.width(8.dp))
                Switch(
                    checked = enabled,
                    enabled = canToggle,
                    onCheckedChange = { viewModel.toggleModule(mod.id, it) },
                    colors = SwitchDefaults.colors(checkedTrackColor = colors.accent)
                )
            }
            if (idx < modules.lastIndex) {
                HorizontalDivider(color = colors.border, modifier = Modifier.padding(vertical = 8.dp))
            }
        }
    }
}

@Composable
private fun ExcludedModulesCard() {
    val colors = NoxaThemeTokens.colors
    val excluded = NoxaCatalog.excludedModules()

    TacticalCard(
        title = "KAPSAM DIŞI — SINIF D (ŞEFFAF)",
        trailingBadge = "ROOT / SDR",
        badgeColor = colors.disabledText
    ) {
        excluded.forEachIndexed { idx, mod ->
            Text(
                text = "[D] ${mod.code} — ${mod.title}",
                style = MaterialTheme.typography.labelLarge,
                color = colors.disabledText
            )
            Text(
                text = mod.exclusionReason ?: mod.summary,
                style = MaterialTheme.typography.labelSmall,
                color = colors.textSecondary
            )
            if (idx < excluded.lastIndex) {
                HorizontalDivider(color = colors.border, modifier = Modifier.padding(vertical = 6.dp))
            }
        }
    }
}

@Composable
private fun SafStorageCard(
    state: NoxaUiState,
    viewModel: NoxaViewModel,
    onPickSafFolder: () -> Unit
) {
    val colors = NoxaThemeTokens.colors
    val saf = state.safSummary

    TacticalCard(
        title = "SAF ÇEVRİMDIŞI VERİ KLASÖRÜ",
        trailingBadge = if (saf.rootAccessible) "BAĞLI" else "BAĞLI DEĞİL",
        badgeColor = if (saf.rootAccessible) colors.statusOk else colors.statusWarn
    ) {
        Text(
            text = if (saf.rootAccessible) {
                "Kök: ${saf.rootDisplayName ?: "SAF"} • ${saf.packs.size} paket • ${saf.exportFileCount} dışa aktarım"
            } else {
                "Harita, SRTM ve iz kayıtları için cihazda bir SAF klasörü seçin."
            },
            style = MaterialTheme.typography.bodySmall,
            color = colors.textPrimary
        )
        Spacer(modifier = Modifier.height(8.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Button(
                onClick = onPickSafFolder,
                colors = ButtonDefaults.buttonColors(containerColor = colors.accent, contentColor = colors.background),
                shape = RoundedCornerShape(6.dp),
                modifier = Modifier.weight(1f)
            ) {
                Icon(Icons.Default.FolderOpen, contentDescription = null, modifier = Modifier.size(15.dp))
                Spacer(modifier = Modifier.width(6.dp))
                Text("KLASÖR SEÇ", style = MaterialTheme.typography.labelLarge, maxLines = 1)
            }
            OutlinedButton(
                onClick = { viewModel.rescanSafPacks() },
                border = BorderStroke(1.dp, colors.border),
                shape = RoundedCornerShape(6.dp),
                modifier = Modifier.weight(1f)
            ) {
                Icon(Icons.Default.Refresh, contentDescription = null, modifier = Modifier.size(15.dp))
                Spacer(modifier = Modifier.width(6.dp))
                Text("TARA", style = MaterialTheme.typography.labelLarge, maxLines = 1)
            }
        }

        if (saf.packs.isNotEmpty()) {
            Spacer(modifier = Modifier.height(10.dp))
            HorizontalDivider(color = colors.border)
            Spacer(modifier = Modifier.height(8.dp))
            saf.packs.forEach { pack ->
                val verif = state.packVerifications[pack.manifest.id]
                val verifying = state.verifyingPackId == pack.manifest.id
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(vertical = 4.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(pack.manifest.name, style = MaterialTheme.typography.labelLarge, color = colors.textPrimary)
                        Text(
                            text = "HGT:${pack.hgtTiles.size} | MBTiles:${if (pack.mbtilesPresent) "Var" else "Yok"} | Cells:${if (pack.cellsDbPresent) "Var" else "Yok"}",
                            style = MaterialTheme.typography.labelSmall,
                            color = colors.textSecondary
                        )
                        if (verif != null) {
                            Text(
                                text = "SHA-256: ${verif.status.label}",
                                style = MaterialTheme.typography.labelSmall,
                                color = if (verif.status == PackVerifyStatus.VERIFIED) colors.statusOk else colors.statusWarn
                            )
                        }
                    }
                    OutlinedButton(
                        onClick = { viewModel.verifyPack(pack) },
                        enabled = !verifying,
                        border = BorderStroke(1.dp, colors.border),
                        shape = RoundedCornerShape(6.dp),
                        contentPadding = PaddingValues(horizontal = 8.dp, vertical = 4.dp)
                    ) {
                        Icon(Icons.Default.Verified, contentDescription = null, modifier = Modifier.size(14.dp))
                        Spacer(modifier = Modifier.width(4.dp))
                        Text(if (verifying) "..." else "DOĞRULA", style = MaterialTheme.typography.labelSmall)
                    }
                }
            }
        }

        if (saf.exportFileCount > 0) {
            Spacer(modifier = Modifier.height(8.dp))
            OutlinedButton(
                onClick = { viewModel.clearSafExports() },
                border = BorderStroke(1.dp, colors.statusDanger),
                shape = RoundedCornerShape(6.dp),
                modifier = Modifier.fillMaxWidth()
            ) {
                Icon(Icons.Default.DeleteForever, contentDescription = null, tint = colors.statusDanger, modifier = Modifier.size(15.dp))
                Spacer(modifier = Modifier.width(6.dp))
                Text("EXPORTS KLASÖRÜNÜ TEMİZLE (${saf.exportFileCount})", color = colors.statusDanger, style = MaterialTheme.typography.labelLarge, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
        }
    }
}

@Composable
private fun ConfigBackupCard(
    state: NoxaUiState,
    viewModel: NoxaViewModel
) {
    val colors = NoxaThemeTokens.colors
    var importText by rememberSaveable { mutableStateOf("") }

    TacticalCard(title = "YAPILANDIRMA YEDEKLEME (JSON)") {
        OutlinedButton(
            onClick = { viewModel.exportConfigToSafAndPreview() },
            border = BorderStroke(1.dp, colors.accent),
            shape = RoundedCornerShape(6.dp),
            modifier = Modifier.fillMaxWidth()
        ) {
            Text("YAPILANDIRMAYI DIŞA AKTAR", color = colors.accent, style = MaterialTheme.typography.labelLarge)
        }
        Spacer(modifier = Modifier.height(8.dp))
        TacticalTextField(
            value = importText,
            onValueChange = { importText = it },
            label = "JSON İçe Aktar (yapıştır)",
            singleLine = false,
            modifier = Modifier.fillMaxWidth()
        )
        Spacer(modifier = Modifier.height(6.dp))
        OutlinedButton(
            onClick = {
                if (importText.isNotBlank()) viewModel.importConfigJson(importText)
            },
            enabled = importText.isNotBlank(),
            border = BorderStroke(1.dp, colors.border),
            shape = RoundedCornerShape(6.dp),
            modifier = Modifier.fillMaxWidth()
        ) {
            Text("JSON İÇE AKTAR", style = MaterialTheme.typography.labelLarge)
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun VisualAndUnitsCard(
    state: NoxaUiState,
    viewModel: NoxaViewModel
) {
    val colors = NoxaThemeTokens.colors
    val cfg = state.config

    TacticalCard(title = "GÖRSEL MOD, BİRİMLER & OPSEC") {
        Text("Görsel Tema", style = MaterialTheme.typography.labelSmall, color = colors.textSecondary)
        Spacer(modifier = Modifier.height(4.dp))
        FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            VisualMode.entries.forEach { mode ->
                ChoiceChipButton(
                    label = mode.label,
                    selected = cfg.visualMode == mode,
                    onClick = { viewModel.setVisualMode(mode) }
                )
            }
        }

        Spacer(modifier = Modifier.height(10.dp))
        Text("Koordinat Formatı", style = MaterialTheme.typography.labelSmall, color = colors.textSecondary)
        Spacer(modifier = Modifier.height(4.dp))
        FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            CoordFormat.entries.forEach { fmt ->
                ChoiceChipButton(
                    label = fmt.label,
                    selected = cfg.coordFormat == fmt,
                    onClick = { viewModel.setCoordFormat(fmt) }
                )
            }
        }

        Spacer(modifier = Modifier.height(10.dp))
        Text("Açı & Ölçü Birimi", style = MaterialTheme.typography.labelSmall, color = colors.textSecondary)
        Spacer(modifier = Modifier.height(4.dp))
        FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            AngleUnit.entries.forEach { u ->
                ChoiceChipButton(label = u.label, selected = cfg.angleUnit == u, onClick = { viewModel.setAngleUnit(u) })
            }
            UnitSystem.entries.forEach { s ->
                ChoiceChipButton(label = s.label, selected = cfg.unitSystem == s, onClick = { viewModel.setUnitSystem(s) })
            }
        }

        Spacer(modifier = Modifier.height(10.dp))
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text("UTC (Zulu) Zaman Gösterimi", style = MaterialTheme.typography.bodySmall, color = colors.textPrimary)
            Switch(checked = cfg.useUtcTime, onCheckedChange = { viewModel.setUseUtcTime(it) })
        }
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text("FLAG_SECURE (Ekran Görüntüsü Engeli)", style = MaterialTheme.typography.bodySmall, color = colors.textPrimary)
            Switch(checked = cfg.flagSecureEnabled, onCheckedChange = { viewModel.setFlagSecure(it) })
        }
    }
}

@Composable
private fun ExpertTuningCard(
    state: NoxaUiState,
    viewModel: NoxaViewModel
) {
    val colors = NoxaThemeTokens.colors
    val tuning = state.config.tuning

    TacticalCard(
        title = "UZMAN EŞİKLER & SİSTEM SIFIRLAMA",
        trailingBadge = if (state.config.expertModeUnlocked) "AÇIK" else "KİLİTLİ",
        badgeColor = if (state.config.expertModeUnlocked) colors.accent else colors.textSecondary
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text("Uzman Ayarlarını Aç", style = MaterialTheme.typography.bodySmall, color = colors.textPrimary)
            Switch(
                checked = state.config.expertModeUnlocked,
                onCheckedChange = { viewModel.setExpertModeUnlocked(it) }
            )
        }

        if (state.config.expertModeUnlocked) {
            Spacer(modifier = Modifier.height(8.dp))
            Text("GPS Aralığı: ${tuning.gpsIntervalSec} sn", style = MaterialTheme.typography.labelSmall, color = colors.textSecondary)
            Slider(
                value = tuning.gpsIntervalSec.toFloat().coerceIn(1f, 120f),
                onValueChange = { v -> viewModel.updateTuning { it.copy(gpsIntervalSec = v.toInt()) } },
                valueRange = 1f..120f,
                colors = SliderDefaults.colors(thumbColor = colors.accent, activeTrackColor = colors.accent)
            )

            Text("Mors Birim Süresi: ${tuning.morseDotDurationMs} ms", style = MaterialTheme.typography.labelSmall, color = colors.textSecondary)
            Slider(
                value = tuning.morseDotDurationMs.toFloat().coerceIn(100f, 500f),
                onValueChange = { v -> viewModel.updateTuning { it.copy(morseDotDurationMs = v.toInt()) } },
                valueRange = 100f..500f,
                colors = SliderDefaults.colors(thumbColor = colors.accent, activeTrackColor = colors.accent)
            )

            Text(
                "Soğuk Pil Eşiği: ${String.format(Locale.US, "%.1f", tuning.coldBatteryAlertC)}°C",
                style = MaterialTheme.typography.labelSmall,
                color = colors.textSecondary
            )
            Slider(
                value = tuning.coldBatteryAlertC.coerceIn(-10f, 10f),
                onValueChange = { v -> viewModel.updateTuning { it.copy(coldBatteryAlertC = v) } },
                valueRange = -10f..10f,
                colors = SliderDefaults.colors(thumbColor = colors.accent, activeTrackColor = colors.accent)
            )
        }

        Spacer(modifier = Modifier.height(8.dp))
        OutlinedButton(
            onClick = { viewModel.resetConfigToDefaults() },
            border = BorderStroke(1.dp, colors.statusDanger),
            shape = RoundedCornerShape(6.dp),
            modifier = Modifier.fillMaxWidth()
        ) {
            Text("TÜM AYARLARI VARSAYILANA SIFIRLA", color = colors.statusDanger, style = MaterialTheme.typography.labelLarge, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
    }
}

@Composable
private fun ChoiceChipButton(
    label: String,
    selected: Boolean,
    onClick: () -> Unit
) {
    val colors = NoxaThemeTokens.colors
    Box(
        modifier = Modifier
            .background(
                if (selected) colors.accent.copy(alpha = 0.18f) else colors.surfaceElevated,
                RoundedCornerShape(6.dp)
            )
            .border(1.dp, if (selected) colors.accent else colors.border, RoundedCornerShape(6.dp))
            .clickable(onClick = onClick)
            .padding(horizontal = 10.dp, vertical = 6.dp)
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelSmall,
            color = if (selected) colors.accent else colors.textPrimary,
            maxLines = 1
        )
    }
}
