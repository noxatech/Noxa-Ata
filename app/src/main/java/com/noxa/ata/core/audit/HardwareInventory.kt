package com.noxa.ata.core.audit

import android.Manifest
import android.annotation.SuppressLint
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.PackageManager
import android.hardware.Sensor
import android.hardware.SensorManager
import android.os.BatteryManager
import android.os.Build
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyInfo
import android.security.keystore.KeyProperties
import android.telephony.SubscriptionManager
import android.telephony.TelephonyManager
import androidx.core.content.ContextCompat
import com.noxa.ata.core.model.HardwareRequirement
import java.security.KeyStore
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.SecretKeyFactory
import kotlin.math.abs

enum class KeystoreSecurityLevel(val label: String) {
    STRONGBOX("StrongBox (Ayrık Güvenlik Çipi)"),
    TEE_HARDWARE("TEE (Donanım Destekli Keystore)"),
    SOFTWARE_ONLY("Yazılımsal Keystore (Donanım Yok)"),
    UNKNOWN("Doğrulanamadı")
}

enum class ThermalFlag(val label: String) {
    NORMAL("NORMAL"),
    COLD_RISK("SOĞUK RİSKİ"),
    HEAT_RISK("AŞIRI ISINMA")
}

data class SimSlotInfo(
    val slotIndex: Int,
    val subscriptionId: Int,
    val carrierName: String,
    val displayName: String,
    val mcc: String,
    val mnc: String
)

data class DualSimReport(
    val modemSlotCount: Int,
    val isDualSimCapable: Boolean,
    val readPermissionGranted: Boolean,
    val activeSims: List<SimSlotInfo>
)

data class ThermalBatteryState(
    val levelPercent: Int = -1,
    val tempCelsius: Float = 0f,
    val voltageMv: Int = 0,
    val isCharging: Boolean = false,
    val healthLabel: String = "Bilinmiyor",
    val currentNowSupported: Boolean = false,
    val currentMilliAmps: Float? = null,
    val statusFlag: ThermalFlag = ThermalFlag.NORMAL
)

data class HardwareReport(
    val deviceModel: String,
    val androidRelease: String,
    val sdkInt: Int,
    val primaryAbi: String,
    val hasGps: Boolean,
    val hasBarometer: Boolean,
    val hasMagnetometer: Boolean,
    val hasGyroscope: Boolean,
    val hasAccelerometer: Boolean,
    val hasRotationVector: Boolean,
    val hasStepCounter: Boolean,
    val hasTelephony: Boolean,
    val hasBle: Boolean,
    val hasWifiDirect: Boolean,
    val hasCameraFlash: Boolean,
    val hasMicrophone: Boolean,
    val hasStrongBoxFeature: Boolean,
    val keystoreLevel: KeystoreSecurityLevel,
    val currentNowSupported: Boolean,
    val dualSim: DualSimReport,
    val sensorLabels: Map<String, String>
) {
    fun isRequirementSatisfied(req: HardwareRequirement): Boolean = when (req) {
        HardwareRequirement.GPS -> hasGps
        HardwareRequirement.BAROMETER -> hasBarometer
        HardwareRequirement.MAGNETOMETER -> hasMagnetometer
        HardwareRequirement.GYROSCOPE -> hasGyroscope
        HardwareRequirement.ACCELEROMETER -> hasAccelerometer
        HardwareRequirement.STEP_COUNTER -> hasStepCounter
        HardwareRequirement.TELEPHONY -> hasTelephony
        HardwareRequirement.BLE -> hasBle
        HardwareRequirement.WIFI_DIRECT -> hasWifiDirect
        HardwareRequirement.CAMERA_FLASH -> hasCameraFlash
        HardwareRequirement.MICROPHONE -> hasMicrophone
    }

    fun missingRequirements(reqs: List<HardwareRequirement>): List<HardwareRequirement> =
        reqs.filterNot { isRequirementSatisfied(it) }
}

class HardwareInventory(context: Context) {

    private val appContext = context.applicationContext
    private var cachedKeystoreLevel: KeystoreSecurityLevel? = null

    fun probeHardware(): HardwareReport {
        val sm = appContext.getSystemService(Context.SENSOR_SERVICE) as SensorManager
        val pm = appContext.packageManager

        val baro = sm.getDefaultSensor(Sensor.TYPE_PRESSURE)
        val mag = sm.getDefaultSensor(Sensor.TYPE_MAGNETIC_FIELD)
        val gyro = sm.getDefaultSensor(Sensor.TYPE_GYROSCOPE)
        val accel = sm.getDefaultSensor(Sensor.TYPE_ACCELEROMETER)
        val rotVec = sm.getDefaultSensor(Sensor.TYPE_ROTATION_VECTOR)
        val step = sm.getDefaultSensor(Sensor.TYPE_STEP_COUNTER)

        val strongBoxFeature = Build.VERSION.SDK_INT >= Build.VERSION_CODES.P &&
            pm.hasSystemFeature(PackageManager.FEATURE_STRONGBOX_KEYSTORE)

        val keystoreLevel = cachedKeystoreLevel ?: probeKeystoreSecurity(strongBoxFeature).also {
            cachedKeystoreLevel = it
        }

        val currentNowProbe = readCurrentNowMicroAmps()
        val sensorLabels = linkedMapOf(
            "Barometre" to (baro?.let { "${it.name} (${it.vendor})" } ?: "YOK — METEO basınç katmanı gri"),
            "Manyetometre" to (mag?.let { "${it.name} (${it.vendor})" } ?: "YOK — Pusula devre dışı"),
            "Jiroskop" to (gyro?.let { "${it.name} (${it.vendor})" } ?: "YOK — Klinometre sınırlı"),
            "İvmeölçer" to (accel?.let { "${it.name} (${it.vendor})" } ?: "YOK"),
            "Rotasyon Vektörü" to (rotVec?.let { "${it.name} (${it.vendor})" } ?: "YOK"),
            "Adım Sayar" to (step?.let { "${it.name} (${it.vendor})" } ?: "YOK — Ölü hesap devre dışı")
        )

        return HardwareReport(
            deviceModel = "${Build.MANUFACTURER.uppercase()} ${Build.MODEL}",
            androidRelease = "Android ${Build.VERSION.RELEASE}",
            sdkInt = Build.VERSION.SDK_INT,
            primaryAbi = Build.SUPPORTED_ABIS.firstOrNull() ?: "unknown",
            hasGps = pm.hasSystemFeature(PackageManager.FEATURE_LOCATION_GPS),
            hasBarometer = baro != null,
            hasMagnetometer = mag != null,
            hasGyroscope = gyro != null,
            hasAccelerometer = accel != null,
            hasRotationVector = rotVec != null,
            hasStepCounter = step != null,
            hasTelephony = pm.hasSystemFeature(PackageManager.FEATURE_TELEPHONY),
            hasBle = pm.hasSystemFeature(PackageManager.FEATURE_BLUETOOTH_LE),
            hasWifiDirect = pm.hasSystemFeature(PackageManager.FEATURE_WIFI_DIRECT),
            hasCameraFlash = pm.hasSystemFeature(PackageManager.FEATURE_CAMERA_FLASH),
            hasMicrophone = pm.hasSystemFeature(PackageManager.FEATURE_MICROPHONE),
            hasStrongBoxFeature = strongBoxFeature,
            keystoreLevel = keystoreLevel,
            currentNowSupported = currentNowProbe != null,
            dualSim = probeDualSim(),
            sensorLabels = sensorLabels
        )
    }

    @SuppressLint("MissingPermission")
    fun probeDualSim(): DualSimReport {
        val tm = appContext.getSystemService(Context.TELEPHONY_SERVICE) as? TelephonyManager
        val slotCount = if (tm == null) {
            0
        } else if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            tm.activeModemCount
        } else {
            @Suppress("DEPRECATION")
            tm.phoneCount
        }

        val hasPerm = ContextCompat.checkSelfPermission(
            appContext,
            Manifest.permission.READ_PHONE_STATE
        ) == PackageManager.PERMISSION_GRANTED

        if (!hasPerm) {
            return DualSimReport(
                modemSlotCount = slotCount,
                isDualSimCapable = slotCount >= 2,
                readPermissionGranted = false,
                activeSims = emptyList()
            )
        }

        val sm = appContext.getSystemService(Context.TELEPHONY_SUBSCRIPTION_SERVICE) as? SubscriptionManager
        val activeList = runCatching { sm?.activeSubscriptionInfoList.orEmpty() }
            .getOrDefault(emptyList())
            .map { info ->
                val mccVal = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                    info.mccString ?: "--"
                } else {
                    @Suppress("DEPRECATION")
                    info.mcc.toString()
                }
                val mncVal = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                    info.mncString ?: "--"
                } else {
                    @Suppress("DEPRECATION")
                    info.mnc.toString()
                }
                SimSlotInfo(
                    slotIndex = info.simSlotIndex,
                    subscriptionId = info.subscriptionId,
                    carrierName = info.carrierName?.toString().orEmpty().ifBlank { "Operatör Bilinmiyor" },
                    displayName = info.displayName?.toString().orEmpty().ifBlank { "SIM ${info.simSlotIndex + 1}" },
                    mcc = mccVal,
                    mnc = mncVal
                )
            }
            .sortedBy { it.slotIndex }

        return DualSimReport(
            modemSlotCount = maxOf(slotCount, activeList.size),
            isDualSimCapable = slotCount >= 2 || activeList.size >= 2,
            readPermissionGranted = true,
            activeSims = activeList
        )
    }

    fun readBatteryThermal(coldLimitC: Float, hotLimitC: Float): ThermalBatteryState {
        val intent = appContext.registerReceiver(null, IntentFilter(Intent.ACTION_BATTERY_CHANGED))
        val level = intent?.getIntExtra(BatteryManager.EXTRA_LEVEL, -1) ?: -1
        val scale = intent?.getIntExtra(BatteryManager.EXTRA_SCALE, 100) ?: 100
        val pct = if (level >= 0 && scale > 0) (level * 100) / scale else -1
        val tempC = (intent?.getIntExtra(BatteryManager.EXTRA_TEMPERATURE, 0) ?: 0) / 10f
        val voltage = intent?.getIntExtra(BatteryManager.EXTRA_VOLTAGE, 0) ?: 0
        val status = intent?.getIntExtra(BatteryManager.EXTRA_STATUS, -1) ?: -1
        val charging = status == BatteryManager.BATTERY_STATUS_CHARGING ||
            status == BatteryManager.BATTERY_STATUS_FULL

        val healthLabel = when (intent?.getIntExtra(BatteryManager.EXTRA_HEALTH, -1) ?: -1) {
            BatteryManager.BATTERY_HEALTH_GOOD -> "İyi"
            BatteryManager.BATTERY_HEALTH_OVERHEAT -> "Aşırı Sıcak"
            BatteryManager.BATTERY_HEALTH_COLD -> "Soğuk"
            BatteryManager.BATTERY_HEALTH_DEAD -> "Arızalı"
            BatteryManager.BATTERY_HEALTH_OVER_VOLTAGE -> "Yüksek Voltaj"
            else -> "Bilinmiyor"
        }

        val currentMicroAmps = readCurrentNowMicroAmps()
        val currentMa = currentMicroAmps?.let { it / 1000f }

        val flag = when {
            tempC <= coldLimitC -> ThermalFlag.COLD_RISK
            tempC >= hotLimitC -> ThermalFlag.HEAT_RISK
            else -> ThermalFlag.NORMAL
        }

        return ThermalBatteryState(
            levelPercent = pct,
            tempCelsius = tempC,
            voltageMv = voltage,
            isCharging = charging,
            healthLabel = healthLabel,
            currentNowSupported = currentMicroAmps != null,
            currentMilliAmps = currentMa,
            statusFlag = flag
        )
    }

    private fun readCurrentNowMicroAmps(): Int? {
        val bm = appContext.getSystemService(Context.BATTERY_SERVICE) as? BatteryManager ?: return null
        val raw = runCatching {
            bm.getIntProperty(BatteryManager.BATTERY_PROPERTY_CURRENT_NOW)
        }.getOrNull() ?: return null

        if (raw == Int.MIN_VALUE || raw == 0 || abs(raw) > 20_000_000) {
            return null
        }
        return raw
    }

    private fun probeKeystoreSecurity(hasStrongBoxFeature: Boolean): KeystoreSecurityLevel {
        return runCatching {
            val alias = "noxa_ata_hw_probe_key"
            val ks = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
            val secretKey: SecretKey = if (ks.containsAlias(alias)) {
                ks.getKey(alias, null) as SecretKey
            } else {
                val kg = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, "AndroidKeyStore")
                val builder = KeyGenParameterSpec.Builder(
                    alias,
                    KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT
                )
                    .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                    .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                    .setKeySize(256)

                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P && hasStrongBoxFeature) {
                    runCatching { builder.setIsStrongBoxBacked(true) }
                }

                try {
                    kg.init(builder.build())
                    kg.generateKey()
                } catch (_: Exception) {
                    // StrongBox başarısız olursa otomatik TEE donanımına düş
                    val fallbackSpec = KeyGenParameterSpec.Builder(
                        alias,
                        KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT
                    )
                        .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                        .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                        .setKeySize(256)
                        .build()
                    kg.init(fallbackSpec)
                    kg.generateKey()
                }
            }

            val factory = SecretKeyFactory.getInstance(secretKey.algorithm, "AndroidKeyStore")
            val keyInfo = factory.getKeySpec(secretKey, KeyInfo::class.java) as KeyInfo

            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                when (keyInfo.securityLevel) {
                    KeyProperties.SECURITY_LEVEL_STRONGBOX -> KeystoreSecurityLevel.STRONGBOX
                    KeyProperties.SECURITY_LEVEL_TRUSTED_ENVIRONMENT -> KeystoreSecurityLevel.TEE_HARDWARE
                    KeyProperties.SECURITY_LEVEL_SOFTWARE -> KeystoreSecurityLevel.SOFTWARE_ONLY
                    else -> KeystoreSecurityLevel.UNKNOWN
                }
            } else {
                @Suppress("DEPRECATION")
                if (keyInfo.isInsideSecureHardware) {
                    if (hasStrongBoxFeature) KeystoreSecurityLevel.STRONGBOX else KeystoreSecurityLevel.TEE_HARDWARE
                } else {
                    KeystoreSecurityLevel.SOFTWARE_ONLY
                }
            }
        }.getOrDefault(KeystoreSecurityLevel.UNKNOWN)
    }
}
