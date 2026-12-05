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
import androidx.compose.material.icons.filled.Build
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Description
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.FolderOpen
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Security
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
import androidx.compose.material3.Switch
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
import com.gyama.app.core.factory.FactoryDeliveryStageStatus
import com.gyama.app.core.factory.FactoryProjectRun
import com.gyama.app.core.factory.FactoryRunStatus
import com.gyama.app.core.factory.StageStatus
import com.gyama.app.core.factory.TargetRuntimePlatform
import com.gyama.app.core.localization.AppStrings
import com.gyama.app.data.local.entity.DeliverableFileEntity
import com.gyama.app.data.local.entity.FounderApprovalStatus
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

// 2. FOUNDER DASHBOARD (LIVE FACTORY, AGENTS, AI QUOTA & DELIVERABLES)
@Composable
fun FounderDashboardScreen(
    state: GyamaUiState,
    aiState: AiProviderUiState = AiProviderUiState(),
    onNewProject: () -> Unit,
    onOpenProjects: () -> Unit,
    onOpenProjectDetail: (Long) -> Unit,
    onOpenAssistant: () -> Unit,
    onOpenFiles: () -> Unit,
    onOpenAgents: () -> Unit = {},
    onOpenAiProviders: () -> Unit = {},
    onReportFileError: (String) -> Unit = {}
) {
    val lang = state.settings.language
    if (state.isLoading) {
        Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
            CircularProgressIndicator()
        }
        return
    }

    val context = LocalContext.current
    val allTasks = state.projects.flatMap { it.tasks }
    val completedTasks = allTasks.count { it.status == TaskStatus.DONE }
    val overallPercent = ProjectProgressCalculator.calculateCompletionPercent(allTasks.map { it.status })
    val factorySummary = state.factoryDashboard
    val zipDeliverables = remember(state.deliverables) {
        state.deliverables.filter { it.format.equals("ZIP", ignoreCase = true) }.take(3)
    }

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
                    text = "${AppStrings.get(lang, "dashboard_sub")}  ·  ${aiState.readyProviders.size} AI READY · ₹0 GUARD",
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

        // Live Factory & Agent Telemetry Section
        item {
            Text(
                text = AppStrings.get(lang, "dashboard_factory_live_header"),
                style = MaterialTheme.typography.titleMedium
            )
            Spacer(Modifier.height(8.dp))
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                MetricTile(
                    label = AppStrings.get(lang, "metric_factory_runs"),
                    value = "${factorySummary.activeRuns}/${factorySummary.completedRuns}",
                    modifier = Modifier.weight(1f)
                )
                MetricTile(
                    label = AppStrings.get(lang, "metric_factory_builds"),
                    value = "${factorySummary.passedBuilds}/${factorySummary.passedBuilds + factorySummary.failedBuilds}",
                    modifier = Modifier.weight(1f)
                )
            }
            Spacer(Modifier.height(8.dp))
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                MetricTile(
                    label = AppStrings.get(lang, "metric_factory_tests"),
                    value = factorySummary.passedTestSuites.toString(),
                    modifier = Modifier.weight(1f)
                )
                MetricTile(
                    label = AppStrings.get(lang, "metric_factory_recoveries"),
                    value = "${factorySummary.verifiedFixesCount}/${factorySummary.totalRecoveryAttempts}",
                    modifier = Modifier.weight(1f)
                )
            }
            Spacer(Modifier.height(8.dp))
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                MetricTile(
                    label = AppStrings.get(lang, "metric_factory_agents"),
                    value = "${factorySummary.activeAgentCount} / ${factorySummary.completedAgentTasks}",
                    modifier = Modifier.weight(1f)
                )
                MetricTile(
                    label = AppStrings.get(lang, "metric_factory_zips"),
                    value = factorySummary.zipDeliverablesCount.toString(),
                    modifier = Modifier.weight(1f)
                )
            }
            if (factorySummary.totalExecutionTimeMs > 0L || factorySummary.pausedQuotaRuns > 0 || factorySummary.failedRuns > 0 || factorySummary.toolchainBlockedRuns > 0) {
                Spacer(Modifier.height(6.dp))
                Text(
                    text = "${AppStrings.get(lang, "metric_factory_exec_time")}: ${factorySummary.totalExecutionTimeMs / 1000}s" +
                        (if (factorySummary.pausedQuotaRuns > 0) " · Quota Paused: ${factorySummary.pausedQuotaRuns}" else "") +
                        (if (factorySummary.interruptedRuns > 0) " · Interrupted: ${factorySummary.interruptedRuns}" else "") +
                        (if (factorySummary.toolchainBlockedRuns > 0) " · SDK Blocked: ${factorySummary.toolchainBlockedRuns}" else "") +
                        (if (factorySummary.failedRuns > 0) " · Failed: ${factorySummary.failedRuns}" else ""),
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }

        // Live AI Providers, Quota & Zero-Cost Guard Card
        item {
            Surface(
                shape = RoundedCornerShape(10.dp),
                color = MaterialTheme.colorScheme.surface,
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.45f))
            ) {
                Column(
                    modifier = Modifier.fillMaxWidth().padding(14.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = AppStrings.get(lang, "dashboard_ai_guard_header"),
                            style = MaterialTheme.typography.titleSmall,
                            color = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.weight(1f)
                        )
                        TextButton(onClick = onOpenAiProviders) {
                            Text(AppStrings.get(lang, "nav_ai_providers"))
                        }
                    }
                    Text(
                        text = "${AppStrings.get(lang, "ai_ready_providers")}: ${aiState.readyProviders.size}  ·  ${AppStrings.get(lang, "ai_working_pass_label")}: ${aiState.totalWorkingModelsCount}",
                        style = MaterialTheme.typography.bodySmall
                    )
                    Text(
                        text = "${AppStrings.get(lang, "quota_requests_est")}: ${aiState.totalRequestEstimate}  ·  ${AppStrings.get(lang, "quota_tokens_rep")}: ${aiState.totalTokensReported}  ·  ${AppStrings.get(lang, "ai_verified_free_badge")}",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
        }

        if (zipDeliverables.isNotEmpty()) {
            item {
                Text(
                    text = AppStrings.get(lang, "dashboard_recent_zips"),
                    style = MaterialTheme.typography.titleMedium
                )
                Spacer(Modifier.height(6.dp))
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    zipDeliverables.forEach { file ->
                        Surface(
                            shape = RoundedCornerShape(10.dp),
                            color = MaterialTheme.colorScheme.surface,
                            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.5f))
                        ) {
                            Row(
                                modifier = Modifier.fillMaxWidth().padding(12.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(
                                        text = file.fileName,
                                        style = MaterialTheme.typography.bodyMedium,
                                        fontWeight = FontWeight.SemiBold,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                    Text(
                                        text = "${file.sizeBytes} B · ${if (file.filePath.startsWith("content://")) AppStrings.get(lang, "saved_in_downloads") else AppStrings.get(lang, "label_local_only")}",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                                IconButton(onClick = {
                                    val res = FileShareHelper.openFile(context, file, AppStrings.get(lang, "open_chooser_title"))
                                    if (res.isFailure) {
                                        onReportFileError(
                                            if (res.exceptionOrNull()?.message == "file_missing_error") "file_missing_error" else "open_failed_no_app"
                                        )
                                    }
                                }) {
                                    Icon(Icons.AutoMirrored.Filled.OpenInNew, contentDescription = AppStrings.get(lang, "open_file"), tint = MaterialTheme.colorScheme.primary)
                                }
                                IconButton(onClick = {
                                    val res = FileShareHelper.shareFile(context, file, AppStrings.get(lang, "share_chooser_title"))
                                    if (res.isFailure) onReportFileError("file_missing_error")
                                }) {
                                    Icon(Icons.Default.Share, contentDescription = AppStrings.get(lang, "share_file"), tint = MaterialTheme.colorScheme.primary)
                                }
                            }
                        }
                    }
                }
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
                OutlinedButton(onClick = onOpenAgents, modifier = Modifier.weight(1f)) {
                    Text(AppStrings.get(lang, "nav_agents"), maxLines = 1, overflow = TextOverflow.Ellipsis)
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
                OutlinedButton(onClick = onOpenFiles, modifier = Modifier.weight(1f)) {
                    Text(AppStrings.get(lang, "nav_files"), maxLines = 1, overflow = TextOverflow.Ellipsis)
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
                    factoryRun = state.factoryRuns[item.project.id],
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
    aiState: AiProviderUiState = AiProviderUiState(),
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
    val factoryRun = state.factoryRuns[projectId]
    val isFactoryActive = projectId in state.activeFactoryProjectIds ||
        factoryRun?.status == FactoryRunStatus.RUNNING ||
        factoryRun?.status == FactoryRunStatus.QUEUED
    var selectedTargetPlatform by remember(projectId) {
        mutableStateOf(factoryRun?.targetPlatform ?: TargetRuntimePlatform.PORTABLE_WEB_APP)
    }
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

        // Autonomous 17-Stage Product Factory Card
        item {
            AutonomousFactoryProjectCard(
                projectId = projectId,
                lang = lang,
                hasReadyAi = aiState.readyProviders.isNotEmpty(),
                hasCooldownAi = aiState.rateLimitedModelCount > 0,
                isActive = isFactoryActive,
                selectedPlatform = selectedTargetPlatform,
                onSelectPlatform = { selectedTargetPlatform = it },
                run = factoryRun,
                onStart = { chosenPlatform, requireApproval ->
                    selectedTargetPlatform = chosenPlatform
                    viewModel.startAutonomousFactory(
                        projectId = projectId,
                        targetPlatform = chosenPlatform,
                        resume = false,
                        requireFounderApproval = requireApproval
                    )
                },
                onResume = { viewModel.resumeAutonomousFactory(projectId) },
                onCancel = { viewModel.cancelAutonomousFactory(projectId) },
                onFounderApproval = { decision, note ->
                    viewModel.submitFounderApproval(projectId, decision, note)
                },
                onOpenZip = { zipDeliverable ->
                    val res = FileShareHelper.openFile(context, zipDeliverable, AppStrings.get(lang, "open_chooser_title"))
                    if (res.isFailure) {
                        viewModel.reportFileActionError(
                            if (res.exceptionOrNull()?.message == "file_missing_error") "file_missing_error" else "open_failed_no_app"
                        )
                    }
                },
                onShareZip = { zipDeliverable ->
                    val res = FileShareHelper.shareFile(context, zipDeliverable, AppStrings.get(lang, "share_chooser_title"))
                    if (res.isFailure) viewModel.reportFileActionError("file_missing_error")
                }
            )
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
    factoryRun: FactoryProjectRun? = null,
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
            if (factoryRun != null) {
                Text(
                    text = "Factory: ${factoryRunStatusLabel(lang, factoryRun.status)} (${factoryRun.stages.count { it.status == StageStatus.COMPLETED || it.status == StageStatus.SKIPPED }}/${factoryRun.stages.size})",
                    style = MaterialTheme.typography.labelSmall,
                    color = if (factoryRun.status == FactoryRunStatus.FAILED) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.primary
                )
            }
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

internal fun factoryRunStatusLabel(lang: AppLanguage, status: FactoryRunStatus): String = when (status) {
    FactoryRunStatus.QUEUED -> AppStrings.get(lang, "factory_status_queued")
    FactoryRunStatus.RUNNING -> AppStrings.get(lang, "factory_status_running")
    FactoryRunStatus.AWAITING_FOUNDER_APPROVAL -> AppStrings.get(lang, "factory_status_awaiting_approval")
    FactoryRunStatus.PAUSED_QUOTA -> AppStrings.get(lang, "factory_status_paused_quota")
    FactoryRunStatus.INTERRUPTED -> AppStrings.get(lang, "factory_status_interrupted")
    FactoryRunStatus.COMPLETED -> AppStrings.get(lang, "factory_status_completed")
    FactoryRunStatus.BUILD_BLOCKED_TOOLCHAIN -> AppStrings.get(lang, "factory_status_toolchain_blocked")
    FactoryRunStatus.FAILED -> AppStrings.get(lang, "factory_status_failed")
    FactoryRunStatus.CANCELLED -> AppStrings.get(lang, "factory_status_cancelled")
}

@Composable
private fun AutonomousFactoryProjectCard(
    projectId: Long,
    lang: AppLanguage,
    hasReadyAi: Boolean,
    hasCooldownAi: Boolean = false,
    isActive: Boolean,
    selectedPlatform: TargetRuntimePlatform,
    onSelectPlatform: (TargetRuntimePlatform) -> Unit,
    run: FactoryProjectRun?,
    onStart: (TargetRuntimePlatform, Boolean) -> Unit,
    onResume: () -> Unit,
    onCancel: () -> Unit,
    onFounderApproval: (FounderApprovalStatus, String) -> Unit,
    onOpenZip: (DeliverableFileEntity) -> Unit,
    onShareZip: (DeliverableFileEntity) -> Unit
) {
    var showAllStages by remember(projectId) { mutableStateOf(false) }
    var showArtifacts by remember(projectId) { mutableStateOf(false) }
    var showPlatformPrompt by remember(projectId) { mutableStateOf(false) }
    var requireApprovalGate by remember(projectId) { mutableStateOf(run?.requireFounderApproval ?: false) }
    var approvalNote by remember(projectId) { mutableStateOf("") }
    var pendingDialogPlatform by remember(projectId, selectedPlatform) { mutableStateOf(selectedPlatform) }
    val isResumable = run != null && (run.status == FactoryRunStatus.PAUSED_QUOTA || run.status == FactoryRunStatus.INTERRUPTED)
    val isAwaitingApproval = run?.status == FactoryRunStatus.AWAITING_FOUNDER_APPROVAL

    fun platformLabel(platform: TargetRuntimePlatform): String = when (platform) {
        TargetRuntimePlatform.PORTABLE_WEB_APP -> AppStrings.get(lang, "factory_platform_web")
        TargetRuntimePlatform.ANDROID_NATIVE_KOTLIN -> AppStrings.get(lang, "factory_platform_android_native")
        TargetRuntimePlatform.PYTHON_CLI_DESKTOP -> AppStrings.get(lang, "factory_platform_python_cli")
        TargetRuntimePlatform.ANDROID_BLUEPRINT_WITH_WEB_COMPANION -> AppStrings.get(lang, "factory_platform_android_blueprint")
    }

    if (showPlatformPrompt) {
        AlertDialog(
            onDismissRequest = { showPlatformPrompt = false },
            title = { Text(AppStrings.get(lang, "factory_pick_type_title")) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(
                        text = AppStrings.get(lang, "factory_pick_type_sub"),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    TargetRuntimePlatform.entries.forEach { platform ->
                        val isSelected = pendingDialogPlatform == platform
                        Surface(
                            onClick = { pendingDialogPlatform = platform },
                            shape = RoundedCornerShape(10.dp),
                            color = if (isSelected) MaterialTheme.colorScheme.primary.copy(alpha = 0.16f) else MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.45f),
                            border = BorderStroke(
                                width = if (isSelected) 1.5.dp else 1.dp,
                                color = if (isSelected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outline.copy(alpha = 0.45f)
                            )
                        ) {
                            Row(
                                modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 10.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                Text(
                                    text = if (isSelected) "●" else "○",
                                    color = if (isSelected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
                                    style = MaterialTheme.typography.titleMedium
                                )
                                Text(
                                    text = platformLabel(platform),
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = if (isSelected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface
                                )
                            }
                        }
                    }
                }
            },
            confirmButton = {
                Button(
                    onClick = {
                        showPlatformPrompt = false
                        onSelectPlatform(pendingDialogPlatform)
                        onStart(pendingDialogPlatform, requireApprovalGate)
                    }
                ) {
                    Text(AppStrings.get(lang, "factory_confirm_build_btn"))
                }
            },
            dismissButton = {
                TextButton(onClick = { showPlatformPrompt = false }) {
                    Text(AppStrings.get(lang, "cancel"))
                }
            }
        )
    }

    Surface(
        shape = RoundedCornerShape(12.dp),
        color = MaterialTheme.colorScheme.surface,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.55f))
    ) {
        Column(
            modifier = Modifier.fillMaxWidth().padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Text(
                text = AppStrings.get(lang, "factory_section_title"),
                style = MaterialTheme.typography.titleMedium,
                color = MaterialTheme.colorScheme.primary
            )
            Text(
                text = AppStrings.get(lang, "factory_section_sub"),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )

            // Application Type selector (full-width wrapped items so labels are never clipped on small screens)
            Text(
                text = AppStrings.get(lang, "factory_platform_label"),
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                TargetRuntimePlatform.entries.forEach { platform ->
                    val isSelected = selectedPlatform == platform
                    FilterChip(
                        selected = isSelected,
                        onClick = { if (!isActive) onSelectPlatform(platform) },
                        modifier = Modifier.fillMaxWidth(),
                        label = { Text(platformLabel(platform)) }
                    )
                }
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = AppStrings.get(lang, "factory_require_approval_toggle"),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.weight(1f)
                )
                Switch(
                    checked = requireApprovalGate,
                    onCheckedChange = { if (!isActive) requireApprovalGate = it }
                )
            }

            if (!hasReadyAi && !isActive) {
                Text(
                    text = if (hasCooldownAi) {
                        AppStrings.get(lang, "factory_ai_cooling_down_warning")
                    } else {
                        AppStrings.get(lang, "factory_no_ai_warning")
                    },
                    style = MaterialTheme.typography.bodySmall,
                    color = if (hasCooldownAi) MaterialTheme.colorScheme.tertiary else MaterialTheme.colorScheme.error
                )
            }

            if (isAwaitingApproval && run != null) {
                Surface(
                    shape = RoundedCornerShape(10.dp),
                    color = MaterialTheme.colorScheme.surfaceVariant,
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.primary)
                ) {
                    Column(
                        modifier = Modifier.fillMaxWidth().padding(12.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Text(
                            text = AppStrings.get(lang, "factory_approval_gate_title"),
                            style = MaterialTheme.typography.titleSmall,
                            color = MaterialTheme.colorScheme.primary
                        )
                        if (run.pendingApprovalSummary.isNotBlank()) {
                            Text(
                                text = run.pendingApprovalSummary,
                                style = MaterialTheme.typography.bodySmall
                            )
                        }
                        OutlinedTextField(
                            value = approvalNote,
                            onValueChange = { approvalNote = it },
                            placeholder = { Text(AppStrings.get(lang, "factory_revision_hint")) },
                            singleLine = true,
                            modifier = Modifier.fillMaxWidth()
                        )
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            Button(
                                onClick = { onFounderApproval(FounderApprovalStatus.APPROVED, approvalNote) },
                                enabled = hasReadyAi,
                                modifier = Modifier.weight(1f)
                            ) {
                                Text(AppStrings.get(lang, "factory_approve_btn"))
                            }
                            OutlinedButton(
                                onClick = { onFounderApproval(FounderApprovalStatus.REVISION_REQUESTED, approvalNote) },
                                enabled = hasReadyAi
                            ) {
                                Text(AppStrings.get(lang, "factory_revision_btn"))
                            }
                            OutlinedButton(
                                onClick = { onFounderApproval(FounderApprovalStatus.REJECTED, approvalNote) }
                            ) {
                                Text(AppStrings.get(lang, "factory_reject_btn"))
                            }
                        }
                    }
                }
            }

            // Action controls
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                if (isActive) {
                    Button(onClick = {}, enabled = false, modifier = Modifier.weight(1f)) {
                        CircularProgressIndicator(modifier = Modifier.size(16.dp), strokeWidth = 2.dp)
                        Spacer(Modifier.width(8.dp))
                        Text(AppStrings.get(lang, "factory_status_running"))
                    }
                    OutlinedButton(onClick = onCancel) {
                        Text(AppStrings.get(lang, "factory_cancel_btn"))
                    }
                } else if (isResumable) {
                    Button(
                        onClick = onResume,
                        enabled = hasReadyAi,
                        modifier = Modifier.weight(1f)
                    ) {
                        Icon(Icons.Default.Refresh, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(6.dp))
                        Text(AppStrings.get(lang, "factory_resume_btn"))
                    }
                    OutlinedButton(onClick = onCancel) {
                        Text(AppStrings.get(lang, "factory_cancel_btn"))
                    }
                } else {
                    Button(
                        onClick = {
                            pendingDialogPlatform = selectedPlatform
                            showPlatformPrompt = true
                        },
                        enabled = hasReadyAi,
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Icon(Icons.Default.PlayArrow, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(6.dp))
                        Text(
                            if (run != null) AppStrings.get(lang, "factory_rerun_btn")
                            else AppStrings.get(lang, "factory_start_btn")
                        )
                    }
                }
            }

            if (run != null) {
                HorizontalDivider(color = MaterialTheme.colorScheme.outline.copy(alpha = 0.35f))

                val finishedStages = run.stages.count { it.status == StageStatus.COMPLETED || it.status == StageStatus.SKIPPED }
                Text(
                    text = "${factoryRunStatusLabel(lang, run.status)} · $finishedStages/${run.stages.size} · ${run.totalDurationMs / 1000}s · ${run.totalTokensUsed} tok",
                    style = MaterialTheme.typography.labelMedium,
                    color = when (run.status) {
                        FactoryRunStatus.FAILED -> MaterialTheme.colorScheme.error
                        FactoryRunStatus.BUILD_BLOCKED_TOOLCHAIN -> MaterialTheme.colorScheme.tertiary
                        else -> MaterialTheme.colorScheme.primary
                    }
                )
                run.deliveryStatus?.let { dStatus ->
                    Text(
                        text = "Delivery Stage: ${dStatus.name}",
                        style = MaterialTheme.typography.labelSmall,
                        color = when (dStatus) {
                            FactoryDeliveryStageStatus.BUILD_FAILED -> MaterialTheme.colorScheme.error
                            FactoryDeliveryStageStatus.BUILD_BLOCKED_TOOLCHAIN -> MaterialTheme.colorScheme.tertiary
                            else -> MaterialTheme.colorScheme.secondary
                        }
                    )
                }
                if (run.usedAiProviderName.isNotBlank()) {
                    Text(
                        text = "${run.usedAiProviderName} · ${run.usedAiModelId} · Est. $${"%.4f".format(run.estimatedCostUsd)}",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                if (run.lastErrorSummary.isNotBlank() && run.status != FactoryRunStatus.COMPLETED) {
                    Text(
                        text = run.lastErrorSummary,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.error
                    )
                }

                // ZIP Artifact open/share
                if (run.zipDeliverablePath.isNotBlank() && run.zipFileName.isNotBlank()) {
                    val zipEntity = DeliverableFileEntity(
                        projectId = projectId,
                        fileName = run.zipFileName,
                        filePath = run.zipDeliverablePath,
                        format = "ZIP",
                        sizeBytes = run.zipSizeBytes
                    )
                    Surface(
                        shape = RoundedCornerShape(10.dp),
                        color = MaterialTheme.colorScheme.surfaceVariant,
                        border = BorderStroke(1.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.5f))
                    ) {
                        Column(modifier = Modifier.fillMaxWidth().padding(10.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            Text(
                                text = AppStrings.get(lang, "factory_zip_ready_header"),
                                style = MaterialTheme.typography.labelMedium,
                                color = MaterialTheme.colorScheme.primary
                            )
                            Text(
                                text = "${run.zipFileName} (${run.zipSizeBytes} B)",
                                style = MaterialTheme.typography.bodyMedium,
                                fontWeight = FontWeight.SemiBold
                            )
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                Button(onClick = { onOpenZip(zipEntity) }) {
                                    Icon(Icons.AutoMirrored.Filled.OpenInNew, contentDescription = null, modifier = Modifier.size(16.dp))
                                    Spacer(Modifier.width(6.dp))
                                    Text(AppStrings.get(lang, "factory_open_zip"))
                                }
                                OutlinedButton(onClick = { onShareZip(zipEntity) }) {
                                    Icon(Icons.Default.Share, contentDescription = null, modifier = Modifier.size(16.dp))
                                    Spacer(Modifier.width(6.dp))
                                    Text(AppStrings.get(lang, "factory_share_zip"))
                                }
                            }
                        }
                    }
                }

                // Build Report
                run.buildReport?.let { build ->
                    Surface(
                        shape = RoundedCornerShape(8.dp),
                        color = MaterialTheme.colorScheme.background.copy(alpha = 0.4f),
                        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.35f))
                    ) {
                        Column(modifier = Modifier.fillMaxWidth().padding(10.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                Icon(Icons.Default.Build, contentDescription = null, modifier = Modifier.size(16.dp), tint = MaterialTheme.colorScheme.primary)
                                Text(
                                    text = "${AppStrings.get(lang, "factory_build_report_header")}: ${if (build.passed) "PASS" else "FAIL"}",
                                    style = MaterialTheme.typography.labelMedium,
                                    color = if (build.passed) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.error
                                )
                            }
                            Text(text = build.summary, style = MaterialTheme.typography.bodySmall)
                            Text(
                                text = "Toolchain: ${build.nativeToolchainStatus}",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                            build.diagnostics.take(3).forEach { diag ->
                                Text(
                                    text = "• ${diag.filePath}:${diag.lineNumber} [${diag.category}] ${diag.message}",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.error
                                )
                            }
                        }
                    }
                }

                // Gradle Native Build Report
                run.gradleBuildReport?.let { gradle ->
                    Surface(
                        shape = RoundedCornerShape(8.dp),
                        color = MaterialTheme.colorScheme.background.copy(alpha = 0.4f),
                        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.35f))
                    ) {
                        Column(modifier = Modifier.fillMaxWidth().padding(10.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                            Text(
                                text = "${AppStrings.get(lang, "factory_gradle_build_header")}: ${gradle.status.name}",
                                style = MaterialTheme.typography.labelMedium,
                                color = if (gradle.assemblePassed) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.tertiary
                            )
                            Text(text = gradle.summary, style = MaterialTheme.typography.bodySmall)
                            if (gradle.executed) {
                                Text(
                                    text = "assemble=${gradle.assemblePassed} · test=${gradle.unitTestPassed}/${gradle.unitTestTotal} · lintErrors=${gradle.lintErrorCount} warnings=${gradle.lintWarningCount}",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        }
                    }
                }

                // APK Verification & Device Install Report
                run.apkReport?.let { apk ->
                    Surface(
                        shape = RoundedCornerShape(8.dp),
                        color = MaterialTheme.colorScheme.background.copy(alpha = 0.4f),
                        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.35f))
                    ) {
                        Column(modifier = Modifier.fillMaxWidth().padding(10.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                            Text(
                                text = "${AppStrings.get(lang, "factory_apk_verification_header")}: ${apk.status.name}",
                                style = MaterialTheme.typography.labelMedium,
                                color = if (apk.verified) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.tertiary
                            )
                            if (apk.apkFileName.isNotBlank()) {
                                Text(
                                    text = "${apk.apkFileName} (${apk.apkSizeBytes} B) · sha256=${apk.apkSha256.take(12)}...",
                                    style = MaterialTheme.typography.labelSmall
                                )
                                Text(
                                    text = "appId=${apk.applicationId} · sdk=${apk.minSdk}/${apk.targetSdk} · runIdMatch=${apk.runIdMatched} · device=${apk.deviceInstallStatus.name}",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            } else {
                                Text(
                                    text = apk.summary.ifBlank { apk.failureReason },
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        }
                    }
                }

                // Test Report
                run.testReport?.let { tests ->
                    Surface(
                        shape = RoundedCornerShape(8.dp),
                        color = MaterialTheme.colorScheme.background.copy(alpha = 0.4f),
                        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.35f))
                    ) {
                        Column(modifier = Modifier.fillMaxWidth().padding(10.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                            Text(
                                text = "${AppStrings.get(lang, "factory_test_report_header")}: ${tests.passedTests}/${tests.totalTests} PASS",
                                style = MaterialTheme.typography.labelMedium,
                                color = if (tests.passed) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.error
                            )
                            tests.cases.forEach { tc ->
                                Text(
                                    text = "${if (tc.passed) "[PASS]" else "[FAIL]"} ${tc.name}",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = if (tc.passed) MaterialTheme.colorScheme.onSurfaceVariant else MaterialTheme.colorScheme.error
                                )
                            }
                        }
                    }
                }

                // Security Report
                run.securityReport?.let { sec ->
                    Surface(
                        shape = RoundedCornerShape(8.dp),
                        color = MaterialTheme.colorScheme.background.copy(alpha = 0.4f),
                        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.35f))
                    ) {
                        Column(modifier = Modifier.fillMaxWidth().padding(10.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                Icon(Icons.Default.Security, contentDescription = null, modifier = Modifier.size(16.dp), tint = MaterialTheme.colorScheme.primary)
                                Text(
                                    text = "${AppStrings.get(lang, "factory_security_report_header")}: ${if (sec.passed) "PASS" else "BLOCKED"}",
                                    style = MaterialTheme.typography.labelMedium,
                                    color = if (sec.passed) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.error
                                )
                            }
                            Text(
                                text = "Files scanned: ${sec.scannedFilesCount} · Secrets blocked: ${sec.blockedSecretsCount} · Path sandbox: ${sec.pathTraversalBlocked}",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                            sec.findings.take(3).forEach { f ->
                                Text(
                                    text = "• ${f.filePath}: ${f.category} (${f.detail})",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.error
                                )
                            }
                        }
                    }
                }

                // Recovery History
                if (run.recoveryHistory.isNotEmpty()) {
                    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        Text(
                            text = "${AppStrings.get(lang, "factory_recovery_header")} (${run.recoveryHistory.size})",
                            style = MaterialTheme.typography.labelMedium
                        )
                        run.recoveryHistory.forEach { rec ->
                            Text(
                                text = "#${rec.attemptNumber} [${rec.outcome}] ${rec.errorCategory}: ${rec.appliedFixSummary}",
                                style = MaterialTheme.typography.labelSmall,
                                color = if (rec.outcome == "VERIFIED_FIX") MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.error
                            )
                        }
                    }
                }

                // Generated Workspace Files
                if (run.artifacts.isNotEmpty()) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = "${AppStrings.get(lang, "factory_artifacts_header")} (${run.artifacts.size})",
                            style = MaterialTheme.typography.labelMedium
                        )
                        TextButton(onClick = { showArtifacts = !showArtifacts }) {
                            Text(AppStrings.get(lang, if (showArtifacts) "ai_hide_list" else "ai_show_list"))
                        }
                    }
                    if (showArtifacts) {
                        Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                            run.artifacts.forEach { art ->
                                Text(
                                    text = "• ${art.relativePath} (${art.sizeBytes} B · ${art.lineCount} lines)",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        }
                    }
                }

                // 17-Stage Execution Pipeline
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = AppStrings.get(lang, "factory_stages_header"),
                        style = MaterialTheme.typography.labelMedium
                    )
                    TextButton(onClick = { showAllStages = !showAllStages }) {
                        Text(AppStrings.get(lang, if (showAllStages) "ai_hide_list" else "ai_show_list"))
                    }
                }
                val visibleStages = if (showAllStages) {
                    run.stages
                } else {
                    run.stages.filter { it.status == StageStatus.RUNNING || it.status == StageStatus.FAILED || it.status == StageStatus.PAUSED_QUOTA }
                        .ifEmpty { run.stages.takeLast(3) }
                }
                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    visibleStages.forEach { st ->
                        val title = if (lang == AppLanguage.MARATHI) st.stage.titleMr else st.stage.titleEn
                        val agentName = if (lang == AppLanguage.MARATHI) st.assignedAgent.titleMr else st.assignedAgent.titleEn
                        Text(
                            text = "${st.stage.order}. $title [${st.status.name}] · $agentName",
                            style = MaterialTheme.typography.labelSmall,
                            color = when (st.status) {
                                StageStatus.FAILED -> MaterialTheme.colorScheme.error
                                StageStatus.COMPLETED -> MaterialTheme.colorScheme.primary
                                StageStatus.RUNNING -> MaterialTheme.colorScheme.secondary
                                else -> MaterialTheme.colorScheme.onSurfaceVariant
                            }
                        )
                        val note = st.errorDetail.ifBlank { st.outputSummary }
                        if (note.isNotBlank()) {
                            Text(
                                text = "   $note",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 2,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }
                }
            }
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
