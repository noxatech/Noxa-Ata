package com.noxa.ata.ui

import android.Manifest
import android.annotation.SuppressLint
import android.app.Application
import android.content.Context
import android.hardware.camera2.CameraCharacteristics
import android.hardware.camera2.CameraManager
import android.net.Uri
import android.os.Build
import android.os.VibrationEffect
import android.os.Vibrator
import android.os.VibratorManager
import android.telephony.SmsManager
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.noxa.ata.core.audit.HardwareInventory
import com.noxa.ata.core.audit.HardwareReport
import com.noxa.ata.core.audit.LiveDataFlowMonitor
import com.noxa.ata.core.audit.LiveFlowSnapshot
import com.noxa.ata.core.audit.PermissionAuditRow
import com.noxa.ata.core.audit.PermissionController
import com.noxa.ata.core.audit.RadioHardwareStatus
import com.noxa.ata.core.audit.ThermalBatteryState
import com.noxa.ata.core.config.AngleUnit
import com.noxa.ata.core.config.AppConfig
import com.noxa.ata.core.config.ConfigRepository
import com.noxa.ata.core.config.CoordFormat
import com.noxa.ata.core.config.ThresholdTuning
import com.noxa.ata.core.config.UnitSystem
import com.noxa.ata.core.config.VisualMode
import com.noxa.ata.core.config.VolumeKeyAction
import com.noxa.ata.core.math.GeoCore
import com.noxa.ata.core.model.ModuleId
import com.noxa.ata.core.model.NoxaCatalog
import com.noxa.ata.core.model.ScenarioProfile
import com.noxa.ata.core.packs.LoadedSafPack
import com.noxa.ata.core.packs.PackVerificationReport
import com.noxa.ata.core.packs.SafPackManager
import com.noxa.ata.core.packs.SafScanSummary
import com.noxa.ata.core.preflight.PreFlightReport
import com.noxa.ata.core.preflight.PreFlightRunner
import com.noxa.ata.engine.CompassSensorEngine
import com.noxa.ata.engine.AcousticRescueEngine
import com.noxa.ata.engine.AcousticRescueSnapshot
import com.noxa.ata.engine.BacktrackEngine
import com.noxa.ata.engine.BacktrackSnapshot
import com.noxa.ata.engine.GnssEngine
import com.noxa.ata.engine.GnssSnapshot
import com.noxa.ata.engine.SafetyWatchdogEngine
import com.noxa.ata.engine.SafetyWatchdogSnapshot
import com.noxa.ata.engine.SignalGuidanceSnapshot
import com.noxa.ata.engine.SignalHunterEngine
import com.noxa.ata.engine.SirenMode
import com.noxa.ata.engine.SensorTelemetrySnapshot
import com.noxa.ata.engine.TelemetryCellEngine
import com.noxa.ata.engine.TelemetryCellSnapshot
import com.noxa.ata.service.EngineServiceSnapshot
import com.noxa.ata.service.NoxaEngineService
import com.noxa.ata.service.QuickPinRecord
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import java.util.Locale

data class QueuedSmsMessage(
    val id: Long,
    val createdAtMs: Long,
    val destination: String,
    val body: String,
    val sent: Boolean = false,
    val statusText: String = "Kuyrukta"
)

data class MorseBeaconState(
    val active: Boolean = false,
    val isSosLoop: Boolean = false,
    val currentText: String = "",
    val torchLit: Boolean = false,
    val screenLit: Boolean = false,
    val lastError: String? = null
)

data class NoxaUiState(
    val config: AppConfig = AppConfig(),
    val hardwareReport: HardwareReport? = null,
    val battery: ThermalBatteryState = ThermalBatteryState(),
    val radioStatus: RadioHardwareStatus? = null,
    val permissionAudit: List<PermissionAuditRow> = emptyList(),
    val liveFlow: LiveFlowSnapshot = LiveFlowSnapshot(),
    val service: EngineServiceSnapshot = EngineServiceSnapshot(),
    val gnss: GnssSnapshot = GnssSnapshot(),
    val sensors: SensorTelemetrySnapshot = SensorTelemetrySnapshot(),
    val cell: TelemetryCellSnapshot = TelemetryCellSnapshot(),
    val safSummary: SafScanSummary = SafScanSummary(),
    val packVerifications: Map<String, PackVerificationReport> = emptyMap(),
    val verifyingPackId: String? = null,
    val compassLockOverrideDeg: Float? = null,
    val dimScreenOverride: Boolean = false,
    val morseBeacon: MorseBeaconState = MorseBeaconState(),
    val smsQueue: List<QueuedSmsMessage> = emptyList(),
    val localPins: List<QuickPinRecord> = emptyList(),
    val exportedConfigJson: String? = null,
    val preFlightReport: PreFlightReport? = null
) {
    val allQuickPins: List<QuickPinRecord>
        get() = (service.quickPins + localPins)
            .distinctBy { it.timestampMs }
            .sortedByDescending { it.timestampMs }
            .take(100)
}

sealed interface UiOneShotEvent {
    data class Toast(val message: String) : UiOneShotEvent
    data class RequestPermissions(val permissions: List<String>, val rationale: String) : UiOneShotEvent
}

class NoxaViewModel(application: Application) : AndroidViewModel(application) {

    private val appContext: Context = application.applicationContext

    val configRepository = ConfigRepository(appContext)
    val hardwareInventory = HardwareInventory(appContext)
    val permissionController = PermissionController(appContext)
    val safPackManager = SafPackManager(appContext)

    private val localGnssEngine = GnssEngine(appContext)
    private val localSensorEngine = CompassSensorEngine(appContext)
    private val localCellEngine = TelemetryCellEngine(appContext)
    private val signalHunter = SignalHunterEngine()
    private val backtrackEngine = BacktrackEngine()
    private val acousticEngine = AcousticRescueEngine()
    private val safetyWatchdog = SafetyWatchdogEngine(appContext) { reason ->
        viewModelScope.launch {
            LiveDataFlowMonitor.logEvent("ACİL", "Otomatik kurtarma tetiklendi: $reason")
            enqueueOrSendEmergencySms(
                customBody = "[NOXA_ATA ACİL] $reason | ${buildFormattedEmergencySms()}"
            )
            acousticEngine.startSiren(SirenMode.SOS_WHISTLE)
            startMorseBeacon("SOS", loop = true, useTorch = true)
        }
    }

    val signalGuidance: StateFlow<SignalGuidanceSnapshot> = signalHunter.guidance
    val backtrackState: StateFlow<BacktrackSnapshot> = backtrackEngine.state
    val acousticState: StateFlow<AcousticRescueSnapshot> = acousticEngine.state
    val safetyState: StateFlow<SafetyWatchdogSnapshot> = safetyWatchdog.state

    private val _showTowerOnCompass = MutableStateFlow(true)
    val showTowerOnCompass: StateFlow<Boolean> = _showTowerOnCompass.asStateFlow()
    private val _signalAlertEnabled = MutableStateFlow(true)
    val signalAlertEnabled: StateFlow<Boolean> = _signalAlertEnabled.asStateFlow()
    private val _showBacktrackOnCompass = MutableStateFlow(true)
    val showBacktrackOnCompass: StateFlow<Boolean> = _showBacktrackOnCompass.asStateFlow()
    private var lastAlignVibeMs = 0L
    private var wasSignalAligned = false

    private val _events = MutableSharedFlow<UiOneShotEvent>(extraBufferCapacity = 16)
    val events: SharedFlow<UiOneShotEvent> = _events.asSharedFlow()

    private val _hardwareReport = MutableStateFlow<HardwareReport?>(null)
    private val _localBattery = MutableStateFlow(ThermalBatteryState())
    private val _radioStatus = MutableStateFlow<RadioHardwareStatus?>(null)
    private val _permissionAudit = MutableStateFlow<List<PermissionAuditRow>>(emptyList())
    private val _safSummary = MutableStateFlow(SafScanSummary())
    private val _packVerifications = MutableStateFlow<Map<String, PackVerificationReport>>(emptyMap())
    private val _verifyingPackId = MutableStateFlow<String?>(null)
    private val _compassLockOverride = MutableStateFlow<Float?>(null)
    private val _dimScreenOverride = MutableStateFlow(false)
    private val _morseBeacon = MutableStateFlow(MorseBeaconState())
    private val _smsQueue = MutableStateFlow<List<QueuedSmsMessage>>(emptyList())
    private val _localPins = MutableStateFlow<List<QuickPinRecord>>(emptyList())
    private val _exportedConfigJson = MutableStateFlow<String?>(null)
    private val _preFlightReport = MutableStateFlow<PreFlightReport?>(null)

    private val _config = MutableStateFlow(AppConfig())
    val config: StateFlow<AppConfig> = _config.asStateFlow()

    private var uiInForeground = true
    private var masterKillSwitchEngaged = false
    private var morseJob: Job? = null
    private var localPollJob: Job? = null
    private var lastConfigApplied: AppConfig? = null

    private val telemetryTriple = combine(
        NoxaEngineService.serviceState,
        combine(NoxaEngineService.gnssState, localGnssEngine.state) { svc, loc -> svc to loc },
        combine(NoxaEngineService.sensorState, localSensorEngine.state) { svc, loc -> svc to loc },
        combine(NoxaEngineService.cellState, localCellEngine.state) { svc, loc -> svc to loc }
    ) { svcState, gnssPair, sensorPair, cellPair ->
        val useSvc = svcState.isRunning
        TelemetryBundle(
            service = svcState,
            gnss = if (useSvc) gnssPair.first else gnssPair.second,
            sensors = if (useSvc) sensorPair.first else sensorPair.second,
            cell = if (useSvc) cellPair.first else cellPair.second
        )
    }

    private val auditBundle = combine(
        _hardwareReport,
        _localBattery,
        _radioStatus,
        _permissionAudit,
        LiveDataFlowMonitor.snapshot
    ) { hw, bat, radio, perms, flow ->
        AuditBundle(hw, bat, radio, perms, flow)
    }

    private val toolsBundle = combine(
        _safSummary,
        _packVerifications,
        _verifyingPackId,
        _morseBeacon,
        _smsQueue
    ) { saf, verif, verifId, morse, sms ->
        ToolsBundle(saf, verif, verifId, morse, sms)
    }

    private val miscBundle = combine(
        _compassLockOverride,
        _dimScreenOverride,
        _localPins,
        _exportedConfigJson,
        _preFlightReport
    ) { lockDeg, dim, pins, exported, preFlight ->
        MiscBundle(lockDeg, dim, pins, exported, preFlight)
    }

    val uiState: StateFlow<NoxaUiState> = combine(
        _config,
        telemetryTriple,
        auditBundle,
        toolsBundle,
        miscBundle
    ) { cfg, tel, aud, tools, misc ->
        val effectiveBattery = if (tel.service.isRunning && tel.service.battery.levelPercent >= 0) {
            tel.service.battery
        } else {
            aud.battery
        }
        NoxaUiState(
            config = cfg,
            hardwareReport = aud.hardware,
            battery = effectiveBattery,
            radioStatus = aud.radio,
            permissionAudit = aud.permissions,
            liveFlow = aud.liveFlow,
            service = tel.service,
            gnss = tel.gnss,
            sensors = tel.sensors,
            cell = tel.cell,
            safSummary = tools.safSummary,
            packVerifications = tools.verifications,
            verifyingPackId = tools.verifyingPackId,
            compassLockOverrideDeg = misc.compassLockDeg,
            dimScreenOverride = misc.dimScreen,
            morseBeacon = tools.morse,
            smsQueue = tools.smsQueue,
            localPins = misc.localPins,
            exportedConfigJson = misc.exportedJson,
            preFlightReport = misc.preFlightReport
        )
    }.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5_000L),
        initialValue = NoxaUiState()
    )

    init {
        viewModelScope.launch(Dispatchers.IO) {
            val report = hardwareInventory.probeHardware()
            _hardwareReport.value = report
        }

        viewModelScope.launch {
            configRepository.configFlow.collect { cfg ->
                _config.value = cfg
                LiveDataFlowMonitor.setTrainingMode(cfg.isTrainingMode())
                refreshAuditSnapshots(cfg)
                if (lastConfigApplied?.safRootTreeUri != cfg.safRootTreeUri) {
                    rescanSafPacks(cfg.safRootTreeUri)
                }
                lastConfigApplied = cfg
                syncEnginesWithState(cfg)
            }
        }

        viewModelScope.launch {
            NoxaEngineService.serviceState.collect { svc ->
                if (svc.isRunning) {
                    stopLocalEngines()
                } else {
                    syncEnginesWithState(_config.value)
                }
            }
        }

        viewModelScope.launch {
            localGnssEngine.state.collect { snap ->
                if (snap.hasFix && snap.latitude != null && snap.longitude != null) {
                    localSensorEngine.updateLocationForWmm(
                        lat = snap.latitude,
                        lon = snap.longitude,
                        altMeters = snap.altitudeMeters ?: 0.0
                    )
                }
            }
        }

        viewModelScope.launch {
            telemetryTriple.collect { telemetry ->
                signalHunter.onTelemetryUpdate(telemetry.gnss, telemetry.cell)
                backtrackEngine.onGnssUpdate(telemetry.gnss)
            }
        }

        localPollJob = viewModelScope.launch {
            while (isActive) {
                val cfg = _config.value
                _localBattery.value = hardwareInventory.readBatteryThermal(
                    coldLimitC = cfg.tuning.coldBatteryAlertC,
                    hotLimitC = cfg.tuning.hotBatteryAlertC
                )
                _radioStatus.value = permissionController.readRadioHardwareStatus()
                delay(15_000L)
            }
        }
    }

    override fun onCleared() {
        stopMorseBeacon()
        acousticEngine.stopSiren()
        safetyWatchdog.stopAll()
        localPollJob?.cancel()
        stopLocalEngines()
        super.onCleared()
    }

    fun onAppForegroundChanged(inForeground: Boolean) {
        uiInForeground = inForeground
        NoxaEngineService.notifyUiForeground(appContext, inForeground)
        localGnssEngine.setForeground(inForeground)

        if (inForeground) {
            refreshAllDiagnostics()
            syncEnginesWithState(_config.value)
        } else if (!NoxaEngineService.serviceState.value.isRunning) {
            stopLocalEngines()
        }
    }

    fun onPermissionsResultChanged() {
        refreshAllDiagnostics()
        syncEnginesWithState(_config.value)
        if (NoxaEngineService.serviceState.value.isRunning) {
            NoxaEngineService.startOrSync(appContext)
        }
    }

    fun refreshAllDiagnostics() {
        viewModelScope.launch(Dispatchers.IO) {
            val cfg = _config.value
            _hardwareReport.value = hardwareInventory.probeHardware()
            _localBattery.value = hardwareInventory.readBatteryThermal(
                cfg.tuning.coldBatteryAlertC,
                cfg.tuning.hotBatteryAlertC
            )
            _radioStatus.value = permissionController.readRadioHardwareStatus()
            _permissionAudit.value = permissionController.auditPermissionMatrix(cfg.enabledModules)
        }
    }

    fun runPreFlightCheck() {
        viewModelScope.launch(Dispatchers.IO) {
            val cfg = _config.value
            val hw = _hardwareReport.value ?: hardwareInventory.probeHardware().also { _hardwareReport.value = it }
            val bat = hardwareInventory.readBatteryThermal(
                cfg.tuning.coldBatteryAlertC,
                cfg.tuning.hotBatteryAlertC
            ).also { _localBattery.value = it }
            val radio = permissionController.readRadioHardwareStatus().also { _radioStatus.value = it }
            val perms = permissionController.auditPermissionMatrix(cfg.enabledModules).also { _permissionAudit.value = it }
            val saf = _safSummary.value

            val report = PreFlightRunner.evaluate(
                config = cfg,
                hardware = hw,
                battery = bat,
                radio = radio,
                permissions = perms,
                safSummary = saf
            )
            _preFlightReport.value = report
            emitToast(
                if (report.readyForField) "Pre-Flight: SAHA HAZIR (${report.passCount} tamam)"
                else "Pre-Flight: ${report.failCount} kritik eksik bulundu"
            )
        }
    }

    private fun refreshAuditSnapshots(cfg: AppConfig) {
        _permissionAudit.value = permissionController.auditPermissionMatrix(cfg.enabledModules)
        _radioStatus.value = permissionController.readRadioHardwareStatus()
        _localBattery.value = hardwareInventory.readBatteryThermal(
            cfg.tuning.coldBatteryAlertC,
            cfg.tuning.hotBatteryAlertC
        )
    }

    fun selectScenarioProfile(profile: ScenarioProfile) {
        viewModelScope.launch {
            val updated = configRepository.update { it.applyScenarioProfile(profile) }
            if (profile == ScenarioProfile.HAYALET && NoxaEngineService.serviceState.value.isRunning) {
                NoxaEngineService.stop(appContext)
            } else if (NoxaEngineService.serviceState.value.isRunning) {
                NoxaEngineService.startOrSync(appContext)
            }
            LiveDataFlowMonitor.logEvent("PROFİL", "Aktif profil: ${updated.activeProfile.displayName}")
            emitToast("${updated.activeProfile.displayName} profili uygulandı")
        }
    }

    fun toggleModule(moduleId: ModuleId, enabled: Boolean) {
        val descriptor = NoxaCatalog.findModule(moduleId) ?: return
        viewModelScope.launch {
            val updated = configRepository.update { it.toggleModule(moduleId, enabled) }

            if (enabled) {
                val missing = permissionController.missingPermissions(descriptor.requiredPermissions)
                if (missing.isNotEmpty()) {
                    _events.tryEmit(
                        UiOneShotEvent.RequestPermissions(
                            permissions = missing,
                            rationale = "${descriptor.code} modülü için gereken izinleri onaylayın."
                        )
                    )
                }
                LiveDataFlowMonitor.logEvent("MODÜL", "${descriptor.code} etkinleştirildi")
            } else {
                val revoked = permissionController.releaseUnusedPermissions(
                    candidatePermissions = descriptor.requiredPermissions,
                    stillEnabledModules = updated.enabledModules
                )
                val suffix = if (revoked.isNotEmpty()) " (${revoked.size} izin süreç sonunda iade)" else ""
                LiveDataFlowMonitor.logEvent("MODÜL", "${descriptor.code} kapatıldı$suffix")
            }

            if (NoxaEngineService.serviceState.value.isRunning) {
                NoxaEngineService.startOrSync(appContext)
            }
        }
    }

    fun setVisualMode(mode: VisualMode) = updateConfig { it.copy(visualMode = mode) }
    fun setCoordFormat(format: CoordFormat) = updateConfig { it.copy(coordFormat = format) }
    fun setAngleUnit(unit: AngleUnit) = updateConfig { it.copy(angleUnit = unit) }
    fun setUnitSystem(system: UnitSystem) = updateConfig { it.copy(unitSystem = system) }
    fun setUseUtcTime(useUtc: Boolean) = updateConfig { it.copy(useUtcTime = useUtc) }
    fun setFlagSecure(enabled: Boolean) = updateConfig { it.copy(flagSecureEnabled = enabled) }
    fun setExpertModeUnlocked(unlocked: Boolean) = updateConfig { it.copy(expertModeUnlocked = unlocked) }
    fun setEmergencySmsNumber(number: String) = updateConfig { it.copy(emergencySmsNumber = number.trim()) }
    fun setEmergencySmsTemplate(template: String) = updateConfig { it.copy(emergencySmsTemplate = template) }
    fun updateTuning(transform: (ThresholdTuning) -> ThresholdTuning) =
        updateConfig { it.copy(tuning = transform(it.tuning)) }

    fun resetConfigToDefaults() {
        viewModelScope.launch {
            configRepository.resetToDefaults()
            emitToast("Tüm ayarlar varsayılana sıfırlandı")
        }
    }

    private fun updateConfig(transform: (AppConfig) -> AppConfig) {
        viewModelScope.launch {
            configRepository.update(transform)
        }
    }

    fun setBackgroundEngineEnabled(enabled: Boolean) {
        viewModelScope.launch {
            if (enabled) {
                val cfg = _config.value
                if (cfg.isGhostMode()) {
                    emitToast("HAYALET profilinde arka plan motoru başlatılamaz")
                    return@launch
                }
                masterKillSwitchEngaged = false
                val missing = mutableListOf<String>()
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
                    !permissionController.isGranted(Manifest.permission.POST_NOTIFICATIONS)
                ) {
                    missing += Manifest.permission.POST_NOTIFICATIONS
                }
                if (missing.isNotEmpty()) {
                    _events.tryEmit(
                        UiOneShotEvent.RequestPermissions(
                            permissions = missing,
                            rationale = "Arka plan şeffaflık bildirimi için bildirim izni gerekir."
                        )
                    )
                }
                configRepository.update { it.copy(backgroundEngineEnabled = true) }
                NoxaEngineService.startOrSync(appContext)
                emitToast("NoxaEngineService başlatıldı")
            } else {
                configRepository.update { it.copy(backgroundEngineEnabled = false) }
                NoxaEngineService.stop(appContext)
                emitToast("Arka plan motoru durduruldu")
            }
        }
    }

    fun executeMasterKillSwitch() {
        masterKillSwitchEngaged = true
        stopMorseBeacon()
        acousticEngine.stopSiren()
        safetyWatchdog.stopAll()
        stopLocalEngines()
        _compassLockOverride.value = null
        NoxaEngineService.triggerKillSwitch(appContext)
        viewModelScope.launch {
            configRepository.update { it.copy(backgroundEngineEnabled = false) }
        }
        emitToast("MASTER KILL SWITCH: Tüm servis, sensör ve flaş durduruldu")
    }

    fun toggleShowTowerOnCompass() {
        _showTowerOnCompass.value = !_showTowerOnCompass.value
    }

    fun toggleSignalAlert() {
        _signalAlertEnabled.value = !_signalAlertEnabled.value
    }

    fun toggleShowBacktrackOnCompass() {
        _showBacktrackOnCompass.value = !_showBacktrackOnCompass.value
    }

    fun isAlignedWithSignalTarget(headingDeg: Float?): Boolean {
        return signalHunter.isAlignedWithTarget(headingDeg, signalGuidance.value.targetBearingDeg)
    }

    fun onSignalAlignmentChanged(aligned: Boolean) {
        if (!aligned || !_showTowerOnCompass.value || !_signalAlertEnabled.value) {
            wasSignalAligned = false
            return
        }
        if (!wasSignalAligned) {
            val now = System.currentTimeMillis()
            if (now - lastAlignVibeMs >= 3500L) {
                lastAlignVibeMs = now
                pulseShortVibrate()
            }
        }
        wasSignalAligned = true
    }

    fun activateBacktrackToStart() {
        val targetSet = backtrackEngine.setTargetToStart()
        emitToast(
            if (targetSet) "Başlangıç noktası pusulaya kilitlendi"
            else "Henüz GPS yürüyüş başlangıcı kaydedilmedi"
        )
    }

    fun setCustomCompassTarget(label: String, lat: Double, lon: Double) {
        if (lat !in -90.0..90.0 || lon !in -180.0..180.0) {
            emitToast("Geçersiz koordinat")
            return
        }
        backtrackEngine.setCustomTarget(label, lat, lon)
        _showBacktrackOnCompass.value = true
        emitToast("Hedef pusulaya kilitlendi: $label")
    }

    fun clearCompassTarget() {
        backtrackEngine.clearTarget()
        emitToast("Pusula hedefi temizlendi")
    }

    fun buildCurrentGpxXml(): String = backtrackEngine.buildGpxXml(uiState.value.allQuickPins)

    fun exportGpxToSaf() {
        viewModelScope.launch {
            val result = safPackManager.writeExportTextFile(
                treeUriString = _config.value.safRootTreeUri,
                fileName = "noxa_track_${System.currentTimeMillis() / 1000}.gpx",
                mimeType = "application/gpx+xml",
                content = buildCurrentGpxXml()
            )
            emitToast(
                if (result.isSuccess) "GPX SAF/exports içine kaydedildi"
                else (result.exceptionOrNull()?.message ?: "SAF bağlı değil")
            )
        }
    }

    fun startRescueSiren(mode: SirenMode) = acousticEngine.startSiren(mode)
    fun stopRescueSiren() = acousticEngine.stopSiren()
    fun markLightningFlash() = acousticEngine.markLightningFlash()
    fun markThunderHeard() = acousticEngine.markThunderHeard()

    fun armDeadMan(minutes: Int) {
        safetyWatchdog.armDeadMan(minutes)
        emitToast("Ölü Adam Anahtarı kuruldu ($minutes dk)")
    }

    fun checkInDeadMan(minutes: Int = 60) {
        safetyWatchdog.checkInAndResetDeadMan(minutes)
        emitToast("Durum onaylandı — sayaç yenilendi ($minutes dk)")
    }

    fun disarmDeadMan() {
        safetyWatchdog.disarmDeadMan()
        emitToast("Ölü Adam Anahtarı kapatıldı")
    }

    fun toggleImpactDetection(enabled: Boolean) {
        val enabledSuccessfully = safetyWatchdog.setImpactDetection(enabled)
        emitToast(
            when {
                enabled && enabledSuccessfully -> "Darbe algılama aktif"
                enabled -> "Bu cihazda ivmeölçer kullanılamıyor"
                else -> "Darbe algılama kapatıldı"
            }
        )
    }

    fun cancelEmergencyCountdown() {
        safetyWatchdog.cancelAlarmCountdown()
        emitToast("Acil geri sayım iptal edildi")
    }

    fun clearVolatileFieldCaches() {
        signalHunter.reset()
        backtrackEngine.clearTrack()
        backtrackEngine.clearTarget()
        LiveDataFlowMonitor.logEvent("OPTİMİZE", "Sinyal ve yürüyüş izi önbelleği temizlendi")
        emitToast("Sinyal ve yürüyüş önbelleği temizlendi")
    }

    private fun pulseShortVibrate() {
        runCatching {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                val manager = appContext.getSystemService(Context.VIBRATOR_MANAGER_SERVICE) as? VibratorManager
                manager?.defaultVibrator?.vibrate(
                    VibrationEffect.createOneShot(45L, VibrationEffect.DEFAULT_AMPLITUDE)
                )
            } else {
                @Suppress("DEPRECATION")
                val vibrator = appContext.getSystemService(Context.VIBRATOR_SERVICE) as? Vibrator
                vibrator?.vibrate(VibrationEffect.createOneShot(45L, VibrationEffect.DEFAULT_AMPLITUDE))
            }
        }.onFailure {
            LiveDataFlowMonitor.logEvent("HATA", "Pusula hizalama titreşimi başlatılamadı: ${it.message}")
        }
    }

    fun startSurvivalTest(durationSec: Int = 600) {
        NoxaEngineService.startSurvivalTest(appContext, durationSec)
        emitToast("Hayatta kalma testi başladı (${durationSec / 60} dk)")
    }

    fun cancelSurvivalTest() {
        NoxaEngineService.cancelSurvivalTest(appContext)
        emitToast("Hayatta kalma testi iptal edildi")
    }

    fun requestSingleGpsFix() {
        if (!permissionController.isGranted(Manifest.permission.ACCESS_FINE_LOCATION)) {
            _events.tryEmit(
                UiOneShotEvent.RequestPermissions(
                    permissions = listOf(Manifest.permission.ACCESS_FINE_LOCATION),
                    rationale = "Nokta konum okuması için hassas konum izni gerekir."
                )
            )
            return
        }
        val cfg = _config.value
        val allowMock = cfg.isTrainingMode() && cfg.allowMockLocationsInTraining
        val ok = localGnssEngine.requestSinglePointFix(allowMock)
        emitToast(if (ok) "Tek nokta GNSS okuması istendi" else "GPS sağlayıcısına erişilemedi")
    }

    fun pollCellNow() {
        if (!permissionController.isGranted(Manifest.permission.ACCESS_FINE_LOCATION) ||
            !permissionController.isGranted(Manifest.permission.READ_PHONE_STATE)
        ) {
            _events.tryEmit(
                UiOneShotEvent.RequestPermissions(
                    permissions = listOf(
                        Manifest.permission.ACCESS_FINE_LOCATION,
                        Manifest.permission.READ_PHONE_STATE
                    ),
                    rationale = "Çift SIM baz istasyonu telemetrisi için konum ve telefon durumu izni gerekir."
                )
            )
            return
        }
        if (NoxaEngineService.serviceState.value.isRunning) {
            NoxaEngineService.requestCellPoll(appContext)
        } else {
            localCellEngine.pollNow()
        }
        emitToast("Hücre telemetrisi yoklandı")
    }

    fun lockSimBaseline() {
        localCellEngine.lockCurrentSimBaseline()
        emitToast("Mevcut SIM abonelik imzası referans alındı")
    }

    fun clearSigintAnomalies() {
        localCellEngine.clearAnomalies()
        emitToast("SIGINT anomali geçmişi temizlendi")
    }

    fun toggleCompassLock() {
        val currentLock = _compassLockOverride.value
        if (currentLock != null) {
            _compassLockOverride.value = null
            LiveDataFlowMonitor.logEvent("NAV", "Pusula azimut kilidi kaldırıldı")
            emitToast("Pusula kilidi kaldırıldı")
        } else {
            val s = uiState.value.sensors
            val heading = s.trueHeadingDeg ?: s.magneticHeadingDeg
            if (heading == null) {
                emitToast("Kilitlemek için pusula okuması bekleniyor")
            } else {
                _compassLockOverride.value = heading
                LiveDataFlowMonitor.logEvent("NAV", "Pusula ${heading.toInt()}° değerinde kilitlendi")
                emitToast("Azimut ${heading.toInt()}° kilitlendi")
            }
        }
    }

    fun tareMagnetometer() {
        localSensorEngine.tareMagnetometer()
        emitToast("Manyetometre referansı sıfırlandı")
    }

    fun calibrateBarometer(knownAltitudeMeters: Float) {
        localSensorEngine.calibrateBarometerWithKnownAltitude(knownAltitudeMeters)
        emitToast("Barometre ${knownAltitudeMeters.toInt()} m irtifaya kalibre edildi")
    }

    fun resetStepCounter() {
        localSensorEngine.resetSessionSteps()
        emitToast("Adım sayacı sıfırlandı")
    }

    fun setStrideLength(meters: Float) {
        localSensorEngine.setStrideLengthMeters(meters)
    }

    fun dropQuickPin(label: String = "Hızlı Pin") {
        if (NoxaEngineService.serviceState.value.isRunning) {
            NoxaEngineService.triggerQuickPin(appContext, label)
            emitToast("Hızlı Pin servise iletildi")
            return
        }

        viewModelScope.launch {
            val state = uiState.value
            val gnss = state.gnss
            val bat = state.battery
            val cell = state.cell.servingCells.firstOrNull()
            val mgrs = if (gnss.latitude != null && gnss.longitude != null) {
                GeoCore.toMgrs(gnss.latitude, gnss.longitude, 4)
            } else {
                "NO-FIX"
            }
            val cellSummary = if (cell != null) {
                "SIM${cell.simSlotIndex + 1} ${cell.rat.label} ${cell.signalDbm ?: "--"}dBm"
            } else {
                "Hücre verisi yok"
            }

            val rec = QuickPinRecord(
                timestampMs = System.currentTimeMillis(),
                profile = state.config.activeProfile.shortCode,
                label = label,
                latitude = gnss.latitude,
                longitude = gnss.longitude,
                mgrs = mgrs,
                altitudeMeters = gnss.altitudeMeters,
                accuracyMeters = gnss.accuracyMeters,
                batteryPercent = bat.levelPercent,
                batteryTempC = bat.tempCelsius,
                cellSummary = cellSummary,
                persistedToSaf = false
            )

            val res = safPackManager.appendExportLine(
                treeUriString = state.config.safRootTreeUri,
                fileName = "quick_pins.jsonl",
                mimeType = "application/x-ndjson",
                line = "${rec.timestampMs}|${rec.profile}|${rec.label}|${rec.mgrs}|${rec.batteryPercent}%|${rec.cellSummary}"
            )
            val finalRec = rec.copy(persistedToSaf = res.isSuccess)
            _localPins.update { (listOf(finalRec) + it).take(50) }
            emitToast(
                if (finalRec.persistedToSaf) "Pin SAF'a kaydedildi ($mgrs)"
                else "Pin belleğe alındı ($mgrs)"
            )
        }
    }

    fun handleVolumeKeyAction(isVolumeUp: Boolean): Boolean {
        val action = if (isVolumeUp) {
            _config.value.tuning.volumeUpAction
        } else {
            _config.value.tuning.volumeDownAction
        }
        return when (action) {
            VolumeKeyAction.NONE -> false
            VolumeKeyAction.DROP_QUICK_PIN -> {
                dropQuickPin("Donanım Tuşu Pini")
                true
            }
            VolumeKeyAction.TOGGLE_COMPASS_LOCK -> {
                toggleCompassLock()
                true
            }
            VolumeKeyAction.TOGGLE_TORCH_SOS -> {
                if (_morseBeacon.value.active) stopMorseBeacon() else startMorseBeacon("SOS", loop = true)
                true
            }
            VolumeKeyAction.DIM_SCREEN_MIN -> {
                val next = !_dimScreenOverride.value
                _dimScreenOverride.value = next
                emitToast(if (next) "Ekran minimum parlaklığa alındı" else "Parlaklık profile döndü")
                true
            }
        }
    }

    fun startMorseBeacon(rawText: String, loop: Boolean = false, useTorch: Boolean = true) {
        val clean = rawText.trim().uppercase(Locale.US).ifBlank { "SOS" }
        stopMorseBeacon()

        val dotMs = _config.value.tuning.morseDotDurationMs.coerceIn(100, 1000).toLong()
        val torchCameraId = if (useTorch) findFlashCameraId() else null

        _morseBeacon.value = MorseBeaconState(
            active = true,
            isSosLoop = loop,
            currentText = clean,
            torchLit = false,
            screenLit = false,
            lastError = if (useTorch && torchCameraId == null) "Flaş bulunamadı — ekran Mors modunda" else null
        )
        LiveDataFlowMonitor.logEvent("COMINT", "Mors yayını başladı: $clean (${dotMs}ms birim)")

        morseJob = viewModelScope.launch(Dispatchers.Default) {
            try {
                do {
                    val words = clean.split(Regex("\\s+"))
                    for ((wIdx, word) in words.withIndex()) {
                        for ((cIdx, ch) in word.withIndex()) {
                            val pattern = MORSE_TABLE[ch] ?: continue
                            for ((sIdx, symbol) in pattern.withIndex()) {
                                if (!isActive) return@launch
                                val onMs = if (symbol == '-') dotMs * 3L else dotMs
                                setBeaconLight(torchCameraId, on = true)
                                delay(onMs)
                                setBeaconLight(torchCameraId, on = false)
                                if (sIdx < pattern.lastIndex) delay(dotMs)
                            }
                            if (cIdx < word.lastIndex) delay(dotMs * 3L)
                        }
                        if (wIdx < words.lastIndex) delay(dotMs * 7L)
                    }
                    if (loop) delay(dotMs * 7L)
                } while (loop && isActive)
            } finally {
                setBeaconLight(torchCameraId, on = false)
                _morseBeacon.update {
                    it.copy(active = false, torchLit = false, screenLit = false)
                }
            }
        }
    }

    fun stopMorseBeacon() {
        morseJob?.cancel()
        morseJob = null
        val camId = findFlashCameraId()
        if (camId != null) {
            runCatching {
                val cm = appContext.getSystemService(Context.CAMERA_SERVICE) as? CameraManager
                cm?.setTorchMode(camId, false)
            }
        }
        _morseBeacon.update { it.copy(active = false, torchLit = false, screenLit = false) }
    }

    private fun setBeaconLight(torchCameraId: String?, on: Boolean) {
        var torchOk = false
        if (torchCameraId != null) {
            torchOk = runCatching {
                val cm = appContext.getSystemService(Context.CAMERA_SERVICE) as? CameraManager
                cm?.setTorchMode(torchCameraId, on)
                true
            }.getOrDefault(false)
        }
        _morseBeacon.update {
            it.copy(
                torchLit = on && torchOk,
                screenLit = on
            )
        }
    }

    private fun findFlashCameraId(): String? {
        val cm = appContext.getSystemService(Context.CAMERA_SERVICE) as? CameraManager ?: return null
        return runCatching {
            cm.cameraIdList.firstOrNull { id ->
                val chars = cm.getCameraCharacteristics(id)
                val hasFlash = chars.get(CameraCharacteristics.FLASH_INFO_AVAILABLE) == true
                val facing = chars.get(CameraCharacteristics.LENS_FACING)
                hasFlash && facing == CameraCharacteristics.LENS_FACING_BACK
            } ?: cm.cameraIdList.firstOrNull { id ->
                cm.getCameraCharacteristics(id).get(CameraCharacteristics.FLASH_INFO_AVAILABLE) == true
            }
        }.getOrNull()
    }

    fun buildFormattedEmergencySms(): String {
        val state = uiState.value
        val gnss = state.gnss
        val bat = state.battery
        val mgrs = if (gnss.latitude != null && gnss.longitude != null) {
            GeoCore.toMgrs(gnss.latitude, gnss.longitude, 4)
        } else {
            "NO-FIX"
        }
        val alt = gnss.altitudeMeters?.toInt()?.toString() ?: "--"
        val temp = String.format(Locale.US, "%.1f", bat.tempCelsius)
        return state.config.emergencySmsTemplate
            .replace("{PROFILE}", state.config.activeProfile.shortCode)
            .replace("{MGRS}", mgrs)
            .replace("{ALT}", alt)
            .replace("{BAT}", bat.levelPercent.toString())
            .replace("{TEMP}", temp)
    }

    @SuppressLint("MissingPermission")
    fun enqueueOrSendEmergencySms(destinationOverride: String? = null, customBody: String? = null) {
        val target = (destinationOverride ?: _config.value.emergencySmsNumber).trim()
        val body = (customBody ?: buildFormattedEmergencySms()).trim()
        if (target.isBlank()) {
            emitToast("Hedef SMS numarası tanımlı değil")
            return
        }

        val now = System.currentTimeMillis()
        val entry = QueuedSmsMessage(
            id = now,
            createdAtMs = now,
            destination = target,
            body = body
        )

        if (!permissionController.isGranted(Manifest.permission.SEND_SMS)) {
            _smsQueue.update { (listOf(entry.copy(statusText = "İzin bekleniyor (kuyrukta)")) + it).take(30) }
            _events.tryEmit(
                UiOneShotEvent.RequestPermissions(
                    permissions = listOf(Manifest.permission.SEND_SMS),
                    rationale = "Acil MGRS durum mesajı göndermek için SMS izni gereklidir."
                )
            )
            return
        }

        if (_config.value.isTrainingMode()) {
            _smsQueue.update { (listOf(entry.copy(statusText = "EĞİTİM: gerçek SMS engellendi")) + it).take(30) }
            LiveDataFlowMonitor.logEvent("COMINT", "EĞİTİM modu: SMS simüle edildi -> $target")
            emitToast("EĞİTİM modu: gerçek SMS gönderilmedi")
            return
        }

        val sentOk = sendSmsInternal(target, body)
        val updated = if (sentOk) {
            LiveDataFlowMonitor.recordPermissionUse("SEND_SMS")
            LiveDataFlowMonitor.logEvent("COMINT", "Acil MGRS SMS iletildi -> $target")
            entry.copy(sent = true, statusText = "Gönderildi")
        } else {
            LiveDataFlowMonitor.logEvent("COMINT", "SMS gönderilemedi, kuyruğa alındı -> $target")
            entry.copy(sent = false, statusText = "Kuyrukta (şebeke/hata)")
        }

        _smsQueue.update { (listOf(updated) + it).take(30) }
        emitToast(if (sentOk) "SMS gönderildi: $target" else "SMS kuyruğa alındı")
    }

    fun flushSmsQueue() {
        if (!permissionController.isGranted(Manifest.permission.SEND_SMS)) {
            emitToast("SMS izni olmadan kuyruk gönderilemez")
            return
        }
        val pending = _smsQueue.value.filterNot { it.sent }
        if (pending.isEmpty()) {
            emitToast("Bekleyen SMS yok")
            return
        }
        var sentCount = 0
        val updatedList = _smsQueue.value.map { item ->
            if (item.sent) {
                item
            } else if (sendSmsInternal(item.destination, item.body)) {
                sentCount++
                item.copy(sent = true, statusText = "Kuyruktan gönderildi")
            } else {
                item
            }
        }
        _smsQueue.value = updatedList
        emitToast("$sentCount / ${pending.size} bekleyen SMS iletildi")
    }

    private fun sendSmsInternal(destination: String, body: String): Boolean {
        return runCatching {
            val smsManager: SmsManager = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                appContext.getSystemService(SmsManager::class.java)
            } else {
                @Suppress("DEPRECATION")
                SmsManager.getDefault()
            }
            val parts = smsManager.divideMessage(body)
            if (parts.size > 1) {
                smsManager.sendMultipartTextMessage(destination, null, parts, null, null)
            } else {
                smsManager.sendTextMessage(destination, null, body, null, null)
            }
            true
        }.getOrDefault(false)
    }

    fun onSafRootSelected(uri: Uri) {
        viewModelScope.launch {
            val persisted = safPackManager.persistTreePermission(uri)
            if (!persisted) {
                emitToast("SAF klasör izni kalıcı olarak alınamadı")
                return@launch
            }
            val uriStr = uri.toString()
            configRepository.update { it.copy(safRootTreeUri = uriStr) }
            safPackManager.ensureStandardSubfolders(uriStr)
            rescanSafPacks(uriStr)
            emitToast("SAF veri klasörü bağlandı")
        }
    }

    fun rescanSafPacks(treeUriOverride: String? = null) {
        val targetUri = treeUriOverride ?: _config.value.safRootTreeUri
        viewModelScope.launch {
            _safSummary.value = safPackManager.scanRoot(targetUri)
        }
    }

    fun verifyPack(pack: LoadedSafPack) {
        val rootUri = _config.value.safRootTreeUri
        viewModelScope.launch {
            _verifyingPackId.value = pack.manifest.id
            val report = safPackManager.verifyPackHashes(rootUri, pack)
            _packVerifications.update { it + (pack.manifest.id to report) }
            _verifyingPackId.value = null
            LiveDataFlowMonitor.logEvent("SAF", "${pack.manifest.name}: ${report.status.label}")
            emitToast("${pack.manifest.name}: ${report.status.label}")
        }
    }

    fun exportConfigToSafAndPreview() {
        viewModelScope.launch {
            val cfg = _config.value
            val jsonText = configRepository.exportToJson(cfg)
            _exportedConfigJson.value = jsonText
            if (!cfg.safRootTreeUri.isNullOrBlank()) {
                val res = safPackManager.writeExportTextFile(
                    treeUriString = cfg.safRootTreeUri,
                    fileName = "noxa_config_backup.json",
                    mimeType = "application/json",
                    content = jsonText
                )
                emitToast(
                    if (res.isSuccess) "Yapılandırma SAF/exports içine aktarıldı"
                    else "Önizleme hazır (${res.exceptionOrNull()?.message ?: "SAF yazılamadı"})"
                )
            } else {
                emitToast("JSON dışa aktarım önizlemesi hazır")
            }
        }
    }

    fun importConfigJson(rawJson: String) {
        viewModelScope.launch {
            val res = configRepository.importFromJson(rawJson)
            if (res.isSuccess) {
                emitToast("Yapılandırma başarıyla içe aktarıldı")
            } else {
                emitToast("Geçersiz JSON: ${res.exceptionOrNull()?.message ?: "format hatası"}")
            }
        }
    }

    fun clearSafExports() {
        viewModelScope.launch {
            val res = safPackManager.clearExportDirectory(_config.value.safRootTreeUri)
            if (res.isSuccess) {
                rescanSafPacks()
                emitToast("exports klasöründen ${res.getOrDefault(0)} dosya silindi")
            } else {
                emitToast(res.exceptionOrNull()?.message ?: "Temizleme başarısız")
            }
        }
    }

    fun resetAuditCounters() {
        LiveDataFlowMonitor.resetCounters()
        emitToast("Denetim sayaçları sıfırlandı")
    }

    fun requestPermissionsExplicit(permissions: List<String>, rationale: String) {
        val missing = permissionController.missingPermissions(permissions)
        if (missing.isEmpty()) {
            emitToast("İstenen tüm izinler zaten aktif")
            return
        }
        _events.tryEmit(UiOneShotEvent.RequestPermissions(missing, rationale))
    }

    private fun syncEnginesWithState(cfg: AppConfig) {
        if (masterKillSwitchEngaged) {
            stopLocalEngines()
            return
        }
        if (NoxaEngineService.serviceState.value.isRunning) {
            stopLocalEngines()
            return
        }
        if (!uiInForeground || cfg.isGhostMode()) {
            stopLocalEngines()
            return
        }

        val allowMock = cfg.isTrainingMode() && cfg.allowMockLocationsInTraining
        val wantsGnss = cfg.isModuleEnabled(ModuleId.GEOINT) || cfg.isModuleEnabled(ModuleId.NAV)
        val wantsCn0 = cfg.isModuleEnabled(ModuleId.SIGINT)

        if (wantsGnss && permissionController.isGranted(Manifest.permission.ACCESS_FINE_LOCATION)) {
            if (localGnssEngine.state.value.isRunning) {
                localGnssEngine.updateConfig(
                    intervalSec = cfg.tuning.gpsIntervalSec,
                    minDistanceMeters = cfg.tuning.gpsMinDistanceMeters,
                    hdopLimit = cfg.tuning.hdopWarningLimit,
                    enableCn0Watch = wantsCn0,
                    allowMockLocations = allowMock,
                    isForeground = uiInForeground
                )
            } else {
                localGnssEngine.start(
                    intervalSec = cfg.tuning.gpsIntervalSec,
                    minDistanceMeters = cfg.tuning.gpsMinDistanceMeters,
                    hdopLimit = cfg.tuning.hdopWarningLimit,
                    enableCn0Watch = wantsCn0,
                    allowMockLocations = allowMock,
                    isForeground = uiInForeground
                )
            }
        } else {
            localGnssEngine.stop()
        }

        val wantsSensors = cfg.isModuleEnabled(ModuleId.NAV) ||
            cfg.isModuleEnabled(ModuleId.METEO) ||
            cfg.isModuleEnabled(ModuleId.PHYSICAL_SENSORS)

        if (wantsSensors && cfg.activeProfile != ScenarioProfile.SON_20) {
            if (!localSensorEngine.state.value.isRunning) {
                localSensorEngine.start(
                    enableCompass = cfg.isModuleEnabled(ModuleId.NAV),
                    enableBarometer = cfg.isModuleEnabled(ModuleId.METEO),
                    enableStepCounter = cfg.isModuleEnabled(ModuleId.NAV),
                    enableMagnetometerRaw = cfg.isModuleEnabled(ModuleId.PHYSICAL_SENSORS)
                )
            }
        } else {
            localSensorEngine.stop()
        }

        val wantsCell = cfg.isModuleEnabled(ModuleId.SIGINT) && cfg.activeProfile != ScenarioProfile.SON_20
        val hasCellPerms = permissionController.isGranted(Manifest.permission.ACCESS_FINE_LOCATION) &&
            permissionController.isGranted(Manifest.permission.READ_PHONE_STATE)
        if (wantsCell && hasCellPerms) {
            if (localCellEngine.state.value.isRunning) {
                localCellEngine.updateConfig(
                    intervalSec = cfg.tuning.cellLogIntervalSec,
                    weakSignalDbm = cfg.tuning.weakSignalDbm,
                    anomalySensitivity = cfg.tuning.imsiAnomalySensitivity
                )
            } else {
                localCellEngine.start(
                    intervalSec = cfg.tuning.cellLogIntervalSec,
                    weakSignalDbm = cfg.tuning.weakSignalDbm,
                    anomalySensitivity = cfg.tuning.imsiAnomalySensitivity
                )
            }
        } else {
            localCellEngine.stop()
        }
    }

    private fun stopLocalEngines() {
        localGnssEngine.stop()
        localSensorEngine.stop()
        localCellEngine.stop()
    }

    private fun emitToast(msg: String) {
        _events.tryEmit(UiOneShotEvent.Toast(msg))
    }

    private data class TelemetryBundle(
        val service: EngineServiceSnapshot,
        val gnss: GnssSnapshot,
        val sensors: SensorTelemetrySnapshot,
        val cell: TelemetryCellSnapshot
    )

    private data class AuditBundle(
        val hardware: HardwareReport?,
        val battery: ThermalBatteryState,
        val radio: RadioHardwareStatus?,
        val permissions: List<PermissionAuditRow>,
        val liveFlow: LiveFlowSnapshot
    )

    private data class ToolsBundle(
        val safSummary: SafScanSummary,
        val verifications: Map<String, PackVerificationReport>,
        val verifyingPackId: String?,
        val morse: MorseBeaconState,
        val smsQueue: List<QueuedSmsMessage>
    )

    private data class MiscBundle(
        val compassLockDeg: Float?,
        val dimScreen: Boolean,
        val localPins: List<QuickPinRecord>,
        val exportedJson: String?,
        val preFlightReport: PreFlightReport?
    )

    companion object {
        private val MORSE_TABLE: Map<Char, String> = mapOf(
            'A' to ".-", 'B' to "-...", 'C' to "-.-.", 'D' to "-..", 'E' to ".",
            'F' to "..-.", 'G' to "--.", 'H' to "....", 'I' to "..", 'J' to ".---",
            'K' to "-.-", 'L' to ".-..", 'M' to "--", 'N' to "-.", 'O' to "---",
            'P' to ".--.", 'Q' to "--.-", 'R' to ".-.", 'S' to "...", 'T' to "-",
            'U' to "..-", 'V' to "...-", 'W' to ".--", 'X' to "-..-", 'Y' to "-.--",
            'Z' to "--..",
            '0' to "-----", '1' to ".----", '2' to "..---", '3' to "...--", '4' to "....-",
            '5' to ".....", '6' to "-....", '7' to "--...", '8' to "---..", '9' to "----."
        )
    }
}
