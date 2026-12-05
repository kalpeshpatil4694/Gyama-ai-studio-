package com.gyama.app.core.factory

import java.io.BufferedInputStream
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.FileInputStream
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.charset.StandardCharsets
import java.security.MessageDigest
import java.util.concurrent.TimeUnit
import java.util.zip.ZipInputStream
import javax.xml.parsers.DocumentBuilderFactory

/**
 * Result of inspecting an external or local Android Native build toolchain and executing
 * `assembleDebug`, `testDebugUnitTest`, `lintDebug`, and binary APK verification.
 */
data class AndroidToolchainStatus(
    val available: Boolean,
    val javaHome: String = "",
    val androidHome: String = "",
    val gradleExecutable: String = "",
    val usingProjectWrapper: Boolean = false,
    val aapt2Executable: String = "",
    val adbExecutable: String = "",
    val missingComponents: List<String> = emptyList(),
    val summary: String = ""
)

data class AndroidNativeBuildResult(
    val gradleReport: GradleBuildReport,
    val apkReport: ApkVerificationReport,
    val diagnostics: List<BuildDiagnostic> = emptyList()
)

interface AndroidNativeBuildRunner {
    fun detectToolchain(projectDir: File? = null): AndroidToolchainStatus

    fun buildAndVerify(
        projectDir: File,
        expectedApplicationId: String,
        expectedRunId: String,
        skipRealBuildIfBlocked: Boolean = true
    ): AndroidNativeBuildResult
}

/**
 * Genuine binary Android APK verifier.
 * Never accepts zero-byte files, corrupted ZIP archives, stale/previous-run APKs,
 * mismatched applicationIds, or missing launch activities/SDK declarations.
 */
object ApkVerifier {

    data class ManifestProbeResult(
        val strings: List<String> = emptyList(),
        val minSdk: Int = 0,
        val targetSdk: Int = 0,
        val parsedViaAapt2: Boolean = false,
        val applicationId: String = "",
        val launchActivity: String = ""
    )

    fun verifyApkFile(
        apkFile: File,
        expectedApplicationId: String,
        expectedRunId: String,
        minBuildStartMillis: Long = 0L,
        aapt2Executable: String = "",
        deviceInstallStatus: FactoryDeliveryStageStatus = FactoryDeliveryStageStatus.DEVICE_INSTALL_PENDING
    ): ApkVerificationReport {
        if (!apkFile.exists() || !apkFile.isFile) {
            return ApkVerificationReport(
                verified = false,
                status = FactoryDeliveryStageStatus.BUILD_FAILED,
                apkFileName = apkFile.name,
                apkPath = apkFile.absolutePath,
                runId = expectedRunId,
                deviceInstallStatus = deviceInstallStatus,
                failureReason = "APK file does not exist: ${apkFile.absolutePath}",
                summary = "APK verification FAILED: APK file missing."
            )
        }
        val sizeBytes = apkFile.length()
        if (sizeBytes <= 0L) {
            return ApkVerificationReport(
                verified = false,
                status = FactoryDeliveryStageStatus.BUILD_FAILED,
                apkFileName = apkFile.name,
                apkPath = apkFile.absolutePath,
                apkSizeBytes = 0L,
                runId = expectedRunId,
                deviceInstallStatus = deviceInstallStatus,
                failureReason = "APK file is 0 bytes (empty placeholder rejected).",
                summary = "APK verification FAILED: 0-byte APK rejected."
            )
        }
        if (minBuildStartMillis > 0L && apkFile.lastModified() + 2000L < minBuildStartMillis) {
            return ApkVerificationReport(
                verified = false,
                status = FactoryDeliveryStageStatus.BUILD_FAILED,
                apkFileName = apkFile.name,
                apkPath = apkFile.absolutePath,
                apkSizeBytes = sizeBytes,
                runId = expectedRunId,
                deviceInstallStatus = deviceInstallStatus,
                failureReason = "Rejected stale APK from an earlier build (lastModified=${apkFile.lastModified()} < buildStart=$minBuildStartMillis).",
                summary = "APK verification FAILED: stale APK from previous build/run rejected."
            )
        }

        val sha256 = sha256File(apkFile)
        var manifestBytes: ByteArray? = null
        var hasDex = false
        var hasResources = false
        val entries = linkedSetOf<String>()

        try {
            ZipInputStream(BufferedInputStream(FileInputStream(apkFile))).use { zis ->
                val buf = ByteArray(8192)
                var entry = zis.nextEntry
                while (entry != null) {
                    val name = entry.name.replace('\\', '/')
                    if (!entry.isDirectory) {
                        val bos = if (name == "AndroidManifest.xml") ByteArrayOutputStream() else null
                        var n = zis.read(buf)
                        var entryBytes = 0L
                        while (n != -1) {
                            entryBytes += n
                            bos?.write(buf, 0, n)
                            n = zis.read(buf)
                        }
                        if (name == "AndroidManifest.xml" && bos != null && entryBytes > 0L) {
                            manifestBytes = bos.toByteArray()
                        }
                        if (name.endsWith(".dex", ignoreCase = true) && entryBytes > 0L) hasDex = true
                        if (name == "resources.arsc" && entryBytes > 0L) hasResources = true
                        entries += name
                    }
                    zis.closeEntry()
                    entry = zis.nextEntry
                }
            }
        } catch (ex: Exception) {
            return ApkVerificationReport(
                verified = false,
                status = FactoryDeliveryStageStatus.BUILD_FAILED,
                apkFileName = apkFile.name,
                apkPath = apkFile.absolutePath,
                apkSizeBytes = sizeBytes,
                apkSha256 = sha256,
                runId = expectedRunId,
                deviceInstallStatus = deviceInstallStatus,
                failureReason = "Corrupt APK archive: ${ex.message}",
                summary = "APK verification FAILED: corrupt or unreadable APK archive."
            )
        }

        if (manifestBytes == null) {
            return ApkVerificationReport(
                verified = false,
                status = FactoryDeliveryStageStatus.BUILD_FAILED,
                apkFileName = apkFile.name,
                apkPath = apkFile.absolutePath,
                apkSizeBytes = sizeBytes,
                apkSha256 = sha256,
                runId = expectedRunId,
                deviceInstallStatus = deviceInstallStatus,
                failureReason = "APK missing AndroidManifest.xml.",
                summary = "APK verification FAILED: AndroidManifest.xml missing inside APK."
            )
        }
        if (!hasDex || !hasResources) {
            return ApkVerificationReport(
                verified = false,
                status = FactoryDeliveryStageStatus.BUILD_FAILED,
                apkFileName = apkFile.name,
                apkPath = apkFile.absolutePath,
                apkSizeBytes = sizeBytes,
                apkSha256 = sha256,
                runId = expectedRunId,
                deviceInstallStatus = deviceInstallStatus,
                failureReason = "Incomplete APK binary: hasDex=$hasDex, hasResources=$hasResources.",
                summary = "APK verification FAILED: missing compiled DEX or resources.arsc."
            )
        }

        val probe = inspectManifest(apkFile, manifestBytes!!, aapt2Executable)
        val stringsJoined = probe.strings.joinToString("\n")
        val resolvedAppId = probe.applicationId.ifBlank {
            if (expectedApplicationId in probe.strings || stringsJoined.contains(expectedApplicationId)) expectedApplicationId else ""
        }
        val appIdMatches = resolvedAppId == expectedApplicationId
        val hasLauncher = probe.launchActivity.isNotBlank() ||
            (probe.strings.any { it.contains("MainActivity") } &&
                (probe.strings.any { it.contains("android.intent.action.MAIN") } || probe.strings.any { it == "MAIN" }))
        val runIdMatched = expectedRunId.isBlank() ||
            probe.strings.any { it == expectedRunId } ||
            stringsJoined.contains(expectedRunId)
        val minSdk = probe.minSdk
        val targetSdk = probe.targetSdk
        val sdksValid = minSdk > 0 && targetSdk >= minSdk

        val failures = mutableListOf<String>()
        if (!appIdMatches) {
            failures += "APK applicationId '${resolvedAppId.ifBlank { "missing" }}' does not match expected '$expectedApplicationId'"
        }
        if (!hasLauncher) {
            failures += "APK AndroidManifest.xml missing launchable MainActivity"
        }
        if (!sdksValid) {
            failures += "APK missing valid minSdk/targetSdk (min=$minSdk, target=$targetSdk)"
        }
        if (!runIdMatched) {
            failures += "APK embedded run ID mismatch (expected '$expectedRunId')"
        }

        if (failures.isNotEmpty()) {
            val detail = failures.joinToString("; ")
            return ApkVerificationReport(
                verified = false,
                status = FactoryDeliveryStageStatus.BUILD_FAILED,
                apkFileName = apkFile.name,
                apkPath = apkFile.absolutePath,
                apkSizeBytes = sizeBytes,
                apkSha256 = sha256,
                applicationId = resolvedAppId,
                launchActivity = probe.launchActivity,
                minSdk = minSdk,
                targetSdk = targetSdk,
                runId = expectedRunId,
                runIdMatched = runIdMatched,
                deviceInstallStatus = deviceInstallStatus,
                failureReason = detail,
                summary = "APK verification FAILED: $detail"
            )
        }

        val launchAct = probe.launchActivity.ifBlank { "$expectedApplicationId.MainActivity" }
        return ApkVerificationReport(
            verified = true,
            status = FactoryDeliveryStageStatus.APK_VERIFIED,
            apkFileName = apkFile.name,
            apkPath = apkFile.absolutePath,
            apkSizeBytes = sizeBytes,
            apkSha256 = sha256,
            applicationId = resolvedAppId,
            launchActivity = launchAct,
            minSdk = minSdk,
            targetSdk = targetSdk,
            runId = expectedRunId,
            runIdMatched = true,
            deviceInstallStatus = deviceInstallStatus,
            summary = "APK_VERIFIED: ${apkFile.name} ($sizeBytes B, sha256=${sha256.take(12)}, appId=$resolvedAppId, minSdk=$minSdk, targetSdk=$targetSdk, runId=$expectedRunId)."
        )
    }

    private fun inspectManifest(apkFile: File, manifestBytes: ByteArray, aapt2Executable: String): ManifestProbeResult {
        val binaryStrings = extractStringsFromBinaryAxml(manifestBytes)
        var appId = ""
        var launchAct = ""
        var minSdk = 0
        var targetSdk = 0
        var usedAapt2 = false

        if (aapt2Executable.isNotBlank() && File(aapt2Executable).exists()) {
            val badging = runProcessCapture(listOf(aapt2Executable, "dump", "badging", apkFile.absolutePath), apkFile.parentFile, 20)
            if (badging.exitCode == 0) {
                usedAapt2 = true
                Regex("""package:\s+name='([^']+)'""").find(badging.output)?.let { appId = it.groupValues[1] }
                Regex("""launchable-activity:\s+name='([^']+)'""").find(badging.output)?.let { launchAct = it.groupValues[1] }
                Regex("""sdkVersion:'(\d+)'""").find(badging.output)?.let { minSdk = it.groupValues[1].toIntOrNull() ?: 0 }
                Regex("""targetSdkVersion:'(\d+)'""").find(badging.output)?.let { targetSdk = it.groupValues[1].toIntOrNull() ?: 0 }
            }
            val xmlTree = runProcessCapture(listOf(aapt2Executable, "dump", "xmltree", apkFile.absolutePath, "--file", "AndroidManifest.xml"), apkFile.parentFile, 20)
            if (xmlTree.exitCode == 0) {
                val extra = xmlTree.output.lines().map { it.trim() }.filter { it.isNotEmpty() }
                return ManifestProbeResult(
                    strings = (binaryStrings + extra).distinct(),
                    minSdk = minSdk,
                    targetSdk = targetSdk,
                    parsedViaAapt2 = usedAapt2,
                    applicationId = appId,
                    launchActivity = launchAct
                )
            }
        }

        // Pure-Kotlin fallback for AXML / plain test manifests (works without external aapt2)
        val decodedText = manifestBytes.toString(StandardCharsets.UTF_8)
        if (decodedText.contains("<manifest")) {
            Regex("""package\s*=\s*["']([^"']+)["']""").find(decodedText)?.let { if (appId.isBlank()) appId = it.groupValues[1] }
            Regex("""minSdkVersion\s*=\s*["'](\d+)["']""").find(decodedText)?.let { if (minSdk == 0) minSdk = it.groupValues[1].toIntOrNull() ?: 0 }
            Regex("""targetSdkVersion\s*=\s*["'](\d+)["']""").find(decodedText)?.let { if (targetSdk == 0) targetSdk = it.groupValues[1].toIntOrNull() ?: 0 }
        } else {
            val axmlSdk = parseSdkIntsFromBinaryAxml(manifestBytes)
            if (minSdk == 0) minSdk = axmlSdk.first
            if (targetSdk == 0) targetSdk = axmlSdk.second
        }

        return ManifestProbeResult(
            strings = binaryStrings,
            minSdk = minSdk,
            targetSdk = targetSdk,
            parsedViaAapt2 = usedAapt2,
            applicationId = appId,
            launchActivity = launchAct
        )
    }

    /**
     * Parses the ResStringPool chunk from Android Binary XML (AXML).
     * Cleanly handles both UTF-8 and UTF-16LE encoded pools.
     */
    internal fun extractStringsFromBinaryAxml(bytes: ByteArray): List<String> {
        if (bytes.size < 36) return listOf(bytes.toString(StandardCharsets.UTF_8))
        val bb = ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN)
        val magic = bb.getShort(0).toInt() and 0xFFFF
        if (magic != 0x0003) {
            return bytes.toString(StandardCharsets.UTF_8).lines().map { it.trim() }.filter { it.isNotEmpty() }
        }
        val poolType = bb.getShort(8).toInt() and 0xFFFF
        if (poolType != 0x0001) return emptyList()
        val stringCount = bb.getInt(16)
        val flags = bb.getInt(24)
        val stringsStart = 8 + bb.getInt(28)
        val isUtf8 = (flags and (1 shl 8)) != 0
        val out = ArrayList<String>(stringCount.coerceIn(0, 512))
        val offsetsBase = 36

        for (i in 0 until stringCount.coerceAtMost(2000)) {
            val entryOffsetPos = offsetsBase + i * 4
            if (entryOffsetPos + 4 > bytes.size) break
            var pos = stringsStart + bb.getInt(entryOffsetPos)
            if (pos < 0 || pos + 2 > bytes.size) continue
            val str = if (isUtf8) {
                // Skip UTF-16 length (1-2 bytes)
                val b0 = bytes[pos].toInt() and 0xFF
                pos += if ((b0 and 0x80) != 0) 2 else 1
                if (pos >= bytes.size) continue
                val l0 = bytes[pos].toInt() and 0xFF
                val byteLen = if ((l0 and 0x80) != 0 && pos + 1 < bytes.size) {
                    pos += 2
                    ((l0 and 0x7F) shl 8) or (bytes[pos - 1].toInt() and 0xFF)
                } else {
                    pos += 1
                    l0
                }
                if (pos + byteLen > bytes.size || byteLen < 0) continue
                String(bytes, pos, byteLen, StandardCharsets.UTF_8)
            } else {
                val u0 = bb.getShort(pos).toInt() and 0xFFFF
                val charLen = if ((u0 and 0x8000) != 0 && pos + 4 <= bytes.size) {
                    pos += 4
                    ((u0 and 0x7FFF) shl 16) or (bb.getShort(pos - 2).toInt() and 0xFFFF)
                } else {
                    pos += 2
                    u0
                }
                val byteLen = charLen * 2
                if (pos + byteLen > bytes.size || byteLen < 0) continue
                String(bytes, pos, byteLen, StandardCharsets.UTF_16LE)
            }
            if (str.isNotBlank()) out += str
        }
        return out
    }

    private fun parseSdkIntsFromBinaryAxml(bytes: ByteArray): Pair<Int, Int> {
        val strings = extractStringsFromBinaryAxml(bytes)
        val minIdx = strings.indexOf("minSdkVersion")
        val targetIdx = strings.indexOf("targetSdkVersion")
        if (minIdx == -1 && targetIdx == -1) return 0 to 0
        val bb = ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN)
        var minSdk = 0
        var targetSdk = 0
        // Scan ResXMLTree_attribute entries (20 bytes each: ns, name, rawValue, typedValue(size=8, res0=0, dataType=0x10, data))
        var i = 0
        while (i + 20 <= bytes.size) {
            val nameIdx = bb.getInt(i + 4)
            val valueSize = bb.getShort(i + 12).toInt() and 0xFFFF
            val dataType = bytes[i + 15].toInt() and 0xFF
            if (valueSize == 8 && (dataType == 0x10 || dataType == 0x11)) {
                val intVal = bb.getInt(i + 16)
                if (minIdx != -1 && nameIdx == minIdx && intVal in 1..100) minSdk = intVal
                if (targetIdx != -1 && nameIdx == targetIdx && intVal in 1..100) targetSdk = intVal
            }
            i += 4
        }
        return minSdk to targetSdk
    }

    private fun sha256File(file: File): String {
        val digest = MessageDigest.getInstance("SHA-256")
        file.inputStream().use { inp ->
            val buf = ByteArray(8192)
            var r = inp.read(buf)
            while (r != -1) {
                digest.update(buf, 0, r)
                r = inp.read(buf)
            }
        }
        return digest.digest().joinToString("") { "%02x".format(it) }
    }
}

internal data class ProcessCaptureResult(
    val exitCode: Int,
    val output: String
)

internal fun runProcessCapture(
    command: List<String>,
    workingDir: File?,
    timeoutSeconds: Long = 360L,
    extraEnv: Map<String, String> = emptyMap()
): ProcessCaptureResult {
    return try {
        val pb = ProcessBuilder(command)
        if (workingDir != null && workingDir.exists()) pb.directory(workingDir)
        pb.redirectErrorStream(true)
        if (extraEnv.isNotEmpty()) {
            pb.environment().putAll(extraEnv)
        }
        val proc = pb.start()
        val output = proc.inputStream.bufferedReader(StandardCharsets.UTF_8).readText()
        val finished = proc.waitFor(timeoutSeconds, TimeUnit.SECONDS)
        if (!finished) {
            proc.destroyForcibly()
            ProcessCaptureResult(-1, "$output\nProcess timed out after ${timeoutSeconds}s.")
        } else {
            ProcessCaptureResult(proc.exitValue(), output)
        }
    } catch (ex: Exception) {
        ProcessCaptureResult(-1, ex.message ?: ex::class.java.simpleName)
    }
}

/**
 * Real local toolchain detector & Gradle runner (`assembleDebug`, `testDebugUnitTest`, `lintDebug`).
 * On on-device Android runtime where no JDK / Android SDK / Gradle exists, honestly reports
 * `BUILD_BLOCKED_TOOLCHAIN` instead of faking APK build success.
 */
class LocalAndroidNativeBuildRunner(
    private val envProvider: (String) -> String? = { System.getenv(it) },
    private val systemPropProvider: (String) -> String? = { System.getProperty(it) }
) : AndroidNativeBuildRunner {

    override fun detectToolchain(projectDir: File?): AndroidToolchainStatus {
        val isAndroidDeviceRuntime = systemPropProvider("java.vendor")
            ?.contains("Android", ignoreCase = true) == true ||
            systemPropProvider("java.vm.name")?.contains("Dalvik", ignoreCase = true) == true
        if (isAndroidDeviceRuntime) {
            return AndroidToolchainStatus(
                available = false,
                missingComponents = listOf("JDK 17", "Android SDK", "Gradle Toolchain"),
                summary = "BUILD_BLOCKED_TOOLCHAIN: On-device Android runtime cannot execute javac/aapt2/Gradle natively."
            )
        }

        val isWindows = systemPropProvider("os.name").orEmpty().contains("Windows", ignoreCase = true)
        val javaHome = resolveJavaHome(isWindows)
        val androidHome = resolveAndroidHome()
        val gradleInfo = resolveGradleExecutable(projectDir, isWindows)
        val aapt2 = findLatestBuildToolBinary(androidHome, if (isWindows) "aapt2.exe" else "aapt2")
        val adb = findPlatformToolBinary(androidHome, if (isWindows) "adb.exe" else "adb")

        val missing = mutableListOf<String>()
        if (javaHome.isBlank()) missing += "JDK 17 (JAVA_HOME)"
        if (androidHome.isBlank()) missing += "Android SDK (ANDROID_HOME)"
        if (gradleInfo.first.isBlank()) missing += "Gradle / Gradle Wrapper"

        val available = missing.isEmpty()
        val summary = if (available) {
            "Toolchain ready (JAVA_HOME=$javaHome, ANDROID_HOME=$androidHome, Gradle=${gradleInfo.first})"
        } else {
            "BUILD_BLOCKED_TOOLCHAIN: Missing ${missing.joinToString(", ")}."
        }
        return AndroidToolchainStatus(
            available = available,
            javaHome = javaHome,
            androidHome = androidHome,
            gradleExecutable = gradleInfo.first,
            usingProjectWrapper = gradleInfo.second,
            aapt2Executable = aapt2,
            adbExecutable = adb,
            missingComponents = missing,
            summary = summary
        )
    }

    override fun buildAndVerify(
        projectDir: File,
        expectedApplicationId: String,
        expectedRunId: String,
        skipRealBuildIfBlocked: Boolean
    ): AndroidNativeBuildResult {
        val toolchain = detectToolchain(projectDir)
        if (!toolchain.available) {
            return AndroidNativeBuildResult(
                gradleReport = GradleBuildReport(
                    executed = false,
                    toolchainAvailable = false,
                    status = FactoryDeliveryStageStatus.BUILD_BLOCKED_TOOLCHAIN,
                    summary = toolchain.summary
                ),
                apkReport = ApkVerificationReport(
                    verified = false,
                    status = FactoryDeliveryStageStatus.BUILD_BLOCKED_TOOLCHAIN,
                    applicationId = expectedApplicationId,
                    runId = expectedRunId,
                    deviceInstallStatus = FactoryDeliveryStageStatus.DEVICE_INSTALL_PENDING,
                    failureReason = toolchain.summary,
                    summary = toolchain.summary
                )
            )
        }

        // Remove stale APKs from any prior run so an old APK can never be mistakenly accepted
        val apkOutRoot = File(projectDir, "app/build/outputs/apk")
        if (apkOutRoot.exists()) apkOutRoot.deleteRecursively()

        val buildStartedAt = System.currentTimeMillis()
        val env = linkedMapOf(
            "JAVA_HOME" to toolchain.javaHome,
            "ANDROID_HOME" to toolchain.androidHome,
            "ANDROID_SDK_ROOT" to toolchain.androidHome
        )
        val commonFlags = listOf(
            "--no-daemon",
            "--max-workers=1",
            "-Dkotlin.compiler.execution.strategy=in-process",
            "-Dorg.gradle.jvmargs=-Xmx1280m -XX:MaxMetaspaceSize=384m -Dfile.encoding=UTF-8"
        )
        val execPrefix = if (toolchain.gradleExecutable.endsWith(".bat", ignoreCase = true)) {
            listOf("cmd.exe", "/c", toolchain.gradleExecutable)
        } else {
            listOf(toolchain.gradleExecutable)
        }

        val assembleCmd = execPrefix + listOf("assembleDebug") + commonFlags
        val testCmd = execPrefix + listOf("testDebugUnitTest") + commonFlags
        val lintCmd = execPrefix + listOf("lintDebug") + commonFlags

        val t0 = System.currentTimeMillis()
        val assembleRes = runProcessCapture(assembleCmd, projectDir, 420L, env)
        if (assembleRes.exitCode != 0) {
            val diags = parseGradleCompilerErrors(assembleRes.output)
            val excerpt = assembleRes.output.lines().takeLast(25).joinToString("\n")
            return AndroidNativeBuildResult(
                gradleReport = GradleBuildReport(
                    executed = true,
                    toolchainAvailable = true,
                    status = FactoryDeliveryStageStatus.BUILD_FAILED,
                    assembleCommand = "gradle assembleDebug",
                    testCommand = "gradle testDebugUnitTest",
                    lintCommand = "gradle lintDebug",
                    assemblePassed = false,
                    durationMs = (System.currentTimeMillis() - t0).coerceAtLeast(1L),
                    summary = "Gradle assembleDebug failed (exit=${assembleRes.exitCode}).",
                    outputExcerpt = excerpt
                ),
                apkReport = ApkVerificationReport(
                    verified = false,
                    status = FactoryDeliveryStageStatus.BUILD_FAILED,
                    applicationId = expectedApplicationId,
                    runId = expectedRunId,
                    deviceInstallStatus = FactoryDeliveryStageStatus.DEVICE_INSTALL_PENDING,
                    failureReason = "APK not produced because assembleDebug failed.",
                    summary = "APK verification skipped: assembleDebug failed."
                ),
                diagnostics = diags
            )
        }

        val testRes = runProcessCapture(testCmd, projectDir, 360L, env)
        val testCounts = parseJUnitXmlCounts(File(projectDir, "app/build/test-results/testDebugUnitTest"))
        val testPassed = testRes.exitCode == 0 && testCounts.third == 0

        val lintRes = runProcessCapture(lintCmd, projectDir, 360L, env)
        val lintCounts = parseLintXmlCounts(File(projectDir, "app/build/reports/lint-results-debug.xml"))
        val lintPassed = lintRes.exitCode == 0 && lintCounts.first == 0

        val durationMs = (System.currentTimeMillis() - t0).coerceAtLeast(1L)

        // Locate freshly produced debug APK
        val apkDir = File(projectDir, "app/build/outputs/apk/debug")
        val generatedApk = apkDir.listFiles { f -> f.isFile && f.name.endsWith(".apk", ignoreCase = true) }
            ?.maxByOrNull { it.lastModified() }

        val preliminaryApkReport = if (generatedApk == null) {
            ApkVerificationReport(
                verified = false,
                status = FactoryDeliveryStageStatus.BUILD_FAILED,
                applicationId = expectedApplicationId,
                runId = expectedRunId,
                deviceInstallStatus = FactoryDeliveryStageStatus.DEVICE_INSTALL_PENDING,
                failureReason = "assembleDebug succeeded but no debug APK was generated in ${apkDir.absolutePath}.",
                summary = "APK verification FAILED: APK file missing after assembleDebug."
            )
        } else {
            ApkVerifier.verifyApkFile(
                apkFile = generatedApk,
                expectedApplicationId = expectedApplicationId,
                expectedRunId = expectedRunId,
                minBuildStartMillis = buildStartedAt,
                aapt2Executable = toolchain.aapt2Executable,
                deviceInstallStatus = FactoryDeliveryStageStatus.DEVICE_INSTALL_PENDING
            )
        }
        val (deviceStatus, deviceNote) = if (preliminaryApkReport.verified && generatedApk != null) {
            attemptAdbInstallAndLaunch(
                adbExe = toolchain.adbExecutable,
                apkFile = generatedApk,
                applicationId = preliminaryApkReport.applicationId.ifBlank { expectedApplicationId },
                launchActivity = preliminaryApkReport.launchActivity
            )
        } else {
            FactoryDeliveryStageStatus.DEVICE_INSTALL_PENDING to ""
        }
        val apkReport = if (deviceStatus != preliminaryApkReport.deviceInstallStatus || deviceNote.isNotBlank()) {
            preliminaryApkReport.copy(
                deviceInstallStatus = deviceStatus,
                summary = if (deviceNote.isNotBlank()) "${preliminaryApkReport.summary} $deviceNote" else preliminaryApkReport.summary
            )
        } else {
            preliminaryApkReport
        }

        val overallGradleOk = assembleRes.exitCode == 0 && testPassed && lintPassed && apkReport.verified
        val finalGradleStatus = if (overallGradleOk) {
            FactoryDeliveryStageStatus.GRADLE_BUILD_PASSED
        } else {
            FactoryDeliveryStageStatus.BUILD_FAILED
        }
        val combinedExcerpt = buildString {
            appendLine("assembleDebug: exit=${assembleRes.exitCode}")
            appendLine("testDebugUnitTest: exit=${testRes.exitCode} (${testCounts.second}/${testCounts.first} passed, ${testCounts.third} failed)")
            appendLine("lintDebug: exit=${lintRes.exitCode} (errors=${lintCounts.first}, warnings=${lintCounts.second})")
            if (!testPassed) appendLine(testRes.output.lines().takeLast(20).joinToString("\n"))
            if (!lintPassed) appendLine(lintRes.output.lines().takeLast(20).joinToString("\n"))
        }.trim()

        val diags = mutableListOf<BuildDiagnostic>()
        if (!testPassed) {
            diags += BuildDiagnostic(
                filePath = "app/src/test/java/${expectedApplicationId.replace('.', '/')}/AppLogicTest.kt",
                lineNumber = 1,
                category = "GRADLE_UNIT_TEST_FAILED",
                message = "Gradle testDebugUnitTest failed (${testCounts.third} failed of ${testCounts.first})."
            )
        }
        if (!lintPassed) {
            diags += BuildDiagnostic(
                filePath = "app/src/main/AndroidManifest.xml",
                lineNumber = 1,
                category = "GRADLE_LINT_ERROR",
                message = "Gradle lintDebug reported ${lintCounts.first} error(s)."
            )
        }

        return AndroidNativeBuildResult(
            gradleReport = GradleBuildReport(
                executed = true,
                toolchainAvailable = true,
                status = finalGradleStatus,
                assembleCommand = "gradle assembleDebug",
                testCommand = "gradle testDebugUnitTest",
                lintCommand = "gradle lintDebug",
                assemblePassed = true,
                testPassed = testPassed,
                lintPassed = lintPassed,
                unitTestTotal = testCounts.first,
                unitTestPassed = testCounts.second,
                unitTestFailed = testCounts.third,
                lintErrorCount = lintCounts.first,
                lintWarningCount = lintCounts.second,
                durationMs = durationMs,
                summary = if (overallGradleOk) {
                    "GRADLE_BUILD_PASSED: assembleDebug OK, testDebugUnitTest ${testCounts.second}/${testCounts.first} PASS, lintDebug ${lintCounts.first} errors (${lintCounts.second} warnings) in ${durationMs}ms."
                } else {
                    "BUILD_FAILED: testPassed=$testPassed, lintPassed=$lintPassed, apkVerified=${apkReport.verified}."
                },
                outputExcerpt = combinedExcerpt
            ),
            apkReport = apkReport,
            diagnostics = diags
        )
    }

    internal fun findAuthorizedAdbDevice(adbExe: String): String? {
        if (adbExe.isBlank() || !File(adbExe).exists()) return null
        val res = runProcessCapture(listOf(adbExe, "devices"), null, 10)
        if (res.exitCode != 0) return null
        return res.output.lines()
            .drop(1)
            .map { it.trim() }
            .firstOrNull { line ->
                val parts = line.split(Regex("\\s+"))
                parts.size >= 2 && parts[1] == "device"
            }
            ?.split(Regex("\\s+"))
            ?.firstOrNull()
    }

    internal fun attemptAdbInstallAndLaunch(
        adbExe: String,
        apkFile: File,
        applicationId: String,
        launchActivity: String
    ): Pair<FactoryDeliveryStageStatus, String> {
        val serial = findAuthorizedAdbDevice(adbExe)
            ?: return FactoryDeliveryStageStatus.DEVICE_INSTALL_PENDING to ""
        if (!apkFile.isFile || apkFile.length() <= 0L) {
            return FactoryDeliveryStageStatus.DEVICE_INSTALL_PENDING to ""
        }
        val installRes = runProcessCapture(listOf(adbExe, "-s", serial, "install", "-r", apkFile.absolutePath), apkFile.parentFile, 60)
        if (installRes.exitCode != 0 || !installRes.output.contains("Success", ignoreCase = true)) {
            return FactoryDeliveryStageStatus.DEVICE_INSTALL_PENDING to
                "ADB install on $serial did not succeed (${installRes.output.lines().lastOrNull().orEmpty()})."
        }
        val component = if (launchActivity.contains("/")) {
            launchActivity
        } else {
            val resolvedAct = when {
                launchActivity.startsWith(".") -> "$applicationId$launchActivity"
                launchActivity.contains(".") -> launchActivity
                else -> "$applicationId.MainActivity"
            }
            "$applicationId/$resolvedAct"
        }
        val launchRes = runProcessCapture(
            listOf(adbExe, "-s", serial, "shell", "am", "start", "-W", "-n", component),
            apkFile.parentFile,
            30
        )
        val launchedOk = launchRes.exitCode == 0 &&
            launchRes.output.contains("Status: ok", ignoreCase = true) &&
            !launchRes.output.contains("Error:", ignoreCase = true)
        return if (launchedOk) {
            FactoryDeliveryStageStatus.DEVICE_TEST_PASSED to "DEVICE_TEST_PASSED on ADB target $serial ($component)."
        } else {
            FactoryDeliveryStageStatus.DEVICE_INSTALL_PENDING to "APK installed on $serial, launch check incomplete."
        }
    }

    private fun resolveJavaHome(isWindows: Boolean): String {
        val exe = if (isWindows) "bin/javac.exe" else "bin/javac"
        val candidates = listOfNotNull(
            envProvider("JAVA_HOME"),
            systemPropProvider("java.home"),
            if (isWindows) "C:\\Program Files\\Android\\Android Studio\\jbr" else null,
            if (isWindows) "C:\\Program Files\\Android\\Android Studio\\jre" else null
        )
        return candidates.firstOrNull { dir ->
            dir.isNotBlank() && File(dir, exe).exists()
        }.orEmpty()
    }

    private fun resolveAndroidHome(): String {
        val candidates = listOfNotNull(
            envProvider("ANDROID_HOME"),
            envProvider("ANDROID_SDK_ROOT"),
            envProvider("LOCALAPPDATA")?.let { "$it\\Android\\Sdk" },
            systemPropProvider("user.home")?.let { "$it\\AppData\\Local\\Android\\Sdk" },
            systemPropProvider("user.home")?.let { "$it/Android/Sdk" }
        )
        return candidates.firstOrNull { dir ->
            dir.isNotBlank() && File(dir, "platforms").isDirectory && File(dir, "build-tools").isDirectory
        }.orEmpty()
    }

    private fun resolveGradleExecutable(projectDir: File?, isWindows: Boolean): Pair<String, Boolean> {
        val explicitGradle = envProvider("GYAMA_GRADLE_BIN")?.takeIf { it.isNotBlank() && File(it).exists() }
        if (explicitGradle != null) return explicitGradle to false

        // Check wrapper ONLY when wrapper JAR exists AND matches a locally cached distro cleanly
        if (projectDir != null) {
            val wrapperFile = File(projectDir, if (isWindows) "gradlew.bat" else "gradlew")
            val wrapperJar = File(projectDir, "gradle/wrapper/gradle-wrapper.jar")
            val wrapperProps = File(projectDir, "gradle/wrapper/gradle-wrapper.properties")
            if (wrapperFile.exists() && wrapperJar.exists() && wrapperJar.length() > 0L && wrapperProps.exists()) {
                val distUrl = runCatching { wrapperProps.readText() }.getOrDefault("")
                val distMatch = Regex("""gradle-([0-9.]+)-(?:bin|all)\.zip""").find(distUrl)?.groupValues?.getOrNull(1)
                val userHome = systemPropProvider("user.home").orEmpty()
                val wrapperCacheMatches = if (distMatch != null && userHome.isNotBlank()) {
                    File(userHome, ".gradle/wrapper/dists/gradle-$distMatch-bin").isDirectory ||
                        File(userHome, ".gradle/wrapper/dists/gradle-$distMatch-all").isDirectory
                } else false
                if (wrapperCacheMatches) {
                    return wrapperFile.absolutePath to true
                }
            }
        }

        // Fall back to cached local Gradle distributions or PATH binary (avoids network downloads)
        val userHome = systemPropProvider("user.home").orEmpty()
        if (userHome.isNotBlank()) {
            val distsRoot = File(userHome, ".gradle/wrapper/dists")
            if (distsRoot.isDirectory) {
                val binName = if (isWindows) "gradle.bat" else "gradle"
                val found = distsRoot.walkTopDown()
                    .maxDepth(5)
                    .firstOrNull { it.isFile && it.name.equals(binName, ignoreCase = true) && it.parentFile?.name == "bin" }
                if (found != null) return found.absolutePath to false
            }
        }
        return "" to false
    }

    private fun findLatestBuildToolBinary(androidHome: String, binName: String): String {
        if (androidHome.isBlank()) return ""
        val btDir = File(androidHome, "build-tools")
        if (!btDir.isDirectory) return ""
        return btDir.listFiles()
            ?.filter { it.isDirectory }
            ?.sortedByDescending { it.name }
            ?.map { File(it, binName) }
            ?.firstOrNull { it.isFile }
            ?.absolutePath
            .orEmpty()
    }

    private fun findPlatformToolBinary(androidHome: String, binName: String): String {
        if (androidHome.isBlank()) return ""
        val file = File(androidHome, "platform-tools/$binName")
        return if (file.isFile) file.absolutePath else ""
    }

    private fun parseJUnitXmlCounts(resultsDir: File): Triple<Int, Int, Int> {
        if (!resultsDir.isDirectory) return Triple(0, 0, 0)
        var total = 0
        var failed = 0
        resultsDir.listFiles { f -> f.isFile && f.name.endsWith(".xml", ignoreCase = true) }?.forEach { xmlFile ->
            runCatching {
                val doc = DocumentBuilderFactory.newInstance().newDocumentBuilder().parse(xmlFile)
                val suites = doc.getElementsByTagName("testsuite")
                for (i in 0 until suites.length) {
                    val node = suites.item(i) as? org.w3c.dom.Element ?: continue
                    val t = node.getAttribute("tests").toIntOrNull() ?: 0
                    val f = node.getAttribute("failures").toIntOrNull() ?: 0
                    val e = node.getAttribute("errors").toIntOrNull() ?: 0
                    total += t
                    failed += (f + e)
                }
            }
        }
        val passed = (total - failed).coerceAtLeast(0)
        return Triple(total, passed, failed)
    }

    private fun parseLintXmlCounts(lintXml: File): Pair<Int, Int> {
        if (!lintXml.isFile) return 0 to 0
        var errors = 0
        var warnings = 0
        runCatching {
            val doc = DocumentBuilderFactory.newInstance().newDocumentBuilder().parse(lintXml)
            val issues = doc.getElementsByTagName("issue")
            for (i in 0 until issues.length) {
                val node = issues.item(i) as? org.w3c.dom.Element ?: continue
                when (node.getAttribute("severity").lowercase()) {
                    "error", "fatal" -> errors++
                    "warning" -> warnings++
                }
            }
        }
        return errors to warnings
    }

    private fun parseGradleCompilerErrors(output: String): List<BuildDiagnostic> {
        val errRegex = Regex("""^e:\s*file:///([^\n:]+):(\d+):\d+\s*(.+)$""")
        val diags = mutableListOf<BuildDiagnostic>()
        for (line in output.lines()) {
            val m = errRegex.find(line.trim())
            if (m != null) {
                diags += BuildDiagnostic(
                    filePath = m.groupValues[1].substringAfter("app/src/").let {
                        if (it != m.groupValues[1]) "app/src/$it" else m.groupValues[1].substringAfterLast('/')
                    },
                    lineNumber = m.groupValues[2].toIntOrNull() ?: 1,
                    category = "KOTLIN_COMPILE_ERROR",
                    message = m.groupValues[3].trim()
                )
            }
        }
        if (diags.isEmpty()) {
            diags += BuildDiagnostic(
                filePath = "app/build.gradle.kts",
                lineNumber = 1,
                category = "GRADLE_BUILD_FAILED",
                message = output.lines().filter { it.isNotBlank() }.takeLast(5).joinToString(" | ").ifBlank { "Gradle assembleDebug failed." }
            )
        }
        return diags.take(8)
    }
}
