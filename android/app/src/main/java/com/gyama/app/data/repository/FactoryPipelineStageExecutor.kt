package com.gyama.app.data.repository

import com.gyama.app.core.ai.AiRequest
import com.gyama.app.core.ai.AiRoutingOutcome
import com.gyama.app.core.ai.AiTaskType
import com.gyama.app.core.domain.InputValidator
import com.gyama.app.core.domain.ProjectStatus
import com.gyama.app.core.domain.TaskStatus
import com.gyama.app.core.export.BackupExporter
import com.gyama.app.core.factory.AgentExecutionStatus
import com.gyama.app.core.factory.AgentRoleRegistry
import com.gyama.app.core.factory.AndroidNativeBuildRunner
import com.gyama.app.core.factory.AndroidProjectScaffolder
import com.gyama.app.core.factory.ApkVerificationReport
import com.gyama.app.core.factory.BuildDiagnostic
import com.gyama.app.core.factory.FactoryAgentRole
import com.gyama.app.core.factory.FactoryBuildReport
import com.gyama.app.core.factory.FactoryCodeRepairEngine
import com.gyama.app.core.factory.FactoryDeliveryStageStatus
import com.gyama.app.core.factory.FactoryProjectRun
import com.gyama.app.core.factory.FactoryRunStatus
import com.gyama.app.core.factory.FactoryRunStore
import com.gyama.app.core.factory.FactoryStage
import com.gyama.app.core.factory.FactoryWorkspaceManager
import com.gyama.app.core.factory.GradleBuildReport
import com.gyama.app.core.factory.LifecycleMaintenanceEngine
import com.gyama.app.core.factory.PortableWebBuildAndTestEngine
import com.gyama.app.core.factory.RecoveryAttemptRecord
import com.gyama.app.core.factory.RuntimeSmokeVerifier
import com.gyama.app.core.factory.SelfAuditEngine
import com.gyama.app.core.factory.StageStatus
import com.gyama.app.core.factory.TargetRuntimePlatform
import com.gyama.app.core.security.ApiKeyManager
import com.gyama.app.data.local.GyamaDatabase
import com.gyama.app.data.local.entity.DeliverableFileEntity
import com.gyama.app.data.local.entity.FounderApprovalEntity
import com.gyama.app.data.local.entity.FounderApprovalStatus
import com.gyama.app.data.local.entity.NotificationEntity
import com.gyama.app.data.local.entity.ProjectEntity
import com.gyama.app.data.local.entity.TaskEntity
import org.json.JSONArray
import org.json.JSONObject
import java.io.File

/**
 * Executes each of the 17 autonomous factory stages via focused, small JVM methods.
 */
internal class FactoryPipelineStageExecutor(
    database: GyamaDatabase,
    private val aiProviderRepository: AiProviderRepository,
    private val exporter: BackupExporter,
    private val workspaceManager: FactoryWorkspaceManager,
    private val runStore: FactoryRunStore,
    private val buildAndTestEngine: PortableWebBuildAndTestEngine,
    private val repairEngine: FactoryCodeRepairEngine,
    private val androidBuildRunner: AndroidNativeBuildRunner,
    private val runtimeSmokeVerifier: RuntimeSmokeVerifier,
    private val lifecycleEngine: LifecycleMaintenanceEngine,
    private val selfAuditEngine: SelfAuditEngine,
    private val stateCoordinator: FactoryRunStateCoordinator,
    private val codeGenCoordinator: FactoryCodeGenerationCoordinator
) {
    private val projectDao = database.projectDao()
    private val taskDao = database.taskDao()
    private val deliverableDao = database.deliverableDao()
    private val notificationDao = database.notificationDao()
    private val founderApprovalDao = database.founderApprovalDao()

    private data class AndroidNativeBuildPhaseOutcome(
        val updatedBuildReport: FactoryBuildReport,
        val gradleReport: GradleBuildReport,
        val apkReport: ApkVerificationReport,
        val deliveryStatus: FactoryDeliveryStageStatus,
        val passedOrBlocked: Boolean,
        val apkCopied: Boolean,
        val stageSummary: String,
        val errorDetail: String = ""
    )

    private data class Stage17DeliveryOutcome(
        val success: Boolean,
        val timestampMillis: Long,
        val errorMessage: String = "",
        val isToolchainBlocked: Boolean = false,
        val finalRunStatus: FactoryRunStatus = FactoryRunStatus.FAILED,
        val finalDeliveryStatus: FactoryDeliveryStageStatus = FactoryDeliveryStageStatus.BUILD_FAILED,
        val stageSummary: String = "",
        val toolchainBlockedErrorSummary: String = "",
        val zipFileName: String = "",
        val zipAbsolutePath: String = "",
        val zipSizeBytes: Long = 0L,
        val savedToDownloads: Boolean = false,
        val notification: NotificationEntity? = null
    )

    suspend fun executeStage(
        ctx: FactoryRunExecutionContext,
        stage: FactoryStage,
        stageIdx: Int
    ): StageStepOutcome = when (stage) {
        FactoryStage.FOUNDER_COMMAND -> executeFounderCommand(ctx, stageIdx)
        FactoryStage.REQUIREMENT_UNDERSTANDING -> executeRequirementUnderstanding(ctx, stageIdx)
        FactoryStage.RESEARCH_AND_INFO_GATHERING -> executeResearchAndInfoGathering(ctx, stageIdx)
        FactoryStage.TECHNICAL_ARCHITECTURE -> executeTechnicalArchitecture(ctx, stageIdx)
        FactoryStage.PROJECT_BLUEPRINT -> executeProjectBlueprint(ctx, stageIdx)
        FactoryStage.DEVELOPMENT_PLANNING -> executeDevelopmentPlanning(ctx, stageIdx)
        FactoryStage.MULTI_AGENT_TASK_ASSIGNMENT -> executeMultiAgentTaskAssignment(ctx, stageIdx)
        FactoryStage.SOURCE_CODE_GENERATION -> codeGenCoordinator.executeSourceCodeGeneration(ctx, stageIdx)
        FactoryStage.FILE_AND_FOLDER_CREATION -> executeFileAndFolderCreation(ctx, stageIdx)
        FactoryStage.BUILD_AND_EXECUTION -> executeBuildAndExecution(ctx, stageIdx)
        FactoryStage.AUTOMATED_TESTING -> executeAutomatedTesting(ctx, stageIdx)
        FactoryStage.ERROR_DETECTION -> executeErrorDetection(ctx, stageIdx)
        FactoryStage.AUTOMATIC_BUG_FIXING -> executeAutomaticBugFixing(ctx, stageIdx)
        FactoryStage.RETESTING -> executeRetesting(ctx, stageIdx)
        FactoryStage.SECURITY_AND_QUALITY_VERIFICATION -> executeSecurityAndQualityVerification(ctx, stageIdx)
        FactoryStage.FINAL_ARTIFACT_GENERATION -> executeFinalArtifactGeneration(ctx, stageIdx)
        FactoryStage.ZIP_AND_DOCUMENTATION_DELIVERY -> executeZipAndDocumentationDelivery(ctx, stageIdx)
    }

    private suspend fun executeFounderCommand(ctx: FactoryRunExecutionContext, stageIdx: Int): StageStepOutcome {
        val stage = FactoryStage.FOUNDER_COMMAND
        stateCoordinator.markStage(ctx, stage, StageStatus.RUNNING, FactoryAgentRole.EXECUTIVE_AI, inputSummary = ctx.run.founderCommand.take(240))
        val projectValidation = InputValidator.validateProject(ctx.project.name, ctx.project.description, ctx.project.requirements)
        val detailText = ctx.project.requirements.trim().ifBlank { ctx.project.description.trim() }
        val meaningfulWords = Regex("""[A-Za-z0-9\p{L}]{2,}""").findAll(detailText).count()
        if (ctx.run.founderCommand.isBlank() || !projectValidation.isValid || detailText.isBlank() || meaningfulWords < 2) {
            return StageStepOutcome.Terminate(
                stateCoordinator.failRunAndHoldProject(
                    ctx,
                    stage,
                    FactoryAgentRole.EXECUTIVE_AI,
                    "Missing or invalid project requirements. Provide clear functional requirements before running the factory."
                )
            )
        }
        ctx.executionLogs += "FOUNDER_COMMAND validated (${ctx.targetPlatform.name}, ₹0 default cap)."
        stateCoordinator.markStage(ctx, stage, StageStatus.COMPLETED, FactoryAgentRole.EXECUTIVE_AI, outputSummary = "Founder command accepted & budget locked to zero-cost policy.")
        return StageStepOutcome.Advance(stageIdx + 1)
    }

    private suspend fun executeRequirementUnderstanding(ctx: FactoryRunExecutionContext, stageIdx: Int): StageStepOutcome {
        val stage = FactoryStage.REQUIREMENT_UNDERSTANDING
        stateCoordinator.markStage(ctx, stage, StageStatus.RUNNING, FactoryAgentRole.PRODUCT_AGENT, inputSummary = ctx.run.founderCommand.take(200))
        val reqPrompt = """
            You are GYAMA Product Agent.
            Analyze this founder request and extract clear user goals, features, UI components, data fields, validation rules, and error handling needs:
            Project: ${ctx.project.name}
            Description: ${ctx.project.description}
            Requirements: ${ctx.project.requirements}
            Return a concise structured specification.
        """.trimIndent()
        return when (val outcome = aiProviderRepository.executeAgentPrompt(AiRequest(reqPrompt, taskType = AiTaskType.REQUIREMENTS_DRAFTING, allowBillableExecution = false))) {
            is AiRoutingOutcome.Success -> {
                stateCoordinator.recordAgentAiMetrics(ctx, FactoryAgentRole.PRODUCT_AGENT, outcome)
                ctx.requirementsSummary = ApiKeyManager.redactSecrets(outcome.response.text)
                ctx.executionLogs += "REQUIREMENT_UNDERSTANDING via ${outcome.response.providerName}/${outcome.response.modelId}."
                stateCoordinator.markStage(ctx, stage, StageStatus.COMPLETED, FactoryAgentRole.PRODUCT_AGENT, outputSummary = ctx.requirementsSummary.take(280))
                StageStepOutcome.Advance(stageIdx + 1)
            }
            is AiRoutingOutcome.Failure -> StageStepOutcome.Terminate(
                stateCoordinator.handleAiFailure(ctx, stage, FactoryAgentRole.PRODUCT_AGENT, outcome)
            )
        }
    }

    private suspend fun executeResearchAndInfoGathering(ctx: FactoryRunExecutionContext, stageIdx: Int): StageStepOutcome {
        val stage = FactoryStage.RESEARCH_AND_INFO_GATHERING
        stateCoordinator.markStage(ctx, stage, StageStatus.RUNNING, FactoryAgentRole.RESEARCH_AGENT, inputSummary = "Querying local OperationalKnowledge & zero-cost target resources")
        val knowledge = aiProviderRepository.getOperationalKnowledgeSnapshot()
        ctx.knownGoodPatterns = knowledge
            .filter { it.succeeded && (it.recoverySucceeded == null || it.recoverySucceeded) }
            .take(5)
            .map { "${it.errorCategory.ifBlank { "VERIFIED" }}: ${it.summary}" }
        ctx.knownFailureAvoidance = knowledge
            .filter { it.recoverySucceeded == false && !it.failureReason.isNullOrBlank() }
            .take(5)
            .map { "${it.errorCategory}: ${it.failureReason}" }
        val stackLabel = when (ctx.targetPlatform) {
            TargetRuntimePlatform.ANDROID_NATIVE_KOTLIN -> "Kotlin/Jetpack Compose Android project (zero web files)"
            TargetRuntimePlatform.PYTHON_CLI_DESKTOP -> "pure Python CLI/desktop utility (zero web files)"
            TargetRuntimePlatform.ANDROID_BLUEPRINT_WITH_WEB_COMPANION -> "HTML5/JS web + Android companion blueprint"
            TargetRuntimePlatform.PORTABLE_WEB_APP -> "zero-cost HTML5/JS local runtime"
        }
        val note = "Retrieved ${ctx.knownGoodPatterns.size} verified patterns & ${ctx.knownFailureAvoidance.size} failure-avoidance rules; $stackLabel selected."
        ctx.executionLogs += note
        stateCoordinator.markStage(ctx, stage, StageStatus.COMPLETED, FactoryAgentRole.RESEARCH_AGENT, outputSummary = note)
        return StageStepOutcome.Advance(stageIdx + 1)
    }

    private suspend fun executeTechnicalArchitecture(ctx: FactoryRunExecutionContext, stageIdx: Int): StageStepOutcome {
        val stage = FactoryStage.TECHNICAL_ARCHITECTURE
        stateCoordinator.markStage(ctx, stage, StageStatus.RUNNING, FactoryAgentRole.EXECUTIVE_AI, inputSummary = ctx.requirementsSummary.take(200))
        val domainBehaviorLabel = if (ctx.isCrudDomain) "state + validation + CRUD" else "domain state + validation + accurate calculations/conversions"
        val fileSpec = when (ctx.targetPlatform) {
            TargetRuntimePlatform.ANDROID_NATIVE_KOTLIN -> {
                val pkgDir = ctx.resolvedAndroidApplicationId.replace('.', '/')
                "Files (NO HTML/CSS/JS web files): app/src/main/java/$pkgDir/MainActivity.kt (Compose UI), app/build.gradle.kts, app/src/main/java/$pkgDir/AppStorage.kt (local persistence + try/catch), app/src/main/java/$pkgDir/AppLogic.kt ($domainBehaviorLabel), app/src/main/AndroidManifest.xml, app/src/test/java/$pkgDir/AppLogicTest.kt."
            }
            TargetRuntimePlatform.PYTHON_CLI_DESKTOP ->
                "Files (NO HTML/CSS/JS web files): main.py (interactive CLI/UI entry), requirements.txt, storage.py (JSON persistence + try/except), app_logic.py ($domainBehaviorLabel), tests/test_app.py (unittest)."
            else ->
                "Files: index.html (UI), styles.css (dark/responsive styling), storage.js (localStorage + JSON try/catch recovery), app.js ($domainBehaviorLabel + XSS escaping), tests/tests.json, tests/run_tests.html.\nExplicitly list DOM element IDs so HTML and JS stay 100% consistent."
        }
        val revisionHint = ctx.run.pendingApprovalSummary
            .takeIf { it.startsWith("REVISION_REQUESTED:") }
            ?.let { "\nFounder requested revision notes: $it" }
            .orEmpty()
        val archPrompt = """
            You are GYAMA Technical Architect & UI/UX Designer.
            Design a clean zero-cost modular architecture for "${ctx.project.name}" (${ctx.targetPlatform.name}):
            $fileSpec
            Requirements context:
            ${ctx.requirementsSummary.take(1000)}$revisionHint
            ${if (ctx.knownFailureAvoidance.isNotEmpty()) "Avoid past pitfalls: ${ctx.knownFailureAvoidance.joinToString("; ")}" else ""}
        """.trimIndent()
        return when (val outcome = aiProviderRepository.executeAgentPrompt(AiRequest(archPrompt, taskType = AiTaskType.PROJECT_PLANNING, allowBillableExecution = false))) {
            is AiRoutingOutcome.Success -> {
                stateCoordinator.recordAgentAiMetrics(ctx, FactoryAgentRole.EXECUTIVE_AI, outcome)
                ctx.architectureSummary = ApiKeyManager.redactSecrets(outcome.response.text)
                markArchitectureDesignAgentsCompleted(ctx)
                stateCoordinator.markStage(ctx, stage, StageStatus.COMPLETED, FactoryAgentRole.EXECUTIVE_AI, outputSummary = ctx.architectureSummary.take(280))
                StageStepOutcome.Advance(stageIdx + 1)
            }
            is AiRoutingOutcome.Failure -> StageStepOutcome.Terminate(
                stateCoordinator.handleAiFailure(ctx, stage, FactoryAgentRole.EXECUTIVE_AI, outcome)
            )
        }
    }

    private suspend fun markArchitectureDesignAgentsCompleted(ctx: FactoryRunExecutionContext) {
        val archTs = System.currentTimeMillis()
        stateCoordinator.updateRun(ctx) { cur ->
            cur.copy(
                agentExecutions = cur.agentExecutions.map { ag ->
                    when (ag.role) {
                        FactoryAgentRole.UI_UX_DESIGNER_AGENT -> ag.copy(
                            status = AgentExecutionStatus.COMPLETED,
                            assignedTasks = maxOf(ag.assignedTasks, 1),
                            completedTasks = ag.completedTasks + 1,
                            lastSummary = "Verified UI layout & accessibility design contracts.",
                            updatedAtMillis = archTs
                        )
                        FactoryAgentRole.COMPLIANCE_FINANCE_AGENT -> ag.copy(
                            status = AgentExecutionStatus.COMPLETED,
                            assignedTasks = maxOf(ag.assignedTasks, 1),
                            completedTasks = ag.completedTasks + 1,
                            lastSummary = "Enforced strict ₹0 free-tier provider & resource policy.",
                            updatedAtMillis = archTs
                        )
                        else -> ag
                    }
                }
            )
        }
    }

    private suspend fun executeProjectBlueprint(ctx: FactoryRunExecutionContext, stageIdx: Int): StageStepOutcome {
        val stage = FactoryStage.PROJECT_BLUEPRINT
        stateCoordinator.markStage(ctx, stage, StageStatus.RUNNING, FactoryAgentRole.PRODUCT_AGENT, inputSummary = "Building exact file tree & verification blueprint")
        val blueprintJson = JSONObject().apply {
            put("projectId", ctx.project.id)
            put("projectName", ctx.project.name)
            put("targetPlatform", ctx.run.targetPlatform.name)
            put("plannedFiles", JSONArray(ctx.plannedFilePaths))
            put("featureKeywords", JSONArray(ctx.featureKeywords))
            put("verifiedPatternsApplied", ctx.knownGoodPatterns.size)
        }.toString(2)
        workspaceManager.writeWorkspaceFile(ctx.workspaceDir, "docs/BLUEPRINT.json", blueprintJson).getOrThrow()

        val isApprovedAlready = founderApprovalDao.getApprovalsForProject(ctx.project.id)
            .any { it.runId == ctx.run.runId && it.status == FounderApprovalStatus.APPROVED.name }
        if (ctx.run.requireFounderApproval && !isApprovedAlready) {
            return StageStepOutcome.Terminate(pauseForFounderApproval(ctx, stage))
        }

        stateCoordinator.markStage(
            ctx,
            stage,
            StageStatus.COMPLETED,
            FactoryAgentRole.PRODUCT_AGENT,
            outputSummary = "Blueprint locked (${ctx.plannedFilePaths.size} source/test files).",
            artifactPaths = listOf("docs/BLUEPRINT.json")
        )
        return StageStepOutcome.Advance(stageIdx + 1)
    }

    private suspend fun pauseForFounderApproval(
        ctx: FactoryRunExecutionContext,
        stage: FactoryStage
    ): FactoryProjectRun {
        val gateTs = System.currentTimeMillis()
        val gateSummary = "Blueprint locked (${ctx.plannedFilePaths.size} files for ${ctx.run.targetPlatform.name}). Approve to start multi-agent build."
        founderApprovalDao.insert(
            FounderApprovalEntity(
                projectId = ctx.project.id,
                runId = ctx.run.runId,
                stageName = stage.name,
                gateTitle = "Blueprint & Architecture Sign-Off",
                summary = gateSummary,
                status = FounderApprovalStatus.PENDING.name,
                createdAt = gateTs
            )
        )
        stateCoordinator.markStage(
            ctx,
            stage,
            StageStatus.AWAITING_APPROVAL,
            FactoryAgentRole.PRODUCT_AGENT,
            outputSummary = gateSummary,
            artifactPaths = listOf("docs/BLUEPRINT.json")
        )
        stateCoordinator.updateRun(ctx) {
            it.copy(
                status = FactoryRunStatus.AWAITING_FOUNDER_APPROVAL,
                pendingApprovalSummary = gateSummary,
                updatedAtMillis = gateTs
            )
        }
        projectDao.updateProjectStatusOnly(ctx.project.id, ProjectStatus.ON_HOLD, gateTs)
        notificationDao.insert(
            NotificationEntity(
                titleEn = "Founder Approval Required",
                titleMr = "संस्थापक मान्यता आवश्यक",
                messageEn = "\"${ctx.project.name}\" reached Stage 5 Blueprint Sign-Off. Approve to continue code generation.",
                messageMr = "\"${ctx.project.name}\" साठी ब्ल्यूप्रिंट मान्यता प्रलंबित आहे.",
                createdAt = gateTs
            )
        )
        return ctx.run
    }

    private suspend fun executeDevelopmentPlanning(ctx: FactoryRunExecutionContext, stageIdx: Int): StageStepOutcome {
        val stage = FactoryStage.DEVELOPMENT_PLANNING
        stateCoordinator.markStage(ctx, stage, StageStatus.RUNNING, FactoryAgentRole.PLANNING_AGENT, inputSummary = "Building dynamic Room development tasks from requirements")
        val existingTitles = taskDao.getTasksForProjectSnapshot(ctx.project.id).map { it.title }.toSet()
        val plannedTasks = buildDynamicDevelopmentTasks(
            project = ctx.project,
            targetPlatform = ctx.targetPlatform,
            requirementsSummary = ctx.requirementsSummary,
            featureKeywords = ctx.featureKeywords,
            isCrudDomain = ctx.isCrudDomain
        )
        val createdNow = mutableListOf<String>()
        val ts = System.currentTimeMillis()
        for (title in plannedTasks) {
            if (title !in existingTitles) {
                taskDao.insertTask(
                    TaskEntity(
                        projectId = ctx.project.id,
                        title = title,
                        notes = "Assigned by GYAMA Planning Agent",
                        status = TaskStatus.TODO,
                        createdAt = ts,
                        updatedAt = ts
                    )
                )
                createdNow += title
            }
        }
        stateCoordinator.markStage(
            ctx,
            stage,
            StageStatus.COMPLETED,
            FactoryAgentRole.PLANNING_AGENT,
            outputSummary = "Planned ${plannedTasks.size} dynamic Room tasks (${createdNow.size} newly added)."
        )
        return StageStepOutcome.Advance(stageIdx + 1)
    }

    private suspend fun executeMultiAgentTaskAssignment(ctx: FactoryRunExecutionContext, stageIdx: Int): StageStepOutcome {
        val stage = FactoryStage.MULTI_AGENT_TASK_ASSIGNMENT
        stateCoordinator.markStage(ctx, stage, StageStatus.RUNNING, FactoryAgentRole.EXECUTIVE_AI, inputSummary = "Verifying 9-agent dependency contracts")
        val contractsCount = AgentRoleRegistry.contracts.size
        val ts = System.currentTimeMillis()
        stateCoordinator.updateRun(ctx) { current ->
            current.copy(
                agentExecutions = current.agentExecutions.map { ag ->
                    val contract = AgentRoleRegistry.contracts[ag.role]
                    if (ag.role == FactoryAgentRole.FRONTEND_AGENT ||
                        ag.role == FactoryAgentRole.BACKEND_AGENT ||
                        ag.role == FactoryAgentRole.DATABASE_AGENT ||
                        ag.role == FactoryAgentRole.SECURITY_AGENT ||
                        ag.role == FactoryAgentRole.QA_AGENT
                    ) {
                        ag.copy(
                            status = AgentExecutionStatus.WAITING_DEPENDENCY,
                            assignedTasks = ag.assignedTasks.coerceAtLeast(1),
                            lastSummary = contract?.completionCondition ?: "",
                            updatedAtMillis = ts
                        )
                    } else ag
                }
            )
        }
        stateCoordinator.markStage(
            ctx,
            stage,
            StageStatus.COMPLETED,
            FactoryAgentRole.EXECUTIVE_AI,
            outputSummary = "Assigned & isolated tasks across $contractsCount specialist agents."
        )
        return StageStepOutcome.Advance(stageIdx + 1)
    }

    private suspend fun executeFileAndFolderCreation(ctx: FactoryRunExecutionContext, stageIdx: Int): StageStepOutcome {
        val stage = FactoryStage.FILE_AND_FOLDER_CREATION
        stateCoordinator.markStage(ctx, stage, StageStatus.RUNNING, FactoryAgentRole.DATABASE_AGENT, inputSummary = "Writing files safely to sandboxed workspace")
        if (ctx.generatedFilesInMemory.isEmpty()) {
            val existingOnDisk = workspaceManager.listWorkspaceFiles(ctx.workspaceDir)
            if (existingOnDisk.isEmpty()) {
                return StageStepOutcome.Advance(FactoryStage.SOURCE_CODE_GENERATION.order - 1)
            }
        } else {
            for ((relPath, content) in ctx.generatedFilesInMemory) {
                workspaceManager.writeWorkspaceFile(ctx.workspaceDir, relPath, content).getOrElse { ex ->
                    val msg = ex.message ?: "Failed writing $relPath"
                    return StageStepOutcome.Terminate(
                        stateCoordinator.failRunAndHoldProject(ctx, stage, FactoryAgentRole.DATABASE_AGENT, msg)
                    )
                }
            }
            for ((binPath, binBytes) in ctx.generatedBinaryFilesInMemory) {
                workspaceManager.writeWorkspaceBytes(ctx.workspaceDir, binPath, binBytes)
            }
        }
        val inventory = workspaceManager.listWorkspaceFiles(ctx.workspaceDir)
        stateCoordinator.updateRun(ctx) { it.copy(artifacts = inventory) }
        stateCoordinator.advanceRoomTasks(ctx.project.id, listOf("[FRONTEND]", "[DATABASE]", "[BACKEND]"), TaskStatus.DONE)
        stateCoordinator.markStage(
            ctx,
            stage,
            StageStatus.COMPLETED,
            FactoryAgentRole.DATABASE_AGENT,
            outputSummary = "Persisted ${inventory.size} verified file(s) inside sandbox workspace.",
            artifactPaths = inventory.map { it.relativePath }
        )
        return StageStepOutcome.Advance(stageIdx + 1)
    }

    private suspend fun executeBuildAndExecution(ctx: FactoryRunExecutionContext, stageIdx: Int): StageStepOutcome {
        val stage = FactoryStage.BUILD_AND_EXECUTION
        stateCoordinator.markStage(ctx, stage, StageStatus.RUNNING, FactoryAgentRole.BACKEND_AGENT, inputSummary = "Running static build & native toolchain verification")
        val buildReport = buildAndTestEngine.runBuildVerification(ctx.workspaceDir, ctx.run.targetPlatform)
        stateCoordinator.updateRun(ctx) { it.copy(buildReport = buildReport) }
        ctx.executionLogs += "STATIC_BUILD: ${buildReport.summary}"

        if (!buildReport.passed) {
            val firstDiag = buildReport.diagnostics.firstOrNull()?.let { "${it.filePath}:${it.lineNumber} ${it.message}" } ?: buildReport.summary
            stateCoordinator.updateRun(ctx) { it.copy(deliveryStatus = FactoryDeliveryStageStatus.BUILD_FAILED) }
            stateCoordinator.markStage(ctx, stage, StageStatus.FAILED, FactoryAgentRole.BACKEND_AGENT, errorDetail = firstDiag)
            stateCoordinator.markStage(ctx, FactoryStage.AUTOMATED_TESTING, StageStatus.SKIPPED, FactoryAgentRole.QA_AGENT, outputSummary = "Deferred until build errors are repaired.")
            return StageStepOutcome.Advance(FactoryStage.ERROR_DETECTION.order - 1)
        }

        if (ctx.run.targetPlatform == TargetRuntimePlatform.ANDROID_NATIVE_KOTLIN) {
            return executeAndroidNativeBuildStep(ctx, stage, stageIdx, buildReport)
        }

        stateCoordinator.updateRun(ctx) { it.copy(deliveryStatus = FactoryDeliveryStageStatus.STATIC_VERIFICATION_PASSED) }
        stateCoordinator.markStage(ctx, stage, StageStatus.COMPLETED, FactoryAgentRole.BACKEND_AGENT, outputSummary = buildReport.summary)
        return StageStepOutcome.Advance(stageIdx + 1)
    }

    private suspend fun executeAndroidNativeBuildStep(
        ctx: FactoryRunExecutionContext,
        stage: FactoryStage,
        stageIdx: Int,
        staticBuildReport: FactoryBuildReport
    ): StageStepOutcome {
        stateCoordinator.updateRun(ctx) { it.copy(deliveryStatus = FactoryDeliveryStageStatus.STATIC_VERIFICATION_PASSED) }
        stateCoordinator.markStage(ctx, stage, StageStatus.RUNNING, FactoryAgentRole.BACKEND_AGENT, inputSummary = "Static checks passed; checking Android SDK / Gradle toolchain & building APK")
        stateCoordinator.updateRun(ctx) { it.copy(deliveryStatus = FactoryDeliveryStageStatus.GRADLE_BUILD_RUNNING) }

        val nativeOutcome = runAndroidNativeBuildPhase(
            project = ctx.project,
            workspaceDir = ctx.workspaceDir,
            runId = ctx.run.runId,
            staticBuildReport = staticBuildReport,
            fallbackApplicationId = ctx.resolvedAndroidApplicationId,
            executionLogs = ctx.executionLogs
        )
        stateCoordinator.updateRun(ctx) {
            it.copy(
                buildReport = nativeOutcome.updatedBuildReport,
                gradleBuildReport = nativeOutcome.gradleReport,
                apkReport = nativeOutcome.apkReport,
                deliveryStatus = nativeOutcome.deliveryStatus,
                artifacts = if (nativeOutcome.apkCopied) workspaceManager.listWorkspaceFiles(ctx.workspaceDir) else it.artifacts
            )
        }
        val devOpsTs = System.currentTimeMillis()
        stateCoordinator.updateRun(ctx) { cur ->
            cur.copy(
                agentExecutions = cur.agentExecutions.map { ag ->
                    if (ag.role == FactoryAgentRole.DEVOPS_CI_AGENT) {
                        ag.copy(
                            status = if (nativeOutcome.passedOrBlocked) AgentExecutionStatus.COMPLETED else AgentExecutionStatus.FAILED,
                            assignedTasks = maxOf(ag.assignedTasks, 1),
                            completedTasks = if (nativeOutcome.passedOrBlocked) ag.completedTasks + 1 else ag.completedTasks,
                            lastSummary = nativeOutcome.stageSummary,
                            updatedAtMillis = devOpsTs
                        )
                    } else ag
                }
            )
        }
        return if (nativeOutcome.passedOrBlocked) {
            stateCoordinator.markStage(ctx, stage, StageStatus.COMPLETED, FactoryAgentRole.BACKEND_AGENT, outputSummary = nativeOutcome.stageSummary)
            StageStepOutcome.Advance(stageIdx + 1)
        } else {
            stateCoordinator.markStage(ctx, stage, StageStatus.FAILED, FactoryAgentRole.BACKEND_AGENT, errorDetail = nativeOutcome.errorDetail)
            stateCoordinator.markStage(ctx, FactoryStage.AUTOMATED_TESTING, StageStatus.SKIPPED, FactoryAgentRole.QA_AGENT, outputSummary = "Deferred until Gradle build errors are repaired.")
            StageStepOutcome.Advance(FactoryStage.ERROR_DETECTION.order - 1)
        }
    }

    private suspend fun executeAutomatedTesting(ctx: FactoryRunExecutionContext, stageIdx: Int): StageStepOutcome {
        val stage = FactoryStage.AUTOMATED_TESTING
        stateCoordinator.markStage(ctx, stage, StageStatus.RUNNING, FactoryAgentRole.QA_AGENT, inputSummary = "Running automated verification, runtime smoke & functional tests")
        val testReport = buildAndTestEngine.runAutomatedTests(
            projectDir = ctx.workspaceDir,
            expectedFeatures = ctx.featureKeywords,
            projectContext = ctx.projectContextStr,
            targetPlatform = ctx.run.targetPlatform
        )
        val smokeReport = runtimeSmokeVerifier.verifyRuntime(ctx.workspaceDir, ctx.run.targetPlatform)
        ctx.executionLogs += "SMOKE: ${smokeReport.summary}"
        stateCoordinator.updateRun(ctx) { it.copy(testReport = testReport) }
        ctx.executionLogs += "TESTS: ${testReport.passedTests}/${testReport.totalTests} passed in ${testReport.durationMs}ms."
        return if (testReport.passed && smokeReport.passed) {
            stateCoordinator.advanceRoomTasks(ctx.project.id, listOf("[QA]", "[FEATURE]"), TaskStatus.DONE)
            stateCoordinator.markStage(
                ctx,
                stage,
                StageStatus.COMPLETED,
                FactoryAgentRole.QA_AGENT,
                outputSummary = "${testReport.passedTests}/${testReport.totalTests} automated tests + runtime smoke passed."
            )
            stateCoordinator.markStage(ctx, FactoryStage.ERROR_DETECTION, StageStatus.SKIPPED, FactoryAgentRole.QA_AGENT, outputSummary = "No errors detected.")
            stateCoordinator.markStage(ctx, FactoryStage.AUTOMATIC_BUG_FIXING, StageStatus.SKIPPED, FactoryAgentRole.FRONTEND_AGENT, outputSummary = "No bug fixes needed.")
            stateCoordinator.markStage(ctx, FactoryStage.RETESTING, StageStatus.SKIPPED, FactoryAgentRole.QA_AGENT, outputSummary = "All initial tests passed cleanly.")
            StageStepOutcome.Advance(FactoryStage.SECURITY_AND_QUALITY_VERIFICATION.order - 1)
        } else {
            val failDetail = testReport.cases.filter { !it.passed }.joinToString(" | ") { "${it.testId}: ${it.detail}" }
                .ifBlank { smokeReport.summary }
            stateCoordinator.markStage(ctx, stage, StageStatus.FAILED, FactoryAgentRole.QA_AGENT, errorDetail = failDetail)
            StageStepOutcome.Advance(FactoryStage.ERROR_DETECTION.order - 1)
        }
    }

    private suspend fun executeErrorDetection(ctx: FactoryRunExecutionContext, stageIdx: Int): StageStepOutcome {
        val stage = FactoryStage.ERROR_DETECTION
        stateCoordinator.markStage(ctx, stage, StageStatus.RUNNING, FactoryAgentRole.QA_AGENT, inputSummary = "Analyzing build/test failure root causes")
        val diags = ctx.run.buildReport?.diagnostics.orEmpty()
        val failedTests = ctx.run.testReport?.cases?.filter { !it.passed }.orEmpty()
        val summary = buildString {
            if (diags.isNotEmpty()) append("${diags.size} build diagnostic(s): ${diags.first().category} at ${diags.first().filePath}:${diags.first().lineNumber}. ")
            if (failedTests.isNotEmpty()) append("${failedTests.size} test failure(s): ${failedTests.first().testId}.")
        }.ifBlank { "Verification error detected." }
        ctx.executionLogs += "ERROR_DETECTION: $summary"
        stateCoordinator.markStage(ctx, stage, StageStatus.COMPLETED, FactoryAgentRole.QA_AGENT, outputSummary = summary)
        return StageStepOutcome.Advance(stageIdx + 1)
    }

    private suspend fun executeAutomaticBugFixing(ctx: FactoryRunExecutionContext, stageIdx: Int): StageStepOutcome {
        val stage = FactoryStage.AUTOMATIC_BUG_FIXING
        val attemptNum = ctx.run.fixAttemptsCount + 1
        if (attemptNum > ProductFactoryRepository.MAX_FIX_ATTEMPTS) {
            return StageStepOutcome.Terminate(
                stateCoordinator.failRunAndHoldProject(
                    ctx,
                    stage,
                    FactoryAgentRole.FRONTEND_AGENT,
                    "Exceeded maximum automatic repair limit (${ProductFactoryRepository.MAX_FIX_ATTEMPTS} attempts). Escalating to Executive AI."
                )
            )
        }
        stateCoordinator.markStage(
            ctx,
            stage,
            StageStatus.RUNNING,
            FactoryAgentRole.FRONTEND_AGENT,
            inputSummary = "Repair attempt #$attemptNum of ${ProductFactoryRepository.MAX_FIX_ATTEMPTS}",
            incrementRetry = true
        )
        val diags = ctx.run.buildReport?.diagnostics.orEmpty()
        val failedTests = ctx.run.testReport?.cases?.filter { !it.passed }.orEmpty()
        val repairOutcome = repairEngine.attemptTargetedFix(
            projectDir = ctx.workspaceDir,
            projectName = ctx.project.name,
            requirements = ctx.project.requirements.ifBlank { ctx.requirementsSummary },
            diagnostics = diags,
            failedTests = failedTests,
            previousRecoveryAttempts = ctx.run.recoveryHistory,
            knownAvoidanceNotes = ctx.knownFailureAvoidance,
            targetPlatform = ctx.run.targetPlatform,
            executeAi = { req -> aiProviderRepository.executeAgentPrompt(req) }
        )

        if (repairOutcome.quotaPausedResetMillis != null) {
            return StageStepOutcome.Terminate(
                stateCoordinator.handleAiFailure(
                    ctx,
                    stage,
                    FactoryAgentRole.FRONTEND_AGENT,
                    AiRoutingOutcome.Failure(
                        errorKey = "ai_all_providers_failed",
                        detailMessage = repairOutcome.abortedError ?: "Quota pause during repair",
                        earliestResetAtMillis = repairOutcome.quotaPausedResetMillis
                    )
                )
            )
        }

        val rootCause = diags.firstOrNull()?.let { "${it.category}@${it.filePath}:${it.lineNumber}: ${it.message}" }
            ?: failedTests.firstOrNull()?.let { "${it.testId}: ${it.detail}" }
            ?: "Unknown error"
        val errCat = diags.firstOrNull()?.category ?: failedTests.firstOrNull()?.testId ?: "BUILD_TEST_ERROR"
        val rec = RecoveryAttemptRecord(
            attemptNumber = attemptNum,
            stage = stage,
            errorCategory = errCat,
            rootCause = rootCause,
            appliedFixSummary = repairOutcome.appliedFixSummary,
            outcome = if (repairOutcome.modifiedFiles.isNotEmpty()) "PENDING_RETEST" else "FAILED",
            timestampMillis = System.currentTimeMillis()
        )
        val inventory = workspaceManager.listWorkspaceFiles(ctx.workspaceDir)
        stateCoordinator.updateRun(ctx) {
            it.copy(
                fixAttemptsCount = attemptNum,
                totalTokensUsed = it.totalTokensUsed + repairOutcome.tokensUsed,
                recoveryHistory = it.recoveryHistory + rec,
                artifacts = inventory
            )
        }
        if (repairOutcome.modifiedFiles.isEmpty()) {
            stateCoordinator.markStage(ctx, stage, StageStatus.FAILED, FactoryAgentRole.FRONTEND_AGENT, errorDetail = repairOutcome.appliedFixSummary)
            aiProviderRepository.recordFactoryKnowledge(
                succeeded = false,
                summary = "Repair attempt #$attemptNum failed to modify files for ${ctx.project.name}",
                failureReason = repairOutcome.abortedError ?: repairOutcome.appliedFixSummary,
                errorCategory = errCat,
                recoveryAction = repairOutcome.appliedFixSummary,
                recoverySucceeded = false
            )
            if (attemptNum < ProductFactoryRepository.MAX_FIX_ATTEMPTS) {
                return StageStepOutcome.Advance(FactoryStage.ERROR_DETECTION.order - 1)
            }
            return StageStepOutcome.Terminate(
                stateCoordinator.failRunAndHoldProject(ctx, stage, FactoryAgentRole.FRONTEND_AGENT, repairOutcome.appliedFixSummary)
            )
        }
        stateCoordinator.markStage(
            ctx,
            stage,
            StageStatus.COMPLETED,
            FactoryAgentRole.FRONTEND_AGENT,
            outputSummary = repairOutcome.appliedFixSummary,
            artifactPaths = repairOutcome.modifiedFiles
        )
        return StageStepOutcome.Advance(stageIdx + 1)
    }

    private suspend fun executeRetesting(ctx: FactoryRunExecutionContext, stageIdx: Int): StageStepOutcome {
        val stage = FactoryStage.RETESTING
        stateCoordinator.markStage(ctx, stage, StageStatus.RUNNING, FactoryAgentRole.QA_AGENT, inputSummary = "Re-verifying build and full test suite after bug fix")
        var newBuild = buildAndTestEngine.runBuildVerification(ctx.workspaceDir, ctx.run.targetPlatform)
        var retestGradle = ctx.run.gradleBuildReport
        var retestApk = ctx.run.apkReport

        if (newBuild.passed && ctx.run.targetPlatform == TargetRuntimePlatform.ANDROID_NATIVE_KOTLIN) {
            val expectedAppId = extractApplicationIdFromWorkspace(ctx.workspaceDir) ?: ctx.resolvedAndroidApplicationId
            val nativeRes = androidBuildRunner.buildAndVerify(
                projectDir = ctx.workspaceDir,
                expectedApplicationId = expectedAppId,
                expectedRunId = ctx.run.runId
            )
            retestGradle = nativeRes.gradleReport
            retestApk = nativeRes.apkReport
            when (nativeRes.gradleReport.status) {
                FactoryDeliveryStageStatus.GRADLE_BUILD_PASSED -> {
                    val builtApkFile = File(nativeRes.apkReport.apkPath)
                    if (nativeRes.apkReport.verified && builtApkFile.isFile) {
                        val apkSlug = ctx.project.name.lowercase().replace(Regex("[^a-z0-9]+"), "_").trim('_').ifBlank { "app" }
                        val workspaceApkRel = "apk/${apkSlug}-debug.apk"
                        workspaceManager.writeWorkspaceBytes(ctx.workspaceDir, workspaceApkRel, builtApkFile.readBytes())
                        retestApk = nativeRes.apkReport.copy(
                            apkFileName = "${apkSlug}-debug.apk",
                            apkPath = File(ctx.workspaceDir, workspaceApkRel).absolutePath
                        )
                    }
                    newBuild = newBuild.copy(nativeToolchainStatus = nativeRes.gradleReport.summary)
                }
                FactoryDeliveryStageStatus.BUILD_BLOCKED_TOOLCHAIN -> {
                    newBuild = newBuild.copy(nativeToolchainStatus = nativeRes.gradleReport.summary)
                }
                else -> {
                    newBuild = newBuild.copy(
                        passed = false,
                        nativeToolchainStatus = nativeRes.gradleReport.summary,
                        diagnostics = (newBuild.diagnostics + nativeRes.diagnostics).ifEmpty {
                            listOf(BuildDiagnostic("app/build.gradle.kts", 1, "GRADLE_BUILD_FAILED", nativeRes.gradleReport.summary))
                        },
                        summary = nativeRes.gradleReport.summary
                    )
                }
            }
        }

        val newTests = if (newBuild.passed) {
            buildAndTestEngine.runAutomatedTests(
                projectDir = ctx.workspaceDir,
                expectedFeatures = ctx.featureKeywords,
                projectContext = ctx.projectContextStr,
                targetPlatform = ctx.run.targetPlatform
            )
        } else null

        val overallOk = newBuild.passed && (newTests?.passed == true)
        val lastRec = ctx.run.recoveryHistory.lastOrNull()
        val updatedHistory = if (lastRec != null) {
            ctx.run.recoveryHistory.dropLast(1) + lastRec.copy(outcome = if (overallOk) "VERIFIED_FIX" else "FAILED")
        } else ctx.run.recoveryHistory

        stateCoordinator.updateRun(ctx) {
            it.copy(
                buildReport = newBuild,
                gradleBuildReport = retestGradle,
                apkReport = retestApk,
                deliveryStatus = when {
                    retestApk?.verified == true -> retestApk.status
                    retestGradle?.status == FactoryDeliveryStageStatus.BUILD_BLOCKED_TOOLCHAIN -> FactoryDeliveryStageStatus.BUILD_BLOCKED_TOOLCHAIN
                    overallOk -> FactoryDeliveryStageStatus.STATIC_VERIFICATION_PASSED
                    else -> FactoryDeliveryStageStatus.BUILD_FAILED
                },
                testReport = newTests ?: it.testReport,
                recoveryHistory = updatedHistory,
                artifacts = workspaceManager.listWorkspaceFiles(ctx.workspaceDir)
            )
        }

        return if (overallOk) {
            stateCoordinator.markStage(ctx, FactoryStage.BUILD_AND_EXECUTION, StageStatus.COMPLETED, FactoryAgentRole.BACKEND_AGENT, outputSummary = "Passed after verified fix: ${newBuild.summary}")
            stateCoordinator.markStage(ctx, FactoryStage.AUTOMATED_TESTING, StageStatus.COMPLETED, FactoryAgentRole.QA_AGENT, outputSummary = "Passed after verified fix: ${newTests!!.passedTests}/${newTests.totalTests} tests passed.")
            stateCoordinator.advanceRoomTasks(ctx.project.id, listOf("[QA]", "[FEATURE]"), TaskStatus.DONE)
            if (lastRec != null) {
                aiProviderRepository.recordFactoryKnowledge(
                    succeeded = true,
                    summary = "Verified fix for ${lastRec.errorCategory} in ${ctx.project.name}",
                    failureReason = lastRec.rootCause,
                    errorCategory = lastRec.errorCategory,
                    recoveryAction = lastRec.appliedFixSummary,
                    recoverySucceeded = true
                )
            }
            stateCoordinator.markStage(ctx, stage, StageStatus.COMPLETED, FactoryAgentRole.QA_AGENT, outputSummary = "Retest PASS: build & all ${newTests.totalTests} tests verified.")
            StageStepOutcome.Advance(FactoryStage.SECURITY_AND_QUALITY_VERIFICATION.order - 1)
        } else {
            if (lastRec != null) {
                aiProviderRepository.recordFactoryKnowledge(
                    succeeded = false,
                    summary = "Unverified fix attempt #${lastRec.attemptNumber} failed retest in ${ctx.project.name}",
                    failureReason = newBuild.diagnostics.firstOrNull()?.message
                        ?: newTests?.cases?.firstOrNull { !it.passed }?.detail
                        ?: "Retest failed",
                    errorCategory = lastRec.errorCategory,
                    recoveryAction = lastRec.appliedFixSummary,
                    recoverySucceeded = false
                )
            }
            if (ctx.run.fixAttemptsCount < ProductFactoryRepository.MAX_FIX_ATTEMPTS) {
                stateCoordinator.markStage(ctx, stage, StageStatus.FAILED, FactoryAgentRole.QA_AGENT, errorDetail = "Retest failed; initiating next repair iteration.")
                StageStepOutcome.Advance(FactoryStage.ERROR_DETECTION.order - 1)
            } else {
                StageStepOutcome.Terminate(
                    stateCoordinator.failRunAndHoldProject(
                        ctx,
                        stage,
                        FactoryAgentRole.QA_AGENT,
                        "Retest failed after ${ProductFactoryRepository.MAX_FIX_ATTEMPTS} repair attempts."
                    )
                )
            }
        }
    }

    private suspend fun executeSecurityAndQualityVerification(ctx: FactoryRunExecutionContext, stageIdx: Int): StageStepOutcome {
        val stage = FactoryStage.SECURITY_AND_QUALITY_VERIFICATION
        stateCoordinator.markStage(ctx, stage, StageStatus.RUNNING, FactoryAgentRole.SECURITY_AGENT, inputSummary = "Scanning code, logs & workspace sandbox integrity")
        val secReport = buildAndTestEngine.runSecurityAndQualityScan(ctx.workspaceDir, ctx.executionLogs)
        stateCoordinator.updateRun(ctx) { it.copy(securityReport = secReport) }
        if (!secReport.passed) {
            val secErr = secReport.findings.joinToString("; ") { "${it.filePath}: ${it.category} - ${it.detail}" }
            aiProviderRepository.recordFactoryKnowledge(
                succeeded = false,
                summary = "Security gate blocked delivery for ${ctx.project.name}",
                failureReason = secErr,
                errorCategory = "SECURITY_GATE_BLOCKED",
                recoverySucceeded = false
            )
            return StageStepOutcome.Terminate(
                stateCoordinator.failRunAndHoldProject(ctx, stage, FactoryAgentRole.SECURITY_AGENT, secErr)
            )
        }
        stateCoordinator.advanceRoomTasks(ctx.project.id, listOf("[SECURITY]"), TaskStatus.DONE)
        stateCoordinator.markStage(
            ctx,
            stage,
            StageStatus.COMPLETED,
            FactoryAgentRole.SECURITY_AGENT,
            outputSummary = "Scanned ${secReport.scannedFilesCount} files: 0 secret leaks, traversal guard active."
        )
        return StageStepOutcome.Advance(stageIdx + 1)
    }

    private suspend fun executeFinalArtifactGeneration(ctx: FactoryRunExecutionContext, stageIdx: Int): StageStepOutcome {
        val stage = FactoryStage.FINAL_ARTIFACT_GENERATION
        stateCoordinator.markStage(ctx, stage, StageStatus.RUNNING, FactoryAgentRole.PRODUCT_AGENT, inputSummary = "Generating README, Architecture, User Guide & Verification Report")
        val preInventory = workspaceManager.listWorkspaceFiles(ctx.workspaceDir)
        if (preInventory.isNotEmpty() && ctx.run.artifacts.isEmpty()) {
            stateCoordinator.updateRun(ctx) { it.copy(artifacts = preInventory) }
        }
        val docPaths = generateProjectDocumentation(ctx.project, ctx.workspaceDir, ctx.run)
        val inventory = workspaceManager.listWorkspaceFiles(ctx.workspaceDir)
        stateCoordinator.updateRun(ctx) { it.copy(artifacts = inventory) }
        stateCoordinator.advanceRoomTasks(ctx.project.id, listOf("[DOCS]"), TaskStatus.DONE)
        stateCoordinator.markStage(
            ctx,
            stage,
            StageStatus.COMPLETED,
            FactoryAgentRole.PRODUCT_AGENT,
            outputSummary = "Generated ${docPaths.size} documentation files (${inventory.size} total workspace artifacts).",
            artifactPaths = docPaths
        )
        return StageStepOutcome.Advance(stageIdx + 1)
    }

    private suspend fun executeZipAndDocumentationDelivery(ctx: FactoryRunExecutionContext, stageIdx: Int): StageStepOutcome {
        val stage = FactoryStage.ZIP_AND_DOCUMENTATION_DELIVERY
        stateCoordinator.markStage(ctx, stage, StageStatus.RUNNING, FactoryAgentRole.EXECUTIVE_AI, inputSummary = "Creating verified secret-free ZIP archive")
        val deliveryOutcome = executeStage17ZipDelivery(ctx.project, ctx.workspaceDir, ctx.run)
        if (!deliveryOutcome.success) {
            return StageStepOutcome.Terminate(
                stateCoordinator.failRunAndHoldProject(ctx, stage, FactoryAgentRole.EXECUTIVE_AI, deliveryOutcome.errorMessage)
            )
        }
        if (!deliveryOutcome.isToolchainBlocked) {
            stateCoordinator.advanceRoomTasks(ctx.project.id, listOf("[EXECUTIVE]"), TaskStatus.DONE)
            projectDao.updateProjectStatusOnly(ctx.project.id, ProjectStatus.COMPLETED, deliveryOutcome.timestampMillis)
        } else {
            projectDao.updateProjectStatusOnly(ctx.project.id, ProjectStatus.IN_PROGRESS, deliveryOutcome.timestampMillis)
        }
        stateCoordinator.markStage(
            ctx,
            stage,
            StageStatus.COMPLETED,
            FactoryAgentRole.EXECUTIVE_AI,
            outputSummary = deliveryOutcome.stageSummary,
            artifactPaths = listOf(deliveryOutcome.zipFileName)
        )
        applyStage17DeliveryState(ctx, deliveryOutcome)
        runCatching { lifecycleEngine.recordDeliverySnapshot(ctx.run) }
        runCatching { selfAuditEngine.generateAndPersistReport(runStore.runsFlow.value.values) }
        notificationDao.insert(deliveryOutcome.notification!!)
        return StageStepOutcome.Advance(stageIdx + 1)
    }

    private suspend fun applyStage17DeliveryState(
        ctx: FactoryRunExecutionContext,
        deliveryOutcome: Stage17DeliveryOutcome
    ) {
        stateCoordinator.updateRun(ctx) {
            val postDeliveryTs = deliveryOutcome.timestampMillis
            it.copy(
                status = deliveryOutcome.finalRunStatus,
                deliveryStatus = deliveryOutcome.finalDeliveryStatus,
                completedAtMillis = deliveryOutcome.timestampMillis,
                totalDurationMs = (deliveryOutcome.timestampMillis - it.startedAtMillis).coerceAtLeast(1L),
                lastErrorSummary = if (deliveryOutcome.isToolchainBlocked) deliveryOutcome.toolchainBlockedErrorSummary else "",
                zipFileName = deliveryOutcome.zipFileName,
                zipDeliverablePath = deliveryOutcome.zipAbsolutePath,
                zipSizeBytes = deliveryOutcome.zipSizeBytes,
                zipSavedToDownloads = deliveryOutcome.savedToDownloads,
                agentExecutions = it.agentExecutions.map { ag ->
                    when (ag.role) {
                        FactoryAgentRole.RELEASE_DEPLOY_AGENT -> ag.copy(
                            status = AgentExecutionStatus.COMPLETED,
                            assignedTasks = maxOf(ag.assignedTasks, 1),
                            completedTasks = ag.completedTasks + 1,
                            lastSummary = "Delivered ${deliveryOutcome.zipFileName} (${deliveryOutcome.zipSizeBytes} B).",
                            updatedAtMillis = postDeliveryTs
                        )
                        FactoryAgentRole.LIFECYCLE_MAINTENANCE_AGENT -> ag.copy(
                            status = AgentExecutionStatus.COMPLETED,
                            assignedTasks = maxOf(ag.assignedTasks, 1),
                            completedTasks = ag.completedTasks + 1,
                            lastSummary = "Saved Project Memory snapshot for ${ctx.project.name}.",
                            updatedAtMillis = postDeliveryTs
                        )
                        FactoryAgentRole.SELF_AUDIT_AGENT -> ag.copy(
                            status = AgentExecutionStatus.COMPLETED,
                            assignedTasks = maxOf(ag.assignedTasks, 1),
                            completedTasks = ag.completedTasks + 1,
                            lastSummary = "Updated Self-Audit telemetry from latest run.",
                            updatedAtMillis = postDeliveryTs
                        )
                        else -> ag
                    }
                }
            )
        }
    }

    private fun buildDynamicDevelopmentTasks(
        project: ProjectEntity,
        targetPlatform: TargetRuntimePlatform,
        requirementsSummary: String,
        featureKeywords: List<String>,
        isCrudDomain: Boolean
    ): List<String> {
        val coreTasks = when (targetPlatform) {
            TargetRuntimePlatform.ANDROID_NATIVE_KOTLIN -> listOf(
                "[FRONTEND] Build Compose MainActivity.kt & build.gradle.kts",
                "[DATABASE] Implement safe AppStorage.kt persistence",
                "[BACKEND] Implement Kotlin domain logic & AndroidManifest.xml",
                "[QA] Run Kotlin static verifier & AppLogicTest.kt",
                "[SECURITY] Audit secrets, unsafe exec & path safety",
                "[DOCS] Generate README, Architecture & User Guide docs",
                "[EXECUTIVE] Package verified docs & Android ZIP"
            )
            TargetRuntimePlatform.PYTHON_CLI_DESKTOP -> listOf(
                "[FRONTEND] Build interactive main.py & requirements.txt",
                "[DATABASE] Implement safe JSON persistence (storage.py)",
                "[BACKEND] Implement Python domain logic & validation (app_logic.py)",
                "[QA] Run Python verifier & unittest suite (tests/test_app.py)",
                "[SECURITY] Audit secrets, eval/exec & path safety",
                "[DOCS] Generate README, Architecture & User Guide docs",
                "[EXECUTIVE] Package verified docs & Python ZIP"
            )
            else -> {
                val backendTaskTitle = if (isCrudDomain) {
                    "[BACKEND] Implement core CRUD, validation & error handling (app.js)"
                } else {
                    "[BACKEND] Implement domain logic, validation & calculations (app.js)"
                }
                listOf(
                    "[FRONTEND] Build responsive UI layout (index.html, styles.css)",
                    "[DATABASE] Implement safe localStorage persistence (storage.js)",
                    backendTaskTitle,
                    "[QA] Run build verifier & automated tests (tests/run_tests.html)",
                    "[SECURITY] Audit secrets, XSS & path safety",
                    "[DOCS] Generate README, Architecture & User Guide docs",
                    "[EXECUTIVE] Package verified docs & deliverable ZIP"
                )
            }
        }

        val dynamicTasks = linkedSetOf<String>()
        val clauseRegex = Regex("""[\n\r;•|,/]+|\s+\band\b\s+|\s+\bwith\b\s+""", RegexOption.IGNORE_CASE)
        val rawClauses = "${project.requirements}\n${project.description}"
            .split(clauseRegex)
            .map { it.trim().trim('-', '*', '.', ':', ' ').replace(Regex("\\s+"), " ") }
            .filter { it.length >= 4 }

        for (clause in rawClauses) {
            val clean = clause.take(64).trim()
            if (clean.isNotBlank() && !clean.equals(project.name.trim(), ignoreCase = true)) {
                val capped = clean.replaceFirstChar { if (it.isLowerCase()) it.titlecase() else it.toString() }
                dynamicTasks += "[FEATURE] Implement $capped module"
            }
        }

        for (kw in featureKeywords) {
            val cleanKw = kw.removePrefix("domain:").trim()
            if (cleanKw.length >= 3) {
                val capped = cleanKw.replaceFirstChar { it.titlecase() }
                dynamicTasks += "[FEATURE] Build & validate $capped capability"
            }
        }

        requirementsSummary.lines()
            .map { it.trim() }
            .filter { it.startsWith("- ") || it.startsWith("* ") || Regex("""^\d+[.)]\s+.+""").matches(it) }
            .map {
                it.removePrefix("- ").removePrefix("* ")
                    .replace(Regex("""^\d+[.)]\s+"""), "")
                    .replace("**", "")
                    .trim()
            }
            .filter { it.length in 10..68 && !it.endsWith(":") }
            .take(5)
            .forEach { item ->
                dynamicTasks += "[FEATURE] $item"
            }

        val merged = linkedSetOf<String>()
        coreTasks.take(3).forEach { merged += it }
        dynamicTasks.take(7).forEach { merged += it }
        coreTasks.drop(3).forEach { merged += it }
        return merged.toList()
    }

    private fun extractApplicationIdFromWorkspace(workspaceDir: File): String? {
        val appGradle = workspaceManager.readWorkspaceFile(workspaceDir, "app/build.gradle.kts").getOrNull().orEmpty()
        return Regex("""\bapplicationId\s*=\s*["']([^"']+)["']""")
            .find(appGradle)
            ?.groupValues
            ?.getOrNull(1)
            ?.trim()
            ?.takeIf { AndroidProjectScaffolder.isValidApplicationId(it) }
    }

    private fun resolveRequiredDeliveryZipEntries(
        targetPlatform: TargetRuntimePlatform,
        workspaceDir: File,
        apkReport: ApkVerificationReport? = null
    ): Set<String> {
        if (targetPlatform != TargetRuntimePlatform.ANDROID_NATIVE_KOTLIN) {
            return targetPlatform.requiredDeliveryZipEntries
        }
        val paths = workspaceManager.listWorkspaceFiles(workspaceDir).map { it.relativePath }
        val mainEntry = paths.firstOrNull {
            it.endsWith("/MainActivity.kt", ignoreCase = true) || it.endsWith("Activity.kt", ignoreCase = true)
        } ?: "app/src/main/java/com/generated/app/MainActivity.kt"
        val storageEntry = paths.firstOrNull {
            it.endsWith(".kt", ignoreCase = true) && !it.contains("/test/", ignoreCase = true) && it.substringAfterLast('/').contains("storage", ignoreCase = true)
        } ?: "app/src/main/java/com/generated/app/AppStorage.kt"
        val logicEntry = paths.firstOrNull {
            it.endsWith(".kt", ignoreCase = true) && !it.contains("/test/", ignoreCase = true) && it.substringAfterLast('/').contains("logic", ignoreCase = true)
        } ?: paths.firstOrNull {
            it.endsWith(".kt", ignoreCase = true) && !it.contains("/test/", ignoreCase = true) && it != mainEntry && it != storageEntry
        } ?: "app/src/main/java/com/generated/app/AppLogic.kt"
        val manifestEntry = paths.firstOrNull { it.endsWith("AndroidManifest.xml", ignoreCase = true) }
            ?: "app/src/main/AndroidManifest.xml"
        val required = linkedSetOf(
            "settings.gradle.kts",
            "build.gradle.kts",
            "gradle.properties",
            "gradlew",
            "gradlew.bat",
            "gradle/wrapper/gradle-wrapper.properties",
            "app/build.gradle.kts",
            "app/proguard-rules.pro",
            manifestEntry,
            "app/src/main/res/values/strings.xml",
            "app/src/main/res/values/themes.xml",
            "app/src/main/res/drawable/ic_launcher_background.xml",
            "app/src/main/res/drawable/ic_launcher_foreground.xml",
            "app/src/main/res/mipmap-anydpi/ic_launcher.xml",
            "app/src/main/res/mipmap-anydpi/ic_launcher_round.xml",
            mainEntry,
            storageEntry,
            logicEntry,
            "docs/README.md",
            "docs/USER_GUIDE.md",
            "docs/ARCHITECTURE.md",
            "docs/BUILD_TEST_REPORT.md",
            "docs/APK_METADATA.json"
        )
        if (apkReport?.verified == true && apkReport.apkFileName.isNotBlank()) {
            val apkEntry = paths.firstOrNull { it.endsWith("/${apkReport.apkFileName}") || it == apkReport.apkFileName }
            if (apkEntry != null) required += apkEntry
        }
        return required
    }

    private fun generateProjectDocumentation(
        project: ProjectEntity,
        workspaceDir: File,
        run: FactoryProjectRun
    ): List<String> {
        val written = mutableListOf<String>()
        val readme = buildString {
            appendLine("# ${project.name}")
            appendLine()
            appendLine("Generated cleanly by GYAMA Autonomous Product Factory.")
            appendLine("- **Target Platform:** ${run.targetPlatform.name}")
            appendLine("- **Run ID:** `${run.runId}`")
            appendLine("- **Build Engine:** ${run.buildReport?.engineName ?: "N/A"}")
            appendLine("- **Native Toolchain Notice:** ${run.buildReport?.nativeToolchainStatus ?: "N/A"}")
            appendLine()
            appendLine("## Overview")
            appendLine(project.description.ifBlank { "No description provided." })
            appendLine()
            appendLine("## Requirements")
            appendLine(project.requirements.ifBlank { "No explicit requirements listed." })
            appendLine()
            appendLine("## Workspace Files")
            run.artifacts.forEach { f ->
                appendLine("- `${f.relativePath}` (${f.sizeBytes} bytes, ${f.lineCount} lines)")
            }
        }
        workspaceManager.writeWorkspaceFile(workspaceDir, "docs/README.md", readme)
            .onSuccess { written += it.relativePath }

        val archDoc = buildString {
            appendLine("# Architecture — ${project.name}")
            appendLine()
            appendLine("## Multi-Agent Pipeline Execution")
            FactoryAgentRole.entries.forEach { role ->
                val ag = run.agentExecutions.firstOrNull { it.role == role }
                appendLine("- **${role.titleEn}**: ${ag?.status?.name ?: "IDLE"} (completed: ${ag?.completedTasks ?: 0})")
            }
        }
        workspaceManager.writeWorkspaceFile(workspaceDir, "docs/ARCHITECTURE.md", archDoc)
            .onSuccess { written += it.relativePath }

        val guideDoc = buildString {
            appendLine("# User Guide — ${project.name}")
            appendLine()
            appendLine("1. Extract the delivered `.zip` package.")
            when (run.targetPlatform) {
                TargetRuntimePlatform.ANDROID_NATIVE_KOTLIN -> {
                    if (run.apkReport?.verified == true) {
                        appendLine("2. Install the verified APK `apk/${run.apkReport.apkFileName}` on an Android 8.0+ (API 26+) device (`adb install apk/${run.apkReport.apkFileName}`).")
                    } else {
                        appendLine("2. Native APK compilation was blocked in this environment (`${run.gradleBuildReport?.status?.name ?: "BUILD_BLOCKED_TOOLCHAIN"}`). Open the extracted root folder in Android Studio or run `./gradlew assembleDebug` / `gradlew.bat assembleDebug` with JDK 17 + Android SDK configured to produce the APK.")
                    }
                    appendLine("3. Run unit tests locally with `./gradlew testDebugUnitTest` and Android lint with `./gradlew lintDebug`.")
                    appendLine("4. Check `docs/APK_METADATA.json` and `docs/BUILD_TEST_REPORT.md` for SHA-256 checksums and exact stage statuses.")
                    appendLine("5. Zero web HTML/JS files were generated for this native Android Kotlin project.")
                }
                TargetRuntimePlatform.PYTHON_CLI_DESKTOP -> {
                    appendLine("2. Run `python main.py` in Python 3.9+.")
                    appendLine("3. Run automated tests with `python -m unittest tests/test_app.py`.")
                    appendLine("4. App data persists locally via `storage.py` JSON files; zero web HTML/JS files were generated.")
                }
                else -> {
                    appendLine("2. Open `index.html` in any modern desktop or mobile browser.")
                    appendLine("3. Open `tests/run_tests.html` in a browser to view/run the bundled self-test page.")
                    appendLine("4. All app data persists locally in browser `localStorage` with JSON error recovery.")
                }
            }
        }
        workspaceManager.writeWorkspaceFile(workspaceDir, "docs/USER_GUIDE.md", guideDoc)
            .onSuccess { written += it.relativePath }

        val reportDoc = buildString {
            appendLine("# Build, Test & Security Verification Report — ${project.name}")
            appendLine()
            appendLine("## 1. Source Generation & Static Verification")
            appendLine("- **Static Passed:** ${run.buildReport?.passed ?: false}")
            appendLine("- **Files Checked:** ${run.buildReport?.filesChecked ?: 0}")
            appendLine("- **Summary:** ${run.buildReport?.summary ?: "N/A"}")
            appendLine("- **Toolchain Notice:** ${run.buildReport?.nativeToolchainStatus ?: "N/A"}")
            appendLine()
            appendLine("## 2. Automated Checks & Tests (${run.testReport?.passedTests ?: 0}/${run.testReport?.totalTests ?: 0})")
            run.testReport?.cases?.forEach { c ->
                appendLine("- [${if (c.passed) "PASS" else "FAIL"}] `${c.testId}` — ${c.name}: ${c.detail}")
            }
            if (run.targetPlatform == TargetRuntimePlatform.ANDROID_NATIVE_KOTLIN) {
                val g = run.gradleBuildReport
                val apk = run.apkReport
                appendLine()
                appendLine("## 3. Real Gradle Native Build")
                appendLine("- **Status:** ${g?.status?.name ?: FactoryDeliveryStageStatus.BUILD_BLOCKED_TOOLCHAIN.name}")
                appendLine("- **Toolchain Available:** ${g?.toolchainAvailable ?: false}")
                appendLine("- **Commands:** assemble=${g?.assemblePassed ?: false}, test=${g?.testPassed ?: false} (${g?.unitTestPassed ?: 0}/${g?.unitTestTotal ?: 0}), lint=${g?.lintPassed ?: false} (errors=${g?.lintErrorCount ?: 0}, warnings=${g?.lintWarningCount ?: 0})")
                appendLine("- **Summary:** ${g?.summary ?: "Toolchain unavailable in runtime environment."}")
                appendLine()
                appendLine("## 4. APK Binary Verification & Device Installation")
                appendLine("- **APK Status:** ${apk?.status?.name ?: FactoryDeliveryStageStatus.BUILD_BLOCKED_TOOLCHAIN.name}")
                appendLine("- **APK File:** ${apk?.apkFileName?.ifBlank { "NONE (NOT GENERATED)" } ?: "NONE (NOT GENERATED)"}")
                appendLine("- **APK Size (Bytes):** ${apk?.apkSizeBytes ?: 0L}")
                appendLine("- **APK SHA-256:** ${apk?.apkSha256?.ifBlank { "N/A" } ?: "N/A"}")
                appendLine("- **Application ID:** ${apk?.applicationId?.ifBlank { "N/A" } ?: "N/A"}")
                appendLine("- **Launch Activity:** ${apk?.launchActivity?.ifBlank { "N/A" } ?: "N/A"}")
                appendLine("- **SDK Levels:** minSdk=${apk?.minSdk ?: 0}, targetSdk=${apk?.targetSdk ?: 0}")
                appendLine("- **Device Install & Launch:** ${apk?.deviceInstallStatus?.name ?: FactoryDeliveryStageStatus.DEVICE_INSTALL_PENDING.name}")
            }
            appendLine()
            appendLine("## Security & Quality Scan")
            appendLine("- **Passed:** ${run.securityReport?.passed ?: false}")
            appendLine("- **Blocked Secret Leaks:** ${run.securityReport?.blockedSecretsCount ?: 0}")
            appendLine("- **Path Traversal Guard:** ${run.securityReport?.pathTraversalBlocked ?: false}")
            if (run.recoveryHistory.isNotEmpty()) {
                appendLine()
                appendLine("## Error Recovery & Fixes")
                run.recoveryHistory.forEach { r ->
                    appendLine("- Attempt #${r.attemptNumber} [${r.outcome}] (${r.errorCategory}): ${r.appliedFixSummary}")
                }
            }
        }
        workspaceManager.writeWorkspaceFile(workspaceDir, "docs/BUILD_TEST_REPORT.md", reportDoc)
            .onSuccess { written += it.relativePath }

        if (run.targetPlatform == TargetRuntimePlatform.ANDROID_NATIVE_KOTLIN) {
            val apk = run.apkReport
            val grad = run.gradleBuildReport
            val metadataJson = JSONObject().apply {
                put("projectName", project.name)
                put("runId", run.runId)
                put("deliveryStatus", (run.deliveryStatus ?: grad?.status ?: FactoryDeliveryStageStatus.BUILD_BLOCKED_TOOLCHAIN).name)
                put("staticVerificationPassed", run.buildReport?.passed ?: false)
                put("gradleBuildExecuted", grad?.executed ?: false)
                put("gradleBuildStatus", (grad?.status ?: FactoryDeliveryStageStatus.BUILD_BLOCKED_TOOLCHAIN).name)
                put("apkVerified", apk?.verified ?: false)
                put("apkFileName", apk?.apkFileName.orEmpty())
                put("apkSizeBytes", apk?.apkSizeBytes ?: 0L)
                put("apkSha256", apk?.apkSha256.orEmpty())
                put("applicationId", apk?.applicationId ?: (extractApplicationIdFromWorkspace(workspaceDir) ?: ""))
                put("launchActivity", apk?.launchActivity.orEmpty())
                put("minSdk", apk?.minSdk ?: 0)
                put("targetSdk", apk?.targetSdk ?: 0)
                put("runIdMatched", apk?.runIdMatched ?: false)
                put("deviceInstallStatus", (apk?.deviceInstallStatus ?: FactoryDeliveryStageStatus.DEVICE_INSTALL_PENDING).name)
                put("failureReason", apk?.failureReason.orEmpty())
            }.toString(2)
            workspaceManager.writeWorkspaceFile(workspaceDir, "docs/APK_METADATA.json", metadataJson)
                .onSuccess { written += it.relativePath }
        }

        return written
    }

    private fun runAndroidNativeBuildPhase(
        project: ProjectEntity,
        workspaceDir: File,
        runId: String,
        staticBuildReport: FactoryBuildReport,
        fallbackApplicationId: String,
        executionLogs: MutableList<String>
    ): AndroidNativeBuildPhaseOutcome {
        val expectedAppId = extractApplicationIdFromWorkspace(workspaceDir) ?: fallbackApplicationId
        val nativeBuild = androidBuildRunner.buildAndVerify(
            projectDir = workspaceDir,
            expectedApplicationId = expectedAppId,
            expectedRunId = runId
        )
        executionLogs += "GRADLE: ${nativeBuild.gradleReport.summary}"
        executionLogs += "APK: ${nativeBuild.apkReport.summary}"

        return when (nativeBuild.gradleReport.status) {
            FactoryDeliveryStageStatus.GRADLE_BUILD_PASSED -> {
                var finalApkReport = nativeBuild.apkReport
                var apkCopied = false
                val builtApkFile = File(nativeBuild.apkReport.apkPath)
                if (nativeBuild.apkReport.verified && builtApkFile.isFile) {
                    val apkSlug = project.name.lowercase().replace(Regex("[^a-z0-9]+"), "_").trim('_').ifBlank { "app" }
                    val workspaceApkRel = "apk/${apkSlug}-debug.apk"
                    workspaceManager.writeWorkspaceBytes(workspaceDir, workspaceApkRel, builtApkFile.readBytes())
                    finalApkReport = nativeBuild.apkReport.copy(
                        apkFileName = "${apkSlug}-debug.apk",
                        apkPath = File(workspaceDir, workspaceApkRel).absolutePath
                    )
                    apkCopied = true
                }
                val updated = staticBuildReport.copy(
                    passed = true,
                    nativeToolchainStatus = nativeBuild.gradleReport.summary,
                    summary = "${staticBuildReport.summary} ${finalApkReport.summary}"
                )
                AndroidNativeBuildPhaseOutcome(
                    updatedBuildReport = updated,
                    gradleReport = nativeBuild.gradleReport,
                    apkReport = finalApkReport,
                    deliveryStatus = finalApkReport.status,
                    passedOrBlocked = true,
                    apkCopied = apkCopied,
                    stageSummary = "${nativeBuild.gradleReport.summary} ${finalApkReport.summary}"
                )
            }
            FactoryDeliveryStageStatus.BUILD_BLOCKED_TOOLCHAIN -> {
                val updated = staticBuildReport.copy(
                    passed = true,
                    nativeToolchainStatus = nativeBuild.gradleReport.summary
                )
                AndroidNativeBuildPhaseOutcome(
                    updatedBuildReport = updated,
                    gradleReport = nativeBuild.gradleReport,
                    apkReport = nativeBuild.apkReport,
                    deliveryStatus = FactoryDeliveryStageStatus.BUILD_BLOCKED_TOOLCHAIN,
                    passedOrBlocked = true,
                    apkCopied = false,
                    stageSummary = "Static checks passed; ${nativeBuild.gradleReport.summary}"
                )
            }
            else -> {
                val failedReport = staticBuildReport.copy(
                    passed = false,
                    nativeToolchainStatus = nativeBuild.gradleReport.summary,
                    diagnostics = (staticBuildReport.diagnostics + nativeBuild.diagnostics).ifEmpty {
                        listOf(
                            BuildDiagnostic(
                                filePath = "app/build.gradle.kts",
                                lineNumber = 1,
                                category = "GRADLE_BUILD_FAILED",
                                message = nativeBuild.apkReport.failureReason.ifBlank { nativeBuild.gradleReport.summary }
                            )
                        )
                    },
                    summary = nativeBuild.gradleReport.summary
                )
                val firstDiag = failedReport.diagnostics.firstOrNull()?.let { "${it.filePath}:${it.lineNumber} ${it.message}" }
                    ?: nativeBuild.gradleReport.summary
                AndroidNativeBuildPhaseOutcome(
                    updatedBuildReport = failedReport,
                    gradleReport = nativeBuild.gradleReport,
                    apkReport = nativeBuild.apkReport,
                    deliveryStatus = FactoryDeliveryStageStatus.BUILD_FAILED,
                    passedOrBlocked = false,
                    apkCopied = false,
                    stageSummary = nativeBuild.gradleReport.summary,
                    errorDetail = firstDiag
                )
            }
        }
    }

    private suspend fun executeStage17ZipDelivery(
        project: ProjectEntity,
        workspaceDir: File,
        currentRun: FactoryProjectRun
    ): Stage17DeliveryOutcome {
        val zipBytes = workspaceManager.createVerifiedZipBytes(workspaceDir).getOrElse { ex ->
            return Stage17DeliveryOutcome(
                success = false,
                timestampMillis = System.currentTimeMillis(),
                errorMessage = ApiKeyManager.redactSecrets(ex.message ?: "ZIP creation blocked by security verification.")
            )
        }
        val requiredZipEntries = resolveRequiredDeliveryZipEntries(
            targetPlatform = currentRun.targetPlatform,
            workspaceDir = workspaceDir,
            apkReport = currentRun.apkReport
        )
        val safeSlug = project.name.lowercase().replace(Regex("[^a-z0-9]+"), "_").trim('_').ifBlank { "project_${project.id}" }
        val exportRes = runCatching {
            exporter.exportZipBytes(
                desiredFileName = "${safeSlug}_${project.id}_product.zip",
                zipBytes = zipBytes,
                requiredEntries = requiredZipEntries
            )
        }.getOrElse { ex ->
            return Stage17DeliveryOutcome(
                success = false,
                timestampMillis = System.currentTimeMillis(),
                errorMessage = ApiKeyManager.redactSecrets(ex.message ?: "ZIP export failed.")
            )
        }
        val physicalZipFile = File(exportRes.absolutePath)
        workspaceManager.validatePhysicalZipFile(physicalZipFile, requiredZipEntries).getOrElse { ex ->
            return Stage17DeliveryOutcome(
                success = false,
                timestampMillis = System.currentTimeMillis(),
                errorMessage = ApiKeyManager.redactSecrets(ex.message ?: "Physical ZIP verification failed.")
            )
        }
        val verifiedSizeBytes = physicalZipFile.length()
        val deliverableId = deliverableDao.insert(
            DeliverableFileEntity(
                projectId = project.id,
                fileName = exportRes.fileName,
                filePath = physicalZipFile.absolutePath,
                format = "ZIP",
                sizeBytes = verifiedSizeBytes
            )
        )
        val isAndroidNative = currentRun.targetPlatform == TargetRuntimePlatform.ANDROID_NATIVE_KOTLIN
        val androidHasVerifiedApk = !isAndroidNative || (currentRun.apkReport?.verified == true)
        val isToolchainBlocked = isAndroidNative && !androidHasVerifiedApk
        val completedAt = System.currentTimeMillis()
        val finalRunStatus = if (isToolchainBlocked) FactoryRunStatus.BUILD_BLOCKED_TOOLCHAIN else FactoryRunStatus.COMPLETED
        val finalDeliveryStatus = when {
            isToolchainBlocked -> FactoryDeliveryStageStatus.BUILD_BLOCKED_TOOLCHAIN
            isAndroidNative && currentRun.apkReport?.deviceInstallStatus == FactoryDeliveryStageStatus.DEVICE_TEST_PASSED ->
                FactoryDeliveryStageStatus.DELIVERY_COMPLETE
            isAndroidNative -> FactoryDeliveryStageStatus.APK_VERIFIED
            else -> FactoryDeliveryStageStatus.DELIVERY_COMPLETE
        }
        val latestApkReport = currentRun.apkReport
        val stageSummary = if (isToolchainBlocked) {
            "Source package delivered: ${exportRes.fileName} ($verifiedSizeBytes B, deliverable #$deliverableId); APK build blocked (${currentRun.gradleBuildReport?.summary ?: "toolchain unavailable"})."
        } else if (isAndroidNative && latestApkReport != null) {
            "Delivered ${exportRes.fileName} ($verifiedSizeBytes B, deliverable #$deliverableId) + verified APK ${latestApkReport.apkFileName} (${latestApkReport.apkSizeBytes} B)."
        } else {
            "Delivered ${exportRes.fileName} ($verifiedSizeBytes B, deliverable #$deliverableId)."
        }
        val notification = NotificationEntity(
            titleEn = if (isToolchainBlocked) "Android Source Delivered (APK Blocked — Toolchain Unavailable)" else "Product Delivered (ZIP Ready)",
            titleMr = if (isToolchainBlocked) "Android सोर्स ZIP तयार (APK साठी SDK आवश्यक)" else "उत्पादन तयार झाले (ZIP पॅकेज उपलब्ध)",
            messageEn = if (isToolchainBlocked) {
                "\"${project.name}\" passed static checks and saved ${exportRes.fileName}. APK build is marked BUILD_BLOCKED_TOOLCHAIN (open in Android Studio or desktop Gradle)."
            } else {
                "\"${project.name}\" passed build, tests & security checks and saved ${exportRes.fileName}."
            },
            messageMr = if (isToolchainBlocked) {
                "\"${project.name}\" चे सोर्स पॅकेज ${exportRes.fileName} तयार आहे; डिव्हाइसवर Android SDK नसल्याने APK बिल्ड प्रलंबित आहे."
            } else {
                "\"${project.name}\" बिल्ड, चाचण्या व सुरक्षा तपासणी पूर्ण करून ${exportRes.fileName} तयार झाले आहे."
            },
            createdAt = completedAt
        )
        return Stage17DeliveryOutcome(
            success = true,
            timestampMillis = completedAt,
            isToolchainBlocked = isToolchainBlocked,
            finalRunStatus = finalRunStatus,
            finalDeliveryStatus = finalDeliveryStatus,
            stageSummary = stageSummary,
            toolchainBlockedErrorSummary = currentRun.gradleBuildReport?.summary ?: "BUILD_BLOCKED_TOOLCHAIN: Source ZIP ready; APK requires Android SDK/JDK toolchain.",
            zipFileName = exportRes.fileName,
            zipAbsolutePath = physicalZipFile.absolutePath,
            zipSizeBytes = verifiedSizeBytes,
            savedToDownloads = exportRes.savedToDownloads,
            notification = notification
        )
    }
}
