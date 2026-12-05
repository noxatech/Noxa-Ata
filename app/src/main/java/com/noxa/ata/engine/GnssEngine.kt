package com.noxa.ata.engine

import android.Manifest
import android.annotation.SuppressLint
import android.content.Context
import android.content.pm.PackageManager
import android.location.GnssMeasurement
import android.location.GnssMeasurementsEvent
import android.location.GnssStatus
import android.location.Location
import android.location.LocationListener
import android.location.LocationManager
import android.location.OnNmeaMessageListener
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import androidx.core.content.ContextCompat
import com.noxa.ata.core.audit.LiveDataFlowMonitor
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlin.math.abs

data class GnssSnapshot(
    val isRunning: Boolean = false,
    val hasFix: Boolean = false,
    val latitude: Double? = null,
    val longitude: Double? = null,
    val altitudeMeters: Double? = null,
    val accuracyMeters: Float? = null,
    val speedMps: Float? = null,
    val bearingDeg: Float? = null,
    val provider: String = "--",
    val fixTimestampMs: Long = 0L,
    val isMockLocation: Boolean = false,
    val mockRejected: Boolean = false,
    val satellitesVisible: Int = 0,
    val satellitesUsed: Int = 0,
    val constellationCounts: Map<String, Int> = emptyMap(),
    val hdop: Float? = null,
    val hdopEstimated: Boolean = true,
    val hdopWarning: Boolean = false,
    val averageCn0DbHz: Float? = null,
    val baselineCn0DbHz: Float? = null,
    val agcDb: Double? = null,
    val foregroundMeasurementsActive: Boolean = false,
    val jammingSuspected: Boolean = false,
    val jammingReason: String? = null,
    val clockDriftMs: Long? = null,
    val clockDriftSource: String = "--",
    val lastError: String? = null
)

class GnssEngine(context: Context) {

    private val appContext = context.applicationContext
    private val locationManager = appContext.getSystemService(Context.LOCATION_SERVICE) as? LocationManager
    private val mainHandler = Handler(Looper.getMainLooper())
    private val mainExecutor = ContextCompat.getMainExecutor(appContext)

    private val _state = MutableStateFlow(GnssSnapshot())
    val state: StateFlow<GnssSnapshot> = _state.asStateFlow()

    @Volatile private var running = false
    @Volatile private var measurementsRegistered = false
    @Volatile private var intervalSec = 10
    @Volatile private var minDistanceMeters = 10f
    @Volatile private var hdopWarningLimit = 3.0f
    @Volatile private var cn0WatchEnabled = false
    @Volatile private var allowMockLocations = false
    @Volatile private var isForeground = true
    @Volatile private var lastNmeaHdop: Float? = null
    @Volatile private var lastNmeaHdopMs: Long = 0L
    @Volatile private var cn0BaselineEma: Float? = null

    private val locationListener = object : LocationListener {
        override fun onLocationChanged(location: Location) {
            handleLocation(location)
        }

        @Deprecated("Deprecated in Java")
        override fun onStatusChanged(provider: String?, status: Int, extras: Bundle?) {
            // Android 8-9 uyumluluğu için boş bırakılır
        }

        override fun onProviderEnabled(provider: String) {
            LiveDataFlowMonitor.logEvent("GNSS", "$provider sağlayıcısı etkinleştirildi")
            _state.update { it.copy(lastError = null) }
        }

        override fun onProviderDisabled(provider: String) {
            LiveDataFlowMonitor.logEvent("GNSS", "$provider sağlayıcısı devre dışı")
            _state.update { it.copy(lastError = "$provider kapalı") }
        }
    }

    private val gnssStatusCallback = object : GnssStatus.Callback() {
        override fun onSatelliteStatusChanged(status: GnssStatus) {
            val count = status.satelliteCount
            var used = 0
            var cn0Sum = 0f
            var cn0Count = 0
            val constellations = linkedMapOf<String, Int>()

            for (i in 0 until count) {
                val label = constellationName(status.getConstellationType(i))
                constellations[label] = (constellations[label] ?: 0) + 1
                if (status.usedInFix(i)) {
                    used++
                }
                val cn0 = status.getCn0DbHz(i)
                if (cn0 > 0f) {
                    cn0Sum += cn0
                    cn0Count++
                }
            }

            val avgCn0 = if (cn0Count > 0) cn0Sum / cn0Count else null
            LiveDataFlowMonitor.recordSensorSample("GNSS_STATUS", "Uydu: $used/$count")

            _state.update { prev ->
                val resolvedHdop = resolveHdop(prev.accuracyMeters, used)
                val jammingEval = if (!measurementsRegistered && cn0WatchEnabled && avgCn0 != null) {
                    evaluateCn0Anomaly(avgCn0, count, prev.agcDb)
                } else {
                    prev.jammingSuspected to prev.jammingReason
                }
                prev.copy(
                    satellitesVisible = count,
                    satellitesUsed = used,
                    constellationCounts = constellations,
                    hdop = resolvedHdop.first,
                    hdopEstimated = resolvedHdop.second,
                    hdopWarning = resolvedHdop.first?.let { it >= hdopWarningLimit } ?: false,
                    averageCn0DbHz = if (measurementsRegistered) prev.averageCn0DbHz else avgCn0,
                    baselineCn0DbHz = cn0BaselineEma,
                    jammingSuspected = jammingEval.first,
                    jammingReason = jammingEval.second
                )
            }
        }
    }

    private val nmeaListener = OnNmeaMessageListener { message, timestamp ->
        if (!message.startsWith("$") || !message.contains("GSA,")) return@OnNmeaMessageListener
        val body = message.substringBefore('*')
        val fields = body.split(',')
        if (fields.size > 16) {
            val parsedHdop = fields[16].toFloatOrNull()
            if (parsedHdop != null && parsedHdop in 0.1f..50.0f) {
                lastNmeaHdop = parsedHdop
                lastNmeaHdopMs = if (timestamp > 0L) timestamp else System.currentTimeMillis()
            }
        }
    }

    private val gnssMeasurementsCallback = object : GnssMeasurementsEvent.Callback() {
        override fun onGnssMeasurementsReceived(eventArgs: GnssMeasurementsEvent) {
            val measurements = eventArgs.measurements
            val clock = eventArgs.clock

            val cn0Values = measurements
                .map { it.cn0DbHz.toFloat() }
                .filter { it > 0f && it < 70f }
            val avgCn0 = if (cn0Values.isNotEmpty()) cn0Values.average().toFloat() else null

            val agcValues = measurements
                .filter { it.hasAutomaticGainControlLevelDb() }
                .map { it.automaticGainControlLevelDb }
            val avgAgc = if (agcValues.isNotEmpty()) agcValues.average() else null

            var clockDriftMs: Long? = null
            if (clock.hasFullBiasNanos()) {
                val bias = if (clock.hasBiasNanos()) clock.biasNanos else 0.0
                val gpsNanos = clock.timeNanos.toDouble() - (clock.fullBiasNanos.toDouble() + bias)
                val leapSeconds = if (clock.hasLeapSecond()) clock.leapSecond else DEFAULT_LEAP_SECONDS
                val gnssUtcMs = (gpsNanos / 1_000_000.0).toLong() + GPS_EPOCH_UNIX_MS - (leapSeconds * 1000L)
                val drift = System.currentTimeMillis() - gnssUtcMs
                if (abs(drift) < MAX_PLAUSIBLE_DRIFT_MS) {
                    clockDriftMs = drift
                }
            }

            val jammingEval = if (avgCn0 != null) {
                evaluateCn0Anomaly(avgCn0, measurements.size, avgAgc)
            } else {
                false to null
            }

            LiveDataFlowMonitor.recordSensorSample("GNSS_MEAS", "Ön Plan C/N0 + Saat")

            _state.update { prev ->
                prev.copy(
                    averageCn0DbHz = avgCn0 ?: prev.averageCn0DbHz,
                    baselineCn0DbHz = cn0BaselineEma,
                    agcDb = avgAgc,
                    foregroundMeasurementsActive = true,
                    jammingSuspected = jammingEval.first,
                    jammingReason = jammingEval.second,
                    clockDriftMs = clockDriftMs ?: prev.clockDriftMs,
                    clockDriftSource = if (clockDriftMs != null) "GnssClock" else prev.clockDriftSource
                )
            }
        }

        @Deprecated("Deprecated in Java")
        override fun onStatusChanged(status: Int) {
            if (status == STATUS_NOT_SUPPORTED || status == STATUS_LOCATION_DISABLED) {
                _state.update { it.copy(foregroundMeasurementsActive = false) }
            }
        }
    }

    @SuppressLint("MissingPermission")
    fun start(
        intervalSec: Int,
        minDistanceMeters: Float,
        hdopLimit: Float,
        enableCn0Watch: Boolean,
        allowMockLocations: Boolean,
        isForeground: Boolean
    ) {
        this.intervalSec = intervalSec.coerceIn(1, 1800)
        this.minDistanceMeters = minDistanceMeters.coerceAtLeast(0f)
        this.hdopWarningLimit = hdopLimit.coerceIn(1.0f, 15.0f)
        this.cn0WatchEnabled = enableCn0Watch
        this.allowMockLocations = allowMockLocations
        this.isForeground = isForeground

        val lm = locationManager
        if (lm == null) {
            _state.update { it.copy(isRunning = false, lastError = "LocationManager bulunamadı") }
            return
        }
        if (!hasFineLocationPermission()) {
            _state.update { it.copy(isRunning = false, lastError = "ACCESS_FINE_LOCATION izni yok") }
            return
        }

        stopInternal(logStop = false)

        val minTimeMs = this.intervalSec * 1000L
        var registeredAny = false

        runCatching {
            if (lm.allProviders.contains(LocationManager.GPS_PROVIDER)) {
                lm.requestLocationUpdates(
                    LocationManager.GPS_PROVIDER,
                    minTimeMs,
                    this.minDistanceMeters,
                    locationListener,
                    Looper.getMainLooper()
                )
                registeredAny = true
            }
        }.onFailure { ex ->
            _state.update { it.copy(lastError = "GPS başlatılamadı: ${ex.message}") }
        }

        if (!registeredAny) {
            _state.update { it.copy(isRunning = false, lastError = "GPS sağlayıcısı bu cihazda yok") }
            return
        }

        LiveDataFlowMonitor.recordPermissionUse("ACCESS_FINE_LOCATION")

        runCatching {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                lm.registerGnssStatusCallback(mainExecutor, gnssStatusCallback)
                lm.addNmeaListener(mainExecutor, nmeaListener)
            } else {
                @Suppress("DEPRECATION")
                lm.registerGnssStatusCallback(gnssStatusCallback, mainHandler)
                @Suppress("DEPRECATION")
                lm.addNmeaListener(nmeaListener, mainHandler)
            }
        }

        running = true
        syncForegroundMeasurements()

        runCatching {
            lm.getLastKnownLocation(LocationManager.GPS_PROVIDER)?.let { last ->
                handleLocation(last, isInitialCached = true)
            }
        }

        LiveDataFlowMonitor.logEvent(
            "GNSS",
            "GNSS motoru başlatıldı (${this.intervalSec}sn / ${this.minDistanceMeters.toInt()}m)"
        )
        _state.update { it.copy(isRunning = true, lastError = null) }
    }

    fun updateConfig(
        intervalSec: Int,
        minDistanceMeters: Float,
        hdopLimit: Float,
        enableCn0Watch: Boolean,
        allowMockLocations: Boolean,
        isForeground: Boolean
    ) {
        val intervalChanged = this.intervalSec != intervalSec || this.minDistanceMeters != minDistanceMeters
        this.hdopWarningLimit = hdopLimit.coerceIn(1.0f, 15.0f)
        this.cn0WatchEnabled = enableCn0Watch
        this.allowMockLocations = allowMockLocations
        this.isForeground = isForeground

        if (!running) return

        if (intervalChanged) {
            start(intervalSec, minDistanceMeters, hdopLimit, enableCn0Watch, allowMockLocations, isForeground)
        } else {
            syncForegroundMeasurements()
        }
    }

    fun setForeground(isForeground: Boolean) {
        if (this.isForeground == isForeground) return
        this.isForeground = isForeground
        if (running) {
            syncForegroundMeasurements()
        }
    }

    @SuppressLint("MissingPermission")
    fun requestSinglePointFix(allowMockLocations: Boolean): Boolean {
        val lm = locationManager ?: return false
        if (!hasFineLocationPermission()) return false
        this.allowMockLocations = allowMockLocations
        LiveDataFlowMonitor.recordPermissionUse("ACCESS_FINE_LOCATION")

        return runCatching {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                lm.getCurrentLocation(LocationManager.GPS_PROVIDER, null, mainExecutor) { loc ->
                    if (loc != null) handleLocation(loc)
                }
            } else {
                @Suppress("DEPRECATION")
                lm.requestSingleUpdate(LocationManager.GPS_PROVIDER, locationListener, Looper.getMainLooper())
            }
            true
        }.getOrDefault(false)
    }

    fun resetBaseline() {
        cn0BaselineEma = null
        _state.update {
            it.copy(
                baselineCn0DbHz = null,
                jammingSuspected = false,
                jammingReason = null
            )
        }
    }

    fun stop() {
        stopInternal(logStop = true)
    }

    private fun stopInternal(logStop: Boolean) {
        val lm = locationManager
        if (lm != null) {
            runCatching { lm.removeUpdates(locationListener) }
            runCatching { lm.unregisterGnssStatusCallback(gnssStatusCallback) }
            runCatching { lm.removeNmeaListener(nmeaListener) }
            unregisterMeasurements()
        }
        running = false
        LiveDataFlowMonitor.markSensorStopped("GNSS_FIX")
        LiveDataFlowMonitor.markSensorStopped("GNSS_STATUS")
        LiveDataFlowMonitor.markSensorStopped("GNSS_MEAS")
        if (logStop) {
            LiveDataFlowMonitor.logEvent("GNSS", "GNSS motoru durduruldu")
        }
        _state.update {
            it.copy(
                isRunning = false,
                foregroundMeasurementsActive = false
            )
        }
    }

    @SuppressLint("MissingPermission")
    private fun syncForegroundMeasurements() {
        val shouldRegister = running && isForeground && cn0WatchEnabled && hasFineLocationPermission()
        if (shouldRegister && !measurementsRegistered) {
            val lm = locationManager ?: return
            val ok = runCatching {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                    lm.registerGnssMeasurementsCallback(mainExecutor, gnssMeasurementsCallback)
                } else {
                    @Suppress("DEPRECATION")
                    lm.registerGnssMeasurementsCallback(gnssMeasurementsCallback, mainHandler)
                }
                true
            }.getOrDefault(false)
            measurementsRegistered = ok
            _state.update { it.copy(foregroundMeasurementsActive = ok) }
        } else if (!shouldRegister && measurementsRegistered) {
            unregisterMeasurements()
        }
    }

    private fun unregisterMeasurements() {
        if (!measurementsRegistered) return
        runCatching { locationManager?.unregisterGnssMeasurementsCallback(gnssMeasurementsCallback) }
        measurementsRegistered = false
        LiveDataFlowMonitor.markSensorStopped("GNSS_MEAS")
        _state.update { it.copy(foregroundMeasurementsActive = false) }
    }

    private fun handleLocation(location: Location, isInitialCached: Boolean = false) {
        val isMock = isLocationMock(location)
        if (isMock && !allowMockLocations) {
            LiveDataFlowMonitor.logEvent("OPSEC", "Sahte konum (Mock) reddedildi — yalnızca EĞİTİM modunda serbest")
            _state.update { it.copy(isMockLocation = true, mockRejected = true) }
            return
        }

        if (!isInitialCached) {
            LiveDataFlowMonitor.recordSensorSample(
                "GNSS_FIX",
                if (isMock) "MOCK (EĞİTİM)" else "GPS ${intervalSec}sn"
            )
        }

        val fallbackDrift = if (!isInitialCached && location.time > 0L) {
            val d = System.currentTimeMillis() - location.time
            if (abs(d) < MAX_PLAUSIBLE_DRIFT_MS) d else null
        } else {
            null
        }

        _state.update { prev ->
            val acc = if (location.hasAccuracy()) location.accuracy else prev.accuracyMeters
            val resolvedHdop = resolveHdop(acc, prev.satellitesUsed)
            val keepGnssClock = prev.clockDriftSource == "GnssClock" && prev.clockDriftMs != null
            prev.copy(
                hasFix = true,
                latitude = location.latitude,
                longitude = location.longitude,
                altitudeMeters = if (location.hasAltitude()) location.altitude else prev.altitudeMeters,
                accuracyMeters = acc,
                speedMps = if (location.hasSpeed()) location.speed else prev.speedMps,
                bearingDeg = if (location.hasBearing()) location.bearing else prev.bearingDeg,
                provider = location.provider ?: LocationManager.GPS_PROVIDER,
                fixTimestampMs = if (location.time > 0L) location.time else System.currentTimeMillis(),
                isMockLocation = isMock,
                mockRejected = false,
                hdop = resolvedHdop.first,
                hdopEstimated = resolvedHdop.second,
                hdopWarning = resolvedHdop.first?.let { it >= hdopWarningLimit } ?: false,
                clockDriftMs = if (keepGnssClock) prev.clockDriftMs else (fallbackDrift ?: prev.clockDriftMs),
                clockDriftSource = if (keepGnssClock) "GnssClock" else if (fallbackDrift != null) "LocationFix" else prev.clockDriftSource,
                lastError = null
            )
        }
    }

    private fun resolveHdop(accuracyMeters: Float?, satellitesUsed: Int): Pair<Float?, Boolean> {
        val now = System.currentTimeMillis()
        val freshNmea = lastNmeaHdop
        if (freshNmea != null && (now - lastNmeaHdopMs) <= 15_000L) {
            return freshNmea to false
        }
        val estimated = when {
            accuracyMeters != null && accuracyMeters > 0f -> (accuracyMeters / 5.0f).coerceIn(0.6f, 20.0f)
            satellitesUsed >= 8 -> 1.2f
            satellitesUsed in 4..7 -> 2.4f
            satellitesUsed in 1..3 -> 5.5f
            else -> null
        }
        return estimated to true
    }

    private fun evaluateCn0Anomaly(
        avgCn0: Float,
        satelliteCount: Int,
        agcDb: Double?
    ): Pair<Boolean, String?> {
        val previousBaseline = cn0BaselineEma
        val dropFromBaseline = if (previousBaseline != null) previousBaseline - avgCn0 else 0f

        val suspected: Boolean
        val reason: String?

        when {
            previousBaseline != null && satelliteCount >= 4 && dropFromBaseline >= 10.0f -> {
                suspected = true
                reason = "Ani C/N0 düşüşü (-${"%.1f".format(dropFromBaseline)} dB-Hz) — olası parazit veya kapalı kanyon"
            }
            satelliteCount >= 5 && avgCn0 < 18.0f -> {
                suspected = true
                reason = "Çok düşük ortalama uydu C/N0 (${"%.1f".format(avgCn0)} dB-Hz)"
            }
            agcDb != null && agcDb < -12.0 && avgCn0 < 22.0f -> {
                suspected = true
                reason = "Anormal AGC bastırması (${"%.1f".format(agcDb)} dB)"
            }
            else -> {
                suspected = false
                reason = null
                // Yalnızca normal koşullarda baz çizgisini yavaşça güncelle
                cn0BaselineEma = if (previousBaseline == null) {
                    avgCn0
                } else {
                    previousBaseline * 0.90f + avgCn0 * 0.10f
                }
            }
        }
        return suspected to reason
    }

    private fun isLocationMock(location: Location): Boolean {
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            location.isMock
        } else {
            @Suppress("DEPRECATION")
            location.isFromMockProvider
        }
    }

    private fun hasFineLocationPermission(): Boolean =
        ContextCompat.checkSelfPermission(
            appContext,
            Manifest.permission.ACCESS_FINE_LOCATION
        ) == PackageManager.PERMISSION_GRANTED

    private fun constellationName(type: Int): String = when (type) {
        GnssStatus.CONSTELLATION_GPS -> "GPS"
        GnssStatus.CONSTELLATION_GLONASS -> "GLO"
        GnssStatus.CONSTELLATION_GALILEO -> "GAL"
        GnssStatus.CONSTELLATION_BEIDOU -> "BDS"
        GnssStatus.CONSTELLATION_QZSS -> "QZSS"
        GnssStatus.CONSTELLATION_SBAS -> "SBAS"
        GnssStatus.CONSTELLATION_IRNSS -> "IRNSS"
        else -> "OTH"
    }

    companion object {
        private const val GPS_EPOCH_UNIX_MS = 315_964_800_000L
        private const val DEFAULT_LEAP_SECONDS = 18
        private const val MAX_PLAUSIBLE_DRIFT_MS = 86_400_000L * 365L * 10L
    }
}
