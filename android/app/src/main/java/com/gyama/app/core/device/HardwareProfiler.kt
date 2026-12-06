package com.gyama.app.core.device

import android.app.ActivityManager
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.os.BatteryManager
import android.os.Build
import android.os.PowerManager
import android.os.StatFs

/**
 * Real, on-device hardware/storage snapshot.
 *
 * Every value is measured through public Android APIs. When an API is not supported on the
 * running Android version (or an OEM blocks it), the value stays `null` and a reason is recorded
 * in [unsupportedReasons] instead of being invented.
 */
data class HardwareSnapshot(
    val totalStorageBytes: Long? = null,
    val availableStorageBytes: Long? = null,
    val totalRamBytes: Long? = null,
    val availableRamBytes: Long? = null,
    val isLowMemory: Boolean? = null,
    val cpuCoreCount: Int? = null,
    val supportedAbis: List<String> = emptyList(),
    val sdkInt: Int = Build.VERSION.SDK_INT,
    val androidRelease: String = Build.VERSION.RELEASE ?: "",
    val batteryPercent: Int? = null,
    val batteryCharging: Boolean? = null,
    val thermalStatus: String? = null,
    val networkConnected: Boolean? = null,
    val networkMetered: Boolean? = null,
    val networkTransport: String? = null,
    val capturedAtMillis: Long = System.currentTimeMillis(),
    val unsupportedReasons: List<String> = emptyList()
) {
    fun storageSummary(): String {
        val total = totalStorageBytes ?: return "Unavailable"
        val free = availableStorageBytes ?: return "Total ${formatBytes(total)} · free unavailable"
        return "Free ${formatBytes(free)} of ${formatBytes(total)}"
    }

    fun memorySummary(): String {
        val total = totalRamBytes ?: return "Unavailable"
        val free = availableRamBytes ?: return "Total ${formatBytes(total)} · available unavailable"
        return "Available ${formatBytes(free)} of ${formatBytes(total)}"
    }

    fun networkSummary(): String {
        val connected = networkConnected ?: return "Unavailable"
        if (!connected) return "Not connected"
        val transport = networkTransport ?: "Unknown transport"
        val metered = when (networkMetered) {
            true -> "metered"
            false -> "unmetered"
            null -> "metering unknown"
        }
        return "$transport · $metered"
    }

    companion object {
        fun formatBytes(bytes: Long): String {
            if (bytes < 0) return "Unavailable"
            if (bytes < 1024) return "$bytes B"
            val kb = bytes / 1024.0
            if (kb < 1024) return String.format("%.0f KB", kb)
            val mb = kb / 1024.0
            if (mb < 1024) return String.format("%.0f MB", mb)
            return String.format("%.1f GB", mb / 1024.0)
        }
    }
}

/** Reads live device stats. No permission is requested for storage, RAM, CPU, battery or thermal. */
class DeviceHardwareProfiler(private val context: Context) {

    fun capture(now: Long = System.currentTimeMillis()): HardwareSnapshot {
        val reasons = mutableListOf<String>()

        val storage = runCatching {
            val stat = StatFs(context.filesDir.absolutePath)
            stat.totalBytes to stat.availableBytes
        }.getOrElse {
            reasons += "Storage stats unavailable: ${it::class.java.simpleName}"
            null
        }

        val memory = runCatching {
            val am = context.getSystemService(Context.ACTIVITY_SERVICE) as ActivityManager
            val info = ActivityManager.MemoryInfo()
            am.getMemoryInfo(info)
            Triple(info.totalMem, info.availMem, info.lowMemory)
        }.getOrElse {
            reasons += "RAM stats unavailable: ${it::class.java.simpleName}"
            null
        }

        val cores = runCatching { Runtime.getRuntime().availableProcessors() }
            .getOrElse {
                reasons += "CPU core count unavailable"
                null
            }

        val battery = readBattery(reasons)
        val thermal = readThermalStatus(reasons)
        val network = readNetwork(reasons)

        return HardwareSnapshot(
            totalStorageBytes = storage?.first,
            availableStorageBytes = storage?.second,
            totalRamBytes = memory?.first,
            availableRamBytes = memory?.second,
            isLowMemory = memory?.third,
            cpuCoreCount = cores,
            supportedAbis = Build.SUPPORTED_ABIS?.toList().orEmpty(),
            sdkInt = Build.VERSION.SDK_INT,
            androidRelease = Build.VERSION.RELEASE ?: "",
            batteryPercent = battery?.first,
            batteryCharging = battery?.second,
            thermalStatus = thermal,
            networkConnected = network?.first,
            networkMetered = network?.second,
            networkTransport = network?.third,
            capturedAtMillis = now,
            unsupportedReasons = reasons.toList()
        )
    }

    private fun readBattery(reasons: MutableList<String>): Pair<Int, Boolean?>? {
        return runCatching {
            val bm = context.getSystemService(Context.BATTERY_SERVICE) as BatteryManager
            val level = bm.getIntProperty(BatteryManager.BATTERY_PROPERTY_CAPACITY)
            val sticky = context.registerReceiver(
                null,
                IntentFilter(Intent.ACTION_BATTERY_CHANGED)
            )
            val status = sticky?.getIntExtra(BatteryManager.EXTRA_STATUS, -1) ?: -1
            val charging = when (status) {
                BatteryManager.BATTERY_STATUS_CHARGING,
                BatteryManager.BATTERY_STATUS_FULL -> true
                BatteryManager.BATTERY_STATUS_DISCHARGING,
                BatteryManager.BATTERY_STATUS_NOT_CHARGING -> false
                else -> null
            }
            val safeLevel = if (level in 0..100) level else null
            if (safeLevel == null) reasons += "Battery level not reported by this device"
            safeLevel?.let { it to charging }
        }.getOrElse {
            reasons += "Battery stats unavailable: ${it::class.java.simpleName}"
            null
        }
    }

    private fun readThermalStatus(reasons: MutableList<String>): String? {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.Q) {
            reasons += "Thermal status requires Android 10 (API 29) or newer"
            return null
        }
        return runCatching {
            val pm = context.getSystemService(Context.POWER_SERVICE) as PowerManager
            when (pm.currentThermalStatus) {
                PowerManager.THERMAL_STATUS_NONE -> "NONE"
                PowerManager.THERMAL_STATUS_LIGHT -> "LIGHT"
                PowerManager.THERMAL_STATUS_MODERATE -> "MODERATE"
                PowerManager.THERMAL_STATUS_SEVERE -> "SEVERE"
                PowerManager.THERMAL_STATUS_CRITICAL -> "CRITICAL"
                PowerManager.THERMAL_STATUS_EMERGENCY -> "EMERGENCY"
                PowerManager.THERMAL_STATUS_SHUTDOWN -> "SHUTDOWN"
                else -> "UNKNOWN"
            }
        }.getOrElse {
            reasons += "Thermal status unavailable: ${it::class.java.simpleName}"
            null
        }
    }

    /**
     * Network status requires the normal `ACCESS_NETWORK_STATE` permission (no runtime prompt).
     * If it is missing the values stay null and the reason is recorded.
     */
    private fun readNetwork(reasons: MutableList<String>): Triple<Boolean, Boolean?, String?>? {
        return runCatching {
            val cm = context.getSystemService(Context.CONNECTIVITY_SERVICE) as ConnectivityManager
            val active = cm.activeNetwork
            if (active == null) {
                Triple(false, null, null)
            } else {
                val caps = cm.getNetworkCapabilities(active)
                if (caps == null) {
                    reasons += "Network capabilities unavailable"
                    Triple(true, null, null)
                } else {
                    val transport = when {
                        caps.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) -> "Wi-Fi"
                        caps.hasTransport(NetworkCapabilities.TRANSPORT_CELLULAR) -> "Cellular"
                        caps.hasTransport(NetworkCapabilities.TRANSPORT_ETHERNET) -> "Ethernet"
                        caps.hasTransport(NetworkCapabilities.TRANSPORT_VPN) -> "VPN"
                        caps.hasTransport(NetworkCapabilities.TRANSPORT_BLUETOOTH) -> "Bluetooth"
                        else -> "Other"
                    }
                    val metered = !caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_NOT_METERED)
                    Triple(true, metered, transport)
                }
            }
        }.getOrElse {
            reasons += "Network status unavailable: ${it::class.java.simpleName}"
            null
        }
    }
}
