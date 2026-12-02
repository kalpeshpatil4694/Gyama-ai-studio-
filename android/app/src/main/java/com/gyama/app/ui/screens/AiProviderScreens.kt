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
import androidx.compose.foundation.layout.height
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
import com.gyama.app.core.ai.CostClassification
import com.gyama.app.core.ai.FreeCostPolicyValidator
import com.gyama.app.core.ai.FreeTierStatus
import com.gyama.app.core.ai.ProviderHealthStatus
import com.gyama.app.core.ai.ProviderSecurityValidator
import com.gyama.app.core.domain.AppLanguage
import com.gyama.app.core.localization.AppStrings
import com.gyama.app.data.local.entity.AiApiKeyEntity
import com.gyama.app.data.repository.AiProviderBundle
import com.gyama.app.data.repository.CustomProviderInput
import com.gyama.app.ui.viewmodel.AiActionBanner
import com.gyama.app.ui.viewmodel.AiProviderUiState
import com.gyama.app.ui.viewmodel.AiProviderViewModel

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
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Button(
                        onClick = { showAddCustomDialog = true },
                        modifier = Modifier.weight(1f)
                    ) {
                        Icon(Icons.Default.Add, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(6.dp))
                        Text(AppStrings.get(lang, "ai_add_custom_provider"))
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

        items(aiState.providers, key = { it.provider.id }) { bundle ->
            val isExpanded = expandedProviderId == bundle.provider.id
            val isBusy = aiState.busyProviderId == bundle.provider.id
            ProviderCard(
                bundle = bundle,
                lang = lang,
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
private fun ProviderCard(
    bundle: AiProviderBundle,
    lang: AppLanguage,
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
    onToggleModel: (com.gyama.app.data.local.entity.AiModelEntity, Boolean) -> Unit,
    onSetDefaultModel: (com.gyama.app.data.local.entity.AiModelEntity) -> Unit,
    onDeleteModel: (com.gyama.app.data.local.entity.AiModelEntity) -> Unit,
    onOpenUrl: (String) -> Unit
) {
    val p = bundle.provider
    val guide = BuiltInProviderCatalog.getGuide(p.id) ?: BuiltInProviderCatalog.defaultCustomGuide()
    var showGuide by remember(p.id) { mutableStateOf(false) }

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
            // Header row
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
                        text = "${p.freeTierStatus.name}  ·  ${p.healthStatus.name}  ·  ${bundle.activeKeyCount} key(s)  ·  ${bundle.verifiedFreeModelCount}/${bundle.enabledModelCount} free model(s)",
                        style = MaterialTheme.typography.labelMedium,
                        color = if (p.healthStatus == ProviderHealthStatus.CONNECTED) {
                            MaterialTheme.colorScheme.primary
                        } else {
                            MaterialTheme.colorScheme.onSurfaceVariant
                        }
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

            // Enable / Pause / Delete controls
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
                    color = MaterialTheme.colorScheme.errorContainer.copy(alpha = 0.4f)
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

            if (!p.lastError.isNullOrBlank()) {
                Text(
                    text = p.lastError,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.error
                )
            }

            if (isExpanded) {
                HorizontalDivider(color = MaterialTheme.colorScheme.outline.copy(alpha = 0.35f))

                // Protocol + Quota docs metadata
                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text(
                        text = "${p.apiFormat.name} · ${p.authType.name} · ${p.baseUrl}",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    if (p.freeQuotaDocs.isNotBlank()) {
                        Text(
                            text = p.freeQuotaDocs,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    if (p.rateLimitDocs.isNotBlank()) {
                        Text(
                            text = p.rateLimitDocs,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    if (p.lastVerifiedDate.isNotBlank()) {
                        Text(
                            text = "${AppStrings.get(lang, "quota_verified_date")}: ${p.lastVerifiedDate}",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }

                // Official Links & Setup Guide toggle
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
                                Text(
                                    text = "${idx + 1}. $step",
                                    style = MaterialTheme.typography.bodySmall
                                )
                            }
                            Text(
                                text = if (lang == AppLanguage.MARATHI) guide.zeroCostNoteMr else guide.zeroCostNoteEn,
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.primary
                            )
                        }
                    }
                }

                // Primary Actions: Test Connection, Discover Models, Add Key, Add Model
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Button(onClick = onAddKey) {
                        Icon(Icons.Default.Key, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(6.dp))
                        Text(AppStrings.get(lang, "ai_add_key"))
                    }
                    OutlinedButton(onClick = onTestProvider, enabled = !isBusy && bundle.isSecureStorageAvailable) {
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
                        OutlinedButton(onClick = onDiscoverModels, enabled = !isBusy && bundle.isSecureStorageAvailable) {
                            Icon(Icons.Default.Refresh, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(Modifier.width(4.dp))
                            Text(AppStrings.get(lang, "ai_discover_models"))
                        }
                    }
                    OutlinedButton(onClick = onAddManualModel) {
                        Icon(Icons.Default.Add, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(4.dp))
                        Text(AppStrings.get(lang, "ai_add_manual_model"))
                    }
                }

                // API Keys List
                HorizontalDivider(color = MaterialTheme.colorScheme.outline.copy(alpha = 0.35f))
                Text(
                    text = AppStrings.get(lang, "ai_api_keys_section"),
                    style = MaterialTheme.typography.labelLarge
                )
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
                                            text = key.healthStatus.name,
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
                                    Switch(
                                        checked = key.isEnabled,
                                        onCheckedChange = { onToggleKey(key, it) }
                                    )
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
                Text(
                    text = AppStrings.get(lang, "ai_models_section"),
                    style = MaterialTheme.typography.labelLarge
                )
                bundle.models.forEach { model ->
                    Surface(
                        shape = RoundedCornerShape(8.dp),
                        color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.35f)
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 10.dp, vertical = 8.dp),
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
                                val policy = FreeCostPolicyValidator.evaluate(p, model)
                                val costBadgeKey = when (policy.classification) {
                                    CostClassification.FREE_VERIFIED, CostClassification.FREE_LIMITED -> "ai_verified_free_badge"
                                    CostClassification.PAID_ONLY -> "ai_paid_blocked_badge"
                                    CostClassification.UNKNOWN_COST -> "ai_unverified_blocked_badge"
                                }
                                val caps = buildList {
                                    add(model.modelId)
                                    if (model.contextWindow != null) add("${model.contextWindow / 1000}k ctx")
                                    if (model.supportsJsonMode) add("JSON")
                                }.joinToString(" · ")
                                Text(
                                    text = caps,
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    maxLines = 2,
                                    overflow = TextOverflow.Ellipsis
                                )
                                Text(
                                    text = AppStrings.get(lang, costBadgeKey),
                                    style = MaterialTheme.typography.labelSmall,
                                    color = if (policy.eligibleForAutoRouting) {
                                        MaterialTheme.colorScheme.primary
                                    } else {
                                        MaterialTheme.colorScheme.error
                                    }
                                )
                            }
                            if (!model.isDefault) {
                                TextButton(onClick = { onSetDefaultModel(model) }) {
                                    Text(AppStrings.get(lang, "ai_set_default"))
                                }
                            }
                            Switch(
                                checked = model.isEnabled,
                                onCheckedChange = { onToggleModel(model, it) }
                            )
                            IconButton(onClick = { onDeleteModel(model) }, modifier = Modifier.size(30.dp)) {
                                Icon(
                                    Icons.Default.Delete,
                                    contentDescription = AppStrings.get(lang, "delete"),
                                    modifier = Modifier.size(16.dp),
                                    tint = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        }
                    }
                }
            }
        }
    }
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
                                    text = "${AppStrings.taskTypeLabel(lang, entry.taskType)} · ${if (entry.succeeded) "SUCCESS" else "FAILED"}",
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
