package com.gyama.app.ui.screens

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.OpenInNew
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Description
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.FolderOpen
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Share
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.gyama.app.core.ai.AiTaskType
import com.gyama.app.core.domain.AppLanguage
import com.gyama.app.core.domain.ProjectPriority
import com.gyama.app.core.domain.ProjectProgressCalculator
import com.gyama.app.core.domain.ProjectStatus
import com.gyama.app.core.domain.TaskStatus
import com.gyama.app.core.export.FileShareHelper
import com.gyama.app.core.localization.AppStrings
import com.gyama.app.data.local.entity.ProjectEntity
import com.gyama.app.data.repository.ProjectWithStats
import com.gyama.app.ui.viewmodel.AiProviderUiState
import com.gyama.app.ui.viewmodel.AiProviderViewModel
import com.gyama.app.ui.viewmodel.ExportFeedbackState
import com.gyama.app.ui.viewmodel.GyamaUiState
import com.gyama.app.ui.viewmodel.GyamaViewModel

// 1. SPLASH SCREEN
@Composable
fun SplashScreen(
    language: AppLanguage,
    onContinue: () -> Unit
) {
    Surface(
        modifier = Modifier.fillMaxSize(),
        color = MaterialTheme.colorScheme.background
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(32.dp),
            verticalArrangement = Arrangement.Center,
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Box(
                modifier = Modifier
                    .size(72.dp)
                    .background(MaterialTheme.colorScheme.primary, RoundedCornerShape(16.dp)),
                contentAlignment = Alignment.Center
            ) {
                Text(
                    text = "G",
                    style = MaterialTheme.typography.headlineLarge,
                    color = MaterialTheme.colorScheme.onPrimary
                )
            }
            Spacer(modifier = Modifier.height(20.dp))
            Text(
                text = AppStrings.get(language, "app_name"),
                style = MaterialTheme.typography.headlineLarge,
                color = MaterialTheme.colorScheme.onBackground
            )
            Spacer(modifier = Modifier.height(8.dp))
            Text(
                text = AppStrings.get(language, "tagline"),
                style = MaterialTheme.typography.bodyLarge,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            Spacer(modifier = Modifier.height(12.dp))
            Text(
                text = "${AppStrings.get(language, "founder_label")}  ·  ${AppStrings.get(language, "version_label")}",
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            Spacer(modifier = Modifier.height(32.dp))
            Button(
                onClick = onContinue,
                shape = RoundedCornerShape(10.dp),
                contentPadding = PaddingValues(horizontal = 24.dp, vertical = 14.dp)
            ) {
                Text(AppStrings.get(language, "enter_dashboard"))
            }
        }
    }
}

// 2. FOUNDER DASHBOARD
@Composable
fun FounderDashboardScreen(
    state: GyamaUiState,
    onNewProject: () -> Unit,
    onOpenProjects: () -> Unit,
    onOpenProjectDetail: (Long) -> Unit,
    onOpenAssistant: () -> Unit,
    onOpenFiles: () -> Unit
) {
    val lang = state.settings.language
    if (state.isLoading) {
        Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
            CircularProgressIndicator()
        }
        return
    }

    val allTasks = state.projects.flatMap { it.tasks }
    val completedTasks = allTasks.count { it.status == TaskStatus.DONE }
    val overallPercent = ProjectProgressCalculator.calculateCompletionPercent(allTasks.map { it.status })

    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp)
    ) {
        item {
            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text(
                    text = AppStrings.get(lang, "dashboard_welcome"),
                    style = MaterialTheme.typography.headlineMedium,
                    color = MaterialTheme.colorScheme.onBackground
                )
                Text(
                    text = "${AppStrings.get(lang, "dashboard_sub")}  ·  ${AppStrings.get(lang, "label_local_only")}",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }

        item {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                MetricTile(
                    label = AppStrings.get(lang, "metric_projects"),
                    value = state.projects.size.toString(),
                    modifier = Modifier.weight(1f)
                )
                MetricTile(
                    label = AppStrings.get(lang, "metric_tasks"),
                    value = allTasks.size.toString(),
                    modifier = Modifier.weight(1f)
                )
            }
        }

        item {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                MetricTile(
                    label = AppStrings.get(lang, "metric_completed"),
                    value = completedTasks.toString(),
                    modifier = Modifier.weight(1f)
                )
                MetricTile(
                    label = AppStrings.get(lang, "metric_progress"),
                    value = "$overallPercent%",
                    modifier = Modifier.weight(1f)
                )
            }
        }

        item {
            Text(
                text = AppStrings.get(lang, "quick_actions"),
                style = MaterialTheme.typography.titleMedium
            )
            Spacer(modifier = Modifier.height(8.dp))
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Button(onClick = onNewProject, modifier = Modifier.weight(1f)) {
                    Icon(Icons.Default.Add, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(6.dp))
                    Text(AppStrings.get(lang, "nav_new_project"), maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
                OutlinedButton(onClick = onOpenFiles, modifier = Modifier.weight(1f)) {
                    Text(AppStrings.get(lang, "nav_files"), maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
            }
            Spacer(modifier = Modifier.height(8.dp))
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                OutlinedButton(onClick = onOpenProjects, modifier = Modifier.weight(1f)) {
                    Text(AppStrings.get(lang, "nav_projects"), maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
                OutlinedButton(onClick = onOpenAssistant, modifier = Modifier.weight(1f)) {
                    Text(AppStrings.get(lang, "nav_assistant"), maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
            }
        }

        item {
            HorizontalDivider(color = MaterialTheme.colorScheme.outline.copy(alpha = 0.4f))
            Spacer(modifier = Modifier.height(8.dp))
            Text(
                text = AppStrings.get(lang, "recent_projects"),
                style = MaterialTheme.typography.titleMedium
            )
        }

        if (state.projects.isEmpty()) {
            item {
                EmptyStateBlock(
                    title = AppStrings.get(lang, "no_projects_title"),
                    body = AppStrings.get(lang, "no_projects_desc"),
                    actionLabel = AppStrings.get(lang, "create_first_project"),
                    onAction = onNewProject
                )
            }
        } else {
            items(state.projects.take(5), key = { it.project.id }) { item ->
                ProjectListCard(
                    item = item,
                    lang = lang,
                    onClick = { onOpenProjectDetail(item.project.id) }
                )
            }
        }
    }
}

// 3. NEW PROJECT SCREEN
@Composable
fun NewProjectScreen(
    state: GyamaUiState,
    viewModel: GyamaViewModel,
    onProjectCreated: (Long) -> Unit
) {
    val lang = state.settings.language
    var name by remember { mutableStateOf("") }
    var description by remember { mutableStateOf("") }
    var requirements by remember { mutableStateOf("") }
    var priority by remember { mutableStateOf(ProjectPriority.MEDIUM) }

    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        item {
            Text(
                text = AppStrings.get(lang, "nav_new_project"),
                style = MaterialTheme.typography.headlineMedium
            )
        }

        state.errorMessageKey?.let { errKey ->
            item {
                Text(
                    text = AppStrings.get(lang, errKey),
                    color = MaterialTheme.colorScheme.error,
                    style = MaterialTheme.typography.bodyMedium
                )
            }
        }

        item {
            OutlinedTextField(
                value = name,
                onValueChange = { name = it; viewModel.clearMessages() },
                label = { Text(AppStrings.get(lang, "project_name")) },
                singleLine = true,
                modifier = Modifier.fillMaxWidth()
            )
        }

        item {
            OutlinedTextField(
                value = description,
                onValueChange = { description = it },
                label = { Text(AppStrings.get(lang, "project_desc")) },
                minLines = 3,
                modifier = Modifier.fillMaxWidth()
            )
        }

        item {
            OutlinedTextField(
                value = requirements,
                onValueChange = { requirements = it },
                label = { Text(AppStrings.get(lang, "project_req")) },
                minLines = 4,
                modifier = Modifier.fillMaxWidth()
            )
        }

        item {
            Text(
                text = AppStrings.get(lang, "project_priority"),
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            Spacer(Modifier.height(6.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                ProjectPriority.entries.forEach { level ->
                    FilterChip(
                        selected = priority == level,
                        onClick = { priority = level },
                        label = { Text(AppStrings.priorityLabel(lang, level)) }
                    )
                }
            }
        }

        item {
            Button(
                onClick = {
                    viewModel.createProject(name, description, requirements, priority) { createdId ->
                        onProjectCreated(createdId)
                    }
                },
                modifier = Modifier.fillMaxWidth(),
                contentPadding = PaddingValues(vertical = 14.dp)
            ) {
                Text(AppStrings.get(lang, "save_project"))
            }
        }
    }
}

// 4. AI ASSISTANT SCREEN (PHASE 2.1 LIVE MULTI-PROVIDER + HONEST FALLBACK)
@Composable
fun AiAssistantScreen(
    state: GyamaUiState,
    viewModel: GyamaViewModel,
    aiState: AiProviderUiState,
    aiViewModel: AiProviderViewModel,
    onOpenAiProviders: () -> Unit
) {
    val lang = state.settings.language
    var promptText by remember { mutableStateOf("") }
    val readyProviders = aiState.readyProviders
    val hasReadyProvider = readyProviders.isNotEmpty()

    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        // Provider readiness header
        Surface(
            shape = RoundedCornerShape(10.dp),
            color = MaterialTheme.colorScheme.surface,
            border = BorderStroke(
                1.dp,
                if (hasReadyProvider) MaterialTheme.colorScheme.primary.copy(alpha = 0.5f)
                else MaterialTheme.colorScheme.outline
            )
        ) {
            Column(modifier = Modifier.fillMaxWidth().padding(14.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = if (hasReadyProvider) {
                            "${AppStrings.get(lang, "ai_ready_providers")}: ${readyProviders.size}"
                        } else {
                            AppStrings.get(lang, "ai_offline_title")
                        },
                        style = MaterialTheme.typography.titleMedium,
                        color = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.weight(1f)
                    )
                    TextButton(onClick = onOpenAiProviders) {
                        Text(AppStrings.get(lang, "nav_ai_providers"))
                    }
                }
                if (!hasReadyProvider) {
                    Text(
                        text = AppStrings.get(lang, "ai_offline_desc"),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                } else {
                    // Pre-execution disclosure: active target provider, verified PASS model, latency & free status
                    aiState.activeTargetBundle?.let { target ->
                        val targetModel = target.workingModels.firstOrNull { it.isDefault }
                            ?: target.workingModels.firstOrNull()
                            ?: target.defaultModel
                        val targetEval = targetModel?.let { target.modelEvaluations[it.modelId] }
                        val latencyLabel = targetEval?.avgLatencyMs?.let { " · ${it}ms" } ?: ""
                        val passLabel = if (targetEval?.inferenceVerified == true) " · PASS" else ""
                        Text(
                            text = "${AppStrings.get(lang, "ai_target_preview_prefix")} ${target.provider.displayName}" +
                                (targetModel?.let { " · ${it.modelId}" } ?: "") +
                                passLabel + latencyLabel +
                                " · ${AppStrings.get(lang, "ai_verified_free_badge")}",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.primary
                        )
                    }

                    // Routing selector (Auto Zero-Cost or specific ready provider)
                    LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        item {
                            FilterChip(
                                selected = aiState.preferredProviderId == null,
                                onClick = { aiViewModel.selectPreferredProvider(null, null) },
                                label = { Text(AppStrings.get(lang, "ai_auto_routing")) }
                            )
                        }
                        items(readyProviders, key = { it.provider.id }) { bundle ->
                            FilterChip(
                                selected = aiState.preferredProviderId == bundle.provider.id,
                                onClick = {
                                    aiViewModel.selectPreferredProvider(
                                        bundle.provider.id,
                                        bundle.defaultModel?.modelId
                                    )
                                },
                                label = { Text(bundle.provider.displayName) }
                            )
                        }
                    }

                    // Task mode chips
                    LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        items(AiTaskType.entries) { taskType ->
                            FilterChip(
                                selected = aiState.selectedTaskType == taskType,
                                onClick = { aiViewModel.selectTaskType(taskType) },
                                label = { Text(AppStrings.taskTypeLabel(lang, taskType)) }
                            )
                        }
                    }
                }
                if (!aiState.isSecureStorageAvailable) {
                    Text(
                        text = AppStrings.get(lang, "err_secure_storage_unavailable"),
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.error
                    )
                }
            }
        }

        aiState.actionBanner?.let { banner ->
            AiFeedbackBanner(
                banner = banner,
                lang = lang,
                onDismiss = { aiViewModel.dismissBanner() }
            )
        }

        if (aiState.chatMessages.isNotEmpty()) {
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                TextButton(onClick = { aiViewModel.clearChatHistory() }) {
                    Text(AppStrings.get(lang, "ai_clear_chat"))
                }
            }
        }

        LazyColumn(
            modifier = Modifier.weight(1f),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            if (aiState.chatMessages.isNotEmpty()) {
                items(aiState.chatMessages, key = { it.id }) { msg ->
                    val isUser = msg.role == "USER"
                    val isError = msg.role == "ERROR"
                    Surface(
                        shape = RoundedCornerShape(10.dp),
                        color = when {
                            isError -> MaterialTheme.colorScheme.errorContainer
                            isUser -> MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.55f)
                            else -> MaterialTheme.colorScheme.surface
                        },
                        border = BorderStroke(
                            1.dp,
                            when {
                                isError -> MaterialTheme.colorScheme.error.copy(alpha = 0.6f)
                                isUser -> MaterialTheme.colorScheme.primary.copy(alpha = 0.4f)
                                else -> MaterialTheme.colorScheme.outline.copy(alpha = 0.5f)
                            }
                        )
                    ) {
                        Column(
                            modifier = Modifier.fillMaxWidth().padding(12.dp),
                            verticalArrangement = Arrangement.spacedBy(4.dp)
                        ) {
                            val header = when {
                                isUser -> "KALPESH PATIL · ${AppStrings.taskTypeLabel(lang, msg.taskType)}"
                                isError -> "ERROR"
                                else -> buildString {
                                    append(msg.providerName ?: "GYAMA AI")
                                    if (!msg.modelId.isNullOrBlank()) append(" · ${msg.modelId}")
                                    if (msg.totalTokens != null) append(" · ${msg.totalTokens} tok")
                                }
                            }
                            Text(
                                text = header,
                                style = MaterialTheme.typography.labelSmall,
                                color = if (isError) MaterialTheme.colorScheme.onErrorContainer else MaterialTheme.colorScheme.primary
                            )
                            Text(
                                text = msg.content,
                                style = MaterialTheme.typography.bodyMedium,
                                color = if (isError) MaterialTheme.colorScheme.onErrorContainer else MaterialTheme.colorScheme.onSurface
                            )
                        }
                    }
                }
            } else if (!hasReadyProvider) {
                items(state.localAssistantNotes, key = { it.id }) { note ->
                    Surface(
                        shape = RoundedCornerShape(10.dp),
                        color = MaterialTheme.colorScheme.surface,
                        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.6f))
                    ) {
                        Column(modifier = Modifier.fillMaxWidth().padding(14.dp)) {
                            Text(
                                text = AppStrings.get(lang, "label_local_only"),
                                style = MaterialTheme.typography.labelMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                            Spacer(Modifier.height(4.dp))
                            Text(text = note.content, style = MaterialTheme.typography.bodyLarge)
                            Spacer(Modifier.height(6.dp))
                            Text(
                                text = AppStrings.get(lang, "ai_note_saved_notice"),
                                style = MaterialTheme.typography.labelMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                }
            }
        }

        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            OutlinedTextField(
                value = promptText,
                onValueChange = { promptText = it },
                placeholder = {
                    Text(
                        if (hasReadyProvider) AppStrings.get(lang, "ai_prompt_hint")
                        else AppStrings.get(lang, "ai_input_hint")
                    )
                },
                modifier = Modifier.weight(1f),
                maxLines = 3
            )
            Button(
                enabled = !aiState.isSendingPrompt && promptText.isNotBlank(),
                onClick = {
                    val text = promptText.trim()
                    if (text.isNotEmpty()) {
                        if (hasReadyProvider) {
                            aiViewModel.sendPrompt(text) {
                                promptText = ""
                            }
                        } else {
                            viewModel.saveLocalAssistantNote(text)
                            promptText = ""
                        }
                    }
                }
            ) {
                if (aiState.isSendingPrompt) {
                    CircularProgressIndicator(modifier = Modifier.size(16.dp), strokeWidth = 2.dp)
                } else {
                    Text(
                        if (hasReadyProvider) AppStrings.get(lang, "ai_send_prompt")
                        else AppStrings.get(lang, "ai_save_note")
                    )
                }
            }
        }
    }
}

// 5. PROJECTS LIST SCREEN
@Composable
fun ProjectsScreen(
    state: GyamaUiState,
    viewModel: GyamaViewModel,
    onNewProject: () -> Unit,
    onOpenProject: (Long) -> Unit
) {
    val lang = state.settings.language
    var projectToDelete by remember { mutableStateOf<ProjectEntity?>(null) }

    projectToDelete?.let { target ->
        AlertDialog(
            onDismissRequest = { projectToDelete = null },
            title = { Text(AppStrings.get(lang, "confirm_delete_title")) },
            text = { Text(AppStrings.get(lang, "confirm_delete_body")) },
            confirmButton = {
                TextButton(onClick = {
                    viewModel.deleteProject(target)
                    projectToDelete = null
                }) {
                    Text(AppStrings.get(lang, "delete"), color = MaterialTheme.colorScheme.error)
                }
            },
            dismissButton = {
                TextButton(onClick = { projectToDelete = null }) {
                    Text(AppStrings.get(lang, "cancel"))
                }
            }
        )
    }

    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        item {
            OutlinedTextField(
                value = state.searchQuery,
                onValueChange = { viewModel.updateSearchQuery(it) },
                leadingIcon = { Icon(Icons.Default.Search, contentDescription = null) },
                placeholder = { Text(AppStrings.get(lang, "search_hint")) },
                singleLine = true,
                modifier = Modifier.fillMaxWidth()
            )
        }

        item {
            LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                item {
                    FilterChip(
                        selected = state.statusFilter == null,
                        onClick = { viewModel.updateStatusFilter(null) },
                        label = { Text(AppStrings.get(lang, "filter_all")) }
                    )
                }
                items(ProjectStatus.entries) { status ->
                    FilterChip(
                        selected = state.statusFilter == status,
                        onClick = { viewModel.updateStatusFilter(status) },
                        label = { Text(AppStrings.statusLabel(lang, status)) }
                    )
                }
            }
        }

        if (state.filteredProjects.isEmpty()) {
            item {
                EmptyStateBlock(
                    title = AppStrings.get(lang, "no_projects_title"),
                    body = AppStrings.get(lang, "no_projects_desc"),
                    actionLabel = AppStrings.get(lang, "nav_new_project"),
                    onAction = onNewProject
                )
            }
        } else {
            items(state.filteredProjects, key = { it.project.id }) { item ->
                ProjectListCard(
                    item = item,
                    lang = lang,
                    onClick = { onOpenProject(item.project.id) },
                    onDeleteRequest = { projectToDelete = item.project }
                )
            }
        }
    }
}

// 6. PROJECT DETAILS SCREEN
@Composable
fun ProjectDetailsScreen(
    projectId: Long,
    state: GyamaUiState,
    viewModel: GyamaViewModel,
    onDeleted: () -> Unit
) {
    val lang = state.settings.language
    val item = state.projects.find { it.project.id == projectId }
    if (item == null) {
        Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
            Text(AppStrings.get(lang, "no_projects_title"))
        }
        return
    }

    val context = LocalContext.current
    val exportState by viewModel.exportState.collectAsStateWithLifecycle()
    LaunchedEffect(projectId) {
        viewModel.clearExportState()
    }
    var newTaskTitle by remember { mutableStateOf("") }
    var isEditing by remember { mutableStateOf(false) }
    var editName by remember(item.project) { mutableStateOf(item.project.name) }
    var editDesc by remember(item.project) { mutableStateOf(item.project.description) }
    var editReq by remember(item.project) { mutableStateOf(item.project.requirements) }
    var showDeleteConfirm by remember { mutableStateOf(false) }

    if (showDeleteConfirm) {
        AlertDialog(
            onDismissRequest = { showDeleteConfirm = false },
            title = { Text(AppStrings.get(lang, "confirm_delete_title")) },
            text = { Text(AppStrings.get(lang, "confirm_delete_body")) },
            confirmButton = {
                TextButton(onClick = {
                    showDeleteConfirm = false
                    viewModel.deleteProject(item.project, onDeleted)
                }) {
                    Text(AppStrings.get(lang, "delete"), color = MaterialTheme.colorScheme.error)
                }
            },
            dismissButton = {
                TextButton(onClick = { showDeleteConfirm = false }) {
                    Text(AppStrings.get(lang, "cancel"))
                }
            }
        )
    }

    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        item {
            if (isEditing) {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    OutlinedTextField(
                        value = editName,
                        onValueChange = { editName = it },
                        label = { Text(AppStrings.get(lang, "project_name")) },
                        modifier = Modifier.fillMaxWidth()
                    )
                    OutlinedTextField(
                        value = editDesc,
                        onValueChange = { editDesc = it },
                        label = { Text(AppStrings.get(lang, "project_desc")) },
                        minLines = 2,
                        modifier = Modifier.fillMaxWidth()
                    )
                    OutlinedTextField(
                        value = editReq,
                        onValueChange = { editReq = it },
                        label = { Text(AppStrings.get(lang, "project_req")) },
                        minLines = 3,
                        modifier = Modifier.fillMaxWidth()
                    )
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Button(onClick = {
                            viewModel.updateProject(
                                item.project.copy(
                                    name = editName,
                                    description = editDesc,
                                    requirements = editReq
                                )
                            ) { isEditing = false }
                        }) {
                            Text(AppStrings.get(lang, "update_project"))
                        }
                        OutlinedButton(onClick = { isEditing = false }) {
                            Text(AppStrings.get(lang, "cancel"))
                        }
                    }
                }
            } else {
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = item.project.name,
                            style = MaterialTheme.typography.headlineMedium,
                            modifier = Modifier.weight(1f)
                        )
                        IconButton(onClick = { isEditing = true }) {
                            Icon(Icons.Default.Edit, contentDescription = AppStrings.get(lang, "edit"))
                        }
                        IconButton(onClick = { showDeleteConfirm = true }) {
                            Icon(
                                Icons.Default.Delete,
                                contentDescription = AppStrings.get(lang, "delete"),
                                tint = MaterialTheme.colorScheme.error
                            )
                        }
                    }
                    Text(
                        text = "${AppStrings.statusLabel(lang, item.project.status)}  ·  ${AppStrings.priorityLabel(lang, item.project.priority)}  ·  ${item.completedCount}/${item.totalCount} (${item.completionPercent}%)",
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Spacer(Modifier.height(4.dp))
                    LinearProgressIndicator(
                        progress = { item.completionPercent / 100f },
                        modifier = Modifier.fillMaxWidth().height(6.dp)
                    )
                    if (item.project.description.isNotBlank()) {
                        Spacer(Modifier.height(6.dp))
                        Text(item.project.description, style = MaterialTheme.typography.bodyLarge)
                    }
                    if (item.project.requirements.isNotBlank()) {
                        Spacer(Modifier.height(6.dp))
                        Text(
                            text = AppStrings.get(lang, "project_req"),
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        Text(item.project.requirements, style = MaterialTheme.typography.bodyMedium)
                    }
                    Spacer(Modifier.height(8.dp))
                    val isExporting = exportState is ExportFeedbackState.Exporting
                    OutlinedButton(
                        onClick = { viewModel.exportProjectMarkdown(item.project) },
                        enabled = !isExporting
                    ) {
                        Icon(Icons.Default.Description, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(6.dp))
                        Text(
                            if (isExporting) {
                                AppStrings.get(lang, "exporting_spec")
                            } else {
                                AppStrings.get(lang, "export_markdown")
                            }
                        )
                    }

                    ExportFeedbackBanner(
                        exportState = exportState,
                        lang = lang,
                        onOpen = { deliverable ->
                            val result = FileShareHelper.openFile(
                                context = context,
                                deliverable = deliverable,
                                chooserTitle = AppStrings.get(lang, "open_chooser_title")
                            )
                            if (result.isFailure) {
                                val errKey = if (result.exceptionOrNull()?.message == "file_missing_error") {
                                    "file_missing_error"
                                } else {
                                    "open_failed_no_app"
                                }
                                viewModel.reportFileActionError(errKey)
                            }
                        },
                        onShare = { deliverable ->
                            val result = FileShareHelper.shareFile(
                                context = context,
                                deliverable = deliverable,
                                chooserTitle = AppStrings.get(lang, "share_chooser_title")
                            )
                            if (result.isFailure) {
                                viewModel.reportFileActionError("file_missing_error")
                            }
                        },
                        onDismiss = { viewModel.clearExportState() }
                    )
                }
            }
        }

        item {
            HorizontalDivider(color = MaterialTheme.colorScheme.outline.copy(alpha = 0.4f))
            Spacer(Modifier.height(6.dp))
            Text(
                text = AppStrings.get(lang, "tasks_heading"),
                style = MaterialTheme.typography.titleMedium
            )
            Spacer(Modifier.height(8.dp))
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                OutlinedTextField(
                    value = newTaskTitle,
                    onValueChange = { newTaskTitle = it },
                    placeholder = { Text(AppStrings.get(lang, "add_task_hint")) },
                    singleLine = true,
                    modifier = Modifier.weight(1f)
                )
                Button(onClick = {
                    viewModel.addTask(item.project, newTaskTitle)
                    newTaskTitle = ""
                }) {
                    Text(AppStrings.get(lang, "add_task"))
                }
            }
        }

        if (item.tasks.isEmpty()) {
            item {
                Text(
                    text = AppStrings.get(lang, "no_tasks"),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        } else {
            items(item.tasks, key = { it.id }) { task ->
                Surface(
                    shape = RoundedCornerShape(10.dp),
                    color = MaterialTheme.colorScheme.surface,
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.5f))
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 12.dp, vertical = 10.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        IconButton(onClick = {
                            val next = when (task.status) {
                                TaskStatus.TODO -> TaskStatus.IN_PROGRESS
                                TaskStatus.IN_PROGRESS -> TaskStatus.DONE
                                TaskStatus.DONE -> TaskStatus.TODO
                            }
                            viewModel.updateTaskStatus(item.project, task, next)
                        }) {
                            Icon(
                                Icons.Default.CheckCircle,
                                contentDescription = null,
                                tint = if (task.status == TaskStatus.DONE) {
                                    MaterialTheme.colorScheme.primary
                                } else {
                                    MaterialTheme.colorScheme.onSurfaceVariant
                                }
                            )
                        }
                        Column(modifier = Modifier.weight(1f)) {
                            Text(text = task.title, style = MaterialTheme.typography.bodyLarge)
                            Text(
                                text = AppStrings.taskStatusLabel(lang, task.status),
                                style = MaterialTheme.typography.labelMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        IconButton(onClick = { viewModel.deleteTask(item.project, task) }) {
                            Icon(
                                Icons.Default.Delete,
                                contentDescription = AppStrings.get(lang, "delete"),
                                tint = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
internal fun MetricTile(label: String, value: String, modifier: Modifier = Modifier) {
    Surface(
        modifier = modifier,
        shape = RoundedCornerShape(10.dp),
        color = MaterialTheme.colorScheme.surface,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.5f))
    ) {
        Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text(
                text = label,
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            Text(
                text = value,
                style = MaterialTheme.typography.headlineMedium,
                fontWeight = FontWeight.Bold,
                color = MaterialTheme.colorScheme.onSurface
            )
        }
    }
}

@Composable
internal fun ProjectListCard(
    item: ProjectWithStats,
    lang: AppLanguage,
    onClick: () -> Unit,
    onDeleteRequest: (() -> Unit)? = null
) {
    Card(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.5f)),
        shape = RoundedCornerShape(10.dp)
    ) {
        Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    text = item.project.name,
                    style = MaterialTheme.typography.titleMedium,
                    modifier = Modifier.weight(1f),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                if (onDeleteRequest != null) {
                    IconButton(onClick = onDeleteRequest, modifier = Modifier.size(32.dp)) {
                        Icon(
                            Icons.Default.Delete,
                            contentDescription = AppStrings.get(lang, "delete"),
                            tint = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.size(18.dp)
                        )
                    }
                }
            }
            Text(
                text = "${AppStrings.statusLabel(lang, item.project.status)}  ·  ${AppStrings.priorityLabel(lang, item.project.priority)}  ·  ${item.completedCount}/${item.totalCount} (${item.completionPercent}%)",
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            if (item.project.description.isNotBlank()) {
                Text(
                    text = item.project.description,
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
            }
            LinearProgressIndicator(
                progress = { item.completionPercent / 100f },
                modifier = Modifier.fillMaxWidth().height(4.dp)
            )
        }
    }
}

@Composable
internal fun EmptyStateBlock(
    title: String,
    body: String,
    actionLabel: String? = null,
    onAction: (() -> Unit)? = null
) {
    Surface(
        shape = RoundedCornerShape(10.dp),
        color = MaterialTheme.colorScheme.surface,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.5f))
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(24.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Icon(
                Icons.Default.FolderOpen,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.size(32.dp)
            )
            Text(text = title, style = MaterialTheme.typography.titleMedium)
            Text(
                text = body,
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            if (actionLabel != null && onAction != null) {
                Spacer(Modifier.height(4.dp))
                Button(onClick = onAction) { Text(actionLabel) }
            }
        }
    }
}

@Composable
internal fun ExportFeedbackBanner(
    exportState: ExportFeedbackState,
    lang: AppLanguage,
    onOpen: (com.gyama.app.data.local.entity.DeliverableFileEntity) -> Unit,
    onShare: (com.gyama.app.data.local.entity.DeliverableFileEntity) -> Unit,
    onDismiss: () -> Unit
) {
    when (exportState) {
        is ExportFeedbackState.Idle, is ExportFeedbackState.Exporting -> Unit
        is ExportFeedbackState.Success -> {
            Spacer(Modifier.height(8.dp))
            Surface(
                shape = RoundedCornerShape(10.dp),
                color = MaterialTheme.colorScheme.surfaceVariant,
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.6f))
            ) {
                Column(
                    modifier = Modifier.fillMaxWidth().padding(12.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = AppStrings.get(
                                    lang,
                                    if (exportState.savedToDownloads) {
                                        "export_success_downloads"
                                    } else {
                                        "export_success_local"
                                    }
                                ),
                                style = MaterialTheme.typography.labelMedium,
                                color = MaterialTheme.colorScheme.primary
                            )
                            Text(
                                text = exportState.deliverable.fileName,
                                style = MaterialTheme.typography.bodyMedium,
                                fontWeight = FontWeight.SemiBold,
                                maxLines = 2,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                        IconButton(onClick = onDismiss, modifier = Modifier.size(32.dp)) {
                            Icon(
                                Icons.Default.Close,
                                contentDescription = AppStrings.get(lang, "dismiss"),
                                modifier = Modifier.size(18.dp)
                            )
                        }
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Button(onClick = { onOpen(exportState.deliverable) }) {
                            Icon(
                                Icons.AutoMirrored.Filled.OpenInNew,
                                contentDescription = null,
                                modifier = Modifier.size(16.dp)
                            )
                            Spacer(Modifier.width(6.dp))
                            Text(AppStrings.get(lang, "open_file"))
                        }
                        OutlinedButton(onClick = { onShare(exportState.deliverable) }) {
                            Icon(
                                Icons.Default.Share,
                                contentDescription = null,
                                modifier = Modifier.size(16.dp)
                            )
                            Spacer(Modifier.width(6.dp))
                            Text(AppStrings.get(lang, "share_file"))
                        }
                    }
                }
            }
        }
        is ExportFeedbackState.Error -> {
            Spacer(Modifier.height(8.dp))
            Surface(
                shape = RoundedCornerShape(10.dp),
                color = MaterialTheme.colorScheme.errorContainer,
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.error.copy(alpha = 0.6f))
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth().padding(12.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = AppStrings.get(lang, exportState.messageKey),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onErrorContainer,
                        modifier = Modifier.weight(1f)
                    )
                    IconButton(onClick = onDismiss, modifier = Modifier.size(32.dp)) {
                        Icon(
                            Icons.Default.Close,
                            contentDescription = AppStrings.get(lang, "dismiss"),
                            tint = MaterialTheme.colorScheme.onErrorContainer,
                            modifier = Modifier.size(18.dp)
                        )
                    }
                }
            }
        }
    }
}
