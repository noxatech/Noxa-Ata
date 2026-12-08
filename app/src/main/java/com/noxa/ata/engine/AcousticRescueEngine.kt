package com.noxa.ata.engine

import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioTrack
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
import kotlin.math.PI
import kotlin.math.sin

enum class SirenMode(val label: String) {
    OFF("Kapalı"),
    RESCUE_SWEEP("Kurtarma Sireni (2.8–3.8 kHz)"),
    SOS_WHISTLE("Uluslararası SOS Düdük (3.2 kHz)")
}

data class AcousticRescueSnapshot(
    val sirenMode: SirenMode = SirenMode.OFF,
    val lightningWaitingForThunder: Boolean = false,
    val lightningFlashTimestampMs: Long = 0L,
    val lastStormDistanceMeters: Double? = null,
    val lastStormElapsedSec: Double? = null,
    val stormTrendNote: String? = null
)

class AcousticRescueEngine {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private var sirenJob: Job? = null
    private val _state = MutableStateFlow(AcousticRescueSnapshot())
    val state: StateFlow<AcousticRescueSnapshot> = _state.asStateFlow()

    fun startSiren(mode: SirenMode) {
        stopSiren()
        if (mode == SirenMode.OFF) return
        _state.update { it.copy(sirenMode = mode) }
        LiveDataFlowMonitor.logEvent("COMINT", "Akustik kurtarma yayını başladı: ${mode.label}")

        sirenJob = scope.launch {
            val sampleRate = 22050
            val minBuffer = AudioTrack.getMinBufferSize(
                sampleRate,
                AudioFormat.CHANNEL_OUT_MONO,
                AudioFormat.ENCODING_PCM_16BIT
            ).coerceAtLeast(sampleRate / 2)
            val track = runCatching {
                AudioTrack.Builder()
                    .setAudioAttributes(
                        AudioAttributes.Builder()
                            .setUsage(AudioAttributes.USAGE_ALARM)
                            .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
                            .build()
                    )
                    .setAudioFormat(
                        AudioFormat.Builder()
                            .setEncoding(AudioFormat.ENCODING_PCM_16BIT)
                            .setSampleRate(sampleRate)
                            .setChannelMask(AudioFormat.CHANNEL_OUT_MONO)
                            .build()
                    )
                    .setBufferSizeInBytes(minBuffer)
                    .setTransferMode(AudioTrack.MODE_STREAM)
                    .build()
                }
            }.getOrNull()

            if (track == null) {
                _state.update { it.copy(sirenMode = SirenMode.OFF) }
                LiveDataFlowMonitor.logEvent("HATA", "Akustik siren için AudioTrack oluşturulamadı")
                return@launch
            }

            try {
                track.play()
                when (mode) {
                    SirenMode.RESCUE_SWEEP -> {
                        val chunkSamples = sampleRate / 10
                        val pcm = ShortArray(chunkSamples)
                        var phase = 0.0
                        var step = 0
                        while (isActive) {
                            val frequency = 2800.0 + ((step % 10) * 100.0)
                            val increment = 2.0 * PI * frequency / sampleRate
                            for (i in 0 until chunkSamples) {
                                pcm[i] = (sin(phase) * Short.MAX_VALUE * 0.35).toInt().toShort()
                                phase += increment
                            }
                            track.write(pcm, 0, pcm.size)
                            step++
                        }
                    }
                    SirenMode.SOS_WHISTLE -> {
                        val pattern = listOf(220, 220, 220, 660, 660, 660, 220, 220, 220)
                        val shortTone = generateTone(sampleRate, 3200.0, 220)
                        val longTone = generateTone(sampleRate, 3200.0, 660)
                        val silence = ShortArray((sampleRate * 0.22).toInt())
                        while (isActive) {
                            pattern.forEachIndexed { index, duration ->
                                if (!isActive) return@forEachIndexed
                                val tone = if (duration >= 500) longTone else shortTone
                                track.write(tone, 0, tone.size)
                                track.write(silence, 0, silence.size)
                                if (index == 2 || index == 5) track.write(silence, 0, silence.size)
                            }
                            delay(1500L)
                        }
                    }
                    SirenMode.OFF -> Unit
                }
            } finally {
                runCatching {
                    track.pause()
                    track.flush()
                    track.release()
                }
                _state.update { it.copy(sirenMode = SirenMode.OFF) }
            }
        }
    }

    fun stopSiren() {
        sirenJob?.cancel()
        sirenJob = null
        if (_state.value.sirenMode != SirenMode.OFF) {
            LiveDataFlowMonitor.logEvent("COMINT", "Akustik kurtarma sireni durduruldu")
        }
        _state.update { it.copy(sirenMode = SirenMode.OFF) }
    }

    fun markLightningFlash() {
        _state.update {
            it.copy(lightningWaitingForThunder = true, lightningFlashTimestampMs = System.currentTimeMillis())
        }
    }

    fun markThunderHeard(ambientTempC: Double = 10.0) {
        val previous = _state.value
        if (!previous.lightningWaitingForThunder || previous.lightningFlashTimestampMs <= 0L) return
        val elapsedSeconds = ((System.currentTimeMillis() - previous.lightningFlashTimestampMs) / 1000.0)
            .coerceAtLeast(0.1)
        val soundSpeed = 331.3 + 0.606 * ambientTempC.coerceIn(-40.0, 50.0)
        val distanceMeters = elapsedSeconds * soundSpeed
        val previousDistance = previous.lastStormDistanceMeters
        val trendNote = when {
            distanceMeters < 3000.0 -> "Yakın fırtına: güvenli kapalı alan arayın."
            previousDistance != null && distanceMeters < previousDistance - 300.0 -> "Fırtına yaklaşıyor."
            previousDistance != null && distanceMeters > previousDistance + 300.0 -> "Fırtına uzaklaşıyor."
            else -> "Mesafe ölçüldü; çevre koşullarını izleyin."
        }
        _state.update {
            it.copy(
                lightningWaitingForThunder = false,
                lastStormDistanceMeters = distanceMeters,
                lastStormElapsedSec = elapsedSeconds,
                stormTrendNote = trendNote
            )
        }
    }

    private fun generateTone(sampleRate: Int, frequencyHz: Double, durationMs: Int): ShortArray {
        val count = ((sampleRate * durationMs) / 1000.0).toInt()
        val output = ShortArray(count)
        val increment = 2.0 * PI * frequencyHz / sampleRate
        var phase = 0.0
        for (i in 0 until count) {
            output[i] = (sin(phase) * Short.MAX_VALUE * 0.35).toInt().toShort()
            phase += increment
        }
        return output
    }
}
