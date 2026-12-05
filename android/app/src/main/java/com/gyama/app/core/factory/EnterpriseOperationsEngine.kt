package com.gyama.app.core.factory

import com.gyama.app.data.local.dao.OperationalKnowledgeDao
import com.gyama.app.data.local.dao.ProjectMemoryDao
import com.gyama.app.data.local.dao.SelfAuditReportDao
import com.gyama.app.data.local.entity.OperationalKnowledgeEntity
import com.gyama.app.data.local.entity.ProjectMemoryEntity
import com.gyama.app.data.local.entity.SelfAuditReportEntity
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import kotlin.math.roundToInt

data class RuntimeSmokeReport(
    val executed: Boolean,
    val engineName: String,
    val passed: Boolean,
    val checksExecuted: Int,
    val checksPassed: Int,
    val summary: String,
    val findings: List<String> = emptyList()
)

interface RuntimeSmokeVerifier {
    fun verifyRuntime(projectDir: File, targetPlatform: TargetRuntimePlatform): RuntimeSmokeReport
}

/**
 * Pure JVM/Robolectric-safe runtime contract smoke verifier.
 * Validates runtime wiring, script tags, test harness integrity, and entrypoint bindings
 * without executing unsafe eval() or relying on headless Chromium in JVM unit tests.
 */
class StaticContractRuntimeSmokeVerifier : RuntimeSmokeVerifier {
    override fun verifyRuntime(projectDir: File, targetPlatform: TargetRuntimePlatform): RuntimeSmokeReport {
        val findings = mutableListOf<String>()
        var checksExecuted = 0
        var checksPassed = 0

        if (targetPlatform.isWebBased) {
            checksExecuted++
            val indexHtml = File(projectDir, "index.html")
            if (indexHtml.isFile && indexHtml.readText().contains("<html", ignoreCase = true)) {
                val html = indexHtml.readText()
                val scripts = Regex("""<script[^>]+src=["']([^"']+)["']""", RegexOption.IGNORE_CASE)
                    .findAll(html).map { it.groupValues[1] }.toList()
                val missingScript = scripts.firstOrNull { src ->
                    !src.startsWith("https://") && !File(projectDir, src.removePrefix("./")).isFile
                }
                if (missingScript == null) {
                    checksPassed++
                } else {
                    findings += "Missing referenced script in index.html: $missingScript"
                }
            } else {
                findings += "Missing index.html entrypoint for web runtime smoke test."
            }

            val runnerHtml = File(projectDir, "tests/run_tests.html")
            if (runnerHtml.isFile) {
                checksExecuted++
                if (runnerHtml.readText().contains("<script", ignoreCase = true)) {
                    checksPassed++
                } else {
                    findings += "tests/run_tests.html exists without executable <script> test runner."
                }
            }
        } else if (targetPlatform == TargetRuntimePlatform.ANDROID_NATIVE_KOTLIN) {
            checksExecuted++
            val manifest = File(projectDir, "app/src/main/AndroidManifest.xml")
            val hasMainActivity = projectDir.walkTopDown().any { it.isFile && it.name == "MainActivity.kt" }
            if (manifest.isFile && hasMainActivity) {
                checksPassed++
            } else {
                findings += "AndroidManifest.xml or MainActivity.kt missing for native smoke contract."
            }
        } else {
            checksExecuted++
            val mainPy = File(projectDir, "main.py")
            if (mainPy.isFile && mainPy.readText().contains("def ")) {
                checksPassed++
            } else {
                findings += "main.py entrypoint or functions missing."
            }
        }

        val passed = checksExecuted > 0 && findings.isEmpty()
        return RuntimeSmokeReport(
            executed = true,
            engineName = "StaticContractRuntimeSmokeVerifier",
            passed = passed,
            checksExecuted = checksExecuted,
            checksPassed = checksPassed,
            summary = if (passed) {
                "Runtime contract smoke checks passed ($checksPassed/$checksExecuted)."
            } else {
                "Runtime smoke findings: ${findings.joinToString("; ")}"
            },
            findings = findings
        )
    }
}

/**
 * Android WebView smoke bridge contract for live on-device rendered DOM verification
 * (captures console.error / window.onerror when attached to an active WebView).
 */
interface AndroidWebViewSmokeBridge {
    fun evaluateSmokeScript(runnerHtmlFile: File): RuntimeSmokeReport
}

/**
 * Analyzes real persisted factory runs & operational knowledge to compute honest,
 * non-fabricated company audit metrics and improvement recommendations.
 */
class SelfAuditEngine(
    private val selfAuditReportDao: SelfAuditReportDao,
    private val operationalKnowledgeDao: OperationalKnowledgeDao
) {
    suspend fun generateAndPersistReport(
        runs: Collection<FactoryProjectRun>,
        scope: String = "GLOBAL_COMPANY"
    ): SelfAuditReportEntity {
        val total = runs.size
        val completed = runs.count { it.status == FactoryRunStatus.COMPLETED || it.status == FactoryRunStatus.BUILD_BLOCKED_TOOLCHAIN }
        val completionRate = if (total == 0) 0 else ((completed * 100.0) / total).roundToInt().coerceIn(0, 100)

        val avgFixes = if (total == 0) {
            0.0
        } else {
            val rawAvg = runs.sumOf { it.fixAttemptsCount }.toDouble() / total
            (rawAvg * 100.0).roundToInt() / 100.0
        }

        val recoveries = runs.flatMap { it.recoveryHistory }
        val verifiedFixes = recoveries.count { it.outcome == "VERIFIED_FIX" }
        val verifiedFixRate = if (recoveries.isEmpty()) 100 else ((verifiedFixes * 100.0) / recoveries.size).roundToInt()

        val knowledge = operationalKnowledgeDao.getKnowledgeSnapshot()
        val failureCounts = linkedMapOf<String, Int>()
        recoveries.filter { it.outcome != "VERIFIED_FIX" }.forEach { rec ->
            val cat = rec.errorCategory.ifBlank { "UNKNOWN_ERROR" }
            failureCounts[cat] = (failureCounts[cat] ?: 0) + 1
        }
        knowledge.filter { !it.succeeded && it.errorCategory.isNotBlank() }.forEach { k ->
            failureCounts[k.errorCategory] = (failureCounts[k.errorCategory] ?: 0) + 1
        }
        runs.filter { it.status == FactoryRunStatus.FAILED && it.lastErrorSummary.isNotBlank() }.forEach { r ->
            val key = r.deliveryStatus?.name ?: "RUN_FAILURE"
            failureCounts[key] = (failureCounts[key] ?: 0) + 1
        }

        val topFailures = failureCounts.entries
            .sortedByDescending { it.value }
            .take(5)
            .joinToString(", ") { "${it.key}(${it.value})" }
            .ifBlank { "None recorded" }

        val recommendations = buildList {
            if (total == 0) {
                add("Run at least one autonomous project build to collect empirical completion metrics.")
            } else {
                if (completionRate < 80) {
                    add("Keep target stack separated per project and enforce template validation in Stage 8 prompts.")
                }
                if (avgFixes > 1.5) {
                    add("Inject verified failure-avoidance rules from OperationalKnowledge earlier in Stage 4 & Stage 8.")
                }
                if (runs.any { it.status == FactoryRunStatus.BUILD_BLOCKED_TOOLCHAIN }) {
                    add("Connect a GitHub Actions PAT in Free Resources to build APKs for Android Kotlin workspaces automatically.")
                }
                if (isEmpty()) {
                    add("Pipeline completion and verified recovery rates are healthy ($completionRate% completion).")
                }
            }
        }.joinToString(" | ")

        val report = SelfAuditReportEntity(
            scope = scope,
            totalRunsAnalyzed = total,
            completionRatePercent = completionRate,
            avgFixAttempts = avgFixes,
            verifiedFixRatePercent = verifiedFixRate,
            topFailureCategories = topFailures,
            recommendations = recommendations
        )
        val insertedId = selfAuditReportDao.insert(report)
        return report.copy(id = insertedId)
    }
}

data class LifecycleHealthCheckResult(
    val projectId: Long,
    val status: String,
    val zipExists: Boolean,
    val workspaceFilesCount: Int,
    val summary: String
)

/**
 * Maintains ProjectMemoryEntity snapshots on delivery and checks artifact integrity over time.
 */
class LifecycleMaintenanceEngine(
    private val projectMemoryDao: ProjectMemoryDao,
    private val workspaceManager: FactoryWorkspaceManager
) {
    suspend fun recordDeliverySnapshot(run: FactoryProjectRun): ProjectMemoryEntity {
        val existing = projectMemoryDao.getMemoryForProject(run.projectId)
        val nextVersionNum = existing?.versionTag
            ?.removePrefix("v1.")
            ?.toIntOrNull()
            ?.plus(1)
            ?: 0
        val versionTag = if (existing == null) "v1.0" else "v1.$nextVersionNum"

        val artifactArray = JSONArray().apply {
            run.artifacts.forEach { art ->
                put(JSONObject().apply {
                    put("path", art.relativePath)
                    put("sha256", art.sha256)
                    put("sizeBytes", art.sizeBytes)
                })
            }
        }
        val decisions = buildString {
            append("Platform=${run.targetPlatform.name}; ")
            append("Provider=${run.usedAiProviderName.ifBlank { "Local" }}/${run.usedAiModelId.ifBlank { "N/A" }}; ")
            append("BuildPassed=${run.buildReport?.passed ?: false}; ")
            append("Tests=${run.testReport?.passedTests ?: 0}/${run.testReport?.totalTests ?: 0}; ")
            append("SecurityPassed=${run.securityReport?.passed ?: false}")
        }
        val maintenanceStatus = if (run.status == FactoryRunStatus.BUILD_BLOCKED_TOOLCHAIN) {
            "SOURCE_READY_SDK_PENDING"
        } else {
            "ACTIVE"
        }
        val now = System.currentTimeMillis()
        val memory = ProjectMemoryEntity(
            id = existing?.id ?: 0L,
            projectId = run.projectId,
            versionTag = versionTag,
            summary = "${run.projectName} delivered ${run.zipFileName} (${run.zipSizeBytes} B)",
            architectureDecisions = decisions,
            deliveredArtifactsJson = artifactArray.toString(),
            maintenanceStatus = maintenanceStatus,
            lastHealthCheckAt = now,
            createdAt = existing?.createdAt ?: now
        )
        val rowId = projectMemoryDao.upsert(memory)
        return memory.copy(id = if (memory.id != 0L) memory.id else rowId)
    }

    suspend fun runHealthCheck(projectId: Long, run: FactoryProjectRun?): LifecycleHealthCheckResult {
        val memory = projectMemoryDao.getMemoryForProject(projectId)
        val zipExists = run?.zipDeliverablePath?.takeIf { it.isNotBlank() }?.let { File(it).isFile } ?: false
        val workspaceFiles = run?.workspaceDirPath?.takeIf { it.isNotBlank() }?.let { dirPath ->
            val dir = File(dirPath)
            if (dir.isDirectory) workspaceManager.listWorkspaceFiles(dir).size else 0
        } ?: 0

        val status = when {
            zipExists && workspaceFiles > 0 -> "HEALTHY"
            workspaceFiles > 0 -> "WORKSPACE_ONLY_ZIP_MISSING"
            else -> "NEEDS_REBUILD"
        }
        val summary = "Health check ($status): zipExists=$zipExists, workspaceFiles=$workspaceFiles"
        if (memory != null) {
            projectMemoryDao.upsert(
                memory.copy(
                    maintenanceStatus = status,
                    lastHealthCheckAt = System.currentTimeMillis()
                )
            )
        }
        return LifecycleHealthCheckResult(
            projectId = projectId,
            status = status,
            zipExists = zipExists,
            workspaceFilesCount = workspaceFiles,
            summary = summary
        )
    }
}
