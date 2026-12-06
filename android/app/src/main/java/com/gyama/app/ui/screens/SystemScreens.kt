package com.gyama.app.ui.screens

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.OpenInNew
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.Share
import androidx.compose.material.icons.filled.Visibility
import androidx.compose.material.icons.filled.VisibilityOff
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.gyama.app.core.domain.AppLanguage
import com.gyama.app.core.export.FileShareHelper
import com.gyama.app.core.factory.AgentExecutionStatus
import com.gyama.app.core.factory.AgentRoleRegistry
import com.gyama.app.core.factory.FactoryAgentRole
import com.gyama.app.core.factory.FactoryRunStatus
import com.gyama.app.core.factory.StageStatus
import com.gyama.app.core.future.FreeResourceCatalog
import com.gyama.app.core.future.LiveCompanyAgentCatalog
import com.gyama.app.core.future.ModuleConnectionState
import com.gyama.app.core.device.ResourceEnvironmentSnapshot
import com.gyama.app.core.device.ToolInstallStatus
import com.gyama.app.core.device.ToolPlatformScope
import com.gyama.app.core.future.CustomResourceDraft
import com.gyama.app.core.future.CustomResourceValidator
import com.gyama.app.core.future.DeliveryCapabilityKind
import com.gyama.app.core.future.DeliveryCapabilityLevel
import com.gyama.app.core.future.DeliveryCapabilityResolver
import com.gyama.app.core.future.GeneralResourceGroup
import com.gyama.app.core.localization.AppStrings
import com.gyama.app.data.local.entity.GeneralResourceState
import com.gyama.app.data.local.entity.ResourceConnectionState
import com.gyama.app.data.local.entity.ResourcePlatformScope
import com.gyama.app.data.local.entity.ResourceRegisterCategory
import com.gyama.app.data.local.entity.ResourceRegisterEntity
import com.gyama.app.ui.viewmodel.AiProviderUiState
import com.gyama.app.ui.viewmodel.ExportFeedbackState
import com.gyama.app.ui.viewmodel.GyamaUiState
import com.gyama.app.ui.viewmodel.GyamaViewModel

// 7. AGENT MONITOR SCREEN (LIVE 9-AGENT COMPANY STATUS & PIPELINE RUNS)
@Composable
fun AgentMonitorScreen(
    state: GyamaUiState,
    aiState: AiProviderUiState = AiProviderUiState(),
    viewModel: GyamaViewModel? = null,
    onOpenProjectDetail: (Long) -> Unit = {}
) {
    val lang = state.settings.language
    val hasReadyAi = aiState.readyProviders.isNotEmpty()
    val modulesById = LiveCompanyAgentCatalog.resolveModules(hasReadyAi).associateBy { it.id }
    val runs = state.factoryRuns.values.sortedByDescending { it.updatedAtMillis }

    fun moduleIdForRole(role: FactoryAgentRole): String = when (role) {
        FactoryAgentRole.EXECUTIVE_AI -> "executive_ai"
        FactoryAgentRole.PRODUCT_AGENT -> "product_agent"
        FactoryAgentRole.RESEARCH_AGENT -> "research_agent"
        FactoryAgentRole.PLANNING_AGENT -> "planning_agent"
        FactoryAgentRole.UI_UX_DESIGNER_AGENT -> "ui_ux_designer_agent"
        FactoryAgentRole.FRONTEND_AGENT -> "frontend_agent"
        FactoryAgentRole.BACKEND_AGENT -> "backend_agent"
        FactoryAgentRole.DATABASE_AGENT -> "database_agent"
        FactoryAgentRole.QA_AGENT -> "qa_agent"
        FactoryAgentRole.SECURITY_AGENT -> "security_agent"
        FactoryAgentRole.DEVOPS_CI_AGENT -> "devops_ci_agent"
        FactoryAgentRole.RELEASE_DEPLOY_AGENT -> "release_deploy_agent"
        FactoryAgentRole.LIFECYCLE_MAINTENANCE_AGENT -> "lifecycle_maintenance_agent"
        FactoryAgentRole.COMPLIANCE_FINANCE_AGENT -> "compliance_finance_agent"
        FactoryAgentRole.SELF_AUDIT_AGENT -> "self_audit_agent"
    }

    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        item {
            Surface(
                shape = RoundedCornerShape(10.dp),
                color = MaterialTheme.colorScheme.surface,
                border = BorderStroke(
                    1.dp,
                    if (hasReadyAi) MaterialTheme.colorScheme.primary.copy(alpha = 0.6f)
                    else MaterialTheme.colorScheme.outline
                )
            ) {
                Column(
                    modifier = Modifier.fillMaxWidth().padding(14.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    Text(
                        text = AppStrings.get(lang, "agents_live_header"),
                        style = MaterialTheme.typography.titleMedium,
                        color = if (hasReadyAi) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface
                    )
                    Text(
                        text = AppStrings.get(lang, "agents_live_sub"),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Text(
                        text = "${AppStrings.get(lang, "ai_ready_providers")}: ${aiState.readyProviders.size} · ${AppStrings.get(lang, "agents_tasks_label")}: ${state.factoryDashboard.completedAgentTasks}",
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.primary
                    )
                }
            }
        }

        items(FactoryAgentRole.entries, key = { it.name }) { role ->
            val module = modulesById[moduleIdForRole(role)]
            val contract = AgentRoleRegistry.contracts[role]
            val roleExecutions = runs.mapNotNull { r -> r.agentExecutions.firstOrNull { it.role == role } }
            val latestExec = roleExecutions.maxByOrNull { it.updatedAtMillis }
            val totalDone = roleExecutions.sumOf { it.completedTasks }
            val totalTokens = roleExecutions.sumOf { it.tokensUsed }
            val connectionLabel = when (module?.state) {
                ModuleConnectionState.CONNECTED -> AppStrings.get(lang, "agents_state_connected")
                ModuleConnectionState.LOCAL_ONLY -> AppStrings.get(lang, "label_local_only")
                else -> AppStrings.get(lang, "label_not_connected")
            }
            val liveExecStatus = latestExec?.status ?: AgentExecutionStatus.IDLE

            Surface(
                shape = RoundedCornerShape(10.dp),
                color = MaterialTheme.colorScheme.surface,
                border = BorderStroke(
                    1.dp,
                    when (liveExecStatus) {
                        AgentExecutionStatus.RUNNING -> MaterialTheme.colorScheme.primary
                        AgentExecutionStatus.FAILED -> MaterialTheme.colorScheme.error.copy(alpha = 0.6f)
                        else -> MaterialTheme.colorScheme.outline.copy(alpha = 0.5f)
                    }
                )
            ) {
                Column(
                    modifier = Modifier.fillMaxWidth().padding(14.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    Text(
                        text = if (lang == AppLanguage.MARATHI) role.titleMr else role.titleEn,
                        style = MaterialTheme.typography.titleMedium
                    )
                    Text(
                        text = "$connectionLabel  ·  ${liveExecStatus.name}  ·  ${AppStrings.get(lang, "agents_tasks_label")}: $totalDone" +
                            (if (totalTokens > 0L) "  ·  ${totalTokens} tok" else ""),
                        style = MaterialTheme.typography.labelMedium,
                        color = if (liveExecStatus == AgentExecutionStatus.FAILED) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.primary
                    )
                    if (module != null) {
                        Text(
                            text = if (lang == AppLanguage.MARATHI) module.roleMr else module.roleEn,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    if (!latestExec?.lastSummary.isNullOrBlank()) {
                        Text(
                            text = latestExec?.lastSummary.orEmpty(),
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis
                        )
                    } else if (contract != null) {
                        Text(
                            text = "Contract: ${contract.outputs.joinToString(", ")}",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            }
        }

        item {
            HorizontalDivider(color = MaterialTheme.colorScheme.outline.copy(alpha = 0.4f))
            Spacer(Modifier.height(6.dp))
            Text(
                text = AppStrings.get(lang, "agents_pipeline_runs_header"),
                style = MaterialTheme.typography.titleMedium
            )
        }

        if (runs.isEmpty()) {
            item {
                Text(
                    text = AppStrings.get(lang, "agents_no_runs_yet"),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        } else {
            items(runs, key = { it.runId }) { run ->
                val doneStages = run.stages.count { it.status == StageStatus.COMPLETED || it.status == StageStatus.SKIPPED }
                val isResumable = run.status == FactoryRunStatus.PAUSED_QUOTA || run.status == FactoryRunStatus.INTERRUPTED
                val isRunning = run.status == FactoryRunStatus.RUNNING || run.projectId in state.activeFactoryProjectIds

                Surface(
                    shape = RoundedCornerShape(10.dp),
                    color = MaterialTheme.colorScheme.surface,
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.5f))
                ) {
                    Column(
                        modifier = Modifier.fillMaxWidth().padding(14.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Text(
                            text = run.projectName,
                            style = MaterialTheme.typography.titleMedium
                        )
                        Text(
                            text = "${factoryRunStatusLabel(lang, run.status)} · $doneStages/${run.stages.size} · ${run.totalDurationMs / 1000}s · ${run.totalTokensUsed} tok",
                            style = MaterialTheme.typography.labelMedium,
                            color = if (run.status == FactoryRunStatus.FAILED) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.primary
                        )
                        if (run.lastErrorSummary.isNotBlank() && run.status != FactoryRunStatus.COMPLETED) {
                            Text(
                                text = run.lastErrorSummary,
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.error,
                                maxLines = 2,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            OutlinedButton(onClick = { onOpenProjectDetail(run.projectId) }) {
                                Text(AppStrings.get(lang, "nav_project_details"))
                            }
                            if (viewModel != null && isResumable) {
                                Button(
                                    onClick = { viewModel.resumeAutonomousFactory(run.projectId) },
                                    enabled = hasReadyAi
                                ) {
                                    Text(AppStrings.get(lang, "factory_resume_btn"))
                                }
                            } else if (viewModel != null && isRunning) {
                                OutlinedButton(onClick = { viewModel.cancelAutonomousFactory(run.projectId) }) {
                                    Text(AppStrings.get(lang, "factory_cancel_btn"))
                                }
                            }
                        }
                    }
                }
            }
        }
        item {
            HorizontalDivider(color = MaterialTheme.colorScheme.outline.copy(alpha = 0.4f))
            Spacer(Modifier.height(6.dp))
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = AppStrings.get(lang, "agents_self_audit_header"),
                    style = MaterialTheme.typography.titleMedium
                )
                if (viewModel != null) {
                    OutlinedButton(onClick = { viewModel.runSelfAudit() }) {
                        Text(AppStrings.get(lang, "agents_run_self_audit_btn"))
                    }
                }
            }
        }

        val latestAudit = state.selfAuditReports.firstOrNull()
        if (latestAudit != null) {
            item {
                Surface(
                    shape = RoundedCornerShape(10.dp),
                    color = MaterialTheme.colorScheme.surface,
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.45f))
                ) {
                    Column(modifier = Modifier.fillMaxWidth().padding(14.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        Text(
                            text = "Runs: ${latestAudit.totalRunsAnalyzed} · Completion: ${latestAudit.completionRatePercent}% · Verified Fix Rate: ${latestAudit.verifiedFixRatePercent}% · Avg Fixes: ${latestAudit.avgFixAttempts}",
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.primary
                        )
                        Text(
                            text = "Top Failures: ${latestAudit.topFailureCategories}",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        Text(
                            text = latestAudit.recommendations,
                            style = MaterialTheme.typography.bodySmall
                        )
                    }
                }
            }
        }

        if (state.projectMemories.isNotEmpty()) {
            item {
                Text(
                    text = AppStrings.get(lang, "agents_project_memory_header"),
                    style = MaterialTheme.typography.titleMedium
                )
            }
            items(state.projectMemories, key = { it.id }) { mem ->
                Surface(
                    shape = RoundedCornerShape(10.dp),
                    color = MaterialTheme.colorScheme.surface,
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.5f))
                ) {
                    Column(modifier = Modifier.fillMaxWidth().padding(14.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                text = "${mem.versionTag} · ${mem.maintenanceStatus}",
                                style = MaterialTheme.typography.labelMedium,
                                color = MaterialTheme.colorScheme.primary
                            )
                            if (viewModel != null) {
                                OutlinedButton(onClick = { viewModel.checkProjectHealth(mem.projectId) }) {
                                    Text(AppStrings.get(lang, "agents_health_check_btn"))
                                }
                            }
                        }
                        Text(text = mem.summary, style = MaterialTheme.typography.bodySmall)
                        Text(
                            text = mem.architectureDecisions,
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        val hc = state.lastLifecycleHealthResult
                        if (hc != null && hc.projectId == mem.projectId) {
                            Text(
                                text = hc.summary,
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.secondary
                            )
                        }
                    }
                }
            }
        }
    }
}

// 8. FREE RESOURCES SCREEN (FIVE ZERO-COST REGISTERS, DEPLOYMENT TARGETS & CLOUD CI)
@Composable
fun FreeResourcesScreen(
    state: GyamaUiState,
    aiState: AiProviderUiState,
    viewModel: GyamaViewModel? = null,
    onOpenAiProviders: () -> Unit
) {
    val lang = state.settings.language
    var patInput by remember { mutableStateOf("") }
    var repoSlug by remember { mutableStateOf("kalpeshpatil4694/Gyama-ai-studio-") }
    var workflowFile by remember { mutableStateOf("build-android-apk.yml") }
    var branchRef by remember { mutableStateOf("main") }
    val latestRun = state.factoryRuns.values.maxByOrNull { it.updatedAtMillis }
    val deployTargets = remember(latestRun, state.hasGitHubActionsPat) {
        FreeResourceCatalog.resolveDeploymentTargets(latestRun, state.hasGitHubActionsPat)
    }

    // Batch 2B: measured environment, custom resource CRUD state and PAT reveal toggle.
    val environment: ResourceEnvironmentSnapshot? = viewModel
        ?.environmentSnapshot
        ?.collectAsStateWithLifecycle()
        ?.value
    val customMessage: String? = viewModel
        ?.customResourceMessage
        ?.collectAsStateWithLifecycle()
        ?.value
    var patVisible by remember { mutableStateOf(false) }
    var showCustomDialog by remember { mutableStateOf(false) }
    var editingCustom by remember { mutableStateOf<ResourceRegisterEntity?>(null) }
    val customResources = state.resourceRegisters.filter { it.isCustom }

    if (showCustomDialog) {
        CustomResourceDialog(
            initial = editingCustom,
            onDismiss = {
                showCustomDialog = false
                editingCustom = null
            },
            onSave = { draft ->
                if (editingCustom == null) {
                    viewModel?.addCustomResource(draft)
                } else {
                    viewModel?.editCustomResource(draft)
                }
                showCustomDialog = false
                editingCustom = null
            }
        )
    }

    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        item {
            Text(
                text = AppStrings.get(lang, "resources_desc"),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
        item {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Button(
                    onClick = onOpenAiProviders,
                    modifier = Modifier.weight(1f)
                ) {
                    Text(AppStrings.get(lang, "ai_manage_providers"))
                }
                if (viewModel != null) {
                    OutlinedButton(onClick = { viewModel.refreshFreeResources(probeRemote = true) }) {
                        Text(AppStrings.get(lang, "resources_refresh_btn"))
                    }
                }
            }
        }

        // Hardware & storage summary (real measured values only)
        item {
            HardwareSummaryCard(environment, lang)
        }

        // Tools & Software detection summary
        item {
            ToolsSummaryCard(environment, lang)
        }

        // Delivery capability separation: ZIP export vs web packaging vs APK build vs APK verification
        item {
            DeliveryCapabilitiesCard(environment, latestRun?.zipDeliverablePath?.isNotBlank() == true, latestRun?.apkReport?.verified == true)
        }

        // Cloud APK Build Delegation (GitHub Actions)
        if (viewModel != null) {
            item {
                Surface(
                    shape = RoundedCornerShape(10.dp),
                    color = MaterialTheme.colorScheme.surface,
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.55f))
                ) {
                    Column(
                        modifier = Modifier.fillMaxWidth().padding(14.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Text(
                            text = AppStrings.get(lang, "resources_cloud_ci_header"),
                            style = MaterialTheme.typography.titleMedium,
                            color = MaterialTheme.colorScheme.primary
                        )
                        Text(
                            text = if (state.hasGitHubActionsPat) "PAT: CONFIGURED (Encrypted)" else "PAT: CONFIG_REQUIRED",
                            style = MaterialTheme.typography.labelMedium,
                            color = if (state.hasGitHubActionsPat) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.tertiary
                        )
                        OutlinedTextField(
                            value = patInput,
                            onValueChange = { patInput = it },
                            placeholder = { Text("GitHub Fine-Grained PAT (github_pat_...)") },
                            singleLine = true,
                            visualTransformation = if (patVisible) {
                                VisualTransformation.None
                            } else {
                                PasswordVisualTransformation()
                            },
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
                            trailingIcon = {
                                IconButton(onClick = { patVisible = !patVisible }) {
                                    Icon(
                                        imageVector = if (patVisible) {
                                            Icons.Filled.VisibilityOff
                                        } else {
                                            Icons.Filled.Visibility
                                        },
                                        contentDescription = if (patVisible) "Hide token" else "Reveal token"
                                    )
                                }
                            },
                            modifier = Modifier.fillMaxWidth()
                        )
                        Text(
                            text = "Token is masked by default, stored only in the encrypted vault and never logged or exported.",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            Button(
                                onClick = {
                                    viewModel.saveGitHubActionsPat(patInput)
                                    patInput = ""
                                },
                                enabled = patInput.trim().length >= 8
                            ) {
                                Text(AppStrings.get(lang, "resources_save_pat_btn"))
                            }
                            if (state.hasGitHubActionsPat) {
                                OutlinedButton(onClick = { viewModel.removeGitHubActionsPat() }) {
                                    Text(AppStrings.get(lang, "resources_clear_pat_btn"))
                                }
                            }
                        }
                        OutlinedTextField(
                            value = repoSlug,
                            onValueChange = { repoSlug = it },
                            label = { Text("owner/repo") },
                            singleLine = true,
                            modifier = Modifier.fillMaxWidth()
                        )
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            OutlinedTextField(
                                value = workflowFile,
                                onValueChange = { workflowFile = it },
                                label = { Text("Workflow") },
                                singleLine = true,
                                modifier = Modifier.weight(1f)
                            )
                            OutlinedTextField(
                                value = branchRef,
                                onValueChange = { branchRef = it },
                                label = { Text("Branch") },
                                singleLine = true,
                                modifier = Modifier.weight(0.7f)
                            )
                        }
                        Button(
                            onClick = { viewModel.dispatchGitHubCloudBuild(repoSlug, workflowFile, branchRef) },
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Text(AppStrings.get(lang, "resources_dispatch_ci_btn"))
                        }
                        state.lastCloudBuildResult?.let { res ->
                            Text(
                                text = "[${res.state.name}] ${res.summary}",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.primary
                            )
                        }
                    }
                }
            }
        }

        // Five Zero-Cost Resource Registers, grouped by general resource category
        item {
            Text(
                text = AppStrings.get(lang, "resources_registers_header"),
                style = MaterialTheme.typography.titleMedium
            )
        }
        GeneralResourceGroup.entries.forEach { group ->
            val inGroup = state.resourceRegisters.filter { GeneralResourceGroup.of(it.category) == group }
            if (inGroup.isNotEmpty()) {
                item(key = "group_${group.name}") {
                    Text(
                        text = if (lang == AppLanguage.MARATHI) group.titleMr else group.titleEn,
                        style = MaterialTheme.typography.labelLarge,
                        color = MaterialTheme.colorScheme.primary
                    )
                }
                items(inGroup, key = { "resource_${it.id}" }) { res ->
                    ResourceCard(res, canEdit = false)
                }
            }
        }

        // Custom (user-added) resources
        item {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = "Custom Resources (${customResources.size})",
                    style = MaterialTheme.typography.titleMedium
                )
                if (viewModel != null) {
                    OutlinedButton(onClick = {
                        editingCustom = null
                        showCustomDialog = true
                    }) {
                        Icon(Icons.Default.Add, contentDescription = null)
                        Text("Add")
                    }
                }
            }
        }
        if (customResources.isEmpty()) {
            item {
                Text(
                    text = "No custom resources yet. Add only public metadata; never store API keys here.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        } else {
            items(customResources, key = { "custom_resource_${it.id}" }) { res ->
                ResourceCard(
                    res = res,
                    canEdit = viewModel != null,
                    onEdit = {
                        editingCustom = res
                        showCustomDialog = true
                    },
                    onDelete = { viewModel?.removeCustomResource(res.id) }
                )
            }
        }
        if (customMessage != null) {
            item {
                Text(
                    text = customMessage,
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.secondary
                )
            }
        }

        // Deployment Targets Readiness
        item {
            Text(
                text = AppStrings.get(lang, "resources_deploy_targets_header"),
                style = MaterialTheme.typography.titleMedium
            )
        }
        items(deployTargets, key = { it.id }) { dt ->
            Surface(
                shape = RoundedCornerShape(10.dp),
                color = MaterialTheme.colorScheme.surface,
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.5f))
            ) {
                Column(modifier = Modifier.fillMaxWidth().padding(14.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text(
                        text = if (lang == AppLanguage.MARATHI) dt.titleMr else dt.titleEn,
                        style = MaterialTheme.typography.titleMedium
                    )
                    Text(
                        text = dt.readinessState,
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.primary
                    )
                    Text(
                        text = if (lang == AppLanguage.MARATHI) dt.summaryMr else dt.summaryEn,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
        }

        // Connected Free AI Providers
        items(aiState.providers, key = { it.provider.id }) { bundle ->
            val p = bundle.provider
            Surface(
                shape = RoundedCornerShape(10.dp),
                color = MaterialTheme.colorScheme.surface,
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.5f))
            ) {
                Column(modifier = Modifier.fillMaxWidth().padding(14.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text(p.displayName, style = MaterialTheme.typography.titleMedium)
                    Text(
                        text = "${p.freeTierStatus.name}  ·  ${bundle.effectiveHealthStatus.name}  ·  ${p.apiFormat.name}",
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.primary
                    )
                    if (p.freeQuotaDocs.isNotBlank()) {
                        Text(
                            text = p.freeQuotaDocs,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            }
        }
    }
}

// 9. QUOTA MONITOR SCREEN (REAL PROVIDER-REPORTED METRICS & LOCAL COUNTS ONLY)
@Composable
fun QuotaMonitorScreen(
    state: GyamaUiState,
    aiState: AiProviderUiState,
    onOpenAiProviders: () -> Unit
) {
    val lang = state.settings.language
    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        item {
            Text(
                text = AppStrings.get(lang, "quota_real_header"),
                style = MaterialTheme.typography.titleMedium
            )
        }

        item {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                MetricTile(
                    label = AppStrings.get(lang, "ai_ready_providers"),
                    value = "${aiState.readyProviders.size}/${aiState.providers.size}",
                    modifier = Modifier.weight(1f)
                )
                MetricTile(
                    label = AppStrings.get(lang, "quota_requests_est"),
                    value = aiState.totalRequestEstimate.toString(),
                    modifier = Modifier.weight(1f)
                )
            }
        }

        item {
            MetricTile(
                label = AppStrings.get(lang, "quota_tokens_rep"),
                value = aiState.totalTokensReported.toString(),
                modifier = Modifier.fillMaxWidth()
            )
        }

        if (aiState.readyProviders.isEmpty() && aiState.totalRequestEstimate == 0) {
            item {
                EmptyStateBlock(
                    title = AppStrings.get(lang, "quota_empty_title"),
                    body = AppStrings.get(lang, "quota_empty_desc"),
                    actionLabel = AppStrings.get(lang, "nav_ai_providers"),
                    onAction = onOpenAiProviders
                )
            }
        }

        items(aiState.providers, key = { it.provider.id }) { bundle ->
            val p = bundle.provider
            val snap = bundle.quotaSnapshot
            Surface(
                shape = RoundedCornerShape(10.dp),
                color = MaterialTheme.colorScheme.surface,
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.5f))
            ) {
                Column(modifier = Modifier.fillMaxWidth().padding(14.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text(p.displayName, style = MaterialTheme.typography.titleMedium)
                    Text(
                        text = "${bundle.effectiveHealthStatus.name}  ·  ${p.freeTierStatus.name}  ·  ${bundle.readyModelCount}/${bundle.models.size} ready",
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.primary
                    )
                    Text(
                        text = "${AppStrings.get(lang, "quota_requests_est")}: ${p.requestCountEstimate}  ·  ${AppStrings.get(lang, "quota_tokens_rep")}: ${p.totalTokensReported}",
                        style = MaterialTheme.typography.bodySmall
                    )
                    if (snap != null) {
                        Text(
                            text = "Limits: ${snap.rpmLimit.valueText} (${snap.rpmLimit.sourceType.name}) · ${snap.rpdLimit.valueText} (${snap.rpdLimit.sourceType.name})",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        Text(
                            text = "Remaining: ${snap.remainingRequests.valueText} [${snap.remainingRequests.sourceType.name}] · Tokens: ${snap.remainingTokens.valueText}",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    if (bundle.entitlements.isNotEmpty()) {
                        val entSummary = bundle.entitlements.joinToString(", ") { "${it.planName} (${it.verificationStatus.name})" }
                        Text(
                            text = "Entitlements: $entSummary",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.primary
                        )
                    }
                    if (p.providerReportedQuota.isNotBlank()) {
                        Text(
                            text = p.providerReportedQuota,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.primary
                        )
                    }
                    if (p.rateLimitDocs.isNotBlank()) {
                        Text(
                            text = p.rateLimitDocs,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            }
        }
    }
}

// 10. FILES AND DELIVERABLES SCREEN
@Composable
fun FilesDeliverablesScreen(
    state: GyamaUiState,
    viewModel: GyamaViewModel
) {
    val lang = state.settings.language
    val context = LocalContext.current
    val exportState by viewModel.exportState.collectAsStateWithLifecycle()

    fun handleOpen(file: com.gyama.app.data.local.entity.DeliverableFileEntity) {
        val result = FileShareHelper.openFile(
            context = context,
            deliverable = file,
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
    }

    fun handleShare(file: com.gyama.app.data.local.entity.DeliverableFileEntity) {
        val result = FileShareHelper.shareFile(
            context = context,
            deliverable = file,
            chooserTitle = AppStrings.get(lang, "share_chooser_title")
        )
        if (result.isFailure) {
            viewModel.reportFileActionError("file_missing_error")
        }
    }

    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        item {
            val isExporting = exportState is ExportFeedbackState.Exporting
            Button(
                onClick = { viewModel.exportFullJsonBackup() },
                enabled = !isExporting,
                modifier = Modifier.fillMaxWidth(),
                contentPadding = PaddingValues(vertical = 14.dp)
            ) {
                Text(
                    if (isExporting) {
                        AppStrings.get(lang, "exporting_spec")
                    } else {
                        AppStrings.get(lang, "export_json_backup")
                    }
                )
            }
            Spacer(Modifier.height(6.dp))
            Text(
                text = AppStrings.get(lang, "backup_scope_notice"),
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            ExportFeedbackBanner(
                exportState = exportState,
                lang = lang,
                onOpen = { handleOpen(it) },
                onShare = { handleShare(it) },
                onDismiss = { viewModel.clearExportState() }
            )
        }

        if (state.deliverables.isEmpty()) {
            item {
                EmptyStateBlock(
                    title = AppStrings.get(lang, "no_files_title"),
                    body = AppStrings.get(lang, "no_files_desc")
                )
            }
        } else {
            items(state.deliverables, key = { it.id }) { file ->
                val locationLabel = if (file.filePath.startsWith("content://")) {
                    AppStrings.get(lang, "saved_in_downloads")
                } else {
                    AppStrings.get(lang, "label_local_only")
                }
                Surface(
                    shape = RoundedCornerShape(10.dp),
                    color = MaterialTheme.colorScheme.surface,
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.5f))
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth().padding(14.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                            Text(
                                text = file.fileName,
                                style = MaterialTheme.typography.titleMedium,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            Text(
                                text = "${file.format}  ·  ${file.sizeBytes} B  ·  $locationLabel",
                                style = MaterialTheme.typography.labelMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        IconButton(onClick = { handleOpen(file) }) {
                            Icon(
                                Icons.AutoMirrored.Filled.OpenInNew,
                                contentDescription = AppStrings.get(lang, "open_file"),
                                tint = MaterialTheme.colorScheme.primary
                            )
                        }
                        IconButton(onClick = { handleShare(file) }) {
                            Icon(
                                Icons.Default.Share,
                                contentDescription = AppStrings.get(lang, "share_file"),
                                tint = MaterialTheme.colorScheme.primary
                            )
                        }
                        IconButton(onClick = { viewModel.deleteDeliverable(file) }) {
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

// 11. NOTIFICATIONS SCREEN
@Composable
fun NotificationsScreen(
    state: GyamaUiState,
    viewModel: GyamaViewModel
) {
    val lang = state.settings.language
    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        if (state.notifications.isNotEmpty()) {
            item {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedButton(onClick = { viewModel.markAllNotificationsRead() }) {
                        Text(AppStrings.get(lang, "mark_all_read"))
                    }
                    OutlinedButton(onClick = { viewModel.clearAllNotifications() }) {
                        Text(AppStrings.get(lang, "clear_all"))
                    }
                }
            }
        }

        if (state.notifications.isEmpty()) {
            item {
                EmptyStateBlock(
                    title = AppStrings.get(lang, "nav_notifications"),
                    body = AppStrings.get(lang, "no_notifications")
                )
            }
        } else {
            items(state.notifications, key = { it.id }) { item ->
                Surface(
                    shape = RoundedCornerShape(10.dp),
                    color = MaterialTheme.colorScheme.surface,
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.5f))
                ) {
                    Column(modifier = Modifier.fillMaxWidth().padding(14.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        Text(
                            text = if (lang == AppLanguage.MARATHI) item.titleMr else item.titleEn,
                            style = MaterialTheme.typography.titleMedium
                        )
                        Text(
                            text = if (lang == AppLanguage.MARATHI) item.messageMr else item.messageEn,
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            }
        }
    }
}

// 12. SETTINGS SCREEN
@Composable
fun SettingsScreen(
    state: GyamaUiState,
    viewModel: GyamaViewModel,
    aiState: AiProviderUiState,
    onOpenAiProviders: () -> Unit,
    onOpenKnowledge: () -> Unit
) {
    val lang = state.settings.language
    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp)
    ) {
        // Phase 2.1: Multi-AI Provider & Model Management Hub inside Settings
        item {
            Surface(
                shape = RoundedCornerShape(12.dp),
                color = MaterialTheme.colorScheme.surface,
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.55f))
            ) {
                Column(
                    modifier = Modifier.fillMaxWidth().padding(14.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Text(
                        text = AppStrings.get(lang, "ai_manage_providers"),
                        style = MaterialTheme.typography.titleMedium,
                        color = MaterialTheme.colorScheme.primary
                    )
                    Text(
                        text = AppStrings.get(lang, "ai_manage_providers_sub"),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Text(
                        text = "${AppStrings.get(lang, "ai_ready_providers")}: ${aiState.readyProviders.size}/${aiState.providers.size}  ·  ${AppStrings.get(lang, "ai_connected_count")}: ${aiState.connectedProviderCount}",
                        style = MaterialTheme.typography.labelMedium
                    )
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Button(onClick = onOpenAiProviders) {
                            Text(AppStrings.get(lang, "nav_ai_providers"))
                        }
                        OutlinedButton(onClick = onOpenKnowledge) {
                            Text(AppStrings.get(lang, "nav_knowledge"))
                        }
                    }
                }
            }
        }

        item { HorizontalDivider(color = MaterialTheme.colorScheme.outline.copy(alpha = 0.4f)) }

        item {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(AppStrings.get(lang, "settings_language"), style = MaterialTheme.typography.titleMedium)
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    FilterChip(
                        selected = lang == AppLanguage.MARATHI,
                        onClick = { viewModel.setLanguage(AppLanguage.MARATHI) },
                        label = { Text("मराठी (Marathi)") }
                    )
                    FilterChip(
                        selected = lang == AppLanguage.ENGLISH,
                        onClick = { viewModel.setLanguage(AppLanguage.ENGLISH) },
                        label = { Text("English") }
                    )
                }
            }
        }

        item { HorizontalDivider(color = MaterialTheme.colorScheme.outline.copy(alpha = 0.4f)) }

        item {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(AppStrings.get(lang, "settings_theme"), style = MaterialTheme.typography.titleMedium)
                Switch(
                    checked = state.settings.darkTheme,
                    onCheckedChange = { viewModel.setDarkTheme(it) }
                )
            }
        }

        item { HorizontalDivider(color = MaterialTheme.colorScheme.outline.copy(alpha = 0.4f)) }

        item {
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text(AppStrings.get(lang, "settings_privacy"), style = MaterialTheme.typography.titleMedium)
                Text(
                    text = AppStrings.get(lang, "settings_privacy_desc"),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }

        item { HorizontalDivider(color = MaterialTheme.colorScheme.outline.copy(alpha = 0.4f)) }

        item {
            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text(AppStrings.get(lang, "settings_about"), style = MaterialTheme.typography.titleMedium)
                Spacer(Modifier.height(2.dp))
                Text("GYAMA · Version 2.1.0", style = MaterialTheme.typography.bodyMedium)
                Text(AppStrings.get(lang, "founder_label"), style = MaterialTheme.typography.bodyMedium)
                Text(
                    text = "Kotlin · Jetpack Compose · Material 3 · Room · Multi-AI Zero-Cost",
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }
    }
}

// ---------------------------------------------------------------------------------------------
// Batch 2B — Hardware, tools, delivery capability and general resource cards
// ---------------------------------------------------------------------------------------------

private fun formatCheckedAt(millis: Long?): String {
    if (millis == null || millis <= 0L) return "Never"
    return runCatching {
        java.text.SimpleDateFormat("dd MMM yyyy, HH:mm", java.util.Locale.US).format(java.util.Date(millis))
    }.getOrDefault("Unknown")
}

private fun readableLabel(raw: String): String = raw.replace('_', ' ')

@Composable
private fun HardwareSummaryCard(environment: ResourceEnvironmentSnapshot?, lang: AppLanguage) {
    val hardware = environment?.hardware
    Surface(
        shape = RoundedCornerShape(10.dp),
        color = MaterialTheme.colorScheme.surface,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.5f))
    ) {
        Column(modifier = Modifier.fillMaxWidth().padding(14.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text("Hardware & Storage (measured on this device)", style = MaterialTheme.typography.titleMedium)
            if (hardware == null) {
                Text(
                    text = "Press Refresh to read device hardware, storage and network state.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            } else {
                Text("Storage: ${hardware.storageSummary()}", style = MaterialTheme.typography.bodySmall)
                Text("RAM: ${hardware.memorySummary()}", style = MaterialTheme.typography.bodySmall)
                Text(
                    text = "CPU cores: ${hardware.cpuCoreCount ?: 0} · ABI: ${hardware.supportedAbis.joinToString("/").ifBlank { "unknown" }}",
                    style = MaterialTheme.typography.bodySmall
                )
                Text(
                    text = "Android ${hardware.androidRelease} (SDK ${hardware.sdkInt})",
                    style = MaterialTheme.typography.bodySmall
                )
                Text(
                    text = "Battery: ${hardware.batteryPercent?.let { "$it%" } ?: "unavailable"}" +
                        (hardware.batteryCharging?.let { if (it) " (charging)" else " (discharging)" } ?: "")
                        + " · Thermal: ${hardware.thermalStatus ?: "unsupported"}",
                    style = MaterialTheme.typography.bodySmall
                )
                Text("Network: ${hardware.networkSummary()}", style = MaterialTheme.typography.bodySmall)
                if (hardware.unsupportedReasons.isNotEmpty()) {
                    Text(
                        text = "Unavailable on this device: ${hardware.unsupportedReasons.joinToString("; ")}",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                Text(
                    text = "Last checked: ${formatCheckedAt(hardware.capturedAtMillis)}",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.primary
                )
            }
        }
    }
}

@Composable
private fun ToolsSummaryCard(environment: ResourceEnvironmentSnapshot?, lang: AppLanguage) {
    val tools = environment?.tools.orEmpty()
    Surface(
        shape = RoundedCornerShape(10.dp),
        color = MaterialTheme.colorScheme.surface,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.5f))
    ) {
        Column(modifier = Modifier.fillMaxWidth().padding(14.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text("Tools & Software detection", style = MaterialTheme.typography.titleMedium)
            if (tools.isEmpty()) {
                Text(
                    text = "Press Refresh to run tool detection. Host-only tools are never reported as installed on this phone.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            } else {
                tools.forEach { tool ->
                    val scope = if (tool.platformScope == ToolPlatformScope.HOST_ONLY) "host-only" else "on-device"
                    Text(
                        text = "${tool.displayName}: ${tool.status.name} · $scope" +
                            (tool.detectedVersion?.let { " · $it" } ?: ""),
                        style = MaterialTheme.typography.labelMedium,
                        color = if (tool.status == ToolInstallStatus.INSTALLED) {
                            MaterialTheme.colorScheme.primary
                        } else {
                            MaterialTheme.colorScheme.onSurfaceVariant
                        }
                    )
                }
                Text(
                    text = "No software is installed automatically. Host/CI tools require founder-approved setup.",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }
    }
}

@Composable
private fun DeliveryCapabilitiesCard(
    environment: ResourceEnvironmentSnapshot?,
    zipReady: Boolean,
    apkVerified: Boolean
) {
    val capabilities = environment?.deliveryCapabilities
        ?: DeliveryCapabilityResolver.resolve(toolchainAvailable = false, zipReady = zipReady, apkVerified = apkVerified)
    Surface(
        shape = RoundedCornerShape(10.dp),
        color = MaterialTheme.colorScheme.surface,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.4f))
    ) {
        Column(modifier = Modifier.fillMaxWidth().padding(14.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Text("Delivery capabilities (separated honestly)", style = MaterialTheme.typography.titleMedium)
            capabilities.forEach { cap ->
                val title = when (cap.kind) {
                    DeliveryCapabilityKind.SOURCE_ZIP_EXPORT -> "1. Source ZIP export"
                    DeliveryCapabilityKind.WEB_PROJECT_PACKAGING -> "2. Web project packaging"
                    DeliveryCapabilityKind.ANDROID_APK_BUILD -> "3. Android APK build"
                    DeliveryCapabilityKind.APK_VERIFICATION -> "4. APK verification"
                }
                Text(
                    text = "$title — ${readableLabel(cap.level.name)}",
                    style = MaterialTheme.typography.labelMedium,
                    color = if (cap.level == DeliveryCapabilityLevel.VERIFIED || cap.level == DeliveryCapabilityLevel.AVAILABLE) {
                        MaterialTheme.colorScheme.primary
                    } else {
                        MaterialTheme.colorScheme.tertiary
                    }
                )
                Text(
                    text = cap.summary,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }
    }
}

@Composable
private fun ResourceCard(
    res: ResourceRegisterEntity,
    canEdit: Boolean,
    onEdit: () -> Unit = {},
    onDelete: () -> Unit = {}
) {
    val verified = res.isVerified
    Surface(
        shape = RoundedCornerShape(10.dp),
        color = MaterialTheme.colorScheme.surface,
        border = BorderStroke(
            1.dp,
            if (verified) MaterialTheme.colorScheme.primary.copy(alpha = 0.5f)
            else MaterialTheme.colorScheme.outline.copy(alpha = 0.5f)
        )
    ) {
        Column(modifier = Modifier.fillMaxWidth().padding(14.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = res.providerName,
                    style = MaterialTheme.typography.titleMedium,
                    modifier = Modifier.weight(1f),
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
                if (canEdit) {
                    IconButton(onClick = onEdit) {
                        Icon(Icons.Default.Edit, contentDescription = "Edit custom resource")
                    }
                    IconButton(onClick = onDelete) {
                        Icon(Icons.Default.Delete, contentDescription = "Delete custom resource")
                    }
                }
            }
            Text(
                text = readableLabel(res.state) + " · " + readableLabel(res.verificationStatus) +
                    " · " + readableLabel(res.platformScope),
                style = MaterialTheme.typography.labelMedium,
                color = if (verified) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant
            )
            Text(
                text = "${res.serviceType}: ${res.freeLimitSummary}",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            Text(
                text = "Last checked: ${formatCheckedAt(res.lastHealthCheckAt ?: res.lastCheckedAt)}",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            if (res.expiresAt != null) {
                Text(
                    text = "Expires: ${formatCheckedAt(res.expiresAt)}",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            val limit = res.quotaLimit
            if (limit != null && limit > 0L) {
                Text(
                    text = "Quota: ${res.quotaRemaining ?: "not reported"} / $limit" +
                        (res.quotaResetAt?.let { " · resets ${formatCheckedAt(it)}" } ?: ""),
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            } else {
                Text(
                    text = "Quota: not reported by provider (no invented limits)",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            if (res.capacitySummary.isNotBlank()) {
                Text(
                    text = "Capacity/usage: ${res.capacitySummary}",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            if (res.capabilitiesCsv.isNotBlank()) {
                Text(
                    text = "Capabilities: ${res.capabilitiesCsv.split(',').joinToString(", ") { readableLabel(it.trim()) }}",
                    style = MaterialTheme.typography.labelSmall
                )
            }
            res.lastError?.takeIf { it.isNotBlank() }?.let { error ->
                Text(
                    text = "Reason: $error",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.error
                )
            }
        }
    }
}

@Composable
private fun CustomResourceDialog(
    initial: ResourceRegisterEntity?,
    onDismiss: () -> Unit,
    onSave: (CustomResourceDraft) -> Unit
) {
    var name by remember(initial) { mutableStateOf(initial?.providerName ?: "") }
    var serviceType by remember(initial) { mutableStateOf(initial?.serviceType ?: "") }
    var endpoint by remember(initial) { mutableStateOf(initial?.endpointUrl ?: "") }
    var category by remember(initial) {
        mutableStateOf(initial?.category ?: ResourceRegisterCategory.COMPUTE_CI.name)
    }
    var scope by remember(initial) {
        mutableStateOf(initial?.platformScope ?: ResourcePlatformScope.REMOTE_SERVICE.name)
    }
    var conditions by remember(initial) { mutableStateOf(initial?.freeTierConditions ?: "") }
    var capabilities by remember(initial) { mutableStateOf(initial?.capabilitiesCsv ?: "") }
    var notes by remember(initial) { mutableStateOf(initial?.usageSummary ?: "") }
    var quotaText by remember(initial) { mutableStateOf(initial?.quotaLimit?.toString() ?: "") }
    var validationError by remember { mutableStateOf<String?>(null) }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(if (initial == null) "Add custom resource" else "Edit custom resource") },
        text = {
            Column(
                modifier = Modifier.verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                OutlinedTextField(
                    value = name,
                    onValueChange = { name = it },
                    label = { Text("Resource name") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                OutlinedTextField(
                    value = serviceType,
                    onValueChange = { serviceType = it },
                    label = { Text("Type / description") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                OutlinedTextField(
                    value = category,
                    onValueChange = { category = it },
                    label = { Text("Category (e.g. COMPUTE_CI, AUTH_DOMAINS_SECRETS)") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                OutlinedTextField(
                    value = scope,
                    onValueChange = { scope = it },
                    label = { Text("Platform scope (ANDROID_LOCAL / REMOTE_SERVICE / HOST_ONLY)") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                OutlinedTextField(
                    value = endpoint,
                    onValueChange = { endpoint = it },
                    label = { Text("HTTPS endpoint (optional)") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                OutlinedTextField(
                    value = conditions,
                    onValueChange = { conditions = it },
                    label = { Text("Official free-tier conditions") },
                    modifier = Modifier.fillMaxWidth()
                )
                OutlinedTextField(
                    value = capabilities,
                    onValueChange = { capabilities = it },
                    label = { Text("Capabilities (comma separated)") },
                    modifier = Modifier.fillMaxWidth()
                )
                OutlinedTextField(
                    value = quotaText,
                    onValueChange = { quotaText = it.filter { ch -> ch.isDigit() } },
                    label = { Text("Documented free quota (optional)") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                OutlinedTextField(
                    value = notes,
                    onValueChange = { notes = it },
                    label = { Text("Notes") },
                    modifier = Modifier.fillMaxWidth()
                )
                Text(
                    text = "Never enter API keys or tokens here — they belong in the encrypted vault.",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                validationError?.let { err ->
                    Text(
                        text = "Rejected: $err",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.error
                    )
                }
            }
        },
        confirmButton = {
            TextButton(onClick = {
                val draft = CustomResourceDraft(
                    id = initial?.id,
                    name = name,
                    category = category.trim().uppercase(),
                    serviceType = serviceType,
                    endpointUrl = endpoint,
                    freeTierConditions = conditions,
                    capabilities = capabilities.split(",").map { it.trim() }.filter { it.isNotEmpty() },
                    platformScope = scope.trim().uppercase(),
                    quotaLimit = quotaText.toLongOrNull(),
                    notes = notes
                )
                val result = CustomResourceValidator.validate(draft)
                if (!result.isValid) {
                    validationError = result.error?.name
                } else {
                    onSave(draft)
                }
            }) {
                Text("Save")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("Cancel") }
        }
    )
}
