package com.gyama.app.ui.viewmodel

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import androidx.lifecycle.viewModelScope
import com.gyama.app.core.domain.AppLanguage
import com.gyama.app.core.domain.InputValidator
import com.gyama.app.core.domain.ProjectPriority
import com.gyama.app.core.domain.ProjectStatus
import com.gyama.app.core.domain.TaskStatus
import com.gyama.app.core.factory.CloudBuildDelegationEngine
import com.gyama.app.core.factory.CloudBuildDispatchResult
import com.gyama.app.core.factory.FactoryDashboardSummary
import com.gyama.app.core.factory.FactoryProjectRun
import com.gyama.app.core.factory.FactoryRunStatus
import com.gyama.app.core.factory.LifecycleHealthCheckResult
import com.gyama.app.core.factory.TargetRuntimePlatform
import com.gyama.app.core.device.GeneralResourceEnvironmentProbe
import com.gyama.app.core.device.ResourceEnvironmentSnapshot
import com.gyama.app.core.future.CustomResourceDraft
import com.gyama.app.core.future.ExpansionModuleInfo
import com.gyama.app.core.future.FreeResourceCatalog
import com.gyama.app.core.future.OfflineExpansionRegistry
import com.gyama.app.core.future.ResourceHealthRefreshReport
import com.gyama.app.core.security.ApiKeyManager
import com.gyama.app.data.local.entity.DeliverableFileEntity
import com.gyama.app.data.local.entity.FounderApprovalEntity
import com.gyama.app.data.local.entity.FounderApprovalStatus
import com.gyama.app.data.local.entity.NotificationEntity
import com.gyama.app.data.local.entity.ProjectEntity
import com.gyama.app.data.local.entity.ProjectMemoryEntity
import com.gyama.app.data.local.entity.ResourceRegisterEntity
import com.gyama.app.data.local.entity.SelfAuditReportEntity
import com.gyama.app.data.local.entity.TaskEntity
import com.gyama.app.data.repository.GyamaRepository
import com.gyama.app.data.repository.ProductFactoryRepository
import com.gyama.app.data.repository.ProjectWithStats
import com.gyama.app.data.repository.SettingsRepository
import com.gyama.app.data.repository.UserSettings
import com.gyama.app.worker.FactoryWorkScheduler
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

sealed interface ExportFeedbackState {
    data object Idle : ExportFeedbackState
    data object Exporting : ExportFeedbackState
    data class Success(
        val deliverable: DeliverableFileEntity,
        val savedToDownloads: Boolean
    ) : ExportFeedbackState
    data class Error(val messageKey: String) : ExportFeedbackState
}

data class LocalDraftNote(
    val id: Long,
    val content: String,
    val createdAt: Long
)

data class GyamaUiState(
    val isLoading: Boolean = true,
    val settings: UserSettings = UserSettings(),
    val projects: List<ProjectWithStats> = emptyList(),
    val filteredProjects: List<ProjectWithStats> = emptyList(),
    val notifications: List<NotificationEntity> = emptyList(),
    val deliverables: List<DeliverableFileEntity> = emptyList(),
    val plannedAgents: List<ExpansionModuleInfo> = emptyList(),
    val localAssistantNotes: List<LocalDraftNote> = emptyList(),
    val factoryRuns: Map<Long, FactoryProjectRun> = emptyMap(),
    val factoryDashboard: FactoryDashboardSummary = FactoryDashboardSummary(),
    val activeFactoryProjectIds: Set<Long> = emptySet(),
    val resourceRegisters: List<ResourceRegisterEntity> = emptyList(),
    val projectMemories: List<ProjectMemoryEntity> = emptyList(),
    val founderApprovals: List<FounderApprovalEntity> = emptyList(),
    val selfAuditReports: List<SelfAuditReportEntity> = emptyList(),
    val hasGitHubActionsPat: Boolean = false,
    val lastCloudBuildResult: CloudBuildDispatchResult? = null,
    val lastLifecycleHealthResult: LifecycleHealthCheckResult? = null,
    val searchQuery: String = "",
    val statusFilter: ProjectStatus? = null,
    val feedbackMessageKey: String? = null,
    val errorMessageKey: String? = null
)

class GyamaViewModel(
    private val repository: GyamaRepository,
    private val settingsRepository: SettingsRepository,
    private val expansionRegistry: OfflineExpansionRegistry,
    private val productFactoryRepository: ProductFactoryRepository? = null,
    private val factoryWorkScheduler: FactoryWorkScheduler? = null,
    private val ioDispatcher: CoroutineDispatcher = Dispatchers.IO,
    private val apiKeyManager: ApiKeyManager? = null,
    private val environmentProbe: GeneralResourceEnvironmentProbe? = null
) : ViewModel() {

    private val _searchQuery = MutableStateFlow("")
    private val _statusFilter = MutableStateFlow<ProjectStatus?>(null)
    private val _localNotes = MutableStateFlow<List<LocalDraftNote>>(emptyList())
    private val _feedback = MutableStateFlow<String?>(null)
    private val _error = MutableStateFlow<String?>(null)
    private val _activeFactoryProjects = MutableStateFlow<Set<Long>>(emptySet())
    private val _cloudBuildResult = MutableStateFlow<CloudBuildDispatchResult?>(null)
    private val _healthCheckResult = MutableStateFlow<LifecycleHealthCheckResult?>(null)
    private val _patConfiguredVersion = MutableStateFlow(0)
    private val _exportState = MutableStateFlow<ExportFeedbackState>(ExportFeedbackState.Idle)
    val exportState: StateFlow<ExportFeedbackState> = _exportState.asStateFlow()

    // Batch 2B: measured device environment (hardware, tools, delivery capabilities).
    private val _environmentSnapshot = MutableStateFlow<ResourceEnvironmentSnapshot?>(null)
    val environmentSnapshot: StateFlow<ResourceEnvironmentSnapshot?> = _environmentSnapshot.asStateFlow()
    private val _generalResourceReport = MutableStateFlow<ResourceHealthRefreshReport?>(null)
    val generalResourceReport: StateFlow<ResourceHealthRefreshReport?> = _generalResourceReport.asStateFlow()
    private val _customResourceMessage = MutableStateFlow<String?>(null)
    val customResourceMessage: StateFlow<String?> = _customResourceMessage.asStateFlow()

    private val cloudBuildEngine: CloudBuildDelegationEngine? = apiKeyManager?.let { CloudBuildDelegationEngine(it) }

    init {
        viewModelScope.launch(ioDispatcher) {
            runCatching { repository.seedResourceCatalogIfNeeded(apiKeyManager) }
            environmentProbe?.let { probe ->
                val snapshot = runCatching { probe.capture() }.getOrNull()
                if (snapshot != null) {
                    _environmentSnapshot.value = snapshot
                    runCatching { repository.refreshGeneralResourceHealth(snapshot, apiKeyManager) }
                }
            }
        }
    }

    /** Re-reads measured hardware/tool state without touching the network. */
    fun refreshDeviceProfile() {
        val probe = environmentProbe ?: return
        safeLaunch {
            val snapshot = withContext(ioDispatcher) { probe.capture() }
            _environmentSnapshot.value = snapshot
            _generalResourceReport.value = withContext(ioDispatcher) {
                repository.refreshGeneralResourceHealth(snapshot, apiKeyManager)
            }
        }
    }

    fun addCustomResource(draft: CustomResourceDraft, onResult: (Boolean) -> Unit = {}) {
        safeLaunch(errorKey = "operation_failed") {
            val result = withContext(ioDispatcher) { repository.createCustomResource(draft) }
            if (result.isSuccess) {
                _customResourceMessage.value = "Custom resource added"
                onResult(true)
            } else {
                _customResourceMessage.value = "Custom resource rejected: ${result.exceptionOrNull()?.message}"
                onResult(false)
            }
        }
    }

    fun editCustomResource(draft: CustomResourceDraft, onResult: (Boolean) -> Unit = {}) {
        safeLaunch(errorKey = "operation_failed") {
            val result = withContext(ioDispatcher) { repository.updateCustomResource(draft) }
            if (result.isSuccess) {
                _customResourceMessage.value = "Custom resource updated"
                onResult(true)
            } else {
                _customResourceMessage.value = "Custom resource update rejected: ${result.exceptionOrNull()?.message}"
                onResult(false)
            }
        }
    }

    fun removeCustomResource(id: String) {
        safeLaunch(errorKey = "operation_failed") {
            val result = withContext(ioDispatcher) { repository.deleteCustomResource(id) }
            _customResourceMessage.value = if (result.isSuccess) {
                "Custom resource deleted"
            } else {
                "Custom resource delete failed: ${result.exceptionOrNull()?.message}"
            }
        }
    }

    private val filterFlow = combine(_searchQuery, _statusFilter, _localNotes, _feedback, _error) { q, f, notes, fb, err ->
        FilterAndTransient(q, f, notes, fb, err)
    }

    private val factoryRunsFlow: Flow<Map<Long, FactoryProjectRun>> =
        productFactoryRepository?.observeAllRuns() ?: flowOf(emptyMap())

    private val factorySummaryFlow: Flow<FactoryDashboardSummary> =
        productFactoryRepository?.observeDashboardSummary() ?: flowOf(FactoryDashboardSummary())

    private val factoryCompositeFlow = combine(
        factoryRunsFlow,
        factorySummaryFlow,
        _activeFactoryProjects
    ) { runs, summary, activeIds ->
        Triple(runs, summary, activeIds)
    }

    private val enterpriseRoomFlow = combine(
        repository.observeResourceRegisters(),
        repository.observeProjectMemories(),
        repository.observeFounderApprovals(),
        repository.observeSelfAuditReports()
    ) { resources, memories, approvals, audits ->
        EnterpriseQuad(resources, memories, approvals, audits)
    }

    private val enterpriseOpsFlow = combine(
        _cloudBuildResult,
        _healthCheckResult,
        _patConfiguredVersion
    ) { cloud, health, patVer ->
        Triple(cloud, health, patVer)
    }

    val uiState: StateFlow<GyamaUiState> = combine(
        combine(
            settingsRepository.settingsFlow,
            repository.observeProjectsWithStats(),
            repository.observeNotifications(),
            repository.observeDeliverables()
        ) { s, p, n, d -> Quad(s, p, n, d) },
        filterFlow,
        factoryCompositeFlow,
        enterpriseRoomFlow,
        enterpriseOpsFlow
    ) { core, transient, factoryData, entRoom, entOps ->
        val filtered = core.projects.filter { item ->
            val matchesQuery = transient.query.isBlank() ||
                item.project.name.contains(transient.query, ignoreCase = true) ||
                item.project.description.contains(transient.query, ignoreCase = true) ||
                item.project.requirements.contains(transient.query, ignoreCase = true)
            val matchesStatus = transient.statusFilter == null || item.project.status == transient.statusFilter
            matchesQuery && matchesStatus
        }

        val persistentActiveIds = factoryData.first
            .filterValues { it.status == FactoryRunStatus.RUNNING || it.status == FactoryRunStatus.QUEUED }
            .keys
        val hasGhPat = (entOps.third >= 0) && (cloudBuildEngine?.hasConfiguredToken() == true)
        GyamaUiState(
            isLoading = false,
            settings = core.settings,
            projects = core.projects,
            filteredProjects = filtered,
            notifications = core.notifications,
            deliverables = core.deliverables,
            plannedAgents = expansionRegistry.listPlannedAgents(),
            localAssistantNotes = transient.notes,
            factoryRuns = factoryData.first,
            factoryDashboard = factoryData.second,
            activeFactoryProjectIds = factoryData.third + persistentActiveIds,
            resourceRegisters = entRoom.resources,
            projectMemories = entRoom.memories,
            founderApprovals = entRoom.approvals,
            selfAuditReports = entRoom.audits,
            hasGitHubActionsPat = hasGhPat,
            lastCloudBuildResult = entOps.first,
            lastLifecycleHealthResult = entOps.second,
            searchQuery = transient.query,
            statusFilter = transient.statusFilter,
            feedbackMessageKey = transient.feedback,
            errorMessageKey = transient.error
        )
    }.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5_000),
        initialValue = GyamaUiState(
            isLoading = true,
            plannedAgents = expansionRegistry.listPlannedAgents()
        )
    )

    private fun safeLaunch(
        errorKey: String = "operation_failed",
        block: suspend () -> Unit
    ) {
        viewModelScope.launch {
            try {
                block()
            } catch (ce: CancellationException) {
                throw ce
            } catch (_: Exception) {
                _error.value = errorKey
            }
        }
    }

    fun updateSearchQuery(query: String) {
        _searchQuery.value = query
    }

    fun updateStatusFilter(status: ProjectStatus?) {
        _statusFilter.value = status
    }

    fun clearMessages() {
        _feedback.value = null
        _error.value = null
    }

    fun createProject(
        name: String,
        description: String,
        requirements: String,
        priority: ProjectPriority,
        onCreated: (Long) -> Unit
    ) {
        val validation = InputValidator.validateProject(name, description, requirements)
        if (!validation.isValid) {
            _error.value = validation.errorKey
            return
        }
        safeLaunch(errorKey = "operation_failed") {
            _error.value = null
            val newId = repository.createProject(name, description, requirements, priority)
            onCreated(newId)
        }
    }

    fun updateProject(project: ProjectEntity, onDone: () -> Unit = {}) {
        val validation = InputValidator.validateProject(project.name, project.description, project.requirements)
        if (!validation.isValid) {
            _error.value = validation.errorKey
            return
        }
        safeLaunch(errorKey = "operation_failed") {
            _error.value = null
            repository.updateProject(project)
            onDone()
        }
    }

    fun deleteProject(project: ProjectEntity, onDeleted: () -> Unit = {}) {
        safeLaunch(errorKey = "operation_failed") {
            factoryWorkScheduler?.cancelFactoryRun(project.id)
            repository.deleteProject(project)
            withContext(Dispatchers.IO) {
                productFactoryRepository?.deleteRunAndWorkspace(project.id)
            }
            onDeleted()
        }
    }

    fun addTask(project: ProjectEntity, title: String) {
        val validation = InputValidator.validateTaskTitle(title)
        if (!validation.isValid) {
            _error.value = validation.errorKey
            return
        }
        safeLaunch(errorKey = "operation_failed") {
            _error.value = null
            repository.addTask(project, title)
        }
    }

    fun updateTaskStatus(project: ProjectEntity, task: TaskEntity, status: TaskStatus) {
        safeLaunch(errorKey = "operation_failed") {
            repository.updateTaskStatus(project, task, status)
        }
    }

    fun deleteTask(project: ProjectEntity, task: TaskEntity) {
        safeLaunch(errorKey = "operation_failed") {
            repository.deleteTask(project, task)
        }
    }

    fun saveLocalAssistantNote(text: String) {
        val clean = InputValidator.sanitizeText(text)
        if (clean.isEmpty()) return
        val note = LocalDraftNote(
            id = System.currentTimeMillis(),
            content = clean,
            createdAt = System.currentTimeMillis()
        )
        _localNotes.value = _localNotes.value + note
        _feedback.value = "ai_note_saved_notice"
    }

    fun exportFullJsonBackup() {
        if (_exportState.value is ExportFeedbackState.Exporting) return
        viewModelScope.launch {
            _exportState.value = ExportFeedbackState.Exporting
            try {
                val outcome = withContext(Dispatchers.IO) {
                    repository.exportProjectsAndTasksBackup()
                }
                _exportState.value = ExportFeedbackState.Success(
                    deliverable = outcome.deliverable,
                    savedToDownloads = outcome.savedToDownloads
                )
            } catch (ce: CancellationException) {
                _exportState.value = ExportFeedbackState.Idle
                throw ce
            } catch (_: Exception) {
                _exportState.value = ExportFeedbackState.Error("export_failed")
            }
        }
    }

    fun exportProjectMarkdown(project: ProjectEntity) {
        if (_exportState.value is ExportFeedbackState.Exporting) return
        viewModelScope.launch {
            _exportState.value = ExportFeedbackState.Exporting
            try {
                val outcome = withContext(Dispatchers.IO) {
                    repository.exportProjectSpec(project)
                }
                _exportState.value = ExportFeedbackState.Success(
                    deliverable = outcome.deliverable,
                    savedToDownloads = outcome.savedToDownloads
                )
            } catch (ce: CancellationException) {
                _exportState.value = ExportFeedbackState.Idle
                throw ce
            } catch (_: Exception) {
                _exportState.value = ExportFeedbackState.Error("export_failed")
            }
        }
    }

    fun reportFileActionError(messageKey: String) {
        _exportState.value = ExportFeedbackState.Error(messageKey)
    }

    fun clearExportState() {
        _exportState.value = ExportFeedbackState.Idle
    }

    fun deleteDeliverable(file: DeliverableFileEntity) {
        safeLaunch(errorKey = "operation_failed") {
            repository.deleteDeliverable(file)
        }
    }

    fun markAllNotificationsRead() {
        safeLaunch { repository.markAllNotificationsRead() }
    }

    fun clearAllNotifications() {
        safeLaunch { repository.clearAllNotifications() }
    }

    fun setLanguage(language: AppLanguage) {
        safeLaunch { settingsRepository.setLanguage(language) }
    }

    fun setDarkTheme(enabled: Boolean) {
        safeLaunch { settingsRepository.setDarkTheme(enabled) }
    }

    fun startAutonomousFactory(
        projectId: Long,
        targetPlatform: TargetRuntimePlatform = TargetRuntimePlatform.PORTABLE_WEB_APP,
        resume: Boolean = true,
        requireFounderApproval: Boolean = true
    ) {
        val factoryRepo = productFactoryRepository ?: return
        val existing = factoryRepo.getRunSnapshot(projectId)
        val existingStatus = existing?.status
        if (projectId in _activeFactoryProjects.value ||
            existingStatus == FactoryRunStatus.RUNNING ||
            existingStatus == FactoryRunStatus.QUEUED
        ) {
            return
        }
        val effectiveRequireApproval = if (resume && existing != null && existing.targetPlatform == targetPlatform) {
            existing.requireFounderApproval
        } else {
            requireFounderApproval
        }

        val scheduler = factoryWorkScheduler
        if (scheduler != null) {
            viewModelScope.launch {
                _activeFactoryProjects.value = _activeFactoryProjects.value + projectId
                try {
                    withContext(ioDispatcher) {
                        val prepared = factoryRepo.prepareRunForBackgroundQueue(
                            projectId = projectId,
                            targetPlatform = targetPlatform,
                            resumeIfPausedOrInterrupted = resume,
                            requireFounderApproval = effectiveRequireApproval
                        )
                        if (prepared.status == FactoryRunStatus.RUNNING ||
                            prepared.status == FactoryRunStatus.AWAITING_FOUNDER_APPROVAL
                        ) {
                            return@withContext
                        }
                        val now = System.currentTimeMillis()
                        val initialDelayMillis = if (prepared.stages.any { it.status == com.gyama.app.core.factory.StageStatus.PAUSED_QUOTA } &&
                            prepared.resumeQuotaResetAtMillis != null &&
                            prepared.resumeQuotaResetAtMillis > now
                        ) {
                            (prepared.resumeQuotaResetAtMillis - now).coerceAtLeast(0L)
                        } else {
                            0L
                        }
                        scheduler.enqueueFactoryRun(
                            projectId = projectId,
                            targetPlatform = targetPlatform,
                            resume = true,
                            initialDelayMillis = initialDelayMillis,
                            requireFounderApproval = prepared.requireFounderApproval
                        )
                    }
                } catch (ce: CancellationException) {
                    throw ce
                } catch (_: Exception) {
                    _error.value = "operation_failed"
                } finally {
                    _activeFactoryProjects.value = _activeFactoryProjects.value - projectId
                }
            }
            return
        }

        viewModelScope.launch {
            _activeFactoryProjects.value = _activeFactoryProjects.value + projectId
            try {
                withContext(ioDispatcher) {
                    factoryRepo.startOrResumeRun(
                        projectId = projectId,
                        targetPlatform = targetPlatform,
                        resumeIfPausedOrInterrupted = resume,
                        requireFounderApproval = effectiveRequireApproval
                    )
                }
            } catch (ce: CancellationException) {
                throw ce
            } catch (_: Exception) {
                _error.value = "operation_failed"
            } finally {
                _activeFactoryProjects.value = _activeFactoryProjects.value - projectId
            }
        }
    }

    fun resumeAutonomousFactory(projectId: Long) {
        val existingRun = productFactoryRepository?.getRunSnapshot(projectId)
        val existingPlatform = existingRun?.targetPlatform ?: TargetRuntimePlatform.PORTABLE_WEB_APP
        val requireApproval = existingRun?.requireFounderApproval ?: true
        startAutonomousFactory(
            projectId = projectId,
            targetPlatform = existingPlatform,
            resume = true,
            requireFounderApproval = requireApproval
        )
    }

    fun submitFounderApproval(
        projectId: Long,
        decision: FounderApprovalStatus,
        note: String = ""
    ) {
        val factoryRepo = productFactoryRepository ?: return
        safeLaunch {
            val updated = withContext(ioDispatcher) {
                factoryRepo.submitFounderApprovalDecision(projectId, decision, note)
            } ?: return@safeLaunch
            if (decision == FounderApprovalStatus.APPROVED || decision == FounderApprovalStatus.REVISION_REQUESTED) {
                startAutonomousFactory(
                    projectId = projectId,
                    targetPlatform = updated.targetPlatform,
                    resume = true,
                    requireFounderApproval = updated.requireFounderApproval
                )
            }
        }
    }

    fun runSelfAudit() {
        val factoryRepo = productFactoryRepository ?: return
        safeLaunch {
            withContext(ioDispatcher) {
                factoryRepo.runSelfAudit()
            }
        }
    }

    fun checkProjectHealth(projectId: Long) {
        val factoryRepo = productFactoryRepository ?: return
        safeLaunch {
            _healthCheckResult.value = withContext(ioDispatcher) {
                factoryRepo.checkProjectLifecycleHealth(projectId)
            }
        }
    }

    fun refreshFreeResources(probeRemote: Boolean = false) {
        val keys = apiKeyManager ?: return
        safeLaunch {
            withContext(ioDispatcher) {
                repository.refreshResourceCatalog(keys, probeRemote)
            }
            // Then re-measure local hardware/tools and refresh general resource health.
            environmentProbe?.let { probe ->
                val snapshot = withContext(ioDispatcher) { probe.capture() }
                _environmentSnapshot.value = snapshot
                _generalResourceReport.value = withContext(ioDispatcher) {
                    repository.refreshGeneralResourceHealth(snapshot, apiKeyManager)
                }
            }
        }
    }

    fun saveGitHubActionsPat(rawPat: String) {
        val keys = apiKeyManager ?: return
        safeLaunch(errorKey = "err_api_key_invalid") {
            keys.saveKey(FreeResourceCatalog.GITHUB_ACTIONS_PAT_KEY_ID, rawPat).getOrThrow()
            withContext(ioDispatcher) {
                repository.refreshResourceCatalog(keys, probeRemote = true)
            }
            _patConfiguredVersion.value = _patConfiguredVersion.value + 1
        }
    }

    fun removeGitHubActionsPat() {
        val keys = apiKeyManager ?: return
        safeLaunch {
            keys.deleteKey(FreeResourceCatalog.GITHUB_ACTIONS_PAT_KEY_ID)
            withContext(ioDispatcher) {
                repository.refreshResourceCatalog(keys, probeRemote = false)
            }
            _patConfiguredVersion.value = _patConfiguredVersion.value + 1
        }
    }

    fun dispatchGitHubCloudBuild(ownerRepo: String, workflowFile: String = "build-android-apk.yml", branchRef: String = "main") {
        val engine = cloudBuildEngine ?: return
        safeLaunch {
            _cloudBuildResult.value = withContext(ioDispatcher) {
                engine.dispatchAndroidBuildWorkflow(ownerRepo, workflowFile, branchRef)
            }
        }
    }

    fun cancelAutonomousFactory(projectId: Long) {
        val factoryRepo = productFactoryRepository ?: return
        safeLaunch {
            factoryWorkScheduler?.cancelFactoryRun(projectId)
            withContext(ioDispatcher) {
                factoryRepo.cancelRun(projectId)
            }
        }
    }

    private data class Quad(
        val settings: UserSettings,
        val projects: List<ProjectWithStats>,
        val notifications: List<NotificationEntity>,
        val deliverables: List<DeliverableFileEntity>
    )

    private data class EnterpriseQuad(
        val resources: List<ResourceRegisterEntity>,
        val memories: List<ProjectMemoryEntity>,
        val approvals: List<FounderApprovalEntity>,
        val audits: List<SelfAuditReportEntity>
    )

    private data class FilterAndTransient(
        val query: String,
        val statusFilter: ProjectStatus?,
        val notes: List<LocalDraftNote>,
        val feedback: String?,
        val error: String?
    )

    companion object {
        fun Factory(
            repository: GyamaRepository,
            settingsRepository: SettingsRepository,
            expansionRegistry: OfflineExpansionRegistry,
            productFactoryRepository: ProductFactoryRepository? = null,
            factoryWorkScheduler: FactoryWorkScheduler? = null,
            apiKeyManager: ApiKeyManager? = null,
            environmentProbe: GeneralResourceEnvironmentProbe? = null
        ): ViewModelProvider.Factory = viewModelFactory {
            initializer {
                GyamaViewModel(
                    repository = repository,
                    settingsRepository = settingsRepository,
                    expansionRegistry = expansionRegistry,
                    productFactoryRepository = productFactoryRepository,
                    factoryWorkScheduler = factoryWorkScheduler,
                    apiKeyManager = apiKeyManager,
                    environmentProbe = environmentProbe
                )
            }
        }
    }
}
