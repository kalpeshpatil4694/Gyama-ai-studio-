package com.gyama.app.data.repository

import com.gyama.app.core.ai.AiRequest
import com.gyama.app.core.ai.AiRoutingOutcome
import com.gyama.app.core.ai.AiTaskType
import com.gyama.app.core.domain.InputValidator
import com.gyama.app.core.domain.ProjectStatus
import com.gyama.app.core.domain.TaskStatus
import com.gyama.app.core.export.BackupExporter
import com.gyama.app.core.factory.AgentExecutionRecord
import com.gyama.app.core.factory.AgentExecutionStatus
import com.gyama.app.core.factory.AgentRoleRegistry
import com.gyama.app.core.factory.AndroidNativeBuildRunner
import com.gyama.app.core.factory.AndroidProjectScaffolder
import com.gyama.app.core.factory.ApkVerificationReport
import com.gyama.app.core.factory.BuildDiagnostic
import com.gyama.app.core.factory.FactoryAgentRole
import com.gyama.app.core.factory.FactoryBuildReport
import com.gyama.app.core.factory.FactoryCodeRepairEngine
import com.gyama.app.core.factory.FactoryDashboardSummary
import com.gyama.app.core.factory.FactoryDeliveryStageStatus
import com.gyama.app.core.factory.FactoryProjectRun
import com.gyama.app.core.factory.FactoryRunStatus
import com.gyama.app.core.factory.FactoryRunStore
import com.gyama.app.core.factory.FactoryStage
import com.gyama.app.core.factory.FactoryStageRecord
import com.gyama.app.core.factory.FactoryWorkspaceManager
import com.gyama.app.core.factory.FeatureRequirementExtractor
import com.gyama.app.core.factory.GradleBuildReport
import com.gyama.app.core.factory.LifecycleHealthCheckResult
import com.gyama.app.core.factory.LifecycleMaintenanceEngine
import com.gyama.app.core.factory.LocalAndroidNativeBuildRunner
import com.gyama.app.core.factory.PortableWebBuildAndTestEngine
import com.gyama.app.core.factory.RecoveryAttemptRecord
import com.gyama.app.core.factory.RuntimeSmokeVerifier
import com.gyama.app.core.factory.SelfAuditEngine
import com.gyama.app.core.factory.StageStatus
import com.gyama.app.core.factory.StaticContractRuntimeSmokeVerifier
import com.gyama.app.core.factory.TargetRuntimePlatform
import com.gyama.app.core.security.ApiKeyManager
import com.gyama.app.data.local.GyamaDatabase
import com.gyama.app.data.local.entity.DeliverableFileEntity
import com.gyama.app.data.local.entity.FounderApprovalEntity
import com.gyama.app.data.local.entity.FounderApprovalStatus
import com.gyama.app.data.local.entity.NotificationEntity
import com.gyama.app.data.local.entity.ProjectEntity
import com.gyama.app.data.local.entity.ProjectMemoryEntity
import com.gyama.app.data.local.entity.SelfAuditReportEntity
import com.gyama.app.data.local.entity.TaskEntity
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap

/**
 * Orchestrates GYAMA's Autonomous 17-Stage Software Development Company & Multi-Agent Pipeline.
 *
 * Guarantees:
 * - Zero Room v4 schema changes (persists atomic run state in FactoryRunStore alongside Room entities).
 * - Uses only configured free-tier / zero-cost AI models via AiProviderRepository.executeAgentPrompt
 *   unless explicitly authorized by user with spending caps.
 * - Real disk workspace generation, genuine on-device build/test/security verification,
 *   targeted bug-fixing with knowledge-base avoidance of failed approaches, and verified ZIP delivery.
 * - Supports pause/resume on quota exhaustion, process interruption recovery, and explicit cancellation.
 */
class ProductFactoryRepository(
    private val database: GyamaDatabase,
    private val aiProviderRepository: AiProviderRepository,
    private val exporter: BackupExporter,
    private val workspaceManager: FactoryWorkspaceManager,
    private val runStore: FactoryRunStore,
    private val buildAndTestEngine: PortableWebBuildAndTestEngine = PortableWebBuildAndTestEngine(workspaceManager),
    private val repairEngine: FactoryCodeRepairEngine = FactoryCodeRepairEngine(workspaceManager),
    private val androidBuildRunner: AndroidNativeBuildRunner = LocalAndroidNativeBuildRunner(),
    private val assetLoader: ((String) -> ByteArray?)? = null,
    private val runtimeSmokeVerifier: RuntimeSmokeVerifier = StaticContractRuntimeSmokeVerifier()
) {
    private val projectDao = database.projectDao()
    private val taskDao = database.taskDao()
    private val deliverableDao = database.deliverableDao()
    private val notificationDao = database.notificationDao()
    private val founderApprovalDao = database.founderApprovalDao()
    private val projectMemoryDao = database.projectMemoryDao()
    private val selfAuditReportDao = database.selfAuditReportDao()
    private val selfAuditEngine = SelfAuditEngine(selfAuditReportDao, database.operationalKnowledgeDao())
    private val lifecycleEngine = LifecycleMaintenanceEngine(projectMemoryDao, workspaceManager)

    private val cancelFlags = ConcurrentHashMap<Long, Boolean>()
    private val projectMutexes = ConcurrentHashMap<Long, Mutex>()

    fun observeAllRuns(): Flow<Map<Long, FactoryProjectRun>> = runStore.runsFlow

    fun observeRunForProject(projectId: Long): Flow<FactoryProjectRun?> =
        runStore.runsFlow.map { it[projectId] }

    fun observeDashboardSummary(): Flow<FactoryDashboardSummary> =
        runStore.runsFlow.map { FactoryRunStore.computeDashboardSummary(it.values) }

    fun getRunSnapshot(projectId: Long): FactoryProjectRun? = runStore.getRunSnapshot(projectId)

    suspend fun prepareRunForBackgroundQueue(
        projectId: Long,
        targetPlatform: TargetRuntimePlatform = TargetRuntimePlatform.PORTABLE_WEB_APP,
        resumeIfPausedOrInterrupted: Boolean = true
    ): FactoryProjectRun {
        val lock = projectMutexes.computeIfAbsent(projectId) { Mutex() }
        return lock.withLock {
            val project = projectDao.getProjectById(projectId)
                ?: throw IllegalArgumentException("Project $projectId not found.")
            val existing = runStore.getRunSnapshot(projectId)
            if (existing?.status == FactoryRunStatus.RUNNING) {
                return@withLock existing
            }
            val now = System.currentTimeMillis()
            val resumable = existing?.takeIf {
                resumeIfPausedOrInterrupted && (
                    it.status == FactoryRunStatus.PAUSED_QUOTA ||
                        it.status == FactoryRunStatus.INTERRUPTED ||
                        it.status == FactoryRunStatus.QUEUED
                    )
            }
            val queuedRun = if (resumable != null) {
                resumable.copy(
                    status = FactoryRunStatus.QUEUED,
                    updatedAtMillis = now,
                    lastErrorSummary = ""
                )
            } else {
                val workspaceDir = workspaceManager.workspaceDirForProject(project.id, project.name)
                val founderCommand = buildFounderCommand(project)
                FactoryProjectRun(
                    runId = UUID.randomUUID().toString().take(12),
                    projectId = project.id,
                    projectName = project.name,
                    founderCommand = founderCommand,
                    targetPlatform = targetPlatform,
                    status = FactoryRunStatus.QUEUED,
                    currentStageIndex = 0,
                    startedAtMillis = now,
                    updatedAtMillis = now,
                    workspaceDirPath = workspaceDir.absolutePath,
                    stages = FactoryProjectRun.defaultStages(),
                    agentExecutions = FactoryProjectRun.defaultAgents()
                )
            }
            runStore.saveRun(queuedRun)
            queuedRun
        }
    }

    private fun buildFounderCommand(project: ProjectEntity): String = buildString {
        append(project.name)
        if (project.description.isNotBlank()) append("\nDescription: ${project.description}")
        if (project.requirements.isNotBlank()) append("\nRequirements:\n${project.requirements}")
    }

    suspend fun cancelRun(projectId: Long) {
        cancelFlags[projectId] = true
        val existing = runStore.getRunSnapshot(projectId) ?: return
        if (existing.status == FactoryRunStatus.RUNNING ||
            existing.status == FactoryRunStatus.QUEUED ||
            existing.status == FactoryRunStatus.PAUSED_QUOTA ||
            existing.status == FactoryRunStatus.AWAITING_FOUNDER_APPROVAL ||
            existing.status == FactoryRunStatus.INTERRUPTED
        ) {
            val now = System.currentTimeMillis()
            val updated = existing.copy(
                status = FactoryRunStatus.CANCELLED,
                updatedAtMillis = now,
                lastErrorSummary = "Cancelled by founder."
            )
            runStore.saveRun(updated)
            projectDao.updateProjectStatusOnly(projectId, ProjectStatus.ON_HOLD, now)
        }
    }

    suspend fun deleteRunAndWorkspace(projectId: Long) {
        cancelFlags.remove(projectId)
        runStore.deleteRun(projectId)
        workspaceManager.deleteWorkspaceForProject(projectId)
    }

    suspend fun runSelfAudit(scope: String = "GLOBAL_COMPANY"): SelfAuditReportEntity =
        selfAuditEngine.generateAndPersistReport(runStore.runsFlow.value.values, scope)

    suspend fun checkProjectLifecycleHealth(projectId: Long): LifecycleHealthCheckResult =
        lifecycleEngine.runHealthCheck(projectId, runStore.getRunSnapshot(projectId))

    suspend fun submitFounderApprovalDecision(
        projectId: Long,
        decision: FounderApprovalStatus,
        note: String = ""
    ): FactoryProjectRun? {
        val lock = projectMutexes.computeIfAbsent(projectId) { Mutex() }
        return lock.withLock {
            val current = runStore.getRunSnapshot(projectId) ?: return@withLock null
            val now = System.currentTimeMillis()
            val cleanNote = ApiKeyManager.redactSecrets(note.trim())
            val pending = founderApprovalDao.getPendingApprovalForProject(projectId)
            if (pending != null) {
                founderApprovalDao.update(
                    pending.copy(
                        status = decision.name,
                        founderNote = cleanNote,
                        decidedAt = now
                    )
                )
            } else {
                founderApprovalDao.insert(
                    FounderApprovalEntity(
                        projectId = projectId,
                        runId = current.runId,
                        stageName = FactoryStage.PROJECT_BLUEPRINT.name,
                        gateTitle = "Founder Blueprint Approval",
                        summary = current.pendingApprovalSummary.ifBlank { "Blueprint & architecture sign-off" },
                        status = decision.name,
                        founderNote = cleanNote,
                        createdAt = now,
                        decidedAt = now
                    )
                )
            }

            val updatedRun = when (decision) {
                FounderApprovalStatus.APPROVED -> {
                    val fixedStages = current.stages.map { rec ->
                        if (rec.stage == FactoryStage.PROJECT_BLUEPRINT) {
                            rec.copy(
                                status = StageStatus.COMPLETED,
                                completedAtMillis = now,
                                outputSummary = "Approved by founder${if (cleanNote.isNotBlank()) ": $cleanNote" else "."}"
                            )
                        } else rec
                    }
                    current.copy(
                        status = FactoryRunStatus.INTERRUPTED,
                        currentStageIndex = FactoryStage.DEVELOPMENT_PLANNING.order - 1,
                        updatedAtMillis = now,
                        pendingApprovalSummary = "APPROVED",
                        lastErrorSummary = "",
                        stages = fixedStages
                    )
                }
                FounderApprovalStatus.REVISION_REQUESTED -> {
                    val resetStages = current.stages.map { rec ->
                        if (rec.stage.order >= FactoryStage.TECHNICAL_ARCHITECTURE.order && rec.stage.order <= FactoryStage.PROJECT_BLUEPRINT.order) {
                            rec.copy(status = StageStatus.PENDING, errorDetail = "Revision requested: $cleanNote")
                        } else rec
                    }
                    current.copy(
                        status = FactoryRunStatus.INTERRUPTED,
                        currentStageIndex = FactoryStage.TECHNICAL_ARCHITECTURE.order - 1,
                        updatedAtMillis = now,
                        pendingApprovalSummary = "REVISION_REQUESTED: $cleanNote",
                        lastErrorSummary = "Founder requested revision: $cleanNote",
                        stages = resetStages
                    )
                }
                FounderApprovalStatus.REJECTED -> {
                    projectDao.updateProjectStatusOnly(projectId, ProjectStatus.ON_HOLD, now)
                    current.copy(
                        status = FactoryRunStatus.CANCELLED,
                        updatedAtMillis = now,
                        pendingApprovalSummary = "REJECTED",
                        lastErrorSummary = "Rejected by founder${if (cleanNote.isNotBlank()) ": $cleanNote" else "."}"
                    )
                }
                FounderApprovalStatus.PENDING -> current
            }
            runStore.saveRun(updatedRun)
            updatedRun
        }
    }

    /**
     * Executes or resumes the complete 17-stage autonomous lifecycle for [projectId].
     */
    suspend fun startOrResumeRun(
        projectId: Long,
        targetPlatform: TargetRuntimePlatform = TargetRuntimePlatform.PORTABLE_WEB_APP,
        resumeIfPausedOrInterrupted: Boolean = true,
        requireFounderApproval: Boolean = false
    ): FactoryProjectRun {
        val lock = projectMutexes.computeIfAbsent(projectId) { Mutex() }
        return lock.withLock {
            startOrResumeRunLocked(projectId, targetPlatform, resumeIfPausedOrInterrupted, requireFounderApproval)
        }
    }

    private suspend fun startOrResumeRunLocked(
        projectId: Long,
        targetPlatform: TargetRuntimePlatform,
        resumeIfPausedOrInterrupted: Boolean,
        requireFounderApproval: Boolean
    ): FactoryProjectRun {
        cancelFlags[projectId] = false
        val project = projectDao.getProjectById(projectId)
            ?: throw IllegalArgumentException("Project $projectId not found.")

        val existing = runStore.getRunSnapshot(projectId)
        val existingApprovals = founderApprovalDao.getApprovalsForProject(projectId)
        val canResume = existing != null && resumeIfPausedOrInterrupted && (
            existing.status == FactoryRunStatus.PAUSED_QUOTA ||
                existing.status == FactoryRunStatus.INTERRUPTED ||
                existing.status == FactoryRunStatus.QUEUED ||
                (existing.status == FactoryRunStatus.AWAITING_FOUNDER_APPROVAL &&
                    existingApprovals.any { it.runId == existing.runId && it.status == FounderApprovalStatus.APPROVED.name })
            )
        val resumableRun = if (canResume) existing else null

        val now = System.currentTimeMillis()
        if (!canResume) {
            // Fresh factory execution (or platform switch re-run): wipe prior run artifacts so Android/Web/Python files never mix.
            workspaceManager.deleteWorkspaceForProject(project.id)
            val factoryPrefixes = listOf(
                "[FRONTEND]", "[DATABASE]", "[BACKEND]", "[FEATURE]",
                "[QA]", "[SECURITY]", "[DOCS]", "[EXECUTIVE]"
            )
            taskDao.getTasksForProjectSnapshot(project.id).forEach { existingTask ->
                val isFactoryTask = factoryPrefixes.any { existingTask.title.startsWith(it) } ||
                    existingTask.notes == "Assigned by GYAMA Planning Agent"
                if (isFactoryTask) {
                    taskDao.deleteTask(existingTask)
                }
            }
        }
        val workspaceDir = workspaceManager.workspaceDirForProject(project.id, project.name)
        var run = if (resumableRun != null) {
            resumableRun.copy(
                status = FactoryRunStatus.RUNNING,
                updatedAtMillis = now,
                resumeQuotaResetAtMillis = null,
                lastErrorSummary = ""
            )
        } else {
            val founderCommand = buildFounderCommand(project)
            FactoryProjectRun(
                runId = UUID.randomUUID().toString().take(12),
                projectId = project.id,
                projectName = project.name,
                founderCommand = founderCommand,
                targetPlatform = targetPlatform,
                status = FactoryRunStatus.RUNNING,
                currentStageIndex = 0,
                startedAtMillis = now,
                updatedAtMillis = now,
                workspaceDirPath = workspaceDir.absolutePath,
                stages = FactoryProjectRun.defaultStages(),
                agentExecutions = FactoryProjectRun.defaultAgents(),
                requireFounderApproval = requireFounderApproval
            )
        }

        runStore.saveRun(run)
        projectDao.updateProjectStatusOnly(project.id, ProjectStatus.IN_PROGRESS, now)

        val executionLogs = mutableListOf<String>()
        var requirementsSummary = if (canResume) {
            run.stages.firstOrNull { it.stage == FactoryStage.REQUIREMENT_UNDERSTANDING }?.outputSummary.orEmpty()
        } else ""
        var featureKeywords = extractFeatureKeywords(project)
        val projectContextStr = "${project.name} ${project.description} ${project.requirements}".trim()
        val isCrudDomain = FeatureRequirementExtractor.isCrudProject(
            projectName = project.name,
            description = project.description,
            requirements = project.requirements
        )
        var architectureSummary = if (canResume) {
            run.stages.firstOrNull { it.stage == FactoryStage.TECHNICAL_ARCHITECTURE }?.outputSummary.orEmpty()
        } else ""
        val resumeKnowledge = if (canResume) aiProviderRepository.getOperationalKnowledgeSnapshot() else emptyList()
        var knownGoodPatterns = if (canResume) {
            resumeKnowledge
                .filter { it.succeeded && (it.recoverySucceeded == null || it.recoverySucceeded) }
                .take(5)
                .map { "${it.errorCategory.ifBlank { "VERIFIED" }}: ${it.summary}" }
        } else listOf()
        var knownFailureAvoidance = if (canResume) {
            resumeKnowledge
                .filter { it.recoverySucceeded == false && !it.failureReason.isNullOrBlank() }
                .take(5)
                .map { "${it.errorCategory}: ${it.failureReason}" }
        } else listOf()
        var generatedFilesInMemory = mapOf<String, String>()
        var generatedBinaryFilesInMemory = mapOf<String, ByteArray>()
        var resolvedAndroidApplicationId = AndroidProjectScaffolder.computeApplicationId(project.name)
        val targetPlatform = run.targetPlatform
        val plannedFilePaths = targetPlatform.plannedFilePaths

        suspend fun updateRun(transform: (FactoryProjectRun) -> FactoryProjectRun) {
            val next = transform(run).copy(
                updatedAtMillis = System.currentTimeMillis(),
                totalDurationMs = (System.currentTimeMillis() - run.startedAtMillis).coerceAtLeast(1L)
            )
            run = next
            runStore.saveRun(next)
        }

        suspend fun markStage(
            stage: FactoryStage,
            status: StageStatus,
            agent: FactoryAgentRole = stage.defaultAgent,
            inputSummary: String = "",
            outputSummary: String = "",
            artifactPaths: List<String> = emptyList(),
            errorDetail: String = "",
            incrementRetry: Boolean = false
        ) {
            val ts = System.currentTimeMillis()
            updateRun { current ->
                val nextStages = current.stages.map { rec ->
                    if (rec.stage == stage) {
                        rec.copy(
                            status = status,
                            assignedAgent = agent,
                            startedAtMillis = rec.startedAtMillis ?: ts,
                            completedAtMillis = if (status == StageStatus.COMPLETED || status == StageStatus.SKIPPED || status == StageStatus.FAILED) ts else null,
                            retryCount = if (incrementRetry) rec.retryCount + 1 else rec.retryCount,
                            inputSummary = inputSummary.ifBlank { rec.inputSummary },
                            outputSummary = outputSummary.ifBlank { rec.outputSummary },
                            artifactPaths = if (artifactPaths.isNotEmpty()) artifactPaths else rec.artifactPaths,
                            errorDetail = errorDetail
                        )
                    } else rec
                }
                val agentStatus = when (status) {
                    StageStatus.RUNNING -> AgentExecutionStatus.RUNNING
                    StageStatus.AWAITING_APPROVAL -> AgentExecutionStatus.WAITING_DEPENDENCY
                    StageStatus.COMPLETED, StageStatus.SKIPPED -> AgentExecutionStatus.COMPLETED
                    StageStatus.FAILED -> AgentExecutionStatus.FAILED
                    StageStatus.PAUSED_QUOTA -> AgentExecutionStatus.PAUSED_QUOTA
                    StageStatus.PENDING -> AgentExecutionStatus.IDLE
                }
                val nextAgents = current.agentExecutions.map { ag ->
                    if (ag.role == agent) {
                        val nextCompleted = if (status == StageStatus.COMPLETED) ag.completedTasks + 1 else ag.completedTasks
                        val nextAssigned = when (status) {
                            StageStatus.RUNNING -> maxOf(ag.assignedTasks, ag.completedTasks + 1)
                            StageStatus.COMPLETED -> maxOf(ag.assignedTasks, nextCompleted)
                            else -> ag.assignedTasks
                        }
                        ag.copy(
                            status = agentStatus,
                            assignedTasks = nextAssigned,
                            completedTasks = nextCompleted,
                            retryCount = if (incrementRetry) ag.retryCount + 1 else ag.retryCount,
                            lastSummary = outputSummary.ifBlank { errorDetail.ifBlank { ag.lastSummary } },
                            updatedAtMillis = ts
                        )
                    } else ag
                }
                current.copy(
                    currentStageIndex = stage.order - 1,
                    stages = nextStages,
                    agentExecutions = nextAgents
                )
            }
        }

        suspend fun recordAgentAiMetrics(
            role: FactoryAgentRole,
            outcome: AiRoutingOutcome.Success
        ) {
            val tok = (outcome.response.totalTokens ?: 0).toLong()
            val label = "${outcome.response.providerName} · ${outcome.response.modelId}"
            val ts = System.currentTimeMillis()
            updateRun { current ->
                current.copy(
                    usedAiProviderName = outcome.response.providerName,
                    usedAiModelId = outcome.response.modelId,
                    totalTokensUsed = current.totalTokensUsed + tok,
                    estimatedCostUsd = current.estimatedCostUsd + outcome.estimatedCostUsd,
                    agentExecutions = current.agentExecutions.map { ag ->
                        if (ag.role == role) {
                            ag.copy(
                                tokensUsed = ag.tokensUsed + tok,
                                lastProviderModel = label,
                                updatedAtMillis = ts
                            )
                        } else ag
                    }
                )
            }
        }

        suspend fun handleAiFailure(
            stage: FactoryStage,
            agent: FactoryAgentRole,
            failure: AiRoutingOutcome.Failure
        ): FactoryProjectRun {
            val safeReason = ApiKeyManager.redactSecrets(failure.detailMessage)
            val isQuotaOrRateLimit = failure.earliestResetAtMillis != null ||
                failure.failedAttempts.any {
                    it.httpCode == 429 ||
                        it.status.name.contains("RATE_LIMITED") ||
                        it.status.name.contains("QUOTA_EXHAUSTED")
                }

            val ts = System.currentTimeMillis()
            if (isQuotaOrRateLimit) {
                markStage(
                    stage = stage,
                    status = StageStatus.PAUSED_QUOTA,
                    agent = agent,
                    errorDetail = "Quota/rate limit reached; paused cleanly for reset. $safeReason"
                )
                updateRun {
                    it.copy(
                        status = FactoryRunStatus.PAUSED_QUOTA,
                        resumeQuotaResetAtMillis = failure.earliestResetAtMillis ?: (ts + 60_000L),
                        lastErrorSummary = safeReason
                    )
                }
                projectDao.updateProjectStatusOnly(project.id, ProjectStatus.ON_HOLD, ts)
                notificationDao.insert(
                    NotificationEntity(
                        titleEn = "Factory Run Paused on Quota",
                        titleMr = "कोटा मर्यादेमुळे प्रोजेक्ट रन तात्पुरता थांबला",
                        messageEn = "\"${project.name}\" paused at ${stage.titleEn}. Zero paid fallback triggered. Resume available after quota reset.",
                        messageMr = "\"${project.name}\" ${stage.titleMr} टप्प्यावर सुरक्षितपणे थांबला आहे. सशुल्क वापर टाळला.",
                        createdAt = ts
                    )
                )
            } else {
                markStage(
                    stage = stage,
                    status = StageStatus.FAILED,
                    agent = agent,
                    errorDetail = safeReason
                )
                updateRun {
                    it.copy(
                        status = FactoryRunStatus.FAILED,
                        completedAtMillis = ts,
                        lastErrorSummary = safeReason
                    )
                }
                projectDao.updateProjectStatusOnly(project.id, ProjectStatus.ON_HOLD, ts)
                aiProviderRepository.recordFactoryKnowledge(
                    taskType = AiTaskType.PROJECT_PLANNING,
                    succeeded = false,
                    summary = "${stage.name} failed for ${project.name}",
                    failureReason = safeReason,
                    errorCategory = failure.errorKey,
                    recoveryAction = "Escalated to Executive AI; no unverified pass allowed",
                    recoverySucceeded = false
                )
                notificationDao.insert(
                    NotificationEntity(
                        titleEn = "Factory Run Failed",
                        titleMr = "प्रोजेक्ट रन अयशस्वी",
                        messageEn = "\"${project.name}\" failed at ${stage.titleEn}: $safeReason",
                        messageMr = "\"${project.name}\" ${stage.titleMr} टप्प्यावर अयशस्वी: $safeReason",
                        createdAt = ts
                    )
                )
            }
            return run
        }

        try {
            val startIdx = if (canResume) run.currentStageIndex.coerceIn(0, FactoryStage.entries.lastIndex) else 0
            var stageIdx = startIdx

            while (stageIdx < FactoryStage.entries.size) {
                if (cancelFlags[projectId] == true) {
                    cancelRun(projectId)
                    return run
                }
                val stage = FactoryStage.entries[stageIdx]

                when (stage) {
                    FactoryStage.FOUNDER_COMMAND -> {
                        markStage(stage, StageStatus.RUNNING, FactoryAgentRole.EXECUTIVE_AI, inputSummary = run.founderCommand.take(240))
                        val projectValidation = InputValidator.validateProject(project.name, project.description, project.requirements)
                        val detailText = project.requirements.trim().ifBlank { project.description.trim() }
                        val meaningfulWords = Regex("""[A-Za-z0-9\p{L}]{2,}""").findAll(detailText).count()
                        if (run.founderCommand.isBlank() || !projectValidation.isValid || detailText.isBlank() || meaningfulWords < 2) {
                            val ts = System.currentTimeMillis()
                            val err = "Missing or invalid project requirements. Provide clear functional requirements before running the factory."
                            markStage(stage, StageStatus.FAILED, FactoryAgentRole.EXECUTIVE_AI, errorDetail = err)
                            updateRun {
                                it.copy(
                                    status = FactoryRunStatus.FAILED,
                                    completedAtMillis = ts,
                                    lastErrorSummary = err
                                )
                            }
                            projectDao.updateProjectStatusOnly(project.id, ProjectStatus.ON_HOLD, ts)
                            return run
                        }
                        executionLogs += "FOUNDER_COMMAND validated (${run.targetPlatform.name}, ₹0 default cap)."
                        markStage(stage, StageStatus.COMPLETED, FactoryAgentRole.EXECUTIVE_AI, outputSummary = "Founder command accepted & budget locked to zero-cost policy.")
                        stageIdx++
                    }

                    FactoryStage.REQUIREMENT_UNDERSTANDING -> {
                        markStage(stage, StageStatus.RUNNING, FactoryAgentRole.PRODUCT_AGENT, inputSummary = run.founderCommand.take(200))
                        val reqPrompt = """
                            You are GYAMA Product Agent.
                            Analyze this founder request and extract clear user goals, features, UI components, data fields, validation rules, and error handling needs:
                            Project: ${project.name}
                            Description: ${project.description}
                            Requirements: ${project.requirements}
                            Return a concise structured specification.
                        """.trimIndent()
                        when (val outcome = aiProviderRepository.executeAgentPrompt(AiRequest(reqPrompt, taskType = AiTaskType.REQUIREMENTS_DRAFTING, allowBillableExecution = false))) {
                            is AiRoutingOutcome.Success -> {
                                recordAgentAiMetrics(FactoryAgentRole.PRODUCT_AGENT, outcome)
                                requirementsSummary = ApiKeyManager.redactSecrets(outcome.response.text)
                                executionLogs += "REQUIREMENT_UNDERSTANDING via ${outcome.response.providerName}/${outcome.response.modelId}."
                                markStage(stage, StageStatus.COMPLETED, FactoryAgentRole.PRODUCT_AGENT, outputSummary = requirementsSummary.take(280))
                                stageIdx++
                            }
                            is AiRoutingOutcome.Failure -> return handleAiFailure(stage, FactoryAgentRole.PRODUCT_AGENT, outcome)
                        }
                    }

                    FactoryStage.RESEARCH_AND_INFO_GATHERING -> {
                        markStage(stage, StageStatus.RUNNING, FactoryAgentRole.RESEARCH_AGENT, inputSummary = "Querying local OperationalKnowledge & zero-cost target resources")
                        val knowledge = aiProviderRepository.getOperationalKnowledgeSnapshot()
                        knownGoodPatterns = knowledge
                            .filter { it.succeeded && (it.recoverySucceeded == null || it.recoverySucceeded) }
                            .take(5)
                            .map { "${it.errorCategory.ifBlank { "VERIFIED" }}: ${it.summary}" }
                        knownFailureAvoidance = knowledge
                            .filter { it.recoverySucceeded == false && !it.failureReason.isNullOrBlank() }
                            .take(5)
                            .map { "${it.errorCategory}: ${it.failureReason}" }
                        val stackLabel = when (targetPlatform) {
                            TargetRuntimePlatform.ANDROID_NATIVE_KOTLIN -> "Kotlin/Jetpack Compose Android project (zero web files)"
                            TargetRuntimePlatform.PYTHON_CLI_DESKTOP -> "pure Python CLI/desktop utility (zero web files)"
                            TargetRuntimePlatform.ANDROID_BLUEPRINT_WITH_WEB_COMPANION -> "HTML5/JS web + Android companion blueprint"
                            TargetRuntimePlatform.PORTABLE_WEB_APP -> "zero-cost HTML5/JS local runtime"
                        }
                        val note = "Retrieved ${knownGoodPatterns.size} verified patterns & ${knownFailureAvoidance.size} failure-avoidance rules; $stackLabel selected."
                        executionLogs += note
                        markStage(stage, StageStatus.COMPLETED, FactoryAgentRole.RESEARCH_AGENT, outputSummary = note)
                        stageIdx++
                    }

                    FactoryStage.TECHNICAL_ARCHITECTURE -> {
                        markStage(stage, StageStatus.RUNNING, FactoryAgentRole.EXECUTIVE_AI, inputSummary = requirementsSummary.take(200))
                        val domainBehaviorLabel = if (isCrudDomain) "state + validation + CRUD" else "domain state + validation + accurate calculations/conversions"
                        val fileSpec = when (targetPlatform) {
                            TargetRuntimePlatform.ANDROID_NATIVE_KOTLIN -> {
                                val pkgDir = resolvedAndroidApplicationId.replace('.', '/')
                                "Files (NO HTML/CSS/JS web files): app/src/main/java/$pkgDir/MainActivity.kt (Compose UI), app/build.gradle.kts, app/src/main/java/$pkgDir/AppStorage.kt (local persistence + try/catch), app/src/main/java/$pkgDir/AppLogic.kt ($domainBehaviorLabel), app/src/main/AndroidManifest.xml, app/src/test/java/$pkgDir/AppLogicTest.kt."
                            }
                            TargetRuntimePlatform.PYTHON_CLI_DESKTOP ->
                                "Files (NO HTML/CSS/JS web files): main.py (interactive CLI/UI entry), requirements.txt, storage.py (JSON persistence + try/except), app_logic.py ($domainBehaviorLabel), tests/test_app.py (unittest)."
                            else ->
                                "Files: index.html (UI), styles.css (dark/responsive styling), storage.js (localStorage + JSON try/catch recovery), app.js ($domainBehaviorLabel + XSS escaping), tests/tests.json, tests/run_tests.html.\nExplicitly list DOM element IDs so HTML and JS stay 100% consistent."
                        }
                        val revisionHint = run.pendingApprovalSummary
                            .takeIf { it.startsWith("REVISION_REQUESTED:") }
                            ?.let { "\nFounder requested revision notes: $it" }
                            .orEmpty()
                        val archPrompt = """
                            You are GYAMA Technical Architect & UI/UX Designer.
                            Design a clean zero-cost modular architecture for "${project.name}" (${targetPlatform.name}):
                            $fileSpec
                            Requirements context:
                            ${requirementsSummary.take(1000)}$revisionHint
                            ${if (knownFailureAvoidance.isNotEmpty()) "Avoid past pitfalls: ${knownFailureAvoidance.joinToString("; ")}" else ""}
                        """.trimIndent()
                        when (val outcome = aiProviderRepository.executeAgentPrompt(AiRequest(archPrompt, taskType = AiTaskType.PROJECT_PLANNING, allowBillableExecution = false))) {
                            is AiRoutingOutcome.Success -> {
                                recordAgentAiMetrics(FactoryAgentRole.EXECUTIVE_AI, outcome)
                                architectureSummary = ApiKeyManager.redactSecrets(outcome.response.text)
                                val archTs = System.currentTimeMillis()
                                updateRun { cur ->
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
                                markStage(stage, StageStatus.COMPLETED, FactoryAgentRole.EXECUTIVE_AI, outputSummary = architectureSummary.take(280))
                                stageIdx++
                            }
                            is AiRoutingOutcome.Failure -> return handleAiFailure(stage, FactoryAgentRole.EXECUTIVE_AI, outcome)
                        }
                    }

                    FactoryStage.PROJECT_BLUEPRINT -> {
                        markStage(stage, StageStatus.RUNNING, FactoryAgentRole.PRODUCT_AGENT, inputSummary = "Building exact file tree & verification blueprint")
                        val blueprintJson = JSONObject().apply {
                            put("projectId", project.id)
                            put("projectName", project.name)
                            put("targetPlatform", run.targetPlatform.name)
                            put("plannedFiles", JSONArray(plannedFilePaths))
                            put("featureKeywords", JSONArray(featureKeywords))
                            put("verifiedPatternsApplied", knownGoodPatterns.size)
                        }.toString(2)
                        workspaceManager.writeWorkspaceFile(workspaceDir, "docs/BLUEPRINT.json", blueprintJson).getOrThrow()

                        val isApprovedAlready = founderApprovalDao.getApprovalsForProject(project.id)
                            .any { it.runId == run.runId && it.status == FounderApprovalStatus.APPROVED.name }
                        if (run.requireFounderApproval && !isApprovedAlready) {
                            val gateTs = System.currentTimeMillis()
                            val gateSummary = "Blueprint locked (${plannedFilePaths.size} files for ${run.targetPlatform.name}). Approve to start multi-agent build."
                            founderApprovalDao.insert(
                                FounderApprovalEntity(
                                    projectId = project.id,
                                    runId = run.runId,
                                    stageName = stage.name,
                                    gateTitle = "Blueprint & Architecture Sign-Off",
                                    summary = gateSummary,
                                    status = FounderApprovalStatus.PENDING.name,
                                    createdAt = gateTs
                                )
                            )
                            markStage(
                                stage,
                                StageStatus.AWAITING_APPROVAL,
                                FactoryAgentRole.PRODUCT_AGENT,
                                outputSummary = gateSummary,
                                artifactPaths = listOf("docs/BLUEPRINT.json")
                            )
                            updateRun {
                                it.copy(
                                    status = FactoryRunStatus.AWAITING_FOUNDER_APPROVAL,
                                    pendingApprovalSummary = gateSummary,
                                    updatedAtMillis = gateTs
                                )
                            }
                            projectDao.updateProjectStatusOnly(project.id, ProjectStatus.ON_HOLD, gateTs)
                            notificationDao.insert(
                                NotificationEntity(
                                    titleEn = "Founder Approval Required",
                                    titleMr = "संस्थापक मान्यता आवश्यक",
                                    messageEn = "\"${project.name}\" reached Stage 5 Blueprint Sign-Off. Approve to continue code generation.",
                                    messageMr = "\"${project.name}\" साठी ब्ल्यूप्रिंट मान्यता प्रलंबित आहे.",
                                    createdAt = gateTs
                                )
                            )
                            return run
                        }

                        markStage(
                            stage,
                            StageStatus.COMPLETED,
                            FactoryAgentRole.PRODUCT_AGENT,
                            outputSummary = "Blueprint locked (${plannedFilePaths.size} source/test files).",
                            artifactPaths = listOf("docs/BLUEPRINT.json")
                        )
                        stageIdx++
                    }

                    FactoryStage.DEVELOPMENT_PLANNING -> {
                        markStage(stage, StageStatus.RUNNING, FactoryAgentRole.PLANNING_AGENT, inputSummary = "Building dynamic Room development tasks from requirements")
                        val existingTitles = taskDao.getTasksForProjectSnapshot(project.id).map { it.title }.toSet()
                        val plannedTasks = buildDynamicDevelopmentTasks(
                            project = project,
                            targetPlatform = targetPlatform,
                            requirementsSummary = requirementsSummary,
                            featureKeywords = featureKeywords,
                            isCrudDomain = isCrudDomain
                        )
                        val createdNow = mutableListOf<String>()
                        val ts = System.currentTimeMillis()
                        for (title in plannedTasks) {
                            if (title !in existingTitles) {
                                taskDao.insertTask(
                                    TaskEntity(
                                        projectId = project.id,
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
                        markStage(
                            stage,
                            StageStatus.COMPLETED,
                            FactoryAgentRole.PLANNING_AGENT,
                            outputSummary = "Planned ${plannedTasks.size} dynamic Room tasks (${createdNow.size} newly added)."
                        )
                        stageIdx++
                    }

                    FactoryStage.MULTI_AGENT_TASK_ASSIGNMENT -> {
                        markStage(stage, StageStatus.RUNNING, FactoryAgentRole.EXECUTIVE_AI, inputSummary = "Verifying 9-agent dependency contracts")
                        val contractsCount = AgentRoleRegistry.contracts.size
                        val ts = System.currentTimeMillis()
                        updateRun { current ->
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
                        markStage(
                            stage,
                            StageStatus.COMPLETED,
                            FactoryAgentRole.EXECUTIVE_AI,
                            outputSummary = "Assigned & isolated tasks across $contractsCount specialist agents."
                        )
                        stageIdx++
                    }

                    FactoryStage.SOURCE_CODE_GENERATION -> {
                        markStage(stage, StageStatus.RUNNING, FactoryAgentRole.BACKEND_AGENT, inputSummary = "Dispatching modular generation across Specialist Agent Teams")
                        val accumulatedFiles = linkedMapOf<String, String>()
                        for (path in plannedFilePaths) {
                            val existingOnDisk = workspaceManager.readWorkspaceFile(workspaceDir, path).getOrNull()
                            if (!existingOnDisk.isNullOrBlank()) {
                                accumulatedFiles[path] = existingOnDisk
                            }
                        }

                        suspend fun persistAndCheckpoint(files: Map<String, String>) {
                            for ((relPath, content) in files) {
                                if (content.isNotBlank()) {
                                    workspaceManager.writeWorkspaceFile(workspaceDir, relPath, content).onSuccess {
                                        accumulatedFiles[relPath] = content
                                    }
                                }
                            }
                            val inv = workspaceManager.listWorkspaceFiles(workspaceDir)
                            updateRun { it.copy(artifacts = inv) }
                        }

                        val reqContext = project.requirements.ifBlank { requirementsSummary }.take(1200)
                        val featureHint = if (featureKeywords.isNotEmpty()) {
                            "Include domain capabilities/terms: ${featureKeywords.joinToString(", ")}."
                        } else ""
                        var lastProviderLabel = ""

                        suspend fun runStructuredTeamCall(
                            role: FactoryAgentRole,
                            prompt: String,
                            expectedFiles: List<String>,
                            maxTokens: Int
                        ): Result<Pair<String, Map<String, String>>> {
                            val firstOutcome = aiProviderRepository.executeAgentPrompt(
                                AiRequest(prompt, taskType = AiTaskType.PROJECT_PLANNING, allowBillableExecution = false, maxTokens = maxTokens)
                            )
                            when (firstOutcome) {
                                is AiRoutingOutcome.Failure -> {
                                    handleAiFailure(stage, role, firstOutcome)
                                    return Result.failure(IllegalStateException("ABORT_AI_FAILURE"))
                                }
                                is AiRoutingOutcome.Success -> {
                                    recordAgentAiMetrics(role, firstOutcome)
                                    var label = "${firstOutcome.response.providerName}/${firstOutcome.response.modelId}"
                                    var files = FactoryCodeRepairEngine.extractMarkedFiles(
                                        text = firstOutcome.response.text,
                                        expectedFiles = expectedFiles
                                    )
                                    if (files.isNotEmpty()) {
                                        return Result.success(label to files)
                                    }

                                    val teamName = when (role) {
                                        FactoryAgentRole.FRONTEND_AGENT -> "Frontend Specialist Team"
                                        FactoryAgentRole.DATABASE_AGENT -> "Database & Persistence Specialist Team"
                                        FactoryAgentRole.BACKEND_AGENT -> "Backend & Domain Logic Specialist Team"
                                        FactoryAgentRole.QA_AGENT -> "QA & Test Engineering Team"
                                        else -> role.titleEn
                                    }
                                    // Retry once with strict format-correction and prefer switching away from non-compliant model
                                    val strictFormatPrompt = """
                                        You are GYAMA's $teamName (Strict Format Retry).
                                        Your previous output did not follow the exact file markers.
                                        Re-output ONLY complete source files for "${project.name}" ($reqContext) with ZERO conversational prose before or after.
                                        Use exact markers for EVERY requested file:
                                        ${expectedFiles.joinToString("\n") { "===FILE: $it===\n<complete source for $it>\n===END_FILE===" }}
                                    """.trimIndent()

                                    var retryOutcome = aiProviderRepository.executeAgentPrompt(
                                        AiRequest(
                                            prompt = strictFormatPrompt,
                                            taskType = AiTaskType.PROJECT_PLANNING,
                                            allowBillableExecution = false,
                                            maxTokens = maxTokens,
                                            excludedModelIds = setOf(firstOutcome.response.modelId)
                                        )
                                    )
                                    if (retryOutcome is AiRoutingOutcome.Failure && retryOutcome.errorKey == "ai_no_ready_provider") {
                                        retryOutcome = aiProviderRepository.executeAgentPrompt(
                                            AiRequest(
                                                prompt = strictFormatPrompt,
                                                taskType = AiTaskType.PROJECT_PLANNING,
                                                allowBillableExecution = false,
                                                maxTokens = maxTokens
                                            )
                                        )
                                    }
                                    when (retryOutcome) {
                                        is AiRoutingOutcome.Failure -> {
                                            handleAiFailure(stage, role, retryOutcome)
                                            return Result.failure(IllegalStateException("ABORT_AI_FAILURE"))
                                        }
                                        is AiRoutingOutcome.Success -> {
                                            recordAgentAiMetrics(role, retryOutcome)
                                            label = "${retryOutcome.response.providerName}/${retryOutcome.response.modelId}"
                                            files = FactoryCodeRepairEngine.extractMarkedFiles(
                                                text = retryOutcome.response.text,
                                                expectedFiles = expectedFiles
                                            )
                                            return Result.success(label to files)
                                        }
                                    }
                                }
                            }
                        }

                        if (!targetPlatform.isWebBased) {
                            when (targetPlatform) {
                                TargetRuntimePlatform.ANDROID_NATIVE_KOTLIN -> {
                                    val ktPkg = resolvedAndroidApplicationId
                                    val ktPkgDir = ktPkg.replace('.', '/')
                                    val mainKtRel = "app/src/main/java/$ktPkgDir/MainActivity.kt"
                                    val storageKtRel = "app/src/main/java/$ktPkgDir/AppStorage.kt"
                                    val logicKtRel = "app/src/main/java/$ktPkgDir/AppLogic.kt"
                                    val testKtRel = "app/src/test/java/$ktPkgDir/AppLogicTest.kt"

                                    // Team 1: Frontend Kotlin Compose Activity + Gradle
                                    val hasMainKt = accumulatedFiles.keys.any { it.endsWith("MainActivity.kt", ignoreCase = true) || it.endsWith("Activity.kt", ignoreCase = true) }
                                    if (!hasMainKt) {
                                        val ktFePrompt = """
                                            You are GYAMA's Frontend Specialist Team (Android Jetpack Compose UI).
                                            Generate a pure Android Kotlin app (DO NOT generate HTML, CSS, or JavaScript) for:
                                            Project: ${project.name}
                                            Description: ${project.description}
                                            Requirements: $reqContext
                                            $featureHint
                                            Architecture hints: ${architectureSummary.take(900)}

                                            Output ONLY using EXACT markers:
                                            ===FILE: $mainKtRel===
                                            <complete ComponentActivity + Jetpack Compose UI using package $ktPkg>
                                            ===END_FILE===
                                            ===FILE: app/build.gradle.kts===
                                            <valid Android Gradle script for $ktPkg>
                                            ===END_FILE===
                                        """.trimIndent()
                                        val feRes = runStructuredTeamCall(
                                            FactoryAgentRole.FRONTEND_AGENT,
                                            ktFePrompt,
                                            listOf(mainKtRel, "app/build.gradle.kts"),
                                            2600
                                        ).getOrElse { return run }
                                        lastProviderLabel = feRes.first
                                        val feFiles = feRes.second
                                        if (feFiles.isEmpty()) {
                                            val err = "Frontend Team did not return structured Kotlin Compose MainActivity.kt artifacts."
                                            markStage(stage, StageStatus.FAILED, FactoryAgentRole.FRONTEND_AGENT, errorDetail = err)
                                            updateRun { it.copy(status = FactoryRunStatus.FAILED, lastErrorSummary = err) }
                                            projectDao.updateProjectStatusOnly(project.id, ProjectStatus.ON_HOLD, System.currentTimeMillis())
                                            return run
                                        }
                                        persistAndCheckpoint(feFiles)
                                    }
                                    // Team 2: Storage Kotlin
                                    val hasStorageKt = accumulatedFiles.keys.any {
                                        it.endsWith(".kt", ignoreCase = true) && it.substringAfterLast('/').contains("storage", ignoreCase = true)
                                    }
                                    if (!hasStorageKt) {
                                        val ktDbPrompt = """
                                            You are GYAMA's Database & Persistence Specialist Team.
                                            Generate ONLY `$storageKtRel` for "${project.name}" ($reqContext).
                                            Rules: package $ktPkg; use SharedPreferences/File/org.json inside try { ... } catch (e: Exception) { ... }. Zero web files.
                                            ===FILE: $storageKtRel===
                                            <complete AppStorage.kt>
                                            ===END_FILE===
                                        """.trimIndent()
                                        val dbRes = runStructuredTeamCall(
                                            FactoryAgentRole.DATABASE_AGENT,
                                            ktDbPrompt,
                                            listOf(storageKtRel),
                                            1400
                                        ).getOrElse { return run }
                                        lastProviderLabel = dbRes.first
                                        val dbFiles = dbRes.second
                                        if (dbFiles.keys.none { it.endsWith(".kt", ignoreCase = true) }) {
                                            val err = "Database Team did not return valid AppStorage.kt module."
                                            markStage(stage, StageStatus.FAILED, FactoryAgentRole.DATABASE_AGENT, errorDetail = err)
                                            updateRun { it.copy(status = FactoryRunStatus.FAILED, lastErrorSummary = err) }
                                            projectDao.updateProjectStatusOnly(project.id, ProjectStatus.ON_HOLD, System.currentTimeMillis())
                                            return run
                                        }
                                        persistAndCheckpoint(dbFiles)
                                    }
                                    // Team 3: Backend Logic + Manifest
                                    val hasLogicKt = accumulatedFiles.keys.any {
                                        it.endsWith(".kt", ignoreCase = true) &&
                                            !it.contains("/test/", ignoreCase = true) &&
                                            it.substringAfterLast('/').contains("logic", ignoreCase = true)
                                    }
                                    val hasManifest = accumulatedFiles.keys.any { it.endsWith("AndroidManifest.xml", ignoreCase = true) }
                                    if (!hasLogicKt || !hasManifest) {
                                        val domainGuidance = if (isCrudDomain) {
                                            "Implement add/create, edit/update, toggle/complete, delete/remove Kotlin functions and .isBlank()/.trim() input validation."
                                        } else {
                                            "Implement accurate Kotlin domain functions, .trim()/toDoubleOrNull() input validation, and clear error states."
                                        }
                                        val ktBePrompt = """
                                            You are GYAMA's Backend & Domain Logic Specialist Team.
                                            Generate pure Kotlin `AppLogic.kt` and `AndroidManifest.xml` (NO HTML/JS/CSS) for "${project.name}" ($reqContext).
                                            $featureHint
                                            $domainGuidance
                                            Output ONLY using EXACT markers:
                                            ===FILE: $logicKtRel===
                                            <complete package $ktPkg AppLogic.kt>
                                            ===END_FILE===
                                            ===FILE: app/src/main/AndroidManifest.xml===
                                            <valid AndroidManifest.xml declaring MainActivity>
                                            ===END_FILE===
                                        """.trimIndent()
                                        val beRes = runStructuredTeamCall(
                                            FactoryAgentRole.BACKEND_AGENT,
                                            ktBePrompt,
                                            listOf(logicKtRel, "app/src/main/AndroidManifest.xml"),
                                            2600
                                        ).getOrElse { return run }
                                        lastProviderLabel = beRes.first
                                        val beFiles = beRes.second
                                        if (beFiles.keys.none { it.endsWith(".kt", ignoreCase = true) }) {
                                            val err = "Backend Team did not return valid AppLogic.kt module."
                                            markStage(stage, StageStatus.FAILED, FactoryAgentRole.BACKEND_AGENT, errorDetail = err)
                                            updateRun { it.copy(status = FactoryRunStatus.FAILED, lastErrorSummary = err) }
                                            projectDao.updateProjectStatusOnly(project.id, ProjectStatus.ON_HOLD, System.currentTimeMillis())
                                            return run
                                        }
                                        persistAndCheckpoint(beFiles)
                                    }
                                    // Team 4: QA Unit Tests
                                    val hasTestKt = accumulatedFiles.keys.any {
                                        it.endsWith(".kt", ignoreCase = true) &&
                                            (it.contains("/test/", ignoreCase = true) || it.substringAfterLast('/').endsWith("Test.kt", ignoreCase = true))
                                    }
                                    if (!hasTestKt) {
                                        val ktApiContract = AndroidProjectScaffolder.extractKotlinPublicApiSummary(accumulatedFiles)
                                        val ktQaPrompt = """
                                            You are GYAMA's QA & Test Engineering Team.
                                            Generate JUnit 4 unit tests in `$testKtRel` (package $ktPkg) for "${project.name}" ($reqContext).
                                            ${if (ktApiContract.isNotBlank()) "MUST call ONLY real public types/functions actually declared in production Kotlin files below:\n$ktApiContract\n" else ""}
                                            ===FILE: $testKtRel===
                                            <complete @Test JUnit class calling real production functions above>
                                            ===END_FILE===
                                        """.trimIndent()
                                        val qaRes = runStructuredTeamCall(
                                            FactoryAgentRole.QA_AGENT,
                                            ktQaPrompt,
                                            listOf(testKtRel),
                                            1600
                                        ).getOrElse { return run }
                                        lastProviderLabel = qaRes.first
                                        if (qaRes.second.isNotEmpty()) persistAndCheckpoint(qaRes.second)
                                    }
                                    // Scaffold complete root Gradle project, wrapper, resources, themes & normalized package
                                    val scaffold = AndroidProjectScaffolder.ensureCompleteAndroidProject(
                                        project = project,
                                        runId = run.runId,
                                        existingTextFiles = accumulatedFiles,
                                        assetLoader = assetLoader
                                    )
                                    accumulatedFiles.clear()
                                    accumulatedFiles.putAll(scaffold.textFiles)
                                    generatedBinaryFilesInMemory = scaffold.binaryFiles
                                    resolvedAndroidApplicationId = scaffold.applicationId
                                    persistAndCheckpoint(accumulatedFiles)
                                    for ((binPath, binBytes) in generatedBinaryFilesInMemory) {
                                        workspaceManager.writeWorkspaceBytes(workspaceDir, binPath, binBytes)
                                    }
                                    updateRun {
                                        it.copy(
                                            deliveryStatus = FactoryDeliveryStageStatus.SOURCE_GENERATED,
                                            artifacts = workspaceManager.listWorkspaceFiles(workspaceDir)
                                        )
                                    }
                                }
                                TargetRuntimePlatform.PYTHON_CLI_DESKTOP -> {
                                    // Team 1: Python UI/CLI Entrypoint
                                    if ("main.py" !in accumulatedFiles || "requirements.txt" !in accumulatedFiles) {
                                        val pyFePrompt = """
                                            You are GYAMA's Frontend Specialist Team (Python CLI / Desktop UI).
                                            Generate a pure Python application (DO NOT generate HTML, CSS, or JavaScript) for:
                                            Project: ${project.name}
                                            Description: ${project.description}
                                            Requirements: $reqContext
                                            $featureHint
                                            Output ONLY using EXACT markers:
                                            ===FILE: main.py===
                                            <complete main.py importing storage & app_logic with def main() and if __name__ == '__main__':>
                                            ===END_FILE===
                                            ===FILE: requirements.txt===
                                            # Pure Python standard library (zero required paid deps)
                                            ===END_FILE===
                                        """.trimIndent()
                                        val feRes = runStructuredTeamCall(
                                            FactoryAgentRole.FRONTEND_AGENT,
                                            pyFePrompt,
                                            listOf("main.py", "requirements.txt"),
                                            2000
                                        ).getOrElse { return run }
                                        lastProviderLabel = feRes.first
                                        val feFiles = feRes.second
                                        if ("main.py" !in feFiles) {
                                            val err = "Frontend Team did not return structured main.py Python module."
                                            markStage(stage, StageStatus.FAILED, FactoryAgentRole.FRONTEND_AGENT, errorDetail = err)
                                            updateRun { it.copy(status = FactoryRunStatus.FAILED, lastErrorSummary = err) }
                                            projectDao.updateProjectStatusOnly(project.id, ProjectStatus.ON_HOLD, System.currentTimeMillis())
                                            return run
                                        }
                                        persistAndCheckpoint(feFiles)
                                    }
                                    // Team 2: Python Storage
                                    if ("storage.py" !in accumulatedFiles) {
                                        val pyDbPrompt = """
                                            You are GYAMA's Database & Persistence Specialist Team.
                                            Generate ONLY `storage.py` for "${project.name}" ($reqContext) using Python json module inside try:/except. Zero web files.
                                            ===FILE: storage.py===
                                            <complete storage.py>
                                            ===END_FILE===
                                        """.trimIndent()
                                        val dbRes = runStructuredTeamCall(
                                            FactoryAgentRole.DATABASE_AGENT,
                                            pyDbPrompt,
                                            listOf("storage.py"),
                                            1024
                                        ).getOrElse { return run }
                                        lastProviderLabel = dbRes.first
                                        val dbFiles = dbRes.second
                                        if ("storage.py" !in dbFiles) {
                                            val err = "Database Team did not return valid storage.py module."
                                            markStage(stage, StageStatus.FAILED, FactoryAgentRole.DATABASE_AGENT, errorDetail = err)
                                            updateRun { it.copy(status = FactoryRunStatus.FAILED, lastErrorSummary = err) }
                                            projectDao.updateProjectStatusOnly(project.id, ProjectStatus.ON_HOLD, System.currentTimeMillis())
                                            return run
                                        }
                                        persistAndCheckpoint(dbFiles)
                                    }
                                    // Team 3: Python Domain Logic
                                    if ("app_logic.py" !in accumulatedFiles) {
                                        val pyBePrompt = """
                                            You are GYAMA's Backend & Domain Logic Specialist Team.
                                            Generate ONLY `app_logic.py` (NO HTML/JS/CSS) for "${project.name}" ($reqContext).
                                            $featureHint
                                            Include input validation (.strip()/ValueError), clean domain functions, and zero eval()/exec().
                                            ===FILE: app_logic.py===
                                            <complete app_logic.py>
                                            ===END_FILE===
                                        """.trimIndent()
                                        val beRes = runStructuredTeamCall(
                                            FactoryAgentRole.BACKEND_AGENT,
                                            pyBePrompt,
                                            listOf("app_logic.py"),
                                            2200
                                        ).getOrElse { return run }
                                        lastProviderLabel = beRes.first
                                        val beFiles = beRes.second
                                        if ("app_logic.py" !in beFiles) {
                                            val err = "Backend Team did not return valid app_logic.py module."
                                            markStage(stage, StageStatus.FAILED, FactoryAgentRole.BACKEND_AGENT, errorDetail = err)
                                            updateRun { it.copy(status = FactoryRunStatus.FAILED, lastErrorSummary = err) }
                                            projectDao.updateProjectStatusOnly(project.id, ProjectStatus.ON_HOLD, System.currentTimeMillis())
                                            return run
                                        }
                                        persistAndCheckpoint(beFiles)
                                    }
                                    // Team 4: Python QA Unit Tests
                                    if ("tests/test_app.py" !in accumulatedFiles) {
                                        val pyQaPrompt = """
                                            You are GYAMA's QA & Test Engineering Team.
                                            Generate Python `unittest` tests in `tests/test_app.py` for "${project.name}" ($reqContext).
                                            ===FILE: tests/test_app.py===
                                            <complete unittest.TestCase suite>
                                            ===END_FILE===
                                        """.trimIndent()
                                        val qaRes = runStructuredTeamCall(
                                            FactoryAgentRole.QA_AGENT,
                                            pyQaPrompt,
                                            listOf("tests/test_app.py"),
                                            1200
                                        ).getOrElse { return run }
                                        lastProviderLabel = qaRes.first
                                        if (qaRes.second.isNotEmpty()) persistAndCheckpoint(qaRes.second)
                                    }
                                }
                                else -> Unit
                            }
                        } else {
                        // Team 1: Frontend Specialist Team (index.html + styles.css)
                        if ("index.html" !in accumulatedFiles || "styles.css" !in accumulatedFiles) {
                            val frontendPrompt = """
                                You are GYAMA's Frontend Specialist Team (UI & CSS Engineering).
                                Generate clean, accessible, mobile-responsive HTML5 & CSS for:
                                Project: ${project.name}
                                Description: ${project.description}
                                Requirements: $reqContext
                                $featureHint
                                Architecture hints: ${architectureSummary.take(900)}

                                Rules:
                                1. Output ONLY `index.html` and `styles.css` using EXACT markers:
                                   ===FILE: index.html===
                                   <complete HTML5 linking styles.css, storage.js, app.js and interactive inputs/buttons + visible #errorBanner>
                                   ===END_FILE===
                                   ===FILE: styles.css===
                                   <complete responsive dark-mode CSS>
                                   ===END_FILE===
                                2. Give every interactive input, select, button, error banner, and output container a clear `id`.
                                3. Include `<script src="storage.js"></script>` and `<script src="app.js"></script>` at bottom of `<body>`.
                                4. Zero API keys, zero eval(), zero http:// external URLs.
                            """.trimIndent()

                            val feRes = runStructuredTeamCall(
                                FactoryAgentRole.FRONTEND_AGENT,
                                frontendPrompt,
                                listOf("index.html", "styles.css"),
                                2200
                            ).getOrElse { return run }
                            lastProviderLabel = feRes.first
                            val feFiles = feRes.second
                            if (feFiles.isEmpty()) {
                                val err = "Frontend Team did not return structured ===FILE: index.html=== / ===FILE: styles.css=== artifacts."
                                markStage(stage, StageStatus.FAILED, FactoryAgentRole.FRONTEND_AGENT, errorDetail = err)
                                updateRun { it.copy(status = FactoryRunStatus.FAILED, lastErrorSummary = err) }
                                projectDao.updateProjectStatusOnly(project.id, ProjectStatus.ON_HOLD, System.currentTimeMillis())
                                return run
                            }
                            persistAndCheckpoint(feFiles)
                        }

                        // Team 2: Database & Persistence Specialist Team (storage.js)
                        if ("storage.js" !in accumulatedFiles) {
                            val storagePrompt = """
                                You are GYAMA's Database & Persistence Specialist Team.
                                Generate ONLY `storage.js` for "${project.name}" ($reqContext).
                                Rules:
                                1. Implement browser `localStorage` persistence using `localStorage.getItem` and `localStorage.setItem`.
                                2. Wrap `JSON.parse` inside `try { ... } catch (e) { ... }` with safe fallback defaults.
                                3. Export clean top-level helper functions for saving/loading app state/history/records.
                                4. Zero API keys, zero eval().
                                Output ONLY using EXACT markers:
                                ===FILE: storage.js===
                                <complete storage.js>
                                ===END_FILE===
                            """.trimIndent()

                            val dbRes = runStructuredTeamCall(
                                FactoryAgentRole.DATABASE_AGENT,
                                storagePrompt,
                                listOf("storage.js"),
                                1024
                            ).getOrElse { return run }
                            lastProviderLabel = dbRes.first
                            val dbFiles = dbRes.second
                            if ("storage.js" !in dbFiles) {
                                val err = "Database Team did not return valid ===FILE: storage.js=== module."
                                markStage(stage, StageStatus.FAILED, FactoryAgentRole.DATABASE_AGENT, errorDetail = err)
                                updateRun { it.copy(status = FactoryRunStatus.FAILED, lastErrorSummary = err) }
                                projectDao.updateProjectStatusOnly(project.id, ProjectStatus.ON_HOLD, System.currentTimeMillis())
                                return run
                            }
                            persistAndCheckpoint(dbFiles)
                        }

                        // Team 3: Backend & Domain Logic Specialist Team (app.js)
                        if ("app.js" !in accumulatedFiles) {
                            val htmlContent = accumulatedFiles["index.html"].orEmpty()
                            val htmlIds = extractHtmlIds(htmlContent)
                            val inlineCalls = extractInlineHandlerNames(htmlContent)
                            val storageFns = extractJsFunctionSignatures(accumulatedFiles["storage.js"].orEmpty())
                            val domainGuidance = if (isCrudDomain) {
                                "Implement full create/add, edit/update, toggle/complete, delete/remove, and render functions plus empty-input `.trim()` validation."
                            } else {
                                "Implement accurate domain formulas/conversions, modular calculation functions, interactive event listeners (input/change/click/submit), live DOM updates, and numeric validation (`isNaN` / `Number.isFinite` / `parseFloat`). Keep units, categories, and math scientifically accurate."
                            }
                            val backendPrompt = """
                                You are GYAMA's Backend & Domain Logic Specialist Team.
                                Generate ONLY `app.js` for:
                                Project: ${project.name} (${project.description})
                                Requirements: $reqContext
                                $featureHint

                                Exact Contracts (MUST match 100%):
                                - HTML DOM IDs defined in index.html: ${htmlIds.joinToString(", ").ifBlank { "none detected" }}
                                - Every `document.getElementById('...')` or `querySelector('#...')` MUST use ONLY IDs from the list above!
                                ${if (inlineCalls.isNotEmpty()) "- Inline HTML handlers you MUST define as functions: ${inlineCalls.joinToString(", ")}\n" else ""}- Functions already defined in storage.js: ${storageFns.joinToString(", ").ifBlank { "check storage.js" }}

                                Logic & Quality Requirements:
                                1. $domainGuidance
                                2. Show clear visible validation errors in the UI error element whenever input is empty or invalid.
                                3. Include an `escapeHtml(text)` helper (or `.textContent`) for XSS-safe DOM rendering.
                                4. Ensure all quotes, template strings, regex literals, braces, and parentheses are properly balanced.
                                5. Zero API keys, zero `eval()`, zero `http://` URLs.

                                Output ONLY using EXACT markers:
                                ===FILE: app.js===
                                <complete app.js>
                                ===END_FILE===
                            """.trimIndent()

                            val beRes = runStructuredTeamCall(
                                FactoryAgentRole.BACKEND_AGENT,
                                backendPrompt,
                                listOf("app.js"),
                                2600
                            ).getOrElse { return run }
                            lastProviderLabel = beRes.first
                            val beFiles = beRes.second
                            if ("app.js" !in beFiles) {
                                val err = "Backend Team did not return valid ===FILE: app.js=== module."
                                markStage(stage, StageStatus.FAILED, FactoryAgentRole.BACKEND_AGENT, errorDetail = err)
                                updateRun { it.copy(status = FactoryRunStatus.FAILED, lastErrorSummary = err) }
                                projectDao.updateProjectStatusOnly(project.id, ProjectStatus.ON_HOLD, System.currentTimeMillis())
                                return run
                            }
                            persistAndCheckpoint(beFiles)
                        }

                        // Team 4: QA & Verification Specialist Team (tests/tests.json + tests/run_tests.html)
                        if ("tests/tests.json" !in accumulatedFiles || "tests/run_tests.html" !in accumulatedFiles) {
                            val storageFns = extractJsFunctionSignatures(accumulatedFiles["storage.js"].orEmpty())
                            val appFns = extractJsFunctionSignatures(accumulatedFiles["app.js"].orEmpty()).take(10)
                            val qaPrompt = """
                                You are GYAMA's QA & Test Engineering Team.
                                Generate ONLY `tests/tests.json` and `tests/run_tests.html` for "${project.name}" ($reqContext).
                                Available storage.js functions: ${storageFns.joinToString(", ").ifBlank { "localStorage helpers" }}
                                Available app.js functions: ${appFns.joinToString(", ").ifBlank { "app handlers" }}

                                Rules:
                                1. `tests/tests.json`: valid JSON object containing `"testCases"` array with at least 4 realistic domain test cases (`id`, `name`, `expected`).
                                2. `tests/run_tests.html`: standalone browser HTML test runner with `<pre id="results"></pre>`, `<script src="../storage.js"></script>`, and inline `<script>` defining `function assert(cond, msg)` and verifying exported functions & edge cases cleanly without depending on missing DOM nodes.
                                3. Output ONLY using EXACT markers:
                                   ===FILE: tests/tests.json===
                                   <valid JSON>
                                   ===END_FILE===
                                   ===FILE: tests/run_tests.html===
                                   <complete HTML test runner>
                                   ===END_FILE===
                            """.trimIndent()

                            val qaRes = runStructuredTeamCall(
                                FactoryAgentRole.QA_AGENT,
                                qaPrompt,
                                listOf("tests/tests.json", "tests/run_tests.html"),
                                2200
                            ).getOrElse { return run }
                            lastProviderLabel = qaRes.first
                            if (qaRes.second.isNotEmpty()) {
                                persistAndCheckpoint(qaRes.second)
                            }
                        }
                        }

                        if (accumulatedFiles.isEmpty()) {
                            val err = "AI did not return structured ===FILE: ...=== artifacts."
                            markStage(stage, StageStatus.FAILED, FactoryAgentRole.BACKEND_AGENT, errorDetail = err)
                            updateRun { it.copy(status = FactoryRunStatus.FAILED, lastErrorSummary = err) }
                            projectDao.updateProjectStatusOnly(project.id, ProjectStatus.ON_HOLD, System.currentTimeMillis())
                            return run
                        }
                        generatedFilesInMemory = accumulatedFiles.toMap()
                        val feTs = System.currentTimeMillis()
                        updateRun { current ->
                            current.copy(
                                agentExecutions = current.agentExecutions.map { ag ->
                                    if (ag.role == FactoryAgentRole.FRONTEND_AGENT) {
                                        val doneCount = ag.completedTasks + 1
                                        ag.copy(
                                            status = AgentExecutionStatus.COMPLETED,
                                            assignedTasks = maxOf(ag.assignedTasks, doneCount),
                                            completedTasks = doneCount,
                                            lastSummary = "Frontend Team completed UI & CSS modules.",
                                            updatedAtMillis = feTs
                                        )
                                    } else ag
                                }
                            )
                        }
                        markStage(
                            stage,
                            StageStatus.COMPLETED,
                            FactoryAgentRole.BACKEND_AGENT,
                            outputSummary = "Generated ${accumulatedFiles.size} source/test file(s) via Specialist Teams (${lastProviderLabel.ifBlank { "verified cache" }}).",
                            artifactPaths = accumulatedFiles.keys.toList()
                        )
                        stageIdx++
                    }

                    FactoryStage.FILE_AND_FOLDER_CREATION -> {
                        markStage(stage, StageStatus.RUNNING, FactoryAgentRole.DATABASE_AGENT, inputSummary = "Writing files safely to sandboxed workspace")
                        if (generatedFilesInMemory.isEmpty()) {
                            // Resuming directly at FILE_AND_FOLDER_CREATION or later: read existing files on disk
                            val existingOnDisk = workspaceManager.listWorkspaceFiles(workspaceDir)
                            if (existingOnDisk.isEmpty()) {
                                // Roll back to SOURCE_CODE_GENERATION on resume
                                stageIdx = FactoryStage.SOURCE_CODE_GENERATION.order - 1
                                continue
                            }
                        } else {
                            for ((relPath, content) in generatedFilesInMemory) {
                                workspaceManager.writeWorkspaceFile(workspaceDir, relPath, content).getOrElse { ex ->
                                    val msg = ex.message ?: "Failed writing $relPath"
                                    markStage(stage, StageStatus.FAILED, FactoryAgentRole.DATABASE_AGENT, errorDetail = msg)
                                    updateRun { it.copy(status = FactoryRunStatus.FAILED, lastErrorSummary = msg) }
                                    projectDao.updateProjectStatusOnly(project.id, ProjectStatus.ON_HOLD, System.currentTimeMillis())
                                    return run
                                }
                            }
                            for ((binPath, binBytes) in generatedBinaryFilesInMemory) {
                                workspaceManager.writeWorkspaceBytes(workspaceDir, binPath, binBytes)
                            }
                        }
                        val inventory = workspaceManager.listWorkspaceFiles(workspaceDir)
                        updateRun { it.copy(artifacts = inventory) }
                        advanceRoomTasks(project.id, listOf("[FRONTEND]", "[DATABASE]", "[BACKEND]"), TaskStatus.DONE)
                        markStage(
                            stage,
                            StageStatus.COMPLETED,
                            FactoryAgentRole.DATABASE_AGENT,
                            outputSummary = "Persisted ${inventory.size} verified file(s) inside sandbox workspace.",
                            artifactPaths = inventory.map { it.relativePath }
                        )
                        stageIdx++
                    }

                    FactoryStage.BUILD_AND_EXECUTION -> {
                        markStage(stage, StageStatus.RUNNING, FactoryAgentRole.BACKEND_AGENT, inputSummary = "Running static build & native toolchain verification")
                        var buildReport = buildAndTestEngine.runBuildVerification(workspaceDir, run.targetPlatform)
                        updateRun { it.copy(buildReport = buildReport) }
                        executionLogs += "STATIC_BUILD: ${buildReport.summary}"
                        if (!buildReport.passed) {
                            val firstDiag = buildReport.diagnostics.firstOrNull()?.let { "${it.filePath}:${it.lineNumber} ${it.message}" } ?: buildReport.summary
                            updateRun { it.copy(deliveryStatus = FactoryDeliveryStageStatus.BUILD_FAILED) }
                            markStage(
                                stage,
                                StageStatus.FAILED,
                                FactoryAgentRole.BACKEND_AGENT,
                                errorDetail = firstDiag
                            )
                            markStage(
                                FactoryStage.AUTOMATED_TESTING,
                                StageStatus.SKIPPED,
                                FactoryAgentRole.QA_AGENT,
                                outputSummary = "Deferred until build errors are repaired."
                            )
                            stageIdx = FactoryStage.ERROR_DETECTION.order - 1
                        } else if (run.targetPlatform == TargetRuntimePlatform.ANDROID_NATIVE_KOTLIN) {
                            updateRun { it.copy(deliveryStatus = FactoryDeliveryStageStatus.STATIC_VERIFICATION_PASSED) }
                            markStage(stage, StageStatus.RUNNING, FactoryAgentRole.BACKEND_AGENT, inputSummary = "Static checks passed; checking Android SDK / Gradle toolchain & building APK")
                            updateRun { it.copy(deliveryStatus = FactoryDeliveryStageStatus.GRADLE_BUILD_RUNNING) }
                            val nativeOutcome = runAndroidNativeBuildPhase(
                                project = project,
                                workspaceDir = workspaceDir,
                                runId = run.runId,
                                staticBuildReport = buildReport,
                                fallbackApplicationId = resolvedAndroidApplicationId,
                                executionLogs = executionLogs
                            )
                            buildReport = nativeOutcome.updatedBuildReport
                            updateRun {
                                it.copy(
                                    buildReport = nativeOutcome.updatedBuildReport,
                                    gradleBuildReport = nativeOutcome.gradleReport,
                                    apkReport = nativeOutcome.apkReport,
                                    deliveryStatus = nativeOutcome.deliveryStatus,
                                    artifacts = if (nativeOutcome.apkCopied) workspaceManager.listWorkspaceFiles(workspaceDir) else it.artifacts
                                )
                            }
                            val devOpsTs = System.currentTimeMillis()
                            updateRun { cur ->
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
                            if (nativeOutcome.passedOrBlocked) {
                                markStage(stage, StageStatus.COMPLETED, FactoryAgentRole.BACKEND_AGENT, outputSummary = nativeOutcome.stageSummary)
                                stageIdx++
                            } else {
                                markStage(stage, StageStatus.FAILED, FactoryAgentRole.BACKEND_AGENT, errorDetail = nativeOutcome.errorDetail)
                                markStage(
                                    FactoryStage.AUTOMATED_TESTING,
                                    StageStatus.SKIPPED,
                                    FactoryAgentRole.QA_AGENT,
                                    outputSummary = "Deferred until Gradle build errors are repaired."
                                )
                                stageIdx = FactoryStage.ERROR_DETECTION.order - 1
                            }
                        } else {
                            updateRun { it.copy(deliveryStatus = FactoryDeliveryStageStatus.STATIC_VERIFICATION_PASSED) }
                            markStage(
                                stage,
                                StageStatus.COMPLETED,
                                FactoryAgentRole.BACKEND_AGENT,
                                outputSummary = buildReport.summary
                            )
                            stageIdx++
                        }
                    }

                    FactoryStage.AUTOMATED_TESTING -> {
                        markStage(stage, StageStatus.RUNNING, FactoryAgentRole.QA_AGENT, inputSummary = "Running automated verification, runtime smoke & functional tests")
                        val testReport = buildAndTestEngine.runAutomatedTests(
                            projectDir = workspaceDir,
                            expectedFeatures = featureKeywords,
                            projectContext = projectContextStr,
                            targetPlatform = run.targetPlatform
                        )
                        val smokeReport = runtimeSmokeVerifier.verifyRuntime(workspaceDir, run.targetPlatform)
                        executionLogs += "SMOKE: ${smokeReport.summary}"
                        updateRun { it.copy(testReport = testReport) }
                        executionLogs += "TESTS: ${testReport.passedTests}/${testReport.totalTests} passed in ${testReport.durationMs}ms."
                        if (testReport.passed && smokeReport.passed) {
                            advanceRoomTasks(project.id, listOf("[QA]", "[FEATURE]"), TaskStatus.DONE)
                            markStage(
                                stage,
                                StageStatus.COMPLETED,
                                FactoryAgentRole.QA_AGENT,
                                outputSummary = "${testReport.passedTests}/${testReport.totalTests} automated tests + runtime smoke passed."
                            )
                            // No errors -> skip Error/Fix/Retest cleanly and go to Security Verification
                            markStage(FactoryStage.ERROR_DETECTION, StageStatus.SKIPPED, FactoryAgentRole.QA_AGENT, outputSummary = "No errors detected.")
                            markStage(FactoryStage.AUTOMATIC_BUG_FIXING, StageStatus.SKIPPED, FactoryAgentRole.FRONTEND_AGENT, outputSummary = "No bug fixes needed.")
                            markStage(FactoryStage.RETESTING, StageStatus.SKIPPED, FactoryAgentRole.QA_AGENT, outputSummary = "All initial tests passed cleanly.")
                            stageIdx = FactoryStage.SECURITY_AND_QUALITY_VERIFICATION.order - 1
                        } else {
                            val failDetail = testReport.cases.filter { !it.passed }.joinToString(" | ") { "${it.testId}: ${it.detail}" }
                                .ifBlank { smokeReport.summary }
                            markStage(stage, StageStatus.FAILED, FactoryAgentRole.QA_AGENT, errorDetail = failDetail)
                            stageIdx = FactoryStage.ERROR_DETECTION.order - 1
                        }
                    }

                    FactoryStage.ERROR_DETECTION -> {
                        markStage(stage, StageStatus.RUNNING, FactoryAgentRole.QA_AGENT, inputSummary = "Analyzing build/test failure root causes")
                        val diags = run.buildReport?.diagnostics.orEmpty()
                        val failedTests = run.testReport?.cases?.filter { !it.passed }.orEmpty()
                        val summary = buildString {
                            if (diags.isNotEmpty()) append("${diags.size} build diagnostic(s): ${diags.first().category} at ${diags.first().filePath}:${diags.first().lineNumber}. ")
                            if (failedTests.isNotEmpty()) append("${failedTests.size} test failure(s): ${failedTests.first().testId}.")
                        }.ifBlank { "Verification error detected." }
                        executionLogs += "ERROR_DETECTION: $summary"
                        markStage(stage, StageStatus.COMPLETED, FactoryAgentRole.QA_AGENT, outputSummary = summary)
                        stageIdx++
                    }

                    FactoryStage.AUTOMATIC_BUG_FIXING -> {
                        val attemptNum = run.fixAttemptsCount + 1
                        if (attemptNum > MAX_FIX_ATTEMPTS) {
                            val err = "Exceeded maximum automatic repair limit ($MAX_FIX_ATTEMPTS attempts). Escalating to Executive AI."
                            markStage(stage, StageStatus.FAILED, FactoryAgentRole.FRONTEND_AGENT, errorDetail = err)
                            updateRun { it.copy(status = FactoryRunStatus.FAILED, completedAtMillis = System.currentTimeMillis(), lastErrorSummary = err) }
                            projectDao.updateProjectStatusOnly(project.id, ProjectStatus.ON_HOLD, System.currentTimeMillis())
                            return run
                        }
                        markStage(
                            stage,
                            StageStatus.RUNNING,
                            FactoryAgentRole.FRONTEND_AGENT,
                            inputSummary = "Repair attempt #$attemptNum of $MAX_FIX_ATTEMPTS",
                            incrementRetry = true
                        )
                        val diags = run.buildReport?.diagnostics.orEmpty()
                        val failedTests = run.testReport?.cases?.filter { !it.passed }.orEmpty()
                        val repairOutcome = repairEngine.attemptTargetedFix(
                            projectDir = workspaceDir,
                            projectName = project.name,
                            requirements = project.requirements.ifBlank { requirementsSummary },
                            diagnostics = diags,
                            failedTests = failedTests,
                            previousRecoveryAttempts = run.recoveryHistory,
                            knownAvoidanceNotes = knownFailureAvoidance,
                            targetPlatform = run.targetPlatform,
                            executeAi = { req ->
                                aiProviderRepository.executeAgentPrompt(req)
                            }
                        )
                        val rootCause = diags.firstOrNull()?.let { "${it.category}@${it.filePath}:${it.lineNumber}: ${it.message}" }
                            ?: failedTests.firstOrNull()?.let { "${it.testId}: ${it.detail}" }
                            ?: "Unknown error"
                        val errCat = diags.firstOrNull()?.category ?: failedTests.firstOrNull()?.testId ?: "BUILD_TEST_ERROR"

                        if (repairOutcome.quotaPausedResetMillis != null) {
                            return handleAiFailure(
                                stage,
                                FactoryAgentRole.FRONTEND_AGENT,
                                AiRoutingOutcome.Failure(
                                    errorKey = "ai_all_providers_failed",
                                    detailMessage = repairOutcome.abortedError ?: "Quota pause during repair",
                                    earliestResetAtMillis = repairOutcome.quotaPausedResetMillis
                                )
                            )
                        }

                        val rec = RecoveryAttemptRecord(
                            attemptNumber = attemptNum,
                            stage = stage,
                            errorCategory = errCat,
                            rootCause = rootCause,
                            appliedFixSummary = repairOutcome.appliedFixSummary,
                            outcome = if (repairOutcome.modifiedFiles.isNotEmpty()) "PENDING_RETEST" else "FAILED",
                            timestampMillis = System.currentTimeMillis()
                        )
                        val inventory = workspaceManager.listWorkspaceFiles(workspaceDir)
                        updateRun {
                            it.copy(
                                fixAttemptsCount = attemptNum,
                                totalTokensUsed = it.totalTokensUsed + repairOutcome.tokensUsed,
                                recoveryHistory = it.recoveryHistory + rec,
                                artifacts = inventory
                            )
                        }
                        if (repairOutcome.modifiedFiles.isEmpty()) {
                            markStage(stage, StageStatus.FAILED, FactoryAgentRole.FRONTEND_AGENT, errorDetail = repairOutcome.appliedFixSummary)
                            aiProviderRepository.recordFactoryKnowledge(
                                succeeded = false,
                                summary = "Repair attempt #$attemptNum failed to modify files for ${project.name}",
                                failureReason = repairOutcome.abortedError ?: repairOutcome.appliedFixSummary,
                                errorCategory = errCat,
                                recoveryAction = repairOutcome.appliedFixSummary,
                                recoverySucceeded = false
                            )
                            if (attemptNum < MAX_FIX_ATTEMPTS) {
                                // Try the next diagnostic/candidate or fallback model before failing the whole run
                                stageIdx = FactoryStage.ERROR_DETECTION.order - 1
                                continue
                            }
                            updateRun { it.copy(status = FactoryRunStatus.FAILED, completedAtMillis = System.currentTimeMillis(), lastErrorSummary = repairOutcome.appliedFixSummary) }
                            projectDao.updateProjectStatusOnly(project.id, ProjectStatus.ON_HOLD, System.currentTimeMillis())
                            return run
                        }
                        markStage(
                            stage,
                            StageStatus.COMPLETED,
                            FactoryAgentRole.FRONTEND_AGENT,
                            outputSummary = repairOutcome.appliedFixSummary,
                            artifactPaths = repairOutcome.modifiedFiles
                        )
                        stageIdx++
                    }

                    FactoryStage.RETESTING -> {
                        markStage(stage, StageStatus.RUNNING, FactoryAgentRole.QA_AGENT, inputSummary = "Re-verifying build and full test suite after bug fix")
                        var newBuild = buildAndTestEngine.runBuildVerification(workspaceDir, run.targetPlatform)
                        var retestGradle = run.gradleBuildReport
                        var retestApk = run.apkReport
                        if (newBuild.passed && run.targetPlatform == TargetRuntimePlatform.ANDROID_NATIVE_KOTLIN) {
                            val expectedAppId = extractApplicationIdFromWorkspace(workspaceDir) ?: resolvedAndroidApplicationId
                            val nativeRes = androidBuildRunner.buildAndVerify(
                                projectDir = workspaceDir,
                                expectedApplicationId = expectedAppId,
                                expectedRunId = run.runId
                            )
                            retestGradle = nativeRes.gradleReport
                            retestApk = nativeRes.apkReport
                            when (nativeRes.gradleReport.status) {
                                FactoryDeliveryStageStatus.GRADLE_BUILD_PASSED -> {
                                    val builtApkFile = File(nativeRes.apkReport.apkPath)
                                    if (nativeRes.apkReport.verified && builtApkFile.isFile) {
                                        val apkSlug = project.name.lowercase().replace(Regex("[^a-z0-9]+"), "_").trim('_').ifBlank { "app" }
                                        val workspaceApkRel = "apk/${apkSlug}-debug.apk"
                                        workspaceManager.writeWorkspaceBytes(workspaceDir, workspaceApkRel, builtApkFile.readBytes())
                                        retestApk = nativeRes.apkReport.copy(
                                            apkFileName = "${apkSlug}-debug.apk",
                                            apkPath = File(workspaceDir, workspaceApkRel).absolutePath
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
                                projectDir = workspaceDir,
                                expectedFeatures = featureKeywords,
                                projectContext = projectContextStr,
                                targetPlatform = run.targetPlatform
                            )
                        } else {
                            null
                        }
                        val overallOk = newBuild.passed && (newTests?.passed == true)
                        val lastRec = run.recoveryHistory.lastOrNull()
                        val updatedHistory = if (lastRec != null) {
                            run.recoveryHistory.dropLast(1) + lastRec.copy(
                                outcome = if (overallOk) "VERIFIED_FIX" else "FAILED"
                            )
                        } else {
                            run.recoveryHistory
                        }
                        updateRun {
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
                                artifacts = workspaceManager.listWorkspaceFiles(workspaceDir)
                            )
                        }

                        if (overallOk) {
                            // Promote previously failed Build & Test stages cleanly now that disk files pass
                            markStage(FactoryStage.BUILD_AND_EXECUTION, StageStatus.COMPLETED, FactoryAgentRole.BACKEND_AGENT, outputSummary = "Passed after verified fix: ${newBuild.summary}")
                            markStage(FactoryStage.AUTOMATED_TESTING, StageStatus.COMPLETED, FactoryAgentRole.QA_AGENT, outputSummary = "Passed after verified fix: ${newTests!!.passedTests}/${newTests.totalTests} tests passed.")
                            advanceRoomTasks(project.id, listOf("[QA]", "[FEATURE]"), TaskStatus.DONE)

                            if (lastRec != null) {
                                aiProviderRepository.recordFactoryKnowledge(
                                    succeeded = true,
                                    summary = "Verified fix for ${lastRec.errorCategory} in ${project.name}",
                                    failureReason = lastRec.rootCause,
                                    errorCategory = lastRec.errorCategory,
                                    recoveryAction = lastRec.appliedFixSummary,
                                    recoverySucceeded = true
                                )
                            }
                            markStage(stage, StageStatus.COMPLETED, FactoryAgentRole.QA_AGENT, outputSummary = "Retest PASS: build & all ${newTests.totalTests} tests verified.")
                            stageIdx = FactoryStage.SECURITY_AND_QUALITY_VERIFICATION.order - 1
                        } else {
                            if (lastRec != null) {
                                aiProviderRepository.recordFactoryKnowledge(
                                    succeeded = false,
                                    summary = "Unverified fix attempt #${lastRec.attemptNumber} failed retest in ${project.name}",
                                    failureReason = newBuild.diagnostics.firstOrNull()?.message
                                        ?: newTests?.cases?.firstOrNull { !it.passed }?.detail
                                        ?: "Retest failed",
                                    errorCategory = lastRec.errorCategory,
                                    recoveryAction = lastRec.appliedFixSummary,
                                    recoverySucceeded = false
                                )
                            }
                            if (run.fixAttemptsCount < MAX_FIX_ATTEMPTS) {
                                markStage(stage, StageStatus.FAILED, FactoryAgentRole.QA_AGENT, errorDetail = "Retest failed; initiating next repair iteration.")
                                stageIdx = FactoryStage.ERROR_DETECTION.order - 1
                            } else {
                                val finalErr = "Retest failed after $MAX_FIX_ATTEMPTS repair attempts."
                                markStage(stage, StageStatus.FAILED, FactoryAgentRole.QA_AGENT, errorDetail = finalErr)
                                updateRun { it.copy(status = FactoryRunStatus.FAILED, completedAtMillis = System.currentTimeMillis(), lastErrorSummary = finalErr) }
                                projectDao.updateProjectStatusOnly(project.id, ProjectStatus.ON_HOLD, System.currentTimeMillis())
                                return run
                            }
                        }
                    }

                    FactoryStage.SECURITY_AND_QUALITY_VERIFICATION -> {
                        markStage(stage, StageStatus.RUNNING, FactoryAgentRole.SECURITY_AGENT, inputSummary = "Scanning code, logs & workspace sandbox integrity")
                        val secReport = buildAndTestEngine.runSecurityAndQualityScan(workspaceDir, executionLogs)
                        updateRun { it.copy(securityReport = secReport) }
                        if (!secReport.passed) {
                            val secErr = secReport.findings.joinToString("; ") { "${it.filePath}: ${it.category} - ${it.detail}" }
                            markStage(stage, StageStatus.FAILED, FactoryAgentRole.SECURITY_AGENT, errorDetail = secErr)
                            updateRun { it.copy(status = FactoryRunStatus.FAILED, completedAtMillis = System.currentTimeMillis(), lastErrorSummary = secErr) }
                            projectDao.updateProjectStatusOnly(project.id, ProjectStatus.ON_HOLD, System.currentTimeMillis())
                            aiProviderRepository.recordFactoryKnowledge(
                                succeeded = false,
                                summary = "Security gate blocked delivery for ${project.name}",
                                failureReason = secErr,
                                errorCategory = "SECURITY_GATE_BLOCKED",
                                recoverySucceeded = false
                            )
                            return run
                        }
                        advanceRoomTasks(project.id, listOf("[SECURITY]"), TaskStatus.DONE)
                        markStage(
                            stage,
                            StageStatus.COMPLETED,
                            FactoryAgentRole.SECURITY_AGENT,
                            outputSummary = "Scanned ${secReport.scannedFilesCount} files: 0 secret leaks, traversal guard active."
                        )
                        stageIdx++
                    }

                    FactoryStage.FINAL_ARTIFACT_GENERATION -> {
                        markStage(stage, StageStatus.RUNNING, FactoryAgentRole.PRODUCT_AGENT, inputSummary = "Generating README, Architecture, User Guide & Verification Report")
                        val preInventory = workspaceManager.listWorkspaceFiles(workspaceDir)
                        if (preInventory.isNotEmpty() && run.artifacts.isEmpty()) {
                            updateRun { it.copy(artifacts = preInventory) }
                        }
                        val docPaths = generateProjectDocumentation(project, workspaceDir, run)
                        val inventory = workspaceManager.listWorkspaceFiles(workspaceDir)
                        updateRun { it.copy(artifacts = inventory) }
                        advanceRoomTasks(project.id, listOf("[DOCS]"), TaskStatus.DONE)
                        markStage(
                            stage,
                            StageStatus.COMPLETED,
                            FactoryAgentRole.PRODUCT_AGENT,
                            outputSummary = "Generated ${docPaths.size} documentation files (${inventory.size} total workspace artifacts).",
                            artifactPaths = docPaths
                        )
                        stageIdx++
                    }

                    FactoryStage.ZIP_AND_DOCUMENTATION_DELIVERY -> {
                        markStage(stage, StageStatus.RUNNING, FactoryAgentRole.EXECUTIVE_AI, inputSummary = "Creating verified secret-free ZIP archive")
                        val deliveryOutcome = executeStage17ZipDelivery(
                            project = project,
                            workspaceDir = workspaceDir,
                            currentRun = run
                        )
                        if (!deliveryOutcome.success) {
                            markStage(stage, StageStatus.FAILED, FactoryAgentRole.EXECUTIVE_AI, errorDetail = deliveryOutcome.errorMessage)
                            updateRun {
                                it.copy(
                                    status = FactoryRunStatus.FAILED,
                                    completedAtMillis = deliveryOutcome.timestampMillis,
                                    lastErrorSummary = deliveryOutcome.errorMessage
                                )
                            }
                            projectDao.updateProjectStatusOnly(project.id, ProjectStatus.ON_HOLD, deliveryOutcome.timestampMillis)
                            return run
                        }
                        if (!deliveryOutcome.isToolchainBlocked) {
                            advanceRoomTasks(project.id, listOf("[EXECUTIVE]"), TaskStatus.DONE)
                            projectDao.updateProjectStatusOnly(project.id, ProjectStatus.COMPLETED, deliveryOutcome.timestampMillis)
                        } else {
                            projectDao.updateProjectStatusOnly(project.id, ProjectStatus.IN_PROGRESS, deliveryOutcome.timestampMillis)
                        }
                        markStage(
                            stage,
                            StageStatus.COMPLETED,
                            FactoryAgentRole.EXECUTIVE_AI,
                            outputSummary = deliveryOutcome.stageSummary,
                            artifactPaths = listOf(deliveryOutcome.zipFileName)
                        )
                        updateRun {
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
                                            lastSummary = "Saved Project Memory snapshot for ${project.name}.",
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
                        runCatching { lifecycleEngine.recordDeliverySnapshot(run) }
                        runCatching { selfAuditEngine.generateAndPersistReport(runStore.runsFlow.value.values) }
                        notificationDao.insert(deliveryOutcome.notification!!)
                        stageIdx++
                    }
                }
            }
        } catch (ce: CancellationException) {
            val latestStatus = runStore.getRunSnapshot(projectId)?.status
            if (cancelFlags[projectId] != true && latestStatus != FactoryRunStatus.CANCELLED) {
                val ts = System.currentTimeMillis()
                runStore.saveRun(
                    run.copy(
                        status = FactoryRunStatus.INTERRUPTED,
                        updatedAtMillis = ts,
                        lastErrorSummary = "Run paused/interrupted at stage ${run.stages.getOrNull(run.currentStageIndex)?.stage?.name}."
                    )
                )
            }
            throw ce
        } catch (ex: Exception) {
            val ts = System.currentTimeMillis()
            val safeErr = ApiKeyManager.redactSecrets(ex.message ?: ex::class.java.simpleName)
            runStore.saveRun(
                run.copy(
                    status = FactoryRunStatus.FAILED,
                    updatedAtMillis = ts,
                    completedAtMillis = ts,
                    lastErrorSummary = safeErr
                )
            )
            projectDao.updateProjectStatusOnly(project.id, ProjectStatus.ON_HOLD, ts)
        }
        return run
    }

    private suspend fun advanceRoomTasks(projectId: Long, prefixes: List<String>, newStatus: TaskStatus) {
        val now = System.currentTimeMillis()
        val tasks = taskDao.getTasksForProjectSnapshot(projectId)
        for (t in tasks) {
            if (prefixes.any { t.title.startsWith(it) } && t.status != newStatus) {
                taskDao.updateTask(t.copy(status = newStatus, updatedAt = now))
            }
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

        // Also incorporate key numbered/bulleted AI requirement items from Stage 2 without duplicating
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
        // Keep implementation/feature tasks cleanly organized between build tasks and QA/Security/Executive gates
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

    private fun extractFeatureKeywords(project: ProjectEntity): List<String> =
        FeatureRequirementExtractor.extractFeatureKeywords(
            projectName = project.name,
            description = project.description,
            requirements = project.requirements
        )

    private fun extractHtmlIds(html: String): List<String> =
        Regex("""\bid\s*=\s*["']([^"']+)["']""", RegexOption.IGNORE_CASE)
            .findAll(html)
            .map { it.groupValues[1].trim() }
            .filter { it.isNotBlank() }
            .distinct()
            .toList()

    private fun extractInlineHandlerNames(html: String): List<String> =
        Regex("""\bon[a-z]+\s*=\s*["']\s*([A-Za-z_$][A-Za-z0-9_$]*)\s*\(""", RegexOption.IGNORE_CASE)
            .findAll(html)
            .map { it.groupValues[1].trim() }
            .filter { it.isNotBlank() }
            .distinct()
            .toList()

    private fun extractJsFunctionSignatures(js: String): List<String> =
        Regex("""\bfunction\s+([A-Za-z_$][A-Za-z0-9_$]*)\s*\(([^)]*)\)""")
            .findAll(js)
            .map { "${it.groupValues[1]}(${it.groupValues[2].trim()})" }
            .distinct()
            .toList()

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

    companion object {
        const val MAX_FIX_ATTEMPTS = 3
        val REQUIRED_DELIVERY_ZIP_ENTRIES = setOf(
            "index.html",
            "app.js",
            "storage.js",
            "docs/README.md",
            "docs/USER_GUIDE.md",
            "docs/BUILD_TEST_REPORT.md"
        )
    }
}
