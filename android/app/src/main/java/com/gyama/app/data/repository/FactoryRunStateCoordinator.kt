package com.gyama.app.data.repository

import com.gyama.app.core.ai.AiRoutingOutcome
import com.gyama.app.core.ai.AiTaskType
import com.gyama.app.core.domain.ProjectStatus
import com.gyama.app.core.domain.TaskStatus
import com.gyama.app.core.factory.AgentExecutionStatus
import com.gyama.app.core.factory.AndroidProjectScaffolder
import com.gyama.app.core.factory.FactoryAgentRole
import com.gyama.app.core.factory.FactoryProjectRun
import com.gyama.app.core.factory.FactoryRunStatus
import com.gyama.app.core.factory.FactoryRunStore
import com.gyama.app.core.factory.FactoryStage
import com.gyama.app.core.factory.FactoryWorkspaceManager
import com.gyama.app.core.factory.FeatureRequirementExtractor
import com.gyama.app.core.factory.StageStatus
import com.gyama.app.core.factory.TargetRuntimePlatform
import com.gyama.app.core.security.ApiKeyManager
import com.gyama.app.data.local.GyamaDatabase
import com.gyama.app.data.local.entity.FounderApprovalStatus
import com.gyama.app.data.local.entity.NotificationEntity
import com.gyama.app.data.local.entity.ProjectEntity
import java.util.UUID

/**
 * Coordinates run preparation, state/stage persistence, agent telemetry,
 * Room task progression, and AI quota/failure handling.
 */
internal class FactoryRunStateCoordinator(
    database: GyamaDatabase,
    private val aiProviderRepository: AiProviderRepository,
    private val workspaceManager: FactoryWorkspaceManager,
    private val runStore: FactoryRunStore
) {
    private val projectDao = database.projectDao()
    private val taskDao = database.taskDao()
    private val notificationDao = database.notificationDao()
    private val founderApprovalDao = database.founderApprovalDao()

    fun buildFounderCommand(project: ProjectEntity): String = buildString {
        append(project.name)
        if (project.description.isNotBlank()) append("\nDescription: ${project.description}")
        if (project.requirements.isNotBlank()) append("\nRequirements:\n${project.requirements}")
    }

    suspend fun prepareExecutionContext(
        projectId: Long,
        targetPlatform: TargetRuntimePlatform,
        resumeIfPausedOrInterrupted: Boolean,
        requireFounderApproval: Boolean
    ): FactoryRunExecutionContext {
        val project = projectDao.getProjectById(projectId)
            ?: throw IllegalArgumentException("Project $projectId not found.")

        val existing = runStore.getRunSnapshot(projectId)
        val existingApprovals = founderApprovalDao.getApprovalsForProject(projectId)
        val canResume = existing != null &&
            resumeIfPausedOrInterrupted &&
            existing.targetPlatform == targetPlatform && (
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
            cleanupPreviousFactoryTasks(project.id)
        }

        val workspaceDir = workspaceManager.workspaceDirForProject(project.id, project.name)
        val initialRun = if (resumableRun != null) {
            resumableRun.copy(
                status = FactoryRunStatus.RUNNING,
                updatedAtMillis = now,
                resumeQuotaResetAtMillis = null,
                lastErrorSummary = ""
            )
        } else {
            FactoryProjectRun(
                runId = UUID.randomUUID().toString().take(12),
                projectId = project.id,
                projectName = project.name,
                founderCommand = buildFounderCommand(project),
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

        runStore.saveRun(initialRun)
        projectDao.updateProjectStatusOnly(project.id, ProjectStatus.IN_PROGRESS, now)

        val requirementsSummary = if (canResume) {
            initialRun.stages.firstOrNull { it.stage == FactoryStage.REQUIREMENT_UNDERSTANDING }?.outputSummary.orEmpty()
        } else ""
        val architectureSummary = if (canResume) {
            initialRun.stages.firstOrNull { it.stage == FactoryStage.TECHNICAL_ARCHITECTURE }?.outputSummary.orEmpty()
        } else ""
        val resumeKnowledge = if (canResume) aiProviderRepository.getOperationalKnowledgeSnapshot() else emptyList()
        val knownGoodPatterns = if (canResume) {
            resumeKnowledge
                .filter { it.succeeded && (it.recoverySucceeded == null || it.recoverySucceeded) }
                .take(5)
                .map { "${it.errorCategory.ifBlank { "VERIFIED" }}: ${it.summary}" }
        } else emptyList()
        val knownFailureAvoidance = if (canResume) {
            resumeKnowledge
                .filter { it.recoverySucceeded == false && !it.failureReason.isNullOrBlank() }
                .take(5)
                .map { "${it.errorCategory}: ${it.failureReason}" }
        } else emptyList()

        val featureKeywords = FeatureRequirementExtractor.extractFeatureKeywords(
            projectName = project.name,
            description = project.description,
            requirements = project.requirements
        )
        val isCrudDomain = FeatureRequirementExtractor.isCrudProject(
            projectName = project.name,
            description = project.description,
            requirements = project.requirements
        )

        return FactoryRunExecutionContext(
            projectId = projectId,
            project = project,
            workspaceDir = workspaceDir,
            canResume = canResume,
            run = initialRun,
            requirementsSummary = requirementsSummary,
            featureKeywords = featureKeywords,
            projectContextStr = "${project.name} ${project.description} ${project.requirements}".trim(),
            isCrudDomain = isCrudDomain,
            architectureSummary = architectureSummary,
            knownGoodPatterns = knownGoodPatterns,
            knownFailureAvoidance = knownFailureAvoidance,
            resolvedAndroidApplicationId = AndroidProjectScaffolder.computeApplicationId(project.name)
        )
    }

    internal suspend fun cleanupPreviousFactoryTasks(projectId: Long) {
        val factoryPrefixes = listOf(
            "[FRONTEND]", "[DATABASE]", "[BACKEND]", "[FEATURE]",
            "[QA]", "[SECURITY]", "[DOCS]", "[EXECUTIVE]"
        )
        taskDao.getTasksForProjectSnapshot(projectId).forEach { existingTask ->
            val isFactoryTask = factoryPrefixes.any { existingTask.title.startsWith(it) } ||
                existingTask.notes == "Assigned by GYAMA Planning Agent"
            if (isFactoryTask) {
                taskDao.deleteTask(existingTask)
            }
        }
    }

    suspend fun updateRun(
        ctx: FactoryRunExecutionContext,
        transform: (FactoryProjectRun) -> FactoryProjectRun
    ) {
        val now = System.currentTimeMillis()
        val next = transform(ctx.run).copy(
            updatedAtMillis = now,
            totalDurationMs = (now - ctx.run.startedAtMillis).coerceAtLeast(1L)
        )
        ctx.run = next
        runStore.saveRun(next)
    }

    suspend fun markStage(
        ctx: FactoryRunExecutionContext,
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
        updateRun(ctx) { current ->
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
        ctx: FactoryRunExecutionContext,
        role: FactoryAgentRole,
        outcome: AiRoutingOutcome.Success
    ) {
        val tok = (outcome.response.totalTokens ?: 0).toLong()
        val label = "${outcome.response.providerName} · ${outcome.response.modelId}"
        val ts = System.currentTimeMillis()
        updateRun(ctx) { current ->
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

    suspend fun failRunAndHoldProject(
        ctx: FactoryRunExecutionContext,
        stage: FactoryStage,
        agent: FactoryAgentRole,
        errorMessage: String
    ): FactoryProjectRun {
        val ts = System.currentTimeMillis()
        markStage(ctx, stage, StageStatus.FAILED, agent, errorDetail = errorMessage)
        updateRun(ctx) {
            it.copy(
                status = FactoryRunStatus.FAILED,
                completedAtMillis = ts,
                lastErrorSummary = errorMessage
            )
        }
        projectDao.updateProjectStatusOnly(ctx.project.id, ProjectStatus.ON_HOLD, ts)
        return ctx.run
    }

    suspend fun handleAiFailure(
        ctx: FactoryRunExecutionContext,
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
                ctx = ctx,
                stage = stage,
                status = StageStatus.PAUSED_QUOTA,
                agent = agent,
                errorDetail = "Quota/rate limit reached; paused cleanly for reset. $safeReason"
            )
            updateRun(ctx) {
                it.copy(
                    status = FactoryRunStatus.PAUSED_QUOTA,
                    resumeQuotaResetAtMillis = failure.earliestResetAtMillis ?: (ts + 60_000L),
                    lastErrorSummary = safeReason
                )
            }
            projectDao.updateProjectStatusOnly(ctx.project.id, ProjectStatus.ON_HOLD, ts)
            notificationDao.insert(
                NotificationEntity(
                    titleEn = "Factory Run Paused on Quota",
                    titleMr = "कोटा मर्यादेमुळे प्रोजेक्ट रन तात्पुरता थांबला",
                    messageEn = "\"${ctx.project.name}\" paused at ${stage.titleEn}. Zero paid fallback triggered. Resume available after quota reset.",
                    messageMr = "\"${ctx.project.name}\" ${stage.titleMr} टप्प्यावर सुरक्षितपणे थांबला आहे. सशुल्क वापर टाळला.",
                    createdAt = ts
                )
            )
        } else {
            markStage(
                ctx = ctx,
                stage = stage,
                status = StageStatus.FAILED,
                agent = agent,
                errorDetail = safeReason
            )
            updateRun(ctx) {
                it.copy(
                    status = FactoryRunStatus.FAILED,
                    completedAtMillis = ts,
                    lastErrorSummary = safeReason
                )
            }
            projectDao.updateProjectStatusOnly(ctx.project.id, ProjectStatus.ON_HOLD, ts)
            aiProviderRepository.recordFactoryKnowledge(
                taskType = AiTaskType.PROJECT_PLANNING,
                succeeded = false,
                summary = "${stage.name} failed for ${ctx.project.name}",
                failureReason = safeReason,
                errorCategory = failure.errorKey,
                recoveryAction = "Escalated to Executive AI; no unverified pass allowed",
                recoverySucceeded = false
            )
            notificationDao.insert(
                NotificationEntity(
                    titleEn = "Factory Run Failed",
                    titleMr = "प्रोजेक्ट रन अयशस्वी",
                    messageEn = "\"${ctx.project.name}\" failed at ${stage.titleEn}: $safeReason",
                    messageMr = "\"${ctx.project.name}\" ${stage.titleMr} टप्प्यावर अयशस्वी: $safeReason",
                    createdAt = ts
                )
            )
        }
        return ctx.run
    }

    suspend fun advanceRoomTasks(projectId: Long, prefixes: List<String>, newStatus: TaskStatus) {
        val now = System.currentTimeMillis()
        val tasks = taskDao.getTasksForProjectSnapshot(projectId)
        for (t in tasks) {
            if (prefixes.any { t.title.startsWith(it) } && t.status != newStatus) {
                taskDao.updateTask(t.copy(status = newStatus, updatedAt = now))
            }
        }
    }

    suspend fun handleCancellationInterruption(projectId: Long, runSnapshot: FactoryProjectRun, cancelledByFlag: Boolean) {
        val latestStatus = runStore.getRunSnapshot(projectId)?.status
        if (!cancelledByFlag && latestStatus != FactoryRunStatus.CANCELLED) {
            val ts = System.currentTimeMillis()
            runStore.saveRun(
                runSnapshot.copy(
                    status = FactoryRunStatus.INTERRUPTED,
                    updatedAtMillis = ts,
                    lastErrorSummary = "Run paused/interrupted at stage ${runSnapshot.stages.getOrNull(runSnapshot.currentStageIndex)?.stage?.name}."
                )
            )
        }
    }

    suspend fun handleUnexpectedFailure(ctx: FactoryRunExecutionContext, ex: Exception) {
        val ts = System.currentTimeMillis()
        val safeErr = ApiKeyManager.redactSecrets(ex.message ?: ex::class.java.simpleName)
        runStore.saveRun(
            ctx.run.copy(
                status = FactoryRunStatus.FAILED,
                updatedAtMillis = ts,
                completedAtMillis = ts,
                lastErrorSummary = safeErr
            )
        )
        projectDao.updateProjectStatusOnly(ctx.project.id, ProjectStatus.ON_HOLD, ts)
    }
}
