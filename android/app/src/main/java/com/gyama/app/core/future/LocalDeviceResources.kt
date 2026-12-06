package com.gyama.app.core.future

import com.gyama.app.core.device.HardwareSnapshot
import com.gyama.app.core.device.ResourceEnvironmentSnapshot
import com.gyama.app.data.local.entity.GeneralResourceState
import com.gyama.app.data.local.entity.ResourcePlatformScope
import com.gyama.app.data.local.entity.ResourceRegisterCategory
import com.gyama.app.data.local.entity.ResourceRegisterEntity
import com.gyama.app.data.local.entity.ResourceTierPolicy
import com.gyama.app.data.local.entity.ResourceVerificationStatus

/**
 * The five display groups requested for the general resource register.
 * Legacy Batch 1/2 categories are mapped (never rewritten) into these groups.
 */
enum class GeneralResourceGroup(val titleEn: String, val titleMr: String) {
    TOOLS_SOFTWARE("Tools & Software", "साधने आणि सॉफ्टवेअर"),
    APIS_SERVICES("APIs & Services", "API आणि सेवा"),
    BUILD_EXECUTION("Build & Execution Environments", "बिल्ड आणि अंमलबजावणी वातावरण"),
    CLOUD_STORAGE("Cloud & Storage", "क्लाउड आणि साठवण"),
    HARDWARE_LOCAL("Hardware & Local Resources", "हार्डवेअर आणि स्थानिक संसाधने");

    companion object {
        // On-device hardware rows use their own category marker; the persisted legacy
        // ResourceRegisterCategory enum is intentionally left unchanged for compatibility.
        const val HARDWARE_CATEGORY = "HARDWARE_LOCAL"

        fun of(category: String): GeneralResourceGroup = when (category) {
            HARDWARE_CATEGORY -> HARDWARE_LOCAL
            "TOOLS_SOFTWARE" -> TOOLS_SOFTWARE
            "APIS_SERVICES" -> APIS_SERVICES
            "BUILD_EXECUTION" -> BUILD_EXECUTION
            "CLOUD_STORAGE" -> CLOUD_STORAGE
            ResourceRegisterCategory.COMPUTE_CI.name,
            ResourceRegisterCategory.MONITORING_DISTRIBUTION.name -> BUILD_EXECUTION
            ResourceRegisterCategory.HOSTING_EDGE.name,
            ResourceRegisterCategory.DATABASE_STORAGE.name -> CLOUD_STORAGE
            ResourceRegisterCategory.AUTH_DOMAINS_SECRETS.name -> APIS_SERVICES
            else -> TOOLS_SOFTWARE
        }
    }
}

/**
 * On-device hardware resources built strictly from measured values.
 * These are re-measured on every refresh and always locally verified (no network involved).
 */
object LocalDeviceResources {

    const val STORAGE_ID = "local_device_storage"
    const val MEMORY_ID = "local_device_memory"
    const val COMPUTE_ID = "local_device_compute"
    const val NETWORK_ID = "local_device_network"

    val ids: Set<String> = setOf(STORAGE_ID, MEMORY_ID, COMPUTE_ID, NETWORK_ID)

    fun entries(snapshot: ResourceEnvironmentSnapshot, now: Long = snapshot.capturedAtMillis): List<ResourceRegisterEntity> {
        val hw = snapshot.hardware
        return listOf(
            ResourceRegisterEntity(
                id = STORAGE_ID,
                category = GeneralResourceGroup.HARDWARE_CATEGORY,
                providerName = "Device Storage",
                serviceType = "Local Internal Storage (app data partition)",
                tierPolicy = ResourceTierPolicy.OPEN_SOURCE.name,
                status = "VERIFIED_FREE",
                endpointUrl = "local://device/storage",
                freeLimitSummary = "On-device storage, no external cost",
                lastCheckedAt = now,
                state = GeneralResourceState.AVAILABLE.name,
                verificationStatus = ResourceVerificationStatus.VERIFIED.name,
                isVerified = true,
                lastVerifiedAt = now,
                lastHealthCheckAt = now,
                capacitySummary = hw.storageSummary(),
                usageSummary = hw.availableStorageBytes?.let { "Free ${HardwareSnapshot.formatBytes(it)}" } ?: "Unavailable",
                capabilitiesCsv = "LOCAL_FILE_STORAGE,FACTORY_WORKSPACES",
                platformScope = ResourcePlatformScope.ANDROID_LOCAL.name,
                createdAt = now,
                updatedAt = now
            ),
            ResourceRegisterEntity(
                id = MEMORY_ID,
                category = GeneralResourceGroup.HARDWARE_CATEGORY,
                providerName = "Device Memory",
                serviceType = "RAM headroom for factory + AI workloads",
                tierPolicy = ResourceTierPolicy.OPEN_SOURCE.name,
                status = "VERIFIED_FREE",
                endpointUrl = "local://device/memory",
                freeLimitSummary = "On-device RAM, no external cost",
                lastCheckedAt = now,
                state = GeneralResourceState.AVAILABLE.name,
                verificationStatus = ResourceVerificationStatus.VERIFIED.name,
                isVerified = true,
                lastVerifiedAt = now,
                lastHealthCheckAt = now,
                capacitySummary = hw.memorySummary(),
                usageSummary = when (hw.isLowMemory) {
                    true -> "Low-memory state reported by Android"
                    false -> "Normal memory state"
                    null -> "Memory pressure unknown"
                },
                capabilitiesCsv = "LOCAL_COMPUTE_BUDGET",
                platformScope = ResourcePlatformScope.ANDROID_LOCAL.name,
                createdAt = now,
                updatedAt = now
            ),
            ResourceRegisterEntity(
                id = COMPUTE_ID,
                category = GeneralResourceGroup.HARDWARE_CATEGORY,
                providerName = "Device CPU & Platform",
                serviceType = "Local CPU, ABI, SDK and thermal/battery state",
                tierPolicy = ResourceTierPolicy.OPEN_SOURCE.name,
                status = "VERIFIED_FREE",
                endpointUrl = "local://device/cpu",
                freeLimitSummary = "On-device compute, no external cost",
                lastCheckedAt = now,
                state = GeneralResourceState.AVAILABLE.name,
                verificationStatus = ResourceVerificationStatus.VERIFIED.name,
                isVerified = true,
                lastVerifiedAt = now,
                lastHealthCheckAt = now,
                capacitySummary = buildString {
                    append("${hw.cpuCoreCount ?: 0} CPU cores")
                    if (hw.supportedAbis.isNotEmpty()) append(" · ${hw.supportedAbis.joinToString("/")}")
                    append(" · Android ${hw.androidRelease} (SDK ${hw.sdkInt})")
                },
                usageSummary = buildString {
                    append("Battery: ${hw.batteryPercent?.let { "$it%" } ?: "unavailable"}")
                    append(" · Thermal: ${hw.thermalStatus ?: "unsupported"}")
                    if (hw.unsupportedReasons.isNotEmpty()) {
                        append(" · ${hw.unsupportedReasons.joinToString("; ")}")
                    }
                },
                capabilitiesCsv = "LOCAL_CPU,LOCAL_RUNTIME",
                platformScope = ResourcePlatformScope.ANDROID_LOCAL.name,
                createdAt = now,
                updatedAt = now
            ),
            ResourceRegisterEntity(
                id = NETWORK_ID,
                category = GeneralResourceGroup.HARDWARE_CATEGORY,
                providerName = "Device Network",
                serviceType = "Connectivity and metering status",
                tierPolicy = ResourceTierPolicy.OPEN_SOURCE.name,
                status = "VERIFIED_FREE",
                endpointUrl = "local://device/network",
                freeLimitSummary = "Existing user connection; GYAMA uses no paid data",
                lastCheckedAt = now,
                state = if (hw.networkConnected == true) {
                    GeneralResourceState.CONNECTED.name
                } else if (hw.networkConnected == false) {
                    GeneralResourceState.NOT_CONNECTED.name
                } else {
                    GeneralResourceState.UNKNOWN.name
                },
                verificationStatus = if (hw.networkConnected != null) {
                    ResourceVerificationStatus.VERIFIED.name
                } else {
                    ResourceVerificationStatus.UNVERIFIED.name
                },
                isVerified = hw.networkConnected != null,
                lastVerifiedAt = now.takeIf { hw.networkConnected != null },
                lastHealthCheckAt = now,
                capacitySummary = hw.networkSummary(),
                usageSummary = if (hw.networkMetered == true) "Metered connection in use" else "Metering not reported",
                capabilitiesCsv = "NETWORK_STATUS",
                platformScope = ResourcePlatformScope.ANDROID_LOCAL.name,
                createdAt = now,
                updatedAt = now
            )
        )
    }
}
