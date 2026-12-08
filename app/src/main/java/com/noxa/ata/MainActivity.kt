package com.noxa.ata

import android.net.Uri
import android.os.Bundle
import android.view.KeyEvent
import android.view.WindowManager
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.viewModels
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Build
import androidx.compose.material.icons.filled.CleaningServices
import androidx.compose.material.icons.filled.Explore
import androidx.compose.material.icons.filled.PowerSettingsNew
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.Tune
import androidx.compose.material.icons.filled.VerifiedUser
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationBarItemDefaults
import androidx.compose.material3.NavigationRail
import androidx.compose.material3.NavigationRailItem
import androidx.compose.material3.NavigationRailItemDefaults
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.VerticalDivider
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.noxa.ata.core.audit.KeystoreSecurityLevel
import com.noxa.ata.core.config.VisualMode
import com.noxa.ata.ui.NoxaUiState
import com.noxa.ata.ui.NoxaViewModel
import com.noxa.ata.ui.UiOneShotEvent
import com.noxa.ata.ui.screens.ControlCenterScreen
import com.noxa.ata.ui.screens.HudDashboardScreen
import com.noxa.ata.ui.screens.TacticalCard
import com.noxa.ata.ui.screens.TelemetryGridRow
import com.noxa.ata.ui.screens.ToolsScreen
import com.noxa.ata.ui.theme.NoxaAtaTheme
import com.noxa.ata.ui.theme.NoxaThemeTokens
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.TimeZone

private enum class MainNavTab(val label: String, val icon: ImageVector) {
    HUD("HUD", Icons.Default.Explore),
    TOOLS("ARAÇLAR", Icons.Default.Build),
    CONTROL("KONTROL", Icons.Default.Tune),
    AUDIT("DENETİM", Icons.Default.VerifiedUser)
}

private enum class InlineAuditTab(val label: String) {
    FLOW("AKIŞ"),
    PERMS("İZİNLER"),
    HARDWARE("DONANIM"),
    EVENTS("GÜNLÜK")
}

class MainActivity : ComponentActivity() {

    private val viewModel: NoxaViewModel by viewModels()

    private val permissionLauncher = registerForActivityResult(
        ActivityResultContracts.RequestMultiplePermissions()
    ) { results ->
        viewModel.onPermissionsResultChanged()
        val granted = results.values.count { it }
        val total = results.size
        if (total > 0) {
            Toast.makeText(
                this,
                "İzin sonucu: $granted/$total onaylandı",
                Toast.LENGTH_SHORT
            ).show()
        }
    }

    private val safTreeLauncher = registerForActivityResult(
        ActivityResultContracts.OpenDocumentTree()
    ) { uri: Uri? ->
        if (uri != null) {
            viewModel.onSafRootSelected(uri)
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        setContent {
            val state by viewModel.uiState.collectAsState()

            LaunchedEffect(state.config.flagSecureEnabled) {
                applyFlagSecure(state.config.flagSecureEnabled)
            }

            LaunchedEffect(
                state.config.visualMode,
                state.config.tuning.maxBrightnessCap,
                state.dimScreenOverride
            ) {
                applyBrightnessPolicy(
                    visualMode = state.config.visualMode,
                    maxCap = state.config.tuning.maxBrightnessCap,
                    dimOverride = state.dimScreenOverride
                )
            }

            LaunchedEffect(Unit) {
                viewModel.events.collect { event ->
                    when (event) {
                        is UiOneShotEvent.Toast -> {
                            Toast.makeText(this@MainActivity, event.message, Toast.LENGTH_SHORT).show()
                        }

                        is UiOneShotEvent.RequestPermissions -> {
                            if (event.rationale.isNotBlank()) {
                                Toast.makeText(this@MainActivity, event.rationale, Toast.LENGTH_LONG).show()
                            }
                            if (event.permissions.isNotEmpty()) {
                                permissionLauncher.launch(event.permissions.toTypedArray())
                            }
                        }
                    }
                }
            }

            NoxaAtaTheme(visualMode = state.config.visualMode) {
                NoxaRootScaffold(
                    state = state,
                    viewModel = viewModel,
                    onPickSafFolder = { safTreeLauncher.launch(null) }
                )
            }
        }
    }

    override fun onStart() {
        super.onStart()
        viewModel.onAppForegroundChanged(true)
    }

    override fun onStop() {
        viewModel.onAppForegroundChanged(false)
        super.onStop()
    }

    override fun onKeyDown(keyCode: Int, event: KeyEvent?): Boolean {
        return when (keyCode) {
            KeyEvent.KEYCODE_VOLUME_UP -> {
                if (viewModel.handleVolumeKeyAction(isVolumeUp = true)) true
                else super.onKeyDown(keyCode, event)
            }

            KeyEvent.KEYCODE_VOLUME_DOWN -> {
                if (viewModel.handleVolumeKeyAction(isVolumeUp = false)) true
                else super.onKeyDown(keyCode, event)
            }

            else -> super.onKeyDown(keyCode, event)
        }
    }

    private fun applyFlagSecure(enabled: Boolean) {
        if (enabled) {
            window.addFlags(WindowManager.LayoutParams.FLAG_SECURE)
        } else {
            window.clearFlags(WindowManager.LayoutParams.FLAG_SECURE)
        }
    }

    private fun applyBrightnessPolicy(
        visualMode: VisualMode,
        maxCap: Float,
        dimOverride: Boolean
    ) {
        val attrs = window.attributes
        attrs.screenBrightness = when {
            dimOverride -> 0.02f
            visualMode == VisualMode.NIGHT_RED -> maxCap.coerceIn(0.02f, 0.15f)
            visualMode == VisualMode.SUNLIGHT_CONTRAST -> maxCap.coerceIn(0.60f, 1.0f)
            maxCap < 0.99f -> maxCap.coerceIn(0.05f, 1.0f)
            else -> WindowManager.LayoutParams.BRIGHTNESS_OVERRIDE_NONE
        }
        window.attributes = attrs
    }
}

@Composable
private fun NoxaRootScaffold(
    state: NoxaUiState,
    viewModel: NoxaViewModel,
    onPickSafFolder: () -> Unit
) {
    val colors = NoxaThemeTokens.colors
    var selectedTab by rememberSaveable { mutableStateOf(MainNavTab.HUD) }

    BoxWithConstraints(
        modifier = Modifier
            .fillMaxSize()
            .background(colors.background)
    ) {
        val isWideScreen = maxWidth >= 600.dp

        if (isWideScreen) {
            Row(
                modifier = Modifier
                    .fillMaxSize()
                    .statusBarsPadding()
            ) {
                NavigationRail(
                    containerColor = colors.surface,
                    modifier = Modifier.fillMaxHeight()
                ) {
                    Spacer(modifier = Modifier.height(12.dp))
                    MainNavTab.entries.forEach { tab ->
                        val selected = tab == selectedTab
                        NavigationRailItem(
                            selected = selected,
                            onClick = { selectedTab = tab },
                            icon = {
                                Icon(
                                    imageVector = tab.icon,
                                    contentDescription = tab.label,
                                    modifier = Modifier.size(20.dp)
                                )
                            },
                            label = {
                                Text(
                                    text = tab.label,
                                    style = MaterialTheme.typography.labelSmall,
                                    fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            },
                            colors = NavigationRailItemDefaults.colors(
                                selectedIconColor = colors.accent,
                                selectedTextColor = colors.accent,
                                unselectedIconColor = colors.textSecondary,
                                unselectedTextColor = colors.textSecondary,
                                indicatorColor = colors.accent.copy(alpha = 0.14f)
                            )
                        )
                    }
                }
                VerticalDivider(color = colors.border)
                Box(
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxHeight(),
                    contentAlignment = Alignment.TopCenter
                ) {
                    NoxaTabContent(
                        selectedTab = selectedTab,
                        state = state,
                        viewModel = viewModel,
                        onPickSafFolder = onPickSafFolder,
                        modifier = Modifier
                            .fillMaxHeight()
                            .widthIn(max = 840.dp)
                            .fillMaxWidth()
                    )
                }
            }
        } else {
            Scaffold(
                containerColor = colors.background,
                topBar = {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .background(colors.surface)
                            .statusBarsPadding()
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 12.dp, vertical = 8.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Image(
                                painter = painterResource(id = R.drawable.noxa_app_logo),
                                contentDescription = "NOXA_ATA",
                                modifier = Modifier
                                    .size(28.dp)
                                    .clip(RoundedCornerShape(6.dp))
                            )
                            Spacer(modifier = Modifier.width(10.dp))
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = "NOXA_ATA",
                                    style = MaterialTheme.typography.titleMedium,
                                    color = colors.textPrimary,
                                    maxLines = 1
                                )
                                Text(
                                    text = "ÇEVRİMDIŞI SAHA PLATFORMU • ${state.config.activeProfile.displayName}",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = colors.textSecondary,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                        }
                        HorizontalDivider(color = colors.border)
                    }
                },
                bottomBar = {
                    Column {
                        HorizontalDivider(color = colors.border)
                        NavigationBar(
                            containerColor = colors.surface,
                            tonalElevation = 0.dp
                        ) {
                            MainNavTab.entries.forEach { tab ->
                                val selected = tab == selectedTab
                                NavigationBarItem(
                                    selected = selected,
                                    onClick = { selectedTab = tab },
                                    icon = {
                                        Icon(
                                            imageVector = tab.icon,
                                            contentDescription = tab.label,
                                            modifier = Modifier.size(20.dp)
                                        )
                                    },
                                    label = {
                                        Text(
                                            text = tab.label,
                                            style = MaterialTheme.typography.labelSmall,
                                            fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                    },
                                    colors = NavigationBarItemDefaults.colors(
                                        selectedIconColor = colors.accent,
                                        selectedTextColor = colors.accent,
                                        unselectedIconColor = colors.textSecondary,
                                        unselectedTextColor = colors.textSecondary,
                                        indicatorColor = colors.accent.copy(alpha = 0.14f)
                                    )
                                )
                            }
                        }
                    }
                }
            ) { innerPadding ->
                NoxaTabContent(
                    selectedTab = selectedTab,
                    state = state,
                    viewModel = viewModel,
                    onPickSafFolder = onPickSafFolder,
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(innerPadding)
                )
            }
        }
    }
}

@Composable
private fun NoxaTabContent(
    selectedTab: MainNavTab,
    state: NoxaUiState,
    viewModel: NoxaViewModel,
    onPickSafFolder: () -> Unit,
    modifier: Modifier = Modifier
) {
    when (selectedTab) {
        MainNavTab.HUD -> HudDashboardScreen(
            state = state,
            viewModel = viewModel,
            modifier = modifier
        )

        MainNavTab.TOOLS -> ToolsScreen(
            state = state,
            viewModel = viewModel,
            modifier = modifier
        )

        MainNavTab.CONTROL -> ControlCenterScreen(
            state = state,
            viewModel = viewModel,
            onPickSafFolder = onPickSafFolder,
            modifier = modifier
        )

        MainNavTab.AUDIT -> InlineAuditPanel(
            state = state,
            viewModel = viewModel,
            modifier = modifier
        )
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun InlineAuditPanel(
    state: NoxaUiState,
    viewModel: NoxaViewModel,
    modifier: Modifier = Modifier
) {
    val colors = NoxaThemeTokens.colors
    val context = LocalContext.current
    var subTab by rememberSaveable { mutableStateOf(InlineAuditTab.FLOW) }
    val timeFmt = remember(state.config.useUtcTime) {
        SimpleDateFormat("HH:mm:ss", Locale.US).apply {
            if (state.config.useUtcTime) timeZone = TimeZone.getTimeZone("UTC")
        }
    }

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
            InlineAuditTab.entries.forEach { tab ->
                val selected = tab == subTab
                Surface(
                    color = if (selected) colors.accent.copy(alpha = 0.18f) else colors.surfaceElevated,
                    shape = RoundedCornerShape(6.dp),
                    border = BorderStroke(1.dp, if (selected) colors.accent else colors.border),
                    modifier = Modifier.clickable { subTab = tab }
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
            when (subTab) {
                InlineAuditTab.FLOW -> {
                    item {
                        val flow = state.liveFlow
                        TacticalCard(
                            title = "SIFIR KARA KUTU — CANLI AKIŞ",
                            trailingBadge = if (flow.diskWritesBlockedByTrainingMode) "SALT OKUNUR" else "AKTİF",
                            badgeColor = if (flow.diskWritesBlockedByTrainingMode) colors.statusInfo else colors.statusOk
                        ) {
                            TelemetryGridRow(
                                "Servisler",
                                if (flow.activeServices.isEmpty()) "Yok (Ön Plan)" else flow.activeServices.joinToString(),
                                "Aktif Sensör",
                                "${flow.activeSensorCount} / ${flow.sensors.size}"
                            )
                            TelemetryGridRow(
                                "Örneklem",
                                flow.totalSampleCount.toString(),
                                "Disk Yazımı",
                                formatCompactBytes(flow.totalBytesWritten)
                            )
                            Spacer(modifier = Modifier.height(8.dp))
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                OutlinedButton(
                                    onClick = { viewModel.resetAuditCounters() },
                                    border = BorderStroke(1.dp, colors.border),
                                    shape = RoundedCornerShape(6.dp),
                                    contentPadding = PaddingValues(horizontal = 8.dp, vertical = 8.dp),
                                    modifier = Modifier.weight(1f)
                                ) {
                                    Icon(Icons.Default.CleaningServices, contentDescription = null, modifier = Modifier.size(15.dp))
                                    Spacer(modifier = Modifier.width(4.dp))
                                    Text("SIFIRLA", style = MaterialTheme.typography.labelLarge, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                }
                                Button(
                                    onClick = { viewModel.executeMasterKillSwitch() },
                                    colors = ButtonDefaults.buttonColors(containerColor = colors.statusDanger, contentColor = Color.White),
                                    shape = RoundedCornerShape(6.dp),
                                    contentPadding = PaddingValues(horizontal = 8.dp, vertical = 8.dp),
                                    modifier = Modifier.weight(1f)
                                ) {
                                    Icon(Icons.Default.PowerSettingsNew, contentDescription = null, modifier = Modifier.size(15.dp))
                                    Spacer(modifier = Modifier.width(4.dp))
                                    Text("KILL SWITCH", style = MaterialTheme.typography.labelLarge, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                }
                            }
                        }
                    }

                    item {
                        val sensors = state.liveFlow.sensors.values.sortedByDescending { it.active }
                        TacticalCard(title = "SENSÖR DİNLEYİCİLERİ (${sensors.size})") {
                            if (sensors.isEmpty()) {
                                Text("Henüz sensör örneklemi alınmadı.", style = MaterialTheme.typography.bodySmall, color = colors.textSecondary)
                            } else {
                                sensors.forEach { s ->
                                    Row(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .padding(vertical = 3.dp),
                                        horizontalArrangement = Arrangement.SpaceBetween
                                    ) {
                                        Text("${s.name} (${s.sampleCount}x)", style = MaterialTheme.typography.bodySmall, color = colors.textPrimary, modifier = Modifier.weight(1f))
                                        Text(
                                            text = if (s.active) "AÇIK" else "DURDU",
                                            style = MaterialTheme.typography.labelSmall,
                                            color = if (s.active) colors.statusOk else colors.disabledText,
                                            fontWeight = FontWeight.Bold
                                        )
                                    }
                                }
                            }
                        }
                    }

                    item {
                        val writes = state.liveFlow.diskWrites.values.sortedByDescending { it.lastWriteMs }
                        TacticalCard(title = "DİSK / SAF YAZIMLARI") {
                            if (writes.isEmpty()) {
                                Text("Bu oturumda diske yazılan veri yok (0 B).", style = MaterialTheme.typography.bodySmall, color = colors.textSecondary)
                            } else {
                                writes.forEach { w ->
                                    Row(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .padding(vertical = 3.dp),
                                        horizontalArrangement = Arrangement.SpaceBetween
                                    ) {
                                        Text("${w.targetFile} (${w.writeOps}x)", style = MaterialTheme.typography.bodySmall, color = colors.textPrimary, modifier = Modifier.weight(1f))
                                        Text(formatCompactBytes(w.totalBytesWritten), style = MaterialTheme.typography.labelSmall, color = colors.accent)
                                    }
                                }
                            }
                        }
                    }
                }

                InlineAuditTab.PERMS -> {
                    item {
                        val rows = state.permissionAudit
                        val granted = rows.count { it.applicableOnThisSdk && it.granted }
                        val total = rows.count { it.applicableOnThisSdk }
                        TacticalCard(
                            title = "JUST-IN-TIME İZİN MATRİSİ",
                            trailingBadge = "$granted / $total",
                            badgeColor = colors.accent
                        ) {
                            OutlinedButton(
                                onClick = {
                                    runCatching {
                                        context.startActivity(viewModel.permissionController.buildAppDetailsSettingsIntent())
                                    }
                                },
                                border = BorderStroke(1.dp, colors.border),
                                shape = RoundedCornerShape(6.dp),
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Icon(Icons.Default.Settings, contentDescription = null, modifier = Modifier.size(15.dp))
                                Spacer(modifier = Modifier.width(6.dp))
                                Text("SİSTEM İZİN EKRANINI AÇ", style = MaterialTheme.typography.labelLarge, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            }
                            Spacer(modifier = Modifier.height(8.dp))

                            rows.forEachIndexed { idx, row ->
                                val statusColor = when {
                                    !row.applicableOnThisSdk -> colors.disabledText
                                    row.pendingRevokeOnKill -> colors.statusInfo
                                    row.granted -> colors.statusOk
                                    row.neededByActiveModules -> colors.statusWarn
                                    else -> colors.textSecondary
                                }
                                val statusLabel = when {
                                    !row.applicableOnThisSdk -> "SDK N/A"
                                    row.pendingRevokeOnKill -> "İADE BEKLİYOR"
                                    row.granted -> "VERİLDİ"
                                    row.neededByActiveModules -> "EKSİK"
                                    else -> "PASİF"
                                }
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Text(
                                        text = row.rationale.label,
                                        style = MaterialTheme.typography.labelLarge,
                                        color = colors.textPrimary,
                                        modifier = Modifier.weight(1f)
                                    )
                                    Spacer(modifier = Modifier.width(8.dp))
                                    Text(
                                        text = statusLabel,
                                        style = MaterialTheme.typography.labelSmall,
                                        color = statusColor,
                                        fontWeight = FontWeight.Bold
                                    )
                                }
                                Text(
                                    text = row.rationale.rationaleText,
                                    style = MaterialTheme.typography.labelSmall,
                                    color = colors.textSecondary
                                )
                                if (row.applicableOnThisSdk && !row.granted) {
                                    Spacer(modifier = Modifier.height(4.dp))
                                    OutlinedButton(
                                        onClick = {
                                            viewModel.requestPermissionsExplicit(
                                                listOf(row.rationale.permission),
                                                row.rationale.rationaleText
                                            )
                                        },
                                        border = BorderStroke(1.dp, colors.accent),
                                        shape = RoundedCornerShape(6.dp),
                                        contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp)
                                    ) {
                                        Text("İZNİ İSTE", color = colors.accent, style = MaterialTheme.typography.labelSmall)
                                    }
                                }
                                if (idx < rows.lastIndex) {
                                    HorizontalDivider(color = colors.border, modifier = Modifier.padding(vertical = 7.dp))
                                }
                            }
                        }
                    }
                }

                InlineAuditTab.HARDWARE -> {
                    item {
                        val rep = state.hardwareReport
                        TacticalCard(
                            title = "DONANIM & KEYSTORE ENVANTERİ",
                            trailingBadge = rep?.primaryAbi ?: "...",
                            badgeColor = colors.statusInfo
                        ) {
                            if (rep == null) {
                                Text("Taranıyor...", style = MaterialTheme.typography.bodySmall, color = colors.textSecondary)
                            } else {
                                val ksColor = when (rep.keystoreLevel) {
                                    KeystoreSecurityLevel.STRONGBOX, KeystoreSecurityLevel.TEE_HARDWARE -> colors.statusOk
                                    KeystoreSecurityLevel.SOFTWARE_ONLY -> colors.statusWarn
                                    KeystoreSecurityLevel.UNKNOWN -> colors.statusDanger
                                }
                                Text(
                                    text = "${rep.deviceModel} • ${rep.androidRelease} (API ${rep.sdkInt})",
                                    style = MaterialTheme.typography.titleSmall,
                                    color = colors.textPrimary
                                )
                                Text(
                                    text = "Keystore: ${rep.keystoreLevel.label}",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = ksColor
                                )
                                Spacer(modifier = Modifier.height(8.dp))
                                val flags = listOf(
                                    "GPS" to rep.hasGps,
                                    "Barometre" to rep.hasBarometer,
                                    "Manyetometre" to rep.hasMagnetometer,
                                    "Jiroskop" to rep.hasGyroscope,
                                    "İvmeölçer" to rep.hasAccelerometer,
                                    "Adım Sayar" to rep.hasStepCounter,
                                    "Modem" to rep.hasTelephony,
                                    "BLE" to rep.hasBle,
                                    "Wi-Fi Direct" to rep.hasWifiDirect,
                                    "Flaş" to rep.hasCameraFlash,
                                    "Mikrofon" to rep.hasMicrophone
                                )
                                FlowRow(
                                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                                    verticalArrangement = Arrangement.spacedBy(6.dp)
                                ) {
                                    flags.forEach { (name, ok) ->
                                        val c = if (ok) colors.statusOk else colors.disabledText
                                        Box(
                                            modifier = Modifier
                                                .background(c.copy(alpha = 0.14f), RoundedCornerShape(4.dp))
                                                .border(1.dp, c, RoundedCornerShape(4.dp))
                                                .padding(horizontal = 6.dp, vertical = 2.dp)
                                        ) {
                                            Text(
                                                text = if (ok) "✓ $name" else "✕ $name",
                                                style = MaterialTheme.typography.labelSmall,
                                                color = c
                                            )
                                        }
                                    }
                                }
                                Spacer(modifier = Modifier.height(8.dp))
                                rep.sensorLabels.forEach { (k, v) ->
                                    Text(
                                        text = "$k: $v",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = if (v.startsWith("YOK")) colors.statusWarn else colors.textSecondary
                                    )
                                }
                                Spacer(modifier = Modifier.height(8.dp))
                                OutlinedButton(
                                    onClick = { viewModel.refreshAllDiagnostics() },
                                    border = BorderStroke(1.dp, colors.border),
                                    shape = RoundedCornerShape(6.dp),
                                    modifier = Modifier.fillMaxWidth()
                                ) {
                                    Icon(Icons.Default.Refresh, contentDescription = null, modifier = Modifier.size(15.dp))
                                    Spacer(modifier = Modifier.width(6.dp))
                                    Text("YENİDEN TARA", style = MaterialTheme.typography.labelLarge)
                                }
                            }
                        }
                    }
                }

                InlineAuditTab.EVENTS -> {
                    item {
                        val events = state.liveFlow.recentEvents
                        TacticalCard(title = "OTURUM OLAY GÜNLÜĞÜ (${events.size})") {
                            if (events.isEmpty()) {
                                Text("Henüz olay yok.", style = MaterialTheme.typography.bodySmall, color = colors.textSecondary)
                            } else {
                                events.forEachIndexed { idx, ev ->
                                    Text(
                                        text = "${timeFmt.format(Date(ev.timestampMs))} [${ev.category}] ${ev.message}",
                                        style = MaterialTheme.typography.bodySmall,
                                        color = when (ev.category) {
                                            "KILL", "UYARI", "ENGEL" -> colors.statusDanger
                                            "OPSEC", "SIGINT" -> colors.statusWarn
                                            else -> colors.textPrimary
                                        }
                                    )
                                    if (idx < events.lastIndex) {
                                        HorizontalDivider(color = colors.border, modifier = Modifier.padding(vertical = 4.dp))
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

private fun formatCompactBytes(bytes: Long): String {
    if (bytes < 1024L) return "$bytes B"
    val kb = bytes / 1024.0
    if (kb < 1024.0) return String.format(Locale.US, "%.1f KB", kb)
    return String.format(Locale.US, "%.2f MB", kb / 1024.0)
}
