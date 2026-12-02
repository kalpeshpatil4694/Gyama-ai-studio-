package com.gyama.app.data.repository

import com.gyama.app.core.domain.InputValidator
import com.gyama.app.core.domain.ProjectPriority
import com.gyama.app.core.domain.ProjectProgressCalculator
import com.gyama.app.core.domain.ProjectStatus
import com.gyama.app.core.domain.TaskStatus
import com.gyama.app.core.export.BackupExporter
import com.gyama.app.data.local.GyamaDatabase
import com.gyama.app.data.local.entity.DeliverableFileEntity
import com.gyama.app.data.local.entity.NotificationEntity
import com.gyama.app.data.local.entity.ProjectEntity
import com.gyama.app.data.local.entity.TaskEntity
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine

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
        recalculateProjectStatus(project)
    }

    suspend fun updateTaskStatus(project: ProjectEntity, task: TaskEntity, newStatus: TaskStatus) {
        val now = System.currentTimeMillis()
        taskDao.updateTask(task.copy(status = newStatus, updatedAt = now))
        recalculateProjectStatus(project)
        if (newStatus == TaskStatus.DONE) {
            notificationDao.insert(
                NotificationEntity(
                    titleEn = "Task Completed",
                    titleMr = "कार्य पूर्ण झाले",
                    messageEn = "\"${task.title}\" marked done in ${project.name}.",
                    messageMr = "${project.name} मधील \"${task.title}\" पूर्ण म्हणून नोंदवले गेले.",
                    createdAt = now
                )
            )
        }
    }

    suspend fun deleteTask(project: ProjectEntity, task: TaskEntity) {
        taskDao.deleteTask(task)
        recalculateProjectStatus(project)
    }

    private suspend fun recalculateProjectStatus(project: ProjectEntity) {
        val tasks = taskDao.getTasksForProjectSnapshot(project.id)
        val derived = ProjectProgressCalculator.deriveProjectStatus(
            project.status,
            tasks.map { it.status }
        )
        projectDao.updateProject(
            project.copy(
                status = derived,
                updatedAt = System.currentTimeMillis()
            )
        )
    }

    data class ExportOutcome(
        val deliverable: DeliverableFileEntity,
        val savedToDownloads: Boolean
    )

    suspend fun exportFullBackup(): ExportOutcome {
        val projects = projectDao.getAllProjectsSnapshot()
        val tasks = taskDao.getAllTasksSnapshot()
        val result = exporter.exportFullBackupJson(projects, tasks)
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
                titleEn = "Local Backup Exported",
                titleMr = "लोकल बॅकअप तयार झाला",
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

    suspend fun exportProjectSpec(project: ProjectEntity): ExportOutcome {
        val tasks = taskDao.getTasksForProjectSnapshot(project.id)
        val result = exporter.exportProjectMarkdown(project, tasks)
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
