package com.noxa.ata.engine

import android.Manifest
import android.annotation.SuppressLint
import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import android.telephony.CellIdentityGsm
import android.telephony.CellIdentityLte
import android.telephony.CellIdentityNr
import android.telephony.CellIdentityWcdma
import android.telephony.CellInfo
import android.telephony.CellInfoGsm
import android.telephony.CellInfoLte
import android.telephony.CellInfoNr
import android.telephony.CellInfoWcdma
import android.telephony.CellSignalStrengthNr
import android.telephony.SubscriptionManager
import android.telephony.TelephonyManager
import androidx.core.content.ContextCompat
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
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.serialization.Serializable
import kotlin.coroutines.resume

@Serializable
enum class RadioAccessTech(val label: String, val rank: Int) {
    NR_5G("5G NR", 5),
    LTE_4G("4G LTE", 4),
    WCDMA_3G("3G WCDMA", 3),
    GSM_2G("2G GSM", 2),
    UNKNOWN("Bilinmiyor", 0)
}

@Serializable
data class CellTowerObservation(
    val simSlotIndex: Int,
    val subscriptionId: Int,
    val carrierName: String,
    val rat: RadioAccessTech,
    val isRegistered: Boolean,
    val mcc: String,
    val mnc: String,
    val tacOrLac: Int?,
    val cellId: Long?,
    val pciOrPsc: Int?,
    val arfcn: Int?,
    val signalDbm: Int?,
    val rsrqDb: Int?,
    val sinrDb: Int?,
    val weakSignal: Boolean,
    val timestampMs: Long
)

@Serializable
data class SigintAnomaly(
    val timestampMs: Long,
    val simSlotIndex: Int,
    val code: String,
    val title: String,
    val detail: String,
    val confidenceLabel: String = "Düşük Güvenilirlik (Sezgisel)"
)

data class TelemetryCellSnapshot(
    val isRunning: Boolean = false,
    val permissionMissing: Boolean = false,
    val lastPollMs: Long = 0L,
    val pollIntervalSec: Int = 30,
    val servingCells: List<CellTowerObservation> = emptyList(),
    val neighborCount: Int = 0,
    val knownTowerCount: Int = 0,
    val simBaselineSignatures: List<String> = emptyList(),
    val simSwapAlert: String? = null,
    val anomalies: List<SigintAnomaly> = emptyList(),
    val lastError: String? = null
)

private data class SimHistoryState(
    val lastRat: RadioAccessTech? = null,
    val lastTac: Int? = null,
    val lastCellId: Long? = null,
    val lastSignalDbm: Int? = null,
    val rapidSwitchTimestamps: ArrayDeque<Long> = ArrayDeque()
)

class TelemetryCellEngine(context: Context) {

    private val appContext = context.applicationContext
    private val telephonyManager =
        appContext.getSystemService(Context.TELEPHONY_SERVICE) as? TelephonyManager
    private val subscriptionManager =
        appContext.getSystemService(Context.TELEPHONY_SUBSCRIPTION_SERVICE) as? SubscriptionManager
    private val mainExecutor = ContextCompat.getMainExecutor(appContext)
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)

    private val _state = MutableStateFlow(TelemetryCellSnapshot())
    val state: StateFlow<TelemetryCellSnapshot> = _state.asStateFlow()

    private var pollJob: Job? = null
    @Volatile private var intervalSec = 30
    @Volatile private var weakSignalDbm = -110
    @Volatile private var anomalySensitivity = 2

    private val perSimHistory = mutableMapOf<Int, SimHistoryState>()
    private val seenTowerKeys = linkedSetOf<String>()
    private var baselineSimSet: Set<String>? = null

    fun start(
        intervalSec: Int,
        weakSignalDbm: Int,
        anomalySensitivity: Int
    ) {
        this.intervalSec = intervalSec.coerceIn(15, 600)
        this.weakSignalDbm = weakSignalDbm.coerceIn(-140, -60)
        this.anomalySensitivity = anomalySensitivity.coerceIn(1, 3)

        if (!hasRequiredPermissions()) {
            _state.update {
                it.copy(
                    isRunning = false,
                    permissionMissing = true,
                    lastError = "ACCESS_FINE_LOCATION ve READ_PHONE_STATE izinleri gerekli"
                )
            }
            return
        }

        pollJob?.cancel()
        _state.update {
            it.copy(
                isRunning = true,
                permissionMissing = false,
                pollIntervalSec = this.intervalSec,
                lastError = null
            )
        }
        LiveDataFlowMonitor.logEvent("SIGINT", "Çift SIM hücre telemetrisi başlatıldı (${this.intervalSec}sn)")

        pollJob = scope.launch {
            while (isActive) {
                pollOnceInternal()
                delay(this@TelemetryCellEngine.intervalSec * 1000L)
            }
        }
    }

    fun updateConfig(
        intervalSec: Int,
        weakSignalDbm: Int,
        anomalySensitivity: Int
    ) {
        val changedInterval = this.intervalSec != intervalSec
        this.intervalSec = intervalSec.coerceIn(15, 600)
        this.weakSignalDbm = weakSignalDbm.coerceIn(-140, -60)
        this.anomalySensitivity = anomalySensitivity.coerceIn(1, 3)

        if (_state.value.isRunning && changedInterval) {
            start(this.intervalSec, this.weakSignalDbm, this.anomalySensitivity)
        }
    }

    fun pollNow() {
        if (!hasRequiredPermissions()) {
            _state.update {
                it.copy(
                    permissionMissing = true,
                    lastError = "Konum ve Telefon durumu izni eksik"
                )
            }
            return
        }
        scope.launch {
            pollOnceInternal()
        }
    }

    fun clearAnomalies() {
        _state.update { it.copy(anomalies = emptyList(), simSwapAlert = null) }
    }

    fun lockCurrentSimBaseline() {
        if (!hasRequiredPermissions()) return
        val current = readSimSignatures()
        baselineSimSet = current.toSet()
        _state.update {
            it.copy(
                simBaselineSignatures = current,
                simSwapAlert = null
            )
        }
        LiveDataFlowMonitor.logEvent("OPSEC", "Aktif SIM abonelik imzası referans alındı (${current.size} SIM)")
    }

    fun stop() {
        pollJob?.cancel()
        pollJob = null
        LiveDataFlowMonitor.markSensorStopped("CELL_SIGINT")
        if (_state.value.isRunning) {
            LiveDataFlowMonitor.logEvent("SIGINT", "Hücre telemetrisi durduruldu")
        }
        _state.update { it.copy(isRunning = false) }
    }

    @SuppressLint("MissingPermission")
    private suspend fun pollOnceInternal() {
        val baseTm = telephonyManager
        if (baseTm == null) {
            _state.update { it.copy(lastError = "TelephonyManager bulunamadı") }
            return
        }

        LiveDataFlowMonitor.recordPermissionUse("READ_PHONE_STATE")
        LiveDataFlowMonitor.recordPermissionUse("ACCESS_FINE_LOCATION")

        checkSimSubscriptionIntegrity()

        val activeSubs = runCatching {
            subscriptionManager?.activeSubscriptionInfoList.orEmpty()
        }.getOrDefault(emptyList())

        val now = System.currentTimeMillis()
        val servingResults = mutableListOf<CellTowerObservation>()
        var totalNeighbors = 0
        val newAnomalies = mutableListOf<SigintAnomaly>()

        if (activeSubs.isEmpty()) {
            val cells = readAllCellInfoSafe(baseTm)
            val parsed = cells.mapNotNull { cell ->
                parseCellInfo(
                    cell = cell,
                    simSlotIndex = 0,
                    subscriptionId = SubscriptionManager.INVALID_SUBSCRIPTION_ID,
                    carrierName = baseTm.networkOperatorName.orEmpty().ifBlank { "Operatör Yok" },
                    now = now
                )
            }
            val registered = parsed.filter { it.isRegistered }
            servingResults.addAll(registered)
            totalNeighbors += (parsed.size - registered.size).coerceAtLeast(0)
            registered.firstOrNull()?.let { primary ->
                newAnomalies.addAll(evaluateHeuristics(primary, now))
            }
        } else {
            activeSubs.sortedBy { it.simSlotIndex }.forEach { subInfo ->
                val subTm = runCatching {
                    baseTm.createForSubscriptionId(subInfo.subscriptionId)
                }.getOrDefault(baseTm)

                val carrier = subInfo.carrierName?.toString().orEmpty()
                    .ifBlank { subTm.networkOperatorName.orEmpty() }
                    .ifBlank { "SIM ${subInfo.simSlotIndex + 1}" }

                val cells = readAllCellInfoSafe(subTm).ifEmpty { readAllCellInfoSafe(baseTm) }
                val parsed = cells.mapNotNull { cell ->
                    parseCellInfo(
                        cell = cell,
                        simSlotIndex = subInfo.simSlotIndex,
                        subscriptionId = subInfo.subscriptionId,
                        carrierName = carrier,
                        now = now
                    )
                }

                val subMcc = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                    subInfo.mccString
                } else {
                    @Suppress("DEPRECATION")
                    subInfo.mcc.takeIf { it > 0 }?.toString()
                }
                val subMnc = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                    subInfo.mncString
                } else {
                    @Suppress("DEPRECATION")
                    subInfo.mnc.takeIf { it > 0 }?.toString()
                }

                val registeredAll = parsed.filter { it.isRegistered }
                val matched = registeredAll.filter { obs ->
                    (subMcc.isNullOrBlank() || obs.mcc == subMcc) &&
                        (subMnc.isNullOrBlank() || obs.mnc == subMnc)
                }
                val primary = matched.firstOrNull()
                    ?: registeredAll.getOrNull(subInfo.simSlotIndex)
                    ?: registeredAll.firstOrNull()

                if (primary != null) {
                    servingResults.add(primary)
                    newAnomalies.addAll(evaluateHeuristics(primary, now))
                } else if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                    val fallbackDbm = runCatching {
                        subTm.signalStrength?.cellSignalStrengths?.firstOrNull()?.dbm
                    }.getOrNull()?.let { sanitizeSignalDbm(it) }
                    if (fallbackDbm != null) {
                        servingResults.add(
                            CellTowerObservation(
                                simSlotIndex = subInfo.simSlotIndex,
                                subscriptionId = subInfo.subscriptionId,
                                carrierName = carrier,
                                rat = resolveRatFromDataType(subTm.dataNetworkType),
                                isRegistered = true,
                                mcc = subMcc ?: "--",
                                mnc = subMnc ?: "--",
                                tacOrLac = null,
                                cellId = null,
                                pciOrPsc = null,
                                arfcn = null,
                                signalDbm = fallbackDbm,
                                rsrqDb = null,
                                sinrDb = null,
                                weakSignal = fallbackDbm <= weakSignalDbm,
                                timestampMs = now
                            )
                        )
                    }
                }
                totalNeighbors += (parsed.size - registeredAll.size).coerceAtLeast(0)
            }
        }

        LiveDataFlowMonitor.recordSensorSample(
            "CELL_SIGINT",
            "SIM:${servingResults.size} | Komşu:$totalNeighbors"
        )

        _state.update { prev ->
            val combinedAnomalies = (newAnomalies + prev.anomalies).take(MAX_ANOMALY_HISTORY)
            prev.copy(
                lastPollMs = now,
                servingCells = servingResults,
                neighborCount = totalNeighbors,
                knownTowerCount = seenTowerKeys.size,
                anomalies = combinedAnomalies,
                lastError = null
            )
        }
    }

    @SuppressLint("MissingPermission")
    private suspend fun readAllCellInfoSafe(tm: TelephonyManager): List<CellInfo> {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            val fresh = withTimeoutOrNull(1500L) {
                suspendCancellableCoroutine<List<CellInfo>> { cont ->
                    runCatching {
                        tm.requestCellInfoUpdate(
                            mainExecutor,
                            object : TelephonyManager.CellInfoCallback() {
                                override fun onCellInfo(cellInfo: MutableList<CellInfo>) {
                                    if (cont.isActive) cont.resume(cellInfo.toList())
                                }

                                override fun onError(errorCode: Int, detail: Throwable?) {
                                    if (cont.isActive) cont.resume(emptyList())
                                }
                            }
                        )
                    }.onFailure {
                        if (cont.isActive) cont.resume(emptyList())
                    }
                }
            }
            if (!fresh.isNullOrEmpty()) return fresh
        }
        return runCatching { tm.allCellInfo.orEmpty() }.getOrDefault(emptyList())
    }

    @SuppressLint("MissingPermission")
    private fun readSimSignatures(): List<String> {
        val subs = runCatching {
            subscriptionManager?.activeSubscriptionInfoList.orEmpty()
        }.getOrDefault(emptyList())
        return subs.sortedBy { it.simSlotIndex }.map { info ->
            val carrier = info.carrierName?.toString().orEmpty().ifBlank { "UNK" }
            "S${info.simSlotIndex}:SUB${info.subscriptionId}:$carrier"
        }
    }

    private fun checkSimSubscriptionIntegrity() {
        val current = readSimSignatures()
        val currentSet = current.toSet()
        val baseline = baselineSimSet
        if (baseline == null) {
            baselineSimSet = currentSet
            _state.update { it.copy(simBaselineSignatures = current) }
            return
        }
        if (currentSet != baseline) {
            val alert = "SIM abonelik kümesi değişti! Önceki: ${baseline.joinToString()} -> Güncel: ${current.joinToString()}"
            LiveDataFlowMonitor.logEvent("OPSEC", alert)
            _state.update {
                it.copy(
                    simBaselineSignatures = current,
                    simSwapAlert = alert
                )
            }
            baselineSimSet = currentSet
        }
    }

    private fun parseCellInfo(
        cell: CellInfo,
        simSlotIndex: Int,
        subscriptionId: Int,
        carrierName: String,
        now: Long
    ): CellTowerObservation? {
        return when {
            Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q && cell is CellInfoNr -> {
                val id = cell.cellIdentity as? CellIdentityNr ?: return null
                val ss = cell.cellSignalStrength as? CellSignalStrengthNr
                val dbm = sanitizeSignalDbm(ss?.ssRsrp ?: ss?.dbm)
                CellTowerObservation(
                    simSlotIndex = simSlotIndex,
                    subscriptionId = subscriptionId,
                    carrierName = carrierName,
                    rat = RadioAccessTech.NR_5G,
                    isRegistered = cell.isRegistered,
                    mcc = id.mccString ?: "--",
                    mnc = id.mncString ?: "--",
                    tacOrLac = sanitizeInt(id.tac),
                    cellId = sanitizeLong(id.nci),
                    pciOrPsc = sanitizeInt(id.pci),
                    arfcn = sanitizeInt(id.nrarfcn),
                    signalDbm = dbm,
                    rsrqDb = sanitizeInt(ss?.ssRsrq),
                    sinrDb = sanitizeInt(ss?.ssSinr),
                    weakSignal = dbm != null && dbm <= weakSignalDbm,
                    timestampMs = now
                )
            }

            cell is CellInfoLte -> {
                val id: CellIdentityLte = cell.cellIdentity
                val ss = cell.cellSignalStrength
                val dbm = sanitizeSignalDbm(ss.rsrp.takeIf { it != Int.MAX_VALUE } ?: ss.dbm)
                val mcc = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                    id.mccString ?: "--"
                } else {
                    @Suppress("DEPRECATION")
                    sanitizeInt(id.mcc)?.toString() ?: "--"
                }
                val mnc = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                    id.mncString ?: "--"
                } else {
                    @Suppress("DEPRECATION")
                    sanitizeInt(id.mnc)?.toString() ?: "--"
                }
                CellTowerObservation(
                    simSlotIndex = simSlotIndex,
                    subscriptionId = subscriptionId,
                    carrierName = carrierName,
                    rat = RadioAccessTech.LTE_4G,
                    isRegistered = cell.isRegistered,
                    mcc = mcc,
                    mnc = mnc,
                    tacOrLac = sanitizeInt(id.tac),
                    cellId = sanitizeInt(id.ci)?.toLong(),
                    pciOrPsc = sanitizeInt(id.pci),
                    arfcn = sanitizeInt(id.earfcn),
                    signalDbm = dbm,
                    rsrqDb = sanitizeInt(ss.rsrq),
                    sinrDb = sanitizeInt(ss.rssnr),
                    weakSignal = dbm != null && dbm <= weakSignalDbm,
                    timestampMs = now
                )
            }

            cell is CellInfoWcdma -> {
                val id: CellIdentityWcdma = cell.cellIdentity
                val ss = cell.cellSignalStrength
                val dbm = sanitizeSignalDbm(ss.dbm)
                val mcc = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                    id.mccString ?: "--"
                } else {
                    @Suppress("DEPRECATION")
                    sanitizeInt(id.mcc)?.toString() ?: "--"
                }
                val mnc = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                    id.mncString ?: "--"
                } else {
                    @Suppress("DEPRECATION")
                    sanitizeInt(id.mnc)?.toString() ?: "--"
                }
                CellTowerObservation(
                    simSlotIndex = simSlotIndex,
                    subscriptionId = subscriptionId,
                    carrierName = carrierName,
                    rat = RadioAccessTech.WCDMA_3G,
                    isRegistered = cell.isRegistered,
                    mcc = mcc,
                    mnc = mnc,
                    tacOrLac = sanitizeInt(id.lac),
                    cellId = sanitizeInt(id.cid)?.toLong(),
                    pciOrPsc = sanitizeInt(id.psc),
                    arfcn = sanitizeInt(id.uarfcn),
                    signalDbm = dbm,
                    rsrqDb = null,
                    sinrDb = null,
                    weakSignal = dbm != null && dbm <= weakSignalDbm,
                    timestampMs = now
                )
            }

            cell is CellInfoGsm -> {
                val id: CellIdentityGsm = cell.cellIdentity
                val ss = cell.cellSignalStrength
                val dbm = sanitizeSignalDbm(ss.dbm)
                val mcc = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                    id.mccString ?: "--"
                } else {
                    @Suppress("DEPRECATION")
                    sanitizeInt(id.mcc)?.toString() ?: "--"
                }
                val mnc = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                    id.mncString ?: "--"
                } else {
                    @Suppress("DEPRECATION")
                    sanitizeInt(id.mnc)?.toString() ?: "--"
                }
                CellTowerObservation(
                    simSlotIndex = simSlotIndex,
                    subscriptionId = subscriptionId,
                    carrierName = carrierName,
                    rat = RadioAccessTech.GSM_2G,
                    isRegistered = cell.isRegistered,
                    mcc = mcc,
                    mnc = mnc,
                    tacOrLac = sanitizeInt(id.lac),
                    cellId = sanitizeInt(id.cid)?.toLong(),
                    pciOrPsc = sanitizeInt(id.bsic),
                    arfcn = sanitizeInt(id.arfcn),
                    signalDbm = dbm,
                    rsrqDb = null,
                    sinrDb = null,
                    weakSignal = dbm != null && dbm <= weakSignalDbm,
                    timestampMs = now
                )
            }

            else -> null
        }
    }

    private fun evaluateHeuristics(obs: CellTowerObservation, now: Long): List<SigintAnomaly> {
        val alerts = mutableListOf<SigintAnomaly>()
        val towerKey = "${obs.mcc}-${obs.mnc}-${obs.rat.name}-${obs.tacOrLac}-${obs.cellId}"
        val isNewTower = seenTowerKeys.add(towerKey)
        if (seenTowerKeys.size > MAX_SEEN_TOWERS) {
            val first = seenTowerKeys.firstOrNull()
            if (first != null) seenTowerKeys.remove(first)
        }

        val prev = perSimHistory[obs.simSlotIndex] ?: SimHistoryState()

        if (prev.lastRat != null &&
            prev.lastRat.rank >= RadioAccessTech.LTE_4G.rank &&
            obs.rat == RadioAccessTech.GSM_2G
        ) {
            alerts += SigintAnomaly(
                timestampMs = now,
                simSlotIndex = obs.simSlotIndex,
                code = "RAT_DOWNGRADE_2G",
                title = "SIM ${obs.simSlotIndex + 1}: ${prev.lastRat.label} -> 2G GSM Düşüşü",
                detail = "Ani 2G düşüşü tespit edildi (CID:${obs.cellId ?: "--"}, LAC:${obs.tacOrLac ?: "--"}, ${obs.signalDbm ?: "--"} dBm)."
            )
        }

        val jumpThresholdDb = when (anomalySensitivity) {
            3 -> 16
            2 -> 22
            else -> 28
        }
        if (isNewTower &&
            prev.lastSignalDbm != null &&
            obs.signalDbm != null &&
            obs.signalDbm >= -75 &&
            (obs.signalDbm - prev.lastSignalDbm) >= jumpThresholdDb
        ) {
            alerts += SigintAnomaly(
                timestampMs = now,
                simSlotIndex = obs.simSlotIndex,
                code = "SIGNAL_SPIKE_NEW_CELL",
                title = "SIM ${obs.simSlotIndex + 1}: Yeni Hücrede Ani Sinyal Sıçraması",
                detail = "Önceki ${prev.lastSignalDbm} dBm -> Yeni ${obs.signalDbm} dBm (+${obs.signalDbm - prev.lastSignalDbm} dB), CID:${obs.cellId ?: "--"}."
            )
        }

        val switches = prev.rapidSwitchTimestamps
        val cellChanged = prev.lastCellId != null && obs.cellId != null && prev.lastCellId != obs.cellId
        val tacChanged = prev.lastTac != null && obs.tacOrLac != null && prev.lastTac != obs.tacOrLac
        if (cellChanged && tacChanged) {
            switches.addLast(now)
            val windowMs = 10 * 60_000L
            while (switches.isNotEmpty() && (now - switches.first()) > windowMs) {
                switches.removeFirst()
            }
            val switchLimit = when (anomalySensitivity) {
                3 -> 2
                2 -> 3
                else -> 4
            }
            if (switches.size >= switchLimit) {
                alerts += SigintAnomaly(
                    timestampMs = now,
                    simSlotIndex = obs.simSlotIndex,
                    code = "TAC_CELL_CHURN",
                    title = "SIM ${obs.simSlotIndex + 1}: Sık TAC/LAC Değişimi (${switches.size}x / 10dk)",
                    detail = "Kısa sürede birden fazla alan kodu geçişi izlendi (Son TAC/LAC: ${obs.tacOrLac ?: "--"})."
                )
            }
        }

        perSimHistory[obs.simSlotIndex] = prev.copy(
            lastRat = obs.rat,
            lastTac = obs.tacOrLac ?: prev.lastTac,
            lastCellId = obs.cellId ?: prev.lastCellId,
            lastSignalDbm = obs.signalDbm ?: prev.lastSignalDbm
        )

        alerts.forEach { anomaly ->
            LiveDataFlowMonitor.logEvent("SIGINT", "${anomaly.code}: ${anomaly.title}")
        }
        return alerts
    }

    private fun sanitizeSignalDbm(raw: Int?): Int? {
        if (raw == null || raw == Int.MAX_VALUE) return null
        if (raw !in -155..-25) return null
        return raw
    }

    private fun resolveRatFromDataType(type: Int): RadioAccessTech = when (type) {
        TelephonyManager.NETWORK_TYPE_NR -> RadioAccessTech.NR_5G
        TelephonyManager.NETWORK_TYPE_LTE -> RadioAccessTech.LTE_4G
        TelephonyManager.NETWORK_TYPE_UMTS,
        TelephonyManager.NETWORK_TYPE_HSDPA,
        TelephonyManager.NETWORK_TYPE_HSUPA,
        TelephonyManager.NETWORK_TYPE_HSPA,
        TelephonyManager.NETWORK_TYPE_HSPAP -> RadioAccessTech.WCDMA_3G
        TelephonyManager.NETWORK_TYPE_GPRS,
        TelephonyManager.NETWORK_TYPE_EDGE,
        TelephonyManager.NETWORK_TYPE_GSM -> RadioAccessTech.GSM_2G
        else -> RadioAccessTech.UNKNOWN
    }

    private fun sanitizeInt(raw: Int?): Int? {
        if (raw == null || raw == Int.MAX_VALUE || raw < 0) return null
        return raw
    }

    private fun sanitizeLong(raw: Long?): Long? {
        if (raw == null || raw == Long.MAX_VALUE || raw < 0L) return null
        return raw
    }

    private fun hasRequiredPermissions(): Boolean {
        val fine = ContextCompat.checkSelfPermission(
            appContext,
            Manifest.permission.ACCESS_FINE_LOCATION
        ) == PackageManager.PERMISSION_GRANTED
        val phone = ContextCompat.checkSelfPermission(
            appContext,
            Manifest.permission.READ_PHONE_STATE
        ) == PackageManager.PERMISSION_GRANTED
        return fine && phone
    }

    companion object {
        private const val MAX_ANOMALY_HISTORY = 40
        private const val MAX_SEEN_TOWERS = 500
    }
}
