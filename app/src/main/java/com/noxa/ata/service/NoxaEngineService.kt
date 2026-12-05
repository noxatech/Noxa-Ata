package com.noxa.ata.service

import android.Manifest
import android.annotation.SuppressLint
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.PowerManager
import androidx.core.app.NotificationCompat
import androidx.core.app.ServiceCompat
import androidx.core.content.ContextCompat
import androidx.lifecycle.LifecycleService
import androidx.lifecycle.lifecycleScope
import com.noxa.ata.MainActivity
import com.noxa.ata.R
import com.noxa.ata.core.audit.HardwareInventory
import com.noxa.ata.core.audit.LiveDataFlowMonitor
import com.noxa.ata.core.audit.ThermalBatteryState
import com.noxa.ata.core.audit.ThermalFlag
import com.noxa.ata.core.config.AppConfig
import com.noxa.ata.core.config.ConfigRepository
import com.noxa.ata.core.math.GeoCore
import com.noxa.ata.core.model.ModuleId
import com.noxa.ata.core.model.ScenarioProfile
import com.noxa.ata.core.packs.SafPackManager
import com.noxa.ata.engine.CompassSensorEngine
import com.noxa.ata.engine.GnssEngine
import com.noxa.ata.engine.GnssSnapshot
import com.noxa.ata.engine.SensorTelemetrySnapshot
import com.noxa.ata.engine.TelemetryCellEngine
import com.noxa.ata.engine.TelemetryCellSnapshot
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import java.util.Locale

@Serializable
data class QuickPinRecord(
    val timestampMs: Long,
    val profile: String,
    val label: String,
    val latitude: Double?,
    val longitude: Double?,
    val mgrs: String,
    val altitudeMeters: Double?,
    val accuracyMeters: Float?,
    val batteryPercent: Int,
    val batteryTempC: Float,
    val cellSummary: String,
    val persistedToSaf: Boolean
)

@Serializable
data class FieldTrackRecord(
    val timestampMs: Long,
    val profile: String,
    val lat: Double,
    val lon: Double,
    val altM: Double?,
    val accM: Float?,
    val hdop: Float?,
    val satsUsed: Int,
    val batPct: Int,
    val batTempC: Float,
    val servingRat: String?,
    val servingDbm: Int?,
    val servingCellId: Long?
)

data class SurvivalTestState(
    val running: Boolean = false,
    val startedAtMs: Long = 0L,
    val targetDurationSec: Int = 600,
    val elapsedSec: Int = 0,
    val heartbeatCount: Int = 0,
    val maxGapSec: Int = 0,
    val completed: Boolean = false,
    val passed: Boolean = false,
    val summary: String = "Henüz çalıştırılmadı"
)

data class EngineServiceSnapshot(
    val isRunning: Boolean = false,
    val startedAtMs: Long = 0L,
    val activeProfile: ScenarioProfile = ScenarioProfile.DAG_KIS,
    val battery: ThermalBatteryState = ThermalBatteryState(),
    val trackPointsLogged: Long = 0L,
    val quickPins: List<QuickPinRecord> = emptyList(),
    val lastAlertMessage: String? = null,
    val survivalTest: SurvivalTestState = SurvivalTestState()
)

class NoxaEngineService : LifecycleService() {

    private lateinit var configRepository: ConfigRepository
    private lateinit var hardwareInventory: HardwareInventory
    private lateinit var safPackManager: SafPackManager
    private lateinit var notificationManager: NotificationManager

    private lateinit var gnssEngine: GnssEngine
    private lateinit var sensorEngine: CompassSensorEngine
    private lateinit var cellEngine: TelemetryCellEngine

    private var configObserverJob: Job? = null
    private var monitorLoopJob: Job? = null
    private var telemetryBridgeJob: Job? = null
    private var survivalTestJob: Job? = null

    private var currentConfig: AppConfig = AppConfig()
    private var uiInForeground: Boolean = true
    private var lastLoggedFixTimestampMs: Long = 0L
    private var lastThermalAlertMs: Long = 0L
    private var lastJammingAlertMs: Long = 0L
    private var lastSimSwapAlertText: String? = null
    private var lowBatteryAlertSent: Boolean = false
    private var wakeLock: PowerManager.WakeLock? = null

    private val json = Json { encodeDefaults = true }

    override fun onCreate() {
        super.onCreate()
        configRepository = ConfigRepository(this)
        hardwareInventory = HardwareInventory(this)
        safPackManager = SafPackManager(this)
        notificationManager = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager

        gnssEngine = GnssEngine(this)
        sensorEngine = CompassSensorEngine(this)
        cellEngine = TelemetryCellEngine(this)

        createNotificationChannels()
        LiveDataFlowMonitor.registerService(SERVICE_AUDIT_NAME)

        val now = System.currentTimeMillis()
        _serviceState.update {
            it.copy(
                isRunning = true,
                startedAtMs = now
            )
        }

        startTelemetryBridges()
        startConfigObserver()
        startMonitorLoop()
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        super.onStartCommand(intent, flags, startId)

        // Android 8+ 5 saniye kuralı: her girişte ön plan bildirimini güvenceye al
        promoteToForeground(buildEngineNotification())

        when (intent?.action) {
            ACTION_KILL_SWITCH -> {
                executeMasterKillSwitch()
                return START_NOT_STICKY
            }

            ACTION_STOP_SERVICE -> {
                LiveDataFlowMonitor.logEvent("SERVİS", "NoxaEngineService kullanıcı komutuyla durduruluyor")
                shutdownAllEngines()
                stopSelf()
                return START_NOT_STICKY
            }

            ACTION_QUICK_PIN -> {
                val customLabel = intent.getStringExtra(EXTRA_PIN_LABEL).orEmpty()
                lifecycleScope.launch {
                    saveQuickPin(customLabel.ifBlank { "Hızlı Pin" })
                }
            }

            ACTION_SET_FOREGROUND_STATE -> {
                uiInForeground = intent.getBooleanExtra(EXTRA_UI_FOREGROUND, true)
                gnssEngine.setForeground(uiInForeground)
            }

            ACTION_RUN_SURVIVAL_TEST -> {
                val durationSec = intent.getIntExtra(EXTRA_SURVIVAL_DURATION_SEC, 600).coerceIn(60, 1800)
                startSurvivalTest(durationSec)
            }

            ACTION_CANCEL_SURVIVAL_TEST -> {
                cancelSurvivalTest()
            }

            ACTION_POLL_CELL_NOW -> {
                cellEngine.pollNow()
            }

            ACTION_START_OR_SYNC, null -> {
                lifecycleScope.launch {
                    val cfg = configRepository.getCurrent()
                    applyConfigToEngines(cfg)
                }
            }
        }

        return START_STICKY
    }

    override fun onDestroy() {
        configObserverJob?.cancel()
        monitorLoopJob?.cancel()
        telemetryBridgeJob?.cancel()
        survivalTestJob?.cancel()
        shutdownAllEngines()
        releaseWakeLock()
        LiveDataFlowMonitor.unregisterService(SERVICE_AUDIT_NAME)
        _serviceState.update { it.copy(isRunning = false) }
        super.onDestroy()
    }

    private fun startConfigObserver() {
        configObserverJob?.cancel()
        configObserverJob = lifecycleScope.launch {
            configRepository.configFlow.collectLatest { cfg ->
                applyConfigToEngines(cfg)
            }
        }
    }

    private fun startTelemetryBridges() {
        telemetryBridgeJob?.cancel()
        telemetryBridgeJob = lifecycleScope.launch {
            launch {
                gnssEngine.state.collect { snap ->
                    _gnssState.value = snap
                    if (snap.hasFix && snap.latitude != null && snap.longitude != null) {
                        sensorEngine.updateLocationForWmm(
                            lat = snap.latitude,
                            lon = snap.longitude,
                            altMeters = snap.altitudeMeters ?: 0.0
                        )
                        maybeAppendTrackPoint(snap)
                    }
                    if (snap.jammingSuspected && !snap.jammingReason.isNullOrBlank()) {
                        maybeNotifyJamming(snap.jammingReason)
                    }
                }
            }
            launch {
                sensorEngine.state.collect { snap ->
                    _sensorState.value = snap
                }
            }
            launch {
                cellEngine.state.collect { snap ->
                    _cellState.value = snap
                    val simAlert = snap.simSwapAlert
                    if (!simAlert.isNullOrBlank() && simAlert != lastSimSwapAlertText) {
                        lastSimSwapAlertText = simAlert
                        postCriticalAlert(
                            notifId = NOTIF_ID_SIM_ALERT,
                            title = "OPSEC: SIM Abonelik Değişimi",
                            body = simAlert
                        )
                    }
                }
            }
        }
    }

    private fun startMonitorLoop() {
        monitorLoopJob?.cancel()
        monitorLoopJob = lifecycleScope.launch {
            while (isActive) {
                val cfg = currentConfig
                val bat = hardwareInventory.readBatteryThermal(
                    coldLimitC = cfg.tuning.coldBatteryAlertC,
                    hotLimitC = cfg.tuning.hotBatteryAlertC
                )

                _serviceState.update {
                    it.copy(
                        activeProfile = cfg.activeProfile,
                        battery = bat
                    )
                }

                evaluateBatteryAlerts(bat, cfg)
                refreshEngineNotification()

                val sleepSec = cfg.tuning.auditRefreshIntervalSec.coerceIn(5, 120)
                delay(sleepSec * 1000L)
            }
        }
    }

    private fun applyConfigToEngines(cfg: AppConfig) {
        currentConfig = cfg
        LiveDataFlowMonitor.setTrainingMode(cfg.isTrainingMode())

        if (cfg.isGhostMode()) {
            // HAYALET modu: aktif arka plan tarama ve radyo yoklamaları durur
            gnssEngine.stop()
            cellEngine.stop()
            sensorEngine.stop()
            LiveDataFlowMonitor.logEvent("OPSEC", "HAYALET profili: motor içi aktif taramalar durduruldu")
            refreshEngineNotification()
            return
        }

        val allowMock = cfg.isTrainingMode() && cfg.allowMockLocationsInTraining
        val wantsGnss = cfg.isModuleEnabled(ModuleId.GEOINT) || cfg.isModuleEnabled(ModuleId.NAV)
        val wantsCn0 = cfg.isModuleEnabled(ModuleId.SIGINT)

        if (wantsGnss && hasFineLocationPermission()) {
            if (gnssEngine.state.value.isRunning) {
                gnssEngine.updateConfig(
                    intervalSec = cfg.tuning.gpsIntervalSec,
                    minDistanceMeters = cfg.tuning.gpsMinDistanceMeters,
                    hdopLimit = cfg.tuning.hdopWarningLimit,
                    enableCn0Watch = wantsCn0,
                    allowMockLocations = allowMock,
                    isForeground = uiInForeground
                )
            } else {
                gnssEngine.start(
                    intervalSec = cfg.tuning.gpsIntervalSec,
                    minDistanceMeters = cfg.tuning.gpsMinDistanceMeters,
                    hdopLimit = cfg.tuning.hdopWarningLimit,
                    enableCn0Watch = wantsCn0,
                    allowMockLocations = allowMock,
                    isForeground = uiInForeground
                )
            }
        } else {
            gnssEngine.stop()
        }

        val wantsSensors = cfg.isModuleEnabled(ModuleId.NAV) ||
            cfg.isModuleEnabled(ModuleId.METEO) ||
            cfg.isModuleEnabled(ModuleId.PHYSICAL_SENSORS)

        if (wantsSensors && cfg.activeProfile != ScenarioProfile.SON_20) {
            if (!sensorEngine.state.value.isRunning) {
                sensorEngine.start(
                    enableCompass = cfg.isModuleEnabled(ModuleId.NAV),
                    enableBarometer = cfg.isModuleEnabled(ModuleId.METEO),
                    enableStepCounter = cfg.isModuleEnabled(ModuleId.NAV),
                    enableMagnetometerRaw = cfg.isModuleEnabled(ModuleId.PHYSICAL_SENSORS)
                )
            }
        } else {
            sensorEngine.stop()
        }

        val wantsCell = cfg.isModuleEnabled(ModuleId.SIGINT) && cfg.activeProfile != ScenarioProfile.SON_20
        if (wantsCell && hasFineLocationPermission() && hasPhoneStatePermission()) {
            if (cellEngine.state.value.isRunning) {
                cellEngine.updateConfig(
                    intervalSec = cfg.tuning.cellLogIntervalSec,
                    weakSignalDbm = cfg.tuning.weakSignalDbm,
                    anomalySensitivity = cfg.tuning.imsiAnomalySensitivity
                )
            } else {
                cellEngine.start(
                    intervalSec = cfg.tuning.cellLogIntervalSec,
                    weakSignalDbm = cfg.tuning.weakSignalDbm,
                    anomalySensitivity = cfg.tuning.imsiAnomalySensitivity
                )
            }
        } else {
            cellEngine.stop()
        }

        promoteToForeground(buildEngineNotification())
    }

    private suspend fun saveQuickPin(label: String) {
        val now = System.currentTimeMillis()
        val gnss = gnssEngine.state.value
        val bat = hardwareInventory.readBatteryThermal(
            currentConfig.tuning.coldBatteryAlertC,
            currentConfig.tuning.hotBatteryAlertC
        )
        val cell = cellEngine.state.value.servingCells.firstOrNull()

        val mgrs = if (gnss.latitude != null && gnss.longitude != null) {
            GeoCore.toMgrs(gnss.latitude, gnss.longitude, precisionDigits = 4)
        } else {
            "NO-FIX"
        }

        val cellSummary = if (cell != null) {
            "SIM${cell.simSlotIndex + 1} ${cell.rat.label} ${cell.signalDbm ?: "--"}dBm CID:${cell.cellId ?: "--"}"
        } else {
            "Hücre verisi yok"
        }

        val draft = QuickPinRecord(
            timestampMs = now,
            profile = currentConfig.activeProfile.shortCode,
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

        val encoded = json.encodeToString(QuickPinRecord.serializer(), draft.copy(persistedToSaf = true))
        val writeResult = safPackManager.appendExportLine(
            treeUriString = currentConfig.safRootTreeUri,
            fileName = QUICK_PIN_EXPORT_FILE,
            mimeType = "application/x-ndjson",
            line = encoded
        )

        val savedRecord = draft.copy(persistedToSaf = writeResult.isSuccess)
        _serviceState.update { prev ->
            prev.copy(
                quickPins = (listOf(savedRecord) + prev.quickPins).take(MAX_IN_MEMORY_PINS)
            )
        }

        LiveDataFlowMonitor.logEvent(
            "GEOINT",
            if (savedRecord.persistedToSaf) {
                "Hızlı Pin SAF'a kaydedildi ($mgrs)"
            } else {
                "Hızlı Pin belleğe alındı ($mgrs) — SAF/Eğitim kısıtı"
            }
        )
        refreshEngineNotification()
    }

    private fun maybeAppendTrackPoint(gnss: GnssSnapshot) {
        if (currentConfig.isTrainingMode()) return
        if (currentConfig.safRootTreeUri.isNullOrBlank()) return
        val lat = gnss.latitude ?: return
        val lon = gnss.longitude ?: return
        if (gnss.fixTimestampMs <= lastLoggedFixTimestampMs) return
        lastLoggedFixTimestampMs = gnss.fixTimestampMs

        val bat = _serviceState.value.battery
        val serving = cellEngine.state.value.servingCells.firstOrNull()
        val rec = FieldTrackRecord(
            timestampMs = gnss.fixTimestampMs,
            profile = currentConfig.activeProfile.shortCode,
            lat = lat,
            lon = lon,
            altM = gnss.altitudeMeters,
            accM = gnss.accuracyMeters,
            hdop = gnss.hdop,
            satsUsed = gnss.satellitesUsed,
            batPct = bat.levelPercent,
            batTempC = bat.tempCelsius,
            servingRat = serving?.rat?.label,
            servingDbm = serving?.signalDbm,
            servingCellId = serving?.cellId
        )

        lifecycleScope.launch {
            val line = json.encodeToString(FieldTrackRecord.serializer(), rec)
            val res = safPackManager.appendExportLine(
                treeUriString = currentConfig.safRootTreeUri,
                fileName = FIELD_TRACK_EXPORT_FILE,
                mimeType = "application/x-ndjson",
                line = line
            )
            if (res.isSuccess) {
                _serviceState.update { it.copy(trackPointsLogged = it.trackPointsLogged + 1L) }
            }
        }
    }

    private fun startSurvivalTest(durationSec: Int) {
        survivalTestJob?.cancel()
        acquireTimedWakeLock((durationSec + 30) * 1000L)

        val startMs = System.currentTimeMillis()
        LiveDataFlowMonitor.logEvent(
            "POWER",
            "ColorOS Hayatta Kalma Testi başlatıldı (${durationSec / 60} dk)"
        )

        _serviceState.update {
            it.copy(
                survivalTest = SurvivalTestState(
                    running = true,
                    startedAtMs = startMs,
                    targetDurationSec = durationSec,
                    elapsedSec = 0,
                    heartbeatCount = 0,
                    maxGapSec = 0,
                    completed = false,
                    passed = false,
                    summary = "Test sürüyor — ekranı kilitleyip bekleyin"
                )
            )
        }

        survivalTestJob = lifecycleScope.launch {
            var lastBeatMs = startMs
            var beats = 0
            var maxGapSec = 0

            while (isActive) {
                delay(SURVIVAL_TICK_MS)
                val now = System.currentTimeMillis()
                val gapSec = ((now - lastBeatMs) / 1000L).toInt().coerceAtLeast(0)
                if (gapSec > maxGapSec) maxGapSec = gapSec
                lastBeatMs = now
                beats++

                val elapsedSec = ((now - startMs) / 1000L).toInt()
                val done = elapsedSec >= durationSec

                if (done) {
                    val passed = maxGapSec <= 75
                    val summary = if (passed) {
                        "BAŞARILI: ${elapsedSec / 60} dk kesintisiz (maks aralık ${maxGapSec}sn, $beats nabız)"
                    } else {
                        "UYARI: Doze/ColorOS gecikmesi saptandı (maks aralık ${maxGapSec}sn). Pil optimizasyonunu kapatın."
                    }
                    _serviceState.update {
                        it.copy(
                            survivalTest = SurvivalTestState(
                                running = false,
                                startedAtMs = startMs,
                                targetDurationSec = durationSec,
                                elapsedSec = elapsedSec,
                                heartbeatCount = beats,
                                maxGapSec = maxGapSec,
                                completed = true,
                                passed = passed,
                                summary = summary
                            )
                        )
                    }
                    LiveDataFlowMonitor.logEvent("POWER", "Hayatta Kalma Testi: $summary")
                    postCriticalAlert(
                        notifId = NOTIF_ID_SURVIVAL_RESULT,
                        title = "Pre-Flight Hayatta Kalma Testi Bitti",
                        body = summary
                    )
                    releaseWakeLock()
                    break
                } else {
                    _serviceState.update {
                        it.copy(
                            survivalTest = SurvivalTestState(
                                running = true,
                                startedAtMs = startMs,
                                targetDurationSec = durationSec,
                                elapsedSec = elapsedSec,
                                heartbeatCount = beats,
                                maxGapSec = maxGapSec,
                                completed = false,
                                passed = false,
                                summary = "Devam ediyor: ${elapsedSec}sn / ${durationSec}sn (maks aralık ${maxGapSec}sn)"
                            )
                        )
                    }
                }
            }
        }
    }

    private fun cancelSurvivalTest() {
        survivalTestJob?.cancel()
        survivalTestJob = null
        releaseWakeLock()
        _serviceState.update {
            it.copy(
                survivalTest = it.survivalTest.copy(
                    running = false,
                    summary = "Test kullanıcı tarafından iptal edildi"
                )
            )
        }
        LiveDataFlowMonitor.logEvent("POWER", "Hayatta Kalma Testi iptal edildi")
    }

    private fun evaluateBatteryAlerts(bat: ThermalBatteryState, cfg: AppConfig) {
        val now = System.currentTimeMillis()
        if (bat.statusFlag != ThermalFlag.NORMAL && (now - lastThermalAlertMs) >= ALERT_COOLDOWN_MS) {
            lastThermalAlertMs = now
            val msg = when (bat.statusFlag) {
                ThermalFlag.COLD_RISK ->
                    "Pil sıcaklığı ${"%.1f".format(Locale.US, bat.tempCelsius)}°C (eşik ${cfg.tuning.coldBatteryAlertC}°C). Cihazı vücut ısısına alın."
                ThermalFlag.HEAT_RISK ->
                    "Pil sıcaklığı ${"%.1f".format(Locale.US, bat.tempCelsius)}°C (eşik ${cfg.tuning.hotBatteryAlertC}°C). Yükü azaltın, gölgeye alın."
                ThermalFlag.NORMAL -> ""
            }
            if (msg.isNotBlank()) {
                postCriticalAlert(
                    notifId = NOTIF_ID_THERMAL_ALERT,
                    title = "TERMAL ZARF: ${bat.statusFlag.label}",
                    body = msg
                )
            }
        }

        if (bat.levelPercent in 1..cfg.tuning.autoLast20Percent && !bat.isCharging) {
            if (!lowBatteryAlertSent) {
                lowBatteryAlertSent = true
                postCriticalAlert(
                    notifId = NOTIF_ID_LOW_BAT_ALERT,
                    title = "SON %${cfg.tuning.autoLast20Percent} EŞİĞİ",
                    body = "Pil %${bat.levelPercent}. 72 saat dayanım için SON %20 profiline geçiş önerilir."
                )
            }
        } else if (bat.levelPercent > cfg.tuning.autoLast20Percent + 5) {
            lowBatteryAlertSent = false
        }
    }

    private fun maybeNotifyJamming(reason: String) {
        val now = System.currentTimeMillis()
        if ((now - lastJammingAlertMs) < ALERT_COOLDOWN_MS) return
        lastJammingAlertMs = now
        postCriticalAlert(
            notifId = NOTIF_ID_JAMMING_ALERT,
            title = "GNSS C/N0 PARAZİT ŞÜPHESİ",
            body = reason
        )
    }

    private fun executeMasterKillSwitch() {
        survivalTestJob?.cancel()
        shutdownAllEngines()
        releaseWakeLock()
        LiveDataFlowMonitor.clearAfterKillSwitch()
        lifecycleScope.launch {
            runCatching {
                configRepository.update { it.copy(backgroundEngineEnabled = false) }
            }
            stopSelf()
        }
    }

    private fun shutdownAllEngines() {
        gnssEngine.stop()
        sensorEngine.stop()
        cellEngine.stop()
    }

    private fun promoteToForeground(notification: Notification) {
        val fgsType = resolveForegroundServiceType()
        runCatching {
            ServiceCompat.startForeground(this, NOTIF_ID_ENGINE, notification, fgsType)
        }.onFailure {
            // Konum tipi izni o an reddedilmişse sadece dataSync ile düşerek çökmesini önle
            val fallbackType = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC
            } else {
                0
            }
            runCatching {
                ServiceCompat.startForeground(this, NOTIF_ID_ENGINE, notification, fallbackType)
            }
        }
    }

    private fun resolveForegroundServiceType(): Int {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.Q) return 0
        var type = ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC
        if (hasAnyLocationPermission()) {
            type = type or ServiceInfo.FOREGROUND_SERVICE_TYPE_LOCATION
        }
        return type
    }

    private fun refreshEngineNotification() {
        if (!hasNotificationPermission()) return
        runCatching {
            notificationManager.notify(NOTIF_ID_ENGINE, buildEngineNotification())
        }
    }

    private fun buildEngineNotification(): Notification {
        val cfg = currentConfig
        val gnss = gnssEngine.state.value
        val bat = _serviceState.value.battery
        val activeSensors = LiveDataFlowMonitor.snapshot.value.activeSensorCount

        val coordSummary = if (gnss.hasFix && gnss.latitude != null && gnss.longitude != null) {
            GeoCore.toMgrs(gnss.latitude, gnss.longitude, precisionDigits = 3)
        } else if (gnss.isRunning) {
            "GNSS aranıyor (${gnss.satellitesUsed}/${gnss.satellitesVisible})"
        } else {
            "GNSS pasif"
        }

        val batSummary = if (bat.levelPercent >= 0) {
            "%${bat.levelPercent} • ${"%.1f".format(Locale.US, bat.tempCelsius)}°C"
        } else {
            "--"
        }

        val title = "NOXA_ATA [${cfg.activeProfile.shortCode}] • $batSummary"
        val body = "$coordSummary | Sensör:$activeSensors | İz:${_serviceState.value.trackPointsLogged}"

        val openAppIntent = Intent(this, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
        }
        val openPending = PendingIntent.getActivity(
            this,
            REQ_OPEN_APP,
            openAppIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val quickPinIntent = Intent(this, NoxaEngineService::class.java).apply {
            action = ACTION_QUICK_PIN
            putExtra(EXTRA_PIN_LABEL, "Kilit Ekranı Pini")
        }
        val quickPinPending = PendingIntent.getService(
            this,
            REQ_QUICK_PIN,
            quickPinIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val killIntent = Intent(this, NoxaEngineService::class.java).apply {
            action = ACTION_KILL_SWITCH
        }
        val killPending = PendingIntent.getService(
            this,
            REQ_KILL_SWITCH,
            killIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        return NotificationCompat.Builder(this, CHANNEL_ENGINE_ID)
            .setSmallIcon(R.drawable.ic_noxa_launcher)
            .setContentTitle(title)
            .setContentText(body)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setSilent(true)
            .setCategory(NotificationCompat.CATEGORY_SERVICE)
            .setVisibility(NotificationCompat.VISIBILITY_PUBLIC)
            .setContentIntent(openPending)
            .addAction(0, getString(R.string.action_quick_pin), quickPinPending)
            .addAction(0, getString(R.string.action_kill_switch), killPending)
            .build()
    }

    private fun postCriticalAlert(notifId: Int, title: String, body: String) {
        _serviceState.update { it.copy(lastAlertMessage = "$title — $body") }
        LiveDataFlowMonitor.logEvent("UYARI", "$title: $body")
        if (!hasNotificationPermission()) return

        val openIntent = Intent(this, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
        }
        val pending = PendingIntent.getActivity(
            this,
            notifId,
            openIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val notif = NotificationCompat.Builder(this, CHANNEL_ALERT_ID)
            .setSmallIcon(R.drawable.ic_noxa_launcher)
            .setContentTitle(title)
            .setContentText(body)
            .setStyle(NotificationCompat.BigTextStyle().bigText(body))
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .setAutoCancel(true)
            .setContentIntent(pending)
            .build()

        runCatching { notificationManager.notify(notifId, notif) }
    }

    private fun createNotificationChannels() {
        val engineChannel = NotificationChannel(
            CHANNEL_ENGINE_ID,
            getString(R.string.channel_engine_name),
            NotificationManager.IMPORTANCE_LOW
        ).apply {
            description = getString(R.string.channel_engine_desc)
            setShowBadge(false)
        }

        val alertChannel = NotificationChannel(
            CHANNEL_ALERT_ID,
            getString(R.string.channel_alert_name),
            NotificationManager.IMPORTANCE_HIGH
        ).apply {
            description = getString(R.string.channel_alert_desc)
            enableVibration(true)
        }

        notificationManager.createNotificationChannel(engineChannel)
        notificationManager.createNotificationChannel(alertChannel)
    }

    @SuppressLint("WakelockTimeout")
    private fun acquireTimedWakeLock(timeoutMs: Long) {
        releaseWakeLock()
        val pm = getSystemService(Context.POWER_SERVICE) as? PowerManager ?: return
        wakeLock = pm.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "NOXA_ATA::SurvivalTestLock").apply {
            setReferenceCounted(false)
            acquire(timeoutMs.coerceAtMost(35 * 60_000L))
        }
    }

    private fun releaseWakeLock() {
        runCatching {
            if (wakeLock?.isHeld == true) {
                wakeLock?.release()
            }
        }
        wakeLock = null
    }

    private fun hasFineLocationPermission(): Boolean =
        ContextCompat.checkSelfPermission(
            this,
            Manifest.permission.ACCESS_FINE_LOCATION
        ) == PackageManager.PERMISSION_GRANTED

    private fun hasAnyLocationPermission(): Boolean =
        hasFineLocationPermission() || ContextCompat.checkSelfPermission(
            this,
            Manifest.permission.ACCESS_COARSE_LOCATION
        ) == PackageManager.PERMISSION_GRANTED

    private fun hasPhoneStatePermission(): Boolean =
        ContextCompat.checkSelfPermission(
            this,
            Manifest.permission.READ_PHONE_STATE
        ) == PackageManager.PERMISSION_GRANTED

    private fun hasNotificationPermission(): Boolean =
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            ContextCompat.checkSelfPermission(
                this,
                Manifest.permission.POST_NOTIFICATIONS
            ) == PackageManager.PERMISSION_GRANTED
        } else {
            true
        }

    companion object {
        private const val SERVICE_AUDIT_NAME = "NoxaEngineService"
        private const val CHANNEL_ENGINE_ID = "noxa_engine_channel"
        private const val CHANNEL_ALERT_ID = "noxa_alert_channel"

        private const val NOTIF_ID_ENGINE = 1001
        private const val NOTIF_ID_THERMAL_ALERT = 1002
        private const val NOTIF_ID_LOW_BAT_ALERT = 1003
        private const val NOTIF_ID_JAMMING_ALERT = 1004
        private const val NOTIF_ID_SIM_ALERT = 1005
        private const val NOTIF_ID_SURVIVAL_RESULT = 1006

        private const val REQ_OPEN_APP = 2001
        private const val REQ_QUICK_PIN = 2002
        private const val REQ_KILL_SWITCH = 2003

        private const val QUICK_PIN_EXPORT_FILE = "quick_pins.jsonl"
        private const val FIELD_TRACK_EXPORT_FILE = "field_track.jsonl"
        private const val MAX_IN_MEMORY_PINS = 100
        private const val SURVIVAL_TICK_MS = 60_000L
        private const val ALERT_COOLDOWN_MS = 10 * 60_000L

        const val ACTION_START_OR_SYNC = "com.noxa.ata.action.START_OR_SYNC"
        const val ACTION_STOP_SERVICE = "com.noxa.ata.action.STOP_SERVICE"
        const val ACTION_QUICK_PIN = "com.noxa.ata.action.QUICK_PIN"
        const val ACTION_KILL_SWITCH = "com.noxa.ata.action.KILL_SWITCH"
        const val ACTION_SET_FOREGROUND_STATE = "com.noxa.ata.action.SET_FOREGROUND_STATE"
        const val ACTION_RUN_SURVIVAL_TEST = "com.noxa.ata.action.RUN_SURVIVAL_TEST"
        const val ACTION_CANCEL_SURVIVAL_TEST = "com.noxa.ata.action.CANCEL_SURVIVAL_TEST"
        const val ACTION_POLL_CELL_NOW = "com.noxa.ata.action.POLL_CELL_NOW"

        const val EXTRA_PIN_LABEL = "extra_pin_label"
        const val EXTRA_UI_FOREGROUND = "extra_ui_foreground"
        const val EXTRA_SURVIVAL_DURATION_SEC = "extra_survival_duration_sec"

        private val _serviceState = MutableStateFlow(EngineServiceSnapshot())
        val serviceState: StateFlow<EngineServiceSnapshot> = _serviceState.asStateFlow()

        private val _gnssState = MutableStateFlow(GnssSnapshot())
        val gnssState: StateFlow<GnssSnapshot> = _gnssState.asStateFlow()

        private val _sensorState = MutableStateFlow(SensorTelemetrySnapshot())
        val sensorState: StateFlow<SensorTelemetrySnapshot> = _sensorState.asStateFlow()

        private val _cellState = MutableStateFlow(TelemetryCellSnapshot())
        val cellState: StateFlow<TelemetryCellSnapshot> = _cellState.asStateFlow()

        fun startOrSync(context: Context) {
            val intent = Intent(context, NoxaEngineService::class.java).apply {
                action = ACTION_START_OR_SYNC
            }
            ContextCompat.startForegroundService(context.applicationContext, intent)
        }

        fun stop(context: Context) {
            if (!_serviceState.value.isRunning) return
            val intent = Intent(context, NoxaEngineService::class.java).apply {
                action = ACTION_STOP_SERVICE
            }
            runCatching { context.applicationContext.startService(intent) }
        }

        fun triggerQuickPin(context: Context, label: String = "Hızlı Pin") {
            val intent = Intent(context, NoxaEngineService::class.java).apply {
                action = ACTION_QUICK_PIN
                putExtra(EXTRA_PIN_LABEL, label)
            }
            ContextCompat.startForegroundService(context.applicationContext, intent)
        }

        fun triggerKillSwitch(context: Context) {
            if (_serviceState.value.isRunning) {
                val intent = Intent(context, NoxaEngineService::class.java).apply {
                    action = ACTION_KILL_SWITCH
                }
                runCatching { context.applicationContext.startService(intent) }
            } else {
                LiveDataFlowMonitor.clearAfterKillSwitch()
            }
        }

        fun notifyUiForeground(context: Context, isForeground: Boolean) {
            if (!_serviceState.value.isRunning) return
            val intent = Intent(context, NoxaEngineService::class.java).apply {
                action = ACTION_SET_FOREGROUND_STATE
                putExtra(EXTRA_UI_FOREGROUND, isForeground)
            }
            runCatching { context.applicationContext.startService(intent) }
        }

        fun startSurvivalTest(context: Context, durationSec: Int = 600) {
            val intent = Intent(context, NoxaEngineService::class.java).apply {
                action = ACTION_RUN_SURVIVAL_TEST
                putExtra(EXTRA_SURVIVAL_DURATION_SEC, durationSec)
            }
            ContextCompat.startForegroundService(context.applicationContext, intent)
        }

        fun cancelSurvivalTest(context: Context) {
            if (!_serviceState.value.isRunning) return
            val intent = Intent(context, NoxaEngineService::class.java).apply {
                action = ACTION_CANCEL_SURVIVAL_TEST
            }
            runCatching { context.applicationContext.startService(intent) }
        }

        fun requestCellPoll(context: Context) {
            if (!_serviceState.value.isRunning) return
            val intent = Intent(context, NoxaEngineService::class.java).apply {
                action = ACTION_POLL_CELL_NOW
            }
            runCatching { context.applicationContext.startService(intent) }
        }
    }
}
