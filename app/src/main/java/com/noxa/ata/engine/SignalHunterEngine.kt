package com.noxa.ata.engine

import com.noxa.ata.core.math.GeoCore
import com.noxa.ata.core.math.GeoPoint
import com.noxa.ata.core.math.TowerSample
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlin.math.abs

enum class SignalQualityLevel(val label: String, val usability: String) {
    EXCELLENT("MÜKEMMEL", "Ses + Hızlı Veri + SMS"),
    GOOD("İYİ", "Ses + SMS Sorunsuz"),
    FAIR("ORTA", "Ses Kesilebilir, SMS Gider"),
    WEAK("ZAYIF", "Sadece SMS / Acil Çağrı"),
    CRITICAL("KRİTİK", "Kopma Sınırı — Yükseltiye Çık"),
    NO_SIGNAL("SİNYAL YOK", "Son Çekim Noktasına Dön")
}

enum class SignalTrend(val symbol: String, val label: String) {
    RISING("↑", "Güçleniyor"),
    FALLING("↓", "Zayıflıyor"),
    STABLE("→", "Sabit")
}

data class SignalGuidanceSnapshot(
    val quality: SignalQualityLevel = SignalQualityLevel.NO_SIGNAL,
    val trend: SignalTrend = SignalTrend.STABLE,
    val carrierLabel: String = "Şebeke Yok",
    val currentDbm: Int? = null,
    val estimatedTowerDistanceM: Double? = null,
    val targetBearingDeg: Float? = null,
    val targetDistanceM: Double? = null,
    val targetEtaMinutes: Int? = null,
    val targetLat: Double? = null,
    val targetLon: Double? = null,
    val targetSourceLabel: String = "Veri toplanıyor",
    val humanSummary: String = "Yürürken GPS + dBm örnekleri toplanıyor...",
    val sampleCountForActiveCell: Int = 0,
    val trackedCellCount: Int = 0
)

class SignalHunterEngine {
    private val _guidance = MutableStateFlow(SignalGuidanceSnapshot())
    val guidance: StateFlow<SignalGuidanceSnapshot> = _guidance.asStateFlow()

    private val cellSamples = mutableMapOf<String, MutableList<TowerSample>>()
    private val recentDbmWindow = ArrayDeque<Int>()
    private var bestRecentSignalPoint: GeoPoint? = null
    private var bestRecentDbm: Int = Int.MIN_VALUE
    private var bestRecentCarrier: String = ""
    private var bestRecentRat: String = ""

    fun onTelemetryUpdate(gnss: GnssSnapshot, cellSnap: TelemetryCellSnapshot) {
        val lat = gnss.latitude
        val lon = gnss.longitude
        val bestCell = cellSnap.servingCells
            .filter { it.signalDbm != null }
            .maxByOrNull { it.signalDbm ?: Int.MIN_VALUE }

        if (bestCell == null) {
            val fallbackPoint = bestRecentSignalPoint
            if (gnss.hasFix && lat != null && lon != null && fallbackPoint != null) {
                val distance = GeoCore.haversineDistanceMeters(lat, lon, fallbackPoint.lat, fallbackPoint.lon)
                val bearing = GeoCore.initialBearingDegrees(lat, lon, fallbackPoint.lat, fallbackPoint.lon).toFloat()
                val direction = GeoCore.cardinalDirectionTr(bearing.toDouble())
                val etaMinutes = GeoCore.toblerHikingTimeMinutes(distance, 0.0).toInt().coerceAtLeast(1)
                _guidance.value = SignalGuidanceSnapshot(
                    quality = SignalQualityLevel.NO_SIGNAL,
                    trend = SignalTrend.FALLING,
                    carrierLabel = "Şebeke Yok",
                    targetBearingDeg = bearing,
                    targetDistanceM = distance,
                    targetEtaMinutes = etaMinutes,
                    targetLat = fallbackPoint.lat,
                    targetLon = fallbackPoint.lon,
                    targetSourceLabel = "Son Güçlü Sinyal ($bestRecentCarrier $bestRecentRat)",
                    humanSummary = "Sinyal yok. Son ölçüm noktası yaklaşık ${distance.toInt()} m uzaklıkta ($direction).",
                    trackedCellCount = cellSamples.size
                )
            } else {
                _guidance.value = SignalGuidanceSnapshot(
                    humanSummary = "Henüz kayıtlı sinyal noktası yok. Açık bir alanda ölçüm bekleniyor.",
                    trackedCellCount = cellSamples.size
                )
            }
            return
        }

        val dbm = bestCell.signalDbm ?: return
        val trend = recordAndEvaluateTrend(dbm)
        val quality = classifyDbm(dbm)
        val estimatedDistance = GeoCore.estimateTowerDistanceMeters(dbm)
        val cellKey = "${bestCell.mcc}-${bestCell.mnc}-${bestCell.cellId ?: bestCell.pciOrPsc ?: 0}"

        if (gnss.hasFix && lat != null && lon != null) {
            val samples = cellSamples.getOrPut(cellKey) { mutableListOf() }
            if (samples.none { GeoCore.haversineDistanceMeters(it.lat, it.lon, lat, lon) < 25.0 }) {
                samples.add(TowerSample(lat, lon, dbm))
                if (samples.size > 50) samples.removeAt(0)
            }

            if (dbm >= bestRecentDbm - 4 || bestRecentSignalPoint == null) {
                bestRecentDbm = dbm
                bestRecentSignalPoint = GeoPoint(lat, lon)
                bestRecentCarrier = bestCell.carrierName
                bestRecentRat = bestCell.rat.label
            }

            val estimatedTower = GeoCore.estimateTowerLocation(samples)
            if (estimatedTower != null) {
                val distance = GeoCore.haversineDistanceMeters(lat, lon, estimatedTower.lat, estimatedTower.lon)
                val bearing = GeoCore.initialBearingDegrees(lat, lon, estimatedTower.lat, estimatedTower.lon).toFloat()
                val etaMinutes = GeoCore.toblerHikingTimeMinutes(distance, 0.0).toInt().coerceAtLeast(1)
                _guidance.value = SignalGuidanceSnapshot(
                    quality = quality,
                    trend = trend,
                    carrierLabel = "${bestCell.carrierName} (${bestCell.rat.label})",
                    currentDbm = dbm,
                    estimatedTowerDistanceM = estimatedDistance,
                    targetBearingDeg = bearing,
                    targetDistanceM = distance,
                    targetEtaMinutes = etaMinutes,
                    targetLat = estimatedTower.lat,
                    targetLon = estimatedTower.lon,
                    targetSourceLabel = "Tahmini baz istasyonu (${samples.size} ölçüm)",
                    humanSummary = "Tahmini yön ${bearing.toInt()}° • ${trend.symbol} ${trend.label} • Yaklaşık mesafe ${distance.toInt()} m.",
                    sampleCountForActiveCell = samples.size,
                    trackedCellCount = cellSamples.size
                )
                return
            }
        }

        val count = cellSamples[cellKey]?.size ?: 0
        _guidance.value = SignalGuidanceSnapshot(
            quality = quality,
            trend = trend,
            carrierLabel = "${bestCell.carrierName} (${bestCell.rat.label})",
            currentDbm = dbm,
            estimatedTowerDistanceM = estimatedDistance,
            targetSourceLabel = "Yön kestirimi için ${ (3 - count).coerceAtLeast(1) } ölçüm daha",
            humanSummary = "${quality.label} ($dbm dBm, ${trend.label}). Mesafe yalnızca yaklaşık RSSI kestirimidir; konum örnekleri toplanıyor.",
            sampleCountForActiveCell = count,
            trackedCellCount = cellSamples.size
        )
    }

    fun isAlignedWithTarget(currentHeadingDeg: Float?, targetBearingDeg: Float?, toleranceDeg: Float = 15f): Boolean {
        if (currentHeadingDeg == null || targetBearingDeg == null) return false
        val difference = abs(((currentHeadingDeg - targetBearingDeg + 540f) % 360f) - 180f)
        return difference <= toleranceDeg
    }

    fun reset() {
        cellSamples.clear()
        recentDbmWindow.clear()
        bestRecentSignalPoint = null
        bestRecentDbm = Int.MIN_VALUE
        bestRecentCarrier = ""
        bestRecentRat = ""
        _guidance.value = SignalGuidanceSnapshot()
    }

    private fun recordAndEvaluateTrend(dbm: Int): SignalTrend {
        recentDbmWindow.addLast(dbm)
        if (recentDbmWindow.size > 5) recentDbmWindow.removeFirst()
        if (recentDbmWindow.size < 2) return SignalTrend.STABLE
        val delta = recentDbmWindow.last() - recentDbmWindow.first()
        return when {
            delta >= 3 -> SignalTrend.RISING
            delta <= -3 -> SignalTrend.FALLING
            else -> SignalTrend.STABLE
        }
    }

    private fun classifyDbm(dbm: Int): SignalQualityLevel = when {
        dbm >= -85 -> SignalQualityLevel.EXCELLENT
        dbm >= -98 -> SignalQualityLevel.GOOD
        dbm >= -108 -> SignalQualityLevel.FAIR
        dbm >= -116 -> SignalQualityLevel.WEAK
        else -> SignalQualityLevel.CRITICAL
    }
}
