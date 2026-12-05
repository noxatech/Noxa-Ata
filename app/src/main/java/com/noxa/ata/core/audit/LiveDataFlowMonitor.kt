package com.noxa.ata.core.audit

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update

data class SensorAuditStat(
    val name: String,
    val active: Boolean,
    val sampleCount: Long = 0L,
    val lastTimestampMs: Long = 0L,
    val modeLabel: String = ""
)

data class DiskWriteStat(
    val targetFile: String,
    val totalBytesWritten: Long = 0L,
    val writeOps: Long = 0L,
    val lastWriteMs: Long = 0L
)

data class AuditLogEntry(
    val timestampMs: Long,
    val category: String,
    val message: String
)

data class LiveFlowSnapshot(
    val diskWritesBlockedByTrainingMode: Boolean = false,
    val activeServices: Set<String> = emptySet(),
    val sensors: Map<String, SensorAuditStat> = emptyMap(),
    val diskWrites: Map<String, DiskWriteStat> = emptyMap(),
    val permissionReads: Map<String, Long> = emptyMap(),
    val recentEvents: List<AuditLogEntry> = emptyList(),
    val lastUpdatedMs: Long = 0L
) {
    val activeSensorCount: Int
        get() = sensors.values.count { it.active }

    val totalBytesWritten: Long
        get() = diskWrites.values.sumOf { it.totalBytesWritten }

    val totalSampleCount: Long
        get() = sensors.values.sumOf { it.sampleCount }
}

object LiveDataFlowMonitor {

    private const val MAX_EVENT_LOG = 60

    private val _snapshot = MutableStateFlow(LiveFlowSnapshot())
    val snapshot: StateFlow<LiveFlowSnapshot> = _snapshot.asStateFlow()

    fun setTrainingMode(enabled: Boolean) {
        val now = System.currentTimeMillis()
        _snapshot.update { state ->
            if (state.diskWritesBlockedByTrainingMode == enabled) return@update state
            state.copy(
                diskWritesBlockedByTrainingMode = enabled,
                recentEvents = appendEvent(
                    state.recentEvents,
                    AuditLogEntry(
                        timestampMs = now,
                        category = "OPSEC",
                        message = if (enabled) {
                            "EĞİTİM modu aktif: tüm disk yazımları engellendi"
                        } else {
                            "EĞİTİM modu kapatıldı: disk yazımı serbest"
                        }
                    )
                ),
                lastUpdatedMs = now
            )
        }
    }

    fun registerService(serviceName: String) {
        val now = System.currentTimeMillis()
        _snapshot.update { state ->
            if (serviceName in state.activeServices) return@update state
            state.copy(
                activeServices = state.activeServices + serviceName,
                recentEvents = appendEvent(
                    state.recentEvents,
                    AuditLogEntry(now, "SERVİS", "$serviceName başlatıldı")
                ),
                lastUpdatedMs = now
            )
        }
    }

    fun unregisterService(serviceName: String) {
        val now = System.currentTimeMillis()
        _snapshot.update { state ->
            if (serviceName !in state.activeServices) return@update state
            state.copy(
                activeServices = state.activeServices - serviceName,
                recentEvents = appendEvent(
                    state.recentEvents,
                    AuditLogEntry(now, "SERVİS", "$serviceName durduruldu")
                ),
                lastUpdatedMs = now
            )
        }
    }

    fun recordSensorSample(sensorName: String, modeLabel: String = "") {
        val now = System.currentTimeMillis()
        _snapshot.update { state ->
            val current = state.sensors[sensorName]
                ?: SensorAuditStat(name = sensorName, active = true, modeLabel = modeLabel)
            state.copy(
                sensors = state.sensors + (
                    sensorName to current.copy(
                        active = true,
                        sampleCount = current.sampleCount + 1L,
                        lastTimestampMs = now,
                        modeLabel = modeLabel.ifBlank { current.modeLabel }
                    )
                ),
                lastUpdatedMs = now
            )
        }
    }

    fun markSensorStopped(sensorName: String) {
        val now = System.currentTimeMillis()
        _snapshot.update { state ->
            val current = state.sensors[sensorName] ?: return@update state
            if (!current.active) return@update state
            state.copy(
                sensors = state.sensors + (sensorName to current.copy(active = false)),
                lastUpdatedMs = now
            )
        }
    }

    fun markAllSensorsStopped() {
        val now = System.currentTimeMillis()
        _snapshot.update { state ->
            state.copy(
                sensors = state.sensors.mapValues { (_, stat) -> stat.copy(active = false) },
                recentEvents = appendEvent(
                    state.recentEvents,
                    AuditLogEntry(now, "KILL", "Tüm sensör dinleyicileri durduruldu")
                ),
                lastUpdatedMs = now
            )
        }
    }

    /**
     * EĞİTİM modunda her türlü disk yazımını kilitler.
     * Normal modda yazılan baytı ve işlem sayısını şeffaf biçimde kaydeder.
     */
    fun approveAndRecordDiskWrite(targetFile: String, byteCount: Long): Boolean {
        val now = System.currentTimeMillis()
        if (_snapshot.value.diskWritesBlockedByTrainingMode) {
            _snapshot.update { state ->
                state.copy(
                    recentEvents = appendEvent(
                        state.recentEvents,
                        AuditLogEntry(now, "ENGEL", "EĞİTİM modu: $targetFile ($byteCount B) yazımı reddedildi")
                    ),
                    lastUpdatedMs = now
                )
            }
            return false
        }

        val safeBytes = byteCount.coerceAtLeast(0L)
        _snapshot.update { state ->
            val current = state.diskWrites[targetFile] ?: DiskWriteStat(targetFile = targetFile)
            state.copy(
                diskWrites = state.diskWrites + (
                    targetFile to current.copy(
                        totalBytesWritten = current.totalBytesWritten + safeBytes,
                        writeOps = current.writeOps + 1L,
                        lastWriteMs = now
                    )
                ),
                lastUpdatedMs = now
            )
        }
        return true
    }

    fun recordPermissionUse(permissionShortName: String) {
        val now = System.currentTimeMillis()
        _snapshot.update { state ->
            val count = (state.permissionReads[permissionShortName] ?: 0L) + 1L
            state.copy(
                permissionReads = state.permissionReads + (permissionShortName to count),
                lastUpdatedMs = now
            )
        }
    }

    fun logEvent(category: String, message: String) {
        val now = System.currentTimeMillis()
        _snapshot.update { state ->
            state.copy(
                recentEvents = appendEvent(state.recentEvents, AuditLogEntry(now, category, message)),
                lastUpdatedMs = now
            )
        }
    }

    fun clearAfterKillSwitch() {
        val now = System.currentTimeMillis()
        _snapshot.update { state ->
            state.copy(
                activeServices = emptySet(),
                sensors = state.sensors.mapValues { (_, stat) -> stat.copy(active = false) },
                recentEvents = appendEvent(
                    state.recentEvents,
                    AuditLogEntry(now, "KILL", "Master Kill Switch: tüm servis ve sensörler kapatıldı")
                ),
                lastUpdatedMs = now
            )
        }
    }

    fun resetCounters() {
        val now = System.currentTimeMillis()
        _snapshot.update { state ->
            LiveFlowSnapshot(
                diskWritesBlockedByTrainingMode = state.diskWritesBlockedByTrainingMode,
                activeServices = state.activeServices,
                recentEvents = listOf(AuditLogEntry(now, "DENETİM", "Oturum sayaçları sıfırlandı")),
                lastUpdatedMs = now
            )
        }
    }

    private fun appendEvent(
        existing: List<AuditLogEntry>,
        entry: AuditLogEntry
    ): List<AuditLogEntry> {
        val combined = listOf(entry) + existing
        return if (combined.size > MAX_EVENT_LOG) combined.take(MAX_EVENT_LOG) else combined
    }
}
