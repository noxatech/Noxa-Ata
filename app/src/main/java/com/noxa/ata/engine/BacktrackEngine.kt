package com.noxa.ata.engine

import com.noxa.ata.core.math.GeoCore
import com.noxa.ata.core.math.GeoPoint
import com.noxa.ata.service.QuickPinRecord
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.TimeZone

data class BreadcrumbPoint(
    val timestampMs: Long,
    val lat: Double,
    val lon: Double,
    val altM: Double?
)

data class WaypointTarget(
    val label: String,
    val lat: Double,
    val lon: Double
)

data class BacktrackSnapshot(
    val recordingActive: Boolean = true,
    val pointCount: Int = 0,
    val totalWalkedMeters: Double = 0.0,
    val startPoint: GeoPoint? = null,
    val activeTarget: WaypointTarget? = null,
    val targetBearingDeg: Float? = null,
    val targetDistanceMeters: Double? = null,
    val targetEtaMinutes: Int? = null
)

class BacktrackEngine {
    private val points = mutableListOf<BreadcrumbPoint>()
    private val _state = MutableStateFlow(BacktrackSnapshot())
    val state: StateFlow<BacktrackSnapshot> = _state.asStateFlow()

    fun onGnssUpdate(gnss: GnssSnapshot) {
        val lat = gnss.latitude ?: return
        val lon = gnss.longitude ?: return
        if (!gnss.hasFix || gnss.accuracyMeters?.let { it > 65f } == true) return

        var walkedMeters = _state.value.totalWalkedMeters
        if (_state.value.recordingActive) {
            val last = points.lastOrNull()
            if (last == null) {
                points.add(BreadcrumbPoint(System.currentTimeMillis(), lat, lon, gnss.altitudeMeters))
            } else {
                val segment = GeoCore.haversineDistanceMeters(last.lat, last.lon, lat, lon)
                if (segment >= 25.0) {
                    walkedMeters += segment
                    points.add(BreadcrumbPoint(System.currentTimeMillis(), lat, lon, gnss.altitudeMeters))
                    if (points.size > 2000) points.removeAt(0)
                }
            }
        }

        val target = _state.value.activeTarget
        val bearing = target?.let { GeoCore.initialBearingDegrees(lat, lon, it.lat, it.lon).toFloat() }
        val distance = target?.let { GeoCore.haversineDistanceMeters(lat, lon, it.lat, it.lon) }
        val eta = distance?.let { GeoCore.toblerHikingTimeMinutes(it, 0.0).toInt().coerceAtLeast(1) }
        _state.update {
            it.copy(
                pointCount = points.size,
                totalWalkedMeters = walkedMeters,
                startPoint = points.firstOrNull()?.let { point -> GeoPoint(point.lat, point.lon) },
                targetBearingDeg = bearing,
                targetDistanceMeters = distance,
                targetEtaMinutes = eta
            )
        }
    }

    fun setTargetToStart(): Boolean {
        val start = points.firstOrNull() ?: return false
        setCustomTarget("Başlangıç (Eve Dön)", start.lat, start.lon)
        return true
    }

    fun setCustomTarget(label: String, lat: Double, lon: Double) {
        _state.update { it.copy(activeTarget = WaypointTarget(label, lat, lon)) }
    }

    fun clearTarget() {
        _state.update {
            it.copy(activeTarget = null, targetBearingDeg = null, targetDistanceMeters = null, targetEtaMinutes = null)
        }
    }

    fun clearTrack() {
        points.clear()
        _state.update { it.copy(pointCount = 0, totalWalkedMeters = 0.0, startPoint = null) }
    }

    fun buildGpxXml(pins: List<QuickPinRecord>): String {
        val isoFormat = SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss'Z'", Locale.US).apply {
            timeZone = TimeZone.getTimeZone("UTC")
        }
        return buildString {
            appendLine("""<?xml version="1.0" encoding="UTF-8"?>""")
            appendLine("""<gpx version="1.1" creator="NOXA_ATA" xmlns="http://www.topografix.com/GPX/1/1">""")
            pins.filter { it.latitude != null && it.longitude != null }.forEach { pin ->
                appendLine(String.format(Locale.US, """  <wpt lat="%.6f" lon="%.6f">""", pin.latitude, pin.longitude))
                pin.altitudeMeters?.let { appendLine(String.format(Locale.US, "    <ele>%.1f</ele>", it)) }
                appendLine("    <time>${isoFormat.format(Date(pin.timestampMs))}</time>")
                appendLine("    <name>${escapeXml(pin.label)}</name>")
                appendLine("    <desc>${escapeXml("${pin.mgrs} | ${pin.cellSummary}")}</desc>")
                appendLine("  </wpt>")
            }
            if (points.isNotEmpty()) {
                appendLine("  <trk><name>NOXA_ATA_IZ</name><trkseg>")
                points.forEach { point ->
                    appendLine(String.format(Locale.US, """    <trkpt lat="%.6f" lon="%.6f">""", point.lat, point.lon))
                    point.altM?.let { appendLine(String.format(Locale.US, "      <ele>%.1f</ele>", it)) }
                    appendLine("      <time>${isoFormat.format(Date(point.timestampMs))}</time>")
                    appendLine("    </trkpt>")
                }
                appendLine("  </trkseg></trk>")
            }
            appendLine("</gpx>")
        }
    }

    private fun escapeXml(value: String): String = value
        .replace("&", "&amp;")
        .replace("<", "&lt;")
        .replace(">", "&gt;")
        .replace("\"", "&quot;")
        .replace("'", "&apos;")
}
