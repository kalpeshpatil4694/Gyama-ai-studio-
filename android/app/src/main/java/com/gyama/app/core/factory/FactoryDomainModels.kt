package com.gyama.app.core.factory

import org.json.JSONArray
import org.json.JSONObject

/**
 * Target application stack supported honestly by GYAMA's on-device factory.
 * - PORTABLE_WEB_APP: Full multi-file HTML5/CSS3/ES6 app + runnable test suite.
 * - ANDROID_NATIVE_KOTLIN: Pure Android Kotlin + Jetpack Compose project (zero web HTML/JS files).
 * - PYTHON_CLI_DESKTOP: Pure Python CLI / desktop utility (zero web HTML/JS files).
 * - ANDROID_BLUEPRINT_WITH_WEB_COMPANION: Portable verified web preview paired with Android specs.
 */
enum class TargetRuntimePlatform {
    PORTABLE_WEB_APP,
    ANDROID_NATIVE_KOTLIN,
    PYTHON_CLI_DESKTOP,
    ANDROID_BLUEPRINT_WITH_WEB_COMPANION;

    val isWebBased: Boolean
        get() = this == PORTABLE_WEB_APP || this == ANDROID_BLUEPRINT_WITH_WEB_COMPANION

    val plannedFilePaths: List<String>
        get() = when (this) {
            ANDROID_NATIVE_KOTLIN -> listOf(
                "settings.gradle.kts",
                "build.gradle.kts",
                "gradle.properties",
                "gradlew",
                "gradlew.bat",
                "gradle/wrapper/gradle-wrapper.properties",
                "gradle/wrapper/gradle-wrapper.jar",
                "app/proguard-rules.pro",
                "app/build.gradle.kts",
                "app/src/main/AndroidManifest.xml",
                "app/src/main/res/values/strings.xml",
                "app/src/main/res/values/themes.xml",
                "app/src/main/res/drawable/ic_launcher_background.xml",
                "app/src/main/res/drawable/ic_launcher_foreground.xml",
                "app/src/main/res/mipmap-anydpi/ic_launcher.xml",
                "app/src/main/res/mipmap-anydpi/ic_launcher_round.xml",
                "app/src/main/java/com/generated/app/MainActivity.kt",
                "app/src/main/java/com/generated/app/AppStorage.kt",
                "app/src/main/java/com/generated/app/AppLogic.kt",
                "app/src/test/java/com/generated/app/AppLogicTest.kt"
            )
            PYTHON_CLI_DESKTOP -> listOf(
                "main.py",
                "requirements.txt",
                "storage.py",
                "app_logic.py",
                "tests/test_app.py"
            )
            PORTABLE_WEB_APP,
            ANDROID_BLUEPRINT_WITH_WEB_COMPANION -> listOf(
                "index.html",
                "styles.css",
                "storage.js",
                "app.js",
                "tests/tests.json",
                "tests/run_tests.html"
            )
        }

    val requiredBuildFiles: List<String>
        get() = when (this) {
            ANDROID_NATIVE_KOTLIN -> listOf(
                "settings.gradle.kts",
                "build.gradle.kts",
                "gradle.properties",
                "gradlew",
                "gradlew.bat",
                "gradle/wrapper/gradle-wrapper.properties",
                "app/build.gradle.kts",
                "app/src/main/AndroidManifest.xml",
                "app/src/main/res/values/strings.xml",
                "app/src/main/res/values/themes.xml",
                "app/src/main/res/mipmap-anydpi/ic_launcher.xml",
                "app/src/main/res/mipmap-anydpi/ic_launcher_round.xml",
                "app/src/main/java/com/generated/app/MainActivity.kt",
                "app/src/main/java/com/generated/app/AppStorage.kt",
                "app/src/main/java/com/generated/app/AppLogic.kt"
            )
            PYTHON_CLI_DESKTOP -> listOf("main.py", "storage.py", "app_logic.py")
            PORTABLE_WEB_APP,
            ANDROID_BLUEPRINT_WITH_WEB_COMPANION -> listOf("index.html", "styles.css", "storage.js", "app.js")
        }

    val requiredDeliveryZipEntries: Set<String>
        get() = when (this) {
            ANDROID_NATIVE_KOTLIN,
            PYTHON_CLI_DESKTOP -> requiredBuildFiles.toSet()
            PORTABLE_WEB_APP,
            ANDROID_BLUEPRINT_WITH_WEB_COMPANION -> setOf("index.html", "app.js", "storage.js")
        } + setOf(
            "docs/README.md",
            "docs/USER_GUIDE.md",
            "docs/BUILD_TEST_REPORT.md"
        )
}

/**
 * Canonical 17-stage autonomous software product factory lifecycle.
 */
enum class FactoryStage(
    val order: Int,
    val titleEn: String,
    val titleMr: String,
    val defaultAgent: FactoryAgentRole
) {
    FOUNDER_COMMAND(1, "Founder Command", "संस्थापक आदेश", FactoryAgentRole.EXECUTIVE_AI),
    REQUIREMENT_UNDERSTANDING(2, "Requirement Understanding", "आवश्यकता विश्लेषण", FactoryAgentRole.PRODUCT_AGENT),
    RESEARCH_AND_INFO_GATHERING(3, "Research & Info Gathering", "संशोधन व माहिती संकलन", FactoryAgentRole.RESEARCH_AGENT),
    TECHNICAL_ARCHITECTURE(4, "Technical Architecture", "तांत्रिक आराखडा", FactoryAgentRole.EXECUTIVE_AI),
    PROJECT_BLUEPRINT(5, "Project Blueprint", "प्रोजेक्ट ब्ल्यूप्रिंट", FactoryAgentRole.PRODUCT_AGENT),
    DEVELOPMENT_PLANNING(6, "Development Planning", "विकास नियोजन", FactoryAgentRole.PLANNING_AGENT),
    MULTI_AGENT_TASK_ASSIGNMENT(7, "Multi-Agent Task Assignment", "मल्टी-एजंट कार्य वाटप", FactoryAgentRole.EXECUTIVE_AI),
    SOURCE_CODE_GENERATION(8, "Source Code Generation", "सोर्स कोड निर्मिती", FactoryAgentRole.BACKEND_AGENT),
    FILE_AND_FOLDER_CREATION(9, "File & Folder Creation", "फाईल व फोल्डर निर्मिती", FactoryAgentRole.DATABASE_AGENT),
    BUILD_AND_EXECUTION(10, "Build & Execution Verification", "बिल्ड व अंमलबजावणी तपासणी", FactoryAgentRole.BACKEND_AGENT),
    AUTOMATED_TESTING(11, "Automated Testing", "स्वयंचलित चाचणी", FactoryAgentRole.QA_AGENT),
    ERROR_DETECTION(12, "Error Detection", "त्रुटी शोध", FactoryAgentRole.QA_AGENT),
    AUTOMATIC_BUG_FIXING(13, "Automatic Bug Fixing", "स्वयंचलित बग दुरुस्ती", FactoryAgentRole.FRONTEND_AGENT),
    RETESTING(14, "Retesting & Regression Check", "पुनःचाचणी (Retest)", FactoryAgentRole.QA_AGENT),
    SECURITY_AND_QUALITY_VERIFICATION(15, "Security & Quality Verification", "सुरक्षा व गुणवत्ता तपासणी", FactoryAgentRole.SECURITY_AGENT),
    FINAL_ARTIFACT_GENERATION(16, "Final Artifact & Docs Generation", "अंतिम दस्तऐवज निर्मिती", FactoryAgentRole.PRODUCT_AGENT),
    ZIP_AND_DOCUMENTATION_DELIVERY(17, "ZIP & Documentation Delivery", "ZIP व वितरण पॅकेज", FactoryAgentRole.EXECUTIVE_AI)
}

enum class FactoryAgentRole(
    val titleEn: String,
    val titleMr: String
) {
    EXECUTIVE_AI("Executive AI Orchestrator", "कार्यकारी AI प्रमुख"),
    PLANNING_AGENT("Planning Agent", "नियोजन एजंट"),
    RESEARCH_AGENT("Research Agent", "संशोधन एजंट"),
    PRODUCT_AGENT("Product & Docs Agent", "उत्पादन व दस्तऐवज एजंट"),
    UI_UX_DESIGNER_AGENT("UI / UX Designer Agent", "UI / UX डिझायनर एजंट"),
    FRONTEND_AGENT("Frontend Agent", "फ्रंटएंड एजंट"),
    BACKEND_AGENT("Backend / Logic Agent", "बॅकएंड / लॉजिक एजंट"),
    DATABASE_AGENT("Database / Persistence Agent", "डेटाबेस / स्टोरेज एजंट"),
    SECURITY_AGENT("Security Agent", "सुरक्षा एजंट"),
    QA_AGENT("QA & Testing Agent", "गुणवत्ता व चाचणी एजंट"),
    DEVOPS_CI_AGENT("DevOps / CI Build Agent", "DevOps / CI बिल्ड एजंट"),
    RELEASE_DEPLOY_AGENT("Release & Deploy Agent", "रिलीझ व डिप्लॉय एजंट"),
    LIFECYCLE_MAINTENANCE_AGENT("Lifecycle Maintenance Agent", "देखभाल व अद्ययावत एजंट"),
    COMPLIANCE_FINANCE_AGENT("Compliance & Cost Policy Agent", "अनुपालन व शून्य-खर्च धोरण एजंट"),
    SELF_AUDIT_AGENT("Self-Audit & Optimization Agent", "स्व-ऑडिट व सुधारणा एजंट")
}

data class AgentRoleContract(
    val role: FactoryAgentRole,
    val inputs: List<String>,
    val outputs: List<String>,
    val allowedPermissions: Set<String>,
    val dependsOn: List<FactoryAgentRole>,
    val completionCondition: String
)

object AgentRoleRegistry {
    val contracts: Map<FactoryAgentRole, AgentRoleContract> = mapOf(
        FactoryAgentRole.EXECUTIVE_AI to AgentRoleContract(
            role = FactoryAgentRole.EXECUTIVE_AI,
            inputs = listOf("Founder Command", "Requirements Spec", "Architecture", "QA & Security Gates"),
            outputs = listOf("Task Delegation Plan", "Final Delivery Sign-off"),
            allowedPermissions = setOf("ORCHESTRATE_PIPELINE", "DELEGATE_TASKS", "FINALIZE_ZIP"),
            dependsOn = emptyList(),
            completionCondition = "All blocking stages verified PASS and ZIP artifact created."
        ),
        FactoryAgentRole.PRODUCT_AGENT to AgentRoleContract(
            role = FactoryAgentRole.PRODUCT_AGENT,
            inputs = listOf("Founder Command", "Research Findings"),
            outputs = listOf("RequirementsSpec", "ProjectBlueprint", "docs/README.md", "docs/USER_GUIDE.md"),
            allowedPermissions = setOf("WRITE_SPECS", "WRITE_DOCS"),
            dependsOn = listOf(FactoryAgentRole.EXECUTIVE_AI),
            completionCondition = "Structured feature list, file blueprint, and user documentation generated."
        ),
        FactoryAgentRole.RESEARCH_AGENT to AgentRoleContract(
            role = FactoryAgentRole.RESEARCH_AGENT,
            inputs = listOf("OperationalKnowledgeEntity history", "Zero-cost tool constraints"),
            outputs = listOf("Research Brief", "Known Failure Avoidance List"),
            allowedPermissions = setOf("READ_KNOWLEDGE_BASE", "READ_PROVIDER_CATALOG"),
            dependsOn = listOf(FactoryAgentRole.PRODUCT_AGENT),
            completionCondition = "Relevant verified fixes and zero-cost stack constraints retrieved."
        ),
        FactoryAgentRole.PLANNING_AGENT to AgentRoleContract(
            role = FactoryAgentRole.PLANNING_AGENT,
            inputs = listOf("ProjectBlueprint", "TechnicalArchitecture"),
            outputs = listOf("Room TaskEntity backlog", "Agent Execution Order"),
            allowedPermissions = setOf("WRITE_ROOM_TASKS"),
            dependsOn = listOf(FactoryAgentRole.RESEARCH_AGENT, FactoryAgentRole.EXECUTIVE_AI),
            completionCondition = "Actionable Room tasks created and mapped to specialist agents."
        ),
        FactoryAgentRole.UI_UX_DESIGNER_AGENT to AgentRoleContract(
            role = FactoryAgentRole.UI_UX_DESIGNER_AGENT,
            inputs = listOf("RequirementsSpec", "TargetRuntimePlatform"),
            outputs = listOf("Design System Tokens", "Responsive Layout Contracts"),
            allowedPermissions = setOf("WRITE_DESIGN_GUIDANCE"),
            dependsOn = listOf(FactoryAgentRole.PRODUCT_AGENT),
            completionCondition = "Accessible contrast, control IDs, and layout hierarchy verified."
        ),
        FactoryAgentRole.FRONTEND_AGENT to AgentRoleContract(
            role = FactoryAgentRole.FRONTEND_AGENT,
            inputs = listOf("ProjectBlueprint", "UI Contracts", "Frontend Diagnostics"),
            outputs = listOf("index.html", "styles.css", "MainActivity.kt", "UI event bindings"),
            allowedPermissions = setOf("WRITE_FRONTEND_FILES"),
            dependsOn = listOf(FactoryAgentRole.PLANNING_AGENT, FactoryAgentRole.UI_UX_DESIGNER_AGENT),
            completionCondition = "UI structure valid with matching IDs/Compose state and zero syntax errors."
        ),
        FactoryAgentRole.BACKEND_AGENT to AgentRoleContract(
            role = FactoryAgentRole.BACKEND_AGENT,
            inputs = listOf("ProjectBlueprint", "UI DOM IDs", "Storage Schema", "Build Diagnostics"),
            outputs = listOf("app.js", "AppLogic.kt", "app_logic.py", "Build Verification Execution"),
            allowedPermissions = setOf("WRITE_LOGIC_FILES", "RUN_BUILD_VERIFIER"),
            dependsOn = listOf(FactoryAgentRole.PLANNING_AGENT, FactoryAgentRole.DATABASE_AGENT),
            completionCondition = "Application business logic passes syntax, validation, and error checks."
        ),
        FactoryAgentRole.DATABASE_AGENT to AgentRoleContract(
            role = FactoryAgentRole.DATABASE_AGENT,
            inputs = listOf("TechnicalArchitecture", "Persistence Contracts"),
            outputs = listOf("storage.js", "AppStorage.kt", "storage.py", "Workspace Directory Layout"),
            allowedPermissions = setOf("WRITE_STORAGE_FILES", "WRITE_WORKSPACE_TREE"),
            dependsOn = listOf(FactoryAgentRole.PLANNING_AGENT),
            completionCondition = "Persistence layer safely handles load/save/parse recovery cleanly."
        ),
        FactoryAgentRole.QA_AGENT to AgentRoleContract(
            role = FactoryAgentRole.QA_AGENT,
            inputs = listOf("Workspace Disk Files", "RequirementsSpec"),
            outputs = listOf("Build Report", "Test Suite Results", "Error Diagnostics", "Retest Verdict"),
            allowedPermissions = setOf("READ_WORKSPACE", "RUN_TEST_RUNNER", "VETO_DELIVERY"),
            dependsOn = listOf(FactoryAgentRole.FRONTEND_AGENT, FactoryAgentRole.BACKEND_AGENT, FactoryAgentRole.DATABASE_AGENT),
            completionCondition = "Zero build errors and all automated tests passed on latest workspace files."
        ),
        FactoryAgentRole.SECURITY_AGENT to AgentRoleContract(
            role = FactoryAgentRole.SECURITY_AGENT,
            inputs = listOf("Workspace Disk Files", "Execution Logs", "ZIP Manifest"),
            outputs = listOf("Security & Quality Scan Report"),
            allowedPermissions = setOf("READ_WORKSPACE", "SCAN_SECRETS", "VETO_DELIVERY"),
            dependsOn = listOf(FactoryAgentRole.QA_AGENT),
            completionCondition = "Zero leaked secrets, zero path traversal, zero unsafe XSS/eval findings."
        ),
        FactoryAgentRole.DEVOPS_CI_AGENT to AgentRoleContract(
            role = FactoryAgentRole.DEVOPS_CI_AGENT,
            inputs = listOf("Android/Gradle Workspace", "GitHub Actions Config"),
            outputs = listOf("Gradle Build Verdict", "Cloud CI Workflow Dispatch"),
            allowedPermissions = setOf("RUN_LOCAL_GRADLE", "DISPATCH_GITHUB_CI"),
            dependsOn = listOf(FactoryAgentRole.BACKEND_AGENT, FactoryAgentRole.QA_AGENT),
            completionCondition = "Local Gradle or configured GitHub Actions CI workflow completes cleanly."
        ),
        FactoryAgentRole.RELEASE_DEPLOY_AGENT to AgentRoleContract(
            role = FactoryAgentRole.RELEASE_DEPLOY_AGENT,
            inputs = listOf("Verified ZIP Package", "Deployment Targets"),
            outputs = listOf("Physical ZIP Export", "Release Metadata", "Deploy Readiness Record"),
            allowedPermissions = setOf("EXPORT_DELIVERABLE", "RECORD_RELEASE"),
            dependsOn = listOf(FactoryAgentRole.SECURITY_AGENT),
            completionCondition = "Verified deliverable ZIP saved physically and release metadata logged."
        ),
        FactoryAgentRole.LIFECYCLE_MAINTENANCE_AGENT to AgentRoleContract(
            role = FactoryAgentRole.LIFECYCLE_MAINTENANCE_AGENT,
            inputs = listOf("Completed Delivery", "ProjectMemoryEntity"),
            outputs = listOf("Project Memory Snapshot", "Post-Delivery Health Check"),
            allowedPermissions = setOf("WRITE_PROJECT_MEMORY", "CHECK_ARTIFACT_INTEGRITY"),
            dependsOn = listOf(FactoryAgentRole.RELEASE_DEPLOY_AGENT),
            completionCondition = "Project version snapshot persisted in Project Memory with active status."
        ),
        FactoryAgentRole.COMPLIANCE_FINANCE_AGENT to AgentRoleContract(
            role = FactoryAgentRole.COMPLIANCE_FINANCE_AGENT,
            inputs = listOf("ModelPolicyEvaluation", "ResourceRegisterEntity", "Spend Caps"),
            outputs = listOf("Zero-Cost Compliance Guard", "Resource Tier Audit"),
            allowedPermissions = setOf("ENFORCE_ZERO_COST", "AUDIT_RESOURCE_TIERS"),
            dependsOn = emptyList(),
            completionCondition = "Zero unauthorized paid AI calls or unapproved paid cloud tiers."
        ),
        FactoryAgentRole.SELF_AUDIT_AGENT to AgentRoleContract(
            role = FactoryAgentRole.SELF_AUDIT_AGENT,
            inputs = listOf("FactoryProjectRun history", "OperationalKnowledgeEntity"),
            outputs = listOf("SelfAuditReportEntity", "Failure Pattern Recommendations"),
            allowedPermissions = setOf("ANALYZE_RUNS", "WRITE_AUDIT_REPORT"),
            dependsOn = listOf(FactoryAgentRole.QA_AGENT),
            completionCondition = "Factual telemetry report persisted without fabricated metrics."
        )
    )
}

enum class StageStatus {
    PENDING,
    RUNNING,
    AWAITING_APPROVAL,
    COMPLETED,
    SKIPPED,
    FAILED,
    PAUSED_QUOTA
}

enum class FactoryRunStatus {
    QUEUED,
    RUNNING,
    AWAITING_FOUNDER_APPROVAL,
    PAUSED_QUOTA,
    INTERRUPTED,
    COMPLETED,
    BUILD_BLOCKED_TOOLCHAIN,
    FAILED,
    CANCELLED
}

enum class FactoryDeliveryStageStatus {
    SOURCE_GENERATED,
    STATIC_VERIFICATION_PASSED,
    GRADLE_BUILD_RUNNING,
    GRADLE_BUILD_PASSED,
    APK_VERIFIED,
    DEVICE_INSTALL_PENDING,
    DEVICE_TEST_PASSED,
    BUILD_BLOCKED_TOOLCHAIN,
    BUILD_FAILED,
    DELIVERY_COMPLETE
}

data class GradleBuildReport(
    val executed: Boolean = false,
    val toolchainAvailable: Boolean = false,
    val status: FactoryDeliveryStageStatus = FactoryDeliveryStageStatus.BUILD_BLOCKED_TOOLCHAIN,
    val assembleCommand: String = "",
    val testCommand: String = "",
    val lintCommand: String = "",
    val assemblePassed: Boolean = false,
    val testPassed: Boolean = false,
    val lintPassed: Boolean = false,
    val unitTestTotal: Int = 0,
    val unitTestPassed: Int = 0,
    val unitTestFailed: Int = 0,
    val lintErrorCount: Int = 0,
    val lintWarningCount: Int = 0,
    val durationMs: Long = 0L,
    val summary: String = "",
    val outputExcerpt: String = ""
)

data class ApkVerificationReport(
    val verified: Boolean = false,
    val status: FactoryDeliveryStageStatus = FactoryDeliveryStageStatus.BUILD_BLOCKED_TOOLCHAIN,
    val apkFileName: String = "",
    val apkPath: String = "",
    val apkSizeBytes: Long = 0L,
    val apkSha256: String = "",
    val applicationId: String = "",
    val launchActivity: String = "",
    val minSdk: Int = 0,
    val targetSdk: Int = 0,
    val runId: String = "",
    val runIdMatched: Boolean = false,
    val deviceInstallStatus: FactoryDeliveryStageStatus = FactoryDeliveryStageStatus.DEVICE_INSTALL_PENDING,
    val failureReason: String = "",
    val summary: String = ""
)

enum class AgentExecutionStatus {
    IDLE,
    WAITING_DEPENDENCY,
    RUNNING,
    COMPLETED,
    FAILED,
    PAUSED_QUOTA
}

data class FactoryStageRecord(
    val stage: FactoryStage,
    val status: StageStatus = StageStatus.PENDING,
    val assignedAgent: FactoryAgentRole = stage.defaultAgent,
    val startedAtMillis: Long? = null,
    val completedAtMillis: Long? = null,
    val retryCount: Int = 0,
    val inputSummary: String = "",
    val outputSummary: String = "",
    val artifactPaths: List<String> = emptyList(),
    val errorDetail: String = ""
)

data class AgentExecutionRecord(
    val role: FactoryAgentRole,
    val status: AgentExecutionStatus = AgentExecutionStatus.IDLE,
    val assignedTasks: Int = 0,
    val completedTasks: Int = 0,
    val retryCount: Int = 0,
    val tokensUsed: Long = 0L,
    val lastProviderModel: String = "",
    val lastSummary: String = "",
    val updatedAtMillis: Long = 0L
)

data class GeneratedWorkspaceFile(
    val relativePath: String,
    val category: String,
    val sizeBytes: Long,
    val lineCount: Int,
    val sha256: String,
    val verified: Boolean = false
)

data class BuildDiagnostic(
    val filePath: String,
    val lineNumber: Int,
    val category: String,
    val message: String,
    val severity: String = "ERROR" // ERROR or WARNING
)

data class FactoryBuildReport(
    val passed: Boolean,
    val engineName: String,
    val nativeToolchainStatus: String,
    val filesChecked: Int,
    val durationMs: Long,
    val diagnostics: List<BuildDiagnostic> = emptyList(),
    val summary: String = ""
)

data class TestCaseResult(
    val testId: String,
    val name: String,
    val passed: Boolean,
    val durationMs: Long,
    val detail: String
)

data class FactoryTestReport(
    val passed: Boolean,
    val totalTests: Int,
    val passedTests: Int,
    val failedTests: Int,
    val durationMs: Long,
    val cases: List<TestCaseResult> = emptyList()
)

data class SecurityFinding(
    val filePath: String,
    val category: String,
    val severity: String,
    val detail: String
)

data class FactorySecurityReport(
    val passed: Boolean,
    val scannedFilesCount: Int,
    val blockedSecretsCount: Int,
    val pathTraversalBlocked: Boolean,
    val findings: List<SecurityFinding> = emptyList()
)

data class RecoveryAttemptRecord(
    val attemptNumber: Int,
    val stage: FactoryStage,
    val errorCategory: String,
    val rootCause: String,
    val appliedFixSummary: String,
    val outcome: String, // VERIFIED_FIX or FAILED
    val timestampMillis: Long
)

data class FactoryProjectRun(
    val runId: String,
    val projectId: Long,
    val projectName: String,
    val founderCommand: String,
    val targetPlatform: TargetRuntimePlatform = TargetRuntimePlatform.PORTABLE_WEB_APP,
    val status: FactoryRunStatus = FactoryRunStatus.QUEUED,
    val currentStageIndex: Int = 0,
    val startedAtMillis: Long = System.currentTimeMillis(),
    val updatedAtMillis: Long = System.currentTimeMillis(),
    val completedAtMillis: Long? = null,
    val totalDurationMs: Long = 0L,
    val usedAiProviderName: String = "",
    val usedAiModelId: String = "",
    val totalTokensUsed: Long = 0L,
    val estimatedCostUsd: Double = 0.0,
    val fixAttemptsCount: Int = 0,
    val resumeQuotaResetAtMillis: Long? = null,
    val lastErrorSummary: String = "",
    val stages: List<FactoryStageRecord> = defaultStages(),
    val agentExecutions: List<AgentExecutionRecord> = defaultAgents(),
    val workspaceDirPath: String = "",
    val artifacts: List<GeneratedWorkspaceFile> = emptyList(),
    val buildReport: FactoryBuildReport? = null,
    val testReport: FactoryTestReport? = null,
    val securityReport: FactorySecurityReport? = null,
    val gradleBuildReport: GradleBuildReport? = null,
    val apkReport: ApkVerificationReport? = null,
    val deliveryStatus: FactoryDeliveryStageStatus? = null,
    val recoveryHistory: List<RecoveryAttemptRecord> = emptyList(),
    val zipFileName: String = "",
    val zipDeliverablePath: String = "",
    val zipSizeBytes: Long = 0L,
    val zipSavedToDownloads: Boolean = false,
    val requireFounderApproval: Boolean = false,
    val pendingApprovalSummary: String = ""
) {
    companion object {
        fun defaultStages(): List<FactoryStageRecord> =
            FactoryStage.entries.map { FactoryStageRecord(stage = it) }

        fun defaultAgents(): List<AgentExecutionRecord> =
            FactoryAgentRole.entries.map { AgentExecutionRecord(role = it) }
    }
}

data class FactoryDashboardSummary(
    val totalRuns: Int = 0,
    val activeRuns: Int = 0,
    val completedRuns: Int = 0,
    val failedRuns: Int = 0,
    val pausedQuotaRuns: Int = 0,
    val interruptedRuns: Int = 0,
    val toolchainBlockedRuns: Int = 0,
    val passedBuilds: Int = 0,
    val failedBuilds: Int = 0,
    val passedTestSuites: Int = 0,
    val totalRecoveryAttempts: Int = 0,
    val verifiedFixesCount: Int = 0,
    val totalExecutionTimeMs: Long = 0L,
    val activeAgentCount: Int = 0,
    val completedAgentTasks: Int = 0,
    val zipDeliverablesCount: Int = 0
)

/**
 * Pure org.json codec for atomic FactoryProjectRun persistence without requiring
 * external serialization libraries or altering Room v4 schema.
 */
object FactoryJsonCodec {

    fun encodeRun(run: FactoryProjectRun): String = JSONObject().apply {
        put("runId", run.runId)
        put("projectId", run.projectId)
        put("projectName", run.projectName)
        put("founderCommand", run.founderCommand)
        put("targetPlatform", run.targetPlatform.name)
        put("status", run.status.name)
        put("currentStageIndex", run.currentStageIndex)
        put("startedAtMillis", run.startedAtMillis)
        put("updatedAtMillis", run.updatedAtMillis)
        if (run.completedAtMillis != null) put("completedAtMillis", run.completedAtMillis)
        put("totalDurationMs", run.totalDurationMs)
        put("usedAiProviderName", run.usedAiProviderName)
        put("usedAiModelId", run.usedAiModelId)
        put("totalTokensUsed", run.totalTokensUsed)
        put("estimatedCostUsd", run.estimatedCostUsd)
        put("fixAttemptsCount", run.fixAttemptsCount)
        if (run.resumeQuotaResetAtMillis != null) put("resumeQuotaResetAtMillis", run.resumeQuotaResetAtMillis)
        put("lastErrorSummary", run.lastErrorSummary)
        put("workspaceDirPath", run.workspaceDirPath)
        put("zipFileName", run.zipFileName)
        put("zipDeliverablePath", run.zipDeliverablePath)
        put("zipSizeBytes", run.zipSizeBytes)
        put("zipSavedToDownloads", run.zipSavedToDownloads)
        put("requireFounderApproval", run.requireFounderApproval)
        put("pendingApprovalSummary", run.pendingApprovalSummary)
        run.deliveryStatus?.let { put("deliveryStatus", it.name) }

        run.gradleBuildReport?.let { g ->
            put("gradleBuildReport", JSONObject().apply {
                put("executed", g.executed)
                put("toolchainAvailable", g.toolchainAvailable)
                put("status", g.status.name)
                put("assembleCommand", g.assembleCommand)
                put("testCommand", g.testCommand)
                put("lintCommand", g.lintCommand)
                put("assemblePassed", g.assemblePassed)
                put("testPassed", g.testPassed)
                put("lintPassed", g.lintPassed)
                put("unitTestTotal", g.unitTestTotal)
                put("unitTestPassed", g.unitTestPassed)
                put("unitTestFailed", g.unitTestFailed)
                put("lintErrorCount", g.lintErrorCount)
                put("lintWarningCount", g.lintWarningCount)
                put("durationMs", g.durationMs)
                put("summary", g.summary)
                put("outputExcerpt", g.outputExcerpt)
            })
        }

        run.apkReport?.let { apk ->
            put("apkReport", JSONObject().apply {
                put("verified", apk.verified)
                put("status", apk.status.name)
                put("apkFileName", apk.apkFileName)
                put("apkPath", apk.apkPath)
                put("apkSizeBytes", apk.apkSizeBytes)
                put("apkSha256", apk.apkSha256)
                put("applicationId", apk.applicationId)
                put("launchActivity", apk.launchActivity)
                put("minSdk", apk.minSdk)
                put("targetSdk", apk.targetSdk)
                put("runId", apk.runId)
                put("runIdMatched", apk.runIdMatched)
                put("deviceInstallStatus", apk.deviceInstallStatus.name)
                put("failureReason", apk.failureReason)
                put("summary", apk.summary)
            })
        }

        put("stages", JSONArray().apply {
            run.stages.forEach { s ->
                put(JSONObject().apply {
                    put("stage", s.stage.name)
                    put("status", s.status.name)
                    put("assignedAgent", s.assignedAgent.name)
                    if (s.startedAtMillis != null) put("startedAtMillis", s.startedAtMillis)
                    if (s.completedAtMillis != null) put("completedAtMillis", s.completedAtMillis)
                    put("retryCount", s.retryCount)
                    put("inputSummary", s.inputSummary)
                    put("outputSummary", s.outputSummary)
                    put("artifactPaths", JSONArray(s.artifactPaths))
                    put("errorDetail", s.errorDetail)
                })
            }
        })

        put("agentExecutions", JSONArray().apply {
            run.agentExecutions.forEach { a ->
                put(JSONObject().apply {
                    put("role", a.role.name)
                    put("status", a.status.name)
                    put("assignedTasks", a.assignedTasks)
                    put("completedTasks", a.completedTasks)
                    put("retryCount", a.retryCount)
                    put("tokensUsed", a.tokensUsed)
                    put("lastProviderModel", a.lastProviderModel)
                    put("lastSummary", a.lastSummary)
                    put("updatedAtMillis", a.updatedAtMillis)
                })
            }
        })

        put("artifacts", JSONArray().apply {
            run.artifacts.forEach { f ->
                put(JSONObject().apply {
                    put("relativePath", f.relativePath)
                    put("category", f.category)
                    put("sizeBytes", f.sizeBytes)
                    put("lineCount", f.lineCount)
                    put("sha256", f.sha256)
                    put("verified", f.verified)
                })
            }
        })

        run.buildReport?.let { b ->
            put("buildReport", JSONObject().apply {
                put("passed", b.passed)
                put("engineName", b.engineName)
                put("nativeToolchainStatus", b.nativeToolchainStatus)
                put("filesChecked", b.filesChecked)
                put("durationMs", b.durationMs)
                put("summary", b.summary)
                put("diagnostics", JSONArray().apply {
                    b.diagnostics.forEach { d ->
                        put(JSONObject().apply {
                            put("filePath", d.filePath)
                            put("lineNumber", d.lineNumber)
                            put("category", d.category)
                            put("message", d.message)
                            put("severity", d.severity)
                        })
                    }
                })
            })
        }

        run.testReport?.let { t ->
            put("testReport", JSONObject().apply {
                put("passed", t.passed)
                put("totalTests", t.totalTests)
                put("passedTests", t.passedTests)
                put("failedTests", t.failedTests)
                put("durationMs", t.durationMs)
                put("cases", JSONArray().apply {
                    t.cases.forEach { c ->
                        put(JSONObject().apply {
                            put("testId", c.testId)
                            put("name", c.name)
                            put("passed", c.passed)
                            put("durationMs", c.durationMs)
                            put("detail", c.detail)
                        })
                    }
                })
            })
        }

        run.securityReport?.let { sec ->
            put("securityReport", JSONObject().apply {
                put("passed", sec.passed)
                put("scannedFilesCount", sec.scannedFilesCount)
                put("blockedSecretsCount", sec.blockedSecretsCount)
                put("pathTraversalBlocked", sec.pathTraversalBlocked)
                put("findings", JSONArray().apply {
                    sec.findings.forEach { f ->
                        put(JSONObject().apply {
                            put("filePath", f.filePath)
                            put("category", f.category)
                            put("severity", f.severity)
                            put("detail", f.detail)
                        })
                    }
                })
            })
        }

        put("recoveryHistory", JSONArray().apply {
            run.recoveryHistory.forEach { r ->
                put(JSONObject().apply {
                    put("attemptNumber", r.attemptNumber)
                    put("stage", r.stage.name)
                    put("errorCategory", r.errorCategory)
                    put("rootCause", r.rootCause)
                    put("appliedFixSummary", r.appliedFixSummary)
                    put("outcome", r.outcome)
                    put("timestampMillis", r.timestampMillis)
                })
            }
        })
    }.toString(2)

    fun decodeRun(jsonText: String): FactoryProjectRun? = runCatching {
        val obj = JSONObject(jsonText)
        val stageMap = FactoryStage.entries.associateBy { it.name }
        val agentMap = FactoryAgentRole.entries.associateBy { it.name }

        val stagesArr = obj.optJSONArray("stages") ?: JSONArray()
        val parsedStages = mutableListOf<FactoryStageRecord>()
        for (i in 0 until stagesArr.length()) {
            val sObj = stagesArr.optJSONObject(i) ?: continue
            val stage = stageMap[sObj.optString("stage")] ?: continue
            val pathsArr = sObj.optJSONArray("artifactPaths") ?: JSONArray()
            val paths = (0 until pathsArr.length()).mapNotNull { idx -> pathsArr.optString(idx).takeIf { it.isNotBlank() } }
            parsedStages += FactoryStageRecord(
                stage = stage,
                status = runCatching { StageStatus.valueOf(sObj.optString("status")) }.getOrDefault(StageStatus.PENDING),
                assignedAgent = agentMap[sObj.optString("assignedAgent")] ?: stage.defaultAgent,
                startedAtMillis = if (sObj.has("startedAtMillis")) sObj.optLong("startedAtMillis") else null,
                completedAtMillis = if (sObj.has("completedAtMillis")) sObj.optLong("completedAtMillis") else null,
                retryCount = sObj.optInt("retryCount", 0),
                inputSummary = sObj.optString("inputSummary"),
                outputSummary = sObj.optString("outputSummary"),
                artifactPaths = paths,
                errorDetail = sObj.optString("errorDetail")
            )
        }
        val stagesByType = parsedStages.associateBy { it.stage }
        val completeStages = FactoryStage.entries.map { st ->
            stagesByType[st] ?: FactoryStageRecord(stage = st)
        }

        val agentsArr = obj.optJSONArray("agentExecutions") ?: JSONArray()
        val parsedAgents = mutableListOf<AgentExecutionRecord>()
        for (i in 0 until agentsArr.length()) {
            val aObj = agentsArr.optJSONObject(i) ?: continue
            val role = agentMap[aObj.optString("role")] ?: continue
            parsedAgents += AgentExecutionRecord(
                role = role,
                status = runCatching { AgentExecutionStatus.valueOf(aObj.optString("status")) }
                    .getOrDefault(AgentExecutionStatus.IDLE),
                assignedTasks = aObj.optInt("assignedTasks", 0),
                completedTasks = aObj.optInt("completedTasks", 0),
                retryCount = aObj.optInt("retryCount", 0),
                tokensUsed = aObj.optLong("tokensUsed", 0L),
                lastProviderModel = aObj.optString("lastProviderModel"),
                lastSummary = aObj.optString("lastSummary"),
                updatedAtMillis = aObj.optLong("updatedAtMillis", 0L)
            )
        }
        val agentsByRole = parsedAgents.associateBy { it.role }
        val completeAgents = FactoryAgentRole.entries.map { role ->
            agentsByRole[role] ?: AgentExecutionRecord(role = role)
        }

        val artifactsArr = obj.optJSONArray("artifacts") ?: JSONArray()
        val artifacts = (0 until artifactsArr.length()).mapNotNull { idx ->
            val fObj = artifactsArr.optJSONObject(idx) ?: return@mapNotNull null
            GeneratedWorkspaceFile(
                relativePath = fObj.optString("relativePath"),
                category = fObj.optString("category"),
                sizeBytes = fObj.optLong("sizeBytes"),
                lineCount = fObj.optInt("lineCount"),
                sha256 = fObj.optString("sha256"),
                verified = fObj.optBoolean("verified", false)
            )
        }

        val buildReport = obj.optJSONObject("buildReport")?.let { b ->
            val diagArr = b.optJSONArray("diagnostics") ?: JSONArray()
            val diags = (0 until diagArr.length()).mapNotNull { idx ->
                val d = diagArr.optJSONObject(idx) ?: return@mapNotNull null
                BuildDiagnostic(
                    filePath = d.optString("filePath"),
                    lineNumber = d.optInt("lineNumber", 1),
                    category = d.optString("category"),
                    message = d.optString("message"),
                    severity = d.optString("severity", "ERROR")
                )
            }
            FactoryBuildReport(
                passed = b.optBoolean("passed", false),
                engineName = b.optString("engineName"),
                nativeToolchainStatus = b.optString("nativeToolchainStatus"),
                filesChecked = b.optInt("filesChecked", 0),
                durationMs = b.optLong("durationMs", 0L),
                diagnostics = diags,
                summary = b.optString("summary")
            )
        }

        val testReport = obj.optJSONObject("testReport")?.let { t ->
            val casesArr = t.optJSONArray("cases") ?: JSONArray()
            val cases = (0 until casesArr.length()).mapNotNull { idx ->
                val c = casesArr.optJSONObject(idx) ?: return@mapNotNull null
                TestCaseResult(
                    testId = c.optString("testId"),
                    name = c.optString("name"),
                    passed = c.optBoolean("passed", false),
                    durationMs = c.optLong("durationMs", 0L),
                    detail = c.optString("detail")
                )
            }
            FactoryTestReport(
                passed = t.optBoolean("passed", false),
                totalTests = t.optInt("totalTests", 0),
                passedTests = t.optInt("passedTests", 0),
                failedTests = t.optInt("failedTests", 0),
                durationMs = t.optLong("durationMs", 0L),
                cases = cases
            )
        }

        val securityReport = obj.optJSONObject("securityReport")?.let { sec ->
            val findArr = sec.optJSONArray("findings") ?: JSONArray()
            val findings = (0 until findArr.length()).mapNotNull { idx ->
                val f = findArr.optJSONObject(idx) ?: return@mapNotNull null
                SecurityFinding(
                    filePath = f.optString("filePath"),
                    category = f.optString("category"),
                    severity = f.optString("severity"),
                    detail = f.optString("detail")
                )
            }
            FactorySecurityReport(
                passed = sec.optBoolean("passed", false),
                scannedFilesCount = sec.optInt("scannedFilesCount", 0),
                blockedSecretsCount = sec.optInt("blockedSecretsCount", 0),
                pathTraversalBlocked = sec.optBoolean("pathTraversalBlocked", true),
                findings = findings
            )
        }

        val recArr = obj.optJSONArray("recoveryHistory") ?: JSONArray()
        val recoveries = (0 until recArr.length()).mapNotNull { idx ->
            val r = recArr.optJSONObject(idx) ?: return@mapNotNull null
            val st = stageMap[r.optString("stage")] ?: FactoryStage.AUTOMATIC_BUG_FIXING
            RecoveryAttemptRecord(
                attemptNumber = r.optInt("attemptNumber", 1),
                stage = st,
                errorCategory = r.optString("errorCategory"),
                rootCause = r.optString("rootCause"),
                appliedFixSummary = r.optString("appliedFixSummary"),
                outcome = r.optString("outcome"),
                timestampMillis = r.optLong("timestampMillis", 0L)
            )
        }

        val gradleBuildReport = obj.optJSONObject("gradleBuildReport")?.let { g ->
            GradleBuildReport(
                executed = g.optBoolean("executed", false),
                toolchainAvailable = g.optBoolean("toolchainAvailable", false),
                status = runCatching { FactoryDeliveryStageStatus.valueOf(g.optString("status")) }
                    .getOrDefault(FactoryDeliveryStageStatus.BUILD_BLOCKED_TOOLCHAIN),
                assembleCommand = g.optString("assembleCommand"),
                testCommand = g.optString("testCommand"),
                lintCommand = g.optString("lintCommand"),
                assemblePassed = g.optBoolean("assemblePassed", false),
                testPassed = g.optBoolean("testPassed", false),
                lintPassed = g.optBoolean("lintPassed", false),
                unitTestTotal = g.optInt("unitTestTotal", 0),
                unitTestPassed = g.optInt("unitTestPassed", 0),
                unitTestFailed = g.optInt("unitTestFailed", 0),
                lintErrorCount = g.optInt("lintErrorCount", 0),
                lintWarningCount = g.optInt("lintWarningCount", 0),
                durationMs = g.optLong("durationMs", 0L),
                summary = g.optString("summary"),
                outputExcerpt = g.optString("outputExcerpt")
            )
        }

        val apkReport = obj.optJSONObject("apkReport")?.let { apk ->
            ApkVerificationReport(
                verified = apk.optBoolean("verified", false),
                status = runCatching { FactoryDeliveryStageStatus.valueOf(apk.optString("status")) }
                    .getOrDefault(FactoryDeliveryStageStatus.BUILD_BLOCKED_TOOLCHAIN),
                apkFileName = apk.optString("apkFileName"),
                apkPath = apk.optString("apkPath"),
                apkSizeBytes = apk.optLong("apkSizeBytes", 0L),
                apkSha256 = apk.optString("apkSha256"),
                applicationId = apk.optString("applicationId"),
                launchActivity = apk.optString("launchActivity"),
                minSdk = apk.optInt("minSdk", 0),
                targetSdk = apk.optInt("targetSdk", 0),
                runId = apk.optString("runId"),
                runIdMatched = apk.optBoolean("runIdMatched", false),
                deviceInstallStatus = runCatching { FactoryDeliveryStageStatus.valueOf(apk.optString("deviceInstallStatus")) }
                    .getOrDefault(FactoryDeliveryStageStatus.DEVICE_INSTALL_PENDING),
                failureReason = apk.optString("failureReason"),
                summary = apk.optString("summary")
            )
        }

        val deliveryStatus = if (obj.has("deliveryStatus")) {
            runCatching { FactoryDeliveryStageStatus.valueOf(obj.optString("deliveryStatus")) }.getOrNull()
        } else null

        FactoryProjectRun(
            runId = obj.optString("runId"),
            projectId = obj.optLong("projectId"),
            projectName = obj.optString("projectName"),
            founderCommand = obj.optString("founderCommand"),
            targetPlatform = runCatching { TargetRuntimePlatform.valueOf(obj.optString("targetPlatform")) }
                .getOrDefault(TargetRuntimePlatform.PORTABLE_WEB_APP),
            status = runCatching { FactoryRunStatus.valueOf(obj.optString("status")) }
                .getOrDefault(FactoryRunStatus.INTERRUPTED),
            currentStageIndex = obj.optInt("currentStageIndex", 0),
            startedAtMillis = obj.optLong("startedAtMillis", 0L),
            updatedAtMillis = obj.optLong("updatedAtMillis", 0L),
            completedAtMillis = if (obj.has("completedAtMillis")) obj.optLong("completedAtMillis") else null,
            totalDurationMs = obj.optLong("totalDurationMs", 0L),
            usedAiProviderName = obj.optString("usedAiProviderName"),
            usedAiModelId = obj.optString("usedAiModelId"),
            totalTokensUsed = obj.optLong("totalTokensUsed", 0L),
            estimatedCostUsd = obj.optDouble("estimatedCostUsd", 0.0),
            fixAttemptsCount = obj.optInt("fixAttemptsCount", 0),
            resumeQuotaResetAtMillis = if (obj.has("resumeQuotaResetAtMillis")) obj.optLong("resumeQuotaResetAtMillis") else null,
            lastErrorSummary = obj.optString("lastErrorSummary"),
            stages = completeStages,
            agentExecutions = completeAgents,
            workspaceDirPath = obj.optString("workspaceDirPath"),
            artifacts = artifacts,
            buildReport = buildReport,
            testReport = testReport,
            securityReport = securityReport,
            gradleBuildReport = gradleBuildReport,
            apkReport = apkReport,
            deliveryStatus = deliveryStatus,
            recoveryHistory = recoveries,
            zipFileName = obj.optString("zipFileName"),
            zipDeliverablePath = obj.optString("zipDeliverablePath"),
            zipSizeBytes = obj.optLong("zipSizeBytes", 0L),
            zipSavedToDownloads = obj.optBoolean("zipSavedToDownloads", false),
            requireFounderApproval = obj.optBoolean("requireFounderApproval", false),
            pendingApprovalSummary = obj.optString("pendingApprovalSummary", "")
        )
    }.getOrNull()
}
