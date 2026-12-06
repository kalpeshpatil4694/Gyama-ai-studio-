package com.gyama.app.core.device

import android.webkit.WebView
import com.gyama.app.core.factory.AndroidNativeBuildRunner
import com.gyama.app.core.factory.AndroidToolchainStatus
import com.gyama.app.core.factory.LocalAndroidNativeBuildRunner
import java.io.File

enum class ToolInstallStatus {
    INSTALLED,
    NOT_INSTALLED,
    UNKNOWN
}

/**
 * Every tool is tagged with where it can actually run. GYAMA is an Android app, so a
 * desktop/JDK toolchain must never be reported as installed on the phone itself.
 */
enum class ToolPlatformScope {
    ANDROID_RUNTIME,
    HOST_ONLY
}

data class DetectedTool(
    val id: String,
    val displayName: String,
    val status: ToolInstallStatus,
    val detectedVersion: String? = null,
    val detectionMethod: String,
    val platformScope: ToolPlatformScope,
    val compatiblePlatforms: String,
    val requiredDependencies: List<String> = emptyList(),
    val capabilities: List<String> = emptyList(),
    val lastVerifiedAtMillis: Long,
    val note: String = ""
)

/**
 * Structured, honest discovery for JDK/SDK/Gradle/AAPT2/ADB/Git/Node/npm/Python/Docker/WebView.
 *
 * - Android WebView is genuinely detected via [WebView.getCurrentWebViewPackage].
 * - JDK/SDK/Gradle/AAPT2/ADB are only reported INSTALLED when the local toolchain detector
 *   actually finds them (possible only on a host JVM, never on the Android runtime).
 * - Git/Node/npm/Python/Docker cannot be executed from an Android app sandbox, so they stay
 *   UNKNOWN/HOST_ONLY instead of being claimed as installed.
 * - Nothing is ever installed automatically; installation always requires founder approval.
 */
class ToolDiscoveryRegistry(
    private val buildRunner: AndroidNativeBuildRunner = LocalAndroidNativeBuildRunner(),
    private val isAndroidDeviceRuntime: Boolean = defaultIsAndroidDeviceRuntime(),
    private val webViewPackageProvider: () -> Pair<String, String?>? = ::readWebViewPackage
) {

    fun detect(now: Long = System.currentTimeMillis()): List<DetectedTool> {
        val toolchain = runCatching { buildRunner.detectToolchain(null) }
            .getOrElse {
                AndroidToolchainStatus(
                    available = false,
                    missingComponents = listOf("Toolchain detection unavailable"),
                    summary = "Toolchain detection unavailable: ${it::class.java.simpleName}"
                )
            }

        return listOf(
            jdkTool(toolchain, now),
            androidSdkTool(toolchain, now),
            gradleTool(toolchain, now),
            simpleToolchainTool(
                id = "aapt2",
                name = "AAPT2",
                path = toolchain.aapt2Executable,
                now = now,
                dependencies = listOf("Android SDK Build-Tools"),
                capabilities = listOf("Android resource compilation", "APK manifest inspection")
            ),
            simpleToolchainTool(
                id = "adb",
                name = "ADB",
                path = toolchain.adbExecutable,
                now = now,
                dependencies = listOf("Android SDK Platform-Tools"),
                capabilities = listOf("Device install/debug commands")
            ),
            hostShellTool("git", "Git", now, listOf("Install on the host/CI runner"), listOf("Source control")),
            hostShellTool("node", "Node.js", now, listOf("Install on the host/CI runner"), listOf("JavaScript runtime")),
            hostShellTool("npm", "npm", now, listOf("Node.js"), listOf("JavaScript package management")),
            hostShellTool("python", "Python", now, listOf("Install on the host/CI runner"), listOf("Scripting utilities")),
            hostShellTool("docker", "Docker", now, listOf("Container runtime on the host/CI runner"), listOf("Isolated build containers")),
            androidWebViewTool(now)
        )
    }

    private fun jdkTool(toolchain: AndroidToolchainStatus, now: Long): DetectedTool {
        if (isAndroidDeviceRuntime) {
            return DetectedTool(
                id = "jdk17",
                displayName = "Java / JDK 17",
                status = ToolInstallStatus.NOT_INSTALLED,
                detectedVersion = null,
                detectionMethod = "Android runtime check (ART cannot host javac)",
                platformScope = ToolPlatformScope.HOST_ONLY,
                compatiblePlatforms = "Desktop JVM / CI runner",
                requiredDependencies = listOf("JDK 17 (JAVA_HOME)"),
                capabilities = listOf("Compile Kotlin/Java sources"),
                lastVerifiedAtMillis = now,
                note = "Not present on this Android device. Required only for host/CI APK builds."
            )
        }
        val installed = toolchain.javaHome.isNotBlank()
        return DetectedTool(
            id = "jdk17",
            displayName = "Java / JDK 17",
            status = if (installed) ToolInstallStatus.INSTALLED else ToolInstallStatus.NOT_INSTALLED,
            detectedVersion = if (installed) readJavaVersion(toolchain.javaHome) else null,
            detectionMethod = "JAVA_HOME environment probe",
            platformScope = ToolPlatformScope.HOST_ONLY,
            compatiblePlatforms = "Desktop JVM / CI runner",
            requiredDependencies = emptyList(),
            capabilities = listOf("Compile Kotlin/Java sources", "Run Gradle"),
            lastVerifiedAtMillis = now
        )
    }

    private fun androidSdkTool(toolchain: AndroidToolchainStatus, now: Long): DetectedTool {
        val installed = !isAndroidDeviceRuntime && toolchain.androidHome.isNotBlank()
        return DetectedTool(
            id = "android_sdk",
            displayName = "Android SDK",
            status = when {
                installed -> ToolInstallStatus.INSTALLED
                isAndroidDeviceRuntime -> ToolInstallStatus.NOT_INSTALLED
                else -> ToolInstallStatus.NOT_INSTALLED
            },
            detectedVersion = null,
            detectionMethod = "ANDROID_HOME / ANDROID_SDK_ROOT probe",
            platformScope = ToolPlatformScope.HOST_ONLY,
            compatiblePlatforms = "Desktop JVM / CI runner",
            requiredDependencies = listOf("JDK 17"),
            capabilities = listOf("Platform/build-tools for APK compilation"),
            lastVerifiedAtMillis = now,
            note = if (installed) toolchain.androidHome else "Not found on this device runtime."
        )
    }

    private fun gradleTool(toolchain: AndroidToolchainStatus, now: Long): DetectedTool {
        val installed = !isAndroidDeviceRuntime && toolchain.gradleExecutable.isNotBlank()
        return DetectedTool(
            id = "gradle",
            displayName = "Gradle",
            status = if (installed) ToolInstallStatus.INSTALLED else ToolInstallStatus.NOT_INSTALLED,
            detectedVersion = null,
            detectionMethod = "Gradle executable / project wrapper probe",
            platformScope = ToolPlatformScope.HOST_ONLY,
            compatiblePlatforms = "Desktop JVM / CI runner",
            requiredDependencies = listOf("JDK 17"),
            capabilities = listOf("assembleDebug", "testDebugUnitTest", "lintDebug"),
            lastVerifiedAtMillis = now,
            note = if (installed) toolchain.gradleExecutable else ""
        )
    }

    private fun simpleToolchainTool(
        id: String,
        name: String,
        path: String,
        now: Long,
        dependencies: List<String>,
        capabilities: List<String>
    ): DetectedTool {
        val installed = !isAndroidDeviceRuntime && path.isNotBlank()
        return DetectedTool(
            id = id,
            displayName = name,
            status = if (installed) ToolInstallStatus.INSTALLED else ToolInstallStatus.NOT_INSTALLED,
            detectedVersion = null,
            detectionMethod = "Android SDK binary probe",
            platformScope = ToolPlatformScope.HOST_ONLY,
            compatiblePlatforms = "Desktop JVM / CI runner",
            requiredDependencies = dependencies,
            capabilities = capabilities,
            lastVerifiedAtMillis = now,
            note = if (installed) path else ""
        )
    }

    private fun hostShellTool(
        id: String,
        name: String,
        now: Long,
        dependencies: List<String>,
        capabilities: List<String>
    ): DetectedTool = DetectedTool(
        id = id,
        displayName = name,
        status = ToolInstallStatus.UNKNOWN,
        detectedVersion = null,
        detectionMethod = if (isAndroidDeviceRuntime) {
            "Not probeable from the Android app sandbox"
        } else {
            "Host shell probe not enabled in this build"
        },
        platformScope = ToolPlatformScope.HOST_ONLY,
        compatiblePlatforms = "Desktop host / CI runner",
        requiredDependencies = dependencies,
        capabilities = capabilities,
        lastVerifiedAtMillis = now,
        note = "Host-only tool. GYAMA does not claim it is installed on this Android device."
    )

    private fun androidWebViewTool(now: Long): DetectedTool {
        val pkg = runCatching { webViewPackageProvider() }.getOrNull()
        return DetectedTool(
            id = "android_webview",
            displayName = "Android WebView",
            status = if (pkg != null) ToolInstallStatus.INSTALLED else ToolInstallStatus.UNKNOWN,
            detectedVersion = pkg?.second,
            detectionMethod = "WebView.getCurrentWebViewPackage()",
            platformScope = ToolPlatformScope.ANDROID_RUNTIME,
            compatiblePlatforms = "Android device",
            requiredDependencies = emptyList(),
            capabilities = listOf("Render portable web deliverables in-app"),
            lastVerifiedAtMillis = now,
            note = pkg?.first ?: "WebView package not reported by this device."
        )
    }

    companion object {
        fun defaultIsAndroidDeviceRuntime(): Boolean {
            val vendor = System.getProperty("java.vendor").orEmpty()
            val vmName = System.getProperty("java.vm.name").orEmpty()
            return vendor.contains("Android", ignoreCase = true) ||
                vmName.contains("Dalvik", ignoreCase = true)
        }

        private fun readWebViewPackage(): Pair<String, String?>? {
            val info = WebView.getCurrentWebViewPackage() ?: return null
            val version = runCatching { info.versionName }.getOrNull()
            return info.packageName to version
        }

        private fun readJavaVersion(javaHome: String): String? = runCatching {
            val release = File(javaHome, "release")
            if (!release.isFile) return null
            release.readLines()
                .firstOrNull { it.startsWith("JAVA_VERSION=") }
                ?.substringAfter("JAVA_VERSION=")
                ?.trim('"')
        }.getOrNull()
    }
}
