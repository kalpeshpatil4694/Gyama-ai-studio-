package com.gyama.app.core.device

import android.content.Context
import com.gyama.app.core.factory.AndroidNativeBuildRunner
import com.gyama.app.core.factory.LocalAndroidNativeBuildRunner
import com.gyama.app.core.future.DeliveryCapability
import com.gyama.app.core.future.DeliveryCapabilityResolver

/**
 * Combined environment snapshot used by the general resource register.
 * Hardware, tool discovery and delivery capabilities are collected once per refresh so the
 * register, the UI and background workers all describe the same measured device state.
 */
data class ResourceEnvironmentSnapshot(
    val hardware: HardwareSnapshot,
    val tools: List<DetectedTool>,
    val deliveryCapabilities: List<DeliveryCapability>,
    val toolchainAvailable: Boolean,
    val toolchainMissingComponents: List<String>,
    val capturedAtMillis: Long
)

class GeneralResourceEnvironmentProbe(
    private val context: Context,
    private val buildRunner: AndroidNativeBuildRunner = LocalAndroidNativeBuildRunner(),
    private val toolRegistry: ToolDiscoveryRegistry = ToolDiscoveryRegistry(buildRunner)
) {

    fun capture(
        zipReady: Boolean = false,
        webPackageReady: Boolean = false,
        apkVerified: Boolean = false,
        now: Long = System.currentTimeMillis()
    ): ResourceEnvironmentSnapshot {
        val hardware = DeviceHardwareProfiler(context).capture(now)
        val tools = runCatching { toolRegistry.detect(now) }.getOrDefault(emptyList())
        val toolchain = runCatching { buildRunner.detectToolchain(null) }.getOrNull()
        val toolchainAvailable = toolchain?.available == true
        val missing = toolchain?.missingComponents.orEmpty()
        return ResourceEnvironmentSnapshot(
            hardware = hardware,
            tools = tools,
            deliveryCapabilities = DeliveryCapabilityResolver.resolve(
                toolchainAvailable = toolchainAvailable,
                zipReady = zipReady,
                webPackageReady = webPackageReady,
                apkVerified = apkVerified,
                missingComponents = missing
            ),
            toolchainAvailable = toolchainAvailable,
            toolchainMissingComponents = missing,
            capturedAtMillis = now
        )
    }
}
