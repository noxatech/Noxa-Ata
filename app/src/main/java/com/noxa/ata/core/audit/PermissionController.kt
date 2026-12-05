package com.noxa.ata.core.audit

import android.Manifest
import android.bluetooth.BluetoothManager
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.location.LocationManager
import android.net.Uri
import android.net.wifi.WifiManager
import android.os.Build
import android.os.PowerManager
import android.provider.Settings
import androidx.core.content.ContextCompat
import com.noxa.ata.core.model.ModuleId
import com.noxa.ata.core.model.NoxaCatalog
import com.noxa.ata.core.model.PermissionRationale

data class PermissionAuditRow(
    val rationale: PermissionRationale,
    val applicableOnThisSdk: Boolean,
    val granted: Boolean,
    val pendingRevokeOnKill: Boolean,
    val neededByActiveModules: Boolean
)

data class RadioHardwareStatus(
    val wifiEnabled: Boolean,
    val wifiScanThrottleEnabled: Boolean?,
    val bluetoothEnabled: Boolean?,
    val airplaneModeOn: Boolean,
    val gpsProviderEnabled: Boolean,
    val batteryOptimizationIgnored: Boolean
)

class PermissionController(context: Context) {

    private val appContext = context.applicationContext
    private val pendingRevocations = mutableSetOf<String>()

    fun isApplicableOnThisSdk(permission: String): Boolean = when (permission) {
        Manifest.permission.POST_NOTIFICATIONS -> Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU
        Manifest.permission.NEARBY_WIFI_DEVICES -> Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU
        Manifest.permission.BLUETOOTH_SCAN,
        Manifest.permission.BLUETOOTH_CONNECT -> Build.VERSION.SDK_INT >= Build.VERSION_CODES.S
        Manifest.permission.ACCESS_BACKGROUND_LOCATION -> Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q
        else -> true
    }

    fun isGranted(permission: String): Boolean {
        if (!isApplicableOnThisSdk(permission)) return true
        return ContextCompat.checkSelfPermission(
            appContext,
            permission
        ) == PackageManager.PERMISSION_GRANTED
    }

    fun missingPermissions(permissions: Collection<String>): List<String> =
        permissions
            .distinct()
            .filter { isApplicableOnThisSdk(it) && !isGranted(it) }

    fun missingPermissionsForModule(moduleId: ModuleId): List<String> {
        val descriptor = NoxaCatalog.findModule(moduleId) ?: return emptyList()
        return missingPermissions(descriptor.requiredPermissions)
    }

    /**
     * Kapatılan modüle ait izin başka hiçbir aktif modül tarafından kullanılmıyorsa
     * Android 13+ (API 33+) cihazlarda süreç sonlandığında iade edilmek üzere işaretlenir.
     */
    fun releaseUnusedPermissions(
        candidatePermissions: Collection<String>,
        stillEnabledModules: Set<ModuleId>
    ): List<String> {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) return emptyList()

        val stillRequired = NoxaCatalog.requiredPermissionsFor(stillEnabledModules)
        val releasable = candidatePermissions
            .distinct()
            .filter { it !in stillRequired }
            .filter { isApplicableOnThisSdk(it) && isGranted(it) }

        if (releasable.isEmpty()) return emptyList()

        val scheduled = runCatching {
            appContext.revokeSelfPermissionsOnKill(releasable)
            pendingRevocations.addAll(releasable)
            releasable
        }.getOrDefault(emptyList())

        return scheduled
    }

    fun auditPermissionMatrix(enabledModules: Set<ModuleId>): List<PermissionAuditRow> {
        val activeNeeded = NoxaCatalog.requiredPermissionsFor(enabledModules)
        return NoxaCatalog.permissionMatrix.map { rationale ->
            val applicable = isApplicableOnThisSdk(rationale.permission)
            val granted = isGranted(rationale.permission)
            if (granted && rationale.permission in activeNeeded) {
                pendingRevocations.remove(rationale.permission)
            }
            PermissionAuditRow(
                rationale = rationale,
                applicableOnThisSdk = applicable,
                granted = granted,
                pendingRevokeOnKill = rationale.permission in pendingRevocations && granted,
                neededByActiveModules = rationale.permission in activeNeeded
            )
        }
    }

    fun readRadioHardwareStatus(): RadioHardwareStatus {
        val wifiManager = appContext.getSystemService(Context.WIFI_SERVICE) as? WifiManager
        val wifiEnabled = runCatching { wifiManager?.isWifiEnabled == true }.getOrDefault(false)
        val scanThrottle: Boolean? = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R && wifiManager != null) {
            runCatching { wifiManager.isScanThrottleEnabled }.getOrNull()
        } else {
            null
        }

        val btManager = appContext.getSystemService(Context.BLUETOOTH_SERVICE) as? BluetoothManager
        val btEnabled: Boolean? = runCatching { btManager?.adapter?.isEnabled }.getOrNull()

        val airplaneMode = runCatching {
            Settings.Global.getInt(
                appContext.contentResolver,
                Settings.Global.AIRPLANE_MODE_ON,
                0
            ) != 0
        }.getOrDefault(false)

        val lm = appContext.getSystemService(Context.LOCATION_SERVICE) as? LocationManager
        val gpsEnabled = runCatching {
            lm?.isProviderEnabled(LocationManager.GPS_PROVIDER) == true
        }.getOrDefault(false)

        val pm = appContext.getSystemService(Context.POWER_SERVICE) as? PowerManager
        val batteryIgnored = runCatching {
            pm?.isIgnoringBatteryOptimizations(appContext.packageName) == true
        }.getOrDefault(false)

        return RadioHardwareStatus(
            wifiEnabled = wifiEnabled,
            wifiScanThrottleEnabled = scanThrottle,
            bluetoothEnabled = btEnabled,
            airplaneModeOn = airplaneMode,
            gpsProviderEnabled = gpsEnabled,
            batteryOptimizationIgnored = batteryIgnored
        )
    }

    fun buildAppDetailsSettingsIntent(): Intent =
        Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS).apply {
            data = Uri.fromParts("package", appContext.packageName, null)
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }

    fun buildWirelessPanelIntent(): Intent =
        Intent(Settings.ACTION_WIRELESS_SETTINGS).apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }

    fun buildWifiSettingsIntent(): Intent =
        Intent(Settings.ACTION_WIFI_SETTINGS).apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }

    fun buildBluetoothSettingsIntent(): Intent =
        Intent(Settings.ACTION_BLUETOOTH_SETTINGS).apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }

    fun buildLocationSettingsIntent(): Intent =
        Intent(Settings.ACTION_LOCATION_SOURCE_SETTINGS).apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }

    fun buildBatteryOptimizationIntent(): Intent =
        Intent(Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS).apply {
            data = Uri.parse("package:${appContext.packageName}")
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }

    fun buildDeveloperSettingsIntent(): Intent =
        Intent(Settings.ACTION_APPLICATION_DEVELOPMENT_SETTINGS).apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
}
