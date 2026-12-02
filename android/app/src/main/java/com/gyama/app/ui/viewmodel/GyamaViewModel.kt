package com.gyama.app.ui.viewmodel

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.gyama.app.core.domain.AppLanguage
import com.gyama.app.core.domain.InputValidator
import com.gyama.app.core.domain.ProjectPriority
import com.gyama.app.core.domain.ProjectStatus
import com.gyama.app.core.domain.TaskStatus
import com.gyama.app.core.future.ExpansionModuleInfo
import com.gyama.app.core.future.OfflineExpansionRegistry
import com.gyama.app.data.local.entity.DeliverableFileEntity
import com.gyama.app.data.local.entity.NotificationEntity
import com.gyama.app.data.local.entity.ProjectEntity
import com.gyama.app.data.local.entity.TaskEntity
import com.gyama.app.data.repository.GyamaRepository
import com.gyama.app.data.repository.ProjectWithStats
import com.gyama.app.data.repository.SettingsRepository
import com.gyama.app.data.repository.UserSettings
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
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
    val searchQuery: String = "",
    val statusFilter: ProjectStatus? = null,
    val feedbackMessageKey: String? = null,
    val errorMessageKey: String? = null
)

class GyamaViewModel(
    private val repository: GyamaRepository,
    private val settingsRepository: SettingsRepository,
    private val expansionRegistry: OfflineExpansionRegistry
) : ViewModel() {

    private val _searchQuery = MutableStateFlow("")
    private val _statusFilter = MutableStateFlow<ProjectStatus?>(null)
    private val _localNotes = MutableStateFlow<List<LocalDraftNote>>(emptyList())
    private val _feedback = MutableStateFlow<String?>(null)
    private val _error = MutableStateFlow<String?>(null)
    private val _exportState = MutableStateFlow<ExportFeedbackState>(ExportFeedbackState.Idle)
    val exportState: StateFlow<ExportFeedbackState> = _exportState.asStateFlow()

    private val filterFlow = combine(_searchQuery, _statusFilter, _localNotes, _feedback, _error) { q, f, notes, fb, err ->
        FilterAndTransient(q, f, notes, fb, err)
    }

    val uiState: StateFlow<GyamaUiState> = combine(
        settingsRepository.settingsFlow,
        repository.observeProjectsWithStats(),
        repository.observeNotifications(),
        repository.observeDeliverables(),
        filterFlow
    ) { settings, projects, notifications, deliverables, transient ->
        val filtered = projects.filter { item ->
            val matchesQuery = transient.query.isBlank() ||
                item.project.name.contains(transient.query, ignoreCase = true) ||
                item.project.description.contains(transient.query, ignoreCase = true) ||
                item.project.requirements.contains(transient.query, ignoreCase = true)
            val matchesStatus = transient.statusFilter == null || item.project.status == transient.statusFilter
            matchesQuery && matchesStatus
        }

        GyamaUiState(
            isLoading = false,
            settings = settings,
            projects = projects,
            filteredProjects = filtered,
            notifications = notifications,
            deliverables = deliverables,
            plannedAgents = expansionRegistry.listPlannedAgents(),
            localAssistantNotes = transient.notes,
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
            repository.deleteProject(project)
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

    private data class FilterAndTransient(
        val query: String,
        val statusFilter: ProjectStatus?,
        val notes: List<LocalDraftNote>,
        val feedback: String?,
        val error: String?
    )

    class Factory(
        private val repository: GyamaRepository,
        private val settingsRepository: SettingsRepository,
        private val expansionRegistry: OfflineExpansionRegistry
    ) : ViewModelProvider.Factory {
        @Suppress("UNCHECKED_CAST")
        override fun <T : ViewModel> create(modelClass: Class<T>): T {
            return GyamaViewModel(repository, settingsRepository, expansionRegistry) as T
        }
    }
}
