package com.noxa.ata.engine

import android.content.Context
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import com.noxa.ata.core.audit.LiveDataFlowMonitor
import com.noxa.ata.core.math.GeoCore
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlin.math.abs
import kotlin.math.asin
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.pow
import kotlin.math.sin
import kotlin.math.sqrt

enum class BaroTrendStatus(val label: String) {
    UNAVAILABLE("Barometre Yok"),
    COLLECTING("Veri Toplanıyor"),
    STORM_ALERT("FIRTINA ALARMI"),
    DETERIORATING("Bozulan Hava"),
    STABLE("Stabil"),
    IMPROVING("Düzelen Hava")
}

data class SensorTelemetrySnapshot(
    val isRunning: Boolean = false,
    // Pusula & WMM
    val hasCompass: Boolean = false,
    val magneticHeadingDeg: Float? = null,
    val trueHeadingDeg: Float? = null,
    val declinationDeg: Float = 0f,
    val wmmLocationApplied: Boolean = false,
    val compassAccuracy: Int = SensorManager.SENSOR_STATUS_UNRELIABLE,
    val needsCalibration: Boolean = false,
    val isCompassLocked: Boolean = false,
    val lockedHeadingDeg: Float? = null,
    // Eğim & Klinometre
    val hasGyroscope: Boolean = false,
    val pitchDeg: Float? = null,
    val rollDeg: Float? = null,
    val clinometerElevationDeg: Float? = null,
    // Manyetometre (Yaklaşık Metal / Kablo Tarama)
    val hasMagnetometer: Boolean = false,
    val magneticFieldUt: Float? = null,
    val magneticBaselineUt: Float? = null,
    val magneticDeltaUt: Float? = null,
    // Barometre (Envanter Koşullu)
    val hasBarometer: Boolean = false,
    val pressureHpa: Float? = null,
    val seaLevelPressureHpa: Float = SensorManager.PRESSURE_STANDARD_ATMOSPHERE,
    val barometricAltitudeMeters: Float? = null,
    val pressureDelta3hHpa: Float? = null,
    val baroWindowMinutes: Int = 0,
    val baroTrend: BaroTrendStatus = BaroTrendStatus.UNAVAILABLE,
    // Adım Sayar / Ölü Hesap (Envanter Koşullu)
    val hasStepCounter: Boolean = false,
    val sessionSteps: Long = 0L,
    val strideLengthMeters: Float = 0.75f,
    val estimatedWalkedMeters: Float = 0f
)

private data class PressureSample(
    val timestampMs: Long,
    val hpa: Float
)

class CompassSensorEngine(context: Context) {

    private val appContext = context.applicationContext
    private val sensorManager = appContext.getSystemService(Context.SENSOR_SERVICE) as? SensorManager

    private val rotationVectorSensor: Sensor? = sensorManager?.getDefaultSensor(Sensor.TYPE_ROTATION_VECTOR)
    private val magnetometerSensor: Sensor? = sensorManager?.getDefaultSensor(Sensor.TYPE_MAGNETIC_FIELD)
    private val accelerometerSensor: Sensor? = sensorManager?.getDefaultSensor(Sensor.TYPE_ACCELEROMETER)
    private val gyroscopeSensor: Sensor? = sensorManager?.getDefaultSensor(Sensor.TYPE_GYROSCOPE)
    private val pressureSensor: Sensor? = sensorManager?.getDefaultSensor(Sensor.TYPE_PRESSURE)
    private val stepCounterSensor: Sensor? = sensorManager?.getDefaultSensor(Sensor.TYPE_STEP_COUNTER)

    private val _state = MutableStateFlow(
        SensorTelemetrySnapshot(
            hasCompass = rotationVectorSensor != null || (magnetometerSensor != null && accelerometerSensor != null),
            hasGyroscope = gyroscopeSensor != null,
            hasMagnetometer = magnetometerSensor != null,
            hasBarometer = pressureSensor != null,
            hasStepCounter = stepCounterSensor != null,
            baroTrend = if (pressureSensor != null) BaroTrendStatus.COLLECTING else BaroTrendStatus.UNAVAILABLE
        )
    )
    val state: StateFlow<SensorTelemetrySnapshot> = _state.asStateFlow()

    @Volatile private var running = false
    @Volatile private var declinationDeg = 0f
    @Volatile private var wmmApplied = false
    @Volatile private var seaLevelRefHpa = SensorManager.PRESSURE_STANDARD_ATMOSPHERE
    @Volatile private var magBaselineUt: Float? = null
    @Volatile private var strideMeters = 0.75f
    @Volatile private var initialBootSteps: Long? = null

    private val rotationMatrix = FloatArray(9)
    private val orientationAngles = FloatArray(3)
    private val lastAccel = FloatArray(3)
    private val lastMag = FloatArray(3)
    private var hasAccel = false
    private var hasMag = false

    private var hasInitialAzimuth = false
    private var smoothedSin = 0.0
    private var smoothedCos = 1.0

    private var lastUiEmitMs = 0L
    private var lastAuditCompassMs = 0L
    private var lastAuditMagMs = 0L
    private var lastAuditBaroMs = 0L

    private val pressureHistory = ArrayDeque<PressureSample>()

    private val sensorListener = object : SensorEventListener {
        override fun onSensorChanged(event: SensorEvent) {
            val now = System.currentTimeMillis()
            when (event.sensor.type) {
                Sensor.TYPE_ROTATION_VECTOR -> handleRotationVector(event.values, now)
                Sensor.TYPE_ACCELEROMETER -> handleAccelerometer(event.values, now)
                Sensor.TYPE_MAGNETIC_FIELD -> handleMagnetometer(event.values, now)
                Sensor.TYPE_PRESSURE -> handlePressure(event.values[0], now)
                Sensor.TYPE_STEP_COUNTER -> handleStepCounter(event.values[0].toLong())
            }
        }

        override fun onAccuracyChanged(sensor: Sensor?, accuracy: Int) {
            if (sensor == null) return
            if (sensor.type == Sensor.TYPE_MAGNETIC_FIELD || sensor.type == Sensor.TYPE_ROTATION_VECTOR) {
                val needsCal = accuracy == SensorManager.SENSOR_STATUS_UNRELIABLE ||
                    accuracy == SensorManager.SENSOR_STATUS_ACCURACY_LOW
                _state.update {
                    it.copy(
                        compassAccuracy = accuracy,
                        needsCalibration = needsCal
                    )
                }
            }
        }
    }

    fun start(
        enableCompass: Boolean = true,
        enableBarometer: Boolean = true,
        enableStepCounter: Boolean = true,
        enableMagnetometerRaw: Boolean = true
    ) {
        val sm = sensorManager ?: return
        stopInternal(logStop = false)

        var anyStarted = false

        if (enableCompass) {
            if (rotationVectorSensor != null) {
                sm.registerListener(sensorListener, rotationVectorSensor, SensorManager.SENSOR_DELAY_UI)
                anyStarted = true
            } else {
                if (accelerometerSensor != null) {
                    sm.registerListener(sensorListener, accelerometerSensor, SensorManager.SENSOR_DELAY_UI)
                    anyStarted = true
                }
                if (magnetometerSensor != null) {
                    sm.registerListener(sensorListener, magnetometerSensor, SensorManager.SENSOR_DELAY_UI)
                    anyStarted = true
                }
            }
        }

        if (enableMagnetometerRaw && magnetometerSensor != null && rotationVectorSensor != null) {
            sm.registerListener(sensorListener, magnetometerSensor, SensorManager.SENSOR_DELAY_UI)
            anyStarted = true
        }

        if (enableBarometer && pressureSensor != null) {
            sm.registerListener(sensorListener, pressureSensor, SensorManager.SENSOR_DELAY_NORMAL)
            anyStarted = true
        }

        if (enableStepCounter && stepCounterSensor != null) {
            sm.registerListener(sensorListener, stepCounterSensor, SensorManager.SENSOR_DELAY_NORMAL)
            anyStarted = true
        }

        running = anyStarted
        _state.update {
            it.copy(
                isRunning = running,
                baroTrend = if (pressureSensor == null) {
                    BaroTrendStatus.UNAVAILABLE
                } else if (pressureHistory.size < 2) {
                    BaroTrendStatus.COLLECTING
                } else {
                    it.baroTrend
                }
            )
        }

        if (running) {
            LiveDataFlowMonitor.logEvent("SENSÖR", "Pusula/Sensör motoru başlatıldı")
        }
    }

    fun stop() {
        stopInternal(logStop = true)
    }

    private fun stopInternal(logStop: Boolean) {
        runCatching { sensorManager?.unregisterListener(sensorListener) }
        running = false
        hasInitialAzimuth = false
        LiveDataFlowMonitor.markSensorStopped("PUSULA")
        LiveDataFlowMonitor.markSensorStopped("MANYETOMETRE")
        LiveDataFlowMonitor.markSensorStopped("BAROMETRE")
        LiveDataFlowMonitor.markSensorStopped("ADIM_SAYAR")
        if (logStop) {
            LiveDataFlowMonitor.logEvent("SENSÖR", "Pusula/Sensör motoru durduruldu")
        }
        _state.update { it.copy(isRunning = false) }
    }

    fun updateLocationForWmm(lat: Double, lon: Double, altMeters: Double = 0.0) {
        declinationDeg = GeoCore.magneticDeclination(lat, lon, altMeters)
        wmmApplied = true
        _state.update { prev ->
            val updatedTrue = prev.magneticHeadingDeg?.let { mag ->
                GeoCore.normalizeDegrees((mag + declinationDeg).toDouble()).toFloat()
            }
            prev.copy(
                declinationDeg = declinationDeg,
                wmmLocationApplied = true,
                trueHeadingDeg = updatedTrue
            )
        }
    }

    fun toggleCompassLock(): Boolean {
        var nowLocked = false
        _state.update { prev ->
            if (prev.isCompassLocked) {
                nowLocked = false
                prev.copy(isCompassLocked = false, lockedHeadingDeg = null)
            } else {
                val target = prev.trueHeadingDeg ?: prev.magneticHeadingDeg
                if (target != null) {
                    nowLocked = true
                    prev.copy(isCompassLocked = true, lockedHeadingDeg = target)
                } else {
                    prev
                }
            }
        }
        LiveDataFlowMonitor.logEvent(
            "NAV",
            if (nowLocked) "Pusula azimutu kilitlendi" else "Pusula kilidi kaldırıldı"
        )
        return nowLocked
    }

    fun tareMagnetometer() {
        val current = _state.value.magneticFieldUt ?: return
        magBaselineUt = current
        _state.update { it.copy(magneticBaselineUt = current, magneticDeltaUt = 0f) }
        LiveDataFlowMonitor.logEvent("SENSÖR", "Manyetometre ortam referansı sıfırlandı (${"%.1f".format(current)} µT)")
    }

    fun calibrateBarometerWithKnownAltitude(knownAltitudeMeters: Float) {
        val currentP = _state.value.pressureHpa ?: return
        if (currentP <= 0f) return
        val factor = (1.0 - (knownAltitudeMeters / 44330.0)).coerceAtLeast(0.01)
        val computedSeaLevel = (currentP / factor.pow(5.255)).toFloat().coerceIn(850f, 1100f)
        seaLevelRefHpa = computedSeaLevel
        val recalcAlt = SensorManager.getAltitude(seaLevelRefHpa, currentP)
        _state.update {
            it.copy(
                seaLevelPressureHpa = seaLevelRefHpa,
                barometricAltitudeMeters = recalcAlt
            )
        }
        LiveDataFlowMonitor.logEvent("METEO", "Barometre ${knownAltitudeMeters.toInt()} m irtifaya kalibre edildi")
    }

    fun setStrideLengthMeters(meters: Float) {
        strideMeters = meters.coerceIn(0.35f, 1.40f)
        _state.update { prev ->
            prev.copy(
                strideLengthMeters = strideMeters,
                estimatedWalkedMeters = prev.sessionSteps * strideMeters
            )
        }
    }

    fun resetSessionSteps() {
        initialBootSteps = null
        _state.update { it.copy(sessionSteps = 0L, estimatedWalkedMeters = 0f) }
        LiveDataFlowMonitor.logEvent("NAV", "Oturum adım sayacı sıfırlandı")
    }

    private fun handleRotationVector(values: FloatArray, now: Long) {
        SensorManager.getRotationMatrixFromVector(rotationMatrix, values)
        SensorManager.getOrientation(rotationMatrix, orientationAngles)
        emitOrientationFromMatrix(now, mode = "ROT_VEC")
    }

    private fun handleAccelerometer(values: FloatArray, now: Long) {
        System.arraycopy(values, 0, lastAccel, 0, 3)
        hasAccel = true
        if (rotationVectorSensor == null) {
            if (hasMag && SensorManager.getRotationMatrix(rotationMatrix, null, lastAccel, lastMag)) {
                SensorManager.getOrientation(rotationMatrix, orientationAngles)
                emitOrientationFromMatrix(now, mode = "ACC+MAG")
            } else if (now - lastUiEmitMs >= UI_THROTTLE_MS) {
                lastUiEmitMs = now
                val norm = sqrt(
                    (values[0] * values[0] + values[1] * values[1] + values[2] * values[2]).toDouble()
                ).coerceAtLeast(0.001)
                val pitch = Math.toDegrees(atan2(-values[0].toDouble(), sqrt((values[1] * values[1] + values[2] * values[2]).toDouble()))).toFloat()
                val roll = Math.toDegrees(atan2(values[1].toDouble(), values[2].toDouble())).toFloat()
                val elev = Math.toDegrees(asin((-values[2] / norm).coerceIn(-1.0, 1.0))).toFloat()
                _state.update {
                    it.copy(
                        pitchDeg = pitch,
                        rollDeg = roll,
                        clinometerElevationDeg = elev
                    )
                }
            }
        }
    }

    private fun handleMagnetometer(values: FloatArray, now: Long) {
        System.arraycopy(values, 0, lastMag, 0, 3)
        hasMag = true

        val magnitudeUt = sqrt(
            (values[0] * values[0] + values[1] * values[1] + values[2] * values[2]).toDouble()
        ).toFloat()

        if (magBaselineUt == null) {
            magBaselineUt = magnitudeUt
        }
        val delta = magBaselineUt?.let { magnitudeUt - it }

        if (now - lastAuditMagMs >= AUDIT_THROTTLE_MS) {
            lastAuditMagMs = now
            LiveDataFlowMonitor.recordSensorSample("MANYETOMETRE", "µT Tarama")
        }

        if (rotationVectorSensor == null && hasAccel &&
            SensorManager.getRotationMatrix(rotationMatrix, null, lastAccel, lastMag)
        ) {
            SensorManager.getOrientation(rotationMatrix, orientationAngles)
            emitOrientationFromMatrix(now, mode = "ACC+MAG", magUt = magnitudeUt, magDelta = delta)
        } else if (now - lastUiEmitMs >= UI_THROTTLE_MS) {
            lastUiEmitMs = now
            _state.update {
                it.copy(
                    magneticFieldUt = magnitudeUt,
                    magneticBaselineUt = magBaselineUt,
                    magneticDeltaUt = delta
                )
            }
        }
    }

    private fun emitOrientationFromMatrix(
        now: Long,
        mode: String,
        magUt: Float? = null,
        magDelta: Float? = null
    ) {
        val rawAzDeg = GeoCore.normalizeDegrees(Math.toDegrees(orientationAngles[0].toDouble()))
        val smoothedMag = smoothAzimuth(rawAzDeg).toFloat()
        val trueAz = GeoCore.normalizeDegrees((smoothedMag + declinationDeg).toDouble()).toFloat()

        val pitchDeg = Math.toDegrees(orientationAngles[1].toDouble()).toFloat()
        val rollDeg = Math.toDegrees(orientationAngles[2].toDouble()).toFloat()
        val clinoElev = Math.toDegrees(
            asin((-rotationMatrix[8]).toDouble().coerceIn(-1.0, 1.0))
        ).toFloat()

        if (now - lastAuditCompassMs >= AUDIT_THROTTLE_MS) {
            lastAuditCompassMs = now
            LiveDataFlowMonitor.recordSensorSample("PUSULA", mode)
        }

        if (now - lastUiEmitMs < UI_THROTTLE_MS) return
        lastUiEmitMs = now

        _state.update { prev ->
            prev.copy(
                magneticHeadingDeg = smoothedMag,
                trueHeadingDeg = trueAz,
                declinationDeg = declinationDeg,
                wmmLocationApplied = wmmApplied,
                pitchDeg = pitchDeg,
                rollDeg = rollDeg,
                clinometerElevationDeg = clinoElev,
                magneticFieldUt = magUt ?: prev.magneticFieldUt,
                magneticBaselineUt = magBaselineUt ?: prev.magneticBaselineUt,
                magneticDeltaUt = magDelta ?: prev.magneticDeltaUt
            )
        }
    }

    private fun handlePressure(hpa: Float, now: Long) {
        if (hpa !in 300f..1100f) return

        val lastSaved = pressureHistory.lastOrNull()
        if (lastSaved == null || (now - lastSaved.timestampMs) >= BARO_HISTORY_SAMPLE_MS) {
            pressureHistory.addLast(PressureSample(now, hpa))
            val cutoff = now - BARO_WINDOW_MAX_MS
            while (pressureHistory.isNotEmpty() && pressureHistory.first().timestampMs < cutoff) {
                pressureHistory.removeFirst()
            }
        }

        if (now - lastAuditBaroMs >= BARO_AUDIT_THROTTLE_MS) {
            lastAuditBaroMs = now
            LiveDataFlowMonitor.recordSensorSample("BAROMETRE", "hPa Eğilim")
        }

        val oldest = pressureHistory.firstOrNull()
        val elapsedMs = if (oldest != null) now - oldest.timestampMs else 0L
        val elapsedMin = (elapsedMs / 60_000L).toInt()

        var delta3h: Float? = null
        var trend = BaroTrendStatus.COLLECTING

        if (oldest != null && elapsedMs >= BARO_MIN_TREND_MS) {
            val rawDelta = hpa - oldest.hpa
            val scaleTo3h = (BARO_TARGET_WINDOW_MS.toDouble() / elapsedMs.toDouble()).coerceAtMost(4.0)
            val projected3h = (rawDelta * scaleTo3h).toFloat()
            delta3h = if (elapsedMs >= BARO_TARGET_WINDOW_MS) rawDelta else projected3h

            trend = when {
                rawDelta <= -4.0f || (elapsedMs >= 30 * 60_000L && projected3h <= -4.5f) -> {
                    BaroTrendStatus.STORM_ALERT
                }
                delta3h <= -1.5f -> BaroTrendStatus.DETERIORATING
                delta3h >= 2.0f -> BaroTrendStatus.IMPROVING
                else -> BaroTrendStatus.STABLE
            }
        }

        val alt = SensorManager.getAltitude(seaLevelRefHpa, hpa)
        _state.update {
            it.copy(
                pressureHpa = hpa,
                seaLevelPressureHpa = seaLevelRefHpa,
                barometricAltitudeMeters = alt,
                pressureDelta3hHpa = delta3h,
                baroWindowMinutes = elapsedMin,
                baroTrend = trend
            )
        }
    }

    private fun handleStepCounter(totalBootSteps: Long) {
        val base = initialBootSteps
        if (base == null || totalBootSteps < base) {
            initialBootSteps = totalBootSteps
        }
        val session = (totalBootSteps - (initialBootSteps ?: totalBootSteps)).coerceAtLeast(0L)
        LiveDataFlowMonitor.recordSensorSample("ADIM_SAYAR", "Ölü Hesap")
        _state.update {
            it.copy(
                sessionSteps = session,
                strideLengthMeters = strideMeters,
                estimatedWalkedMeters = session * strideMeters
            )
        }
    }

    private fun smoothAzimuth(rawDeg: Double): Double {
        val rad = Math.toRadians(rawDeg)
        val s = sin(rad)
        val c = cos(rad)
        if (!hasInitialAzimuth) {
            smoothedSin = s
            smoothedCos = c
            hasInitialAzimuth = true
        } else {
            smoothedSin = smoothedSin * (1.0 - AZIMUTH_ALPHA) + s * AZIMUTH_ALPHA
            smoothedCos = smoothedCos * (1.0 - AZIMUTH_ALPHA) + c * AZIMUTH_ALPHA
        }
        if (abs(smoothedSin) < 1e-6 && abs(smoothedCos) < 1e-6) return rawDeg
        return GeoCore.normalizeDegrees(Math.toDegrees(atan2(smoothedSin, smoothedCos)))
    }

    companion object {
        private const val AZIMUTH_ALPHA = 0.20
        private const val UI_THROTTLE_MS = 66L
        private const val AUDIT_THROTTLE_MS = 1000L
        private const val BARO_AUDIT_THROTTLE_MS = 5000L
        private const val BARO_HISTORY_SAMPLE_MS = 60_000L
        private const val BARO_MIN_TREND_MS = 15 * 60_000L
        private const val BARO_TARGET_WINDOW_MS = 3 * 3600_000L
        private const val BARO_WINDOW_MAX_MS = (3.5 * 3600_000L).toLong()
    }
}
