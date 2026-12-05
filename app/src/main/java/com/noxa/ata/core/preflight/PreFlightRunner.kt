package com.noxa.ata.core.preflight

import com.noxa.ata.core.audit.HardwareReport
import com.noxa.ata.core.audit.KeystoreSecurityLevel
import com.noxa.ata.core.audit.LiveDataFlowMonitor
import com.noxa.ata.core.audit.PermissionAuditRow
import com.noxa.ata.core.audit.RadioHardwareStatus
import com.noxa.ata.core.audit.ThermalBatteryState
import com.noxa.ata.core.audit.ThermalFlag
import com.noxa.ata.core.config.AppConfig
import com.noxa.ata.core.packs.SafScanSummary
import java.util.Locale

enum class PreFlightSeverity(val label: String) {
    PASS("TAMAM"),
    WARN("UYARI"),
    FAIL("KRİTİK")
}

data class PreFlightCheckItem(
    val code: String,
    val title: String,
    val severity: PreFlightSeverity,
    val detail: String
)

data class PreFlightReport(
    val timestampMs: Long,
    val profileCode: String,
    val readyForField: Boolean,
    val passCount: Int,
    val warnCount: Int,
    val failCount: Int,
    val items: List<PreFlightCheckItem>
)

object PreFlightRunner {

    fun evaluate(
        config: AppConfig,
        hardware: HardwareReport?,
        battery: ThermalBatteryState,
        radio: RadioHardwareStatus?,
        permissions: List<PermissionAuditRow>,
        safSummary: SafScanSummary
    ): PreFlightReport {
        val checks = mutableListOf<PreFlightCheckItem>()

        // 1) Pil ve Termal Zarf
        checks += when {
            battery.statusFlag != ThermalFlag.NORMAL -> PreFlightCheckItem(
                code = "THERMAL",
                title = "Termal Pil Zarfı",
                severity = PreFlightSeverity.FAIL,
                detail = "Pil ${String.format(Locale.US, "%.1f", battery.tempCelsius)}°C (${battery.statusFlag.label})."
            )
            battery.levelPercent in 0..config.tuning.autoLast20Percent -> PreFlightCheckItem(
                code = "BATTERY",
                title = "Pil Seviyesi",
                severity = PreFlightSeverity.WARN,
                detail = "Pil %${battery.levelPercent} — SON %${config.tuning.autoLast20Percent} eşiğinde."
            )
            else -> PreFlightCheckItem(
                code = "POWER",
                title = "Pil ve Termal Zarf",
                severity = PreFlightSeverity.PASS,
                detail = "Pil %${battery.levelPercent}, ${String.format(Locale.US, "%.1f", battery.tempCelsius)}°C (normal aralık)."
            )
        }

        // 2) ColorOS / Pil Optimizasyonu
        checks += when {
            radio == null -> PreFlightCheckItem(
                code = "DOZE",
                title = "Arka Plan Pil İstisnası",
                severity = PreFlightSeverity.WARN,
                detail = "Sistem radyo/pil durumu henüz okunmadı."
            )
            radio.batteryOptimizationIgnored -> PreFlightCheckItem(
                code = "DOZE",
                title = "Arka Plan Pil İstisnası",
                severity = PreFlightSeverity.PASS,
                detail = "Pil optimizasyonu devre dışı — arka plan servisi korunuyor."
            )
            else -> PreFlightCheckItem(
                code = "DOZE",
                title = "Arka Plan Pil İstisnası",
                severity = PreFlightSeverity.WARN,
                detail = "Pil optimizasyonu aktif; ekran kilitliyken iz kaydı kesilebilir."
            )
        }

        // 3) GNSS Donanımı ve Sağlayıcı
        checks += when {
            hardware != null && !hardware.hasGps -> PreFlightCheckItem(
                code = "GNSS",
                title = "GNSS Alıcısı",
                severity = PreFlightSeverity.FAIL,
                detail = "Cihazda donanımsal GPS alıcısı algılanmadı."
            )
            radio != null && !radio.gpsProviderEnabled && !config.isGhostMode() -> PreFlightCheckItem(
                code = "GNSS",
                title = "GNSS Sağlayıcısı",
                severity = PreFlightSeverity.WARN,
                detail = "Sistem Konum/GPS anahtarı kapalı."
            )
            else -> PreFlightCheckItem(
                code = "GNSS",
                title = "GNSS Hazırlığı",
                severity = PreFlightSeverity.PASS,
                detail = "GPS donanımı ve sağlayıcısı hazır."
            )
        }

        // 4) Aktif Modüllerin Eksik İzinleri
        val missingActive = permissions.filter {
            it.applicableOnThisSdk && it.neededByActiveModules && !it.granted
        }
        checks += if (missingActive.isEmpty()) {
            PreFlightCheckItem(
                code = "PERMS",
                title = "İzin Matrisi",
                severity = PreFlightSeverity.PASS,
                detail = "Aktif modüller için gereken tüm izinler onaylı."
            )
        } else {
            PreFlightCheckItem(
                code = "PERMS",
                title = "Eksik İzinler (${missingActive.size})",
                severity = PreFlightSeverity.FAIL,
                detail = missingActive.joinToString { it.rationale.label }
            )
        }

        // 5) SAF Depolama ve Çevrimdışı Paketler
        checks += when {
            config.isTrainingMode() -> PreFlightCheckItem(
                code = "SAF",
                title = "SAF / Disk Yazımı",
                severity = PreFlightSeverity.PASS,
                detail = "EĞİTİM modu aktif: disk yazımları kasıtlı olarak kilitli."
            )
            !safSummary.rootAccessible -> PreFlightCheckItem(
                code = "SAF",
                title = "SAF Veri Klasörü",
                severity = PreFlightSeverity.WARN,
                detail = "SAF kök klasörü bağlı değil; pinler ve izler yalnızca RAM'de tutulur."
            )
            safSummary.errors.isNotEmpty() -> PreFlightCheckItem(
                code = "SAF",
                title = "SAF Paket Hataları",
                severity = PreFlightSeverity.WARN,
                detail = "${safSummary.packs.size} paket hazır, ${safSummary.errors.size} paket hatası var."
            )
            else -> PreFlightCheckItem(
                code = "SAF",
                title = "SAF ve Bölge Paketleri",
                severity = PreFlightSeverity.PASS,
                detail = "SAF bağlı, ${safSummary.packs.size} çevrimdışı paket algılandı."
            )
        }

        // 6) Donanım Keystore & OPSEC
        val ksLevel = hardware?.keystoreLevel ?: KeystoreSecurityLevel.UNKNOWN
        checks += when {
            ksLevel == KeystoreSecurityLevel.STRONGBOX || ksLevel == KeystoreSecurityLevel.TEE_HARDWARE -> PreFlightCheckItem(
                code = "OPSEC",
                title = "Keystore ve Ekran Koruması",
                severity = if (config.flagSecureEnabled) PreFlightSeverity.PASS else PreFlightSeverity.WARN,
                detail = "${ksLevel.label} | FLAG_SECURE: ${if (config.flagSecureEnabled) "Açık" else "Kapalı"}"
            )
            else -> PreFlightCheckItem(
                code = "OPSEC",
                title = "Keystore Seviyesi",
                severity = PreFlightSeverity.WARN,
                detail = ksLevel.label
            )
        }

        // 7) Sensör Envanteri (Pusula / Barometre)
        if (hardware != null) {
            val missingSensors = buildList {
                if (!hardware.hasMagnetometer) add("Manyetometre")
                if (!hardware.hasBarometer) add("Barometre")
            }
            checks += if (missingSensors.isEmpty()) {
                PreFlightCheckItem(
                    code = "SENSORS",
                    title = "Navigasyon ve Meteo Sensörleri",
                    severity = PreFlightSeverity.PASS,
                    detail = "Manyetometre ve Barometre mevcut."
                )
            } else {
                PreFlightCheckItem(
                    code = "SENSORS",
                    title = "Kısmi Sensör Envanteri",
                    severity = PreFlightSeverity.WARN,
                    detail = "Eksik donanım (Sınıf B koşullu): ${missingSensors.joinToString()}"
                )
            }
        }

        val passCount = checks.count { it.severity == PreFlightSeverity.PASS }
        val warnCount = checks.count { it.severity == PreFlightSeverity.WARN }
        val failCount = checks.count { it.severity == PreFlightSeverity.FAIL }

        LiveDataFlowMonitor.logEvent(
            "PREFLIGHT",
            "Hazırlık kontrolü: $passCount tamam, $warnCount uyarı, $failCount kritik"
        )

        return PreFlightReport(
            timestampMs = System.currentTimeMillis(),
            profileCode = config.activeProfile.shortCode,
            readyForField = failCount == 0,
            passCount = passCount,
            warnCount = warnCount,
            failCount = failCount,
            items = checks
        )
    }
}
