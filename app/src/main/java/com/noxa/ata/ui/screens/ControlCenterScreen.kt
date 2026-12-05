package com.noxa.ata.ui.screens

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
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
import androidx.compose.material.icons.filled.DeleteForever
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.FolderOpen
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.RestartAlt
import androidx.compose.material.icons.filled.Security
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.Stop
import androidx.compose.material.icons.filled.Upload
import androidx.compose.material.icons.filled.VerifiedUser
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.noxa.ata.core.config.AngleUnit
import com.noxa.ata.core.config.CoordFormat
import com.noxa.ata.core.config.UnitSystem
import com.noxa.ata.core.config.VisualMode
import com.noxa.ata.core.config.VolumeKeyAction
import com.noxa.ata.core.model.ModuleClass
import com.noxa.ata.core.model.ModuleDescriptor
import com.noxa.ata.core.model.NoxaCatalog
import com.noxa.ata.core.preflight.PreFlightReport
import com.noxa.ata.core.preflight.PreFlightRunner
import com.noxa.ata.core.preflight.PreFlightSeverity
import com.noxa.ata.core.packs.LoadedSafPack
import com.noxa.ata.core.packs.PackVerifyStatus
import com.noxa.ata.ui.NoxaUiState
import com.noxa.ata.ui.NoxaViewModel
import com.noxa.ata.ui.theme.NoxaThemeTokens
import java.util.Locale
import kotlin.math.roundToInt

private enum class ControlTab(val label: String) {
    MODULES("MODÜLLER"),
    SAF_PACKS("SAF / PAKET"),
    SYSTEM_POWER("GÜÇ / SİSTEM"),
    TUNING("AYAR / UZMAN")
}

@Composable
fun ControlCenterScreen(
    state: NoxaUiState,
    viewModel: NoxaViewModel,
    onPickSafFolder: () -> Unit,
    modifier: Modifier = Modifier
) {
    val colors = NoxaThemeTokens.colors
    val context = LocalContext.current
    var selectedTab by rememberSaveable { mutableStateOf(ControlTab.MODULES) }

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
            ControlTab.entries.forEach { tab ->
                val selected = tab == selectedTab
                Surface(
                    color = if (selected) colors.accent.copy(alpha = 0.18f) else colors.surfaceElevated,
                    shape = RoundedCornerShape(6.dp),
                    border = BorderStroke(1.dp, if (selected) colors.accent else colors.border),
                    modifier = Modifier.clickable { selectedTab = tab }
                ) {
                    Box(
                        contentAlignment = Alignment.Center,
                        modifier = Modifier.padding(vertical = 8.dp, horizontal = 10.dp)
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
            when (selectedTab) {
                ControlTab.MODULES -> {
                    item {
                        ModulesControlSection(state = state, viewModel = viewModel)
                    }
                    item {
                        ExcludedClassDSection()
                    }
                }

                ControlTab.SAF_PACKS -> {
                    item {
                        SafStorageCard(
                            state = state,
                            viewModel = viewModel,
                            onPickSafFolder = onPickSafFolder
                        )
                    }
                    item {
                        InstalledPacksSection(state = state, viewModel = viewModel)
                    }
                }

                ControlTab.SYSTEM_POWER -> {
                    item {
                        PreFlightReadinessCard(state = state)
                    }
                    item {
                        ColorOsSurvivalCard(
                            state = state,
                            viewModel = viewModel,
                            onOpenIntent = { launchIntentSafe(context, it) }
                        )
                    }
                    item {
                        RadioShortcutsCard(
                            state = state,
                            viewModel = viewModel,
                            onOpenIntent = { launchIntentSafe(context, it) }
                        )
                    }
                    item {
                        OpsecSimLockCard(state = state, viewModel = viewModel)
                    }
                }

                ControlTab.TUNING -> {
                    item {
                        DisplayAndUnitsCard(state = state, viewModel = viewModel)
                    }
                    item {
                        VolumeKeyMappingCard(state = state, viewModel = viewModel)
                    }
                    item {
                        ExpertThresholdsCard(state = state, viewModel = viewModel)
                    }
                    item {
                        ConfigBackupCard(
                            state = state,
                            viewModel = viewModel,
                            onCopyText = { text -> copyToClipboard(context, text) }
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun PreFlightReadinessCard(state: NoxaUiState) {
    val colors = NoxaThemeTokens.colors
    var report by remember { mutableStateOf<PreFlightReport?>(null) }

    TacticalCard(
        title = "GÖREV ÖNCESİ KONTROL",
        trailingBadge = report?.let {
            if (it.readyForField) "HAZIR" else "EKSİK"
        },
        badgeColor = report?.let {
            if (it.readyForField) colors.statusOk else colors.statusDanger
        }
    ) {
        Text(
            text = "Pil, GNSS, izinler, yerel paketler ve cihaz korumasını kontrol et.",
            style = MaterialTheme.typography.bodySmall,
            color = colors.textSecondary
        )
        Button(
            onClick = {
                report = PreFlightRunner.evaluate(
                    config = state.config,
                    hardware = state.hardwareReport,
                    battery = state.battery,
                    radio = state.radioStatus,
                    permissions = state.permissionAudit,
                    safSummary = state.safSummary
                )
            },
            modifier = Modifier
                .fillMaxWidth()
                .padding(top = 8.dp),
            colors = ButtonDefaults.buttonColors(
                containerColor = colors.accent,
                contentColor = Color.Black
            )
        ) {
            Text(
                text = if (report == null) "KONTROLÜ ÇALIŞTIR" else "YENİDEN ÇALIŞTIR",
                style = MaterialTheme.typography.labelLarge
            )
        }

        report?.let { result ->
            HorizontalDivider(
                modifier = Modifier.padding(vertical = 8.dp),
                color = colors.border
            )
            Text(
                text = "${result.profileCode} • ${result.passCount} TAMAM • ${result.warnCount} UYARI • ${result.failCount} KRİTİK",
                style = MaterialTheme.typography.labelSmall,
                color = if (result.readyForField) colors.statusOk else colors.statusDanger
            )
            result.items.forEach { item ->
                val severityColor = when (item.severity) {
                    PreFlightSeverity.PASS -> colors.statusOk
                    PreFlightSeverity.WARN -> colors.statusWarn
                    PreFlightSeverity.FAIL -> colors.statusDanger
                }
                Column(modifier = Modifier.padding(top = 8.dp)) {
                    Text(
                        text = "${item.severity.label} • ${item.title}",
                        style = MaterialTheme.typography.labelLarge,
                        color = severityColor
                    )
                    Text(
                        text = item.detail,
                        style = MaterialTheme.typography.bodySmall,
                        color = colors.textSecondary
                    )
                }
            }
        }
    }
}

// ============================================================================
// 1) MODÜL YÖNETİMİ (SINIF A / B / C + ŞEFFAF SINIF D)
// ============================================================================

@Composable
private fun ModulesControlSection(
    state: NoxaUiState,
    viewModel: NoxaViewModel
) {
    val colors = NoxaThemeTokens.colors
    val operational = NoxaCatalog.operationalModules()
    val hw = state.hardwareReport

    TacticalCard(
        title = "MODÜL MATRİSİ (SINIF A / B / C)",
        trailingBadge = "${state.config.enabledModules.size} / ${operational.size} AKTİF",
        badgeColor = colors.accent
    ) {
        Text(
            text = "Kapatılan modüllerin başka modülde kullanılmayan izinleri Android 13+ üzerinde süreç sonunda iade edilmek üzere işaretlenir.",
            style = MaterialTheme.typography.labelSmall,
            color = colors.textSecondary
        )
        Spacer(modifier = Modifier.height(8.dp))

        operational.forEachIndexed { idx, mod ->
            val enabled = state.config.isModuleEnabled(mod.id)
            val missingReqHw = hw?.missingRequirements(mod.requiredHardware).orEmpty()
            val missingOptHw = hw?.missingRequirements(mod.optionalHardware).orEmpty()
            val missingPerms = viewModel.permissionController.missingPermissionsForModule(mod.id)

            ModuleRowItem(
                descriptor = mod,
                enabled = enabled,
                missingRequiredHardware = missingReqHw.map { it.label },
                missingOptionalHardware = missingOptHw.map { it.label },
                missingPermissionCount = missingPerms.size,
                onToggle = { next -> viewModel.toggleModule(mod.id, next) },
                onRequestPermissions = {
                    viewModel.requestPermissionsExplicit(
                        permissions = missingPerms,
                        rationale = "${mod.code} modülü için gereken izinleri onaylayın."
                    )
                }
            )
            if (idx < operational.lastIndex) {
                HorizontalDivider(
                    color = colors.border,
                    modifier = Modifier.padding(vertical = 8.dp)
                )
            }
        }
    }
}

@Composable
private fun ModuleRowItem(
    descriptor: ModuleDescriptor,
    enabled: Boolean,
    missingRequiredHardware: List<String>,
    missingOptionalHardware: List<String>,
    missingPermissionCount: Int,
    onToggle: (Boolean) -> Unit,
    onRequestPermissions: () -> Unit
) {
    val colors = NoxaThemeTokens.colors
    val blockedByHw = missingRequiredHardware.isNotEmpty()

    Column(modifier = Modifier.fillMaxWidth()) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    ClassBadge(moduleClass = descriptor.primaryClass)
                    descriptor.secondaryClass?.let { ClassBadge(moduleClass = it) }
                    if (!descriptor.activeInPhase1) {
                        MiniChip(text = "FAZ 2+", color = colors.textSecondary)
                    }
                    Text(
                        text = descriptor.code,
                        style = MaterialTheme.typography.titleSmall,
                        color = if (blockedByHw) colors.disabledText else colors.textPrimary
                    )
                }
                Spacer(modifier = Modifier.height(2.dp))
                Text(
                    text = descriptor.title,
                    style = MaterialTheme.typography.bodyMedium,
                    color = if (blockedByHw) colors.disabledText else colors.textPrimary,
                    fontWeight = FontWeight.SemiBold
                )
            }

            Switch(
                checked = enabled && !blockedByHw,
                enabled = !blockedByHw,
                onCheckedChange = onToggle,
                colors = SwitchDefaults.colors(
                    checkedThumbColor = colors.background,
                    checkedTrackColor = colors.accent
                )
            )
        }

        Text(
            text = descriptor.summary,
            style = MaterialTheme.typography.bodySmall,
            color = colors.textSecondary
        )

        if (!descriptor.caveatLabel.isNullOrBlank()) {
            Spacer(modifier = Modifier.height(3.dp))
            Text(
                text = "Kısıt: ${descriptor.caveatLabel}",
                style = MaterialTheme.typography.labelSmall,
                color = colors.statusInfo
            )
        }

        if (missingRequiredHardware.isNotEmpty()) {
            Spacer(modifier = Modifier.height(3.dp))
            Text(
                text = "Eksik Zorunlu Donanım: ${missingRequiredHardware.joinToString()}",
                style = MaterialTheme.typography.labelSmall,
                color = colors.statusDanger
            )
        } else if (missingOptionalHardware.isNotEmpty()) {
            Spacer(modifier = Modifier.height(3.dp))
            Text(
                text = "Opsiyonel Sensör Eksik (Kısmi Mod): ${missingOptionalHardware.joinToString()}",
                style = MaterialTheme.typography.labelSmall,
                color = colors.statusWarn
            )
        }

        if (enabled && missingPermissionCount > 0) {
            Spacer(modifier = Modifier.height(6.dp))
            OutlinedButton(
                onClick = onRequestPermissions,
                border = BorderStroke(1.dp, colors.statusWarn),
                shape = RoundedCornerShape(6.dp),
                contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp)
            ) {
                Text(
                    text = "EKSİK İZİN İSTE ($missingPermissionCount)",
                    color = colors.statusWarn,
                    style = MaterialTheme.typography.labelSmall
                )
            }
        }
    }
}

@Composable
private fun ExcludedClassDSection() {
    val colors = NoxaThemeTokens.colors
    val excluded = NoxaCatalog.excludedModules()

    TacticalCard(
        title = "KAPSAM DIŞI YETENEKLER (SINIF D — ŞEFFAFLIK)",
        trailingBadge = "ROOTSUZ SINIR",
        badgeColor = colors.disabledText
    ) {
        Text(
            text = "Sıfır kara kutu ilkesi gereği Android güvenlik duvarı veya ek donanım nedeniyle imkânsız olan özellikler gizlenmez; teknik sebebiyle devre dışı listelenir.",
            style = MaterialTheme.typography.labelSmall,
            color = colors.textSecondary
        )
        Spacer(modifier = Modifier.height(8.dp))

        excluded.forEachIndexed { idx, mod ->
            Surface(
                color = colors.disabledBg,
                shape = RoundedCornerShape(6.dp),
                border = BorderStroke(1.dp, colors.border),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(modifier = Modifier.padding(10.dp)) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        ClassBadge(moduleClass = ModuleClass.D_EXCLUDED)
                        Text(
                            text = "${mod.code} • ${mod.title}",
                            style = MaterialTheme.typography.labelLarge,
                            color = colors.disabledText
                        )
                    }
                    Spacer(modifier = Modifier.height(4.dp))
                    Text(
                        text = mod.exclusionReason ?: "Rootsuz Android'de desteklenmiyor.",
                        style = MaterialTheme.typography.bodySmall,
                        color = colors.textSecondary
                    )
                }
            }
            if (idx < excluded.lastIndex) {
                Spacer(modifier = Modifier.height(6.dp))
            }
        }
    }
}

@Composable
private fun ClassBadge(moduleClass: ModuleClass) {
    val colors = NoxaThemeTokens.colors
    val color = when (moduleClass) {
        ModuleClass.A_CORE -> colors.statusOk
        ModuleClass.B_HARDWARE_GATED -> colors.statusInfo
        ModuleClass.C_SIMPLIFIED -> colors.statusWarn
        ModuleClass.D_EXCLUDED -> colors.disabledText
    }
    MiniChip(text = "SINIF ${moduleClass.badge}", color = color)
}

@Composable
private fun MiniChip(text: String, color: Color) {
    Box(
        modifier = Modifier
            .background(color.copy(alpha = 0.16f), RoundedCornerShape(4.dp))
            .border(1.dp, color, RoundedCornerShape(4.dp))
            .padding(horizontal = 5.dp, vertical = 1.dp)
    ) {
        Text(
            text = text,
            style = MaterialTheme.typography.labelSmall,
            color = color,
            fontWeight = FontWeight.Bold
        )
    }
}

// ============================================================================
// 2) SAF DEPOLAMA & ÇEVRİMDIŞI BÖLGE PAKETLERİ
// ============================================================================

@Composable
private fun SafStorageCard(
    state: NoxaUiState,
    viewModel: NoxaViewModel,
    onPickSafFolder: () -> Unit
) {
    val colors = NoxaThemeTokens.colors
    val saf = state.safSummary

    TacticalCard(
        title = "SAF KÖK DEPOLAMA (HARİCİ / DAHİLİ)",
        trailingBadge = when {
            saf.rootAccessible -> "BAĞLI"
            saf.rootConfigured -> "İZİN KAYBI"
            else -> "SEÇİLMEDİ"
        },
        badgeColor = when {
            saf.rootAccessible -> colors.statusOk
            saf.rootConfigured -> colors.statusDanger
            else -> colors.statusWarn
        }
    ) {
        Text(
            text = if (saf.rootAccessible) {
                "Klasör: ${saf.rootDisplayName ?: "SAF Kök"}"
            } else {
                "Harita (.mbtiles), SRTM (.hgt), hücre DB ve iz kayıtları için bir SAF kök klasörü seçin. Standart alt klasörler (packs, exports, config, models, ref) otomatik oluşturulur."
            },
            style = MaterialTheme.typography.bodySmall,
            color = colors.textSecondary
        )

        if (saf.rootAccessible) {
            Spacer(modifier = Modifier.height(8.dp))
            TelemetryGridRow(
                "Kurulu Paket",
                "${saf.packs.size} paket (${formatBytes(saf.totalPackBytes)})",
                "Exports / İhraç",
                "${saf.exportFileCount} dosya (${formatBytes(saf.exportTotalBytes)})"
            )
            TelemetryGridRow(
                "Referans (ref/)",
                "${saf.refFileCount} dosya",
                "Modeller (models/)",
                "${saf.modelFileCount} dosya"
            )
        }

        if (saf.errors.isNotEmpty()) {
            Spacer(modifier = Modifier.height(6.dp))
            saf.errors.forEach { err ->
                Text(
                    text = "Hata: $err",
                    style = MaterialTheme.typography.labelSmall,
                    color = colors.statusDanger
                )
            }
        }

        Spacer(modifier = Modifier.height(10.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Button(
                onClick = onPickSafFolder,
                colors = ButtonDefaults.buttonColors(containerColor = colors.accent, contentColor = colors.background),
                shape = RoundedCornerShape(6.dp),
                modifier = Modifier.weight(1f)
            ) {
                Icon(Icons.Default.FolderOpen, contentDescription = null, modifier = Modifier.size(16.dp))
                Spacer(modifier = Modifier.width(6.dp))
                Text(if (saf.rootAccessible) "DEĞİŞTİR" else "KLASÖR SEÇ", style = MaterialTheme.typography.labelLarge)
            }
            OutlinedButton(
                onClick = { viewModel.rescanSafPacks() },
                enabled = saf.rootConfigured,
                border = BorderStroke(1.dp, colors.border),
                shape = RoundedCornerShape(6.dp),
                modifier = Modifier.weight(1f)
            ) {
                Icon(Icons.Default.Refresh, contentDescription = null, modifier = Modifier.size(16.dp))
                Spacer(modifier = Modifier.width(6.dp))
                Text("YENİDEN TARA", style = MaterialTheme.typography.labelLarge)
            }
        }

        if (saf.rootAccessible && saf.exportFileCount > 0) {
            Spacer(modifier = Modifier.height(6.dp))
            OutlinedButton(
                onClick = { viewModel.clearSafExports() },
                border = BorderStroke(1.dp, colors.statusDanger),
                shape = RoundedCornerShape(6.dp),
                modifier = Modifier.fillMaxWidth()
            ) {
                Icon(Icons.Default.DeleteForever, contentDescription = null, tint = colors.statusDanger, modifier = Modifier.size(16.dp))
                Spacer(modifier = Modifier.width(6.dp))
                Text("EXPORTS KLASÖRÜNÜ TEMİZLE", color = colors.statusDanger, style = MaterialTheme.typography.labelLarge)
            }
        }
    }
}

@Composable
private fun InstalledPacksSection(
    state: NoxaUiState,
    viewModel: NoxaViewModel
) {
    val colors = NoxaThemeTokens.colors
    val packs = state.safSummary.packs

    TacticalCard(
        title = "ÇEVRİMDIŞI BÖLGE PAKETLERİ (packs/)",
        trailingBadge = "${packs.size} ADET",
        badgeColor = if (packs.isNotEmpty()) colors.statusOk else colors.textSecondary
    ) {
        if (packs.isEmpty()) {
            Text(
                text = "packs/ altında geçerli manifest.json içeren bölge paketi bulunamadı.",
                style = MaterialTheme.typography.bodySmall,
                color = colors.textSecondary
            )
            return@TacticalCard
        }

        packs.forEachIndexed { idx, pack ->
            PackCardRow(
                pack = pack,
                isVerifying = state.verifyingPackId == pack.manifest.id,
                verification = state.packVerifications[pack.manifest.id],
                onVerify = { viewModel.verifyPack(pack) }
            )
            if (idx < packs.lastIndex) {
                HorizontalDivider(color = colors.border, modifier = Modifier.padding(vertical = 8.dp))
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun PackCardRow(
    pack: LoadedSafPack,
    isVerifying: Boolean,
    verification: com.noxa.ata.core.packs.PackVerificationReport?,
    onVerify: () -> Unit
) {
    val colors = NoxaThemeTokens.colors
    val m = pack.manifest

    Column(modifier = Modifier.fillMaxWidth()) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = "${m.name} (v${m.version})",
                    style = MaterialTheme.typography.titleSmall,
                    color = colors.textPrimary
                )
                Text(
                    text = "Klasör: ${pack.folderName} • ${formatBytes(pack.totalBytes)}",
                    style = MaterialTheme.typography.labelSmall,
                    color = colors.textSecondary
                )
            }
            OutlinedButton(
                onClick = onVerify,
                enabled = !isVerifying,
                border = BorderStroke(1.dp, colors.accent),
                shape = RoundedCornerShape(6.dp),
                contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp)
            ) {
                Icon(Icons.Default.VerifiedUser, contentDescription = null, tint = colors.accent, modifier = Modifier.size(14.dp))
                Spacer(modifier = Modifier.width(4.dp))
                Text(if (isVerifying) "KONTROL..." else "SHA-256", color = colors.accent, style = MaterialTheme.typography.labelSmall)
            }
        }

        Spacer(modifier = Modifier.height(6.dp))
        FlowRow(
            horizontalArrangement = Arrangement.spacedBy(6.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp)
        ) {
            MiniChip("SRTM: ${pack.hgtTiles.size} .hgt", if (pack.hgtTiles.isNotEmpty()) colors.statusOk else colors.disabledText)
            MiniChip("MBTiles", if (pack.mbtilesPresent) colors.statusOk else colors.disabledText)
            MiniChip("Cell DB", if (pack.cellsDbPresent) colors.statusOk else colors.disabledText)
            MiniChip("GRIB", if (pack.gribPresent) colors.statusOk else colors.disabledText)
        }

        Spacer(modifier = Modifier.height(4.dp))
        Text(
            text = String.format(
                Locale.US,
                "BBox: %.3f..%.3f N | %.3f..%.3f E",
                m.bbox.minLat, m.bbox.maxLat, m.bbox.minLon, m.bbox.maxLon
            ),
            style = MaterialTheme.typography.labelSmall,
            color = colors.textSecondary
        )

        verification?.let { rep ->
            val vColor = when (rep.status) {
                PackVerifyStatus.VERIFIED -> colors.statusOk
                PackVerifyStatus.NO_HASH_MANIFEST -> colors.statusWarn
                PackVerifyStatus.HASH_MISMATCH, PackVerifyStatus.MISSING_FILES -> colors.statusDanger
            }
            Spacer(modifier = Modifier.height(4.dp))
            Text(
                text = "Bütünlük: ${rep.status.label} (${rep.checks.count { it.matches }}/${rep.checks.size} dosya)",
                style = MaterialTheme.typography.bodySmall,
                color = vColor,
                fontWeight = FontWeight.SemiBold
            )
        }
    }
}

// ============================================================================
// 3) COLOROS ARKA PLAN SİHİRBAZI, HAYATTA KALMA TESTİ & RADYO KISAYOLLARI
// ============================================================================

@Composable
private fun ColorOsSurvivalCard(
    state: NoxaUiState,
    viewModel: NoxaViewModel,
    onOpenIntent: (Intent) -> Unit
) {
    val colors = NoxaThemeTokens.colors
    val test = state.service.survivalTest
    val batIgnored = state.radioStatus?.batteryOptimizationIgnored == true

    TacticalCard(
        title = "COLOROS / ARKA PLAN HAYATTA KALMA TESTİ",
        trailingBadge = if (batIgnored) "PİL SERBEST" else "KISITLI OLABİLİR",
        badgeColor = if (batIgnored) colors.statusOk else colors.statusWarn
    ) {
        Text(
            text = "Oppo / ColorOS cihazlarda arka plan iz kaydının Doze tarafından kesilmemesi için:\n" +
                "1) Pil optimizasyonunu 'Kısıtlama Yok' yapın.\n" +
                "2) Son Uygulamalar ekranında NOXA_ATA kartını kilitleyin.\n" +
                "3) Aşağıdaki 10 dk Pre-Flight testi başlatıp ekranı kilitleyin.",
            style = MaterialTheme.typography.bodySmall,
            color = colors.textSecondary
        )

        Spacer(modifier = Modifier.height(8.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            OutlinedButton(
                onClick = { onOpenIntent(viewModel.permissionController.buildBatteryOptimizationIntent()) },
                border = BorderStroke(1.dp, if (batIgnored) colors.statusOk else colors.statusWarn),
                shape = RoundedCornerShape(6.dp),
                modifier = Modifier.weight(1f)
            ) {
                Text(
                    text = if (batIgnored) "PİL İZNİ TAMAM" else "PİL İSTİSNASI AÇ",
                    color = if (batIgnored) colors.statusOk else colors.statusWarn,
                    style = MaterialTheme.typography.labelSmall
                )
            }
            OutlinedButton(
                onClick = { onOpenIntent(viewModel.permissionController.buildAppDetailsSettingsIntent()) },
                border = BorderStroke(1.dp, colors.border),
                shape = RoundedCornerShape(6.dp),
                modifier = Modifier.weight(1f)
            ) {
                Icon(Icons.Default.Settings, contentDescription = null, modifier = Modifier.size(14.dp))
                Spacer(modifier = Modifier.width(4.dp))
                Text("UYG. BİLGİSİ", style = MaterialTheme.typography.labelSmall)
            }
        }

        Spacer(modifier = Modifier.height(10.dp))
        HorizontalDivider(color = colors.border)
        Spacer(modifier = Modifier.height(8.dp))

        Text(
            text = "Durum: ${test.summary}",
            style = MaterialTheme.typography.bodySmall,
            color = when {
                test.running -> colors.statusInfo
                test.completed && test.passed -> colors.statusOk
                test.completed && !test.passed -> colors.statusDanger
                else -> colors.textPrimary
            }
        )

        if (test.running && test.targetDurationSec > 0) {
            Spacer(modifier = Modifier.height(6.dp))
            LinearProgressIndicator(
                progress = { (test.elapsedSec.toFloat() / test.targetDurationSec.toFloat()).coerceIn(0f, 1f) },
                color = colors.accent,
                trackColor = colors.surfaceElevated,
                modifier = Modifier.fillMaxWidth()
            )
        }

        Spacer(modifier = Modifier.height(8.dp))
        if (test.running) {
            Button(
                onClick = { viewModel.cancelSurvivalTest() },
                colors = ButtonDefaults.buttonColors(containerColor = colors.statusDanger, contentColor = Color.White),
                shape = RoundedCornerShape(6.dp),
                modifier = Modifier.fillMaxWidth()
            ) {
                Icon(Icons.Default.Stop, contentDescription = null, modifier = Modifier.size(16.dp))
                Spacer(modifier = Modifier.width(6.dp))
                Text("TESTİ İPTAL ET", style = MaterialTheme.typography.labelLarge)
            }
        } else {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Button(
                    onClick = { viewModel.startSurvivalTest(600) },
                    colors = ButtonDefaults.buttonColors(containerColor = colors.accent, contentColor = colors.background),
                    shape = RoundedCornerShape(6.dp),
                    modifier = Modifier.weight(1f)
                ) {
                    Icon(Icons.Default.PlayArrow, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(modifier = Modifier.width(4.dp))
                    Text("10 DK TEST", style = MaterialTheme.typography.labelLarge)
                }
                OutlinedButton(
                    onClick = { viewModel.startSurvivalTest(180) },
                    border = BorderStroke(1.dp, colors.border),
                    shape = RoundedCornerShape(6.dp),
                    modifier = Modifier.weight(1f)
                ) {
                    Text("3 DK HIZLI TEST", style = MaterialTheme.typography.labelLarge)
                }
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun RadioShortcutsCard(
    state: NoxaUiState,
    viewModel: NoxaViewModel,
    onOpenIntent: (Intent) -> Unit
) {
    val colors = NoxaThemeTokens.colors
    val radio = state.radioStatus

    TacticalCard(
        title = "DONANIM RADYO DURUMU & SİSTEM PANELLERİ",
        trailingBadge = "ROOTSUZ",
        badgeColor = colors.statusInfo
    ) {
        if (radio != null) {
            TelemetryGridRow(
                "Wi-Fi / Throttle",
                "${if (radio.wifiEnabled) "AÇIK" else "KAPALI"} / ${when (radio.wifiScanThrottleEnabled) { true -> "Kısıtlı"; false -> "Serbest"; null -> "--" }}",
                "Bluetooth",
                when (radio.bluetoothEnabled) { true -> "AÇIK"; false -> "KAPALI"; null -> "--" }
            )
            TelemetryGridRow(
                "Uçak Modu",
                if (radio.airplaneModeOn) "AÇIK" else "KAPALI",
                "GPS Donanımı",
                if (radio.gpsProviderEnabled) "AÇIK" else "KAPALI"
            )
        }
        Spacer(modifier = Modifier.height(4.dp))
        Text(
            text = "Android 10+ radyoları programatik kapatmayı engellediği için doğrudan sistem panellerine hızlı geçiş:",
            style = MaterialTheme.typography.labelSmall,
            color = colors.textSecondary
        )
        Spacer(modifier = Modifier.height(8.dp))
        FlowRow(
            horizontalArrangement = Arrangement.spacedBy(6.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            val pc = viewModel.permissionController
            PanelChipButton("Ağ & Uçak Modu") { onOpenIntent(pc.buildWirelessPanelIntent()) }
            PanelChipButton("Wi-Fi") { onOpenIntent(pc.buildWifiSettingsIntent()) }
            PanelChipButton("Bluetooth") { onOpenIntent(pc.buildBluetoothSettingsIntent()) }
            PanelChipButton("Konum / GPS") { onOpenIntent(pc.buildLocationSettingsIntent()) }
            PanelChipButton("Geliştirici") { onOpenIntent(pc.buildDeveloperSettingsIntent()) }
            PanelChipButton("Durumu Yenile") { viewModel.refreshAllDiagnostics() }
        }
    }
}

@Composable
private fun PanelChipButton(label: String, onClick: () -> Unit) {
    val colors = NoxaThemeTokens.colors
    OutlinedButton(
        onClick = onClick,
        border = BorderStroke(1.dp, colors.border),
        shape = RoundedCornerShape(6.dp),
        contentPadding = PaddingValues(horizontal = 10.dp, vertical = 6.dp)
    ) {
        Text(label, style = MaterialTheme.typography.labelSmall, color = colors.textPrimary)
    }
}

@Composable
private fun OpsecSimLockCard(
    state: NoxaUiState,
    viewModel: NoxaViewModel
) {
    val colors = NoxaThemeTokens.colors
    val sigs = state.cell.simBaselineSignatures

    TacticalCard(
        title = "OPSEC / SIM DEĞİŞİM REFERANSI & FLAG_SECURE",
        trailingBadge = if (state.config.flagSecureEnabled) "KORUMALI" else "AÇIK",
        badgeColor = if (state.config.flagSecureEnabled) colors.statusOk else colors.statusWarn
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text("FLAG_SECURE (Ekran Görüntüsü Engeli)", style = MaterialTheme.typography.bodyMedium, color = colors.textPrimary)
                Text("Son uygulamalar önizlemesini ve ekran kaydını engeller.", style = MaterialTheme.typography.labelSmall, color = colors.textSecondary)
            }
            Switch(
                checked = state.config.flagSecureEnabled,
                onCheckedChange = { viewModel.setFlagSecure(it) },
                colors = SwitchDefaults.colors(checkedTrackColor = colors.accent)
            )
        }

        Spacer(modifier = Modifier.height(8.dp))
        HorizontalDivider(color = colors.border)
        Spacer(modifier = Modifier.height(8.dp))

        Text(
            text = if (sigs.isNotEmpty()) {
                "Kilitli SIM İmzası: ${sigs.joinToString(" | ")}"
            } else {
                "Henüz SIM abonelik imzası kilitlenmedi."
            },
            style = MaterialTheme.typography.labelSmall,
            color = colors.textSecondary
        )
        Spacer(modifier = Modifier.height(8.dp))
        OutlinedButton(
            onClick = { viewModel.lockSimBaseline() },
            border = BorderStroke(1.dp, colors.accent),
            shape = RoundedCornerShape(6.dp),
            modifier = Modifier.fillMaxWidth()
        ) {
            Icon(Icons.Default.Security, contentDescription = null, tint = colors.accent, modifier = Modifier.size(15.dp))
            Spacer(modifier = Modifier.width(6.dp))
            Text("MEVCUT SIM İMZASINI REFERANS AL", color = colors.accent, style = MaterialTheme.typography.labelLarge)
        }
    }
}

// ============================================================================
// 4) GÖRÜNÜM, BİRİMLER, DONANIM TUŞLARI, UZMAN EŞİKLER & JSON YEDEK
// ============================================================================

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun DisplayAndUnitsCard(
    state: NoxaUiState,
    viewModel: NoxaViewModel
) {
    val colors = NoxaThemeTokens.colors
    val cfg = state.config

    TacticalCard(title = "GÖRÜNÜM, KOORDİNAT & BİRİM SİSTEMİ") {
        OptionChipGroup(
            title = "Görsel Mod",
            options = VisualMode.entries,
            selected = cfg.visualMode,
            labelOf = { it.label },
            onSelect = { viewModel.setVisualMode(it) }
        )
        Spacer(modifier = Modifier.height(8.dp))
        OptionChipGroup(
            title = "Birincil Koordinat Formatı",
            options = CoordFormat.entries,
            selected = cfg.coordFormat,
            labelOf = { it.label },
            onSelect = { viewModel.setCoordFormat(it) }
        )
        Spacer(modifier = Modifier.height(8.dp))
        OptionChipGroup(
            title = "Açı Birimi",
            options = AngleUnit.entries,
            selected = cfg.angleUnit,
            labelOf = { it.label },
            onSelect = { viewModel.setAngleUnit(it) }
        )
        Spacer(modifier = Modifier.height(8.dp))
        OptionChipGroup(
            title = "Ölçü Sistemi",
            options = UnitSystem.entries,
            selected = cfg.unitSystem,
            labelOf = { it.label },
            onSelect = { viewModel.setUnitSystem(it) }
        )
        Spacer(modifier = Modifier.height(8.dp))
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text("UTC (Zulu) Zaman Gösterimi", style = MaterialTheme.typography.bodyMedium, color = colors.textPrimary)
            Switch(
                checked = cfg.useUtcTime,
                onCheckedChange = { viewModel.setUseUtcTime(it) },
                colors = SwitchDefaults.colors(checkedTrackColor = colors.accent)
            )
        }
    }
}

@Composable
private fun VolumeKeyMappingCard(
    state: NoxaUiState,
    viewModel: NoxaViewModel
) {
    val tuning = state.config.tuning

    TacticalCard(title = "FİZİKSEL SES TUŞU TAKTİK ATAMALARI") {
        OptionChipGroup(
            title = "Ses Açma Tuşu (Volume Up)",
            options = VolumeKeyAction.entries,
            selected = tuning.volumeUpAction,
            labelOf = { it.label },
            onSelect = { act -> viewModel.updateTuning { it.copy(volumeUpAction = act) } }
        )
        Spacer(modifier = Modifier.height(8.dp))
        OptionChipGroup(
            title = "Ses Kısma Tuşu (Volume Down)",
            options = VolumeKeyAction.entries,
            selected = tuning.volumeDownAction,
            labelOf = { it.label },
            onSelect = { act -> viewModel.updateTuning { it.copy(volumeDownAction = act) } }
        )
    }
}

@Composable
private fun ExpertThresholdsCard(
    state: NoxaUiState,
    viewModel: NoxaViewModel
) {
    val colors = NoxaThemeTokens.colors
    val cfg = state.config
    val t = cfg.tuning

    TacticalCard(
        title = "UZMAN EŞİK & ÖRNEKLEME AYARLARI",
        trailingBadge = if (cfg.expertModeUnlocked) "AÇIK" else "KİLİTLİ",
        badgeColor = if (cfg.expertModeUnlocked) colors.statusWarn else colors.disabledText
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text("Uzman Kilidini Aç", style = MaterialTheme.typography.bodyMedium, color = colors.textPrimary)
                Text("GPS/Hücre döngü, termal zarf ve Mors eşiklerini manuel düzenler.", style = MaterialTheme.typography.labelSmall, color = colors.textSecondary)
            }
            Switch(
                checked = cfg.expertModeUnlocked,
                onCheckedChange = { viewModel.setExpertModeUnlocked(it) },
                colors = SwitchDefaults.colors(checkedTrackColor = colors.statusWarn)
            )
        }

        if (!cfg.expertModeUnlocked) {
            Spacer(modifier = Modifier.height(6.dp))
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(Icons.Default.Lock, contentDescription = null, tint = colors.disabledText, modifier = Modifier.size(14.dp))
                Spacer(modifier = Modifier.width(6.dp))
                Text(
                    text = "Aktif profil eşikleri: GPS ${t.gpsIntervalSec}sn | Hücre ${t.cellLogIntervalSec}sn | Zarf ${t.coldBatteryAlertC}°C..${t.hotBatteryAlertC}°C",
                    style = MaterialTheme.typography.labelSmall,
                    color = colors.textSecondary
                )
            }
            return@TacticalCard
        }

        Spacer(modifier = Modifier.height(8.dp))
        HorizontalDivider(color = colors.border)
        Spacer(modifier = Modifier.height(8.dp))

        ThresholdSliderRow(
            label = "GNSS Örnekleme Aralığı",
            valueText = "${t.gpsIntervalSec} sn",
            value = t.gpsIntervalSec.toFloat(),
            range = 2f..300f,
            onChange = { v -> viewModel.updateTuning { it.copy(gpsIntervalSec = v.roundToInt()) } }
        )
        ThresholdSliderRow(
            label = "HDOP Kanyon Uyarı Eşiği",
            valueText = String.format(Locale.US, "%.1f", t.hdopWarningLimit),
            value = t.hdopWarningLimit,
            range = 1.5f..10.0f,
            onChange = { v -> viewModel.updateTuning { it.copy(hdopWarningLimit = (v * 10f).roundToInt() / 10f) } }
        )
        ThresholdSliderRow(
            label = "Hücre Yoklama Aralığı",
            valueText = "${t.cellLogIntervalSec} sn",
            value = t.cellLogIntervalSec.toFloat(),
            range = 15f..300f,
            onChange = { v -> viewModel.updateTuning { it.copy(cellLogIntervalSec = v.roundToInt()) } }
        )
        ThresholdSliderRow(
            label = "Zayıf Sinyal Eşiği",
            valueText = "${t.weakSignalDbm} dBm",
            value = t.weakSignalDbm.toFloat(),
            range = -130f..-85f,
            onChange = { v -> viewModel.updateTuning { it.copy(weakSignalDbm = v.roundToInt()) } }
        )
        ThresholdSliderRow(
            label = "IMSI Sezgisel Hassasiyet (1-3)",
            valueText = "Seviye ${t.imsiAnomalySensitivity}",
            value = t.imsiAnomalySensitivity.toFloat(),
            range = 1f..3f,
            onChange = { v -> viewModel.updateTuning { it.copy(imsiAnomalySensitivity = v.roundToInt()) } }
        )
        ThresholdSliderRow(
            label = "Soğuk Pil Alarmı",
            valueText = String.format(Locale.US, "%.1f°C", t.coldBatteryAlertC),
            value = t.coldBatteryAlertC,
            range = -10f..12f,
            onChange = { v -> viewModel.updateTuning { it.copy(coldBatteryAlertC = v.roundToInt().toFloat()) } }
        )
        ThresholdSliderRow(
            label = "Sıcak Pil Alarmı",
            valueText = String.format(Locale.US, "%.1f°C", t.hotBatteryAlertC),
            value = t.hotBatteryAlertC,
            range = 35f..50f,
            onChange = { v -> viewModel.updateTuning { it.copy(hotBatteryAlertC = v.roundToInt().toFloat()) } }
        )
        ThresholdSliderRow(
            label = "Son % Pil Uyarısı",
            valueText = "%${t.autoLast20Percent}",
            value = t.autoLast20Percent.toFloat(),
            range = 10f..40f,
            onChange = { v -> viewModel.updateTuning { it.copy(autoLast20Percent = v.roundToInt()) } }
        )
        ThresholdSliderRow(
            label = "Ekran Parlaklık Tavanı",
            valueText = "%${(t.maxBrightnessCap * 100f).roundToInt()}",
            value = t.maxBrightnessCap,
            range = 0.08f..1.0f,
            onChange = { v -> viewModel.updateTuning { it.copy(maxBrightnessCap = (v * 20f).roundToInt() / 20f) } }
        )
        ThresholdSliderRow(
            label = "Mors Nokta Süresi",
            valueText = "${t.morseDotDurationMs} ms",
            value = t.morseDotDurationMs.toFloat(),
            range = 100f..500f,
            onChange = { v -> viewModel.updateTuning { it.copy(morseDotDurationMs = (v / 10f).roundToInt() * 10) } }
        )
    }
}

@Composable
private fun ThresholdSliderRow(
    label: String,
    valueText: String,
    value: Float,
    range: ClosedFloatingPointRange<Float>,
    onChange: (Float) -> Unit
) {
    val colors = NoxaThemeTokens.colors
    Column(modifier = Modifier.fillMaxWidth()) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Text(label, style = MaterialTheme.typography.labelSmall, color = colors.textSecondary)
            Text(valueText, style = MaterialTheme.typography.labelSmall, color = colors.accent, fontWeight = FontWeight.Bold)
        }
        Slider(
            value = value.coerceIn(range.start, range.endInclusive),
            onValueChange = onChange,
            valueRange = range,
            colors = SliderDefaults.colors(
                thumbColor = colors.accent,
                activeTrackColor = colors.accent
            )
        )
    }
}

@Composable
private fun ConfigBackupCard(
    state: NoxaUiState,
    viewModel: NoxaViewModel,
    onCopyText: (String) -> Unit
) {
    val colors = NoxaThemeTokens.colors
    var importBuffer by rememberSaveable { mutableStateOf("") }

    TacticalCard(title = "YAPILANDIRMA JSON İHRAÇ / İTHAL") {
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Button(
                onClick = { viewModel.exportConfigToSafAndPreview() },
                colors = ButtonDefaults.buttonColors(containerColor = colors.accent, contentColor = colors.background),
                shape = RoundedCornerShape(6.dp),
                modifier = Modifier.weight(1f)
            ) {
                Icon(Icons.Default.Upload, contentDescription = null, modifier = Modifier.size(15.dp))
                Spacer(modifier = Modifier.width(4.dp))
                Text("JSON İHRAÇ", style = MaterialTheme.typography.labelLarge)
            }
            OutlinedButton(
                onClick = { viewModel.resetConfigToDefaults() },
                border = BorderStroke(1.dp, colors.statusDanger),
                shape = RoundedCornerShape(6.dp),
                modifier = Modifier.weight(1f)
            ) {
                Icon(Icons.Default.RestartAlt, contentDescription = null, tint = colors.statusDanger, modifier = Modifier.size(15.dp))
                Spacer(modifier = Modifier.width(4.dp))
                Text("SIFIRLA", color = colors.statusDanger, style = MaterialTheme.typography.labelLarge)
            }
        }

        state.exportedConfigJson?.let { exported ->
            Spacer(modifier = Modifier.height(8.dp))
            Surface(
                color = colors.surfaceElevated,
                shape = RoundedCornerShape(6.dp),
                border = BorderStroke(1.dp, colors.border),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(modifier = Modifier.padding(8.dp)) {
                    Text(
                        text = exported.take(450) + if (exported.length > 450) "\n..." else "",
                        style = MaterialTheme.typography.labelSmall,
                        color = colors.textSecondary
                    )
                    Spacer(modifier = Modifier.height(6.dp))
                    OutlinedButton(
                        onClick = { onCopyText(exported) },
                        border = BorderStroke(1.dp, colors.border),
                        shape = RoundedCornerShape(6.dp)
                    ) {
                        Text("TAM JSON'U PANOYA KOPYALA", style = MaterialTheme.typography.labelSmall)
                    }
                }
            }
        }

        Spacer(modifier = Modifier.height(8.dp))
        TacticalTextField(
            value = importBuffer,
            onValueChange = { importBuffer = it },
            label = "İçe Aktarılacak JSON Yapıştır",
            singleLine = false,
            modifier = Modifier.fillMaxWidth()
        )
        Spacer(modifier = Modifier.height(6.dp))
        OutlinedButton(
            onClick = {
                if (importBuffer.isNotBlank()) {
                    viewModel.importConfigJson(importBuffer)
                    importBuffer = ""
                }
            },
            enabled = importBuffer.isNotBlank(),
            border = BorderStroke(1.dp, colors.accent),
            shape = RoundedCornerShape(6.dp),
            modifier = Modifier.fillMaxWidth()
        ) {
            Icon(Icons.Default.Download, contentDescription = null, tint = colors.accent, modifier = Modifier.size(15.dp))
            Spacer(modifier = Modifier.width(6.dp))
            Text("JSON YAPILANDIRMAYI İÇE AKTAR", color = colors.accent, style = MaterialTheme.typography.labelLarge)
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun <T> OptionChipGroup(
    title: String,
    options: List<T>,
    selected: T,
    labelOf: (T) -> String,
    onSelect: (T) -> Unit
) {
    val colors = NoxaThemeTokens.colors
    Column(modifier = Modifier.fillMaxWidth()) {
        Text(text = title, style = MaterialTheme.typography.labelSmall, color = colors.textSecondary)
        Spacer(modifier = Modifier.height(4.dp))
        FlowRow(
            horizontalArrangement = Arrangement.spacedBy(6.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            options.forEach { item ->
                val isSel = item == selected
                Surface(
                    color = if (isSel) colors.accent.copy(alpha = 0.18f) else colors.surfaceElevated,
                    shape = RoundedCornerShape(6.dp),
                    border = BorderStroke(1.dp, if (isSel) colors.accent else colors.border),
                    modifier = Modifier.clickable { onSelect(item) }
                ) {
                    Text(
                        text = labelOf(item),
                        style = MaterialTheme.typography.labelSmall,
                        color = if (isSel) colors.accent else colors.textPrimary,
                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 6.dp)
                    )
                }
            }
        }
    }
}

private fun formatBytes(bytes: Long): String {
    if (bytes < 1024L) return "$bytes B"
    val kb = bytes / 1024.0
    if (kb < 1024.0) return String.format(Locale.US, "%.1f KB", kb)
    val mb = kb / 1024.0
    if (mb < 1024.0) return String.format(Locale.US, "%.1f MB", mb)
    return String.format(Locale.US, "%.2f GB", mb / 1024.0)
}

private fun launchIntentSafe(context: Context, intent: Intent) {
    runCatching { context.startActivity(intent) }
}

private fun copyToClipboard(context: Context, text: String) {
    val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager ?: return
    cm.setPrimaryClip(ClipData.newPlainText("NOXA_ATA_CONFIG", text))
}
