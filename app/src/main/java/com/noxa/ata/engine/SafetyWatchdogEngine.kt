package com.noxa.ata.engine

import android.content.Context
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import com.noxa.ata.core.audit.LiveDataFlowMonitor
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlin.math.abs
import kotlin.math.sqrt

data class SafetyWatchdogSnapshot(
    val deadManArmed: Boolean = false,
    val deadManRemainingSec: Int = 0,
    val impactDetectionArmed: Boolean = false,
    val peakRecordedG: Float = 1.0f,
    val alarmCountdownActive: Boolean = false,
    val alarmCountdownSec: Int = 0,
    val alarmReason: String? = null
)

class SafetyWatchdogEngine(
    context: Context,
    private val onEmergencyTriggered: (reason: String) -> Unit
) {
    private val appContext = context.applicationContext
    private val sensorManager = appContext.getSystemService(Context.SENSOR_SERVICE) as? SensorManager
    private val accelerometer = sensorManager?.getDefaultSensor(Sensor.TYPE_ACCELEROMETER)
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private val _state = MutableStateFlow(SafetyWatchdogSnapshot())
    val state: StateFlow<SafetyWatchdogSnapshot> = _state.asStateFlow()

    private var deadManJob: Job? = null
    private var countdownJob: Job? = null
    private var lastSignificantMotionMs = System.currentTimeMillis()
    private var impactDetectedAtMs = 0L

    private val accelerometerListener = object : SensorEventListener {
        override fun onSensorChanged(event: SensorEvent) {
            val g = sqrt(
                (event.values[0] * event.values[0] +
                    event.values[1] * event.values[1] +
                    event.values[2] * event.values[2]).toDouble()
            ).toFloat() / SensorManager.GRAVITY_EARTH

            val now = System.currentTimeMillis()
            if (g > _state.value.peakRecordedG) _state.update { it.copy(peakRecordedG = g) }
            if (abs(g - 1.0f) > 0.35f) lastSignificantMotionMs = now

            if (g >= 3.8f && impactDetectedAtMs == 0L && !_state.value.alarmCountdownActive) {
                impactDetectedAtMs = now
                LiveDataFlowMonitor.logEvent("OPSEC", "Sert darbe algılandı (${"%.1f".format(g)}G) — hareketsizlik izleniyor")
                scope.launch {
                    delay(15_000L)
                    if (impactDetectedAtMs == now && System.currentTimeMillis() - lastSignificantMotionMs >= 12_000L) {
                        startAlarmCountdown("Sert darbe sonrası hareketsizlik algılandı.", 30)
                    }
                    if (impactDetectedAtMs == now) impactDetectedAtMs = 0L
                }
            }
        }

        override fun onAccuracyChanged(sensor: Sensor?, accuracy: Int) = Unit
    }

    fun armDeadMan(minutes: Int) {
        disarmDeadMan()
        val totalSeconds = minutes.coerceIn(5, 1440) * 60
        _state.update { it.copy(deadManArmed = true, deadManRemainingSec = totalSeconds) }
        LiveDataFlowMonitor.logEvent("OPSEC", "Ölü Adam Anahtarı kuruldu ($minutes dk)")
        deadManJob = scope.launch {
            var remaining = totalSeconds
            while (isActive && remaining > 0) {
                delay(1_000L)
                remaining--
                _state.update { it.copy(deadManRemainingSec = remaining) }
            }
            if (isActive && remaining <= 0) {
                _state.update { it.copy(deadManArmed = false, deadManRemainingSec = 0) }
                startAlarmCountdown("Ölü Adam Anahtarı süresi doldu — onay verilmedi.", 30)
            }
        }
    }

    fun checkInAndResetDeadMan(minutes: Int) {
        if (_state.value.alarmCountdownActive) cancelAlarmCountdown()
        armDeadMan(minutes)
    }

    fun disarmDeadMan() {
        deadManJob?.cancel()
        deadManJob = null
        _state.update { it.copy(deadManArmed = false, deadManRemainingSec = 0) }
    }

    fun setImpactDetection(enabled: Boolean): Boolean {
        val manager = sensorManager ?: return false
        val sensor = accelerometer ?: return false
        if (enabled) {
            manager.unregisterListener(accelerometerListener)
            val registered = manager.registerListener(
                accelerometerListener,
                sensor,
                SensorManager.SENSOR_DELAY_GAME
            )
            _state.update { it.copy(impactDetectionArmed = registered, peakRecordedG = 1.0f) }
            if (registered) LiveDataFlowMonitor.logEvent("OPSEC", "Darbe algılama açıldı")
            return registered
        }
        manager.unregisterListener(accelerometerListener)
        impactDetectedAtMs = 0L
        _state.update { it.copy(impactDetectionArmed = false) }
        LiveDataFlowMonitor.logEvent("OPSEC", "Darbe algılama kapatıldı")
        return true
    }

    fun cancelAlarmCountdown() {
        countdownJob?.cancel()
        countdownJob = null
        impactDetectedAtMs = 0L
        _state.update {
            it.copy(alarmCountdownActive = false, alarmCountdownSec = 0, alarmReason = null)
        }
        LiveDataFlowMonitor.logEvent("OPSEC", "Acil geri sayım kullanıcı tarafından iptal edildi")
    }

    fun stopAll() {
        disarmDeadMan()
        setImpactDetection(false)
        cancelAlarmCountdown()
    }

    private fun startAlarmCountdown(reason: String, seconds: Int) {
        countdownJob?.cancel()
        _state.update {
            it.copy(alarmCountdownActive = true, alarmCountdownSec = seconds, alarmReason = reason)
        }
        countdownJob = scope.launch {
            var remaining = seconds
            while (isActive && remaining > 0) {
                delay(1_000L)
                remaining--
                _state.update { it.copy(alarmCountdownSec = remaining) }
            }
            if (isActive && remaining <= 0) {
                _state.update { it.copy(alarmCountdownActive = false, alarmCountdownSec = 0) }
                onEmergencyTriggered(reason)
            }
        }
    }
}
