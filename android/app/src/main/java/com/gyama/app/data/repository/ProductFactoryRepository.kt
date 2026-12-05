package com.gyama.app.data.repository

import com.gyama.app.core.domain.ProjectStatus
import com.gyama.app.core.export.BackupExporter
import com.gyama.app.core.factory.AndroidNativeBuildRunner
import com.gyama.app.core.factory.FactoryCodeRepairEngine
import com.gyama.app.core.factory.FactoryDashboardSummary
import com.gyama.app.core.factory.FactoryProjectRun
import com.gyama.app.core.factory.FactoryRunStatus
import com.gyama.app.core.factory.FactoryRunStore
import com.gyama.app.core.factory.FactoryStage
import com.gyama.app.core.factory.FactoryWorkspaceManager
import com.gyama.app.core.factory.LifecycleHealthCheckResult
import com.gyama.app.core.factory.LifecycleMaintenanceEngine
import com.gyama.app.core.factory.LocalAndroidNativeBuildRunner
import com.gyama.app.core.factory.PortableWebBuildAndTestEngine
import com.gyama.app.core.factory.RuntimeSmokeVerifier
import com.gyama.app.core.factory.SelfAuditEngine
import com.gyama.app.core.factory.StageStatus
import com.gyama.app.core.factory.StaticContractRuntimeSmokeVerifier
import com.gyama.app.core.factory.TargetRuntimePlatform
import com.gyama.app.core.security.ApiKeyManager
import com.gyama.app.data.local.GyamaDatabase
import com.gyama.app.data.local.entity.FounderApprovalEntity
import com.gyama.app.data.local.entity.FounderApprovalStatus
import com.gyama.app.data.local.entity.SelfAuditReportEntity
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap

/**
 * Orchestrates GYAMA's Autonomous 17-Stage Software Development Company & Multi-Agent Pipeline.
 *
 * Guarantees:
 * - Zero Room schema breakages (persists atomic run state in FactoryRunStore alongside Room entities).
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
    private val founderApprovalDao = database.founderApprovalDao()
    private val projectMemoryDao = database.projectMemoryDao()
    private val selfAuditReportDao = database.selfAuditReportDao()
    private val selfAuditEngine = SelfAuditEngine(selfAuditReportDao, database.operationalKnowledgeDao())
    private val lifecycleEngine = LifecycleMaintenanceEngine(projectMemoryDao, workspaceManager)

    private val stateCoordinator = FactoryRunStateCoordinator(
        database = database,
        aiProviderRepository = aiProviderRepository,
        workspaceManager = workspaceManager,
        runStore = runStore
    )
    private val codeGenCoordinator = FactoryCodeGenerationCoordinator(
        aiProviderRepository = aiProviderRepository,
        workspaceManager = workspaceManager,
        stateCoordinator = stateCoordinator,
        assetLoader = assetLoader
    )
    private val stageExecutor = FactoryPipelineStageExecutor(
        database = database,
        aiProviderRepository = aiProviderRepository,
        exporter = exporter,
        workspaceManager = workspaceManager,
        runStore = runStore,
        buildAndTestEngine = buildAndTestEngine,
        repairEngine = repairEngine,
        androidBuildRunner = androidBuildRunner,
        runtimeSmokeVerifier = runtimeSmokeVerifier,
        lifecycleEngine = lifecycleEngine,
        selfAuditEngine = selfAuditEngine,
        stateCoordinator = stateCoordinator,
        codeGenCoordinator = codeGenCoordinator
    )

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
        resumeIfPausedOrInterrupted: Boolean = true,
        requireFounderApproval: Boolean = true
    ): FactoryProjectRun {
        val lock = projectMutexes.computeIfAbsent(projectId) { Mutex() }
        return lock.withLock {
            val project = projectDao.getProjectById(projectId)
                ?: throw IllegalArgumentException("Project $projectId not found.")
            val existing = runStore.getRunSnapshot(projectId)
            if (existing?.status == FactoryRunStatus.RUNNING) {
                return@withLock existing
            }
            if (resumeIfPausedOrInterrupted &&
                existing != null &&
                existing.targetPlatform == targetPlatform &&
                existing.status == FactoryRunStatus.AWAITING_FOUNDER_APPROVAL
            ) {
                val approvals = founderApprovalDao.getApprovalsForProject(projectId)
                val isApprovedOrRevision = approvals.any {
                    it.runId == existing.runId &&
                        (it.status == FounderApprovalStatus.APPROVED.name ||
                            it.status == FounderApprovalStatus.REVISION_REQUESTED.name)
                }
                if (!isApprovedOrRevision) {
                    return@withLock existing
                }
            }
            val now = System.currentTimeMillis()
            val resumable = existing?.takeIf {
                resumeIfPausedOrInterrupted &&
                    it.targetPlatform == targetPlatform && (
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
                // Fresh background run or platform switch: wipe stale workspace & previous factory tasks before queuing.
                workspaceManager.deleteWorkspaceForProject(project.id)
                stateCoordinator.cleanupPreviousFactoryTasks(project.id)
                val workspaceDir = workspaceManager.workspaceDirForProject(project.id, project.name)
                val founderCommand = stateCoordinator.buildFounderCommand(project)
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
                    agentExecutions = FactoryProjectRun.defaultAgents(),
                    requireFounderApproval = requireFounderApproval
                )
            }
            runStore.saveRun(queuedRun)
            queuedRun
        }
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
        requireFounderApproval: Boolean = true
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
        val existingRun = runStore.getRunSnapshot(projectId)
        if (resumeIfPausedOrInterrupted &&
            existingRun != null &&
            existingRun.targetPlatform == targetPlatform &&
            existingRun.status == FactoryRunStatus.AWAITING_FOUNDER_APPROVAL
        ) {
            val approvals = founderApprovalDao.getApprovalsForProject(projectId)
            val isApproved = approvals.any {
                it.runId == existingRun.runId && it.status == FounderApprovalStatus.APPROVED.name
            }
            if (!isApproved) {
                return existingRun
            }
        }
        val ctx = stateCoordinator.prepareExecutionContext(
            projectId = projectId,
            targetPlatform = targetPlatform,
            resumeIfPausedOrInterrupted = resumeIfPausedOrInterrupted,
            requireFounderApproval = requireFounderApproval
        )

        try {
            var stageIdx = if (ctx.canResume) {
                ctx.run.currentStageIndex.coerceIn(0, FactoryStage.entries.lastIndex)
            } else 0

            while (stageIdx < FactoryStage.entries.size) {
                if (cancelFlags[projectId] == true) {
                    cancelRun(projectId)
                    return ctx.run
                }
                val stage = FactoryStage.entries[stageIdx]
                when (val step = stageExecutor.executeStage(ctx, stage, stageIdx)) {
                    is StageStepOutcome.Advance -> stageIdx = step.nextStageIndex
                    is StageStepOutcome.Terminate -> return step.run
                }
            }
        } catch (ce: CancellationException) {
            stateCoordinator.handleCancellationInterruption(
                projectId = projectId,
                runSnapshot = ctx.run,
                cancelledByFlag = cancelFlags[projectId] == true
            )
            throw ce
        } catch (ex: Exception) {
            stateCoordinator.handleUnexpectedFailure(ctx, ex)
        }
        return ctx.run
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
