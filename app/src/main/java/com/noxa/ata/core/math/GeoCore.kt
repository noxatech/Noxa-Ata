package com.noxa.ata.core.math

import android.hardware.GeomagneticField
import com.noxa.ata.core.config.AngleUnit
import com.noxa.ata.core.config.CoordFormat
import com.noxa.ata.core.config.UnitSystem
import java.util.Calendar
import java.util.Locale
import java.util.TimeZone
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.acos
import kotlin.math.asin
import kotlin.math.atan
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.floor
import kotlin.math.ln
import kotlin.math.pow
import kotlin.math.roundToInt
import kotlin.math.sin
import kotlin.math.sqrt
import kotlin.math.tan

data class GeoPoint(
    val lat: Double,
    val lon: Double
)

data class UtmCoordinate(
    val zone: Int,
    val band: Char,
    val easting: Double,
    val northing: Double,
    val isPolarUps: Boolean = false
)

data class ResectionResult(
    val valid: Boolean,
    val position: GeoPoint? = null,
    val intersectionAngleDeg: Double = 0.0,
    val distanceFromP1Meters: Double = 0.0,
    val distanceFromP2Meters: Double = 0.0,
    val warning: String? = null
)

data class CelestialPosition(
    val azimuthDeg: Double,
    val elevationDeg: Double,
    val isAboveHorizon: Boolean
)

data class LunarStatus(
    val phaseFraction: Double,
    val illuminationPercent: Int,
    val phaseNameTr: String
)

data class TowerSample(
    val lat: Double,
    val lon: Double,
    val signalDbm: Int
)

object GeoCore {

    private const val EARTH_RADIUS_M = 6371008.8
    private const val WGS84_A = 6378137.0
    private const val WGS84_F = 1.0 / 298.257223563
    private const val WGS84_E2 = 2.0 * WGS84_F - WGS84_F * WGS84_F
    private const val WGS84_EP2 = WGS84_E2 / (1.0 - WGS84_E2)
    private const val UTM_K0 = 0.9996
    private const val SYNODIC_MONTH_DAYS = 29.53058867
    private const val REF_NEW_MOON_JD = 2451550.1

    fun normalizeDegrees(deg: Double): Double = ((deg % 360.0) + 360.0) % 360.0

    fun toNatoMils(degrees: Double): Int =
        ((normalizeDegrees(degrees) / 360.0) * 6400.0).roundToInt() % 6400

    fun toGrads(degrees: Double): Double =
        (normalizeDegrees(degrees) / 360.0) * 400.0

    fun formatAngle(degrees: Double, unit: AngleUnit): String {
        val norm = normalizeDegrees(degrees)
        return when (unit) {
            AngleUnit.DEGREES_360 -> String.format(Locale.US, "%03d°", norm.roundToInt() % 360)
            AngleUnit.NATO_MILS_6400 -> String.format(Locale.US, "%04d mil", toNatoMils(norm))
            AngleUnit.GRADS_400 -> String.format(Locale.US, "%.1f gon", toGrads(norm))
        }
    }

    fun magneticDeclination(
        lat: Double,
        lon: Double,
        altMeters: Double = 0.0,
        timeMillis: Long = System.currentTimeMillis()
    ): Float {
        return GeomagneticField(
            lat.coerceIn(-90.0, 90.0).toFloat(),
            lon.coerceIn(-180.0, 180.0).toFloat(),
            altMeters.toFloat(),
            timeMillis
        ).declination
    }

    fun formatCoordinate(lat: Double, lon: Double, format: CoordFormat): String = when (format) {
        CoordFormat.MGRS -> toMgrs(lat, lon, precisionDigits = 4)
        CoordFormat.WGS84_DD -> toWgs84Dd(lat, lon)
        CoordFormat.WGS84_DMS -> toWgs84Dms(lat, lon)
        CoordFormat.UTM -> formatUtm(lat, lon)
        CoordFormat.MAIDENHEAD -> toMaidenhead(lat, lon)
    }

    fun toWgs84Dd(lat: Double, lon: Double): String {
        val ns = if (lat >= 0.0) "N" else "S"
        val ew = if (lon >= 0.0) "E" else "W"
        return String.format(Locale.US, "%.5f°%s  %.5f°%s", abs(lat), ns, abs(lon), ew)
    }

    fun toWgs84Dms(lat: Double, lon: Double): String {
        return "${formatDmsAxis(lat, 'N', 'S')}  ${formatDmsAxis(lon, 'E', 'W')}"
    }

    private fun formatDmsAxis(value: Double, pos: Char, neg: Char): String {
        val hemi = if (value >= 0.0) pos else neg
        val absVal = abs(value)
        val deg = floor(absVal).toInt()
        val minFull = (absVal - deg) * 60.0
        val min = floor(minFull).toInt()
        val sec = (minFull - min) * 60.0
        return String.format(Locale.US, "%d°%02d'%04.1f\"%c", deg, min, sec, hemi)
    }

    fun toUtm(lat: Double, lon: Double): UtmCoordinate {
        val clampedLat = lat.coerceIn(-90.0, 90.0)
        val normLon = ((lon + 180.0) % 360.0 + 360.0) % 360.0 - 180.0

        if (clampedLat < -80.0 || clampedLat >= 84.0) {
            return UtmCoordinate(
                zone = 0,
                band = if (clampedLat >= 0.0) 'Z' else 'A',
                easting = 0.0,
                northing = 0.0,
                isPolarUps = true
            )
        }

        var zone = (floor((normLon + 180.0) / 6.0).toInt() + 1).coerceIn(1, 60)
        // Norveç ve Svalbard UTM istisnaları
        if (clampedLat in 56.0..<64.0 && normLon in 3.0..<12.0) {
            zone = 32
        } else if (clampedLat in 72.0..<84.0) {
            zone = when {
                normLon in 0.0..<9.0 -> 31
                normLon in 9.0..<21.0 -> 33
                normLon in 21.0..<33.0 -> 35
                normLon in 33.0..<42.0 -> 37
                else -> zone
            }
        }

        val bandLetters = "CDEFGHJKLMNPQRSTUVWX"
        val bandIdx = floor((clampedLat + 80.0) / 8.0).toInt().coerceIn(0, bandLetters.lastIndex)
        val band = bandLetters[bandIdx]

        val latRad = Math.toRadians(clampedLat)
        val lonRad = Math.toRadians(normLon)
        val lonOriginRad = Math.toRadians((zone - 1) * 6.0 - 180.0 + 3.0)

        val sinLat = sin(latRad)
        val cosLat = cos(latRad)
        val tanLat = tan(latRad)

        val n = WGS84_A / sqrt(1.0 - WGS84_E2 * sinLat * sinLat)
        val t = tanLat * tanLat
        val c = WGS84_EP2 * cosLat * cosLat
        val a = cosLat * (lonRad - lonOriginRad)

        val e4 = WGS84_E2 * WGS84_E2
        val e6 = e4 * WGS84_E2
        val m = WGS84_A * (
            (1.0 - WGS84_E2 / 4.0 - 3.0 * e4 / 64.0 - 5.0 * e6 / 256.0) * latRad -
                (3.0 * WGS84_E2 / 8.0 + 3.0 * e4 / 32.0 + 45.0 * e6 / 1024.0) * sin(2.0 * latRad) +
                (15.0 * e4 / 256.0 + 45.0 * e6 / 1024.0) * sin(4.0 * latRad) -
                (35.0 * e6 / 3072.0) * sin(6.0 * latRad)
            )

        val easting = UTM_K0 * n * (
            a + (1.0 - t + c) * a.pow(3) / 6.0 +
                (5.0 - 18.0 * t + t * t + 72.0 * c - 58.0 * WGS84_EP2) * a.pow(5) / 120.0
            ) + 500000.0

        var northing = UTM_K0 * (
            m + n * tanLat * (
                a * a / 2.0 +
                    (5.0 - t + 9.0 * c + 4.0 * c * c) * a.pow(4) / 24.0 +
                    (61.0 - 58.0 * t + t * t + 600.0 * c - 330.0 * WGS84_EP2) * a.pow(6) / 720.0
                )
            )
        if (clampedLat < 0.0) {
            northing += 10_000_000.0
        }

        return UtmCoordinate(zone = zone, band = band, easting = easting, northing = northing)
    }

    fun formatUtm(lat: Double, lon: Double): String {
        val utm = toUtm(lat, lon)
        if (utm.isPolarUps) {
            return String.format(Locale.US, "UPS %c %.5f %.5f", utm.band, lat, lon)
        }
        return String.format(
            Locale.US,
            "%02d%c %06dE %07dN",
            utm.zone,
            utm.band,
            utm.easting.roundToInt(),
            utm.northing.roundToInt()
        )
    }

    fun toMgrs(lat: Double, lon: Double, precisionDigits: Int = 4): String {
        val utm = toUtm(lat, lon)
        if (utm.isPolarUps) {
            return String.format(Locale.US, "UPS-%c %.4f, %.4f", utm.band, lat, lon)
        }

        val colSets = arrayOf("ABCDEFGH", "JKLMNPQR", "STUVWXYZ")
        val colSet = colSets[(utm.zone - 1) % 3]
        val colIdx = (floor(utm.easting / 100_000.0).toInt() - 1).coerceIn(0, 7)

        val rowSet = if (utm.zone % 2 == 1) "ABCDEFGHJKLMNPQRSTUV" else "FGHJKLMNPQRSTUVABCDE"
        val rowIdx = ((floor(utm.northing / 100_000.0).toInt() % 20) + 20) % 20

        val digits = precisionDigits.coerceIn(1, 5)
        val divisor = 10.0.pow(5 - digits)
        val maxVal = 10.0.pow(digits).toInt() - 1

        val eLocal = floor((utm.easting % 100_000.0 + 100_000.0) % 100_000.0 / divisor)
            .toInt()
            .coerceIn(0, maxVal)
        val nLocal = floor((utm.northing % 100_000.0 + 100_000.0) % 100_000.0 / divisor)
            .toInt()
            .coerceIn(0, maxVal)

        val numFmt = "%0${digits}d"
        return String.format(
            Locale.US,
            "%02d%c %c%c $numFmt $numFmt",
            utm.zone,
            utm.band,
            colSet[colIdx],
            rowSet[rowIdx],
            eLocal,
            nLocal
        )
    }

    fun toMaidenhead(lat: Double, lon: Double): String {
        val adjLon = ((lon + 180.0) % 360.0 + 360.0) % 360.0
        val adjLat = (lat + 90.0).coerceIn(0.0, 179.999999)

        val fLon = floor(adjLon / 20.0).toInt().coerceIn(0, 17)
        val fLat = floor(adjLat / 10.0).toInt().coerceIn(0, 17)

        val sLon = floor((adjLon % 20.0) / 2.0).toInt().coerceIn(0, 9)
        val sLat = floor(adjLat % 10.0).toInt().coerceIn(0, 9)

        val subLon = floor(((adjLon % 2.0) / 2.0) * 24.0).toInt().coerceIn(0, 23)
        val subLat = floor((adjLat % 1.0) * 24.0).toInt().coerceIn(0, 23)

        return buildString {
            append(('A'.code + fLon).toChar())
            append(('A'.code + fLat).toChar())
            append(sLon)
            append(sLat)
            append(('a'.code + subLon).toChar())
            append(('a'.code + subLat).toChar())
        }
    }

    fun parseCoordinatePair(raw: String): GeoPoint? {
        val cleaned = raw.trim().replace("°", " ")
        val parts = cleaned.split(Regex("[,;\\s]+")).filter { it.isNotBlank() }
        if (parts.size < 2) return null
        val lat = parts[0].replace(",", ".").toDoubleOrNull() ?: return null
        val lon = parts[1].replace(",", ".").toDoubleOrNull() ?: return null
        if (lat !in -90.0..90.0 || lon !in -180.0..180.0) return null
        return GeoPoint(lat, lon)
    }

    fun haversineDistanceMeters(lat1: Double, lon1: Double, lat2: Double, lon2: Double): Double {
        val dLat = Math.toRadians(lat2 - lat1)
        val dLon = Math.toRadians(lon2 - lon1)
        val a = sin(dLat / 2.0).pow(2) +
            cos(Math.toRadians(lat1)) * cos(Math.toRadians(lat2)) * sin(dLon / 2.0).pow(2)
        val c = 2.0 * atan2(sqrt(a), sqrt((1.0 - a).coerceAtLeast(0.0)))
        return EARTH_RADIUS_M * c
    }

    fun initialBearingDegrees(lat1: Double, lon1: Double, lat2: Double, lon2: Double): Double {
        val phi1 = Math.toRadians(lat1)
        val phi2 = Math.toRadians(lat2)
        val dLambda = Math.toRadians(lon2 - lon1)
        val y = sin(dLambda) * cos(phi2)
        val x = cos(phi1) * sin(phi2) - sin(phi1) * cos(phi2) * cos(dLambda)
        return normalizeDegrees(Math.toDegrees(atan2(y, x)))
    }

    fun destinationPoint(
        lat: Double,
        lon: Double,
        bearingDeg: Double,
        distanceMeters: Double
    ): GeoPoint {
        val angularDist = distanceMeters / EARTH_RADIUS_M
        val theta = Math.toRadians(bearingDeg)
        val phi1 = Math.toRadians(lat)
        val lambda1 = Math.toRadians(lon)

        val sinPhi2 = sin(phi1) * cos(angularDist) +
            cos(phi1) * sin(angularDist) * cos(theta)
        val phi2 = asin(sinPhi2.coerceIn(-1.0, 1.0))

        val y = sin(theta) * sin(angularDist) * cos(phi1)
        val x = cos(angularDist) - sin(phi1) * sin(phi2)
        val lambda2 = lambda1 + atan2(y, x)

        val destLon = ((Math.toDegrees(lambda2) + 540.0) % 360.0) - 180.0
        return GeoPoint(Math.toDegrees(phi2), destLon)
    }

    /**
     * Azimut Kesiştirme (Resection):
     * Kullanıcı, bilinen P1 ve P2 noktalarına doğru gerçek kuzey azimutlarını okur.
     * Ters azimut ışınları yerel ENU düzleminde kesiştirilerek kullanıcının konumu bulunur.
     */
    fun resectionTwoPoints(
        p1: GeoPoint,
        azimuthToP1Deg: Double,
        p2: GeoPoint,
        azimuthToP2Deg: Double
    ): ResectionResult {
        val backAz1 = normalizeDegrees(azimuthToP1Deg + 180.0)
        val backAz2 = normalizeDegrees(azimuthToP2Deg + 180.0)
        return intersectRays(p1, backAz1, p2, backAz2)
    }

    /** İleri Kestirme (Intersection): İki gözlem noktasından hedefe alınan azimutlarla hedef konumu */
    fun intersectionTwoPoints(
        obs1: GeoPoint,
        bearingToTarget1Deg: Double,
        obs2: GeoPoint,
        bearingToTarget2Deg: Double
    ): ResectionResult = intersectRays(
        obs1,
        normalizeDegrees(bearingToTarget1Deg),
        obs2,
        normalizeDegrees(bearingToTarget2Deg)
    )

    private fun intersectRays(
        origin1: GeoPoint,
        ray1Deg: Double,
        origin2: GeoPoint,
        ray2Deg: Double
    ): ResectionResult {
        val baseline = haversineDistanceMeters(origin1.lat, origin1.lon, origin2.lat, origin2.lon)
        if (baseline < 10.0) {
            return ResectionResult(valid = false, warning = "Referans noktaları birbirine çok yakın (<10 m).")
        }

        val midLatRad = Math.toRadians((origin1.lat + origin2.lat) / 2.0)
        val e2 = Math.toRadians(origin2.lon - origin1.lon) * EARTH_RADIUS_M * cos(midLatRad)
        val n2 = Math.toRadians(origin2.lat - origin1.lat) * EARTH_RADIUS_M

        val r1 = Math.toRadians(ray1Deg)
        val r2 = Math.toRadians(ray2Deg)
        val d1E = sin(r1)
        val d1N = cos(r1)
        val d2E = sin(r2)
        val d2N = cos(r2)

        val det = d2E * d1N - d1E * d2N
        val absSin = abs(det).coerceIn(0.0, 1.0)
        val angleDeg = Math.toDegrees(asin(absSin))

        if (absSin < 0.05) {
            return ResectionResult(
                valid = false,
                intersectionAngleDeg = angleDeg,
                warning = "Işınlar neredeyse paralel (kesişim açısı ${"%.1f".format(Locale.US, angleDeg)}°). Farklı açıda referans seçin."
            )
        }

        val t1 = (d2E * n2 - d2N * e2) / det
        val t2 = (d1E * n2 - d1N * e2) / det

        if (t1 <= 0.0 || t2 <= 0.0) {
            return ResectionResult(
                valid = false,
                intersectionAngleDeg = angleDeg,
                warning = "Işınlar gözlem yönünün arkasında kesişiyor. Azimut ve referans sırasını kontrol edin."
            )
        }

        val pos = destinationPoint(origin1.lat, origin1.lon, ray1Deg, t1)
        val warn = when {
            angleDeg < 25.0 -> "Dar kesişim açısı (${"%.1f".format(Locale.US, angleDeg)}°): konum hata payı yüksek."
            t1 > 200_000.0 || t2 > 200_000.0 -> "Çok uzak kesişim (>200 km): düzlem yakınsaması hassasiyeti düşebilir."
            else -> null
        }

        return ResectionResult(
            valid = true,
            position = pos,
            intersectionAngleDeg = angleDeg,
            distanceFromP1Meters = t1,
            distanceFromP2Meters = t2,
            warning = warn
        )
    }

    /** Tobler yürüyüş fonksiyonu: düz mesafe (m) ve irtifa farkı (m, +tırmanış / -iniş) -> dakika */
    fun toblerHikingTimeMinutes(distanceMeters: Double, elevationDeltaMeters: Double): Double {
        if (distanceMeters <= 0.0) return 0.0
        val slope = elevationDeltaMeters / distanceMeters
        val speedKmh = 6.0 * exp(-3.5 * abs(slope + 0.05))
        val safeSpeed = speedKmh.coerceAtLeast(0.3)
        return (distanceMeters / 1000.0) / safeSpeed * 60.0
    }

    fun windChillCelsius(tempC: Double, windKmh: Double): Double {
        if (tempC > 10.0 || windKmh < 4.8) return tempC
        val v016 = windKmh.pow(0.16)
        return 13.12 + 0.6215 * tempC - 11.37 * v016 + 0.3965 * tempC * v016
    }

    fun frostbiteRiskLabel(windChillC: Double): String = when {
        windChillC > 0.0 -> "Düşük risk"
        windChillC > -10.0 -> "Hafif soğuk stresi — uzun maruziyette dikkat"
        windChillC > -27.0 -> "Orta-yüksek risk — 30+ dk çıplak deride donma"
        windChillC > -40.0 -> "Kritik risk — 10-30 dk içinde donma"
        else -> "Aşırı tehlike — 5-10 dk altında ani donma"
    }

    fun heatIndexCelsius(tempC: Double, humidityPct: Double): Double {
        val rh = humidityPct.coerceIn(0.0, 100.0)
        if (tempC < 26.7) return tempC
        val tF = tempC * 9.0 / 5.0 + 32.0
        val hiF = -42.379 + 2.04901523 * tF + 10.14333127 * rh -
            0.22475541 * tF * rh - 0.00683783 * tF * tF -
            0.05481717 * rh * rh + 0.00122874 * tF * tF * rh +
            0.00085282 * tF * rh * rh - 0.00000199 * tF * tF * rh * rh
        return (hiF - 32.0) * 5.0 / 9.0
    }

    fun dewPointCelsius(tempC: Double, humidityPct: Double): Double {
        val rh = humidityPct.coerceIn(1.0, 100.0)
        val a = 17.625
        val b = 243.04
        val gamma = ln(rh / 100.0) + (a * tempC) / (b + tempC)
        return (b * gamma) / (a - gamma)
    }

    /** Stull (2011) ıslak termometre sıcaklığı (°C) */
    fun wetBulbCelsius(tempC: Double, humidityPct: Double): Double {
        val rh = humidityPct.coerceIn(1.0, 100.0)
        return tempC * atan(0.151977 * sqrt(rh + 8.313659)) +
            atan(tempC + rh) -
            atan(rh - 1.676331) +
            0.00391838 * rh.pow(1.5) * atan(0.023101 * rh) -
            4.686035
    }

    /** Küresel güneş konumu (çevrimdışı astronomi hesabı — her enlemde çalışır) */
    fun solarPosition(
        lat: Double,
        lon: Double,
        epochMillis: Long = System.currentTimeMillis()
    ): CelestialPosition {
        val jd = epochMillis / 86_400_000.0 + 2440587.5
        val n = jd - 2451545.0

        val meanLon = normalizeDegrees(280.460 + 0.9856474 * n)
        val meanAnomalyRad = Math.toRadians(normalizeDegrees(357.528 + 0.9856003 * n))
        val eclipticLonRad = Math.toRadians(
            normalizeDegrees(meanLon + 1.915 * sin(meanAnomalyRad) + 0.020 * sin(2.0 * meanAnomalyRad))
        )
        val obliquityRad = Math.toRadians(23.439 - 0.0000004 * n)

        val sinDec = sin(obliquityRad) * sin(eclipticLonRad)
        val decRad = asin(sinDec.coerceIn(-1.0, 1.0))

        val raRad = atan2(cos(obliquityRad) * sin(eclipticLonRad), cos(eclipticLonRad))
        val raDeg = normalizeDegrees(Math.toDegrees(raRad))

        val gmstDeg = normalizeDegrees(280.46061837 + 360.98564736629 * n)
        var haDeg = normalizeDegrees(gmstDeg + lon - raDeg)
        if (haDeg > 180.0) haDeg -= 360.0
        val haRad = Math.toRadians(haDeg)

        val latRad = Math.toRadians(lat.coerceIn(-90.0, 90.0))
        val sinElev = sin(latRad) * sin(decRad) + cos(latRad) * cos(decRad) * cos(haRad)
        val elevDeg = Math.toDegrees(asin(sinElev.coerceIn(-1.0, 1.0)))

        val y = -sin(haRad) * cos(decRad)
        val x = sin(decRad) * cos(latRad) - cos(decRad) * sin(latRad) * cos(haRad)
        val azDeg = normalizeDegrees(Math.toDegrees(atan2(y, x)))

        return CelestialPosition(
            azimuthDeg = azDeg,
            elevationDeg = elevDeg,
            isAboveHorizon = elevDeg > -0.833
        )
    }

    fun lunarPhase(epochMillis: Long = System.currentTimeMillis()): LunarStatus {
        val jd = epochMillis / 86_400_000.0 + 2440587.5
        val rawCycles = (jd - REF_NEW_MOON_JD) / SYNODIC_MONTH_DAYS
        val fraction = ((rawCycles % 1.0) + 1.0) % 1.0
        val illum = ((1.0 - cos(2.0 * PI * fraction)) * 50.0).roundToInt().coerceIn(0, 100)

        val name = when {
            fraction < 0.03 || fraction >= 0.97 -> "Yeni Ay"
            fraction < 0.22 -> "Büyüyen Hilal"
            fraction < 0.28 -> "İlk Dördün"
            fraction < 0.47 -> "Büyüyen Şişkin Ay"
            fraction < 0.53 -> "Dolunay"
            fraction < 0.72 -> "Küçülen Şişkin Ay"
            fraction < 0.78 -> "Son Dördün"
            else -> "Küçülen Hilal"
        }

        return LunarStatus(
            phaseFraction = fraction,
            illuminationPercent = illum,
            phaseNameTr = name
        )
    }

    fun optimalSolarPanelTiltDeg(lat: Double, epochMillis: Long = System.currentTimeMillis()): Double {
        val cal = Calendar.getInstance(TimeZone.getTimeZone("UTC")).apply { timeInMillis = epochMillis }
        val dayOfYear = cal.get(Calendar.DAY_OF_YEAR)
        val declination = 23.44 * sin(Math.toRadians(360.0 / 365.0 * (dayOfYear - 81)))
        val tilt = abs(lat - declination)
        return tilt.coerceIn(0.0, 90.0)
    }

    fun formatDistance(meters: Double, unitSystem: UnitSystem): String = when (unitSystem) {
        UnitSystem.METRIC -> if (meters >= 1000.0) {
            String.format(Locale.US, "%.2f km", meters / 1000.0)
        } else {
            String.format(Locale.US, "%.0f m", meters)
        }
        UnitSystem.IMPERIAL -> {
            val feet = meters * 3.28084
            if (feet >= 5280.0) {
                String.format(Locale.US, "%.2f mi", feet / 5280.0)
            } else {
                String.format(Locale.US, "%.0f ft", feet)
            }
        }
        UnitSystem.NAUTICAL -> String.format(Locale.US, "%.2f NM", meters / 1852.0)
    }

    fun formatAltitude(meters: Double, unitSystem: UnitSystem): String = when (unitSystem) {
        UnitSystem.IMPERIAL -> String.format(Locale.US, "%.0f ft", meters * 3.28084)
        UnitSystem.METRIC, UnitSystem.NAUTICAL -> String.format(Locale.US, "%.0f m", meters)
    }

    fun formatSpeed(metersPerSec: Double, unitSystem: UnitSystem): String = when (unitSystem) {
        UnitSystem.METRIC -> String.format(Locale.US, "%.1f km/s", metersPerSec * 3.6)
        UnitSystem.IMPERIAL -> String.format(Locale.US, "%.1f mph", metersPerSec * 2.23694)
        UnitSystem.NAUTICAL -> String.format(Locale.US, "%.1f kn", metersPerSec * 1.94384)
    }

    fun formatTemperature(tempC: Double, unitSystem: UnitSystem): String = when (unitSystem) {
        UnitSystem.IMPERIAL -> String.format(Locale.US, "%.1f°F", tempC * 9.0 / 5.0 + 32.0)
        UnitSystem.METRIC, UnitSystem.NAUTICAL -> String.format(Locale.US, "%.1f°C", tempC)
    }

    fun cardinalDirectionTr(degrees: Double): String {
        val directions = arrayOf("Kuzey", "Kuzeydoğu", "Doğu", "Güneydoğu", "Güney", "Güneybatı", "Batı", "Kuzeybatı")
        val index = (((normalizeDegrees(degrees) + 22.5) / 45.0).toInt()) % directions.size
        return directions[index]
    }

    fun estimateTowerDistanceMeters(
        signalDbm: Int,
        pathLossExponent: Double = 3.2,
        refDbmAt1m: Double = -35.0
    ): Double {
        val clampedSignal = signalDbm.coerceIn(-140, -45).toDouble()
        val exponent = (refDbmAt1m - clampedSignal) / (10.0 * pathLossExponent.coerceIn(2.0, 4.5))
        return 10.0.pow(exponent).coerceIn(40.0, 35_000.0)
    }

    fun estimateTowerLocation(samples: List<TowerSample>): GeoPoint? {
        if (samples.size < 3) return null
        var weightSum = 0.0
        var latitudeSum = 0.0
        var longitudeSum = 0.0
        samples.forEach { sample ->
            val weight = 10.0.pow((sample.signalDbm.coerceIn(-140, -45) + 140.0) / 10.0)
            weightSum += weight
            latitudeSum += sample.lat * weight
            longitudeSum += sample.lon * weight
        }
        return if (weightSum > 0.0) GeoPoint(latitudeSum / weightSum, longitudeSum / weightSum) else null
    }

    fun extractGeoPointFromMessage(rawText: String): GeoPoint? {
        val regex = Regex("""(-?\d{1,2}[.,]\d{3,7})\s*[,;\s/]+\s*(-?\d{1,3}[.,]\d{3,7})""")
        val match = regex.find(rawText) ?: return null
        val latitude = match.groupValues[1].replace(",", ".").toDoubleOrNull() ?: return null
        val longitude = match.groupValues[2].replace(",", ".").toDoubleOrNull() ?: return null
        if (latitude !in -90.0..90.0 || longitude !in -180.0..180.0) return null
        return GeoPoint(latitude, longitude)
    }
}
