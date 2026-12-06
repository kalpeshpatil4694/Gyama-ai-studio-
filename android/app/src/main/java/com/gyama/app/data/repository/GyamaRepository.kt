package com.gyama.app.data.repository

import com.gyama.app.core.domain.InputValidator
import com.gyama.app.core.domain.ProjectPriority
import com.gyama.app.core.domain.ProjectProgressCalculator
import com.gyama.app.core.domain.ProjectStatus
import com.gyama.app.core.domain.TaskStatus
import com.gyama.app.core.device.ResourceEnvironmentSnapshot
import com.gyama.app.core.export.BackupExporter
import com.gyama.app.core.future.CustomResourceDraft
import com.gyama.app.core.future.CustomResourceValidator
import com.gyama.app.core.future.FreeResourceCatalog
import com.gyama.app.core.future.GeneralResourceHealthService
import com.gyama.app.core.future.ResourceHealthRefreshReport
import com.gyama.app.core.security.ApiKeyManager
import com.gyama.app.data.local.GyamaDatabase
import com.gyama.app.data.local.entity.DeliverableFileEntity
import com.gyama.app.data.local.entity.FounderApprovalEntity
import com.gyama.app.data.local.entity.GeneralResourceState
import com.gyama.app.data.local.entity.NotificationEntity
import com.gyama.app.data.local.entity.ProjectEntity
import com.gyama.app.data.local.entity.ProjectMemoryEntity
import com.gyama.app.data.local.entity.ResourceConnectionState
import com.gyama.app.data.local.entity.ResourceRegisterEntity
import com.gyama.app.data.local.entity.ResourceTierPolicy
import com.gyama.app.data.local.entity.ResourceVerificationStatus
import com.gyama.app.data.local.entity.SelfAuditReportEntity
import com.gyama.app.data.local.entity.TaskEntity
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import java.util.UUID

data class ProjectWithStats(
    val project: ProjectEntity,
    val tasks: List<TaskEntity>,
    val completedCount: Int,
    val totalCount: Int,
    val completionPercent: Int
)

class GyamaRepository(
    private val database: GyamaDatabase,
    private val exporter: BackupExporter
) {
    private val projectDao = database.projectDao()
    private val taskDao = database.taskDao()
    private val notificationDao = database.notificationDao()
    private val deliverableDao = database.deliverableDao()
    private val resourceRegisterDao = database.resourceRegisterDao()
    private val projectMemoryDao = database.projectMemoryDao()
    private val founderApprovalDao = database.founderApprovalDao()
    private val selfAuditReportDao = database.selfAuditReportDao()

    fun observeProjectsWithStats(): Flow<List<ProjectWithStats>> =
        combine(
            projectDao.observeAllProjects(),
            taskDao.observeAllTasks()
        ) { projects, tasks ->
            val tasksByProject = tasks.groupBy { it.projectId }
            projects.map { project ->
                val projectTasks = tasksByProject[project.id].orEmpty()
                val completed = projectTasks.count { it.status == TaskStatus.DONE }
                val percent = ProjectProgressCalculator.calculateCompletionPercent(
                    projectTasks.map { it.status }
                )
                ProjectWithStats(
                    project = project,
                    tasks = projectTasks,
                    completedCount = completed,
                    totalCount = projectTasks.size,
                    completionPercent = percent
                )
            }
        }

    fun observeNotifications(): Flow<List<NotificationEntity>> =
        notificationDao.observeNotifications()

    fun observeDeliverables(): Flow<List<DeliverableFileEntity>> =
        deliverableDao.observeDeliverables()

    fun observeResourceRegisters(): Flow<List<ResourceRegisterEntity>> =
        resourceRegisterDao.observeAllResources()

    fun observeProjectMemories(): Flow<List<ProjectMemoryEntity>> =
        projectMemoryDao.observeAllMemories()

    fun observeFounderApprovals(): Flow<List<FounderApprovalEntity>> =
        founderApprovalDao.observeAllApprovals()

    fun observeSelfAuditReports(): Flow<List<SelfAuditReportEntity>> =
        selfAuditReportDao.observeReports()

    suspend fun seedResourceCatalogIfNeeded(apiKeyManager: ApiKeyManager? = null) {
        FreeResourceCatalog.seedIfNeeded(resourceRegisterDao, apiKeyManager)
    }

    suspend fun refreshResourceCatalog(apiKeyManager: ApiKeyManager, probeRemote: Boolean = false) {
        FreeResourceCatalog.refreshCatalogStatuses(
            dao = resourceRegisterDao,
            apiKeyManager = apiKeyManager,
            probeRemoteReachability = probeRemote
        )
    }

    fun observeCustomResources(): Flow<List<ResourceRegisterEntity>> =
        resourceRegisterDao.observeCustomResources()

    /**
     * Batch 2B: general resource health refresh. Uses only locally measured state and never
     * performs network calls, so it can never consume a free quota. AI provider refresh is
     * intentionally not touched here.
     */
    suspend fun refreshGeneralResourceHealth(
        environment: ResourceEnvironmentSnapshot,
        apiKeyManager: ApiKeyManager? = null
    ): ResourceHealthRefreshReport = GeneralResourceHealthService.refresh(
        dao = resourceRegisterDao,
        environment = environment,
        apiKeyManager = apiKeyManager
    )

    suspend fun createCustomResource(draft: CustomResourceDraft, now: Long = System.currentTimeMillis()): Result<String> {
        val validation = CustomResourceValidator.validate(draft)
        if (!validation.isValid) {
            return Result.failure(IllegalArgumentException(validation.error?.name ?: "INVALID_RESOURCE"))
        }
        val id = "custom_" + UUID.randomUUID().toString().take(18)
        val entity = draft.toEntity(id = id, createdAt = now, updatedAt = now)
        return runCatching {
            resourceRegisterDao.insertCustomResource(entity)
            id
        }
    }

    suspend fun updateCustomResource(draft: CustomResourceDraft, now: Long = System.currentTimeMillis()): Result<Unit> {
        val existingId = draft.id
            ?: return Result.failure(IllegalArgumentException("MISSING_RESOURCE_ID"))
        val validation = CustomResourceValidator.validate(draft)
        if (!validation.isValid) {
            return Result.failure(IllegalArgumentException(validation.error?.name ?: "INVALID_RESOURCE"))
        }
        val existing = resourceRegisterDao.getCustomResourceById(existingId)
            ?: return Result.failure(IllegalArgumentException("CUSTOM_RESOURCE_NOT_FOUND"))
        val updated = draft.toEntity(
            id = existing.id,
            createdAt = existing.createdAt,
            updatedAt = now
        ).copy(
            // Preserve measured verification history; an edit never upgrades verification.
            verificationStatus = existing.verificationStatus,
            isVerified = existing.isVerified,
            lastVerifiedAt = existing.lastVerifiedAt,
            lastHealthCheckAt = existing.lastHealthCheckAt
        )
        return runCatching { resourceRegisterDao.updateCustomResource(updated) }
    }

    suspend fun deleteCustomResource(id: String): Result<Unit> = runCatching {
        val deleted = resourceRegisterDao.deleteCustomResource(id)
        if (deleted <= 0) throw IllegalArgumentException("CUSTOM_RESOURCE_NOT_FOUND")
    }

    private fun CustomResourceDraft.toEntity(
        id: String,
        createdAt: Long,
        updatedAt: Long
    ): ResourceRegisterEntity = ResourceRegisterEntity(
        id = id,
        category = category,
        providerName = name.trim(),
        serviceType = serviceType.trim(),
        tierPolicy = ResourceTierPolicy.FREE_TIER.name,
        status = ResourceConnectionState.NOT_CONNECTED.name,
        endpointUrl = endpointUrl.trim(),
        freeLimitSummary = freeTierConditions.trim(),
        lastCheckedAt = null,
        state = GeneralResourceState.UNKNOWN.name,
        verificationStatus = ResourceVerificationStatus.UNVERIFIED.name,
        isVerified = false,
        lastVerifiedAt = null,
        lastHealthCheckAt = null,
        expiresAt = expiresAt,
        quotaLimit = quotaLimit,
        quotaRemaining = quotaRemaining,
        quotaResetAt = quotaResetAt,
        capacitySummary = "",
        usageSummary = notes.trim(),
        lastError = null,
        freeTierConditions = freeTierConditions.trim(),
        capabilitiesCsv = capabilities.joinToString(",") { it.trim() }.trim(','),
        platformScope = platformScope,
        isCustom = true,
        createdAt = createdAt,
        updatedAt = updatedAt
    )

    suspend fun createProject(
        name: String,
        description: String,
        requirements: String,
        priority: ProjectPriority
    ): Long {
        val now = System.currentTimeMillis()
        val cleanName = InputValidator.sanitizeText(name)
        val cleanDesc = InputValidator.sanitizeText(description)
        val cleanReq = InputValidator.sanitizeText(requirements)

        val id = projectDao.insertProject(
            ProjectEntity(
                name = cleanName,
                description = cleanDesc,
                requirements = cleanReq,
                status = ProjectStatus.PLANNING,
                priority = priority,
                createdAt = now,
                updatedAt = now
            )
        )
        notificationDao.insert(
            NotificationEntity(
                titleEn = "Project Created",
                titleMr = "नवीन प्रोजेक्ट तयार झाला",
                messageEn = "\"$cleanName\" was saved locally.",
                messageMr = "\"$cleanName\" डिव्हाइसवर सुरक्षित केला गेला आहे.",
                createdAt = now
            )
        )
        return id
    }

    suspend fun updateProject(project: ProjectEntity) {
        val updated = project.copy(
            name = InputValidator.sanitizeText(project.name),
            description = InputValidator.sanitizeText(project.description),
            requirements = InputValidator.sanitizeText(project.requirements),
            updatedAt = System.currentTimeMillis()
        )
        projectDao.updateProject(updated)
    }

    suspend fun deleteProject(project: ProjectEntity) {
        projectDao.deleteProject(project)
        notificationDao.insert(
            NotificationEntity(
                titleEn = "Project Deleted",
                titleMr = "प्रोजेक्ट काढला गेला",
                messageEn = "\"${project.name}\" and its tasks were removed.",
                messageMr = "\"${project.name}\" आणि त्याची कार्ये काढून टाकली गेली.",
                createdAt = System.currentTimeMillis()
            )
        )
    }

    suspend fun addTask(project: ProjectEntity, title: String, notes: String = "") {
        val now = System.currentTimeMillis()
        val cleanTitle = InputValidator.sanitizeText(title)
        taskDao.insertTask(
            TaskEntity(
                projectId = project.id,
                title = cleanTitle,
                notes = InputValidator.sanitizeText(notes),
                status = TaskStatus.TODO,
                createdAt = now,
                updatedAt = now
            )
        )
        recalculateProjectStatus(project.id)
    }

    suspend fun updateTaskStatus(project: ProjectEntity, task: TaskEntity, newStatus: TaskStatus) {
        val now = System.currentTimeMillis()
        val persistedTask = taskDao.getTaskById(task.id) ?: task
        val previousStatus = persistedTask.status
        if (previousStatus == newStatus) {
            // Avoid redundant updates and duplicate completion notifications.
            return
        }
        taskDao.updateTask(persistedTask.copy(status = newStatus, updatedAt = now))
        val freshProject = recalculateProjectStatus(project.id)
        if (previousStatus != TaskStatus.DONE && newStatus == TaskStatus.DONE) {
            val projectName = freshProject?.name ?: project.name
            notificationDao.insert(
                NotificationEntity(
                    titleEn = "Task Completed",
                    titleMr = "कार्य पूर्ण झाले",
                    messageEn = "\"${persistedTask.title}\" marked done in $projectName.",
                    messageMr = "$projectName मधील \"${persistedTask.title}\" पूर्ण म्हणून नोंदवले गेले.",
                    createdAt = now
                )
            )
        }
    }

    suspend fun deleteTask(project: ProjectEntity, task: TaskEntity) {
        taskDao.deleteTask(task)
        recalculateProjectStatus(project.id)
    }

    private suspend fun recalculateProjectStatus(projectId: Long): ProjectEntity? {
        val currentProject = projectDao.getProjectById(projectId) ?: return null
        val tasks = taskDao.getTasksForProjectSnapshot(projectId)
        val derived = ProjectProgressCalculator.deriveProjectStatus(
            currentProject.status,
            tasks.map { it.status }
        )
        val now = System.currentTimeMillis()
        // Targeted column update prevents overwriting concurrent edits to name/description/requirements.
        projectDao.updateProjectStatusOnly(
            id = projectId,
            status = derived,
            updatedAt = now
        )
        return currentProject.copy(status = derived, updatedAt = now)
    }

    data class ExportOutcome(
        val deliverable: DeliverableFileEntity,
        val savedToDownloads: Boolean
    )

    suspend fun exportProjectsAndTasksBackup(): ExportOutcome {
        val projects = projectDao.getAllProjectsSnapshot()
        val tasks = taskDao.getAllTasksSnapshot()
        val result = exporter.exportProjectsAndTasksBackupJson(projects, tasks)
        val entity = DeliverableFileEntity(
            projectId = null,
            fileName = result.fileName,
            filePath = result.absolutePath,
            format = result.format,
            sizeBytes = result.sizeBytes
        )
        val id = deliverableDao.insert(entity)
        notificationDao.insert(
            NotificationEntity(
                titleEn = "Projects & Tasks Backup Exported",
                titleMr = "प्रोजेक्ट्स व कार्ये बॅकअप तयार झाला",
                messageEn = if (result.savedToDownloads) {
                    "Saved ${result.fileName} to Downloads/GYAMA (Projects & Tasks only; API keys excluded)."
                } else {
                    "Saved ${result.fileName} to local app storage (Projects & Tasks only; API keys excluded)."
                },
                messageMr = if (result.savedToDownloads) {
                    "${result.fileName} Downloads/GYAMA मध्ये जतन झाली आहे (फक्त प्रोजेक्ट्स व कार्ये; API Keys वगळल्या)."
                } else {
                    "${result.fileName} स्थानिक स्टोरेजमध्ये जतन झाली आहे (फक्त प्रोजेक्ट्स व कार्ये; API Keys वगळल्या)."
                }
            )
        )
        return ExportOutcome(
            deliverable = entity.copy(id = id),
            savedToDownloads = result.savedToDownloads
        )
    }

    /** Backwards-compatible alias used by scheduled local backup worker. */
    suspend fun exportFullBackup(): ExportOutcome = exportProjectsAndTasksBackup()

    suspend fun exportProjectSpec(project: ProjectEntity): ExportOutcome {
        val latestProject = projectDao.getProjectById(project.id) ?: project
        val tasks = taskDao.getTasksForProjectSnapshot(latestProject.id)
        val result = exporter.exportProjectMarkdown(latestProject, tasks)
        val entity = DeliverableFileEntity(
            projectId = project.id,
            fileName = result.fileName,
            filePath = result.absolutePath,
            format = result.format,
            sizeBytes = result.sizeBytes
        )
        val id = deliverableDao.insert(entity)
        notificationDao.insert(
            NotificationEntity(
                titleEn = "Project Spec Exported",
                titleMr = "प्रोजेक्ट स्पेक एक्सपोर्ट झाला",
                messageEn = if (result.savedToDownloads) {
                    "Saved ${result.fileName} to Downloads/GYAMA."
                } else {
                    "Saved ${result.fileName} to local app storage."
                },
                messageMr = if (result.savedToDownloads) {
                    "${result.fileName} Downloads/GYAMA मध्ये जतन झाली आहे."
                } else {
                    "${result.fileName} स्थानिक स्टोरेजमध्ये जतन झाली आहे."
                }
            )
        )
        return ExportOutcome(
            deliverable = entity.copy(id = id),
            savedToDownloads = result.savedToDownloads
        )
    }

    suspend fun deleteDeliverable(file: DeliverableFileEntity) {
        exporter.deleteExportedFile(file.filePath)
        deliverableDao.delete(file)
    }

    suspend fun markAllNotificationsRead() = notificationDao.markAllRead()

    suspend fun clearAllNotifications() = notificationDao.clearAll()

    suspend fun clearAllLocalProjects() {
        projectDao.deleteAllProjects()
    }
}
