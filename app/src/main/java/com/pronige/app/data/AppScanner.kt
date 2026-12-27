package com.pronige.app.data

import android.content.Context
import android.content.pm.PackageInfo
import android.content.pm.PackageManager

data class AppInfo(
    val packageName: String,
    val label: String,
    /** dangerous permissions the app declares */
    val requested: List<String>,
    /** dangerous permissions currently granted to the app */
    val granted: List<String>,
    /** OS-critical (default home/dialer/SMS/keyboard or system component) — pronige never gates it */
    val critical: Boolean = false
)

object AppScanner {

    /** Runtime ("dangerous") permissions pronige can gate. */
    val DANGEROUS: Set<String> = setOf(
        "android.permission.CAMERA",
        "android.permission.RECORD_AUDIO",
        "android.permission.ACCESS_FINE_LOCATION",
        "android.permission.ACCESS_COARSE_LOCATION",
        "android.permission.ACCESS_BACKGROUND_LOCATION",
        "android.permission.READ_CONTACTS",
        "android.permission.WRITE_CONTACTS",
        "android.permission.READ_CALL_LOG",
        "android.permission.WRITE_CALL_LOG",
        "android.permission.READ_PHONE_STATE",
        "android.permission.CALL_PHONE",
        "android.permission.READ_SMS",
        "android.permission.SEND_SMS",
        "android.permission.RECEIVE_SMS",
        "android.permission.RECEIVE_MMS",
        "android.permission.READ_CALENDAR",
        "android.permission.WRITE_CALENDAR",
        "android.permission.READ_EXTERNAL_STORAGE",
        "android.permission.WRITE_EXTERNAL_STORAGE",
        "android.permission.READ_MEDIA_IMAGES",
        "android.permission.READ_MEDIA_VIDEO",
        "android.permission.READ_MEDIA_AUDIO",
        "android.permission.BLUETOOTH_SCAN",
        "android.permission.BLUETOOTH_CONNECT",
        "android.permission.ACTIVITY_RECOGNITION",
        "android.permission.BODY_SENSORS",
        "android.permission.BODY_SENSORS_BACKGROUND",
        "android.permission.POST_NOTIFICATIONS",
        "android.permission.NEARBY_WIFI_DEVICES"
    )

    private val SHORT = mapOf(
        "android.permission.CAMERA" to "Camera",
        "android.permission.RECORD_AUDIO" to "Microphone",
        "android.permission.ACCESS_FINE_LOCATION" to "Precise location",
        "android.permission.ACCESS_COARSE_LOCATION" to "Approx. location",
        "android.permission.ACCESS_BACKGROUND_LOCATION" to "Background location",
        "android.permission.READ_CONTACTS" to "Contacts",
        "android.permission.WRITE_CONTACTS" to "Contacts (write)",
        "android.permission.READ_CALL_LOG" to "Call log",
        "android.permission.WRITE_CALL_LOG" to "Call log (write)",
        "android.permission.READ_PHONE_STATE" to "Phone state",
        "android.permission.CALL_PHONE" to "Phone calls",
        "android.permission.READ_SMS" to "SMS",
        "android.permission.SEND_SMS" to "SMS (send)",
        "android.permission.RECEIVE_SMS" to "SMS (receive)",
        "android.permission.RECEIVE_MMS" to "MMS (receive)",
        "android.permission.READ_CALENDAR" to "Calendar",
        "android.permission.WRITE_CALENDAR" to "Calendar (write)",
        "android.permission.READ_EXTERNAL_STORAGE" to "Storage",
        "android.permission.WRITE_EXTERNAL_STORAGE" to "Storage (write)",
        "android.permission.READ_MEDIA_IMAGES" to "Photos",
        "android.permission.READ_MEDIA_VIDEO" to "Videos",
        "android.permission.READ_MEDIA_AUDIO" to "Audio files",
        "android.permission.BLUETOOTH_SCAN" to "Bluetooth scan",
        "android.permission.BLUETOOTH_CONNECT" to "Bluetooth connect",
        "android.permission.ACTIVITY_RECOGNITION" to "Physical activity",
        "android.permission.BODY_SENSORS" to "Body sensors",
        "android.permission.BODY_SENSORS_BACKGROUND" to "Body sensors (bg)",
        "android.permission.POST_NOTIFICATIONS" to "Notifications",
        "android.permission.NEARBY_WIFI_DEVICES" to "Nearby devices"
    )

    fun shortLabel(permission: String): String =
        SHORT[permission] ?: permission.substringAfterLast('.')

    /** All launchable third-party apps that declare at least one dangerous permission. */
    fun listApps(context: Context): List<AppInfo> {
        val pm = context.packageManager
        val self = context.packageName
        // Resolve the OS-critical set once per scan (current default home,
        // dialer, SMS app, keyboard + static system components) — membership
        // is a cheap set lookup from here on.
        val critical = SystemSafety.criticalNow(context)
        val result = mutableListOf<AppInfo>()
        val packages: List<PackageInfo> = try {
            pm.getInstalledPackages(PackageManager.GET_PERMISSIONS)
        } catch (e: Exception) {
            return result
        }
        for (pi in packages) {
            // One malformed package from an exotic ROM must not kill the scan.
            try {
                if (pi.packageName == self) continue
                if (pm.getLaunchIntentForPackage(pi.packageName) == null) continue
                val requested = pi.requestedPermissions?.toList() ?: continue
                val flags = pi.requestedPermissionsFlags ?: continue
                if (requested.none { it in DANGEROUS }) continue

                val granted = mutableListOf<String>()
                requested.forEachIndexed { i, p ->
                    if (p in DANGEROUS &&
                        flags[i] and PackageInfo.REQUESTED_PERMISSION_GRANTED != 0
                    ) {
                        granted.add(p)
                    }
                }

                val label = try {
                    pi.applicationInfo?.let { pm.getApplicationLabel(it).toString() }
                        ?: pi.packageName
                } catch (e: Exception) {
                    pi.packageName
                }

                result.add(
                    AppInfo(
                        packageName = pi.packageName,
                        label = label,
                        requested = requested.filter { it in DANGEROUS },
                        granted = granted,
                        critical = pi.packageName in critical
                    )
                )
            } catch (e: Exception) {
                // Skip this package, keep scanning.
            }
        }
        return result.sortedBy { it.label.lowercase() }
    }

    /** Dangerous permissions currently granted to one app. */
    fun grantedPermissions(context: Context, packageName: String): List<String> {
        val pm = context.packageManager
        return try {
            val pi = pm.getPackageInfo(packageName, PackageManager.GET_PERMISSIONS)
            val requested = pi.requestedPermissions ?: return emptyList()
            val flags = pi.requestedPermissionsFlags ?: return emptyList()
            requested.filterIndexed { i, p ->
                p in DANGEROUS &&
                    flags[i] and PackageInfo.REQUESTED_PERMISSION_GRANTED != 0
            }
        } catch (e: Exception) {
            emptyList()
        }
    }
}
