package com.noxa.ata.core.config

import com.noxa.ata.core.model.ModuleClass
import com.noxa.ata.core.model.ModuleId
import com.noxa.ata.core.model.NoxaCatalog
import com.noxa.ata.core.model.ScenarioProfile
import kotlinx.serialization.Serializable

@Serializable
enum class VisualMode(val label: String) {
    DARK_STANDARD("Standart Koyu"),
    NIGHT_RED("Gece Görüşü (Kırmızı)"),
    SUNLIGHT_CONTRAST("Güneş / Kar Kontrast")
}

@Serializable
enum class CoordFormat(val label: String) {
    MGRS("MGRS"),
    WGS84_DD("WGS84 (DD)"),
    WGS84_DMS("WGS84 (DMS)"),
    UTM("UTM"),
    MAIDENHEAD("Maidenhead")
}

@Serializable
enum class AngleUnit(val label: String) {
    DEGREES_360("360° Derece"),
    NATO_MILS_6400("6400 NATO Mil"),
    GRADS_400("400 Grad")
}

@Serializable
enum class UnitSystem(val label: String) {
    METRIC("Metrik (m / km/s / °C)"),
    IMPERIAL("Emperyal (ft / mph / °F)"),
    NAUTICAL("Denizcilik (NM / kn / °C)")
}

@Serializable
enum class VolumeKeyAction(val label: String) {
    NONE("Devre Dışı"),
    DROP_QUICK_PIN("Hızlı Konum Pini Kaydet"),
    TOGGLE_COMPASS_LOCK("Pusula Kilidi Aç/Kapat"),
    TOGGLE_TORCH_SOS("Flaş SOS Başlat/Durdur"),
    DIM_SCREEN_MIN("Ekran Parlaklığını En Düşüğe Al")
}

@Serializable
data class ThresholdTuning(
    val gpsIntervalSec: Int = 10,
    val gpsMinDistanceMeters: Float = 10f,
    val hdopWarningLimit: Float = 3.0f,
    val cellLogIntervalSec: Int = 30,
    val weakSignalDbm: Int = -110,
    val imsiAnomalySensitivity: Int = 2,
    val coldBatteryAlertC: Float = 2.0f,
    val hotBatteryAlertC: Float = 42.0f,
    val autoLast20Percent: Int = 20,
    val maxBrightnessCap: Float = 0.80f,
    val morseDotDurationMs: Int = 180,
    val deadManTimeoutMin: Int = 180,
    val deadManCancelCountdownSec: Int = 300,
    val auditRefreshIntervalSec: Int = 30,
    val volumeUpAction: VolumeKeyAction = VolumeKeyAction.DROP_QUICK_PIN,
    val volumeDownAction: VolumeKeyAction = VolumeKeyAction.TOGGLE_COMPASS_LOCK
) {
    fun sanitized(): ThresholdTuning = copy(
        gpsIntervalSec = gpsIntervalSec.coerceIn(1, 1800),
        gpsMinDistanceMeters = gpsMinDistanceMeters.coerceIn(0f, 500f),
        hdopWarningLimit = hdopWarningLimit.coerceIn(1.0f, 15.0f),
        cellLogIntervalSec = cellLogIntervalSec.coerceIn(15, 600),
        weakSignalDbm = weakSignalDbm.coerceIn(-140, -60),
        imsiAnomalySensitivity = imsiAnomalySensitivity.coerceIn(1, 3),
        coldBatteryAlertC = coldBatteryAlertC.coerceIn(-20f, 15f),
        hotBatteryAlertC = hotBatteryAlertC.coerceIn(32f, 55f),
        autoLast20Percent = autoLast20Percent.coerceIn(5, 50),
        maxBrightnessCap = maxBrightnessCap.coerceIn(0.05f, 1.0f),
        morseDotDurationMs = morseDotDurationMs.coerceIn(100, 1000),
        deadManTimeoutMin = deadManTimeoutMin.coerceIn(10, 1440),
        deadManCancelCountdownSec = deadManCancelCountdownSec.coerceIn(30, 900),
        auditRefreshIntervalSec = auditRefreshIntervalSec.coerceIn(5, 120)
    )
}

@Serializable
data class AppConfig(
    val activeProfile: ScenarioProfile = ScenarioProfile.DAG_KIS,
    val expertModeUnlocked: Boolean = false,
    val visualMode: VisualMode = VisualMode.DARK_STANDARD,
    val coordFormat: CoordFormat = CoordFormat.MGRS,
    val angleUnit: AngleUnit = AngleUnit.DEGREES_360,
    val unitSystem: UnitSystem = UnitSystem.METRIC,
    val useUtcTime: Boolean = false,
    val flagSecureEnabled: Boolean = true,
    val allowMockLocationsInTraining: Boolean = true,
    val backgroundEngineEnabled: Boolean = false,
    val safRootTreeUri: String? = null,
    val emergencySmsNumber: String = "",
    val emergencySmsTemplate: String = "[NOXA_ATA] {PROFILE} | MGRS:{MGRS} | ALT:{ALT}m | BAT:{BAT}% ({TEMP}C)",
    val enabledModules: Set<ModuleId> = defaultEnabledModules(),
    val tuning: ThresholdTuning = ThresholdTuning()
) {
    fun isModuleEnabled(id: ModuleId): Boolean {
        val descriptor = NoxaCatalog.findModule(id) ?: return false
        if (descriptor.primaryClass == ModuleClass.D_EXCLUDED) return false
        return id in enabledModules
    }

    fun isTrainingMode(): Boolean = activeProfile == ScenarioProfile.EGITIM

    fun isGhostMode(): Boolean = activeProfile == ScenarioProfile.HAYALET

    fun toggleModule(id: ModuleId, enabled: Boolean): AppConfig {
        val descriptor = NoxaCatalog.findModule(id) ?: return this
        if (descriptor.primaryClass == ModuleClass.D_EXCLUDED) return this
        val updated = if (enabled) enabledModules + id else enabledModules - id
        return copy(enabledModules = updated)
    }

    fun applyScenarioProfile(profile: ScenarioProfile): AppConfig = when (profile) {
        ScenarioProfile.DAG_KIS -> copy(
            activeProfile = profile,
            visualMode = VisualMode.DARK_STANDARD,
            unitSystem = UnitSystem.METRIC,
            enabledModules = setOf(
                ModuleId.GEOINT,
                ModuleId.NAV,
                ModuleId.SIGINT,
                ModuleId.COMINT,
                ModuleId.METEO,
                ModuleId.PHYSICAL_SENSORS,
                ModuleId.OPSEC,
                ModuleId.POWER,
                ModuleId.VAULT
            ),
            tuning = tuning.copy(
                gpsIntervalSec = 10,
                cellLogIntervalSec = 30,
                hdopWarningLimit = 2.8f,
                coldBatteryAlertC = 2.0f,
                hotBatteryAlertC = 42.0f,
                maxBrightnessCap = 0.75f
            )
        )

        ScenarioProfile.KENT -> copy(
            activeProfile = profile,
            visualMode = VisualMode.DARK_STANDARD,
            unitSystem = UnitSystem.METRIC,
            enabledModules = setOf(
                ModuleId.GEOINT,
                ModuleId.NAV,
                ModuleId.SIGINT,
                ModuleId.OSINT,
                ModuleId.OPSEC,
                ModuleId.POWER,
                ModuleId.VAULT
            ),
            tuning = tuning.copy(
                gpsIntervalSec = 15,
                cellLogIntervalSec = 20,
                imsiAnomalySensitivity = 3,
                maxBrightnessCap = 0.85f
            )
        )

        ScenarioProfile.KIYI -> copy(
            activeProfile = profile,
            visualMode = VisualMode.SUNLIGHT_CONTRAST,
            unitSystem = UnitSystem.NAUTICAL,
            enabledModules = setOf(
                ModuleId.GEOINT,
                ModuleId.NAV,
                ModuleId.SIGINT,
                ModuleId.COMINT,
                ModuleId.METEO,
                ModuleId.POWER,
                ModuleId.VAULT
            ),
            tuning = tuning.copy(
                gpsIntervalSec = 15,
                cellLogIntervalSec = 60,
                hotBatteryAlertC = 40.0f,
                maxBrightnessCap = 1.0f
            )
        )

        ScenarioProfile.GECE -> copy(
            activeProfile = profile,
            visualMode = VisualMode.NIGHT_RED,
            tuning = tuning.copy(
                gpsIntervalSec = 15,
                maxBrightnessCap = 0.15f
            )
        )

        ScenarioProfile.HAYALET -> copy(
            activeProfile = profile,
            visualMode = VisualMode.DARK_STANDARD,
            backgroundEngineEnabled = false,
            enabledModules = setOf(
                ModuleId.GEOINT,
                ModuleId.NAV,
                ModuleId.METEO,
                ModuleId.OPSEC,
                ModuleId.POWER,
                ModuleId.VAULT
            ),
            tuning = tuning.copy(
                gpsIntervalSec = 30,
                maxBrightnessCap = 0.50f
            )
        )

        ScenarioProfile.SON_20 -> copy(
            activeProfile = profile,
            visualMode = VisualMode.DARK_STANDARD,
            enabledModules = setOf(
                ModuleId.GEOINT,
                ModuleId.COMINT,
                ModuleId.OPSEC,
                ModuleId.POWER
            ),
            tuning = tuning.copy(
                gpsIntervalSec = 300,
                cellLogIntervalSec = 300,
                maxBrightnessCap = 0.20f,
                auditRefreshIntervalSec = 60
            )
        )

        ScenarioProfile.EGITIM -> copy(
            activeProfile = profile,
            backgroundEngineEnabled = false,
            allowMockLocationsInTraining = true
        )

        ScenarioProfile.UZMAN -> copy(
            activeProfile = profile,
            expertModeUnlocked = true
        )
    }.sanitized()

    fun sanitized(): AppConfig {
        val validIds = NoxaCatalog.operationalModules().map { it.id }.toSet()
        return copy(
            enabledModules = enabledModules.intersect(validIds),
            tuning = tuning.sanitized()
        )
    }

    companion object {
        fun defaultEnabledModules(): Set<ModuleId> =
            NoxaCatalog.operationalModules()
                .filter { it.defaultEnabled }
                .map { it.id }
                .toSet()
    }
}
