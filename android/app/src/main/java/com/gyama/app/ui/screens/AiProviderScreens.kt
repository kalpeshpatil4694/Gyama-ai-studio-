package com.gyama.app.ui.screens

import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.OpenInNew
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.ArrowDownward
import androidx.compose.material.icons.filled.ArrowUpward
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.ExpandLess
import androidx.compose.material.icons.filled.ExpandMore
import androidx.compose.material.icons.filled.Key
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Verified
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CircularProgressIndicator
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
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.gyama.app.core.ai.ApiFormat
import com.gyama.app.core.ai.AuthType
import com.gyama.app.core.ai.BuiltInProviderCatalog
import com.gyama.app.core.ai.EntitlementPlanType
import com.gyama.app.core.ai.EntitlementVerificationStatus
import com.gyama.app.core.ai.FreeTierAvailability
import com.gyama.app.core.ai.FreeTierStatus
import com.gyama.app.core.ai.ModelAvailabilityStatus
import com.gyama.app.core.ai.ModelIntelligenceState
import com.gyama.app.core.ai.ModelPolicyEvaluation
import com.gyama.app.core.ai.ProviderHealthStatus
import com.gyama.app.core.ai.ProviderIdentifier
import com.gyama.app.core.ai.ProviderSecurityValidator
import com.gyama.app.core.domain.AppLanguage
import com.gyama.app.core.localization.AppStrings
import com.gyama.app.data.local.entity.AiApiKeyEntity
import com.gyama.app.data.local.entity.AiEntitlementEntity
import com.gyama.app.data.local.entity.AiModelEntity
import com.gyama.app.data.repository.AiProviderBundle
import com.gyama.app.data.repository.CustomProviderInput
import com.gyama.app.ui.viewmodel.AiActionBanner
import com.gyama.app.ui.viewmodel.AiProviderUiState
import com.gyama.app.ui.viewmodel.AiProviderViewModel
import com.gyama.app.ui.viewmodel.ModelIntelligenceFilter
import com.gyama.app.ui.viewmodel.matchesIntelligenceFilter
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun AiProvidersScreen(
    lang: AppLanguage,
    aiState: AiProviderUiState,
    aiViewModel: AiProviderViewModel
) {
    val context = LocalContext.current
    var showAddCustomDialog by remember { mutableStateOf(false) }
    var addKeyForProviderId by remember { mutableStateOf<String?>(null) }
    var replaceKeyTarget by remember { mutableStateOf<AiApiKeyEntity?>(null) }
    var addModelForProviderId by remember { mutableStateOf<String?>(null) }
    var expandedProviderId by remember { mutableStateOf<String?>("google_gemini") }
    var quotaDialogBundle by remember { mutableStateOf<AiProviderBundle?>(null) }
    var entitlementDialogProviderId by remember { mutableStateOf<String?>(null) }
    var paidPolicyDialogBundle by remember { mutableStateOf<AiProviderBundle?>(null) }
    var pricingDialogModel by remember { mutableStateOf<AiModelEntity?>(null) }
    var billableTestConfirmModel by remember { mutableStateOf<Pair<String, AiModelEntity>?>(null) }

    var universalKeyInput by remember { mutableStateOf("") }
    var universalKeyNickname by remember { mutableStateOf("") }
    val detectedCandidates = remember(universalKeyInput) {
        ProviderIdentifier.identifyFromApiKey(universalKeyInput)
    }
    var selectedDetectedProviderId by remember(detectedCandidates) {
        mutableStateOf(detectedCandidates.firstOrNull()?.providerId)
    }

    if (showAddCustomDialog) {
        AddCustomProviderDialog(
            lang = lang,
            onDismiss = { showAddCustomDialog = false },
            onSave = { input ->
                aiViewModel.addCustomProvider(input) {
                    showAddCustomDialog = false
                }
            }
        )
    }

    addKeyForProviderId?.let { providerId ->
        AddApiKeyDialog(
            lang = lang,
            title = AppStrings.get(lang, "ai_add_key"),
            initialNickname = "",
            showNickname = true,
            onDismiss = { addKeyForProviderId = null },
            onSave = { nickname, secret ->
                aiViewModel.addApiKey(providerId, nickname, secret) {
                    addKeyForProviderId = null
                }
            }
        )
    }

    replaceKeyTarget?.let { targetKey ->
        AddApiKeyDialog(
            lang = lang,
            title = "${AppStrings.get(lang, "ai_replace_key")}: ${targetKey.nickname}",
            initialNickname = targetKey.nickname,
            showNickname = false,
            onDismiss = { replaceKeyTarget = null },
            onSave = { _, newSecret ->
                aiViewModel.replaceApiKey(targetKey, newSecret) {
                    replaceKeyTarget = null
                }
            }
        )
    }

    addModelForProviderId?.let { providerId ->
        AddManualModelDialog(
            lang = lang,
            onDismiss = { addModelForProviderId = null },
            onSave = { modelId, displayName, json ->
                aiViewModel.addManualModel(
                    providerId = providerId,
                    modelId = modelId,
                    displayName = displayName,
                    supportsJson = json
                ) {
                    addModelForProviderId = null
                }
            }
        )
    }

    quotaDialogBundle?.let { bundle ->
        QuotaDetailsDialog(
            bundle = bundle,
            lang = lang,
            onDismiss = { quotaDialogBundle = null }
        )
    }

    entitlementDialogProviderId?.let { providerId ->
        AddEntitlementDialog(
            lang = lang,
            onDismiss = { entitlementDialogProviderId = null },
            onSave = { planType, planName, verificationStatus, modelsCsv, usageSummary, restrictions, resetPeriod, creditsUsd ->
                aiViewModel.addEntitlement(
                    providerId = providerId,
                    planType = planType,
                    planName = planName,
                    verificationStatus = verificationStatus,
                    includedModelsCsv = modelsCsv,
                    includedUsageSummary = usageSummary,
                    restrictionsNote = restrictions,
                    resetPeriod = resetPeriod,
                    creditsRemainingUsd = creditsUsd
                )
                entitlementDialogProviderId = null
            }
        )
    }

    paidPolicyDialogBundle?.let { bundle ->
        PaidPolicyDialog(
            bundle = bundle,
            lang = lang,
            onDismiss = { paidPolicyDialogBundle = null },
            onSave = { enabled, maxSpend, period, perTaskLimit ->
                aiViewModel.setProviderPaidPolicy(
                    providerId = bundle.provider.id,
                    enabled = enabled,
                    maxSpendUsd = maxSpend,
                    period = period,
                    perTaskLimitUsd = perTaskLimit
                )
                paidPolicyDialogBundle = null
            }
        )
    }

    pricingDialogModel?.let { model ->
        UpdateModelPricingDialog(
            model = model,
            lang = lang,
            onDismiss = { pricingDialogModel = null },
            onSave = { inPrice, outPrice, freeEligible ->
                aiViewModel.updateModelPricing(model, inPrice, outPrice, freeEligible)
                pricingDialogModel = null
            }
        )
    }

    billableTestConfirmModel?.let { (providerId, model) ->
        AlertDialog(
            onDismissRequest = { billableTestConfirmModel = null },
            title = { Text(AppStrings.get(lang, "ai_billable_test_title")) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text("${model.displayName} (${model.modelId})", fontWeight = FontWeight.SemiBold)
                    Text(AppStrings.get(lang, "ai_billable_test_body"))
                }
            },
            confirmButton = {
                Button(onClick = {
                    billableTestConfirmModel = null
                    aiViewModel.testSingleModel(providerId, model, allowBillableExecution = true)
                }) {
                    Text(AppStrings.get(lang, "ai_confirm_paid_test"))
                }
            },
            dismissButton = {
                TextButton(onClick = { billableTestConfirmModel = null }) {
                    Text(AppStrings.get(lang, "cancel"))
                }
            }
        )
    }

    val anyPaidEnabled = aiState.providers.any {
        it.provider.paidUsageEnabled || it.models.any { m -> m.paidUsageApproved }
    }

    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        item {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(
                    text = AppStrings.get(lang, "ai_manage_providers"),
                    style = MaterialTheme.typography.titleLarge
                )
                Text(
                    text = AppStrings.get(lang, "ai_manage_providers_sub"),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Surface(
                    shape = RoundedCornerShape(10.dp),
                    color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.6f),
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.4f))
                ) {
                    Text(
                        text = AppStrings.get(lang, "ai_key_security_note"),
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(12.dp)
                    )
                }

                // Universal One-Key Onboarding Card
                Surface(
                    shape = RoundedCornerShape(12.dp),
                    color = MaterialTheme.colorScheme.surface,
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.55f))
                ) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(14.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Text(
                            text = AppStrings.get(lang, "ai_universal_key_title"),
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.SemiBold,
                            color = MaterialTheme.colorScheme.primary
                        )
                        Text(
                            text = AppStrings.get(lang, "ai_universal_key_sub"),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        OutlinedTextField(
                            value = universalKeyInput,
                            onValueChange = { universalKeyInput = it },
                            label = { Text(AppStrings.get(lang, "ai_key_secret_hint")) },
                            visualTransformation = PasswordVisualTransformation(),
                            singleLine = true,
                            modifier = Modifier.fillMaxWidth()
                        )
                        OutlinedTextField(
                            value = universalKeyNickname,
                            onValueChange = { universalKeyNickname = it },
                            label = { Text(AppStrings.get(lang, "ai_key_nickname")) },
                            singleLine = true,
                            modifier = Modifier.fillMaxWidth()
                        )
                        if (detectedCandidates.isNotEmpty()) {
                            FlowRow(
                                horizontalArrangement = Arrangement.spacedBy(6.dp),
                                verticalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                detectedCandidates.forEach { cand ->
                                    FilterChip(
                                        selected = selectedDetectedProviderId == cand.providerId,
                                        onClick = { selectedDetectedProviderId = cand.providerId },
                                        label = { Text("${cand.displayName} (${cand.confidence})") }
                                    )
                                }
                            }
                        }
                        Button(
                            onClick = {
                                aiViewModel.submitUniversalApiKey(
                                    rawSecret = universalKeyInput,
                                    nickname = universalKeyNickname,
                                    explicitProviderId = selectedDetectedProviderId
                                ) { detectedId ->
                                    if (detectedId != null) {
                                        expandedProviderId = detectedId
                                        universalKeyInput = ""
                                        universalKeyNickname = ""
                                    }
                                }
                            },
                            enabled = !aiState.isOnboardingKey && universalKeyInput.trim().length >= 8 && aiState.isSecureStorageAvailable,
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            if (aiState.isOnboardingKey) {
                                CircularProgressIndicator(modifier = Modifier.size(16.dp), strokeWidth = 2.dp)
                                Spacer(Modifier.width(8.dp))
                            }
                            Text(AppStrings.get(lang, "ai_universal_onboard_btn"))
                        }
                    }
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    OutlinedButton(
                        onClick = { showAddCustomDialog = true },
                        modifier = Modifier.weight(1f)
                    ) {
                        Icon(Icons.Default.Add, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(6.dp))
                        Text(AppStrings.get(lang, "ai_add_custom_provider"))
                    }
                    if (anyPaidEnabled) {
                        Button(
                            onClick = { aiViewModel.disableAllPaidUsageImmediately() },
                            colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.error)
                        ) {
                            Text(AppStrings.get(lang, "ai_kill_paid_btn"))
                        }
                    }
                }
            }
        }

        if (!aiState.isSecureStorageAvailable) {
            item {
                Surface(
                    shape = RoundedCornerShape(10.dp),
                    color = MaterialTheme.colorScheme.errorContainer,
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.error)
                ) {
                    Text(
                        text = AppStrings.get(lang, "err_secure_storage_unavailable"),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onErrorContainer,
                        modifier = Modifier.padding(12.dp)
                    )
                }
            }
        }

        aiState.actionBanner?.let { banner ->
            item {
                AiFeedbackBanner(
                    banner = banner,
                    lang = lang,
                    onDismiss = { aiViewModel.dismissBanner() }
                )
            }
        }

        item {
            ModelIntelligenceSummaryAndTabs(
                lang = lang,
                aiState = aiState,
                onSelectFilter = { aiViewModel.selectIntelligenceFilter(it) }
            )
        }

        val activeFilter = aiState.selectedIntelligenceFilter
        if (activeFilter != ModelIntelligenceFilter.ALL) {
            val filteredEntries = aiState.providers.flatMap { bundle ->
                bundle.models.mapNotNull { model ->
                    val eval = bundle.modelEvaluations[model.modelId]
                    if (matchesIntelligenceFilter(eval, activeFilter)) {
                        Triple(bundle, model, eval)
                    } else {
                        null
                    }
                }
            }
            if (filteredEntries.isEmpty()) {
                item {
                    Surface(
                        shape = RoundedCornerShape(10.dp),
                        color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.45f)
                    ) {
                        Text(
                            text = AppStrings.get(lang, "ai_no_filtered_models"),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(14.dp)
                        )
                    }
                }
            } else {
                items(
                    items = filteredEntries,
                    key = { (_, model, _) -> "filtered_${model.providerId}_${model.modelId}" }
                ) { (bundle, model, maybeEval) ->
                    val eval = maybeEval ?: fallbackPolicyEvaluation(model)
                    FilteredModelIntelligenceCard(
                        bundle = bundle,
                        model = model,
                        eval = eval,
                        lang = lang,
                        isBusy = aiState.busyProviderId == bundle.provider.id,
                        onOpenProvider = { expandedProviderId = bundle.provider.id },
                        onTestModel = {
                            if (eval.isBillable || eval.status == ModelAvailabilityStatus.UNKNOWN_CHECKING) {
                                billableTestConfirmModel = bundle.provider.id to model
                            } else {
                                aiViewModel.testSingleModel(bundle.provider.id, model, allowBillableExecution = false)
                            }
                        },
                        onToggleModel = { enabled -> aiViewModel.toggleModelEnabled(model, enabled) }
                    )
                }
            }
        }

        val visibleProviders = if (activeFilter == ModelIntelligenceFilter.ALL) {
            aiState.providers
        } else {
            aiState.providers.filter { bundle ->
                bundle.models.any { model ->
                    matchesIntelligenceFilter(bundle.modelEvaluations[model.modelId], activeFilter)
                }
            }
        }

        items(visibleProviders, key = { it.provider.id }) { bundle ->
            val isExpanded = expandedProviderId == bundle.provider.id
            val isBusy = aiState.busyProviderId == bundle.provider.id
            ProviderCard(
                bundle = bundle,
                lang = lang,
                selectedFilter = activeFilter,
                isExpanded = isExpanded,
                isBusy = isBusy,
                onToggleExpand = {
                    expandedProviderId = if (isExpanded) null else bundle.provider.id
                },
                onToggleEnabled = { aiViewModel.toggleProviderEnabled(bundle.provider, it) },
                onTogglePaused = { aiViewModel.toggleProviderPaused(bundle.provider, it) },
                onApproveUnknownCost = { aiViewModel.setUnknownCostApproval(bundle.provider, it) },
                onMoveUp = { aiViewModel.moveProviderPriority(bundle.provider.id, moveUp = true) },
                onMoveDown = { aiViewModel.moveProviderPriority(bundle.provider.id, moveUp = false) },
                onDeleteCustom = { aiViewModel.deleteCustomProvider(bundle.provider) },
                onAddKey = { addKeyForProviderId = bundle.provider.id },
                onReplaceKey = { replaceKeyTarget = it },
                onToggleKey = { key, enabled -> aiViewModel.toggleApiKeyEnabled(key, enabled) },
                onTestKey = { key -> aiViewModel.testConnection(bundle.provider.id, key.id) },
                onDeleteKey = { aiViewModel.deleteApiKey(it) },
                onTestProvider = { aiViewModel.testConnection(bundle.provider.id) },
                onTestFreeInference = { aiViewModel.testFreeInference(bundle.provider.id) },
                onDiscoverModels = { aiViewModel.discoverModels(bundle.provider.id) },
                onAddManualModel = { addModelForProviderId = bundle.provider.id },
                onOpenQuota = { quotaDialogBundle = bundle },
                onOpenEntitlements = { entitlementDialogProviderId = bundle.provider.id },
                onDeleteEntitlement = { aiViewModel.deleteEntitlement(it) },
                onOpenPaidPolicy = { paidPolicyDialogBundle = bundle },
                onTestModel = { model, eval ->
                    if (eval.isBillable || eval.status == ModelAvailabilityStatus.UNKNOWN_CHECKING) {
                        billableTestConfirmModel = bundle.provider.id to model
                    } else {
                        aiViewModel.testSingleModel(bundle.provider.id, model, allowBillableExecution = false)
                    }
                },
                onUpdateModelPricing = { pricingDialogModel = it },
                onToggleModel = { model, enabled -> aiViewModel.toggleModelEnabled(model, enabled) },
                onSetDefaultModel = { aiViewModel.setDefaultModel(it) },
                onDeleteModel = { aiViewModel.deleteModel(it) },
                onOpenUrl = { url -> openExternalHttpsUrl(context, url) }
            )
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun ModelIntelligenceSummaryAndTabs(
    lang: AppLanguage,
    aiState: AiProviderUiState,
    onSelectFilter: (ModelIntelligenceFilter) -> Unit
) {
    Surface(
        shape = RoundedCornerShape(12.dp),
        color = MaterialTheme.colorScheme.surface,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.45f))
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(12.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Text(
                text = AppStrings.get(lang, "ai_intelligence_summary"),
                style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.SemiBold
            )
            Text(
                text = "${aiState.totalModelCount} total · ${aiState.activeInferenceCount} active · ${aiState.checkingModelCount} checking · ${aiState.rateLimitedModelCount} rate-limited · ${aiState.unavailableModelCount} blocked · ${aiState.quotaNotExposedCount} quota not exposed",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            val tabs = listOf(
                Triple(ModelIntelligenceFilter.ALL, AppStrings.get(lang, "ai_filter_all"), aiState.totalModelCount),
                Triple(ModelIntelligenceFilter.ACTIVE, AppStrings.get(lang, "ai_filter_active"), aiState.activeInferenceCount),
                Triple(ModelIntelligenceFilter.CHECKING, AppStrings.get(lang, "ai_filter_checking"), aiState.checkingModelCount),
                Triple(ModelIntelligenceFilter.RATE_LIMITED, AppStrings.get(lang, "ai_filter_rate_limited"), aiState.rateLimitedModelCount),
                Triple(ModelIntelligenceFilter.UNAVAILABLE, AppStrings.get(lang, "ai_filter_unavailable"), aiState.unavailableModelCount),
                Triple(ModelIntelligenceFilter.PAID_OR_CREDITS, AppStrings.get(lang, "ai_filter_paid"), aiState.paidOrCreditsModelCount)
            )
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                tabs.forEach { (filter, label, count) ->
                    FilterChip(
                        selected = aiState.selectedIntelligenceFilter == filter,
                        onClick = { onSelectFilter(filter) },
                        label = { Text("$label ($count)") }
                    )
                }
            }
        }
    }
}

@Composable
private fun FilteredModelIntelligenceCard(
    bundle: AiProviderBundle,
    model: AiModelEntity,
    eval: ModelPolicyEvaluation,
    lang: AppLanguage,
    isBusy: Boolean,
    onOpenProvider: () -> Unit,
    onTestModel: () -> Unit,
    onToggleModel: (Boolean) -> Unit
) {
    Surface(
        shape = RoundedCornerShape(10.dp),
        color = MaterialTheme.colorScheme.surface,
        border = BorderStroke(
            1.dp,
            if (eval.intelligenceState == ModelIntelligenceState.ACTIVE) {
                MaterialTheme.colorScheme.primary.copy(alpha = 0.5f)
            } else {
                MaterialTheme.colorScheme.outline.copy(alpha = 0.45f)
            }
        )
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(12.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    Text(
                        text = "${bundle.provider.displayName} · ${model.displayName}",
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.SemiBold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Text(
                        text = model.modelId,
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                Switch(checked = model.isEnabled, onCheckedChange = onToggleModel)
            }
            Text(
                text = buildIntelligenceBadgeLine(lang, eval),
                style = MaterialTheme.typography.labelSmall,
                fontWeight = FontWeight.SemiBold,
                color = intelligenceStateColor(eval)
            )
            Text(
                text = buildRoutingAndTelemetryLine(lang, eval),
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            if (eval.lastErrorCategory.isNotBlank()) {
                Text(
                    text = "Error: ${eval.lastErrorCategory}",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.error
                )
            }
            Text(
                text = eval.explanation,
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                if (bundle.activeKeyCount > 0) {
                    TextButton(onClick = onTestModel, enabled = !isBusy) {
                        Text(AppStrings.get(lang, "ai_verify_inference"))
                    }
                }
                TextButton(onClick = onOpenProvider) {
                    Text(bundle.provider.displayName)
                }
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun ProviderCard(
    bundle: AiProviderBundle,
    lang: AppLanguage,
    selectedFilter: ModelIntelligenceFilter,
    isExpanded: Boolean,
    isBusy: Boolean,
    onToggleExpand: () -> Unit,
    onToggleEnabled: (Boolean) -> Unit,
    onTogglePaused: (Boolean) -> Unit,
    onApproveUnknownCost: (Boolean) -> Unit,
    onMoveUp: () -> Unit,
    onMoveDown: () -> Unit,
    onDeleteCustom: () -> Unit,
    onAddKey: () -> Unit,
    onReplaceKey: (AiApiKeyEntity) -> Unit,
    onToggleKey: (AiApiKeyEntity, Boolean) -> Unit,
    onTestKey: (AiApiKeyEntity) -> Unit,
    onDeleteKey: (AiApiKeyEntity) -> Unit,
    onTestProvider: () -> Unit,
    onTestFreeInference: () -> Unit,
    onDiscoverModels: () -> Unit,
    onAddManualModel: () -> Unit,
    onOpenQuota: () -> Unit,
    onOpenEntitlements: () -> Unit,
    onDeleteEntitlement: (AiEntitlementEntity) -> Unit,
    onOpenPaidPolicy: () -> Unit,
    onTestModel: (AiModelEntity, ModelPolicyEvaluation) -> Unit,
    onUpdateModelPricing: (AiModelEntity) -> Unit,
    onToggleModel: (AiModelEntity, Boolean) -> Unit,
    onSetDefaultModel: (AiModelEntity) -> Unit,
    onDeleteModel: (AiModelEntity) -> Unit,
    onOpenUrl: (String) -> Unit
) {
    val p = bundle.provider
    val guide = BuiltInProviderCatalog.getGuide(p.id) ?: BuiltInProviderCatalog.defaultCustomGuide()
    var showGuide by remember(p.id) { mutableStateOf(false) }
    val effectiveHealth = bundle.effectiveHealthStatus

    Surface(
        shape = RoundedCornerShape(12.dp),
        color = MaterialTheme.colorScheme.surface,
        border = BorderStroke(
            width = 1.dp,
            color = if (bundle.isReadyForRequests) {
                MaterialTheme.colorScheme.primary.copy(alpha = 0.6f)
            } else {
                MaterialTheme.colorScheme.outline.copy(alpha = 0.5f)
            }
        )
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    Text(
                        text = p.displayName,
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.SemiBold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Text(
                        text = "${effectiveHealth.name}  ·  ${bundle.activeKeyCount} key(s)  ·  ${p.freeTierStatus.name}",
                        style = MaterialTheme.typography.labelMedium,
                        color = if (effectiveHealth == ProviderHealthStatus.CONNECTED) {
                            MaterialTheme.colorScheme.primary
                        } else {
                            MaterialTheme.colorScheme.onSurfaceVariant
                        }
                    )
                    Text(
                        text = "Models: ${bundle.models.size} total · ${bundle.activeInferenceModelCount} active · ${bundle.readyModelCount} ready · ${bundle.checkingModelCount} checking · ${bundle.blockedOrUnavailableModelCount} blocked",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                IconButton(onClick = onMoveUp, modifier = Modifier.size(32.dp)) {
                    Icon(Icons.Default.ArrowUpward, contentDescription = null, modifier = Modifier.size(18.dp))
                }
                IconButton(onClick = onMoveDown, modifier = Modifier.size(32.dp)) {
                    Icon(Icons.Default.ArrowDownward, contentDescription = null, modifier = Modifier.size(18.dp))
                }
                IconButton(onClick = onToggleExpand, modifier = Modifier.size(32.dp)) {
                    Icon(
                        if (isExpanded) Icons.Default.ExpandLess else Icons.Default.ExpandMore,
                        contentDescription = null
                    )
                }
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text(AppStrings.get(lang, "ai_enabled"), style = MaterialTheme.typography.labelMedium)
                    Switch(checked = p.isEnabled, onCheckedChange = onToggleEnabled)
                }
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text(AppStrings.get(lang, "ai_paused"), style = MaterialTheme.typography.labelMedium)
                    Switch(checked = p.isManuallyPaused, onCheckedChange = onTogglePaused)
                }
                if (!p.isBuiltIn) {
                    IconButton(onClick = onDeleteCustom) {
                        Icon(
                            Icons.Default.Delete,
                            contentDescription = AppStrings.get(lang, "delete"),
                            tint = MaterialTheme.colorScheme.error
                        )
                    }
                }
            }

            if (p.freeTierStatus == FreeTierStatus.UNKNOWN) {
                Surface(
                    shape = RoundedCornerShape(8.dp),
                    color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.6f)
                ) {
                    Column(modifier = Modifier.padding(10.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        Text(
                            text = AppStrings.get(lang, "ai_unknown_cost_warning"),
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.onSurface
                        )
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Checkbox(checked = p.allowUnknownCostApproval, onCheckedChange = onApproveUnknownCost)
                            Text(
                                text = AppStrings.get(lang, "ai_approve_unknown_cost"),
                                style = MaterialTheme.typography.bodySmall
                            )
                        }
                    }
                }
            }

            if (!p.lastError.isNullOrBlank() && bundle.activeKeyCount > 0) {
                Text(
                    text = p.lastError,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.error
                )
            } else if (bundle.activeKeyCount == 0 && p.isEnabled) {
                Text(
                    text = AppStrings.get(lang, "ai_add_key_first_hint"),
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }

            if (isExpanded) {
                HorizontalDivider(color = MaterialTheme.colorScheme.outline.copy(alpha = 0.35f))

                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text(
                        text = "${p.apiFormat.name} · ${p.authType.name} · ${p.baseUrl}",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    if (p.accountPlanName.isNotBlank() || p.accountCreditsRemainingUsd != null) {
                        val bal = p.accountCreditsRemainingUsd?.let { " · Credits: $${"%.2f".format(it)}" } ?: ""
                        Text(
                            text = "Account: ${p.accountPlanName.ifBlank { "Verified" }}$bal",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.primary
                        )
                    }
                    if (p.freeQuotaDocs.isNotBlank()) {
                        Text(
                            text = p.freeQuotaDocs,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    if (p.lastCatalogRefreshAt != null) {
                        Text(
                            text = "Catalog refreshed: ${formatTimestamp(p.lastCatalogRefreshAt)} (${p.catalogDataSource})",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }

                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    if (p.apiKeyPageUrl.startsWith("https://")) {
                        OutlinedButton(onClick = { onOpenUrl(p.apiKeyPageUrl) }) {
                            Icon(Icons.AutoMirrored.Filled.OpenInNew, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(Modifier.width(4.dp))
                            Text(AppStrings.get(lang, "ai_open_key_portal"))
                        }
                    }
                    if (p.officialDocsUrl.startsWith("https://")) {
                        OutlinedButton(onClick = { onOpenUrl(p.officialDocsUrl) }) {
                            Text(AppStrings.get(lang, "ai_open_docs"))
                        }
                    }
                    OutlinedButton(onClick = { showGuide = !showGuide }) {
                        Text(AppStrings.get(lang, "ai_setup_guide"))
                    }
                }

                if (showGuide) {
                    Surface(
                        shape = RoundedCornerShape(8.dp),
                        color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.5f)
                    ) {
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(12.dp),
                            verticalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            val steps = if (lang == AppLanguage.MARATHI) guide.stepsMr else guide.stepsEn
                            steps.forEachIndexed { idx, step ->
                                Text(text = "${idx + 1}. $step", style = MaterialTheme.typography.bodySmall)
                            }
                            Text(
                                text = if (lang == AppLanguage.MARATHI) guide.zeroCostNoteMr else guide.zeroCostNoteEn,
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.primary
                            )
                        }
                    }
                }

                // Primary Actions
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Button(onClick = onAddKey) {
                        Icon(Icons.Default.Key, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(6.dp))
                        Text(AppStrings.get(lang, "ai_add_key"))
                    }
                    OutlinedButton(
                        onClick = onTestProvider,
                        enabled = !isBusy && bundle.isSecureStorageAvailable && bundle.activeKeyCount > 0
                    ) {
                        if (isBusy) {
                            CircularProgressIndicator(modifier = Modifier.size(14.dp), strokeWidth = 2.dp)
                            Spacer(Modifier.width(6.dp))
                        }
                        Text(AppStrings.get(lang, "ai_test_connection"))
                    }
                    if (bundle.verifiedFreeModelCount > 0 && bundle.activeKeyCount > 0) {
                        OutlinedButton(onClick = onTestFreeInference, enabled = !isBusy) {
                            Text(AppStrings.get(lang, "ai_test_free_inference"))
                        }
                    }
                    if (p.supportsModelDiscovery) {
                        OutlinedButton(
                            onClick = onDiscoverModels,
                            enabled = !isBusy && bundle.isSecureStorageAvailable && bundle.activeKeyCount > 0
                        ) {
                            Icon(Icons.Default.Refresh, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(Modifier.width(4.dp))
                            Text(AppStrings.get(lang, "ai_refresh_models"))
                        }
                    }
                    OutlinedButton(onClick = onAddManualModel) {
                        Icon(Icons.Default.Add, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(4.dp))
                        Text(AppStrings.get(lang, "ai_add_manual_model"))
                    }
                    OutlinedButton(onClick = onOpenQuota) {
                        Text(AppStrings.get(lang, "ai_view_quota"))
                    }
                    OutlinedButton(onClick = onOpenEntitlements) {
                        Text(AppStrings.get(lang, "ai_edit_entitlement"))
                    }
                    OutlinedButton(onClick = onOpenPaidPolicy) {
                        Text(AppStrings.get(lang, "ai_paid_policy"))
                    }
                }

                // Entitlements Section
                if (bundle.entitlements.isNotEmpty()) {
                    HorizontalDivider(color = MaterialTheme.colorScheme.outline.copy(alpha = 0.35f))
                    Text(
                        text = "Account Entitlements & Credits",
                        style = MaterialTheme.typography.labelLarge
                    )
                    bundle.entitlements.forEach { ent ->
                        Surface(
                            shape = RoundedCornerShape(8.dp),
                            color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.35f)
                        ) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(10.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                    Text(
                                        text = "${ent.planName} (${ent.planType.name})",
                                        style = MaterialTheme.typography.bodySmall,
                                        fontWeight = FontWeight.Medium
                                    )
                                    Text(
                                        text = "${ent.verificationStatus.name} · Models: ${ent.includedModelsCsv} · Reset: ${ent.resetPeriod}" +
                                            (ent.creditsRemainingUsd?.let { " · Balance: $${"%.2f".format(it)}" } ?: ""),
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                                IconButton(onClick = { onDeleteEntitlement(ent) }, modifier = Modifier.size(28.dp)) {
                                    Icon(Icons.Default.Delete, contentDescription = AppStrings.get(lang, "delete"), modifier = Modifier.size(16.dp))
                                }
                            }
                        }
                    }
                }

                // API Keys List
                HorizontalDivider(color = MaterialTheme.colorScheme.outline.copy(alpha = 0.35f))
                Text(text = AppStrings.get(lang, "ai_api_keys_section"), style = MaterialTheme.typography.labelLarge)
                if (bundle.keys.isEmpty()) {
                    Text(
                        text = "0 keys added.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                } else {
                    bundle.keys.forEach { key ->
                        Surface(
                            shape = RoundedCornerShape(8.dp),
                            color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.4f)
                        ) {
                            Column(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(10.dp),
                                verticalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    val hasStoredSecret = key.id in bundle.verifiedSecretKeyIds
                                    Column(modifier = Modifier.weight(1f)) {
                                        Text(
                                            text = "${key.nickname}  (${key.maskedHint})",
                                            style = MaterialTheme.typography.bodyMedium,
                                            fontWeight = FontWeight.Medium
                                        )
                                        Text(
                                            text = if (hasStoredSecret) key.healthStatus.name else "MISSING SECRET",
                                            style = MaterialTheme.typography.labelSmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant
                                        )
                                        if (!hasStoredSecret) {
                                            Text(
                                                text = AppStrings.get(lang, "ai_missing_secret_warning"),
                                                style = MaterialTheme.typography.labelSmall,
                                                color = MaterialTheme.colorScheme.error
                                            )
                                        }
                                    }
                                    Switch(checked = key.isEnabled, onCheckedChange = { onToggleKey(key, it) })
                                }
                                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                    TextButton(onClick = { onTestKey(key) }, enabled = !isBusy) {
                                        Text(AppStrings.get(lang, "ai_test_connection"))
                                    }
                                    TextButton(onClick = { onReplaceKey(key) }) {
                                        Text(AppStrings.get(lang, "ai_replace_key"))
                                    }
                                    TextButton(onClick = { onDeleteKey(key) }) {
                                        Text(AppStrings.get(lang, "delete"), color = MaterialTheme.colorScheme.error)
                                    }
                                }
                            }
                        }
                    }
                }

                // Models List
                HorizontalDivider(color = MaterialTheme.colorScheme.outline.copy(alpha = 0.35f))
                val displayedModels = if (selectedFilter == ModelIntelligenceFilter.ALL) {
                    bundle.models
                } else {
                    bundle.models.filter { model ->
                        matchesIntelligenceFilter(bundle.modelEvaluations[model.modelId], selectedFilter)
                    }
                }
                Text(
                    text = if (selectedFilter == ModelIntelligenceFilter.ALL) {
                        AppStrings.get(lang, "ai_models_section")
                    } else {
                        "${AppStrings.get(lang, "ai_models_section")} (${displayedModels.size}/${bundle.models.size})"
                    },
                    style = MaterialTheme.typography.labelLarge
                )
                displayedModels.forEach { model ->
                    val eval = bundle.modelEvaluations[model.modelId] ?: fallbackPolicyEvaluation(model)

                    Surface(
                        shape = RoundedCornerShape(8.dp),
                        color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.35f)
                    ) {
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 10.dp, vertical = 8.dp),
                            verticalArrangement = Arrangement.spacedBy(4.dp)
                        ) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                    Row(
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                                    ) {
                                        Text(
                                            text = model.displayName,
                                            style = MaterialTheme.typography.bodyMedium,
                                            fontWeight = FontWeight.Medium,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                        if (model.isDefault) {
                                            Text(
                                                text = AppStrings.get(lang, "ai_default_badge"),
                                                style = MaterialTheme.typography.labelSmall,
                                                color = MaterialTheme.colorScheme.primary
                                            )
                                        }
                                    }
                                    Text(
                                        text = buildString {
                                            append(model.modelId)
                                            if (model.modelFamily.isNotBlank()) append(" · ${model.modelFamily}")
                                            if (model.contextWindow != null) append(" · ${model.contextWindow / 1000}k ctx") else append(" · ctx: UNKNOWN")
                                            if (model.maxOutputTokens != null) append(" · ${model.maxOutputTokens / 1000}k out")
                                        },
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        maxLines = 2,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                }
                                Switch(checked = model.isEnabled, onCheckedChange = { onToggleModel(model, it) })
                                IconButton(onClick = { onDeleteModel(model) }, modifier = Modifier.size(30.dp)) {
                                    Icon(
                                        Icons.Default.Delete,
                                        contentDescription = AppStrings.get(lang, "delete"),
                                        modifier = Modifier.size(16.dp),
                                        tint = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                            }

                            Text(
                                text = buildIntelligenceBadgeLine(lang, eval),
                                style = MaterialTheme.typography.labelSmall,
                                fontWeight = FontWeight.SemiBold,
                                color = intelligenceStateColor(eval)
                            )
                            Text(
                                text = buildRoutingAndTelemetryLine(lang, eval),
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                            if (eval.lastErrorCategory.isNotBlank()) {
                                Text(
                                    text = "Error: ${eval.lastErrorCategory}",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.error
                                )
                            }
                            Text(
                                text = eval.explanation,
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                            Text(
                                text = "Pricing: ${eval.publicPricing.formatSummary()} · Free Quota: ${eval.freeTierAvailability.name} · ${eval.remainingQuotaSummary}",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                            val capList = buildList {
                                if (model.supportsJsonMode) add("JSON")
                                if (model.supportsStreaming) add("Stream")
                                if (model.supportsTools) add("Tools")
                                if (model.supportsVision) add("Vision")
                                if (model.supportsAudio) add("Audio")
                                if (model.supportsEmbeddings) add("Embed")
                                if (model.supportsReasoning) add("Reasoning")
                            }
                            Text(
                                text = "Capabilities: ${if (capList.isEmpty()) "Text / UNKNOWN" else capList.joinToString(", ")}" +
                                    (model.lastVerifiedAt?.let { " · Verified: ${formatTimestamp(it)}" } ?: ""),
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )

                            FlowRow(
                                horizontalArrangement = Arrangement.spacedBy(6.dp),
                                verticalArrangement = Arrangement.spacedBy(4.dp)
                            ) {
                                if (bundle.activeKeyCount > 0) {
                                    TextButton(onClick = { onTestModel(model, eval) }, enabled = !isBusy) {
                                        Text(AppStrings.get(lang, "ai_verify_inference"))
                                    }
                                }
                                TextButton(onClick = { onUpdateModelPricing(model) }) {
                                    Text(AppStrings.get(lang, "ai_update_pricing"))
                                }
                                if (!model.isDefault) {
                                    TextButton(onClick = { onSetDefaultModel(model) }) {
                                        Text(AppStrings.get(lang, "ai_set_default"))
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

private fun fallbackPolicyEvaluation(model: AiModelEntity): ModelPolicyEvaluation =
    ModelPolicyEvaluation(
        status = model.availabilityStatus,
        legacyCostClassification = com.gyama.app.core.ai.CostClassification.UNKNOWN_COST,
        eligibleForAutoRouting = false,
        requiresExplicitPaidApproval = true,
        isBillable = false,
        publicPricing = com.gyama.app.core.ai.PublicPricingInfo(),
        freeTierAvailability = FreeTierAvailability.UNKNOWN,
        matchedEntitlement = null,
        subscriptionCovered = false,
        creditCovered = false,
        creditBalanceUsd = null,
        estimatedRequestCostUsd = null,
        paidUsageAuthorization = com.gyama.app.core.ai.PaidUsageAuthorizationState.DISABLED,
        remainingQuotaSummary = "NOT EXPOSED",
        explanation = model.statusReason.ifBlank { "Pending verification." },
        intelligenceState = ModelIntelligenceState.CHECKING,
        inferenceVerified = model.lastSuccessfulInferenceAt != null,
        retryEligible = model.retryEligible,
        quotaExposed = false,
        lastCheckedAt = model.lastCheckedAt,
        lastSuccessfulInferenceAt = model.lastSuccessfulInferenceAt,
        lastErrorCategory = model.lastErrorCategory,
        successCount = model.successCount,
        failureCount = model.failureCount,
        avgLatencyMs = model.avgLatencyMs
    )

@Composable
private fun intelligenceStateColor(eval: ModelPolicyEvaluation) = when {
    eval.intelligenceState == ModelIntelligenceState.ACTIVE -> MaterialTheme.colorScheme.primary
    eval.intelligenceState == ModelIntelligenceState.CHECKING ||
        eval.intelligenceState == ModelIntelligenceState.UNKNOWN_COST ||
        eval.status == ModelAvailabilityStatus.UNKNOWN_CHECKING -> MaterialTheme.colorScheme.tertiary
    else -> MaterialTheme.colorScheme.error
}

private fun buildIntelligenceBadgeLine(lang: AppLanguage, eval: ModelPolicyEvaluation): String =
    buildString {
        append(intelligenceStateLabel(lang, eval.intelligenceState))
        append(" · ")
        append(statusLabel(eval.status))
        if (!eval.quotaExposed) {
            append(" · ")
            append(AppStrings.get(lang, "ai_state_quota_not_exposed"))
        }
    }

private fun buildRoutingAndTelemetryLine(lang: AppLanguage, eval: ModelPolicyEvaluation): String =
    buildString {
        append(if (eval.eligibleForAutoRouting) AppStrings.get(lang, "ai_routing_eligible") else AppStrings.get(lang, "ai_routing_blocked"))
        append(" · ")
        append(if (eval.retryEligible) AppStrings.get(lang, "ai_retry_yes") else AppStrings.get(lang, "ai_retry_no"))
        append(" · OK/Fail: ${eval.successCount}/${eval.failureCount}")
        eval.avgLatencyMs?.let { append(" · ${it}ms") }
        append(" · Infer: ")
        append(eval.lastSuccessfulInferenceAt?.let { formatTimestamp(it) } ?: AppStrings.get(lang, "ai_untested"))
        eval.lastCheckedAt?.let {
            append(" · Check: ")
            append(formatTimestamp(it))
        }
    }

private fun intelligenceStateLabel(lang: AppLanguage, state: ModelIntelligenceState): String = when (state) {
    ModelIntelligenceState.ACTIVE -> AppStrings.get(lang, "ai_state_active")
    ModelIntelligenceState.CHECKING -> AppStrings.get(lang, "ai_state_checking")
    ModelIntelligenceState.BLOCKED -> AppStrings.get(lang, "ai_state_blocked")
    ModelIntelligenceState.TEMPORARILY_UNAVAILABLE -> AppStrings.get(lang, "ai_state_temp_unavailable")
    ModelIntelligenceState.RATE_LIMITED -> AppStrings.get(lang, "ai_state_rate_limited")
    ModelIntelligenceState.INVALID_CREDENTIALS -> AppStrings.get(lang, "ai_state_invalid_key")
    ModelIntelligenceState.UNKNOWN_COST -> AppStrings.get(lang, "ai_state_unknown_cost")
    ModelIntelligenceState.QUOTA_NOT_EXPOSED -> AppStrings.get(lang, "ai_state_quota_not_exposed")
    ModelIntelligenceState.UNSUPPORTED_CAPABILITY -> AppStrings.get(lang, "ai_state_unsupported")
    ModelIntelligenceState.PAID_APPROVAL_REQUIRED -> AppStrings.get(lang, "ai_state_paid_required")
}

private fun statusLabel(status: ModelAvailabilityStatus): String = when (status) {
    ModelAvailabilityStatus.READY_FREE_QUOTA -> "READY · FREE QUOTA"
    ModelAvailabilityStatus.READY_SUBSCRIPTION -> "READY · SUBSCRIPTION"
    ModelAvailabilityStatus.READY_CREDITS -> "READY · CREDITS"
    ModelAvailabilityStatus.PAID_APPROVAL_REQUIRED -> "PAID · APPROVAL REQUIRED"
    ModelAvailabilityStatus.UNKNOWN_CHECKING -> "UNKNOWN · CHECKING"
    ModelAvailabilityStatus.UNAVAILABLE -> "UNAVAILABLE"
    ModelAvailabilityStatus.INVALID_KEY -> "INVALID KEY"
    ModelAvailabilityStatus.RATE_LIMITED -> "RATE LIMITED"
    ModelAvailabilityStatus.UNSUPPORTED_CAPABILITY -> "UNSUPPORTED CAPABILITY"
}

private fun formatTimestamp(ts: Long): String =
    SimpleDateFormat("yyyy-MM-dd HH:mm", Locale.US).format(Date(ts))

@Composable
private fun QuotaDetailsDialog(
    bundle: AiProviderBundle,
    lang: AppLanguage,
    onDismiss: () -> Unit
) {
    val snap = bundle.quotaSnapshot
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("${bundle.provider.displayName} — Quota") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                if (snap == null) {
                    Text("NOT EXPOSED")
                } else {
                    listOf(
                        snap.rpmLimit,
                        snap.rpdLimit,
                        snap.tpmLimit,
                        snap.tpdLimit,
                        snap.remainingRequests,
                        snap.remainingTokens
                    ).forEach { metric ->
                        Text(
                            text = "${metric.label}: ${metric.valueText} [${metric.sourceType.name}]",
                            style = MaterialTheme.typography.bodySmall
                        )
                    }
                    snap.resetAtMillis?.let { resetMs ->
                        Text(
                            text = "Reset: ${formatTimestamp(resetMs)}",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.primary
                        )
                    }
                }
                if (bundle.provider.rateLimitDocs.isNotBlank()) {
                    HorizontalDivider()
                    Text(
                        text = bundle.provider.rateLimitDocs,
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
        },
        confirmButton = {
            TextButton(onClick = onDismiss) { Text(AppStrings.get(lang, "dismiss")) }
        }
    )
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun AddEntitlementDialog(
    lang: AppLanguage,
    onDismiss: () -> Unit,
    onSave: (
        EntitlementPlanType,
        String,
        EntitlementVerificationStatus,
        String,
        String,
        String,
        String,
        Double?
    ) -> Unit
) {
    var planType by remember { mutableStateOf(EntitlementPlanType.FREE_PLAN) }
    var planName by remember { mutableStateOf("") }
    var verificationStatus by remember { mutableStateOf(EntitlementVerificationStatus.USER_DECLARED_NOT_VERIFIED) }
    var modelsCsv by remember { mutableStateOf("*") }
    var usageSummary by remember { mutableStateOf("") }
    var restrictions by remember { mutableStateOf("") }
    var resetPeriod by remember { mutableStateOf("MONTHLY") }
    var creditsRaw by remember { mutableStateOf("") }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(AppStrings.get(lang, "ai_edit_entitlement")) },
        text = {
            Column(
                modifier = Modifier.verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Text("Plan Type", style = MaterialTheme.typography.labelMedium)
                FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    EntitlementPlanType.entries.forEach { t ->
                        FilterChip(
                            selected = planType == t,
                            onClick = { planType = t },
                            label = { Text(t.name) }
                        )
                    }
                }
                OutlinedTextField(
                    value = planName,
                    onValueChange = { planName = it },
                    label = { Text("Plan Name (e.g. Developer Pro, Free Plan)") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                OutlinedTextField(
                    value = modelsCsv,
                    onValueChange = { modelsCsv = it },
                    label = { Text("Included Models (* for all, or comma-separated IDs)") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                OutlinedTextField(
                    value = creditsRaw,
                    onValueChange = { creditsRaw = it },
                    label = { Text("Credit Balance USD (optional)") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                OutlinedTextField(
                    value = usageSummary,
                    onValueChange = { usageSummary = it },
                    label = { Text("Included Usage / Notes") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                OutlinedTextField(
                    value = restrictions,
                    onValueChange = { restrictions = it },
                    label = { Text("Known Restrictions") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                Text(
                    text = "Manual declarations are recorded honestly as USER_DECLARED_NOT_VERIFIED. Website plans (e.g. ChatGPT Plus) do not pay for API calls.",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        },
        confirmButton = {
            Button(onClick = {
                onSave(
                    planType,
                    planName.ifBlank { planType.name },
                    verificationStatus,
                    modelsCsv,
                    usageSummary,
                    restrictions,
                    resetPeriod,
                    creditsRaw.trim().toDoubleOrNull()
                )
            }) {
                Text(AppStrings.get(lang, "save_project"))
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text(AppStrings.get(lang, "cancel")) }
        }
    )
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun PaidPolicyDialog(
    bundle: AiProviderBundle,
    lang: AppLanguage,
    onDismiss: () -> Unit,
    onSave: (Boolean, Double, String, Double) -> Unit
) {
    val p = bundle.provider
    var enabled by remember { mutableStateOf(p.paidUsageEnabled) }
    var confirmed by remember { mutableStateOf(p.paidUsageEnabled) }
    var maxSpendRaw by remember { mutableStateOf(if (p.paidMaxSpendUsd > 0.0) p.paidMaxSpendUsd.toString() else "5.00") }
    var perTaskRaw by remember { mutableStateOf(if (p.paidPerTaskLimitUsd > 0.0) p.paidPerTaskLimitUsd.toString() else "0.25") }
    var period by remember { mutableStateOf(p.paidPeriod.ifBlank { "MONTHLY" }) }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("${p.displayName} — Paid Policy") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(
                    text = "Default policy: NO UNAUTHORIZED PAID USAGE. Spent so far: $${"%.4f".format(p.paidSpentUsd)}",
                    style = MaterialTheme.typography.bodySmall
                )
                if (!p.paidHardCapSupportedByProvider) {
                    Text(
                        text = "Limitation: This provider cannot enforce a hard spending cap via API. GYAMA tracks local estimates only — keep paid usage disabled unless you set a hard limit in the provider's web billing console.",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.error
                    )
                }
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.SpaceBetween, modifier = Modifier.fillMaxWidth()) {
                    Text("Authorize Paid Usage", style = MaterialTheme.typography.bodyMedium)
                    Switch(checked = enabled, onCheckedChange = { enabled = it })
                }
                OutlinedTextField(
                    value = maxSpendRaw,
                    onValueChange = { maxSpendRaw = it },
                    label = { Text("Maximum Spend Limit (USD)") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                OutlinedTextField(
                    value = perTaskRaw,
                    onValueChange = { perTaskRaw = it },
                    label = { Text("Per-Task Spend Limit (USD, optional)") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    listOf("DAILY", "MONTHLY").forEach { per ->
                        FilterChip(selected = period == per, onClick = { period = per }, label = { Text(per) })
                    }
                }
                if (enabled) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Checkbox(checked = confirmed, onCheckedChange = { confirmed = it })
                        Text("I explicitly authorize paid API charges up to this cap.", style = MaterialTheme.typography.labelSmall)
                    }
                }
            }
        },
        confirmButton = {
            Button(
                onClick = {
                    val cap = maxSpendRaw.trim().toDoubleOrNull() ?: 0.0
                    val perTask = perTaskRaw.trim().toDoubleOrNull() ?: 0.0
                    onSave(enabled && confirmed && cap > 0.0, cap, period, perTask)
                },
                enabled = !enabled || confirmed
            ) {
                Text(AppStrings.get(lang, "save_project"))
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text(AppStrings.get(lang, "cancel")) }
        }
    )
}

@Composable
private fun UpdateModelPricingDialog(
    model: AiModelEntity,
    lang: AppLanguage,
    onDismiss: () -> Unit,
    onSave: (Double?, Double?, Boolean?) -> Unit
) {
    var inputRaw by remember { mutableStateOf(model.inputPricePerMillionUsd?.toString() ?: "") }
    var outputRaw by remember { mutableStateOf(model.outputPricePerMillionUsd?.toString() ?: "") }
    var freeEligible by remember { mutableStateOf(model.freeTierEligible) }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("${AppStrings.get(lang, "ai_update_pricing")}: ${model.modelId}") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(
                    value = inputRaw,
                    onValueChange = { inputRaw = it },
                    label = { Text("Input Price USD / 1M tokens") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                OutlinedTextField(
                    value = outputRaw,
                    onValueChange = { outputRaw = it },
                    label = { Text("Output Price USD / 1M tokens") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    FilterChip(selected = freeEligible == true, onClick = { freeEligible = true }, label = { Text("Free Quota Eligible") })
                    FilterChip(selected = freeEligible == false, onClick = { freeEligible = false }, label = { Text("Paid Only") })
                }
            }
        },
        confirmButton = {
            Button(onClick = {
                onSave(
                    inputRaw.trim().toDoubleOrNull(),
                    outputRaw.trim().toDoubleOrNull(),
                    freeEligible
                )
            }) {
                Text(AppStrings.get(lang, "save_project"))
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text(AppStrings.get(lang, "cancel")) }
        }
    )
}

@Composable
private fun AddApiKeyDialog(
    lang: AppLanguage,
    title: String,
    initialNickname: String,
    showNickname: Boolean,
    onDismiss: () -> Unit,
    onSave: (String, String) -> Unit
) {
    var nickname by remember { mutableStateOf(initialNickname) }
    var secret by remember { mutableStateOf("") }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                if (showNickname) {
                    OutlinedTextField(
                        value = nickname,
                        onValueChange = { nickname = it },
                        label = { Text(AppStrings.get(lang, "ai_key_nickname")) },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                }
                OutlinedTextField(
                    value = secret,
                    onValueChange = { secret = it },
                    label = { Text(AppStrings.get(lang, "ai_key_secret_hint")) },
                    visualTransformation = PasswordVisualTransformation(),
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                Text(
                    text = AppStrings.get(lang, "ai_key_security_note"),
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        },
        confirmButton = {
            Button(onClick = { onSave(nickname, secret) }) {
                Text(AppStrings.get(lang, "save_project"))
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text(AppStrings.get(lang, "cancel")) }
        }
    )
}

@Composable
private fun AddManualModelDialog(
    lang: AppLanguage,
    onDismiss: () -> Unit,
    onSave: (String, String, Boolean) -> Unit
) {
    var modelId by remember { mutableStateOf("") }
    var displayName by remember { mutableStateOf("") }
    var supportsJson by remember { mutableStateOf(true) }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(AppStrings.get(lang, "ai_add_manual_model")) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(
                    value = modelId,
                    onValueChange = { modelId = it },
                    label = { Text(AppStrings.get(lang, "ai_model_id_hint")) },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                OutlinedTextField(
                    value = displayName,
                    onValueChange = { displayName = it },
                    label = { Text(AppStrings.get(lang, "ai_model_name_hint")) },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    FilterChip(
                        selected = supportsJson,
                        onClick = { supportsJson = !supportsJson },
                        label = { Text("JSON") }
                    )
                }
                Text(
                    text = AppStrings.get(lang, "ai_zero_cost_guard_note"),
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        },
        confirmButton = {
            Button(onClick = { onSave(modelId, displayName, supportsJson) }) {
                Text(AppStrings.get(lang, "add_task"))
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text(AppStrings.get(lang, "cancel")) }
        }
    )
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun AddCustomProviderDialog(
    lang: AppLanguage,
    onDismiss: () -> Unit,
    onSave: (CustomProviderInput) -> Unit
) {
    var name by remember { mutableStateOf("") }
    var baseUrl by remember { mutableStateOf("https://") }
    var modelsEndpoint by remember { mutableStateOf("/models") }
    var initialModelId by remember { mutableStateOf("") }
    var apiFormat by remember { mutableStateOf(ApiFormat.OPENAI_COMPATIBLE) }
    var authType by remember { mutableStateOf(AuthType.BEARER_TOKEN) }
    var customAuthHeader by remember { mutableStateOf("") }
    var customHeadersRaw by remember { mutableStateOf("") }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(AppStrings.get(lang, "ai_add_custom_provider")) },
        text = {
            Column(
                modifier = Modifier.verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                OutlinedTextField(
                    value = name,
                    onValueChange = { name = it },
                    label = { Text(AppStrings.get(lang, "ai_provider_name_label")) },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                OutlinedTextField(
                    value = baseUrl,
                    onValueChange = { baseUrl = it },
                    label = { Text(AppStrings.get(lang, "ai_base_url_label")) },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                OutlinedTextField(
                    value = modelsEndpoint,
                    onValueChange = { modelsEndpoint = it },
                    label = { Text(AppStrings.get(lang, "ai_models_endpoint_label")) },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                OutlinedTextField(
                    value = initialModelId,
                    onValueChange = { initialModelId = it },
                    label = { Text(AppStrings.get(lang, "ai_initial_model_label")) },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )

                Text(AppStrings.get(lang, "ai_api_format_label"), style = MaterialTheme.typography.labelMedium)
                FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    ProviderSecurityValidator.supportedCustomFormats().forEach { fmt ->
                        FilterChip(
                            selected = apiFormat == fmt,
                            onClick = { apiFormat = fmt },
                            label = { Text(fmt.name) }
                        )
                    }
                }

                Text(AppStrings.get(lang, "ai_auth_type_label"), style = MaterialTheme.typography.labelMedium)
                FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    AuthType.entries.forEach { auth ->
                        FilterChip(
                            selected = authType == auth,
                            onClick = { authType = auth },
                            label = { Text(auth.name) }
                        )
                    }
                }

                if (authType == AuthType.CUSTOM_HEADER) {
                    OutlinedTextField(
                        value = customAuthHeader,
                        onValueChange = { customAuthHeader = it },
                        label = { Text(AppStrings.get(lang, "ai_custom_auth_header_label")) },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                }

                OutlinedTextField(
                    value = customHeadersRaw,
                    onValueChange = { customHeadersRaw = it },
                    label = { Text(AppStrings.get(lang, "ai_custom_headers_label")) },
                    minLines = 2,
                    modifier = Modifier.fillMaxWidth()
                )
            }
        },
        confirmButton = {
            Button(onClick = {
                onSave(
                    CustomProviderInput(
                        displayName = name,
                        baseUrl = baseUrl,
                        modelsEndpoint = modelsEndpoint,
                        apiFormat = apiFormat,
                        authType = authType,
                        customAuthHeaderName = customAuthHeader,
                        customHeadersRaw = customHeadersRaw,
                        initialModelId = initialModelId,
                        supportsModelDiscovery = modelsEndpoint.isNotBlank()
                    )
                )
            }) {
                Text(AppStrings.get(lang, "save_project"))
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text(AppStrings.get(lang, "cancel")) }
        }
    )
}

@Composable
internal fun AiFeedbackBanner(
    banner: AiActionBanner,
    lang: AppLanguage,
    onDismiss: () -> Unit
) {
    Surface(
        shape = RoundedCornerShape(10.dp),
        color = if (banner.isError) MaterialTheme.colorScheme.errorContainer else MaterialTheme.colorScheme.surfaceVariant,
        border = BorderStroke(
            1.dp,
            if (banner.isError) MaterialTheme.colorScheme.error.copy(alpha = 0.6f)
            else MaterialTheme.colorScheme.primary.copy(alpha = 0.6f)
        )
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(12.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(
                    text = AppStrings.get(lang, banner.messageKey),
                    style = MaterialTheme.typography.labelLarge,
                    color = if (banner.isError) MaterialTheme.colorScheme.onErrorContainer else MaterialTheme.colorScheme.primary
                )
                if (!banner.detail.isNullOrBlank()) {
                    Text(
                        text = banner.detail,
                        style = MaterialTheme.typography.bodySmall,
                        color = if (banner.isError) MaterialTheme.colorScheme.onErrorContainer else MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
            IconButton(onClick = onDismiss, modifier = Modifier.size(32.dp)) {
                Icon(Icons.Default.Close, contentDescription = AppStrings.get(lang, "dismiss"), modifier = Modifier.size(18.dp))
            }
        }
    }
}

@Composable
fun OperationalKnowledgeScreen(
    lang: AppLanguage,
    aiState: AiProviderUiState,
    aiViewModel: AiProviderViewModel
) {
    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        if (aiState.knowledgeEntries.isNotEmpty()) {
            item {
                OutlinedButton(onClick = { aiViewModel.clearAllKnowledge() }) {
                    Text(AppStrings.get(lang, "clear_all"))
                }
            }
        }

        if (aiState.knowledgeEntries.isEmpty()) {
            item {
                EmptyStateBlock(
                    title = AppStrings.get(lang, "knowledge_empty_title"),
                    body = AppStrings.get(lang, "knowledge_empty_desc")
                )
            }
        } else {
            items(aiState.knowledgeEntries, key = { it.id }) { entry ->
                Surface(
                    shape = RoundedCornerShape(10.dp),
                    color = MaterialTheme.colorScheme.surface,
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.5f))
                ) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(14.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = "${entry.providerName} · ${entry.modelId}",
                                    style = MaterialTheme.typography.titleSmall,
                                    fontWeight = FontWeight.SemiBold
                                )
                                Text(
                                    text = "${AppStrings.taskTypeLabel(lang, entry.taskType)} · ${if (entry.succeeded) "SUCCESS" else "FAILED"}" +
                                        (if (entry.errorCategory.isNotBlank()) " · ${entry.errorCategory}" else "") +
                                        (entry.httpStatus?.let { " (HTTP $it)" } ?: ""),
                                    style = MaterialTheme.typography.labelSmall,
                                    color = if (entry.succeeded) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.error
                                )
                            }
                            IconButton(onClick = { aiViewModel.toggleKnowledgeVerified(entry) }) {
                                Icon(
                                    if (entry.isUserVerified) Icons.Default.Verified else Icons.Default.CheckCircle,
                                    contentDescription = AppStrings.get(lang, "knowledge_verified"),
                                    tint = if (entry.isUserVerified) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                            IconButton(onClick = { aiViewModel.deleteKnowledgeEntry(entry) }) {
                                Icon(
                                    Icons.Default.Delete,
                                    contentDescription = AppStrings.get(lang, "delete"),
                                    tint = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        }
                        Text(text = entry.summary, style = MaterialTheme.typography.bodyMedium)
                        if (entry.recoveryAction.isNotBlank()) {
                            Text(
                                text = "Recovery: ${entry.recoveryAction}" + (entry.recoverySucceeded?.let { " (${if (it) "OK" else "BLOCKED"})" } ?: ""),
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        if (!entry.failureReason.isNullOrBlank()) {
                            Text(
                                text = entry.failureReason,
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.error
                            )
                        }
                    }
                }
            }
        }
    }
}

private fun openExternalHttpsUrl(context: Context, url: String) {
    if (!url.startsWith("https://", ignoreCase = true)) return
    runCatching {
        val intent = Intent(Intent.ACTION_VIEW, Uri.parse(url)).apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        context.startActivity(intent)
    }
}
