package com.gyama.app.core.future

/**
 * Batch 2B: delivery capability reporting.
 *
 * A source ZIP export is NOT proof of APK build capability. These four capabilities are always
 * resolved and displayed independently so GYAMA can never claim an APK was buildable when only
 * ZIP packaging was possible.
 */
enum class DeliveryCapabilityKind {
    SOURCE_ZIP_EXPORT,
    WEB_PROJECT_PACKAGING,
    ANDROID_APK_BUILD,
    APK_VERIFICATION
}

enum class DeliveryCapabilityLevel {
    AVAILABLE,
    VERIFIED,
    NOT_AVAILABLE,
    BLOCKED_MISSING_TOOLCHAIN,
    REQUIRES_EXTERNAL_FREE_ENVIRONMENT
}

data class DeliveryCapability(
    val kind: DeliveryCapabilityKind,
    val level: DeliveryCapabilityLevel,
    val summary: String,
    val requiredEnvironment: String = "",
    val verifiedLocally: Boolean = false
) {
    fun isUsable(): Boolean = level == DeliveryCapabilityLevel.AVAILABLE || level == DeliveryCapabilityLevel.VERIFIED
}

object DeliveryCapabilityResolver {

    const val EXTERNAL_FREE_BUILD_ENV =
        "Free external build environment: GitHub Actions free runner or a desktop with JDK 17 + Android SDK + Gradle"

    fun resolve(
        toolchainAvailable: Boolean,
        zipReady: Boolean = false,
        webPackageReady: Boolean = false,
        apkVerified: Boolean = false,
        missingComponents: List<String> = emptyList()
    ): List<DeliveryCapability> = listOf(
        DeliveryCapability(
            kind = DeliveryCapabilityKind.SOURCE_ZIP_EXPORT,
            level = if (zipReady) DeliveryCapabilityLevel.VERIFIED else DeliveryCapabilityLevel.AVAILABLE,
            summary = if (zipReady) {
                "Local source ZIP exported and checksummed on-device."
            } else {
                "Local source ZIP export is available on-device (no toolchain required)."
            },
            verifiedLocally = zipReady
        ),
        DeliveryCapability(
            kind = DeliveryCapabilityKind.WEB_PROJECT_PACKAGING,
            level = if (webPackageReady) DeliveryCapabilityLevel.VERIFIED else DeliveryCapabilityLevel.AVAILABLE,
            summary = if (webPackageReady) {
                "Portable web bundle packaged and verified on-device."
            } else {
                "Portable web bundle packaging is available on-device."
            },
            verifiedLocally = webPackageReady
        ),
        DeliveryCapability(
            kind = DeliveryCapabilityKind.ANDROID_APK_BUILD,
            level = if (toolchainAvailable) {
                DeliveryCapabilityLevel.AVAILABLE
            } else {
                DeliveryCapabilityLevel.BLOCKED_MISSING_TOOLCHAIN
            },
            summary = if (toolchainAvailable) {
                "JDK 17 + Android SDK + Gradle detected; APK build can run in this environment."
            } else {
                "APK build is not possible in this environment" +
                    (if (missingComponents.isEmpty()) "" else " (missing: ${missingComponents.joinToString(", ")})") +
                    ". Use the free external build environment."
            },
            requiredEnvironment = if (toolchainAvailable) "" else EXTERNAL_FREE_BUILD_ENV,
            verifiedLocally = false
        ),
        DeliveryCapability(
            kind = DeliveryCapabilityKind.APK_VERIFICATION,
            level = if (apkVerified) DeliveryCapabilityLevel.VERIFIED else DeliveryCapabilityLevel.AVAILABLE,
            summary = if (apkVerified) {
                "APK verified locally (ZIP/DEX/manifest/SHA-256 checks passed)."
            } else {
                "On-device APK verification is available (requires a real APK file to verify)."
            },
            requiredEnvironment = if (apkVerified) "" else "A real APK artifact produced by a compatible build environment",
            verifiedLocally = apkVerified
        )
    )
}
